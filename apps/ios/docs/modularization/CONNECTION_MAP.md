# Qiraat: how the UI connects to data and backend

Source: `~/Projects/qiraat-ios` working tree (`apps/ios`, `apps/android`, `apps/ios/cloud`), branch `ios/firebase-delta-sync`, inspected 2026-12-04. Read-only; no secrets are printed. Secrets and keys are referred to only by config key name. The web app side (`~/Projects/mutshabehat-v2`) was read only to confirm which routes exist and how they authenticate.

Conventions: **Debug** and **Release** mean the iOS build configuration (`#if DEBUG` code); "guest" means no cloud account signed in; "account" means a cloud account is signed in (all per-account files live under a hashed directory).

## 1. System diagram

```mermaid
flowchart LR
  subgraph IOSUI["iOS UI (Sources/)"]
    RV["ReaderView + MushafPageView + MushafPager"]
    QS["QiraatSheet / MutoonView / Qiraat cards"]
    MV["MemorizationView"]
    RS["ReadingStatisticsView / BookmarksView / IndexSheet"]
    MUT["MutshabehatView + editor"]
    SET["ReaderSettingsView"]
    ACC["CloudAccountView"]
    BKV["BackupSettingsView"]
    ICV["ICloudSyncSettingsView (Debug)"]
    REV["ReviewEditor (Debug only)"]
    INT["App Intents"]
  end

  subgraph IOSSTORE["iOS stores and services"]
    LIB["MushafLibrary (hub)"]
    QST["QiraatStore (MushafCore)"]
    QLS["QiraatLiveSync + QiraatBulkSync"]
    MSTORE["MemorizationStore"]
    TRK["ReadingTracker"]
    NOTES["QiraatNotesStore"]
    MDB["MutshabehatDatabase"]
    CA["CloudAccount"]
    FBP["FirebaseProgress + FirebaseEmailAuth"]
    NEON["CloudAuthClient + REST v1 (legacy Neon)"]
    ICS["ICloudDatabaseSyncService"]
    BKC["BackupController / BackupService / RestoreService"]
    RAPI["ReviewAPI (MushafCore, Debug)"]
  end

  subgraph IOSDATA["iOS storage"]
    BUNDLE["Bundle: mushaf.sqlite, mutshabehat.sqlite, Fonts/, Qiraat/, QiraatMutoon/, QiraatReferences/"]
    SQL["App Support SQLite: mushaf_reading, mushaf_memorization, mutshabehat, mushaf_qiraat_notes"]
    OVL["App Support: QiraatLive/, QiraatImported/"]
    ACCDIR["App Support: CloudAccounts/hash/ (account DBs, baselines, snapshots)"]
    UD["UserDefaults"]
    KC["Keychain: com.shazlka.qiraat.cloud / session"]
    FOLDER["Files folder (security-scoped bookmark): Backups/, manifest.json, ReadingDevices/"]
  end

  subgraph BACK["Backends"]
    WEB["Vercel Next.js app: /api/public/v1/*, /api/mushaf-1441/*, /api/groups/export"]
    SUPA["Self-hosted Supabase (Postgres, PostgREST, GoTrue)"]
    FIRE["Firebase project qiraat-mobile-sync: Auth + Firestore users/uid/progress/*"]
    NEONFN["Neon Function qiraatsync + Neon Auth + Postgres qiraat_progress"]
  end

  subgraph AND["Android (Compose, one :app module)"]
    ASCR["ReaderScreen tabs / CloudAccountScreen"]
    AVM["ReaderViewModel"]
    ASYNC["CloudAccount + SyncEngine (reflection) + LiveSync"]
    ASTO["Android storage: assets, noBackupFilesDir, databases/, SharedPreferences, Keystore file"]
  end

  RV --> LIB
  RV --> TRK
  QS --> QST
  QS --> NOTES
  MV --> MSTORE
  RS --> TRK
  MUT --> MDB
  SET --> CA
  ACC --> CA
  BKV --> BKC
  ICV --> ICS
  REV --> RAPI
  INT --> UD

  LIB --> BUNDLE
  LIB --> QST
  QST --> OVL
  QST --> BUNDLE
  QLS --> OVL
  MSTORE --> SQL
  MSTORE --> ACCDIR
  TRK --> SQL
  TRK --> ACCDIR
  NOTES --> SQL
  MDB --> SQL
  MDB --> BUNDLE
  CA --> KC
  CA --> ACCDIR
  CA --> FBP
  CA --> NEON
  ICS --> FOLDER
  ICS --> SQL
  BKC --> FOLDER
  BKC --> SQL
  BKC --> OVL

  QLS -->|"GET public Qiraat page, versions, mutoon (no cookies)"| WEB
  RAPI -->|"GET/PATCH/POST qiraat-review (site cookie, Debug)"| WEB
  ICS -.->|"Debug: GET groups/export"| WEB
  WEB --> SUPA
  FBP -->|"identitytoolkit, securetoken, Firestore REST"| FIRE
  NEON -.->|"OAuth + /v1/account, /v1/progress/dataset"| NEONFN

  ASCR --> AVM
  AVM --> ASTO
  AVM --> ASYNC
  ASYNC -->|"Firebase REST (same project and doc layout)"| FIRE
  ASYNC -.->|"legacy Neon REST"| NEONFN
```

Solid arrows are active in the shipping path; dotted arrows are legacy or Debug-only.

