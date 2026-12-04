# Qiraat iOS: module index (current code)

Source: `~/Projects/qiraat-ios/apps/ios` working tree, branch `ios/firebase-delta-sync`, generated 2026-12-04. Read-only inventory; nothing in the repo was changed.

## 0. How to read this

- **Scope.** `Sources/` (the app target), `MushafCore/Sources/MushafCore`, `ReviewEditor/Sources/ReviewEditor`. Tests (`Tests/`, `UITests/`, `MushafCore/Tests`) and `scripts/` are not listed. `Modules/` is an unwired draft and is covered in section 7.
- **Line count** is `wc -l` of the working tree (includes uncommitted edits).
- **Uses** is a heuristic: for each file, every top-level type (struct/class/enum/actor/protocol/typealias) declared in *another* folder whose name appears in the file text (comments stripped). `MC` = MushafCore, `RE` = ReviewEditor. Types reached only through nested names, global functions/constants (e.g. `clampPage`, `mushafPageCount`) or extension members are not seen, so the matrix is a lower bound. One type name is declared in two folders (`SurahProgress` in MushafCore and in `Sources/Reading`); neither is counted as a cross-folder edge.
- **`Sources/*` is ONE Xcode target** (`Mutshabehat`). The "folders" are conventions, not compile-time boundaries, so every cycle below is legal today.

## 1. Build topology (project.yml)

| Unit | Kind | Depends on | Notes |
|---|---|---|---|
| `Mutshabehat` (Sources/) | iOS app, Swift 6, iOS 26 | MushafCore, ReviewEditor | Bundles `Generated/mushaf.sqlite`, `Generated/mutshabehat.sqlite`, `Generated/Fonts` (604 QCF woff2 + HAFS otf), `Generated/Qiraat` (catalog + 604 pages), optional `QiraatReferences`, `QiraatMutoon`, DEBUG `ReviewReference`. |
| `MushafCore` | local SwiftPM package, no UIKit | none (Foundation, SQLite3, CoreText/CoreGraphics, CryptoKit, os) | Data/domain layer. Package has one library and one test target (fixtures). |
| `ReviewEditor` | local SwiftPM static lib, every file `#if DEBUG` | MushafCore | Talks to the app only through the `ReviewHost` struct the app fills. |
| `Modules/` | SwiftPM package (draft) | MushafCore | **Untracked in git, not referenced by project.yml.** See section 7. |

## 2. Folder summary

| Folder | Files | Lines | One-line role |
|---|---:|---:|---|
| `Sources/(root)` | 3 | 351 | Composition root: app entry, `MushafLibrary` service locator, `UserStores`. |
| `Sources/Reader` | 20 | 6200 | Main reading screen, pager, page renderer, settings, search UI. |
| `Sources/Reading` | 15 | 5832 | Khatma, bookmarks, reading statistics; SQLite `mushaf_reading.sqlite`. |
| `Sources/Memorization` | 28 | 4590 | Memorization tracker UI, store and SQLite `mushaf_memorization.sqlite`. |
| `Sources/Qiraat` | 31 | 6534 | القراءات layer UI, live/bulk web sync, notes store, matn viewer. |
| `Sources/Mutshabehat` | 11 | 3457 | Similar-verses library, editor and SQLite `mutshabehat.sqlite`. |
| `Sources/Backup` | 7 | 1332 | Snapshot backup/restore to a user-picked folder. |
| `Sources/Cloud` | 7 | 3078 | Account (Firebase / Neon OAuth) and progress sync. |
| `Sources/Sync` | 3 | 1002 | Folder (iCloud Drive / Files) database sync. |
| `Sources/Intents` | 2 | 139 | App Intents / Shortcuts. |
| `Sources/Design` | 10 | 438 | Colours, chips, motion, small view modifiers. |
| `Sources/Shared` | 12 | 842 | Endpoints, language, appearance, menus, debouncers, launch hooks. |
| `MushafCore` | 71 | 10693 | Pure data/domain: SQLite readers, fonts, layout, Qiraat model, memorization engine, backup primitives, review API (DEBUG). |
| `ReviewEditor` | 25 | 3368 | DEBUG-only developer review editor. |
| **Total** | 245 | 47856 | |

## 3. App target: `Sources/`

### Sources/(root)

| File | Lines | Purpose | Main types | Uses (other folders) |
|---|---:|---|---|---|
| `MushafLibrary.swift` | 270 | Composition root / service locator: opens bundled mushaf.sqlite, QCF fonts, Qiraat store, references, matn library; lazily builds memorization store, backup controller, reading tracker; page cache. | MushafLibraryError, MushafLibrary, CloudAccountReadingSync | MC; Backup: BackupController, BackupRuntime; Cloud: CloudAccount; Memorization: MemorizationRuntime, MemorizationStore; Qiraat: QiraatBackupService, QiraatLiveSync; Reading: QuranReadingDatabase, ReadingSyncing, ReadingTracker |
| `MutshabehatApp.swift` | 59 | @main app; owns the CloudAccount, loads MushafLibrary per account (id re-created on account change), shows setup screen or ReaderView. | MutshabehatApp, AccountReader | Cloud: CloudAccount, CloudAccountView; Reader: ReaderView |
| `UserStores.swift` | 22 | Bundle of user-data stores (Mutshabehat DB, reading DB, tracker, notes) for sync/backup; `live` names the global singletons; defines ReadingTracker.shared. | UserStores | Mutshabehat: MutshabehatDatabase; Qiraat: QiraatNotesStore; Reading: QuranReadingDatabase, ReadingTracker; Sync: ICloudDatabaseSyncService |

### Sources/Reader

