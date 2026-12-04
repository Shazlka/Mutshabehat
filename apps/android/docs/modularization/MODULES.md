# Qiraat Android: Module Index & Proposed Split

Source: `apps/android` (`:app`, package `com.shazlka.qiraat`), branch `claude/android-speed`.
Parallel to `apps/ios/docs/modularization/MODULES.md`.

**Scope & verification notes:**
- 59 of 61 main Kotlin files (17,225 of 17,389 lines) were read in full; 2 helper filenames remain **unverified** (`search/<unverified>.kt` = 124 lines defining `advancedSurahMetadata`, and `cloud/<unverified>.kt` = 40 lines).
- Package totals match the verified summary in `apps/ios/docs/modularization/MODULES.md` §8.

---

## 1. Current Topology (`:app`, Single Gradle Module)

Today all 61 Kotlin files compile in a single `:app` Gradle target (`apps/android/app/build.gradle.kts`). Packages are folders only — there is no compile-time or lint boundary between them.

| Package | Files | Lines | Current Role | Key Files |
|---|---:|---:|---|---|
| `(root)` | 1 | 119 | Activity entry point, lifecycle hooks, deep link | `MainActivity.kt` (119) |
| `ui` | 1 | 76 | Material 3 theme & color tokens | `QiraatTheme.kt` (76) |
| `core` | 11 | 1,459 | Mushaf models, `MushafDatabase`, `PageLayout`, `Navigation`, `QcfFontStore`, Qiraat domain (`QiraatModels`, `QiraatStore`, `QiraatMarks`, `QiraatPresentation`, `MatnLibrary`, `QiraatIndexes`) | 11 files |
| `reader` | 7 | 3,624 | Composition root (`ReaderViewModel`), main tabs (`ReaderScreen`), canvas (`MushafPageCanvas`), bottom bar (`ReaderBottomBar`), chrome tap (`ReaderChromeTap`), **all Qiraat & Mutoon UI (`QiraatUi`, 1,661 lines)**, **Mutshabehat + Search UI (`Phase3Ui`, 233 lines)** | 7 files |
| `reading` | 6 | 3,701 | `QuranReadingDatabase`, `ReadingTracker`, `ReadingModels`, `ReadingUi` (Bookmarks + Khatma celebration), `KhatmaStatsUi` (2,003 lines), `KhatmaStatsDailyProgress` | 6 files |
| `memorization` | 8 | 2,199 | `MemorizationModels`, `MemorizationPolicy`, `MemorizationDatabase`, `MemorizationStore`, `MemorizationPlanner`, `MemorizationStatistics`, `MemorizationUi`, `QuranIndex` | 8 files |
| `mutshabehat` | 3 | 274 | `MutshabehatModels`, `MutshabehatStore`, `ArabicDiff` | 3 files |
| `search` | 5 | 685 | `QuranSearch`, `QuranSearchEngine`, `AdvancedQuranQueryParser`, `AdvancedQuranMorphology`, `<unverified>.kt` (124 lines, `advancedSurahMetadata`) | 5 files |
| `settings` | 2 | 599 | `SettingsModels`, `SettingsUi` | 2 files |
| `backup` | 3 | 589 | `BackupModels`, `BackupService`, `BackupUi` | 3 files |
| `cloud` | 14 | 4,032 | `CloudAccount`, `CloudAccountScreen`, `CloudAuthClient`, `CloudCredentials`, `CloudProgress`, `FirebaseEmailAuth`, `FirebaseProgress`, `FirebaseV13Bridge`, `LiveSync`, `NativeSignIn`, `ProgressDelta`, `SnapshotIO`, `SyncEngine`, `<unverified>.kt` (40 lines) | 14 files |
| **Total** | **61** | **17,389** | | |

---

## 2. Current Dependency Knots & Cycles

The existing packages form a tight cycle around `reader` (`ReaderViewModel`) and `cloud`:

