package com.example.mpfor200.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.FontSize
import com.example.mpfor200.ui.theme.Radius
import com.example.mpfor200.ui.theme.Space
import com.example.mpfor200.ui.theme.TouchTarget

/**
 * 统一顶部栏。
 *
 * 【为什么抽出来】
 * GalleryActivity / SettingsActivity / UserInfoActivity / FeedPostDetailActivity
 * 各自手写了一版返回栏，间距、字号、返回图标尺寸、状态栏 padding 全都不一样。
 * 抽成一个组件后，新页面直接复用，也不会再出现"返回箭头 24dp 点击区域只有 24dp"
 * 这种无障碍问题（这里固定 48dp 触控区）。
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
            .background(AppColor.background)
            .then(if (applyStatusBarPadding) Modifier.statusBarsPadding() else Modifier)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = Space.s),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (onBack != null) {
                Box(
                    modifier = Modifier
                        .size(TouchTarget.icon)
                        .clip(CircleShape)
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowBack,
                        contentDescription = "返回",
                        tint = AppColor.textPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(Modifier.size(Space.xs))
            } else {
                Spacer(Modifier.size(Space.m))
            }

            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = AppColor.textPrimary,
                    fontSize = FontSize.title,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        color = AppColor.textMuted,
                        fontSize = FontSize.micro,
                        maxLines = 1
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.xxs),
                content = actions
            )
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(0.6.dp)
                .background(AppColor.divider)
        )
    }
}

/** 顶栏右侧的圆形图标按钮（48dp 触控区） */
@Composable
fun TopBarIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    tint: Color = AppColor.textSecondary,
    background: Color = AppColor.surfaceRaised,
    enabled: Boolean = true
) {
    Box(
        modifier = Modifier
            .size(TouchTarget.icon)
            .clip(CircleShape)
            .background(if (enabled) background else Color.Transparent)
            .then(
                if (enabled) {
                    Modifier.border(0.6.dp, AppColor.stroke, CircleShape)
                } else {
                    Modifier
                }
            )
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) tint else AppColor.textDisabled,
            modifier = Modifier.size(18.dp)
        )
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
    Box(
        modifier = Modifier
            .height(TouchTarget.icon)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(Radius.s))
            .background(if (enabled && highlight) AppColor.accentSoft else Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = Space.m),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = when {
                !enabled -> AppColor.textDisabled
                highlight -> AppColor.accent
                else -> AppColor.textSecondary
            },
            fontSize = FontSize.body,
            fontWeight = FontWeight.Medium
        )
    }
}