package com.example.mpfor200.ui.glass

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.mpfor200.ui.theme.Motion
import com.example.mpfor200.ui.theme.Radius
import com.example.mpfor200.ui.theme.Space
import com.kyant.backdrop.backdrops.LayerBackdrop

/**
 * 详情页专用的液态玻璃控件库。
 *
 * 三个约定：
 *  1. **玻璃永远采样它下面的内容**：传 [LayerBackdrop] 时走 Kyant 引擎做真实
 *     采样 + 边缘折射；没有可采样的图层（例如页面还没录层）就退化成静态玻璃，
 *     视觉语言一致，不会突然变成一块实色。
 *  2. **尺寸回到 Material 3**：视觉尺寸可以小，触控区一律补到 48dp；
 *     文字用 typography 里的 labelLarge/bodyLarge，不另起字号。
 *  3. **状态用动画表达**：按下靠弹簧放大（引擎内），选中靠颜色 + 图标切换，
 *     焦点靠染色加深，时长取自 [Motion]。
 */

// ============================================================
// 玻璃染色：跟随作品色板，深浅两套
// ============================================================

/** 页面级玻璃底噪。深色用 surfaceContainer 的实体感，浅色用白玻璃。 */
@Composable
fun glassTint(
    dark: Boolean,
    emphasis: Float = 1f,
    strong: Boolean = false
): Color {
    val scheme = MaterialTheme.colorScheme
    // strong = 输入框这种"上面要写字"的玻璃：留一点点透，但必须保证文字可读
    return if (dark) {
        scheme.surfaceContainerHigh.copy(alpha = (if (strong) 0.88f else 0.44f) * emphasis)
    } else {
        Color.White.copy(alpha = (if (strong) 0.90f else 0.46f) * emphasis)
    }
}

/** 落在照片上的玻璃要更实，否则白字会被亮部吃掉 */
@Composable
fun glassOnImageTint(dark: Boolean, emphasis: Float = 1f): Color =
    if (dark) Color(0xFF0B0C0E).copy(alpha = 0.52f * emphasis)
    else Color.White.copy(alpha = 0.52f * emphasis)

// ============================================================
// 按钮
// ============================================================

/**
 * 玻璃圆形图标按钮（M3 icon button 的玻璃变体）。
 * 视觉尺寸 44dp，触控区 48dp。
 */
