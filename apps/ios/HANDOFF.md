# Qiraat iOS + Android — Agent Handoff (Baseline: Qiraat Base 2026-12-27)

Last updated: 2026-12-27
Current baseline: **`qiraat/base`**, tag `qiraat-baseline-2026-12-27` (iOS 1.0 (6), Android 0.4.19-parity (20)). Older milestone: iOS v1.0 (tag `ios-v1.0`).

This is the active handoff and reference baseline for the native iPhone/iPad app in `apps/ios` and the Android app in `apps/android`.
The repository-root `HANDOFF.md` describes the web application and production backend; do not replace it with mobile state.

## 2027-01-02 — Word window option «مبسّط» (build 1.0 (7), merged into qiraat/base from `feat/word-popup`)

Settings > القراءات العشر > «شكل نافذة الكلمة»: «مفصّل» (the old sheet, default, unchanged) or «مبسّط» (small popup at the word; تفاصيل expands it). Details and limits: `apps/ios/CHANGELOG.md` (2027-01-02). The owner will compare the two and choose one. Roll back: set the style back to «مفصّل» (the default) or revert the merge. Pre-existing on base (not from this change): English-locale QiraatSyncStatus/QiraatFilterName tests and the streak UI test fail on a clean base too.

## THE BASE VERSION: `qiraat-baseline-2026-12-27` (chosen by the owner 2026-12-27)

- This is the one version to return to. iOS 1.0 (6) as tested by the owner on the iPhone Duo, plus Android 0.4.19-parity (20). It includes the cloud sync fix, recitation (التسميع), the watch Mushaf and the Duo two-page layout.
- See it: `git checkout qiraat-baseline-2026-12-27`. Bring only the app code back: `git checkout qiraat-baseline-2026-12-27 -- apps/ios apps/android`.
- Never move or delete this tag. A later baseline gets a new dated tag.
- Android has no two-page foldable layout yet. Known: 19 language-dependent iOS tests fail here (QiraatSyncStatusTests 18, QiraatFilterNameTests 1).

## 2026-12-27 -- recitation UI test fixed (test-only)

The test matched text without allowing for invisible bidi marks; see `apps/ios/CHANGELOG.md`. App code unchanged.

## 2026-12-27 -- iPhone Duo two-page layout restored (build 1.0 (6))

The Duo inner-screen spread (951x669 pt) was lost because it only lived as uncommitted edits in `~/Projects/qiraat-ios`. Restored from a Time Machine snapshot; details and what was left out are in `apps/ios/CHANGELOG.md`. The recovered tree and patch: `~/Backups/qiraat-recovered-duo-layout-20261227` (local only). Untested: portrait/cover on a real Duo, the rail clearance under the iOS 27 status bar.

## 🎯 Qiraat Base — START HERE (setup notes from 2026-12-04; the base version is the 2026-12-27 tag above)

**Core Quran reference (2026-12-06):** QUL (Tarteel) is the trusted reference for the core Quran layer (layout, words, fonts, metadata); see `docs/reference/QUL.md` (resources, checksums, licence status NOT yet confirmed, how to re-verify with `scripts/qul/verify_core.py`). Qiraat stays a separate layer. T7 (2026-12-06): page metadata (`page-metadata.json`, `page-ayahs.json`) corrected to the word-fixture pages (56 ayahs); iOS code that reads those files should re-sync, see CHANGELOG.md.

**Branch `qiraat/base` on GitHub is the single source for both mobile apps.** Tag `qiraat-baseline-2026-12-27` marks the baseline. Start all future work from it, on short-lived `claude/<topic>` or `qiraat/<topic>` branches off `qiraat/base`. `main` stays the web app (Vercel) and is never merged with this branch.

**What it contains**
- Everything from `ios/firebase-delta-sync` (production iOS line: Firebase delta sync, App Store v1 work).
- iOS speed work: sync snapshot off the main actor, lazy Reading Statistics rows, perf signposts on every screen (`apps/ios/CHANGELOG.md`, 2026-12-04 entries).
- Android source caught up to the v14 app the owner uses, now a full build (no patched APK): reader header ring and banners, v14 reading/settings/cloud screens, live sync, safe partial-snapshot and khatma merge, reader model kept across rotation, progress always read from the shared app databases, khatma statistics in 0.5 s (was 11–14 s), v14 app icon (navy `#012351`, same artwork as the iOS AppIcon). Details: `apps/android/CHANGELOG.md`, 2026-12-04.

**Verified at this baseline**
- iOS: `xcodebuild -project apps/ios/Mutshabehat.xcodeproj -scheme Mutshabehat -destination 'generic/platform=iOS Simulator' build` succeeds.
- Android: `./gradlew --offline testDebugUnitTest assembleDebug` passes (149 tests). Release build (versionCode 6, debug-keystore signed, same cert as v14) installed over v14 on the Samsung Galaxy A24 with data kept; ready in about 130–200 ms.

**Local copy (Mac Mini):** `~/Projects/qiraat-base` (git worktree of `qiraat/base`).
- iOS: `cd apps/ios && xcodegen generate && open Mutshabehat.xcodeproj`. Needs the git-ignored `Config.xcconfig` (holds `QIRAAT_FIREBASE_API_KEY`; never commit it), `Signing.xcconfig` and `Generated/`, copied from `~/Projects/qiraat-ios-modular/apps/ios`.
- Android: needs the git-ignored `apps/android/local.properties` (`sdk.dir=/opt/homebrew/share/android-commandlinetools`) and `app/src/main/assets` data, copied from `~/Projects/qiraat-android-speed`. `JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home`. Release: `./gradlew --offline assembleRelease -PQIRAAT_FIREBASE_API_KEY=...`, then zipalign and apksigner.

**Branch cleanup (2026-12-04):** all other GitHub branches were deleted after being saved as `archive/<name>` tags (list with SHAs: `~/Backups/branches-before-delete-20261204.txt`). Remaining branches: `main`, `qiraat/base`, `qiraat_apk` (protected; GitHub refused the delete). Restore one with `git push origin refs/tags/archive/<name>:refs/heads/<name>`.

**Roll back to the baseline:** `git checkout qiraat-baseline-2026-12-27`, or `git checkout qiraat-baseline-2026-12-27 -- apps/ios apps/android`.

**Open items:** iOS stalls (Search/Index, launch 412 ms, Settings, Qiraat picker); Android T1-3, T1-4, T1-8 to T1-11, then T2; module split, dead-code removal, UI↔DB↔API map.

