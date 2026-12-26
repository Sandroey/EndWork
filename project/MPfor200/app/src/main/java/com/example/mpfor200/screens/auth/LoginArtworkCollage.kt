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
    progress: Float, originalHeight: Dp, stage: LoginStage, moving: Boolean,
    reducedMotion: Boolean, foregroundMotion: Boolean,
    modifier: Modifier = Modifier
) {
    // One entrance per welcome composition; recreated Choice/Form returns never replay it.
    val entrance = remember {
        Animatable(if (stage == LoginStage.Welcome && !reducedMotion) 0f else LOGIN_ART_ENTRY_TOTAL_MS.toFloat())
    }
    val loop = remember { Animatable(0f) }
    val choiceDrift = remember { Animatable(0f) }
    LaunchedEffect(reducedMotion, foregroundMotion, stage, moving) {
        if (reducedMotion) {
            entrance.snapTo(LOGIN_ART_ENTRY_TOTAL_MS.toFloat())
            loop.snapTo(0f)
            choiceDrift.snapTo(0f)
        } else if (foregroundMotion) {
            if (entrance.value < LOGIN_ART_ENTRY_TOTAL_MS) {
                entrance.animateTo(LOGIN_ART_ENTRY_TOTAL_MS.toFloat(),
                    tween((LOGIN_ART_ENTRY_TOTAL_MS - entrance.value).toInt().coerceAtLeast(1),
                        easing = LinearEasing))
            }
            if (stage == LoginStage.Welcome && !moving) {
                choiceDrift.snapTo(0f)
                while (isActive) {
                    val remainingMs = ((1f - loop.value) * LOGIN_ART_LOOP_MS).toInt().coerceAtLeast(1)
                    loop.animateTo(1f, tween(remainingMs, easing = LinearEasing))
                    loop.snapTo(0f) // every card seam is offscreen or identical at phase zero
                }
            } else if (stage == LoginStage.Choice && !moving) {
                // The first swipe already blended every horizontal offset back to its base.
                loop.snapTo(0f)
                while (isActive) {
                    val remainingMs = ((1f - choiceDrift.value) * 10_000f).toInt().coerceAtLeast(1)
                    choiceDrift.animateTo(1f, tween(remainingMs, easing = LinearEasing))
                    choiceDrift.snapTo(0f)
                }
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
        val viewportWidth = maxWidth
        val welcomeWeight = (1f - progress / .90f).coerceIn(0f, 1f)
        val choiceWeight = ((progress - .88f) / .12f).coerceIn(0f, 1f)
        placements.forEachIndexed { index, card ->
            val width = maxWidth * card.width
            PhotoCard(
                res = card.res,
                width = width,
                modifier = Modifier
                    .offset(x = maxWidth * card.x, y = originalHeight * card.y)
                    .graphicsLayer {
                        val entry = if (reducedMotion) LoginCardOffset(0f, 0f)
                            else loginCardEntryOffset(index, entrance.value)
                        val horizontalLoop = if (reducedMotion) 0f else
                            loginCardLoopOffset(card.x, card.width, loop.value) * welcomeWeight
                        val slightDrift = loginArtworkDriftDp(choiceDrift.value, reducedMotion).dp.toPx() * choiceWeight
                        // Original x/y placements, size, asset and stacking order remain unchanged.
                        translationX = viewportWidth.toPx() * (entry.x + horizontalLoop) + slightDrift
                        translationY = -originalHeight.toPx() * travel * card.parallax +
                            originalHeight.toPx() * entry.y + slightDrift * 0.55f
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
