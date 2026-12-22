package com.example.mpfor200.imaging

import android.graphics.Bitmap
import android.graphics.ColorMatrix
import java.util.concurrent.ForkJoinPool
import java.util.concurrent.RecursiveAction
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

internal object CameraTone {
    private val linear = FloatArray(256) { i ->
        val v = i / 255f
        if (v <= .04045f) v / 12.92f else ((v + .055f) / 1.055f).pow(2.4f)
    }
    private const val LINEAR_STEPS = 4096
    private val srgb = FloatArray(LINEAR_STEPS + 1) { i ->
        val v = i.toFloat() / LINEAR_STEPS
        if (v <= .0031308f) v * 12.92f else 1.055f * v.pow(1f / 2.4f) - .055f
    }

    private fun encode(value: Float) = srgb[(value.coerceIn(0f, 1f) * LINEAR_STEPS + .5f).toInt()]
    private fun luma(r: Float, g: Float, b: Float) = .2126f * r + .7152f * g + .0722f * b
    private fun lumaCode(pixel: Int) =
        (54 * (pixel ushr 16 and 255) + 183 * (pixel ushr 8 and 255) + 19 * (pixel and 255)) ushr 8

    private fun luma(pixel: Int) = lumaCode(pixel) / 255f

    internal data class Range(val low: Float, val median: Float, val high: Float, val clipped: Float, val dark: Float) {
        val needsBacklightRecovery: Boolean get() =
            (median < .43f && dark >= .20f && high >= .67f && high - median > .34f && clipped < .30f) ||
                (median < .27f && high < .71f && dark >= .45f)
    }

    internal fun measure(pixels: IntArray): Range {
        require(pixels.isNotEmpty())
        val hist = IntArray(256)
        for (pixel in pixels) hist[(luma(pixel) * 255f).roundToInt()]++
        fun percentile(frac: Float): Float {
            val rank = ((pixels.size - 1) * frac).toInt()
            var seen = 0
            for (i in hist.indices) {
                seen += hist[i]
                if (seen > rank) return i / 255f
            }
            return 1f
        }
        return Range(percentile(.01f), percentile(.50f), percentile(.99f),
            (hist[254] + hist[255]).toFloat() / pixels.size,
            (0..67).sumOf { hist[it] }.toFloat() / pixels.size)
    }

    fun needsBacklightRecovery(source: Bitmap) = measure(sample(source, 160)).needsBacklightRecovery

    private fun sample(source: Bitmap, edge: Int): IntArray {
        val width = source.width
        val height = source.height
        val scale = (edge.toFloat() / maxOf(width, height)).coerceAtMost(1f)
        val w = (width * scale).roundToInt().coerceAtLeast(1)
        val h = (height * scale).roundToInt().coerceAtLeast(1)
        val preview = Bitmap.createScaledBitmap(source, w, h, true)
        return try {
            IntArray(w * h).also { preview.getPixels(it, 0, w, 0, 0, w, h) }
        } finally {
            if (preview !== source) preview.recycle()
        }
    }

    private val previewRange = Range(low = .03f, median = .43f, high = .94f, clipped = 0f, dark = .25f)
    private val workerPool by lazy {
        ForkJoinPool((Runtime.getRuntime().availableProcessors() - 2).coerceIn(1, 4))
    }

    private data class BaseLutKey(val id: String, val strength: Float)
    @Volatile
    private var cachedPreviewBase: Pair<BaseLutKey, IntArray>? = null

    private fun basePreviewLutValues(look: CameraLook, strength: Float): IntArray {
        val key = BaseLutKey(look.id, strength)
        cachedPreviewBase?.let { (cachedKey, cachedValues) ->
            if (cachedKey == key) return cachedValues
        }
        val values = if (look == CameraLook.original || strength <= 0f) {
            ColorLut { r, g, b -> (r shl 16) or (g shl 8) or b }.copyValues()
        } else {
            Renderer(look, previewRange, strength, CameraTonePalette.Neutral).buildColorLut().copyValues()
        }
        cachedPreviewBase = key to values
        return values
    }

    /** 取景只计算色调与空间渐变，照片显影另外保留降噪、细节、颗粒。 */
    internal fun buildPreview(
        look: CameraLook,
        strength: Float,
        palette: CameraTonePalette = CameraTonePalette.Neutral
    ): PreviewLook {
        val values = basePreviewLutValues(look, strength).copyOf()
        if (!palette.isNeutral) palette.applyToArray(values)
        val lut = ColorLut.fromValues(values)
        return PreviewLook(
            lut.toBitmap(),
            matrixApproximation(lut),
            look.parameters.detail.vignette * strength * .0056f,
            look.id,
            strength
        )
    }

