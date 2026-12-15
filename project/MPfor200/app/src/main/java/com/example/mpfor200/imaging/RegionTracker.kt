package com.example.mpfor200.imaging

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 在上一位置附近做零均值归一化互相关。相关系数对曝光的平移和缩放不敏感。
 * 保留锁定帧的模板，拒绝重复图案和低方差区域，避免把误匹配写回模板。
 */
class RegionTracker {
    private var offsets = IntArray(0)
    private var template = FloatArray(0)
    private var radius = 0
    private var width = 0
    private var height = 0
    private var scores = FloatArray(0)

    /** 上一次命中的归一化中心（0..1） */
    var centerX: Float = 0.5f
        private set
    var centerY: Float = 0.5f
        private set

    /** 最近一次匹配的归一化误差（0=完全一致，1=完全不同） */
    var lastScore: Float = 1f
        private set

    /** 置信度 0..1（1 = 命中非常明确），UI 可以用来判断"是否还锁得住" */
    var confidence: Float = 1f
        private set

    /** 连续被拒次数：连续多次拒 = 丢了，不要再乱跳 */
    var rejects: Int = 0
        private set

    // 速度（归一化单位/帧），用于"预测下一帧在哪"，让搜索窗跟着运动走
    private var vx = 0f
    private var vy = 0f

    var initialized: Boolean = false
        private set

    /**
     * 用当前帧在 (cx, cy) 处抠模板。
     * @param radius 模板半径（归一化，相对画面短边）
     */
    fun init(luma: FloatArray, w: Int, h: Int, cx: Float, cy: Float, radius: Float) {
        reset()
        if (w < 16 || h < 16 || luma.size < w * h) return
        this.width = w
        this.height = h
        val r = (radius.coerceIn(0.04f, 0.15f) * min(w, h)).roundToInt().coerceAtLeast(6)
        this.radius = r
        val px = (cx * w).roundToInt().coerceIn(r, w - r - 1)
        val py = (cy * h).roundToInt().coerceIn(r, h - r - 1)
        // 只稀疏采样模板，搜索位置仍逐像素移动，静止画面不会在奇偶格间跳动。
        val stride = (r + 9) / 10
        val count = (2 * r / stride + 1).let { it * it }
        offsets = IntArray(count)
        template = FloatArray(count)
        var i = 0
        for (y in -r..r step stride) for (x in -r..r step stride) {
            offsets[i] = y * w + x
            template[i] = luma[py * w + px + offsets[i]]
            i++
        }
        val mean = template.average().toFloat()
        var energy = 0f
        for (j in template.indices) {
            template[j] -= mean
            energy += template[j] * template[j]
        }
        if (energy < count * MIN_VARIANCE) return
        val norm = kotlin.math.sqrt(energy)
        for (j in template.indices) template[j] /= norm
        centerX = px.toFloat() / w
        centerY = py.toFloat() / h
        lastScore = 0f
        confidence = 1f
        initialized = true
    }

    fun track(luma: FloatArray, w: Int, h: Int): Pair<Float, Float>? {
        if (!initialized || w != width || h != height || luma.size < w * h) return reject()
        // 正常移动先搜预测位置。遮挡后扩大到短边约 1/4，仍须通过唯一性和更高的相关性门槛。
        val reach = (0.105f + 0.045f * rejects).coerceAtMost(0.26f)
        val baseX = ((centerX + vx) * w).roundToInt()
        val baseY = ((centerY + vy) * h).roundToInt()
        val spanX = max(10, (w * reach).roundToInt())
        val spanY = max(10, (h * reach).roundToInt())
        val x0 = max(radius, baseX - spanX)
        val x1 = min(w - radius - 1, baseX + spanX)
        val y0 = max(radius, baseY - spanY)
        val y1 = min(h - radius - 1, baseY + spanY)
        if (x1 < x0 || y1 < y0) return reject()
        val n = (x1 - x0 + 1) * (y1 - y0 + 1)
        if (scores.size < n) scores = FloatArray(n)
        var best = -1f
        var bestX = baseX
        var bestY = baseY
        var index = 0
        for (y in y0..y1) for (x in x0..x1) {
            val base = y * w + x
            var sum = 0f
            var square = 0f
            var dot = 0f
            for (j in offsets.indices) {
                val v = luma[base + offsets[j]]
                sum += v
                square += v * v
                dot += v * template[j]
            }
            val variance = square - sum * sum / offsets.size
            val similarity = if (variance >= offsets.size * MIN_VARIANCE) dot / kotlin.math.sqrt(variance) else -1f
            scores[index++] = similarity
            if (similarity > best) {
                best = similarity
                bestX = x
                bestY = y
            }
        }
        lastScore = (1f - best).coerceIn(0f, 1f)
        val threshold = if (rejects > 0) 0.78f else 0.70f
        if (best < threshold) return reject()

        // 排除同一个峰的邻域，第二个同样好的峰意味着锚点不唯一。
        val exclusion = (radius / 3).coerceIn(3, 7)
        index = 0
        for (y in y0..y1) for (x in x0..x1) {
            val other = scores[index++]
            if (abs(x - bestX) <= exclusion && abs(y - bestY) <= exclusion) continue
            if (best - other < 0.045f) return reject()
        }
        val nx = bestX.toFloat() / w
        val ny = bestY.toFloat() / h
        if (kotlin.math.hypot(nx - centerX, ny - centerY) > reach + 0.025f) return reject()
        vx = 0.45f * vx + 0.55f * (nx - centerX) / (rejects + 1)
        vy = 0.45f * vy + 0.55f * (ny - centerY) / (rejects + 1)
        centerX = nx
        centerY = ny
        confidence = best.coerceIn(0f, 1f)
        rejects = 0
        return nx to ny
    }

