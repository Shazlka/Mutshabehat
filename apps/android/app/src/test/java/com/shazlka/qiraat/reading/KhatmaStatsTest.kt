package com.shazlka.qiraat.reading

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.shazlka.qiraat.core.AyahKey
import com.shazlka.qiraat.core.AyahLayoutRow
import com.shazlka.qiraat.core.MushafDatabase
import com.shazlka.qiraat.core.Surah
import com.shazlka.qiraat.memorization.QuranIndex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

/** The khatma percentage is counted in Mushaf pages like the iOS app, not taken from the stored column. */
@RunWith(RobolectricTestRunner::class)
class KhatmaStatsTest {
    @Test
    fun percentIsPagesOutOfSixHundredFour() {
        assertEquals(0.0, khatmaPercent(0, false), 0.0)
        assertEquals(50.0, khatmaPercent(302, false), 1e-9)
        assertEquals(31.788, khatmaPercent(192, false), 1e-3)
    }

    @Test
    fun staysBelowOneHundredUntilEveryAyahIsRead() {
        assertEquals(99.0, khatmaPercent(604, false), 0.0)
        assertEquals(100.0, khatmaPercent(604, true), 0.0)
        assertEquals(100.0, khatmaPercent(10, true), 0.0)
    }

    @Test
    fun ignoresOutOfRangePageCounts() {
        assertEquals(0.0, khatmaPercent(-5, false), 0.0)
        assertEquals(99.0, khatmaPercent(9999, false), 0.0)
    }

    @Test
    fun formatsContiguousAyahRangesAndCalculatesJuz() {
        assertEquals("١–٥، ٨، ١٠–١٢", khatmaStatsFormatRanges(listOf(12, 1, 2, 3, 4, 5, 8, 10, 11, 2)))
        assertEquals("", khatmaStatsFormatRanges(emptyList()))
        assertEquals(15.0, khatmaStatsDayJuz(0, 302), 1e-6)
        assertEquals(1.0, khatmaStatsDayJuz(6236 / 30, 0), 0.05)
    }

    @Test
    fun precomputesSurahCountsForAllFilters() {
        val empty = KhatmaStatsSurahCounts.from(emptyList())
        assertEquals(KhatmaStatsSurahCounts(all = 0, remaining = 0, completed = 0, started = 0), empty)

        val surahs = listOf(
            SurahProgress(1, "الفاتحة", readAyahsCount = 7, totalAyahsCount = 7, firstPage = 1),
            SurahProgress(2, "البقرة", readAyahsCount = 5, totalAyahsCount = 286, firstPage = 2),
            SurahProgress(3, "آل عمران", readAyahsCount = 0, totalAyahsCount = 200, firstPage = 50),
            SurahProgress(112, "الإخلاص", readAyahsCount = 4, totalAyahsCount = 4, firstPage = 604),
            SurahProgress(113, "الفلق", readAyahsCount = 2, totalAyahsCount = 5, firstPage = 604),
        )
        val counts = KhatmaStatsSurahCounts.from(surahs)

        assertEquals(5, counts.all)
        assertEquals(3, counts.remaining)
        assertEquals(2, counts.completed)
        assertEquals(2, counts.started)
        assertEquals(surahs.size, counts.count(SurahProgressFilter.ALL))
        assertEquals(surahs.count { !it.isCompleted }, counts.count(SurahProgressFilter.REMAINING))
        assertEquals(surahs.count { it.isCompleted }, counts.count(SurahProgressFilter.COMPLETED))
        assertEquals(surahs.count { it.isStarted }, counts.count(SurahProgressFilter.STARTED))
    }

