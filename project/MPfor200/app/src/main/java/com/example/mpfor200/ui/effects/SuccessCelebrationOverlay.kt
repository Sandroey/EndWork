package com.example.mpfor200.ui.effects

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.mpfor200.ui.theme.AppColor
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.sin

/**
 * Decorative, non-intercepting celebration of a real completed task, already claimed
 * by its mounted destination. No screen/layout change or delayed business navigation.
 * A pulse has its own one-shot display claim, including across composition lifetimes.
 */
@Composable
internal fun SuccessCelebrationOverlay(
    pulse: SuccessCelebrationPulse?,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier
) {
    if (pulse == null) return
    val resumed = visualEffectsForeground()
    if (!resumed) return
    val context = LocalContext.current
    val colors = AppColor
    val reduceNow = rememberUpdatedState(reducedMotion)
    val visible = remember(pulse) { mutableStateOf(false) }
    val motion = remember(pulse) { mutableStateOf(false) }
    val phase = remember(pulse) { mutableFloatStateOf(0f) }

    LaunchedEffect(pulse, resumed) {
        if (!pulse.consumeDisplay()) return@LaunchedEffect
        visible.value = true
        try {
            motion.value = visualMotionAllowed(context, reduceNow.value)
            if (!motion.value) {
                // Static decorative check; this delay is purely its visible lifetime.
                delay(720L)
                return@LaunchedEffect
            }
            val start = withFrameNanos { it }
            while (isActive) {
                val now = withFrameNanos { it }
                val elapsed = ((now - start).coerceAtLeast(0L) / 1_000_000L)
                if (elapsed >= 720L) break
                if (!visualMotionAllowed(context, reduceNow.value)) {
                    motion.value = false
                    delay((720L - elapsed).coerceAtLeast(0L))
                    break
                }
                phase.floatValue = elapsed / 720f
            }
        } finally {
            visible.value = false
        }
    }
    if (!visible.value) return

    val accent = colors.accent
    val success = colors.success
    val neutral = colors.textSecondary
    Spacer(modifier.drawWithCache {
        val stripW = 3.2.dp.toPx()
        val stripH = 7.5.dp.toPx()
        val dot = 2.6.dp.toPx()
        val checkRadius = 14.dp.toPx()
        val checkStroke = 1.8.dp.toPx()
        val checkCenter = Offset(size.width / 2f, minOf(size.height * 0.19f, 110.dp.toPx()))
        val check = Path().apply {
            moveTo(checkCenter.x - checkRadius * 0.40f, checkCenter.y)
            lineTo(checkCenter.x - checkRadius * 0.09f, checkCenter.y + checkRadius * 0.29f)
            lineTo(checkCenter.x + checkRadius * 0.46f, checkCenter.y - checkRadius * 0.32f)
        }

        onDrawBehind {
            if (size.width <= 0f || size.height <= 0f) return@onDrawBehind
            if (!motion.value) {
                drawCircle(color = accent.copy(alpha = 0.16f), radius = checkRadius,
                    center = checkCenter)
                drawCircle(color = accent.copy(alpha = 0.66f), radius = checkRadius,
                    center = checkCenter, style = Stroke(width = checkStroke))
                drawPath(check, accent, style = Stroke(width = checkStroke, cap = StrokeCap.Round))
                return@onDrawBehind
            }

            val t = phase.floatValue.coerceIn(0f, 1f)
            // A small, restrained two-sided burst, never a full-screen flash. The
            // measured frame fraction describes only the decoration, not task progress.
            val fade = sin((PI * t).toFloat()).coerceIn(0f, 1f)
            if (fade <= 0f) return@onDrawBehind
            for (i in 0 until 20) {
                val side = if (i % 2 == 0) -1f else 1f
                val lane = (i / 2) / 9f
                val spread = 0.04f + 0.16f * lane
                val fromCenter = 0.12f + 0.02f * (i % 3)
                val x = size.width * (0.5f + side * (fromCenter + spread * t))
                val y = size.height * (0.26f + 0.065f * lane -
                    (0.10f + 0.065f * lane) * t + 0.22f * t * t)
                val pivot = Offset(x, y)
                val base = when (i % 6) {
                    0 -> success
                    3 -> neutral
                    else -> accent
                }
                val tint = base.copy(alpha = fade * if (i % 3 == 0) 0.66f else 0.80f)
                if (i % 3 == 0) {
                    drawCircle(tint, radius = dot, center = pivot)
                } else {
                    val angle = (i * 31f + side * 110f * t) % 360f
                    rotate(angle, pivot) {
                        drawRoundRect(tint, topLeft = Offset(x - stripW / 2f, y - stripH / 2f),
                            size = Size(stripW, stripH), cornerRadius = CornerRadius(stripW / 2f))
                    }
                }
            }
        }
    })
}
