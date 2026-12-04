# Qiraat Android: Speed & Modularization Task List

Ordered by user impact and dependency order. Designed so each task touches **one file or one screen** whenever possible, with zero feature loss against `FEATURE_INVENTORY.md`.

**Orchestrator base verification command (run after every task):**
```bash
cd apps/android && ./gradlew testDebugUnitTest
```

---

## Phase 0 — Baseline & Guardrails (Before Code Changes)

### `T0-1` — Capture real-device baseline trace & frame timings
- **Owned files:** `apps/android/docs/modularization/baseline/perf.md` *(new doc)*
- **Do not touch:** app source, `scripts/`, release keys
- **Change:** On the connected Android device, record cold-start time (`adb shell am start -W`), `dumpsys gfxinfo com.shazlka.qiraat framestats`, and a Perfetto trace covering: (1) 20 rapid page turns, (2) toggling chrome & page bookmark, (3) opening Khatma Statistics & scrolling 114 surahs, (4) saving a 10-page reading session in Day Detail, (5) typing in Mutshabehat search, (6) opening Qiraat Hub & typing in Qiraat Search. Document baseline ms/jank % in `baseline/perf.md`.
- **Verification:** `baseline/perf.md` committed with real device numbers before Phase 1 starts.

### `T0-2` — Add reflection-contract unit test for `SyncEngine` + `FirebaseV13Bridge`
- **Owned files:** `app/src/test/java/com/shazlka/qiraat/cloud/SyncReflectionContractTest.kt` *(new test)*
- **Do not touch:** production code
- **Change:** Write a JVM unit test asserting every class, field, and method name accessed via reflection in `SyncEngine.kt`, `LiveSync.kt`, and `FirebaseV13Bridge.kt` exists on `CloudAccount` and `ReaderViewModel` with the expected arity. Prevents silent runtime breakage during modularization.
- **Orchestrator check:** `./gradlew testDebugUnitTest --tests "com.shazlka.qiraat.cloud.SyncReflectionContractTest"`

---

## Phase 1 — High-Impact Speed Fixes (Ranked by User Impact)

### `T1-1` — Eliminate 77k-word SQLite `ayahLayout()` scan on every page turn & bookmark toggle *(P0-1, iOS Fix #1 gap)*
- **Owned files:** `reader/ReaderViewModel.kt`
- **Do not touch:** `MushafDatabase.kt`, `ReadingTracker.kt`, `cloud/*`
- **Change:** In `ReaderViewModel.onPageSelected(page)` (line 195) and `togglePageBookmark(page)` (line 203), replace `database?.ayahLayout()?.filter { it.page == page }` with O(1) `quranIndex?.ayatOnPage(page).orEmpty()`. Cache immutable `surahs: List<SurahInfo>` and `juzStartPages: Map<Int, Int>` once at init so callers never query `database.surahs()`/`juzStartPages()` in composition.
- **Tests to add:** Unit test verifying `QuranIndex.ayatOnPage(page)` matches `MushafDatabase.ayahLayout().filter { it.page == page }` across boundary pages (1, 2, 50, 604).
- **Orchestrator check:** `./gradlew testDebugUnitTest`
- **Device check:** Swipe 20 pages rapidly; verify zero SQLite `GROUP BY words` spikes in Perfetto and smooth 60/120 Hz paging.