| File | Lines | Purpose | Main types | Uses (other folders) |
|---|---:|---|---|---|
| `Reader/AcknowledgementsView.swift` | 54 | Legal links + acknowledgements screen. | LegalLinks, AcknowledgementsView | Shared: AppLanguage |
| `Reader/AdvancedSearchGuideView.swift` | 489 | Advanced-search syntax tutorial. | AdvancedSearchGuideItem, AdvancedSearchGuideView | Shared: AppLanguage |
| `Reader/AyahSearchView.swift` | 614 | Quran search sheet (smart/exact/advanced) and result cards. | AyahSearchView, QuranSearchResultCard, SearchCapsuleSurface, SearchBarStrip | MC; (root): MushafLibrary; Design: FilterChip; Shared: AppLanguage |
| `Reader/DeveloperDataTransfer.swift` | 159 | (Developer) export/import of local SQLite and Qiraat archive. | DatabaseTransferItem, DeveloperDataSettingsView | (root): MushafLibrary; Backup: BackupError; Mutshabehat: MutshabehatDatabase; Qiraat: QiraatBackupService; Shared: AppLanguage |
| `Reader/DeveloperSettings.swift` | 5 | Developer-only AppStorage key. | DeveloperSettings | - |
| `Reader/FooterTabBar.swift` | 87 | System tab bar used as reader footer. | FooterTabBar | - |
| `Reader/IndexSheet.swift` | 312 | Surah/juz/page index and bookmarks. | IndexSheet | MC; (root): MushafLibrary; Design: FilterChip; Reading: QuranBookmark, ReadingTracker, SurahProgressFilter |
| `Reader/MushafAccessibilityElement.swift` | 8 | VoiceOver element with custom activate. | MushafAccessibilityElement | - |
| `Reader/MushafPageView.swift` | 1095 | CoreText page renderer with Qiraat layer, taps, long-press, memorization marks. | MushafPageView | MC; (root): MushafLibrary; Design: ArabicDigits; Memorization: MemorizationTheme; Qiraat: QiraatDisplay, QiraatLiveSync; Shared: AppLanguage, ChangeGate, MushafAppearance |
| `Reader/MushafPager.swift` | 249 | UIPageViewController page-curl pager (RTL spreads). | MushafPager | MC; (root): MushafLibrary; Qiraat: QiraatDisplay; Shared: MushafAppearance |
| `Reader/PageController.swift` | 397 | One page inside the pager. | PageController | MC; (root): MushafLibrary; Design: ArabicDigits; Qiraat: QiraatDisplay, QiraatWordPeekView; Shared: Haptics, MushafAppearance |
| `Reader/ReaderActionRail.swift` | 162 | iPad landscape action rail. | ReaderActionRail, RailGlass | MC; Qiraat: QiraatHubContent, QiraatHubRoute, QiraatPreferences; Shared: BarMenuActions, BarMenuList, BarMenuRow, ChromeContrast… |
| `Reader/ReaderBottomBar.swift` | 260 | Footer capsule menus (index, search, bookmarks, Qiraat, more). | ReaderBottomBar, ReaderFooterMetrics | MC; Qiraat: QiraatHubContent, QiraatHubRoute, QiraatPreferences; Shared: BarGlassMenu, BarMenuActions, BarMenuRow, FooterMenuModel… |
| `Reader/ReaderLayout.swift` | 52 | Layout resolution (single/spread/learning), page-turn style. | LandscapeView, PageTurnStyle, ReaderLayout | MC |
| `Reader/ReaderSettingsView.swift` | 445 | Settings form (account, reading, Qiraat, sync, backup, theme, language, developer). | SettingsView, ExternalLinkRow, ThemeSettingsView, LanguageSettingsView, UsulCategoriesSettingsView | MC; RE: ReviewEditorEntry; (root): MushafLibrary; Cloud: CloudAccountView; Qiraat: QiraatPreferences, QiraatReaderPicker, QiraatToggle; Reading: BookmarksView, QuranBookmark, ReadingStatisticsView; Shared: AppLanguage, MushafAppearance; Sync: AppFeatures, ICloudDatabaseSyncService, ICloudSyncSettingsView |
| `Reader/ReaderTopBar.swift` | 503 | Header with page/juz/hizb and progress chips. | ReaderTopBar, ChipSurface, SurahTitle, ReaderSection, RubDisc… | MC; (root): MushafLibrary; Design: ArabicDigits, FilterChip; Memorization: PageStatusMark; Qiraat: QiraatPreferences; Shared: AppLanguage, ChromeContrast, MushafAppearance |
| `Reader/ReaderView+QiraatRoutes.swift` | 49 | Destinations for Qiraat hub routes. | ext ReaderView | Qiraat: QiraatHubRoute, QiraatLegendSheet, QiraatPageSummaryView, QiraatSearchView… |
| `Reader/ReaderView.swift` | 905 | Main screen: owns page state, presents all sheets, wires stores/tracker/sync/intents. | ReaderView | MC; RE: QiraatCardReviewHost; (root): MushafLibrary; Design: ArabicDigits; Intents: AppIntentRouter; Memorization: AyahSheet, AyahSheetTarget, MemorizationView, OptionalMemorizationToast…; Mutshabehat: MutshabehatView; Qiraat: MutoonView, QiraatBulkSync, QiraatDisplay, QiraatFilterGrid…; Reading: BookmarksView, KhatmaCelebrationView, QuranBookmark, ReadingStatisticsView…; Shared: AppLanguage, Haptics, KeyedCache, LaunchHooks…; Sync: ICloudDatabaseSyncService |
| `Reader/SurahBannerSettingsView.swift` | 78 | Surah banner style picker. | SurahBannerSettingsView, SurahBannerPreview | MC; (root): MushafLibrary; Shared: AppLanguage, MushafAppearance |
| `Reader/SurahBannerStyle.swift` | 277 | Banner styles + drawing. | SurahBannerStyle, SurahBannerArt | Design: ArabicDigits; Shared: AppLanguage |

### Sources/Reading

| File | Lines | Purpose | Main types | Uses (other folders) |
|---|---:|---|---|---|
| `Reading/AddReadingSessionView.swift` | 493 | Manual reading session entry. | AddReadingSessionView | MC; (root): MushafLibrary; Design: FilterChip |
| `Reading/BookmarksView.swift` | 229 | Bookmarks list/cards. | BookmarksView, BookmarkCard | (root): MushafLibrary; Design: ArabicDigits |
| `Reading/DailyReadingProgress.swift` | 86 | (untracked) Daily time/coverage aggregation from activity and khatma rows. | DailyReadingProgress | MC |
| `Reading/DailyReadingProgressChartCard.swift` | 488 | Swift Charts card for daily reading. | ReadingChartMetric, ReadingChartRange, DailyReadingChartPoint, ReadingChartSummary, DailyReadingProgressChartCard | Design: ArabicDigits; Shared: AppLanguage |
| `Reading/KhatmaCelebrationView.swift` | 123 | Khatma completion celebration. | KhatmaCelebrationView, DetailItem | - |
| `Reading/QuranReadingDatabase+Activity.swift` | 592 | Daily activity, streak, reading time queries/writes. | ext QuranReadingDatabase | MC |
| `Reading/QuranReadingDatabase+Bookmarks.swift` | 248 | Bookmark queries/writes. | ext QuranReadingDatabase | MC |
| `Reading/QuranReadingDatabase+Khatma.swift` | 345 | Khatma progress and per-surah counts. | ext QuranReadingDatabase | MC |
| `Reading/QuranReadingDatabase+Merge.swift` | 289 | Merge another device snapshot (iCloud folder). | ext QuranReadingDatabase | MC |
| `Reading/QuranReadingDatabase.swift` | 333 | SQLite mushaf_reading.sqlite handle, schema and shared instance. | QuranReadingDatabase | MC |
| `Reading/QuranReadingModels.swift` | 360 | Reading value types (bookmarks, khatma, days, SurahProgress). | BookmarkType, QuranBookmark, KhatmaRecord, ReadingDayRecord, SurahProgress… | MC; Design: ArabicDigits |
| `Reading/ReadingDayDetailView.swift` | 522 | Detail for one reading day. | SelectedReadingDay, ReadingDayDetailView | MC; (root): MushafLibrary; Design: ArabicDigits; Shared: AppLanguage; Sync: ICloudDatabaseSyncService |
| `Reading/ReadingStatisticsCards.swift` | 724 | Statistics cards (heat, streak, khatma summary, swipe rows). | ReadingProgressTier, DailyHeatLevel, KhatmaSummaryCard, SummaryFigure, ContinueReadingBanner… | Design: ArabicDigits |
| `Reading/ReadingStatisticsView.swift` | 318 | Statistics screen. | ReadingStatisticsView | MC; (root): MushafLibrary; Design: ArabicDigits, FilterChip; Sync: ICloudDatabaseSyncService |
| `Reading/ReadingTracker.swift` | 682 | ObservableObject tracking page turns, sessions, bookmarks, khatma; pushes via ReadingSyncing. | ReadingSyncing, NoReadingSync, ReadingTracker | MC; (root): MushafLibrary |

### Sources/Memorization

