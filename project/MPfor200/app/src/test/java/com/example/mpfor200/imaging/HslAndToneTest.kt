package com.example.mpfor200.imaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * HSL 八通道 + 高光/阴影影调恢复（P0-1）的数值验证。
 *
 * 这两块是任务书②点名的"专业参数"，光有 UI 不算数：
 *  · 高光/阴影必须是**影调映射**（只动亮度、保住色相），
 *    而不是把整幅往灰里拉；
 *  · HSL 必须**按色相分区**：调蓝只动蓝，红绿黄两根毛都不该动。
 * 这两条断言如果不能成立，面板就是摆设。
 */
class HslAndToneTest {

    private fun solid(argb: Int, n: Int = 64): IntArray = IntArray(n) { argb }
    private fun r(p: Int) = (p shr 16) and 0xFF
    private fun g(p: Int) = (p shr 8) and 0xFF
    private fun b(p: Int) = p and 0xFF
    private fun luma(p: Int) = 0.299 * r(p) + 0.587 * g(p) + 0.114 * b(p)

    // ==================== HSL 往返 ====================

    @Test
    fun rgbHslRoundTripIsStable() {
        val samples = listOf(
            0xFF1E88E5.toInt(), // 蓝
            0xFFE53935.toInt(), // 红
            0xFF43A047.toInt(), // 绿
            0xFFFDD835.toInt(), // 黄
            0xFF808080.toInt()  // 灰
        )
        samples.forEach { argb ->
            val rr = r(argb) / 255f
            val gg = g(argb) / 255f
            val bb = b(argb) / 255f
            val hsl = ColorGrader.rgbToHsl(rr, gg, bb)
            val back = ColorGrader.hslToRgb(hsl[0], hsl[1], hsl[2])
            assertEquals("R 往返 $argb", rr, back[0], 0.01f)
            assertEquals("G 往返 $argb", gg, back[1], 0.01f)
            assertEquals("B 往返 $argb", bb, back[2], 0.01f)
        }
    }

    @Test
    fun hueOfPrimariesIsCorrect() {
        // 纯红 = 0°、纯绿 = 120°、纯蓝 = 240°
        assertEquals(0f, ColorGrader.rgbToHsl(1f, 0f, 0f)[0], 0.5f)
        assertEquals(120f, ColorGrader.rgbToHsl(0f, 1f, 0f)[0], 0.5f)
        assertEquals(240f, ColorGrader.rgbToHsl(0f, 0f, 1f)[0], 0.5f)
    }

    @Test
    fun grayHasZeroSaturation() {
        val hsl = ColorGrader.rgbToHsl(0.5f, 0.5f, 0.5f)
        assertEquals(0f, hsl[1], 1e-5f)
    }

    // ==================== 通道权重 ====================

    @Test
    fun weightsSumToOne() {
        listOf(0f, 30f, 60f, 120f, 180f, 220f, 275f, 315f, 355f, 7f).forEach { hue ->
            val w = HslChannels.weightsFor(hue)
            assertEquals("hue=$hue 权重和", 1f, w.sum(), 1e-4f)
        }
    }

    @Test
    fun blueHueLandsInBlueBand() {
        val w = HslChannels.weightsFor(220f)
        val maxIndex = w.indices.maxByOrNull { w[it] } ?: -1
        assertEquals("220° 应以蓝通道为主", 5, maxIndex)
    }

    @Test
    fun redHueWrapsAroundZero() {
        // 350° 属于红，不能因为超出 [0,360) 就被判成没人管
        val w = HslChannels.weightsFor(352f)
        val maxIndex = w.indices.maxByOrNull { w[it] } ?: -1
        assertEquals("352° 应以红通道为主", 0, maxIndex)
        assertTrue("红通道权重要够大：${w[0]}", w[0] > 0.5f)
    }

    // ==================== HSL 按分区生效 ====================

    @Test
    fun blueHueShiftLeavesGreenUntouched() {
        val blue = solid(0xFF1E88E5.toInt())
        val green = solid(0xFF43A047.toInt())
        val originalGreen = green[0]

        val params = GradeParams(
            hsl = HslChannels(blue = HslBand(hue = 0.5f))
        )
        ColorGrader.apply(blue, params)
        ColorGrader.apply(green, params)

        assertTrue("蓝色被推走了", blue[0] != 0xFF1E88E5.toInt())
        assertEquals("绿色不该被动到", originalGreen, green[0])
    }