| Knot / Cycle | Concrete Edge(s) Observed | Why It Blocks Single-Module Work |
|---|---|---|
| **1. `ReaderViewModel` god-hub** | `reader/ReaderViewModel.kt` owns `MushafDatabase`, `QcfFontStore`, `QiraatStore`, `MatnLibrary`, `QiraatReferenceStore`, `SQLiteMutshabehatStore`, `QuranIndex`, `QuranReadingDatabase`, `ReadingTracker`, `SQLiteMemorizationDatabase`, `MemorizationStore`, `SettingsPreferences`, `BackupService`, `CloudAccount`. And `settings/SettingsUi.kt` & `cloud/CloudAccount.kt` & `cloud/SyncEngine.kt` take `ReaderViewModel` directly! | Editing `ReaderViewModel` or any feature screen requires pulling in every store in the app. |
| **2. `core` <-> `search` cycle** | `core/MushafDatabase.kt:120` directly instantiates/calls `search.QuranSearchEngine`, while `search/QuranSearchEngine.kt` reads `core.MushafDatabase` / `core.AyahKey`. | `core` cannot be a pure leaf module until `MushafDatabase` exposes raw SQL/table access and `QuranSearchEngine` wraps it from `search`. |
| **3. `reading` -> `memorization`, `cloud`, `core`** | `reading/KhatmaStatsUi.kt` imports `memorization.QuranIndex`, `cloud.LiveSync`, `cloud.SnapshotIO`, `core.MushafDatabase`; `reading/QuranReadingDatabase.kt` uses `cloud` snapshot helpers/contracts. | `reading` cannot compile without `memorization` and `cloud`. Moving `QuranIndex` to `foundation` and injecting a `ReadingSyncPort` breaks both edges. |
| **4. `memorization` -> `reading`, `cloud`** | `memorization/MemorizationUi.kt` imports `reading.ArabicDigits` and `cloud.LiveSync`; `MemorizationDatabase.kt` couples to cloud sync helpers. | Moving `ArabicDigits` to `foundation` and injecting a `MemorizationSyncPort` makes `memorization` independent. |
| **5. `reader` owns Qiraat UI, Mutshabehat UI, and Search UI** | `reader/QiraatUi.kt` (1,661 lines) and `reader/Phase3Ui.kt` (233 lines) live in `reader/` instead of `qiraat/`, `mutshabehat/`, and `search/`. | Feature edits to Qiraat, Mutshabehat, or Search all touch `reader/`. |
| **6. `settings` -> everything** | `settings/SettingsUi.kt` directly constructs `KhatmaStatsScreen`, `BookmarksScreen`, `CloudAccountScreen`, `BackupScreen`, and reads `ReaderViewModel`. | Passing navigation callbacks (`onOpenStats`, `onOpenBookmarks`, `onOpenAccount`, `onOpenBackup`, etc.) from `reader` turns `settings` into a leaf UI module. |
| **7. `classes12.dex` reflection ABI (`patch_approved_apk.py`)** | `cloud/SyncEngine.kt`, `cloud/LiveSync.kt`, `cloud/FirebaseV13Bridge.kt`, and `cloud/NativeSignIn.kt` access `CloudAccount` and `ReaderViewModel` members by reflection (`method(...)`, `getConflicts`, `setLastSync`, etc.) so `scripts/patch_approved_apk.py` can patch updated `.dex` files onto `Qiraat-v13-Firebase-Performance.apk`. | **Renaming or moving classes/methods referenced by `SyncEngine` or `patch_approved_apk.py` breaks patched release APKs silently at runtime!** |

---

## 3. Enforced Packages First vs. Gradle Multi-Module Split

**Recommendation: Two-stage modularization.**

1. **Stage 1 (Phase B — Immediate, zero APK-pipeline risk): Enforced package boundaries inside `:app` + automated Python import-boundary checker.**
   - Keeps the exact single `:app` APK build and preserves `com.shazlka.qiraat.<pkg>` class names needed by `scripts/patch_approved_apk.py` (`classes12.dex`) until the owner decides to retire the base-APK patch workflow.
   - Breaks every cycle in §2 via small Kotlin interfaces (`Ports.kt` in `foundation`), moves misplaced UI files (`QiraatUi.kt` -> `qiraat/`, `Phase3Ui.kt` split into `mutshabehat/` and `search/`), and enforces allowed imports with a fast unit/CI script (`scripts/check_module_boundaries.py`, checking `import com.shazlka.qiraat.<pkg>.*` against the allowed DAG below).
   - Gives agents full single-module isolation right away: one agent edits only one package + its unit tests.