| File | Lines | Purpose | Main types | Uses (other folders) |
|---|---:|---|---|---|
| `Memorization/AyahSheet.swift` | 160 | Long-press ayah sheet: bookmarks plus memorization status and range actions. | AyahSheetTarget, AyahSheet, RangePill, RangeRequest | MC; (root): MushafLibrary; Shared: AppLanguage |
| `Memorization/AyahStatusListView.swift` | 259 | Filtered list of ayat by status/due/learning state (+ AyahListQuery). | AyahListQuery, AyahStatusListView | MC; (root): MushafLibrary; Shared: AppLanguage |
| `Memorization/DashboardView.swift` | 378 | Memorization home: totals, tiles, current position, suggestions. | DashboardView | MC; (root): MushafLibrary; Shared: AppLanguage |
| `Memorization/DueReview.swift` | 35 | Pure: which ayat/surahs are due for review. | DueReview | MC |
| `Memorization/GoalsSection.swift` | 162 | Goals list + add-goal sheet. | GoalsSection, AddGoalSheet | MC; (root): MushafLibrary; Shared: AppLanguage |
| `Memorization/HistoryView.swift` | 284 | Batch history list with undo. | MemorizationHistorySummary, HistoryView | MC; (root): MushafLibrary; Shared: AppLanguage |
| `Memorization/MemorizationDatabase+History.swift` | 356 | SQLite batch/event history writes and undo (RowWrite). | RowWrite | MC |
| `Memorization/MemorizationDatabase+Transfer.swift` | 170 | Export, replace and merge of the memorization DB. | ext MemorizationDatabase | MC |
| `Memorization/MemorizationDatabase.swift` | 333 | SQLite handle for mushaf_memorization.sqlite: pragmas, migrations, row IO, statement cache. | MemorizationDatabase, StatementCache | MC |
| `Memorization/MemorizationError.swift` | 22 | Error type for memorization writes. | MemorizationError | MC |
| `Memorization/MemorizationMigrations.swift` | 56 | Schema DDL + versioned migrations (ayahs, batches, events, goals, meta). | MemorizationMigration, MemorizationMigrations | - |
| `Memorization/MemorizationMixBar.swift` | 27 | Thin bar of the four statuses on a page. | MemorizationMixBar | MC |
| `Memorization/MemorizationRuntime.swift` | 46 | Creates the single MemorizationStore (per-account file or UI-test DB). | MemorizationRuntime | (root): MushafLibrary |
| `Memorization/MemorizationSeed.swift` | 31 | Deterministic UI-test data through the real store. | MemorizationSeed | MC |
| `Memorization/MemorizationStore.swift` | 295 | @Observable store: in-memory records, apply updates/reviews/undo, milestones, UserDefaults prefs, change callback. | MemorizationStore | MC |
| `Memorization/MemorizationTheme.swift` | 104 | Colours and wording of the memorization module. | MemorizationTheme | MC; Shared: AppLanguage |
| `Memorization/MemorizationView.swift` | 144 | Memorization navigation root (dashboard, lists, history, settings) with MemorizationRoute. | MemorizationRoute, AyahFilter, MemorizationView | MC; (root): MushafLibrary; Backup: BackupSettingsView; Shared: AppLanguage |
| `Memorization/PageGridView.swift` | 109 | 604-cell page progress grid. | PageGridView | MC; Shared: AppLanguage |
| `Memorization/PageSheet.swift` | 157 | Apply a status to a whole page. | PageSheet, PageSheetRequest | MC; (root): MushafLibrary; Shared: AppLanguage |
| `Memorization/PageStatusMark.swift` | 89 | Page memorization badge in reader top bar. | PageStatusMark | MC; Shared: AppLanguage |
| `Memorization/ProgressSection.swift` | 115 | Weekly/monthly gains, streak, strict percent. | ProgressSection | MC; Shared: AppLanguage |
| `Memorization/ReviewView.swift` | 94 | Rate a recitation review (schedules, never changes status). | ReviewView, ReviewRequest | MC; Shared: AppLanguage |
| `Memorization/SuggestionCard.swift` | 58 | «المقترح اليوم» suggestion. | SuggestionCard | MC; (root): MushafLibrary; Shared: AppLanguage |
| `Memorization/SurahDetailView.swift` | 283 | Per-surah ayah list and actions. | SurahDetailView | MC; (root): MushafLibrary; Shared: AppLanguage |
| `Memorization/SurahListView.swift` | 285 | Surah list with sort/filter and mix bars. | SurahSortOrder, SurahFilter, SurahListQuery, SurahMixBar, SurahListView | MC; (root): MushafLibrary; Shared: AppLanguage |
| `Memorization/UndoToast.swift` | 161 | Toast / milestone / undo overlay and modifier. | ToastState, UndoToast, MilestoneText, MemorizationToastModifier, OptionalMemorizationToast | MC; (root): MushafLibrary; Shared: AppLanguage |
| `Memorization/UpdateAlerts.swift` | 26 | Confirm-plan and error alerts for update sheets. | ext View | MC; Shared: AppLanguage |
| `Memorization/UpdateSheet.swift` | 351 | Range update sheet (select ayat, status, preview plan). | UpdateSheet | MC; (root): MushafLibrary; Shared: AppLanguage |

### Sources/Qiraat

| File | Lines | Purpose | Main types | Uses (other folders) |
|---|---:|---|---|---|
| `Qiraat/MutoonView.swift` | 958 | «المتون» browser (Shatibiyyah, Durrah, Tayyibah) with search, chapters, verse sheet, symbols. | MutoonView, MatnChaptersView, MatnChapterView, MatnVerseCard, MatnVerseSheet… | MC; Shared: AppLanguage, Debouncer |
| `Qiraat/QiraatArchiveService.swift` | 75 | Export/install the whole Qiraat data set as one archive (QiraatBackupService). | QiraatBackupService | MC; Backup: BackupError; Shared: ManifestNameGuard |
| `Qiraat/QiraatBulkSync.swift` | 188 | Post-launch pass: fetch versions index then changed pages (4-way concurrency). | QiraatBulkSync | MC |
| `Qiraat/QiraatClassification.swift` | 150 | Pure classification-line logic for word sheet. | QiraatClassification | MC |
| `Qiraat/QiraatClassificationLine.swift` | 83 | Chip view of «الفئة › الفرعي». | QiraatClassificationLine | MC; Shared: FlowLayout |
| `Qiraat/QiraatCompareView.swift` | 286 | Compare two readers at a word. | QiraatCompareView, AuthorityMark | MC; (root): MushafLibrary; Design: ArabicDigits |
| `Qiraat/QiraatControls.swift` | 50 | Settings toggle for the Qiraat layer. | QiraatToggle | MC |
| `Qiraat/QiraatFilterGrid.swift` | 114 | Reader/narrator picker grid. | QiraatFilterGrid, GridTileButtonStyle | MC |
| `Qiraat/QiraatFirstUseHint.swift` | 44 | One-time hint over the page. | QiraatFirstUseHint | - |
| `Qiraat/QiraatGroupPerformance.swift` | 43 | How reader groups perform a ruling. | QiraatGroupPerformance | MC |
| `Qiraat/QiraatHub.swift` | 53 | Qiraat menu routes and content. | QiraatHubRoute, QiraatHubContent | MC; Shared: BarMenuActions, BarMenuRow |
| `Qiraat/QiraatLegendSheet.swift` | 706 | Colour/shape legend sheet. | QiraatLegendMark, QiraatLegendCategory, QiraatLegendEntry, QiraatLegendSampleWord, QiraatLegend… | MC; (root): MushafLibrary; Design: ArabicDigits; Shared: MushafAppearance |
| `Qiraat/QiraatLiveSync.swift` | 308 | Per-page live fetch of web Qiraat data into an on-disk overlay (ETag, polling, validation). | QiraatLiveSync | MC; Shared: AppEndpoints, LiveSyncRoute, PublicLiveSyncSession |
| `Qiraat/QiraatMatrixLayout.swift` | 70 | Split-matrix card layout. | QiraatMatrixRow, QiraatSplitLayout | - |
| `Qiraat/QiraatNoteButton.swift` | 131 | Note button + editor on a word. | QiraatNoteButton, QiraatNoteEditor | MC |
| `Qiraat/QiraatNotesStore.swift` | 303 | SQLite mushaf_qiraat_notes.sqlite personal notes store. | QiraatNote, QiraatNotesStore | MC |
| `Qiraat/QiraatPageSummaryView.swift` | 202 | Summary of marked words on visible pages. | QiraatPageSummaryView | MC; (root): MushafLibrary |
| `Qiraat/QiraatPills.swift` | 219 | Authority pills, badges, attribution grid. | QiraatPills, QiraatAttributionGrid, QiraatAttributionChip, QiraatDescriptorPill, QiraatBadge… | MC; Shared: FlowLayout |
| `Qiraat/QiraatPreferences.swift` | 90 | @Observable UserDefaults-backed layer/filter settings and display model. | QiraatDisplay, QiraatPreferences | MC |
| `Qiraat/QiraatReaderPicker.swift` | 348 | Single/multi reader picker for compare. | SelectionMode, ArabicTextNormalizer, QiraatReaderPicker, ReaderSectionHeader, ReaderSelectionRow | MC |
| `Qiraat/QiraatReferencesRow.swift` | 207 | Scholarly references row (environment-injected store). | QiraatReferencesKey, QiraatReferencesRow | MC; Shared: FlowLayout |
| `Qiraat/QiraatSearchView.swift` | 267 | Search over Qiraat data. | QiraatSearchView, QiraatSearchSession | MC; (root): MushafLibrary |
| `Qiraat/QiraatSheet.swift` | 540 | Word sheet: selection, navigation snapshot, cards, review host embedding. | QiraatWordSelection, QiraatSheet, QiraatNavKey, QiraatNavSnapshot, QiraatNavResolver… | MC; RE: QiraatCardReviewSection |
| `Qiraat/QiraatSheetNavigator.swift` | 158 | Prev/next marked word navigator. | QiraatSheetNavigator, NavigatorSurface | MC; Design: ArabicDigits |
| `Qiraat/QiraatSyncStatusView.swift` | 176 | Per-page sync status and error report link. | QiraatSyncStatus, QiraatSyncStatusView, QiraatErrorReport, QiraatReportErrorLink | MC; Design: ArabicDigits; Shared: AppLanguage |
| `Qiraat/QiraatWordLookup.swift` | 19 | Environment lookup of Quran word text. | QiraatWordLookup, QiraatWordLookupKey | - |
| `Qiraat/QiraatWordPeekView.swift` | 69 | Peek summary while sliding over words. | QiraatWordPeekView | MC; (root): MushafLibrary |
| `Qiraat/ReviewHost+Library.swift` | 23 | (DEBUG) Adapts MushafLibrary into the ReviewEditor ReviewHost. | ext ReviewHost | MC; RE: ReviewHost, ReviewPalette; (root): MushafLibrary; Shared: AppEndpoints |
| `Qiraat/RulingCard.swift` | 250 | أصول ruling card. | RulingCard, CollapsibleText, HeightReader, QiraatDabtSymbol | MC |
| `Qiraat/UsulIndexView.swift` | 285 | Index of 23 أصول categories and places. | UsulIndexView, UsulIndexLoaderView, UsulPlacesView | MC; (root): MushafLibrary; Design: ArabicDigits |
| `Qiraat/VariantCard.swift` | 119 | فرش variant card. | VariantCard | MC |

