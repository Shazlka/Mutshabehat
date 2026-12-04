# Qiraat Android Performance Audit

Source: `apps/android` (`com.shazlka.qiraat`), branch `claude/android-speed`.
Method: Static source audit (Phase A — docs only). **No real-device Perfetto / Macrobenchmark trace has been collected yet**; timings marked with `~` are static estimates based on query/loop complexity and comparable iOS measurements in `apps/ios/docs/modularization/baseline/perf.md`. Device verification is Task `P0-1` in `TASKS.md`.

All source paths are relative to `apps/android/app/src/main/java/com/shazlka/qiraat/` unless noted.

---

## 1. Status of the 4 iOS Speed Fixes on Android

Before listing all Android findings, here is the exact status of the four speed fixes already completed on iOS:

| # | iOS Fix | Android Affected? | Where on Android | How to Port / Fix |
|---|---|---|---|---|
| **1** | **Bookmark lookups cached per page** (`ReadingTracker.refreshBookmarksCache`, `apps/ios/Sources/Reading/ReadingTracker.swift:569-602`) | **PARTIAL — cache exists, but 4 gaps remain** | • `reading/ReadingTracker.kt:47-54, 90-95` already maintains `bookmarkedPages: Set<Int>` and `bookmarkedAyahs: Set<AyahKey>`.<br>• **Gap A:** `ReaderViewModel.kt:195` (`onPageSelected`) and `ReaderViewModel.kt:203` (`togglePageBookmark`) run a **full 77k-word SQLite `GROUP BY`** (`database.ayahLayout()`) on **Main** on every page turn and bookmark toggle!<br>• **Gap B:** `ReadingTracker.kt:343, 353` (`toggleAyahBookmark`/`togglePageBookmark`) still query SQLite (`db.isAyahBookmarked`/`db.isPageBookmarked`) on Main before toggling.<br>• **Gap C:** No per-page map (`ayahBookmarksByPage: Map<Int, Set<AyahKey>>`) or `bookmarksVersion` counter; `MushafPageCanvas` receives the entire global `Set<AyahKey>`.<br>• **Gap D:** `ReaderScreen.kt:383` and `ReadingUi.kt:49-51` call `tracker.allBookmarks()` synchronously on Main inside Compose composition. | 1. Replace `database?.ayahLayout()` in `ReaderViewModel.kt:195,203` with O(1) `quranIndex?.ayatOnPage(page)` (already loaded at init!).<br>2. Add `ayahBookmarksByPage: Map<Int, Set<AyahKey>>` + cached `allBookmarksList: List<QuranBookmark>` updated off-main inside `refreshBookmarksCache()`, and check in-memory sets in `toggle*Bookmark`.<br>3. Pass only `ayahBookmarksByPage[page].orEmpty()` to `MushafPageCanvas`. |
| **2** | **Reading streak calculation: 1 SQL read + pure civil-day integer arithmetic** (`QuranReadingDatabase+Activity.swift:178-273`, 65 ms → 0.8 ms on iOS) | **YES — exact same bug, PLUS extra write-on-read and O(N) string concat** | • `reading/QuranReadingDatabase.kt:357-406` (`recalculateStreaks`): reads all `reading_days`, calls `LocalDate.parse(dayStr)` per row in a loop, runs a redundant `SELECT COUNT(*)` (`fetchTotalReadingDays()` — identical to `days.size`!), **AND executes `INSERT INTO reading_metadata ... ON CONFLICT DO UPDATE` on every `calculateStreaks()` read**.<br>• `reading/ReadingTracker.kt:77-88` (`refreshStats()`): calls `calculateStreaks()` + 3 other SQLite queries **synchronously on Main** after every dwell tick that credits an ayah, including `SELECT COUNT(DISTINCT surah \|\| ':' \|\| ayah)` (`QuranReadingDatabase.kt:193-201`) even though `(khatma_id, surah, ayah)` is already the PRIMARY KEY! | 1. Port Howard Hinnant's `civilDayNumber(year, month, day)` integer parser (`streaks(sortedDayStrings, today)` — zero `LocalDate.parse`, zero allocations).<br>2. Use `days.size` instead of `fetchTotalReadingDays()`.<br>3. Only write `reading_metadata.longest_streak` when `newLongest > storedLongest` (and never during a read-only query).<br>4. Change `readAyahsCount` SQL to `SELECT COUNT(*) FROM khatma_read_ayahs WHERE khatma_id = ?`.<br>5. Move `refreshStats()` off Main onto `Dispatchers.IO` and deduplicate `StateFlow`/Compose state writes when values are unchanged. |
| **3** | **Cloud sync capture/fingerprint/compress off-main with read-only SQLite snapshot connection + lost-upload race fix** (`CloudProgress.swift:300-348`, `CloudAccount.swift:503-575`) | **YES — has BOTH main-thread lock contention AND the exact lost-upload race!** | • **Lock contention:** `CloudAccount.kt:489-503` and `SyncEngine.kt:229, 671-681` capture snapshots on `Dispatchers.IO`, but lock `synchronized(readingDb)` / `synchronized(database)` on the live writable handle instead of a read-only WAL snapshot connection — blocking any Main-thread DB read/write during sync.<br>• **Exact lost-upload race:** `CloudAccount.kt:444` sets `stamps[item] = databaseStamp(model, item)` **AFTER** awaiting `upload(...)` (lines 401/416/425). Any local write during the upload network call gets stamped as synced and silently dropped until another edit occurs! (`SyncEngine.kt:310` avoids the race by calling `stamps.remove(cacheKey)`, at the cost of extra work.)<br>• **Main-thread I/O in `CloudAccount` & `LiveSync`:** `CloudAccount.kt:48-61` runs `CloudCredentials.read()` (KeyStore + AES-GCM + file read) on Main at init; `CloudAccount.kt:287` (`readBaseline`) and `435-441` (`AtomicFile` baseline write) run on Main; `CloudAccount.kt:508-511` & `SyncEngine.kt:688-689` call `reloadFromDatabase()` on Main; `LiveSync.kt:193` calls `File.lastModified()/length()` via reflection every 2 s on Main! | 1. Add `captureReadOnlySnapshot(file)` in `SnapshotIO.kt` opening a short-lived `SQLiteDatabase.openDatabase(path, null, OPEN_READONLY)` with `BEGIN DEFERRED` (WAL readers never block the writer and require no `synchronized(db)` lock).<br>2. In `CloudAccount.kt:360-450`, capture `val stampBeforeCapture = databaseStamp(model, item)` **before** `snapshot(...)`, assign `stamps[item] = stampBeforeCapture` after upload, and refresh `stamps[item]` **only** after applying a remote change locally.<br>3. Move `readBaseline`, baseline `AtomicFile` writes, `CloudCredentials.read()`, `pendingLocalDatasets` stat checks, and `reloadFromDatabase()` SQLite reads to `Dispatchers.IO`. |
| **4** | **Reading Statistics screen: lazy rows, cached filter/counts/position, skip unchanged reloads** (`ReadingStatisticsView.swift`) | **PARTIAL — already `LazyColumn` + `produceState`, but has 7 Android-specific slow spots** | • `KhatmaStatsUi.kt:193-206, 572-583`: Re-opens `mushaf.sqlite` from disk **TWICE** on every open — once to rebuild a full `QuranIndex` (77k-word `GROUP BY`) even though `ReaderViewModel.quranIndex` already exists!<br>• `KhatmaStatsUi.kt:528-568` & `KhatmaStatsDailyProgress.kt:17`: Opens **3 separate SQLite connections** + 4 `synchronized(readingDb)` calls on every load.<br>• `SettingsUi.kt:50`: Passes `surahs = model.database?.surahs().orEmpty()` **from Main composition** (runs SQLite + creates new `List` every recomposition).<br>• `KhatmaStatsUi.kt:300, 1131-1137`: Recomputes `completedCount` and all 4 filter chip counts on every keystroke/recomposition.<br>• `KhatmaStatsUi.kt:140, 960`: `KhatmaStatsData`, `KhatmaStatsColors`, `KhatmaChartPoint` are plain `class`es (not `data class` / `@Immutable`), preventing Compose skipping and unchanged-reload skipping.<br>• `KhatmaStatsUi.kt:1009-1048, 1073`: Allocates `DashPathEffect`/`Brush` in `Canvas` `onDraw` and runs `LocalDate.parse` inside `DailyHistory` composition.<br>• **Critical Main-thread freeze:** `KhatmaStatsUi.kt:1978-2000` (`onSavePageSession`) opens and closes `mushaf.sqlite` **once per page on MAIN THREAD**! | 1. Pass existing `model.quranIndex` and cached `model.surahs` into `KhatmaStatsScreen` (eliminate both `MushafDatabase` re-opens and Main-thread `surahs()`).<br>2. Consolidate `loadKhatmaStats` + `loadDailyProgress` onto one read-only WAL transaction.<br>3. Make `KhatmaStatsData`/`KhatmaChartPoint` `data class` with `@Immutable` `KhatmaStatsColors`, precompute `SurahCounts` and formatted date strings off-main, and skip state emit when equal.<br>4. Cache `DashPathEffect` & `Brush` in `remember`.<br>5. Move `onSavePageSession` to `withContext(Dispatchers.IO)` and resolve pages via `quranIndex.ayatOnPage(p)` (zero DB opens!). |

