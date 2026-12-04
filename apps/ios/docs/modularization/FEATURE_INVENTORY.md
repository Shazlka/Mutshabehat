# Qiraat iOS feature inventory (zero-lost-features checklist)

Part A: app shell, Reader, Qiraat, Mutshabehat, Intents, ReviewEditor (212 rows). Part B: Reading, Memorization, Cloud, Backup, Sync, Design/Shared, MushafCore (163 rows). Compiled 2026-12-04 from source reading; test status not yet run (Phase 0.B).

---

## Part A: FEATURE INVENTORY A — Qiraat iOS (apps/ios): Reader, Qiraat, Mutshabehat, Intents, App shell, ReviewEditor

Scope: `apps/ios/Sources/{Reader,Qiraat,Mutshabehat,Intents}`, `MutshabehatApp.swift`, `MushafLibrary.swift`, `UserStores.swift`, `apps/ios/ReviewEditor`.
Read-only audit. Nothing in `~/Projects/qiraat-ios` was edited. Paths below are relative to `apps/ios/Sources/` unless stated.

Conventions
- "Test" column: test file names under `apps/ios/Tests` (unit) or `apps/ios/UITests` (UI). "none" = no grep hit by type name or accessibility id. "id-only none" = the id has no reference in tests, but the feature has some other coverage.
- Test coverage by id was a substring check of the id prefix against Tests and UITests (script in scratchpad: idcov.py). A id with no hit may still be reached through a label or helper; report as "no direct id reference", not "untested".
- DEBUG = `#if DEBUG` only. LaunchHooks flags (`-page`, `-show-chrome`, ...) work in DEBUG only; in Release `LaunchHooks.has/intValue` return false/nil.
- Any UserDefaults key can also be set at launch with `-<key> <value>` (NSArgumentDomain). UI tests use this, e.g. `-mushaf1441:last-page:v1 N`, `-mushaf1441:reader-layer:v1 none`, `-app:language:v1 ar`, `-AppleLanguages (ar)`.

---

## 0. Global tables (keys, flags, gestures, DEBUG vs Release)

### 0.1 UserDefaults / AppStorage keys (verbatim)

| Key | Default | Owner (file/type) | Meaning |
|---|---|---|---|
| `mushaf1441:last-page:v1` | 1 | MushafCore `ReadingPosition.key` (used in ReaderView, AppIntentRouter) | last page (clamped 1-604) |
| `mushaf1441:reader-layer:v1` | qiraat | Qiraat/QiraatPreferences | "qiraat" or "none" (marks layer on/off) |
| `mushaf1441:qiraat-filter:v1` | all | QiraatPreferences | selected reader/narrator filter |
| `mushaf1441:qiraat-hide-usul:v1` | false | QiraatPreferences | hide usul (rule) marks |
| `mushaf1441:qiraat-hidden-usul-categories:v1` | empty | QiraatPreferences | usul categories to hide |
| `mushaf1441:qiraat-show-subcategory:v1` | false | QiraatPreferences / ReaderSettingsView | show usul subcategory |
| `qiraat:first-use-hint:v1` | unset | QiraatFirstUseHint | set after first marked-word tap |
| `qiraat:bulk-sync-completed:v1` | false | QiraatBulkSync | first full download done |
| `qiraat:bulk-sync-used-fallback:v1` | false | QiraatBulkSync | last bulk used fallback route |
| `mushaf1441:theme:v1` | system | `MushafAppearance.storageKey` | system/light/dark/whitePage/blackPage |
| `mushaf:pageTurn:v1` | curl | `PageTurnStyle.storageKey` | curl or slide |
| `mushaf:landscapeView:v1` | reading | `LandscapeView.storageKey` | reading or learning (iPad) |
| `mushaf:surahBanner:v1` | royal | `SurahBannerStyle.storageKey` | 6 banner styles |
| `app:language:v1` | ar | `AppLanguage.storageKey` | ar or en |
| `mushaf:keepScreenAwake` | true | ReaderView | keep screen on |
| `mushaf:autoHidesFooter` | false | ReaderView | auto-hide footer/rail after 10 s |
| `mutoon:symbols:v1` | on | MutoonView `MatnSymbolSettings.key` | show red symbols in Mutoon |
| `review:last-page:v1` | 1 | ReviewEditor ReviewHomeView (DEBUG) | last reviewed page |
| `developer:card-review:v1` | true | `DeveloperSettings.cardReviewKey` (DEBUG) | review section on word card |
| `qiraat-review-device-id` | generated | ReviewEndpoint/ReviewHost+Library (DEBUG) | device id for review API (`DeviceID.current(key:)`; storage UserDefaults vs Keychain not confirmed) |

### 0.2 Files / SQLite / directories

| Store | Location | Contents |
|---|---|---|
| `mushaf.sqlite`, `Fonts/` | app bundle | Mushaf pages, surahs, QCF V2 fonts, KFGQPC HAFS |
| Qiraat snapshot `Qiraat/` | bundle | catalog.json + page-001..604.json |
| `QiraatReferences/`, `QiraatMutoon/` | bundle (optional) | references and Mutoon books |
| `Application Support/QiraatLive/` | live overlay | pages + `qiraat-versions.json` + `QiraatMutoon/` |
| `Application Support/QiraatImported/` | imported archive | atomic swap by QiraatBackupService |
| `mushaf_qiraat_notes.sqlite` | Application Support | table `qiraat_notes` (id, surah, ayah, token, page, favorite, note, created_at, updated_at; unique per word; user_version 1; WAL) |
| `mutshabehat.sqlite` | Application Support, seeded from bundle | tables `groups`, `verses`, `parts`, `automated_groups`, `group_deletions` (WAL, foreign_keys on) |
| `mushaf_reading.sqlite` | account directory (cloud account only) | reading DB, excluded from backup |

Precedence for Qiraat data: imported dir, then live overlay, then bundle. Mutoon: live `QiraatLive/QiraatMutoon`, then imported, then bundle.

### 0.3 Launch arguments, environment variables (DEBUG-only unless noted)

| Flag | Effect | Source | Used by test |
|---|---|---|---|
| `-page N` | open at page N | ReaderView / LaunchHooks | none (flag unused by tests; they use `-mushaf1441:last-page:v1`) |
| `-show-chrome` | start with header/footer visible | ReaderView | yes (UITests) |
| `-open-bookmarks` | open bookmarks sheet | ReaderView | none |
| `-open-statistics` | open statistics sheet | ReaderView | none |
| `-open-add-session` | open add-session UI | (Reading, outside scope) | none |
| `-open-mutshabehat` | open Mutshabehat cover | ReaderView | yes |
| `-open-mutshabehat-group` | auto-open first group | MutshabehatView | yes |
| `-open-memorization` | open Memorization cover | ReaderView | yes (Memorization UITests) |
| `-memorization-seed`, `-memorization-banner-mark`, `-memorization-ayah-marker`, `-reading-fresh`, `-backup-folder` | seed/reset helpers (Memorization/Reading/Backup, outside scope but passed by UITests) | | yes |
| `-qiraat-references-fixture`, `-qiraat-references-empty` | references fixtures | MushafLibrary | yes (QiraatReferencesUITests) |
| `-qiraat-notes-fresh` | notes DB in temp dir | QiraatNotesStore | yes |
| `-mutoon-fixture` | Mutoon fixture data | MushafLibrary | yes (MutoonUITests) |
| `-review-stub` | swap in StubReviewServer | ReviewEditorEntry | yes (ReviewEditorUITests) |
| env `QIRAAT_TEST_ISOLATION=1` | bundled snapshot only, no overlay, no live fetch | MushafLibrary / QiraatLiveSync | yes |
| env `QIRAAT_UI_TEST_NO_ANIMATIONS=1` | disables UIView animations | MutshabehatApp.init | yes |
| env `QIRAAT_SCREENSHOTS`, `QIRAAT_CLOUD_*`, `QIRAAT_FIREBASE_API_KEY` | found by grep, not traced | outside scope | AppStoreScreenshotsUITests (screenshots) |

### 0.4 Gestures

| Gesture | Where | Behavior | Source |
|---|---|---|---|
| Single tap on page | Mushaf page | toggle header and footer (chrome) | PageController `tap`, MushafPageView page element |
| Tap on a marked word | Mushaf page | open Qiraat word card (`wordTap`) | PageController |
| Long press 0.45 s on ayah | Mushaf page | open AyahSheet; or end a stored range into UpdateSheet; no memorization store: bookmark confirmationDialog | PageController `longPress`, ReaderView |
| Hold marked word, then slide across words | Mushaf page | `QiraatWordPeekView` per word with selection haptics; lifting on the same word opens ayah options; moving off hides peek | PageController |
| Swipe horizontally | Mushaf | page turn (curl/slide) via UIPageViewController | MushafPager |
| `railSwipe` drag (min 30, abs dx>60, abs dx>1.5 abs dy) | iPad landscape rails | turn 1 page, or 2 in a spread | ReaderView |
| Horizontal drag (min 25) on word card | QiraatSheet | previous/next marked word | QiraatSheet |
| Horizontal drag (min 30, RTL) on verse sheet | MutoonView | previous/next verse | MutoonView |
| Press-and-slide on footer menu | footer Qiraat/More buttons | opens on touch-down; slide up to a row, lift to choose, ticks via FooterMenuModel | ReaderBottomBar, FooterTabBar |
| Swipe actions on face rows | ReviewEditor FacesStepView | approve / flag / delete | FacesStepView |
| Pull to refresh | MutoonView, ReviewHistoryView | `syncMutoon`, reload history | |
| Three-finger scroll (VoiceOver) | page | turn page via `accessibilityScroll`/`accessibilityTurn` (`.pageScrolled`) | MushafPager, MushafPageView |
| Double tap (VoiceOver) on page element | page | toggle chrome | MushafPageView |
| Pinch / rotate | none exist in scope | | |

### 0.5 Release vs DEBUG only

| Feature | Release | DEBUG | Gate |
|---|---|---|---|
| iCloud sync settings ("مزامنة السحابة") | hidden | shown | `AppFeatures.iCloudSyncEnabled` (Sync/ICloudDatabaseSyncService.swift) |
| Mutshabehat "automated" tab and JSON import | hidden (no picker, personal only) | shown | `MutshabehatView.Mode.shown` |
| Developer settings section (database transfer, review editor, card-review toggle) | hidden | shown | `#if DEBUG` in ReaderSettingsView |
| DeveloperDataTransfer export/import | absent (only `DatabaseTransferItem` compiled) | present | `#if DEBUG` |
| ReviewEditor package (all files) | absent; `make release-guard` verifies no leak | present | `#if DEBUG` |
| QiraatCardReviewSection on word card | absent | present, toggled by `developer:card-review:v1` | `#if DEBUG` |
| Live-sync route | `.publicAPI` (cookie-less ephemeral `PublicLiveSyncSession`) | `.reviewRoutes` | `LiveSyncRoute.current` |
| Live poll interval | 10 s up to 300 s | 5 s up to 15 s | `QiraatLiveSync` |
| LaunchHooks flags and test env vars | no-op | honoured | LaunchHooks |
| Fixtures (`-mutoon-fixture`, references fixtures, `QIRAAT_TEST_ISOLATION`) | absent | present | MushafLibrary `#if DEBUG` |

Feature-flagged (non-DEBUG): `AppFeatures.iCloudSyncEnabled`; `QiraatToggle` layer on/off (`mushaf1441:reader-layer:v1`); `mushaf:autoHidesFooter`; `developer:card-review:v1`; per-install data availability flag (`qiraat-data-unavailable` when store is nil).

---

## 1. APP — App shell, library, stores (MutshabehatApp, MushafLibrary, UserStores)

| ID | Feature | UI trigger | Source | Persisted state | Flags | Test | Manual verify |
|---|---|---|---|---|---|---|---|
| APP-001 | App entry, one window | launch | MutshabehatApp `@main` | none | none | all UITests | Launch; reader opens |
| APP-002 | AccountReader: loads library, per cloud account, `.id(account.accountID)` | launch / account change | MutshabehatApp `AccountReader` | account dir | none | indirect (UITests) | Launch; reader appears after spinner |
| APP-003 | Loading state (ProgressView) | launch | AccountReader | none | none | none | Cold launch on slow device shows spinner |
| APP-004 | Load-failure screen "تعذّر فتح بيانات المصحف" + retry "إعادة المحاولة" | library load fails | AccountReader | none | none | none | Rename `mushaf.sqlite` in a build; see error + retry |
| APP-005 | Account setup screen while `account.preparing` | first login | AccountReader, CloudAccountView(isSetup:) | account state | none | none | Not confirmed (Cloud outside scope) |
| APP-006 | Disable animations for UI tests | launch | MutshabehatApp.init | none | env `QIRAAT_UI_TEST_NO_ANIMATIONS` (DEBUG) | all UITests | Set env; no transitions |
| APP-007 | Mushaf database load (`mushaf.sqlite`, surahs, juz start pages, ayah counts, names) | launch | MushafLibrary.load(cloudAccount:) | bundle | none | ReadingTests, ReaderLayoutTests (indirect) | Index shows 114 surahs and 30 juz |
| APP-008 | Register fonts (QCF V2 per page, KFGQPC HAFS) | launch | MushafLibrary | bundle `Fonts/` | none | MushafPageHitTestTests (indirect) | Any page renders glyphs |
| APP-009 | Qiraat data source selection (imported > live overlay > bundle) | launch | MushafLibrary.qiraat | QiraatImported, QiraatLive, bundle | `QIRAAT_TEST_ISOLATION` | QiraatLiveSyncTests, BackupServiceTests | Install archive; marks use it |
| APP-010 | Optional bundle folders QiraatReferences / QiraatMutoon | launch | MushafLibrary | bundle | `-qiraat-references-fixture/-empty`, `-mutoon-fixture` | QiraatReferencesUITests, MutoonUITests | Word card shows references |
| APP-011 | Mutoon source order (live > imported > bundle) | open Mutoon | MushafLibrary.mutoon | QiraatLive/QiraatMutoon | `-mutoon-fixture` | MutoonUITests | Mutoon lists 3 books |
| APP-012 | Lazy stores: quranIndex, memorizationStore (MemorizationRuntime.makeStore), backupController (only when no account dir), readingTracker | first use | MushafLibrary | see Reading/Memorization (outside scope) | none | MemorizationRuntime tests (outside) | Open Memorization; store created |
| APP-013 | Page cache (12 pages), `wordText(surah:ayah:token:near:)`, `page(of:)`, `searchAyaat` | reading, search | MushafLibrary | memory | none | ReadingTests (indirect) | Rapid page turns stay smooth |
| APP-014 | Install/adopt Qiraat archive, posts `.qiraatDatabaseDidUpdate` | backup restore | MushafLibrary `installQiraatBackup` / `adoptInstalledQiraat` | QiraatImported | none | BackupServiceTests, RestoreServiceTests | Restore backup; marks refresh |
| APP-015 | Reading DB per account (`mushaf_reading.sqlite`), excluded from backup | cloud account | MushafLibrary | `mushaf_reading.sqlite` | none | none | Not confirmed |
| APP-016 | UserStores bundle (mutshabehat, reading, tracker, qiraatNotes closures); `.live` = shared instances | internal | UserStores | n/a | none | ICloudSyncInjectionTests | n/a |
| APP-017 | `ReadingTracker.shared` wired to `ICloudDatabaseSyncService.shared` | internal | UserStores | reading DB | iCloud flag | ICloudSyncInjectionTests | n/a |

