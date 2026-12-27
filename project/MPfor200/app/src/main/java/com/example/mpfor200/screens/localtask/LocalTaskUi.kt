package com.example.mpfor200.screens.localtask

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mpfor200.agent.task.AndroidLocalTaskStoreProvider
import com.example.mpfor200.agent.task.PhotoTaskRecord
import com.example.mpfor200.agent.task.LocalTaskResume
import com.example.mpfor200.agent.task.LocalTaskResumeState
import com.example.mpfor200.agent.task.TaskScope
import com.example.mpfor200.agent.task.TaskPhase
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.Radius
import com.example.mpfor200.ui.theme.Space
import java.io.File

/** Construct and invoke only from Dispatchers.IO. */
internal fun localTaskUiGateway(context: Context) = LocalTaskUiGateway(
    LocalTaskUiIndex(File(context.noBackupFilesDir, "photo_tasks/v1"))
) { AndroidLocalTaskStoreProvider.get(context) }

private val goals = mapOf(
    "portrait_at_night" to "夜间人像",
    "motion_trails_at_night" to "夜间运动轨迹",
    "static_low_light" to "静态低光",
    "backlit_portrait" to "逆光人像",
    "general_photo" to "通用摄影"
)
private val priorities = mapOf(
    "face_sharpness" to "面部清晰",
    "preserve_warmth" to "保留暖色",
    "reduce_noise" to "减少噪点",
    "preserve_motion_trails" to "保留运动轨迹",
    "protect_highlights" to "保护高光",
    "preserve_colors" to "保持原始色彩"
)
private val protections = mapOf(
    "sign_text" to "招牌文字",
    "person_face" to "人物面部",
    "static_background" to "静态背景",
    "original_geometry" to "原始几何结构"
)
private val tools = mapOf(
    "analyze" to "本机分析",
    "auto_exposure" to "曝光",
    "auto_white_balance" to "白平衡",
    "denoise" to "降噪",
    "clahe" to "局部对比度",
    "sharpen" to "锐化",
    "apply_filter" to "滤镜",
    "auto_filter_local" to "本机滤镜建议",
    "save_gallery" to "保存相册"
)

private fun phaseLabel(record: PhotoTaskRecord) = when (LocalTaskResume.classify(record)) {
    is LocalTaskResumeState.Draft -> "草稿 · 待确认"
    is LocalTaskResumeState.Ready -> "已确认 · 待执行"
    is LocalTaskResumeState.Interrupted -> "处理记录未结束"
    is LocalTaskResumeState.Review -> "等待审阅"
    is LocalTaskResumeState.SaveRecovery -> "保存结果待核验"
    is LocalTaskResumeState.SavedHistory -> "保存历史"
    is LocalTaskResumeState.Cancelled -> "已取消"
}

@Composable
private fun LocalSection(title: String, value: String) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, color = AppColor.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        Text(value, color = AppColor.textPrimary, fontSize = 15.sp, lineHeight = 21.sp)
    }
}

@Composable
private fun LocalPolicyNotice() {
    Text(
        "本机任务范围：处理、文字和图片不走联网、云精修或发布；普通应用其他页面的联网不受此模式影响。先前普通联网会话的传输不会因此撤回。",
        color = AppColor.textPrimary, fontSize = 14.sp, lineHeight = 21.sp
    )
    Text(
        "只要求保存到手机并不等于禁止联网；此版只支持全程本机方案，必须确认任务卡中的限制。",
        color = AppColor.textSecondary, fontSize = 13.sp, lineHeight = 19.sp
    )
}

