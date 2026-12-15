package com.kyant.backdrop.catalog.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.graphics.drawscope.withTransform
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
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.fastRoundToInt
import com.example.mpfor200.ui.haptics.AppHaptics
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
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
     * 也可传入半透明染色来区分选中状态。
     */
    pillColor: Color = Color.Transparent,
    /** 按下 / 拖动时药丸比导航条高出多少（每边）：药丸"鼓"出条外，导航条同时收窄 */
    pressOverhang: Dp = 12.dp,
    content: @Composable RowScope.() -> Unit
) {
    val selected = selectedTabIndex()
    val currentSelected by rememberUpdatedState(selected)
    val currentOnTabSelected by rememberUpdatedState(onTabSelected)
    val indicatorShape: Shape = indicatorShapeOverride
        ?: if (indicatorCorner > 0.dp) RoundedCornerShape(indicatorCorner) else Capsule

    // 容器玻璃也录一层：指示器采样它，被药丸盖住的那段导航条才会一起折射/变细
    val navGlass = rememberLayerBackdrop()
    // 内容副本：药丸滑过时采样它，图标/文字在玻璃边缘被折弯，并带一点色散
    val tabsCopy = rememberLayerBackdrop()

    val density = LocalDensity.current
    val view = LocalView.current
    val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val animationScope = rememberCoroutineScope()
    val offsetAnimation = remember { Animatable(0f) }
    var lensCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }

    BoxWithConstraints(
        modifier,
        contentAlignment = Alignment.CenterStart
    ) {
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
            var lastDragTab = currentSelected
            var lastDragMicroStep = (currentSelected * 5)
            DampedDragAnimation(
                animationScope = animationScope,
                initialValue = currentSelected.toFloat(),
                valueRange = 0f..(tabsCount - 1).toFloat(),
                visibilityThreshold = 0.001f,
                initialScale = 1f,
                // 药丸的放大改成"长个子"（见下面的 basePillH / pressOverhang），不再整体缩放，
                // 这样玻璃变大、里面的图标还是原来的大小，只是边缘被折射
                pressedScale = 1f,
                onDragStarted = {
                    lastDragTab = targetValue.fastRoundToInt().fastCoerceIn(0, tabsCount - 1)
                    lastDragMicroStep = (targetValue * 5f).roundToInt()
                },
                onDragStopped = {
                    val targetIndex = targetValue.fastRoundToInt().fastCoerceIn(0, tabsCount - 1)
                    animateToValue(targetIndex.toFloat())
                    animationScope.launch {
                        offsetAnimation.animateTo(0f, spring(1f, 300f, 0.5f))
                    }
                    if (targetIndex != currentSelected) {
                        AppHaptics.tap(view)
                        currentOnTabSelected(targetIndex)
                    } else {
                        AppHaptics.lightTap(view)
                    }
                },
                onDrag = { _, dragAmount ->
                    val nextVal = (targetValue + dragAmount.x / tabWidth * if (isLtr) 1f else -1f)
                        .fastCoerceIn(0f, (tabsCount - 1).toFloat())
                    updateValue(nextVal)
                    val nearestTab = nextVal.fastRoundToInt().fastCoerceIn(0, tabsCount - 1)
                    val microStep = (nextVal * 5f).roundToInt()
                    if (nearestTab != lastDragTab) {
                        lastDragTab = nearestTab
                        lastDragMicroStep = microStep
                        AppHaptics.detent(view)
                    } else if (microStep != lastDragMicroStep) {
                        lastDragMicroStep = microStep
                        AppHaptics.microTick(view, intensity = 0.20f, minIntervalMs = 26L)
                    }
                    animationScope.launch {
                        offsetAnimation.snapTo(offsetAnimation.value + dragAmount.x)
                    }
                }
            )
        }

        val isPressed by remember {
            derivedStateOf { dampedDragAnimation.pressProgress > 0.01f }
        }

        // 药丸的常态尺寸；按下时高度 = 常态 + 2 × pressOverhang（上下各鼓出一截）
        val edgePx = with(density) { edgeInset.toPx() }
        val basePillW = tabWidth - edgePx
        val basePillH = with(density) { (barHeight - contentPadding * 2).toPx() }
        val overhangPx = with(density) { pressOverhang.toPx() }
        var isDraggingHorizontally by remember { mutableStateOf(false) }

        fun tabIndexAt(x: Float): Int {
            val raw = ((x - edgePx) / tabWidth).toInt().fastCoerceIn(0, tabsCount - 1)
            return if (isLtr) raw else (tabsCount - 1 - raw)
        }

        LaunchedEffect(selected) {
            // 外部代码切换 Tab（如拍同款 / 发布完成回首页）时让药丸滑过去；
            // 若用户按住/松手时药丸本身已在飞向目标格或已到位，不重复触发 animateToValue 以免二次鼓起。
            val target = selected.toFloat()
            if (dampedDragAnimation.targetValue != target) {
                dampedDragAnimation.animateToValue(target)
            } else if (!dampedDragAnimation.isAnimating && abs(dampedDragAnimation.value - target) > 0.005f) {
                dampedDragAnimation.animateToValue(target)
            }
        }

        Box(
            Modifier
                .fillMaxWidth()
                .height(barHeight)
                .pointerInput(tabWidth, tabsCount, isLtr) {
                    // 按下即让药丸鼓起并滑向手指所在的 Tab，但不切页；
                    // 松手时（且未滑出导航条取消、未转入横向拖拽）再真正触发页面跳转。
                    awaitPointerEventScope {
                        while (true) {
                            val down = awaitFirstDown(
                                requireUnconsumed = false,
                                pass = PointerEventPass.Initial
                            )
                            val pointerId = down.id
                            var activeIndex = tabIndexAt(down.position.x)
                            var lastPos = down.position
                            var cancelled = false

                            dampedDragAnimation.press()
                            dampedDragAnimation.updateValue(activeIndex.toFloat())
                            AppHaptics.lightTap(view)

                            try {
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                                    lastPos = change.position
                                    if (change.isConsumed && !isDraggingHorizontally) {
                                        cancelled = true
                                    }
                                    if (!change.pressed) {
                                        if (!isDraggingHorizontally) {
                                            // 消费抬手事件，避免子项 clickable 重复回调
                                            change.consume()
                                            val slop = viewConfiguration.touchSlop * 2f
                                            val inBounds = !cancelled &&
                                                lastPos.x in -slop..(size.width + slop) &&
                                                lastPos.y in -slop..(size.height + slop)
                                            if (inBounds) {
                                                val target = tabIndexAt(lastPos.x)
                                                dampedDragAnimation.settleAndRelease(target.toFloat())
                                                if (target != currentSelected) {
                                                    AppHaptics.tap(view)
                                                    currentOnTabSelected(target)
                                                }
                                            } else {
                                                dampedDragAnimation.settleAndRelease(currentSelected.toFloat())
                                            }
                                        }
                                        break
                                    }
                                }
                            } catch (e: CancellationException) {
                                dampedDragAnimation.settleAndRelease(currentSelected.toFloat())
                                throw e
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
                    .graphicsLayer {
                        translationX = panelOffset
                        // 按住 / 拖动时导航条略微收窄，药丸才显得"鼓"在条外
                        val p = dampedDragAnimation.pressProgress
                        scaleY = 1f - 0.07f * p
                        scaleX = 1f - 0.006f * p
                    }
                    .drawBackdrop(
                        backdrop = backdrop,
                        shape = { containerShape },
                        effects = {
                            vibrancy()
                            if (blurRadius > 0.dp) blur(blurRadius.toPx())
                            lens(lensDepth.toPx(), lensAmount.toPx(), chromaticAberration = false)
                        },
                        highlight = {
                            Highlight.Default.copy(width = 1.0.dp, alpha = if (isDark) 0.68f else 0.88f)
                        },
                        shadow = {
                            Shadow(radius = 12.dp, alpha = if (isDark) 0.18f else 0.12f)
                        },
                        onDrawSurface = {
                            drawRect(containerColor)
                            drawRect(
                                Brush.verticalGradient(
                                    0f to Color.White.copy(alpha = if (isDark) 0.08f else 0.19f),
                                    0.34f to Color.Transparent,
                                    0.80f to Color.Transparent,
                                    1f to Color.White.copy(alpha = if (isDark) 0.04f else 0.08f)
                                )
                            )
                        }
                    )
            )

            // 2. 真实内容：清晰层 + 点击/拖动层
            Row(
                Modifier
                    .fillMaxSize()
                    // 录一份内容副本给透镜采样：药丸是画在内容之上的，采样这一层才折射得到图标
                    .layerBackdrop(tabsCopy)
                    .drawWithContent {
                        val contentDraw = { drawContent() }
                        val active = dampedDragAnimation.pressProgress > 0.01f
                        if (!active) {
                            // 正常状态：原色、原位置
                            contentDraw()
                        } else {
                            val v = abs(dampedDragAnimation.velocity).coerceIn(0f, 1f)
                            val press = dampedDragAnimation.pressProgress
                            // 和透镜同一套几何：按下时上下各鼓出 pressOverhang，横向略宽
                            val w = basePillW * (1f + 0.49f * press + 0.10f * v)
                            val h = basePillH + 2f * overhangPx * press + basePillH * 0.03f * v
                            // 以单格中心为基准放大，左右对称
                            val cx = edgeInset.toPx() + edgeInset.toPx() / 2f +
                                dampedDragAnimation.value * tabWidth + panelOffset + basePillW / 2f
                            val cy = size.height / 2f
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
                    .pointerInput(tabWidth, tabsCount, isLtr) {
                        val dir = if (isLtr) 1f else -1f
                        detectHorizontalDragGestures(
                            onDragStart = {
                                isDraggingHorizontally = true
                                dampedDragAnimation.press()
                            },
                            onHorizontalDrag = { _, amount ->
                                dampedDragAnimation.updateValue(
                                    (dampedDragAnimation.targetValue + amount / tabWidth * dir)
                                        .fastCoerceIn(0f, (tabsCount - 1).toFloat())
                                )
                                animationScope.launch {
                                    offsetAnimation.snapTo(offsetAnimation.value + amount)
                                }
                            },
                            onDragEnd = {
                                isDraggingHorizontally = false
                                val target = dampedDragAnimation.targetValue
                                    .fastRoundToInt()
                                    .fastCoerceIn(0, tabsCount - 1)
                                dampedDragAnimation.settleAndRelease(target.toFloat())
                                animationScope.launch {
                                    offsetAnimation.animateTo(0f, spring(1f, 300f, 0.5f))
                                }
                                if (target != currentSelected) currentOnTabSelected(target)
                            },
                            onDragCancel = {
                                isDraggingHorizontally = false
                                dampedDragAnimation.settleAndRelease(currentSelected.toFloat())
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
                        // + edgeInset/2：药丸宽度比单格窄 edgeInset，不补这一半就会偏左
                        // 减掉 (实际宽 - 常态宽)/2：按下变宽时向两侧对称长，而不是只往右长
                        translationX = edgeInset.toPx() + edgeInset.toPx() / 2f +
                            dampedDragAnimation.value * tabWidth + panelOffset -
                            (size.width - basePillW) / 2f
                    }
                    // 药丸“长个子”：按下时高度 = 常态 + 2 × pressOverhang（上下各鼓出条外），
                    // 横向也宽一点。采样始终 1:1，所以里面的图标不会被放大，只在边缘被折弯。
                    .layout { measurable, _ ->
                        val press = dampedDragAnimation.pressProgress
                        val sway = abs(dampedDragAnimation.velocity).coerceIn(0f, 1f)
                        val w = (basePillW * (1f + 0.49f * press + 0.10f * sway)).roundToInt()
                        val h = (basePillH + 2f * overhangPx * press + basePillH * 0.03f * sway).roundToInt()
                        val placeable = measurable.measure(Constraints.fixed(w, h))
                        layout(w, h) { placeable.place(0, 0) }
                    }
                    .onGloballyPositioned { lensCoordinates = it }
                    .drawBackdrop(
                        backdrop = backdrop,
                        shape = { indicatorShape },
                        effects = {
                            val progress = dampedDragAnimation.pressProgress
                            // 折射集中在透镜边缘，中央保持通透；边缘带一点色散，压住底下的图标/文字
                            vibrancy()
                            lens(
                                // 折射带更宽、位移更大：贴近镜框的图标和导航条边缘被"压"进镜内，
                                // 条的头在镜内看起来比外面小一圈
                                (18f + 4f * progress).dp.toPx(),
                                (12f + 6f * progress).dp.toPx(),
                                chromaticAberration = true,
                                // <1 = 镜内的东西整体"缩一点"：导航条的头和上下边在镜内比外面细，
                                // 1 就是不缩不放；之前 >1 会变成凸透镜鼓包
                                magnification = 1f - 0.15f * progress
                            )
                        },
                        highlight = {
                            val progress = dampedDragAnimation.pressProgress
                            // 高光压低一点，不然镜框被一条白线盖住，彩边就看不见了
                            Highlight.Default.copy(width = 0.7.dp, alpha = 0.34f + 0.22f * progress)
                        },
                        shadow = {
                            val progress = dampedDragAnimation.pressProgress
                            // 按下才有的一圈投影：玻璃鼓起来、离开导航条，影子才落得下去
                            Shadow(
                                radius = (8f + 10f * progress).dp,
                                offset = DpOffset(0.dp, (1f + 3f * progress).dp),
                                color = Color.Black.copy(alpha = 0.12f),
                                alpha = 0.12f + 0.72f * progress
                            )
                        },
                        innerShadow = {
                            val progress = dampedDragAnimation.pressProgress
                            // 内阴影默认 offset=(0, radius)，暗边会全堆在顶部，透镜看起来就"靠上"了；
                            // 这里居中对称，只留一圈柔和的收边
                            InnerShadow(
                                radius = 6f.dp * progress,
                                offset = DpOffset(0.dp, 0.dp),
                                alpha = 0.5f * progress
                            )
                        },
                        onDrawBackdrop = { drawPage ->
                            drawPage()
                            // 把容器玻璃和内容副本也画进同一张采样层：
                            // 药丸盖住的那段导航条、以及底下的图标/文字，都会在玻璃边缘被折射、色散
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
                                // 图标层：先按 1/mag 预放大，正好抵消镜内的缩小 —— 图标大小、位置保持 1:1，
                                // 但它在合成之后仍会被边缘的折射/色散折到
                                val mag = 1f - 0.15f * dampedDragAnimation.pressProgress
                                withTransform({
                                    scale(
                                        1f / mag,
                                        1f / mag,
                                        pivot = Offset(size.width / 2f, size.height / 2f)
                                    )
                                }) {
                                    val inner = this
                                    with(tabsCopy) {
                                        inner.drawBackdrop(
                                            density = inner,
                                            coordinates = coords,
                                            layerBlock = null
                                        )
                                    }
                                }
                            }
                        },
                        onDrawSurface = {
                            val progress = dampedDragAnimation.pressProgress
                            // 鼓起时药丸要更像玻璃、不像一块实心色板：底色和白色高光一起退掉，
                            // 只剩边缘光和折射，底下的导航条与页面透出来
                            val solid = 1f - 0.45f * progress
                            if (pillColor != Color.Transparent) {
                                drawRect(pillColor.copy(alpha = pillColor.alpha * solid))
                            } else {
                                drawRect(accentColor.copy(alpha = (0.03f + 0.05f * progress) * solid))
                            }
                            drawRect(
                                Brush.verticalGradient(
                                    0f to Color.White.copy(alpha = (0.10f + 0.14f * progress) * solid),
                                    0.55f to Color.Transparent
                                )
                            )
                        }
                    )
            ) {}
        }
    }
}
