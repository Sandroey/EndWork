package com.example.mpfor200.camera.pipeline

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * 夜景 ART 拍摄规划（依据 EV100 光照与手持稳定度动态决定采集帧数与增益）。
 */
data class NightPlan(
    val targetFrames: Int,
    val estimatedSeconds: Float,
    val exposureBoost: Float,
    val steady: Boolean
) {
    companion object {
        fun plan(ev100: Float, steady: Boolean): NightPlan {
            val frames = when {
                ev100 < 0.5f -> if (steady) 14 else 10
                ev100 < 2.5f -> if (steady) 10 else 8
                else -> if (steady) 8 else 6
            }
            val boost = when {
                ev100 < 0.5f -> 1.65f
                ev100 < 2.5f -> 1.35f
                else -> 1.15f
            }
            return NightPlan(
                targetFrames = frames.coerceIn(4, NightStreamSession.MAX_USED),
                estimatedSeconds = frames * 0.28f,
                exposureBoost = boost,
                steady = steady
            )
        }
    }
}

data class NightStreamStats(
    val acceptedFrames: Int,
    val droppedFrames: Int,
    val noiseSigma: Float
)

/**
 * 夜景 ART 流式线性光累加引擎（Clean-Room 重构 LUNA Night 管线）。
 *
 * 工程核心：
 *  1. **流式累加防 OOM**：每次只解码 1 帧进入 `addFrame()`，在线性光空间累加到
 *     `accR / accG / accB / accW` 后立即释放该帧，堆内存恒定受控；
 *  2. **质量门控**：计算每帧锐度与与首帧的位移偏差，剧烈手抖糊帧直接丢弃（`dropped++`）；
 *  3. **夜景 ART 色调映射**：
 *     - KEY = 0.06f（低调暗部基准）
 *     - KNEE = 0.80f / KAPPA = 1.20f（柔和 Reinhard-Knee 高光滚降，防灯牌死白）
 *     - WB_STRENGTH = 0.25f（克制白平衡，保留夜晚暖光氛围，避免把霓虹漂白）
 *     - BP_MAX = 0.004f（黑点保护，防止暗部抬灰发绿）
 */