---

## 2. Ranked Performance Findings (By Expected User Impact)

Severity tiers: **P0** (visible freeze / jank on core reading or common action), **P1** (repeated jank / dropped frames on active screens or startup), **P2** (jank on secondary screens, typing lag, or background contention).

### P0-1 — Full 77,429-word SQLite `GROUP BY` on MAIN THREAD on every page turn & bookmark toggle
- **Where:** `reader/ReaderViewModel.kt:195` (`onPageSelected`), `reader/ReaderViewModel.kt:203` (`togglePageBookmark`), calling `core/MushafDatabase.kt:106-114` (`ayahLayout()`), triggered by `reader/ReaderScreen.kt:91-93` (`LaunchedEffect(pagerState.currentPage)`).
- **Why it is slow:** On **every single page swipe**, `onPageSelected(page)` runs on `Dispatchers.Main.immediate` and calls `database?.ayahLayout()?.filter { it.page == page }`. `ayahLayout()` executes:
  ```sql
  SELECT surah, ayah, MIN(page), SUM(CASE WHEN char_type = 'word' THEN 1 ELSE 0 END)
  FROM words GROUP BY surah, ayah ORDER BY surah, ayah
  ```
  This scans all ~77,429 rows of `words` in the 56 MB `mushaf.sqlite`, builds a 6,236-element `List<AyahLayoutRow>`, and then filters it in Kotlin — **on the UI thread**, even though `ReaderViewModel.quranIndex` (`memorization/QuranIndex.kt`) already ran `ayahLayout()` once during startup (`ReaderViewModel.kt:154`) and has an O(1) map `ayatOnPage(page)`! Toggling a page bookmark (`ReaderViewModel.kt:203`) repeats the exact same full-table scan on Main.
