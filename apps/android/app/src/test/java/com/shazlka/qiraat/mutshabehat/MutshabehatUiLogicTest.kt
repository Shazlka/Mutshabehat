package com.shazlka.qiraat.mutshabehat

import com.shazlka.qiraat.settings.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MutshabehatUiLogicTest {
    @Test
    fun magazineBlocksFollowIosHeroPairPattern() {
        val blocks = buildMagazineBlocks(listOf("a", "b", "c", "d", "e", "f"))

        assertEquals(
            listOf(
                MagazineBlock.Hero("a"),
                MagazineBlock.Pair("b", "c"),
                MagazineBlock.Pair("d", "e"),
                MagazineBlock.Hero("f"),
            ),
            blocks,
        )
    }

    @Test
    fun favoriteFilterDoesNotMutateOrDropNormalView() {
        val groups = listOf(PersonalGroup(id = "a", favorite = false), PersonalGroup(id = "b", favorite = true))

        assertEquals(groups, filterPersonalGroups(groups, favoritesOnly = false))
        assertEquals(listOf("b"), filterPersonalGroups(groups, favoritesOnly = true).map(PersonalGroup::id))
    }

    @Test
    fun stableMagazineColorMatchesIosFnvAndHonorsCustomColor() {
        assertEquals(magazineColorHex("fixed-id", "#55b94f"), magazineColorHex("fixed-id", "55B94F"))
        assertEquals("#123456", magazineColorHex("fixed-id", "#123456"))
    }

    @Test
    fun editorMergePreservesMetadataAndVerseFields() {
        val originalPart = PersonalPart(id = "part", type = "diff2", text = "قديم", sortOrder = 7)
        val originalVerse = PersonalVerse(
            id = "verse",
            groupId = "group",
            surah = "البقرة",
            ayah = 2,
            label = "وسم باقٍ",
            sortOrder = 8,
            parts = listOf(originalPart),
        )
        val original = PersonalGroup(
            id = "group",
            title = "قديم",
            status = "locked",
            favorite = true,
            completed = true,
            note = "ملاحظة",
            unote = "فائدة لا يعرضها محرر مبسط",
            createdAt = "2026-01-02T03:04:05Z",
            updatedAt = "2026-02-03T04:05:06Z",
            verses = listOf(originalVerse),
        )

        val edited = mergeGroupEdits(
            original = original,
            id = original.id,
            title = "جديد",
            color = original.color,
            status = original.status,
            favorite = original.favorite,
            completed = original.completed,
            note = original.note,
            unote = original.unote,
            verses = original.verses,
        )

        assertEquals("جديد", edited.title)
        assertEquals("locked", edited.status)
        assertTrue(edited.completed)
        assertTrue(edited.favorite)
        assertEquals(original.unote, edited.unote)
        assertEquals(original.createdAt, edited.createdAt)
        assertEquals(original.updatedAt, edited.updatedAt)
        assertEquals("وسم باقٍ", edited.verses.single().label)
        assertEquals("diff2", edited.verses.single().parts.single().type)
        assertEquals(0, edited.verses.single().sortOrder)
        assertEquals(0, edited.verses.single().parts.single().sortOrder)
        assertFalse(edited.verses.single().text.isBlank())
    }

    private val verses = listOf(
        PersonalVerse(id = "a", parts = listOf(PersonalPart("p1", "diff2", "قال الملأ"), PersonalPart("p2", "shared", "من قومه", 1))),
        PersonalVerse(id = "b", parts = listOf(PersonalPart("p3", "normal", "قال الذين من قومه"))),
    )

    @Test
    fun movingPartsChangesTheDisplayedOrder() {
        val moved = updateVerse(verses, "a") { it.copy(parts = it.parts.swapped(0, 1)) }

        assertEquals("من قومه قال الملأ", moved[0].text)
        assertEquals(listOf(0, 1), moved[0].parts.map(PersonalPart::sortOrder))
        assertEquals(verses[1], moved[1])
        assertEquals(verses, updateVerse(verses, "gone") { it.copy(ayah = 99) })
    }

    @Test
    fun wordLinkerKeepsUnpaintedVersesAndJoinsNeighbours() {
        assertEquals(verses, applyLinkerWords(verses, verses.map(::linkerWords)))

        val words = verses.map(::linkerWords).toMutableList()
        words[1] = words[1].map { it.copy(type = "unique") }
        val painted = applyLinkerWords(verses, words)

        assertEquals(verses[0], painted[0])
        assertEquals(listOf("قال الذين من قومه" to "unique"), painted[1].parts.map { it.text to it.type })
        assertEquals("b", painted[1].id)
    }

    @Test
    fun autoColorTouchesOnlyTheChosenPair() {
        val three = verses + PersonalVerse(id = "c", label = "x")

        assertEquals(three, autoColorVerses(three, 1, 1))
        assertEquals(three, autoColorVerses(three, 0, 2))
        val colored = autoColorVerses(three, 0, 1)
        assertEquals(three[2], colored[2])
        assertEquals(listOf("a", "b", "c"), colored.map(PersonalVerse::id))
        assertTrue(colored[0].parts.any { it.type == "shared" })
    }

    @Test
    fun surahNamesResolveFromEitherSpelling() {
        assertEquals(2, surahNumberFor(" البقرة ", mapOf(2 to "البقرة"), emptyMap()))
        assertEquals(3, surahNumberFor("آل عمران", emptyMap(), mapOf(3 to "آل عمران")))
        assertEquals(null, surahNumberFor("", mapOf(2 to "البقرة"), emptyMap()))
    }

    @Test
    fun userColoursAreAdjustedOnlyUntilReadable() {
        val white = 0xFFFFFFFF.toInt()
        val blue = 0xFF1D4ED8.toInt()
        assertEquals(blue, readableArgb(blue, white, dark = false))
        assertTrue(contrastRatio(readableArgb(0xFFFFEE88.toInt(), white, dark = false), white) >= 4.5)
        val night = 0xFF1C1C1E.toInt()
        assertTrue(contrastRatio(readableArgb(0xFF0F5132.toInt(), night, dark = true), night) >= 4.5)
    }

    @Test
    fun spokenDiffNamesEachDifferingPartInArabicAndEnglish() {
        val parts = listOf(
            PersonalPart(id = "1", type = "shared", text = "وَإِذْ قَالَ", sortOrder = 0),
            PersonalPart(id = "2", type = "diff", text = "مُوسَىٰ", sortOrder = 1),
            PersonalPart(id = "3", type = "addition", text = "لِقَوْمِهِ ", sortOrder = 2),
            PersonalPart(id = "4", type = "unique", text = "يَـٰقَوْمِ", sortOrder = 3),
            PersonalPart(id = "5", type = "diff2", text = "ٱذْكُرُوا", sortOrder = 4),
            PersonalPart(id = "6", type = "normal", text = "نِعْمَةَ", sortOrder = 5),
            PersonalPart(id = "7", type = "blank", text = "   ", sortOrder = 6),
        )

        assertEquals(
            "وَإِذْ قَالَ مُوسَىٰ، اختلاف لِقَوْمِهِ، زيادة يَـٰقَوْمِ، فريد ٱذْكُرُوا، اختلاف ٢ نِعْمَةَ",
            ArabicDiffAccessibility.label(parts, AppLanguage.ARABIC),
        )
        assertEquals(
            "وَإِذْ قَالَ مُوسَىٰ, difference لِقَوْمِهِ, addition يَـٰقَوْمِ, unique ٱذْكُرُوا, difference 2 نِعْمَةَ",
            ArabicDiffAccessibility.label(parts, AppLanguage.ENGLISH),
        )
    }

    @Test
    fun spokenDiffReadsSharedAndBlankAsPlainTextAndSkipsEmptyParts() {
        val label = ArabicDiffAccessibility.label(
            listOf(
                PersonalPart(id = "1", type = "shared", text = "إِنَّ", sortOrder = 0),
                PersonalPart(id = "2", type = "diff3", text = " ", sortOrder = 1),
                PersonalPart(id = "3", type = "blank", text = "ٱللَّهَ", sortOrder = 2),
            ),
            AppLanguage.ARABIC,
        )
        assertEquals("إِنَّ ٱللَّهَ", label)
        assertEquals("", ArabicDiffAccessibility.label(emptyList(), AppLanguage.ARABIC))
    }

    @Test
    fun everyDifferingPartKindHasBothNonColorUnderlineAndSpokenKind() {
        val styles = partVisualStyles.values.distinct()
        styles.forEach { style ->
            val marksDifference = style.title != "مشترك" && style.title != "فراغ"
            assertEquals(style.title, marksDifference, style.line != PartLine.NONE)
            assertEquals(style.title, marksDifference, style.spokenKind(AppLanguage.ARABIC) != null)
            assertEquals(style.title, marksDifference, style.spokenKind(AppLanguage.ENGLISH) != null)
        }
        assertEquals(partVisualStyles.getValue("diff").line, partVisualStyles.getValue("diff2").line)
        assertEquals(partVisualStyles.getValue("diff").line, partVisualStyles.getValue("diff3").line)
        assertEquals(
            3,
            setOf(
                partVisualStyles.getValue("diff").line,
                partVisualStyles.getValue("addition").line,
                partVisualStyles.getValue("unique").line,
            ).size,
        )
    }

    @Test
    fun hsvAndHexRoundTripForVisualColorPicker() {
        listOf("#55B94F", "#4B63E6", "#FF0000", "#00FF00", "#0000FF", "#000000", "#FFFFFF", "#1A4A6E").forEach { hex ->
            val hsv = hexToHsv(hex)
            assertEquals(hex, hsvToHex(hsv.hue, hsv.saturation, hsv.value))
        }
        assertEquals(Triple(0x00, 0xFF, 0x00), parseHexRgb("#0F0"))
        assertEquals(null, parseHexRgb("not-a-hex"))
        val fallback = hexToHsv("invalid")
        assertEquals("#55B94F", hsvToHex(fallback.hue, fallback.saturation, fallback.value))
    }
}
