package com.example.mpfor200.imaging

import kotlin.math.hypot

/**
 * 用主体上的多个局部模板估计相对锁定帧的位移。等待云端时也逐帧跟踪，
 * 回包后只需平移取景框，不再拿几秒之前的模板在原位置重新搜索。
 */
internal class SubjectTracker {
    private class Anchor(val tracker: RegionTracker, val x: Float, val y: Float)
    private data class Motion(val x: Float, val y: Float, val score: Float)
    private val anchors = ArrayList<Anchor>(3)
    private var previous = Motion(0f, 0f, 1f)

    val initialized get() = anchors.isNotEmpty()

    fun lock(luma: FloatArray, report: CompositionReport) {
        reset()
        val w = report.width
        val h = report.height
        val box = report.subjectBox?.takeIf { maxOf(it.width, it.height) < 0.8f }
        val cx = box?.let { (it.left + it.right) / 2 } ?: report.framing?.centerX ?: report.subjectX
        val cy = box?.let { (it.top + it.bottom) / 2 } ?: report.framing?.centerY ?: report.subjectY
        val dx = (box?.width?.times(0.32f) ?: 0.13f).coerceIn(0.055f, 0.18f)
        val dy = (box?.height?.times(0.32f) ?: 0.13f).coerceIn(0.055f, 0.18f)
        for ((x, y) in listOf(cx to cy, cx - dx to cy - dy, cx + dx to cy + dy,
            cx - dx to cy + dy, cx + dx to cy - dy)) {
            val (p, energy) = RegionTracker.findTexturedPointWithEnergy(
                luma, w, h, x, y, spanRatio = 0.065f, patchRadius = (minOf(w, h) / 25).coerceIn(5, 10)
            )
            if (energy < 2.5f || anchors.any { hypot(it.x - p.first, it.y - p.second) < 0.06f }) continue
            val tracker = RegionTracker()
            tracker.init(luma, w, h, p.first, p.second, if (anchors.isEmpty()) 0.085f else 0.06f)
            if (!tracker.initialized || tracker.track(luma, w, h) == null) continue
            anchors += Anchor(tracker, tracker.centerX, tracker.centerY)
            if (anchors.size == 3) break
        }
    }

    fun track(luma: FloatArray, w: Int, h: Int): Pair<Float, Float>? {
        val motions = anchors.mapNotNull { anchor ->
            val tracker = anchor.tracker
            val point = tracker.track(luma, w, h) ?: return@mapNotNull null
            Motion(point.first - anchor.x, point.second - anchor.y, tracker.confidence)
        }
        fun agrees(a: Motion, b: Motion) = hypot(a.x - b.x, a.y - b.y) < 0.034f
        val winner = motions.maxByOrNull { m ->
            motions.count { agrees(it, m) } + m.score - 0.6f * hypot(m.x - previous.x, m.y - previous.y)
        } ?: return null
        val group = motions.filter { agrees(winner, it) }
        if (group.size == 1 && motions.size > 1 && winner.score < 0.86f) return null
        val dx = group.map { it.x }.average().toFloat()
        val dy = group.map { it.y }.average().toFloat()
        previous = Motion(dx, dy, winner.score)
        return dx to dy
    }

    fun reset() {
        anchors.clear()
        previous = Motion(0f, 0f, 1f)
    }
}
