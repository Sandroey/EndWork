package com.example.mpfor200.imaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 滤镜管线的数值标定（纯像素，不依赖 Android）。
 *
 * 这里锁的是三件事：
 *   1. 「原图」必须是真正的恒等，强度 0 也必须是恒等；
 *   2. 8 个预设必须真的做出差异，且亮度曲线单调（不出现色带/反相）；
 *   3. 强度是线性混合，0.5 应该落在原图与全强度之间。
 */
class FilterProcessorTest {

    private fun argb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    private fun r(p: Int) = (p shr 16) and 0xFF
    private fun g(p: Int) = (p shr 8) and 0xFF
    private fun b(p: Int) = p and 0xFF
    private fun luma(p: Int) = 0.2126f * r(p) + 0.7152f * g(p) + 0.0722f * b(p)

    /** 一张有暗部、中间调、高光和彩色的测试图 */
    private fun testImage(): IntArray {
        val px = IntArray(64 * 4)
        for (i in 0 until 64) {
            px[i] = argb(i * 4, i * 4, i * 4)               // 灰阶 0..252
            px[64 + i] = argb(180, 60, 60)                   // 饱和红
            px[128 + i] = argb(60, 140, 90)                  // 中间绿
            px[192 + i] = argb(220, 230, 240)                // 冷白高光
        }
        return px
    }

    @Test
    fun originalIsTrueIdentity() {
        val px = testImage()
        val copy = px.copyOf()
        FilterProcessor.apply(px, PhotoStyle.ORIGINAL, 1f)
        assertTrue("原图不应改动任何像素", px.contentEquals(copy))
    }

    @Test
    fun zeroStrengthIsIdentityForEveryStyle() {
        PhotoStyle.ALL.forEach { style ->
            val px = testImage()
            val copy = px.copyOf()
            FilterProcessor.apply(px, style, 0f)
            assertTrue("${style.label} 在强度 0 时应为恒等", px.contentEquals(copy))
        }
    }

    @Test
    fun everyStyleActuallyChangesTheImage() {
        val base = testImage()
        PhotoStyle.ALL.forEach { style ->
            val px = base.copyOf()
            FilterProcessor.apply(px, style, 1f)
            val diff = px.indices.sumOf { i ->
                kotlin.math.abs(luma(px[i]) - luma(base[i])).toDouble()
            } / px.size
            assertTrue("${style.label} 几乎没有变化（平均 Δluma=${"%.2f".format(diff)}）", diff > 1.5)
        }
    }

    @Test
    fun stylesAreNotTheSameLook() {
        val base = testImage()
        val outputs = PhotoStyle.ALL.map { style ->
            val px = base.copyOf()
            FilterProcessor.apply(px, style, 1f)
            px
        }
        for (i in outputs.indices) {
            for (j in i + 1 until outputs.size) {
                val same = outputs[i].contentEquals(outputs[j])
                assertNotEquals(
                    "「${PhotoStyle.ALL[i].label}」和「${PhotoStyle.ALL[j].label}」输出完全相同",
                    true,
                    same
                )
            }
        }
    }

    @Test
    fun toneCurveIsMonotonic() {
        // 灰阶 0..255，套完滤镜后亮度不能回退（否则会出现色带/反相）。
        // 只校验 0..244：最亮的一小段会撞上通道裁切，允许 ±1 色阶的量化差。
        val ramp = IntArray(256) { argb(it, it, it) }
        PhotoStyle.ALL.forEach { style ->
            val px = ramp.copyOf()
            FilterProcessor.apply(px, style, 1f)
            for (i in 1 until 245) {
                assertTrue(
                    "${style.label} 的亮度曲线在 ${i - 1}→$i 处回退：" +
                        "${"%.2f".format(luma(px[i - 1]))} → ${"%.2f".format(luma(px[i]))}",
                    luma(px[i]) + 1.0f >= luma(px[i - 1])
                )
            }
            assertTrue(
                "${style.label} 的白场应显著亮于黑场（白=${"%.0f".format(luma(px[255]))}）",
                luma(px[255]) > luma(px[0]) + 150f
            )
        }
    }

    @Test
    fun halfStrengthBlendsLinearly() {
        val base = testImage()
        PhotoStyle.ALL.forEach { style ->
            val full = base.copyOf().also { FilterProcessor.apply(it, style, 1f) }
            val half = base.copyOf().also { FilterProcessor.apply(it, style, 0.5f) }
            for (i in base.indices) {
                val expected = (r(base[i]) + r(full[i])) / 2f
                assertTrue(
                    "${style.label} 半强度应接近线性混合（通道 $i：${r(half[i])} vs $expected）",
                    kotlin.math.abs(r(half[i]) - expected) <= 2.5f
                )
            }
        }
    }

