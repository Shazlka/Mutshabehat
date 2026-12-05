package com.shazlka.qiraat.cloud

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.Deflater
import java.util.zip.Inflater

internal data class TableDelta(
    val upserts: List<List<String?>>,
    val deletes: List<List<String?>>,
) {
    val isEmpty: Boolean get() = upserts.isEmpty() && deletes.isEmpty()
}

internal data class ProgressDelta(
    val tables: Map<String, TableDelta>,
    val v: Int = 2,
) {
    val isEmpty: Boolean get() = tables.values.all { it.isEmpty }

    fun toJson(): JSONObject = JSONObject().apply {
        put("v", v)
        put("tables", JSONObject().apply {
            for ((table, delta) in tables) {
                if (delta.isEmpty) continue
                put(table, JSONObject().apply {
                    put("upserts", JSONArray().apply {
                        for (row in delta.upserts) put(JSONArray().apply { row.forEach { put(it ?: JSONObject.NULL) } })
                    })
                    put("deletes", JSONArray().apply {
                        for (key in delta.deletes) put(JSONArray().apply { key.forEach { put(it ?: JSONObject.NULL) } })
                    })
                })
            }
        })
    }

    companion object {
        fun fromJson(json: JSONObject): ProgressDelta {
            require(json.optInt("v") == 2)
            val tablesObj = json.getJSONObject("tables")
            val result = linkedMapOf<String, TableDelta>()
            for (table in tablesObj.keys()) {
                val obj = tablesObj.getJSONObject(table)
                fun readRows(name: String): List<List<String?>> {
                    val arr = obj.optJSONArray(name) ?: return emptyList()
                    return List(arr.length()) { i ->
                        val row = arr.getJSONArray(i)
                        List(row.length()) { j -> if (row.isNull(j)) null else row.getString(j) }
                    }
                }
                result[table] = TableDelta(readRows("upserts"), readRows("deletes"))
            }
            return ProgressDelta(result, 2)
        }
    }
}

internal object WireCompression {
    private val MAGIC = byteArrayOf(0x51, 0x5A, 0x44, 0x31) // "QZD1"
    private const val MAX_DECOMPRESSED_BYTES = 32 * 1024 * 1024

    fun compress(data: ByteArray): ByteArray {
        if (data.size <= 64) return data
        val deflater = Deflater(Deflater.DEFAULT_COMPRESSION, true)
        return try {
            deflater.setInput(data)
            deflater.finish()
            val out = ByteArrayOutputStream(data.size / 2 + 16)
            out.write(MAGIC)
            val buffer = ByteArray(8192)
            while (!deflater.finished()) {
                val count = deflater.deflate(buffer)
                if (count > 0) out.write(buffer, 0, count)
            }
            val result = out.toByteArray()
            if (result.size < data.size) result else data
        } finally {
            deflater.end()
        }
    }

    fun decompress(data: ByteArray): ByteArray {
        if (data.size < MAGIC.size || !MAGIC.indices.all { data[it] == MAGIC[it] }) return data
        val inflater = Inflater(true)
        return try {
            inflater.setInput(data, MAGIC.size, data.size - MAGIC.size)
            val out = ByteArrayOutputStream(minOf(data.size * 4, 65536))
            val buffer = ByteArray(8192)
            while (!inflater.finished()) {
                val count = inflater.inflate(buffer)
                if (count > 0) {
                    require(out.size() + count <= MAX_DECOMPRESSED_BYTES)
                    out.write(buffer, 0, count)
                } else if (inflater.needsInput()) {
                    break
                }
            }
            require(inflater.finished()) { "Incomplete compressed stream" }
            out.toByteArray()
        } finally {
            inflater.end()
        }
    }
}

internal object ProgressDeltaCodec {
    val primaryKeyColumns: Map<String, List<Int>> = mapOf(
        "khatmas" to listOf(0),
        "khatma_read_ayahs" to listOf(0, 1, 2),
        "reading_days" to listOf(0),
        "reading_days_legacy" to listOf(0),
        "reading_activity_events" to listOf(0),
        "reading_deletions" to listOf(0, 1, 2, 3, 4),
        "memorization_ayahs" to listOf(0, 1),
        "memorization_batches" to listOf(0),
        "memorization_events" to listOf(1, 2, 3),
        "memorization_goals" to listOf(0),
        "memorization_meta" to listOf(0),
    )

