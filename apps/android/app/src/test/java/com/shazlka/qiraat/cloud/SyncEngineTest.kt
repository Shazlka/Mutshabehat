package com.shazlka.qiraat.cloud

import android.database.sqlite.SQLiteDatabase
import com.shazlka.qiraat.reading.QuranReadingDatabase
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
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
import java.io.File
import java.io.IOException
import java.net.URLDecoder
import java.nio.file.Files
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
class SyncEngineTest {
    private val originalTransport = SyncEngine.transport

    @After
    fun restoreTransport() {
        SyncEngine.transport = originalTransport
    }

    class FakeSession(
        val id: String,
        val access: String,
        val refresh: String,
        val expiry: Long,
        val email: String? = "user@example.com",
        val name: String? = "User",
    )

    class FakeAccount(
        var session: FakeSession?,
        val origin: String = "https://sync.example.com",
        val issuer: String = "https://auth.example.com/neondb/auth",
        val clientId: String = "client-123",
        val directory: File = Files.createTempDirectory("qiraat-sync-test").toFile(),
    ) {
        var busy: Boolean = false
        var error: String? = null
        var lastSync: Long? = null
        var conflicts: Map<ProgressDataset, Any> = emptyMap()
        var signedOut: Boolean = false
        var preparing: Boolean = false
        val id: String? get() = session?.id

        fun signOut() {
            if (busy) return
            signedOut = true
            session = null
            conflicts = emptyMap()
            error = null
        }

        @Suppress("unused")
        fun save(tokens: JSONObject, id: String, fallbackRefresh: String?, email: String?, name: String?) {
            val newRefresh = tokens.optString("refresh_token").ifBlank { fallbackRefresh.orEmpty() }
            val expiresIn = tokens.optLong("expires_in", 3600L)
            session = FakeSession(
                id = id,
                access = tokens.getString("access_token"),
                refresh = newRefresh,
                expiry = System.currentTimeMillis() + expiresIn * 1000L,
                email = email ?: session?.email,
                name = name ?: session?.name,
            )
        }
    }

    @Test
    fun `concurrent accessToken calls refresh only once with resource parameter`() = runBlocking {
        val expired = FakeSession("user-1", "stale-access", "rt-1", System.currentTimeMillis() - 5_000L)
        val account = FakeAccount(expired)
        val tokenCalls = AtomicInteger(0)
        val recordedForms = mutableListOf<Map<String, String>>()

        SyncEngine.transport = HttpTransport { _, url, _, body ->
            if (url.endsWith("/oauth2/token")) {
                tokenCalls.incrementAndGet()
                val form = parseForm(body.orEmpty())
                synchronized(recordedForms) { recordedForms.add(form) }
                Thread.sleep(40)
                HttpReply(
                    200,
                    emptyMap(),
                    """{"access_token":"fresh-access","refresh_token":"rt-2","expires_in":3600}""",
                )
            } else {
                HttpReply(404, emptyMap(), "")
            }
        }

        val results = (1..5).map {
            async {
                delay(it * 2L)
                SyncEngine.accessToken(account)
            }
        }.awaitAll()

        assertEquals(1, tokenCalls.get())
        assertEquals(List(5) { "fresh-access" }, results)
        assertEquals("rt-2", account.session?.refresh)
        val form = recordedForms.single()
        assertEquals("refresh_token", form["grant_type"])
        assertEquals("rt-1", form["refresh_token"])
        assertEquals("client-123", form["client_id"])
        assertEquals("https://sync.example.com", form["resource"])
    }

    @Test
    fun `invalid_grant clears dead session and surfaces expiry message`() = runBlocking {
        val expired = FakeSession("user-1", "stale-access", "dead-rt", System.currentTimeMillis() - 5_000L)
        val account = FakeAccount(expired).apply { busy = true }

        SyncEngine.transport = HttpTransport { _, _, _, _ ->
            HttpReply(400, emptyMap(), """{"error":"invalid_grant","error_description":"session not found"}""")
        }

        var thrown: Throwable? = null
        try {
            SyncEngine.accessToken(account)
        } catch (t: Throwable) {
            thrown = t
        }

        assertNotNull(thrown)
        assertTrue(account.signedOut)
        assertNull(account.session)
        assertFalse(account.busy)
        assertEquals("انتهت جلسة السحابة. يرجى تسجيل الدخول مرة أخرى.", account.error)
    }

