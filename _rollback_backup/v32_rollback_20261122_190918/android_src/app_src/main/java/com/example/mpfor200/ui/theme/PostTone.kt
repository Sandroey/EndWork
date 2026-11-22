package com.example.mpfor200.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 「一帖一版」取色层：从帖子自己的色彩信息派生一整套 Material 3 配色。
 *
 * 【为什么需要】
 * 详情页是一个"作品页"，每张照片的情绪都不一样。全 App 共用一套品牌青，
 * 会让所有作品看起来像同一个模板。这里用帖子自带的 seed（后端 AI 抽的
 * 主色 grad_r/g/b，没有就按风格/作者推断）生成一份只作用于详情页的
 * [ColorScheme]，页面底色、胶囊、按钮、输入框会跟着作品一起偏色，
 * 但全局主题（[NegativeSpaceTheme]）不受影响。
 *
 * 【怎么算】
 * 1. sRGB → OKLab/OKLCH。OKLab 的 L 与人的明度感知近似线性，直接当作
 *    M3 的 tone（0..100）用，比 HSL 的 lightness 稳得多（HSL 的 50% 灰
 *    和 50% 蓝看起来完全不是一个亮度）。
 * 2. 每个角色取固定 tone（M3 的 tone-based 映射）：
 *    Light  primary 40 / container 90 / on-container 10，surface 98…90；
 *    Dark   primary 80 / container 30 / on-container 90，surface 6…21。
 * 3. 饱和度（chroma）按角色分档：primary 用种子色本身的 chroma（限幅），
 *    secondary 约 1/3，tertiary 换 60° 色相，neutral 表面只留 8% 的 chroma
 *    —— 所以底色只是"带一点体温"，不会变成大色块，正文对比度仍达标。
 * 4. 超出 sRGB 的色用二分法把 chroma 压回色域，保证不出现偏色/溢出。
 *
 * 【降级】
 * 种子色饱和度太低（灰度照片、黑白风格）时判定为非彩色：
 * 表面保持中性灰，primary 回落到品牌青 [BrandCyan]，视觉上等同现在的主题。
 */
@Immutable
data class PostTonePalette(
    /** 只给详情页用的 M3 配色 */
    val scheme: ColorScheme,
    /** 原始种子色（页头渐变、玻璃染色用） */
    val seed: Color,
    /** OKLCH 色相 0..360 */
    val hue: Float,
    /** OKLCH 饱和度 0..0.4 */
    val chroma: Float,
    /** 种子色是否有明显色彩倾向 */
    val isChromatic: Boolean
)

/** 当前帖子色调；不在详情页内时为 null，调用方据此回落到全局主题。 */
val LocalPostTone = staticCompositionLocalOf<PostTonePalette?> { null }

object PostTone {

    /** 帖子的种子色饱和度低于这个值就当作黑白作品 */
    private const val CHROMATIC_FLOOR = 0.035f

