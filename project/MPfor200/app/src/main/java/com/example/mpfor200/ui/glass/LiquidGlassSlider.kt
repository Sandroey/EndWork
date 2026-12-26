package com.example.mpfor200.ui.glass

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.example.mpfor200.ui.haptics.AppHaptics
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.TouchTarget
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.catalog.utils.DampedDragAnimation
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 液态玻璃调色滑块（交互与光学逻辑参考 Liquid Glass UI Slider，折射复用本项目 Kyant Backdrop）。
 *
 * 特点：
 *  - **静止态**：紧凑纯白磨砂药丸（28dp × 18dp）停靠在细圆角轨道上；
 *  - **按压/拖动**：点击轨道任意处即可跟手跳转，药丸立刻膨胀为宽幅清澈折射透镜（约 1.62× 宽 × 1.72× 高）
 *    并随拖速弹性拉伸，实时将下方彩色进度填充与刻度弯折折射进透明水滴中；
 *  - **双向零点磁吸**：当区间跨越 0（如 `-1f..1f` 或 `-100f..100f`）时，进度条从中央向两侧生长，
 *    划过 0 点触发轻快 `CLOCK_TICK` 震动与轻微磁吸；双击快速归零/复位。
 */
@Composable
fun LiquidGlassSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    resetValue: Float = if (valueRange.start < 0f && valueRange.endInclusive > 0f) 0f else valueRange.start,
    activeColor: Color = AppColor.accent,
    trackColor: Color = if (AppColor.isDark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.10f),
    surfaceColor: Color = AppColor.backgroundElevated,
    showTicks: Boolean = false,
    lensScale: Float = 1f,
    height: Dp = 44.dp,
    enabled: Boolean = true,
    accessibilityLabel: String? = null
) {
    val density = LocalDensity.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()

    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(1e-5f)
    val bipolar = valueRange.start < 0f && valueRange.endInclusive > 0f
    val zeroFraction = ((0f - valueRange.start) / span).coerceIn(0f, 1f)
    val normalizedValue = ((value - valueRange.start) / span).coerceIn(0f, 1f)

    val latestOnChange by rememberUpdatedState(onValueChange)
    val latestEnabled by rememberUpdatedState(enabled)
    val latestValue by rememberUpdatedState(value)
    val latestValueRange by rememberUpdatedState(valueRange)
    val latestResetValue by rememberUpdatedState(resetValue)

    val capsuleShape = remember { RoundedCornerShape(percent = 50) }
    val trackBackdrop = rememberLayerBackdrop()

    var dragging by remember { mutableStateOf(false) }
    var lastTapTimeMs by remember { mutableLongStateOf(0L) }

    val dragAnim = remember(scope) {
        DampedDragAnimation(
            animationScope = scope,
            initialValue = normalizedValue,
            valueRange = 0f..1f,
            visibilityThreshold = 0.001f,
            initialScale = 1f,
            pressedScale = 1f,
            onDragStarted = {},
            onDragStopped = {},
            onDrag = { _, _ -> }
        )
    }

    LaunchedEffect(normalizedValue, dragging) {
        if (!dragging && abs(dragAnim.targetValue - normalizedValue) > 0.002f) {
            dragAnim.updateValue(normalizedValue)
        }
    }

    val baseKnobW = 28.dp * lensScale.coerceIn(0.7f, 1.15f)
    val baseKnobH = 18.dp * lensScale.coerceIn(0.7f, 1.15f)
    val trackH = 6.dp
    val baseKnobWPx = with(density) { baseKnobW.toPx() }
    val baseKnobHPx = with(density) { baseKnobH.toPx() }
    val trackHPx = with(density) { trackH.toPx() }
    val sidePadPx = baseKnobWPx * 0.55f
    val tickColor = AppColor.textMuted

    fun setValueFromAction(requested: Float): Boolean {
        val target = glassSliderAction(
            latestValue, requested, latestValueRange, latestEnabled, dragging
        ) ?: return false
        AppHaptics.detent(view)
        latestOnChange(target)
        return true
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(height.coerceAtLeast(TouchTarget.minDp))
            .graphicsLayer { alpha = if (enabled) 1f else 0.42f }
            .semantics(mergeDescendants = true) {
                accessibilityLabel?.let { contentDescription = it }
                progressBarRangeInfo = ProgressBarRangeInfo(
                    current = value.coerceIn(valueRange.start, valueRange.endInclusive),
                    range = valueRange
                )
                if (enabled) setProgress { setValueFromAction(it) } else disabled()
            }
            .onKeyEvent {
                if (it.type != KeyEventType.KeyUp) false else when (it.key) {
                    Key.DirectionLeft, Key.DirectionDown ->
                        setValueFromAction(latestValue - (latestValueRange.endInclusive - latestValueRange.start) / 20f)
                    Key.DirectionRight, Key.DirectionUp ->
                        setValueFromAction(latestValue + (latestValueRange.endInclusive - latestValueRange.start) / 20f)
                    else -> false
                }
            }
            .focusable(enabled)
    ) {
        val totalW = constraints.maxWidth.toFloat().coerceAtLeast(baseKnobWPx + 2f)
        val usableW = (totalW - sidePadPx * 2f).coerceAtLeast(1f)
        val fraction = dragAnim.value.coerceIn(0f, 1f)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(usableW, sidePadPx, bipolar, zeroFraction) {
                    val touchSlop = viewConfiguration.touchSlop * 0.45f
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (!latestEnabled) return@awaitEachGesture
                        down.consume()

                        val nowMs = System.currentTimeMillis()
                        val isDoubleTap = (nowMs - lastTapTimeMs) < 280L
                        lastTapTimeMs = nowMs

                        if (isDoubleTap) {
                            val rSpan = (latestValueRange.endInclusive - latestValueRange.start).coerceAtLeast(1e-5f)
                            val resetFrac = ((latestResetValue - latestValueRange.start) / rSpan).coerceIn(0f, 1f)
                            AppHaptics.detent(view)
                            dragAnim.animateToValue(resetFrac)
                            latestOnChange(latestResetValue)
                            // 等待抬手避免连带触发拖动
                            while (true) {
                                val ev = awaitPointerEvent(PointerEventPass.Main)
                                val ch = ev.changes.firstOrNull { it.id == down.id }
                                if (ch == null || !ch.pressed) break
                                ch.consume()
                            }
                            return@awaitEachGesture
                        }

                        dragging = true
                        dragAnim.press()
                        AppHaptics.lightTap(view)

                        var lastTickBucket = (fraction / 0.026f).toInt()

                        fun emitFromX(x: Float, prevSide: Int, allowMicroTick: Boolean): Int {
                            var f = ((x - sidePadPx) / usableW).coerceIn(0f, 1f)
                            var curSide = prevSide
                            var hitZero = false
                            if (bipolar) {
                                // 0 点柔和磁吸（±2% 吸附到 0）
                                if (abs(f - zeroFraction) < 0.02f) {
                                    f = zeroFraction
                                }
                                curSide = when {
                                    f > zeroFraction + 0.005f -> 1
                                    f < zeroFraction - 0.005f -> -1
                                    else -> 0
                                }
                                if (curSide == 0 && prevSide != 0) {
                                    hitZero = true
                                    AppHaptics.detent(view)
                                }
                            }
                            val bucket = (f / 0.026f).toInt()
                            if (allowMicroTick && !hitZero && bucket != lastTickBucket) {
                                lastTickBucket = bucket
                                AppHaptics.microTick(view, intensity = 0.24f, minIntervalMs = 20L)
                            } else if (!allowMicroTick) {
                                lastTickBucket = bucket
                            }
                            dragAnim.updateValue(f)
                            val mapped = latestValueRange.start +
                                f * (latestValueRange.endInclusive - latestValueRange.start)
                            if (latestEnabled) latestOnChange(mapped)
                            return curSide
                        }

                        var side = emitFromX(down.position.x, if (fraction > zeroFraction) 1 else -1, allowMicroTick = false)
                        var moved = false

                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Main)
                            val change = event.changes.firstOrNull { it.id == down.id }
                                ?: event.changes.firstOrNull()
                            if (!latestEnabled) break
                            if (change == null || !change.pressed) {
                                change?.consume()
                                break
                            }
                            if (!moved && abs(change.position.x - down.position.x) > touchSlop) {
                                moved = true
                            }
                            change.consume()
                            side = emitFromX(change.position.x, side, allowMicroTick = true)
                        }

                        dragging = false
                        dragAnim.release()
                    }
                }
        ) {
            // 1. 轨道 + 彩色进度条 + 可选刻度（录进 trackBackdrop 供上方透明透镜滑块实时弯折折射）
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .layerBackdrop(trackBackdrop)
            ) {
                val cy = size.height / 2f
                val left = sidePadPx
                val right = size.width - sidePadPx
                val trackW = (right - left).coerceAtLeast(1f)
                val r = trackHPx / 2f

                // 可选精密标尺刻度（编辑页用）
                if (showTicks) {
                    val tickCount = 24
                    for (i in 0..tickCount) {
                        val tx = left + trackW * (i.toFloat() / tickCount)
                        val isMajor = i == tickCount / 2 || i % 6 == 0
                        val th = if (isMajor) 7.dp.toPx() else 3.5.dp.toPx()
                        drawLine(
                            color = tickColor.copy(alpha = if (isMajor) 0.45f else 0.22f),
                            start = Offset(tx, cy - th),
                            end = Offset(tx, cy + th),
                            strokeWidth = if (isMajor) 1.3.dp.toPx() else 0.9.dp.toPx()
                        )
                    }
                }

                // 底层轨道
                drawRoundRect(
                    color = trackColor,
                    topLeft = Offset(left, cy - r),
                    size = Size(trackW, trackHPx),
                    cornerRadius = CornerRadius(r, r)
                )

                // 进度填充（双向从 0 点向两侧生长，单向从左端生长）
                val thumbX = left + trackW * fraction
                val fillStart = if (bipolar) minOf(left + trackW * zeroFraction, thumbX) else left
                val fillEnd = if (bipolar) maxOf(left + trackW * zeroFraction, thumbX) else thumbX
                val fillW = (fillEnd - fillStart).coerceAtLeast(0f)
                if (fillW > 0.5f) {
                    drawRoundRect(
                        color = activeColor,
                        topLeft = Offset(fillStart, cy - r),
                        size = Size(fillW, trackHPx),
                        cornerRadius = CornerRadius(r, r)
                    )
                }

                // 双向中心零点小锚点
                if (bipolar && !showTicks) {
                    val zx = left + trackW * zeroFraction
                    drawCircle(
                        color = tickColor.copy(alpha = 0.55f),
                        radius = 2.dp.toPx(),
                        center = Offset(zx, cy)
                    )
                }
            }

            // 2. 液态玻璃滑块透镜：常态紧凑白胶囊；按下/拖动膨胀为高通透折射透镜并随速度弹性变形
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .graphicsLayer {
                        val centerX = sidePadPx + fraction * usableW
                        translationX = centerX - size.width / 2f
                    }
                    .layout { measurable, _ ->
                        val press = dragAnim.pressProgress.coerceIn(0f, 1.3f)
                        val sway = abs(dragAnim.velocity).coerceIn(0f, 1f)
                        val w = (baseKnobWPx * (1f + 0.64f * press + 0.14f * sway)).roundToInt()
                        val h = (baseKnobHPx * (1f + 0.72f * press - 0.08f * sway)).roundToInt()
                        val placeable = measurable.measure(Constraints.fixed(w, h))
                        layout(w, h) { placeable.place(0, 0) }
                    }
                    .drawBackdrop(
                        backdrop = trackBackdrop,
                        shape = { capsuleShape },
                        effects = {
                            val press = dragAnim.pressProgress.coerceIn(0f, 1f)
                            if (press > 0.01f) {
                                vibrancy()
                                lens(
                                    refractionHeight = (11f + 5f * press).dp.toPx() * press,
                                    refractionAmount = (12f + 6f * press).dp.toPx() * press,
                                    chromaticAberration = true,
                                    magnification = 1f - 0.16f * press
                                )
                            }
                        },
                        highlight = {
                            val press = dragAnim.pressProgress.coerceIn(0f, 1f)
                            Highlight.Default.copy(
                                width = (0.6f + 0.45f * press).dp,
                                alpha = 0.34f + 0.46f * press
                            )
                        },
                        shadow = {
                            val press = dragAnim.pressProgress.coerceIn(0f, 1f)
                            Shadow(
                                radius = (4f + 7f * press).dp,
                                offset = DpOffset(0.dp, (1.2f + 2.5f * press).dp),
                                color = Color.Black.copy(alpha = 0.16f),
                                alpha = 0.28f + 0.56f * press
                            )
                        },
                        innerShadow = {
                            val press = dragAnim.pressProgress.coerceIn(0f, 1f)
                            InnerShadow(
                                radius = 5.dp * press,
                                offset = DpOffset(0.dp, 0.dp),
                                alpha = 0.45f * press
                            )
                        },
                        onDrawBackdrop = { drawTrack ->
                            val pad = 20.dp.toPx()
                            drawRect(
                                color = surfaceColor,
                                topLeft = Offset(-pad, -pad),
                                size = Size(size.width + pad * 2f, size.height + pad * 2f)
                            )
                            drawTrack()
                        },
                        onDrawSurface = {
                            val press = dragAnim.pressProgress.coerceIn(0f, 1f)
                            val whiteAlpha = (1f - 0.90f * press).coerceIn(0.06f, 1f)
                            drawRect(Color.White.copy(alpha = whiteAlpha))
                            if (press > 0.01f) {
                                drawRect(
                                    Brush.verticalGradient(
                                        0f to Color.White.copy(alpha = 0.24f * press),
                                        0.55f to Color.Transparent
                                    )
                                )
                            }
                        }
                    )
            )
        }
    }
}
