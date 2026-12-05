package com.shazlka.qiraat.reading

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.shazlka.qiraat.core.AyahKey
import com.shazlka.qiraat.core.CharType
import com.shazlka.qiraat.core.MUSHAF_PAGE_COUNT
import com.shazlka.qiraat.core.MushafDatabase
import com.shazlka.qiraat.core.MushafPage
import com.shazlka.qiraat.core.Surah
import com.shazlka.qiraat.reader.rememberUthmanicFont
import com.shazlka.qiraat.ui.QiraatBottomSheet
import com.shazlka.qiraat.ui.minTouchTarget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.roundToInt

/** The statistics screen the reader opens; the same one Settings opens. */
@Composable
fun ReadingStatisticsScreen(
    tracker: ReadingTracker,
    surahs: List<Surah>,
    surahAyahCounts: Map<Int, Int>,
    currentPage: Int,
    onNavigateToPage: (Int) -> Unit,
    onBack: () -> Unit,
) {
    KhatmaStatsScreen(tracker, surahs, surahAyahCounts, currentPage, onNavigateToPage, onBack)
}

internal enum class BookmarkSwipeRest { CLOSED, REVEALED, DELETE }

/** Where a row settles: a long pull deletes (the iOS full swipe), a short one leaves «حذف» showing. */
internal fun bookmarkSwipeRest(offset: Float, rowWidth: Float, actionWidth: Float): BookmarkSwipeRest = when {
    rowWidth > 0f && offset >= rowWidth * 0.6f -> BookmarkSwipeRest.DELETE
    offset >= actionWidth / 2 -> BookmarkSwipeRest.REVEALED
    else -> BookmarkSwipeRest.CLOSED
}

/** The first eight words of the bookmarked ayah as they stand on the bookmarked page. */
internal fun bookmarkAyahPreview(page: MushafPage, key: AyahKey): String? {
    val words = page.lines.flatMap { it.words }
        .filter { it.ayahKey == key && it.charType == CharType.WORD }
        .take(8)
    if (words.isEmpty()) return null
    return words.joinToString(" ") { it.textUthmani } + if (words.size >= 8) "..." else ""
}

