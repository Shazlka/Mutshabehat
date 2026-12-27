# Changelog

## 2026-12-27 -- base version set: `qiraat-baseline-2026-12-27`

- The owner chose this version as the base to return to: iOS 1.0 (6) and Android 0.4.19-parity (20), with the sync fix, recitation, the watch Mushaf and the iPhone Duo two-page layout (PR 42, `10898933`). Docs only; no app code changed. How to return to it: `apps/ios/HANDOFF.md`.

## 2026-12-25 — Recitation practice from المزيد → التسميع

- Choose an ayah on the current page, recite in one or more parts, edit recognition errors and retry. Word alignment flags possible omissions, insertions and substitutions and displays the original Hafs text from the bundled Mushaf. It does not assess vowels, tajwid or alternate readings.
- The system speech activity handles microphone access and Arabic recognition. The app requests offline processing and handles cancellation and unavailable services. The transcript stays in memory in the practice sheet. The system speech service may process audio online. Qiraat stores no recording and writes no practice results to progress or sync.
- `./gradlew testDebugUnitTest assembleDebug` passed all 332 tests with generated assets. On an API 35 emulator, Arabic speech launched but the service was unavailable. Cancellation offered manual input. A temporary speech activity supplied two test transcripts to verify an omitted word, successful retry and clearing on verse change. Live microphone testing is pending.

## 2026-12-25 -- cloud sync: an interrupted upload no longer blocks sync for good (Android)

