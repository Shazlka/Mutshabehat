package com.shazlka.qiraat.cloud

import java.lang.ref.WeakReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Coordinates foreground polling and immediate debounced delta uploads on both the source build and patched APKs.
 */
object LiveSync {
    const val CONFLICT = "يوجد تعارض في السحابة. راجع إعدادات الحساب والمزامنة."
    const val FAILED = "تعذرت المزامنة. حاول مرة أخرى."
    const val INTERVAL_MS = 30_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val scheduledJobs = mutableMapOf<ProgressDataset, Job>()
    private val dirtyDatasets = mutableSetOf<ProgressDataset>()
    private val lastScreenSyncAt = mutableMapOf<ProgressDataset, Long>()
    private val _syncRevision = MutableStateFlow(0)
    val syncRevision: StateFlow<Int> = _syncRevision.asStateFlow()

    internal fun notifySynced() {
        _syncRevision.value = _syncRevision.value + 1
    }

    @Volatile
    private var activeAccount: WeakReference<Any>? = null

    @Volatile
    private var activeModel: WeakReference<Any>? = null

    private var sourceSync: (suspend () -> Pair<Boolean, String?>)? = null
    private var sourceSchedule: ((ProgressDataset, Long, Boolean) -> Unit)? = null
    private var sourceFlush: (() -> Unit)? = null
    private var sourceScreenSync: (suspend (ProgressDataset) -> Unit)? = null

    /** The source build already has a typed account and its own synchronization lock. */
    suspend fun withSourceSync(
        syncKhatma: suspend () -> Pair<Boolean, String?>,
        schedule: ((ProgressDataset, Long, Boolean) -> Unit)? = null,
        flush: (() -> Unit)? = null,
        screenSync: (suspend (ProgressDataset) -> Unit)? = null,
        block: suspend () -> Unit,
    ) {
        sourceSync = syncKhatma
        sourceSchedule = schedule
        sourceFlush = flush
        sourceScreenSync = screenSync
        try {
            block()
        } finally {
            if (sourceSync === syncKhatma) {
                sourceSync = null
                sourceSchedule = null
                sourceFlush = null
                sourceScreenSync = null
            }
        }
    }

    fun canSyncKhatma(): Boolean =
        sourceSync != null || activeAccount?.get()?.let(SyncEngine::isSignedIn) == true

    /** Pushes/syncs the khatma dataset immediately after user edits (when signed in). */
    suspend fun syncKhatmaNow(): Pair<Boolean, String?> {
        sourceSync?.let { return it() }
        val account = activeAccount?.get() ?: return false to null
        val model = activeModel?.get() ?: return false to null
        if (!SyncEngine.isSignedIn(account)) return false to null
        val ok = SyncEngine.sync(account, model, ProgressDataset.KHATMA, null, false)
        val error = SyncEngine.lastError(account)
        return when {
            SyncEngine.hasConflict(account, ProgressDataset.KHATMA) -> false to CONFLICT
            !ok -> false to (error ?: FAILED)
            else -> true to null
        }
    }

    fun scheduleKhatmaSync(coalesce: Boolean = true) {
        val delayMs = if (coalesce) 10_000L else 1_500L
        sourceSchedule?.let {
            it(ProgressDataset.KHATMA, delayMs, coalesce)
            return
        }
        scheduleEngineSync(ProgressDataset.KHATMA, delayMs, coalesce)
    }

    fun scheduleMemorizationSync() {
        sourceSchedule?.let {
            it(ProgressDataset.MEMORIZATION, 1_500L, false)
            return
        }
        scheduleEngineSync(ProgressDataset.MEMORIZATION, 1_500L, false)
    }

    fun flushPending() {
        sourceFlush?.let {
            it()
            return
        }
        val account = activeAccount?.get() ?: return
        val model = activeModel?.get() ?: return
        if (!SyncEngine.isSignedIn(account) || dirtyDatasets.isEmpty()) return
        scheduledJobs.values.forEach { it.cancel() }
        scheduledJobs.clear()
        val dirty = dirtyDatasets.toList()
        scope.launch {
            withContext(NonCancellable) {
                for (item in dirty) {
                    if (SyncEngine.sync(account, model, item, null, false)) {
                        dirtyDatasets.remove(item)
                    }
                }
            }
        }
    }

