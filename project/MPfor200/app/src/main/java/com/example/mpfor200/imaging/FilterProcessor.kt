package com.example.mpfor200.imaging

import android.graphics.Bitmap
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * 影调滤镜（v2）。
 *
 * 旧版是「3×4 色矩阵 + Alpha 叠加」，问题有三个：
 *   1. 矩阵是线性变换，亮部直接裁到 255 —— 天空/灯牌成片死白，色相也跟着偏；
 *   2. 阴影染色与高光染色无法分离，所谓"青橙"只能靠通道混合凑出来；
 *   3. 饱和度按同一系数全图施加，暗部先掉色。
 *
 * 现在改成一条按亮度驱动的确定性管线（仍然是像素域、无随机性）：
 *
 *   亮度 Y → 影调曲线(曝光/伽马/S 曲线/黑点/高光肩部/褪色) → 按 Y 的比值缩放 RGB
 *          → 白平衡增益 → 饱和度 + 自然饱和度 → 分离色调（阴影/高光加权）
 *          → 按强度与原图混合 → 颗粒
 *
 * 保留 [PhotoStyle.ORIGINAL] 作为"原图"：直接返回同尺寸副本，不做任何像素运算。
 * 所有参数都是纯函数、可复现，JVM 单测直接跑 [apply] 的 IntArray 重载即可。
 *
 * 智能套用（v2.1）：
 *   整幅图统一按一个强度套滤镜，在"高光已经很亮"的画面里会把天空/灯牌推爆。
 *   现在会先把画面切成若干块，按每块的亮度与高光占比算一个 0..1 的"套用权重"：
 *     · 提亮类影调：块越亮、高光像素越多，权重越低（最亮处直接不套）；
 *     · 压暗类影调：已经死黑的块也不再继续压；
 *     · 权重在块与块之间做双线性插值，不会出现方块接缝。
 *   这套加权只影响"套多少"，不改变影调本身的形态，所以仍然是确定性的。
 */
object FilterProcessor {

    /** 分块的细度：短边大约切成这么多块（块边长至少 8px） */
    private const val GRID_TARGET = 48

    // Rec.709 亮度权重（与 ImageStats / ImageAnalyzer 保持同一套口径）
    private const val LUMA_R = 0.2126f
    private const val LUMA_G = 0.7152f
    private const val LUMA_B = 0.0722f

    /**
     * 一个影调的完整参数（都在 0..1 归一化域内）。
     *
     * 与旧版相比补上了真正影响质感的部分：
     *   · [shoulder] 高光肩部：亮部柔性压缩，不裁成死白；
     *   · [fade] / [blackPoint]：胶片褪色与莱卡式的深黑场；
     *   · [shadowTint] / [highlightTint]：按亮度加权的分离色调；
     *   · [vibrance]：按像素自身色度衰减，低饱和处补、高饱和处收。
     */
    private data class Look(
        /** 曝光，单位档（+1 ≈ 提亮一档） */
        val exposure: Float = 0f,
        /** >1 提亮中间调 */
        val gamma: Float = 1f,
        /** −1..1：正数做 S 曲线加对比，负数压平 */
        val contrast: Float = 0f,
        /** 0..0.15：黑场抬升（褪色） */
        val fade: Float = 0f,
        /** 0..0.1：黑点下压 */
        val blackPoint: Float = 0f,
        /** 0..0.9：高光肩部压缩强度 */
        val shoulder: Float = 0.25f,
        val wbR: Float = 1f,
        val wbG: Float = 1f,
        val wbB: Float = 1f,
        val saturation: Float = 1f,
        /** 0..1：自然饱和度（色度越低补得越多） */
        val vibrance: Float = 0f,
        val shadowTint: Int = 0xFF000000.toInt(),
        /** 0..0.35：阴影染色强度 */
        val shadowAmount: Float = 0f,
        val highlightTint: Int = 0xFFFFFFFF.toInt(),
        /** 0..0.35：高光染色强度 */
        val highlightAmount: Float = 0f
    )