2. **Stage 2 (Phase C — Optional Gradle split once base-APK patching is retired or updated):**
   - Promote the clean package DAG directly into Gradle library modules (`:core-foundation`, `:feature-reading`, `:feature-memorization`, `:feature-qiraat`, `:feature-mutshabehat`, `:feature-search`, `:feature-cloud`, `:feature-backup`, `:feature-settings`, `:app` composition root) with near-zero code churn because every dependency edge is already acyclic.

---

## 4. Proposed Module DAG (Parallel to iOS `MODULES.md`)

```mermaid
flowchart TB
  APP["reader + (root) [Composition Root]"]
  SET["settings"]
  QRT["qiraat"]
  RDG["reading"]
  MEM["memorization"]
  MUT["mutshabehat"]
  SRC["search"]
  CLD["cloud"]
  BAK["backup"]
  FND["foundation (core + ui + ports + QuranIndex + ArabicDigits)"]

  APP --> SET & QRT & RDG & MEM & MUT & SRC & CLD & BAK & FND
  SET --> FND
  QRT --> FND
  RDG --> FND
  MEM --> FND
  MUT --> FND
  SRC --> FND
  CLD --> FND
  BAK --> FND
```

Every feature module depends **only on `foundation`** (never on `reader`, never on another feature module). Only `reader` (the composition root) imports feature modules and wires concrete implementations to `foundation` ports.

---

## 5. Module Index (Purpose, Files, Public Entry Points, Allowed Dependencies)

All package paths below are under `com.shazlka.qiraat.*`.

### 5.1 `foundation` (iOS parallel: `MushafCore` + `AppFoundation` + `DesignSystem`)
- **Purpose:** Pure Mushaf data models, read-only `MushafDatabase`, `PageLayout`, `QcfFontStore`, `ReadingPosition`, `QuranIndex` (moved from `memorization/`), `ArabicDigits` (moved from `reading/`), Material 3 `QiraatTheme` (from `ui/`), and cross-module port interfaces (`Ports.kt`).
- **Owned files:**
  - `core/Models.kt`, `core/MushafDatabase.kt` (search helper removed), `core/PageLayout.kt`, `core/Navigation.kt`, `core/QcfFontStore.kt`
  - `foundation/QuranIndex.kt` *(moved from `memorization/QuranIndex.kt`)*
  - `foundation/ArabicDigits.kt` *(extracted from `reading/KhatmaStatsUi.kt` / `reading/ReadingModels.kt`)*
  - `foundation/Ports.kt` *(new)*
  - `ui/QiraatTheme.kt`
- **Public entry points / seams (`Ports.kt`):**
  - `QuranMetadataPort` (`surahs()`, `juzStartPages()`, `quranIndex`, `page(n)`)
  - `ProgressSyncPort` (`scheduleKhatmaSync()`, `scheduleMemorizationSync()`, `syncOnScreenAppear(dataset)`, `syncNow()`)
  - `CloudDatasetPort` (`datasetId`, `captureReadOnlySnapshot()`, `applyDelta()`, `replaceSnapshot()`, `reloadAfterSync()`, `databaseFile()`)
  - `BackupDataPort` (`exportMemorizationJson()`, `importMemorizationJson()`, `databaseFiles()`)
- **Allowed dependencies:** Android SDK, Jetpack Compose, Kotlin stdlib/coroutines only. **Zero** imports of any other `com.shazlka.qiraat.*` package.

### 5.2 `search` (iOS parallel: `MushafCore/QuranSearch*` + `Reader/AyahSearchView`)
- **Purpose:** Quran ayah search engine (smart/exact/broad + advanced query parser + morphology + surah metadata) and Search screen UI.
- **Owned files:**
  - `search/QuranSearch.kt`, `search/QuranSearchEngine.kt`, `search/AdvancedQuranQueryParser.kt`, `search/AdvancedQuranMorphology.kt`, `search/<unverified>.kt` (`advancedSurahMetadata`)
  - `search/QuranSearchScreen.kt` *(extracted from `reader/Phase3Ui.kt:107-233`)*
- **Public entry points:** `QuranSearchEngine`, `QuranSearchScreen(engine, surahs, onSelectResult)`
- **Allowed dependencies:** `foundation` only.

