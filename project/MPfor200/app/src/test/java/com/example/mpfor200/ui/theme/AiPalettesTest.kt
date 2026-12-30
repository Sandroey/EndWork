package com.example.mpfor200.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AiPalettesTest {
    @Test
    fun existingInstallUsesBrandColorsUntilFirstAiVisit() {
        assertEquals(LightPalette, AiPalettes.palette(null, isDark = false))
        assertEquals(DarkPalette, AiPalettes.palette(null, isDark = true))
    }

    @Test
    fun materialAndCustomControlsUseTheSameReadableColors() {
        for (dark in listOf(false, true)) {
            for (hue in listOf(null) + (0..359)) {
                val palette = AiPalettes.palette(hue, dark)
                val light = AiPalettes.palette(hue, isDark = false)
                val scheme = palette.toColorScheme(light)
                val chip = palette.accentSoft.compositeOver(palette.background)
                val case = "hue=$hue dark=$dark"
                assertEquals(case, palette.accent, scheme.primary)
                assertEquals(case, palette.accentOn, scheme.onPrimary)
                assertEquals(case, palette.background, scheme.background)
                assertEquals(case, chip, scheme.primaryContainer)
                assertEquals(case, light.accentSoft.compositeOver(light.background), scheme.primaryFixed)
                assertTrue(case, PostTone.isReadableOn(scheme.onPrimary, scheme.primary))
                assertTrue(case, PostTone.isReadableOn(scheme.primary, chip))
            }
        }
    }

    @Test
    fun allHuesKeepNeutralCanvasAndSubtleMaterialInsteadOfColoredCanvas() {
        // Actual selected hues plus every representable hue, both system color modes.
        for (dark in listOf(false, true)) {
            for (hue in listOf(null) + (0..359)) {
                val p = AiPalettes.palette(hue, dark)
                val case = "hue=$hue dark=$dark"
                assertEquals(case, if (dark) Color(0xFF090909) else Color.White, p.background)
                val surfaces = listOf(
                    p.backgroundElevated,
                    p.surface.compositeOver(p.background),
                    p.surfaceRaised.compositeOver(p.background),
                    p.surfaceSunken.compositeOver(p.background)
                )
                for (surface in surfaces) {
                    val hi = maxOf(surface.red, surface.green, surface.blue)
                    val lo = minOf(surface.red, surface.green, surface.blue)
                    assertEquals(case, 1f, surface.alpha, 0.001f)
                    assertTrue("$case material not muted: $surface", hi - lo <= 0.065f)
                    assertTrue("$case canvas-like material too bright/dark", if (dark) hi <= 0.18f else lo >= 0.89f)
                    assertTrue(case, PostTone.isReadableOn(p.textPrimary, surface))
                    assertTrue(case, PostTone.isReadableOn(p.activeHintText, surface))
                    assertTrue(case, PostTone.isReadableOn(p.accent, surface))
                }
            }
        }
    }

    @Test
    fun operationToneKeepsEverySelectedHueAndReadableContrast() {
        for (dark in listOf(false, true)) {
            for (hue in listOf(null) + (0..359)) {
                val p = AiPalettes.palette(hue, dark)
                val requested = hue ?: AiPalettes.BrandHue
                val actual = AiPalettes.tonalHue(p.accent, null)
                val distance = kotlin.math.abs(requested - actual)
                val case = "hue=$hue dark=$dark actual=$actual"
                assertTrue("$case hue lost", minOf(distance, 360 - distance) <= 4)
                val spread = maxOf(p.accent.red, p.accent.green, p.accent.blue) -
                    minOf(p.accent.red, p.accent.green, p.accent.blue)
                assertTrue("$case accent either gray or sharp", spread in 0.055f..0.32f)
                assertTrue(case, PostTone.isReadableOn(p.accentOn, p.accent))
                assertTrue(case, PostTone.isReadableOn(p.accent, p.accentSoft.compositeOver(p.background)))
                assertEquals(case, p.accent, p.toColorScheme(AiPalettes.palette(hue, false)).primary)
            }
        }
    }

    @Test
    fun semanticStatusRolesAndPhotoScrimAreNotRecoloredByGlobalHue() {
        val defaultLight = AiPalettes.palette(null, false)
        val defaultDark = AiPalettes.palette(null, true)
        assertEquals(Color(0xFF16A34A), defaultLight.success)
        assertEquals(Color(0xFFDC2626), defaultLight.danger)
        assertEquals(Color(0xFFD97706), defaultLight.warning)
        assertEquals(Color(0xFF4ADE80), defaultDark.success)
        assertEquals(Color(0xFFFF6B6B), defaultDark.danger)
        assertEquals(Color(0xFFFFC857), defaultDark.warning)
        for (hue in 0..359) {
            val light = AiPalettes.palette(hue, false)
            val dark = AiPalettes.palette(hue, true)
            assertEquals(Color(0xFF2E7D32), light.success)
            assertEquals(Color(0xFFBA1A1A), light.danger)
            assertEquals(Color(0xFFB26A00), light.warning)
            assertEquals(Color(0xFF7ADB8E), dark.success)
            assertEquals(Color(0xFFFF8A8A), dark.danger)
            assertEquals(Color(0xFFFFC46B), dark.warning)
        }
        assertEquals(Color(0xFF00D2FC), BrandCyan)
        assertEquals(Color.Black.copy(alpha = 0.78f), PhotoOverlayText.container)
        assertEquals(Color.White, PhotoOverlayText.content)
    }

    @Test
    fun tonalHueUsesActualSelectionAndDoesNotReplaceItWithAnUnrelatedAccent() {
        assertEquals(4, AiPalettes.tonalHue(Color.Blue, 364))
        assertEquals(330, AiPalettes.tonalHue(Color.Red, -30))
        assertEquals(120, AiPalettes.tonalHue(Color.Green, null))
        assertEquals(240, AiPalettes.tonalHue(Color.Blue, null))
        assertEquals(AiPalettes.BrandHue, AiPalettes.tonalHue(Color.Gray, null))
    }

}
