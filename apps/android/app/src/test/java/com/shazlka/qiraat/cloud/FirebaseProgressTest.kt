package com.shazlka.qiraat.cloud

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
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
        val snapshot = dataset.encode(dataset.tables.associateWith {
            if (it == "memorization_goals") listOf(listOf("id", "ق".repeat(262144))) else emptyList()
        })

        val before = client.read(dataset, 0)
        assertEquals(0, before.getInt("revision"))
        assertNull(before.optJSONObject("snapshot"))
        assertEquals(1, client.write(dataset, snapshot, 0))
        assertEquals(2, storage.documents.keys.count { it.contains("/chunks/") })

        // A client may disconnect after staging chunks and before writing the manifest.
        storage.documents.keys.removeAll { it.endsWith("/progress/memorization") }
        assertEquals(1, client.write(dataset, snapshot, 0))
        assertEquals(2, storage.documents.keys.count { it.contains("/chunks/") })
        val downloaded = client.read(dataset, 0)
        assertEquals(dataset.decode(snapshot), dataset.decode(downloaded.getJSONObject("snapshot")))
        assertTrue(client.read(dataset, 1).getBoolean("unchanged"))
    }

    private class MemoryFirestore : HttpTransport {
        val documents = mutableMapOf<String, JSONObject>()
        private var counter = 0
        private val apiPrefix = "https://firestore.googleapis.com/v1/"

        override fun execute(method: String, url: String, headers: Map<String, String>, body: String?): HttpReply {
            check(headers["Authorization"] == "Bearer synthetic-token")
            val resource = url.removePrefix(apiPrefix)
            if (method == "GET") {
                val existing = documents[resource] ?: return failure(404, "NOT_FOUND")
                return HttpReply(200, emptyMap(), existing.toString())
            }
            check(method == "POST" && resource.endsWith("/documents:commit"))
            val write = JSONObject(checkNotNull(body)).getJSONArray("writes").getJSONObject(0)
            val update = write.getJSONObject("update")
            val name = update.getString("name")
            val current = documents[name]
            val condition = write.getJSONObject("currentDocument")
            if ((current != null && condition.has("exists") && !condition.getBoolean("exists"))
                || (condition.has("updateTime") && condition.getString("updateTime") != current?.getString("updateTime"))) {
                return failure(403, "PERMISSION_DENIED")
            }
            counter++
            documents[name] = update.put("updateTime", "test-version-$counter")
            return HttpReply(200, emptyMap(), "{}")
        }

        private fun failure(status: Int, code: String): HttpReply =
            HttpReply(status, emptyMap(), JSONObject().put("error", JSONObject().put("status", code)).toString())
    }
}
