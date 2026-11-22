package com.example.mpfor200.imaging

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.ln

/**
 * 自动增强决策层 —— "智能处理"的大脑。
 *
 * 输入一张图的分析结果，输出一组**针对这张图**的参数；再把这些参数落到像素上。
 * 这是与"套一个固定滤镜"的本质区别：
 *
 *   固定滤镜：任何图 → 同一组矩阵        （夜片可能更暗，雪景一定过曝）
 *   本实现：  分析 → 决策 → 自适应参数    （夜片提亮降噪，雪景压曝光）
 *
 * [recommend] 是纯函数，可以在单元测试里用构造出来的 ImageStats 验证策略正确性，
 * 不需要真机。
 */
object AutoEnhancer {

    /** 决策产物：一组可解释、可记录、可回放的参数 */
    data class Plan(
        val gamma: Float = 1f,
        val brightness: Float = 1f,
        val contrast: Float = 0f,
        val saturation: Float = 1f,
        val wbGainR: Float = 1f,
        val wbGainG: Float = 1f,
        val wbGainB: Float = 1f,
        val autoLevels: Boolean = false,
        val autoLevelsStrength: Float = 0.8f,
        /** 自动色阶的拉伸区间（来自分析结果），apply 时使用 */
        val levelLo: Float = 0f,
        val levelHi: Float = 1f,
        val claheStrength: Float = 0f,
        val denoiseLevel: Int = 0,
        val sharpenAmount: Float = 0f,
        val vignette: Float = 0f,
        val style: PhotoStyle = PhotoStyle.CLEAR,
        val styleStrength: Float = 0.85f,
        /** 每一步为什么这么做 —— 直接显示在 Agent 时间线上，也是论文的"可解释性"证据 */
        val reasons: List<String> = emptyList()
    ) {
        fun toMap(): Map<String, Any> = mapOf(
            "gamma" to gamma.toDouble(),
            "brightness" to brightness.toDouble(),
            "contrast" to contrast.toDouble(),
            "saturation" to saturation.toDouble(),
            "denoise" to denoiseLevel,
            "sharpen" to sharpenAmount.toDouble(),
            "clahe" to claheStrength.toDouble(),
            "style" to style.label,
            "styleStrength" to styleStrength.toDouble()
        )
    }

    // ==================== 决策 ====================

