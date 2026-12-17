package com.example.mpfor200.camera.pipeline

import android.graphics.Bitmap

/**
 * 夜景 ART 经典拍摄规划（兼容旧接口；完整长短曝光包围规划见 [NightExposurePlanner]）。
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
                ev100 < 0.5f -> 1.55f
                ev100 < 2.5f -> 1.32f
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
    val noiseSigma: Float,
    val shortFramesUsed: Int = 0,
    val longFramesUsed: Int = 0,
    val totalEffectiveExposure: Float = acceptedFrames.toFloat(),
    val maxRecoveredRadiance: Float = 1f
)

/**
 * 夜景 ART 流式线性光长短曝光累加引擎（升级版）。
 *
 * 底层由 [ExposureFusionSession] 驱动，兼具：
 *  1. **长短曝光协同（HDR+ Night Sight）**：短曝帧恢复灯牌/霓虹 `> 1.0` 真实高光，长曝帧按泊松 MLE 积聚暗部光子；
 *  2. **曝光无关 4-DOF 相似变换配准 + 3×3 局部块去鬼影**：取代旧版粗整像素平移，同时补偿手部微旋并过滤行人/车流鬼影；
 *  3. **低内存流式安全**：原地归一化 + ByteArray 感知量化参考亮度 + 1/4 尺度快导向滤波，全分辨率防 OOM；
 *  4. **夜景 ART 暗调美学**：Reinhard-Knee 柔和灯牌滚降 + 克制暖色白平衡（`WB_STRENGTH = 0.25`）+ 黑点保护（`BP_MAX = 0.004`）+ Starlet 分条带空洞小波抑噪。
 */
class NightStreamSession(
    val width: Int,
    val height: Int
) {
    companion object {
        const val MAX_USED = ExposureFusionSession.MAX_FRAMES
        const val KEY = ExposureFusionSession.NIGHT_KEY
        const val KNEE = ExposureFusionSession.NIGHT_KNEE
        const val KAPPA = ExposureFusionSession.NIGHT_KAPPA
        const val GRADE_CONTRAST = ExposureFusionSession.NIGHT_GRADE_CONTRAST
        const val WB_STRENGTH = ExposureFusionSession.NIGHT_WB_STRENGTH
        const val BP_MAX = ExposureFusionSession.NIGHT_BP_MAX

        fun srgbToLinear(c255: Int): Float = ExposureFusionSession.srgbToLinear(c255)

        fun linearToSrgb(lin: Float): Int = ExposureFusionSession.linearToSrgb(lin)
    }

    private val core = ExposureFusionSession(width, height)

    val acceptedCount: Int get() = core.acceptedCount

    /** 兼容入口：喂入同曝光单帧 */
    fun addFrame(pixels: IntArray): Boolean =
        core.addFrame(
            pixels = pixels,
            relativeExposure = 1.0f,
            role = ExposureFrameRole.ANCHOR_MID,
            calibrateExposureRatio = false
        )

    /** 长短曝光包围入口：喂入带真实曝光比 `relativeExposure` 与角色标记的帧 */
    fun addBracketFrame(
        pixels: IntArray,
        relativeExposure: Float,
        role: ExposureFrameRole,
        calibrateExposureRatio: Boolean = true
    ): Boolean = core.addFrame(
        pixels = pixels,
        relativeExposure = relativeExposure,
        role = role,
        calibrateExposureRatio = calibrateExposureRatio
    )

    /** 结束流式采集，执行夜景 ART 局部高光保护 + 克制暖色白平衡映射，输出 sRGB ARGB 像素 */
    fun finishPixels(boost: Float = 1.25f): Pair<IntArray, NightStreamStats> {
        val (out, s) = core.finishPixels(
            profile = RadianceToneProfile.NIGHT_ART,
            boost = boost,
            applyStarlet = true
        )
        return out to NightStreamStats(
            acceptedFrames = s.acceptedFrames,
            droppedFrames = s.droppedFrames,
            noiseSigma = s.noiseSigma,
            shortFramesUsed = s.shortFramesUsed,
            longFramesUsed = s.longFramesUsed,
            totalEffectiveExposure = s.totalEffectiveExposure,
            maxRecoveredRadiance = s.maxRecoveredRadiance
        )
    }

    fun finishBitmap(boost: Float = 1.25f): Pair<Bitmap, NightStreamStats> {
        val (px, stats) = finishPixels(boost)
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bmp.setPixels(px, 0, width, 0, 0, width, height)
        return bmp to stats
    }
}
