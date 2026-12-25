package com.shazlka.qiraat.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RecitationTest {
    @Test fun foldsSpellingAndPauses() {
        assertEquals(emptyList<RecitationDifference>(), compareRecitation("ٱلْعَـٰلَمِينَ ۝", "العالمين،"))
        assertEquals(emptyList<RecitationDifference>(), compareRecitation("أول ثان", "أول،ثان"))
        assertNull(compareRecitation("أول", " ... "))
    }

    @Test fun keepsPositionAndOriginalScript() {
        assertEquals(listOf(
            RecitationDifference(2, "ثَانٍ", null),
            RecitationDifference(4, "رابع", "بدل"),
        ), compareRecitation("أول ثَانٍ ثالث رابع", "أول ثالث بدل"))
        assertEquals(listOf("زائد", "ثان"),
            compareRecitation("أول ثان", "أول زائد ثان ثان")?.map { it.heard })
        assertEquals(listOf(RecitationDifference(3, null, "زائد")),
            compareRecitation("أول ثان", "أول ثان زائد"))
    }
}
