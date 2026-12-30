package com.example.mpfor200.ui.effects

import com.example.mpfor200.agent.session.AgentCameraOperationObservation
import com.example.mpfor200.agent.session.AgentCameraTargetObservation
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
    internal val activeEvents: Set<AgentTimelineEvent>,
    internal val stagedOnly: Boolean = false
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

        /** A live explicitly prepared source action, not a historical prepared suggestion. */
        fun preparation(
            surfaceRef: Any,
            conversation: AgentConversationToken,
            kind: AgentTimelineKind,
            observation: AgentToolObservation
        ): AgentActionVisualRun? {
            if (observation.entryId <= 0L || kind !in setOf(
                    AgentTimelineKind.THEME, AgentTimelineKind.CAMERA_RECIPE,
                    AgentTimelineKind.APP_NAVIGATION, AgentTimelineKind.CAMERA_PRESET)) return null
            return AgentActionVisualRun(surfaceRef, conversation, observation, observation.entryId,
                kind, setOf(AgentTimelineEvent.PREPARED), stagedOnly = true)
        }

        /** The actual mounted guided settings target, with the same current tool
         * observation. Prepared target steps are visible readiness, not mutations. */
        fun guidedTheme(surfaceRef: Any,conversation: AgentConversationToken,
                        observation: AgentToolObservation): AgentActionVisualRun? {
            if (observation.entryId <= 0L) return null
            val active = setOf(AgentTimelineEvent.THEME_TARGET_MOUNTED,
                AgentTimelineEvent.THEME_ROW_LOCATED,AgentTimelineEvent.THEME_MENU_OPENED,
                AgentTimelineEvent.THEME_OPTION_READY,AgentTimelineEvent.LOCAL_ACTION_STARTED)
            return AgentActionVisualRun(surfaceRef,conversation,observation,observation.entryId,
                AgentTimelineKind.THEME,active,stagedOnly=true)
        }

        /** The exact real mounted camera target's active setup, never handoff/history or readback success. */
        fun cameraSetup(
            surfaceRef: Any,
            conversation: AgentConversationToken,
            targetObservation: AgentCameraTargetObservation
        ): AgentActionVisualRun? {
            if (targetObservation.entryId <= 0L) return null
            val active = setOf(AgentTimelineEvent.CAMERA_BIND_ATTEMPT_STARTED,
                AgentTimelineEvent.CAMERA_LOOK_CONFIGURE_STARTED,
                AgentTimelineEvent.CAMERA_CONTROL_RESET_STARTED,
                AgentTimelineEvent.CAMERA_ZOOM_APPLY_STARTED,
                AgentTimelineEvent.CAMERA_EV_APPLY_STARTED,
                AgentTimelineEvent.CAMERA_READBACK_WAITING)
            return AgentActionVisualRun(surfaceRef, conversation, targetObservation, targetObservation.entryId,
                AgentTimelineKind.CAMERA_RECIPE, active, stagedOnly = true)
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
            (liveEntry.stage != AgentTimelineStage.ATTEMPT_STARTED &&
                !(run.stagedOnly && liveEntry.stage == AgentTimelineStage.PREPARED))) return null

        val step = liveEntry.steps.lastOrNull() ?: return null
        if (step.event !in run.activeEvents || step.event.stage != liveEntry.stage || step.text.isBlank())
            return null
        return AgentActionVisualState(run, step.event, step.text)
    }
}

/** Only real product anchors. Rectangles are drawing geometry, never input coordinates. */
internal enum class AgentVisualTarget {
    COMMAND_CARD, CAMERA_PREVIEW, CAMERA_LOOK, CAMERA_AUTO, CAMERA_TORCH, CAMERA_ZOOM, CAMERA_EXPOSURE,
    THEME_CONTROL, THEME_MODE_OPTION
}

