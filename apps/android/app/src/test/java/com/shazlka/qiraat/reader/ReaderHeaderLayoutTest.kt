package com.shazlka.qiraat.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderHeaderLayoutTest {
    @Test
    fun `font scale is capped like iOS xxxLarge`() {
        assertEquals(1f, cappedReaderFontScale(0.85f), 0f)
        assertEquals(1.2f, cappedReaderFontScale(1.2f), 0f)
        assertEquals(IOS_XXX_LARGE_FONT_SCALE_CAP, cappedReaderFontScale(2f), 0f)
        assertEquals(IOS_LARGE_FONT_SCALE_CAP, cappedReaderFontScale(2f, largeOnly = true), 0f)
    }

    @Test
    fun `page 604 width falls through to bounded tight row at both requested scales`() {
        for (fontScale in listOf(1f, 2f)) {
            val variant = readerHeaderVariant(
                widthDp = 360f,
                fontScale = fontScale,
                surahTitleLength = "الإخلاص · الفلق · الناس".length,
                hasMemorizationMark = true,
                hasQiraatFilter = true,
            )
            assertEquals(ReaderHeaderVariant.TIGHT, variant)
            assertTrue(variant.stacksSection)
            assertFalse(variant.showsKhatmaPercent)
        }
    }

    @Test
    fun `wide header retains full iOS detail`() {
        assertEquals(
            ReaderHeaderVariant.FULL,
            readerHeaderVariant(900f, 1f, 8, hasMemorizationMark = true, hasQiraatFilter = true),
        )
    }

    @Test
    fun `rub and ring geometry matches iOS`() {
        assertEquals(0f, rubSweepAngle(0), 0f)
        assertEquals(90f, rubSweepAngle(1), 0f)
        assertEquals(360f, rubSweepAngle(4), 0f)
        assertEquals(5.4f, khatmaSweepAngle(0.0), 0.001f)
        assertEquals(180f, khatmaSweepAngle(0.5), 0.001f)
    }

    @Test fun threeSurahTitleKeepsKhatmaPercentOnCommonPhones() {
        listOf(384f, 411f).forEach { width ->
            val variant = readerHeaderVariant(width, 1f, "الإخلاص · الفلق · الناس".length, hasMemorizationMark = true, hasQiraatFilter = false)
            org.junit.Assert.assertTrue("$width -> $variant", variant.showsKhatmaPercent)
        }
    }

    @Test fun surahNameKeepsReadableWidthOnA384dpPhone() {
        // Galaxy A24: the unstacked juz/hizb left no room and the surah name vanished.
        val variant = readerHeaderVariant(384f, 1f, "الجاثية".length, hasMemorizationMark = true, hasQiraatFilter = false)
        assertEquals(ReaderHeaderVariant.STACKED, variant)
    }
}
