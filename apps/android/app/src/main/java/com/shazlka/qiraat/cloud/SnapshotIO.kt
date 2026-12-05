package com.shazlka.qiraat.cloud

import android.database.sqlite.SQLiteDatabase
import java.io.File

/**
 * Reads and writes a dataset's tables by column name, in one fixed order, so every device sees the same rows.
 *
 * The sync format is positional (an array of text values per row). `SELECT *` follows the order a table happened to
 * be created or migrated in, and that differs between installs: the iPhone's `reading_days` has `last_read_at` before
 * `seconds_read`, a fresh database has them the other way round, and Android's older `reading_deletions` has a different
 * shape altogether. Naming the columns makes the exchange independent of all of that.
 *
 * A table that lacks the expected columns (Android's older `reading_deletions`) is left out of both directions: it
 * reads as empty and is never overwritten, so it can neither upload rows in the wrong shape nor lose its own.
 */
object SnapshotIO {
    val columns: Map<String, List<String>> = mapOf(
        "khatmas" to listOf("id", "khatma_number", "started_at", "completed_at", "status", "percent_complete"),
        "khatma_read_ayahs" to listOf("khatma_id", "surah", "ayah", "page", "read_at"),
        "reading_days" to listOf("date_string", "ayahs_read", "pages_read", "seconds_read", "last_read_at"),
        "reading_days_legacy" to listOf("date_string", "ayahs_read", "pages_read", "seconds_read", "last_read_at"),
        "reading_activity_events" to listOf("id", "date_string", "ayahs_read", "pages_read", "seconds_read", "recorded_at"),
        "reading_deletions" to listOf("kind", "khatma_number", "surah", "ayah", "page", "deleted_at"),
        "memorization_ayahs" to listOf(
            "surah", "ayah", "status", "review_strength", "is_learning", "first_memorized_at", "last_status_changed_at",
            "last_reviewed_at", "next_review_at", "review_count", "successful_review_count",
            "consecutive_successful_reviews", "error_count", "updated_at",
        ),
        "memorization_batches" to listOf(
            "id", "created_at", "kind", "label", "scope_json", "ayah_count", "device_id", "counts_for_streak", "gain_ayahs",
            "undone_at", "undoes_batch_id",
        ),
        "memorization_events" to listOf(
            "id", "batch_id", "surah", "ayah", "at", "old_status", "new_status", "old_strength", "new_strength",
            "before_json", "after_json",
        ),
        "memorization_goals" to listOf("id", "json"),
        "memorization_meta" to listOf("key", "value"),
    )

    private val metadata = listOf("milestones_seen", "quran_completed_at")

    /** True when the table exists with every expected column. */
    fun usable(db: SQLiteDatabase, table: String): Boolean {
        val expected = columns.getValue(table)
        val present = db.rawQuery("PRAGMA table_info($table)", null).use { cursor ->
            buildSet { while (cursor.moveToNext()) add(cursor.getString(cursor.getColumnIndexOrThrow("name"))) }
        }
        return present.containsAll(expected)
    }