---

---

## 2026-12-27 — iPhone Duo runs 1.0 (5): sync fix + watch app (PR 37) + recitation (PR 40)

- Merged into `qiraat/base` later the same day (PR 42, `10898933`), with the two-page layout of 1.0 (6). Check which version a phone runs before installing.
- Installed elsewhere with the sync fix: iPhone Air 1.0 (4), Samsung 0.4.19-parity (20). Not updated: iPhone 15 Pro Max.
- Open: try the recitation screen, the live microphone and the watch app on real devices.
- Roll back: reinstall the previous build as an update; the data backup is `~/Backups/qiraat-iphone-duo-20261227-1311-pre-build5-install` on the MacBook Air. Never uninstall.

## 2026-12-25 — Interrupted uploads no longer block sync (PR 38, merged `15ca6c3a`, installed: see 2026-12-27)

- An upload cut off between its two steps could stop all later uploads on every device. Fixed on iOS and Android, with two smaller sync fixes; see `apps/ios/CHANGELOG.md`.
- Tested on the Mac (see the changelog). Open: 19 language-dependent iOS tests that already fail on `qiraat/base`; then install as an update (back up first). PR 38 is merged into `qiraat/base`; the watch app (PR 37) is still open and not merged. Phones on the old build can still get stuck until they are updated.
- Roll back: `git revert -m 1 15ca6c3a`. No database or Firestore rules change.

## 2026-12-24 — Watch Mushaf (Quran only) started: see CHANGELOG.md. New target `MushafWatch` (apps/ios/Watch), not yet compiled; needs a Mac build. Roll back: revert the commit.

## 2026-12-11 — Khatma freeze, part 2: cloud sync off the main thread (merged `e79bf722`, installed on the iPhone Air)

- The 2026-12-07 fix was not enough: the sync started by the screen did its heavy work on the main thread. Fixed, merged into `qiraat/base`, installed as an update (Debug build). All reading and memorization row counts matched the pre-install backup: `~/Projects/qiraat-backups/air-2026-12-11-pre-sync-fix/`.
- Open: owner to confirm on device that the freeze is gone. `fix/khatma-add-progress` (92698108) is not merged; it conflicts only in the changelogs and this file.
- Roll back: `git revert -m 1 e79bf722`. No database change.

## 2026-12-07 — Khatma statistics freeze fix (branch `fix/khatma-freeze`, not merged, not installed)

- Statistics screen now loads off the main thread (`ReadingTracker.loadStatisticsSnapshot`). Open: time it on the iPhone with real data (back up first, install as update). Android already loads off-main.
- Roll back: `git revert` the `fix/khatma-freeze` commits. No database change.

## Android parity (2026-12-04)

Android 0.4.18-parity (19), 2026-12-05: fixes khatma sync failing on Android after uploads from a phone with the older deletion-records table (details in `apps/android/CHANGELOG.md`). Installed on the Samsung as a release update (backup: newest `~/Backups/qiraat-samsung-*-pre-v19`; APK `~/Downloads/qiraat-0.4.18-parity-19.apk`). Not yet confirmed on the phone (Samsung should show 11 finished khatmas after the app is opened). Merged into `qiraat/base` on 2026-12-05 at Amr's request. Roll back: revert commit `606c2d69` and reinstall `installed-before.apk` from the backup.

Builds iOS 1.0 (3) and Android 0.4.17-parity (18), 2026-12-05: an old unfinished khatma never becomes current again. iPhone Air updated, data identical before and after (backup `~/Backups/qiraat-iphone-air-20261205-1904-pre-build3`). Samsung updated to 18 as an update (release build; backup in the newest `~/Backups/qiraat-samsung-*-pre-v18` folder); its first sync after the update was not yet observed. Merged into `qiraat/base` on 2026-12-05 at Amr's request. Roll back: revert commit `aba60043` and reinstall the previous build.

Build 0.4.16-parity (17), 2026-12-05: reading double count fixed (both apps) and Qiraat notes/favourites added on Android (new file `mushaf_qiraat_notes.sqlite`), merged into `qiraat/base` on 2026-12-05 at Amr's request, together with build 16. The iPhone Air got a Release build of this (version 1.0, build 2) on 2026-12-05, installed as an update; backup in the newest `~/Backups/qiraat-iphone-air-*` folder. That Release build has no developer review editor (owner chose Release). Roll back: previous APK in the newest `~/Backups/qiraat-samsung-*` folder.

Plan: `docs/superpowers/plans/2026-12-04-android-ios-ui-parity.md`. Tasks 1 and 3–12 are built; the Samsung got 0.4.14-parity (15), installed as an update (latest backup: newest `~/Backups/qiraat-samsung-*`). Merged into `qiraat/base` on 2026-12-05 at Amr's request (no tag: the Task 13 gate is not done). Open: parity checklist still mostly VERIFY (Task 2 captures and the Task 13 gate: no tag yet), store checklist not walked, Android cold start on the Samsung is 0.32–0.34 s to first frame (iPhone not timed); Android «replace» import does not delete items missing from the file (iOS does). Play Store blockers found in a technical check of the release APK: targetSdk 35 (new submissions need 36), signed with the Android debug key, three Log.d calls and some `!!` left in release code; the project store checklist file was not available on this Mac. Roll back: install the previous APK saved in the backup folder (`installed-before.apk`), or `git checkout d0ba90b0` for build 14.

## Cloud Auth & Live Sync Handoff (2026-11-25)

Fixed OAuth token refresh, session expiry recovery, and login edge cases across both mobile clients on `ios/main`:

