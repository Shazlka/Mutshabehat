import MushafCore
#if DEBUG
import ReviewEditor
#endif
import SwiftUI
import UIKit

struct ReaderView: View {
    let library: MushafLibrary
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.scenePhase) private var scenePhase

    /// The references the Qiraat card reads: the bundled file, or (UI tests) a synthetic set or none at all.
    private var qiraatReferencesForReader: QiraatReferenceStore {
#if DEBUG
        let arguments = ProcessInfo.processInfo.arguments
        if arguments.contains("-qiraat-references-fixture") { return library.qiraatReferencesFixture }
        if arguments.contains("-qiraat-references-empty") { return .empty }
#endif
        return library.qiraatReferences
    }
    @StateObject private var tracker: ReadingTracker

    init(library: MushafLibrary) {
        self.library = library
        _tracker = StateObject(wrappedValue: library.readingTracker)
    }
    private let intentRouter = AppIntentRouter.shared
    @State private var page: Int = {
        if let p = LaunchHooks.intValue(after: "-page") { return clampPage(p) }
        return ReadingPosition().page
    }()
    @State private var chromeVisible = LaunchHooks.has("-show-chrome")
    @State private var showingIndex = false
    @State private var showingRecitation = false
    @State private var showingSearch = false
    @State private var showingSettings = false
    @State private var showingBookmarks = LaunchHooks.has("-open-bookmarks")
    @State private var showingStatistics = LaunchHooks.has("-open-statistics")
    @State private var showingMutshabehat = LaunchHooks.has("-open-mutshabehat")
    @State private var showingMemorization = LaunchHooks.has("-open-memorization")
    @State private var showingMutoon = false
    @State private var pageSheetRequest: PageSheetRequest?
    @State private var ayahSheetTarget: AyahSheetTarget?
    @State private var rangeStart: AyahKey?
    @State private var rangeRequest: RangeRequest?
    @State private var memorizationToast: ToastState?
    @State private var isSpread = false
    @State private var highlightedWordIDs: Set<String> = []
    @State private var qiraat = QiraatPreferences()
    @State private var qiraatSelection: QiraatWordSelection?
    /// «شكل نافذة الكلمة» (Settings): the sheet («مفصّل», default) or the popup beside the word («مبسّط»).
    @AppStorage(QiraatWordWindowStyle.storageKey) private var wordWindowStyle = QiraatWordWindowStyle.detailed.rawValue
    /// The word the «مبسّط» popup shows, and the word's frame in window space (nil when reached with the arrows).
    @State private var popupSelection: QiraatWordSelection?
    @State private var popupAnchor: CGRect?
#if DEBUG
    @State private var cardReview = QiraatCardReviewHost()
    /// Settings → المطور: whether the word card shows «المراجعة والتحرير».
    @AppStorage(DeveloperSettings.cardReviewKey) private var showsCardReview = true
