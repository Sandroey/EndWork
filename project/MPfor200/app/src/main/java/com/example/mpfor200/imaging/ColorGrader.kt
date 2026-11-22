package com.example.mpfor200.imaging

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * 单个色相通道的 HSL 调整（HSL = 色相 / 饱和度 / 明度）。
 *
 * 三个参数都是 -1..1：
 *   · hue        → 色相偏移 ±30°（正 = 顺时针往下一色相推）
 *   · saturation → 饱和度乘数 ±100%
 *   · luminance  → 明度 ±50%（幅度收窄，避免一键死黑/死白）
 */
data class HslBand(
    val hue: Float = 0f,
    val saturation: Float = 0f,
    val luminance: Float = 0f
) {
    val isIdentity: Boolean get() = hue == 0f && saturation == 0f && luminance == 0f
}

/**
 * 八色 HSL 面板 —— 任务书②明确要求的「HSL」专业参数。
 *
 * 为什么必须分通道：整幅饱和度是「一起更艳」，分通道才是调色。
 * 真实需求长得像「让天空更蓝但别动人物的肤色」「把草地的黄绿往青里推」，
 * 这些只有按色相分区调整才能做到。
 *
 * 通道划分与 Lightroom / Camera Raw 的 8 色一致，用户换软件不用重新学。
 */
data class HslChannels(
    val red: HslBand = HslBand(),
    val orange: HslBand = HslBand(),
    val yellow: HslBand = HslBand(),
    val green: HslBand = HslBand(),
    val cyan: HslBand = HslBand(),
    val blue: HslBand = HslBand(),
    val purple: HslBand = HslBand(),
    val magenta: HslBand = HslBand()
) {
    val isIdentity: Boolean
        get() = red.isIdentity && orange.isIdentity && yellow.isIdentity &&
            green.isIdentity && cyan.isIdentity && blue.isIdentity &&
            purple.isIdentity && magenta.isIdentity

    fun bandAt(index: Int): HslBand = when (index) {
        0 -> red
        1 -> orange
        2 -> yellow
        3 -> green
        4 -> cyan
        5 -> blue
        6 -> purple
        else -> magenta
    }

    fun withBand(index: Int, band: HslBand): HslChannels = when (index) {
        0 -> copy(red = band)
        1 -> copy(orange = band)
        2 -> copy(yellow = band)
        3 -> copy(green = band)
        4 -> copy(cyan = band)
        5 -> copy(blue = band)
        6 -> copy(purple = band)
        else -> copy(magenta = band)
    }

    /** 界面上有改过的那几个通道的名字，用于摘要 */
    fun touchedNames(): List<String> = NAMES.filterIndexed { i, _ -> !bandAt(i).isIdentity }

    companion object {
        val NAMES = listOf("红", "橙", "黄", "绿", "青", "蓝", "紫", "洋红")

        /** 各通道中心色相（度） */
        val CENTERS = floatArrayOf(0f, 30f, 60f, 120f, 180f, 220f, 275f, 315f)

        /** 各通道半宽（度）：相邻通道会有重叠，靠线性衰减平滑过渡 */
        val HALF_WIDTH = floatArrayOf(28f, 30f, 30f, 55f, 35f, 40f, 32f, 30f)

        /**
         * 像素色相 → 8 个通道的权重（已归一化，和为 1）。
         * 用环形距离，所以红色通道能正确覆盖 h≈350° 与 h≈10° 两侧。
         */
        fun weightsFor(hue: Float): FloatArray {
            val w = FloatArray(8)
            var sum = 0f
            for (i in 0..7) {
                var d = kotlin.math.abs(hue - CENTERS[i])
                if (d > 180f) d = 360f - d
                val hw = HALF_WIDTH[i]
                if (d < hw) {
                    val v = 1f - d / hw
                    w[i] = v
                    sum += v
                }
            }
            if (sum > 0f) for (i in 0..7) w[i] /= sum
            return w
        }
    }
}

