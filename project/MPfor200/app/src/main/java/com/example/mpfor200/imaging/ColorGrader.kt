package com.example.mpfor200.imaging

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * 调色盘（Color Grading）。
 *
 * 和"滤镜"的区别：
 *   · 滤镜是**预设矩阵**，一张图一个风格，参数是固定的；
 *   · 调色盘是**连续参数**：色温/色调/曝光/对比/自然饱和度/饱和度/褪色，
 *     再加阴影与高光的**分离色调**（split toning）——这是电影调色的基本手法，
 *     暗部压青、高光提暖，同一张图能调出完全不同的气质。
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
            shadowStrength == 0f && highlightStrength == 0f && grain == 0

    /** 一行摘要，用于预设卡片与"当前调色"提示 */
    fun summary(): String {
        if (isIdentity()) return "原片"
        val parts = mutableListOf<String>()
        if (exposure != 0f) parts += "曝光${signed(exposure, 100)}"
        if (contrast != 0f) parts += "对比${signed(contrast, 100)}"
        if (temperature != 0f) parts += if (temperature > 0) "偏暖" else "偏冷"
        if (tint != 0f) parts += if (tint > 0) "偏品红" else "偏绿"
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

/**
 * 基于画面主体色板推导出的智能配色建议。
 *
 * 与固定滤镜预设不同，每一套方案的阴影/高光分离色调均按当前照片的主导色相
 * 动态计算（互补对比 / 邻近胶片 / 均衡通透），并附带可解释的中文推荐理由。
 */
data class RecommendedScheme(
    val name: String,
    val tag: String,
    val reason: String,
    val params: GradeParams
)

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

            // 白平衡：色温改 R/B，色调改 G 与 R/B
            r *= warmR * tintRB
            b *= warmB * tintRB
            g *= tintG

            r = r.coerceIn(0f, 1f)
            g = g.coerceIn(0f, 1f)
            b = b.coerceIn(0f, 1f)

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

    /**
     * 智能配色推荐：根据画面主体色板计算 3 套和谐的分离色调方案。
     *
     * 全部使用纯 Kotlin HSV 几何运算（零 Android SDK 依赖，可直接在 JVM 单测中验证）：
     *  1. 电影互补：在主色相 ±180° 上构建冷暖对撞，暖主色推高光、冷主色压阴影；
     *  2. 胶片邻近：围绕主色相取 ±28° 邻近色过渡，微抬黑位并叠加细腻颗粒；
     *  3. 留白通透：温和平衡画面主导色偏，提自然饱和度并保留低饱和纯净呼吸感。
     */
    fun recommendSchemes(palette: List<PaletteSwatch>): List<RecommendedScheme> {
        if (palette.isEmpty()) {
            return listOf(
                RecommendedScheme(
                    name = "电影青橙",
                    tag = "互补对比",
                    reason = "画面中性均衡，采用经典青影暖光拉开明暗立体层次",
                    params = PRESETS[1].params
                ),
                RecommendedScheme(
                    name = "胶片温润",
                    tag = "邻近和谐",
                    reason = "微抬黑位并叠轻颗粒，赋予中性画面柔和的胶片质感",
                    params = PRESETS[3].params
                ),
                RecommendedScheme(
                    name = "留白通透",
                    tag = "纯净均衡",
                    reason = "提自然饱和与轻冷阴影，保持留白画廊的通透观感",
                    params = PRESETS[0].params
                )
            )
        }

        // 优先选择兼顾面积与鲜艳度的彩色主导色块，避免灰白背景主导色相推导
        val dominant = palette
            .maxByOrNull { sw ->
                val (_, s, v) = rgbToHsv(sw.argb)
                val chromaWeight = if (s >= 0.14f && v in 0.12f..0.95f) 0.45f + s * 1.4f else 0.15f
                sw.ratio * chromaWeight
            }
            ?: palette.first()

        val (rawHue, domSat, _) = rgbToHsv(dominant.argb)
        val isAchromatic = domSat < 0.14f
        val baseHue = if (isAchromatic) 202f else rawHue
        val compHue = (baseHue + 180f) % 360f
        val isWarm = baseHue < 70f || baseHue >= 310f
        val domLabel = if (isAchromatic) "低饱和中性调" else hueName(baseHue)

        // 方案 1：电影互补（暖色归高光、冷色归阴影）
        val compShadowHue = if (isWarm) compHue else baseHue
        val compHighHue = if (isWarm) baseHue else compHue
        val compShadowArgb = hsvToArgb(compShadowHue, 0.52f, 0.54f)
        val compHighArgb = hsvToArgb(compHighHue, 0.56f, 0.88f)
        val cinemaScheme = RecommendedScheme(
            name = "电影互补",
            tag = "互补对比",
            reason = "识别主色$domLabel(${dominant.hex})，暗部压${hueName(compShadowHue)}、高光提${hueName(compHighHue)}拉开电影冷暖层次",
            params = GradeParams(
                contrast = 0.14f,
                vibrance = 0.12f,
                saturation = -0.05f,
                shadowTint = compShadowArgb,
                shadowStrength = 0.28f,
                highlightTint = compHighArgb,
                highlightStrength = 0.22f
            )
        )

        // 方案 2：胶片邻近（±28° 邻近色柔和过渡 + 轻褪色颗粒）
        val anaShadowHue = (baseHue - 28f + 360f) % 360f
        val anaHighHue = (baseHue + 26f) % 360f
        val anaShadowArgb = hsvToArgb(anaShadowHue, 0.36f, 0.48f)
        val anaHighArgb = hsvToArgb(anaHighHue, 0.34f, 0.90f)
        val filmScheme = RecommendedScheme(
            name = "胶片邻近",
            tag = "邻近和谐",
            reason = "围绕$domLabel 取 ±28° 邻近色过渡，微抬黑位并叠加细腻胶片颗粒",
            params = GradeParams(
                contrast = -0.04f,
                temperature = if (isWarm) 0.08f else -0.06f,
                vibrance = 0.10f,
                saturation = -0.12f,
                fade = 0.20f,
                shadowTint = anaShadowArgb,
                shadowStrength = 0.20f,
                highlightTint = anaHighArgb,
                highlightStrength = 0.16f,
                grain = 10
            )
        )

        // 方案 3：留白通透（适度中和主色偏 + 提升自然饱和与明暗通透度）
        val cleanShadowHue = if (isAchromatic) 192f else (baseHue + if (isWarm) 165f else -15f + 360f) % 360f
        val cleanHighHue = if (isAchromatic) 38f else (baseHue + if (isWarm) 12f else 150f) % 360f
        val cleanScheme = RecommendedScheme(
            name = "留白通透",
            tag = "纯净均衡",
            reason = if (isAchromatic) {
                "画面偏灰调极简，轻提对比与自然饱和并注入品牌微青阴影"
            } else {
                "温和平衡$domLabel 色偏，提升自然饱和与明暗通透度，保留留白呼吸感"
            },
            params = GradeParams(
                exposure = 0.06f,
                contrast = if (isAchromatic) 0.16f else 0.10f,
                temperature = when {
                    isAchromatic -> -0.06f
                    isWarm -> -0.06f
                    else -> 0.06f
                },
                vibrance = 0.20f,
                fade = 0.06f,
                shadowTint = hsvToArgb(cleanShadowHue, 0.34f, 0.56f),
                shadowStrength = 0.14f,
                highlightTint = hsvToArgb(cleanHighHue, 0.22f, 0.94f),
                highlightStrength = 0.10f
            )
        )

        return listOf(cinemaScheme, filmScheme, cleanScheme)
    }

    /** 纯 Kotlin RGB → HSV（H∈[0,360), S∈[0,1], V∈[0,1]） */
    fun rgbToHsv(argb: Int): Triple<Float, Float, Float> {
        val r = ((argb shr 16) and 0xFF) / 255f
        val g = ((argb shr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val mx = max(r, max(g, b))
        val mn = min(r, min(g, b))
        val d = mx - mn
        val h = when {
            d <= 1e-5f -> 0f
            mx == r -> ((g - b) / d % 6f + 6f) % 6f * 60f
            mx == g -> ((b - r) / d + 2f) * 60f
            else -> ((r - g) / d + 4f) * 60f
        }
        val s = if (mx <= 1e-5f) 0f else d / mx
        return Triple(h, s, mx)
    }

    /** 纯 Kotlin HSV → ARGB */
    fun hsvToArgb(h: Float, s: Float, v: Float): Int {
        val hh = ((h % 360f) + 360f) % 360f
        val ss = s.coerceIn(0f, 1f)
        val vv = v.coerceIn(0f, 1f)
        val c = vv * ss
        val x = c * (1f - abs((hh / 60f) % 2f - 1f))
        val m = vv - c
        val (r1, g1, b1) = when {
            hh < 60f -> Triple(c, x, 0f)
            hh < 120f -> Triple(x, c, 0f)
            hh < 180f -> Triple(0f, c, x)
            hh < 240f -> Triple(0f, x, c)
            hh < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        return (0xFF shl 24) or
            (to255(r1 + m) shl 16) or
            (to255(g1 + m) shl 8) or
            to255(b1 + m)
    }

    private fun hueName(hue: Float): String {
        val h = ((hue % 360f) + 360f) % 360f
        return when {
            h < 18f || h >= 342f -> "暖红"
            h < 45f -> "暖橙"
            h < 72f -> "明黄"
            h < 152f -> "翠绿"
            h < 196f -> "青碧"
            h < 252f -> "蔚蓝"
            h < 296f -> "靛紫"
            else -> "绯红"
        }
    }

    private fun to255(v: Float): Int = (v.coerceIn(0f, 1f) * 255f).roundToInt()

    private fun Float.pow(exp: Float): Float = this.toDouble().pow(exp.toDouble()).toFloat()
}