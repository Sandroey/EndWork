package com.example.mpfor200.ui.effects

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.example.mpfor200.ui.theme.AppColor
import kotlinx.coroutines.delay
import kotlin.math.*

private val LocalLook = staticCompositionLocalOf<State<Offset>?> { null }

/** 只观察初始分发，不消费滚动、缩放或快门手势。 */
@Composable
internal fun GazeHost(content: @Composable () -> Unit) {
    val look = remember { mutableStateOf(Offset.Unspecified) }
    var down by remember { mutableStateOf(false) }
    LaunchedEffect(down) {
        if (!down) {
            delay(1250)
            look.value = Offset.Unspecified
        }
    }
    CompositionLocalProvider(LocalLook provides look) {
        Box(Modifier.fillMaxSize().pointerInput(Unit) {
            awaitPointerEventScope {
                try {
                    while (true) {
                        val changes = awaitPointerEvent(PointerEventPass.Initial).changes
                        val finger = changes.firstOrNull { it.pressed }
                        down = finger != null
                        if (finger != null) look.value = finger.position
                    }
                } finally {
                    down = false
                }
            }
        }) { content() }
    }
}

@Composable
private fun cycle(duration: Int): State<Float> =
    rememberInfiniteTransition(label = "助手").animateFloat(
        0f, 1f, infiniteRepeatable(tween(duration, easing = LinearEasing)), label = "律动"
    )

@Composable
internal fun Ghost(modifier: Modifier, working: Boolean = false, label: String? = null) {
    val seed = AppColor.accent
    val look = LocalLook.current?.value ?: Offset.Unspecified
    var center by remember { mutableStateOf(Offset.Zero) }
    val delta = if (look == Offset.Unspecified) Offset.Zero else look - center
    val aim = delta / max(115f, delta.getDistance())
    val dx by animateFloatAsState(aim.x, spring(stiffness = 320f), label = "视线横向")
    val dy by animateFloatAsState(aim.y, spring(stiffness = 320f), label = "视线纵向")
    val beat by cycle(if (working) 1600 else 4400)
    val body = remember { Path() }
    val ink = Color(0xFF151732)
    val glow = lerp(seed, Color(0xFF9280FF), .46f)
    Canvas(modifier.onGloballyPositioned { center = it.positionInRoot() + Offset(it.size.width / 2f, it.size.height / 2f) }
        .semantics { if (label != null) contentDescription = label }) {
        val u = size.minDimension / 100f
        val t = beat * 6.283185f
        val bob = sin(t * 2f) * (if (working) 5f else 3f)
        scale(u, pivot = Offset.Zero) {
            translate(0f, bob) {
                rotate(dx * 6f, Offset(50f, 52f)) {
                    body.reset()
                    body.moveTo(9f, 80f)
                    body.cubicTo(14f, 57f, 2f, 10f, 49f, 8f)
                    body.cubicTo(95f, 6f, 87f, 55f, 92f, 78f)
                    body.cubicTo(95f, 95f, 81f, 96f, 73f, 86f + bob)
                    body.cubicTo(65f, 76f + bob, 62f, 96f, 49f, 94f)
                    body.cubicTo(39f, 94f, 34f, 76f - bob, 26f, 86f - bob)
                    body.cubicTo(19f, 96f, 6f, 94f, 9f, 80f)
                    drawPath(body, Brush.radialGradient(
                        0f to Color.White, .50f to Color(0xFFF5F5FF), .78f to lerp(Color.White, glow, .43f),
                        1f to glow, center = Offset(37f, 32f), radius = 71f))
                    drawPath(body, glow.copy(alpha = .64f), style = Stroke(1.9f))
                    drawArc(Color.White.copy(.86f), 202f, 48f, false, Offset(19f, 16f),
                        androidx.compose.ui.geometry.Size(58f, 58f), style = Stroke(4f, cap = StrokeCap.Round))
                    translate(dx * 11f, dy * 10f) {
                        val blink = (abs(beat - .76f) * 42f).coerceIn(.11f, 1f)
                        for (side in listOf(-1f, 1f)) {
                            val eye = Offset(50f + 14f * side, 47f)
                            drawCircle(Color(0x55FF7FA9), 5f, eye + Offset(8f * side, 11f))
                            scale(.75f, blink, eye) {
                                drawCircle(ink, 9f, eye)
                                drawCircle(Color.White, 2.7f, eye + Offset(-2f + dx * 2f, -3f + dy * 2f))
                            }
                        }
                        drawArc(ink, 15f, 150f, false, Offset(45f, 54f),
                            androidx.compose.ui.geometry.Size(10f, 7f), style = Stroke(2.6f, cap = StrokeCap.Round))
                    }
                }
            }
        }
    }
}

/** 球面上的光点按不同经纬度转动，背面的点更暗、更小。 */
@Composable
internal fun ThinkingOrb(modifier: Modifier) {
    val phase by cycle(3600)
    val seed = AppColor.accent
    val alt = lerp(seed, Color(0xFF857BFF), .74f)
    Canvas(modifier.semantics { contentDescription = "正在思考" }) {
        val t = phase * 6.283185f
        val r = size.minDimension * (.405f + sin(t * 2) * .03f)
        drawCircle(Brush.radialGradient(listOf(seed.copy(.32f), alt.copy(.0f)), radius = r * 1.23f), r * 1.23f)
        for (i in 0 until 116) {
            val y = (i + .5f) / 58f - 1f
            val a = i * 2.399963f + t + sin(t * 2 + y * 4) * .6f
            val m = sqrt(1 - y * y)
            val x = m * cos(a)
            val z = m * sin(a)
            val p = center + Offset(x * .86f - y * .5f, y * .86f + x * .5f) * r
            drawCircle(if (y > 0) seed else alt, r * (.058f + .031f * z), p, alpha = .66f + z * .32f)
        }
    }
}

/** 音量控制光带的高度，识别阶段聚拢成一束左右扫动的光。 */
@Composable
internal fun VoiceGlow(level: Float, processing: Boolean, modifier: Modifier) {
    val volume by animateFloatAsState(level.coerceIn(0f, 1f), tween(100), label = "语音音量")
    val phase by cycle(2300)
    val dyes = listOf(Color(0xFF4F82FF), Color(0xFF31E3D5), AppColor.accent, Color(0xFFBC66FE), Color(0xFFFF81A1))
    Canvas(modifier) {
        val t = phase * 6.283185f
        val w = size.width
        val h = size.height
        clipRect {
            dyes.forEachIndexed { i, dye ->
                val x = if (processing) .5f + .32f * sin(t) + (i - 2) * .047f
                    else .1f + i * .2f + .07f * sin(t + i)
                val lift = if (processing) .43f else .20f + (.13f + .63f * volume) * (.72f + .28f * cos(i * 3f + t * 3f))
                val o = Offset(x * w, h * 1.08f)
                val r = w * if (processing) .23f else .38f
                scale(1f, h * (lift + .11f) / r.coerceAtLeast(1f), pivot = o) {
                    drawCircle(Brush.radialGradient(0f to dye, .42f to dye.copy(.66f),
                        1f to dye.copy(0f), center = o, radius = r.coerceAtLeast(1f)), r, o)
                }
            }
        }
    }
}
