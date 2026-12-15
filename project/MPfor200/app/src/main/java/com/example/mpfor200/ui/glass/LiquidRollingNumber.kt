package com.example.mpfor200.ui.glass

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mpfor200.ui.haptics.AppHaptics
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
 * 动态滚轮数字（参考 Liquid Glass UI GlassCounter 垂直滚筒数字动效）：
 *  - 数值增大时，仅发生变化的数位向上弹性滚动落位；
 *  - 数值减小时，对应数位向下弹性滚动落位；
 *  - 统一启用 `tnum` 等宽数字，配合 `clipToBounds()` 保证滚动期间宽度零抖动。
 */
@Composable
fun LiquidRollingNumber(
    count: Int,
    modifier: Modifier = Modifier,
    formatter: (Int) -> String = { it.toString() },
    color: Color = AppColor.textPrimary,
    fontSize: TextUnit = 13.5.sp,
    fontWeight: FontWeight = FontWeight.Normal,
    prefix: String = "",
    suffix: String = ""
) {
    var previous by remember { mutableIntStateOf(count) }
    val direction = when {
        count > previous -> 1
        count < previous -> -1
        else -> 0
    }
    SideEffect {
        previous = count
    }

    val formatted = formatter(count)
    LiquidRollingText(
        text = formatted,
        direction = direction,
        modifier = modifier,
        color = color,
        fontSize = fontSize,
        fontWeight = fontWeight,
        prefix = prefix,
        suffix = suffix
    )
}

/**
 * 通用逐位滚筒文本组件：支持 `+24`、`-12`、`1.2万`、`1,682` 等带符号或单位的动态数值。
 *
 * 按右对齐槽位索引给每个字符编号，确保从 `9` 变为 `10` 或 `19` 变为 `20` 时，
 * 未变化的数位稳如磐石，仅变化的数位顺滑上下滚动并带轻微弹簧过冲。
 */