    private val LOOKS: Map<PhotoStyle, Look> = mapOf(
        // 日系：空气感。微提亮、低反差、阴影偏青、高光带暖白。
        PhotoStyle.JAPANESE to Look(
            exposure = 0.16f, gamma = 1.05f, contrast = -0.10f, fade = 0.045f,
            shoulder = 0.36f, wbR = 1.00f, wbG = 1.01f, wbB = 1.04f,
            saturation = 0.86f, vibrance = 0.20f,
            shadowTint = 0xFF6FA9C4.toInt(), shadowAmount = 0.10f,
            highlightTint = 0xFFFFF4E6.toInt(), highlightAmount = 0.07f
        ),
        // 胶片：暖调、褪色黑场、青绿阴影 + 琥珀高光，带颗粒。
        PhotoStyle.FILM to Look(
            exposure = 0.04f, gamma = 1.02f, contrast = 0.10f, fade = 0.075f, blackPoint = 0.02f,
            shoulder = 0.30f, wbR = 1.05f, wbG = 1.00f, wbB = 0.94f,
            saturation = 0.88f, vibrance = 0.08f,
            shadowTint = 0xFF33514C.toInt(), shadowAmount = 0.12f,
            highlightTint = 0xFFFFD9A8.toInt(), highlightAmount = 0.11f
        ),
        // 通透：干净利落。加反差、偏冷、自然饱和度拉起来。
        PhotoStyle.CLEAR to Look(
            exposure = 0.03f, gamma = 1.01f, contrast = 0.20f,
            shoulder = 0.18f, wbR = 0.99f, wbG = 1.00f, wbB = 1.03f,
            saturation = 1.08f, vibrance = 0.28f
        ),
        // 电影：青橙分离。阴影压青、高光推暖，轻褪色。
        PhotoStyle.CINEMA to Look(
            exposure = -0.02f, contrast = 0.20f, fade = 0.03f,
            shoulder = 0.26f, wbR = 1.02f, wbG = 1.00f, wbB = 1.01f,
            saturation = 0.94f, vibrance = 0.06f,
            shadowTint = 0xFF1F4C5A.toInt(), shadowAmount = 0.20f,
            highlightTint = 0xFFFFB277.toInt(), highlightAmount = 0.16f
        ),
        // 暗调：压曝光、收饱和度、加深黑场，阴影偏冷蓝。
        // 之前饱和度压到 0.72、反差只加 0.14，出片偏"发灰"；
        // 现在把反差拉起来、保留一点自然饱和度，暗部才有层次而不是糊成一片。
        PhotoStyle.DARK to Look(
            exposure = -0.18f, gamma = 0.99f, contrast = 0.20f, fade = 0.015f, blackPoint = 0.05f,
            shoulder = 0.20f, wbR = 0.99f, wbG = 1.00f, wbB = 1.03f,
            saturation = 0.80f, vibrance = 0.10f,
            shadowTint = 0xFF223447.toInt(), shadowAmount = 0.18f
        ),
        // 莱卡：深黑场 + 暖高光。
        PhotoStyle.LEICA to Look(
            contrast = 0.22f, fade = 0.012f, blackPoint = 0.03f,
            shoulder = 0.28f, wbR = 1.02f, wbG = 1.00f, wbB = 0.98f,
            saturation = 0.94f, vibrance = 0.06f,
            shadowTint = 0xFF26303A.toInt(), shadowAmount = 0.09f,
            highlightTint = 0xFFFFF0D8.toInt(), highlightAmount = 0.09f
        ),
        // 富士：绿意通透。青绿阴影、饱和度与自然饱和度都提一点。
        PhotoStyle.FUJI to Look(
            exposure = 0.03f, gamma = 1.02f, contrast = 0.06f, fade = 0.02f,
            shoulder = 0.24f, wbR = 0.99f, wbG = 1.01f, wbB = 1.00f,
            saturation = 1.12f, vibrance = 0.22f,
            shadowTint = 0xFF2E5B4E.toInt(), shadowAmount = 0.10f,
            highlightTint = 0xFFF4FFF8.toInt(), highlightAmount = 0.05f
        ),
        // 哈苏：中性、柔和、动态范围大。几乎不染色，只做柔肩与轻微层次。
        // 上一版太"隐形"了（几乎和原图一样），这里把反差与自然饱和度各加一点，
        // 让"中画幅的层次"在缩略图对比里也能看出来。
        PhotoStyle.HASSEL to Look(
            exposure = 0.02f, contrast = 0.08f, fade = 0.02f,
            shoulder = 0.45f, wbR = 1.005f, wbG = 1.00f, wbB = 1.00f,
            saturation = 1.04f, vibrance = 0.10f
        )
    )

