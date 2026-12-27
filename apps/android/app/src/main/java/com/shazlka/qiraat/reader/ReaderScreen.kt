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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.viewmodel.compose.viewModel
import com.shazlka.qiraat.core.AyahKey
import com.shazlka.qiraat.core.MUSHAF_PAGE_COUNT
import com.shazlka.qiraat.core.MushafPage
import com.shazlka.qiraat.core.PageLayoutConstants
import com.shazlka.qiraat.core.QcfFontStore
import com.shazlka.qiraat.core.QiraatFilter
import com.shazlka.qiraat.core.QiraatPageSummary
import com.shazlka.qiraat.core.Rect
import com.shazlka.qiraat.core.Spread
import com.shazlka.qiraat.core.filterName
import com.shazlka.qiraat.memorization.MemorizationDashboardScreen
import com.shazlka.qiraat.reading.KhatmaCelebrationDialog
import com.shazlka.qiraat.reading.QuranBookmark
import com.shazlka.qiraat.reading.ReadingStatisticsScreen
import com.shazlka.qiraat.settings.SettingsScreen
import com.shazlka.qiraat.ui.PopoverSpec
import com.shazlka.qiraat.ui.QiraatTheme
import com.shazlka.qiraat.ui.ReaderAccessibility
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val QIRAAT_SEARCH_HUB_TAB = 1
internal const val READER_LOAD_FAILURE_TITLE = "تعذّر فتح بيانات المصحف"
internal const val READER_LOAD_RETRY_TITLE = "إعادة المحاولة"
internal fun showsUsulMenu(hidesUsul: Boolean) = !hidesUsul
internal fun pageSheetForHeader(page: Int) = page
internal fun khatmaStatisticsDestination() = AppTab.READING_STATS

@Composable
fun ReaderScreen(model: ReaderViewModel = viewModel()) {
    when (val state = model.state) {
        ReaderState.Loading -> LoadingReader()
        is ReaderState.Failed -> LoadFailureScreen(state.message, model::retry)
        is ReaderState.Ready -> QiraatTheme(appearance = model.appearance) {
            ReadyReader(model, state.initialPage)
        }
    }
}

