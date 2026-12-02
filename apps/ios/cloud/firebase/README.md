# Firebase mobile sync

Firebase sync is enabled when the mobile build receives the registered client API key through `QIRAAT_FIREBASE_API_KEY`. Pass it as an Android Gradle property or place it in the local iOS build configuration. Both apps use the `qiraat-mobile-sync` project and store Khatma and memorization under the signed-in Firebase UID.

`firestore.rules` restricts progress reads and writes to the owner and checks the document shape. Publish it to the intended Firebase project before enabling clients.

`export-neon-progress.sql` exports the two datasets for one Neon subject in a read-only transaction. Confirm the subject and destination Firebase identity independently. Keep exports and account mappings private.

`migrate-neon-progress.mjs` validates snapshots and stages their chunks using Firebase Admin credentials. Review the dry-run output before applying. The importer rejects conflicting destination history. Reconcile existing progress before replacing a published manifest.