- **iOS (`apps/ios/Sources/Cloud/CloudAccount.swift`, `CloudAuthClient.swift`, `Tests/CloudAuthTests.swift`):**
  - Coalesced token refreshes into a single unstructured `refreshTask` (`resource = origin` preserved) so concurrent sync callers cannot reuse a rotated refresh token and trigger Neon/Better Auth refresh-family revocation (`invalid_grant: session not found`), and rotated tokens still save if the calling view task cancels.
  - Added `CloudError.sessionExpired` (`"انتهت جلسة السحابة. يرجى تسجيل الدخول مرة أخرى."`): clears dead Keychain sessions on permanent `400`/`401` `invalid_grant`/`invalid_client` rejections instead of looping every 5 seconds with `CloudError.connection`, while keeping sessions intact across transient offline/`5xx` outages.
  - Added one-time forced-refresh retry on HTTP `401` from `/v1/progress/*`, serialized explicit sync actions behind active background syncs, raised progress API timeouts to `120s` (`45s` for `/oauth2/token`), anchored Google `ASWebAuthenticationSession` to the active foreground window, extracted `email`/`name` fallback claims from `id_token`, and resolved relative OAuth redirects against the issuing request URL.
  - Verified on `iPhone 18 Pro Max` simulator (`CloudAuthTests` 15/15, `CloudProgressTests` 3/3 passed). Real devices (`Shazly iPhone 15 pro max`, `Shazly iPhone Air`, `Amr’s iPad`) were offline during the session; rebuild/run the `Debug` scheme on iPhone to pick up the fix (note `project.yml` sets `QIRAAT_CLOUD_*` under `Debug` only per `apps/ios/cloud/README.md`).
- **Android (`apps/android/...`, patched release `dist/Qiraat-Cloud-Sync-v9.apk` from `Qiraat-Cloud-Sync-v4.apk`):**
  - Serialized `SyncEngine` & `CloudAccount` token refresh under a `Mutex` with direct `/oauth2/token` refresh (`resource = origin`), `401` forced-refresh retry, permanent `invalid_grant` session cleanup vs offline session preservation, and `NativeSignIn.submit` verification of saved `id` / surfaced `error`.
  - Fixed the quick Google button on `CloudAccountScreen` passing `AuthMode.SIGN_IN` instead of `AuthMode.GOOGLE`, widened `v4` smali HTTP timeouts (`15s` → `30s`), added IME scroll to `NativeSignIn`, and resolved relative OAuth redirects against the issuing URL (`CloudAuthClient.kt`).
  - Verified with `100/100` Gradle unit tests (`SyncEngineTest` 4/4, `CloudAuthClientTest` 11/11), live Neon expiry refresh & sign-up on `emulator-5562`, and in-place upgrade (`v9`) on Samsung Galaxy A24 (`RK8W602ZRBH`). Sign in once on devices whose prior token was already invalidated (`invalid_grant: session not found`).
- **Security Hardening (`apps/ios/cloud/`, `apps/ios/`, `apps/android/`):**
  - Tightened `apps/ios/cloud/server.js` (`attribute()` full `&`/`"`/`'`/`<`/`>` XSS escaping, `405` on `OPTIONS` without permissive CORS, `HSTS`/`X-Frame-Options: DENY`/`CORP` headers, `Content-Type: application/json` (`415`) on `PUT /v1/progress/*`, `Object.hasOwn` + `ALLOWED_MEMORIZATION_META_KEYS` + `256 KiB` cell bounds in `validSnapshot()`, bounded per-isolate `429` rate limiting) and disabled `sourcemap: false` in `build.js`. Verified with `node --test server.test.mjs` (`4/4` passing, `0` `.map` files).
  - Hardened mobile clients: set `android:allowBackup="false"` (`AndroidManifest.xml`), validated local non-NUL `file://` `ATTACH DATABASE` paths on iOS (`QuranReadingDatabase+Merge.swift`, `MutshabehatDatabase.swift`), and stripped raw HTTP body/query dumps from warning logs (`SyncEngine.kt`, `CloudAccount.swift`). Rebuilt `apps/android/dist/Qiraat-Cloud-Sync-v9.apk`, passed `100/100` Android Gradle unit tests, and passed `31/31` iOS XCTests (`CloudAuthTests`, `CloudProgressTests`, `BackupSyncFixesTests`). Deployed to Neon Function `qiraatsync` (Deployment ID `3` on `br-still-sunset-bgeylsq4`), installed `v9` APK onto Samsung Galaxy A24 (`RK8W602ZRBH`) + `emulator-5562`, and installed iOS `Debug` onto **Shazly iPhone Air** (`00008150-001178293C02401C`). *(Offline physical devices `Shazly iPhone 15 pro max` and `Amr’s iPad` will pick up the hardened build on next USB/Xcode install.)*
- **Khatma Day Detail Window & Instant Cloud Sync (`2026-11-25`, iOS + Android):**
  - Tapping any day in Weekly Streak, the Bar Chart day callout, or Daily Reading History opens `ReadingDayDetailView` (iOS) / `KhatmaStatsDayDetailDialog` (Android) showing completed surah ranges (`khatma_read_ayahs`) + logged sessions (`reading_activity_events` / legacy) for that day.
  - Supports staging deletions (`kind='ayah'` tombstones in `reading_deletions`), staging additions scoped to that day, atomic SQLite save (`reading_days` recomputed), and immediate Neon Cloud `.khatma` sync (`CloudAccount.sync` on iOS, `LiveSync.syncKhatmaNow` on Android).
  - Verified on Simulator (`62/62` across `ReadingTests`, `ReadingCloudSyncTests`, `CloudAuthTests`, `CloudProgressTests`), installed on **Shazly iPhone Air** (`00008150-001178293C02401C`), passed `101/101` Android unit tests, rebuilt `apps/android/dist/Qiraat-Cloud-Sync-v9.apk` (also saved to `~/Downloads/Qiraat-Cloud-Sync-v9.apk`), and installed onto **Samsung Galaxy A24** (`RK8W602ZRBH`) + `emulator-5562`. *(Do not commit the `142M` APK into git because GitHub rejects blobs >100 MiB; attach it as a GitHub Release asset once `github.com` connectivity/`gh auth` is restored.)*

---

## 🎯 iOS v1.0 Reference Baseline & Recovery Guide

> [!IMPORTANT]
> **iOS v1.0 is the canonical reference milestone.**
> If anything crashes, regresses, or breaks during future development, return to this rock-solid reference baseline immediately using:
> ```bash
> # Rollback entire iOS app to iOS v1.0:
> git checkout ios-v1.0
> 
> # Or restore only apps/ios/ to iOS v1.0 without changing branches:
> git checkout ios-v1.0 -- apps/ios/
> ```

### Verification Baseline at v1.0
- **Core Tests (`make core-test`):** 100/100 tests passing in 14 suites.
- **App Tests (`MutshabehatTests`):** 37/37 tests passing (0 failures).
- **Isolation Check (`./apps/ios/scripts/check_isolation.sh`):** Clean (`isolation ok: only apps/ios differs from origin/main`).
- **Visual Parity:** Verified on iPhone 18 Pro (Page 208/209 reading mode & controls mode) and iPad Pro 13-inch (two-page spread).

