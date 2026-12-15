package com.example.mpfor200.imaging

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 图文展签组合排版模板（对应任务书“多风格文案与图文组合排版”）。
 *
 * 所有尺寸按图片长短边等比计算，保证 900px 实时预览与 2560px 高清导出视觉完全一致。
 */
enum class CardLayout(
    val id: String,
    val label: String,
    val desc: String
) {
    NONE("none", "无排版", "直接发布原画幅照片"),
    GALLERY("gallery", "展签留白", "美术馆白边 + 底部展签文案与 EXIF"),
    POLAROID("polaroid", "拍立得", "复古宽下沿拍立得画框 + 留白标注"),
    DARKROOM("darkroom", "暗房画廊", "深碳黑画框 + 暖白衬线展览铭牌")
}

object PhotoCardComposer {

    /**
     * 将照片 + 文案 + 地点 + EXIF + 作者合成为高清图文展签成片。
     *
     * 调用方若传入 [CardLayout.NONE]，直接返回原 [source]（不分配新位图）。
     */
    fun compose(
        source: Bitmap,
        layout: CardLayout,
        caption: String,
        location: String,
        exif: Map<String, String>,
        author: String,
        dateText: String = defaultDate()
    ): Bitmap {
        if (layout == CardLayout.NONE) return source

        val imgW = source.width
        val imgH = source.height
        val base = minOf(imgW, imgH).toFloat()

        // 边距与底部展签高度按画幅等比计算
        val padSide: Int
        val padTop: Int
        val footerH: Int
        val bgColor: Int
        val frameColor: Int
        val primaryTextColor: Int
        val secondaryTextColor: Int
        val accentColor: Int
        val dividerColor: Int

        when (layout) {
            CardLayout.GALLERY -> {
                padSide = (base * 0.068f).roundToInt().coerceAtLeast(24)
                padTop = padSide
                footerH = (base * 0.24f).roundToInt().coerceAtLeast(110)
                bgColor = Color.rgb(250, 249, 246)
                frameColor = Color.argb(26, 0, 0, 0)
                primaryTextColor = Color.rgb(24, 24, 27)
                secondaryTextColor = Color.rgb(112, 112, 120)
                accentColor = Color.rgb(28, 140, 168)
                dividerColor = Color.argb(32, 0, 0, 0)
            }

            CardLayout.POLAROID -> {
                padSide = (base * 0.055f).roundToInt().coerceAtLeast(20)
                padTop = padSide
                footerH = (base * 0.29f).roundToInt().coerceAtLeast(130)
                bgColor = Color.rgb(252, 250, 244)
                frameColor = Color.argb(40, 60, 50, 35)
                primaryTextColor = Color.rgb(34, 32, 28)
                secondaryTextColor = Color.rgb(122, 114, 102)
                accentColor = Color.rgb(176, 118, 66)
                dividerColor = Color.argb(26, 90, 75, 55)
            }

            CardLayout.DARKROOM -> {
                padSide = (base * 0.072f).roundToInt().coerceAtLeast(26)
                padTop = padSide
                footerH = (base * 0.25f).roundToInt().coerceAtLeast(116)
                bgColor = Color.rgb(16, 17, 20)
                frameColor = Color.argb(46, 255, 255, 255)
                primaryTextColor = Color.rgb(242, 240, 234)
                secondaryTextColor = Color.rgb(154, 158, 166)
                accentColor = Color.rgb(78, 210, 232)
                dividerColor = Color.argb(38, 255, 255, 255)
            }

            CardLayout.NONE -> return source
        }

        val outW = imgW + padSide * 2
        val outH = padTop + imgH + footerH
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)

        // 1. 纸面 / 暗房底色
        canvas.drawColor(bgColor)

        // 2. 照片本体 + 细微装裱边线
        val imgRect = Rect(padSide, padTop, padSide + imgW, padTop + imgH)
        val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(source, null, imgRect, bitmapPaint)

