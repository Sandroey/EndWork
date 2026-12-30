package com.example.mpfor200.screens.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mpfor200.agent.photography.AgentCameraRecipe
import com.example.mpfor200.agent.photography.RecipeLighting
import com.example.mpfor200.agent.session.AgentConversationSnapshot
import com.example.mpfor200.agent.session.AgentConversationToken
import com.example.mpfor200.agent.session.AgentTimelineEvent
import com.example.mpfor200.agent.session.AgentTimelineKind
import com.example.mpfor200.agent.session.AgentTimelineStage
import com.example.mpfor200.agent.session.AgentVisibleTimelineEntry
import com.example.mpfor200.ui.theme.AppColor
import java.util.Locale

/** A single UI claim for the exact live, prepared row. Neither navigation nor a
 * captured display object can authorize execution. Invoked only on the UI thread. */
internal class WorkConfirmation(
    private val owner: AgentConversationToken,
    private val entryId: Long,
    private val kind: AgentTimelineKind
) {
    private var claimed = false
    fun claim(workSelected: Boolean, current: AgentConversationSnapshot?): Boolean {
        if (claimed || !workSelected || current == null || current.token !== owner) return false
        val latest = current.entries.lastOrNull() ?: return false
        if (latest.id != entryId || latest.kind != kind ||
            latest.events != listOf(AgentTimelineEvent.ACCEPTED,AgentTimelineEvent.PREPARED)) return false
        claimed = true
        return true
    }
}

/** Display copy only. Execution always needs the original, live page-scoped tool. */
internal data class AgentWorkPlan(
    val title: String, val answer: String, val detail: String, val button: String
) {
    companion object {
        fun theme(mode: String) = AgentWorkPlan(
            "切换到$mode",
            "可以把留白的外观切换到$mode，点击下方选项卡切到「工作」即可让我帮你一步步完成。",
            "打开设置 → 展开主题选项卡 → 选择$mode → 返回本次对话",
            "确认切换"
        )

        fun themeGuide(explanation: String? = null): AgentWorkPlan {
            val steps = "可以在留白里这样切换外观主题：\n" +
                "1. 打开底部「我的」→ 右上角「设置」\n" +
                "2. 在「外观」栏点击「主题」下拉选项卡\n" +
                "3. 选择「浅色」「深色」或「跟随系统」\n\n" +
                "也可以点击下方选项卡切到「工作」，让我一步步帮你展开主题选项。"
            val answer = if (explanation.isNullOrBlank()) steps else "$explanation\n\n$steps"
            return AgentWorkPlan(
                "展开主题选项",
                answer,
                "打开设置 → 定位「外观 · 主题」→ 展开选项并收缩提示（不会自动修改，由你选择）",
                "仅前往展开"
            )
        }

        fun camera(recipe: AgentCameraRecipe): AgentWorkPlan {
            val ev = String.format(Locale.ROOT,"%+.1f", recipe.desiredEvTenths / 10f)
            val look = "${recipe.localLookLabel} ${recipe.strengthPercent}%"
            val reason = when {
                recipe.explicitEv -> "按你的要求设置曝光补偿。"
                recipe.desiredEvTenths < 0 -> "稍微压低曝光，给亮部留出余量。"
                recipe.preferences.lighting == RecipeLighting.NIGHT -> "保留环境亮度，暗处拍摄请握稳手机。"
                else -> "由相机根据光线测光。"
            }
            return AgentWorkPlan("相机 · $look", "建议使用$look，曝光补偿 $ev EV。$reason",
                "后置 1× · 4:3 · 曝光 $ev EV\n快门、ISO、白平衡自动 · HDR 和夜景合成关闭\n" +
                    (if (recipe.approximateBrandLook) "使用本地近似影调。" else "") +
                    "按设备支持的档位调节，最后由你按快门。", "确认调节相机")
        }

        fun setting(plan: AppSettingPlan): AgentWorkPlan {
            val target = plan.target
            if (plan.isLocateOnly) {
                return AgentWorkPlan(
                    title = "定位${target.title}",
                    answer = target.manualSteps,
                    detail = "打开设置 → 定位「${target.section} · ${target.title}」→ 跑马灯收缩提示位置（不会自动修改，由你决定）",
                    button = "仅前往查看"
                )
            }
            val verb = plan.actionVerb()
            val impact = if (plan.desiredToggle == true && !target.impactNoteOn.isNullOrBlank()) {
                "\n（${target.impactNoteOn}）"
            } else ""
            return AgentWorkPlan(
                title = "$verb${target.title}",
                answer = "可以帮你$verb「${target.title}」，点击下方选项卡切到「工作」即可让我一步步完成。",
                detail = "打开设置 → 定位「${target.section} · ${target.title}」→ ${verb}开关 → 返回本次对话$impact",
                button = "确认$verb"
            )
        }

        fun shortcut(command: AppShortcut) = when {
            command == AppShortcut.MarkMenu || command.watermark != null ->
                AgentWorkPlan(
                    "定位署名水印",
                    "可以在留白里这样设置署名水印：\n" +
                        "1. 打开底部「我的」→ 右上角「设置」\n" +
                        "2. 在「拍摄与出片」栏找到「署名水印」\n" +
                        "3. 按需要点击右侧开关开启或关闭\n\n" +
                        "也可以点击下方选项卡切到「工作」，让我一步步带你定位到该开关。",
                    "打开设置 → 定位「拍摄与出片 · 署名水印」→ 跑马灯收缩提示开关位置（不会自动修改，由你决定）",
                    "仅前往查看"
                )
            command == AppShortcut.ThemeMenu -> themeGuide()
            else -> AgentWorkPlan(
                command.title,
                "入口在${command.path}，也可以点击下方选项卡切到「工作」由我带你前往。",
                "打开${command.path}（不会自动修改）",
                "前往查看"
            )
        }
    }
}

