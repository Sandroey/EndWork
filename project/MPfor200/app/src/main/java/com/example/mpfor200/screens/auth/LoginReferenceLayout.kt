package com.example.mpfor200.screens.auth

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.Radius
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.sqrt

private val rose = Color(0xFFD34AA9)
private val coral = Color(0xFFEE657D)
private val amber = Color(0xFFF0A33B)
private val gradientColors = listOf(rose, coral, amber)

@Composable
internal fun LoginPastelBackdrop(modifier: Modifier = Modifier) {
    val palette = AppColor
    Canvas(modifier) {
        val base = if (palette.isDark) palette.backgroundElevated else Color.White
        drawRect(base)
        val upper = if (palette.isDark) listOf(Color(0xFF493346), Color(0xFF493B36), Color(0xFF253F46))
            else listOf(Color(0xFFF8D4E0), Color(0xFFFFE7CB), Color(0xFFBCEEF0))
        val fadeH = size.height * 0.80f
        drawRect(Brush.horizontalGradient(upper), size = Size(size.width, fadeH))
        drawRect(
            Brush.verticalGradient(
                0f to Color.Transparent, 0.40f to base.copy(alpha = 0.12f),
                0.78f to base.copy(alpha = 0.90f), 1f to base,
                startY = 0f, endY = fadeH
            ),
            size = Size(size.width, fadeH)
        )
    }
}

/** Fixed lower actions; full-height artwork panel reveals them at the 65%/45% anchors. */
@Composable
internal fun LoginReferenceLayout(
    stage: LoginStage,
    progress: Float,
    dragging: Boolean,
    temporaryPreview: Boolean,
    reducedMotion: Boolean,
    foregroundMotion: Boolean,
    compact: Boolean,
    heroGesture: Modifier,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onEmail: () -> Unit,
    onRegister: () -> Unit,
    onGuest: () -> Unit
) {
    val palette = AppColor
    val ground = if (palette.isDark) palette.background else Color.White
    BoxWithConstraints(Modifier.fillMaxSize().background(ground).clipToBounds()) {
        val viewport = maxHeight
        val reveal = progress.coerceIn(0f, 2f)
        val preview = if (temporaryPreview && stage == LoginStage.Choice && !reducedMotion)
            loginPreviewFraction(reveal) else 0f
        val animateTagline = stage == LoginStage.Choice && !dragging && foregroundMotion && !reducedMotion
        val staticTagline = stage == LoginStage.Welcome || reducedMotion
        val visibleHero = if (compact) {
            val welcome = 470.dp
            val first = 310.dp
            val second = 265.dp
            if (reveal < 1f) welcome + (first - welcome) * reveal
            else first + (second - first) * (reveal - 1f)
        } else viewport * loginHeroFraction(progress)
        val showChoices = stage != LoginStage.Welcome || reveal > 0.08f
        val controlsEnabled = stage != LoginStage.Welcome && !dragging

        if (compact) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                WelcomePanel(
                    stage, reveal, viewport.coerceAtLeast(530.dp), visibleHero,
                    Modifier.fillMaxWidth(), dragging, compact,
                    reducedMotion, foregroundMotion, heroGesture, onNext, onPrevious
                )
                if (showChoices) {
                    // Keep a stable, zero-height slot at the committed Choice anchor. Its height
                    // follows the preview continuously; the draw threshold never changes layout.
                    Box(Modifier.fillMaxWidth().height(76.dp * preview).clipToBounds()) {
                        if (preview > 0f) RevealHint(preview, Modifier.fillMaxSize())
                    }
                    AuthChoices(controlsEnabled, onEmail, onRegister, onGuest,
                        animateTagline = animateTagline, staticTagline = staticTagline)
                }
            }
        } else {
            // Authentication choices stay at the same coordinates in both revealed stages.
            if (showChoices) {
                AuthChoices(
                    controlsEnabled, onEmail, onRegister, onGuest,
                    animateTagline = animateTagline, staticTagline = staticTagline,
                    modifier = Modifier.align(Alignment.BottomCenter)
                        .then(if (!controlsEnabled) Modifier.clearAndSetSemantics {} else Modifier)
                )
            }
            if (showChoices) {
                val gap = (viewport - visibleHero - 236.dp).coerceAtLeast(0.dp)
                // Keep the same blank region composed through a drag (even when it shrinks);
                // the existing hint visibility/size is unchanged and auth controls remain outside.
                Box(Modifier.fillMaxWidth().offset(y = visibleHero).height(gap).then(heroGesture)) {
                    if (preview > 0.015f && gap > 12.dp)
                        RevealHint(preview, Modifier.fillMaxSize())
                }
            }
            WelcomePanel(
                stage, reveal, viewport, visibleHero,
                heroGesture.align(Alignment.TopCenter).fillMaxWidth(),
                dragging, compact, reducedMotion, foregroundMotion, Modifier, onNext, onPrevious
            )
        }
    }
}

