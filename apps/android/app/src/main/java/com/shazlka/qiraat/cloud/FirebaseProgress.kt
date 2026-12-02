package com.shazlka.qiraat.cloud

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.security.MessageDigest

internal class FirebaseProgress(
    uid: String,
    private val token: suspend (forceRefresh: Boolean) -> String,
    private val transport: HttpTransport = UrlConnectionTransport,
) {
    companion object {
        private const val CHUNK_SIZE = 512 * 1024
        private const val MAX_CHUNKS = 32
        private const val ROOT = "projects/qiraat-mobile-sync/databases/(default)/documents"
        private const val API = "https://firestore.googleapis.com/v1"
        private const val CONNECTION_ERROR = "تعذر الاتصال بالمزامنة. تقدّمك محفوظ على الجهاز."
        private val UID_PATTERN = Regex("[a-zA-Z0-9_-]{1,128}")
        private val UPLOAD_PATTERN = Regex("[a-f0-9]{32}")
        private val HASH_PATTERN = Regex("[a-f0-9]{64}")
        private val CONFLICTS = setOf("FAILED_PRECONDITION", "ALREADY_EXISTS", "ABORTED")
    }

    private val ownerPath = "users/$uid/progress"

    init {
        require(UID_PATTERN.matches(uid) && !(uid.startsWith("__") && uid.endsWith("__")))
    }

    suspend fun read(dataset: ProgressDataset, known: Int): JSONObject = withContext(Dispatchers.IO) {
        val path = "$ownerPath/${dataset.path}"
        val document = get(path) ?: return@withContext JSONObject().put("revision", 0)
        val manifest = Manifest.decode(document, dataset)
        val result = JSONObject().put("revision", manifest.revision)
        if (manifest.revision == known) return@withContext result.put("unchanged", true)

        val buffer = ByteArrayOutputStream(manifest.byteCount)
        repeat(manifest.chunkCount) { index ->
            val bytes = getPayload(chunkPath(path, manifest.upload, index))
            require(bytes.size == minOf(CHUNK_SIZE, manifest.byteCount - buffer.size()))
            buffer.write(bytes)
        }
        val bytes = buffer.toByteArray()
        require(digest(bytes) == manifest.hash)
        val text = Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString()
        val snapshot = JSONObject(text)
        validate(dataset, snapshot)
        result.put("snapshot", snapshot)
    }

    suspend fun write(dataset: ProgressDataset, value: JSONObject, revision: Int): Int = withContext(Dispatchers.IO) {
        require(revision in 0 until Int.MAX_VALUE)
        validate(dataset, value)
        val bytes = value.toString().toByteArray(Charsets.UTF_8)
        require(bytes.size in 1..CHUNK_SIZE * MAX_CHUNKS)
        val hash = digest(bytes)
        val next = revision + 1
        val upload = digest("qiraat-native-v1:${dataset.path}:$next:$hash".toByteArray()).take(32)
        val count = (bytes.size + CHUNK_SIZE - 1) / CHUNK_SIZE
        val path = "$ownerPath/${dataset.path}"

        val existing = get(path)
        if ((existing?.let { Manifest.decode(it, dataset).revision } ?: 0) != revision) throw Changed()
        val absent = JSONObject().put("exists", false)
        repeat(count) { index ->
            val start = index * CHUNK_SIZE
            val payload = bytes.copyOfRange(start, minOf(start + CHUNK_SIZE, bytes.size))
            val chunkPath = chunkPath(path, upload, index)
            val fields = JSONObject().put("payload", JSONObject().put("bytesValue", Base64.encodeToString(payload, Base64.NO_WRAP)))
            try {
                writeDocument(chunkPath, fields, absent)
            } catch (failure: RejectedWrite) {
                if (!getPayload(chunkPath).contentEquals(payload)) throw failure
            }
        }

        val condition = existing?.let { JSONObject().put("updateTime", it.getString("updateTime")) } ?: absent
        val fields = JSONObject()
            .put("schemaVersion", int(1)).put("dataset", text(dataset.path))
            .put("revision", int(next)).put("uploadId", text(upload))
            .put("chunkCount", int(count)).put("byteCount", int(bytes.size)).put("sha256", text(hash))
        try {
            writeDocument(path, fields, condition)
        } catch (failure: PermissionDenied) {
            val latest = get(path)
            if (latest != null && Manifest.decode(latest, dataset).revision != revision) throw Changed()
            throw failure
        }
        next
    }

    private suspend fun getPayload(path: String): ByteArray {
        val fields = requireNotNull(get(path)).getJSONObject("fields")
        require(fields.length() == 1)
        return Base64.decode(fields.getJSONObject("payload").getString("bytesValue"), Base64.DEFAULT)
    }

    private suspend fun get(path: String): JSONObject? {
        val reply = send("GET", "$API/$ROOT/$path")
        if (reply.status == 404 && code(reply) == "NOT_FOUND") return null
        verifyStatus(reply)
        return JSONObject(reply.body)
    }

    private suspend fun writeDocument(path: String, fields: JSONObject, condition: JSONObject) {
        val document = JSONObject().put("name", "$ROOT/$path").put("fields", fields)
        val write = JSONObject().put("update", document).put("currentDocument", condition)
        val body = JSONObject().put("writes", JSONArray().put(write))
        verifyStatus(send("POST", "$API/$ROOT:commit", body.toString()))
    }

    private suspend fun send(method: String, url: String, body: String? = null): HttpReply {
        suspend fun execute(access: String): HttpReply = withContext(Dispatchers.IO) {
            transport.execute(method, url, mapOf(
                "Authorization" to "Bearer $access", "Content-Type" to "application/json",
                "Accept" to "application/json",
            ), body)
        }
        val reply = execute(token(false))
        return if (reply.status == 401) execute(token(true)) else reply
    }

    private fun verifyStatus(reply: HttpReply) {
        if (reply.status in 200..299) return
        if (reply.status == 409 || code(reply) in CONFLICTS) throw Changed()
        if (reply.status == 403) throw PermissionDenied()
        throw IllegalStateException(CONNECTION_ERROR)
    }

    private fun code(reply: HttpReply): String =
        runCatching { JSONObject(reply.body).getJSONObject("error").getString("status") }.getOrDefault("")

    private open class RejectedWrite(message: String) : IllegalStateException(message)
    private class Changed : RejectedWrite("تغيّرت البيانات أثناء المزامنة. أعد المحاولة.")
    private class PermissionDenied : RejectedWrite(CONNECTION_ERROR)

    private data class Manifest(val revision: Int, val upload: String, val chunkCount: Int, val byteCount: Int, val hash: String) {
        companion object {
            fun decode(document: JSONObject, dataset: ProgressDataset): Manifest {
                val fields = document.getJSONObject("fields")
                require(fields.length() == 7)
                fun number(name: String) = fields.getJSONObject(name).getString("integerValue").toInt()
                fun string(name: String) = fields.getJSONObject(name).getString("stringValue")
                val revision = number("revision")
                val upload = string("uploadId")
                val count = number("chunkCount")
                val bytes = number("byteCount")
                val hash = string("sha256")
                require(number("schemaVersion") == 1 && string("dataset") == dataset.path && revision > 0)
                require(count in 1..MAX_CHUNKS && bytes > (count - 1) * CHUNK_SIZE && bytes <= count * CHUNK_SIZE)
                require(UPLOAD_PATTERN.matches(upload) && HASH_PATTERN.matches(hash))
                return Manifest(revision, upload, count, bytes, hash)
            }
        }
    }

    private fun validate(dataset: ProgressDataset, snapshot: JSONObject) {
        require(snapshot.keys().asSequence().toSet() == dataset.tables.toSet())
        for (table in dataset.tables) {
            val rows = snapshot.getJSONArray(table)
            for (index in 0 until rows.length()) {
                val row = rows.getJSONArray(index)
                require(row.length() == SnapshotIO.columns.getValue(table).size)
                if (table == "memorization_meta") {
                    require(row.getString(0) in setOf("milestones_seen", "quran_completed_at"))
                }
                for (column in 0 until row.length()) {
                    val value = row.get(column)
                    require(value === JSONObject.NULL || (value is String && value.length <= 256 * 1024 && '\u0000' !in value))
                }
            }
        }
    }

    private fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256")
        .digest(bytes).joinToString("") { "%02x".format(it) }
    private fun chunkPath(path: String, upload: String, index: Int) =
        "$path/uploads/$upload/chunks/${index.toString().padStart(2, '0')}"
    private fun int(value: Int) = JSONObject().put("integerValue", value.toString())
    private fun text(value: String) = JSONObject().put("stringValue", value)
}
