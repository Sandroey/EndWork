package com.example.mpfor200.imaging.pose

import com.example.mpfor200.imaging.CropRect
import com.example.mpfor200.imaging.PortraitTarget
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** 从最初推荐时的画面到当前预览。a、b 是像素坐标中的缩放和旋转，位移按各轴归一化。 */
internal data class SceneTransform(
    val a: Float = 1f, val b: Float = 0f, val dx: Float = 0f, val dy: Float = 0f
) {
    val scale get() = hypot(a, b)
    fun x(x: Float, y: Float, aspect: Float) = a * x - b * y / aspect + dx
    fun y(x: Float, y: Float, aspect: Float) = b * x * aspect + a * y + dy
    fun zoomed(ratio: Float) = SceneTransform(
        a * ratio, b * ratio, (dx - 0.5f) * ratio + 0.5f, (dy - 0.5f) * ratio + 0.5f
    )
}

/**
 * 锁定帧只读。用分布在人物以外的角点估计相机运动，禁止用人物的移动来更新目标站位。
 * 所有匹配都回到最初的背景，因此遮挡或转出画面后，回到原处还能恢复同一个推荐。
 */
internal class SceneRegistration(private val width: Int, private val height: Int) {
    private val step = maxOf(1, minOf(width, height) / 120)
    private val w = width / step
    private val h = height / step
    private val aspect = w.toFloat() / h
    private val pixels = FloatArray(w * h)
    private val points = mutableListOf<Feature>()
    private val offsets = IntArray(SAMPLES)
    private var last = SceneTransform()
    private var lastZoom = 1f
    private var misses = 0
    private var reference = FloatArray(0)

    private class Feature(val x: Int, val y: Int, val patch: FloatArray)
    private class Match(val ref: Feature, val x: Float, val y: Float)

    fun matchesSize(w: Int, h: Int) = width == w && height == h