    private val allowedMeta = setOf("milestones_seen", "quran_completed_at")

    fun emptySnapshot(dataset: ProgressDataset): ProgressSnapshot =
        dataset.tables.associateWith { emptyList<List<String?>>() }

    fun sortRows(rows: List<List<String?>>): List<List<String?>> = rows.sortedWith { a, b ->
        a.indices.firstNotNullOfOrNull { col ->
            a[col].orEmpty().compareTo(b[col].orEmpty()).takeIf { it != 0 }
        } ?: 0
    }

    /** Deterministic RFC 8259 JSON serializer shared identically across iOS and Android. */
    internal fun canonicalJson(
        dataset: ProgressDataset,
        snapshot: ProgressSnapshot,
        sortedKeys: Boolean = true,
        escapeSlash: Boolean = false,
    ): String {
        val sb = StringBuilder(256)
        sb.append('{')
        val keys = if (sortedKeys) dataset.tables.sorted() else dataset.tables
        keys.forEachIndexed { tableIdx, table ->
            if (tableIdx > 0) sb.append(',')
            appendJsonString(sb, table, escapeSlash)
            sb.append(":[")
            val rows = snapshot[table].orEmpty()
            rows.forEachIndexed { rowIdx, row ->
                if (rowIdx > 0) sb.append(',')
                sb.append('[')
                row.forEachIndexed { colIdx, cell ->
                    if (colIdx > 0) sb.append(',')
                    if (cell == null) sb.append("null") else appendJsonString(sb, cell, escapeSlash)
                }
                sb.append(']')
            }
            sb.append(']')
        }
        sb.append('}')
        return sb.toString()
    }

    private fun appendJsonString(sb: StringBuilder, value: String, escapeSlash: Boolean) {
        sb.append('"')
        var i = 0
        while (i < value.length) {
            val ch = value[i]
            when {
                ch == '"' -> sb.append("\\\"")
                ch == '\\' -> sb.append("\\\\")
                ch == '/' && escapeSlash -> sb.append("\\/")
                ch == '\b' -> sb.append("\\b")
                ch == '\u000C' -> sb.append("\\f")
                ch == '\n' -> sb.append("\\n")
                ch == '\r' -> sb.append("\\r")
                ch == '\t' -> sb.append("\\t")
                ch.code < 0x20 -> {
                    val hex = ch.code.toString(16).padStart(4, '0')
                    sb.append("\\u").append(hex)
                }
                else -> sb.append(ch)
            }
            i++
        }
        sb.append('"')
    }

    private fun sha256(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray()).joinToString("") { "%02x".format(it) }

    fun fingerprint(dataset: ProgressDataset, snapshot: ProgressSnapshot): String =
        sha256(canonicalJson(dataset, snapshot, sortedKeys = true, escapeSlash = false))

    fun hashMatches(dataset: ProgressDataset, snapshot: ProgressSnapshot, expected: String): Boolean {
        val candidates = if (dataset == ProgressDataset.KHATMA && snapshot["reading_deletions"].orEmpty().size > 1) {
            val byDeletedAt = snapshot["reading_deletions"].orEmpty().sortedBy { it.lastOrNull().orEmpty() }
            listOf(snapshot, snapshot + ("reading_deletions" to byDeletedAt))
        } else {
            listOf(snapshot)
        }
        for (candidate in candidates) {
            for (sorted in booleanArrayOf(true, false)) {
                for (escapeSlash in booleanArrayOf(false, true)) {
                    if (sha256(canonicalJson(dataset, candidate, sorted, escapeSlash)) == expected) {
                        return true
                    }
                }
            }
        }
        return false
    }

    /** iPhone and the database engine write a whole percentage as "100.0"; Android builds up to 0.4.17 wrote "100". */
    fun withPercentText(snapshot: ProgressSnapshot, decimal: Boolean): ProgressSnapshot {
        val rows = snapshot["khatmas"] ?: return snapshot
        return snapshot + ("khatmas" to rows.map { row ->
            val value = row.getOrNull(5) ?: return@map row
            val whole = value.removeSuffix(".0")
            if (whole.toLongOrNull() == null) row
            else row.toMutableList().also { it[5] = if (decimal) "$whole.0" else whole }
        })
    }

