package com.shazlka.qiraat.reading

import org.junit.Assert.assertEquals
import org.junit.Test

/** Percentages are shown with the iOS rounding (`MemorizationTheme.percent`, `KhatmaSummaryCard`). */
class PercentDisplayTest {
    @Test
    fun memorizationPercentHasOneDecimal() {
        assertEquals("١٩٫٢٪", ArabicDigits.percent(19.21103271327775))
        assertEquals("٠٫٠٪", ArabicDigits.percent(0.0))
        assertEquals("١٠٠٫٠٪", ArabicDigits.percent(100.00000001))
        assertEquals("٠٫٠٪", ArabicDigits.percent(-1.0))
    }

    @Test
    fun khatmaPercentDropsAZeroDecimal() {
        assertEquals("٨٠٪", ArabicDigits.percentUpToOneDecimal(483.0 / 604 * 100))
        assertEquals("٣١٫٨٪", ArabicDigits.percentUpToOneDecimal(192.0 / 604 * 100))
        assertEquals("٠٪", ArabicDigits.percentUpToOneDecimal(0.0))
    }

    @Test
    fun overviewPercentIsCountedInPagesNotTakenFromTheStoredColumn() {
        val overview = ReadingStatsOverview(
            currentKhatma = KhatmaRecord(id = "k", khatmaNumber = 11, startedAt = java.time.Instant.parse("2026-11-28T00:00:00Z"), status = "active"),
            currentStreak = 0, longestStreak = 0, totalReadingDays = 0, completedKhatmasCount = 0,
            totalAyahsReadInCurrentKhatma = 4247, totalQuranAyahs = 6236, totalPagesReadInCurrentKhatma = 483,
            completedSurahsCount = 0, lifetimeAyahsRead = 0, lifetimeReadingSeconds = 0,
        )
        assertEquals(483.0 / 604 * 100, overview.progressPercentage, 1e-9)
    }
}
