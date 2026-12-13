package com.example.mpfor200.ui.glass

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.mpfor200.ui.theme.AppColor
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
 * 液态玻璃滑动确认条（交互与视觉逻辑参考 Liquid Glass UI Slide to Confirm，折射复用本项目 Kyant Backdrop）。
 *
 * 交互流程：
 *  - **静止态**：左侧停靠纯白磨砂玻璃滑块，轨道文字带周期性微光扫过（shimmer）；
 *  - **拖动中**：滑块膨胀为通透液态玻璃透镜，实时折射划过的扫光提示文案与拖尾渐变填充，并随拖速轻微拉伸；
 *  - **自动确认 / 阈值判定**：拖到尽头（>= 96%）自动立刻确认无需松手；松手时超过阈值（默认 82%）或
 *    过半快速甩滑（>= 50% 且速度 >= 0.6 px/ms）同样确认；否则弹性回弹归零并收回填充。
 */
@Composable
fun LiquidGlassSlideToConfirm(
    label: String,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    confirmedLabel: String = "已确认",
    accentColor: Color = AppColor.danger,
    surfaceColor: Color = AppColor.backgroundElevated,
    trackHeight: Dp = 56.dp,
    threshold: Float = 0.82f,
    enabled: Boolean = true,
    dark: Boolean = AppColor.isDark
) {
    val density = LocalDensity.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val latestOnConfirm by rememberUpdatedState(onConfirm)
    val latestEnabled by rememberUpdatedState(enabled)

    val capsuleShape = remember { RoundedCornerShape(percent = 50) }
    val trackBackdrop = rememberLayerBackdrop()

    var confirmed by remember { mutableStateOf(false) }

    val dragAnim = remember(scope) {
        DampedDragAnimation(
            animationScope = scope,
            initialValue = 0f,
            valueRange = 0f..1f,
            visibilityThreshold = 0.002f,
            initialScale = 1f,
            pressedScale = 1f,
            onDragStarted = {},
            onDragStopped = {},
            onDrag = { _, _ -> }
        )
    }

    // 轨道文案周期性微光扫过（shimmer）
    val infiniteTransition = rememberInfiniteTransition(label = "slide_shimmer")
    val shimmerPhase by infiniteTransition.animateFloat(
        initialValue = -0.4f,
        targetValue = 1.4f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmer_phase"
    )

    val inset = 4.dp
    val baseKnobW = 62.dp
    val baseKnobH = trackHeight - inset * 2
    val insetPx = with(density) { inset.toPx() }
    val baseKnobWPx = with(density) { baseKnobW.toPx() }
    val baseKnobHPx = with(density) { baseKnobH.toPx() }
    val overhangPx = with(density) { 5.dp.toPx() }

    val trackBg = if (dark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.06f)
    val dimText = if (dark) Color.White.copy(alpha = 0.42f) else Color.Black.copy(alpha = 0.42f)
    val brightText = if (dark) Color.White.copy(alpha = 0.92f) else Color.Black.copy(alpha = 0.88f)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(trackHeight)
    ) {
        val totalW = constraints.maxWidth.toFloat().coerceAtLeast(baseKnobWPx + insetPx * 2f + 1f)
        val travelPx = (totalW - baseKnobWPx - insetPx * 2f).coerceAtLeast(1f)
        val fraction = dragAnim.value.coerceIn(0f, 1f)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(travelPx) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (!latestEnabled || confirmed) return@awaitEachGesture
                        // 仅从左侧滑块附近起滑，避免误触
                        if (down.position.x > baseKnobWPx + insetPx * 2f + 28.dp.toPx()) {
                            return@awaitEachGesture
                        }
                        down.consume()
                        dragAnim.press()
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)

                        val startX = down.position.x
                        var passed35 = false
                        var passed65 = false
                        var passedThreshold = false
                        var autoCommitted = false
                        var lastTimeMs = System.currentTimeMillis()
                        var lastVelocityPxPerMs = 0f

                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Main)
                            val change = event.changes.firstOrNull { it.id == down.id }
                                ?: event.changes.firstOrNull()
                            if (change == null || !change.pressed) {
                                change?.consume()
                                break
                            }
                            val delta = change.positionChange()
                            if (delta.x != 0f) {
                                change.consume()
                                val now = System.currentTimeMillis()
                                val dt = (now - lastTimeMs).coerceAtLeast(1L)
                                lastVelocityPxPerMs = delta.x / dt.toFloat()
                                lastTimeMs = now

                                val next = ((change.position.x - startX) / travelPx).coerceIn(0f, 1f)
                                dragAnim.updateValue(next)

                                if (!passed35 && next >= 0.35f) {
                                    passed35 = true
                                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                }
                                if (!passed65 && next >= 0.65f) {
                                    passed65 = true
                                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                }
                                if (!passedThreshold && next >= threshold) {
                                    passedThreshold = true
                                    view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                }
                                // 拖到尽头立刻确认，无需等待抬手
                                if (next >= 0.96f) {
                                    autoCommitted = true
                                    confirmed = true
                                    dragAnim.settleAndRelease(1f)
                                    view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                                    latestOnConfirm()
                                    break
                                }
                            }
                        }

                        if (!autoCommitted && !confirmed) {
                            val current = dragAnim.targetValue
                            val fastFlick = current >= 0.50f && lastVelocityPxPerMs >= 0.6f
                            if (current >= threshold || fastFlick) {
                                confirmed = true
                                dragAnim.settleAndRelease(1f)
                                view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                                latestOnConfirm()
                            } else {
                                dragAnim.settleAndRelease(0f)
                            }
                        }
                    }
                }
        ) {
            // 1. 轨道 + 拖尾渐变填充 + 扫光提示文字（整体录进 trackBackdrop 供上方液态玻璃滑块实时折射）
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .layerBackdrop(trackBackdrop)
                    .clip(capsuleShape)
                    .background(trackBg)
                    .border(0.8.dp, AppColor.stroke.copy(alpha = 0.6f), capsuleShape)
            ) {
                // 随滑块延伸的柔光拖尾填充
                val fillWidthPx = insetPx + baseKnobWPx * 0.55f + fraction * travelPx
                if (fraction > 0.005f) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .width(with(density) { fillWidthPx.toDp() })
                            .clip(capsuleShape)
                            .background(
                                Brush.horizontalGradient(
                                    0f to accentColor.copy(alpha = if (dark) 0.42f else 0.26f),
                                    0.72f to accentColor.copy(alpha = if (dark) 0.68f else 0.48f),
                                    1f to accentColor.copy(alpha = if (dark) 0.85f else 0.68f)
                                )
                            )
                    )
                }

                // 周期性扫光文字（滑块经过时被透镜弯折折射，并在靠近终点时淡出）
                val labelAlpha = (1f - fraction * 1.45f).coerceIn(0f, 1f)
                val shimmerStart = (shimmerPhase - 0.25f) * totalW
                val shimmerEnd = (shimmerPhase + 0.25f) * totalW
                val shimmerBrush = Brush.linearGradient(
                    colors = listOf(dimText, brightText, dimText),
                    start = Offset(shimmerStart, 0f),
                    end = Offset(shimmerEnd, 0f)
                )

                Text(
                    text = if (confirmed) confirmedLabel else label,
                    style = TextStyle(
                        brush = if (confirmed) null else shimmerBrush,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = 0.5.sp
                    ),
                    color = if (confirmed) Color.White else Color.Unspecified,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(start = if (confirmed) 0.dp else 34.dp)
                        .graphicsLayer { alpha = if (confirmed) 1f else labelAlpha }
                )
            }

            // 2. 液态玻璃滑块：常态为实白磨砂胶囊，按住拖动时膨胀为通透折射透镜并拉扯伸长
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .graphicsLayer {
                        translationX = insetPx + fraction * travelPx - (size.width - baseKnobWPx) / 2f
                    }
                    .layout { measurable, _ ->
                        val press = dragAnim.pressProgress.coerceIn(0f, 1.3f)
                        val sway = abs(dragAnim.velocity).coerceIn(0f, 1f)
                        val w = (baseKnobWPx * (1f + 0.26f * press + 0.14f * sway)).roundToInt()
                        val h = (baseKnobHPx + 2f * overhangPx * press).roundToInt()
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
                                    refractionHeight = (12f + 5f * press).dp.toPx() * press,
                                    refractionAmount = (14f + 6f * press).dp.toPx() * press,
                                    chromaticAberration = true,
                                    magnification = 1f - 0.14f * press
                                )
                            }
                        },
                        highlight = {
                            val press = dragAnim.pressProgress.coerceIn(0f, 1f)
                            Highlight.Default.copy(
                                width = (0.7f + 0.4f * press).dp,
                                alpha = 0.35f + 0.45f * press
                            )
                        },
                        shadow = {
                            val press = dragAnim.pressProgress.coerceIn(0f, 1f)
                            Shadow(
                                radius = (5f + 8f * press).dp,
                                offset = DpOffset(0.dp, (1.5f + 2.5f * press).dp),
                                color = Color.Black.copy(alpha = 0.16f),
                                alpha = 0.28f + 0.56f * press
                            )
                        },
                        innerShadow = {
                            val press = dragAnim.pressProgress.coerceIn(0f, 1f)
                            InnerShadow(
                                radius = 5.dp * press,
                                offset = DpOffset(0.dp, 0.dp),
                                alpha = 0.42f * press
                            )
                        },
                        onDrawBackdrop = { drawTrack ->
                            val pad = 22.dp.toPx()
                            drawRect(
                                color = surfaceColor,
                                topLeft = Offset(-pad, -pad),
                                size = Size(size.width + pad * 2f, size.height + pad * 2f)
                            )
                            drawTrack()
                        },
                        onDrawSurface = {
                            val press = dragAnim.pressProgress.coerceIn(0f, 1f)
                            val whiteAlpha = if (confirmed) {
                                0.94f
                            } else {
                                (1f - 0.86f * press).coerceIn(0.10f, 1f)
                            }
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
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (confirmed) Icons.Rounded.Check else Icons.AutoMirrored.Rounded.ArrowForward,
                    contentDescription = null,
                    tint = if (confirmed || fraction > 0.35f) accentColor else Color(0xFF1F2329),
                    modifier = Modifier.size(21.dp)
                )
            }
        }
    }
}

