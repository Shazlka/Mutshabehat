package com.shazlka.qiraat.reader

import kotlinx.coroutines.Job
import android.app.Application
import android.util.Log
import com.shazlka.qiraat.cloud.CloudAccount
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.shazlka.qiraat.backup.BackupService
import com.shazlka.qiraat.core.AyahKey
import com.shazlka.qiraat.core.MatnLibrary
import com.shazlka.qiraat.core.MushafDatabase
import com.shazlka.qiraat.core.MushafPage
import com.shazlka.qiraat.core.MushafWord
import com.shazlka.qiraat.core.QcfFontStore
import com.shazlka.qiraat.core.QiraatFilter
import com.shazlka.qiraat.core.QiraatMarks
import com.shazlka.qiraat.core.QiraatPreferences
import com.shazlka.qiraat.core.QiraatReferenceStore
import com.shazlka.qiraat.core.QiraatSearchIndex
import com.shazlka.qiraat.core.QiraatStore
import com.shazlka.qiraat.core.QiraatNotesStore
import com.shazlka.qiraat.core.ReadingPosition
import com.shazlka.qiraat.core.Surah
import com.shazlka.qiraat.core.UsulCategory
import com.shazlka.qiraat.core.UsulIndex
import com.shazlka.qiraat.core.WordContextIndex
import com.shazlka.qiraat.memorization.MemorizationStore
import com.shazlka.qiraat.memorization.QuranIndex
import com.shazlka.qiraat.memorization.SQLiteMemorizationDatabase
import com.shazlka.qiraat.mutshabehat.MutshabehatStore
import com.shazlka.qiraat.mutshabehat.SQLiteMutshabehatStore
import com.shazlka.qiraat.reading.QuranReadingDatabase
import com.shazlka.qiraat.reading.ReadingTracker
import com.shazlka.qiraat.search.AyahSearchResult
import com.shazlka.qiraat.search.QuranSearchMode
import com.shazlka.qiraat.settings.AppLanguage
import com.shazlka.qiraat.settings.MushafAppearance
import com.shazlka.qiraat.settings.SettingsPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

sealed interface ReaderState {
    data object Loading : ReaderState
    data class Ready(val initialPage: Int) : ReaderState
    data class Failed(val message: String) : ReaderState
}

internal fun ReaderState.canRetry() = this is ReaderState.Failed

class ReaderViewModel(application: Application) : AndroidViewModel(application) {
    val cloudAccount = CloudAccount.get(application)
    val cloudDirectory = cloudAccount.directory

    fun finishCloudSetup() {
        cloudAccount.finishSetup()
        if (!cloudAccount.preparing) onPageSelected(currentPageNumber)
    }

    /**
     * Progress always lives in the shared app databases, signed in or not (as in v14).
     * The per-account directory only holds sync metadata (baselines, tombstones, snapshots);
     * opening the databases there showed an empty khatma after sign-in.
     */
    private fun progressFile(name: String): File =
        getApplication<Application>().getDatabasePath(name)

    var state: ReaderState by mutableStateOf(ReaderState.Loading)
        private set
    var surahs: List<Surah> by mutableStateOf(emptyList())
        private set
    var juzStartPages: Map<Int, Int> by mutableStateOf(emptyMap())
        private set
    var surahAyahCounts: Map<Int, Int> by mutableStateOf(emptyMap())
        private set
    var surahNames: Map<Int, String> by mutableStateOf(emptyMap())
        private set
    var qiraatEnabled by mutableStateOf(true)
        private set
    var qiraatFilter: QiraatFilter by mutableStateOf(QiraatFilter.All)
        private set
    var hidesUsul by mutableStateOf(false)
        private set
    var hiddenUsulCategories: Set<String> by mutableStateOf(emptySet())
        private set
    var qiraatFirstUseHintDismissed by mutableStateOf(false)
        private set
    var showSubcategory by mutableStateOf(false)
        private set
    var showsMutoonSymbols by mutableStateOf(true)
        private set
    var usulCategories: List<UsulCategory> by mutableStateOf(emptyList())
        private set
    var searchIndex: QiraatSearchIndex? by mutableStateOf(null)
        private set

