package com.shazlka.qiraat.reading

import com.shazlka.qiraat.core.Surah
import com.shazlka.qiraat.reader.filterIndexSurahs
import com.shazlka.qiraat.reader.indexProgressText
import org.junit.Assert.assertEquals
import org.junit.Test

/** The index and statistics rules shared with iOS (`IndexSheet`, `BookmarksView`, `ReadingDayDetailView`). */
class ReadingParityTest {
    private val surahs = listOf(Surah(1, "الفاتحة", 7, 1, 1), Surah(2, "البقرة", 286, 2, 49), Surah(3, "آل عمران", 200, 50, 76))
    private val progress = mapOf(
        1 to SurahProgress(1, "الفاتحة", 7, 7, 1),
        2 to SurahProgress(2, "البقرة", 10, 286, 2),
    )

    private fun numbers(filter: SurahProgressFilter) = filterIndexSurahs(surahs, progress, "", filter).map { it.number }

    @Test
    fun indexFiltersFollowIos() {
        assertEquals(listOf("الكل", "المتبقي", "المكتمل", "قيد القراءة"), SurahProgressFilter.entries.map { it.title })
        assertEquals(listOf(1, 2, 3), numbers(SurahProgressFilter.ALL))
        assertEquals(listOf(2, 3), numbers(SurahProgressFilter.REMAINING))
        assertEquals(listOf(1), numbers(SurahProgressFilter.COMPLETED))
        assertEquals(listOf(2), numbers(SurahProgressFilter.STARTED))
        assertEquals("مكتملة • 100%", indexProgressText(progress.getValue(1)))
        assertEquals("10/286 • المتبقي: 276", indexProgressText(progress.getValue(2)))
    }

    @Test
    fun summaryPercentUsesWesternDigits() {
        assertEquals("0%", khatmaStatsPercentText(0.0))
        assertEquals("1.2%", khatmaStatsPercentText(7.0 / 604 * 100))
        assertEquals("80%", khatmaStatsPercentText(483.0 / 604 * 100))
        assertEquals("100%", khatmaStatsPercentText(100.0))
    }

    @Test
    fun bookmarkSwipeDeletesOnlyOnALongPull() {
        assertEquals(BookmarkSwipeRest.CLOSED, bookmarkSwipeRest(30f, 1000f, 200f))
        assertEquals(BookmarkSwipeRest.REVEALED, bookmarkSwipeRest(200f, 1000f, 200f))
        assertEquals(BookmarkSwipeRest.REVEALED, bookmarkSwipeRest(599f, 1000f, 200f))
        assertEquals(BookmarkSwipeRest.DELETE, bookmarkSwipeRest(600f, 1000f, 200f))
        assertEquals(BookmarkSwipeRest.CLOSED, bookmarkSwipeRest(0f, 0f, 200f))
    }

    @Test
    fun dayPreviewFollowsStagedChanges() {
        val day = KhatmaStatsDayDetailData(
            dateString = "2026-12-05",
            completedSurahs = listOf(KhatmaStatsCompletedSurah(1, (1..7).toList(), listOf(1))),
            events = listOf(KhatmaStatsDayEvent("a", 7, 1, 60, ""), KhatmaStatsDayEvent("b", 13, 2, 140, "")),
            legacy = null,
        )
        val saved = KhatmaStatsDayTotals(20, 3.0, 200)
        fun preview(surahs: Set<Int> = emptySet(), events: Set<String> = emptySet(), adds: List<KhatmaStatsPendingAdd> = emptyList()) =
            khatmaStatsPreviewTotals(saved, day, surahs, events, false, adds)

        assertEquals(saved, preview())
        assertEquals(KhatmaStatsDayTotals(13, 2.0, 140), preview(events = setOf("a")))
        assertEquals(KhatmaStatsDayTotals(13, 2.0, 130), preview(surahs = setOf(1)))
        val add = KhatmaStatsPendingAdd("p", "", listOf(Triple(2, 1, 2), Triple(2, 2, 2)), 1, 0)
        assertEquals(KhatmaStatsDayTotals(22, 4.0, 260), preview(adds = listOf(add)))
        assertEquals("جلسة قراءة", khatmaStatsEventTime(""))
    }
}
