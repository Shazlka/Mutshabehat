# iOS vs Android Code-Level Parity Audit

Source of truth: `apps/ios` (`Sources/` + `MushafCore/`). Target audited: `apps/android` (`app/src/main/java/com/shazlka/qiraat/`).
Checklist input: `docs/parity/PARITY_CHECKLIST.md` (397 rows; audited strictly by reading source code, without modifying any checklist or source file).

> **Excluded / In-progress scope:** `apps/android/app/src/main/java/com/shazlka/qiraat/backup` and memorization history import are actively being modified by another agent and were ignored; all 29 rows in that scope are classified as `UNSURE` (`UNSURE: in progress`).

> **Read with care (2026-12-05):** written by Antigravity from source reading only; most rows are not independently verified. Spot-checked and confirmed: RDR-105/QRT-002 (Qiraat search opens ayah search), RDR-058 (khatma celebration opens Settings), INV-9 (delta cap 512 KB vs 768 KB), MEM-007 (the learning switch is written as is; the code says this is long-standing Android behaviour). APP-002, APP-015, CLD-013, CLD-015 and CLD-016 describe the **intentional** shared database (project rule: always use the shared user database) and must not be "fixed" without Amr's decision. The 29 backup/history rows marked in progress were changed in builds 14–15.

---

## 1. Summary Counts

| Class | Count | Share |
|---|---:|---:|
| `PRESENT` | 180 | 45.3% |
| `DIFFERS` | 87 | 21.9% |
| `MISSING` | 82 | 20.7% |
| `PLATFORM` | 19 | 4.8% |
| `UNSURE` (`in progress`) | 29 | 7.3% |
| **Total** | **397** | **100.0%** |

Breakdown by section (`PRESENT` / `DIFFERS` / `MISSING` / `PLATFORM` / `UNSURE`):
`APP` 5/9/2/1/0 (17) · `INT` 0/0/0/8/0 (8) · `RDR` 53/17/18/1/0 (89) · `QRT` 13/12/15/0/0 (40) · `MUT` 13/5/4/0/0 (22) · `REV` 0/0/27/0/0 (27) · `INV` 7/2/1/0/1 (11) · `TMR` 7/3/1/1/3 (15) · `UNDO` 2/1/0/0/2 (5) · `RDG` 16/8/2/0/0 (26) · `MEM` 25/7/2/0/2 (36) · `CLD` 22/11/1/0/0 (34) · `BAK` 0/1/1/6/19 (27) · `DSN` 9/8/5/1/1 (24) · `CORE` 8/3/3/1/1 (16).

---

## 2. All `MISSING` and `DIFFERS` Rows (169 rows, Ordered by User Impact — Data Loss First)

Paths below abbreviate `apps/ios/Sources/` as `ios:` and `apps/android/app/src/main/java/com/shazlka/qiraat/` as `and:`.

### Tier 1 — Data Loss, Account Data Mixing, or Database Corruption Risk (19 rows)

| ID | Class | Impact & Evidence |
|---|---|---|
| APP-002 | DIFFERS | **Account data mixing:** `ios:MutshabehatApp.swift:10`, `ios:MushafLibrary.swift:113-122` isolate SQLite DBs per `accountID`; `and:MainActivity.kt:71-78` keys `ReaderViewModel` by `accountId`, but `and:ReaderViewModel.kt:66-72` always opens shared `mushaf_reading.sqlite` / `mushaf_memorization.sqlite` regardless of account. |
| APP-015 | DIFFERS | **Shared reading DB:** `ios:MushafLibrary.swift:114-122` puts each signed-in account's `mushaf_reading.sqlite` in its own `isExcludedFromBackup` directory; `and:ReaderViewModel.kt:66-72` always opens the shared `getDatabasePath("mushaf_reading.sqlite")` (account dir holds sync metadata only). |
| CLD-013 | DIFFERS | **No per-account DB isolation:** `ios:CloudAccount.swift:141-152` & `ios:MushafLibrary.swift:113-122` store both sync metadata and per-account SQLite DBs in `CloudAccounts/<sha256>/`; `and:CloudAccount.kt:62-65,101-115` creates `noBackupFilesDir/cloud-accounts/<sha256>/` + `setup-completed`, but `and:ReaderViewModel.kt:66-72` keeps progress in shared DBs. |
| CLD-016 | DIFFERS | **Sign-out does not return to guest DBs:** `ios:CloudAccount.swift:298-319` + `ios:MutshabehatApp.swift:10` return to separate guest SQLite files on sign-out; `and:CloudAccount.kt:380-389` signs out while keeping the shared local DB (`and:ReaderViewModel.kt:66-72`), so signed-out or subsequent accounts read and overwrite the previous account's local progress. |
| CLD-015 | DIFFERS | **Guest progress copy is a no-op / hidden after setup:** `ios:CloudAccountView.swift:41-43,241` lets users copy isolated guest DBs into an empty account DB anytime; `and:CloudAccount.kt:292-361` only exposes the button while `preparing == true`, and `guestSnapshot()` reads the exact same shared SQLite files that `model.readingDb`/`memorizationDb` already opened. |
| INV-8 | MISSING | **No failed-migration write lock:** Searched `and:memorization/MemorizationDatabase.kt`, `MemorizationStore.kt`, `MemorizationParityUi.kt`. Unlike `ios:Memorization/MemorizationDatabase.swift:14,54-90` & `ios:Memorization/MemorizationView.swift:65-77`, Android has no schema version check, no `failedMigration` write-block, and no `memo-storage-problem` banner. |
| MEM-002 | MISSING | **No corrupt/newer memorization DB lockout:** Searched `and:memorization/MemorizationDatabase.kt`, `MemorizationStore.kt`, `MemorizationParityUi.kt`. Opening a corrupt or newer-schema DB never blocks writes or displays `memo-storage-problem`. |
| MEM-001 | DIFFERS | **Unversioned memorization schema setup:** `ios:Memorization/MemorizationDatabase.swift:54-81` runs transactional `MemorizationMigrations.all` and records `memorization_meta.schema_version`; `and:memorization/MemorizationDatabase.kt:65-130` runs raw `CREATE TABLE IF NOT EXISTS` statements with no `schema_version` tracking. |
| CORE-012 | MISSING | **No validated transactional SQLite file replacement (`SQLiteFile`):** Searched `and:core/`, `and:reading/QuranReadingDatabase.kt:1354-1367`, `and:memorization/MemorizationDatabase.kt:582-595`, `and:mutshabehat/MutshabehatStore.kt`. Android has no shared `SQLiteFile` (`validate`, `checkpointTruncate`, `replaceContents` with FK/integrity checks and rollback). |
| RDG-023 | DIFFERS | **Unvalidated reading DB import overwrite:** `ios:Reading/QuranReadingDatabase.swift:96-125` exports via online backup (`SQLiteSnapshot`) and imports via `SQLiteFile.replaceContents` (validates required tables, integrity, FKs, restores prior DB on failure); `and:reading/QuranReadingDatabase.kt:1330-1370` closes DB and overwrites directly via `.tmp` rename with no validation or rollback copy. |
| MEM-007 | DIFFERS | **Update sheet silently clears `is_learning` flag:** `ios:Memorization/UpdateSheet.swift:309` passes `learning: learning ? true : nil` (off leaves existing `is_learning` unchanged); `and:memorization/MemorizationSheetsUi.kt:190-191` passes `learning` boolean directly (`false` when off), clearing `"قيد الحفظ"` across all selected ayahs. |
| RDG-002 | DIFFERS | **No automatic reading legacy migration on open:** `ios:Reading/QuranReadingDatabase.swift:223-239` migrates pre-event `reading_days` into `reading_days_legacy` (guarded by `reading_metadata.reading_events_migrated`) and adds missing `seconds_read` column on open; `and:reading/QuranReadingDatabase.kt:102-180` creates the tables but never runs `reading_events_migrated` or `ALTER TABLE` on open (only handles legacy rows during `mergeFrom`). |
| MUT-019 | DIFFERS | **Mutshabehat SQLite lacks WAL mode:** `ios:Mutshabehat/MutshabehatDatabase.swift` enables WAL and foreign keys; `and:mutshabehat/MutshabehatStore.kt:33-44` sets `PRAGMA foreign_keys = ON` and seeds from bundle, but never calls `enableWriteAheadLogging()`. |
| INV-9 | DIFFERS | **Delta payload size cap is 512 KB instead of 768 KB:** `ios:Cloud/FirebaseProgress.swift:5-8` sets `maxDeltaBytes = 768 * 1024`; `and:cloud/FirebaseProgress.kt:17-19,262` checks `compressedDelta.size <= CHUNK_SIZE` (`512 * 1024`), forcing unnecessary full checkpoint rewrites for 512–768 KB deltas (`QZD1`, 32 MB cap, v2 meta, 512 KB chunks, 32 max chunks, compaction at 20 match). |
| CLD-021 | DIFFERS | **Chunked upload delta cap mismatch:** Same root cause as `INV-9` — `and:cloud/FirebaseProgress.kt:262` uses `CHUNK_SIZE` (512 KB) instead of `ios:Cloud/FirebaseProgress.swift:7` `maxDeltaBytes` (768 KB). |
| TMR-7 | DIFFERS | **Background sync flush lacks OS background-task lease:** `ios:Cloud/CloudAccount.swift:346` requests a UIKit background task (`QiraatFirebaseFlush`) until flush completes; `and:cloud/LiveSync.kt:106-126` & `and:MainActivity.kt:118` launch a `NonCancellable` coroutine on `ON_PAUSE` without WorkManager or an OS background lease, risking aborted uploads if the process is suspended. |
| CLD-029 | DIFFERS | **`flushPendingSync` background execution:** Same as `TMR-7` (`ios:Cloud/CloudAccount.swift:346` vs `and:cloud/LiveSync.kt:106-126` & `and:MainActivity.kt:118`). |
| UNDO-2 | DIFFERS | **No Undo toast after updates/reviews in Memorization dashboard:** `ios:Memorization/MemorizationView.swift:80-81` & `ios:Memorization/UndoToast.swift` show the Undo toast on both Reader and Memorization screens; `and:memorization/MemorizationParityUi.kt:86-106` shows only a milestone `AlertDialog` with no Undo toast (Undo toast exists on Reader only at `and:reader/ReaderScreen.kt:421`). |
| MEM-026 | DIFFERS | **Memorization toast with Undo missing on dashboard:** Same as `UNDO-2` — `and:reader/AyahSheet.kt:351-385` implements the 8 s / 60 s Undo toast only for Reader edits, not for `MemorizationParityUi.kt:86-106`. |

