package com.shazlka.qiraat.reading

import com.shazlka.qiraat.ui.QiraatBottomSheet
import com.shazlka.qiraat.ui.ReaderAccessibility
import com.shazlka.qiraat.ui.minTouchTarget
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import android.view.HapticFeedbackConstants
import java.time.format.FormatStyle
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.graphics.Paint
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.ArrowBackIosNew
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.shazlka.qiraat.cloud.LiveSync
import com.shazlka.qiraat.cloud.ProgressDataset
import com.shazlka.qiraat.cloud.SnapshotIO
import com.shazlka.qiraat.core.AyahKey
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import androidx.compose.runtime.produceState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shazlka.qiraat.core.MushafDatabase
import com.shazlka.qiraat.memorization.QuranIndex
import com.shazlka.qiraat.core.Surah
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.format.TextStyle as DateTextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The khatma statistics screen, laid out and coloured exactly like the iOS `ReadingStatisticsView`:
 * the same cards in the same order, the same palette, a tappable daily chart and compact surah rows.
 *
 * It reads only a narrow slice of the reading API (the tracker getters, `surahProgressList`,
 * `currentWeekReadingDays`, `markSurahCompleted`, the manual-session calls and `db.allReadingDays()`), so the same
 * compiled screen also runs inside the approved APK.
 */
@Composable
fun KhatmaStatsScreen(
    tracker: ReadingTracker,
    surahs: List<Surah>,
    surahAyahCounts: Map<Int, Int>,
    currentPage: Int,
    onNavigateToPage: (Int) -> Unit,
    onBack: () -> Unit,
) {
    KhatmaStatsScreen(
        tracker = tracker,
        surahs = surahs,
        surahAyahCounts = surahAyahCounts,
        currentPage = currentPage,
        onNavigateToPage = onNavigateToPage,
        onBack = onBack,
        quranIndex = null,
    )
}