@Composable
private fun WelcomePanel(
    stage: LoginStage,
    progress: Float,
    viewport: Dp,
    height: Dp,
    modifier: Modifier,
    dragging: Boolean,
    compact: Boolean,
    reducedMotion: Boolean,
    foregroundMotion: Boolean,
    compactGesture: Modifier,
    onNext: () -> Unit,
    onPrevious: () -> Unit
) {
    val p = progress.coerceIn(0f, 2f)
    val palette = AppColor
    val r = 32.dp * p.coerceIn(0f, 1f)
    val shape = RoundedCornerShape(bottomStart = r, bottomEnd = r)
    val surface = if (palette.isDark) palette.backgroundElevated else Color.White
    val welcome = stage == LoginStage.Welcome
    val firstLeg = p.coerceIn(0f, 1f)
    val bottomPadding = 22.dp + (10.dp - 22.dp) * firstLeg
    val brandLag = loginBrandParallaxDp(p, viewport.value).dp +
        (if (welcome) 8.dp * firstLeg else -8.dp * (1f - firstLeg))
    Box(
        modifier.height(height).shadow(18.dp * p.coerceIn(0f, 1f), shape, clip = false)
            .clip(shape).background(surface)
    ) {
        LoginPastelBackdrop(Modifier.fillMaxSize())
        LoginArtworkCollage(progress = p, originalHeight = viewport, stage = stage, moving = dragging,
            reducedMotion = reducedMotion, foregroundMotion = foregroundMotion, modifier = Modifier.fillMaxSize())
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(if (compact) 188.dp else 228.dp)
            .background(Brush.verticalGradient(listOf(Color.Transparent, surface.copy(alpha = 0.90f), surface))))

        // Lower branding is anchored to the bottom edge of the moving white sheet.
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = bottomPadding),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val titleSize = if (compact) 29.sp else 37.sp
            val lineHeight = if (compact) 36.sp else 46.sp
            Text(
                "留白", color = if (palette.isDark) palette.textMuted else Color(0xFFB8BABD),
                fontSize = 27.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp,
                modifier = Modifier.graphicsLayer { translationY = brandLag.toPx() }
            )
            Spacer(Modifier.height(11.dp))
            Text(
                "在留白里", fontSize = titleSize, lineHeight = lineHeight,
                color = palette.textPrimary, fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier.graphicsLayer { translationY = brandLag.toPx() }.semantics { heading() }
            )
            Text(
                "留下你的视角",
                style = TextStyle(
                    brush = Brush.horizontalGradient(gradientColors),
                    fontSize = titleSize, lineHeight = lineHeight, fontWeight = FontWeight.Bold
                ),
                textAlign = TextAlign.Center,
                modifier = Modifier.graphicsLayer { translationY = brandLag.toPx() }
            )
            val buttonSpace = if (compact) 18.dp + (12.dp - 18.dp) * firstLeg
                else 32.dp + (20.dp - 32.dp) * firstLeg
            if (welcome) {
                Spacer(Modifier.height(buttonSpace))
                Box(
                    Modifier.size(56.dp).clip(CircleShape)
                        .background(Brush.linearGradient(gradientColors))
                        .then(compactGesture)
                        .clickable(enabled = !dragging, role = Role.Button, onClick = onNext),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.ArrowDownward, contentDescription = "继续，展开登录选项",
                        tint = Color.White, modifier = Modifier.size(27.dp))
                }
            } else {
                Spacer(Modifier.height(buttonSpace))
                Box(
                    Modifier.width(64.dp).height(48.dp).then(compactGesture)
                        .then(if (stage == LoginStage.Choice) Modifier.clickable(
                            enabled = !dragging && !reducedMotion, role = Role.Button, onClick = onNext
                        ).semantics { contentDescription = "临时预览上拉提示" }
                        else Modifier.clearAndSetSemantics {}),
                    contentAlignment = Alignment.Center
                ) {
                    Box(Modifier.width(35.dp).height(4.dp)
                        .clip(CircleShape).background(if (palette.isDark) palette.strokeStrong else Color(0xFFE3E4E6)))
                }
            }
        }

        // Navigation remains available without a gesture, without moving the artwork or title.
        Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (!welcome) {
                IconButton(onClick = onPrevious, enabled = !dragging) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回上一步", tint = palette.textPrimary)
                }
            }
            Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun AuthChoices(
    enabled: Boolean,
    onEmail: () -> Unit,
    onRegister: () -> Unit,
    onGuest: () -> Unit,
    animateTagline: Boolean,
    staticTagline: Boolean,
    modifier: Modifier = Modifier
) {
    val dark = AppColor.isDark
    val primary = if (dark) Color(0xFFF4F4F5) else Color(0xFF161617)
    val primaryText = if (dark) Color(0xFF151518) else Color.White
    val secondary = if (dark) Color(0xFF292A2E) else Color(0xFFF8F8F8)
    val label = if (dark) AppColor.textPrimary else Color(0xFF141414)
    val stroke = if (dark) Color(0xFF45464B) else Color(0xFFDADADD)
    Column(
        modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        LoginAnimatedTagline(animate = animateTagline, static = staticTagline)
        Button(
            onClick = onEmail, enabled = enabled, shape = CircleShape,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = primary, contentColor = primaryText),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp)
        ) {
            Text("使用邮箱登录", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
        OutlinedButton(
            onClick = onRegister, enabled = enabled, shape = CircleShape,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            border = BorderStroke(1.dp, stroke),
            colors = ButtonDefaults.outlinedButtonColors(containerColor = secondary, contentColor = label),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp)
        ) { Text("创建账户", fontWeight = FontWeight.Medium, fontSize = 16.sp) }
        OutlinedButton(
            onClick = onGuest, enabled = enabled, shape = CircleShape,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            border = BorderStroke(1.dp, stroke), colors = ButtonDefaults.outlinedButtonColors(contentColor = label)
        ) { Text("继续游客体验", fontSize = 15.sp) }
    }
}