### Sources/Mutshabehat

| File | Lines | Purpose | Main types | Uses (other folders) |
|---|---:|---|---|---|
| `Mutshabehat/ArabicDiffAlgorithm.swift` | 174 | Word-level Arabic diff between verses. | ArabicDiffAlgorithm | MC |
| `Mutshabehat/ArabicDiffView.swift` | 236 | Renders diff parts with colours and accessibility. | ArabicDiffView, ArabicDiffAccessibility, MutshabehatPartStyle | - |
| `Mutshabehat/AutoColorPickerView.swift` | 165 | Group colour picker with automatic choice. | AutoColorPickerView | - |
| `Mutshabehat/MutshabehatDatabase.swift` | 675 | SQLite mutshabehat.sqlite (groups, verses, parts, automated_groups, group_deletions): copy of bundled seed on first run, merge/import/export. | MutshabehatDatabase, DatabaseTransferError | MC |
| `Mutshabehat/MutshabehatGroupDetailViews.swift` | 218 | Detail sheets for personal and automated groups. | PersonalGroupDetailView, AutomatedGroupDetailView, VerseDetailCard | (root): MushafLibrary; Design: ArabicDigits |
| `Mutshabehat/MutshabehatGroupEditorView.swift` | 697 | Create/edit group editor with verse rows. | MutshabehatGroupEditorView, VerseEditorRow | (root): MushafLibrary |
| `Mutshabehat/MutshabehatMagazine.swift` | 265 | Magazine-style feed layout and theme. | MagazineCardSize, MutshabehatMagazineTheme, MagazineBlock, MagazineFeed, MagazineCard… | - |
| `Mutshabehat/MutshabehatModels.swift` | 99 | Value types for personal/automated groups, verses, parts. | PersonalPart, PersonalVerse, PersonalGroup, AutomatedVerse, AutomatedGroup | - |
| `Mutshabehat/MutshabehatQuranSearchView.swift` | 239 | Quran search embedded in the editor to pick ayat. | MutshabehatQuranSearchView | MC; (root): MushafLibrary; Reader: AdvancedSearchGuideView |
| `Mutshabehat/MutshabehatView.swift` | 463 | Mutshabehat library root (magazine/list, search, legend). | MutshabehatView, MutshabehatColorLegendView | (root): MushafLibrary; Shared: LaunchHooks, SearchDebounce |
| `Mutshabehat/WordLinkerView.swift` | 226 | Link words between verses to define differences. | WordLinkerView | Shared: FlowLayout |

### Sources/Backup

| File | Lines | Purpose | Main types | Uses (other folders) |
|---|---:|---|---|---|
| `Backup/BackupController.swift` | 160 | Wires BackupService/RestoreService to the real stores, schedules automatic backups (30 s debounce), restore callbacks. | BackupController | (root): MushafLibrary, UserStores; Memorization: MemorizationStore; Qiraat: QiraatBackupService |
| `Backup/BackupFolder.swift` | 30 | Resolves `<picked folder>/Backups` via the iCloud/Files folder provider. | BackupFolder | Sync: ICloudDatabaseSyncService |
| `Backup/BackupRuntime.swift` | 24 | Factory for the app BackupController (UI-test override: no folder / temp folder). | BackupRuntime | (root): MushafLibrary; Memorization: MemorizationStore |
| `Backup/BackupService.swift` | 377 | Takes snapshot backup sets (latest/history/shared) of memorization, reading, mutshabehat, notes, Qiraat archive with hash manifest. | BackupReason, BackupResult, BackupError, SnapshotInfo, BackupService… | MC |
| `Backup/BackupSettingsView.swift` | 330 | «النسخ الاحتياطي» screen: folder, back up now, restore, export/import memorization JSON. | BackupSettingsView, RestoreView | MC; Memorization: MemorizationTheme; Shared: AppLanguage; Sync: ICloudDatabaseSyncService |
| `Backup/RestoreService.swift` | 357 | Validates manifest/hashes and restores or merges each store from a backup set, with safety copies. | BackupStore, MemorizationRestoreMode, RestoreError, RestorePreview, RestoreReport… | MC; Shared: ManifestNameGuard |
| `Backup/StoreMaintenanceGate.swift` | 54 | Actor gate serialising whole-store work (backup, restore, sync); safety-copy retention policy. | StoreMaintenanceGate, SafetyCopyRetention | - |

### Sources/Cloud

| File | Lines | Purpose | Main types | Uses (other folders) |
|---|---:|---|---|---|
| `Cloud/CloudAccount.swift` | 930 | Account session + sync orchestrator: Firebase email auth or Neon OAuth/PKCE, Keychain session, per-account directory, dataset sync (baseline/3-way merge), polling and scheduling. | CloudError, CloudConfiguration, CloudAccount, CloudBrowserAnchor | (root): MushafLibrary; Memorization: MemorizationDatabase; Reading: QuranReadingDatabase |
| `Cloud/CloudAccountView.swift` | 274 | Sign-in / create-account / sync status / conflict-resolution screen («الحساب والمزامنة»). | CloudAccountView, CloudSignInField | (root): MushafLibrary; Shared: AppLanguage |
| `Cloud/CloudAuthClient.swift` | 209 | Legacy Neon Auth (Better Auth) in-app sign-in client returning an OAuth code; builds the authorize URL. | CloudAuthError, CloudAuthClient | - |
| `Cloud/CloudProgress.swift` | 330 | ProgressSnapshot/ProgressDataset (khatma, memorization): read/replace/merge of SQLite tables as a wire snapshot; extensions on QuranReadingDatabase and MemorizationDatabase. | ProgressSnapshot, ProgressDataset | Memorization: MemorizationDatabase; Reading: QuranReadingDatabase |
| `Cloud/CloudProgressDelta.swift` | 540 | Compressed per-table delta format between snapshots (canonical hashing, WireCompression). | ProgressTableDelta, ProgressDelta, WireCompression | - |
| `Cloud/FirebaseEmailAuth.swift` | 111 | Firebase Identity Toolkit/SecureToken REST client (sign in/up, refresh, verification, reset). | FirebaseEmailAuth | - |
| `Cloud/FirebaseProgress.swift` | 684 | Firestore REST client for `users/{uid}/progress/*`: manifest, chunk uploads, delta documents, commit batches. | FirebaseProgressManifest, FirebaseManifestEnvelope, FirebaseReadResult, FirebaseWriteResult, FirebaseProgress | - |

### Sources/Sync

| File | Lines | Purpose | Main types | Uses (other folders) |
|---|---:|---|---|---|
| `Sync/ICloudDatabaseSyncService.swift` | 737 | Folder-based sync (security-scoped Files folder / ubiquity container): manifest.json, mutshabehat.sqlite, qiraat archive, per-device reading DBs; DEBUG direct web export. | SyncManifest, SyncDatabaseEntry, SyncSummary, AppFeatures, ICloudDatabaseSyncService | MC; (root): MushafLibrary, UserStores; Qiraat: QiraatBackupService; Reading: QuranReadingDatabase, ReadingSyncing; Shared: AppEndpoints |
| `Sync/ICloudSyncSettingsView.swift` | 221 | Settings screen for folder sync. | ICloudSyncSettingsView | (root): MushafLibrary; Mutshabehat: MutshabehatDatabase; Reading: QuranReadingDatabase; Shared: AppLanguage |
| `Sync/ScopedFolderLease.swift` | 44 | Balanced security-scoped folder access; iCloud placeholder helper. | ScopedFolderLease, ICloudPlaceholder | - |