    internal data class PreviewLook(
        val lutBitmap: Bitmap,
        val matrix: ColorMatrix,
        val vignette: Float,
        val id: String,
        val strength: Float
    )

    private fun matrixApproximation(lut: ColorLut): ColorMatrix {
        // 居中做数值线性化；旧系统保留冷暖、明暗、黑白和饱和度变化。
        fun color(r: Int, g: Int, b: Int) = lut.apply(0xff000000.toInt() or (r shl 16) or (g shl 8) or b)
        val center = color(128, 128, 128)
        val low = intArrayOf(color(64, 128, 128), color(128, 64, 128), color(128, 128, 64))
        val high = intArrayOf(color(192, 128, 128), color(128, 192, 128), color(128, 128, 192))
        val matrix = FloatArray(20)
        for (index in 0..2) {
            val shift = 16 - index * 8
            var sum = 0f
            for (input in 0..2) {
                val factor = ((high[input] ushr shift and 255) - (low[input] ushr shift and 255)) / 128f
                matrix[index * 5 + input] = factor
                sum += factor
            }
            matrix[index * 5 + 4] = (center ushr shift and 255) - sum * 128f
        }
        matrix[18] = 1f
        return ColorMatrix(matrix)
    }

    fun render(
        source: Bitmap,
        look: CameraLook,
        strength: Float = 1f,
        palette: CameraTonePalette = CameraTonePalette.Neutral
    ): Bitmap {
        if (look == CameraLook.original || look.cloudOnly || strength <= 0f) {
            return if (palette.isNeutral) source else palette.applyToBitmap(source)
        }
        val range = measure(sample(source, 160))
        if (look.backlightOnly && !range.needsBacklightRecovery) {
            return if (palette.isNeutral) source else palette.applyToBitmap(source)
        }
        val result = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        return try {
            val renderer = Renderer(look, range, strength.coerceAtMost(1.4f), palette)
            if (!renderer.renderInStripes(source, result)) {
                renderer.toneAndColor(source, result)
                renderer.finish(result)
            }
            result
        } catch (error: Throwable) {
            result.recycle()
            throw error
        }
    }