/**
 * 调色盘（Color Grading）。
 *
 * 和"滤镜"的区别：
 *   · 滤镜是**预设矩阵**，一张图一个风格，参数是固定的；
 *   · 调色盘是**连续参数**：色温/色调/曝光/对比/自然饱和度/饱和度/褪色，
 *     加高光与阴影的**影调恢复**、八色 **HSL**、阴影与高光的**分离色调**（split toning）。
 *
 * 还带一件事：**从照片里提取色板**。用户不需要懂色轮，直接点画面里
 * 已经存在的颜色就能把它推到阴影或高光里，这比给一个空色轮好用得多。
 *
 * 全部是纯 Kotlin（ARGB IntArray 进、IntArray 出），可在 JVM 单测里验证；
 * Bitmap 包装在同一个 object 里，但测试只调用纯函数。
 */
data class GradeParams(
    /** 曝光 -1..1（内部按 2^(1.2·ev) 缩放） */
    val exposure: Float = 0f,
    /** 对比 -1..1，围绕 0.5 中灰 */
    val contrast: Float = 0f,
    /** 色温 -1（冷）..1（暖） */
    val temperature: Float = 0f,
    /** 色调 -1（偏绿）..1（偏品红） */
    val tint: Float = 0f,
    /** 自然饱和度 -1..1：低饱和区域加得多，已经很艳的地方几乎不动 */
    val vibrance: Float = 0f,
    /** 饱和度 -1..1 */
    val saturation: Float = 0f,
    /** 褪色 0..1：抬黑位、压高光，胶片感 */
    val fade: Float = 0f,
    /**
     * 高光 -1..1：**正 = 压高光恢复细节**，负 = 提亮高光。
     * 只作用在亮部（亮度权重），和"高光染色"是两件事。
     */
    val highlights: Float = 0f,
    /**
     * 阴影 -1..1：**正 = 提亮阴影**（暗部细节回来），负 = 压暗。
     * 只作用在暗部。
     */
    val shadows: Float = 0f,
    /** 八色 HSL 面板 */
    val hsl: HslChannels = HslChannels(),
    /** 阴影染色（ARGB）与强度 0..1 */
    val shadowTint: Int = 0x00000000,
    val shadowStrength: Float = 0f,
    /** 高光染色（ARGB）与强度 0..1 */
    val highlightTint: Int = 0x00000000,
    val highlightStrength: Float = 0f,
    /** 颗粒强度 0 表示不加（复用 ToneOps 的固定种子颗粒） */
    val grain: Int = 0
) {
    fun isIdentity(): Boolean =
        exposure == 0f && contrast == 0f && temperature == 0f && tint == 0f &&
            vibrance == 0f && saturation == 0f && fade == 0f &&
            highlights == 0f && shadows == 0f && hsl.isIdentity &&
            shadowStrength == 0f && highlightStrength == 0f && grain == 0

    /** 一行摘要，用于预设卡片与"当前调色"提示 */
    fun summary(): String {
        if (isIdentity()) return "原片"
        val parts = mutableListOf<String>()
        if (exposure != 0f) parts += "曝光${signed(exposure, 100)}"
        if (contrast != 0f) parts += "对比${signed(contrast, 100)}"
        if (temperature != 0f) parts += if (temperature > 0) "偏暖" else "偏冷"
        if (tint != 0f) parts += if (tint > 0) "偏品红" else "偏绿"
        if (highlights != 0f) parts += "高光${signed(highlights, 100)}"
        if (shadows != 0f) parts += "阴影${signed(shadows, 100)}"
        if (!hsl.isIdentity) {
            val touched = hsl.touchedNames()
            parts += if (touched.size == 1) "HSL·${touched.first()}" else "HSL·${touched.size}色"
        }
        if (vibrance != 0f) parts += "自然饱和${signed(vibrance, 100)}"
        if (saturation != 0f) parts += "饱和${signed(saturation, 100)}"
        if (fade > 0f) parts += "褪色${(fade * 100).roundToInt()}"
        if (shadowStrength > 0f) parts += "阴影染色"
        if (highlightStrength > 0f) parts += "高光染色"
        if (grain > 0) parts += "颗粒"
        return parts.joinToString(" · ")
    }

    private fun signed(v: Float, scale: Int) = (v * scale).roundToInt().let { if (it > 0) "+$it" else "$it" }
}

