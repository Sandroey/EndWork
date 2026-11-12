package com.example.mpfor200.ui.glass

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import com.example.mpfor200.ui.theme.AppColor

/**
 * 底部导航的「液态水滴」指示器。
 *
 * 参照 iOS 26 Liquid Glass 与支付宝 / 酷安的底部导航：
 *   · 静止：一枚规整的胶囊，上方有一道镜面高光；
 *   · 按住：整体放大并轻微上浮，边缘圆角变大（水滴被"顶起来"）；
 *   · 拖动：沿拖动方向**拉长**、垂直方向**压扁**（squash & stretch），
 *           身后拖出一条逐渐收窄的"尾巴"，松手后用带过冲的 spring 回弹。
 *
 * 全部用 Canvas 自绘：原生 LiquidGlassView 在尺寸变化时会重建内部实现，
 * 运行时改参数会撞空引用，所以形变必须由绘制层承担。
 */
@Composable
fun NavDroplet(
    /** 当前连续位置（0..tabCount-1），拖动时随手指滑动 */
    progress: Float,
    /** 是否处于按住/拖动状态 */
    dragging: Boolean,
    /** 拖动强度 0..1，用于拉长与拖尾长度 */
    stretch: Float,
    /** 单个 Tab 的像素宽度 */
    tabWidthPx: Float,
    modifier: Modifier = Modifier
) {
    // 按住时放大：dampingRatio 调低，回弹有"果冻"过冲
    val press by animateFloatAsState(
        targetValue = if (dragging) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.36f, stiffness = 420f),
        label = "droplet_press"
    )
    val drag by animateFloatAsState(
        targetValue = stretch.coerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = 0.5f, stiffness = 600f),
        label = "droplet_stretch"
    )

    Canvas(modifier) {
        val baseW = tabWidthPx
        val baseH = size.height

        // 拉长 / 压扁：横向 +22%，纵向 -8%，制造液体被拖拽的体积守恒感
        val w = baseW * (1f + 0.06f * press + 0.22f * drag)
        val h = baseH * (1f + 0.06f * press - 0.08f * drag)
        val cx = tabWidthPx * progress + baseW / 2f
        val cy = size.height / 2f - 2.dp.toPx() * press

        val radius = CornerRadius(h / 2f, h / 2f)

        // ---- 尾巴：沿拖动方向拖出、逐渐收窄 ----
        if (drag > 0.02f) {
            val tailW = w * (0.35f + 0.45f * drag)
            val tailH = h * (0.62f + 0.18f * (1f - drag))
            // 尾巴贴在拖动来的方向（progress 减小的方向）
            val tailCx = cx - w * 0.42f * drag
            translate(left = tailCx - tailW / 2f, top = cy - tailH / 2f) {
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        listOf(
                            AppColor.accent.copy(alpha = 0f),
                            AppColor.accent.copy(alpha = 0.18f + 0.16f * drag)
                        )
                    ),
                    size = Size(tailW, tailH),
                    cornerRadius = CornerRadius(tailH / 2f, tailH / 2f)
                )
            }
        }

        // ---- 本体 ----
        translate(left = cx - w / 2f, top = cy - h / 2f) {
            // 主体：竖向渐变，上亮下沉，像一滴水
            drawRoundRect(
                brush = Brush.verticalGradient(
                    listOf(
                        AppColor.accent.copy(alpha = 0.30f + 0.12f * press),
                        AppColor.accent.copy(alpha = 0.10f + 0.06f * press)
                    )
                ),
                size = Size(w, h),
                cornerRadius = radius
            )

            // 镜面高光：顶部一条内嵌的白弧
            val glossH = h * 0.42f
            drawRoundRect(
                brush = Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = 0.34f + 0.20f * press),
                        Color.White.copy(alpha = 0f)
                    )
                ),
                size = Size(w * 0.86f, glossH),
                topLeft = Offset(w * 0.07f, h * 0.08f),
                cornerRadius = CornerRadius(glossH / 2f, glossH / 2f)
            )

            // 边缘：一圈随按住变亮的玻璃描边
            drawRoundRect(
                color = Color.White.copy(alpha = 0.16f + 0.22f * press),
                size = Size(w, h),
                cornerRadius = radius,
                style = Stroke(width = 1.dp.toPx())
            )
        }

        // ---- 焦点高光：按住时在中心浮起一小团白光 ----
        if (press > 0.01f) {
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(
                        Color.White.copy(alpha = 0.28f * press),
                        Color.Transparent
                    ),
                    center = Offset(cx, cy - h * 0.18f),
                    radius = w * 0.42f
                ),
                radius = w * 0.42f,
                center = Offset(cx, cy - h * 0.18f)
            )
        }
    }
}

/** 供外部估算拖尾需要的横向空间 */
internal fun dropletExtraWidth(tabWidthPx: Float, stretch: Float): Int =
    (tabWidthPx * 0.35f * stretch.coerceIn(0f, 1f)).toInt()

private fun Path.unused() = this