@Composable
internal fun LocalTaskRecordSummary(record: PhotoTaskRecord, showHistory: Boolean) {
    val task = record.task
    Column(verticalArrangement = Arrangement.spacedBy(Space.m)) {
        Text(
            phaseLabel(record) + "  ·  修订 " + task.revision,
            color = AppColor.textPrimary, fontSize = 12.sp,
            modifier = Modifier
                .background(AppColor.accentSoft, RoundedCornerShape(Radius.pill))
                .padding(horizontal = Space.m, vertical = 6.dp)
        )
        LocalSection("拍摄目标", goals[task.goal] ?: "未识别")
        LocalSection("优先目标", task.priorities.mapNotNull(priorities::get).joinToString(" · ").ifBlank { "无" })
        LocalSection("保护内容", task.protect.mapNotNull(protections::get).joinToString(" · ").ifBlank { "未指定" })
        LocalSection("任务网络限制", "禁止联网、禁止外发、禁止云端生成式编辑")
        LocalSection("输出目标", "本机相册；不发布")
        LocalSection("允许的本机处理", task.allowedTools.mapNotNull(tools::get).joinToString(" · ").ifBlank { "无" })
        if (showHistory) {
            val history = record.history.forTaskDisplay()
            if (history.isNotEmpty()) {
                LocalSection("本机描述记录（最近 3 条）", history.takeLast(3).joinToString("\n"))
            }
        }
    }
}

@Composable
internal fun LocalTaskWorkspacePanel(
    state: LocalTaskWorkspaceState,
    busy: Boolean,
    pendingInput: Boolean,
    reviewRequired: Boolean,
    onRetry: () -> Unit,
    onReview: () -> Unit,
    onEdit: () -> Unit,
    onDiscardPending: () -> Unit,
    onConfirm: () -> Unit,
    onOpenState: () -> Unit,
    onExit: () -> Unit
) {
    val local = state as? LocalTaskWorkspaceState.Local
    val record = local?.record
    Column(
        Modifier.fillMaxWidth()
            .background(AppColor.backgroundElevated, RoundedCornerShape(Radius.l))
            .border(1.dp, AppColor.stroke, RoundedCornerShape(Radius.l))
            .padding(Space.l),
        verticalArrangement = Arrangement.spacedBy(Space.m)
    ) {
        Text("本机拍摄任务", color = AppColor.textPrimary, fontSize = 23.sp,
            fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
        LocalPolicyNotice()
        Text("当前版本支持任务卡和本机待执行入口，拍摄处理与实际保存尚未接通。",
            color = AppColor.textSecondary, fontSize = 13.sp, lineHeight = 19.sp)
        if (state == LocalTaskWorkspaceState.Loading || busy) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = AppColor.accent)
                Text("正在读取本机任务…", color = AppColor.textSecondary, fontSize = 13.sp)
            }
        }
        if (local != null) {
            if (record != null) {
                LocalTaskRecordSummary(record, showHistory = true)
                if (pendingInput) Text("当前有尚未生成任务卡的描述，请先修改并核对，再继续。",
                    fontSize = 13.sp, color = AppColor.textPrimary)
                if (local.revisionReviewRequired) {
                    Text("新修订和描述已完整写入。请核对，不要重复提交；确认核对会清除这次已写入的输入。",
                        color = AppColor.textPrimary, fontSize = 14.sp, lineHeight = 20.sp)
                    OutlinedButton(
                        onClick = onReview, enabled = local.usable && !busy,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) { Text("核对已写入的修订") }
                } else if (reviewRequired) {
                    Text("继续此本机任务前，请核对目标、保存位置和限制。",
                        color = AppColor.textPrimary, fontSize = 14.sp, lineHeight = 20.sp)
                    OutlinedButton(
                        onClick = onReview, enabled = local.usable && !busy && !pendingInput,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) { Text("确认已核对本机任务卡") }
                }
                val canAct = canContinueLocalTask(local, record.phase, busy, pendingInput, reviewRequired)
                when (record.phase) {
                    TaskPhase.DRAFT -> Button(
                        onClick = onConfirm, enabled = canAct, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AppColor.accent, contentColor = AppColor.accentOn)
                    ) { Text("确认上述本机任务限制") }
                    TaskPhase.READY, TaskPhase.PROCESSING, TaskPhase.AWAITING_CONFIRM, TaskPhase.SAVED -> Button(
                        onClick = onOpenState,
                        enabled = canOpenLocalTaskState(local, busy, pendingInput, reviewRequired),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AppColor.accent, contentColor = AppColor.accentOn)
                    ) {
                        val label = when (LocalTaskResume.classify(record)) {
                            is LocalTaskResumeState.Ready -> "查看本机执行入口"
                            is LocalTaskResumeState.Interrupted -> "查看未完成处理"
                            is LocalTaskResumeState.Review -> "查看待审阅记录"
                            is LocalTaskResumeState.SaveRecovery -> "查看待核验保存记录"
                            is LocalTaskResumeState.SavedHistory -> "查看保存历史"
                            else -> "查看本机状态"
                        }
                        Text(label)
                    }
                    TaskPhase.CANCELLED -> Text("任务已取消，不能进入执行状态。", color = AppColor.textSecondary, fontSize = 13.sp)
                }
                if (record.phase in setOf(TaskPhase.DRAFT, TaskPhase.READY, TaskPhase.AWAITING_CONFIRM) &&
                    record.approval?.claimed != true
                ) OutlinedButton(onClick = onEdit, enabled = local.usable && !busy &&
                    local.pendingRevision == null && !local.revisionReviewRequired,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("编辑任务描述并重新确认") }
            } else if (local.usable) {
                Text("请描述要拍摄的内容、目标与需要保护的细节，例如夜间人像、保留暖色、禁止上传。",
                    color = AppColor.textSecondary, fontSize = 14.sp, lineHeight = 21.sp)
            }
            local.message?.let {
                Text(it, color = AppColor.textPrimary, fontSize = 14.sp, lineHeight = 20.sp,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
            if (pendingInput && local.pendingRevision == null && !local.revisionReviewRequired) TextButton(
                onClick = onDiscardPending, enabled = !busy,
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("放弃未提交的描述", color = AppColor.textSecondary) }
            if (!local.usable) OutlinedButton(onClick = onRetry, enabled = !busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("重新读取本机任务") }
            TextButton(onClick = onExit, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("退出本机模式（保留本机记录）", color = AppColor.textSecondary)
            }
        }
    }
}