## 2. iOS: screen to store to database to storage to sync to backend

Entry: `MutshabehatApp` creates one `CloudAccount`, then `AccountReader` builds `MushafLibrary.load(cloudAccount:)` (re-created whenever the account id changes). If the account is "preparing" it shows `CloudAccountView(isSetup: true)`; otherwise `ReaderView(library:)`. Every other screen below is presented from `ReaderView` (sheets / full-screen covers) or from `ReaderSettingsView`.

| Screen / view | Store or view-model | Database / repository class | Concrete storage | Sync path | Backend |
|---|---|---|---|---|---|
| **Reader page** (`ReaderView`, `MushafPager`, `PageController`, `MushafPageView`) | `MushafLibrary` (page cache of 12), `ReadingTracker` (dwell, position) | `MushafDatabase` (read-only, MushafCore); `QCFFontStore` | Bundle `mushaf.sqlite` (tables `meta, pages, words, surahs, decorations`); Bundle `Fonts/p1..p604.woff2`; `UIAppFonts` + `CTFontManagerRegisterFontsForURL` for `KFGQPC Uthmanic Script HAFS Regular.otf`; UserDefaults `mushaf1441:last-page:v1` (`ReadingPosition`); @AppStorage `mushaf1441:theme:v1`, `app:language:v1`, `mushaf:landscapeView:v1`, `mushaf:pageTurn:v1`, `mushaf:surahBanner:v1`, `mushaf:keepScreenAwake`, `mushaf:autoHidesFooter` | none for page text (read-only bundle) | none |
| **Qiraat layer on page** (colours, marks, `QiraatPreferences`) | `QiraatStore` via `library.qiraat`; `QiraatPreferences` (@Observable) | `QiraatStore` (MushafCore: `catalog.json`, `page-NNN.json`) with overlay directories | Lookup order: `App Support/QiraatImported/` (restored archive) -> bundle `Qiraat/`; live overlay `App Support/QiraatLive/page-NNN.json` wins per page. UserDefaults `mushaf1441:reader-layer:v1`, `mushaf1441:qiraat-filter:v1`, `mushaf1441:qiraat-hide-usul:v1`, `mushaf1441:qiraat-hidden-usul-categories:v1`, `mushaf1441:qiraat-show-subcategory:v1`, `qiraat:first-use-hint:v1` | `QiraatLiveSync` (per page, ETag, polling 10 s doubling to 300 s; Debug 5-15 s) and `QiraatBulkSync` (versions index, 4-way concurrency, state in `QiraatLive/qiraat-versions.json`, UD `qiraat:bulk-sync-completed:v1`, `qiraat:bulk-sync-used-fallback:v1`) | Vercel web app `GET /api/public/v1/qiraat?page=N`, `GET /api/public/v1/qiraat/versions` (Debug: `/api/mushaf-1441/qiraat?page=N`) |
| **Word sheet** (`QiraatSheet`, `VariantCard`, `RulingCard`, compare, references row) | `QiraatStore`, `QiraatReferenceStore`, `QiraatNotesStore` | `QiraatNotesStore` (SQLite, @Observable); `QiraatReferenceStore` (JSON) | `App Support/mushaf_qiraat_notes.sqlite` (table `qiraat_notes`); bundle `QiraatReferences/references.json` (optional, built by `make references`) | notes: Files-folder backup only (`qiraat-notes.sqlite`) | none |
| **Word sheet review section** (Debug only: `QiraatCardReviewSection`, `ReviewEditorEntry`) | `ReviewStore` (ReviewEditor) | `ReviewAPI` + `URLSessionReviewTransport` (MushafCore) | UD `qiraat-review-device-id`; shared `URLSession.shared` cookie jar (site sign-in cookie); bundle `ReviewReference/` (Debug only) | writes straight to the web database via the review API | Vercel `GET/PATCH/POST /api/mushaf-1441/qiraat-review` -> Supabase RPCs |
| **المتون** (`MutoonView`, full-screen cover) | `MatnLibrary` from `library.mutoon`; `QiraatLiveSync.liveMutoonLibrary`; `MatnSymbolSettings` | `MatnLibrary`, `MatnSharhStore`, `MatnOverlay` (MushafCore) | Lookup order: `QiraatLive/QiraatMutoon/` -> `QiraatImported/QiraatMutoon/` -> bundle `QiraatMutoon/{mutoon.json, mutoon-symbols.json, mutoon-sharh.json}`; @AppStorage `mutoon:symbols:v1` | `QiraatLiveSync` mutoon snapshot / `?since=seq` changes feed | `GET /api/public/v1/mutoon[?since=N]` (Debug: `/api/mushaf-1441/mutoon`) |
| **Qiraat search / page summary / أصول index / legend / filter** | `QiraatStore`, `QiraatSearchView` (opens `library.database.url` for word text) | `QiraatSearch`, `UsulIndex`, `QiraatPageSummary` (MushafCore, in memory) | derived from the stores above | none | none |
| **Quran search** (`AyahSearchView`, `AdvancedSearchGuideView`) | `MushafLibrary.searchAyaat` | `MushafDatabase`, `AdvancedQuranSearchEngine` (MushafCore) | Bundle `mushaf.sqlite` search tables `quran_ayah_search, quran_word_search, quran_search_aliases` | none | none |
| **Index / bookmarks / reading statistics / add session / khatma celebration** (`IndexSheet`, `BookmarksView`, `ReadingStatisticsView`, `ReadingDayDetailView`, `AddReadingSessionView`) | `ReadingTracker` (`library.readingTracker`) | `QuranReadingDatabase` (+Activity, +Bookmarks, +Khatma, +Merge) | Guest: `App Support/mushaf_reading.sqlite`. Account: `App Support/CloudAccounts/<sha256(issuer\|uid)>/mushaf_reading.sqlite`. Tables `bookmarks, khatmas, khatma_read_ayahs, reading_days, reading_days_legacy, reading_activity_events, reading_metadata, reading_deletions`. UD `reading.chart.metric`, `reading.chart.range` | Account: `CloudAccountReadingSync` -> `CloudAccount.scheduleSync(.khatma)` (10 s coalesced / 1.5 s), `syncOnScreenAppear(.khatma)`. Guest: `ICloudDatabaseSyncService` (`ReadingSyncing`) writes `ReadingDevices/<device>.sqlite` in the picked folder (Debug only, `AppFeatures.iCloudSyncEnabled`) | Firebase Firestore `users/{uid}/progress/khatma` (see 4.1) |
| **Memorization** (`MemorizationView` full-screen cover, `AyahSheet`, `PageSheet`, `UpdateSheet`, `ReviewView`, dashboard, history, goals) | `MemorizationStore` (@Observable; created by `MemorizationRuntime.makeStore`) | `MemorizationDatabase` (+History, +Transfer, migrations) and MushafCore engines (`MemorizationPlanner`, `ReviewEngine`, `GoalEngine`, `QuranIndex` from `MushafDatabase`) | Guest: `App Support/mushaf_memorization.sqlite`. Account: `CloudAccounts/<hash>/mushaf_memorization.sqlite`. Tables `memorization_ayahs, memorization_batches, memorization_events, memorization_goals, memorization_meta`. UD `memorization:show-banner-mark:v1`, `memorization:show-ayah-marker:v1` | Account: `store.onDataChanged` -> `CloudAccount.scheduleSync(.memorization, delay 1.5)`; `syncOnScreenAppear(.memorization)`. Guest: backup only (`BackupController` auto-backup on change/foreground) | Firebase Firestore `users/{uid}/progress/memorization` |
| **المتشابهات** (`MutshabehatView`, editor, magazine, diff, word linker; full-screen cover) | direct (`MutshabehatView` calls the database) | `MutshabehatDatabase.shared` | `App Support/mutshabehat.sqlite`, created on first run by copying bundle `mutshabehat.sqlite` (Release build strips private `unote` notes from the bundled copy). Tables `groups, verses, parts, automated_groups, group_deletions`. Not per-account | Folder sync (Debug): `mutshabehat.sqlite` + `manifest.json` in picked folder; Debug-only direct web import. Backup includes `mutshabehat.sqlite` | Debug only: Vercel `GET /api/groups/export?format=json` (user session required) |
| **Settings** (`ReaderSettingsView`) | hub: `CloudAccount`, `QiraatPreferences`, bindings | opens Account, Statistics, Bookmarks, ICloudSync (Debug), Backup, Theme, Banner, Language, Usul categories, Developer, Acknowledgements | UD keys listed above, `developer:card-review:v1` | n/a | `AcknowledgementsView` opens web pages `/privacy`, `/privacy/en`, `/support`, `/support/en` in Safari |
| **Account and sync** (`CloudAccountView`) | `CloudAccount` (@Observable, owns session, busy, conflicts, lastSync) | `FirebaseEmailAuth`, `FirebaseProgress` (Firebase mode) or `CloudAuthClient` + REST (Neon mode); `ProgressDataset`/`ProgressSnapshot`/`ProgressDelta` (extensions on both SQLite classes) | Keychain generic password (service `com.shazlka.qiraat.cloud`, account `session`) holds the JSON session (account id, access and refresh tokens, expiry, issuer, email, name); per-account dir `CloudAccounts/<hash>/` with `setup-completed`, `<dataset>-baseline.json`, `<dataset>-snapshot.bin` | see section 4 | Firebase (Release) or Neon Function (Debug fallback) |
| **Backup** (`BackupSettingsView`) | `BackupController` (`library.backupController`; nil in account mode) | `BackupService`, `RestoreService`, `QiraatBackupService`, `StoreMaintenanceGate` | Folder the person picked in Files: `<folder>/Backups/{latest,history,shared}` with `manifest.json`, `memorization.sqlite`, `memorization.json`, `reading.sqlite`, `mutshabehat.sqlite`, `qiraat-notes.sqlite`, Qiraat archive; security-scoped bookmark in UD `icloud:sync:folder_bookmark`; safety copies `App Support/BackupSafetyCopies/`; UD `backup:last-success:v1` | local file copy to the picked folder (a Files provider such as iCloud Drive moves it) | none |
| **iCloud/Files folder sync** (`ICloudSyncSettingsView`) | `ICloudDatabaseSyncService.shared` | same service | UD `icloud:sync:auto_enabled`, `icloud:sync:last_date`, `icloud:sync:folder_bookmark`, `icloud:sync:imported:{mutshabehat,qiraat}`, `reading:sync:device-id:v1`; ubiquity container `iCloud.com.shazlka.qiraat/Documents` (no `.entitlements` file exists in `apps/ios`, so this path is effectively unavailable) | **Release disables it** (`AppFeatures.iCloudSyncEnabled = false`); only the Files-picker bookmark survives for manual backup | none |
| **App Intents** (`QiraatIntents`) | `AppIntentRouter.shared` | `ReadingPosition` | UD `mushaf1441:last-page:v1` | none | none |
| **Developer data transfer** (Debug) | `DeveloperDataSettingsView` | `QiraatBackupService`, `MutshabehatDatabase` | share-sheet export/import of `mutshabehat.sqlite`, Qiraat archive | none | none |

