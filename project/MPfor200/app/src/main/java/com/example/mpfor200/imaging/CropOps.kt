package com.example.mpfor200.imaging

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 手动裁剪 / 旋转算子（P0-2，任务书②「图片预览、裁剪、旋转等基础操作」）。
 *
 * 设计原则（与 imaging 其他模块一致）：
 *   · **纯函数层**：归一化矩形 ([Rect]) 的全部几何计算与 Bitmap 渲染分离，
 *     几何函数可在 JVM 单测直接验证；
 *   · **坐标系约定**：裁剪矩形定义在**旋转之后**的图像上——[apply] 先旋转再裁剪，
 *     屏幕上看到的裁剪框与导出结果一一对应；
 *   · **旋转会改变画幅**，调用方（UI 层）在旋转变化时应把裁剪框重置为整幅
 *     （[RECT_FULL]），避免旧框语义漂移。
 */
object CropOps {

    /** 归一化裁剪矩形：left/top/right/bottom ∈ [0,1]，语义上 left<right、top<bottom */
    data class Rect(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float
    ) {
        val width: Float get() = right - left
        val height: Float get() = bottom - top
        val centerX: Float get() = (left + right) / 2f
        val centerY: Float get() = (top + bottom) / 2f

        fun normalized(): Rect = Rect(
            min(left, right), min(top, bottom),
            max(left, right), max(top, bottom)
        )

        fun isFull(eps: Float = 0.005f): Boolean =
            left <= eps && top <= eps && right >= 1f - eps && bottom >= 1f - eps
    }

    val RECT_FULL: Rect = Rect(0f, 0f, 1f, 1f)

    /** 最小裁剪边长（归一化）——再小没有裁剪意义，也防止拖成零面积 */
    const val MIN_SIDE = 0.08f

    fun isUsable(rect: Rect): Boolean {
        val r = rect.normalized()
        return r.width >= MIN_SIDE && r.height >= MIN_SIDE
    }

    /** 把矩形整体收进 [0,1]（保持尺寸，超过画幅时先压尺寸再平移入界） */
    fun clampToUnit(rect: Rect): Rect {
        val r = rect.normalized()
        val w = r.width.coerceAtMost(1f)
        val h = r.height.coerceAtMost(1f)
        val left = r.left.coerceIn(0f, 1f - w)
        val top = r.top.coerceIn(0f, 1f - h)
        return Rect(left, top, left + w, top + h)
    }

    /** 拖动整体：平移后拉回画幅内 */
    fun moveBy(rect: Rect, dx: Float, dy: Float): Rect {
        val r = rect.normalized()
        val w = r.width.coerceAtMost(1f)
        val h = r.height.coerceAtMost(1f)
        val left = (r.left + dx).coerceIn(0f, 1f - w)
        val top = (r.top + dy).coerceIn(0f, 1f - h)
        return Rect(left, top, left + w, top + h)
    }

    /**
     * 拖拽角点（corner：0=左上、1=右上、2=右下、3=左下），对角点锚定。
     * [ratio] 非空时保持宽高比 w/h = ratio；结果小于 [MIN_SIDE] 时返回原状。
     */
    fun resizeCorner(rect: Rect, corner: Int, nx: Float, ny: Float, ratio: Float?): Rect {
        val r = rect.normalized()
        val anchorX = if (corner == 0 || corner == 3) r.right else r.left
        val anchorY = if (corner == 0 || corner == 1) r.bottom else r.top
        val px = nx.coerceIn(0f, 1f)
        val py = ny.coerceIn(0f, 1f)
        var left = min(anchorX, px)
        var top = min(anchorY, py)
        var right = max(anchorX, px)
        var bottom = max(anchorY, py)

        if (ratio != null && ratio > 0f) {
            val w = right - left
            val h = bottom - top
            var targetW = max(w, h * ratio)
            var targetH = targetW / ratio
            if (targetW > 1f) { targetW = 1f; targetH = targetW / ratio }
            if (targetH > 1f) { targetH = 1f; targetW = targetH * ratio }
            when (corner) {
                0 -> { right = left + targetW; bottom = top + targetH }
                1 -> { left = right - targetW; bottom = top + targetH }
                2 -> { left = right - targetW; top = bottom - targetH }
                else -> { right = left + targetW; top = bottom - targetH }
            }
        }
        val clamped = clampToUnit(Rect(left, top, right, bottom))
        return if (isUsable(clamped)) clamped else r
    }