    /** 每个风格的 256 项查找表：影调曲线、亮度缩放比 + 偏移、分离色调增量 */
    private class Lut(val look: Look) {
        val scale = FloatArray(256)
        val offset = FloatArray(256)
        val shadowR = FloatArray(256)
        val shadowG = FloatArray(256)
        val shadowB = FloatArray(256)
        val highlightR = FloatArray(256)
        val highlightG = FloatArray(256)
        val highlightB = FloatArray(256)

        init {
            // 染色按"最大通道归一化"后再去均值：否则深色（比如 #33514C）会变成
            // 整体压暗而不是染色 —— 这是旧版分段染色最容易被忽略的坑。
            val shadowMax = maxOf(
                ((look.shadowTint shr 16) and 0xFF) / 255f,
                ((look.shadowTint shr 8) and 0xFF) / 255f,
                (look.shadowTint and 0xFF) / 255f,
            ).coerceAtLeast(0.001f)
            val highlightMax = maxOf(
                ((look.highlightTint shr 16) and 0xFF) / 255f,
                ((look.highlightTint shr 8) and 0xFF) / 255f,
                (look.highlightTint and 0xFF) / 255f,
            ).coerceAtLeast(0.001f)

            val sR = ((look.shadowTint shr 16) and 0xFF) / 255f / shadowMax - 0.5f
            val sG = ((look.shadowTint shr 8) and 0xFF) / 255f / shadowMax - 0.5f
            val sB = (look.shadowTint and 0xFF) / 255f / shadowMax - 0.5f
            val hR = ((look.highlightTint shr 16) and 0xFF) / 255f / highlightMax - 0.5f
            val hG = ((look.highlightTint shr 8) and 0xFF) / 255f / highlightMax - 0.5f
            val hB = (look.highlightTint and 0xFF) / 255f / highlightMax - 0.5f

            for (i in 0 until 256) {
                val x = i / 255f
                val y = toneCurve(x, look)
                // 用"输出亮度 / 输入亮度"缩放 RGB，色相与饱和度关系保持不变。
                // 比例夹在 [0.55, 1.85]：避免提亮时把暗部噪点放大成雪花。
                scale[i] = if (i == 0) 1f else (y / x).coerceIn(0.55f, 1.85f)
                // 纯比例缩放对纯黑无效（0 × 任何数仍是 0），褪色/抬黑场靠这个偏移补上
                offset[i] = y * 255f - i * scale[i]

                // 阴影权重在纯黑与高光两端都为 0，避免染色把黑场压低或拉灰
                val ws = (1f - y) * (1f - y) * (y * 3f).coerceAtMost(1f) * look.shadowAmount * 2f
                val wh = y * y * look.highlightAmount * 2f
                shadowR[i] = sR * ws * 255f
                shadowG[i] = sG * ws * 255f
                shadowB[i] = sB * ws * 255f
                highlightR[i] = hR * wh * 255f
                highlightG[i] = hG * wh * 255f
                highlightB[i] = hB * wh * 255f
            }
        }
    }

    private val luts = ConcurrentHashMap<PhotoStyle, Lut>()

    private fun lutOf(style: PhotoStyle): Lut =
        luts.computeIfAbsent(style) { Lut(LOOKS[it] ?: Look()) }

