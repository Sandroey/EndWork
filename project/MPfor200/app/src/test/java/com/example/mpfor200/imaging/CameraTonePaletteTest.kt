package com.example.mpfor200.imaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraTonePaletteTest {

    private fun argb(r: Int, g: Int, b: Int, a: Int = 255): Int =
        (a shl 24) or (r shl 16) or (g shl 8) or b

    private fun red(c: Int) = c ushr 16 and 255
    private fun green(c: Int) = c ushr 8 and 255
    private fun blue(c: Int) = c and 255
    private fun alpha(c: Int) = c ushr 24 and 255

    @Test
    fun neutralLeavesEveryPixelUnchanged() {
        val p = CameraTonePalette.Neutral
        assertTrue(p.isNeutral)
        val lut = p.buildGammaLut()
        val samples = listOf(argb(0, 0, 0), argb(128, 96, 40), argb(255, 255, 255), argb(20, 180, 230, 200))
        for (s in samples) {
            assertEquals(s, p.applyPixel(s, lut))
        }
    }

    @Test
    fun toneAxisBrightensAndDarkensMidtonesWhilePreservingEndpoints() {
        val bright = CameraTonePalette(tone = 80, color = 0)
        val dark = CameraTonePalette(tone = -80, color = 0)
        val mid = argb(128, 128, 128)
        val black = argb(0, 0, 0)
        val white = argb(255, 255, 255)

        val bLut = bright.buildGammaLut()
        val dLut = dark.buildGammaLut()

        assertTrue(red(bright.applyPixel(mid, bLut)) > 145)
        assertTrue(red(dark.applyPixel(mid, dLut)) < 110)
        assertEquals(black, bright.applyPixel(black, bLut))
        assertEquals(white, bright.applyPixel(white, bLut))
        assertEquals(black, dark.applyPixel(black, dLut))
        assertEquals(white, dark.applyPixel(white, dLut))
    }

    @Test
    fun colorAxisAdjustsChromaWithoutShiftingNeutralGray() {
        val muted = CameraTonePalette(tone = 0, color = -100)
        val deep = CameraTonePalette(tone = 0, color = 100)
        val gray = argb(128, 128, 128)
        val warm = argb(180, 120, 80, 210)

        val mLut = muted.buildGammaLut()
        val dLut = deep.buildGammaLut()

        assertEquals(gray, muted.applyPixel(gray, mLut))
        assertEquals(gray, deep.applyPixel(gray, dLut))

        val outMuted = muted.applyPixel(warm, mLut)
        val outDeep = deep.applyPixel(warm, dLut)

        assertEquals(210, alpha(outMuted))
        assertEquals(210, alpha(outDeep))

        val origSpread = red(warm) - blue(warm)
        val mutedSpread = red(outMuted) - blue(outMuted)
        val deepSpread = red(outDeep) - blue(outDeep)
        assertTrue("Expected muted spread < orig ($mutedSpread vs $origSpread)", mutedSpread < origSpread - 20)
        assertTrue("Expected deep spread > orig ($deepSpread vs $origSpread)", deepSpread > origSpread + 15)
    }

    @Test
    fun snapAxisAppliesCenterMagneticDeadzoneAndClampsRange() {
        assertEquals(0, CameraTonePalette.snapAxis(0))
        assertEquals(0, CameraTonePalette.snapAxis(4))
        assertEquals(0, CameraTonePalette.snapAxis(-4))
        assertEquals(5, CameraTonePalette.snapAxis(5))
        assertEquals(-5, CameraTonePalette.snapAxis(-5))
        assertEquals(100, CameraTonePalette.snapAxis(140))
        assertEquals(-100, CameraTonePalette.snapAxis(-140))
    }

    @Test
    fun summaryLabelAndLookAccentsCoverAllCatalogLooks() {
        assertEquals("默认", CameraTonePalette.Neutral.summaryLabel())
        assertEquals("明+24 · 淡-12", CameraTonePalette(24, -12).summaryLabel())
        assertEquals("暗-30 · 深+50", CameraTonePalette(-30, 50).summaryLabel())

        val allLooks = CameraLook.options(cloud = true)
        assertFalse(allLooks.isEmpty())
        for (look in allLooks) {
            val (top, bottom) = CameraTonePalette.barGradientArgb(look.id)
            assertTrue(top != 0L && bottom != 0L)
            assertTrue(CameraTonePalette.padAccentArgb(look.id) != 0L)
        }
        assertEquals(0xFFE6E6E6L, CameraTonePalette.padAccentArgb("S17"))
    }
}