@Composable
fun KhatmaStatsScreen(
    tracker: ReadingTracker,
    surahs: List<Surah>,
    surahAyahCounts: Map<Int, Int>,
    currentPage: Int,
    onNavigateToPage: (Int) -> Unit,
    onBack: () -> Unit,
    quranIndex: QuranIndex?,
) {
    val context = LocalContext.current
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val c = remember(dark) { KhatmaStatsColors(dark) }
    var tick by remember { mutableIntStateOf(0) }
    var filter by remember { mutableStateOf(SurahProgressFilter.ALL) }
    var search by remember { mutableStateOf("") }
    var showAddSession by remember { mutableStateOf(false) }
    var selectedDayForDetail by remember { mutableStateOf<String?>(null) }
    val syncScope = rememberCoroutineScope()
    var savingEdit by remember { mutableStateOf(false) }
    var editError by remember { mutableStateOf(false) }

    fun saveEdit(action: () -> Unit) {
        if (savingEdit) return
        savingEdit = true
        editError = false
        syncScope.launch {
            try {
                withContext(Dispatchers.IO) { action() }
                tick++
                showAddSession = false
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                android.util.Log.w("QiraatStats", "Reading edit failed", error)
                editError = true
                showAddSession = false
                return@launch
            } finally {
                savingEdit = false
            }
            LiveSync.syncKhatmaNow()
        }
    }

    var loadError by remember { mutableStateOf(false) }
    val fallbackIndex by produceState<QuranIndex?>(KhatmaStatsCache.index, quranIndex, context, tick) {
        if (quranIndex == null && value == null) {
            try {
                value = withContext(Dispatchers.IO) {
                    MushafDatabase.open(MushafDatabase.installBundledDatabase(context)).use(QuranIndex::load)
                }.also { KhatmaStatsCache.index = it }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                android.util.Log.w("QiraatStats", "Reading index unavailable", error)
                loadError = true
            }
        }
    }
    val loadedIndex = quranIndex ?: fallbackIndex
    LaunchedEffect(tracker) {
        LiveSync.syncScreenOnAppear(ProgressDataset.KHATMA)
    }
    val syncRev by LiveSync.syncRevision.collectAsState()
    val khatmaId = tracker.activeKhatma.id
    val statsKey = listOf(tracker.totalAyahsRead, tracker.currentStreak, tracker.totalReadingDays, syncRev, tick)
    val stats by produceState<KhatmaStatsData?>(KhatmaStatsCache.get(khatmaId), khatmaId, statsKey, loadedIndex, surahs, tracker) {
        if (loadedIndex != null) {
            try {
                if (loadError) loadError = false
                val loaded = withContext(Dispatchers.IO) { KhatmaStatsCache.load(tracker, surahs, loadedIndex) }
                if (loaded != value) {
                    value = loaded
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                android.util.Log.w("QiraatStats", "Reading stats unavailable", error)
                loadError = true
            }
        }
    }
    val place by produceState<KhatmaPlace?>(null, currentPage, surahs, context) {
        value = withContext(Dispatchers.IO) { currentPlace(context, currentPage, surahs) }
    }
    val data = stats
    if (loadedIndex == null || data == null || loadError) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Column(Modifier.fillMaxSize().background(c.background)) {
                StatsTopBar(c, onBack = onBack, onAdd = {})
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (loadError) {
                        Text("تعذر تحميل الإحصاءات. اضغط لإعادة المحاولة.", modifier = Modifier.clickable {
                            loadError = false
                            tick++
                        })
                    } else {
                        CircularProgressIndicator()
                    }
                }
            }
        }
        return
    }
    val here = place

    val filtered = remember(data.surahs, filter, search) {
        val query = search.trim()
        data.surahs.filter { item ->
            val matchesSearch = query.isEmpty() || item.surahName.contains(query, ignoreCase = true) || item.surahNumber.toString() == query
            matchesSearch && when (filter) {
                SurahProgressFilter.ALL -> true
                SurahProgressFilter.REMAINING -> !item.isCompleted
                SurahProgressFilter.COMPLETED -> item.isCompleted
                SurahProgressFilter.STARTED -> item.isStarted
            }
        }
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Column(Modifier.fillMaxSize().background(c.background)) {
            StatsTopBar(c, onBack = onBack, onAdd = { if (!savingEdit) showAddSession = true })
            if (savingEdit) {
                androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
            } else if (editError) {
                Text("تعذر حفظ التعديل. حاول مرة أخرى.", modifier = Modifier.padding(horizontal = 16.dp))
            }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp)) {
                item { Gap { KhatmaSummary(c, data, tracker.activeKhatma.khatmaNumber, tracker.activeKhatma.durationInDays) } }
                here?.let { here ->
                    item {
                        Gap {
                            ContinueBanner(c, here) {
                                onNavigateToPage(currentPage)
                                onBack()
                            }
                        }
                    }
                }
                item {
                    Gap {
                        WeeklyStreak(
                            c = c,
                            current = tracker.currentStreak,
                            longest = tracker.longestStreak,
                            days = data.weekly,
                            onAdd = { showAddSession = true },
                            onSelectDay = { selectedDayForDetail = it },
                        )
                    }
                }
                item { Gap { DailyChart(c, data.days) { selectedDayForDetail = it } } }
                if (data.days.isNotEmpty()) item { Gap { DailyHistory(c, data.days) { selectedDayForDetail = it } } }
                item {
                    SurahSection(
                        c = c,
                        counts = data.surahCounts,
                        search = search,
                        onSearch = { search = it },
                        filter = filter,
                        onFilter = { filter = it },
                    )
                }
                if (filtered.isEmpty()) {
                    item { EmptySurahs(c) }
                } else {
                    items(filtered, key = { it.surahNumber }) { progress ->
                        Box(Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp)) {
                            SwipeSurahRow(
                                c = c,
                                progress = progress,
                                onSelect = {
                                    syncScope.launch {
                                        val surah = surahs.firstOrNull { it.number == progress.surahNumber }
                                        val page = surah?.let { tracker.nextUnreadPage(context, it) } ?: progress.firstPage
                                        onNavigateToPage(page)
                                        onBack()
                                    }
                                },
                                onToggle = {
                                    saveEdit {
                                        tracker.markSurahCompleted(
                                            surahNumber = progress.surahNumber,
                                            completed = !progress.isCompleted,
                                            surahAyahCounts = surahAyahCounts,
                                            pageResolver = { s, a -> loadedIndex.page(AyahKey(s, a)) ?: 1 },
                                        )
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAddSession) {
        AddReadingSessionDialog(
            surahs = surahs,
            surahAyahCounts = surahAyahCounts,
            fixedDateLabel = null,
            onDismiss = { showAddSession = false },
            onSaveSession = { fromSurah, fromAyah, toSurah, toAyah, sessionDate, duration ->
                saveEdit {
                    tracker.recordManualSession(
                        fromSurah = fromSurah,
                        fromAyah = fromAyah,
                        toSurah = toSurah,
                        toAyah = toAyah,
                        sessionDate = sessionDate,
                        durationMinutes = duration,
                        surahAyahCounts = surahAyahCounts,
                        pageResolver = { s, a -> loadedIndex.page(AyahKey(s, a)) ?: 1 },
                    )
                }
            },
            onSavePageSession = { fromPage, toPage, sessionDate, duration ->
                saveEdit {
                    tracker.recordManualPageRangeSession(
                        fromPage = fromPage,
                        toPage = toPage,
                        sessionDate = sessionDate,
                        durationMinutes = duration,
                        pageAyahsResolver = loadedIndex::ayatOnPage,
                    )
                }
            },
        )
    }

    selectedDayForDetail?.let { dayKey ->
        KhatmaStatsDayDetailDialog(
            c = c,
            dateString = dayKey,
            progress = data.days.firstOrNull { it.dateString == dayKey },
            tracker = tracker,
            surahs = surahs,
            surahAyahCounts = surahAyahCounts,
            quranIndex = loadedIndex,
            onDismiss = { selectedDayForDetail = null },
            onSavedAndSynced = { tick++ },
        )
    }
}

// MARK: - Palette (the iOS AppColors, light and dark)

@Immutable
internal data class KhatmaStatsColors(val dark: Boolean) {
    val progress = if (dark) Color(0xFF5FD38D) else Color(0xFF1A7340)
    val progressFill = if (dark) Color(0xFF23854D) else Color(0xFF1A7340)
    val caution = if (dark) Color(0xFFF7A65E) else Color(0xFFA14D07)
    val cautionFill = if (dark) Color(0xFFA8530C) else Color(0xFFA14D07)
    val info = if (dark) Color(0xFF80B4FF) else Color(0xFF1B5FC1)
    val insight = if (dark) Color(0xFFC3A5F7) else Color(0xFF6A3DB0)
    val danger = if (dark) Color(0xFFFF8A8A) else Color(0xFFB4232A)

    val background = if (dark) Color(0xFF000000) else Color(0xFFF2F2F7)
    val card = if (dark) Color(0xFF1C1C1E) else Color(0xFFFFFFFF)
    val cardInset = if (dark) Color(0xFF2C2C2E) else Color(0xFFF2F2F7)
    val fill = if (dark) Color(0x3D767680) else Color(0x1F767680)
    val label = if (dark) Color(0xFFFFFFFF) else Color(0xFF000000)
    val secondary = if (dark) Color(0x99EBEBF5) else Color(0x993C3C43)
    val tertiary = if (dark) Color(0x4DEBEBF5) else Color(0x4D3C3C43)
    val separator = if (dark) Color(0x59545458) else Color(0x4A3C3C43)
    val segmentSelected = if (dark) Color(0xFF636366) else Color(0xFFFFFFFF)
}

private enum class KhatmaTier {
    LOW, MEDIUM, HIGH;

    fun color(c: KhatmaStatsColors) = when (this) { LOW -> c.danger; MEDIUM -> c.caution; HIGH -> c.progress }

    companion object {
        fun of(percentage: Double) = if (percentage >= 75.0) HIGH else if (percentage >= 34.0) MEDIUM else LOW
    }
}

private fun Modifier.glow(color: Color, radius: Dp, shape: Shape): Modifier =
    this.shadow(radius, shape, ambientColor = color, spotColor = color)

private fun Modifier.card(c: KhatmaStatsColors, radius: Int = 18, stroke: Color? = null): Modifier {
    val shape = RoundedCornerShape(radius.dp)
    val filled = this.clip(shape).background(c.card)
    return if (stroke != null) filled.border(BorderStroke(1.dp, stroke), shape) else filled
}

/** The 20 dp the iOS stack leaves between its cards. */
@Composable
private fun Gap(content: @Composable () -> Unit) {
    Column(Modifier.padding(bottom = 20.dp)) { content() }
}

@Composable
private fun StatsText(
    text: String,
    size: Float,
    color: Color,
    modifier: Modifier = Modifier,
    weight: FontWeight = FontWeight.Normal,
    maxLines: Int = Int.MAX_VALUE,
    align: TextAlign = TextAlign.Start,
) {
    val lineHeight = with(LocalDensity.current) { (size * 1.25f).sp.toDp() }
    // The Arabic font's own line box is about 1.7 times its size; a one-line text keeps the 1.25 line height the iOS
    // screen has, centred on its glyphs, so the cards come out the same height as on the iPhone.
    val box = if (maxLines == 1) modifier.height(lineHeight).wrapContentHeight(Alignment.CenterVertically, unbounded = true) else modifier
    Text(
        text = text,
        modifier = box,
        color = color,
        fontSize = size.sp,
        fontWeight = weight,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        textAlign = align,
        style = TextStyle(
            lineHeight = (size * 1.25f).sp,
            platformStyle = PlatformTextStyle(includeFontPadding = false),
            lineHeightStyle = LineHeightStyle(alignment = LineHeightStyle.Alignment.Center, trim = LineHeightStyle.Trim.Both),
        ),
    )
}

// MARK: - Formatting

private fun indic(value: Int): String = indic(value.toString())

private fun indic(text: String): String = text.map { if (it in '0'..'9') ('٠' + (it - '0')) else it }.joinToString("")

private fun number(value: Double, precision: Int = 1): String {
    val scale = when (precision) { 3 -> 1000.0; 2 -> 100.0; else -> 10.0 }
    val rounded = (value * scale).roundToInt() / scale
    val text = when {
        rounded == 0.0 && value > 0 -> "<${1 / scale}"
        rounded == floor(rounded) -> rounded.toInt().toString()
        else -> rounded.toString()
    }
    return indic(text).replace('.', '٫')
}

private fun duration(seconds: Int): String {
    if (seconds <= 0) return "—"
    val hours = seconds / 3600
    val minutes = (seconds % 3600) / 60
    return when {
        hours > 0 && minutes > 0 -> "${indic(hours)} س ${indic(minutes)} د"
        hours > 0 -> "${indic(hours)} س"
        else -> "${indic(max(1, minutes))} د"
    }
}

private fun lifetimeDuration(seconds: Int): String {
    val hours = seconds / 3600
    val minutes = (seconds % 3600) / 60
    return when {
        hours > 0 && minutes > 0 -> "${indic(hours)} س و ${indic(minutes)} د"
        hours > 0 -> "${indic(hours)} ساعة"
        else -> "${indic(max(1, minutes))} دقيقة"
    }
}

private val arabicLocale = Locale("ar")

/** The summary figure as iOS prints it with the `ar` locale: Western digits, at most one decimal («١٫٢» is «1.2%»). */
internal fun khatmaStatsPercentText(percent: Double): String =
    String.format(Locale.US, "%.1f", percent.coerceIn(0.0, 100.0)).removeSuffix(".0") + "%"

private fun fullDate(date: LocalDate): String = khatmaStatsFormatFullDate(date)

private fun shortWeekday(day: DayOfWeek): String = day.getDisplayName(DateTextStyle.SHORT, arabicLocale)

// MARK: - Data

@Immutable
internal data class KhatmaStatsSurahCounts(
    val all: Int,
    val remaining: Int,
    val completed: Int,
    val started: Int,
) {
    fun count(filter: SurahProgressFilter): Int = when (filter) {
        SurahProgressFilter.ALL -> all
        SurahProgressFilter.REMAINING -> remaining
        SurahProgressFilter.COMPLETED -> completed
        SurahProgressFilter.STARTED -> started
    }

    companion object {
        fun from(surahs: List<SurahProgress>): KhatmaStatsSurahCounts {
            var completed = 0
            var started = 0
            for (surah in surahs) {
                if (surah.isCompleted) completed++
                else if (surah.isStarted) started++
            }
            return KhatmaStatsSurahCounts(
                all = surahs.size,
                remaining = surahs.size - completed,
                completed = completed,
                started = started,
            )
        }
    }
}

@Immutable
internal data class KhatmaStatsData(
    val totalQuranAyahs: Int,
    val ayahsRead: Int,
    val pagesRead: Int,
    val percent: Double,
    val lifetimeAyahs: Int,
    val lifetimeSeconds: Int,
    val completedKhatmas: Int,
    val totalDays: Int,
    val weekly: List<WeeklyDayStatus>,
    val days: List<KhatmaStatsDailyProgress>,
    val surahs: List<SurahProgress>,
    val surahCounts: KhatmaStatsSurahCounts = KhatmaStatsSurahCounts.from(surahs),
)

private const val TOTAL_PAGES = 604

private inline fun <T> withReadOnlyTransaction(dbPath: String, block: (SQLiteDatabase) -> T): T {
    val db = SQLiteDatabase.openDatabase(dbPath, null, SQLiteDatabase.OPEN_READONLY)
    return try {
        runCatching { db.rawQuery("PRAGMA busy_timeout = 2000", null).use { it.moveToFirst() } }
        db.rawQuery("BEGIN DEFERRED", null).use { it.moveToFirst() }
        try {
            val result = block(db)
            db.rawQuery("COMMIT", null).use { it.moveToFirst() }
            result
        } catch (failure: Throwable) {
            runCatching { db.rawQuery("ROLLBACK", null).use { it.moveToFirst() } }
            throw failure
        }
    } finally {
        db.close()
    }
}

/** The Mushaf page count of the khatma, from the page stored with each read ayah (the iOS `readPagesCount`). */
private fun readPagesCount(db: SQLiteDatabase, khatmaId: String, ayahsRead: Int): Int = try {
    db.rawQuery("SELECT COUNT(DISTINCT page) FROM khatma_read_ayahs WHERE khatma_id = ?", arrayOf(khatmaId)).use { cursor ->
        if (cursor.moveToFirst()) cursor.getInt(0) else 0
    }
} catch (_: Exception) {
    ayahsRead * TOTAL_PAGES / 6236
}

private fun loadWeeklyDays(db: SQLiteDatabase, today: LocalDate = LocalDate.now()): List<WeeklyDayStatus> {
    val sevenDaysAgo = today.minusDays(6)
    val startStr = sevenDaysAgo.format(DateTimeFormatter.ISO_LOCAL_DATE)
    val endStr = today.format(DateTimeFormatter.ISO_LOCAL_DATE)
    val readSet = mutableSetOf<String>()
    val secondsMap = mutableMapOf<String, Int>()
    db.rawQuery(
        "SELECT date_string, seconds_read, ayahs_read, pages_read FROM reading_days WHERE date_string >= ? AND date_string <= ?",
        arrayOf(startStr, endStr),
    ).use { cursor ->
        while (cursor.moveToNext()) {
            val dateStr = cursor.getString(0)
            readSet.add(dateStr)
            var sec = cursor.getInt(1)
            val ayahs = cursor.getInt(2)
            val pages = cursor.getInt(3)
            if (sec == 0) {
                if (ayahs > 0) sec = ayahs * 20
                else if (pages > 0) sec = pages * 75
            }
            secondsMap[dateStr] = sec
        }
    }
    return (0..6).map { offset ->
        val d = sevenDaysAgo.plusDays(offset.toLong())
        val dateStr = d.format(DateTimeFormatter.ISO_LOCAL_DATE)
        WeeklyDayStatus(
            dateString = dateStr,
            dayNameAr = d.dayOfWeek.getDisplayName(DateTextStyle.FULL, arabicLocale),
            dayNumber = d.dayOfMonth.toString(),
            isRead = readSet.contains(dateStr),
            isToday = d == today,
            readingSeconds = secondsMap[dateStr] ?: 0,
        )
    }
}

private fun loadLifetimeReadAyahsCount(db: SQLiteDatabase): Int =
    db.rawQuery("SELECT COUNT(*) FROM khatma_read_ayahs", null).use { cursor ->
        if (cursor.moveToFirst()) cursor.getInt(0) else 0
    }

private fun loadLifetimeReadingSeconds(db: SQLiteDatabase): Int =
    db.rawQuery(
        "SELECT COALESCE(SUM(seconds_read), 0), COALESCE(SUM(ayahs_read), 0), COALESCE(SUM(pages_read), 0) FROM reading_days",
        null,
    ).use { cursor ->
        if (cursor.moveToFirst()) {
            val totalSec = cursor.getInt(0)
            val fallbackAyahs = cursor.getInt(1)
            val fallbackPages = cursor.getInt(2)
            if (totalSec > 0) totalSec
            else if (fallbackAyahs > 0) fallbackAyahs * 20
            else if (fallbackPages > 0) fallbackPages * 75
            else 0
        } else 0
    }

/** 0…100 counted in Mushaf pages, and below 100 until every ayah has been read (the iOS `KhatmaProgress.percent`). */
internal fun khatmaPercent(pagesRead: Int, allAyahsRead: Boolean): Double =
    if (allAyahsRead) 100.0 else min(min(max(pagesRead, 0), TOTAL_PAGES).toDouble() / TOTAL_PAGES * 100, 99.0)

/**
 * Keeps the last computed statistics per khatma for the life of the process, so reopening the
 * screen shows them at once while a fresh load runs in the background.
 */
internal object KhatmaStatsCache {
    @Volatile private var last: Pair<String, KhatmaStatsData>? = null

    /** The bundled Mushaf's ayah index, which never changes while the app runs. */
    @Volatile var index: QuranIndex? = null

    fun get(khatmaId: String): KhatmaStatsData? = last?.takeIf { it.first == khatmaId }?.second

    /** Loads off the caller's thread context (call on IO), stores and returns the result. */
    fun load(tracker: ReadingTracker, surahs: List<Surah>, index: QuranIndex): KhatmaStatsData {
        val start = System.nanoTime()
        val khatmaId = tracker.activeKhatma.id
        val data = loadKhatmaStats(tracker, surahs, index)
        last = khatmaId to data
        android.util.Log.d("QiraatPerf", "khatma_stats=${(System.nanoTime() - start) / 1_000_000}ms")
        return data
    }

    internal fun clear() { last = null }
}

internal fun loadKhatmaStats(
    tracker: ReadingTracker,
    surahs: List<Surah>,
    index: QuranIndex,
    today: LocalDate = LocalDate.now(),
): KhatmaStatsData {
    val khatma = tracker.activeKhatma
    val ayahsRead = tracker.totalAyahsRead
    val total = surahs.sumOf { it.ayahCount }.takeIf { it > 0 } ?: 6236
    return withReadOnlyTransaction(tracker.db.databaseFile.path) { db ->
        val pages = readPagesCount(db, khatma.id, ayahsRead)
        val surahReadCounts = db.rawQuery(
            "SELECT surah, COUNT(*) FROM khatma_read_ayahs WHERE khatma_id = ? GROUP BY surah",
            arrayOf(khatma.id),
        ).use { data ->
            buildMap { while (data.moveToNext()) put(data.getInt(0), data.getInt(1)) }
        }
        val lifetimeAyahs = max(ayahsRead, loadLifetimeReadAyahsCount(db))
        val lifetimeSeconds = loadLifetimeReadingSeconds(db)
        val weekly = loadWeeklyDays(db, today)
        val days = loadDailyProgress(db, index)
        val surahProgress = surahs.map { surah ->
            SurahProgress(surah.number, surah.name, surahReadCounts[surah.number] ?: 0, surah.ayahCount, surah.firstPage)
        }
        val percent = khatmaPercent(pages, ayahsRead >= total)
        KhatmaStatsData(
            totalQuranAyahs = total,
            ayahsRead = ayahsRead,
            pagesRead = pages,
            percent = percent,
            lifetimeAyahs = lifetimeAyahs,
            lifetimeSeconds = lifetimeSeconds,
            completedKhatmas = tracker.completedKhatmasCount,
            totalDays = tracker.totalReadingDays,
            weekly = weekly,
            days = days,
            surahs = surahProgress,
            surahCounts = KhatmaStatsSurahCounts.from(surahProgress),
        )
    }
}

@Immutable
internal data class KhatmaPlace(val surahName: String, val ayah: Int?, val page: Int)

/** The page's first line, which may continue an ayah begun on the previous page (`pages.first_ayah_key`). */
private fun currentPlace(context: Context, page: Int, surahs: List<Surah>): KhatmaPlace? {
    val fallback = surahs.lastOrNull { it.firstPage <= page } ?: surahs.firstOrNull() ?: return null
    return try {
        MushafDatabase.open(MushafDatabase.installBundledDatabase(context)).use { database ->
            val first = database.page(page).metadata.firstAyah
            val surah = surahs.firstOrNull { it.number == first.surah } ?: fallback
            KhatmaPlace(surah.name, first.ayah, page)
        }
    } catch (_: Exception) {
        KhatmaPlace(fallback.name, null, page)
    }
}

// MARK: - Top bar

@Composable
private fun StatsTopBar(c: KhatmaStatsColors, onBack: () -> Unit, onAdd: () -> Unit) {
    // The iPhone sheet: the title at the start, one capsule with «+» and «تم» at the end.
    Row(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        StatsText("إحصائيات القراءة والختمة", 17f, c.label, Modifier.weight(1f), FontWeight.SemiBold, 1)
        Row(
            Modifier.height(48.dp).shadow(2.dp, CircleShape).clip(CircleShape).background(c.card),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(48.dp).clickable(onClick = onAdd), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Add, "أضف جلسة", tint = c.progress, modifier = Modifier.size(22.dp))
            }
            Box(
                Modifier.height(48.dp).clickable(role = Role.Button, onClick = onBack).padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                StatsText("تم", 17f, c.label, weight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}

// MARK: - Progress bar

@Composable
private fun StatsProgress(c: KhatmaStatsColors, fraction: Double, color: Color, glowRadius: Dp, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(50)
    Box(modifier.fillMaxWidth().height(4.dp).clip(shape).background(c.fill)) {
        val f = fraction.coerceIn(0.0, 1.0).toFloat()
        if (f > 0f) {
            Box(Modifier.fillMaxWidth(f).fillMaxHeight().clip(shape).background(color))
        }
    }
}

// MARK: - Summary

@Composable
private fun KhatmaSummary(c: KhatmaStatsColors, d: KhatmaStatsData, khatmaNumber: Int, daysSinceStart: Int) {
    val tier = KhatmaTier.of(d.percent)
    val fraction = (d.percent / 100).coerceIn(0.0, 1.0)
    Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().card(c, 14).padding(18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            StatsText("الختمة الحالية (${indic(khatmaNumber)})", 15f, c.secondary)
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StatsText(khatmaStatsPercentText(fraction * 100), 34f, tier.color(c), weight = FontWeight.SemiBold)
                StatsText("من القرآن", 15f, c.secondary, Modifier.padding(bottom = 5.dp))
            }
            StatsProgress(c, fraction, tier.color(c), 4.dp)
            StatsText(
                "${indic(d.pagesRead)} من ٦٠٤ صفحة، بقي ${indic(max(0, TOTAL_PAGES - d.pagesRead))} · ${indic(d.ayahsRead)} من ${indic(d.totalQuranAyahs)} آية",
                13f,
                c.secondary,
            )
        }
        HorizontalDivider(color = c.separator, thickness = 0.5.dp)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Figure(c, "وقت التلاوة الكلي", lifetimeDuration(d.lifetimeSeconds))
            Figure(c, "أيام التلاوة", "${indic(d.totalDays)} يوم")
            Figure(c, "الآيات المقروءة", "${indic(d.lifetimeAyahs)} آية")
            Figure(c, "الختمات المكتملة", indic(d.completedKhatmas))
            // Android only: how long the current khatma has been running.
            Figure(c, "مدة الختمة الحالية", "${indic(daysSinceStart)} يوم")
        }
    }
}

@Composable
private fun Figure(c: KhatmaStatsColors, title: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        StatsText(title, 15f, c.secondary, Modifier.weight(1f))
        StatsText(value, 15f, c.label, weight = FontWeight.SemiBold, maxLines = 1)
    }
}

// MARK: - Continue reading

@Composable
private fun ContinueBanner(c: KhatmaStatsColors, place: KhatmaPlace, onClick: () -> Unit) {
    val line = buildString {
        append("سورة ${place.surahName}")
        place.ayah?.let { append("، آية $it") }
        append(" • ص ${place.page}")
    }
    Row(
        Modifier.padding(horizontal = 16.dp).fillMaxWidth().card(c, 16, c.progress.copy(alpha = 0.25f)).clickable(onClick = onClick).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(c.progress.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.AutoStories, null, tint = c.progress, modifier = Modifier.size(22.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            StatsText("تابع القراءة", 16f, c.label, weight = FontWeight.Bold)
            StatsText(line, 12f, c.secondary)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = c.secondary, modifier = Modifier.size(18.dp))
    }
}

// MARK: - Weekly streak

private enum class KhatmaHeat {
    NONE, LIGHT, MEDIUM, HIGH, DEEP;

    fun fill(c: KhatmaStatsColors) = when (this) {
        NONE -> Color.Transparent
        LIGHT -> c.progress.copy(alpha = 0.32f)
        MEDIUM -> c.progress.copy(alpha = 0.65f)
        HIGH -> c.progress
        DEEP -> c.progressFill
    }

    fun text(c: KhatmaStatsColors) = if (this == NONE) c.secondary else if (this == LIGHT) c.label else Color.White

    fun shadow(c: KhatmaStatsColors) = when (this) {
        NONE -> Color.Transparent
        LIGHT -> c.progress.copy(alpha = 0.18f)
        MEDIUM -> c.progress.copy(alpha = 0.32f)
        HIGH -> c.progress.copy(alpha = 0.45f)
        DEEP -> c.progress.copy(alpha = 0.60f)
    }

    val radius: Dp get() = when (this) { NONE -> 0.dp; LIGHT -> 1.5.dp; MEDIUM -> 3.dp; HIGH -> 4.dp; DEEP -> 5.dp }

    companion object {
        fun of(seconds: Int, isRead: Boolean) = when {
            !isRead -> NONE
            seconds <= 600 -> LIGHT
            seconds <= 1800 -> MEDIUM
            seconds <= 3600 -> HIGH
            else -> DEEP
        }
    }
}

@Composable
private fun WeeklyStreak(
    c: KhatmaStatsColors,
    current: Int,
    longest: Int,
    days: List<WeeklyDayStatus>,
    onAdd: () -> Unit,
    onSelectDay: (String) -> Unit,
) {
    Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().card(c, 18).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.LocalFireDepartment, null, tint = c.caution, modifier = Modifier.size(28.dp))
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                StatsText("$current يوم مداومة", 17f, c.label, weight = FontWeight.Bold)
                StatsText("أطول مدة مداومة: $longest يوم", 12f, c.secondary)
            }
            Box(
                Modifier.minTouchTarget().clickable(role = Role.Button, onClick = onAdd),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    Modifier.clip(CircleShape).background(c.progress.copy(alpha = 0.14f)).padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(Icons.Filled.Add, null, tint = c.progress, modifier = Modifier.size(14.dp))
                    StatsText("جلسة", 12f, c.progress, weight = FontWeight.Bold)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            days.forEach { day ->
                val heat = KhatmaHeat.of(day.readingSeconds, day.isRead)
                Column(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onSelectDay(day.dateString) }
                        .semantics(mergeDescendants = true) {
                            contentDescription = ReaderAccessibility.weeklyDayLabel(day.dayNameAr, day.isRead, day.formattedDuration)
                        }
                        .padding(vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    StatsText(day.dayNameAr.take(3), 11f, if (day.isToday) c.progress else c.secondary, weight = FontWeight.Medium, maxLines = 1)
                    Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                        if (day.isRead) {
                            Box(Modifier.size(32.dp).glow(heat.shadow(c), heat.radius, CircleShape).clip(CircleShape).background(heat.fill(c)))
                            StatsText(day.dayNumber, 12f, heat.text(c), weight = FontWeight.Bold, maxLines = 1)
                        } else {
                            Box(Modifier.size(32.dp).border(1.5.dp, if (day.isToday) c.progress else c.fill, CircleShape))
                            StatsText(day.dayNumber, 12f, if (day.isToday) c.progress else c.secondary, weight = if (day.isToday) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
                        }
                    }
                    Box(Modifier.size(4.dp).clip(CircleShape).background(if (day.isToday) c.progress else Color.Transparent))
                    StatsText(
                        day.formattedDuration,
                        11f,
                        if (day.isRead) c.label else c.secondary.copy(alpha = 0.5f),
                        weight = if (day.isRead) FontWeight.Bold else FontWeight.Normal,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

// MARK: - Daily chart

private enum class KhatmaChartMetric(val title: String, val unit: String, val emptyMaximum: Double) {
    AYAHS("الآيات", "آية", 50.0), PAGES("الصفحات", "صفحة", 10.0), JUZ("الأجزاء", "جزء", 1.0);

    fun tint(c: KhatmaStatsColors) = when (this) { AYAHS -> c.progress; PAGES -> c.info; JUZ -> c.insight }

    fun formatted(value: Double) = "${number(value, if (this == AYAHS) 1 else 2)} $unit"
}

private enum class KhatmaChartRange(val days: Int, val title: String, val stride: Int) {
    D7(7, "٧ أيام", 1), D14(14, "١٤ يومًا", 2), D30(30, "٣٠ يومًا", 5)
}

@Immutable
private data class KhatmaChartPoint(
    val date: LocalDate,
    val key: String,
    val ayahs: Int,
    val pages: Double,
    val juz: Double,
    val seconds: Int,
    val isLegacy: Boolean,
) {
    fun value(metric: KhatmaChartMetric): Double = when (metric) {
        KhatmaChartMetric.AYAHS -> ayahs.toDouble()
        KhatmaChartMetric.PAGES -> pages
        KhatmaChartMetric.JUZ -> juz
    }
}

/** One point per calendar day of the range ending today, oldest first; days without a record are zero. */
private fun chartPoints(range: KhatmaChartRange, records: List<KhatmaStatsDailyProgress>, today: LocalDate = LocalDate.now()): List<KhatmaChartPoint> {
    val byDay = records.associateBy { it.dateString }
    return (range.days - 1 downTo 0).map { ago ->
        val day = today.minusDays(ago.toLong())
        val key = day.toString()
        val record = byDay[key]
        KhatmaChartPoint(day, key, record?.ayahs ?: 0, record?.pages ?: 0.0, record?.juz ?: 0.0,
            record?.seconds ?: 0, record?.isLegacy == true)
    }
}

private fun axisMaximum(points: List<KhatmaChartPoint>, metric: KhatmaChartMetric): Double {
    val peak = points.maxOfOrNull { it.value(metric) } ?: 0.0
    if (peak <= 0) return metric.emptyMaximum
    if (metric != KhatmaChartMetric.AYAHS && peak < 1) {
        val step = Math.pow(10.0, floor(kotlin.math.log10(peak))) / 2
        return ceil(peak * 1.15 / step) * step
    }
    return when (metric) {
        KhatmaChartMetric.JUZ -> max(1.0, ceil(peak * 1.15 * 2) / 2)
        else -> max(5.0, ceil(peak * 1.15))
    }
}

private fun axisStep(maximum: Double): Double {
    val steps = doubleArrayOf(0.001, 0.0025, 0.005, 0.01, 0.025, 0.05, 0.1, 0.25, 0.5, 1.0, 2.0, 2.5, 5.0, 10.0, 20.0, 25.0, 50.0, 100.0, 200.0, 500.0)
    return steps.firstOrNull { maximum / it <= 4.5 } ?: 1000.0
}

@Composable
private fun DailyChart(c: KhatmaStatsColors, days: List<KhatmaStatsDailyProgress>, onSelectDay: (String) -> Unit) {
    val context = LocalContext.current
    val preferences = remember { context.getSharedPreferences("reading_chart", Context.MODE_PRIVATE) }
    var metric by remember { mutableStateOf(KhatmaChartMetric.entries.firstOrNull { it.name == preferences.getString("metric", null) } ?: KhatmaChartMetric.PAGES) }
    var range by remember { mutableStateOf(KhatmaChartRange.entries.firstOrNull { it.name == preferences.getString("range", null) } ?: KhatmaChartRange.D7) }
    var selected by remember { mutableStateOf<String?>(null) }

    val points = remember(range, days) { chartPoints(range, days) }
    val selectedPoint = remember(points, selected) { points.firstOrNull { it.key == selected } }
    val tint = metric.tint(c)
    val total = remember(points, metric) { points.sumOf { it.value(metric) } }
    val average = if (points.isEmpty()) 0.0 else total / points.size
    val peak = remember(points, metric) { points.maxOfOrNull { it.value(metric) } ?: 0.0 }

    Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().card(c, 18).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.BarChart, null, tint = tint, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                StatsText("معدل القراءة اليومي", 17f, c.label, weight = FontWeight.Bold)
                StatsText("ما قرأته كل يوم بالآيات أو الصفحات أو الأجزاء", 11f, c.secondary)
            }
            var menu by remember { mutableStateOf(false) }
            Box {
                Box(
                    Modifier
                        .minTouchTarget()
                        .clickable(role = Role.Button) { menu = true }
                        .semantics(mergeDescendants = true) {
                            contentDescription = "المدة"
                            stateDescription = range.title
                            role = Role.Button
                        }
                        .testTag("reading-chart-range"),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        Modifier.clip(CircleShape).background(c.cardInset).padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        StatsText(range.title, 12f, c.secondary, weight = FontWeight.SemiBold, maxLines = 1)
                        Icon(Icons.Filled.UnfoldMore, null, tint = c.secondary, modifier = Modifier.size(13.dp))
                    }
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    KhatmaChartRange.entries.forEach { option ->
                        DropdownMenuItem(
                            text = { Text((if (option == range) "✓  " else "     ") + option.title) },
                            onClick = {
                                range = option
                                selected = null
                                preferences.edit().putString("range", option.name).apply()
                                menu = false
                            },
                        )
                    }
                }
            }
        }

        Segmented(c, KhatmaChartMetric.entries.map { it.title }, metric.ordinal) {
            metric = KhatmaChartMetric.entries[it]
            preferences.edit().putString("metric", metric.name).apply()
        }

        Box(Modifier.fillMaxWidth().height(64.dp)) {
            if (selectedPoint != null) {
                Row(
                    Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)).background(tint.copy(alpha = 0.08f))
                        .border(1.dp, tint.copy(alpha = 0.28f), RoundedCornerShape(12.dp))
                        .clickable { onSelectDay(selectedPoint.key) }
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        StatsText(fullDate(selectedPoint.date), 12f, c.secondary, weight = FontWeight.SemiBold, maxLines = 1)
                        StatsText(metric.formatted(selectedPoint.value(metric)), 20f, tint, weight = FontWeight.Bold, maxLines = 1)
                    }
                    if (selectedPoint.seconds > 0) {
                        Row(
                            Modifier.clip(RoundedCornerShape(8.dp)).background(c.info.copy(alpha = 0.12f)).padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(Icons.Filled.Schedule, null, tint = c.info, modifier = Modifier.size(12.dp))
                            StatsText(duration(selectedPoint.seconds), 12f, c.info, weight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = tint, modifier = Modifier.size(16.dp))
                }
            } else {
                Row(
                    Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)).background(c.cardInset).padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SummaryColumn(c, "المعدل اليومي", metric.formatted(average), tint, Modifier.weight(1f))
                    Box(Modifier.width(0.5.dp).height(28.dp).background(c.separator))
                    SummaryColumn(c, "الإجمالي", metric.formatted(total), c.label, Modifier.weight(1f))
                    Box(Modifier.width(0.5.dp).height(28.dp).background(c.separator))
                    SummaryColumn(c, "أعلى يوم", metric.formatted(peak), c.secondary, Modifier.weight(1f))
                }
            }
        }

        BarChart(c, points, metric, range, selected, tint) { selected = if (it == selected) null else it }
        if (points.any { it.isLegacy } && metric == KhatmaChartMetric.JUZ) {
            StatsText("الأجزاء في السجلات القديمة تقديرية.", 11f, c.secondary)
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.TouchApp, null, tint = c.secondary, modifier = Modifier.size(13.dp))
            Spacer(Modifier.width(6.dp))
            StatsText(
                if (selectedPoint != null) "المس العمود مرة أخرى لإلغاء التحديد" else "المس أي عمود لعرض تفاصيل ذلك اليوم",
                11f,
                c.secondary,
                Modifier.weight(1f),
            )
            if (selectedPoint != null) {
                Box(
                    Modifier.minTouchTarget().clickable(role = Role.Button) { selected = null },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("إلغاء التحديد", color = tint, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun SummaryColumn(c: KhatmaStatsColors, title: String, value: String, color: Color, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        StatsText(title, 11f, c.secondary, maxLines = 1)
        StatsText(value, 15f, color, weight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun Segmented(c: KhatmaStatsColors, options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().height(32.dp).clip(RoundedCornerShape(9.dp)).background(c.fill).padding(2.dp)) {
        options.forEachIndexed { index, title ->
            val on = index == selected
            Box(
                Modifier.weight(1f).fillMaxHeight().then(
                    if (on) Modifier.shadow(1.dp, RoundedCornerShape(7.dp)).clip(RoundedCornerShape(7.dp)).background(c.segmentSelected)
                    else Modifier.clip(RoundedCornerShape(7.dp)),
                ).clickable { onSelect(index) },
                contentAlignment = Alignment.Center,
            ) {
                StatsText(title, 13f, c.label, weight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, align = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun BarChart(
    c: KhatmaStatsColors,
    points: List<KhatmaChartPoint>,
    metric: KhatmaChartMetric,
    range: KhatmaChartRange,
    selected: String?,
    tint: Color,
    onTap: (String) -> Unit,
) {
    val density = LocalDensity.current
    val maximum = remember(points, metric) { axisMaximum(points, metric) }
    val step = remember(maximum) { axisStep(maximum) }
    val labelPaint = remember(c.dark, density.density) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = c.secondary.toArgb()
            textSize = 11f * density.density
        }
    }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val axisPad = with(density) { 34.dp.toPx() }
    val topPad = with(density) { 6.dp.toPx() }
    val bottomPad = with(density) { 22.dp.toPx() }
    val chartHeightPx = with(density) { 190.dp.toPx() }
    val bottomY = chartHeightPx - bottomPad
    val gridPathEffect = remember(density.density) {
        with(density) { PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 3.dp.toPx())) }
    }
    val gridLineColor = remember(c) { c.secondary.copy(alpha = 0.2f) }
    val solidBarBrush = remember(tint, topPad, bottomY) {
        Brush.verticalGradient(
            colors = listOf(tint, tint.copy(alpha = 0.78f)),
            startY = topPad,
            endY = bottomY,
        )
    }
    val dimmedBarBrush = remember(tint, topPad, bottomY) {
        Brush.verticalGradient(
            colors = listOf(tint.copy(alpha = 0.35f), tint.copy(alpha = 0.35f * 0.78f)),
            startY = topPad,
            endY = bottomY,
        )
    }
    val gridTicks = remember(maximum, step) {
        val precision = if (maximum < 0.1) 3 else 2
        buildList {
            var tick = 0.0
            while (tick <= maximum + 1e-9) {
                add(tick to number(tick, precision))
                tick += step
            }
        }
    }
    val dayLabels = remember(points, range) {
        points.mapIndexed { index, point ->
            if (index % range.stride == 0) {
                if (range == KhatmaChartRange.D7) shortWeekday(point.date.dayOfWeek) else point.date.dayOfMonth.toString()
            } else {
                null
            }
        }
    }
    Canvas(
        Modifier.fillMaxWidth().height(190.dp).pointerInput(points, selected, rtl) {
            detectTapGestures { offset ->
                val slot = (size.width - axisPad) / points.size
                val x = if (rtl) size.width - offset.x else offset.x
                val index = floor((x - axisPad) / slot).toInt()
                if (index in points.indices) onTap(points[index].key)
            }
        },
    ) {
        val top = topPad
        val bottom = size.height - bottomPad
        val plotHeight = bottom - top
        val slot = (size.width - axisPad) / points.size
        // Distances are measured from the value axis; in RTL the axis is on the right and time runs leftwards.
        fun mirrored(x: Float) = if (rtl) size.width - x else x
        val native = drawContext.canvas.nativeCanvas
        val strokeWidth = 0.5.dp.toPx()
        val labelOffsetX = mirrored(axisPad - 6.dp.toPx())
        val labelOffsetY = 4.dp.toPx()

        // Dashed grid lines and the value axis.
        labelPaint.textAlign = if (rtl) Paint.Align.LEFT else Paint.Align.RIGHT
        for ((tick, label) in gridTicks) {
            val y = bottom - (tick / maximum * plotHeight).toFloat()
            drawLine(
                color = gridLineColor,
                start = Offset(mirrored(axisPad), y),
                end = Offset(mirrored(size.width), y),
                strokeWidth = strokeWidth,
                pathEffect = gridPathEffect,
            )
            native.drawText(label, labelOffsetX, y + labelOffsetY, labelPaint)
        }

        // Bars: the picked day stays solid, the others fade.
        val barWidth = slot * if (range == KhatmaChartRange.D30) 0.62f else 0.66f
        val radius = if (range == KhatmaChartRange.D30) 2.5.dp.toPx() else 5.dp.toPx()
        val cornerRadius = CornerRadius(radius, radius)
        points.forEachIndexed { index, point ->
            val value = point.value(metric)
            if (value > 0) {
                val h = (value / maximum * plotHeight).toFloat()
                val start = axisPad + slot * index + (slot - barWidth) / 2
                val x = if (rtl) mirrored(start + barWidth) else start
                val brush = if (selected == null || selected == point.key) solidBarBrush else dimmedBarBrush
                drawRoundRect(
                    brush = brush,
                    topLeft = Offset(x, bottom - h),
                    size = Size(barWidth, h),
                    cornerRadius = cornerRadius,
                )
            }
        }

        // Day labels.
        labelPaint.textAlign = Paint.Align.CENTER
        val dayLabelY = size.height - 4.dp.toPx()
        dayLabels.forEachIndexed { index, text ->
            if (text != null) {
                native.drawText(text, mirrored(axisPad + slot * index + slot / 2), dayLabelY, labelPaint)
            }
        }
    }
}

// MARK: - History

@Composable
private fun DailyHistory(c: KhatmaStatsColors, days: List<KhatmaStatsDailyProgress>, onSelectDay: (String) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().card(c, 18).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.CalendarMonth, null, tint = c.info, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            StatsText("سجل القراءة اليومي", 17f, c.label, Modifier.weight(1f), FontWeight.Bold)
            StatsText("${days.size} يوم", 12f, c.secondary, weight = FontWeight.Bold)
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            days.take(7).forEach { day ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(c.cardInset)
                        .clickable { onSelectDay(day.dateString) }
                        .padding(vertical = 8.dp, horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    StatsText(
                        day.formattedDate,
                        15f, c.label, Modifier.weight(1f), FontWeight.Medium, 1,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Icons.Filled.Schedule, null, tint = c.info, modifier = Modifier.size(12.dp))
                        StatsText(duration(day.seconds), 15f, c.info, weight = FontWeight.Bold, maxLines = 1)
                    }
                    StatsText("• ${number(day.pages, 2)} ص • ${indic(day.ayahs)} آية", 12f, c.secondary, maxLines = 1)
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = c.tertiary, modifier = Modifier.size(14.dp))
                }
            }
        }
    }
}

// MARK: - Surah section

@Composable
private fun SurahSection(
    c: KhatmaStatsColors,
    counts: KhatmaStatsSurahCounts,
    search: String,
    onSearch: (String) -> Unit,
    filter: SurahProgressFilter,
    onFilter: (SurahProgressFilter) -> Unit,
) {
    Column(Modifier.padding(top = 4.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                StatsText("الختم على حسب السورة", 20f, c.label, weight = FontWeight.Bold)
                StatsText("متابعة إنجاز كل سورة والمتبقي منها", 12f, c.secondary)
            }
            StatsText("${counts.completed} / 114", 15f, c.progress, weight = FontWeight.Bold)
        }

        Row(
            Modifier
                .padding(horizontal = 16.dp)
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(c.card)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Filled.Search, null, tint = c.secondary, modifier = Modifier.size(20.dp))
            Box(Modifier.weight(1f)) {
                if (search.isEmpty()) StatsText("تصفية حسب الاسم أو الرقم...", 17f, c.tertiary, maxLines = 1)
                BasicTextField(
                    value = search,
                    onValueChange = onSearch,
                    singleLine = true,
                    textStyle = TextStyle(color = c.label, fontSize = 17.sp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (search.isNotEmpty()) {
                Box(
                    Modifier.size(48.dp).clickable(role = Role.Button) { onSearch("") },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.Cancel, "مسح التصفية", tint = c.secondary, modifier = Modifier.size(20.dp))
                }
            }
        }

        Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SurahProgressFilter.entries.forEach { option ->
                val count = counts.count(option)
                val on = option == filter
                Box(
                    Modifier
                        .weight(1f)
                        .minTouchTarget(minWidth = 48.dp, minHeight = 48.dp)
                        .clickable(role = Role.Button) { onFilter(option) }
                        .semantics(mergeDescendants = true) {
                            selected = on
                            role = Role.Button
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(CircleShape)
                            .background(if (on) c.progressFill else c.card)
                            .padding(horizontal = 6.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        StatsText(option.title, 12f, if (on) Color.White else c.label, weight = FontWeight.Bold, maxLines = 1)
                        Spacer(Modifier.width(3.dp))
                        StatsText("(${indic(count)})", 11f, if (on) Color.White else c.label, weight = FontWeight.Bold, maxLines = 1)
                    }
                }
            }
        }

        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Filled.PanTool, null, tint = c.secondary, modifier = Modifier.size(12.dp))
            StatsText("اسحب أي سورة لليمين لإكمالها أو إلغائها في الختمة", 11f, c.secondary)
        }
    }
}

