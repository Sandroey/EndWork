package com.example.mpfor200.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

@Composable
fun FeedGlassCapsule(
    position: Float,
    dragging: Boolean,
    tabWidth: Float,
    onBoundsChanged: (Float, Float, Float, Float, Boolean) -> Unit
) {
    val density = LocalDensity.current
    val horizontalInsetPx = with(density) { 2.dp.toPx() }
    val verticalInsetPx = with(density) { 0.dp.toPx() }
    val scaleFactor = if (dragging) 1.05f else 1.00f

    Box(
        modifier = Modifier
            .fillMaxHeight()
            .width(with(density) { tabWidth.toDp() })
//            .padding(horizontal = 2.dp, vertical = 2.dp)
            .graphicsLayer {
                translationX = tabWidth * position
                scaleX = scaleFactor
                scaleY = scaleFactor
            }
            .onGloballyPositioned { coordinates ->
                val posWin = coordinates.positionInWindow()
                val sz = coordinates.size
                val w = (sz.width.toFloat() - horizontalInsetPx * 2f).coerceAtLeast(1f)
                val h = (sz.height.toFloat() - verticalInsetPx * 2f).coerceAtLeast(1f)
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