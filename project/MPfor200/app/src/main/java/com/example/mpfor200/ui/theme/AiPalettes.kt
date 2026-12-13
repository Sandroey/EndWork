package com.example.mpfor200.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver

/** AI 页、转场和其他页面按同一个色相生成深浅两套配色。 */
object AiPalettes {

    /** 候选色相。挑的都是手机上不容易脏的颜色，Google 那套蓝/绿/黄/红都在里面 */
    private val HUES = intArrayOf(212, 4, 28, 45, 90, 145, 172, 190, 232, 262, 292, 330)

    fun nextHue(previous: Int?): Int = HUES.filterNot { it == previous }.random()

    fun palette(hue: Int?, isDark: Boolean): AppPalette = when {
        hue == null -> if (isDark) DarkPalette else LightPalette
        isDark -> dark(hue)
        else -> light(hue)
    }

    // 同一 HSL 明度的黄色和蓝色亮度差异很大。主色既作按钮底色，也用作浅染色标签上的文字。
    private fun readableAccent(hue: Int, dark: Boolean, background: Color, onAccent: Color): Color {
        val saturation = if (dark) 0.78f else 0.64f
        val levels = if (dark) 68..100 else 42 downTo 0
        for (level in levels) {
            val accent = hsl(hue, saturation, level / 100f)
            val chip = accent.copy(alpha = if (dark) 0.18f else 0.14f).compositeOver(background)
            if (PostTone.isReadableOn(accent, chip) && PostTone.isReadableOn(onAccent, accent)) {
                return accent
            }
        }
        return if (dark) Color.White else Color.Black
    }

    private fun light(h: Int): AppPalette {
        val background = hsl(h, 0.30f, 0.975f)
        val elevated = hsl(h, 0.24f, 0.99f)
        val accent = readableAccent(h, false, background, elevated)
        return AppPalette(
            isDark = false,
            background = background,
            backgroundElevated = elevated,
            surface = elevated.copy(alpha = 0.72f),
            surfaceRaised = elevated.copy(alpha = 0.92f),
            surfaceSunken = hsl(h, 0.30f, 0.90f).copy(alpha = 0.55f),
            stroke = hsl(h, 0.45f, 0.30f).copy(alpha = 0.14f),
            strokeStrong = hsl(h, 0.45f, 0.24f).copy(alpha = 0.22f),
            divider = hsl(h, 0.45f, 0.24f).copy(alpha = 0.10f),
            textPrimary = hsl(h, 0.32f, 0.11f),
            textSecondary = hsl(h, 0.18f, 0.29f),
            textMuted = hsl(h, 0.14f, 0.46f),
            textDisabled = hsl(h, 0.10f, 0.64f),
            accent = accent,
            accentOn = elevated,
            accentSoft = accent.copy(alpha = 0.14f),
            accentGlow = accent.copy(alpha = 0.30f),
            success = Color(0xFF2E7D32),
            danger = Color(0xFFBA1A1A),
            warning = Color(0xFFB26A00),
            placeholder = hsl(h, 0.24f, 0.92f),
            placeholderShine = hsl(h, 0.18f, 0.96f)
        )
    }

    private fun dark(h: Int): AppPalette {
        val background = hsl(h, 0.30f, 0.05f)
        val onAccent = hsl(h, 0.40f, 0.10f)
        val accent = readableAccent(h, true, background, onAccent)
        val foreground = hsl(h, 0.20f, 0.96f)
        return AppPalette(
            isDark = true,
            background = background,
            backgroundElevated = hsl(h, 0.26f, 0.09f),
            surface = foreground.copy(alpha = 0.06f),
            surfaceRaised = foreground.copy(alpha = 0.10f),
            surfaceSunken = Color.Black.copy(alpha = 0.35f),
            stroke = Color.White.copy(alpha = 0.16f),
            strokeStrong = Color.White.copy(alpha = 0.28f),
            divider = Color.White.copy(alpha = 0.12f),
            textPrimary = foreground,
            textSecondary = hsl(h, 0.14f, 0.78f),
            textMuted = hsl(h, 0.10f, 0.60f),
            textDisabled = hsl(h, 0.08f, 0.42f),
            accent = accent,
            accentOn = onAccent,
            accentSoft = accent.copy(alpha = 0.18f),
            accentGlow = accent.copy(alpha = 0.38f),
            success = Color(0xFF7ADB8E),
            danger = Color(0xFFFF8A8A),
            warning = Color(0xFFFFC46B),
            placeholder = hsl(h, 0.22f, 0.12f),
            placeholderShine = hsl(h, 0.20f, 0.16f)
        )
    }

    /** HSL → Color。M3 用的是 HCT，这里用 HSL 近似；对"好看"来说足够 */
    private fun hsl(hue: Int, saturation: Float, lightness: Float): Color {
        val h = (hue % 360 + 360) % 360 / 360f
        val s = saturation.coerceIn(0f, 1f)
        val l = lightness.coerceIn(0f, 1f)

        if (s == 0f) {
            val v = (l * 255).toInt()
            return Color(v, v, v)
        }
        val q = if (l < 0.5f) l * (1 + s) else l + s - l * s
        val p = 2 * l - q
        return Color(
            (hue2rgb(p, q, h + 1f / 3f) * 255).toInt().coerceIn(0, 255),
            (hue2rgb(p, q, h) * 255).toInt().coerceIn(0, 255),
            (hue2rgb(p, q, h - 1f / 3f) * 255).toInt().coerceIn(0, 255)
        )
    }

    private fun hue2rgb(p: Float, q: Float, t: Float): Float {
        var tt = t
        if (tt < 0f) tt += 1f
        if (tt > 1f) tt -= 1f
        return when {
            tt < 1f / 6f -> p + (q - p) * 6f * tt
            tt < 1f / 2f -> q
            tt < 2f / 3f -> p + (q - p) * (2f / 3f - tt) * 6f
            else -> p
        }
    }
}
