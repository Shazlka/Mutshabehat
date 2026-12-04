package com.shazlka.qiraat.ui

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Test

class TokensTest {
    @Test
    fun chromePaletteMatchesIos() {
        assertEquals(Color(0xFF1A7340), Tokens.progress.light)
        assertEquals(Color(0xFF5FD38D), Tokens.progress.dark)
        assertEquals(Color(0xFFB4232A), Tokens.danger.light)
        assertEquals(Color(0xFFFF8A8A), Tokens.danger.dark)
        assertEquals(Color(0xFFD9C99B), Tokens.qiraatCardStroke.light)
        assertEquals(Color(0xFF16110A), Tokens.onFillDark)
    }

    @Test
    fun motionAndHitTargetMatchIos() {
        assertEquals(220, Tokens.STATE_CHANGE_MS)
        assertEquals(44, Tokens.MIN_HIT_TARGET_DP)
    }
}