/** The iOS `BookmarksView`: filter, search, bookmark cards and swipe to delete. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookmarksScreen(
    tracker: ReadingTracker,
    surahNames: Map<Int, String>,
    onSelectBookmark: (QuranBookmark) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedFilter by remember { mutableStateOf<BookmarkType?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    // Null until the first load, so the empty state never flashes over a list that is still being read.
    val bookmarks by produceState<List<QuranBookmark>?>(null, tracker.bookmarksVersion, selectedFilter, searchQuery) {
        value = withContext(Dispatchers.IO) { tracker.allBookmarks(selectedFilter, searchQuery) }
    }
    val previews by produceState(emptyMap<String, String>(), bookmarks) {
        val list = bookmarks.orEmpty()
        if (list.isEmpty()) return@produceState
        value = withContext(Dispatchers.IO) {
            runCatching {
                MushafDatabase.open(MushafDatabase.installBundledDatabase(context)).use { database ->
                    val pages = HashMap<Int, MushafPage>()
                    buildMap {
                        for (bookmark in list) {
                            val page = pages.getOrPut(bookmark.page) { database.page(bookmark.page) }
                            bookmarkAyahPreview(page, bookmark.ayahKey)?.let { put(bookmark.id, it) }
                        }
                    }
                }
            }.getOrDefault(emptyMap())
        }
    }
    val uthmanic = rememberUthmanicFont()

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
            Box(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp)) {
                TextButton(onClick = onBack, modifier = Modifier.align(Alignment.CenterStart)) { Text("إغلاق") }
                Text(
                    "الفواصل",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val filters = listOf(null to "الكل", BookmarkType.AYAH to "الآيات", BookmarkType.PAGE to "الصفحات")
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    filters.forEachIndexed { index, (type, title) ->
                        SegmentedButton(
                            selected = selectedFilter == type,
                            onClick = { selectedFilter = type },
                            shape = SegmentedButtonDefaults.itemShape(index, filters.size),
                            icon = {},
                        ) { Text(title) }
                    }
                }
                TextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("بحث في الفواصل...") },
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) { Icon(Icons.Filled.Cancel, "مسح البحث") }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors = TextFieldDefaults.colors(
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
                )
            }
            HorizontalDivider()

            val list = bookmarks
            if (list != null && list.isEmpty()) {
                Column(
                    Modifier.fillMaxSize().padding(horizontal = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        Icons.Filled.BookmarkBorder,
                        null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(56.dp),
                    )
                    Text("لا توجد فواصل محفوظة", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    Text(
                        "لحفظ فاصل، اضغط مطولاً على رقم الآية في المصحف",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            } else if (list != null) {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(list, key = { it.id }) { bookmark ->
                        SwipeToDeleteRow(
                            onDelete = { scope.launch(Dispatchers.IO) { tracker.removeBookmark(bookmark.id) } },
                            onClick = { onSelectBookmark(bookmark) },
                        ) {
                            BookmarkCard(
                                bookmark = bookmark,
                                surahName = surahNames[bookmark.surah] ?: "سورة ${bookmark.surah}",
                                preview = previews[bookmark.id],
                                uthmanic = uthmanic,
                            )
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

@Composable
private fun SwipeToDeleteRow(onDelete: () -> Unit, onClick: () -> Unit, content: @Composable () -> Unit) {
    val actionWidth = with(LocalDensity.current) { 80.dp.toPx() }
    val haptic = LocalHapticFeedback.current
    var offset by remember { mutableFloatStateOf(0f) }
    var width by remember { mutableIntStateOf(0) }
    val danger = KhatmaStatsColors(MaterialTheme.colorScheme.surface.luminance() < 0.5f).danger

    // Trailing is the left side in this right-to-left list, so the row is pulled to the right.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(Modifier.fillMaxWidth().onSizeChanged { width = it.width }) {
            if (offset > 0f) {
                Box(Modifier.matchParentSize().background(danger)) {
                    Column(
                        Modifier.align(Alignment.CenterStart).width(80.dp).clickable { onDelete() },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(Icons.Filled.Delete, null, tint = Color.White)
                        Text("حذف", color = Color.White, fontSize = 12.sp)
                    }
                }
            }
            Box(
                Modifier.offset { IntOffset(offset.roundToInt(), 0) }
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures(
                            onDragEnd = {
                                when (bookmarkSwipeRest(offset, width.toFloat(), actionWidth)) {
                                    BookmarkSwipeRest.DELETE -> {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        offset = 0f
                                        onDelete()
                                    }
                                    BookmarkSwipeRest.REVEALED -> offset = actionWidth
                                    BookmarkSwipeRest.CLOSED -> offset = 0f
                                }
                            },
                            onDragCancel = { offset = 0f },
                        ) { change, delta ->
                            change.consume()
                            offset = (offset + delta).coerceIn(0f, width.toFloat())
                        }
                    }
                    .clickable { if (offset == 0f) onClick() else offset = 0f }
                    .semantics { customActions = listOf(CustomAccessibilityAction("حذف") { onDelete(); true }) },
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) { content() }
            }
        }
    }
}

@Composable
private fun BookmarkCard(bookmark: QuranBookmark, surahName: String, preview: String?, uthmanic: FontFamily) {
    val colors = MaterialTheme.colorScheme
    val tint = if (bookmark.type == BookmarkType.AYAH) {
        colors.primary
    } else {
        KhatmaStatsColors(colors.surface.luminance() < 0.5f).caution
    }
    val date = remember(bookmark.createdAt) {
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Locale("ar"))
            .withZone(ZoneId.systemDefault()).format(bookmark.createdAt)
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(surahName, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Text("•", color = colors.onSurfaceVariant)
                    if (bookmark.type == BookmarkType.AYAH) {
                        Text("آية ${ArabicDigits.formatWhole(bookmark.ayah.toLong())}", color = colors.primary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text("•", color = colors.onSurfaceVariant)
                    }
                    Text("صفحة ${ArabicDigits.formatWhole(bookmark.page.toLong())}", color = colors.onSurfaceVariant, fontSize = 15.sp)
                }
                Text(date, fontSize = 12.sp, color = colors.onSurfaceVariant)
            }
            Text(
                bookmark.type.title,
                color = tint,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(CircleShape).background(tint.copy(alpha = 0.12f)).padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
        if (!preview.isNullOrEmpty()) {
            Text(preview, fontFamily = uthmanic, fontSize = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (!bookmark.note.isNullOrEmpty()) {
            Text(bookmark.note, fontSize = 12.sp, color = colors.onSurfaceVariant)
        }
    }
}

internal enum class ReadingSessionRangeMode(val title: String) {
    BY_SURAH("سورة كاملة"),
    BY_AYAH("حسب الآيات"),
    BY_PAGE("حسب الصفحات"),
}

internal object AddSessionLogic {
    val quickDurations = listOf(5, 10, 15, 20, 30, 45, 60)

    fun isAyahRangeInvalid(fromSurah: Int, fromAyah: Int, toSurah: Int, toAyah: Int): Boolean =
        fromSurah > toSurah || (fromSurah == toSurah && toAyah < fromAyah)

    fun estimatedAyahCount(
        mode: ReadingSessionRangeMode,
        selectedSurah: Int,
        fromSurah: Int,
        fromAyah: Int,
        toSurah: Int,
        toAyah: Int,
        fromPage: Int,
        toPage: Int,
        surahAyahCounts: Map<Int, Int>,
    ): Int = when (mode) {
        ReadingSessionRangeMode.BY_SURAH -> surahAyahCounts[selectedSurah] ?: 7
        ReadingSessionRangeMode.BY_AYAH -> {
            if (fromSurah == toSurah) {
                maxOf(1, toAyah - fromAyah + 1)
            } else if (fromSurah < toSurah) {
                var total = (surahAyahCounts[fromSurah] ?: 0) - fromAyah + 1
                for (s in (fromSurah + 1) until toSurah) {
                    total += surahAyahCounts[s] ?: 0
                }
                total += toAyah
                maxOf(1, total)
            } else {
                1
            }
        }
        ReadingSessionRangeMode.BY_PAGE -> maxOf(1, toPage - fromPage + 1) * 15
    }

    fun composeSessionInstant(
        date: LocalDate,
        time: LocalTime,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Instant = LocalDateTime.of(date, time).atZone(zone).toInstant()
}

@Composable
fun AddReadingSessionDialog(
    surahs: List<Surah>,
    surahAyahCounts: Map<Int, Int>,
    onDismiss: () -> Unit,
    onSaveSession: (Int, Int, Int, Int, Int) -> Unit,
    onSavePageSession: (Int, Int, Int) -> Unit,
) {
    AddReadingSessionDialog(
        surahs = surahs,
        surahAyahCounts = surahAyahCounts,
        fixedDateLabel = null,
        onDismiss = onDismiss,
        onSaveSession = { fromSurah, fromAyah, toSurah, toAyah, _, duration ->
            onSaveSession(fromSurah, fromAyah, toSurah, toAyah, duration)
        },
        onSavePageSession = { fromPage, toPage, _, duration ->
            onSavePageSession(fromPage, toPage, duration)
        },
    )
}

/** Port of iOS `AddReadingSessionView` (RDG-011..013): surah/ayah/page modes, date & time picker, duration chips, and from-memory toggle. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddReadingSessionDialog(
    surahs: List<Surah>,
    surahAyahCounts: Map<Int, Int>,
    fixedDateLabel: String? = null,
    onDismiss: () -> Unit,
    onSaveSession: (fromSurah: Int, fromAyah: Int, toSurah: Int, toAyah: Int, sessionDate: Instant, durationMinutes: Int) -> Unit,
    onSavePageSession: (fromPage: Int, toPage: Int, sessionDate: Instant, durationMinutes: Int) -> Unit,
) {
    val context = LocalContext.current
    var mode by remember { mutableStateOf(ReadingSessionRangeMode.BY_SURAH) }
    var selectedSurahNumber by remember { mutableIntStateOf(surahs.firstOrNull()?.number ?: 1) }
    var fromSurahNumber by remember { mutableIntStateOf(surahs.firstOrNull()?.number ?: 1) }
    var fromAyahNumber by remember { mutableIntStateOf(1) }
    var toSurahNumber by remember { mutableIntStateOf(surahs.firstOrNull()?.number ?: 1) }
    var toAyahNumber by remember { mutableIntStateOf(surahAyahCounts[surahs.firstOrNull()?.number ?: 1] ?: 7) }
    var fromPage by remember { mutableIntStateOf(1) }
    var toPage by remember { mutableIntStateOf(1) }

    val initialDateTime = remember { LocalDateTime.now() }
    var sessionDate by remember { mutableStateOf(initialDateTime.toLocalDate()) }
    var sessionTime by remember { mutableStateOf(initialDateTime.toLocalTime().withSecond(0).withNano(0)) }
    var durationMinutes by remember { mutableIntStateOf(15) }
    var isFromMemory by remember { mutableStateOf(false) }

    val selectedSurah = remember(surahs, selectedSurahNumber) { surahs.firstOrNull { it.number == selectedSurahNumber } }
    val selectedSurahMaxAyahs = surahAyahCounts[selectedSurahNumber] ?: selectedSurah?.ayahCount ?: 7
    val fromSurahMaxAyahs = surahAyahCounts[fromSurahNumber] ?: surahs.firstOrNull { it.number == fromSurahNumber }?.ayahCount ?: 7
    val toSurahMaxAyahs = surahAyahCounts[toSurahNumber] ?: surahs.firstOrNull { it.number == toSurahNumber }?.ayahCount ?: 7

    val isRangeInvalid = mode == ReadingSessionRangeMode.BY_AYAH &&
        AddSessionLogic.isAyahRangeInvalid(fromSurahNumber, fromAyahNumber, toSurahNumber, toAyahNumber)
    val estimatedAyahs = AddSessionLogic.estimatedAyahCount(
        mode = mode,
        selectedSurah = selectedSurahNumber,
        fromSurah = fromSurahNumber,
        fromAyah = fromAyahNumber,
        toSurah = toSurahNumber,
        toAyah = toAyahNumber,
        fromPage = fromPage,
        toPage = toPage,
        surahAyahCounts = surahAyahCounts,
    )

    val arabicLocale = remember { Locale("ar") }
    val dateFormatter = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(arabicLocale) }
    val timeFormatter = remember { DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(arabicLocale) }

    fun save() {
        if (isRangeInvalid) return
        val at = AddSessionLogic.composeSessionInstant(sessionDate, sessionTime)
        when (mode) {
            ReadingSessionRangeMode.BY_SURAH -> onSaveSession(
                selectedSurahNumber,
                1,
                selectedSurahNumber,
                selectedSurahMaxAyahs,
                at,
                durationMinutes,
            )
            ReadingSessionRangeMode.BY_AYAH -> onSaveSession(
                fromSurahNumber,
                fromAyahNumber,
                toSurahNumber,
                toAyahNumber,
                at,
                durationMinutes,
            )
            ReadingSessionRangeMode.BY_PAGE -> onSavePageSession(fromPage, toPage, at, durationMinutes)
        }
    }

    QiraatBottomSheet(onDismiss = onDismiss) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onDismiss, modifier = Modifier.minTouchTarget()) { Text("إلغاء") }
                    Text(
                        "أضف جلسة قراءة",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = ::save, enabled = !isRangeInvalid, modifier = Modifier.minTouchTarget()) {
                        Text("حفظ", fontWeight = FontWeight.Bold)
                    }
                }
                HorizontalDivider()

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    // 1. Reading range section
                    Text("الموضع المقروء", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)

                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        ReadingSessionRangeMode.entries.forEachIndexed { index, option ->
                            SegmentedButton(
                                selected = mode == option,
                                onClick = { mode = option },
                                shape = SegmentedButtonDefaults.itemShape(index, ReadingSessionRangeMode.entries.size),
                                icon = {},
                            ) {
                                Text(option.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp)
                            }
                        }
                    }

                    when (mode) {
                        ReadingSessionRangeMode.BY_SURAH -> {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("اختر السورة لتسجيلها كاملة:", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                SurahDropdownPicker(
                                    surahs = surahs,
                                    selectedSurahNumber = selectedSurahNumber,
                                    onSelect = { selectedSurahNumber = it },
                                )
                                selectedSurah?.let { surah ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)) {
                                            Text(
                                                "${ArabicDigits.formatWhole(surah.ayahCount.toLong())} آية",
                                                color = MaterialTheme.colorScheme.primary,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                            )
                                        }
                                        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceVariant) {
                                            Text(
                                                "ص ${ArabicDigits.formatWhole(surah.firstPage.toLong())}",
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                fontSize = 12.sp,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        ReadingSessionRangeMode.BY_AYAH -> {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("بدء من:", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                SurahDropdownPicker(
                                    surahs = surahs,
                                    selectedSurahNumber = fromSurahNumber,
                                    onSelect = { picked ->
                                        fromSurahNumber = picked
                                        fromAyahNumber = 1
                                        if (toSurahNumber < picked) {
                                            toSurahNumber = picked
                                            toAyahNumber = surahAyahCounts[picked] ?: surahs.firstOrNull { it.number == picked }?.ayahCount ?: 1
                                        }
                                    },
                                )
                                SessionNumberStepper(
                                    label = "آية البداية",
                                    value = fromAyahNumber,
                                    range = 1..fromSurahMaxAyahs.coerceAtLeast(1),
                                    onChange = { fromAyahNumber = it },
                                )

                                Text("انتهاء عند:", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                val eligibleEndSurahs = remember(surahs, fromSurahNumber) { surahs.filter { it.number >= fromSurahNumber } }
                                SurahDropdownPicker(
                                    surahs = eligibleEndSurahs.ifEmpty { surahs },
                                    selectedSurahNumber = toSurahNumber,
                                    onSelect = { picked ->
                                        toSurahNumber = picked
                                        val maxA = surahAyahCounts[picked] ?: surahs.firstOrNull { it.number == picked }?.ayahCount ?: 1
                                        toAyahNumber = toAyahNumber.coerceIn(1, maxA.coerceAtLeast(1))
                                    },
                                )
                                SessionNumberStepper(
                                    label = "آية النهاية",
                                    value = toAyahNumber,
                                    range = 1..toSurahMaxAyahs.coerceAtLeast(1),
                                    onChange = { toAyahNumber = it },
                                )

                                TextButton(
                                    onClick = {
                                        fromAyahNumber = 1
                                        toSurahNumber = fromSurahNumber
                                        toAyahNumber = fromSurahMaxAyahs
                                    },
                                    modifier = Modifier.minTouchTarget(),
                                ) {
                                    Icon(Icons.Filled.CheckCircle, null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("تحديد كامل السورة (${ArabicDigits.formatWhole(fromSurahMaxAyahs.toLong())} آية)", fontWeight = FontWeight.Bold)
                                }
                            }
                        }

                        ReadingSessionRangeMode.BY_PAGE -> {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                SessionNumberStepper(
                                    label = "من صفحة",
                                    value = fromPage,
                                    range = 1..MUSHAF_PAGE_COUNT,
                                    onChange = {
                                        fromPage = it
                                        if (toPage < it) toPage = it
                                    },
                                )
                                SessionNumberStepper(
                                    label = "إلى صفحة",
                                    value = toPage,
                                    range = fromPage..MUSHAF_PAGE_COUNT,
                                    onChange = { toPage = it },
                                )
                            }
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Filled.AutoStories, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Text(
                            if (mode == ReadingSessionRangeMode.BY_PAGE) {
                                "المجموع: ${ArabicDigits.formatWhole((toPage - fromPage + 1).coerceAtLeast(1).toLong())} صفحة"
                            } else {
                                "المجموع: ${ArabicDigits.formatWhole(estimatedAyahs.toLong())} آية"
                            },
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }

                    if (isRangeInvalid) {
                        Text(
                            "آخر آية في النطاق تسبق أول آية. عدّل النطاق ليشمل آية واحدة على الأقل.",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }

                    HorizontalDivider()

                    // 2. Date, time & duration section
                    Text("التوقيت والمدة", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)

                    if (fixedDateLabel != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("اليوم المحدد", style = MaterialTheme.typography.bodyMedium)
                            Text(fixedDateLabel, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("تاريخ ووقت القراءة", style = MaterialTheme.typography.bodyMedium)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        DatePickerDialog(
                                            context,
                                            { _, year, month, day -> sessionDate = LocalDate.of(year, month + 1, day) },
                                            sessionDate.year,
                                            sessionDate.monthValue - 1,
                                            sessionDate.dayOfMonth,
                                        ).show()
                                    },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                ) {
                                    Icon(Icons.Filled.CalendarToday, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(dateFormatter.format(sessionDate), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                OutlinedButton(
                                    onClick = {
                                        TimePickerDialog(
                                            context,
                                            { _, hour, minute -> sessionTime = LocalTime.of(hour, minute) },
                                            sessionTime.hour,
                                            sessionTime.minute,
                                            false,
                                        ).show()
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Icon(Icons.Filled.Schedule, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(timeFormatter.format(sessionTime), maxLines = 1)
                                }
                            }
                        }
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("مدة الجلسة", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "${ArabicDigits.formatWhole(durationMinutes.toLong())} دقيقة",
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AddSessionLogic.quickDurations.forEach { mins ->
                            FilterChip(
                                selected = durationMinutes == mins,
                                onClick = { durationMinutes = mins },
                                label = { Text("${ArabicDigits.formatWhole(mins.toLong())} د") },
                            )
                        }
                    }

                    HorizontalDivider()

                    // 3. Recitation method section ("from memory" toggle)
                    Text("طريقة التلاوة", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { isFromMemory = !isFromMemory }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("تلوتُ عن ظهر قلب (من الذاكرة)", fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyMedium)
                            Text("حفظ أو مراجعة بدون الاستعانة بالمصحف", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = isFromMemory, onCheckedChange = { isFromMemory = it })
                    }

                    // 4. Confirm button
                    Button(
                        onClick = ::save,
                        enabled = !isRangeInvalid,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(Icons.Filled.CheckCircle, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("تأكيد وتسجيل الجلسة", fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }
}

@Composable
private fun SurahDropdownPicker(
    surahs: List<Surah>,
    selectedSurahNumber: Int,
    onSelect: (Int) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val current = surahs.firstOrNull { it.number == selectedSurahNumber }
    val display = current?.let { "${ArabicDigits.formatWhole(it.number.toLong())}. ${it.name}" }
        ?: "سورة ${ArabicDigits.formatWhole(selectedSurahNumber.toLong())}"

    Box(Modifier.fillMaxWidth()) {
        OutlinedButton(
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            shape = RoundedCornerShape(12.dp),
        ) {
            Text(display, modifier = Modifier.weight(1f), textAlign = TextAlign.Start, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Filled.ArrowDropDown, null)
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.heightIn(max = 360.dp),
        ) {
            surahs.forEach { surah ->
                DropdownMenuItem(
                    text = { Text("${ArabicDigits.formatWhole(surah.number.toLong())}. ${surah.name}") },
                    onClick = {
                        onSelect(surah.number)
                        expanded = false
                    },
                )
            }
        }
    }
}

@Composable
private fun SessionNumberStepper(
    label: String,
    value: Int,
    range: IntRange,
    onChange: (Int) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconButton(
                onClick = { if (value > range.first) onChange(value - 1) },
                enabled = value > range.first,
            ) {
                Icon(Icons.Filled.Remove, contentDescription = "إنقاص $label")
            }
            Text(
                ArabicDigits.formatWhole(value.toLong()),
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                modifier = Modifier.widthIn(min = 36.dp),
                textAlign = TextAlign.Center,
            )
            IconButton(
                onClick = { if (value < range.last) onChange(value + 1) },
                enabled = value < range.last,
            ) {
                Icon(Icons.Filled.Add, contentDescription = "زيادة $label")
            }
        }
    }
}

/** The iOS `KhatmaCelebrationView`. */
@Composable
fun KhatmaCelebrationDialog(
    record: KhatmaRecord,
    onStartNewKhatma: () -> Unit,
    onViewStatistics: () -> Unit,
) {
    Dialog(onDismissRequest = onStartNewKhatma, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val colors = MaterialTheme.colorScheme
        val dark = colors.surface.luminance() < 0.5f
        val palette = KhatmaStatsColors(dark)
        val gold = if (dark) Color(0xFFC7AB61) else Color(0xFF9A7B35)
        val dates = remember {
            DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Locale("ar")).withZone(ZoneId.systemDefault())
        }
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Surface(Modifier.fillMaxSize(), color = palette.background) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Filled.AutoStories, null, tint = colors.primary, modifier = Modifier.size(64.dp))
                        Text("الْحَمْدُ لِلَّهِ", fontSize = 32.sp, fontWeight = FontWeight.Bold, color = palette.label)
                        Text(
                            "تَمَّتْ خَتْمَةُ الْقُرْآنِ الْكَرِيمِ بِحَمْدِ اللَّهِ وَتَوْفِيقِهِ",
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Medium,
                            color = gold,
                            textAlign = TextAlign.Center,
                        )
                    }
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(palette.card)
                            .border(1.dp, gold.copy(alpha = 0.3f), RoundedCornerShape(16.dp)).padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Text("الختمة رقم ${record.khatmaNumber}", fontWeight = FontWeight.SemiBold, color = palette.label)
                        HorizontalDivider()
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            CelebrationDetail("تاريخ البدء", dates.format(record.startedAt), palette)
                            CelebrationDetail("تاريخ الختم", dates.format(record.completedAt ?: Instant.now()), palette)
                            CelebrationDetail("المدة", "${record.durationInDays} يوماً", palette)
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(
                            onClick = onStartNewKhatma,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Icon(Icons.Filled.Refresh, null)
                            Spacer(Modifier.width(8.dp))
                            Text("بدء ختمة جديدة", fontWeight = FontWeight.Bold)
                        }
                        Button(
                            onClick = onViewStatistics,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = palette.card, contentColor = palette.label),
                        ) {
                            Text("عرض الإحصائيات", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CelebrationDetail(title: String, value: String, palette: KhatmaStatsColors) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, fontSize = 12.sp, color = palette.secondary)
        Text(value, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = palette.label)
    }
}