### Sources/Intents

| File | Lines | Purpose | Main types | Uses (other folders) |
|---|---:|---|---|---|
| `Intents/AppIntentRouter.swift` | 32 | Hands an App Intent destination page to the running reader and saves the reading position. | AppIntentRouter | MC |
| `Intents/QiraatIntents.swift` | 107 | App Intents/App Shortcuts: surah entity, Continue Reading, Open Page, Open Surah. | SurahEntity, SurahCatalog, SurahEntityQuery, ContinueReadingIntent, OpenMushafPageIntent… | (root): MushafLibrary |

### Sources/Design

| File | Lines | Purpose | Main types | Uses (other folders) |
|---|---:|---|---|---|
| `Design/AdaptiveSurface.swift` | 71 | Opaque vs translucent surface policy for Reduce Transparency / Increase Contrast. | AdaptiveSurfacePolicy, AdaptiveSurfaceModifier, AdaptiveBarBackground | - |
| `Design/AppCard.swift` | 27 | Card surface modifier for statistics and memorization chrome. | AppCardModifier | - |
| `Design/AppColors.swift` | 180 | Semantic colour palettes (AppPalette, QiraatPalette). | AppPalette, QiraatPalette | MC; Shared: MushafAppearance |
| `Design/AppLocalized.swift` | 14 | `appLocalized` string helper keyed by the stored app language. | - | Shared: AppLanguage |
| `Design/ArabicDigits.swift` | 10 | Arabic-Indic digit formatting. | ArabicDigits | - |
| `Design/ColorHex.swift` | 31 | Color(hex:) extension. | ext Color | - |
| `Design/FilterChip.swift` | 48 | Capsule filter chip + button style. | FilterChip, FilterChipButtonStyle | - |
| `Design/MinimumHitTarget.swift` | 15 | 44 pt minimum hit-target modifier. | ext View | - |
| `Design/Motion.swift` | 16 | Shared 220 ms ease-out animation. | ext Animation | - |
| `Design/ScaledFont.swift` | 26 | Dynamic-Type-aware system font at a display size. | ScaledSystemFont | - |

### Sources/Shared

| File | Lines | Purpose | Main types | Uses (other folders) |
|---|---:|---|---|---|
| `Shared/AppEndpoints.swift` | 77 | The only list of web URLs the app reads (public Qiraat/mutoon API, DEBUG review/export routes); LiveSyncRoute; cookie-less URLSession. | AppEndpoints, LiveSyncRoute, PublicLiveSyncSession | - |
| `Shared/AppLanguage.swift` | 42 | Language enum + storage key. | AppLanguage | - |
| `Shared/BarPopoverMenu.swift` | 240 | Footer popover menu components. | BarMenuActions, BarMenuMetrics, BarMenuRow, BarMenuList, BarGlassMenu… | - |
| `Shared/ChromeContrast.swift` | 13 | When chrome should be opaque. | ChromeContrast | - |
| `Shared/FlowLayout.swift` | 44 | Wrapping Layout. | FlowLayout | - |
| `Shared/FooterMenuTouch.swift` | 166 | Touch tracking model for footer menus. | FooterMenuModel, FooterTouchTracker | - |
| `Shared/Haptics.swift` | 39 | Haptic generators. | Haptics | - |
| `Shared/LaunchHooks.swift` | 18 | DEBUG launch-argument hooks for UI tests. | LaunchHooks | - |
| `Shared/ManifestNameGuard.swift` | 9 | Rejects path-climbing names from backup manifests. | ManifestNameGuard | - |
| `Shared/MushafAppearance.swift` | 112 | Theme enum + storage key + page colours. | MushafAppearance | MC |
| `Shared/MushafColors.swift` | 24 | Mushaf paper/ink/gold UIColors. | ext UIColor | - |
| `Shared/SearchDebounce.swift` | 58 | Debouncer, ChangeGate, KeyedCache helpers. | SearchDebounce, Debouncer, ChangeGate, KeyedCache | - |

## 4. MushafCore (package, no internal dependencies)

Subfolders: `Backup/` (6), `Memorization/` (18), `Review/` (21, the web review API client and rules, partly `#if DEBUG`), `Storage/` (2); the rest at the package root. Every file imports only system frameworks.

### MushafCore