@Composable
private fun LoginAnimatedTagline(animate: Boolean, static: Boolean) {
    var phraseIndex by remember { mutableIntStateOf(0) }
    var visiblePoints by remember { mutableIntStateOf(loginPhotographyTaglines[0].codePointCount(0, loginPhotographyTaglines[0].length)) }
    LaunchedEffect(animate, static) {
        if (static) {
            phraseIndex = 0
            visiblePoints = loginPhotographyTaglines[0].codePointCount(0, loginPhotographyTaglines[0].length)
        } else if (animate) {
            while (isActive) {
                val phrase = loginPhotographyTaglines[phraseIndex]
                val length = phrase.codePointCount(0, phrase.length)
                while (visiblePoints < length) { delay(80); visiblePoints++ }
                delay(2800)
                while (visiblePoints > 0) { delay(45); visiblePoints-- }
                delay(160)
                phraseIndex = (phraseIndex + 1) % loginPhotographyTaglines.size
            }
        }
    }
    val full = loginPhotographyTaglines[phraseIndex]
    Text(
        loginTaglinePrefix(full, visiblePoints).ifEmpty { " " },
        color = AppColor.textSecondary, fontSize = 14.sp, textAlign = TextAlign.Center,
        minLines = 1, maxLines = 1, overflow = TextOverflow.Clip,
        modifier = Modifier.fillMaxWidth().padding(bottom = 7.dp)
            .clearAndSetSemantics { contentDescription = full }
    )
}

