package com.example.mpfor200.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import kotlin.math.roundToInt

/** One hue, a neutral canvas, and related material/operation tones in either theme. */
object AiPalettes {

    // The choices and their persistent identities are unchanged.
    private val HUES = intArrayOf(212, 4, 28, 45, 90, 145, 172, 190, 232, 262, 292, 330)
    internal const val BrandHue = 190

    fun nextHue(previous: Int?): Int = HUES.filterNot { it == previous }.random()

    fun palette(hue: Int?, isDark: Boolean): AppPalette =
        if (hue == null) {
            if (isDark) DarkPalette else LightPalette
        } else {
            tonalPalette(hue, isDark, brand = false)
        }

    // Design tokens initialize the two original default roles from the same tonal family.
    internal fun defaultPalette(isDark: Boolean): AppPalette =
        tonalPalette(BrandHue, isDark, brand = true)

    // Keep the actual chosen hue (including the brand cyan). For an explicit caller-supplied
    // accent with no selected hue, recover its hue without Android-only Color APIs.
    internal fun tonalHue(accent: Color, activeHue: Int?): Int {
        if (activeHue != null) return ((activeHue % 360) + 360) % 360
        val r = accent.red
        val g = accent.green
        val b = accent.blue
        val high = maxOf(r, g, b)
        val low = minOf(r, g, b)
        val delta = high - low
        if (!delta.isFinite() || delta < 0.025f) return BrandHue
        val sector = when (high) {
            r -> (g - b) / delta
            g -> (b - r) / delta + 2f
            else -> (r - g) / delta + 4f
        }
        return ((sector.times(60f).roundToInt() % 360) + 360) % 360
    }

    // Preserve hue identity while toning down operation colors. Brightness is selected
    // separately for every hue to keep the foreground and the tinted chip readable.
    private fun readableAccent(
        hue: Int,
        dark: Boolean,
        backgrounds: List<Color>,
        onAccent: Color,
        softAlpha: Float
    ): Color {
        val saturation = if (dark) 0.30f else 0.26f
        val levels = if (dark) 70..95 else 44 downTo 12
        for (level in levels) {
            val accent = tonalColor(hue, saturation, level / 100f)
            if (PostTone.isReadableOn(onAccent, accent) && backgrounds.all { background ->
                    val chip = accent.copy(alpha = softAlpha).compositeOver(background)
                    PostTone.isReadableOn(accent, background) && PostTone.isReadableOn(accent, chip)
                }) {
                return accent
            }
        }
        // Defensive fallback, still one hue family. The full hue range is tested.
        return tonalColor(hue, saturation, if (dark) 0.95f else 0.12f)
    }

