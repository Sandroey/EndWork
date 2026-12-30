package com.example.mpfor200.agent.session

import java.util.Collections

/** Display data only. No action payload, route authority, source or consent can be restored. */
internal class AgentVisibleTimelineStep internal constructor(
    val event: AgentTimelineEvent, val text: String
) {
    override fun toString() = "AgentVisibleTimelineStep(redacted)"
}

internal class AgentVisibleTimelineEntry internal constructor(
    val id: Long, val kind: AgentTimelineKind, val stage: AgentTimelineStage,
    val userMessageId: Long?, val userText: String?, val assistantMessageId: Long?,
    val assistantText: String?, steps: List<AgentVisibleTimelineStep>,
    val quote: AgentMessageQuote? = null
) {
    val steps: List<AgentVisibleTimelineStep> = Collections.unmodifiableList(steps.toList())
    override fun toString() = "AgentVisibleTimelineEntry(redacted)"
}

/** Intentionally different from a visible timeline item. An actual ordinary transport
 * may use only this projection after its own live page/privacy/admission checks. */
internal class AgentOrdinaryModelMessage internal constructor(
    val role: AgentSessionMessageRole, val text: String
) {
    override fun toString() = "AgentOrdinaryModelMessage(redacted)"
}

internal object MainAgentPresentation {
    /** Immutable read-only history. The caller rechecks the actual surface/notice and drops old
     * snapshots on change; current live buttons/previews belong only to the actual page. */
    fun visibleEntries(snapshot: AgentConversationSnapshot): List<AgentVisibleTimelineEntry> =
        Collections.unmodifiableList(snapshot.entries.map(::visibleEntry))

    internal fun visibleEntry(entry: AgentTimelineEntry): AgentVisibleTimelineEntry {
        val user = entry.messages.singleOrNull { it.role == AgentSessionMessageRole.USER }
        val assistant = entry.messages.singleOrNull { it.role == AgentSessionMessageRole.ASSISTANT }
        // A quote only decorates its actual accepted ordinary user row. It does not
        // become a third message, a tool result, or a selectable historical payload.
        val quote = entry.quote?.takeIf {
            entry.kind == AgentTimelineKind.ORDINARY &&
                entry.events.firstOrNull() == AgentTimelineEvent.ACCEPTED &&
                user != null && user.origin == AgentSessionMessageOrigin.ORDINARY && user.id == entry.id &&
                it.sourceEntryId > 0L && it.sourceMessageId > 0L && validQuoteText(it.text)
        }
        return AgentVisibleTimelineEntry(entry.id,entry.kind,entry.stage,user?.id,user?.text,
            assistant?.id,assistant?.text,entry.events.map { AgentVisibleTimelineStep(it,label(it)) },quote)
    }

    /** Accept only the exact full displayed text of one canonical completed plain
     * ordinary user/assistant message. Partial animation, truncation, status rows,
     * selected/protected content, tool output and visible-only explanations are excluded. */
    fun selectQuote(snapshot: AgentConversationSnapshot, entryId: Long, messageId: Long,
        role: AgentSessionMessageRole, displayedText: String): AgentQuoteSelection? {
        if (entryId <= 0L || messageId <= 0L || !validQuoteText(displayedText)) return null
        val entry = snapshot.entries.singleOrNull { it.id == entryId } ?: return null
        if (entry.kind != AgentTimelineKind.ORDINARY ||
            entry.events != listOf(AgentTimelineEvent.ACCEPTED,AgentTimelineEvent.ORDINARY_ATTEMPT_STARTED,
                AgentTimelineEvent.ORDINARY_COMPLETED) || entry.messages.size != 2 ||
            entry.messages.any { it.origin != AgentSessionMessageOrigin.ORDINARY } ||
            entry.messages[0].role != AgentSessionMessageRole.USER ||
            entry.messages[1].role != AgentSessionMessageRole.ASSISTANT ||
            entry.messages[0].id != entry.id || entry.messages[1].id <= entry.messages[0].id)
            return null
        val message = entry.messages.singleOrNull { it.id == messageId && it.role == role } ?: return null
        if (message.text != displayedText || snapshot.messages.count { it.id == messageId } != 1) return null
        return AgentQuoteSelection(snapshot.token,AgentMessageQuote(entry.id,message.id,message.role,message.text))
    }