    /**
     * 影调曲线：输入输出都是 0..1。
     * 顺序固定为 黑点 → 曝光 → 伽马 → S 曲线 → 高光肩部 → 褪色，
     * 每一步都单调，因此整条曲线单调 —— 不会出现"越亮反而更暗"的色带。
     */
    private fun toneCurve(x: Float, look: Look): Float {
        var v = x.coerceIn(0f, 1f)
        if (look.blackPoint > 0f) {
            v = ((v - look.blackPoint) / (1f - look.blackPoint)).coerceAtLeast(0f)
        }
        if (look.exposure != 0f) v *= 2f.pow(look.exposure)
        if (look.gamma != 1f) v = v.pow(1f / look.gamma)
        if (look.contrast != 0f) {
            v = v.coerceIn(0f, 1f)
            val s = v * v * (3f - 2f * v) // smoothstep
            v += (s - v) * look.contrast
        }
        if (look.shoulder > 0f && v > 0.72f) {
            val over = v - 0.72f
            v = 0.72f + over / (1f + over * look.shoulder * 4.5f)
        }
        if (look.fade > 0f) v = look.fade + v * (1f - look.fade)
        return v.coerceIn(0f, 1f)
    }

    /**
     * 就地套用滤镜（纯像素运算，无 Android 依赖，可在 JVM 单测里直接跑）。
     *
     * 这个重载没有分块信息，按整幅统一强度处理（单测 / 离线脚本用）；
     * 拍摄与编辑链路走下面带 width/height 的智能版本。
     *
     * @param strength 0 = 原图，1 = 全强度
     */
    fun apply(
        pixels: IntArray,
        style: PhotoStyle,
        strength: Float = style.defaultStrength
    ) = apply(pixels, 0, 0, style, strength, adaptive = false)

    /**
     * 智能套用：分块计算"这一片套多少"。
     *
     * 提亮类影调在本来就亮的区块上会自动降权（最亮处权重为 0），
     * 压暗类影调在已经死黑的区块上同理；块与块之间双线性插值，不会出现方块接缝。
     *
     * @param width  像素宽度（与 [pixels] 匹配；<=0 或 [adaptive]=false 时整幅统一）
     * @param height 像素高度
     */
    fun apply(
        pixels: IntArray,
        width: Int,
        height: Int,
        style: PhotoStyle,
        strength: Float = style.defaultStrength,
        adaptive: Boolean = true
    ) {
        if (style == PhotoStyle.ORIGINAL) return
        val s = strength.coerceIn(0f, 1f)
        if (s <= 0.001f) return

        val lut = lutOf(style)
        val look = lut.look
        val weights = if (adaptive && width > 0 && height > 0 && width * height == pixels.size) {
            blockWeights(pixels, width, height, look, s)
        } else {
            null
        }

        if (weights == null) {
            for (i in pixels.indices) pixels[i] = grade(pixels[i], lut, look, s)
        } else {
            val block = weights.block
            val gh = weights.rows.size
            var i = 0
            for (y in 0 until height) {
                // 垂直方向每行只算一次：横向权重已经预展开成整行数组
                val fy = (y + 0.5f) / block - 0.5f
                val y0 = floor(fy).toInt().coerceIn(0, gh - 1)
                val y1 = (y0 + 1).coerceAtMost(gh - 1)
                val ty = (fy - y0).coerceIn(0f, 1f)
                val r0 = weights.rows[y0]
                val r1 = weights.rows[y1]
                for (x in 0 until width) {
                    // 像素级强度 = 全局强度 × 该块权重；权重 0 表示这块完全不套
                    val local = s * (r0[x] + (r1[x] - r0[x]) * ty)
                    if (local > 0.001f) pixels[i] = grade(pixels[i], lut, look, local)
                    i++
                }
            }
        }
    }

