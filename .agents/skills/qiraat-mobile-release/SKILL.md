---
name: qiraat-mobile-release
description: >-
  Build, test, deploy to connected iPhone and Android devices, update Xcode local DerivedData, and commit/push
  Qiraat mobile changes on `ios/firebase-delta-sync`. Use after any iOS or Android code fix or release build.
---

# Qiraat Mobile Release, Xcode Sync & Device Deploy

Run this workflow from `~/Projects/qiraat-ios` (`ios/firebase-delta-sync`) whenever modifying iOS or Android code.

## 1. Pre-flight Workspace & Config Check

1. Confirm `~/Projects/qiraat-ios` is on `ios/firebase-delta-sync`. Never work exclusively in an un-synced worktree.
2. Confirm `apps/ios/Config.xcconfig` (gitignored) contains `QIRAAT_FIREBASE_API_KEY` and `apps/ios/Base.xcconfig` includes `Config.xcconfig`.
3. Read the local Firebase key into a shell variable (never print or commit it):
   ```bash
   FIREBASE_KEY=$(awk -F'= *' '/^QIRAAT_FIREBASE_API_KEY/{print $2}' apps/ios/Config.xcconfig)
   ```

## 2. iOS Verification, Xcode Sync & Device Deploy

1. Regenerate the Xcode project so source lists match disk:
   ```bash
   cd apps/ios && xcodegen generate --quiet
   ```
2. Run unit tests (and relevant UI tests on simulator only, never physical devices):
   ```bash
   xcodebuild -project Mutshabehat.xcodeproj -scheme Mutshabehat \
     -destination 'platform=iOS Simulator,name=iPhone 18 Pro Max' \
     -derivedDataPath DerivedData -collect-test-diagnostics never \
     -only-testing:MutshabehatTests test
   ```
3. Update Xcode's active `DerivedData` (`~/Library/Developer/Xcode/DerivedData/Mutshabehat-cwkmcilmrtvkwigtqiokifgehzyk`)
   for **both** `Debug` and `Release`, confirm `QiraatFirebaseAPIKey` is bundled, and run `release_guard.py`:
   ```bash
   DD="$HOME/Library/Developer/Xcode/DerivedData/Mutshabehat-cwkmcilmrtvkwigtqiokifgehzyk"
   for CFG in Debug Release; do
     xcodebuild -project Mutshabehat.xcodeproj -scheme Mutshabehat -configuration "$CFG" \
       -destination 'generic/platform=iOS' -derivedDataPath "$DD" build
   done
   plutil -p "$DD/Build/Products/Release-iphoneos/Mutshabehat.app/Info.plist" | grep QiraatFirebaseAPIKey
   python3 scripts/release_guard.py "$DD/Build/Products/Release-iphoneos/Mutshabehat.app"
   ```
4. If an iPhone is connected (`xcrun devicectl list devices`), deploy the `Release` app:
   ```bash
   xcrun devicectl device install app --device <DEVICE_ID> "$DD/Build/Products/Release-iphoneos/Mutshabehat.app"
   ```
5. Restore `apps/ios/Sources/Localizable.xcstrings` if `xcodebuild` dirtied it unintentionally.

## 3. Android Verification, Patched APK & Device Deploy

1. Run unit tests and assemble with `-PQIRAAT_FIREBASE_API_KEY`:
   ```bash
   cd apps/android
   ./gradlew testDebugUnitTest assembleDebug -PQIRAAT_FIREBASE_API_KEY="$FIREBASE_KEY"
   ```
2. Patch the v13 Firebase base APK (never pre-v13 APKs) and copy to `dist/`:
   ```bash
   python3 scripts/patch_approved_apk.py \
     --base ~/Downloads/Qiraat-v13-Firebase-Performance.apk \
     --output ~/Downloads/Qiraat-v14-Firebase-DeltaSync.apk
   cp ~/Downloads/Qiraat-v14-Firebase-DeltaSync.apk dist/Qiraat-v14-Firebase-DeltaSync.apk
   ```
3. If an Android device is connected via `adb`, install and verify zero `QiraatSync` errors:
   ```bash
   adb install -r -d ~/Downloads/Qiraat-v14-Firebase-DeltaSync.apk
   adb logcat -d -s QiraatSync AndroidRuntime | tail -n 30
   ```

## 4. Commit & Push

1. Verify `git status` shows no secrets (`Config.xcconfig`, `Signing.xcconfig` must remain ignored).
2. Commit with `--author="Shazlka <amr.eshazly@gmail.com>"` and push `origin ios/firebase-delta-sync` (and tag `firebase-delta-sync-base` when saving a new base). Sync any detached secondary worktree (`qiraat-ios-firebase`) if present.
