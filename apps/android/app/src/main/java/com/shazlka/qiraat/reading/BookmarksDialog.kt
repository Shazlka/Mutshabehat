package com.shazlka.qiraat.reading

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.shazlka.qiraat.core.MushafPage
import com.shazlka.qiraat.reader.rememberUthmanicFont
import com.shazlka.qiraat.ui.TokenColor
import com.shazlka.qiraat.ui.Tokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DecimalStyle
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.roundToInt

private const val SEARCH_HINT = "بحث في الفواصل..."
private const val DELETE_LABEL = "حذف"
private val DarkSheet = compositionLocalOf { false }
private val BookmarkDate = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
    .withLocale(Locale.forLanguageTag("ar"))
    .withDecimalStyle(DecimalStyle.STANDARD.withZeroDigit('٠'))

private val TokenColor.current: Color
    @Composable get() = if (DarkSheet.current) dark else light

@Composable
internal fun BookmarksDialog(
    tracker: ReadingTracker,
    surahNames: Map<Int, String>,
    loadPage: suspend (Int) -> MushafPage,
    onSelectBookmark: (QuranBookmark) -> Unit,
    onDismiss: () -> Unit,
) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    Dialog(onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl, DarkSheet provides dark) {
            BookmarksSheet(tracker, surahNames, loadPage, onSelectBookmark, onDismiss)
        }
    }
}

