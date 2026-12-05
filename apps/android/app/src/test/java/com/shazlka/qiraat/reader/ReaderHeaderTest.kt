package com.shazlka.qiraat.reader

import com.shazlka.qiraat.core.AyahKey
import com.shazlka.qiraat.core.PageMetadata
import com.shazlka.qiraat.core.QiraatCatalog
import com.shazlka.qiraat.core.QiraatFilter
import com.shazlka.qiraat.settings.AppLanguage.ARABIC
import com.shazlka.qiraat.settings.AppLanguage.ENGLISH
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReaderHeaderTest {
    private val lastPage = PageMetadata(
        page = 604,
        firstAyah = AyahKey(112, 1),
        lastAyah = AyahKey(114, 6),
        surahNames = listOf("الإخلاص", "الفلق", "الناس"),
        juz = 30,
        hizb = 60,
        rubInJuz = 8,
    )

    @Test
    fun threeSurahsRetainReadingOrderAndSinglePrefixes() {
        assertEquals("سورة الإخلاص · سورة الفلق · سورة الناس", readerHeaderTitle(lastPage.surahNames, ARABIC))
        assertEquals("Surah الإخلاص · Surah الفلق · Surah الناس", readerHeaderTitle(lastPage.surahNames, ENGLISH))
        assertEquals("سورة الفلق", readerHeaderTitle(listOf("سورة الفلق"), ARABIC))
        assertEquals("", readerHeaderTitle(emptyList(), ARABIC))
    }

    @Test
    fun lastPageKeepsBothSectionLabelsAndAccessibleQuarter() {
        assertEquals(
            ReaderHeaderSection("جزء ٣٠", "حزب ٦٠", 4, "جزء ٣٠، حزب ٦٠، الربع ٤ من ٤"),
            readerHeaderSection(lastPage, ARABIC),
        )
        assertEquals(
            ReaderHeaderSection("Juz 30", "Hizb 60", 4, "Juz 30, Hizb 60, quarter 4 of 4"),
            readerHeaderSection(lastPage, ENGLISH),
        )
        assertEquals(1, readerHeaderSection(lastPage.copy(hizb = 59, rubInJuz = 5), ARABIC).quarter)
    }

    @Test
    fun tightHeaderReservesMeasuredSpaceForBothEnds() {
        val widthAfterInsets = 320 - 2 * 16
        assertEquals(56, headerRemainingWidth(widthAfterInsets, fixedWidth = 188, gaps = 44))
        assertEquals(0, headerRemainingWidth(widthAfterInsets, fixedWidth = 268, gaps = 44))
    }

    @Test
    fun compactFilterSharesSpaceWithTheTitleWhenBothAreVisible() {
        assertEquals(76, headerFilterBudget(120, target = 44))
        assertEquals(44, headerFilterBudget(63, target = 44))
        assertEquals(29, headerFilterBudget(29, target = 44))
        assertEquals(0, headerFilterBudget(0, target = 44))
    }

    @Test
    fun compactModesKeepBothSectionLabelsAndDropPercentBeforeMarkText() {
        assertEquals(listOf(false, false, true, true, true, true, true), HeaderFit.entries.map { it.stacked })
        assertEquals(listOf(true, true, true, false, false, false, false), HeaderFit.entries.map { it.percent })
        assertEquals(HeaderMark.LABELED, HeaderFit.RING.mark)
        assertEquals(HeaderMark.MINIMAL, HeaderFit.TIGHT.mark)
        assertEquals(1f, HeaderFit.TIGHT.fontScaleCap)
    }

    @Test
    fun filterUsesShortLabelAndKeepsAmbiguousNarratorQualified() {
        val catalog = QiraatCatalog(
            schemaVersion = 1, source = "test", fetchedAt = "", pageCount = 604,
            readers = listOf(
                QiraatCatalog.Reader("Q06", "حمزة", "حمزة", "#884411", 6),
                QiraatCatalog.Reader("Q10", "خلف العاشر", "خلف العاشر", "#552288", 10),
            ),
            narrators = listOf(QiraatCatalog.Narrator("Q06-R01", "Q06", "خلف", "#123456", 1)),
            multiReaderColor = "", performanceColor = "", unresolvedColor = "",
        )
        assertNull(catalog.readerHeaderFilter(QiraatFilter.All))
        assertEquals(
            ReaderHeaderFilter("حمزة", "الإمام حمزة", "#884411"),
            catalog.readerHeaderFilter(QiraatFilter.Reader("Q06")),
        )
        assertEquals(
            ReaderHeaderFilter("خلف عن حمزة", "الراوي خلف عن حمزة", "#123456"),
            catalog.readerHeaderFilter(QiraatFilter.Reading("Q06-R01")),
        )
    }
}
