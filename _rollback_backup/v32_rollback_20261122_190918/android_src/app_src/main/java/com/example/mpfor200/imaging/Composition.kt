package com.example.mpfor200.imaging

import android.graphics.Bitmap
import android.graphics.Matrix
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 智能构图分析。
 *
 * 三个问题一次回答：
 *   1. 这张图**歪没歪**？—— 用水平边的梯度方向做峰值统计，拿到倾角（不是靠人眼估）
 *   2. **主体在哪**？—— 梯度能量 + 饱和度做显著性图，取加权质心
 *   3. 构图**好不好**？—— 三分点、水平、视觉平衡、边缘切割四条规则打分，给中文诊断
 *
 * 全部是纯 Kotlin（输入 ARGB IntArray），所以能在 JVM 单测里用合成图标定行为，
 * 不需要真机、不需要 Robolectric。Bitmap 相关的操作放在 [CompositionOps]。
 *
 * 说明：这里没有用深度显著性模型（模型文件不在仓库里，见 Upscaler 的同一处理），
 * 用的是经典显著性近似——对"主体偏左/偏右、地平线歪了"这类问题足够可靠，
 * 论文里按"基于梯度与饱和度的显著性近似"表述即可。
 */
data class ComposeRule(
    val key: String,
    val label: String,
    /** 0..100 */
    val score: Int,
    val detail: String
)

/** 归一化裁剪框（0..1） */
data class CropRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
    val isValid: Boolean get() = width > 0.25f && height > 0.25f
}

/** 建议取景框（归一化，相对当前帧） */
data class FramingSuggestion(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    /** 建议倍率：1.8 表示把这一块放大到铺满预览 */
    val zoom: Float,
    /** 相比"整幅全收"的构图分提升，用来解释"为什么值得裁" */
    val gain: Int,
    /** 为什么建议这样裁（一句话） */
    val reason: String
) {
    val width: Float get() = (right - left).coerceAtLeast(0.05f)
    val height: Float get() = (bottom - top).coerceAtLeast(0.05f)
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
}

data class CompositionReport(
    val score: Int,
    val tiltDegrees: Float,
    /** 显著性质心，0..1 */
    val subjectX: Float,
    val subjectY: Float,
    /** 显著性占比：主体在画面里占多少"视觉重量" */
    val subjectCoverage: Float,
    /** 贴边的高显著像素比例（主体被切掉的风险） */
    val edgeCutRatio: Float,
    /** 左右视觉重量差（-1..1，0 为平衡） */
    val balanceDelta: Float,
    val rules: List<ComposeRule>,
    val diagnosis: String,
    val suggestedCrop: CropRect?,
    val width: Int,
    val height: Int,
    /** 检测到的地平线在画面中心处的归一化高度（0..1）；没检测到就是 0.5 */
    val horizonY: Float = 0.5f,
    /** AI 建议的取景框：告诉用户"框住这一块，放大到 zoom 倍" */
    val framing: FramingSuggestion? = null,
    /** 取景稳定度 0..1（1 = 手很稳）。不稳的时候不该给框，给了也是在抖 */
    val stability: Float = 1f,
    /** 主体外接框（归一化）：比"质心"更稳，裁切时要保证它在框内 */
    val subjectBox: CropRect? = null
) {
    val needsStraighten: Boolean get() = abs(tiltDegrees) >= 0.8f
    val isGood: Boolean get() = score >= 78
}

object CompositionAnalyzer {

    /** 分析用的目标网格长边：统计量不需要全分辨率 */
    private const val GRID_LONG_EDGE = 192