### 2.1 How `MushafLibrary` wires things (hidden coupling)

- `MushafLibrary.init` opens `mushaf.sqlite` and `Fonts/` from `Bundle.main` (throws `missingResource` if absent), builds the `QiraatStore` from `QiraatImported/` first and the bundled `Qiraat/` as fallback, both with the `QiraatLive/` overlay, and calls `cloudAccount?.attach(library:)`.
- Reading DB: `accountDirectory == nil` -> `QuranReadingDatabase.shared`; else a per-account file. Memorization is the same via `MemorizationRuntime`. **Mutshabehat DB and Qiraat notes are never per-account** (`UserStores.live` names `.shared`).
- `backupController` is only created when `accountDirectory == nil`, so signed-in users have no in-app backup.
- Tests/UI tests inject through launch arguments (`-page`, `-open-memorization`, `-mutoon-fixture`, `-qiraat-references-fixture`, `-review-stub`) and env `QIRAAT_TEST_ISOLATION`, `QIRAAT_UI_TEST_NO_ANIMATIONS` (all Debug only).

## 3. Bundled read-only data assets (iOS)

All generated under `apps/ios/Generated/` (gitignored: licence and size) and copied into the app bundle by `project.yml` build phases. `preBuildScripts` fail the build if they are missing.

| Asset | Produced by | Bundle name | Loaded by | Notes |
|---|---|---|---|---|
| `mushaf.sqlite` (~56 MB, schema v2) | `scripts/build_mushaf_db.py` from `packages/quran-data/mushaf1441/fixtures` of the web repo | `mushaf.sqlite` | `MushafLibrary.init` -> `MushafDatabase(url:)` | Read-only. Tables `meta, pages, words, surahs, decorations, quran_ayah_search, quran_word_search, quran_search_aliases`. The same file is copied to Android assets. |
| `mutshabehat.sqlite` (~1.3 MB) | `scripts/build_mutshabehat_db.py` (from `mutshabehat_seed.json`) | `mutshabehat.sqlite` | `MutshabehatDatabase.init` copies it to App Support once | Post-build script nulls `groups.unote` in Release unless `KEEP_PRIVATE_NOTES=YES`. |
| QCF V2 fonts `p1..p604.woff2` | `scripts/fetch_qcf_fonts.sh` from the Quran Foundation CDN (override var `QCF_FONT_BASE`) | `Fonts/` (folder) | `QCFFontStore(directory:)` via `MushafLibrary`; CoreText per page, never another page's font | Not in git (licence). |
| `KFGQPC Uthmanic Script HAFS Regular.otf` | in `Generated/Fonts` | `Fonts/` | `Info.plist UIAppFonts` + `MushafLibrary.registerHafsFontIfNeeded` | Used for plain ayah text (search, cards). |
| `Qiraat/catalog.json` + `page-001..604.json` | `scripts/fetch_qiraat.py` (live web API `/api/mushaf-1441/qiraat?page=N`; `--source fixtures` offline) | `Qiraat/` (folder) | `MushafLibrary.init` -> `QiraatStore(directory:overlayDirectory:)` | Snapshot; updated at runtime by the live overlay. |
| `QiraatMutoon/{mutoon, mutoon-symbols, mutoon-sharh}.json` | `scripts/build_mutoon.py`, `build_matn_symbols.py`, `build_matn_sharh.py` | `QiraatMutoon/` (optional) | `MushafLibrary.mutoon` -> `MatnLibrary(directory:)` | Release includes `mutoon-sharh.json` only with `INCLUDE_COMMENTARY=YES`. |
| `QiraatReferences/references.json` | `make references` (person's own data) | `QiraatReferences/` (optional) | `MushafLibrary.qiraatReferences` (lazy) -> `QiraatReferenceStore` | Several MB, read on first Qiraat card. |
| `ReviewReference/` (nquran, الشامل) | `make review-data` | Debug only | ReviewEditor `ReferenceProvider` | Never in Release (`make release-guard`). |
| Assets.xcassets, `Localizable.xcstrings`, `AppShortcuts.xcstrings`, `PrivacyInfo.xcprivacy` | committed | standard | SwiftUI / system | - |
| Surah banners | `scripts/make_surah_banners.swift` | assets | `SurahBannerStyle` | - |

Android bundles the same data differently (section 7).

## 4. Sync paths

### 4.1 Account progress sync, Firebase v2 (current)

Active when the Info.plist key `QiraatFirebaseAPIKey` (build setting `QIRAAT_FIREBASE_API_KEY` from gitignored `Config.xcconfig`) starts with `AIza` (`CloudConfiguration.current`). Then `origin == issuer == https://qiraat-mobile-sync.firebaseapp.com` and the Neon path is not used. Datasets: `khatma` (tables `khatmas, khatma_read_ayahs, reading_days, reading_days_legacy, reading_activity_events, reading_deletions`) and `memorization` (`memorization_ayahs, memorization_batches, memorization_events, memorization_goals, memorization_meta`). Bookmarks and preferences are local only.

- **Auth** (`FirebaseEmailAuth`): email/password via Firebase Identity Toolkit and Secure Token REST, API key sent as `?key=`. The returned Firebase ID token is the bearer for Firestore; refresh tokens are checked against project id `qiraat-mobile-sync`.
- **Layout** (`FirebaseProgress`, mirrored by `cloud/firebase/firestore.rules`, owner-only):
  - `users/{uid}/progress/meta` (revisions of both datasets, 1 read per poll)
  - `users/{uid}/progress/{khatma|memorization}` manifest (schema 1 checkpoint, or schema 2: `revision, baseRevision, deltaCount<=30, uploadId, chunkCount<=32, byteCount, sha256`)
  - `.../{dataset}/uploads/{uploadId}/chunks/{00..31}` (512 KiB byte chunks of the gzip snapshot)
  - `.../{dataset}/deltas/{revision}` (<=768 KiB compressed per-table delta; compaction at 20)
  - Writes use `PATCH` with preconditions and one `documents:commit` for the manifest, so a revision bump is atomic.
- **Algorithm** (`CloudAccount.syncDataset`): read remote revision, compare to local baseline (`<dataset>-baseline.json`: revision + fingerprint) and to the cached base snapshot (`<dataset>-snapshot.bin`); no-op, take cloud, upload local (delta when possible), or 3-way semantic merge when both changed; unresolved cases become a conflict the user resolves in `CloudAccountView`.
- **Polling**: foreground loop in `ReaderView` using `CloudAccount.liveSyncInterval` (30 s, then 60, 120 s while idle in Firebase mode; 5 s legacy), `flushPendingSync` on background and disappear.
- **Invariants** (AGENTS.md 4a): no `INSERT OR REPLACE` on `khatmas` / `memorization_batches`; delta hashing is canonical sorted JSON SHA-256 and must match Android `ProgressDeltaCodec`.

### 4.2 Account progress sync, Neon function (legacy, still compiled)

Used only when no Firebase key is present and the three Info.plist keys from build settings `QIRAAT_CLOUD_ORIGIN`, `QIRAAT_CLOUD_ISSUER`, `QIRAAT_CLOUD_CLIENT_ID` exist (defined in `project.yml` for **Debug only**; Release has none, so Release without a Firebase key has no account sync at all).

- Sign-in: PKCE authorization-code flow against Neon Auth (Better Auth). `CloudAuthClient` drives `oauth2/authorize`, `sign-in/email` or `sign-up/email`, `oauth2/continue`, `oauth2/consent` natively (cookies in an ephemeral session); `CloudAccount.signInWithBrowser` can use `ASWebAuthenticationSession` with callback scheme `com.shazlka.qiraat` and `/auth/mobile-callback`. Tokens from `oauth2/token`; revoke at `oauth2/revoke`.
- Data: `GET /v1/account`, `GET /v1/progress/{dataset}?known=<rev>`, `PUT /v1/progress/{dataset}` (JSON `{revision, snapshot}`), bearer = OAuth access token (EdDSA JWT verified against issuer keys, audience = function origin).
- Backend: `apps/ios/cloud/server.js` (built by `cloud/build.js` into `dist/index.mjs`, deployed as a Neon Function), Postgres table `qiraat_progress(account_id, dataset, revision, snapshot jsonb)` with FORCE row-level security bound to the session variable `qiraat.account_id`; rate limits 180 req/min per IP and 60 PUT/min per account; 409 on revision conflict.
- `cloud/firebase/migrate-neon-progress.mjs` and `export-neon-progress.sql` migrate Neon rows into Firestore.

### 4.3 Qiraat data live sync (web to app, read-only)

`QiraatLiveSync` / `QiraatBulkSync` fetch public JSON, validate size (page 8 MiB, mutoon 32 MiB) and shape, and write overlay files; nothing is ever sent to the web. Release uses an ephemeral `URLSession` with cookies disabled (`PublicLiveSyncSession`). Debug builds read the cookie-gated `/api/mushaf-1441/*` routes (`LiveSyncRoute.current = .reviewRoutes`) so web edits appear within seconds; the comment in `AppEndpoints.swift` says the DEBUG value must be switched to `.publicAPI` before publishing.

### 4.4 Folder sync and backup (local files)

`ICloudDatabaseSyncService` (Debug only) and `BackupService` read and write a folder the person chose in Files (security-scoped bookmark). Payload files: `manifest.json`, `mutshabehat.sqlite`, `mutshabehat.json`, `qiraat.qiraatdata`, `ReadingDevices/<deviceId>.sqlite`, `Backups/latest|history|shared/*`. Guarded by `StoreMaintenanceGate` so backup, restore and sync never overlap.

## 5. Network endpoints

No API key or token values appear here. "Client" is the code that calls it.

| # | Host and path | Method | Auth | Called by (iOS unless stated) | Build | Backend component |
|---|---|---|---|---|---|---|
| 1 | `mutshabehat-v2.vercel.app/api/public/v1/qiraat?page=N` | GET | none; cookies disabled; optional `If-None-Match` | `QiraatLiveSync.liveURL`, `QiraatBulkSync` | Release + Debug (non-review) | Next.js route `src/app/api/public/v1/qiraat/route.ts` (anon Supabase read; `Cache-Control: public, s-maxage=15`) |
| 2 | `.../api/public/v1/qiraat/versions` | GET | none | `QiraatLiveSync.fetchVersions` (bulk pass) | both | `.../qiraat/versions/route.ts` |
| 3 | `.../api/public/v1/mutoon[?since=N]` | GET | none | `QiraatLiveSync` (mutoon snapshot / changes feed) | both | `.../mutoon/route.ts` |
| 4 | `.../api/mushaf-1441/qiraat?page=N` | GET | site session cookie (shared `URLSession.shared`) | `QiraatLiveSync` with `LiveSyncRoute.reviewRoutes` | Debug | `src/app/api/mushaf-1441/qiraat/route.ts` |
| 5 | `.../api/mushaf-1441/mutoon[?since=N]` | GET | site cookie | `QiraatLiveSync` | Debug | `.../mutoon/route.ts` |
| 6 | `.../api/mushaf-1441/qiraat-review` (query for page/history/overview) | GET | site cookie; header `User-Agent: Qiraat-iOS-Review`; the route auto-signs-in with server-side owner credentials when no cookie (env keys `AUTOLOGIN_EMAIL`, `AUTOLOGIN_PASSWORD`) | `ReviewAPI` (ReviewEditor) | Debug | `src/app/api/mushaf-1441/qiraat-review/route.ts` -> Supabase RPCs `qiraat_review_*` |
| 7 | same path | PATCH, POST | same; body carries `action`, `entryId`, `version`, `deviceId` | `ReviewAPI` edits, bulkApply, undo | Debug | same |
| 8 | `.../api/groups/export?format=json` | GET | web user session (401 if none) | `ICloudDatabaseSyncService.syncDirectlyFromWeb` | Debug | `src/app/api/groups/export/route.ts` |
| 9 | `.../privacy`, `/privacy/en`, `/support`, `/support/en` | GET (Safari) | none | `AcknowledgementsView` (opens in browser) | both | web static pages |
| 10 | `https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword` and `accounts:signUp` | POST | API key query param (`QIRAAT_FIREBASE_API_KEY`) | `FirebaseEmailAuth.signIn`; Android `FirebaseEmailAuth.kt` | both | Firebase Auth |
| 11 | `.../v1/accounts:sendOobCode` | POST | API key (+ ID token for verification) | `sendVerification`, `sendReset` | both | Firebase Auth |
| 12 | `https://securetoken.googleapis.com/v1/token` | POST | API key; refresh token in form | `FirebaseEmailAuth.refresh` | both | Firebase Auth |
| 13 | `https://firestore.googleapis.com/v1/projects/qiraat-mobile-sync/databases/(default)/documents/users/{uid}/progress/{meta,khatma,memorization}` | GET | `Authorization: Bearer <Firebase ID token>`; rules require `request.auth.uid == uid` | `FirebaseProgress.readMeta`, `read`; Android `FirebaseProgress.kt` | both | Firestore |
| 14 | same, `.../{dataset}`, `.../deltas/{rev}`, `.../uploads/{id}/chunks/{NN}` | PATCH (create/update with preconditions) | Bearer ID token | `writeV1`, `writeV2`, `stageDeltaDocument`, `stageChunks` | both | Firestore |
| 15 | `https://firestore.googleapis.com/v1/projects/qiraat-mobile-sync/databases/(default)/documents:commit` | POST | Bearer ID token | `commitManifestV2`, `cleanupOldArtifacts` | both | Firestore |
| 16 | Neon Function origin (`QIRAAT_CLOUD_ORIGIN`) `GET /v1/account` | GET | Bearer OAuth access token | `CloudAccount.completeSignIn`; Android `CloudAccount.kt` | Debug (legacy) | `cloud/server.js` |
| 17 | same origin `GET /v1/progress/{khatma\|memorization}?known=<rev>` | GET | Bearer OAuth token | `CloudAccount.syncDataset` | Debug (legacy) | `cloud/server.js` -> table `qiraat_progress` |
| 18 | same origin `PUT /v1/progress/{dataset}` | PUT | Bearer OAuth token; JSON only (415 otherwise) | `CloudAccount.upload` | Debug (legacy) | `cloud/server.js` (409 on stale revision) |
| 19 | same origin `GET /auth/sign-in`, `/auth/consent`, `/auth/login.js`, `/auth/mobile-callback` | GET | none | browser sign-in page, deep-link bounce to `com.shazlka.qiraat://cloud/callback` | Debug (legacy) | `cloud/server.js` |
| 20 | Neon Auth issuer (`QIRAAT_CLOUD_ISSUER`) `/oauth2/authorize`, `/oauth2/token`, `/oauth2/revoke`, `/oauth2/continue`, `/oauth2/consent`, `/sign-in/email`, `/sign-up/email` | GET / POST | PKCE client id (`QIRAAT_CLOUD_CLIENT_ID`), no secret; session cookie for continue/consent | `CloudAuthClient`, `CloudAccount.token/refresh/revoke`; Android `CloudAuthClient.kt`, `CloudAccount.kt` | Debug (legacy) | Neon Auth (Better Auth) |
| 21 | `https://verses.quran.foundation/fonts/quran/hafs/v2/woff2/` | GET | none | build script `fetch_qcf_fonts.sh`, not the app | build time | Quran Foundation CDN |
| 22 | `.../api/mushaf-1441/qiraat?page=N` | GET | cookie | build script `fetch_qiraat.py` (also `/api/groups/export` in `sync_webapp_to_icloud.py`) | build time | web app |

Behind rows 1-8 the Vercel app talks to the self-hosted Supabase (Postgres + PostgREST + GoTrue, exposed through Tailscale Funnel) with the anon key for the public routes and a user session for the others.

The Android app calls rows 10-20 only (no calls to the web app's `/api/*`).

## 6. Local storage inventory (iOS)

| Kind | Name | Owner class | Notes |
|---|---|---|---|
| SQLite | `mushaf.sqlite` (bundle, read-only) | `MushafDatabase` | pages/words/search |
| SQLite | `Application Support/mushaf_reading.sqlite` (guest) or `CloudAccounts/<hash>/mushaf_reading.sqlite` | `QuranReadingDatabase` | WAL; per-account dir marked excluded from iCloud device backup |
| SQLite | `Application Support/mushaf_memorization.sqlite` or per-account | `MemorizationDatabase` | migrations v1+, device id in `memorization_meta` |
| SQLite | `Application Support/mutshabehat.sqlite` | `MutshabehatDatabase` | seeded from bundle; always global |
| SQLite | `Application Support/mushaf_qiraat_notes.sqlite` | `QiraatNotesStore` | table `qiraat_notes`; always global |
| JSON dirs | `Application Support/QiraatLive/` (`page-NNN.json`, `qiraat-versions.json`, `QiraatMutoon/`) | `QiraatLiveSync`, `QiraatStore` | overlay |
| JSON dirs | `Application Support/QiraatImported/` | `QiraatBackupService` | installed from a restored archive |
| Files | `CloudAccounts/<hash>/{setup-completed, khatma-baseline.json, memorization-baseline.json, *-snapshot.bin}` | `CloudAccount` | hash = SHA-256 of `issuer\|uid` |
| Files | `Application Support/BackupSafetyCopies/` | `BackupController` | pre-restore copies |
| Keychain | service `com.shazlka.qiraat.cloud`, account `session` | `CloudAccount` | only secret the app stores |
| Security-scoped bookmark | UD `icloud:sync:folder_bookmark` | `ICloudDatabaseSyncService`, `BackupFolder` | folder picked in Files |
| UserDefaults (prefixes) | `mushaf1441:`, `mushaf:`, `app:`, `qiraat:`, `memorization:`, `mutoon:`, `icloud:sync:`, `reading:sync:`, `reading.chart.`, `backup:`, `developer:`, `qiraat-review-device-id` | various | exact keys in section 2 |

## 7. Android (secondary)

Single Activity (`MainActivity`) -> `ReaderScreen(model)` or `CloudAccountScreen(isSetup)`. `ReaderViewModel` is the composition root (the equivalent of iOS `MushafLibrary`) and opens everything on `Dispatchers.IO` at start.

| Screen (Compose) | View-model member | Repository / DB class | Concrete storage | Sync | Backend |
|---|---|---|---|---|---|
| Reader tab (`ReaderScreen`, `MushafPageCanvas`) | `model.page(n)`, `fontStore`, `readingTracker` | `MushafDatabase` (read-only), `QcfFontStore` | asset `data/mushaf.sqlite` copied once to `noBackupFilesDir/mushaf.sqlite`; asset `fonts/p{N}.ttf` (converted from woff2 by `scripts/convert_fonts.py`); SharedPreferences `reader` key `mushaf1441:last-page:v1` | none | none |
| Qiraat layer and cards (`QiraatUi`) | `qiraatStore`, `references`, `matnLibrary`, `QiraatPreferences` | `QiraatStore`, `MatnLibrary`, `QiraatReferenceStore` | assets `qiraat/` (catalog + pages), `qiraat_mutoon/`, `qiraat_references/references.json`; SharedPreferences `reader`: `qiraat.enabled`, `qiraat.filter`, `qiraat.farsh-only`, `qiraat.hidden-usul` | **none (bundled only; no live web fetch)** | none |
| المتشابهات tab (`MutshabehatLibraryScreen`) | `mutshabehatStore` | `SQLiteMutshabehatStore` | asset `data/mutshabehat.sqlite` -> `noBackupFilesDir/mutshabehat.sqlite` (tables as iOS); not per-account, not synced | none | none |
| البحث tab (`QuranSearchScreen`) | `searchAyahs` | `QuranSearchEngine`, advanced parser/morphology | tables in `mushaf.sqlite` | none | none |
| Khatma / reading statistics (`KhatmaStatsUi`, `ReadingUi`) | `readingTracker` | `QuranReadingDatabase` | `databases/mushaf_reading.sqlite` (guest) or `noBackupFilesDir/cloud-accounts/<sha256(issuer\|uid)>/mushaf_reading.sqlite`; SharedPreferences `reading_chart` | `onDataChanged` -> `LiveSync.scheduleKhatmaSync` -> `SyncEngine`/`CloudAccount.sync` | Firestore `users/{uid}/progress/khatma` (rows 13-15) |
| الحفظ tab (`MemorizationUi`) | `memorizationStore` | `SQLiteMemorizationDatabase` | `databases/mushaf_memorization.sqlite` or per-account | `LiveSync.scheduleMemorizationSync` | Firestore `.../memorization` |
| Settings (`SettingsScreen`) | `settingsPreferences` | `SettingsPreferences` | SharedPreferences `reader_settings`: `mushaf1441:theme:v1`, `app:language:v1`, `reader:keep-screen-awake`, `reader:auto-hide-footer` | none | none |
| Account (`CloudAccountScreen`, `NativeSignIn`) | `cloudAccount`, `FirebaseV13Bridge` | `CloudAccount`, `FirebaseEmailAuth`, `CloudAuthClient` | `noBackupFilesDir/qiraat-cloud-session` (AES-GCM, key in AndroidKeyStore); baselines, snapshots and `khatma-deletions.json` in the account dir; deep link `com.shazlka.qiraat://cloud/callback` | Firebase mode when `BuildConfig.QIRAAT_FIREBASE_API_KEY` starts with `AIza`; else Neon (`QIRAAT_CLOUD_ORIGIN`, `QIRAAT_CLOUD_ISSUER`, `QIRAAT_CLOUD_CLIENT_ID` Gradle properties, Debug defaults in `app/build.gradle.kts`) | rows 10-20 |
| Backup (`BackupUi`) | `backupService` | `BackupService` (hash manifest) | user-chosen document via Storage Access Framework; entries `memorization.sqlite`, `reading.sqlite`, `memorization.json` | manual | none |

Android notes: manifest allows only `INTERNET`, `allowBackup=false`. Build wiring and secrets: Gradle property `-PQIRAAT_FIREBASE_API_KEY` (read locally from `apps/ios/Config.xcconfig`), inlined to `BuildConfig`; the shipped APK is a patched build of an approved base APK (`scripts/patch_approved_apk.py`), see the reflection-based `SyncEngine`.

## 8. Config keys and where they enter (names only)

| Key | Where defined | Consumed by | Note |
|---|---|---|---|
| `QIRAAT_FIREBASE_API_KEY` | iOS gitignored `Config.xcconfig` -> Info.plist `QiraatFirebaseAPIKey`; Android Gradle property -> `BuildConfig` | `CloudConfiguration.current`, `FirebaseEmailAuth`, Android `CloudAccount` | Selects Firebase mode when it starts with `AIza`. Client API key, restricted by Firestore rules rather than secrecy. |
| `QIRAAT_CLOUD_ORIGIN`, `QIRAAT_CLOUD_ISSUER`, `QIRAAT_CLOUD_CLIENT_ID` | iOS `project.yml` (Debug only); Android `build.gradle.kts` defaults | Neon path | Public identifiers. |
| `SUPABASE_ANON_KEY` | iOS `Config.xcconfig` | **nothing in `Sources`, `MushafCore`, `project.yml`, Makefile or scripts reads it** | Stale entry; the app does not talk to Supabase directly. |
| `DEVELOPMENT_TEAM` | gitignored `Signing.xcconfig` | signing | written by `scripts/device.py` |
| `AUTOLOGIN_EMAIL`, `AUTOLOGIN_PASSWORD` | Vercel env (web) | `/api/mushaf-1441/qiraat-review` | server-side only. |
| `KEEP_PRIVATE_NOTES`, `INCLUDE_COMMENTARY` | Xcode build settings | post-build scripts | gate private notes and commentary in Release. |
| `NEON_AUTH_URL`, `QIRAAT_ORIGIN`, `DATABASE_URL` | Neon Function variables | `cloud/server.js` | not in the clients. |

## 9. Risks and observations about the connection layer

1. **Everything funnels through `MushafLibrary`** (iOS) and `ReaderViewModel` (Android); account switching works by re-creating the whole library. Anything holding an old `library`, a `.shared` store, or a Notification observer survives that and may point at the wrong account.
2. **Account mode is partial.** Reading and memorization are per-account and synced; Mutshabehat, Qiraat notes, bookmarks and settings stay global/local; `backupController` is disabled while signed in; `CloudAccount.importGuest` reads the guest `QuranReadingDatabase.shared` and `MemorizationDatabase()` directly.
3. **Two auth/sync stacks coexist** (Firebase v2 and Neon). The Neon one is only reachable in Debug, but all its code, `cloud/server.js` and Android twin remain and share `CloudAccount`, so modularizing `Cloud` means keeping or deleting a second protocol deliberately.
4. **Debug and Release differ on the network surface**: Debug live-syncs from cookie-protected `/api/mushaf-1441/*` and can write to the production review API; Release uses only the public cookie-less routes. `AppEndpoints.swift` itself says the Debug route must be flipped before publishing. The review route proceeds even when no user is found and can auto-login with server env credentials, so its protection depends on Supabase RPC checks (`qiraat_review_is_editor`) and server config; worth a security review before the owner's Debug tooling is ever reachable from untrusted devices.
5. **iCloud folder sync is compiled out of Release** (`AppFeatures.iCloudSyncEnabled = false`) and the ubiquity path cannot work without an entitlement (none found), so Release data protection for guests is only the manual Files-folder backup.
6. **Android has no live web sync** for Qiraat data and no ReviewEditor; its Qiraat data changes only with a new APK. Its `SyncEngine` reaches `CloudAccount` and the view model by reflection, which breaks silently on renames.
7. **Android DB location mismatch**: the production path opens progress DBs under `databases/` (`getDatabasePath`) while `QuranReadingDatabase.open(Context)` defaults to `filesDir`; the Context overload is unused today but is a trap.
8. **Stale/unused config** (`SUPABASE_ANON_KEY` in `Config.xcconfig`) should be removed so no secret lives in a file that is not needed.
