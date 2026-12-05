package com.shazlka.qiraat.core

import org.junit.Assert.*
import org.junit.Test

class QiraatCoreTest {
    private val catalog = QiraatCatalog(1, "test", null, "now", 604,
        listOf(QiraatCatalog.Reader("Q01", "نافع المدني", "نافع", "#2563EB", 1), QiraatCatalog.Reader("Q06", "حمزة الكوفي", "حمزة", "#DC2626", 6)),
        listOf(QiraatCatalog.Narrator("Q01-R01", "Q01", "قالون", "#60A5FA", 1), QiraatCatalog.Narrator("Q01-R02", "Q01", "ورش", "#1D4ED8", 2),
            QiraatCatalog.Narrator("Q06-R01", "Q06", "خلف", "#F87171", 1), QiraatCatalog.Narrator("Q06-R02", "Q06", "خلاد", "#B91C1C", 2)),
        "#3F6212", "#4F46E5", "#8a8a8a")

    @Test fun crossAyahRulingUsesIosSpanRules() {
        val ruling = QiraatRuling("r", surah = 2, ayah = 5, startToken = 3, endToken = 2, endAyah = 7)
        assertTrue(ruling.touches(2, 5, 3)); assertFalse(ruling.touches(2, 5, 2))
        assertTrue(ruling.touches(2, 6, 40)); assertTrue(ruling.touches(2, 7, 2)); assertFalse(ruling.touches(2, 7, 3))
    }

    @Test fun markerRollsBothNarratorsUpToReaderColor() {
        val variant = QiraatVariant("v", 2, 3, 1, hafsText = "كلمة", variantText = "كلمه", readingIds = listOf("Q01-R01", "Q01-R02"))
        val marks = QiraatMarks(catalog, QiraatPageData(2, listOf(variant)))
        assertEquals(VariantStyle.Single("#2563EB"), marks.variantMarker(2, 3, 1, QiraatFilter.All)?.style)
        assertEquals("#2563EB", marks.wordMarks(2, 3, 1, QiraatFilter.All)?.textColor)
    }

    @Test fun multiReaderAndPerformanceFollowIosColors() {
        val multi = QiraatVariant("v", 2, 3, 1, hafsText = "أ", variantText = "ب", readingIds = listOf("Q01-R01", "Q06-R02"))
        val performance = QiraatVariant("p", 2, 3, 2, hafsText = "أ", variantText = "أ", readingIds = listOf("Q06-R01"))
        val marks = QiraatMarks(catalog, QiraatPageData(2, listOf(multi, performance)))
        assertEquals(VariantStyle.MultiReader(listOf("#2563EB", "#DC2626")), marks.variantMarker(2, 3, 1, QiraatFilter.All)?.style)
        assertEquals("#3F6212", marks.wordMarks(2, 3, 1, QiraatFilter.All)?.textColor)
        assertEquals("#4F46E5", marks.wordMarks(2, 3, 2, QiraatFilter.All)?.textColor)
    }

    @Test fun bikhilafUsesNarratorColorForDottedLine() {
        val variant = QiraatVariant("v", 2, 3, 1, hafsText = "أ", variantText = "ب", description = "بخلف عنه", readingIds = listOf("Q01-R02"))
        val mark = QiraatMarks(catalog, QiraatPageData(2, listOf(variant))).wordMarks(2, 3, 1, QiraatFilter.All)
        assertEquals(QiraatUnderline.Solid("#1D4ED8"), mark?.alternateUnderline)
    }

    @Test fun filterStorageAndArabicLabelsMatchIos() {
        assertEquals(QiraatFilter.Reading("Q01-R02"), QiraatFilter.fromStorage("reading:Q01-R02"))
        assertNull(QiraatFilter.fromStorage("reader:"))
        assertEquals("خلاف في الرسم", differenceTypeLabelAr("ORTHOGRAPHY"))
        assertEquals("غير مصنَّف", differenceTypeLabelAr("UNKNOWN"))
    }

    @Test fun authorityPillsStayInCanonicalReaderOrder() {
        assertEquals(listOf("الراوي ورش", "الإمام حمزة"), rollupAuthorityPills(listOf("Q06-R02", "Q01-R02", "Q06-R01"), catalog).map { it.name })
    }

    @Test fun pageTintIsExactlyFivePercent() {
        val mixed = QiraatPageTint.mixed(QiraatColor(1.0, 1.0, 1.0), QiraatColor(0.0, 0.0, 0.0))
        assertEquals(.95, mixed.red, .0001); assertEquals(.95, mixed.green, .0001)
    }