    @Test
    fun desaturatingSingleBandOnlyDrainsThatColor() {
        val red = solid(0xFFE53935.toInt())
        val blue = solid(0xFF1E88E5.toInt())
        val blueBefore = blue[0]

        val params = GradeParams(
            hsl = HslChannels(red = HslBand(saturation = -1f))
        )
        ColorGrader.apply(red, params)
        ColorGrader.apply(blue, params)

        val redSpread = maxOf(r(red[0]), g(red[0]), b(red[0])) - minOf(r(red[0]), g(red[0]), b(red[0]))
        assertTrue("红色应被抽干：spread=$redSpread", redSpread < 40)
        assertEquals("蓝色不该被动到", blueBefore, blue[0])
    }

    @Test
    fun grayIsImmuneToHsl() {
        val gray = solid(0xFF808080.toInt())
        val before = gray[0]
        ColorGrader.apply(
            gray,
            GradeParams(hsl = HslChannels(red = HslBand(hue = 1f, saturation = 1f, luminance = 1f)))
        )
        assertEquals("无彩像素不该被 HSL 改动", before, gray[0])
    }

    @Test
    fun identityHslKeepsPixelsUntouched() {
        val px = solid(0xFF3366AA.toInt())
        ColorGrader.apply(px, GradeParams(hsl = HslChannels()))
        assertEquals(0xFF3366AA.toInt(), px[0])
    }

    // ==================== 高光 / 阴影 ====================

    @Test
    fun highlightsNegativeLiftsBrightAreas() {
        val bright = solid(0xFFB0B0B0.toInt())
        val before = luma(bright[0])
        ColorGrader.apply(bright, GradeParams(highlights = -0.6f))
        assertTrue("负值应提亮高光：$before → ${luma(bright[0])}", luma(bright[0]) > before + 2)
    }

    @Test
    fun highlightsPositiveRecoversClippedHighlights() {
        val bright = solid(0xFFE0E0E0.toInt())
        val before = luma(bright[0])
        ColorGrader.apply(bright, GradeParams(highlights = 0.8f))
        assertTrue("正值应压高光：$before → ${luma(bright[0])}", luma(bright[0]) < before - 3)
    }

    @Test
    fun shadowsPositiveBrightensDarks() {
        val dark = solid(0xFF202020.toInt())
        val before = luma(dark[0])
        ColorGrader.apply(dark, GradeParams(shadows = 0.7f))
        assertTrue("提阴影应让暗部变亮：$before → ${luma(dark[0])}", luma(dark[0]) > before + 3)
    }

    @Test
    fun shadowsDoNotTouchHighlights() {
        val bright = solid(0xFFE0E0E0.toInt())
        val before = bright[0]
        ColorGrader.apply(bright, GradeParams(shadows = 1f))
        val delta = kotlin.math.abs(luma(bright[0]) - luma(before))
        assertTrue("提阴影不该把高光也拉亮：Δ=$delta", delta < 4.0)
    }

    @Test
    fun toneRecoveryKeepsHueOrder() {
        // 影调是加法偏移：橙色提亮后，R 仍然 > G > B（色相没被反转）
        val orange = solid(0xFFC05A20.toInt())
        ColorGrader.apply(orange, GradeParams(shadows = 0.6f))
        assertTrue("提亮后仍应是暖色：R>G", r(orange[0]) > g(orange[0]))
        assertTrue("提亮后仍应是暖色：G>B", g(orange[0]) > b(orange[0]))
    }

    @Test
    fun tonePresetSummaryMentionsBands() {
        val params = GradeParams(
            highlights = 0.3f,
            shadows = 0.4f,
            hsl = HslChannels(blue = HslBand(hue = 0.2f))
        )
        val summary = params.summary()
        assertTrue("摘要应含高光：$summary", summary.contains("高光"))
        assertTrue("摘要应含阴影：$summary", summary.contains("阴影"))
        assertTrue("摘要应含 HSL：$summary", summary.contains("HSL"))
    }

    @Test
    fun combinedPathIsNotIdentity() {
        // 两个新参数都必须影响 isIdentity，否则预设会把它当"原片"跳过
        assertTrue(!GradeParams(highlights = 0.1f).isIdentity())
        assertTrue(!GradeParams(shadows = 0.1f).isIdentity())
        assertTrue(!GradeParams(hsl = HslChannels(green = HslBand(luminance = 0.1f))).isIdentity())
    }
}