internal enum class AgentVisualStep(
    val target: AgentVisualTarget,
    val expected: AgentTimelineEvent,
    internal val kind: AgentTimelineKind,
    internal val sourceAction: Boolean = false,
    internal val strictAnchor: Boolean = false
) {
    OPEN_SETTING_OR_MAP(AgentVisualTarget.COMMAND_CARD, AgentTimelineEvent.PREPARED,AgentTimelineKind.APP_NAVIGATION,true,true),
    OPEN_PRESET(AgentVisualTarget.COMMAND_CARD, AgentTimelineEvent.PREPARED,AgentTimelineKind.CAMERA_PRESET,true,true),
    THEME_CHANGE(AgentVisualTarget.COMMAND_CARD, AgentTimelineEvent.PREPARED,AgentTimelineKind.THEME,true),
    CAMERA_OPEN(AgentVisualTarget.COMMAND_CARD, AgentTimelineEvent.PREPARED,AgentTimelineKind.CAMERA_RECIPE,true),
    THEME_SETTINGS_SCROLL(AgentVisualTarget.THEME_CONTROL,AgentTimelineEvent.THEME_TARGET_MOUNTED,AgentTimelineKind.THEME),
    THEME_CONTROL_OPEN(AgentVisualTarget.THEME_CONTROL,AgentTimelineEvent.THEME_ROW_LOCATED,AgentTimelineKind.THEME,
        strictAnchor=true),
    THEME_MODE_SELECT(AgentVisualTarget.THEME_MODE_OPTION,AgentTimelineEvent.THEME_OPTION_READY,AgentTimelineKind.THEME,
        strictAnchor=true),
    CAMERA_BIND(AgentVisualTarget.CAMERA_PREVIEW, AgentTimelineEvent.CAMERA_BIND_ATTEMPT_STARTED,AgentTimelineKind.CAMERA_RECIPE),
    CAMERA_PREVIEW_LOOK(AgentVisualTarget.CAMERA_LOOK, AgentTimelineEvent.CAMERA_LOOK_CONFIGURE_STARTED,AgentTimelineKind.CAMERA_RECIPE),
    CAMERA_TORCH_OFF(AgentVisualTarget.CAMERA_TORCH, AgentTimelineEvent.CAMERA_CONTROL_RESET_STARTED,AgentTimelineKind.CAMERA_RECIPE),
    CAMERA_AUTO_RESET(AgentVisualTarget.CAMERA_AUTO, AgentTimelineEvent.CAMERA_CONTROL_RESET_STARTED,AgentTimelineKind.CAMERA_RECIPE),
    CAMERA_ZOOM(AgentVisualTarget.CAMERA_ZOOM, AgentTimelineEvent.CAMERA_ZOOM_APPLY_STARTED,AgentTimelineKind.CAMERA_RECIPE),
    CAMERA_EXPOSURE(AgentVisualTarget.CAMERA_EXPOSURE, AgentTimelineEvent.CAMERA_EV_APPLY_STARTED,AgentTimelineKind.CAMERA_RECIPE),
    CAMERA_READBACK(AgentVisualTarget.CAMERA_PREVIEW, AgentTimelineEvent.CAMERA_READBACK_WAITING,AgentTimelineKind.CAMERA_RECIPE)
}

internal enum class AgentVisualStepOutcome {
    VERIFIED, ALREADY_SET, HANDOFF_REQUESTED, PARTIAL, NOT_APPLIED, UNKNOWN
}

internal class AgentStagedVisualTicket internal constructor(
    internal val runRef: Any,
    internal val target: AgentVisualTarget?,
    internal val step: AgentVisualStep,
    internal val issuedAt: Long
) {
    override fun toString() = "AgentStagedVisualTicket(redacted)"
}

internal data class AgentVisualRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    internal val valid: Boolean get() =
        left.isFinite() && top.isFinite() && right.isFinite() && bottom.isFinite() &&
            right > left && bottom > top && (right-left).isFinite() && (bottom-top).isFinite()
    fun intersect(other: AgentVisualRect): AgentVisualRect? =
        AgentVisualRect(maxOf(left, other.left), maxOf(top, other.top),
            minOf(right, other.right), minOf(bottom, other.bottom)).takeIf { it.valid }
}

