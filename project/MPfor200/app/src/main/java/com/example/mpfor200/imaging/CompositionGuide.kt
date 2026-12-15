package com.example.mpfor200.imaging

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

internal enum class GuideStage {
    SCANNING, LOW_DETAIL, NO_FACE, REFERENCE, REVIEWING, KEEP, TRACKING, LOST, ALIGNED, ZOOMING, READY, UNAVAILABLE
}

internal data class GuideState(
    val stage: GuideStage = GuideStage.SCANNING,
    val report: CompositionReport? = null,
    val review: FramingReview? = null,
    val plan: FramingPlan? = null,
    val marker: Pair<Float, Float>? = null,
    val frameTime: Long = 0L,
    val people: PortraitTarget? = report?.portrait
) {
    val aligned get() = stage == GuideStage.ALIGNED || stage == GuideStage.ZOOMING
    // 硬件已经放大的部分不再裁第二遍。未对齐、已丢失和未锁定均保留所见视野。
    fun captureZoom(digitalZoom: Float, hardwareZoom: Float): Float =
        if (aligned && plan?.crop != null) maxOf(digitalZoom, plan.targetZoom / hardwareZoom)
        else digitalZoom
}

/** 仅由 CameraX 单线程分析器使用。一次拍摄最多复核一次，不在预览线程上等待网络。 */
internal class CompositionGuide(
    private val baseZoom: Float,
    private val maxZoom: Float,
    private val portrait: Boolean,
    private var allowCloud: Boolean
) {
    private val session = ComposeSession(framesToLock = 4)
    private val tracker = RegionTracker()
    private var previous: FloatArray? = null
    private var motion = 0f
    private var reference: FloatArray? = null
    private var referenceGrid: FloatArray? = null
    private var lockedPeople: PortraitTarget? = null
    private var previousPeople: PortraitTarget? = null
    private var pending: FramingReview? = null
    private var requestedAt = 0L
    private var plan: FramingPlan? = null
    private var offsetX = 0f
    private var offsetY = 0f
    private var hits = 0
    private var misses = 0
    private var differentFrames = 0
    private var lastReport: CompositionReport? = null
    private var lastTime = 0L

    fun analyze(pixels: IntArray, w: Int, h: Int, now: Long, faces: PortraitTarget? = null): GuideState {
        val base = CompositionAnalyzer.analyze(pixels, w, h)
        val people = faces?.takeIf { portrait && base.hasDetail }
        val raw = if (people == null) base else base.copy(
            subjectX = people.eyesX, subjectY = people.eyesY, subjectBox = people.heads,
            framing = people.suggest(), portrait = people
        )
        if (lastReport?.let { it.width != w || it.height != h || now - lastTime > 700L } == true) {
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
        val report = smooth(raw).copy(stability = (1f - motion / 0.085f).coerceIn(0f, 1f))
        lastReport = report
        fun state(stage: GuideStage, marker: Pair<Float, Float>? = null) =
            GuideState(stage, report, pending, plan, marker, now)

        if (portrait && people == null) {
            clearLock()
            return state(if (report.hasDetail) GuideStage.NO_FACE else GuideStage.LOW_DETAIL)
        }
        if (people != null) {
            // 人数、距离或面部位置突变就重新确认，禁止沿用单人框裁切刚进入画面的第二个人。
            val changed = previousPeople?.consistentWith(people, 0.10f) == false ||
                lockedPeople?.consistentWith(people, if (plan?.crop == null) 0.055f else 0.32f) == false
            if (changed) clearLock()
            previousPeople = people
        }
        // 仅在等待答复或没有跟踪任务时比较整幅场景。移动双圈本身会改变画面。
        if (referenceGrid != null && plan?.crop == null) {
            val changed = !raw.hasDetail || difference(grid, referenceGrid!!) > 0.085f
            differentFrames = if (changed) differentFrames + 1 else 0
            if (differentFrames >= 3) clearLock()
            else if (changed) return state(if (pending == null) GuideStage.SCANNING else GuideStage.REVIEWING)
        }
        if (!session.locked) {
            if (!session.onReport(report)) {
                return state(if (raw.hasDetail) GuideStage.SCANNING else GuideStage.LOW_DETAIL)
            }
            val locked = report.copy(framing = session.framing)
            reference = luma
            referenceGrid = grid
            lockedPeople = people
            val review = FramingReview(locked, pixels, baseZoom, maxZoom, portrait)
            if (allowCloud) {
                pending = review
                requestedAt = now
                allowCloud = false
                return state(GuideStage.REVIEWING)
            }
            apply(review.local(), w, h)
        }
        pending?.let { review ->
            val choice = review.result ?: if (now - requestedAt >= 4000L) review.local() else null
            if (choice == null) return state(GuideStage.REVIEWING)
            pending = null
            apply(choice, w, h)
        }
        if (plan?.crop == null) return state(GuideStage.KEEP)

        val match = when {
            people != null -> people.eyesX to people.eyesY
            raw.hasDetail -> tracker.track(luma, w, h)
            else -> null
        }
        if (match == null) {
            hits = 0
            misses++
            if (misses >= 10) {
                clearLock()
                return state(if (raw.hasDetail) GuideStage.SCANNING else GuideStage.LOW_DETAIL)
            }
            return state(GuideStage.LOST)
        }
        misses = 0
        val x = match.first - offsetX
        val y = match.second - offsetY
        val distance = hypot((x - 0.5f) * w, (y - 0.5f) * h) / min(w, h)
        // 进入和退出的半径分开，手持轻抖时不会反复打断对齐。
        val tolerance = if (hits >= 4) 0.060f else 0.038f
        val side = checkNotNull(plan?.crop).width
        val pad = (1f - side) / 2 + side * 0.025f
        val safe = people == null || people.heads.let {
            it.left >= pad && it.top >= pad && it.right <= 1f - pad && it.bottom <= 1f - pad
        }
        hits = if (safe && distance <= tolerance && report.stability >= 0.50f) min(4, hits + 1) else 0
        return state(if (hits >= 4) GuideStage.ALIGNED else GuideStage.TRACKING,
            x.coerceIn(0.04f, 0.96f) to y.coerceIn(0.04f, 0.96f))
    }

    private fun apply(choice: FramingPlan, w: Int, h: Int) {
        plan = choice
        val locked = checkNotNull(reference)
        reference = null
        val crop = choice.crop ?: return
        lockedPeople?.let {
            // 人像直接跟踪双眼中点，避免把背景的文字、树叶当作人脸的锚。
            offsetX = it.eyesX - crop.centerX
            offsetY = it.eyesY - crop.centerY
            return
        }
        val (point, energy) = RegionTracker.findTexturedPointWithEnergy(
            locked, w, h, crop.centerX, crop.centerY, spanRatio = 0.22f
        )
        if (energy > 5f) {
            tracker.init(locked, w, h, point.first, point.second, 0.085f)
        }
        if (!tracker.initialized || tracker.track(locked, w, h) == null) {
            plan = choice.copy(crop = null, targetZoom = baseZoom, tip = "缺少可靠跟踪点，保持当前视野")
            return
        }
        // 纹理点只用于测位移，目标仍然是原始裁剪中心。
        offsetX = tracker.centerX - crop.centerX
        offsetY = tracker.centerY - crop.centerY
    }

    private fun clearLock() {
        session.reset()
        tracker.reset()
        plan = null
        reference = null
        referenceGrid = null
        lockedPeople = null
        previousPeople = null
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
