package com.shazlka.qiraat.reading

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@RunWith(RobolectricTestRunner::class)
class KhatmaSyncDatabaseTest {
    private lateinit var context: Context
    private val tempFiles = mutableListOf<File>()
    private val openDbs = mutableListOf<QuranReadingDatabase>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        openDbs.forEach { runCatching { it.close() } }
        openDbs.clear()
        tempFiles.forEach { file ->
            file.delete()
            File("${file.path}-wal").delete()
            File("${file.path}-shm").delete()
        }
        tempFiles.clear()
    }

    private fun newTempFile(prefix: String, suffix: String = ".sqlite"): File =
        File(context.cacheDir, "$prefix-${System.nanoTime()}$suffix").also { tempFiles += it }

    private fun openTempDb(prefix: String): QuranReadingDatabase =
        QuranReadingDatabase.open(newTempFile(prefix)).also { openDbs += it }

    private fun dayString(instant: Instant): String =
        LocalDate.ofInstant(instant, ZoneId.systemDefault()).format(DateTimeFormatter.ISO_LOCAL_DATE)

    @Test
    fun anUnfinishedKhatmaOlderThanACompletedOneIsNotReopened() {
        val file = newTempFile("leftover-db")
        val db = QuranReadingDatabase.open(file).also { openDbs += it }
        val leftover = db.getOrCreateActiveKhatma()
        db.recordReadAyahs(leftover.id, listOf(Triple(1, 1, 1), Triple(1, 2, 1)))
        insertCompletedKhatma(file, 2)

        val current = db.getOrCreateActiveKhatma()

        assertEquals(3, current.khatmaNumber)
        assertEquals(0, db.readAyahsCount(current.id))
        assertEquals(2, db.readAyahsCount(leftover.id))
        assertEquals(current.id, db.getOrCreateActiveKhatma().id)
    }

    @Test
    fun mergingACompletedKhatmaAboveTheUnfinishedOneStartsTheNext() {
        val sourceFile = newTempFile("leftover-source")
        val source = QuranReadingDatabase.open(sourceFile).also { openDbs += it }
        insertCompletedKhatma(sourceFile, 2)
        val targetFile = newTempFile("leftover-target")
        val target = QuranReadingDatabase.open(targetFile).also { openDbs += it }
        target.getOrCreateActiveKhatma()
        val export = newTempFile("leftover-export")
        source.exportDatabaseFile(export)

        target.mergeDatabase(export)

        SQLiteDatabase.openDatabase(targetFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { raw ->
            raw.rawQuery("SELECT khatma_number FROM khatmas WHERE status = 'active' ORDER BY 1", null).use { c ->
                val numbers = buildList { while (c.moveToNext()) add(c.getInt(0)) }
                assertEquals(listOf(1, 3), numbers)
            }
        }
    }

    private fun insertCompletedKhatma(file: File, number: Int) {
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { raw ->
            raw.execSQL(
                "INSERT INTO khatmas (id, khatma_number, started_at, completed_at, status, percent_complete) " +
                    "VALUES ('done-$number', $number, '2026-01-01T00:00:00Z', '2026-01-02T00:00:00Z', 'completed', 100.0)",
            )
        }
    }

    @Test
    fun exportDatabaseFileAndMergeDatabaseRoundTrip() {
        val sourceDb = openTempDb("source-db")
        val targetDb = openTempDb("target-db")

        val day1 = Instant.parse("2025-05-01T12:00:00Z")
        val day2 = Instant.parse("2025-05-02T12:00:00Z")

        val firstKhatma = sourceDb.getOrCreateActiveKhatma()
        sourceDb.recordReadAyahs(
            khatmaId = firstKhatma.id,
            items = (1..7).map { ayah -> Triple(1, ayah, 1) },
            at = day1,
        )
        assertNotNull(sourceDb.completeActiveKhatma(firstKhatma.id))

        val secondKhatma = sourceDb.getOrCreateActiveKhatma()
        assertEquals(2, secondKhatma.khatmaNumber)
        sourceDb.recordReadAyahs(
            khatmaId = secondKhatma.id,
            items = (1..5).map { ayah -> Triple(2, ayah, 2) },
            at = day2,
        )

        sourceDb.recordDailyReadingActivity(ayahsCount = 7, pagesCount = 1, seconds = 120, on = day1)
        sourceDb.recordDailyReadingActivity(ayahsCount = 5, pagesCount = 2, seconds = 300, on = day2)

        sourceDb.addBookmark(BookmarkType.PAGE, surah = 2, ayah = 1, page = 2, note = "وقف الحفظ", createdAt = day1)
        sourceDb.addBookmark(BookmarkType.AYAH, surah = 2, ayah = 5, page = 2, note = "آية للتدبر", createdAt = day2)

        val exportedFile = newTempFile("exported-khatma")
        val returnedFile = sourceDb.exportDatabaseFile(exportedFile)
        assertEquals(exportedFile, returnedFile)
        assertTrue(exportedFile.isFile && exportedFile.length() > 0L)

        val summary = targetDb.mergeDatabase(exportedFile)
        assertEquals(KhatmaSyncSummary(khatmasMerged = 2, ayahsMerged = 12, daysMerged = 2, bookmarksMerged = 2), summary)

        assertEquals(1, targetDb.completedKhatmasCount())
        val mergedActive = targetDb.getOrCreateActiveKhatma()
        assertEquals(2, mergedActive.khatmaNumber)
        assertEquals("active", mergedActive.status)
        assertEquals(5, targetDb.readAyahsCount(mergedActive.id))
        assertEquals(5, targetDb.readAyahsCountForSurah(mergedActive.id, 2))
        assertTrue(mergedActive.percentComplete > 0.0)

        val mergedDays = targetDb.allReadingDays().associateBy { it.dateString }
        assertEquals(2, mergedDays.size)
        assertEquals(7, mergedDays[dayString(day1)]?.ayahsRead)
        assertEquals(120, mergedDays[dayString(day1)]?.secondsRead)
        assertEquals(5, mergedDays[dayString(day2)]?.ayahsRead)
        assertEquals(300, mergedDays[dayString(day2)]?.secondsRead)

        val mergedBookmarks = targetDb.allBookmarks()
        assertEquals(2, mergedBookmarks.size)
        assertTrue(targetDb.isPageBookmarked(2))
        assertTrue(targetDb.isAyahBookmarked(2, 5))
        assertEquals("وقف الحفظ", mergedBookmarks.first { it.type == BookmarkType.PAGE }.note)
        assertEquals("آية للتدبر", mergedBookmarks.first { it.type == BookmarkType.AYAH }.note)
    }

    @Test
    fun mergeDatabaseIsIdempotent() {
        val sourceDb = openTempDb("source-idempotent")
        val targetDb = openTempDb("target-idempotent")

        val day1 = Instant.parse("2025-05-10T12:00:00Z")
        val khatma = sourceDb.getOrCreateActiveKhatma()
        sourceDb.recordReadAyahs(
            khatmaId = khatma.id,
            items = (1..7).map { ayah -> Triple(1, ayah, 1) },
            at = day1,
        )
        sourceDb.recordDailyReadingActivity(ayahsCount = 7, pagesCount = 1, seconds = 180, on = day1)
        sourceDb.addBookmark(BookmarkType.AYAH, surah = 1, ayah = 7, page = 1, note = "نهاية الفاتحة", createdAt = day1)

        val exportedFile = newTempFile("exported-idempotent")
        sourceDb.exportDatabaseFile(exportedFile)

        val firstMerge = targetDb.mergeDatabase(exportedFile)
        assertEquals(KhatmaSyncSummary(khatmasMerged = 1, ayahsMerged = 7, daysMerged = 1, bookmarksMerged = 1), firstMerge)

        val secondMerge = targetDb.mergeDatabase(exportedFile)
        assertEquals(KhatmaSyncSummary(0, 0, 0, 0), secondMerge)

        val active = targetDb.getOrCreateActiveKhatma()
        assertEquals(7, targetDb.readAyahsCount(active.id))
        assertEquals(1, targetDb.allReadingDays().size)
        assertEquals(1, targetDb.allBookmarks().size)
    }

    @Test
    fun exportSyncJsonAndMergeSyncJsonRoundTripAndIdempotence() {
        val sourceDb = openTempDb("source-json")
        val targetDb = openTempDb("target-json")

        val day1 = Instant.parse("2025-06-01T12:00:00Z")
        val day2 = Instant.parse("2025-06-02T12:00:00Z")

        val firstKhatma = sourceDb.getOrCreateActiveKhatma()
        sourceDb.recordReadAyahs(
            khatmaId = firstKhatma.id,
            items = (1..7).map { ayah -> Triple(1, ayah, 1) },
            at = day1,
        )
        assertNotNull(sourceDb.completeActiveKhatma(firstKhatma.id))

        val secondKhatma = sourceDb.getOrCreateActiveKhatma()
        sourceDb.recordReadAyahs(
            khatmaId = secondKhatma.id,
            items = (1..3).map { ayah -> Triple(2, ayah, 2) },
            at = day2,
        )
        sourceDb.recordDailyReadingActivity(ayahsCount = 7, pagesCount = 1, seconds = 150, on = day1)
        sourceDb.recordDailyReadingActivity(ayahsCount = 3, pagesCount = 1, seconds = 90, on = day2)
        sourceDb.addBookmark(BookmarkType.PAGE, surah = 1, ayah = 1, page = 1, note = null, createdAt = day1)
        sourceDb.addBookmark(BookmarkType.AYAH, surah = 2, ayah = 3, page = 2, note = "مراجعة", createdAt = day2)

        val json = sourceDb.exportSyncJson()
        val parsed = JSONObject(json)
        assertEquals(1, parsed.getInt("version"))
        assertEquals("Qiraat", parsed.getString("source"))
        assertEquals(2, parsed.getJSONArray("khatmas").length())
        assertEquals(10, parsed.getJSONArray("read_ayahs").length())
        assertEquals(2, parsed.getJSONArray("reading_days").length())
        assertEquals(2, parsed.getJSONArray("bookmarks").length())

        val firstMerge = targetDb.mergeSyncJson(json)
        assertEquals(KhatmaSyncSummary(khatmasMerged = 2, ayahsMerged = 10, daysMerged = 2, bookmarksMerged = 2), firstMerge)

        assertEquals(1, targetDb.completedKhatmasCount())
        val active = targetDb.getOrCreateActiveKhatma()
        assertEquals(2, active.khatmaNumber)
        assertEquals(3, targetDb.readAyahsCount(active.id))
        assertEquals(2, targetDb.allReadingDays().size)
        assertEquals(2, targetDb.allBookmarks().size)
        assertEquals("مراجعة", targetDb.allBookmarks(BookmarkType.AYAH).single().note)

        val secondMerge = targetDb.mergeSyncJson(json)
        assertEquals(KhatmaSyncSummary(0, 0, 0, 0), secondMerge)
        assertEquals(1, targetDb.completedKhatmasCount())
        assertEquals(3, targetDb.readAyahsCount(active.id))
        assertEquals(2, targetDb.allReadingDays().size)
        assertEquals(2, targetDb.allBookmarks().size)
    }

    @Test
    fun differentSameDayEventsMergeToSumAndSecondMergeIsIdempotent() {
        val sourceDb = openTempDb("source-additive")
        val targetDb = openTempDb("target-additive")

        val earlier = Instant.parse("2025-07-10T08:00:00Z")
        val later = Instant.parse("2025-07-10T14:00:00Z")

        val targetKhatma = targetDb.getOrCreateActiveKhatma()
        targetDb.recordReadAyahs(
            khatmaId = targetKhatma.id,
            items = (1..3).map { ayah -> Triple(1, ayah, 1) },
            at = earlier,
        )
        targetDb.recordDailyReadingActivity(ayahsCount = 10, pagesCount = 4, seconds = 600, on = earlier)
        targetDb.addBookmark(BookmarkType.PAGE, surah = 2, ayah = 1, page = 5, note = "ملاحظة قديمة", createdAt = earlier)

        val sourceKhatma = sourceDb.getOrCreateActiveKhatma()
        sourceDb.recordReadAyahs(
            khatmaId = sourceKhatma.id,
            items = (2..7).map { ayah -> Triple(1, ayah, 1) },
            at = later,
        )
        sourceDb.recordDailyReadingActivity(ayahsCount = 25, pagesCount = 2, seconds = 900, on = later)
        sourceDb.addBookmark(BookmarkType.PAGE, surah = 2, ayah = 1, page = 5, note = "ملاحظة محدثة", createdAt = later)

        val exportedFile = newTempFile("exported-additive")
        sourceDb.exportDatabaseFile(exportedFile)

        val summary = targetDb.mergeDatabase(exportedFile)
        assertEquals(KhatmaSyncSummary(khatmasMerged = 0, ayahsMerged = 4, daysMerged = 1, bookmarksMerged = 1), summary)

        assertEquals(7, targetDb.readAyahsCountForSurah(targetKhatma.id, 1))
        val day = targetDb.allReadingDays().single { it.dateString == dayString(earlier) }
        assertEquals(35, day.ayahsRead)
        assertEquals(6, day.pagesRead)
        assertEquals(1500, day.secondsRead)
        assertEquals("ملاحظة محدثة", targetDb.allBookmarks(BookmarkType.PAGE).single().note)

        assertEquals(KhatmaSyncSummary(0, 0, 0, 0), targetDb.mergeDatabase(exportedFile))
    }

    @Test
    fun importedTombstoneDeletesLocalBookmarkAndPreventsResurrection() {
        val targetDb = openTempDb("target-tombstone")
        val created = Instant.parse("2025-09-01T10:00:00Z")
        targetDb.addBookmark(BookmarkType.PAGE, surah = 2, ayah = 1, page = 2, note = "old", createdAt = created)

        val json = JSONObject().apply {
            put("version", 1)
            put(
                "bookmarks",
                org.json.JSONArray().put(
                    JSONObject().put("id", "remote-old").put("type", "page").put("surah", 2).put("ayah", 1)
                        .put("page", 2).put("note", "resurrected").put("created_at", created.toString()),
                ),
            )
            put(
                "reading_deletions",
                org.json.JSONArray().put(
                    JSONObject().put("kind", "bookmark:page").put("khatma_number", 0).put("surah", 2)
                        .put("ayah", 1).put("page", 2).put("deleted_at", "2025-09-01T11:00:00Z"),
                ),
            )
        }.toString()

        targetDb.mergeSyncJson(json)
        assertFalse(targetDb.isPageBookmarked(2))
        targetDb.mergeSyncJson(json)
        assertFalse(targetDb.isPageBookmarked(2))
        assertEquals(1, JSONObject(targetDb.exportSyncJson()).getJSONArray("reading_deletions").length())
    }

    @Test
    fun exportIncludesCommittedRowsStillInWal() {
        val sourceDb = openTempDb("source-wal")
        sourceDb.addBookmark(
            BookmarkType.AYAH,
            surah = 18,
            ayah = 10,
            page = 294,
            note = "WAL",
            createdAt = Instant.parse("2025-10-01T12:00:00Z"),
        )
        val wal = File(sourceDb.databaseFile.path + "-wal")
        assertTrue("test setup must leave committed bytes in WAL", wal.isFile && wal.length() > 0L)

        val exported = newTempFile("exported-wal")
        sourceDb.exportDatabaseFile(exported)

        SQLiteDatabase.openDatabase(exported.path, null, SQLiteDatabase.OPEN_READONLY).use { copy ->
            val count = copy.rawQuery("SELECT COUNT(*) FROM bookmarks WHERE note = 'WAL'", null).use {
                it.moveToFirst(); it.getInt(0)
            }
            assertEquals(1, count)
        }
    }

    @Test
    fun mergeDatabaseAcceptsJsonSyncFileAndPartialSqliteFile() {
        val sourceDb = openTempDb("source-json-file")
        val targetDb = openTempDb("target-json-file")
        val now = Instant.parse("2025-08-01T12:00:00Z")

        val khatma = sourceDb.getOrCreateActiveKhatma()
        sourceDb.recordReadAyahs(khatma.id, listOf(Triple(112, 1, 604), Triple(112, 2, 604)), at = now)
        sourceDb.addBookmark(BookmarkType.AYAH, surah = 112, ayah = 1, page = 604, note = "الإخلاص", createdAt = now)

        val jsonFile = newTempFile("khatma-sync", ".json")
        jsonFile.writeText(sourceDb.exportSyncJson(), Charsets.UTF_8)

        val fromJsonFile = targetDb.mergeDatabase(jsonFile)
        assertEquals(KhatmaSyncSummary(khatmasMerged = 1, ayahsMerged = 2, daysMerged = 0, bookmarksMerged = 1), fromJsonFile)
        assertEquals(KhatmaSyncSummary(0, 0, 0, 0), targetDb.mergeDatabase(jsonFile))

        val partialSqlite = newTempFile("partial-source")
        SQLiteDatabase.openOrCreateDatabase(partialSqlite, null).use { raw ->
            raw.execSQL(
                """
                CREATE TABLE bookmarks (
                    id TEXT PRIMARY KEY,
                    type TEXT NOT NULL,
                    surah INTEGER NOT NULL,
                    ayah INTEGER NOT NULL,
                    page INTEGER NOT NULL,
                    note TEXT,
                    created_at TEXT NOT NULL
                );
                """,
            )
            raw.execSQL(
                "INSERT INTO bookmarks (id, type, surah, ayah, page, note, created_at) VALUES (?, ?, ?, ?, ?, ?, ?);",
                arrayOf("bm-partial-1", "page", 114, 1, 604, "ختام المصحف", now.toString()),
            )
        }

        val fromPartial = targetDb.mergeDatabase(partialSqlite)
        assertEquals(KhatmaSyncSummary(khatmasMerged = 0, ayahsMerged = 0, daysMerged = 0, bookmarksMerged = 1), fromPartial)
        assertTrue(targetDb.isPageBookmarked(604))
    }

    @Test
    fun mergeCompletedKhatmaCreatesNewActiveKhatmaAndStaysIdempotent() {
        val targetDb = openTempDb("target-completed")
        val localActive = targetDb.getOrCreateActiveKhatma()
        assertEquals(1, localActive.khatmaNumber)

        val completedJson = JSONObject().apply {
            put("version", 1)
            put("source", "Qiraat")
            put(
                "khatmas",
                org.json.JSONArray().put(
                    JSONObject()
                        .put("id", "remote-khatma-1")
                        .put("khatma_number", 1)
                        .put("started_at", "2025-01-01T00:00:00Z")
                        .put("completed_at", "2025-02-01T00:00:00Z")
                        .put("status", "completed")
                        .put("percent_complete", 100.0),
                ),
            )
            put("read_ayahs", org.json.JSONArray())
            put("reading_days", org.json.JSONArray())
            put("bookmarks", org.json.JSONArray())
        }.toString()

        val first = targetDb.mergeSyncJson(completedJson)
        assertEquals(KhatmaSyncSummary(khatmasMerged = 1, ayahsMerged = 0, daysMerged = 0, bookmarksMerged = 0), first)
        assertEquals(1, targetDb.completedKhatmasCount())
        assertEquals(2, targetDb.getOrCreateActiveKhatma().khatmaNumber)

        val second = targetDb.mergeSyncJson(completedJson)
        assertEquals(KhatmaSyncSummary(0, 0, 0, 0), second)
        assertEquals(1, targetDb.completedKhatmasCount())
        assertEquals(2, targetDb.getOrCreateActiveKhatma().khatmaNumber)
    }
}