---

## Scholarly references per variant (2026-10-26)
**Latest handoff for this work (references, «المتون», reader/narrator symbols): `docs/handoff-2026-10-27-mutoon-and-symbols.md`.**

A Qiraat card can show where الشاطبية، الدرة and طيبة النشر document a variant. Code: `MushafCore/QiraatReferences.swift`,
`Sources/Qiraat/QiraatReferencesRow.swift`. Data: your own `references.json` (never committed), copied by
`make references REFERENCES_SRC=<folder>`; format in `docs/qiraat-references-format.md`; plan in `docs/plans/2026-10-26-scholarly-references.md`.
Tested (core, app unit, UI test, release guard); see the CHANGELOG entry for counts. Committed on ios/main, not pushed.
Real data (local only, git-ignored): `Generated/QiraatReferences-pilot/` (pages 1–5, hand-decoded) and `Generated/QiraatReferences-full/`
(whole Mushaf: `parse_books.py`, `match.py`, `make_review.py`; 2,236 of 3,624 usable variants have a verse). Load one with `make references REFERENCES_SRC=…`.
The «المتون» page (المزيد) reads `Generated/QiraatMutoon/mutoon.json`, built by `make mutoon` from the same parsed verses.
Its red reader/narrator symbols come from `Generated/QiraatMutoon/mutoon-symbols.json` (`make matn-symbols`): 3,693
marks in 1,358 verses, 77 checked by hand (`symbols-sample.json`), the rest matched to الوافي / الهادي by
`Generated/QiraatMutoon/sharh_symbols.py` into `symbols-all.json`, plus 300 from a second copy of the متون that pass the
same checks (`second_copy.py`, run after it). The شرح pages are downloaded from shamela.ws; see the script. Review page: `Generated/QiraatMutoon/review-symbols.html`. Format in `docs/qiraat-references-format.md`.

## Qiraat UX round (branch ios/qiraat-ux, 2026-10-10/11)

Everything is on the branch `ios/qiraat-ux` (based on `ios/memorization`). It is not merged into `ios/main`, `ios/memorization` or web `main`. Details: the top entry of `CHANGELOG.md`, the per-workstream entries in `CHANGELOG-archive.md`, results in `docs/qiraat-ux-acceptance.md`.

- **What was added:** colour key, top-bar Qiraat menu with filter chip, page summary, offline Qiraat search, usul index, side-by-side compare, word-sheet navigation and face numbers, live-sync status and report link, favourites and personal notes (in backup and restore), redesigned reader picker, English chrome (`Localizable.xcstrings`, `appLocalized`).
- **Where the code lives:** `Sources/Qiraat/` (views, `QiraatHub`, `QiraatControls`, `QiraatNotes*`, `QiraatSyncStatusView`), `Sources/Design/AppLocalized.swift`, `Sources/Reader/ReaderTopBar.swift` and `ReaderView.swift`, `Sources/Backup/*`; pure logic in `MushafCore/Sources/MushafCore/` (`QiraatWordOrder`, `QiraatPageSummary`, `QiraatSearch`, `UsulIndex`, `QiraatCompare`, `QiraatResolvedPageIndex`).
- **How to run its tests:** `swift test --package-path MushafCore`; `xcodebuild ... test -only-testing:MutshabehatTests`; UI: `QiraatFeaturesUITests`, `QiraatTopBarUITests`, `QiraatLocalizationUITests`, `QiraatSheetAccessibilityUITests`, `QiraatUITests`. Run UI tests one device at a time, never beside another build: a loaded machine makes some tests time out.
- **Test facts learned:** items inside a SwiftUI `Menu` section or submenu are exposed by label only (the identifier is dropped); labels with a substituted name carry invisible direction marks U+2066 to U+2069, so tests must strip them; with the Qiraat layer on, the page centre is a marked word, so tests tap the left margin.
- **Known timing-sensitive tests:** whole-Quran speed test, history/undo test, search time budget, and `testLegendOpensListsReaderRowsAndCloses` on iPad. If they fail in a full run, re-run them alone before treating them as broken.
- **Web database problems to fix at the source (not here):** 5 misfiled rulings (listed in the acceptance report), 2 rulings with empty `baseText`, 93 loci with several rows.
- **Open follow-ups:** a person should review the English strings (all `needs_review`); dark theme still draws raw Qiraat colours on the page; VoiceOver, device haptics and iCloud were not checked by hand. Gated items (hujjah/Shatibiyya, audio, quiz, biographies, widget, share card) were not started.

---


## Memorization module (حفظ القرآن), branch `ios/memorization` (2026-10-06)

Built, tested and committed on `ios/memorization`; **not pushed, not merged into `ios/main`** (waits for the owner).

- **What exists:** Hafs-only ayah-level memorization with four statuses and a «currently learning» flag; derived
  statistics; update by surah / ayah range / page range / juz / from the Mushaf with confirmation and undo; review
  with an interval ladder; streak, goals, progress charts, milestones; a page-status mark in the reader banner
  (weakest-link, four states); backup of all app data to an iCloud Drive folder plus JSON export/import and restore.
- **Where:** core in `MushafCore/Sources/MushafCore/Memorization` (+ `Backup`), app in `Sources/Memorization`
  and `Sources/Backup`, database `mushaf_memorization.sqlite`. Spec `docs/specs/2026-10-06-memorization-design.md`,
  plan `docs/plans/2026-10-06-memorization.md`, acceptance report `docs/memorization-acceptance.md`.
- **Run its tests:** `swift test --package-path MushafCore --filter Memorization`; `xcodebuild … -only-testing:MutshabehatTests`;
  UI tests `MemorizationUITests`, `MemorizationReaderUITests`, `MemorizationBackupUITests`, `MemorizationProgressUITests`.
  DEBUG launch arguments: `-memorization-seed demo|empty|complete`, `-open-memorization`, `-backup-folder none|temp`.
- **Open items:** real iCloud Drive behaviour and real-device haptics are not verified; the full `make test-ipad` was
  not re-run after the last fixes; five Reader/Qiraat UI tests fail on `ios/main` itself (pre-existing).

## Known failing UI test (2026-11-09)