    /**
     * 拖拽边中点（edge：0=左、1=上、2=右、3=下），n 为该轴的新归一化坐标。
     * 只用于自由比例模式；小于 [MIN_SIDE] 时自动钳制而不是回退。
     */
    fun resizeEdge(rect: Rect, edge: Int, n: Float): Rect {
        val r = rect.normalized()
        var left = r.left
        var top = r.top
        var right = r.right
        var bottom = r.bottom
        when (edge) {
            0 -> left = n.coerceIn(0f, right - MIN_SIDE)
            1 -> top = n.coerceIn(0f, bottom - MIN_SIDE)
            2 -> right = n.coerceIn(left + MIN_SIDE, 1f)
            else -> bottom = n.coerceIn(top + MIN_SIDE, 1f)
        }
        return clampToUnit(Rect(left, top, right, bottom))
    }

    /**
     * 把当前框按目标宽高比 [ratio]（w/h）重排：保持中心，往两个方向各试一次，
     * 不越出画幅。选比例芯片时的"吸附"。
     */
    fun fitAspect(rect: Rect, ratio: Float): Rect {
        val r = rect.normalized()
        var w = r.width.coerceAtLeast(MIN_SIDE)
        var h = w / ratio
        if (h > 1f) { h = 1f; w = h * ratio }
        if (w > 1f) { w = 1f; h = w / ratio }
        w = w.coerceAtLeast(MIN_SIDE)
        h = h.coerceAtLeast(MIN_SIDE)
        var left = r.centerX - w / 2f
        var top = r.centerY - h / 2f
        if (left < 0f) left = 0f
        if (top < 0f) top = 0f
        if (left + w > 1f) left = 1f - w
        if (top + h > 1f) top = 1f - h
        return Rect(left, top, left + w, top + h)
    }

    // ==================== Bitmap 渲染 ====================

    /**
     * 绕中心旋转，画布按旋转后的外接矩形扩展；空角填充黑色
     * （主流编辑器行为；导出成 JPEG 时透明区域即黑色）。
     * 旋转角 ≈0 时原样返回，避免无谓拷贝。
     */
    fun rotate(src: Bitmap, degrees: Float): Bitmap {
        if (abs(degrees % 360f) < 0.05f) return src
        val rad = Math.toRadians(degrees.toDouble())
        val ca = abs(cos(rad))
        val sa = abs(sin(rad))
        val outW = (src.width * ca + src.height * sa).roundToInt().coerceAtLeast(1)
        val outH = (src.width * sa + src.height * ca).roundToInt().coerceAtLeast(1)
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.BLACK)
        canvas.save()
        canvas.translate(outW / 2f, outH / 2f)
        canvas.rotate(degrees % 360f)
        canvas.translate(-src.width / 2f, -src.height / 2f)
        canvas.drawBitmap(src, 0f, 0f, null)
        canvas.restore()
        return out
    }

    /** 按归一化矩形裁切；整幅时原样返回 */
    fun crop(src: Bitmap, rect: Rect): Bitmap {
        if (rect.isFull()) return src
        val r = rect.normalized()
        val x = (r.left * src.width).roundToInt().coerceIn(0, src.width - 1)
        val y = (r.top * src.height).roundToInt().coerceIn(0, src.height - 1)
        val w = (r.width * src.width).roundToInt().coerceIn(1, src.width - x)
        val h = (r.height * src.height).roundToInt().coerceIn(1, src.height - y)
        return Bitmap.createBitmap(src, x, y, w, h)
    }

    /** 先旋转、再裁剪（裁剪框定义在旋转后的图像上） */
    fun apply(src: Bitmap, degrees: Float, rect: Rect): Bitmap {
        var out = src
        if (abs(degrees % 360f) >= 0.05f) {
            out = rotate(out, degrees)
        }
        if (!rect.isFull()) {
            out = crop(out, rect)
        }
        return out
    }
}