    @Test
    fun cinemaSplitsShadowsAndHighlights() {
        val dark = intArrayOf(argb(38, 38, 38))
        val bright = intArrayOf(argb(205, 200, 195))
        FilterProcessor.apply(dark, PhotoStyle.CINEMA, 1f)
        FilterProcessor.apply(bright, PhotoStyle.CINEMA, 1f)

        // 阴影应该偏青（B 相对 R 提升），高光应该偏暖（R 相对 B 提升）
        assertTrue("电影风格的阴影应偏青：R=${r(dark[0])} B=${b(dark[0])}", b(dark[0]) > r(dark[0]))
        assertTrue("电影风格的高光应偏暖：R=${r(bright[0])} B=${b(bright[0])}", r(bright[0]) > b(bright[0]))
    }

    @Test
    fun filmStyleLiftsBlackPoint() {
        val black = intArrayOf(argb(0, 0, 0))
        FilterProcessor.apply(black, PhotoStyle.FILM, 1f)
        assertTrue("胶片风格应抬黑场（褪色），实际 ${r(black[0])}", r(black[0]) >= 8)
    }

    @Test
    fun darkStyleActuallyDarkens() {
        val mid = intArrayOf(argb(128, 128, 128))
        FilterProcessor.apply(mid, PhotoStyle.DARK, 1f)
        assertTrue("暗调应压暗中间调，实际 ${r(mid[0])}", r(mid[0]) < 120)
    }

    @Test
    fun clearStyleAddsContrastWithoutClipping() {
        val shadow = intArrayOf(argb(64, 64, 64))
        val light = intArrayOf(argb(190, 190, 190))
        FilterProcessor.apply(shadow, PhotoStyle.CLEAR, 1f)
        FilterProcessor.apply(light, PhotoStyle.CLEAR, 1f)
        assertTrue("通透应压暗暗部：${r(shadow[0])}", r(shadow[0]) <= 64)
        assertTrue("通透应提亮亮部：${r(light[0])}", r(light[0]) >= 190)
        assertTrue("亮部不应被硬裁成 255：${r(light[0])}", r(light[0]) < 255)
    }

    @Test
    fun alphaChannelIsPreserved() {
        val semi = intArrayOf((0x80 shl 24) or (120 shl 16) or (130 shl 8) or 140)
        FilterProcessor.apply(semi, PhotoStyle.JAPANESE, 1f)
        assertEquals("透明度必须保持不变", 0x80, semi[0] ushr 24)
    }

    @Test
    fun sameInputSameOutput() {
        val a = testImage()
        val b = testImage()
        FilterProcessor.apply(a, PhotoStyle.LEICA, 0.7f)
        FilterProcessor.apply(b, PhotoStyle.LEICA, 0.7f)
        assertTrue("同一输入必须得到同一输出（可复现）", a.contentEquals(b))
    }

    @Test
    fun choicesStartWithOriginalAndKeepLegacyIndices() {
        // UI 用 CHOICES（原图在前），持久化用 ordinal（0..7 不变）
        assertEquals(PhotoStyle.ORIGINAL, PhotoStyle.CHOICES.first())
        assertEquals(9, PhotoStyle.CHOICES.size)
        assertEquals(PhotoStyle.JAPANESE, PhotoStyle.fromIndex(0))
        assertEquals(PhotoStyle.HASSEL, PhotoStyle.fromIndex(7))
        assertEquals(PhotoStyle.ORIGINAL, PhotoStyle.fromIndex(-1))
        assertEquals(-1, PhotoStyle.indexOf(PhotoStyle.ORIGINAL))
        assertEquals(3, PhotoStyle.indexOf(PhotoStyle.CINEMA))
    }

    // ==================== 智能套用（分块权重） ====================