    fun analyze(pixels: IntArray, width: Int, height: Int): CompositionReport {
        if (width <= 0 || height <= 0 || pixels.size < width * height) {
            return emptyReport(width, height)
        }
        val step = max(1, max(width, height) / GRID_LONG_EDGE)
        val gw = max(2, width / step)
        val gh = max(2, height / step)

        val luma = FloatArray(gw * gh)
        val sat = FloatArray(gw * gh)
        for (y in 0 until gh) {
            for (x in 0 until gw) {
                val p = pixels[min(pixels.size - 1, (y * step) * width + x * step)]
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                val i = y * gw + x
                luma[i] = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
                val mx = max(r, max(g, b))
                val mn = min(r, min(g, b))
                sat[i] = if (mx == 0) 0f else (mx - mn).toFloat() / mx
            }
        }

        // 平滑一次再求梯度：真实照片有镜头模糊与抗锯齿，合成图没有。
        // 不先平滑的话，硬阶跃边在每一行只占一个像素，Sobel 会把它算成 45° 斜边，
        // 倾角统计就全被丢掉了。
        val smooth = FloatArray(gw * gh)
        for (y in 0 until gh) {
            for (x in 0 until gw) {
                var acc = 0f
                var n = 0
                for (dy in -1..1) {
                    for (dx in -1..1) {
                        val yy = y + dy
                        val xx = x + dx
                        if (yy in 0 until gh && xx in 0 until gw) {
                            acc += luma[yy * gw + xx]
                            n++
                        }
                    }
                }
                smooth[y * gw + x] = acc / n
            }
        }

        // ---------- 梯度 ----------
        val gmag = FloatArray(gw * gh)
        for (y in 1 until gh - 1) {
            for (x in 1 until gw - 1) {
                fun l(dx: Int, dy: Int) = smooth[(y + dy) * gw + (x + dx)]
                val gx = (l(1, -1) + 2 * l(1, 0) + l(1, 1)) - (l(-1, -1) + 2 * l(-1, 0) + l(-1, 1))
                val gy = (l(-1, 1) + 2 * l(0, 1) + l(1, 1)) - (l(-1, -1) + 2 * l(0, -1) + l(1, -1))
                gmag[y * gw + x] = hypot(gx, gy)
            }
        }

        val tiltResult = detectTilt(gmag, gw, gh)
        val tilt = tiltResult.first

        // ---------- 显著性 ----------
        var sumMag = 0f
        for (i in gmag.indices) sumMag += gmag[i]
        val meanMag = sumMag / max(1, gmag.size)
        val sal = FloatArray(gw * gh)
        var salSum = 0f
        for (i in sal.indices) {
            val g = if (meanMag <= 1e-5f) 0f else (gmag[i] / meanMag).coerceIn(0f, 3f) / 3f
            val v = 0.72f * g + 0.28f * sat[i]
            sal[i] = v
            salSum += v
        }

        var salMeanAcc = 0f
        var salMax = 0f
        for (v in sal) {
            salMeanAcc += v
            if (v > salMax) salMax = v
        }
        val salMean = salMeanAcc / max(1, sal.size)

        var cx = 0f
        var cy = 0f
        var wsum = 0f
        var edgeMass = 0f
        var strongMass = 0f
        // 主体外接框：只在"强显著"像素上统计，避免地平线把框拉成整幅
        var boxMinX = gw.toFloat()
        var boxMinY = gh.toFloat()
        var boxMaxX = 0f
        var boxMaxY = 0f
        // 只把"明显高于平均"的像素当主体：地平线那种细长边虽然梯度强，
        // 但每行只占一两个像素，质量会被摊薄，落在强主体阈值以下。
        val strongThreshold = salMean + 0.6f * (salMax - salMean)
        val edgeBandX = max(1, (gw * 0.08f).toInt())
        val edgeBandY = max(1, (gh * 0.08f).toInt())
        for (y in 0 until gh) {
            for (x in 0 until gw) {
                val v = sal[y * gw + x]
                if (v <= 0f) continue
                cx += (x + 0.5f) / gw * v
                cy += (y + 0.5f) / gh * v
                wsum += v
                if (v >= strongThreshold && strongThreshold > 0f) {
                    strongMass += v
                    if (x < boxMinX) boxMinX = x.toFloat()
                    if (y < boxMinY) boxMinY = y.toFloat()
                    if (x > boxMaxX) boxMaxX = x.toFloat()
                    if (y > boxMaxY) boxMaxY = y.toFloat()
                    if (x < edgeBandX || x >= gw - edgeBandX || y < edgeBandY || y >= gh - edgeBandY) {
                        edgeMass += v
                    }
                }
            }
        }
        val subjectX = if (wsum > 1e-5f) cx / wsum else 0.5f
        val subjectY = if (wsum > 1e-5f) cy / wsum else 0.5f
        val edgeCut = if (strongMass > 1e-4f) (edgeMass / strongMass).coerceIn(0f, 1f) else 0f
        val coverage = (wsum / max(1, gw * gh)).coerceIn(0f, 1f)

        // 左右视觉重量：以主体质心为界，两侧显著性质量差
        var leftMass = 0f
        var rightMass = 0f
        for (y in 0 until gh) {
            for (x in 0 until gw) {
                val v = sal[y * gw + x]
                if (x < gw / 2) leftMass += v else rightMass += v
            }
        }
        val balance = if (leftMass + rightMass <= 1e-5f) 0f
        else ((rightMass - leftMass) / (rightMass + leftMass)).coerceIn(-1f, 1f)

        val subjectBox: CropRect? = if (strongMass > 1e-4f && boxMaxX > boxMinX && boxMaxY > boxMinY) {
            val pad = 1.5f / gw
            CropRect(
                left = (boxMinX / gw - pad).coerceIn(0f, 1f),
                top = (boxMinY / gh - pad).coerceIn(0f, 1f),
                right = (boxMaxX / gw + pad).coerceIn(0f, 1f),
                bottom = (boxMaxY / gh + pad).coerceIn(0f, 1f)
            )
        } else null

        // ---------- 四条规则打分 ----------
        val thirdScore = thirdsScore(subjectX, subjectY)
        val levelScore = levelScore(tilt)
        val balanceScore = (100 - abs(balance) * 120f).coerceIn(0f, 100f).roundToInt()
        val edgeScore = (100 - edgeCut * 260f).coerceIn(0f, 100f).roundToInt()
        val subjectScore = subjectScore(coverage)

        val rules = listOf(
            ComposeRule("thirds", "三分构图", thirdScore, thirdsDetail(subjectX, subjectY, thirdScore)),
            ComposeRule("level", "水平", levelScore, levelDetail(tilt)),
            ComposeRule("balance", "视觉平衡", balanceScore, balanceDetail(balance)),
            ComposeRule("edge", "边缘完整", edgeScore, edgeDetail(edgeCut)),
            ComposeRule("subject", "主体量感", subjectScore, subjectDetail(coverage))
        )

        val total = (
            0.32f * thirdScore +
                0.24f * levelScore +
                0.16f * balanceScore +
                0.16f * edgeScore +
                0.12f * subjectScore
            ).roundToInt().coerceIn(0, 100)

        return CompositionReport(
            score = total,
            tiltDegrees = tilt,
            subjectX = subjectX,
            subjectY = subjectY,
            subjectCoverage = coverage,
            edgeCutRatio = edgeCut,
            balanceDelta = balance,
            rules = rules,
            diagnosis = diagnose(rules, tilt, subjectX, subjectY, total),
            suggestedCrop = suggestCrop(subjectX, subjectY, width, height),
            width = width,
            height = height,
            horizonY = tiltResult.second,
            framing = suggestFraming(sal, gw, gh, subjectX, subjectY, tilt, width, height, subjectBox),
            subjectBox = subjectBox
        )
    }

