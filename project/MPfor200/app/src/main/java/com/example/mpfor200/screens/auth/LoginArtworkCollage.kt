package com.example.mpfor200.screens.auth

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.mpfor200.R
import com.example.mpfor200.ui.theme.AppColor
import kotlinx.coroutines.isActive

private data class PhotoCardPlacement(val res: Int, val x: Float, val y: Float, val width: Float, val parallax: Float = 1f)

/**
 * Fixed, original local sample photography. Positions derive from the full viewport rather than
 * the shrinking sheet, so cards retreat beyond the clipped top and sides instead of becoming tiles.
 * These demonstration images are generated, not user photographs or Luma assets.
 */
@Composable
internal fun LoginArtworkCollage(
    progress: Float, originalHeight: Dp, reducedMotion: Boolean, foregroundMotion: Boolean,
    modifier: Modifier = Modifier
) {
    val phase = remember { Animatable(0f) }
    LaunchedEffect(reducedMotion, foregroundMotion) {
        if (reducedMotion) phase.snapTo(0f)
        else if (foregroundMotion) {
            while (isActive) {
                val remainingMs = ((1f - phase.value) * 14_000f).toInt().coerceAtLeast(1)
                phase.animateTo(1f, tween(remainingMs, easing = LinearEasing))
                phase.snapTo(0f) // the periodic offset is continuous across this seam
            }
        }
    }
    BoxWithConstraints(modifier.clearAndSetSemantics {}) {
        val travel = loginArtworkTravel(progress)
        val placements = listOf(
            PhotoCardPlacement(R.drawable.login_photo_0, 0.62f, 0.135f, 0.31f, 0.96f),
            PhotoCardPlacement(R.drawable.login_photo_2, 0.86f, 0.115f, 0.32f, 0.92f),
            PhotoCardPlacement(R.drawable.login_photo_4, -0.11f, 0.305f, 0.34f, 1.05f),
            PhotoCardPlacement(R.drawable.login_photo_1, 0.12f, 0.232f, 0.31f, 1.02f),
            PhotoCardPlacement(R.drawable.login_photo_3, 0.49f, 0.365f, 0.41f, 1.03f),
            PhotoCardPlacement(R.drawable.login_photo_5, 0.80f, 0.447f, 0.32f, 0.98f),
            PhotoCardPlacement(R.drawable.login_photo_2, -0.06f, 0.535f, 0.32f, 1.13f)
        )
        placements.forEach { card ->
            val width = maxWidth * card.width
            PhotoCard(
                res = card.res,
                width = width,
                modifier = Modifier
                    .offset(x = maxWidth * card.x, y = originalHeight * card.y)
                    .graphicsLayer {
                        // One shared drift preserves the exact relative placement of all seven cards.
                        translationY = -originalHeight.toPx() * travel * card.parallax +
                            loginArtworkDriftDp(phase.value, reducedMotion).dp.toPx()
                    }
            )
        }
    }
}

@Composable
private fun PhotoCard(res: Int, width: Dp, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(15.dp)
    val frame = if (AppColor.isDark) Color(0xFF353638) else Color(0xFFF9FAFA)
    val edge = if (AppColor.isDark) Color(0xFF55565A) else Color(0xFFD8DADD)
    Box(
        modifier.size(width)
            .shadow(10.dp, shape, clip = false)
            .clip(shape).background(frame)
            .border(0.65.dp, edge, shape)
            .padding(7.dp)
    ) {
        Image(
            painter = painterResource(res),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(9.dp))
        )
    }
}