    private fun reduce(luma: FloatArray) {
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * step * width + x * step
            pixels[y * w + x] = if (step == 1) luma[i] else
                (luma[i] + luma[i + 1] + luma[i + width] + luma[i + width + 1]) * 0.25f
        }
    }

    private fun mask(people: PortraitTarget?): CropRect? {
        if (people == null) return null
        val face = people.heads
        val box = people.body ?: CropRect(face.left - face.width * 0.55f, face.top,
            face.right + face.width * 0.55f, 1f)
        return CropRect(box.left * w - R, box.top * h - R, box.right * w + R, box.bottom * h + R)
    }

    private fun CropRect?.covers(x: Int, y: Int) = this != null && x >= left && x <= right && y >= top && y <= bottom

    fun lock(luma: FloatArray, people: PortraitTarget?) {
        reduce(luma)
        reference = pixels.copyOf()
        points.clear()
        last = SceneTransform()
        lastZoom = 1f
        misses = 0
        val excluded = mask(people)
        // 每格一个双向梯度足够强的角点，避免把整组参考点都选在一件物品上。
        for (row in 0 until 6) for (col in 0 until 5) {
            var best = 0.018f
            var index = -1
            for (y in maxOf(R, row * h / 6) until minOf(h - R, (row + 1) * h / 6) step 2) {
                for (x in maxOf(R, col * w / 5) until minOf(w - R, (col + 1) * w / 5) step 2) {
                    if (excluded.covers(x, y)) continue
                    var xx = 0f
                    var xy = 0f
                    var yy = 0f
                    for (v in -2..2) for (u in -2..2) {
                        val i = (y + v) * w + x + u
                        val gx = pixels[i + 1] - pixels[i - 1]
                        val gy = pixels[i + w] - pixels[i - w]
                        xx += gx * gx
                        xy += gx * gy
                        yy += gy * gy
                    }
                    val score = (xx * yy - xy * xy) / (xx + yy + 0.0001f)
                    if (score > best) {
                        best = score
                        index = y * w + x
                    }
                }
            }
            if (index < 0) continue
            val patch = FloatArray(SAMPLES) { i -> pixels[index + (i / N - R) * w + i % N - R] }
            val mean = patch.average().toFloat()
            var norm = 0f
            for (i in patch.indices) {
                patch[i] -= mean
                norm += patch[i] * patch[i]
            }
            if (norm < 0.04f) continue
            norm = sqrt(norm)
            for (i in patch.indices) patch[i] /= norm
            points += Feature(index % w, index / w, patch)
        }
    }

    fun track(luma: FloatArray, people: PortraitTarget?, relativeZoom: Float = 1f): SceneTransform? {
        if (relativeZoom !in 0.45f..2.6f || reference.isEmpty() || luma.size < width * height) return null
        reduce(luma)
        // 无可区分背景时只在原画面确实未动时显示，绝不把脸或手臂当作背景。
        if (relativeZoom == 1f && pixels.indices.sumOf { abs(reference[it] - pixels[it]).toDouble() } < pixels.size * 0.004) {
            last = SceneTransform()
            lastZoom = 1f
            misses = 0
            return last
        }
        if (points.size < 3) return null
        val excluded = mask(people)
        val prediction = if (misses >= 2 && misses % 3 == 2) SceneTransform().zoomed(relativeZoom)
            else last.zoomed(relativeZoom / lastZoom)
        var radius = 0
        for (i in offsets.indices) {
            val x = i % N - R
            val y = i / N - R
            val u = (prediction.a * x - prediction.b * y).roundToInt()
            val v = (prediction.b * x + prediction.a * y).roundToInt()
            radius = maxOf(radius, abs(u), abs(v))
            offsets[i] = v * w + u
        }
        val range = if (misses > 0) 24 else 12
        val matches = points.mapNotNull { feature ->
            val x = feature.x.toFloat() / w
            val y = feature.y.toFloat() / h
            match(feature, (prediction.x(x, y, aspect) * w).roundToInt(),
                (prediction.y(x, y, aspect) * h).roundToInt(), range, radius, excluded)
        }
        val fit = fit(matches)
        if (fit == null) {
            misses++
            return null
        }
        misses = 0
        last = fit
        lastZoom = relativeZoom
        return fit
    }

    private val scores = FloatArray(49 * 49)

    private fun match(p: Feature, cx: Int, cy: Int, range: Int, radius: Int, mask: CropRect?): Match? {
        val xs = maxOf(radius, cx - range)..minOf(w - radius - 1, cx + range)
        val ys = maxOf(radius, cy - range)..minOf(h - radius - 1, cy + range)
        var best = 0.72f
        var bx = -1
        var by = -1
        var k = 0
        for (y in ys) for (x in xs) {
            if (mask.covers(x, y)) {
                scores[k++] = -1f
                continue
            }
            var sum = 0f
            var square = 0f
            var dot = 0f
            val center = y * w + x
            for (j in offsets.indices) {
                val v = pixels[center + offsets[j]]
                sum += v
                square += v * v
                dot += v * p.patch[j]
            }
            val norm = square - sum * sum / SAMPLES
            val score = if (norm > 0.018f) dot / sqrt(norm) else -1f
            scores[k++] = score
            if (score > best) {
                best = score
                bx = x
                by = y
            }
        }
        if (bx < 0) return null
        k = 0
        for (y in ys) for (x in xs) {
            if (scores[k++] > best - 0.045f && (abs(x - bx) > 3 || abs(y - by) > 3)) return null
        }
        return Match(p, bx.toFloat(), by.toFloat())
    }

    // 每对远隔的点产生一个候选变换。按一致点数量投票，再在一致集上做最小二乘拟合。
    private fun fit(matches: List<Match>): SceneTransform? {
        if (matches.size < 3) return null
        var inliers = emptyList<Match>()
        val baseline = minOf(w, h) * 0.19f
        candidates@ for (i in matches.indices) for (j in 0 until i) {
            val p = matches[i]
            val q = matches[j]
            val x = (q.ref.x - p.ref.x).toFloat()
            val y = (q.ref.y - p.ref.y).toFloat()
            val d = x * x + y * y
            if (d < baseline * baseline) continue
            val u = q.x - p.x
            val v = q.y - p.y
            val a = (x * u + y * v) / d
            val b = (x * v - y * u) / d
            if (hypot(a, b) !in 0.45f..2.6f) continue
            val group = matches.filter {
                val xx = it.ref.x - p.ref.x
                val yy = it.ref.y - p.ref.y
                val ex = a * xx - b * yy + p.x - it.x
                val ey = b * xx + a * yy + p.y - it.y
                ex * ex + ey * ey < 3.24f
            }
            if (group.size > inliers.size) inliers = group
            if (group.size == matches.size) break@candidates
        }
        if (inliers.size < 3 || inliers.size * 2 <= matches.size) return null
        val x = inliers.map { it.ref.x }.average().toFloat()
        val y = inliers.map { it.ref.y }.average().toFloat()
        val u = inliers.map { it.x }.average().toFloat()
        val v = inliers.map { it.y }.average().toFloat()
        var aa = 0f
        var bb = 0f
        var d = 0f
        for (p in inliers) {
            val px = p.ref.x - x
            val py = p.ref.y - y
            aa += px * (p.x - u) + py * (p.y - v)
            bb += px * (p.y - v) - py * (p.x - u)
            d += px * px + py * py
        }
        val a = aa / d
        val b = bb / d
        return SceneTransform(a, b, (u - a * x + b * y) / w, (v - b * x - a * y) / h)
    }

    companion object {
        private const val R = 4
        private const val N = 2 * R + 1
        private const val SAMPLES = N * N
    }
}