    // ==================== 打分细则 ====================

    /**
     * 搜索"最好的取景框"。
     *
     * 做法是穷举 + 打分，而不是让模型直接给框：
     *   · 候选：5 档大小（100%…60%）× 9 个锚点（中心 + 三分点 + 主体附近）
     *   · 打分：框内显著性质量（主体有没有进来）、主体在框内的三分贴合度、
     *          框是否越界、框边缘是否切到强主体
     *   · 只在比"整幅全收"高至少 4 分时才建议裁剪，否则别折腾用户
     *
     * 为什么不用模型给框：端上要 10fps 出结果，云端 2 秒才回一次；
     * 模型更适合做"这画面该往哪个方向裁"的复核（见 coach 接口），
     * 具体像素框交给这里的确定性搜索，两者互补。
     */
    private fun suggestFraming(
        sal: FloatArray,
        gw: Int,
        gh: Int,
        subjectX: Float,
        subjectY: Float,
        tilt: Float,
        width: Int,
        height: Int,
        subjectBox: CropRect? = null
    ): FramingSuggestion? {
        if (gw < 8 || gh < 8) return null
        val frameAspect = width.toFloat() / height.coerceAtLeast(1)

        // 强主体阈值 + 强主体总量：没有明确主体就不该给"裁哪儿"的建议
        var salMeanAcc = 0f
        var salMax = 0f
        for (v in sal) {
            salMeanAcc += v
            if (v > salMax) salMax = v
        }
        val salMean = salMeanAcc / max(1, sal.size)
        val strongThreshold = salMean + 0.6f * (salMax - salMean)
        if (salMax <= salMean * 1.2f) return null

        var bestScore = -1f
        var best: FloatArray? = null
        var bestZoom = 1f

        val scales = floatArrayOf(1f, 0.9f, 0.8f, 0.7f, 0.6f)
        val anchorsX = floatArrayOf(0.5f, 1f / 3f, 2f / 3f)
        val anchorsY = floatArrayOf(0.5f, 1f / 3f, 2f / 3f)

        for (scale in scales) {
            val w = scale
            // 归一化坐标里"同比例"就等于 w == h（帧和照片是同一比例）
            val h = scale
            val candidates = ArrayList<FloatArray>(12)
            // 锚点：让主体落在框内的三分点/中心
            for (ax in anchorsX) {
                for (ay in anchorsY) {
                    candidates += floatArrayOf(ax, ay)
                }
            }
            // 主体附近
            candidates += floatArrayOf(subjectX, subjectY)
            candidates += floatArrayOf((subjectX + 0.5f) / 2f, (subjectY + 0.5f) / 2f)

            for (c in candidates) {
                var left = c[0] - w / 2f
                var top = c[1] - h / 2f
                left = left.coerceIn(0f, 1f - w)
                top = top.coerceIn(0f, 1f - h)
                val score = scoreFraming(
                    sal, gw, gh, left, top, w, h, subjectX, subjectY, tilt, strongThreshold
                ) + subjectBoxBonus(subjectBox, left, top, w)
                if (score > bestScore) {
                    bestScore = score
                    best = floatArrayOf(left, top, w, h)
                    bestZoom = (1f / w).coerceIn(1f, 3.2f)
                }
            }
        }

        val rect = best ?: return null
        // 整幅全收的基线分：不裁剪就没必要建议
        val baseline = scoreFraming(
            sal, gw, gh, 0f, 0f, 1f, 1f, subjectX, subjectY, tilt, strongThreshold
        ) + subjectBoxBonus(subjectBox, 0f, 0f, 1f)
        val gain = (bestScore - baseline).toInt()
        if (gain < 4 || rect[2] > 0.985f) return null

        val reason = when {
            bestZoom >= 2.2f -> "主体偏小，走近或放大到 ${"%.1f".format(bestZoom)}× 更有冲击力"
            bestZoom >= 1.4f -> "收一点更干净，放大到 ${"%.1f".format(bestZoom)}×"
            else -> "轻微裁切即可，主体位置更稳"
        }
        // 倍率取到 0.1，并且框宽跟着倍率走：
        // 否则会出现"建议 1.4285715×"这种数字，框和实际画面也对不上
        val snappedZoom = (kotlin.math.round(bestZoom * 10f) / 10f).coerceIn(1f, 3.2f)
        val snappedSide = (1f / snappedZoom)
        val cx = (rect[0] + rect[2] / 2f).coerceIn(snappedSide / 2f, 1f - snappedSide / 2f)
        val cy = (rect[1] + rect[3] / 2f).coerceIn(snappedSide / 2f, 1f - snappedSide / 2f)
        val left2 = cx - snappedSide / 2f
        val top2 = cy - snappedSide / 2f

        return FramingSuggestion(
            left = left2,
            top = top2,
            right = left2 + snappedSide,
            bottom = top2 + snappedSide,
            zoom = snappedZoom,
            gain = gain,
            reason = reason
        )
    }

