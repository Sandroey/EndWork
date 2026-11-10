package com.example.mpfor200.imaging

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 一张图的客观指标。
 *
 * 这是把"智能处理"从口号变成工程的关键：先量化，再决策，最后用同一套指标
 * 验证处理效果。答辩时的"处理前后对比表"就是把这些数字并排放出来。
 *
 * 所有取值都归一化到 0..1（sharpness 除外，它是 Laplacian 方差）。
 */
data class ImageStats(
    /** 平均亮度 0..1（线性化后的 RGB ≈ 0.299R+0.587G+0.114B） */
    val meanLuma: Float,
    /** 亮度标准差，反映对比度 */
    val contrast: Float,
    /** 亮度直方图的 2% / 98% 分位 —— 自动色阶的拉伸区间 */
    val p2: Float,
    val p98: Float,
    val meanR: Float,
    val meanG: Float,
    val meanB: Float,
    /** 清晰度：Laplacian 方差，越大越锐 */
    val sharpness: Float,
    /** 噪声水平 0..1（平坦区域高频残差的稳健估计） */
    val noise: Float,
    val width: Int,
    val height: Int
) {
    /** 色偏强度：三通道均值的标准差，越大越偏色 */
    val colorCast: Float
        get() {
            val m = (meanR + meanG + meanB) / 3f
            return sqrt(
                ((meanR - m) * (meanR - m) +
                        (meanG - m) * (meanG - m) +
                        (meanB - m) * (meanB - m)) / 3f
            )
        }

    /** 灰度世界白平衡增益 */
    val wbGainR: Float get() = safeRatio((meanR + meanG + meanB) / 3f, meanR)
    val wbGainG: Float get() = safeRatio((meanR + meanG + meanB) / 3f, meanG)
    val wbGainB: Float get() = safeRatio((meanR + meanG + meanB) / 3f, meanB)

    val isLowLight: Boolean get() = meanLuma < 0.32f
    val isOverexposed: Boolean get() = meanLuma > 0.72f
    val isFlat: Boolean get() = contrast < 0.10f
    val isHighContrast: Boolean get() = contrast > 0.26f
    val isNoisy: Boolean get() = noise > 0.055f
    val isSoft: Boolean get() = sharpness < 90f
    val isColorCast: Boolean get() = colorCast > 0.035f

    /** 综合质量分 0..100，用于 Agent 处理前后的效果对比 */
    val qualityScore: Int
        get() {
            // 曝光：越靠近 0.45 越好
            val exposure = 1f - (abs(meanLuma - 0.45f) / 0.55f).coerceIn(0f, 1f)
            // 对比度：0.18 左右最舒服
            val cont = 1f - (abs(contrast - 0.20f) / 0.25f).coerceIn(0f, 1f)
            // 清晰度：120 以上算好
            val sharp = (sharpness / 220f).coerceIn(0f, 1f)
            // 噪声：越小越好
            val clean = 1f - (noise / 0.10f).coerceIn(0f, 1f)
            // 色偏：越小越好
            val neutral = 1f - (colorCast / 0.08f).coerceIn(0f, 1f)
            val score = exposure * 0.28f + cont * 0.22f + sharp * 0.18f +
                    clean * 0.16f + neutral * 0.16f
            return (score * 100f).toInt().coerceIn(0, 100)
        }

    /** 一条中文诊断，直接显示在 Agent 时间线上 */
    val diagnosis: String
        get() {
            val items = mutableListOf<String>()
            when {
                isLowLight -> items += "画面偏暗"
                isOverexposed -> items += "画面偏亮"
            }
            if (isFlat) items += "反差不足"
            if (isHighContrast) items += "反差过大"
            if (isNoisy) items += "噪点明显"
            if (isSoft) items += "细节偏软"
            if (isColorCast) {
                val dominant = when {
                    meanR > meanG && meanR > meanB -> "偏暖"
                    meanB > meanR && meanB > meanG -> "偏冷"
                    meanG > meanR && meanG > meanB -> "偏绿"
                    else -> "偏色"
                }
                items += dominant
            }
            return if (items.isEmpty()) "曝光与色彩正常" else items.joinToString(" · ")
        }

    /** 传给后端 /plan 的结构化数据 */
    fun toMap(): Map<String, Any> = mapOf(
        "meanLuma" to round3(meanLuma),
        "contrast" to round3(contrast),
        "p2" to round3(p2),
        "p98" to round3(p98),
        "meanR" to round3(meanR),
        "meanG" to round3(meanG),
        "meanB" to round3(meanB),
        "sharpness" to sharpness.toInt(),
        "noise" to round3(noise),
        "colorCast" to round3(colorCast),
        "quality" to qualityScore,
        "width" to width,
        "height" to height
    )

    private fun round3(v: Float): Double = (Math.round(v * 1000.0) / 1000.0)

    private fun safeRatio(target: Float, channel: Float): Float =
        if (channel <= 0.001f) 1f else (target / channel).coerceIn(0.6f, 1.7f)

    companion object {
        val UNKNOWN = ImageStats(
            meanLuma = 0.5f, contrast = 0.15f, p2 = 0.05f, p98 = 0.95f,
            meanR = 0.5f, meanG = 0.5f, meanB = 0.5f,
            sharpness = 100f, noise = 0.02f, width = 0, height = 0
        )
    }
}