/**
 * 统一的「滑动确认」危险/重要操作弹窗（删除作品 / 退出登录 / 清理缓存 / 删除预设共用）。
 */
@Composable
fun LiquidSlideConfirmDialog(
    title: String,
    message: String,
    slideLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    icon: ImageVector? = null,
    accentColor: Color = AppColor.danger
) {
    val dark = AppColor.isDark
    val cardBg = AppColor.backgroundElevated
    val cardShape = RoundedCornerShape(24.dp)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .clip(cardShape)
                .background(cardBg)
                .border(0.8.dp, AppColor.stroke, cardShape)
                .padding(horizontal = 22.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (icon != null) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(accentColor.copy(alpha = if (dark) 0.18f else 0.11f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(Modifier.height(14.dp))
            }

            Text(
                text = title,
                color = AppColor.textPrimary,
                fontSize = 17.5.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = message,
                color = AppColor.textSecondary,
                fontSize = 13.5.sp,
                lineHeight = 20.sp,
                textAlign = TextAlign.Center
            )

            Spacer(Modifier.height(22.dp))

            LiquidGlassSlideToConfirm(
                label = slideLabel,
                accentColor = accentColor,
                surfaceColor = cardBg,
                onConfirm = onConfirm
            )

            Spacer(Modifier.height(14.dp))

            LiquidGlassButton(
                text = "取消",
                variant = LiquidButtonVariant.Clear,
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
                height = 42.dp
            )
        }
    }
}
