# Qiraat iOS: modularize, clean, speed up — Plan v4

v3 → v4 (round 3: no blockers; five targeted fixes)
- 0.G characterization tests: every untested inventory row that a Phase 1/2 task touches gets a test that passes on the unchanged tree first. Rule: a task may touch a row only if it has a baseline-passing test or a named device smoke step.
- `Perf` build configuration restored (0.C2): Release optimisation + cloud keys + PERF flag (watchdog, hooks); never used for upload.
- Gated timings use max of n=10 on device (not p95 of 5); hang budget also gated on a real-use watchdog day.
- Task sizing: 0.C split; 1.3a split in three; Phase 1 strictly sequential; 2.1c `CloudSyncTargets` + explicit injection for the composition members below Reader; 2.1b batches with owned folders plus a sequential Reader/host batch; 2.2 alone first, 2.3 ‖ 2.4; 2.5 split; 2.6 after 1.3a-iii.


v2 → v3 (round 2: safety, architecture, performance, delivery — all "agree with changes")
- Phase 0 cut to what's needed to find the freezes: one device profile, signposts + watchdog, 6-interaction tour on device (n=5 exploratory, n=10 for gated interactions), one inventory script run at gates. MetricKit dropped.
- Tiered testing: per task = build + touched-module unit tests + release-guard; per gate = everything (unit + UITests with 2x retry for known flakes).
- Phase 1 is behavior-test-first: each speed task writes the tests that would catch its regression before changing code. Sync work needs a golden equivalence test (old vs new path give byte-identical snapshot, fingerprint and cache files on a fixed fixture).
- Phase 1 order: P3 (bookmark cache) → P2 (page-turn writes) → P1 (cloud sync off main, split in two). Everything else only if it shows up in the device profile's top 5.
- P1 uses the final shape of seam S7 (per-call read-only WAL connection API on the databases) so nothing is done twice. Phase 1 diffs may not add `MushafLibrary` references or cross-folder `lock`/`db` access; the boundary script runs on them.
- No user-visible data changes: P5 "cap allReadingDays" dropped; only lazy loading.
- Backup-before-install + restore check at every device install.
- Seams widened: S1 adds `QiraatInstalling`; S2 covers `accountID`, `sync`, `scheduleSync`, `syncOnScreenAppear`; MemorizationRuntime / BackupRuntime / CloudAccountReadingSync go to Reader (composition root).
- Explicit decision at Gate 2 with Amr: full SPM split (Phase 3) vs keeping one target with the enforced folder boundaries.
- Codex returns diffs only; the coordinator builds and tests.

Owner decision (Amr, 2026-12-04): split by **plain file moves verifiable line by line**; dead-code removal and speed fixes as **separate small changes**; Antigravity's rewrite (tag `antigravity-modules-snapshot`, ac1f206f) is a reference only.

Hard rules
- Zero lost features. `FEATURE_INVENTORY.md` is the checklist; each row has a test or a manual check; re-run at every gate.
- iOS first; Android after iOS ships.
- Implementation: Codex (codex-delegate) or Sonnet/Haiku subagents, one task ID per run, with an owned-files list and a do-not-touch list. The coordinator reviews every diff, builds, tests and commits. One task = one small commit with its acceptance check in the message.
- Branch only; merge into `ios/firebase-delta-sync` only with Amr's OK. `apps/ios/CHANGELOG.md` entry per change; `make check-isolation` green; real-data fixtures never committed.
- Before any install on Amr's iPhone: export a backup with the app's BackupService and confirm it re-imports unchanged.