| File | Lines | Purpose | Main types | Uses (other folders) |
|---|---:|---|---|---|
| `AdvancedQuranMorphology.swift` | 273 | Roots/part-of-speech lexicon for advanced search. | QuranPartOfSpeech, AdvancedQuranMorphology | - |
| `AdvancedQuranQueryParser.swift` | 491 | Advanced query language parser to AST. | AdvancedQueryNode, AdvancedQuranQueryParser | - |
| `AdvancedQuranSearchData.swift` | 172 | Surah metadata, sajdah verses, search data. | SurahRevelationType, SurahMetadataInfo, SajdahVerseInfo, AdvancedQuranSearchData | - |
| `AdvancedQuranSearchEngine.swift` | 344 | Advanced search execution over mushaf.sqlite (SQLite3). | AdvancedQuranSearchEngine | - |
| `Backup/BackupCoding.swift` | 43 | Deterministic JSON coding for backup files. | BackupCoding | - |
| `Backup/BackupHash.swift` | 19 | Streaming SHA-256. | BackupHash | - |
| `Backup/BackupManifest.swift` | 35 | Backup set manifest types. | BackupFileEntry, BackupManifest | - |
| `Backup/BackupRegressionGuard.swift` | 19 | Blocks backups that would shrink data drastically. | BackupRegressionGuard | - |
| `Backup/RetentionPlanner.swift` | 18 | Which backup sets to delete. | RetentionPlanner | - |
| `Backup/SQLiteSnapshot.swift` | 107 | Consistent SQLite snapshot copy. | SQLiteSnapshotError, SQLiteSnapshot | - |
| `MatnLibrary.swift` | 203 | Matn books model (verses, chapters, search) loaded from JSON. | MatnVerse, MatnChapter, MatnWork, MatnSearchHit, MatnLibrary | - |
| `MatnOverlay.swift` | 122 | Live copy of matn files beside bundle. | MatnOverlay | - |
| `MatnSharh.swift` | 114 | Commentary (sharh) store. | MatnSharhEntry, MatnWorkSharh, MatnSharhStore | - |
| `MatnSymbols.swift` | 388 | Symbol annotations of matn text. | MatnSymbolKind, MatnSymbolDefinition, MatnSymbols, MatnSymbolStatus, MatnSymbolMethod… | - |
| `Memorization/AyahRuns.swift` | 53 | Contiguous-run helper on statistics. | AyahRun | - |
| `Memorization/DatePrecision.swift` | 15 | Millisecond date rounding. | ext Date | - |
| `Memorization/MemorizationExport.swift` | 135 | Export format + goal definitions. | GoalKind, GoalDefinition, MemorizationExportError, MemorizationExport, MemorizationMerge | - |
| `Memorization/MemorizationGoals.swift` | 81 | Goal progress engine. | GoalProgress, GoalEngine | - |
| `Memorization/MemorizationHistory.swift` | 172 | History analytics (gains per period). | PeriodGains, ProgressRange, ProgressPoint, HistoryAnalytics | - |
| `Memorization/MemorizationMilestones.swift` | 42 | Milestone detection. | Milestone | - |
| `Memorization/MemorizationModels.swift` | 129 | Status/strength/record models. | MemorizationStatus, ReviewStrength, ReviewResult, AyahMemorizationRecord, BatchKind… | - |
| `Memorization/MemorizationPlanner+Review.swift` | 19 | Plan review results. | ext MemorizationPlanner | - |
| `Memorization/MemorizationPlanner.swift` | 124 | Plan batch changes from selections. | AyahChange, BatchPlan, MemorizationPlanner | - |
| `Memorization/MemorizationPolicy.swift` | 28 | All memorization numbers. | MemorizationPolicy | - |
| `Memorization/MemorizationReview.swift` | 60 | Review engine (strength, due dates). | ReviewEngine | - |
| `Memorization/MemorizationSelection.swift` | 121 | Selection targets and parser. | MemorizationSelection, SelectionTarget, SelectionParser | - |
| `Memorization/MemorizationStatistics.swift` | 195 | Counts per surah/juz/snapshot. | SurahState, SurahProgress, JuzProgress, MemorizationSnapshot, MemorizationStatisticsService… | - |
| `Memorization/MemorizationStreak.swift` | 45 | Streak calculator. | StreakSummary, StreakCalculator | - |
| `Memorization/MemorizationSuggestion.swift` | 44 | Suggestion engine. | Suggestion, SuggestionEngine | - |
| `Memorization/QuranIndex.swift` | 96 | Ayah→page/juz index built from MushafDatabase. | AyahLayoutRow, QuranIndex | - |
| `Models.swift` | 120 | AyahKey, MushafWord, core value types. | AyahKey, CharType, MushafWord, MushafWordCoordinate, LineDecoration… | - |
| `MushafDatabase.swift` | 338 | Read-only access to bundled mushaf.sqlite (pages, words, surahs, decorations, search tables). | MushafDatabaseError, MushafDatabase | - |
| `Navigation.swift` | 30 | Spreads and ReadingPosition (UserDefaults key mushaf1441:last-page:v1). | Spread, ReadingPosition | - |
| `PageLayout.swift` | 180 | Pure page geometry port of the web viewer. | PageLayoutConstants, WordBox, LaidOutLineContent, LaidOutLine, PageLayout | - |
| `QCFFontStore.swift` | 103 | Per-page QCF font loading and CoreText line drawing/measure. | QCFFontStore | - |
| `QiraatCompare.swift` | 393 | Compare-mode data model. | QiraatComparedReading, QiraatComparisonLocus, QiraatComparedUsulGroup, QiraatCompare | - |
| `QiraatMarks.swift` | 284 | Marker rules port from web. | QiraatFilter, VariantMarker, RulingMarker, ImalahTaqlilMarker, WordMarks… | - |
| `QiraatModels.swift` | 277 | Qiraat JSON models (variants, rulings, catalog). | QiraatVariant, QiraatRulingAttribution, QiraatRulingReading, QiraatRuling, QiraatPageRule… | - |
| `QiraatPageSummary.swift` | 160 | Per-page summary of marked words. | QiraatPageSummaryItem, QiraatPageSummary | - |
| `QiraatPageTint.swift` | 42 | Page tint from selected reader. | QiraatPageTint | - |
| `QiraatPresentation.swift` | 204 | Pill/text rules of the web card. | AuthorityPill, RulingActionGroup | - |
| `QiraatReadingForm.swift` | 185 | How a word is read under an أصول rule. | QiraatReadingForm | - |
| `QiraatReferences.swift` | 182 | Scholarly references store (bundled folder). | QiraatMatn, QiraatReference, QiraatReferenceConsistency, QiraatReferenceStore | - |
| `QiraatResolvedPageIndex.swift` | 107 | Re-bucket records by first word page. | QiraatResolvedPageIndex, QiraatResolvedPageCache | - |
| `QiraatSearch.swift` | 247 | Qiraat search query/result types. | QiraatSearchQuery, QiraatSearchKind, QiraatSearchResult, QiraatSearchCategory, QiraatSearchPageGroup… | - |
| `QiraatStore.swift` | 220 | Loads catalog.json + page-NNN.json with imported/overlay directories. | QiraatUsulCategory, QiraatStore | - |
| `QiraatWordOrder.swift` | 80 | Order of marked words. | MarkedWordRef, QiraatWordOrder | - |
| `QuranSearch.swift` | 131 | Basic Quran search modes and tokens. | QuranSearchMode, QuranSearchMatchType, QuranSearchQuery, QuranSearchToken, QuranSearchNormalizer | - |
| `Review/Arabic.swift` | 63 | normalizeArabic port. | Arabic | - |
| `Review/CanonicalReaders.swift` | 56 | Ten readers / twenty narrators. | CanonicalNarrator, CanonicalReader, CanonicalReaders | - |
| `Review/FaceBuilders.swift` | 232 | Hamza/imalah face builders. | ImalahType, FacePerformance, Khulf, ImalahBuilder, HamzahParams… | - |
| `Review/HistorySummary.swift` | 60 | Review history summary. | HistorySummary | - |
| `Review/NarratorDisplay.swift` | 54 | Narrator collapsing display rules. | NarratorRef, NarratorDisplayItem, NarratorDisplay, WajhOrder | - |
| `Review/NquranMatching.swift` | 240 | nquran reference matching. | AyahWord, NquranAyahContext, ResolvedReaderLabel, ResolvedNquranGroup, NquranMatching | - |
| `Review/ReferenceApply.swift` | 91 | Apply plans from references. | ReferenceSource, ApplyContext, ApplyPlan, ReferenceApply | - |
| `Review/ReferenceData.swift` | 165 | External reference data models. | NquranReaderGroup, NquranDifference, NquranAyahEntry, ReferenceCondition, ShamilWajh… | - |
| `Review/ReferenceGroup.swift` | 113 | Source-agnostic reference group. | ReferenceSuggestion, ReferenceGroup, ReferenceDecisionStatus, ReferenceDecision, BadgeVisibility… | - |
| `Review/ReviewAPI.swift` | 222 | (DEBUG) Client of /api/mushaf-1441/qiraat-review (GET/PATCH/POST) + transport. | ReviewTransport, URLSessionReviewTransport, DeviceID, ReviewAPI | - |
| `Review/ReviewDraft.swift` | 385 | Draft fields/categories rules. | CategoryRules, VariantType, FacesSummary, ReviewDraftFields, DraftIssue… | - |
| `Review/ReviewError.swift` | 58 | API error codes. | ReviewErrorCode, ReviewError | - |
| `Review/ReviewModels.swift` | 601 | Review API models + JSONValue. | ReviewStatus, ReadingKind, JSONValue, Patch, ReviewWord… | - |
| `Review/ReviewNavigation.swift` | 43 | Next-page-to-review logic. | WordStatus, PageNeed, ReviewNavigation | - |
| `Review/ReviewPageEditing.swift` | 84 | Optimistic page edits. | ReviewPageEditing | - |
| `Review/ReviewQueue.swift` | 126 | Save job queue. | SaveJob, QueueEvent, ReviewQueue | - |
| `Review/ReviewWordKeys.swift` | 22 | Join web word keys to Mushaf words. | ReviewWordKeys | - |
| `Review/ShamilMatching.swift` | 140 | الشامل reference matching. | ShamilMatching | - |
| `Review/SuggestionLogic.swift` | 33 | Suggestion card rules. | SuggestionLogic, SameWordLogic | - |
| `Storage/SQLiteBinding.swift` | 23 | Safe SQLite bind helpers. | SQLiteBind | - |
| `Storage/SQLiteFile.swift` | 245 | SQLite file validation/open helpers. | SQLiteFileError, SQLiteFile | - |
| `UsulIndex.swift` | 242 | Index of أصول categories and places. | UsulPlace, UsulCategory, UsulIndex, UsulIndexCache | - |
| `WordContextIndex.swift` | 405 | Word-level context from Qiraat records. | WordContext, PageWordContext, WordContextIndex | - |

## 5. ReviewEditor (package, DEBUG only)

Imports `MushafCore` plus SwiftUI/UIKit. No file references anything in `Sources/`; the seam is `ReviewHost` (surahs, fonts, page loader, font provider, palette, base URL, device id, live-page refresh closure). The app side of the seam is `Sources/Qiraat/ReviewHost+Library.swift`, `QiraatSheet.swift` (embeds `QiraatCardReviewSection`) and `ReaderSettingsView.swift` (opens `ReviewEditorEntry`).

### ReviewEditor

