package com.example.mpfor200.imaging

import android.graphics.Bitmap
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.math.sin

/**
 * 超分辨率（经典方法层）。
 *
 * 现状：原项目里"优化分辨率"这个需求从 UI 开关到后端全是空的。
 * 这里给出一条**能跑、能测、能画进论文对比表**的最小实现：
 *
 *   Lanczos3 重采样（抗锯齿、比双线性锐利）
 *     → 轻度降噪（抑制被一起放大的噪点）
 *     → 轻度 USM（补偿重采样丢失的高频）
 *
 * 它是"经典超分"，不会无中生有地造细节 —— 这一点必须在论文里说清楚，
 * 和深度超分（ESPCN/EDSR）放在同一张表里对比才有说服力。
 *
 * 深度超分的接入点见 [UpscaleBackend]。
 */
object Upscaler {

    val SUPPORTED_SCALES = listOf(2)

    /** Lanczos3 核的支持半径 */
    private const val SUPPORT = 3
    private const val TAPS = SUPPORT * 2

    /** 垂直方向条带行数：越小越省内存，越大则锐化接缝越少 */
    private const val VERTICAL_STRIP = 256

    /**
     * 纯 Lanczos3 放大。
     * @param scale 2 表示长宽各放大 2 倍（面积 4 倍）
     */
    fun upscaleLanczos(src: Bitmap, scale: Int = 2): Bitmap {
        require(scale in 1..4) { "scale 只支持 1..4" }
        if (scale == 1) return src.copy(Bitmap.Config.ARGB_8888, false)

        val srcW = src.width
        val srcH = src.height
        val dstW = srcW * scale
        val dstH = srcH * scale

        val srcPixels = IntArray(srcW * srcH)
        src.getPixels(srcPixels, 0, srcW, 0, 0, srcW, srcH)

        // ---- 水平 ----
        val hw = buildWeights(srcW, dstW, scale.toFloat())
        val horizontal = IntArray(dstW * srcH)
        for (y in 0 until srcH) {
            val srcRow = y * srcW
            val dstRow = y * dstW
            for (x in 0 until dstW) {
                val base = x * TAPS
                var a = 0f; var r = 0f; var g = 0f; var b = 0f; var sum = 0f
                val start = hw.start[x]
                for (k in 0 until TAPS) {
                    val wt = hw.weights[base + k]
                    if (wt == 0f) continue
                    val idx = (start + k).coerceIn(0, srcW - 1)
                    val sp = srcPixels[srcRow + idx]
                    a += ((sp ushr 24) and 0xFF) * wt
                    r += ((sp shr 16) and 0xFF) * wt
                    g += ((sp shr 8) and 0xFF) * wt
                    b += (sp and 0xFF) * wt
                    sum += wt
                }
                horizontal[dstRow + x] = pack(a, r, g, b, sum)
            }
        }

        // ---- 垂直 ----
        val vw = buildWeights(srcH, dstH, scale.toFloat())
        val dst = IntArray(dstW * dstH)
        for (y in 0 until dstH) {
            val base = y * TAPS
            val start = vw.start[y]
            for (x in 0 until dstW) {
                var a = 0f; var r = 0f; var g = 0f; var b = 0f; var sum = 0f
                for (k in 0 until TAPS) {
                    val wt = vw.weights[base + k]
                    if (wt == 0f) continue
                    val idx = (start + k).coerceIn(0, srcH - 1)
                    val sp = horizontal[idx * dstW + x]
                    a += ((sp ushr 24) and 0xFF) * wt
                    r += ((sp shr 16) and 0xFF) * wt
                    g += ((sp shr 8) and 0xFF) * wt
                    b += (sp and 0xFF) * wt
                    sum += wt
                }
                dst[y * dstW + x] = pack(a, r, g, b, sum)
            }
        }

        val out = Bitmap.createBitmap(dstW, dstH, Bitmap.Config.ARGB_8888)
        out.setPixels(dst, 0, dstW, 0, 0, dstW, dstH)
        return out
    }

    // ==================== 按「目标像素数」超分（12.6MP → 32MP） ====================

    /**
     * 保持长宽比，算出「目标像素数」对应的输出尺寸。
     *
     * 例：主摄原图 3072x4096（12.6MP），目标 32MP → 约 4900x6532。
     * 注意这不是 2 的整数倍：sqrt(32/12.6) ≈ 1.594，所以必须支持浮点比例。
     */
    fun targetSize(srcW: Int, srcH: Int, targetMegapixels: Float): Pair<Int, Int> {
        require(srcW > 0 && srcH > 0 && targetMegapixels > 0f) { "参数非法" }
        val srcPx = srcW.toDouble() * srcH
        val scale = sqrt(targetMegapixels * 1_000_000.0 / srcPx).toFloat()
        val w = (srcW * scale).roundToInt().coerceAtLeast(1)
        val h = (srcH * scale).roundToInt().coerceAtLeast(1)
        return w to h
    }

