package com.example.mpfor200.ui.glass

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

/**
 * 液态玻璃透镜（Apple Liquid Glass 的底部导航指示器）。
 *
 * 参考实机效果：选中项不是一块色块，而是**一枚圆形玻璃透镜**压在导航条上，
 * 把下面的图标**放大并弯折**，圆边有强色散彩边，按住时透镜变大。
 *
 * 实现要点（不需要背景采样，因此没有 PixelCopy 的开销与 OOM）：
 *   1. 同一排内容画两遍 —— 底层正常，上层整体放大后用圆形裁切，
 *      裁切圆心跟随选中位置。透镜里看到的就是"被放大的图标"，视觉上等价于折射放大。
 *   2. 圆边叠三圈错位的彩色描边（红/绿/蓝，叠加混合），模拟色散。
 *   3. 顶缘再加一道白色高光弧，制造玻璃厚度。
 *   4. 按住时半径与放大倍率一起用 spring 抬起，松手回弹。
 *
 * 拖动时圆心在两枚图标之间连续移动，透镜会把沿途的图标依次"放大扫过"，
 * 这就是参考图里那个游动玻璃球的观感。
 */
@Composable
fun NavLensHost(
    /** 透镜圆心 X（像素） */
    lensCx: Float,
    /** 透镜半径（像素） */
    lensRadius: Float,
    /** 放大倍率，参考值 1.65 */
    magnification: Float,
    dragging: Boolean,
    modifier: Modifier = Modifier,
    /** 导航条那一排内容（会被绘制两遍） */
    content: @Composable (Boolean) -> Unit
) {
    val press by animateFloatAsState(
        targetValue = if (dragging) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.42f, stiffness = 380f),
        label = "lens_press"
    )
    val radius = lensRadius * (1f + 0.14f * press)
    val zoom = magnification + 0.10f * press

    Box(modifier) {
        // ---- 底层：正常尺寸 ----
        content(true)

        // ---- 上层：放大后裁成圆形，形成透镜内的放大像 ----
        Box(
            Modifier
                .fillMaxSize()
                .drawWithContent {
                    val lens = Path().apply {
                        addOval(
                            androidx.compose.ui.geometry.Rect(
                                center = Offset(lensCx, size.height / 2f),
                                radius = radius
                            )
                        )
                    }
                    clipPath(lens) { this@drawWithContent.drawContent() }
                }
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = zoom
                        scaleY = zoom
                        // 以透镜圆心为缩放原点，保证被放大的正是圆心下的那枚图标
                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(
                            pivotFractionX = (lensCx / size.width).coerceIn(0f, 1f),
                            pivotFractionY = 0.5f
                        )
                    }
            ) {
                content(false)
            }
        }

        // ---- 透镜边缘：高光 + 色散 ----
        Box(
            Modifier
                .fillMaxSize()
                .drawWithContent {
                    drawContent()
                    val c = Offset(lensCx, size.height / 2f)
                    // 玻璃内的极淡染色，让透镜稍微"压暗"一点背景
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(
                                Color.White.copy(alpha = 0.06f + 0.06f * press),
                                Color.Transparent
                            ),
                            center = c,
                            radius = radius
                        ),
                        radius = radius,
                        center = c
                    )
                    // 色散：三圈错位描边
                    drawCircle(
                        color = Color(0xFFFF3355).copy(alpha = 0.28f + 0.18f * press),
                        radius = radius + 1.2.dp.toPx(),
                        center = Offset(c.x - 0.8.dp.toPx(), c.y),
                        style = Stroke(width = 1.4.dp.toPx()),
                        blendMode = BlendMode.Screen
                    )
                    drawCircle(
                        color = Color(0xFF33FF88).copy(alpha = 0.22f + 0.14f * press),
                        radius = radius + 1.2.dp.toPx(),
                        center = c,
                        style = Stroke(width = 1.4.dp.toPx()),
                        blendMode = BlendMode.Screen
                    )
                    drawCircle(
                        color = Color(0xFF3366FF).copy(alpha = 0.28f + 0.18f * press),
                        radius = radius + 1.2.dp.toPx(),
                        center = Offset(c.x + 0.8.dp.toPx(), c.y),
                        style = Stroke(width = 1.4.dp.toPx()),
                        blendMode = BlendMode.Screen
                    )
                    // 主描边（细而硬，制造厚度）
                    drawCircle(
                        color = Color.White.copy(alpha = 0.42f + 0.25f * press),
                        radius = radius,
                        center = c,
                        style = Stroke(width = 1.dp.toPx())
                    )
                    // 顶缘高光弧
                    drawArc(
                        color = Color.White.copy(alpha = 0.55f),
                        startAngle = 200f,
                        sweepAngle = 140f,
                        useCenter = false,
                        topLeft = Offset(c.x - radius * 0.92f, c.y - radius * 0.92f),
                        size = androidx.compose.ui.geometry.Size(radius * 1.84f, radius * 1.84f),
                        style = Stroke(width = 2.dp.toPx())
                    )
                }
        )
    }
}