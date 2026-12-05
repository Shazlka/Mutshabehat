package com.shazlka.qiraat.ui

import androidx.compose.ui.graphics.Color
import com.shazlka.qiraat.settings.MushafAppearance
import org.junit.Assert.assertTrue
import org.junit.Test

/** WCAG 2.1 AA (4.5:1) verification for the shared design tokens and Mushaf appearances. */
class ContrastTest {
    private val lightSurface = Color(0xFFFFFFFF)
    private val lightThemeSurface = Color(0xFFFFFCF5)
    private val darkSurface = Color(0xFF1C1C1E)
    private val darkThemeSurface = Color(0xFF24231E)

    private fun assertAA(name: String, foreground: Color, background: Color, minimum: Double = Contrast.AA_NORMAL) {
        val ratio = Contrast.ratio(foreground, background)
        assertTrue("$name contrast was %.2f, expected >= %.1f".format(ratio, minimum), ratio >= minimum)
    }

    @Test
    fun chromeTokensMeetWcagAAInLightAndDark() {
        val textTokens = listOf(
            "progress" to Tokens.progress,
            "caution" to Tokens.caution,
            "info" to Tokens.info,
            "insight" to Tokens.insight,
            "favorite" to Tokens.favorite,
            "danger" to Tokens.danger,
        )
        for ((name, token) in textTokens) {
            assertAA("$name (light on white)", token.light, lightSurface)
            assertAA("$name (light on theme surface)", token.light, lightThemeSurface)
            assertAA("$name (dark on card)", token.dark, darkSurface)
            assertAA("$name (dark on theme surface)", token.dark, darkThemeSurface)
        }
    }

    @Test
    fun filledTokensWithOnFillLightMeetWcagAA() {
        val fills = listOf(
            "progressFill" to Tokens.progressFill,
            "cautionFill" to Tokens.cautionFill,
        )
        for ((name, token) in fills) {
            assertAA("onFillLight on $name (light)", Tokens.onFillLight, token.light)
            assertAA("onFillLight on $name (dark)", Tokens.onFillLight, token.dark)
        }
        assertAA("onFillLight vs onFillDark", Tokens.onFillLight, Tokens.onFillDark)
    }

    @Test
    fun qiraatSheetTokenPairsMeetWcagAAInBothModes() {
        assertAA("qiraatVariantInk on cardFill (light)", Tokens.qiraatVariantInk.light, Tokens.qiraatCardFill.light)
        assertAA("qiraatVariantInk on cardFill (dark)", Tokens.qiraatVariantInk.dark, Tokens.qiraatCardFill.dark)

        assertAA("qiraatBadgeInk on badgeFill (light)", Tokens.qiraatBadgeInk.light, Tokens.qiraatBadgeFill.light)
        assertAA("qiraatBadgeInk on badgeFill (dark)", Tokens.qiraatBadgeInk.dark, Tokens.qiraatBadgeFill.dark)

        assertAA("qiraatBadgeInk on cardFill (light)", Tokens.qiraatBadgeInk.light, Tokens.qiraatCardFill.light)
        assertAA("qiraatBadgeInk on cardFill (dark)", Tokens.qiraatBadgeInk.dark, Tokens.qiraatCardFill.dark)

        assertAA("qiraatReviewInk on reviewFill (light)", Tokens.qiraatReviewInk.light, Tokens.qiraatReviewFill.light)
        assertAA("qiraatReviewInk on reviewFill (dark)", Tokens.qiraatReviewInk.dark, Tokens.qiraatReviewFill.dark)

        assertAA("qiraatCardStroke distinct (light)", Tokens.qiraatCardStroke.light, Tokens.qiraatCardFill.light, minimum = 1.5)
        assertAA("qiraatCardStroke distinct (dark)", Tokens.qiraatCardStroke.dark, Tokens.qiraatCardFill.dark, minimum = 1.5)
    }

    @Test
    fun mushafAppearancesMeetWcagAAForInkAndBrownOnPaper() {
        for (appearance in MushafAppearance.entries) {
            assertAA("${appearance.code} ink on paper", appearance.inkColor, appearance.paperColor)
            assertAA("${appearance.code} brown on paper", appearance.brownColor, appearance.paperColor)
        }
    }
}
