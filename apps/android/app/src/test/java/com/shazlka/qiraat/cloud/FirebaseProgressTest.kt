package com.shazlka.qiraat.cloud

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class FirebaseProgressTest {
    @Test
    fun verifiesChunksAndRecoversAnInterruptedUpload() = runBlocking {
        val storage = MemoryFirestore()
        val client = FirebaseProgress("owner-uid", token = { "synthetic-token" }, transport = storage)
        val dataset = ProgressDataset.MEMORIZATION
        val snapshot = dataset.tables.associateWith {
            if (it == "memorization_goals") listOf(listOf("id", "ق".repeat(262144))) else emptyList()
        }

        val before = client.read(dataset, 0)
        assertEquals(0, before.getInt("revision"))
        assertNull(before.optJSONObject("snapshot"))
        // Incompressible >512 KiB compressed snapshot (within 256 KiB/cell limit) -> uses multi-chunk v2 checkpoint.
        val rng = java.util.Random(42L)
        val alphabet = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ-_"
        fun randomCell(len: Int) = CharArray(len) { alphabet[rng.nextInt(alphabet.length)] }.concatToString()
        val hugeRaw = dataset.tables.associateWith {
            if (it == "memorization_goals") (1..4).map { i -> listOf("id-$i", randomCell(240_000)) } else emptyList()
        }
        val firstRev = client.writeDelta(dataset, hugeRaw, null, null, 0, allowV2 = true).revision
        assertEquals(1, firstRev)
        assertTrue(storage.documents.keys.any { it.contains("/chunks/") })

        // Simulate interrupted upload before manifest write in v1 fallback mode too.
        val v1Storage = MemoryFirestore()
        val v1Client = FirebaseProgress("owner-uid", token = { "synthetic-token" }, transport = v1Storage)
        val v1Snap = dataset.encode(snapshot)
        assertEquals(1, v1Client.writeDelta(dataset, dataset.decode(v1Snap), null, null, 0, allowV2 = false).revision)
        assertEquals(2, v1Storage.documents.keys.count { it.contains("/chunks/") })

        v1Storage.documents.keys.removeAll { it.endsWith("/progress/memorization") }
        assertEquals(1, v1Client.writeDelta(dataset, dataset.decode(v1Snap), null, null, 0, allowV2 = false).revision)
        assertEquals(2, v1Storage.documents.keys.count { it.contains("/chunks/") })
        val downloaded = v1Client.read(dataset, 0)
        assertEquals(dataset.decode(v1Snap), dataset.decode(downloaded.getJSONObject("snapshot")))
        assertTrue(v1Client.read(dataset, 1).getBoolean("unchanged"))
    }

    @Test
    fun deltaSyncWritesAndReadsOnlyDifferencesAndMeta() = runBlocking {
        val storage = MemoryFirestore()
        val client = FirebaseProgress("owner-uid", token = { "synthetic-token" }, transport = storage)
        val dataset = ProgressDataset.MEMORIZATION
        val empty = ProgressDeltaCodec.emptySnapshot(dataset)

        val snap1 = empty.toMutableMap().apply {
            this["memorization_goals"] = listOf(listOf("goal-1", "أ".repeat(5000)))
        }
        val w1 = client.writeDelta(dataset, snap1, empty, null, 0, allowV2 = true)
        assertEquals(1, w1.revision)
        assertTrue(w1.usedV2)

        val snap2 = snap1.toMutableMap().apply {
            this["memorization_ayahs"] = listOf(listOf("1", "1", "2", "3", "0", null, "100", "100", "200", "1", "1", "1", "0", "100"))
        }
        val w2 = client.writeDelta(dataset, snap2, snap1, w1.manifest, 1, allowV2 = true)
        assertEquals(2, w2.revision)
        assertTrue(storage.documents.keys.any { it.endsWith("/deltas/2") })
        assertFalse(storage.documents.keys.any { it.contains("/chunks/") })

        storage.getPaths.clear()
        val read2 = client.readResult(dataset, 1, snap1)
        assertEquals(2, read2.revision)
        assertFalse(read2.unchanged)
        assertEquals(snap2, read2.snapshot)
        assertEquals(
            listOf(
                "projects/qiraat-mobile-sync/databases/(default)/documents/users/owner-uid/progress/memorization",
                "projects/qiraat-mobile-sync/databases/(default)/documents/users/owner-uid/progress/memorization/deltas/2",
            ),
            storage.getPaths,
        )

        val meta = client.readMeta()
        assertEquals(2, meta?.get(ProgressDataset.MEMORIZATION))
    }

    @Test
    fun compactionReplacesOldChunksAndDeltas() = runBlocking {
        val storage = MemoryFirestore()
        val client = FirebaseProgress("owner-uid", token = { "synthetic-token" }, transport = storage)
        val dataset = ProgressDataset.KHATMA
        var prev = ProgressDeltaCodec.emptySnapshot(dataset).toMutableMap().apply {
            this["khatmas"] = listOf(listOf("k-1", "1", "2026-12-01T00:00:00Z", null, "active", "0.0"))
        }
        var env: FirebaseProgress.Manifest? = null
        var rev = 0
        // Push 21 incremental edits: revision 21 triggers compaction (baseRevision = 21, deltaCount = 0).
        for (ayah in 1..21) {
            val next = prev.toMutableMap().apply {
                val existing = this["khatma_read_ayahs"].orEmpty()
                this["khatma_read_ayahs"] = existing + listOf(listOf("k-1", "1", ayah.toString(), "1", "2026-12-02T00:00:00Z"))
            }
            val out = client.writeDelta(dataset, next, prev, env, rev, allowV2 = true)
            rev = out.revision
            env = out.manifest
            prev = next
        }
        assertEquals(21, rev)
        assertEquals(21, env?.baseRevision)
        assertEquals(0, env?.deltaCount)
        assertEquals(0, storage.documents.keys.count { it.contains("/deltas/") })
        assertEquals(1, storage.documents.keys.count { it.contains("/chunks/") })

        // Lagging device at rev 10 (< baseRevision 21) recovers cleanly from checkpoint.
        val caughtUp = client.readResult(dataset, 10, null)
        assertEquals(21, caughtUp.revision)
        assertEquals(prev, caughtUp.snapshot)
    }

    @Test
    fun checkpointRemovesEveryOldChunkAndDeltaEvenWhenMoreThanOneBatch() = runBlocking {
        val storage = MemoryFirestore()
        val client = FirebaseProgress("owner-uid", token = { "synthetic-token" }, transport = storage)
        val dataset = ProgressDataset.KHATMA
        val oldUpload = "a".repeat(32)
        val base = "users/owner-uid/progress/khatma"
        val prefix = "projects/qiraat-mobile-sync/databases/(default)/documents/$base"
        // Old state: a 32-chunk checkpoint at revision 1 plus deltas 2..20 (32 + 19 = 51 documents, over one batch of 50).
        repeat(32) { storage.documents["$prefix/uploads/$oldUpload/chunks/${it.toString().padStart(2, '0')}"] = JSONObject() }
        for (rev in 2..20) storage.documents["$prefix/deltas/$rev"] = JSONObject()
        val old = FirebaseProgress.Manifest(2, 20, 1, oldUpload, 32, 32 * 512 * 1024, "b".repeat(64), 19, null)

        val snapshot = ProgressDeltaCodec.emptySnapshot(dataset)
        client.writeDelta(dataset, snapshot, null, old, 20, allowV2 = true)

        assertEquals(0, storage.documents.keys.count { it.contains("/deltas/") })
        assertEquals(0, storage.documents.keys.count { it.contains(oldUpload) })
    }

    @Test
    fun uploadCutOffBeforeItsCommitDoesNotBlockLaterUploads() = runBlocking {
        val storage = MemoryFirestore()
        val client = FirebaseProgress("owner-uid", token = { "synthetic-token" }, transport = storage)
        val dataset = ProgressDataset.KHATMA
        fun read(ayahs: Int) = ProgressDeltaCodec.emptySnapshot(dataset) + mapOf(
            "khatmas" to listOf(listOf("k-1", "1", "2026-12-01T00:00:00Z", null, "active", "0.0")),
            "khatma_read_ayahs" to (1..ayahs).map { listOf("k-1", "1", it.toString(), "1", "2026-12-02T00:00:00Z") },
        )
        val first = client.writeDelta(dataset, read(1), null, null, 0)

        // The delta for revision 2 is stored, then the connection drops before the manifest is committed.
        storage.failManifestCommits = true
        assertTrue(runCatching { client.writeDelta(dataset, read(2), read(1), first.manifest, 1) }.isFailure)
        storage.failManifestCommits = false
        assertTrue(storage.documents.keys.any { it.endsWith("/deltas/2") })

        // The person keeps reading, so the next upload differs from the one left behind.
        val second = client.writeDelta(dataset, read(3), read(1), first.manifest, 1)
        assertEquals(2, second.revision)
        assertEquals(read(3), client.readResult(dataset, 0, null).snapshot)
        assertEquals(read(3), client.readResult(dataset, 1, read(1)).snapshot)
        assertFalse(storage.documents.keys.any { it.endsWith("/deltas/2") })

        // And syncing carries on with small deltas afterwards.
        val third = client.writeDelta(dataset, read(4), read(3), second.manifest, 2)
        assertEquals(3, third.revision)
        assertEquals(read(4), client.readResult(dataset, 2, read(3)).snapshot)
    }

    @Test
    fun firstUploadCutOffBeforeItsCommitDoesNotBlockLaterUploads() = runBlocking {
        val storage = MemoryFirestore()
        val client = FirebaseProgress("owner-uid", token = { "synthetic-token" }, transport = storage)
        val dataset = ProgressDataset.MEMORIZATION
        fun goals(json: String) = ProgressDeltaCodec.emptySnapshot(dataset) + ("memorization_goals" to listOf(listOf("g", json)))

        storage.failManifestCommits = true
        assertTrue(runCatching { client.writeDelta(dataset, goals("a"), null, null, 0) }.isFailure)
        storage.failManifestCommits = false

        assertEquals(1, client.writeDelta(dataset, goals("b"), null, null, 0).revision)
        assertEquals(goals("b"), client.readResult(dataset, 0, null).snapshot)
    }

    @Test
    fun anotherDeviceCommittingFirstStillWinsTheRevision() = runBlocking {
        val storage = MemoryFirestore()
        val dataset = ProgressDataset.MEMORIZATION
        fun device() = FirebaseProgress("owner-uid", token = { "synthetic-token" }, transport = storage)
        fun goals(json: String) = ProgressDeltaCodec.emptySnapshot(dataset) + ("memorization_goals" to listOf(listOf("g", json)))
        val first = device().writeDelta(dataset, goals("a"), null, null, 0)
        device().writeDelta(dataset, goals("theirs"), goals("a"), first.manifest, 1)

        // This device still believes the cloud is at revision 1.
        val failure = runCatching { device().writeDelta(dataset, goals("mine"), goals("a"), first.manifest, 1) }.exceptionOrNull()
        assertTrue(failure is FirebaseProgress.Changed)
        assertEquals(goals("theirs"), device().readResult(dataset, 0, null).snapshot)
        assertFalse(storage.documents.keys.any { it.contains("/chunks/") })
    }

    @Test
    fun threeWayMergesConvergeForMemorizationAndKhatma() {
        val emptyMem = ProgressDeltaCodec.emptySnapshot(ProgressDataset.MEMORIZATION)
        val localMem = emptyMem.toMutableMap().apply {
            this["memorization_ayahs"] = listOf(
                listOf("1", "1", "2", "3", "0", null, "100", "100", "200", "1", "1", "1", "0", "100"),
                listOf("1", "2", "1", "1", "1", null, "100", null, null, "0", "0", "0", "0", "100"),
            )
            this["memorization_events"] = listOf(listOf("1", "b-local", "1", "1", "100", null, "2", null, "3", null, "{}"))
        }
        val remoteMem = emptyMem.toMutableMap().apply {
            this["memorization_ayahs"] = listOf(
                listOf("1", "1", "3", "4", "0", "50", "200", "200", "400", "2", "2", "2", "0", "200"),
                listOf("2", "1", "2", "3", "0", null, "150", "150", "300", "1", "1", "1", "0", "150"),
            )
            this["memorization_events"] = listOf(listOf("1", "b-remote", "2", "1", "150", null, "2", null, "3", null, "{}"))
        }
        val mergedMem = ProgressDeltaCodec.merge(ProgressDataset.MEMORIZATION, emptyMem, localMem, remoteMem)
        assertEquals(3, mergedMem.getValue("memorization_ayahs").size)
        val ids = mergedMem.getValue("memorization_events").map { it[0] }.toSet()
        assertEquals(2, ids.size)

        val emptyKhatma = ProgressDeltaCodec.emptySnapshot(ProgressDataset.KHATMA)
        val localKhatma = emptyKhatma.toMutableMap().apply {
            this["khatmas"] = listOf(listOf("local-id", "1", "2026-12-01T00:00:00Z", null, "active", "0.0"))
            this["khatma_read_ayahs"] = listOf(
                listOf("local-id", "1", "1", "1", "2026-12-02T09:00:00Z"),
                listOf("local-id", "1", "2", "1", "2026-12-02T09:00:00Z"),
            )
        }
        val remoteKhatma = emptyKhatma.toMutableMap().apply {
            this["khatmas"] = listOf(listOf("remote-id", "1", "2026-12-01T00:00:00Z", null, "active", "0.0"))
            this["khatma_read_ayahs"] = listOf(listOf("remote-id", "1", "3", "1", "2026-12-02T09:01:00Z"))
            this["reading_deletions"] = listOf(listOf("ayah", "1", "1", "2", "1", "2026-12-02T09:05:00Z"))
        }
        val mergedKhatma = ProgressDeltaCodec.merge(ProgressDataset.KHATMA, emptyKhatma, localKhatma, remoteKhatma)
        assertEquals(listOf("remote-id"), mergedKhatma.getValue("khatmas").map { it[0] })
        assertEquals(
            listOf("1" to "1", "1" to "3"),
            mergedKhatma.getValue("khatma_read_ayahs").map { it[1] to it[2] },
        )
    }

    @Test
    fun fallsBackToV1WhenV2RulesRejectedWithPermissionDenied() = runBlocking {
        val storage = MemoryFirestore(rejectV2 = true)
        val client = FirebaseProgress("owner-uid", token = { "synthetic-token" }, transport = storage)
        val dataset = ProgressDataset.MEMORIZATION
        val snap = dataset.tables.associateWith {
            if (it == "memorization_goals") listOf(listOf("g1", "x")) else emptyList()
        }
        val out = client.writeDelta(dataset, snap, null, null, 0, allowV2 = true)
        assertFalse(out.usedV2)
        assertEquals(1, out.revision)
        assertTrue(storage.documents.keys.any { it.contains("/chunks/") })
    }

    @Test
    fun canonicalKhatmaFingerprintMatchesAcrossPlatformsAndRecoversLegacyOrder() {
        val snap = ProgressDeltaCodec.emptySnapshot(ProgressDataset.KHATMA).toMutableMap()
        snap["khatmas"] = listOf(listOf("id/1", "1", "2026-12-03T10:00:00Z", null, "active", "0.0"))
        snap["reading_deletions"] = listOf(
            listOf("bookmark:page", "0", "101", "2", "600", "2026-11-10T15:53:38Z"),
            listOf("surah", "3", "49", "0", "0", "2026-10-17T01:04:47Z"),
        )
        assertEquals(
            "eb62623a5c862336f82a8171833477f467a7fe6ebdacb911ca18ca6eef4092b1",
            ProgressDeltaCodec.fingerprint(ProgressDataset.KHATMA, snap),
        )
        assertTrue(ProgressDeltaCodec.hashMatches(ProgressDataset.KHATMA, snap, "eb62623a5c862336f82a8171833477f467a7fe6ebdacb911ca18ca6eef4092b1"))

        val legacyTimestampOrder = snap + (
            "reading_deletions" to snap.getValue("reading_deletions").sortedBy { it.lastOrNull().orEmpty() }
            )
        val legacyHash = ProgressDataset.KHATMA.tables.associateWith { legacyTimestampOrder.getValue(it) }
            .let { JSONObject().apply { ProgressDataset.KHATMA.tables.forEach { t -> put(t, org.json.JSONArray(it.getValue(t).map { r -> org.json.JSONArray().apply { r.forEach { c -> put(c ?: JSONObject.NULL) } } })) } }.toString() }
            .let(ProgressDataset.Companion::sha256)
        assertTrue(ProgressDeltaCodec.hashMatches(ProgressDataset.KHATMA, snap, legacyHash))
    }

    @Test
    fun readsDeltasWhoseBaseTheWriterHeldInAnotherForm() = runBlocking {
        val dataset = ProgressDataset.KHATMA
        fun khatma(percent: String) = listOf(listOf("k-1", "1", "2026-12-01T00:00:00Z", null, "active", percent))
        val cloud = ProgressDeltaCodec.emptySnapshot(dataset) + ("khatmas" to khatma("100.0")) +
            ("reading_deletions" to listOf(listOf("surah", "1", "2", "0", "0", "2026-12-01T00:00:00Z")))
        val day = "reading_days" to listOf(listOf("2026-12-02", "1", "1", "0", "2026-12-02T00:00:00Z"))
        // Builds up to 0.4.17: base without deletion records and/or with "100"; iPhone: "100.0" over a "100" cloud.
        val cases = listOf(
            cloud to cloud + ("reading_deletions" to emptyList()),
            cloud to cloud + ("khatmas" to khatma("100")) + ("reading_deletions" to emptyList()),
            cloud + ("khatmas" to khatma("100")) to cloud,
        )
        for ((held, writersBase) in cases) {
            val client = FirebaseProgress("owner-uid", token = { "synthetic-token" }, transport = MemoryFirestore())
            val first = client.writeDelta(dataset, held, ProgressDeltaCodec.emptySnapshot(dataset), null, 0)
            val target = writersBase + day + ("reading_deletions" to cloud.getValue("reading_deletions"))
            client.writeDelta(dataset, target, writersBase, first.manifest, 1)
            assertEquals(target, client.readResult(dataset, 0, null).snapshot)
        }
    }

    internal class MemoryFirestore(private val rejectV2: Boolean = false) : HttpTransport {
        val documents = mutableMapOf<String, JSONObject>()
        val getPaths = mutableListOf<String>()
        /** Simulates losing the connection after the delta is stored and before the manifest is committed. */
        var failManifestCommits = false
        private var counter = 0
        private val apiPrefix = "https://firestore.googleapis.com/v1/"

        override fun execute(method: String, url: String, headers: Map<String, String>, body: String?): HttpReply {
            check(headers["Authorization"] == "Bearer synthetic-token")
            val resource = url.removePrefix(apiPrefix).substringBefore('?')
            if (method == "GET") {
                getPaths.add(resource)
                if (rejectV2 && resource.endsWith("/meta")) return failure(403, "PERMISSION_DENIED")
                val existing = documents[resource] ?: return failure(404, "NOT_FOUND")
                return HttpReply(200, emptyMap(), existing.toString())
            }
            check(method == "POST" && resource.endsWith("/documents:commit"))
            val writes = JSONObject(checkNotNull(body)).getJSONArray("writes")
            if (failManifestCommits && ("khatmaRev" in body || "memorizationRev" in body)) {
                throw java.io.IOException("connection lost")
            }
            val results = org.json.JSONArray()
            val staged = mutableListOf<Pair<String, JSONObject?>>()
            for (i in 0 until writes.length()) {
                val write = writes.getJSONObject(i)
                if (write.has("delete")) {
                    val target = write.getString("delete")
                    if (rejectV2) return failure(403, "PERMISSION_DENIED")
                    staged.add(target to null)
                    results.put(JSONObject())
                    continue
                }
                val update = write.getJSONObject("update")
                val name = update.getString("name")
                if (rejectV2 && (name.contains("/deltas/") || name.endsWith("/meta"))) {
                    return failure(403, "PERMISSION_DENIED")
                }
                val current = documents[name]
                if (write.has("currentDocument")) {
                    val condition = write.getJSONObject("currentDocument")
                    if ((current != null && condition.has("exists") && !condition.getBoolean("exists")) ||
                        (condition.has("updateTime") && condition.getString("updateTime") != current?.optString("updateTime"))
                    ) {
                        return failure(403, "PERMISSION_DENIED")
                    }
                }
                counter++
                val ver = "test-version-$counter"
                val finalDoc = if (write.has("updateMask")) {
                    val merged = (current?.let { JSONObject(it.toString()) } ?: JSONObject().put("name", name).put("fields", JSONObject()))
                    val mergedFields = merged.getJSONObject("fields")
                    val srcFields = update.getJSONObject("fields")
                    val mask = write.getJSONObject("updateMask").getJSONArray("fieldPaths")
                    for (m in 0 until mask.length()) {
                        val f = mask.getString(m)
                        if (srcFields.has(f)) mergedFields.put(f, srcFields.get(f))
                    }
                    merged.put("updateTime", ver)
                } else {
                    JSONObject(update.toString()).put("updateTime", ver)
                }
                staged.add(name to finalDoc)
                results.put(JSONObject().put("updateTime", ver))
            }
            for ((name, doc) in staged) {
                if (doc == null) documents.remove(name) else documents[name] = doc
            }
            return HttpReply(200, emptyMap(), JSONObject().put("writeResults", results).toString())
        }

        private fun failure(status: Int, code: String): HttpReply =
            HttpReply(status, emptyMap(), JSONObject().put("error", JSONObject().put("status", code)).toString())
    }
}
