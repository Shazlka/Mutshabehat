package com.shazlka.qiraat.reading

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.Instant
import java.time.temporal.ChronoUnit

@RunWith(RobolectricTestRunner::class)
class ReadingDatabaseTest {
    private lateinit var database: QuranReadingDatabase
    private lateinit var dbFile: File

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        dbFile = File(context.cacheDir, "test-reading-${System.nanoTime()}.sqlite")
        database = QuranReadingDatabase.open(dbFile)
    }

    @After
    fun tearDown() {
        database.close()
        dbFile.delete()
    }

    @Test
    fun testAddAndQueryBookmarks() {
        // Add ayah bookmark
        database.addBookmark(type = BookmarkType.AYAH, surah = 2, ayah = 255, page = 42, note = "Ayat Al-Kursi")
        // Add page bookmark
        database.addBookmark(type = BookmarkType.PAGE, surah = 3, ayah = 1, page = 50, note = null)

        val all = database.allBookmarks()
        assertEquals(2, all.size)

        val ayahsOnly = database.allBookmarks(type = BookmarkType.AYAH)
        assertEquals(1, ayahsOnly.size)
        assertEquals(2, ayahsOnly.first().surah)
        assertEquals(255, ayahsOnly.first().ayah)
        assertEquals(42, ayahsOnly.first().page)
        assertEquals("Ayat Al-Kursi", ayahsOnly.first().note)

        val pagesOnly = database.allBookmarks(type = BookmarkType.PAGE)
        assertEquals(1, pagesOnly.size)
        assertEquals(50, pagesOnly.first().page)
    }

    @Test
    fun testBookmarkSearchAcceptsArabicIndicDigits() {
        database.addBookmark(type = BookmarkType.AYAH, surah = 2, ayah = 255, page = 42, note = "آية الكرسي")

        assertEquals(255, database.allBookmarks(query = "٢٥٥").single().ayah)
        assertEquals(42, database.allBookmarks(query = "۴۲").single().page)
    }

    @Test
    fun testBookmarkDuplicatePrevention() {
        database.addBookmark(type = BookmarkType.AYAH, surah = 18, ayah = 1, page = 293, note = "Surah Al-Kahf")
        database.addBookmark(type = BookmarkType.AYAH, surah = 18, ayah = 1, page = 293, note = "Updated Note")

        val all = database.allBookmarks(type = BookmarkType.AYAH)
        assertEquals(1, all.size)
        assertEquals("Updated Note", all.first().note)
    }

    @Test
    fun testRemoveBookmark() {
        database.addBookmark(type = BookmarkType.AYAH, surah = 36, ayah = 1, page = 440)
        assertTrue(database.isAyahBookmarked(surah = 36, ayah = 1))

        database.removeBookmark(type = BookmarkType.AYAH, surah = 36, ayah = 1, page = 440)
        assertFalse(database.isAyahBookmarked(surah = 36, ayah = 1))
        assertEquals(0, database.allBookmarks().size)
    }

    @Test
    fun testRemovingPageBookmarkWorksFromAnyAyahOnThePage() {
        database.addBookmark(type = BookmarkType.PAGE, surah = 2, ayah = 30, page = 5)
        assertTrue(database.isPageBookmarked(page = 5))

        database.removeBookmark(type = BookmarkType.PAGE, surah = 2, ayah = 31, page = 5)
        assertFalse(database.isPageBookmarked(page = 5))
        assertEquals(0, database.allBookmarks().size)
    }

    @Test
    fun testKhatmaLifecycle() {
        val active = database.getOrCreateActiveKhatma()
        assertNotNull(active)
        assertEquals(1, active.khatmaNumber)
        assertFalse(active.isCompleted)

        // Record reading 5 ayahs
        val ayahs = listOf(
            Triple(1, 1, 1),
            Triple(1, 2, 1),
            Triple(1, 3, 1),
            Triple(1, 4, 1),
            Triple(1, 5, 1),
        )
        database.recordReadAyahs(active.id, ayahs)
        val readCount = database.readAyahsCount(active.id)
        assertEquals(5, readCount)

        // Complete khatma
        val completed = database.completeActiveKhatma(active.id)
        assertNotNull(completed)
        assertEquals(1, database.completedKhatmasCount())

        database.close()
        SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READONLY).use { raw ->
            raw.rawQuery("SELECT value FROM reading_metadata WHERE key='completed_khatmas'", null).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("1", cursor.getString(0))
            }
        }
        database = QuranReadingDatabase.open(dbFile)
    }

    /** iOS copies reading_days into legacy when the marker is missing, which would count event-backed days twice. */
    @Test
    fun openingAnUnmarkedDatabaseKeepsOnlyUncoveredTotalsInLegacy() {
        database.close()
        SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { raw ->
            raw.execSQL("DELETE FROM reading_metadata WHERE key = 'reading_events_migrated'")
            fun day(table: String, date: String, ayahs: Int) =
                raw.execSQL("INSERT INTO $table(date_string, ayahs_read, pages_read, seconds_read, last_read_at) VALUES ('$date', $ayahs, 1, 0, '2026-12-01T10:00:00Z')")
            fun event(date: String, ayahs: Int) =
                raw.execSQL("INSERT INTO reading_activity_events VALUES ('e-$date', '$date', $ayahs, 1, 0, '2026-12-01T10:00:00Z')")
            day("reading_days", "2026-12-01", 7)                                              // no backing
            day("reading_days", "2026-12-02", 9); event("2026-12-02", 9)                      // events only
            day("reading_days", "2026-12-03", 5); day("reading_days_legacy", "2026-12-03", 5) // legacy only
            day("reading_days", "2026-12-04", 10); event("2026-12-04", 4)                     // part events
        }

        repeat(2) {
            database = QuranReadingDatabase.open(dbFile)
            database.close()
        }

        SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READONLY).use { raw ->
            fun rows(sql: String) = raw.rawQuery(sql, null).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
            assertEquals(
                listOf("2026-12-01:7:1", "2026-12-03:5:1", "2026-12-04:6:0"),
                rows("SELECT date_string || ':' || ayahs_read || ':' || pages_read FROM reading_days_legacy ORDER BY date_string"),
            )
            assertEquals(listOf("7", "9", "5", "10"), rows("SELECT ayahs_read FROM reading_days ORDER BY date_string"))
            assertEquals(listOf("1"), rows("SELECT value FROM reading_metadata WHERE key = 'reading_events_migrated'"))
        }
        database = QuranReadingDatabase.open(dbFile)
    }

    @Test
    fun importRejectsInvalidDatabaseAndKeepsPreviousData() {
        database.addBookmark(BookmarkType.AYAH, 18, 1, 293, "keep")
        val invalid = ByteArray(256) { 1 }

        assertTrue(runCatching { database.importDatabase(invalid) }.isFailure)
        assertEquals("keep", database.allBookmarks().single().note)
    }

    @Test
    fun validImportReplacesTheDatabaseAndRemainsWritable() {
        database.addBookmark(BookmarkType.AYAH, 18, 1, 293, "old")
        val sourceFile = File(dbFile.parentFile, "valid-import-${System.nanoTime()}.sqlite")
        val source = QuranReadingDatabase.open(sourceFile)
        source.addBookmark(BookmarkType.PAGE, 2, 1, 42, "imported")
        val bytes = source.exportDatabase()
        source.close()
        try {
            database.importDatabase(bytes)
            assertEquals("imported", database.allBookmarks().single().note)
            database.addBookmark(BookmarkType.AYAH, 1, 1, 1, "after")
            assertEquals(2, database.allBookmarks().size)
        } finally {
            sourceFile.delete()
        }
    }

    @Test
    fun importRejectsForeignKeyViolationsAndKeepsPreviousData() {
        database.addBookmark(BookmarkType.AYAH, 18, 1, 293, "keep")
        val sourceFile = File(dbFile.parentFile, "invalid-fk-${System.nanoTime()}.sqlite")
        val source = QuranReadingDatabase.open(sourceFile)
        source.close()
        SQLiteDatabase.openDatabase(sourceFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { raw ->
            raw.execSQL("PRAGMA foreign_keys=OFF")
            raw.execSQL("INSERT INTO khatma_read_ayahs VALUES ('missing', 1, 1, 1, '2026-12-01T00:00:00Z')")
        }
        try {
            assertTrue(runCatching { database.importDatabase(sourceFile.readBytes()) }.isFailure)
            assertEquals("keep", database.allBookmarks().single().note)
        } finally {
            sourceFile.delete()
        }
    }

    @Test
    fun testDailyStreakCalculation() {
        val now = Instant.now()
        // Record 3 consecutive days: today, yesterday, 2 days ago
        database.recordDailyReadingActivity(ayahsCount = 10, pagesCount = 1, seconds = 600, on = now)
        database.recordDailyReadingActivity(ayahsCount = 10, pagesCount = 1, seconds = 500, on = now.minus(1, ChronoUnit.DAYS))
        database.recordDailyReadingActivity(ayahsCount = 10, pagesCount = 1, seconds = 700, on = now.minus(2, ChronoUnit.DAYS))

        val (current, longest, total) = database.calculateStreaks(now)
        assertEquals(3, current)
        assertEquals(3, longest)
        assertEquals(3, total)
    }

    @Test
    fun testReadingActivityAndLifetimeStats() {
        val now = Instant.now()
        val active = database.getOrCreateActiveKhatma()
        database.recordReadAyahs(active.id, listOf(Triple(1, 1, 1), Triple(1, 2, 1)))
        database.recordDailyReadingActivity(ayahsCount = 15, pagesCount = 2, seconds = 120, on = now)
        database.recordDailyReadingActivity(ayahsCount = 20, pagesCount = 3, seconds = 180, on = now)

        assertEquals(300, database.lifetimeReadingSeconds())
        assertEquals(2, database.lifetimeReadAyahsCount())
    }
}
