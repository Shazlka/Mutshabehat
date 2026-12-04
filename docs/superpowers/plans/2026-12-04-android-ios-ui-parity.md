# Android ↔ iOS UI/UX Parity Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans. Steps use checkbox (`- [ ]`) syntax.

**Goal:** Make the Android app look, feel and behave identically to the iOS app (theme, screens, taps, swipes, long-presses, transitions), and keep it identical for every future iOS change.

**Architecture:** iOS is the source of truth. Android is changed one screen/module at a time to match iOS, guided by a gap inventory and a per-screen parity checklist generated from `FEATURE_INVENTORY.md`. Shared design tokens live in one JSON file that both platforms read at build time (generated Swift + Kotlin constants), so a colour or spacing change is made once. A "same-PR" rule and a CI check keep future iOS changes from landing without an Android counterpart.

**Tech Stack:** SwiftUI/UIKit (iOS 18), Kotlin + Jetpack Compose (Android, minSdk 26), Gradle JVM + Robolectric tests, XCTest/XCUITest, screenshot diff via device screenshots.

**Spec:** Amr's request (2026-12-04, thread message): "make android app ui ux identical from ios … theme … clicking, swiping, touching … any future update shall be same as ios have". Rules: project instructions §2–§16, `apps/ios/HANDOFF.md` ("Qiraat Base — START HERE"), `FEATURE_INVENTORY.md`, `MODULES.md` §8 (Android), `CONNECTION_MAP.md`, `STORE_REVIEW_CHECKLIST.md`.

## Global Constraints

- Branch off `qiraat/base`; never `main`. One task = one small commit, prefix `android:` / `parity:`.
- iOS code is **not changed** by this plan (except Task 1 token extraction, which must be a pure move with identical values and a passing iOS build/tests).
- Zero lost features: every Android-only feature is listed in Appendix C and kept unless Amr says otherwise.
- Implementation by Codex/agy first, Sonnet/Haiku fallback; Opus never implements. Claude reviews every diff, builds, tests, commits. Quota watch per project instructions §5.
- Android: `./gradlew clean testDebugUnitTest assembleDebug assembleRelease` green (149+ tests, none removed); no new lint errors; data and DB schema untouched.
- Before any install on Amr's Samsung: back up app data (BackupService export), install as an update, confirm khatma/stats/memorization unchanged.
- Each task updates `apps/android/CHANGELOG.md`, `apps/android/README.md` "Known differences" (shrinking), and `apps/ios/HANDOFF.md` parity table.
- Quran/Qira'at data untouched; if data is needed use QUL.
- Android test count baseline: `./gradlew testDebugUnitTest` report (currently 149+ per CHANGELOG; record the exact number in Task 2 and never reduce it).
- Android-convention or Play-policy conflicts are **not decided here**: see "Questions for Amr".

## Review Focus

- Arabic RTL: mirrored layout, swipe direction (swipe right = next page) must match iOS on both phone and tablet.
- Dark/sepia/white/black page themes: every new screen must be checked in all five appearances.
- Large fonts / display size: iOS caps Dynamic Type at xxxLarge in headers; Android must cap `fontScale` equivalently, not clip.
- Gesture conflicts: page pager vs. word long-press vs. footer press-and-slide vs. system back/edge gestures.
- Process death and rotation: chrome state, open sheet and current page survive; no lost khatma/stat data.

---

## Part 1 — Gap inventory (what differs today)

Method: iOS inventory rows (`FEATURE_INVENTORY.md`, 375 items) compared against Android sources. "Same" means Android already ported it (CHANGELOG phases 6–9). Items marked **VERIFY** need a side-by-side device screenshot before they can be called same or different — they are not assumed.