    fun palette(seed: Color, dark: Boolean): PostTonePalette {
        val (l, a, b) = srgbToOklab(seed)
        val chroma = sqrt(a * a + b * b)
        val hue = Math.toDegrees(atan2(b.toDouble(), a.toDouble()).toDouble()).toFloat()
            .let { if (it < 0f) it + 360f else it }
        val chromatic = chroma >= CHROMATIC_FLOOR

        // 非彩色：主色换成品牌青，表面继续用中性色
        val accent = if (chromatic) seed else BrandCyan
        val (_, accentA, accentB) = srgbToOklab(accent)
        val accentChroma = sqrt(accentA * accentA + accentB * accentB)
        val accentHue = Math.toDegrees(atan2(accentB.toDouble(), accentA.toDouble()).toDouble())
            .toFloat().let { if (it < 0f) it + 360f else it }

        // 角色色度：M3 里 primary 最艳，secondary 收敛，tertiary 换色相
        val primaryChroma = accentChroma.coerceIn(0.055f, 0.135f)
        val secondaryChroma = (primaryChroma * 0.34f).coerceAtLeast(0.016f)
        val tertiaryChroma = (primaryChroma * 0.62f).coerceIn(0.030f, 0.085f)
        val tertiaryHue = (accentHue + 58f) % 360f
        // 表面只带一点点种子色相，chroma 上限 0.012，几乎只在纯色大平面上看得出来
        val neutralChroma = (chroma * 0.10f).coerceIn(0f, 0.012f)

        fun neutral(tone: Float) = tone(tone, neutralChroma, accentHue)
        fun primary(tone: Float) = tone(tone, primaryChroma, accentHue)
        fun secondary(tone: Float) = tone(tone, secondaryChroma, accentHue)
        fun tertiary(tone: Float) = tone(tone, tertiaryChroma, tertiaryHue)

        val scheme = if (dark) {
            darkColorScheme(
                primary = primary(80f),
                onPrimary = primary(20f),
                primaryContainer = primary(32f),
                onPrimaryContainer = primary(92f),
                inversePrimary = primary(42f),
                secondary = secondary(80f),
                onSecondary = secondary(20f),
                secondaryContainer = secondary(30f),
                onSecondaryContainer = secondary(92f),
                tertiary = tertiary(78f),
                onTertiary = tertiary(20f),
                tertiaryContainer = tertiary(30f),
                onTertiaryContainer = tertiary(92f),
                background = neutral(5f),
                onBackground = neutral(92f),
                surface = neutral(6f),
                onSurface = neutral(92f),
                surfaceVariant = neutral(28f),
                onSurfaceVariant = neutral(82f),
                surfaceTint = primary(80f),
                surfaceBright = neutral(26f),
                surfaceDim = neutral(6f),
                surfaceContainerLowest = neutral(3f),
                surfaceContainerLow = neutral(9f),
                surfaceContainer = neutral(12f),
                surfaceContainerHigh = neutral(16f),
                surfaceContainerHighest = neutral(21f),
                inverseSurface = neutral(92f),
                inverseOnSurface = neutral(20f),
                error = Color(0xFFFFB4AB),
                onError = Color(0xFF690005),
                errorContainer = Color(0xFF93000A),
                onErrorContainer = Color(0xFFFFDAD6),
                outline = neutral(62f),
                outlineVariant = neutral(30f),
                scrim = Color.Black
            )
        } else {
            lightColorScheme(
                primary = primary(40f),
                onPrimary = Color.White,
                primaryContainer = primary(90f),
                onPrimaryContainer = primary(12f),
                inversePrimary = primary(80f),
                secondary = secondary(40f),
                onSecondary = Color.White,
                secondaryContainer = secondary(90f),
                onSecondaryContainer = secondary(12f),
                tertiary = tertiary(40f),
                onTertiary = Color.White,
                tertiaryContainer = tertiary(90f),
                onTertiaryContainer = tertiary(12f),
                background = neutral(98f),
                onBackground = neutral(12f),
                surface = neutral(99f),
                onSurface = neutral(12f),
                surfaceVariant = neutral(92f),
                onSurfaceVariant = neutral(34f),
                surfaceTint = primary(40f),
                surfaceBright = neutral(99f),
                surfaceDim = neutral(88f),
                surfaceContainerLowest = neutral(100f),
                surfaceContainerLow = neutral(96f),
                surfaceContainer = neutral(94f),
                surfaceContainerHigh = neutral(92f),
                surfaceContainerHighest = neutral(90f),
                inverseSurface = neutral(20f),
                inverseOnSurface = neutral(96f),
                error = Color(0xFFB3261E),
                onError = Color.White,
                errorContainer = Color(0xFFF9DEDC),
                onErrorContainer = Color(0xFF410E0B),
                outline = neutral(52f),
                outlineVariant = neutral(82f),
                scrim = Color.Black
            )
        }

        return PostTonePalette(
            scheme = scheme,
            seed = seed,
            hue = accentHue,
            chroma = accentChroma,
            isChromatic = chromatic
        )
    }

    /**
     * 取指定 tone 的实色。
     * @param lightnessTone 0..100，直接对应 OKLab 的 L
     * @param chroma 0..0.4，超出 sRGB 时二分压回色域
     * @param hueDeg 0..360
     */
    fun tone(lightnessTone: Float, chroma: Float, hueDeg: Float): Color {
        val l = (lightnessTone / 100f).coerceIn(0f, 1f)
        val h = Math.toRadians(hueDeg.toDouble())
        var lo = 0f
        var hi = chroma.coerceIn(0f, 0.4f)
        // 无彩色一定能转回 sRGB（灰阶在色域内）
        var best: Color = oklchToColor(l, 0f, h) ?: Color.Black
        if (hi <= 0f) return best
        // 先试满饱和；不在色域就二分
        val full = oklchToColor(l, hi, h)
        if (full != null) return full
        repeat(14) {
            val mid = (lo + hi) / 2f
            val c = oklchToColor(l, mid, h)
            if (c != null) {
                best = c
                lo = mid
            } else {
                hi = mid
            }
        }
        return best
    }

    /** 色相偏移后的同族色，用于页头光晕、第二层玻璃 */
    fun shift(color: Color, hueDelta: Float, toneDelta: Float = 0f): Color {
        val (l, a, b) = srgbToOklab(color)
        val c = sqrt(a * a + b * b)
        val h = Math.toDegrees(atan2(b.toDouble(), a.toDouble()).toDouble()).toFloat()
        return tone(((l * 100f) + toneDelta).coerceIn(0f, 100f), c, (h + hueDelta + 360f) % 360f)
    }