Rows: 17

---

## 2. INT — App Intents and Shortcuts

| ID | Feature | UI trigger | Source | State | Flags | Test | Manual verify |
|---|---|---|---|---|---|---|---|
| INT-001 | `SurahEntity` AppEntity (id, name, startPage) | Shortcuts parameter picker | Intents/QiraatIntents.swift | none | none | AppIntentsTests | Shortcuts: choose surah |
| INT-002 | `SurahEntityQuery` (EntityStringQuery): diacritic-insensitive, match by name or number | typing in Shortcuts | QiraatIntents | none | none | AppIntentsTests | Type "baqara" / "2" |
| INT-003 | `SurahCatalog.all`: 114 surahs from MushafLibrary.load() | internal | QiraatIntents | bundle | none | AppIntentsTests | n/a |
| INT-004 | `ContinueReadingIntent` "متابعة القراءة" (openAppWhenRun) | Siri / Shortcuts | QiraatIntents, AppIntentRouter.continueReading (no-op) | `mushaf1441:last-page:v1` | none | AppIntentsTests | Run; app opens at last page |
| INT-005 | `OpenMushafPageIntent` "فتح صفحة من المصحف", page 1...604 | Siri / Shortcuts | QiraatIntents, AppIntentRouter.open(page:) (clamps, sets ReadingPosition and pendingPage) | `mushaf1441:last-page:v1` | none | AppIntentsTests | Run with 300; page 300 opens |
| INT-006 | `OpenSurahIntent` "فتح سورة" | Siri / Shortcuts | QiraatIntents | `mushaf1441:last-page:v1` | none | AppIntentsTests | Run with a surah; start page opens |
| INT-007 | `QiraatShortcuts: AppShortcutsProvider`: phrases "تابع القراءة في \(.applicationName)", "افتح \(.applicationName)", "افتح \(\.$surah) في \(.applicationName)", "افتح صفحة في \(.applicationName)"; icons book, text.book.closed, doc.text | Siri, Spotlight, Shortcuts app | QiraatIntents | none | none | AppIntentsTests (indirect) | Say each phrase |
| INT-008 | Pending-page handoff: `pendingPage` consumed with `takePendingPage()`, reader jumps via `takeIntentJump` | app foreground after intent | AppIntentRouter, ReaderView | pendingPage (memory) | none | AppIntentsTests | Intent while app suspended; jumps on foreground |

Rows: 8

---

## 3. RDR — Reader (Sources/Reader)

### 3.1 Page rendering and paging

| ID | Feature | UI trigger | Source | State | Flags | Test | Manual verify |
|---|---|---|---|---|---|---|---|
| RDR-001 | Mushaf page drawn by CoreText with QCF V2 per-page font, PageLayout positions words | reader | MushafPageView, PageLayout | none | none | MushafPageHitTestTests, ReadingTests | Page 1 and 604 render, no clipping |
| RDR-002 | Page 1 on the right; UIKit "before" is next page | swipe | MushafPager | none | none | ReaderUITests testLiftingTheLeftEdgeTurnsForwardAndTheRightEdgeTurnsBack | Swipe from left edge goes forward |
| RDR-003 | Page curl turn (UIPageViewController) | swipe | MushafPager, PageTurnStyle | `mushaf:pageTurn:v1` | none | ReaderLayoutTests (PageTurnStyle), ReaderUITests | Curl visible |
| RDR-004 | Slide turn (scroll style) | settings, or Reduce Motion | MushafPager, `PageTurnStyle.effective(spread:reduceMotion:)` | `mushaf:pageTurn:v1` | none | ReaderUITests testSlideTurns..., ReaderLayoutTests | Pick Slide; swipe slides |
| RDR-005 | Spread always curls; single page with Reduce Motion slides | iPad landscape / accessibility | PageTurnStyle.effective | none | none | ReaderLayoutTests | Enable Reduce Motion |
| RDR-006 | Spread = [right+1, right] on iPad landscape; rails 80 pt; side bar min(400, width/3) | iPad rotate | ReaderLayout.resolve | `mushaf:landscapeView:v1` | none | ReaderLayoutTests, ReaderUITests testIPadLandscapeShowsASpread... | Rotate iPad |
| RDR-007 | Learning layout: one page plus Qiraat side bar (`qiraat-side-bar`, `-enable`, `-unavailable`) | iPad landscape + learning | ReaderView, ReaderLayout | `mushaf:landscapeView:v1` | none | QiraatUITests testIPadLearningViewShowsOnePageAndTheTappedWordInTheSideBar; ids -enable/-unavailable: none | Select Learning; tap marked word |
| RDR-008 | Tap-to-turn recognizers disabled in pager | tap | MushafPager | none | none | none | Tap edges does not turn |
| RDR-009 | Neighbour page warming and font prewarm | page turn | MushafPager, MushafLibrary cache | memory | none | none | Fast turn without blank |
| RDR-010 | `.id` rebuild of pager on spread / fillsHeight / turn style change | settings change | MushafPager | none | none | none | Change style; no stale view |
| RDR-011 | VoiceOver three-finger page turn | VoiceOver | MushafPager `accessibilityTurn`, MushafPageView `accessibilityScroll` | none | none | none | VO three-finger swipe |
| RDR-012 | Reduce Motion disables animated jumps | accessibility | MushafPager | none | none | none | Jump via index; no animation |
| RDR-013 | Page label with number; surah/section labels hidden on page | reader | PageController | none | none | none | n/a |
| RDR-014 | Spine shading and page shadow | reader | MushafPageView | none | none | SpineShadingTests, PageShadowTests | Inspect gutter in spread |
| RDR-015 | Surah banners (6 styles) and basmala | reader | MushafPageView, SurahBannerStyle | `mushaf:surahBanner:v1` | none | SurahBannerTests, QiraatUITests testSettingsChoosesTheSurahBanner | Page 2 banner |
| RDR-016 | Page-bookmark ribbon; ayah bookmark indicator | bookmarks | MushafPageView | reading DB | none | ReadingTests | Bookmark a page |
| RDR-017 | Memorization marker under ayah-end markers (`memo-ayah-marker-<s>-<a>`) | memorization | MushafPageView | memorization store | `-memorization-ayah-marker` | Memorization UITests | Seed memorization |
| RDR-018 | Search-hit word highlight (`search-highlighted-word`) | after a search jump | MushafPageView, ReaderView `matchedWordIDs` | none | none | ReaderUITests testSearchFindsAnAyah... | Search; word highlighted |
| RDR-019 | Linked words highlighting (`WordContextIndex`) | marked word selection | ReaderView | none | none | none | Select a multi-word span |
| RDR-020 | Theme: system/light/dark/white page/black page | Settings > theme | MushafAppearance, ThemeSettingsView (`theme-<raw>`) | `mushaf1441:theme:v1` | none | ReaderUITests (indirect) | Choose each theme |
| RDR-021 | Keep screen awake | Settings toggle `keep-screen-awake-toggle` | ReaderView | `mushaf:keepScreenAwake` | none | id-only none | Idle past auto-lock |
| RDR-022 | Auto-hide footer/rail after 10 s | Settings toggle `auto-hide-footer-toggle` | ReaderView | `mushaf:autoHidesFooter` | none | id-only none | Wait 10 s |
| RDR-023 | Last page restored on launch | launch | ReaderView, ReadingPosition | `mushaf1441:last-page:v1` | `-page N` (DEBUG) | ReaderUITests (arg key) | Turn page, relaunch |
| RDR-024 | Scene-phase handling: backup, Qiraat bulk sync start, awake config, dwell flush, cloud loop (`account.liveSyncInterval`), iCloud auto-sync when `autoSyncEnabled` | foreground/background | ReaderView | various | none | BackupServiceTests (partial) | Background and foreground; no crash |

### 3.2 Header, footer, rails

| ID | Feature | UI trigger | Source | State | Flags | Test | Manual verify |
|---|---|---|---|---|---|---|---|
| RDR-030 | Header: surah title, page numbers (`reading-page-number`), juz/hizb with rub disc (`reading-section-text`), Arabic or English | tap page to show | ReaderTopBar | none | `-show-chrome` | QiraatTopBarUITests | Show chrome |
| RDR-031 | Surah title tap opens index; VoiceOver action "فتح الفهرس" | header > title (`reading-surah-title`) | ReaderTopBar | none | none | ReaderUITests (indirect) | Tap title |
| RDR-032 | Khatma progress ring + percent (`khatma-progress`), opens statistics | header > ring | ReaderTopBar `khatmaChip` | reading DB | none | none direct id ref in ReaderUITests; QiraatTopBarUITests | Tap ring |
| RDR-033 | Memorization page-status mark; tap opens PageSheet | header | ReaderTopBar `memorizationMarkRow` | memorization store | none | Memorization UITests | Seeded memo |
| RDR-034 | Qiraat filter chip (`qiraat-filter-chip`), opens filter grid | header | ReaderTopBar `qiraatFilterChip` | `mushaf1441:qiraat-filter:v1` | none | QiraatTopBarUITests | Tap chip |
| RDR-035 | Header adaptive layouts (ViewThatFits ladder of 7 variants; Dynamic Type capped at xxxLarge, 52 pt) | large text | ReaderTopBar | none | none | QiraatTopBarUITests | Largest text size |
| RDR-036 | Vertical header variant for iPad left rail | iPad landscape | ReaderTopBar | none | none | ReaderUITests iPad tests | Rotate iPad |
| RDR-037 | Footer UITabBar (Liquid Glass) with six slots | tap page | ReaderBottomBar, FooterTabBar | none | none | ReaderUITests | Show chrome |
| RDR-038 | Footer slot: Index (`open-index`) | footer | ReaderBottomBar | none | none | ReaderUITests testIndexJumpsToASurah | Tap |
| RDR-039 | Footer slot: Search (`search-button`) | footer | ReaderBottomBar | none | none | ReaderUITests | Tap |
| RDR-040 | Footer slot: Bookmarks (`bookmarks-button`) | footer | ReaderBottomBar | none | none | ReaderUITests | Tap |
| RDR-041 | Footer slot: Qiraat menu (`qiraat-button`), opens on touch-down, slide-up-to-choose | footer | ReaderBottomBar, FooterMenuModel | none | none | QiraatFeaturesUITests | Press and slide |
| RDR-042 | Footer slot: More menu (`more-button`) with المتشابهات (`mutshabehat-button`), الحفظ (`memorization-button`), المتون (`mutoon-button`) | footer | ReaderBottomBar | none | none | MutoonUITests, Memorization UITests | Open each |
| RDR-043 | Footer slot: Settings (`settings-button`) | footer | ReaderBottomBar | none | none | ReaderUITests | Tap |
| RDR-044 | Footer auto-hide 10 s, Dynamic Type cap xxxLarge, large content viewer | accessibility | ReaderBottomBar | `mushaf:autoHidesFooter` | none | none | Large text; long-press tab |
| RDR-045 | iPad landscape action rail (same ids, popover menus, glass or opaque outline for Reduce Transparency/Increase Contrast) | iPad landscape | ReaderActionRail | none | none | none by type name; UI tests cover rails indirectly | iPad landscape; use each rail button |
| RDR-046 | Tap on page toggles chrome | tap | PageController `tap` | none | none | ReaderUITests | Tap page |

### 3.3 Sheets: index, search, bookmarks, statistics

| ID | Feature | UI trigger | Source | State | Flags | Test | Manual verify |
|---|---|---|---|---|---|---|---|
| RDR-050 | Index sheet tabs: السور / الأجزاء / الفواصل | open-index | IndexSheet | none | none | ReaderUITests testIndexJumpsToASurah | Switch tabs |
| RDR-051 | Surah filter: all/remaining/completed/started; empty state "لا توجد سور مطابقة للتصفية" | Index > السور | IndexSheet `SurahProgressFilter` | reading DB | none | none | Pick each filter |
| RDR-052 | Per-surah read progress | Index | IndexSheet | reading DB | none | none | Read part of a surah |
| RDR-053 | Juz list 1-30 jumping to start page | Index > الأجزاء | IndexSheet | none | none | ReaderUITests (indirect) | Tap juz 30 |
| RDR-054 | Bookmarks tab: rows with surah, ayah, page, type; empty state "لا توجد فواصل محفوظة" | Index > الفواصل | IndexSheet | reading DB | none | ReaderUITests, ReadingTests | Add bookmark |
| RDR-055 | Scroll to current item; row ids `index-row-<name>` / `index-row-<title>` | Index | IndexSheet | none | none | ReaderUITests | Open mid-surah |
| RDR-056 | Bookmarks sheet | bookmarks-button / Settings `open-bookmarks-settings` | (Reading module) | reading DB | `-open-bookmarks` | none for flag | Open |
| RDR-057 | Statistics sheet | khatma ring / Settings `open-reading-statistics` | (Reading module) | reading DB | `-open-statistics` | none for flag | Open |
| RDR-058 | Khatma celebration sheet | khatma 100 percent | ReaderView | reading DB | none | none | Not confirmed (logic in Reading) |
| RDR-060 | Ayah search: modes smart / exact / broad (`search-mode`) | search-button | AyahSearchView | none | none | ReaderUITests testSearchFindsAnAyah... | Switch mode |
| RDR-061 | Search field, submit (`search-field`, `search-submit`); live search from 2 chars; clear button "مسح البحث" | search | AyahSearchView | none | none | ReaderUITests | Type 2 chars |
| RDR-062 | Variant filter pills over results | search | AyahSearchView `variantPills` | none | none | none | Search "الحمد"; tap pill |
| RDR-063 | Results list `search-result-<ayah>`; tap jumps and highlights words | search | AyahSearchView | none | none | ReaderUITests | Tap result |
| RDR-064 | AdvancedSearchGuide before first search (phrase, boolean, wildcard, fields, ranges, partial tashkeel, word properties); tapping example runs it | search empty | AyahSearchView `AdvancedSearchGuideView` | none | none | none | Open search; tap example |
| RDR-065 | Arabic/English UI for search | language | AyahSearchView | `app:language:v1` | `-app:language:v1` | QiraatLocalizationUITests | Switch language |