| File | Lines | Purpose | Main types | Uses (other folders) |
|---|---:|---|---|---|
| `ApplyAllView.swift` | 70 | Apply-to-all confirmation. | ApplyAllView | MC |
| `EditStepView.swift` | 288 | Step 3 edit form. | EditStepView, FarshFieldsSection, CategoryPickerSection, ReaderNarratorPickerSection, NarratorFacesSection | MC |
| `FaceBuilderView.swift` | 219 | Hamza/imalah builder UI. | FaceBuilderView, NarratorToggleList | MC |
| `FacesStepView.swift` | 127 | Step 1 faces list. | FacesStepView, FaceRow | MC |
| `NarratorChipsView.swift` | 64 | Narrator chips + flow layout. | ReviewFlowLayout, NarratorChipsView | MC |
| `QiraatCardReview.swift` | 242 | Review section embedded in the word card; keeps review store alive. | QiraatCardReviewHost, QiraatCardReviewStoreKey, QiraatCardReviewSection | MC |
| `ReferenceProvider.swift` | 51 | Reference items for selected word. | ReferenceItem, ReferenceProvider | MC |
| `ReferenceStepView.swift` | 158 | Step 2 references. | ReferenceStepView, ReferenceGroupRow | MC |
| `ReviewEditorEntry.swift` | 50 | Entry screen from Settings → المطور. | ReviewEditorEntry | MC |
| `ReviewEndpoint.swift` | 10 | Review API path and device-id key strings. | ReviewEndpoint | - |
| `ReviewHistoryView.swift` | 62 | Edit history list. | ReviewHistoryView | MC |
| `ReviewHomeView.swift` | 107 | Start screen with progress. | ReviewHomeView | - |
| `ReviewHost.swift` | 38 | Seam struct the host app fills (pages, fonts, palette, base URL, device id). | ReviewPalette, ReviewHost | MC |
| `ReviewPageCanvas.swift` | 222 | Page canvas tinted by review status. | ReviewWordStyle, ReviewPageUIView, ReviewPageCanvas | MC |
| `ReviewPageScreen.swift` | 171 | Page review screen. | ReviewPageScreen | MC |
| `ReviewStatsBars.swift` | 79 | Stats bars. | ReviewStatsBar, ReviewSaveStatusBar | - |
| `ReviewStore+Bulk.swift` | 160 | Bulk apply. | ext ReviewStore | MC |
| `ReviewStore+Editing.swift` | 189 | Edit/save. | ext ReviewStore | MC |
| `ReviewStore+History.swift` | 35 | History actions. | ext ReviewStore | MC |
| `ReviewStore.swift` | 392 | @Observable store the editor binds to; talks to ReviewAPI. | ReviewStore | MC |
| `ReviewWordSheet.swift` | 157 | Bottom sheet for selected word. | ReviewWordSheet, WordSheetBehaviour, ApproveBar | MC |
| `SameWordView.swift` | 100 | Same-word logic UI. | SameWordView, SameWordPreview | MC |
| `StubReviewServer.swift` | 297 | In-memory fake review server. | StubReviewServer | MC |
| `StubReviewTransport.swift` | 31 | Scriptable transport for tests. | StubReviewTransport | MC |
| `SuggestionsView.swift` | 49 | Suggestions UI. | SuggestionsView | MC |

## 6. Dependency matrix and cycles

Rows depend on columns. Cell = number of distinct foreign types referenced (heuristic, see section 0). Empty = none seen. Column labels: `MC`=MushafCore, `RE`=ReviewEditor, `Root`=(root), `Rdr`=Reader, `Readg`=Reading, `Memo`=Memorization, `Qiraat`=Qiraat, `Mutsh`=Mutshabehat, `Backup`=Backup, `Cloud`=Cloud, `Sync`=Sync, `Intent`=Intents, `Design`=Design, `Shared`=Shared.

| from \ to | MC | RE | Root | Rdr | Readg | Memo | Qiraat | Mutsh | Backup | Cloud | Sync | Intent | Design | Shared |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| **MushafCore** |  |  |  |  |  |  |  |  |  |  |  |  |  |  |
| **ReviewEditor** | 76 |  |  |  |  |  |  |  |  |  |  |  |  |  |
| **(root)** | 20 |  |  | 1 | 3 | 2 | 3 | 1 | 2 | 2 | 1 |  |  |  |
| **Reader** | 30 | 2 | 1 |  | 6 | 12 | 20 | 2 | 1 | 1 | 3 | 1 | 2 | 13 |
| **Reading** | 9 |  | 1 |  |  |  |  |  |  |  | 1 |  | 2 | 1 |
| **Memorization** | 39 |  | 1 |  |  |  |  |  | 1 |  |  |  |  | 1 |
| **Qiraat** | 51 | 3 | 1 |  |  |  |  |  | 1 |  |  |  | 1 | 10 |
| **Mutshabehat** | 7 |  | 1 | 1 |  |  |  |  |  |  |  |  | 1 | 3 |
| **Backup** | 10 |  | 2 |  |  | 2 | 1 |  |  |  | 1 |  |  | 2 |
| **Cloud** |  |  | 1 |  | 1 | 1 |  |  |  |  |  |  |  | 1 |
| **Sync** | 2 |  | 2 |  | 2 |  | 1 | 1 |  |  |  |  |  | 2 |
| **Intents** | 1 |  | 1 |  |  |  |  |  |  |  |  |  |  |  |
| **Design** | 1 |  |  |  |  |  |  |  |  |  |  |  |  | 2 |
| **Shared** | 2 |  |  |  |  |  |  |  |  |  |  |  |  |  |

### Layering that does hold

- `MushafCore` references nothing else. `ReviewEditor` references only `MushafCore`. `Design` and `Shared` form a small leaf layer (`Design` -> `Shared` for `AppLanguage`/`MushafAppearance`; `Shared` -> MushafCore only).
- `Cloud` and `Sync` reach back into stores (Reading, Memorization, Mutshabehat, Qiraat) rather than the stores reaching up; the comment in `UserStores.swift` says the Reading feature must not name Sync, but see the cycles below.

### Cycles (strongly connected component)

One SCC contains **10 of 12 app folders**: `(root)`, `Backup`, `Cloud`, `Intents`, `Memorization`, `Mutshabehat`, `Qiraat`, `Reader`, `Reading`, `Sync`. Only `Design` and `Shared` (plus MushafCore/ReviewEditor) are outside it. The direct two-way edges that create it:

| Cycle | A -> B | B -> A |
|---|---|---|
| (root) <-> Reader | ReaderView | MushafLibrary |
| (root) <-> Reading | QuranReadingDatabase, ReadingSyncing, ReadingTracker | MushafLibrary |
| (root) <-> Memorization | MemorizationRuntime, MemorizationStore | MushafLibrary |
| (root) <-> Qiraat | QiraatBackupService, QiraatLiveSync, QiraatNotesStore | MushafLibrary |
| (root) <-> Mutshabehat | MutshabehatDatabase | MushafLibrary |
| (root) <-> Backup | BackupController, BackupRuntime | MushafLibrary, UserStores |
| (root) <-> Cloud | CloudAccount, CloudAccountView | MushafLibrary |
| (root) <-> Sync | ICloudDatabaseSyncService | MushafLibrary, UserStores |
| Reader <-> Mutshabehat | MutshabehatDatabase, MutshabehatView | AdvancedSearchGuideView |
| Reading <-> Sync | ICloudDatabaseSyncService | QuranReadingDatabase, ReadingSyncing |
| Memorization <-> Backup | BackupSettingsView | MemorizationStore, MemorizationTheme |
| Qiraat <-> Backup | BackupError | QiraatBackupService |

Most important knots:

