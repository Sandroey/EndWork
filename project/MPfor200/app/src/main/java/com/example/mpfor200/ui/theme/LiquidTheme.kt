package com.example.mpfor200.ui.theme
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
enum class AppTheme {
    BLACK,
    WHITE
}
private val NegativeSpaceTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Normal,
        fontSize = 42.sp,
        lineHeight = 48.sp,
        letterSpacing = (-1.2).sp
    ),
    displayMedium = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Normal,
        fontSize = 34.sp,
        lineHeight = 40.sp,
        letterSpacing = (-0.8).sp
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
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 20.sp,
        lineHeight = 26.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 22.sp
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
        letterSpacing = 0.4.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 16.sp,
        letterSpacing = 1.2.sp
    )
)
@Composable
fun NegativeSpaceTheme(
    theme: AppTheme = if (isSystemInDarkTheme()) AppTheme.BLACK else AppTheme.WHITE,
    content: @Composable () -> Unit
) {
    val isBlack = theme == AppTheme.BLACK
    MaterialTheme(
        colorScheme = if (isBlack) {
            androidx.compose.material3.darkColorScheme(
                background = LiquidBlack.Background,
                surface = LiquidBlack.BackgroundElevated,
                surfaceVariant = LiquidBlack.GlassStrong,
                primary = LiquidBlack.Accent,
                onPrimary = Color.Black,
                onBackground = LiquidBlack.TextPrimary,
                onSurface = LiquidBlack.TextPrimary,
                onSurfaceVariant = LiquidBlack.TextSecondary
            )
        } else {
            androidx.compose.material3.lightColorScheme(
                background = LiquidWhite.Background,
                surface = LiquidWhite.BackgroundElevated,
                surfaceVariant = LiquidWhite.GlassStrong,
                primary = LiquidWhite.Accent,
                onPrimary = Color.White,
                onBackground = LiquidWhite.TextPrimary,
                onSurface = LiquidWhite.TextPrimary,
                onSurfaceVariant = LiquidWhite.TextSecondary
            )
        },
        typography = NegativeSpaceTypography,
        content = content
    )
}