## Phase 0 — Baseline (no behavior change)
| ID | Outcome | Acceptance |
|---|---|---|
| 0.A | Worktree + branch from `ios/firebase-delta-sync` tip, `Generated/` symlinked, gitignored configs copied | Debug + Release build green; `git status` clean of secrets |
| 0.B | Baseline tests: unit, UITests, MushafCore, release_guard, release_check; flaky list | `baseline/tests.md` with pass/fail/skip per test |
| 0.C-i | `PerfSignpost` (OSSignposter, always compiled, ~zero cost) in Shared + intervals for launch, page turn, and opening index, settings, statistics, day detail, memorization dashboard, Qiraat sheet, mutoon, mutshabehat | intervals visible in Instruments; no behavior change |
| 0.C-ii | Main-thread watchdog (stall > 50 ms + screen name to an exportable log file) in the host, compiled only under DEBUG or PERF | watchdog symbols added to `release_guard.py` FORBIDDEN list; App Store Release passes |
| 0.C2 | `Perf` configuration in project.yml: Release optimisation, cloud keys (same as Debug), `PERF` compilation condition; never archived for upload | Perf build runs signed in; Release still has no PERF code |
| 0.D | `scripts/inventory.py` (UserDefaults/@AppStorage keys + defaults, launch flags/env gates, `#if DEBUG` lines, accessibility IDs, xcstrings key/translation/stale counts, App Shortcuts phrases) + `FEATURE_INVENTORY.md` merged from parts A+B | second run prints 0 diff |
| 0.E | On the `Perf` build, iPhone Air, Amr's real data copy, signed in (Amr runs it with guidance, capped at one evening; plus one ordinary day of use with the watchdog): Time Profiler + Hangs, then the tour (n=5 exploratory; n=10 for the gated interactions) in three scenarios: sync stubbed, sync active, sync in flight while opening sheets and turning pages. Record snapshot size and sync wall time | `baseline/perf.md` with the top-5 worst interactions in ms |
| 0.F | Budgets (gated as max of n=10 on device): no main-thread block > 100 ms in the tour and no stall > 100 ms in a day's watchdog log on the fixed screens; page-turn hitch ratio < 5 ms/s; screen/sheet open to first frame < 250 ms; first tap after open responsive; peak memory not up > 15%; Index and Statistics list scroll hitch-free. "90% faster" claimed only where the baseline was ≥ 1 s | written into `baseline/perf.md` |
| 0.G | Characterization tests on the unchanged tree for every untested row Phase 1/2 touches, capped to this list (more only if a later task needs it): `scheduleSync` debounce/replace/2 s delay; `flushPendingSync` on background; `.id(account.accountID)` rebuild on sign-in; BookmarksView star toggle + order; KhatmaCelebration once per completion; ReadingDayDetail totals on a fixed DB; swipe-row threshold (75 pt, clamp ±130); HistoryView + GoalsSection numbers on a seeded DB. Non-automatable rows (CloudAccountView sign-in, Backup file picker) → `DEVICE_SMOKE.md` with named steps | all new tests pass on baseline; smoke list reviewed |

## Phase 1 — Speed fixes on the current tree (owner sees this first)
Each task: target signpost + budget → new behavior tests (failing if behavior changed) → minimal diff → re-measure on the Perf build → keep only if the number moves and the tests pass. Phase 1 tasks run strictly in order (they share ReadingTracker, the databases and CloudAccount); only the 1.4+ screen tasks may run in parallel.
- 1.1 (P3) Bookmark/read-state cache so the pager never waits on the SQLite lock. Cache invalidated by `reloadFromDatabase`, restore and the iCloud-folder merge (bookmarks are not in the Firebase/Neon snapshot by design). Tests: star toggles, bookmark list, merge, restore.
- 1.2 (P2) Page-turn path: dwell write + `refreshStats` off main; page-position write coalesced with flush on background/terminate. Tests: kill-after-turn resume (`mushaf1441:last-page:v1`), dwell + khatma-completion ordering, streak update, celebration appears.
- 1.3a-i Reading + memorization databases expose a per-call read-only WAL connection (opened, used, closed per capture; handles busy/missing file). Tests only; no caller changes.
- 1.3a-ii Golden equivalence test + fixture written first, passing against the old path.
- 1.3a-iii (P1) Snapshot capture + fingerprint move to a background worker. Apply paths stay on main under the lock; the `== local` re-check after the network await stays (fresh capture), `.changed` retry unchanged; guest-import path migrated too. Golden test stays green.
- 1.3b (P1) gzip/JSON snapshot cache read/write off main.
- Named follow-up if scenario 3 still shows a > 100 ms stall: run the apply on the worker under the same NSLock; only `reloadFromDatabase` + notifications stay on main.
  Tests for 1.3: golden equivalence on a fixed fixture + canned remote envelope (byte-identical `ProgressSnapshot`, fingerprint, baseline JSON, snapshot.bin); edit-during-sync loses nothing; restore replaces the file mid-sync; existing CloudProgress/CloudAuth tests; Firebase + Neon paths.
