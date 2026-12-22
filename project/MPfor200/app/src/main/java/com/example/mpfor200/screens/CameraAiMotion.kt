package com.example.mpfor200.screens

import android.graphics.Bitmap
import android.graphics.RuntimeShader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material.icons.rounded.VoiceOverOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.mpfor200.agent.AgentRun
import com.example.mpfor200.agent.AgentStatus
import com.example.mpfor200.agent.StepStatus
import com.example.mpfor200.imaging.CameraLook
import com.example.mpfor200.imaging.GuideStage
import com.example.mpfor200.imaging.GuideState
import com.example.mpfor200.ui.haptics.AppHaptics
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.AppPalette
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

// Agent 创建后还会准备定位等输入。自 IDLE 起一直亮到关闭面板，取消则立即开始淡出。
internal fun showAiLight(armed: Boolean, status: AgentStatus?) =
    if (status == null) armed else status != AgentStatus.CANCELLED

// 同一时钟驱动顶栏、下落和光波。时间只在图层与绘制阶段读取，不逐帧重组取景器。
internal class AiMotionFrame(val ms: Float) {
    companion object {
        const val FALL = 360
        const val IMPACT = 900
        const val RESTORED = IMPACT + 790
        const val END = IMPACT + 1250
        const val FADE = 600
    }

    private fun ramp(start: Int, end: Int) = ((ms - start) / (end - start)).coerceIn(0f, 1f)
    private fun smooth(start: Int, end: Int): Float {
        val t = ramp(start, end)
        return t * t * (3f - 2f * t)
    }

    val gather = smooth(0, 310)
    val folded = gather - smooth(IMPACT + 570, RESTORED + 100)
    private val reveal = smooth(IMPACT + 570, RESTORED)
    val toolsAlpha = 1f - smooth(125, 295) + reveal
    // 从静止开始加速，半程时只走 3/16，速度一直增加到接触快门。
    val descent = ramp(FALL, IMPACT).let { t -> .5f * t * t * (1f + t) }
    val flight = ms < IMPACT + 290
    val badgeAlpha = 1f - smooth(IMPACT + 50, IMPACT + 220) + reveal
    val charge = smooth(70, FALL) - smooth(IMPACT + 70, IMPACT + 220)
    val impact = smooth(IMPACT, IMPACT + 75) - smooth(IMPACT + 75, IMPACT + 270)
    val travel = ramp(IMPACT, END).let { it * (1f + .38f * (1f - it)) }
    val energy = smooth(IMPACT, IMPACT + 80) * (1f - smooth(END - 150, END))
    val afterglow = smooth(IMPACT, IMPACT + 110)
    val shutterGlow = smooth(IMPACT, IMPACT + 70) * (1f - smooth(IMPACT + 220, IMPACT + 590))

    // 波峰从实际快门高度升起，尾部完全越过顶边后才卸下折射层。
    fun sweepY(origin: Offset, unit: Float) = origin.y - (origin.y + 205f * unit) * travel
}

// 参照 264 宽的演示画布。横屏和大屏限制光带宽度，避免盖住整个取景器。
internal fun sweepUnit(size: Size, density: Float) =
    minOf(size.width / 264f, size.height / 360f, density * 2f)

internal class CameraAiMotion(rtl: Boolean) {
    private val sign = if (rtl) -1f else 1f
    var bar by mutableStateOf(Rect.Zero)
    var shutter by mutableStateOf(Offset.Unspecified)
    var running by mutableStateOf(false)
        private set
    var frame by mutableStateOf(AiMotionFrame(0f))
        private set
    var light by mutableFloatStateOf(0f)
        private set

    fun start() {
        if (!bar.isEmpty && shutter != Offset.Unspecified) running = true
    }

    suspend fun play(enabled: Boolean) {
        if (!enabled || !running) {
            running = false
            frame = AiMotionFrame(0f)
            val target = if (enabled) 1f else 0f
            if (light != target) animate(light, target, animationSpec = tween(if (enabled) 280 else AiMotionFrame.FADE)) { value, _ ->
                light = value
            }
            return
        }
        try {
            animate(0f, AiMotionFrame.END.toFloat(), animationSpec = tween(AiMotionFrame.END, easing = LinearEasing)) { ms, _ ->
                frame = AiMotionFrame(ms)
                light = frame.afterglow
            }
        } finally {
            frame = AiMotionFrame(0f)
            running = false
        }
    }

    // 两端按钮同宽，中间可横滑的参数胶囊连同所有动态徽章作为整体收拢。
    fun tools(flash: Boolean = false) = Modifier.graphicsLayer {
        val f = frame
        if (flash) translationX = sign * (bar.width - size.width) * .5f * f.folded
        scaleX = 1f - (if (flash) .68f else .89f) * f.folded
        scaleY = 1f - .68f * f.folded
        alpha = f.toolsAlpha
    }

    fun badge(palette: AppPalette) = Modifier.graphicsLayer {
        val f = frame
        val drop = if (f.flight && f.descent > 0f) (shutter - bar.center) * f.descent else Offset.Zero
        translationX = -sign * (bar.width - size.width) * .5f * f.folded + drop.x
        translationY = drop.y
        val scale = if (f.flight) 1f + .13f * f.charge + .2f * f.descent else 1f - .6f * f.folded
        scaleX = scale + .13f * f.impact
        scaleY = scale - .13f * f.impact
        alpha = f.badgeAlpha
    }.drawWithContent {
        val charge = frame.charge
        if (charge > 0f) {
            val radius = size.minDimension * .5f
            val seed = palette.accent
            drawCircle(Brush.radialGradient(
                0f to seed, .43f to seed.copy(alpha = .84f), .6f to seed.copy(alpha = .40f),
                1f to seed.copy(alpha = 0f), center = center, radius = radius * 2.3f
            ), radius * 2.3f, alpha = charge)
            drawCircle(palette.backgroundElevated, radius, alpha = charge)
        }
        drawContent()
        if (charge > 0f) drawCircle(palette.accent, alpha = charge, style = Stroke(1.5.dp.toPx()))
    }
}

@Composable
internal fun cameraAiEffect(
    motion: CameraAiMotion,
    enabled: Boolean,
    shrinkToShutter: Boolean = false
): Modifier {
    val lit by remember(motion) { derivedStateOf { motion.light > 0f } }
    if (!enabled && !lit && !motion.running) return Modifier
    LaunchedEffect(motion, enabled, motion.running) { motion.play(enabled) }

    val targetFocus = if (shrinkToShutter && !motion.running && enabled) 1f else 0f
    val focus by animateFloatAsState(
        targetValue = targetFocus,
        animationSpec = tween(
            durationMillis = if (targetFocus > 0.5f) 560 else 440,
            easing = FastOutSlowInEasing
        ),
        label = "aiRimShrinkFocus"
    )

    // 上扫结束后只更新边框，既不重新组合相机页面，也不再采样整幅预览。
    val phase by rememberInfiniteTransition(label = "AI 流光").animateFloat(
        0f, 1f, infiniteRepeatable(tween(5100, easing = LinearEasing)), label = "沿边缘移动"
    )
    val palette = AppColor
    val seed = palette.accent
    val hardware = LocalView.current.isHardwareAccelerated
    val rim = remember(hardware, seed) {
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(seed.toArgb(), hsv)
        val shader = if (hardware && Build.VERSION.SDK_INT >= 33) createAiRim(seed, hsv[0]) else null
        shader ?: canvasRim(seed, hsv[0])
    }
    val spectrum = remember(seed) {
        listOf(0xFF3472FF, 0xFF24EABF, 0xFF8EF525, 0xFFFFAB40, 0xFFFF5A86)
            .map { lerp(Color(it), seed, .14f) }
    }
    val lens = remember(hardware, spectrum) {
        if (hardware && Build.VERSION.SDK_INT >= 33) createAiLens(seed, spectrum) else null
    }
    var page by remember { mutableStateOf(Offset.Zero) }
    val surface = Modifier.onGloballyPositioned { page = it.positionInRoot() }
        .drawWithContent {
            drawContent()
            val opacity = motion.light
            if (opacity <= 0f) return@drawWithContent
            val frame = motion.frame
            val shutterLocal = if (motion.shutter != Offset.Unspecified) {
                motion.shutter - page
            } else {
                Offset(size.width * 0.5f, size.height * 0.85f)
            }
            val front = if (motion.running) {
                if (frame.shutterGlow > 0f) drawShutterHalo(shutterLocal, seed, frame.shutterGlow)
                val unit = sweepUnit(size, density)
                val y = frame.sweepY(shutterLocal, unit)
                if (frame.energy > 0f) {
                    if (lens == null) drawCanvasSweep(y, unit, spectrum, frame.energy)
                    drawSweepSpecks(y, unit, palette.textPrimary, frame.energy)
                }
                y
            } else -150.dp.toPx()
            val effectiveFocus = if (motion.running) 0f else focus
            rim(front, phase, opacity, shutterLocal, effectiveFocus)
        }
    if (!motion.running || lens == null) return surface
    return surface.graphicsLayer {
        val f = motion.frame
        renderEffect = if (f.energy > 0f) lens(motion.shutter - page, size, sweepUnit(size, density), f) else null
    }
}