/** A receipt may describe a result in chat, but never reconstruct a clickable proposal. */
internal fun AgentVisibleTimelineEntry.chatReceipt(): String? {
    if (kind == AgentTimelineKind.ACKNOWLEDGEMENT || assistantText != null) return null
    val last = steps.lastOrNull() ?: return null
    return when {
        stage == AgentTimelineStage.CANCELLED -> "已停止。"
        last.event == AgentTimelineEvent.THEME_DARK_APPLIED -> "已切换到深色模式。"
        last.event == AgentTimelineEvent.THEME_LIGHT_APPLIED -> "已切换到浅色模式。"
        last.event == AgentTimelineEvent.THEME_SYSTEM_APPLIED -> "主题已跟随系统。"
        last.event == AgentTimelineEvent.LOCAL_EXPLANATION -> null
        last.event == AgentTimelineEvent.HANDOFF_REQUESTED && kind == AgentTimelineKind.APP_NAVIGATION -> null
        last.event == AgentTimelineEvent.PREPARED -> null
        stage == AgentTimelineStage.ACCEPTED || stage == AgentTimelineStage.ATTEMPT_STARTED -> null
        else -> last.text
    }
}

@Composable
internal fun AgentWorkHint(title: String, onOpen: () -> Unit, onDismiss: () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(shape)
        .background(AppColor.backgroundElevated).border(1.dp, AppColor.stroke, shape)
        .testTag("agentWorkHint"), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clickable(onClick = onOpen).padding(start = 15.dp, end = 4.dp)
            .heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.AutoAwesome,null,Modifier.size(17.dp),tint = AppColor.accent)
            Column(Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 6.dp)) {
                Text(title, fontWeight = FontWeight.Medium, color = AppColor.textPrimary, fontSize = 14.sp)
                Text("在「工作」中查看并确认", fontSize = 12.sp, color = AppColor.textSecondary)
            }
            Icon(Icons.AutoMirrored.Rounded.ArrowForward, "查看工作", Modifier.size(18.dp), tint = AppColor.accent)
        }
        IconButton(onClick = onDismiss) {
            Icon(Icons.Rounded.Close, "关闭建议", Modifier.size(18.dp), tint = AppColor.textSecondary)
        }
    }
}

@Composable
internal fun AgentWorkPanel(plan: AgentWorkPlan, running: Boolean, anchor: Modifier,
    onConfirm: () -> Unit, onCancel: () -> Unit) {
    Surface(Modifier.fillMaxWidth().padding(bottom = 8.dp).testTag("agentWorkPanel"),
        color = AppColor.backgroundElevated, shape = RoundedCornerShape(24.dp)) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Column(Modifier.heightIn(max = 148.dp).verticalScroll(rememberScrollState())) {
                Text(plan.title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = AppColor.textPrimary)
                Spacer(Modifier.height(6.dp))
                Text(plan.detail, fontSize = 13.sp, lineHeight = 20.sp, color = AppColor.textSecondary)
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
                TextButton(onClick = onCancel) { Text(if (running) "停止" else "取消",color = AppColor.textSecondary) }
                Button(onClick = onConfirm,enabled = !running,
                    modifier = Modifier.widthIn(min = 112.dp).then(anchor).testTag("agentWorkConfirm"),
                    colors = ButtonDefaults.buttonColors(containerColor = AppColor.textPrimary,
                        contentColor = AppColor.background)) {
                    Text(if (running) "正在打开…" else plan.button)
                }
            }
        }
    }
}
