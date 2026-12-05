package com.shazlka.qiraat.mutshabehat

import org.junit.Assert.*
import org.junit.Test

class MutshabehatPresentationTest {
    private fun shape(count: Int) = magazineBlocks((1..count).toList()).map { block ->
        when (block) {
            is MagazineBlock.Hero -> "h${block.item}"
            is MagazineBlock.Pair -> "p${block.first}${block.second}"
        }
    }

    @Test fun magazineFeedRepeatsHeroPairPairAndEndsALoneItemAsHero() {
        assertEquals(emptyList<String>(), shape(0))
        assertEquals(listOf("h1"), shape(1))
        assertEquals(listOf("h1", "h2"), shape(2))
        assertEquals(listOf("h1", "p23", "p45", "h6"), shape(6))
        assertEquals(listOf("h1", "p23", "h4"), shape(4))
    }

    @Test fun defaultColourGroupsTakeAStablePaletteColourByIdAsIos() {
        // FNV-1a 64 of "a" is 0xaf63dc4c8601ec8c; unsigned mod 12 = 4 (imperial ruby).
        assertEquals(magazinePalette[4], magazineBaseColor("a", "#55b94f"))
        assertEquals(magazinePalette[4], magazineBaseColor("a", " 55B94F "))
        assertEquals(magazinePalette[4], magazineBaseColor("a", ""))
    }

    @Test fun customColourWinsAndAnUnreadableValueFallsBackToTheIosDefault() {
        assertEquals(0x2563EB, magazineBaseColor("a", "#2563eb"))
        assertEquals(0xAABBCC, magazineBaseColor("a", "#abc"))
        assertEquals(0x55B94F, magazineBaseColor("a", "red!"))
    }

    @Test fun groupColourIsDarkenedOrLightenedUntilItReadsOnTheCard() {
        assertTrue(contrast(0xFFFF00, 0xFFFFFF) < 4.5)
        assertTrue(contrast(readableRgb(0xFFFF00, dark = false), 0xFFFFFF) >= 4.5)
        assertTrue(contrast(readableRgb(0x000080, dark = true), 0x1C1C1E) >= 4.5)
        assertEquals(0x0F5132, readableRgb(0x0F5132, dark = false))
    }

    private fun part(type: String, text: String) = PersonalPart(type = type, text = text)

    @Test fun diffTextAddsASpaceOnlyWhereNeitherSideHasOne() {
        val diff = diffText(listOf(part("shared", "قل"), part("diff", "هو "), part("normal", "الله"), part("unique", " أحد")))
        assertEquals("قل هو الله أحد", diff.text)
        assertEquals(listOf("قل", "هو ", " أحد"), diff.runs.map { diff.text.substring(it.start, it.end) })
        assertEquals(listOf(PartStyle.SHARED, PartStyle.DIFF, PartStyle.UNIQUE), diff.runs.map { it.style })
    }

    @Test fun partTypeAliasesAndNonColourUnderlinesMatchIos() {
        assertEquals(PartStyle.DIFF, PartStyle.of("difference"))
        assertEquals(PartStyle.ADDITION, PartStyle.of("added"))
        assertEquals(PartStyle.UNIQUE, PartStyle.of("removed"))
        assertNull(PartStyle.of("normal"))
        assertEquals(listOf("مشترك", "اختلاف", "اختلاف ٢", "اختلاف ٣", "زيادة", "فريد"), PartStyle.legend.map { it.title })
        assertEquals(
            listOf(PartUnderline.NONE, PartUnderline.SOLID, PartUnderline.SOLID, PartUnderline.SOLID, PartUnderline.DASH, PartUnderline.DOT),
            PartStyle.legend.map { it.underline },
        )
    }

    @Test fun spokenLabelNamesTheKindOfEachDifferingPart() {
        val spoken = spokenDiff(listOf(part("shared", "قل"), part("diff", " هو "), part("blank", "…"), part("normal", "  ")))
        assertEquals("قل هو، اختلاف …", spoken)
    }

    @Test fun favouritesFilterAndHeadings() {
        val a = PersonalGroup(id = "a", favorite = true, verses = listOf(PersonalVerse(surah = "الرعد", ayah = 35), PersonalVerse(surah = "محمد"), PersonalVerse(surah = "الرعد")))
        val b = PersonalGroup(id = "b")
        assertEquals(listOf(a), visibleGroups(listOf(a, b), favoritesOnly = true))
        assertEquals(listOf(a, b), visibleGroups(listOf(a, b), favoritesOnly = false))
        assertEquals("الرعد • محمد", surahLine(a))
        assertEquals("الرعد - آية ٣٥", verseHeading(a.verses[0]))
    }
}