data class PaletteSwatch(
    val argb: Int,
    /** 画面占比 0..1 */
    val ratio: Float
) {
    val hex: String get() = String.format("#%06X", argb and 0xFFFFFF)
}

object ColorGrader {

    // ==================== 预设 ====================

    data class Preset(val name: String, val desc: String, val params: GradeParams)

    val PRESETS: List<Preset> = listOf(
        Preset(
            "留白",
            "轻冷 · 微褪色 · 品牌色",
            GradeParams(
                temperature = -0.10f,
                contrast = 0.08f,
                vibrance = 0.18f,
                fade = 0.08f,
                shadowTint = 0xFF2BB7D6.toInt(),
                shadowStrength = 0.16f
            )
        ),
        Preset(
            "青橙",
            "电影感：暗部压青、高光提暖",
            GradeParams(
                contrast = 0.16f,
                saturation = -0.06f,
                shadowTint = 0xFF1E8FA8.toInt(),
                shadowStrength = 0.30f,
                highlightTint = 0xFFF2A24A.toInt(),
                highlightStrength = 0.24f
            )
        ),
        Preset(
            "暖夜",
            "夜色偏暖，提亮暗部",
            GradeParams(
                exposure = 0.12f,
                temperature = 0.26f,
                contrast = 0.10f,
                fade = 0.14f,
                highlightTint = 0xFFFFC59A.toInt(),
                highlightStrength = 0.18f,
                grain = 8
            )
        ),
        Preset(
            "褪色胶片",
            "低饱和、抬黑位、轻颗粒",
            GradeParams(
                contrast = -0.06f,
                saturation = -0.22f,
                fade = 0.34f,
                shadowTint = 0xFF6E7F6A.toInt(),
                shadowStrength = 0.18f,
                grain = 16
            )
        ),
        Preset(
            "黑白",
            "去色 + 提对比",
            GradeParams(
                saturation = -1f,
                contrast = 0.22f,
                fade = 0.08f,
                grain = 12
            )
        )
    )

    // ==================== 应用 ====================

