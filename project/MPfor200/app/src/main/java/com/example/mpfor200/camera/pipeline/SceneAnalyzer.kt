package com.example.mpfor200.camera.pipeline

import kotlin.math.abs
import kotlin.math.ln

/**
 * 端侧场景物理分析器（EV100 四档光照分级 + 中心 ROI 锐度评价 + MAD 稳健噪声估计）。
 *
 * 全部为纯 Kotlin 数值计算，零 Android SDK 依赖，可直接用于 JVM 单元测试，
 * 同时为 HQ 多帧、夜景 ART 规划与端侧任务型 Agent 提供物理量化依据。
 */
enum class SceneTier(val label: String) {
    DAYLIGHT("充足日光"),
    INDOOR("室内常光"),
    DIM("黄昏弱光"),
    DARK("极暗夜景")
}

data class SceneMetrics(
    val ev100: Float,
    val tier: SceneTier,
    val sharpness: Float,
    val noiseSigma: Float
)

object SceneAnalyzer {

    private val LN2 = ln(2.0).toFloat()

    /**
     * 计算物理曝光值 EV100 = log2(N^2 / t) - log2(ISO / 100)。
     *
     * @param exposureNs 曝光时间（纳秒）
     * @param iso 感光度 ISO
     * @param aperture 光圈 F 值（移动端主摄通常约 1.7~1.9）
     */
    fun computeEv100(exposureNs: Long, iso: Int, aperture: Float = 1.8f): Float {
        val tSec = (exposureNs.coerceAtLeast(10_000L) / 1_000_000_000.0).toFloat()
        val n = aperture.coerceIn(0.95f, 22f)
        val safeIso = iso.coerceIn(25, 102400).toFloat()
        val evAtIso = ln((n * n) / tSec) / LN2
        return evAtIso - ln(safeIso / 100f) / LN2
    }

    /**
     * 带迟滞（hysteresis）的四档场景分级，防止临界光照下档位频繁抖动。
     */
    fun classifyTier(ev100: Float, previous: SceneTier? = null): SceneTier {
        val h = if (previous != null) 0.45f else 0f
        return when (previous) {
            SceneTier.DAYLIGHT -> if (ev100 >= 10.5f - h) SceneTier.DAYLIGHT else classifyFresh(ev100)
            SceneTier.INDOOR -> if (ev100 in (6.0f - h)..(10.5f + h)) SceneTier.INDOOR else classifyFresh(ev100)
            SceneTier.DIM -> if (ev100 in (2.2f - h)..(6.0f + h)) SceneTier.DIM else classifyFresh(ev100)
            SceneTier.DARK -> if (ev100 <= 2.2f + h) SceneTier.DARK else classifyFresh(ev100)
            null -> classifyFresh(ev100)
        }
    }

    private fun classifyFresh(ev100: Float): SceneTier = when {
        ev100 >= 10.5f -> SceneTier.DAYLIGHT
        ev100 >= 6.0f -> SceneTier.INDOOR
        ev100 >= 2.2f -> SceneTier.DIM
        else -> SceneTier.DARK
    }

    /**
     * 中心 ROI 拉普拉斯高频能量锐度评估（用于连拍序列自动挑选最清晰基准帧）。
     */
    fun estimateSharpness(pixels: IntArray, width: Int, height: Int): Float {
        if (pixels.size < width * height || width < 8 || height < 8) return 0f
        val x0 = width / 6
        val x1 = width - x0 - 1
        val y0 = height / 6
        val y1 = height - y0 - 1
        val step = maxOf(1, minOf(width, height) / 180)

        var sum = 0.0
        var count = 0
        var y = y0.coerceAtLeast(1)
        while (y < y1) {
            val row = y * width
            var x = x0.coerceAtLeast(1)
            while (x < x1) {
                val c = luma(pixels[row + x])
                val lap = 4f * c -
                    luma(pixels[row + x - 1]) -
                    luma(pixels[row + x + 1]) -
                    luma(pixels[row - width + x]) -
                    luma(pixels[row + width + x])
                sum += lap * lap
                count++
                x += step
            }
            y += step
        }
        return if (count > 0) (sum / count).toFloat() else 0f
    }

    /**
     * Immerkaer 3×3 高通残差直方图 MAD 噪声估计（sigma ∈ [0, 1]）。
     * 对纹理丰富的真实照片比标准差更稳健，不易把正常边缘误判为噪点。
     */
    fun estimateNoiseMad(lumaNorm: FloatArray, width: Int, height: Int): Float {
        if (lumaNorm.size < width * height || width < 6 || height < 6) return 0.01f
        val bins = 256
        val hist = IntArray(bins)
        val step = maxOf(1, minOf(width, height) / 160)
        var total = 0

        var y = 1
        while (y < height - 1) {
            val rPrev = (y - 1) * width
            val rCur = y * width
            val rNext = (y + 1) * width
            var x = 1
            while (x < width - 1) {
                val resp = abs(
                    lumaNorm[rPrev + x - 1] - 2f * lumaNorm[rPrev + x] + lumaNorm[rPrev + x + 1] -
                        2f * lumaNorm[rCur + x - 1] + 4f * lumaNorm[rCur + x] - 2f * lumaNorm[rCur + x + 1] +
                        lumaNorm[rNext + x - 1] - 2f * lumaNorm[rNext + x] + lumaNorm[rNext + x + 1]
                )
                val idx = (resp * 120f).toInt().coerceIn(0, bins - 1)
                hist[idx]++
                total++
                x += step
            }
            y += step
        }
        if (total == 0) return 0.01f
        val half = total / 2
        var acc = 0
        var medBin = 0
        for (i in 0 until bins) {
            acc += hist[i]
            if (acc >= half) {
                medBin = i
                break
            }
        }
        val mad = medBin / 120f
        // Immerkaer 归一化因子 sqrt(pi/2)/6 ≈ 0.2089，结合 MAD→sigma (1.4826)
        return (mad * 0.2089f * 1.4826f).coerceIn(0.002f, 0.25f)
    }

    private fun luma(argb: Int): Float {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return (0.299f * r + 0.587f * g + 0.114f * b) / 255f
    }
}
