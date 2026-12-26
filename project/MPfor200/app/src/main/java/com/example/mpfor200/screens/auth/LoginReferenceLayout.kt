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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.Radius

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
                    if (stage == LoginStage.Expanded) RevealHint(reducedMotion, Modifier.fillMaxWidth().height(76.dp))
                    AuthChoices(controlsEnabled, onEmail, onRegister, onGuest)
                }
            }
        } else {
            // Authentication choices stay at the same coordinates in both revealed stages.
            if (showChoices) {
                AuthChoices(
                    controlsEnabled, onEmail, onRegister, onGuest,
                    modifier = Modifier.align(Alignment.BottomCenter)
                        .then(if (!controlsEnabled) Modifier.clearAndSetSemantics {} else Modifier)
                )
            }
            if (showChoices) {
                val gap = (viewport - visibleHero - 236.dp).coerceAtLeast(0.dp)
                // Keep the same blank region composed through a drag (even when it shrinks);
                // the existing hint visibility/size is unchanged and auth controls remain outside.
                Box(Modifier.fillMaxWidth().offset(y = visibleHero).height(gap).then(heroGesture)) {
                    if (reveal > 1.40f && gap >= 52.dp) {
                        RevealHint(reducedMotion || dragging, Modifier.fillMaxSize().alpha(
                            ((reveal - 1.40f) / 0.60f).coerceIn(0f, 1f)
                        ))
                    }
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
    Box(
        modifier.height(height).shadow(18.dp * p.coerceIn(0f, 1f), shape, clip = false)
            .clip(shape).background(surface)
    ) {
        LoginPastelBackdrop(Modifier.fillMaxSize())
        LoginArtworkCollage(progress = p, originalHeight = viewport, reducedMotion = reducedMotion,
            foregroundMotion = foregroundMotion, modifier = Modifier.fillMaxSize())
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(if (compact) 188.dp else 228.dp)
            .background(Brush.verticalGradient(listOf(Color.Transparent, surface.copy(alpha = 0.90f), surface))))

        // Lower branding is anchored to the bottom edge of the moving white sheet.
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = if (welcome) 22.dp else 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val titleSize = if (compact) 29.sp else 37.sp
            val lineHeight = if (compact) 36.sp else 46.sp
            Text(
                "留白", color = if (palette.isDark) palette.textMuted else Color(0xFFB8BABD),
                fontSize = 27.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp
            )
            Spacer(Modifier.height(11.dp))
            Text(
                "在留白里", fontSize = titleSize, lineHeight = lineHeight,
                color = palette.textPrimary, fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                "留下你的视角",
                style = TextStyle(
                    brush = Brush.horizontalGradient(gradientColors),
                    fontSize = titleSize, lineHeight = lineHeight, fontWeight = FontWeight.Bold
                ),
                textAlign = TextAlign.Center
            )
            if (welcome) {
                Spacer(Modifier.height(if (compact) 18.dp else 32.dp))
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
                Spacer(Modifier.height(if (compact) 12.dp else 20.dp))
                Box(
                    Modifier.width(64.dp).height(48.dp).then(compactGesture)
                        .then(if (stage == LoginStage.Choice) Modifier.clickable(
                            enabled = !dragging, role = Role.Button, onClick = onNext
                        ).semantics { contentDescription = "继续展开登录选项" }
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
        Text("记录现场，专注每一帧。", color = AppColor.textSecondary, fontSize = 14.sp, textAlign = TextAlign.Center,
            modifier = Modifier.padding(bottom = 7.dp))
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
private fun RevealHint(reducedMotion: Boolean, modifier: Modifier = Modifier) {
    val breath = remember { Animatable(0f) }
    LaunchedEffect(reducedMotion) {
        if (reducedMotion) breath.snapTo(0f) else {
            repeat(2) {
                breath.animateTo(1f, tween(640))
                breath.animateTo(0f, tween(640))
            }
        }
    }
    Column(
        modifier, horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text("从这里开始你的摄影旅程", color = if (AppColor.isDark) Color(0xFFE7A5D7) else Color(0xFFAE438F),
            fontSize = 13.sp, textAlign = TextAlign.Center)
        Canvas(Modifier.width(58.dp).height(43.dp).graphicsLayer {
            translationY = 5.dp.toPx() * breath.value
        }.clearAndSetSemantics {}) {
            val w = size.width
            val h = size.height
            val path = Path().apply {
                moveTo(w * .22f, h * .08f)
                cubicTo(w * .19f, h * .48f, w * .81f, h * .44f, w * .53f, h * .86f)
                moveTo(w * .35f, h * .67f)
                lineTo(w * .53f, h * .86f)
                lineTo(w * .75f, h * .69f)
            }
            drawPath(path, Brush.verticalGradient(gradientColors), style = Stroke(width = 2.7.dp.toPx(), cap = StrokeCap.Round))
        }
    }
}
