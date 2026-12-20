package com.example.mpfor200.camera.fx

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.view.View
import androidx.annotation.RequiresApi
import com.example.mpfor200.camera.pipeline.PortraitAperture
import com.example.mpfor200.camera.pipeline.PortraitPlane

/** 只缓存单通道人物蒙版。虚化采样始终读取此刻正在显示的取景纹理。 */
@RequiresApi(33)
internal class PortraitLivePreview(private val view: View) {
    private val shader = RuntimeShader(PORTRAIT_SHADER)
    private var currentMask: Bitmap? = null
    private var active = false

    fun show(mask: Bitmap?, aperture: PortraitAperture, plane: PortraitPlane, cropZoom: Float, visibility: Float = 1f) {
        if (mask == null || aperture.radiusFraction == 0f || visibility <= 0f || view.width <= 0 || view.height <= 0) {
            clear()
            return
        }
        if (mask !== currentMask) {
            shader.setInputShader("matte", BitmapShader(mask, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
            })
            shader.setFloatUniform("maskSize", mask.width.toFloat(), mask.height.toFloat())
            currentMask = mask
        }
        shader.setFloatUniform("viewSize", view.width.toFloat(), view.height.toFloat())
        shader.setFloatUniform("zoom", cropZoom)
        shader.setFloatUniform("backgroundFocus", if (plane == PortraitPlane.BACKGROUND) 1f else 0f)
        shader.setFloatUniform("visibility", visibility)
        shader.setFloatUniform("offset", minOf(view.width, view.height) / cropZoom * aperture.radiusFraction * 1.75f)
        view.setRenderEffect(RenderEffect.createRuntimeShaderEffect(shader, "camera"))
        active = true
    }

    fun clear() {
        if (active) view.setRenderEffect(null)
        active = false
    }
}

private const val PORTRAIT_SHADER = """
uniform shader camera;
uniform shader matte;
uniform float2 viewSize;
uniform float2 maskSize;
uniform float zoom;
uniform float offset;
uniform float backgroundFocus;
uniform float visibility;

float defocus(float2 p) {
    float2 uv = (p / viewSize - 0.5) * zoom + 0.5;
    float person = float(matte.eval(uv * maskSize).a);
    return mix(1.0 - person, person, backgroundFocus);
}

half4 tap(float2 p) {
    half w = half(smoothstep(0.76, 0.98, defocus(p)));
    return camera.eval(p) * w;
}

half4 main(float2 p) {
    half4 source = camera.eval(p);
    float2 uv = (p / viewSize - 0.5) * zoom + 0.5;
    if (source.a < 0.99 || any(lessThan(uv, float2(0.0))) || any(greaterThan(uv, float2(1.0)))) return source;
    float depth = defocus(p);
    half amount = half(smoothstep(0.50, 0.94, depth) * visibility);
    if (amount <= 0.005) return source;

    float2 h = float2(offset, 0.0);
    float2 v = float2(0.0, offset);
    half4 center = source * half(4.0 * smoothstep(0.76, 0.98, depth));
    half4 axial = 2.0 * (tap(p + h) + tap(p - h) + tap(p + v) + tap(p - v));
    half4 corners = tap(p + h + v) + tap(p + h - v) + tap(p - h + v) + tap(p - h - v);
    half4 blurred = center + axial + corners;
    amount *= half(smoothstep(0.045, 0.38, float(blurred.a) / 16.0));
    if (amount <= 0.005) return source;
    return half4(mix(source.rgb, blurred.rgb / blurred.a, amount), source.a);
}
"""