### A. Theme and design tokens
| Area | iOS | Android | Gap |
|---|---|---|---|
| Colour tokens | `Design/AppColors.swift` (dynamic light/dark, WCAG AA-checked, Qiraat palette, `readable()`, `chipLabel`) | `ui/QiraatTheme.kt` (5 Material schemes, 76 lines) + hard-coded colours scattered in `*Ui.kt` | Two sources of truth; Android has no semantic chrome palette (stats, memorization, mutshabehat colours inlined) |
| Appearances | system/light/dark/whitePage/blackPage + sepia | Same 5 + sepia | VERIFY exact hex of chrome vs page |
| Surfaces | `AdaptiveSurface` (Liquid Glass / material; opaque on Reduce Transparency) | Material `surface` | Different look: iOS glass bars/cards; Android flat capsule bar. Needs decision (Q3) |
| Typography | `ScaledFont`, xxxLarge cap, Arabic-Indic digits (`ArabicDigits`) | Compose `sp`, no cap | Add cap; `ArabicDigits` already exists on Android (reading/stats) → extend to header, reader, memorization; VERIFY |
| Motion | `Motion.withMotion` (Reduce Motion aware, 220 ms) | per-screen `animate*` | Add shared motion spec; honour `ANIMATOR_DURATION_SCALE`/reduce-motion |
| Hit targets | `MinimumHitTarget` 44 pt, `FilterChip` 44 pt | mixed | Audit to 48 dp (Android min) — equal visual size to iOS where possible |

### B. Reader screen
| Item | iOS | Android | Gap |
|---|---|---|---|
| Page turn | UIPageViewController curl **or** slide (`mushaf:pageTurn:v1`, setting `page-turn-picker`) | Compose `HorizontalPager` slide only | **Curl missing**; picker missing (Q1) |
| Page layout | stretched to chrome (iPhone), spread on iPad landscape | stretched (Phase 9); spread ≥1024 dp | Same logic; VERIFY tablet |
| Header (RDR-030..036) | surah title→index, page nums, juz/hizb+rub disc, khatma ring+%, memorization mark, Qiraat filter chip, 7-variant adaptive ladder | Header present; ring/chip/rub-disc/ladder **VERIFY** | Ladder + Dynamic Type cap likely missing |
| Footer (RDR-037..046) | UITabBar Liquid Glass, 6 slots, press-and-slide menus, 10 s auto-hide, large-content viewer | Capsule bar, 6 slots, press-and-slide, 10 s auto-hide (Phase 8) | Look differs (glass vs capsule); large-content viewer = TalkBack equivalent missing; `autoHidesFooter` setting **VERIFY** |
| Tap/long-press | tap toggles chrome; long-press 0.45 s ayah → AyahSheet; hold word + slide → peek per word with selection haptics | tap toggles chrome (ReaderChromeTap); long-press via GestureDetector; **hold-and-slide peek VERIFY** | Slide-peek, range-end long-press, bookmark confirmation dialog |
| iPad rails (`railSwipe`, ReaderActionRail) | yes | no | Tablet-only; Q5 |
| Surah banner | 5 illuminated styles × L/M/R (15 assets) + template, `surah-banner-picker` | one sliced `SurahBannerTemplate.png` (wings + mid line) | **Replace single template with 15 assets; add picker** |
| Basmala/ornaments | same QCF glyphs | same | Same |

### C. Sheets, menus, search
| Item | iOS | Android | Gap |
|---|---|---|---|
| Index sheet (surah/juz/bookmarks) | `IndexSheet` | dialog with 3 tabs | Visual/transition differ; VERIFY |
| Search | `AyahSearchView` + advanced guide, 250 ms debounce | search UI exists | Advanced-search guide screen **VERIFY** |
| Popovers | `BarPopoverMenu` | `DropdownMenu`/popup | Shape, position, animation differ |
| Sheets | SwiftUI detents (medium/large), drag indicator | custom sheets in `QiraatUi.kt`/`Phase3Ui.kt` (Task 2 documents how each is built) | Detents/corner radius/dim differ |
| Back / dismiss | swipe-back, sheet drag-down | `BackHandler` only in `ReaderScreen` (tab fallback) and `CloudAccountScreen`; Task 2 lists every sheet/dialog lacking it | Q2 |

### D. Qiraat layer
Word card, variant/ruling cards, legend, summary, usul index, mutoon, references (inventory §4): cards ported (Phase 8). **VERIFY**: `QiraatSheet` swipe prev/next word (25 pt drag), `MutoonView` swipe verse (RTL 30 pt) + pull-to-refresh, `QiraatLegendSheet`, usul categories settings, `QiraatWordPeekView`. Live web sync of Qiraat data: iOS has `QiraatLiveSync`; **Android has none** (bundled only) — functional, not UI, flagged to Amr (Q6).