@Composable
private fun EmptySurahs(c: KhatmaStatsColors) {
    Column(Modifier.fillMaxWidth().padding(vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Filled.Inbox, null, tint = c.secondary, modifier = Modifier.size(32.dp))
        StatsText("لا توجد سور مطابقة للتصفية", 15f, c.secondary, align = TextAlign.Center)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SwipeSurahRow(c: KhatmaStatsColors, progress: SurahProgress, onSelect: () -> Unit, onToggle: () -> Unit) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val view = LocalView.current
    val threshold = with(density) { 75.dp.toPx() }
    val limit = with(density) { 130.dp.toPx() }
    var drag by remember { mutableFloatStateOf(0f) }
    var passed by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    val label = if (progress.isCompleted) "إلغاء الإكمال" else "إكمال في الختمة"
    val icon = if (progress.isCompleted) Icons.Filled.Replay else Icons.Filled.CheckCircle

    var menu by remember { mutableStateOf(false) }
    val completeTitle = if (progress.isCompleted) "إلغاء إكمال السورة في الختمة" else "إكمال السورة في الختمة"
    val direction = LocalLayoutDirection.current

    Box(Modifier.fillMaxWidth().clip(shape)) {
        // Left and right here are physical, as the finger moves, whatever the layout direction.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(Modifier.matchParentSize().background(if (progress.isCompleted) c.cautionFill else c.progressFill)) {
                if (drag != 0f) {
                    Row(
                        Modifier.align(if (drag > 0) Alignment.CenterStart else Alignment.CenterEnd).padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (drag > 0) {
                            Icon(icon, null, tint = Color.White, modifier = Modifier.size(20.dp))
                            StatsText(label, 13f, Color.White, weight = FontWeight.Bold, maxLines = 1)
                        } else {
                            StatsText(label, 13f, Color.White, weight = FontWeight.Bold, maxLines = 1)
                            Icon(icon, null, tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
        }
        CompositionLocalProvider(LocalLayoutDirection provides direction) {
            Box(
                Modifier.absoluteOffset { IntOffset(drag.roundToInt(), 0) }
                    .pointerInput(progress.surahNumber, progress.isCompleted) {
                        detectHorizontalDragGestures(
                            onDragStart = { passed = false },
                            onDragEnd = {
                                val triggered = abs(drag) >= threshold
                                drag = 0f
                                passed = false
                                if (triggered) {
                                    view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                                    onToggle()
                                }
                            },
                            onDragCancel = {
                                drag = 0f
                                passed = false
                            },
                        ) { change, delta ->
                            change.consume()
                            drag = (drag + delta).coerceIn(-limit, limit)
                            val over = abs(drag) >= threshold
                            if (over && !passed) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            passed = over
                        }
                    }
                    .combinedClickable(
                        onClick = { if (drag == 0f) onSelect() else drag = 0f },
                        onLongClick = { menu = true },
                    )
                    .semantics { customActions = listOf(CustomAccessibilityAction(completeTitle) { onToggle(); true }) }
                    .testTag("surah-progress-row-${progress.surahNumber}"),
            ) {
                SurahRowContent(c, progress)
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(completeTitle) }, onClick = { menu = false; onToggle() })
                    DropdownMenuItem(text = { Text("متابعة القراءة") }, onClick = { menu = false; onSelect() })
                }
            }
        }
    }
}

@Composable
private fun SurahRowContent(c: KhatmaStatsColors, progress: SurahProgress) {
    val tier = KhatmaTier.of(progress.percentage)
    val tierColor = tier.color(c)
    val shape = RoundedCornerShape(14.dp)
    val stroke = when {
        progress.isCompleted -> tierColor.copy(alpha = 0.32f)
        progress.isStarted -> tierColor.copy(alpha = 0.14f)
        else -> Color.Transparent
    }
    Row(
        Modifier.fillMaxWidth().background(c.card).border(1.dp, stroke, shape).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.size(28.dp).clip(CircleShape).background(if (progress.isCompleted) tierColor.copy(alpha = 0.18f) else c.fill),
            contentAlignment = Alignment.Center,
        ) {
            StatsText(
                progress.surahNumber.toString(), 12f, if (progress.isCompleted) tierColor else c.secondary,
                weight = if (progress.isCompleted) FontWeight.Bold else FontWeight.Medium, maxLines = 1, align = TextAlign.Center,
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatsText(progress.surahName, 16f, c.label, Modifier.weight(1f), FontWeight.SemiBold, 1)
                StatsText("${progress.readAyahsCount}/${progress.totalAyahsCount}", 12f, c.secondary, maxLines = 1)
                StatsText("${progress.percentage.toInt()}%", 12f, if (progress.readAyahsCount > 0) tierColor else c.secondary, weight = FontWeight.Bold, maxLines = 1)
            }
            StatsProgress(c, progress.percentage / 100.0, tierColor, 2.5.dp)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                when {
                    progress.isCompleted -> {
                        Icon(Icons.Filled.CheckCircle, null, tint = c.progress, modifier = Modifier.size(11.dp))
                        StatsText("مكتملة • لم يبقَ شيء", 11f, c.progress, weight = FontWeight.Medium)
                    }
                    progress.isStarted -> {
                        Box(Modifier.size(6.dp).clip(CircleShape).background(tierColor))
                        StatsText("المتبقي: ${progress.remainingAyahsCount} آية", 11f, c.secondary)
                    }
                    else -> StatsText("المتبقي: ${progress.remainingAyahsCount} آية", 11f, c.secondary)
                }
            }
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = c.tertiary, modifier = Modifier.size(16.dp))
    }
}