@Composable
private fun BookmarksSheet(
    tracker: ReadingTracker,
    surahNames: Map<Int, String>,
    loadPage: suspend (Int) -> MushafPage,
    onSelectBookmark: (QuranBookmark) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var filter by rememberSaveable { mutableStateOf(BookmarkFilter.ALL) }
    var query by rememberSaveable { mutableStateOf("") }
    var revealedId by remember { mutableStateOf<String?>(null) }
    val bookmarks by produceState(emptyList<QuranBookmark>(), tracker, tracker.bookmarksVersion, filter, query) {
        value = withContext(Dispatchers.IO) { tracker.allBookmarks(filter.type, query) }
    }

    Surface(
        modifier = Modifier.fillMaxSize().padding(top = 4.dp),
        shape = RoundedCornerShape(topStart = 38.dp, topEnd = 38.dp),
        color = Tokens.bookmarkSheetBackground.current,
        contentColor = Tokens.bookmarkSheetInk.current,
    ) {
        Column {
            val dismiss by rememberUpdatedState(onDismiss)
            Box(
                Modifier.fillMaxWidth().height(70.dp).padding(horizontal = 16.dp)
                    .pointerInput(Unit) {
                        var distance = 0f
                        detectVerticalDragGestures(
                            onDragStart = { distance = 0f },
                            onDragEnd = { if (distance >= 72.dp.toPx()) dismiss() },
                            onVerticalDrag = { _, delta -> distance += delta },
                        )
                    },
            ) {
                Text("الفواصل", Modifier.align(Alignment.Center), fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.align(Alignment.CenterStart).heightIn(min = Tokens.MIN_HIT_TARGET_DP.dp),
                    border = BorderStroke(0.5.dp, Tokens.bookmarkDivider.current),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Tokens.bookmarkSheetInk.current),
                ) {
                    Text("إغلاق", fontSize = 17.sp, fontWeight = FontWeight.Medium)
                }
            }

            Column(
                Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                BookmarkFilters(filter) {
                    revealedId = null
                    filter = it
                }
                BookmarkSearch(query) {
                    revealedId = null
                    query = it
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = Tokens.bookmarkDivider.current)

            if (bookmarks.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        Modifier.padding(horizontal = 38.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(Icons.Default.BookmarkBorder, null, Modifier.size(52.dp), tint = Tokens.bookmarkSecondaryInk.current)
                        Spacer(Modifier.height(16.dp))
                        Text("لا توجد فواصل محفوظة", fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(6.dp))
                        Text(BOOKMARKS_HINT, color = Tokens.bookmarkSecondaryInk.current, fontSize = 17.sp, textAlign = TextAlign.Center)
                    }
                }
            } else {
                val uthmanicFont = rememberUthmanicFont()
                LazyColumn(Modifier.fillMaxSize()) {
                    items(bookmarks, key = { it.id }) { bookmark ->
                        val preview by produceState("", bookmark) {
                            value = bookmarkPreview(loadPage(bookmark.page), bookmark)
                        }
                        SwipeBookmarkRow(
                            revealed = revealedId == bookmark.id,
                            setRevealed = { show -> revealedId = bookmark.id.takeIf { show } },
                            onOpen = {
                                onSelectBookmark(bookmark)
                                onDismiss()
                            },
                            onDelete = {
                                revealedId = null
                                scope.launch { withContext(Dispatchers.IO) { tracker.removeBookmark(bookmark.id) } }
                            },
                        ) {
                            Column(
                                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                BookmarkDetails(bookmark, surahNames[bookmark.surah] ?: "سورة ${bookmark.surah}")
                                if (preview.isNotEmpty()) {
                                    Text(
                                        preview, Modifier.padding(top = 2.dp), fontFamily = uthmanicFont,
                                        fontSize = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                bookmark.note?.takeIf { it.isNotEmpty() }?.let {
                                    Text(it, Modifier.padding(top = 2.dp), fontSize = 12.sp, color = Tokens.bookmarkSecondaryInk.current)
                                }
                            }
                        }
                        HorizontalDivider(Modifier.padding(start = 16.dp), thickness = 0.5.dp, color = Tokens.bookmarkDivider.current)
                    }
                }
            }
        }
    }
}

@Composable
private fun BookmarkFilters(filter: BookmarkFilter, onChange: (BookmarkFilter) -> Unit) {
    val height = 32.dp
    // The rail stays 32 dp tall while the full row provides the touch target.
    Box(Modifier.fillMaxWidth().height(Tokens.MIN_HIT_TARGET_DP.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxWidth().height(height).background(Tokens.bookmarkSegmentFill.current, CircleShape))
        Row(Modifier.fillMaxWidth().selectableGroup().padding(horizontal = 2.dp)) {
            BookmarkFilter.entries.forEach { item ->
                Box(
                    Modifier.weight(1f).height(Tokens.MIN_HIT_TARGET_DP.dp)
                        .selectable(selected = item == filter, role = Role.Tab, onClick = { onChange(item) }),
                    contentAlignment = Alignment.Center,
                ) {
                    if (item == filter) {
                        Box(Modifier.fillMaxWidth().height(height - 4.dp).background(Tokens.bookmarkSegmentSelected.current, CircleShape))
                    }
                    Text(item.title, fontSize = 13.sp, fontWeight = if (item == filter) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
    }
}

@Composable
private fun BookmarkSearch(query: String, onQueryChange: (String) -> Unit) {
    val textStyle = TextStyle(color = Tokens.bookmarkSheetInk.current, fontSize = 17.sp, textAlign = TextAlign.Start)
    BasicTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = SEARCH_HINT },
        singleLine = true,
        textStyle = textStyle,
        cursorBrush = SolidColor(Tokens.bookmarkAccent.current),
        decorationBox = { input ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 39.dp)
                    .background(Tokens.bookmarkSearchFill.current, RoundedCornerShape(10.dp)).padding(start = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.Search, null, Modifier.size(20.dp), tint = Tokens.bookmarkSecondaryInk.current)
                Box(Modifier.weight(1f).padding(end = if (query.isEmpty()) 8.dp else 0.dp)) {
                    if (query.isEmpty()) Text(SEARCH_HINT, style = textStyle.copy(color = Tokens.bookmarkSearchPlaceholder.current))
                    input()
                }
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }, modifier = Modifier.size(39.dp)) {
                        Icon(Icons.Default.Cancel, "مسح البحث", Modifier.size(20.dp), tint = Tokens.bookmarkSecondaryInk.current)
                    }
                }
            }
        },
    )
}

