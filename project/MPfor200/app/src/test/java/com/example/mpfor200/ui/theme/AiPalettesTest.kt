package com.example.mpfor200.ui.theme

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
}
