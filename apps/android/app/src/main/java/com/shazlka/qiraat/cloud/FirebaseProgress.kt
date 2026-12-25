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
        private const val COMPACTION_THRESHOLD = 20
        private const val DELETE_BATCH = 50
        private const val ROOT = "projects/qiraat-mobile-sync/databases/(default)/documents"
        private const val API = "https://firestore.googleapis.com/v1"
        private const val CONNECTION_ERROR = "تعذر الاتصال بالمزامنة. تقدّمك محفوظ على الجهاز."
        private val UID_PATTERN = Regex("[a-zA-Z0-9_-]{1,128}")
        private val UPLOAD_PATTERN = Regex("[a-f0-9]{32}")
        private val HASH_PATTERN = Regex("[a-f0-9]{64}")
        private val CONFLICTS = setOf("FAILED_PRECONDITION", "ALREADY_EXISTS", "ABORTED")
    }

    internal data class Manifest(
        val schemaVersion: Int,
        val revision: Int,
        val baseRevision: Int,
        val upload: String,
        val chunkCount: Int,
        val byteCount: Int,
        val hash: String,
        val deltaCount: Int,
        val updateTime: String?,
    ) {
        companion object {
            fun decode(document: JSONObject, dataset: ProgressDataset): Manifest {
                val fields = document.getJSONObject("fields")
                val updateTime = document.optString("updateTime").takeIf { it.isNotEmpty() }
                fun number(name: String) = fields.getJSONObject(name).getString("integerValue").toInt()
                fun string(name: String) = fields.getJSONObject(name).getString("stringValue")
                val schema = number("schemaVersion")
                val revision = number("revision")
                val upload = string("uploadId")
                val count = number("chunkCount")
                val bytes = number("byteCount")
                val hash = string("sha256")
                require(string("dataset") == dataset.path && revision > 0)
                return when (schema) {
                    1 -> {
                        require(fields.length() == 7)
                        require(count in 1..MAX_CHUNKS && bytes > (count - 1) * CHUNK_SIZE && bytes <= count * CHUNK_SIZE)
                        require(UPLOAD_PATTERN.matches(upload) && HASH_PATTERN.matches(hash))
                        Manifest(1, revision, revision, upload, count, bytes, hash, 0, updateTime)
                    }
                    2 -> {
                        require(fields.length() == 9)
                        val baseRev = number("baseRevision")
                        val deltaCount = number("deltaCount")
                        require(baseRev in 0..revision && deltaCount == revision - baseRev && deltaCount in 0..30)
                        if (baseRev == 0) {
                            require(upload.isEmpty() && hash.isEmpty() && count == 0 && bytes == 0)
                        } else {
                            require(count in 1..MAX_CHUNKS && bytes > (count - 1) * CHUNK_SIZE && bytes <= count * CHUNK_SIZE)
                            require(UPLOAD_PATTERN.matches(upload) && HASH_PATTERN.matches(hash))
                        }
                        Manifest(2, revision, baseRev, upload, count, bytes, hash, deltaCount, updateTime)
                    }
                    else -> error("Unsupported manifest schemaVersion=$schema")
                }
            }
        }
    }

    internal data class ReadOutcome(
        val revision: Int,
        val snapshot: ProgressSnapshot?,
        val unchanged: Boolean,
        val manifest: Manifest?,
    )

    internal data class WriteOutcome(
        val revision: Int,
        val manifest: Manifest?,
        val usedV2: Boolean,
    )

    private val ownerPath = "users/$uid/progress"

    init {
        require(UID_PATTERN.matches(uid) && !(uid.startsWith("__") && uid.endsWith("__")))
    }

    suspend fun readMeta(): Map<ProgressDataset, Int>? = withContext(Dispatchers.IO) {
        val reply = send("GET", "$API/$ROOT/$ownerPath/meta")
        if (reply.status == 404 || reply.status == 403) return@withContext null
        verifyStatus(reply)
        val doc = JSONObject(reply.body)
        val fields = doc.optJSONObject("fields") ?: return@withContext null
        val schema = fields.optJSONObject("schemaVersion")?.optString("integerValue")?.toIntOrNull()
        if (schema != 2) return@withContext null
        val khatmaRev = fields.optJSONObject("khatmaRev")?.optString("integerValue")?.toIntOrNull() ?: 0
        val memRev = fields.optJSONObject("memorizationRev")?.optString("integerValue")?.toIntOrNull() ?: 0
        mapOf(ProgressDataset.KHATMA to khatmaRev, ProgressDataset.MEMORIZATION to memRev)
    }

    /** Convenience JSON entrypoint kept compatible with existing callers/tests. */
    suspend fun read(dataset: ProgressDataset, known: Int): JSONObject {
        val outcome = readResult(dataset, known, null)
        return JSONObject().put("revision", outcome.revision).apply {
            if (outcome.unchanged) put("unchanged", true)
            if (outcome.snapshot != null) put("snapshot", dataset.encode(outcome.snapshot))
        }
    }

    suspend fun readResult(
        dataset: ProgressDataset,
        known: Int,
        knownSnapshot: ProgressSnapshot?,
    ): ReadOutcome = withContext(Dispatchers.IO) {
        val path = "$ownerPath/${dataset.path}"
        val document = get(path) ?: return@withContext ReadOutcome(0, null, false, null)
        val manifest = Manifest.decode(document, dataset)
        if (manifest.revision == known) {
            return@withContext ReadOutcome(manifest.revision, null, true, manifest)
        }

        if (manifest.schemaVersion == 2 && knownSnapshot != null && known > 0 &&
            known >= manifest.baseRevision && known < manifest.revision
        ) {
            val incremental = tryReadDeltaChain(dataset, path, known, manifest.revision, knownSnapshot)
            if (incremental != null) {
                return@withContext ReadOutcome(manifest.revision, incremental, false, manifest)
            }
        }

        var snapshot = if (manifest.schemaVersion == 1 || manifest.baseRevision > 0) {
            val buffer = ByteArrayOutputStream(manifest.byteCount)
            repeat(manifest.chunkCount) { index ->
                val bytes = getPayload(chunkPath(path, manifest.upload, index))
                require(bytes.size == minOf(CHUNK_SIZE, manifest.byteCount - buffer.size()))
                buffer.write(bytes)
            }
            val bytes = buffer.toByteArray()
            require(digest(bytes) == manifest.hash)
            val rawJson = WireCompression.decompress(bytes)
            val text = Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(rawJson)).toString()
            val decoded = dataset.decode(JSONObject(text))
            if (decoded.keys == dataset.tables.toSet()) {
                ProgressDeltaCodec.validate(dataset, decoded)
            } else if (manifest.schemaVersion == 2 && manifest.revision > manifest.baseRevision) {
                // A delta cannot be applied safely to an incomplete base. Refetch/retry without
                // ever interpreting absent tables as empty replacements.
                throw Changed()
            }
            decoded
        } else {
            ProgressDeltaCodec.emptySnapshot(dataset)
        }

        if (manifest.schemaVersion == 2 && manifest.revision > manifest.baseRevision) {
            snapshot = tryReadDeltaChain(dataset, path, manifest.baseRevision, manifest.revision, snapshot)
                ?: throw Changed()
        }

        ReadOutcome(manifest.revision, snapshot, false, manifest)
    }

    private suspend fun tryReadDeltaChain(
        dataset: ProgressDataset,
        path: String,
        fromRevision: Int,
        toRevision: Int,
        initial: ProgressSnapshot,
    ): ProgressSnapshot? {
        var current = initial
        for (rev in (fromRevision + 1)..toRevision) {
            val doc = get(deltaPath(path, rev)) ?: return null
            val fields = doc.getJSONObject("fields")
            require(fields.length() == 6)
            require(fields.getJSONObject("schemaVersion").getString("integerValue").toInt() == 2)
            require(fields.getJSONObject("revision").getString("integerValue").toInt() == rev)
            require(fields.getJSONObject("parentRevision").getString("integerValue").toInt() == rev - 1)
            val baseHash = fields.getJSONObject("baseHash").getString("stringValue")
            val targetHash = fields.getJSONObject("targetHash").getString("stringValue")
            require(HASH_PATTERN.matches(baseHash) && HASH_PATTERN.matches(targetHash))
            current = ProgressDeltaCodec.writersBase(dataset, current, baseHash) ?: return null
            val encodedPayload = fields.getJSONObject("payload").getString("bytesValue")
            val compressed = Base64.decode(encodedPayload, Base64.DEFAULT)
            val jsonBytes = WireCompression.decompress(compressed)
            val delta = ProgressDelta.fromJson(JSONObject(String(jsonBytes, Charsets.UTF_8)))
            val next = ProgressDeltaCodec.applying(dataset, delta, current)
            if (!ProgressDeltaCodec.hashMatches(dataset, next, targetHash)) return null
            current = next
        }
        return current
    }

    suspend fun write(dataset: ProgressDataset, value: JSONObject, revision: Int): Int {
        val snapshot = dataset.decode(value)
        return writeDelta(dataset, snapshot, previousSnapshot = null, cachedManifest = null, revision = revision, allowV2 = true).revision
    }

    suspend fun writeDelta(
        dataset: ProgressDataset,
        snapshot: ProgressSnapshot,
        previousSnapshot: ProgressSnapshot?,
        cachedManifest: Manifest?,
        revision: Int,
        allowV2: Boolean = true,
    ): WriteOutcome = withContext(Dispatchers.IO) {
        require(revision in 0 until Int.MAX_VALUE)
        ProgressDeltaCodec.validate(dataset, snapshot)
        val path = "$ownerPath/${dataset.path}"

        val existingManifest: Manifest?
        if (cachedManifest != null && cachedManifest.revision == revision) {
            existingManifest = cachedManifest
        } else {
            val doc = get(path)
            existingManifest = doc?.let { Manifest.decode(it, dataset) }
            if ((existingManifest?.revision ?: 0) != revision) throw Changed()
        }

        if (allowV2 && (existingManifest == null || existingManifest.schemaVersion == 2)) {
            try {
                return@withContext writeV2(dataset, path, snapshot, previousSnapshot, existingManifest, revision)
            } catch (_: RulesFallback) {
                // Fall back to v1 if Firestore rules have not been updated to v2 yet.
            }
        } else if (allowV2 && existingManifest?.schemaVersion == 1) {
            try {
                return@withContext writeV2Checkpoint(dataset, path, snapshot, existingManifest, revision)
            } catch (_: RulesFallback) {
                // Fall back cleanly to v1.
            }
        }

        val v1Rev = writeV1(dataset, path, snapshot, existingManifest?.updateTime, revision)
        WriteOutcome(v1Rev, null, false)
    }

    private suspend fun writeV2(
        dataset: ProgressDataset,
        path: String,
        snapshot: ProgressSnapshot,
        previousSnapshot: ProgressSnapshot?,
        existingManifest: Manifest?,
        revision: Int,
    ): WriteOutcome {
        val baseForDelta = previousSnapshot ?: if (revision == 0) ProgressDeltaCodec.emptySnapshot(dataset) else null
        val deltaCount = existingManifest?.deltaCount ?: 0

        if (baseForDelta != null && deltaCount < COMPACTION_THRESHOLD) {
            val delta = ProgressDeltaCodec.diff(dataset, baseForDelta, snapshot)
            val rawDeltaBytes = delta.toJson().toString().toByteArray(Charsets.UTF_8)
            val compressedDelta = WireCompression.compress(rawDeltaBytes)
            if (compressedDelta.size <= CHUNK_SIZE) {
                val next = revision + 1
                val baseHash = ProgressDeltaCodec.fingerprint(dataset, baseForDelta)
                val targetHash = ProgressDeltaCodec.fingerprint(dataset, snapshot)
                if (!stageDeltaDocument(dataset, path, next, baseHash, targetHash, compressedDelta)) {
                    val saved = writeV2Checkpoint(dataset, path, snapshot, existingManifest, revision)
                    deleteDocuments(listOf("$ROOT/${deltaPath(path, next)}"))
                    return saved
                }

                val baseRev = existingManifest?.baseRevision ?: 0
                val draftManifest = Manifest(
                    schemaVersion = 2,
                    revision = next,
                    baseRevision = baseRev,
                    upload = existingManifest?.upload.orEmpty(),
                    chunkCount = existingManifest?.chunkCount ?: 0,
                    byteCount = existingManifest?.byteCount ?: 0,
                    hash = existingManifest?.hash.orEmpty(),
                    deltaCount = deltaCount + 1,
                    updateTime = null,
                )
                val newTime = commitManifestV2(dataset, path, draftManifest, existingManifest?.updateTime, revision)
                return WriteOutcome(next, draftManifest.copy(updateTime = newTime), true)
            }
        }

        return writeV2Checkpoint(dataset, path, snapshot, existingManifest, revision)
    }

    private suspend fun writeV2Checkpoint(
        dataset: ProgressDataset,
        path: String,
        snapshot: ProgressSnapshot,
        existingManifest: Manifest?,
        revision: Int,
    ): WriteOutcome {
        val rawBytes = dataset.encode(snapshot).toString().toByteArray(Charsets.UTF_8)
        val bytes = WireCompression.compress(rawBytes)
        require(bytes.size in 1..CHUNK_SIZE * MAX_CHUNKS)
        val hash = digest(bytes)
        val next = revision + 1
        val upload = digest("qiraat-native-v2:${dataset.path}:$next:$hash".toByteArray()).take(32)
        val count = (bytes.size + CHUNK_SIZE - 1) / CHUNK_SIZE

        stageChunks(path, upload, bytes, count, checkRulesFallback = true)

        val draftManifest = Manifest(
            schemaVersion = 2,
            revision = next,
            baseRevision = next,
            upload = upload,
            chunkCount = count,
            byteCount = bytes.size,
            hash = hash,
            deltaCount = 0,
            updateTime = null,
        )
        val newTime = commitManifestV2(dataset, path, draftManifest, existingManifest?.updateTime, revision)
        if (existingManifest != null) {
            cleanupOldArtifacts(path, existingManifest, revision)
        }
        return WriteOutcome(next, draftManifest.copy(updateTime = newTime), true)
    }

    private suspend fun writeV1(
        dataset: ProgressDataset,
        path: String,
        snapshot: ProgressSnapshot,
        existingUpdateTime: String?,
        revision: Int,
    ): Int {
        val bytes = dataset.encode(snapshot).toString().toByteArray(Charsets.UTF_8)
        require(bytes.size in 1..CHUNK_SIZE * MAX_CHUNKS)
        val hash = digest(bytes)
        val next = revision + 1
        val upload = digest("qiraat-native-v1:${dataset.path}:$next:$hash".toByteArray()).take(32)
        val count = (bytes.size + CHUNK_SIZE - 1) / CHUNK_SIZE

        stageChunks(path, upload, bytes, count, checkRulesFallback = false)

        val condition = if (revision > 0 && !existingUpdateTime.isNullOrEmpty()) {
            JSONObject().put("updateTime", existingUpdateTime)
        } else {
            JSONObject().put("exists", false)
        }
        val fields = JSONObject()
            .put("schemaVersion", int(1)).put("dataset", text(dataset.path))
            .put("revision", int(next)).put("uploadId", text(upload))
            .put("chunkCount", int(count)).put("byteCount", int(bytes.size)).put("sha256", text(hash))
        try {
            writeSingleDocument(path, fields, condition)
        } catch (failure: PermissionDenied) {
            val latest = get(path)
            if (latest != null && Manifest.decode(latest, dataset).revision != revision) throw Changed()
            throw failure
        }
        return next
    }

    /**
     * Stores the delta for [revision]. Returns false when an upload that was cut off before its commit left a
     * different delta there: the rules never let it be overwritten, so only a checkpoint, which does not use that
     * document, can publish this revision. Deleting it first would be unsafe, as another device may be about to
     * commit it; the checkpoint's own commit fails instead if that happens.
     */
    private suspend fun stageDeltaDocument(
        dataset: ProgressDataset,
        path: String,
        revision: Int,
        baseHash: String,
        targetHash: String,
        payload: ByteArray,
    ): Boolean {
        val docPath = deltaPath(path, revision)
        val encoded = Base64.encodeToString(payload, Base64.NO_WRAP)
        val fields = JSONObject()
            .put("schemaVersion", int(2))
            .put("revision", int(revision))
            .put("parentRevision", int(revision - 1))
            .put("baseHash", text(baseHash))
            .put("targetHash", text(targetHash))
            .put("payload", JSONObject().put("bytesValue", encoded))
        val absent = JSONObject().put("exists", false)
        try {
            writeSingleDocument(docPath, fields, absent)
        } catch (failure: RejectedWrite) {
            val saved = runCatching { get(docPath) }.getOrNull()
            if (saved != null) {
                val sf = saved.getJSONObject("fields")
                val sameBase = sf.optJSONObject("baseHash")?.optString("stringValue") == baseHash
                val sameTarget = sf.optJSONObject("targetHash")?.optString("stringValue") == targetHash
                val sameBytes = Base64.decode(sf.getJSONObject("payload").getString("bytesValue"), Base64.DEFAULT)
                    .contentEquals(payload)
                if (sameBase && sameTarget && sameBytes) return true
                val published = get(path)?.let { Manifest.decode(it, dataset).revision } ?: 0
                if (published != revision - 1) throw Changed()
                return false
            }
            if (failure is PermissionDenied) throw RulesFallback()
            throw failure
        }
        return true
    }

    private suspend fun stageChunks(
        path: String,
        upload: String,
        bytes: ByteArray,
        count: Int,
        checkRulesFallback: Boolean,
    ) {
        val absent = JSONObject().put("exists", false)
        repeat(count) { index ->
            val start = index * CHUNK_SIZE
            val payload = bytes.copyOfRange(start, minOf(start + CHUNK_SIZE, bytes.size))
            val chunkPath = chunkPath(path, upload, index)
            val fields = JSONObject().put("payload", JSONObject().put("bytesValue", Base64.encodeToString(payload, Base64.NO_WRAP)))
            try {
                writeSingleDocument(chunkPath, fields, absent)
            } catch (failure: RejectedWrite) {
                val existingPayload = runCatching { getPayload(chunkPath) }.getOrNull()
                if (existingPayload != null && existingPayload.contentEquals(payload)) {
                    return@repeat
                }
                if (checkRulesFallback && failure is PermissionDenied) throw RulesFallback()
                throw failure
            }
        }
    }

    private suspend fun commitManifestV2(
        dataset: ProgressDataset,
        path: String,
        newManifest: Manifest,
        existingUpdateTime: String?,
        expectedOldRevision: Int,
    ): String? {
        val condition = if (expectedOldRevision > 0 && !existingUpdateTime.isNullOrEmpty()) {
            JSONObject().put("updateTime", existingUpdateTime)
        } else {
            JSONObject().put("exists", false)
        }
        val fields = JSONObject()
            .put("schemaVersion", int(2))
            .put("dataset", text(dataset.path))
            .put("revision", int(newManifest.revision))
            .put("baseRevision", int(newManifest.baseRevision))
            .put("uploadId", text(newManifest.upload))
            .put("chunkCount", int(newManifest.chunkCount))
            .put("byteCount", int(newManifest.byteCount))
            .put("sha256", text(newManifest.hash))
            .put("deltaCount", int(newManifest.deltaCount))

        val metaField = if (dataset == ProgressDataset.KHATMA) "khatmaRev" else "memorizationRev"
        val metaFields = JSONObject()
            .put("schemaVersion", int(2))
            .put(metaField, int(newManifest.revision))

        val manifestWrite = JSONObject()
            .put("update", JSONObject().put("name", "$ROOT/$path").put("fields", fields))
            .put("currentDocument", condition)
        val metaWrite = JSONObject()
            .put("update", JSONObject().put("name", "$ROOT/$ownerPath/meta").put("fields", metaFields))
            .put("updateMask", JSONObject().put("fieldPaths", JSONArray().put("schemaVersion").put(metaField)))
        val body = JSONObject().put("writes", JSONArray().put(manifestWrite).put(metaWrite))

        return try {
            val reply = send("POST", "$API/$ROOT:commit", body.toString())
            verifyStatus(reply)
            runCatching {
                JSONObject(reply.body).optJSONArray("writeResults")?.optJSONObject(0)?.optString("updateTime")
                    ?.takeIf { it.isNotEmpty() }
            }.getOrNull()
        } catch (failure: PermissionDenied) {
            val latest = runCatching { get(path) }.getOrNull()
            if (latest != null && Manifest.decode(latest, dataset).revision != expectedOldRevision) throw Changed()
            throw RulesFallback()
        }
    }

    private suspend fun cleanupOldArtifacts(path: String, oldManifest: Manifest, upToRevision: Int) {
        val deleteNames = mutableListOf<String>()
        if (oldManifest.chunkCount > 0 && oldManifest.upload.isNotEmpty()) {
            repeat(oldManifest.chunkCount) { index ->
                deleteNames.add("$ROOT/${chunkPath(path, oldManifest.upload, index)}")
            }
        }
        val startRev = maxOf(1, oldManifest.baseRevision + 1)
        if (startRev <= upToRevision) {
            for (rev in startRev..upToRevision) {
                deleteNames.add("$ROOT/${deltaPath(path, rev)}")
            }
        }
        deleteDocuments(deleteNames)
    }

    /** Best effort: a document that stays behind only takes space. */
    private suspend fun deleteDocuments(names: List<String>) {
        // Every old chunk and delta goes, in batches of 50 (a full checkpoint plus its deltas can exceed one batch).
        for (batch in names.chunked(DELETE_BATCH)) {
            val writes = JSONArray()
            for (name in batch) writes.put(JSONObject().put("delete", name))
            runCatching { send("POST", "$API/$ROOT:commit", JSONObject().put("writes", writes).toString()) }
        }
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

    private suspend fun writeSingleDocument(path: String, fields: JSONObject, condition: JSONObject) {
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

    internal open class RejectedWrite(message: String) : IllegalStateException(message)
    internal class Changed : RejectedWrite("تغيّرت البيانات أثناء المزامنة. أعد المحاولة.")
    private class PermissionDenied : RejectedWrite(CONNECTION_ERROR)
    private class RulesFallback : IllegalStateException()

    private fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256")
        .digest(bytes).joinToString("") { "%02x".format(it) }
    private fun chunkPath(path: String, upload: String, index: Int) =
        "$path/uploads/$upload/chunks/${index.toString().padStart(2, '0')}"
    private fun deltaPath(path: String, revision: Int) = "$path/deltas/$revision"
    private fun int(value: Int) = JSONObject().put("integerValue", value.toString())
    private fun text(value: String) = JSONObject().put("stringValue", value)
}
