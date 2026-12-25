package com.example.mpfor200.ui.effects

import android.graphics.RuntimeShader
import android.os.Build
import android.util.Log
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.request.ImageRequest
import com.example.mpfor200.ui.theme.AppColor
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import kotlin.math.sin

private enum class Decode { Pending, Ready, Failed }

@Composable
internal fun rememberMosaicShader(active: Boolean): RuntimeShader? {
    val seed = AppColor.accent
    val accelerated = LocalView.current.isHardwareAccelerated
    return remember(active, accelerated, seed) {
        if (active && accelerated && Build.VERSION.SDK_INT >= 33) {
            try {
                RuntimeShader(MOSAIC).apply { setColorUniform("seed", seed.toArgb()) }
            } catch (e: IllegalArgumentException) {
                Log.w("MosaicImage", "使用 Canvas 像素动效", e)
                null
            }
        } else null
    }
}

/** 保留 Coil 的尺寸推断和缓存。普通照片快速命中缓存时不闪占位层。 */
@Composable
internal fun MosaicImage(
    model: Any?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
    onSuccess: ((AsyncImagePainter.State.Success) -> Unit)? = null,
    generating: Boolean = false,
    revealResult: Boolean = false,
    prewarmedShader: RuntimeShader? = null,
    onSettled: ((Boolean) -> Unit)? = null,
    sizeHint: Size = Size.Unspecified
) {
    val identity = (model as? ImageRequest)?.data ?: model
    var decodedSize by remember(identity) { mutableStateOf(Size.Unspecified) }
    var decode by remember(identity) { mutableStateOf(Decode.Pending) }
    var visible by remember(identity) { mutableStateOf(generating || revealResult) }
    val reveal = remember(identity) { Animatable(0f) }
    val settled by rememberUpdatedState(onSettled)
    LaunchedEffect(identity, generating, decode) {
        when {
            generating -> {
                reveal.snapTo(0f)
                visible = true
            }
            decode == Decode.Pending -> {
                if (!visible) delay(95)
                reveal.snapTo(0f)
                visible = true
            }
            else -> {
                if (visible && decode == Decode.Ready) {
                    reveal.animateTo(1f, tween(if (revealResult) 850 else 475, easing = LinearEasing))
                }
                visible = false
                settled?.invoke(decode == Decode.Ready)
            }
        }
    }
    val fx = if (visible) mosaicLayer(reveal, prewarmedShader, contentScale,
        if (decodedSize.isSpecified) decodedSize else sizeHint) else Modifier
    AsyncImage(
        model = model,
        contentDescription = contentDescription,
        contentScale = contentScale,
        modifier = modifier.then(fx),
        onLoading = { decode = Decode.Pending },
        onSuccess = {
            decodedSize = it.painter.intrinsicSize
            decode = Decode.Ready
            onSuccess?.invoke(it)
        },
        onError = { decode = Decode.Failed }
    )
}

@Composable
private fun mosaicLayer(
    reveal: androidx.compose.animation.core.Animatable<Float, *>,
    prewarmed: RuntimeShader?,
    scale: ContentScale,
    source: Size
): Modifier {
    val phase by rememberInfiniteTransition(label = "图像生成").animateFloat(
        0f, 6.283185f, infiniteRepeatable(tween(6400, easing = LinearEasing)), label = "像素流动"
    )
    val seed = AppColor.accent
    val darkMode = AppColor.isDark
    val shader = prewarmed ?: rememberMosaicShader(true)
    val brush = remember(shader) { shader?.let { ShaderBrush(it) } }
    return Modifier.drawWithContent {
        drawContent()
        if (size.minDimension < 1f) return@drawWithContent
        // 与 Coil 默认居中对齐。未取得原图尺寸前，Fit 不绘制，避免闪出整屏占位。
        val area = mosaicBounds(size, source, scale) ?: return@drawWithContent
        // 与居中图片相同，先对显示尺寸取整再对偏移取整，避免半像素裁切露出底图边线。
        val width = area.width.roundToInt().coerceAtLeast(1)
        val height = area.height.roundToInt().coerceAtLeast(1)
        val left = ((size.width - width) / 2f).roundToInt().toFloat()
        val top = ((size.height - height) / 2f).roundToInt().toFloat()
        inset(left, top, size.width - width - left, size.height - height - top) {
            clipRect {
                if (Build.VERSION.SDK_INT >= 33 && shader != null && brush != null) {
                    shader.setFloatUniform("bounds", size.width, size.height)
                    shader.setFloatUniform("clock", phase, reveal.value)
                    shader.setFloatUniform("night", if (darkMode) 1f else 0f)
                    drawRect(brush)
                } else {
                    fallbackMosaic(phase, reveal.value, seed, darkMode)
                }
            }
        }
    }
}

