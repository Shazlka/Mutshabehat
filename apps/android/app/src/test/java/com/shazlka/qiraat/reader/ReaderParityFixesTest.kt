package com.shazlka.qiraat.reader

import com.shazlka.qiraat.core.QiraatRuling
import com.shazlka.qiraat.core.QiraatPageData
import com.shazlka.qiraat.core.QiraatSearchIndex
import com.shazlka.qiraat.core.QiraatStore
import com.shazlka.qiraat.core.QiraatVariant
import com.shazlka.qiraat.core.MushafWordCoordinate
import com.shazlka.qiraat.core.UsulCategory
import com.shazlka.qiraat.core.UsulPlace
import com.shazlka.qiraat.settings.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderParityFixesTest {
    @Test
    fun qiraatFooterRoutesToQiraatSearchAndHonoursFarshOnly() {
        assertEquals(1, QIRAAT_SEARCH_HUB_TAB)
        assertTrue(showsUsulMenu(hidesUsul = false))
        assertFalse(showsUsulMenu(hidesUsul = true))
    }

    @Test
    fun headerMarkTargetsCurrentPageAndCelebrationTargetsReadingStatistics() {
        assertEquals(417, pageSheetForHeader(417))
        assertEquals(AppTab.READING_STATS, khatmaStatisticsDestination())
    }

    @Test
    fun pageSheetUsesIosMasteredSummaryCopy() {
        assertEquals("٣ من ٧ آيات متقنة", pageMasteredSummary(3, 7, AppLanguage.ARABIC))
        assertEquals("3 of 7 ayat mastered", pageMasteredSummary(3, 7, AppLanguage.ENGLISH))
    }

    @Test
    fun loadFailureOffersTheIosCopyAndOnlyFailedStateCanRetry() {
        assertEquals("تعذّر فتح بيانات المصحف", READER_LOAD_FAILURE_TITLE)
        assertEquals("إعادة المحاولة", READER_LOAD_RETRY_TITLE)
        assertTrue(ReaderState.Failed("broken").canRetry())
        assertFalse(ReaderState.Loading.canRetry())
        assertFalse(ReaderState.Ready(1).canRetry())
    }

    @Test
    fun usulSearchReturnsEveryPlaceWithoutTheOldTwoHundredLimit() {
        val places = (1..250).map { number ->
            UsulPlace(
                id = "place-$number",
                page = number,
                surah = if (number == 250) 2 else 1,
                ayah = number,
                startToken = 1,
                endAyah = number,
                endToken = 1,
                baseText = if (number == 250) "الضالين" else "موضع $number",
                rulings = emptyList<QiraatRuling>(),
            )
        }
        val category = UsulCategory("USUL_MADD", "المد", "#012351", places)

        assertEquals(250, filterUsulPlaces(category, "", mapOf(1 to "الفاتحة", 2 to "البقرة")).size)
        assertEquals(listOf("place-250"), filterUsulPlaces(category, "الضالين", emptyMap()).map { it.id })
        assertEquals(listOf("place-250"), filterUsulPlaces(category, "البقرة", mapOf(2 to "البقرة")).map { it.id })
        assertEquals(listOf(category), filterUsulCategories(listOf(category), "المد"))
    }

    @Test
    fun qiraatSearchExposesTheThreeIosScopes() {
        assertEquals(listOf("قارئ/راوٍ", "كلمة", "باب"), QiraatSearchScope.entries.map { it.label })
    }

    @Test
    fun qiraatWordSearchCanPreserveOrIgnoreTashkeel() {
        val page = QiraatPageData(
            pageNumber = 1,
            variants = listOf(QiraatVariant("v1", 1, 1, 1, hafsText = "مَـٰلِكِ", variantText = "مَلِكِ")),
        )
        val catalog = """{"schemaVersion":1,"source":"test","fetchedAt":"now","pageCount":604,"readers":[],"narrators":[],"multiReaderColor":"#000000","performanceColor":"#000000","unresolvedColor":"#000000"}"""
        val pageJson = """{"pageNumber":1,"variants":[{"id":"v1","surah":1,"ayah":1,"startToken":1,"hafsText":"مَـٰلِكِ","variantText":"مَلِكِ"}]}"""
        QiraatStore.fromReader(reader = { name -> if (name == "catalog.json") catalog else if (name == "page-001.json") pageJson else error(name) }).use { store ->
            val index = QiraatSearchIndex(store, mapOf(MushafWordCoordinate(1, 1, 1) to 1), listOf(page))

            assertEquals(1, qiraatWordResults(index, store, "مُلِكِ", ignoreTashkeel = true).size)
            assertTrue(qiraatWordResults(index, store, "مُلِكِ", ignoreTashkeel = false).isEmpty())
            assertEquals(1, qiraatWordResults(index, store, "مَلِكِ", ignoreTashkeel = false).size)
        }
    }

    @Test
    fun quranSearchRunsLiveFromTwoCanonicalCharactersWithQuarterSecondDebounce() {
        assertEquals(250L, QURAN_SEARCH_DEBOUNCE_MILLIS)
        assertFalse(shouldRunLiveQuranSearch(""))
        assertFalse(shouldRunLiveQuranSearch("ا"))
        assertTrue(shouldRunLiveQuranSearch("الله"))
        assertTrue(shouldRunLiveQuranSearch("بِسْ"))
    }
}