### E. Reading, khatma, statistics
`KhatmaStatsUi` was matched to iOS (2026-11-24). **VERIFY** remaining: day-detail sheet, streak/goals cards, celebration, swipe-row (75 pt threshold, clamp ±130) — Android has swipe haptics already. Pull from `ReadingStatisticsCards`.

### F. Memorization, Mutshabehat, backup, cloud
Memorization (28 iOS files vs 8 Android files, 2199 lines): dashboard, update sheet, history, goals — **VERIFY each screen**. Mutshabehat: iOS 7+ files (group editor 698 lines, library, automated tab hidden in Release) vs Android 3 files (274 lines, no UI) + `reader/Phase3Ui.kt` (the screen to replace) — likely largest gap. Backup: SAF vs iOS document picker (Q2). Cloud account screen: both exist; layout VERIFY. iCloud-folder sync, Intents: iOS-only platform features (Appendix C).

### G. Settings
Order and rows per RDR-080..098. Android `SettingsUi.kt` (792 lines) **VERIFY** row order, sub-screens (theme, banner, language, usul categories, acknowledgements, privacy/support links, app version), toggles `keep-screen-awake`, `auto-hide-footer`.

### H. Gestures matrix (iOS → Android target)
| Gesture | iOS behaviour | Android target |
|---|---|---|
| Tap page | toggle chrome | same (done) |
| Tap marked word | Qiraat word card | same (done) |
| Long-press 0.45 s ayah | AyahSheet / end range / bookmark dialog | same threshold 450 ms |
| Hold word + slide | per-word peek + selection tick | same; tick via `HapticFeedback` |
| Swipe horizontal | page turn, RTL (right→next) | same direction (done), curl optional (Q1) |
| Footer press-and-slide | opens on touch-down, lift to choose | done; VERIFY thresholds |
| Word-card drag ≥25 pt | prev/next marked word | match |
| Verse-sheet drag ≥30 pt RTL | prev/next verse | match |
| Swipe row 75 pt, clamp ±130 | actions | done; VERIFY numbers |
| Pull to refresh | Mutoon, history | add |
| TalkBack equivalents | VoiceOver 3-finger scroll, double-tap chrome | `semantics` actions (Task 12) |

---

## Part 2 — Tasks