private fun DrawScope.drawShutterHalo(origin: Offset, seed: Color, opacity: Float) {
    val halo = 82.dp.toPx()
    drawCircle(Brush.radialGradient(
        .33f to seed.copy(alpha = 0f), .46f to lerp(seed, Color.White, .68f),
        .5f to seed.copy(alpha = .9f), .66f to seed.copy(alpha = .4f),
        1f to seed.copy(alpha = 0f), center = origin, radius = halo
    ), halo, origin, alpha = opacity)
}

// 微粒随弧面一起上移。预先固定位置，避免逐帧随机产生闪烁。
private class SweepSpeck(val z: Float, val offset: Float, val radius: Float, val alpha: Float)

private val sweepSpecks = Random(191).run {
    List(96) {
        val z = nextFloat() * 2f - 1f
        val t = nextFloat() * 2f - 1f
        val fade = 1f - t * t
        SweepSpeck(z, t * 96f + 29f * z * z, .28f + nextFloat() * .65f,
            (.09f + nextFloat() * .27f) * fade * fade)
    }
}

private fun DrawScope.drawSweepSpecks(y: Float, unit: Float, ink: Color, energy: Float) {
    for (speck in sweepSpecks) {
        val pos = Offset((speck.z + 1f) * size.width * .5f, y + speck.offset * unit)
        if (pos.y in 0f..size.height) {
            drawCircle(ink, speck.radius * unit, pos, alpha = speck.alpha * energy)
        }
    }
}

// API 28–32 或设备不支持着色器时，仍保留上扫、亮边和逐渐消散的流光。
private fun DrawScope.drawCanvasSweep(y: Float, unit: Float, spectrum: List<Color>, energy: Float) {
    val radius = 155f * unit
    spectrum.forEachIndexed { i, tint ->
        val z = 2f * i / spectrum.lastIndex - 1f
        val center = Offset((z + 1f) * size.width * .5f, y + 34f * z * z * unit)
        val glow = Brush.radialGradient(
            0f to tint, .45f to tint.copy(alpha = .58f), 1f to tint.copy(alpha = 0f),
            center = center, radius = radius
        )
        drawCircle(glow, radius, center, alpha = .68f * energy)
    }
    val shade = Brush.verticalGradient(
        listOf(Color.Transparent, Color.Black, Color.Transparent),
        startY = y - 42f * unit, endY = y + 86f * unit
    )
    drawRect(shade, alpha = .42f * energy)
}

private typealias AiRim = DrawScope.(front: Float, phase: Float, opacity: Float, shutter: Offset, focus: Float) -> Unit

private fun canvasRim(seed: Color, hue: Float): AiRim = { front, phase, opacity, shutter, focus ->
    val colors = List(24) { i ->
        val t = (i / 24f - phase + 1f) % 1f
        val tint = Color.hsv((hue + t * 360f) % 360f, .86f, 1f)
        val light = (1f - kotlin.math.abs(t - .5f) * 12f).coerceAtLeast(0f)
        lerp(lerp(seed, tint, .62f), Color.White, light * .82f)
    }
    val f = focus.coerceIn(0f, 1f)
    val screenCenter = Offset(size.width * 0.5f, size.height * 0.5f)
    val cx = screenCenter.x + (shutter.x - screenCenter.x) * f
    val cy = screenCenter.y + (shutter.y - screenCenter.y) * f
    val targetHalf = 42.dp.toPx()
    val halfW = size.width * 0.5f + (targetHalf - size.width * 0.5f) * f
    val halfH = size.height * 0.5f + (targetHalf - size.height * 0.5f) * f
    val cornerR = 30.dp.toPx() + (targetHalf - 30.dp.toPx()) * f
    val rim = Brush.sweepGradient(colors + colors.first(), center = Offset(cx, cy))
    val clipTop = if (f > 0.05f) 0f else front.coerceIn(0f, size.height)
    clipRect(top = clipTop) {
        val layers = if (f > 0.5f) 6 else 11
        for (i in 0..layers) {
            val stroke = ((2.5f + i * i * .36f) * (1f - 0.52f * f)).dp.toPx()
            if (stroke >= minOf(halfW, halfH) * 2f) break
            val d = stroke * .5f
            val w = (halfW * 2f - stroke).coerceAtLeast(1f)
            val h = (halfH * 2f - stroke).coerceAtLeast(1f)
            drawRoundRect(
                brush = rim,
                topLeft = Offset(cx - w * 0.5f, cy - h * 0.5f),
                size = Size(w, h),
                cornerRadius = CornerRadius((cornerR - d).coerceAtLeast(0f)),
                style = Stroke(stroke),
                alpha = opacity * if (i == 0) 1f else .106f
            )
        }
    }
}

@RequiresApi(33)
private fun aiShader(source: String, seed: Color): RuntimeShader? = try {
    RuntimeShader(source).apply { setColorUniform("seed", seed.toArgb()) }
} catch (e: IllegalArgumentException) {
    Log.w("CameraAiMotion", "使用兼容光效", e)
    null
}

@RequiresApi(33)
private fun createAiRim(seed: Color, hue: Float): AiRim? {
    val shader = aiShader(AI_RIM, seed) ?: return null
    shader.setFloatUniform("hue", hue / 360f)
    val brush = ShaderBrush(shader)
    return { front, phase, opacity, shutter, focus ->
        val f = focus.coerceIn(0f, 1f)
        shader.setFloatUniform("extent", size.width, size.height)
        shader.setFloatUniform("flow", front, density, phase, opacity)
        shader.setFloatUniform("target", shutter.x, shutter.y, f, 41.5f)
        when {
            f < 0.005f -> {
                val inset = minOf(76.dp.toPx(), size.minDimension * .49f)
                clipRect(inset, inset, size.width - inset, size.height - inset, ClipOp.Difference) {
                    drawRect(brush)
                }
            }
            f > 0.995f -> {
                val pad = 82.dp.toPx()
                clipRect(
                    left = (shutter.x - pad).coerceAtLeast(0f),
                    top = (shutter.y - pad).coerceAtLeast(0f),
                    right = (shutter.x + pad).coerceAtMost(size.width),
                    bottom = (shutter.y + pad).coerceAtMost(size.height)
                ) {
                    drawRect(brush)
                }
            }
            else -> drawRect(brush)
        }
    }
}

private const val AI_RIM = """
uniform float2 extent;
uniform float4 flow;
uniform float4 target; // x=shutterX, y=shutterY, z=focus(0=screen,1=shutter), w=shutterRadiusDp
uniform float hue;
layout(color) uniform half4 seed;
half4 main(float2 p) {
    float d = max(flow.y, 1.0);
    float f = clamp(target.z, 0.0, 1.0);
    float2 screenHalf = extent * 0.5 - 1.5 * d;
    float2 shutterHalf = float2(target.w * d);
    float2 center = mix(extent * 0.5, target.xy, f);
    float2 halfBox = mix(screenHalf, shutterHalf, f);
    float screenRad = min(32.5 * d, min(screenHalf.x, screenHalf.y));
    float rad = mix(screenRad, target.w * d, f);

    float2 rel = p - center;
    float2 q = abs(rel) - (halfBox - rad);
    float sd = length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - rad;
    float distance = abs(sd) / d;

    float2 uv = p / extent - 0.5;
    float reached = smoothstep(-58.0, 36.0, (p.y - flow.x) / d - 198.0 * uv.x * uv.x);
    reached = mix(reached, 1.0, smoothstep(0.0, 0.15, f));
    float maxDist = mix(75.0, 34.0, f);
    if (distance > maxDist || reached <= 0.0) return half4(0.0);

    // 光束和色带绕圆角连续流动；收缩到拍照按钮后绕快门环流。
    float angle = atan(rel.y, rel.x) * 0.159154943;
    float t = angle - flow.z;
    float beam = 0.5 + 0.5 * cos(12.56637 * t + sin(6.283185 * angle));
    float glint = pow(beam, 12.0);
    float band = hue - t + 0.06 * sin(18.84956 * t);
    float3 prism = clamp(abs(fract(band + float3(0.0, 0.66667, 0.33333)) * 6.0 - 3.0) - 1.0, 0.0, 1.0);
    float core = 1.0 - smoothstep(0.4, mix(2.6, 2.2, f) + glint, distance);
    float width = (9.0 + 15.0 * beam + 9.0 * glint) * (1.55 - 0.55 * flow.w) * mix(1.0, 0.38, f);
    float bloom = exp(-distance / width) * (1.0 - smoothstep(maxDist * 0.52, maxDist, distance));
    float3 tint = mix(seed.rgb, 0.1 + prism * 0.9, 0.32 + 0.43 * bloom + 0.2 * core);
    tint = mix(tint, float3(1.0), glint * (0.24 + 0.55 * core));
    float a = min(1.0, (0.65 + 0.27 * beam) * bloom + core * mix(0.7, 0.88, f)) * flow.w * reached;
    return half4(tint * a, a);
}
"""

// 折射只处理屏幕上的上扫光带，不触碰取景器滤镜、保存的照片或 AI 输入。
private typealias AiLens = (Offset, Size, Float, AiMotionFrame) -> RenderEffect

