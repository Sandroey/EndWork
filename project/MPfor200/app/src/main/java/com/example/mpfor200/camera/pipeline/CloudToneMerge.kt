package com.example.mpfor200.camera.pipeline

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

internal object CloudToneMerge {
    const val MAX_SOURCE_PIXELS = 34_000_000L

    /** 即梦只提供低频色调变化。用同一张本地照片的像素恢复原生纹理和尺寸。 */
    fun merge(original: File, reference: File, edited: File, cameraLookId: String? = null, portrait: PortraitMatte? = null) {
        val edge = if (portrait != null) 1152 else 640
        val base = decodePreview(reference, edge)
        val candidate = try {
            decodePreview(edited, edge)
        } catch (e: Exception) {
            base.recycle()
            throw e
        }
        val width = base.width
        val height = base.height
        val basePixels: IntArray
        val editedPixels: IntArray
        try {
            check(abs(candidate.width.toFloat() * height / (candidate.height * width) - 1f) < .025f)
            val aligned = Bitmap.createScaledBitmap(candidate, width, height, true)
            try {
                basePixels = IntArray(width * height).also { base.getPixels(it, 0, width, 0, 0, width, height) }
                editedPixels = IntArray(width * height).also { aligned.getPixels(it, 0, width, 0, 0, width, height) }
            } finally {
                if (aligned !== candidate) aligned.recycle()
            }
        } finally {
            base.recycle()
            candidate.recycle()
        }
        check(sameStructure(basePixels, editedPixels, width, height, strict = cameraLookId != null || portrait != null)) {
            "model output changed photo structure"
        }

        // 夜景精修以去噪、去彩点与去灰雾为核心，不能把含大量高频噪点的原图像素直接叠加回来。
        // 校验结构一致后，保留即梦降噪后的干净画面并按原图尺寸对齐输出。
        if (cameraLookId == null && portrait == null) {
            var targetW = 0
            var targetH = 0
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(original)) { decoder, info, _ ->
                targetW = info.size.width
                targetH = info.size.height
                check(targetW.toLong() * targetH <= MAX_SOURCE_PIXELS)
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.setTargetSize(1, 1)
            }.recycle()
            val cleaned = ImageDecoder.decodeBitmap(ImageDecoder.createSource(edited)) { decoder, info, _ ->
                check(info.size.width.toLong() * info.size.height in 100_000L..MAX_SOURCE_PIXELS)
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
            val outputBmp = if (cleaned.width != targetW || cleaned.height != targetH) {
                Bitmap.createScaledBitmap(cleaned, targetW, targetH, true).also {
                    if (it !== cleaned) cleaned.recycle()
                }
            } else {
                cleaned
            }
            try {
                edited.outputStream().use { check(outputBmp.compress(Bitmap.CompressFormat.JPEG, 96, it)) }
            } finally {
                outputBmp.recycle()
            }
            return
        }

        val interior = portrait?.let { portraitInterior(it, basePixels, width, height) }
        val toneMap = Array(3) { channel ->
            val shift = 16 - 8 * channel
            IntArray(width * height) { i ->
                val x = i % width
                val y = i / width
                var total = 0
                var samples = 0
                for (dy in -1..1) for (dx in -1..1) {
                    val j = (y + dy).coerceIn(0, height - 1) * width + (x + dx).coerceIn(0, width - 1)
                    total += (editedPixels[j] ushr shift and 255) - (basePixels[j] ushr shift and 255)
                    samples++
                }
                if (interior == null) total / samples else (total.toFloat() / samples * interior[i]).roundToInt()
            }
        }

        val full = ImageDecoder.decodeBitmap(ImageDecoder.createSource(original)) { decoder, info, _ ->
            check(info.size.width.toLong() * info.size.height <= MAX_SOURCE_PIXELS)
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.isMutableRequired = true
        }
        try {
            val row = IntArray(full.width)
            val mapX = FloatArray(full.width) { x -> ((x + .5f) * width / full.width - .5f).coerceIn(0f, width - 1f) }
            for (y in 0 until full.height) {
                val mapY = ((y + .5f) * height / full.height - .5f).coerceIn(0f, height - 1f)
                val top = mapY.toInt()
                val bottom = minOf(top + 1, height - 1)
                val yMix = mapY - top
                full.getPixels(row, 0, full.width, 0, y, full.width, 1)
                for (x in row.indices) {
                    // 人物遮罩和连续的肤色权重共同限制色差，保护背景、服装和发丝轮廓。
                    val portraitWeight = portrait?.let {
                        smoothStep(it.confidenceAt((x + .5f) / full.width, (y + .5f) / full.height), .86f, .99f) *
                            skinWeight(row[x])
                    } ?: 1f
                    if (portraitWeight == 0f) continue
                    val left = mapX[x].toInt()
                    val right = minOf(left + 1, width - 1)
                    val xMix = mapX[x] - left
                    var pixel = row[x] and -0x1000000
                    for (channel in toneMap.indices) {
                        val delta = toneMap[channel]
                        val upper = delta[top * width + left] * (1f - xMix) + delta[top * width + right] * xMix
                        val lower = delta[bottom * width + left] * (1f - xMix) + delta[bottom * width + right] * xMix
                        val shift = 16 - 8 * channel
                        val change = upper * (1f - yMix) + lower * yMix
                        val deltaValue = if (portrait == null) change else change.coerceIn(-24f, 24f) * portraitWeight
                        val value = (row[x] ushr shift and 255) + deltaValue.roundToInt()
                        pixel = pixel or (value.coerceIn(0, 255) shl shift)
                    }
                    if (cameraLookId == "S17") {
                        val gray = luma(pixel)
                        pixel = (pixel and -0x1000000) or (gray shl 16) or (gray shl 8) or gray
                    }
                    row[x] = pixel
                }
                full.setPixels(row, 0, full.width, 0, y, full.width, 1)
            }
            edited.outputStream().use { check(full.compress(Bitmap.CompressFormat.JPEG, 96, it)) }
        } finally {
            full.recycle()
        }
    }