    private class Renderer(
        val look: CameraLook,
        range: Range,
        val strength: Float,
        val palette: CameraTonePalette = CameraTonePalette.Neutral
    ) {
        private val paletteGammaLut = if (palette.isNeutral) null else palette.buildGammaLut()
        private val tone = look.parameters.tone
        private val color = look.parameters.color
        private val detail = look.parameters.detail
        private val monochrome = color.saturation <= -100
        private val curve = FloatArray(LINEAR_STEPS + 1) { mapTone(it.toFloat() / LINEAR_STEPS, range) }.apply {
            for (i in 1 until size) this[i] = maxOf(this[i], this[i - 1])
        }
        private val hueDelta = Array(360) { angle -> interpolateBands(angle, color.bands) }
        private val shadow = color.shadow?.let { splitTint(it) }
        private val highlight = color.highlight?.let { splitTint(it) }
        private val wbWarm = color.temp * .00135f * strength
        private val wbTint = color.tint * .00095f * strength

        private fun mapTone(input: Float, range: Range): Float {
            val original = encode(input)
            val exposure = 2f.pow(tone.exposure * .025f * strength)
            val exposed = encode(input * exposure)
            // 分位只轻微影响黑白点，避免强制拉伸雾天、逆光、黑底等画面。
            val span = (range.high - range.low).coerceAtLeast(.28f)
            val normalized = ((exposed - range.low) / span).coerceIn(0f, 1f)
            val t = exposed + (normalized - exposed) * if (look.backlightOnly) .015f else .055f
            if (look.backlightOnly) {
                val exposureMask = 1f - smooth(.36f, .85f, original)
                val lifted = original + (exposed - original) * exposureMask
                val shadowLift = .17f * strength * smooth(.008f, .11f, original) * (1f - smooth(.18f, .57f, original))
                val highlightHold = .12f * strength * smooth(.52f, .89f, original) * (1f - .24f * smooth(.86f, 1f, original))
                return (lifted + shadowLift - highlightHold + .018f * smooth(.86f, 1f, original)).coerceIn(0f, .985f)
            }
            val shadowWeight = smooth(.015f, .16f, t) * (1f - smooth(.26f, .64f, t))
            val highWeight = smooth(.45f, .92f, t)
            val toes = (1f - smooth(0f, .38f, t))
            val shoulder = smooth(.65f, .98f, t)
            val sCurve = t * (1f - t) * (2f * t - 1f)
            val contrast = (tone.contrast + tone.dehaze * .62f) * sCurve * .0105f
            val shading = tone.shadows * shadowWeight * .0031f + tone.highlights * highWeight * .0025f
            val levels = tone.blacks * toes * .0025f + tone.whites * shoulder * .0028f
            val hazeShift = tone.dehaze * (1f - smooth(.10f, .65f, t)) * -.00105f
            return (t + strength * (contrast + shading + levels + hazeShift)).coerceIn(0f, 1f)
        }

        fun toneAndColor(source: Bitmap, dest: Bitmap) {
            val w = dest.width
            val h = dest.height
            val out = IntArray(w)
            val current = IntArray(w)
            val above = IntArray(w)
            val below = IntArray(w)
            val useDenoise = detail.denoiseLuma > 0 || detail.denoiseChroma > 0
            val lut = if (!useDenoise && look.id != "P-03" && look.id != "P-04") buildColorLut() else null
            if (lut != null) {
                for (y in 0 until h) {
                    source.getPixels(current, 0, w, 0, y, w, 1)
                    for (x in current.indices) out[x] = lut.apply(current[x])
                    dest.setPixels(out, 0, w, 0, y, w, 1)
                }
                return
            }
            val axis = if (look.id == "P-03") estimateLightAxis(source) else null
            for (y in 0 until h) {
                val py = (y + .5f) / h * 2f - 1f
                source.getPixels(current, 0, w, 0, y, w, 1)
                if (useDenoise) {
                    source.getPixels(above, 0, w, 0, maxOf(0, y - 2), w, 1)
                    source.getPixels(below, 0, w, 0, minOf(h - 1, y + 2), w, 1)
                }
                for (x in 0 until w) {
                    val px = (x + .5f) / w * 2f - 1f
                    val original = current[x]
                    var r = linear[original ushr 16 and 255]
                    var g = linear[original ushr 8 and 255]
                    var b = linear[original and 255]
                    var lum = luma(r, g, b)
                    if (useDenoise && lum < .22f) {
                        // 局部亮度引导，先压色差，再做亮度去噪。同色暗部更强，跨明暗轮廓权重小。
                        var sumY = 0f
                        var sumR = 0f
                        var sumB = 0f
                        var weight = 1f
                        for (k in 0..3) {
                            val p = when (k) {
                                0 -> current[(x - 2).coerceAtLeast(0)]
                                1 -> current[(x + 2).coerceAtMost(w - 1)]
                                2 -> above[x]
                                else -> below[x]
                            }
                            val nr = linear[p ushr 16 and 255]
                            val ng = linear[p ushr 8 and 255]
                            val nb = linear[p and 255]
                            val ny = luma(nr, ng, nb)
                            val d = (ny - lum) / (.014f + lum * .15f)
                            val wt = 1f / (1f + d * d * 3f)
                            weight += wt
                            sumY += (ny - lum) * wt
                            sumR += ((nr - ny) - (r - lum)) * wt
                            sumB += ((nb - ny) - (b - lum)) * wt
                        }
                        val mask = (1f - smooth(.07f, .22f, lum)) * strength / weight
                        val cr = sumR * mask * detail.denoiseChroma * .034f
                        val cb = sumB * mask * detail.denoiseChroma * .034f
                        val dy = sumY * mask * detail.denoiseLuma * .032f
                        r = (r + cr + dy).coerceAtLeast(0f)
                        g = (g + dy - (.2126f * cr + .0722f * cb) / .7152f).coerceAtLeast(0f)
                        b = (b + cb + dy).coerceAtLeast(0f)
                        lum = luma(r, g, b)
                    }
                    val field = axis?.let { .5f + .5f * (it.first * px + it.second * py) }
                    out[x] = grade(original, r, g, b, lum, field, py)
                }
                dest.setPixels(out, 0, w, 0, y, w, 1)
            }
        }

        private fun grade(original: Int, lr: Float, lg: Float, lb: Float, lum: Float, field: Float?, py: Float): Int {
            val yOriginal = encode(lum)
            var targetY = curve[(lum.coerceIn(0f, 1f) * LINEAR_STEPS + .5f).toInt()]
            val preserveHighlight = 1f - smooth(.58f, .99f, yOriginal)
            if (field != null) {
                targetY += (smooth(.10f, .90f, field) - .54f) * .32f * strength *
                    preserveHighlight * smooth(.015f, .26f, yOriginal)
            }
            if (look.id == "P-04") targetY -= .10f * strength * smooth(.40f, 1f, py) * preserveHighlight
            if (look.id == "P-10") targetY -= .08f * strength * smooth(.18f, .78f, yOriginal)
            targetY = targetY.coerceIn(0f, 1f)
            if (monochrome) {
                val base = argb(original, targetY, targetY, targetY)
                return paletteGammaLut?.let { palette.applyPixel(base, it) } ?: base
            }

            // 仅移动亮度基准。彩色分量在此后才接受白平衡、HSL 和分离色调。
            val sr = encode(lr)
            val sg = encode(lg)
            val sb = encode(lb)
            val sy = luma(sr, sg, sb)
            val wbMask = .45f + .55f * (1f - abs(sy * 2f - 1f))
            val r = sr - sy + targetY + (wbWarm + wbTint * .45f) * wbMask
            val g = sg - sy + targetY - wbTint * wbMask
            val b = sb - sy + targetY + (-wbWarm + wbTint * .35f) * wbMask
            val graded = finishColor(original, r, g, b, targetY)
            return paletteGammaLut?.let { palette.applyPixel(graded, it) } ?: graded
        }

        fun buildColorLut(): ColorLut = ColorLut { r, g, b ->
            val red = linear[r]
            val green = linear[g]
            val blue = linear[b]
            grade(0, red, green, blue, luma(red, green, blue), field = null, py = 0f)
        }

        private fun finishColor(original: Int, red: Float, green: Float, blue: Float, y: Float): Int {
            var r = red
            var g = green
            var b = blue
            val mx = maxOf(r, g, b)
            val mn = minOf(r, g, b)
            val chroma = mx - mn
            val hue = hueOf(r, g, b, mx, chroma)
            val hsl = hueDelta[hue.toInt().coerceIn(0, 359)]
            val skin = smooth(8f, 23f, hue) * (1f - smooth(42f, 64f, hue)) * smooth(.07f, .18f, chroma)
            val y2 = (y + hsl.light * strength * smooth(.025f, .14f, chroma)).coerceIn(0f, 1f)
            val sat = (1f + strength * (color.saturation * .010f +
                color.vibrance * .009f * (1f - chroma.coerceIn(0f, 1f)) * (1f - .38f * skin) + hsl.saturation))
                .coerceIn(0f, 2.2f)
            if (hsl.hue != 0f && chroma > 1e-4f) {
                val shifted = (hue + hsl.hue * strength + 360f) % 360f
                val t = shifted / 60f
                val next = chroma * (1f - abs(t % 2f - 1f))
                r = if (t < 1f || t >= 5f) chroma else if (t < 2f || t >= 4f) next else 0f
                g = if (t in 1f..<3f) chroma else if (t < 1f || t < 4f) next else 0f
                b = if (t in 3f..<5f) chroma else if (t in 2f..<3f || t >= 5f) next else 0f
            }
            val originalY = luma(r, g, b)
            var dr = (r - originalY) * sat
            var dg = (g - originalY) * sat
            var db = (b - originalY) * sat
            if (shadow != null) {
                val mid = color.shadow!!.balance
                val weight = (1f - smooth(mid * .68f, mid + .23f, y2)) *
                    smooth(.004f, .105f, y2) * strength * (1f - .5f * skin)
                dr += shadow[0] * weight
                dg += shadow[1] * weight
                db += shadow[2] * weight
            }
            if (highlight != null) {
                val mid = color.highlight!!.balance
                val weight = smooth(mid - .27f, mid, y2) * (1f - smooth(.88f, 1f, y2)) * strength
                dr += highlight[0] * weight
                dg += highlight[1] * weight
                db += highlight[2] * weight
            }
            // 仅在超出可表达色域时压缩色差，避免单通道裁剪产生伪色。
            val over = maxOf(dr, dg, db, .0001f)
            val under = -minOf(dr, dg, db, -.0001f)
            val gamut = minOf(1f, (1f - y2) / over, y2 / under)
            return argb(original, y2 + dr * gamut, y2 + dg * gamut, y2 + db * gamut)
        }

        /**
         * 每段从同一原片读取，保留上下采样边界，在写回前完成色调和细节。
         * 不争抢可写像素，也不需要第二份全尺寸中间位图。
         */
        fun renderInStripes(source: Bitmap, dest: Bitmap): Boolean {
            if (dest.width.toLong() * dest.height < 600_000L || tone.clarity <= -20 ||
                detail.denoiseLuma > 0 || detail.denoiseChroma > 0) return false
            val w = dest.width
            val h = dest.height
            val lut = if (look.id == "P-03" || look.id == "P-04") null else buildColorLut()
            val axis = if (look.id == "P-03") estimateLightAxis(source) else null
            val kernel = DetailKernel(w, h)
            val parts = (h + 95) / 96
            fun stripe(part: Int) {
                val first = part * 96
                val end = minOf(h, first + 96)
                val top = maxOf(0, first - kernel.midRadius)
                val bottom = minOf(h, end + kernel.midRadius)
                val color = IntArray(w * (bottom - top))
                synchronized(source) { source.getPixels(color, 0, w, 0, top, w, bottom - top) }
                if (lut != null) {
                    for (i in color.indices) color[i] = lut.apply(color[i])
                } else {
                    for (y in top until bottom) {
                        val py = (y + .5f) / h * 2f - 1f
                        val row = (y - top) * w
                        for (x in 0 until w) {
                            val p = color[row + x]
                            val r = linear[p ushr 16 and 255]
                            val g = linear[p ushr 8 and 255]
                            val b = linear[p and 255]
                            val field = axis?.let { .5f + .5f * (it.first * ((x + .5f) / w * 2f - 1f) + it.second * py) }
                            color[row + x] = grade(p, r, g, b, luma(r, g, b), field, py)
                        }
                    }
                }
                if (!kernel.active) {
                    synchronized(dest) {
                        dest.setPixels(color, (first - top) * w, w, 0, first, w, end - first)
                    }
                    return
                }
                val luma = IntArray(color.size) { lumaCode(color[it]) }
                val out = IntArray(w * (end - first))
                for (y in first until end) {
                    val yy = kernel.vertical[y]
                    val center = (y - top) * w
                    val upper = (maxOf(0, y - kernel.smallRadius) - top) * w
                    val lower = (minOf(h - 1, y + kernel.smallRadius) - top) * w
                    val farUp = (maxOf(0, y - kernel.midRadius) - top) * w
                    val farDown = (minOf(h - 1, y + kernel.midRadius) - top) * w
                    val output = (y - first) * w
                    for (x in 0 until w) {
                        val p = color[center + x]
                        val level = luma[center + x] / 255f
                        val near = (luma[center + kernel.nearLeft[x]] + luma[center + kernel.nearRight[x]] +
                            luma[upper + x] + luma[lower + x]) * (1f / 1020f)
                        val far = if (tone.clarity == 0) near else
                            (luma[center + kernel.farLeft[x]] + luma[center + kernel.farRight[x]] +
                                luma[farUp + x] + luma[farDown + x]) * (1f / 1020f)
                        out[output + x] = kernel.pixel(p, x, y, yy, level, near, far)
                    }
                }
                synchronized(dest) { dest.setPixels(out, 0, w, 0, first, w, end - first) }
            }
            class Stripes(private val from: Int, private val to: Int) : RecursiveAction() {
                override fun compute() {
                    if (to - from == 1) stripe(from)
                    else {
                        val half = (from + to) / 2
                        invokeAll(Stripes(from, half), Stripes(half, to))
                    }
                }
            }
            workerPool.invoke(Stripes(0, parts))
            return true
        }

        /** 细节参数与暗角查表在整张照片上共享，旧路径和分段路径使用同一个像素运算。 */
        private inner class DetailKernel(w: Int, h: Int) {
            val active = tone.clarity != 0 || detail.sharpen > 0 || detail.texture != 0 ||
                detail.vignette != 0 || detail.grain != 0
            val smallRadius = (maxOf(w, h) / 1700).coerceIn(1, 3)
            val midRadius = (maxOf(w, h) / 580).coerceIn(2, 8)
            val nearLeft = IntArray(w) { maxOf(0, it - smallRadius) }
            val nearRight = IntArray(w) { minOf(w - 1, it + smallRadius) }
            val farLeft = IntArray(w) { maxOf(0, it - midRadius) }
            val farRight = IntArray(w) { minOf(w - 1, it + midRadius) }
            private val horizontal = FloatArray(w) { coordinate(it, w) }
            val vertical = FloatArray(h) { coordinate(it, h) }
            private val falloff = FloatArray(513) { index ->
                val distance = sqrt(index / 512f)
                val gain = cos(smooth(.26f, 1f, distance) * (PI * .5).toFloat())
                (1f - gain * gain) * detail.vignette * .0056f
            }
            private val edgeWeights = FloatArray(256) { smooth(.008f, .045f, it / 255f) }
            private val grainWeights = FloatArray(256) { code ->
                val lum = code / 255f
                smooth(.035f, .33f, lum) * (1f - .75f * smooth(.50f, .95f, lum)) * detail.grain * .00155f
            }
            private val clarityGain = tone.clarity * .014f
            private val textureGain = detail.texture * .011f
            private val sharpenGain = detail.sharpen.coerceAtLeast(0) * .012f

            fun pixel(p: Int, x: Int, y: Int, yy: Float, lum: Float, near: Float, far: Float, glow: Float = 0f): Int {
                val fine = lum - near
                val clarity = (near - far).coerceIn(-.11f, .11f) * clarityGain
                val texture = fine.coerceIn(-.075f, .075f) * textureGain
                val edgeMask = edgeWeights[(abs(fine) * 255f + .5f).toInt().coerceAtMost(255)]
                val sharpen = fine.coerceIn(-.07f, .07f) * sharpenGain * edgeMask
                val grain = if (detail.grain == 0) 0f else {
                    val hash = (x * 374761393 xor y * 668265263) * 1274126177
                    val noise = ((hash xor (hash ushr 15)) ushr 24) / 255f - .5f
                    noise * grainWeights[(lum * 255f + .5f).toInt()]
                }
                val vignette = lum * falloff[((horizontal[x] + yy) * 256f).toInt()]
                val r = p ushr 16 and 255
                val g = p ushr 8 and 255
                val b = p and 255
                val delta = ((clarity + texture + sharpen + glow + grain + vignette) * strength * 255f)
                    .roundToInt().coerceIn(-minOf(r, g, b), 255 - maxOf(r, g, b))
                return (p and -0x1000000) or ((r + delta) shl 16) or ((g + delta) shl 8) or (b + delta)
            }

            private fun coordinate(value: Int, size: Int): Float {
                val v = (value + .5f) / size * 2f - 1f
                return v * v
            }
        }

        fun finish(bitmap: Bitmap) {
            val w = bitmap.width
            val h = bitmap.height
            val kernel = DetailKernel(w, h)
            if (!kernel.active) return
            val soft = if (tone.clarity <= -20) highlightGlow(bitmap) else null
            val row = IntArray(w)
            val midRadius = kernel.midRadius
            val ring = Array(2 * midRadius + 1) { IntArray(w) }
            fun loadLuma(y: Int) {
                bitmap.getPixels(row, 0, w, 0, y, w, 1)
                val dst = ring[y % ring.size]
                for (x in row.indices) dst[x] = lumaCode(row[x])
            }
            for (y in 0..midRadius.coerceAtMost(h - 1)) loadLuma(y)
            val output = IntArray(w)
            for (y in 0 until h) {
                val yy = kernel.vertical[y]
                fun lumaRow(offset: Int) = ring[(y + offset).coerceIn(0, h - 1) % ring.size]
                val center = lumaRow(0)
                val upper = lumaRow(-kernel.smallRadius)
                val lower = lumaRow(kernel.smallRadius)
                val fartherUp = lumaRow(-midRadius)
                val fartherDown = lumaRow(midRadius)
                bitmap.getPixels(row, 0, w, 0, y, w, 1)
                for (x in 0 until w) {
                    val lum = center[x] / 255f
                    val near = (center[kernel.nearLeft[x]] + center[kernel.nearRight[x]] +
                        upper[x] + lower[x]) * (1f / 1020f)
                    val far = (center[kernel.farLeft[x]] + center[kernel.farRight[x]] +
                        fartherUp[x] + fartherDown[x]) * (1f / 1020f)
                    val glow = if (soft == null) 0f else soft.at(x, y, w, h) * .25f * (1f - lum) * smooth(.05f, .27f, lum)
                    output[x] = kernel.pixel(row[x], x, y, yy, lum, near, far, glow)
                }
                bitmap.setPixels(output, 0, w, 0, y, w, 1)
                val next = y + midRadius + 1
                if (next < h) loadLuma(next)
            }
        }
    }

