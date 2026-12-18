package com.example.mpfor200.camera.fx

import android.graphics.Bitmap
import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mpfor200.camera.config.CaptureEngineMode
import com.example.mpfor200.camera.pipeline.NightDurationMode
import com.example.mpfor200.camera.pipeline.StabilityLevel
import com.example.mpfor200.camera.pipeline.StabilitySnapshot
import kotlinx.coroutines.delay
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 暗房负片显影动效状态机（Clean-Room 实现）。
 *
 * 状态流转：
 * `IDLE` → `NEGATIVE_HOLD`（至少维持 [CaptureFxConfig.negMinMs] = 850ms）
 *        → `GREY_TRANSITION`（平滑退回中性灰显影）
 *        → `FLY_TO_THUMB`（阻尼弹簧飞向左下角相册缩略图，330ms）
 *        → `IDLE`
 */
enum class CaptureFxPhase {
    IDLE,
    NEGATIVE_HOLD,
    GREY_TRANSITION,
    FLY_TO_THUMB
}

data class CaptureFxConfig(
    val negMinMs: Long = 850L,
    val negMaxMs: Long = 4000L,
    val multiFrameMaxMs: Long = 18000L,
    val greyTransitionMs: Long = 220L,
    val flyDurationMs: Long = 330L
)

/**
 * Android 13+ (API 33) 原生 AGSL 负片液态微光显影着色器。
 *
 * 效果层次：
 *  1. 胶片底片负相反转 + 暖琥珀片基着色；
 *  2. 柔和扫光波带（`scanPos`）与暗房颗粒闪烁；
 *  3. 通过 `greyMix` 平滑过渡至中性灰再揭晓成片。
 */
private const val NEGATIVE_DEVELOP_AGSL = """
uniform shader image;
uniform float2 resolution;
uniform float time;
uniform float invertAmt;
uniform float scanPos;
uniform float greyMix;

half4 main(float2 fragCoord) {
    float2 uv = fragCoord / max(resolution, float2(1.0, 1.0));
    half4 src = image.eval(fragCoord);

    // 胶片底片负相 + 轻微暖琥珀片基
    half3 neg = half3(1.0) - src.rgb;
    neg = pow(max(neg, half3(0.001)), half3(0.92, 0.96, 1.04));
    neg *= half3(1.03, 0.98, 0.90);

    half3 col = mix(src.rgb, neg, half(invertAmt));

    // 液态玻璃扫光带（随 scanPos 周期掠过取景器）
    float band = exp(-pow((uv.y - scanPos) * 7.5, 2.0));
    float sheen = exp(-pow((uv.x + uv.y * 0.45 - scanPos * 1.35) * 6.0, 2.0));
    float shimmer = 0.5 + 0.5 * sin(uv.x * 16.0 + time * 4.2) * cos(uv.y * 12.0 - time * 3.1);
    col += half3(0.20, 0.17, 0.11) * half(band * (0.65 + 0.35 * shimmer) * invertAmt);
    col += half3(0.10, 0.11, 0.13) * half(sheen * 0.55 * invertAmt);

    // 显影完成前向中性暗房灰收敛
    half luma = dot(col, half3(0.299, 0.587, 0.114));
    half3 neutralGrey = mix(half3(luma), half3(0.18, 0.18, 0.19), half(0.45));
    col = mix(col, neutralGrey, half(greyMix));

    return half4(clamp(col, half3(0.0), half3(1.0)), src.a);
}
"""

/**
 * 拍摄动效与多帧 HUD 统一控制器。
 */
