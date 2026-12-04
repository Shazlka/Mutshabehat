# Qiraat Android Feature Inventory (Zero-Feature-Loss Contract)

Source: `apps/android` (`com.shazlka.qiraat`, single Gradle module `:app`, Kotlin + Jetpack Compose, `minSdk 26`, `targetSdk 35`, `versionName = "0.4.5-firebase-delta"`), branch `claude/android-speed`.
Audited read-only against the iOS inventory in `apps/ios/docs/modularization/FEATURE_INVENTORY.md`.
All source paths below are relative to `apps/android/app/src/main/java/com/shazlka/qiraat/` unless stated otherwise.

**Scope & verification notes:**
- 59 of 61 main Kotlin files (17,225 of 17,389 lines) plus `app/build.gradle.kts`, `AndroidManifest.xml`, `strings.xml`, `scripts/patch_approved_apk.py`, `scripts/prepare_assets.py`, and 9 core unit test files were read in full.
- Two helper files remain with **unverified filenames** (no directory listing tool was used in Phase A):
  1. `search/<unverified>.kt` (124 lines) — defines `advancedSurahMetadata` (referenced by `search/QuranSearchEngine.kt:68,82,86` and `reader/Phase3Ui.kt:111,163`).
  2. `cloud/<unverified>.kt` (40 lines) — minor helper in `cloud/` (no symbols missing from the 13 read `cloud/*.kt` files).
- Unit test status is **unverified** (Phase A is docs-only; no Gradle build or test was executed).

---

## 0. Global Tables (Storage, Assets, Gestures, Timers, Build Flags, Invariants)

### 0.1 SharedPreferences Files & Keys (Verbatim)

| Prefs file | Key | Default | Owner (file:line) | Meaning | iOS counterpart |
|---|---|---|---|---|---|
| `reader` | `mushaf1441:last-page:v1` | `1` (clamped `1..604`) | `core/Navigation.kt:23-39`, `reader/ReaderViewModel.kt:109` | Last visited mushaf page | `mushaf1441:last-page:v1` (exact) |
| `reader` | `qiraat.enabled` | `true` | `core/QiraatModels.kt:129-145` (`QiraatPreferences`) | Qiraat marks layer on/off | `mushaf1441:reader-layer:v1` (diff key) |
| `reader` | `qiraat.filter` | `"all"` | `core/QiraatModels.kt:129-145` | Selected reader/narrator filter (`all`, `reader:<id>`, `narrator:<id>`) | `mushaf1441:qiraat-filter:v1` (diff key) |
| `reader` | `qiraat.farsh-only` | `false` | `core/QiraatModels.kt:129-145` | Hide usul marks (farsh only) | `mushaf1441:qiraat-hide-usul:v1` (diff key) |
| `reader` | `qiraat.hidden-usul` | `emptySet()` | `core/QiraatModels.kt:129-145` | Hidden usul category codes (StringSet) | `mushaf1441:qiraat-hidden-usul-categories:v1` (diff key) |
| `reader_settings` | `mushaf1441:theme:v1` | `"system"` | `settings/SettingsModels.kt:68-73` | Theme: `system`, `light`, `dark`, `whitePage`, `blackPage` | `mushaf1441:theme:v1` (exact) |
| `reader_settings` | `app:language:v1` | `"ar"` | `settings/SettingsModels.kt:74-79` | App language: `ar`, `en` (currently only wired to `NativeSignIn.kt:221-224`; main UI is hardcoded Arabic) | `app:language:v1` (partial) |
| `reader_settings` | `reader:keep-screen-awake` | `true` | `settings/SettingsModels.kt:80-83` | Keep screen awake toggle (**currently unwired** — `MainActivity.kt:41` sets `FLAG_KEEP_SCREEN_ON` unconditionally) | `mushaf:keepScreenAwake` (diff key, bug) |
| `reader_settings` | `reader:auto-hide-footer` | `false` | `settings/SettingsModels.kt:84-87` | Auto-hide chrome/footer after 10 s | `mushaf:autoHidesFooter` (diff key) |
| `reading_chart` | `reading.chart.metric` | `"ayahs"` | `reading/KhatmaStatsUi.kt:72-93` | Statistics chart metric (`ayahs`, `pages`, `juz`) | `reading.chart.metric` (exact) |
| `reading_chart` | `reading.chart.range` | `14` | `reading/KhatmaStatsUi.kt:72-93` | Statistics chart range (`7`, `14`, `30`) | `reading.chart.range` (exact) |

### 0.2 SQLite Databases, Files & Encrypted Storage

