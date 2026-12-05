package com.shazlka.qiraat.reading

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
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
import com.shazlka.qiraat.core.MushafDatabase
import com.shazlka.qiraat.core.MushafPage
import com.shazlka.qiraat.core.Surah
import com.shazlka.qiraat.reader.rememberUthmanicFont
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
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

@Composable
fun AddReadingSessionDialog(
    surahs: List<Surah>,
    surahAyahCounts: Map<Int, Int>,
    onDismiss: () -> Unit,
    onSaveSession: (Int, Int, Int, Int, Int) -> Unit,
    onSavePageSession: (Int, Int, Int) -> Unit,
) {
    var modeBySurah by remember { mutableStateOf(true) }
    var startSurah by remember { mutableIntStateOf(1) }
    var startAyah by remember { mutableIntStateOf(1) }
    var endSurah by remember { mutableIntStateOf(1) }
    var endAyah by remember { mutableIntStateOf(7) }
    var startPage by remember { mutableIntStateOf(1) }
    var endPage by remember { mutableIntStateOf(1) }
    var durationMinutes by remember { mutableIntStateOf(15) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(16.dp), tonalElevation = 6.dp) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("تسجيل جلسة قراءة", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    FilterChip(selected = modeBySurah, onClick = { modeBySurah = true }, label = { Text("حسب السورة") })
                    FilterChip(selected = !modeBySurah, onClick = { modeBySurah = false }, label = { Text("حسب الصفحة") })
                }

                if (modeBySurah) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = startSurah.toString(),
                            onValueChange = { startSurah = it.toIntOrNull() ?: 1 },
                            label = { Text("من سورة") },
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = startAyah.toString(),
                            onValueChange = { startAyah = it.toIntOrNull() ?: 1 },
                            label = { Text("من آية") },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = endSurah.toString(),
                            onValueChange = { endSurah = it.toIntOrNull() ?: 1 },
                            label = { Text("إلى سورة") },
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = endAyah.toString(),
                            onValueChange = { endAyah = it.toIntOrNull() ?: 1 },
                            label = { Text("إلى آية") },
                            modifier = Modifier.weight(1f),
                        )
                    }
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = startPage.toString(),
                            onValueChange = { startPage = it.toIntOrNull() ?: 1 },
                            label = { Text("من صفحة") },
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = endPage.toString(),
                            onValueChange = { endPage = it.toIntOrNull() ?: 1 },
                            label = { Text("إلى صفحة") },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                OutlinedTextField(
                    value = durationMinutes.toString(),
                    onValueChange = { durationMinutes = it.toIntOrNull() ?: 15 },
                    label = { Text("المدة بالدقائق") },
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("إلغاء") }
                    Button(onClick = {
                        if (modeBySurah) {
                            onSaveSession(startSurah, startAyah, endSurah, endAyah, durationMinutes)
                        } else {
                            onSavePageSession(startPage, endPage, durationMinutes)
                        }
                    }) { Text("حفظ الجلسة") }
                }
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