    /**
     * The snapshot a delta's writer computed it from: [current], or the form of it a phone held that wrote percentages
     * differently or could not store deletion records. Null when none matches. The caller still checks the target hash.
     */
    fun writersBase(dataset: ProgressDataset, current: ProgressSnapshot, expected: String): ProgressSnapshot? {
        if (hashMatches(dataset, current, expected)) return current
        if (dataset != ProgressDataset.KHATMA) return null
        val percents = listOf(current, withPercentText(current, true), withPercentText(current, false))
        return (percents + percents.map { it + ("reading_deletions" to emptyList()) })
            .firstOrNull { hashMatches(dataset, it, expected) }
    }

    fun rowKey(row: List<String?>, table: String): List<String?> =
        primaryKeyColumns.getValue(table).map { index -> row.getOrNull(index) }

    fun validate(dataset: ProgressDataset, snapshot: ProgressSnapshot) {
        require(snapshot.keys == dataset.tables.toSet())
        for (table in dataset.tables) {
            val colCount = SnapshotIO.columns.getValue(table).size
            for (row in snapshot.getValue(table)) {
                require(row.size == colCount)
                if (table == "memorization_meta") require(row.firstOrNull() in allowedMeta)
                for (value in row) {
                    require(value == null || (value.length <= 256 * 1024 && '\u0000' !in value))
                }
            }
        }
    }

    fun diff(dataset: ProgressDataset, base: ProgressSnapshot, target: ProgressSnapshot): ProgressDelta {
        validate(dataset, base)
        validate(dataset, target)
        val tableDeltas = linkedMapOf<String, TableDelta>()
        for (table in dataset.tables) {
            val baseMap = base.getValue(table).associateBy { rowKey(it, table) }
            val targetMap = target.getValue(table).associateBy { rowKey(it, table) }
            val upserts = mutableListOf<List<String?>>()
            for ((key, row) in targetMap) {
                if (baseMap[key] != row) upserts.add(row)
            }
            val deletes = mutableListOf<List<String?>>()
            for (key in baseMap.keys) {
                if (key !in targetMap) deletes.add(key)
            }
            if (upserts.isNotEmpty() || deletes.isNotEmpty()) {
                tableDeltas[table] = TableDelta(sortRows(upserts), sortRows(deletes))
            }
        }
        return ProgressDelta(tableDeltas, 2)
    }

    fun applying(dataset: ProgressDataset, delta: ProgressDelta, base: ProgressSnapshot): ProgressSnapshot {
        require(delta.v == 2)
        validate(dataset, base)
        val result = linkedMapOf<String, List<List<String?>>>()
        for (table in dataset.tables) {
            val map = base.getValue(table).associateBy { rowKey(it, table) }.toMutableMap()
            val change = delta.tables[table]
            if (change != null) {
                val keyCount = primaryKeyColumns.getValue(table).size
                for (key in change.deletes) {
                    require(key.size == keyCount)
                    map.remove(key)
                }
                val colCount = SnapshotIO.columns.getValue(table).size
                for (row in change.upserts) {
                    require(row.size == colCount)
                    if (table == "memorization_meta") require(row.firstOrNull() in allowedMeta)
                    for (value in row) {
                        require(value == null || (value.length <= 256 * 1024 && '\u0000' !in value))
                    }
                    map[rowKey(row, table)] = row
                }
            }
            result[table] = sortRows(map.values.toList())
        }
        return result
    }

    fun merge(
        dataset: ProgressDataset,
        base: ProgressSnapshot,
        local: ProgressSnapshot,
        remote: ProgressSnapshot,
    ): ProgressSnapshot {
        validate(dataset, base)
        validate(dataset, local)
        validate(dataset, remote)
        return when (dataset) {
            ProgressDataset.MEMORIZATION -> mergeMemorization(base, local, remote)
            ProgressDataset.KHATMA -> mergeKhatma(base, local, remote)
        }
    }

    private fun threeWayRows(
        base: List<List<String?>>,
        local: List<List<String?>>,
        remote: List<List<String?>>,
        table: String,
        resolveConflict: (List<String?>, List<String?>) -> List<String?>,
    ): List<List<String?>> {
        val baseMap = base.associateBy { rowKey(it, table) }
        val localMap = local.associateBy { rowKey(it, table) }
        val remoteMap = remote.associateBy { rowKey(it, table) }
        val allKeys = baseMap.keys + localMap.keys + remoteMap.keys
        val merged = mutableListOf<List<String?>>()
        for (key in allKeys) {
            val b = baseMap[key]
            val l = localMap[key]
            val r = remoteMap[key]
            val chosen = when {
                l == r -> l
                l == b -> r
                r == b -> l
                l != null && r != null -> resolveConflict(l, r)
                else -> l ?: r
            }
            if (chosen != null) merged.add(chosen)
        }
        return sortRows(merged)
    }