    /** Called inside the day-edit transaction. Keep the old records even if their IDs cannot be mapped. */
    fun prepareKhatmaDayEdits(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS reading_days_legacy (
                date_string TEXT PRIMARY KEY, ayahs_read INTEGER NOT NULL, pages_read INTEGER NOT NULL,
                seconds_read INTEGER NOT NULL, last_read_at TEXT NOT NULL
            )
        """.trimIndent())
        if (usable(db, "reading_deletions")) return
        val migrating = db.rawQuery("PRAGMA table_info(reading_deletions)", null).use { it.moveToFirst() }
        if (migrating) db.execSQL("ALTER TABLE reading_deletions RENAME TO legacy_reading_deletions")
        db.execSQL("""
            CREATE TABLE reading_deletions (
                kind TEXT NOT NULL, khatma_number INTEGER NOT NULL DEFAULT 0, surah INTEGER NOT NULL,
                ayah INTEGER NOT NULL DEFAULT 0, page INTEGER NOT NULL DEFAULT 0, deleted_at TEXT NOT NULL,
                PRIMARY KEY(kind, khatma_number, surah, ayah, page)
            )
        """.trimIndent())
        if (migrating) {
            db.rawQuery(
                "SELECT record_id, deleted_at FROM legacy_reading_deletions WHERE table_name = 'khatma_read_ayahs'",
                null,
            ).use { legacy ->
                while (legacy.moveToNext()) {
                    val parts = legacy.getString(0).split('|')
                    val surah = parts.getOrNull(1)?.toIntOrNull() ?: continue
                    val ayah = parts.getOrNull(2)?.toIntOrNull() ?: continue
                    if (parts.size != 3 || surah !in 1..114 || ayah < 1) continue
                    db.execSQL("""
                        INSERT INTO reading_deletions(kind, khatma_number, surah, ayah, page, deleted_at)
                        SELECT 'ayah', khatma_number, ?, ?, 0, ? FROM khatmas WHERE id = ?
                        ON CONFLICT(kind, khatma_number, surah, ayah, page) DO UPDATE
                        SET deleted_at = MAX(reading_deletions.deleted_at, excluded.deleted_at)
                    """.trimIndent(), arrayOf(surah, ayah, legacy.getString(1), parts[0]))
                }
            }
        }
    }

    @JvmStatic
    fun capture(dataset: ProgressDataset, db: SQLiteDatabase): ProgressSnapshot = dataset.tables.associateWith { table ->
        if (!usable(db, table)) return@associateWith emptyList<List<String?>>()
        // Left to the cursor, Android reads a REAL 100.0 as "100"; the engine's own text matches iPhone.
        val list = columns.getValue(table).joinToString(", ") {
            if (it == "percent_complete") "CAST(\"$it\" AS TEXT)" else "\"$it\""
        }
        val filter = if (table == "memorization_meta") " WHERE key IN (${metadata.joinToString(",") { "'$it'" }})" else ""
        db.rawQuery("SELECT $list FROM $table$filter", null).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(List(cursor.columnCount) { column -> if (cursor.isNull(column)) null else cursor.getString(column) })
                }
            }.sortedWith { a, b ->
                a.indices.firstNotNullOfOrNull { column ->
                    a[column].orEmpty().compareTo(b[column].orEmpty()).takeIf { it != 0 }
                } ?: 0
            }
        }
    }

    /**
     * Captures one consistent WAL view without touching the app's shared writable handle or its monitor.
     * `BEGIN DEFERRED` fixes the view at the first read while allowing the live connection to keep writing.
     */
    @JvmStatic
    fun captureReadOnlySnapshot(file: File, dataset: ProgressDataset): ProgressSnapshot {
        val database = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY)
        try {
            database.rawQuery("PRAGMA busy_timeout = 2000", null).use { it.moveToFirst() }
            database.rawQuery("BEGIN DEFERRED", null).use { it.moveToFirst() }
            return try {
                val snapshot = capture(dataset, database)
                database.rawQuery("COMMIT", null).use { it.moveToFirst() }
                snapshot
            } catch (failure: Throwable) {
                runCatching { database.rawQuery("ROLLBACK", null).use { it.moveToFirst() } }
                throw failure
            }
        } finally {
            database.close()
        }
    }

    private fun bindTextOrNull(stmt: android.database.sqlite.SQLiteStatement, slot: Int, value: String?) {
        if (value == null) stmt.bindNull(slot) else stmt.bindString(slot, value)
    }

    @JvmStatic
    fun replace(dataset: ProgressDataset, db: SQLiteDatabase, snapshot: ProgressSnapshot) {
        replace(dataset, db, snapshot, current = null)
    }

    @JvmStatic
    fun replace(
        dataset: ProgressDataset,
        db: SQLiteDatabase,
        snapshot: ProgressSnapshot,
        current: ProgressSnapshot?,
    ) {
        require(snapshot.keys.all { it in dataset.tables })
        val writable = dataset.tables.filter { it in snapshot && usable(db, it) }
        if (current != null && snapshot.keys == dataset.tables.toSet() && writable.size == dataset.tables.size) {
            val delta = ProgressDeltaCodec.diff(dataset, current, snapshot)
            if (delta.isEmpty) return
            val changedRows = delta.tables.values.sumOf { it.upserts.size + it.deletes.size }
            val totalRows = maxOf(1, snapshot.values.sumOf { it.size })
            if (changedRows * 2 <= totalRows || totalRows <= 50) {
                db.beginTransaction()
                try {
                    for (table in writable.asReversed()) {
                        val deletes = delta.tables[table]?.deletes.orEmpty()
                        if (deletes.isEmpty()) continue
                        val pkCols = ProgressDeltaCodec.primaryKeyColumns.getValue(table)
                        val names = columns.getValue(table)
                        val clause = pkCols.joinToString(" AND ") { "\"${names[it]}\" = ?" }
                        val stmt = db.compileStatement("DELETE FROM $table WHERE $clause")
                        stmt.use {
                            for (key in deletes) {
                                require(key.size == pkCols.size)
                                it.clearBindings()
                                key.forEachIndexed { idx, v -> if (v == null) it.bindNull(idx + 1) else it.bindString(idx + 1, v) }
                                it.executeUpdateDelete()
                            }
                        }
                    }
                    for (table in writable) {
                        val upserts = delta.tables[table]?.upserts.orEmpty()
                        if (upserts.isEmpty()) continue
                        val names = columns.getValue(table)
                        val pkCols = ProgressDeltaCodec.primaryKeyColumns.getValue(table)
                        val pkSet = pkCols.toSet()
                        val nonPkCols = names.indices.filter { it !in pkSet }
                        val insertSql =
                            "INSERT INTO $table (${names.joinToString(", ") { "\"$it\"" }}) VALUES (${names.joinToString(",") { "?" }})"
                        val updateSql = if (nonPkCols.isEmpty() || pkCols.isEmpty()) null else {
                            val sets = nonPkCols.joinToString(", ") { "\"${names[it]}\" = ?" }
                            val where = pkCols.joinToString(" AND ") { "\"${names[it]}\" IS ?" }
                            "UPDATE $table SET $sets WHERE $where"
                        }
                        val clearEventIdStmt = if (table == "memorization_events") {
                            db.compileStatement("DELETE FROM memorization_events WHERE id = ? AND NOT (batch_id IS ? AND surah IS ? AND ayah IS ?)")
                        } else null
                        val updateStmt = updateSql?.let(db::compileStatement)
                        val insertStmt = db.compileStatement(
                            if (updateSql == null) "INSERT OR IGNORE INTO $table (${names.joinToString(", ") { "\"$it\"" }}) VALUES (${names.joinToString(",") { "?" }})"
                            else insertSql,
                        )
                        try {
                            for (row in upserts) {
                                require(row.size == names.size)
                                if (table == "memorization_meta") require(row.firstOrNull() in metadata)
                                if (clearEventIdStmt != null && row[0] != null) {
                                    clearEventIdStmt.clearBindings()
                                    bindTextOrNull(clearEventIdStmt, 1, row[0])
                                    bindTextOrNull(clearEventIdStmt, 2, row[1])
                                    bindTextOrNull(clearEventIdStmt, 3, row[2])
                                    bindTextOrNull(clearEventIdStmt, 4, row[3])
                                    clearEventIdStmt.executeUpdateDelete()
                                }
                                val updated = if (updateStmt != null) {
                                    updateStmt.clearBindings()
                                    var slot = 1
                                    for (idx in nonPkCols) bindTextOrNull(updateStmt, slot++, row[idx])
                                    for (idx in pkCols) bindTextOrNull(updateStmt, slot++, row[idx])
                                    updateStmt.executeUpdateDelete() > 0
                                } else false
                                if (!updated) {
                                    insertStmt.clearBindings()
                                    row.forEachIndexed { idx, v -> bindTextOrNull(insertStmt, idx + 1, v) }
                                    insertStmt.executeInsert()
                                }
                            }
                        } finally {
                            clearEventIdStmt?.close()
                            updateStmt?.close()
                            insertStmt.close()
                        }
                    }
                    for (table in writable) {
                        val filter = if (table == "memorization_meta") " WHERE key IN (${metadata.joinToString(",") { "'$it'" }})" else ""
                        val actual = db.rawQuery("SELECT COUNT(*) FROM $table$filter", null).use {
                            it.moveToFirst(); it.getInt(0)
                        }
                        check(actual == snapshot.getValue(table).size) {
                            "Post-upsert row count mismatch on $table: $actual != ${snapshot.getValue(table).size}"
                        }
                    }
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
                return
            }
        }
        db.beginTransaction()
        try {
            for (table in writable.asReversed()) {
                val filter = if (table == "memorization_meta") " WHERE key IN (${metadata.joinToString(",") { "'$it'" }})" else ""
                db.execSQL("DELETE FROM $table$filter")
            }
            for (table in writable) {
                val names = columns.getValue(table)
                val statement = db.compileStatement(
                    "INSERT INTO $table (${names.joinToString(", ") { "\"$it\"" }}) VALUES (${names.joinToString(",") { "?" }})",
                )
                statement.use {
                    for (row in snapshot.getValue(table)) {
                        require(row.size == names.size)
                        if (table == "memorization_meta") require(row.firstOrNull() in metadata)
                        it.clearBindings()
                        row.forEachIndexed { index, value ->
                            if (value == null) it.bindNull(index + 1) else it.bindString(index + 1, value)
                        }
                        it.executeInsert()
                    }
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }
}
