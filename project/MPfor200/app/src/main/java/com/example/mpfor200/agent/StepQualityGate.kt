package com.example.mpfor200.agent

import com.example.mpfor200.imaging.ImageStats

internal data class StepQuality(val score: Int, val noise: Float) {
    val valid: Boolean get() = score in 0..100 && noise in 0f..1f

    companion object {
        fun from(stats: ImageStats?): StepQuality? {
            // UNKNOWN 的默认数值也能算出分数，不能把它当作有效评价。
            if (stats == null || stats.width < 2 || stats.height < 2 ||
                !stats.meanLuma.isFinite() || !stats.contrast.isFinite() ||
                !stats.sharpness.isFinite() || !stats.colorCast.isFinite()
            ) return null
            return StepQuality(stats.qualityScore, stats.noise).takeIf { it.valid }
        }
    }
}

internal enum class StepDecision { ACCEPT, RETRY, SCORE_DROP, NOISE_RISE, UNAVAILABLE }

/** 两次评价都以进入本步时的版本为基准。首次保留原有触发阈值，重试不得再降分。 */
internal fun decideImageStep(before: StepQuality?, candidate: StepQuality?, isRetry: Boolean): StepDecision {
    if (before?.valid != true || candidate?.valid != true) return StepDecision.UNAVAILABLE
    val noisy = candidate.noise > before.noise + 0.015f
    return when {
        !isRetry && (candidate.score < before.score - 4 || noisy) -> StepDecision.RETRY
        noisy -> StepDecision.NOISE_RISE
        isRetry && candidate.score < before.score -> StepDecision.SCORE_DROP
        else -> StepDecision.ACCEPT
    }
}
