package com.example.mpfor200.screens

import android.graphics.RuntimeShader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import com.example.mpfor200.agent.AgentStatus
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.AppPalette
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
internal fun cameraAiEffect(motion: CameraAiMotion, enabled: Boolean): Modifier {
    val lit by remember(motion) { derivedStateOf { motion.light > 0f } }
    if (!enabled && !lit && !motion.running) return Modifier
    LaunchedEffect(motion, enabled, motion.running) { motion.play(enabled) }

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
            val front = if (motion.running) {
                val origin = motion.shutter - page
                if (frame.shutterGlow > 0f) drawShutterHalo(origin, seed, frame.shutterGlow)
                val unit = sweepUnit(size, density)
                val y = frame.sweepY(origin, unit)
                if (frame.energy > 0f) {
                    if (lens == null) drawCanvasSweep(y, unit, spectrum, frame.energy)
                    drawSweepSpecks(y, unit, palette.textPrimary, frame.energy)
                }
                y
            } else -150.dp.toPx()
            rim(front, phase, opacity)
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

private typealias AiRim = DrawScope.(front: Float, phase: Float, opacity: Float) -> Unit

private fun canvasRim(seed: Color, hue: Float): AiRim = { front, phase, opacity ->
    val colors = List(24) { i ->
        val t = (i / 24f - phase + 1f) % 1f
        val tint = Color.hsv((hue + t * 360f) % 360f, .86f, 1f)
        val light = (1f - kotlin.math.abs(t - .5f) * 12f).coerceAtLeast(0f)
        lerp(lerp(seed, tint, .62f), Color.White, light * .82f)
    }
    val rim = Brush.sweepGradient(colors + colors.first())
    clipRect(top = front.coerceIn(0f, size.height)) {
        for (i in 0..11) {
            val stroke = (2.5f + i * i * .36f).dp.toPx()
            if (stroke >= size.minDimension) break
            val d = stroke * .5f
            inset(d) {
                drawRoundRect(rim, cornerRadius = CornerRadius(30.dp.toPx() - d),
                    style = Stroke(stroke), alpha = opacity * if (i == 0) 1f else .106f)
            }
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
    return { front, phase, opacity ->
        shader.setFloatUniform("extent", size.width, size.height)
        shader.setFloatUniform("flow", front, density, phase, opacity)
        val inset = minOf(76.dp.toPx(), size.minDimension * .49f)
        clipRect(inset, inset, size.width - inset, size.height - inset, ClipOp.Difference) {
            drawRect(brush)
        }
    }
}

private const val AI_RIM = """
uniform float2 extent;
uniform float4 flow;
uniform float hue;
layout(color) uniform half4 seed;
half4 main(float2 p) {
    float2 edge = min(p, extent - p) / flow.y;
    float2 q = 34.0 - edge;
    float distance = abs(32.5 - length(max(q, float2(0.0))) - min(max(q.x, q.y), 0.0));
    float2 uv = p / extent - 0.5;
    float reached = smoothstep(-58.0, 36.0, (p.y - flow.x) / flow.y - 198.0 * uv.x * uv.x);
    if (distance > 75.0 || reached <= 0.0) return half4(0.0);

    // 光束和色带绕圆角连续流动。越向内散射，越接近页面种子色。
    float angle = atan(uv.y, uv.x) * 0.159154943;
    float t = angle - flow.z;
    float beam = 0.5 + 0.5 * cos(12.56637 * t + sin(6.283185 * angle));
    float glint = pow(beam, 12.0);
    float band = hue - t + 0.06 * sin(18.84956 * t);
    float3 prism = clamp(abs(fract(band + float3(0.0, 0.66667, 0.33333)) * 6.0 - 3.0) - 1.0, 0.0, 1.0);
    float core = 1.0 - smoothstep(0.4, 2.6 + glint, distance);
    float width = (9.0 + 15.0 * beam + 9.0 * glint) * (1.55 - 0.55 * flow.w);
    float bloom = exp(-distance / width) * (1.0 - smoothstep(39.0, 75.0, distance));
    float3 tint = mix(seed.rgb, 0.1 + prism * 0.9, 0.32 + 0.43 * bloom + 0.2 * core);
    tint = mix(tint, float3(1.0), glint * (0.24 + 0.55 * core));
    float a = min(1.0, (0.65 + 0.27 * beam) * bloom + core * 0.7) * flow.w * reached;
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
