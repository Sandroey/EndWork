package com.example.mpfor200.imaging

import android.graphics.Bitmap
import android.graphics.Matrix
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * 专业级图片编辑的参数模型与执行管线。
 *
 * 设计参照 iOS 相册编辑器的那套参数分组：
 *   光效 Light —— 曝光 / 鲜明度 / 高光 / 阴影 / 亮度 / 对比度 / 黑点
 *   颜色 Color —— 饱和度 / 自然饱和度 / 色温 / 色调
 *   细节 Detail —— 清晰度 / 锐度 / 噪点消除 / 晕影
 *   色彩 HSL —— 8 个色相带的 色相偏移 / 饱和度 / 明度
 *
 * 为什么不用现成的 ColorGrader：
 *   ColorGrader 是给「一键 AI 调色」用的，参数语义偏风格化（fade / 色罩 / 颗粒），
 *   而编辑器需要的是**可逐项微调、可回退到零、可存成预设**的线性参数。
 *   两者语义不同，混用会让「重置」和「预设」都变得不可解释。
 *
 * 所有滑杆统一取 -100..100（0 为不变），和 iOS 的交互一致；内部再归一化到 -1..1。
 */
data class EditParams(
    // ---- 光效 ----
    val exposure: Float = 0f,
    val brilliance: Float = 0f,
    val highlights: Float = 0f,
    val shadows: Float = 0f,
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    val blackPoint: Float = 0f,

    // ---- 颜色 ----
    val saturation: Float = 0f,
    val vibrance: Float = 0f,
    val warmth: Float = 0f,
    val tint: Float = 0f,

    // ---- 细节 ----
    val definition: Float = 0f,
    val sharpness: Float = 0f,
    val noiseReduction: Float = 0f,
    val vignette: Float = 0f,

    // ---- 滤镜 ----
    val styleIndex: Int = -1,          // -1 表示不套滤镜
    val styleStrength: Float = 1f,

    // ---- HSL ----
    val hsl: HslParams = HslParams(),

    // ---- 几何 ----
    val rotation: Int = 0,             // 0 / 90 / 180 / 270
    val flipH: Boolean = false,
    val flipV: Boolean = false,
    // 裁剪框：归一化到【旋转/翻转之后】的图像，取值 0..1
    // 用矩形而不是宽高比，是因为要支持自由拖拽；比例按钮只是把矩形摆成那个比例
    val cropL: Float = 0f,
    val cropT: Float = 0f,
    val cropR: Float = 1f,
    val cropB: Float = 1f
) {
    fun hasCrop(): Boolean =
        cropL > 0.001f || cropT > 0.001f || cropR < 0.999f || cropB < 0.999f

    /** 当前裁剪框的宽高比（归一化坐标下，需要乘以图像宽高才是真实比例，UI 自行换算）。 */
    fun cropWidthRatio(): Float = (cropR - cropL).coerceAtLeast(0.0001f)
    fun cropHeightRatio(): Float = (cropB - cropT).coerceAtLeast(0.0001f)
    /** 是否所有参数都处于中性值（用于显示「重置」是否可用）。 */
    fun isNeutral(): Boolean =
        exposure == 0f && brilliance == 0f && highlights == 0f && shadows == 0f &&
            brightness == 0f && contrast == 0f && blackPoint == 0f &&
            saturation == 0f && vibrance == 0f && warmth == 0f && tint == 0f &&
            definition == 0f && sharpness == 0f && noiseReduction == 0f && vignette == 0f &&
            styleIndex < 0 && hsl.isNeutral() &&
            rotation == 0 && !flipH && !flipV && !hasCrop()

    /** 只重置调色参数，保留几何变换。 */
    fun resetColor(): EditParams = copy(
        exposure = 0f, brilliance = 0f, highlights = 0f, shadows = 0f,
        brightness = 0f, contrast = 0f, blackPoint = 0f,
        saturation = 0f, vibrance = 0f, warmth = 0f, tint = 0f,
        definition = 0f, sharpness = 0f, noiseReduction = 0f, vignette = 0f,
        styleIndex = -1, styleStrength = 1f, hsl = HslParams()
    )

    /** 几何是否有变化（旋转/翻转/裁剪）。 */
    fun hasGeometry(): Boolean =
        rotation % 360 != 0 || flipH || flipV || hasCrop()

    /**
     * 是否只有几何变化、没有任何调色操作。
     *
     * 注意：这里不能再写成 `resetColor() == copy(几何同值)` ——
     * copy 会保留几何字段，两边恒等，于是「只裁了图」也会被判成中性，
     * 预览直接短路回原图（真机表现为点了 1:1 画面纹丝不动）。
     */
    fun isColorNeutral(): Boolean = resetColor() == this
}