    // Phase 4 Settings & Preferences
    var appearance: MushafAppearance by mutableStateOf(MushafAppearance.SYSTEM)
        private set
    var language: AppLanguage by mutableStateOf(AppLanguage.ARABIC)
        private set
    var surahBannerStyle: SurahBannerStyle by mutableStateOf(SurahBannerStyle.DEFAULT)
        private set
    var keepScreenAwake: Boolean by mutableStateOf(true)
        private set
    var autoHideFooter: Boolean by mutableStateOf(false)
        private set
    var isCurrentPageBookmarked: Boolean by mutableStateOf(false)
        private set
    var currentPageNumber: Int by mutableStateOf(1)
        private set

    val fontStore = QcfFontStore(application.assets)
    private val pageCache = object : LinkedHashMap<Int, MushafPage>(PAGE_CACHE_LIMIT, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, MushafPage>?) = size > PAGE_CACHE_LIMIT
    }
    private val preferences = application.getSharedPreferences("reader", 0)
    private val qiraatPreferences = QiraatPreferences(preferences)
    lateinit var settingsPreferences: SettingsPreferences
        private set

    var database: MushafDatabase? = null
        private set
    lateinit var qiraatStore: QiraatStore
        private set
    // Construction is cheap: the separate notes database opens only when a word card or backup first uses it.
    val qiraatNotesStore = QiraatNotesStore(application)

    // Deferred background stores/services: loaded off-Main right after the critical set so cold start reaches Ready immediately.
    private val closeLock = Any()
    @Volatile private var cleared = false

    private var matnLibraryDeferred = CompletableDeferred<MatnLibrary>()
    @Volatile private var loadedMatnLibrary: MatnLibrary? = null
    val matnLibraryOrNull: MatnLibrary?
        get() = loadedMatnLibrary
    val matnLibrary: MatnLibrary
        get() = loadedMatnLibrary ?: runBlocking { matnLibraryDeferred.await() }
    suspend fun awaitMatnLibrary(): MatnLibrary = loadedMatnLibrary ?: matnLibraryDeferred.await()

    private var referencesDeferred = CompletableDeferred<QiraatReferenceStore>()
    @Volatile private var loadedReferences: QiraatReferenceStore? = null
    val referencesOrNull: QiraatReferenceStore?
        get() = loadedReferences
    val references: QiraatReferenceStore
        get() = loadedReferences ?: runBlocking { referencesDeferred.await() }
    suspend fun awaitReferences(): QiraatReferenceStore = loadedReferences ?: referencesDeferred.await()

    private var mutshabehatStoreDeferred = CompletableDeferred<MutshabehatStore>()
    @Volatile private var loadedMutshabehatStore: MutshabehatStore? = null
    val mutshabehatStore: MutshabehatStore
        get() = loadedMutshabehatStore ?: runBlocking { mutshabehatStoreDeferred.await() }
    suspend fun awaitMutshabehatStore(): MutshabehatStore = loadedMutshabehatStore ?: mutshabehatStoreDeferred.await()

    // Phase 4 Stores & Services
    lateinit var readingDb: QuranReadingDatabase
        private set
    lateinit var readingTracker: ReadingTracker
        private set
    lateinit var quranIndex: QuranIndex
        private set
    lateinit var memorizationDb: SQLiteMemorizationDatabase
        private set
    lateinit var memorizationStore: MemorizationStore
        private set

    private var backupServiceDeferred = CompletableDeferred<BackupService>()
    @Volatile private var loadedBackupService: BackupService? = null
    val backupService: BackupService
        get() = loadedBackupService ?: runBlocking { backupServiceDeferred.await() }
    suspend fun awaitBackupService(): BackupService = loadedBackupService ?: backupServiceDeferred.await()

    private data class MushafBundle(
        val db: MushafDatabase,
        val surahs: List<Surah>,
        val juzStartPages: Map<Int, Int>,
        val quranIndex: QuranIndex,
    )

    private data class PrefsBundle(
        val settingsPreferences: SettingsPreferences,
        val qiraatEnabled: Boolean,
        val qiraatFilter: QiraatFilter,
        val hidesUsul: Boolean,
        val hiddenUsulCategories: Set<String>,
        val firstUseHintDismissed: Boolean,
        val showSubcategory: Boolean,
        val showsMutoonSymbols: Boolean,
        val appearance: MushafAppearance,
        val language: AppLanguage,
        val surahBannerStyle: SurahBannerStyle,
        val keepScreenAwake: Boolean,
        val autoHideFooter: Boolean,
        val initialPage: Int,
    )

    private data class CriticalLoadResult(
        val mushaf: MushafBundle,
        val prefs: PrefsBundle,
    )

    init { load() }

    fun retry() {
        if (!state.canRetry()) return
        load()
    }

    private fun load() {
        if (state.canRetry()) resetFailedBackgroundLoads()
        state = ReaderState.Loading
        val application = getApplication<Application>()
        val initStartNs = System.nanoTime()
        viewModelScope.launch {
            try {
                val loaded = withContext(Dispatchers.IO) {
                    val openedMushaf = AtomicReference<MushafDatabase?>(null)
                    val openedQiraat = AtomicReference<QiraatStore?>(null)
                    val openedReading = AtomicReference<QuranReadingDatabase?>(null)
                    val openedMemorization = AtomicReference<SQLiteMemorizationDatabase?>(null)
                    try {
                        val (mushafBundle, loadedQiraatStore, prefs, readingPair, loadedMemorizationDb, loadedMemorizationStore) =
                            coroutineScope {
                                val mushafDeferred = async(Dispatchers.IO) {
                                    val openStart = System.nanoTime()
                                    val db = MushafDatabase.open(MushafDatabase.installBundledDatabase(application))
                                    openedMushaf.set(db)
                                    logPerf("mushaf_open", elapsedMs(openStart), elapsedMs(initStartNs))

                                    val metaStart = System.nanoTime()
                                    val loadedSurahs = db.surahs()
                                    val loadedJuzStartPages = db.juzStartPages()
                                    logPerf("mushaf_meta", elapsedMs(metaStart), elapsedMs(initStartNs))

                                    val indexStart = System.nanoTime()
                                    val loadedIndex = QuranIndex.load(db)
                                    logPerf("quran_index", elapsedMs(indexStart), elapsedMs(initStartNs))

                                    MushafBundle(db, loadedSurahs, loadedJuzStartPages, loadedIndex)
                                }
                                val qiraatDeferred = async(Dispatchers.IO) {
                                    val start = System.nanoTime()
                                    QiraatStore.fromAssets(application.assets).also {
                                        openedQiraat.set(it)
                                        logPerf("qiraat_store", elapsedMs(start), elapsedMs(initStartNs))
                                    }
                                }
                                val prefsDeferred = async(Dispatchers.IO) {
                                    val start = System.nanoTime()
                                    val settings = SettingsPreferences(application.getSharedPreferences("reader_settings", 0))
                                    PrefsBundle(
                                        settingsPreferences = settings,
                                        qiraatEnabled = qiraatPreferences.enabled,
                                        qiraatFilter = qiraatPreferences.filter,
                                        hidesUsul = qiraatPreferences.hidesUsul,
                                        hiddenUsulCategories = qiraatPreferences.hiddenCategories,
                                        firstUseHintDismissed = qiraatPreferences.firstUseHintDismissed,
                                        showSubcategory = qiraatPreferences.showSubcategory,
                                        showsMutoonSymbols = qiraatPreferences.showsMutoonSymbols,
                                        appearance = settings.appearance,
                                        language = settings.language,
                                        surahBannerStyle = settings.surahBannerStyle,
                                        keepScreenAwake = settings.keepScreenAwake,
                                        autoHideFooter = settings.autoHideFooter,
                                        initialPage = ReadingPosition(preferences).page,
                                    ).also {
                                        logPerf("prefs", elapsedMs(start), elapsedMs(initStartNs))
                                    }
                                }
                                val readingDeferred = async(Dispatchers.IO) {
                                    val start = System.nanoTime()
                                    val db = QuranReadingDatabase.open(progressFile("mushaf_reading.sqlite"))
                                    openedReading.set(db)
                                    val tracker = ReadingTracker(db, viewModelScope).apply {
                                        if (cloudDirectory != null) {
                                            onDataChanged = { immediate -> com.shazlka.qiraat.cloud.LiveSync.scheduleKhatmaSync(coalesce = !immediate) }
                                        }
                                    }
                                    logPerf("reading_db_and_tracker", elapsedMs(start), elapsedMs(initStartNs))
                                    db to tracker
                                }
                                val memorizationDbDeferred = async(Dispatchers.IO) {
                                    val start = System.nanoTime()
                                    SQLiteMemorizationDatabase.open(progressFile("mushaf_memorization.sqlite")).also {
                                        openedMemorization.set(it)
                                        logPerf("memorization_db", elapsedMs(start), elapsedMs(initStartNs))
                                    }
                                }
                                val memorizationStoreDeferred = async(Dispatchers.IO) {
                                    val memDb = memorizationDbDeferred.await()
                                    val index = mushafDeferred.await().quranIndex
                                    val start = System.nanoTime()
                                    MemorizationStore(memDb, index).apply {
                                        if (cloudDirectory != null) {
                                            onDataChanged = { com.shazlka.qiraat.cloud.LiveSync.scheduleMemorizationSync() }
                                        }
                                    }.also {
                                        logPerf("memorization_store", elapsedMs(start), elapsedMs(initStartNs))
                                    }
                                }

                                CriticalComponents(
                                    mushaf = mushafDeferred.await(),
                                    qiraatStore = qiraatDeferred.await(),
                                    prefs = prefsDeferred.await(),
                                    reading = readingDeferred.await(),
                                    memorizationDb = memorizationDbDeferred.await(),
                                    memorizationStore = memorizationStoreDeferred.await(),
                                )
                            }

                        loadedQiraatStore.hidesUsul = prefs.hidesUsul
                        loadedQiraatStore.hiddenUsulCategories = prefs.hiddenUsulCategories

                        val shouldAbort = synchronized(closeLock) {
                            if (cleared) {
                                true
                            } else {
                                database = mushafBundle.db
                                qiraatStore = loadedQiraatStore
                                settingsPreferences = prefs.settingsPreferences
                                readingDb = readingPair.first
                                quranIndex = mushafBundle.quranIndex
                                readingTracker = readingPair.second
                                memorizationDb = loadedMemorizationDb
                                memorizationStore = loadedMemorizationStore
                                false
                            }
                        }
                        if (shouldAbort) {
                            runCatching { openedMushaf.getAndSet(null)?.close() }
                            runCatching { openedQiraat.getAndSet(null)?.close() }
                            runCatching { openedReading.getAndSet(null)?.close() }
                            runCatching { openedMemorization.getAndSet(null)?.close() }
                            throw CancellationException("ReaderViewModel cleared during init")
                        }

                        // Launch non-critical loads on Dispatchers.IO immediately so synchronous getters can never deadlock on Main.
                        startBackgroundLoads(application, readingPair.first, loadedMemorizationStore, initStartNs)

                        CriticalLoadResult(mushafBundle, prefs)
                    } catch (error: Throwable) {
                        if (database == null) runCatching { openedMushaf.getAndSet(null)?.close() }
                        if (!::qiraatStore.isInitialized) runCatching { openedQiraat.getAndSet(null)?.close() }
                        if (!::readingDb.isInitialized) runCatching { openedReading.getAndSet(null)?.close() }
                        if (!::memorizationDb.isInitialized) runCatching { openedMemorization.getAndSet(null)?.close() }
                        if (error is CancellationException) {
                            cancelPendingDeferreds()
                        } else {
                            failBackgroundDeferreds(error)
                        }
                        throw error
                    }
                }

                val loadedSurahs = loaded.mushaf.surahs
                surahs = loadedSurahs
                juzStartPages = loaded.mushaf.juzStartPages
                surahAyahCounts = loadedSurahs.associate { it.number to it.ayahCount }
                surahNames = loadedSurahs.associate { it.number to it.name }
                qiraatEnabled = loaded.prefs.qiraatEnabled
                qiraatFilter = loaded.prefs.qiraatFilter
                hidesUsul = loaded.prefs.hidesUsul
                hiddenUsulCategories = loaded.prefs.hiddenUsulCategories
                qiraatFirstUseHintDismissed = loaded.prefs.firstUseHintDismissed
                showSubcategory = loaded.prefs.showSubcategory
                showsMutoonSymbols = loaded.prefs.showsMutoonSymbols
                applyVisibility()
                appearance = loaded.prefs.appearance
                language = loaded.prefs.language
                surahBannerStyle = loaded.prefs.surahBannerStyle
                keepScreenAwake = loaded.prefs.keepScreenAwake
                autoHideFooter = loaded.prefs.autoHideFooter

                val initialPage = loaded.prefs.initialPage
                currentPageNumber = initialPage
                state = ReaderState.Ready(initialPage)
                logPerf("ready", elapsedMs(initStartNs), elapsedMs(initStartNs), "page=$initialPage")
                if (!cloudAccount.preparing) onPageSelected(initialPage)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                logPerf("failed", elapsedMs(initStartNs), elapsedMs(initStartNs), error.message ?: "error")
                state = ReaderState.Failed(error.message ?: "تعذر فتح بيانات المصحف")
            }
        }
    }

    private fun resetFailedBackgroundLoads() {
        if (loadedMatnLibrary == null && matnLibraryDeferred.isCompleted) matnLibraryDeferred = CompletableDeferred()
        if (loadedReferences == null && referencesDeferred.isCompleted) referencesDeferred = CompletableDeferred()
        if (loadedMutshabehatStore == null && mutshabehatStoreDeferred.isCompleted) mutshabehatStoreDeferred = CompletableDeferred()
        if (loadedBackupService == null && backupServiceDeferred.isCompleted) backupServiceDeferred = CompletableDeferred()
    }

    private data class CriticalComponents(
        val mushaf: MushafBundle,
        val qiraatStore: QiraatStore,
        val prefs: PrefsBundle,
        val reading: Pair<QuranReadingDatabase, ReadingTracker>,
        val memorizationDb: SQLiteMemorizationDatabase,
        val memorizationStore: MemorizationStore,
    )

    private fun startBackgroundLoads(
        application: Application,
        loadedReadingDb: QuranReadingDatabase,
        loadedMemorizationStore: MemorizationStore,
        initStartNs: Long,
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val start = System.nanoTime()
                val loaded = QiraatReferenceStore.fromAssets(application.assets)
                logPerf("references_bg", elapsedMs(start), elapsedMs(initStartNs), "count=${loaded.count}")
                loadedReferences = loaded
                referencesDeferred.complete(loaded)
            } catch (cancelled: CancellationException) {
                referencesDeferred.cancel(cancelled)
                throw cancelled
            } catch (_: Throwable) {
                val fallback = QiraatReferenceStore.empty()
                loadedReferences = fallback
                referencesDeferred.complete(fallback)
            }
        }

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val start = System.nanoTime()
                val loaded = MatnLibrary.fromAssets(application.assets)
                logPerf("matn_library_bg", elapsedMs(start), elapsedMs(initStartNs), "works=${loaded.works.size}")
                loadedMatnLibrary = loaded
                matnLibraryDeferred.complete(loaded)
            } catch (cancelled: CancellationException) {
                matnLibraryDeferred.cancel(cancelled)
                throw cancelled
            } catch (_: Throwable) {
                val fallback = MatnLibrary.empty()
                loadedMatnLibrary = fallback
                matnLibraryDeferred.complete(fallback)
            }
        }

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val start = System.nanoTime()
                val store = SQLiteMutshabehatStore.open(application)
                val shouldClose = synchronized(closeLock) {
                    if (cleared) {
                        true
                    } else {
                        loadedMutshabehatStore = store
                        false
                    }
                }
                if (shouldClose) {
                    runCatching { store.close() }
                    mutshabehatStoreDeferred.cancel()
                    backupServiceDeferred.cancel()
                    return@launch
                }
                val backup = BackupService(loadedMemorizationStore, loadedReadingDb, store, qiraatNotesStore)
                loadedBackupService = backup
                logPerf("mutshabehat_bg", elapsedMs(start), elapsedMs(initStartNs))
                mutshabehatStoreDeferred.complete(store)
                backupServiceDeferred.complete(backup)
                // Warm the khatma statistics so the screen opens with data instead of a spinner.
                runCatching {
                    com.shazlka.qiraat.reading.KhatmaStatsCache.load(readingTracker, surahs, quranIndex)
                }.onFailure { android.util.Log.w("QiraatPerf", "khatma_stats prewarm failed", it) }
            } catch (cancelled: CancellationException) {
                mutshabehatStoreDeferred.cancel(cancelled)
                backupServiceDeferred.cancel(cancelled)
                throw cancelled
            } catch (error: Throwable) {
                mutshabehatStoreDeferred.completeExceptionally(error)
                backupServiceDeferred.completeExceptionally(error)
            }
        }
    }

    private fun failBackgroundDeferreds(error: Throwable) {
        if (!matnLibraryDeferred.isCompleted) {
            val empty = MatnLibrary.empty()
            loadedMatnLibrary = empty
            matnLibraryDeferred.complete(empty)
        }
        if (!referencesDeferred.isCompleted) {
            val empty = QiraatReferenceStore.empty()
            loadedReferences = empty
            referencesDeferred.complete(empty)
        }
        if (!mutshabehatStoreDeferred.isCompleted) {
            mutshabehatStoreDeferred.completeExceptionally(error)
        }
        if (!backupServiceDeferred.isCompleted) {
            backupServiceDeferred.completeExceptionally(error)
        }
    }

    private fun cancelPendingDeferreds() {
        if (!matnLibraryDeferred.isCompleted) matnLibraryDeferred.cancel()
        if (!referencesDeferred.isCompleted) referencesDeferred.cancel()
        if (!mutshabehatStoreDeferred.isCompleted) mutshabehatStoreDeferred.cancel()
        if (!backupServiceDeferred.isCompleted) backupServiceDeferred.cancel()
    }

    private fun elapsedMs(startNs: Long): Long = (System.nanoTime() - startNs) / 1_000_000L

    private fun logPerf(step: String, durationMs: Long, totalElapsedMs: Long, detail: String? = null) {
        val suffix = if (detail != null) " [$detail]" else ""
        runCatching {
            Log.d(PERF_TAG, "$step=${durationMs}ms (t+${totalElapsedMs}ms)$suffix")
        }
    }

    companion object {
        private const val PERF_TAG = "QiraatPerf"
        /** As iOS `MushafLibrary.pageCacheLimit`. */
        internal const val PAGE_CACHE_LIMIT = 12
    }

    suspend fun page(number: Int): MushafPage = withContext(Dispatchers.IO) {
        synchronized(pageCache) { pageCache[number] } ?: synchronized(this@ReaderViewModel) {
            pageCache[number] ?: checkNotNull(database) { "Database is not ready" }.page(number).also {
                synchronized(pageCache) { pageCache[number] = it }
            }
        }
    }

    /** Port of iOS `MushafLibrary.wordText(surah:ayah:token:near:)` for cross-word ruling reading forms. */
    suspend fun wordText(surah: Int, ayah: Int, token: Int, nearPage: Int): String? {
        for (number in listOf(nearPage, nearPage + 1, nearPage - 1)) {
            if (number !in 1..com.shazlka.qiraat.core.MUSHAF_PAGE_COUNT) continue
            val loaded = runCatching { page(number) }.getOrNull() ?: continue
            for (line in loaded.lines) {
                for (word in line.words) {
                    if (word.charType == com.shazlka.qiraat.core.CharType.WORD &&
                        word.ayahKey.surah == surah &&
                        word.ayahKey.ayah == ayah &&
                        word.indexInAyah == token
                    ) {
                        return word.textUthmani
                    }
                }
            }
        }
        return null
    }

    /** The word and the words a multi-word reading or ruling links to it, to highlight together (as iOS). */
    suspend fun highlightWordIDs(word: MushafWord): Set<String> = withContext(Dispatchers.IO) {
        val data = qiraatStore.page(word.page) ?: return@withContext setOf(word.id)
        val pageWords = page(word.page).lines.flatMap { it.words }
        setOf(word.id) + WordContextIndex.linkedWordIDs(word, data, pageWords)
    }

    fun savePage(page: Int) {
        ReadingPosition(preferences).page = page
        onPageSelected(page)
    }

    private fun onPageSelected(page: Int) {
        currentPageNumber = page
        if (::readingTracker.isInitialized) {
            val ayahsOnPage = if (::quranIndex.isInitialized) quranIndex.ayatOnPage(page) else emptyList()
            readingTracker.pageDidChange(page, ayahsOnPage)
            isCurrentPageBookmarked = readingTracker.isPageBookmarked(page)
        }
    }

    fun togglePageBookmark(page: Int) {
        if (!::readingTracker.isInitialized) return
        val ayah = (if (::quranIndex.isInitialized) quranIndex.ayatOnPage(page).firstOrNull() else null) ?: AyahKey(1, 1)
        readingTracker.togglePageBookmark(page, ayah.surah, ayah.ayah)
        isCurrentPageBookmarked = readingTracker.isPageBookmarked(page)
    }

    fun refreshBookmarkState() {
        if (::readingTracker.isInitialized) {
            isCurrentPageBookmarked = readingTracker.isPageBookmarked(currentPageNumber)
        }
    }

    fun flushDwellForBackground() {
        if (::readingTracker.isInitialized) {
            readingTracker.flushCurrentPageDwell()
        }
    }

    fun updateAppearance(newAppearance: MushafAppearance) {
        appearance = newAppearance
        settingsPreferences.appearance = newAppearance
    }

    fun updateLanguage(newLanguage: AppLanguage) {
        language = newLanguage
        settingsPreferences.language = newLanguage
    }

    fun updateSurahBannerStyle(newStyle: SurahBannerStyle) {
        surahBannerStyle = newStyle
        settingsPreferences.surahBannerStyle = newStyle
    }

    fun updateKeepScreenAwake(awake: Boolean) {
        keepScreenAwake = awake
        settingsPreferences.keepScreenAwake = awake
    }

    fun updateAutoHideFooter(autoHide: Boolean) {
        autoHideFooter = autoHide
        settingsPreferences.autoHideFooter = autoHide
    }

    fun marks(page: Int): QiraatMarks? = if (!::qiraatStore.isInitialized) null else qiraatStore.page(page)?.let { QiraatMarks(qiraatStore.catalog, it) }

    fun toggleQiraatEnabled() {
        val next = !qiraatEnabled
        qiraatEnabled = next
        qiraatPreferences.enabled = next
    }

    fun updateQiraatEnabled(value: Boolean) { qiraatEnabled = value; qiraatPreferences.enabled = value }
    fun setFilter(value: QiraatFilter) { qiraatFilter = value; qiraatPreferences.filter = value }
    fun updateHidesUsul(value: Boolean) { hidesUsul = value; qiraatPreferences.hidesUsul = value; applyVisibility() }
    fun setCategoryVisible(code: String, visible: Boolean) {
        hiddenUsulCategories = if (visible) hiddenUsulCategories - code else hiddenUsulCategories + code
        qiraatPreferences.hiddenCategories = hiddenUsulCategories
        applyVisibility()
    }
    fun updateHiddenUsulCategories(categories: Set<String>) {
        hiddenUsulCategories = categories
        qiraatPreferences.hiddenCategories = categories
        applyVisibility()
    }

    fun dismissQiraatFirstUseHint() {
        if (!qiraatFirstUseHintDismissed) {
            qiraatFirstUseHintDismissed = true
            qiraatPreferences.firstUseHintDismissed = true
        }
    }

    fun updateShowSubcategory(value: Boolean) {
        showSubcategory = value
        qiraatPreferences.showSubcategory = value
    }

    fun updateShowsMutoonSymbols(value: Boolean) {
        showsMutoonSymbols = value
        qiraatPreferences.showsMutoonSymbols = value
    }

    private fun applyVisibility() {
        if (!::qiraatStore.isInitialized) return
        qiraatStore.hidesUsul = hidesUsul
        qiraatStore.hiddenUsulCategories = hiddenUsulCategories
    }

    private var hubJob: Job? = null

    fun prepareHub() {
        if (hubJob?.isActive == true || (searchIndex != null && usulCategories.isNotEmpty())) return
        hubJob = viewModelScope.launch(Dispatchers.IO) {
            val db = database ?: return@launch
            val words = db.wordPageIndex()
            val pages = qiraatStore.allPages()
            // The الأصول list is what the hub shows first, so it is published before the search index is built.
            val usul = UsulIndex.build(qiraatStore, words, pages)
            withContext(Dispatchers.Main) { usulCategories = usul }
            val search = QiraatSearchIndex(qiraatStore, words, pages)
            withContext(Dispatchers.Main) { searchIndex = search }
        }
    }

    suspend fun searchQuran(query: String, mode: QuranSearchMode): List<AyahSearchResult> = withContext(Dispatchers.IO) {
        database?.searchAyaat(query, mode, 100).orEmpty()
    }

    suspend fun ayahText(surah: Int, ayah: Int): String = withContext(Dispatchers.IO) {
        database?.ayahText(AyahKey(surah, ayah)).orEmpty()
    }

    suspend fun pageOf(surah: Int, ayah: Int): Int? = withContext(Dispatchers.IO) {
        database?.pageOf(AyahKey(surah, ayah))
    }

    override fun onCleared() {
        val storeToClose: MutshabehatStore?
        synchronized(closeLock) {
            cleared = true
            storeToClose = loadedMutshabehatStore
            loadedMutshabehatStore = null
        }
        if (::readingTracker.isInitialized) {
            readingTracker.flushCurrentPageDwell()
        }
        database?.close()
        if (::qiraatStore.isInitialized) qiraatStore.close()
        qiraatNotesStore.close()
        runCatching { (storeToClose as? java.io.Closeable)?.close() }
        if (::readingDb.isInitialized) readingDb.close()
        if (::memorizationDb.isInitialized) memorizationDb.close()
        cancelPendingDeferreds()
        super.onCleared()
    }
}
