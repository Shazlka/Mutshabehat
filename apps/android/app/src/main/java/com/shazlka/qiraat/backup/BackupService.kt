package com.shazlka.qiraat.backup

import com.shazlka.qiraat.core.AyahKey
import com.shazlka.qiraat.core.QiraatNotes
import com.shazlka.qiraat.core.QiraatNotesStore
import com.shazlka.qiraat.memorization.*
import com.shazlka.qiraat.reading.ReadingStore
import com.shazlka.qiraat.mutshabehat.MutshabehatStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.UUID

class BackupService(
    val memorizationStore: MemorizationStore,
    val readingStore: ReadingStore,
    val mutshabehatStore: MutshabehatStore,
    val qiraatNotes: QiraatNotes? = null,
) {
    companion object {
        fun formatInstant(instant: Instant?): String? {
            return instant?.toString()
        }

        fun parseInstant(str: String?): Instant? {
            if (str == null || str == "null" || str.isBlank()) return null
            return runCatching { Instant.parse(str) }.getOrNull()
        }
    }

    fun buildCurrentMemorizationExport(): MemorizationExport {
        val records = memorizationStore.allRecords.values.toList()
        val batches = memorizationStore.database.batches(Int.MAX_VALUE, 0).asReversed()
        val events = batches.flatMap { memorizationStore.database.events(it.id) }

        return MemorizationExport(
            formatVersion = 1,
            exportedAt = Instant.now(),
            deviceID = memorizationStore.database.deviceID,
            records = records,
            batches = batches,
            events = events,
            goals = memorizationStore.goals,
            meta = memorizationStore.database.allMeta(),
        )
    }

    fun exportMemorizationToJson(): String {
        val export = buildCurrentMemorizationExport()
        return serializeExport(export)
    }

    fun serializeExport(export: MemorizationExport): String {
        val json = JSONObject()
        json.put("formatVersion", export.formatVersion)
        json.put("exportedAt", MemorizationJson.date(export.exportedAt))
        json.put("deviceID", export.deviceID)

        val recordsArr = JSONArray()
        for (r in export.records) recordsArr.put(MemorizationJson.record(r))
        json.put("records", recordsArr)

        val batchesArr = JSONArray()
        for (b in export.batches) {
            val bObj = JSONObject()
            bObj.put("id", b.id.toString())
            bObj.put("createdAt", MemorizationJson.date(b.createdAt))
            bObj.put("kind", b.kind.value)
            bObj.put("label", b.label)
            bObj.put("scopeJSON", b.scopeJSON)
            bObj.put("ayahCount", b.ayahCount)
            bObj.put("deviceID", b.deviceID)
            bObj.put("countsForStreak", b.countsForStreak)
            bObj.put("gainAyahs", b.gainAyahs)
            bObj.put("undoneAt", b.undoneAt?.let(MemorizationJson::date))
            bObj.put("undoesBatchID", b.undoesBatchID?.toString())
            batchesArr.put(bObj)
        }
        json.put("batches", batchesArr)

        val eventsArr = JSONArray()
        for (e in export.events) {
            val eObj = JSONObject()
            eObj.put("batchID", e.batchID.toString())
            eObj.put("surah", e.surah)
            eObj.put("ayah", e.ayah)
            eObj.put("at", MemorizationJson.date(e.at))
            eObj.put("before", e.before?.let(MemorizationJson::record))
            eObj.put("after", MemorizationJson.record(e.after))
            eventsArr.put(eObj)
        }
        json.put("events", eventsArr)

        val metaObj = JSONObject()
        for ((k, v) in export.meta) {
            metaObj.put(k, v)
        }
        json.put("meta", metaObj)
        val goalsArr = JSONArray()
        for (goal in export.goals) goalsArr.put(MemorizationGoalCodec.encode(goal))
        json.put("goals", goalsArr)

        return json.toString(2)
    }

    fun parseExport(jsonStr: String): MemorizationExport {
        val root = JSONObject(jsonStr)
        val formatVersion = root.optInt("formatVersion", 1)
        val exportedAt = parseInstant(root.getString("exportedAt")) ?: Instant.now()
        val deviceID = root.optString("deviceID", "unknown")

        val recordsList = mutableListOf<AyahMemorizationRecord>()
        val recordsArr = root.optJSONArray("records")
        if (recordsArr != null) {
            for (i in 0 until recordsArr.length()) {
                val obj = recordsArr.getJSONObject(i)
                val surah = obj.getInt("surah")
                val ayah = obj.getInt("ayah")
                val status = MemorizationStatus.from(obj.getInt("status"))
                val strength = ReviewStrength.from(obj.getInt("reviewStrength"))
                val isLearning = obj.optBoolean("isCurrentlyLearning", false)
                val firstMem = parseInstant(obj.optString("firstMemorizedAt"))
                val lastStatus = parseInstant(obj.optString("lastStatusChangedAt"))
                val lastRev = parseInstant(obj.optString("lastReviewedAt"))
                val nextRev = parseInstant(obj.optString("nextReviewAt"))
                val reviewCount = obj.optInt("reviewCount", 0)
                val succCount = obj.optInt("successfulReviewCount", 0)
                val consec = obj.optInt("consecutiveSuccessfulReviews", 0)
                val errCount = obj.optInt("errorCount", 0)
                val updatedAt = parseInstant(obj.getString("updatedAt")) ?: Instant.now()

                recordsList.add(
                    AyahMemorizationRecord(
                        surah = surah,
                        ayah = ayah,
                        status = status,
                        reviewStrength = strength,
                        isCurrentlyLearning = isLearning,
                        firstMemorizedAt = firstMem,
                        lastStatusChangedAt = lastStatus,
                        lastReviewedAt = lastRev,
                        nextReviewAt = nextRev,
                        reviewCount = reviewCount,
                        successfulReviewCount = succCount,
                        consecutiveSuccessfulReviews = consec,
                        errorCount = errCount,
                        updatedAt = updatedAt,
                    )
                )
            }
        }

        val batchesList = mutableListOf<BatchRecord>()
        val batchesArr = root.optJSONArray("batches")
        if (batchesArr != null) {
            for (i in 0 until batchesArr.length()) {
                val obj = batchesArr.getJSONObject(i)
                val id = UUID.fromString(obj.getString("id"))
                val createdAt = parseInstant(obj.getString("createdAt")) ?: Instant.now()
                val kind = BatchKind.from(obj.getString("kind"))
                val label = obj.optString("label", "")
                val scopeJSON = obj.optString("scopeJSON", "{}")
                val ayahCount = obj.optInt("ayahCount", 0)
                val devId = obj.optString("deviceID", "unknown")
                val streak = obj.optBoolean("countsForStreak", false)
                val gain = obj.optInt("gainAyahs", 0)
                val undoneAt = parseInstant(obj.optString("undoneAt"))
                val undoesID = obj.optString("undoesBatchID")?.takeIf { it.isNotBlank() && it != "null" }?.let { UUID.fromString(it) }

                batchesList.add(
                    BatchRecord(id, createdAt, kind, label, scopeJSON, ayahCount, devId, streak, gain, undoneAt, undoesID)
                )
            }
        }

        val eventsList = mutableListOf<ChangeEvent>()
        val invalidHistoryBatchIDs = mutableSetOf<UUID>()
        val eventsArr = root.optJSONArray("events")
        if (eventsArr != null) {
            for (i in 0 until eventsArr.length()) {
                val obj = eventsArr.getJSONObject(i)
                val bid = UUID.fromString(obj.getString("batchID"))
                val surah = obj.getInt("surah")
                val ayah = obj.getInt("ayah")
                val at = parseInstant(obj.getString("at")) ?: Instant.now()
                // Backup files from older Android builds list events without their rows.
                val before = obj.optJSONObject("before")?.let { MemorizationJson.parseRecord(it) }
                val parsedAfter = obj.optJSONObject("after")?.let { MemorizationJson.parseRecord(it) }
                if (parsedAfter == null || (obj.has("before") && before == null)) {
                    invalidHistoryBatchIDs.add(bid)
                }
                val after = parsedAfter ?: AyahMemorizationRecord.blank(AyahKey(surah, ayah), at)
                eventsList.add(ChangeEvent(bid, surah, ayah, at, before, after))
            }
        }

        val eventCounts = eventsList.groupingBy { it.batchID }.eachCount()
        val wholeHistoryBatchIDs = batchesList.asSequence()
            .filter { it.id !in invalidHistoryBatchIDs && eventCounts.getOrDefault(it.id, 0) == it.ayahCount }
            .mapTo(linkedSetOf()) { it.id }

        val metaMap = mutableMapOf<String, String>()
        val metaObj = root.optJSONObject("meta")
        if (metaObj != null) {
            for (key in metaObj.keys()) {
                metaMap[key] = metaObj.getString(key)
            }
        }

        val goalsArr = root.optJSONArray("goals")
        val goalsList = if (goalsArr == null) emptyList() else {
            (0 until goalsArr.length()).mapNotNull { MemorizationGoalCodec.decode(goalsArr.getJSONObject(it).toString()) }
        }

        return MemorizationExport(
            formatVersion = formatVersion,
            exportedAt = exportedAt,
            deviceID = deviceID,
            records = recordsList,
            batches = batchesList,
            events = eventsList,
            goals = goalsList,
            meta = metaMap,
            wholeHistoryBatchIDs = wholeHistoryBatchIDs,
        )
    }

    fun importMemorizationJson(jsonStr: String, mode: MemorizationRestoreMode) {
        val incoming = parseExport(jsonStr)
        val finalExport = if (mode == MemorizationRestoreMode.MERGE) {
            val local = buildCurrentMemorizationExport()
            MemorizationMerge.merge(local, incoming)
        } else {
            incoming
        }

        val plan = BatchPlan(
            kind = BatchKind.IMPORT,
            label = if (mode == MemorizationRestoreMode.MERGE) "دمج استيراد الحفظ" else "استبدال الحفظ",
            scopeJSON = "{\"type\":\"import\"}",
            selectionCount = finalExport.records.size,
            changes = finalExport.records.map { AyahChange(it.key, memorizationStore.record(it.key), it) },
            countsForStreak = false,
            gainAyahs = 0,
        )
        // This phone keeps its own identity and database version.
        val meta = finalExport.meta - "device_id" - "schema_version"
        val restoresSettings = finalExport.goals.isNotEmpty() || meta.isNotEmpty()
        if (restoresSettings) memorizationStore.restoreGoalsAndMeta(finalExport.goals, meta)
        if (plan.changes.isNotEmpty() || !restoresSettings) memorizationStore.apply(plan)

        val historyBatches = incoming.batches.filter { it.id in incoming.wholeHistoryBatchIDs }
        val historyBatchIDs = historyBatches.mapTo(hashSetOf()) { it.id }
        memorizationStore.database.importHistory(
            historyBatches,
            incoming.events.filter { it.batchID in historyBatchIDs },
        )
    }

    suspend fun exportQiraatNotes(): ByteArray =
        requireNotNull(qiraatNotes) { "مفضلة وملاحظات القراءات غير متاحة." }.exportDatabase()

    /** Merge import, matching iOS: newer rows win and local rows absent from the file are retained. */
    suspend fun importQiraatNotes(data: ByteArray) {
        requireNotNull(qiraatNotes) { "مفضلة وملاحظات القراءات غير متاحة." }.importDatabase(data)
    }

    fun buildBackupManifest(folder: File): BackupManifest {
        val files = mutableListOf<BackupFileEntry>()
        val memoBytes = memorizationStore.database.databaseFile.takeIf { it.exists() }?.readBytes() ?: ByteArray(0)
        files.add(BackupFileEntry("memorization.sqlite", BackupHash.sha256Hex(memoBytes), memoBytes.size.toLong()))

        val readBytes = readingStore.databaseFile.takeIf { it.exists() }?.readBytes() ?: ByteArray(0)
        files.add(BackupFileEntry("reading.sqlite", BackupHash.sha256Hex(readBytes), readBytes.size.toLong()))

        val jsonBytes = exportMemorizationToJson().toByteArray(Charsets.UTF_8)
        files.add(BackupFileEntry("memorization.json", BackupHash.sha256Hex(jsonBytes), jsonBytes.size.toLong(), rowCount = memorizationStore.allRecords.size))

        return BackupManifest(
            formatVersion = 1,
            createdAt = Instant.now(),
            deviceID = memorizationStore.database.deviceID,
            appVersion = "0.4.0-phase4",
            files = files,
        )
    }
}