// MARK: - Day detail (completed surahs, sessions, add/delete, save & sync)

internal data class KhatmaStatsCompletedSurah(
    val surahNumber: Int,
    val ayahs: List<Int>,
    val pages: List<Int>,
) {
    val minPage: Int get() = pages.firstOrNull() ?: 1
    val maxPage: Int get() = pages.lastOrNull() ?: minPage
}

internal data class KhatmaStatsDayEvent(
    val id: String,
    val ayahsRead: Int,
    val pagesRead: Int,
    val secondsRead: Int,
    val recordedAt: String,
)

internal data class KhatmaStatsPendingAdd(
    val id: String,
    val label: String,
    val items: List<Triple<Int, Int, Int>>,
    val pageCount: Int,
    val durationMinutes: Int,
)

internal data class KhatmaStatsDayDetailData(
    val dateString: String,
    val completedSurahs: List<KhatmaStatsCompletedSurah>,
    val events: List<KhatmaStatsDayEvent>,
    val legacy: KhatmaStatsDayEvent?,
)

internal data class KhatmaStatsDayTotals(val ayahs: Int, val pages: Double, val seconds: Int)

/** What the day will hold once the staged removals and additions are saved (the iOS `previewTotals`). */
internal fun khatmaStatsPreviewTotals(
    saved: KhatmaStatsDayTotals,
    day: KhatmaStatsDayDetailData,
    removedSurahs: Set<Int>,
    removedEvents: Set<String>,
    removeLegacy: Boolean,
    additions: List<KhatmaStatsPendingAdd>,
): KhatmaStatsDayTotals {
    var (ayahs, pages, seconds) = saved
    if (removedEvents.isNotEmpty() || removeLegacy) {
        val left = day.events.filter { it.id !in removedEvents } + listOfNotNull(day.legacy.takeIf { !removeLegacy })
        ayahs = left.sumOf { it.ayahsRead }
        pages = left.sumOf { it.pagesRead }.toDouble()
        seconds = left.sumOf { it.secondsRead }
    } else if (removedSurahs.isNotEmpty()) {
        val cut = day.completedSurahs.filter { it.surahNumber in removedSurahs }
        val next = max(0, ayahs - cut.sumOf { it.ayahs.size })
        seconds = if (ayahs > 0) (seconds * (next.toDouble() / ayahs)).roundToInt() else 0
        ayahs = next
        pages = max(0.0, pages - cut.sumOf { it.pages.size })
    }
    for (add in additions) {
        ayahs += add.items.size
        pages += add.pageCount
        seconds += max(60, add.durationMinutes * 60)
    }
    return KhatmaStatsDayTotals(ayahs, pages, seconds)
}