    @Test
    fun resolvesPageSessionAyahsViaQuranIndexInExactOrder() {
        val index = QuranIndex(
            rows = listOf(
                AyahLayoutRow(AyahKey(1, 1), page = 1, wordCount = 4),
                AyahLayoutRow(AyahKey(1, 2), page = 1, wordCount = 4),
                AyahLayoutRow(AyahKey(2, 1), page = 2, wordCount = 1),
                AyahLayoutRow(AyahKey(2, 2), page = 2, wordCount = 8),
                AyahLayoutRow(AyahKey(112, 1), page = 604, wordCount = 4),
                AyahLayoutRow(AyahKey(113, 1), page = 604, wordCount = 4),
            ),
            pageJuz = mapOf(1 to 1, 2 to 1, 604 to 30),
        )

        val expected = listOf(
            Triple(1, 1, 1),
            Triple(1, 2, 1),
            Triple(2, 1, 2),
            Triple(2, 2, 2),
        )
        assertEquals(expected, khatmaStatsResolvePageRangeItems(fromPage = 1, toPage = 2, quranIndex = index))
        assertEquals(expected, khatmaStatsResolvePageRangeItems(fromPage = 2, toPage = 1, quranIndex = index))
        assertEquals(
            listOf(Triple(1, 1, 1), Triple(1, 2, 1)),
            khatmaStatsResolvePageRangeItems(fromPage = -5, toPage = 1, quranIndex = index),
        )
        assertEquals(
            listOf(Triple(112, 1, 604), Triple(113, 1, 604)),
            khatmaStatsResolvePageRangeItems(fromPage = 604, toPage = 999, quranIndex = index),
        )
        assertEquals(
            listOf(Triple(1, 2, 1), Triple(2, 1, 2)),
            khatmaStatsResolveSurahRangeItems(
                fromSurah = 1,
                fromAyah = 2,
                toSurah = 2,
                toAyah = 1,
                surahAyahCounts = mapOf(1 to 2, 2 to 2),
                quranIndex = index,
            ),
        )

    }

    @Test
    fun unchangedReloadProducesEqualStatsAndPrecomputesDailyDates() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val readingDbFile = File(context.cacheDir, "test-khatma-stats-${System.nanoTime()}.sqlite")
        val mushafDbFile = File(context.cacheDir, "test-khatma-mushaf-${System.nanoTime()}.sqlite")
        context.assets.open("data/mushaf.sqlite").use { input ->
            mushafDbFile.outputStream().use(input::copyTo)
        }
        val readingDb = QuranReadingDatabase.open(readingDbFile)
        val mushafDb = MushafDatabase.open(mushafDbFile)
        val scope = CoroutineScope(Dispatchers.Unconfined)
        try {
            val surahs = mushafDb.surahs()
            val index = QuranIndex.load(mushafDb)
            val tracker = ReadingTracker(readingDb, scope)
            val today = LocalDate.of(2026, 12, 4)

            val first = loadKhatmaStats(tracker, surahs, index, today)
            val second = loadKhatmaStats(tracker, surahs, index, today)
            assertNotSame(first, second)
            assertEquals(first, second)
            assertEquals(KhatmaStatsSurahCounts(all = 114, remaining = 114, completed = 0, started = 0), first.surahCounts)

            val sessionInstant = today.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant()
            tracker.recordManualPageRangeSession(
                fromPage = 1,
                toPage = 2,
                sessionDate = sessionInstant,
                durationMinutes = 10,
                pageAyahsResolver = index::ayatOnPage,
            )

            val expectedItems = index.ayatOnPage(1).map { Triple(it.surah, it.ayah, 1) } +
                index.ayatOnPage(2).map { Triple(it.surah, it.ayah, 2) }
            assertEquals(expectedItems, khatmaStatsResolvePageRangeItems(1, 2, index))

            val third = loadKhatmaStats(tracker, surahs, index, today)
            val fourth = loadKhatmaStats(tracker, surahs, index, today)
            assertNotEquals(first, third)
            assertEquals(third, fourth)
            assertEquals(2, third.pagesRead)
            assertEquals(KhatmaStatsSurahCounts(all = 114, remaining = 113, completed = 1, started = 1), third.surahCounts)
            assertTrue(third.days.isNotEmpty())
            assertEquals(khatmaStatsFormatFullDate(today), third.days.first().formattedDate)
        } finally {
            scope.cancel()
            readingDb.close()
            mushafDb.close()
            readingDbFile.delete()
            File("${readingDbFile.path}-wal").delete()
            File("${readingDbFile.path}-shm").delete()
            mushafDbFile.delete()
        }
    }
}
