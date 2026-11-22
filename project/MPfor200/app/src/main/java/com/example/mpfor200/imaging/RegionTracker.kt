package com.example.mpfor200.imaging

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 单点区域跟踪（模板匹配）。
 *
 * 为什么需要它：
 *   用户要的是"AI 框框住画面里的那块东西，我移动手机时框跟着那块画面走，
 *   等我把框中心的圈移到屏幕中心的圈上，再放大裁切"。
 *   如果没有跟踪，框只能钉在屏幕上，那"两个圈重合"就没有意义了——
 *   框根本不知道那块内容跑到哪去了。
 *
 * 做法（刻意选了最朴素、最可控的一种）：
 *   1. 锁定那一刻，从分析帧里抠出一块**灰度模板**（框中心的方形区域）；
 *   2. 之后每帧在上一位置附近 ±25% 的窗口里滑窗，用 SAD（绝对差和）找最像的位置；
 *   3. 亚像素不做，网格步长 2，够引导用；找不到（SAD 太大）就返回 null，
 *      调用方保持上一位置几帧，再判定丢失。
 *
 * 为什么不光流/特征点：这套代码要在 12fps 的分析线程里跑，
 * 还要能在单元测试里用合成图验证；模板匹配的失败模式最好预测。
 */
class RegionTracker {

    private var template: FloatArray = FloatArray(0)
    private var tw = 0
    private var th = 0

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
        if (w < 16 || h < 16 || luma.size < w * h) return
        val r = (radius.coerceIn(0.04f, 0.3f) * min(w, h)).roundToInt().coerceAtLeast(6)
        val px = (cx * w).roundToInt().coerceIn(r, w - r - 1)
        val py = (cy * h).roundToInt().coerceIn(r, h - r - 1)
        tw = r * 2 + 1
        th = tw
        template = FloatArray(tw * th)
        var i = 0
        for (y in py - r..py + r) {
            for (x in px - r..px + r) {
                template[i++] = luma[y * w + x]
            }
        }
        centerX = cx
        centerY = cy
        lastScore = 0f
        confidence = 1f
        rejects = 0
        vx = 0f
        vy = 0f
        initialized = true
    }

    /**
     * 在新的一帧里找模板。
     * @return 新的归一化中心；找不到就返回 null（调用方自己决定保活多久）
     */
    fun track(luma: FloatArray, w: Int, h: Int): Pair<Float, Float>? {
        if (!initialized || luma.size < w * h) return null
        val r = tw / 2

        // 用速度预测下一帧的位置：手在匀速移动时，搜索窗跟着走，
        // 不再死盯上一帧（那样快速移动会直接甩出窗口）
        val predictX = (centerX + vx).coerceIn(0.05f, 0.95f)
        val predictY = (centerY + vy).coerceIn(0.05f, 0.95f)
        val prevX = (centerX * w).roundToInt()
        val prevY = (centerY * h).roundToInt()
        val baseX = (predictX * w).roundToInt()
        val baseY = (predictY * h).roundToInt()

        // 搜索窗收到 ±9%：宁可跟丢，也不要跳到画面另一头
        val spanX = max(10, (w * 0.09f).roundToInt())
        val spanY = max(10, (h * 0.09f).roundToInt())
        val step = 2

        // 先把所有候选的 SAD 收下来：算"第二像"时要排除最佳位置附近，
        // 否则相邻 2px 的位置几乎一样，永远会被判成"模棱两可"
        val scores = ArrayList<Float>(256)
        val xs = ArrayList<Int>(256)
        val ys = ArrayList<Int>(256)
        var bestSAD = Float.MAX_VALUE
        var bestX = baseX
        var bestY = baseY

        val x0 = (baseX - spanX).coerceAtLeast(r)
        val x1 = (baseX + spanX).coerceAtMost(w - r - 1)
        val y0 = (baseY - spanY).coerceAtLeast(r)
        val y1 = (baseY + spanY).coerceAtMost(h - r - 1)
        if (x1 <= x0 || y1 <= y0) return null

        var y = y0
        while (y <= y1) {
            var x = x0
            while (x <= x1) {
                var sad = 0f
                var i = 0
                var yy = y - r
                while (yy <= y + r) {
                    val rowBase = yy * w
                    var xx = x - r
                    while (xx <= x + r) {
                        sad += abs(luma[rowBase + xx] - template[i++])
                        xx++
                    }
                    yy++
                }
                scores.add(sad)
                xs.add(x)
                ys.add(y)
                if (sad < bestSAD) {
                    bestSAD = sad
                    bestX = x
                    bestY = y
                }
                x += step
            }
            y += step
        }

        val count = (tw * th).toFloat()
        val score = (bestSAD / count).coerceIn(0f, 1f)
        lastScore = score

        // 判据一：绝对误差太大 → 已不是同一块内容
        if (score > 0.12f) {
            rejects++
            confidence = (confidence * 0.7f).coerceAtLeast(0f)
            return null
        }

        // 判据二：和"第二像"的位置拉不开差距 → 画面里到处都长得差不多（白墙、键盘），
        // 这种时候匹配结果没有意义，强行用就会"乱跑"
        var secondSAD = Float.MAX_VALUE
        for (i in scores.indices) {
            // 抑制半径 = 模板半径：离最佳位置太近的候选不算"另一个位置"
            if (abs(xs[i] - bestX) <= r && abs(ys[i] - bestY) <= r) continue
            if (scores[i] < secondSAD) secondSAD = scores[i]
        }
        if (secondSAD < Float.MAX_VALUE) {
            val secondScore = (secondSAD / count).coerceIn(0f, 1f)
            val gap = secondScore - score
            // 两个条件都满足才算"分不清"：差距很小，且比值也咬得紧。
            // 只看比值会把"两处都是 0.002"的纯色画面误判成歧义，
            // 只看绝对差又会被整体亮度偏移骗过。
            if (gap < 0.02f && score > secondScore * 0.7f) {
                rejects++
                confidence = (confidence * 0.7f).coerceAtLeast(0f)
                return null
            }
        }

        // 判据三：单帧位移过大 → 物理上手不可能动那么多，必然是误匹配
        val dxPix = bestX - prevX
        val dyPix = bestY - prevY
        val disp = kotlin.math.hypot(dxPix.toFloat(), dyPix.toFloat()) / w
        if (disp > 0.12f) {
            rejects++
            confidence = (confidence * 0.7f).coerceAtLeast(0f)
            return null
        }

        // 命中：更新位置与速度
        val nx = bestX.toFloat() / w
        val ny = bestY.toFloat() / h
        vx = vx * 0.45f + (nx - centerX) * 0.55f
        vy = vy * 0.45f + (ny - centerY) * 0.55f
        centerX = nx
        centerY = ny
        confidence = (1f - score / 0.10f).coerceIn(0f, 1f)
        rejects = 0
        return centerX to centerY
    }

    fun reset() {
        initialized = false
        template = FloatArray(0)
        lastScore = 1f
        confidence = 1f
        rejects = 0
        vx = 0f
        vy = 0f
    }

    companion object {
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
                    var energy = 0f
                    for (yy in y - patchRadius + 1 until y + patchRadius - 1) {
                        val rowBase = yy * w
                        for (xx in x - patchRadius + 1 until x + patchRadius - 1) {
                            val c = luma[rowBase + xx]
                            energy += abs(c - luma[rowBase + xx + 1]) + abs(c - luma[(yy + 1) * w + xx])
                        }
                    }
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
