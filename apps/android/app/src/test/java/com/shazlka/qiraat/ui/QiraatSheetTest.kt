package com.shazlka.qiraat.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QiraatSheetTest {
    @Test
    fun sheetSpecMatchesIosCornerHandleAndMotion() {
        assertEquals(12, SheetSpec.CORNER_DP)
        assertEquals(36, SheetSpec.HANDLE_WIDTH_DP)
        assertEquals(5, SheetSpec.HANDLE_HEIGHT_DP)
        assertEquals(Tokens.STATE_CHANGE_MS, SheetSpec.DURATION_MS)
        assertTrue(SheetSpec.dimAlpha(dark = true) > SheetSpec.dimAlpha(dark = false))
    }

    @Test
    fun detentsControlMediumRestAndFullHeight() {
        val largeOnly = setOf(SheetDetent.LARGE)
        val mediumAndLarge = setOf(SheetDetent.MEDIUM, SheetDetent.LARGE)

        assertTrue(SheetSpec.skipsMedium(largeOnly))
        assertTrue(SheetSpec.fillsHeight(largeOnly))

        assertFalse(SheetSpec.skipsMedium(mediumAndLarge))
        assertFalse(SheetSpec.fillsHeight(mediumAndLarge))
    }

    @Test
    fun popoverSpecMatchesIosShapeAndMotion() {
        assertEquals(26, PopoverSpec.CORNER_DP)
        assertEquals(16, PopoverSpec.ELEVATION_DP)
        assertEquals(Tokens.STATE_CHANGE_MS, PopoverSpec.DURATION_MS)
    }
}