    private fun mergeMemorization(
        base: ProgressSnapshot,
        local: ProgressSnapshot,
        remote: ProgressSnapshot,
    ): ProgressSnapshot {
        val ayahs = threeWayRows(
            base.getValue("memorization_ayahs"),
            local.getValue("memorization_ayahs"),
            remote.getValue("memorization_ayahs"),
            "memorization_ayahs",
        ) { lRow, rRow ->
            val lUpdated = lRow[13]?.toLongOrNull() ?: 0L
            val rUpdated = rRow[13]?.toLongOrNull() ?: 0L
            when {
                lUpdated > rUpdated -> lRow
                else -> rRow
            }
        }

        val batches = threeWayRows(
            base.getValue("memorization_batches"),
            local.getValue("memorization_batches"),
            remote.getValue("memorization_batches"),
            "memorization_batches",
        ) { lRow, rRow ->
            val lUndone = lRow[9]
            val rUndone = rRow[9]
            when {
                lUndone == null && rUndone != null -> rRow
                rUndone == null && lUndone != null -> lRow
                (lUndone ?: "") >= (rUndone ?: "") -> lRow
                else -> rRow
            }
        }

        val rawEvents = threeWayRows(
            base.getValue("memorization_events"),
            local.getValue("memorization_events"),
            remote.getValue("memorization_events"),
            "memorization_events",
        ) { _, rRow -> rRow }

        // Deduplicate SQLite AUTOINCREMENT id (col 0) across offline batches created on different devices.
        val remoteIDs = remote.getValue("memorization_events").mapNotNull { row ->
            row[0]?.let { rowKey(row, "memorization_events") to it }
        }.toMap()
        val usedIDs = mutableSetOf<Long>()
        val eventsMutable = rawEvents.map { row ->
            val mutable = row.toMutableList()
            val key = rowKey(row, "memorization_events")
            val remId = remoteIDs[key]
            if (remId != null) {
                mutable[0] = remId
                remId.toLongOrNull()?.let { usedIDs.add(it) }
            }
            mutable
        }
        var nextID = (usedIDs.maxOrNull() ?: 0L) + 1L
        for (mutable in eventsMutable) {
            if (rowKey(mutable, "memorization_events") in remoteIDs) continue
            val existing = mutable[0]?.toLongOrNull()
            if (existing != null && existing > 0L && usedIDs.add(existing)) {
                if (existing >= nextID) nextID = existing + 1L
            } else {
                while (!usedIDs.add(nextID)) nextID++
                mutable[0] = nextID.toString()
                nextID++
            }
        }

        val goals = threeWayRows(
            base.getValue("memorization_goals"),
            local.getValue("memorization_goals"),
            remote.getValue("memorization_goals"),
            "memorization_goals",
        ) { _, rRow -> rRow }

        val meta = threeWayRows(
            base.getValue("memorization_meta"),
            local.getValue("memorization_meta"),
            remote.getValue("memorization_meta"),
            "memorization_meta",
        ) { lRow, rRow ->
            val key = lRow[0].orEmpty()
            val lVal = lRow[1].orEmpty()
            val rVal = rRow[1].orEmpty()
            when (key) {
                "milestones_seen" -> {
                    val union = (lVal.split(',') + rVal.split(',')).filter { it.isNotEmpty() }.toSortedSet().joinToString(",")
                    listOf(key, union)
                }
                "quran_completed_at" -> when {
                    lVal.isEmpty() -> rRow
                    rVal.isEmpty() -> lRow
                    else -> listOf(key, minOf(lVal, rVal))
                }
                else -> rRow
            }
        }

        return mapOf(
            "memorization_ayahs" to ayahs,
            "memorization_batches" to batches,
            "memorization_events" to sortRows(eventsMutable.map { it.toList() }),
            "memorization_goals" to goals,
            "memorization_meta" to meta,
        )
    }

