package com.example.mpfor200.imaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 调色盘的数学标定（纯函数层）。
 *
 * 验证"参数 → 像素"的方向是对的：暖色温要真的变暖、阴影染色要真的只影响暗部、
 * 黑白预设要把三通道拉平。这些是调色面板能不能用的底线。
 */
class ColorGraderTest {

    private fun solid(argb: Int, n: Int = 64): IntArray = IntArray(n) { argb }

    private fun r(p: Int) = (p shr 16) and 0xFF
    private fun g(p: Int) = (p shr 8) and 0xFF
    private fun b(p: Int) = p and 0xFF

    @Test
    fun identityKeepsPixelsUntouched() {
        val px = solid(0xFF3366AA.toInt())
        ColorGrader.apply(px, GradeParams())
        assertEquals(0xFF3366AA.toInt(), px[0])
    }

    @Test
    fun warmTemperatureRaisesRedLowersBlue() {
        val px = solid(0xFF808080.toInt())
        ColorGrader.apply(px, GradeParams(temperature = 0.6f))
        assertTrue("暖色应加红：${r(px[0])}", r(px[0]) > 0x80)
        assertTrue("暖色应减蓝：${b(px[0])}", b(px[0]) < 0x80)
    }

    @Test
    fun exposureBrightens() {
        val px = solid(0xFF404040.toInt())
        ColorGrader.apply(px, GradeParams(exposure = 0.5f))
        assertTrue("提曝光应更亮", r(px[0]) > 0x40)
    }

    @Test
    fun shadowTintAffectsDarkAreasMoreThanHighlights() {
        val dark = solid(0xFF101010.toInt())
        val light = solid(0xFFF0F0F0.toInt())
        val params = GradeParams(shadowTint = 0xFF1E90FF.toInt(), shadowStrength = 0.6f)
        ColorGrader.apply(dark, params)
        ColorGrader.apply(light, params)
        val darkShift = b(dark[0]) - 0x10
        val lightShift = b(light[0]) - 0xF0
        assertTrue("暗部应被明显染色：$darkShift", darkShift > 10)
        assertTrue("亮部染色应远小于暗部：$lightShift vs $darkShift", lightShift < darkShift)
    }

    @Test
    fun saturationMinusOneFlattensChannels() {
        val px = solid(0xFFCC3311.toInt())
        ColorGrader.apply(px, GradeParams(saturation = -1f))
        val spread = maxOf(r(px[0]), g(px[0]), b(px[0])) - minOf(r(px[0]), g(px[0]), b(px[0]))
        assertTrue("去色后通道差应很小：$spread", spread <= 4)
    }

    @Test
    fun fadeLiftsBlacks() {
        val px = solid(0xFF000000.toInt())
        ColorGrader.apply(px, GradeParams(fade = 0.5f))
        assertTrue("褪色应抬黑位：${r(px[0])}", r(px[0]) > 10)
    }

    @Test
    fun paletteExtractionFindsDominantColors() {
        // 60% 深蓝 + 40% 暖橙
        val px = IntArray(100) { if (it < 60) 0xFF1B3B6F.toInt() else 0xFFE07A2F.toInt() }
        val palette = ColorGrader.extractPalette(px, 4)
        assertTrue(palette.size >= 2)
        assertTrue("最大色块占比应接近 0.6，实际 ${palette[0].ratio}", palette[0].ratio in 0.5f..0.7f)
        assertTrue("应包含蓝色调", palette.any { b(it.argb) > r(it.argb) })
    }

    @Test
    fun toneableAvoidsNearlyBlackAndWhite() {
        val blackToned = ColorGrader.toneable(0xFF050505.toInt())
        val luma = 0.299 * r(blackToned) + 0.587 * g(blackToned) + 0.114 * b(blackToned)
        assertTrue("近黑色染色后应被抬到可用区间：$luma", luma > 40)
    }

    @Test
    fun presetsAreNotIdentity() {
        ColorGrader.PRESETS.forEach { preset ->
            assertNotEquals(preset.name, true, preset.params.isIdentity())
            assertTrue(preset.params.summary().isNotBlank())
        }
    }

    @Test
    fun recommendSchemesReturnsThreeDeterministicSchemes() {
        val warmPalette = listOf(
            PaletteSwatch(0xFFE07A2F.toInt(), 0.55f),
            PaletteSwatch(0xFF2C4257.toInt(), 0.25f)
        )
        val first = ColorGrader.recommendSchemes(warmPalette)
        val second = ColorGrader.recommendSchemes(warmPalette)
        assertEquals(3, first.size)
        assertEquals(first, second)
        first.forEach { scheme ->
            assertTrue("方案名称不能为空", scheme.name.isNotBlank())
            assertTrue("推荐理由不能为空", scheme.reason.isNotBlank())
            assertNotEquals("推荐方案不应为原片无操作", true, scheme.params.isIdentity())
        }
        // 暖主色互补方案：高光偏暖(R>B)、阴影偏冷(B>R)
        val cinema = first.first()
        assertTrue(r(cinema.params.highlightTint) > b(cinema.params.highlightTint))
        assertTrue(b(cinema.params.shadowTint) > r(cinema.params.shadowTint))
    }

    @Test
    fun recommendSchemesHandlesEmptyAndAchromaticPalettes() {
        val empty = ColorGrader.recommendSchemes(emptyList())
        assertEquals(3, empty.size)
        val gray = ColorGrader.recommendSchemes(listOf(PaletteSwatch(0xFF888888.toInt(), 1.0f)))
        assertEquals(3, gray.size)
        assertTrue(gray.all { it.reason.isNotBlank() && !it.params.isIdentity() })
    }

    @Test
    fun hsvRoundtripPreservesPrimaryColors() {
        val sample = 0xFF2B8AD6.toInt()
        val (h, s, v) = ColorGrader.rgbToHsv(sample)
        val back = ColorGrader.hsvToArgb(h, s, v)
        assertTrue(ColorGrader.near(sample, back, 2))
    }
}