# Qiraat Android app: rules for every agent and person

Read this file before touching anything under `apps/android`.

## 1. Branch, Base APK, and Delivery Workflow (user decision, 2026-12-03)

- Active mobile sync work lives on `ios/firebase-delta-sync` (base tag `firebase-delta-sync-base`) in
  `~/Projects/qiraat-ios`. Never merge into `main`.
- **Always build APKs from `~/Downloads/Qiraat-v13-Firebase-Performance.apk`** (or its successor in `dist/`),
  using `scripts/patch_approved_apk.py` (`classes12.dex` upgrade mode). Never revert to older pre-v13 APKs.
- **Pass `-PQIRAAT_FIREBASE_API_KEY` to Gradle** when assembling (`BuildConfig.QIRAAT_FIREBASE_API_KEY`
  is inlined into `classes12.dex`; keep the runtime reflection fallback in `FirebaseV13Bridge.kt`). Read the
  local key from `apps/ios/Config.xcconfig` and never commit keys to git.
- **On every Android code modification or bug fix:** run `./gradlew testDebugUnitTest`, rebuild the patched
  APK to `~/Downloads/Qiraat-v14-Firebase-DeltaSync.apk` and `apps/android/dist/`, deploy to connected
  devices (`adb install -r -d`) and verify `QiraatSync` logs, then commit (author `Shazlka <amr.eshazly@gmail.com>`)
  and push to `origin/ios/firebase-delta-sync`. Use the `qiraat-mobile-release` skill for exact commands.

## 2. Cloud Sync SQLite Invariants

- **Never use `INSERT OR REPLACE`** in `SnapshotIO.kt` incremental sync (`minSdk = 26` supports SQLite 3.19+,
  so use `UPDATE` then `INSERT` on 0 rows updated — never `ON CONFLICT DO UPDATE` — and assert pre-commit row counts).
- Keep canonical sorted RFC 8259 SHA-256 delta hashing (`ProgressDeltaCodec`) aligned with iOS (`CloudProgress.swift`).