internal fun khatmaStatsPreviewJuz(totals: KhatmaStatsDayTotals): Double =
    if (totals.pages > 0) totals.pages / (TOTAL_PAGES / 30.0) else totals.ayahs / (6236.0 / 30.0)

/** The time a session was logged; «جلسة قراءة» when the stored text is not a timestamp. */
internal fun khatmaStatsEventTime(recordedAt: String, zone: ZoneId = ZoneId.systemDefault()): String = runCatching {
    DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(arabicLocale).withZone(zone).format(Instant.parse(recordedAt))
}.getOrDefault("جلسة قراءة")

internal fun khatmaStatsFormatRanges(sortedValues: List<Int>): String {
    if (sortedValues.isEmpty()) return ""
    val clean = sortedValues.distinct().sorted()
    val ranges = mutableListOf<Pair<Int, Int>>()
    var start = clean[0]
    var end = clean[0]
    for (i in 1 until clean.size) {
        val value = clean[i]
        if (value == end + 1) {
            end = value
        } else {
            ranges.add(start to end)
            start = value
            end = value
        }
    }
    ranges.add(start to end)
    return ranges.joinToString("، ") { (s, e) ->
        if (s == e) indic(s) else "${indic(s)}–${indic(e)}"
    }
}

internal fun khatmaStatsDayJuz(ayahs: Int, pages: Int): Double = when {
    pages > 0 -> pages / (604.0 / 30.0)
    ayahs > 0 -> ayahs / (6236.0 / 30.0)
    else -> 0.0
}

