package com.example.mpfor200.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 设计令牌（Design Tokens）
 * ============================================================
 * 三层结构：
 *   1. 基础令牌  Space / Radius / Motion / Alpha / FontSize —— 纯数值，与主题无关
 *   2. 语义色板  [AppPalette] —— 深/浅两套，由 [AppColor] 暴露给业务代码
 *   3. 玻璃令牌  [GlassParams] —— 液态玻璃的折射/模糊/染色/高光，按角色分档
 *
 * 约定：
 *   · 间距一律走 4dp 网格（Material 3 的 4dp baseline grid）
 *   · 圆角走 Material 3 的 shape scale（extraSmall → extraLarge 的等比映射）
 *   · 动效时长只有 5 档，缓动统一 —— 这样过渡才有节奏感，而不是每页一个速度
 *   · 透明度只有 5 档 + 4 个表面/描边档，禁止随手写 0.42 / 0.45 / 0.48
 */

// ============================================================
// 1. 基础令牌
// ============================================================

/** 4dp 网格间距 */
object Space {
    val none = 0.dp
    val xxs = 2.dp
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val xl = 20.dp
    val xxl = 24.dp
    val xxxl = 32.dp
    val huge = 40.dp

    /** 底部导航栏 + 手势区之上，滚动容器需要预留的安全底距 */
    val bottomSafe = 96.dp

    /** 悬浮玻璃条悬浮在内容之上时，内容需要让出的顶距 */
    val topBarFloat = 76.dp
}

/**
 * 圆角：与 Material 3 的 shape scale 一一对应。
 * extraSmall 4 / small 8 / medium 12 / large 16 / extraLarge 28
 */
object Radius {
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val xl = 20.dp
    val hero = 28.dp
    val pill = 100.dp
}

/** 动效时长（毫秒） */
object Motion {
    const val instant = 90
    const val fast = 160
    const val normal = 220
    const val slow = 320
    const val page = 380
    const val emphasized = 480
}

/** 动效缓动。Material 3 的 emphasized 曲线用于"有存在感"的位移。 */
object Ease {
    /** 标准进出：Material 3 emphasized decelerate 的近似 */
    val emphasized: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    /** 强调加速：用于退场 */
    val emphasizedAccel: Easing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

    val standard: Easing = FastOutSlowInEasing
    val decelerate: Easing = LinearOutSlowInEasing
}

/** 透明度阶梯 */
object Alpha {
    const val disabled = 0.38f
    const val muted = 0.60f
    const val secondary = 0.74f
    const val strong = 0.88f
    const val full = 1f

    // 表面 / 描边
    const val hairline = 0.08f
    const val divider = 0.12f
    const val surface = 0.05f
    const val surfaceRaised = 0.09f
    const val stroke = 0.16f

    // 玻璃态
    const val glassTint = 0.06f
    const val glassBorder = 0.28f
    const val glassSpecular = 0.14f
    const val pressedScale = 0.97f
}

/** 字号阶梯（与 Material 3 的 type scale 对齐） */
object FontSize {
    val micro = 9.sp
    val caption = 11.sp
    val label = 12.sp
    val body = 14.sp
    val bodyLarge = 16.sp
    val title = 20.sp
    val headline = 24.sp
    val display = 28.sp
}

object LineHeight {
    val caption = 14.sp
    val body = 20.sp
    val bodyLarge = 24.sp
    val title = 26.sp
    val headline = 32.sp
}

/** 交互态最小点击区域（Material 无障碍规范 48dp） */
object TouchTarget {
    const val min = 48
    val minDp = 48.dp
    val icon = 44.dp
    val iconSize = 22.dp
}

// ============================================================
// 2. 语义色板
// ============================================================

/** Status chip content and container are paired so the readable foreground stays with its surface. */
enum class StatusBadgeTone { Accent, Warning, Error }

@Immutable
data class StatusBadgeColors(val container: Color, val content: Color)

@Immutable
data class AppPalette(
    val isDark: Boolean,
    val background: Color,
    val backgroundElevated: Color,
    val surface: Color,
    val surfaceRaised: Color,
    val surfaceSunken: Color,
    val stroke: Color,
    val strokeStrong: Color,
    val divider: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val textDisabled: Color,
    val accent: Color,
    val accentOn: Color,
    val accentSoft: Color,
    val accentGlow: Color,
    val success: Color,
    val danger: Color,
    val warning: Color,
    val placeholder: Color,
    val placeholderShine: Color
) {
    /** 玻璃保留原有透光率，底色只混入少量当前主色。 */
    val navigationGlass: Color
        get() = accent.copy(alpha = 0.045f).compositeOver(backgroundElevated)
            .copy(alpha = if (isDark) 0.50f else 0.43f)

    /** Active placeholders, counters and metadata are not disabled controls. */
    val activeHintText: Color
        get() = textSecondary.compositeOver(backgroundElevated)

    /** Local opaque surface with the same tinted appearance on the theme background.
     *  Preserve the original semantic hue and adjust toward black/white only if necessary.
     */
    fun statusBadge(tone: StatusBadgeTone): StatusBadgeColors {
        val base = when (tone) {
            StatusBadgeTone.Accent -> accent
            StatusBadgeTone.Warning -> warning
            StatusBadgeTone.Error -> danger
        }
        val container = base.copy(alpha = 0.14f).compositeOver(background)
        val anchor = if (isDark) Color.White else Color.Black
        val content = if (PostTone.isReadableOn(base, container)) base else {
            (1..10).asSequence()
                .map { lerp(base, anchor, it / 10f) }
                .firstOrNull { PostTone.isReadableOn(it, container) }
                ?: PostTone.readableOn(container)
        }
        return StatusBadgeColors(container, content)
    }
}