class CaptureFxController(
    val config: CaptureFxConfig = CaptureFxConfig()
) {
    var phase by mutableStateOf(CaptureFxPhase.IDLE)
        private set

    var freezeBitmap by mutableStateOf<Bitmap?>(null)
        private set

    var flyBitmap by mutableStateOf<Bitmap?>(null)
        private set

    var activeMode by mutableStateOf<CaptureEngineMode?>(null)
        private set

    var targetPct by mutableIntStateOf(0)
        private set

    var stageLabel by mutableStateOf("")
        private set

    var fastCurtainPulse by mutableIntStateOf(0)
        private set

    var startedAtMs by mutableLongStateOf(0L)
        private set

    /** FAST 极速抓拍：仅触发 110ms 非阻塞快门帘闪烁，完全不阻断下一次连拍 */
    fun triggerFastCurtain() {
        fastCurtainPulse++
    }

    /** 启动负片显影冻帧 + 进度 HUD */
    fun startCapture(
        freeze: Bitmap?,
        mode: CaptureEngineMode,
        initialStage: String = defaultStageFor(mode)
    ) {
        val safeFreeze = freeze?.let { makeSafeThumbnail(it, maxEdge = 960) }
        val oldFreeze = freezeBitmap
        freezeBitmap = safeFreeze
        if (oldFreeze != null && oldFreeze !== safeFreeze && !oldFreeze.isRecycled) {
            oldFreeze.recycle()
        }
        activeMode = mode
        targetPct = 8
        stageLabel = initialStage
        startedAtMs = System.currentTimeMillis()
        phase = CaptureFxPhase.NEGATIVE_HOLD
    }

    /** 更新多帧/夜景/实况进度百分比与阶段标签 */
    fun updateProgress(pct: Int, label: String? = null) {
        targetPct = pct.coerceIn(0, 100)
        if (label != null) stageLabel = label
    }

    /** 管线完成后推进状态机：保底负片显影时长 → 中性灰过渡 → 弹簧飞入相册缩略图 */
    suspend fun completeCapture(resultPreview: Bitmap?) {
        targetPct = 100
        if (resultPreview != null && !resultPreview.isRecycled) {
            val safeFly = makeSafeThumbnail(resultPreview, maxEdge = 540)
            val oldFly = flyBitmap
            flyBitmap = safeFly
            if (oldFly != null && oldFly !== safeFly && !oldFly.isRecycled) {
                oldFly.recycle()
            }
        } else if (freezeBitmap != null && flyBitmap == null) {
            flyBitmap = freezeBitmap?.let { makeSafeThumbnail(it, maxEdge = 540) }
        }

        val elapsed = System.currentTimeMillis() - startedAtMs
        val remainingMin = config.negMinMs - elapsed
        if (remainingMin > 0L && phase == CaptureFxPhase.NEGATIVE_HOLD) {
            delay(remainingMin)
        }
        if (phase == CaptureFxPhase.IDLE) return

        phase = CaptureFxPhase.GREY_TRANSITION
        delay(config.greyTransitionMs)
        if (phase == CaptureFxPhase.IDLE) return

        phase = CaptureFxPhase.FLY_TO_THUMB
        delay(config.flyDurationMs + 40L)
        finishAndClean()
    }

    /** 异常或取消时立即退出动效，绝不卡死取景器 */
    fun cancel() {
        finishAndClean()
    }

    private fun finishAndClean() {
        phase = CaptureFxPhase.IDLE
        activeMode = null
        targetPct = 0
        stageLabel = ""
        val oldFreeze = freezeBitmap
        val oldFly = flyBitmap
        freezeBitmap = null
        flyBitmap = null
        if (oldFreeze != null && !oldFreeze.isRecycled) oldFreeze.recycle()
        if (oldFly != null && oldFly !== oldFreeze && !oldFly.isRecycled) oldFly.recycle()
    }

    private fun defaultStageFor(mode: CaptureEngineMode): String = when (mode) {
        CaptureEngineMode.HDR -> "包围曝光 HDR 采集…"
        CaptureEngineMode.HQ -> "采集多帧…"
        CaptureEngineMode.NIGHT_ART -> "流式夜景采集…"
        CaptureEngineMode.LIVE -> "录制动态照片…"
        CaptureEngineMode.HQ_RAW -> "线性 RAW 显影…"
        else -> "暗房显影中…"
    }

    private fun makeSafeThumbnail(src: Bitmap, maxEdge: Int): Bitmap {
        val longest = maxOf(src.width, src.height).coerceAtLeast(1)
        val scale = min(1f, maxEdge.toFloat() / longest)
        val w = (src.width * scale).roundToInt().coerceAtLeast(1)
        val h = (src.height * scale).roundToInt().coerceAtLeast(1)
        return if (w == src.width && h == src.height) {
            src.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            Bitmap.createScaledBitmap(src, w, h, true)
        }
    }
}