    @Test
    fun `transient network failure during refresh preserves session`() = runBlocking {
        val expired = FakeSession("user-1", "stale-access", "good-rt", System.currentTimeMillis() - 5_000L)
        val account = FakeAccount(expired)

        SyncEngine.transport = HttpTransport { _, _, _, _ ->
            throw IOException("offline")
        }

        var thrown: Throwable? = null
        try {
            SyncEngine.accessToken(account)
        } catch (t: Throwable) {
            thrown = t
        }

        assertNotNull(thrown)
        assertFalse(account.signedOut)
        assertEquals("good-rt", account.session?.refresh)
    }

    @Test
    fun `requestWithRefresh retries once with forced refresh on 401`() = runBlocking {
        val active = FakeSession("user-1", "revoked-access", "rt-1", System.currentTimeMillis() + 3_600_000L)
        val account = FakeAccount(active)
        val progressCalls = AtomicInteger(0)

        SyncEngine.transport = HttpTransport { _, url, headers, _ ->
            when {
                url.endsWith("/oauth2/token") -> HttpReply(
                    200,
                    emptyMap(),
                    """{"access_token":"new-access","refresh_token":"rt-2","expires_in":3600}""",
                )
                url.contains("/v1/progress/khatma") -> {
                    val callIndex = progressCalls.incrementAndGet()
                    if (callIndex == 1) {
                        assertEquals("Bearer revoked-access", headers["Authorization"])
                        HttpReply(401, emptyMap(), """{"error":"invalid_token"}""")
                    } else {
                        assertEquals("Bearer new-access", headers["Authorization"])
                        HttpReply(200, emptyMap(), """{"revision":7,"unchanged":true}""")
                    }
                }
                else -> HttpReply(404, emptyMap(), "")
            }
        }

        val (reply, latestAccess) = SyncEngine.requestWithRefresh(account, "revoked-access", "https://sync.example.com/v1/progress/khatma?known=7")
        assertEquals(2, progressCalls.get())
        assertEquals("new-access", latestAccess)
        assertEquals(7, reply.getInt("revision"))
        assertEquals("rt-2", account.session?.refresh)
    }

    @Test
    fun `write during upload is uploaded by the next unchanged-cloud sync`() = runBlocking {
        val directory = Files.createTempDirectory("qiraat-lost-upload-race").toFile()
        val database = QuranReadingDatabase.open(File(directory, "reading.sqlite"))
        val account = FakeAccount(
            session = FakeSession("user-1", "active-token", "refresh-token", System.currentTimeMillis() + 3_600_000L),
            directory = File(directory, "account").apply { mkdirs() },
        )
        class Model(val readingDb: QuranReadingDatabase)
        val model = Model(database)
        val khatma = database.getOrCreateActiveKhatma()
        database.recordReadAyahs(khatma.id, listOf(Triple(1, 1, 1)), Instant.parse("2026-12-04T00:00:00Z"))
        val uploads = mutableListOf<ProgressSnapshot>()
        var revision = 0

        SyncEngine.transport = HttpTransport { method, _, _, body ->
            when (method) {
                "GET" -> HttpReply(
                    200,
                    emptyMap(),
                    JSONObject().put("revision", revision).put("unchanged", revision > 0).toString(),
                )
                "PUT" -> {
                    val uploaded = ProgressDataset.KHATMA.decode(JSONObject(checkNotNull(body)).getJSONObject("snapshot"))
                    uploads += uploaded
                    revision += 1
                    if (uploads.size == 1) {
                        // The request already contains the captured snapshot; this write cannot be in that upload.
                        database.recordReadAyahs(
                            khatma.id,
                            listOf(Triple(112, 2, 604)),
                            Instant.parse("2026-12-04T00:02:00Z"),
                        )
                    }
                    HttpReply(200, emptyMap(), JSONObject().put("revision", revision).toString())
                }
                else -> HttpReply(404, emptyMap(), "")
            }
        }

        try {
            assertTrue(SyncEngine.sync(account, model, ProgressDataset.KHATMA, null, false))
            assertEquals(1, uploads.size)
            assertFalse(uploads.single().getValue("khatma_read_ayahs").any { it[1] == "112" && it[2] == "2" })

            assertTrue(SyncEngine.sync(account, model, ProgressDataset.KHATMA, null, false))
            assertEquals(2, uploads.size)
            assertTrue(uploads.last().getValue("khatma_read_ayahs").any { it[1] == "112" && it[2] == "2" })
        } finally {
            database.close()
            directory.deleteRecursively()
        }
    }