    /**
     * 固定场景曲线与色彩运算在 33³ 格点预计算。四面体插值保留连续过渡，
     * 全尺寸照片按行处理，避免每个像素重复算 HSL 和曲线。
     */
    private class ColorLut private constructor(private val values: IntArray) {
        private val grid = 33
        private val redStride = grid * grid
        private val base = IntArray(256) { (it * 32 / 255).coerceAtMost(31) }
        private val weight = IntArray(256) { (it * 32 - 255 * base[it]) * 256 / 255 }

        constructor(grade: (Int, Int, Int) -> Int) : this(IntArray(33 * 33 * 33).also { arr ->
            val stride = 33 * 33
            for (r in 0 until 33) for (g in 0 until 33) for (b in 0 until 33) {
                arr[r * stride + g * 33 + b] = grade((r * 255 + 16) / 32, (g * 255 + 16) / 32, (b * 255 + 16) / 32)
            }
        })

        fun copyValues(): IntArray = values.copyOf()

        companion object {
            fun fromValues(values: IntArray): ColorLut = ColorLut(values)
        }

        fun toBitmap(): Bitmap {
            val opaque = IntArray(values.size) { values[it] or 0xff000000.toInt() }
            return Bitmap.createBitmap(opaque, grid, grid * grid, Bitmap.Config.ARGB_8888)
        }

