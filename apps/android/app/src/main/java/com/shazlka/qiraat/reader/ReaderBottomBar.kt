package com.shazlka.qiraat.reader

import com.shazlka.qiraat.ui.QiraatBottomSheet
import com.shazlka.qiraat.ui.BarPopoverSurface
import com.shazlka.qiraat.ui.ReaderAccessibility
import com.shazlka.qiraat.ui.minTouchTarget
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalContext
import com.shazlka.qiraat.reading.nextUnreadPage
import com.shazlka.qiraat.reading.BookmarksScreen
import com.shazlka.qiraat.reading.SurahProgressFilter
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.shazlka.qiraat.core.MUSHAF_PAGE_COUNT
import com.shazlka.qiraat.core.QiraatCatalog
import com.shazlka.qiraat.core.QiraatFilter
import com.shazlka.qiraat.core.Surah
import com.shazlka.qiraat.reading.ArabicDigits
import com.shazlka.qiraat.reading.BookmarkType
import com.shazlka.qiraat.reading.QuranBookmark
import com.shazlka.qiraat.reading.ReadingTracker
import com.shazlka.qiraat.reading.SurahProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.withContext

enum class FooterMenuSlot { QIRAAT, MORE }

private val KhatmaGreen = Color(0xFF2E7D32)

internal fun filterIndexSurahs(
    surahs: List<Surah>,
    surahsProgress: Map<Int, SurahProgress>,
    searchQuery: String,
    selectedFilter: SurahProgressFilter,
): List<Surah> {
    val trimmed = searchQuery.trim()
    return surahs.filter { surah ->
        val progress = surahsProgress[surah.number]
        val matchesSearch = trimmed.isEmpty() ||
            surah.name.contains(trimmed) ||
            surah.number.toString() == trimmed
        val matchesFilter = when (selectedFilter) {
            SurahProgressFilter.ALL -> true
            SurahProgressFilter.REMAINING -> progress == null || !progress.isCompleted
            SurahProgressFilter.COMPLETED -> progress != null && progress.isCompleted
            SurahProgressFilter.STARTED -> progress != null && progress.isStarted
        }
        matchesSearch && matchesFilter
    }
}

internal fun isSurahContainingPage(surah: Surah, currentPage: Int): Boolean {
    return currentPage in surah.firstPage..surah.lastPage
}

internal fun juzStartPage(juzNum: Int, juzStartPages: Map<Int, Int>): Int {
    return juzStartPages[juzNum] ?: (juzNum * 20 - 18).coerceIn(1, MUSHAF_PAGE_COUNT)
}

internal fun isJuzContainingPage(
    juzNum: Int,
    currentPage: Int,
    juzStartPages: Map<Int, Int>,
): Boolean {
    val page = juzStartPage(juzNum, juzStartPages)
    if (currentPage < page) return false
    if (juzNum >= 30) return true
    val nextStart = juzStartPages[juzNum + 1] ?: (page + 20)
    return currentPage < nextStart
}

/**
 * Exact port of iOS `ReaderBottomBar.swift` and `FooterTabBar.swift`:
 * A single floating glass capsule footer bar at the bottom of the reader paper.
 * Six action destinations laid out RTL:
 * [الفهرس | بحث | الفواصل | القراءات | المزيد | الإعدادات]
 */
