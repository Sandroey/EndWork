package com.example.mpfor200.ui.glass

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.mpfor200.ui.haptics.AppHaptics
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow

/**
 * 可复用的液态玻璃表面，和底部导航同源：
 *  · 传了 [backdrop] 时用 vendored Kyant 引擎做真实采样 + 边缘折射；
 *  · 没传时退化成同语言的静态玻璃（半透明染色 + 高光描边），用于没有图层可采样的页面。
 *
 * 注意：玻璃必须画在它要采样的内容**外面**，否则会采样到自己。
 */
@Composable
fun LiquidGlassSurface(
    backdrop: LayerBackdrop?,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(percent = 50),
    tint: Color = Color.White.copy(alpha = 0.30f),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    pressScale: Float = 1.05f,
    lensRefraction: Dp = 8.dp,
    lensAmount: Dp = 16.dp,
    blurRadius: Dp = 0.dp,
    chromaticAberration: Boolean = false,
    shadowElevation: Dp = 10.dp,
    isDark: Boolean = false,
    haptic: Boolean = true,
    content: @Composable BoxScope.() -> Unit
) {
    val view = LocalView.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val progress by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 520f),
        label = "liquid_glass_press"
    )
    val scale = 1f + (pressScale - 1f) * progress

    val base = modifier
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clip(shape)
        .then(
            if (shadowElevation > 0.dp && onClick != null) {
                Modifier.shadow(
                    elevation = shadowElevation,
                    shape = shape,
                    clip = false,
                    ambientColor = Color.Black.copy(alpha = 0.10f),
                    spotColor = Color.Black.copy(alpha = 0.14f)
                )
            } else Modifier
        )

    val clickable = if (onClick != null) {
        Modifier.clickable(
            interactionSource = interaction,
            indication = null,
            role = Role.Button,
            onClickLabel = onClickLabel,
            onClick = {
                if (haptic) AppHaptics.lightTap(view)
                onClick()
            }
        )
    } else Modifier

    if (backdrop != null) {
        Box(
            base
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { shape },
                    effects = {
                        vibrancy()
                        if (blurRadius > 0.dp) blur(blurRadius.toPx())
                        lens(
                            (lensRefraction * (0.85f + 0.35f * progress)).toPx(),
                            (lensAmount * (0.85f + 0.45f * progress)).toPx(),
                            chromaticAberration = chromaticAberration
                        )
                    },
                    highlight = {
                        Highlight.Default.copy(
                            width = 1.dp,
                            alpha = 0.55f + 0.35f * progress
                        )
                    },
                    shadow = {
                        Shadow(alpha = if (isDark) 0.35f else 0.16f)
                    },
                    innerShadow = {
                        InnerShadow(radius = 6.dp * progress, alpha = 0.6f * progress)
                    },
                    onDrawSurface = {
                        drawRect(tint)
                        drawRect(
                            Brush.verticalGradient(
                                0f to Color.White.copy(alpha = 0.10f + 0.10f * progress),
                                0.55f to Color.Transparent
                            )
                        )
                    }
                )
                .then(clickable)
                .padding(contentPadding),
            content = content
        )
    } else {
        Box(
            base
                .background(tint)
                .border(
                    width = 0.9.dp,
                    brush = Brush.verticalGradient(
                        0f to Color.White.copy(alpha = 0.48f),
                        0.5f to Color.White.copy(alpha = 0.16f),
                        1f to Color.Black.copy(alpha = 0.08f)
                    ),
                    shape = shape
                )
                .then(clickable)
                .padding(contentPadding),
            content = content
        )
    }
}
