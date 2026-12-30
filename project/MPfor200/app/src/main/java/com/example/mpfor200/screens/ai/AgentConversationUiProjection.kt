package com.example.mpfor200.screens.ai

import com.example.mpfor200.agent.session.*

/** Page-local rich presentation, never a persisted/action authority or model history. */
internal class AgentLiveOrdinaryRow(
    val token: AgentConversationToken, val surface: Any, val entryId: Long,
    val raw: DotChatTurn, val displayReply: String?
) {
    override fun toString() = "AgentLiveOrdinaryRow(redacted)"
}

internal class AgentConversationUiRow(
    val entry: AgentVisibleTimelineEntry,
    val liveTurn: DotChatTurn?,
    val displayReply: String?
) {
    fun key(epoch: Long) = "agent_row_" + epoch + "_" + entry.id
}

/** Stable accepted rows are authoritative for display and completed ordinary pairs for
 * model history. Rich/stream presentation is permitted only on one exact current row. */
internal object AgentConversationUiProjection {
    /** A server card is only a manual navigation suggestion, never a local recipe.
     * Even a familiar prepare/preset key cannot be interpreted as camera parameters. */
    fun honestServerActions(actions: List<com.example.mpfor200.server.AiChatAction>) =
        actions.map { action ->
            if(action.target.trim().equals("camera",ignoreCase=true))
                action.copy(type="navigate",target="camera",label="打开普通相机（未应用参数）",
                    subtitle="只打开普通相机，不携带拍摄参数",extra="")
            else action
        }
    fun rows(snapshot: AgentConversationSnapshot?, token: AgentConversationToken?,
        actualSurface: Any?, live: AgentLiveOrdinaryRow?): List<AgentConversationUiRow> {
        if (snapshot == null || token == null || snapshot.token !== token) return emptyList()
        return MainAgentPresentation.visibleEntries(snapshot).map { entry ->
            val current = live?.takeIf { actualSurface != null && it.surface === actualSurface &&
                it.token === token && it.entryId == entry.id && entry.kind == AgentTimelineKind.ORDINARY &&
                entry.userText == it.raw.userText &&
                when (entry.stage) {
                    AgentTimelineStage.ACCEPTED, AgentTimelineStage.ATTEMPT_STARTED -> entry.assistantText == null
                    AgentTimelineStage.COMPLETED, AgentTimelineStage.RESULT_REPORTED ->
                        entry.assistantText == it.raw.reply
                    else -> false
                } }
            val raw = current?.raw?.let {
                if (entry.stage == AgentTimelineStage.COMPLETED || entry.stage == AgentTimelineStage.RESULT_REPORTED) it
                else it.copy(actions=emptyList(),nearbySpots=emptyList(),astronomy=null)
            }
            val visible = current?.displayReply?.takeIf { prefix ->
                raw?.reply?.startsWith(prefix) == true && (prefix.isEmpty() || !prefix.last().isHighSurrogate())
            }
            AgentConversationUiRow(entry,raw,visible)
        }
    }
}