/**
 * HSL 分色调整：8 个色相带，每带 色相偏移 / 饱和度 / 明度，取值 -100..100。
 *
 * 权重不是硬切分：每个色相带用余弦窗平滑过渡，
 * 否则「橙色」和「红色」的交界处会出现生硬的色斑。
 */
data class HslParams(
    val bands: List<HslBand> = DEFAULT_BANDS
) {
    fun isNeutral(): Boolean = bands.all { it.isNeutral() }

    fun band(index: Int): HslBand = bands.getOrElse(index) { HslBand() }

    fun withBand(index: Int, band: HslBand): HslParams =
        copy(bands = bands.toMutableList().also { if (index in it.indices) it[index] = band })

    companion object {
        /** 色相中心（度）与显示名，顺序固定，UI 按此排列。 */
        val HUES: List<Pair<Int, String>> = listOf(
            0 to "红", 30 to "橙", 60 to "黄", 120 to "绿",
            180 to "青", 220 to "蓝", 280 to "紫", 320 to "品红"
        )

        val DEFAULT_BANDS: List<HslBand> = HUES.map { HslBand() }
    }
}

data class HslBand(
    val hue: Float = 0f,      // -100..100 → ±30°
    val saturation: Float = 0f,
    val luminance: Float = 0f
) {
    fun isNeutral(): Boolean = hue == 0f && saturation == 0f && luminance == 0f
}

/** 一个可保存的预设。 */
data class EditPreset(
    val name: String,
    val params: EditParams,
    val builtin: Boolean = false
)

/**
 * 编辑器执行管线。
 *
 * 处理顺序是有讲究的，和 Lightroom / iOS 的一致：
 *   几何 → 滤镜基色 → 光效（曝光/高光/阴影/黑点/对比/亮度）→ 颜色（色温/色调/饱和）
 *   → HSL 分色 → 细节（清晰度/锐度/降噪/暗角）
 *
 * 为什么光效在颜色之前：亮度会改变像素的明度分布，先定影调再定颜色，
 * 避免调完饱和度再拉亮度导致颜色溢出。HSL 放颜色之后，保证分色调整作用在最终色相上。
 */
object PhotoEditor {

    /** 预览用长边上限：超过这个尺寸先缩小再处理，保证滑杆跟手。 */
    const val PREVIEW_MAX_EDGE = 1080

    // ==================== 对外入口 ====================