### Tier 2 — Missing User-Authored Data, Broken Navigation Flows & Account UX (21 rows)

| ID | Class | Impact & Evidence |
|---|---|---|
| QRT-019 | MISSING | **No Qiraat favourite toggle:** Searched `and:reader/QiraatUi.kt`, `and:reader/ReaderViewModel.kt`, `and:core/`. No `qiraat-favorite-toggle` button or storage. |
| QRT-020 | MISSING | **No Qiraat personal note editor:** Searched `and:reader/QiraatUi.kt`, `and:reader/ReaderViewModel.kt`, `and:core/`. No `qiraat-note-edit` / `-note-text` / `-note-save` UI or store. |
| QRT-043 | MISSING | **No `QiraatNotesStore` SQLite DB:** Searched `and:core/`, `and:reader/`. No SQLite store for Qiraat notes/favourites. |
| APP-016 | DIFFERS | **No `UserStores` container or `qiraatNotes` store:** `ios:UserStores.swift:7-16` bundles mutshabehat, reading, tracker, and `qiraatNotes`; `and:reader/ReaderViewModel.kt:122-175` holds stores directly with no `QiraatNotesStore`. |
| MEM-020 | DIFFERS | **Memorization goals are read-only:** `ios:Memorization/GoalsSection.swift` supports creating and deleting all 5 goal types; `and:memorization/MemorizationStore.kt:76` & `and:memorization/MemorizationProgressUi.kt:140-210` only render goals synced/restored from iOS and provide no create/delete controls. |
| RDR-105 | DIFFERS | **Footer Qiraat `"البحث في القراءات"` opens wrong screen:** `ios:Reader/ReaderView.swift:149-155` & `ios:Qiraat/QiraatHub.swift:41-50` route `"البحث في القراءات"` to `QiraatSearchView` and hide `"أصول القراءات"` when `hidesUsul` is true; `and:reader/ReaderScreen.kt:390` wires `onOpenSearch` to `tab = AppTab.SEARCH` (**Quran ayah search**, not Qiraat search) and `and:reader/ReaderBottomBar.kt:460-480` never hides `"أصول القراءات"`. |
| QRT-002 | DIFFERS | **Qiraat hub menu routing & `hidesUsul` gating:** Same as `RDR-105` — `and:reader/ReaderBottomBar.kt:420-505` always shows `"أصول القراءات"` even when `hidesUsul == true`, adds an extra `"تفضيلات القراءات"` row, and `and:reader/ReaderScreen.kt:390` misroutes Qiraat search to `AppTab.SEARCH`. |
| RDR-058 | DIFFERS | **Khatma celebration `"عرض الإحصائيات"` opens Settings instead of Statistics:** `ios:Reader/ReaderView.swift:321-325` opens `ReadingStatisticsView`; `and:reader/ReaderScreen.kt:644-647` sets `tab = AppTab.SETTINGS` instead of `AppTab.READING_STATS`. |
| RDG-007 | DIFFERS | **Khatma completion omits `completed_khatmas` counter & misroutes celebration button:** `ios:Reading/QuranReadingDatabase+Khatma.swift:304-309` increments `reading_metadata.completed_khatmas`; `and:reading/QuranReadingDatabase.kt:340-365` & `and:reading/ReadingTracker.kt:215-224` never update `reading_metadata.completed_khatmas`, and celebration button navigates to Settings (`and:reader/ReaderScreen.kt:646`). |
| RDR-040 | DIFFERS | **Footer Bookmarks button opens plain Index tab:** `ios:Reader/ReaderBottomBar.swift:129` & `ios:Reader/ReaderView.swift:142,294-299` open `BookmarksView` (filter, search, swipe-delete); `and:reader/ReaderBottomBar.kt:191-198` & `and:reader/ReaderScreen.kt:446,610-635` open `IndexDialog(initialTab = 2)` which lacks filter, search, and swipe-delete. |
| RDR-056 | DIFFERS | **Bookmarks sheet reachable only from Settings:** `and:reading/ReadingUi.kt:130-285` (`BookmarksScreen`) has filter, search, and swipe-delete, but is only opened from `and:settings/SettingsUi.kt:129`, not from the reader footer (`and:reader/ReaderScreen.kt:446`). |
| RDR-033 | DIFFERS | **Header memorization mark opens dashboard instead of `PageSheet`:** `ios:Reader/ReaderTopBar.swift:338` opens `PageSheet` for that page; `and:reader/ReaderHeader.kt:184` & `and:reader/ReaderScreen.kt:215` switch to the full `AppTab.MEMORIZATION` dashboard. |
| MEM-017 | DIFFERS | **`PageUpdateSheet` omits summary bar & isn't opened from header:** `ios:Memorization/PageSheet.swift:55-68` displays `MemorizationMixBar` + `"N من M آيات متقنة"` and opens from the reader header; `and:reader/AyahSheet.kt:269-317` omits the mix bar and count summary and is only reachable from `AyahSheet`. |
| RDG-021 | DIFFERS | **Bookmark search fails on Arabic-Indic digits:** `ios:Reading/QuranReadingDatabase+Bookmarks.swift` normalizes Arabic-Indic digits and writes `bookmark:ayah`/`bookmark:page` tombstones; `and:reading/QuranReadingDatabase.kt:668-677` calls `q.toIntOrNull()` directly (misses queries like `"٢٥٥"`). |
| APP-005 | DIFFERS | **First-login account setup screen does not gate the reader:** `ios:MutshabehatApp.swift:38-41` shows `CloudAccountView(isSetup: true)` before the reader while `account.preparing`; `and:MainActivity.kt:78-115` & `and:reader/ReaderScreen.kt` enter the reader immediately (`preparing` only renders a card inside `and:cloud/CloudAccountScreen.kt:498-553`). |
| CLD-014 | DIFFERS | **Setup `"متابعة"` step only inside Account screen:** Same as `APP-005` (`ios:Cloud/CloudAccountView.swift:231-235` vs `and:cloud/CloudAccountScreen.kt:498-553`). |
| CLD-005 | DIFFERS | **No UI button for Firebase email verification:** `ios:Cloud/CloudAccountView.swift:214-230` renders `"إرسال رسالة تأكيد البريد"`; `and:cloud/CloudAccount.kt:123-127` implements `sendFirebaseVerification()` but `and:cloud/CloudAccountScreen.kt` never exposes a button for it. |
| CLD-007 | DIFFERS | **Firebase auth errors collapsed to one message:** `ios:Cloud/CloudAccount.swift:188-206` maps 8 Firebase errors (`weakPassword`, `emailExists`, `rateLimited`, `userDisabled`, etc.) to distinct Arabic messages; `and:cloud/FirebaseEmailAuth.kt:54-60` maps every 400/401 response to `InvalidCredentials` (`"البريد الإلكتروني أو كلمة المرور غير صحيحة."`). |
| CLD-009 | DIFFERS | **Duplicate sign-in button in Firebase mode:** `ios:Cloud/CloudAccountView.swift:113-135` hides Google sign-in when `usesFirebase == true`; `and:cloud/CloudAccountScreen.kt:276-292` always shows a second button (`"تسجيل الدخول بالبريد الإلكتروني"`) calling `AuthMode.GOOGLE`, which in Firebase mode hits `and:cloud/CloudAccount.kt:134` and opens the exact same email/password dialog as the primary button. |
| CLD-012 | DIFFERS | **Account sign-in form UX & language:** `ios:Cloud/CloudAccountView.swift:47-265` embeds a bilingual email/password form directly in the screen; `and:cloud/CloudAccountScreen.kt:172-368` shows an Arabic-only landing screen launching a modal `ComponentDialog` (`and:cloud/NativeSignIn.kt:212-392`). |
| APP-004 | DIFFERS | **No retry button on Mushaf load failure:** `ios:MutshabehatApp.swift:45-53` shows `"تعذّر فتح بيانات المصحف"` with an `"إعادة المحاولة"` retry button; `and:reader/ReaderScreen.kt:67-70` displays raw `state.message` text with no retry button. |

### Tier 3 — Missing or Degraded Core Features (Reader, Search, Qiraat, Mutoon, Mutshabehat) (59 rows)