/** Compact information shown over arbitrary photos needs a stable, dark scrim. */
object PhotoOverlayText {
    val container = Color.Black.copy(alpha = 0.78f)
    val content = Color.White
}

/** 品牌青：整套配色的种子色 */
val BrandCyan = Color(0xFF00D2FC)

/** 深色板（默认） */
val DarkPalette = AppPalette(
    isDark = true,
    background = Color(0xFF050506),
    backgroundElevated = Color(0xFF0C0C0E),
    surface = Color.White.copy(alpha = 0.05f),
    surfaceRaised = Color.White.copy(alpha = 0.09f),
    surfaceSunken = Color.Black.copy(alpha = 0.35f),
    stroke = Color.White.copy(alpha = 0.16f),
    strokeStrong = Color.White.copy(alpha = 0.28f),
    divider = Color.White.copy(alpha = 0.12f),
    textPrimary = Color(0xFFF4F5F7),
    textSecondary = Color.White.copy(alpha = 0.74f),
    textMuted = Color.White.copy(alpha = 0.55f),
    textDisabled = Color.White.copy(alpha = 0.38f),
    accent = BrandCyan,
    accentOn = Color(0xFF00202A),
    accentSoft = BrandCyan.copy(alpha = 0.16f),
    accentGlow = BrandCyan.copy(alpha = 0.35f),
    success = Color(0xFF4ADE80),
    danger = Color(0xFFFF6B6B),
    warning = Color(0xFFFFC857),
    placeholder = Color(0xFF1A1B1E),
    placeholderShine = Color(0xFF26282C)
)

/** 浅色底上用更深的品牌青，确保白色按钮文字和浅色标签都清晰。 */
private val LightAccent = Color(0xFF006D84)

val LightPalette = AppPalette(
    isDark = false,
    background = Color(0xFFF6F7F9),
    backgroundElevated = Color(0xFFFFFFFF),
    surface = Color.White.copy(alpha = 0.72f),
    surfaceRaised = Color.White.copy(alpha = 0.92f),
    surfaceSunken = Color.Black.copy(alpha = 0.04f),
    stroke = Color.Black.copy(alpha = 0.10f),
    strokeStrong = Color.Black.copy(alpha = 0.18f),
    divider = Color.Black.copy(alpha = 0.08f),
    textPrimary = Color(0xFF111318),
    textSecondary = Color.Black.copy(alpha = 0.74f),
    textMuted = Color.Black.copy(alpha = 0.55f),
    textDisabled = Color.Black.copy(alpha = 0.38f),
    accent = LightAccent,
    accentOn = Color(0xFFFFFFFF),
    accentSoft = LightAccent.copy(alpha = 0.12f),
    accentGlow = LightAccent.copy(alpha = 0.28f),
    success = Color(0xFF16A34A),
    danger = Color(0xFFDC2626),
    warning = Color(0xFFD97706),
    placeholder = Color(0xFFE6E8EC),
    placeholderShine = Color(0xFFF2F4F7)
)

internal val LocalAppPalette = compositionLocalOf { LightPalette }

/** 每个窗口从所在的主题读取色板，换色时只更新订阅颜色的组件。 */
val AppColor: AppPalette
    @Composable @ReadOnlyComposable get() = LocalAppPalette.current

// ============================================================
// 3. 液态玻璃令牌
// ============================================================

/** 玻璃表面在界面中的角色 —— 不同角色用不同的折射强度与圆角 */
enum class GlassRole {
    /** 底部导航胶囊：最厚、折射最强 */
    Navigation,

    /** 悬浮顶栏 / 工具条 */
    TopBar,

    /** 大面板（AI 助手、详情卡） */
    Panel,

    /** 小胶囊按钮（筛选、标签） */
    Chip,

    /** 悬浮操作按钮 */
    Fab,

    /** 卡片上的操作按钮（点赞/评论） */
    Action
}

/**
 * 一组液态玻璃参数。
 *
 * 折射类参数（refractionHeight / offset / dispersion）只对 API 33+ 的原生实现生效；
 * tint / border / specular 是 Compose 侧的"玻璃外观"，任何时候都在画，
 * 因此低版本设备上仍是同一套视觉语言，只是没有折射位移。
 */
