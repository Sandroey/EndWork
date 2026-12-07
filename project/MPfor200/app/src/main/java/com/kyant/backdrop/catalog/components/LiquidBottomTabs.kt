package com.kyant.backdrop.catalog.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.fastRoundToInt
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.catalog.utils.DampedDragAnimation
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

/** 圆角胶囊。Kyant 原实现用 com.kyant.shapes.Capsule，这里换成标准 Shape。 */
private val Capsule: Shape = RoundedCornerShape(percent = 50)

/**
 * 液态玻璃底部标签栏 —— 移植自 Kyant0/AndroidLiquidGlass（Apache-2.0）。
 *
 * 关键点：指示器是一块**透明的玻璃透镜**，不是"装着选中文字的小色块"。
 *   · 隐藏的 accent 副本被录进 tabsCopy 图层，位置固定不动
 *   · 指示器采样「页面 + tabsCopy」，光标移到哪里就折射哪里的内容
 *   · 拖动时，文字/图标留在原位，只有透镜在它们上面滑过并被折射
 *   · 按下时只放大透镜本身，于是玻璃里的内容跟着放大，三个 Tab 不缩放
 */
@Composable
fun LiquidBottomTabs(
    selectedTabIndex: () -> Int,
    onTabSelected: (index: Int) -> Unit,
    backdrop: Backdrop,
    tabsCount: Int,
    modifier: Modifier = Modifier,
    isDark: Boolean = false,
    accentColor: Color = if (isDark) Color(0xFF4AA8FF) else Color(0xFF0088FF),
    containerColor: Color = if (isDark) Color(0xFF121212).copy(alpha = 0.4f)
    else Color(0xFFFAFAFA).copy(alpha = 0.4f),
    barHeight: Dp = 64.dp,
    edgeInset: Dp = 8.dp,
    contentPadding: Dp = 4.dp,
    /** 容器玻璃的边缘折射厚度 / 位移量：调小 = 背景更"整"，不会把底图纹路扭得太明显 */
    lensDepth: Dp = 12.dp,
    lensAmount: Dp = 40.dp,
    /** 容器玻璃对背景的模糊半径：给缩小态用，磨砂感更强、底图不会一条条透出来 */
    blurRadius: Dp = 0.dp,
    /**
     * 指示器（药丸）的圆角半径。默认 0 = 沿用原来的胶囊形（半高圆角）。
     * 只留图标后药丸宽高接近 1:1，胶囊形会看起来像个圆，给一个固定值就是圆角矩形。
     */
    indicatorCorner: Dp = 0.dp,
    /** 容器外形：默认胶囊，可传苹果式连续圆角 */
    containerShape: Shape = Capsule,
    /** 药丸外形：传了就用它，否则按 indicatorCorner 推导 */
    indicatorShapeOverride: Shape? = null,
    /**
     * 药丸填充色。默认透明（纯透镜，靠折射区分选中）；
     * 传具体颜色就是参考图那种"灰色药丸"，仍可拖动。
     */
    pillColor: Color = Color.Transparent,
    content: @Composable RowScope.() -> Unit
) {
    val selected = selectedTabIndex()
    val currentSelected by rememberUpdatedState(selected)
    val currentOnTabSelected by rememberUpdatedState(onTabSelected)
    val indicatorShape: Shape = indicatorShapeOverride
        ?: if (indicatorCorner > 0.dp) RoundedCornerShape(indicatorCorner) else Capsule

    // 容器玻璃也录一层：指示器采样它，被药丸盖住的那段导航条才会一起折射/变细
    val navGlass = rememberLayerBackdrop()

    val density = LocalDensity.current
    val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val animationScope = rememberCoroutineScope()
    val offsetAnimation = remember { Animatable(0f) }
    var lensCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }

    BoxWithConstraints(
        modifier,
        contentAlignment = Alignment.CenterStart
    ) {
        val navWidth = maxWidth
        val tabWidthDp = (navWidth - edgeInset * 2) / tabsCount
        val tabWidth = with(density) {
            (constraints.maxWidth.toFloat() - edgeInset.toPx() * 2f) / tabsCount
        }

        val panelOffset by remember(density, constraints.maxWidth) {
            derivedStateOf {
                val fraction = (offsetAnimation.value / constraints.maxWidth).fastCoerceIn(-1f, 1f)
                with(density) {
                    4f.dp.toPx() * fraction.sign * EaseOut.transform(abs(fraction))
                }
            }
        }

        val dampedDragAnimation = remember(animationScope, tabsCount, tabWidth) {
            DampedDragAnimation(
                animationScope = animationScope,
                initialValue = currentSelected.toFloat(),
                valueRange = 0f..(tabsCount - 1).toFloat(),
                visibilityThreshold = 0.001f,
                initialScale = 1f,
                pressedScale = 73f / 56f,
                onDragStarted = {},
                onDragStopped = {
                    val targetIndex = targetValue.fastRoundToInt().fastCoerceIn(0, tabsCount - 1)
                    animateToValue(targetIndex.toFloat())
                    animationScope.launch {
                        offsetAnimation.animateTo(0f, spring(1f, 300f, 0.5f))
                    }
                    if (targetIndex != currentSelected) currentOnTabSelected(targetIndex)
                },
                onDrag = { _, dragAmount ->
                    updateValue(
                        (targetValue + dragAmount.x / tabWidth * if (isLtr) 1f else -1f)
                            .fastCoerceIn(0f, (tabsCount - 1).toFloat())
                    )
                    animationScope.launch {
                        offsetAnimation.snapTo(offsetAnimation.value + dragAmount.x)
                    }
                }
            )
        }

        val isPressed by remember {
            derivedStateOf { dampedDragAnimation.pressProgress > 0.01f }
        }

        LaunchedEffect(selected) {
            if (dampedDragAnimation.targetValue != selected.toFloat()) {
                dampedDragAnimation.animateToValue(selected.toFloat())
            }
        }

        Box(
            Modifier
                .fillMaxWidth()
                .height(barHeight)
                .pointerInput(Unit) {
                    // 只观察、不消费：按下起压，抬起回落；拖动中不 release，所以不会缩小
                    var pressStartValue = 0f
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            when (event.type) {
                                PointerEventType.Press -> {
                                    pressStartValue = dampedDragAnimation.value
                                    dampedDragAnimation.press()
                                }

                                PointerEventType.Release -> {
                                    val dragged = abs(dampedDragAnimation.value - pressStartValue) > 0.01f
                                    if (!dragged) dampedDragAnimation.release()
                                }

                                else -> Unit
                            }
                        }
                    }
                }
        ) {
            // 1. 容器玻璃：清晰玻璃 + 12dp 边缘折射带
            Box(
                Modifier
                    .matchParentSize()
                    .layerBackdrop(navGlass)
                    .graphicsLayer { translationX = panelOffset }
                    .drawBackdrop(
                        backdrop = backdrop,
                        shape = { containerShape },
                        effects = {
                            vibrancy()
                            if (blurRadius > 0.dp) blur(blurRadius.toPx())
                            lens(lensDepth.toPx(), lensAmount.toPx(), chromaticAberration = true)
                        },
                        highlight = { Highlight.Default.copy(width = 1.2.dp, alpha = 0.85f) },
                        shadow = { Shadow(radius = 18.dp, alpha = 0.22f) },
                        onDrawSurface = {
                            drawRect(containerColor)
                            drawRect(
                                Brush.verticalGradient(
                                    0f to Color.White.copy(alpha = 0.10f),
                                    0.45f to Color.Transparent
                                )
                            )
                        }
                    )
            )

            // 2. 真实内容：清晰层 + 点击/拖动层
            Row(
                Modifier
                    .fillMaxSize()
                    .zIndex(2f)
                    .drawWithContent {
                        val contentDraw = { drawContent() }
                        val active = dampedDragAnimation.pressProgress > 0.01f
                        if (!active) {
                            // 正常状态：原色、原位置
                            contentDraw()
                        } else {
                            val v = abs(dampedDragAnimation.velocity).coerceIn(0f, 1f)
                            val pillW = tabWidth - edgeInset.toPx()
                            val pillH = (barHeight - contentPadding * 2).toPx()
                            val left = edgeInset.toPx() + edgeInset.toPx() / 2f + dampedDragAnimation.value * tabWidth + panelOffset
                            val cx = left + pillW / 2f
                            val cy = contentPadding.toPx() + pillH / 2f
                            val sx = dampedDragAnimation.scaleX * (1f + 0.16f * v)
                            val sy = dampedDragAnimation.scaleY * (1f + 0.06f * v)
                            val w = pillW * sx
                            val h = pillH * sy
                            val outerRect = Rect(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
                            val outer = Path().apply {
                                addRoundRect(
                                    RoundRect(
                                        outerRect,
                                        CornerRadius(
                                            if (indicatorCorner > 0.dp) indicatorCorner.toPx()
                                            else h / 2f
                                        )
                                    )
                                )
                            }
                            // 药丸外：原色
                            clipPath(outer, ClipOp.Difference) {
                                contentDraw()
                            }
                            // 药丸内：只改颜色，不缩放、不位移
                            clipPath(outer) {
                                drawIntoCanvas { canvas ->
                                    val paint = Paint().apply {
                                        colorFilter = ColorFilter.tint(accentColor, BlendMode.SrcIn)
                                    }
                                    canvas.saveLayer(
                                        Rect(0f, 0f, size.width, size.height),
                                        paint
                                    )
                                    contentDraw()
                                    canvas.restore()
                                }
                            }
                        }
                    }
                    .padding(contentPadding)
                    .pointerInput(tabWidth, tabsCount) {
                        detectHorizontalDragGestures(
                            onDragStart = { dampedDragAnimation.press() },
                            onHorizontalDrag = { _, amount ->
                                dampedDragAnimation.updateValue(
                                    (dampedDragAnimation.targetValue + amount / tabWidth)
                                        .fastCoerceIn(0f, (tabsCount - 1).toFloat())
                                )
                                animationScope.launch {
                                    offsetAnimation.snapTo(offsetAnimation.value + amount)
                                }
                            },
                            onDragEnd = {
                                val target = dampedDragAnimation.targetValue
                                    .fastRoundToInt()
                                    .fastCoerceIn(0, tabsCount - 1)
                                dampedDragAnimation.animateToValue(target.toFloat())
                                animationScope.launch {
                                    offsetAnimation.animateTo(0f, spring(1f, 300f, 0.5f))
                                }
                                if (target != currentSelected) currentOnTabSelected(target)
                            },
                            onDragCancel = {
                                dampedDragAnimation.animateToValue(currentSelected.toFloat())
                                animationScope.launch {
                                    offsetAnimation.animateTo(0f, spring(1f, 300f, 0.5f))
                                }
                            }
                        )
                    },
                verticalAlignment = Alignment.CenterVertically,
                content = content
            )

            // 3. 透镜：外层采样页面（不透明，盖住真实内容），内层采样固定不动的 accent 副本。
            // 拖动时页面和副本都在原位，透镜只是滑过它们——文字/图标不会被带着走。
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .graphicsLayer {
                        val velocity = abs(dampedDragAnimation.velocity).coerceIn(0f, 1f)
                        // + edgeInset/2：药丸宽度比单格窄 edgeInset，不补这一半就会偏左
                        translationX = edgeInset.toPx() + edgeInset.toPx() / 2f + dampedDragAnimation.value * tabWidth + panelOffset
                        // 只做横向拉伸，不做上下位移/收缩，避免文字在药丸里显得偏下
                        scaleX = dampedDragAnimation.scaleX * (1f + 0.16f * velocity)
                        scaleY = dampedDragAnimation.scaleY * (1f + 0.06f * velocity)
                    }
                    .width(tabWidthDp - edgeInset)
                    .height(barHeight - contentPadding * 2)
                    .onGloballyPositioned { lensCoordinates = it }
                    .drawBackdrop(
                        backdrop = backdrop,
                        shape = { indicatorShape },
                        effects = {
                            val progress = dampedDragAnimation.pressProgress
                            // 只在薄薄一圈边缘做折射，并带轻微色散；内部保持清楚
                            vibrancy()
                            lens(
                                (6f + 3f * progress).dp.toPx(),
                                (10f + 6f * progress).dp.toPx(),
                                chromaticAberration = true
                            )
                        },
                        highlight = {
                            val progress = dampedDragAnimation.pressProgress
                            Highlight.Default.copy(alpha = 0.45f + 0.55f * progress)
                        },
                        shadow = {
                            val progress = dampedDragAnimation.pressProgress
                            Shadow(alpha = 0.25f + 0.75f * progress)
                        },
                        innerShadow = {
                            val progress = dampedDragAnimation.pressProgress
                            InnerShadow(radius = 8f.dp * progress, alpha = progress)
                        },
                        onDrawBackdrop = { drawPage ->
                            drawPage()
                            // 把容器玻璃也画进同一张采样层：药丸放大时，
                            // 被它盖住的那段导航条边缘会一起被折射，看起来更细
                            val coords = lensCoordinates
                            if (coords != null) {
                                val scope = this
                                with(navGlass) {
                                    scope.drawBackdrop(
                                        density = scope,
                                        coordinates = coords,
                                        layerBlock = null
                                    )
                                }
                            }
                        },
                        onDrawSurface = {
                            val progress = dampedDragAnimation.pressProgress
                            // 药丸底色：参考图那种浅灰实心块；没指定时退回原来的淡 accent
                            if (pillColor != Color.Transparent) {
                                drawRect(pillColor)
                            } else {
                                drawRect(accentColor.copy(alpha = 0.03f + 0.05f * progress))
                            }
                            drawRect(
                                Brush.verticalGradient(
                                    0f to Color.White.copy(alpha = 0.10f + 0.14f * progress),
                                    0.55f to Color.Transparent
                                )
                            )
                        }
                    )
            ) {}
        }
    }
}