### 3.4 Ayah actions

| ID | Feature | UI trigger | Source | State | Flags | Test | Manual verify |
|---|---|---|---|---|---|---|---|
| RDR-070 | Long press ayah opens AyahSheet | long press 0.45 s | PageController `longPress`, ReaderView | memorization / reading DB | none | QiraatUITests testHoldingAMarkedWordAndLiftingThereOpensTheAyahOptions | Hold ayah |
| RDR-071 | End a stored range into UpdateSheet | long press with stored range start | ReaderView `RangePill` | memorization store | none | Memorization UITests | Not confirmed |
| RDR-072 | No memorization store: bookmark confirmationDialog | long press | ReaderView | reading DB | none | none | Not confirmed |
| RDR-073 | Accessibility custom action "خيارات الآية" on ayah elements (`ayah-<s>-<a>`) | VoiceOver | MushafPageView | none | none | none | VO actions rotor |
| RDR-074 | Memorization toast | memorization update | ReaderView | memorization store | none | Memorization UITests | Not confirmed |

### 3.5 Settings (SettingsView) and sub-screens

| ID | Feature | UI trigger | Source | State | Flags | Test | Manual verify |
|---|---|---|---|---|---|---|---|
| RDR-080 | Account and Sync section (cloud account only) | Settings | ReaderSettingsView | account | none | none | Not confirmed |
| RDR-081 | Reading and Khatma: `open-reading-statistics`, `open-bookmarks-settings`, `keep-screen-awake-toggle`, `auto-hide-footer-toggle` | Settings | ReaderSettingsView | keys above | none | ReaderUITests (stats/bookmarks) | Each row |
| RDR-082 | Qiraat section: `qiraat-toggle` | Settings | QiraatControls `QiraatToggle` | `mushaf1441:reader-layer:v1` | `-mushaf1441:reader-layer:v1 none` | QiraatUITests testTheLayerToggleTurnsMarksOffAndIsRemembered | Toggle |
| RDR-083 | `open-qiraat-picker` (reader filter picker) | Settings | ReaderSettingsView, QiraatReaderPicker | `mushaf1441:qiraat-filter:v1` | none | QiraatReaderPickerTests | Pick Hafs |
| RDR-084 | `qiraat-hide-usul-toggle` | Settings | ReaderSettingsView | `mushaf1441:qiraat-hide-usul:v1` | none | QiraatHideUsulTests (id-only none) | Toggle; usul marks vanish |
| RDR-085 | `qiraat-show-subcategory-toggle` | Settings | ReaderSettingsView | `mushaf1441:qiraat-show-subcategory:v1` | none | id-only none | Toggle |
| RDR-086 | `open-qiraat-usul-categories` -> `UsulCategoriesSettingsView` (`qiraat-usul-toggle-all`, `qiraat-usul-toggle-<code>`) | Settings | ReaderSettingsView | `mushaf1441:qiraat-hidden-usul-categories:v1` | none | none | Hide one category |
| RDR-087 | `qiraat-data-unavailable` message when data missing | Settings | ReaderSettingsView | none | none | none | Needs build without Qiraat data |
| RDR-088 | iCloud section `open-icloud-sync-settings` (DEBUG) | Settings | ReaderSettingsView, AppFeatures | iCloud | DEBUG | ReaderUITests testICloudSyncSettingsViewShowsKhatmaStatus | Debug build |
| RDR-089 | Preferences: `open-theme-settings`, `open-surah-banner-settings`, `open-language-settings` | Settings | ReaderSettingsView | keys | none | QiraatUITests, QiraatLocalizationUITests | Each |
| RDR-090 | `page-turn-picker` (curl/slide) | Settings | ReaderSettingsView | `mushaf:pageTurn:v1` | none | ReaderUITests (id-only none) | Pick |
| RDR-091 | `landscape-view-picker` (iPad only) | Settings | ReaderSettingsView | `mushaf:landscapeView:v1` | none | ReaderUITests iPad | iPad only |
| RDR-092 | Language ar/en (`language-ar`, `language-en`) | Settings > Language | LanguageSettingsView | `app:language:v1` | `-app:language:v1`, `-AppleLanguages` | QiraatLocalizationUITests | Switch; UI mirrors |
| RDR-093 | Surah banner picker with preview (`surah-banner-<raw>`) | Settings | SurahBannerSettingsView | `mushaf:surahBanner:v1` | none | QiraatUITests testSettingsChoosesTheSurahBanner | Pick |
| RDR-094 | Memorization options `memo-setting-banner-mark`, `memo-setting-ayah-marker` | Settings | ReaderSettingsView | memorization prefs | `-memorization-banner-mark`, `-memorization-ayah-marker` | Memorization UITests (id-only none) | Toggle |
| RDR-095 | Privacy policy, Support, Acknowledgements (`open-privacy-policy`, `open-support`, `open-acknowledgements`, `acknowledgements-view`) | Settings | AcknowledgementsView, `LegalLinks` | none | none | none | Open each; links to mutshabehat-v2.vercel.app /privacy(/en) /support(/en) |
| RDR-096 | App version label `app-version` | Settings | LegalLinks.appVersion | none | none | id-only none | Compare to build |
| RDR-097 | Developer section (DEBUG): `open-database-settings`, `open-review-editor`, `developer-card-review-toggle` | Settings | ReaderSettingsView | `developer:card-review:v1` | DEBUG | ReaderUITests testDeveloperDatabaseTransferControlsAreVisibleInDebugBuilds | Debug build |
| RDR-098 | DB export/import (DEBUG): `export-qiraat-database`, `import-qiraat-database`, `export-mutshabehat-database`, `import-mutshabehat-database`; files `qiraat-backup.qiraatdata`, `mutshabehat.sqlite` | Settings > database | DeveloperDataTransfer | QiraatNotesStore / MutshabehatDatabase | DEBUG | ReaderUITests (visibility only) | Export then import |

### 3.6 Qiraat integration in the reader

| ID | Feature | UI trigger | Source | State | Flags | Test | Manual verify |
|---|---|---|---|---|---|---|---|
| RDR-100 | Qiraat marks drawn: variant bar, dotted underline (ذو وجهين), dot for several usul, imalah/taqlil dot or ring | page | MushafPageView | none | none | QiraatLegendTests (legend), MushafPageHitTestTests | Page with marks |
| RDR-101 | Marked word tap opens word card | tap | PageController `wordTap`, ReaderView | none | none | QiraatFeaturesUITests | Tap |
| RDR-102 | Hold-and-slide peek (`qiraat-word-peek`) | hold word | PageController, QiraatWordPeekView | none | none | QiraatUITests testHoldingAndSlidingAcrossMarkedWordsOnlyPeeks | Hold and slide |
| RDR-103 | Marked-word stepping cache (`MarkedWordRef`) for prev/next | word card | ReaderView | none | none | QiraatSheetNavigationTests | Next across pages |
| RDR-104 | First-use hint overlay | first marked word tap | QiraatFirstUseHint | `qiraat:first-use-hint:v1` | none | none (ids untested) | Fresh install |
| RDR-105 | Qiraat routes: legend, pageSummary, search, filter, usulIndex | footer Qiraat menu | ReaderView+QiraatRoutes | none | none | QiraatFeaturesUITests | Each |
| RDR-106 | Live refresh on `.qiraatPageDidChange`, `.qiraatDatabaseDidUpdate`, willEnterForeground; backoff poll; neighbour prefetch | page | MushafPageView | overlay dir | `QIRAAT_TEST_ISOLATION` | QiraatLiveSyncTests | Edit data on web; page updates |
| RDR-107 | Page accessibility: page element, ayah elements, marked word elements `qiraat-word-<s>:<a>:<t>` | VoiceOver | MushafAccessibilityElement | none | none | QiraatSheetAccessibilityUITests | VO swipe |
| RDR-108 | Opens full-screen covers: Mutshabehat, Mutoon, Memorization | More menu | ReaderView | none | `-open-*` | see MUT/QRT | Each |

Rows: RDR-001..024 (24), 030..046 (17), 050..058 (9) + 060..065 (6) = 15, 070..074 (5), 080..098 (19), 100..108 (9). Total 98.

---

## 4. QRT — Qiraat (Sources/Qiraat)

### 4.1 Preferences, hub, filter

| ID | Feature | UI trigger | Source | State | Flags | Test | Manual verify |
|---|---|---|---|---|---|---|---|
| QRT-001 | Layer on/off | Qiraat menu `qiraat-hub-toggle` / Settings `qiraat-toggle` | QiraatHub, QiraatControls | `mushaf1441:reader-layer:v1` | `-mushaf1441:reader-layer:v1 none` | QiraatUITests | Toggle |
| QRT-002 | Hub menu rows: filter (`qiraat-filter`), legend, page summary, search, usul index (hidden when `hidesUsul`) | footer Qiraat menu | QiraatHub | `mushaf1441:qiraat-hide-usul:v1` | none | QiraatFeaturesUITests, QiraatHideUsulTests | Open menu |
| QRT-003 | Filter grid (3 columns, 1 at accessibility sizes; `qiraat-filter-close`) | hub filter / header chip | QiraatFilterGrid | `mushaf1441:qiraat-filter:v1` | none | QiraatFilterNameTests, QiraatFeaturesUITests; close id: none | Pick reader |
| QRT-004 | Filter naming never a bare «خلف» (`filterName`/`unambiguousName`) | filter UI | QiraatControls | none | none | QiraatFilterNameTests | n/a |
| QRT-005 | Reader picker, searchable (`qiraat-reader-all`, `qiraat-reader-<id>`, `qiraat-narrator-<id>`, `qiraat-picker-done`); single or `.multiple(max: 2)` | Settings, Compare | QiraatReaderPicker | filter key | none | QiraatReaderPickerTests, QiraatFeaturesUITests; done id: none | Search a name |
| QRT-006 | First-use hint auto-dismiss at 8 s (`qiraat-first-use-hint`, `-dismiss`) | first tap | QiraatFirstUseHint | `qiraat:first-use-hint:v1` | none | none | Fresh install |
| QRT-007 | Contrast tokens (WCAG) | everywhere | QiraatContrast | none | none | QiraatContrastTests | n/a |

### 4.2 Word card

| ID | Feature | UI trigger | Source | State | Flags | Test | Manual verify |
|---|---|---|---|---|---|---|---|
| QRT-010 | Word card sheet, detents medium/large | tap marked word | QiraatSheet | none | none | QiraatFeaturesUITests, QiraatSheetAccessibilityUITests | Tap |
| QRT-011 | Horizontal swipe (min 25) steps to prev/next marked word | on card | QiraatSheet | none | none | QiraatSheetNavigationTests | Swipe |
| QRT-012 | Navigator buttons `qiraat-sheet-prev`, `-next`, `-position`; close `qiraat-sheet-close` | card | QiraatSheetNavigator | none | none | QiraatFeaturesUITests; empty-state id: none | Step |
| QRT-013 | Variant card (`qiraat-variant-text`, `qiraat-span-heading`, `qiraat-variant-reader-group`) | card | VariantCard | none | none | QiraatDetailsTests, QiraatMultiWordSpanTests; `-heading`, `-reader-group` ids: none | Multi-word span |
| QRT-014 | Ruling card (`qiraat-ruling-word`, `-ruling-group-word`, `qiraat-notes-toggle`, `qiraat-dabt-tashil`, `qiraat-dabt-sakt`) | card | RulingCard | none | none | QiraatDetailsTests; several ids none | Usul word |
| QRT-015 | Classification line (`qiraat-classification`) and pills | card | QiraatClassification, QiraatPills | none | none | QiraatDetailsTests | n/a |
| QRT-016 | Group performance / matrix layout / word lookup | card | QiraatGroupPerformance, QiraatMatrixLayout, QiraatWordLookup | none | none | none | Inspect card for a word with many readers |
| QRT-017 | References row (`qiraat-references-row`, `-none`, `qiraat-reference-chip-<work>`, `-lines`, `-mismatch`, `-source`) + "افتح في الشاملة" link | card | QiraatReferencesRow | bundle QiraatReferences | `-qiraat-references-fixture/-empty` | QiraatReferencesRowTests, QiraatReferencesUITests; `-none`, `-mismatch`, `-source` ids: none | Fixture |
| QRT-018 | Compare two readers (`qiraat-compare`, `-locus`, `-verdict`, `-column-<side>`, `-picker-<side>`, link `qiraat-compare-open`) | card | QiraatCompareView | none | none | QiraatFeaturesUITests; `-locus`: none | Compare two |
| QRT-019 | Favourite toggle (`qiraat-favorite-toggle`) | card | QiraatNoteButton | `qiraat_notes.favorite` | `-qiraat-notes-fresh` | QiraatNotesTests, QiraatFeaturesUITests | Toggle |
| QRT-020 | Note editor (`qiraat-note-edit`, `-note-text`, `-note-save`) | card | QiraatNoteEditor | `qiraat_notes.note` | `-qiraat-notes-fresh` | QiraatNotesTests; ids none | Add a note |
| QRT-021 | Report error ShareLink (`qiraat-report-error`) | card | QiraatReportErrorLink | none | none | none | Tap share |
| QRT-022 | Sync status line (`qiraat-sync-status`: now / ago / local copy) | card | QiraatSyncStatusView | none | none | QiraatSyncStatusTests | Offline |
| QRT-023 | Empty state (`qiraat-sheet-empty-state`) | card | QiraatSheet | none | none | none | Unmarked word |
| QRT-024 | DEBUG review section (`qiraat-card-review`, `-approve-all`, `-new-face`, `-approve-<id>`, `-edit-<id>`, `-delete-<id>`, `-confirm-delete`, `-undo-delete`, `-status-<id>`, `-face-<id>`) | card, DEBUG | QiraatCardReview.swift | `developer:card-review:v1` | DEBUG, `-review-stub` | QiraatCardReviewUITests; `-approve-all`, `-new-face` ids: none | Debug build |