| ID | Class | Impact & Evidence |
|---|---|---|
| RDR-006 | DIFFERS | **No true two-page spread or 80 pt rails:** `ios:Reader/ReaderView.swift:86-118` renders `[right+1, right]` facing pages with 80 pt rails; `and:core/Navigation.kt:12-20` defines `Spread.isSpread(>=1024)` but `and:reader/ReaderScreen.kt:244-253` still renders only one `MushafPageView` per pager slot and has no rails. |
| RDR-007 | MISSING | **No tablet landscape learning layout / Qiraat side bar:** Searched `and:reader/ReaderScreen.kt`, `and:reader/QiraatUi.kt`, `and:settings/SettingsUi.kt`. |
| RDR-036 | MISSING | **No vertical header for tablet left rail:** Searched `and:reader/ReaderHeader.kt`, `and:reader/ReaderScreen.kt`. |
| RDR-045 | MISSING | **No tablet landscape action rail:** Searched `and:reader/ReaderScreen.kt`, `and:reader/ReaderBottomBar.kt`. |
| RDR-091 | MISSING | **No `landscape-view-picker` setting:** Searched `and:settings/SettingsLayout.kt`, `and:settings/SettingsUi.kt`. |
| RDR-003 | MISSING | **No page-curl transition:** Searched `and:reader/ReaderScreen.kt`, `and:reader/PageTurn.kt`, `and:reader/MushafPageCanvas.kt` (dropped per owner decision; slide only). |
| RDR-005 | MISSING | **No spread-always-curls rule:** Searched `and:reader/ReaderScreen.kt`, `and:reader/PageTurn.kt`. |
| RDR-090 | MISSING | **No `page-turn-picker` setting:** Searched `and:settings/SettingsLayout.kt`, `and:settings/SettingsUi.kt`. |
| RDR-016 | DIFFERS | **No page-bookmark ribbon or ayah bookmark drawn on page:** `ios:Reader/MushafPageView.swift:525-563` draws a crimson ribbon on the page and ayah bookmark indicator; `and:reader/MushafPageCanvas.kt:54-60` only exposes `isPageBookmarked`/`bookmarkedAyahs` to TalkBack and draws neither on the canvas (uses a header star icon at `and:reader/ReaderHeader.kt:207-218` instead). |
| RDR-017 | DIFFERS | **Memorization marker highlights whole ayah instead of ayah-end marker:** `ios:Reader/MushafPageView.swift:260-263` draws only under `charType == .end`; `and:reader/MushafPageCanvas.kt:405-414` draws a translucent filled rectangle behind every word of the ayah. |
| RDR-019 | MISSING | **No linked-words highlighting (`WordContextIndex`):** Searched `and:reader/MushafPageCanvas.kt`, `and:reader/ReaderViewModel.kt`, `and:core/`. Only the single tapped word or search hits are added to `highlightedWordIDs`. |
| CORE-010 | MISSING | **No `WordContextIndex` class:** Searched `and:core/`, `and:reader/`. |
| RDR-014 | MISSING | **No spine shading or page drop shadow:** Searched `and:reader/MushafPageCanvas.kt` (iOS draws eased spine gradient, crease hairline, rim, and layer shadow in `ios:Reader/MushafPageView.swift:99-102,567-607`). |
| RDR-072 | MISSING | **No fallback bookmark-only confirmation dialog when memorization store absent:** Searched `and:reader/ReaderScreen.kt`, `and:reader/AyahSheet.kt` (`memorizationStore` is non-null `lateinit` on `ReaderViewModel.kt:155`). |
| RDR-104 | MISSING | **No Qiraat first-use hint overlay:** Searched `and:reader/ReaderScreen.kt`, `and:reader/QiraatUi.kt`. |
| QRT-006 | MISSING | **No 8 s auto-dismissing first-use hint (`qiraat-first-use-hint`):** Searched `and:reader/ReaderScreen.kt`, `and:reader/QiraatUi.kt`. |
| RDR-061 | DIFFERS | **Quran search is not live from 2 chars:** `ios:Reader/AyahSearchView.swift:237-246` auto-searches once `query.count >= 2`; `and:reader/Phase3Ui.kt:62-95` runs search only on explicit submit / button tap. |
| RDR-062 | MISSING | **No variant filter pills over Quran search results:** Searched `and:reader/Phase3Ui.kt`, `and:search/QuranSearch.kt` (`ios:Reader/AyahSearchView.swift:157-171,301-336`). |
| RDR-065 | MISSING | **No English UI for Quran search:** Searched `and:reader/Phase3Ui.kt` (all search strings hardcoded Arabic, unlike `ios:Reader/AyahSearchView.swift:18-53`). |
| TMR-13 | MISSING | **No 250 ms `SearchDebounce`:** Searched `and:search/`, `and:reader/Phase3Ui.kt`, `and:reader/QiraatUi.kt`, `and:ui/` (`ios:Shared/SearchDebounce.swift:4-28`). |
| DSN-020 | MISSING | **No `SearchDebounce` / `ChangeGate` / `KeyedCache` utilities:** Searched `and:ui/`, `and:search/`, `and:reader/`. |
| QRT-003 | MISSING | **No 3-column `QiraatFilterGrid`:** Searched `and:reader/QiraatUi.kt`, `and:reader/ReaderScreen.kt` (Android uses `QiraatPickerDialog` radio list instead of `ios:Qiraat/QiraatFilterGrid.swift`). |
| RDR-034 | DIFFERS | **Header Qiraat chip opens radio dialog instead of filter grid:** `ios:Reader/ReaderView.swift:260-267` opens 3-column `QiraatFilterGrid`; `and:reader/ReaderHeader.kt:190-196` & `and:reader/ReaderScreen.kt:590` open `QiraatPickerDialog`. |
| QRT-005 | DIFFERS | **Reader picker is non-searchable and single-select only:** `ios:Qiraat/QiraatReaderPicker.swift` is a searchable sheet supporting `.multiple(max: 2)`; `and:reader/QiraatUi.kt:1409-1444` is a non-searchable single-select `AlertDialog`. |
| QRT-032 | DIFFERS | **Qiraat search lacks scope picker & tashkeel toggle:** `ios:Qiraat/QiraatSearchView.swift:26-181` provides 3 scopes (`قارئ/راوٍ`, `كلمة`, `باب`) + `"تجاهل التشكيل"` toggle; `and:reader/QiraatUi.kt:1642-1661` exposes only a plain word field calling `searchIndex?.word(query)`. |
| QRT-033 | DIFFERS | **Usul index is not searchable & truncates at 200 places:** `ios:Qiraat/UsulIndexView.swift:71-91` has `.searchable` category filtering and shows all places; `and:reader/QiraatUi.kt:1619-1641` has no search field and slices places with `.take(200)`. |
| QRT-030 | DIFFERS | **Legend dialog has no tabs and no Usul categories:** `ios:Qiraat/QiraatLegendSheet.swift:105-707` has 3 tabs (`marks`/`readers`/`usul`); `and:reader/QiraatUi.kt:1514-1553` is a flat single-scroll `AlertDialog` with marks and readers only. |
| QRT-017 | DIFFERS | **References row omits empty state, mismatch warning, and Shamela link:** `ios:Qiraat/QiraatReferencesRow.swift:29-160` shows `"المصادر: لم يُوثَّق بعد"`, consistency mismatch warning (`qiraat-reference-mismatch`), and `"افتح في الشاملة"` link; `and:reader/QiraatUi.kt:939-1040` returns early when empty and omits both mismatch warning and external link. |
| QRT-014 | DIFFERS | **Ruling card omits collapsible notes, dabt symbols, and neighbour word lookup:** `ios:Qiraat/RulingCard.swift:43,109-122,155-248` collapses notes >3 lines (`qiraat-notes-toggle`), looks up adjacent words via `wordText`, and renders `qiraat-dabt-tashil`/`sakt` icons; `and:reader/QiraatUi.kt:590-740` prints notes inline without toggle, has no dabt symbols, and passes no neighbour words. |
| QRT-013 | DIFFERS | **Variant card lacks `showSubcategory` gating and dabt symbols:** `ios:Qiraat/VariantCard.swift:22,61-65` gates classification on `showSubcategory` and renders `QiraatDabtSymbol` beside performance notes; `and:reader/QiraatUi.kt:420-580` has neither. |
| QRT-016 | DIFFERS | **No cross-word neighbour lookup for ruling reading forms:** `ios:Qiraat/RulingCard.swift:109-122` uses `MushafLibrary.wordText(surah:ayah:token:near:)`; `and:reader/QiraatUi.kt:610-670` passes `null` / omits neighbour words. |
| APP-013 | DIFFERS | **Smaller page cache (10 vs 12) and missing `wordText` lookup:** `ios:MushafLibrary.swift:194,216-225` caches 12 pages and provides `wordText(surah:ayah:token:near:)`; `and:reader/ReaderViewModel.kt:114-116` caches 10 pages and lacks `wordText`. |
| RDR-085 | MISSING | **No `qiraat-show-subcategory-toggle` setting:** Searched `and:settings/SettingsLayout.kt`, `and:settings/SettingsUi.kt`, `and:core/QiraatStore.kt`. |
| RDR-087 | MISSING | **No `qiraat-data-unavailable` message in Settings:** Searched `and:settings/SettingsLayout.kt`, `and:settings/SettingsUi.kt`. |
| QRT-021 | MISSING | **No `"report error"` ShareLink on word card:** Searched `and:reader/QiraatUi.kt` (`qiraat-report-error`). |
| QRT-022 | MISSING | **No Qiraat live sync status line on word card:** Searched `and:reader/QiraatUi.kt` (`qiraat-sync-status`). |
| QRT-040 | MISSING | **No live Qiraat page sync (ETag/backoff/8 MB cap):** Searched `and:core/QiraatStore.kt`, `and:reader/MushafPageCanvas.kt`, `and:reader/ReaderViewModel.kt` (Android is bundled-assets only). |
| QRT-041 | MISSING | **No Qiraat public API vs DEBUG review route selector:** Searched `and:core/`, `and:reader/`, `and:cloud/`. |
| QRT-042 | MISSING | **No 604-page background bulk Qiraat sync:** Searched `and:core/`, `and:reader/`. |
| QRT-044 | MISSING | **No `.qiraatdata` archive export/install:** Searched `and:core/QiraatStore.kt`, `and:reader/ReaderViewModel.kt`. |
| RDR-106 | MISSING | **No live page refresh / backoff polling / `.qiraatPageDidChange` observers:** Searched `and:reader/MushafPageCanvas.kt`, `and:reader/ReaderViewModel.kt`. |
| APP-009 | DIFFERS | **Qiraat data loaded from bundle only:** `ios:MushafLibrary.swift:145-148` selects imported > live overlay > bundle; `and:reader/ReaderViewModel.kt:223` loads bundled APK assets only. |
| APP-011 | DIFFERS | **Mutoon loaded from bundle only:** `ios:MushafLibrary.swift:40-53` selects live > imported > bundle; `and:reader/ReaderViewModel.kt:252-263` loads bundled APK assets only. |
| APP-014 | MISSING | **No Qiraat archive adopt/reload notification:** Searched `and:reader/ReaderViewModel.kt`, `and:core/QiraatStore.kt`. |
| CORE-008 | DIFFERS | **Qiraat core lacks `ResolvedPageIndex` and live/archive store overlay:** `and:core/QiraatStore.kt`, `QiraatModels.kt`, `QiraatMarks.kt`, `QiraatIndexes.kt`, `QiraatPresentation.kt` cover offline bundled models/marks/search/compare/summary/tint/references, but omit `ResolvedPageIndex` and live/imported overlay. |
| CORE-011 | DIFFERS | **Matn library has no live/imported overlay:** `and:core/MatnLibrary.kt:1-280` loads bundled `works`/`sharh`/`symbols` only (no `MatnOverlay`). |
| DSN-021 | MISSING | **No `AppEndpoints` web content client:** Searched `and:core/`, `and:cloud/`, `and:reader/`. |
| DSN-022 | MISSING | **No `PublicLiveSyncSession` cookie-less content session:** Searched `and:core/`, `and:cloud/`. |
| QRT-051 | DIFFERS | **Mutoon lacks chapters list and caps flat list at 500 verses:** `ios:Qiraat/MutoonView.swift:191-283` navigates Book -> Chapters -> Chapter verses; `and:reader/QiraatUi.kt:1704-1755` flattens one book into a single list truncated at `.take(500)`. |
| QRT-053 | MISSING | **No red symbols toggle or inline symbol key in Mutoon:** Searched `and:reader/QiraatUi.kt`, `and:core/MatnLibrary.kt` (`mutoon-symbols-toggle`, `mutoon-symbols-key`). |
| QRT-054 | DIFFERS | **No inline red symbol highlights or tappable symbol card:** `ios:Qiraat/MutoonView.swift:335-341` highlights symbols in red inside verse lines and opens a symbol card on tap; `and:reader/QiraatUi.kt:1765-1785` renders plain verse lines and lists symbol annotations as plain text inside `MatnVerseSheet`. |
| QRT-055 | DIFFERS | **Mutoon search filters single book without debounce:** `ios:Qiraat/MutoonView.swift:99-123` searches across all 3 books with 250 ms debounce; `and:reader/QiraatUi.kt:1710-1735` searches only the selected book inline without debounce. |
| QRT-056 | MISSING | **No Mutoon pull-to-refresh or 10 s live sync:** Searched `and:reader/QiraatUi.kt`, `and:core/MatnLibrary.kt`. |
| MUT-011 | DIFFERS | **Mutshabehat editor randomizes default color & lacks visual ColorPicker:** `ios:Mutshabehat/MutshabehatGroupEditorView.swift:12,107-115` defaults to `#55b94f` and offers native `ColorPicker`; `and:mutshabehat/MutshabehatEditorUi.kt:100,190-240` defaults to `suggestedColors.random().first` and uses a raw Hex text field. |
| MUT-008 | DIFFERS | **No card long-press context menu or copy-automated-to-personal:** `ios:Mutshabehat/MutshabehatMagazine.swift` has a long-press menu (`"عرض كامل التفاصيل"`, favourite, edit, copy automated); `and:mutshabehat/MutshabehatLibraryUi.kt:265-350` has tap-to-detail, star button, and edit button, but no context menu or automated copy. |
| MUT-017 | DIFFERS | **Group detail covers Personal groups only (no Automated detail):** `and:mutshabehat/MutshabehatLibraryUi.kt:380-490` implements personal group detail, omitting automated group detail because `MUT-002` is absent. |
| MUT-018 | DIFFERS | **Arabic diff lacks TalkBack part-kind descriptions:** `and:mutshabehat/MutshabehatComponents.kt:128-186` draws colors and non-colour underlines (`SOLID`/`DASHED`/`DOTTED`), but does not attach TalkBack labels describing part types (`shared`/`diff`/`addition`/`unique`) as `ios:Mutshabehat/ArabicDiffView.swift` does. |
| MUT-020 | MISSING | **No Mutshabehat DB import/export/merge:** Searched `and:mutshabehat/MutshabehatStore.kt`, `and:settings/SettingsUi.kt`. |
| MUT-022 | MISSING | **No Mutshabehat live reload notification:** Searched `and:mutshabehat/MutshabehatStore.kt`, `and:mutshabehat/MutshabehatLibraryUi.kt`. |