| Store | Concrete Android path | Owner class | Schema / contents | iOS counterpart |
|---|---|---|---|---|
| `mushaf.sqlite` (read-only) | Asset `data/mushaf.sqlite` copied once to `noBackupFilesDir/mushaf.sqlite` (`ReaderViewModel.kt:50-55`) | `core/MushafDatabase.kt` | Schema v2 (`meta.schema_version = 2`): `meta`, `pages`, `words`, `surahs`, `decorations`, `quran_ayah_search`, `quran_word_search`, `quran_search_aliases` | Bundle `mushaf.sqlite` |
| `mutshabehat.sqlite` | Asset `data/mutshabehat.sqlite` copied once to `noBackupFilesDir/mutshabehat.sqlite` (`ReaderViewModel.kt:50-55`) | `mutshabehat/MutshabehatStore.kt` (`SQLiteMutshabehatStore`) | WAL, `foreign_keys=ON`: `groups`, `verses`, `parts`, `automated_groups`, `group_deletions`. Always global (not per-account). | `App Support/mutshabehat.sqlite` |
| `mushaf_reading.sqlite` | Guest: `getDatabasePath("mushaf_reading.sqlite")` (`databases/`); Account: `noBackupFilesDir/cloud-accounts/<sha256(issuer\|uid)>/mushaf_reading.sqlite` (`ReaderViewModel.kt:58`, `CloudAccount.kt:120-130`). *Note:* unused `QuranReadingDatabase.open(Context)` (`QuranReadingDatabase.kt:82`) points to `filesDir` (mismatch trap). | `reading/QuranReadingDatabase.kt` | WAL, `foreign_keys=ON`: `bookmarks`, `khatmas`, `khatma_read_ayahs` (`ON DELETE CASCADE`), `reading_days`, `reading_days_legacy`, `reading_activity_events`, `reading_metadata`, `reading_deletions` | `mushaf_reading.sqlite` (guest or `CloudAccounts/<hash>/`) |
| `mushaf_memorization.sqlite` | Guest: `getDatabasePath("mushaf_memorization.sqlite")`; Account: `noBackupFilesDir/cloud-accounts/<sha256(issuer\|uid)>/mushaf_memorization.sqlite` (`ReaderViewModel.kt:58`). *Note:* unused `SQLiteMemorizationDatabase.open(Context)` (`MemorizationDatabase.kt:52`) points to `filesDir`. | `memorization/MemorizationDatabase.kt` (`SQLiteMemorizationDatabase`) | WAL, `foreign_keys=ON`, `memorization_meta.schema_version = 1`: `memorization_ayahs`, `memorization_batches`, `memorization_events` (`ON DELETE CASCADE`), `memorization_goals`, `memorization_meta` | `mushaf_memorization.sqlite` (guest or `CloudAccounts/<hash>/`) |
| Cloud session file | `noBackupFilesDir/qiraat-cloud-session` | `cloud/CloudCredentials.kt` | AES-256-GCM encrypted JSON (`accountId`, `accessToken`, `refreshToken`, `expiresAtEpochSeconds`, `issuer`, `email`, `name`), key alias `com.shazlka.qiraat.cloud.session` in `AndroidKeyStore` | Keychain (`com.shazlka.qiraat.cloud` / `session`) |
| Cloud sync state files | `noBackupFilesDir/cloud-accounts/<sha256(issuer\|uid)>/` | `cloud/CloudAccount.kt`, `cloud/SyncEngine.kt`, `cloud/SnapshotIO.kt` | `setup-completed`, `<dataset>-baseline.json` (`{revision, fingerprint}`), `<dataset>-snapshot.bin` (QZD1), `khatma-deletions.json` | `CloudAccounts/<hash>/*` |
| Backup files | User-selected SAF `Uri` (`CreateDocument` / `OpenDocument`) | `backup/BackupService.kt`, `backup/BackupUi.kt` | Export/import `memorization.json` via UI; `BackupService.buildBackupManifest` supports `memorization.sqlite`, `reading.sqlite`, `memorization.json` + SHA-256 manifest | Files-folder `Backups/{latest,history,shared}` |

### 0.3 Bundled Assets (`app/src/main/assets/`, prepared by `scripts/prepare_assets.py`)

| Asset path | Contents | Loaded by | Notes |
|---|---|---|---|
| `data/mushaf.sqlite` | ~56 MB Mushaf DB (schema v2) | `ReaderViewModel.kt:132` -> `MushafDatabase` | Copied once to `noBackupFilesDir` |
| `data/mutshabehat.sqlite` | ~1.3 MB seeded Mutshabehat DB | `ReaderViewModel.kt:139` -> `SQLiteMutshabehatStore` | Copied once to `noBackupFilesDir` |
| `fonts/p1.ttf` .. `fonts/p604.ttf` | 604 QCF V2 per-page TrueType fonts (converted from woff2) | `core/QcfFontStore.kt` | LRU cache of 16 `Typeface`s |
| `fonts/uthmanic_hafs.otf` | KFGQPC Uthmanic Script HAFS font | `reader/QiraatUi.kt:54-61` (`rememberUthmanicFont`) | Loaded per sheet open (no global cache) |
| `qiraat/catalog.json` + `qiraat/page-001.json` .. `page-604.json` | Bundled Qiraat dataset | `core/QiraatStore.kt` | Read-only from assets; LRU cache of 16 pages; no live web sync |
| `qiraat_mutoon/{mutoon.json, mutoon-symbols.json, mutoon-sharh.json}` | Shatibiyyah, Durrah, Tayyibah texts, symbol annotations, sharh | `core/MatnLibrary.kt` | Eagerly parsed on startup (`ReaderViewModel.kt:137`) |
| `qiraat_references/references.json` | Scholarly references per variant | `core/MatnLibrary.kt` (`QiraatReferenceStore`) | Eagerly parsed on startup (`ReaderViewModel.kt:138`) |
| `qiraat-login.png` | Sign-in hero image (optional) | `cloud/NativeSignIn.kt:226` | Decoded via `BitmapFactory` on Main |

### 0.4 Gestures & Interactions

| Gesture | Where | Behavior | Source (file:line) | iOS parity |
|---|---|---|---|---|
| Horizontal swipe | Mushaf `HorizontalPager` (RTL) | Slide page turn (pages 1..604, page 1 on right) | `reader/ReaderScreen.kt:175-184` | Matches `RDR-002`, `RDR-004` (no page curl `RDR-003`) |
| Single tap on page | `MushafPageCanvas` | Toggle top/bottom chrome; tap marked word opens `QiraatWordSheet` | `reader/MushafPageCanvas.kt:308-357`, `reader/ReaderScreen.kt:219-230` | Matches `RDR-046`, `RDR-101` |
| Long press on marked word | `MushafPageCanvas` | Opens `QiraatPeekDialog` (alert dialog, not slide-across peek) | `reader/MushafPageCanvas.kt:308-357`, `reader/ReaderScreen.kt:225-227` | Partial vs `RDR-102` (no hold-and-slide) |
| Long press on unmarked ayah | `MushafPageCanvas` | Opens Ayah Actions bottom sheet (ayah bookmark toggle, page bookmark toggle, mark read in khatma, set memorization status) | `reader/ReaderScreen.kt:228-230, 396-463` | Partial vs `RDR-070`, `MEM-018` (no range-pill) |
| Tap on footer Qiraat/More buttons | `ReaderBottomBar` | Opens dropdown/popup menus (tap-only; no touch-down slide-up) | `reader/ReaderBottomBar.kt:1-582` | Partial vs `RDR-041`, `RDR-042` |
| Horizontal swipe on surah row | `KhatmaStatsUi` | Swipe-to-mark-surah-completed (`SwipeableSurahRow`) | `reading/KhatmaStatsUi.kt:1168-1274` | Matches `RDG-008` |
| Tap chart bar | `KhatmaStatsUi` `BarChart` | Selects day bar and displays tooltip summary | `reading/KhatmaStatsUi.kt:990-1065` | Matches `RDG-018` |