@Composable
private fun BookmarkDetails(bookmark: QuranBookmark, surahName: String) {
    val accent = Tokens.bookmarkAccent.current
    val badgeColor = if (bookmark.type == BookmarkType.AYAH) accent else Tokens.caution.current
    val date = remember(bookmark.createdAt) { BookmarkDate.format(bookmark.createdAt.atZone(ZoneId.systemDefault())) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(surahName, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text("•", color = Tokens.bookmarkSecondaryInk.current)
                if (bookmark.type == BookmarkType.AYAH) {
                    Text("آية ${ArabicDigits.format(bookmark.ayah)}", color = accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
                Text("•", color = Tokens.bookmarkSecondaryInk.current)
                Text("صفحة ${ArabicDigits.format(bookmark.page)}", color = Tokens.bookmarkSecondaryInk.current, fontSize = 15.sp)
            }
            Text(date, color = Tokens.bookmarkSecondaryInk.current, fontSize = 12.sp)
        }
        Text(
            bookmark.type.title,
            Modifier.background(badgeColor.copy(alpha = 0.12f), CircleShape).padding(horizontal = 10.dp, vertical = 4.dp),
            color = badgeColor, fontSize = 12.sp, fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun SwipeBookmarkRow(
    revealed: Boolean,
    setRevealed: (Boolean) -> Unit,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
    content: @Composable () -> Unit,
) {
    val actionWidth = 72.dp
    val actionWidthPx = with(LocalDensity.current) { actionWidth.toPx() }
    // In RTL, the trailing action sits on the physical left and a rightward drag reveals it.
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) 1 else -1
    var dragDistance by remember { mutableStateOf<Float?>(null) }
    val restingOffset by animateFloatAsState(if (revealed) actionWidthPx else 0f, label = "Bookmark swipe")
    val offset = dragDistance ?: restingOffset
    val updateReveal by rememberUpdatedState(setRevealed)
    val delete by rememberUpdatedState(onDelete)

    Box(Modifier.fillMaxWidth().clipToBounds()) {
        if (offset > 0f) {
            Box(Modifier.matchParentSize().background(Tokens.bookmarkDeleteFill.current), contentAlignment = Alignment.CenterEnd) {
                Column(
                    Modifier.width(actionWidth).fillMaxHeight()
                        .clickable(enabled = revealed, role = Role.Button, onClick = onDelete),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    val ink = Tokens.onFillLight
                    Icon(Icons.Default.Delete, null, tint = ink)
                    Text(DELETE_LABEL, color = ink, fontSize = 12.sp)
                }
            }
        }
        Box(
            Modifier.fillMaxWidth().absoluteOffset { IntOffset((offset * direction).roundToInt(), 0) }
                .background(Tokens.bookmarkSheetBackground.current)
                .pointerInput(actionWidthPx, direction, revealed) {
                    detectHorizontalDragGestures(
                        onDragStart = { dragDistance = if (revealed) actionWidthPx else 0f },
                        onDragCancel = { dragDistance = null },
                        onDragEnd = {
                            val distance = dragDistance ?: 0f
                            dragDistance = null
                            when (bookmarkSwipe(distance, actionWidthPx, size.width)) {
                                BookmarkSwipe.CLOSE -> updateReveal(false)
                                BookmarkSwipe.REVEAL -> updateReveal(true)
                                BookmarkSwipe.DELETE -> delete()
                            }
                        },
                        onHorizontalDrag = { _, delta ->
                            dragDistance = ((dragDistance ?: 0f) + delta * direction).coerceIn(0f, size.width.toFloat())
                        },
                    )
                }
                .clickable(role = Role.Button) { if (revealed) setRevealed(false) else onOpen() }
                .semantics {
                    customActions = listOf(CustomAccessibilityAction(DELETE_LABEL) { onDelete(); true })
                },
        ) { content() }
    }
}
