package com.example.mpfor200.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 设计令牌（Design Tokens）。
 *
 * 【为什么需要它】
 * 改造前，同一个页面里散落着 `Color(0xFF050505)`、`Color.White.copy(alpha = 0.42f)`、
 * `16.dp`、`13.sp` 这样的魔法值；8 个文件各自定义了一套 `Bg / Surface / Muted / Light`。
 * 结果就是：改一个颜色要改 8 处，深浅两套主题根本对不上，新页面抄老页面抄出一堆偏差。
 *
 * 这里把「间距 / 圆角 / 动效时长 / 透明度 / 字号」收敛成常量。
 * 颜色直接复用 [LiquidBlack]，不另起一套。
 */
object Space {
    val xxs = 2.dp
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val xl = 20.dp
    val xxl = 28.dp
    val huge = 40.dp

    /** 底部导航栏 + 系统手势区，滚动容器的安全底距 */
    val bottomSafe = 96.dp
}

object Radius {
    val xs = 6.dp
    val s = 10.dp
    val m = 14.dp
    val l = 18.dp
    val xl = 24.dp
    val hero = 28.dp
    val pill = 100.dp
}

/** 动效时长（毫秒）。统一之后过渡才有"节奏感"，而不是每个页面一个速度。 */
object Motion {
    const val instant = 90
    const val fast = 160
    const val normal = 220
    const val slow = 320
    const val page = 380
}

/** 透明度阶梯。文字层级只允许这五档，避免"0.42 / 0.45 / 0.48"这种随手写出来的值。 */
object Alpha {
    const val disabled = 0.30f
    const val muted = 0.42f
    const val secondary = 0.62f
    const val strong = 0.88f
    const val full = 1f

    const val hairline = 0.08f
    const val divider = 0.12f
    const val surface = 0.045f
    const val surfaceRaised = 0.08f
    const val stroke = 0.16f
}

/** 字号阶梯。 */
object FontSize {
    val micro = 9.sp
    val caption = 10.sp
    val label = 11.sp
    val body = 13.sp
    val bodyLarge = 15.sp
    val title = 17.sp
    val headline = 22.sp
    val display = 27.sp
}

object LineHeight {
    val caption = 14.sp
    val body = 19.sp
    val bodyLarge = 22.sp
    val title = 24.sp
    val headline = 30.sp
}

/**
 * 语义化颜色。全部从 [LiquidBlack] 派生，不再每个文件自己定义一套。
 * 语义名比 `Surface2` 这类名字更能表达意图，也方便以后接浅色主题。
 */
object AppColor {
    val background: Color = LiquidBlack.Background
    val backgroundElevated: Color = LiquidBlack.BackgroundElevated

    /** 卡片 / 面板底色（半透明白，叠在深色背景上） */
    val surface: Color = Color.White.copy(alpha = Alpha.surface)
    val surfaceRaised: Color = Color.White.copy(alpha = Alpha.surfaceRaised)

    val stroke: Color = Color.White.copy(alpha = Alpha.stroke)
    val divider: Color = Color.White.copy(alpha = Alpha.divider)

    val textPrimary: Color = LiquidBlack.TextPrimary
    val textSecondary: Color = Color.White.copy(alpha = Alpha.secondary)
    val textMuted: Color = Color.White.copy(alpha = Alpha.muted)
    val textDisabled: Color = Color.White.copy(alpha = Alpha.disabled)

    /** 品牌强调色（青）—— 与底部导航选中态、AI 标识保持同一个色 */
    val accent: Color = Color(0xFF00D2FC)
    val accentSoft: Color = Color(0xFF00D2FC).copy(alpha = 0.16f)

    val success: Color = Color(0xFF4ADE80)
    val danger: Color = Color(0xFFFF6B6B)
    val warning: Color = Color(0xFFFFC857)

    /** 图片占位 / 骨架屏底色 */
    val placeholder: Color = Color(0xFF1A1A1A)
    val placeholderShine: Color = Color(0xFF242424)
}

/** 交互态的最小点击区域（Material 无障碍规范 48dp） */
object TouchTarget {
    val min = 48.dp
    val icon = 44.dp
}