Each task: Codex/agy implements one task ID; Claude reviews diff, runs tests, commits. Reader tasks 3, 4, 5, 6, 7 share `ReaderScreen.kt`/`MushafPageCanvas.kt`/`ui/` and run **sequentially** (3→7). Tasks 8–12 own separate packages (settings, reading, memorization, mutshabehat, a11y) and may run in parallel after Task 2. "Screenshot" = Samsung (Amr's device or emulator 1080×2340 @450 dpi) vs iPhone, same data, same page, saved under `apps/android/verification/parity/<task>/`.

### Task 1: Shared design tokens (single source)
**Files:** Create `design-tokens/tokens.json` (repo root); `scripts/gen_tokens.py`; generated `apps/android/app/src/main/java/com/shazlka/qiraat/ui/Tokens.kt`; generated `apps/ios/Sources/Design/Tokens.swift`; Modify `ui/QiraatTheme.kt`, `Design/AppColors.swift` (values only).
**Interfaces:** Produces `object Tokens` (Kotlin) / `enum Tokens` (Swift) with colour (light/dark/sepia/white/black), corner radii, spacing, durations (220 ms), min hit target, font-scale cap.
- [ ] Step 1: Write test `TokensParityTest` (Kotlin) and `TokensTests` (Swift) asserting generated constants equal `tokens.json` and that every `AppColors` value in iOS equals its token.
- [ ] Step 2: Run, expect FAIL (no tokens).
- [ ] Step 3: Extract current iOS values into `tokens.json` (values copied, none changed); generate both files; point `QiraatTheme` and `AppColors` at them.
- [ ] Step 4 (iOS part run by Amr's MacBook or a Sonnet agent with the iPhone simulator; Opus does not implement): iOS Debug+Release build and tests green; Android tests green; screenshots of 5 screens unchanged on iPhone (pixel-identical).
- [ ] Step 5: Commit `parity: shared design tokens`.

### Task 2: Parity checklist + screenshot harness
**Files:** Create `docs/parity/PARITY_CHECKLIST.md` (one row per iOS FEATURE_INVENTORY ID: iOS state, Android state, last-verified date, evidence path); `scripts/parity_check.py`; `apps/android/scripts/capture_parity.sh` (adb screencap + fixed seed data); `apps/ios` UITest launch args already exist (`-show-chrome` etc.).
- [ ] Step 1: Failing test: `parity_check.py` fails when an inventory ID is missing from the checklist.
- [ ] Step 2: Generate checklist from `FEATURE_INVENTORY.md` (375 rows, all "VERIFY"); script passes.
- [ ] Step 3: Capture list = every screen in Part 1 in 2 appearances (light, dark) at default font, iPhone simulator vs Samsung/emulator, fixed seed data. SAME = identical layout, colours, text, spacing within 2 dp and identical tap/swipe result; otherwise DIFF with a note. Fill each VERIFY. Where a row has no screen, mark by code-read plus a named manual step. **This converts the inventory from estimates to facts and fixes the task list below before UI work starts.**
- [ ] Step 4: Commit `parity: checklist and capture harness`. Report DIFF counts to Amr.

### Task 3: Chrome — header and footer to iOS look
**Files:** `reader/ReaderScreen.kt`, `reader/ReaderBottomBar.kt`, `ui/` components. Header ladder (7 variants), font cap, Arabic-Indic digits, khatma ring, rub disc, filter chip; footer sizes/colours per tokens (surface style per Q3).
- [ ] Failing Compose/Robolectric tests for header variants at fontScale 1.0 and 2.0 (no clipping, ring present); implement; screenshots match iPhone; commit.

### Task 4: Page turn (curl and slide + setting)
**Files:** `reader/ReaderScreen.kt`, new `reader/PageCurl.kt`, `settings/SettingsUi.kt` row `page-turn-picker`. Implement only after Amr answers Q1. Default and persistence key `mushaf:pageTurn:v1` equal to iOS.
- [ ] Test: setting persists and selects pager; swipe direction RTL; reduce-motion falls back to slide. Perf: `adb shell dumpsys gfxinfo` janky-frame % and Perfetto/StrictMode main-thread trace on Samsung during 20 page turns; no block >100 ms.

### Task 5: Surah banner asset system and picker
**Files:** assets copied from `Sources/Assets.xcassets/SurahBanner*` (exported PNG/WebP), `reader/SurahBanner.kt`, settings picker `surah-banner-<raw>`, key `mushaf:surahBanner:v1`.
- [ ] Test: each of 5 styles × L/M/R resolves to an asset and renders at page width; default equals iOS default; screenshots match.

### Task 6: Gestures — long-press, hold-and-slide peek, range, drags
**Files:** `reader/MushafPageCanvas.kt`, `reader/ReaderChromeTap.kt`, `reader/QiraatUi.kt`. Thresholds from §H. Failing tests first, then implement, then commit. Tests: pure gesture-state unit tests (thresholds 450 ms, 25 pt, 30 pt, RTL) plus Robolectric touch injection; conflicts with pager covered.

### Task 7: Sheets, popovers, dialogs
**Files:** shared `ui/QiraatSheet.kt`, `ui/BarPopover.kt` (components only; adopting them in Index, AyahSheet, Qiraat card and stats is done in the owning tasks, one module each). Same corner radius, detents (medium/large), drag handle, dim, spring 220 ms; used by Index, AyahSheet, Qiraat card, stats day-detail. Tests: detent state, dismiss via drag. Back handling per Q2.

### Task 8: Settings screen
Test first: row-order test asserting ids/order equal RDR-080..098 list; then implement; commit.
**Files:** `settings/SettingsUi.kt` (+ new sub-screen files). Row order, sections, ids, sub-screens per RDR-080..098; keep Android-only rows (Appendix C) at the end in a separate "Android" section.

### Task 9: Reading, khatma, statistics residuals
Fix DIFF rows from Task 2 only (`reading/*`). Tests on seeded DB: totals identical to iOS numbers from `ReadingStatisticsCards` fixtures.

### Task 10: Memorization screens
Per DIFF rows (dashboard, update sheet, history, goals). Data layer untouched; compare planner outputs with iOS golden values already in tests.

### Task 11: Mutshabehat library/editor
Port `MutshabehatGroupEditorView` and list layout/interactions; persistence via existing store; Release hides "automated" tab and JSON import like iOS.

### Task 12: Accessibility parity
TalkBack labels equal to iOS accessibility ids/labels, custom actions replacing VoiceOver gestures (turn page, toggle chrome, open index), 48 dp targets, contrast AA tests from tokens, large-content equivalent for footer.

### Task 13: Release gate
Full feature walk (375 rows) on both phones, store checklist (`STORE_REVIEW_CHECKLIST.md` Parts 1 and 3), perf budget (no >100 ms main-thread stall in page turn/menu open), backup→install-as-update→verify data on Samsung, CHANGELOG/HANDOFF/README updated, version bump, tag.

---

## Part 3 — Keeping parity from now on

1. **Single token file** (Task 1): colour/size/motion changes edit `tokens.json` only.
2. **Same-PR rule** in `apps/ios/HANDOFF.md` and `CLAUDE.md`: any iOS PR touching `Sources/Reader|Qiraat|Reading|Memorization|Mutshabehat|Design` must include either the Android change or a row added to `PARITY_CHECKLIST.md` marked "OPEN" with an owner; CI fails on neither.
3. **CI check** `scripts/parity_check.py`: every inventory ID present in checklist; no row "OPEN" older than the release candidate.
4. **Release gate**: no tag unless checklist has zero OPEN/DIFF and both phones' screenshots are attached.
5. **Delegation brief template**: every iOS task given to Codex/agy gets a mandatory second brief "Android counterpart" so work runs in parallel.

## Part 4 — Verification definition
For each screen: iPhone and Samsung screenshots, same account/data/page, in light, dark, sepia, white, black; at default and largest font; portrait and (tablet) landscape. A screen is SAME only when layout, colours, spacing, text and tap/swipe result match; evidence stored in `apps/android/verification/parity/`. Amr reviews a side-by-side sheet per milestone.

## Part 5 — Risks and rollback
- Page curl on Compose is custom drawing: risk to performance → ship behind the picker; default only after measured on Samsung.
- Token extraction touches iOS: pixel-identical screenshot gate; revert commit if any difference.
- Each task is one commit; rollback = `git revert`; data untouched, so user progress is not at risk. APK install always as update after backup.

## Appendix C — Android-only features (kept; need Amr's decision whether iOS should gain them)
Manual khatma import/export (JSON), SAF backup picker, Keystore credential file, LiveSync scheduler, Firebase email auth, Neon/Google dev sign-in path, `FirebaseV13Bridge`, tablet spread rule ≥1024 dp, Android back-stack behaviours. iOS-only (not portable, kept as is): iCloud-folder sync, App Intents/Shortcuts, ReviewEditor (DEBUG), Liquid Glass.

## Questions for Amr (not decided here)
1. **Page curl:** build a custom iBooks-style curl on Android (large, costs performance risk) or keep slide and make it the iOS "slide" option look identical? Recommend: slide first, curl as an opt-in later task.
2. **Back and system gestures:** Android users expect the system back/predictive-back gesture to close sheets and screens; iOS uses swipe-back/drag-down. Recommend: keep system back (Play requirement-friendly) and make sheets also draggable like iOS.
3. **Surface style:** iOS uses Liquid Glass bars and cards. Recommend: translucent blur-like surface on Android 12+ with opaque fallback, matching colours exactly but using Android's native blur.
4. **Edge-to-edge/status bar:** Android 15 forces edge-to-edge; we will match the iOS safe-area look. Confirm.
5. **Tablet/iPad rails:** replicate the iPad landscape action rail on Android tablets, or keep the current spread layout only?
6. **Web live-sync of Qiraat data:** iOS fetches updates online; Android only has bundled data. Add it (functional parity) or keep offline-only?
7. **Android-only features** in Appendix C: keep as is, or also add to iOS?

## Decisions (Amr, 2026-12-04) — plan APPROVED
1. Page turn on Android: normal slide (no curl). Task 4 becomes "slide animation/feel identical to iOS slide option"; curl dropped.
2. Keep Android system back and add iOS-style draggable sheets.
3. Blur surfaces on Android 12+ with solid fallback.
4–7 not answered; default to recommendations: match iOS edge-to-edge look; keep current tablet spread (no rails) for now; keep Android offline-only for Qiraat data (flagged, no feature removed); keep Android-only features (Appendix C).
