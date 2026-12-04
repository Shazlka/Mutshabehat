# Baseline test results (2026-12-04, before any refactor change)

Worktree branch `claude/project-thread-5zupai` at ad49e4dc. iPhone simulator, iOS 26.

| Gate | Result |
|---|---|
| Debug build | pass |
| Release build | pass |
| release_guard.py | pass |
| release_check | READY: 0 FAIL, 2 WARN |
| MushafCore `swift test` | 560 tests in 60 suites, all pass |
| App unit tests | 496 executed, 0 failures |
| UI tests (retry x2) | 140 executed, 127 unique passes, 8 skipped |

## Known failures before any change (not regressions)
- `QiraatFeaturesUITests.testReaderPickerOpensAsSheetSearchNarrowsAndSingleTapSelects`: fails both tries.
- `ReaderUITests.testSettingsContainsThemeAndQiraatControlsWithoutBurgerMenu`: fails both tries.
- `ReviewEditorUITests.testAddingAFaceByHandCreatesItAndShowsItOnTheWord`: flaky (fail, then pass).

## Skipped (iPad-only or screenshot jobs)
AppStoreScreenshotsUITests (Arabic, English); MemorizationReaderUITests.testIPadSpreadShowsTwoMarks;
QiraatUITests.testIPadLandscapeRailsHoldTheHeaderAndTheFooter, testIPadLearningViewShowsOnePageAndTheTappedWordInTheSideBar;
ReaderUITests.testIPadLandscapeShowsASpreadAndTurnsTwoPagesAtATime, testTappingTheMiddleOfASpreadShowsTheChrome;
ReviewEditorUITests.testReviewEditorOnIPadShowsSideBySide.

Rule: every gate after this must match or beat this table; any new failure blocks the task.