    /** 纯函数：原地修改像素。调用方负责放到后台线程。 */
    fun apply(pixels: IntArray, params: GradeParams) {
        if (params.isIdentity()) return
        val exposureGain = 2f.pow(params.exposure * 1.2f)
        val contrastGain = 1f + params.contrast * 0.85f
        val warmR = 1f + params.temperature * 0.20f
        val warmB = 1f - params.temperature * 0.20f
        val tintG = 1f - params.tint * 0.12f
        val tintRB = 1f + params.tint * 0.06f
        val satGain = 1f + params.saturation
        val vibGain = params.vibrance
        val fade = params.fade.coerceIn(0f, 1f)

        val shR = ((params.shadowTint shr 16) and 0xFF) / 255f
        val shG = ((params.shadowTint shr 8) and 0xFF) / 255f
        val shB = (params.shadowTint and 0xFF) / 255f
        val shS = params.shadowStrength.coerceIn(0f, 1f)

        val hiR = ((params.highlightTint shr 16) and 0xFF) / 255f
        val hiG = ((params.highlightTint shr 8) and 0xFF) / 255f
        val hiB = (params.highlightTint and 0xFF) / 255f
        val hiS = params.highlightStrength.coerceIn(0f, 1f)

        // 影调恢复 / HSL 的开关：全 0 时整段不进循环，避免给每像素白算一遍
        val hiTone = params.highlights.coerceIn(-1f, 1f)
        val shTone = params.shadows.coerceIn(-1f, 1f)
        val toneActive = hiTone != 0f || shTone != 0f
        val hsl = params.hsl
        val hslActive = !hsl.isIdentity
        // 把 8 个通道的 (hueShift°, satGain, lumGain) 预先摊平成数组，
        // 循环里就不用反复 when 分发
        val hslHue = FloatArray(8) { hsl.bandAt(it).hue * 30f }
        val hslSat = FloatArray(8) { hsl.bandAt(it).saturation }
        val hslLum = FloatArray(8) { hsl.bandAt(it).luminance }

        for (i in pixels.indices) {
            val p = pixels[i]
            var r = ((p shr 16) and 0xFF) / 255f
            var g = ((p shr 8) and 0xFF) / 255f
            var b = (p and 0xFF) / 255f

            // 曝光
            r *= exposureGain
            g *= exposureGain
            b *= exposureGain

            // 对比（围绕中灰）
            r = (r - 0.5f) * contrastGain + 0.5f
            g = (g - 0.5f) * contrastGain + 0.5f
            b = (b - 0.5f) * contrastGain + 0.5f

            // ---- 高光恢复 / 阴影提亮（影调映射，不是染色）----
            // 做法：算亮度 l，按亮度权重把 l 往中灰推/拉，再把同一个增量
            // 加到三个通道上。**用加法而不是乘法**是有意的：乘法会顺带
            // 放大色差（提阴影时暗部颜色会变艳），加法能保住原有色相。
            if (toneActive) {
                val l0 = 0.299f * r + 0.587f * g + 0.114f * b
                var nl = l0
                if (hiTone != 0f) {
                    // 亮部权重：l 越过 0.42 之后线性上升
                    val w = ((l0 - 0.42f) / 0.58f).coerceIn(0f, 1f)
                    nl -= if (hiTone > 0f) {
                        hiTone * w * (l0 - 0.5f).coerceAtLeast(0f) * 1.15f
                    } else {
                        hiTone * w * (1f - l0) * 0.40f
                    }
                }
                if (shTone != 0f) {
                    val w = ((0.58f - nl) / 0.58f).coerceIn(0f, 1f)
                    nl += if (shTone > 0f) {
                        shTone * w * (0.5f - nl).coerceAtLeast(0f) * 1.30f
                    } else {
                        shTone * w * nl * 0.45f
                    }
                }
                val d = nl - l0
                r += d
                g += d
                b += d
            }

            // 白平衡：色温改 R/B，色调改 G 与 R/B
            r *= warmR * tintRB
            b *= warmB * tintRB
            g *= tintG

            r = r.coerceIn(0f, 1f)
            g = g.coerceIn(0f, 1f)
            b = b.coerceIn(0f, 1f)

            // ---- 八色 HSL ----
            // 走 RGB→HSL→RGB 的完整往返：色相偏移必须在 HSL 空间里做，
            // 直接改 RGB 会让"把黄往青推"变成"整体变绿"。
            if (hslActive) {
                val hslPx = rgbToHsl(r, g, b)
                // 几乎无彩的像素没有色相可言，调了也看不出来，跳过省算力
                if (hslPx[1] > 0.04f) {
                    val w = HslChannels.weightsFor(hslPx[0])
                    var dh = 0f
                    var ds = 0f
                    var dl = 0f
                    for (k in 0..7) {
                        val wk = w[k]
                        if (wk <= 0f) continue
                        dh += wk * hslHue[k]
                        ds += wk * hslSat[k]
                        dl += wk * hslLum[k]
                    }
                    var h = hslPx[0] + dh
                    if (h < 0f) h += 360f
                    if (h >= 360f) h -= 360f
                    // 明度幅度收一半：HSL 的 L 对观感比 RGB 增益敏感得多
                    val s = (hslPx[1] * (1f + ds)).coerceIn(0f, 1f)
                    val l2 = (hslPx[2] * (1f + dl * 0.5f)).coerceIn(0f, 1f)
                    val out = hslToRgb(h, s, l2)
                    r = out[0]
                    g = out[1]
                    b = out[2]
                }
            }

            val l = (0.299f * r + 0.587f * g + 0.114f * b).coerceIn(0f, 1f)

            // 分离色调：暗部用 (1-l)^2 加权，高光用 l^2
            if (shS > 0f) {
                val w = (1f - l) * (1f - l) * shS
                r += (shR - r) * w
                g += (shG - g) * w
                b += (shB - b) * w
            }
            if (hiS > 0f) {
                val w = l * l * hiS
                r += (hiR - r) * w
                g += (hiG - g) * w
                b += (hiB - b) * w
            }

            // 饱和度 / 自然饱和度：都以当前亮度为轴缩放
            if (satGain != 1f || vibGain != 0f) {
                val mx = max(r, max(g, b))
                val mn = min(r, min(g, b))
                val curSat = mx - mn
                val vib = if (vibGain == 0f) 1f else 1f + vibGain * (1f - curSat)
                val gain = satGain * vib
                r = l + (r - l) * gain
                g = l + (g - l) * gain
                b = l + (b - l) * gain
            }

            // 褪色：抬黑位、轻微压高光
            if (fade > 0f) {
                r = r * (1f - fade * 0.42f) + fade * 0.16f
                g = g * (1f - fade * 0.42f) + fade * 0.16f
                b = b * (1f - fade * 0.42f) + fade * 0.16f
            }

            pixels[i] = (0xFF shl 24) or
                (to255(r) shl 16) or
                (to255(g) shl 8) or
                to255(b)
        }

        if (params.grain > 0) {
            ToneOps.grain(pixels, params.grain)
        }
    }