@Composable
fun GlassIconButton(
    backdrop: LayerBackdrop?,
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = 44.dp,
    iconSize: Dp = 22.dp,
    tint: Color? = null,
    iconTint: Color? = null,
    chromatic: Boolean = false,
    onImage: Boolean = false,
    blur: Dp = 0.dp
) {
    val dark = MaterialTheme.colorScheme.background.luminanceIsDark()
    val container = tint ?: if (onImage) glassOnImageTint(dark) else glassTint(dark)
    val fg = iconTint ?: MaterialTheme.colorScheme.onSurface

    LiquidGlassSurface(
        backdrop = backdrop,
        shape = RoundedCornerShape(percent = 50),
        tint = if (enabled) container else container.copy(alpha = 0.22f),
        pressScale = 1.10f,
        lensRefraction = 6.dp,
        lensAmount = 14.dp,
        blurRadius = blur,
        chromaticAberration = chromatic,
        shadowElevation = if (onImage) 0.dp else 6.dp,
        isDark = dark,
        modifier = modifier
            .size(size)
            .minimumInteractiveComponentSize(),
        onClick = if (enabled) onClick else null,
        onClickLabel = contentDescription
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (enabled) fg else fg.copy(alpha = 0.38f),
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

/**
 * 玻璃胶囊按钮（比图标按钮更"有话说"的地方：关注 / 关注中 / 发送）。
 * [accent] 为 true 时用作品主色的 22% 填充，文字取 onPrimaryContainer，
 * 对应 M3 的 filled tonal button 语义。
 */
@Composable
fun GlassButton(
    backdrop: LayerBackdrop?,
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    trailingIcon: ImageVector? = null,
    accent: Boolean = false,
    selected: Boolean = false,
    enabled: Boolean = true,
    height: Dp = 40.dp,
    onImage: Boolean = false
) {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminanceIsDark()
    val base = if (onImage) glassOnImageTint(dark) else glassTint(dark)
    val tint = when {
        !enabled -> base.copy(alpha = 0.20f)
        accent -> scheme.primary.copy(alpha = if (dark) 0.30f else 0.22f)
        selected -> scheme.primary.copy(alpha = if (dark) 0.22f else 0.14f)
        else -> base
    }
    val contentColor = when {
        !enabled -> scheme.onSurface.copy(alpha = 0.38f)
        accent -> if (dark) scheme.onPrimaryContainer else scheme.onPrimaryContainer
        selected -> scheme.primary
        else -> scheme.onSurface
    }

    LiquidGlassSurface(
        backdrop = backdrop,
        shape = RoundedCornerShape(percent = 50),
        tint = tint,
        pressScale = 1.04f,
        lensRefraction = 5.dp,
        lensAmount = 10.dp,
        shadowElevation = if (onImage) 0.dp else 4.dp,
        isDark = dark,
        modifier = modifier.heightIn(min = height),
        onClick = if (enabled) onClick else null,
        onClickLabel = text
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = height)
                .padding(horizontal = Space.l),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (leadingIcon != null) {
                Icon(leadingIcon, contentDescription = null, tint = contentColor, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (trailingIcon != null) {
                Spacer(Modifier.width(6.dp))
                Icon(trailingIcon, contentDescription = null, tint = contentColor, modifier = Modifier.size(16.dp))
            }
        }
    }
}

/**
 * 玻璃计数按钮：图标 + 数字，用于点赞/收藏。
 * 数字变化时走滚动动画（animateContentSize + 颜色过渡），不做弹跳提示气泡——
 * 照片页需要的是"安静地确认"，不是演出。
 */
@Composable
fun GlassCounterButton(
    backdrop: LayerBackdrop?,
    icon: ImageVector,
    count: Int?,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    activeColor: Color = MaterialTheme.colorScheme.primary,
    onImage: Boolean = true
) {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminanceIsDark()
    val base = if (onImage) glassOnImageTint(dark) else glassTint(dark)
    val tint = if (active) activeColor.copy(alpha = if (dark) 0.30f else 0.20f) else base
    val fg by animateColorAsState(
        targetValue = if (active) activeColor else scheme.onSurface,
        animationSpec = tween(Motion.fast),
        label = "counter_fg"
    )

    LiquidGlassSurface(
        backdrop = backdrop,
        shape = RoundedCornerShape(percent = 50),
        tint = tint,
        pressScale = 1.08f,
        lensRefraction = 6.dp,
        lensAmount = 12.dp,
        shadowElevation = if (onImage) 0.dp else 4.dp,
        isDark = dark,
        modifier = modifier,
        onClick = onClick,
        onClickLabel = contentDescription
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 40.dp)
                .padding(horizontal = if (count != null) 14.dp else 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = fg,
                modifier = Modifier.size(20.dp)
            )
            if (count != null) {
                Spacer(Modifier.width(6.dp))
                Text(
                    text = formatCount(count),
                    style = MaterialTheme.typography.labelLarge,
                    color = fg
                )
            }
        }
    }
}

/** 1.2k / 3.4万 这类紧凑计数，M3 的 labelLarge 字号下不会顶到边界 */
fun formatCount(count: Int): String = when {
    count >= 10_000 -> String.format(java.util.Locale.CHINA, "%.1f万", count / 10_000f)
    else -> count.toString()
}

// ============================================================
// 标签 / 信息块
// ============================================================

/**
 * 玻璃小标签（M3 chip 的尺寸，胶囊形状）。
 * 32dp 高、labelLarge 字重，只承载"风格 / AI 增强 / 分辨率"这类不可点的元信息。
 */
@Composable
fun GlassChip(
    text: String,
    modifier: Modifier = Modifier,
    backdrop: LayerBackdrop? = null,
    leadingIcon: ImageVector? = null,
    onClick: (() -> Unit)? = null,
    onImage: Boolean = true,
    tint: Color? = null,
    contentColor: Color? = null
) {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminanceIsDark()
    val base = tint ?: if (onImage) glassOnImageTint(dark, 0.9f) else glassTint(dark)
    val fg = contentColor ?: if (onImage) scheme.inverseOnSurface.copy(alpha = 0.94f) else scheme.onSurfaceVariant

    LiquidGlassSurface(
        backdrop = backdrop,
        shape = RoundedCornerShape(percent = 50),
        tint = base,
        pressScale = 1.04f,
        lensRefraction = 4.dp,
        lensAmount = 8.dp,
        // 色散（chromatic aberration）在部分 Adreno/Mali 上会让 RenderThread SIGSEGV，
        // 详情页里玻璃数量多，这里保持关闭，只留折射 + 高光。
        chromaticAberration = false,
        shadowElevation = 0.dp,
        isDark = dark,
        modifier = modifier,
        onClick = onClick,
        onClickLabel = text
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 30.dp)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (leadingIcon != null) {
                Icon(leadingIcon, contentDescription = null, tint = fg, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(5.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                color = fg,
                maxLines = 1
            )
        }
    }
}

