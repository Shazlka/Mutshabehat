package com.shazlka.qiraat.reading

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.shazlka.qiraat.cloud.ProgressDataset
import com.shazlka.qiraat.cloud.ProgressSnapshot
import com.shazlka.qiraat.core.AyahKey
import com.shazlka.qiraat.core.SQLiteFile
import java.io.Closeable
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

interface ReadingStore : Closeable {
    val databaseFile: File

    fun getOrCreateActiveKhatma(): KhatmaRecord
    fun completeActiveKhatma(khatmaId: String): KhatmaRecord?
    fun recordReadAyahs(khatmaId: String, items: List<Triple<Int, Int, Int>>, at: Instant = Instant.now()): Int
    fun recordReading(
        khatmaId: String,
        items: List<Triple<Int, Int, Int>>,
        at: Instant = Instant.now(),
        pagesCount: Int,
        seconds: Int,
        activityAyahs: (Int) -> Int,
    ): Int?

    fun recordDailyReadingActivity(
        ayahsCount: Int,
        pagesCount: Int,
        seconds: Int = 0,
        on: Instant = Instant.now(),
    ): Pair<Int, Int>

    fun calculateStreaks(asOf: Instant = Instant.now()): Triple<Int, Int, Int>
    fun allReadingDays(): List<ReadingDayRecord>
    fun readingSecondsMap(startingFrom: LocalDate, endingAt: LocalDate): Map<String, Int>
    fun readingDaysSet(startingFrom: LocalDate, endingAt: LocalDate): Set<String>
    fun lifetimeReadingSeconds(): Int
    fun lifetimeReadAyahsCount(): Int

    fun readAyahsCount(khatmaId: String): Int
    fun readAyahsCountForSurah(khatmaId: String, surah: Int): Int
    fun readPagesCount(khatmaId: String): Int
    fun allReadAyahsForSurah(khatmaId: String, surah: Int): Set<Int>
    fun removeReadAyahsForSurah(khatmaId: String, surah: Int)
    fun completedKhatmasCount(): Int

    fun addBookmark(
        type: BookmarkType,
        surah: Int,
        ayah: Int,
        page: Int,
        note: String? = null,
        createdAt: Instant = Instant.now(),
    ): QuranBookmark

    fun removeBookmark(id: String)
    fun removeBookmark(type: BookmarkType, surah: Int, ayah: Int, page: Int)
    fun isAyahBookmarked(surah: Int, ayah: Int): Boolean
    fun isPageBookmarked(page: Int): Boolean
    fun bookmarkedAyahs(on: Int): Set<AyahKey>
    fun allBookmarks(type: BookmarkType? = null, query: String? = null): List<QuranBookmark>

    fun exportDatabase(): ByteArray
    fun exportDatabaseFile(destFile: File): File
    fun exportSyncJson(): String
    fun mergeDatabase(sourceFile: File): KhatmaSyncSummary
    fun mergeSyncJson(jsonString: String): KhatmaSyncSummary
    fun importDatabase(bytes: ByteArray)
}