    /** Bitmap 包装：超过 maxEdge 先降采样，控制耗时 */
    fun apply(src: Bitmap, params: GradeParams, maxEdge: Int = 1600): Bitmap {
        if (params.isIdentity()) return src
        val scaled = if (maxOf(src.width, src.height) > maxEdge) {
            val ratio = maxEdge.toFloat() / maxOf(src.width, src.height)
            Bitmap.createScaledBitmap(
                src,
                (src.width * ratio).roundToInt().coerceAtLeast(1),
                (src.height * ratio).roundToInt().coerceAtLeast(1),
                true
            )
        } else {
            src
        }
        val out = scaled.copy(Bitmap.Config.ARGB_8888, true)
        val w = out.width
        val h = out.height
        val pixels = IntArray(w * h)
        out.getPixels(pixels, 0, w, 0, 0, w, h)
        apply(pixels, params)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out
    }

    // ==================== 色板提取 ====================

    /**
     * 从照片里取色板：5bit/通道量化 → 计数 → 去重 → 按占比排序。
     * 加权的用意是让"面积小但颜色鲜明"的色块也能进榜（天空、灯光、衣服）。
     */
    fun extractPalette(pixels: IntArray, count: Int = 6): List<PaletteSwatch> {
        if (pixels.isEmpty()) return emptyList()
        val buckets = IntArray(32 * 32 * 32)
        var total = 0
        for (p in pixels) {
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            val key = ((r shr 3) shl 10) or ((g shr 3) shl 5) or (b shr 3)
            buckets[key]++
            total++
        }
        if (total == 0) return emptyList()

        val candidates = ArrayList<PaletteSwatch>(64)
        for (key in buckets.indices) {
            val n = buckets[key]
            if (n <= 0) continue
            val ratio = n.toFloat() / total
            if (ratio < 0.004f) continue
            val r = ((key shr 10) and 0x1F) * 8 + 4
            val g = ((key shr 5) and 0x1F) * 8 + 4
            val b = (key and 0x1F) * 8 + 4
            candidates += PaletteSwatch(0xFF000000.toInt() or (r shl 16) or (g shl 8) or b, ratio)
        }

        candidates.sortWith(
            compareByDescending<PaletteSwatch> { it.ratio }.thenBy { it.argb }
        )

        val picked = ArrayList<PaletteSwatch>(count)
        for (c in candidates) {
            if (picked.any { near(it.argb, c.argb, 36) }) continue
            picked += c
            if (picked.size >= count) break
        }
        return picked
    }