/**
 * 取景框内部动效层：
 *  - 负片显影（Android 13+ AGSL RuntimeShader / 低版本 ColorMatrix 优雅降级）
 *  - FAST 模式 110ms 非阻塞快门帘
 *  - HQ 5 柱状微光扫过 HUD / 夜景 ART 倒计时圆环 HUD
 */
@Composable
fun ViewfinderCaptureFxOverlay(
    controller: CaptureFxController,
    modifier: Modifier = Modifier
) {
    val phase = controller.phase
    val freeze = controller.freezeBitmap
    val mode = controller.activeMode

    // 看门狗：防止异常分支永久卡在负片冻帧
    LaunchedEffect(phase, mode, controller.startedAtMs) {
        if (phase == CaptureFxPhase.NEGATIVE_HOLD) {
            val timeout = when (mode) {
                CaptureEngineMode.HDR,
                CaptureEngineMode.HQ,
                CaptureEngineMode.NIGHT_ART,
                CaptureEngineMode.LIVE -> controller.config.multiFrameMaxMs
                else -> controller.config.negMaxMs
            }
            delay(timeout)
            if (controller.phase == CaptureFxPhase.NEGATIVE_HOLD) {
                controller.cancel()
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        // 1. 暗房负片显影冻帧层（覆盖在取景器内部，不拉伸）
        AnimatedVisibility(
            visible = (phase == CaptureFxPhase.NEGATIVE_HOLD || phase == CaptureFxPhase.GREY_TRANSITION) &&
                freeze != null && !freeze.isRecycled,
            enter = fadeIn(tween(90)),
            exit = fadeOut(tween(150))
        ) {
            val bmp = freeze ?: return@AnimatedVisibility
            NegativeDevelopLayer(
                bitmap = bmp,
                isGreyTransition = phase == CaptureFxPhase.GREY_TRANSITION
            )
        }

        // 2. 多帧 HUD（HQ 5 柱状扫光 / 夜景 ART 倒计时圆环 / Live & RAW 状态胶囊）
        AnimatedVisibility(
            visible = phase == CaptureFxPhase.NEGATIVE_HOLD &&
                mode != null && mode != CaptureEngineMode.STANDARD && mode != CaptureEngineMode.FAST,
            enter = fadeIn(tween(140)),
            exit = fadeOut(tween(140)),
            modifier = Modifier.fillMaxSize()
        ) {
            val m = mode ?: return@AnimatedVisibility
            MultiStageHudOverlay(
                mode = m,
                targetPct = controller.targetPct,
                stageLabel = controller.stageLabel
            )
        }

        // 3. FAST 极速抓拍：110ms 非阻塞瞬时快门帘（黑幕闪一下立刻恢复取景）
        FastShutterCurtainOverlay(pulse = controller.fastCurtainPulse)
    }
}

@Composable
private fun NegativeDevelopLayer(
    bitmap: Bitmap,
    isGreyTransition: Boolean
) {
    val infinite = rememberInfiniteTransition(label = "negDevelop")
    val scanPos by infinite.animateFloat(
        initialValue = -0.25f,
        targetValue = 1.25f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1250, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "scanPos"
    )
    val timeSec by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 6.28318f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shaderTime"
    )
    val invertAmt by animateFloatAsState(
        targetValue = if (isGreyTransition) 0.12f else 0.94f,
        animationSpec = tween(200),
        label = "invertAmt"
    )
    val greyMix by animateFloatAsState(
        targetValue = if (isGreyTransition) 0.85f else 0.0f,
        animationSpec = tween(200),
        label = "greyMix"
    )

    val imgBitmap = remember(bitmap) { bitmap.asImageBitmap() }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val shader = remember { RuntimeShader(NEGATIVE_DEVELOP_AGSL) }
        Image(
            bitmap = imgBitmap,
            contentDescription = "暗房负片显影",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    shader.setFloatUniform(
                        "resolution",
                        size.width.coerceAtLeast(1f),
                        size.height.coerceAtLeast(1f)
                    )
                    shader.setFloatUniform("time", timeSec)
                    shader.setFloatUniform("invertAmt", invertAmt)
                    shader.setFloatUniform("scanPos", scanPos)
                    shader.setFloatUniform("greyMix", greyMix)
                    renderEffect = AndroidRenderEffect
                        .createRuntimeShaderEffect(shader, "image")
                        .asComposeRenderEffect()
                }
        )
    } else {
        // API < 33 优雅降级：ColorMatrix 负相 + 扫光渐变
        val inv = invertAmt
        val negMatrix = remember(inv) {
            val s = 1f - 2f * inv
            val t = 255f * inv
            ColorMatrix(
                floatArrayOf(
                    s, 0f, 0f, 0f, t,
                    0f, s, 0f, 0f, t * 0.96f,
                    0f, 0f, s, 0f, t * 0.88f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        }
        Box(Modifier.fillMaxSize()) {
            Image(
                bitmap = imgBitmap,
                contentDescription = "暗房负片显影",
                contentScale = ContentScale.Crop,
                colorFilter = ColorFilter.colorMatrix(negMatrix),
                modifier = Modifier.fillMaxSize()
            )
            Canvas(Modifier.fillMaxSize()) {
                val bandY = size.height * scanPos
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color(0x44FFD680),
                            Color.Transparent
                        ),
                        startY = bandY - size.height * 0.16f,
                        endY = bandY + size.height * 0.16f
                    )
                )
                if (greyMix > 0.01f) {
                    drawRect(Color(0xFF2B2C30).copy(alpha = greyMix * 0.72f))
                }
            }
        }
    }
}