    /**
     * 主体完整性加分/扣分。
     *
     * 端上原来的打分只看"主体质心"，所以会出现"框把主体切了一半但分数还很高"。
     * 现在用强显著像素的外接框来判断：
     *   · 主体框完整落在候选框内 → +12（该框值得推荐）
     *   · 主体框被切掉一部分 → -18（宁可别裁）
     */
    private fun subjectBoxBonus(box: CropRect?, left: Float, top: Float, side: Float): Float {
        if (box == null) return 0f
        val right = left + side
        val bottom = top + side
        val inside = box.left >= left - 0.005f && box.top >= top - 0.005f &&
            box.right <= right + 0.005f && box.bottom <= bottom + 0.005f
        if (inside) return 12f
        // 交叠比例：切得越多扣得越狠
        val interW = (minOf(right, box.right) - maxOf(left, box.left)).coerceAtLeast(0f)
        val interH = (minOf(bottom, box.bottom) - maxOf(top, box.top)).coerceAtLeast(0f)
        val inter = interW * interH
        val boxArea = (box.right - box.left) * (box.bottom - box.top)
        if (boxArea <= 1e-5f) return 0f
        val kept = (inter / boxArea).coerceIn(0f, 1f)
        return if (kept >= 0.98f) 12f else -18f * (1f - kept)
    }

