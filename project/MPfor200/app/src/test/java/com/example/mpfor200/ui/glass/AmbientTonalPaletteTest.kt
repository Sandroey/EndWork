package com.example.mpfor200.ui.glass

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.example.mpfor200.ui.theme.AiPalettes
import com.example.mpfor200.ui.theme.PostTone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class AmbientTonalPaletteTest {
    private fun colors(p: TonalAmbientPalette) = listOf(p.c1, p.c2, p.c3, p.c4, p.halo)

    @Test
    fun defaultAndAllDynamicHuesUseNearWhiteOrNearBlackBoundedEndpoints() {
        for (dark in listOf(false, true)) {
            for (hue in listOf(null) + (0..359)) {
                val app = AiPalettes.palette(hue, dark)
                val p = buildSilkPalette(app.accent, app.background, dark, hue)
                val case = "hue=$hue dark=$dark"
                assertEquals(case, app.background, p.c1)
                for (c in colors(p)) {
                    val hi = maxOf(c.red, c.green, c.blue)
                    val lo = minOf(c.red, c.green, c.blue)
                    assertEquals(case, 1f, c.alpha, 0.001f)
                    assertTrue("$case out-of-tone endpoint $c", if (dark) hi <= 0.20f else lo >= 0.885f)
                    assertTrue("$case chroma too strong $c", hi - lo <= 0.09f)
                    assertTrue("$case readable text lost", PostTone.isReadableOn(app.textPrimary, c))
                    assertTrue("$case readable active hint lost", PostTone.isReadableOn(app.activeHintText, c))
                }
                // Distinct endpoints keep actual motion visible without full-screen blue/orange.
                assertTrue(case, p.c1 != p.c2 && p.c2 != p.c3 && p.c3 != p.c4 && p.c4 != p.halo)
            }
        }
    }

    @Test
    fun everyTintedStopBelongsToTheSelectedHueInBothThemes() {
        for (dark in listOf(false, true)) {
            for (hue in listOf(null) + (0..359)) {
                val app = AiPalettes.palette(hue, dark)
                val palette = buildSilkPalette(app.accent, app.background, dark, hue)
                val expected = hue ?: AiPalettes.BrandHue
                // c2 has very small chroma and can quantize toward the base, so test
                // all actually colored stops with a small allowance for 8-bit rounding.
                for (c in colors(palette).drop(1)) {
                    val actual = hueOf(c)
                    val distance = abs(expected - actual)
                    assertTrue("hue=$expected actual=$actual dark=$dark color=$c", minOf(distance, 360f - distance) <= 28f)
                }
            }
        }
    }

    @Test
    fun fallbackRetainsSameEndpointsAndElevatedCanvas() {
        for (dark in listOf(false, true)) {
            for (hue in listOf(null) + (0..359)) {
                val app = AiPalettes.palette(hue, dark)
                val p = buildSilkPalette(app.accent, app.backgroundElevated, dark, hue)
                assertEquals(app.backgroundElevated, p.c1)
                // The existing second radial field blends c3 and c4 gently.
                val fallbackSecondary = lerp(p.c3, p.c4, 0.16f)
                for (v in listOf(fallbackSecondary.red, fallbackSecondary.green, fallbackSecondary.blue)) {
                    assertTrue(if (dark) v in 0f..0.20f else v in 0.885f..1f)
                }
                assertTrue(PostTone.isReadableOn(app.textPrimary, fallbackSecondary))
            }
        }
    }

    @Test
    fun pageAndAiKeepTheirExistingSlowRatesAndRelativeSilkStrength() {
        assertEquals(0.52f, AmbientStyle.Page.speed, 0.001f)
        assertEquals(0.72f, AmbientStyle.AiHero.speed, 0.001f)
        assertEquals(0.72f, AmbientStyle.Page.silkStrength, 0.001f)
        assertEquals(1f, AmbientStyle.AiHero.silkStrength, 0.001f)
        assertEquals(0.78f, AmbientStyle.Page.haloStrength, 0.001f)
        assertEquals(1f, AmbientStyle.AiHero.haloStrength, 0.001f)
    }

    private fun hueOf(color: Color): Float {
        val r = color.red
        val g = color.green
        val b = color.blue
        val high = maxOf(r, g, b)
        val delta = high - minOf(r, g, b)
        assertTrue("tonal stop lost its color identity", delta > 0f)
        val sector = when (high) {
            r -> (g - b) / delta
            g -> (b - r) / delta + 2f
            else -> (r - g) / delta + 4f
        }
        return ((sector * 60f % 360f) + 360f) % 360f
    }
}