    private fun reject(): Pair<Float, Float>? {
        rejects++
        vx *= 0.4f
        vy *= 0.4f
        confidence = 0f
        return null
    }

    fun reset() {
        initialized = false
        lastScore = 1f
        confidence = 0f
        rejects = 0
        vx = 0f
        vy = 0f
    }

    companion object {
        private const val MIN_VARIANCE = 0.0005f

        /**
         * 在 (cx, cy) 附近找一个**有纹理**的位置当锚点。
         *
         * 为什么要这一步：如果锚点落在纯色区域，模板在画面里到处都能"完美匹配"，
         * 匹配算法自己也无法判断哪个才是真的——表现出来就是"圈到处乱跑"或
         * "一直判丢失"。与其调阈值，不如一开始就锚在有结构的地方。
         *
         * 纹理度量用梯度能量（相邻像素差之和），便宜且够用。
         */
        fun findTexturedPoint(
            luma: FloatArray,
            w: Int,
            h: Int,
            cx: Float,
            cy: Float,
            spanRatio: Float = 0.16f,
            patchRadius: Int = 9
        ): Pair<Float, Float> {
            return findTexturedPointWithEnergy(luma, w, h, cx, cy, spanRatio, patchRadius).first
        }

        /** 同上，但把纹理能量一起返回（能量太低说明这块没东西可跟） */
        fun findTexturedPointWithEnergy(
            luma: FloatArray,
            w: Int,
            h: Int,
            cx: Float,
            cy: Float,
            spanRatio: Float = 0.16f,
            patchRadius: Int = 9
        ): Pair<Pair<Float, Float>, Float> {
            if (w < 32 || h < 32 || luma.size < w * h) return (cx to cy) to 0f
            val spanX = (w * spanRatio).toInt().coerceAtLeast(8)
            val spanY = (h * spanRatio).toInt().coerceAtLeast(8)
            val baseX = (cx * w).toInt()
            val baseY = (cy * h).toInt()
            var bestScore = -1f
            var bestX = baseX
            var bestY = baseY
            val step = 3
            var y = (baseY - spanY).coerceAtLeast(patchRadius)
            while (y <= (baseY + spanY).coerceAtMost(h - patchRadius - 1)) {
                var x = (baseX - spanX).coerceAtLeast(patchRadius)
                while (x <= (baseX + spanX).coerceAtMost(w - patchRadius - 1)) {
                    var horizontal = 0f
                    var vertical = 0f
                    for (yy in y - patchRadius + 1 until y + patchRadius - 1) {
                        val rowBase = yy * w
                        for (xx in x - patchRadius + 1 until x + patchRadius - 1) {
                            val c = luma[rowBase + xx]
                            horizontal += abs(c - luma[rowBase + xx + 1])
                            vertical += abs(c - luma[(yy + 1) * w + xx])
                        }
                    }
                    // 两个方向都有结构的角点优先于沿边缘滑动的单条直线。
                    val energy = horizontal + vertical + 2f * min(horizontal, vertical)
                    if (energy > bestScore) {
                        bestScore = energy
                        bestX = x
                        bestY = y
                    }
                    x += step
                }
                y += step
            }
            return (bestX.toFloat() / w to bestY.toFloat() / h) to bestScore
        }
    }
}
