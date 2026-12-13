package com.example.mpfor200.ui.glass

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.Glass
import com.example.mpfor200.ui.theme.GlassRole

/**
 * 旧的原生玻璃入口，现在统一走 [LiquidGlassSurface] 的静态玻璃回退。
 *
 * 保留这个 API，是为了让 AppTopBar / 各页面的既有按钮一次性获得同一套
 * 染色、描边、按压回弹，而不用逐个改调用点。
 * 有 LayerBackdrop 可采样的地方，请直接用 [LiquidGlassSurface] 做真实折射。
 */
@Composable
fun LiquidGlassBox(
    role: GlassRole,
    modifier: Modifier = Modifier,
    cornerRadius: Dp? = null,
    elevation: Dp = 0.dp,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    interactionSource: androidx.compose.foundation.interaction.MutableInteractionSource =
        androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
    content: @Composable BoxScope.() -> Unit
) {
    val params = Glass.of(role, AppColor)
    val radius = cornerRadius ?: params.cornerRadius.dp
    LiquidGlassSurface(
        backdrop = null,
        shape = RoundedCornerShape(radius),
        tint = params.tint.copy(alpha = params.tintAlpha),
        isDark = AppColor.isDark,
        contentPadding = contentPadding,
        onClick = onClick,
        onClickLabel = onClickLabel,
        pressScale = 1.05f,
        shadowElevation = elevation,
        modifier = modifier
    ) {
        content()
    }
}