    private fun tonalPalette(h: Int, dark: Boolean, brand: Boolean): AppPalette {
        val background = if (dark) Color(0xFF090909) else Color.White
        val elevated = tonalColor(h, 0.23f, if (dark) 0.078f else 0.984f)
        // Preserve the original translucent alpha contract for raised material and glass.
        val surface = if (dark) tonalColor(h, 0.48f, 0.73f).copy(alpha = 0.05f)
            else tonalColor(h, 0.24f, 0.95f).copy(alpha = 0.72f)
        val raised = if (dark) tonalColor(h, 0.48f, 0.73f).copy(alpha = 0.09f)
            else tonalColor(h, 0.23f, 0.962f).copy(alpha = 0.92f)
        val sunken = if (dark) tonalColor(h, 0.20f, 0.035f).copy(alpha = 0.35f)
            else tonalColor(h, 0.24f, 0.90f).copy(alpha = 0.55f)
        val onAccent = if (dark) tonalColor(h, 0.22f, 0.10f) else Color.White
        val softAlpha = if (dark) (if (brand) 0.16f else 0.18f)
            else (if (brand) 0.12f else 0.14f)
        val accent = readableAccent(h, dark, listOf(
            background, elevated,
            surface.compositeOver(background),
            raised.compositeOver(background),
            sunken.compositeOver(background),
            tonalColor(h, 0.26f, if (dark) 0.12f else 0.92f)
        ), onAccent, softAlpha)
        return if (dark) {
            AppPalette(
                isDark = true,
                background = background,
                backgroundElevated = elevated,
                surface = surface,
                surfaceRaised = raised,
                surfaceSunken = sunken,
                stroke = tonalColor(h, 0.22f, 0.92f).copy(alpha = 0.16f),
                strokeStrong = tonalColor(h, 0.18f, 0.95f).copy(alpha = 0.28f),
                divider = tonalColor(h, 0.20f, 0.88f).copy(alpha = 0.12f),
                textPrimary = Color(0xFFF4F5F7),
                textSecondary = Color.White.copy(alpha = 0.74f),
                textMuted = Color.White.copy(alpha = 0.55f),
                textDisabled = Color.White.copy(alpha = 0.38f),
                accent = accent,
                accentOn = onAccent,
                accentSoft = accent.copy(alpha = softAlpha),
                accentGlow = accent.copy(alpha = if (brand) 0.35f else 0.38f),
                success = if (brand) Color(0xFF4ADE80) else Color(0xFF7ADB8E),
                danger = if (brand) Color(0xFFFF6B6B) else Color(0xFFFF8A8A),
                warning = if (brand) Color(0xFFFFC857) else Color(0xFFFFC46B),
                placeholder = tonalColor(h, 0.15f, 0.12f),
                placeholderShine = tonalColor(h, 0.13f, 0.16f)
            )
        } else {
            AppPalette(
                isDark = false,
                background = background,
                backgroundElevated = elevated,
                surface = surface,
                surfaceRaised = raised,
                surfaceSunken = sunken,
                stroke = tonalColor(h, 0.32f, 0.30f).copy(alpha = if (brand) 0.10f else 0.14f),
                strokeStrong = tonalColor(h, 0.32f, 0.24f).copy(alpha = if (brand) 0.18f else 0.22f),
                divider = tonalColor(h, 0.28f, 0.24f).copy(alpha = if (brand) 0.08f else 0.10f),
                textPrimary = Color(0xFF111318),
                textSecondary = Color.Black.copy(alpha = 0.74f),
                textMuted = Color.Black.copy(alpha = 0.55f),
                textDisabled = Color.Black.copy(alpha = 0.38f),
                accent = accent,
                accentOn = onAccent,
                accentSoft = accent.copy(alpha = softAlpha),
                accentGlow = accent.copy(alpha = if (brand) 0.28f else 0.30f),
                success = if (brand) Color(0xFF16A34A) else Color(0xFF2E7D32),
                danger = if (brand) Color(0xFFDC2626) else Color(0xFFBA1A1A),
                warning = if (brand) Color(0xFFD97706) else Color(0xFFB26A00),
                placeholder = tonalColor(h, 0.15f, 0.92f),
                placeholderShine = tonalColor(h, 0.12f, 0.96f)
            )
        }
    }

    /** Shared, pure HSL tonal source for material tokens and both ambient renderers. */
    internal fun tonalColor(hue: Int, saturation: Float, lightness: Float): Color {
        val h = ((hue % 360 + 360) % 360) / 360f
        val s = saturation.coerceIn(0f, 1f)
        val l = lightness.coerceIn(0f, 1f)
        if (s == 0f) {
            val v = (l * 255).roundToInt()
            return Color(v, v, v)
        }
        val q = if (l < 0.5f) l * (1 + s) else l + s - l * s
        val p = 2 * l - q
        return Color(
            (hue2rgb(p, q, h + 1f / 3f) * 255).roundToInt().coerceIn(0, 255),
            (hue2rgb(p, q, h) * 255).roundToInt().coerceIn(0, 255),
            (hue2rgb(p, q, h - 1f / 3f) * 255).roundToInt().coerceIn(0, 255)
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
