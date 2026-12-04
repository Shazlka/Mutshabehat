# Qiraat Android: Connection Map (UI -> State -> DB -> Sync -> Backend)

Source: `apps/android` (`com.shazlka.qiraat`), branch `claude/android-speed`.
Parallel to `apps/ios/docs/modularization/CONNECTION_MAP.md`. No secrets or API key values are printed; keys are referenced by name only.

---

## 1. System Diagram

```mermaid
flowchart LR
  subgraph UI["Android Compose UI (:app)"]
    ACT["MainActivity"]
    RDR["ReaderScreen + MushafPageCanvas + ReaderBottomBar"]
    QRT["QiraatUi (WordSheet, Compare, Hub, Legend, Mutoon)"]
    SRC["QuranSearchScreen (Phase3Ui)"]
    MUT["MutshabehatLibraryScreen (Phase3Ui)"]
    RDG["KhatmaStatsUi + ReadingUi (Bookmarks, Celebration)"]
    MEM["MemorizationUi (Dashboard, Update, History)"]
    SET["SettingsScreen"]
    ACC["CloudAccountScreen + NativeSignIn"]
    BAK["BackupUi"]
  end

  subgraph STATE["ViewModels, Stores & Services"]
    VM["ReaderViewModel (composition root)"]
    QFS["QcfFontStore"]
    QST["QiraatStore + MatnLibrary + QiraatReferenceStore"]
    SEN["QuranSearchEngine + AdvancedParser/Morphology"]
    MST["SQLiteMutshabehatStore"]
    TRK["ReadingTracker"]
    MEMS["MemorizationStore"]
    SETP["SettingsPreferences"]
    BAKS["BackupService"]
    CA["CloudAccount + SyncEngine (reflection) + LiveSync"]
    FBP["FirebaseEmailAuth + FirebaseProgress + ProgressDelta + SnapshotIO"]
    NEON["CloudAuthClient (legacy Neon PKCE)"]
  end

  subgraph STORAGE["Local Android Storage"]
    ASSETS["APK Assets: data/{mushaf,mutshabehat}.sqlite, fonts/p1..604.ttf, fonts/uthmanic_hafs.otf, qiraat/, qiraat_mutoon/, qiraat_references/"]
    NOBKP["noBackupFilesDir: mushaf.sqlite, mutshabehat.sqlite, qiraat-cloud-session, cloud-accounts/hash/*"]
    DBS["databases/: mushaf_reading.sqlite, mushaf_memorization.sqlite (guest)"]
    PREFS["SharedPreferences: reader, reader_settings, reading_chart"]
    KS["AndroidKeyStore: AES-256-GCM key com.shazlka.qiraat.cloud.session"]
    SAF["SAF Document Uri (user-picked export/import)"]
  end

  subgraph BACKEND["Backends (Zero calls to Vercel web app /api/*)"]
    FIRE["Firebase project qiraat-mobile-sync: Identity Toolkit + SecureToken + Firestore users/uid/progress/*"]
    NEONFN["Legacy Neon Auth + Neon Function /v1/account, /v1/progress/*"]
  end

  ACT --> VM
  ACT --> CA
  RDR --> VM
  QRT --> VM
  SRC --> VM
  MUT --> VM
  RDG --> TRK
  MEM --> MEMS
  SET --> SETP
  SET --> VM
  ACC --> CA
  BAK --> BAKS

  VM --> QFS & QST & SEN & MST & TRK & MEMS & SETP & BAKS & CA
  QFS --> ASSETS
  QST --> ASSETS
  SEN --> NOBKP
  MST --> NOBKP
  TRK --> DBS
  TRK --> NOBKP
  TRK -->|"onDataChanged"| CA
  MEMS --> DBS
  MEMS --> NOBKP
  MEMS -->|"onDataChanged"| CA
  SETP --> PREFS
  BAKS --> SAF
  BAKS --> DBS

  CA --> KS
  CA --> NOBKP
  CA --> FBP
  CA -.-> NEON
  FBP -->|"HTTPS REST + Bearer ID token"| FIRE
  NEON -.->|"HTTPS OAuth PKCE + REST (legacy fallback)"| NEONFN
```

Solid arrows = active shipping path (Firebase v2). Dotted arrows = legacy Neon fallback (compiled, used only if `QIRAAT_FIREBASE_API_KEY` is absent or does not start with `AIza`).