@RequiresApi(33)
private fun createAiLens(seed: Color, spectrum: List<Color>): AiLens? {
    val shader = aiShader(AI_LENS, seed) ?: return null
    spectrum.forEachIndexed { i, tint -> shader.setColorUniform("tint$i", tint.toArgb()) }
    return { origin, size, unit, frame ->
        shader.setFloatUniform("extent", size.width, size.height)
        shader.setFloatUniform("origin", origin.x, origin.y)
        shader.setFloatUniform("wave", frame.sweepY(origin, unit), unit, frame.energy, frame.travel)
        android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "scene").asComposeRenderEffect()
    }
}

private const val AI_LENS = """
uniform shader scene;
uniform float2 extent;
uniform float2 origin;
uniform float4 wave;
layout(color) uniform half4 seed;
layout(color) uniform half4 tint0;
layout(color) uniform half4 tint1;
layout(color) uniform half4 tint2;
layout(color) uniform half4 tint3;
layout(color) uniform half4 tint4;

float bell(float t) {
    float v = max(0.0, 1.0 - t * t);
    return v * v * v;
}
float3 spectrum(float x) {
    float3 c = mix(tint0.rgb, tint1.rgb, smoothstep(0.06, 0.36, x));
    c = mix(c, tint2.rgb, smoothstep(0.34, 0.62, x));
    c = mix(c, tint3.rgb, smoothstep(0.59, 0.85, x));
    return mix(c, tint4.rgb, smoothstep(0.80, 1.00, x));
}
half4 sampleScene(float2 p) {
    return scene.eval(clamp(p, float2(0.5), extent - 0.5));
}
half4 main(float2 p) {
    float unit = wave.y;
    float z = (p.x - origin.x) * 2.0 / extent.x;
    float dy = (p.y - origin.y) / unit;
    float arc = 34.0 * z * z + 7.0 * sin(z * 4.4 + dy * 0.014) + 3.0 * z;
    float d = (p.y - wave.x) / unit - arc;
    if (abs(d) >= 155.0) return scene.eval(p);

    // 宽弧的前后沿折向不同方向，颜色沿水平方向分离，中心像磨砂玻璃一样柔化。
    float t = d / 155.0;
    float lens = wave.z * bell(t);
    float2 normal = float2(0.45 * z, -1.0);
    float2 s = p + normal * (27.0 * unit * lens * (0.56 - t));
    float2 split = float2(3.6, 0.7) * (unit * lens);
    half4 base = sampleScene(s);
    float3 rgb = float3(sampleScene(s + split).r, base.g, sampleScene(s - split).b);
    float blur = min(1.0, 1.7 * lens);
    if (blur > 0.02) {
        float r = unit * 4.6 * blur * blur;
        float2 a = float2(0.19, 0.74) * r;
        float2 b = float2(0.86, -0.27) * r;
        float2 c = float2(0.49, 0.36) * r;
        float2 e = float2(-0.65, 1.1) * r;
        float3 soft = (sampleScene(s + a).rgb + sampleScene(s - a).rgb +
                       sampleScene(s + b).rgb + sampleScene(s - b).rgb +
                       sampleScene(s + c).rgb + sampleScene(s - c).rgb +
                       sampleScene(s + e).rgb + sampleScene(s - e).rgb) * 0.125;
        rgb = mix(rgb, soft, 0.76 * blur);
    }

    // 彩色散射跨过整个画面。暗部压在彩光内侧，避免出现细白描边。
    float x = 0.5 + 0.5 * z + 0.04 * sin(0.042 * dy + 3.0 * z) + 0.12 * (wave.w - 0.4);
    float3 tint = mix(spectrum(x), seed.rgb, 0.24 * abs(t));
    // 暗景让环境散射补亮两翼，亮景保留原有白场。
    float luma = dot(rgb, float3(0.2126, 0.7152, 0.0722));
    float fill = 1.0 - smoothstep(0.13, 0.84, luma);
    rgb = mix(rgb, 0.56 + 0.44 * tint, 0.82 * lens * fill);
    rgb = mix(rgb, tint, 0.80 * lens);
    rgb *= 1.0 - 0.46 * wave.z * bell((d - 9.0) / 65.0);
    return half4(rgb, base.a);
}
"""

// ==================== AI 沉浸拍摄：彩色像素网格粒子动效 + 顶部单行进度 + 底部选项条 ====================

/** 将 Agent 当前处理阶段压缩为一行干净直观的中文状态文案，展示在预览框顶部。 */
internal fun formatAiSingleLineStatus(run: AgentRun?, preparing: Boolean): String {
    if (run == null) {
        return if (preparing) "正在采集画面，准备 AI 智能处理…" else ""
    }
    return when (run.status) {
        AgentStatus.IDLE -> "正在初始化 AI 处理流水线…"
        AgentStatus.RUNNING -> {
            val steps = run.steps
            val total = steps.size
            val done = steps.count { it.status == StepStatus.OK || it.status == StepStatus.SKIPPED }
            val active = steps.firstOrNull { it.status == StepStatus.RUNNING }
                ?: steps.lastOrNull { it.status == StepStatus.OK }
            if (active != null && total > 0) {
                val hint = active.reason.ifBlank { active.detail }.trim()
                val idx = (done + if (active.status == StepStatus.RUNNING) 1 else 0).coerceIn(1, total)
                if (hint.isNotEmpty()) "${active.title}（$idx/$total）· $hint"
                else "${active.title}（$idx/$total）…"
            } else {
                "AI 正在分析画面并规划处理方案…"
            }
        }
        AgentStatus.AWAITING_CONFIRM -> {
            val lookTag = run.selectedLookLabel.takeIf { it.isNotBlank() }?.let { "「$it」" } ?: ""
            when {
                run.caption.isNotBlank() -> "${if (lookTag.isNotEmpty()) "$lookTag · " else "处理完成 · "}「${run.caption}」"
                lookTag.isNotEmpty() -> "$lookTag 预览就绪 · 确认后交即梦精修"
                run.verdict != null -> "处理完成 · ${run.verdict?.title}"
                run.delta != null -> "处理完成 · ${run.delta?.summary()}"
                else -> "处理完成 · 请在下方选择操作"
            }
        }
        AgentStatus.PUBLISHING -> {
            val active = run.steps.lastOrNull {
                it.status == StepStatus.RUNNING &&
                    it.tool in setOf("jimeng_polish", "cloud_superres", "local_superres", "save_gallery", "upload", "publish")
            }
            if (active != null) {
                val hint = active.reason.ifBlank { active.detail }.trim()
                if (hint.isNotEmpty()) "${active.title} · $hint" else "${active.title}…"
            } else {
                if (run.savedOnly) "正在交即梦精修并保存到相册…" else "正在交即梦精修并发布作品…"
            }
        }
        AgentStatus.DONE -> if (run.savedOnly) "已保存到相册（未发布）" else "已发布作品 #${run.postId ?: ""}"
        AgentStatus.FAILED -> "处理失败 · ${run.error?.take(28) ?: "可重试或从断点继续"}"
        AgentStatus.CANCELLED -> "已取消 AI 处理"
    }
}

/** 沉浸 AI 确认条从左到右按顺序推进的动作枚举 */
internal enum class AiReviewAction(val label: String) {
    ROLLBACK("回滚"),
    CAPTION("换文案"),
    SAVE_RECIPE("存配方"),
    SAVE_ONLY("保存相册"),
    PUBLISH("就这么发"),
    RETAKE("重拍"),
    NEXT_SHOT("再拍一张"),
    RESUME("断点续跑"),
    RETRY("重新执行"),
    DISCARD("放弃")
}

/** 某一步骤可重新执行时对应的可选参数芯片（如超分 12/32/50/200MP、滤镜切换、强度或跳过）。 */
internal data class AiStepParamOption(
    val key: String,
    val label: String,
    val args: Map<String, Any>,
    val isCurrent: Boolean = false
)

/** 回滚与重跑步骤候选项（包含原图与全部可执行步骤，支持选中任意步并调整参数后无损重跑） */
internal data class AiRollbackCandidate(
    val stepIndex: Int, // -1 = 原图；>=2 = 可重跑步骤下标
    val tool: String = "",
    val label: String,
    val detail: String,
    val imagePath: String?,
    val isCurrentLatest: Boolean,
    val paramOptions: List<AiStepParamOption> = emptyList()
)

private val NON_RERUNNABLE_COMMIT_TOOLS = setOf("upload", "publish", "jimeng_polish", "cloud_superres", "local_superres", "save_gallery")