### 0.5 Background Loops, Timers & Lifecycle Hooks

| ID | Timer / Loop | Interval / Trigger | Source (file:line) | Purpose | iOS counterpart |
|---|---|---|---|---|---|
| ATMR-1 | Dwell tick loop | 1.0 s (`delay(1000L)`) on `viewModelScope` | `reading/ReadingTracker.kt:120-141` | Proportional ayah dwell credit across page (`30 s` full page, min `1 s`, cap `300 s`) | `TMR-1`, `TMR-2`, `TMR-14` |
| ATMR-2 | Chrome auto-hide timer | 10 s (`delay(10_000L)`) in `LaunchedEffect` | `reader/ReaderScreen.kt:99-105` | Auto-hide header/footer when `autoHideFooter == true` | `RDR-022`, `RDR-044` |
| ATMR-3 | Reading write sync debounce | 1.5 s (`LiveSync.scheduleKhatmaSync`) / 2.0 s (`CloudAccount.scheduleSync`) | `cloud/LiveSync.kt:54-69`, `cloud/CloudAccount.kt:252-270` | Debounced cloud push after reading writes | `TMR-3`, `TMR-4` |
| ATMR-4 | Memorization write sync debounce | 1.5 s (`LiveSync.scheduleMemorizationSync`) | `cloud/LiveSync.kt:71-86` | Debounced cloud push after memorization writes | `TMR-4`, `MEM-035` |
| ATMR-5 | Foreground live sync loop | 2.0 s tick checking pending local changes; remote poll every 30 s → 60 s → 120 s (Firebase backoff) or 5 s (Neon) | `cloud/LiveSync.kt:175-228` | Continuous foreground sync & remote change polling | `TMR-5` |
| ATMR-6 | Screen-appear sync | Throttled (`>= 10 s` since last sync) | `cloud/LiveSync.kt:96-114` | Sync on Statistics / Memorization appear | `TMR-6` |
| ATMR-7 | Activity pause/stop flush | `ON_PAUSE` → `flushDwellForBackground()`; `ON_STOP` → `LiveSync.flushOnBackground()` + `cloudAccount.flushPendingSync()` | `MainActivity.kt:61-75` | Persist reading dwell & push pending cloud changes | `TMR-7`, `RDR-024` |
| ATMR-8 | Activity resume refresh | `ON_RESUME` → `resumeCurrentPage()` + `LiveSync.syncNow()` | `MainActivity.kt:61-75` | Resume dwell timer & sync on foreground | `RDG-004`, `RDR-024` |
| ATMR-9 | Search debounce | 200 ms (`delay(200)`) in `QuranSearchScreen` only | `reader/Phase3Ui.kt:129-135` | Debounce Quran ayah search (missing in Mutshabehat, Bookmarks, Qiraat search, Mutoon search) | `TMR-13` |

### 0.6 Deep Links, Manifest & BuildConfig Flags

| Item | Value / Name | Source (file:line) | Notes |
|---|---|---|---|
| Permissions | `android.permission.INTERNET` only | `app/src/main/AndroidManifest.xml:4` | No storage/location/notification permissions |
| App backup flag | `android:allowBackup="false"`, `android:supportsRtl="true"` | `AndroidManifest.xml:6-13` | Prevents Android Auto Backup from leaking/corrupting SQLite |
| OAuth deep link | `com.shazlka.qiraat://cloud/callback` (`singleTask`) | `AndroidManifest.xml:25-32`, `MainActivity.kt:46-51` | Legacy Neon OAuth Custom Tabs callback |
| `BuildConfig.QIRAAT_FIREBASE_API_KEY` | From `-PQIRAAT_FIREBASE_API_KEY` Gradle prop (read from `apps/ios/Config.xcconfig`) | `app/build.gradle.kts:31-37` | Selects Firebase mode when starting with `"AIza"` |
| `BuildConfig.QIRAAT_CLOUD_ORIGIN` / `ISSUER` / `CLIENT_ID` | Gradle props with Debug defaults; empty in Release unless set | `app/build.gradle.kts:31-37` | Legacy Neon OAuth fallback |
| `classes12.dex` patch pipeline | `scripts/patch_approved_apk.py` patches `SyncEngine`, `LiveSync`, `FirebaseProgress`, `ProgressDelta`, `SnapshotIO`, `NativeSignIn`, `FirebaseV13Bridge`, `KhatmaStatsUi` onto approved base APK | `scripts/patch_approved_apk.py`, `cloud/SyncEngine.kt:1-40` | **Critical constraint:** `SyncEngine` uses reflection on `CloudAccount` & `ReaderViewModel` |

### 0.7 Sync & Data Invariants (Must Survive Speed Fixes & Modularization)

| ID | Invariant | Android Enforcement (file:line) | Matches iOS |
|---|---|---|---|
| AINV-1 | No `INSERT OR REPLACE` on `khatmas` or `memorization_batches` (would trigger `ON DELETE CASCADE` on child rows). Incremental apply uses `UPDATE`, then `INSERT` if 0 rows affected. | `cloud/SnapshotIO.kt:142-220` | Matches `INV-1` |
| AINV-2 | Incremental `applyChanges` verifies exact per-table row counts before `COMMIT`; mismatch throws and rolls back. | `cloud/SnapshotIO.kt:190-218` | Matches `INV-2` |
| AINV-3 | Full `replace` runs inside a transaction, deleting child tables in reverse order before inserting parents. | `cloud/SnapshotIO.kt:95-140` | Matches `INV-3` |
| AINV-4 | Snapshot columns are explicit by name (`ProgressDataset.columns`), never `SELECT *`; primary keys explicit. | `cloud/ProgressDelta.kt:1-120`, `cloud/SnapshotIO.kt:20-90` | Matches `INV-4` |
| AINV-5 | `memorization_events` synced logically by `(batch_id, surah, ayah)` (AUTOINCREMENT `id` stripped/remapped). | `cloud/SnapshotIO.kt:160-185` | Matches `INV-5` |
| AINV-6 | `memorization_meta` syncs only keys `milestones_seen` and `quran_completed_at`. | `cloud/SnapshotIO.kt:40-48` | Matches `INV-6` |
| AINV-7 | Wire blob `QZD1` magic (raw deflate, 32 MiB cap), Firestore schema v2 (`chunkSize = 512 KiB`, `maxChunks = 32`, `maxDeltaBytes = 768 KiB`, `compactionThreshold = 20`), canonical RFC 8259 sorted JSON SHA-256 fingerprint — **must match iOS byte-for-byte**. | `cloud/ProgressDelta.kt:350-623`, `cloud/FirebaseProgress.kt:35-60` | Matches `INV-9`, `CLD-024` |
| AINV-8 | Bookmarks and `reading_metadata` are local-only (not included in Firebase/Neon snapshots). | `cloud/SnapshotIO.kt:20-55` | Matches `INV-10` |
| AINV-9 | `SyncEngine` reflection contract: `CloudAccount` and `ReaderViewModel` member names/signatures called via reflection in `cloud/SyncEngine.kt` must remain intact while the `classes12.dex` patch workflow is active. | `cloud/SyncEngine.kt:50-120, 660-704`, `cloud/FirebaseV13Bridge.kt` | Android-only |