internal fun mosaicBounds(view: Size, image: Size, scale: ContentScale): Size? {
    if (scale == ContentScale.Crop || scale == ContentScale.FillBounds) return view
    if (!image.isSpecified || image.isEmpty() || view.isEmpty()) return null
    val ratio = scale.computeScaleFactor(image, view)
    return Size(minOf(view.width, image.width * ratio.scaleX), minOf(view.height, image.height * ratio.scaleY))
}

private fun DrawScope.fallbackMosaic(phase: Float, reveal: Float, seed: Color, night: Boolean) {
    val cell = size.maxDimension / 28f
    val base = if (night) Color(0xff090a0c) else Color.White
    val gray = if (night) Color(0xff343539) else Color(0xffe1e3e7)
    val tinted = lerp(gray, seed, if (night) .59f else .48f)
    clipRect {
        for (y in 0..27) for (x in 0..27) {
            val v = .5f + .5f * sin(x * .37f + phase + 2f * sin(y * .44f - phase))
            val rank = (x + y) / 86f + ((x * 13 + y * 7) % 23) * .012f
            val opacity = ((rank + .10f - reveal) * 10f).coerceIn(0f, 1f)
            val shade = if (v < .56f) lerp(base, gray, v / .56f) else lerp(gray, tinted, (v - .56f) / .44f)
            if (opacity > 0f) drawRect(shade, Offset(x * cell, y * cell),
                Size(cell + .5f, cell + .5f), opacity)
        }
    }
}

// 邻近像素沿同一流场起伏。对角线扫过时，各格按各自的延迟收缩并露出真实图像。
private const val MOSAIC = """
uniform float2 bounds;
uniform float2 clock;
uniform float night;
layout(color) uniform half4 seed;
float hash(float2 q) {
    float3 a = fract(q.xyx * float3(0.1031, 0.1030, 0.0973));
    a += dot(a, a.yzx + 33.33);
    return fract((a.x + a.y) * a.z);
}
half4 main(float2 p) {
    float cell = max(3.0, min(bounds.x, bounds.y) / 34.0);
    float2 id = floor(p / cell);
    float2 uv = (id + 0.5) * cell / bounds;
    float2 f = abs(fract(p / cell) - 0.5);
    float t = clock.x;
    float n = hash(id);
    float2 u = id * 0.135;
    float ripple = sin(u.x * 1.4 + t + 1.8 * cos(u.y - t));
    float field = 0.50 + 0.21 * ripple + 0.18 * sin(u.y * 2.1 - t * 2.0 + ripple)
                  + 0.11 * sin(3.0 * t + n * 6.28);
    float3 base = mix(float3(1.0), float3(0.035,0.039,0.047), night);
    float3 gray = mix(float3(0.88,0.89,0.91), float3(0.20,0.21,0.23), night);
    float value = field + 0.14 * (n - 0.5);
    float3 tile = mix(base, gray, smoothstep(0.19, 0.57, value));
    tile = mix(tile, seed.rgb, smoothstep(0.50, 0.96, value) * mix(0.48, 0.59, night));
    float rank = clamp(0.31 * (uv.x + uv.y) + 0.15 * n + 0.08 * field, 0.0, 0.84);
    float clear = smoothstep(rank, rank + 0.16, clock.y);
    float edge = max(f.x, f.y);
    float body = 1.0 - smoothstep(0.45 - clear * 0.50, 0.51 - clear * 0.50, edge);
    float a = (1.0 - clear) * mix(1.0, body, smoothstep(0.0, 0.3, clear));
    return half4(tile * (0.978 + 0.022 * body) * a, a);
}
"""