    /**
     * 估算峰值内存（字节），调用方据此决定要不要降档。
     * 三块大头：源像素数组 + 水平中间结果 + 目标位图。
     */
    fun estimatePeakBytes(srcW: Int, srcH: Int, dstW: Int, dstH: Int): Long {
        val srcBytes = srcW.toLong() * srcH * 4
        val horizontalBytes = dstW.toLong() * srcH * 4
        val bitmapBytes = dstW.toLong() * dstH * 4
        return srcBytes + horizontalBytes + bitmapBytes
    }

    /**
     * 任意比例超分：Lanczos3 放大 + 降噪 + USM，输出约 [targetMegapixels] 百万像素。
     *
     * 和 [upscaleLanczos] 的两点不同：
     *  1. 支持浮点比例（12.6 → 32MP 不是 2 倍关系）
     *  2. 垂直方向按条带写进目标位图，不再额外分配整张 dst IntArray
     *     —— 32MP 时能省约 128MB，这是不 OOM 的关键
     *
     * 已知取舍：降噪/锐化也是按条带做的，条带边界（每 [VERTICAL_STRIP] 行）理论上
     * 会有极轻微的接缝。半径 1 的 USM 影响很小；要彻底消除需整图处理（多占 128MB）。
     */
    fun upscaleSuperTo(
        src: Bitmap,
        targetMegapixels: Float,
        sharpenAmount: Float = 0.5f,
        denoiseLevel: Int = 1,
        onProgress: ((Float) -> Unit)? = null
    ): Bitmap {
        val (dstW, dstH) = targetSize(src.width, src.height, targetMegapixels)
        onProgress?.invoke(0.02f)

        val srcW = src.width
        val srcH = src.height
        val sx = dstW.toFloat() / srcW
        val sy = dstH.toFloat() / srcH

        // ---------- 水平扩张 ----------
        val srcPixels = IntArray(srcW * srcH)
        src.getPixels(srcPixels, 0, srcW, 0, 0, srcW, srcH)

        val hw = buildWeights(srcW, dstW, sx)
        val horizontal = IntArray(dstW * srcH)
        for (y in 0 until srcH) {
            val srcRow = y * srcW
            val dstRow = y * dstW
            for (x in 0 until dstW) {
                val base = x * TAPS
                var a = 0f; var r = 0f; var g = 0f; var b = 0f; var sum = 0f
                val start = hw.start[x]
                for (k in 0 until TAPS) {
                    val wt = hw.weights[base + k]
                    if (wt == 0f) continue
                    val idx = (start + k).coerceIn(0, srcW - 1)
                    val sp = srcPixels[srcRow + idx]
                    a += ((sp ushr 24) and 0xFF) * wt
                    r += ((sp shr 16) and 0xFF) * wt
                    g += ((sp shr 8) and 0xFF) * wt
                    b += (sp and 0xFF) * wt
                    sum += wt
                }
                horizontal[dstRow + x] = pack(a, r, g, b, sum)
            }
        }
        onProgress?.invoke(0.45f)

        // ---------- 垂直扩张 + 降噪锐化，均按条带 ----------
        val vw = buildWeights(srcH, dstH, sy)
        val out = Bitmap.createBitmap(dstW, dstH, Bitmap.Config.ARGB_8888)
        val strip = IntArray(dstW * VERTICAL_STRIP)

        var y0 = 0
        while (y0 < dstH) {
            val rows = minOf(VERTICAL_STRIP, dstH - y0)
            for (yy in 0 until rows) {
                val y = y0 + yy
                val base = y * TAPS
                val start = vw.start[y]
                val outRow = yy * dstW
                for (x in 0 until dstW) {
                    var a = 0f; var r = 0f; var g = 0f; var b = 0f; var sum = 0f
                    for (k in 0 until TAPS) {
                        val wt = vw.weights[base + k]
                        if (wt == 0f) continue
                        val idx = (start + k).coerceIn(0, srcH - 1)
                        val sp = horizontal[idx * dstW + x]
                        a += ((sp ushr 24) and 0xFF) * wt
                        r += ((sp shr 16) and 0xFF) * wt
                        g += ((sp shr 8) and 0xFF) * wt
                        b += (sp and 0xFF) * wt
                        sum += wt
                    }
                    strip[outRow + x] = pack(a, r, g, b, sum)
                }
            }
            if (denoiseLevel > 0) ToneOps.denoise(strip, dstW, rows, denoiseLevel)
            if (sharpenAmount > 0f) {
                ToneOps.unsharpMask(
                    strip, dstW, rows,
                    radius = 1,
                    amount = sharpenAmount,
                    threshold = 0.008f
                )
            }
            out.setPixels(strip, 0, dstW, 0, y0, dstW, rows)
            y0 += rows
            onProgress?.invoke(0.45f + 0.5f * (y0.toFloat() / dstH))
        }

        onProgress?.invoke(1f)
        return out
    }

