package com.shazlka.qiraat.reader

import androidx.compose.ui.graphics.Color
import com.shazlka.qiraat.core.CharType
import com.shazlka.qiraat.core.MushafWord
import com.shazlka.qiraat.core.AyahKey
import com.shazlka.qiraat.core.QiraatColor
import com.shazlka.qiraat.core.QiraatPageTint
import com.shazlka.qiraat.core.Rect
import com.shazlka.qiraat.memorization.MemorizationStatus
import com.shazlka.qiraat.ui.Contrast
import kotlin.math.max

/** Measures and colours of the decorations iOS `MushafPageView` draws around the Quran text. Points are dp. */
internal object PageDecorations {
    /** The page's shadow on the desk (iOS layer shadow of a single page). */
    const val PAGE_SHADOW_ELEVATION_DP = 4
    const val PAGE_SHADOW_ALPHA = 0.10f

    private val crimson = QiraatColor(0.76, 0.22, 0.18)

    /** The ribbon's crimson, moved toward the ink only as far as it takes to hold 3:1 on the page. */
    fun bookmarkRibbonColor(paper: QiraatColor, ink: QiraatColor): QiraatColor {
        var ribbon = crimson
        var step = 0
        while (Contrast.ratio(ribbon.compose(), paper.compose()) < Contrast.AA_LARGE && step < 20) {
            ribbon = QiraatPageTint.mixed(ribbon, ink, 0.06)
            step++
        }
        return ribbon
    }

    private fun QiraatColor.compose() = Color(red.toFloat(), green.toFloat(), blue.toFloat())

    /** The page bookmark ribbon, hanging from the top edge near the page's outer side. */
    fun pageRibbon(width: Float, height: Float, density: Float, isRightHandPage: Boolean): Rect {
        val ribbonWidth = max(14f * density, width * 0.038f)
        val ribbonHeight = max(24f * density, height * 0.045f)
        val left = if (isRightHandPage) width * 0.08f else width * 0.92f - ribbonWidth
        return Rect(left, 0f, left + ribbonWidth, ribbonHeight)
    }

    /** The small ribbon over a bookmarked ayah's end marker. */
    fun ayahRibbon(frame: Rect, density: Float): Rect {
        val size = max(7f * density, frame.height * 0.30f)
        val left = frame.centerX - size / 2
        val top = frame.top - size * 0.85f
        return Rect(left, top, left + size, top + size * 1.35f)
    }

    /** The memorization marker: a small square centred under the ayah-end marker. */
    fun memorizationDisc(frame: Rect, density: Float): Rect {
        val size = max(5f * density, frame.height * 0.2f)
        val top = frame.bottom + size * 0.7f - size / 2
        return Rect(frame.centerX - size / 2, top, frame.centerX + size / 2, top + size)
    }

    /** The status to draw under [word]: only under an ayah-end marker, and never for an unmemorized ayah. */
    fun memorizationMarker(
        word: MushafWord,
        showsMarker: Boolean,
        statuses: Map<AyahKey, MemorizationStatus>,
    ): MemorizationStatus? {
        if (!showsMarker || word.charType != CharType.END) return null
        return statuses[word.ayahKey]?.takeIf { it != MemorizationStatus.NOT_MEMORIZED }
    }
}