    /** 给一个候选框打分：0..100，越高越"值得框" */
    private fun scoreFraming(
        sal: FloatArray,
        gw: Int,
        gh: Int,
        left: Float,
        top: Float,
        w: Float,
        h: Float,
        subjectX: Float,
        subjectY: Float,
        tilt: Float,
        strongThreshold: Float
    ): Float {
        var inside = 0f
        var total = 0f
        for (y in 0 until gh) {
            val ny = (y + 0.5f) / gh
            for (x in 0 until gw) {
                val v = sal[y * gw + x]
                // 只算强主体：地平线那种细长边裁掉不可惜，不该阻止建议
                if (v < strongThreshold) continue
                total += v
                val nx = (x + 0.5f) / gw
                if (nx in left..(left + w) && ny in top..(top + h)) inside += v
            }
        }
        if (total <= 0f) return 0f
        val keep = inside / total                     // 主体有没有被框进来
        // 关键项：主体在框内的"浓度"。全幅全收浓度恒为 1，
        // 收紧取景会把浓度顶到 2 以上，这样"裁得准"才真的能赢过"什么都不裁"。
        val density = (keep / (w * h)).coerceIn(0f, 2f)
        // 主体在框内的相对位置：越接近三分点越好
        val relX = (subjectX - left) / w
        val relY = (subjectY - top) / h
        val thirdsX = minOf(abs(relX - 1f / 3f), abs(relX - 2f / 3f))
        val thirdsY = minOf(abs(relY - 1f / 3f), abs(relY - 2f / 3f))
        val thirds = (1f - (thirdsX + thirdsY) / 0.6f).coerceIn(0f, 1f)

        val horizonInside = if (tilt == 0f) 0.5f else 1f
        val sizeBonus = if (w in 0.62f..0.94f) 1f else 0.7f

        return (density * 45f + thirds * 25f + horizonInside * 10f + sizeBonus * 10f + keep * 10f)
    }

    /** 主体离最近的"三分交叉点"有多近；同时给"居中对称"留了活路 */
    private fun thirdsScore(x: Float, y: Float): Int {
        val points = floatArrayOf(1f / 3f, 2f / 3f)
        var best = Float.MAX_VALUE
        for (px in points) {
            for (py in points) {
                val d = hypot((x - px).toDouble(), (y - py).toDouble()).toFloat()
                if (d < best) best = d
            }
        }
        // 离交叉点 0.02 满分，0.18 归零
        val atPoint = (1f - (best - 0.02f) / 0.16f).coerceIn(0f, 1f)
        // 居中构图也算合格（很多对称题材就该居中）
        val centered = (1f - hypot((x - 0.5f).toDouble(), (y - 0.5f).toDouble()).toFloat() / 0.14f)
            .coerceIn(0f, 1f) * 0.82f
        return (max(atPoint, centered) * 100f).roundToInt()
    }

    private fun levelScore(tilt: Float): Int {
        val a = abs(tilt)
        return when {
            a <= 0.4f -> 100
            a <= 1.0f -> 92
            a <= 2.0f -> 74
            a <= 4.0f -> 52
            a <= 7.0f -> 30
            else -> 12
        }
    }