@Composable
internal fun LocalTaskInputDock(
    modifier: Modifier = Modifier,
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    editing: Boolean,
    onSend: () -> Unit
) {
    Column(
        modifier.fillMaxWidth()
            .background(AppColor.backgroundElevated, RoundedCornerShape(topStart = Radius.l, topEnd = Radius.l))
            .navigationBarsPadding().imePadding()
            .padding(horizontal = Space.l, vertical = Space.m),
        verticalArrangement = Arrangement.spacedBy(Space.s)
    ) {
        Text("本机文字输入 · 不启用联网语音与云端处理", fontSize = 12.sp, color = AppColor.textSecondary)
        OutlinedTextField(
            value = value, onValueChange = { if (it.length <= 2000) onValueChange(it) },
            enabled = enabled, modifier = Modifier.fillMaxWidth(),
            label = { Text("拍摄目标与限制") },
            minLines = 2, maxLines = 4
        )
        Button(
            onClick = onSend, enabled = enabled && value.isNotBlank(),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            colors = ButtonDefaults.buttonColors(containerColor = AppColor.accent, contentColor = AppColor.accentOn)
        ) { Text(if (editing) "生成修订草稿" else "生成本机任务卡") }
    }
}

/** A-stage status only; never constructs CameraScreen, requests permissions, decodes or saves an image. */
@Composable
internal fun LocalTaskCameraPlaceholder(
    entry: LocalCameraEntry,
    busy: Boolean,
    notice: String?,
    onReload: (() -> Unit)?,
    onInterrupt: (TaskScope) -> Unit,
    onReturn: () -> Unit
) {
    var interruptRequest by remember { mutableStateOf<TaskScope?>(null) }
    BackHandler(onBack = onReturn)
    Column(
        Modifier.fillMaxSize().background(AppColor.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState()).padding(Space.l),
        verticalArrangement = Arrangement.spacedBy(Space.l)
    ) {
        Text("本机任务状态", color = AppColor.textPrimary, fontSize = 24.sp,
            fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
        if (busy) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = AppColor.accent)
                Text("正在读取或更新本机记录。", color = AppColor.textSecondary, fontSize = 13.sp)
            }
            Text("离开不会取消已明确确认的记录更新；不会自动拍摄、处理或保存。",
                color = AppColor.textSecondary, fontSize = 13.sp)
        }
        notice?.let {
            Text(it, color = AppColor.textPrimary, fontSize = 14.sp, lineHeight = 20.sp,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
        when (entry) {
            LocalCameraEntry.Loading -> Text("正在校验本机任务", color = AppColor.textSecondary)
            is LocalCameraEntry.Ready -> {
                LocalTaskRecordSummary(entry.record, showHistory = false)
                Text("任务已确认，本机执行功能尚未接入。这里只查看占位状态，不启动相机、不申请权限、不进行处理或联网。",
                    color = AppColor.textPrimary, fontSize = 15.sp, lineHeight = 23.sp)
            }
            is LocalCameraEntry.Resume -> {
                val state = entry.state
                LocalTaskRecordSummary(state.record, showHistory = false)
                val description = when (state) {
                    is LocalTaskResumeState.Interrupted ->
                        "上次的本机处理记录尚未结束。可以明确中断该记录，旧操作标识将失效。不会重新拍摄、处理或保存。" +
                            if (state.hasArtifactMetadata) " 当前选中版本有已记录的文件元数据；尚未读取实际文件。" else
                                " 当前没有选中版本的文件元数据可供核验。"
                    is LocalTaskResumeState.Review ->
                        (if (state.hasArtifactMetadata) "存在选中版本的文件元数据，尚未核验图像文件。" else
                            "尚无选中版本的文件元数据可供核验。") +
                            if (state.hasUnclaimedApproval) " 上次保存确认尚未执行，后续必须重新人工核对；本页不会保存。"
                            else " 本页仅审阅记录，不能处理或保存图像。"
                    is LocalTaskResumeState.SaveRecovery ->
                        "上次保存结果尚未核验。" +
                            (if (state.hasArtifactMetadata) " 有选中版本的文件元数据，尚未核验图像。" else " 无选中版本文件元数据可核验。") +
                            (if (state.hasKnownTarget) " 已有保存目标记录，但不代表实际文件存在或可读。" else " 未记录可核验的保存目标。") +
                            " 仅保留记录，暂不支持重试、取消或对账；不会自动保存。"
                    is LocalTaskResumeState.SavedHistory ->
                        if (state.hasGalleryReceipt) "有历史相册保存回执，不能代表当前文件仍存在或可打开。本页不会读取或再次写入相册。"
                        else "该任务有已结束的保存记录，但无当前版本的相册回执可核验。本页不会再次保存。"
                    else -> "当前状态不可执行。请返回任务卡核对。"
                }
                Text(description, color = AppColor.textPrimary, fontSize = 15.sp, lineHeight = 23.sp,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                if (state is LocalTaskResumeState.Interrupted) {
                    OutlinedButton(
                        enabled = canInterruptLocalEntry(entry, state.record.scope, busy),
                        onClick = { interruptRequest = state.record.scope },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) { Text("中断未完成处理记录") }
                }
            }
            is LocalCameraEntry.Rejected -> Text(entry.message, color = AppColor.textPrimary, fontSize = 15.sp,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            LocalCameraEntry.Legacy -> Text("无法从本机任务入口进入普通相机", color = AppColor.textPrimary)
        }
        if (onReload != null && entry != LocalCameraEntry.Loading && entry != LocalCameraEntry.Legacy) {
            OutlinedButton(onClick = onReload, enabled = !busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("重新读取本机记录") }
        }
        Button(onClick = onReturn, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            colors = ButtonDefaults.buttonColors(containerColor = AppColor.accent, contentColor = AppColor.accentOn)) {
            Text("返回任务卡")
        }
    }

    interruptRequest?.let { requested ->
        AlertDialog(
            onDismissRequest = { interruptRequest = null },
            title = { Text("中断未完成的处理记录？") },
            text = { Text("只更新这次本机任务记录，并使旧操作标识失效。已有选中版本记录会保留；不会重新拍摄、处理或保存。") },
            confirmButton = {
                TextButton(
                    enabled = canInterruptLocalEntry(entry, requested, busy),
                    onClick = {
                        interruptRequest = null
                        if (canInterruptLocalEntry(entry, requested, busy)) onInterrupt(requested)
                    }
                ) { Text("确认中断") }
            },
            dismissButton = { TextButton(onClick = { interruptRequest = null }) { Text("取消") } }
        )
    }
}
