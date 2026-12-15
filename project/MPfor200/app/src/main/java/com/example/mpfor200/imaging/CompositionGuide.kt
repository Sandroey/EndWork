package com.example.mpfor200.imaging

import com.example.mpfor200.imaging.pose.BodyPose
import com.example.mpfor200.imaging.pose.PoseAdvice
import com.example.mpfor200.imaging.pose.SceneTransform
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

internal enum class GuideStage {
    SCANNING, LOW_DETAIL, REVIEWING, PLACING, TRACKING, LOST, ALIGNED, ZOOMING, READY, UNAVAILABLE
}

internal data class GuideState(
    val stage: GuideStage = GuideStage.SCANNING,
    val report: CompositionReport? = null,
    val review: PreviewReview? = null,
    val plan: FramingPlan? = null,
    val marker: Pair<Float, Float>? = null,
    val frameTime: Long = 0L,
    val people: PortraitTarget? = report?.portrait,
    val recommendation: PoseAdvice? = null,
    val body: BodyPose? = null,
    val scene: SceneTransform? = null
) {
    val aligned get() = stage == GuideStage.ALIGNED || stage == GuideStage.ZOOMING

    fun direction(): String {
        val (x, y) = marker ?: return "移动手机，让两个圈重合"
        val dx = x - 0.5f
        val dy = y - 0.5f
        val horizontal = when {
            dx < -0.018f -> "左"
            dx > 0.018f -> "右"
            else -> ""
        }
        val vertical = when {
            dy < -0.014f -> "上"
            dy > 0.014f -> "下"
            else -> ""
        }
        return if (horizontal.isEmpty() && vertical.isEmpty()) "微调手机，让两个圈重合"
        else "手机向${horizontal}${vertical}移，让两个圈重合"
    }

    /** 未对齐时快门只保留用户手选视野。对齐后仅补齐硬件尚未完成的倍率。 */
    fun captureZoom(digitalZoom: Float, hardwareZoom: Float): Float {
        val choice = plan ?: return digitalZoom
        if (!aligned && stage != GuideStage.READY) return digitalZoom
        return maxOf(digitalZoom, choice.targetZoom / hardwareZoom)
    }
}

