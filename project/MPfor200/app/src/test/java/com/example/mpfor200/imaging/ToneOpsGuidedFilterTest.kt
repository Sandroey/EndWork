package com.example.mpfor200.imaging

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 自导向滤波（Guided Image Filter）与三角抖动自动色阶的纯 JVM 单元测试。
 */
class ToneOpsGuidedFilterTest {

    @Test
    fun guidedFilterReducesFlatNoiseWhilePreservingStepEdge() {
        val w = 64
        val h = 64
        val src = FloatArray(w * h)
        // 左半场 0.25 + 交替小幅噪点(±0.03)，右半场 0.80 + 交替小幅噪点(±0.03)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val base = if (x < w / 2) 0.25f else 0.80f
                val noise = if ((x + y) % 2 == 0) 0.03f else -0.03f
                src[y * w + x] = base + noise
            }
        }

        val out = ToneOps.guidedFilter(src, w, h, radius = 3, eps = 0.008f)

        // 1. 平坦区（左半内部 x in 8..22）方差应大幅下降
        fun varianceIn(arr: FloatArray, xRange: IntRange, yRange: IntRange): Double {
            val vals = mutableListOf<Double>()
            for (y in yRange) {
                for (x in xRange) vals += arr[y * w + x].toDouble()
            }
            val mean = vals.average()
            return vals.sumOf { (it - mean) * (it - mean) } / vals.size
        }
        val varBefore = varianceIn(src, 8..22, 8..56)
        val varAfter = varianceIn(out, 8..22, 8..56)
        assertTrue(
            "平坦区噪声方差应明显降低：before=$varBefore after=$varAfter",
            varAfter < varBefore * 0.35
        )

        // 2. 强阶跃边缘两侧均值差（x=28 vs x=35）应高度保持（> 85% 原落差 0.55）
        var leftSum = 0.0
        var rightSum = 0.0
        for (y in 8 until 56) {
            leftSum += out[y * w + 28]
            rightSum += out[y * w + 35]
        }
        val edgeJump = (rightSum - leftSum) / 48.0
        assertTrue("强阶跃边缘应保持清晰：edgeJump=$edgeJump", edgeJump > 0.48)
    }

    @Test
    fun denoiseLevelZeroIsNoOpAndHigherLevelsSmoothNoise() {
        val w = 32
        val h = 32
        val original = IntArray(w * h) { i ->
            val x = i % w
            val y = i / w
            val v = if ((x + y) % 2 == 0) 110 else 134
            (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        val level0 = original.copyOf()
        ToneOps.denoise(level0, w, h, 0)
        assertArrayEquals(original, level0)

        val level2 = original.copyOf()
        ToneOps.denoise(level2, w, h, 2)
        // 噪点波动幅度（相邻像素亮度差均值）应显著降低
        fun meanAdjDiff(px: IntArray): Double {
            var s = 0.0
            var c = 0
            for (y in 4 until h - 4) {
                for (x in 4 until w - 5) {
                    val a = ToneOps.lumaOf(px[y * w + x])
                    val b = ToneOps.lumaOf(px[y * w + x + 1])
                    s += abs(a - b)
                    c++
                }
            }
            return s / c
        }
        assertTrue(meanAdjDiff(level2) < meanAdjDiff(original) * 0.45)
    }

    @Test
    fun autoLevelsWithDitheringIsDeterministicAndStretchesRange() {
        val a = IntArray(256) { i ->
            val v = 90 + (i * 70) / 255
            (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        val b = a.copyOf()
        ToneOps.autoLevels(a, p2 = 90f / 255f, p98 = 160f / 255f, strength = 1f)
        ToneOps.autoLevels(b, p2 = 90f / 255f, p98 = 160f / 255f, strength = 1f)
        assertArrayEquals("三角抖动必须是确定性可复现的", a, b)

        val minR = a.minOf { (it shr 16) and 0xFF }
        val maxR = a.maxOf { (it shr 16) and 0xFF }
        assertEquals(0, minR)
        assertTrue("高亮端应拉伸接近 255，实际 $maxR", maxR >= 250)
    }
}