    /** 左半边暗、右半边亮的测试图 */
    private fun splitImage(w: Int, h: Int, dark: Int, bright: Int): IntArray {
        val px = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val v = if (x < w / 2) dark else bright
                px[y * w + x] = argb(v, v, v)
            }
        }
        return px
    }

    private fun meanLuma(px: IntArray, w: Int, h: Int, xFrom: Int, xTo: Int): Float {
        var sum = 0f
        var n = 0
        for (y in 0 until h) {
            for (x in xFrom until xTo) {
                sum += luma(px[y * w + x])
                n++
            }
        }
        return if (n == 0) 0f else sum / n
    }

    @Test
    fun adaptiveProtectsAlreadyBrightBlocks() {
        val w = 128
        val h = 64
        val base = splitImage(w, h, dark = 60, bright = 200)

        val adaptive = base.copyOf()
        FilterProcessor.apply(adaptive, w, h, PhotoStyle.JAPANESE, 1f, adaptive = true)
        val plain = base.copyOf()
        FilterProcessor.apply(plain, w, h, PhotoStyle.JAPANESE, 1f, adaptive = false)

        val brightAdaptive = meanLuma(adaptive, w, h, w / 2, w)
        val brightPlain = meanLuma(plain, w, h, w / 2, w)
        val darkAdaptive = meanLuma(adaptive, w, h, 0, w / 2)
        val darkPlain = meanLuma(plain, w, h, 0, w / 2)

        assertTrue(
            "亮块应被保护：adaptive=${"%.1f".format(brightAdaptive)} plain=${"%.1f".format(brightPlain)}",
            brightAdaptive < brightPlain - 3f
        )
        assertTrue(
            "暗块应正常套用：adaptive=${"%.1f".format(darkAdaptive)} plain=${"%.1f".format(darkPlain)}",
            kotlin.math.abs(darkAdaptive - darkPlain) < 3f
        )
        assertTrue("亮部不应被推爆：${"%.1f".format(brightAdaptive)}", brightAdaptive < 235f)
    }

    @Test
    fun adaptiveLeavesBlownHighlightsUntouched() {
        val w = 64
        val h = 64
        val base = IntArray(w * h) { i ->
            val v = if (i % w >= w / 2) 252 else 120
            argb(v, v, v)
        }
        val out = base.copyOf()
        FilterProcessor.apply(out, w, h, PhotoStyle.JAPANESE, 1f, adaptive = true)
        val right = meanLuma(out, w, h, w / 2, w)
        assertTrue("高光区块应基本不变：${"%.1f".format(right)}", right >= 250f)
    }

    @Test
    fun adaptiveKeepsMidtonesCloseToPlain() {
        val w = 96
        val h = 96
        val base = IntArray(w * h) { argb(128, 128, 128) }
        val adaptive = base.copyOf()
        FilterProcessor.apply(adaptive, w, h, PhotoStyle.CINEMA, 1f, adaptive = true)
        val plain = base.copyOf()
        FilterProcessor.apply(plain, w, h, PhotoStyle.CINEMA, 1f, adaptive = false)
        for (i in base.indices) {
            assertTrue(
                "中间调不应被分块逻辑扰动（像素 $i）",
                kotlin.math.abs(r(adaptive[i]) - r(plain[i])) <= 3
            )
        }
    }

    @Test
    fun adaptiveMatchesPlainForUniformDarkImage() {
        val w = 64
        val h = 64
        val base = IntArray(w * h) { argb(40, 40, 40) }
        val adaptive = base.copyOf()
        FilterProcessor.apply(adaptive, w, h, PhotoStyle.FILM, 1f, adaptive = true)
        val plain = base.copyOf()
        FilterProcessor.apply(plain, w, h, PhotoStyle.FILM, 1f, adaptive = false)
        assertTrue(
            "全暗图的分块权重应接近 1",
            kotlin.math.abs(luma(adaptive[0]) - luma(plain[0])) <= 3f
        )
    }

    @Test
    fun adaptiveHandlesTinyImages() {
        val w = 5
        val h = 4
        val px = IntArray(w * h) { argb(90 + it, 90 + it, 90 + it) }
        FilterProcessor.apply(px, w, h, PhotoStyle.FUJI, 1f, adaptive = true)
        assertTrue(px.all { (it ushr 24) == 0xFF })
    }

    @Test
    fun threeArgOverloadEqualsNonAdaptive() {
        val base = testImage()
        val legacy = base.copyOf().also { FilterProcessor.apply(it, PhotoStyle.LEICA, 0.8f) }
        val explicit = base.copyOf().also {
            FilterProcessor.apply(it, 64, 4, PhotoStyle.LEICA, 0.8f, adaptive = false)
        }
        assertTrue("三参数重载应等价于 adaptive=false", legacy.contentEquals(explicit))
    }
}