### 4.3 Legend, summary, search, usul index

| ID | Feature | UI trigger | Source | State | Flags | Test | Manual verify |
|---|---|---|---|---|---|---|---|
| QRT-030 | Legend sheet tabs marks/readers/usul (`qiraat-legend`, `qiraat-legend-tabs`, `qiraat-legend-tab-*`, `qiraat-legend-close`) | hub legend | QiraatLegendSheet | none | none | QiraatLegendTests, QiraatLegendSampleWordTests, QiraatFeaturesUITests; tab ids none | Open |
| QRT-031 | Page summary (`qiraat-page-summary*`, close, unavailable) | hub | QiraatPageSummaryView | none | none | QiraatFeaturesUITests; close/unavailable: none | Open |
| QRT-032 | Qiraat search: scopes قارئ/راوٍ, كلمة, باب; "تجاهل التشكيل" toggle (`qiraat-search-field`, `qiraat-search`, `qiraat-search-result-<id>`) | hub | QiraatSearchView | none | none | QiraatFeaturesUITests | Search |
| QRT-033 | Usul index (`usul-index`, `usul-category-<code>`, `usul-place-...`, searchable; `-close`, `-empty`) | hub | UsulIndexView | none | none | QiraatFeaturesUITests; close/empty: none | Open |

### 4.4 Sync, storage, backup

| ID | Feature | UI trigger | Source | State | Flags | Test | Manual verify |
|---|---|---|---|---|---|---|---|
| QRT-040 | Live page sync with ETag/conditional requests; backoff poll; size cap 8 MB | page view | QiraatLiveSync | QiraatLive/ | route differs DEBUG vs Release | QiraatLiveSyncTests | Change data on server |
| QRT-041 | Public API route (Release) vs review routes (DEBUG) | automatic | `LiveSyncRoute.current`, PublicLiveSyncSession | none | DEBUG | QiraatLiveSyncTests | Release build offline |
| QRT-042 | Bulk sync of all 604 pages (concurrency 4, repeat 10 min, 6 h after fallback, stop after 6 failures) | foreground | QiraatBulkSync | `qiraat:bulk-sync-completed:v1`, `qiraat:bulk-sync-used-fallback:v1`, `qiraat-versions.json` | none | QiraatBulkSyncTests | Fresh install; watch overlay fill |
| QRT-043 | Notes store (SQLite, WAL, integrity-checked merge import, `onDataChanged` hook) | notes | QiraatNotesStore | `mushaf_qiraat_notes.sqlite` | `-qiraat-notes-fresh` | QiraatNotesTests | Add note; relaunch |
| QRT-044 | Qiraat archive export/install (JSON formatVersion 1, atomic swap) | restore / DEBUG | QiraatBackupService (QiraatArchiveService.swift) | QiraatImported | none | BackupServiceTests, RestoreServiceTests (indirect) | Export; import |
| QRT-045 | DEBUG ReviewHost for card review | DEBUG | ReviewHost+Library.swift | `qiraat-review-device-id` | DEBUG | QiraatCardReviewUITests | n/a |

### 4.5 Mutoon (المتون)

| ID | Feature | UI trigger | Source | State | Flags | Test | Manual verify |
|---|---|---|---|---|---|---|---|
| QRT-050 | Mutoon screen with 3 books (الشاطبية، الدرة، طيبة النشر), `mutoon-work-<w>` | More > المتون | MutoonView | none | `-mutoon-fixture` | MutoonUITests | Open |
| QRT-051 | Chapters list (`mutoon-chapter-<i>`), verse cards (`mutoon-verse-<n>`, `-line-<n>-<i>`) | Mutoon | MutoonView | none | none | MutoonUITests | Open a chapter |
| QRT-052 | Verse sheet with sharh, prev/next, horizontal drag (min 30, RTL) (`mutoon-verse-sheet*`, `mutoon-verse-action-<n>`, `mutoon-verse-readers-<n>`) | verse tap | MutoonView | none | none | MutoonUITests; readers and sharh-empty ids: none | Swipe |
| QRT-053 | Red symbols toggle and key (`mutoon-symbols-key`, `mutoon-symbols-toggle`) | Mutoon | MutoonView, MatnSymbolSettings | `mutoon:symbols:v1` | none | MutoonUITests | Toggle |
| QRT-054 | Symbol card on symbol tap (`mutoon-symbol-*`, `mutoon-symbol-card`, `-text`) via UITextView with tap recognizer; selectable, no link menu on long press | tap symbol | MutoonView | none | none | MutoonUITests; card/text ids: none | Tap symbol |
| QRT-055 | Search across books (debounced; `mutoon-search-field`, `-search-clear`, `-search-result`) | Mutoon | MutoonView | none | none | MutoonUITests; clear id: none | Search |
| QRT-056 | Pull-to-refresh runs `syncMutoon` (snapshot + delta, 10 s loop, 32 MB cap; `.mutoonDidChange`) | Mutoon | MutoonView, QiraatLiveSync.syncMutoon | QiraatLive/QiraatMutoon | none | QiraatLiveSyncTests | Pull down |
| QRT-057 | Empty state `mutoon-empty`; close `mutoon-close` | Mutoon | MutoonView | none | none | MutoonUITests; empty: none | n/a |

Rows: QRT 7 + 15 + 4 + 6 + 8 = 40 (QRT-001..007 = 7; 010..024 = 15; 030..033 = 4; 040..045 = 6; 050..057 = 8).

---

## 5. MUT — Mutshabehat (Sources/Mutshabehat)