    fun quoteCurrent(snapshot: AgentConversationSnapshot, selection: AgentQuoteSelection): Boolean {
        if (snapshot.token !== selection.token) return false
        val quote = selection.quote
        return selectQuote(snapshot,quote.sourceEntryId,quote.sourceMessageId,quote.role,quote.text) != null
    }

    private fun validQuoteText(text: String): Boolean {
        if (text.length > MAX_AGENT_QUOTE_CHARS || text.isBlank() || '\u0000' in text) return false
        var i = 0
        while (i < text.length) {
            val c = text[i++]
            if (c.isHighSurrogate()) {
                if (i == text.length || !text[i++].isLowSurrogate()) return false
            } else if (c.isLowSurrogate()) return false
        }
        return true
    }

    /** Only exact completed ordinary pairs from this current conversation. An accepted
     * command, failed/unknown turn, local tool receipt, protected workbench operation,
     * cold greeting or public-browse suggestion is NEVER automatically model history. */
    fun ordinaryModelHistory(snapshot: AgentConversationSnapshot): List<AgentOrdinaryModelMessage> =
        Collections.unmodifiableList(snapshot.entries.flatMap { entry ->
            if (entry.kind != AgentTimelineKind.ORDINARY ||
                entry.events != listOf(AgentTimelineEvent.ACCEPTED,AgentTimelineEvent.ORDINARY_ATTEMPT_STARTED,
                    AgentTimelineEvent.ORDINARY_COMPLETED) || entry.messages.size != 2 ||
                entry.messages.any { it.origin != AgentSessionMessageOrigin.ORDINARY } ||
                entry.messages[0].role != AgentSessionMessageRole.USER ||
                entry.messages[1].role != AgentSessionMessageRole.ASSISTANT)
                emptyList()
            else entry.messages.map { AgentOrdinaryModelMessage(it.role,it.text) }
        })

