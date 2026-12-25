package com.example.mpfor200.agent

import com.example.mpfor200.imaging.ImageQuality
import com.example.mpfor200.ui.theme.AppColor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mpfor200.ui.effects.MosaicImage
import java.io.File

/**
 * Agent 时间线 —— 答辩现场的"杀手镜头"。
 *
 * 它把 Agent 的每一步摊开给用户看：做了什么、为什么这么做、花了多久、
 * 指标变化多少。既解决了"用户不信任黑盒"的问题，也让"可解释的智能 Agent"
 * 这句话有了实物。
 *
 * 配色沿用 App 的黑色极简体系。
 */

private val AgentBg: Color @Composable get() = AppColor.backgroundElevated
private val AgentCard: Color @Composable get() = AppColor.surfaceRaised
private val AgentStroke: Color @Composable get() = AppColor.stroke
private val AgentText: Color @Composable get() = AppColor.textPrimary
private val AgentSub: Color @Composable get() = AppColor.textSecondary
private val AgentMuted: Color @Composable get() = AppColor.textMuted
private val AgentAccent: Color @Composable get() = AppColor.accent
private val AgentOk: Color @Composable get() = AppColor.success
private val AgentFail: Color @Composable get() = AppColor.danger
@Composable
fun AgentTimeline(
    run: AgentRun,
    modifier: Modifier = Modifier,
    onCancel: () -> Unit = {},
    onConfirmPublish: () -> Unit = {},
    onRegenerateCaption: () -> Unit = {},
    onRetry: () -> Unit = {},
    onRollback: () -> Unit = {},
    onResume: () -> Unit = {},
    onSaveRecipe: () -> Unit = {},
    onDismiss: () -> Unit = {}
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(AgentBg)
            .border(0.8.dp, AgentStroke, RoundedCornerShape(20.dp))
    ) {
        // 内容区自己滚动，动作区钉在卡片底部。
        // 之前整块面板都套在 verticalScroll 里：一旦失败、步骤一多，
        // 「从断点继续 / 重新执行」就被挤到屏幕外，用户会以为根本没有这个按钮。
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 14.dp)
        ) {
            AgentHeader(run, onCancel = onCancel)

            Spacer(Modifier.height(12.dp))

            run.steps.forEachIndexed { index, step ->
                AgentStepRow(step = step, isLast = index == run.steps.lastIndex)
            }

            if (run.status == AgentStatus.RUNNING && run.steps.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                val progress by animateFloatAsState(
                    targetValue = run.steps.count { it.status == StepStatus.OK || it.status == StepStatus.SKIPPED }
                        .toFloat() / run.steps.size.coerceAtLeast(1),
                    animationSpec = tween(320),
                    label = "agent_progress"
                )
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .clip(CircleShape)
                        .background(AppColor.surfaceSunken)
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(progress)
                            .height(2.dp)
                            .background(AgentAccent)
                    )
                }
            }

            // 处理前后对比
            AnimatedVisibility(visible = run.delta != null) {
                Column {
                    Spacer(Modifier.height(14.dp))
                    BeforeAfter(run)
                    run.delta?.let { d ->
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = d.summary(),
                            color = AgentSub,
                            fontSize = 11.sp,
                            lineHeight = 17.sp
                        )
                    }
                    // 评价口径：保真类看 PSNR/SSIM，调色类看质量分与噪声/清晰度走向
                    run.verdict?.let { verdict ->
                        Spacer(Modifier.height(8.dp))
                        VerdictRow(verdict)
                    }
                }
            }

            // 文案
            AnimatedVisibility(visible = run.caption.isNotBlank()) {
                Column {
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("文案", color = AgentMuted, fontSize = 10.sp)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "换一个",
                            color = AgentAccent,
                            fontSize = 10.sp,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { onRegenerateCaption() }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "「${run.caption}」",
                        color = AgentText,
                        fontSize = 14.sp,
                        lineHeight = 21.sp
                    )
                }
            }
        }

        // 动作区不参与滚动：任何状态下都在屏幕内
        Column(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 14.dp)
        ) {
            AgentActions(
                run = run,
                onCancel = onCancel,
                onConfirmPublish = onConfirmPublish,
                onRetry = onRetry,
                onRollback = onRollback,
                onResume = onResume,
                onSaveRecipe = onSaveRecipe,
                onDismiss = onDismiss
            )
        }
    }
}