@Composable
private fun LoadFailureScreen(message: String, retry: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(READER_LOAD_FAILURE_TITLE, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(message, color = MaterialTheme.colorScheme.error)
        Spacer(Modifier.height(20.dp))
        Button(onClick = retry, modifier = Modifier.testTag("reader-load-retry")) { Text(READER_LOAD_RETRY_TITLE) }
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
    // The word under a held finger and its frame in window pixels.
    var peek by remember { mutableStateOf<Pair<WordSelection, android.graphics.RectF>?>(null) }
    // Long-press targets, saved as "page:surah:ayah" so they survive rotation and process death.
    var ayahTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var rangeStart by rememberSaveable { mutableStateOf<String?>(null) }
    var rangeEnd by rememberSaveable { mutableStateOf<String?>(null) }
    var pageSheet by rememberSaveable { mutableStateOf<Int?>(null) }
    var toast by remember { mutableStateOf<MemorizationToastState?>(null) }
    val context = LocalContext.current
    var recitationPage by rememberSaveable { mutableStateOf<Int?>(null) }
    var showPicker by remember { mutableStateOf(false) }
    var showPreferences by remember { mutableStateOf(false) }
    var showLegend by remember { mutableStateOf(false) }
    var showSummary by remember { mutableStateOf(false) }
    var showCompare by remember { mutableStateOf<WordSelection?>(null) }
    var showQiraatHub by remember { mutableStateOf(false) }
    var qiraatHubTab by remember { mutableIntStateOf(0) }
    var showIndexDialog by remember { mutableStateOf(false) }
    var showBookmarksDialog by remember { mutableStateOf(false) }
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

    fun turnTo(page: Int) {
        scope.launch { pagerState.turnToPage(page - 1, PageTurn.reduceMotion(context)) }
    }

    // The word lights up at once; the words linked to it follow unless the highlight has moved on by then.
    fun highlight(word: com.shazlka.qiraat.core.MushafWord) {
        val alone = setOf(word.id)
        highlightedWordIDs = alone
        scope.launch {
            val ids = model.highlightWordIDs(word)
            if (highlightedWordIDs == alone) highlightedWordIDs = ids
        }
    }

    LaunchedEffect(pagerState.currentPage, tab) { peek = null }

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

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        if (tab == AppTab.READER) {
            if (showQiraatHub) {
                BackHandler { showQiraatHub = false }
                QiraatHub(
                    model = model,
                    initialTab = qiraatHubTab,
                    onClose = { showQiraatHub = false },
                    onNavigate = { page ->
                        showQiraatHub = false
                        turnTo(page)
                    },
                )
            } else {
                BackHandler(enabled = openFooterMenu != null) { openFooterMenu = null }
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
                        var headerPage by remember { mutableStateOf<MushafPage?>(null) }
                        LaunchedEffect(pagerState.currentPage) {
                            headerPage = model.page(pagerState.currentPage + 1)
                        }
                        val bannerProgress = if (model.memorizationStore.showsBannerMark) {
                            model.memorizationStore.pageProgress(pagerState.currentPage + 1)
                        } else null
                        val headerFilterColor = when (val filter = model.qiraatFilter) {
                            QiraatFilter.All -> MaterialTheme.colorScheme.primary
                            is QiraatFilter.Reader -> model.qiraatStore.catalog.reader(filter.id)?.color?.let(::hexColor)
                            is QiraatFilter.Reading -> model.qiraatStore.catalog.narrator(filter.id)?.color?.let(::hexColor)
                        } ?: MaterialTheme.colorScheme.primary

                        // Top Header: always shown (only the footer hides and shows)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                        ) {
                            ReaderHeader(
                                page = headerPage,
                                pageNumber = pagerState.currentPage + 1,
                                khatmaPercent = model.readingTracker.khatmaPercent,
                                qiraatEnabled = model.qiraatEnabled,
                                qiraatFilter = model.qiraatFilter,
                                filterName = model.qiraatStore.catalog.filterName(model.qiraatFilter),
                                filterColor = headerFilterColor,
                                isBookmarked = model.readingTracker.isPageBookmarked(pagerState.currentPage + 1),
                                memorizationProgress = bannerProgress,
                                language = model.language,
                                onToggleBookmark = {
                                    model.togglePageBookmark(pagerState.currentPage + 1)
                                },
                                onOpenIndex = { showIndexDialog = true },
                                onOpenStatistics = { tab = AppTab.READING_STATS },
                                onOpenQiraatPicker = { showPicker = true },
                                onOpenMemorization = { pageSheet = pageSheetForHeader(pagerState.currentPage + 1) },
                                onTapHeader = { chromeVisible = !chromeVisible },
                            )
                        }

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

                                    val pageBookmarked = model.readingTracker.isPageBookmarked(loaded.number)
                                    val pageBookmarkedAyahs = model.readingTracker.bookmarkedAyahs
                                    val firstAyahOnPage = loaded.metadata.firstAyah
                                    val pageLanguage = model.language
                                    val turnByDirection: (Boolean) -> Boolean = { forward ->
                                        val target = if (forward) loaded.number + 1 else loaded.number - 1
                                        if (target in 1..MUSHAF_PAGE_COUNT) {
                                            turnTo(target)
                                            true
                                        } else false
                                    }
                                    val openAyahOptions: (AyahKey) -> Unit = { ayah ->
                                        when (val press = AyahLongPress.route(rangeStart?.let(AyahKey::parse), ayah)) {
                                            is AyahLongPress.Options -> ayahTarget = "${loaded.number}:${press.ayah}"
                                            is AyahLongPress.Range -> {
                                                rangeStart = press.from.toString()
                                                rangeEnd = press.to.toString()
                                            }
                                        }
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
                                            view.isPageBookmarked = pageBookmarked
                                            view.bookmarkedAyahs = pageBookmarkedAyahs
                                            view.language = pageLanguage
                                            view.highlightedWordIDs = highlightedWordIDs
                                            fun selectionOf(word: com.shazlka.qiraat.core.MushafWord) =
                                                view.qiraatMarks?.selection(word.ayahKey.surah, word.ayahKey.ayah, word.indexInAyah, model.qiraatFilter)
                                                    ?.let { WordSelection(word, it) }
                                            view.onWordTap = { word ->
                                                if (openFooterMenu != null) {
                                                    openFooterMenu = null
                                                } else {
                                                    selectionOf(word)?.let {
                                                        model.dismissQiraatFirstUseHint()
                                                        selected = it
                                                        highlight(word)
                                                    }
                                                }
                                            }
                                            view.onPeek = { word, frame ->
                                                peek = word?.let(::selectionOf)?.let { it to (frame ?: android.graphics.RectF()) }
                                            }
                                            view.onAyahOptions = openAyahOptions
                                            view.onTurnPage = turnByDirection
                                            view.onOpenIndex = { showIndexDialog = true }
                                            view.onPageTap = {
                                                if (openFooterMenu == null) {
                                                    chromeVisible = !chromeVisible
                                                } else {
                                                    openFooterMenu = null
                                                }
                                            }
                                        },
                                        modifier = Modifier
                                            .size(pageWidthDp, pageHeightDp)
                                            // A fitted page stands on the desk with iOS's soft shadow; a page that
                                            // fills the screen has no desk around it to take one.
                                            .then(if (isSpread) Modifier.pageShadow() else Modifier)
                                            .semantics {
                                                contentDescription = ReaderAccessibility.pageLabel(loaded.number, pageLanguage)
                                                if (pageBookmarked) {
                                                    stateDescription = ReaderAccessibility.bookmarkedValue(pageLanguage)
                                                }
                                                customActions = buildList {
                                                    if (loaded.number < MUSHAF_PAGE_COUNT) {
                                                        add(CustomAccessibilityAction(ReaderAccessibility.nextPageAction(pageLanguage)) { turnByDirection(true) })
                                                    }
                                                    if (loaded.number > 1) {
                                                        add(CustomAccessibilityAction(ReaderAccessibility.previousPageAction(pageLanguage)) { turnByDirection(false) })
                                                    }
                                                    add(CustomAccessibilityAction(ReaderAccessibility.toggleChromeAction(pageLanguage)) {
                                                        chromeVisible = !chromeVisible
                                                        true
                                                    })
                                                    add(CustomAccessibilityAction(ReaderAccessibility.openIndexAction(pageLanguage)) {
                                                        showIndexDialog = true
                                                        true
                                                    })
                                                    add(CustomAccessibilityAction(ReaderAccessibility.ayahOptionsAction(pageLanguage)) {
                                                        openAyahOptions(firstAyahOnPage)
                                                        true
                                                    })
                                                }
                                            },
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
                        val popoverDuration = if (PageTurn.reduceMotion(context)) 0 else PopoverSpec.DURATION_MS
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
                                enter = fadeIn(tween(popoverDuration)) + scaleIn(tween(popoverDuration), initialScale = 0.9f),
                                exit = fadeOut(tween(popoverDuration)) + scaleOut(tween(popoverDuration), targetScale = 0.9f),
                            ) {
                                QiraatGlassMenu(
                                    qiraatEnabled = model.qiraatEnabled,
                                    hidesUsul = model.hidesUsul,
                                    filterLabel = model.qiraatStore.catalog.filterName(model.qiraatFilter),
                                    onToggleEnabled = { model.updateQiraatEnabled(!model.qiraatEnabled) },
                                    onOpenPicker = { openFooterMenu = null; showPicker = true },
                                    onOpenLegend = { openFooterMenu = null; showLegend = true },
                                    onOpenSummary = { openFooterMenu = null; showSummary = true },
                                    onOpenSearch = { openFooterMenu = null; qiraatHubTab = QIRAAT_SEARCH_HUB_TAB; showQiraatHub = true },
                                    onOpenUsul = { openFooterMenu = null; qiraatHubTab = 0; showQiraatHub = true },
                                    onOpenPreferences = { openFooterMenu = null; showPreferences = true },
                                )
                            }
                            AnimatedVisibility(
                                visible = openFooterMenu == FooterMenuSlot.MORE,
                                enter = fadeIn(tween(popoverDuration)) + scaleIn(tween(popoverDuration), initialScale = 0.9f),
                                exit = fadeOut(tween(popoverDuration)) + scaleOut(tween(popoverDuration), targetScale = 0.9f),
                            ) {
                                MoreGlassMenu(
                                    onOpenRecitation = {
                                        openFooterMenu = null
                                        recitationPage = pagerState.currentPage + 1
                                    },
                                    onOpenMutshabehat = { openFooterMenu = null; tab = AppTab.MUTSHABEHAT },
                                    onOpenMemorization = { openFooterMenu = null; tab = AppTab.MEMORIZATION },
                                    onOpenMutoon = { openFooterMenu = null; qiraatHubTab = 2; showQiraatHub = true },
                                )
                            }
                        }
                    }

                    if (showsQiraatFirstUseHint(model.qiraatEnabled, model.qiraatFirstUseHintDismissed)) {
                        QiraatFirstUseHint(
                            onDismiss = model::dismissQiraatFirstUseHint,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 60.dp, start = 12.dp, end = 12.dp),
                        )
                    }

                    peek?.let { (value, frame) ->
                        PeekOverlay(value, frame, model)
                    }

                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(bottom = if (chromeVisible) 84.dp else 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        toast?.let { MemorizationUndoToast(it, model, { if (toast?.batchID == it.batchID) toast = null }) }
                        rangeStart?.takeIf { rangeEnd == null }?.let(AyahKey::parse)?.let { start ->
                            RangePill(start, model, { rangeStart = null })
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
                // Statistics, mutshabehat and settings (with their sub-screens) have their own title bars.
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

                // A Surface, not a bare Box: it supplies the theme's text colour (otherwise black in dark mode).
                Surface(Modifier.weight(1f).fillMaxWidth(), color = MaterialTheme.colorScheme.background) {
                    when (tab) {
                        AppTab.MUTSHABEHAT -> MutshabehatLibraryScreen(model, onClose = { tab = AppTab.READER }) { page, ids ->
                            highlightedWordIDs = ids
                            tab = AppTab.READER
                            turnTo(page)
                        }
                        AppTab.MEMORIZATION -> {
                            MemorizationDashboardScreen(
                                store = model.memorizationStore,
                                surahs = model.surahs,
                                onOpenInMushaf = { page ->
                                    tab = AppTab.READER
                                    turnTo(page)
                                },
                                onOpenBackup = {
                                    tab = AppTab.SETTINGS
                                },
                            )
                        }
                        AppTab.SEARCH -> QuranSearchScreen(model) { result ->
                            highlightedWordIDs = result.matchedWordIDs.toSet()
                            tab = AppTab.READER
                            turnTo(result.page)
                        }
                        AppTab.SETTINGS -> SettingsScreen(model, onBack = { tab = AppTab.READER }) { page ->
                            tab = AppTab.READER
                            turnTo(page)
                        }
                        AppTab.READING_STATS -> {
                            ReadingStatisticsScreen(
                                tracker = model.readingTracker,
                                surahs = model.surahs,
                                surahAyahCounts = model.surahAyahCounts,
                                currentPage = model.currentPageNumber,
                                onNavigateToPage = { page ->
                                    tab = AppTab.READER
                                    turnTo(page)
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
            QiraatWordSheet(
                value = value,
                model = model,
                onDismiss = { selected = null; highlightedWordIDs = emptySet() },
                onCompare = { showCompare = it; selected = null; highlightedWordIDs = emptySet() },
                onWordChanged = { next ->
                    highlight(next.word)
                    if (next.word.page != pagerState.currentPage + 1) turnTo(next.word.page)
                },
            )
        }
        ayahTarget?.let { saved ->
            val page = saved.substringBefore(':').toIntOrNull()
            val ayah = AyahKey.parse(saved.substringAfter(':'))
            if (page != null && ayah != null) {
                AyahSheet(
                    ayah = ayah,
                    page = page,
                    model = model,
                    onStartRange = { rangeStart = ayah.toString(); rangeEnd = null },
                    onOpenPageSheet = { pageSheet = page },
                    onApplied = { toast = it },
                    onDismiss = { ayahTarget = null },
                )
            }
        }
        val from = rangeStart?.let(AyahKey::parse)
        val to = rangeEnd?.let(AyahKey::parse)
        if (from != null && to != null) {
            RangeUpdateSheet(from, to, model, { toast = it }) { rangeStart = null; rangeEnd = null }
        }
        pageSheet?.let { page -> PageUpdateSheet(page, model, { toast = it }) { pageSheet = null } }
        recitationPage?.let { number ->
            RecitationSheet(model, number) { recitationPage = null }
        }
        if (showPicker) QiraatFilterGrid(model) { showPicker = false }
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
                    highlight(item.word)
                    showSummary = false
                },
                onDismiss = { showSummary = false }
            )
        }
        if (showIndexDialog || showBookmarksDialog) {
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
                initialTab = if (showBookmarksDialog) 2 else 0,
                onSelectPage = { page ->
                    tab = AppTab.READER
                    turnTo(page)
                },
                onDismiss = {
                    showIndexDialog = false
                    showBookmarksDialog = false
                }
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
                    tab = khatmaStatisticsDestination()
                },
            )
        }
    }
}