---

## 2. Screen-by-Screen Connection Table

Entry: `MainActivity` initializes `CloudAccount.get(context)`, creates `ReaderViewModel` scoped to `cloudAccount.accountId`, and renders `CloudAccountScreen(isSetup = true)` while `cloudAccount.preparing == true`, otherwise `ReaderScreen(model)`.

| Screen / Dialog | ViewModel / State | Repository / DB / Tables | Concrete Android Storage | Sync Path | Backend Endpoint |
|---|---|---|---|---|---|
| **Mushaf Reader** (`ReaderScreen`, `MushafPageCanvas`, `ReaderBottomBar`) | `ReaderViewModel` (`pages` LRU 12, `currentPage`, `fontStore`), `ReadingTracker` (dwell, bookmarks) | `MushafDatabase` (read-only: `meta`, `pages`, `words`, `surahs`, `decorations`), `QcfFontStore` (LRU 16), `QuranIndex` | `noBackupFilesDir/mushaf.sqlite` (copied from `assets/data/mushaf.sqlite`), `assets/fonts/p1..p604.ttf`; SharedPrefs `reader` (`mushaf1441:last-page:v1`) | None for Mushaf text; dwell writes feed Khatma sync below | None |
| **Qiraat Layer & Word Sheet** (`QiraatWordSheet`, `QiraatPeekDialog`, `QiraatCompareDialog`, `QiraatFilterDialog`, `QiraatLegendDialog`, `PageSummaryDialog`) | `ReaderViewModel` (`qiraatStore`, `references`, `qiraatPrefs`), `QiraatMarks` | `QiraatStore` (LRU 16 JSON pages), `QiraatReferenceStore` (JSON) | `assets/qiraat/{catalog.json, page-001..604.json}`, `assets/qiraat_references/references.json`, `assets/fonts/uthmanic_hafs.otf`; SharedPrefs `reader` (`qiraat.enabled`, `qiraat.filter`, `qiraat.farsh-only`, `qiraat.hidden-usul`) | **None (bundled only — no live web fetch)** | None |
| **Qiraat Hub (Usul Index & Search)** (`QiraatUi.kt:1462-1595`) | `ReaderViewModel.prepareHub()` (`usulCategories`, `searchIndex`) | `QiraatSearchIndex`, `UsulIndex` (in-memory, built from all 604 asset JSONs) | Derived from `assets/qiraat/page-*.json` | None | None |
| **Mutoon Viewer** (`MatnViewer`, `QiraatUi.kt:1597-1661`) | `ReaderViewModel.matnLibrary` | `MatnLibrary` (verses, chapters, symbols, sharh) | `assets/qiraat_mutoon/{mutoon.json, mutoon-symbols.json, mutoon-sharh.json}` | **None (bundled only)** | None |
| **Quran Search** (`QuranSearchScreen`, `Phase3Ui.kt:107-233`) | `ReaderViewModel.searchAyahs` | `MushafDatabase`, `QuranSearchEngine`, `AdvancedQuranQueryParser`, `AdvancedQuranMorphology` | `noBackupFilesDir/mushaf.sqlite` (`quran_ayah_search`, `quran_word_search`, `quran_search_aliases`) | None | None |
| **Mutshabehat Library** (`MutshabehatLibraryScreen`, `Phase3Ui.kt:25-105`) | `ReaderViewModel.mutshabehatStore` | `SQLiteMutshabehatStore` (`groups`, `verses`, `parts`, `automated_groups`, `group_deletions`), `ArabicDiff` | `noBackupFilesDir/mutshabehat.sqlite` (copied once from `assets/data/mutshabehat.sqlite`). **Always global (not per-account).** | None | None |
| **Index & Bookmarks** (`ReaderScreen.kt:340-395`, `ReadingUi.kt:1-208`) | `ReaderViewModel`, `ReadingTracker` (`bookmarkedPages`, `bookmarkedAyahs`) | `MushafDatabase` (`surahs`, `juz`), `QuranReadingDatabase` (`bookmarks`, `reading_deletions`) | Guest: `databases/mushaf_reading.sqlite`; Account: `noBackupFilesDir/cloud-accounts/<hash>/mushaf_reading.sqlite` | **Bookmarks are local-only** (`AINV-8`) | None |
| **Khatma Statistics, Add Session & Day Detail** (`KhatmaStatsUi.kt`, `KhatmaStatsDailyProgress.kt`, `ReadingUi.kt:210-277`) | `ReadingTracker`, `KhatmaStatsScreen` `produceState` | `QuranReadingDatabase` (`khatmas`, `khatma_read_ayahs`, `reading_days`, `reading_days_legacy`, `reading_activity_events`, `reading_metadata`, `reading_deletions`), `MushafDatabase` (currently re-opened directly) | Same `mushaf_reading.sqlite` as above; SharedPrefs `reading_chart` (`reading.chart.metric`, `reading.chart.range`) | `ReadingTracker.onDataChanged` -> `LiveSync.scheduleKhatmaSync` (1.5 s) -> `SyncEngine` / `CloudAccount` | Firestore `users/{uid}/progress/khatma` + `meta` + `deltas/{rev}` + `uploads/{id}/chunks/{NN}` |
| **Memorization Dashboard, Update & History** (`MemorizationUi.kt`) | `MemorizationStore` (`records`, `snapshot`, `streak`, `suggestion`) | `SQLiteMemorizationDatabase` (`memorization_ayahs`, `memorization_batches`, `memorization_events`, `memorization_goals`, `memorization_meta`), `MemorizationPlanner`, `MemorizationStatisticsService`, `QuranIndex` | Guest: `databases/mushaf_memorization.sqlite`; Account: `noBackupFilesDir/cloud-accounts/<hash>/mushaf_memorization.sqlite` | `MemorizationStore.onDataChanged` -> `LiveSync.scheduleMemorizationSync` (1.5 s) -> `SyncEngine` / `CloudAccount` | Firestore `users/{uid}/progress/memorization` + `meta` + `deltas/{rev}` + `uploads/{id}/chunks/{NN}` |
| **Settings** (`SettingsScreen`, `SettingsUi.kt`) | `SettingsPreferences`, `ReaderViewModel` | `SettingsPreferences`, `QiraatPreferences` | SharedPrefs `reader_settings` (`mushaf1441:theme:v1`, `app:language:v1`, `reader:keep-screen-awake`, `reader:auto-hide-footer`) + `reader` (`qiraat.*`) | None | None |
| **Cloud Account & Native Sign-In** (`CloudAccountScreen`, `NativeSignIn`) | `CloudAccount` (`session`, `busy`, `conflicts`, `lastSync`, `preparing`), `FirebaseV13Bridge` | `CloudCredentials`, `FirebaseEmailAuth`, `FirebaseProgress`, `CloudAuthClient`, `SnapshotIO`, `ProgressDelta`, `SyncEngine`, `LiveSync` | `noBackupFilesDir/qiraat-cloud-session` (AES-256-GCM via `AndroidKeyStore`); `noBackupFilesDir/cloud-accounts/<sha256(issuer\|uid)>/` (`setup-completed`, `<dataset>-baseline.json`, `<dataset>-snapshot.bin`, `khatma-deletions.json`); deep link `com.shazlka.qiraat://cloud/callback` | Active: Firebase v2 (`LiveSync` + `SyncEngine` + `CloudAccount`). Legacy: Neon OAuth/REST | Firebase Identity Toolkit, SecureToken, Firestore REST (or Neon Auth + Neon Function) |
| **Backup & Restore** (`BackupUi.kt`) | `ReaderViewModel.backupService` | `BackupService` (reads `SQLiteMemorizationDatabase`, `QuranReadingDatabase`) | User-chosen SAF `Uri` (`memorization.json`); `BackupService` also supports `memorization.sqlite` + `reading.sqlite` + SHA-256 manifest | Manual user-triggered only | None |