class NightStreamSession(
    val width: Int,
    val height: Int
) {
    companion object {
        const val MAX_USED = 28
        const val KEY = 0.06f
        const val KNEE = 0.80f
        const val KAPPA = 1.20f
        const val GRADE_CONTRAST = 0.22f
        const val WB_STRENGTH = 0.25f
        const val BP_MAX = 0.004f

        private const val ENC_N = 4096

        /** sRGB [0..255] → 物理线性光 [0..1] 预计算查表 */
        private val LIN = FloatArray(256) { i ->
            val v = i / 255f
            if (v <= 0.04045f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f)
        }

        /** 物理线性光 [0..1] → sRGB [0..255] 高精度查表 */
        private val ENC = IntArray(ENC_N) { i ->
            val v = i.toFloat() / (ENC_N - 1)
            val s = if (v <= 0.0031308f) 12.92f * v else 1.055f * v.pow(1f / 2.4f) - 0.055f
            (s.coerceIn(0f, 1f) * 255f).roundToInt()
        }

        fun srgbToLinear(c255: Int): Float = LIN[c255.coerceIn(0, 255)]

        fun linearToSrgb(lin: Float): Int {
            val idx = (lin.coerceIn(0f, 1f) * (ENC_N - 1)).roundToInt().coerceIn(0, ENC_N - 1)
            return ENC[idx]
        }
    }

    private val n = width * height
    private val accR = FloatArray(n)
    private val accG = FloatArray(n)
    private val accB = FloatArray(n)
    private val accW = FloatArray(n)

    private var refLuma: FloatArray? = null
    private var refSmall: FloatArray? = null
    private var refSharpness = 0f
    private var noiseSigma = 0.02f
    private var accepted = 0
    private var dropped = 0

    private val downScale = maxOf(1, minOf(width, height) / 120)
    private val sw = (width / downScale).coerceAtLeast(16)
    private val sh = (height / downScale).coerceAtLeast(16)

    /** 喂入一帧 ARGB 像素（与构造宽高一致）；返回 true 表示合格已累加，false 表示糊帧/过抖丢弃 */
    fun addFrame(pixels: IntArray): Boolean {
        if (pixels.size < n || accepted >= MAX_USED) return false
        val sharpness = SceneAnalyzer.estimateSharpness(pixels, width, height)
        val luma = FloatArray(n) { i ->
            val p = pixels[i]
            (0.299f * ((p shr 16) and 0xFF) + 0.587f * ((p shr 8) and 0xFF) + 0.114f * (p and 0xFF)) / 255f
        }

        if (accepted == 0) {
            refLuma = luma
            refSmall = downsample(luma)
            refSharpness = sharpness.coerceAtLeast(1e-5f)
            noiseSigma = SceneAnalyzer.estimateNoiseMad(luma, width, height)
            for (i in 0 until n) {
                val p = pixels[i]
                accR[i] = LIN[(p shr 16) and 0xFF]
                accG[i] = LIN[(p shr 8) and 0xFF]
                accB[i] = LIN[p and 0xFF]
                accW[i] = 1f
            }
            accepted = 1
            return true
        }

        // 严重模糊帧直接门控丢弃（锐度低于首帧 55%）
        if (sharpness < refSharpness * 0.55f) {
            dropped++
            return false
        }

        // 粗平移配准 + 过抖拒收
        val curSmall = downsample(luma)
        val (dxSmall, dySmall) = estimateShift(refSmall!!, curSmall)
        val dx = dxSmall * downScale
        val dy = dySmall * downScale
        val maxShift = minOf(width, height) * 0.08f
        if (abs(dx) > maxShift || abs(dy) > maxShift) {
            dropped++
            return false
        }

        val refL = refLuma!!
        val invTwoVar = 1f / (2f * (noiseSigma * 2.8f).coerceIn(0.04f, 0.18f).let { it * it })
        for (y in 0 until height) {
            val sy = y + dy
            if (sy !in 0 until height) continue
            val dstRow = y * width
            val srcRow = sy * width
            for (x in 0 until width) {
                val sx = x + dx
                if (sx !in 0 until width) continue
                val dstIdx = dstRow + x
                val srcIdx = srcRow + sx
                val diff = luma[srcIdx] - refL[dstIdx]
                val w = exp(-(diff * diff) * invTwoVar)
                if (w > 0.05f) {
                    val p = pixels[srcIdx]
                    accR[dstIdx] += LIN[(p shr 16) and 0xFF] * w
                    accG[dstIdx] += LIN[(p shr 8) and 0xFF] * w
                    accB[dstIdx] += LIN[p and 0xFF] * w
                    accW[dstIdx] += w
                }
            }
        }
        accepted++
        return true
    }

    /** 结束流式采集，执行夜景 ART 线性光色调映射与克制暖色保真，输出 sRGB ARGB 像素 */
    fun finishPixels(boost: Float = 1.28f): Pair<IntArray, NightStreamStats> {
        if (accepted == 0) {
            return IntArray(n) { 0xFF000000.toInt() } to NightStreamStats(0, dropped, noiseSigma)
        }

        // 1) 归一化线性均值 + 统计整体亮度均值与通道均值（用于克制白平衡 WB_STRENGTH = 0.25）
        val linR = FloatArray(n)
        val linG = FloatArray(n)
        val linB = FloatArray(n)
        var sumR = 0.0
        var sumG = 0.0
        var sumB = 0.0
        var sumL = 0.0
        for (i in 0 until n) {
            val invW = 1f / accW[i].coerceAtLeast(1e-4f)
            val r = (accR[i] * invW).coerceAtLeast(0f)
            val g = (accG[i] * invW).coerceAtLeast(0f)
            val b = (accB[i] * invW).coerceAtLeast(0f)
            linR[i] = r
            linG[i] = g
            linB[i] = b
            sumR += r
            sumG += g
            sumB += b
            sumL += 0.2126 * r + 0.7152 * g + 0.0722 * b
        }

        val meanR = (sumR / n).toFloat().coerceAtLeast(1e-4f)
        val meanG = (sumG / n).toFloat().coerceAtLeast(1e-4f)
        val meanB = (sumB / n).toFloat().coerceAtLeast(1e-4f)
        val meanGray = (meanR + meanG + meanB) / 3f
        val wbR = 1f + ((meanGray / meanR).coerceIn(0.75f, 1.35f) - 1f) * WB_STRENGTH
        val wbG = 1f + ((meanGray / meanG).coerceIn(0.85f, 1.15f) - 1f) * WB_STRENGTH
        val wbB = 1f + ((meanGray / meanB).coerceIn(0.75f, 1.35f) - 1f) * WB_STRENGTH

        // 依据场景暗度与 KEY 基准计算自适应线性增益
        val meanL = (sumL / n).toFloat().coerceAtLeast(0.01f)
        val adaptiveGain = ((KEY / meanL).pow(0.28f) * boost).coerceIn(1.0f, 2.4f)

        // 2) 黑点保护 + Reinhard-Knee 高光柔和滚降 + 夜景反差收尾
        val out = IntArray(n)
        for (i in 0 until n) {
            var r = max(0f, linR[i] * wbR - BP_MAX) * adaptiveGain
            var g = max(0f, linG[i] * wbG - BP_MAX) * adaptiveGain
            var b = max(0f, linB[i] * wbB - BP_MAX) * adaptiveGain

            val y = 0.2126f * r + 0.7152f * g + 0.0722f * b
            if (y > 1e-5f) {
                val mappedY = reinhardKnee(y)
                val scale = mappedY / y
                r *= scale
                g *= scale
                b *= scale
            }

            // 编码回 sRGB + 轻度 S 曲线反差（GRADE_CONTRAST = 0.22）
            var sr = linearToSrgb(r) / 255f
            var sg = linearToSrgb(g) / 255f
            var sb = linearToSrgb(b) / 255f

            sr = nightContrast(sr)
            sg = nightContrast(sg)
            sb = nightContrast(sb)

            out[i] = (0xFF shl 24) or
                ((sr * 255f).roundToInt().coerceIn(0, 255) shl 16) or
                ((sg * 255f).roundToInt().coerceIn(0, 255) shl 8) or
                (sb * 255f).roundToInt().coerceIn(0, 255)
        }

        // 多帧完成后轻度 Starlet 抑噪收尾
        val postSigma = noiseSigma / kotlin.math.sqrt(accepted.toFloat())
        StarletWaveletEnhance.enhance(out, width, height, postSigma)

        return out to NightStreamStats(accepted, dropped, noiseSigma)
    }

    fun finishBitmap(boost: Float = 1.28f): Pair<Bitmap, NightStreamStats> {
        val (px, stats) = finishPixels(boost)
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bmp.setPixels(px, 0, width, 0, 0, width, height)
        return bmp to stats
    }

    /** 高光柔和滚降：y <= KNEE 线性保真，y > KNEE 按渐近线平滑压入 [KNEE, 1.0) 防灯牌死白 */
    private fun reinhardKnee(y: Float): Float {
        if (y <= KNEE) return y
        val excess = y - KNEE
        val span = 1f - KNEE
        return KNEE + span * (excess / (excess + span / KAPPA))
    }

    private fun nightContrast(v: Float): Float {
        val c = v.coerceIn(0f, 1f)
        val s = c * c * (3f - 2f * c) // smoothstep S-curve
        return (c + (s - c) * GRADE_CONTRAST).coerceIn(0f, 1f)
    }

    private fun downsample(luma: FloatArray): FloatArray {
        val out = FloatArray(sw * sh)
        for (y in 0 until sh) {
            val sy = (y * downScale).coerceAtMost(height - 1) * width
            for (x in 0 until sw) {
                out[y * sw + x] = luma[sy + (x * downScale).coerceAtMost(width - 1)]
            }
        }
        return out
    }

    private fun estimateShift(ref: FloatArray, cur: FloatArray): Pair<Int, Int> {
        val maxSearch = (minOf(sw, sh) / 14).coerceIn(3, 10)
        val margin = maxSearch + 2
        var bestDx = 0
        var bestDy = 0
        var bestSad = Float.MAX_VALUE
        for (dy in -maxSearch..maxSearch) {
            for (dx in -maxSearch..maxSearch) {
                var sad = 0f
                var y = margin
                while (y < sh - margin) {
                    val rRow = y * sw
                    val cRow = (y + dy) * sw
                    var x = margin
                    while (x < sw - margin) {
                        sad += abs(ref[rRow + x] - cur[cRow + x + dx])
                        x += 2
                    }
                    y += 2
                }
                if (sad < bestSad) {
                    bestSad = sad
                    bestDx = dx
                    bestDy = dy
                }
            }
        }
        return bestDx to bestDy
    }
}