    private fun label(event: AgentTimelineEvent): String = when (event) {
        AgentTimelineEvent.ACCEPTED -> "已接受本次请求"
        AgentTimelineEvent.ORDINARY_QUEUED -> "排队等待，尚未发送"
        AgentTimelineEvent.ORDINARY_QUEUE_NOT_SENT -> "本次排队内容未发送，不会自动重放"
        AgentTimelineEvent.ORDINARY_ACKNOWLEDGED -> "已读"
        AgentTimelineEvent.ORDINARY_ATTEMPT_STARTED -> "已开始请求流程，不代表已发送"
        AgentTimelineEvent.ORDINARY_COMPLETED -> "已收到回复"
        AgentTimelineEvent.ORDINARY_VISIBLE_ONLY -> "本次说明或工具回复保留显示，不自动进入普通模型上下文"
        AgentTimelineEvent.ORDINARY_FAILED -> "请求未完成，不会自动重试"
        AgentTimelineEvent.CANCELLED_BEFORE_ATTEMPT -> "已停止，未开始操作流程"
        AgentTimelineEvent.INTERRUPTED_POSSIBLE_SEND -> "请求已中断，可能已发送，不会自动重试"
        AgentTimelineEvent.LOCAL_ACTION_STARTED -> "已开始本机操作流程"
        AgentTimelineEvent.PREPARED -> "方案已准备，尚未执行"
        AgentTimelineEvent.HANDOFF_REQUESTED -> "已请求打开目标页，尚未核实目标操作结果"
        AgentTimelineEvent.HANDOFF_FAILED -> "未能打开目标页，不会自动重试"
        AgentTimelineEvent.CAMERA_TARGET_MOUNTED -> "已打开本次相机预设页，尚未核实设备参数"
        AgentTimelineEvent.CAMERA_BIND_ATTEMPT_STARTED -> "正在连接本机相机，核验取景规格"
        AgentTimelineEvent.CAMERA_LOOK_CONFIGURE_STARTED -> "正在准备本机预览影调，尚未核实"
        AgentTimelineEvent.CAMERA_CAPABILITIES_OBSERVED -> "已读取本次设备可用参数"
        AgentTimelineEvent.CAMERA_ADJUSTMENT_REQUIRED -> "需你确认设备支持的曝光档位，尚未应用"
        AgentTimelineEvent.CAMERA_CONTROL_RESET_STARTED -> "正在准备自动曝光和白平衡控制"
        AgentTimelineEvent.CAMERA_ZOOM_APPLY_STARTED -> "正在设置本次相机倍率，尚未核实"
        AgentTimelineEvent.CAMERA_EV_APPLY_STARTED -> "正在设置本次曝光补偿，尚未核实"
        AgentTimelineEvent.CAMERA_READBACK_WAITING -> "正在读取设备实际参数与预览回执"
        AgentTimelineEvent.CAMERA_SETTINGS_PARTIAL -> "设备参数尚未完整核验"
        AgentTimelineEvent.CAMERA_SETTINGS_VERIFIED -> "已核实本次相机参数，未自动拍摄"
        AgentTimelineEvent.CAMERA_SETTINGS_UNAVAILABLE -> "未能完整核实本次相机预设，不会自动拍摄或重试"
        AgentTimelineEvent.CAMERA_CAPTURE_ATTEMPT_STARTED -> "本次手动拍摄流程已开始"
        AgentTimelineEvent.CAMERA_CAPTURE_PROCESSING -> "本次拍摄进入本机处理"
        AgentTimelineEvent.CAMERA_CAPTURE_PREPARED -> "本机照片已准备，尚未核实保存"
        AgentTimelineEvent.CAMERA_SAVE_ATTEMPT_STARTED -> "已开始本机保存，尚未取得保存回执"
        AgentTimelineEvent.CAMERA_SAVE_VERIFIED -> "已核实本次照片保存至本机"
        AgentTimelineEvent.CAMERA_SAVE_NOT_SAVED -> "本次照片未保存，不会自动重试"
        AgentTimelineEvent.CAMERA_SAVE_UNKNOWN -> "本次照片可能已经保存，结果未确认，不会自动重试"
        AgentTimelineEvent.CAMERA_CAPTURE_FAILED -> "本次手动拍摄未完成，不会自动重试"
        AgentTimelineEvent.CAMERA_RENDER_FAILED -> "本机照片处理未完成，不会自动重试"
        AgentTimelineEvent.THEME_TARGET_MOUNTED -> "已打开外观设置，尚未修改主题"
        AgentTimelineEvent.THEME_ROW_LOCATED -> "已定位主题入口，尚未修改主题"
        AgentTimelineEvent.THEME_MENU_OPENED -> "已打开主题选项，尚未修改主题"
        AgentTimelineEvent.THEME_OPTION_READY -> "已定位可用的目标选项，尚未应用主题"
        AgentTimelineEvent.THEME_LIGHT_APPLIED -> "已核实切换到浅色模式"
        AgentTimelineEvent.THEME_DARK_APPLIED -> "已核实切换到深色模式"
        AgentTimelineEvent.THEME_SYSTEM_APPLIED -> "已核实切换到跟随系统"
        AgentTimelineEvent.THEME_LIGHT_ALREADY_SET -> "已核实当前为浅色模式，未重复设置"
        AgentTimelineEvent.THEME_DARK_ALREADY_SET -> "已核实当前为深色模式，未重复设置"
        AgentTimelineEvent.THEME_SYSTEM_ALREADY_SET -> "已核实当前为跟随系统，未重复设置"
        AgentTimelineEvent.LOCAL_NOT_APPLIED -> "本次没有应用修改"
        AgentTimelineEvent.LOCAL_OUTCOME_UNKNOWN -> "本机操作结果尚未核实，不会自动重复"
        AgentTimelineEvent.LOCAL_EXPLANATION -> "本次提供了本地说明，没有执行修改"
        AgentTimelineEvent.Q_EXECUTION_STARTED -> "用户已确认，开始本次联网操作流程，不代表已发送"
        AgentTimelineEvent.Q_TEXT_RETURNED -> "本次仅文字请求已返回回复，原指令和回复不自动进入普通对话上下文"
        AgentTimelineEvent.Q_IMAGE_RESULT_REPORTED -> "云端已返回结果状态，尚未核实查看或保存成片"
        AgentTimelineEvent.Q_UPLOAD_ACCEPTED_EDIT_UNKNOWN -> "已有上传成功证据，精修结果尚未确认，可能产生费用，不会自动重试"
        AgentTimelineEvent.Q_NOT_SENT -> "已核实本次未发送"
        AgentTimelineEvent.Q_FAILED -> "本次联网操作失败，不会自动重试"
        AgentTimelineEvent.Q_UNKNOWN_POSSIBLE_SEND -> "联网操作结果尚未确认，可能已发送或产生费用，不会自动重试"
        AgentTimelineEvent.PRIVACY_NOT_SENT -> "本次未发送内容，保留隐私或画面保护要求"
        AgentTimelineEvent.LOCAL_MESSAGE -> "本机提示"
    }
}