    private fun subjectScore(coverage: Float): Int = when {
        coverage in 0.06f..0.30f -> 100        // 主体不过大不过小
        coverage < 0.06f -> (coverage / 0.06f * 100f).roundToInt().coerceIn(20, 100)
        else -> (100 - (coverage - 0.30f) * 220f).roundToInt().coerceIn(0, 100)
    }

    private fun thirdsDetail(x: Float, y: Float, score: Int): String {
        val label = when {
            score >= 85 -> "主体落在三分交叉点附近"
            score >= 60 -> "主体接近三分点，稍移一点更稳"
            else -> "主体偏离三分点（当前约 ${(x * 100).toInt()}% / ${(y * 100).toInt()}%）"
        }
        return label
    }

    private fun levelDetail(tilt: Float): String = when {
        abs(tilt) <= 0.4f -> "画面水平，没有可察觉的倾斜"
        tilt > 0 -> "画面右边偏低约 ${"%.1f".format(tilt)}°，建议逆时针回正"
        else -> "画面左边偏低约 ${"%.1f".format(-tilt)}°，建议顺时针回正"
    }

    private fun balanceDetail(delta: Float): String = when {
        abs(delta) <= 0.12f -> "左右视觉重量平衡"
        delta > 0 -> "右侧偏重，左边略空"
        else -> "左侧偏重，右边略空"
    }

    private fun edgeDetail(edgeCut: Float): String = when {
        edgeCut <= 0.10f -> "主体没有被边框切到"
        edgeCut <= 0.22f -> "主体贴近边框，注意别切到关键部位"
        else -> "主体压到边缘（${(edgeCut * 100).toInt()}% 的显著像素贴边）"
    }

    private fun subjectDetail(coverage: Float): String = when {
        coverage < 0.04f -> "主体不明显，画面偏散"
        coverage <= 0.30f -> "主体尺度合适"
        else -> "主体占比偏大，可退半步留出呼吸空间"
    }

    private fun diagnose(
        rules: List<ComposeRule>,
        tilt: Float,
        x: Float,
        y: Float,
        total: Int
    ): String {
        val weakest = rules.minByOrNull { it.score } ?: return "构图良好"
        val head = when {
            total >= 85 -> "构图很稳："
            total >= 70 -> "构图可用，还能再收一收："
            else -> "构图需要调整："
        }
        val advice = when (weakest.key) {
            "level" -> "先把地平线回正（建议 ${"%.1f".format(-tilt)}°）"
            "thirds" -> "把主体往最近的交叉点挪一点（当前 ${(x * 100).toInt()}% / ${(y * 100).toInt()}%）"
            "balance" -> "用留白或次要元素把另一侧配平"
            "edge" -> "主体太贴边，裁切时给它留出空间"
            else -> "调整主体大小，让画面有呼吸感"
        }
        return "$head${weakest.label}最弱（${weakest.score} 分），$advice。"
    }

    /**
     * 建议裁剪：保持原图比例，把主体推到最近的三分点上。
     * 只有在"移动幅度小于画面 18%"时才给建议，否则宁可不裁。
     */
    private fun suggestCrop(x: Float, y: Float, width: Int, height: Int): CropRect? {
        val aspect = width.toFloat() / height.toFloat()
        val cropW = 1f
        val cropH = 1f
        val targetX = if (x < 0.5f) 1f / 3f else 2f / 3f
        val targetY = if (y < 0.5f) 1f / 3f else 2f / 3f
        val dx = (x - targetX).coerceIn(-0.18f, 0.18f)
        val dy = (y - targetY).coerceIn(-0.18f, 0.18f)
        if (abs(dx) < 0.03f && abs(dy) < 0.03f) return null
        var left = (dx * cropW).coerceIn(0f, 1f - cropW)
        var top = (dy * cropH).coerceIn(0f, 1f - cropH)
        left = left.coerceIn(0f, 1f - cropW)
        top = top.coerceIn(0f, 1f - cropH)
        val rect = CropRect(left, top, left + cropW, top + cropH)
        // 比例不变时裁剪并不能移动主体，这里改成"收窄另一侧"：
        // 保持原比例，裁掉主体对侧的一条，让主体更靠近三分线
        if (aspect > 0) {
            val shrink = min(abs(dx), 0.16f) * 2f
            if (shrink > 0.02f) {
                val r = if (dx > 0) {
                    CropRect(0f, 0f, 1f - shrink, 1f)
                } else {
                    CropRect(shrink, 0f, 1f, 1f)
                }
                return r
            }
        }
        return rect.takeIf { it.isValid }
    }