### Tier 4 — Localization, UX, Visual, Gesture, Sync Polling & Storage Key Differences (29 rows)

| ID | Class | Impact & Evidence |
|---|---|---|
| DSN-011 | DIFFERS | **Default language hardcoded to Arabic:** `ios:Shared/AppLanguage.swift:12-26` picks Arabic only when device preferred language starts with `ar`, else English; `and:settings/SettingsModels.kt:13,86` & `and:reader/ReaderViewModel.kt:100` always default to `AppLanguage.ARABIC`. |
| DSN-004 | DIFFERS | **Partial English localization across app:** `ios:Design/AppLocalized.swift` localizes all screens; Android (`and:settings/SettingsLayout.kt:4`, `and:reader/AyahSheet.kt:38`, `and:ui/Accessibility.kt`) localizes Settings, AyahSheet, NativeSignIn, and TalkBack, leaving Search, Mutshabehat, Memorization, Khatma Stats, CloudAccountScreen, and visible Reader Header hardcoded Arabic. |
| RDR-092 | DIFFERS | **Language switch does not flip layout direction or most screens:** `ios:Shared/AppLanguage.swift:39-41` switches `layoutDirection` and UI strings; `and:settings/SettingsSubScreens.kt:165-210` persists `app:language:v1`, but `and:reader/ReaderScreen.kt` stays RTL and non-Settings screens stay Arabic. |
| RDR-030 | DIFFERS | **Reader header visible text stays Arabic & adds bookmark star:** `ios:Reader/ReaderTopBar.swift:170-241` localizes juz/hizb text and has no bookmark star; `and:reader/ReaderHeader.kt:207-230` hardcodes `"الجزء ..."` / `"الحزب ..."` in English mode and adds a bookmark star icon. |
| RDR-041 | DIFFERS | **Footer Qiraat menu opens on click, not touch-down slide-up:** `ios:Reader/ReaderBottomBar.swift:144-179` opens on touch-down with slide-up hover lens and lift-to-choose; `and:reader/ReaderBottomBar.kt:199-215` uses standard click toggle. |
| DSN-014 | MISSING | **No `FooterMenuTouch` / `FooterTouchTracker` press-and-slide menu gesture:** Searched `and:reader/ReaderBottomBar.kt`, `and:ui/BarPopover.kt`. |
| RDR-037 | DIFFERS | **Footer surface is opaque Compose capsule, not Liquid Glass / blur:** `ios:Reader/ReaderBottomBar.swift:72-122` uses system Liquid Glass `UITabBar`; `and:reader/ReaderBottomBar.kt:120-260` uses a Compose floating `Surface`. |
| DSN-001 | DIFFERS | **No blur/glass `AdaptiveSurface` or Reduce Transparency fallback:** `ios:Design/AdaptiveSurface.swift` adapts between Liquid Glass/material and opaque fill; `and:ui/QiraatSheet.kt`, `and:ui/BarPopover.kt`, `and:ui/QiraatTheme.kt` always draw solid Material 3 surfaces. |
| DSN-015 | DIFFERS | **No `ChromeContrast` Reduce Transparency / Increase Contrast helper:** `ios:Shared/ChromeContrast.swift` checks Reduce Transparency & Increase Contrast; searched `and:ui/`, `and:reader/ReaderHeader.kt` — no equivalent accessibility contrast check. |
| RDR-044 | DIFFERS | **Footer lacks font-scale cap and large content viewer:** `ios:Reader/ReaderBottomBar.swift:107` caps at `xxxLarge` with large content viewer; `and:reader/ReaderBottomBar.kt` has 10 s auto-hide (`and:reader/ReaderScreen.kt:140-149`) but no `fontScale` cap or large-content-viewer equivalent. |
| DSN-010 | DIFFERS | **No shared `ScaledFont` cap helper outside ReaderHeader:** `ios:Design/ScaledFont.swift` caps Dynamic Type consistently; Android caps `fontScale` in `and:reader/ReaderHeaderLayout.kt` only. |
| DSN-009 | DIFFERS | **Reduce Motion honoured in page turn & popover only, not globally:** `ios:Design/Motion.swift:12-16` (`withMotion`) suppresses movement animations app-wide; Android `and:reader/PageTurn.kt:12-18` checks `ANIMATOR_DURATION_SCALE` in `ReaderScreen.kt:181,369`, while other animations (e.g. `and:cloud/CloudAccountScreen.kt:100-109`, `and:reader/ReaderScreen.kt:430`) do not check it. |
| DSN-017 | DIFFERS | **No shared `Haptics` helper or milestone haptic:** `ios:Shared/Haptics.swift` & `ios:Memorization/UndoToast.swift:117` fire success haptic on milestones; Android has haptics on word peek (`and:reader/MushafPageCanvas.kt:650-670`) and surah swipe (`and:reading/KhatmaStatsUi.kt:1530`), but none on milestones. |
| MEM-025 | DIFFERS | **Milestones shown in AlertDialog without haptic:** `ios:Memorization/UndoToast.swift:49-54,117` shows milestones inline in the toast with success haptic; `and:memorization/MemorizationParityUi.kt:98-106` shows a modal `AlertDialog` with no haptic (reader toast at `and:reader/AyahSheet.kt:381` also has no haptic). |
| INV-7 | DIFFERS | **Surah swipe-row lacks UIKit scroll-velocity guard:** `ios:Reading/ReadingStatisticsCards.swift` `HorizontalPanGesture` checks `!hasMovingScrollView` and `abs(vx) > 1.5 * abs(vy)` (threshold 75 pt, clamp ±130); `and:reading/KhatmaStatsUi.kt:1519-1560` keeps 75 dp / ±130 dp via Compose `detectHorizontalDragGestures` with no explicit velocity-ratio/deceleration guard. |
| RDG-009 | DIFFERS | **Swipe-gesture scroll isolation:** Same as `INV-7` (`and:reading/KhatmaStatsUi.kt:1519-1560`). |
| RDR-020 | DIFFERS | **Android adds a 6th theme (`SEPIA`):** `ios:Shared/MushafAppearance.swift:9-13` defines 5 themes; `and:settings/SettingsModels.kt:26-67` defines 6 (adds `SEPIA`). |
| DSN-012 | DIFFERS | **Theme enum includes Android-only `SEPIA`:** Same as `RDR-020` (`and:settings/SettingsModels.kt:47-53`, `and:settings/SettingsLayout.kt:106-113`). |
| TMR-5 | DIFFERS | **Neon live poll interval is 30 s instead of 5 s:** `ios:Cloud/CloudAccount.swift:79-86` polls Neon every 5 s and Firebase with 30/60/120 s backoff; `and:cloud/LiveSync.kt:23,186` matches Firebase 30/60/120 s (`and:cloud/SyncEngine.kt:49-53`) but polls Neon every `INTERVAL_MS = 30_000L` (30 s, unused `CloudAccount.LIVE_SYNC_INTERVAL_MS = 5_000L`) plus a 2 s local file-stat check. |
| CLD-031 | DIFFERS | **Live polling loop Neon cadence:** Same as `TMR-5` (`and:cloud/LiveSync.kt:23,186-212`). |
| TMR-8 | DIFFERS | **Memorization toast timer only exists on Reader:** `and:reader/AyahSheet.kt:355-359` implements 8 s / 60 s accessibility auto-dismiss on the Reader, but `and:memorization/MemorizationParityUi.kt` has no toast at all. |
| RDG-005 | DIFFERS | **Keep-screen-awake preference key differs:** `ios:Reader/ReaderView.swift:65` uses `"mushaf:keepScreenAwake"`; `and:settings/SettingsModels.kt:77,93-95` uses `"reader:keep-screen-awake"` (behaviour and default `true` match via `and:ScreenAwake.kt:1-25`). |
| RDG-018 | DIFFERS | **Chart preference keys differ:** `ios:Reading/DailyReadingProgressChartCard.swift` uses `"reading.chart.metric"` & `"reading.chart.range"`; `and:reading/KhatmaStatsUi.kt:1057-1059` uses SharedPreferences `"reading_chart"` with keys `"metric"` & `"range"`. |
| RDG-024 | DIFFERS | **Callback hook instead of `ReadingSyncing` protocol:** `ios:Reading/ReadingTracker.swift:8-17` injects `ReadingSyncing`; `and:reading/ReadingTracker.kt:45-60` uses an `onDataChanged: ((Boolean) -> Unit)?` lambda wired directly to `LiveSync`. |
| MEM-033 | DIFFERS | **Memorization navigation routes Backup to Settings tab (+ extra Juz route):** `ios:Memorization/MemorizationView.swift:5-12,129-133` pushes `BackupSettingsView` inside the memorization stack; `and:memorization/MemorizationParityUi.kt:27-35` & `and:reader/ReaderScreen.kt:523-525` exit to `AppTab.SETTINGS` for Backup (and add an Android-only `Juz` route). |
| APP-012 | DIFFERS | **Eager parallel load & backup service created even when signed in:** `ios:MushafLibrary.swift:99-109` lazily instantiates stores and skips `backupController` when signed in; `and:reader/ReaderViewModel.kt:212-275` eagerly loads `quranIndex`/`readingTracker`/`memorizationStore` in parallel and instantiates `BackupService` regardless of sign-in state. |
| RDR-024 | DIFFERS | **Scene-phase lifecycle omits Qiraat bulk sync and iCloud:** `ios:Reader/ReaderView.swift:215-228` triggers backup, Qiraat bulk sync, awake, dwell flush, cloud loop, and iCloud auto-sync; `and:MainActivity.kt:80-130` & `and:reader/ReaderScreen.kt:118-131` handle awake, dwell flush/resume, and `LiveSync` (no Qiraat bulk sync or iCloud). |
| BAK-026 | DIFFERS | **No cross-module DB update notification bus for Mutshabehat/Qiraat/Mutoon:** `ios` posts `NotificationCenter` updates for all stores; Android uses Compose state + `LiveSync.syncRevision` (`and:cloud/LiveSync.kt:29-34`) for Reading/Memorization only. |
| CORE-005 | DIFFERS | **Pre-converted `.ttf` assets instead of `.woff2`:** `ios:MushafCore` loads `.woff2` via CoreText; `and:core/QcfFontStore.kt:13-105` loads pre-converted `fonts/pN.ttf` with identical LRU 12, neighbour prewarm, and space-token handling. |