---

## 1. APP — App Shell, Composition Root & Navigation

| ID | Feature | UI Trigger | Android File(s) | Persisted State | iOS Parity |
|---|---|---|---|---|---|
| AAPP-01 | Single-activity entry point (`MainActivity`) with edge-to-edge RTL layout, `QiraatTheme`, lifecycle observers | App launch | `MainActivity.kt:25-119`, `ui/QiraatTheme.kt` | none | Matches `APP-001` |
| AAPP-02 | Account-scoped `ReaderViewModel` recreation keyed on `cloudAccount.accountId` | Launch / sign-in / sign-out | `MainActivity.kt:78-115` | Per-account dir | Matches `APP-002` |
| AAPP-03 | Loading spinner (`ReaderState.Loading`) & error/retry state (`ReaderState.Failed`) | Cold start / DB failure | `reader/ReaderScreen.kt:60-78` | none | Matches `APP-003`, `APP-004` |
| AAPP-04 | First-login setup gate (`CloudAccountScreen(isSetup = true)`) when `cloudAccount.preparing` | First sign-in | `MainActivity.kt:85-95`, `cloud/CloudAccountScreen.kt` | `setup-completed` | Matches `APP-005` |
| AAPP-05 | Asset extraction (`mushaf.sqlite`, `mutshabehat.sqlite` copied once to `noBackupFilesDir`) and store initialization | Launch | `reader/ReaderViewModel.kt:50-55, 130-167` | `noBackupFilesDir/` | Matches `APP-007`, `APP-012` |
| AAPP-06 | Bundled Qiraat, Mutoon (`MatnLibrary`), and References (`QiraatReferenceStore`) loading | Launch (eager) | `reader/ReaderViewModel.kt:135-138`, `core/QiraatStore.kt`, `core/MatnLibrary.kt` | Bundled assets only (no live overlay) | Partial vs `APP-009..011` (no live/imported overlay) |
| AAPP-07 | In-memory 12-page Mushaf cache (`LruCache(12)`) and 16-font QCF cache | Reading / paging | `reader/ReaderViewModel.kt:88, 175-182`, `core/QcfFontStore.kt:12-30` | Memory | Matches `APP-013`, `APP-008` |
| AAPP-08 | OAuth deep link handler (`com.shazlka.qiraat://cloud/callback`) | Custom Tabs redirect | `MainActivity.kt:46-51` | Session | Matches `CLD-009` |
| AAPP-09 | Top-level tab navigation inside `ReaderScreen`: `Reader`, `Mutshabehat`, `Search`, `Memorization` (plus full-screen/modal `Settings`, `KhatmaStats`, `Bookmarks`, `CloudAccount`, `Backup`, `QiraatHub`, `Mutoon`) | Footer / menus | `reader/ReaderScreen.kt:40-58, 300-395`, `reader/ReaderBottomBar.kt` | Memory | Matches `RDR-037..043`, `RDR-108` |

---

## 2. RDR — Mushaf Reader, Pager, Canvas & Chrome

