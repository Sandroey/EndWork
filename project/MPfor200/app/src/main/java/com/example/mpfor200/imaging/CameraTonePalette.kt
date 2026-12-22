package com.example.mpfor200.imaging

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.pow

/**
 * 相机 2D 调色盘参数（纵轴明暗 `tone`、横轴色彩浓淡 `color`，范围均为 -100..100）。
 *  - `tone`：+100 明亮（gamma 提亮中间调），-100 暗（gamma 压深中间调）；
 *  - `color`：-100 浅淡（柔和平滑降饱和），+100 深（带高饱和保护的自然饱和度提升）。
 */
internal data class CameraTonePalette(
    val tone: Int = 0,
    val color: Int = 0
) {
    val isNeutral: Boolean get() = tone == 0 && color == 0

    val gamma: Float get() = 2.0.pow(-tone / 100.0 * 0.5).toFloat()

    val satDelta: Float get() = (color / 100f) * 0.5f

    fun buildGammaLut(): FloatArray {
        val g = gamma.toDouble()
        return FloatArray(256) { i ->
            ((i / 255.0).pow(g) * 255.0).toFloat()
        }
    }

    fun applyPixel(argb: Int, gammaLut: FloatArray): Int {
        if (isNeutral) return argb
        val alpha = argb and -0x1000000
        var r = gammaLut[argb ushr 16 and 255]
        var g = gammaLut[argb ushr 8 and 255]
        var b = gammaLut[argb and 255]
        val sd = satDelta
        if (sd != 0f) {
            val y = 0.2126f * r + 0.7152f * g + 0.0722f * b
            var gain = 1f + sd
            if (sd > 0f) {
                val mx = maxOf(r, maxOf(g, b))
                val mn = minOf(r, minOf(g, b))
                val chroma = if (mx > 1f) (mx - mn) / mx else 0f
                gain = 1f + sd * (1f - 0.5f * chroma)
            }
            if (gain < 0f) gain = 0f
            r = y + (r - y) * gain
            g = y + (g - y) * gain
            b = y + (b - y) * gain
        }
        val ri = (r + 0.5f).toInt().coerceIn(0, 255)
        val gi = (g + 0.5f).toInt().coerceIn(0, 255)
        val bi = (b + 0.5f).toInt().coerceIn(0, 255)
        return alpha or (ri shl 16) or (gi shl 8) or bi
    }

    fun applyToArray(pixels: IntArray) {
        if (isNeutral) return
        val gammaLut = buildGammaLut()
        for (i in pixels.indices) {
            pixels[i] = applyPixel(pixels[i], gammaLut)
        }
    }

    fun applyToBitmap(source: Bitmap): Bitmap {
        if (isNeutral) return source
        val w = source.width
        val h = source.height
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val gammaLut = buildGammaLut()
        val row = IntArray(w)
        try {
            for (y in 0 until h) {
                source.getPixels(row, 0, w, 0, y, w, 1)
                for (x in 0 until w) {
                    row[x] = applyPixel(row[x], gammaLut)
                }
                out.setPixels(row, 0, w, 0, y, w, 1)
            }
            return out
        } catch (t: Throwable) {
            out.recycle()
            throw t
        }
    }

    fun summaryLabel(): String {
        if (isNeutral) return "默认"
        val parts = ArrayList<String>(2)
        if (tone != 0) parts += if (tone > 0) "明+$tone" else "暗$tone"
        if (color != 0) parts += if (color > 0) "深+$color" else "淡$color"
        return parts.joinToString(" · ")
    }

    companion object {
        val Neutral = CameraTonePalette(0, 0)
        const val SNAP_DEADZONE = 4

        fun of(tone: Int, color: Int): CameraTonePalette =
            CameraTonePalette(tone.coerceIn(-100, 100), color.coerceIn(-100, 100))

        fun snapAxis(raw: Int): Int {
            val clamped = raw.coerceIn(-100, 100)
            return if (abs(clamped) <= SNAP_DEADZONE) 0 else clamped
        }

        /** 每款滤镜在调色盘列表左侧色条的上下双色渐变（ARGB）。 */
        fun barGradientArgb(lookId: String): Pair<Long, Long> = when (lookId) {
            "S01" -> 0xFFD8D8DC to 0xFF7B7D85
            "S02" -> 0xFF7FA3B8 to 0xFF284152
            "S03" -> 0xFFE8A95B to 0xFF3E6385
            "S04" -> 0xFFB8E2E8 to 0xFF7DA9B8
            "S05" -> 0xFFF2D8C4 to 0xFFB69888
            "S06" -> 0xFF6B737E to 0xFF1F242B
            "S07" -> 0xFFD9B26F to 0xFF7C5A3C
            "S08" -> 0xFF6EC4A7 to 0xFF386E6B
            "S09" -> 0xFFE85D54 to 0xFF2F5DA8
            "S10" -> 0xFFE3B14B to 0xFF2A2622
            "S11" -> 0xFF6BD4F2 to 0xFF285EA8
            "S12" -> 0xFFEBA0D8 to 0xFF7552A8
            "S13" -> 0xFFF29849 to 0xFF2D8FA8
            "S14" -> 0xFFFFD480 to 0xFF6EB4E8
            "S15" -> 0xFF5FA878 to 0xFF294F48
            "S16" -> 0xFFFFA54C to 0xFF9C4D3B
            "S17" -> 0xFFEAEAEA to 0xFF686868
            "S18" -> 0xFFF0C4DC to 0xFF9685B8
            "F-01" -> 0xFFD8C6B4 to 0xFF5E5A58
            "P-01" -> 0xFFD49E5A to 0xFF294559
            "P-02" -> 0xFF47B38C to 0xFFC77F3A
            "P-03" -> 0xFFD6C8B0 to 0xFF36414D
            "P-04" -> 0xFF4D7B82 to 0xFF18282E
            "P-05" -> 0xFFE8AE5C to 0xFF4E7D82
            "P-06" -> 0xFFD9874E to 0xFF3B3D42
            "P-07" -> 0xFFFF9B47 to 0xFF6B3E2E
            "P-08" -> 0xFFF0A256 to 0xFF3D688A
            "P-09" -> 0xFF8FA69A to 0xFF4A5C68
            "P-10" -> 0xFF5E96E0 to 0xFF1D3566
            "P-11" -> 0xFFFFD07A to 0xFF6A8BB0
            else -> 0xFFD8B56C to 0xFF547BA8
        }

        /** 2D 调色盘右侧（“深”侧）的主色，黑白滤镜使用中性亮灰。 */
        fun padAccentArgb(lookId: String): Long = when (lookId) {
            "S17" -> 0xFFE6E6E6
            "S01" -> 0xFFD4A76A
            else -> barGradientArgb(lookId).first
        }
    }
}