- Found in a review of Firebase and sync requested by the owner.
- **Stuck sync (iOS and Android).** An upload stores its delta, then commits the manifest. If the connection dropped or the app was closed between the two, the delta stayed in its slot, which the rules never allow to be overwritten. As soon as the person read more, every later upload failed with "تغيّرت البيانات أثناء المزامنة", on every device. Nothing was lost on the phone, but it no longer reached the cloud. Now, when that slot holds a different delta and the cloud is still at the earlier revision, the app publishes a full checkpoint, which does not use the slot, and removes the leftover. If another device commits first, its upload still wins and this one retries.
- **Leftover documents (iOS and Android).** After a checkpoint, only the first 50 old documents were deleted; a large checkpoint plus its deltas can be 51 or more. Now all are deleted, in batches of 50.
- **Overlapping syncs (iOS).** Callers waiting for the same running sync all started together when it ended. They now run one after another. A change scheduled while a sync is running also stays pending, so leaving the app uploads it straight away.
- Files: `FirebaseProgress` (both apps), `CloudAccount.swift`; tests in `FirebaseProgressTest.kt`, `CloudProgressTests.swift`, `CharacterizationCloudSyncTests.swift`. No database or Firestore rules change.
- Tests: On the owner's Mac at cb9a8c6e: Android 329 unit tests, 0 failures, debug and release builds succeed. iOS sync classes 45 tests, 0 failures; all four new tests fail on the old code. Full iOS suite: 546 run, 19 fail, all in `QiraatSyncStatusTests` (18) and `QiraatFilterNameTests` (1), which expect Arabic text but got English; the same 19 fail on `qiraat/base` (6af9454a), so they are not from this change; cause not investigated. iOS Release simulator build succeeds with no warnings.
- Firebase check: the live project answers and refuses signed-out reads (403) at the three paths tried; `firestore.rules` match what both apps write; no Firebase API keys were found in the current tree. Not checked: quotas, the deployed rules text, signed-in access.
- Written by Claude (Opus 5.6, at the owner's request).

## 2026-12-06 -- QUL core Quran reference (docs only)

- Shared reference and verifier added in the repository root (`docs/reference/QUL.md`, `scripts/qul/`). Nothing in the Android app changed; the verifier reads the shared word fixtures that the mobile apps are built from. Licence of QUL data is not yet confirmed: ship none of it in a build.

## 2026-12-05 — 0.4.18-parity (19): khatma sync failing on Android

- Cause: uploads from a phone with the older deletion-records table (Amr's Samsung) computed the change from its own copy, without the deletion records and with percentages written «100» instead of «100.0». Other devices could not verify such a change and reported «تغيّرت البيانات أثناء المزامنة» until the cloud made a new full copy.
- Fix: a change is computed only from a copy proven equal to the cloud (else the cloud copy is downloaded first); percentages are read as iPhone writes them; changes already uploaded in the old forms are accepted only when the result matches exactly. No database or cloud format change.
- Files: `cloud/SyncEngine.kt`, `cloud/FirebaseProgress.kt`, `cloud/ProgressDelta.kt`, `cloud/SnapshotIO.kt`, two tests (failed before the fix). 325 unit tests pass; reviewed by Codex (one finding, withdrawn after checking).

## 2026-12-05 — 0.4.17-parity (18): an old unfinished khatma never becomes current again

- Same rule as iOS in `QuranReadingDatabase.getOrCreateActiveKhatma` and the file merge. Two new tests in `KhatmaSyncDatabaseTest` (failed before the fix); 323 unit tests pass.

## 2026-12-05 — Reading double count fixed; Qiraat notes and favourites on Android; build 0.4.16-parity (17)

- Reading statistics: Android now records the same «already converted» mark iPhone uses, so an Android reading database imported into iPhone can no longer count days twice. Any day total not covered by activity entries is kept separately (none on the owner's data). The iPhone conversion now copies only that uncovered part, which also protects older Android exports; before, it failed silently on databases that already had some of those rows.
- Qiraat notes and favourites on the word card, as on iPhone, in a new separate database `mushaf_qiraat_notes.sqlite` (same layout as iPhone), approved by the owner. Export and merge-import in backup settings. A file that cannot be read is never deleted or overwritten. No existing database changed.
- Written by Codex (notes) and Claude (double-count fix, review fixes, tests).

## 2026-12-05 — Android: iOS gaps from the code audit; build 0.4.15-parity (16)

- Navigation and search: Qiraat search tabs, usul search, retry after a failed load, live Quran search with variant pills, statistics button after a khatma.
- Qiraat: filter grid and searchable reader picker, legend tabs, first-use hint, fuller word cards and references, linked words, «report error». Mutoon: chapters, red symbols, search across all books.
- Page: page and ayah bookmark ribbons. Memorization markers now sit under the ayah-end mark in one colour, as on iPhone (the coloured strips under words are gone).
- Memorization: create and delete goals, undo toast and haptic, an off «learning» switch no longer clears the mark, and a broken or newer database blocks writes and shows a warning. A failed read of a healthy database is an error, never «no progress».
- Data and cloud: reading database import is validated and restores the old file on failure, completed-khatma count, Arabic digits in bookmark search, clearer sign-in errors, email verification button, 5 s live poll.
- المتشابهات: database export, import and merge (merge deletes nothing), custom colour picker, TalkBack labels for differences.
- Not done from the audit: Qiraat notes/favourites (need a new database), the legacy reading-days migration (it would count days twice on a real Android database), tablet landscape layout, full English interface, live online content updates, footer press-and-slide and glass look, developer review editor.
- No change to existing database tables. 315 unit tests pass.
- Written by Codex, Antigravity and a Sonnet agent (taking over on quota); review, fixes, tests and landing by Claude.

## 2026-12-05 — Android: iPhone-written memorization history is readable; import brings history; build 0.4.14-parity (15)

- Android looked up history ids in small letters while iOS writes them in capitals, so on a synced phone it could not read any iOS-written entry: those could not be undone and were missing from the export (this also applied to build 14). Lookups now accept both spellings and new entries use capitals. No stored row is rewritten.
- Import now adds the history list from the file. It only adds: nothing local is deleted or overwritten, and batches whose rows are incomplete (older Android files) are skipped.
- Checked on a copy of the real database: 70 of 70 batches and 1426 of 1426 changes readable. 258 unit tests pass.
- History import written by Codex; id bug found and fixed, review and checks by Claude.

## 2026-12-05 — Android: memorization undo and backup keep everything; build 0.4.13-parity (14)

- Undo now gives back the whole old row (review counts, dates, errors, learning mark), not only status and strength. History is written in the same JSON shape iOS uses; short entries written by earlier Android builds restore status and strength and leave the rest of the row alone.
- The memorization export now carries goals, the current memorization position, all stored settings values, every batch (no 1000 limit) and each change with its before and after rows. Dates always have milliseconds, which iOS requires.
- Import restores goals and the current position, still reads older Android files, and undoing an import now gives back the rows that were there (before, it deleted them).
- Unchanged: Android import still does not bring over the history list, and «replace» does not delete items missing from the file.
- Files: `memorization/MemorizationJson.kt` (new), `MemorizationDatabase.kt`, `MemorizationStore.kt`, `MemorizationAnalytics.kt`, `backup/BackupService.kt`. No database schema change.
- Verified: 7 new tests (6 failed before the fix), all 251 unit tests; an Android export decoded with the iOS decoder. Done by Claude.

## 2026-12-05 — Android: surah name back in the page header; build 0.4.12-parity (13)

- On the Galaxy A24 (384 dp) the surah name in the header had no room and did not show (in builds 11 and 12). Juz/hizb now stack on phone widths, gaps and the bookmark button are narrower, and a long title uses two lines (`reader/ReaderHeaderLayout.kt`, `reader/ReaderHeader.kt`). Khatma percent stays.
- This also makes the three-surah title readable at 360 dp with 2.0 font scale.
- Verified: new header test (failed before the fix), all unit tests, emulator at phone width and large text, Galaxy A24 (installed as an update, backup first, data identical). Done by Claude.

## 2026-12-05 — Android: sheets, accessibility, leftover bugs; build 0.4.11-parity (12)

- One shared draggable sheet for index, verse options, word card, matn verse and statistics day; shared footer popup (task 7).
- Accessibility: TalkBack labels and actions as on iPhone, including words and ayat on the Mushaf page; 48 dp touch targets; contrast tests (task 12).
- «Keep screen on» now follows its setting (it was always on).
- المتشابهات has one title bar; add-session has surah, ayah and page modes, date and time, quick durations (a «from memory» switch that is not stored, as on iPhone).
- Dark mode: text on the full screens (search, المتشابهات) was black on black; the screen container now supplies the theme text colour (checked on the emulator; no unit test).
- Written by Antigravity (continuing a Claude agent's start); compile fix, dark-mode fix, review, build and checks by Claude.

## 2026-12-05 — Android: parity tasks 3, 5, 8, 9, 10, 11 (and 4, 6); build 0.4.10-parity (11)

- Header: iPhone's adaptive layout, no clipping on three-surah pages (task 3; Codex, finished by Claude).
- Surah banners: five styles with a picker; the default is now «royal» (navy) as on iPhone, classic is still selectable (task 5; Claude agent).
- Mutashabihat: list, detail and editor like iPhone; save needs only a title; delete asks first (task 11; Claude agent).
- Memorization screens like iPhone. The update sheet no longer preselects متقن; an unchanged update says so; tapping a surah or suggestion opens its detail or review (task 10; Claude agent).
- Settings in iPhone order with sub-screens; Android-only rows kept in an «Android» section; old row subtitles removed (task 8; Claude agent).
- Bookmarks sheet (filters, search, swipe to delete), index filters, one statistics screen. The surah done and bookmark remove buttons are now swipe or long-press; the footer bookmark button opens the bookmarks list (task 9; Claude agent).
- Gestures and page turn: see the entry below (tasks 4 and 6; Claude agent).
- Known gaps: the add-session dialog has no date, from-memory or surah pickers; at 360 dp with 2.0 font scale a three-surah header title is very small.
- Not in this build: shared bottom sheet and accessibility pass (tasks 7 and 12, in progress).
- Installed on the Galaxy A24 as an update (first install date unchanged); backup first at `~/Backups/qiraat-samsung-20261205-0915-pre-v11`. 227 unit tests pass, release signed and not debuggable. After testing, every backed-up row is still present and no crash was logged. The test run itself added 13 read ayat (الدخان 22–34, page 497): the reader counted them while the page was open during screenshots.

## 2026-12-05 — Android: reader gestures and page turn like iOS (parity tasks 6 and 4)

- Tap on a marked word opens its Qiraat card; elsewhere it still shows or hides the footer.
- 450 ms hold on an ayah opens its options (bookmarks, memorization status and "currently learning", whole page, range of ayat) with undo; existing bookmark and memorization APIs, no schema change.
- Hold a marked word and slide: a peek per word with a tick. Word card: swipe or buttons for the previous/next marked word. Mutoon verse: swipe or buttons.
- Page turns started by the app slide one page (300 ms) as the iOS slide option does, and jump with «Remove animations» on. The curl is dropped (owner decision).
- Verified: JVM/Robolectric tests and debug build. Not yet checked on a device.

## 2026-12-05 — Android: open items closed; build 0.4.9-parity (10) on the Samsung

- الأصول first open: the 604 page files were parsed twice, one by one, and الأصول appeared only after search. Now read once, in parallel, and الأصول is published first (`core/QiraatStore.allPages`, `core/QiraatIndexes.kt`, `reader/ReaderViewModel.prepareHub`). Emulator: about 1.25 s to 0.62 s; on the Galaxy A24 the list is there within 2 s (spinner before).
- Footer popup menus are nearly opaque (`reader/ReaderBottomBar.kt`); the footer bar is unchanged.
- Settings: one title bar with back and المصحف on every screen, sync time in Arabic (new `cloud/ArabicTimeAgo.kt`), real version number instead of a fixed 0.5.0 (`settings/SettingsUi.kt`, `reader/ReaderScreen.kt`).
- Sub-screens (e.g. تحديث الحفظ) now stay above the system navigation bar.
- Verified: Android unit tests pass (new `QiraatAllPagesTest`, `ArabicTimeAgoTest`, failing before the fix; menus, title bars and padding have no unit test, checked on screen), release + debug builds, emulator and Galaxy A24. Installed as an update; backup first at `~/Backups/qiraat-samsung-20261205-0509-pre-v10` (databases pass SQLite integrity check). Done by Claude (no Codex/agy: small changes).
- Side-by-side check (light mode, simulator and emulator): 10 checklist rows marked DIFF with screenshots in `apps/android/verification/parity/close-1205/` (Mutshabehat list and detail, bookmarks, header, surah banner, statistics).
- Still open: fixing those differences; the remaining VERIFY rows (dark mode, gestures, other screens); iPhone memorization dashboard captured blank in the simulator (not diagnosed).

## 2026-12-05 — Android: khatma counted in pages everywhere, المتون opens the متون; build 0.4.8-parity (9) on the Samsung

- Header ring and sync screen now count Mushaf pages like iOS `KhatmaProgress` (owner approved; was ayahs): `reading/ReadingTracker.refreshStats`. On the phone: ring `٧٩٪` (rounds down, as iOS), sync and cloud screens `80.0%`, statistics `٨٠٪`.
- Cloud account screen showed `0.0%` for the active khatma (read the stored column); now uses the tracker (`cloud/CloudAccountScreen.kt`).
- More > المتون opened the الأصول tab; the hub now opens on the requested tab, and its title no longer runs into the status bar (`reader/QiraatUi.kt`, `reader/ReaderScreen.kt`).
- Verified: 156/156 Android unit tests (ring test failed before the fix; the hub tab and spacing have no unit test, checked on screen), release + debug builds, emulator and Galaxy A24. Installed as an update; backup first at `~/Backups/qiraat-samsung-20261205-0455-pre-v9` (databases pass SQLite integrity check). Done by Claude (no Codex/agy: small change).
- Still open: الأصول shows a spinner for several seconds on first open; footer menus are see-through; Settings sync time in English, version 0.5.0, repeated titles; memorization button under the Samsung navigation bar.

## 2026-12-04 — Android: percentages on Memorization and Statistics; build 0.4.7-parity (8) on the Samsung

- Memorization percentages (total, surahs, juz) showed the raw number (`١٩٫٢١١٠٣٢٧…`). Now one decimal and `٪`, as iOS `MemorizationTheme.percent` (`reading/ReadingModels.kt` `ArabicDigits.percent`, `memorization/MemorizationUi.kt`).
- Statistics showed `٠٫٠` for the active khatma: it read the stored `percent_complete`, which stays 0 until completion. It now counts Mushaf pages like iOS `KhatmaProgress` (483/604 = `٨٠٪` on the phone), and the bar matches the figure (`ReadingTracker.khatmaPagesRead`, `ReadingStore.readPagesCount`, `ReadingUi.kt`).
- Statistics had two title bars; the outer one is hidden for that screen only (`reader/ReaderScreen.kt`). Its own bar keeps back and "+ تسجيل جلسة".
- Verified: 155/155 Android unit tests (4 new, failing before the fix), release + debug builds, both screens checked on the emulator and the Galaxy A24. Installed as an update; backup first at `~/Backups/qiraat-samsung-20261204-2126-pre-v8` (databases pass SQLite integrity check). Done by Claude (no Codex/agy: small change).
- Still open: the reader header ring and sync screen count ayahs (68%) while iOS counts pages (80%); the cloud account screen still reads the stored 0.0; on Samsung 3-button navigation the memorization button sits under the system bar.

## 2026-12-04 — Parity Task 2: checklist, capture harness; build 0.4.6-parity (7) on the Samsung

- `docs/parity/PARITY_CHECKLIST.md` has one row per iOS inventory ID (397 rows, all still VERIFY); `scripts/parity_check.py` fails on missing, unknown or duplicate IDs (4 tests in `scripts/test_parity_check.py`). The inventory states 98 RDR rows but has 89, so features are 366, not 375, plus 31 INV/TMR/UNDO rows.
- `docs/parity/CAPTURE_LIST.md`, `apps/android/scripts/capture_parity.sh` (emulator only) and `capture_parity_ios.sh` (simulator only, Arabic by default).
- Android versionCode 7 / `0.4.6-parity`, release build, installed on the Galaxy A24 as an update. Compared with the installed v6: same signer and cloud config, same assets apart from the baseline profile, only added classes are `Tokens`/`TokenColor`. Data backup taken first (all databases pass SQLite integrity check): `~/Backups/qiraat-samsung-20261204-2107-pre-v7` (needed a temporary debuggable install, never launched, then replaced by the release build).
- Verified: 151/151 Android unit tests; iOS simulator Debug build succeeds. Checklist and capture script written by Codex; review, build, install by Claude.
- Seen on the phone, not yet fixed: statistics screen shows `%٠,٠` for the khatma percentage while the header ring shows 68% (4247/6236 ayahs), and the screen has two title bars.

## 2026-12-04 — Parity Task 1: shared design tokens (colours, motion, hit target)

- New `design-tokens/tokens.json` (values copied from iOS `Design/AppColors.swift`), generator `scripts/gen_tokens.py` writes `ui/Tokens.kt`; `python3 scripts/gen_tokens.py --check` fails if `Tokens.kt` or the iOS source drifts from the JSON. No screen uses the tokens yet and iOS code is unchanged. Test: `TokensTest` (not yet run: this cloud session has no Android SDK, run `./gradlew testDebugUnitTest` on the Mac). Done by Claude directly. Plan: `docs/superpowers/plans/2026-12-04-android-ios-ui-parity.md`.

## 2026-12-04 — Qiraat Base: this app and iOS now share one baseline branch

- `qiraat/base` (tag `qiraat-baseline-2026-12-04`) holds this app's v14-parity source together with the iOS speed work. Start future work from it. 149 unit tests and the debug build pass. Handoff: `apps/ios/HANDOFF.md`, top section.

## 2026-12-04 — Source caught up to the v14 app (full build replaces the patched APK)

- **Why:** the app on the owner's phone (v14) was a patched APK whose Kotlin source no longer existed, so source changes (the faster first load) never reached the phone. The v14 behaviour was rebuilt from its decompiled classes.
- **Reader (`reader/ReaderScreen.kt`, `ReaderBottomBar.kt`, `MushafPageCanvas.kt`, `QiraatUi.kt`, `Phase3Ui.kt`):** khatma chip and progress ring in the header, rub' disc, v14 surah banner (with `assets/SurahBannerTemplate.png`) and fallback header, index dialog with surah search, current marker and clear, tappable variant/ruling cards. The banner loader no longer sticks after a failed load.
- **Reading (`reading/ReadingUi.kt`, new `reading/KhatmaSyncUi.kt`, `QuranReadingDatabase.kt`, `ReadingModels.kt`):** v14 cards (continue reading, khatma summary, daily chart, weekly streak, swipe a surah to complete or cancel it), the iOS khatma sync screen (export, import, merge, share via FileProvider). Merge adds same-day activity from both devices (by event id, idempotent), carries deletion tombstones both ways, and the database export includes writes still in the WAL.
- **Settings and cloud (`settings/SettingsUi.kt`, `cloud/CloudAccountScreen.kt`, `CloudAccountSettingsItem.kt`, `CloudAccount.kt`, `CloudProgress.kt`, `MainActivity.kt`):** v14 settings rows and badges, the full cloud account screen (conflict dialog, sign-out confirm, guest progress copy), `CloudAccount.sync` routed to `SyncEngine.sync`, `LiveSync.loop` while resumed, 30 s network timeouts, `assets/qiraat-login.png` restored. A cloud snapshot that lacks a table no longer clears that table locally.
- **Reader model survives rotation and theme changes (`MainActivity.kt`, new `ReaderViewModelStoreHolder.kt`):** the per-account reader model used to live in a composition-scoped store, so any configuration change reloaded the mushaf, index, references and matn library. It is now retained per account and only cleared when the account changes.
- **Progress after sign-in (`reader/ReaderViewModel.kt`):** the source opened the khatma and memorization databases inside the per-account sync folder once signed in, so the owner's progress looked gone after signing in. They now always open the shared app databases, as v14 did; the account folder keeps only sync metadata. Checked on the Samsung: the khatma ring shows 60% again.
- **Khatma statistics open instantly (`reading/KhatmaStatsDailyProgress.kt`, `KhatmaStatsUi.kt`, `reader/ReaderViewModel.kt`):** loading took 11 to 14 s on the Samsung because the daily-progress query joined a computed-date CTE to itself (about 70 days x 61k ayahs). It now reads each table once and groups in memory (0.47 s). The result is kept per khatma (`KhatmaStatsCache`) and warmed in the background after launch, so the screen opens with data and refreshes behind it.
- **App icon as in v14 (`res/values/colors.xml`, `res/drawable/ic_launcher_foreground.xml`, `res/mipmap-*/ic_launcher*.png`):** navy `#012351` adaptive background, artwork centred without the 18 dp inset, and the v14 PNG launcher icons. The artwork is the same file the iOS app icon uses.
- **Verified:** 149 unit tests pass; release build installed over v14 on the Samsung as an update with data kept; app ready in 147 to 208 ms.

## 2026-12-04 — T1-7 parallel & lazy cold-start initialization in `ReaderViewModel`

- **Parallel critical-path cold start (`ReaderViewModel.kt`):** Replaced sequential `ReaderViewModel.init` loading with concurrent `coroutineScope` + `async(Dispatchers.IO)` branches for `mushaf.sqlite` (open + `surahs`/`juzStartPages` + `QuranIndex`), `QiraatStore` (`catalog.json`), preferences (`SettingsPreferences`, `QiraatPreferences`, `ReadingPosition`), `QuranReadingDatabase` + `ReadingTracker`, and `SQLiteMemorizationDatabase` + `MemorizationStore`, preserving `ReaderState.Failed` error handling, `cloudAccount.preparing` gating, `onDataChanged` / `LiveSync` wiring, and all `SyncReflectionContractTest` getter signatures.
- **Deferred background loading (`ReaderViewModel.kt`, `QiraatUi.kt`):** Moved `QiraatReferenceStore` (2.7 MB JSON), `MatnLibrary` (11 MB mutoon/sharh/symbols JSON), `SQLiteMutshabehatStore`, and `BackupService` off the `ReaderState.Ready` critical path into background `Dispatchers.IO` coroutines launched right after the critical set. Preserved existing `matnLibrary`, `references`, `mutshabehatStore`, and `backupService` property names/types with `CompletableDeferred`-backed safe getters (never crash or deadlock if read early) plus `await*` / `*OrNull` accessors, and updated the `QiraatWordSheet` and `QiraatHub` call sites in `QiraatUi.kt` to `produceState` + `await*` off Main.
- **Indexed lookup & reduced GC (`MatnLibrary.kt`):** Replaced the per-variant O(N) linear scan in `QiraatReferenceStore.references(variant)` with O(1) `byVariantId`/`byVariantKey` index maps + order-preserving merge, and replaced the O(symbols × verses) `flatMap` scan during `MatnLibrary.fromReader` symbol validation with a prebuilt `(work, verse)` map and per-line grapheme cache.
- **Cold-start instrumentation & unit tests (`ReaderViewModel.kt`, `QiraatReferenceStoreIndexTest.kt`, `ReaderViewModelColdStartTest.kt`):** Added `Log.d("QiraatPerf", ...)` elapsed-ms timings for every load step and `ready`, plus Robolectric unit tests verifying `QiraatReferenceStore` indexed lookup equivalence against linear scan (synthetic edge cases + bundled `references.json` on pages 1, 2, 50, 604), `MatnLibrary` symbol validation, and `ReaderViewModel` cold start to `ReaderState.Ready` with early deferred access.

- **Verified:** all 134 Android unit tests pass (T1-2, T1-5, T1-7 together). The Khatma "current place" still reads the page's first line from `pages.first_ayah_key` off the main thread, so a page that continues an ayah shows that ayah as before.

## 2026-12-04 — T1-5 Khatma Statistics fast load, off-main page-session add, single WAL read transaction & Compose polish

- **Eliminate per-page and on-open `MushafDatabase` disk opens (`KhatmaStatsUi.kt`, `SettingsUi.kt`):** Passed cached `model.quranIndex` (alongside cached `model.surahs`) into `KhatmaStatsScreen` (keeping the 6-arg overload for `ReadingStatisticsScreen` / patched-APK compatibility). Replaced `MushafDatabase` re-opens in `KhatmaStatsScreen` index loading, `AddReadingSessionDialog.onSavePageSession`, and `KhatmaStatsDayDetailDialog` (`onSaveSession` and `onSavePageSession`) with O(1) `QuranIndex` lookups running on `Dispatchers.IO` before updating dialog state back on Main.
- **Single read-only WAL transaction (`KhatmaStatsUi.kt`, `KhatmaStatsDailyProgress.kt`):** Consolidated `loadKhatmaStats` (page count, per-surah counts, lifetime totals, weekly days, and `loadDailyProgress`) and `KhatmaStatsDayStore.load` onto one `OPEN_READONLY` `BEGIN DEFERRED` WAL transaction without acquiring `QuranReadingDatabase`'s write monitor or modifying `QuranReadingDatabase.kt`.
- **Immutable data, precomputed counts/dates, skip unchanged reloads & chart draw hoisting (`KhatmaStatsUi.kt`, `KhatmaStatsDailyProgress.kt`):** Converted `KhatmaStatsData`, `KhatmaChartPoint`, `KhatmaPlace`, and day-detail models to `data class`es, annotated `KhatmaStatsColors` `@Immutable`, precomputed `KhatmaStatsSurahCounts` and Arabic `formattedDate` strings off-main, skipped redundant state emissions when reloaded data is equal, and hoisted `PathEffect.dashPathEffect`, `Brush.verticalGradient`, grid ticks, and day labels out of `BarChart`'s `Canvas.onDraw`.
- **Unit tests (`KhatmaStatsTest.kt`):** Added tests covering `KhatmaStatsSurahCounts` precomputation, `QuranIndex`-backed page/surah session resolution, and Robolectric single-WAL-transaction unchanged-reload equality + precomputed daily date formatting.

## 2026-12-04 — T1-2 off-main QCF font prewarm and process-wide `uthmanic_hafs.otf` cache

- **Off-main QCF prewarm (`ReaderScreen.kt`, `QcfFontStore.kt`):** Wrapped `model.fontStore.prewarm(QcfFontStore.neighbourhood(page))` in `withContext(Dispatchers.IO)` so turning pages no longer parses `pN.ttf` assets on the Main thread. Replaced the coarse `@Synchronized` lock in `QcfFontStore.font(page)` with short map synchronization plus per-page single-flight locks so Main-thread cache hits never block behind an in-flight background prewarm of another page, while uncached pages still fall back synchronously on demand with the exact same `Typeface` per page.
- **Process-wide `uthmanic_hafs.otf` cache (`QcfFontStore.kt`, `QiraatUi.kt`):** Added a thread-safe process-wide cached `uthmanicHafsTypeface` (warmed during `prewarm` on `Dispatchers.IO` and loadable via `uthmanicHafsTypefaceOffMain`) and updated `rememberUthmanicFont()` in `QiraatUi.kt` to reuse the cached typeface immediately or load it off-main via `LaunchedEffect` with the existing `FontFamily.Default` fallback.
- **Unit tests (`QcfFontStoreTest.kt`):** Added Robolectric unit tests covering `QcfFontStore.neighbourhood(page)` edge bounds (pages 1, 2, 3, 50, 600, 603, 604 and out-of-range clamping), concurrent single-flight cache hits, non-blocking cache hits during another page's load, LRU eviction/prewarm/missing-font handling, and process-wide off-main `uthmanic_hafs.otf` caching.

## 2026-12-04 — T1-6 read-only cloud snapshots, lost-upload race fix, and off-main sync work

- **Read-only WAL capture (`SnapshotIO.kt`, `CloudAccount.kt`, `SyncEngine.kt`):** Progress uploads now open a short-lived `OPEN_READONLY` SQLite connection and capture every synced table inside one `BEGIN DEFERRED` transaction. Upload capture no longer enters the live reading/memorization database monitor; restore/apply remains serialized on the writable handle. Snapshot rows, canonical fingerprints, delta hashes, and wire JSON are unchanged.
- **Lost-upload race (`CloudAccount.kt`, `SyncEngine.kt`):** The cached database stamp is taken immediately before snapshot capture and retained across the upload. A stamp is refreshed only after a cloud/merged snapshot is synchronously applied locally, so a write committed while an upload is awaiting the network remains dirty and is sent by the next sync.
- **Off-main work (`CloudAccount.kt`, `SyncEngine.kt`, `LiveSync.kt`, `NativeSignIn.kt`):** Baseline reads/writes, snapshot/cache I/O, restore reload reads, two-second local database file-stat polling, and sign-in logo decoding run on I/O dispatchers. Fingerprint/canonical JSON work remains on `Dispatchers.Default`; Firebase JSON/deflate work remains inside its I/O write context.
- **Robolectric coverage (`SnapshotIOTest.kt`, `SyncEngineTest.kt`):** Added Khatma and memorization read-only-vs-live snapshot/fingerprint equality tests plus a delayed-upload race test proving that a committed write absent from upload 1 is present in upload 2 when the cloud reports unchanged. All 121 unit tests pass.

## 2026-12-04 — Speed & Modularization Tasks T0-2 and T1-1 (Reflection contract test + remove per-swipe `ayahLayout()` scan)

- **Sync reflection contract guardrail (`SyncReflectionContractTest.kt`):** Added JVM unit test verifying the `ReaderViewModel`, `QuranReadingDatabase`, `SQLiteMemorizationDatabase`, `ReadingTracker`, `MemorizationStore`, `CloudAccount`, `CloudAccount$Session`, and `BuildConfig` members accessed via reflection by `SyncEngine`, `LiveSync`, `FirebaseV13Bridge`, and `NativeSignIn`.
- **Eliminate 77k-word SQLite scan on every page turn and bookmark toggle (`ReaderViewModel.kt`, `ReaderScreen.kt`, `SettingsUi.kt`):** Replaced `database?.ayahLayout()` in `ReaderViewModel.onPageSelected` and `togglePageBookmark` with O(1) `quranIndex.ayatOnPage(page)` lookups; cached `surahs` and `juzStartPages` once during `ReaderViewModel` initialization on `Dispatchers.IO` and switched composition callers (`ReaderScreen`, `SettingsUi`) to use the cached state instead of querying SQLite on the Main thread.
- **Equivalence unit test (`QuranIndexEquivalenceTest.kt`):** Added Robolectric + pure-index tests verifying `QuranIndex.ayatOnPage(page)` matches `MushafDatabase.ayahLayout().filter { it.page == page }.map { it.key }` (exact order and first bookmark ayah) on pages 1, 2, 50, 604, across all 604 pages of the bundled `mushaf.sqlite`, and for out-of-range fallback behavior.

## 2026-12-03 — Patch v13-Firebase-Performance base APK with Delta Sync & local change watcher (`Qiraat-v14-Firebase-DeltaSync.apk`)

- **Cross-platform Khatma delta fingerprint & sorting fix (`ProgressDelta.kt`, `FirebaseProgress.kt`, `SyncEngine.kt`, `CloudProgress.kt`):** Fixed `khatma failed: IllegalArgumentException` at `tryReadDeltaChain` caused by `SyncEngine.withCloudDeletions` leaving `reading_deletions` sorted by `deleted_at` instead of canonical row order and by `CloudProgress.kt` vs iOS `JSONEncoder(.sortedKeys)` differing in `KHATMA` key order (`khatmas` vs `khatma_read_ayahs`) and `/` escaping. Unified both platforms on one canonical sorted-key RFC 8259 SHA-256 fingerprint while accepting legacy/pre-fix delta hashes on read.

- **Base APK alignment (`scripts/patch_approved_apk.py`, `KhatmaStatsDailyProgress.kt`):** Added direct `classes12.dex` upgrade mode (with bidirectional `dexdump` call verification) so `Qiraat-v14-Firebase-DeltaSync.apk` builds cleanly directly on top of the approved working `Qiraat-v13-Firebase-Performance.apk` base (`v10..v13` features, clean SQLite assets, and `v12` daily chart CTE alignment) instead of rebuilding from older `v9`-era source dex shards.
- **Zero-dependency live refresh & background flush (`LiveSync.kt`, `SyncEngine.kt`, `KhatmaStatsUi.kt`):** Replaced `ReadingTracker.progressVersion` references in `KhatmaStatsUi.kt` with `LiveSync.syncRevision` so `classes12.dex` remains 100% compatible with the `v13` base APK; added a `2s` local-only SQLite file stamp check in `LiveSync.loop` (`0` network/Firebase reads while idle, `1.5s` debounced delta push on local Memorization/Reading edits, and `NonCancellable` flush when leaving the app).

## 2026-12-02 — Delta Firebase sync, auto-merge, live triggers & UI refresh fixes

- **Delta-only Firebase protocol (`ProgressDelta.kt`, `FirebaseProgress.kt`, `SnapshotIO.kt`):** Added `schemaVersion: 2` incremental deltas compressed with raw deflate (`QZD1`, compatible with iOS `NSData.compressed(using: .zlib)`), checkpoint compaction every 20 deltas with cleanup of old chunks/deltas, incremental SQLite `DELETE`/`INSERT OR REPLACE` updates, and a shared `users/{uid}/progress/meta` 1-read revision check. Keeps `v1` read compatibility and automatic `v1` fallback if Firestore rules have not been redeployed yet.
- **3-way auto-merge & error handling (`ProgressDelta.kt`, `CloudAccount.kt`, `SyncEngine.kt`, `FirebaseEmailAuth.kt`, `FirebaseV13Bridge.kt`):** Added 3-way semantic merge across both datasets (propagating deletions, aligning offline `khatma_number` IDs, deduplicating `memorization_events` IDs), local snapshot caching alongside stamps, `1`-retry on mid-upload races, and fixed `FirebaseProgress.Changed` mapping to `CHANGED` plus explicit `InvalidCredentials` auth error messages.
- **Live triggers & UI refresh fixes (`LiveSync.kt`, `ReadingTracker.kt`, `ReaderViewModel.kt`, `MainActivity.kt`, `KhatmaStatsUi.kt`, `MemorizationUi.kt`, `CloudAccountScreen.kt`):** Wired Memorization and ReadingTracker changes to debounced delta uploads (`1.5s` explicit/page-complete, `10s` coalesced dwell batching) plus `ON_PAUSE` foreground-leave flush, adaptive `30s -> 60s -> 120s` polling, screen-appear sync on stats/memorization screens, email-verification button parity, and added `tracker.progressVersion` to `KhatmaStatsScreen` and `KhatmaStatsDayDetailDialog` recomposition keys + `refreshBookmarksCache()` on reload.

## 2026-12-02 — Firebase sync and responsive reading statistics

- Add opt-in Firebase authentication and progress sync. Run large cloud restores, reading-statistics queries, and manual Khatma edits off the UI thread.

## 2026-11-25 — Khatma day detail dialog with add/delete, save & cloud sync (`Qiraat-Cloud-Sync-v9.apk`)

- Made every day in `WeeklyStreak`, `DailyChart` selected day callout, and `DailyHistory` inside `KhatmaStatsUi.kt` clickable to open `KhatmaStatsDayDetailDialog`.
- Shows the clicked day's live summary (ayahs, pages, juz’, duration), completed surah ayah/page ranges grouped from `khatma_read_ayahs`, logged sessions (`reading_activity_events`), and legacy activity (`reading_days_legacy`).
- Supports staging deletions (with `reading_deletions` `kind='ayah'` tombstones and undo before saving), staging additions via `AddReadingSessionDialog` (with full page-range ayah lookup from `MushafDatabase`), saving atomically (`KhatmaStatsDayStore.applyEdits`), and syncing immediately to Neon Cloud via `LiveSync.syncKhatmaNow()` (`SyncEngine.kt`).
- Added unit tests in `KhatmaStatsTest.kt` (`101/101` unit tests passing, `0` failures); rebuilt `dist/Qiraat-Cloud-Sync-v9.apk` (exported to `~/Downloads/Qiraat-Cloud-Sync-v9.apk`) and installed onto Samsung Galaxy A24 (`RK8W602ZRBH`) and `emulator-5562`.

## 2026-11-25 — Android manifest & sync log hardening

- Set `android:allowBackup="false"` in `AndroidManifest.xml` so OS/ADB backups cannot extract local SQLite progress databases or PKCE pending preferences (tokens remain Keystore-encrypted in `noBackupFilesDir`).
- Removed raw HTTP response body snippets and full endpoint URLs from `SyncEngine` failure logs (`error` code / path / status only).

## 2026-11-25 — Cloud login and sync reliability (`Qiraat-Cloud-Sync-v9.apk`)

- Fixed Android OAuth token refresh races and silent sync failures (`SyncEngine.kt`, `CloudAccount.kt`): serialized token refreshes under a single-flight `Mutex` with double-checked expiry validation so concurrent sync passes (`LiveSync` 5-second loop, launch sync, manual sync) cannot reuse an already-rotated refresh token and trigger Neon Auth refresh-family revocation (`invalid_grant: session not found`).
- Added direct `/oauth2/token` refresh in `SyncEngine` with the `resource` (`origin`) parameter, one-time retry on HTTP `401` via forced refresh, and clear `QiraatSync` diagnostics.
- Distinguished permanent `400`/`401` `invalid_grant`/`invalid_client` token errors (clears the dead session and surfaces an explicit re-login message) from transient offline/`5xx` errors (preserves the session and retries automatically).
- Fixed `NativeSignIn.submit` dismissing the sign-in dialog as successful when `CloudAccount.finishSignIn` caught an error internally; now verifies an active session ID was saved and displays `CloudAccount.error` in place.
- Fixed the quick Google sign-in button on `CloudAccountScreen` in patched APKs passing `AuthMode.SIGN_IN` instead of `AuthMode.GOOGLE` (`patch_approved_apk.py`), widened `v4` smali token/account HTTP timeouts from 15s to 30s (`0x3a98` -> `0x7530`) for Neon Compute cold starts, made `NativeSignIn` scrollable with IME padding, and resolved relative OAuth redirects against the issuing URL (`CloudAuthClient.kt`).
- Added unit tests in `SyncEngineTest.kt` and `CloudAuthClientTest.kt` (`100` unit tests passing, `0` failed).

## 2026-11-24 — Reader: the header always stays, and the empty strip under the page shows and hides the footer (`Qiraat-Cloud-Sync-v8.apk`)

- Tapping the page used to hide the header and the footer together. Now only the footer hides; the header (surah, juz', page, memorization status, bookmark star) is always shown.
- With the footer hidden, the empty strip where it was did nothing, so the only way back was to tap the page. That strip is a plain spacer that was zero wide in its column, so it could not be tapped. It is now full width and a tap on it shows the footer; a tap beside the footer capsule hides it again (`ReaderChromeTap`). The 10-second auto-hide still applies to the footer only.
- Patched into the approved APK: `ReadyReader`'s header flag is forced on and the spacer gets the tap target; the new class goes into `classes12.dex` and `classes3.dex` is the fourth patched shard. Verified on the emulator and on the phone (hide by tapping the page, show by tapping the strip; the header stayed).

## 2026-11-24 — Android khatma statistics screen matches iOS (`Qiraat-Cloud-Sync-v7.apk`)

- The khatma percentage showed 0%: it was read from a stored column that is never updated. It is now counted in Mushaf pages from the pages saved with each read ayah, like iOS (`KhatmaProgress`): below 100% until every ayah has been read. The summary also shows pages read and left, lifetime time, reading days, ayahs and completed khatmas.
- The daily chart is tappable: touch a bar to see that day's ayahs, pages or juz' and its reading time; touch again to clear. It also has the iOS metric picker (ayahs / pages / juz'), the 7 / 14 / 30 day menu, the average / total / peak summary and a daily history card.
- Surah cards use the iOS compact row (completed rows are no longer taller), the iOS search field, filter chips with counts and swipe to complete or undo a surah; the continue-reading card names the surah and ayah.
- Same palette, spacing and left-to-right layout as the iPhone screen (`KhatmaStatsUi.kt`), light and dark. The reading code is `khatmaPercent` (3 new tests; 95 unit tests pass).
- The approved APK is patched the same way as before: `ReadingStatisticsScreen` forwards to the new screen, the new classes go into `classes12.dex`, and `classes9.dex` is the third patched shard. The patch script now also checks that every member the new code calls exists in the approved app.
- Verified on the emulator (screen, chart tap, swipe to complete). Installed on the phone, not opened there because it was locked.

## 2026-11-24 — Approved APK v4 patched: in-app sign-in and sign-up, working live sync (`Qiraat-Cloud-Sync-v6.apk`)

- Built from the approved `Qiraat-Cloud-Sync-v4.apk` (0.4.4-cloud-sync, versionCode 5), not from source: only `classes5.dex` and `classes6.dex` change and `classes12.dex` is added. Every other entry (reader, icon, banner, import/export, resources) is byte-identical. Reproduce with `scripts/patch_approved_apk.py`.
- Sign-in and sign-up: the account screen's own buttons now open an in-app dialog (`NativeSignIn`) instead of a Custom Tab. It gets the authorization code through `CloudAuthClient` and passes it to the approved module's own `finishSignIn`, so token storage, the account card and setup behave as before. Google still uses the browser.
- Sync: the approved sync failed for real accounts (`reading_deletions ORDER BY id` on a table with no `id`, an empty baseline hash after choosing the cloud copy, a conflict on a first memorization sync). `CloudAccount.sync` now runs `SyncEngine`, the algorithm used on iOS, and drives the same busy/error/conflict/last-sync state, so the screens and conflict dialog are unchanged.
- Live sync: `LiveSync` replaces the single sync per resume with a sync every 5 seconds while the app is open, waiting for the reader's databases first so launch no longer shows a false error.
- Verified on the emulator against the live Neon project: sign-up in the dialog, cloud change adopted by the app within 5 seconds, local change uploaded within one cycle, baseline equal to the cloud revision.
- Google: v4's "Continue with Google" button called the same sign-in as the main button and relied on the browser page for the Google choice, so the in-app dialog hid it. The dialog now has a "المتابعة بحساب Google" button that opens that browser page; the rest of the Google round trip is v4's own. Checked up to Google's own sign-in page (Neon's Google client is accepted, no redirect or client error); the Google login itself needs your Google account and was not completed here.
- Phone sync error fixed (found on a real Samsung A24): the exchange used `SELECT *` and positional inserts, which break on older database layouts. The phone's `reading_deletions` has 4 columns where the cloud format has 6, and an iPhone database stores `reading_days` with `last_read_at` and `seconds_read` swapped, so values would have crossed between devices. `SnapshotIO` now reads and writes every table by column name in one fixed order; a table that lacks the expected columns (the phone's `reading_deletions`) is skipped in both directions, and the cloud's deletion records are remembered and sent back unchanged so an Android upload does not erase them. The error banner now names the failing step, and the patch script fails the build if a patched call points at a class that is not packaged (a missing `SnapshotIO` had silently stopped the loop).
- Large histories: requests allow 2 minutes and stream the upload; the periodic pass skips reading the database when nothing changed (it compares the database files and asks the cloud only for its revision); a person's tap on a sync or conflict button waits for the running pass instead of being dropped; an open conflict no longer re-downloads the snapshot every 5 seconds.
- Account details: the account card shows the email and name. The tokens carry neither and the server's `/v1/account` returns only the id, so the sign-in dialog passes what was typed to the approved `finishSignIn`, which stores it like any other account. Signed in before this build, or with Google: the card keeps its short-id name until you sign in again with email.
- Signing: v4 was signed with a key that is not on this Mac, so v6 is signed with this machine's debug key. Uninstall v4 before installing v6 (progress that was synced stays in the cloud).

## 2026-11-24 — In-app sign-in and sign-up, 5-second live sync (source build 0.4.3-native-auth, versionCode 4)

- Account & Sync has a native email/password form (sign in or create account), matching iOS. No browser or Custom Tab opens: `CloudAuthClient` runs the Better Auth sign-in and OAuth continue/consent exchange in-app with an in-memory cookie jar. The password is never stored; tokens stay in the Keystore-encrypted file. Sign-out revokes the refresh token. Google remains the only browser path.
- Foreground sync runs every 5 seconds (was 60).
- Tests: `CloudAuthClientTest` (9). APK: `dist/Qiraat-Cloud-Sync-v5.apk`, built from source (the AGY-merged line has no sources and keeps the browser sign-in).

## 2026-11-24 — Cross-platform Qiraat progress sync

- Android build 0.4.2-agy-cloud-sync applies account sync to the November 23 approved AGY APK, retaining its updated reader, app icon, illuminated banner, and manual khatma import and export. The merge script verifies the two approved input APKs before packaging.
- Android build 0.4.1-cloud-sync increments the package version to 2 and packages account sync on the approved Android reader baseline.
- Added account-scoped sync for khatma, reading activity, memorization, review history, and goals across iOS and Android. Added email registration, email sign-in, and development Google sign-in through Neon Auth.
- Added a dedicated Neon development database and Function. Progress is isolated by account in PostgreSQL and in the apps' local SQLite files. Guest progress can be copied into an empty account dataset. Concurrent changes prompt for a choice before replacing either version.

## 2026-11-21 — Android Phase 5

- Installed Android 35 ARM64 system image and emulator tools, created Pixel 6 AVD (`qiraat_pixel_6`) with 3 GB RAM and 10 GB data partition, and booted headless.
- Verified package `com.shazlka.qiraat` installation, launch, and crash-free execution.
- Exercised and visually verified all destinations with screenshots under `apps/android/verification/`: Mushaf Page 1, swipe to Page 2, Qiraat sheet on marked word, Mutashabihat library, Quran search query, Memorization tab, and Settings tab.
- Fixed header status bar overlap cut-off via `statusBarsPadding()` on root container in `ReaderScreen.kt`.
- Fixed 2D canvas rasterization for custom QCF PUA fonts by setting `LAYER_TYPE_SOFTWARE` in `MushafPageCanvas.kt`.
- Created final installable APK at `apps/android/dist/Qiraat-android-debug.apk` (147 MB) with all 59 unit tests passing.


## 2026-11-21 — Android Phase 3

- Ported the Mutashabihat models, transactional local SQLite store, 251-group bundled seed, Arabic live word diff, library/detail/editor screens, and explicit auto-colour workflow.
- Ported Quran normalization, the full iOS morphology lexicon, advanced-query AST parser/data/engine, smart/exact/broad indexed search, advanced guide, result navigation, and reader ayah highlighting.
- Added the RTL Reader/Mutashabihat/Search/Qiraat footer, idempotent seed preparation, and JVM/Robolectric coverage against both real bundled databases.

## 2026-11-21 — Android Phase 2

- Ported the offline Qiraat catalog/page models, loader, marks, filters, presentation, comparison, page summary, search, usul index, reading forms, references, and mutoon/sharh/symbol data.
- Added reader tint/underline marks, marked-word tap and long-press interactions, persisted reader/usul preferences, legend, comparison, and page summary UI.
- Added the Qiraat hub with usul, offline search, mutoon, and references, plus an idempotent generated-asset preparation script and JVM coverage for core rules and real bundled JSON.

## 2026-11-21 — Android Phase 1

- Added the native Kotlin/Jetpack Compose Android project and RTL Mushaf page reader.
- Ported the Phase 1 MushafCore models, schema-v2 read-only database access, geometry, navigation, and page-specific QCF font handling.
- Added deterministic WOFF2-to-TTF conversion, bundled offline assets, launcher icon, core unit tests, and build/install documentation.
