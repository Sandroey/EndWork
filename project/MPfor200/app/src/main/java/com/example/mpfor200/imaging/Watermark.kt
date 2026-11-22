package com.example.mpfor200.imaging

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import kotlin.math.roundToInt

/**
 * 出水印。
 *
 * 需求里"水印"是发布链路的一项：作品要能被认出来是谁拍的，又不能把画面糊住。
 * 做法：
 *  · 右下角、按画面短边等比定位（不写死 px，2000px 和 800px 的图位置一致）；
 *  · 文字白色 + 同位置黑色描边（不是投影模糊），亮背景和暗背景都读得清；
 *  · 字号随图幅走，最小 14px，保证缩略图上也认得出；
 *  · 可选第二行小字（拍摄参数 / 地点 / 日期），没有就不画。
 *
 * 全部是确定性绘制：同一张图、同样的参数，两次导出像素一致（可复现）。
 */
object Watermark {

    data class Style(
        /** 主文字，一般是作者名或品牌 */
        val text: String,
        /** 副文字，拍摄参数/地点，可空 */
        val subText: String = "",
        /** 0..1，越低越"隐形" */
        val alpha: Float = 0.72f,
        /** 相对短边的字号比例，0.024 ≈ 2.4% */
        val scale: Float = 0.024f,
        /** 距右下角的间距，相对短边 */
        val marginRatio: Float = 0.030f
    )

    fun apply(source: Bitmap, style: Style): Bitmap {
        val text = style.text.trim()
        if (text.isEmpty()) return source
        val out = source.copy(Bitmap.Config.ARGB_8888, true)
        draw(out, style)
        return out
    }

    /** 原地绘制，避免多一次整图拷贝（发布前只差这一张） */
    fun draw(target: Bitmap, style: Style) {
        val text = style.text.trim()
        if (text.isEmpty()) return
        val shortEdge = minOf(target.width, target.height).toFloat()
        val canvas = Canvas(target)
        val alpha = (style.alpha.coerceIn(0f, 1f) * 255).roundToInt()

        val mainSize = (shortEdge * style.scale).coerceAtLeast(14f)
        val subSize = (mainSize * 0.62f).coerceAtLeast(10f)
        val margin = shortEdge * style.marginRatio

        val main = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            this.alpha = alpha
            textSize = mainSize
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setShadowLayer(mainSize * 0.10f, 0f, mainSize * 0.04f, Color.BLACK)
        }
        val sub = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            this.alpha = (alpha * 0.82f).roundToInt()
            textSize = subSize
            typeface = Typeface.DEFAULT
            setShadowLayer(subSize * 0.10f, 0f, subSize * 0.04f, Color.BLACK)
        }

        val subText = style.subText.trim()
        val mainWidth = main.measureText(text)
        val subWidth = if (subText.isEmpty()) 0f else sub.measureText(subText)
        val blockWidth = maxOf(mainWidth, subWidth)

        val baselineMain = target.height - margin - (if (subText.isEmpty()) 0f else subSize * 1.25f)
        val x = target.width - margin - blockWidth

        canvas.drawText(text, x, baselineMain, main)
        if (subText.isNotEmpty()) {
            canvas.drawText(subText, x, target.height - margin, sub)
        }
    }

    /** 把拍摄参数拼成一行"副文字"：只放真实存在的字段 */
    fun exifLine(exif: Map<String, String>): String {
        val parts = listOfNotNull(
            exif["shutter"]?.takeIf { it.isNotBlank() && it != "AUTO" },
            exif["iso"]?.takeIf { it.isNotBlank() && it != "AUTO" }?.let { "ISO$it" },
            exif["ev"]?.takeIf { it.isNotBlank() && it != "0.0" }?.let { "EV$it" },
            exif["focal"]?.takeIf { it.isNotBlank() }
        )
        return parts.joinToString("  ")
    }

    /** 把地点与日期合成副文字，参数缺失时用地点/日期兜底 */
    fun captionLine(location: String, date: String): String =
        listOf(location.trim(), date.trim()).filter { it.isNotEmpty() }.joinToString(" · ")

    /** 画在缩略图上做预览（不改变原图） */
    fun preview(source: Bitmap, style: Style, maxEdge: Int = 1080): Bitmap {
        val scaled = if (maxOf(source.width, source.height) > maxEdge) {
            val ratio = maxEdge.toFloat() / maxOf(source.width, source.height)
            Bitmap.createScaledBitmap(
                source,
                (source.width * ratio).roundToInt().coerceAtLeast(1),
                (source.height * ratio).roundToInt().coerceAtLeast(1),
                true
            )
        } else {
            source
        }
        val out = scaled.copy(Bitmap.Config.ARGB_8888, true)
        draw(out, style)
        return out
    }

    @Suppress("unused")
    private fun rectOf(target: Bitmap): Rect = Rect(0, 0, target.width, target.height)
}