1. **`MushafLibrary` (root) is a hub.** 9 folders reference it (`Reader`, `Reading`, `Memorization`, `Qiraat`, `Mutshabehat`, `Backup`, `Cloud`, `Sync`, `Intents`) and it in turn constructs/owns `CloudAccount`, `QuranReadingDatabase`, `ReadingTracker`, `QiraatStore`, `MemorizationStore` (via `MemorizationRuntime`), `BackupController`, and reaches `QiraatLiveSync`/`QiraatBackupService` for overlay paths. It is the main thing preventing any feature folder from compiling alone.
2. **Reading <-> Sync**: `ReadingTracker.shared` is defined in `UserStores.swift` (root) as `ReadingTracker(database: .shared, sync: ICloudDatabaseSyncService.shared)`, while `ICloudDatabaseSyncService` calls `QuranReadingDatabase` and `ReadingSyncing`. A `ReadingSyncing` protocol already breaks the compile edge for the tracker, but the Reading views (`ReadingStatisticsView`, `ReadingDayDetailView`) still name `ICloudDatabaseSyncService` directly.
3. **Backup <-> Qiraat**: `QiraatBackupService` (in `Qiraat/`) throws `BackupError` (in `Backup/`), and `BackupController` calls `QiraatBackupService`. `MushafLibrary.installQiraatBackup` and `ICloudDatabaseSyncService` also call it.
4. **Backup <-> Memorization**: `BackupSettingsView` uses `MemorizationTheme`/`MemorizationStore`; `MemorizationView` opens backup UI.
5. **Mutshabehat <-> Reader**: `MutshabehatQuranSearchView` shows `AdvancedSearchGuideView` (Reader), and `Reader` opens `MutshabehatView`. `AdvancedSearchGuideView` is generic and could move to `Design`/`Shared`.
6. **Cloud -> (root/Reading/Memorization)**: `CloudProgress.swift` adds snapshot read/replace/merge as extensions on `QuranReadingDatabase` and `MemorizationDatabase`, and `CloudAccount` takes a `MushafLibrary` (stores, `attach(library:)`), while `MushafLibrary` holds the account. `ProgressDataset` is also used by `FirebaseProgress` and delta codec, so `Cloud` has no store-agnostic port.
7. **Singletons beside the library.** `UserStores.live` names `MutshabehatDatabase.shared`, `QuranReadingDatabase.shared`, `ReadingTracker.shared`, `QiraatNotesStore.shared`; `CloudAccount.importGuest` also calls `QuranReadingDatabase.shared` and `MemorizationDatabase()` directly. In account mode `MushafLibrary` uses per-account reading and memorization files but still the global Mutshabehat and notes files, so those two do not follow the account directory.

## 7. `Modules/` draft package (not wired)

`apps/ios/Modules` is **untracked** (`git status ??`) and absent from `project.yml` (`packages:` lists only MushafCore and ReviewEditor). It is a partial, rewritten extraction of `Sources/` into SwiftPM targets, 126 Swift files / 34,725 lines including tests. The package manifest declares a `ReaderFeature` library and test target, but **`Modules/Sources/ReaderFeature` does not exist**, so this package would not resolve as is. The diff against the matching `Sources/` folders is large (hundreds to thousands of changed lines), so it is a fork, not a move.

| Target | Files | Lines | Depends on | Maps to |
|---|---:|---:|---|---|
| `AppFoundation` | 10 | 1722 | MushafCore | Shared (AppEndpoints, AppLanguage, Debouncer, Haptics, LaunchHooks…), Cloud (ProgressDataset/delta codec, CloudError), Sync (ScopedFolderLease), Backup (StoreMaintenanceGate), Intents; adds `Ports.swift` protocols |
| `DesignSystem` | 10 | 1876 | MushafCore, AppFoundation | Design, parts of Shared (menus, appearance), MemorizationTheme, AdvancedSearchGuideView |
| `ReadingFeature` | 15 | 6376 | MushafCore, AppFoundation, DesignSystem | Reading (+ new `ReadingRepository`) |
| `MemorizationFeature` | 28 | 6055 | same | Memorization (+ new `MemorizationRepository`) |
| `QiraatFeature` | 30 | 7491 | same | Qiraat |
| `MutshabehatFeature` | 12 | 3926 | same | Mutshabehat (+ new `MutshabehatRepository`) |
| `CloudSync` | 6 | 2893 | same | Cloud (+ `CloudSyncWorker`) |
| `BackupRestore` | 6 | 1674 | same | Backup |
| `ReaderFeature` | 0 | 0 | all feature targets (declared) | Reader, root: **missing** |

The ports in `AppFoundation/Ports.swift` (`QuranMetadataPort`, `QuranSearchPort`, `ReadingSyncPort`, `CloudSyncPort`, `CloudDatasetStoragePort`, `QiraatArchivePort`, `BackupDatabasePort`) are exactly the seams that would replace the `MushafLibrary` hub and the cycles in section 6. Sync (iCloud folder) has no target yet.

## 8. Android (`apps/android`)

One Gradle module `:app` (Kotlin, Jetpack Compose, `minSdk 26`, package `com.shazlka.qiraat`), 61 main Kotlin files, tests under `app/src/test`. Assets: `data/mushaf.sqlite`, `data/mutshabehat.sqlite`, `fonts/` (604 converted TTF), `qiraat/` (catalog + 604 pages), `qiraat_mutoon/`, `qiraat_references/`. No Android code imports or shares code with iOS; parity is by hand-port (comments say "exact port of iOS ...").

| Package | Files | Lines | Purpose | iOS counterpart |
|---|---:|---:|---|---|
| `core` | 11 | 1459 | Page/word models, `MushafDatabase` (read-only mushaf.sqlite), PageLayout, QCF font store, Qiraat store/models/marks/presentation, MatnLibrary, ReadingPosition | MushafCore (Models, MushafDatabase, PageLayout, QCFFontStore, Qiraat*, Matn*, Navigation) |
| `reader` | 7 | 3624 | `ReaderViewModel` (composition root), `ReaderScreen` (tabs), Compose page canvas, footer bar, Qiraat UI (1661 lines), Phase 3 UI (Mutshabehat library, search) | Sources/Reader + Sources/Qiraat views, MushafLibrary (root) |
| `reading` | 6 | 3701 | `QuranReadingDatabase`, `ReadingTracker`, models, khatma statistics UI | Sources/Reading |
| `memorization` | 8 | 2199 | `SQLiteMemorizationDatabase`, store, planner, statistics, policy, UI, QuranIndex | Sources/Memorization + MushafCore/Memorization |
| `mutshabehat` | 3 | 274 | `SQLiteMutshabehatStore`, models, ArabicDiff | Sources/Mutshabehat |
| `search` | 5 | 685 | Quran search (modes, advanced query parser, morphology, engine) | MushafCore/AdvancedQuran*, QuranSearch + Reader/AyahSearchView |
| `settings` | 2 | 599 | Language, appearance, SharedPreferences wrapper, settings screen | Sources/Reader/ReaderSettingsView, Shared/AppLanguage, MushafAppearance |
| `backup` | 3 | 589 | `BackupService` (memorization.sqlite, reading.sqlite, memorization.json), models, UI (SAF documents) | Sources/Backup + MushafCore/Backup (manifest lists only memorization.sqlite, reading.sqlite, memorization.json; the mutshabehat store is passed to the service but no mutshabehat file entry was found) |
| `cloud` | 14 | 4032 | `CloudAccount`, Firebase email auth, `FirebaseProgress` (Firestore REST), `ProgressDelta`, `SnapshotIO`, `SyncEngine`, `LiveSync` scheduler, Neon auth client + `NativeSignIn`, Keystore-backed credential file, `FirebaseV13Bridge` | Sources/Cloud (CloudAccount, FirebaseEmailAuth, FirebaseProgress, CloudProgress*, CloudAuthClient) |
| `ui` | 1 | 76 | `QiraatTheme` | Sources/Design (AppColors) |
| `(root) MainActivity` | 1 | 119 | Activity, OAuth deep link `com.shazlka.qiraat://cloud/callback`, shows setup or ReaderScreen | MutshabehatApp.swift |

Android-specific points a modularization effort must know:

- **`SyncEngine` reaches `CloudAccount` and the view model by reflection** (`method(target, name, count)`, `getConflicts`, `setLastSync`...). Its header says the account module was once "compiled without source" and patched into an approved APK (`scripts/patch_approved_apk.py`, `classes12.dex` upgrade mode). Renaming a `CloudAccount` or `ReaderViewModel` member silently breaks sync at runtime, with no compile error.
- **`BuildConfig.QIRAAT_FIREBASE_API_KEY`** is injected by the Gradle property of the same name; `FirebaseV13Bridge` has a reflection fallback for patched builds.
- **No live web sync of Qiraat data on Android**: there is no counterpart of `QiraatLiveSync`/`QiraatBulkSync`; Qiraat pages come only from bundled assets. No `api/public` URL appears in Android sources.
- **Reading/memorization DB path inconsistency**: `ReaderViewModel.progressFile` uses `getDatabasePath(name)` (the `databases/` dir), while `QuranReadingDatabase.open(context)` defaults to `filesDir`; `CloudAccount` guest import uses `getDatabasePath`. The `open(context)` overload is unused in production code today.
- Not ported: ReviewEditor, iCloud-folder sync, Intents, page curl (README "Known differences").
