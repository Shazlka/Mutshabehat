# Qiraat static PWA — Firebase Spark Hosting target

This is a second **build target of the existing Mutshabehat repository**, not a second Quran data model. It reuses the existing Mushaf1441Viewer, page fixtures, Qiraat engine, navigation, five appearances, Quran search, memorization and reading screens. The existing Next.js production build remains unchanged as a rollout fallback.

## Build and preview

Use Node 22 and the native app's generated, authoritative font & mutoon assets, from the `qiraat/base` checkout:

```sh
npm ci
QIRAAT_FONT_DIR="$HOME/Projects/qiraat-base/apps/ios/Generated/Fonts" \
QIRAAT_MUTOON_FILE="$HOME/Projects/qiraat-base/apps/ios/Generated/QiraatMutoon/mutoon.json" \
QIRAAT_QIRAAT_DIR="$HOME/Projects/qiraat-base/apps/ios/Generated/Qiraat" \
npm run build:pwa
node pwa/preview-server.mjs
```

Open `http://127.0.0.1:4179/mushaf-1441/`. Run `npx playwright install chromium` once, then `node pwa/smoke.mjs` to verify the emitted app actually renders; set `PWA_URL` to the Firebase preview origin to smoke-test the deployment. `pwa/dist` contains the generated app, all 604 QCF fonts, and immutable data bundles. It must not be committed. The manifest starts directly at the Mushaf, installs with the native icon, and uses safe-area insets. Only shell and public resources are cached; visiting pages once makes their assets eligible for offline reuse, subject to browser storage eviction. It does not promise all 604 pages are downloaded automatically.

## Firebase migration (free Hosting)

The chosen project is `qiraat-mobile-sync`, default site `qiraat-mobile-sync.web.app`. Do not enable Firebase App Hosting / Blaze, change Firestore rules, reset user progress, or modify the existing Vercel site. The repo has existing SSR/server routes; they are not deployable with static Hosting and must be ported individually.

Before deploying: reauthenticate the Firebase CLI, verify project/site and its existing content, test this build on iPhone using an isolated preview channel, and only then deploy the production Hosting site. Hosting-only deployment does not modify Firestore:

```sh
npx -y firebase-tools@latest login --reauth
npx -y firebase-tools@latest hosting:sites:list --project qiraat-mobile-sync
FIREBASE_HOSTING_UPLOAD_CONCURRENCY=12 npx -y firebase-tools@latest hosting:channel:deploy qiraat-pwa-preview --project qiraat-mobile-sync --expires 7d
# Only after preview acceptance:
npx -y firebase-tools@latest deploy --only hosting --project qiraat-mobile-sync
```

On iPhone: open the Firebase URL in Safari → Share → Add to Home Screen (Open as Web App, if offered). Note that web storage on the Firebase origin is separate from Vercel.

## Boundaries of this first migration

- Read bundled Quran/Qiraat and native mutoon snapshots, not personal database data or live editor changes. The static adapter does not make requests to Vercel.
- Notes/highlights/bookmarks saved to this browser only. Reading and memorization retain the existing IndexedDB storage. No existing iOS, Android, Vercel or Firebase user progress is imported or overwritten.
- Next: Firebase email authentication and the existing iOS/Android checkpoint/delta protocol must be ported and verified with conflict-safe sync against an isolated test UID. Do not deploy permissive rules or expose server autologin credentials.
- Live Mutshabehat groups, editing/review endpoints, recitation recognition, complete iOS screen parity and device testing are outstanding. They must be ported rather than hidden behind a false success state.