private fun buildStepParamOptions(tool: String, run: AgentRun): List<AiStepParamOption> = when (tool) {
    "auto_filter", "apply_filter" -> {
        val curId = run.selectedLookId.ifBlank { CameraLook.original.id }
        val allLooks = CameraLook.options(cloud = true)
        val originalLook = CameraLook.original
        val otherLooks = allLooks.filter { it.id != originalLook.id }
        buildList {
            add(
                AiStepParamOption(
                    key = "look_${originalLook.id}",
                    label = originalLook.label,
                    args = mapOf("look_id" to originalLook.id),
                    isCurrent = curId == originalLook.id
                )
            )
            if (tool == "auto_filter") {
                add(
                    AiStepParamOption(
                        key = "look_re_recommend",
                        label = "AI 重选",
                        args = mapOf("re_recommend" to true),
                        isCurrent = false
                    )
                )
            }
            otherLooks.forEach { look ->
                add(
                    AiStepParamOption(
                        key = "look_${look.id}",
                        label = look.label,
                        args = mapOf("look_id" to look.id),
                        isCurrent = look.id == curId
                    )
                )
            }
        }
    }
    "upscale" -> {
        val cur = run.upscaleTier.uppercase().ifBlank { "12MP" }
        listOf(
            AiStepParamOption("tier_12MP", "12MP 原尺寸", mapOf("tier" to "12MP"), cur == "12MP"),
            AiStepParamOption("tier_32MP", "32MP 超分", mapOf("tier" to "32MP", "scale" to 2), cur == "32MP"),
            AiStepParamOption("tier_50MP", "50MP 云端", mapOf("tier" to "50MP"), cur == "50MP"),
            AiStepParamOption("tier_200MP", "200MP 云端", mapOf("tier" to "200MP"), cur == "200MP")
        )
    }
    "denoise" -> listOf(
        AiStepParamOption("denoise_skip", "跳过", mapOf("skip" to true)),
        AiStepParamOption("denoise_1", "轻度降噪", mapOf("level" to 1)),
        AiStepParamOption("denoise_2", "标准降噪", mapOf("level" to 2)),
        AiStepParamOption("denoise_3", "强力降噪", mapOf("level" to 3))
    )
    "auto_exposure" -> listOf(
        AiStepParamOption("exp_skip", "跳过", mapOf("skip" to true)),
        AiStepParamOption("exp_dark", "压暗氛围", mapOf("target_luma" to 0.38)),
        AiStepParamOption("exp_std", "标准曝光", mapOf("target_luma" to 0.45)),
        AiStepParamOption("exp_bright", "明亮通透", mapOf("target_luma" to 0.52))
    )
    "clahe" -> listOf(
        AiStepParamOption("clahe_skip", "跳过", mapOf("skip" to true)),
        AiStepParamOption("clahe_soft", "柔和反差", mapOf("strength" to 0.22)),
        AiStepParamOption("clahe_std", "标准反差", mapOf("strength" to 0.38)),
        AiStepParamOption("clahe_strong", "强局部层次", mapOf("strength" to 0.55))
    )
    "sharpen" -> listOf(
        AiStepParamOption("sharp_skip", "跳过", mapOf("skip" to true)),
        AiStepParamOption("sharp_soft", "轻柔锐化", mapOf("amount" to 0.35)),
        AiStepParamOption("sharp_std", "标准锐化", mapOf("amount" to 0.65)),
        AiStepParamOption("sharp_strong", "细节锐利", mapOf("amount" to 0.95))
    )
    "vignette" -> listOf(
        AiStepParamOption("vig_skip", "跳过", mapOf("skip" to true)),
        AiStepParamOption("vig_soft", "轻暗角", mapOf("strength" to 0.18)),
        AiStepParamOption("vig_strong", "氛围暗角", mapOf("strength" to 0.32))
    )
    "auto_white_balance" -> listOf(
        AiStepParamOption("wb_skip", "跳过", mapOf("skip" to true)),
        AiStepParamOption("wb_rerun", "重新校准", emptyMap())
    )
    "watermark" -> listOf(
        AiStepParamOption("wm_on", "开启水印", mapOf("enabled" to true)),
        AiStepParamOption("wm_off", "关闭水印", mapOf("enabled" to false))
    )
    "caption" -> listOf(
        AiStepParamOption("cap_rerun", "重新生成文案", emptyMap())
    )
    else -> emptyList()
}

/** 从当前 AgentRun 构建全部可选择/可重跑的步骤列表（含原图与每个可执行步骤及对应参数项）。 */
internal fun buildAiRollbackCandidates(run: AgentRun?): List<AiRollbackCandidate> {
    if (run == null) return emptyList()
    val list = mutableListOf<AiRollbackCandidate>()
    if (!run.sourcePath.isNullOrBlank()) {
        list += AiRollbackCandidate(
            stepIndex = -1,
            tool = "source",
            label = "原图",
            detail = "拍摄原始画面",
            imagePath = run.sourcePath,
            isCurrentLatest = false
        )
    }
    run.steps.forEachIndexed { idx, step ->
        if (idx < 2 || step.tool in NON_RERUNNABLE_COMMIT_TOOLS) return@forEachIndexed
        val snap = run.snapshotPaths.getOrNull(idx)?.takeIf { it.isNotBlank() }
        val stepLabel = when (step.tool) {
            "auto_filter", "apply_filter" -> if (run.selectedLookLabel.isNotBlank()) "滤镜·${run.selectedLookLabel}" else step.title
            "upscale" -> "超分·${run.upscaleTier}"
            else -> "${idx - 1}.${step.title}"
        }
        list += AiRollbackCandidate(
            stepIndex = idx,
            tool = step.tool,
            label = stepLabel,
            detail = step.detail.ifBlank { step.reason },
            imagePath = snap,
            isCurrentLatest = false,
            paramOptions = buildStepParamOptions(step.tool, run)
        )
    }
    if (list.isEmpty()) return emptyList()
    val lastIdx = list.lastIndex
    val last = list[lastIdx]
    list[lastIdx] = last.copy(
        imagePath = run.outputPath ?: last.imagePath,
        isCurrentLatest = true
    )
    return list
}

/**
 * 按从左到右的确认顺序构建上方滑动选项条动作列表。
 * 若设置中未开启自动发布（autoPublishDefault=false），默认先落到「保存相册（不发布）」；
 * 开启自动发布偏好时默认先落到「就这么发」，两种模式均可在保存与发布间切换。
 */
internal fun buildAiReviewActions(
    run: AgentRun?,
    canRollback: Boolean,
    hasRecipe: Boolean,
    autoPublishDefault: Boolean = false
): List<AiReviewAction> {
    if (run == null) return emptyList()
    return when (run.status) {
        AgentStatus.AWAITING_CONFIRM -> buildList {
            if (canRollback) add(AiReviewAction.ROLLBACK)
            // 仅当设置开启自动发布作品时才涉及文案流程；默认保存不发布不展示换文案
            if (autoPublishDefault && run.caption.isNotBlank()) add(AiReviewAction.CAPTION)
            if (hasRecipe) add(AiReviewAction.SAVE_RECIPE)
            if (autoPublishDefault) {
                if (run.postId == null) add(AiReviewAction.PUBLISH)
                add(AiReviewAction.SAVE_ONLY)
            } else {
                add(AiReviewAction.SAVE_ONLY)
                if (run.postId == null) add(AiReviewAction.PUBLISH)
            }
            add(AiReviewAction.RETAKE)
        }
        AgentStatus.DONE -> listOf(AiReviewAction.NEXT_SHOT)
        AgentStatus.FAILED, AgentStatus.CANCELLED -> buildList {
            if (run.checkpointPath != null) add(AiReviewAction.RESUME)
            add(AiReviewAction.RETRY)
            add(AiReviewAction.DISCARD)
        }
        else -> emptyList()
    }
}

/** 智能构图取景期间，在预览框外顶部显示的精简一行构图状态文案。 */
internal fun formatAiFramingStatus(guide: GuideState, currentZoom: Float): String {
    val plan = guide.plan
    return when (guide.stage) {
        GuideStage.SCANNING, GuideStage.PLACING -> "智能构图 · 保持稳定，正在分析画面"
        GuideStage.LOW_DETAIL -> "画面细节不足，试试补光或换个角度"
        GuideStage.REVIEWING -> "云端构图分析中，正在锁定最佳主体…"
        GuideStage.TRACKING -> {
            val dir = guide.direction()
            val target = plan?.let { " · 对齐后变焦至 ${formatZoom(it.targetZoom)}" } ?: ""
            "$dir$target"
        }
        GuideStage.LOST -> "正在重新定位主体…"
        GuideStage.ALIGNED -> "双圈已重合，保持稳定即将自动变焦"
        GuideStage.ZOOMING -> "正在自动变焦 ${formatZoom(currentZoom)} → ${formatZoom(plan?.targetZoom ?: currentZoom)}"
        GuideStage.READY -> "${formatZoom(currentZoom)} · 构图完成，按下快门拍摄"
        GuideStage.UNAVAILABLE -> "构图暂不可用，可直接按下快门"
    }
}

/** 预先编译并缓存彩色像素网格着色器，消除按下快门首帧的 AGSL 编译卡顿。 */
@Composable
internal fun rememberAiPixelGridShader(active: Boolean): RuntimeShader? {
    val seed = AppColor.accent
    val hardware = LocalView.current.isHardwareAccelerated
    return remember(active, hardware, seed) {
        if (active && hardware && Build.VERSION.SDK_INT >= 33) {
            aiShader(AI_PIXEL_GRID, seed)
        } else null
    }
}

/**
 * 沉浸 AI 模式预览框覆盖层：
 *  - 处理期间：展示带深邃彩色极光背景的高级网格颗粒像素动效（预热 AGSL 着色器，0ms 首帧无卡顿）；
 *  - 处理完成：像素网格丝滑消散，在原预览框内直接呈现 AI 成片，长按可对比原图；
 *  - 回滚选步期间：实时预览选中的任意历史步骤画面。
 */