    /**
     * 根据图像统计量生成处理方案。
     * @param preferredStyle 用户手动指定的风格；传 null 则由算法根据画面特征推荐
     */
    fun recommend(stats: ImageStats, preferredStyle: PhotoStyle? = null): Plan {
        val reasons = mutableListOf<String>()

        // ---- 1. 曝光：把平均亮度拉到 0.45 附近 ----
        val targetLuma = 0.45f
        var gamma = 1f
        if (stats.meanLuma in 0.05f..0.95f) {
            val raw = (ln(targetLuma.toDouble()) / ln(stats.meanLuma.toDouble())).toFloat()
            gamma = raw.coerceIn(0.72f, 1.45f)
        }
        if (abs(gamma - 1f) > 0.04f) {
            val dir = if (gamma < 1f) "提亮" else "压暗"
            reasons += "$dir：平均亮度 ${fmt(stats.meanLuma)} → 目标 ${fmt(targetLuma)}（γ=${fmt(gamma)}）"
        } else {
            gamma = 1f
        }

        // ---- 2. 自动色阶：动态范围不足时拉伸 ----
        val dynamicRange = stats.p98 - stats.p2
        val autoLevels = dynamicRange < 0.78f
        if (autoLevels) {
            reasons += "拉伸色阶：动态范围 ${fmt(dynamicRange)} 偏窄，${fmt(stats.p2)}~${fmt(stats.p98)} 拉满"
        }

        // ---- 3. 白平衡：色偏超过阈值才动 ----
        var wbR = 1f
        var wbG = 1f
        var wbB = 1f
        if (stats.isColorCast) {
            wbR = stats.wbGainR
            wbG = stats.wbGainG
            wbB = stats.wbGainB
            reasons += "校准白平衡：色偏 ${fmt(stats.colorCast)}（R/G/B = ${fmt(stats.meanR)}/${fmt(stats.meanG)}/${fmt(stats.meanB)}）"
        }

        // ---- 4. 对比度：平了要加，过爆要收 ----
        val contrast = when {
            stats.isFlat -> 0.30f
            stats.contrast > 0.30f -> -0.12f
            else -> 0.06f
        }
        if (stats.isFlat) reasons += "增加反差：对比度 ${fmt(stats.contrast)} 偏低"
        if (stats.contrast > 0.30f) reasons += "收敛反差：对比度 ${fmt(stats.contrast)} 偏高，高光易溢出"

        // ---- 5. 局部对比度 CLAHE：大光比才开 ----
        val clahe = when {
            stats.isHighContrast && stats.isLowLight -> 0.62f
            stats.isHighContrast -> 0.45f
            stats.isLowLight -> 0.35f
            stats.isFlat -> 0.30f
            else -> 0.18f
        }
        if (clahe >= 0.35f) reasons += "局部对比度 CLAHE ${fmt(clahe)}：拉开暗部层次"

        // ---- 6. 降噪：噪声高才降，降完才敢锐化 ----
        val denoise = when {
            stats.noise > 0.055f -> 3
            stats.noise > 0.038f -> 2
            stats.noise > 0.025f -> 1
            else -> 0
        }
        if (denoise > 0) {
            reasons += "降噪等级 $denoise：噪声 ${fmt(stats.noise)}"
        }

        // ---- 7. 锐化：细节软的才锐，噪点多时减弱（避免放大噪点） ----
        var sharpen = when {
            stats.sharpness < 60f -> 0.95f
            stats.sharpness < 110f -> 0.70f
            stats.sharpness < 180f -> 0.40f
            else -> 0.18f
        }
        if (denoise >= 2) sharpen *= 0.65f
        if (sharpen >= 0.35f) {
            reasons += "USM 锐化 ${fmt(sharpen)}：清晰度 ${stats.sharpness.toInt()} 偏低"
        }

        // ---- 8. 风格：用户指定优先，否则按画面特征推荐 ----
        val style = preferredStyle ?: suggestStyle(stats)
        if (preferredStyle == null) {
            reasons += "推荐风格「${style.label}」：${style.desc}"
        }

        // ---- 9. 暗角：只有需要氛围感的风格才加 ----
        val vignette = when (style) {
            PhotoStyle.CINEMA, PhotoStyle.DARK -> 0.28f
            PhotoStyle.FILM, PhotoStyle.LEICA -> 0.18f
            else -> 0f
        }

        // ---- 10. 饱和度补偿：胶片/暗调本身去色，稍微补一点 ----
        val saturation = when (style) {
            PhotoStyle.DARK -> 1.12f
            PhotoStyle.FILM -> 1.10f
            PhotoStyle.CLEAR -> 1.05f
            PhotoStyle.HASSEL -> 1.04f
            else -> 1f
        }

        return Plan(
            gamma = gamma,
            brightness = 1f,
            contrast = contrast,
            saturation = saturation,
            wbGainR = wbR,
            wbGainG = wbG,
            wbGainB = wbB,
            autoLevels = autoLevels,
            autoLevelsStrength = if (dynamicRange < 0.5f) 0.95f else 0.75f,
            levelLo = stats.p2,
            levelHi = stats.p98,
            claheStrength = clahe,
            denoiseLevel = denoise,
            sharpenAmount = sharpen,
            vignette = vignette,
            style = style,
            styleStrength = style.defaultStrength,
            reasons = reasons
        )
    }

    /** 按画面特征推荐风格 —— 不在"分析结果"里用的规则都算不上智能 */
    fun suggestStyle(stats: ImageStats): PhotoStyle = when {
        stats.isLowLight && stats.isNoisy -> PhotoStyle.DARK
        stats.isLowLight -> PhotoStyle.CINEMA
        stats.isOverexposed -> PhotoStyle.JAPANESE
        stats.isFlat -> PhotoStyle.CLEAR
        stats.isColorCast && stats.meanG > stats.meanR && stats.meanG > stats.meanB -> PhotoStyle.FUJI
        stats.meanR > stats.meanB + 0.06f -> PhotoStyle.FILM
        stats.isHighContrast -> PhotoStyle.LEICA
        stats.qualityScore >= 78 -> PhotoStyle.HASSEL
        else -> PhotoStyle.CLEAR
    }

    // ==================== 执行 ====================