@Immutable
data class GlassParams(
    val cornerRadius: Float,
    val refractionHeight: Float,
    val refractionOffset: Float,
    val dispersion: Float,
    val blurRadius: Float,
    val tintAlpha: Float,
    val tint: Color,
    val borderWidth: Float,
    val borderColor: Color,
    val specularColor: Color,
    /** 是否在按下时提供"液体回弹"缩放 */
    val pressElastic: Boolean
)

object Glass {

    fun of(role: GlassRole, colors: AppPalette): GlassParams {
        val dark = colors.isDark
        // 浅色染白、深色染黑：同一套折射参数靠 tint 适配两套主题
        val tintColor = colors.backgroundElevated
        return when (role) {
            GlassRole.Navigation -> GlassParams(
                cornerRadius = 32f,
                // 折射带覆盖大半个胶囊；偏移别太大，否则图标下方的背景会被明显"扯断"。
                // blurRadius 的单位是 dp，由 MainActivity 乘 density 后传给原生库。
                refractionHeight = 38f,
                refractionOffset = 26f,
                dispersion = 0.45f,
                blurRadius = 5f,
                // 浅色：白色薄染 + 较强顶缘高光，整条像一块磨砂白玻璃；
                // 深色：用近黑染色，避免在深色底上糊成一层灰雾。
                tintAlpha = if (dark) 0.52f else 0.34f,
                tint = tintColor,
                borderWidth = 1f,
                borderColor = if (dark) Color.White.copy(alpha = 0.22f)
                else Color.White.copy(alpha = 0.62f),
                specularColor = Color.White.copy(alpha = if (dark) 0.18f else 0.62f),
                pressElastic = true
            )

            GlassRole.TopBar -> GlassParams(
                cornerRadius = 24f,
                refractionHeight = 10f,
                refractionOffset = 44f,
                dispersion = 0.30f,
                blurRadius = 0.020f,
                tintAlpha = if (dark) 0.045f else 0.55f,
                tint = tintColor,
                borderWidth = 1f,
                borderColor = if (dark) Color.White.copy(alpha = 0.20f)
                else Color.Black.copy(alpha = 0.10f),
                specularColor = Color.White.copy(alpha = if (dark) 0.10f else 0.45f),
                pressElastic = false
            )

            GlassRole.Panel -> GlassParams(
                cornerRadius = 28f,
                refractionHeight = 16f,
                refractionOffset = 70f,
                dispersion = 0.34f,
                blurRadius = 0.032f,
                tintAlpha = if (dark) 0.06f else 0.72f,
                tint = tintColor,
                borderWidth = 1.2f,
                borderColor = if (dark) Color.White.copy(alpha = 0.24f)
                else Color.Black.copy(alpha = 0.12f),
                specularColor = Color.White.copy(alpha = if (dark) 0.14f else 0.60f),
                pressElastic = false
            )

            GlassRole.Chip -> GlassParams(
                cornerRadius = 18f,
                refractionHeight = 8f,
                refractionOffset = 30f,
                dispersion = 0.22f,
                blurRadius = 0.014f,
                tintAlpha = if (dark) 0.05f else 0.52f,
                tint = tintColor,
                borderWidth = 1f,
                borderColor = if (dark) Color.White.copy(alpha = 0.18f)
                else Color.Black.copy(alpha = 0.08f),
                specularColor = Color.White.copy(alpha = if (dark) 0.08f else 0.40f),
                pressElastic = true
            )

            GlassRole.Fab -> GlassParams(
                cornerRadius = 30f,
                refractionHeight = 12f,
                refractionOffset = 52f,
                dispersion = 0.36f,
                blurRadius = 0.024f,
                // 悬浮在照片之上，染色需要更实一些，否则"+"会被底图吃掉
                tintAlpha = if (dark) 0.20f else 0.60f,
                tint = tintColor,
                borderWidth = 1.1f,
                borderColor = if (dark) Color.White.copy(alpha = 0.24f)
                else Color.Black.copy(alpha = 0.12f),
                specularColor = Color.White.copy(alpha = if (dark) 0.12f else 0.50f),
                pressElastic = true
            )

            GlassRole.Action -> GlassParams(
                cornerRadius = 22f,
                refractionHeight = 6f,
                refractionOffset = 24f,
                dispersion = 0.18f,
                blurRadius = 0.012f,
                tintAlpha = if (dark) 0.06f else 0.54f,
                tint = tintColor,
                borderWidth = 0.9f,
                borderColor = if (dark) Color.White.copy(alpha = 0.16f)
                else Color.Black.copy(alpha = 0.08f),
                specularColor = Color.White.copy(alpha = if (dark) 0.07f else 0.35f),
                pressElastic = true
            )
        }
    }
}

/** Material 3 形状体系，与 [Radius] 同源 */
val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(Radius.xs),
    small = RoundedCornerShape(Radius.s),
    medium = RoundedCornerShape(Radius.m),
    large = RoundedCornerShape(Radius.l),
    extraLarge = RoundedCornerShape(Radius.hero)
)