@Composable
internal fun AiPixelGridPreviewOverlay(
    preparing: Boolean,
    run: AgentRun?,
    previewOverridePath: String? = null,
    previewOverrideLabel: String? = null,
    prewarmedShader: RuntimeShader? = null,
    modifier: Modifier = Modifier
) {
    val active = preparing || (run != null && (run.status == AgentStatus.IDLE || run.status == AgentStatus.RUNNING || run.status == AgentStatus.PUBLISHING))
    val hasResult = run != null && !active && (run.outputPath != null || run.sourcePath != null)
    val visible = active || hasResult || (run != null && run.status != AgentStatus.IDLE)
    if (!visible) return

    val gridAlpha by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = tween(durationMillis = if (active) 200 else 520),
        label = "aiPixelGridAlpha"
    )
    var peekingBefore by remember(run?.id) { mutableStateOf(false) }

    val displayPath = remember(run?.outputPath, run?.sourcePath, previewOverridePath, peekingBefore) {
        when {
            peekingBefore -> run?.sourcePath ?: run?.outputPath
            !previewOverridePath.isNullOrBlank() -> previewOverridePath
            else -> run?.outputPath ?: run?.sourcePath
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                if (active && displayPath == null) Color(0xFF0A0C12).copy(alpha = 0.24f * gridAlpha)
                else Color(0xFF0A0C12)
            )
            .then(
                if (hasResult && run?.sourcePath != null && (run.outputPath != null || !previewOverridePath.isNullOrBlank())) {
                    Modifier.pointerInput(run.id) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            peekingBefore = true
                            try {
                                waitForUpOrCancellation()
                            } finally {
                                peekingBefore = false
                            }
                        }
                    }
                } else Modifier
            )
            .testTag("aiPreviewStage")
    ) {
        // 底层实拍 / 成片图像：处理期间柔暗衬底，完成后丝滑露出清晰成片
        if (displayPath != null && File(displayPath).exists()) {
            AsyncImage(
                model = File(displayPath),
                contentDescription = if (peekingBefore) "原图" else "AI 处理结果",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(if (active) 0.30f else 1f)
            )
        }

        // 高级彩色网格颗粒像素动效层
        if (gridAlpha > 0.005f) {
            AiColorfulPixelGridLayer(
                alpha = gridAlpha,
                prewarmedShader = prewarmedShader,
                modifier = Modifier.fillMaxSize()
            )
        }

        // 回滚实时预览轻标签
        if (hasResult && !previewOverrideLabel.isNullOrBlank() && gridAlpha < 0.05f) {
            Text(
                text = previewOverrideLabel,
                color = Color.White.copy(alpha = 0.92f),
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(12.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.54f))
                    .border(0.7.dp, AppColor.accent.copy(alpha = 0.55f), CircleShape)
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }

        // 处理完成后的轻提示（长按对比原图）
        if (hasResult && run?.sourcePath != null && gridAlpha < 0.05f) {
            Text(
                text = if (peekingBefore) "原图" else "长按对比原图",
                color = Color.White.copy(alpha = 0.88f),
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(12.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.48f))
                    .border(0.6.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
private fun AiColorfulPixelGridLayer(
    alpha: Float,
    prewarmedShader: RuntimeShader?,
    modifier: Modifier = Modifier
) {
    val phase by rememberInfiniteTransition(label = "aiPixelGridClock").animateFloat(
        initialValue = 0f,
        targetValue = 62.83185f, // 20 * PI，无缝长周期
        animationSpec = infiniteRepeatable(tween(24_000, easing = LinearEasing)),
        label = "aiPixelGridTime"
    )
    val seed = AppColor.accent
    val hardware = LocalView.current.isHardwareAccelerated
    val agslShader = remember(prewarmedShader, hardware, seed) {
        prewarmedShader ?: if (hardware && Build.VERSION.SDK_INT >= 33) {
            aiShader(AI_PIXEL_GRID, seed)
        } else null
    }
    val agslBrush = remember(agslShader) { agslShader?.let { ShaderBrush(it) } }

    Canvas(modifier = modifier.graphicsLayer { this.alpha = alpha }) {
        if (size.width <= 1f || size.height <= 1f) return@Canvas
        if (agslShader != null && agslBrush != null && Build.VERSION.SDK_INT >= 33) {
            agslShader.setFloatUniform("extent", size.width, size.height)
            agslShader.setFloatUniform("params", phase, density, alpha, 7.6f)
            drawRect(brush = agslBrush)
        } else {
            drawFallbackPixelGrid(phase, density, seed)
        }
    }
}

private fun DrawScope.drawFallbackPixelGrid(time: Float, density: Float, seed: Color) {
    // 多彩极光渐变底色
    drawRect(
        brush = Brush.linearGradient(
            colors = listOf(
                Color(0xFF151936),
                lerp(Color(0xFF2855D8), seed, 0.22f),
                Color(0xFF19B5A8),
                Color(0xFF7B4AE2),
                Color(0xFFCC4B8C)
            ),
            start = Offset(0f, 0f),
            end = Offset(size.width, size.height)
        ),
        alpha = 0.88f
    )
    val cellPx = 12.dp.toPx()
    val gap = 1.4.dp.toPx()
    val cols = (size.width / cellPx).toInt().coerceIn(8, 42)
    val rows = (size.height / cellPx).toInt().coerceIn(8, 56)
    val stepX = size.width / cols
    val stepY = size.height / rows
    val corner = CornerRadius(2.4.dp.toPx(), 2.4.dp.toPx())
    val palette = listOf(
        Color(0xFF4C8DFF),
        Color(0xFF2CE6C8),
        Color(0xFFA77BFF),
        Color(0xFFFF6EA9),
        Color(0xFFFFBE5C)
    )
    for (r in 0 until rows) {
        for (c in 0 until cols) {
            val h = ((c * 73856093) xor (r * 19349663)) and 0xFFFF
            val offset = (h / 65535f) * 6.283f
            val wave = 0.5f + 0.5f * sin(time * 2.2f - (c * 0.22f + r * 0.18f) + offset * 0.5f)
            val shimmer = 0.5f + 0.5f * cos(time * 1.6f + offset)
            val energy = (0.28f + 0.52f * wave * shimmer).coerceIn(0.12f, 0.96f)
            val tint = palette[(h + (c + r) / 3) % palette.size]
            val lit = if (wave > 0.90f && shimmer > 0.84f) lerp(tint, Color.White, 0.72f) else tint
            drawRoundRect(
                color = lit.copy(alpha = energy * 0.72f),
                topLeft = Offset(c * stepX + gap * 0.5f, r * stepY + gap * 0.5f),
                size = Size((stepX - gap).coerceAtLeast(1f), (stepY - gap).coerceAtLeast(1f)),
                cornerRadius = corner
            )
        }
    }
}

/**
 * 高级感彩色极光 + 晶格颗粒像素 AGSL 着色器：
 *  1. 底层为缓慢游走的深邃多彩极光流场（钴蓝 / 碧青 / 紫罗兰 / 玫金 / 暖琥珀）；
 *  2. 顶层切分为精致微圆角晶格像素矩阵，每个颗粒拥有独立相位呼吸、对角线神经光浪扫掠与稀疏珍珠白高光闪烁；
 *  3. 四周轻柔暗角与斜向玻璃光泽，呈现高定光学重塑质感而非廉价彩虹噪点。
 */
private const val AI_PIXEL_GRID = """
uniform float2 extent;
uniform float4 params; // x=time, y=density, z=alpha, w=cellDp
layout(color) uniform half4 seed;

float hash21(float2 p) {
    p = fract(p * float2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

float sdRoundBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;
}

// 归一化流光彩色极光场：各色带柔和交融但绝不互相叠成灰白
float3 auroraField(float2 uv, float t) {
    float2 q = uv;
    q.x += 0.16 * sin(uv.y * 3.1 + t * 0.55) + 0.08 * cos((uv.x + uv.y) * 4.2 - t * 0.38);
    q.y += 0.16 * cos(uv.x * 2.8 - t * 0.48) + 0.08 * sin((uv.x - uv.y) * 3.8 + t * 0.42);

    float3 cSapphire = float3(0.14, 0.38, 0.98);
    float3 cCyan     = float3(0.06, 0.84, 0.82);
    float3 cViolet   = float3(0.54, 0.24, 0.98);
    float3 cMagenta  = float3(0.96, 0.26, 0.64);
    float3 cCoral    = float3(0.99, 0.58, 0.26);

    float2 p1 = float2(0.20 + 0.18 * sin(t * 0.46), 0.22 + 0.16 * cos(t * 0.39));
    float2 p2 = float2(0.82 + 0.15 * cos(t * 0.42), 0.26 + 0.18 * sin(t * 0.35));
    float2 p3 = float2(0.24 + 0.18 * cos(t * 0.37), 0.80 + 0.14 * sin(t * 0.50));
    float2 p4 = float2(0.78 + 0.16 * sin(t * 0.54), 0.78 + 0.15 * cos(t * 0.44));
    float2 p5 = float2(0.52 + 0.22 * sin(t * 0.31 + 1.1), 0.50 + 0.20 * cos(t * 0.41));

    float w1 = exp(-dot(q - p1, q - p1) * 4.6) + 0.04;
    float w2 = exp(-dot(q - p2, q - p2) * 4.4) + 0.04;
    float w3 = exp(-dot(q - p3, q - p3) * 4.5) + 0.04;
    float w4 = exp(-dot(q - p4, q - p4) * 4.6) + 0.04;
    float w5 = exp(-dot(q - p5, q - p5) * 5.2) + 0.03;
    float wSum = w1 + w2 + w3 + w4 + w5;

    float3 col = (cSapphire * w1 + cCyan * w2 + cViolet * w3 + cMagenta * w4 + mix(cCoral, seed.rgb, 0.25) * w5) / wSum;
    // 适度拉升色彩纯度，保持宝石般通透的彩色层次
    float luma = dot(col, float3(0.2126, 0.7152, 0.0722));
    return clamp(mix(float3(luma), col, 1.24), 0.0, 1.0);
}

half4 main(float2 p) {
    float t = params.x;
    float density = max(params.y, 1.0);
    float cellPx = max(params.w * density, 8.0);
    float2 uv = p / max(extent, float2(1.0));

    // 细腻晶格颗粒坐标
    float2 cellId = floor(p / cellPx);
    float2 local = (fract(p / cellPx) - 0.5) * cellPx;
    float2 cellUv = (cellId + 0.5) * cellPx / max(extent, float2(1.0));

    float rnd = hash21(cellId);
    float rnd2 = hash21(cellId + float2(19.7, 37.3));
    float rnd3 = hash21(cellId + float2(71.3, 13.1));

    // 流动彩色极光背景 + 单颗粒微色偏（产生珠光折射颗粒感）
    float3 bgAurora = auroraField(uv, t);
    float3 cellAurora = auroraField(cellUv + (float2(rnd, rnd2) - 0.5) * 0.055, t);

    // 有机神经光团与双斜向柔浪：形成明暗有致的呼吸感，避免整片发白
    float2 drift = cellUv + float2(0.12 * sin(t * 0.45 + cellUv.y * 3.0), 0.12 * cos(t * 0.40 + cellUv.x * 3.0));
    float wave1 = 0.5 + 0.5 * sin((drift.x * 0.78 + drift.y * 1.12) * 8.2 - t * 2.2 + rnd * 1.6);
    float wave2 = 0.5 + 0.5 * cos((drift.x * 1.05 - drift.y * 0.72) * 6.8 + t * 1.6 + rnd2 * 2.2);
    float breathe = 0.5 + 0.5 * sin(t * (1.1 + rnd3 * 1.8) + rnd2 * 6.28318);
    float cluster = pow(wave1 * 0.58 + wave2 * 0.42, 1.35);

    // 稀疏星钻白光颗粒（仅 ~3.5% 高峰颗粒轻盈闪耀，高级克制）
    float sparkPulse = pow(0.5 + 0.5 * sin(t * (2.4 + rnd2 * 2.6) + rnd * 47.0), 9.0);
    float spark = smoothstep(0.74, 0.99, rnd) * sparkPulse;

    // 精致微圆角颗粒像素（缝隙纤细深邃，无廉价金属斜边）
    float gap = 1.15 * density;
    float halfTile = max(cellPx * 0.5 - gap * 0.5, 1.0);
    float cornerR = min(halfTile * 0.38, 2.2 * density);
    float sdf = sdRoundBox(local, float2(halfTile), cornerR);
    float tileMask = 1.0 - smoothstep(-0.65, 0.65, sdf);

    // 颗粒内部柔和核心微光（中心略透亮、边缘收紧）
    float coreGlow = 1.0 - smoothstep(0.0, halfTile * 1.25, length(local));
    float tileLum = 0.36 + 0.78 * cluster * (0.52 + 0.48 * breathe) + 0.14 * coreGlow;

    // 组合晶格颗粒颜色：高饱和彩色发光粒子 + 克制星点高光
    float3 tileCol = cellAurora * tileLum;
    tileCol += (cellAurora * 0.45 + float3(0.55, 0.62, 0.75)) * (spark * 0.85);
    tileCol = mix(tileCol, float3(0.96, 0.98, 1.0), clamp(spark * 0.65, 0.0, 0.72));

    // 深邃彩色暗底缝隙：背景本身保持清晰流动的彩色渐变
    float3 groutCol = bgAurora * 0.28 + float3(0.025, 0.032, 0.065);
    float3 col = mix(groutCol, tileCol, tileMask);

    // 极轻柔的斜向丝绒光扫 + 四周电影暗角
    float sweepPos = fract(t * 0.11) * 1.9 - 0.45;
    float sheen = exp(-pow((uv.x * 0.7 + uv.y * 0.6 - sweepPos), 2.0) * 22.0);
    col += (bgAurora * 0.5 + float3(0.5)) * (sheen * 0.16 * tileMask);
    float2 centered = uv - 0.5;
    float vignette = 1.0 - dot(centered, centered) * 0.52;
    col *= clamp(vignette, 0.62, 1.04);

    float outAlpha = 0.88;
    return half4(col * outAlpha, outAlpha);
}
"""

/**
 * 预览框外顶部栏（取代原顶部栏与顶部 AI 按钮）：
 *  - 日常构图/处理/确认态：一行清爽状态文字；
 *  - 回滚选中态：平滑展开可回滚步骤时间线胶囊，支持点击或配合左下双按钮精准切换。
 */
@Composable
internal fun AiTopStatusBar(
    text: String,
    busy: Boolean,
    accent: Color,
    rollbackExpanded: Boolean,
    rollbackCandidates: List<AiRollbackCandidate>,
    selectedRollbackPos: Int,
    onSelectRollbackPos: (Int) -> Unit,
    selectedStepParamKey: String? = null,
    onSelectStepParam: (AiStepParamOption) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val palette = AppColor
    val view = LocalView.current
    val surfaceBg = if (palette.isDark) Color(0xCC17191F) else palette.surfaceRaised.copy(alpha = 0.94f)
    val strokeColor = if (palette.isDark) accent.copy(alpha = 0.42f) else palette.strokeStrong

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .heightIn(min = 48.dp)
            .animateContentSize(spring(dampingRatio = 0.82f, stiffness = 420f))
            .testTag("aiTopStatusBar"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        if (rollbackExpanded && rollbackCandidates.isNotEmpty()) {
            val safePos = selectedRollbackPos.coerceIn(0, rollbackCandidates.lastIndex)
            val chosen = rollbackCandidates[safePos]
            val selectedParam = chosen.paramOptions.firstOrNull { it.key == selectedStepParamKey }
            val hasActionableRerun = chosen.stepIndex == -1 || selectedParam != null
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(surfaceBg)
                    .border(0.9.dp, accent.copy(alpha = 0.48f), RoundedCornerShape(18.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = when {
                            selectedParam != null -> "${chosen.label} → ${selectedParam.label}（后续步骤保留）"
                            chosen.stepIndex == -1 -> "回滚至原图 · 放弃当前处理结果"
                            else -> "步骤（${safePos + 1}/${rollbackCandidates.size}）· ${chosen.label}"
                        },
                        color = palette.textPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = when {
                            chosen.stepIndex == -1 -> "按 ✓ 回原图"
                            hasActionableRerun -> "按 ✓ 重跑"
                            else -> "按 ✓ 下一步"
                        },
                        color = accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
                // 第 1 行：全部步骤芯片（支持任意步选择）
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    rollbackCandidates.forEachIndexed { idx, item ->
                        val selected = idx == safePos
                        val chipBg = when {
                            selected -> accent.copy(alpha = if (palette.isDark) 0.28f else 0.16f)
                            palette.isDark -> Color(0xFF23262F)
                            else -> palette.surface
                        }
                        val chipBorder = if (selected) accent.copy(alpha = 0.85f) else palette.stroke
                        val chipFg = if (selected) accent else palette.textSecondary
                        Text(
                            text = item.label,
                            color = chipFg,
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(chipBg)
                                .border(0.8.dp, chipBorder, CircleShape)
                                .clickable {
                                    AppHaptics.detent(view)
                                    onSelectRollbackPos(idx)
                                }
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
                // 第 2 行：当前所选步骤的参数选项（如 12/32/50/200MP、所有滤镜、强度/跳过）
                if (chosen.paramOptions.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        chosen.paramOptions.forEach { opt ->
                            val picked = selectedStepParamKey == opt.key || (selectedStepParamKey == null && opt.isCurrent)
                            val optBg = when {
                                picked -> palette.accent.copy(alpha = if (palette.isDark) 0.30f else 0.18f)
                                palette.isDark -> Color(0xFF1C1F27)
                                else -> palette.backgroundElevated
                            }
                            val optBorder = if (picked) palette.accent.copy(alpha = 0.85f) else palette.stroke
                            val optFg = if (picked) palette.accent else palette.textSecondary
                            Text(
                                text = opt.label,
                                color = optFg,
                                fontSize = 10.5.sp,
                                fontWeight = if (picked) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(optBg)
                                    .border(0.75.dp, optBorder, CircleShape)
                                    .clickable {
                                        AppHaptics.lightTap(view)
                                        onSelectStepParam(opt)
                                    }
                                    .padding(horizontal = 9.dp, vertical = 3.5.dp)
                            )
                        }
                    }
                }
            }
        } else if (text.isNotBlank()) {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(surfaceBg)
                    .border(0.85.dp, strokeColor, CircleShape)
                    .padding(horizontal = 14.dp, vertical = 8.dp)
                    .testTag("aiProgressLine"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(13.dp),
                        color = accent,
                        strokeWidth = 1.7.dp
                    )
                } else {
                    Box(
                        Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(accent)
                    )
                }
                AnimatedContent(
                    targetState = text,
                    transitionSpec = {
                        (fadeIn(tween(180)) + slideInVertically(tween(180)) { it / 3 }) togetherWith
                            (fadeOut(tween(140)) + slideOutVertically(tween(140)) { -it / 3 })
                    },
                    label = "aiStatusSingleLine"
                ) { line ->
                    Text(
                        text = line,
                        color = palette.textPrimary,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * 拍摄/确认按钮上方（原模式切换条位置）的统一操作条：
 *  - 智能构图取景态：显示「重新构图」胶囊；
 *  - AI 处理中：居中显示当前阶段胶囊；
 *  - 处理完成确认态：保持与 [CameraModeCarouselV2] 一致的居中胶囊 + 左右滑动吸附 + 震动反馈 + 边缘淡出逻辑，
 *    按从左到右顺序引导用户通过下方确认按钮推进。
 */
@Composable
internal fun AiAboveShutterBar(
    isFraming: Boolean,
    showRecompose: Boolean,
    onRecompose: () -> Unit,
    isProcessing: Boolean,
    processingLabel: String,
    reviewActions: List<AiReviewAction>,
    selectedAction: AiReviewAction?,
    onSelectAction: (AiReviewAction) -> Unit,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current
    val palette = AppColor
    val pillFill = if (palette.isDark) Color(0xCC1E1F23) else palette.accentSoft
    val pillBorder = if (palette.isDark) Color.White.copy(alpha = 0.16f) else palette.accent.copy(alpha = 0.28f)
    val activeText = if (palette.isDark) Color(0xFFFFD60A) else palette.accent

    Box(
        modifier = modifier
            .widthIn(max = 328.dp)
            .fillMaxWidth()
            .height(44.dp)
            .testTag("aiInlineActions"),
        contentAlignment = Alignment.Center
    ) {
        when {
            isFraming -> {
                if (showRecompose) {
                    Row(
                        modifier = Modifier
                            .height(36.dp)
                            .clip(CircleShape)
                            .background(pillFill)
                            .border(0.9.dp, pillBorder, CircleShape)
                            .clickable {
                                AppHaptics.detent(view)
                                onRecompose()
                            }
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            tint = activeText,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "重新构图",
                            color = activeText,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            isProcessing -> {
                Box(
                    modifier = Modifier
                        .height(36.dp)
                        .clip(CircleShape)
                        .background(pillFill)
                        .border(0.9.dp, pillBorder, CircleShape)
                        .padding(horizontal = 18.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = processingLabel.ifBlank { "AI 处理中" },
                        color = activeText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }

            reviewActions.isNotEmpty() -> {
                AiReviewCarousel(
                    actions = reviewActions,
                    selectedAction = selectedAction ?: reviewActions.first(),
                    onActionChange = onSelectAction
                )
            }
        }
    }
}

@Composable
private fun AiReviewCarousel(
    actions: List<AiReviewAction>,
    selectedAction: AiReviewAction,
    onActionChange: (AiReviewAction) -> Unit
) {
    val view = LocalView.current
    val palette = AppColor
    val scope = rememberCoroutineScope()
    val selectedIndex = actions.indexOf(selectedAction).coerceAtLeast(0)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = selectedIndex)
    val snapFling = rememberSnapFlingBehavior(lazyListState = listState)

    val centeredIndex by remember(actions) {
        derivedStateOf {
            val info = listState.layoutInfo
            val items = info.visibleItemsInfo
            if (items.isEmpty()) selectedIndex
            else {
                val center = (info.viewportStartOffset + info.viewportEndOffset) / 2
                items.minByOrNull { abs((it.offset + it.size / 2) - center) }?.index ?: selectedIndex
            }
        }
    }

    var lastHapticIndex by remember(actions) { mutableIntStateOf(selectedIndex) }
    var lastCommittedIndex by remember(actions) { mutableIntStateOf(selectedIndex) }
    var isSyncingExternal by remember(actions) { mutableStateOf(false) }

    LaunchedEffect(listState, actions) {
        snapshotFlow { centeredIndex }
            .collect { idx ->
                if (idx != lastHapticIndex && idx in actions.indices) {
                    lastHapticIndex = idx
                    if (listState.isScrollInProgress && !isSyncingExternal) {
                        AppHaptics.detent(view)
                    }
                }
            }
    }

    LaunchedEffect(listState.isScrollInProgress, actions) {
        if (!listState.isScrollInProgress) {
            if (isSyncingExternal) {
                isSyncingExternal = false
            } else if (centeredIndex != selectedIndex && centeredIndex in actions.indices) {
                lastCommittedIndex = centeredIndex
                onActionChange(actions[centeredIndex])
            }
        }
    }

    LaunchedEffect(selectedIndex, actions) {
        if (selectedIndex != lastCommittedIndex) {
            lastCommittedIndex = selectedIndex
            isSyncingExternal = true
            listState.animateScrollToItem(selectedIndex)
            isSyncingExternal = false
        }
    }

    val itemWidth = 92.dp
    val itemSpacing = 4.dp
    val activeTextColor = if (palette.isDark) Color(0xFFFFD60A) else palette.accent
    val pillFill = if (palette.isDark) Color(0xCC1E1F23) else palette.accentSoft
    val pillBorder = if (palette.isDark) Color.White.copy(alpha = 0.16f) else palette.accent.copy(alpha = 0.28f)

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(itemWidth)
                .height(36.dp)
                .clip(CircleShape)
                .background(pillFill)
                .border(0.9.dp, pillBorder, CircleShape)
        )

        val sidePad = ((maxWidth - itemWidth) / 2).coerceAtLeast(16.dp)
        LazyRow(
            state = listState,
            flingBehavior = snapFling,
            contentPadding = PaddingValues(horizontal = sidePad),
            horizontalArrangement = Arrangement.spacedBy(itemSpacing),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxSize()
                .testTag("aiReviewCarousel")
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .drawWithContent {
                    drawContent()
                    drawRect(
                        brush = Brush.horizontalGradient(
                            0.0f to Color.Transparent,
                            0.16f to Color.Black,
                            0.84f to Color.Black,
                            1.0f to Color.Transparent
                        ),
                        blendMode = BlendMode.DstIn
                    )
                }
        ) {
            items(actions.size, key = { actions[it].name }) { index ->
                val item = actions[index]
                val isCentered = index == centeredIndex
                val scale by animateFloatAsState(
                    targetValue = if (isCentered) 1.04f else 0.94f,
                    animationSpec = spring(dampingRatio = 0.76f, stiffness = 520f),
                    label = "aiActionScale"
                )
                Box(
                    modifier = Modifier
                        .width(itemWidth)
                        .height(38.dp)
                        .clickable {
                            if (index != selectedIndex) {
                                AppHaptics.detent(view)
                                lastCommittedIndex = index
                                onActionChange(item)
                                scope.launch {
                                    isSyncingExternal = true
                                    listState.animateScrollToItem(index)
                                    isSyncingExternal = false
                                }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = item.label,
                        color = if (isCentered) activeTextColor else palette.textSecondary.copy(alpha = 0.86f),
                        fontSize = if (isCentered) 14.sp else 13.sp,
                        fontWeight = if (isCentered) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                        }
                    )
                }
            }
        }
    }
}

/**
 * 沉浸 AI 模式底部操作行：
 *  - 左侧：动态交互区（取景态为语音开关；处理态为取消按钮；回滚态裂变为 `<` `>` 双选步按钮；
 *          换文案态变为自定义文案输入框+AI 换一句；其他态为跳过/取消小按钮）；
 *  - 中间：取景态为拍照快门，处理态禁用置灰，确认态变为 `✓` 确认按钮；
 *  - 右侧：AI 开关按钮（从原右上角下移至此，随时点击可退出 AI 沉浸模式）。
 */
@Composable
internal fun AiImmersiveBottomRow(
    aiMotion: CameraAiMotion,
    isFraming: Boolean,
    isProcessing: Boolean,
    isReviewing: Boolean,
    selectedAction: AiReviewAction?,
    coachVoiceEnabled: Boolean,
    onToggleVoice: () -> Unit,
    rollbackPos: Int,
    rollbackCount: Int,
    onRollbackStepDelta: (Int) -> Unit,
    captionDraft: String,
    onCaptionDraftChange: (String) -> Unit,
    onRegenerateCaption: () -> Unit,
    onLeftSecondaryAction: () -> Unit,
    onPrimaryAction: () -> Unit,
    onExitAi: () -> Unit,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current
    val palette = AppColor
    val sideBg = if (palette.isDark) Color(0xCC1E2028) else palette.surfaceRaised
    val sideBorder = if (palette.isDark) Color.White.copy(alpha = 0.16f) else palette.strokeStrong

    BoxWithConstraints(
        modifier = modifier
            .widthIn(max = 420.dp)
            .fillMaxWidth()
            .height(86.dp)
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center
    ) {
        val leftMaxWidth = ((maxWidth - 76.dp) / 2f - 10.dp).coerceAtLeast(88.dp)

        // ==================== 左侧：动态上下文按钮 / 双按钮 / 输入框 ====================
        val leftModeKey = when {
            isFraming -> "none"
            isProcessing -> "cancel"
            isReviewing && selectedAction == AiReviewAction.ROLLBACK -> "rollback_pair"
            isReviewing && selectedAction == AiReviewAction.CAPTION -> "caption_input"
            isReviewing && selectedAction == AiReviewAction.SAVE_RECIPE -> "skip_recipe"
            isReviewing && selectedAction == AiReviewAction.SAVE_ONLY -> "switch_to_publish"
            isReviewing && selectedAction == AiReviewAction.PUBLISH -> "switch_to_save"
            isReviewing && selectedAction == AiReviewAction.RETAKE -> "back_to_publish"
            else -> "none"
        }

        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .widthIn(max = leftMaxWidth)
                .testTag("aiLeftDynamic"),
            contentAlignment = Alignment.CenterStart
        ) {
            AnimatedContent(
                targetState = leftModeKey,
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
                label = "aiLeftDynamicSlot"
            ) { mode ->
                when (mode) {
                    "none" -> {
                        Spacer(Modifier.size(1.dp))
                    }

                    "voice" -> {
                        val active = coachVoiceEnabled
                        Box(
                            modifier = Modifier
                                .padding(start = 8.dp)
                                .size(50.dp)
                                .clip(CircleShape)
                                .background(if (active) palette.accentSoft else sideBg)
                                .border(
                                    width = if (active) 1.3.dp else 1.dp,
                                    color = if (active) palette.accent.copy(alpha = 0.65f) else sideBorder,
                                    shape = CircleShape
                                )
                                .clickable(role = Role.Button) {
                                    AppHaptics.detent(view)
                                    onToggleVoice()
                                }
                                .semantics {
                                    contentDescription = if (active) "关闭语音构图提示" else "开启语音构图提示"
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (active) Icons.Rounded.RecordVoiceOver else Icons.Rounded.VoiceOverOff,
                                contentDescription = null,
                                tint = if (active) palette.accent else palette.textSecondary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    "rollback_pair" -> {
                        val canPrev = rollbackPos > 0
                        val canNext = rollbackPos < rollbackCount - 1
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AiSmallCircleButton(
                                icon = Icons.Rounded.ChevronLeft,
                                description = "回滚到更早一步",
                                enabled = canPrev,
                                bg = sideBg,
                                border = sideBorder,
                                tint = palette.textPrimary,
                                sizeDp = 44,
                                onClick = {
                                    AppHaptics.detent(view)
                                    onRollbackStepDelta(-1)
                                }
                            )
                            AiSmallCircleButton(
                                icon = Icons.Rounded.ChevronRight,
                                description = "前进到后一步",
                                enabled = canNext,
                                bg = sideBg,
                                border = sideBorder,
                                tint = palette.textPrimary,
                                sizeDp = 44,
                                onClick = {
                                    AppHaptics.detent(view)
                                    onRollbackStepDelta(1)
                                }
                            )
                        }
                    }

                    "caption_input" -> {
                        Row(
                            modifier = Modifier
                                .width(leftMaxWidth)
                                .height(44.dp)
                                .clip(RoundedCornerShape(22.dp))
                                .background(sideBg)
                                .border(1.dp, palette.accent.copy(alpha = 0.55f), RoundedCornerShape(22.dp))
                                .padding(start = 12.dp, end = 6.dp)
                                .testTag("aiCaptionInput"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Box(
                                modifier = Modifier.weight(1f),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                if (captionDraft.isBlank()) {
                                    Text(
                                        text = "自定义文案",
                                        color = palette.textSecondary.copy(alpha = 0.65f),
                                        fontSize = 12.sp,
                                        maxLines = 1
                                    )
                                }
                                BasicTextField(
                                    value = captionDraft,
                                    onValueChange = onCaptionDraftChange,
                                    singleLine = true,
                                    textStyle = TextStyle(
                                        color = palette.textPrimary,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Medium
                                    ),
                                    cursorBrush = SolidColor(palette.accent),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                    keyboardActions = KeyboardActions(
                                        onDone = {
                                            AppHaptics.confirm(view)
                                            onPrimaryAction()
                                        }
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(palette.accentSoft)
                                    .clickable {
                                        AppHaptics.lightTap(view)
                                        onRegenerateCaption()
                                    }
                                    .semantics { contentDescription = "AI 换一句文案" },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = palette.accent,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                    }

                    "skip_recipe" -> {
                        Box(Modifier.padding(start = 8.dp)) {
                            AiSmallCircleButton(
                                icon = Icons.Rounded.SkipNext,
                                description = "跳过保存配方",
                                enabled = true,
                                bg = sideBg,
                                border = sideBorder,
                                tint = palette.textPrimary,
                                sizeDp = 50,
                                onClick = {
                                    AppHaptics.lightTap(view)
                                    onLeftSecondaryAction()
                                }
                            )
                        }
                    }

                    "switch_to_publish" -> {
                        Box(Modifier.padding(start = 8.dp)) {
                            AiSmallCircleButton(
                                icon = Icons.Rounded.CloudUpload,
                                description = "切换为发布作品",
                                enabled = true,
                                bg = sideBg,
                                border = sideBorder,
                                tint = palette.accent,
                                sizeDp = 50,
                                onClick = {
                                    AppHaptics.lightTap(view)
                                    onLeftSecondaryAction()
                                }
                            )
                        }
                    }

                    "switch_to_save" -> {
                        Box(Modifier.padding(start = 8.dp)) {
                            AiSmallCircleButton(
                                icon = Icons.Rounded.Download,
                                description = "切换为仅保存不发布",
                                enabled = true,
                                bg = sideBg,
                                border = sideBorder,
                                tint = palette.accent,
                                sizeDp = 50,
                                onClick = {
                                    AppHaptics.lightTap(view)
                                    onLeftSecondaryAction()
                                }
                            )
                        }
                    }

                    "back_to_publish" -> {
                        Box(Modifier.padding(start = 8.dp)) {
                            AiSmallCircleButton(
                                icon = Icons.Rounded.Undo,
                                description = "返回上一选项",
                                enabled = true,
                                bg = sideBg,
                                border = sideBorder,
                                tint = palette.textPrimary,
                                sizeDp = 50,
                                onClick = {
                                    AppHaptics.lightTap(view)
                                    onLeftSecondaryAction()
                                }
                            )
                        }
                    }

                    else -> { // "cancel"
                        Box(Modifier.padding(start = 8.dp)) {
                            AiSmallCircleButton(
                                icon = Icons.Rounded.Close,
                                description = if (isProcessing) "取消处理" else "取消或跳过",
                                enabled = true,
                                bg = sideBg,
                                border = sideBorder,
                                tint = palette.textPrimary,
                                sizeDp = 50,
                                onClick = {
                                    AppHaptics.detent(view)
                                    onLeftSecondaryAction()
                                }
                            )
                        }
                    }
                }
            }
        }

        // ==================== 中间：拍照按钮 ↔ 禁用处理中 ↔ 确认按钮 ====================
        val centerEnabled = !isProcessing
        val centerAlpha by animateFloatAsState(
            targetValue = if (centerEnabled) 1f else 0.36f,
            animationSpec = tween(180),
            label = "aiCenterAlpha"
        )
        val ringColor = when {
            isReviewing -> palette.accent
            isProcessing -> palette.textSecondary.copy(alpha = 0.55f)
            else -> palette.textPrimary
        }
        val innerFill = when {
            isReviewing -> palette.accent
            isProcessing -> palette.textSecondary.copy(alpha = 0.45f)
            else -> palette.textPrimary
        }

        Box(
            modifier = Modifier
                .size(76.dp)
                .graphicsLayer { alpha = centerAlpha }
                .onGloballyPositioned { aiMotion.shutter = it.boundsInRoot().center }
                .clip(CircleShape)
                .border(3.dp, ringColor, CircleShape)
                .clickable(enabled = centerEnabled, role = Role.Button) {
                    if (isReviewing) AppHaptics.confirm(view) else AppHaptics.shutter(view)
                    onPrimaryAction()
                }
                .semantics {
                    contentDescription = when {
                        isReviewing -> "确认当前选项"
                        isProcessing -> "AI 处理中"
                        else -> "拍摄"
                    }
                    stateDescription = when {
                        isProcessing -> "AI 处理中，暂不可拍"
                        isReviewing -> selectedAction?.label ?: "确认"
                        else -> "可拍摄"
                    }
                    if (!centerEnabled) disabled()
                }
                .testTag(if (isReviewing) "aiConfirmButton" else "aiShutterButton"),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(62.dp)
                    .clip(CircleShape)
                    .background(innerFill),
                contentAlignment = Alignment.Center
            ) {
                if (isReviewing) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }
        }

        // ==================== 右侧：AI 开关按钮（从顶部右移至此） ====================
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 8.dp)
                .size(50.dp)
                .clip(CircleShape)
                .background(palette.accentSoft)
                .border(1.3.dp, palette.accent.copy(alpha = 0.72f), CircleShape)
                .clickable(role = Role.Button) {
                    AppHaptics.detent(view)
                    onExitAi()
                }
                .semantics { contentDescription = "退出 AI 一键处理" }
                .testTag("aiBottomToggle"),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "AI",
                color = palette.accent,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun AiSmallCircleButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    enabled: Boolean,
    bg: Color,
    border: Color,
    tint: Color,
    sizeDp: Int,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .alpha(if (enabled) 1f else 0.34f)
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, border, CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = description
                if (!enabled) disabled()
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(22.dp)
        )
    }
}
