package com.example.mpfor200.camera.pipeline

import android.graphics.Bitmap
import kotlin.math.roundToInt

/** 处理硬件夜视和参考 JPEG。按暗部占比轻提中暗调，保护黑位、光源和彩色霓虹。 */
internal object LocalNightTone {
    fun apply(source: Bitmap): Bitmap {
        val width = source.width
        val height = source.height
        var dark = 0
        var count = 0
        val step = (maxOf(width, height) / 64).coerceAtLeast(1)
        val row = IntArray(width)
        for (y in 0 until height step step) {
            source.getPixels(row, 0, width, 0, y, width, 1)
            for (x in row.indices step step) {
                if (luma(row[x]) in 10..76) dark++
                count++
            }
        }
        val amount = ((dark.toFloat() / count - 0.13f) / 0.60f).coerceIn(0f, 1f)
        if (amount < 0.05f) return source
        val bitmap = if (source.isMutable) source else source.copy(Bitmap.Config.ARGB_8888, true) ?: return source
        val lift = IntArray(256) { y ->
            val fromBlack = ((y - 8f) / 36f).coerceIn(0f, 1f)
            val toHighlights = ((144f - y) / 100f).coerceIn(0f, 1f)
            (amount * 13 * fromBlack * toHighlights * toHighlights).roundToInt()
        }
        for (y in 0 until height) {
            bitmap.getPixels(row, 0, width, 0, y, width, 1)
            for (x in row.indices) {
                val pixel = row[x]
                val r = pixel ushr 16 and 255
                val g = pixel ushr 8 and 255
                val b = pixel and 255
                val delta = minOf(lift[luma(pixel)], 255 - maxOf(r, g, b))
                row[x] = (pixel and -0x1000000) or ((r + delta) shl 16) or ((g + delta) shl 8) or (b + delta)
            }
            bitmap.setPixels(row, 0, width, 0, y, width, 1)
        }
        return bitmap
    }

    private fun luma(pixel: Int) =
        (54 * (pixel ushr 16 and 255) + 183 * (pixel ushr 8 and 255) + 19 * (pixel and 255)) ushr 8
}