private fun Modifier.pageShadow(): Modifier {
    val shade = Color.Black.copy(alpha = PageDecorations.PAGE_SHADOW_ALPHA)
    // Never clips: Qiraat marks may reach the paper's edge.
    return shadow(PageDecorations.PAGE_SHADOW_ELEVATION_DP.dp, clip = false, ambientColor = shade, spotColor = shade)
}

/** Places the peek bubble over the page; it takes no touches, the finger is still on the page. */
@Composable
private fun PeekOverlay(value: WordSelection, frameInWindow: android.graphics.RectF, model: ReaderViewModel) {
    var origin by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    Layout(
        content = { QiraatPeekCard(value, model.qiraatStore.catalog, model.qiraatFilter) },
        modifier = Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInWindow() },
    ) { measurables, constraints ->
        val margin = PeekPlacement.MARGIN_DP.dp.toPx()
        val maxWidth = minOf(constraints.maxWidth - 2 * margin, PeekPlacement.MAX_WIDTH_DP.dp.toPx()).toInt()
        val card = measurables.first().measure(
            androidx.compose.ui.unit.Constraints(maxWidth = maxWidth.coerceAtLeast(0), maxHeight = constraints.maxHeight)
        )
        layout(constraints.maxWidth, constraints.maxHeight) {
            val (x, y) = PeekPlacement.position(
                frameInWindow.left - origin.x, frameInWindow.top - origin.y,
                frameInWindow.right - origin.x, frameInWindow.bottom - origin.y,
                card.width.toFloat(), card.height.toFloat(),
                constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat(),
                margin, PeekPlacement.GAP_DP.dp.toPx(),
            )
            card.place(x.toInt(), y.toInt())
        }
    }
}