@Composable
fun ReaderBottomBar(
    qiraatEnabled: Boolean,
    qiraatFilter: QiraatFilter,
    catalog: QiraatCatalog,
    modifier: Modifier = Modifier,
    openMenu: FooterMenuSlot? = null,
    onToggleMenu: (FooterMenuSlot) -> Unit = {},
    onOpenIndex: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenBookmarks: () -> Unit,
    onToggleQiraatEnabled: () -> Unit = {},
    onOpenPicker: () -> Unit = {},
    onOpenSummary: () -> Unit = {},
    onOpenLegend: () -> Unit = {},
    onOpenPreferences: () -> Unit = {},
    onOpenUsul: () -> Unit = {},
    onOpenMutshabehat: () -> Unit = {},
    onOpenMemorization: () -> Unit = {},
    onOpenMutoon: () -> Unit = {},
    onOpenSettings: () -> Unit,
) {
    var internalMenu by remember { mutableStateOf<FooterMenuSlot?>(null) }
    val effectiveMenu = openMenu ?: internalMenu

    fun handleMenuToggle(slot: FooterMenuSlot) {
        onToggleMenu(slot)
        internalMenu = if (internalMenu == slot) null else slot
    }

    val isDark = isSystemInDarkTheme()
    val sourceDensity = LocalDensity.current
    val barBg = if (isDark) {
        Brush.verticalGradient(
            listOf(
                Color(0xFF26262A).copy(alpha = 0.88f),
                Color(0xFF18181B).copy(alpha = 0.80f),
            )
        )
    } else {
        Brush.verticalGradient(
            listOf(
                Color(0xFFFFFFFF).copy(alpha = 0.88f),
                Color(0xFFF3F3F7).copy(alpha = 0.78f),
            )
        )
    }
    val barBorder = if (isDark) {
        BorderStroke(
            1.dp,
            Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = 0.28f),
                    Color.White.copy(alpha = 0.08f),
                )
            )
        )
    } else {
        BorderStroke(
            1.dp,
            Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = 0.75f),
                    Color.White.copy(alpha = 0.22f),
                )
            )
        )
    }

    CompositionLocalProvider(
        LocalLayoutDirection provides LayoutDirection.Rtl,
        LocalDensity provides Density(sourceDensity.density, cappedReaderFontScale(sourceDensity.fontScale)),
    ) {
        Box(
            modifier = modifier.fillMaxWidth(),
            contentAlignment = Alignment.BottomCenter
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .height(62.dp)
                    .shadow(
                        elevation = 8.dp,
                        shape = RoundedCornerShape(32.dp),
                        spotColor = Color.Black.copy(alpha = 0.18f),
                    ),
                shape = RoundedCornerShape(32.dp),
                color = Color.Transparent,
                border = barBorder
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(barBg),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        FooterBarItem(
                            title = "الفهرس",
                            icon = Icons.Default.FormatListBulleted,
                            tag = "open-index",
                            onClick = onOpenIndex
                        )

                        FooterBarItem(
                            title = "بحث",
                            icon = Icons.Default.Search,
                            tag = "search-button",
                            onClick = onOpenSearch
                        )

                        FooterBarItem(
                            title = "الفواصل",
                            icon = Icons.Default.Bookmark,
                            tag = "bookmarks-button",
                            onClick = onOpenBookmarks
                        )

                        FooterBarItem(
                            title = "القراءات",
                            icon = Icons.Default.AutoStories,
                            tag = "qiraat-button",
                            stateText = ReaderAccessibility.qiraatEnabledState(qiraatEnabled),
                            isActive = qiraatEnabled || effectiveMenu == FooterMenuSlot.QIRAAT,
                            onClick = { handleMenuToggle(FooterMenuSlot.QIRAAT) }
                        )

                        FooterBarItem(
                            title = "المزيد",
                            icon = Icons.Default.MoreHoriz,
                            tag = "more-button",
                            isActive = effectiveMenu == FooterMenuSlot.MORE,
                            onClick = { handleMenuToggle(FooterMenuSlot.MORE) }
                        )

                        FooterBarItem(
                            title = "الإعدادات",
                            icon = Icons.Default.Settings,
                            tag = "settings-button",
                            onClick = onOpenSettings
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.FooterBarItem(
    title: String,
    icon: ImageVector,
    tag: String = title,
    stateText: String? = null,
    isActive: Boolean = false,
    onClick: () -> Unit
) {
    val ink = MaterialTheme.colorScheme.onSurface
    val activeColor = MaterialTheme.colorScheme.primary

    Box(
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .minTouchTarget(minWidth = 48.dp, minHeight = 48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = title
                if (stateText != null) stateDescription = stateText
                role = Role.Button
            }
            .testTag(tag),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(contentAlignment = Alignment.TopEnd) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (isActive) activeColor else ink,
                    modifier = Modifier.size(22.dp)
                )
                if (isActive) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .background(activeColor, CircleShape)
                    )
                }
            }
            Spacer(Modifier.height(3.dp))
            Text(
                text = title,
                fontSize = 11.sp,
                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                color = if (isActive) activeColor else ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Port of iOS `QiraatHubContent`:
 * The floating glass popup menu anchored above the Qiraat button on the reader bottom bar.
 */
@Composable
fun QiraatGlassMenu(
    qiraatEnabled: Boolean,
    hidesUsul: Boolean,
    filterLabel: String,
    onToggleEnabled: () -> Unit,
    onOpenPicker: () -> Unit,
    onOpenLegend: () -> Unit,
    onOpenSummary: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenUsul: () -> Unit,
    onOpenPreferences: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDark = isSystemInDarkTheme()
    val glassBg = if (isDark) {
        Brush.verticalGradient(
            listOf(
                Color(0xFF28282D).copy(alpha = 0.99f),
                Color(0xFF1B1B1E).copy(alpha = 0.98f),
            )
        )
    } else {
        Brush.verticalGradient(
            listOf(
                Color(0xFFFCFCFE).copy(alpha = 0.99f),
                Color(0xFFF2F2F6).copy(alpha = 0.98f),
            )
        )
    }
    val glassBorder = if (isDark) {
        BorderStroke(
            1.dp,
            Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = 0.28f),
                    Color.White.copy(alpha = 0.08f),
                )
            )
        )
    } else {
        BorderStroke(
            1.dp,
            Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = 0.70f),
                    Color.White.copy(alpha = 0.20f),
                )
            )
        )
    }

    BarPopoverSurface(
        modifier = modifier
            .widthIn(max = 330.dp)
            .fillMaxWidth(0.92f),
        border = glassBorder
    ) {
        Box(
            modifier = Modifier
                .background(glassBg)
                .heightIn(max = 460.dp)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 6.dp)
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(onClick = onToggleEnabled)
                        .testTag("qiraat-hub-toggle")
                        .padding(horizontal = 20.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "إظهار علامات القراءات",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Switch(
                        checked = qiraatEnabled,
                        onCheckedChange = { onToggleEnabled() },
                        modifier = Modifier.scale(0.85f)
                    )
                }

                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 20.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.22f)
                )

                BarMenuRow(
                    title = filterLabel,
                    icon = Icons.Default.FilterList,
                    enabled = qiraatEnabled,
                    tag = "qiraat-filter",
                    onClick = onOpenPicker
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 20.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.18f)
                )

                BarMenuRow(
                    title = "مفتاح الألوان",
                    icon = Icons.Default.Palette,
                    tag = "qiraat-hub-legend",
                    onClick = onOpenLegend
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 20.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.18f)
                )

                BarMenuRow(
                    title = "خلافات الصفحة",
                    icon = Icons.Default.ReceiptLong,
                    tag = "qiraat-hub-page-summary",
                    onClick = onOpenSummary
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 20.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.18f)
                )

                BarMenuRow(
                    title = "البحث في القراءات",
                    icon = Icons.Default.Search,
                    tag = "qiraat-hub-search",
                    onClick = onOpenSearch
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 20.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.18f)
                )

                if (showsUsulMenu(hidesUsul)) {
                    BarMenuRow(
                        title = "أصول القراءات",
                        icon = Icons.Default.MenuBook,
                        tag = "qiraat-hub-usul-index",
                        onClick = onOpenUsul
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 20.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.18f)
                    )
                }

                BarMenuRow(
                    title = "تفضيلات القراءات",
                    icon = Icons.Default.Tune,
                    onClick = onOpenPreferences
                )
            }
        }
    }
}

