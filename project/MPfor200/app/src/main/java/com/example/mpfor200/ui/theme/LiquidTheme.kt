package com.example.mpfor200.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.example.mpfor200.ui.glass.AmbientTouchState
import com.example.mpfor200.ui.glass.LocalAmbientTouchState
import com.example.mpfor200.ui.glass.ambientTouchObserver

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
internal fun AppPalette.toColorScheme(light: AppPalette): ColorScheme {
    val base = if (isDark) darkColorScheme() else lightColorScheme()
    // Material 的菜单、底部面板和输入框需要不透明表面，避免透出底层内容。
    fun surfaceAt(alpha: Float) = textPrimary.copy(alpha = alpha).compositeOver(background)
    val primarySurface = accentSoft.compositeOver(background)
    val secondarySurface = surfaceAt(0.08f)
    val secondaryText = textSecondary.compositeOver(background)
    // Material 的固定色角色在切换明暗模式时沿用同一组浅色阶。
    val fixed = light.accentSoft.compositeOver(light.background)
    val fixedDim = light.accentGlow.compositeOver(light.background)
    return base.copy(
        primary = accent,
        onPrimary = accentOn,
        primaryContainer = primarySurface,
        onPrimaryContainer = textPrimary,
        inversePrimary = accentOn,
        primaryFixed = fixed,
        primaryFixedDim = fixedDim,
        onPrimaryFixed = light.textPrimary,
        onPrimaryFixedVariant = light.textSecondary,
        secondary = secondaryText,
        onSecondary = background,
        secondaryContainer = secondarySurface,
        onSecondaryContainer = textPrimary,
        secondaryFixed = light.surfaceSunken.compositeOver(light.background),
        secondaryFixedDim = light.placeholder,
        onSecondaryFixed = light.textPrimary,
        onSecondaryFixedVariant = light.textSecondary,
        tertiary = accent,
        onTertiary = accentOn,
        tertiaryContainer = primarySurface,
        onTertiaryContainer = textPrimary,
        tertiaryFixed = fixed,
        tertiaryFixedDim = fixedDim,
        onTertiaryFixed = light.textPrimary,
        onTertiaryFixedVariant = light.textSecondary,
        background = background,
        onBackground = textPrimary,
        surface = backgroundElevated,
        onSurface = textPrimary,
        surfaceVariant = secondarySurface,
        onSurfaceVariant = secondaryText,
        surfaceTint = accent,
        surfaceBright = if (isDark) surfaceAt(0.20f) else backgroundElevated,
        surfaceDim = if (isDark) background else surfaceAt(0.12f),
        surfaceContainerLowest = if (isDark) background else backgroundElevated,
        surfaceContainerLow = surfaceAt(0.025f),
        surfaceContainer = surfaceAt(0.05f),
        surfaceContainerHigh = surfaceAt(0.075f),
        surfaceContainerHighest = surfaceAt(0.11f),
        inverseSurface = textPrimary,
        inverseOnSurface = background,
        error = danger,
        onError = if (isDark) Color.Black else Color.White,
        errorContainer = danger.copy(alpha = if (isDark) 0.18f else 0.12f).compositeOver(background),
        onErrorContainer = danger,
        outline = strokeStrong,
        outlineVariant = divider,
        scrim = Color.Black
    )
}

/** 明暗模式和色相同时参与缓存，照片上的控件可单独取深色版。 */
@Composable
internal fun rememberPalette(dark: Boolean): AppPalette {
    val hue = ThemeRuntime.hue
    return remember(hue, dark) { AiPalettes.palette(hue, dark) }
}

@Composable
fun NegativeSpaceTheme(
    /** 显式指定时优先；传 null 则走 [ThemeRuntime]（默认浅色，可切深色/跟随系统）。 */
    theme: AppTheme? = null,
    content: @Composable () -> Unit
) {
    val mode = ThemeRuntime.mode
    val dark = when (theme) {
        AppTheme.BLACK -> true
        AppTheme.WHITE -> false
        null -> when (mode) {
            ThemeRuntime.DARK -> true
            ThemeRuntime.LIGHT -> false
            else -> isSystemInDarkTheme()
        }
    }
    val light = rememberPalette(dark = false)
    val resolved = if (dark) rememberPalette(dark = true) else light
    val scheme = remember(resolved, light) { resolved.toColorScheme(light) }

    // 状态栏图标跟随主题明暗，避免深色背景上出现白字看不见
    val view = LocalView.current
    if (!view.isInEditMode) {
        val window = (view.context as? android.app.Activity)?.window
        if (window != null) {
            DisposableEffect(view, dark) {
                val controller = WindowCompat.getInsetsController(window, view)
                val previousStatus = controller.isAppearanceLightStatusBars
                val previousNavigation = controller.isAppearanceLightNavigationBars
                controller.isAppearanceLightStatusBars = !dark
                controller.isAppearanceLightNavigationBars = !dark
                onDispose {
                    // 关闭相册全屏看图时，恢复下层页面的系统栏图标。
                    controller.isAppearanceLightStatusBars = previousStatus
                    controller.isAppearanceLightNavigationBars = previousNavigation
                }
            }
        }
    }

    val existingTouch = LocalAmbientTouchState.current
    val touchState = existingTouch ?: remember { AmbientTouchState() }

    CompositionLocalProvider(
        LocalAppPalette provides resolved,
        LocalContentColor provides resolved.textPrimary,
        LocalAmbientTouchState provides touchState
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = NegativeSpaceTypography,
            shapes = AppShapes
        ) {
            if (existingTouch == null) {
                Box(modifier = Modifier.ambientTouchObserver(touchState)) {
                    content()
                }
            } else {
                content()
            }
        }
    }
}