### Tier 5 — DEBUG-Only Developer Tools & Test Launch Hooks (41 rows)

| ID | Class | Impact & Evidence |
|---|---|---|
| REV-001 | MISSING | Searched `and:settings/SettingsUi.kt`, `and:reader/`; no DEBUG Qiraat Review Editor entry (`open-review-editor`). |
| REV-002 | MISSING | Searched `and:`; no Review Editor stub server mode. |
| REV-003 | MISSING | Searched `and:`; no `api/mushaf-1441/qiraat-review` client. |
| REV-004 | MISSING | Searched `and:`; no Review Editor home screen. |
| REV-005 | MISSING | Searched `and:`; no Review Editor page jump. |
| REV-006 | MISSING | Searched `and:`; no Review Editor surah list. |
| REV-007 | MISSING | Searched `and:`; no Review Editor close/unsaved guard. |
| REV-008 | MISSING | Searched `and:`; no Review Editor page screen. |
| REV-009 | MISSING | Searched `and:`; no Review Editor page actions. |
| REV-010 | MISSING | Searched `and:`; no Review Editor tablet side panel. |
| REV-011 | MISSING | Searched `and:`; no Review Editor canvas tinting. |
| REV-012 | MISSING | Searched `and:`; no Review Editor 3-step word sheet. |
| REV-013 | MISSING | Searched `and:`; no Review Editor save/approve/discard guard. |
| REV-014 | MISSING | Searched `and:`; no Review Editor faces swipe/copy/undo step. |
| REV-015 | MISSING | Searched `and:`; no Review Editor edit step. |
| REV-016 | MISSING | Searched `and:`; no Review Editor hamzah/imalah face builders. |
| REV-017 | MISSING | Searched `and:`; no Review Editor nquran/Shamil reference step. |
| REV-018 | MISSING | Searched `and:`; no Review Editor same-word occurrence view. |
| REV-019 | MISSING | Searched `and:`; no Review Editor apply-to-all workflow. |
| REV-020 | MISSING | Searched `and:`; no Review Editor suggestions. |
| REV-021 | MISSING | Searched `and:`; no Review Editor history & txid undo. |
| REV-022 | MISSING | Searched `and:`; no Review Editor stats bar & save status. |
| REV-023 | MISSING | Searched `and:`; no bundled `ReviewReference` provider. |
| REV-024 | MISSING | Searched `and:`; no Review Editor narrator chips. |
| REV-025 | MISSING | Searched `and:`; no ReviewStore optimistic save queue. |
| REV-026 | MISSING | Searched `and:`; no Review Editor controls/accessibility labels. |
| REV-027 | MISSING | Searched `and:`; no Review Editor bulk results / category search. |
| QRT-024 | MISSING | Searched `and:reader/QiraatUi.kt`; no DEBUG card review section (`qiraat-card-review`). |
| QRT-045 | MISSING | Searched `and:reader/`, `and:core/`; no DEBUG `ReviewHost`. |
| CORE-015 | MISSING | Searched `and:core/`; no Review Editor data layer. |
| RDR-097 | MISSING | Searched `and:settings/SettingsUi.kt`, `SettingsLayout.kt`; no DEBUG Developer section. |
| RDR-098 | MISSING | Searched `and:settings/SettingsUi.kt`, `SettingsSubScreens.kt`; no DEBUG DB export/import for `.qiraatdata` or `mutshabehat.sqlite`. |
| MUT-002 | MISSING | Searched `and:mutshabehat/MutshabehatLibraryUi.kt`; no DEBUG Personal/Automated tab switcher (table exists in `MutshabehatStore.kt:56` only). |
| MUT-021 | MISSING | Searched `and:mutshabehat/MutshabehatLibraryUi.kt`, `MutshabehatStore.kt`; no DEBUG automated JSON importer. |
| BAK-025 | MISSING | Searched `and:mutshabehat/`, `and:settings/`; no DEBUG direct web groups import (`api/groups/export`). |
| APP-006 | MISSING | Searched `and:MainActivity.kt`, `and:reader/PageTurn.kt`; no `QIRAAT_UI_TEST_NO_ANIMATIONS` launch hook. |
| RDG-025 | MISSING | Searched `and:reading/QuranReadingDatabase.kt`, `and:MainActivity.kt`; no `-reading-fresh` temp DB launch arg. |
| RDG-026 | MISSING | Searched `and:MainActivity.kt`, `and:reading/KhatmaStatsUi.kt`; no `-open-add-session` launch arg. |
| MEM-036 | MISSING | Searched `and:MainActivity.kt`, `and:memorization/MemorizationStore.kt`; no `-memorization-seed` launch arg. |
| CLD-033 | MISSING | Searched `and:cloud/CloudAccount.kt`, `and:MainActivity.kt`; no `QIRAAT_TEST_ISOLATION=1` guard. |
| DSN-018 | MISSING | Searched `and:MainActivity.kt`, `and:reader/ReaderScreen.kt`; no DEBUG `LaunchHooks` arguments. |

---

## 3. Remaining Rows: `PRESENT`, `PLATFORM`, and `UNSURE` (228 rows)