internal fun khatmaStatsResolvePageRangeItems(
    fromPage: Int,
    toPage: Int,
    quranIndex: QuranIndex,
): List<Triple<Int, Int, Int>> {
    val p1 = min(fromPage, toPage).coerceIn(1, TOTAL_PAGES)
    val p2 = max(fromPage, toPage).coerceIn(1, TOTAL_PAGES)
    return buildList {
        for (p in p1..p2) {
            for (k in quranIndex.ayatOnPage(p)) {
                add(Triple(k.surah, k.ayah, p))
            }
        }
    }
}

internal fun khatmaStatsResolveSurahRangeItems(
    fromSurah: Int,
    fromAyah: Int,
    toSurah: Int,
    toAyah: Int,
    surahAyahCounts: Map<Int, Int>,
    quranIndex: QuranIndex,
): List<Triple<Int, Int, Int>>? {
    val s1 = min(fromSurah, toSurah).coerceIn(1, 114)
    val s2 = max(fromSurah, toSurah).coerceIn(1, 114)
    return runCatching {
        buildList {
            for (s in s1..s2) {
                val maxA = surahAyahCounts[s] ?: 0
                val a1 = if (s == s1) max(1, fromAyah) else 1
                val a2 = if (s == s2) min(maxA, toAyah) else maxA
                for (a in a1..a2) {
                    val page = checkNotNull(quranIndex.page(AyahKey(s, a)))
                    add(Triple(s, a, page))
                }
            }
        }
    }.getOrNull()
}

internal object KhatmaStatsDayStore {
    private val localDateFormat = DateTimeFormatter.ISO_LOCAL_DATE.withZone(ZoneId.systemDefault())

    private fun parseDateKey(isoText: String): String? = runCatching {
        localDateFormat.format(Instant.parse(isoText))
    }.getOrNull()

    fun load(dbPath: String, khatmaId: String, dateString: String): KhatmaStatsDayDetailData {
        val surahMap = mutableMapOf<Int, Pair<MutableList<Int>, MutableSet<Int>>>()
        val events = mutableListOf<KhatmaStatsDayEvent>()
        var legacy: KhatmaStatsDayEvent? = null

        withReadOnlyTransaction(dbPath) { db ->
            db.rawQuery(
                "SELECT surah, ayah, page, read_at FROM khatma_read_ayahs WHERE khatma_id = ? ORDER BY surah ASC, ayah ASC",
                arrayOf(khatmaId),
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    val readAt = cursor.getString(3) ?: continue
                    if (parseDateKey(readAt) != dateString) continue
                    val surah = cursor.getInt(0)
                    val ayah = cursor.getInt(1)
                    val page = cursor.getInt(2)
                    val pair = surahMap.getOrPut(surah) { mutableListOf<Int>() to mutableSetOf() }
                    pair.first.add(ayah)
                    pair.second.add(page)
                }
            }

            db.rawQuery(
                "SELECT id, ayahs_read, pages_read, seconds_read, recorded_at FROM reading_activity_events WHERE date_string = ? ORDER BY recorded_at DESC",
                arrayOf(dateString),
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    events.add(
                        KhatmaStatsDayEvent(
                            id = cursor.getString(0),
                            ayahsRead = cursor.getInt(1),
                            pagesRead = cursor.getInt(2),
                            secondsRead = cursor.getInt(3),
                            recordedAt = cursor.getString(4) ?: "",
                        ),
                    )
                }
            }

