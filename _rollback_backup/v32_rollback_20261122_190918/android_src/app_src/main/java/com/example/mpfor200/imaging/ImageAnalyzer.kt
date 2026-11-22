package com.example.mpfor200.imaging

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 图像分析器 —— "智能"的第一环。
 *
 * 全部是纯计算（读完像素后不再碰 Bitmap），因此可以在 JVM 单元测试里直接验证，
 * 不需要真机、不需要 Robolectric。
 */
object ImageAnalyzer {

    /** 分析用的最大边长。统计量不需要全分辨率，降采样后 <20ms 且更稳。 */
    private const val SAMPLE_EDGE = 320

    fun analyze(bitmap: Bitmap): ImageStats {
        val sample = if (maxOf(bitmap.width, bitmap.height) <= SAMPLE_EDGE) {
            bitmap
        } else {
            val scale = SAMPLE_EDGE.toFloat() / maxOf(bitmap.width, bitmap.height)
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1),
                true
            )
        }

        val w = sample.width
        val h = sample.height
        if (w < 2 || h < 2) {
            if (sample !== bitmap) sample.recycle()
            return ImageStats.UNKNOWN
        }

        val pixels = IntArray(w * h)
        sample.getPixels(pixels, 0, w, 0, 0, w, h)
        if (sample !== bitmap) sample.recycle()

        return analyze(pixels, w, h)
    }

    /** 纯函数版本，方便单测：输入 ARGB 像素数组，输出统计量。 */
    fun analyze(pixels: IntArray, width: Int, height: Int): ImageStats {
        val n = width * height
        if (n == 0) return ImageStats.UNKNOWN

        val luma = FloatArray(n)
        val hist = IntArray(256)
        var sumR = 0L
        var sumG = 0L
        var sumB = 0L
        var sumL = 0.0

        for (i in 0 until n) {
            val p = pixels[i]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            sumR += r
            sumG += g
            sumB += b
            // 感知亮度（Rec.601）
            val y = 0.299f * r + 0.587f * g + 0.114f * b
            luma[i] = y
            sumL += y
            hist[y.toInt().coerceIn(0, 255)]++
        }

        val meanL = (sumL / n).toFloat() / 255f

        // 亮度标准差 → 对比度
        var varSum = 0.0
        for (i in 0 until n) {
            val d = luma[i] - meanL * 255f
            varSum += d * d
        }
        val contrast = (sqrt(varSum / n) / 255.0).toFloat()

        // 直方图分位数 → 自动色阶拉伸区间
        val p2 = percentile(hist, n, 0.02f) / 255f
        val p98 = percentile(hist, n, 0.98f) / 255f

        val meanR = sumR.toFloat() / n / 255f
        val meanG = sumG.toFloat() / n / 255f
        val meanB = sumB.toFloat() / n / 255f

        return ImageStats(
            meanLuma = meanL,
            contrast = contrast,
            p2 = p2,
            p98 = p98,
            meanR = meanR,
            meanG = meanG,
            meanB = meanB,
            sharpness = laplacianVariance(luma, width, height),
            noise = noiseEstimate(luma, width, height),
            width = width,
            height = height
        )
    }

    private fun percentile(hist: IntArray, total: Int, ratio: Float): Float {
        val target = (total * ratio).toInt().coerceAtLeast(1)
        var acc = 0
        for (v in 0 until 256) {
            acc += hist[v]
            if (acc >= target) return v.toFloat()
        }
        return 255f
    }

    /** Laplacian 响应方差 —— 清晰度的事实标准指标 */
    private fun laplacianVariance(luma: FloatArray, w: Int, h: Int): Float {
        if (w < 3 || h < 3) return 0f
        var sum = 0.0
        var sumSq = 0.0
        var count = 0
        for (y in 1 until h - 1) {
            val row = y * w
            val up = (y - 1) * w
            val down = (y + 1) * w
            for (x in 1 until w - 1) {
                val v = luma[row + x - 1] + luma[row + x + 1] +
                        luma[up + x] + luma[down + x] - 4f * luma[row + x]
                sum += v
                sumSq += v.toDouble() * v
                count++
            }
        }
        if (count == 0) return 0f
        val mean = sum / count
        return ((sumSq / count) - mean * mean).toFloat().coerceAtLeast(0f)
    }

    /**
     * 噪声估计：相邻像素差的中位数 × 1.4826 / √2。
     * 用中位数而不是均值，避免被真实边缘（强梯度）污染。
     */
    private fun noiseEstimate(luma: FloatArray, w: Int, h: Int): Float {
        if (w < 2 || h < 2) return 0f
        val diffs = FloatArray((w - 1) * h)
        var idx = 0
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w - 1) {
                diffs[idx++] = abs(luma[row + x + 1] - luma[row + x])
            }
        }
        diffs.sort()
        val median = diffs[diffs.size / 2]
        return ((median * 1.4826f / 1.4142f) / 255f).coerceIn(0f, 1f)
    }
}