`QiraatFeaturesUITests.testReaderPickerOpensAsSheetSearchNarrowsAndSingleTapSelects` fails at «Settings view must remain presented after picker dismissal». It fails the same way on `033a3f65` (before the 2026-11 audit work), so it is not caused by it. By hand on the iPhone 18 Pro Max simulator (iOS 27.2) without the search step: choosing a reader closes the picker, the reader's filter chip changes and the Settings sheet stays open. The search path (typing Arabic) could not be driven by hand. Likely an iOS 27 accessibility-tree quirk after a nested sheet closes; needs a look with Accessibility Inspector.

## Start here

1. Read `AGENTS.md`, then the repository-root `HANDOFF.md` and `PROJECT_MASTER.md`, then `CLAUDE.md`.
2. Work only under `apps/ios/` on `ios/main` or a short-lived `ios/<topic>` branch.
3. Do not merge iOS work into web branch `main`, do not push without the user's permission, and do
   not modify authoritative Qur'an or Qiraat source data to make UI/search features work.
4. Add a dated entry to `CHANGELOG.md` for every code or documentation change.

## Current state (iOS v1.0 Release Features)

The native app currently includes:

- **Mushaf 1441 Reader & Geometry (Full Screen & Stretched):**
  - Page-accurate Mushaf 1441 rendering for all 604 pages with authentic QCF page fonts (`p1...p604.woff2`).
  - Single-slot top header (`ReaderTopBar.swift`): reading mode header (Surah name in authentic King Fahd font, Hizb & Juz) and controls top banner (search, bookmarks, mutshabehat, settings, index button) share the exact same 52pt slot. Tapping smoothly overlays in place without jumping.
  - Non-overlapping stretched Mushaf page: window coordinate mapping via `view.convert(CGPoint.zero, to: nil)` eliminates double safe area insets, anchoring `pageView` directly below the 52pt top header with zero dead gap.
  - Proportional vertical line spacing expansion across all 15 Quranic lines via `PageLayout` (over +50% inter-line breathing room).
  - Prominent bottom page numbers: placed strictly outside and below the page paper in 22pt bold system font (odd on right, even on left).
  - Realistic book spine curvature, specular cylindrical highlight sheen, spine fold line, and paper rim depth (`drawBookSpineAndPageEdges`).
  - Five Mushaf appearances: automatic, light, dark, white page, black page.
- **Illuminated Islamic Surah Banner & Basmalah Typography:**
  - Classical Ottoman/Mamluk manuscript illumination parity (`drawSurahHeader`).
  - Right roundel: Surah number in Arabic-Indic digits without caption text.
  - Left roundel: total Ayah count in Arabic-Indic digits without caption text.
  - Central cartouche: vertically and horizontally centered Surah title in King Fahd Complex calligraphy (`KFGQPCUthmanicScriptHAFS`).
  - Authentic Madinah Mushaf QCF Page 1 Basmalah glyphs (`["ﱁ", "ﱂ", "ﱃ", "ﱄ"]`) matching physical print 100%.
