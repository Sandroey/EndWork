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
    val subjectBox: CropRect? = null,
    /** 纯色、遮挡或暗噪声不能作为可拍或自动变焦的依据。 */
    val hasDetail: Boolean = true,
    val portrait: PortraitTarget? = null
) {
    val needsStraighten: Boolean get() = abs(tiltDegrees) >= 0.8f
    val isGood: Boolean get() = score >= 78
}

object CompositionAnalyzer {

    /** 分析用的目标网格长边：统计量不需要全分辨率 */
    private const val GRID_LONG_EDGE = 192

    fun analyze(pixels: IntArray, width: Int, height: Int, seekDetail: Boolean = false): CompositionReport {
        if (width < 8 || height < 8 || width.toLong() * height > pixels.size) {
            return emptyReport(width, height)
        }
        val step = max(1, (max(width, height) + GRID_LONG_EDGE / 2) / GRID_LONG_EDGE)
        val gw = width / step
        val gh = height / step
        if (gw < 4 || gh < 4) return emptyReport(width, height)

        val luma = FloatArray(gw * gh)
        val sat = FloatArray(gw * gh)
        for (y in 0 until gh) {
            for (x in 0 until gw) {
                // 低通后再降采样，避免一像素的位移改变条纹、文字边缘的采样相位。
                val index = y * step * width + x * step
                val p = pixels[index]
                var r = (p shr 16) and 255
                var g = (p shr 8) and 255
                var b = p and 255
                if (step > 1) {
                    val otherX = index + step - 1
                    val nextRow = (step - 1) * width
                    val p1 = pixels[otherX]
                    val p2 = pixels[index + nextRow]
                    val p3 = pixels[otherX + nextRow]
                    r = (r + ((p1 shr 16) and 255) + ((p2 shr 16) and 255) + ((p3 shr 16) and 255)) / 4
                    g = (g + ((p1 shr 8) and 255) + ((p2 shr 8) and 255) + ((p3 shr 8) and 255)) / 4
                    b = (b + (p1 and 255) + (p2 and 255) + (p3 and 255)) / 4
                }
                val i = y * gw + x
                luma[i] = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
                val mx = max(r, max(g, b))
                val mn = min(r, min(g, b))
                sat[i] = (mx - mn) / 255f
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
        val horizontal = FloatArray(gw * gh)
        for (y in 1 until gh - 1) {
            for (x in 1 until gw - 1) {
                fun l(dx: Int, dy: Int) = smooth[(y + dy) * gw + (x + dx)]
                val gx = (l(1, -1) + 2 * l(1, 0) + l(1, 1)) - (l(-1, -1) + 2 * l(-1, 0) + l(-1, 1))
                val gy = (l(-1, 1) + 2 * l(0, 1) + l(1, 1)) - (l(-1, -1) + 2 * l(0, -1) + l(1, -1))
                gmag[y * gw + x] = hypot(gx, gy)
                if (abs(gy) > 1.8f * abs(gx)) horizontal[y * gw + x] = abs(gy)
            }
        }

        // 暗部的色噪和整片高饱和背景不能当作主体。先检查绝对对比度，
        // 再按画面内的色差、梯度做显著性加权，压低贯穿全幅的水平边。
        val meanMag = gmag.average().toFloat()
        val meanSat = sat.average().toFloat()
        val hasDetail = gmag.count { it > 0.11f } >= max(12, gmag.size / 800)
        if (!hasDetail) return emptyReport(width, height).copy(diagnosis = "画面细节不足，试试补光或换个角度")
        val tiltResult = detectTilt(horizontal, gw, gh)
        val tilt = tiltResult.first
        val slope = kotlin.math.tan(Math.toRadians(tilt.toDouble())).toFloat()
        val sal = FloatArray(gw * gh)
        var salMax = 0f
        var salSum = 0f
        for (y in 0 until gh) {
            for (x in 0 until gw) {
                val i = y * gw + x
                val onLine = tiltResult.third &&
                    abs(y - tiltResult.second * gh - (x - gw / 2f) * slope) <= 2.6f
                val edge = ((gmag[i] - 0.045f) / max(0.28f, 3f * meanMag)).coerceIn(0f, 1f)
                val color = ((sat[i] - meanSat - 0.025f) * 3f).coerceIn(0f, 1f)
                val v = (if (onLine) 0.06f else 0.72f) * edge + 0.28f * color
                sal[i] = v
                salMax = max(salMax, v)
                salSum += v
            }
        }
        val salMean = salSum / sal.size

        var cx = 0f
        var cy = 0f
        var wsum = 0f
        var edgeMass = 0f
        var strongMass = 0f
        // 用强显著像素的边缘分布排除孤立噪点，避免一粒噪点把外接框撑到画面边缘。
        val massX = FloatArray(gw)
        val massY = FloatArray(gh)
        val strongThreshold = max(0.22f, salMean + 0.6f * (salMax - salMean))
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
                    massX[x] += v
                    massY[y] += v
                    if (x < edgeBandX || x >= gw - edgeBandX || y < edgeBandY || y >= gh - edgeBandY) {
                        edgeMass += v
                    }
                }
            }
        }
        val centerX = if (wsum > 1e-5f) cx / wsum else 0.5f
        val centerY = if (wsum > 1e-5f) cy / wsum else 0.5f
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

