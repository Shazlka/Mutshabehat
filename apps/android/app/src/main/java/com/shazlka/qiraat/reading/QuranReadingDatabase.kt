package com.shazlka.qiraat.reading

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.shazlka.qiraat.cloud.ProgressDataset
import com.shazlka.qiraat.cloud.ProgressSnapshot
import com.shazlka.qiraat.core.AyahKey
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
            val database = SQLiteDatabase.openOrCreateDatabase(file, null)
            runCatching { database.enableWriteAheadLogging() }
            database.execSQL("PRAGMA foreign_keys = ON;")
            setupTables(database)
            return QuranReadingDatabase(database, file)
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
        val sql = "SELECT id, khatma_number, started_at, completed_at, status, percent_complete FROM khatmas WHERE status = 'active' ORDER BY khatma_number DESC LIMIT 1;"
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
        val rows = db.update("khatmas", values, "id = ?", arrayOf(khatmaId))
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
        db.delete("khatma_read_ayahs", "khatma_id = ? AND surah = ?", arrayOf(khatmaId, surah.toString()))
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
        db.delete("bookmarks", "id = ?", arrayOf(id))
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
            val num = q.toIntOrNull()?.toString() ?: "-1"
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
        db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE);", null).use { it.moveToFirst() }
        return databaseFile.readBytes()
    }

    @Synchronized
    override fun exportDatabaseFile(destFile: File): File {
        db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE);", null).use { it.moveToFirst() }
        destFile.parentFile?.mkdirs()
        databaseFile.copyTo(destFile, overwrite = true)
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

    private fun mergeDatabaseLocked(source: SQLiteDatabase): KhatmaSyncSummary {
        var khatmasMerged = 0
        var ayahsMerged = 0
        var daysMerged = 0
        var bookmarksMerged = 0

        inTransaction {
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

            if (source.hasTable("reading_days")) {
                source.rawQuery(
                    "SELECT date_string, ayahs_read, pages_read, seconds_read, last_read_at FROM reading_days;",
                    null,
                ).use { c ->
                    while (c.moveToNext()) {
                        val date = c.getString(0).orEmpty()
                        if (date.isEmpty()) continue
                        val merged = mergeReadingDayRow(
                            date = date,
                            ayahsRead = c.getInt(1),
                            pagesRead = c.getInt(2),
                            secondsRead = c.getInt(3),
                            lastReadAt = c.getString(4) ?: Instant.now().toString(),
                        )
                        if (merged) daysMerged++
                    }
                }
            }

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

            root.optJSONArray("reading_days")?.forEachObject { item ->
                val date = item.optString("date_string")
                if (date.isEmpty()) return@forEachObject
                val merged = mergeReadingDayRow(
                    date = date,
                    ayahsRead = item.optInt("ayahs_read", 0),
                    pagesRead = item.optInt("pages_read", 0),
                    secondsRead = item.optInt("seconds_read", 0),
                    lastReadAt = item.optString("last_read_at", Instant.now().toString()),
                )
                if (merged) daysMerged++
            }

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

    private fun mergeReadingDayRow(
        date: String,
        ayahsRead: Int,
        pagesRead: Int,
        secondsRead: Int,
        lastReadAt: String,
    ): Boolean {
        val current = db.rawQuery(
            "SELECT ayahs_read, pages_read, seconds_read, last_read_at FROM reading_days WHERE date_string = ?;",
            arrayOf(date),
        ).use { c ->
            if (c.moveToFirst()) {
                arrayOf<Any>(c.getInt(0), c.getInt(1), c.getInt(2), c.getString(3))
            } else {
                null
            }
        }
        if (current == null) {
            db.insert(
                "reading_days",
                null,
                ContentValues().apply {
                    put("date_string", date)
                    put("ayahs_read", ayahsRead)
                    put("pages_read", pagesRead)
                    put("seconds_read", secondsRead)
                    put("last_read_at", lastReadAt)
                },
            )
            return true
        }
        val curAyahs = current[0] as Int
        val curPages = current[1] as Int
        val curSeconds = current[2] as Int
        val curLast = current[3] as String

        val mergedAyahs = maxOf(curAyahs, ayahsRead)
        val mergedPages = maxOf(curPages, pagesRead)
        val mergedSeconds = maxOf(curSeconds, secondsRead)
        val mergedLast = maxOf(curLast, lastReadAt)

        if (mergedAyahs != curAyahs || mergedPages != curPages || mergedSeconds != curSeconds || mergedLast != curLast) {
            db.update(
                "reading_days",
                ContentValues().apply {
                    put("ayahs_read", mergedAyahs)
                    put("pages_read", mergedPages)
                    put("seconds_read", mergedSeconds)
                    put("last_read_at", mergedLast)
                },
                "date_string = ?",
                arrayOf(date),
            )
            return true
        }
        return false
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
        val hasActive = db.rawQuery("SELECT COUNT(*) FROM khatmas WHERE status = 'active';", null).use {
            it.moveToFirst() && it.getInt(0) > 0
        }
        if (!hasActive) {
            getOrCreateActiveKhatma()
        }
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
        db.close()
        val tempFile = File(databaseFile.parentFile, "${databaseFile.name}.tmp")
        tempFile.writeBytes(bytes)
        if (!tempFile.renameTo(databaseFile)) {
            tempFile.copyTo(databaseFile, overwrite = true)
            tempFile.delete()
        }
        val reopened = SQLiteDatabase.openOrCreateDatabase(databaseFile, null)
        runCatching { reopened.enableWriteAheadLogging() }
        reopened.execSQL("PRAGMA foreign_keys = ON;")
        setupTables(reopened)
        db = reopened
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
