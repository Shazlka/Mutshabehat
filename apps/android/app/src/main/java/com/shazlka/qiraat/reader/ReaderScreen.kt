package com.shazlka.qiraat.reader

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.viewmodel.compose.viewModel
import com.shazlka.qiraat.core.MUSHAF_PAGE_COUNT
import com.shazlka.qiraat.core.MushafPage
import com.shazlka.qiraat.core.PageMetadata
import com.shazlka.qiraat.core.PageLayoutConstants
import com.shazlka.qiraat.core.QcfFontStore
import com.shazlka.qiraat.core.QiraatPageSummary
import com.shazlka.qiraat.core.Rect
import com.shazlka.qiraat.core.Spread
import com.shazlka.qiraat.core.filterName
import com.shazlka.qiraat.memorization.MemorizationDashboardScreen
import com.shazlka.qiraat.reading.ArabicDigits
import com.shazlka.qiraat.reading.BookmarkType
import com.shazlka.qiraat.reading.BookmarksDialog
import com.shazlka.qiraat.reading.KhatmaCelebrationDialog
import com.shazlka.qiraat.reading.QuranBookmark
import com.shazlka.qiraat.reading.ReadingStatisticsScreen
import com.shazlka.qiraat.reading.bookmarkAyahWords
import com.shazlka.qiraat.settings.SettingsScreen
import com.shazlka.qiraat.ui.QiraatTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ReaderScreen(model: ReaderViewModel = viewModel()) {
    when (val state = model.state) {
        ReaderState.Loading -> LoadingReader()
        is ReaderState.Failed -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(state.message, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(24.dp))
        }
        is ReaderState.Ready -> QiraatTheme(appearance = model.appearance) {
            ReadyReader(model, state.initialPage)
        }
    }
}

@Composable
private fun LoadingReader() {
    Column(
        Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator(modifier = Modifier.size(42.dp))
        Spacer(Modifier.height(16.dp))
        Text("جارٍ تجهيز المصحف…")
    }
}

