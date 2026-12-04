package com.shazlka.qiraat.cloud

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.shazlka.qiraat.reader.ReaderViewModel
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.coroutines.Continuation

@RunWith(RobolectricTestRunner::class)
class CloudProgressAndAccountTest {

    @After
    fun resetAccountState() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val account = CloudAccount.get(context)
        setPrivateState(account, "setBusy", java.lang.Boolean.TYPE, false)
        account.signOut()
    }

    @Test
    fun hasProgressHandlesPartialAndShortRowsSafely() {
        assertFalse(ProgressDataset.KHATMA.hasProgress(emptyMap()))
        assertFalse(ProgressDataset.MEMORIZATION.hasProgress(emptyMap()))

        val activeOnly = mapOf(
            "khatmas" to listOf(listOf("k-1", "1", "2026-01-01T00:00:00Z", null, "active", "0.0")),
        )
        assertFalse(ProgressDataset.KHATMA.hasProgress(activeOnly))

        val shortNonCompleted = mapOf("khatmas" to listOf(listOf("k-1")))
        assertFalse(ProgressDataset.KHATMA.hasProgress(shortNonCompleted))

        val completed = mapOf(
            "khatmas" to listOf(listOf("k-1", "1", "2026-01-01T00:00:00Z", "2026-02-01T00:00:00Z", "completed", "100.0")),
        )
        assertTrue(ProgressDataset.KHATMA.hasProgress(completed))

        val withReadAyah = mapOf(
            "khatma_read_ayahs" to listOf(listOf("k-1", "1", "1", "1", "2026-01-01T00:00:00Z")),
        )
        assertTrue(ProgressDataset.KHATMA.hasProgress(withReadAyah))

        val withMemorization = mapOf(
            "memorization_ayahs" to listOf(listOf("1", "1", "2")),
        )
        assertTrue(ProgressDataset.MEMORIZATION.hasProgress(withMemorization))
    }

    @Test
    fun decodeAndEncodePreserveNullsAndFillMissingTables() {
        val partialJson = JSONObject().put(
            "khatmas",
            JSONArray().put(JSONArray().put("k-1").put("1").put("2026-01-01T00:00:00Z").put(JSONObject.NULL).put("active").put("0.0")),
        )

        val decoded = ProgressDataset.KHATMA.decode(partialJson)
        assertEquals(ProgressDataset.KHATMA.tables.toSet(), decoded.keys)
        assertEquals(1, decoded.getValue("khatmas").size)
        assertNull(decoded.getValue("khatmas").first()[3])
        assertTrue(decoded.getValue("khatma_read_ayahs").isEmpty())
        assertTrue(decoded.getValue("reading_deletions").isEmpty())

        val reEncoded = ProgressDataset.KHATMA.encode(decoded)
        assertEquals(decoded, ProgressDataset.KHATMA.decode(reEncoded))
    }

    @Test
    fun sha256MatchesKnownDigest() {
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            ProgressDataset.sha256(""),
        )
    }

    @Test
    fun cloudAccountExposesV14AbiAnd30SecondTimeout() {
        val accountClass = CloudAccount::class.java
        assertEquals(30_000, CloudAccount.NETWORK_TIMEOUT_MS)

        assertEquals(String::class.java, accountClass.getMethod("getOrigin").returnType)
        assertEquals(String::class.java, accountClass.getMethod("getIssuer").returnType)
        assertEquals(String::class.java, accountClass.getMethod("getClientId").returnType)
        assertEquals(java.lang.Boolean.TYPE, accountClass.getMethod("needsSetup").returnType)
        assertEquals(CloudAccount.Session::class.java, accountClass.getMethod("getSession").returnType)
        assertEquals(String::class.java, accountClass.getMethod("getDisplayName").returnType)
        assertEquals(String::class.java, accountClass.getMethod("getAccountEmail").returnType)
        assertEquals(CloudAccount.SyncStatus::class.java, accountClass.getMethod("getSyncStatus").returnType)

        assertNotNull(accountClass.getMethod("accessToken", Continuation::class.java))
        assertNotNull(accountClass.getMethod("openSignIn", Context::class.java, CloudAccount.AuthMode::class.java))
        assertNotNull(accountClass.getMethod("copyGuestProgress", ReaderViewModel::class.java, Continuation::class.java))
        assertNotNull(
            accountClass.getDeclaredMethod(
                "save",
                JSONObject::class.java,
                String::class.java,
                String::class.java,
                String::class.java,
                String::class.java,
            ),
        )
    }

    @Test
    fun cloudAccountDisplayNameAndSyncStatusReflectSessionAndState() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val account = CloudAccount.get(context)

        assertEquals("غير مسجل الدخول", account.displayName)
        assertNull(account.accountEmail)
        assertEquals(CloudAccount.SyncStatus.NOT_LOGGED_IN, account.syncStatus)

        setPrivateState(
            account,
            "setSession",
            CloudAccount.Session::class.java,
            CloudAccount.Session("abcdef123456", "tok", "ref", 9999999999999L, email = null, name = null),
        )
        assertEquals("مستخدم Qiraat #abcdef", account.displayName)
        assertEquals(CloudAccount.SyncStatus.SYNCED, account.syncStatus)

        setPrivateState(
            account,
            "setSession",
            CloudAccount.Session::class.java,
            CloudAccount.Session("abcdef123456", "tok", "ref", 9999999999999L, email = "reader@example.com", name = null),
        )
        assertEquals("reader", account.displayName)
        assertEquals("reader@example.com", account.accountEmail)

        setPrivateState(
            account,
            "setSession",
            CloudAccount.Session::class.java,
            CloudAccount.Session("abcdef123456", "tok", "ref", 9999999999999L, email = "reader@example.com", name = "أحمد"),
        )
        assertEquals("أحمد", account.displayName)

        setPrivateState(account, "setError", String::class.java, "err")
        assertEquals(CloudAccount.SyncStatus.ERROR, account.syncStatus)

        setPrivateState(
            account,
            "setConflicts",
            Map::class.java,
            mapOf(ProgressDataset.KHATMA to ProgressDeltaCodec.emptySnapshot(ProgressDataset.KHATMA)),
        )
        assertEquals(CloudAccount.SyncStatus.CONFLICT, account.syncStatus)

        setPrivateState(account, "setBusy", java.lang.Boolean.TYPE, true)
        assertEquals(CloudAccount.SyncStatus.SYNCING, account.syncStatus)
    }

    private fun setPrivateState(target: Any, name: String, type: Class<*>, value: Any?) {
        val method = target.javaClass.getDeclaredMethod(name, type)
        method.isAccessible = true
        method.invoke(target, value)
    }
}
