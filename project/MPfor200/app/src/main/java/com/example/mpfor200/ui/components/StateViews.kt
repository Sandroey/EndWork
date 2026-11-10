package com.example.mpfor200.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.FontSize
import com.example.mpfor200.ui.theme.LineHeight
import com.example.mpfor200.ui.theme.Motion
import com.example.mpfor200.ui.theme.Radius
import com.example.mpfor200.ui.theme.Space

/**
 * 统一的状态视图：空 / 连接中 / 错误 / 加载 / 骨架。
 *
 * 【为什么需要】
 * 改造前，列表页失败只弹一个 Toast，然后渲染一个纯白（黑）的空屏，
 * 用户不知道是"没数据"还是"网断了"，也不知道能做什么。
 * 这里把三种状态做成统一组件，配上行动按钮。
 */

/**
 * 连接中：只转圈，不显示任何报错文案。
 *
 * 【为什么不用 ErrorState】
 * 后端没启动、或手机连着的隧道断了，是最常见的开发期状态。
 * 这时候弹一个红色报错卡片既难看也没用 —— 用户唯一能做的只有等。
 * 所以这里退化成"一直转圈 + 后台静默重试"，服务一回来列表就自己出现了。
 *
 * 三个点做呼吸式明暗循环，比一个干巴巴的转圈更"活着"。
 */
@Composable
fun ConnectingState(
    modifier: Modifier = Modifier,
    message: String = "正在加载…"
) {
    val infinite = rememberInfiniteTransition(label = "connecting")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 3f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = androidx.compose.animation.core.LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "dot_phase"
    )

    Column(
        modifier = modifier.padding(Space.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(34.dp),
            color = AppColor.accent,
            strokeWidth = 2.5.dp,
            trackColor = AppColor.accent.copy(alpha = 0.12f)
        )

        Spacer(Modifier.height(Space.l))

        Text(
            text = message,
            color = AppColor.textSecondary,
            fontSize = FontSize.body,
            textAlign = TextAlign.Center
        )

        Spacer(Modifier.height(Space.m))

        // 三个呼吸点：当前点最亮，其余两点渐暗
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(3) { index ->
                val distance = kotlin.math.abs(phase - index)
                val strength = (1f - distance.coerceAtMost(1f)).coerceIn(0f, 1f)
                Box(
                    Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(AppColor.accent.copy(alpha = 0.18f + 0.62f * strength))
                )
            }
        }
    }
}

/** 空状态：有插图位、标题、说明、可选行动按钮 */
@Composable
fun EmptyState(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    icon: ImageVector? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = Space.xxl, vertical = Space.huge),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        if (icon != null) {
            Box(
                Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(AppColor.surfaceRaised),
                contentAlignment = Alignment.Center
            ) {
                androidx.compose.material3.Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = AppColor.textMuted,
                    modifier = Modifier.size(28.dp)
                )
            }
            Spacer(Modifier.height(Space.l))
        }
        Text(
            text = title,
            color = AppColor.textSecondary,
            fontSize = FontSize.bodyLarge,
            fontWeight = FontWeight.Medium
        )
        if (subtitle.isNotBlank()) {
            Spacer(Modifier.height(Space.s))
            Text(
                text = subtitle,
                color = AppColor.textMuted,
                fontSize = FontSize.body,
                lineHeight = LineHeight.body,
                textAlign = TextAlign.Center
            )
        }
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(Space.xl))
            CompactButton(text = actionLabel, primary = true, onClick = onAction)
        }
    }
}

/** 错误状态：显示原因 + 重试 */
@Composable
fun ErrorState(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = "加载失败"
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = Space.xxl, vertical = Space.huge),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = title,
            color = AppColor.textSecondary,
            fontSize = FontSize.bodyLarge,
            fontWeight = FontWeight.Medium
        )
        Spacer(Modifier.height(Space.s))
        Text(
            text = message,
            color = AppColor.textMuted,
            fontSize = FontSize.body,
            lineHeight = LineHeight.body,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(Space.xl))
        CompactButton(text = "重试", primary = true, onClick = onRetry)
    }
}

/** 首屏加载：居中转圈 + 文案 */
@Composable
fun LoadingState(
    modifier: Modifier = Modifier,
    label: String = "加载中",
    color: Color = AppColor.textMuted
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(22.dp),
            color = color,
            strokeWidth = 2.dp
        )
        Spacer(Modifier.height(Space.m))
        Text(text = label, color = AppColor.textMuted, fontSize = FontSize.label)
    }
}

/** 呼吸动画的占位块，用于骨架屏 */
@Composable
fun SkeletonBlock(
    modifier: Modifier = Modifier,
    corner: androidx.compose.ui.unit.Dp = Radius.s
) {
    val transition = rememberInfiniteTransition(label = "skeleton")
    val alpha by transition.animateFloat(
        initialValue = 0.55f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(Motion.slow * 3),
            repeatMode = RepeatMode.Reverse
        ),
        label = "skeleton_alpha"
    )
    Box(
        modifier
            .clip(RoundedCornerShape(corner))
            .background(AppColor.placeholder.copy(alpha = alpha))
    )
}

/** 瀑布流骨架屏：比一个转圈更能降低"等待感" */
@Composable
fun FeedSkeleton(modifier: Modifier = Modifier, rows: Int = 3) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = Space.m),
        verticalArrangement = Arrangement.spacedBy(Space.m)
    ) {
        repeat(rows) { row ->
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Space.m)
            ) {
                repeat(2) { col ->
                    val h = if ((row + col) % 2 == 0) 230.dp else 285.dp
                    Column(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(Radius.l))
                            .background(AppColor.surface)
                    ) {
                        SkeletonBlock(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(h),
                            corner = Radius.l
                        )
                        Column(Modifier.padding(Space.m)) {
                            SkeletonBlock(Modifier.fillMaxWidth().height(13.dp))
                            Spacer(Modifier.height(Space.s))
                            SkeletonBlock(Modifier.fillMaxWidth(0.6f).height(11.dp))
                        }
                    }
                }
            }
        }
    }
}

/** 统一的紧凑按钮（替代散落各处的 clickable Box） */
@Composable
fun CompactButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
    icon: ImageVector? = null
) {
    val bg = when {
        !enabled -> AppColor.surface
        primary -> AppColor.accentSoft
        else -> AppColor.surfaceRaised
    }
    val fg = when {
        !enabled -> AppColor.textDisabled
        primary -> AppColor.accent
        else -> AppColor.textSecondary
    }
    val stroke = if (primary && enabled) {
        AppColor.accent.copy(alpha = 0.45f)
    } else {
        AppColor.stroke
    }

    Row(
        modifier = modifier
            .height(38.dp)
            .clip(RoundedCornerShape(Radius.m))
            .background(bg)
            .border(0.8.dp, stroke, RoundedCornerShape(Radius.m))
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = Space.l),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (icon != null) {
            androidx.compose.material3.Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(15.dp)
            )
            Spacer(Modifier.size(Space.xs + 2.dp))
        }
        Text(
            text = text,
            color = fg,
            fontSize = FontSize.label,
            fontWeight = FontWeight.Medium
        )
    }
}

/** 分区标题：列表里的小节名 */
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, trailing: String = "") {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = Space.xs, vertical = Space.s),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = text,
            color = AppColor.textSecondary,
            fontSize = FontSize.label,
            fontWeight = FontWeight.Medium,
            letterSpacing = 1.5.sp
        )
        if (trailing.isNotBlank()) {
            Spacer(Modifier.weight(1f))
            Text(text = trailing, color = AppColor.textMuted, fontSize = FontSize.caption)
        }
    }
}