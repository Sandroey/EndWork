package com.example.mpfor200.ui.effects

import com.example.mpfor200.agent.session.AgentCameraOperationObservation
import com.example.mpfor200.agent.session.AgentConversationToken
import com.example.mpfor200.agent.session.AgentOrdinaryTurnObservation
import com.example.mpfor200.agent.session.AgentTimelineEvent
import com.example.mpfor200.agent.session.AgentTimelineKind
import com.example.mpfor200.agent.session.AgentTimelineStage
import com.example.mpfor200.agent.session.AgentToolObservation
import com.example.mpfor200.agent.session.AgentVisibleTimelineEntry

/**
 * A page-local rendering identity, not an action capability. The actual caller creates
 * it only after the foreground session accepted its real start event, and clears it
 * synchronously on departure, identity change, reset, cancellation or completion.
 */
internal class AgentActionVisualRun private constructor(
    internal val surfaceRef: Any,
    internal val conversation: AgentConversationToken,
    internal val observationRef: Any,
    val entryId: Long,
    internal val kind: AgentTimelineKind,
    internal val activeEvents: Set<AgentTimelineEvent>
) {
    companion object {
        fun ordinary(
            surfaceRef: Any,
            conversation: AgentConversationToken,
            observation: AgentOrdinaryTurnObservation
        ): AgentActionVisualRun? =
            if (observation.entryId > 0L) AgentActionVisualRun(
                surfaceRef, conversation, observation, observation.entryId,
                AgentTimelineKind.ORDINARY, setOf(AgentTimelineEvent.ORDINARY_ATTEMPT_STARTED)
            ) else null

        fun tool(
            surfaceRef: Any,
            conversation: AgentConversationToken,
            kind: AgentTimelineKind,
            observation: AgentToolObservation
        ): AgentActionVisualRun? {
            if (observation.entryId <= 0L) return null
            val event = when (kind) {
                AgentTimelineKind.THEME, AgentTimelineKind.CAMERA_RECIPE,
                AgentTimelineKind.CAMERA_PRESET, AgentTimelineKind.APP_NAVIGATION,
                AgentTimelineKind.DISCOVERY, AgentTimelineKind.LOCAL_EDITOR ->
                    AgentTimelineEvent.LOCAL_ACTION_STARTED
                AgentTimelineKind.SELECTED_TEXT, AgentTimelineKind.CLOUD_REFINE ->
                    AgentTimelineEvent.Q_EXECUTION_STARTED
                else -> return null
            }
            return AgentActionVisualRun(surfaceRef, conversation, observation,
                observation.entryId, kind, setOf(event))
        }

        /** Actual camera target operation, only after its receipt writer accepts a real start.
         * Manual shutter is labeled as manual capture by the existing typed step projection. */
        fun camera(
            surfaceRef: Any,
            conversation: AgentConversationToken,
            kind: AgentTimelineKind,
            observation: AgentCameraOperationObservation
        ): AgentActionVisualRun? {
            if (observation.entryId <= 0L) return null
            val active = when (kind) {
                AgentTimelineKind.CAMERA_CAPTURE -> setOf(
                    AgentTimelineEvent.CAMERA_CAPTURE_ATTEMPT_STARTED,
                    AgentTimelineEvent.CAMERA_CAPTURE_PROCESSING,
                    AgentTimelineEvent.CAMERA_SAVE_ATTEMPT_STARTED
                )
                AgentTimelineKind.CAMERA_ORIGINAL_SAVE -> setOf(AgentTimelineEvent.CAMERA_SAVE_ATTEMPT_STARTED)
                else -> return null
            }
            return AgentActionVisualRun(surfaceRef, conversation, observation,
                observation.entryId, kind, active)
        }

    }

    override fun toString() = "AgentActionVisualRun(redacted)"
}

/** The only data the screen-edge renderer needs. No image, coordinates, grant or payload. */
internal class AgentActionVisualState internal constructor(
    val run: AgentActionVisualRun,
    val event: AgentTimelineEvent,
    val stepLabel: String
) {
    override fun toString() = "AgentActionVisualState(redacted)"
}

internal object AgentActionVisualBoundary {
    /**
     * [liveEntry] must be projected from the actual current foreground snapshot, never
     * from restored history. A historical attempted entry alone can never make a run.
     * Request/workflow start is not a receipt that bytes were sent or an action applied.
     */
    fun current(
        run: AgentActionVisualRun?,
        surfaceRef: Any?,
        conversation: AgentConversationToken?,
        foreground: Boolean,
        liveEntry: AgentVisibleTimelineEntry?
    ): AgentActionVisualState? {
        if (!foreground || run == null || surfaceRef == null || conversation == null ||
            surfaceRef !== run.surfaceRef || conversation !== run.conversation ||
            liveEntry == null || liveEntry.id != run.entryId || liveEntry.kind != run.kind ||
            liveEntry.stage != AgentTimelineStage.ATTEMPT_STARTED) return null

        val step = liveEntry.steps.lastOrNull() ?: return null
        if (step.event !in run.activeEvents || step.event.stage != liveEntry.stage || step.text.isBlank())
            return null
        return AgentActionVisualState(run, step.event, step.text)
    }
}
