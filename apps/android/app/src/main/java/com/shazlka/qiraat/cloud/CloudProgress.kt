package com.shazlka.qiraat.cloud

import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

typealias ProgressSnapshot = Map<String, List<List<String?>>>

enum class ProgressDataset(val path: String, val title: String, val tables: List<String>) {
    KHATMA(
        "khatma", "الختمة",
        listOf("khatmas", "khatma_read_ayahs", "reading_days", "reading_days_legacy", "reading_activity_events", "reading_deletions"),
    ),
    MEMORIZATION(
        "memorization", "الحفظ",
        listOf("memorization_ayahs", "memorization_batches", "memorization_events", "memorization_goals", "memorization_meta"),
    );

    fun hasProgress(snapshot: ProgressSnapshot): Boolean = tables.any { table ->
        val rows = snapshot[table].orEmpty()
        if (table == "khatmas") {
            rows.any { row -> row.getOrNull(4) == "completed" || "completed" in row }
        } else {
            rows.isNotEmpty()
        }
    }

    fun capture(db: SQLiteDatabase): ProgressSnapshot = SnapshotIO.capture(this, db)

    fun replace(db: SQLiteDatabase, snapshot: ProgressSnapshot, current: ProgressSnapshot? = null) =
        SnapshotIO.replace(this, db, snapshot, current)

    fun decode(value: JSONObject): ProgressSnapshot = buildMap {
        for (table in tables) {
            val rows = value.optJSONArray(table) ?: continue
            val width = SnapshotIO.columns.getValue(table).size
            val decoded = runCatching {
                List(rows.length()) { index ->
                    val row = rows.getJSONArray(index)
                    require(row.length() == width)
                    List(width) { column -> if (row.isNull(column)) null else row.getString(column) }
                }
            }.getOrNull() ?: continue
            put(table, decoded)
        }
    }

    fun encode(snapshot: ProgressSnapshot): JSONObject = JSONObject().apply {
        for (table in tables) {
            if (table !in snapshot) continue
            put(table, JSONArray().apply {
                for (row in snapshot[table].orEmpty()) put(JSONArray().apply {
                    row.forEach { put(it ?: JSONObject.NULL) }
                })
            })
        }
    }

    fun fingerprint(snapshot: ProgressSnapshot): String = ProgressDeltaCodec.fingerprint(this, snapshot)

    companion object {
        fun sha256(value: String): String = MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
