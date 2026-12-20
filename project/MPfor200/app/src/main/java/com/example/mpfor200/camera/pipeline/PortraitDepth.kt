package com.example.mpfor200.camera.pipeline

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import java.io.File
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine
import kotlin.math.roundToInt

internal data class PortraitAperture(val strength: Float) {
    private val position get() = strength.coerceIn(0f, 1f)
    val radiusFraction: Float get() = position * MAX_RADIUS

    // 滑动距离与虚化半径线性对应，读数沿用五个原有光圈档的标定。
    val label: String get() {
        val value = position
        val (low, high) = segments.first { (_, b) -> value <= b.first }
        val t = (value - low.first) / (high.first - low.first)
        val fNumber = low.second + t * (high.second - low.second)
        return String.format(Locale.ROOT, "f/%.1f", fNumber)
    }

    companion object {
        private const val MAX_RADIUS = .0056f
        val F80 = PortraitAperture(0f)
        val F40 = PortraitAperture(.00135f / MAX_RADIUS)
        val F28 = PortraitAperture(.0025f / MAX_RADIUS)
        val F20 = PortraitAperture(.0039f / MAX_RADIUS)
        val F14 = PortraitAperture(1f)
        private val segments = listOf(F80.strength to 8f, F40.strength to 4f, F28.strength to 2.8f,
            F20.strength to 2f, F14.strength to 1.4f).zipWithNext()
    }
}

internal enum class PortraitFocalLength(val label: String, val equivalentMm: Int) {
    FULL_BODY("全身", 35),
    HALF_BODY("半身", 50),
    FACE("面部", 85);

    fun cropZoom(mainMm: Float): Float = (equivalentMm / mainMm).coerceAtLeast(1f)
}

internal data class PortraitPoint(val x: Float, val y: Float) {
    /** 取景画幅的中央裁切映射。黑边中的点击没有对应的成片位置。 */
    fun inCrop(viewAspect: Float, photoAspect: Float): PortraitPoint? {
        val width = minOf(1f, photoAspect / viewAspect)
        val height = minOf(1f, viewAspect / photoAspect)
        val u = (x - .5f) / width + .5f
        val v = (y - .5f) / height + .5f
        return if (u in 0f..1f && v in 0f..1f) PortraitPoint(u, v) else null
    }
}

internal enum class PortraitPlane { PERSON, BACKGROUND }

internal class PortraitMatte(val width: Int, val height: Int, private val confidence: FloatArray) {
    val hasPerson: Boolean = confidence.count { it >= .72f } >= maxOf(12, confidence.size / 150)
    val usable: Boolean = hasPerson && confidence.count { it <= .22f } >= maxOf(12, confidence.size / 150)