        fun apply(pixel: Int): Int {
            val r = pixel ushr 16 and 255
            val g = pixel ushr 8 and 255
            val b = pixel and 255
            val index = base[r] * redStride + base[g] * grid + base[b]
            val wr = weight[r]
            val wg = weight[g]
            val wb = weight[b]
            val c0 = values[index]
            val c3 = values[index + redStride + grid + 1]
            val c1: Int
            val c2: Int
            val max: Int
            val mid: Int
            val min: Int
            if (wr >= wg && wg >= wb) {
                c1 = values[index + redStride]; c2 = values[index + redStride + grid]; max = wr; mid = wg; min = wb
            } else if (wr >= wb && wb >= wg) {
                c1 = values[index + redStride]; c2 = values[index + redStride + 1]; max = wr; mid = wb; min = wg
            } else if (wb >= wr && wr >= wg) {
                c1 = values[index + 1]; c2 = values[index + 1 + redStride]; max = wb; mid = wr; min = wg
            } else if (wb >= wg && wg >= wr) {
                c1 = values[index + 1]; c2 = values[index + 1 + grid]; max = wb; mid = wg; min = wr
            } else if (wg >= wb && wb >= wr) {
                c1 = values[index + grid]; c2 = values[index + grid + 1]; max = wg; mid = wb; min = wr
            } else {
                c1 = values[index + grid]; c2 = values[index + grid + redStride]; max = wg; mid = wr; min = wb
            }
            val w0 = 256 - max
            val w1 = max - mid
            val w2 = mid - min
            val w3 = min
            // 分开红蓝和绿色做定点插值，整数槽位之间不会进位。
            val rb = ((c0 and 0xff00ff) * w0 + (c1 and 0xff00ff) * w1 +
                (c2 and 0xff00ff) * w2 + (c3 and 0xff00ff) * w3 + 0x800080) ushr 8 and 0xff00ff
            val green = ((c0 and 0xff00) * w0 + (c1 and 0xff00) * w1 +
                (c2 and 0xff00) * w2 + (c3 and 0xff00) * w3 + 0x8000) ushr 8 and 0xff00
            return (pixel and -0x1000000) or rb or green
        }
    }

