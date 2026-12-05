package com.shazlka.qiraat.reader

import androidx.compose.ui.graphics.Color
import com.shazlka.qiraat.core.AyahKey
import com.shazlka.qiraat.core.CharType
import com.shazlka.qiraat.core.MushafWord
import com.shazlka.qiraat.core.QiraatColor
import com.shazlka.qiraat.core.QiraatSelection
import com.shazlka.qiraat.core.QiraatRuling
import com.shazlka.qiraat.core.QiraatVariant
import com.shazlka.qiraat.core.Rect
import com.shazlka.qiraat.memorization.MemorizationStatus
import com.shazlka.qiraat.settings.MushafAppearance
import com.shazlka.qiraat.ui.Contrast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PageDecorationsTest {
    private val ayah = AyahKey(2, 5)
    private fun word(type: CharType) = MushafWord("w", 2, 1, 1, ayah, 3, type, "x", "كلمة")

    private fun color(c: Color) = QiraatColor(c.red.toDouble(), c.green.toDouble(), c.blue.toDouble())

    @Test fun memorizationMarkerSitsOnlyUnderTheAyahEnd() {
        val statuses = mapOf(ayah to MemorizationStatus.MASTERED)
        assertEquals(MemorizationStatus.MASTERED, PageDecorations.memorizationMarker(word(CharType.END), true, statuses))
        assertNull(PageDecorations.memorizationMarker(word(CharType.WORD), true, statuses))
        assertNull(PageDecorations.memorizationMarker(word(CharType.END), false, statuses))
        assertNull(PageDecorations.memorizationMarker(word(CharType.END), true, mapOf(ayah to MemorizationStatus.NOT_MEMORIZED)))
        val disc = PageDecorations.memorizationDisc(Rect(0f, 0f, 40f, 50f), 1f)
        assertEquals(10f, disc.width, 0.001f)
        assertEquals(57f, disc.centerY, 0.001f)
    }

    @Test fun pageRibbonHangsNearTheOuterSide() {
        val right = PageDecorations.pageRibbon(1000f, 2000f, 1f, isRightHandPage = true)
        assertEquals(80f, right.left, 0.001f)
        assertEquals(0f, right.top, 0.001f)
        assertEquals(38f, right.width, 0.001f)
        assertEquals(90f, right.height, 0.001f)
        assertEquals(920f, PageDecorations.pageRibbon(1000f, 2000f, 1f, isRightHandPage = false).right, 0.001f)
        // The iOS minimum size, in density-independent points.
        val small = PageDecorations.pageRibbon(100f, 100f, 3f, isRightHandPage = true)
        assertEquals(42f, small.width, 0.001f)
        assertEquals(72f, small.height, 0.001f)
    }

    @Test fun ayahRibbonStandsAboveTheEndMarker() {
        val ribbon = PageDecorations.ayahRibbon(Rect(0f, 100f, 40f, 140f), 1f)
        assertEquals(12f, ribbon.width, 0.001f)
        assertEquals(20f, ribbon.centerX, 0.001f)
        assertEquals(89.8f, ribbon.top, 0.001f)
        assertEquals(16.2f, ribbon.height, 0.001f)
    }

    @Test fun ribbonHoldsThreeToOneOnEveryPage() {
        MushafAppearance.entries.forEach { appearance ->
            val ribbon = PageDecorations.bookmarkRibbonColor(color(appearance.paperColor), color(appearance.inkColor))
            val drawn = Color(ribbon.red.toFloat(), ribbon.green.toFloat(), ribbon.blue.toFloat())
            assertTrue(appearance.code, Contrast.ratio(drawn, appearance.paperColor) >= Contrast.AA_LARGE)
        }
        assertEquals(
            QiraatColor(0.76, 0.22, 0.18),
            PageDecorations.bookmarkRibbonColor(QiraatColor(1.0, 1.0, 1.0), QiraatColor(0.0, 0.0, 0.0)),
        )
    }

    @Test fun errorReportTextMatchesIos() {
        val selection = QiraatSelection(
            variants = listOf(QiraatVariant("v1", 2, 5, 3), QiraatVariant("v2", 2, 5, 3)),
            rulings = listOf(QiraatRuling("r1", surah = 2, ayah = 5, startToken = 3)),
        )
        assertEquals(
            "بلاغ عن خطأ في القراءات\nالصفحة: 2\nالموضع: 2:5:3\nالكلمة: كلمة\nالوجوه: v1، v2\nالأحكام: r1",
            QiraatErrorReport(WordSelection(word(CharType.WORD), selection)).text,
        )
        assertEquals(
            "بلاغ عن خطأ في القراءات\nالصفحة: 2\nالموضع: 2:5:3\nالكلمة: كلمة",
            QiraatErrorReport(WordSelection(word(CharType.WORD), QiraatSelection())).text,
        )
    }

    @Test fun pageCacheHoldsAsManyPagesAsIos() = assertEquals(12, ReaderViewModel.PAGE_CACHE_LIMIT)
}