    suspend fun syncScreenOnAppear(dataset: ProgressDataset) {
        sourceScreenSync?.let {
            it(dataset)
            return
        }
        val account = activeAccount?.get() ?: return
        val model = activeModel?.get() ?: return
        if (!SyncEngine.isSignedIn(account)) return
        val now = System.currentTimeMillis()
        if (dataset in dirtyDatasets || now - (lastScreenSyncAt[dataset] ?: 0L) >= 10_000L) {
            lastScreenSyncAt[dataset] = now
            if (SyncEngine.sync(account, model, dataset, null, false)) {
                dirtyDatasets.remove(dataset)
            }
        }
    }

    private fun scheduleEngineSync(dataset: ProgressDataset, delayMs: Long, coalesceWithoutReset: Boolean) {
        val account = activeAccount?.get() ?: return
        val model = activeModel?.get() ?: return
        if (!SyncEngine.isSignedIn(account)) return
        dirtyDatasets.add(dataset)
        SyncEngine.noteLocalChange()
        if (coalesceWithoutReset && scheduledJobs[dataset]?.isActive == true) return
        scheduledJobs[dataset]?.cancel()
        scheduledJobs[dataset] = scope.launch {
            delay(delayMs)
            scheduledJobs.remove(dataset)
            if (SyncEngine.sync(account, model, dataset, null, false)) {
                dirtyDatasets.remove(dataset)
            }
        }
    }

    /** The reader opens its databases after the screen starts; syncing earlier fails and shows a false error. */
    private suspend fun waitUntilReady(model: Any) {
        val getters = listOf("getReadingDb", "getMemorizationDb").mapNotNull {
            runCatching { model.javaClass.getMethod(it) }.getOrNull()
        }
        while (getters.any { runCatching { it.invoke(model) }.isFailure }) delay(250)
    }

    /** Never returns normally; it ends when the surrounding lifecycle block is cancelled. */
    @JvmStatic
    suspend fun loop(account: Any, model: Any): Boolean {
        val accountReference = WeakReference(account)
        activeAccount = accountReference
        activeModel = WeakReference(model)
        try {
            waitUntilReady(model)
            while (true) {
                try {
                    SyncEngine.background(account, model)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Throwable) {
                    // The next tick tries again; the engine already reported the failure on the account.
                }
                val interval = if (FirebaseV13Bridge.enabled(account)) SyncEngine.nextPollIntervalMs() else INTERVAL_MS
                val stepMs = 2_000L
                var elapsed = 0L
                while (elapsed < interval) {
                    val wait = minOf(stepMs, interval - elapsed)
                    delay(wait)
                    elapsed += wait
                    val localDirty = withContext(Dispatchers.IO) {
                        SyncEngine.pendingLocalDatasets(account, model)
                    }
                    if (localDirty.isNotEmpty()) {
                        SyncEngine.noteLocalChange()
                        delay(1_500L)
                        val stillDirty = withContext(Dispatchers.IO) {
                            SyncEngine.pendingLocalDatasets(account, model)
                        }.ifEmpty { localDirty }
                        for (item in stillDirty) {
                            try {
                                if (SyncEngine.sync(account, model, item, null, false)) {
                                    dirtyDatasets.remove(item)
                                }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Throwable) {
                            }
                        }
                    }
                }
            }
        } finally {
            val pending = withContext(Dispatchers.IO) { SyncEngine.pendingLocalDatasets(account, model) }
            val remaining = (dirtyDatasets.toSet() + pending).toList()
            if (remaining.isNotEmpty() && SyncEngine.isSignedIn(account)) {
                scope.launch {
                    withContext(NonCancellable) {
                        for (item in remaining) {
                            if (SyncEngine.sync(account, model, item, null, false)) {
                                dirtyDatasets.remove(item)
                            }
                        }
                    }
                }
            }
            if (activeAccount === accountReference) {
                activeAccount = null
                activeModel = null
            }
        }
    }
}
