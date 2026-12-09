package com.example.mpfor200.imaging

import kotlin.math.abs

/**
 * 直方图匹配 —— "把这张照片的影调对齐到那张参考照片"。
 *
 * 这是本项目相对"套一个固定滤镜"的核心差异点：
 *   固定滤镜 = 对每张图做同样的映射；
 *   直方图匹配 = 按参考图的 CDF（累积分布）反查映射表，
 *                让输出的亮度分布真正逼近参考图，而不是"看起来像"。
 *
 * 论文里可以写成「基于 CDF 匹配的摄影风格迁移」，
 * 并且可以用两条 CDF 曲线的距离作为量化指标。
 */
object HistogramMatcher {

    /** 一张图的影调指纹：亮度 CDF + 三通道均值 */
    data class ToneProfile(
        val lumaCdf: FloatArray,
        val meanR: Float,
        val meanG: Float,
        val meanB: Float
    ) {
        /** 两个影调指纹的差距（0 表示完全一致），用于给用户/论文一个量化数字 */
        fun distanceTo(other: ToneProfile): Float {
            var cdfDiff = 0f
            for (v in 0 until 256) {
                cdfDiff += abs(lumaCdf[v] - other.lumaCdf[v])
            }
            cdfDiff /= 256f
            val colorDiff = (
                    abs(meanR - other.meanR) +
                            abs(meanG - other.meanG) +
                            abs(meanB - other.meanB)
                    ) / 3f
            return cdfDiff * 0.8f + colorDiff * 0.2f
        }
    }

    fun profile(pixels: IntArray): ToneProfile {
        val hist = IntArray(256)
        var sr = 0L
        var sg = 0L
        var sb = 0L
        for (p in pixels) {
            hist[ToneOps.lumaOf(p).toInt().coerceIn(0, 255)]++
            sr += (p shr 16) and 0xFF
            sg += (p shr 8) and 0xFF
            sb += p and 0xFF
        }
        val n = pixels.size.coerceAtLeast(1)
        val cdf = FloatArray(256)
        var acc = 0
        for (v in 0 until 256) {
            acc += hist[v]
            cdf[v] = acc.toFloat() / n
        }
        return ToneProfile(
            lumaCdf = cdf,
            meanR = sr.toFloat() / n / 255f,
            meanG = sg.toFloat() / n / 255f,
            meanB = sb.toFloat() / n / 255f
        )
    }

    /**
     * 把 [pixels] 的影调向 [reference] 靠拢。
     * @param strength 0 不处理，1 完全匹配（建议 0.5~0.8，避免过度）
     */
    fun match(pixels: IntArray, reference: ToneProfile, strength: Float = 0.7f) {
        val s = strength.coerceIn(0f, 1f)
        if (s <= 0f || pixels.isEmpty()) return

        val src = profile(pixels)

        // 建立 LUT：对每个源亮度 v，在参考 CDF 中找最接近的亮度 t
        val lut = IntArray(256)
        var j = 0
        for (v in 0 until 256) {
            val target = src.lumaCdf[v]
            while (j < 255 && reference.lumaCdf[j] < target) j++
            lut[v] = j
        }
        // 强制单调，避免出现反转导致的色块
        for (v in 1 until 256) {
            if (lut[v] < lut[v - 1]) lut[v] = lut[v - 1]
        }

        // 色度也做一次轻度对齐（只调整通道增益，不动亮度结构）
        val gainR = 1f + (reference.meanR - src.meanR) / 0.5f * 0.25f * s
        val gainG = 1f + (reference.meanG - src.meanG) / 0.5f * 0.25f * s
        val gainB = 1f + (reference.meanB - src.meanB) / 0.5f * 0.25f * s

        for (i in pixels.indices) {
            val p = pixels[i]
            val oldLuma = ToneOps.lumaOf(p)
            val newLuma = oldLuma + (lut[oldLuma.toInt().coerceIn(0, 255)] - oldLuma) * s
            val ratio = if (oldLuma < 1f) 1f else newLuma / oldLuma

            val a = p ushr 24
            val r = (((p shr 16) and 0xFF) * ratio * gainR).toInt().coerceIn(0, 255)
            val g = (((p shr 8) and 0xFF) * ratio * gainG).toInt().coerceIn(0, 255)
            val b = ((p and 0xFF) * ratio * gainB).toInt().coerceIn(0, 255)
            pixels[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
        }
    }

    /** 从内置示例直接构造一个"参考风格"，省掉用户上传参考图的步骤 */
    fun profileOfBuiltin(style: PhotoStyle): ToneProfile {
        // 用一条解析式 CDF 描述每种影调的分布形态，避免依赖任何资源文件
        val gamma = when (style) {
            PhotoStyle.JAPANESE -> 0.80f
            PhotoStyle.FILM -> 1.05f
            PhotoStyle.CLEAR -> 0.92f
            PhotoStyle.CINEMA -> 0.88f
            PhotoStyle.DARK -> 1.35f
            PhotoStyle.LEICA -> 1.10f
            PhotoStyle.FUJI -> 0.86f
            PhotoStyle.HASSEL -> 0.98f
            PhotoStyle.ORIGINAL -> 1.00f
        }
        val cdf = FloatArray(256)
        for (v in 0 until 256) {
            cdf[v] = Math.pow(v / 255.0, gamma.toDouble()).toFloat().coerceIn(0f, 1f)
        }
        val tint = when (style) {
            PhotoStyle.JAPANESE -> Triple(0.47f, 0.50f, 0.53f)
            PhotoStyle.FILM -> Triple(0.53f, 0.50f, 0.45f)
            PhotoStyle.CINEMA -> Triple(0.50f, 0.50f, 0.55f)
            PhotoStyle.DARK -> Triple(0.40f, 0.40f, 0.42f)
            PhotoStyle.LEICA -> Triple(0.52f, 0.50f, 0.47f)
            PhotoStyle.FUJI -> Triple(0.48f, 0.53f, 0.50f)
            PhotoStyle.HASSEL -> Triple(0.50f, 0.50f, 0.51f)
            PhotoStyle.CLEAR -> Triple(0.48f, 0.50f, 0.54f)
            PhotoStyle.ORIGINAL -> Triple(0.50f, 0.50f, 0.50f)
        }
        return ToneProfile(cdf, tint.first, tint.second, tint.third)
    }
}