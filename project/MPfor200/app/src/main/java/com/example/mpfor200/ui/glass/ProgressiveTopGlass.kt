package com.example.mpfor200.ui.glass

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.mpfor200.ui.theme.AppColor
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.drawPlainBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.colorControls
import kotlin.math.cos
import kotlin.math.pow

/**
 * 顶部渐进式柔光玻璃（Progressive Soft-Glow Glass）：
 *  1. 四阶倍频硬件高斯模糊（3dp → 8dp → 16dp → 26dp）逐层用 C² 余弦曲线（一阶导数首尾均为 0）羽化叠加，
 *     让模糊半径随纵坐标连续衰减到 0dp，彻底消除单一高模糊叠加锐利图导致的“重影雾边”和马赫带折痕；
 *  2. 模糊底图在采样前先用页面底色 [baseColor] 填满 padding 外扩区域，避免屏幕顶边与左右边透明漏黑；
 *  3. 顶部单层连续余弦染色罩层使用页面底色 [baseColor]，与页面边缘无缝融为一体，
 *     并在保证状态栏/顶栏图标清晰度的同时让下方滚动照片自然透出柔和氛围光。
 */
@Composable
fun ProgressiveTopGlass(
    backdrop: LayerBackdrop,
    glassHeight: Dp,
    modifier: Modifier = Modifier,
    baseColor: Color = AppColor.background,
    dark: Boolean = AppColor.isDark
) {
    val supportsBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    Box(modifier) {
        if (supportsBlur) {
            ProgressiveBlurTier(
                backdrop = backdrop,
                backdropFill = baseColor,
                blurRadius = 3.dp,
                saturation = if (dark) 1.03f else 1.02f,
                fadeStartFraction = 0.56f,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(glassHeight)
                    .align(Alignment.TopCenter)
            )
            ProgressiveBlurTier(
                backdrop = backdrop,
                backdropFill = baseColor,
                blurRadius = 8.dp,
                saturation = if (dark) 1.06f else 1.04f,
                fadeStartFraction = 0.44f,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(glassHeight * 0.88f)
                    .align(Alignment.TopCenter)
            )
            ProgressiveBlurTier(
                backdrop = backdrop,
                backdropFill = baseColor,
                blurRadius = 16.dp,
                saturation = if (dark) 1.10f else 1.06f,
                fadeStartFraction = 0.30f,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(glassHeight * 0.76f)
                    .align(Alignment.TopCenter)
            )
            ProgressiveBlurTier(
                backdrop = backdrop,
                backdropFill = baseColor,
                blurRadius = 26.dp,
                saturation = if (dark) 1.14f else 1.08f,
                fadeStartFraction = 0.14f,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(glassHeight * 0.62f)
                    .align(Alignment.TopCenter)
            )
        }

        // 单层 C² 平滑余弦染色罩层：全程无拐点、无断层，与页面底色无缝衔接
        val maxTintAlpha = when {
            !supportsBlur -> 0.96f
            dark -> 0.78f
            else -> 0.84f
        }
        val scrimStops = remember(baseColor, maxTintAlpha) {
            val steps = 12
            Array(steps + 1) { i ->
                val t = i.toFloat() / steps
                val cosine = 0.5f * (1f + cos(Math.PI * t).toFloat())
                val alpha = maxTintAlpha * cosine.pow(1.12f)
                t to baseColor.copy(alpha = alpha)
            }
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(colorStops = scrimStops))
        )
    }
}

@Composable
private fun ProgressiveBlurTier(
    backdrop: LayerBackdrop,
    backdropFill: Color,
    blurRadius: Dp,
    saturation: Float,
    fadeStartFraction: Float,
    modifier: Modifier
) {
    val maskStops = remember(fadeStartFraction) {
        val steps = 10
        val start = fadeStartFraction.coerceIn(0f, 0.95f)
        Array(steps + 2) { i ->
            if (i == 0) {
                0f to Color.White
            } else {
                val t = (i - 1).toFloat() / steps
                val pos = start + (1f - start) * t
                val alpha = 0.5f * (1f + cos(Math.PI * t).toFloat())
                pos to Color.White.copy(alpha = alpha)
            }
        }
    }
    Box(
        modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithCache {
                val mask = Brush.verticalGradient(colorStops = maskStops)
                onDrawWithContent {
                    drawContent()
                    drawRect(mask, blendMode = BlendMode.DstIn)
                }
            }
            .drawPlainBackdrop(
                backdrop = backdrop,
                shape = { RectangleShape },
                effects = {
                    colorControls(saturation = saturation)
                    blur(blurRadius.toPx())
                },
                onDrawBackdrop = { drawBackdrop ->
                    val pad = blurRadius.toPx()
                    drawRect(
                        color = backdropFill,
                        topLeft = Offset(-pad, -pad),
                        size = Size(size.width + pad * 2f, size.height + pad * 2f)
                    )
                    drawBackdrop()
                }
            )
    )
}