    /** 单像素调色：影调曲线 → 白平衡 → 饱和度 → 分离色调 → 按强度混合 */
    private fun grade(p: Int, lut: Lut, look: Look, s: Float): Int {
        val alpha = p ushr 24
        val r = (p shr 16) and 0xFF
        val g = (p shr 8) and 0xFF
        val b = p and 0xFF

        val y = LUMA_R * r + LUMA_G * g + LUMA_B * b
        val yi = y.toInt().coerceIn(0, 255)
        val sc = lut.scale[yi]
        val off = lut.offset[yi]

        var nr = r * look.wbR * sc + off + lut.shadowR[yi] + lut.highlightR[yi]
        var ng = g * look.wbG * sc + off + lut.shadowG[yi] + lut.highlightG[yi]
        var nb = b * look.wbB * sc + off + lut.shadowB[yi] + lut.highlightB[yi]

        // 亮度感知的饱和度：ny 是处理后的亮度，围绕它做缩放
        val ny = LUMA_R * nr + LUMA_G * ng + LUMA_B * nb
        val mx = maxOf(nr, maxOf(ng, nb))
        val mn = minOf(nr, minOf(ng, nb))
        val chroma = if (mx <= 1f) 0f else (mx - mn) / mx
        val sat = look.saturation + look.vibrance * (1f - chroma)
        nr = ny + (nr - ny) * sat
        ng = ny + (ng - ny) * sat
        nb = ny + (nb - ny) * sat

        val keep = 1f - s
        nr = nr.coerceIn(0f, 255f) * s + r * keep
        ng = ng.coerceIn(0f, 255f) * s + g * keep
        nb = nb.coerceIn(0f, 255f) * s + b * keep

        return (alpha shl 24) or
            (nr.toInt().coerceIn(0, 255) shl 16) or
            (ng.toInt().coerceIn(0, 255) shl 8) or
            nb.toInt().coerceIn(0, 255)
    }

    // ==================== 分块权重 ====================

    /**
     * 块权重表：横向已经展开成"每块行一整条 [w] 的权重"，
     * 逐像素只剩一次行间线性插值 —— 比每像素查 4 个块省掉一多半的除法与分支。
     */
    private class WeightMap(
        val rows: Array<FloatArray>,
        val block: Float
    )