    /**
     * 把方案落到像素上。
     * @param maxEdge 处理前先降采样到这个长边，控制内存峰值与耗时
     * @param onStep  每完成一步回调，供 Agent 时间线展示
     */
    fun apply(
        bitmap: Bitmap,
        plan: Plan,
        maxEdge: Int = 2560,
        onStep: ((String) -> Unit)? = null
    ): Bitmap {
        val working = downscaleIfNeeded(bitmap, maxEdge)
        val w = working.width
        val h = working.height
        val pixels = IntArray(w * h)
        working.getPixels(pixels, 0, w, 0, 0, w, h)

        if (plan.autoLevels) {
            onStep?.invoke("自动色阶")
            ToneOps.autoLevels(pixels, plan.levelLo, plan.levelHi, plan.autoLevelsStrength)
        }
        if (plan.wbGainR != 1f || plan.wbGainG != 1f || plan.wbGainB != 1f) {
            onStep?.invoke("白平衡")
            ToneOps.whiteBalance(pixels, plan.wbGainR, plan.wbGainG, plan.wbGainB, 0.75f)
        }
        if (abs(plan.gamma - 1f) > 0.02f || abs(plan.brightness - 1f) > 0.02f) {
            onStep?.invoke("曝光校正")
            ToneOps.adjustExposure(pixels, plan.gamma, plan.brightness)
        }
        if (abs(plan.contrast) > 0.01f) {
            onStep?.invoke("反差曲线")
            ToneOps.contrastCurve(pixels, plan.contrast, 0.9f)
        }
        if (plan.claheStrength > 0.01f) {
            onStep?.invoke("局部对比度")
            ToneOps.clahe(pixels, w, h, 8, 2.2f, plan.claheStrength)
        }
        if (plan.denoiseLevel > 0) {
            onStep?.invoke("降噪")
            ToneOps.denoise(pixels, w, h, plan.denoiseLevel)
        }
        if (plan.sharpenAmount > 0.01f) {
            onStep?.invoke("锐化")
            ToneOps.unsharpMask(pixels, w, h, 2, plan.sharpenAmount, 0.01f)
        }
        if (abs(plan.saturation - 1f) > 0.01f) {
            onStep?.invoke("饱和度补偿")
            ToneOps.saturation(pixels, plan.saturation)
        }

        working.setPixels(pixels, 0, w, 0, 0, w, h)

        // 滤镜与暗角放在最后：滤镜本身是调色，暗角是氛围
        var result = FilterProcessor.apply(working, plan.style, plan.styleStrength)
        if (result !== working) working.recycle()

        if (plan.vignette > 0.01f) {
            onStep?.invoke("添加暗角")
            val vignetted = drawVignette(result, plan.vignette)
            if (vignetted !== result) result.recycle()
            result = vignetted
        }
        return result
    }

    /** 真暗角：径向衰减 */
    fun drawVignette(src: Bitmap, strength: Float): Bitmap {
        val w = src.width
        val h = src.height
        if (w < 4 || h < 4) return src
        val out = src.copy(Bitmap.Config.ARGB_8888, true)
        val pixels = IntArray(w * h)
        out.getPixels(pixels, 0, w, 0, 0, w, h)
        ToneOps.vignette(pixels, w, h, strength, 0.55f)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out
    }

    private fun downscaleIfNeeded(bitmap: Bitmap, maxEdge: Int): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= maxEdge) return bitmap.copy(Bitmap.Config.ARGB_8888, true)
        val scale = maxEdge.toFloat() / longest
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * scale).toInt().coerceAtLeast(1),
            (bitmap.height * scale).toInt().coerceAtLeast(1),
            true
        ).copy(Bitmap.Config.ARGB_8888, true)
    }

    private fun fmt(v: Float): String = String.format(java.util.Locale.US, "%.2f", v)

    /**
     * 按"目标平均亮度"反解 gamma：out = in ^ gamma。
     * gamma < 1 提亮，> 1 压暗。meanLuma 太极端时给边界值，避免出现整片死黑/死白。
     */
    fun gammaForLuma(meanLuma: Float, target: Float = 0.45f): Float {
        val m = meanLuma.coerceIn(0.06f, 0.94f)
        val t = target.coerceIn(0.2f, 0.7f)
        val raw = ln(t.toDouble()) / ln(m.toDouble())
        return raw.toFloat().coerceIn(0.72f, 1.45f)
    }
}