### `T1-2` — Move QCF font prewarm off Main thread & cache `uthmanic_hafs.otf` globally *(P0-2)*
- **Owned files:** `core/QcfFontStore.kt`, `reader/ReaderScreen.kt`, `reader/QiraatUi.kt`
- **Do not touch:** `MushafPageCanvas.kt`, `cloud/*`
- **Change:**
  1. In `ReaderScreen.kt:94`, wrap `model.fontStore.prewarm(QcfFontStore.neighbourhood(page))` in `withContext(Dispatchers.IO)` (and ensure `ReaderViewModel.page(number)` preloads that page's QCF font on `Dispatchers.IO`).
  2. In `QcfFontStore.kt`, add a process-wide cached `uthmanicHafsTypeface()` loaded off-main and reuse it in `QiraatUi.kt:54-61` (`rememberUthmanicFont`).
- **Tests to add:** Unit test for `QcfFontStore.neighbourhood(page)` edge bounds (pages 1, 2, 603, 604) and thread-safe cache hit behavior.
- **Orchestrator check:** `./gradlew testDebugUnitTest`
- **Device check:** Fast page turns show zero `Typeface.createFromAsset` frames on the Main thread in Perfetto; Qiraat word sheet opens without hitch.

### `T1-3` — Fix `MushafPageCanvas` `invalidate()` storm, layout rebuild & double glyph measurement *(P0-3)*
- **Owned files:** `reader/MushafPageCanvas.kt`, `reader/ReaderScreen.kt` (lines 206–232 only)
- **Do not touch:** `core/PageLayout.kt` geometry math (keep exact layout parity)
- **Change:**
  1. Guard all 12 setters in `MushafPageCanvas.kt:36-59` with `if (field == value) return`, tracking `layoutDirty` vs `overlayDirty`.
  2. Cache `PageLayout` + per-word widths by `(pageNumber, width, height)` so `onDraw` does not rebuild `PageLayout` or double-call `fonts.measureToken` (lines 137–140, 169).
  3. Hoist `Color.parseColor`, `DashPathEffect`, and scratch `RectF` out of per-word draw loops.
  4. Load `QiraatMarks` on `Dispatchers.IO` inside `LoadedPage` (invalidated on `QiraatPreferences` version) instead of calling `model.marks(loaded.number)` synchronously in `AndroidView(update = ...)`, and cache per-page memorization status maps.
  5. Test removing `LAYER_TYPE_SOFTWARE` (line 34) on physical device; keep software fallback only if dotted underline or QCF glyphs regress visually.
- **Tests to add:** Extend `PageLayoutTest.kt` to verify layout cache invalidation on size/page change and zero hit-test regression.
- **Orchestrator check:** `./gradlew testDebugUnitTest --tests "com.shazlka.qiraat.core.PageLayoutTest"`
- **Device check:** Toggle chrome repeatedly and inspect page 1, 2, 50, 604 (including Qiraat dotted underlines, imalah rings, memorization dots, bookmark ribbons) in both Light & Black Page themes; check `gfxinfo` janky frames drop sharply.

### `T1-4` — Port iOS Fix #2: fast civil-day streak calculation, O(1) `COUNT(*)`, and off-main `ReadingTracker` DB I/O *(P0-4, iOS Fix #1 & #2)*
- **Owned files:** `reading/QuranReadingDatabase.kt`, `reading/ReadingTracker.kt`
- **Do not touch:** `reading/KhatmaStatsUi.kt`, `cloud/*`
- **Change:**
  1. In `QuranReadingDatabase.kt:357-406`, replace `LocalDate.parse` loop with pure integer Howard Hinnant `civilDayNumber(year, month, day)` (`streaks(sortedDayStrings, today)`), use `days.size` instead of `fetchTotalReadingDays()`, and only write `reading_metadata.longest_streak` when `newLongest > storedLongest` (never write on read-only path).
  2. Change `readAyahsCount` (`QuranReadingDatabase.kt:193-201`) to `SELECT COUNT(*) FROM khatma_read_ayahs WHERE khatma_id = ?`.
  3. Rewrite `ReadingTracker.surahProgressList` (`ReadingTracker.kt:422-433`) from 114 queries to one `GROUP BY surah` query.
  4. Add per-page `ayahBookmarksByPage: Map<Int, Set<AyahKey>>` + cached `allBookmarksList` in `ReadingTracker` and check in-memory sets in `toggle*Bookmark`.
  5. Dispatch all `QuranReadingDatabase` calls in `ReadingTracker` (dwell credit, `refreshStats`, `refreshBookmarksCache`, `flushDwellForBackground`, `reloadFromDatabase`) onto a dedicated single-threaded IO dispatcher (`Dispatchers.IO.limitedParallelism(1)`), emitting state updates only when values change.
  6. Align `ReadingTracker.kt:406` so `percentComplete` is never stale after `applyDayEdits`.
- **Tests to add:** Add streak tests to `ReadingTrackerTest.kt` covering leap years (`2024-02-28..2024-03-01`), year boundaries (`2025-12-31..2026-01-01`), gaps, empty table, and benchmark assertion (< 5 ms for 1,000 days on JVM); add per-page bookmark cache tests.
- **Orchestrator check:** `./gradlew testDebugUnitTest --tests "com.shazlka.qiraat.reading.ReadingTrackerTest"`
- **Device check:** Sit on a page for 35 s while scrolling/toggling chrome; verify zero Main-thread SQLite stalls in Perfetto and dwell ayahs still credit accurately after pause/resume.

### `T1-5` — Fix `KhatmaStatsUi` `onSavePageSession` freeze + port iOS Fix #4 *(P0-5, P1-3, iOS Fix #4)*
- **Owned files:** `reading/KhatmaStatsUi.kt`, `reading/KhatmaStatsDailyProgress.kt`, `settings/SettingsUi.kt` (line 50 only)
- **Do not touch:** `reading/QuranReadingDatabase.kt`, `cloud/*`
- **Change:**
  1. In `KhatmaStatsUi.kt:1978-2000` (`onSavePageSession`), run in `scope.launch(Dispatchers.IO)` and resolve page ayahs via passed `quranIndex.ayatOnPage(p)` (eliminating the per-page `MushafDatabase` open/close loop on Main!).
  2. Pass `model.quranIndex` and cached `model.surahs` into `KhatmaStatsScreen` (eliminating both `MushafDatabase` disk re-opens at lines 193–206, 572–583 and Main-thread `model.database?.surahs()` in `SettingsUi.kt:50`).
  3. Consolidate `loadKhatmaStats` + `loadDailyProgress` onto a single read-only WAL transaction.
  4. Convert `KhatmaStatsData`, `KhatmaChartPoint` to `data class` and annotate `KhatmaStatsColors` `@Immutable`; precompute `SurahCounts` (all/remaining/completed/started) and formatted daily date strings off-main; skip state emission when unchanged.
  5. Hoist `PathEffect.dashPathEffect` and `Brush.verticalGradient` out of `BarChart` `Canvas.onDraw` (lines 1009–1048).
- **Tests to add:** Extend `KhatmaStatsTest.kt` to test `SurahCounts` precomputation, `onSavePageSession` ayah resolution via `QuranIndex`, and unchanged-reload equality.
- **Orchestrator check:** `./gradlew testDebugUnitTest --tests "com.shazlka.qiraat.reading.KhatmaStatsTest"`
- **Device check:** Open Reading Statistics from both Top Bar and Settings; scroll all 114 surahs, filter, tap chart bars, open Day Detail and save a 20-page session — verify instant response with zero UI freeze.

### `T1-6` — Port iOS Fix #3: read-only WAL snapshot capture, lost-upload race fix, and off-main cloud I/O *(P1-4, iOS Fix #3)*
- **Owned files:** `cloud/SnapshotIO.kt`, `cloud/CloudAccount.kt`, `cloud/SyncEngine.kt`, `cloud/LiveSync.kt`, `cloud/NativeSignIn.kt`
- **Do not touch:** `cloud/ProgressDelta.kt` wire format / canonical hash (must stay byte-for-byte compatible with iOS — `AINV-7`)
- **Change:**
  1. In `SnapshotIO.kt`, add `captureReadOnlySnapshot(file, dataset)` opening a short-lived `SQLiteDatabase.openDatabase(path, null, OPEN_READONLY)` with `BEGIN DEFERRED` so snapshot capture never acquires `synchronized(readingDb)` / `synchronized(memorizationDb)` or blocks the UI/writer thread.
  2. In `CloudAccount.kt:360-450`, capture `val stampBeforeCapture = databaseStamp(model, item)` **before** `snapshot(...)`, assign `stamps[item] = stampBeforeCapture` after upload, and only refresh `stamps[item]` after a local apply (fixes the lost-upload race!).
  3. Move `CloudCredentials.read()` (`CloudAccount.kt:48-61`), `readBaseline` (`CloudAccount.kt:287`), baseline `AtomicFile` writes (`CloudAccount.kt:435-441`), `reloadFromDatabase()` SQLite reads (`CloudAccount.kt:508-511`, `SyncEngine.kt:688-689`), `LiveSync.kt:193` `pendingLocalDatasets` file-stat checks, and `NativeSignIn.kt:226` `BitmapFactory.decodeStream` onto `Dispatchers.IO`.
- **Tests to add:** Add unit tests to `SyncEngineTest.kt` & `FirebaseProgressTest.kt` covering: (a) lost-upload race (write to DB during simulated slow upload -> next sync MUST NOT skip the dataset), (b) read-only WAL snapshot produces byte-identical canonical SHA-256 fingerprint as live capture.
- **Orchestrator check:** `./gradlew testDebugUnitTest --tests "com.shazlka.qiraat.cloud.*"`
- **Device check:** Sign in on Android + iOS, read pages continuously while sync runs in background, verify zero frame drops and both devices converge without missed edits.

### `T1-7` — Lazy cold-start initialization in `ReaderViewModel` *(P1-1)*
- **Owned files:** `reader/ReaderViewModel.kt`, `core/MatnLibrary.kt`
- **Do not touch:** `core/PageLayout.kt`, `cloud/*`
- **Change:**
  1. Emit `ReaderState.Ready` as soon as `mushaf.sqlite`, `catalog.json`, `QcfFontStore`, `QuranIndex` (or page-1 layout), and `ReadingTracker` are ready.
  2. Initialize `MatnLibrary`, `QiraatReferenceStore` (adding an `(surah, ayah)` lookup map to replace linear scan at `MatnLibrary.kt:89`), `SQLiteMutshabehatStore`, and `MemorizationStore` lazily in background on `Dispatchers.IO` after first frame (or on-demand with `suspend` await if the user opens them early).
- **Tests to add:** Unit test for `QiraatReferenceStore` indexed `(surah, ayah)` lookup equivalence.
- **Orchestrator check:** `./gradlew testDebugUnitTest`
- **Device check:** Measure `adb shell am start -W` cold launch before vs after; verify Page 1 renders visibly faster and opening Mutoon / Qiraat word card / Mutshabehat / Memorization right after launch works cleanly.

### `T1-8` — Fix Mutshabehat N+1 SQLite query (~1,150 queries/keystroke) & add search debounce *(P1-5)*
- **Owned files:** `mutshabehat/MutshabehatStore.kt`, `reader/Phase3Ui.kt` (lines 25–105 only)
- **Do not touch:** `mutshabehat/ArabicDiff.kt`
- **Change:**
  1. Replace the nested per-group / per-verse queries in `MutshabehatStore.kt:52-85` (`attach`) with 3 bulk queries (`groups`, `verses WHERE group_id IN (...)`, `parts WHERE verse_id IN (...)`).
  2. In `MutshabehatLibraryScreen` (`Phase3Ui.kt:60`), run queries on `Dispatchers.IO` inside `LaunchedEffect(query, favoritesOnly)` with a 200 ms debounce.
- **Tests to add:** Unit test for `SQLiteMutshabehatStore.listGroups` verifying bulk-loaded `verses` and `parts` ordering/filtering match prior behavior.
- **Orchestrator check:** `./gradlew testDebugUnitTest`
- **Device check:** Open Mutshabehat tab and type rapidly; verify smooth typing with zero stutter.

### `T1-9` — Eliminate remaining Main-thread SQLite & uncached work in Index, Bookmarks, Memorization, and Backup *(P1-2, P2-2)*
- **Owned files:** `reader/ReaderScreen.kt` (lines 327, 381–383), `reading/ReadingUi.kt`, `memorization/MemorizationStore.kt`, `memorization/MemorizationUi.kt`, `backup/BackupService.kt`, `backup/BackupUi.kt`
- **Do not touch:** `MushafPageCanvas.kt`, `cloud/*`
- **Change:**
  1. Replace `model.database?.surahs()` / `juzStartPages()` / `allBookmarks()` in `ReaderScreen.kt` composition with cached state from `ReaderViewModel` & `ReadingTracker`.
  2. Filter cached bookmarks in memory with 200 ms debounce in `ReadingUi.kt:49-51`; move `removeBookmark` off Main.
  3. Cache `streak` and `suggestion` inside `MemorizationStore` alongside `snapshot` (computed off Main on reload/apply/undo); hoist `DateTimeFormatter` out of `MemorizationUi.kt:550` row item; move `apply`/`undo`/`batches` off Main.
  4. In `BackupService.kt:32-33`, replace N+1 `batches.flatMap { database.events(it.id) }` with one bulk query; move SAF export/import & active khatma check in `BackupUi.kt` to `Dispatchers.IO`.
- **Tests to add:** Extend `MemorizationStoreTest.kt` to verify cached `streak`/`suggestion` refresh after `apply`/`undo`/`reloadFromDatabase`; add bulk-export parity test for `BackupService`.
- **Orchestrator check:** `./gradlew testDebugUnitTest --tests "com.shazlka.qiraat.memorization.MemorizationStoreTest"`
- **Device check:** Open Index, Bookmarks, Memorization Dashboard/History, and Backup Export/Import; verify smooth scrolling and responsive UI during SAF export.

### `T1-10` — Optimize `QiraatHub` single-pass index build, lazy Usul expansion, Regex caching & Mutoon search *(P2-1)*
- **Owned files:** `core/QiraatIndexes.kt`, `core/QiraatPresentation.kt`, `reader/ReaderViewModel.kt` (lines 268–277), `reader/QiraatUi.kt` (lines 1540–1661)
- **Do not touch:** `core/QiraatMarks.kt`, `MushafPageCanvas.kt`
- **Change:**
  1. Combine `QiraatSearchIndex.build` and `UsulIndex.build` into a single `1..604` pass (604 asset opens instead of 1,208).
  2. Hoist the 3 `Regex` allocations in `QiraatPresentation.kt:66-68` (`foldArabic`) to top-level `private val`s.
  3. Emit expanded Usul places in `QiraatUi.kt:1549-1557` as individual `LazyColumn` `items(...)` instead of `forEach` inside one `item`.
  4. Debounce Qiraat Search (`QiraatUi.kt:1570`) and Mutoon Search (`QiraatUi.kt:1619-1620`) by 200 ms on `Dispatchers.Default`.
- **Tests to add:** Extend `QiraatCardAndFooterLogicTest.kt` to test single-pass `QiraatIndexes` output parity and `foldArabic`.
- **Orchestrator check:** `./gradlew testDebugUnitTest --tests "com.shazlka.qiraat.core.QiraatCardAndFooterLogicTest"`
- **Device check:** Open Qiraat Hub, expand large Usul categories, type in Qiraat Search and Mutoon Search — verify no lag.

### `T1-11` — Fix small correctness bugs found during audit *(low-cost cleanup)*
- **Owned files:** `MainActivity.kt` (line 41), `settings/SettingsUi.kt` (lines 275, 313–324), `reading/QuranReadingDatabase.kt` (line 82), `memorization/MemorizationDatabase.kt` (line 52)
- **Do not touch:** `cloud/*`, `scripts/*`
- **Change:**
  1. Wire `SettingsPreferences.keepScreenAwake` dynamically to `window.addFlags/clearFlags(FLAG_KEEP_SCREEN_ON)` in `MainActivity.kt`.
  2. Call `model.prepareHub()` via `LaunchedEffect` when opening "أبواب الأصول" in `SettingsUi.kt:313-324` so the list is never empty on first open.
  3. Display `BuildConfig.VERSION_NAME` in `SettingsUi.kt:275` instead of hardcoded `"0.4.0 (Phase 4)"`.
  4. Align unused `QuranReadingDatabase.open(Context)` and `SQLiteMemorizationDatabase.open(Context)` to `getDatabasePath(...)` (matching production `ReaderViewModel.kt:58`) so no caller can accidentally open a `filesDir` shadow DB.
- **Orchestrator check:** `./gradlew testDebugUnitTest`
- **Device check:** Toggle Keep Screen Awake in Settings; cold-launch and immediately open Settings -> "أبواب الأصول" (populates cleanly); verify version shows `0.4.5-firebase-delta`.

---

## Phase 2 — Modularization & Enforced Package Boundaries (Per `MODULES.md`)

### `T2-1` — Create `foundation` ports & move leaf helpers (`QuranIndex`, `ArabicDigits`)
- **Owned files:** `foundation/Ports.kt` *(new)*, `foundation/QuranIndex.kt` *(moved)*, `foundation/ArabicDigits.kt` *(extracted)*, plus import updates in `reading/`, `memorization/`, `reader/`
- **Change:** Introduce `QuranMetadataPort`, `ProgressSyncPort`, `CloudDatasetPort`, `BackupDataPort`; move `QuranIndex` and `ArabicDigits` to `foundation/` so `reading` and `memorization` stop importing each other or `cloud`.
- **Orchestrator check:** `./gradlew testDebugUnitTest`

### `T2-2` — Break `core` <-> `search` cycle & split `reader/Phase3Ui.kt` into `search/` and `mutshabehat/`
- **Owned files:** `core/MushafDatabase.kt`, `search/QuranSearchEngine.kt`, `search/QuranSearchScreen.kt` *(new)*, `mutshabehat/MutshabehatLibraryScreen.kt` *(new)*, `reader/Phase3Ui.kt` *(deleted after split)*, `reader/ReaderScreen.kt`
- **Change:** Remove `QuranSearchEngine` reference from `MushafDatabase.kt`; move `QuranSearchScreen` to `search/` and `MutshabehatLibraryScreen` to `mutshabehat/`.
- **Orchestrator check:** `./gradlew testDebugUnitTest`

### `T2-3` — Extract `qiraat` UI from `reader/QiraatUi.kt` (1,661 lines) into `qiraat/` package
- **Owned files:** `qiraat/*.kt` *(split into `QiraatWordSheet.kt`, `QiraatCompareDialog.kt`, `QiraatFilterSheet.kt`, `QiraatLegendDialog.kt`, `QiraatHubScreen.kt`, `MatnViewerScreen.kt`)*, `reader/QiraatUi.kt` *(deleted)*, `reader/ReaderScreen.kt`
- **Change:** Move Qiraat/Mutoon UI out of `reader/` and break the 1,661-line monolith into focused screens depending only on `foundation` + `qiraat` models.
- **Orchestrator check:** `./gradlew testDebugUnitTest`

### `T2-4` — Decouple `settings`, `reading`, `memorization`, and `backup` from `ReaderViewModel` & `cloud`
- **Owned files:** `settings/SettingsUi.kt`, `reading/KhatmaStatsUi.kt`, `memorization/MemorizationUi.kt`, `backup/BackupService.kt`, `backup/BackupUi.kt`, `reader/ReaderScreen.kt`
- **Change:** Inject `foundation` ports + navigation lambdas from `reader` instead of passing `ReaderViewModel` or calling `LiveSync` directly inside feature UIs.
- **Orchestrator check:** `./gradlew testDebugUnitTest`

### `T2-5` — Add automated package-boundary checker (`scripts/check_module_boundaries.py`)
- **Owned files:** `apps/android/scripts/check_module_boundaries.py` *(new)*
- **Do not touch:** `patch_approved_apk.py`, release scripts
- **Change:** Parse `package` and `import com.shazlka.qiraat.*` across `app/src/main/java` and fail non-zero on any import violating the DAG in `MODULES.md` §4–5. Wire into orchestrator checks for all future PRs.
- **Orchestrator check:** `python3 apps/android/scripts/check_module_boundaries.py && ./gradlew testDebugUnitTest`

---

## Phase 3 — Post-Fix Device Verification & Optional Gradle Split

### `T3-1` — Re-run device Perfetto / `gfxinfo` comparison against `T0-1` baseline
- **Owned files:** `apps/android/docs/modularization/baseline/perf-after.md` *(new)*
- **Change:** Repeat the exact 6 scenarios from `T0-1` on the same physical Android device and publish a before/after table verifying cold start, swipe jank, stats open, day-detail save, Mutshabehat search, and Qiraat Hub timings.

### `T3-2` *(Gated on owner decision to retire `patch_approved_apk.py`)* — Promote enforced packages to Gradle library modules
- **Change:** Split `:app` into `:core-foundation`, `:feature-*`, and `:app` composition root once `classes12.dex` patching is no longer required.