- **Expected impact:** Multi-frame stall (~30–120 ms per swipe on mid-range Android devices) right as the `HorizontalPager` settles, directly causing page-turn stutter.
- **Concrete fix:** Replace `database?.ayahLayout()?.filter { it.page == page }?.map { it.key }` with `quranIndex?.ayatOnPage(page).orEmpty()` in both `onPageSelected` and `togglePageBookmark`.

### P0-2 — Synchronous QCF `.ttf` font asset loading on MAIN THREAD on every page turn (up to 7 TTFs per swipe)
- **Where:** `reader/ReaderScreen.kt:94` (`model.fontStore.prewarm(QcfFontStore.neighbourhood(page))`), `core/QcfFontStore.kt:19-25` (`prewarm`, `typeface`). Also `reader/QiraatUi.kt:54-61` (`rememberUthmanicFont()`).
- **Why it is slow:** `LaunchedEffect(pagerState.currentPage)` runs on `Dispatchers.Main`. Calling `fontStore.prewarm(page-2..page+4)` synchronously opens up to 7 APK font assets via `Typeface.createFromAsset(assets, "fonts/p$page.ttf")` under `@Synchronized` on the UI thread right during pager settle. In addition, `MushafPageCanvas.kt:137` calls `fonts.typeface(page)` synchronously on Main inside `onDraw` if not cached. Separately, `rememberUthmanicFont()` in `QiraatUi.kt:54-61` decodes `fonts/uthmanic_hafs.otf` from assets on Main every time a Qiraat sheet/dialog opens (no process-wide cache).
- **Expected impact:** 20–100+ ms UI thread stalls on fast page swiping and cold page jumps; frame drop when opening any Qiraat word card.
- **Concrete fix:**
  1. Launch `withContext(Dispatchers.IO) { model.fontStore.prewarm(QcfFontStore.neighbourhood(page)) }` inside `LaunchedEffect` (and preload the target page's font inside `ReaderViewModel.page(number)` on `Dispatchers.IO` before returning `LoadedPage`).
  2. Cache `uthmanic_hafs.otf` once in a singleton/holder inside `QcfFontStore` (loaded on `Dispatchers.IO`).

### P0-3 — `MushafPageCanvas` software layer + `invalidate()` storm + `PageLayout` rebuild & double glyph measurement inside `onDraw`
- **Where:**
  - `reader/MushafPageCanvas.kt:34` (`setLayerType(LAYER_TYPE_SOFTWARE, null)`).
  - `reader/MushafPageCanvas.kt:36-59` (12 property setters calling `invalidate()` unconditionally, without `if (field == value) return`).
  - `reader/ReaderScreen.kt:206-232` (`AndroidView(update = { ... })` re-assigns all 12 properties on every recomposition — chrome tap, bookmark icon, header update — AND calls `model.marks(loaded.number)` at line 213, which synchronously reads/parses `qiraat/page-NNN.json` on Main if evicted from the 16-entry LRU, AND calls `model.memorizationStore.statuses(loaded.number)` at line 217, allocating a new `Map` every recomposition).
  - `reader/MushafPageCanvas.kt:137-140` (`onDraw` constructs a new `PageLayout(...)`, measuring every word via `fonts.measureToken`), then line 169 calls `fonts.measureToken` a **second time** per word; lines 153, 168, 243, 249, 268, 271, 277 allocate `RectF`, `DashPathEffect`, and parse hex colors (`Color.parseColor`) inside the per-word draw loop.
- **Expected impact:** Heavy CPU rasterization on every single frame where chrome animates or pager recomposes; visible jank on toggling chrome, scrolling pager, or tapping marked words.
- **Concrete fix:**
  1. Guard every setter in `MushafPageCanvas` with `if (field == value) return` and split `layoutDirty` (page, width, height, font) from `overlayDirty` (marks, selection, bookmarks, search highlight, memo statuses).
  2. Cache `PageLayout` (and per-word measured widths) by `(pageNumber, width, height)` so `onDraw` never recomputes layout or double-measures glyphs unless size/page changed.
  3. Pre-parse all mark/theme colors and `DashPathEffect` once (not inside `onDraw`), reuse a single scratch `RectF`.
  4. Verify on-device whether `LAYER_TYPE_SOFTWARE` is actually required for `DashPathEffect`/QCF glyphs on `minSdk 26+` (hardware `Canvas` supports `drawText` and stroked paths on API 28+, or only use software for a tiny dotted-line helper if needed).
  5. Move `model.marks(page)` into `LoadedPage` (loaded on `Dispatchers.IO`, cached with the page and invalidated when `QiraatPreferences` change) and cache per-page memorization statuses.

### P0-4 — Reading dwell timer, page-turn DB writes, `refreshStats()` & streak calculation all run on MAIN THREAD
- **Where:**
  - `reading/ReadingTracker.kt:27, 104, 120-141, 153-209`: Runs on `viewModelScope` (`Dispatchers.Main.immediate`). Every 1-second tick that earns an ayah calls `recordEarnedAyahs()` -> `db.recordReading(...)` (SQLite write transaction) -> `refreshStats()` synchronously on Main.
  - `reading/ReadingTracker.kt:77-88` (`refreshStats()`): Executes 4 synchronous SQLite queries on Main (`readAyahsCount` with `COUNT(DISTINCT surah || ':' || ayah)`, `calculateStreaks()`, `completedKhatmasCount()`).
  - `reading/QuranReadingDatabase.kt:357-406` (`recalculateStreaks()`): Per-day `LocalDate.parse(dayStr)` loop + redundant `fetchTotalReadingDays()` query + **`INSERT INTO reading_metadata ... ON CONFLICT DO UPDATE` write on every read**.
  - `MainActivity.kt:64` & `ReaderViewModel.kt:216, 293`: `flushDwellForBackground()` runs synchronous SQLite writes on Main inside `ON_PAUSE` / `onCleared()`.
- **Expected impact:** Periodic micro-stutters every few seconds while reading a page, stalled page turns, and slow `ON_PAUSE` transitions; worsens linearly as `reading_days` and `khatma_read_ayahs` grow (on iOS this exact streak loop hit 65 ms).
- **Concrete fix:**
  1. Port iOS Fix #2 (`civilDayNumber` integer streak calculation, drop redundant `COUNT(*)`, write `longest_streak` only when strictly greater, change `readAyahsCount` to `SELECT COUNT(*)`).
  2. Dispatch all `QuranReadingDatabase` reads/writes in `ReadingTracker` onto a dedicated single-threaded IO dispatcher (`Dispatchers.IO.limitedParallelism(1)`), publishing immutable state snapshots back to Main only when values actually change.

### P0-5 — `KhatmaStatsDayDetailDialog.onSavePageSession` opens/closes `mushaf.sqlite` once per page on MAIN THREAD
- **Where:** `reading/KhatmaStatsUi.kt:1978-2000` calling `khatmaStatsResolvePageAyahs(context, p)` (`KhatmaStatsUi.kt:1338-1346`).
- **Why it is slow:** Unlike `onSaveSession` (which wraps its work in `withContext(Dispatchers.IO)`), `onSavePageSession` runs directly on the Main thread inside `for (p in p1..p2)` and calls `khatmaStatsResolvePageAyahs(context, p)` for **each page**, which calls `MushafDatabase.open(context)` -> SQLite query -> `close()` per iteration! Adding a 20-page session opens and closes the 56 MB `mushaf.sqlite` **20 times on the Main thread**, followed by `tracker.recordManualSession(...)` (SQLite write on Main) and `tracker.refreshStats()` (line 1884, 4 more SQLite queries on Main).
- **Expected impact:** Hard UI freeze (200 ms – 1+ s) when saving a multi-page reading session in Day Detail.
- **Concrete fix:** Run `onSavePageSession` inside `scope.launch(Dispatchers.IO)` and resolve page ayahs via the already-loaded `quranIndex.ayatOnPage(p)` (zero `MushafDatabase` opens).

### P1-1 — Cold startup eagerly parses `mutoon*.json`, `references.json`, `mutshabehat.sqlite`, and all Memorization records before showing Page 1
- **Where:** `reader/ReaderViewModel.kt:130-167`, `core/MatnLibrary.kt:18-65` (`MatnLibrary.fromAssets`, `QiraatReferenceStore.fromAssets`).
- **Why it is slow:** Before transitioning from `ReaderState.Loading` to `ReaderState.Ready` (so the user can see page 1), `ReaderViewModel.init` sequentially:
  1. Copies `mushaf.sqlite` (56 MB on first launch) and opens it.
  2. Parses `qiraat/catalog.json`.
  3. **Eagerly parses `mutoon.json`, `mutoon-symbols.json`, and `mutoon-sharh.json`** — and `MatnLibrary.fromAssets` validates symbol anchors using `BreakIterator` grapheme iteration across verses!
  4. **Eagerly parses `qiraat_references/references.json`** (multi-MB JSON).
  5. Copies and opens `mutshabehat.sqlite`.
  6. Runs `QuranIndex.load(db)` (77k-word `GROUP BY`).
  7. Opens `readingDb`, creates `ReadingTracker` (runs `refreshStats` + `refreshBookmarksCache`).
  8. Opens `memorizationDb` and loads all `memorization_ayahs` into RAM.
  9. Also `CloudAccount.get(context)` (`CloudAccount.kt:48-61`, called from `MainActivity.kt:79`) synchronously calls `CloudCredentials.read()` (AndroidKeyStore + AES-GCM + file I/O) on **Main** before the first frame!
- **Expected impact:** Long cold-start spinner (~0.8–2.5 s depending on device). None of Mutoon, References, Mutshabehat, or Memorization are needed to paint page 1.
- **Concrete fix:**
  1. Show `ReaderState.Ready` as soon as `mushaf.sqlite`, `catalog.json`, `QcfFontStore`, and `ReadingTracker` (initial page + lightweight cache) are ready.
  2. Lazily initialize `MatnLibrary`, `QiraatReferenceStore`, `SQLiteMutshabehatStore`, `MemorizationStore`, and `QuranIndex` on `Dispatchers.IO` (either in background after first frame or on first screen open).
  3. Restore `CloudCredentials` asynchronously off-main in `CloudAccount`.

### P1-2 — Direct SQLite queries & uncached O(N) computations inside Compose composition on MAIN THREAD
- **Where:**
  - `reader/ReaderScreen.kt:327`: `val surahs = model.database?.surahs().orEmpty()` runs SQLite on Main on every recomposition of the Memorization tab!
  - `reader/ReaderScreen.kt:381-383`: `model.database?.surahs()`, `model.database?.juzStartPages()`, and `model.readingTracker.allBookmarks()` run 3 SQLite queries on Main on every recomposition while Index dialog is open!
  - `settings/SettingsUi.kt:50`: `model.database?.surahs().orEmpty()` runs SQLite on Main on every recomposition while Reading Statistics is open from Settings!
  - `reading/ReadingUi.kt:49-51`: `tracker.allBookmarks(selectedFilter, searchQuery)` runs SQLite on Main inside `remember` on every keystroke in Bookmarks search!
  - `memorization/MemorizationUi.kt:43-45`: `store.snapshot` (iterates all 6,236 ayahs on Main whenever dirty), `store.streak` (**uncached** — runs `database.qualifyingDays()` SQLite query on Main on EVERY recomposition!), `store.suggestion` (**uncached** — groups all records on Main on EVERY recomposition!).
  - `memorization/MemorizationUi.kt:376, 506, 559, 589`: `store.apply(plan)`, `store.database.batches(100, 0)`, `store.undo(...)` run synchronously on Main; line 550 allocates a new `DateTimeFormatter` inside every `LazyColumn` row.
  - `backup/BackupUi.kt:100`: `readingStore.getOrCreateActiveKhatma()` runs SQLite on Main inside a `LazyColumn` item!
- **Expected impact:** Dropped frames during typing, scrolling, and opening Index/Bookmarks/Memorization/Backup/Statistics screens.
- **Concrete fix:**
  1. Cache immutable `surahs: List<SurahInfo>` and `juzStartPages: Map<Int, Int>` once inside `ReaderViewModel` (static mushaf metadata never changes).
  2. Cache `streak` and `suggestion` inside `MemorizationStore` alongside `snapshot` (computed off-main on mutation/reload), and move `apply`/`undo`/`batches` to `Dispatchers.IO`.
  3. Filter cached bookmarks list in memory with 200 ms debounce; move `BackupUi` stats/SAF export/import to `Dispatchers.IO`.

### P1-3 — `KhatmaStatsScreen` re-opens `mushaf.sqlite` twice & `reading.sqlite` 3+ times on every open, plus composition/draw overhead
- **Where:**
  - `reading/KhatmaStatsUi.kt:193-206` & `572-583`: Re-opens `MushafDatabase` from disk twice (including rebuilding a full 77k-word `QuranIndex` from scratch instead of reusing `ReaderViewModel.quranIndex`).
  - `reading/KhatmaStatsUi.kt:528-568` & `reading/KhatmaStatsDailyProgress.kt:17`: Opens 3 separate `SQLiteDatabase` handles + 4 `synchronized(readingDb)` reads per load.
  - `reading/KhatmaStatsUi.kt:140, 213-214, 300, 960, 1131-1137`: `KhatmaStatsData`, `KhatmaStatsColors`, `KhatmaChartPoint` are non-`data` / non-`@Immutable` classes; filter chip counts and completed surah count are recomputed on every recomposition.
  - `reading/KhatmaStatsUi.kt:1009-1048`: `BarChart` allocates `PathEffect.dashPathEffect`, `Brush.verticalGradient`, and formats labels inside `Canvas` `onDraw`.
  - `reading/KhatmaStatsUi.kt:1073, 1738-1740`: `LocalDate.parse` and `khatmaStatsFormatRanges` run in composition on every recomposition.
  - Also `reading/ReadingTracker.kt:422-433`: `surahProgressList` executes **N+1 = 114 separate SQLite queries** (not currently called by `KhatmaStatsUi`, but a latent trap for callers/tests).
- **Expected impact:** Noticeable delay (200–500 ms) opening Reading Statistics + dropped frames scrolling the 114-surah list or tapping chart bars.
- **Concrete fix:** Pass `quranIndex` and cached `surahs` from `ReaderViewModel`; consolidate `loadKhatmaStats` + `loadDailyProgress` into a single read-only WAL transaction; convert models to `data class` / `@Immutable`; precompute filter counts and formatted dates in the IO loader; hoist `DashPathEffect`/`Brush` out of `Canvas.onDraw`; rewrite `ReadingTracker.surahProgressList` to a single `GROUP BY surah` query.

### P1-4 — Cloud sync main-thread lock contention, lost-upload race, and 2-second main-thread stat polling
- **Where:**
  - `cloud/CloudAccount.kt:489-503` & `cloud/SyncEngine.kt:229, 671-681`: Snapshot capture acquires `synchronized(readingDb)` / `synchronized(database)` on the live writable DB handle instead of opening a read-only WAL snapshot connection.
  - `cloud/CloudAccount.kt:444`: Stamps `stamps[item]` **after** the upload network await -> **lost-upload race** (exact iOS Fix #3 bug).
  - `cloud/CloudAccount.kt:287, 435-441, 508-511` & `cloud/SyncEngine.kt:688-689`: `readBaseline`, `AtomicFile` baseline write, and `reloadFromDatabase()` run on Main thread.
  - `cloud/LiveSync.kt:193`: `SyncEngine.pendingLocalDatasets(account, model)` runs every 2 seconds on `Dispatchers.Main.immediate`, invoking reflection + `File.lastModified()` / `File.length()` stat syscalls on Main!
- **Expected impact:** Main-thread freezes whenever background sync overlaps with reading dwell writes; silent sync data lag from lost-upload race; unnecessary Main wakeups every 2 s.
- **Concrete fix:** Port iOS Fix #3 completely (read-only WAL `BEGIN DEFERRED` snapshot connection in `SnapshotIO.kt`, pre-capture `syncedStamp` in `CloudAccount.kt`, move baseline IO, `reloadFromDatabase()`, and `LiveSync` pending-dataset check to `Dispatchers.IO`).

### P1-5 — Mutshabehat search triggers ~1,150 N+1 SQLite queries per keystroke with ZERO debounce
- **Where:** `reader/Phase3Ui.kt:60` calling `mutshabehat/MutshabehatStore.kt:52-85` (`listGroups` -> `attach`).
- **Why it is slow:** Every character typed in `MutshabehatLibraryScreen` immediately triggers `listGroups(query)` with no debounce. Inside `attach`, for each of the ~251 groups it runs `SELECT ... FROM verses WHERE group_id = ?`, and for each verse (~900 verses) it runs `SELECT ... FROM parts WHERE verse_id = ?` — **~1,150 separate SQLite queries per keystroke**!
- **Expected impact:** Severe typing lag (several hundred ms per keystroke) on the Mutshabehat tab.
- **Concrete fix:**
  1. Replace the N+1 queries in `MutshabehatStore.attach` with 3 bulk queries (`groups`, `verses WHERE group_id IN (...)`, `parts WHERE verse_id IN (...)`) or load all groups once into memory and filter in Kotlin.
  2. Add a 200 ms `LaunchedEffect` debounce in `MutshabehatLibraryScreen` and run queries on `Dispatchers.IO`.

### P2-1 — `QiraatHub` reads & parses all 604 JSON files TWICE (1,208 asset opens), non-lazy Usul expansion, and uncached regex/search in composition
- **Where:**
  - `reader/ReaderViewModel.kt:268-277` (`prepareHub`) -> `core/QiraatIndexes.kt:21-61` (`QiraatSearchIndex.build` + `UsulIndex.build`).
  - `reader/QiraatUi.kt:1549-1557` (expands up to 200 `ListItem`s inside a single `LazyColumn` item via `forEach`).
  - `reader/QiraatUi.kt:1570` (`model.searchIndex?.word(query)` called directly in composition on every keystroke, no debounce; `core/QiraatPresentation.kt:66-68` `foldArabic` compiles **3 `Regex` objects per call**!).
  - `reader/QiraatUi.kt:1619-1620` (`MatnViewer` flattens all verses or calls `library.search(q)` directly in composition on every keystroke with no `remember` and no debounce).
  - `core/MatnLibrary.kt:89` (`QiraatReferenceStore.references(variant)` does a linear scan across all reference entries per variant card).
- **Expected impact:** Multi-second wait on first Qiraat Hub open; frame drops expanding Usul categories or typing in Qiraat Search / Mutoon Search.
- **Concrete fix:**
  1. Build `QiraatSearchIndex` and `UsulIndex` in a **single pass** over pages `1..604` (cutting 1,208 asset parses to 604).
  2. Hoist the 3 `Regex` patterns in `QiraatPresentation.kt:66-68` to top-level `private val` constants.
  3. Emit expanded Usul places as individual `LazyColumn` `items(...)` instead of `forEach` inside one `item`.
  4. Debounce Qiraat Search and Mutoon Search (200 ms) and execute off-main; index `QiraatReferenceStore` by `(surah, ayah)` map at load time.

### P2-2 — Synchronous SAF file I/O, JSON encoding/parsing, and N+1 SQLite export in `BackupUi` & `BackupService`
- **Where:** `backup/BackupUi.kt:38-41, 54-57, 162, 179` and `backup/BackupService.kt:32-33` (`batches.flatMap { database.events(it.id) }`, up to 1,000 queries).
- **Why it is slow:** SAF `openOutputStream`/`openInputStream`, `exportMemorizationToJson()` (with N+1 event queries), `parseExport`, and `importMemorizationJson` all run synchronously on Main inside launcher callbacks.
- **Expected impact:** 100–500 ms UI freeze (ANR risk on large history) during backup export/import.
- **Concrete fix:** Wrap SAF export/import in `scope.launch(Dispatchers.IO)` with a loading indicator, and fetch all `memorization_events` in a single `SELECT ... WHERE batch_id IN (...)` query.

### P2-3 — Minor Main-thread asset/prefs & Compose stability issues
- **`cloud/NativeSignIn.kt:221-227`:** Decodes `assets/qiraat-login.png` via `BitmapFactory.decodeStream` and reads `SharedPreferences` synchronously on Main inside `remember`. Move bitmap decode to `produceState` on `Dispatchers.IO`.
- **Unstable Compose params across screens:** `ReaderViewModel`, `ReadingTracker`, `MemorizationStore`, `CloudAccount`, `MushafDatabase`, and `List`/`Set`/`Map` parameters are passed directly into deeply nested composables without `@Immutable` wrappers or stable lambdas, widening recomposition scope whenever top-level state changes. Address per screen during speed/modularization tasks.
- **Dead / broken UI hooks discovered during audit (low-cost fixes to bundle):**
  - `MainActivity.kt:41`: `keepScreenAwake` toggle never updates `FLAG_KEEP_SCREEN_ON`.
  - `settings/SettingsUi.kt:313-324`: Opening "أبواب الأصول" from Settings before Qiraat Hub shows an empty list because `model.prepareHub()` was not triggered.
  - `reading/ReadingTracker.kt:79-81, 406`: `khatmaPercent` computed from `totalAyahsRead / 6236` vs `KhatmaStatsUi.kt:539` (`pagesRead / 604`); `ReadingTracker.kt:406` reads stale `activeKhatma.percentComplete` instead of recomputing.