- 1.4+ Only for interactions in the 0.E top 5, one screen per task (candidates: mutoon decode-once; statistics load off main; day detail; memorization dashboard; launch library load with intent cold-start test; ReadingTracker publish split behind a facade; page draw caches with pixel-identical golden screenshots). Any new loading state gets a UITest.
Rule: Phase 1 diffs add no `MushafLibrary` references and no cross-folder `lock`/`db` access.
Gate 1 (Milestone M1, then M2): budgets met for the top-5; full tests; inventory 0 diff; backup → install on iPhone → Amr confirms.

## Phase 2 — Seams in place (still one app target)
- 2.0 `scripts/check_module_boundaries.py` with the module map below; prints today's violations; wired into `make test` once green.
- 2.1a `MushafDataSource` (read-only: surahs, names, counts, page(), fonts, database, qiraat, quranIndex, static `mushafFont`) + `QiraatInstalling` (installQiraatBackup, adoptInstalledQiraat); MushafLibrary conforms. No call-site change. Hot paths (PageController, MushafPageView) keep the concrete type or use generics, never existentials.
- 2.1b Swap features to the protocols: batch 1 Reading/, batch 2 Qiraat/ + Memorization/, batch 3 Mutshabehat/ + Backup/ + Sync/ (Cloud/ is owned by 2.1c) (parallel, each edits only its folders); batch 4 Reader/ + host call sites (sequential, after 1–3).
- 2.1c (split into Cloud protocol first, then view injection, if > 400 lines) Composition members below Reader (`readingTracker`, `readingDatabase`, `accountDirectory`, `memorizationStore`, `backupController`, `cloudAccount`; ~22 sites): views take what they need by explicit init/closure injection from Reader; Cloud takes a small `CloudSyncTargets` protocol (readingDatabase, memorizationStore, readingTracker) instead of `library: MushafLibrary` (~7 signatures in CloudAccount.swift); MushafLibrary conforms.
- 2.2 (runs alone, before 2.3/2.4) `ScreenSyncing` (accountID, sync(dataset:), scheduleSync(dataset:delay:), syncOnScreenAppear(dataset:)) + `SyncDataset` enum in AppCore; CloudAccount conforms using its stored library.
- 2.3 Reading → iCloud Sync via `ReadingSyncing` / closures. (parallel with 2.4)
- 2.4 Memorization → Backup: backup settings view injected as a slot.
- 2.5a Pure relocations: AdvancedSearchGuideView, sqlite text helper, AppIntentRouter → Shared (AppCore).
- 2.5b MemorizationRuntime, BackupRuntime → Reader folder (with wiring edits).
- 2.6 (after 1.3a-iii) Remaining Cloud → database internals go through the 1.3a API; Cloud no longer names `lock`/`db`.
Tests per seam: the affected inventory rows (0.G tests) + the named device smoke steps; `ContinueReadingIntent` reaches the reader; no re-entrant lock (assertion).
Gate 2: boundary script green; full tests; inventory 0 diff. **Decision with Amr:** (a) full SPM split (Phase 3, build-enforced isolation) or (b) stop at enforced folders (cheaper, same "edit only one folder" rule via the script). Recommendation at that point based on cost seen in Phase 2.