- **Quran Reading, Khatma Engine & Cloud Sync:**
  - Screen always awake (`isIdleTimerDisabled`) while reading with Settings toggle.
  - Quran bookmarking system: long-press on ayah end marker/word (0.45s with haptics) to bookmark ayah or page; dedicated `BookmarksView`.
  - Reading progress & 30s dwell tracking: dwell ticks every 1.0s and credits ayahs proportionally based on dwell duration.
  - Reading statistics dashboard (`ReadingStatisticsView`): circular activity ring, lifetime cumulative reading time (hours & minutes), daily reading history, 7-day streak tracker, remaining verses per Surah.
  - Cumulative lifetime Ayahs read counter (`lifetimeReadAyahsCount()`).
  - Manual reading sessions (`AddReadingSessionView`): log sessions by full Surah or Ayah range, date/time, duration pills, and recitation from memory toggle.
  - Swipe-to-complete Surahs in Khatma: drag right on any Surah card in `ReadingStatisticsView` (or via context menu) to instantly mark the Surah as 100% completed in the active Khatma, with emerald feedback, haptic confirmation, and spring physics. Dragging again unmarks it cleanly.
  - Automatic Khatma completion & restart: detects 100% read ayahs, presents celebration modal, increments lifetime counter, auto-starts Khatma #N.
  - **Bidirectional iPhone-iPad Reading Sync (`ICloudDatabaseSyncService.swift`):**
    - Seamlessly syncs `mushaf_reading.sqlite` (`reading.sqlite` in `Mushaf_Qiraat/`).
    - Additive database merge (`mergeDatabase(from:)`) unifies bookmarks, aggregates reading days taking maximum seconds/pages/ayahs, reconciles completed Khatmas (e.g. marking Khatma #N as completed on both devices and advancing active Khatmas), and performs union of read ayahs so neither device loses progress.
    - Automatic push to iCloud on Khatma completion, manual session additions, and debounced dwell reading.
    - Automatic pull and merge on launch, app resume, and when entering statistics/sync screens.
    - Integrated status and manual trigger in `ICloudSyncSettingsView`.
- Qiraat colouring, reader/narrator filtering, and detailed variant sheets.
- KFGQPC Uthmanic Script HAFS for changed Qiraat words and Mutshabehat Arabic content.
- Native Qur'an smart search with exact, smart, broad, phrase, alias and fuzzy matching.
- Advanced Qur'an Search Engine & Interactive Guide (Web & Screenshot Parity):
  - Comprehensive metadata covering all 114 Surahs (revelation orders, classification, ayah counts), 15 Sajdah verses (with 4 'Aza'im obligatory verses), and Muqatta'at letter sequences.
  - Full morphology lexicon with Arabic roots, lemmas, POS tags, and Uthmanic orthography aliases (`يادم`).
  - AST-based query lexer & parser supporting boolean logic (`و`, `أو`, binary `وليس`), fields (`رقم_السورة`, `رقم_الآية`, `نوع_السورة`, `سجدة`, `نوع_السجدة`, `ك_آ`, `ح_آ`, `آ_س`, `ج_آ`), ranges `[min الى max]`, partial diacritics `آية_:`, root and lemma derivatives (`>`, `>>`, `><`), word properties `{root,pos}`, exact phrases, and wildcards `*`.
  - SQLite query evaluation engine against `mushaf.sqlite` with thread-safe handles, composite diacritic replacement, and query ranking.
  - Interactive `AdvancedSearchGuideView` with all 8 tutorial cards and 23 query example cards from reference screenshots (`media_1790925947798.png` – `media_1790926039411.png`) with warm linen query capsules and adaptive dark mode.
  - Integrated into both Reader search (`AyahSearchView`) and Mutshabehat authoring search (`MutshabehatQuranSearchView`).
- Full-screen Mutshabehat module with personal & automated groups, semantic colour categories and flip cards.
- Complete Mutshabehat group creation & editing (Web parity):
  - Group creation and editing sheet (`MutshabehatGroupEditorView`) with title, 10 suggested swatches + custom ColorPicker, switches for Favorite, Completed, and Status (draft/published/locked).
  - Multi-verse Qur'an search and addition directly from `MushafLibrary.searchAyaat` (`MutshabehatQuranSearchView`).
  - Native Arabic diff & auto-coloring tool with live diff preview (`AutoColorPickerView`, `ArabicDiffAlgorithm`).
  - Interactive word painter (`WordLinkerView`) with semantic brushes (عادي، مختلف، متشابه، خاص، محذوف، زائد) and automatic contiguous-token consolidation.
  - Full local SQLite persistence (`MutshabehatDatabase`) with atomic transactional CRUD and foreign-key cascade.
- Fixed reader geometry: showing/hiding the top chrome overlays the page and does not move it.
- Five Mushaf appearances: automatic, light, dark, white page and black page.
- Mushaf Reading Experience Upgrade:
  - **Screen Always Awake:** lifecycle-aware `isIdleTimerDisabled` keeping screen on while reading and restoring auto-lock on background/inactivity; configurable toggle in Settings.
  - **Illuminated Islamic Surah Banner:** classical Ottoman/Mamluk manuscript illumination parity matching user reference (`media_1790935697488.png`). Sliced into 3:1 aspect ratio wings and horizontal bridging borders, dynamically scaling across device sizes. Right roundel displays Surah number in Arabic-Indic digits with «سُورَة» caption; left roundel displays total Ayahs in Arabic-Indic digits with «آيَاتُهَا» caption; central cartouche displays canonical vowelled Surah title in King Fahd Complex calligraphy (`KFGQPCUthmanicScriptHAFS`) plus revelation classification subtitle («مَدَنِيَّة» / «مَكِّيَّة»). Adaptive dark gold leaf in dark mode and walnut brown in light mode, with resilient vector fallback.
  - **Quran Bookmarking System:** long-press on ayah end marker/word (0.45s with haptics) to bookmark ayah or page; dedicated `BookmarksView` with search, filter, and jump; illuminated silk ribbon and golden ayah emblem indicators.
  - **Reading Progress System & 30s Proportional Dwell:** dwell-based tracking with 30-second full page completion target. Dwell ticks every 1.0s and credits ayahs proportionally based on time stayed on page (`targetCount = Int(Double(totalAyahs) * min(1.0, elapsed / 30.0))`, e.g. 12s on 6 ayahs = 2 ayahs). Dwell flushes automatically on page navigation and app backgrounding. Surah progress supports "المتبقي" (Remaining) filter in `IndexSheet` and `ReadingStatisticsView`.
  - **Apple-Grade Reading Progress Dashboard:** circular activity ring (pages/percent), 3-card scorecard (Total Pages 604, Remaining Pages, Completed Khatmas), Continue Reading hero banner, 7-Day Weekly Streak tracker with checkmark badges, and Surah Khatma search and filter section.
  - **Manual Reading Sessions Modal:** Apple HIG form modal (`AddReadingSessionView`) allowing users to log reading sessions by Ayah or Page range, select date/time, pick duration pills, toggle recitation from memory, and immediately update streaks and Khatma progress.
  - **Daily Reading Streaks:** local timezone calendar day tracking for Current Streak, Longest Streak, and Total Reading Days.
  - **Automatic Khatma Completion & Restart:** detects 100% read ayahs, presents illuminated celebration dialog, increments lifetime khatma counter, and auto-starts Khatma #N at 0% while preserving bookmarks and history.
  - **iPad View Optimization & Bounded Paper Limits:**
    - Height calculation applies safe margins (`topInset` at least 68pt, `bottomInset` at least 46pt), preventing `ReaderTopBar` (~56pt) from ever overlapping the Mushaf page.
    - Vertical stretching disabled on iPad to maintain the canonical Madinah 1441 print aspect ratio.
    - `surahLabel` and `sectionLabel` frames are bounded strictly to `paperFrame.minX ... paperFrame.maxX`, preventing metadata spillover into desk margins.
    - `pageNumberLabel` is constrained beneath the page (`paperFrame.minX ... paperFrame.maxX` at `paperFrame.maxY + 4`) and forced `isHidden = false` on iPad so bottom page numbers are always clearly visible.
    - Subtle paper border, drop shadow, and corner radiuses.
  - **Realistic Book Spine & Page Curvature:**
    - Custom CoreGraphics `drawBookSpineAndPageEdges` in `MushafPageView` simulates a physical open book: spine gutter gradient shadow, specular cylindrical highlight sheen reflecting light across the turning page curve, crisp spine fold line, top/bottom vignette depth gradients, and subtle outer edge paper rim depth.
    - Outer corners selectively rounded while inner spine corners meet seamlessly at the center fold.
  - **Mutshabehat Magazine View:**
    - Editorial magazine layout with dynamic card sizing (`.hero`, `.tall`, `.compact`) partitioned in alternating single and paired blocks.
    - 12-color rich editorial jewel and earth tone palette (`MutshabehatMagazineTheme`) deterministically mapped by group ID hash.
    - Interactive spring expansion (`.snappy`) for both personal and automated cards, inline `ArabicDiffView` previews, ayah tags, and quick actions.
  - **Smart Search Arabic Localization:**
    - `AdvancedSearchGuideView` provides full Arabic titles and instructional descriptions for all 8 tutorials and 23 query cards when app language is Arabic (`app:language:v1`).
    - Localized section headers and `AyahSearchView` mode sub-captions for `smart`, `exact`, and `broad` search modes.
  - **iCloud Database Synchronization (`Mushaf_Qiraat`):**
    - Production database running in Colima Docker on the Mac Mini (`mutshabehat-db`) is the authoritative source of truth.
    - Python pipeline (`sync_colima_to_icloud.py` and webapp wrapper `npm run sync:icloud`) extracts the live database directly from Colima and compiles separate files:
      - `mutshabehat.sqlite` & `mutshabehat.json` (251 groups, 943 verses, 3054 parts, automated groups, annotations)
      - `database_backup.sql` (100.6 MB) & `database_dump.dump` (13.5 MB) (Full PostgreSQL disaster recovery backups)
       - `qiraat.sqlite` & `qiraat.qiraatdata` (Ten Qira'at catalog + 604 page overlays, 3,820 variants, 12,506 rulings)
      - `mushaf.sqlite` (Madinah 1441 page layout and search data)
      - `manifest.json` (Entity counts, timestamps, SHA-256 hashes, source: `colima://mutshabehat-db`)
    - Webapp integration in `~/Projects/mutshabehat-v2`:
      - `npm run sync:icloud`: Exports latest database from Colima to `Mushaf_Qiraat`.
      - `npm run sync:icloud:import`: Two-way import from `Mushaf_Qiraat/mutshabehat.json` back into Colima PostgreSQL.
    - Files written atomically via chunk streaming (`safe_copy`) to `~/Library/Mobile Documents/com~apple~CloudDocs/Mushaf_Qiraat/`.
    - Native `ICloudDatabaseSyncService.swift` on iPhone and iPad auto-discovers `Mushaf_Qiraat`, validates SQLite integrity, and performs hot-reload without app restart.
    - User reading progress (`reading_progress.sqlite` — bookmarks, khatmas, streaks) remains isolated and protected from overwrites.
    - Settings features dedicated «مزامنة السحابة (iCloud Sync)» screen (`ICloudSyncSettingsView.swift`) with live status badge, "Sync Now", "Fetch from Web", and auto-sync toggle.
- Debug-only Qiraat and Mutshabehat database import/export through Apple's Files picker, including
  iCloud Drive locations selected by the user.
- Arabic and English app menus using an Arabic-source String Catalog and a persisted in-app language
  selector. Qur'an content remains authoritative Arabic and keeps RTL rendering.

## Latest Settings implementation

Settings now contains organized sections:

- `Quran Reading & Khatma` / `قراءة القرآن والختمة`:
  - `Reading Statistics & Khatma` (`ReadingStatisticsView`)
  - `Bookmarks` (`BookmarksView`)
  - `Keep Screen Awake` toggle (`keepScreenAwake`, default true)
- `Ten Qira'at` / `القراءات العشر`: Qira'at toggle and reader/narrator picker.
- `Cloud Synchronization` / `مزامنة السحابة`:
  - `iCloud Sync (Mushaf_Qiraat)` (`ICloudSyncSettingsView.swift`) with connection dot, last sync time, database file metrics, manual sync, and direct web fallback.
- `Preferences` / `التفضيلات`:
  - `Appearance` / `المظهر`: all five themes.
  - `Language` / `اللغة`: Arabic and English, stored under `app:language:v1`.
- `Databases` / `قواعد البيانات`: Debug builds only; contains Qiraat and Mutshabehat import/export.

The language preference is applied from `ReaderView` using SwiftUI's `locale` and
`layoutDirection` environments. Arabic uses RTL and English uses LTR. Quranic text fields, QCF page
layout and Arabic difference content retain their own RTL treatment where required.

## Developer review editor

### State & capabilities
- **Developer-only entry:** Settings → المطور → «محرر القراءات» (accessibility identifier `open-review-editor`), available in DEBUG builds only. Completely compiled out of Release builds (`#if DEBUG`).
- **Live write access (owner decision, 2026-10-05):** The developer editor in the DEBUG iOS app may WRITE to the live database through the web review API (`/api/mushaf-1441/qiraat-review`). This is the sole exception to the read-only stance the app otherwise keeps toward the web backend; Release builds never contain it. All writes use the web review API RPCs and enforce identical validation, rules (D8, wasl/waqf, narrator duplication, version conflicts), edit logging, and per-install device ID.
- **Workflow:** Tap a Mushaf word → bottom sheet with steps:
  1. **١ الأوجه:** view recorded faces with status chips, approve/flag/delete/restore actions, learned suggestion cards, copy face.
  2. **٢ المراجع:** nquran and الشامل reference groups with reconciliation badges (matched, recorded unreviewed, partial, missing, unresolved).
  3. **٣ التحرير:** farsh or usul editing, category selector, reader/narrator matrix with presets and per-narrator wajh/adaa/notes.
  - Sticky «حفظ واعتماد / اعتماد» button saves dirty edits and advances to the next unreviewed word.
- **Advanced tools:** Hamzah and Imalah structured builders, learned suggestions with farsh clash guards and debounce, same-word copy with preview confirmation, apply to all occurrences (`bulkApply`), transaction history sheet with undo (`ReviewHistoryView`), and an iPad side-by-side layout (regular width).
- **Reference data:** nquran (14 MB) and الشامل reference data bundled strictly in Debug builds (`make review-data`, outputs to `Generated/Review/reference`).

### Code layout
- **Pure engine (`MushafCore/Sources/MushafCore/Review/`):** review models, API client, draft rules, serial save queue, reference data loaders, nquran and الشامل matchers, reconciliation badges, apply plans. Ported directly from web TypeScript and proven equal via golden tests (`make review-golden` runs the web's own TypeScript over real data; requires `node_modules`).
- **UI layer (`Sources/ReviewEditor/`):** DEBUG-only SwiftUI and UIKit views (`ReviewEditorEntry`, `ReviewPageScreen`, `ReviewPageCanvas`, `ReviewWordSheet`, `ReviewStore`, builders, history, suggestions, copy/bulk views).
- **Endpoint isolation:** API endpoint strings live strictly in the DEBUG-only `Sources/ReviewEditor/ReviewEndpoint.swift` so the Release binary carries none.

### How to run tests
- **Core tests:** `make core-test` (runs Swift Testing across `MushafCore`, including all review models, API client, draft, matching, and golden parity suites; requires `review-data` and `review-golden`).
- **App unit tests:** `xcodebuild test ... -only-testing:MutshabehatTests` (runs unit tests including `ReviewHistoryTests`, `ReviewBulkTests`, `ReviewEditorTests`).
- **UI tests with stub:** `MutshabehatUITests` runs against an in-memory fake server using the `-review-stub` launch argument (e.g. `ReviewEditorUITests`).
- **iPad UI tests:** `make test-ipad` runs UI tests on the iPad Pro 13-inch simulator.
- **Release guard:** `make release-guard` builds a Release configuration and runs `scripts/release_guard.py` to verify that no review symbols (`qiraat-review`, `ReviewStore`, `ReviewEditorEntry`) or directories (`ReviewReference`) leak into the Release binary or bundle. (Also tested in `make test` via `scripts/test_release_guard.py`).

### Test suite notes & known environment facts
- **Four older UI tests in other classes fail on a clean `ios/main` too:** These failures are pre-existing and unrelated to the review editor.
- **Search-budget core test:** The search-budget core test can miss its 350 ms budget under heavy machine load; rerun serially if needed.

### Open items & verification status
- **Real API / database verification:** The editor has only run against the in-memory stub (`-review-stub` launch argument) and unit/UI tests; it has NOT been exercised against the real API or database.
- **Live end-to-end check:** Requires the owner's explicit go-ahead on a single page with undo before writing to the live database.
- **On-device installation:** Running `make device` to install on the owner's iPhone is for the owner to perform (requires personal team signing).

## Important files

| Area | Files |
|---|---|
| Reader and Settings | `Sources/Reader/ReaderView.swift`, `ReaderTopBar.swift` |
| Reading & Khatma Engine | `Sources/Reading/ReadingTracker.swift`, `QuranReadingDatabase.swift`, `QuranReadingModels.swift` |
| Reading UI & Banners | `Sources/Reading/BookmarksView.swift`, `ReadingStatisticsView.swift`, `KhatmaCelebrationView.swift`, `Sources/Reader/MushafPageView.swift`, `PageController.swift`, `MushafPager.swift` |
| App language | `Sources/Reader/AppLanguage.swift`, `Sources/Localizable.xcstrings` |
| Themes | `Sources/Reader/MushafAppearance.swift`, `MushafPageView.swift`, `PageController.swift` |
| Database transfer | `Sources/Reader/DeveloperDataTransfer.swift`, `Sources/Mutshabehat/MutshabehatDatabase.swift` |
| Search | `Sources/Reader/AyahSearchView.swift`, `MushafCore/Sources/MushafCore/QuranSearch.swift` |
| Qiraat UI | `Sources/Qiraat/QiraatReaderPicker.swift`, `QiraatSheet.swift`, `QiraatControls.swift` |
| Review editor engine | `MushafCore/Sources/MushafCore/Review/` |
| Review editor UI & endpoints | `Sources/ReviewEditor/` |
| Mutshabehat UI | `Sources/Mutshabehat/MutshabehatView.swift`, `ArabicDiffView.swift` |
| Mutshabehat Editor & Tools | `Sources/Mutshabehat/MutshabehatGroupEditorView.swift`, `AutoColorPickerView.swift`, `WordLinkerView.swift`, `MutshabehatQuranSearchView.swift` |
| Mutshabehat Algorithms & Models | `Sources/Mutshabehat/ArabicDiffAlgorithm.swift`, `MutshabehatModels.swift`, `MutshabehatDatabase.swift` |
| Project generation | `project.yml` |
| Unit and UI coverage | `Tests/ReadingTests.swift`, `Tests/MutshabehatTests.swift`, `UITests/ReaderUITests.swift`, `UITests/QiraatUITests.swift` |

## Verification completed

- `make project`: succeeds cleanly (`xcodegen generate --quiet`).
- Xcode regular application build: succeeds with `** BUILD SUCCEEDED **`.
- Unit test suite (`MutshabehatTests`): all 37 tests pass with 0 failures on simulator:
  - 26 `ReadingTests` (bookmarks CRUD & duplicate prevention, dwell time, streak calendar rules, Surah %, Khatma completion & restart, screen awake, page 8 Qira'at rulings parity, iCloud sync manifest and folder discovery, authentic Hafs font loading, next unread ayah and page resume navigation, full surah manual sessions, cumulative read ayahs accumulation, reading duration tracking and daily accumulation).
  - 11 `MutshabehatTests` (diff algorithm, normalization, auto-coloring, database operations).
- Core test suite (`make core-test` / `MushafCoreTests`): all 100 tests in 14 suites pass (including all 23 reference advanced search query test cases).
- Data test suite (`make data-test`): all 41 Python validation tests pass.
- Repository isolation check (`scripts/check_isolation.sh`): passes (`isolation ok: only apps/ios differs from origin/main`).
- String Catalog verification: zero untranslated English entries in both catalogs.
- `git diff --check`: clean.

## Verification blockers in this environment

- Running the full UI test target (`MutshabehatUITests`) through Xcode requires a developer signing team for the test runner bundle. (Unit tests run and pass under `MutshabehatTests`).

## Recommended next-agent checks

1. Open the generated project with `make open` and select the user's Development Team for the app and
   `MutshabehatUITests` target if the user wants simulator/device UI tests.
2. Run the Settings UI tests, especially:
   - themes are reachable through `open-theme-settings`;
   - languages are reachable through `open-language-settings`;
   - selecting `language-en` changes the title to `Language` without changing Mushaf geometry;
   - database actions are reachable through `open-database-settings` in Debug builds.
3. Verify Arabic and English on iPhone and iPad, including Settings, search, index, Qiraat reader
   picker/detail sheet and Mutshabehat. Quran verses and reader names must not be transliterated.
4. Confirm theme changes while a Mushaf page is already visible, particularly pure white and pure
   black pages.
5. Before committing, run `make test` when signing/sandbox configuration permits, then inspect
   `git status` carefully because many changes belong to the continuing user-requested feature set.

## Safety and release notes

- Database import/export remains compiled out of Release builds by `#if DEBUG`.
- Imports validate data before replacing the active copy and retain rollback behaviour. Do not weaken
  those checks merely to accept a file.
- The font and generated databases under `Generated/` are intentionally uncommitted/licence-sensitive.
- Do not commit credentials, `Config.xcconfig`, `Signing.xcconfig`, generated databases or fonts.
- Do not push or sign in to Apple/GitHub/Vercel without explicit user approval.

### Developer review editor: after the final review
- `MushafCore/Review/*` and its tests are wrapped in `#if DEBUG` (Xcode builds the local package in the app's configuration, so Debug has it and Release does not). `swift test` and `swift test -c release --filter PerformanceTests` both work.
- Two-word faces: arm «ربط بالكلمة التالية» (page action bar), tap the next word, then «وجه جديد».
- Deferred minors: see the last bullet of the "Final review fixes" entry in CHANGELOG.md.
- Not exercised: the real API/database (stub and tests only). A live check needs the owner's go-ahead (one page, with undo).