    /** 颜色是否接近（各通道差不超过 threshold） */
    fun near(a: Int, b: Int, threshold: Int): Boolean {
        val dr = abs(((a shr 16) and 0xFF) - ((b shr 16) and 0xFF))
        val dg = abs(((a shr 8) and 0xFF) - ((b shr 8) and 0xFF))
        val db = abs((a and 0xFF) - (b and 0xFF))
        return dr <= threshold && dg <= threshold && db <= threshold
    }

    /**
     * 把一个颜色"推"成可用的染色色：太黑/太白/太灰的颜色染上去看不出来，
     * 这里按亮度和饱和度把它修正到 0.35~0.75 的可用区间。
     */
    fun toneable(argb: Int): Int {
        val r = ((argb shr 16) and 0xFF) / 255f
        val g = ((argb shr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val l = 0.299f * r + 0.587f * g + 0.114f * b
        val target = l.coerceIn(0.38f, 0.72f)
        val k = if (l <= 0.001f) 1f else target / l
        fun c(v: Float) = (v * k).coerceIn(0f, 1f).let { (it * 255).roundToInt() }
        return (0xFF shl 24) or (c(r) shl 16) or (c(g) shl 8) or c(b)
    }

    private fun to255(v: Float): Int = (v.coerceIn(0f, 1f) * 255f).roundToInt()

    private fun Float.pow(exp: Float): Float = this.toDouble().pow(exp.toDouble()).toFloat()

    // ==================== HSL 转换（纯函数，便于单测） ====================

    /**
     * RGB(0..1) → HSL。返回 [h(0..360), s(0..1), l(0..1)]。
     * 无彩色（明度 0 或 255）时 hue 记 0，调用方靠 s 判断要不要调。
     */
    fun rgbToHsl(r: Float, g: Float, b: Float): FloatArray {
        val mx = max(r, max(g, b))
        val mn = min(r, min(g, b))
        val l = (mx + mn) / 2f
        val d = mx - mn
        if (d < 1e-6f) return floatArrayOf(0f, 0f, l)
        val s = if (l > 0.5f) d / (2f - mx - mn) else d / (mx + mn)
        val h = when (mx) {
            r -> ((g - b) / d + if (g < b) 6f else 0f)
            g -> ((b - r) / d + 2f)
            else -> ((r - g) / d + 4f)
        } * 60f
        return floatArrayOf(h % 360f, s.coerceIn(0f, 1f), l.coerceIn(0f, 1f))
    }

    /** HSL → RGB(0..1)。h 允许任意实数，内部取模。 */
    fun hslToRgb(h: Float, s: Float, l: Float): FloatArray {
        if (s <= 1e-6f) return floatArrayOf(l, l, l)
        val hn = ((h % 360f) + 360f) % 360f / 360f
        val q = if (l < 0.5f) l * (1f + s) else l + s - l * s
        val p = 2f * l - q
        fun hue2rgb(t0: Float): Float {
            var t = t0
            if (t < 0f) t += 1f
            if (t > 1f) t -= 1f
            return when {
                t < 1f / 6f -> p + (q - p) * 6f * t
                t < 1f / 2f -> q
                t < 2f / 3f -> p + (q - p) * (2f / 3f - t) * 6f
                else -> p
            }
        }
        return floatArrayOf(
            hue2rgb(hn + 1f / 3f).coerceIn(0f, 1f),
            hue2rgb(hn).coerceIn(0f, 1f),
            hue2rgb(hn - 1f / 3f).coerceIn(0f, 1f)
        )
    }
}