/**
 * 玻璃面板：EXIF、AI 文案、拍摄地这类成段内容用。
 * 对应 M3 的 card / filled tonal surface 语义，圆角取 shape scale 的 large(16) + 8。
 */
@Composable
fun GlassPanel(
    backdrop: LayerBackdrop?,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(Space.l),
    onClick: (() -> Unit)? = null,
    tint: Color? = null,
    content: @Composable () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminanceIsDark()
    LiquidGlassSurface(
        backdrop = backdrop,
        shape = RoundedCornerShape(Radius.s + 8.dp),
        tint = tint ?: glassTint(dark, emphasis = 0.9f),
        pressScale = 1.01f,
        lensRefraction = 8.dp,
        lensAmount = 16.dp,
        shadowElevation = 0.dp,
        isDark = dark,
        modifier = modifier,
        onClick = onClick
    ) {
        Box(Modifier.padding(contentPadding)) { content() }
    }
}

// ============================================================
// 输入框
// ============================================================

/**
 * 玻璃输入框（M3 text field 的玻璃变体）。
 *
 * 用 [BasicTextField] 自己搭装饰，是为了让玻璃真的透出下面的照片；
 * 直接放 M3 TextField 会盖一层不透明 containerColor，玻璃就白做了。
 * 尺寸/排版仍按 M3：容器高 48dp 起、水平 16dp、正文 bodyLarge、
 * 占位符 onSurfaceVariant、光标取 primary。
 */
@Composable
fun GlassTextField(
    value: String,
    onValueChange: (String) -> Unit,
    backdrop: LayerBackdrop?,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    enabled: Boolean = true,
    maxLines: Int = 4,
    imeAction: ImeAction = ImeAction.Send,
    onSend: () -> Unit = {},
    leadingIcon: ImageVector? = null,
    blur: Dp = 3.dp,
    strongGlass: Boolean = false
) {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminanceIsDark()
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val focusManager = LocalFocusManager.current

    val tint by animateColorAsState(
        targetValue = if (focused) {
            scheme.surfaceContainerHighest.copy(alpha = if (dark) 0.72f else 0.82f)
        } else {
            glassTint(dark, strong = strongGlass)
        },
        animationSpec = tween(Motion.fast),
        label = "field_tint"
    )
    val lens by animateFloatAsState(
        targetValue = if (focused) 10f else 5f,
        animationSpec = tween(Motion.normal),
        label = "field_lens"
    )

    LiquidGlassSurface(
        backdrop = backdrop,
        shape = RoundedCornerShape(percent = 50),
        tint = if (enabled) tint else tint.copy(alpha = 0.20f),
        pressScale = 1f,
        lensRefraction = lens.dp,
        lensAmount = 8.dp,
        blurRadius = blur,
        shadowElevation = 0.dp,
        isDark = dark,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(horizontal = Space.l, vertical = Space.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(Space.s))
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                enabled = enabled,
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = Space.m - 4.dp),
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurface),
                cursorBrush = SolidColor(scheme.primary),
                maxLines = maxLines,
                interactionSource = interaction,
                keyboardOptions = KeyboardOptions(imeAction = imeAction),
                keyboardActions = KeyboardActions(
                    onSend = {
                        onSend()
                        focusManager.clearFocus()
                    }
                ),
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (value.isEmpty()) {
                            Text(
                                text = placeholder,
                                style = MaterialTheme.typography.bodyMedium,
                                color = scheme.onSurfaceVariant
                            )
                        }
                        inner()
                    }
                }
            )
        }
    }
}

// ============================================================
// 小工具
// ============================================================

/** 用深色底判断当前是深色主题：ColorScheme 的 background 是最可靠的单一来源 */
fun Color.luminanceIsDark(): Boolean {
    val l = 0.2126f * red + 0.7152f * green + 0.0722f * blue
    return l < 0.5f
}

/** 那一行"图标 + 文字"的紧凑行动按钮，供面板底部使用 */
@Composable
fun RowScope.GlassTextAction(
    text: String,
    onClick: () -> Unit,
    icon: ImageVector? = null,
    enabled: Boolean = true
) {
    val color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .clickable(
                enabled = enabled,
                role = Role.Button,
                onClick = onClick
            )
            .heightIn(min = 48.dp)
            .minimumInteractiveComponentSize()
            .padding(horizontal = Space.s),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.xs)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(16.dp)
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = color
        )
    }
}