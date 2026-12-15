package com.example.mpfor200.imaging

import com.example.mpfor200.imaging.pose.BodyPose
import com.example.mpfor200.imaging.pose.PoseAdvice
import com.example.mpfor200.imaging.pose.PoseRecommender
import com.example.mpfor200.imaging.pose.SceneRegistration
import com.example.mpfor200.imaging.pose.SceneTransform
import kotlin.math.abs

/** 人像只发布动作和场景坐标。不会产生取景框、双圈目标或变焦指令。 */
internal class PortraitGuide(private var allowCloud: Boolean) {
    private val stable = ComposeSession(framesToLock = 5)
    private var fixed: PoseAdvice? = null
    private var scene: SceneRegistration? = null
    private var reviewing: PreviewReview? = null
    private var started = 0L
    private var flatFrames = 0
    private var firstStable: FloatArray? = null

    fun analyze(
        pixels: IntArray, luma: FloatArray, w: Int, h: Int, now: Long,
        stability: Float, faces: PortraitTarget?, body: BodyPose?, relativeZoom: Float
    ): GuideState {
        val people = faces?.takeIf { it.count > 1 } ?: body?.target ?: faces
        val detail = hasContrast(luma, w)
        val report = CompositionReport(
            score = 0, tiltDegrees = 0f, subjectX = people?.eyesX ?: 0.5f, subjectY = people?.eyesY ?: 0.5f,
            subjectCoverage = 0f, edgeCutRatio = 0f, balanceDelta = 0f, rules = emptyList(), diagnosis = "",
            suggestedCrop = null, width = w, height = h, stability = stability, hasDetail = detail, portrait = people
        )
        fun state(stage: GuideStage, pose: PoseAdvice? = fixed, transform: SceneTransform? = null) =
            GuideState(stage, report, reviewing, frameTime = now, recommendation = pose, body = body, scene = transform)

        val hasLocation = fixed?.let { it.anchor != null || it.ground != null } == true
        // 无法确认空景地面时，允许等真人入镜后用本地骨骼确定一次位置。
        // 只要有有效位置，人物走动、出画、再入画都不能重新选位。
        if (fixed != null && !hasLocation && people?.count != 1) {
            return state(if (detail) GuideStage.PLACING else GuideStage.LOW_DETAIL)
        }
        if (scene == null && reviewing == null) {
            flatFrames = if (detail) 0 else flatFrames + 1
            if (flatFrames >= 5 && fixed == null) {
                val sample = PoseRecommender.shortlist(report.copy(portrait = null), pixels, null).choose(null)
                return state(GuideStage.LOW_DETAIL, sample)
            }
            // 累积位移检查防止缓慢扫动时，逐帧差很小却过早锁定。
            val first = firstStable
            if (!detail || stability < 0.62f || first == null || first.size != luma.size ||
                difference(first, luma) > 0.055f) {
                firstStable = if (detail) luma else null
                stable.reset()
            }
            if (!stable.onReport(report)) return state(if (detail) GuideStage.SCANNING else GuideStage.LOW_DETAIL)
            firstStable = null
            val review = PreviewReview(report, pixels, PoseRecommender.shortlist(report, pixels, body))
            scene = SceneRegistration(w, h).also { it.lock(luma, people) }
            if (allowCloud) {
                allowCloud = false
                reviewing = review
                started = now
                return state(GuideStage.REVIEWING)
            }
            fixed = review.candidates!!.choose(null)
        }

        val transform = if (detail && scene?.matchesSize(w, h) == true)
            scene?.track(luma, people, relativeZoom) else null
        reviewing?.let { review ->
            val response = review.result
            if (response == null && now - started < 4000L) return state(GuideStage.REVIEWING)
            fixed = review.candidates!!.choose(response?.pose)
            reviewing = null
        }
        val advice = checkNotNull(fixed)
        if (advice.anchor == null && advice.ground == null) {
            scene = null
            stable.reset()
            return state(GuideStage.PLACING)
        }
        if (transform == null) {
            return state(GuideStage.LOST, advice.copy(anchor = null, ground = null))
        }
        return state(GuideStage.PLACING, advice, transform)
    }

    private fun hasContrast(light: FloatArray, width: Int): Boolean {
        var edges = 0
        for (i in width + 1 until light.size step 2) {
            if (i % width != 0 && (abs(light[i] - light[i - width]) > 0.045f ||
                    abs(light[i] - light[i - 1]) > 0.045f) && ++edges >= 20) return true
        }
        return false
    }

    private fun difference(a: FloatArray, b: FloatArray): Float {
        var delta = 0f
        for (i in a.indices step 4) delta += abs(a[i] - b[i])
        return delta * 4 / a.size
    }
}
