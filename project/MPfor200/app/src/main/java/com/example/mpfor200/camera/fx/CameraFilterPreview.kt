package com.example.mpfor200.camera.fx

import android.graphics.BitmapShader
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import androidx.annotation.RequiresApi
import com.example.mpfor200.imaging.CameraTone

/**
 * 调色只作用到取景的 TextureView。相机输出、取景比例、构图检测和实况编码继续读取原始帧。
 * Android 13+ 用同一个色彩查找表的 GPU 预览，旧系统用近似矩阵。
 */
internal class CameraFilterPreview(private val view: View) : ViewTreeObserver.OnGlobalLayoutListener {
    private var look: CameraTone.PreviewLook? = null
    private var texture: TextureView? = null
    private var hardware: HardwareLook? = null
    private var lastWidth = 0
    private var lastHeight = 0
    private val observer = view.viewTreeObserver

    init {
        observer.addOnGlobalLayoutListener(this)
    }

    fun show(value: CameraTone.PreviewLook?) {
        look = value
        lastWidth = 0
        lastHeight = 0
        hardware = if (Build.VERSION.SDK_INT >= 33 && value != null) {
            runCatching { HardwareLook(value) }.getOrNull()
        } else null
        update(force = true)
    }

    override fun onGlobalLayout() = update(force = false)

    private fun update(force: Boolean) {
        val target = findTexture(view)
        val old = texture
        if (target !== old) {
            if (old != null) clear(old)
            texture = target
        }
        if (target == null) return
        val value = look
        if (value == null) {
            if (force || old !== target) clear(target)
            return
        }
        if (!force && old === target && target.width == lastWidth && target.height == lastHeight) return
        lastWidth = target.width
        lastHeight = target.height
        if (Build.VERSION.SDK_INT >= 33) {
            val effect = hardware?.effect(target.width, target.height)
            target.setRenderEffect(effect)
            if (effect != null) {
                target.setLayerPaint(null)
                return
            }
        }
        target.setLayerPaint(Paint().apply { colorFilter = ColorMatrixColorFilter(value.matrix) })
    }

    fun dispose() {
        if (observer.isAlive) observer.removeOnGlobalLayoutListener(this)
        else view.viewTreeObserver.takeIf { it.isAlive }?.removeOnGlobalLayoutListener(this)
        texture?.let(::clear)
        texture = null
        hardware = null
        look = null
    }

    private fun clear(target: TextureView) {
        if (Build.VERSION.SDK_INT >= 31) target.setRenderEffect(null)
        target.setLayerPaint(null)
    }

    private fun findTexture(node: View): TextureView? {
        if (node is TextureView) return node
        if (node is ViewGroup) {
            for (i in 0 until node.childCount) findTexture(node.getChildAt(i))?.let { return it }
        }
        return null
    }

    @RequiresApi(33)
    internal class HardwareLook(private val look: CameraTone.PreviewLook) {
        private val shader = RuntimeShader(PREVIEW_AGSL).apply {
            val lut = BitmapShader(look.lutBitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            lut.setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
            setInputBuffer("lookup", lut)
            setFloatUniform("vignette", look.vignette)
            setFloatUniform("strength", look.strength)
            setFloatUniform("spatialEffect", when (look.id) {
                "P-03" -> 1f
                "P-04" -> 2f
                else -> 0f
            })
        }

        fun effect(width: Int, height: Int): RenderEffect? {
            if (width <= 0 || height <= 0) return null
            shader.setFloatUniform("previewSize", width.toFloat(), height.toFloat())
            return RenderEffect.createRuntimeShaderEffect(shader, "camera")
        }
    }
}

private const val PREVIEW_AGSL = """
uniform shader camera;
uniform shader lookup;
uniform float2 previewSize;
uniform float vignette;
uniform float strength;
uniform float spatialEffect;

half4 main(float2 position) {
    half4 source = camera.eval(position);
    if (source.a <= 0.0) return source;
    float3 rgb = clamp(float3(source.rgb / source.a), 0.0, 1.0);
    float3 coord = rgb * 32.0;
    float plane = min(floor(coord.r), 31.0);
    float2 atlas = float2(coord.b + 0.5, plane * 33.0 + coord.g + 0.5);
    float3 left = float3(lookup.eval(atlas).rgb);
    float3 right = float3(lookup.eval(atlas + float2(0.0, 33.0)).rgb);
    float3 toned = mix(left, right, coord.r - plane);
    float2 uv = position / previewSize * 2.0 - 1.0;
    float y = dot(toned, float3(0.2126, 0.7152, 0.0722));
    float delta = 0.0;
    if (spatialEffect > 0.5 && spatialEffect < 1.5) {
        delta = (smoothstep(0.10, 0.90, 0.5 - 0.5 * uv.y) - 0.54) *
            0.32 * strength * (1.0 - smoothstep(0.58, 0.99, y)) * smoothstep(0.015, 0.26, y);
    } else if (spatialEffect > 1.5) {
        delta = -0.10 * strength * smoothstep(0.4, 1.0, uv.y) * (1.0 - smoothstep(0.58, 0.99, y));
    }
    float radius = length(uv) * 0.7071;
    float edge = sin(smoothstep(0.26, 1.0, radius) * 1.5707963);
    toned += delta + y * edge * edge * vignette;
    return half4(half3(clamp(toned, 0.0, 1.0) * source.a), source.a);
}
"""
