package com.shazlka.qiraat.ui

import com.shazlka.qiraat.core.AyahKey
import com.shazlka.qiraat.core.CharType
import com.shazlka.qiraat.core.LineDecoration
import com.shazlka.qiraat.core.MushafLine
import com.shazlka.qiraat.core.MushafPage
import com.shazlka.qiraat.core.MushafWord
import com.shazlka.qiraat.core.PageLayout
import com.shazlka.qiraat.core.PageMetadata
import com.shazlka.qiraat.memorization.MemorizationPageProgress
import com.shazlka.qiraat.memorization.MemorizationStatus
import com.shazlka.qiraat.memorization.PageMix
import com.shazlka.qiraat.settings.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessibilityTest {
    @Test
    fun minimumTouchTargetIsAtLeast48Dp() {
        assertTrue(TouchTarget.MIN_DP >= 48)
    }

    @Test
    fun readerAccessibilityLabelsMatchIos() {
        assertEquals("صفحة 1", ReaderAccessibility.pageLabel(1, AppLanguage.ARABIC))
        assertEquals("Page 1", ReaderAccessibility.pageLabel(1, AppLanguage.ENGLISH))
        assertEquals("صفحة ١٢", ReaderAccessibility.pageNumberLabel(12, AppLanguage.ARABIC))
        assertEquals("Page 12", ReaderAccessibility.pageNumberLabel(12, AppLanguage.ENGLISH))
        assertEquals("الصفحة التالية", ReaderAccessibility.nextPageAction(AppLanguage.ARABIC))
        assertEquals("الصفحة السابقة", ReaderAccessibility.previousPageAction(AppLanguage.ARABIC))
        assertEquals("فتح الفهرس", ReaderAccessibility.openIndexAction(AppLanguage.ARABIC))
        assertEquals("Open the index", ReaderAccessibility.openIndexAction(AppLanguage.ENGLISH))
        assertEquals("خيارات الآية", ReaderAccessibility.ayahOptionsAction(AppLanguage.ARABIC))
        assertEquals("Ayah options", ReaderAccessibility.ayahOptionsAction(AppLanguage.ENGLISH))
        assertEquals("جزء ١، حزب ٢، الربع ٣ من ٤", ReaderAccessibility.sectionLabel(1, 2, 3, AppLanguage.ARABIC))
        assertEquals("Juz 1, Hizb 2, quarter 3 of 4", ReaderAccessibility.sectionLabel(1, 2, 3, AppLanguage.ENGLISH))
        assertEquals("ختمة ٤٥٪", ReaderAccessibility.khatmaLabel(45, AppLanguage.ARABIC))
        assertEquals("Khatma 45%", ReaderAccessibility.khatmaLabel(45, AppLanguage.ENGLISH))
        assertEquals("القراءات العشر: الإمام نافع", ReaderAccessibility.qiraatFilterLabel("الإمام نافع", AppLanguage.ARABIC))
        assertEquals("مفعّلة", ReaderAccessibility.qiraatEnabledState(true, AppLanguage.ARABIC))
        assertEquals("متوقفة", ReaderAccessibility.qiraatEnabledState(false, AppLanguage.ARABIC))
        assertEquals("الجمعة، لم يُقرأ", ReaderAccessibility.weeklyDayLabel("الجمعة", false, "—"))
        assertEquals("الجمعة، ١٥ د", ReaderAccessibility.weeklyDayLabel("الجمعة", true, "١٥ د"))

        val progress = MemorizationPageProgress(
            page = 42,
            state = MemorizationStatus.MASTERED,
            mix = PageMix(
                counts = mapOf(MemorizationStatus.MASTERED to 7),
                fractions = mapOf(MemorizationStatus.MASTERED to 0.7),
                ayahCount = 10,
                masteredAyahs = 7,
            ),
        )
        assertEquals(
            "صفحة ٤٢: متقن، ٧ من ١٠ آيات متقنة",
            ReaderAccessibility.memorizationPageSummary(42, progress, AppLanguage.ARABIC),
        )
        assertEquals(
            "Page 42: Mastered, 7 of 10 ayat mastered",
            ReaderAccessibility.memorizationPageSummary(42, progress, AppLanguage.ENGLISH),
        )
    }

    @Test
    fun pageAccessibilityBuildsOrderedNodesForPageHeaderBasmalaAyahAndMarkedWords() {
        val ayah = AyahKey(1, 4)
        val word1 = MushafWord("w1", 1, 3, 1, ayah, 1, CharType.WORD, "g1", "مَـٰلِكِ")
        val word2 = MushafWord("w2", 1, 3, 2, ayah, 2, CharType.WORD, "g2", "يَوْمِ")
        val end = MushafWord("w3", 1, 3, 3, ayah, 3, CharType.END, "g3", "٤")
        val page = MushafPage(
            number = 1,
            lines = listOf(
                MushafLine(1, emptyList(), LineDecoration(surahHeader = 1, basmala = false)),
                MushafLine(2, emptyList(), LineDecoration(surahHeader = null, basmala = true)),
                MushafLine(3, listOf(word1, word2, end), null),
            ),
            metadata = PageMetadata(1, ayah, ayah, listOf("الفاتحة"), 1, 1, 1),
        )
        val layout = PageLayout(page, 400f, 800f, mapOf(1 to 7)) { _, _ -> 40f }

        val nodes = MushafPageAccessibility.buildNodes(
            page = page,
            layout = layout,
            width = 400f,
            height = 800f,
            surahNames = mapOf(1 to "الفاتحة"),
            isPageBookmarked = true,
            bookmarkedAyahs = setOf(ayah),
            isWordMarked = { it.id == "w1" },
            highlightedWordIDs = setOf("w2"),
            showsAyahMarker = true,
            ayahStatuses = mapOf(ayah to MemorizationStatus.MASTERED),
        )

        assertEquals(7, nodes.size)
        assertEquals("صفحة 1", nodes[0].label)
        assertEquals("عليها علامة", nodes[0].stateDescription)
        assertEquals("سورة الفاتحة", nodes[1].label)
        assertTrue(nodes[1].isHeading)
        assertEquals(ReaderAccessibility.BASMALA_LABEL, nodes[2].label)
        assertEquals("الآية 4، مَـٰلِكِ يَوْمِ", nodes[3].label)
        assertEquals("عليها علامة", nodes[3].stateDescription)
        assertEquals("مَـٰلِكِ، فيها قراءات", nodes[4].label)
        assertEquals("نتيجة البحث: يَوْمِ", nodes[5].label)
        assertEquals("حالة الحفظ: متقن", nodes[6].label)
    }
}
