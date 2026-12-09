package com.example.mpfor200.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

enum class AppTheme {
    BLACK,
    WHITE
}

/**
 * 字体体系。
 * 标题类走 Serif —— 摄影社区需要一个"编辑感"的对比；
 * 正文与标签走 SansSerif，保证小字号下的可读性。
 */
private val NegativeSpaceTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Normal,
        fontSize = 44.sp,
        lineHeight = 50.sp,
        letterSpacing = (-1.2).sp
    ),
    displayMedium = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Normal,
        fontSize = 36.sp,
        lineHeight = 42.sp,
        letterSpacing = (-0.8).sp
    ),
    displaySmall = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Normal,
        fontSize = 30.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.4).sp
    ),
    headlineLarge = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Normal,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.4).sp
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Medium,
        fontSize = 24.sp,
        lineHeight = 30.sp
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Medium,
        fontSize = 21.sp,
        lineHeight = 28.sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 22.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 18.sp
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.2.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.6.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 10.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.8.sp
    )
)

/** 由语义色板推导 Material 3 ColorScheme —— 保证 MD3 组件与自定义玻璃表面同源。 */
internal fun AppPalette.toColorScheme(dark: Boolean) = if (dark) {
    darkColorScheme(
        primary = accent,
        onPrimary = accentOn,
        primaryContainer = accent.copy(alpha = 0.20f),
        onPrimaryContainer = accent,
        inversePrimary = accent,
        secondary = Color(0xFF9BA3AE),
        onSecondary = Color(0xFF101216),
        secondaryContainer = Color.White.copy(alpha = 0.10f),
        onSecondaryContainer = textPrimary,
        tertiary = success,
        onTertiary = Color(0xFF06210F),
        background = background,
        onBackground = textPrimary,
        surface = backgroundElevated,
        onSurface = textPrimary,
        surfaceVariant = Color.White.copy(alpha = 0.08f),
        onSurfaceVariant = textSecondary,
        surfaceTint = accent,
        inverseSurface = Color(0xFFEDEEF1),
        inverseOnSurface = Color(0xFF15171A),
        error = danger,
        onError = Color(0xFF2A0A0A),
        errorContainer = danger.copy(alpha = 0.18f),
        onErrorContainer = danger,
        outline = stroke,
        outlineVariant = divider,
        scrim = Color.Black
    )
} else {
    lightColorScheme(
        primary = accent,
        onPrimary = accentOn,
        primaryContainer = accentSoft,
        onPrimaryContainer = Color(0xFF00303C),
        inversePrimary = accent,
        secondary = Color(0xFF5B6572),
        onSecondary = Color.White,
        secondaryContainer = Color.Black.copy(alpha = 0.06f),
        onSecondaryContainer = textPrimary,
        tertiary = success,
        onTertiary = Color.White,
        background = background,
        onBackground = textPrimary,
        surface = backgroundElevated,
        onSurface = textPrimary,
        surfaceVariant = Color.Black.copy(alpha = 0.04f),
        onSurfaceVariant = textSecondary,
        surfaceTint = accent,
        inverseSurface = Color(0xFF15171A),
        inverseOnSurface = Color(0xFFF4F5F7),
        error = danger,
        onError = Color.White,
        errorContainer = danger.copy(alpha = 0.12f),
        onErrorContainer = danger,
        outline = strokeStrong,
        outlineVariant = divider,
        scrim = Color.Black
    )
}

@Composable
fun NegativeSpaceTheme(
    /** 显式指定时优先；传 null 则走 [ThemeRuntime]（默认浅色，可切深色/跟随系统）。 */
    theme: AppTheme? = null,
    /**
     * 整套配色覆盖。AI 页每次进来会生成一套随机配色传进来，
     * 页面、波浪、余晖都从这一套取 —— 所以它们永远同源。
     */
    palette: AppPalette? = null,
    content: @Composable () -> Unit
) {
    val mode = ThemeRuntime.mode
    val autoDark = when (theme) {
        AppTheme.BLACK -> true
        AppTheme.WHITE -> false
        null -> when (mode) {
            ThemeRuntime.DARK -> true
            ThemeRuntime.LIGHT -> false
            else -> isSystemInDarkTheme()
        }
    }
    val resolved = palette ?: if (autoDark) DarkPalette else LightPalette
    val dark = resolved.isDark

    // 令牌层在进入 content 前写入语义色板。
    // 直接赋值（而非 SideEffect）：SideEffect 在组合结束后才执行，
    // 会导致首帧仍读到上一套色板。该赋值幂等且无副作用，可在组合期安全执行。
    AppColor.palette = resolved

    // 状态栏图标跟随主题明暗，避免深色背景上出现白字看不见
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? android.app.Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }

    MaterialTheme(
        colorScheme = resolved.toColorScheme(dark),
        typography = NegativeSpaceTypography,
        shapes = AppShapes,
        content = content
    )
}