### 5.3 `reading` (iOS parallel: `ReadingFeature`)
- **Purpose:** `QuranReadingDatabase`, `ReadingTracker`, Bookmarks UI, Khatma Celebration UI, Khatma Statistics screen & Day Detail / Add Session dialogs.
- **Owned files:**
  - `reading/QuranReadingDatabase.kt`, `reading/ReadingTracker.kt`, `reading/ReadingModels.kt`, `reading/ReadingUi.kt`, `reading/KhatmaStatsUi.kt` *(split into `KhatmaStatsScreen.kt`, `KhatmaStatsCharts.kt`, `KhatmaStatsDialogs.kt` during cleanup)*, `reading/KhatmaStatsDailyProgress.kt`
- **Public entry points:** `QuranReadingDatabase`, `ReadingTracker` (implements `CloudDatasetPort` adapter for `khatma`), `BookmarksScreen`, `KhatmaStatsScreen`, `KhatmaCelebrationDialog`
- **Allowed dependencies:** `foundation` only. (Replaces direct `cloud.LiveSync`, `cloud.SnapshotIO`, `memorization.QuranIndex` imports with `foundation` ports & `QuranIndex`.)

### 5.4 `memorization` (iOS parallel: `MemorizationFeature`)
- **Purpose:** `SQLiteMemorizationDatabase`, `MemorizationStore`, `MemorizationPlanner`, `MemorizationPolicy`, `MemorizationStatistics`, Memorization Dashboard / Update / History UI.
- **Owned files:**
  - `memorization/MemorizationModels.kt`, `memorization/MemorizationPolicy.kt`, `memorization/MemorizationDatabase.kt`, `memorization/MemorizationStore.kt`, `memorization/MemorizationPlanner.kt`, `memorization/MemorizationStatistics.kt`, `memorization/MemorizationUi.kt`
- **Public entry points:** `SQLiteMemorizationDatabase`, `MemorizationStore` (implements `CloudDatasetPort` adapter for `memorization`), `MemorizationScreen`
- **Allowed dependencies:** `foundation` only.

### 5.5 `qiraat` (iOS parallel: `QiraatFeature` + `MushafCore/Qiraat*` + `Matn*`)
- **Purpose:** Qiraat catalog/page store, mark computation, presentation/classification rules, Usul & Search indexes, `MatnLibrary` / `QiraatReferenceStore`, and all Qiraat/Mutoon UI dialogs & sheets.
- **Owned files:**
  - `qiraat/QiraatModels.kt`, `qiraat/QiraatStore.kt`, `qiraat/QiraatMarks.kt`, `qiraat/QiraatPresentation.kt`, `qiraat/QiraatIndexes.kt`, `qiraat/MatnLibrary.kt` *(moved from `core/`)*
  - `qiraat/QiraatWordSheet.kt`, `qiraat/QiraatCompareDialog.kt`, `qiraat/QiraatFilterSheet.kt`, `qiraat/QiraatLegendDialog.kt`, `qiraat/QiraatHubScreen.kt`, `qiraat/MatnViewerScreen.kt` *(split from the 1,661-line `reader/QiraatUi.kt`)*
- **Public entry points:** `QiraatStore`, `QiraatPreferences`, `QiraatMarks`, `MatnLibrary`, `QiraatReferenceStore`, `QiraatWordSheet`, `QiraatPeekDialog`, `QiraatFilterDialog`, `QiraatLegendDialog`, `PageSummaryDialog`, `QiraatHubDialog`, `MatnViewerScreen`
- **Allowed dependencies:** `foundation` only.

### 5.6 `mutshabehat` (iOS parallel: `MutshabehatFeature`)
- **Purpose:** `SQLiteMutshabehatStore`, `ArabicDiff`, and Mutshabehat Library UI.
- **Owned files:**
  - `mutshabehat/MutshabehatModels.kt`, `mutshabehat/MutshabehatStore.kt`, `mutshabehat/ArabicDiff.kt`
  - `mutshabehat/MutshabehatLibraryScreen.kt` *(extracted from `reader/Phase3Ui.kt:25-105`)*
- **Public entry points:** `SQLiteMutshabehatStore`, `ArabicDiff`, `MutshabehatLibraryScreen`
- **Allowed dependencies:** `foundation` only.

### 5.7 `backup` (iOS parallel: `BackupRestore`)
- **Purpose:** Memorization JSON export/import via SAF, snapshot backup manifest & regression guard, Backup UI.
- **Owned files:**
  - `backup/BackupModels.kt`, `backup/BackupService.kt`, `backup/BackupUi.kt`
