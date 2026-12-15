package com.example.mpfor200.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.mpfor200.ui.glass.LiquidGlassBox
import com.example.mpfor200.ui.glass.LiquidGlassSurface
import com.example.mpfor200.ui.haptics.AppHaptics
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.GlassRole
import com.example.mpfor200.ui.theme.Space
import com.example.mpfor200.ui.theme.TouchTarget

/**
 * 统一顶部栏（液态玻璃浮层）。
 *
 * 改造前：GalleryActivity / SettingsActivity / UserInfoActivity / FeedPostDetailActivity
 * 各写一版返回栏，间距、字号、图标尺寸、状态栏 padding 全不一致，
 * 而且返回箭头点击区域只有 24dp（低于 Material 的 48dp 下限）。
 *
 * 现在：一条玻璃浮条 + 强制 48dp 触控区 + Material 3 的标题层级。
 * 浮在内容之上而不是整块不透明填充，是 Liquid Glass 的核心语言：
 * 让底下的照片/内容透出来，界面才有"层次"而不是"贴纸"。
 */
@Composable
fun AppTopBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    onBack: (() -> Unit)? = null,
    applyStatusBarPadding: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {}
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(if (applyStatusBarPadding) Modifier.statusBarsPadding() else Modifier)
            .padding(horizontal = Space.m, vertical = Space.s)
    ) {
        LiquidGlassBox(
            role = GlassRole.TopBar,
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp),
            cornerRadius = 29.dp,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = Space.s)
        ) {
            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (onBack != null) {
                    BackButton(onBack)
                    Spacer(Modifier.size(Space.xxs))
                } else {
                    Spacer(Modifier.size(Space.s))
                }

                Column(Modifier.weight(1f)) {
                    Text(
                        text = title,
                        color = AppColor.textPrimary,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (subtitle.isNotBlank()) {
                        Text(
                            text = subtitle,
                            color = AppColor.textMuted,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Space.xxs),
                    content = actions
                )
            }
        }
    }
}

@Composable
private fun BackButton(onBack: () -> Unit) {
    val view = LocalView.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.9f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 900f),
        label = "back_press"
    )
    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .size(TouchTarget.minDp)
            .clip(CircleShape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = {
                    AppHaptics.lightTap(view)
                    onBack()
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
            contentDescription = "返回",
            tint = AppColor.textPrimary,
            modifier = Modifier
                .size(20.dp)
                .scale(scale)
        )
    }
}

/** 顶栏右侧的玻璃图标按钮：视觉 40dp，触控区自动补到 48dp */
@Composable
fun TopBarIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    tint: Color = AppColor.textSecondary,
    enabled: Boolean = true
) {
    LiquidGlassBox(
        role = GlassRole.Action,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .size(40.dp),
        cornerRadius = 20.dp,
        onClick = if (enabled) onClick else null,
        onClickLabel = contentDescription
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (enabled) tint else AppColor.textDisabled,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

/** 顶栏右侧的文字按钮 */
@Composable
fun TopBarTextButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    highlight: Boolean = true
) {
    LiquidGlassSurface(
        backdrop = null,
        shape = RoundedCornerShape(20.dp),
        tint = if (enabled && highlight) AppColor.accentSoft.copy(alpha = 0.55f)
        else AppColor.surfaceRaised.copy(alpha = 0.50f),
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .height(40.dp)
            .widthIn(min = 56.dp),
        onClick = if (enabled) onClick else null,
        pressScale = 1.06f,
        shadowElevation = 0.dp
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .padding(horizontal = Space.m),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                color = when {
                    !enabled -> AppColor.textDisabled
                    highlight -> AppColor.accent
                    else -> AppColor.textSecondary
                },
                fontWeight = FontWeight.Medium
            )
        }
    }
}