| ID | Feature | UI trigger | Source | State | Flags | Test | Manual verify |
|---|---|---|---|---|---|---|---|
| MUT-001 | Full-screen cover with NavigationStack | More > المتشابهات (`mutshabehat-button`) | MutshabehatView | none | `-open-mutshabehat` | MutshabehatTests, UITests (flag) | Open |
| MUT-002 | Personal / automated picker (automated shown in DEBUG only) | top | MutshabehatView `Mode.shown` | none | DEBUG | none | Release shows no picker |
| MUT-003 | Search groups | search field | MutshabehatView | none | none | MutshabehatTests (indirect) | Type |
| MUT-004 | Surah filter menu | toolbar | MutshabehatView | none | none | none | Pick a surah |
| MUT-005 | Favourites-only star filter | toolbar | MutshabehatView | none | none | none | Toggle |
| MUT-006 | Colour legend | toolbar | MutshabehatView | none | none | none | Open |
| MUT-007 | Magazine feed (hero / pair / single), MagazineCard | list | MutshabehatMagazine | none | none | incidental (ReadingTests theme) | Scroll |
| MUT-008 | Card context menu "عرض كامل التفاصيل"; favourite toggle; edit; copy automated to personal | long press card | MutshabehatMagazine, `copyAutomatedToPersonal`, `toggleFavorite` | `groups` | none | MutshabehatTests | Each action |
| MUT-009 | Add group (`add-mutshabehat-group-button`) | toolbar | MutshabehatGroupEditorView | `groups`, `verses`, `parts` | none | UITests (flow); id-only none | Add |
| MUT-010 | Close (`close-mutshabehat-button`) | toolbar | MutshabehatView | none | none | UITests | Close |
| MUT-011 | Group editor: title (`mutshabehat-group-title-input`), suggested colours + custom ColorPicker (default #55b94f), favourite, completed, status (draft/published/locked) | editor | MutshabehatGroupEditorView, MutshabehatModels | `groups` | none | MutshabehatTests; none for editor type | Edit all fields |
| MUT-012 | Verses: add from Quran (MutshabehatQuranSearchView: modes picker, multi-select), add blank, move up/down, delete, expand | editor | GroupEditor, MutshabehatQuranSearchView | `verses`, `parts` | none | none for QuranSearch | Add 2 verses |
| MUT-013 | Auto-colour menu (`AutoColorPickerView`) and word linker (`WordLinkerView`), shown with 2+ verses | editor menu | GroupEditor | `parts` | none | MutshabehatTests (AutoColor); WordLinker none | Pick auto-colour |
| MUT-014 | Notes and unote TextEditors | editor | GroupEditor | `groups.note/unote` | none | none | Type |
| MUT-015 | Delete with confirmation alert | editor | GroupEditor | `groups`, `group_deletions` | none | MutshabehatSyncFixesTests | Delete |
| MUT-016 | Cancel / Save (`mutshabehat-group-cancel-button`, `-save-button`) | editor | GroupEditor | `groups` | none | UITests; ids none | Save |
| MUT-017 | Group detail (Personal and Automated) with `VerseDetailCard` | tap card | MutshabehatGroupDetailViews | none | `-open-mutshabehat-group` | UITests | Open |
| MUT-018 | Arabic diff view: parts shared/diff/diff2/diff3/addition/unique, non-colour underline, VoiceOver label | detail | ArabicDiffView, ArabicDiffAlgorithm | none | none | ArabicDiffAccessibilityTests | Compare two verses |
| MUT-019 | SQLite store seeded from bundle, WAL, foreign keys | first use | MutshabehatDatabase | `mutshabehat.sqlite` (tables groups, verses, parts, automated_groups, group_deletions) | none | MutshabehatTests | Fresh install shows seed |
| MUT-020 | Import/export/merge DB | Settings DEBUG / sync | `exportDatabase`, `importDatabase`, `mergeDatabase` | `mutshabehat.sqlite` | DEBUG UI | MutshabehatSyncFixesTests | Export; import |
| MUT-021 | Automated tab JSON import (fileImporter) | DEBUG tab | `importAutomatedJSON` | `automated_groups` | DEBUG | MutshabehatTests (indirect) | Debug build |
| MUT-022 | Live reload on `.mutshabehatDatabaseDidUpdate` | background sync | MutshabehatView | none | none | none | Not confirmed |

Rows: 22

---

## 6. REV — ReviewEditor (DEBUG only, `apps/ios/ReviewEditor`)

All files are `#if DEBUG`; verified absent from Release by `make release-guard` (not run here).

| ID | Feature | UI trigger | Source | State | Flags | Test | Manual verify |
|---|---|---|---|---|---|---|---|
| REV-001 | Entry via Settings "محرر القراءات" (`open-review-editor`) | Settings > Developer | ReviewEditorEntry | none | DEBUG; `fatalError` if bundled DB missing | ReviewEditorUITests testTheEditorRowOpensTheHomeAndAPage | Open |
| REV-002 | Stub server mode | launch | StubReviewServer, StubReviewTransport | memory | `-review-stub` | ReviewEditorUITests | Launch with flag |
| REV-003 | Endpoint `api/mushaf-1441/qiraat-review` on `AppEndpoints.webApp`; device id | all calls | ReviewEndpoint | `qiraat-review-device-id` | DEBUG | ReviewStoreTests | n/a |
| REV-004 | Home: progress bar, continue (`review-continue`), first unreviewed page (`review-next-unreviewed-page`), first flagged page | home | ReviewHomeView | `review:last-page:v1` | DEBUG | ReviewEditorUITests; `review-next-unreviewed-page`: none | Continue |
| REV-005 | Page jump (`review-jump-field`, `review-jump-button`) | home | ReviewHomeView | none | DEBUG | ReviewEditorUITests; ids none | Jump to 300 |
| REV-006 | Surah list | home | ReviewHomeView | none | DEBUG | none | Tap surah |
| REV-007 | Close (`review-close`) with unsaved guard | home / page | ReviewHomeView | none | DEBUG | ReviewEditorUITests; id none | Edit then close |
| REV-008 | Page screen: canvas (`review-page-canvas`), title (`review-page-title`), prev/next (`review-previous-page`, `review-next-page`) | page | ReviewPageScreen | none | DEBUG | ReviewEditorUITests; title/prev/next ids none | Turn |
| REV-009 | Actions: `review-next-unreviewed`, `review-link-next`, flagged page, history (`review-history-button`) | page | ReviewPageScreen | none | DEBUG | ReviewBulkUITests; ids none | Each |
| REV-010 | iPad regular width: 440 pt side panel (`review-side-placeholder`); otherwise sheet | iPad | ReviewPageScreen | none | DEBUG | ReviewEditorUITests iPad | iPad |
| REV-011 | Page canvas tint: reviewed green, unreviewed orange, flagged red; tap recognizer | page | ReviewPageCanvas | none | DEBUG | ReviewPageCanvasTests | Open |
| REV-012 | Word sheet: steps ١ الأوجه / ٢ المراجع / ٣ التحرير (`review-steps`, `review-sheet-close`, `review-sheet-next`, `review-sheet-word`) | tap word | ReviewWordSheet | none | DEBUG | ReviewEditorUITests; next: none | Step |
| REV-013 | Unsaved indicator / save / approve (`review-unsaved`, `review-save`, `review-approve`) with discard confirmation | sheet | ReviewWordSheet | queue | DEBUG | ReviewDraftFlowTests, ReviewEditorUITests | Edit; save |
| REV-014 | Faces step: swipe approve / flag / delete, context menu apply to all, undo delete, copy from same word, copy from verified | sheet | FacesStepView | queue | DEBUG | ReviewEditingTests, ReviewBulkUITests; face-* ids none | Swipe |
| REV-015 | Edit step | sheet | EditStepView | queue | DEBUG | ReviewEditingTests | Edit text |
| REV-016 | Face builder: hamzah and imalah builders (`review-open-builder`, `review-builder-narrator-*`) | sheet | FaceBuilderView | queue | DEBUG | ReviewEditorUITests testAnImalahFaceIsBuiltWithThePresetAndSaved; hamzah unit: none | Build imalah |
| REV-017 | Reference step: nquran / الشامل picker (`review-reference-source`), `review-add-reference` | sheet | ReferenceStepView | queue | DEBUG | ReviewEditorUITests; add id none | Add reference |
| REV-018 | Same-word view (`review-open-same-word`, `review-same-word-*`, `review-open-verified-same-word`, `review-copy-*`, `review-occurrence-*`) | sheet | SameWordView | queue | DEBUG | ReviewFollowUpTests; ids none | Open |
| REV-019 | Apply to all (`review-open-apply-all-*`, `review-apply-all-close`, `review-apply-selected`) | sheet | ApplyAllView | queue | DEBUG | ReviewBulkTests, ReviewBulkUITests; ids none | Apply |
| REV-020 | Suggestions (`review-apply-suggestion`) | sheet | SuggestionsView | queue | DEBUG | ReviewFollowUpTests | Apply |
| REV-021 | History (`review-history-undo-<txid>`), refreshable | page | ReviewHistoryView | server | DEBUG | ReviewHistoryTests | Undo |
| REV-022 | Stats bars and save status (`review-stats-bar`, `review-save-status`) | page | ReviewStatsBars | none | DEBUG | ReviewStoreTests (indirect) | Watch while saving |
| REV-023 | Reference provider (bundled `ReviewReference` dir) | sheet | ReferenceProvider | bundle | DEBUG | none | n/a |
| REV-024 | Narrator chips | sheet | NarratorChipsView | none | DEBUG | none | n/a |
| REV-025 | Save queue with optimistic rows, retry, undo (ReviewStore, +Bulk, +Editing, +History) | edits | ReviewStore | memory | DEBUG | ReviewStoreTests, ReviewBulkTests, ReviewEditingTests, ReviewHistoryTests | Offline edit; retry |
| REV-026 | Every control has accessibility label | all | ReviewEditor | none | DEBUG | ReviewEditorUITests testEveryReviewControlHasAccessibilityLabel | n/a |
| REV-027 | Bulk results (`review-bulk-result`), category search (`review-category-*`) | bulk | ReviewBulk | queue | DEBUG | ReviewBulkUITests; ids none | Bulk apply |

Rows: 27

---

## 7. Accessibility identifiers with NO direct reference in Tests/UITests (214 ids total in scope; list of unreferenced)

acknowledgements-view, add-mutshabehat-group-button, app-version, auto-hide-footer-toggle, keep-screen-awake-toggle, memo-setting-* , mutoon-empty, mutoon-search-clear, mutoon-symbol-card, mutoon-symbol-text, mutoon-verse-readers-*, mutoon-verse-sheet-sharh-empty, mutshabehat-group-cancel-button, mutshabehat-group-save-button, mutshabehat-group-title-input, open-acknowledgements, open-privacy-policy, open-support, open-qiraat-usul-categories, page-turn-picker, qiraat-card-approve-all, qiraat-card-new-face, qiraat-compare-locus, qiraat-dabt-sakt, qiraat-dabt-tashil, qiraat-data-unavailable, qiraat-filter-close, qiraat-first-use-hint, qiraat-first-use-hint-dismiss, qiraat-hide-usul-toggle, qiraat-legend-tab-*, qiraat-note-edit, qiraat-note-save, qiraat-note-text, qiraat-notes-toggle, qiraat-page-summary-close, qiraat-page-summary-unavailable, qiraat-picker-done, qiraat-reference-mismatch, qiraat-reference-source, qiraat-references-none, qiraat-report-error, qiraat-ruling-group-word, qiraat-sheet-empty-state, qiraat-show-subcategory-toggle, qiraat-side-bar-enable, qiraat-side-bar-unavailable, qiraat-span-heading, qiraat-sync-status, qiraat-usul-toggle-*, qiraat-variant-reader-group, usul-index-close, usul-index-empty, and review-*: add-reference, apply-all-close, apply-selected, apply-suggestion, builder-narrator-*, bulk-result, category-*, category-search, close, copy-back/confirm/preview, face-approve/delete/flag-*, history-button, history-undo-*, jump-button, jump-field, kind, link-next, next-page, next-unreviewed, next-unreviewed-page, occurrence-*, open-apply-all-*, open-builder, open-same-word, open-verified-same-word, page-title, previous-page, reader-*, reading-text, same-word-*, sheet-next, undo-delete.

Caveat: substring check of the id prefix; some may be exercised through labels or helper text.

---

## 8. Row counts

| Area | Rows |
|---|---|
| APP | 17 |
| INT | 8 |
| RDR | 98 |
| QRT | 40 |
| MUT | 22 |
| REV | 27 |
| Total | 212 |

---

## 9. Uncertain / could not confirm

1. Notes/favourites list screen: `QiraatNotesStore` and the word-card editor exist, but no list screen was found in scope. `QiraatNoteEditor` comment mentions a "saved-notes list". Needs confirmation whether a list exists elsewhere.
2. `DeviceID.current(key:)` storage (UserDefaults vs Keychain) at MushafCore/Sources/MushafCore/Review/ReviewAPI.swift:24 was not checked. No Keychain use was confirmed anywhere in scope.
3. Env vars `QIRAAT_SCREENSHOTS`, `QIRAAT_CLOUD_*`, `QIRAAT_FIREBASE_API_KEY` were found by grep but not traced (outside the listed folders).
4. Not read (outside scope): Sources/Shared (Haptics, ChromeContrast, BarGlassMenu, BarMenuRow, FooterMenuModel internals), MushafCore internals (QiraatStore, ReviewAPI), Sources/Memorization, Sources/Reading, Sources/Cloud, Sources/Backup, Sources/Sync. Rows that depend on them (khatma celebration, range pill, memorization toast, account setup, reading DB per account) are marked "Not confirmed".
5. `make release-guard` was not run; the claim that ReviewEditor does not reach Release rests on the all-files `#if DEBUG` wrapping seen in source.
6. Fine-grained internals inferred from comments or partial reads: QiraatReaderPicker internals, UsulIndexView caching, QiraatSearchView index details, Mutshabehat magazine layout details, WordLinkerView and AutoColorPickerView behaviour, ReviewStore queue details, FooterMenuModel exact UI.
7. `-page`, `-open-bookmarks`, `-open-statistics`, `-open-add-session` exist in source but no UI test uses them.
8. Test names under "Test" are from grep hits on type or id; no test was run, so pass/fail status is unknown.
9. No row was added for pinch gestures; none exist in the scoped sources (searched for MagnifyGesture/MagnificationGesture/UIPinchGestureRecognizer by reading and targeted greps, not an exhaustive AST check).


---

## Part B: Feature Inventory B — Qiraat iOS (apps/ios): Reading, Memorization, Cloud, Backup, Sync, Design, Shared, MushafCore

Repo: `~/Projects/qiraat-ios`, app root `apps/ios`, branch `ios/firebase-delta-sync`. Bundle `com.shazlka.qiraat` (target and scheme still named `Mutshabehat`). Read-only audit; nothing in the repo was edited.
All source paths below are relative to `apps/ios/` unless noted. Test paths: `Tests/`, `UITests/`, `MushafCore/Tests/MushafCoreTests/`.
"Cov" = existing automated coverage found by grep (file name, or "none"). "Verify" = one-line manual check.

Legend for build flavour: **R** = ships in Release, **D** = DEBUG only.

---

## 0. Cross-cutting facts

### 0.1 Guest vs signed-in
- Guest: global databases (`QuranReadingDatabase.shared`, default `MemorizationDatabase` URL), iCloud-folder sync (D only), Files-folder backups (R).
- Signed in: per-account dir `Application Support/CloudAccounts/<sha256(issuer|accountID)>/` with its own `mushaf_reading.sqlite` and `mushaf_memorization.sqlite`, excluded from backup, plus `setup-completed` marker. `backupController` is nil when signed in (`guard accountDirectory == nil`). `MushafLibrary.init` selects DBs; `AccountReader` in `MutshabehatApp.swift` is rebuilt on `.id(account.accountID)`.

### 0.2 Sync invariants (must survive the refactor)
| # | Invariant | Where enforced | Test |
|---|---|---|---|
| INV-1 | No `INSERT OR REPLACE` / `REPLACE INTO` on `khatmas` or `memorization_batches` (FK `ON DELETE CASCADE` with `foreign_keys=ON` would delete child rows). Incremental apply = `UPDATE`, then `INSERT` if 0 rows changed. Grep confirmed zero REPLACE statements in Reading/Memorization/Cloud/Backup/Sync/MushafCore; the only `INSERT OR REPLACE` hits are in `Sources/Mutshabehat/MutshabehatDatabase.swift` (groups, group_deletions, automated_groups; outside this inventory). | `Cloud/CloudProgress.swift` `ProgressDataset.applyChanges` | `CloudProgressTests.testIncrementalSQLiteApplyChangesNeverTriggersCascadeDeleteWhenUpdatingKhatmaRows` |
| INV-2 | `applyChanges` asserts per-table row counts equal the target before `COMMIT`; failure rolls back. | `CloudProgress.swift` | `CloudProgressTests` |
| INV-3 | `replace` runs in `BEGIN IMMEDIATE`, deletes children first (reversed table order), then inserts. | `CloudProgress.swift` `ProgressDataset.replace` | `CloudProgressTests` |
| INV-4 | Snapshot columns are fixed by name (`ProgressDataset.columns`), never `SELECT *`; PKs from `primaryKeyColumns`. | `CloudProgress.swift`, `CloudProgressDelta.swift` | `CloudProgressTests` (fingerprint parity with Android) |
| INV-5 | `memorization_events` has AUTOINCREMENT id but is synced logically by `(batch_id, surah, ayah)`; a clear-id DELETE precedes upsert. | `CloudProgress.swift` | `CloudProgressTests` |
| INV-6 | `memorization_meta` syncs only keys `milestones_seen` and `quran_completed_at`. | `CloudProgress.swift` | `CloudProgressTests` |
| INV-7 | HorizontalPanGesture / UIScrollView rule: `gestureRecognizerShouldBegin` returns false while a `UIScrollView` is dragging or decelerating (`hasMovingScrollView`) and requires `abs(vx) > 1.5 * abs(vy)`; `shouldBeRequiredToFailBy` returns `other is UIPanGestureRecognizer && !(other.view is UIScrollView)`; `shouldRecognizeSimultaneouslyWith` returns false; row threshold 75pt, drag clamp ±130. | `Reading/ReadingStatisticsCards.swift` `HorizontalPanGesture.Coordinator` | `ReadingMemorizationFixesTests` (HorizontalPan) |
| INV-8 | Failed memorization migration sets `failedMigration`, blocks all writes, shows `memo-storage-problem`. | `Memorization/MemorizationDatabase.swift` | `ReadingMemorizationFixesTests` |
| INV-9 | Wire blob format `QZD1` magic, max 32 MB decompressed; schemaVersion 2 meta doc; chunkSize 512 KB; maxChunks 32; maxDeltaBytes 768 KB; compactionThreshold 20. | `CloudProgressDelta.swift` `WireCompression`, `FirebaseProgress.swift` | `CloudProgressTests` (delta/V1 fallback); WireCompression direct: none |
| INV-10 | Bookmarks and `reading_metadata` are NOT in the Firebase/Neon snapshot. They travel only via the iCloud-folder merge (D) and backups. | `CloudProgress.swift` dataset definitions | none (by design) |
| INV-11 | Backup never overwrites a healthy set with an emptier one (memorization empty while previous had rows; other stores previous >= 10 rows and now < half). Only manual backup bypasses. | `Backup/BackupService.swift`, `MushafCore/Backup/BackupRegressionGuard.swift` | `BackupServiceTests`, `BackupRegressionGuardTests` |

### 0.3 SQLite databases and migration versions
| DB file | Owner | Version mechanism | Current version | Notes |
|---|---|---|---|---|
| `mushaf.sqlite` (bundled, read-only) | `MushafCore/MushafDatabase` | `meta` table key `schema_version` | `supportedSchemaVersion = 2` (checked at open) | Quran text, pages, search tables `quran_word_search`, `quran_ayah_search` |
| `mushaf_reading.sqlite` | `Reading/QuranReadingDatabase` | No `PRAGMA user_version`. Idempotent `CREATE IF NOT EXISTS`; `ALTER TABLE reading_days ADD seconds_read` if missing; legacy copy `reading_days` to `reading_days_legacy` once, marked by `reading_metadata` key `reading_events_migrated` | n/a (schema is additive) | WAL, `foreign_keys=ON`, NSLock guarded. Tables: `bookmarks` (UNIQUE type,surah,ayah,page), `khatmas`, `khatma_read_ayahs` (FK cascade), `reading_days`, `reading_days_legacy`, `reading_activity_events`, `reading_metadata` (keys `longest_streak`, `completed_khatmas`, `reading_events_migrated`), `reading_deletions` (tombstone kinds `surah`, `ayah`, `bookmark:ayah`, `bookmark:page`) |
| `mushaf_memorization.sqlite` | `Memorization/MemorizationDatabase` | `memorization_meta` key `schema_version` (not `PRAGMA user_version`); `MemorizationMigrations.all` | version 1 (only migration) | Tables: `memorization_ayahs` (status CHECK 1..4, strength 1..5), `memorization_batches`, `memorization_events` (FK cascade), `memorization_goals`, `memorization_meta` (keys `schema_version`, `device_id`, `current_from`, `current_to`, `milestones_seen`, `quran_completed_at`) + indexes. `foreign_keys=ON` |
| `mutshabehat.sqlite`, `qiraat-notes.sqlite` | outside scope (`Sources/Mutshabehat`, `Sources/Qiraat`) | n/a | n/a | Included in backups/iCloud folder; listed only for completeness |

### 0.4 Release vs DEBUG-only (summary)
| Feature | Flavour | Gate |
|---|---|---|
| Firebase email auth + Firestore progress sync | R | `CloudConfiguration.current` (Info.plist `QiraatFirebaseAPIKey` must start `AIza`) |
| Neon / Better Auth cloud path, Google sign-in button | D | `project.yml` Debug sets `QiraatCloudOrigin`, `QiraatCloudIssuer`, `QiraatCloudClientID`; Release sets none; button shows only when `!usesFirebase` |
| iCloud-folder sync (auto-sync, push, debounced push, Mushaf_Qiraat discovery, settings section) | D | `AppFeatures.iCloudSyncEnabled = true` only in DEBUG |
| Files-folder bookmark honoured for backups | R | `resolveSyncFolder` returns `bookmarkedFolder` first |
| `syncDirectlyFromWeb` (`/api/groups/export?format=json`) | D | `#if DEBUG` |
| `LiveSyncRoute.reviewRoutes` (`api/mushaf-1441/qiraat`, `/mutoon`) | D | `#if DEBUG` |
| MushafCore `Review/*` and part of `WordContextIndex` | D | `#if DEBUG`, guarded by `make release-guard` (`scripts/release_guard.py`) |
| Launch hooks `-reading-fresh`, `-open-add-session`, `-memorization-seed demo\|empty\|complete`, `-memorization-banner-mark`, `-memorization-ayah-marker`, `-backup-folder none\|temp` | D | `Shared/LaunchHooks.swift`, `MemorizationSeed` |
| Env `QIRAAT_TEST_ISOLATION=1` (CloudAccount skips keychain load; iCloud folder returns nil), `QIRAAT_UI_TEST_NO_ANIMATIONS` | D/test | env |

### 0.5 Background tasks and timers
| ID | Timer / task | Interval | Source | Purpose |
|---|---|---|---|---|
| TMR-1 | `periodicTickTimer` | 1.0 s | `Reading/ReadingTracker.swift` | Proportional dwell credit by ayat order |
| TMR-2 | `fullCompletionTimer` (one-shot) | 30 s | `ReadingTracker.swift` | Full-page credit |
| TMR-3 | Reading push debounce | 1.5 s (push), 10 s coalesced debounced read | `ReadingTracker` via `ReadingSyncing` | Cloud sync after reads |
| TMR-4 | `scheduleSync` debounce | 2.0 s default, 1.5 s memorization | `Cloud/CloudAccount.swift` | Cloud push |
| TMR-5 | `liveSyncInterval` loop in `ReaderView .task(id: scenePhase)` | 5 s Neon; Firebase backs off 30/60/120 s via `consecutiveNoChangePolls` | `CloudAccount.swift`, `ReaderView` | Poll for remote changes |
| TMR-6 | `syncOnScreenAppear` | when >= 10 s since last sync | `CloudAccount.swift` | Statistics / Memorization screen appear |
| TMR-7 | `flushPendingSync` UIKit background task `QiraatFirebaseFlush` | until flush done | `CloudAccount.swift` | Push on backgrounding |
| TMR-8 | Memorization toast auto-dismiss | 8 s, 60 s with VoiceOver/Switch Control | `Memorization/UndoToast.swift` / toast | Undo window |
| TMR-9 | iCloud debounced reading push | 3 s (`Task.sleep 3_000_000_000`) | `Sync/ICloudDatabaseSyncService.swift` | D only |
| TMR-10 | `BackupController` debounce after data change | 30 s | `Backup/BackupController.swift` | Auto backup |
| TMR-11 | Backup on scene background (UIKit background task `memorization-backup`) | immediate | `BackupController` | Backup flush |
| TMR-12 | Backup launch check | if last success older than 1 day | `BackupController` | Catch-up backup |
| TMR-13 | `SearchDebounce` Debouncer | 250 ms | `Shared/SearchDebounce.swift` | Search typing |
| TMR-14 | Reading flush cap | per-flush seconds capped at 300; dwell < 1 s ignored | `ReadingTracker` | Sanity limits |
| TMR-15 | `Motion.stateChange` | 220 ms | `Design/Motion.swift` | Animation timing |

### 0.6 Notifications (NotificationCenter, no user-facing push/local notifications found)
`mutshabehatDatabaseDidUpdate`, `qiraatDatabaseDidUpdate`, `readingDatabaseDidUpdate`, `iCloudSyncStatusDidChange` (all in `Sync/ICloudDatabaseSyncService.swift`). No `UNUserNotificationCenter` usage seen in scope (uncertain list item U-9).

### 0.7 Undo flows
| ID | Undo | Source | Test |
|---|---|---|---|
| UNDO-1 | Memorization batch undo: restores prior rows, recorded as its own batch (`BatchKind.undo`), blocked by newer overlapping batches unless forced; UI warns about newer changes | `MushafCore/Memorization/*Apply*`, `Memorization/HistoryView.swift`, `UndoToast` | `MemorizationApplyUndoTests`, UITests (undo, history) |
| UNDO-2 | Memorization toast "Undo" button after update/review | `Memorization/UndoToast*` | UITests Memorization undo |
| UNDO-3 | Day-detail editor "undo removals" before save | `Reading/ReadingDayDetailView.swift` | `ReadingTests` (dayDetail/applyDayEdits) |
| UNDO-4 | Restore creates safety copies (first + newest two kept) enabling manual rollback | `Backup/StoreMaintenanceGate.swift` `SafetyCopyRetention`, `RestoreService` | `BackupSyncFixesTests` |
| UNDO-5 | Backup `history/<timestamp>/` sets (14 days) as rollback points | `RetentionPlanner` | `RetentionPlannerTests` |

---

## 1. Reading and khatma (RDG)

| ID | Feature | Trigger (screen > control) | Source (file : types/functions) | Persisted state | Network | Cov | Verify |
|---|---|---|---|---|---|---|---|
| RDG-001 | Reading DB with WAL, FK, lock, schema creation | App launch (automatic) | `Reading/QuranReadingDatabase.swift` (`schemaSQL`, `shared`) | `mushaf_reading.sqlite` (see 0.3) | none | `ReadingTests`, `ReadingDatabaseTransferTests` | Launch app, confirm tables via sqlite inspect |
| RDG-002 | Reading DB legacy migration (`reading_days` to `reading_days_legacy`, `seconds_read` column) | Launch with old DB | `QuranReadingDatabase.legacyMigrationSQL` | `reading_metadata.reading_events_migrated` | none | `DataLayerFixesTests` | Open old DB copy, check key set |
| RDG-003 | Dwell-time page credit (30 s full, proportional by ayat order, 1 s tick) | Reader > stay on a page | `ReadingTracker.swift` (`periodicTickTimer`, `fullCompletionTimer`) | `khatma_read_ayahs`, `reading_activity_events`, `reading_days` | cloud push via `ReadingSyncing` | `ReadingTests` (dwell, resume timing) | Stay 30 s on a page, see ayat counted |
| RDG-004 | Ignore dwell under 1 s, cap 300 s per flush, resume current page when app becomes active | Reader > backgrounding/foregrounding | `ReadingTracker.resumeCurrentPage` | same | none | `ReadingTests` (resume timing) | Background app 1 min, return, verify no spike over cap |
| RDG-005 | Keep screen awake while reading | Reader Settings > keep awake toggle | `ReadingTracker`, `ReaderSettingsView` | UserDefaults `mushaf:keepScreenAwake` (default true) | none | `ReadingTests` (screen-awake) | Toggle and observe auto-lock |
| RDG-006 | Khatma tracking (current khatma, read ayat set) | Reader (auto); Statistics > summary card | `QuranReadingDatabase+Khatma.swift`, `QuranReadingModels.swift` | `khatmas`, `khatma_read_ayahs` | cloud dataset `.khatma` | `ReadingTests` | Read pages, see percentage rise |
| RDG-007 | Auto-complete khatma at >= 6236 ayat; celebration; new khatma starts | Reader/Statistics (auto) | `ReadingTracker`, `KhatmaCelebrationView.swift` | `khatmas`, `reading_metadata.completed_khatmas` | cloud | `ReadingTests` (khatma); celebration UI: none | Seed to 6235, read last ayah, celebration appears |
| RDG-008 | Mark surah completed via swipe on row | Statistics > surah progress row > swipe | `ReadingStatisticsCards.swift` (`SwipeableSurahProgressRow`, `HorizontalPanGesture`), `ReadingTracker.markSurahCompleted` | `khatma_read_ayahs`, tombstones | cloud | `ReadingTests` (markSurahCompleted); row UI: none | Swipe a row past 75 pt, surah turns complete |
| RDG-009 | Swipe-gesture isolation from UIScrollView (INV-7) | Statistics list scroll vs row swipe | `HorizontalPanGesture.Coordinator` | none | none | `ReadingMemorizationFixesTests` | Scroll vertically over rows, no accidental swipe |
| RDG-010 | Reading tombstones for deletions | Day-detail delete, un-complete surah | `QuranReadingDatabase+Merge.swift`, `reading_deletions` | `reading_deletions` | cloud | `ReadingDatabaseTransferTests`, `DataLayerFixesTests` | Delete a session, sync second device, stays deleted |
| RDG-011 | Manual reading session by ayah range | Statistics > Add session (+) > range mode ayah | `AddReadingSessionView.swift` (`RangeMode`), `ReadingTracker` manual APIs | `reading_days`, `reading_activity_events`, `khatma_read_ayahs` | cloud | `ReadingTests` (manual sessions) | Add session and check day total |
| RDG-012 | Manual reading session by page range | same, page mode | `AddReadingSessionView.swift` | same | cloud | `ReadingTests` | Add pages 1-3, verify ayat |
| RDG-013 | Session date picker, duration, "from memory" toggle | Add session sheet | `AddReadingSessionView.swift` | `reading_activity_events` | cloud | none (UI) | Set past date, duration, toggle, save |
| RDG-014 | Day detail: list sessions/surahs/legacy, delete, add readings, "undo removals" before save, save and sync | Statistics > tap day (weekly strip/history card) | `ReadingDayDetailView.swift`, `ReadingTracker.applyDayEdits` | same + tombstones | cloud | `ReadingTests` (dayDetail/applyDayEdits); view: none | Remove then undo removals, save |
| RDG-015 | Streaks: current, longest, total days | Statistics > streak cards | `ReadingStatisticsCards.swift` (`WeeklyStreakTrackerCard`), `DailyReadingProgress.swift` | `reading_metadata.longest_streak` | none | `ReadingTests` (streaks) | Read on consecutive days |
| RDG-016 | Weekly strip tracker | Statistics > weekly card | `WeeklyStreakTrackerCard` | none | none | none | Visual check of 7 days |
| RDG-017 | Daily history card | Statistics > history | `DailyReadingHistoryCard`, `DailyReadingProgress.swift` | none | none | none | Tap a day opens detail |
| RDG-018 | Progress chart: metric (ayahs/pages/juz) and range (7/14/30) | Statistics > chart menu | `DailyReadingProgressChartCard.swift` | UserDefaults `reading.chart.metric`, `reading.chart.range` | none | `ReadingTests` (chart metric/range); view: none | Switch metric and range, relaunch, selection persists |
| RDG-019 | Continue reading banner | Statistics top | `ContinueReadingBanner` | `mushaf1441:last-page:v1` (via ReadingPosition) | none | none | Tap banner jumps to last page |
| RDG-020 | Khatma summary card | Statistics top | `KhatmaSummaryCard` | none | none | none | Check percentage matches |
| RDG-021 | Bookmarks (ayah and page): add from reader long-press, list, search with Arabic-Indic digits, filter, swipe delete | Reader > long press; Reader menu > Bookmarks sheet; Reader Settings > Bookmarks | `BookmarksView.swift`, `QuranReadingDatabase+Bookmarks.swift`, `ReadingTracker` bookmarks cache | `bookmarks`, tombstones `bookmark:ayah`, `bookmark:page` | none (not in cloud snapshot, INV-10) | `ReadingTests` (bookmarks), `ReadingMemorizationFixesTests` (bookmark conflict); view: none | Add, search "٥", delete |
| RDG-022 | Reading statistics entry points | Reader Settings > Reading Statistics; Reader > statistics sheet | `ReadingStatisticsView.swift`, `ReaderSettingsView` | none | none | none | Open from both |
| RDG-023 | Reading DB export/import (transfer) used by backup/iCloud | Backup restore, iCloud merge | `QuranReadingDatabase+Merge.swift` `importDatabase` | file replace + merge | none | `ReadingDatabaseTransferTests` | Restore backup, counts match |
| RDG-024 | Cloud hook: `ReadingSyncing` protocol (`NoReadingSync` default) | Every reading write | `ReadingTracker.swift`, `MushafLibrary` (`cloudReadingSync`) | none | via CloudAccount | `ReadingCloudSyncTests` | Read while signed in, cloud revision bumps |
| RDG-025 | Debug fresh DB `-reading-fresh` (temp DB) | Launch arg (D) | `QuranReadingDatabase` | temp file | none | UITests | Launch with flag, empty stats |
| RDG-026 | Debug `-open-add-session` | Launch arg (D) | `LaunchHooks` | none | none | UITests | Sheet auto-opens |

---

## 2. Memorization (MEM)

| ID | Feature | Trigger | Source | Persisted state | Network | Cov | Verify |
|---|---|---|---|---|---|---|---|
| MEM-001 | Memorization DB creation + migration v1 | Launch | `Memorization/MemorizationDatabase.swift`, `MemorizationMigrations.all` | `mushaf_memorization.sqlite`, `memorization_meta.schema_version` | none | `MemorizationDatabaseTests`, `MemorizationStoreTests` | Fresh install opens dashboard |
| MEM-002 | Failed-migration lock: writes blocked, `memo-storage-problem` banner | Corrupt/newer DB | `MemorizationDatabase.failedMigration` | none | none | `ReadingMemorizationFixesTests`; UI id: none | Use a v99 DB, confirm banner |
| MEM-003 | Status model (mastered=1, memorizedWithErrors=2, needsMushaf=3, notMemorized=4), strength 1..5 | everywhere | `MushafCore/Memorization/*` | `memorization_ayahs` | none | `MemorizationCoreTests` | Set each status |
| MEM-004 | Dashboard (Memorization home) | Reader > Memorization | `Memorization/MemorizationView.swift`, `MemorizationDashboard*` | reads DB | none | UITests Memorization* | Open, see totals |
| MEM-005 | Update sheet, modes surah/ayat/pages/juz/custom | Dashboard > Update | `Memorization/UpdateSheet*` | writes batch | cloud `.memorization` | UITests (update) | Mark a surah mastered |
| MEM-006 | Custom selection parser (e.g. «البقرة 255», «صفحة 42», «الجزء 30», digits in all scripts) | Update sheet > custom/target field | `MushafCore/Memorization/SelectionParser` | none | none | `SelectionParserTests` | Type each sample |
| MEM-007 | Status buttons, learning flag, "set current range" | Update sheet | `UpdateSheet*` | `memorization_ayahs`, `memorization_meta.current_from/current_to` | cloud | UITests | Apply with learning on |
| MEM-008 | Confirmation for big updates (>= 30 ayat or whole surah) | Update sheet apply | `MemorizationPolicy` | none | none | `MemorizationPolicyTests` | Select 31 ayat, confirm prompt |
| MEM-009 | Atomic batch apply with event log | Any write | `MemorizationDatabase.apply(plan)`, `memorization_batches`, `memorization_events` | batches/events | cloud | `MemorizationApplyUndoTests` | Kill app mid-write: no partial |
| MEM-010 | Undo of a batch (UNDO-1) | History > Undo; toast > Undo | see 0.7 | `memorization_batches` (kind undo) | cloud | `MemorizationApplyUndoTests`, UITests | Undo an update, rows restored |
| MEM-011 | Review sheet with ReviewResult excellent/good/mistakes/forgot, spaced-interval ladder [1,3,7,14,30,60] days, forgot=1 d, mistakes=2 d | Dashboard > Review / due list | `Memorization/ReviewSheet*`, `MemorizationPolicy` | `memorization_ayahs.strength`, `due` fields | cloud | `DueReviewTests`, UITests (review) | Review as forgot, due tomorrow |
| MEM-012 | Weighted progress (weights 1.0/0.75/0.4/0) | Dashboard | `MemorizationPolicy`, `ProgressSummary` | none | none | `MemorizationPolicyTests` | Compare % with hand calc |
| MEM-013 | Due-for-review list/filter | Ayah list > due filter | `AyahListQuery` | none | none | `AyahListQueryTests`, `DueReviewTests`, UITests (due) | Filter shows due ayat |
| MEM-014 | Surah list: sort and filter | Dashboard > Surahs (route `surahList`) | `SurahListView`, `SurahListQuery` | none | none | `SurahListQueryTests`, UITests | Sort by progress |
| MEM-015 | Surah detail with runs strip (AyahRun) | Surah list > surah (route `surahDetail`) | `SurahDetailView`, `AyahRun` | none | none | UITests | Open a mixed-status surah |
| MEM-016 | Page grid + legend | Dashboard > pages (route `pageGrid`) | `PageGridView`, `PageSheet` | none | none | UITests (page grid/cell) | Tap page 42 |
| MEM-017 | PageSheet (page-level mark) | Page grid > cell | `PageSheet` | writes batch | cloud | UITests | Mark a page |
| MEM-018 | AyahSheet from reader long-press (status, bookmarks, range mode) | Reader > long press ayah | `AyahSheet` | writes | cloud | none (UI) | Long-press, change status |
| MEM-019 | Ayah status list with filters incl. due/learning (route `ayahList(AyahFilter)`) | Dashboard > counts | `AyahListView` | none | none | `AyahListQueryTests`; `memo-ayah-learning` UI: none | Open each filter |
| MEM-020 | Goals: ayatPerDay, pageEquivalentsPerWeek, completeSurah, completeJuz, completeQuranBy | Dashboard > Goals | `GoalsSection`, `GoalKind` | `memorization_goals` | cloud | UITests (goals) | Create each goal type |
| MEM-021 | Progress chart + ProgressRange (7d/30d/3m/6m/year/all) | Dashboard > chart | `HistoryAnalytics`, `ProgressChart` | none | none | UITests (chart), `MemorizationHistorySummaryTests` | Switch ranges |
| MEM-022 | Memorization streak | Dashboard | `StreakCalculator` | none | none | UITests (streak), core tests | Practice consecutive days |
| MEM-023 | Suggestion card (what to do next) | Dashboard | `SuggestionEngine` | none | none | UITests (suggestion), `SuggestionEngineTests` | Check suggestion changes after review |
| MEM-024 | History list with undo and newer-changes warning (route `history`) | Dashboard > History | `HistoryView` | reads batches | none | UITests (history); view unit: none | Undo older batch, warning shown |
| MEM-025 | Milestones 25/50/75/100% with celebration + success haptic | Auto after update | `MemorizationPolicy` milestone logic, `Haptics` | `memorization_meta.milestones_seen`, `quran_completed_at` | cloud (those 2 keys) | UITests (milestone, completed) | Cross 25% |
| MEM-026 | Memorization toast with Undo (8 s / 60 s accessibility) | After write | `UndoToast` | none | none | UITests; unit: none | With VoiceOver on, toast stays 60 s |
| MEM-027 | Banner mark in reader (setting) | Memorization settings | `MemorizationSettings` | UserDefaults `memorization:show-banner-mark:v1` (default true) | none | UITests (banner mark) | Toggle and view reader banner |
| MEM-028 | Ayah marker in reader (setting) | Memorization settings | same | UserDefaults `memorization:show-ayah-marker:v1` (default false) | none | none | Toggle and view marker |
| MEM-029 | Search inside memorization (`memo-search`) | Dashboard > search | `MemorizationView` | none | none | UITests (memo-search) | Search a surah name |
| MEM-030 | Export/import JSON (merge or replace) | Memorization > Backup settings > Export/Import (ids `memo-export-json`, `memo-import-json`, `memo-import-merge`, `memo-import-replace`) | `MemorizationDatabase+Transfer.swift`, `MemorizationExport/Merge`, `BackupSettingsView` | file | none | `MemorizationStoreTests`; UI: none | Export, wipe, import |
| MEM-031 | replaceAll unreadable-row guard | Import replace | `MemorizationDatabase+Transfer.swift` | none | none | `MemorizationStoreTests` | Import malformed JSON, no data lost |
| MEM-032 | Theme + contrast tokens | Everywhere in memo UI | `Memorization/MemorizationTheme.swift` | none | none | `MemorizationThemeTests`, `MemorizationThemeContrastTests` | Check dark mode |
| MEM-033 | Navigation routes surahList, surahDetail, pageGrid, ayahList, history, backup | Navigation | `MemorizationView` | none | none | UITests | Walk each route |
| MEM-034 | Entry from reader | Reader > Memorization | `ReaderView` | none | none | UITests | Open |
| MEM-035 | Cloud sync after memorization writes (1.5 s debounce); sync on screen appear | automatic | `CloudAccount` | baselines | Firebase/Neon | `CloudProgressTests` | Mark ayat, second device sees it |
| MEM-036 | Debug seed `-memorization-seed demo\|empty\|complete` | Launch arg (D) | `MemorizationSeed` | DB | none | UITests | Launch with flag |

---

## 3. Cloud, account and sync (CLD)

Endpoints (no secrets):
- Firebase Auth: `identitytoolkit.googleapis.com/v1/accounts:signUp`, `accounts:signInWithPassword`, `accounts:sendOobCode` (verify and reset); `securetoken.googleapis.com/v1/token` (refresh).
- Firestore: `firestore.googleapis.com/v1/projects/qiraat-mobile-sync/databases/(default)/documents` with `:commit`; docs `users/{uid}/progress/{khatma|memorization|meta}`, `deltas/{rev}`, `uploads/{id}/chunks/NN`. Auth domain `https://qiraat-mobile-sync.firebaseapp.com`.
- Neon/Better Auth (D): `/sign-in/email`, `/sign-up/email`, `/oauth2/authorize`, `/oauth2/continue`, `/oauth2/consent`, `/oauth2/token`, `/oauth2/revoke`; origin routes `v1/account`, `v1/progress/{dataset}?known=N` (GET/PUT), `auth/mobile-callback`.

| ID | Feature | Trigger | Source | Persisted state | Network | Cov | Verify |
|---|---|---|---|---|---|---|---|
| CLD-001 | Cloud configuration from Info.plist (`QiraatFirebaseAPIKey` must start `AIza`, `QiraatCloudOrigin`, `QiraatCloudIssuer`, `QiraatCloudClientID`) | Launch | `Cloud/CloudAccount.swift` `CloudConfiguration.current`, `project.yml` | Info.plist | none | `CloudAuthTests` | Inspect built Info.plist per config |
| CLD-002 | Email sign-up (Firebase) | Account sheet > cloud-mode toggle > cloud-submit | `Cloud/FirebaseEmailAuth.swift`, `CloudAccountView.swift` | Keychain session | identitytoolkit signUp | `CloudAuthTests` (error mapping only) | Create test account on Firebase |
| CLD-003 | Email sign-in (Firebase) | Account sheet > cloud-submit | `FirebaseEmailAuth.swift` | Keychain | signInWithPassword | `CloudAuthTests` (mapping) | Sign in |
| CLD-004 | Token refresh (coalesced, single in flight) | automatic | `FirebaseEmailAuth.swift`, `CloudAccount` | Keychain | securetoken v1/token | `CloudAuthTests` (refresh coalescing) | Expire token, sync still works |
| CLD-005 | Send email verification | Account sheet > send verification | `FirebaseEmailAuth.swift` | none | accounts:sendOobCode (VERIFY_EMAIL) | none | Tap, receive email |
| CLD-006 | Password recovery | Sign-in > cloud-recovery | same | none | accounts:sendOobCode (PASSWORD_RESET) | none | Tap, receive email |
| CLD-007 | Firebase error to Arabic/localised message map | any auth failure | `FirebaseEmailAuth.swift` | none | none | `CloudAuthTests` | Wrong password message |
| CLD-008 | Neon Better Auth PKCE flow, email sign-in/up | D: account sheet | `Cloud/CloudAuthClient.swift` | Keychain | /sign-in/email, /sign-up/email, /oauth2/* | `CloudAuthTests` | D build only |
| CLD-009 | Google sign-in (ASWebAuthenticationSession, scheme `com.shazlka.qiraat`) | D: account sheet > cloud-google (visible only when `!usesFirebase`) | `CloudAuthClient.swift`, `CloudAccountView` | Keychain | /oauth2/authorize, /continue, /consent, /token | `CloudAuthTests` (flow) | D build only |
| CLD-010 | Token revoke on sign out (Neon) | Sign out | `CloudAuthClient` | clear Keychain | /oauth2/revoke | `CloudAuthTests` | Sign out |
| CLD-011 | Keychain session store (service `com.shazlka.qiraat.cloud`, account `session`, `kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly`, JSON: accountID, accessToken, refreshToken, expiry, issuer, email, name) | automatic | `CloudAccount.swift` | Keychain | none | none directly | Reinstall: session gone (this-device-only) |
| CLD-012 | Account form UI (ids `cloud-email`, `cloud-password`, `cloud-submit`, `cloud-google`, `cloud-mode`, `cloud-recovery`, `cloud-name`, `cloud-email-shown`) | Settings > Account | `CloudAccountView.swift` | none | none | none | Walk through |
| CLD-013 | Per-account local directory and setup marker | After sign-in | `CloudAccount.swift`, `MushafLibrary.init` | `CloudAccounts/<hash>/`, `setup-completed` | none | none | Sign in, check directory |
| CLD-014 | Setup step "متابعة" (finishSetup) | After first sign-in | `CloudAccountView`, `CloudAccount.finishSetup` | marker file | initial sync | none | Complete setup |
| CLD-015 | Import guest progress into empty account (`importGuest`, "copy guest progress") | Account form | `CloudAccount.importGuest` | account DBs | cloud push | none | Guest data appears after import |
| CLD-016 | Sign out (returns to guest DBs) | Account form | `CloudAccount` | clears Keychain | revoke (Neon) | none | Verify guest data back |
| CLD-017 | Sync now (manual) | Account form | `CloudAccount.syncNow` | baselines, caches | Firestore | none | Tap, status updates |
| CLD-018 | Read fast path (`readMeta` + `databaseStamp` FNV of file size/mtime for DB and -wal) | each sync | `CloudAccount.swift` | none | Firestore meta GET | none | No-change sync does 1 read |
| CLD-019 | 3-way merge for khatma and memorization (`mergeKhatma`, `mergeMemorization`, `alignNewKhatmaIDs`) | each sync | `Cloud/CloudProgressDelta.swift` | baselines `<dataset>-baseline.json` {revision, fingerprint}, cache `<dataset>-snapshot.bin` | Firestore | `CloudProgressTests` | Edit on 2 devices, both merged |
| CLD-020 | Delta diff/apply/validate/hashMatches | each push | `CloudProgressDelta.swift` | `deltas/{rev}` | Firestore commit | `CloudProgressTests` | Observe deltas |
| CLD-021 | Chunked upload (512 KB x up to 32; delta <= 768 KB; compaction at 20) | large pushes | `Cloud/FirebaseProgress.swift` | `uploads/{id}/chunks/NN` | Firestore commit | `CloudProgressTests` | Large DB sync |
| CLD-022 | V2 to V1 fallback when rules deny V2 (`allowV2Writes`) | permission-denied | `FirebaseProgress.swift` | none | Firestore | `CloudProgressTests` (V1 fallback) | Rules without V2 |
| CLD-023 | Wire compression "QZD1" (32 MB cap) | all payloads | `WireCompression` | none | none | none direct | Corrupt blob rejected |
| CLD-024 | Canonical fingerprint (SHA256 of canonical JSON), Android-parity | each sync | `CloudProgress.swift` | baseline | none | `CloudProgressTests` (vs Android) | Compare fingerprints |
| CLD-025 | Dataset capture/replace/applyChanges (INV-1..6) | each sync | `CloudProgress.swift`, `QuranReadingDatabase.cloudSnapshot`, `MemorizationDatabase.cloudSnapshot` | DBs | none | `CloudProgressTests`, `DataLayerFixesTests` | Round trip |
| CLD-026 | Retry once on `CloudError.changed` | each sync | `CloudAccount.syncDataset` | none | Firestore | none | Concurrent write |
| CLD-027 | Manual conflict UI (device vs cloud) | Account form | `CloudAccountView` | none | none | none | Mostly unreachable (U-3) |
| CLD-028 | Debounced `scheduleSync` (2.0 s; 1.5 s memorization) | after writes | `CloudAccount` | none | Firestore | none | Edit then watch push |
| CLD-029 | `flushPendingSync` on background (UIKit task `QiraatFirebaseFlush`) | scene background | `CloudAccount` | none | Firestore | none | Edit then background immediately |
| CLD-030 | `syncOnScreenAppear` (>= 10 s) | Statistics / Memorization appear | `CloudAccount` | none | Firestore | none | Open screen after delay |
| CLD-031 | Live polling loop (5 s Neon; 30/60/120 s Firebase backoff) | Reader visible, `.task(id: scenePhase)` | `CloudAccount.liveSyncInterval`, `ReaderView` | none | Firestore meta | none | Edit on device B, device A updates |
| CLD-032 | Reading pushes: 1.5 s; debounced reads 10 s | ReadingTracker | `ReadingTracker` + `CloudAccount` | none | Firestore | `ReadingCloudSyncTests` | Read, watch revision |
| CLD-033 | Test isolation (`QIRAAT_TEST_ISOLATION=1`) | tests | `CloudAccount` | none | none | UITests/unit | Run tests |
| CLD-034 | Backup excluded for account dirs | account mode | `MushafLibrary` | resource value isExcludedFromBackup | none | none | Check xattr |

---

## 4. Backup and restore (BAK) and iCloud-folder sync (also reported under BAK)

| ID | Feature | Trigger | Source | Persisted state | Network | Cov | Verify |
|---|---|---|---|---|---|---|---|
| BAK-001 | Choose backup folder (Files picker, security-scoped bookmark) | Memorization > Backup > `memo-backup-choose-folder` | `Backup/BackupFolder.swift`, `BackupSettingsView`, `ICloudDatabaseSyncService.setCustomFolder` | UserDefaults `icloud:sync:folder_bookmark` | none | `BackupSyncFixesTests` (lease); view: none | Pick folder, relaunch, still set |
| BAK-002 | Backup layout `Backups/latest`, `history/<timestamp>/`, `shared/qiraat-<hash>.qiraatdata`, `manifest.json` (SHA256 per file, formatVersion 1) | Backup now/auto | `Backup/BackupService.swift`, `MushafCore/Backup/BackupManifest` | folder files | none | `BackupServiceTests`, `BackupManifestTests` | Inspect folder |
| BAK-003 | Files in a set: `memorization.json`, `memorization.sqlite`, `reading.sqlite`, `mutshabehat.sqlite`, `qiraat-notes.sqlite` | Backup | `BackupService` (`BackupWorker`) | same | none | `BackupServiceTests` | Inspect |
| BAK-004 | Online-backup snapshot of live SQLite | Backup | `MushafCore/Backup/SQLiteSnapshot` | temp file | none | `SQLiteSnapshotTests` | Backup while writing |
| BAK-005 | Staging `.staging-<UUID>`, verify, then `replaceItemAt` latest under NSFileCoordinator | Backup | `BackupService` | folder | none | `BackupServiceTests` | Kill mid-backup: latest intact |
| BAK-006 | Retention: newest set per day, 14 days | After backup | `MushafCore/Backup/RetentionPlanner` | history dirs | none | `RetentionPlannerTests` | Run over 15 days |
| BAK-007 | Regression guards (INV-11) | Auto backup | `BackupService`, `BackupRegressionGuard` | none | none | `BackupServiceTests`, `BackupRegressionGuardTests` | Empty DB, auto backup skipped |
| BAK-008 | Manual "Back up now" (`memo-backup-now`) bypasses guards | Backup settings | `BackupController` | `backup:last-success:v1` | none | UITests (backup) | Tap |
| BAK-009 | Auto backup: 30 s debounce after data change | data change | `BackupController` | same | none | none | Edit, wait 30 s |
| BAK-010 | Backup on scene background (UIKit task `memorization-backup`) | background | `BackupController` | same | none | none | Edit, background |
| BAK-011 | Launch catch-up if last success > 1 day | launch | `BackupController` | same | none | none | Set old date, relaunch |
| BAK-012 | Needs-attention banner (no folder, or last success > 7 days) | Memorization/Backup UI | `BackupController.needsAttention`, `BackupRuntime` | `backup:last-success:v1` | none | none | Unset folder, banner |
| BAK-013 | Backups only in guest mode (`backupController` nil when signed in) | sign-in | `MushafLibrary` | none | none | none | Sign in, backup UI absent |
| BAK-014 | Restore preview with hash verification | Backup > Restore (`memo-restore-*`) | `Backup/RestoreService.swift` | none | none | `RestoreServiceTests`, UITests (restore) | Preview shows counts |
| BAK-015 | Per-store restore (memorization merge-or-replace; reading/mutshabehat/notes `importDatabase`; qiraat install) | Restore | `RestoreService` | DBs | none | `RestoreServiceTests` | Restore each store |
| BAK-016 | Safety copies in `Application Support/BackupSafetyCopies` (first + newest two) | before restore | `StoreMaintenanceGate.swift` `SafetyCopyRetention` | files | none | `BackupSyncFixesTests` | Restore thrice |
| BAK-017 | `StoreMaintenanceGate` serialises backup and restore | always | `StoreMaintenanceGate` | none | none | `BackupSyncFixesTests` | Concurrent trigger |
| BAK-018 | `ManifestNameGuard` blocks path traversal; refuses `.icloud` placeholders; refuses newer format | Restore | `Shared/ManifestNameGuard.swift`, `RestoreService` | none | none | `BackupSyncFixesTests` | Tampered manifest |
| BAK-019 | `-backup-folder none\|temp` | Launch arg (D) | `LaunchHooks` | none | none | UITests | Launch |
| BAK-020 | iCloud-folder sync: manifest.json, `mutshabehat.sqlite` merge by signature, `qiraat.qiraatdata` install, `ReadingDevices/<deviceID>.sqlite` per device, legacy `reading.sqlite`, `Backups/latest/reading.sqlite` fallback | D (auto); R only if Files folder picked | `Sync/ICloudDatabaseSyncService.swift` | `icloud:sync:last_date`, `icloud:sync:auto_enabled` (default true when enabled), `icloud:sync:folder_bookmark`, `icloud:sync:imported:mutshabehat`, `icloud:sync:imported:qiraat`, `reading:sync:device-id:v1` | none | `ICloudSyncInjectionTests`, `BackupSyncFixesTests` | D build: edit on A, folder updates |
| BAK-021 | Placeholder handling `.name.icloud` -> `startDownloadingUbiquitousItem` | D | `ICloudDatabaseSyncService` | none | none | `BackupSyncFixesTests` | Evicted file downloads |
| BAK-022 | Scoped folder lease balancing start/stopAccessingSecurityScopedResource | any folder access | `Sync/ScopedFolderLease.swift` | none | none | `BackupSyncFixesTests` | Repeated access, no leak |
| BAK-023 | iCloud sync settings section (toggle, status, choose folder) | Settings (D only) | `Sync/ICloudSyncSettingsView.swift` | defaults above | none | none | D build |
| BAK-024 | Debounced reading push 3 s | reading write (D) | `ICloudDatabaseSyncService` | `ReadingDevices/` | none | none | D |
| BAK-025 | Debug direct web import (`syncDirectlyFromWeb`, `AppEndpoints.groupsExport`) | D | `ICloudDatabaseSyncService` | DB | `/api/groups/export?format=json` on webApp | none | D |
| BAK-026 | Notifications (see 0.6) | DB updates | `ICloudDatabaseSyncService` | none | none | `ICloudSyncInjectionTests` | Observe UI refresh |
| BAK-027 | Release behaviour: autoSync off, push/no-ops, `Mushaf_Qiraat` folder not discovered | Release | `AppFeatures.iCloudSyncEnabled` | none | none | none | Release build: settings section hidden |

---

## 5. Design and Shared UI (DSN)

| ID | Feature | Trigger | Source | Persisted state | Network | Cov | Verify |
|---|---|---|---|---|---|---|---|
| DSN-001 | AdaptiveSurface (Liquid Glass/material; opaque when Reduce Transparency or Increase Contrast) | any card/sheet | `Design/AdaptiveSurface.swift` | none | none | `DesignFixesTests` (AdaptiveSurfacePolicy) | Toggle accessibility settings |
| DSN-002 | AppCard | lists | `Design/AppCard.swift` | none | none | none | Visual |
| DSN-003 | AppColors / AppPalette dynamic light-dark, Qiraat palette | global | `Design/AppColors.swift` | none | none | `MemorizationThemeContrastTests` | Dark mode |
| DSN-004 | AppLocalized (reads `app:language:v1`) | all strings | `Design/AppLocalized.swift` | `app:language:v1` | none | `AppLocalizedTests` | Switch language |
| DSN-005 | ArabicDigits | numbers | `Design/ArabicDigits.swift` | none | none | none | Arabic UI shows Arabic-Indic digits |
| DSN-006 | ColorHex | tokens | `Design/ColorHex.swift` | none | none | none | n/a |
| DSN-007 | FilterChip (44 pt hit) | filters | `Design/FilterChip.swift` | none | none | none | Tap target |
| DSN-008 | MinimumHitTarget | buttons | `Design/MinimumHitTarget.swift` | none | none | none | Accessibility inspector |
| DSN-009 | Motion `withMotion` honouring Reduce Motion; stateChange 220 ms | animations | `Design/Motion.swift` | none | none | none | Reduce Motion on |
| DSN-010 | ScaledFont (Dynamic Type) | text | `Design/ScaledFont.swift` | none | none | none | Larger text |
| DSN-011 | AppLanguage (default Arabic if first preferred language is ar) | launch | `Shared/AppLanguage.swift` | `app:language:v1` | none | `AppLanguageDefaultTests` | Change device language |
| DSN-012 | Theme: system/light/dark/whitePage/blackPage | Reader Settings > theme | `Shared/MushafAppearance.swift`, `MushafColors` | `mushaf1441:theme:v1` | none | `MushafAppearanceTests` | Pick each |
| DSN-013 | BarPopoverMenu | reader toolbar menus | `Shared/BarPopoverMenu.swift` | none | none | none | Open menus |
| DSN-014 | FooterMenuTouch + FooterTouchTracker | reader footer | `Shared/FooterMenuTouch.swift` | none | none | none | Touch/slide footer |
| DSN-015 | ChromeContrast | reader chrome | `Shared/ChromeContrast.swift` | none | none | `ReaderFixesTests` | Dark page |
| DSN-016 | FlowLayout | chips | `Shared/FlowLayout.swift` | none | none | none | Visual |
| DSN-017 | Haptics | milestones, taps | `Shared/Haptics.swift` | none | none | none | Hardware |
| DSN-018 | LaunchHooks (D-only args) | launch | `Shared/LaunchHooks.swift` | none | none | `ReaderFixesTests` | Pass args |
| DSN-019 | ManifestNameGuard | restore | `Shared/ManifestNameGuard.swift` | none | none | `BackupSyncFixesTests` | see BAK-018 |
| DSN-020 | SearchDebounce: Debouncer 250 ms, ChangeGate, KeyedCache | search fields | `Shared/SearchDebounce.swift` | none | none | `ReaderFixesTests` | Type quickly |
| DSN-021 | AppEndpoints: webApp `https://mutshabehat-v2.vercel.app`; `api/public/v1/qiraat?page=`, `/qiraat/versions`, `/mutoon?since=`; D routes `api/mushaf-1441/qiraat`, `/mutoon` | content fetch | `Shared/AppEndpoints.swift`, `LiveSyncRoute` | none | web app | `QiraatLiveSyncTests` | Fetch qiraat page |
| DSN-022 | PublicLiveSyncSession (ephemeral, no cookies) | content fetch | `Shared/AppEndpoints.swift` | none | web app | `QiraatLiveSyncTests` | Inspect config |
| DSN-023 | Privacy manifest (UserDefaults CA92.1, FileTimestamp C617.1 and 3B52.1) | App Store | `PrivacyInfo.xcprivacy` | none | none | none | Archive validation |
| DSN-024 | Keep-awake and other Reader settings live elsewhere (RDG-005) | n/a | n/a | n/a | n/a | n/a | n/a |

---

## 6. MushafCore package (CORE)

| ID | Feature | Source | Persisted/API | Cov | Verify |
|---|---|---|---|---|---|
| CORE-001 | Read-only bundled `mushaf.sqlite`, schema version 2 check (`meta.schema_version`) | `MushafDatabase.swift` | resource | `MushafDatabaseTests` | Open with v1 DB: error |
| CORE-002 | Quran models (surah, ayah, page, word) | `Models/*` | none | core tests | n/a |
| CORE-003 | Navigation: Spread, `clampPage`, ReadingPosition key `mushaf1441:last-page:v1` | `Navigation/*` | UserDefaults | `NavigationTests` | Relaunch returns to page |
| CORE-004 | PageLayout (web-viewer port, spine rules) | `PageLayout*` | none | `PageLayoutTests` | Compare to web |
| CORE-005 | QCFFontStore: per-page woff2 fonts, LRU 12, neighbour prewarm, CoreText token lines | `QCFFontStore.swift` | font cache | `QCFFontStoreTests` | Page flip no tofu |
| CORE-006 | QuranSearch + normaliser (smart/exact/broad) | `QuranSearch*` | none | `QuranSearchTests` | Search "الرحمن" |
| CORE-007 | Advanced Quran search: morphology, query parser, engine, sajdah/surah metadata, muqatta'at | `AdvancedQuran*` | none | `AdvancedQuran*Tests` | Advanced query |
| CORE-008 | Qiraat data: Models, Store, Marks, Presentation, Compare, ReadingForm, PageSummary, PageTint, References, ResolvedPageIndex, Search, WordOrder | `Qiraat/*` | `.qiraatdata` installed | `Qiraat*Tests` | Open a qiraat page |
| CORE-009 | UsulIndex (23 اصول categories) | `UsulIndex.swift` | none | tests | Filter by اصل |
| CORE-010 | WordContextIndex | `WordContextIndex.swift` (partly D) | none | tests | Word sheet |
| CORE-011 | Matn library: Library/Overlay/Sharh/Symbols | `Matn/*` | none | `Matn*Tests` | Open a matn |
| CORE-012 | Storage: SQLiteFile (validate, checkpointTruncate, replaceContents with FK check), SQLiteBinding | `Storage/*` | files | `SQLiteFileTests` | Replace DB |
| CORE-013 | Backup core: SQLiteSnapshot, BackupCoding, BackupHash, BackupManifest (formatVersion 1), BackupRegressionGuard, RetentionPlanner | `Backup/*` | none | per-file tests | see BAK |
| CORE-014 | Memorization domain: statuses, strength, ReviewResult, BatchKind, Policy, SelectionParser, SuggestionEngine, StreakCalculator, GoalKind, HistoryAnalytics, ProgressRange, MemorizationExport/Merge, AyahRun | `Memorization/*` | none | per-file tests | see MEM |
| CORE-015 | Review editor data layer (developer tool) | `Review/*` | D only | tests (D) | `make release-guard` |
| CORE-016 | Package has no UIKit dependency | whole package | none | build | Compile on macOS |

---

## 7. Row counts

RDG 26, MEM 36, CLD 34, BAK 27 (includes iCloud-folder sync), DSN 24 (DSN-024 is a pointer row), CORE 16. Plus INV 11, TMR 15, UNDO 5.

## 8. Uncertain / could not confirm

- U-1: Neon legacy path behaviour in Release (config absent, presumed unreachable).
- U-2: Whether Google sign-in is ever visible in Release (should not be: `!usesFirebase`).
- U-3: Manual conflict UI in `syncDataset` looks mostly unreachable because the 3-way merge absorbs concurrent edits.
- U-4: Exact `mergeKhatma` recompute rules in `CloudProgressDelta.swift` not read line by line.
- U-5: `BarPopoverMenu` call sites and exact usages.
- U-6: UI entry points for Matn/Mutoon/Qiraat features (outside assigned folders); only MushafCore model-level rows documented.
- U-7: Some `PageSheet`/`ReviewView` strings and ids not fully read.
- U-8: `BackupController` doc comment says "over a day old" while `staleAfter` is 7 days (banner); the launch check itself is 1 day.
- U-9: No `UNUserNotificationCenter` use found in scope; assumed none.
- U-10: Exact file names of some Memorization views (e.g. `UpdateSheet*`, `ReviewSheet*`) are approximate where marked with `*`.
- U-11: UITests with no coverage found: memo-import/export, `memo-storage-problem`, `memo-ayah-learning`, day-detail, reading-chart.