    @Test fun readingFormPortsIosSilatAndNaqlScalarRules() {
        assertFalse(QiraatReadingForm.display("أُو۟لَـٰٓئِكَ").contains('\u06DF'))
        val silat = requireNotNull(QiraatReadingForm.form("كَأَنَّهُمْ", "قرأ بصلة ميم الجمع وصلا.", "USUL_MIM_JAM"))
        assertTrue(silat.endsWith("\u06E5")); assertFalse(silat.contains('\u0652')); assertTrue(silat.contains("مُ"))
        val naql = requireNotNull(QiraatReadingForm.form("وَٱلْأَرْضَ", "قرأ بالنقل مع ترك السكت.", "USUL_SAKT"))
        assertFalse(naql.contains('أ')); assertTrue(naql.contains("لَ"))
        assertNull(QiraatReadingForm.form("وَٱلْأَرْضَ", "قرأ بالسكت وصلاً، ووقف بالسكت والنقل.", "USUL_SAKT"))
    }

    @Test fun readingFormPortsIosCrossWordNaql() {
        val form = requireNotNull(QiraatReadingForm.form("مِنْ", "قرأ بالنقل وصلاً ووقفا.", "USUL_NAQL", nextWord = "ءَامَنَ"))
        assertTrue(form.contains(' ')); assertFalse(form.contains('\u0652')); assertFalse(form.contains('ء'))
        assertNotNull(QiraatReadingForm.form("أَفْلَحَ", "قرأ بالنقل وصلاً ووقفا.", "USUL_NAQL", previousWord = "قَدْ"))
        assertNull(QiraatReadingForm.form("عَذَابٌ", "قرأ بالنقل وصلاً ووقفا.", "USUL_SAKT", nextWord = "أَلِيمٌ"))
    }

    @Test fun legendEntriesIncludeThreeTabsAndRespectHidesUsul() {
        val usul = listOf(QiraatLegendCategory("IMALAH_TAQLIL", "الممال والمقلل", "#EA580C"))
        val all = QiraatLegend.entries(catalog, usulCategories = usul, hidesUsul = false)
        assertEquals(9, all.count { it.group == QiraatLegendGroup.MARKS })
        assertEquals(6, all.count { it.group == QiraatLegendGroup.READERS })
        assertEquals(1, all.count { it.group == QiraatLegendGroup.USUL })

        val farshOnly = QiraatLegend.entries(catalog, usulCategories = usul, hidesUsul = true)
        assertEquals(4, farshOnly.count { it.group == QiraatLegendGroup.MARKS })
        assertEquals(0, farshOnly.count { it.group == QiraatLegendGroup.USUL })
    }

    @Test fun legendMarksDrawnMatchesWordMarksGeometry() {
        val marks = WordMarks(
            textColor = "#3F6212",
            underline = QiraatUnderline.Segments(listOf("#2563EB", "#DC2626")),
            dottedUnderlineColor = "#EA580C",
            familyDotColor = "#059669",
            imalahDot = ImalahTaqlilMarker("#EA580C", filled = false),
        )
        assertEquals(
            listOf(
                QiraatLegendMark.SEGMENTED_LINE,
                QiraatLegendMark.DOTTED_LINE,
                QiraatLegendMark.FAMILY_DOT,
                QiraatLegendMark.IMALAH_RING,
            ),
            QiraatLegendMark.drawn(marks, catalog),
        )
    }