/** An actual mounted root and optional measured visible anchor, captured in one draw pass. */
internal class AgentStagedVisualFrame internal constructor(
    val ticket: AgentStagedVisualTicket,
    internal val stamp: Any,
    val root: AgentVisualRect,
    val focus: AgentVisualRect?
)

/**
 * Display-only gate. Caller must still revalidate real session/permission/bind/apply leases
 * before every effect. The only readiness signal is an observed draw of the same typed
 * current timeline step, acknowledged after drawing. It cannot dispatch anything.
 */
internal class AgentStagedVisualGate(
    private val owner: Any,
    private val clockMs: () -> Long
) {
    private val lock = Any()
    private class Anchor(
        val target: AgentVisualTarget,
        val instance: Any,
        val registration: Any,
        var rect: AgentVisualRect? = null
    )
    private class Work(val ticket: AgentStagedVisualTicket) {
        var pending: AgentStagedVisualFrame? = null
        var drawnAt: Long? = null
        var visibleReady = false
        var invoked = false
        var invokedRoot: Any? = null
        var invokedAnchor: Any? = null
    }
    private val anchors = ArrayList<Anchor>(16)
    private var rootRegistration: Any? = null
    private var rootRect: AgentVisualRect? = null
    private var stamp: Any = Any()
    private var work: Work? = null
    private var lastClock = -1L

    private fun now(): Long? {
        val value = runCatching(clockMs).getOrNull() ?: return null
        if (value < 0L || value < lastClock) return null
        lastClock = value
        return value
    }
    private fun ageValid(w: Work, time: Long, maximum: Long): Boolean =
        time >= w.ticket.issuedAt && time - w.ticket.issuedAt <= maximum

    fun begin(owner: Any, runRef: Any, target: AgentVisualTarget?, step: AgentVisualStep): AgentStagedVisualTicket? =
        synchronized(lock) {
            if (owner !== this.owner || work != null || (target != null && target != step.target) ||
                (step.strictAnchor && target != step.target)) return@synchronized null
            if (step.sourceAction || step.kind == AgentTimelineKind.THEME) {
                if (runRef !is AgentToolObservation || runRef.entryId <= 0L) return@synchronized null
            } else if (runRef !is AgentCameraTargetObservation || runRef.entryId <= 0L) return@synchronized null
            val time = now() ?: return@synchronized null
            AgentStagedVisualTicket(runRef,target,step,time).also { work = Work(it) }
        }

    fun current(ticket: AgentStagedVisualTicket): Boolean = synchronized(lock) { work?.ticket === ticket }

    /** Read-only layout readiness checks so callers wait for mounted anchors before starting the gate clock. */
    fun hasRoot(): Boolean = synchronized(lock) { rootRegistration != null && rootRect != null }

    fun hasAnchor(target: AgentVisualTarget, instance: Any): Boolean = synchronized(lock) {
        val root = rootRect ?: return@synchronized false
        anchors.singleOrNull { it.target == target && it.instance === instance }
            ?.rect?.intersect(root) != null
    }

    private fun currentAnchor(w: Work): Anchor? {
        val target = w.ticket.target ?: return null
        return anchors.singleOrNull { it.target == target && it.instance === w.ticket.runRef }
    }

    private fun focus(w: Work): AgentVisualRect? {
        val root = rootRect ?: return null
        return currentAnchor(w)?.rect?.intersect(root)
    }

    private fun strictReady(w: Work): Boolean =
        !w.ticket.step.strictAnchor || (currentAnchor(w) != null && focus(w) != null)

    /** A visible but moving/replaced strict control cannot reuse the old drawn
     * invocation. Root-only source and camera stages retain their existing behavior. */
    private fun strictGeometryChanged() {
        work?.takeIf { it.invoked && it.ticket.step.strictAnchor }?.invokedAnchor = null
    }

    private fun invalidateDraw() {
        stamp = Any()
        work?.let {
            it.pending = null
            if (!it.invoked) {
                it.drawnAt = null
                it.visibleReady = false
            }
        }
    }

    fun attachRoot(registration: Any): Boolean = synchronized(lock) {
        if (rootRegistration === registration) return@synchronized false
        rootRegistration = registration
        rootRect = null
        // Losing/replacing the invoked root revokes continuation in one direction.
        // Reattaching even the exact same registration cannot revive a prior invocation.
        work?.takeIf { it.invoked }?.invokedRoot = null
        strictGeometryChanged()
        invalidateDraw()
        true
    }

    fun positionRoot(registration: Any, rect: AgentVisualRect?): Boolean = synchronized(lock) {
        if (rootRegistration !== registration) return@synchronized false
        val valid = rect?.takeIf { it.valid }
        if (rootRect == valid) return@synchronized false
        rootRect = valid
        if (valid == null) work?.takeIf { it.invoked }?.invokedRoot = null
        strictGeometryChanged()
        invalidateDraw()
        true
    }

    fun detachRoot(registration: Any): Boolean = synchronized(lock) {
        if (rootRegistration !== registration) return@synchronized false
        rootRegistration = null
        rootRect = null
        work?.takeIf { it.invoked }?.invokedRoot = null
        strictGeometryChanged()
        invalidateDraw()
        true
    }

    fun attachAnchor(target: AgentVisualTarget, instance: Any, registration: Any): Boolean = synchronized(lock) {
        val old = anchors.singleOrNull { it.target == target && it.instance === instance }
        if (old?.registration === registration) return@synchronized false
        if (old != null) anchors.remove(old)
        if (anchors.size >= 32) return@synchronized false
        anchors.add(Anchor(target,instance,registration))
        if (work?.ticket?.target == target && work?.ticket?.runRef === instance) {
            strictGeometryChanged()
            invalidateDraw()
        }
        true
    }

    fun positionAnchor(target: AgentVisualTarget, instance: Any, registration: Any,
        rect: AgentVisualRect?): Boolean = synchronized(lock) {
        val anchor = anchors.singleOrNull { it.target == target && it.instance === instance &&
            it.registration === registration } ?: return@synchronized false
        val valid = rect?.takeIf { it.valid }
        if (anchor.rect == valid) return@synchronized false
        anchor.rect = valid
        if (work?.ticket?.target == target && work?.ticket?.runRef === instance) {
            strictGeometryChanged()
            invalidateDraw()
        }
        true
    }

    fun detachAnchor(target: AgentVisualTarget, instance: Any, registration: Any): Boolean = synchronized(lock) {
        val anchor = anchors.singleOrNull { it.target == target && it.instance === instance &&
            it.registration === registration } ?: return@synchronized false
        anchors.remove(anchor)
        if (work?.ticket?.target == target && work?.ticket?.runRef === instance) {
            strictGeometryChanged()
            invalidateDraw()
        }
        true
    }

    private fun matches(w: Work, state: AgentActionVisualState): Boolean {
        if (state.run.observationRef !== w.ticket.runRef) return false
        val step = w.ticket.step
        if (state.run.kind != step.kind) return false
        return (state.run.stagedOnly && state.event == step.expected) ||
            (w.invoked && (step.sourceAction || step == AgentVisualStep.THEME_MODE_SELECT) &&
                state.event == AgentTimelineEvent.LOCAL_ACTION_STARTED)
    }

    fun matches(state: AgentActionVisualState): Boolean = synchronized(lock) {
        work?.let { matches(it,state) } == true
    }

    /** Called by actual drawing, not by composition/layout callbacks or a timer. */
    fun frame(registration: Any, state: AgentActionVisualState): AgentStagedVisualFrame? = synchronized(lock) {
        val w = work ?: return@synchronized null
        val rect = rootRect ?: return@synchronized null
        if (rootRegistration !== registration || (w.invoked && (w.invokedRoot !== rootRegistration ||
                (w.ticket.step.strictAnchor && w.invokedAnchor !== currentAnchor(w)?.registration))) ||
            !matches(w,state) || !strictReady(w)) return@synchronized null
        AgentStagedVisualFrame(w.ticket,stamp,rect,focus(w))
    }

    /** Reserve at most one posted acknowledgment. Never mutate Compose state in the draw callback. */
    fun schedule(frame: AgentStagedVisualFrame): Boolean = synchronized(lock) {
        val w = work ?: return@synchronized false
        val time = now() ?: return@synchronized false
        if (w.ticket !== frame.ticket || stamp !== frame.stamp || rootRect == null ||
            !strictReady(w) || (w.ticket.step.strictAnchor && frame.focus == null) ||
            w.invoked || w.pending != null || w.drawnAt != null || !ageValid(w,time,650L))
            return@synchronized false
        w.pending = frame
        true
    }

    /** Executed on the next real UI turn, after rendering returned. */
    fun acknowledge(frame: AgentStagedVisualFrame, foreground: Boolean): Boolean = synchronized(lock) {
        val w = work ?: return@synchronized false
        if (w.pending !== frame) return@synchronized false
        w.pending = null
        val time = now() ?: return@synchronized false
        if (!foreground || w.ticket !== frame.ticket || stamp !== frame.stamp || rootRect == null ||
            !strictReady(w) || (w.ticket.step.strictAnchor && frame.focus == null) || w.invoked || !ageValid(w,time,650L)) return@synchronized false
        w.drawnAt = time
        true
    }

    /** Root/anchor changes during the readable preparation invalidate an uninvoked acknowledgment. */
    fun ready(ticket: AgentStagedVisualTicket, dwellMs: Long): Boolean = synchronized(lock) {
        val w = work ?: return@synchronized false
        val time = now() ?: return@synchronized false
        val drawn = w.drawnAt ?: return@synchronized false
        if (w.ticket !== ticket || w.invoked || rootRect == null || !strictReady(w) || !ageValid(w,time,650L) ||
            time < drawn || time - drawn < dwellMs.coerceIn(0L,320L)) return@synchronized false
        w.visibleReady = true
        true
    }

    /** The caller still owns the real permission/current lease; a visual receipt does not grant it. */
    fun invoked(ticket: AgentStagedVisualTicket): Boolean = synchronized(lock) {
        val w = work ?: return@synchronized false
        val time = now() ?: return@synchronized false
        if (w.ticket !== ticket || w.invoked || !w.visibleReady || rootRect == null ||
            !strictReady(w) || !ageValid(w,time,750L)) return@synchronized false
        w.invoked = true
        w.invokedRoot = rootRegistration
        w.invokedAnchor = if (ticket.step.strictAnchor) currentAnchor(w)?.registration else null
        true
    }

    fun isInvokedCurrent(ticket: AgentStagedVisualTicket): Boolean = synchronized(lock) {
        val w = work ?: return@synchronized false
        w.ticket === ticket && w.invoked && rootRect != null &&
            rootRegistration != null && w.invokedRoot === rootRegistration &&
            (!ticket.step.strictAnchor || (strictReady(w) && w.invokedAnchor != null &&
                w.invokedAnchor === currentAnchor(w)?.registration))
    }

    fun complete(ticket: AgentStagedVisualTicket, outcome: AgentVisualStepOutcome): Boolean = synchronized(lock) {
        val w = work ?: return@synchronized false
        if (w.ticket !== ticket || (!w.invoked &&
                outcome !in setOf(AgentVisualStepOutcome.NOT_APPLIED,AgentVisualStepOutcome.UNKNOWN)))
            return@synchronized false
        work = null
        true
    }

    fun cancel(ticket: AgentStagedVisualTicket): Boolean = synchronized(lock) {
        if (work?.ticket !== ticket) return@synchronized false
        work = null
        true
    }

    fun clear(owner: Any): Boolean = synchronized(lock) {
        if (owner !== this.owner) return@synchronized false
        val hadWork = work != null
        work = null
        hadWork
    }
}