    @Test
    fun `upload from a phone with the older deletions table stays readable by other devices`() = runBlocking {
        val directory = Files.createTempDirectory("qiraat-legacy-deletions").toFile()
        val file = File(directory, "reading.sqlite")
        QuranReadingDatabase.open(file).close()
        // The table older installs still carry: sync can neither read nor write deletion records into it.
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use {
            it.execSQL("DROP TABLE IF EXISTS reading_deletions")
            it.execSQL("CREATE TABLE reading_deletions (id TEXT PRIMARY KEY, table_name TEXT NOT NULL, record_id TEXT NOT NULL, deleted_at TEXT NOT NULL)")
        }
        val database = QuranReadingDatabase.open(file)
        val account = FakeAccount(
            session = FakeSession("owner-uid", "synthetic-token", "refresh-token", System.currentTimeMillis() + 3_600_000L),
            issuer = "https://qiraat-mobile-sync.firebaseapp.com",
            directory = File(directory, "account").apply { mkdirs() },
        )
        class Model(val readingDb: QuranReadingDatabase) {
            val readingTracker = object { @Suppress("unused") fun reload() {} }
        }
        val model = Model(database)
        val cloud = FirebaseProgressTest.MemoryFirestore()
        SyncEngine.transport = cloud
        val other = FirebaseProgress("owner-uid", token = { "synthetic-token" }, transport = cloud)
        val dataset = ProgressDataset.KHATMA
        val deletion = listOf("surah", "1", "2", "0", "0", "2026-12-01T00:00:00Z")
        val seeded = ProgressDeltaCodec.emptySnapshot(dataset) +
            ("khatmas" to listOf(listOf("k-1", "1", "2026-12-01T00:00:00Z", null, "active", "0.0"))) +
            ("reading_deletions" to listOf(deletion))
        other.writeDelta(dataset, seeded, ProgressDeltaCodec.emptySnapshot(dataset), null, 0)

        try {
            assertTrue(SyncEngine.sync(account, model, dataset, null, false))
            database.recordReadAyahs("k-1", listOf(Triple(112, 1, 604)), Instant.parse("2026-12-02T00:00:00Z"))
            assertTrue(SyncEngine.sync(account, model, dataset, null, false))

            val fresh = other.readResult(dataset, 0, null)
            assertEquals(2, fresh.revision)
            assertEquals(listOf(deletion), fresh.snapshot?.get("reading_deletions"))
            assertEquals("0.0", fresh.snapshot?.getValue("khatmas")?.single()?.get(5))

            // And this phone can follow a later change from the other device.
            val later = fresh.snapshot!! +
                ("reading_days_legacy" to listOf(listOf("2026-11-01", "1", "1", "0", "2026-11-01T00:00:00Z")))
            other.writeDelta(dataset, later, fresh.snapshot, fresh.manifest, 2)
            cloud.getPaths.clear()
            assertTrue(SyncEngine.sync(account, model, dataset, null, false))
            assertFalse(cloud.getPaths.any { it.endsWith("/deltas/1") })
        } finally {
            database.close()
            directory.deleteRecursively()
        }
    }

    private fun parseForm(raw: String): Map<String, String> =
        raw.split('&').filter { it.isNotEmpty() }.associate {
            URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('=', ""), "UTF-8")
        }
}