    private fun mergeKhatma(
        base: ProgressSnapshot,
        local: ProgressSnapshot,
        remote: ProgressSnapshot,
    ): ProgressSnapshot {
        val alignedLocal = alignNewKhatmaIDs(base, local, remote)

        val khatmas = threeWayRows(
            base.getValue("khatmas"),
            alignedLocal.getValue("khatmas"),
            remote.getValue("khatmas"),
            "khatmas",
        ) { lRow, rRow ->
            val lComp = lRow[4] == "completed"
            val rComp = rRow[4] == "completed"
            val status = if (lComp || rComp) "completed" else (rRow[4] ?: lRow[4] ?: "active")
            val startedAt = minOf(lRow[2].orEmpty(), rRow[2].orEmpty())
            val completedAt = listOfNotNull(lRow[3], rRow[3]).filter { it.isNotEmpty() }.maxOrNull()
            val lPct = lRow[5]?.toDoubleOrNull() ?: 0.0
            val rPct = rRow[5]?.toDoubleOrNull() ?: 0.0
            val pctString = when {
                status == "completed" -> "100.0"
                lPct >= rPct -> lRow[5] ?: lPct.toString()
                else -> rRow[5] ?: rPct.toString()
            }
            listOf(rRow[0], rRow[1], startedAt, completedAt, status, pctString)
        }

        val deletions = threeWayRows(
            base.getValue("reading_deletions"),
            alignedLocal.getValue("reading_deletions"),
            remote.getValue("reading_deletions"),
            "reading_deletions",
        ) { lRow, rRow ->
            if (lRow[5].orEmpty() >= rRow[5].orEmpty()) lRow else rRow
        }

        var readAyahs = threeWayRows(
            base.getValue("khatma_read_ayahs"),
            alignedLocal.getValue("khatma_read_ayahs"),
            remote.getValue("khatma_read_ayahs"),
            "khatma_read_ayahs",
        ) { lRow, rRow ->
            if (lRow[4].orEmpty() >= rRow[4].orEmpty()) lRow else rRow
        }

        val khatmaNumById = khatmas.mapNotNull { row ->
            val id = row[0] ?: return@mapNotNull null
            val num = row[1] ?: return@mapNotNull null
            id to num
        }.toMap()
        val surahDeletions = mutableMapOf<Pair<String, String>, String>()
        val ayahDeletions = mutableMapOf<Triple<String, String, String>, String>()
        for (row in deletions) {
            val kind = row[0] ?: continue
            val num = row[1] ?: continue
            val surah = row[2] ?: continue
            val deletedAt = row[5] ?: continue
            if (kind == "surah") {
                val key = num to surah
                surahDeletions[key] = maxOf(surahDeletions[key].orEmpty(), deletedAt)
            } else if (kind == "ayah") {
                val ayah = row[3] ?: continue
                val key = Triple(num, surah, ayah)
                ayahDeletions[key] = maxOf(ayahDeletions[key].orEmpty(), deletedAt)
            }
        }
        if (surahDeletions.isNotEmpty() || ayahDeletions.isNotEmpty()) {
            readAyahs = readAyahs.filter { row ->
                val kid = row[0] ?: return@filter true
                val num = khatmaNumById[kid] ?: return@filter true
                val surah = row[1] ?: return@filter true
                val ayah = row[2] ?: return@filter true
                val readAt = row[4].orEmpty()
                val sd = surahDeletions[num to surah]
                if (sd != null && sd >= readAt) return@filter false
                val ad = ayahDeletions[Triple(num, surah, ayah)]
                if (ad != null && ad >= readAt) return@filter false
                true
            }
        }

        val legacy = threeWayRows(
            base.getValue("reading_days_legacy"),
            alignedLocal.getValue("reading_days_legacy"),
            remote.getValue("reading_days_legacy"),
            "reading_days_legacy",
        ) { lRow, rRow ->
            listOf(
                lRow[0],
                maxOf(lRow[1]?.toIntOrNull() ?: 0, rRow[1]?.toIntOrNull() ?: 0).toString(),
                maxOf(lRow[2]?.toIntOrNull() ?: 0, rRow[2]?.toIntOrNull() ?: 0).toString(),
                maxOf(lRow[3]?.toIntOrNull() ?: 0, rRow[3]?.toIntOrNull() ?: 0).toString(),
                maxOf(lRow[4].orEmpty(), rRow[4].orEmpty()),
            )
        }

        val events = threeWayRows(
            base.getValue("reading_activity_events"),
            alignedLocal.getValue("reading_activity_events"),
            remote.getValue("reading_activity_events"),
            "reading_activity_events",
        ) { _, rRow -> rRow }

        val legacyByDate = legacy.mapNotNull { row -> row[0]?.let { it to row } }.toMap()
        val eventsByDate = events.filter { it[1] != null }.groupBy { it[1]!! }
        val derivedDates = legacyByDate.keys + eventsByDate.keys

        var readingDays = threeWayRows(
            base.getValue("reading_days"),
            alignedLocal.getValue("reading_days"),
            remote.getValue("reading_days"),
            "reading_days",
        ) { lRow, rRow ->
            listOf(
                lRow[0],
                maxOf(lRow[1]?.toIntOrNull() ?: 0, rRow[1]?.toIntOrNull() ?: 0).toString(),
                maxOf(lRow[2]?.toIntOrNull() ?: 0, rRow[2]?.toIntOrNull() ?: 0).toString(),
                maxOf(lRow[3]?.toIntOrNull() ?: 0, rRow[3]?.toIntOrNull() ?: 0).toString(),
                maxOf(lRow[4].orEmpty(), rRow[4].orEmpty()),
            )
        }
        val daysMap = readingDays.associateBy { rowKey(it, "reading_days") }.toMutableMap()
        for (date in derivedDates) {
            val leg = legacyByDate[date]
            val evs = eventsByDate[date].orEmpty()
            val totalAyahs = (leg?.get(1)?.toIntOrNull() ?: 0) + evs.sumOf { it[2]?.toIntOrNull() ?: 0 }
            val totalPages = (leg?.get(2)?.toIntOrNull() ?: 0) + evs.sumOf { it[3]?.toIntOrNull() ?: 0 }
            val totalSeconds = (leg?.get(3)?.toIntOrNull() ?: 0) + evs.sumOf { it[4]?.toIntOrNull() ?: 0 }
            val lastAt = (listOf(leg?.get(4).orEmpty()) + evs.map { it[5].orEmpty() }).maxOrNull().orEmpty()
            if (totalAyahs <= 0 && totalPages <= 0 && totalSeconds <= 0) {
                daysMap.remove(listOf(date))
            } else {
                daysMap[listOf(date)] = listOf(date, totalAyahs.toString(), totalPages.toString(), totalSeconds.toString(), lastAt)
            }
        }
        val sourceDerivedDates = buildSet {
            for (src in listOf(base, alignedLocal, remote)) {
                src.getValue("reading_days_legacy").mapNotNullTo(this) { it[0] }
                src.getValue("reading_activity_events").mapNotNullTo(this) { it[1] }
            }
        }
        for (date in sourceDerivedDates) {
            if (date !in derivedDates) daysMap.remove(listOf(date))
        }
        readingDays = sortRows(daysMap.values.toList())

        return mapOf(
            "khatmas" to khatmas,
            "khatma_read_ayahs" to readAyahs,
            "reading_days" to readingDays,
            "reading_days_legacy" to legacy,
            "reading_activity_events" to events,
            "reading_deletions" to deletions,
        )
    }

