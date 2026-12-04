# Parity capture list

Capture every row in both `light` and `dark` at the default font size. Use the same page, account, and seeded data on both platforms. The Android paths below were checked against `ReaderScreen.kt`, `ReaderBottomBar.kt`, `SettingsUi.kt`, `Phase3Ui.kt`, `QiraatUi.kt`, `ReadingUi.kt`, `KhatmaStatsUi.kt`, `MemorizationUi.kt`, `BackupUi.kt`, and `CloudAccountScreen.kt`.

For iOS DEBUG launch hooks, pass the listed values after `--` to `capture_parity_ios.sh`. Launch arguments set the starting state only; perform the remaining taps before capture. If a state is unavailable on one platform, capture the nearest parent screen and mark its checklist rows `DIFF` with that absence in the note.

| Screen name | Android: manual route | iOS: launch arguments and manual route | Inventory IDs covered |
|---|---|---|---|
| `reader-page` | Launch; use the horizontal pager to page 2; tap the page until the footer is hidden. | `-- -page 2`; hide chrome if shown. | RDR-001..020, RDR-023, RDR-100, DSN-003, DSN-005, DSN-012, DSN-015 |
| `reader-chrome` | On page 2, tap the page to show the six-slot footer; keep the header visible. | `-- -page 2 -show-chrome`. | RDR-030..044, RDR-046, DSN-001, DSN-007..010, DSN-014 |
| `reader-tablet-spread` | On an Android tablet/emulator in landscape, open the reader and page forward once. | On an iPad simulator, `-- -page 2 -show-chrome`; rotate landscape and select Reading layout. | RDR-005..007, RDR-014, RDR-036, RDR-045, RDR-091 |
| `qiraat-footer-menu` | Reader footer > **القراءات**; leave the floating menu open. | `-- -page 2 -show-chrome`; press the Qiraat footer slot and keep its popover open. | RDR-041, RDR-105, QRT-001..005, DSN-013..014 |
| `more-footer-menu` | Reader footer > **المزيد**; leave the menu showing Mutshabehat, Memorization, and Mutoon. | `-- -page 2 -show-chrome`; press **المزيد**. | RDR-042, RDR-108, DSN-013..014 |
| `index-surahs` | Reader footer > **الفهرس**; select **السور** and leave the default filter selected. | `-- -page 300 -show-chrome`; tap **الفهرس** > **السور**. | RDR-031, RDR-038, RDR-050..052, RDR-055 |
| `index-juz` | Reader footer > **الفهرس** > **الأجزاء**. | `-- -page 300 -show-chrome`; tap **الفهرس** > **الأجزاء**. | RDR-050, RDR-053, RDR-055 |
| `index-bookmarks` | Reader footer > **الفواصل** (or **الفهرس** > bookmarks tab). | `-- -page 2 -show-chrome -open-bookmarks`. | RDR-016, RDR-040, RDR-050, RDR-054, RDR-056, RDG-021 |
| `search-guide` | Reader footer > **بحث**; do not enter a query, leaving **دليل البحث المتقدم** visible. | `-- -page 2 -show-chrome`; tap **بحث** and leave the guide visible. | RDR-039, RDR-060..061, RDR-064..065, DSN-020, CORE-006..007 |
| `search-results` | In Search, enter `الحمد`, submit, and leave the results list visible. | Open Search, enter `الحمد`, submit, and leave results visible. | RDR-018, RDR-060..063, CORE-006..007 |
| `ayah-actions` | Reader: long-press an ayah for 450 ms. Source inspection found no Android AyahSheet route: the long-press handler opens a Qiraat word sheet only when the word is marked. Capture that result and mark the missing action surface DIFF. | `-- -page 2 -show-chrome -memorization-seed demo`; long-press an ayah and leave AyahSheet open. | RDR-070..074, MEM-017..019, MEM-026 |
| `qiraat-filter` | Reader header filter chip, or Qiraat menu > reader/filter; leave the picker open. | `-- -page 2 -show-chrome`; tap the header filter chip. | RDR-034, RDR-083, QRT-003..005 |
| `qiraat-word-card` | On a page with marks, long-press a marked word; leave its word sheet open. | `-- -page 2 -show-chrome -qiraat-references-fixture -qiraat-notes-fresh`; tap a marked word. | RDR-101, RDR-103..104, QRT-006, QRT-010..017, QRT-019..023 |
| `qiraat-word-compare` | From a marked-word sheet, tap the compare action; leave the two-column dialog open. | From the word card, tap Compare. | QRT-005, QRT-018 |
| `qiraat-word-peek` | Press and hold a marked word, then slide to another marked word. `MushafPageCanvas` has no slide-peek path and `ReaderScreen` never assigns its `peek` state; capture the unchanged reader/Qiraat sheet and mark DIFF. | `-- -page 2 -show-chrome`; perform the hold-and-slide gesture and leave the peek visible. | RDR-102, DSN-017 |
| `qiraat-legend` | Qiraat footer menu > **مفتاح العلامات**. | Qiraat footer menu > Legend. | RDR-105, QRT-030 |
| `qiraat-page-summary` | Qiraat footer menu > **خلافات الصفحة**. | Qiraat footer menu > Page summary. | RDR-105, QRT-031 |
| `qiraat-usul-index` | Qiraat footer menu > Usul; Qiraat Center opens on **الأصول**; expand one category. | Qiraat footer menu > Usul index; expand one category. | RDR-105, QRT-033, CORE-009 |
| `qiraat-search` | Open Qiraat Center, select **البحث**, and enter a word. | Qiraat footer menu > Qiraat search; enter the same word. | RDR-105, QRT-032, CORE-008 |
| `mutoon-library` | More menu > **المتون**; in Qiraat Center select **المتون**. | `-- -page 2 -show-chrome -mutoon-fixture`; More > Mutoon. | QRT-050..051, QRT-053, QRT-055..057 |
| `mutoon-verse` | In Mutoon, choose a work and tap a verse; leave the verse dialog open. | With `-mutoon-fixture`, choose a work/chapter and tap a verse. | QRT-052..054 |
| `reading-statistics` | Tap the header khatma ring, or Settings > **إحصائيات القراءة والختمة**. | `-- -page 2 -show-chrome -open-statistics -reading-fresh`. | RDR-032, RDR-057, RDG-015..020, RDG-022 |
| `reading-day-detail` | Reading Statistics > tap a day/history card. | With `-open-statistics -reading-fresh`, tap a day card. | RDG-014, RDG-017 |
| `reading-add-session` | Reading Statistics > add button; leave the manual-session dialog open. | `-- -open-statistics -open-add-session -reading-fresh`. | RDG-011..014, RDG-026 |
| `khatma-celebration` | Complete a seeded khatma and leave the celebration dialog open; there is no direct Android launch hook. | Launch with completed seeded reading data and leave the celebration sheet open. | RDR-058, RDG-007 |
| `memorization-dashboard` | More menu > **الحفظ**. | `-- -open-memorization -memorization-seed demo`. | RDR-108, MEM-004, MEM-012..016, MEM-020..023, MEM-029, MEM-033..036 |
| `memorization-update` | Memorization dashboard > **تحديث الحفظ**. | `-- -open-memorization -memorization-seed demo`; tap Update. | MEM-005..010 |
| `memorization-history` | Memorization dashboard > **السجل**. | `-- -open-memorization -memorization-seed demo`; tap History. | MEM-024 |
| `memorization-review` | Memorization dashboard > due/review entry, if present; otherwise capture the dashboard and record the missing route as DIFF. | `-- -open-memorization -memorization-seed demo`; open due review. | MEM-011, MEM-013, MEM-019 |
| `memorization-goals` | Memorization dashboard > goals entry, if present; otherwise capture the dashboard and record it as DIFF. | `-- -open-memorization -memorization-seed demo`; open Goals. | MEM-020..021, MEM-025 |
| `mutshabehat-library` | More menu > **المتشابهات**; leave the searchable group list visible. | `-- -open-mutshabehat`. | MUT-001..010, MUT-019, MUT-022 |
| `mutshabehat-detail` | Mutshabehat > tap a group card. | `-- -open-mutshabehat -open-mutshabehat-group`. | MUT-008, MUT-017..018 |
| `mutshabehat-editor` | Mutshabehat > **مجموعة جديدة** (or group > **تعديل**). | Open Mutshabehat > add group (or edit an existing group). | MUT-009, MUT-011..016 |
| `settings-main` | Reader footer > **الإعدادات**; capture the top, then scroll for all sections. | `-- -page 2 -show-chrome`; footer > Settings. | RDR-043, RDR-080..098, DSN-004, DSN-011, DSN-024 |
| `settings-appearance` | Settings > **المظهر ونمط الألوان**; leave the selection dialog open. | Settings > Theme. | RDR-020, RDR-089, DSN-003, DSN-012 |
| `settings-language` | Settings > **لغة التطبيق**; leave the Arabic/English dialog open. | Settings > Language. | RDR-089, RDR-092, DSN-004, DSN-011 |
| `settings-surah-banner` | No Android banner-picker row exists in `SettingsUi.kt`; capture the Preferences section and mark the missing route DIFF. | Settings > Surah banner; leave the preview picker open. | RDR-015, RDR-089, RDR-093 |
| `settings-qiraat` | Settings > scroll to **القراءات العشر**; open reader picker, then separately Usul categories. | Settings > Qiraat; capture picker and Usul categories separately with the same screen-name plus `-picker`/`-usul` suffixes. | RDR-082..087, QRT-001, QRT-003..005 |
| `settings-about` | Settings > scroll to **معلومات التطبيق**; Android currently shows the app identity and version only. | Settings > scroll to Privacy, Support, Acknowledgements, and version; open Acknowledgements for a second capture. | RDR-095..096 |
| `backup-settings` | Settings > scroll to Backup/data row and open it; Android shows local status and JSON import/export. | `-- -open-memorization -backup-folder temp`; Memorization > Backup. | BAK-001..019, MEM-030..031 |
| `backup-restore-preview` | Backup settings > import; choose a known fixture and stop at the merge/replace choice or preview. | With `-backup-folder temp`, Backup > Restore and choose the matching fixture. | BAK-014..018, MEM-030..031 |
| `cloud-account-sign-in` | Settings > cloud account banner or **حساب المزامنة السحابية**; leave the sign-in form visible. | Settings > Account and Sync > cloud account; use a signed-out simulator. | RDR-080, CLD-002..009, CLD-012..014 |
| `cloud-account-signed-in` | On a test account, Settings > cloud account; leave sync-now and sign-out controls visible. | Open the same test account screen. | CLD-015..017, CLD-027, CLD-030..032 |

## Gesture captures

Still screenshots do not prove interaction parity. For each applicable screen above, record the result in `PARITY_CHECKLIST.md` after manually checking: page swipe direction; page tap; 450 ms ayah long-press; marked-word hold-and-slide; footer press-and-slide; 25 pt word-card drag; 30 pt RTL Mutoon verse drag; 75 pt swipe row clamped to 130 pt; pull-to-refresh; and TalkBack/VoiceOver actions. These checks cover Part 1 section H and RDR-002..012, RDR-044, RDR-046, RDR-070..073, QRT-011, QRT-052, QRT-056, RDG-008..009, and DSN-009, DSN-014, DSN-017.