| ID | Feature | UI Trigger | Android File(s) | Persisted State | iOS Parity |
|---|---|---|---|---|---|
| ARDR-01 | Mushaf page rendering via custom `View` (`MushafPageCanvas`) using `PageLayout` + per-page QCF V2 `.ttf` fonts, surah banner drawing, basmala, ayah end markers | Reader | `reader/MushafPageCanvas.kt:1-362`, `core/PageLayout.kt:1-215`, `core/QcfFontStore.kt` | none | Matches `RDR-001`, `RDR-015` (single banner style; iOS has 6 selectable) |
| ARDR-02 | RTL horizontal slide pager (604 pages, page 1 on right) | Swipe horizontally | `reader/ReaderScreen.kt:175-245` | `mushaf1441:last-page:v1` | Matches `RDR-002`, `RDR-004`, `RDR-023` (no page curl `RDR-003`, no iPad spread `RDR-006`) |
| ARDR-03 | Neighbour QCF font prewarm (`page-2..page+4`) on page change | Page turn | `reader/ReaderScreen.kt:94`, `core/QcfFontStore.kt:19-25` | Memory | Matches `RDR-009` |
| ARDR-04 | Page-bookmark ribbon & ayah-bookmark indicator drawn on page | Bookmarked page/ayah | `reader/MushafPageCanvas.kt:210-235` | `bookmarks` table | Matches `RDR-016` |
| ARDR-05 | Memorization status dots under ayah-end markers | Memorization data present | `reader/MushafPageCanvas.kt:188-208`, `reader/ReaderScreen.kt:217` | `memorization_ayahs` | Matches `RDR-017` (always on; no iOS toggle `MEM-027/028`) |
| ARDR-06 | Search-hit word highlighting after jumping from Search | Tap search result | `reader/MushafPageCanvas.kt:175-186`, `reader/ReaderScreen.kt:218` | Memory | Matches `RDR-018` |
| ARDR-07 | Qiraat marks drawn on page: farsh colored bar, dotted underline (dhul-wajhayn), multi-usul dot, imalah/taqlil dot/ring | Qiraat layer enabled | `reader/MushafPageCanvas.kt:238-295`, `core/QiraatMarks.kt:1-150` | `qiraat.*` prefs | Matches `RDR-100` |
| ARDR-08 | Top bar: surah title (taps to Index), page number, juz/hizb/rub text, Khatma progress pill (taps to Statistics), Qiraat filter pill (taps to Filter sheet) | Tap page to show chrome | `reader/ReaderScreen.kt:247-299` | none | Matches `RDR-030..034` (no iPad vertical rail `RDR-036`) |
| ARDR-09 | Bottom bar with Index, Search, Bookmarks, Qiraat menu, More menu (Mutshabehat, Memorization, Mutoon), Settings | Tap page to show chrome | `reader/ReaderBottomBar.kt:1-582` | none | Matches `RDR-037..043` |
| ARDR-10 | Chrome toggle on single tap + optional 10 s auto-hide | Tap page / wait 10 s | `reader/ReaderChromeTap.kt:1-20`, `reader/ReaderScreen.kt:99-105` | `reader:auto-hide-footer` | Matches `RDR-022`, `RDR-046` |
| ARDR-11 | Theme support: `system`, `light`, `dark`, `whitePage`, `blackPage` (with matching Mushaf paper/ink/gold colors) | Settings > Theme | `settings/SettingsModels.kt:1-55`, `ui/QiraatTheme.kt:1-76`, `reader/MushafPageCanvas.kt:61-95` | `mushaf1441:theme:v1` | Matches `RDR-020`, `DSN-012` |
| ARDR-12 | Keep screen awake (`FLAG_KEEP_SCREEN_ON`) | Launch / Settings | `MainActivity.kt:41`, `settings/SettingsUi.kt:138-142` | `reader:keep-screen-awake` (bug: window flag always on) | Partial vs `RDR-021`, `RDG-005` |
| ARDR-13 | Index dialog: 3 tabs (السور / الأجزاء / الفواصل) with jump-to-page | Top bar title / footer Index | `reader/ReaderScreen.kt:340-395` | `bookmarks` table | Matches `RDR-050`, `RDR-053`, `RDR-054` (no surah progress filter in Index `RDR-051`) |
| ARDR-14 | Long-press unmarked ayah -> Ayah Actions bottom sheet (toggle ayah bookmark, toggle page bookmark, mark ayah read in Khatma, set Memorization status) | Long press ayah | `reader/ReaderScreen.kt:396-463` | `bookmarks`, `khatma_read_ayahs`, `memorization_ayahs` | Partial vs `RDR-070`, `MEM-018` |
| ARDR-15 | Khatma completion celebration dialog when reaching 6,236 ayahs | Auto on khatma completion | `reading/ReadingUi.kt:210-277`, `reading/ReadingTracker.kt:310-335` | `khatmas`, `reading_metadata.completed_khatmas` | Matches `RDR-058`, `RDG-007` |

---

## 3. QRT — Qiraat Layer, Word Sheet, Hub, Legend, Compare & Mutoon