- **Public entry points:** `BackupService`, `BackupScreen`
- **Allowed dependencies:** `foundation` only (reads memorization/reading snapshots via `BackupDataPort`).

### 5.8 `cloud` (iOS parallel: `CloudSync`)
- **Purpose:** Firebase Email Auth, Firestore v2 delta/chunked sync, legacy Neon OAuth/PKCE, KeyStore credential storage, `SnapshotIO`, `ProgressDelta`, `CloudAccount`, `SyncEngine`, `LiveSync`, Account & NativeSignIn UI.
- **Owned files:**
  - `cloud/CloudAccount.kt`, `cloud/CloudAccountScreen.kt`, `cloud/CloudAuthClient.kt`, `cloud/CloudCredentials.kt`, `cloud/CloudProgress.kt`, `cloud/FirebaseEmailAuth.kt`, `cloud/FirebaseProgress.kt`, `cloud/FirebaseV13Bridge.kt`, `cloud/LiveSync.kt`, `cloud/NativeSignIn.kt`, `cloud/ProgressDelta.kt`, `cloud/SnapshotIO.kt`, `cloud/SyncEngine.kt`, `cloud/<unverified>.kt` (40 lines)
- **Public entry points:** `CloudAccount`, `LiveSync` (implements `ProgressSyncPort`), `CloudAccountScreen`, `NativeSignInScreen`, `SnapshotIO`
- **Allowed dependencies:** `foundation` only (communicates with `reading`/`memorization` DBs via `CloudDatasetPort`, while preserving the legacy reflection adapter behind a dedicated compatibility shim for `classes12.dex` until retired).

### 5.9 `settings` (iOS parallel: `ReaderSettingsView` + `Shared/AppLanguage`, `MushafAppearance`)
- **Purpose:** `SettingsPreferences`, theme/language models, and `SettingsScreen`.
- **Owned files:**
  - `settings/SettingsModels.kt`, `settings/SettingsUi.kt`
- **Public entry points:** `SettingsPreferences`, `MushafTheme`, `AppLanguage`, `SettingsScreen(state, callbacks)`
- **Allowed dependencies:** `foundation` only (sub-screens opened via lambdas wired in `reader`).

### 5.10 `reader` + `(root)` (Composition Root; iOS parallel: `ReaderFeature` + `Sources/(root)`)
- **Purpose:** Wires concrete feature modules into `foundation` ports, owns `MainActivity`, `ReaderViewModel` (slimmed to coordinator + page/font cache), `ReaderScreen`, `MushafPageCanvas`, `ReaderBottomBar`, `ReaderChromeTap`.
- **Owned files:**
  - `MainActivity.kt`
  - `reader/ReaderViewModel.kt`, `reader/ReaderScreen.kt`, `reader/MushafPageCanvas.kt`, `reader/ReaderBottomBar.kt`, `reader/ReaderChromeTap.kt`
- **Allowed dependencies:** All feature modules + `foundation`.

---

## 6. Single-Agent Routing Table ("To Change X, Edit Only Module Y")

| If you want to change... | Edit ONLY module | Never touch |
|---|---|---|
| Mushaf page rendering, QCF fonts, page swipe, chrome bar | `reader` + `foundation` (`PageLayout`, `QcfFontStore`) | `cloud`, `reading`, `memorization`, `backup` |
| Reading dwell timer, streaks, bookmarks, khatma stats, day detail | `reading` | `reader` canvas, `cloud` wire codec |
| Memorization statuses, planner, undo history, dashboard | `memorization` | `reading`, `qiraat`, `cloud` wire codec |
| Qiraat marks, word card, compare, legend, usul index, mutoon | `qiraat` | `reading`, `memorization`, `cloud` |
| Mutshabehat library, Arabic diff, group store | `mutshabehat` | `reader` (after `Phase3Ui` split), `cloud` |
| Quran search modes, advanced query parser, morphology | `search` | `reader` (after `Phase3Ui` split), `qiraat` |
| Firebase/Neon auth, Firestore delta sync, conflict resolution | `cloud` | UI screens, `core/PageLayout` |
| SAF JSON export/import, backup manifest | `backup` | `cloud`, `qiraat` |
| Theme/language/reader toggles | `settings` (+ wire flag in `reader`/`MainActivity`) | `reading`, `memorization`, `cloud` |