@Composable
private fun ReadyReader(model: ReaderViewModel, initialPage: Int) {
    val pagerState = rememberPagerState(initialPage = initialPage - 1, pageCount = { MUSHAF_PAGE_COUNT })
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf<WordSelection?>(null) }
    var peek by remember { mutableStateOf<WordSelection?>(null) }
    var showPicker by remember { mutableStateOf(false) }
    var showPreferences by remember { mutableStateOf(false) }
    var showLegend by remember { mutableStateOf(false) }
    var showSummary by remember { mutableStateOf(false) }
    var showCompare by remember { mutableStateOf<WordSelection?>(null) }
    var showQiraatHub by remember { mutableStateOf(false) }
    var qiraatHubTab by remember { mutableIntStateOf(0) }
    var showIndexDialog by remember { mutableStateOf(false) }
    var showBookmarksDialog by remember { mutableStateOf(false) }
    var memorizationPage by remember { mutableStateOf<Int?>(null) }
    var tab by remember { mutableStateOf(AppTab.READER) }
    var highlightedWordIDs by remember { mutableStateOf(emptySet<String>()) }
    var currentMushafPage by remember { mutableStateOf<MushafPage?>(null) }
    var openFooterMenu by remember { mutableStateOf<FooterMenuSlot?>(null) }
    val isDark = isSystemInDarkTheme()

    // Chrome visibility state: only the bottom footer bar hides; the header is always shown
    val chromeState = remember { mutableStateOf(true) }
    var chromeVisible by chromeState

    LaunchedEffect(chromeVisible) {
        if (!chromeVisible) openFooterMenu = null
    }

    LaunchedEffect(pagerState.currentPage) {
        val page = pagerState.currentPage + 1
        model.savePage(page)
        withContext(Dispatchers.IO) {
            model.fontStore.prewarm(QcfFontStore.neighbourhood(page))
        }
    }

    LaunchedEffect(pagerState.isScrollInProgress) {
        if (!pagerState.isScrollInProgress && pagerState.currentPageOffsetFraction != 0f) {
            pagerState.scrollToPage(pagerState.currentPage)
        }
    }

    // Auto-hide chrome after 10 seconds of inactivity if enabled in settings
    LaunchedEffect(chromeVisible, pagerState.currentPage, model.autoHideFooter) {
        if (chromeVisible && model.autoHideFooter) {
            delay(10_000)
            chromeVisible = false
        }
    }

    fun jumpToBookmark(bookmark: QuranBookmark) {
        tab = AppTab.READER
        highlightedWordIDs = emptySet()
        scope.launch {
            if (bookmark.type == BookmarkType.AYAH) {
                highlightedWordIDs = bookmarkAyahWords(model.page(bookmark.page), bookmark)
                    .map { it.id }.toSet()
            }
            pagerState.animateScrollToPage(bookmark.page - 1)
        }
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        if (tab == AppTab.READER) {
            if (showQiraatHub) {
                QiraatHub(
                    model = model,
                    initialTab = qiraatHubTab,
                    onClose = { showQiraatHub = false },
                    onNavigate = { page ->
                        showQiraatHub = false
                        scope.launch { pagerState.animateScrollToPage(page - 1) }
                    },
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .statusBarsPadding()
                ) {
                    // Mushaf Paper & Pager Column
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding()
                    ) {
                        val pageNumber = pagerState.currentPage + 1
                        val metadata by produceState<PageMetadata?>(null, pageNumber) {
                            value = model.page(pageNumber).metadata
                        }
                        ReaderHeader(
                            metadata = metadata?.takeIf { it.page == pageNumber },
                            pageNumber = pageNumber,
                            language = model.language,
                            khatmaPercent = model.readingTracker.khatmaPercent,
                            filter = if (model.qiraatEnabled) {
                                model.qiraatStore.catalog.readerHeaderFilter(model.qiraatFilter)
                            } else null,
                            isBookmarked = model.readingTracker.isPageBookmarked(pageNumber),
                            memorization = if (model.memorizationStore.showsBannerMark) {
                                model.memorizationStore.pageProgress(pageNumber)
                            } else null,
                            onTapHeader = { chromeVisible = !chromeVisible },
                            onToggleBookmark = { model.togglePageBookmark(pageNumber) },
                            onOpenIndex = { showIndexDialog = true },
                            onOpenStatistics = { tab = AppTab.READING_STATS },
                            onOpenQiraatPicker = { showPicker = true },
                            onOpenMemorization = { memorizationPage = pageNumber },
                        )

                        HorizontalPager(
                            state = pagerState,
                            pageSize = PageSize.Fill,
                            beyondViewportPageCount = 1,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .clipToBounds(),
                            key = { it + 1 },
                        ) { index ->
                            var page by remember(index) { mutableStateOf<MushafPage?>(null) }
                            LaunchedEffect(index) {
                                page = model.page(index + 1)
                                if (index == pagerState.currentPage) currentMushafPage = page
                            }
                            BoxWithConstraints(
                                Modifier
                                    .fillMaxSize()
                                    .clipToBounds(),
                                contentAlignment = Alignment.Center,
                            ) {
                                page?.let { loaded ->
                                    val isSpread = Spread.isSpread(maxWidth.value, maxHeight.value)
                                    val density = LocalDensity.current
                                    val (pageWidthDp, pageHeightDp) = if (isSpread) {
                                        with(density) {
                                            val area = Rect(0f, 0f, (maxWidth / 2).toPx(), maxHeight.toPx())
                                            val fitted = PageLayoutConstants.fittedPageRect(area, stretch = false)
                                            fitted.width.toDp() to fitted.height.toDp()
                                        }
                                    } else {
                                        // Mobile portrait and single-page: stretch page to fill available width and height
                                        maxWidth to maxHeight
                                    }

                                    AndroidView(
                                        factory = { context -> MushafPageCanvas(context) },
                                        update = { view ->
                                            view.page = loaded
                                            view.fontStore = model.fontStore
                                            view.surahAyahCounts = model.surahAyahCounts
                                            view.surahNames = model.surahNames
                                            view.qiraatEnabled = model.qiraatEnabled
                                            view.qiraatFilter = model.qiraatFilter
                                            view.qiraatMarks = model.marks(loaded.number)
                                            view.appearance = model.appearance
                                            view.isSystemDark = isDark
                                            view.showsAyahMarker = model.memorizationStore.showsAyahMarker
                                            view.ayahStatuses = model.memorizationStore.statuses(loaded.number)
                                            view.highlightedWordIDs = highlightedWordIDs
                                            view.onWordTap = null
                                            view.onWordLongPress = { word ->
                                                view.qiraatMarks?.selection(word.ayahKey.surah, word.ayahKey.ayah, word.indexInAyah, model.qiraatFilter)?.let {
                                                    selected = WordSelection(word, it)
                                                }
                                            }
                                            view.onPageTap = {
                                                if (openFooterMenu == null) {
                                                    chromeVisible = !chromeVisible
                                                } else {
                                                    openFooterMenu = null
                                                }
                                            }
                                        },
                                        modifier = Modifier.size(pageWidthDp, pageHeightDp),
                                    )
                                } ?: CircularProgressIndicator(modifier = Modifier.size(28.dp))
                            }
                        }

                        // Bottom space under paper to guarantee bar never clips page content; a tap on it shows or hides the footer
                        Spacer(ReaderChromeTap.tapTarget(Modifier, chromeState).height(76.dp))
                    }

                    // Hoisted floating glass menus overlay above the footer capsule
                    if (openFooterMenu != null && chromeVisible) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = { openFooterMenu = null }
                                )
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .padding(start = 16.dp, end = 16.dp, bottom = 76.dp),
                            contentAlignment = Alignment.BottomCenter
                        ) {
                            AnimatedVisibility(
                                visible = openFooterMenu == FooterMenuSlot.QIRAAT,
                                enter = fadeIn(tween(180)) + scaleIn(tween(180), initialScale = 0.9f),
                                exit = fadeOut(tween(140)) + scaleOut(tween(140), targetScale = 0.9f),
                            ) {
                                QiraatGlassMenu(
                                    qiraatEnabled = model.qiraatEnabled,
                                    filterLabel = model.qiraatStore.catalog.filterName(model.qiraatFilter),
                                    onToggleEnabled = { model.updateQiraatEnabled(!model.qiraatEnabled) },
                                    onOpenPicker = { openFooterMenu = null; showPicker = true },
                                    onOpenLegend = { openFooterMenu = null; showLegend = true },
                                    onOpenSummary = { openFooterMenu = null; showSummary = true },
                                    onOpenSearch = { openFooterMenu = null; tab = AppTab.SEARCH },
                                    onOpenUsul = { openFooterMenu = null; qiraatHubTab = 0; showQiraatHub = true },
                                    onOpenPreferences = { openFooterMenu = null; showPreferences = true },
                                )
                            }
                            AnimatedVisibility(
                                visible = openFooterMenu == FooterMenuSlot.MORE,
                                enter = fadeIn(tween(180)) + scaleIn(tween(180), initialScale = 0.9f),
                                exit = fadeOut(tween(140)) + scaleOut(tween(140), targetScale = 0.9f),
                            ) {
                                MoreGlassMenu(
                                    onOpenMutshabehat = { openFooterMenu = null; tab = AppTab.MUTSHABEHAT },
                                    onOpenMemorization = { openFooterMenu = null; tab = AppTab.MEMORIZATION },
                                    onOpenMutoon = { openFooterMenu = null; qiraatHubTab = 2; showQiraatHub = true },
                                )
                            }
                        }
                    }

                    // Single iOS-Exact Floating Capsule Footer Bar
                    AnimatedVisibility(
                        visible = chromeVisible,
                        enter = fadeIn(tween(200)) + slideInVertically(tween(200)) { it },
                        exit = fadeOut(tween(200)) + slideOutVertically(tween(200)) { it },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                    ) {
                        ReaderBottomBar(
                            qiraatEnabled = model.qiraatEnabled,
                            qiraatFilter = model.qiraatFilter,
                            catalog = model.qiraatStore.catalog,
                            openMenu = openFooterMenu,
                            onToggleMenu = { slot ->
                                openFooterMenu = if (openFooterMenu == slot) null else slot
                            },
                            onOpenIndex = { openFooterMenu = null; showIndexDialog = true },
                            onOpenSearch = { openFooterMenu = null; tab = AppTab.SEARCH },
                            onOpenBookmarks = { openFooterMenu = null; showBookmarksDialog = true },
                            onToggleQiraatEnabled = { model.updateQiraatEnabled(!model.qiraatEnabled) },
                            onOpenPicker = { showPicker = true },
                            onOpenSummary = { showSummary = true },
                            onOpenLegend = { showLegend = true },
                            onOpenPreferences = { showPreferences = true },
                            onOpenUsul = { qiraatHubTab = 0; showQiraatHub = true },
                            onOpenMutshabehat = { tab = AppTab.MUTSHABEHAT },
                            onOpenMemorization = { tab = AppTab.MEMORIZATION },
                            onOpenMutoon = { qiraatHubTab = 2; showQiraatHub = true },
                            onOpenSettings = { openFooterMenu = null; tab = AppTab.SETTINGS }
                        )
                    }
                }
            }
        } else {
            // Sub-destinations: full-screen with clean top bar and return to Mushaf reader
            BackHandler { tab = AppTab.READER }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                // Statistics, settings (with its sub-screens) and المتشابهات have their own title bars.
                if (tab != AppTab.READING_STATS && tab != AppTab.SETTINGS && tab != AppTab.MUTSHABEHAT) {
                    Surface(
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        color = MaterialTheme.colorScheme.surface,
                        shadowElevation = 2.dp
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = { tab = AppTab.READER }) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "عودة للمصحف",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                            Text(
                                text = when (tab) {
                                    AppTab.MEMORIZATION -> "الحفظ"
                                    AppTab.SEARCH -> "البحث"
                                    else -> ""
                                },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.weight(1f))
                            TextButton(onClick = { tab = AppTab.READER }) {
                                Text("المصحف", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when (tab) {
                        AppTab.MUTSHABEHAT -> MutshabehatLibraryScreen(model, onClose = { tab = AppTab.READER }) { page, ids ->
                            highlightedWordIDs = ids
                            tab = AppTab.READER
                            scope.launch { pagerState.animateScrollToPage(page - 1) }
                        }
                        AppTab.MEMORIZATION -> {
                            MemorizationDashboardScreen(
                                store = model.memorizationStore,
                                surahs = model.surahs,
                                onOpenInMushaf = { page ->
                                    tab = AppTab.READER
                                    scope.launch { pagerState.animateScrollToPage(page - 1) }
                                },
                                onOpenBackup = {
                                    tab = AppTab.SETTINGS
                                },
                            )
                        }
                        AppTab.SEARCH -> QuranSearchScreen(model) { result ->
                            highlightedWordIDs = result.matchedWordIDs.toSet()
                            tab = AppTab.READER
                            scope.launch { pagerState.animateScrollToPage(result.page - 1) }
                        }
                        AppTab.SETTINGS -> SettingsScreen(
                            model,
                            onBack = { tab = AppTab.READER },
                            onSelectBookmark = ::jumpToBookmark,
                        ) { page ->
                            tab = AppTab.READER
                            scope.launch { pagerState.animateScrollToPage(page - 1) }
                        }
                        AppTab.READING_STATS -> {
                            ReadingStatisticsScreen(
                                tracker = model.readingTracker,
                                surahs = model.surahs,
                                surahAyahCounts = model.surahAyahCounts,
                                currentPage = model.currentPageNumber,
                                onNavigateToPage = { page ->
                                    tab = AppTab.READER
                                    scope.launch { pagerState.animateScrollToPage(page - 1) }
                                },
                                onBack = { tab = AppTab.READER },
                            )
                        }
                        else -> {}
                    }
                }
            }
        }

        // Sheets and Dialogs
        selected?.let { value ->
            QiraatWordSheet(value, model, { selected = null }, { showCompare = value; selected = null })
        }
        peek?.let { value ->
            QiraatPeekDialog(value, model.qiraatStore.catalog) { peek = null }
        }
        if (showPicker) QiraatPickerDialog(model) { showPicker = false }
        if (showPreferences) QiraatPreferencesDialog(model) { showPreferences = false }
        if (showLegend) QiraatLegendDialog(model) { showLegend = false }
        showCompare?.let { QiraatCompareDialog(it, model) { showCompare = null } }
        if (showSummary) {
            val page = currentMushafPage
            val data = page?.let { model.qiraatStore.page(it.number) }
            val marks = page?.let { model.marks(it.number) }
            val items = if (page != null && data != null && marks != null) {
                QiraatPageSummary.build(page.number, page.lines.flatMap { it.words }, data, marks, model.qiraatFilter)
            } else emptyList()
            PageSummaryDialog(
                items = items,
                onSelect = { item ->
                    selected = WordSelection(item.word, item.selection)
                    showSummary = false
                },
                onDismiss = { showSummary = false }
            )
        }
        memorizationPage?.let { page ->
            ReaderPageMemorizationSheet(
                page = page,
                store = model.memorizationStore,
                surahNames = model.surahNames,
                language = model.language,
                onDismiss = { memorizationPage = null },
            )
        }

        if (showBookmarksDialog) {
            BookmarksDialog(
                tracker = model.readingTracker,
                surahNames = model.surahNames,
                loadPage = model::page,
                onSelectBookmark = ::jumpToBookmark,
                onDismiss = { showBookmarksDialog = false },
            )
        }
        if (showIndexDialog) {
            val indexBookmarks by produceState(
                initialValue = emptyList<QuranBookmark>(),
                model.readingTracker,
                model.readingTracker.bookmarksVersion,
            ) {
                value = withContext(Dispatchers.IO) {
                    model.readingTracker.allBookmarks()
                }
            }
            IndexDialog(
                surahs = model.surahs,
                juzStartPages = model.juzStartPages,
                bookmarks = indexBookmarks,
                readingTracker = model.readingTracker,
                currentPage = model.currentPageNumber,
                onSelectPage = { page ->
                    tab = AppTab.READER
                    scope.launch { pagerState.animateScrollToPage(page - 1) }
                },
                onDismiss = { showIndexDialog = false },
            )
        }
        if (model.readingTracker.showingKhatmaCelebration) {
            val record = model.readingTracker.completedKhatmaRecord ?: model.readingTracker.activeKhatma
            KhatmaCelebrationDialog(
                record = record,
                onStartNewKhatma = {
                    model.readingTracker.showingKhatmaCelebration = false
                },
                onViewStatistics = {
                    model.readingTracker.showingKhatmaCelebration = false
                    tab = AppTab.SETTINGS
                },
            )
        }
    }
}