---

## 3. Bundled Read-Only Assets (`app/src/main/assets/`)

Prepared by `apps/android/scripts/prepare_assets.py` (which copies from `apps/ios/Generated/` and converts QCF `.woff2` to `.ttf` via `scripts/convert_fonts.py`):

| Asset | Source | Copied to disk? | Loaded by |
|---|---|---|---|
| `data/mushaf.sqlite` (~56 MB, schema v2) | iOS `Generated/mushaf.sqlite` | Yes, once to `noBackupFilesDir/mushaf.sqlite` | `ReaderViewModel.kt:132` -> `MushafDatabase` |
| `data/mutshabehat.sqlite` (~1.3 MB) | iOS `Generated/mutshabehat.sqlite` | Yes, once to `noBackupFilesDir/mutshabehat.sqlite` | `ReaderViewModel.kt:139` -> `SQLiteMutshabehatStore` |
| `fonts/p1.ttf` .. `fonts/p604.ttf` | Converted from QCF V2 `.woff2` | No (read via `AssetManager`) | `QcfFontStore.kt` |
| `fonts/uthmanic_hafs.otf` | iOS `Generated/Fonts/` | No (read via `AssetManager`) | `QiraatUi.kt:54-61` (`rememberUthmanicFont`) |
| `qiraat/catalog.json` + `page-001..604.json` | iOS `Generated/Qiraat/` | No (read via `AssetManager`) | `QiraatStore.kt` |
| `qiraat_mutoon/{mutoon,mutoon-symbols,mutoon-sharh}.json` | iOS `Generated/QiraatMutoon/` | No | `MatnLibrary.kt` (eagerly at startup) |
| `qiraat_references/references.json` | iOS `Generated/QiraatReferences/` | No | `QiraatReferenceStore` (eagerly at startup) |
| `qiraat-login.png` | Optional asset | No | `NativeSignIn.kt:226` |