    private fun alignNewKhatmaIDs(
        base: ProgressSnapshot,
        local: ProgressSnapshot,
        remote: ProgressSnapshot,
    ): ProgressSnapshot {
        val baseIds = base.getValue("khatmas").mapNotNull { it[0] }.toSet()
        val remoteByNum = mutableMapOf<String, String>()
        for (row in remote.getValue("khatmas")) {
            val id = row[0] ?: continue
            val num = row[1] ?: continue
            remoteByNum.putIfAbsent(num, id)
        }
        val remap = mutableMapOf<String, String>()
        for (row in local.getValue("khatmas")) {
            val localId = row[0] ?: continue
            val num = row[1] ?: continue
            if (localId in baseIds) continue
            val remoteId = remoteByNum[num] ?: continue
            if (remoteId != localId && remoteId !in baseIds) remap[localId] = remoteId
        }
        if (remap.isEmpty()) return local
        val copy = local.toMutableMap()
        copy["khatmas"] = sortRows(local.getValue("khatmas").map { row ->
            val mapped = row[0]?.let(remap::get) ?: return@map row
            row.toMutableList().also { it[0] = mapped }
        })
        copy["khatma_read_ayahs"] = sortRows(local.getValue("khatma_read_ayahs").map { row ->
            val mapped = row[0]?.let(remap::get) ?: return@map row
            row.toMutableList().also { it[0] = mapped }
        })
        return copy
    }
}
