package com.example.mpfor200.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

@Composable
fun LiquidGlassCapsule(
    position: Float,
    dragging: Boolean,
    tabWidth: Float,
    onBoundsChanged: (Float, Float, Float, Float, Boolean) -> Unit
) {
    val density = LocalDensity.current

    // 控制小胶囊左右缩进去多少
    val horizontalInsetPx = with(density) {
        10.dp.toPx()
    }

    val verticalInsetPx = with(density) {
        0.dp.toPx()
    }

    // 控制拖动时的小幅放大
    val scaleFactor = if (dragging) {
        1.02f
    } else {
        1.00f
    }

    Box(
        modifier = Modifier
            .fillMaxHeight()

            .width(
                with(density) {
                    tabWidth.toDp()
                }
            )

            // 实际视觉上的胶囊就会更窄
            .padding(
                horizontal = 6.dp,
                vertical = 2.dp
            )

            .graphicsLayer {
                translationX = tabWidth * position

                scaleX = scaleFactor
                scaleY = scaleFactor
            }

            .onGloballyPositioned { coordinates ->

                val posWin = coordinates.positionInWindow()
                val sz = coordinates.size

                val w = sz.width.toFloat() -
                        horizontalInsetPx * 2f

                val h = sz.height.toFloat() -
                        verticalInsetPx * 2f

                onBoundsChanged(
                    posWin.x + horizontalInsetPx,
                    posWin.y + verticalInsetPx,
                    w,
                    h,
                    dragging
                )
            }
    )
}