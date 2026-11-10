package com.example.mpfor200.imaging

import android.graphics.Bitmap
import com.example.mpfor200.server.ApiClient

/**
 * 图像处理门面 —— 把"分析 → 决策 → 处理 → 评估"串成一次调用。
 *
 * Agent 的每一项图像工具最终都调用这里，保证：
 *   · 决策参数可记录（plan.toMap()）
 *   · 前后指标可对比（delta）
 *   · 每一步可解释（reasons + onStep）
 *
 * 注意：这是同步的纯计算，调用方必须放到 Dispatchers.Default/IO 上执行。
 */
object ImagePipeline {

    data class Result(
        val output: Bitmap,
        val statsBefore: ImageStats,
        val statsAfter: ImageStats,
        val plan: AutoEnhancer.Plan,
        val delta: ImageQuality.Delta,
        val elapsedMs: Long,
        val steps: List<String>
    )

    /**
     * 自适应增强（不含超分）。
     * @param preferredStyle 手动指定风格；null 表示让算法自己挑
     * @param maxEdge 处理前的降采样长边，控制内存与耗时
     */
    fun autoEnhance(
        source: Bitmap,
        preferredStyle: PhotoStyle? = null,
        maxEdge: Int = 2560,
        onStep: ((String) -> Unit)? = null
    ): Result {
        val started = System.currentTimeMillis()
        val steps = mutableListOf<String>()

        onStep?.invoke("分析画面")
        val statsBefore = ImageAnalyzer.analyze(source)
        steps += "分析：${statsBefore.diagnosis}"

        onStep?.invoke("生成处理方案")
        val plan = AutoEnhancer.recommend(statsBefore, preferredStyle)
        steps += plan.reasons

        val output = AutoEnhancer.apply(source, plan, maxEdge) { label ->
            steps += label
            onStep?.invoke(label)
        }

        onStep?.invoke("评估结果")
        val statsAfter = ImageAnalyzer.analyze(output)
        val delta = ImageQuality.compare(source, output, statsBefore, statsAfter)
        val elapsed = System.currentTimeMillis() - started

        return Result(output, statsBefore, statsAfter, plan, delta, elapsed, steps)
    }

    /** 只套风格滤镜（用户手动选了滤镜时走这条快路） */
    fun applyStyle(
        source: Bitmap,
        style: PhotoStyle,
        strength: Float = style.defaultStrength
    ): Result {
        val started = System.currentTimeMillis()
        val statsBefore = ImageAnalyzer.analyze(source)
        val output = FilterProcessor.apply(source, style, strength)
        val statsAfter = ImageAnalyzer.analyze(output)
        return Result(
            output = output,
            statsBefore = statsBefore,
            statsAfter = statsAfter,
            plan = AutoEnhancer.Plan(style = style, styleStrength = strength),
            delta = ImageQuality.compare(source, output, statsBefore, statsAfter),
            elapsedMs = System.currentTimeMillis() - started,
            steps = listOf("套用风格「${style.label}」")
        )
    }

    /**
     * 风格参考：把出片调子对齐到一张参考图。
     * @param reference 参考图（会先缩到 320 长边，只用于统计）
     */
    fun matchStyle(
        source: Bitmap,
        reference: Bitmap,
        strength: Float = 0.7f,
        maxEdge: Int = 2560
    ): Result {
        val started = System.currentTimeMillis()
        val working = downscale(source, maxEdge)
        val refSmall = downscale(reference, 320)

        val w = working.width
        val h = working.height
        val pixels = IntArray(w * h)
        working.getPixels(pixels, 0, w, 0, 0, w, h)

        val refPixels = IntArray(refSmall.width * refSmall.height)
        refSmall.getPixels(refPixels, 0, refSmall.width, 0, 0, refSmall.width, refSmall.height)

        val statsBefore = ImageAnalyzer.analyze(source)
        val profile = HistogramMatcher.profile(refPixels)
        HistogramMatcher.match(pixels, profile, strength)
        working.setPixels(pixels, 0, w, 0, 0, w, h)

        val afterProfile = HistogramMatcher.profile(pixels)
        val statsAfter = ImageAnalyzer.analyze(working)
        val distance = afterProfile.distanceTo(profile)
        if (refSmall !== reference) refSmall.recycle()

        return Result(
            output = working,
            statsBefore = statsBefore,
            statsAfter = statsAfter,
            plan = AutoEnhancer.Plan(style = PhotoStyle.CLEAR, styleStrength = 0f),
            delta = ImageQuality.compare(source, working, statsBefore, statsAfter),
            elapsedMs = System.currentTimeMillis() - started,
            steps = listOf("直方图匹配完成，剩余影调距离 ${"%.4f".format(java.util.Locale.US, distance)}")
        )
    }

    /** 内置风格的影调匹配（不需要用户提供参考图） */
    fun matchBuiltinStyle(
        source: Bitmap,
        style: PhotoStyle,
        strength: Float = 0.6f,
        maxEdge: Int = 2560
    ): Result {
        val started = System.currentTimeMillis()
        val working = downscale(source, maxEdge)
        val w = working.width
        val h = working.height
        val pixels = IntArray(w * h)
        working.getPixels(pixels, 0, w, 0, 0, w, h)

        val statsBefore = ImageAnalyzer.analyze(source)
        val profile = HistogramMatcher.profileOfBuiltin(style)
        HistogramMatcher.match(pixels, profile, strength)
        working.setPixels(pixels, 0, w, 0, 0, w, h)

        val statsAfter = ImageAnalyzer.analyze(working)
        return Result(
            output = working,
            statsBefore = statsBefore,
            statsAfter = statsAfter,
            plan = AutoEnhancer.Plan(style = style, styleStrength = strength),
            delta = ImageQuality.compare(source, working, statsBefore, statsAfter),
            elapsedMs = System.currentTimeMillis() - started,
            steps = listOf("按「${style.label}」影调做 CDF 匹配")
        )
    }

    /** 2× 超分 */
    fun upscale(source: Bitmap, scale: Int = 2, onProgress: ((Float) -> Unit)? = null): Result {
        val started = System.currentTimeMillis()
        val statsBefore = ImageAnalyzer.analyze(source)
        val output = Upscaler.upscaleSuper(source, scale, onProgress = onProgress)
        val statsAfter = ImageAnalyzer.analyze(output)
        return Result(
            output = output,
            statsBefore = statsBefore,
            statsAfter = statsAfter,
            plan = AutoEnhancer.Plan(style = PhotoStyle.CLEAR, styleStrength = 0f),
            delta = ImageQuality.compare(source, output, statsBefore, statsAfter),
            elapsedMs = System.currentTimeMillis() - started,
            steps = listOf("超分 ${source.width}×${source.height} → ${output.width}×${output.height}")
        )
    }

    private fun downscale(bitmap: Bitmap, maxEdge: Int): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= maxEdge) return bitmap.copy(Bitmap.Config.ARGB_8888, true)
        val scale = maxEdge.toFloat() / longest
        val scaled = Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * scale).toInt().coerceAtLeast(1),
            (bitmap.height * scale).toInt().coerceAtLeast(1),
            true
        )
        return scaled.copy(Bitmap.Config.ARGB_8888, true).also {
            if (it !== scaled) scaled.recycle()
        }
    }

    /** 把后端返回的相对地址补全，避免各处重复写 */
    fun resolve(url: String?): String = ApiClient.resolveImageUrl(url)
}