package com.example.mpfor200.ui.glass

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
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
 * 液态玻璃切换开关（交互逻辑参考 Liquid Glass UI Switch，药丸与折射实现复用本项目 Kyant Backdrop 引擎）。
 *
 * 交互与动效：
 *  - **点击切换**：按下瞬间白色药丸鼓起并化为通透折射透镜，带阻尼弹簧越程滑向另一端，落位后收起回白色药丸；
 *  - **按住拖动**：指尖沿轨道拖动药丸，轨道底色随进度实时过渡，透镜边缘实时折射轨道边界与色散，
 *    跨过中点触发轻快震动，松手按位置/速度惯性吸附落位。
 */
@Composable
fun LiquidGlassSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    checkedTrackColor: Color = AppColor.accent,
    uncheckedTrackColor: Color = if (AppColor.isDark) {
        Color(0xFF393B42)
    } else {
        Color(0xFFD9DDE4)
    },
    surfaceColor: Color = AppColor.backgroundElevated,
    trackWidth: Dp = 60.dp,
    trackHeight: Dp = 28.dp,
    accessibilityLabel: String? = null
) {
    val density = LocalDensity.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val latestChecked by rememberUpdatedState(checked)
    val latestOnChange by rememberUpdatedState(onCheckedChange)
    val latestEnabled by rememberUpdatedState(enabled)

    val capsuleShape = remember { RoundedCornerShape(percent = 50) }
    val trackBackdrop = rememberLayerBackdrop()

    val inset = 2.dp
    val baseKnobW = trackWidth * 0.58f // ~35.9dp on 62dp track
    val baseKnobH = trackHeight - inset * 2 // 24dp on 28dp track
    val insetPx = with(density) { inset.toPx() }
    val baseKnobWPx = with(density) { baseKnobW.toPx() }
    val baseKnobHPx = with(density) { baseKnobH.toPx() }
    val travelPx = with(density) { (trackWidth - baseKnobW - inset * 2).toPx().coerceAtLeast(1f) }
    // 对标底部导航条（pressOverhang = 12dp）：按下/拖动时药丸大幅鼓出轨道上下沿，形成饱满的悬浮透镜
    val overhangPx = with(density) { 10.5.dp.toPx() }

    var isPointerDown by remember { mutableStateOf(false) }

    val dragAnim = remember(scope) {
        DampedDragAnimation(
            animationScope = scope,
            initialValue = if (checked) 1f else 0f,
            valueRange = 0f..1f,
            visibilityThreshold = 0.002f,
            initialScale = 1f,
            pressedScale = 1f,
            onDragStarted = {},
            onDragStopped = {},
            onDrag = { _, _ -> }
        )
    }

    // 外部状态变化时同步动画（不与手势打架）
    LaunchedEffect(checked) {
        val target = if (checked) 1f else 0f
        if (!isPointerDown && abs(dragAnim.targetValue - target) > 0.01f) {
            dragAnim.animateToValue(target)
        }
    }

    val fraction = dragAnim.value.coerceIn(0f, 1f)
    val trackColor = lerp(uncheckedTrackColor, checkedTrackColor, fraction)
    val dimAlpha = if (enabled) 1f else 0.42f

    fun toggleFromAction(): Boolean {
        val next = glassSwitchAction(latestChecked, latestEnabled, isPointerDown) ?: return false
        AppHaptics.toggle(view, next)
        latestOnChange(next)
        return true
    }

    Box(
        modifier = modifier
            .size(
                width = trackWidth.coerceAtLeast(TouchTarget.minDp),
                height = trackHeight.coerceAtLeast(TouchTarget.minDp)
            )
            .graphicsLayer { alpha = dimAlpha }
            .semantics(mergeDescendants = true) {
                role = Role.Switch
                toggleableState = if (checked) ToggleableState.On else ToggleableState.Off
                accessibilityLabel?.let { contentDescription = it }
                if (enabled) onClick { toggleFromAction() } else disabled()
            }
            .onKeyEvent {
                if (it.type == KeyEventType.KeyUp &&
                    (it.key == Key.Enter || it.key == Key.Spacebar || it.key == Key.DirectionCenter)
                ) toggleFromAction() else false
            }
            .focusable(enabled)
            .pointerInput(travelPx) {
                val touchSlop = viewConfiguration.touchSlop * 0.55f
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (!latestEnabled) return@awaitEachGesture

                    isPointerDown = true
                    dragAnim.press()
                    AppHaptics.lightTap(view)
                    down.consume()

                    val startX = down.position.x
                    val startValue = if (latestChecked) 1f else 0f
                    var dragging = false
                    var lastHalfSide = startValue >= 0.5f
                    var lastDragStep = (startValue * 6f).toInt()
                    var lastDeltaX = 0f
                    var cancelled = false

                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val change = event.changes.firstOrNull { it.id == down.id }
                            ?: event.changes.firstOrNull()
                        if (change == null || !latestEnabled) {
                            cancelled = true
                            break
                        }
                        if (!change.pressed) {
                            change.consume()
                            break
                        }
                        val delta = change.positionChange()
                        val totalDx = change.position.x - startX
                        if (!dragging && abs(totalDx) > touchSlop) {
                            dragging = true
                        }
                        if (dragging && delta.x != 0f) {
                            change.consume()
                            lastDeltaX = delta.x
                            val nextVal = (startValue + totalDx / travelPx).coerceIn(0f, 1f)
                            dragAnim.updateValue(nextVal)
                            val nowHalfSide = nextVal >= 0.5f
                            val dragStep = (nextVal * 6f).toInt()
                            if (nowHalfSide != lastHalfSide) {
                                lastHalfSide = nowHalfSide
                                lastDragStep = dragStep
                                AppHaptics.detent(view)
                            } else if (dragStep != lastDragStep) {
                                lastDragStep = dragStep
                                AppHaptics.microTick(view, intensity = 0.22f, minIntervalMs = 24L)
                            }
                        }
                    }

                    isPointerDown = false
                    if (cancelled || !latestEnabled) {
                        dragAnim.settleAndRelease(if (latestChecked) 1f else 0f)
                    } else if (dragging) {
                        val currentTarget = dragAnim.targetValue
                        val resolved = when {
                            lastDeltaX > 6f -> true
                            lastDeltaX < -6f -> false
                            else -> currentTarget >= 0.5f
                        }
                        dragAnim.settleAndRelease(if (resolved) 1f else 0f)
                        if (resolved != latestChecked) {
                            AppHaptics.toggle(view, resolved)
                            latestOnChange(resolved)
                        }
                    } else {
                        val next = !latestChecked
                        AppHaptics.toggle(view, next)
                        dragAnim.settleAndRelease(if (next) 1f else 0f)
                        latestOnChange(next)
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Box(Modifier.size(width = trackWidth, height = trackHeight)) {
            // 1. 轨道层：录进 trackBackdrop，供上方液态玻璃药丸实时采样折射；
            // 按压时轻微向内收窄（与底部导航条一致），反衬鼓起的大玻璃透镜
            Box(
                Modifier
                    .fillMaxSize()
                    .layerBackdrop(trackBackdrop)
                    .graphicsLayer {
                        val p = dragAnim.pressProgress.coerceIn(0f, 1f)
                        scaleX = 1f - 0.02f * p
                        scaleY = 1f - 0.08f * p
                    }
                    .clip(capsuleShape)
                    .background(trackColor)
            )

            // 2. 液态玻璃药丸：常态为实白胶囊；按下/滑动时大幅对称鼓起并转为通透折射透镜
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .graphicsLayer {
                        val progressVal = dragAnim.value.coerceIn(0f, 1f)
                        // 减掉 (实际宽 - 常态宽)/2：按压鼓起时围绕当前中心向两侧对称膨胀
                        translationX = insetPx + progressVal * travelPx - (size.width - baseKnobWPx) / 2f
                    }
                    .layout { measurable, _ ->
                        val press = dragAnim.pressProgress.coerceIn(0f, 1.35f)
                        val sway = abs(dragAnim.velocity).coerceIn(0f, 1f)
                        // 与导航条药丸同量级的鼓包比例：横向放大 ~1.62x，纵向鼓出轨道上下各 ~8.5dp（总高 ~45dp）
                        val w = (baseKnobWPx * (1f + 0.62f * press + 0.12f * sway)).roundToInt()
                        val h = (baseKnobHPx + 2f * overhangPx * press + baseKnobHPx * 0.05f * sway).roundToInt()
                        val placeable = measurable.measure(Constraints.fixed(w, h))
                        layout(w, h) { placeable.place(0, 0) }
                    }
                    .drawBackdrop(
                        backdrop = trackBackdrop,
                        shape = { capsuleShape },
                        effects = {
                            val progress = dragAnim.pressProgress.coerceIn(0f, 1f)
                            if (progress > 0.01f) {
                                vibrancy()
                                lens(
                                    refractionHeight = (14f + 6f * progress).dp.toPx() * progress,
                                    refractionAmount = (14f + 7f * progress).dp.toPx() * progress,
                                    chromaticAberration = true,
                                    magnification = 1f - 0.18f * progress
                                )
                            }
                        },
                        highlight = {
                            val progress = dragAnim.pressProgress.coerceIn(0f, 1f)
                            Highlight.Default.copy(
                                width = (0.6f + 0.45f * progress).dp,
                                alpha = 0.28f + 0.40f * progress
                            )
                        },
                        shadow = {
                            val progress = dragAnim.pressProgress.coerceIn(0f, 1f)
                            Shadow(
                                radius = (4f + 10f * progress).dp,
                                offset = DpOffset(0.dp, (1.2f + 3.2f * progress).dp),
                                color = Color.Black.copy(alpha = 0.14f),
                                alpha = 0.22f + 0.66f * progress
                            )
                        },
                        innerShadow = {
                            val progress = dragAnim.pressProgress.coerceIn(0f, 1f)
                            InnerShadow(
                                radius = 6.dp * progress,
                                offset = DpOffset(0.dp, 0.dp),
                                alpha = 0.48f * progress
                            )
                        },
                        onDrawBackdrop = { drawTrack ->
                            val pad = 24.dp.toPx()
                            // 先铺卡片底色，确保大药丸鼓出轨道上下沿时折射到真实背景而非透明黑
                            drawRect(
                                color = surfaceColor,
                                topLeft = Offset(-pad, -pad),
                                size = Size(size.width + pad * 2f, size.height + pad * 2f)
                            )
                            drawTrack()
                        },
                        onDrawSurface = {
                            val progress = dragAnim.pressProgress.coerceIn(0f, 1f)
                            // 常态为高纯度白色药丸；按下/滑动时退成通透大玻璃，让轨道边界在镜内清晰折射
                            val whiteAlpha = (1f - 0.92f * progress).coerceIn(0.06f, 1f)
                            drawRect(Color.White.copy(alpha = whiteAlpha))
                            if (progress > 0.01f) {
                                drawRect(
                                    Brush.verticalGradient(
                                        0f to Color.White.copy(alpha = 0.22f * progress),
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
