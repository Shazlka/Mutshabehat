package com.shazlka.qiraat.search

import com.shazlka.qiraat.core.AyahKey
import org.junit.Assert.*
import org.junit.Test

class QuranSearchVariantPillsTest {
    @Test
    fun extractsDistinctSortedVariantPillsAndNormalizesHamzaAlef() {
        val results = listOf(
            AyahSearchResult(AyahKey(2, 2), 2, "ذَٰلِكَ ٱلْكِتَـٰبُ لَا رَيْبَ فِيهِ"),
            AyahSearchResult(AyahKey(2, 4), 2, "وَبِٱلْءَاخِرَةِ هُمْ يُوقِنُونَ"),
            AyahSearchResult(AyahKey(2, 86), 13, "ٱشْتَرَوُا۟ ٱلْحَيَوٰةَ ٱلدُّنْيَا بِٱلْءَاخِرَةِ"),
            AyahSearchResult(AyahKey(3, 145), 68, "ثَوَابَ ٱلْءَاخِرَةِ وَءَاخِرَةً"),
        )
        val pills = extractSearchVariantPills(results, "اخرة")
        assertTrue(pills.isNotEmpty())
        assertTrue(pills.any { it.contains("آخرة") })
        // Unprefixed forms sort before "ال" / "وال" / "بال" forms.
        val unprefixedIdx = pills.indexOfFirst { !it.startsWith("ال") && !it.startsWith("وال") && !it.startsWith("بال") }
        val prefixedIdx = pills.indexOfFirst { it.startsWith("ال") || it.startsWith("وال") || it.startsWith("بال") }
        if (unprefixedIdx >= 0 && prefixedIdx >= 0) {
            assertTrue(unprefixedIdx < prefixedIdx)
        }
        assertTrue(extractSearchVariantPills(results, "   ").isEmpty())
    }

    @Test
    fun filtersSearchResultsBySelectedVariantPill() {
        val r1 = AyahSearchResult(AyahKey(2, 4), 2, "وَبِٱلْءَاخِرَةِ هُمْ يُوقِنُونَ")
        val r2 = AyahSearchResult(AyahKey(2, 2), 2, "ذَٰلِكَ ٱلْكِتَـٰبُ لَا رَيْبَ فِيهِ")
        val all = listOf(r1, r2)

        assertEquals(all, filterSearchResultsByVariant(all, null))
        val filtered = filterSearchResultsByVariant(all, "وبالآخرة")
        assertEquals(listOf(r1), filtered)
    }
}