## Phase 3 — Move-only split into one local SPM package (if chosen)
Package `apps/ios/Modules`, tools 6.2, products `.library(type: .static)`, `swiftSettings: [.swiftLanguageMode(.v6)]` (asserted equal to the app's settings), sqlite3 linked where used; the test target relies on the host (package deps `link: false`) so singletons exist once. `MushafCore` stays its own package; `ReviewEditor` DEBUG-only, dependency of Reader only.

| Module | Owns | Allowed deps |
|---|---|---|
| AppCore | Shared/, Design/, AppIntentRouter, sqlite helper, AdvancedSearchGuideView, LaunchHooks, PerfSignpost, protocols | MushafCore |
| Reading | Reading/ | AppCore |
| Memorization | Memorization/ (minus MemorizationRuntime), MemorizationTheme | AppCore |
| Qiraat | Qiraat/ (minus ReviewHost+Library) | AppCore |
| Mutshabehat | Mutshabehat/ | AppCore |
| Cloud | Cloud/ | AppCore, Reading, Memorization |
| DeviceSync | Sync/, Backup/ (minus BackupRuntime), UserStores.swift | AppCore, Reading, Memorization, Qiraat, Mutshabehat |
| Reader | Reader/, MushafLibrary.swift (+CloudAccountReadingSync), MemorizationRuntime, BackupRuntime, ReviewHost+Library | all above, ReviewEditor (DEBUG) |
| Host | MutshabehatApp.swift, QiraatIntents.swift, watchdog, assets, xcstrings, Info.plist, build scripts | all |

- 3.0 `scripts/verify_move.py`: per file vs base commit; allowed: imports, `package` added only where no access keyword/`internal` was (never widening private/fileprivate), `package init` that exactly matches the regenerated memberwise init, `@testable import`. Prints a summary count and any other line; must print none. Also asserts identical `#if DEBUG` lines, flags, keys.
- 3.1–3.8 one module per task in table order (sequential, project.yml); Reader and Qiraat split into two commits. Generated-project churn committed separately.
- Per-module gate: Debug + Release build, `make release-guard`, all unit tests, touched-module UITests, DEBUG canary + LaunchHooks live in Debug, xcstrings counts unchanged (no stale keys).
- 3.9 Fix-ups (separate commits): `QiraatLocalizationTests` and other source-scanning tests point at new paths (keep non-empty guards); `release_check.sh` scans `Sources` + `Modules/Sources` with a non-zero-match self-check; string extraction for module sources.
Gate 3: full tests, perf tour once (no regression > 10%), singleton identity test, inventory 0 diff, backup → install → Amr smoke test (Milestone M3).

## Phase 4 — Dead code and simplification
Periphery + grep; Antigravity's dead-symbol list as backlog. One cluster per commit with the reason it's unreachable and the inventory rows re-checked. Simplification only with a covering test first. Gate as Gate 3.

## Phase 5 — Docs and agent rules (in repo)
- `apps/ios/MODULES.md`: one section per module (purpose, owned files, API, allowed deps, tests, "to change X edit only here").
- `apps/ios/AGENTS.md`: rule "work inside one module; run its tests + the boundary check".
- `apps/ios/CONNECTION_MAP.md`: UI → store → repository → storage → sync → endpoint → backend; one Mermaid page + endpoint table.
- Update `HANDOFF.md`.

## Phase 6 — Ship
Full tests, perf tour vs baseline (before/after table), inventory sign-off, Release + `release_guard.py` + `release_check.sh`, backup → install → Amr smoke test. With Amr's OK: merge into `ios/firebase-delta-sync`, push. Android follows the same playbook.

## Milestones Amr can install
- M1: watchdog build + P3/P2/P1 — sync no longer freezes screens or page turns.
- M2: remaining top-5 freezes fixed, before/after table.
- M3: same app on the clean module structure, inventory 100% pass, no slowdown.

## Review record
Four critique rounds (feature safety, architecture, performance, delivery reviewers). Round 4: all four "agree", no blockers.