@Composable
fun LiquidRollingText(
    text: String,
    direction: Int,
    modifier: Modifier = Modifier,
    color: Color = AppColor.textPrimary,
    fontSize: TextUnit = 13.5.sp,
    fontWeight: FontWeight = FontWeight.Normal,
    prefix: String = "",
    suffix: String = ""
) {
    val style = remember(fontSize, fontWeight) {
        TextStyle(
            fontSize = fontSize,
            fontWeight = fontWeight,
            fontFeatureSettings = "tnum"
        )
    }

    Row(
        modifier = modifier.clipToBounds(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (prefix.isNotEmpty()) {
            Text(text = prefix, color = color, style = style, maxLines = 1)
        }
        val len = text.length
        for (i in 0 until len) {
            val ch = text[i]
            val slotKey = len - 1 - i // 右对齐槽位（个位恒为 0，十位恒为 1）
            androidx.compose.runtime.key(slotKey) {
                AnimatedContent(
                    targetState = ch,
                    transitionSpec = {
                        val up = direction >= 0
                        val slideSpec = spring<androidx.compose.ui.unit.IntOffset>(
                            dampingRatio = 0.68f,
                            stiffness = 460f
                        )
                        val fadeInSpec = tween<Float>(durationMillis = 140)
                        val fadeOutSpec = tween<Float>(durationMillis = 100)
                        if (up) {
                            (slideInVertically(slideSpec) { h -> (h * 0.85f).roundToInt() } + fadeIn(fadeInSpec)) togetherWith
                                (slideOutVertically(slideSpec) { h -> -(h * 0.85f).roundToInt() } + fadeOut(fadeOutSpec))
                        } else {
                            (slideInVertically(slideSpec) { h -> -(h * 0.85f).roundToInt() } + fadeIn(fadeInSpec)) togetherWith
                                (slideOutVertically(slideSpec) { h -> (h * 0.85f).roundToInt() } + fadeOut(fadeOutSpec))
                        }.using(SizeTransform(clip = false))
                    },
                    label = "rolling_digit_$slotKey"
                ) { digit ->
                    Text(
                        text = digit.toString(),
                        color = color,
                        style = style,
                        maxLines = 1
                    )
                }
            }
        }
        if (suffix.isNotEmpty()) {
            Text(text = suffix, color = color, style = style, maxLines = 1)
        }
    }
}

/**
 * 液态玻璃分段标签栏（参考 Liquid Glass UI Tabs / GlassLens）：
 * 选中滑块离开原项时化为清澈折射玻璃透镜，滑过文字将其弯折后平稳落位到目标项。
 */
@Composable
fun LiquidGlassSegmentedTabs(
    tabs: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 36.dp,
    dark: Boolean = AppColor.isDark
) {
    if (tabs.isEmpty()) return
    val density = LocalDensity.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val pillShape = remember { RoundedCornerShape(percent = 50) }
    val trackBackdrop = rememberLayerBackdrop()
    val inset = 3.dp

    val dragAnim = remember(scope, tabs.size) {
        DampedDragAnimation(
            animationScope = scope,
            initialValue = selectedIndex.coerceIn(0, tabs.lastIndex).toFloat(),
            valueRange = 0f..(tabs.lastIndex).toFloat(),
            visibilityThreshold = 0.002f,
            initialScale = 1f,
            pressedScale = 1f,
            onDragStarted = {},
            onDragStopped = {},
            onDrag = { _, _ -> }
        )
    }

    LaunchedEffect(selectedIndex) {
        val target = selectedIndex.coerceIn(0, tabs.lastIndex).toFloat()
        if (abs(dragAnim.targetValue - target) > 0.01f) {
            dragAnim.animateToValue(target)
        }
    }

    val trackBg = if (dark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.055f)
    val pillBase = AppColor.accent.copy(alpha = if (dark) 0.24f else 0.15f)

    BoxWithConstraints(
        modifier = modifier
            .height(height)
            .clip(pillShape)
            .background(trackBg)
            .border(0.6.dp, AppColor.stroke.copy(alpha = 0.6f), pillShape)
    ) {
        val insetPx = with(density) { inset.toPx() }
        val innerW = (constraints.maxWidth.toFloat() - insetPx * 2f).coerceAtLeast(1f)
        val tabW = innerW / tabs.size
        val basePillH = with(density) { (height - inset * 2).toPx() }

        // 底层文字录进 trackBackdrop，透镜滑过时实时折射文字
        Row(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(trackBackdrop)
                .padding(inset),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEachIndexed { index, title ->
                val isSelected = index == selectedIndex
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(pillShape)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            if (index != selectedIndex) {
                                AppHaptics.tap(view)
                                onSelect(index)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = title,
                        fontSize = 13.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (isSelected) AppColor.textPrimary else AppColor.textSecondary,
                        maxLines = 1
                    )
                }
            }
        }

        // 液态玻璃折射滑块：移动中膨胀为清澈透镜并折射下方文字
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .graphicsLayer {
                    translationX = insetPx + dragAnim.value * tabW - (size.width - tabW) / 2f
                }
                .layout { measurable, _ ->
                    val press = dragAnim.pressProgress.coerceIn(0f, 1.2f)
                    val sway = abs(dragAnim.velocity).coerceIn(0f, 1f)
                    val w = (tabW * (1f + 0.08f * press + 0.06f * sway)).roundToInt()
                    val h = (basePillH * (1f + 0.14f * press)).roundToInt()
                    val placeable = measurable.measure(Constraints.fixed(w, h))
                    layout(w, h) { placeable.place(0, 0) }
                }
                .drawBackdrop(
                    backdrop = trackBackdrop,
                    shape = { pillShape },
                    effects = {
                        val press = dragAnim.pressProgress.coerceIn(0f, 1f)
                        if (press > 0.01f) {
                            vibrancy()
                            lens(
                                refractionHeight = (10f * press).dp.toPx(),
                                refractionAmount = (12f * press).dp.toPx(),
                                chromaticAberration = true,
                                magnification = 1f - 0.08f * press
                            )
                        }
                    },
                    highlight = {
                        Highlight.Default.copy(
                            width = 0.7.dp,
                            alpha = if (dark) 0.35f else 0.72f
                        )
                    },
                    shadow = {
                        Shadow(
                            radius = 5.dp,
                            offset = DpOffset(0.dp, 1.5.dp),
                            color = Color.Black.copy(alpha = if (dark) 0.35f else 0.10f)
                        )
                    },
                    innerShadow = {
                        InnerShadow(
                            radius = 4.dp * dragAnim.pressProgress.coerceIn(0f, 1f),
                            offset = DpOffset(0.dp, 0.dp),
                            alpha = 0.3f * dragAnim.pressProgress.coerceIn(0f, 1f)
                        )
                    },
                    onDrawSurface = {
                        val press = dragAnim.pressProgress.coerceIn(0f, 1f)
                        val alpha = (1f - 0.72f * press).coerceIn(0.18f, 1f)
                        drawRect(pillBase.copy(alpha = pillBase.alpha * alpha))
                        drawRect(
                            Brush.verticalGradient(
                                0f to Color.White.copy(alpha = if (dark) 0.12f else 0.32f),
                                0.5f to Color.Transparent
                            )
                        )
                    }
                )
        )
    }
}
