package com.shazlka.qiraat.reading

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@RunWith(RobolectricTestRunner::class)
class AddReadingSessionTest {
    private lateinit var readingDbFile: File
    private lateinit var readingDb: QuranReadingDatabase
    private lateinit var scope: CoroutineScope
    private lateinit var tracker: ReadingTracker

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        readingDbFile = File(context.cacheDir, "test-add-session-${System.nanoTime()}.sqlite")
        readingDb = QuranReadingDatabase.open(readingDbFile)
        scope = CoroutineScope(Dispatchers.Unconfined)
        tracker = ReadingTracker(readingDb, scope)
    }

    @After
    fun tearDown() {
        scope.cancel()
        readingDb.close()
        readingDbFile.delete()
    }

    @Test
    fun rangeValidationRejectsEndBeforeStart() {
        assertFalse(AddSessionLogic.isAyahRangeInvalid(1, 1, 1, 7))
        assertFalse(AddSessionLogic.isAyahRangeInvalid(1, 5, 2, 1))
        assertTrue(AddSessionLogic.isAyahRangeInvalid(1, 5, 1, 3))
        assertTrue(AddSessionLogic.isAyahRangeInvalid(3, 1, 2, 10))
    }

    @Test
    fun estimatedAyahCountCoversSurahAyahAndPageModes() {
        val counts = mapOf(1 to 7, 2 to 286, 3 to 200)

        assertEquals(
            286,
            AddSessionLogic.estimatedAyahCount(
                mode = ReadingSessionRangeMode.BY_SURAH,
                selectedSurah = 2,
                fromSurah = 1,
                fromAyah = 1,
                toSurah = 1,
                toAyah = 7,
                fromPage = 1,
                toPage = 1,
                surahAyahCounts = counts,
            ),
        )

        assertEquals(
            5,
            AddSessionLogic.estimatedAyahCount(
                mode = ReadingSessionRangeMode.BY_AYAH,
                selectedSurah = 1,
                fromSurah = 1,
                fromAyah = 3,
                toSurah = 1,
                toAyah = 7,
                fromPage = 1,
                toPage = 1,
                surahAyahCounts = counts,
            ),
        )

        // Cross-surah: surah 1 ayahs 5..7 (3) + all of surah 2 (286) + surah 3 ayahs 1..10 (10) = 299
        assertEquals(
            299,
            AddSessionLogic.estimatedAyahCount(
                mode = ReadingSessionRangeMode.BY_AYAH,
                selectedSurah = 1,
                fromSurah = 1,
                fromAyah = 5,
                toSurah = 3,
                toAyah = 10,
                fromPage = 1,
                toPage = 1,
                surahAyahCounts = counts,
            ),
        )

        assertEquals(
            45,
            AddSessionLogic.estimatedAyahCount(
                mode = ReadingSessionRangeMode.BY_PAGE,
                selectedSurah = 1,
                fromSurah = 1,
                fromAyah = 1,
                toSurah = 1,
                toAyah = 7,
                fromPage = 10,
                toPage = 12,
                surahAyahCounts = counts,
            ),
        )
    }

    @Test
    fun quickDurationsMatchIosOptions() {
        assertEquals(listOf(5, 10, 15, 20, 30, 45, 60), AddSessionLogic.quickDurations)
    }

    @Test
    fun manualSessionWithPickedPastDateRecordsUnderThatDate() {
        val zone = ZoneId.systemDefault()
        val pickedDate = LocalDate.now(zone).minusDays(3)
        val pickedInstant = AddSessionLogic.composeSessionInstant(pickedDate, LocalTime.of(9, 30), zone)

        val recorded = tracker.recordManualSession(
            fromSurah = 1,
            fromAyah = 1,
            toSurah = 1,
            toAyah = 7,
            sessionDate = pickedInstant,
            durationMinutes = 10,
            surahAyahCounts = mapOf(1 to 7),
            pageResolver = { _, _ -> 1 },
        )

        assertEquals(7, recorded)
        val expectedDayKey = pickedDate.format(DateTimeFormatter.ISO_LOCAL_DATE)
        val days = tracker.db.readingDaysSet(pickedDate.minusDays(1), pickedDate.plusDays(1))
        assertTrue("Expected session to be recorded on $expectedDayKey, got $days", expectedDayKey in days)
    }
}