    /**
     * 倾角检测：直线累加（Radon 思路）。
     *
     * 为什么不用"逐像素梯度方向直方图"：
     *   数字图像里 3° 的斜边其实是**阶梯**——每 19 个像素才下 1 行。
     *   每一级台阶内部是一条水平边，梯度方向是"正竖直"，直方图峰值就落在 0°，
     *   于是小角度倾斜会被判成"完全水平"。这是量化误差，不是噪声。
     *
     * 换个问法就稳了：假设画面有条倾角 θ 的直线，把所有强边按 (y - x·tanθ)
     * 归桶——真的对上了，质量会挤进一两个桶（峰值高）；角度不对，质量摊平。
     * 峰值最高的那个 θ 就是地平线的倾角，对阶梯边同样成立。
     *
     * 返回单位：度。正值表示"右边偏低"（顺着 x 增大 y 也增大）。
     */
    private fun detectTilt(gmag: FloatArray, gw: Int, gh: Int): Pair<Float, Float> {
        // 只拿强边参与累加：数量可控，且不容易被纹理带偏
        var mean = 0f
        for (v in gmag) mean += v
        mean /= max(1, gmag.size)
        var variance = 0f
        for (v in gmag) {
            val d = v - mean
            variance += d * d
        }
        val std = sqrt(variance / max(1, gmag.size))
        val threshold = max(0.06f, mean + std * 0.9f)

        val xs = ArrayList<Int>(4096)
        val ys = ArrayList<Int>(4096)
        val ms = ArrayList<Float>(4096)
        for (y in 1 until gh - 1) {
            for (x in 1 until gw - 1) {
                val m = gmag[y * gw + x]
                if (m >= threshold) {
                    xs += x
                    ys += y
                    ms += m
                }
            }
        }
        if (xs.size < 24) return 0f to 0.5f

        val maxAngle = 12f
        val binWidth = 0.5f
        val steps = (maxAngle * 2 / binWidth).toInt() + 1           // 49 个候选
        val bucketCount = gh + (gw * kotlin.math.tan(Math.toRadians(maxAngle.toDouble()))).toInt() + 4
        val offset = (bucketCount - gh) / 2f

        var bestAngle = 0f
        var bestPeak = 0f
        var secondPeakAvg = 0f
        var bestOffset = gh / 2f
        val peaks = FloatArray(steps)

        for (step in 0 until steps) {
            val angle = -maxAngle + step * binWidth
            val slope = kotlin.math.tan(Math.toRadians(angle.toDouble())).toFloat()
            val buckets = FloatArray(bucketCount)
            for (i in xs.indices) {
                val idx = (ys[i] - xs[i] * slope + offset).roundToInt()
                if (idx in 0 until bucketCount) buckets[idx] += ms[i]
            }
            // 峰值 + 均值：峰值体现"直线有多直"，均值体现"整体是否都倾向这个角度"
            var peak = 0f
            var peakIndex = 0
            var sum = 0f
            for (i in buckets.indices) {
                val v = buckets[i]
                if (v > peak) {
                    peak = v
                    peakIndex = i
                }
                sum += v
            }
            peaks[step] = peak
            if (peak > bestPeak) {
                bestPeak = peak
                bestAngle = angle
                bestOffset = peakIndex - offset
                secondPeakAvg = sum / bucketCount
            }
        }

        // 峰值不突出说明画面里没有可信的直线（纯纹理、星空、水面）
        if (bestPeak <= 0f || bestPeak < secondPeakAvg * 2.2f) return 0f to 0.5f

        // 抛物线插值到 0.1°
        val index = ((bestAngle + maxAngle) / binWidth).roundToInt().coerceIn(1, steps - 2)
        val left = peaks[index - 1]
        val mid = peaks[index]
        val right = peaks[index + 1]
        val denom = (left - 2 * mid + right)
        val delta = if (abs(denom) < 1e-6f) 0f else 0.5f * (left - right) / denom
        val refined = bestAngle + delta.coerceIn(-0.5f, 0.5f) * binWidth

        // 地平线中心处的 y：线方程 y = offset + x·slope，在 x = 中心 处取值
        val slope = kotlin.math.tan(Math.toRadians(refined.toDouble())).toFloat()
        val yAtCenter = bestOffset + (gw / 2f) * slope
        val horizonY = (yAtCenter / gh).coerceIn(0.02f, 0.98f)
        return (if (abs(refined) < 0.2f) 0f else refined) to horizonY
    }

