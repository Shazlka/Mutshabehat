package com.shazlka.qiraat.reading

import com.shazlka.qiraat.core.AyahKey
import com.shazlka.qiraat.core.AyahLayoutRow
import com.shazlka.qiraat.memorization.QuranIndex
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class KhatmaStatsDailyProgressTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun usesCreditsAndCanonicalPageCoverageInsteadOfAggregatedSessions() {
        val index = QuranIndex(
            listOf(
                AyahLayoutRow(AyahKey(1, 1), 1, 1),
                AyahLayoutRow(AyahKey(1, 2), 1, 3),
                AyahLayoutRow(AyahKey(2, 1), 2, 2),
            ),
            mapOf(1 to 1, 2 to 1),
        )
        val file = folder.root.resolve("reading.sqlite")
        val date = Instant.parse("2026-10-25T12:00:00Z")
        QuranReadingDatabase.open(file).use { db ->
            val id = db.getOrCreateActiveKhatma().id
            assertEquals(2, db.recordReadAyahs(id, listOf(Triple(1, 1, 99), Triple(2, 1, 2)), date))
            assertEquals(0, db.recordReadAyahs(id, listOf(Triple(1, 1, 99)), date))
            db.recordDailyReadingActivity(99, 99, 120, date)
            val day = loadDailyProgress(file.path, index).single()
            assertEquals(2, day.ayahs)
            assertEquals(1.25, day.pages, 1e-9)
            assertEquals(0.625, day.juz, 1e-9)
            assertEquals(120, day.seconds)
            assertFalse(day.isLegacy)

            db.removeReadAyahsForSurah(id, 2)
            val corrected = loadDailyProgress(file.path, index).single()
            assertEquals(1, corrected.ayahs)
            assertEquals(0.25, corrected.pages, 1e-9)
            assertEquals(0.125, corrected.juz, 1e-9)
        }
    }
}