    private class Glow(val width: Int, val height: Int, val values: FloatArray) {
        fun at(x: Int, y: Int, fullW: Int, fullH: Int): Float {
            val u = ((x + .5f) * width / fullW - .5f).coerceIn(0f, width - 1f)
            val v = ((y + .5f) * height / fullH - .5f).coerceIn(0f, height - 1f)
            val a = u.toInt()
            val b = v.toInt()
            val right = minOf(width - 1, a + 1)
            val lower = minOf(height - 1, b + 1)
            val tx = u - a
            val ty = v - b
            val top = values[b * width + a] * (1f - tx) + values[b * width + right] * tx
            val bottom = values[lower * width + a] * (1f - tx) + values[lower * width + right] * tx
            return top * (1f - ty) + bottom * ty
        }
    }

    private fun highlightGlow(bitmap: Bitmap): Glow {
        val scale = (512f / maxOf(bitmap.width, bitmap.height)).coerceAtMost(1f)
        val w = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
        val h = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
        val values = sample(bitmap, 512).map { smooth(.62f, .96f, luma(it)) }.toFloatArray()
        val temp = FloatArray(values.size)
        val out = FloatArray(values.size)
        val radius = (16f * scale).roundToInt().coerceAtLeast(2)
        val sigma = maxOf(.8f, radius / 2.2f)
        val weights = FloatArray(radius * 2 + 1) { i -> exp(-((i - radius) / sigma).pow(2) * .5f) }
        val weight = weights.sum()
        for (y in 0 until h) for (x in 0 until w) {
            for (i in -radius..radius) temp[y * w + x] += values[y * w + (x + i).coerceIn(0, w - 1)] * weights[i + radius]
        }
        for (y in 0 until h) for (x in 0 until w) {
            for (i in -radius..radius) out[y * w + x] += temp[(y + i).coerceIn(0, h - 1) * w + x] * weights[i + radius]
            out[y * w + x] /= weight * weight
        }
        return Glow(w, h, out)
    }