/** Draw only the travelled portion of the long curve; no independent bounce or repeat timer. */
@Composable
private fun RevealHint(preview: Float, modifier: Modifier = Modifier) {
    val p = preview.coerceIn(0f, 1f)
    BoxWithConstraints(modifier.clipToBounds(), contentAlignment = Alignment.Center) {
        if (maxHeight > 4.dp) {
            // The text is overlaid instead of inserted conditionally into the curve's measure.
            // Its reserve and opacity change continuously, keeping the drawn curve from jumping.
            val hintSpace = minOf(20.dp, maxHeight * .28f)
            val hintAlpha = ((maxHeight.value - 28f) / 24f).coerceIn(0f, 1f) * p
            Text("从这里开始你的摄影旅程", color = if (AppColor.isDark) Color(0xFFE7A5D7) else Color(0xFFAE438F),
                fontSize = 13.sp, textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.TopCenter).alpha(hintAlpha).clearAndSetSemantics {})
            Canvas(Modifier.align(Alignment.BottomCenter).width(104.dp).fillMaxHeight()
                .padding(top = hintSpace).clearAndSetSemantics {}) {
                    val w = size.width
                    val h = size.height
                    if (w <= 0f || h <= 0f) return@Canvas
                    val path = Path().apply {
                        moveTo(w * .24f, h * .10f)
                        cubicTo(w * .04f, h * .28f, w * .82f, h * .20f, w * .70f, h * .44f)
                        cubicTo(w * .57f, h * .65f, w * .23f, h * .42f, w * .40f, h * .36f)
                        cubicTo(w * .72f, h * .21f, w * .89f, h * .76f, w * .52f, h * .88f)
                    }
                    val measure = PathMeasure()
                    measure.setPath(path, false)
                    val length = measure.length
                    if (length <= 0f) return@Canvas
                    val travelled = length * p
                    val stroke = 2.7.dp.toPx()
                    val brush = Brush.verticalGradient(gradientColors)
                    val drawn = Path()
                    if (measure.getSegment(0f, travelled, drawn, true))
                        drawPath(drawn, brush, style = Stroke(width = stroke, cap = StrokeCap.Round))
                    if (p > .15f) {
                        val tip = measure.getPosition(travelled)
                        val tangent = measure.getTangent(travelled)
                        val norm = sqrt(tangent.x * tangent.x + tangent.y * tangent.y)
                        if (norm.isFinite() && norm > 0f && tip.x.isFinite() && tip.y.isFinite()) {
                            val ux = tangent.x / norm
                            val uy = tangent.y / norm
                            val tail = minOf(10.dp.toPx(), h * .15f)
                            val back = Offset(tip.x - ux * tail, tip.y - uy * tail)
                            val spread = tail * .55f
                            drawLine(brush, tip, Offset(back.x - uy * spread, back.y + ux * spread),
                                strokeWidth = stroke, cap = StrokeCap.Round)
                            drawLine(brush, tip, Offset(back.x + uy * spread, back.y - ux * spread),
                                strokeWidth = stroke, cap = StrokeCap.Round)
                        }
                    }
                }
        }
    }
}