/** FAST 模式 110ms 非阻塞瞬时黑帘快门反馈 */
@Composable
private fun FastShutterCurtainOverlay(pulse: Int) {
    val alpha = remember { Animatable(0f) }
    LaunchedEffect(pulse) {
        if (pulse <= 0) return@LaunchedEffect
        alpha.snapTo(0.86f)
        alpha.animateTo(0f, tween(durationMillis = 110, easing = FastOutSlowInEasing))
    }
    if (alpha.value > 0.005f) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = alpha.value))
        )
    }
}

/**
 * 多帧拍摄 HUD：
 *  - 平滑追赶百分比 `displayPct`（追赶算法杜绝进度数字卡顿与回跳）
 *  - HQ 模式：5 柱状竖向扫光进度条 + 百分比胶囊
 *  - 夜景 ART 模式：冷暖双光晕倒计时圆环 + 阶段文案
 *  - 实况 / RAW 模式：精致顶部显影进度胶囊
 */
@Composable
private fun MultiStageHudOverlay(
    mode: CaptureEngineMode,
    targetPct: Int,
    stageLabel: String
) {
    var displayPct by remember { mutableIntStateOf(targetPct) }
    LaunchedEffect(targetPct) {
        while (displayPct < targetPct) {
            val step = ((targetPct - displayPct) / 4).coerceAtLeast(1)
            displayPct = (displayPct + step).coerceAtMost(targetPct)
            delay(24L)
        }
        if (targetPct < displayPct) displayPct = targetPct
    }

    val gold = Color(0xFFFFD60A)
    val warmAmber = Color(0xFFFF9F43)
    val coolCyan = Color(0xFF64D2FF)

    Box(Modifier.fillMaxSize()) {
        when (mode) {
            CaptureEngineMode.HQ -> {
                // 5 柱状微光扫过进度指示
                val infinite = rememberInfiniteTransition(label = "hqCols")
                val wave by infinite.animateFloat(
                    initialValue = 0f,
                    targetValue = 5f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(1100, easing = LinearEasing),
                        repeatMode = RepeatMode.Restart
                    ),
                    label = "hqWave"
                )
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    repeat(5) { idx ->
                        val colProgress = ((displayPct / 100f) * 5f - idx).coerceIn(0f, 1f)
                        val pulseDist = kotlin.math.abs(wave - idx).coerceAtMost(2f)
                        val shimmerAlpha = ((1f - pulseDist / 2f) * 0.18f).coerceIn(0f, 0.22f)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .background(
                                    Brush.verticalGradient(
                                        listOf(
                                            Color.Transparent,
                                            gold.copy(alpha = shimmerAlpha + colProgress * 0.08f),
                                            Color.Transparent
                                        )
                                    )
                                )
                        )
                    }
                }
            }

            CaptureEngineMode.NIGHT_ART -> {
                // 夜景 ART 居中倒计时圆环 + 冷暖双晕
                val sweep by animateFloatAsState(
                    targetValue = (displayPct / 100f) * 360f,
                    animationSpec = tween(180),
                    label = "nightSweep"
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(112.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.56f))
                        .border(0.8.dp, Color.White.copy(alpha = 0.18f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(Modifier.size(92.dp)) {
                        val stroke = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
                        drawArc(
                            color = Color.White.copy(alpha = 0.14f),
                            startAngle = -90f,
                            sweepAngle = 360f,
                            useCenter = false,
                            style = stroke
                        )
                        drawArc(
                            brush = Brush.sweepGradient(listOf(warmAmber, gold, coolCyan, warmAmber)),
                            startAngle = -90f,
                            sweepAngle = sweep.coerceAtLeast(12f),
                            useCenter = false,
                            style = stroke
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "${displayPct}%",
                            color = gold,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "夜景 ART",
                            color = Color.White.copy(alpha = 0.80f),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            else -> Unit
        }

        // 底部居中阶段进度胶囊
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 26.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.66f))
                .border(0.8.dp, gold.copy(alpha = 0.45f), CircleShape)
                .padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(gold)
            )
            Text(
                text = stageLabel.ifBlank { mode.label },
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "${displayPct}%",
                color = gold,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

/**
 * 根层级“成片阻尼弹簧飞入相册缩略图”覆层（330ms）。
 * 放置在相机页面最顶层 Box 中，根据 [viewfinderBounds] → [thumbBounds] 精准插值位移、尺寸与圆角。
 */
@Composable
fun SaveFlyToThumbOverlay(
    controller: CaptureFxController,
    viewfinderBounds: Rect?,
    thumbBounds: Rect?,
    modifier: Modifier = Modifier
) {
    val bmp = controller.flyBitmap
    if (controller.phase != CaptureFxPhase.FLY_TO_THUMB ||
        bmp == null || bmp.isRecycled ||
        viewfinderBounds == null || thumbBounds == null ||
        viewfinderBounds.width <= 1f || thumbBounds.width <= 1f
    ) return

    val progress = remember { Animatable(0f) }
    LaunchedEffect(bmp) {
        progress.snapTo(0f)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = controller.config.flyDurationMs.toInt(),
                easing = FastOutSlowInEasing
            )
        )
    }

    val t = progress.value
    val density = LocalDensity.current
    val curLeft = viewfinderBounds.left + (thumbBounds.left - viewfinderBounds.left) * t
    val curTop = viewfinderBounds.top + (thumbBounds.top - viewfinderBounds.top) * t
    val curW = viewfinderBounds.width + (thumbBounds.width - viewfinderBounds.width) * t
    val curH = viewfinderBounds.height + (thumbBounds.height - viewfinderBounds.height) * t
    val cornerDp = with(density) {
        val startR = 24.dp.toPx()
        val endR = (min(thumbBounds.width, thumbBounds.height) * 0.5f)
        (startR + (endR - startR) * t).toDp()
    }
    val imgBitmap = remember(bmp) { bmp.asImageBitmap() }

    Box(modifier = modifier.fillMaxSize()) {
        Image(
            bitmap = imgBitmap,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .offset { IntOffset(curLeft.roundToInt(), curTop.roundToInt()) }
                .size(
                    width = with(density) { curW.toDp() },
                    height = with(density) { curH.toDp() }
                )
                .clip(RoundedCornerShape(cornerDp))
                .border(1.2.dp, Color.White.copy(alpha = 0.55f * (1f - t * 0.4f)), RoundedCornerShape(cornerDp))
                .alpha((1f - t * 0.25f).coerceIn(0f, 1f))
        )
    }
}

