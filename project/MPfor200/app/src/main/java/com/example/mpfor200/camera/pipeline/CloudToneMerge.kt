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
    fun merge(original: File, reference: File, edited: File, cameraLookId: String? = null) {
        val base = decodePreview(reference)
        val candidate = try {
            decodePreview(edited)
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
        check(sameStructure(basePixels, editedPixels, width, height, strict = cameraLookId != null)) { "model output changed photo structure" }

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
                total / samples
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
                    val left = mapX[x].toInt()
                    val right = minOf(left + 1, width - 1)
                    val xMix = mapX[x] - left
                    var pixel = row[x] and -0x1000000
                    for (channel in toneMap.indices) {
                        val delta = toneMap[channel]
                        val upper = delta[top * width + left] * (1f - xMix) + delta[top * width + right] * xMix
                        val lower = delta[bottom * width + left] * (1f - xMix) + delta[bottom * width + right] * xMix
                        val shift = 16 - 8 * channel
                        val value = (row[x] ushr shift and 255) + (upper * (1f - yMix) + lower * yMix).roundToInt()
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

    private fun decodePreview(file: File): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val width = info.size.width
            val height = info.size.height
            check(width.toLong() * height in 100_000L..32_000_000L)
            val edge = maxOf(width, height)
            if (edge > 640) decoder.setTargetSize(maxOf(1, width * 640 / edge), maxOf(1, height * 640 / edge))
        }

    private fun luma(pixel: Int) =
        (54 * (pixel ushr 16 and 255) + 183 * (pixel ushr 8 and 255) + 19 * (pixel and 255)) ushr 8

    private fun sameStructure(a: IntArray, b: IntArray, width: Int, height: Int, strict: Boolean): Boolean {
        val tileCount = if (strict) 5 else 1
        val dot = DoubleArray(tileCount * tileCount)
        val sourceEnergy = DoubleArray(dot.size)
        val editedEnergy = DoubleArray(dot.size)
        val edgeCounts = IntArray(dot.size)
        for (y in 1 until height - 1) for (x in 1 until width - 1) {
            val i = y * width + x
            val ax = luma(a[i + 1]) - luma(a[i - 1])
            val ay = luma(a[i + width]) - luma(a[i - width])
            val bx = luma(b[i + 1]) - luma(b[i - 1])
            val by = luma(b[i + width]) - luma(b[i - width])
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