class QuranReadingDatabase private constructor(
    private var db: SQLiteDatabase,
    override val databaseFile: File,
) : ReadingStore {

    companion object {
        private const val DB_NAME = "mushaf_reading.sqlite"
        val DAY_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneId.systemDefault())

        fun open(context: Context): QuranReadingDatabase {
            val file = File(context.filesDir, DB_NAME)
            return open(file)
        }

        fun open(file: File): QuranReadingDatabase {
            file.parentFile?.mkdirs()
            val database = openConfigured(file, create = true, strict = false)
            return QuranReadingDatabase(database, file)
        }

        private fun openConfigured(file: File, create: Boolean, strict: Boolean): SQLiteDatabase {
            val database = if (create) SQLiteDatabase.openOrCreateDatabase(file, null)
            else SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE)
            try {
                val walEnabled = runCatching { database.enableWriteAheadLogging() }.getOrDefault(false)
                if (strict) check(walEnabled) { "Could not enable WAL" }
                database.execSQL("PRAGMA foreign_keys = ON;")
                if (strict) check(database.rawQuery("PRAGMA foreign_keys", null).use { it.moveToFirst() && it.getInt(0) == 1 })
                setupTables(database)
                return database
            } catch (failure: Throwable) {
                database.close()
                throw failure
            }
        }

        private fun setupTables(db: SQLiteDatabase) {
            db.execSQL("""
                CREATE TABLE IF NOT EXISTS bookmarks (
                    id TEXT PRIMARY KEY,
                    type TEXT NOT NULL,
                    surah INTEGER NOT NULL,
                    ayah INTEGER NOT NULL,
                    page INTEGER NOT NULL,
                    note TEXT,
                    created_at TEXT NOT NULL,
                    UNIQUE(type, surah, ayah, page)
                );
            """)

            db.execSQL("""
                CREATE TABLE IF NOT EXISTS khatmas (
                    id TEXT PRIMARY KEY,
                    khatma_number INTEGER NOT NULL,
                    started_at TEXT NOT NULL,
                    completed_at TEXT,
                    status TEXT NOT NULL,
                    percent_complete REAL NOT NULL DEFAULT 0.0
                );
            """)

            db.execSQL("""
                CREATE TABLE IF NOT EXISTS khatma_read_ayahs (
                    khatma_id TEXT NOT NULL,
                    surah INTEGER NOT NULL,
                    ayah INTEGER NOT NULL,
                    page INTEGER NOT NULL,
                    read_at TEXT NOT NULL,
                    PRIMARY KEY (khatma_id, surah, ayah),
                    FOREIGN KEY (khatma_id) REFERENCES khatmas(id) ON DELETE CASCADE
                );
            """)

            db.execSQL("""
                CREATE TABLE IF NOT EXISTS reading_days (
                    date_string TEXT PRIMARY KEY,
                    ayahs_read INTEGER NOT NULL DEFAULT 0,
                    pages_read INTEGER NOT NULL DEFAULT 0,
                    seconds_read INTEGER NOT NULL DEFAULT 0,
                    last_read_at TEXT NOT NULL
                );
            """)

            db.execSQL("""
                CREATE TABLE IF NOT EXISTS reading_activity_events (
                    id TEXT PRIMARY KEY,
                    date_string TEXT NOT NULL,
                    ayahs_read INTEGER NOT NULL,
                    pages_read INTEGER NOT NULL,
                    seconds_read INTEGER NOT NULL,
                    recorded_at TEXT NOT NULL
                );
            """)

            db.execSQL("""
                CREATE TABLE IF NOT EXISTS reading_days_legacy (
                    date_string TEXT PRIMARY KEY, ayahs_read INTEGER NOT NULL,
                    pages_read INTEGER NOT NULL, seconds_read INTEGER NOT NULL, last_read_at TEXT NOT NULL
                )
            """)
            db.execSQL("""
                CREATE TABLE IF NOT EXISTS reading_deletions (
                    kind TEXT NOT NULL, khatma_number INTEGER NOT NULL DEFAULT 0,
                    surah INTEGER NOT NULL, ayah INTEGER NOT NULL DEFAULT 0,
                    page INTEGER NOT NULL DEFAULT 0, deleted_at TEXT NOT NULL,
                    PRIMARY KEY(kind, khatma_number, surah, ayah, page)
                )
            """)
            db.execSQL("""
                CREATE TABLE IF NOT EXISTS reading_metadata (
                    key TEXT PRIMARY KEY,
                    value TEXT NOT NULL
                );
            """)
            markReadingEventsMigrated(db)
        }

        /**
         * Without this iOS marker, iOS copies every day total into legacy and counts event-backed days twice.
         * Only the part of a day not already held by events or legacy belongs in legacy.
         */
        private fun markReadingEventsMigrated(db: SQLiteDatabase) {
            val marked = db.rawQuery("SELECT 1 FROM reading_metadata WHERE key = 'reading_events_migrated'", null)
                .use { it.moveToFirst() }
            if (marked) return
            db.beginTransaction()
            try {
                fun uncovered(column: String) =
                    "MAX(d.$column - COALESCE((SELECT SUM($column) FROM reading_activity_events WHERE date_string = d.date_string), 0)" +
                        " - COALESCE(l.$column, 0), 0)"
                db.execSQL(
                    """
                    INSERT OR REPLACE INTO reading_days_legacy(date_string, ayahs_read, pages_read, seconds_read, last_read_at)
                    SELECT d.date_string,
                        COALESCE(l.ayahs_read, 0) + ${uncovered("ayahs_read")},
                        COALESCE(l.pages_read, 0) + ${uncovered("pages_read")},
                        COALESCE(l.seconds_read, 0) + ${uncovered("seconds_read")},
                        COALESCE(l.last_read_at, d.last_read_at)
                    FROM reading_days d LEFT JOIN reading_days_legacy l ON l.date_string = d.date_string
                    WHERE ${uncovered("ayahs_read")} + ${uncovered("pages_read")} + ${uncovered("seconds_read")} > 0
                    """.trimIndent(),
                )
                db.execSQL("INSERT OR IGNORE INTO reading_metadata(key, value) VALUES ('reading_events_migrated', '1')")
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    private inline fun <T> inTransaction(block: () -> T): T {
        db.beginTransaction()
        return try {
            val result = block()
            db.setTransactionSuccessful()
            result
        } finally {
            db.endTransaction()
        }
    }

    // MARK: - Khatma Progress

    @Synchronized
    override fun getOrCreateActiveKhatma(): KhatmaRecord {
        // An unfinished khatma below a finished one is history: it is kept, but never becomes current again.
        val sql = "SELECT id, khatma_number, started_at, completed_at, status, percent_complete FROM khatmas WHERE status = 'active' AND khatma_number > (SELECT COALESCE(MAX(khatma_number), 0) FROM khatmas WHERE status = 'completed') ORDER BY khatma_number DESC LIMIT 1;"
        db.rawQuery(sql, null).use { cursor ->
            if (cursor.moveToFirst()) {
                val id = cursor.getString(0)
                val number = cursor.getInt(1)
                val startedAt = runCatching { Instant.parse(cursor.getString(2)) }.getOrDefault(Instant.now())
                val completedAt = if (!cursor.isNull(3)) runCatching { Instant.parse(cursor.getString(3)) }.getOrNull() else null
                val status = cursor.getString(4)
                val pct = cursor.getDouble(5)
                return KhatmaRecord(id, number, startedAt, completedAt, status, pct)
            }
        }

        val countSql = "SELECT COALESCE(MAX(khatma_number), 0) FROM khatmas;"
        var nextNumber = 1
        db.rawQuery(countSql, null).use { cursor ->
            if (cursor.moveToFirst()) {
                nextNumber = cursor.getInt(0) + 1
            }
        }

        val newId = UUID.randomUUID().toString()
        val now = Instant.now()
        val values = ContentValues().apply {
            put("id", newId)
            put("khatma_number", nextNumber)
            put("started_at", now.toString())
            put("status", "active")
            put("percent_complete", 0.0)
        }
        db.insert("khatmas", null, values)
        return KhatmaRecord(newId, nextNumber, now, null, "active", 0.0)
    }

    @Synchronized
    override fun completeActiveKhatma(khatmaId: String): KhatmaRecord? {
        val now = Instant.now()
        val values = ContentValues().apply {
            put("status", "completed")
            put("completed_at", now.toString())
            put("percent_complete", 100.0)
        }
        val rows = inTransaction {
            val changed = db.update("khatmas", values, "id = ?", arrayOf(khatmaId))
            if (changed > 0) {
                db.execSQL("""
                    INSERT INTO reading_metadata(key, value) VALUES ('completed_khatmas', '1')
                    ON CONFLICT(key) DO UPDATE SET value = CAST(CAST(value AS INTEGER) + 1 AS TEXT)
                """)
            }
            changed
        }
        if (rows == 0) return null

        val sql = "SELECT id, khatma_number, started_at, completed_at, status, percent_complete FROM khatmas WHERE id = ?;"
        return db.rawQuery(sql, arrayOf(khatmaId)).use { cursor ->
            if (cursor.moveToFirst()) {
                KhatmaRecord(
                    id = cursor.getString(0),
                    khatmaNumber = cursor.getInt(1),
                    startedAt = runCatching { Instant.parse(cursor.getString(2)) }.getOrDefault(now),
                    completedAt = now,
                    status = "completed",
                    percentComplete = 100.0,
                )
            } else null
        }
    }

    @Synchronized
    override fun recordReadAyahs(khatmaId: String, items: List<Triple<Int, Int, Int>>, at: Instant): Int {
        if (items.isEmpty()) return 0
        return inTransaction {
            var newCount = 0
            val dateStr = at.toString()
            items.forEach { (surah, ayah, page) ->
                val values = ContentValues().apply {
                    put("khatma_id", khatmaId)
                    put("surah", surah)
                    put("ayah", ayah)
                    put("page", page)
                    put("read_at", dateStr)
                }
                val rowId = db.insertWithOnConflict("khatma_read_ayahs", null, values, SQLiteDatabase.CONFLICT_IGNORE)
                if (rowId != -1L) newCount++
            }
            newCount
        }
    }

    @Synchronized
    override fun recordReading(
        khatmaId: String,
        items: List<Triple<Int, Int, Int>>,
        at: Instant,
        pagesCount: Int,
        seconds: Int,
        activityAyahs: (Int) -> Int,
    ): Int? {
        if (items.isEmpty()) return 0
        return try {
            inTransaction {
                var newCount = 0
                val dateStr = at.toString()
                items.forEach { (surah, ayah, page) ->
                    val values = ContentValues().apply {
                        put("khatma_id", khatmaId)
                        put("surah", surah)
                        put("ayah", ayah)
                        put("page", page)
                        put("read_at", dateStr)
                    }
                    val rowId = db.insertWithOnConflict("khatma_read_ayahs", null, values, SQLiteDatabase.CONFLICT_IGNORE)
                    if (rowId != -1L) newCount++
                }

                val activityCount = activityAyahs(newCount)
                if (activityCount > 0) {
                    insertActivityLocked(activityCount, pagesCount, seconds, at)
                }
                newCount
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun insertActivityLocked(ayahsCount: Int, pagesCount: Int, seconds: Int, date: Instant) {
        val dateStr = LocalDate.ofInstant(date, ZoneId.systemDefault()).format(DateTimeFormatter.ISO_LOCAL_DATE)
        val nowStr = date.toString()

        val eventValues = ContentValues().apply {
            put("id", UUID.randomUUID().toString())
            put("date_string", dateStr)
            put("ayahs_read", ayahsCount)
            put("pages_read", pagesCount)
            put("seconds_read", seconds)
            put("recorded_at", nowStr)
        }
        db.insert("reading_activity_events", null, eventValues)

        val upsertSql = """
            INSERT INTO reading_days (date_string, ayahs_read, pages_read, seconds_read, last_read_at)
            VALUES (?, ?, ?, ?, ?)
            ON CONFLICT(date_string) DO UPDATE SET
                ayahs_read = ayahs_read + excluded.ayahs_read,
                pages_read = pages_read + excluded.pages_read,
                seconds_read = seconds_read + excluded.seconds_read,
                last_read_at = excluded.last_read_at;
        """
        db.execSQL(upsertSql, arrayOf(dateStr, ayahsCount, pagesCount, seconds, nowStr))
    }

    @Synchronized
    override fun recordDailyReadingActivity(
        ayahsCount: Int,
        pagesCount: Int,
        seconds: Int,
        on: Instant,
    ): Pair<Int, Int> {
        inTransaction {
            insertActivityLocked(ayahsCount, pagesCount, seconds, on)
        }
        val streaks = recalculateStreaks(LocalDate.ofInstant(on, ZoneId.systemDefault()))
        return Pair(streaks.first, streaks.second)
    }

    @Synchronized
    override fun calculateStreaks(asOf: Instant): Triple<Int, Int, Int> {
        val localDate = LocalDate.ofInstant(asOf, ZoneId.systemDefault())
        val (current, longest) = recalculateStreaks(localDate)
        val total = fetchTotalReadingDays()
        return Triple(current, longest, total)
    }

    private fun recalculateStreaks(asOf: LocalDate): Pair<Int, Int> {
        val sql = "SELECT date_string FROM reading_days ORDER BY date_string ASC;"
        val days = mutableListOf<String>()
        db.rawQuery(sql, null).use { cursor ->
            while (cursor.moveToNext()) {
                days.add(cursor.getString(0))
            }
        }

        if (days.isEmpty()) return Pair(0, 0)

        var streak = 0
        var maxStreak = 0
        var prevDate: LocalDate? = null

        for (dayStr in days) {
            val curDate = runCatching { LocalDate.parse(dayStr) }.getOrNull() ?: continue
            if (prevDate != null) {
                val diff = curDate.toEpochDay() - prevDate.toEpochDay()
                if (diff == 1L) {
                    streak += 1
                } else if (diff > 1L) {
                    streak = 1
                }
            } else {
                streak = 1
            }
            maxStreak = maxOf(maxStreak, streak)
            prevDate = curDate
        }

        val lastRecordedStr = days.lastOrNull()
        val lastRecordedDate = lastRecordedStr?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?: return Pair(0, maxStreak)

        val diffFromToday = asOf.toEpochDay() - lastRecordedDate.toEpochDay()
        val activeStreak = when {
            diffFromToday <= 0L -> streak
            diffFromToday == 1L -> streak
            else -> 0
        }

        val metaSql = """
            INSERT INTO reading_metadata (key, value) VALUES ('longest_streak', '$maxStreak')
            ON CONFLICT(key) DO UPDATE SET value = MAX(CAST(value AS INTEGER), $maxStreak);
        """
        db.execSQL(metaSql)

        return Pair(activeStreak, maxStreak)
    }

    private fun fetchTotalReadingDays(): Int {
        val sql = "SELECT COUNT(*) FROM reading_days;"
        return db.rawQuery(sql, null).use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
    }

    @Synchronized
    override fun allReadingDays(): List<ReadingDayRecord> {
        val sql = "SELECT date_string, ayahs_read, pages_read, seconds_read, last_read_at FROM reading_days ORDER BY date_string DESC;"
        return db.rawQuery(sql, null).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val dateStr = cursor.getString(0)
                    val ayahs = cursor.getInt(1)
                    val pages = cursor.getInt(2)
                    var seconds = cursor.getInt(3)
                    if (seconds == 0) {
                        if (ayahs > 0) seconds = ayahs * 20
                        else if (pages > 0) seconds = pages * 75
                    }
                    val lastRead = runCatching { Instant.parse(cursor.getString(4)) }.getOrDefault(Instant.now())
                    add(ReadingDayRecord(dateStr, ayahs, pages, seconds, lastRead))
                }
            }
        }
    }

    @Synchronized
    override fun readingSecondsMap(startingFrom: LocalDate, endingAt: LocalDate): Map<String, Int> {
        val startStr = startingFrom.format(DateTimeFormatter.ISO_LOCAL_DATE)
        val endStr = endingAt.format(DateTimeFormatter.ISO_LOCAL_DATE)
        val sql = "SELECT date_string, seconds_read, ayahs_read, pages_read FROM reading_days WHERE date_string >= ? AND date_string <= ?;"
        return db.rawQuery(sql, arrayOf(startStr, endStr)).use { cursor ->
            buildMap {
                while (cursor.moveToNext()) {
                    val dateStr = cursor.getString(0)
                    var sec = cursor.getInt(1)
                    val ayahs = cursor.getInt(2)
                    val pages = cursor.getInt(3)
                    if (sec == 0) {
                        if (ayahs > 0) sec = ayahs * 20
                        else if (pages > 0) sec = pages * 75
                    }
                    put(dateStr, sec)
                }
            }
        }
    }

    @Synchronized
    override fun readingDaysSet(startingFrom: LocalDate, endingAt: LocalDate): Set<String> {
        val startStr = startingFrom.format(DateTimeFormatter.ISO_LOCAL_DATE)
        val endStr = endingAt.format(DateTimeFormatter.ISO_LOCAL_DATE)
        val sql = "SELECT date_string FROM reading_days WHERE date_string >= ? AND date_string <= ?;"
        return db.rawQuery(sql, arrayOf(startStr, endStr)).use { cursor ->
            buildSet {
                while (cursor.moveToNext()) {
                    add(cursor.getString(0))
                }
            }
        }
    }

    @Synchronized
    override fun lifetimeReadingSeconds(): Int {
        val sql = "SELECT COALESCE(SUM(seconds_read), 0), COALESCE(SUM(ayahs_read), 0), COALESCE(SUM(pages_read), 0) FROM reading_days;"
        return db.rawQuery(sql, null).use { cursor ->
            if (cursor.moveToFirst()) {
                val totalSec = cursor.getInt(0)
                val fallbackAyahs = cursor.getInt(1)
                val fallbackPages = cursor.getInt(2)
                if (totalSec > 0) totalSec
                else if (fallbackAyahs > 0) fallbackAyahs * 20
                else if (fallbackPages > 0) fallbackPages * 75
                else 0
            } else 0
        }
    }

    @Synchronized
    override fun lifetimeReadAyahsCount(): Int {
        val sql = "SELECT COUNT(*) FROM khatma_read_ayahs;"
        return db.rawQuery(sql, null).use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
    }

    @Synchronized
    override fun readAyahsCount(khatmaId: String): Int {
        val sql = "SELECT COUNT(DISTINCT surah || ':' || ayah) FROM khatma_read_ayahs WHERE khatma_id = ?;"
        return db.rawQuery(sql, arrayOf(khatmaId)).use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
    }

    @Synchronized
    override fun readPagesCount(khatmaId: String): Int {
        val sql = "SELECT COUNT(DISTINCT page) FROM khatma_read_ayahs WHERE khatma_id = ?;"
        return db.rawQuery(sql, arrayOf(khatmaId)).use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
    }

    @Synchronized
    override fun readAyahsCountForSurah(khatmaId: String, surah: Int): Int {
        val sql = "SELECT COUNT(DISTINCT ayah) FROM khatma_read_ayahs WHERE khatma_id = ? AND surah = ?;"
        return db.rawQuery(sql, arrayOf(khatmaId, surah.toString())).use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
    }

    @Synchronized
    override fun allReadAyahsForSurah(khatmaId: String, surah: Int): Set<Int> {
        val sql = "SELECT ayah FROM khatma_read_ayahs WHERE khatma_id = ? AND surah = ?;"
        return db.rawQuery(sql, arrayOf(khatmaId, surah.toString())).use { cursor ->
            buildSet {
                while (cursor.moveToNext()) add(cursor.getInt(0))
            }
        }
    }

    @Synchronized
    override fun removeReadAyahsForSurah(khatmaId: String, surah: Int) {
        inTransaction {
            val number = db.rawQuery("SELECT khatma_number FROM khatmas WHERE id = ?", arrayOf(khatmaId)).use {
                if (it.moveToFirst()) it.getInt(0) else null
            }
            if (number != null) mergeDeletionRow(DeletionRow("surah", number, surah, 0, 0, Instant.now().toString()))
            db.delete("khatma_read_ayahs", "khatma_id = ? AND surah = ?", arrayOf(khatmaId, surah.toString()))
        }
    }

    @Synchronized
    override fun completedKhatmasCount(): Int {
        val sql = "SELECT COUNT(*) FROM khatmas WHERE status = 'completed';"
        return db.rawQuery(sql, null).use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
    }

    // MARK: - Bookmarks

    @Synchronized
    override fun addBookmark(
        type: BookmarkType,
        surah: Int,
        ayah: Int,
        page: Int,
        note: String?,
        createdAt: Instant,
    ): QuranBookmark {
        val id = UUID.randomUUID().toString()
        val dateStr = createdAt.toString()
        val sql = """
            INSERT INTO bookmarks (id, type, surah, ayah, page, note, created_at)
            VALUES (?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(type, surah, ayah, page) DO UPDATE SET
                note = excluded.note,
                created_at = excluded.created_at;
        """
        db.execSQL(sql, arrayOf(id, type.value, surah, ayah, page, note, dateStr))

        val storedID = storedBookmarkID(type, surah, ayah, page) ?: id
        return QuranBookmark(storedID, type, surah, ayah, page, note, createdAt)
    }

    private fun storedBookmarkID(type: BookmarkType, surah: Int, ayah: Int, page: Int): String? {
        val sql = "SELECT id FROM bookmarks WHERE type = ? AND surah = ? AND ayah = ? AND page = ? LIMIT 1;"
        return db.rawQuery(sql, arrayOf(type.value, surah.toString(), ayah.toString(), page.toString())).use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }

    @Synchronized
    override fun removeBookmark(id: String) {
        inTransaction {
            val row = db.rawQuery("SELECT type, surah, ayah, page FROM bookmarks WHERE id = ?", arrayOf(id)).use {
                if (it.moveToFirst()) {
                    DeletionRow(
                        kind = "bookmark:${it.getString(0)}",
                        khatmaNumber = 0,
                        surah = it.getInt(1),
                        ayah = it.getInt(2),
                        page = it.getInt(3),
                        deletedAt = Instant.now().toString(),
                    )
                } else null
            }
            if (row != null) mergeDeletionRow(row)
            db.delete("bookmarks", "id = ?", arrayOf(id))
        }
    }

    @Synchronized
    override fun removeBookmark(type: BookmarkType, surah: Int, ayah: Int, page: Int) {
        val ids = bookmarkIDs(type, surah, ayah, page)
        ids.forEach { removeBookmark(it) }
    }

    private fun bookmarkIDs(type: BookmarkType, surah: Int, ayah: Int, page: Int): List<String> {
        val isPage = type == BookmarkType.PAGE
        val sql = if (isPage) {
            "SELECT id FROM bookmarks WHERE type = 'page' AND page = ?;"
        } else {
            "SELECT id FROM bookmarks WHERE type = 'ayah' AND surah = ? AND ayah = ?;"
        }
        val args = if (isPage) arrayOf(page.toString()) else arrayOf(surah.toString(), ayah.toString())
        return db.rawQuery(sql, args).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(cursor.getString(0))
            }
        }
    }

    @Synchronized
    override fun isAyahBookmarked(surah: Int, ayah: Int): Boolean {
        val sql = "SELECT 1 FROM bookmarks WHERE type = 'ayah' AND surah = ? AND ayah = ? LIMIT 1;"
        return db.rawQuery(sql, arrayOf(surah.toString(), ayah.toString())).use { cursor ->
            cursor.moveToFirst()
        }
    }

    @Synchronized
    override fun isPageBookmarked(page: Int): Boolean {
        val sql = "SELECT 1 FROM bookmarks WHERE type = 'page' AND page = ? LIMIT 1;"
        return db.rawQuery(sql, arrayOf(page.toString())).use { cursor ->
            cursor.moveToFirst()
        }
    }

    @Synchronized
    override fun bookmarkedAyahs(on: Int): Set<AyahKey> {
        val sql = "SELECT surah, ayah FROM bookmarks WHERE type = 'ayah' AND page = ?;"
        return db.rawQuery(sql, arrayOf(on.toString())).use { cursor ->
            buildSet {
                while (cursor.moveToNext()) {
                    add(AyahKey(cursor.getInt(0), cursor.getInt(1)))
                }
            }
        }
    }

    @Synchronized
    override fun allBookmarks(type: BookmarkType?, query: String?): List<QuranBookmark> {
        val where = mutableListOf<String>()
        val args = mutableListOf<String>()

        if (type != null) {
            where += "type = ?"
            args += type.value
        }

        val q = query?.trim().orEmpty()
        if (q.isNotEmpty()) {
            where += "(note LIKE ? ESCAPE '\\' OR surah = ? OR ayah = ? OR page = ?)"
            val escaped = "%" + q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
            args += escaped
            val num = q.map { char ->
                when (char) {
                    in '\u0660'..'\u0669' -> '0' + (char - '\u0660')
                    in '\u06F0'..'\u06F9' -> '0' + (char - '\u06F0')
                    else -> char
                }
            }.joinToString("").toIntOrNull()?.toString() ?: "-1"
            args += num
            args += num
            args += num
        }

        val sql = "SELECT id, type, surah, ayah, page, note, created_at FROM bookmarks" +
                (if (where.isEmpty()) "" else " WHERE " + where.joinToString(" AND ")) +
                " ORDER BY created_at DESC;"

        return db.rawQuery(sql, args.toTypedArray()).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val id = cursor.getString(0)
                    val t = BookmarkType.from(cursor.getString(1))
                    val surah = cursor.getInt(2)
                    val ayah = cursor.getInt(3)
                    val page = cursor.getInt(4)
                    val note = if (cursor.isNull(5)) null else cursor.getString(5)
                    val createdAt = runCatching { Instant.parse(cursor.getString(6)) }.getOrDefault(Instant.now())
                    add(QuranBookmark(id, t, surah, ayah, page, note, createdAt))
                }
            }
        }
    }

    @Synchronized
    override fun exportDatabase(): ByteArray {
        val temp = File.createTempFile("qiraat-reading-export-", ".sqlite", databaseFile.parentFile)
        return try {
            exportDatabaseFile(temp).readBytes()
        } finally {
            temp.delete()
            File(temp.path + "-wal").delete()
            File(temp.path + "-shm").delete()
        }
    }

    @Synchronized
    override fun exportDatabaseFile(destFile: File): File {
        destFile.parentFile?.mkdirs()
        val vacuumFile = File(destFile.parentFile ?: databaseFile.parentFile, ".${destFile.name}.vacuum-${UUID.randomUUID()}")
        val escaped = vacuumFile.absolutePath.replace("'", "''")
        val vacuumed = runCatching {
            if (vacuumFile.exists()) vacuumFile.delete()
            db.execSQL("VACUUM INTO '$escaped'")
            vacuumFile.isFile && vacuumFile.length() > 0L
        }.getOrDefault(false)
        if (vacuumed) {
            vacuumFile.copyTo(destFile, overwrite = true)
            vacuumFile.delete()
            return destFile
        }
        vacuumFile.delete()

        val checkpoint = db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE);", null).use { cursor ->
            check(cursor.moveToFirst()) { "wal_checkpoint returned no result" }
            Triple(cursor.getInt(0), cursor.getInt(1), cursor.getInt(2))
        }
        if (checkpoint.first == 0 && checkpoint.second == checkpoint.third) {
            databaseFile.copyTo(destFile, overwrite = true)
            return destFile
        }

        // A busy reader can prevent checkpointing. Freeze writers, copy the main file and WAL as
        // one set, then checkpoint the copy so callers still receive one self-contained database.
        db.beginTransaction()
        try {
            databaseFile.copyTo(destFile, overwrite = true)
            val sourceWal = File(databaseFile.path + "-wal")
            if (sourceWal.isFile) sourceWal.copyTo(File(destFile.path + "-wal"), overwrite = true)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        SQLiteDatabase.openDatabase(destFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { copy ->
            val folded = copy.rawQuery("PRAGMA wal_checkpoint(TRUNCATE);", null).use { cursor ->
                check(cursor.moveToFirst())
                Triple(cursor.getInt(0), cursor.getInt(1), cursor.getInt(2))
            }
            check(folded.first == 0 && folded.second == folded.third) { "Unable to make exported database consistent" }
        }
        File(destFile.path + "-wal").delete()
        File(destFile.path + "-shm").delete()
        return destFile
    }

    @Synchronized
    override fun exportSyncJson(): String = databaseJson(db).toString(2)

    @Synchronized
    override fun mergeDatabase(sourceFile: File): KhatmaSyncSummary {
        require(sourceFile.isFile) { "Database file does not exist" }
        if (isJsonSyncFile(sourceFile)) {
            return mergeSyncJson(sourceFile.readText(Charsets.UTF_8))
        }
        val source = SQLiteDatabase.openDatabase(sourceFile.path, null, SQLiteDatabase.OPEN_READONLY)
        return source.use { mergeDatabaseLocked(it) }
    }

    private data class ActivityRow(
        val id: String,
        val date: String,
        val ayahs: Int,
        val pages: Int,
        val seconds: Int,
        val recordedAt: String,
    )

    private data class DayRow(
        val date: String,
        val ayahs: Int,
        val pages: Int,
        val seconds: Int,
        val lastReadAt: String,
    )

    private data class DeletionRow(
        val kind: String,
        val khatmaNumber: Int,
        val surah: Int,
        val ayah: Int,
        val page: Int,
        val deletedAt: String,
    )

    private fun mergeDatabaseLocked(source: SQLiteDatabase): KhatmaSyncSummary {
        var khatmasMerged = 0
        var ayahsMerged = 0
        var daysMerged = 0
        var bookmarksMerged = 0

        inTransaction {
            if (source.hasColumns("reading_deletions", setOf("kind", "khatma_number", "surah", "ayah", "page", "deleted_at"))) {
                source.rawQuery("SELECT kind, khatma_number, surah, ayah, page, deleted_at FROM reading_deletions", null).use { c ->
                    while (c.moveToNext()) {
                        mergeDeletionRow(DeletionRow(c.getString(0), c.getInt(1), c.getInt(2), c.getInt(3), c.getInt(4), c.getString(5)))
                    }
                }
            }
            applyTombstones()

            if (source.hasTable("bookmarks")) {
                source.rawQuery(
                    "SELECT id, type, surah, ayah, page, note, created_at FROM bookmarks;",
                    null,
                ).use { c ->
                    while (c.moveToNext()) {
                        val merged = mergeBookmarkRow(
                            id = c.getString(0)?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(),
                            type = c.getString(1) ?: BookmarkType.PAGE.value,
                            surah = c.getInt(2),
                            ayah = c.getInt(3),
                            page = c.getInt(4),
                            note = if (c.isNull(5)) null else c.getString(5),
                            createdAt = c.getString(6) ?: Instant.now().toString(),
                        )
                        if (merged) bookmarksMerged++
                    }
                }
            }

            val incomingEvents = source.activityRows("reading_activity_events")
            val incomingLegacy = source.dayRows("reading_days_legacy")
            val incomingDays = source.dayRows("reading_days")
            daysMerged = mergeActivityRows(incomingEvents, incomingLegacy, incomingDays)

            val khatmaIdMap = mutableMapOf<String, String>()
            if (source.hasTable("khatmas")) {
                val incomingKhatmas = source.rawQuery(
                    "SELECT id, khatma_number, started_at, completed_at, status, percent_complete FROM khatmas ORDER BY khatma_number ASC;",
                    null,
                ).use { c ->
                    buildList {
                        while (c.moveToNext()) {
                            add(
                                TempKhatma(
                                    id = c.getString(0)?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(),
                                    number = c.getInt(1),
                                    startedAt = c.getString(2) ?: Instant.now().toString(),
                                    completedAt = if (c.isNull(3)) null else c.getString(3),
                                    status = c.getString(4) ?: "active",
                                    percent = c.getDouble(5),
                                ),
                            )
                        }
                    }
                }
                for (incoming in incomingKhatmas) {
                    val (localId, changed) = mergeKhatmaRow(incoming)
                    khatmaIdMap[incoming.id] = localId
                    if (changed) khatmasMerged++
                }
            }

            if (source.hasTable("khatma_read_ayahs")) {
                source.rawQuery(
                    "SELECT khatma_id, surah, ayah, page, read_at FROM khatma_read_ayahs;",
                    null,
                ).use { c ->
                    while (c.moveToNext()) {
                        val localKhatmaId = khatmaIdMap[c.getString(0)] ?: getOrCreateActiveKhatma().id
                        val merged = mergeReadAyahRow(
                            khatmaId = localKhatmaId,
                            surah = c.getInt(1),
                            ayah = c.getInt(2),
                            page = c.getInt(3),
                            readAt = c.getString(4) ?: Instant.now().toString(),
                        )
                        if (merged) ayahsMerged++
                    }
                }
            }

            applyTombstones()
            finalizeMergedKhatmas()
        }

        return KhatmaSyncSummary(khatmasMerged, ayahsMerged, daysMerged, bookmarksMerged)
    }

    @Synchronized
    override fun mergeSyncJson(jsonString: String): KhatmaSyncSummary {
        val root = JSONObject(jsonString)
        var khatmasMerged = 0
        var ayahsMerged = 0
        var daysMerged = 0
        var bookmarksMerged = 0

        inTransaction {
            root.optJSONArray("reading_deletions")?.forEachObject { item ->
                mergeDeletionRow(
                    DeletionRow(
                        item.optString("kind"), item.optInt("khatma_number"), item.optInt("surah"),
                        item.optInt("ayah"), item.optInt("page"), item.optString("deleted_at"),
                    ),
                )
            }
            applyTombstones()

            root.optJSONArray("bookmarks")?.forEachObject { item ->
                val merged = mergeBookmarkRow(
                    id = item.nullableString("id")?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(),
                    type = item.optString("type", BookmarkType.PAGE.value),
                    surah = item.optInt("surah", 1),
                    ayah = item.optInt("ayah", 1),
                    page = item.optInt("page", 1),
                    note = item.nullableString("note"),
                    createdAt = item.optString("created_at", Instant.now().toString()),
                )
                if (merged) bookmarksMerged++
            }

            val incomingEvents = root.optJSONArray("reading_activity_events").toActivityRows()
            val incomingLegacy = root.optJSONArray("reading_days_legacy").toDayRows()
            val incomingDays = root.optJSONArray("reading_days").toDayRows()
            daysMerged = mergeActivityRows(incomingEvents, incomingLegacy, incomingDays)

            val khatmaIdMap = mutableMapOf<String, String>()
            root.optJSONArray("khatmas")?.forEachObject { item ->
                val incoming = TempKhatma(
                    id = item.nullableString("id")?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(),
                    number = item.optInt("khatma_number", 1),
                    startedAt = item.optString("started_at", Instant.now().toString()),
                    completedAt = item.nullableString("completed_at")?.takeIf { it.isNotBlank() },
                    status = item.optString("status", "active"),
                    percent = item.optDouble("percent_complete", 0.0),
                )
                val (localId, changed) = mergeKhatmaRow(incoming)
                khatmaIdMap[incoming.id] = localId
                if (changed) khatmasMerged++
            }

            root.optJSONArray("read_ayahs")?.forEachObject { item ->
                val localKhatmaId = khatmaIdMap[item.optString("khatma_id")] ?: getOrCreateActiveKhatma().id
                val merged = mergeReadAyahRow(
                    khatmaId = localKhatmaId,
                    surah = item.optInt("surah", 1),
                    ayah = item.optInt("ayah", 1),
                    page = item.optInt("page", 1),
                    readAt = item.optString("read_at", Instant.now().toString()),
                )
                if (merged) ayahsMerged++
            }

            applyTombstones()
            finalizeMergedKhatmas()
        }
        return KhatmaSyncSummary(khatmasMerged, ayahsMerged, daysMerged, bookmarksMerged)
    }

    private fun mergeBookmarkRow(
        id: String,
        type: String,
        surah: Int,
        ayah: Int,
        page: Int,
        note: String?,
        createdAt: String,
    ): Boolean {
        if (hasBookmarkTombstone(type, surah, ayah, page, createdAt)) return false
        val existing = db.rawQuery(
            "SELECT created_at FROM bookmarks WHERE type = ? AND surah = ? AND ayah = ? AND page = ?;",
            arrayOf(type, "$surah", "$ayah", "$page"),
        ).use { if (it.moveToFirst()) it.getString(0) else null }

        if (existing == null) {
            val values = ContentValues().apply {
                put("id", id)
                put("type", type)
                put("surah", surah)
                put("ayah", ayah)
                put("page", page)
                put("note", note)
                put("created_at", createdAt)
            }
            return db.insertWithOnConflict("bookmarks", null, values, SQLiteDatabase.CONFLICT_IGNORE) != -1L
        }
        if (createdAt > existing) {
            val values = ContentValues().apply {
                put("note", note)
                put("created_at", createdAt)
            }
            return db.update(
                "bookmarks",
                values,
                "type = ? AND surah = ? AND ayah = ? AND page = ?",
                arrayOf(type, "$surah", "$ayah", "$page"),
            ) > 0
        }
        return false
    }

    private fun SQLiteDatabase.activityRows(table: String): List<ActivityRow> {
        if (!hasTable(table)) return emptyList()
        return rawQuery("SELECT id, date_string, ayahs_read, pages_read, seconds_read, recorded_at FROM $table", null).use { c ->
            buildList {
                while (c.moveToNext()) add(ActivityRow(c.getString(0), c.getString(1), c.getInt(2), c.getInt(3), c.getInt(4), c.getString(5)))
            }
        }
    }

    private fun SQLiteDatabase.dayRows(table: String): List<DayRow> {
        if (!hasTable(table)) return emptyList()
        return rawQuery("SELECT date_string, ayahs_read, pages_read, seconds_read, last_read_at FROM $table", null).use { c ->
            buildList {
                while (c.moveToNext()) add(DayRow(c.getString(0), c.getInt(1), c.getInt(2), c.getInt(3), c.getString(4)))
            }
        }
    }

    private fun JSONArray?.toActivityRows(): List<ActivityRow> = this?.let { array ->
        buildList {
            array.forEachObject { item ->
                val date = item.optString("date_string")
                val id = item.optString("id")
                if (date.isNotEmpty() && id.isNotEmpty()) {
                    add(ActivityRow(id, date, item.optInt("ayahs_read"), item.optInt("pages_read"), item.optInt("seconds_read"), item.optString("recorded_at")))
                }
            }
        }
    }.orEmpty()

    private fun JSONArray?.toDayRows(): List<DayRow> = this?.let { array ->
        buildList {
            array.forEachObject { item ->
                val date = item.optString("date_string")
                if (date.isNotEmpty()) {
                    add(DayRow(date, item.optInt("ayahs_read"), item.optInt("pages_read"), item.optInt("seconds_read"), item.optString("last_read_at")))
                }
            }
        }
    }.orEmpty()

    private fun readingDaysMap(): Map<String, DayRow> = db.dayRows("reading_days").associateBy { it.date }

    private fun syntheticActivity(kind: String, row: DayRow): ActivityRow {
        val naturalKey = listOf(kind, row.date, row.ayahs, row.pages, row.seconds, row.lastReadAt).joinToString("\u001f")
        return ActivityRow(
            id = "merge-$kind-${ProgressDataset.sha256(naturalKey)}",
            date = row.date,
            ayahs = row.ayahs,
            pages = row.pages,
            seconds = row.seconds,
            recordedAt = row.lastReadAt,
        )
    }

    private fun insertActivity(row: ActivityRow): Boolean {
        if (row.date.isEmpty() || row.id.isEmpty()) return false
        return db.insertWithOnConflict(
            "reading_activity_events",
            null,
            ContentValues().apply {
                put("id", row.id); put("date_string", row.date); put("ayahs_read", row.ayahs)
                put("pages_read", row.pages); put("seconds_read", row.seconds); put("recorded_at", row.recordedAt)
            },
            SQLiteDatabase.CONFLICT_IGNORE,
        ) != -1L
    }

    /** Imports stable events once, converts old aggregate-only rows to natural-key events, then derives totals. */
    private fun mergeActivityRows(events: List<ActivityRow>, legacy: List<DayRow>, days: List<DayRow>): Int {
        val before = readingDaysMap()
        val localEventDates = db.activityRows("reading_activity_events").mapTo(mutableSetOf()) { it.date }
        val localLegacy = db.dayRows("reading_days_legacy")
        val localBackedDates = localEventDates + localLegacy.map { it.date }

        // Old databases may only have reading_days. Preserve those totals as deterministic events
        // before rebuilding the derived table.
        before.values.filter { it.date !in localBackedDates }.forEach { insertActivity(syntheticActivity("day", it)) }
        localLegacy.forEach { insertActivity(syntheticActivity("legacy", it)) }
        db.delete("reading_days_legacy", null, null)

        events.forEach(::insertActivity)
        legacy.forEach { insertActivity(syntheticActivity("legacy", it)) }
        val incomingBackedDates = events.mapTo(mutableSetOf()) { it.date } + legacy.map { it.date }
        days.filter { it.date !in incomingBackedDates }.forEach { insertActivity(syntheticActivity("day", it)) }

        db.delete("reading_days", null, null)
        db.execSQL(
            """
            INSERT INTO reading_days(date_string, ayahs_read, pages_read, seconds_read, last_read_at)
            SELECT date_string, SUM(ayahs_read), SUM(pages_read), SUM(seconds_read), MAX(recorded_at)
            FROM reading_activity_events GROUP BY date_string
            """.trimIndent(),
        )
        val after = readingDaysMap()
        return (before.keys + after.keys).count { before[it] != after[it] }
    }

    private fun mergeDeletionRow(row: DeletionRow): Boolean {
        if (row.kind.isEmpty() || row.deletedAt.isEmpty()) return false
        val values = ContentValues().apply {
            put("kind", row.kind); put("khatma_number", row.khatmaNumber); put("surah", row.surah)
            put("ayah", row.ayah); put("page", row.page); put("deleted_at", row.deletedAt)
        }
        val inserted = db.insertWithOnConflict("reading_deletions", null, values, SQLiteDatabase.CONFLICT_IGNORE)
        if (inserted != -1L) return true
        return db.update(
            "reading_deletions",
            ContentValues().apply { put("deleted_at", row.deletedAt) },
            "kind = ? AND khatma_number = ? AND surah = ? AND ayah = ? AND page = ? AND deleted_at < ?",
            arrayOf(row.kind, row.khatmaNumber.toString(), row.surah.toString(), row.ayah.toString(), row.page.toString(), row.deletedAt),
        ) > 0
    }

    private fun hasBookmarkTombstone(type: String, surah: Int, ayah: Int, page: Int, createdAt: String): Boolean =
        db.rawQuery(
            "SELECT 1 FROM reading_deletions WHERE kind = ? AND surah = ? AND ayah = ? AND page = ? AND deleted_at >= ? LIMIT 1",
            arrayOf("bookmark:$type", surah.toString(), ayah.toString(), page.toString(), createdAt),
        ).use { it.moveToFirst() }

    private fun hasReadTombstone(khatmaId: String, surah: Int, ayah: Int, readAt: String): Boolean =
        db.rawQuery(
            """
            SELECT 1 FROM reading_deletions d JOIN khatmas k ON k.khatma_number = d.khatma_number
            WHERE k.id = ? AND d.surah = ? AND (d.kind = 'surah' OR (d.kind = 'ayah' AND d.ayah = ?))
              AND d.deleted_at >= ? LIMIT 1
            """.trimIndent(),
            arrayOf(khatmaId, surah.toString(), ayah.toString(), readAt),
        ).use { it.moveToFirst() }

    private fun applyTombstones() {
        db.execSQL(
            """
            DELETE FROM khatma_read_ayahs
            WHERE EXISTS (
              SELECT 1 FROM khatmas k JOIN reading_deletions d ON d.khatma_number = k.khatma_number
              WHERE k.id = khatma_read_ayahs.khatma_id AND d.surah = khatma_read_ayahs.surah
                AND (d.kind = 'surah' OR (d.kind = 'ayah' AND d.ayah = khatma_read_ayahs.ayah))
                AND d.deleted_at >= khatma_read_ayahs.read_at
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            DELETE FROM bookmarks
            WHERE EXISTS (
              SELECT 1 FROM reading_deletions d
              WHERE d.kind = 'bookmark:' || bookmarks.type AND d.surah = bookmarks.surah
                AND d.ayah = bookmarks.ayah AND d.page = bookmarks.page
                AND d.deleted_at >= bookmarks.created_at
            )
            """.trimIndent(),
        )
    }

    private fun mergeKhatmaRow(incoming: TempKhatma): Pair<String, Boolean> {
        val existing = db.rawQuery(
            "SELECT id, status, completed_at FROM khatmas WHERE khatma_number = ? LIMIT 1;",
            arrayOf("${incoming.number}"),
        ).use { c ->
            if (c.moveToFirst()) {
                Triple(c.getString(0), c.getString(1), if (c.isNull(2)) null else c.getString(2))
            } else {
                null
            }
        }
        if (existing == null) {
            val idTaken = db.rawQuery(
                "SELECT 1 FROM khatmas WHERE id = ? LIMIT 1;",
                arrayOf(incoming.id),
            ).use { it.moveToFirst() }
            val localId = if (idTaken) UUID.randomUUID().toString() else incoming.id
            db.insert(
                "khatmas",
                null,
                ContentValues().apply {
                    put("id", localId)
                    put("khatma_number", incoming.number)
                    put("started_at", incoming.startedAt)
                    put("completed_at", incoming.completedAt)
                    put("status", incoming.status)
                    put("percent_complete", incoming.percent)
                },
            )
            return localId to true
        }
        if (incoming.status == "completed" && existing.second != "completed") {
            val completedAt = incoming.completedAt ?: existing.third ?: Instant.now().toString()
            db.update(
                "khatmas",
                ContentValues().apply {
                    put("status", "completed")
                    put("completed_at", completedAt)
                    put("percent_complete", 100.0)
                },
                "id = ?",
                arrayOf(existing.first),
            )
            return existing.first to true
        }
        return existing.first to false
    }

    private fun mergeReadAyahRow(
        khatmaId: String,
        surah: Int,
        ayah: Int,
        page: Int,
        readAt: String,
    ): Boolean {
        if (hasReadTombstone(khatmaId, surah, ayah, readAt)) return false
        val values = ContentValues().apply {
            put("khatma_id", khatmaId)
            put("surah", surah)
            put("ayah", ayah)
            put("page", page)
            put("read_at", readAt)
        }
        return db.insertWithOnConflict("khatma_read_ayahs", null, values, SQLiteDatabase.CONFLICT_IGNORE) != -1L
    }

    private fun finalizeMergedKhatmas() {
        val khatmaStatuses = db.rawQuery("SELECT id, status FROM khatmas;", null).use { c ->
            buildList {
                while (c.moveToNext()) add(c.getString(0) to c.getString(1))
            }
        }
        for ((id, status) in khatmaStatuses) {
            val percent = if (status == "completed") {
                100.0
            } else {
                (readAyahsCount(id) / 6236.0 * 100.0).coerceIn(0.0, 100.0)
            }
            db.execSQL("UPDATE khatmas SET percent_complete = ? WHERE id = ?;", arrayOf(percent, id))
        }
        getOrCreateActiveKhatma() // creates the next one when no current khatma is left
    }

    private fun isJsonSyncFile(file: File): Boolean {
        val head = ByteArray(64)
        val count = file.inputStream().use { it.read(head) }
        if (count <= 0) return false
        var text = String(head, 0, count, Charsets.UTF_8)
        if (text.startsWith('\uFEFF')) text = text.substring(1)
        return text.trimStart().startsWith('{')
    }

    private fun SQLiteDatabase.hasTable(tableName: String): Boolean =
        rawQuery(
            "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ? LIMIT 1;",
            arrayOf(tableName),
        ).use { it.moveToFirst() }

    private fun SQLiteDatabase.hasColumns(tableName: String, expected: Set<String>): Boolean {
        if (!hasTable(tableName)) return false
        val present = rawQuery("PRAGMA table_info($tableName)", null).use { cursor ->
            buildSet { while (cursor.moveToNext()) add(cursor.getString(cursor.getColumnIndexOrThrow("name"))) }
        }
        return present.containsAll(expected)
    }

    private fun databaseJson(source: SQLiteDatabase): JSONObject = JSONObject().apply {
        put("version", 1); put("exported_at", Instant.now().toString()); put("source", "Qiraat")
        put(
            "khatmas",
            if (source.hasTable("khatmas")) {
                source.rows("SELECT id, khatma_number, started_at, completed_at, status, percent_complete FROM khatmas ORDER BY khatma_number ASC;") { c ->
                    JSONObject().put("id", c.getString(0)).put("khatma_number", c.getInt(1)).put("started_at", c.getString(2))
                        .putNullable("completed_at", if (c.isNull(3)) null else c.getString(3)).put("status", c.getString(4)).put("percent_complete", c.getDouble(5))
                }
            } else {
                JSONArray()
            },
        )
        put(
            "read_ayahs",
            if (source.hasTable("khatma_read_ayahs")) {
                source.rows("SELECT khatma_id, surah, ayah, page, read_at FROM khatma_read_ayahs;") { c ->
                    JSONObject().put("khatma_id", c.getString(0)).put("surah", c.getInt(1)).put("ayah", c.getInt(2)).put("page", c.getInt(3)).put("read_at", c.getString(4))
                }
            } else {
                JSONArray()
            },
        )
        put(
            "reading_days",
            if (source.hasTable("reading_days")) {
                source.rows("SELECT date_string, ayahs_read, pages_read, seconds_read, last_read_at FROM reading_days;") { c ->
                    JSONObject().put("date_string", c.getString(0)).put("ayahs_read", c.getInt(1)).put("pages_read", c.getInt(2)).put("seconds_read", c.getInt(3)).put("last_read_at", c.getString(4))
                }
            } else {
                JSONArray()
            },
        )
        put(
            "reading_activity_events",
            if (source.hasTable("reading_activity_events")) {
                source.rows("SELECT id, date_string, ayahs_read, pages_read, seconds_read, recorded_at FROM reading_activity_events;") { c ->
                    JSONObject().put("id", c.getString(0)).put("date_string", c.getString(1)).put("ayahs_read", c.getInt(2))
                        .put("pages_read", c.getInt(3)).put("seconds_read", c.getInt(4)).put("recorded_at", c.getString(5))
                }
            } else JSONArray(),
        )
        put(
            "reading_days_legacy",
            if (source.hasTable("reading_days_legacy")) {
                source.rows("SELECT date_string, ayahs_read, pages_read, seconds_read, last_read_at FROM reading_days_legacy;") { c ->
                    JSONObject().put("date_string", c.getString(0)).put("ayahs_read", c.getInt(1)).put("pages_read", c.getInt(2))
                        .put("seconds_read", c.getInt(3)).put("last_read_at", c.getString(4))
                }
            } else JSONArray(),
        )
        put(
            "reading_deletions",
            if (source.hasColumns("reading_deletions", setOf("kind", "khatma_number", "surah", "ayah", "page", "deleted_at"))) {
                source.rows("SELECT kind, khatma_number, surah, ayah, page, deleted_at FROM reading_deletions;") { c ->
                    JSONObject().put("kind", c.getString(0)).put("khatma_number", c.getInt(1)).put("surah", c.getInt(2))
                        .put("ayah", c.getInt(3)).put("page", c.getInt(4)).put("deleted_at", c.getString(5))
                }
            } else JSONArray(),
        )
        put(
            "bookmarks",
            if (source.hasTable("bookmarks")) {
                source.rows("SELECT id, type, surah, ayah, page, note, created_at FROM bookmarks;") { c ->
                    JSONObject().put("id", c.getString(0)).put("type", c.getString(1)).put("surah", c.getInt(2)).put("ayah", c.getInt(3)).put("page", c.getInt(4))
                        .putNullable("note", if (c.isNull(5)) null else c.getString(5)).put("created_at", c.getString(6))
                }
            } else {
                JSONArray()
            },
        )
    }

    private inline fun SQLiteDatabase.rows(sql: String, row: (android.database.Cursor) -> JSONObject): JSONArray = JSONArray().also { out ->
        rawQuery(sql, null).use { c -> while (c.moveToNext()) out.put(row(c)) }
    }

    private inline fun JSONArray.forEachObject(block: (JSONObject) -> Unit) { for (i in 0 until length()) block(getJSONObject(i)) }
    private fun JSONObject.nullableString(key: String): String? = if (has(key) && !isNull(key)) getString(key) else null
    private fun JSONObject.putNullable(key: String, value: String?): JSONObject = if (value == null) this else put(key, value)

    @Synchronized
    override fun importDatabase(bytes: ByteArray) {
        SQLiteFile.replaceContents(
            target = databaseFile,
            bytes = bytes,
            requiredTables = setOf("bookmarks", "khatmas", "khatma_read_ayahs", "reading_days", "reading_metadata"),
            checkpoint = { SQLiteFile.checkpointTruncate(db) },
            close = { db.close() },
            reopen = { db = openConfigured(databaseFile, create = false, strict = true) },
        )
    }

    @Synchronized
    fun cloudSnapshot(replacement: ProgressSnapshot? = null): ProgressSnapshot =
        applyCloudChanges(replacement, current = null)

    @Synchronized
    fun applyCloudChanges(replacement: ProgressSnapshot?, current: ProgressSnapshot?): ProgressSnapshot {
        if (replacement != null) ProgressDataset.KHATMA.replace(db, replacement, current)
        return ProgressDataset.KHATMA.capture(db)
    }

    override fun close() {
        if (db.isOpen) db.close()
    }
}