@Composable
private fun AgentHeader(run: AgentRun, onCancel: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (run.isBusy) {
            CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                color = AgentAccent,
                strokeWidth = 1.6.dp
            )
        } else {
            Box(
                Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(
                        when (run.status) {
                            AgentStatus.DONE -> AgentOk
                            AgentStatus.FAILED -> AgentFail
                            else -> AgentAccent
                        }
                    )
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = when (run.status) {
                    AgentStatus.IDLE -> "AI 智能处理"
                    AgentStatus.RUNNING -> "AI 正在处理"
                    AgentStatus.AWAITING_CONFIRM -> "处理完成，待你确认"
                    AgentStatus.PUBLISHING -> "正在发布"
                    AgentStatus.DONE -> "已发布"
                    AgentStatus.FAILED -> "处理失败"
                    AgentStatus.CANCELLED -> "已取消"
                },
                color = AgentText,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = run.summary,
                color = AgentMuted,
                fontSize = 11.sp
            )
        }
        if (run.isBusy) {
            Text(
                text = "取消",
                color = AgentSub,
                fontSize = 11.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(AppColor.surfaceSunken)
                    .clickable { onCancel() }
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            )
        }
    }
}

@Composable
private fun AgentStepRow(step: AgentStepResult, isLast: Boolean) {
    val dotColor = when (step.status) {
        StepStatus.OK -> AgentOk
        StepStatus.RUNNING -> AgentAccent
        StepStatus.FAILED -> AgentFail
        StepStatus.SKIPPED -> AgentMuted
        StepStatus.PENDING -> AppColor.textDisabled
    }

    Row(modifier = Modifier.fillMaxWidth()) {
        // 左侧时间轴
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.width(18.dp)
        ) {
            Spacer(Modifier.height(5.dp))
            Box(
                Modifier
                    .size(if (step.status == StepStatus.RUNNING) 8.dp else 6.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            if (!isLast) {
                Box(
                    Modifier
                        .width(1.dp)
                        .height(if (step.detail.isBlank()) 18.dp else 34.dp)
                        .background(AgentStroke)
                )
            }
        }

        Column(
            Modifier
                .weight(1f)
                .padding(start = 6.dp, bottom = 10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = step.title,
                    color = if (step.status == StepStatus.SKIPPED) AgentMuted else AgentText,
                    fontSize = 12.5.sp,
                    fontWeight = if (step.status == StepStatus.RUNNING) FontWeight.Medium else FontWeight.Normal
                )
                Spacer(Modifier.weight(1f))
                if (step.durationText.isNotBlank()) {
                    Text(text = step.durationText, color = AgentMuted, fontSize = 10.sp)
                }
            }
            if (step.reason.isNotBlank() && step.status != StepStatus.PENDING) {
                Text(
                    text = step.reason,
                    color = AgentMuted,
                    fontSize = 10.sp,
                    lineHeight = 15.sp,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
            if (step.detail.isNotBlank()) {
                Text(
                    text = step.detail,
                    color = if (step.status == StepStatus.FAILED) AgentFail else AgentSub,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
    }
}

@Composable
private fun BeforeAfter(run: AgentRun) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        CompareTile(
            label = "原图",
            filePath = run.sourcePath,
            modifier = Modifier.weight(1f)
        )
        CompareTile(
            label = "${run.width}×${run.height}",
            filePath = run.outputPath,
            modifier = Modifier.weight(1f),
            highlight = true
        )
    }
}

@Composable
private fun CompareTile(
    label: String,
    filePath: String?,
    modifier: Modifier = Modifier,
    highlight: Boolean = false
) {
    Column(modifier) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(96.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(AppColor.placeholder)
                .border(
                    width = if (highlight) 1.dp else 0.5.dp,
                    color = if (highlight) AgentAccent.copy(alpha = 0.5f) else AgentStroke,
                    shape = RoundedCornerShape(10.dp)
                )
        ) {
            if (!filePath.isNullOrBlank()) {
                MosaicImage(
                    model = File(filePath),
                    contentDescription = label,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().height(96.dp)
                )
            } else {
                Text(
                    text = "处理中",
                    color = AgentMuted,
                    fontSize = 10.sp,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(text = label, color = AgentMuted, fontSize = 9.5.sp)
    }
}

@Composable
private fun VerdictRow(verdict: ImageQuality.Verdict) {
    val tone = if (verdict.passed) AgentOk else AgentFail
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(tone.copy(alpha = 0.10f))
            .border(0.8.dp, tone.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = if (verdict.passed) "✓" else "⚠",
            color = tone,
            fontSize = 12.sp
        )
        Spacer(Modifier.width(8.dp))
        Column {
            Text(
                text = "${verdict.mode.label} · ${verdict.title}",
                color = tone,
                fontSize = 11.sp,
                lineHeight = 16.sp
            )
            Text(
                text = verdict.detail,
                color = AgentSub,
                fontSize = 10.sp,
                lineHeight = 15.sp
            )
        }
    }
}

@Composable
private fun AgentActions(
    run: AgentRun,
    onCancel: () -> Unit,
    onConfirmPublish: () -> Unit,
    onRetry: () -> Unit,
    onRollback: () -> Unit,
    onResume: () -> Unit,
    onSaveRecipe: () -> Unit,
    onDismiss: () -> Unit
) {
    val canRollback = run.rolledBackTo < 0 && run.steps.count { it.status == StepStatus.OK } > 3
    Column {
        if (run.status == AgentStatus.AWAITING_CONFIRM && canRollback) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                MiniAction("回滚一步", onRollback)
                MiniAction("存为配方", onSaveRecipe)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when (run.status) {
                AgentStatus.AWAITING_CONFIRM -> {
                    ActionButton(
                        text = if (run.postId != null) "已发布" else "就这么发",
                        primary = true,
                        enabled = run.postId == null,
                        modifier = Modifier.weight(1f),
                        onClick = onConfirmPublish
                    )
                    ActionButton(
                        text = "再调调",
                        primary = false,
                        modifier = Modifier.weight(1f),
                        onClick = onDismiss
                    )
                }

                AgentStatus.FAILED -> {
                    // 有断点：既可以从失败那一步接着跑，也可以整条重来
                    if (run.checkpointPath != null) {
                        ActionButton(
                            text = "从断点继续",
                            primary = true,
                            modifier = Modifier.weight(1f),
                            onClick = onResume
                        )
                        ActionButton(
                            text = "重新执行",
                            primary = false,
                            modifier = Modifier.weight(1f),
                            onClick = onRetry
                        )
                        ActionButton(
                            text = "放弃",
                            primary = false,
                            modifier = Modifier.weight(1f),
                            onClick = onDismiss
                        )
                    } else {
                        ActionButton(
                            text = "重新执行",
                            primary = true,
                            modifier = Modifier.weight(1f),
                            onClick = onRetry
                        )
                        ActionButton(
                            text = "放弃",
                            primary = false,
                            modifier = Modifier.weight(1f),
                            onClick = onDismiss
                        )
                    }
                }

                AgentStatus.CANCELLED -> {
                    if (run.checkpointPath != null) {
                        ActionButton(
                            text = "从断点继续",
                            primary = true,
                            modifier = Modifier.weight(1f),
                            onClick = onResume
                        )
                        ActionButton(
                            text = "重新执行",
                            primary = false,
                            modifier = Modifier.weight(1f),
                            onClick = onRetry
                        )
                        ActionButton(
                            text = "关闭",
                            primary = false,
                            modifier = Modifier.weight(1f),
                            onClick = onDismiss
                        )
                    } else {
                        ActionButton(
                            text = "重新执行",
                            primary = true,
                            modifier = Modifier.weight(1f),
                            onClick = onRetry
                        )
                        ActionButton(
                            text = "关闭",
                            primary = false,
                            modifier = Modifier.weight(1f),
                            onClick = onDismiss
                        )
                    }
                }

                AgentStatus.DONE -> {
                    ActionButton(
                        text = "完成",
                        primary = true,
                        modifier = Modifier.weight(1f),
                        onClick = onDismiss
                    )
                }

                AgentStatus.RUNNING, AgentStatus.PUBLISHING -> {
                    ActionButton(
                        text = "取消处理",
                        primary = false,
                        modifier = Modifier.weight(1f),
                        onClick = onCancel
                    )
                }

                else -> {
                    ActionButton(
                        text = "关闭",
                        primary = false,
                        modifier = Modifier.weight(1f),
                        onClick = onDismiss
                    )
                }
            }
        }
    }
}

/** 时间线里的小号文字动作（回滚 / 存配方） */
@Composable
private fun MiniAction(text: String, onClick: () -> Unit) {
    Text(
        text = text,
        color = AgentAccent,
        fontSize = 10.5.sp,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 4.dp)
    )
}

@Composable
private fun ActionButton(
    text: String,
    primary: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .height(38.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(
                when {
                    !enabled -> AppColor.surface
                    primary -> AgentAccent.copy(alpha = 0.16f)
                    else -> AppColor.surfaceRaised
                }
            )
            .border(
                width = 0.8.dp,
                color = if (primary && enabled) AgentAccent.copy(alpha = 0.45f) else AgentStroke,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = when {
                !enabled -> AgentMuted
                primary -> AgentAccent
                else -> AgentSub
            },
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium
        )
    }
}