        val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = frameColor
            strokeWidth = (base * 0.0022f).coerceAtLeast(1.2f)
        }
        canvas.drawRect(RectF(imgRect), framePaint)

        // 3. 底部展签内容区
        val contentLeft = padSide.toFloat()
        val contentRight = (outW - padSide).toFloat()
        val contentWidth = (contentRight - contentLeft).coerceAtLeast(100f)
        val footerTop = (padTop + imgH).toFloat()

        val captionSize = (base * if (layout == CardLayout.POLAROID) 0.036f else 0.033f)
            .coerceIn(16f, 84f)
        val metaSize = (captionSize * 0.62f).coerceIn(11f, 50f)
        val brandSize = (captionSize * 0.66f).coerceIn(12f, 54f)

        val captionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primaryTextColor
            textSize = captionSize
            typeface = when (layout) {
                CardLayout.DARKROOM -> Typeface.create(Typeface.SERIF, Typeface.NORMAL)
                CardLayout.POLAROID -> Typeface.create(Typeface.SERIF, Typeface.ITALIC)
                else -> Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            }
        }
        val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = secondaryTextColor
            textSize = metaSize
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
            textSize = brandSize
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.08f
        }

        val displayCaption = caption.trim().ifBlank { "此刻留白，光影自述。" }
        val lines = wrapLines(displayCaption, captionPaint, contentWidth, maxLines = 2)

        val lineHeight = captionSize * 1.42f
        val textTopY = footerTop + footerH * (if (layout == CardLayout.POLAROID) 0.30f else 0.28f)

        if (layout == CardLayout.POLAROID) {
            // 拍立得居中排版，更有手作卡片质感
            captionPaint.textAlign = Paint.Align.CENTER
            val cx = outW * 0.5f
            lines.forEachIndexed { idx, line ->
                canvas.drawText(line, cx, textTopY + idx * lineHeight, captionPaint)
            }
        } else {
            captionPaint.textAlign = Paint.Align.LEFT
            lines.forEachIndexed { idx, line ->
                canvas.drawText(line, contentLeft, textTopY + idx * lineHeight, captionPaint)
            }
        }

        // 细分割线
        val dividerY = footerTop + footerH * 0.68f
        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = dividerColor
            strokeWidth = (base * 0.0018f).coerceAtLeast(1f)
        }
        canvas.drawLine(contentLeft, dividerY, contentRight, dividerY, dividerPaint)

        // 底栏左：品牌 + 作者 / 地点日期
        val metaBaseline = footerTop + footerH * 0.85f
        val who = author.trim().ifBlank { "留白摄影师" }
        val leftParts = buildList {
            if (location.isNotBlank()) add(location.trim())
            if (dateText.isNotBlank()) add(dateText)
            add(who)
        }
        val leftMeta = leftParts.joinToString(" · ")
        val exifText = Watermark.exifLine(exif).ifBlank { "MPfor200 · 留白画廊" }

        // 左下角：留白标识 + 地点日期
        val brandMark = "留白"
        canvas.drawText(brandMark, contentLeft, metaBaseline, brandPaint)
        val brandW = brandPaint.measureText(brandMark)
        val gap = base * 0.016f
        val maxLeftMetaW = (contentWidth * 0.54f - brandW - gap).coerceAtLeast(40f)
        canvas.drawText(
            ellipsize(leftMeta, metaPaint, maxLeftMetaW),
            contentLeft + brandW + gap,
            metaBaseline,
            metaPaint
        )

        // 右下角：EXIF 拍摄参数
        metaPaint.textAlign = Paint.Align.RIGHT
        val maxRightW = (contentWidth * 0.44f).coerceAtLeast(40f)
        canvas.drawText(
            ellipsize(exifText, metaPaint, maxRightW),
            contentRight,
            metaBaseline,
            metaPaint
        )

        return out
    }

    private fun defaultDate(): String =
        SimpleDateFormat("yyyy.MM.dd", Locale.CHINA).format(Date())

    private fun wrapLines(text: String, paint: Paint, maxWidth: Float, maxLines: Int): List<String> {
        val cleaned = text.replace('\n', ' ').trim()
        if (cleaned.isEmpty()) return emptyList()
        val result = mutableListOf<String>()
        var start = 0
        while (start < cleaned.length && result.size < maxLines) {
            val count = paint.breakText(cleaned, start, cleaned.length, true, maxWidth, null)
            if (count <= 0) break
            val end = (start + count).coerceAtMost(cleaned.length)
            if (result.size == maxLines - 1 && end < cleaned.length) {
                result += ellipsize(cleaned.substring(start), paint, maxWidth)
                break
            }
            result += cleaned.substring(start, end)
            start = end
        }
        return result
    }

    private fun ellipsize(text: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        val ellipsis = "…"
        val ellW = paint.measureText(ellipsis)
        val avail = (maxWidth - ellW).coerceAtLeast(0f)
        val count = paint.breakText(text, true, avail, null)
        return text.take(count.coerceAtLeast(1)) + ellipsis
    }
}