#endif
    @State private var qiraatRoute: QiraatHubRoute?
    @State private var pendingQiraatWord: (page: MushafPage, word: MushafWord)?
    @State private var showingQiraatFilter = false
    @State private var showingQiraatLegend = false
    /// The home-indicator inset of the screen, above which the footer bar floats.
    @State private var safeBottom: CGFloat = 34
    @State private var bookmarkActionTarget: (page: MushafPage, ayah: AyahKey)? = nil
    @AppStorage(MushafAppearance.storageKey) private var theme = MushafAppearance.system.rawValue
    @AppStorage(AppLanguage.storageKey) private var language = AppLanguage.defaultCode
    @AppStorage("mushaf:keepScreenAwake") private var keepScreenAwake = true
    @AppStorage("mushaf:autoHidesFooter") private var autoHidesFooter = false
    @AppStorage(LandscapeView.storageKey) private var landscapeView = LandscapeView.reading.rawValue
    @AppStorage(SurahBannerStyle.storageKey) private var bannerStyle = SurahBannerStyle.royal.rawValue
    @AppStorage(PageTurnStyle.storageKey) private var pageTurn = PageTurnStyle.curl.rawValue
    /// iPad landscape with «تعلّم»: one page, and the Qiraat side bar instead of the word sheet.
    @State private var isLearning = false
    /// The word the side bar shows; nil shows the page's differences.
    @State private var sideSelection: QiraatWordSelection?
    /// The page of the word the side bar's card is on now (its arrows can move to another word and page).
    @State private var sideWordPage: Int?
    /// iPad landscape: the header and footer stand as side rails, and the page takes the full height.
    @State private var usesRails = false
    /// iOS 27 vertical bar on iPhone Duo (closed cover or unfolded internal): controls live inside the system right vertical bar.
    @State private var hasSystemRightBar = false
    @State private var systemRightBarWidth: CGFloat = 0
    @State private var systemRightBarClearance: CGFloat = 164
    @State private var verticalBarHidden = false
    /// The header's surah name and juz/hizb for the page and language they were built for; a page turn or a change
    /// of language replaces it, so `body` does not read the page's metadata on every pass.
    @State private var headerCache = KeyedCache<HeaderKey, HeaderInfo>()
    /// The marked words the Qiraat card steps through, built when a card opens or the page turns under it.
    @State private var markedWordsCache = KeyedCache<MarkedWordsKey, [MarkedWordRef]>()

    var body: some View {
        GeometryReader { geometry in
            let isRTL = appLanguage.layoutDirection == .rightToLeft
            let physicalLeftSafe = isRTL ? geometry.safeAreaInsets.trailing : geometry.safeAreaInsets.leading
            let physicalRightSafe = isRTL ? geometry.safeAreaInsets.leading : geometry.safeAreaInsets.trailing
            let fullWidth = geometry.size.width + physicalLeftSafe + physicalRightSafe
            let fullHeight = geometry.size.height + geometry.safeAreaInsets.top + geometry.safeAreaInsets.bottom
            let isPad = UIDevice.current.userInterfaceIdiom == .pad
            let rightBarWidth = ReaderLayout.verticalBarWidth(physicalRightSafe: physicalRightSafe, isPad: isPad)
            let rightBarActive = rightBarWidth > 0
            let foldablePhone = rightBarActive || ReaderLayout.isFoldablePhone(width: Double(fullWidth), height: Double(fullHeight), isPad: isPad)
            let layout = ReaderLayout.resolve(width: Double(fullWidth), height: Double(fullHeight),
                                              landscapeView: LandscapeView(stored: landscapeView))
            let usesLeftRail = layout != .single && (isPad || rightBarActive)
            let usesPadRightRail = layout != .single && isPad
            let leftRailWidth = rightBarActive
                ? ReaderLayout.hingeBalancedLeftWidth(physicalLeftSafe: physicalLeftSafe, physicalRightSafe: physicalRightSafe)
                : ReaderLayout.railWidth(for: fullWidth)
            let hingeGap: CGFloat = (rightBarActive && layout == .spread) ? ReaderLayout.foldableHingeHalfGap : 0
            let barClearance = ReaderLayout.verticalBarStatusClearance(width: Double(fullWidth), height: Double(fullHeight))
            let canRotateToLandscape = ReaderLayout.supportsLandscape(width: Double(fullWidth), height: Double(fullHeight))
            ZStack {
                Color(uiColor: appearance.desk(for: interfaceTraits, tint: qiraatDisplay.pageTint)).ignoresSafeArea()
                // Left to right whatever the app's language: the information rail on the left, the page, the Qiraat
                // side bar (learning view) and the action rail on the right, as on the web.
                HStack(spacing: 0) {
                    if usesLeftRail && leftRailWidth > 0 {
                        readerHeader(axis: .vertical)
                            .environment(\.layoutDirection, appLanguage.layoutDirection)
                            .frame(width: leftRailWidth)
                            .contentShape(Rectangle())
                            .simultaneousGesture(railSwipe)
                    }
                    if layout == .learning {
                        mushafPager(spread: false, fillsHeight: usesLeftRail, noBottomBar: foldablePhone,
                                    stretchesToFill: foldablePhone, hingeInset: 0)
                        Rectangle().fill(Color(uiColor: .separator)).frame(width: 0.5).ignoresSafeArea()
                        learningSideBar
                            .frame(width: ReaderLayout.sideBarWidth(screenWidth: geometry.size.width))
                            .padding(.top, usesLeftRail ? 0 : 52)
                            .environment(\.layoutDirection, appLanguage.layoutDirection)
                    } else {
                        mushafPager(spread: layout == .spread, fillsHeight: usesLeftRail, noBottomBar: foldablePhone,
                                    stretchesToFill: foldablePhone, hingeInset: hingeGap)
                    }
                    if usesPadRightRail {
                        actionRail(visible: chromeVisible, floating: false)
                            .environment(\.layoutDirection, appLanguage.layoutDirection)
                            .frame(width: ReaderLayout.railWidth(for: fullWidth))
                            .contentShape(Rectangle())
                            .simultaneousGesture(railSwipe)
                    }
                }
                .environment(\.layoutDirection, .leftToRight)
            }
            .onChange(of: canRotateToLandscape, initial: true) { _, _ in
                for scene in UIApplication.shared.connectedScenes.compactMap({ $0 as? UIWindowScene }) {
                    for window in scene.windows {
                        window.rootViewController?.setNeedsUpdateOfSupportedInterfaceOrientations()
                    }
                }
            }
            .onChange(of: layout, initial: true) { _, newValue in
                isSpread = newValue == .spread
                isLearning = newValue == .learning
                usesRails = newValue != .single && (isPad || rightBarActive)
            }
            .onChange(of: rightBarActive, initial: true) { _, newValue in
                hasSystemRightBar = newValue
                usesRails = layout != .single && (isPad || newValue)
            }
            .onChange(of: rightBarWidth, initial: true) { _, newValue in
                systemRightBarWidth = newValue
            }
            .onChange(of: barClearance, initial: true) { _, newValue in
                systemRightBarClearance = newValue
            }
        }
        .overlay {
            if hasSystemRightBar && systemRightBarWidth > 0 {
                HStack(spacing: 0) {
                    Spacer(minLength: 0)
                    actionRail(visible: !verticalBarHidden, floating: true)
                        .environment(\.layoutDirection, appLanguage.layoutDirection)
                        .frame(width: systemRightBarWidth)
                        .padding(.top, systemRightBarClearance)
                        .padding(.bottom, max(safeBottom, 12))
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .environment(\.layoutDirection, .leftToRight)
                .ignoresSafeArea(.container, edges: [.horizontal, .top, .bottom])
            }
        }
        .overlay(alignment: .top) {
            if !usesRails { readerHeader(axis: .horizontal) }
        }
        .overlay(alignment: .bottom) {
            if !usesRails && !hasSystemRightBar {
            GeometryReader { _ in
                ReaderBottomBar(
                    chromeVisible: chromeVisible,
                    autoHides: autoHidesFooter,
                    autoHideToken: page,
                    onAutoHide: { withAnimation(.easeInOut(duration: 0.2)) { chromeVisible = false } },
                    appearance: appearance,
                    traits: interfaceTraits,
                    safeBottom: safeBottom,
                    openIndex: { PerfSignpost.event("tap.index"); showingIndex = true },
                    openSearch: { showingSearch = true },
                    openBookmarks: { showingBookmarks = true },
                    openMutshabehat: { PerfSignpost.event("tap.mutshabehat"); showingMutshabehat = true },
                    openMemorization: { PerfSignpost.event("tap.memorization"); showingMemorization = true },
                    openRecitation: { showingRecitation = true },
                    openMutoon: { PerfSignpost.event("tap.mutoon"); showingMutoon = true },
                    openSettings: { PerfSignpost.event("tap.settings"); showingSettings = true },
                    qiraat: qiraat,
                    qiraatCatalog: library.qiraat?.catalog,
                    openQiraatRoute: { route in
                        switch route {
                        case .filter: showingQiraatFilter = true
                        case .legend: PerfSignpost.event("tap.qiraatLegend"); showingQiraatLegend = true
                        default: qiraatRoute = route
                        }
                    }
                )
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottom)
            }
            .ignoresSafeArea(.container, edges: .bottom)
            }
        }
        // The action rail / system right vertical bar hides by itself, as the footer does, when that option is on.
        .task(id: "\(usesRails)-\(hasSystemRightBar)-\(chromeVisible)-\(verticalBarHidden)-\(page)-\(autoHidesFooter)") {
            guard autoHidesFooter else { return }
            if hasSystemRightBar {
                guard !verticalBarHidden else { return }
                try? await Task.sleep(for: .seconds(10))
                if !Task.isCancelled { withAnimation(.easeInOut(duration: 0.2)) { verticalBarHidden = true } }
            } else if usesRails && chromeVisible {
                try? await Task.sleep(for: .seconds(10))
                if !Task.isCancelled { withAnimation(.easeInOut(duration: 0.2)) { chromeVisible = false } }
            }
        }
        .overlay(alignment: .top) {
            if qiraat.enabled, library.qiraat != nil {
                QiraatFirstUseHint()
                    .padding(.horizontal, 12)
                    .padding(.top, 60)
            }
        }
        .onGeometryChange(for: CGFloat.self) { $0.safeAreaInsets.bottom } action: { safeBottom = $0 }
        .onChange(of: intentRouter.pendingPage) { _, _ in takeIntentJump() }
        .onAppear { takeIntentJump() }
        .onChange(of: page) { _, newPage in
            if sideSelection != nil, sideWordPage != newPage {
                sideSelection = nil
                highlightedWordIDs = []
            }
            ReadingPosition().page = newPage
            tracker.pageDidChange(to: newPage, library: library)
            PerfSignpost.event("page.changed")
            refreshHeaderInfo()
            if qiraatSelection != nil || sideSelection != nil { refreshMarkedWords() }
        }
        .onChange(of: language) { _, _ in refreshHeaderInfo() }
        .onChange(of: isSpread) { _, _ in
            refreshHeaderInfo()
            if qiraatSelection != nil || sideSelection != nil { refreshMarkedWords() }
        }
        .task(id: qiraat.enabled) { startQiraatBulkSync() }
        .task(id: scenePhase) {
            guard scenePhase == .active, library.accountDirectory != nil, let account = library.cloudAccount else { return }
            while !Task.isCancelled {
                await account.sync(library: library)
                try? await Task.sleep(for: .seconds(account.liveSyncInterval))
            }
        }
        .onChange(of: qiraat.hidesUsul, initial: true) { _, hidden in library.qiraat?.hidesUsul = hidden }
        .onChange(of: qiraat.hiddenUsulCategories, initial: true) { _, hidden in
            library.qiraat?.hiddenUsulCategories = hidden
        }
        .onAppear {
            refreshHeaderInfo()
            tracker.configureScreenAwake(enabled: keepScreenAwake, scenePhase: scenePhase)
            tracker.pageDidChange(to: page, library: library)
            if library.accountDirectory == nil, ICloudDatabaseSyncService.shared.autoSyncEnabled {
                Task { await ICloudDatabaseSyncService.shared.automaticSync(library: library) }
            }
            PerfSignpost.event("launch.firstPage")
        }
        .onChange(of: scenePhase) { _, newPhase in
            library.backupController?.scenePhaseChanged(newPhase)
            if newPhase == .active { startQiraatBulkSync() }
            tracker.configureScreenAwake(enabled: keepScreenAwake, scenePhase: newPhase)
            if newPhase != .active {
                tracker.flushCurrentPageDwell(library: library)
                library.cloudAccount?.flushPendingSync(library: library)
            } else {
                tracker.resumeCurrentPage(library: library)
                if library.accountDirectory == nil, ICloudDatabaseSyncService.shared.autoSyncEnabled {
                    Task { await ICloudDatabaseSyncService.shared.automaticSync(library: library) }
                }
            }
        }
        .onDisappear {
            tracker.flushCurrentPageDwell(library: library)
            library.cloudAccount?.flushPendingSync(library: library)
        }
        .onChange(of: isLearning) { _, learning in
            // Leaving the learning view (portrait, or «قراءة») takes its card away with the side bar.
            guard !learning, sideSelection != nil else { return }
            sideSelection = nil
            highlightedWordIDs = []
        }
        .onChange(of: keepScreenAwake) { _, enabled in
            tracker.configureScreenAwake(enabled: enabled, scenePhase: scenePhase)
        }
        .preferredColorScheme(appearance.colorScheme)
        .sheet(item: $qiraatSelection) { item in
            qiraatCard(item) {
                qiraatSelection = nil
                highlightedWordIDs = []
            }
        }
        .overlay { wordPopupOverlay }
        .sheet(item: $qiraatRoute, onDismiss: presentPendingQiraatWord) { route in
            qiraatDestination(route)
        }
        // Sheets, not full-screen covers: the page and the reader's glass stay in view behind them.
        .sheet(isPresented: $showingQiraatLegend) {
            if let store = library.qiraat {
                QiraatLegendSheet(catalog: store.catalog, store: store)
                    .presentationDetents([.medium, .large])
                    .presentationDragIndicator(.visible)
            }
        }
        .sheet(isPresented: $showingQiraatFilter) {
            if let catalog = library.qiraat?.catalog {
                // Every reader and narrator is shown at once, without a scroll: the grid needs the full height.
                QiraatFilterGrid(catalog: catalog, selection: $qiraat.filter)
                    .presentationDetents([.large])
                    .presentationDragIndicator(.visible)
            }
        }
        .sheet(isPresented: $showingIndex) {
            IndexSheet(library: library, currentPage: page) { selected in
                page = selected
                highlightedWordIDs = []
                showingIndex = false
            }
        }
        .sheet(isPresented: $showingSettings) {
            SettingsView(
                theme: $theme,
                language: $language,
                keepScreenAwake: $keepScreenAwake,
                autoHidesFooter: $autoHidesFooter,
                qiraat: qiraat,
                library: library,
                onSelectPage: { selectedPage in
                    page = selectedPage
                    highlightedWordIDs = []
                    showingSettings = false
                },
                onSelectBookmark: { bookmark in
                    jumpToBookmark(bookmark)
                    showingSettings = false
                }
            )
        }
        .sheet(isPresented: $showingBookmarks) {
            BookmarksView(library: library) { bookmark in
                jumpToBookmark(bookmark)
                showingBookmarks = false
            }
        }
        .sheet(isPresented: $showingStatistics) {
            NavigationStack {
                ReadingStatisticsView(library: library) { surah, targetPage in
                    page = targetPage
                    highlightedWordIDs = []
                    showingStatistics = false
                }
                .toolbar {
                    ToolbarItem(placement: .confirmationAction) {
                        Button(appLanguage == .english ? "Done" : "تم") { showingStatistics = false }
                    }
                }
            }
        }
        .sheet(isPresented: $tracker.showingKhatmaCelebration) {
            if let record = tracker.completedKhatmaRecord {
                KhatmaCelebrationView(
                    completedKhatma: record,
                    onStartNewKhatma: {
                        tracker.showingKhatmaCelebration = false
                    },
                    onViewStatistics: {
                        tracker.showingKhatmaCelebration = false
                        PerfSignpost.event("tap.statistics")
                        showingStatistics = true
                    }
                )
            }
        }
        .confirmationDialog(
            appLanguage == .english ? "Bookmark Options" : "خيارات الفواصل",
            isPresented: Binding(
                get: { bookmarkActionTarget != nil },
                set: { if !$0 { bookmarkActionTarget = nil } }
            ),
            titleVisibility: .visible
        ) {
            if let target = bookmarkActionTarget {
                let isAyahMarked = tracker.isAyahBookmarked(surah: target.ayah.surah, ayah: target.ayah.ayah)
                let isPageMarked = tracker.isPageBookmarked(page: target.page.number)

                Button(isAyahMarked
                       ? (appLanguage == .english ? "Remove Ayah Bookmark" : "إزالة فاصل الآية")
                       : (appLanguage == .english ? "Bookmark Ayah" : "حفظ فاصل للآية")) {
                    tracker.toggleAyahBookmark(surah: target.ayah.surah, ayah: target.ayah.ayah, page: target.page.number)
                    bookmarkActionTarget = nil
                }

                Button(isPageMarked
                       ? (appLanguage == .english ? "Remove Page Bookmark" : "إزالة فاصل الصفحة")
                       : (appLanguage == .english ? "Bookmark Page" : "حفظ فاصل للصفحة")) {
                    tracker.togglePageBookmark(page: target.page.number, surah: target.ayah.surah, ayah: target.ayah.ayah)
                    bookmarkActionTarget = nil
                }

                Button(appLanguage == .english ? "Cancel" : "إلغاء", role: .cancel) {
                    bookmarkActionTarget = nil
                }
            }
        } message: {
            if let target = bookmarkActionTarget {
                let surahName = library.surahNames[target.ayah.surah] ?? "سورة \(target.ayah.surah)"
                if appLanguage == .english {
                    Text("\(surahName) - Ayah \(target.ayah.ayah) (Page \(target.page.number))")
                } else {
                    Text("\(surahName) - آية \(target.ayah.ayah) (صفحة \(target.page.number))")
                }
            }
        }
        .sheet(isPresented: $showingRecitation) {
            RecitationSheet(library: library, page: page)
        }
        .sheet(isPresented: $showingSearch) {
            AyahSearchView(library: library) { result in
                page = result.page
                highlightedWordIDs = Set(result.matchedWordIDs)
                showingSearch = false
            }
        }
        .fullScreenCover(isPresented: $showingMutshabehat) {
            MutshabehatView(library: library)
        }
        .fullScreenCover(isPresented: $showingMutoon) {
            MutoonView(library: library.mutoon, catalog: library.qiraat?.catalog)
        }
        .fullScreenCover(isPresented: $showingMemorization) {
            if let store = library.memorizationStore {
                MemorizationView(library: library, store: store) { target, ayah in
                    page = target
                    highlightedWordIDs = ayah.map { key in
                        Set((library.page(target)?.lines ?? []).flatMap(\.words).filter { $0.ayahKey == key }.map(\.id))
                    } ?? []
                }
            }
        }
        .sheet(item: $ayahSheetTarget) { target in
            if let store = library.memorizationStore {
                AyahSheet(target: target, library: library, store: store, language: appLanguage,
                          isAyahBookmarked: tracker.isAyahBookmarked(surah: target.ayah.surah, ayah: target.ayah.ayah),
                          isPageBookmarked: tracker.isPageBookmarked(page: target.page.number),
                          toggleAyahBookmark: {
                              tracker.toggleAyahBookmark(surah: target.ayah.surah, ayah: target.ayah.ayah, page: target.page.number)
                          },
                          togglePageBookmark: {
                              tracker.togglePageBookmark(page: target.page.number, surah: target.ayah.surah, ayah: target.ayah.ayah)
                          },
                          startRange: { rangeStart = target.ayah },
                          openPageSheet: {
                              Task { @MainActor in
                                  try? await Task.sleep(for: .milliseconds(450))
                                  pageSheetRequest = PageSheetRequest(page: target.page.number)
                              }
                          },
                          onApplied: { result, plan in memorizationToast = ToastState(result: result, plan: plan) })
            }
        }
        .sheet(item: $rangeRequest) { request in
            if let store = library.memorizationStore {
                UpdateSheet(store: store, library: library, language: appLanguage, initial: request.selection) { result, plan in
                    memorizationToast = ToastState(result: result, plan: plan)
                }
            }
        }
        .overlay(alignment: .bottom) {
            if let start = rangeStart {
                RangePill(start: start, library: library, language: appLanguage) { rangeStart = nil }
                    .padding(.bottom, 24)
            }
        }
        .sheet(item: $pageSheetRequest) { request in
            if let store = library.memorizationStore {
                PageSheet(page: request.page, store: store, library: library, language: appLanguage) { result, plan in
                    memorizationToast = ToastState(result: result, plan: plan)
                }
            }
        }
        .modifier(OptionalMemorizationToast(toast: $memorizationToast, library: library, language: appLanguage))
        .environment(\.locale, appLanguage.locale)
        .environment(\.layoutDirection, appLanguage.layoutDirection)
    }

    /// A long press ends a stored range, otherwise opens the ayah sheet (or the old bookmark dialog without a store).
    private func handleLongPress(_ pressedPage: MushafPage, _ ayah: AyahKey) {
        guard library.memorizationStore != nil else {
            bookmarkActionTarget = (pressedPage, ayah)
            return
        }
        if let start = rangeStart {
            rangeStart = nil
            rangeRequest = RangeRequest(selection: .span(from: start, to: ayah))
        } else {
            ayahSheetTarget = AyahSheetTarget(page: pressedPage, ayah: ayah)
        }
    }

    /// Statuses for the optional ayah marker; nothing is queried while the marker is off.
    private func markerStatuses(_ page: Int) -> [AyahKey: MemorizationStatus] {
        guard let store = library.memorizationStore, store.showsAyahMarker else { return [:] }
        return store.statuses(onPage: page)
    }

    /// Read in `body` so the pager redraws when memorization or the marker setting changes.
    private var memorizationVersion: Int {
        guard let store = library.memorizationStore else { return 0 }
        return store.version * 2 + (store.showsAyahMarker ? 1 : 0)
    }

    /// The banner's memorization marks: the current page, or both pages of a spread (left page first).
    private var memorizationMarks: [(page: Int, progress: MemorizationPageProgress)] {
        guard let store = library.memorizationStore, store.showsBannerMark else { return [] }
        let pages = isSpread ? [Spread.leftPage(of: page), Spread.rightPage(of: page)] : [page]
        return pages.map { ($0, store.pageProgress($0)) }
    }

    private var appearance: MushafAppearance {
        MushafAppearance(rawValue: theme) ?? .system
    }

    /// The Qiraat layer as the page views draw it, with the chosen reader's soft page wash.
    private var qiraatDisplay: QiraatDisplay {
        library.qiraat.map { qiraat.display(catalog: $0.catalog) } ?? .off
    }

    private var appLanguage: AppLanguage {
        AppLanguage(rawValue: language) ?? .deviceDefault
    }

    private var interfaceTraits: UITraitCollection {
        UITraitCollection(userInterfaceStyle: colorScheme == .dark ? .dark : .light)
    }

    private struct HeaderKey: Equatable {
        let page: Int
        let language: AppLanguage
    }

    private struct HeaderInfo {
        let surahTitle: String
        let section: ReaderSection?
    }

    private var headerKey: HeaderKey { HeaderKey(page: page, language: appLanguage) }

    private var headerInfo: HeaderInfo {
        headerCache.value(for: headerKey) ?? makeHeaderInfo(for: headerKey)
    }

    private func refreshHeaderInfo() {
        headerCache.store(makeHeaderInfo(for: headerKey), for: headerKey)
    }

    private func makeHeaderInfo(for key: HeaderKey) -> HeaderInfo {
        let metadata = library.page(key.page)?.metadata
        return HeaderInfo(surahTitle: Self.surahTitle(metadata, language: key.language),
                          section: Self.readerSection(metadata, language: key.language))
    }

    private static func surahTitle(_ metadata: PageMetadata?, language: AppLanguage) -> String {
        guard let names = metadata?.surahNames, !names.isEmpty else { return "" }
        if language == .english {
            return names.map { "Surah \($0.replacingOccurrences(of: "سورة ", with: ""))" }.joined(separator: " · ")
        }
        return names.map { $0.hasPrefix("سورة") ? $0 : "سورة \($0)" }.joined(separator: " · ")
    }

    private static func readerSection(_ metadata: PageMetadata?, language: AppLanguage) -> ReaderSection? {
        guard let meta = metadata else { return nil }
        let quarter = meta.rubInHizb
        if language == .english {
            return ReaderSection(juzText: "Juz \(meta.juz)", hizbText: "Hizb \(meta.hizb)", rubInHizb: quarter,
                                 accessibilityText: "Juz \(meta.juz), Hizb \(meta.hizb), quarter \(quarter) of 4")
        }
        return ReaderSection(juzText: "جزء \(ArabicDigits.string(meta.juz))", hizbText: "حزب \(ArabicDigits.string(meta.hizb))",
                             rubInHizb: quarter,
                             accessibilityText: "جزء \(ArabicDigits.string(meta.juz))، حزب \(ArabicDigits.string(meta.hizb))، الربع \(ArabicDigits.string(quarter)) من ٤")
    }

    /// The pager presents a spread as [left, right] = [right + 1, right].
    /// Pulls every page's latest Qiraat data from the web app in the background (nearest pages first), so
    /// all colours and variants are there without swiping to each page. A no-op while the layer is off.
    private func startQiraatBulkSync() {
        guard qiraat.enabled else { return }
        QiraatBulkSync.shared.start(around: page, store: library.qiraat)
    }

    var qiraatVisiblePages: [Int] {
        isSpread ? [Spread.leftPage(of: page), Spread.rightPage(of: page)] : [page]
    }

    var activeQiraatFilter: QiraatFilter { qiraat.filter }

    private struct MarkedWordsKey: Equatable {
        let pages: [Int]
        let filter: QiraatFilter
    }

    private var markedWordsKey: MarkedWordsKey { MarkedWordsKey(pages: qiraatVisiblePages, filter: qiraat.filter) }

    /// The words the card steps through: the copy built for these pages and this filter when a card opened, otherwise
    /// built now (a different page or filter is a miss, never a stale list).
    private var qiraatMarkedWords: [MarkedWordRef] {
        markedWordsCache.value(for: markedWordsKey) ?? makeQiraatMarkedWords()
    }

    private func refreshMarkedWords() {
        markedWordsCache.store(makeQiraatMarkedWords(), for: markedWordsKey)
    }

    private func makeQiraatMarkedWords() -> [MarkedWordRef] {
        guard let store = library.qiraat else { return [] }
        let pages = qiraatVisiblePages
        let words = pages.compactMap(library.page).flatMap { $0.lines.flatMap(\.words) }
        let data = pages.compactMap(store.page)
        let combined = QiraatPageData(
            pageNumber: pages.first ?? page,
            variants: data.flatMap(\.variants),
            rulings: data.flatMap(\.rulings),
            rules: data.flatMap(\.rules)
        )
        return QiraatWordOrder.markedWords(
            pages: pages,
            words: words,
            marks: QiraatMarks(catalog: store.catalog, page: combined),
            filter: qiraat.filter
        )
    }

    /// Turns to a result and defers the existing word-opening path until the route sheet is gone.
    func openQiraatHubWord(page targetPage: Int, surah: Int, ayah: Int, token: Int) {
        let targetPage = clampPage(targetPage)
        page = targetPage
        highlightedWordIDs = []
        pendingQiraatWord = nil

        if qiraat.enabled,
           let mushafPage = library.page(targetPage),
           let word = mushafPage.lines.flatMap(\.words).first(where: {
               $0.ayahKey.surah == surah && $0.ayahKey.ayah == ayah && $0.indexInAyah == token
           }),
           let marks = library.qiraat?.marks(page: targetPage),
           marks.selection(surah: surah, ayah: ayah, token: token, filter: qiraat.filter) != nil {
            pendingQiraatWord = (mushafPage, word)
        }
        qiraatRoute = nil
    }

    /// Usul places turn the reader to the page without opening a word sheet.
    func openQiraatHubPage(_ targetPage: Int) {
        page = clampPage(targetPage)
        highlightedWordIDs = []
        pendingQiraatWord = nil
        qiraatRoute = nil
    }

    func closeQiraatHubRoute() {
        pendingQiraatWord = nil
        qiraatRoute = nil
    }

    /// Siri, Shortcuts or Spotlight asked for a page or a surah (`AppIntentRouter`).
    private func takeIntentJump() {
        guard let target = intentRouter.takePendingPage() else { return }
        highlightedWordIDs = []
        page = target
    }

    private func jumpToBookmark(_ bookmark: QuranBookmark) {
        page = bookmark.page
        if bookmark.type == .ayah, let p = library.page(bookmark.page) {
            let wordIDs = p.lines.flatMap(\.words)
                .filter { $0.ayahKey.surah == bookmark.surah && $0.ayahKey.ayah == bookmark.ayah }
                .map(\.id)
            highlightedWordIDs = Set(wordIDs)
        } else {
            highlightedWordIDs = []
        }
    }

    /// The «مبسّط» popup, over the reader: a tap outside it closes it and the page underneath is never touched.
    @ViewBuilder
    private var wordPopupOverlay: some View {
        if let item = popupSelection, let catalog = library.qiraat?.catalog {
            GeometryReader { proxy in
                let origin = proxy.frame(in: .global).origin
                ZStack {
                    Color.clear.contentShape(Rectangle()).onTapGesture { closeWordPopup() }
                    QiraatWordPopup(
                        item: item,
                        catalog: catalog,
                        filter: qiraat.filter,
                        store: library.qiraat,
                        orderedRefs: qiraatMarkedWords,
                        wordFont: try? library.fonts.font(page: item.word.page, size: 40),
                        pageWordsProvider: { pageNum in library.page(pageNum)?.lines.flatMap(\.words) ?? [] },
                        anchor: popupAnchor.map { $0.offsetBy(dx: -origin.x, dy: -origin.y) },
                        container: proxy.size,
                        topInset: proxy.safeAreaInsets.top,
                        bottomInset: proxy.safeAreaInsets.bottom,
                        onSelect: { ref in openQiraatSheetWord(ref) },
                        onClose: closeWordPopup
                    )
                    .environment(\.qiraatReferences, qiraatReferencesForReader)
                    .environment(\.qiraatWordText, QiraatWordLookup { [library, page = item.word.page] surah, ayah, token in
                        library.wordText(surah: surah, ayah: ayah, token: token, near: page)
                    })
                }
            }
            .ignoresSafeArea()
            // Positions are window coordinates, left to right whatever the app's language; the popup sets its own direction.
            .environment(\.layoutDirection, .leftToRight)
            .transition(.opacity)
        }
    }

    /// The word's page is still turning in (or not laid out): look for the word's frame a few times, then point at it.
    private func anchorPopupWhenPageIsUp(for item: QiraatWordSelection) {
        Task { @MainActor in
            for _ in 0..<20 {
                try? await Task.sleep(for: .milliseconds(100))
                guard popupSelection?.id == item.id else { return }
                if let frame = QiraatWordFrameRegistry.shared.windowFrame(of: item.word) {
                    popupAnchor = frame
                    return
                }
            }
        }
    }

    private func closeWordPopup() {
        popupSelection = nil
        popupAnchor = nil
        highlightedWordIDs = []
    }

    /// The word's card: in the sheet, or in the learning view's side bar.
    @ViewBuilder
    private func qiraatCard(_ item: QiraatWordSelection, onClose: @escaping () -> Void) -> some View {
        if let catalog = library.qiraat?.catalog {
            QiraatSheet(
                item: item,
                catalog: catalog,
                filter: qiraat.filter,
                store: library.qiraat,
                orderedRefs: qiraatMarkedWords,
                wordFont: try? library.fonts.font(page: item.word.page, size: 40),
                pageWordsProvider: { pageNum in
                    library.page(pageNum)?.lines.flatMap(\.words) ?? []
                },
                fontProvider: { pageNum in
                    try? library.fonts.font(page: pageNum, size: 40)
                },
                onWordChanged: { word in
                    let linked = linkedWordIDs(for: word)
                    highlightedWordIDs = Set([word.id] + linked)
                    sideWordPage = word.page
                    if word.page != page {
                        page = word.page
                    }
                },
                onSelect: openQiraatSheetWord,
                onClose: onClose
            )
            .environment(\.qiraatReferences, qiraatReferencesForReader)
            .environment(\.qiraatWordText, QiraatWordLookup { [library, page = item.word.page] surah, ayah, token in
                library.wordText(surah: surah, ayah: ayah, token: token, near: page)
            })
#if DEBUG
            .environment(\.qiraatCardReviewStore, showsCardReview ? cardReview.store(host: .make(library: library)) : nil)
#endif
            .environment(\.layoutDirection, .rightToLeft)
        }
    }

    /// The reading header: across the top, or the left side rail of iPad landscape.
    private func readerHeader(axis: Axis) -> some View {
        ReaderTopBar(
            surahTitle: headerInfo.surahTitle,
            pageNumbers: qiraatVisiblePages,
            section: headerInfo.section,
            appearance: appearance,
            traits: interfaceTraits,
            qiraat: qiraat,
            qiraatCatalog: library.qiraat?.catalog,
            openQiraatFilter: { showingQiraatFilter = true },
            memorizationMarks: memorizationMarks,
            memorizationLanguage: appLanguage,
            openMemorizationPage: { pageSheetRequest = PageSheetRequest(page: $0) },
            khatmaPercent: tracker.khatmaPercent,
            openStatistics: { PerfSignpost.event("tap.statistics"); showingStatistics = true },
            onTapHeader: {
                withAnimation(.easeInOut(duration: 0.2)) {
                    if hasSystemRightBar { verticalBarHidden.toggle() } else { chromeVisible.toggle() }
                }
            },
            openIndex: { PerfSignpost.event("tap.index"); showingIndex = true },
            axis: axis
        )
    }

    /// A swipe that starts on a side rail turns the page as one on the page does: toward the right is the next page
    /// (or spread), toward the left the previous one. Read in the rails' left-to-right space.
    private var railSwipe: some Gesture {
        DragGesture(minimumDistance: 30)
            .onEnded { value in
                let dx = value.translation.width, dy = value.translation.height
                guard abs(dx) > 60, abs(dx) > abs(dy) * 1.5 else { return }
                let forward = dx > 0
                if isSpread {
                    let right = Spread.rightPage(of: page)
                    page = clampPage(forward ? right + 2 : right - 2)
                } else {
                    page = clampPage(forward ? page + 1 : page - 1)
                }
            }
    }

    /// The footer's actions as the right side rail; it shows and hides with a tap on the page, as the footer does.
    private func actionRail(visible: Bool, floating: Bool = false) -> some View {
        ReaderActionRail(
            appearance: appearance,
            traits: interfaceTraits,
            openIndex: { PerfSignpost.event("tap.index"); showingIndex = true },
            openSearch: { showingSearch = true },
            openBookmarks: { showingBookmarks = true },
            openMutshabehat: { PerfSignpost.event("tap.mutshabehat"); showingMutshabehat = true },
            openMemorization: { PerfSignpost.event("tap.memorization"); showingMemorization = true },
            openRecitation: { showingRecitation = true },
            openMutoon: { PerfSignpost.event("tap.mutoon"); showingMutoon = true },
            openSettings: { PerfSignpost.event("tap.settings"); showingSettings = true },
            qiraat: qiraat,
            qiraatCatalog: library.qiraat?.catalog,
            openQiraatRoute: { route in
                switch route {
                case .filter: showingQiraatFilter = true
                case .legend: PerfSignpost.event("tap.qiraatLegend"); showingQiraatLegend = true
                default: qiraatRoute = route
                }
            },
            floating: floating
        )
        .opacity(visible ? 1 : 0)
        .allowsHitTesting(visible)
        .accessibilityHidden(!visible)
        .animation(.easeInOut(duration: 0.2), value: visible)
    }

    private func mushafPager(spread: Bool, fillsHeight: Bool = false, noBottomBar: Bool = false,
                             stretchesToFill: Bool = false, hingeInset: CGFloat = 0) -> some View {
        MushafPager(library: library, page: $page, spread: spread,
                    turnStyle: PageTurnStyle(stored: pageTurn),
                    appearance: appearance,
                    bannerStyle: SurahBannerStyle(stored: bannerStyle),
                    qiraat: qiraatDisplay,
                    highlightedWordIDs: highlightedWordIDs,
                    bookmarkedAyahs: { tracker.bookmarkedAyahs(on: $0) },
                    isPageBookmarked: { tracker.isPageBookmarked(page: $0) },
                    memorizationStatuses: { markerStatuses($0) },
                    memorizationVersion: memorizationVersion,
                    bookmarksVersion: tracker.bookmarksVersion,
                    chromeVisible: chromeVisible,
                    fillsHeight: fillsHeight,
                    noBottomBar: noBottomBar,
                    stretchesToFill: stretchesToFill,
                    hingeInset: hingeInset,
                    onTapCentre: {
                        withAnimation(.easeInOut(duration: 0.2)) {
                            if hasSystemRightBar { verticalBarHidden.toggle() } else { chromeVisible.toggle() }
                        }
                    },
                    onTapWord: { tappedPage, word, frame in openQiraat(tappedPage, word, anchor: frame) },
                    onLongPressAyah: { pressedPage, ayahKey in
                        handleLongPress(pressedPage, ayahKey)
                    })
        // Single ↔ spread needs a different spine, and the page's frame depends on the rails: rebuild the pager,
        // keep the page.
        .id("\(spread)-\(fillsHeight)-\(noBottomBar)-\(stretchesToFill)-\(Int(hingeInset))-\(PageTurnStyle(stored: pageTurn).effective(spread: spread, reduceMotion: UIAccessibility.isReduceMotionEnabled).rawValue)")
        // The rails' stack is left to right; the pager keeps the app's own direction, which sets which edge turns
        // the page forward.
        .environment(\.layoutDirection, appLanguage.layoutDirection)
    }

    /// The learning view's side bar: the tapped word's card, or the page's differences until a word is tapped;
    /// a way to turn the Qiraat layer on while it is off.
    @ViewBuilder
    private var learningSideBar: some View {
        Group {
            if let store = library.qiraat, qiraat.enabled {
                if let sideSelection {
                    qiraatCard(sideSelection) {
                        self.sideSelection = nil
                        highlightedWordIDs = []
                    }
                    .id(sideSelection.id)
                } else {
                    NavigationStack {
                        QiraatPageSummaryView(
                            pages: [page],
                            library: library,
                            store: store,
                            filter: qiraat.filter,
                            onSelect: { item in
                                if let summaryPage = library.page(item.page) { openQiraat(summaryPage, item.word) }
                            },
                            showsClose: false
                        )
                        .toolbar(.hidden, for: .navigationBar)
                        .safeAreaInset(edge: .top, spacing: 0) {
                            VStack(alignment: .leading, spacing: 4) {
                                Text("خلافات الصفحة")
                                    .font(.title3.bold())
                                    .foregroundStyle(Color(uiColor: .mushafInk))
                                    .accessibilityAddTraits(.isHeader)
                                Text("اضغط كلمة ملوّنة في الصفحة لترى قراءاتها")
                                    .font(.subheadline)
                                    .foregroundStyle(.secondary)
                            }
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding(.horizontal, 20)
                            .padding(.top, 12)
                            .padding(.bottom, 8)
                            .background(Color(uiColor: .mushafPaper))
                        }
                    }
                }
            } else if library.qiraat != nil {
                VStack(spacing: 12) {
                    Image(systemName: "character.book.closed")
                        .font(.largeTitle)
                        .foregroundStyle(Color(uiColor: .mushafBrown))
                        .accessibilityHidden(true)
                    Text("طبقة القراءات متوقفة")
                        .font(.headline)
                    Button("تفعيل القراءات") { qiraat.enabled = true }
                        .buttonStyle(.borderedProminent)
                        .tint(Color(uiColor: .mushafBrown))
                        .accessibilityIdentifier("qiraat-side-bar-enable")
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else {
                // No Qiraat store at all (a damaged install or import): an empty side bar looked like a feature that was never there.
                VStack(spacing: 12) {
                    Image(systemName: "exclamationmark.triangle")
                        .font(.largeTitle)
                        .foregroundStyle(Color(uiColor: .mushafBrown))
                        .accessibilityHidden(true)
                    Text("تعذّر تحميل بيانات القراءات")
                        .font(.headline)
                        .accessibilityIdentifier("qiraat-side-bar-unavailable")
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        // Under the reading header, and clear of the footer bar while it shows (neither is there with the rails).
        .padding(.top, usesRails ? 12 : 52)
        .padding(.bottom, !usesRails && chromeVisible ? 76 : 0)
        .background(Color(uiColor: .mushafPaper))
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("qiraat-side-bar")
    }

    private func linkedWordIDs(for word: MushafWord) -> [String] {
        guard let store = library.qiraat else { return [] }
        let pWords = library.page(word.page)?.lines.flatMap(\.words) ?? []
        let ctx = WordContextIndex.shared.resolveSync(
            page: word.page,
            filter: qiraat.filter,
            qiraatStore: store,
            pageWords: pWords
        )
        return ctx.words[word.id]?.linkedWordIDs ?? []
    }

    private func openQiraat(_ tappedPage: MushafPage, _ word: MushafWord, anchor: CGRect? = nil) {
        guard qiraat.enabled, let marks = library.qiraat?.marks(page: tappedPage.number),
              let selection = marks.selection(surah: word.ayahKey.surah, ayah: word.ayahKey.ayah,
                                              token: word.indexInAyah, filter: qiraat.filter) else { return }
        UserDefaults.standard.set(true, forKey: QiraatFirstUseHint.storageKey)
        Haptics.wordPress()
        let linked = linkedWordIDs(for: word)
        highlightedWordIDs = Set([word.id] + linked)
        present(QiraatWordSelection(word: word, selection: selection), anchor: anchor)
    }

    /// The word's card goes to the side bar in the learning view, to the sheet otherwise.
    private func present(_ item: QiraatWordSelection, anchor: CGRect? = nil) {
        refreshMarkedWords()
        if !isLearning, QiraatWordWindowStyle(stored: wordWindowStyle) == .simple {
            // A tap keeps the anchor of the word it hit; the arrows inside the popup bring a word with none.
            popupSelection = item
            popupAnchor = anchor ?? QiraatWordFrameRegistry.shared.windowFrame(of: item.word)
            if popupAnchor == nil { anchorPopupWhenPageIsUp(for: item) }
        } else if isLearning {
            sideWordPage = item.word.page
            sideSelection = item
        } else {
            PerfSignpost.event("tap.qiraatSheet")
            qiraatSelection = item
        }
    }

    private func openQiraatSheetWord(_ reference: MarkedWordRef) {
        let word = reference.word
        guard let marks = library.qiraat?.marks(page: word.page),
              let selection = marks.selection(
                  surah: word.ayahKey.surah,
                  ayah: word.ayahKey.ayah,
                  token: word.indexInAyah,
                  filter: qiraat.filter
              ) else { return }
        let linked = linkedWordIDs(for: word)
        highlightedWordIDs = Set([word.id] + linked)
        if isLearning { sideWordPage = word.page }
        if word.page != page {
            page = word.page
        }
        present(QiraatWordSelection(word: word, selection: selection))
    }

    private func presentPendingQiraatWord() {
        guard let pendingQiraatWord else { return }
        self.pendingQiraatWord = nil
        openQiraat(pendingQiraatWord.page, pendingQiraatWord.word)
    }

}