| ID | Class | Evidence |
|---|---|---|
| APP-001 | PRESENT | `and:MainActivity.kt:39-145` |
| APP-003 | PRESENT | `and:reader/ReaderScreen.kt:63-66` |
| APP-007 | PRESENT | `and:reader/ReaderViewModel.kt:212-222`, `and:core/MushafDatabase.kt:22-61` |
| APP-008 | PRESENT | `and:core/QcfFontStore.kt:18-59,108-120`, `and:reader/ReaderViewModel.kt:113` |
| APP-010 | PRESENT | `and:reader/ReaderViewModel.kt:252-270`, `and:core/MatnLibrary.kt:80-160` |
| APP-017 | PLATFORM | iOS-only `ICloudDatabaseSyncService.shared` wiring (`ios:UserStores.swift:21`); no iCloud Drive on Android |
| INT-001 | PLATFORM | iOS-only App Intents `AppEntity` (`SurahEntity`); no iOS Shortcuts framework on Android |
| INT-002 | PLATFORM | iOS-only `EntityStringQuery` (`SurahEntityQuery`) for Siri/Shortcuts |
| INT-003 | PLATFORM | iOS-only `SurahCatalog.all` helper for App Intents |
| INT-004 | PLATFORM | iOS-only `ContinueReadingIntent` for Siri/Shortcuts |
| INT-005 | PLATFORM | iOS-only `OpenMushafPageIntent` for Siri/Shortcuts |
| INT-006 | PLATFORM | iOS-only `OpenSurahIntent` for Siri/Shortcuts |
| INT-007 | PLATFORM | iOS-only `AppShortcutsProvider` (`QiraatShortcuts`) for Siri/Spotlight/Shortcuts |
| INT-008 | PLATFORM | iOS-only `AppIntentRouter` pending-page handoff |
| RDR-001 | PRESENT | `and:reader/MushafPageCanvas.kt:33-530`, `and:core/PageLayout.kt:1-260`, `and:core/QcfFontStore.kt:73-105` |
| RDR-002 | PRESENT | `and:reader/ReaderScreen.kt:190-270` (RTL `HorizontalPager`, page 1 on right) |
| RDR-004 | PRESENT | `and:reader/PageTurn.kt:1-35`, `and:reader/ReaderScreen.kt:180-185` |
| RDR-008 | PRESENT | `and:reader/ReaderScreen.kt:297-319`, `and:reader/MushafPageCanvas.kt:610-650` |
| RDR-009 | PRESENT | `and:reader/ReaderScreen.kt:133-138`, `and:core/QcfFontStore.kt:56-59` |
| RDR-010 | PRESENT | `and:reader/ReaderScreen.kt:243-295` (Compose `BoxWithConstraints` pager layout update) |
| RDR-011 | PRESENT | `and:reader/ReaderScreen.kt:328-334`, `and:ui/Accessibility.kt:51-55` (TalkBack next/prev page custom actions) |
| RDR-012 | PRESENT | `and:reader/PageTurn.kt:12-30`, `and:reader/ReaderScreen.kt:181-185` |
| RDR-013 | PRESENT | `and:reader/MushafPageCanvas.kt:350-430`, `and:reader/ReaderHeader.kt:150-240` |
| RDR-015 | PRESENT | `and:reader/SurahBanner.kt:1-210`, `and:reader/MushafPageCanvas.kt:445-530`, `and:settings/SettingsSubScreens.kt:85-160` |
| RDR-018 | PRESENT | `and:reader/MushafPageCanvas.kt:416-423`, `and:ui/Accessibility.kt:80` |
| RDR-021 | PRESENT | `and:ScreenAwake.kt:1-25`, `and:MainActivity.kt:86-90`, `and:settings/SettingsModels.kt:93-95` |
| RDR-022 | PRESENT | `and:reader/ReaderScreen.kt:140-149`, `and:settings/SettingsModels.kt:97-99` |
| RDR-023 | PRESENT | `and:core/Navigation.kt:25-36`, `and:reader/ReaderViewModel.kt:230-235` |
| RDR-031 | PRESENT | `and:reader/ReaderHeader.kt:168-179`, `and:ui/Accessibility.kt:61-62` |
| RDR-032 | PRESENT | `and:reader/ReaderHeader.kt:198-206,280-335`, `and:reader/ReaderScreen.kt:216` |
| RDR-035 | PRESENT | `and:reader/ReaderHeaderLayout.kt:1-145`, `and:reader/ReaderHeader.kt:110-165` |
| RDR-038 | PRESENT | `and:reader/ReaderBottomBar.kt:175-182`, `and:reader/ReaderScreen.kt:444` |
| RDR-039 | PRESENT | `and:reader/ReaderBottomBar.kt:183-190`, `and:reader/ReaderScreen.kt:445` |
| RDR-042 | PRESENT | `and:reader/ReaderBottomBar.kt:216-226,515-560`, `and:reader/ReaderScreen.kt:400-404` |
| RDR-043 | PRESENT | `and:reader/ReaderBottomBar.kt:227-234`, `and:reader/ReaderScreen.kt:456` |
| RDR-046 | PRESENT | `and:reader/ReaderScreen.kt:313-319,355`, `and:reader/ReaderChromeTap.kt:1-40` |
| RDR-050 | PRESENT | `and:reader/ReaderBottomBar.kt:640-720` |
| RDR-051 | PRESENT | `and:reader/ReaderBottomBar.kt:730-810` |
| RDR-052 | PRESENT | `and:reader/ReaderBottomBar.kt:820-900` |
| RDR-053 | PRESENT | `and:reader/ReaderBottomBar.kt:940-990` |
| RDR-054 | PRESENT | `and:reader/ReaderBottomBar.kt:995-1065` (matches `ios:Reader/IndexSheet.swift:110-154`) |
| RDR-055 | PRESENT | `and:reader/ReaderBottomBar.kt:685-705,830-860` |
| RDR-057 | PRESENT | `and:reading/KhatmaStatsUi.kt:1-2476`, `and:reader/ReaderScreen.kt:537-549`, `and:settings/SettingsUi.kt:120-126` |
| RDR-060 | PRESENT | `and:reader/Phase3Ui.kt:49-120`, `and:search/QuranSearch.kt:1-180` |
| RDR-063 | PRESENT | `and:reader/Phase3Ui.kt:140-210`, `and:reader/ReaderScreen.kt:528-532` |
| RDR-064 | PRESENT | `and:reader/Phase3Ui.kt:215-360` |
| RDR-070 | PRESENT | `and:reader/PageGesture.kt:1-85`, `and:reader/MushafPageCanvas.kt:620-660`, `and:reader/AyahSheet.kt:121-190` |
| RDR-071 | PRESENT | `and:reader/AyahActions.kt:10-18`, `and:reader/ReaderScreen.kt:584-588`, `and:reader/AyahSheet.kt:209-265` |
| RDR-073 | PRESENT | `and:reader/MushafPageCanvas.kt:740-820`, `and:ui/Accessibility.kt:64-66`, `and:reader/ReaderScreen.kt:343-346` |
| RDR-074 | PRESENT | `and:reader/AyahSheet.kt:351-385`, `and:reader/ReaderScreen.kt:421` |
| RDR-080 | PRESENT | `and:settings/SettingsLayout.kt:8,40`, `and:settings/SettingsUi.kt:110-118`, `and:cloud/CloudAccountSettingsItem.kt:61-276` |
| RDR-081 | PRESENT | `and:settings/SettingsLayout.kt:9-12,41-49`, `and:settings/SettingsUi.kt:120-160` |
| RDR-082 | PRESENT | `and:settings/SettingsLayout.kt:13,53`, `and:settings/SettingsUi.kt:165-175` |
| RDR-083 | PRESENT | `and:settings/SettingsLayout.kt:14,54`, `and:settings/SettingsUi.kt:176-184` |
| RDR-084 | PRESENT | `and:settings/SettingsLayout.kt:15,55`, `and:settings/SettingsUi.kt:185-195` |
| RDR-086 | PRESENT | `and:settings/SettingsLayout.kt:16,56`, `and:settings/SettingsSubScreens.kt:215-290` |
| RDR-088 | PLATFORM | iOS-only DEBUG iCloud Drive sync settings (`ios:Reader/ReaderSettingsView.swift:138-156`) |
| RDR-089 | PRESENT | `and:settings/SettingsLayout.kt:17-19,60-62`, `and:settings/SettingsUi.kt:200-225`, `and:settings/SettingsSubScreens.kt:1-214` |
| RDR-093 | PRESENT | `and:settings/SettingsSubScreens.kt:85-160`, `and:reader/SurahBanner.kt:1-70` |
| RDR-094 | PRESENT | `and:settings/SettingsLayout.kt:20-21,64-66`, `and:settings/SettingsUi.kt:230-255` |
| RDR-095 | PRESENT | `and:settings/SettingsLayout.kt:22-24,68-70,86-95,121-130`, `and:settings/SettingsSubScreens.kt:295-345` |
| RDR-096 | PRESENT | `and:settings/SettingsLayout.kt:25,71,94`, `and:settings/SettingsUi.kt:265-275` |
| RDR-100 | PRESENT | `and:reader/MushafPageCanvas.kt:340-415`, `and:core/QiraatMarks.kt:1-210` |
| RDR-101 | PRESENT | `and:reader/MushafPageCanvas.kt:610-630`, `and:reader/ReaderScreen.kt:297-306`, `and:reader/QiraatUi.kt:100-350` |
| RDR-102 | PRESENT | `and:reader/PageGesture.kt:40-85`, `and:reader/MushafPageCanvas.kt:640-690`, `and:reader/ReaderScreen.kt:307-309,655-677` |
| RDR-103 | PRESENT | `and:reader/QiraatWordNavigation.kt:1-140`, `and:reader/QiraatUi.kt:120-210` |
| RDR-107 | PRESENT | `and:reader/MushafPageCanvas.kt:710-895`, `and:ui/Accessibility.kt:34-110` |
| RDR-108 | PRESENT | `and:reader/ReaderBottomBar.kt:515-560`, `and:reader/ReaderScreen.kt:400-404,509-527` |
| QRT-001 | PRESENT | `and:reader/ReaderBottomBar.kt:430-445`, `and:settings/SettingsUi.kt:165-175`, `and:reader/ReaderViewModel.kt:320-335` |
| QRT-004 | PRESENT | `and:core/QiraatModels.kt:40-90`, `and:core/QiraatPresentation.kt:1-60` |
| QRT-007 | PRESENT | `and:ui/Tokens.kt:17-25`, `and:reader/QiraatUi.kt:40-95` |
| QRT-010 | PRESENT | `and:reader/QiraatUi.kt:100-220`, `and:ui/QiraatSheet.kt:22-77` |
| QRT-011 | PRESENT | `and:reader/QiraatUi.kt:135-145`, `and:reader/SwipeGesture.kt:18-41`, `and:reader/PageGesture.kt:1-35` |
| QRT-012 | PRESENT | `and:reader/QiraatUi.kt:220-310` |
| QRT-015 | PRESENT | `and:reader/QiraatUi.kt:450-510,750-840`, `and:core/QiraatPresentation.kt:60-140` |
| QRT-018 | PRESENT | `and:reader/QiraatUi.kt:1050-1240` |
| QRT-023 | PRESENT | `and:reader/QiraatUi.kt:200-215` |
| QRT-031 | PRESENT | `and:reader/QiraatUi.kt:1250-1360`, `and:reader/ReaderScreen.kt:594-609` |
| QRT-050 | PRESENT | `and:reader/QiraatUi.kt:1680-1725`, `and:core/MatnLibrary.kt:1-160` |
| QRT-052 | PRESENT | `and:reader/QiraatUi.kt:1756-1795`, `and:reader/SwipeGesture.kt:18-41` |
| QRT-057 | PRESENT | `and:reader/QiraatUi.kt:1680-1710` |
| MUT-001 | PRESENT | `and:reader/ReaderScreen.kt:510-514`, `and:mutshabehat/MutshabehatLibraryUi.kt:40-120` |
| MUT-003 | PRESENT | `and:mutshabehat/MutshabehatLibraryUi.kt:120-165` |
| MUT-004 | PRESENT | `and:mutshabehat/MutshabehatLibraryUi.kt:170-210` |
| MUT-005 | PRESENT | `and:mutshabehat/MutshabehatLibraryUi.kt:160-175` |
| MUT-006 | PRESENT | `and:mutshabehat/MutshabehatComponents.kt:93-124`, `and:mutshabehat/MutshabehatLibraryUi.kt:215-225` |
| MUT-007 | PRESENT | `and:mutshabehat/MutshabehatLibraryUi.kt:230-370` |
| MUT-009 | PRESENT | `and:mutshabehat/MutshabehatLibraryUi.kt:95-110` |
| MUT-010 | PRESENT | `and:mutshabehat/MutshabehatLibraryUi.kt:85-94` |
| MUT-012 | PRESENT | `and:mutshabehat/MutshabehatEditorUi.kt:260-480`, `and:mutshabehat/MutshabehatEditorTools.kt:1-180` |
| MUT-013 | PRESENT | `and:mutshabehat/MutshabehatEditorUi.kt:245-260`, `and:mutshabehat/MutshabehatEditorTools.kt:185-350` |
| MUT-014 | PRESENT | `and:mutshabehat/MutshabehatEditorUi.kt:165-185,410-440` |
| MUT-015 | PRESENT | `and:mutshabehat/MutshabehatEditorUi.kt:500-530` |
| MUT-016 | PRESENT | `and:mutshabehat/MutshabehatEditorUi.kt:120-160` |
| INV-1 | PRESENT | `and:cloud/SnapshotIO.kt:182-221` (UPDATE-then-INSERT; no `INSERT OR REPLACE` on `khatmas` or `memorization_batches`) |
| INV-2 | PRESENT | `and:cloud/SnapshotIO.kt:228-236` (per-table `SELECT COUNT(*)` assertion before `setTransactionSuccessful`) |
| INV-3 | PRESENT | `and:cloud/SnapshotIO.kt:157-160,244-250` (`beginTransaction()` + `writable.asReversed()` child-first delete) |
| INV-4 | PRESENT | `and:cloud/SnapshotIO.kt:18-40,95,183,253`, `and:cloud/ProgressDelta.kt:110-122` |
| INV-5 | PRESENT | `and:cloud/ProgressDelta.kt:119,367-393`, `and:cloud/SnapshotIO.kt:189-191,201-208` |
| INV-6 | PRESENT | `and:cloud/SnapshotIO.kt:42,96,200,229,247,258`, `and:cloud/ProgressDelta.kt:124,224,270` |
| INV-10 | PRESENT | `and:cloud/CloudProgress.kt:11-18` (excludes `bookmarks` and `reading_metadata`) |
| INV-11 | UNSURE | UNSURE: in progress (`apps/android/.../backup`) |
| TMR-1 | PRESENT | `and:reading/ReadingTracker.kt:105-130` (1.0 s tick) |
| TMR-2 | PRESENT | `and:reading/ReadingTracker.kt:110-140` (30 s full completion) |
| TMR-3 | PRESENT | `and:cloud/LiveSync.kt:89-96`, `and:reading/ReadingTracker.kt:210-240` (1.5 s / 10 s coalesced) |
| TMR-4 | PRESENT | `and:cloud/LiveSync.kt:98-104,198` (1.5 s memorization debounce) |
| TMR-6 | PRESENT | `and:cloud/LiveSync.kt:128-143`, `and:reading/KhatmaStatsUi.kt:160`, `and:memorization/MemorizationParityUi.kt:61` |
| TMR-9 | PLATFORM | iOS-only `ICloudDatabaseSyncService` 3 s debounced push to iCloud Drive |
| TMR-10 | UNSURE | UNSURE: in progress (`apps/android/.../backup`) |
| TMR-11 | UNSURE | UNSURE: in progress (`apps/android/.../backup`) |
| TMR-12 | UNSURE | UNSURE: in progress (`apps/android/.../backup`) |
| TMR-14 | PRESENT | `and:reading/ReadingTracker.kt:150-185` (cap 300 s, ignore <1 s) |
| TMR-15 | PRESENT | `and:ui/Tokens.kt:26`, `and:ui/BarPopover.kt:17`, `and:ui/QiraatSheet.kt:31` (220 ms) |
| UNDO-1 | PRESENT | `and:memorization/MemorizationStore.kt:130-190`, `and:memorization/MemorizationDatabase.kt:280-360`, `and:memorization/MemorizationUi.kt:90-210` |
| UNDO-3 | PRESENT | `and:reading/KhatmaStatsUi.kt:2050-2210` |
| UNDO-4 | UNSURE | UNSURE: in progress (`apps/android/.../backup`) |
| UNDO-5 | UNSURE | UNSURE: in progress (`apps/android/.../backup`) |
| RDG-001 | PRESENT | `and:reading/QuranReadingDatabase.kt:45-185` |
| RDG-003 | PRESENT | `and:reading/ReadingTracker.kt:95-210` |
| RDG-004 | PRESENT | `and:reading/ReadingTracker.kt:140-195`, `and:MainActivity.kt:112-122` |
| RDG-006 | PRESENT | `and:reading/ReadingTracker.kt:50-95`, `and:reading/QuranReadingDatabase.kt:210-360` |
| RDG-008 | PRESENT | `and:reading/KhatmaStatsUi.kt:1490-1580`, `and:reading/ReadingTracker.kt:245-295`, `and:reading/QuranReadingDatabase.kt:420-465` |
| RDG-010 | PRESENT | `and:reading/QuranReadingDatabase.kt:148-158,430-465`, `and:cloud/SnapshotIO.kt:54-90` |
| RDG-011 | PRESENT | `and:reading/ReadingTracker.kt:305-345`, `and:reading/ReadingUi.kt:540-780` |
| RDG-012 | PRESENT | `and:reading/ReadingTracker.kt:347-385`, `and:reading/ReadingUi.kt:540-780` |
| RDG-013 | PRESENT | `and:reading/ReadingUi.kt:580-780` |
| RDG-014 | PRESENT | `and:reading/KhatmaStatsUi.kt:1900-2476` |
| RDG-015 | PRESENT | `and:reading/QuranReadingDatabase.kt:540-630`, `and:reading/ReadingTracker.kt:195-210` |
| RDG-016 | PRESENT | `and:reading/KhatmaStatsUi.kt:620-760` |
| RDG-017 | PRESENT | `and:reading/KhatmaStatsUi.kt:1260-1410` |
| RDG-019 | PRESENT | `and:reading/KhatmaStatsUi.kt:340-440`, `and:core/Navigation.kt:25-36` |
| RDG-020 | PRESENT | `and:reading/KhatmaStatsUi.kt:445-615` |
| RDG-022 | PRESENT | `and:reader/ReaderScreen.kt:216,537-549`, `and:settings/SettingsUi.kt:120-126` |
| MEM-003 | PRESENT | `and:memorization/MemorizationModels.kt:10-70` |
| MEM-004 | PRESENT | `and:memorization/MemorizationParityUi.kt:43-239` |
| MEM-005 | PRESENT | `and:memorization/MemorizationSheetsUi.kt:27-205` |
| MEM-006 | PRESENT | `and:memorization/MemorizationPlanner.kt:1-140` |
| MEM-008 | PRESENT | `and:memorization/MemorizationPolicy.kt:1-40`, `and:memorization/MemorizationSheetsUi.kt:194,232-241` |
| MEM-009 | PRESENT | `and:memorization/MemorizationDatabase.kt:200-275`, `and:memorization/MemorizationStore.kt:90-128` |
| MEM-010 | PRESENT | `and:memorization/MemorizationStore.kt:130-190`, `and:memorization/MemorizationUi.kt:90-210`, `and:reader/AyahSheet.kt:375-379` |
| MEM-011 | PRESENT | `and:memorization/MemorizationPolicy.kt:45-120`, `and:memorization/MemorizationSheetsUi.kt:280-325` |
| MEM-012 | PRESENT | `and:memorization/MemorizationStatistics.kt:20-90` |
| MEM-013 | PRESENT | `and:memorization/MemorizationScreensUi.kt:241-322` |
| MEM-014 | PRESENT | `and:memorization/MemorizationScreensUi.kt:49-97` |
| MEM-015 | PRESENT | `and:memorization/MemorizationScreensUi.kt:100-170` |
| MEM-016 | PRESENT | `and:memorization/MemorizationScreensUi.kt:173-216` |
| MEM-018 | PRESENT | `and:reader/AyahSheet.kt:121-190` |
| MEM-019 | PRESENT | `and:memorization/MemorizationScreensUi.kt:241-322` |
| MEM-021 | PRESENT | `and:memorization/MemorizationProgressUi.kt:30-135`, `and:memorization/MemorizationAnalytics.kt:1-150` |
| MEM-022 | PRESENT | `and:memorization/MemorizationAnalytics.kt:155-220`, `and:memorization/MemorizationProgressUi.kt:55-80` |
| MEM-023 | PRESENT | `and:memorization/MemorizationPlanner.kt:145-230`, `and:memorization/MemorizationParityUi.kt:206-212`, `and:memorization/MemorizationProgressUi.kt:215-270` |
| MEM-024 | PRESENT | `and:memorization/MemorizationUi.kt:90-212` |
| MEM-027 | PRESENT | `and:memorization/MemorizationStore.kt:60-68`, `and:settings/SettingsUi.kt:230-242`, `and:reader/ReaderHeader.kt:180-189` |
| MEM-028 | PRESENT | `and:memorization/MemorizationStore.kt:69-75`, `and:settings/SettingsUi.kt:243-255`, `and:reader/MushafPageCanvas.kt:405-414` |
| MEM-029 | PRESENT | `and:memorization/MemorizationParityUi.kt:158-188` |
| MEM-030 | UNSURE | UNSURE: in progress (memorization JSON export/import & history import) |
| MEM-031 | UNSURE | UNSURE: in progress (`replaceAll` unreadable-row guard on memorization import) |
| MEM-032 | PRESENT | `and:memorization/MemorizationTheme.kt:1-120` |
| MEM-034 | PRESENT | `and:reader/ReaderBottomBar.kt:530-540`, `and:reader/ReaderScreen.kt:402,515-527` |
| MEM-035 | PRESENT | `and:reader/ReaderViewModel.kt:245-250`, `and:cloud/LiveSync.kt:98-104,128-143`, `and:memorization/MemorizationParityUi.kt:60-62` |
| CLD-001 | PRESENT | `and:cloud/CloudAccount.kt:32-42`, `apps/android/app/build.gradle.kts` |
| CLD-002 | PRESENT | `and:cloud/FirebaseEmailAuth.kt:13-18`, `and:cloud/CloudAccount.kt:238-249`, `and:cloud/NativeSignIn.kt:212-385` |
| CLD-003 | PRESENT | `and:cloud/FirebaseEmailAuth.kt:13-18`, `and:cloud/CloudAccount.kt:238-249`, `and:cloud/NativeSignIn.kt:212-385` |
| CLD-004 | PRESENT | `and:cloud/SyncEngine.kt:173,491-538` (`refreshMutex`) |
| CLD-006 | PRESENT | `and:cloud/FirebaseEmailAuth.kt:33-36`, `and:cloud/CloudAccount.kt:117-121`, `and:cloud/NativeSignIn.kt:238-261,324-335` |
| CLD-008 | PRESENT | `and:cloud/CloudAuthClient.kt:74-212`, `and:cloud/CloudAccount.kt:250-270`, `and:cloud/NativeSignIn.kt:111-183` |
| CLD-010 | PRESENT | `and:cloud/CloudAccount.kt:364-378,382` |
| CLD-011 | PRESENT | `and:cloud/CloudCredentials.kt:15-61` (Android KeyStore AES-256-GCM in `noBackupFilesDir`, Android equivalent of iOS Keychain) |
| CLD-017 | PRESENT | `and:cloud/CloudAccountScreen.kt:473-494,604-615,656-667`, `and:cloud/CloudAccountSettingsItem.kt:202-212` |
| CLD-018 | PRESENT | `and:cloud/FirebaseProgress.kt:98-109`, `and:cloud/SyncEngine.kt:71-75,113-129` |
| CLD-019 | PRESENT | `and:cloud/ProgressDelta.kt:282-622`, `and:cloud/SyncEngine.kt:283-308` |
| CLD-020 | PRESENT | `and:cloud/ProgressDelta.kt:196-280` |
| CLD-022 | PRESENT | `and:cloud/FirebaseProgress.kt:229-245`, `and:cloud/SyncEngine.kt:46,274-276,299-301` |
| CLD-023 | PRESENT | `and:cloud/ProgressDelta.kt:61-107` (`QZD1`, 32 MB cap) |
| CLD-024 | PRESENT | `and:cloud/ProgressDelta.kt:136-195` |
| CLD-025 | PRESENT | `and:cloud/SnapshotIO.kt:92-271`, `and:cloud/CloudProgress.kt:29-33` |
| CLD-026 | PRESENT | `and:cloud/SyncEngine.kt:136-147` |
| CLD-027 | PRESENT | `and:cloud/CloudAccountScreen.kt:723-769` |
| CLD-028 | PRESENT | `and:cloud/LiveSync.kt:89-105,145-160` |
| CLD-030 | PRESENT | `and:cloud/LiveSync.kt:128-143`, `and:reading/KhatmaStatsUi.kt:160`, `and:memorization/MemorizationParityUi.kt:61` |
| CLD-032 | PRESENT | `and:cloud/LiveSync.kt:89-96`, `and:reading/ReadingTracker.kt:210-240`, `and:reader/ReaderViewModel.kt:240-244` |
| CLD-034 | PRESENT | `and:cloud/CloudAccount.kt:64`, `and:cloud/CloudCredentials.kt:16` (`noBackupFilesDir`), `apps/android/app/src/main/AndroidManifest.xml` (`android:allowBackup="false"`) |
| BAK-001 | UNSURE | UNSURE: in progress (`apps/android/.../backup`) |
| BAK-002 | UNSURE | UNSURE: in progress (`apps/android/.../backup`) |
| BAK-003 | UNSURE | UNSURE: in progress (`apps/android/.../backup`) |
| BAK-004 | UNSURE | UNSURE: in progress (`apps/android/.../backup`) |
| BAK-005 | UNSURE | UNSURE: in progress (`apps/android/.../backup`) |
| BAK-006 | UNSURE | UNSURE: in progress (`apps/android/.../backup`) |
| BAK-007 | UNSURE | UNSURE: in progress (`apps/android/.../backup`) |
| BAK-008 | UNSURE | UNSURE: in progress (`apps/android/.../backup`) |
| BAK-009 | UNSURE | UNSURE: in progress (`apps/android/.../backup`) |
| BAK-010 | UNSURE | UNSURE: in progress (`apps/android/.../backup`) |
| BAK-011 | UNSURE | UNSURE: in progress (`apps/android/.../backup`) |
| BAK-012 | UNSURE | UNSURE: in progress (`apps/android/.../backup`) |
| BAK-013 | UNSURE | UNSURE: in progress (`apps/android/.../backup`) |
| BAK-014 | UNSURE | UNSURE: in progress (`apps/android/.../backup`) |
| BAK-015 | UNSURE | UNSURE: in progress (`apps/android/.../backup`) |
| BAK-016 | UNSURE | UNSURE: in progress (`apps/android/.../backup`) |
| BAK-017 | UNSURE | UNSURE: in progress (`apps/android/.../backup`) |
| BAK-018 | UNSURE | UNSURE: in progress (`apps/android/.../backup`) |
| BAK-019 | UNSURE | UNSURE: in progress (`apps/android/.../backup`) |
| BAK-020 | PLATFORM | iOS-only iCloud Drive folder sync (`Mushaf_Qiraat`); Android has no iCloud Drive |
| BAK-021 | PLATFORM | iOS-only `.icloud` placeholder download (`startDownloadingUbiquitousItem`) |
| BAK-022 | PLATFORM | iOS-only security-scoped URL lease (`start/stopAccessingSecurityScopedResource`) |
| BAK-023 | PLATFORM | iOS-only DEBUG iCloud sync settings section |
| BAK-024 | PLATFORM | iOS-only DEBUG 3 s debounced push to iCloud Drive |
| BAK-027 | PLATFORM | iOS-only Release gating of `ICloudDatabaseSyncService` |
| DSN-002 | PRESENT | `and:memorization/MemorizationParityUi.kt` (`MemoCard`), `and:reading/KhatmaStatsUi.kt`, `and:ui/QiraatTheme.kt` |
| DSN-003 | PRESENT | `and:ui/Tokens.kt:8-27`, `and:ui/QiraatTheme.kt:1-90` |
| DSN-005 | PRESENT | `and:reading/ReadingModels.kt:120-165` (`ArabicDigits`) |
| DSN-006 | PRESENT | `and:mutshabehat/MutshabehatComponents.kt:68-70`, `and:reader/QiraatUi.kt:40-65`, `and:ui/Tokens.kt` |
| DSN-007 | PRESENT | `and:ui/Accessibility.kt:21-28`, `and:memorization/MemorizationScreensUi.kt:325-333`, `and:reader/ReaderBottomBar.kt:750-775` |
| DSN-008 | PRESENT | `and:ui/Accessibility.kt:21-28`, `and:ui/Tokens.kt:27` (`minTouchTarget`, 48 dp) |
| DSN-013 | PRESENT | `and:ui/BarPopover.kt:13-35`, `and:reader/ReaderBottomBar.kt:420-560` |
| DSN-016 | PRESENT | `FlowRow` across `and:reader/QiraatUi.kt`, `and:reading/KhatmaStatsUi.kt`, `and:mutshabehat/MutshabehatEditorUi.kt` |
| DSN-019 | UNSURE | UNSURE: in progress (`ManifestNameGuard` for backup restore) |
| DSN-023 | PLATFORM | iOS-only App Store `PrivacyInfo.xcprivacy` manifest (Android uses `AndroidManifest.xml` + Play Data Safety) |
| DSN-024 | PRESENT | `and:settings/SettingsModels.kt:75-100`, `and:ScreenAwake.kt:1-25` |
| CORE-001 | PRESENT | `and:core/MushafDatabase.kt:18-52` (`schema_version == 2` check) |
| CORE-002 | PRESENT | `and:core/Models.kt:1-140` |
| CORE-003 | PRESENT | `and:core/Navigation.kt:1-40` |
| CORE-004 | PRESENT | `and:core/PageLayout.kt:1-260` |
| CORE-006 | PRESENT | `and:search/QuranSearch.kt:1-210` |
| CORE-007 | PRESENT | `and:search/QuranSearchEngine.kt:1-260`, `and:search/AdvancedQuranQueryParser.kt:1-240`, `and:search/AdvancedQuranMorphology.kt:1-300` |
| CORE-009 | PRESENT | `and:core/QiraatIndexes.kt:15-90` (`UsulIndex`) |
| CORE-013 | UNSURE | UNSURE: in progress (`apps/android/.../backup`) |
| CORE-014 | PRESENT | `and:memorization/MemorizationModels.kt`, `MemorizationPolicy.kt`, `MemorizationPlanner.kt`, `MemorizationStatistics.kt`, `MemorizationAnalytics.kt`, `MemorizationJson.kt` |
| CORE-016 | PLATFORM | SwiftPM package rule (`MushafCore` has no `UIKit` import); Android is a single `:app` module |