| ID | Feature | UI Trigger | Android File(s) | Persisted State | iOS Parity |
|---|---|---|---|---|---|
| AQRT-01 | Qiraat layer on/off toggle | Footer Qiraat menu / Settings | `core/QiraatModels.kt:129-145`, `reader/ReaderBottomBar.kt`, `settings/SettingsUi.kt:155-165` | `qiraat.enabled` | Matches `QRT-001`, `RDR-082` |
| AQRT-02 | Reader / narrator filter picker (All, 10 readers, 20 narrators with unambiguous naming — never bare «خلف») | Top bar chip / Qiraat menu / Settings | `reader/QiraatUi.kt:1050-1200`, `core/QiraatPresentation.kt:1-120` | `qiraat.filter` | Matches `QRT-003..005`, `RDR-083` |
| AQRT-03 | Hide Usul (farsh-only) toggle & per-category Usul hide toggles | Settings / Qiraat preferences | `core/QiraatModels.kt:135-145`, `settings/SettingsUi.kt:166-195, 313-345` | `qiraat.farsh-only`, `qiraat.hidden-usul` | Matches `RDR-084`, `RDR-086` (bug: `SettingsUi:313` doesn't call `prepareHub()` first) |
| AQRT-04 | Word sheet (`QiraatWordSheet`): variant cards (farsh), ruling cards (usul), classification pills, attribution chips, multi-word span headings, prev/next marked-word stepping | Tap marked word | `reader/QiraatUi.kt:100-690`, `core/QiraatPresentation.kt:1-321` | none | Matches `QRT-010..016`, `RDR-101`, `RDR-103` |
| AQRT-05 | Scholarly references row on word card (`QiraatReferenceStore`) | Word sheet | `reader/QiraatUi.kt:540-620`, `core/MatnLibrary.kt:70-100` | Bundled `qiraat_references/references.json` | Matches `QRT-017` |
| AQRT-06 | Compare two readers dialog (`QiraatCompareDialog`) at selected word | Word sheet > Compare | `reader/QiraatUi.kt:750-980` | none | Matches `QRT-018` |
| AQRT-07 | Marked-word peek dialog (`QiraatPeekDialog`) | Long press marked word | `reader/QiraatUi.kt:692-748` | none | Partial vs `RDR-102` (modal dialog, not slide-across peek) |
| AQRT-08 | Qiraat Legend dialog (marks / readers / usul tabs) | Footer Qiraat menu > Legend | `reader/QiraatUi.kt:1202-1370` | none | Matches `QRT-030` |
| AQRT-09 | Page Summary dialog (all marked words on current page, tap to open word sheet) | Footer Qiraat menu > Page summary | `reader/QiraatUi.kt:1372-1460` | none | Matches `QRT-031` |
| AQRT-10 | Qiraat Hub: Usul Index tab (23 categories & places with jump-to-page) + Qiraat Search tab (word / reader / usul) | Footer Qiraat menu > Search / Usul | `reader/QiraatUi.kt:1462-1595`, `core/QiraatIndexes.kt:1-107`, `reader/ReaderViewModel.kt:268-277` | Memory (`prepareHub`) | Matches `QRT-032`, `QRT-033` |
| AQRT-11 | Mutoon viewer (`MatnViewer`): 3 books (الشاطبية، الدرة، طيبة النشر), chapters, verses, sharh commentary, red symbol annotations, in-matn search | More menu > المتون | `reader/QiraatUi.kt:1597-1661`, `core/MatnLibrary.kt:1-69` | Bundled `qiraat_mutoon/*.json` | Matches `QRT-050..055` (no live pull-to-refresh `QRT-056`, no persisted symbol toggle `mutoon:symbols:v1`) |

---

## 4. MUT — Mutshabehat (Similar Verses)

| ID | Feature | UI Trigger | Android File(s) | Persisted State | iOS Parity |
|---|---|---|---|---|---|
| AMUT-01 | Mutshabehat library screen (search bar, favourite filter, group cards, verse diff highlighting, tap verse to jump to page) | More menu > المتشابهات | `reader/Phase3Ui.kt:25-105`, `mutshabehat/MutshabehatStore.kt:1-121`, `mutshabehat/MutshabehatModels.kt:1-47` | `noBackupFilesDir/mutshabehat.sqlite` | Partial vs `MUT-001..007, 017, 019` (no magazine layout, no surah filter, no automated tab) |
| AMUT-02 | Word-level Arabic diff algorithm (`ArabicDiff`) highlighting shared / diff / addition / unique parts | Group card / detail | `mutshabehat/ArabicDiff.kt:1-106` | none | Matches `MUT-018` |
| AMUT-03 | Toggle group favourite (`toggleFavorite`) | Group card star | `mutshabehat/MutshabehatStore.kt:87-96`, `reader/Phase3Ui.kt:70-85` | `groups.is_favorite` | Matches `MUT-008` |
| AMUT-04 | Create / edit / delete personal Mutshabehat groups (`upsertGroup`, `deleteGroup` with `group_deletions` tombstone) | Store API (UI editor partial/limited — verify in `Phase3Ui.kt:25-105`: read-only list + favourite toggle in current UI; `upsertGroup`/`deleteGroup` exist in `MutshabehatStore.kt:98-119`) | `mutshabehat/MutshabehatStore.kt:98-119` | `groups`, `verses`, `parts`, `group_deletions` | Store parity with `MUT-009..016`; full visual Group Editor + WordLinker UI is iOS-only |

---

## 5. SRC — Quran Ayah Search

| ID | Feature | UI Trigger | Android File(s) | Persisted State | iOS Parity |
|---|---|---|---|---|---|
| ASRC-01 | Quran Search screen with 3 modes (`SMART`, `EXACT`, `BROAD`), live debounced search (200 ms), surah metadata chips, tap result to jump & highlight matched words | Footer > Search | `reader/Phase3Ui.kt:107-233`, `search/QuranSearch.kt:1-84`, `search/QuranSearchEngine.kt:1-112`, `core/MushafDatabase.kt:116-152` | Reads `mushaf.sqlite` (`quran_ayah_search`, `quran_word_search`, `quran_search_aliases`) | Matches `RDR-060..063`, `CORE-006` |
| ASRC-02 | Advanced query parser & morphology engine (phrase, boolean `AND/OR/NOT`, wildcards, field filters like `surah:`, `juz:`, `revelation:`, `sajdah:`, partial tashkeel, POS/root morphology) | Typing advanced syntax in Search | `search/AdvancedQuranQueryParser.kt:1-151`, `search/AdvancedQuranMorphology.kt:1-214`, `search/<unverified>.kt` (124 lines, `advancedSurahMetadata`) | Bundled `mushaf.sqlite` | Matches `CORE-007` (interactive `AdvancedSearchGuideView` `RDR-064` is iOS-only) |

---

## 6. RDG — Reading Tracking, Khatma, Bookmarks & Statistics

| ID | Feature | UI Trigger | Android File(s) | Persisted State | iOS Parity |
|---|---|---|---|---|---|
| ARDG-01 | Reading SQLite database (WAL, FK, additive schema, legacy `reading_days` -> `reading_days_legacy` migration) | Launch | `reading/QuranReadingDatabase.kt:1-698` | `mushaf_reading.sqlite` | Matches `RDG-001`, `RDG-002` |
| ARDG-02 | Proportional dwell tracking (1 s tick, 30 s full page, min 1 s, 300 s flush cap, pause flush, resume restart) | Reading pages / lifecycle | `reading/ReadingTracker.kt:104-210`, `MainActivity.kt:61-75` | `khatma_read_ayahs`, `reading_activity_events`, `reading_days` | Matches `RDG-003`, `RDG-004` |
| ARDG-03 | Active khatma tracking, percent progress, auto-completion at 6,236 ayahs, celebration & new khatma creation | Automatic | `reading/ReadingTracker.kt:70-88, 290-340`, `reading/ReadingUi.kt:210-277` | `khatmas`, `khatma_read_ayahs`, `reading_metadata` | Matches `RDG-006`, `RDG-007` |
| ARDG-04 | Bookmarks (page & ayah): toggle from reader/long-press, dedicated Bookmarks screen with type filter (`ALL`/`AYAH`/`PAGE`), Arabic-Indic digit search, delete, jump to page | Footer Bookmarks / Settings / Long press | `reading/ReadingUi.kt:1-208`, `reading/ReadingTracker.kt:342-375`, `reading/QuranReadingDatabase.kt:230-310` | `bookmarks`, `reading_deletions` (local only, `AINV-8`) | Matches `RDG-021`, `RDR-056` |
| ARDG-05 | Khatma Statistics screen (`KhatmaStatsScreen`): continue-reading banner, khatma summary card, weekly streak tracker, daily bar chart (metric: ayahs/pages/juz; range: 7/14/30 d), daily history list, per-surah progress list with search & filters (`ALL`/`REMAINING`/`COMPLETED`/`STARTED`) | Top bar Khatma pill / Settings > Statistics | `reading/KhatmaStatsUi.kt:1-2003`, `reading/KhatmaStatsDailyProgress.kt:1-71` | `mushaf_reading.sqlite`, prefs `reading_chart` | Matches `RDG-015..020`, `RDG-022`, `RDR-057` |
| ARDG-06 | Swipe-to-complete surah row in Statistics | Statistics > swipe surah row | `reading/KhatmaStatsUi.kt:1168-1274`, `reading/ReadingTracker.kt:220-255` | `khatma_read_ayahs`, `reading_deletions` | Matches `RDG-008` |
| ARDG-07 | Manual Add Reading Session dialog (by ayah range or page range, date picker, duration, from-memory toggle) | Statistics > `+` button | `reading/KhatmaStatsUi.kt:1350-1690`, `reading/ReadingTracker.kt:260-289` | `reading_days`, `reading_activity_events`, `khatma_read_ayahs` | Matches `RDG-011..013` |
| ARDG-08 | Reading Day Detail dialog: view day sessions/surahs/legacy rows, remove entries with pre-save undo, add ayah or page session, save & trigger cloud sync | Statistics > tap day in strip or history | `reading/KhatmaStatsUi.kt:1692-2003`, `reading/ReadingTracker.kt:377-415` | `reading_activity_events`, `reading_days`, `khatma_read_ayahs`, `reading_deletions` | Matches `RDG-010`, `RDG-014`, `UNDO-3` |
| ARDG-09 | Reading cloud sync hook (`onDataChanged` -> `LiveSync.scheduleKhatmaSync`) | Every reading write | `reading/ReadingTracker.kt:42-44`, `reader/ReaderViewModel.kt:158-161` | Cloud baselines | Matches `RDG-024`, `CLD-032` |

---

## 7. MEM — Memorization Tracker

| ID | Feature | UI Trigger | Android File(s) | Persisted State | iOS Parity |
|---|---|---|---|---|---|
| AMEM-01 | Memorization SQLite database + schema v1 migration (`memorization_ayahs`, `memorization_batches`, `memorization_events`, `memorization_goals`, `memorization_meta`) | Launch | `memorization/MemorizationDatabase.kt:1-546`, `memorization/MemorizationModels.kt:1-244` | `mushaf_memorization.sqlite` | Matches `MEM-001`, `MEM-003` (note: iOS `failedMigration` banner `MEM-002` / `INV-8` not exposed in Android UI) |
| AMEM-02 | `QuranIndex` (ayah -> page/juz/surah map built from `MushafDatabase.ayahLayout()`) | Launch | `memorization/QuranIndex.kt:1-93` | Memory | Matches `CORE-014` (`QuranIndex.swift`) |
| AMEM-03 | Memorization policy & weighted progress (1.0 / 0.75 / 0.4 / 0), spaced review ladder `[1,3,7,14,30,60]` d, big-update confirmation (`>= 30` ayahs) | Everywhere in Memorization | `memorization/MemorizationPolicy.kt:1-28`, `memorization/MemorizationStatistics.kt:1-164` | none | Matches `MEM-008`, `MEM-012` |
| AMEM-04 | Memorization Dashboard: totals, weighted %, streak, suggestion card, surah progress list with search/filter | More menu > الحفظ | `memorization/MemorizationUi.kt:1-310`, `memorization/MemorizationStore.kt:1-216` | Reads `mushaf_memorization.sqlite` | Partial vs `MEM-004, 014, 022, 023, 029` (no `PageGridView` `MEM-016`, no `GoalsSection` `MEM-020`, no `ProgressChart` `MEM-021`) |
| AMEM-05 | Memorization Update dialog (select surah / ayah range / page / juz, pick status, plan preview, big-update confirm, atomic batch apply) | Dashboard > Update | `memorization/MemorizationUi.kt:312-490`, `memorization/MemorizationPlanner.kt:1-298` | `memorization_ayahs`, `memorization_batches`, `memorization_events` | Matches `MEM-005..009` |
| AMEM-06 | Memorization History & Undo dialog (list batches, undo batch with conflict warning, recorded as `BatchKind.UNDO`) | Dashboard > History | `memorization/MemorizationUi.kt:492-610`, `memorization/MemorizationDatabase.kt:340-470`, `memorization/MemorizationStore.kt:120-165` | `memorization_batches`, `memorization_events` | Matches `MEM-010`, `MEM-024`, `UNDO-1` (no floating `UndoToast` `MEM-026`) |
| AMEM-07 | Memorization cloud sync hook (`onDataChanged` -> `LiveSync.scheduleMemorizationSync`) | Every memorization write | `memorization/MemorizationStore.kt:36`, `reader/ReaderViewModel.kt:163-165` | Cloud baselines | Matches `MEM-035` |

---

## 8. SET — Settings

| ID | Feature | UI Trigger | Android File(s) | Persisted State | iOS Parity |
|---|---|---|---|---|---|
| ASET-01 | Settings screen (`SettingsScreen`): Account & Sync row, Reading Statistics, Bookmarks, Keep Screen Awake toggle, Auto-Hide Footer toggle, Qiraat layer toggle, Reader filter, Hide Usul toggle, Usul Categories sub-screen, Theme picker, Language picker, Backup & Restore row, App Version label | Footer > Settings | `settings/SettingsUi.kt:1-504`, `settings/SettingsModels.kt:1-95` | `reader_settings`, `reader` prefs | Matches `RDR-080..086, 089, 092, 096` (stale version string `"0.4.0 (Phase 4)"` at `SettingsUi.kt:275` vs `0.4.5-firebase-delta`; no Surah banner picker `RDR-093`, no Page Turn picker `RDR-090`, no Legal/Acknowledgements `RDR-095`, no Developer section `RDR-097`) |

---

## 9. CLD — Cloud Account & Sync

| ID | Feature | UI Trigger | Android File(s) | Persisted State | iOS Parity |
|---|---|---|---|---|---|
| ACLD-01 | Cloud config from `BuildConfig` (`QIRAAT_FIREBASE_API_KEY` starting with `AIza` -> Firebase mode; else Neon OAuth) + `FirebaseV13Bridge` reflection fallback | Launch | `cloud/CloudAccount.kt:62-95`, `cloud/FirebaseV13Bridge.kt:1-46`, `app/build.gradle.kts:31-37` | `BuildConfig` | Matches `CLD-001` |
| ACLD-02 | Encrypted session storage (`AndroidKeyStore` AES-256-GCM in `noBackupFilesDir/qiraat-cloud-session`) | Sign-in / launch / sign-out | `cloud/CloudCredentials.kt:1-61` | `qiraat-cloud-session` | Matches `CLD-011` |
| ACLD-03 | Firebase email sign-in, sign-up, token refresh (coalesced), email verification, password reset, Arabic error mapping | Account screen / Native sign-in | `cloud/FirebaseEmailAuth.kt:1-62`, `cloud/CloudAccount.kt:160-245`, `cloud/NativeSignIn.kt:1-390` | Session file | Matches `CLD-002..007` |
| ACLD-04 | Legacy Neon Better Auth PKCE native email sign-in/up, Custom Tabs browser Google sign-in (`com.shazlka.qiraat://cloud/callback`), token refresh & revoke | Account screen (when `!usesFirebase`) | `cloud/CloudAuthClient.kt:1-212`, `cloud/CloudAccount.kt:180-245`, `cloud/NativeSignIn.kt` | Session file | Matches `CLD-008..010` |
| ACLD-05 | Account UI (`CloudAccountScreen` + `NativeSignIn`): sign-in/create-account form, signed-in status, Sync Now, Import Guest Progress, Resolve Conflicts, Sign Out, first-login Setup screen | Settings > Account / first login | `cloud/CloudAccountScreen.kt:1-124`, `cloud/NativeSignIn.kt:1-390` | Per-account dir, `setup-completed` | Matches `CLD-012..017, 027` |
| ACLD-06 | Firestore v2 delta + chunked progress sync (`FirebaseProgress`): `users/{uid}/progress/meta`, manifest v2/v1 fallback, 512 KiB chunks (max 32), 768 KiB deltas, compaction at 20, atomic `:commit` | Auto / manual sync | `cloud/FirebaseProgress.kt:1-535` | Firestore + baselines | Matches `CLD-018, 021, 022` |
| ACLD-07 | Canonical snapshot capture/replace/incremental apply (`SnapshotIO`, `CloudProgress`) + 3-way semantic merge (`mergeKhatma`, `mergeMemorization`, `alignNewKhatmaIDs`), QZD1 compression, RFC 8259 SHA-256 fingerprint | Every sync | `cloud/ProgressDelta.kt:1-623`, `cloud/SnapshotIO.kt:1-248`, `cloud/CloudProgress.kt:1-57` | `<dataset>-baseline.json`, `<dataset>-snapshot.bin`, `khatma-deletions.json` | Matches `CLD-019, 020, 023..025`, `AINV-1..8` |
| ACLD-08 | `SyncEngine` + `LiveSync` scheduler (patched-APK compatible reflection orchestrator): 1.5 s debounced write sync, 2 s local change check, 30/60/120 s Firebase remote backoff, screen-appear sync, background flush | Foreground / writes / lifecycle | `cloud/SyncEngine.kt:1-704`, `cloud/LiveSync.kt:1-229` | Same | Matches `CLD-026, 028..032` (dual-orchestrator architecture with `CloudAccount.sync()` is Android-only) |

---

## 10. BAK — Backup & Restore

| ID | Feature | UI Trigger | Android File(s) | Persisted State | iOS Parity |
|---|---|---|---|---|---|
| ABAK-01 | Memorization JSON export & import (Merge or Replace) via Android Storage Access Framework (`CreateDocument` / `OpenDocument`) | Settings > Backup & Restore | `backup/BackupUi.kt:1-198`, `backup/BackupService.kt:25-180`, `backup/BackupModels.kt:1-124` | User-chosen SAF document | Matches `MEM-030`, `MEM-031` |
| ABAK-02 | Full snapshot backup manifest (`buildBackupManifest`: `memorization.sqlite`, `reading.sqlite`, `memorization.json` + SHA-256) & regression guard | `BackupService` API (not wired to auto-schedule or folder UI) | `backup/BackupService.kt:182-267` | Local dir (note: `mutshabehatStore` passed to constructor at line 17 but omitted from manifest at lines 248-266) | Partial vs `BAK-001..018` (no auto-backup scheduler, no restore preview UI, no safety copies) |

---

## 11. iOS-Only Features (Absent on Android)

These features exist in `apps/ios/docs/modularization/FEATURE_INVENTORY.md` and are **not** present on Android (listed so nobody expects them during modularization, or can plan future ports deliberately):

- **App Intents / Siri Shortcuts (`INT-001..008`):** `ContinueReadingIntent`, `OpenMushafPageIntent`, `OpenSurahIntent`.
- **Qiraat Live Web Sync & Bulk Sync (`QRT-040..042, 056`):** Android uses bundled Qiraat/Mutoon assets only (zero calls to `mutshabehat-v2.vercel.app/api/*`).
- **Qiraat Personal Notes & Favourites (`QRT-019, 020, 043`):** `mushaf_qiraat_notes.sqlite`.
- **Qiraat First-Use Hint, Report Error link, Sync Status line (`QRT-006, 021, 022`).**
- **Reader visual & layout features:** Page-curl turn (`RDR-003`), iPad landscape 2-page spread & learning sidebar (`RDR-006, 007, 036, 045`), 6 selectable Surah Banner styles (`RDR-015, 093`), Linked-word span highlight (`RDR-019`), hold-and-slide word peek (`RDR-102`), touch-down slide-up footer menus (`RDR-041`), Index surah progress filter (`RDR-051`), interactive `AdvancedSearchGuideView` (`RDR-064`).
- **Memorization UI screens:** `PageGridView` (`MEM-016`), `PageSheet` (`MEM-017`), `ReviewView` spaced-review UI (`MEM-011`), `GoalsSection` (`MEM-020`), `ProgressChart` (`MEM-021`), `UndoToast` (`MEM-026`), `AyahSheet` range-pill mode (`RDR-071`), banner/ayah-marker display toggles (`MEM-027, 028`), `memo-storage-problem` migration lock banner (`MEM-002`).
- **Mutshabehat UI:** Visual Group Editor, WordLinker, AutoColorPicker, Magazine feed layout, Surah filter, DEBUG Automated tab (`MUT-002, 004, 007, 009..016, 021`).
- **Backup & Sync:** Automatic scheduled folder backups (`BAK-001..018`), iCloud/Files folder sync (`BAK-020..027`).
- **Settings & Debug:** Privacy/Support/Acknowledgements links (`RDR-095`), Developer ReviewEditor (`REV-001..027`, `QRT-024`), Developer DB transfer (`RDR-097..098`), full English localization (`RDR-065, 092`).
