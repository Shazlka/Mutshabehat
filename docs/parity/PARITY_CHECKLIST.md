# iOS / Android parity checklist

SAME means identical layout, colours, text, spacing within 2 dp, and identical tap/swipe result.

| ID | Feature | iOS state | Android state | Status | Last verified | Evidence | Note |
|---|---|---|---|---|---|---|---|
| APP-001 | App entry, one window | launch |  | VERIFY |  |  |  |
| APP-002 | AccountReader: loads library, per cloud account, `.id(account.accountID)` | launch / account change |  | VERIFY |  |  |  |
| APP-003 | Loading state (ProgressView) | launch |  | VERIFY |  |  |  |
| APP-004 | Load-failure screen "تعذّر فتح بيانات المصحف" + retry "إعادة المحاولة" | library load fails |  | VERIFY |  |  |  |
| APP-005 | Account setup screen while `account.preparing` | first login |  | VERIFY |  |  |  |
| APP-006 | Disable animations for UI tests | launch |  | VERIFY |  |  |  |
| APP-007 | Mushaf database load (`mushaf.sqlite`, surahs, juz start pages, ayah counts, names) | launch |  | VERIFY |  |  |  |
| APP-008 | Register fonts (QCF V2 per page, KFGQPC HAFS) | launch |  | VERIFY |  |  |  |
| APP-009 | Qiraat data source selection (imported > live overlay > bundle) | launch |  | VERIFY |  |  |  |
| APP-010 | Optional bundle folders QiraatReferences / QiraatMutoon | launch |  | VERIFY |  |  |  |
| APP-011 | Mutoon source order (live > imported > bundle) | open Mutoon |  | VERIFY |  |  |  |
| APP-012 | Lazy stores: quranIndex, memorizationStore (MemorizationRuntime.makeStore), backupController (only when no account dir), readingTracker | first use |  | VERIFY |  |  |  |
| APP-013 | Page cache (12 pages), `wordText(surah:ayah:token:near:)`, `page(of:)`, `searchAyaat` | reading, search |  | VERIFY |  |  |  |
| APP-014 | Install/adopt Qiraat archive, posts `.qiraatDatabaseDidUpdate` | backup restore |  | VERIFY |  |  |  |
| APP-015 | Reading DB per account (`mushaf_reading.sqlite`), excluded from backup | cloud account |  | VERIFY |  |  |  |
| APP-016 | UserStores bundle (mutshabehat, reading, tracker, qiraatNotes closures); `.live` = shared instances | internal |  | VERIFY |  |  |  |
| APP-017 | `ReadingTracker.shared` wired to `ICloudDatabaseSyncService.shared` | internal |  | VERIFY |  |  |  |
| INT-001 | `SurahEntity` AppEntity (id, name, startPage) | Shortcuts parameter picker |  | VERIFY |  |  |  |
| INT-002 | `SurahEntityQuery` (EntityStringQuery): diacritic-insensitive, match by name or number | typing in Shortcuts |  | VERIFY |  |  |  |
| INT-003 | `SurahCatalog.all`: 114 surahs from MushafLibrary.load() | internal |  | VERIFY |  |  |  |
| INT-004 | `ContinueReadingIntent` "متابعة القراءة" (openAppWhenRun) | Siri / Shortcuts |  | VERIFY |  |  |  |
| INT-005 | `OpenMushafPageIntent` "فتح صفحة من المصحف", page 1...604 | Siri / Shortcuts |  | VERIFY |  |  |  |
| INT-006 | `OpenSurahIntent` "فتح سورة" | Siri / Shortcuts |  | VERIFY |  |  |  |
| INT-007 | `QiraatShortcuts: AppShortcutsProvider`: phrases "تابع القراءة في (.applicationName)", "افتح (.applicationName)", "افتح (.$surah) في (.applicationName)", "افتح صفحة في (.applicationName)"; icons book, text.book.closed, doc.text | Siri, Spotlight, Shortcuts app |  | VERIFY |  |  |  |
| INT-008 | Pending-page handoff: `pendingPage` consumed with `takePendingPage()`, reader jumps via `takeIntentJump` | app foreground after intent |  | VERIFY |  |  |  |
| RDR-001 | Mushaf page drawn by CoreText with QCF V2 per-page font, PageLayout positions words | reader |  | VERIFY |  |  |  |
| RDR-002 | Page 1 on the right; UIKit "before" is next page | swipe |  | VERIFY |  |  |  |
| RDR-003 | Page curl turn (UIPageViewController) | swipe |  | VERIFY |  |  |  |
| RDR-004 | Slide turn (scroll style) | settings, or Reduce Motion |  | VERIFY |  |  |  |
| RDR-005 | Spread always curls; single page with Reduce Motion slides | iPad landscape / accessibility |  | VERIFY |  |  |  |
| RDR-006 | Spread = [right+1, right] on iPad landscape; rails 80 pt; side bar min(400, width/3) | iPad rotate |  | VERIFY |  |  |  |
| RDR-007 | Learning layout: one page plus Qiraat side bar (`qiraat-side-bar`, `-enable`, `-unavailable`) | iPad landscape + learning |  | VERIFY |  |  |  |
| RDR-008 | Tap-to-turn recognizers disabled in pager | tap |  | VERIFY |  |  |  |
| RDR-009 | Neighbour page warming and font prewarm | page turn |  | VERIFY |  |  |  |
| RDR-010 | `.id` rebuild of pager on spread / fillsHeight / turn style change | settings change |  | VERIFY |  |  |  |
| RDR-011 | VoiceOver three-finger page turn | VoiceOver |  | VERIFY |  |  |  |
| RDR-012 | Reduce Motion disables animated jumps | accessibility |  | VERIFY |  |  |  |
| RDR-013 | Page label with number; surah/section labels hidden on page | reader |  | VERIFY |  |  |  |
| RDR-014 | Spine shading and page shadow | reader |  | VERIFY |  |  |  |
| RDR-015 | Surah banners (6 styles) and basmala | reader |  | DIFF | 2026-12-05 | apps/android/verification/parity/close-1205/reader-page-light-{ios,android}.png | Surah banner: iPhone shows the navy ornate banner, Android a plain gold frame (check banner setting). |
| RDR-016 | Page-bookmark ribbon; ayah bookmark indicator | bookmarks |  | VERIFY |  |  |  |
| RDR-017 | Memorization marker under ayah-end markers (`memo-ayah-marker-<s>-<a>`) | memorization |  | VERIFY |  |  |  |
| RDR-018 | Search-hit word highlight (`search-highlighted-word`) | after a search jump |  | VERIFY |  |  |  |
| RDR-019 | Linked words highlighting (`WordContextIndex`) | marked word selection |  | VERIFY |  |  |  |
| RDR-020 | Theme: system/light/dark/white page/black page | Settings > theme |  | VERIFY |  |  |  |
| RDR-021 | Keep screen awake | Settings toggle `keep-screen-awake-toggle` |  | VERIFY |  |  |  |
| RDR-022 | Auto-hide footer/rail after 10 s | Settings toggle `auto-hide-footer-toggle` |  | VERIFY |  |  |  |
| RDR-023 | Last page restored on launch | launch |  | VERIFY |  |  |  |
| RDR-024 | Scene-phase handling: backup, Qiraat bulk sync start, awake config, dwell flush, cloud loop (`account.liveSyncInterval`), iCloud auto-sync when `autoSyncEnabled` | foreground/background |  | VERIFY |  |  |  |
| RDR-030 | Header: surah title, page numbers (`reading-page-number`), juz/hizb with rub disc (`reading-section-text`), Arabic or English | tap page to show | Localized page title, juz and hizb with quarter disc in `ReaderHeader.kt` | VERIFY |  | `ReaderHeaderTest` (page 604 labels) | Previous capture showed clipping on page 604. Verify both languages at narrow widths. |
| RDR-031 | Surah title tap opens index; VoiceOver action "فتح الفهرس" | header > title (`reading-surah-title`) | Surah title opens index and exposes a named TalkBack action | VERIFY |  | `ReaderHeader.kt`, `ReaderScreen.kt` | Verify the title action and the separate header tap that toggles the footer. |
| RDR-032 | Khatma progress ring + percent (`khatma-progress`), opens statistics | header > ring | 28 dp khatma ring with adaptive percentage opens statistics | VERIFY |  | `ReaderHeader.kt`, `ReaderScreen.kt` | Verify the compact ring, percentage contrast and tap on screen. |
| RDR-033 | Memorization page-status mark; tap opens PageSheet | header | Adaptive mark opens current-page memorization sheet | VERIFY |  | `ReaderHeader.kt`, `ReaderPageMemorizationSheet.kt` | Verify full, labeled and minimal marks and their tap. |
| RDR-034 | Qiraat filter chip (`qiraat-filter-chip`), opens filter grid | header | Catalog-tinted short reader/narrator chip opens the Qiraat picker | VERIFY |  | `ReaderHeaderTest` (filter copy) | Verify chip sizing, tint and tap on screen. |
| RDR-035 | Header adaptive layouts (ViewThatFits ladder of 7 variants; Dynamic Type capped at xxxLarge, 52 pt) | large text | Seven width-based layouts with stacked section and 75% minimum title scale | VERIFY |  | `ReaderHeaderTest` (width and fallback order) | Verify page 604 with all chips enabled and large system text. |
| RDR-036 | Vertical header variant for iPad left rail | iPad landscape |  | VERIFY |  |  |  |
| RDR-037 | Footer UITabBar (Liquid Glass) with six slots | tap page |  | VERIFY |  |  |  |
| RDR-038 | Footer slot: Index (`open-index`) | footer |  | VERIFY |  |  |  |
| RDR-039 | Footer slot: Search (`search-button`) | footer |  | VERIFY |  |  |  |
| RDR-040 | Footer slot: Bookmarks (`bookmarks-button`) | footer |  | VERIFY |  |  |  |
| RDR-041 | Footer slot: Qiraat menu (`qiraat-button`), opens on touch-down, slide-up-to-choose | footer |  | VERIFY |  |  |  |
| RDR-042 | Footer slot: More menu (`more-button`) with المتشابهات (`mutshabehat-button`), الحفظ (`memorization-button`), المتون (`mutoon-button`) | footer |  | VERIFY |  |  |  |
| RDR-043 | Footer slot: Settings (`settings-button`) | footer |  | VERIFY |  |  |  |
| RDR-044 | Footer auto-hide 10 s, Dynamic Type cap xxxLarge, large content viewer | accessibility |  | VERIFY |  |  |  |
| RDR-045 | iPad landscape action rail (same ids, popover menus, glass or opaque outline for Reduce Transparency/Increase Contrast) | iPad landscape |  | VERIFY |  |  |  |
| RDR-046 | Tap on page toggles chrome | tap |  | VERIFY |  |  |  |
| RDR-050 | Index sheet tabs: السور / الأجزاء / الفواصل | open-index |  | VERIFY |  |  |  |
| RDR-051 | Surah filter: all/remaining/completed/started; empty state "لا توجد سور مطابقة للتصفية" | Index > السور |  | VERIFY |  |  |  |
| RDR-052 | Per-surah read progress | Index |  | VERIFY |  |  |  |
| RDR-053 | Juz list 1-30 jumping to start page | Index > الأجزاء |  | VERIFY |  |  |  |
| RDR-054 | Bookmarks tab: rows with surah, ayah, page, type; empty state "لا توجد فواصل محفوظة" | Index > الفواصل | Separate Index tab | DIFF | 2026-12-05 | iOS `IndexSheet.swift`, Android `ReaderBottomBar.kt` | Index row layout still differs. The hint and the prior iOS capture belong to the dedicated sheet in RDR-056. |
| RDR-055 | Scroll to current item; row ids `index-row-<name>` / `index-row-<title>` | Index |  | VERIFY |  |  |  |
| RDR-056 | Bookmarks sheet | bookmarks-button / Settings `open-bookmarks-settings` | Shared RTL sheet with segmented filter, search, clear, and the iOS empty-state hint | VERIFY |  | iOS `BookmarksView.swift`, Android `BookmarksDialog.kt` | Implemented. Side-by-side visual and gesture verification pending. |
| RDR-057 | Statistics sheet | khatma ring / Settings `open-reading-statistics` |  | DIFF | 2026-12-05 | apps/android/verification/parity/close-1205/reading-statistics-light-{ios,android}.png | Close match. Differences: close button vs back, digit style in the percentage, chart controls position. |
| RDR-058 | Khatma celebration sheet | khatma 100 percent |  | VERIFY |  |  |  |
| RDR-060 | Ayah search: modes smart / exact / broad (`search-mode`) | search-button |  | VERIFY |  |  |  |
| RDR-061 | Search field, submit (`search-field`, `search-submit`); live search from 2 chars; clear button "مسح البحث" | search |  | VERIFY |  |  |  |
| RDR-062 | Variant filter pills over results | search |  | VERIFY |  |  |  |
| RDR-063 | Results list `search-result-<ayah>`; tap jumps and highlights words | search |  | VERIFY |  |  |  |
| RDR-064 | AdvancedSearchGuide before first search (phrase, boolean, wildcard, fields, ranges, partial tashkeel, word properties); tapping example runs it | search empty |  | VERIFY |  |  |  |
| RDR-065 | Arabic/English UI for search | language |  | VERIFY |  |  |  |
| RDR-070 | Long press ayah opens AyahSheet | long press 0.45 s |  | VERIFY |  |  |  |
| RDR-071 | End a stored range into UpdateSheet | long press with stored range start |  | VERIFY |  |  |  |
| RDR-072 | No memorization store: bookmark confirmationDialog | long press |  | VERIFY |  |  |  |
| RDR-073 | Accessibility custom action "خيارات الآية" on ayah elements (`ayah-<s>-<a>`) | VoiceOver |  | VERIFY |  |  |  |
| RDR-074 | Memorization toast | memorization update |  | VERIFY |  |  |  |
| RDR-080 | Account and Sync section (cloud account only) | Settings |  | VERIFY |  |  |  |
| RDR-081 | Reading and Khatma: `open-reading-statistics`, `open-bookmarks-settings`, `keep-screen-awake-toggle`, `auto-hide-footer-toggle` | Settings |  | VERIFY |  |  |  |
| RDR-082 | Qiraat section: `qiraat-toggle` | Settings |  | VERIFY |  |  |  |
| RDR-083 | `open-qiraat-picker` (reader filter picker) | Settings |  | VERIFY |  |  |  |
| RDR-084 | `qiraat-hide-usul-toggle` | Settings |  | VERIFY |  |  |  |
| RDR-085 | `qiraat-show-subcategory-toggle` | Settings |  | VERIFY |  |  |  |
| RDR-086 | `open-qiraat-usul-categories` -> `UsulCategoriesSettingsView` (`qiraat-usul-toggle-all`, `qiraat-usul-toggle-<code>`) | Settings |  | VERIFY |  |  |  |
| RDR-087 | `qiraat-data-unavailable` message when data missing | Settings |  | VERIFY |  |  |  |
| RDR-088 | iCloud section `open-icloud-sync-settings` (DEBUG) | Settings |  | VERIFY |  |  |  |
| RDR-089 | Preferences: `open-theme-settings`, `open-surah-banner-settings`, `open-language-settings` | Settings |  | VERIFY |  |  |  |
| RDR-090 | `page-turn-picker` (curl/slide) | Settings |  | VERIFY |  |  |  |
| RDR-091 | `landscape-view-picker` (iPad only) | Settings |  | VERIFY |  |  |  |
| RDR-092 | Language ar/en (`language-ar`, `language-en`) | Settings > Language |  | VERIFY |  |  |  |
| RDR-093 | Surah banner picker with preview (`surah-banner-<raw>`) | Settings |  | VERIFY |  |  |  |
| RDR-094 | Memorization options `memo-setting-banner-mark`, `memo-setting-ayah-marker` | Settings |  | VERIFY |  |  |  |
| RDR-095 | Privacy policy, Support, Acknowledgements (`open-privacy-policy`, `open-support`, `open-acknowledgements`, `acknowledgements-view`) | Settings |  | VERIFY |  |  |  |
| RDR-096 | App version label `app-version` | Settings |  | VERIFY |  |  |  |
| RDR-097 | Developer section (DEBUG): `open-database-settings`, `open-review-editor`, `developer-card-review-toggle` | Settings |  | VERIFY |  |  |  |
| RDR-098 | DB export/import (DEBUG): `export-qiraat-database`, `import-qiraat-database`, `export-mutshabehat-database`, `import-mutshabehat-database`; files `qiraat-backup.qiraatdata`, `mutshabehat.sqlite` | Settings > database |  | VERIFY |  |  |  |
| RDR-100 | Qiraat marks drawn: variant bar, dotted underline (ذو وجهين), dot for several usul, imalah/taqlil dot or ring | page |  | VERIFY |  |  |  |
| RDR-101 | Marked word tap opens word card | tap |  | VERIFY |  |  |  |
| RDR-102 | Hold-and-slide peek (`qiraat-word-peek`) | hold word |  | VERIFY |  |  |  |
| RDR-103 | Marked-word stepping cache (`MarkedWordRef`) for prev/next | word card |  | VERIFY |  |  |  |
| RDR-104 | First-use hint overlay | first marked word tap |  | VERIFY |  |  |  |
| RDR-105 | Qiraat routes: legend, pageSummary, search, filter, usulIndex | footer Qiraat menu |  | VERIFY |  |  |  |
| RDR-106 | Live refresh on `.qiraatPageDidChange`, `.qiraatDatabaseDidUpdate`, willEnterForeground; backoff poll; neighbour prefetch | page |  | VERIFY |  |  |  |
| RDR-107 | Page accessibility: page element, ayah elements, marked word elements `qiraat-word-<s>:<a>:<t>` | VoiceOver |  | VERIFY |  |  |  |
| RDR-108 | Opens full-screen covers: Mutshabehat, Mutoon, Memorization | More menu |  | VERIFY |  |  |  |
| QRT-001 | Layer on/off | Qiraat menu `qiraat-hub-toggle` / Settings `qiraat-toggle` |  | VERIFY |  |  |  |
| QRT-002 | Hub menu rows: filter (`qiraat-filter`), legend, page summary, search, usul index (hidden when `hidesUsul`) | footer Qiraat menu |  | VERIFY |  |  |  |
| QRT-003 | Filter grid (3 columns, 1 at accessibility sizes; `qiraat-filter-close`) | hub filter / header chip |  | VERIFY |  |  |  |
| QRT-004 | Filter naming never a bare «خلف» (`filterName`/`unambiguousName`) | filter UI |  | VERIFY |  |  |  |
| QRT-005 | Reader picker, searchable (`qiraat-reader-all`, `qiraat-reader-<id>`, `qiraat-narrator-<id>`, `qiraat-picker-done`); single or `.multiple(max: 2)` | Settings, Compare |  | VERIFY |  |  |  |
| QRT-006 | First-use hint auto-dismiss at 8 s (`qiraat-first-use-hint`, `-dismiss`) | first tap |  | VERIFY |  |  |  |
| QRT-007 | Contrast tokens (WCAG) | everywhere |  | VERIFY |  |  |  |
| QRT-010 | Word card sheet, detents medium/large | tap marked word |  | VERIFY |  |  |  |
| QRT-011 | Horizontal swipe (min 25) steps to prev/next marked word | on card |  | VERIFY |  |  |  |
| QRT-012 | Navigator buttons `qiraat-sheet-prev`, `-next`, `-position`; close `qiraat-sheet-close` | card |  | VERIFY |  |  |  |
| QRT-013 | Variant card (`qiraat-variant-text`, `qiraat-span-heading`, `qiraat-variant-reader-group`) | card |  | VERIFY |  |  |  |
| QRT-014 | Ruling card (`qiraat-ruling-word`, `-ruling-group-word`, `qiraat-notes-toggle`, `qiraat-dabt-tashil`, `qiraat-dabt-sakt`) | card |  | VERIFY |  |  |  |
| QRT-015 | Classification line (`qiraat-classification`) and pills | card |  | VERIFY |  |  |  |
| QRT-016 | Group performance / matrix layout / word lookup | card |  | VERIFY |  |  |  |
| QRT-017 | References row (`qiraat-references-row`, `-none`, `qiraat-reference-chip-<work>`, `-lines`, `-mismatch`, `-source`) + "افتح في الشاملة" link | card |  | VERIFY |  |  |  |
| QRT-018 | Compare two readers (`qiraat-compare`, `-locus`, `-verdict`, `-column-<side>`, `-picker-<side>`, link `qiraat-compare-open`) | card |  | VERIFY |  |  |  |
| QRT-019 | Favourite toggle (`qiraat-favorite-toggle`) | card |  | VERIFY |  |  |  |
| QRT-020 | Note editor (`qiraat-note-edit`, `-note-text`, `-note-save`) | card |  | VERIFY |  |  |  |
| QRT-021 | Report error ShareLink (`qiraat-report-error`) | card |  | VERIFY |  |  |  |
| QRT-022 | Sync status line (`qiraat-sync-status`: now / ago / local copy) | card |  | VERIFY |  |  |  |
| QRT-023 | Empty state (`qiraat-sheet-empty-state`) | card |  | VERIFY |  |  |  |
| QRT-024 | DEBUG review section (`qiraat-card-review`, `-approve-all`, `-new-face`, `-approve-<id>`, `-edit-<id>`, `-delete-<id>`, `-confirm-delete`, `-undo-delete`, `-status-<id>`, `-face-<id>`) | card, DEBUG |  | VERIFY |  |  |  |
| QRT-030 | Legend sheet tabs marks/readers/usul (`qiraat-legend`, `qiraat-legend-tabs`, `qiraat-legend-tab-*`, `qiraat-legend-close`) | hub legend |  | VERIFY |  |  |  |
| QRT-031 | Page summary (`qiraat-page-summary*`, close, unavailable) | hub |  | VERIFY |  |  |  |
| QRT-032 | Qiraat search: scopes قارئ/راوٍ, كلمة, باب; "تجاهل التشكيل" toggle (`qiraat-search-field`, `qiraat-search`, `qiraat-search-result-<id>`) | hub |  | VERIFY |  |  |  |
| QRT-033 | Usul index (`usul-index`, `usul-category-<code>`, `usul-place-...`, searchable; `-close`, `-empty`) | hub |  | VERIFY |  |  |  |
| QRT-040 | Live page sync with ETag/conditional requests; backoff poll; size cap 8 MB | page view |  | VERIFY |  |  |  |
| QRT-041 | Public API route (Release) vs review routes (DEBUG) | automatic |  | VERIFY |  |  |  |
| QRT-042 | Bulk sync of all 604 pages (concurrency 4, repeat 10 min, 6 h after fallback, stop after 6 failures) | foreground |  | VERIFY |  |  |  |
| QRT-043 | Notes store (SQLite, WAL, integrity-checked merge import, `onDataChanged` hook) | notes |  | VERIFY |  |  |  |
| QRT-044 | Qiraat archive export/install (JSON formatVersion 1, atomic swap) | restore / DEBUG |  | VERIFY |  |  |  |
| QRT-045 | DEBUG ReviewHost for card review | DEBUG |  | VERIFY |  |  |  |
| QRT-050 | Mutoon screen with 3 books (الشاطبية، الدرة، طيبة النشر), `mutoon-work-<w>` | More > المتون |  | VERIFY |  |  |  |
| QRT-051 | Chapters list (`mutoon-chapter-<i>`), verse cards (`mutoon-verse-<n>`, `-line-<n>-<i>`) | Mutoon |  | VERIFY |  |  |  |
| QRT-052 | Verse sheet with sharh, prev/next, horizontal drag (min 30, RTL) (`mutoon-verse-sheet*`, `mutoon-verse-action-<n>`, `mutoon-verse-readers-<n>`) | verse tap |  | VERIFY |  |  |  |
| QRT-053 | Red symbols toggle and key (`mutoon-symbols-key`, `mutoon-symbols-toggle`) | Mutoon |  | VERIFY |  |  |  |
| QRT-054 | Symbol card on symbol tap (`mutoon-symbol-*`, `mutoon-symbol-card`, `-text`) via UITextView with tap recognizer; selectable, no link menu on long press | tap symbol |  | VERIFY |  |  |  |
| QRT-055 | Search across books (debounced; `mutoon-search-field`, `-search-clear`, `-search-result`) | Mutoon |  | VERIFY |  |  |  |
| QRT-056 | Pull-to-refresh runs `syncMutoon` (snapshot + delta, 10 s loop, 32 MB cap; `.mutoonDidChange`) | Mutoon |  | VERIFY |  |  |  |
| QRT-057 | Empty state `mutoon-empty`; close `mutoon-close` | Mutoon |  | VERIFY |  |  |  |
| MUT-001 | Full-screen cover with NavigationStack | More > المتشابهات (`mutshabehat-button`) |  | VERIFY |  |  | Android: own top bar, system back from detail/editor returns to the list. JVM tests only; not yet compared on screen. |
| MUT-002 | Personal / automated picker (automated shown in DEBUG only) | top |  | VERIFY |  |  |  |
| MUT-003 | Search groups | search field |  | VERIFY |  |  | Android: iOS search field with clear button. JVM tests only; not yet compared on screen. |
| MUT-004 | Surah filter menu | toolbar |  | VERIFY |  | apps/android/verification/parity/close-1205/mutshabehat-library-light-{ios,android}.png | Added: «السورة» menu with «كل السور». JVM tests only; not yet compared on screen. |
| MUT-005 | Favourites-only star filter | toolbar |  | VERIFY |  | apps/android/verification/parity/close-1205/mutshabehat-library-light-{ios,android}.png | Added: favourites-only star. JVM tests only; not yet compared on screen. |
| MUT-006 | Colour legend | toolbar |  | VERIFY |  | apps/android/verification/parity/close-1205/mutshabehat-library-light-{ios,android}.png | Added: «الألوان:» legend with underlines. JVM tests only; not yet compared on screen. |
| MUT-007 | Magazine feed (hero / pair / single), MagazineCard | list |  | VERIFY |  | apps/android/verification/parity/close-1205/mutshabehat-library-light-{ios,android}.png | Added: magazine feed and cards with coloured verse text. JVM tests only; not yet compared on screen. |
| MUT-008 | Card context menu "عرض كامل التفاصيل"; favourite toggle; edit; copy automated to personal | long press card |  | VERIFY |  |  | Added long-press menu (details, edit, favourite); no automated copy (tab not on Android). JVM tests only; not yet compared on screen. |
| MUT-009 | Add group (`add-mutshabehat-group-button`) | toolbar |  | VERIFY |  |  | Android: «إضافة» in the top bar. JVM tests only; not yet compared on screen. |
| MUT-010 | Close (`close-mutshabehat-button`) | toolbar |  | VERIFY |  |  | Android: «إغلاق» in the top bar. JVM tests only; not yet compared on screen. |
| MUT-011 | Group editor: title (`mutshabehat-group-title-input`), suggested colours + custom ColorPicker (default #55b94f), favourite, completed, status (draft/published/locked) | editor |  | VERIFY |  |  |  |
| MUT-012 | Verses: add from Quran (MutshabehatQuranSearchView: modes picker, multi-select), add blank, move up/down, delete, expand | editor |  | VERIFY |  |  |  |
| MUT-013 | Auto-colour menu (`AutoColorPickerView`) and word linker (`WordLinkerView`), shown with 2+ verses | editor menu |  | VERIFY |  |  |  |
| MUT-014 | Notes and unote TextEditors | editor |  | VERIFY |  |  |  |
| MUT-015 | Delete with confirmation alert | editor |  | VERIFY |  |  |  |
| MUT-016 | Cancel / Save (`mutshabehat-group-cancel-button`, `-save-button`) | editor |  | VERIFY |  |  |  |
| MUT-017 | Group detail (Personal and Automated) with `VerseDetailCard` | tap card |  | VERIFY |  | apps/android/verification/parity/close-1205/mutshabehat-detail-light-{ios,android}.png | Added summary card, verse headings, HAFS font (personal groups only). JVM tests only; not yet compared on screen. |
| MUT-018 | Arabic diff view: parts shared/diff/diff2/diff3/addition/unique, non-colour underline, VoiceOver label | detail |  | VERIFY |  |  | Added iOS part colours, washes, underlines, spoken label. JVM tests only; not yet compared on screen. |
| MUT-019 | SQLite store seeded from bundle, WAL, foreign keys | first use |  | VERIFY |  |  |  |
| MUT-020 | Import/export/merge DB | Settings DEBUG / sync |  | VERIFY |  |  |  |
| MUT-021 | Automated tab JSON import (fileImporter) | DEBUG tab |  | VERIFY |  |  |  |
| MUT-022 | Live reload on `.mutshabehatDatabaseDidUpdate` | background sync |  | VERIFY |  |  |  |
| REV-001 | Entry via Settings "محرر القراءات" (`open-review-editor`) | Settings > Developer |  | VERIFY |  |  |  |
| REV-002 | Stub server mode | launch |  | VERIFY |  |  |  |
| REV-003 | Endpoint `api/mushaf-1441/qiraat-review` on `AppEndpoints.webApp`; device id | all calls |  | VERIFY |  |  |  |
| REV-004 | Home: progress bar, continue (`review-continue`), first unreviewed page (`review-next-unreviewed-page`), first flagged page | home |  | VERIFY |  |  |  |
| REV-005 | Page jump (`review-jump-field`, `review-jump-button`) | home |  | VERIFY |  |  |  |
| REV-006 | Surah list | home |  | VERIFY |  |  |  |
| REV-007 | Close (`review-close`) with unsaved guard | home / page |  | VERIFY |  |  |  |
| REV-008 | Page screen: canvas (`review-page-canvas`), title (`review-page-title`), prev/next (`review-previous-page`, `review-next-page`) | page |  | VERIFY |  |  |  |
| REV-009 | Actions: `review-next-unreviewed`, `review-link-next`, flagged page, history (`review-history-button`) | page |  | VERIFY |  |  |  |
| REV-010 | iPad regular width: 440 pt side panel (`review-side-placeholder`); otherwise sheet | iPad |  | VERIFY |  |  |  |
| REV-011 | Page canvas tint: reviewed green, unreviewed orange, flagged red; tap recognizer | page |  | VERIFY |  |  |  |
| REV-012 | Word sheet: steps ١ الأوجه / ٢ المراجع / ٣ التحرير (`review-steps`, `review-sheet-close`, `review-sheet-next`, `review-sheet-word`) | tap word |  | VERIFY |  |  |  |
| REV-013 | Unsaved indicator / save / approve (`review-unsaved`, `review-save`, `review-approve`) with discard confirmation | sheet |  | VERIFY |  |  |  |
| REV-014 | Faces step: swipe approve / flag / delete, context menu apply to all, undo delete, copy from same word, copy from verified | sheet |  | VERIFY |  |  |  |
| REV-015 | Edit step | sheet |  | VERIFY |  |  |  |
| REV-016 | Face builder: hamzah and imalah builders (`review-open-builder`, `review-builder-narrator-*`) | sheet |  | VERIFY |  |  |  |
| REV-017 | Reference step: nquran / الشامل picker (`review-reference-source`), `review-add-reference` | sheet |  | VERIFY |  |  |  |
| REV-018 | Same-word view (`review-open-same-word`, `review-same-word-*`, `review-open-verified-same-word`, `review-copy-*`, `review-occurrence-*`) | sheet |  | VERIFY |  |  |  |
| REV-019 | Apply to all (`review-open-apply-all-*`, `review-apply-all-close`, `review-apply-selected`) | sheet |  | VERIFY |  |  |  |
| REV-020 | Suggestions (`review-apply-suggestion`) | sheet |  | VERIFY |  |  |  |
| REV-021 | History (`review-history-undo-<txid>`), refreshable | page |  | VERIFY |  |  |  |
| REV-022 | Stats bars and save status (`review-stats-bar`, `review-save-status`) | page |  | VERIFY |  |  |  |
| REV-023 | Reference provider (bundled `ReviewReference` dir) | sheet |  | VERIFY |  |  |  |
| REV-024 | Narrator chips | sheet |  | VERIFY |  |  |  |
| REV-025 | Save queue with optimistic rows, retry, undo (ReviewStore, +Bulk, +Editing, +History) | edits |  | VERIFY |  |  |  |
| REV-026 | Every control has accessibility label | all |  | VERIFY |  |  |  |
| REV-027 | Bulk results (`review-bulk-result`), category search (`review-category-*`) | bulk |  | VERIFY |  |  |  |
| INV-1 | No `INSERT OR REPLACE` / `REPLACE INTO` on `khatmas` or `memorization_batches` (FK `ON DELETE CASCADE` with `foreign_keys=ON` would delete child rows). Incremental apply = `UPDATE`, then `INSERT` if 0 rows changed. Grep confirmed zero REPLACE statements in Reading/Memorization/Cloud/Backup/Sync/MushafCore; the only `INSERT OR REPLACE` hits are in `Sources/Mutshabehat/MutshabehatDatabase.swift` (groups, group_deletions, automated_groups; outside this inventory). | `Cloud/CloudProgress.swift` `ProgressDataset.applyChanges` |  | VERIFY |  |  |  |
| INV-2 | `applyChanges` asserts per-table row counts equal the target before `COMMIT`; failure rolls back. | `CloudProgress.swift` |  | VERIFY |  |  |  |
| INV-3 | `replace` runs in `BEGIN IMMEDIATE`, deletes children first (reversed table order), then inserts. | `CloudProgress.swift` `ProgressDataset.replace` |  | VERIFY |  |  |  |
| INV-4 | Snapshot columns are fixed by name (`ProgressDataset.columns`), never `SELECT *`; PKs from `primaryKeyColumns`. | `CloudProgress.swift`, `CloudProgressDelta.swift` |  | VERIFY |  |  |  |
| INV-5 | `memorization_events` has AUTOINCREMENT id but is synced logically by `(batch_id, surah, ayah)`; a clear-id DELETE precedes upsert. | `CloudProgress.swift` |  | VERIFY |  |  |  |
| INV-6 | `memorization_meta` syncs only keys `milestones_seen` and `quran_completed_at`. | `CloudProgress.swift` |  | VERIFY |  |  |  |
| INV-7 | HorizontalPanGesture / UIScrollView rule: `gestureRecognizerShouldBegin` returns false while a `UIScrollView` is dragging or decelerating (`hasMovingScrollView`) and requires `abs(vx) > 1.5 * abs(vy)`; `shouldBeRequiredToFailBy` returns `other is UIPanGestureRecognizer && !(other.view is UIScrollView)`; `shouldRecognizeSimultaneouslyWith` returns false; row threshold 75pt, drag clamp ±130. | `Reading/ReadingStatisticsCards.swift` `HorizontalPanGesture.Coordinator` |  | VERIFY |  |  |  |
| INV-8 | Failed memorization migration sets `failedMigration`, blocks all writes, shows `memo-storage-problem`. | `Memorization/MemorizationDatabase.swift` |  | VERIFY |  |  |  |
| INV-9 | Wire blob format `QZD1` magic, max 32 MB decompressed; schemaVersion 2 meta doc; chunkSize 512 KB; maxChunks 32; maxDeltaBytes 768 KB; compactionThreshold 20. | `CloudProgressDelta.swift` `WireCompression`, `FirebaseProgress.swift` |  | VERIFY |  |  |  |
| INV-10 | Bookmarks and `reading_metadata` are NOT in the Firebase/Neon snapshot. They travel only via the iCloud-folder merge (D) and backups. | `CloudProgress.swift` dataset definitions |  | VERIFY |  |  |  |
| INV-11 | Backup never overwrites a healthy set with an emptier one (memorization empty while previous had rows; other stores previous >= 10 rows and now < half). Only manual backup bypasses. | `Backup/BackupService.swift`, `MushafCore/Backup/BackupRegressionGuard.swift` |  | VERIFY |  |  |  |
| TMR-1 | `periodicTickTimer` | 1.0 s |  | VERIFY |  |  |  |
| TMR-2 | `fullCompletionTimer` (one-shot) | 30 s |  | VERIFY |  |  |  |
| TMR-3 | Reading push debounce | 1.5 s (push), 10 s coalesced debounced read |  | VERIFY |  |  |  |
| TMR-4 | `scheduleSync` debounce | 2.0 s default, 1.5 s memorization |  | VERIFY |  |  |  |
| TMR-5 | `liveSyncInterval` loop in `ReaderView .task(id: scenePhase)` | 5 s Neon; Firebase backs off 30/60/120 s via `consecutiveNoChangePolls` |  | VERIFY |  |  |  |
| TMR-6 | `syncOnScreenAppear` | when >= 10 s since last sync |  | VERIFY |  |  |  |
| TMR-7 | `flushPendingSync` UIKit background task `QiraatFirebaseFlush` | until flush done |  | VERIFY |  |  |  |
| TMR-8 | Memorization toast auto-dismiss | 8 s, 60 s with VoiceOver/Switch Control |  | VERIFY |  |  |  |
| TMR-9 | iCloud debounced reading push | 3 s (`Task.sleep 3_000_000_000`) |  | VERIFY |  |  |  |
| TMR-10 | `BackupController` debounce after data change | 30 s |  | VERIFY |  |  |  |
| TMR-11 | Backup on scene background (UIKit background task `memorization-backup`) | immediate |  | VERIFY |  |  |  |
| TMR-12 | Backup launch check | if last success older than 1 day |  | VERIFY |  |  |  |
| TMR-13 | `SearchDebounce` Debouncer | 250 ms |  | VERIFY |  |  |  |
| TMR-14 | Reading flush cap | per-flush seconds capped at 300; dwell < 1 s ignored |  | VERIFY |  |  |  |
| TMR-15 | `Motion.stateChange` | 220 ms |  | VERIFY |  |  |  |
| UNDO-1 | Memorization batch undo: restores prior rows, recorded as its own batch (`BatchKind.undo`), blocked by newer overlapping batches unless forced; UI warns about newer changes | `MushafCore/Memorization/*Apply*`, `Memorization/HistoryView.swift`, `UndoToast` |  | VERIFY |  |  |  |
| UNDO-2 | Memorization toast "Undo" button after update/review | `Memorization/UndoToast*` |  | VERIFY |  |  |  |
| UNDO-3 | Day-detail editor "undo removals" before save | `Reading/ReadingDayDetailView.swift` |  | VERIFY |  |  |  |
| UNDO-4 | Restore creates safety copies (first + newest two kept) enabling manual rollback | `Backup/StoreMaintenanceGate.swift` `SafetyCopyRetention`, `RestoreService` |  | VERIFY |  |  |  |
| UNDO-5 | Backup `history/<timestamp>/` sets (14 days) as rollback points | `RetentionPlanner` |  | VERIFY |  |  |  |
| RDG-001 | Reading DB with WAL, FK, lock, schema creation | `mushaf_reading.sqlite` (see 0.3) |  | VERIFY |  |  |  |
| RDG-002 | Reading DB legacy migration (`reading_days` to `reading_days_legacy`, `seconds_read` column) | `reading_metadata.reading_events_migrated` |  | VERIFY |  |  |  |
| RDG-003 | Dwell-time page credit (30 s full, proportional by ayat order, 1 s tick) | `khatma_read_ayahs`, `reading_activity_events`, `reading_days` |  | VERIFY |  |  |  |
| RDG-004 | Ignore dwell under 1 s, cap 300 s per flush, resume current page when app becomes active | same |  | VERIFY |  |  |  |
| RDG-005 | Keep screen awake while reading | UserDefaults `mushaf:keepScreenAwake` (default true) |  | VERIFY |  |  |  |
| RDG-006 | Khatma tracking (current khatma, read ayat set) | `khatmas`, `khatma_read_ayahs` |  | VERIFY |  |  |  |
| RDG-007 | Auto-complete khatma at >= 6236 ayat; celebration; new khatma starts | `khatmas`, `reading_metadata.completed_khatmas` |  | VERIFY |  |  |  |
| RDG-008 | Mark surah completed via swipe on row | `khatma_read_ayahs`, tombstones |  | VERIFY |  |  |  |
| RDG-009 | Swipe-gesture isolation from UIScrollView (INV-7) | Implemented on iOS |  | VERIFY |  |  |  |
| RDG-010 | Reading tombstones for deletions | `reading_deletions` |  | VERIFY |  |  |  |
| RDG-011 | Manual reading session by ayah range | `reading_days`, `reading_activity_events`, `khatma_read_ayahs` |  | VERIFY |  |  |  |
| RDG-012 | Manual reading session by page range | same |  | VERIFY |  |  |  |
| RDG-013 | Session date picker, duration, "from memory" toggle | `reading_activity_events` |  | VERIFY |  |  |  |
| RDG-014 | Day detail: list sessions/surahs/legacy, delete, add readings, "undo removals" before save, save and sync | same + tombstones |  | VERIFY |  |  |  |
| RDG-015 | Streaks: current, longest, total days | `reading_metadata.longest_streak` |  | VERIFY |  |  |  |
| RDG-016 | Weekly strip tracker | Implemented on iOS |  | VERIFY |  |  |  |
| RDG-017 | Daily history card | Implemented on iOS |  | VERIFY |  |  |  |
| RDG-018 | Progress chart: metric (ayahs/pages/juz) and range (7/14/30) | UserDefaults `reading.chart.metric`, `reading.chart.range` |  | VERIFY |  |  |  |
| RDG-019 | Continue reading banner | `mushaf1441:last-page:v1` (via ReadingPosition) |  | VERIFY |  |  |  |
| RDG-020 | Khatma summary card | Implemented on iOS |  | VERIFY |  |  |  |
| RDG-021 | Bookmarks (ayah and page): add from reader long-press, list, search with Arabic-Indic digits, filter, swipe delete | `bookmarks`, tombstones `bookmark:ayah`, `bookmark:page` | Filter, numeric and note search, trailing swipe and row navigation | VERIFY |  | `BookmarksTest`, `ReadingDatabaseTest.bookmarkSearchCombinesTypeWithNumbersAndPreservesNoteSearch` | JVM coverage for filter, search, previews, and swipe thresholds. Device gestures pending. |
| RDG-022 | Reading statistics entry points | Implemented on iOS |  | VERIFY |  |  |  |
| RDG-023 | Reading DB export/import (transfer) used by backup/iCloud | file replace + merge |  | VERIFY |  |  |  |
| RDG-024 | Cloud hook: `ReadingSyncing` protocol (`NoReadingSync` default) | Implemented on iOS |  | VERIFY |  |  |  |
| RDG-025 | Debug fresh DB `-reading-fresh` (temp DB) | temp file |  | VERIFY |  |  |  |
| RDG-026 | Debug `-open-add-session` | Implemented on iOS |  | VERIFY |  |  |  |
| MEM-001 | Memorization DB creation + migration v1 | Launch |  | VERIFY |  |  |  |
| MEM-002 | Failed-migration lock: writes blocked, `memo-storage-problem` banner | Corrupt/newer DB |  | VERIFY |  |  |  |
| MEM-003 | Status model (mastered=1, memorizedWithErrors=2, needsMushaf=3, notMemorized=4), strength 1..5 | everywhere |  | VERIFY |  |  |  |
| MEM-004 | Dashboard (Memorization home) | Reader > Memorization |  | VERIFY |  |  |  |
| MEM-005 | Update sheet, modes surah/ayat/pages/juz/custom | Dashboard > Update |  | VERIFY |  |  |  |
| MEM-006 | Custom selection parser (e.g. «البقرة 255», «صفحة 42», «الجزء 30», digits in all scripts) | Update sheet > custom/target field |  | VERIFY |  |  |  |
| MEM-007 | Status buttons, learning flag, "set current range" | Update sheet |  | VERIFY |  |  |  |
| MEM-008 | Confirmation for big updates (>= 30 ayat or whole surah) | Update sheet apply |  | VERIFY |  |  |  |
| MEM-009 | Atomic batch apply with event log | Any write |  | VERIFY |  |  |  |
| MEM-010 | Undo of a batch (UNDO-1) | History > Undo; toast > Undo |  | VERIFY |  |  |  |
| MEM-011 | Review sheet with ReviewResult excellent/good/mistakes/forgot, spaced-interval ladder [1,3,7,14,30,60] days, forgot=1 d, mistakes=2 d | Dashboard > Review / due list |  | VERIFY |  |  |  |
| MEM-012 | Weighted progress (weights 1.0/0.75/0.4/0) | Dashboard |  | VERIFY |  |  |  |
| MEM-013 | Due-for-review list/filter | Ayah list > due filter |  | VERIFY |  |  |  |
| MEM-014 | Surah list: sort and filter | Dashboard > Surahs (route `surahList`) |  | VERIFY |  |  |  |
| MEM-015 | Surah detail with runs strip (AyahRun) | Surah list > surah (route `surahDetail`) |  | VERIFY |  |  |  |
| MEM-016 | Page grid + legend | Dashboard > pages (route `pageGrid`) |  | VERIFY |  |  |  |
| MEM-017 | PageSheet (page-level mark) | Page grid > cell |  | VERIFY |  |  |  |
| MEM-018 | AyahSheet from reader long-press (status, bookmarks, range mode) | Reader > long press ayah |  | VERIFY |  |  |  |
| MEM-019 | Ayah status list with filters incl. due/learning (route `ayahList(AyahFilter)`) | Dashboard > counts |  | VERIFY |  |  |  |
| MEM-020 | Goals: ayatPerDay, pageEquivalentsPerWeek, completeSurah, completeJuz, completeQuranBy | Dashboard > Goals |  | VERIFY |  |  |  |
| MEM-021 | Progress chart + ProgressRange (7d/30d/3m/6m/year/all) | Dashboard > chart |  | VERIFY |  |  |  |
| MEM-022 | Memorization streak | Dashboard |  | VERIFY |  |  |  |
| MEM-023 | Suggestion card (what to do next) | Dashboard |  | VERIFY |  |  |  |
| MEM-024 | History list with undo and newer-changes warning (route `history`) | Dashboard > History |  | VERIFY |  |  |  |
| MEM-025 | Milestones 25/50/75/100% with celebration + success haptic | Auto after update |  | VERIFY |  |  |  |
| MEM-026 | Memorization toast with Undo (8 s / 60 s accessibility) | After write |  | VERIFY |  |  |  |
| MEM-027 | Banner mark in reader (setting) | Memorization settings |  | VERIFY |  |  |  |
| MEM-028 | Ayah marker in reader (setting) | Memorization settings |  | VERIFY |  |  |  |
| MEM-029 | Search inside memorization (`memo-search`) | Dashboard > search |  | VERIFY |  |  |  |
| MEM-030 | Export/import JSON (merge or replace) | Memorization > Backup settings > Export/Import (ids `memo-export-json`, `memo-import-json`, `memo-import-merge`, `memo-import-replace`) |  | VERIFY |  |  |  |
| MEM-031 | replaceAll unreadable-row guard | Import replace |  | VERIFY |  |  |  |
| MEM-032 | Theme + contrast tokens | Everywhere in memo UI |  | VERIFY |  |  |  |
| MEM-033 | Navigation routes surahList, surahDetail, pageGrid, ayahList, history, backup | Navigation |  | VERIFY |  |  |  |
| MEM-034 | Entry from reader | Reader > Memorization |  | VERIFY |  |  |  |
| MEM-035 | Cloud sync after memorization writes (1.5 s debounce); sync on screen appear | automatic |  | VERIFY |  |  |  |
| MEM-036 | Debug seed `-memorization-seed demo\|empty\|complete` | Launch arg (D) |  | VERIFY |  |  |  |
| CLD-001 | Cloud configuration from Info.plist (`QiraatFirebaseAPIKey` must start `AIza`, `QiraatCloudOrigin`, `QiraatCloudIssuer`, `QiraatCloudClientID`) | Launch |  | VERIFY |  |  |  |
| CLD-002 | Email sign-up (Firebase) | Account sheet > cloud-mode toggle > cloud-submit |  | VERIFY |  |  |  |
| CLD-003 | Email sign-in (Firebase) | Account sheet > cloud-submit |  | VERIFY |  |  |  |
| CLD-004 | Token refresh (coalesced, single in flight) | automatic |  | VERIFY |  |  |  |
| CLD-005 | Send email verification | Account sheet > send verification |  | VERIFY |  |  |  |
| CLD-006 | Password recovery | Sign-in > cloud-recovery |  | VERIFY |  |  |  |
| CLD-007 | Firebase error to Arabic/localised message map | any auth failure |  | VERIFY |  |  |  |
| CLD-008 | Neon Better Auth PKCE flow, email sign-in/up | D: account sheet |  | VERIFY |  |  |  |
| CLD-009 | Google sign-in (ASWebAuthenticationSession, scheme `com.shazlka.qiraat`) | D: account sheet > cloud-google (visible only when `!usesFirebase`) |  | VERIFY |  |  |  |
| CLD-010 | Token revoke on sign out (Neon) | Sign out |  | VERIFY |  |  |  |
| CLD-011 | Keychain session store (service `com.shazlka.qiraat.cloud`, account `session`, `kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly`, JSON: accountID, accessToken, refreshToken, expiry, issuer, email, name) | automatic |  | VERIFY |  |  |  |
| CLD-012 | Account form UI (ids `cloud-email`, `cloud-password`, `cloud-submit`, `cloud-google`, `cloud-mode`, `cloud-recovery`, `cloud-name`, `cloud-email-shown`) | Settings > Account |  | VERIFY |  |  |  |
| CLD-013 | Per-account local directory and setup marker | After sign-in |  | VERIFY |  |  |  |
| CLD-014 | Setup step "متابعة" (finishSetup) | After first sign-in |  | VERIFY |  |  |  |
| CLD-015 | Import guest progress into empty account (`importGuest`, "copy guest progress") | Account form |  | VERIFY |  |  |  |
| CLD-016 | Sign out (returns to guest DBs) | Account form |  | VERIFY |  |  |  |
| CLD-017 | Sync now (manual) | Account form |  | VERIFY |  |  |  |
| CLD-018 | Read fast path (`readMeta` + `databaseStamp` FNV of file size/mtime for DB and -wal) | each sync |  | VERIFY |  |  |  |
| CLD-019 | 3-way merge for khatma and memorization (`mergeKhatma`, `mergeMemorization`, `alignNewKhatmaIDs`) | each sync |  | VERIFY |  |  |  |
| CLD-020 | Delta diff/apply/validate/hashMatches | each push |  | VERIFY |  |  |  |
| CLD-021 | Chunked upload (512 KB x up to 32; delta <= 768 KB; compaction at 20) | large pushes |  | VERIFY |  |  |  |
| CLD-022 | V2 to V1 fallback when rules deny V2 (`allowV2Writes`) | permission-denied |  | VERIFY |  |  |  |
| CLD-023 | Wire compression "QZD1" (32 MB cap) | all payloads |  | VERIFY |  |  |  |
| CLD-024 | Canonical fingerprint (SHA256 of canonical JSON), Android-parity | each sync |  | VERIFY |  |  |  |
| CLD-025 | Dataset capture/replace/applyChanges (INV-1..6) | each sync |  | VERIFY |  |  |  |
| CLD-026 | Retry once on `CloudError.changed` | each sync |  | VERIFY |  |  |  |
| CLD-027 | Manual conflict UI (device vs cloud) | Account form |  | VERIFY |  |  |  |
| CLD-028 | Debounced `scheduleSync` (2.0 s; 1.5 s memorization) | after writes |  | VERIFY |  |  |  |
| CLD-029 | `flushPendingSync` on background (UIKit task `QiraatFirebaseFlush`) | scene background |  | VERIFY |  |  |  |
| CLD-030 | `syncOnScreenAppear` (>= 10 s) | Statistics / Memorization appear |  | VERIFY |  |  |  |
| CLD-031 | Live polling loop (5 s Neon; 30/60/120 s Firebase backoff) | Reader visible, `.task(id: scenePhase)` |  | VERIFY |  |  |  |
| CLD-032 | Reading pushes: 1.5 s; debounced reads 10 s | ReadingTracker |  | VERIFY |  |  |  |
| CLD-033 | Test isolation (`QIRAAT_TEST_ISOLATION=1`) | tests |  | VERIFY |  |  |  |
| CLD-034 | Backup excluded for account dirs | account mode |  | VERIFY |  |  |  |
| BAK-001 | Choose backup folder (Files picker, security-scoped bookmark) | Memorization > Backup > `memo-backup-choose-folder` |  | VERIFY |  |  |  |
| BAK-002 | Backup layout `Backups/latest`, `history/<timestamp>/`, `shared/qiraat-<hash>.qiraatdata`, `manifest.json` (SHA256 per file, formatVersion 1) | Backup now/auto |  | VERIFY |  |  |  |
| BAK-003 | Files in a set: `memorization.json`, `memorization.sqlite`, `reading.sqlite`, `mutshabehat.sqlite`, `qiraat-notes.sqlite` | Backup |  | VERIFY |  |  |  |
| BAK-004 | Online-backup snapshot of live SQLite | Backup |  | VERIFY |  |  |  |
| BAK-005 | Staging `.staging-<UUID>`, verify, then `replaceItemAt` latest under NSFileCoordinator | Backup |  | VERIFY |  |  |  |
| BAK-006 | Retention: newest set per day, 14 days | After backup |  | VERIFY |  |  |  |
| BAK-007 | Regression guards (INV-11) | Auto backup |  | VERIFY |  |  |  |
| BAK-008 | Manual "Back up now" (`memo-backup-now`) bypasses guards | Backup settings |  | VERIFY |  |  |  |
| BAK-009 | Auto backup: 30 s debounce after data change | data change |  | VERIFY |  |  |  |
| BAK-010 | Backup on scene background (UIKit task `memorization-backup`) | background |  | VERIFY |  |  |  |
| BAK-011 | Launch catch-up if last success > 1 day | launch |  | VERIFY |  |  |  |
| BAK-012 | Needs-attention banner (no folder, or last success > 7 days) | Memorization/Backup UI |  | VERIFY |  |  |  |
| BAK-013 | Backups only in guest mode (`backupController` nil when signed in) | sign-in |  | VERIFY |  |  |  |
| BAK-014 | Restore preview with hash verification | Backup > Restore (`memo-restore-*`) |  | VERIFY |  |  |  |
| BAK-015 | Per-store restore (memorization merge-or-replace; reading/mutshabehat/notes `importDatabase`; qiraat install) | Restore |  | VERIFY |  |  |  |
| BAK-016 | Safety copies in `Application Support/BackupSafetyCopies` (first + newest two) | before restore |  | VERIFY |  |  |  |
| BAK-017 | `StoreMaintenanceGate` serialises backup and restore | always |  | VERIFY |  |  |  |
| BAK-018 | `ManifestNameGuard` blocks path traversal; refuses `.icloud` placeholders; refuses newer format | Restore |  | VERIFY |  |  |  |
| BAK-019 | `-backup-folder none\|temp` | Launch arg (D) |  | VERIFY |  |  |  |
| BAK-020 | iCloud-folder sync: manifest.json, `mutshabehat.sqlite` merge by signature, `qiraat.qiraatdata` install, `ReadingDevices/<deviceID>.sqlite` per device, legacy `reading.sqlite`, `Backups/latest/reading.sqlite` fallback | D (auto); R only if Files folder picked |  | VERIFY |  |  |  |
| BAK-021 | Placeholder handling `.name.icloud` -> `startDownloadingUbiquitousItem` | D |  | VERIFY |  |  |  |
| BAK-022 | Scoped folder lease balancing start/stopAccessingSecurityScopedResource | any folder access |  | VERIFY |  |  |  |
| BAK-023 | iCloud sync settings section (toggle, status, choose folder) | Settings (D only) |  | VERIFY |  |  |  |
| BAK-024 | Debounced reading push 3 s | reading write (D) |  | VERIFY |  |  |  |
| BAK-025 | Debug direct web import (`syncDirectlyFromWeb`, `AppEndpoints.groupsExport`) | D |  | VERIFY |  |  |  |
| BAK-026 | Notifications (see 0.6) | DB updates |  | VERIFY |  |  |  |
| BAK-027 | Release behaviour: autoSync off, push/no-ops, `Mushaf_Qiraat` folder not discovered | Release |  | VERIFY |  |  |  |
| DSN-001 | AdaptiveSurface (Liquid Glass/material; opaque when Reduce Transparency or Increase Contrast) | any card/sheet |  | VERIFY |  |  |  |
| DSN-002 | AppCard | lists |  | VERIFY |  |  |  |
| DSN-003 | AppColors / AppPalette dynamic light-dark, Qiraat palette | global |  | VERIFY |  |  |  |
| DSN-004 | AppLocalized (reads `app:language:v1`) | all strings |  | VERIFY |  |  |  |
| DSN-005 | ArabicDigits | numbers |  | VERIFY |  |  |  |
| DSN-006 | ColorHex | tokens |  | VERIFY |  |  |  |
| DSN-007 | FilterChip (44 pt hit) | filters |  | VERIFY |  |  |  |
| DSN-008 | MinimumHitTarget | buttons |  | VERIFY |  |  |  |
| DSN-009 | Motion `withMotion` honouring Reduce Motion; stateChange 220 ms | animations |  | VERIFY |  |  |  |
| DSN-010 | ScaledFont (Dynamic Type) | text |  | VERIFY |  |  |  |
| DSN-011 | AppLanguage (default Arabic if first preferred language is ar) | launch |  | VERIFY |  |  |  |
| DSN-012 | Theme: system/light/dark/whitePage/blackPage | Reader Settings > theme |  | VERIFY |  |  |  |
| DSN-013 | BarPopoverMenu | reader toolbar menus |  | VERIFY |  |  |  |
| DSN-014 | FooterMenuTouch + FooterTouchTracker | reader footer |  | VERIFY |  |  |  |
| DSN-015 | ChromeContrast | reader chrome |  | VERIFY |  |  |  |
| DSN-016 | FlowLayout | chips |  | VERIFY |  |  |  |
| DSN-017 | Haptics | milestones, taps |  | VERIFY |  |  |  |
| DSN-018 | LaunchHooks (D-only args) | launch |  | VERIFY |  |  |  |
| DSN-019 | ManifestNameGuard | restore |  | VERIFY |  |  |  |
| DSN-020 | SearchDebounce: Debouncer 250 ms, ChangeGate, KeyedCache | search fields |  | VERIFY |  |  |  |
| DSN-021 | AppEndpoints: webApp `https://mutshabehat-v2.vercel.app`; `api/public/v1/qiraat?page=`, `/qiraat/versions`, `/mutoon?since=`; D routes `api/mushaf-1441/qiraat`, `/mutoon` | content fetch |  | VERIFY |  |  |  |
| DSN-022 | PublicLiveSyncSession (ephemeral, no cookies) | content fetch |  | VERIFY |  |  |  |
| DSN-023 | Privacy manifest (UserDefaults CA92.1, FileTimestamp C617.1 and 3B52.1) | App Store |  | VERIFY |  |  |  |
| DSN-024 | Keep-awake and other Reader settings live elsewhere (RDG-005) | Implemented on iOS |  | VERIFY |  |  |  |
| CORE-001 | Read-only bundled `mushaf.sqlite`, schema version 2 check (`meta.schema_version`) | resource |  | VERIFY |  |  |  |
| CORE-002 | Quran models (surah, ayah, page, word) | `Models/*` |  | VERIFY |  |  |  |
| CORE-003 | Navigation: Spread, `clampPage`, ReadingPosition key `mushaf1441:last-page:v1` | UserDefaults |  | VERIFY |  |  |  |
| CORE-004 | PageLayout (web-viewer port, spine rules) | `PageLayout*` |  | VERIFY |  |  |  |
| CORE-005 | QCFFontStore: per-page woff2 fonts, LRU 12, neighbour prewarm, CoreText token lines | font cache |  | VERIFY |  |  |  |
| CORE-006 | QuranSearch + normaliser (smart/exact/broad) | `QuranSearch*` |  | VERIFY |  |  |  |
| CORE-007 | Advanced Quran search: morphology, query parser, engine, sajdah/surah metadata, muqatta'at | `AdvancedQuran*` |  | VERIFY |  |  |  |
| CORE-008 | Qiraat data: Models, Store, Marks, Presentation, Compare, ReadingForm, PageSummary, PageTint, References, ResolvedPageIndex, Search, WordOrder | `.qiraatdata` installed |  | VERIFY |  |  |  |
| CORE-009 | UsulIndex (23 اصول categories) | `UsulIndex.swift` |  | VERIFY |  |  |  |
| CORE-010 | WordContextIndex | `WordContextIndex.swift` (partly D) |  | VERIFY |  |  |  |
| CORE-011 | Matn library: Library/Overlay/Sharh/Symbols | `Matn/*` |  | VERIFY |  |  |  |
| CORE-012 | Storage: SQLiteFile (validate, checkpointTruncate, replaceContents with FK check), SQLiteBinding | files |  | VERIFY |  |  |  |
| CORE-013 | Backup core: SQLiteSnapshot, BackupCoding, BackupHash, BackupManifest (formatVersion 1), BackupRegressionGuard, RetentionPlanner | `Backup/*` |  | VERIFY |  |  |  |
| CORE-014 | Memorization domain: statuses, strength, ReviewResult, BatchKind, Policy, SelectionParser, SuggestionEngine, StreakCalculator, GoalKind, HistoryAnalytics, ProgressRange, MemorizationExport/Merge, AyahRun | `Memorization/*` |  | VERIFY |  |  |  |
| CORE-015 | Review editor data layer (developer tool) | D only |  | VERIFY |  |  |  |
| CORE-016 | Package has no UIKit dependency | whole package |  | VERIFY |  |  |  |