        fun extent(mass: FloatArray, fromStart: Boolean): Float {
            var tail = 0f
            for (i in if (fromStart) mass.indices else mass.indices.reversed()) {
                tail += mass[i]
                if (tail > strongMass * 0.015f) {
                    return ((i + (if (fromStart) -1.5f else 2.5f)) / mass.size).coerceIn(0f, 1f)
                }
            }
            return if (fromStart) 0f else 1f
        }
        val bounds = if (strongMass >= max(8f, gw * gh * 0.0006f)) {
            CropRect(extent(massX, true), extent(massY, true), extent(massX, false), extent(massY, false))
        } else null

        // 杂乱背景的高频点往往覆盖整张照片。仅在有一个明显占优的连通区域时局部化。
        val focus = if (bounds != null && max(bounds.width, bounds.height) > (if (seekDetail) 0.68f else 0.78f)) {
            dominantRegion(sal, gw, gh, seekDetail)
        } else null
        val subjectBox = focus ?: bounds
        // 连通区域决定候选裁切，整体显著性质心用于跨帧稳定性判断。
        val subjectX = centerX
        val subjectY = centerY

        // ---------- 规则打分 ----------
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

        val framing = subjectBox?.let {
            suggestFraming(sal, gw, gh, subjectX, subjectY, it, strongThreshold, strongMass, focus != null, seekDetail)
        }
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
            suggestedCrop = framing?.let { CropRect(it.left, it.top, it.right, it.bottom) },
            width = width,
            height = height,
            horizonY = tiltResult.second,
            framing = framing,
            subjectBox = subjectBox
        )
    }

    /** 在粗网格上找显著性密集的连通块，拒绝重复纹理、多个同样突出的目标和细长边。 */
    private fun dominantRegion(sal: FloatArray, w: Int, h: Int, seekDetail: Boolean): CropRect? {
        val cols = (w / 8).coerceIn(6, 24)
        val rows = (h / 8).coerceIn(6, 24)
        val cells = FloatArray(cols * rows)
        val count = IntArray(cells.size)
        for (y in 0 until h) for (x in 0 until w) {
            val index = y * rows / h * cols + x * cols / w
            val v = sal[y * w + x]
            cells[index] += v * v
            count[index]++
        }
        for (i in cells.indices) cells[i] /= count[i].coerceAtLeast(1)
        val mean = cells.average().toFloat()
        val peak = cells.maxOrNull() ?: return null
        val detail = if (seekDetail) detailRegion(cells, cols, rows, mean) else null
        if (peak < max(0.028f, mean * 1.85f)) return detail
        // 对边缘高频背景减权。未经加权的数据仍用于末尾的全局保留率校验。
        for (i in cells.indices) {
            val dx = (i % cols + 0.5f) / cols - 0.5f
            val dy = (i / cols + 0.5f) / rows - 0.5f
            cells[i] *= max(0.22f, 1f - 2.8f * (dx * dx + dy * dy))
        }
        val threshold = mean + 0.36f * ((cells.maxOrNull() ?: return null) - mean).coerceAtLeast(0.015f)
        val queue = IntArray(cells.size)
        var best: CropRect? = null
        var largest = 0f
        var total = 0f
        for (i in cells.indices) {
            if (cells[i] < threshold) continue
            var head = 0
            var tail = 1
            queue[0] = i
            var mass = cells[i] - mean
            cells[i] = 0f
            var x0 = cols
            var x1 = 0
            var y0 = rows
            var y1 = 0
            while (head < tail) {
                val p = queue[head++]
                val x = p % cols
                val y = p / cols
                x0 = min(x0, x)
                x1 = max(x1, x)
                y0 = min(y0, y)
                y1 = max(y1, y)
                for (yy in max(0, y - 1)..min(rows - 1, y + 1)) {
                    for (xx in max(0, x - 1)..min(cols - 1, x + 1)) {
                        val next = yy * cols + xx
                        if (cells[next] < threshold) continue
                        queue[tail++] = next
                        mass += cells[next] - mean
                        cells[next] = 0f
                    }
                }
            }
            total += mass
            if (mass > largest && tail >= 3 && x1 > x0 && y1 > y0) {
                largest = mass
                best = CropRect(
                    max(0f, (x0 - 0.45f) / cols), max(0f, (y0 - 0.45f) / rows),
                    min(1f, (x1 + 1.45f) / cols), min(1f, (y1 + 1.45f) / rows)
                )
            }
        }
        return best?.takeIf { largest > total * 0.55f && (!seekDetail || max(it.width, it.height) < 0.62f) } ?: detail
    }

    /** 多处景物相互竞争时，比较不同尺度内的细节和周围一圈的反差，选出局部视觉中心。
     * 需要横纵两个方向都有信息，不能把一整条地平线、等密度纹理或边角噪声当成放大目标。 */
    private fun detailRegion(cells: FloatArray, w: Int, h: Int, mean: Float): CropRect? {
        var best = 0.012f
        var result: CropRect? = null
        for (size in floatArrayOf(0.20f, 0.31f, 0.42f)) {
            val rx = (size * w / 2).roundToInt().coerceAtLeast(1)
            val ry = (size * h / 2).roundToInt().coerceAtLeast(1)
            for (y in ry + 1 until h - ry - 1) for (x in rx + 1 until w - rx - 1) {
                var inner = 0f
                var ring = 0f
                var rows = 0
                var cols = 0
                for (v in -ry - 1..ry + 1) for (u in -rx - 1..rx + 1) {
                    val value = cells[(y + v) * w + x + u]
                    if (abs(u) > rx || abs(v) > ry) ring += value
                    else {
                        inner += value
                        if (value > mean * 1.24f + 0.007f) {
                            rows = rows or (1 shl (ry + v))
                            cols = cols or (1 shl (rx + u))
                        }
                    }
                }
                if (rows.countOneBits() < max(2, ry) || cols.countOneBits() < max(2, rx)) continue
                inner /= (2 * rx + 1) * (2 * ry + 1)
                ring /= 4 * (rx + ry + 2)
                if (inner < mean * 1.18f || inner < ring * 1.16f) continue
                val distance = hypot((x + 0.5f) / w - 0.5f, (y + 0.5f) / h - 0.5f)
                val score = (inner - 0.65f * ring - 0.35f * mean) * (1f - distance) * sqrt(size)
                if (score <= best) continue
                best = score
                result = CropRect((x - rx).toFloat() / w, (y - ry).toFloat() / h,
                    (x + rx + 1f) / w, (y + ry + 1f) / h)
            }
        }
        return result
    }

    // ==================== 打分细则 ====================

    /**
     * 积分图让每个候选的主体保留率只需要四次查表。直接搜索相机能使用的倍率，
     * 对最终矩形检查留白和主体完整性，避免先打分后取整又把主体裁掉。
     */
    private fun suggestFraming(
        sal: FloatArray, gw: Int, gh: Int, subjectX: Float, subjectY: Float,
        box: CropRect, strongThreshold: Float, strongMass: Float, localized: Boolean, seekDetail: Boolean
    ): FramingSuggestion? {
        // 整幅纹理、细长的单条边、贴着画面边缘的主体均不自动收紧。
        if (max(box.width, box.height) > 0.78f || min(box.width, box.height) < 0.045f ||
            minOf(box.left, box.top, 1f - box.right, 1f - box.bottom) < 0.018f) return null

        val stride = gw + 1
        val integral = FloatArray(stride * (gh + 1))
        for (y in 0 until gh) {
            var row = 0f
            for (x in 0 until gw) {
                val mass = sal[y * gw + x]
                if (mass >= strongThreshold) row += mass
                integral[(y + 1) * stride + x + 1] = integral[y * stride + x + 1] + row
            }
        }
        fun retained(l: Float, t: Float, side: Float): Float {
            val x0 = (l * gw).roundToInt()
            val x1 = ((l + side) * gw).roundToInt()
            val y0 = (t * gh).roundToInt() * stride
            val y1 = ((t + side) * gh).roundToInt() * stride
            return (integral[y1 + x1] - integral[y1 + x0] - integral[y0 + x1] + integral[y0 + x0]) / strongMass
        }
        val bias = if (seekDetail) 0f else 0.2f
        val sx = (box.left + box.right) * 0.5f * (1 - bias) + subjectX * bias
        val sy = (box.top + box.bottom) * 0.5f * (1 - bias) + subjectY * bias
        val size = max(box.width, box.height)
        fun score(l: Float, t: Float, side: Float, kept: Float): Float {
            val x = (sx - l) / side
            val y = (sy - t) / side
            val thirds = hypot(min(abs(x - 1f / 3), abs(x - 2f / 3)), min(abs(y - 1f / 3), abs(y - 2f / 3)))
            val composition = min(thirds, hypot(x - 0.5f, y - 0.5f))
            val move = hypot(l + side / 2 - 0.5f, t + side / 2 - 0.5f)
            if (seekDetail) {
                // 先保证选中区域完整。允许用户平移到目标，不为省掉移动而退回全景。
                val target = if (localized) 0.55f else 0.62f
                return 100f - 78f * abs(size / side - target) - 52f * composition -
                    9f * hypot(x - 0.5f, y - 0.5f) + 9f * (1f - side) + 5f * (kept - side * side)
            }
            val densityGain = if (localized) 26f * (kept - side * side) else 0f
            return 100f + densityGain - 85f * composition - 42f * abs(size / side - 0.58f) -
                18f * move - 10f * (1f - side) + 28f * (1f - side) * (1f - size / 0.5f).coerceIn(0f, 1f)
        }
        val baseline = score(0f, 0f, 1f, 1f)
        var best = baseline + if (seekDetail) 0f else 4f
        var result: FramingSuggestion? = null
        for (zoom in floatArrayOf(1.1f, 1.2f, 1.3f, 1.4f, 1.5f, 1.6f, 1.7f, 1.8f, 2f, 2.2f, 2.4f)) {
            if (!seekDetail && (zoom > 1.7f || localized && zoom > 1.3f)) break
            val side = 1f / zoom
            val requiredMass = when {
                !localized -> 0.965f
                seekDetail -> side * side * 0.78f
                else -> max(0.68f, side * side + 0.035f)
            }
            val pad = side * 0.045f
            val xs = floatArrayOf((1f - side) / 2, sx - side / 2, sx - side / 3, sx - side * 2 / 3)
            val ys = floatArrayOf((1f - side) / 2, sy - side / 2, sy - side / 3, sy - side * 2 / 3)
            for (x in xs) for (y in ys) {
                val l = x.coerceIn(0f, 1f - side)
                val t = y.coerceIn(0f, 1f - side)
                if (box.left < l + pad || box.top < t + pad ||
                    box.right > l + side - pad || box.bottom > t + side - pad) continue
                val kept = retained(l, t, side)
                if (kept < requiredMass) continue
                val value = score(l, t, side, kept)
                if (value <= best) continue
                best = value
                result = FramingSuggestion(
                    l, t, l + side, t + side, zoom, (value - baseline).roundToInt(),
                    if (size < 0.25f) "主体偏小，适当拉近" else "收紧画面，保留主体周围的空间"
                )
            }
        }
        return result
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
    private fun detectTilt(gmag: FloatArray, gw: Int, gh: Int): Triple<Float, Float, Boolean> {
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
        val threshold = max(0.11f, mean + std * 1.2f)

        val xs = IntArray(gmag.size)
        val ys = IntArray(gmag.size)
        val ms = FloatArray(gmag.size)
        var count = 0
        for (y in 1 until gh - 1) {
            for (x in 1 until gw - 1) {
                val m = gmag[y * gw + x]
                if (m >= threshold) {
                    xs[count] = x
                    ys[count] = y
                    ms[count++] = m
                }
            }
        }
        val absent = Triple(0f, 0.5f, false)
        if (count < 24) return absent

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
            for (i in 0 until count) {
                val idx = (ys[i] - (xs[i] - gw / 2f) * slope + offset).roundToInt()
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
        if (bestPeak <= 0f || bestPeak < secondPeakAvg * 2.2f || abs(bestAngle) >= maxAngle) return absent

        // 抛物线插值到 0.1°
        val index = ((bestAngle + maxAngle) / binWidth).roundToInt().coerceIn(1, steps - 2)
        // 两个相隔较远的角度几乎同样可信时，不显示容易来回跳的地平线。
        if (peaks.indices.any { abs(it - index) >= 5 && peaks[it] >= bestPeak * 0.9f }) return absent
        val left = peaks[index - 1]
        val mid = peaks[index]
        val right = peaks[index + 1]
        val denom = (left - 2 * mid + right)
        val delta = if (abs(denom) < 1e-6f) 0f else 0.5f * (left - right) / denom
        val refined = bestAngle + delta.coerceIn(-0.5f, 0.5f) * binWidth

        // 局部轮廓也会产生尖峰，只有横跨至少半幅画面的线才显示水平提示。
        val slope = kotlin.math.tan(Math.toRadians(refined.toDouble())).toFloat()
        val supported = BooleanArray(gw)
        for (i in 0 until count) {
            if (abs(ys[i] - bestOffset - (xs[i] - gw / 2f) * slope) <= 1.5f) supported[xs[i]] = true
        }
        if (supported.count { it } < gw * 0.55f) return absent
        val horizonY = (bestOffset / gh).coerceIn(0.02f, 0.98f)
        return Triple(if (abs(refined) < 0.2f) 0f else refined, horizonY, true)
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
        height = height,
        hasDetail = false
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
