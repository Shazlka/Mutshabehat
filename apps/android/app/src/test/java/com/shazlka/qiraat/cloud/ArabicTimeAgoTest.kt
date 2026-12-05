package com.shazlka.qiraat.cloud

import org.junit.Assert.assertEquals
import org.junit.Test

class ArabicTimeAgoTest {
    private fun ago(millis: Long) = arabicTimeAgo(1_000_000_000_000L - millis, 1_000_000_000_000L)
    private val minute = 60_000L
    private val hour = 60 * minute
    private val day = 24 * hour

    @Test
    fun underAMinuteIsNow() {
        assertEquals("الآن", ago(0))
        assertEquals("الآن", ago(59_000))
        assertEquals("الآن", ago(-5 * minute))
    }

    @Test
    fun usesArabicPluralForms() {
        assertEquals("منذ دقيقة", ago(minute))
        assertEquals("منذ دقيقتين", ago(2 * minute))
        assertEquals("منذ ٥ دقائق", ago(5 * minute))
        assertEquals("منذ ١١ دقيقة", ago(11 * minute))
        assertEquals("منذ ساعة", ago(hour))
        assertEquals("منذ ٣ ساعات", ago(3 * hour))
        assertEquals("منذ يومين", ago(2 * day))
        assertEquals("منذ ١٥ يومًا", ago(15 * day))
    }
}