    /**
     * 计算每个块的套用权重（0..1）。
     *
     * 判据只有两条，都是"这块本来就到了边界就别再推"：
     *   · 影调是提亮的：块越亮权重越低；预测输出要爆白、或块内高光像素多时进一步归零；
     *   · 影调是压暗的：已经死黑的块不再继续压。
     */
    private fun blockWeights(
        pixels: IntArray,
        w: Int,
        h: Int,
        look: Look,
        strength: Float
    ): WeightMap {
        val block = maxOf(8, minOf(w, h) / GRID_TARGET)
        val gw = (w + block - 1) / block
        val gh = (h + block - 1) / block
        val values = FloatArray(gw * gh)
        // 块统计隔点采样：足够判断"这片亮不亮"，成本降到 1/4
        val stride = 2

        for (by in 0 until gh) {
            val yEnd = minOf(h, (by + 1) * block)
            for (bx in 0 until gw) {
                val xEnd = minOf(w, (bx + 1) * block)
                var sum = 0f
                var n = 0
                var blown = 0
                var crushed = 0
                var yy = by * block
                while (yy < yEnd) {
                    val row = yy * w
                    var xx = bx * block
                    while (xx < xEnd) {
                        val p = pixels[row + xx]
                        val l = (LUMA_R * ((p shr 16) and 0xFF) +
                            LUMA_G * ((p shr 8) and 0xFF) +
                            LUMA_B * (p and 0xFF)) / 255f
                        sum += l
                        if (l > 0.92f) blown++
                        if (l < 0.08f) crushed++
                        n++
                        xx += stride
                    }
                    yy += stride
                }

                val mean = if (n == 0) 0f else sum / n
                val blownRatio = if (n == 0) 0f else blown.toFloat() / n
                val crushedRatio = if (n == 0) 0f else crushed.toFloat() / n

                val delta = toneCurve(mean, look) - mean
                var suppress = 0f

                // 接近纯白的区块（天空、灯牌、镜面高光）无论影调往哪个方向走都少套：
                // 提亮会爆、压暗会把它拉灰，两种都不是用户想要的。
                suppress = maxOf(suppress, smooth01((mean - 0.90f) / 0.08f) * 0.95f)
                suppress = maxOf(suppress, (blownRatio * 1.5f).coerceAtMost(1f))

                if (delta > 0.004f) {
                    // 提亮类：亮度超过 0.62 开始降权，0.92 附近基本不套
                    suppress = maxOf(suppress, smooth01((mean - 0.62f) / 0.30f) * 0.92f)
                    // 预测输出会爆白 → 直接压掉（strength 越大越早触发）
                    suppress = maxOf(
                        suppress,
                        smooth01((mean + delta * strength - 0.93f) / 0.07f)
                    )
                } else if (delta < -0.004f) {
                    // 压暗类：已经死黑的块不再继续压
                    suppress = maxOf(suppress, smooth01((0.10f - mean) / 0.10f) * 0.85f)
                    suppress = maxOf(suppress, (crushedRatio * 1.4f).coerceAtMost(1f))
                }
                values[by * gw + bx] = 1f - suppress.coerceIn(0f, 1f)
            }
        }

        // 横向展开：每个块行变成一整条与图像等宽的权重，逐像素只剩行间插值
        val blockF = block.toFloat()
        val invBlock = 1f / blockF
        val rows = Array(gh) { FloatArray(w) }
        for (gy in 0 until gh) {
            val row = rows[gy]
            val base = gy * gw
            for (x in 0 until w) {
                val fx = (x + 0.5f) * invBlock - 0.5f
                val x0 = floor(fx).toInt().coerceIn(0, gw - 1)
                val x1 = (x0 + 1).coerceAtMost(gw - 1)
                val tx = (fx - x0).coerceIn(0f, 1f)
                val v0 = values[base + x0]
                val v1 = values[base + x1]
                row[x] = v0 + (v1 - v0) * tx
            }
        }
        return WeightMap(rows, blockF)
    }

    private fun smooth01(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }

    /**
     * 应用滤镜，返回新位图（原图不被修改）。
     *
     * @param strength 0 = 原图，1 = 全强度（默认用风格自带的 defaultStrength）
     */
    fun apply(
        bitmap: Bitmap,
        style: PhotoStyle,
        strength: Float = style.defaultStrength
    ): Bitmap {
        val s = strength.coerceIn(0f, 1f)
        if (style == PhotoStyle.ORIGINAL || s <= 0.001f) {
            return bitmap.copy(Bitmap.Config.ARGB_8888, true)
        }

        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        apply(pixels, w, h, style, s, adaptive = true)

        // 颗粒只在强度足够高时叠加，且强度按比例缩放（固定种子，可复现）
        if (style.grainAmount > 0 && s > 0.35f) {
            ToneOps.grain(pixels, (style.grainAmount * s).roundToInt())
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out
    }

    /** 兼容旧签名：历史调用点传的是 0..7 的下标（-1 = 原图） */
    fun apply(bitmap: Bitmap, style: Int): Bitmap =
        apply(bitmap, PhotoStyle.fromIndex(style))

    /** 预览用：先降采样再套滤镜，避免在缩略图上做全尺寸运算 */
    fun applyPreview(
        bitmap: Bitmap,
        style: PhotoStyle,
        maxEdge: Int = 720,
        strength: Float = style.defaultStrength
    ): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= maxEdge) return apply(bitmap, style, strength)
        val scale = maxEdge.toFloat() / longest
        val scaled = Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * scale).toInt().coerceAtLeast(1),
            (bitmap.height * scale).toInt().coerceAtLeast(1),
            true
        )
        val filtered = apply(scaled, style, strength)
        if (filtered !== scaled) scaled.recycle()
        return filtered
    }

    /** 「原图」在 UI 上不需要渲染缩略图/滑杆 */
    fun isIdentity(style: PhotoStyle): Boolean = style == PhotoStyle.ORIGINAL
}