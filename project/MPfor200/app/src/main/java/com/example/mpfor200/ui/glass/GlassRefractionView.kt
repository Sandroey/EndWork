package com.example.mpfor200.ui.glass

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.os.Build
import android.view.View
import androidx.annotation.RequiresApi
import com.example.mpfor200.R

/**
 * Apple 风格液态玻璃表面。
 *
 * 数据流：
 *   contentView ──PixelCopy──> Bitmap（导航条区域） ──RenderNode──> RuntimeShader ──> 屏幕
 *
 * 与第三方 LiquidGlassView 相比：
 *   · 折射按「到边缘的距离」做平方衰减（中心不偏移，边缘急剧弯折）；
 *   · RGB 三通道分离采样，产生真实色散彩边；
 *   · 顶缘 rim light + 底缘内阴影，形成厚度感；
 *   · 参数随时可改（只作用于 shader uniform，不重建任何对象），
 *     因此可以跟随手势实时变化，不会像原库那样在尺寸变化时崩溃。
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
class GlassRefractionView(context: Context) : View(context) {

    private var shader: RuntimeShader? = null
    private var backdrop: Bitmap? = null
    private var node: RenderNode? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clipPath = Path()
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val fallbackPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    var cornerRadiusPx = 0f
        set(v) { field = v; invalidate() }

    /** 折射带宽度（px）：越大，弯折过渡越缓 */
    var lensHeightPx = 60f
        set(v) { field = v; invalidate() }

    /** 边缘最大位移（px） */
    var refractionPx = 26f
        set(v) { field = v; invalidate() }

    /** 色散强度 0..1 */
    var dispersion = 0.6f
        set(v) { field = v; invalidate() }

    /** 顶缘高光强度 */
    var rimLight = 0.35f
        set(v) { field = v; invalidate() }

    /** 玻璃染色 */
    var tintColor = Color.TRANSPARENT
        set(v) { field = v; invalidate() }

    init {
        setLayerType(LAYER_TYPE_HARDWARE, null)
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        runCatching {
            shader = RuntimeShader(
                context.resources.openRawResource(R.raw.glass_refraction)
                    .bufferedReader().use { it.readText() }
            )
        }.onFailure { shader = null }
        fallbackPaint.color = Color.argb(40, 255, 255, 255)
    }

    /** 记录采样源（内容层），目前仅用于将来主动触发捕获 */
    private var source: View? = null

    fun bindSource(v: View) { source = v }

    /** 投喂背景快照（窗口坐标下与本视图同尺寸的一块） */
    fun submitBackdrop(bitmap: Bitmap?) {
        backdrop?.recycle()
        backdrop = bitmap
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return

        clipPath.reset()
        clipPath.addRoundRect(
            0f, 0f, w.toFloat(), h.toFloat(),
            cornerRadiusPx, cornerRadiusPx, Path.Direction.CW
        )

        val bmp = backdrop
        val sh = shader
        if (bmp == null || sh == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            // 没有背景快照时退化为薄染色，保证不留空洞
            canvas.save()
            canvas.clipPath(clipPath)
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), fallbackPaint)
            canvas.restore()
            return
        }

        runCatching {
            sh.setFloatUniform("resolution", w.toFloat(), h.toFloat())
            sh.setFloatUniform("cornerRadius", cornerRadiusPx)
            sh.setFloatUniform("lensHeight", lensHeightPx * (h.toFloat() / 64f / 3f).coerceIn(0.5f, 2f))
            sh.setFloatUniform("refraction", refractionPx)
            sh.setFloatUniform("dispersion", dispersion)
            sh.setFloatUniform("rimLight", rimLight)
            sh.setFloatUniform(
                "tint",
                Color.red(tintColor) / 255f,
                Color.green(tintColor) / 255f,
                Color.blue(tintColor) / 255f,
                Color.alpha(tintColor) / 255f
            )

            val rn = node ?: RenderNode("glass").also { node = it }
            rn.setPosition(0, 0, w, h)
            val rec = rn.beginRecording(w, h)
            rec.drawBitmap(bmp, null, android.graphics.Rect(0, 0, w, h), bitmapPaint)
            rn.endRecording()
            rn.setRenderEffect(RenderEffect.createRuntimeShaderEffect(sh, "content"))

            canvas.save()
            canvas.clipPath(clipPath)
            canvas.drawRenderNode(rn)
            canvas.restore()
        }.onFailure {
            canvas.save()
            canvas.clipPath(clipPath)
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), fallbackPaint)
            canvas.restore()
        }
    }

    override fun onDetachedFromWindow() {
        backdrop?.recycle()
        backdrop = null
        node?.discardDisplayList()
        node = null
        super.onDetachedFromWindow()
    }
}