// ==================== Apple / Pixel 风格夜景 & 多帧 HDR 实时取景 HUD ====================

/** 夜景 / HDR 多帧采集期实时状态（保持活体取景不冻结，方便稳手构图与提前出片） */
data class LiveBracketCaptureState(
    val active: Boolean = false,
    val mode: CaptureEngineMode = CaptureEngineMode.NIGHT_ART,
    val profileLabel: String = "",
    val totalFrames: Int = 0,
    val capturedFrames: Int = 0,
    val remainingSeconds: Float = 0f,
    val totalSeconds: Float = 0f,
    val progress: Float = 0f,
    val currentRoleLabel: String = "",
    val shakeShortened: Boolean = false,
    val canStopEarly: Boolean = false
)

/** 采集完成恢复取景后，后台继续线性融合 + 局部色调映射的非阻塞进度胶囊状态 */
data class BackgroundFusionState(
    val active: Boolean = false,
    val label: String = "",
    val progress: Int = 0
)

/**
 * 夜景 ART / 多帧 HDR+ 实时取景覆层：
 *  1. 拍前预告胶囊：显示预计拍摄秒数 / 帧数 / 稳定度，夜景支持一键切换「自动 / 延长」；
 *  2. 采集中活体 HUD：Apple 风格双十字稳手瞄准器（绿=稳定、琥珀=微漂、红=抖动）+ 环形倒计时 + 曝光分层提示；
 *  3. 后台融合胶囊：采集完成即刻释放取景，后台不阻塞融合并实时汇报进度。
 */
