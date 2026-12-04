package com.shazlka.qiraat.cloud

import android.net.Uri
import com.shazlka.qiraat.BuildConfig
import com.shazlka.qiraat.memorization.MemorizationStore
import com.shazlka.qiraat.memorization.SQLiteMemorizationDatabase
import com.shazlka.qiraat.reader.ReaderViewModel
import com.shazlka.qiraat.reading.QuranReadingDatabase
import com.shazlka.qiraat.reading.ReadingTracker
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import kotlin.coroutines.Continuation

/**
 * Guards every class, field, and method name accessed via reflection by [SyncEngine], [LiveSync],
 * [FirebaseV13Bridge], and [NativeSignIn] so speed/modularization refactors cannot silently break
 * runtime sync or the `classes12.dex` patched-APK contract.
 *
 * Note on source build vs. patched v13 base APK:
 * In the source build, `MainActivity` wires `CloudAccount` directly via `LiveSync.withSourceSync(...)`.
 * The extra public getters/overloads (`getOrigin`, `getIssuer`, `getClientId`, public `needsSetup`,
 * 5-arg `save`, public 3-arg `snapshot`, public 1-arg `accessToken(Continuation)`, and optional
 * `Session.getEmail`/`getName`) exist on the compiled v13 base APK's `CloudAccount`, while the source
 * `CloudAccount` exposes the core contract verified below (plus private backing fields `origin`,
 * `issuer`, `clientId`, private `needsSetup()`, and 3-arg `save`).
 */
class SyncReflectionContractTest {

    private fun findMethod(clazz: Class<*>, name: String, paramCount: Int): Method? =
        clazz.methods.firstOrNull { it.name == name && it.parameterTypes.size == paramCount }
            ?: clazz.declaredMethods.firstOrNull { it.name == name && it.parameterTypes.size == paramCount }

    @Test
    fun readerViewModelReflectionContract() {
        val vm = ReaderViewModel::class.java

        // SyncEngine.stamp / restore & LiveSync.waitUntilReady
        val getReadingDb = vm.getMethod("getReadingDb")
        assertEquals(QuranReadingDatabase::class.java, getReadingDb.returnType)

        val getMemorizationDb = vm.getMethod("getMemorizationDb")
        assertEquals(SQLiteMemorizationDatabase::class.java, getMemorizationDb.returnType)

        // SyncEngine.restore
        val getReadingTracker = vm.getMethod("getReadingTracker")
        assertEquals(ReadingTracker::class.java, getReadingTracker.returnType)

        val getMemorizationStore = vm.getMethod("getMemorizationStore")
        assertEquals(MemorizationStore::class.java, getMemorizationStore.returnType)

        // SyncEngine.restore optionalCall
        val refreshBookmarkState = vm.getMethod("refreshBookmarkState")
        assertEquals(0, refreshBookmarkState.parameterTypes.size)
    }

    @Test
    fun progressDatabaseReflectionContract() {
        for (dbClass in listOf(QuranReadingDatabase::class.java, SQLiteMemorizationDatabase::class.java)) {
            // SyncEngine.stamp
            val getDatabaseFile = dbClass.getMethod("getDatabaseFile")
            assertEquals(File::class.java, getDatabaseFile.returnType)

            // SyncEngine.restore
            val cloudSnapshot = dbClass.getMethod("cloudSnapshot", Map::class.java)
            assertEquals(1, cloudSnapshot.parameterTypes.size)

            val applyCloudChanges = dbClass.getMethod("applyCloudChanges", Map::class.java, Map::class.java)
            assertEquals(2, applyCloudChanges.parameterTypes.size)
        }
    }

    @Test
    fun trackerAndStoreReloadReflectionContract() {
        for (target in listOf(ReadingTracker::class.java, MemorizationStore::class.java)) {
            // SyncEngine.restore looks for public 0-arg `reload` or `reloadFromDatabase`
            val reload = target.methods.firstOrNull {
                it.parameterTypes.isEmpty() && (it.name == "reload" || it.name == "reloadFromDatabase")
            }
            assertNotNull("Expected public 0-arg reload/reloadFromDatabase on ${target.simpleName}", reload)
        }
    }

    @Test
    fun cloudAccountReflectionContract() {
        val account = CloudAccount::class.java

        // Public 0-arg getters used by SyncEngine & NativeSignIn
        assertEquals(java.lang.Boolean.TYPE, account.getMethod("getPreparing").returnType)
        assertEquals(File::class.java, account.getMethod("getDirectory").returnType)
        assertEquals(String::class.java, account.getMethod("getId").returnType)
        assertEquals(Map::class.java, account.getMethod("getConflicts").returnType)
        assertEquals(String::class.java, account.getMethod("getError").returnType)

        // Private delegated getter used by SyncEngine (methods -> declaredMethods)
        val getSession = findMethod(account, "getSession", 0)
        assertNotNull("Expected 0-arg getSession on CloudAccount", getSession)

        // Declared state setters used by SyncEngine.setState & FirebaseV13Bridge.submit
        assertNotNull(account.getDeclaredMethod("setBusy", java.lang.Boolean.TYPE))
        assertNotNull(account.getDeclaredMethod("setError", String::class.java))
        assertNotNull(account.getDeclaredMethod("setConflicts", Map::class.java))
        assertNotNull(account.getDeclaredMethod("setLastSync", java.lang.Long::class.java))
        assertNotNull(account.getDeclaredMethod("setPreparing", java.lang.Boolean.TYPE))

        // Public methods used by SyncEngine.invalidateExpiredSession & NativeSignIn.finish
        assertEquals(0, account.getMethod("signOut").parameterTypes.size)
        assertNotNull(account.getMethod("finishSignIn", Uri::class.java, Continuation::class.java))

        // Declared 3-arg save fallback (SyncEngine.persistSession) and needsSetup (FirebaseV13Bridge)
        assertNotNull(
            account.getDeclaredMethod(
                "save",
                JSONObject::class.java,
                String::class.java,
                String::class.java,
            ),
        )
        assertEquals(java.lang.Boolean.TYPE, account.getDeclaredMethod("needsSetup").returnType)

        // Private config backing fields preserved on source CloudAccount
        assertEquals(String::class.java, account.getDeclaredField("origin").type)
        assertEquals(String::class.java, account.getDeclaredField("issuer").type)
        assertEquals(String::class.java, account.getDeclaredField("clientId").type)
    }

    @Test
    fun cloudAccountSessionReflectionContract() {
        val session = Class.forName(
            "com.shazlka.qiraat.cloud.CloudAccount\$Session",
            false,
            CloudAccount::class.java.classLoader,
        )

        // SyncEngine.accessToken
        assertEquals(String::class.java, findMethod(session, "getId", 0)?.returnType)
        assertEquals(String::class.java, findMethod(session, "getAccess", 0)?.returnType)
        assertEquals(String::class.java, findMethod(session, "getRefresh", 0)?.returnType)
        assertEquals(java.lang.Long.TYPE, findMethod(session, "getExpiry", 0)?.returnType)
    }

    @Test
    fun firebaseV13BridgeBuildConfigContract() {
        // FirebaseV13Bridge.auth reflection fallback
        val apiKeyField = BuildConfig::class.java.getField("QIRAAT_FIREBASE_API_KEY")
        assertTrue(Modifier.isStatic(apiKeyField.modifiers))
        assertEquals(String::class.java, apiKeyField.type)
    }
}