    /**
     * 渲染结果。
     *
     * @param src        源图（不要传会被回收的临时图）
     * @param params     编辑参数
     * @param geometry   是否应用几何变换（伪预览时可传 false 让裁剪框自己画）
     */
    fun render(src: Bitmap, params: EditParams, geometry: Boolean = true): Bitmap {
        var working = if (geometry) applyGeometry(src, params) else src
        var ownsWorking = working !== src

        // 1. 滤镜基色：复用 FilterProcessor 的 ColorMatrix 实现，
        //    避免在这里重写一遍色彩矩阵（那边已经过真机验证）。
        if (params.styleIndex >= 0 && params.styleStrength > 0.001f) {
            val filtered = FilterProcessor.apply(
                working,
                PhotoStyle.fromIndex(params.styleIndex),
                params.styleStrength
            )
            if (filtered !== working) {
                if (ownsWorking) working.recycle()
                working = filtered
                ownsWorking = true
            }
        }

        if (params.isColorNeutral()) {
            // 几何已经作用在 working 上了，这里直接返回；
            // 没有几何变化时需要给调用方一张独立的图
            return if (ownsWorking) working else src.copy(Bitmap.Config.ARGB_8888, false)
        }

        val w = working.width
        val h = working.height
        val pixels = IntArray(w * h)
        working.getPixels(pixels, 0, w, 0, 0, w, h)

        // 2. 光效
        applyLight(pixels, params)

        // 3. 颜色
        applyColor(pixels, params)

        // 4. HSL 分色
        if (!params.hsl.isNeutral()) {
            applyHsl(pixels, params.hsl)
        }

        // 5. 细节
        if (params.definition > 0.5f) {
            // 清晰度 = 大半径 USM（局部对比），半径按短边比例取，避免大图看不出效果
            ToneOps.unsharpMask(
                pixels, w, h,
                radius = max(3, min(w, h) / 260),
                amount = params.definition / 100f * 0.9f,
                threshold = 0.02f
            )
        }
        if (params.sharpness > 0.5f) {
            ToneOps.unsharpMask(pixels, w, h, radius = 1, amount = params.sharpness / 100f, threshold = 0f)
        }
        if (params.noiseReduction > 0.5f) {
            ToneOps.denoise(pixels, w, h, level = (params.noiseReduction / 100f * 3f).toInt().coerceIn(1, 3))
        }
        if (params.vignette != 0f) {
            ToneOps.vignette(pixels, w, h, strength = kotlin.math.abs(params.vignette) / 100f)
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        if (ownsWorking) working.recycle()
        return out
    }

    /**
     * 低分辨率预览渲染，用于滑杆/裁剪的实时反馈。
     *
     * 注意必须带上几何变换：裁剪和旋转也要能立刻看到，
     * 否则点了 1:1、左转 90° 画面毫无变化，用户会以为按钮坏了。
     * 几何每次都从【原图】重新算，不会出现「裁两次」的累积误差。
     */
    fun renderPreview(src: Bitmap, params: EditParams): Bitmap = render(src, params, geometry = true)

    // ==================== 几何 ====================

    /**
     * 几何变换。顺序和交互一致：**先**旋转/翻转，**再**按归一化矩形裁剪。
     *
     * 裁剪坐标定义在旋转之后的图像上，所以用户在屏幕上框住的区域，
     * 无论之前转过多少次，都是所见即所得。
     */
    fun applyGeometry(src: Bitmap, params: EditParams): Bitmap {
        var bmp = src

        if (params.rotation % 360 != 0 || params.flipH || params.flipV) {
            val m = Matrix()
            if (params.flipH) m.postScale(-1f, 1f)
            if (params.flipV) m.postScale(1f, -1f)
            if (params.rotation % 360 != 0) m.postRotate(params.rotation.toFloat())
            bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        }

        if (params.hasCrop()) {
            val w = bmp.width
            val h = bmp.height
            val x = (params.cropL * w).toInt().coerceIn(0, w - 1)
            val y = (params.cropT * h).toInt().coerceIn(0, h - 1)
            val cw = ((params.cropR - params.cropL) * w).toInt().coerceIn(1, w - x)
            val ch = ((params.cropB - params.cropT) * h).toInt().coerceIn(1, h - y)
            bmp = Bitmap.createBitmap(bmp, x, y, cw, ch)
        }

        return if (bmp === src) src.copy(Bitmap.Config.ARGB_8888, false) else bmp
    }

    /** 旋转后图像的显示宽高（裁剪 UI 需要知道画面比例）。 */
    fun rotatedSize(width: Int, height: Int, rotation: Int): Pair<Int, Int> =
        if (rotation % 180 == 0) width to height else height to width

    /**
     * 把裁剪框摆成指定比例，尽量占满画面并保持居中。
     * @param aspect 目标宽高比（以**像素**计，不是归一化），0 表示还原为全图
     */
    fun cropRectForAspect(
        imgW: Int,
        imgH: Int,
        aspect: Float
    ): FloatArray {
        if (aspect <= 0f) return floatArrayOf(0f, 0f, 1f, 1f)
        val cur = imgW.toFloat() / imgH
        return if (cur > aspect) {
            // 画面比目标宽：左右留边
            val nw = aspect / cur          // 0..1 的归一化宽度
            val l = (1f - nw) / 2f
            floatArrayOf(l, 0f, 1f - l, 1f)
        } else {
            val nh = cur / aspect
            val t = (1f - nh) / 2f
            floatArrayOf(0f, t, 1f, 1f - t)
        }
    }

    // ==================== 光效 ====================

    private fun applyLight(pixels: IntArray, p: EditParams) {
        val exposureGain = 2f.pow(p.exposure / 100f)        // ±1 档
        val brightnessGain = 1f + p.brightness / 100f * 0.6f
        val contrastAmt = p.contrast / 100f
        val highlightAmt = p.highlights / 100f
        val shadowAmt = p.shadows / 100f
        val blackAmt = p.blackPoint / 100f
        val brillianceAmt = p.brilliance / 100f

        for (i in pixels.indices) {
            val px = pixels[i]
            var r = (px shr 16) and 0xFF
            var g = (px shr 8) and 0xFF
            var b = px and 0xFF

            // 曝光
            if (exposureGain != 1f) {
                r = (r * exposureGain).toInt()
                g = (g * exposureGain).toInt()
                b = (b * exposureGain).toInt()
            }

            // 亮度（线性提亮，与曝光互补：曝光偏对数、亮度偏线性）
            if (brightnessGain != 1f) {
                r = (r * brightnessGain).toInt()
                g = (g * brightnessGain).toInt()
                b = (b * brightnessGain).toInt()
            }

            // 高光 / 阴影：按亮度做平滑遮罩
            if (highlightAmt != 0f || shadowAmt != 0f) {
                val luma = (r * 77 + g * 150 + b * 29) shr 8   // 0..255
                val l = luma / 255f
                if (shadowAmt != 0f) {
                    // 暗部权重：l=0 时 1，l=0.5 时 0
                    val wgt = (1f - smoothstep(0f, 0.55f, l))
                    val k = 1f + shadowAmt * wgt * 0.9f
                    r = (r * k).toInt(); g = (g * k).toInt(); b = (b * k).toInt()
                }
                if (highlightAmt != 0f) {
                    val wgt = smoothstep(0.45f, 1f, l)
                    val k = 1f + highlightAmt * wgt * 0.9f
                    r = (r * k).toInt(); g = (g * k).toInt(); b = (b * k).toInt()
                }
            }

            // 黑点：压暗或抬升最暗部
            if (blackAmt != 0f) {
                val shift = blackAmt * 40f
                r = (r + shift).toInt(); g = (g + shift).toInt(); b = (b + shift).toInt()
            }

            // 鲜明度：中间调对比 + 轻微提亮，接近 iOS 的 Brilliance
            if (brillianceAmt != 0f) {
                r = brilliance(r, brillianceAmt)
                g = brilliance(g, brillianceAmt)
                b = brilliance(b, brillianceAmt)
            }

            // 对比度：围绕中灰做 S 曲线
            if (contrastAmt != 0f) {
                r = contrast(r, contrastAmt)
                g = contrast(g, contrastAmt)
                b = contrast(b, contrastAmt)
            }

            pixels[i] = (0xFF shl 24) or
                (clamp8(r) shl 16) or (clamp8(g) shl 8) or clamp8(b)
        }
    }

    /** S 曲线，amount ∈ [-1,1]。 */
    private fun contrast(v: Int, amount: Float): Int {
        val x = v / 255f
        val y = when {
            amount >= 0f -> {
                val s = smoothstep(0f, 1f, x)
                x + (s - x) * amount
            }
            else -> {
                // 降对比：向 0.5 靠
                x + (0.5f - x) * (-amount)
            }
        }
        return (y * 255f).toInt()
    }

    /** 鲜明度：暗部略提、亮部略压，中间调加对比。 */
    private fun brilliance(v: Int, amount: Float): Int {
        val x = v / 255f
        val s = smoothstep(0f, 1f, x)
        val y = x + (s - x) * amount * 0.5f + (x - x * x) * amount * 0.35f
        return (y * 255f).toInt()
    }

    // ==================== 颜色 ====================

    private fun applyColor(pixels: IntArray, p: EditParams) {
        val warm = p.warmth / 100f
        val tintAmt = p.tint / 100f
        val satAmt = p.saturation / 100f
        val vibAmt = p.vibrance / 100f

        if (warm == 0f && tintAmt == 0f && satAmt == 0f && vibAmt == 0f) return

        // 色温：R 升 B 降；色调：G 与 M 方向
        val rGain = 1f + warm * 0.22f
        val bGain = 1f - warm * 0.22f
        val gGain = 1f - tintAmt * 0.16f

        for (i in pixels.indices) {
            val px = pixels[i]
            var r = ((px shr 16) and 0xFF) * rGain
            var g = ((px shr 8) and 0xFF) * gGain
            var b = (px and 0xFF) * bGain

            // 饱和度 / 自然饱和度
            if (satAmt != 0f || vibAmt != 0f) {
                val luma = 0.299f * r + 0.587f * g + 0.114f * b
                var k = 1f + satAmt
                if (vibAmt != 0f) {
                    // 自然饱和度：本来就鲜艳的区域少加，灰色区域多加
                    val chroma = (max(max(r, g), b) - min(min(r, g), b)) / 255f
                    k += vibAmt * (1f - chroma) * 0.9f
                }
                k = k.coerceAtLeast(0f)
                r = luma + (r - luma) * k
                g = luma + (g - luma) * k
                b = luma + (b - luma) * k
            }

            pixels[i] = (0xFF shl 24) or
                (clamp8(r.toInt()) shl 16) or (clamp8(g.toInt()) shl 8) or clamp8(b.toInt())
        }
    }

    // ==================== HSL 分色 ====================

    private fun applyHsl(pixels: IntArray, hsl: HslParams) {
        val centers = HslParams.HUES.map { it.first.toFloat() }
        val n = centers.size

        for (i in pixels.indices) {
            val px = pixels[i]
            val r = ((px shr 16) and 0xFF) / 255f
            val g = ((px shr 8) and 0xFF) / 255f
            val b = (px and 0xFF) / 255f

            val mx = max(r, max(g, b))
            val mn = min(r, min(g, b))
            val chroma = mx - mn
            if (chroma < 0.02f) continue          // 近中性色不做分色，避免灰面算法抖动

            val hue = hueOf(r, g, b, mx, mn, chroma)   // 0..360

            // 余弦窗权重：每个带在 ±45° 内平滑过渡，总和不为 1 也无需归一（参数是增量）
            var hueShift = 0f
            var satMul = 0f
            var lumAdd = 0f
            for (k in 0 until n) {
                val d = angularDistance(hue, centers[k])
                if (d > 45f) continue
                val w = 0.5f * (1f + kotlin.math.cos(d / 45f * Math.PI.toFloat()))
                val band = hsl.band(k)
                if (band.isNeutral()) continue
                hueShift += band.hue / 100f * 30f * w
                satMul += band.saturation / 100f * w
                lumAdd += band.luminance / 100f * w
            }
            if (hueShift == 0f && satMul == 0f && lumAdd == 0f) continue

            var h = (hue + hueShift + 360f) % 360f
            var s = (chroma / mx).coerceIn(0f, 1f) * (1f + satMul)
            var v = mx * (1f + lumAdd)

            s = s.coerceIn(0f, 1f)
            v = v.coerceIn(0f, 1f)

            val (nr, ng, nb) = hsvToRgb(h, s, v)
            pixels[i] = (0xFF shl 24) or
                (clamp8((nr * 255f).toInt()) shl 16) or
                (clamp8((ng * 255f).toInt()) shl 8) or
                clamp8((nb * 255f).toInt())
        }
    }

    private fun hueOf(r: Float, g: Float, b: Float, mx: Float, mn: Float, c: Float): Float {
        if (c < 1e-6f) return 0f
        return when (mx) {
            r -> (60f * ((g - b) / c) + 360f) % 360f
            g -> 60f * ((b - r) / c) + 120f
            else -> 60f * ((r - g) / c) + 240f
        }
    }

    private fun angularDistance(a: Float, b: Float): Float {
        val d = abs(a - b) % 360f
        return if (d > 180f) 360f - d else d
    }

    private fun hsvToRgb(h: Float, s: Float, v: Float): Triple<Float, Float, Float> {
        val c = v * s
        val hh = h / 60f
        val x = c * (1f - abs(hh % 2f - 1f))
        val (r1, g1, b1) = when {
            hh < 1f -> Triple(c, x, 0f)
            hh < 2f -> Triple(x, c, 0f)
            hh < 3f -> Triple(0f, c, x)
            hh < 4f -> Triple(0f, x, c)
            hh < 5f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        val m = v - c
        return Triple(r1 + m, g1 + m, b1 + m)
    }

    // ==================== 工具 ====================

    private fun clamp8(v: Int): Int = if (v < 0) 0 else if (v > 255) 255 else v

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        if (edge1 <= edge0) return if (x < edge0) 0f else 1f
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

}