    private fun estimateLightAxis(bitmap: Bitmap): Pair<Float, Float> {
        val scale = (96f / maxOf(bitmap.width, bitmap.height)).coerceAtMost(1f)
        val w = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
        val h = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
        val pixels = sample(bitmap, 96)
        var dx = 0f
        var dy = 0f
        for (y in 0 until h) for (x in 0 until w) {
            val value = luma(pixels[y * w + x]).coerceIn(.07f, .88f)
            dx += value * ((x + .5f) / w * 2f - 1f)
            dy += value * ((y + .5f) / h * 2f - 1f)
        }
        val norm = abs(dx) + abs(dy)
        return if (norm < pixels.size * .010f) 0f to -1f else (dx / norm) to (dy / norm)
    }

    private data class HueDelta(val hue: Float, val saturation: Float, val light: Float)

    private fun interpolateBands(angle: Int, bands: List<HueBand>): HueDelta {
        val centers = Hue.entries
        val left = centers.indexOfLast { it.center <= angle }.coerceAtLeast(0)
        val right = (left + 1) % centers.size
        val end = if (right == 0) 360f else centers[right].center
        val fraction = (angle - centers[left].center) / (end - centers[left].center)
        val w = .5f - .5f * cos(fraction * PI.toFloat())
        val a = bands.firstOrNull { it.hue == centers[left] }
        val b = bands.firstOrNull { it.hue == centers[right] }
        return HueDelta((a?.h ?: 0) * (1f - w) + (b?.h ?: 0) * w,
            ((a?.s ?: 0) * (1f - w) + (b?.s ?: 0) * w) * .011f,
            ((a?.l ?: 0) * (1f - w) + (b?.l ?: 0) * w) * .0034f)
    }