    fun alphaMask(source: Bitmap? = null): Bitmap {
        val w = source?.width ?: width
        val h = source?.height ?: height
        val pixels = IntArray(w * h)
        val values = if (source == null) confidence else {
            source.getPixels(pixels, 0, w, 0, 0, w, h)
            alignedBoundary(pixels, w, h)
        }
        for (i in pixels.indices) {
            pixels[i] = ((values[i].coerceIn(0f, 1f) * 255f).roundToInt() shl 24) or 0xffffff
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    /** 只在轮廓附近用原图颜色引导蒙版，减少发丝、衣领和肩线旁的硬边与溢色。 */
    fun alignedBoundary(pixels: IntArray, w: Int, h: Int): FloatArray {
        val original = FloatArray(w * h) { i -> confidenceAt((i % w + .5f) / w, (i / w + .5f) / h) }
        val aligned = original.copyOf()
        val step = (minOf(w, h) * .009f).roundToInt().coerceAtLeast(1)
        val reach = 2 * step
        val outerOffsets = intArrayOf(-w - 1, -w, -w + 1, -1, 1, w - 1, w, w + 1)
        for (y in step until h - step) for (x in step until w - step) {
            val i = y * w + x
            val center = original[i]
            val left = original[i - step]
            val right = original[i + step]
            val top = original[i - w * step]
            val bottom = original[i + w * step]
            val low = minOf(minOf(center, left, right), top, bottom)
            val high = maxOf(maxOf(center, left, right), top, bottom)
            if (high - low < .11f || low > .84f || high < .16f) continue
            val color = pixels[i]
            var sum = center
            var weight = 1f
            for (dy in -1..1) for (dx in -1..1) {
                if (dx == 0 && dy == 0) continue
                val j = i + step * (dy * w + dx)
                val similarity = 1f / (1f + colorDistance(color, pixels[j]) / 3600f)
                val spatial = if (dx == 0 || dy == 0) 1f else .65f
                val v = spatial * similarity * similarity
                sum += v * original[j]
                weight += v
            }
            aligned[i] = sum / weight

            // 小范围平均容易把细发当作背景、把指缝当作皮肤。只在两侧都有可靠样本时
            // 以局部颜色匹配修正过渡带，同色背景或没有参照时保留原来的判断。
            if (x < reach || y < reach || x >= w - reach || y >= h - reach) continue
            var personSupport = 0f
            var backgroundSupport = 0f
            var personMatch = 0f
            var backgroundMatch = 0f
            for (offset in outerOffsets) {
                val j = i + offset * reach
                val p = original[j]
                val support = smoothStep(maxOf(p, 1f - p), .82f, .93f)
                if (support == 0f) continue
                val match = support * (1f - smoothStep(colorDistance(color, pixels[j]), 900f, 9600f))
                if (p > .5f) {
                    personSupport = maxOf(personSupport, support)
                    personMatch = maxOf(personMatch, match)
                } else {
                    backgroundSupport = maxOf(backgroundSupport, support)
                    backgroundMatch = maxOf(backgroundMatch, match)
                }
            }
            // 两侧分别归一化，避免仅因一侧置信度更高而把同色区域分成硬边。
            val support = minOf(personSupport, backgroundSupport)
            if (support == 0f) continue
            val difference = personMatch / personSupport - backgroundMatch / backgroundSupport
            val trust = support * smoothStep(kotlin.math.abs(difference), .45f, .95f)
            val target = if (difference > 0f) 1f else 0f
            aligned[i] += (target - aligned[i]) * (.90f * trust)
        }
        return aligned
    }

    private fun colorDistance(a: Int, b: Int): Float {
        val dr = (a ushr 16 and 255) - (b ushr 16 and 255)
        val dg = (a ushr 8 and 255) - (b ushr 8 and 255)
        val db = (a and 255) - (b and 255)
        return (dr * dr + 2 * dg * dg + db * db).toFloat()
    }

    fun confidenceAt(u: Float, v: Float): Float {
        val x = (u * width - .5f).coerceIn(0f, width - 1f)
        val y = (v * height - .5f).coerceIn(0f, height - 1f)
        val left = x.toInt()
        val top = y.toInt()
        val right = minOf(left + 1, width - 1)
        val bottom = minOf(top + 1, height - 1)
        val a = confidence[top * width + left] * (1f - (x - left)) + confidence[top * width + right] * (x - left)
        val b = confidence[bottom * width + left] * (1f - (x - left)) + confidence[bottom * width + right] * (x - left)
        return a * (1f - (y - top)) + b * (y - top)
    }

    fun focus(point: PortraitPoint?): PortraitPlane {
        if (point == null) return PortraitPlane.PERSON
        // 在轮廓边缘优先保护人物，手指落在清晰的背景区域才切换至背景焦平面。
        val foreground = maxOf(confidenceAt(point.x, point.y),
            confidenceAt(point.x - .012f, point.y), confidenceAt(point.x + .012f, point.y),
            confidenceAt(point.x, point.y - .012f), confidenceAt(point.x, point.y + .012f))
        return if (foreground >= .30f) PortraitPlane.PERSON else PortraitPlane.BACKGROUND
    }

    fun autoFocusPoint(): PortraitPoint? {
        if (!hasPerson) return null
        // 取有足够连续前景的上半身带，同时避开散落的毛发和影子。
        val step = maxOf(1, width / 96)
        var top = -1
        for (y in 0 until height step step) {
            var count = 0
            var center = 0f
            for (x in 0 until width step step) {
                if (confidence[y * width + x] < .90f) continue
                count++
                center += x
            }
            if (count < maxOf(4, width / step / 16)) continue
            if (top < 0) top = y
            if (y - top >= height * .07f) {
                val u = (center / count + .5f) / width
                val v = (y + .5f) / height
                if (confidenceAt(u, v) >= .85f) return PortraitPoint(u, v)
            }
        }
        return null
    }
}

/** 模型随 APK 安装。预览和平面成片独立推理，拍照不复用取景中的旧蒙版。 */
internal class PortraitSegmenter(stream: Boolean = false) : AutoCloseable {
    private val detector = Segmentation.getClient(SelfieSegmenterOptions.Builder()
        .setDetectorMode(if (stream) SelfieSegmenterOptions.STREAM_MODE else SelfieSegmenterOptions.SINGLE_IMAGE_MODE)
        .enableRawSizeMask().build())

    suspend fun detect(source: Bitmap): PortraitMatte {
        val input = scalePortraitBitmap(source, 512)
        try {
            return suspendCoroutine { continuation ->
                detector.process(InputImage.fromBitmap(input, 0)).addOnCompleteListener(PORTRAIT_CALLBACK) { task ->
                    val result = runCatching {
                        val mask = task.result
                        val buffer = mask.buffer.asFloatBuffer()
                        val values = FloatArray(mask.width * mask.height)
                        buffer.get(values)
                        PortraitMatte(mask.width, mask.height, values)
                    }
                    result.fold(continuation::resume, continuation::resumeWithException)
                }
            }
        } finally {
            if (input !== source) input.recycle()
        }
    }

    override fun close() = detector.close()
}

private val PORTRAIT_CALLBACK = java.util.concurrent.Executor { it.run() }

internal fun scalePortraitBitmap(source: Bitmap, edge: Int): Bitmap {
    val longest = maxOf(source.width, source.height)
    if (longest <= edge) return source
    return Bitmap.createScaledBitmap(source, (source.width * edge / longest).coerceAtLeast(1),
        (source.height * edge / longest).coerceAtLeast(1), true)
}

internal object PortraitDepth {
    fun decode(file: File): Bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
        check(info.size.width.toLong() * info.size.height <= CloudToneMerge.MAX_SOURCE_PIXELS)
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        decoder.isMutableRequired = true
    }

    /** 归一化虚化卷积只采样失焦平面的颜色，亮色人物轮廓不会被卷进背景。 */
    fun overlay(source: Bitmap, matte: PortraitMatte, aperture: PortraitAperture, plane: PortraitPlane): Bitmap? {
        if (!matte.usable || aperture.radiusFraction == 0f) return null
        val scaled = scalePortraitBitmap(source, 960)
        val w = scaled.width
        val h = scaled.height
        val pixels = IntArray(w * h)
        try {
            scaled.getPixels(pixels, 0, w, 0, 0, w, h)
        } finally {
            if (scaled !== source) scaled.recycle()
        }
        val foreground = matte.alignedBoundary(pixels, w, h)
        val opacity = FloatArray(pixels.size)
        val radius = minOf(w, h) * aperture.radiusFraction
        val fields = Array(4) { FloatArray(pixels.size) }
        for (i in pixels.indices) {
            val person = foreground[i]
            val defocus = if (plane == PortraitPlane.PERSON) 1f - person else person
            val a = smoothStep(defocus, .50f, .94f)
            opacity[i] = a
            val weight = smoothStep(defocus, .76f, .98f)
            fields[0][i] = weight
            fields[1][i] = weight * (pixels[i] ushr 16 and 255)
            fields[2][i] = weight * (pixels[i] ushr 8 and 255)
            fields[3][i] = weight * (pixels[i] and 255)
        }
        val scratch = FloatArray(pixels.size)
        for (field in fields) {
            box(field, scratch, w, h, radius, horizontal = true)
            box(scratch, field, w, h, radius, horizontal = false)
            box(field, scratch, w, h, radius, horizontal = true)
            box(scratch, field, w, h, radius, horizontal = false)
        }
        for (i in pixels.indices) {
            val weight = fields[0][i]
            // 轮廓附近可用的同平面样本不足时，连续降低混合强度，避免突然露出一圈清晰边缘。
            val alpha = opacity[i] * smoothStep(weight, .045f, .38f)
            pixels[i] = if (alpha < .004f) 0 else {
                ((alpha * 255f).roundToInt() shl 24) or
                    ((fields[1][i] / weight).roundToInt().coerceIn(0, 255) shl 16) or
                    ((fields[2][i] / weight).roundToInt().coerceIn(0, 255) shl 8) or
                    (fields[3][i] / weight).roundToInt().coerceIn(0, 255)
            }
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun box(input: FloatArray, output: FloatArray, width: Int, height: Int, radius: Float, horizontal: Boolean) {
        val stride = if (horizontal) 1 else width
        val lineCount = if (horizontal) height else width
        val length = if (horizontal) width else height
        // 小于一像素的半径也按比例参与卷积，避免小光圈在低分辨率预览中被强制模糊一整格。
        val core = radius.toInt()
        val tail = radius - core
        val scale = 1f / (2f * radius + 1f)
        for (line in 0 until lineCount) {
            val start = if (horizontal) line * width else line
            var sum = 0f
            for (offset in -core..core) sum += input[start + offset.coerceIn(0, length - 1) * stride]
            for (x in 0 until length) {
                val near = (x - core - 1).coerceIn(0, length - 1)
                val entering = (x + core + 1).coerceIn(0, length - 1)
                output[start + x * stride] = (sum + tail * (input[start + near * stride] +
                    input[start + entering * stride])) * scale
                val leaving = (x - core).coerceIn(0, length - 1)
                sum += input[start + entering * stride] - input[start + leaving * stride]
            }
        }
    }
}

internal fun smoothStep(value: Float, start: Float, end: Float): Float {
    val t = ((value - start) / (end - start)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}