    /**
     * 完整超分：Lanczos 放大 + 降噪 + USM。
     * @param onProgress 0..1 进度回调，给 Agent 时间线用
     */
    fun upscaleSuper(
        src: Bitmap,
        scale: Int = 2,
        sharpenAmount: Float = 0.55f,
        denoiseLevel: Int = 1,
        onProgress: ((Float) -> Unit)? = null
    ): Bitmap {
        onProgress?.invoke(0.05f)
        val scaled = upscaleLanczos(src, scale)
        onProgress?.invoke(0.55f)

        val w = scaled.width
        val h = scaled.height
        val pixels = IntArray(w * h)
        scaled.getPixels(pixels, 0, w, 0, 0, w, h)

        if (denoiseLevel > 0) {
            ToneOps.denoise(pixels, w, h, denoiseLevel)
        }
        onProgress?.invoke(0.75f)

        if (sharpenAmount > 0f) {
            // 放大后边缘更宽，锐化半径相应放大
            ToneOps.unsharpMask(
                pixels, w, h,
                radius = scale.coerceIn(1, 3),
                amount = sharpenAmount,
                threshold = 0.008f
            )
        }
        onProgress?.invoke(0.95f)

        scaled.setPixels(pixels, 0, w, 0, 0, w, h)
        onProgress?.invoke(1f)
        return scaled
    }

    // ==================== 深度超分接入点 ====================

    /**
     * 想接 TFLite（ESPCN / FSRCNN / Real-ESRGAN）时实现这个接口即可：
     *   1. Bitmap → FloatArray（Y 通道，0..1）
     *   2. Interpreter.run() 推理，得到放大后的 Y
     *   3. 与上采样的 CbCr 合成回 Bitmap
     *
     * 接口留在这里而不是直接写死，是因为模型文件不在仓库里，
     * 而且 org.tensorflow.lite 需要单独引入依赖。
     */
    interface UpscaleBackend {
        val name: String
        val scale: Int
        fun isReady(): Boolean
        fun upscale(src: Bitmap): Bitmap
    }

    /** 当前默认后端：经典算法。接入 TFLite 后替换这一行即可 */
    class LanczosBackend : UpscaleBackend {
        override val name = "Lanczos3+USM（经典）"
        override val scale = 2
        override fun isReady(): Boolean = true
        override fun upscale(src: Bitmap): Bitmap = upscaleSuper(src, 2)
    }

    fun estimateSize(width: Int, height: Int, scale: Int): Pair<Int, Int> =
        width * scale to height * scale

    // ==================== 内部实现 ====================

    private class Weights(val start: IntArray, val weights: FloatArray)

    /** 预计算每个目标位置的抽样起点与归一化权重 */
    private fun buildWeights(srcLen: Int, dstLen: Int, scale: Float): Weights {
        val start = IntArray(dstLen)
        val weights = FloatArray(dstLen * TAPS)
        val filterScale = if (scale <= 1f) 1f else scale

        for (i in 0 until dstLen) {
            val center = (i + 0.5f) / scale - 0.5f
            val first = floor(center - SUPPORT * filterScale + 0.5f).toInt()
            var sum = 0f
            for (k in 0 until TAPS) {
                val idx = first + k
                val dist = (idx - center) / filterScale
                val wt = lanczos3(dist)
                weights[i * TAPS + k] = wt
                sum += wt
            }
            if (sum != 0f && sum.isFinite()) {
                for (k in 0 until TAPS) weights[i * TAPS + k] /= sum
            }
            start[i] = first.coerceIn(-SUPPORT, maxOf(-SUPPORT, srcLen))
        }
        return Weights(start, weights)
    }

    private fun pack(a: Float, r: Float, g: Float, b: Float, sum: Float): Int {
        val t = if (sum <= 0f) 1f else sum
        val ai = (a / t).toInt().coerceIn(0, 255)
        val ri = (r / t).toInt().coerceIn(0, 255)
        val gi = (g / t).toInt().coerceIn(0, 255)
        val bi = (b / t).toInt().coerceIn(0, 255)
        return (ai shl 24) or (ri shl 16) or (gi shl 8) or bi
    }

    /** Lanczos3 核：3·sin(πx)·sin(πx/3) / (πx)² */
    private fun lanczos3(x: Float): Float {
        val z = if (x < 0f) -x else x
        if (z < 1e-6f) return 1f
        if (z >= SUPPORT) return 0f
        val px = Math.PI.toFloat() * z
        return (SUPPORT * sin(px) * sin(px / SUPPORT)) / (px * px)
    }
}