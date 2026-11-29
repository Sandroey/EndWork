package com.example.mpfor200.screens.gallery

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlin.math.abs

/**
 * 可缩放的照片（大图浏览页的单页内容）。
 *
 * 手势分工（三种状态互斥，避免"放大后还想翻页"这类混乱）：
 *   · **双指**：缩放。松手时 scale<1 回弹到 1（摊开铺满），scale>MAX 钳到 MAX
 *     （固定一个可用倍率，而不是无限放大成一堆马赛克）；
 *   · **单指 / scale>1**：平移，且限制在图像边界内；
 *   · **单指 / scale≈1**：竖向拖动交给外层（下滑退出、上滑展开详情），
 *     横向不消费 —— 留给 HorizontalPager 翻页。
 *
 * 实现约束：`awaitEachGesture` 的块是 `AwaitPointerEventScope`，属于 **restricted
 * suspend** 上下文，里面只能调 `awaitPointerEvent` 这类受限挂起函数，
 * 不能直接调 `Animatable.snapTo` / `animate`。所以缩放与位移都用普通 State 记录，
 * 松手后的回弹动画交给 [LaunchedEffect] 里的 `animate()` 驱动。
 */
private const val MIN_SCALE = 1f
private const val MAX_SCALE = 4f

@Composable
fun ZoomablePhoto(
    /** Coil 能吃的任意图片模型：Uri / URL 字符串 / File / Drawable */
    model: Any?,
    contentDescription: String?,
    /** 当前缩放；父层要据此决定 Pager 是否可翻页 */
    onScaleChanged: (Float) -> Unit,
    /** 竖向拖动增量（scale≈1 时）：>0 下滑、<0 上滑 */
    onVerticalDrag: (Float) -> Unit,
    /** 竖向拖动结束，参数是总位移 */
    onVerticalDragEnd: (Float) -> Unit,
    onTap: () -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    var scale by remember(model) { mutableFloatStateOf(1f) }
    var offset by remember(model) { mutableStateOf(Offset.Zero) }
    /** 松手后的目标缩放；非空时由 LaunchedEffect 动画过去 */
    var settleTo by remember(model) { mutableStateOf<Float?>(null) }

    val currentOnScale = rememberUpdatedState(onScaleChanged)
    val currentOnVDrag = rememberUpdatedState(onVerticalDrag)
    val currentOnVDragEnd = rememberUpdatedState(onVerticalDragEnd)
    val currentOnTap = rememberUpdatedState(onTap)

    // 松手回弹：scale<1 → 1（摊开）；scale>MAX → MAX（固定倍率）；其余保持
    LaunchedEffect(settleTo) {
        val target = settleTo ?: return@LaunchedEffect
        val spec = spring<Float>(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        )
        val startScale = scale
        animate(startScale, target, animationSpec = spec) { v, _ -> scale = v }
        if (abs(target - MIN_SCALE) < 1e-3f) {
            // 回到 1× 时位移必须归零，否则照片会歪在一角
            val startOffset = offset
            animate(0f, 1f, animationSpec = spec) { t, _ ->
                offset = Offset(startOffset.x * (1f - t), startOffset.y * (1f - t))
            }
        }
        currentOnScale.value(scale)
        settleTo = null
    }

    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val boxW = constraints.maxWidth.toFloat()
        val boxH = constraints.maxHeight.toFloat()
        val slop = with(density) { 7.dp.toPx() }

        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                }
                .pointerInput(model, boxW, boxH) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var multi = false
                        var totalDy = 0f
                        var totalDx = 0f
                        var lastX = down.position.x
                        var lastY = down.position.y

                        var event = awaitPointerEvent()
                        while (event.changes.any { it.pressed }) {
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.size >= 2) {
                                multi = true
                                val zoom = event.calculateZoom()
                                val pan = event.calculatePan()
                                if (zoom != 1f || pan != Offset.Zero) {
                                    // 允许短暂越过上下限，松手时再回弹/钳制，手感更"跟手"
                                    scale = (scale * zoom).coerceIn(MIN_SCALE * 0.6f, MAX_SCALE * 1.4f)
                                    offset += pan
                                    if (scale > 1.02f) {
                                        val maxX = (boxW * (scale - 1f)) / 2f
                                        val maxY = (boxH * (scale - 1f)) / 2f
                                        offset = Offset(
                                            offset.x.coerceIn(-maxX, maxX),
                                            offset.y.coerceIn(-maxY, maxY)
                                        )
                                    } else {
                                        offset = Offset.Zero
                                    }
                                    currentOnScale.value(scale)
                                    event.changes.forEach { it.consume() }
                                }
                            } else if (pressed.size == 1) {
                                val change = pressed[0]
                                val dx = change.position.x - lastX
                                val dy = change.position.y - lastY
                                lastX = change.position.x
                                lastY = change.position.y

                                if (scale > 1.02f) {
                                    // 放大态：单指平移
                                    offset += Offset(dx, dy)
                                    val maxX = (boxW * (scale - 1f)) / 2f
                                    val maxY = (boxH * (scale - 1f)) / 2f
                                    offset = Offset(
                                        offset.x.coerceIn(-maxX, maxX),
                                        offset.y.coerceIn(-maxY, maxY)
                                    )
                                    change.consume()
                                } else {
                                    totalDy += dy
                                    totalDx += dx
                                    // 竖向优先：明显竖直才交给外层，否则留给 Pager 横滑
                                    if (abs(totalDy) > slop && abs(totalDy) > abs(totalDx) * 1.15f) {
                                        currentOnVDrag.value(totalDy)
                                        change.consume()
                                    }
                                }
                            }
                            event = awaitPointerEvent()
                        }

                        // ---- 手势结束 ----
                        if (multi) {
                            when {
                                scale < MIN_SCALE -> settleTo = MIN_SCALE
                                scale > MAX_SCALE -> settleTo = MAX_SCALE
                                else -> currentOnScale.value(scale)
                            }
                        } else if (scale <= 1.02f && abs(totalDy) > slop) {
                            currentOnVDragEnd.value(totalDy)
                        } else if (abs(totalDx) < slop && abs(totalDy) < slop) {
                            currentOnTap.value()
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            AsyncImage(
                model = model,
                contentDescription = contentDescription,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}