    // ============ 色彩空间换算（sRGB ⇄ OKLab） ============

    private fun linearize(c: Float): Float =
        if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)

    private fun delinearize(c: Float): Float =
        if (c <= 0.0031308f) c * 12.92f else 1.055f * c.pow(1f / 2.4f) - 0.055f

    private fun srgbToOklab(color: Color): Triple<Float, Float, Float> {
        val r = linearize(color.red)
        val g = linearize(color.green)
        val b = linearize(color.blue)

        val l = 0.4122214708f * r + 0.5363325363f * g + 0.0514459929f * b
        val m = 0.2119034982f * r + 0.6806995451f * g + 0.1073969566f * b
        val s = 0.0883024619f * r + 0.2817188376f * g + 0.6299787005f * b

        val l_ = cbrt(l)
        val m_ = cbrt(m)
        val s_ = cbrt(s)

        return Triple(
            0.2104542553f * l_ + 0.7936177850f * m_ - 0.0040720468f * s_,
            1.9779984951f * l_ - 2.4285922050f * m_ + 0.4505937099f * s_,
            0.0259040371f * l_ + 0.7827717662f * m_ - 0.8086757660f * s_
        )
    }

    /** 转回 sRGB；越界返回 null（供色域二分用） */
    private fun oklchToColor(l: Float, c: Float, hueRad: Double): Color? {
        val a = c * cos(hueRad).toFloat()
        val b = c * sin(hueRad).toFloat()

        val l_ = l + 0.3963377774f * a + 0.2158037573f * b
        val m_ = l - 0.1055613458f * a - 0.0638541728f * b
        val s_ = l - 0.0894841775f * a - 1.2914855480f * b

        val l3 = l_ * l_ * l_
        val m3 = m_ * m_ * m_
        val s3 = s_ * s_ * s_

        val r = 4.0767416621f * l3 - 3.3077115913f * m3 + 0.2309699292f * s3
        val g = -1.2684380046f * l3 + 2.6097574011f * m3 - 0.3413193965f * s3
        val bl = -0.0041960863f * l3 - 0.7034186147f * m3 + 1.7076147010f * s3

        val eps = 0.0005f
        if (r < -eps || r > 1f + eps || g < -eps || g > 1f + eps || bl < -eps || bl > 1f + eps) {
            return null
        }
        return Color(
            delinearize(r.coerceIn(0f, 1f)),
            delinearize(g.coerceIn(0f, 1f)),
            delinearize(bl.coerceIn(0f, 1f))
        )
    }

    /** 两个颜色在 OKLab 里做混合，比直接 lerp sRGB 更不容易发灰 */
    fun mix(from: Color, to: Color, fraction: Float): Color {
        val f = fraction.coerceIn(0f, 1f)
        val (l1, a1, b1) = srgbToOklab(from)
        val (l2, a2, b2) = srgbToOklab(to)
        val l = l1 + (l2 - l1) * f
        val a = a1 + (a2 - a1) * f
        val b = b1 + (b2 - b1) * f
        val chroma = sqrt(a * a + b * b)
        val hue = atan2(b.toDouble(), a.toDouble())
        return oklchToColor(l, chroma, hue) ?: from
    }

    /** 相对亮度（WCAG），用于在图片上选黑字还是白字 */
    fun luminance(color: Color): Float {
        val r = linearize(color.red)
        val g = linearize(color.green)
        val b = linearize(color.blue)
        return 0.2126f * r + 0.7152f * g + 0.0722f * b
    }

    /** 对比度 ≥ 4.5 返回 true，用来决定玻璃上的文字颜色 */
    fun isReadableOn(foreground: Color, background: Color): Boolean {
        val l1 = luminance(foreground)
        val l2 = luminance(background)
        val hi = maxOf(l1, l2)
        val lo = minOf(l1, l2)
        return (hi + 0.05f) / (lo + 0.05f) >= 4.5f
    }

    /** 白/黑二选一，取对比更高的那个 */
    fun readableOn(background: Color): Color {
        val white = Color.White
        val black = Color(0xFF101114)
        return if (isReadableOn(white, background) || !isReadableOn(black, background)) white else black
    }
}

/**
 * 在详情页里套一层"作品自己的主题"。
 * palette 为 null 时原样输出，保证其它页面/未加载完的状态不受影响。
 */
@Composable
fun PostToneTheme(palette: PostTonePalette?, content: @Composable () -> Unit) {
    if (palette == null) {
        content()
    } else {
        CompositionLocalProvider(LocalPostTone provides palette) {
            MaterialTheme(
                colorScheme = palette.scheme,
                typography = MaterialTheme.typography,
                shapes = MaterialTheme.shapes,
                content = content
            )
        }
    }
}