package com.example.mpfor200.ui.glass

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mpfor200.ui.haptics.AppHaptics
import com.example.mpfor200.ui.theme.AppColor
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow

enum class LiquidButtonVariant {
    /** 清透液态玻璃按钮（次级操作、取消、已关注等） */
    Clear,
    /** 主色染色液态玻璃按钮（关注、保存、确认等核心操作） */
    Tinted,
    /** 实感高对比主色玻璃按钮（主 CTA） */
    Accent,
    /** 危险染色液态玻璃按钮（删除、退出等） */
    Danger
}

/**
 * 液态玻璃按钮（交互与视觉逻辑参考 Liquid Glass UI Button，玻璃折射复用本项目 Kyant Backdrop 引擎）。
 *
 * 特点：
 *  - 按下瞬间在指尖下弹性鼓起（spring swell），同时放大镜边缘折射强度与高光光泽增强；
 *  - 支持 `Clear / Tinted / Accent / Danger` 四种材质语义；
 *  - 支持 `loading` 状态平滑合并为微缩进度环，避免按钮跳宽抖动；
 *  - 传入 `backdrop` 时启用实时 GPU 折射；无 `backdrop` 时退化为同源通透玻璃高光描边，视觉一致。
 */
@Composable
fun LiquidGlassButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: LiquidButtonVariant = LiquidButtonVariant.Clear,
    backdrop: LayerBackdrop? = null,
    leadingIcon: ImageVector? = null,
    trailingIcon: ImageVector? = null,
    enabled: Boolean = true,
    loading: Boolean = false,
    dark: Boolean = AppColor.isDark,
    height: Dp = 38.dp,
    fontSize: TextUnit = 13.5.sp,
    cornerRadius: Dp? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp),
    haptic: Boolean = true
) {
    val view = LocalView.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressProgress by animateFloatAsState(
        targetValue = if (pressed && enabled && !loading) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.50f, stiffness = 580f),
        label = "liquid_btn_press"
    )
    val scaleX = 1f + 0.055f * pressProgress
    val scaleY = 1f + 0.045f * pressProgress
    val shape = remember(cornerRadius) {
        if (cornerRadius != null) RoundedCornerShape(cornerRadius) else RoundedCornerShape(percent = 50)
    }

    val accent = AppColor.accent
    val danger = AppColor.danger
    val fillTint = when (variant) {
        LiquidButtonVariant.Clear -> if (dark) Color.White.copy(alpha = 0.11f) else Color.White.copy(alpha = 0.68f)
        LiquidButtonVariant.Tinted -> accent.copy(alpha = if (dark) 0.24f else 0.14f)
        LiquidButtonVariant.Accent -> accent.copy(alpha = if (dark) 0.88f else 0.92f)
        LiquidButtonVariant.Danger -> danger.copy(alpha = if (dark) 0.24f else 0.13f)
    }
    val fgColor = when (variant) {
        LiquidButtonVariant.Clear -> AppColor.textPrimary
        LiquidButtonVariant.Tinted -> accent
        LiquidButtonVariant.Accent -> AppColor.accentOn
        LiquidButtonVariant.Danger -> danger
    }
    val effectiveAlpha = if (enabled) 1f else 0.42f

    val clickMod = Modifier.clickable(
        enabled = enabled && !loading,
        interactionSource = interaction,
        indication = null,
        role = Role.Button
    ) {
        if (haptic) {
            if (variant == LiquidButtonVariant.Danger || variant == LiquidButtonVariant.Accent) {
                AppHaptics.tap(view)
            } else {
                AppHaptics.lightTap(view)
            }
        }
        onClick()
    }

    val containerModifier = if (backdrop != null) {
        modifier
            .graphicsLayer {
                this.scaleX = scaleX
                this.scaleY = scaleY
                this.alpha = effectiveAlpha
            }
            .heightIn(min = height)
            .drawBackdrop(
                backdrop = backdrop,
                shape = { shape },
                effects = {
                    vibrancy()
                    lens(
                        refractionHeight = (7f + 5f * pressProgress).dp.toPx(),
                        refractionAmount = (10f + 7f * pressProgress).dp.toPx(),
                        chromaticAberration = pressProgress > 0.05f,
                        magnification = 1f - 0.06f * pressProgress
                    )
                },
                highlight = {
                    Highlight.Default.copy(
                        width = (0.75f + 0.35f * pressProgress).dp,
                        alpha = (if (dark) 0.36f else 0.62f) + 0.24f * pressProgress
                    )
                },
                shadow = {
                    Shadow(
                        radius = (5f + 6f * pressProgress).dp,
                        offset = DpOffset(0.dp, (1.5f + 2f * pressProgress).dp),
                        color = Color.Black.copy(alpha = if (dark) 0.32f else 0.12f),
                        alpha = 0.55f + 0.45f * pressProgress
                    )
                },
                innerShadow = {
                    InnerShadow(
                        radius = 4.dp * pressProgress,
                        offset = DpOffset(0.dp, 0.dp),
                        alpha = 0.35f * pressProgress
                    )
                },
                onDrawSurface = {
                    drawRect(fillTint)
                    drawRect(
                        Brush.verticalGradient(
                            0f to Color.White.copy(alpha = (if (dark) 0.14f else 0.34f) + 0.12f * pressProgress),
                            0.55f to Color.Transparent
                        )
                    )
                }
            )
            .then(clickMod)
            .padding(contentPadding)
    } else {
        val borderBrush = Brush.verticalGradient(
            0f to Color.White.copy(alpha = if (dark) 0.28f + 0.18f * pressProgress else 0.88f),
            0.55f to Color.White.copy(alpha = if (dark) 0.10f else 0.28f),
            1f to if (dark) Color.White.copy(alpha = 0.06f) else Color.Black.copy(alpha = 0.10f)
        )
        modifier
            .graphicsLayer {
                this.scaleX = scaleX
                this.scaleY = scaleY
                this.alpha = effectiveAlpha
            }
            .heightIn(min = height)
            .shadow(
                elevation = (2f + 4f * pressProgress).dp,
                shape = shape,
                clip = false,
                ambientColor = Color.Black.copy(alpha = if (dark) 0.30f else 0.08f),
                spotColor = Color.Black.copy(alpha = if (dark) 0.36f else 0.12f)
            )
            .clip(shape)
            .background(fillTint)
            .background(
                Brush.verticalGradient(
                    0f to Color.White.copy(alpha = (if (dark) 0.12f else 0.32f) + 0.10f * pressProgress),
                    0.55f to Color.Transparent
                )
            )
            .border(0.85.dp, borderBrush, shape)
            .then(clickMod)
            .padding(contentPadding)
    }

    Box(
        modifier = containerModifier,
        contentAlignment = Alignment.Center
    ) {
        AnimatedContent(
            targetState = loading,
            transitionSpec = {
                (fadeIn(tween(150)) + scaleIn(initialScale = 0.85f, animationSpec = tween(160))) togetherWith
                    (fadeOut(tween(120)) + scaleOut(targetScale = 0.85f, animationSpec = tween(120)))
            },
            label = "liquid_btn_loading"
        ) { isLoading ->
            if (isLoading) {
                CircularProgressIndicator(
                    color = fgColor,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(16.dp)
                )
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    if (leadingIcon != null) {
                        Icon(
                            imageVector = leadingIcon,
                            contentDescription = null,
                            tint = fgColor,
                            modifier = Modifier.size(16.dp)
                        )
                        if (text.isNotEmpty()) Spacer(Modifier.width(5.dp))
                    }
                    if (text.isNotEmpty()) {
                        Text(
                            text = text,
                            color = fgColor,
                            fontSize = fontSize,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (trailingIcon != null) {
                        if (text.isNotEmpty()) Spacer(Modifier.width(5.dp))
                        Icon(
                            imageVector = trailingIcon,
                            contentDescription = null,
                            tint = fgColor,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}
