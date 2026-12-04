# Device performance baseline (0.E / 0.F)

Measured 2026-12-04 on the owner's iPhone Air (iOS 27.2 beta), Perf build at commit a1b27e17
(bookmark caches, streak fix and off-main cloud sync already in). Real data: 9 khatmas, 51,499 read-ayah
rows, 11,604 activity events, 55 reading days. Source: `PerfWatchdog` stall log (main thread blocked
more than 50 ms; label = last signpost seen), two tours of the 9-step script.

## Stalls by screen (worst first)

| # | Screen / action | Stalls logged | Worst | Budget (0.F) |
|---|---|---|---|---|
| 1 | Reading Statistics: open, and every reload while open | 517, 594, 608, 603, 230 ms + small | 608 ms | < 100 ms open, no stall on reload |
| 2 | Index / search (typing, scrolling, opening a result) | 483 ms, then 13 stalls of 53–170 ms | 483 ms | < 50 ms per keystroke |
| 3 | Launch to first page | 412 ms | 412 ms | < 250 ms |
| 4 | Settings and the screens opened from it | 226 ms open, 14 stalls of 50–143 ms | 226 ms | < 100 ms open |
| 5 | Qiraat picker sheet | 210 ms | 210 ms | < 100 ms |

Page swiping (20 fast, 5 slow) logged **no** stall over 50 ms.

## Simulator profile of #1 (same real data, Perf build, Time Profiler)

App code inside `loadData()` is ~20 ms. The rest is SwiftUI layout, AttributeGraph and CoreText
for the whole screen: the 114 surah rows sit in a `LazyVStack` nested inside a plain `VStack`, so
none of them are built lazily, and filters, counts and the reading position are recomputed on every render.
Fix: task 1.4.

Raw files (not in the repo): `~/Backups/qiraat-perf-traces/` (watchdog log, simulator traces).

## After 1.4 (simulator, same real data, Perf build, main-thread busy ms)

| Action | Before | After |
|---|---|---|
| First open of Reading Statistics (cold) | ~390 ms, 237 ms in one 250 ms window | ~455 ms spread out, worst window 146 ms |
| Scroll the surah list (2 flings) | ~1,250 ms | ~640 ms |
| Reopen Reading Statistics (warm) | ~780 ms | ~100 ms |

The remaining cold-open cost is one-time SwiftUI type setup (`swift_conformsToProtocol`), not app code.

## Signpost names

- `screen.search` — `apps/ios/Sources/Reader/AyahSearchView.swift`
- `search.query` — `apps/ios/Sources/Reader/AyahSearchView.swift`
- `screen.themeSettings` — `apps/ios/Sources/Reader/ReaderSettingsView.swift`
- `screen.languageSettings` — `apps/ios/Sources/Reader/ReaderSettingsView.swift`
- `screen.usulCategoriesSettings` — `apps/ios/Sources/Reader/ReaderSettingsView.swift`
- `screen.reviewEditor` — `apps/ios/Sources/Reader/ReaderSettingsView.swift`
- `screen.surahBannerSettings` — `apps/ios/Sources/Reader/SurahBannerSettingsView.swift`
- `screen.acknowledgements` — `apps/ios/Sources/Reader/AcknowledgementsView.swift`
- `screen.developerDataSettings` — `apps/ios/Sources/Reader/DeveloperDataTransfer.swift`
- `screen.bookmarks` — `apps/ios/Sources/Reading/BookmarksView.swift`
- `screen.addReadingSession` — `apps/ios/Sources/Reading/AddReadingSessionView.swift`
- `screen.khatmaCelebration` — `apps/ios/Sources/Reading/KhatmaCelebrationView.swift`
- `screen.ayahSheet` — `apps/ios/Sources/Memorization/AyahSheet.swift`
- `screen.pageSheet` — `apps/ios/Sources/Memorization/PageSheet.swift`
- `screen.memorizationUpdate` — `apps/ios/Sources/Memorization/UpdateSheet.swift`
- `screen.memorizationReview` — `apps/ios/Sources/Memorization/ReviewView.swift`
- `screen.memorizationSurahList` — `apps/ios/Sources/Memorization/SurahListView.swift`
- `screen.memorizationSurahDetail` — `apps/ios/Sources/Memorization/SurahDetailView.swift`
- `screen.memorizationPageGrid` — `apps/ios/Sources/Memorization/PageGridView.swift`
- `screen.memorizationAyahList` — `apps/ios/Sources/Memorization/AyahStatusListView.swift`
- `screen.memorizationHistory` — `apps/ios/Sources/Memorization/HistoryView.swift`
- `screen.memorizationAddGoal` — `apps/ios/Sources/Memorization/GoalsSection.swift`
- `screen.qiraatFilter` — `apps/ios/Sources/Qiraat/QiraatFilterGrid.swift`
- `screen.qiraatPicker` — `apps/ios/Sources/Qiraat/QiraatReaderPicker.swift`
- `picker.qiraatSelect` — `apps/ios/Sources/Qiraat/QiraatFilterGrid.swift`, `apps/ios/Sources/Qiraat/QiraatReaderPicker.swift`, `apps/ios/Sources/Qiraat/QiraatCompareView.swift`
- `screen.qiraatPageSummary` — `apps/ios/Sources/Qiraat/QiraatPageSummaryView.swift`
- `screen.qiraatSearch` — `apps/ios/Sources/Qiraat/QiraatSearchView.swift`
- `screen.qiraatNoteEditor` — `apps/ios/Sources/Qiraat/QiraatNoteButton.swift`
- `screen.usulIndex` — `apps/ios/Sources/Qiraat/UsulIndexView.swift`
- `screen.usulPlaces` — `apps/ios/Sources/Qiraat/UsulIndexView.swift`
- `screen.mutoonChapters` — `apps/ios/Sources/Qiraat/MutoonView.swift`
- `screen.mutoonChapter` — `apps/ios/Sources/Qiraat/MutoonView.swift`
- `screen.mutoonVerse` — `apps/ios/Sources/Qiraat/MutoonView.swift`
- `screen.mutoonSymbol` — `apps/ios/Sources/Qiraat/MutoonView.swift`
- `screen.mutshabehatPersonalDetail` — `apps/ios/Sources/Mutshabehat/MutshabehatGroupDetailViews.swift`
- `screen.mutshabehatAutomatedDetail` — `apps/ios/Sources/Mutshabehat/MutshabehatGroupDetailViews.swift`
- `screen.mutshabehatEditor` — `apps/ios/Sources/Mutshabehat/MutshabehatGroupEditorView.swift`
- `screen.mutshabehatSearch` — `apps/ios/Sources/Mutshabehat/MutshabehatQuranSearchView.swift`
- `screen.mutshabehatAutoColor` — `apps/ios/Sources/Mutshabehat/AutoColorPickerView.swift`
- `screen.mutshabehatWordLinker` — `apps/ios/Sources/Mutshabehat/WordLinkerView.swift`
- `screen.restore` — `apps/ios/Sources/Backup/BackupSettingsView.swift`
- `screen.icloudSyncSettings` — `apps/ios/Sources/Sync/ICloudSyncSettingsView.swift`
