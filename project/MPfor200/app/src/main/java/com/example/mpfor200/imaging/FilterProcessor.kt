package com.example.mpfor200.imaging

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint

/**
 * 影调滤镜。
 *
 * 相比 v1 的改动：
 *   · 用 [PhotoStyle] 枚举替代魔法数字 0..7，不会再因为列表顺序错位而出错
 *   · 支持强度（0..1），不再是"要么全开要么不开"
 *   · 颗粒改用 [ToneOps.grain]（固定种子 → 可复现），并且按强度缩放
 *   · 保留 `apply(bitmap, Int)` 重载，历史调用点无需改动
 *
 * 说明：滤镜本身是"确定性调色"，真正的"智能"在 [AutoEnhancer] —— 它决定
 * 用哪个滤镜、配合多大的曝光/对比度修正。
 */
object FilterProcessor {

    /** 影调矩阵（3×4 ColorMatrix 的组合） */
    private fun matrixFor(style: PhotoStyle): ColorMatrix {
        val combined = ColorMatrix()
        when (style) {
            // 日系清新：提亮阴影，偏青绿，低饱和
            PhotoStyle.JAPANESE -> {
                combined.postConcat(colorMatrix(
                    0.92f, 0.02f, 0f, 5f,
                    0f, 1.03f, 0.02f, 5f,
                    0.02f, 0f, 1.08f, 15f
                ))
                combined.postConcat(ColorMatrix().apply { setSaturation(0.65f) })
                combined.postConcat(brightness(18f))
            }

            // 胶片复古：暖调、褪色黑场、压反差
            PhotoStyle.FILM -> {
                combined.postConcat(colorMatrix(
                    1.15f, 0.05f, 0f, 12f,
                    0f, 1.08f, 0f, 8f,
                    0f, 0f, 0.85f, -15f
                ))
                combined.postConcat(ColorMatrix().apply { setSaturation(0.75f) })
                combined.postConcat(fade(18f))
            }

            // 通透自然：高对比、偏冷、高饱和
            PhotoStyle.CLEAR -> {
                combined.postConcat(ColorMatrix().apply { setSaturation(1.18f) })
                combined.postConcat(colorMatrix(
                    0.96f, 0f, 0f, 3f,
                    0f, 1.0f, 0f, 2f,
                    0f, 0f, 1.06f, 8f
                ))
            }

            // 电影色调：青橙分离 + 高对比
            PhotoStyle.CINEMA -> {
                combined.postConcat(colorMatrix(
                    1.12f, 0.06f, -0.06f, 8f,
                    -0.04f, 1.0f, 0.04f, -2f,
                    -0.10f, 0.07f, 0.92f, 16f
                ))
                combined.postConcat(ColorMatrix().apply { setSaturation(0.86f) })
            }

            // 暗调质感：压整体、去饱和
            PhotoStyle.DARK -> {
                combined.postConcat(colorMatrix(
                    0.82f, 0f, 0f, -14f,
                    0f, 0.82f, 0f, -14f,
                    0f, 0f, 0.84f, -12f
                ))
                combined.postConcat(ColorMatrix().apply { setSaturation(0.5f) })
            }

            // 莱卡影调：深黑场 + 暖高光
            PhotoStyle.LEICA -> {
                combined.postConcat(colorMatrix(
                    0.96f, 0f, 0f, -6f,
                    0f, 0.94f, 0f, -4f,
                    0f, 0f, 0.90f, -8f
                ))
                combined.postConcat(colorMatrix(
                    1.06f, 0.02f, 0f, 4f,
                    0f, 1.02f, 0f, 2f,
                    -0.02f, 0f, 0.96f, 6f
                ))
                combined.postConcat(ColorMatrix().apply { setSaturation(0.9f) })
            }

            // 富士：高饱和、偏青绿
            PhotoStyle.FUJI -> {
                combined.postConcat(ColorMatrix().apply { setSaturation(1.28f) })
                combined.postConcat(colorMatrix(
                    0.96f, 0.02f, 0f, 0f,
                    0f, 1.06f, 0.02f, 4f,
                    0f, 0.02f, 1.10f, 7f
                ))
                combined.postConcat(brightness(8f))
            }

            // 哈苏：色彩准确、柔和、动态范围大
            PhotoStyle.HASSEL -> {
                combined.postConcat(colorMatrix(
                    1.01f, 0.01f, 0f, 2f,
                    0f, 1.01f, 0.01f, 2f,
                    0f, 0f, 1.03f, 4f
                ))
                combined.postConcat(colorMatrix(
                    0.94f, 0f, 0f, 8f,
                    0f, 0.94f, 0f, 8f,
                    0f, 0f, 0.94f, 8f
                ))
                combined.postConcat(ColorMatrix().apply { setSaturation(1.06f) })
            }
        }
        return combined
    }