    private fun decodePreview(file: File, maxEdge: Int): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val width = info.size.width
            val height = info.size.height
            check(width.toLong() * height in 100_000L..32_000_000L)
            val edge = maxOf(width, height)
            if (edge > maxEdge) decoder.setTargetSize(maxOf(1, width * maxEdge / edge), maxOf(1, height * maxEdge / edge))
        }

    private fun luma(pixel: Int) =
        (54 * (pixel ushr 16 and 255) + 183 * (pixel ushr 8 and 255) + 19 * (pixel and 255)) ushr 8

    /** 在参考图上为精修留出一圈保护区，避免肤色色差越过碎发、指缝和衣领。 */
    private fun portraitInterior(matte: PortraitMatte, pixels: IntArray, w: Int, h: Int): FloatArray {
        val aligned = matte.alignedBoundary(pixels, w, h)
        val weights = FloatArray(pixels.size)
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            if (aligned[i] <= .84f) continue
            var support = aligned[i]
            val center = luma(pixels[i])
            var contrast = 0
            for (dy in -1..1) for (dx in -1..1) {
                val j = (y + dy).coerceIn(0, h - 1) * w + (x + dx).coerceIn(0, w - 1)
                support = minOf(support, aligned[j])
                contrast = maxOf(contrast, abs(center - luma(pixels[j])))
            }
            weights[i] = smoothStep(support, .84f, .98f) * (1f - smoothStep(contrast.toFloat(), 28f, 76f))
        }
        return weights
    }

    private fun skinWeight(pixel: Int): Float {
        val red = (pixel ushr 16 and 255).toFloat()
        val green = (pixel ushr 8 and 255).toFloat()
        val blue = (pixel and 255).toFloat()
        val cb = 128f - .1687f * red - .3313f * green + .5f * blue
        val cr = 128f + .5f * red - .4187f * green - .0813f * blue
        // 中性灰的 Cr 为 128，避免灰白衣物也沾上肤色修正。
        return smoothStep(cb, 68f, 89f) * (1f - smoothStep(cb, 127f, 144f)) *
            smoothStep(cr, 129f, 138f) * (1f - smoothStep(cr, 173f, 198f))
    }

    private fun smoothLuma(pixels: IntArray, width: Int, height: Int, radius: Int): IntArray {
        val raw = IntArray(pixels.size) { luma(pixels[it]) }
        if (radius <= 0) return raw
        val tmp = IntArray(pixels.size)
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                var sum = 0
                var count = 0
                for (dx in -radius..radius) {
                    val nx = (x + dx).coerceIn(0, width - 1)
                    sum += raw[row + nx]
                    count++
                }
                tmp[row + x] = sum / count
            }
        }
        val out = IntArray(pixels.size)
        for (y in 0 until height) {
            for (x in 0 until width) {
                var sum = 0
                var count = 0
                for (dy in -radius..radius) {
                    val ny = (y + dy).coerceIn(0, height - 1)
                    sum += tmp[ny * width + x]
                    count++
                }
                out[y * width + x] = sum / count
            }
        }
        return out
    }

    private fun sameStructure(a: IntArray, b: IntArray, width: Int, height: Int, strict: Boolean): Boolean {
        // 夜景原片常含大量高感像素噪点，非严格模式先做 5x5 平滑再比对主结构梯度，避免正常降噪被误判为构图变化。
        val lumaA = smoothLuma(a, width, height, if (strict) 0 else 2)
        val lumaB = smoothLuma(b, width, height, if (strict) 0 else 2)
        val tileCount = if (strict) 5 else 1
        val dot = DoubleArray(tileCount * tileCount)
        val sourceEnergy = DoubleArray(dot.size)
        val editedEnergy = DoubleArray(dot.size)
        val edgeCounts = IntArray(dot.size)
        for (y in 1 until height - 1) for (x in 1 until width - 1) {
            val i = y * width + x
            val ax = lumaA[i + 1] - lumaA[i - 1]
            val ay = lumaA[i + width] - lumaA[i - width]
            val bx = lumaB[i + 1] - lumaB[i - 1]
            val by = lumaB[i + width] - lumaB[i - width]
            if (maxOf(abs(ax) + abs(ay), abs(bx) + abs(by)) < 18) continue
            val tile = (y * tileCount / height) * tileCount + x * tileCount / width
            edgeCounts[tile]++
            dot[tile] += ax * bx + ay * by
            sourceEnergy[tile] += ax * ax + ay * ay
            editedEnergy[tile] += bx * bx + by * by
        }
        fun similarity(dot: Double, a: Double, b: Double) =
            if (a > 0.0 && b > 0.0) dot / sqrt(a * b) else 0.0

        if (edgeCounts.sum() >= width * height / 250 &&
            similarity(dot.sum(), sourceEnergy.sum(), editedEnergy.sum()) < if (strict) .60 else .45) return false
        if (strict) {
            // 全图构图相同也可能只变动一扇窗或一个人。再检查含明显边缘的局部区域。
            val minEdges = maxOf(16, width * height / (dot.size * 100))
            for (i in dot.indices) {
                if (edgeCounts[i] >= minEdges &&
                    similarity(dot[i], sourceEnergy[i], editedEnergy[i]) < .24) return false
            }
        }
        return true
    }
}
