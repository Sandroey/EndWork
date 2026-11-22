package com.example.mpfor200.ui.theme
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
@Composable
fun LiquidGlass(
    modifier: Modifier = Modifier,
    radius: Int = 28,
    content: @Composable () -> Unit
) {
    val shape = RoundedCornerShape(radius.dp)
    val transition = rememberInfiniteTransition(label = "liquid_glass")
    val lightPosition by transition.animateFloat(
        initialValue = -0.25f,
        targetValue = 1.25f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = 7000,
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "glass_light"
    )
    val shineStart = lightPosition * 1400f - 300f
    val shine = Brush.linearGradient(
        colors = listOf(
            Color.Transparent,
            Color.White.copy(alpha = 0.06f),
            Color.White.copy(alpha = 0.14f),
            Color.Transparent
        ),
        start = Offset(shineStart, -100f),
        end = Offset(shineStart + 360f, 700f)
    )
    val topHighlight = Brush.verticalGradient(
        colors = listOf(
            Color.White.copy(alpha = 0.10f),
            Color.White.copy(alpha = 0.035f),
            Color.Transparent
        )
    )
    Box(
        modifier = modifier
            .clip(shape)
            .background(
                brush = topHighlight,
                shape = shape
            )
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.28f),
                        Color.White.copy(alpha = 0.10f),
                        Color.White.copy(alpha = 0.04f),
                        Color.White.copy(alpha = 0.18f)
                    )
                ),
                shape = shape
            )
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    brush = shine,
                    shape = shape
                )
        )
        content()
    }
}