    /**
     * 应用滤镜。
     * @param strength 0 = 原图，1 = 全强度（默认用风格自带的 defaultStrength）
     */
    fun apply(
        bitmap: Bitmap,
        style: PhotoStyle,
        strength: Float = style.defaultStrength
    ): Bitmap {
        val s = strength.coerceIn(0f, 1f)
        if (s <= 0.001f) return bitmap.copy(Bitmap.Config.ARGB_8888, true)

        val result = bitmap.copy(Bitmap.Config.ARGB_8888, true)

        val canvas = Canvas(result)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(matrixFor(style))
            // 用 alpha 做强度混合：先画原图（已经在 result 里），再按强度叠加滤镜结果
            alpha = (s * 255f).toInt().coerceIn(0, 255)
        }
        // 软件位图可直接作为输入，避免发布大图时同时驻留三份像素。
        val source = if (bitmap.config == Bitmap.Config.ARGB_8888) bitmap
            else bitmap.copy(Bitmap.Config.ARGB_8888, false)
        canvas.drawBitmap(source, 0f, 0f, paint)
        if (source !== bitmap) source.recycle()

        // 颗粒只在强度足够高时叠加，且强度按比例缩放
        if (style.grainAmount > 0 && s > 0.35f) {
            applyGrain(result, (style.grainAmount * s).toInt())
        }
        return result
    }

    /** 兼容旧签名：CameraScreen 之前传的是 0..7 的下标 */
    fun apply(bitmap: Bitmap, style: Int): Bitmap = apply(bitmap, PhotoStyle.fromIndex(style))

    /** 预览用：先降采样再套滤镜，避免在缩略图上做全尺寸运算 */
    fun applyPreview(
        bitmap: Bitmap,
        style: PhotoStyle,
        maxEdge: Int = 720,
        strength: Float = style.defaultStrength
    ): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= maxEdge) return apply(bitmap, style, strength)
        val scale = maxEdge.toFloat() / longest
        val scaled = Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * scale).toInt().coerceAtLeast(1),
            (bitmap.height * scale).toInt().coerceAtLeast(1),
            true
        )
        val filtered = apply(scaled, style, strength)
        if (filtered !== scaled) scaled.recycle()
        return filtered
    }

    private fun applyGrain(bitmap: Bitmap, amount: Int) {
        if (bitmap.width * bitmap.height > 6_000_000) return // 超大图跳过，防止 OOM
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        ToneOps.grain(pixels, amount)
        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
    }

    // ==================== 矩阵构造小工具 ====================

    /** 3×4 矩阵，参数按行给出 R' G' B' 的系数与偏移 */
    private fun colorMatrix(
        rr: Float, rg: Float, rb: Float, roff: Float,
        gr: Float, gg: Float, gb: Float, goff: Float,
        br: Float, bg: Float, bb: Float, boff: Float
    ): ColorMatrix = ColorMatrix(
        floatArrayOf(
            rr, rg, rb, 0f, roff,
            gr, gg, gb, 0f, goff,
            br, bg, bb, 0f, boff,
            0f, 0f, 0f, 1f, 0f
        )
    )

    private fun brightness(offset: Float): ColorMatrix = ColorMatrix(
        floatArrayOf(
            1f, 0f, 0f, 0f, offset,
            0f, 1f, 0f, 0f, offset,
            0f, 0f, 1f, 0f, offset,
            0f, 0f, 0f, 1f, 0f
        )
    )

    private fun fade(offset: Float): ColorMatrix = ColorMatrix(
        floatArrayOf(
            0.88f, 0f, 0f, 0f, offset,
            0f, 0.88f, 0f, 0f, offset * 0.9f,
            0f, 0f, 0.88f, 0f, offset * 0.7f,
            0f, 0f, 0f, 1f, 0f
        )
    )
}