    private fun emptyReport(width: Int, height: Int) = CompositionReport(
        score = 0,
        tiltDegrees = 0f,
        subjectX = 0.5f,
        subjectY = 0.5f,
        subjectCoverage = 0f,
        edgeCutRatio = 0f,
        balanceDelta = 0f,
        rules = emptyList(),
        diagnosis = "无法分析这张图",
        suggestedCrop = null,
        width = width,
        height = height
    )
}

/**
 * 把构图建议落到像素上。
 * 纠偏与裁剪分开做，用户可以只回正、只裁剪，或者一键全上。
 */
object CompositionOps {

    /** 旋转上限：超过 8° 的"倾斜"多半是拍的就是斜构图，不该强行掰直 */
    private const val MAX_STRAIGHTEN = 8f

    fun apply(
        src: Bitmap,
        report: CompositionReport,
        straighten: Boolean,
        crop: Boolean
    ): Bitmap {
        var out = src
        if (straighten && report.needsStraighten) {
            out = straighten(out, report.tiltDegrees)
        }
        if (crop) {
            report.suggestedCrop?.let { rect ->
                out = crop(out, rect)
            }
        }
        return out
    }

    /** 反向旋转回正，并裁掉旋转产生的空角 */
    fun straighten(src: Bitmap, tiltDegrees: Float): Bitmap {
        val angle = (-tiltDegrees).coerceIn(-MAX_STRAIGHTEN, MAX_STRAIGHTEN)
        if (abs(angle) < 0.05f) return src
        val matrix = Matrix().apply { postRotate(angle) }
        val rotated = Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)

        val rad = Math.toRadians(angle.toDouble())
        val c = abs(cos(rad)).toFloat()
        val s = abs(sin(rad)).toFloat()
        val w = src.width.toFloat()
        val h = src.height.toFloat()
        // 旋转后能内接的、与原图同比例的最大矩形
        val scale = min(
            (w * c - h * s) / max(1f, w),
            (h * c - w * s) / max(1f, h)
        ).coerceIn(0.55f, 1f)
        val cw = (w * scale).roundToInt().coerceAtLeast(1)
        val ch = (h * scale).roundToInt().coerceAtLeast(1)
        val left = (rotated.width - cw) / 2
        val top = (rotated.height - ch) / 2
        if (cw <= 0 || ch <= 0 || left < 0 || top < 0 ||
            left + cw > rotated.width || top + ch > rotated.height
        ) {
            return rotated
        }
        val cropped = Bitmap.createBitmap(rotated, left, top, cw, ch)
        if (cropped !== rotated) rotated.recycle()
        return cropped
    }

    /** 按归一化矩形裁剪 */
    fun crop(src: Bitmap, rect: CropRect): Bitmap {
        val l = (rect.left.coerceIn(0f, 1f) * src.width).toInt()
        val t = (rect.top.coerceIn(0f, 1f) * src.height).toInt()
        val r = (rect.right.coerceIn(0f, 1f) * src.width).toInt()
        val b = (rect.bottom.coerceIn(0f, 1f) * src.height).toInt()
        val w = (r - l).coerceAtLeast(1)
        val h = (b - t).coerceAtLeast(1)
        if (w == src.width && h == src.height) return src
        return Bitmap.createBitmap(src, l.coerceIn(0, src.width - 1), t.coerceIn(0, src.height - 1), w, h)
    }
}