/**
 * Port of iOS More Menu in `ReaderBottomBar.swift`:
 * Shows المتشابهات, الحفظ, التسميع, المتون
 */
@Composable
fun MoreGlassMenu(
    onOpenRecitation: () -> Unit,
    onOpenMutshabehat: () -> Unit,
    onOpenMemorization: () -> Unit,
    onOpenMutoon: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDark = isSystemInDarkTheme()
    val glassBg = if (isDark) {
        Brush.verticalGradient(
            listOf(
                Color(0xFF28282D).copy(alpha = 0.99f),
                Color(0xFF1B1B1E).copy(alpha = 0.98f),
            )
        )
    } else {
        Brush.verticalGradient(
            listOf(
                Color(0xFFFCFCFE).copy(alpha = 0.99f),
                Color(0xFFF2F2F6).copy(alpha = 0.98f),
            )
        )
    }
    val glassBorder = if (isDark) {
        BorderStroke(
            1.dp,
            Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = 0.28f),
                    Color.White.copy(alpha = 0.08f),
                )
            )
        )
    } else {
        BorderStroke(
            1.dp,
            Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = 0.70f),
                    Color.White.copy(alpha = 0.20f),
                )
            )
        )
    }

    BarPopoverSurface(
        modifier = modifier
            .widthIn(max = 280.dp)
            .fillMaxWidth(0.85f),
        border = glassBorder
    ) {
        Box(
            modifier = Modifier
                .background(glassBg)
                .padding(vertical = 6.dp)
        ) {
            Column {
                BarMenuRow(
                    title = "المتشابهات",
                    icon = Icons.Default.Layers,
                    tag = "mutshabehat-button",
                    onClick = onOpenMutshabehat
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 20.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.20f)
                )
                BarMenuRow(
                    title = "الحفظ",
                    icon = Icons.Default.Book,
                    tag = "memorization-button",
                    onClick = onOpenMemorization
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 20.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.20f)
                )
                BarMenuRow(
                    title = "التسميع",
                    icon = Icons.Default.Mic,
                    tag = "recitation-button",
                    onClick = onOpenRecitation
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 20.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.20f)
                )
                BarMenuRow(
                    title = "المتون",
                    icon = Icons.Default.LibraryBooks,
                    tag = "mutoon-button",
                    onClick = onOpenMutoon
                )
            }
        }
    }
}

