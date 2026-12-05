package com.shazlka.qiraat.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SurahBannerTest {
    @Test
    fun `raw values and order match iOS`() {
        assertEquals(
            listOf("royal", "emerald", "minimal", "night", "marble", "classic"),
            SurahBannerStyle.entries.map { it.rawValue },
        )
    }

    @Test
    fun `unknown and missing preferences use iOS royal default`() {
        assertSame(SurahBannerStyle.ROYAL, SurahBannerStyle.DEFAULT)
        assertSame(SurahBannerStyle.ROYAL, SurahBannerStyle.from(null))
        assertSame(SurahBannerStyle.ROYAL, SurahBannerStyle.from("unknown"))
        assertSame(SurahBannerStyle.NIGHT, SurahBannerStyle.from("night"))
        assertEquals("mushaf:surahBanner:v1", SurahBannerStyle.STORAGE_KEY)
    }

    @Test
    fun `illuminated styles map to the five iOS asset sets`() {
        assertEquals(5, SurahBannerStyle.ROYAL.art?.asset)
        assertEquals(1, SurahBannerStyle.EMERALD.art?.asset)
        assertEquals(2, SurahBannerStyle.MINIMAL.art?.asset)
        assertEquals(3, SurahBannerStyle.NIGHT.art?.asset)
        assertEquals(4, SurahBannerStyle.MARBLE.art?.asset)
        assertNull(SurahBannerStyle.CLASSIC.art)
    }

    @Test
    fun `wide banners use source height while narrow banners cap each wing at 42 percent`() {
        val wide = BannerGeometry.calculate(
            frameWidth = 2_000f,
            frameHeight = 255f,
            sourceHeight = 255f,
            leftBitmapWidth = 606,
            rightBitmapWidth = 606,
        )!!
        assertEquals(1f, wide.wingScale, 0.0001f)
        assertEquals(606f, wide.leftWidth, 0.0001f)

        val narrow = BannerGeometry.calculate(
            frameWidth = 1_000f,
            frameHeight = 255f,
            sourceHeight = 255f,
            leftBitmapWidth = 606,
            rightBitmapWidth = 606,
        )!!
        assertEquals(420f, narrow.leftWidth, 0.01f)
        assertEquals(420f, narrow.rightWidth, 0.01f)
        assertTrue(narrow.wingHeight < 255f)
    }

    @Test
    fun `art measures match iOS`() {
        fun measures(style: SurahBannerStyle) = style.art!!.run {
            listOf(sourceHeight, medallionX, medallionRadius, titleInset)
        }
        assertEquals(listOf(255f, 260f, 60f, 600f), measures(SurahBannerStyle.EMERALD))
        assertEquals(listOf(256f, 258f, 60f, 400f), measures(SurahBannerStyle.MINIMAL))
        assertEquals(listOf(255f, 316f, 58f, 510f), measures(SurahBannerStyle.NIGHT))
        assertEquals(listOf(256f, 320f, 62f, 436f), measures(SurahBannerStyle.MARBLE))
        assertEquals(listOf(257f, 318f, 57f, 531f), measures(SurahBannerStyle.ROYAL))
        assertEquals(
            listOf(SurahBannerStyle.MARBLE),
            SurahBannerStyle.entries.filter { it.art?.titlePrefix != null },
        )
    }

    @Test
    fun `every banner asset is bundled`() {
        val assets = File("src/main/assets")
        SurahBannerStyle.entries.mapNotNull { it.art }.forEach { art ->
            listOf("Left", "Middle", "Right").forEach { piece ->
                val name = "SurahBanner${art.asset}$piece.jpg"
                assertTrue(name, File(assets, name).length() > 0L)
            }
        }
        assertTrue(File(assets, "SurahBannerTemplate.png").length() > 0L)
    }

    @Test
    fun `classic template keeps its slices`() {
        assertEquals(
            MushafPageCanvas.BannerSliceBounds(wingWidth = 180, rightWingStart = 386, midX = 220, midWidth = 20),
            MushafPageCanvas.computeBannerSliceBounds(566, 60),
        )
        assertNull(MushafPageCanvas.computeBannerSliceBounds(3, 60))
    }

    @Test
    fun `title shrinks to its room but never grows or passes the floor`() {
        assertEquals(40f, fittedBannerTextSize(40f, width = 100f, maxWidth = 200f, minSize = 20f), 0.001f)
        assertEquals(30f, fittedBannerTextSize(40f, width = 200f, maxWidth = 150f, minSize = 20f), 0.001f)
        assertEquals(20f, fittedBannerTextSize(40f, width = 1_000f, maxWidth = 150f, minSize = 20f), 0.001f)
        assertEquals(500f, bannerTitleMaxWidth(1_000f, titleInset = 500f, wingScale = 0.5f), 0.001f)
        assertEquals(300f, bannerTitleMaxWidth(1_000f, titleInset = 600f, wingScale = 1f), 0.001f)
    }

    @Test
    fun `shadow unit has the half point floor and digits are Arabic-Indic`() {
        assertEquals(1.5f, bannerShadowUnit(scale = 0.4f, density = 3f), 0.001f)
        assertEquals(4f, bannerShadowUnit(scale = 2f, density = 3f), 0.001f)
        assertEquals("١١٤", bannerDigits(114))
    }

    @Test
    fun `a banner loads one at a time and is tried twice at most`() {
        val ledger = BannerLoadLedger()
        assertTrue(ledger.start(5))
        assertFalse(ledger.start(5))
        assertTrue(ledger.start(1))
        ledger.finish(5)
        assertFalse(ledger.gaveUp(5))
        assertTrue(ledger.start(5))
        assertFalse(ledger.gaveUp(5))
        ledger.finish(5)
        assertFalse(ledger.start(5))
        assertTrue(ledger.gaveUp(5))
    }
}