---

## 4. Sync Paths & Dual-Orchestrator Architecture

### 4.1 Firebase v2 Account Progress Sync (Active Shipping Path)
- **Trigger:** `BuildConfig.QIRAAT_FIREBASE_API_KEY` starts with `"AIza"` (also checked via `FirebaseV13Bridge` reflection fallback on patched APKs).
- **Datasets:**
  - `khatma`: `khatmas`, `khatma_read_ayahs`, `reading_days`, `reading_days_legacy`, `reading_activity_events`, `reading_deletions` (plus local `khatma-deletions.json`).
  - `memorization`: `memorization_ayahs`, `memorization_batches`, `memorization_events`, `memorization_goals`, `memorization_meta` (only `milestones_seen`, `quran_completed_at`).
- **Wire format (byte-for-byte parity with iOS):** `QZD1` raw-deflate blob (max 32 MiB decompressed), canonical RFC 8259 sorted-JSON SHA-256 fingerprint, Firestore schema v2 (`users/{uid}/progress/meta`, `.../{dataset}`, `.../deltas/{rev}` <= 768 KiB, `.../uploads/{id}/chunks/{00..31}` 512 KiB each, compaction at 20, atomic `:commit`, V1 fallback on permission-denied).
- **Dual orchestrators (important Android quirk):**
  1. `CloudAccount.kt` contains its own `sync()` / `syncOne()` loop.
  2. `SyncEngine.kt` + `LiveSync.kt` were layered on top for the `classes12.dex` patched-APK pipeline (`scripts/patch_approved_apk.py`) and invoke `CloudAccount` & `ReaderViewModel` via reflection. `MainActivity` and UI screens trigger `LiveSync` (which delegates to `SyncEngine`), while `CloudAccount`'s own `sync()` path can still be reached from `CloudAccountScreen` / `scheduleSync`. Both must be kept consistent (and both need iOS Fix #3's read-only WAL capture + lost-upload race fix).

### 4.2 Legacy Neon OAuth / REST Sync (Fallback)
- Active only when no `AIza*` Firebase key is present and `QIRAAT_CLOUD_ORIGIN`, `QIRAAT_CLOUD_ISSUER`, `QIRAAT_CLOUD_CLIENT_ID` are set.
- Uses `CloudAuthClient.kt` (PKCE email sign-in/up) + Chrome Custom Tabs (`com.shazlka.qiraat://cloud/callback`) + `GET/PUT /v1/progress/{dataset}`.

---

## 5. Network Endpoints (Parallel to iOS `CONNECTION_MAP.md` §5 Rows 10–20)

Android makes **zero calls** to the Vercel web app (`mutshabehat-v2.vercel.app/api/*`, iOS rows 1–9).