@Composable
fun BarMenuRow(
    title: String,
    icon: ImageVector,
    enabled: Boolean = true,
    tag: String? = null,
    onClick: () -> Unit
) {
    val alpha = if (enabled) 1f else 0.38f
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { role = Role.Button }
            .then(if (tag != null) Modifier.testTag(tag) else Modifier)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha),
            modifier = Modifier.weight(1f)
        )
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary.copy(alpha = alpha),
            modifier = Modifier.size(22.dp)
        )
    }
}

private fun Modifier.scale(ratio: Float): Modifier = this.then(Modifier.size((52 * ratio).dp, (32 * ratio).dp))

/**
 * Port of iOS `IndexSheet`:
 * Full-screen dialog allowing navigation to any Surah (1-114) with khatma progress & filtering,
 * Juz (1-30), or Bookmark. Opened on the bookmarks (the footer's «الفواصل»), it is the iOS bookmarks sheet instead.
 */
@Composable
fun IndexDialog(
    surahs: List<Surah>,
    juzStartPages: Map<Int, Int>,
    bookmarks: List<QuranBookmark>,
    readingTracker: ReadingTracker? = null,
    currentPage: Int = 1,
    initialTab: Int = 0,
    onSelectPage: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    if (initialTab == 2 && readingTracker != null) {
        Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxSize()) {
                BookmarksScreen(
                    tracker = readingTracker,
                    surahNames = surahs.associate { it.number to it.name },
                    onSelectBookmark = { bookmark ->
                        onSelectPage(bookmark.page)
                        onDismiss()
                    },
                    onBack = onDismiss,
                    modifier = Modifier.statusBarsPadding().navigationBarsPadding(),
                )
            }
        }
        return
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedTab by remember { mutableIntStateOf(initialTab.coerceIn(0, 2)) }
    var selectedFilter by remember { mutableStateOf(SurahProgressFilter.ALL) }
    var searchQuery by remember { mutableStateOf("") }

    val view = LocalView.current
    val haptic = LocalHapticFeedback.current

    val surahsProgress by produceState(
        initialValue = emptyMap<Int, SurahProgress>(),
        readingTracker,
        surahs,
        readingTracker?.progressVersion,
    ) {
        value = if (readingTracker == null || surahs.isEmpty()) {
            emptyMap()
        } else {
            withContext(Dispatchers.IO) {
                readingTracker.surahProgressList(surahs).associateBy { it.surahNumber }
            }
        }
    }

    QiraatBottomSheet(onDismiss, containerColor = MaterialTheme.colorScheme.background) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Top Header Bar
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 2.dp,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = onDismiss) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "رجوع",
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        Text(
                            text = "الفهرس",
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                        Spacer(Modifier.weight(1f))
                        if (readingTracker != null) {
                            val completedCount = surahsProgress.values.count { it.isCompleted }
                            Surface(
                                modifier = Modifier.padding(end = 4.dp),
                                shape = RoundedCornerShape(12.dp),
                                color = if (completedCount > 0) {
                                    KhatmaGreen.copy(alpha = 0.12f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                },
                            ) {
                                Text(
                                    text = "الختمة: ${ArabicDigits.formatWhole(completedCount.toLong())} / ١١٤",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (completedCount > 0) {
                                        KhatmaGreen
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                )
                            }
                        }
                    }
                }

                // Tab Bar
                PrimaryTabRow(
                    selectedTabIndex = selectedTab,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = {
                            Text(
                                text = "السور (١١٤)",
                                fontWeight = if (selectedTab == 0) FontWeight.Bold else FontWeight.Normal,
                            )
                        }
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = {
                            Text(
                                text = "الأجزاء (٣٠)",
                                fontWeight = if (selectedTab == 1) FontWeight.Bold else FontWeight.Normal,
                            )
                        }
                    )
                    Tab(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        text = {
                            Text(
                                text = "الفواصل (${ArabicDigits.formatWhole(bookmarks.size.toLong())})",
                                fontWeight = if (selectedTab == 2) FontWeight.Bold else FontWeight.Normal,
                            )
                        }
                    )
                }

                when (selectedTab) {
                    0 -> {
                        // Filter Chips
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            SurahProgressFilter.entries.forEach { option ->
                                FilterChip(
                                    selected = selectedFilter == option,
                                    onClick = { selectedFilter = option },
                                    modifier = Modifier.weight(1f),
                                    label = {
                                        Text(
                                            text = option.title,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            fontWeight = if (selectedFilter == option) FontWeight.Bold else FontWeight.Normal,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                )
                            }
                        }

                        // Search Field
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            placeholder = { Text("ابحث باسم السورة أو رقمها…", fontSize = 14.sp) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Search,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                            trailingIcon = {
                                if (searchQuery.isNotEmpty()) {
                                    IconButton(onClick = { searchQuery = "" }) {
                                        Icon(
                                            imageVector = Icons.Default.Clear,
                                            contentDescription = "مسح البحث",
                                        )
                                    }
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                        )

                        val filteredSurahs = remember(searchQuery, selectedFilter, surahs, surahsProgress) {
                            filterIndexSurahs(surahs, surahsProgress, searchQuery, selectedFilter)
                        }

                        // Opens with the current surah in view, a few rows down from the top.
                        val surahListState = rememberLazyListState(
                            initialFirstVisibleItemIndex = (surahs.indexOfFirst { isSurahContainingPage(it, currentPage) } - 4)
                                .coerceAtLeast(0),
                        )
                        LaunchedEffect(surahListState) {
                            snapshotFlow { surahListState.firstVisibleItemIndex }
                                .drop(1)
                                .collect {
                                    if (surahListState.isScrollInProgress) {
                                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                }
                        }

                        if (filteredSurahs.isEmpty()) {
                            Column(
                                Modifier.fillMaxSize(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                            ) {
                                Icon(Icons.Default.Inbox, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    text = "لا توجد سور مطابقة للتصفية",
                                    fontSize = 15.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                state = surahListState,
                            ) {
                                items(filteredSurahs, key = { it.number }) { surah ->
                                    IndexSurahRow(
                                        surah = surah,
                                        progress = surahsProgress[surah.number],
                                        isCurrent = isSurahContainingPage(surah, currentPage),
                                        showUnread = selectedFilter == SurahProgressFilter.REMAINING,
                                        onClick = {
                                            scope.launch {
                                                val page = readingTracker?.nextUnreadPage(context, surah) ?: surah.firstPage
                                                onSelectPage(page)
                                                onDismiss()
                                            }
                                        },
                                    )
                                    HorizontalDivider(
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.20f),
                                    )
                                }
                            }
                        }
                    }

                    1 -> {
                        val juzListState = rememberLazyListState(
                            initialFirstVisibleItemIndex = ((1..30).indexOfFirst { isJuzContainingPage(it, currentPage, juzStartPages) } - 4)
                                .coerceAtLeast(0),
                        )
                        LaunchedEffect(juzListState) {
                            snapshotFlow { juzListState.firstVisibleItemIndex }
                                .drop(1)
                                .collect {
                                    if (juzListState.isScrollInProgress) {
                                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                }
                        }

                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            state = juzListState,
                        ) {
                            items(30) { index ->
                                val juzNum = index + 1
                                val page = juzStartPage(juzNum, juzStartPages)
                                val isCurrentJuz = isJuzContainingPage(juzNum, currentPage, juzStartPages)

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .clickable {
                                            onSelectPage(page)
                                            onDismiss()
                                        }
                                        .background(
                                            if (isCurrentJuz) {
                                                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.20f)
                                            } else {
                                                Color.Transparent
                                            }
                                        )
                                        .semantics(mergeDescendants = true) { selected = isCurrentJuz }
                                        .testTag("index-row-الجزء $juzNum")
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Surface(
                                        modifier = Modifier.size(36.dp),
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.70f),
                                    ) {
                                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                            Text(
                                                text = ArabicDigits.formatWhole(juzNum.toLong()),
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.secondary,
                                            )
                                        }
                                    }

                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "الجزء ${ArabicDigits.formatWhole(juzNum.toLong())}",
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        Text(
                                            text = "يبدأ من صفحة ${ArabicDigits.formatWhole(page.toLong())}",
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }

                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.60f),
                                    ) {
                                        Text(
                                            text = "ص ${ArabicDigits.formatWhole(page.toLong())}",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.20f),
                                )
                            }
                        }
                    }

                    2 -> {
                        if (bookmarks.isEmpty()) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.BookmarkBorder,
                                        contentDescription = null,
                                        modifier = Modifier.size(36.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        text = "لا توجد فواصل محفوظة",
                                        fontSize = 15.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        } else {
                            val bmListState = rememberLazyListState()
                            LaunchedEffect(bmListState) {
                                snapshotFlow { bmListState.firstVisibleItemIndex }
                                    .drop(1)
                                    .collect {
                                        if (bmListState.isScrollInProgress) {
                                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                    }
                            }

                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                state = bmListState,
                            ) {
                                items(bookmarks, key = { it.id }) { bm ->
                                    IndexBookmarkRow(
                                        bookmark = bm,
                                        surahName = surahs.firstOrNull { it.number == bm.surah }?.name ?: "سورة ${bm.surah}",
                                        onClick = {
                                            onSelectPage(bm.page)
                                            onDismiss()
                                        },
                                    )
                                    HorizontalDivider(
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.20f),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** One surah of the index, as the iOS `surahRow`: number, name, page, and its progress in the current khatma. */
@Composable
private fun IndexSurahRow(surah: Surah, progress: SurahProgress?, isCurrent: Boolean, showUnread: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val read = progress?.readAyahsCount ?: 0
    val completed = progress?.isCompleted == true
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .background(if (isCurrent) colors.primary.copy(alpha = 0.12f) else Color.Transparent)
            .semantics(mergeDescendants = true) { selected = isCurrent }
            .testTag("index-row-${surah.name}")
            .heightIn(min = 48.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(surah.number.toString(), color = colors.onSurfaceVariant, modifier = Modifier.widthIn(min = 32.dp))
            Text(surah.name, fontSize = 20.sp, color = colors.onSurface)
            if (isCurrent) Icon(Icons.Default.Check, contentDescription = null, tint = colors.primary, modifier = Modifier.size(18.dp))
            if (completed) Icon(Icons.Default.CheckCircle, contentDescription = "مكتملة", tint = KhatmaGreen, modifier = Modifier.size(14.dp))
            Spacer(Modifier.weight(1f))
            Column(horizontalAlignment = Alignment.End) {
                Text("ص ${surah.firstPage}", color = colors.onSurfaceVariant)
                Text("${surah.ayahCount} آية", fontSize = 11.sp, color = colors.onSurfaceVariant)
            }
        }
        if (progress != null && read > 0) {
            Row(
                Modifier.fillMaxWidth().padding(start = 34.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LinearProgressIndicator(
                    progress = { (progress.percentage / 100.0).toFloat().coerceIn(0f, 1f) },
                    modifier = Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(2.dp)),
                    color = if (completed) KhatmaGreen else colors.primary,
                    trackColor = colors.surfaceVariant,
                )
                Text(
                    indexProgressText(progress),
                    fontSize = 11.sp,
                    fontWeight = if (completed) FontWeight.Bold else FontWeight.Normal,
                    color = if (completed) KhatmaGreen else colors.onSurfaceVariant,
                )
            }
        } else if (showUnread) {
            Text(
                "لم تُقرأ بعد • المتبقي: ${surah.ayahCount} آية",
                fontSize = 11.sp,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(start = 34.dp),
            )
        }
    }
}

internal fun indexProgressText(progress: SurahProgress): String =
    if (progress.isCompleted) {
        "مكتملة • ${progress.percentage.toInt()}%"
    } else {
        "${progress.readAyahsCount}/${progress.totalAyahsCount} • المتبقي: ${progress.remainingAyahsCount}"
    }

/** One bookmark of the index tab, as iOS: surah, ayah and page, and the bookmark's type. */
@Composable
private fun IndexBookmarkRow(bookmark: QuranBookmark, surahName: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(surahName, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (bookmark.type == BookmarkType.AYAH) {
                    Text("آية ${bookmark.ayah}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = colors.primary)
                }
                Text("صفحة ${bookmark.page}", fontSize = 12.sp, color = colors.onSurfaceVariant)
            }
        }
        Text(
            bookmark.type.title,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = colors.primary,
            modifier = Modifier.clip(CircleShape).background(colors.primary.copy(alpha = 0.12f)).padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}