            db.rawQuery(
                "SELECT ayahs_read, pages_read, seconds_read, last_read_at FROM reading_days_legacy WHERE date_string = ?",
                arrayOf(dateString),
            ).use { cursor ->
                if (cursor.moveToFirst()) {
                    val a = cursor.getInt(0)
                    val p = cursor.getInt(1)
                    val s = cursor.getInt(2)
                    if (a > 0 || p > 0 || s > 0) {
                        legacy = KhatmaStatsDayEvent("legacy", a, p, s, cursor.getString(3) ?: "")
                    }
                }
            }
        }

        val completed = surahMap.keys.sorted().map { surah ->
            val (ayahs, pages) = surahMap[surah]!!
            KhatmaStatsCompletedSurah(surah, ayahs.sorted(), pages.sorted())
        }
        return KhatmaStatsDayDetailData(dateString, completed, events, legacy)
    }

    fun applyEdits(
        dbPath: String,
        khatmaId: String,
        khatmaNumber: Int,
        dateString: String,
        removedSurahs: List<KhatmaStatsCompletedSurah>,
        removedEventIds: Set<String>,
        removeLegacy: Boolean,
        additions: List<KhatmaStatsPendingAdd>,
    ): Boolean {
        return try {
            val dayInstant = LocalDate.parse(dateString).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant()
            val dayIso = dayInstant.toString()
            SQLiteDatabase.openDatabase(dbPath, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
                runCatching { db.rawQuery("PRAGMA busy_timeout = 3000;", null).use { it.moveToFirst() } }
                db.beginTransaction()
                try {
                    SnapshotIO.prepareKhatmaDayEdits(db)
                    for (eventId in removedEventIds) {
                        db.delete("reading_activity_events", "id = ?", arrayOf(eventId))
                    }
                    if (removeLegacy) {
                        db.delete("reading_days_legacy", "date_string = ?", arrayOf(dateString))
                    }

                    var cutAyahs = 0
                    var cutPages = 0
                    val deletedAt = Instant.now().toString()
                    for (surah in removedSurahs) {
                        for (ayah in surah.ayahs) {
                            val delVals = ContentValues().apply {
                                put("kind", "ayah")
                                put("khatma_number", khatmaNumber)
                                put("surah", surah.surahNumber)
                                put("ayah", ayah)
                                put("page", 0)
                                put("deleted_at", deletedAt)
                            }
                            db.insertWithOnConflict("reading_deletions", null, delVals, SQLiteDatabase.CONFLICT_REPLACE)
                            cutAyahs += db.delete(
                                "khatma_read_ayahs",
                                "khatma_id = ? AND surah = ? AND ayah = ?",
                                arrayOf(khatmaId, surah.surahNumber.toString(), ayah.toString()),
                            )
                        }
                        cutPages += surah.pages.size
                    }

                    if (cutAyahs > 0 && removedEventIds.isEmpty() && !removeLegacy) {
                        trimDayActivity(db, dateString, cutAyahs, cutPages)
                    }

                    for (add in additions) {
                        var newlyInserted = 0
                        for ((surah, ayah, page) in add.items) {
                            val row = ContentValues().apply {
                                put("khatma_id", khatmaId)
                                put("surah", surah)
                                put("ayah", ayah)
                                put("page", page)
                                put("read_at", dayIso)
                            }
                            if (db.insertWithOnConflict("khatma_read_ayahs", null, row, SQLiteDatabase.CONFLICT_IGNORE) != -1L) {
                                newlyInserted++
                            }
                        }
                        val actAyahs = max(1, if (newlyInserted > 0) newlyInserted else add.items.size)
                        val actSeconds = max(60, add.durationMinutes * 60)
                        val evRow = ContentValues().apply {
                            put("id", UUID.randomUUID().toString())
                            put("date_string", dateString)
                            put("ayahs_read", actAyahs)
                            put("pages_read", add.pageCount)
                            put("seconds_read", actSeconds)
                            put("recorded_at", dayIso)
                        }
                        db.insert("reading_activity_events", null, evRow)
                    }

                    recomputeDay(db, dateString)
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun trimDayActivity(db: SQLiteDatabase, dateString: String, ayahsToRemove: Int, pagesToRemove: Int) {
        var remA = ayahsToRemove
        var remP = pagesToRemove
        val rows = mutableListOf<List<Any>>()
        db.rawQuery(
            "SELECT id, ayahs_read, pages_read, seconds_read FROM reading_activity_events WHERE date_string = ? ORDER BY recorded_at DESC",
            arrayOf(dateString),
        ).use { c ->
            while (c.moveToNext()) rows.add(listOf(c.getString(0), c.getInt(1), c.getInt(2), c.getInt(3)))
        }
        for (r in rows) {
            if (remA <= 0 && remP <= 0) break
            val id = r[0] as String
            val a = r[1] as Int
            val p = r[2] as Int
            val s = r[3] as Int
            val cutA = min(a, remA)
            val cutP = min(p, remP)
            remA -= cutA
            remP -= cutP
            val newA = a - cutA
            val newP = p - cutP
            val newS = if (a > 0 && newA > 0) (s.toDouble() * newA / a).roundToInt() else 0
            if (newA <= 0 && newP <= 0) {
                db.delete("reading_activity_events", "id = ?", arrayOf(id))
            } else {
                val cv = ContentValues().apply {
                    put("ayahs_read", newA)
                    put("pages_read", newP)
                    put("seconds_read", newS)
                }
                db.update("reading_activity_events", cv, "id = ?", arrayOf(id))
            }
        }
        if (remA > 0 || remP > 0) {
            db.rawQuery(
                "SELECT ayahs_read, pages_read, seconds_read FROM reading_days_legacy WHERE date_string = ?",
                arrayOf(dateString),
            ).use { c ->
                if (c.moveToFirst()) {
                    val a = c.getInt(0)
                    val p = c.getInt(1)
                    val s = c.getInt(2)
                    val newA = max(0, a - remA)
                    val newP = max(0, p - remP)
                    val newS = if (a > 0 && newA > 0) (s.toDouble() * newA / a).roundToInt() else 0
                    if (newA <= 0 && newP <= 0) {
                        db.delete("reading_days_legacy", "date_string = ?", arrayOf(dateString))
                    } else {
                        val cv = ContentValues().apply {
                            put("ayahs_read", newA)
                            put("pages_read", newP)
                            put("seconds_read", newS)
                        }
                        db.update("reading_days_legacy", cv, "date_string = ?", arrayOf(dateString))
                    }
                }
            }
        }
    }

    private fun recomputeDay(db: SQLiteDatabase, dateString: String) {
        var legA = 0
        var legP = 0
        var legS = 0
        var legLast = ""
        db.rawQuery(
            "SELECT ayahs_read, pages_read, seconds_read, last_read_at FROM reading_days_legacy WHERE date_string = ?",
            arrayOf(dateString),
        ).use { c ->
            if (c.moveToFirst()) {
                legA = c.getInt(0)
                legP = c.getInt(1)
                legS = c.getInt(2)
                legLast = c.getString(3) ?: ""
            }
        }

        var evA = 0
        var evP = 0
        var evS = 0
        var evLast = ""
        db.rawQuery(
            "SELECT COALESCE(SUM(ayahs_read), 0), COALESCE(SUM(pages_read), 0), COALESCE(SUM(seconds_read), 0), COALESCE(MAX(recorded_at), '') FROM reading_activity_events WHERE date_string = ?",
            arrayOf(dateString),
        ).use { c ->
            if (c.moveToFirst()) {
                evA = c.getInt(0)
                evP = c.getInt(1)
                evS = c.getInt(2)
                evLast = c.getString(3) ?: ""
            }
        }

        val totalA = legA + evA
        val totalP = legP + evP
        val totalS = legS + evS
        val latestAt = maxOf(legLast, evLast).ifEmpty { Instant.now().toString() }

        if (totalA <= 0 && totalP <= 0 && totalS <= 0) {
            db.delete("reading_days", "date_string = ?", arrayOf(dateString))
        } else {
            val cv = ContentValues().apply {
                put("date_string", dateString)
                put("ayahs_read", totalA)
                put("pages_read", totalP)
                put("seconds_read", totalS)
                put("last_read_at", latestAt)
            }
            db.insertWithOnConflict("reading_days", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }
}

@Composable
private fun KhatmaStatsDayDetailDialog(
    c: KhatmaStatsColors,
    dateString: String,
    progress: KhatmaStatsDailyProgress?,
    tracker: ReadingTracker,
    surahs: List<Surah>,
    surahAyahCounts: Map<Int, Int>,
    quranIndex: QuranIndex,
    onDismiss: () -> Unit,
    onSavedAndSynced: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val khatma = tracker.activeKhatma
    val syncRev by LiveSync.syncRevision.collectAsState()
    var editRevision by remember(dateString) { mutableStateOf(0) }
    val dataKey = listOf(editRevision, tracker.totalAyahsRead, tracker.currentStreak, tracker.totalReadingDays, syncRev)
    val dayPath = tracker.db.databaseFile.path
    val day by produceState<KhatmaStatsDayDetailData?>(null, dateString, khatma.id, dayPath, dataKey) {
        val loaded = withContext(Dispatchers.IO) { KhatmaStatsDayStore.load(dayPath, khatma.id, dateString) }
        if (loaded != value) {
            value = loaded
        }
    }
    val formattedDate = remember(dateString, progress?.formattedDate) {
        progress?.formattedDate ?: khatmaStatsFormatFullDate(dateString)
    }
    val initial = day
    if (initial == null) {
        Dialog(onDismissRequest = onDismiss) {
            Box(Modifier.padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        }
        return
    }

    var removedSurahs by remember(dateString) { mutableStateOf(emptySet<Int>()) }
    var removedEvents by remember(dateString) { mutableStateOf(emptySet<String>()) }
    var removeLegacy by remember(dateString) { mutableStateOf(false) }
    var pendingAdditions by remember(dateString) { mutableStateOf(emptyList<KhatmaStatsPendingAdd>()) }
    var showAddDialog by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var statusError by remember { mutableStateOf(false) }

    val visibleSurahs = initial.completedSurahs.filter { it.surahNumber !in removedSurahs }
    val visibleEvents = initial.events.filter { it.id !in removedEvents }
    val visibleLegacy = initial.legacy.takeIf { !removeLegacy }
    val hasChanges = removedSurahs.isNotEmpty() || removedEvents.isNotEmpty() || removeLegacy || pendingAdditions.isNotEmpty()

    val canSync = LiveSync.canSyncKhatma()
    val canSave = !saving && (hasChanges || canSync)

    // A drag must not throw away staged edits, so it is off while there are any (or while saving).
    QiraatBottomSheet(
        onDismiss = { if (!saving) onDismiss() },
        containerColor = c.background,
        gesturesEnabled = !saving && !hasChanges,
        canDismiss = { !saving },
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().background(c.card).padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.minTouchTarget().clickable(enabled = !saving, role = Role.Button) { onDismiss() },
                        contentAlignment = Alignment.Center,
                    ) {
                        StatsText("إغلاق", 15f, c.label)
                    }
                    StatsText("تفاصيل اليوم", 17f, c.label, Modifier.weight(1f), FontWeight.Bold, align = TextAlign.Center)
                    Box(
                        Modifier.minTouchTarget().clickable(enabled = !saving, role = Role.Button) { showAddDialog = true }.testTag("day-detail-add-button"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(
                            Modifier.clip(CircleShape).background(c.progress.copy(alpha = 0.14f)).padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(Icons.Filled.Add, null, tint = c.progress, modifier = Modifier.size(14.dp))
                            StatsText("إضافة", 12f, c.progress, weight = FontWeight.Bold)
                        }
                    }
                }

                Column(
                    Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Column(Modifier.fillMaxWidth().card(c, 16).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            StatsText(
                                formattedDate,
                                16f, c.label, Modifier.weight(1f), FontWeight.Bold,
                            )
                            if (hasChanges) {
                                Box(Modifier.clip(CircleShape).background(c.caution.copy(alpha = 0.16f)).padding(horizontal = 8.dp, vertical = 3.dp)) {
                                    StatsText("تعديلات غير محفوظة", 11f, c.caution, weight = FontWeight.Bold)
                                }
                            }
                        }
                        val totals = khatmaStatsPreviewTotals(
                            saved = KhatmaStatsDayTotals(progress?.ayahs ?: 0, progress?.pages ?: 0.0, progress?.seconds ?: 0),
                            day = initial,
                            removedSurahs = removedSurahs,
                            removedEvents = removedEvents,
                            removeLegacy = removeLegacy,
                            additions = pendingAdditions,
                        )
                        val juz = if (!hasChanges) progress?.juz ?: 0.0 else khatmaStatsPreviewJuz(totals)
                        val estimated = !hasChanges && progress?.isLegacy == true
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(c.cardInset).padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                                SummaryColumn(c, "الآيات", indic(totals.ayahs), c.progress, Modifier)
                            }
                            Box(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(c.cardInset).padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                                SummaryColumn(c, "الصفحات", number(totals.pages, 2), c.info, Modifier)
                            }
                            Box(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(c.cardInset).padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                                SummaryColumn(c, "الأجزاء", (if (estimated) "≈" else "") + number(juz, 2), c.insight, Modifier)
                            }
                            Box(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(c.cardInset).padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                                SummaryColumn(c, "الوقت", duration(totals.seconds), c.secondary, Modifier)
                            }
                        }
                    }

                    Column(Modifier.fillMaxWidth().card(c, 16).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            StatsText("المكتمل في هذا اليوم", 15f, c.label, Modifier.weight(1f), FontWeight.Bold)
                            if (removedSurahs.isNotEmpty()) {
                                Box(
                                    Modifier.minTouchTarget().clickable(enabled = !saving, role = Role.Button) { removedSurahs = emptySet() },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    StatsText("تراجع عن الحذف", 12f, c.progress, weight = FontWeight.Bold)
                                }
                            }
                        }
                        if (visibleSurahs.isEmpty()) {
                            StatsText("لا توجد سور مكتملة مسجلة في هذا اليوم", 13f, c.secondary)
                        } else {
                            visibleSurahs.forEach { item ->
                                val surahName = surahs.firstOrNull { it.number == item.surahNumber }?.name ?: item.surahNumber.toString()
                                val rangeText = khatmaStatsFormatRanges(item.ayahs)
                                val pageText = if (item.minPage == item.maxPage) "ص ${indic(item.minPage)}" else "ص ${indic(item.minPage)}–${indic(item.maxPage)}"
                                Row(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(c.cardInset).padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        StatsText("سورة $surahName", 15f, c.label, weight = FontWeight.SemiBold)
                                        StatsText("الآيات $rangeText (${indic(item.ayahs.size)} آية) • $pageText", 12f, c.secondary)
                                    }
                                    Box(
                                        Modifier.size(48.dp).clickable(enabled = !saving, role = Role.Button) {
                                            removedSurahs = removedSurahs + item.surahNumber
                                            statusText = null
                                        },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            Icons.Filled.Delete,
                                            "حذف سورة $surahName من هذا اليوم",
                                            tint = c.danger,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                            }
                        }

                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(c.progress.copy(alpha = 0.12f))
                                .clickable(enabled = !saving) { showAddDialog = true }
                                .padding(vertical = 10.dp, horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Icon(Icons.Filled.AddCircle, null, tint = c.progress, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            StatsText("إضافة قراءة لهذا اليوم", 13f, c.progress, weight = FontWeight.Bold)
                        }
                    }

                    if (visibleEvents.isNotEmpty() || visibleLegacy != null) {
                        Column(Modifier.fillMaxWidth().card(c, 16).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                StatsText("الجلسات المسجلة", 15f, c.label, Modifier.weight(1f), FontWeight.Bold)
                                if (removedEvents.isNotEmpty() || removeLegacy) {
                                    Box(
                                        Modifier.minTouchTarget().clickable(role = Role.Button) {
                                            removedEvents = emptySet()
                                            removeLegacy = false
                                        },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        StatsText("تراجع", 12f, c.progress, weight = FontWeight.Bold)
                                    }
                                }
                            }
                            visibleEvents.forEach { ev ->
                                Row(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(c.cardInset).padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        StatsText(khatmaStatsEventTime(ev.recordedAt), 14f, c.label, weight = FontWeight.Medium)
                                        StatsText("${indic(ev.ayahsRead)} آية • ${indic(ev.pagesRead)} ص • ${duration(ev.secondsRead)}", 12f, c.secondary)
                                    }
                                    Box(
                                        Modifier.size(48.dp).clickable(enabled = !saving, role = Role.Button) {
                                            removedEvents = removedEvents + ev.id
                                            statusText = null
                                        },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            Icons.Filled.Delete,
                                            "حذف الجلسة",
                                            tint = c.danger,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                            }
                            visibleLegacy?.let { leg ->
                                Row(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(c.cardInset).padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        StatsText("نشاط مسجل سابقًا", 14f, c.label, weight = FontWeight.Medium)
                                        StatsText("${indic(leg.ayahsRead)} آية • ${indic(leg.pagesRead)} ص • ${duration(leg.secondsRead)}", 12f, c.secondary)
                                    }
                                    Box(
                                        Modifier.size(48.dp).clickable(enabled = !saving, role = Role.Button) {
                                            removeLegacy = true
                                            statusText = null
                                        },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            Icons.Filled.Delete,
                                            "حذف النشاط",
                                            tint = c.danger,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (pendingAdditions.isNotEmpty()) {
                        Column(Modifier.fillMaxWidth().card(c, 16).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            StatsText("إضافات بانتظار الحفظ", 15f, c.label, weight = FontWeight.Bold)
                            pendingAdditions.forEach { add ->
                                Row(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(c.cardInset).padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(Icons.Filled.AddCircle, null, tint = c.progress, modifier = Modifier.size(18.dp))
                                    StatsText(add.label, 13f, c.label, Modifier.weight(1f), FontWeight.Medium)
                                    Box(
                                        Modifier.size(48.dp).clickable(enabled = !saving, role = Role.Button) {
                                            pendingAdditions = pendingAdditions.filterNot { it.id == add.id }
                                        },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            Icons.Filled.Close,
                                            "إزالة",
                                            tint = c.secondary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (canSave) c.progressFill else c.progressFill.copy(alpha = 0.65f))
                            .testTag("day-detail-save-sync")
                            .clickable(enabled = canSave, role = Role.Button) {
                                scope.launch {
                                    saving = true
                                    statusText = null
                                    statusError = false
                                    try {
                                        if (hasChanges) {
                                            val ok = withContext(Dispatchers.IO) {
                                                val applied = KhatmaStatsDayStore.applyEdits(
                                                    dbPath = tracker.db.databaseFile.path,
                                                    khatmaId = khatma.id,
                                                    khatmaNumber = khatma.khatmaNumber,
                                                    dateString = dateString,
                                                    removedSurahs = initial.completedSurahs.filter { it.surahNumber in removedSurahs },
                                                    removedEventIds = removedEvents,
                                                    removeLegacy = removeLegacy,
                                                    additions = pendingAdditions,
                                                )
                                                if (applied) {
                                                    tracker.refreshStats()
                                                }
                                                applied
                                            }
                                            if (!ok) {
                                                statusError = true
                                                statusText = "تعذر حفظ التعديلات محليًا."
                                                return@launch
                                            }
                                            editRevision++
                                            removedSurahs = emptySet()
                                            removedEvents = emptySet()
                                            removeLegacy = false
                                            pendingAdditions = emptyList()
                                        }
                                        onSavedAndSynced()
                                        val (synced, syncError) = LiveSync.syncKhatmaNow()
                                        statusError = syncError != null
                                        statusText = when {
                                            syncError != null -> "تم الحفظ محليًا. $syncError"
                                            synced -> "تم الحفظ والمزامنة بنجاح"
                                            else -> "تم الحفظ محليًا."
                                        }
                                        if (synced || syncError == null) {
                                            onSavedAndSynced()
                                            onDismiss()
                                        }
                                    } finally {
                                        saving = false
                                    }
                                }
                            }
                            .padding(vertical = 13.dp, horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        if (saving) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            StatsText(if (canSync) "جاري الحفظ والمزامنة..." else "جاري الحفظ...", 15f, Color.White, weight = FontWeight.Bold)
                        } else {
                            Icon(if (canSync) Icons.Filled.CloudUpload else Icons.Filled.CheckCircle, null,
                                tint = Color.White, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            StatsText(if (canSync) "حفظ ومزامنة مع السحابة" else "حفظ التعديلات", 15f, Color.White, weight = FontWeight.Bold)
                        }
                    }

                    statusText?.let { msg ->
                        StatsText(msg, 12f, if (statusError) c.danger else c.progress,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddReadingSessionDialog(
            surahs = surahs,
            surahAyahCounts = surahAyahCounts,
            fixedDateLabel = formattedDate,
            onDismiss = { showAddDialog = false },
            onSaveSession = { fromS, fromA, toS, toA, _, mins ->
                if (!saving) {
                    saving = true
                    scope.launch {
                        try {
                            val s1 = min(fromS, toS).coerceIn(1, 114)
                            val s2 = max(fromS, toS).coerceIn(1, 114)
                            val items = withContext(Dispatchers.IO) {
                                khatmaStatsResolveSurahRangeItems(s1, fromA, s2, toA, surahAyahCounts, quranIndex)
                            }
                            if (items.isNullOrEmpty()) {
                                statusError = true
                                statusText = "تعذر تحديد صفحات الآيات. حاول مرة أخرى."
                                return@launch
                            }
                            val s1Name = surahs.firstOrNull { it.number == s1 }?.name ?: s1.toString()
                            val s2Name = surahs.firstOrNull { it.number == s2 }?.name ?: s2.toString()
                            val desc = if (s1 == s2) "$s1Name (${indic(fromA)}–${indic(toA)})" else "$s1Name – $s2Name"
                            pendingAdditions = pendingAdditions + KhatmaStatsPendingAdd(
                                id = UUID.randomUUID().toString(),
                                label = "$desc • ${indic(mins)} د",
                                items = items,
                                pageCount = items.map { it.third }.toSet().size,
                                durationMinutes = mins,
                            )
                            statusError = false
                            statusText = null
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            statusError = true
                            statusText = "تعذر تحديد صفحات الآيات. حاول مرة أخرى."
                        } finally {
                            saving = false
                            showAddDialog = false
                        }
                    }
                }
            },
            onSavePageSession = { fromP, toP, _, mins ->
                if (!saving) {
                    saving = true
                    scope.launch {
                        try {
                            val p1 = min(fromP, toP).coerceIn(1, TOTAL_PAGES)
                            val p2 = max(fromP, toP).coerceIn(1, TOTAL_PAGES)
                            val items = withContext(Dispatchers.IO) {
                                khatmaStatsResolvePageRangeItems(p1, p2, quranIndex)
                            }
                            if (items.isNotEmpty()) {
                                val desc = if (p1 == p2) "صفحة ${indic(p1)}" else "الصفحات ${indic(p1)}–${indic(p2)}"
                                pendingAdditions = pendingAdditions + KhatmaStatsPendingAdd(
                                    id = UUID.randomUUID().toString(),
                                    label = "$desc • ${indic(mins)} د",
                                    items = items,
                                    pageCount = p2 - p1 + 1,
                                    durationMinutes = mins,
                                )
                                statusError = false
                                statusText = null
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            statusError = true
                            statusText = "تعذر تحديد آيات الصفحات. حاول مرة أخرى."
                        } finally {
                            saving = false
                            showAddDialog = false
                        }
                    }
                }
            },
        )
    }
}