| iOS Ref | Host & Path | Method | Auth | Android Caller | Backend |
|---|---|---|---|---|---|
| 10 | `https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword` & `:signUp` | POST | `?key=<QIRAAT_FIREBASE_API_KEY>` | `FirebaseEmailAuth.kt` | Firebase Auth |
| 11 | `https://identitytoolkit.googleapis.com/v1/accounts:sendOobCode` | POST | API key (+ ID token for verify) | `FirebaseEmailAuth.kt` | Firebase Auth |
| 12 | `https://securetoken.googleapis.com/v1/token` | POST | API key + refresh token | `FirebaseEmailAuth.kt` | Firebase Auth |
| 13 | `https://firestore.googleapis.com/v1/projects/qiraat-mobile-sync/databases/(default)/documents/users/{uid}/progress/{meta,khatma,memorization}` | GET | `Authorization: Bearer <ID token>` | `FirebaseProgress.kt` | Firestore (owner-only rules) |
| 14 | Same `.../{dataset}`, `.../deltas/{rev}`, `.../uploads/{id}/chunks/{NN}` | PATCH (preconditions) | Bearer ID token | `FirebaseProgress.kt` | Firestore |
| 15 | `https://firestore.googleapis.com/v1/projects/qiraat-mobile-sync/databases/(default)/documents:commit` | POST | Bearer ID token | `FirebaseProgress.kt` | Firestore |
| 16–18 | `<QIRAAT_CLOUD_ORIGIN>/v1/account`, `/v1/progress/{dataset}` | GET / PUT | Bearer OAuth token | `CloudAccount.kt` (legacy) | Neon Function `cloud/server.js` |
| 19–20 | `<QIRAAT_CLOUD_ISSUER>/oauth2/*`, `/sign-in/email`, `/sign-up/email` | GET / POST | PKCE client ID | `CloudAuthClient.kt`, `CloudAccount.kt` (legacy) | Neon Auth (Better Auth) |

---

## 6. BuildConfig & Gradle Config Keys (Names Only)

| Key | Where Defined | Consumed By | Notes |
|---|---|---|---|
| `QIRAAT_FIREBASE_API_KEY` | Gradle property (`-P...`, read from `apps/ios/Config.xcconfig`) -> `BuildConfig` (`app/build.gradle.kts:31-37`) | `CloudAccount.kt`, `FirebaseV13Bridge.kt` | Selects Firebase mode when starting with `AIza` |
| `QIRAAT_CLOUD_ORIGIN`, `QIRAAT_CLOUD_ISSUER`, `QIRAAT_CLOUD_CLIENT_ID` | Gradle properties with Debug defaults (`app/build.gradle.kts:31-37`) | `CloudAccount.kt` | Legacy Neon fallback |

---

## 7. Connection-Layer Risks & Invariants

1. **DB path mismatch trap (`databases/` vs `filesDir`):** Production (`ReaderViewModel.kt:58`, `CloudAccount.kt:125`) stores guest progress DBs in `getDatabasePath(...)` (`databases/`), whereas unused `QuranReadingDatabase.open(Context)` (`QuranReadingDatabase.kt:82`) and `SQLiteMemorizationDatabase.open(Context)` (`MemorizationDatabase.kt:52`) point to `context.filesDir`. Remove or align those overloads so no refactor accidentally opens an empty DB.
2. **`SyncEngine` reflection fragility:** `SyncEngine.kt` looks up methods/fields on `CloudAccount` and `ReaderViewModel` by string name. Any rename breaks patched APKs silently at runtime. Add a unit test verifying every reflected symbol exists, and keep the reflection shim intact until the `classes12.dex` workflow is retired.
3. **Lost-upload race in `CloudAccount.kt:444`:** `stamps[item]` is updated *after* awaiting upload instead of capturing `stampBeforeCapture` prior to snapshot capture (see `PERF_AUDIT.md` §1 Fix #3).
4. **Partial account scoping:** Reading and Memorization DBs switch per account (`noBackupFilesDir/cloud-accounts/<hash>/`), while `mutshabehat.sqlite`, bookmarks (inside reading DB, local-only), and SharedPreferences stay global/local.
5. **SQLite cascade safety (`AINV-1..3`):** Never use `INSERT OR REPLACE` on `khatmas` or `memorization_batches` (`SnapshotIO.kt:142-220` uses `UPDATE`-then-`INSERT` + pre-commit row-count verification).
6. **Stale constructor dependency in `BackupService`:** `BackupService.kt:17` accepts `mutshabehatStore` but `buildBackupManifest` (`BackupService.kt:248-266`) never backs it up; `BackupUi.kt` only exposes Memorization JSON export/import.