    @Test fun referenceConsistencyChecksScopeSideAndDurrahSubset() {
        val tenCatalog = QiraatCatalog(
            1, "test", null, "now", 604,
            readers = listOf(
                QiraatCatalog.Reader("Q01", "نافع", "نافع", "#2563EB", 1),
                QiraatCatalog.Reader("Q06", "حمزة", "حمزة", "#DC2626", 6),
                QiraatCatalog.Reader("Q08", "أبو جعفر", "أبو جعفر", "#9333EA", 8),
                QiraatCatalog.Reader("Q09", "يعقوب", "يعقوب", "#0284C7", 9),
            ),
            narrators = listOf(
                QiraatCatalog.Narrator("Q01-R01", "Q01", "قالون", "#60A5FA", 1),
                QiraatCatalog.Narrator("Q01-R02", "Q01", "ورش", "#1D4ED8", 2),
                QiraatCatalog.Narrator("Q06-R01", "Q06", "خلف", "#F87171", 1),
                QiraatCatalog.Narrator("Q06-R02", "Q06", "خلاد", "#B91C1C", 2),
                QiraatCatalog.Narrator("Q08-R01", "Q08", "ابن وردان", "#A855F7", 1),
                QiraatCatalog.Narrator("Q08-R02", "Q08", "ابن جماز", "#7E22CE", 2),
                QiraatCatalog.Narrator("Q09-R01", "Q09", "رويس", "#38BDF8", 1),
                QiraatCatalog.Narrator("Q09-R02", "Q09", "روح", "#0369A1", 2),
            ),
            "#3F6212", "#4F46E5", "#8a8a8a",
        )
        val variant = QiraatVariant(
            id = "v1", surah = 1, ayah = 4, startToken = 1,
            hafsText = "مَـٰلِكِ", variantText = "مَلِكِ",
            readingIds = listOf("Q01-R01", "Q01-R02", "Q08-R01", "Q08-R02", "Q09-R01", "Q09-R02"),
        )
        val store = QiraatReferenceStore.of(emptyList())

        val shatibiyyahExact = QiraatReference(
            variantId = "v1", variantKey = QiraatReferenceStore.key(variant),
            work = QiraatMatn.SHATIBIYYAH, verse = 10, lines = listOf("بيت"),
            side = "variant", readingIds = listOf("Q01"), status = "verified",
        )
        assertEquals(QiraatReferenceConsistency.Consistent, store.consistency(shatibiyyahExact, variant, tenCatalog))

        val shatibiyyahMismatch = shatibiyyahExact.copy(readingIds = listOf("Q06"))
        assertTrue(store.consistency(shatibiyyahMismatch, variant, tenCatalog) is QiraatReferenceConsistency.Mismatch)

        val shatibiyyahComplement = shatibiyyahExact.copy(side = "complement", readingIds = listOf("Q06"))
        assertEquals(QiraatReferenceConsistency.Consistent, store.consistency(shatibiyyahComplement, variant, tenCatalog))

        // Durrah names only those who differ from their ashl, so a subset is consistent.
        val durrahSubset = shatibiyyahExact.copy(work = QiraatMatn.DURRAH, readingIds = listOf("Q08"))
        assertEquals(QiraatReferenceConsistency.Consistent, store.consistency(durrahSubset, variant, tenCatalog))

        val unknownScope = shatibiyyahExact.copy(work = QiraatMatn.DURRAH, readingIds = listOf("Q01"))
        assertEquals(QiraatReferenceConsistency.Unknown, store.consistency(unknownScope, variant, tenCatalog))
    }

    @Test fun matnSymbolsDictionaryAndGraphemeSpanResolution() {
        assertEquals("نافع", MatnSymbols.definition(QiraatMatn.SHATIBIYYAH, "أ")?.namesAr)
        assertEquals("أبو جعفر", MatnSymbols.definition(QiraatMatn.DURRAH, "أ")?.namesAr)

        // Arabic line with combining marks: grapheme 0 is "بَ" (2 UTF-16 chars), grapheme 1 is "يْ" (2 UTF-16 chars).
        val line = "بَيْتٌ"
        val mark = MatnSymbolAnnotation(
            work = QiraatMatn.SHATIBIYYAH, verse = 1, line = 0, start = 0, end = 1,
            text = "بَ", symbol = "ب", kind = MatnSymbolKind.NARRATOR,
            readingIds = listOf("Q01-R01"), status = MatnSymbolStatus.VERIFIED,
        )
        val spans = MatnLibrary.resolveSymbolSpans(line, listOf(mark))
        assertEquals(1, spans.size)
        assertEquals(0, spans[0].utf16Start)
        assertEquals(2, spans[0].utf16End)
        assertEquals("بَ", line.substring(spans[0].utf16Start, spans[0].utf16End))
        assertEquals("قالون", mark.namesAr(catalog))
    }

    @Test fun matnLibrarySearchesAcrossAllBooks() {
        val shat = MatnWork(
            QiraatMatn.SHATIBIYYAH, "الشاطبية", "الشاطبي",
            chapters = listOf(MatnChapter("باب", false, listOf(MatnVerse(1, listOf("بَدَأْتُ بِبِسْمِ اللَّهِ"))))),
        )
        val durrah = MatnWork(
            QiraatMatn.DURRAH, "الدرة", "ابن الجزري",
            chapters = listOf(MatnChapter("باب", false, listOf(MatnVerse(1, listOf("قُلِ الْحَمْدُ لِلَّهِ"))))),
        )
        val library = MatnLibrary.create(listOf(shat, durrah))
        val byNumber = library.search("١")
        assertEquals(2, byNumber.size)
        assertEquals(listOf(QiraatMatn.SHATIBIYYAH, QiraatMatn.DURRAH), byNumber.map { it.work })
        assertEquals(1, library.search("الحمد").size)
    }
}