    private fun splitTint(tone: SplitTone): FloatArray {
        val h = tone.hue / 60f
        fun v(n: Int) = (1f - ((n + h) % 6f).coerceAtMost(4f).let { minOf(it, 4f - it, 1f) }.coerceAtLeast(0f))
        val r = v(5)
        val g = v(3)
        val b = v(1)
        val y = luma(r, g, b)
        val scale = tone.saturation * .0065f
        return floatArrayOf((r - y) * scale, (g - y) * scale, (b - y) * scale)
    }

    private fun hueOf(r: Float, g: Float, b: Float, max: Float, chroma: Float): Float {
        if (chroma < 1e-5f) return 0f
        return when (max) {
            r -> ((g - b) / chroma * 60f + 360f) % 360f
            g -> ((b - r) / chroma + 2f) * 60f
            else -> ((r - g) / chroma + 4f) * 60f
        }
    }

    private fun smooth(from: Float, to: Float, value: Float): Float {
        val t = ((value - from) / (to - from)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun argb(source: Int, r: Float, g: Float, b: Float) =
        (source and -0x1000000) or ((r * 255f + .5f).toInt().coerceIn(0, 255) shl 16) or
            ((g * 255f + .5f).toInt().coerceIn(0, 255) shl 8) or (b * 255f + .5f).toInt().coerceIn(0, 255)
}