/** 仅由 CameraX 单线程分析器使用。两种模式只共享预览亮度和稳定性估计。 */
internal class CompositionGuide(
    private val baseZoom: Float,
    private val maxZoom: Float,
    portrait: Boolean,
    private var allowCloud: Boolean
) {
    private val session = ComposeSession(framesToLock = 4)
    private val tracker = SubjectTracker()
    private var previous: FloatArray? = null
    private var motion = 0f
    private var referenceGrid: FloatArray? = null
    private val portraitGuide = if (portrait) PortraitGuide(allowCloud) else null
    private var pending: PreviewReview? = null
    private var requestedAt = 0L
    private var plan: FramingPlan? = null
    private var hits = 0
    private var misses = 0
    private var differentFrames = 0
    private var lastReport: CompositionReport? = null
    private var lastTime = 0L

    fun analyze(
        pixels: IntArray, w: Int, h: Int, now: Long, faces: PortraitTarget? = null, body: BodyPose? = null,
        previewZoom: Float = baseZoom
    ): GuideState {
        if (lastReport?.let { it.width != w || it.height != h || now - lastTime > 900L } == true) {
            clearLock()
            lastReport = null
            previous = null
        }
        lastTime = now
        val luma = FloatArray(w * h) { i ->
            val c = pixels[i]
            (0.299f * ((c ushr 16) and 255) + 0.587f * ((c ushr 8) and 255) + 0.114f * (c and 255)) / 255f
        }
        val grid = sample(luma, w, h)
        val diff = previous?.let { difference(grid, it) }
        motion = if (diff == null) 0.05f else maxOf(diff, motion * 0.6f + diff * 0.4f)
        previous = grid
        val stability = (1f - motion / 0.085f).coerceIn(0f, 1f)
        if (portraitGuide != null) {
            val state = portraitGuide.analyze(pixels, luma, w, h, now, stability, faces, body, previewZoom / baseZoom)
            lastReport = state.report
            return state
        }
        val raw = CompositionAnalyzer.analyze(pixels, w, h, seekDetail = !session.locked)
        val report = smooth(raw).copy(stability = stability)
        lastReport = report
        fun state(stage: GuideStage, marker: Pair<Float, Float>? = null) =
            GuideState(stage, report, pending, plan, marker, now)

        fun missing(): GuideState {
            hits = 0
            if (++misses < 9) return state(GuideStage.LOST)
            clearLock()
            return state(if (raw.hasDetail) GuideStage.SCANNING else GuideStage.LOW_DETAIL)
        }
        var delta: Pair<Float, Float>? = 0f to 0f
        if (session.locked) {
            delta = when {
                !raw.hasDetail -> null
                tracker.initialized -> tracker.track(luma, w, h)
                else -> 0f to 0f
            }
            // 只在缺少可靠锚点时用全图变化判定切景，手持平移不会丢掉待返回的云端方案。
            val changed = !raw.hasDetail || ((delta == null || !tracker.initialized) &&
                difference(grid, checkNotNull(referenceGrid)) > 0.12f)
            differentFrames = if (changed) differentFrames + 1 else 0
            if ((differentFrames >= 3 && pending != null) || differentFrames >= 6) {
                clearLock()
                return state(if (raw.hasDetail) GuideStage.SCANNING else GuideStage.LOW_DETAIL)
            }
            if (changed || delta == null) return missing()
        }
        misses = 0
        if (!session.locked) {
            if (!session.onReport(report)) {
                return state(if (raw.hasDetail) GuideStage.SCANNING else GuideStage.LOW_DETAIL)
            }
            val locked = report.copy(framing = session.framing)
            referenceGrid = grid
            tracker.lock(luma, locked)
            val review = PreviewReview(locked, pixels)
            if (allowCloud) {
                pending = review
                requestedAt = now
                allowCloud = false
                return state(GuideStage.REVIEWING)
            }
            plan = FramingPlan.choose(locked, baseZoom, maxZoom)
        }
        pending?.let { review ->
            val response = review.result
            if (response == null && now - requestedAt < 4000L) return state(GuideStage.REVIEWING)
            pending = null
            plan = FramingPlan.choose(review.report, baseZoom, maxZoom, response)
        }

        val choice = checkNotNull(plan)
        val (dx, dy) = checkNotNull(delta)
        val x = choice.crop.centerX + dx
        val y = choice.crop.centerY + dy
        val distance = hypot((x - 0.5f) * w, (y - 0.5f) * h) / min(w, h)
        // 对齐前没有计时放行或立即变焦。退出阈值略大，避免手持轻抖反复拆掉双圈。
        val tolerance = if (hits >= 4) 0.028f else 0.018f
        hits = if (distance <= tolerance && report.stability >= 0.5f) min(4, hits + 1) else 0
        return state(if (hits >= 4) GuideStage.ALIGNED else GuideStage.TRACKING,
            x.coerceIn(0.04f, 0.96f) to y.coerceIn(0.04f, 0.96f))
    }

    private fun clearLock() {
        session.reset()
        tracker.reset()
        plan = null
        referenceGrid = null
        pending = null
        hits = 0
        misses = 0
        differentFrames = 0
    }

    private fun smooth(raw: CompositionReport): CompositionReport {
        val prev = lastReport ?: return raw
        if (!raw.hasDetail || !prev.hasDetail || motion > 0.08f) return raw
        val consistent = abs(prev.horizonY - raw.horizonY) < 0.06f
        val tilt = if (consistent) prev.tiltDegrees * 0.65f + raw.tiltDegrees * 0.35f else 0f
        return raw.copy(
            score = (prev.score * 0.75f + raw.score * 0.25f).roundToInt(),
            tiltDegrees = tilt,
            horizonY = if (consistent) prev.horizonY * 0.7f + raw.horizonY * 0.3f else raw.horizonY
        )
    }

    /** 分块平均避免隔行采样遇到条纹时漏检。曝光的小幅整体漂移只计入四分之一。 */
    private fun sample(luma: FloatArray, w: Int, h: Int): FloatArray {
        val step = maxOf(1, min(w, h) / 24)
        val cols = w / step
        return FloatArray(cols * (h / step)) { i ->
            val x = i % cols * step
            val y = i / cols * step
            var sum = 0f
            for (dy in 0 until step) for (dx in 0 until step) sum += luma[(y + dy) * w + x + dx]
            sum / (step * step)
        }
    }

    private fun difference(a: FloatArray, b: FloatArray): Float {
        val shift = (a.average() - b.average()).toFloat().coerceIn(-0.09f, 0.09f)
        var diff = 0f
        for (i in a.indices) diff += abs(a[i] - b[i] - 0.75f * shift)
        return diff / a.size
    }
}
