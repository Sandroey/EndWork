package com.example.mpfor200.agent

import android.graphics.Bitmap
import com.example.mpfor200.imaging.ImageAnalyzer
import com.example.mpfor200.imaging.ImageStats
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * 在工作线程上评价并接管工具返回的新图。没有降幅策略的工具沿用单次分析。
 * 两次候选都由本函数管理，选定前不改动工作图，也不交给下一个工具。
 */
internal suspend fun applyImageStep(
    ctx: ToolContext,
    first: ToolOutcome.Success,
    retry: (suspend (ImageStats) -> ToolOutcome)? = null
): ToolOutcome {
    val previous = ctx.current
    val firstImage = requireNotNull(first.newImage)
    var retryImage: Bitmap? = null

    fun releaseUnused(image: Bitmap?) {
        if (image != null && image !== ctx.current && image !== ctx.original && !image.isRecycled) {
            image.recycle()
        }
    }

    suspend fun adopt(result: ToolOutcome.Success, stats: ImageStats): ToolOutcome.Success {
        currentCoroutineContext().ensureActive()
        ctx.current = requireNotNull(result.newImage)
        ctx.stats = stats
        releaseUnused(previous)
        return result
    }

    fun keep(reason: String) = ToolOutcome.Skip("已保留上一步 · $reason")

    fun evaluate(image: Bitmap): ImageStats? = try {
        ImageAnalyzer.analyze(image)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    try {
        if (retry == null) return adopt(first, ImageAnalyzer.analyze(firstImage))

        val previousStats = ctx.stats ?: return keep("处理前评价不可用")
        val firstStats = evaluate(firstImage) ?: return keep("首次评价失败")
        val before = StepQuality.from(previousStats)
        val initial = StepQuality.from(firstStats)
        when (decideImageStep(before, initial, isRetry = false)) {
            StepDecision.ACCEPT -> return adopt(first, firstStats)
            StepDecision.RETRY -> Unit
            else -> return keep("处理前或首次评价不可用")
        }

        // 只允许一次降幅。重试从 previous 开始，不使用首次劣化的图。
        releaseUnused(firstImage)
        currentCoroutineContext().ensureActive()
        val second = try {
            retry(previousStats)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return keep("降幅重试失败")
        }
        if (second !is ToolOutcome.Success) {
            return keep(if (second is ToolOutcome.Skip) "降幅重试已跳过" else "降幅重试失败")
        }
        val image = second.newImage ?: return keep("降幅重试未返回图像")
        retryImage = image
        if (image === previous || image === ctx.original || image === firstImage) {
            return keep("降幅重试未生成新版本")
        }
        val retryStats = evaluate(image) ?: return keep("降幅重试评价失败")
        val candidate = StepQuality.from(retryStats)
        val scores = "质量 ${previousStats.qualityScore} → ${firstStats.qualityScore} → ${retryStats.qualityScore}"
        return when (decideImageStep(before, candidate, isRetry = true)) {
            StepDecision.ACCEPT -> {
                val note = "${second.note}\n已采用降幅重试 · $scores".trim()
                adopt(second.copy(note = note), retryStats)
            }
            StepDecision.SCORE_DROP -> keep("重试仍低于处理前评分 · $scores")
            StepDecision.NOISE_RISE -> keep("重试噪声增加 · $scores")
            else -> keep("降幅重试评价不可用")
        }
    } finally {
        releaseUnused(firstImage)
        releaseUnused(retryImage)
    }
}