@Composable
fun NightAndHdrLiveOverlay(
    engineMode: CaptureEngineMode,
    stability: StabilitySnapshot,
    nightDurationMode: NightDurationMode,
    previewNightSeconds: Float,
    previewNightProfile: String,
    hwHdrExtensionActive: Boolean = false,
    hwNightExtensionActive: Boolean = false,
    ultraHdrActive: Boolean = false,
    rawDualCaptureActive: Boolean = false,
    liveCapture: LiveBracketCaptureState,
    backgroundFusion: BackgroundFusionState,
    onToggleNightDuration: () -> Unit,
    modifier: Modifier = Modifier
) {
    val gold = Color(0xFFFFD60A)
    val warmAmber = Color(0xFFFF9F43)
    val coolCyan = Color(0xFF64D2FF)
    val emerald = Color(0xFF34D399)
    val coral = Color(0xFFFF6B6B)

    Box(modifier = modifier.fillMaxSize()) {
        // 1. 采集中：活体稳手双十字线 + 顶部倒计时与曝光角色胶囊
        if (liveCapture.active) {
            val driftMag = hypot(stability.driftX, stability.driftY)
            val aligned = driftMag < 0.24f && stability.level != StabilityLevel.SHAKY
            val crossColor = when {
                stability.level == StabilityLevel.SHAKY -> coral
                aligned -> emerald
                else -> gold
            }
            val smoothDx by animateFloatAsState(stability.driftX, tween(70), label = "nightDriftX")
            val smoothDy by animateFloatAsState(stability.driftY, tween(70), label = "nightDriftY")

            // 居中 Apple 风格稳定辅助双十字线（固定白十字 + 随陀螺仪漂移的彩色十字）
            Canvas(Modifier.fillMaxSize()) {
                val cx = size.width * 0.5f
                val cy = size.height * 0.5f
                val arm = 15.dp.toPx()
                val gap = 4.dp.toPx()
                val maxShift = 28.dp.toPx()
                val strokeBase = 1.6.dp.toPx()
                val strokeLive = 2.1.dp.toPx()

                // 固定目标白十字
                val baseColor = Color.White.copy(alpha = 0.72f)
                drawLine(baseColor, Offset(cx - arm, cy), Offset(cx - gap, cy), strokeBase)
                drawLine(baseColor, Offset(cx + gap, cy), Offset(cx + arm, cy), strokeBase)
                drawLine(baseColor, Offset(cx, cy - arm), Offset(cx, cy - gap), strokeBase)
                drawLine(baseColor, Offset(cx, cy + gap), Offset(cx, cy + arm), strokeBase)
                drawCircle(
                    color = baseColor.copy(alpha = 0.35f),
                    radius = 22.dp.toPx(),
                    center = Offset(cx, cy),
                    style = Stroke(width = 1.dp.toPx())
                )

                // 实时漂移十字
                val lx = cx + smoothDx * maxShift
                val ly = cy + smoothDy * maxShift
                drawLine(crossColor, Offset(lx - arm * 0.88f, ly), Offset(lx - gap, ly), strokeLive)
                drawLine(crossColor, Offset(lx + gap, ly), Offset(lx + arm * 0.88f, ly), strokeLive)
                drawLine(crossColor, Offset(lx, ly - arm * 0.88f), Offset(lx, ly - gap), strokeLive)
                drawLine(crossColor, Offset(lx, ly + gap), Offset(lx, ly + arm * 0.88f), strokeLive)
                drawCircle(crossColor, radius = 2.4.dp.toPx(), center = Offset(lx, ly))
            }

            // 顶部倒计时环形胶囊
            val sweep by animateFloatAsState(
                targetValue = (liveCapture.progress.coerceIn(0f, 1f) * 360f),
                animationSpec = tween(120),
                label = "liveBracketSweep"
            )
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.68f))
                        .border(0.9.dp, gold.copy(alpha = 0.52f), CircleShape)
                        .padding(horizontal = 13.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxSize()) {
                            val stroke = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
                            drawArc(
                                color = Color.White.copy(alpha = 0.18f),
                                startAngle = -90f,
                                sweepAngle = 360f,
                                useCenter = false,
                                style = stroke
                            )
                            drawArc(
                                brush = Brush.sweepGradient(listOf(warmAmber, gold, coolCyan, warmAmber)),
                                startAngle = -90f,
                                sweepAngle = sweep.coerceAtLeast(18f),
                                useCenter = false,
                                style = stroke
                            )
                        }
                    }
                    val remText = String.format(java.util.Locale.US, "%.1fs", liveCapture.remainingSeconds.coerceAtLeast(0f))
                    Text(
                        text = if (liveCapture.mode == CaptureEngineMode.NIGHT_ART) "夜景 $remText" else "HDR $remText",
                        color = gold,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${liveCapture.currentRoleLabel} ${liveCapture.capturedFrames}/${liveCapture.totalFrames}",
                        color = Color.White.copy(alpha = 0.90f),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                // 实时稳定度/抖动降速提示
                val stabilityMsg = when {
                    liveCapture.shakeShortened -> "检测到抖动 · 已自动缩短单帧曝光"
                    stability.level == StabilityLevel.TRIPOD -> "三脚架静置 · 长曝光子积累中"
                    aligned -> "十字已对齐 · 请保持稳定"
                    else -> "轻移手机使双十字重合"
                }
                Text(
                    text = stabilityMsg,
                    color = if (liveCapture.shakeShortened) coral else if (aligned) emerald else Color.White.copy(alpha = 0.88f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.56f))
                        .padding(horizontal = 11.dp, vertical = 4.dp)
                )
            }

            // 底部提前结束提示（至少采集 2 帧后出现）
            if (liveCapture.canStopEarly && liveCapture.mode == CaptureEngineMode.NIGHT_ART) {
                Text(
                    text = "再点快门可提前结束并用已采帧出片",
                    color = Color.White.copy(alpha = 0.86f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 18.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.58f))
                        .border(0.7.dp, Color.White.copy(alpha = 0.18f), CircleShape)
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }
            return@Box
        }

        // 2. 采集完毕已恢复取景，后台仍在线性融合时的非阻塞进度胶囊
        AnimatedVisibility(
            visible = backgroundFusion.active,
            enter = fadeIn(tween(140)),
            exit = fadeOut(tween(220)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 12.dp)
        ) {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.66f))
                    .border(0.8.dp, coolCyan.copy(alpha = 0.50f), CircleShape)
                    .padding(horizontal = 13.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Box(
                    Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(coolCyan)
                )
                Text(
                    text = backgroundFusion.label.ifBlank { "后台融合中…" },
                    color = Color.White,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "${backgroundFusion.progress.coerceIn(0, 100)}%",
                    color = coolCyan,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // 3. 拍前预告胶囊（夜景显示 3s 本地 / 10s 端云档位切换；HDR 显示生效状态）
        if (!backgroundFusion.active && (engineMode == CaptureEngineMode.NIGHT_ART || engineMode == CaptureEngineMode.HDR)) {
            val stableDot = when (stability.level) {
                StabilityLevel.TRIPOD, StabilityLevel.STEADY -> emerald
                StabilityLevel.HANDHELD -> gold
                StabilityLevel.SHAKY -> coral
            }
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 12.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.56f))
                    .border(
                        0.8.dp,
                        if (engineMode == CaptureEngineMode.NIGHT_ART) gold.copy(alpha = 0.45f)
                        else coolCyan.copy(alpha = 0.45f),
                        CircleShape
                    )
                    .padding(start = 11.dp, end = if (engineMode == CaptureEngineMode.NIGHT_ART) 5.dp else 11.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Box(
                    Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(stableDot)
                )
                if (engineMode == CaptureEngineMode.NIGHT_ART) {
                    val pathTag = if (nightDurationMode == NightDurationMode.CLOUD_10S) "端云精修" else "全程本地"
                    val nightLabel = when {
                        nightDurationMode == NightDurationMode.LOCAL_3S && hwNightExtensionActive ->
                            "夜景 3s · 硬件夜视"
                        rawDualCaptureActive ->
                            "$previewNightProfile · $pathTag · ${stability.level.shortLabel}"
                        else -> {
                            val secStr = String.format(java.util.Locale.US, "%.1fs", previewNightSeconds.coerceIn(0.8f, 15f))
                            "$previewNightProfile · $pathTag · 约 $secStr"
                        }
                    }
                    Text(
                        text = nightLabel,
                        color = Color.White.copy(alpha = 0.92f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(
                                if (nightDurationMode == NightDurationMode.CLOUD_10S) gold.copy(alpha = 0.28f)
                                else Color.White.copy(alpha = 0.14f)
                            )
                            .border(
                                0.7.dp,
                                if (nightDurationMode == NightDurationMode.CLOUD_10S) gold else Color.White.copy(alpha = 0.25f),
                                CircleShape
                            )
                            .clickable(onClick = onToggleNightDuration)
                            .padding(horizontal = 9.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = nightDurationMode.label,
                            color = if (nightDurationMode == NightDurationMode.CLOUD_10S) gold else Color.White,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                } else {
                    Text(
                        text = when {
                            ultraHdrActive -> "Ultra HDR · 10-bit 硬件直出"
                            hwHdrExtensionActive -> "HDR · 硬件瞬时直出"
                            rawDualCaptureActive -> "HDR · 16-bit RAW 宽容度"
                            else -> "HDR · 瞬时宽容度增强"
                        },
                        color = Color.White.copy(alpha = 0.92f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}
