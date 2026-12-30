package com.example.mpfor200.agent.session

import com.example.mpfor200.agent.photography.AgentCameraLaunchTicket
import java.util.ArrayDeque
import java.util.Collections
import java.util.IdentityHashMap

/** Wrap an actual app-published notice. This is NOT an account credential or action grant. */
internal class AgentSessionNotice(val reference: Any, val sequence: Long, val terminal: Boolean = false) {
    internal val valid: Boolean get() = sequence >= 0L && (sequence != Long.MAX_VALUE || terminal)
    internal fun same(other: AgentSessionNotice?): Boolean =
        other != null && reference === other.reference && sequence == other.sequence && terminal == other.terminal
    override fun toString() = "AgentSessionNotice(redacted)"
}

internal enum class AgentSessionActivityRole { HOME, ASSISTANT, PUBLIC_LIST, PUBLIC_DETAIL, CAMERA, OTHER }

/** Opaque lifecycle identity, not an Activity reference; never put into an Intent or saved state. */
internal class AgentSessionActivity internal constructor(internal val role: AgentSessionActivityRole,
    internal val ownerKey: Any = Any()) {
    override fun toString() = "AgentSessionActivity(redacted)"
}

internal class AgentConversationToken internal constructor() {
    override fun toString() = "AgentConversationToken(redacted)"
}

/** Visible timeline observation identities are never dispatch or action grants. */
internal class AgentOrdinaryTurnObservation internal constructor(val entryId: Long) {
    override fun toString() = "AgentOrdinaryTurnObservation(redacted)"
}
/** An accepted waiting row only, not an admitted request or permission to execute. */
internal class AgentQueuedOrdinaryObservation internal constructor(val entryId: Long) {
    override fun toString() = "AgentQueuedOrdinaryObservation(redacted)"
}
internal class AgentToolObservation internal constructor(val entryId: Long) {
    override fun toString() = "AgentToolObservation(redacted)"
}

/** Process-only receipt bindings. These are never camera permissions or capabilities. */
internal class AgentCameraTargetObservation internal constructor(val entryId: Long) {
    override fun toString() = "AgentCameraTargetObservation(redacted)"
}
internal class AgentCameraOperationObservation internal constructor(val entryId: Long) {
    override fun toString() = "AgentCameraOperationObservation(redacted)"
}

internal enum class AgentSessionMessageRole { USER, ASSISTANT }
internal enum class AgentSessionMessageOrigin { ORDINARY, VISIBLE_ONLY_REPLY, ACKNOWLEDGEMENT, TOOL_COMMAND, COLD_GREETING, PUBLIC_BROWSE_SUGGESTION }

internal enum class AgentTimelineKind {
    ORDINARY, ACKNOWLEDGEMENT, COLD_GREETING, PUBLIC_BROWSE_SUGGESTION,
    THEME, CAMERA_RECIPE, CAMERA_PRESET, CAMERA_CAPTURE, CAMERA_ORIGINAL_SAVE, APP_NAVIGATION, DISCOVERY,
    LOCAL_EDITOR, PRIVACY_NOTICE, SELECTED_TEXT, CLOUD_REFINE
}
internal enum class AgentTimelineStage {
    ACCEPTED, ATTEMPT_STARTED, PREPARED, HANDOFF_REQUESTED, COMPLETED, VERIFIED, ALREADY_SET,
    NOT_APPLIED, NOT_SENT, FAILED, CANCELLED, UNKNOWN, UNKNOWN_POSSIBLE_SEND, RESULT_REPORTED
}

/** Only typed receipt/status facts. No source URI, model action, account or arbitrary error payload. */
internal enum class AgentTimelineEvent(val stage: AgentTimelineStage) {
    ACCEPTED(AgentTimelineStage.ACCEPTED),
    ORDINARY_QUEUED(AgentTimelineStage.ACCEPTED),
    ORDINARY_QUEUE_NOT_SENT(AgentTimelineStage.NOT_SENT),
    ORDINARY_ACKNOWLEDGED(AgentTimelineStage.COMPLETED),
    ORDINARY_ATTEMPT_STARTED(AgentTimelineStage.ATTEMPT_STARTED),
    ORDINARY_COMPLETED(AgentTimelineStage.COMPLETED),
    ORDINARY_VISIBLE_ONLY(AgentTimelineStage.RESULT_REPORTED),
    ORDINARY_FAILED(AgentTimelineStage.FAILED),
    CANCELLED_BEFORE_ATTEMPT(AgentTimelineStage.CANCELLED),
    INTERRUPTED_POSSIBLE_SEND(AgentTimelineStage.UNKNOWN_POSSIBLE_SEND),
    LOCAL_ACTION_STARTED(AgentTimelineStage.ATTEMPT_STARTED),
    PREPARED(AgentTimelineStage.PREPARED),
    HANDOFF_REQUESTED(AgentTimelineStage.HANDOFF_REQUESTED),
    HANDOFF_FAILED(AgentTimelineStage.FAILED),
    CAMERA_TARGET_MOUNTED(AgentTimelineStage.HANDOFF_REQUESTED),
    CAMERA_BIND_ATTEMPT_STARTED(AgentTimelineStage.ATTEMPT_STARTED),
    CAMERA_LOOK_CONFIGURE_STARTED(AgentTimelineStage.ATTEMPT_STARTED),
    CAMERA_CAPABILITIES_OBSERVED(AgentTimelineStage.PREPARED),
    CAMERA_ADJUSTMENT_REQUIRED(AgentTimelineStage.PREPARED),
    CAMERA_CONTROL_RESET_STARTED(AgentTimelineStage.ATTEMPT_STARTED),
    CAMERA_ZOOM_APPLY_STARTED(AgentTimelineStage.ATTEMPT_STARTED),
    CAMERA_EV_APPLY_STARTED(AgentTimelineStage.ATTEMPT_STARTED),
    CAMERA_READBACK_WAITING(AgentTimelineStage.ATTEMPT_STARTED),
    CAMERA_SETTINGS_PARTIAL(AgentTimelineStage.PREPARED),
    CAMERA_SETTINGS_VERIFIED(AgentTimelineStage.VERIFIED),
    CAMERA_SETTINGS_UNAVAILABLE(AgentTimelineStage.NOT_APPLIED),
    CAMERA_CAPTURE_ATTEMPT_STARTED(AgentTimelineStage.ATTEMPT_STARTED),
    CAMERA_CAPTURE_PROCESSING(AgentTimelineStage.ATTEMPT_STARTED),
    CAMERA_CAPTURE_PREPARED(AgentTimelineStage.PREPARED),
    CAMERA_SAVE_ATTEMPT_STARTED(AgentTimelineStage.ATTEMPT_STARTED),
    CAMERA_SAVE_VERIFIED(AgentTimelineStage.VERIFIED),
    CAMERA_SAVE_NOT_SAVED(AgentTimelineStage.NOT_APPLIED),
    CAMERA_SAVE_UNKNOWN(AgentTimelineStage.UNKNOWN),
    CAMERA_CAPTURE_FAILED(AgentTimelineStage.FAILED),
    CAMERA_RENDER_FAILED(AgentTimelineStage.FAILED),
    THEME_TARGET_MOUNTED(AgentTimelineStage.PREPARED),
    THEME_ROW_LOCATED(AgentTimelineStage.PREPARED),
    THEME_MENU_OPENED(AgentTimelineStage.PREPARED),
    THEME_OPTION_READY(AgentTimelineStage.PREPARED),
    THEME_LIGHT_APPLIED(AgentTimelineStage.VERIFIED),
    THEME_DARK_APPLIED(AgentTimelineStage.VERIFIED),
    THEME_SYSTEM_APPLIED(AgentTimelineStage.VERIFIED),
    THEME_LIGHT_ALREADY_SET(AgentTimelineStage.ALREADY_SET),
    THEME_DARK_ALREADY_SET(AgentTimelineStage.ALREADY_SET),
    THEME_SYSTEM_ALREADY_SET(AgentTimelineStage.ALREADY_SET),
    LOCAL_NOT_APPLIED(AgentTimelineStage.NOT_APPLIED),
    LOCAL_OUTCOME_UNKNOWN(AgentTimelineStage.UNKNOWN),
    LOCAL_EXPLANATION(AgentTimelineStage.COMPLETED),
    Q_EXECUTION_STARTED(AgentTimelineStage.ATTEMPT_STARTED),
    Q_TEXT_RETURNED(AgentTimelineStage.RESULT_REPORTED),
    Q_IMAGE_RESULT_REPORTED(AgentTimelineStage.RESULT_REPORTED),
    Q_UPLOAD_ACCEPTED_EDIT_UNKNOWN(AgentTimelineStage.UNKNOWN_POSSIBLE_SEND),
    Q_NOT_SENT(AgentTimelineStage.NOT_SENT),
    Q_FAILED(AgentTimelineStage.FAILED),
    Q_UNKNOWN_POSSIBLE_SEND(AgentTimelineStage.UNKNOWN_POSSIBLE_SEND),
    PRIVACY_NOT_SENT(AgentTimelineStage.NOT_SENT),
    LOCAL_MESSAGE(AgentTimelineStage.COMPLETED)
}

internal class AgentSessionMessage internal constructor(
    val id: Long, val role: AgentSessionMessageRole, val origin: AgentSessionMessageOrigin, val text: String
) {
    override fun toString() = "AgentSessionMessage(redacted)"
}

/** A frozen display-only quote of one exact fully displayed ordinary message. */
internal class AgentMessageQuote internal constructor(
    val sourceEntryId: Long, val sourceMessageId: Long,
    val role: AgentSessionMessageRole, val text: String
) {
    override fun toString() = "AgentMessageQuote(redacted)"
}

/** Same-conversation selection evidence; never an action, network or tool grant. */
internal class AgentQuoteSelection internal constructor(
    val token: AgentConversationToken, val quote: AgentMessageQuote
) {
    override fun toString() = "AgentQuoteSelection(redacted)"
}

internal const val MAX_AGENT_QUOTE_CHARS = 2_000

internal class AgentTimelineEntry internal constructor(
    val id: Long, val kind: AgentTimelineKind, messages: List<AgentSessionMessage>, events: List<AgentTimelineEvent>,
    val quote: AgentMessageQuote? = null
) {
    val messages: List<AgentSessionMessage> = Collections.unmodifiableList(messages.toList())
    val events: List<AgentTimelineEvent> = Collections.unmodifiableList(events.toList())
    val stage: AgentTimelineStage get() = events.last().stage
    override fun toString() = "AgentTimelineEntry(redacted)"
}

internal class AgentConversationSnapshot internal constructor(
    val token: AgentConversationToken, entries: List<AgentTimelineEntry>
) {
    val entries: List<AgentTimelineEntry> = Collections.unmodifiableList(entries.toList())
    val messages: List<AgentSessionMessage> = Collections.unmodifiableList(this.entries.flatMap { it.messages })
    override fun toString() = "AgentConversationSnapshot(redacted)"
}

/** Only bounded, deliberately supported public categories; never accept GPS or arbitrary place text. */
internal enum class AgentPublicRegion(val label: String) {
    NANJING("南京"), SHANGHAI("上海"), BEIJING("北京"), HANGZHOU("杭州"),
    SUZHOU("苏州"), CHENGDU("成都"), GUANGZHOU("广州"), SHENZHEN("深圳"),
    CHONGQING("重庆"), XI_AN("西安"), WUHAN("武汉"), QINGDAO("青岛")
}
internal enum class AgentPublicStyle(val label: String) {
    NIGHT("夜景"), STREET("街拍"), PORTRAIT("人像"), LANDSCAPE("风光"),
    ARCHITECTURE("建筑"), FILM("胶片"), NATURE("自然"), MACRO("微距")
}

/** Trusted composition supplies this ONLY from a real explicitly selected public result.
 * No arbitrary title, description, URI, exact location, account or image is accepted. */
internal class AgentPublicPostObservation(
    val postId: Int, val region: AgentPublicRegion?, val style: AgentPublicStyle?
) {
    internal val valid: Boolean get() = postId > 0 && (region != null || style != null)
    override fun toString() = "AgentPublicPostObservation(redacted)"
}

/** A public-result navigation observation, not a navigation, network or model capability. */
internal class AgentPublicBrowseTicket internal constructor() {
    override fun toString() = "AgentPublicBrowseTicket(redacted)"
}

internal class AgentProactiveSuggestion internal constructor(
    val conversation: AgentConversationToken,
    val region: AgentPublicRegion?,
    val style: AgentPublicStyle?,
    val distinctPostCount: Int,
    val text: String
) {
    override fun toString() = "AgentProactiveSuggestion(redacted)"
}

/** Claiming a home card does not mark it read. Only a matching visible Assistant mount can consume. */
internal class AgentSuggestionOpenTicket internal constructor(val conversation: AgentConversationToken) {
    override fun toString() = "AgentSuggestionOpenTicket(redacted)"
}

private fun sessionMonotonicClock(): () -> Long {
    val origin = System.nanoTime()
    return { (System.nanoTime() - origin) / 1_000_000L }
}

/**
 * Process-owned, memory-only Main Agent session. Actual Activity/notice callbacks must be
 * supplied by trusted composition; this class does not observe an app, account, photo or
 * network itself. An app conversation intentionally survives normal internal navigation
 * and backgrounding, but never a changed or uncertain identity notice. This does not
 * share page admission, consent, source proof, action tickets, network jobs or a queue.
 *
 * Actual accepted visible user commands and typed observation events enter the bounded
 * conversation; only completed ordinary replies are eligible for ordinary model history.
 * Public browse signals require an explicit public-list click, exact visible matching
 * detail and dwell. Local suggestions are generated only when Home is actually visible.
 */
internal class MainAgentSession(
    private val elapsedMillis: () -> Long = sessionMonotonicClock()
) {
    private enum class Phase { CREATED, STARTED, RESUMED, PAUSED, STOPPED }
    private class ActivityState(var phase: Phase = Phase.CREATED, var visibleEpoch: Any = Any(), var homeVisible: Boolean = false)
    private class TurnPending(val ticket: AgentOrdinaryTurnObservation, val activity: AgentSessionActivity,
        val epoch: Any, val entry: Entry)
    private class QueuedTurn(val ticket: AgentQueuedOrdinaryObservation, val activity: AgentSessionActivity,
        val epoch: Any, val entry: Entry)
    private class ToolPending(val ticket: AgentToolObservation, val activity: AgentSessionActivity,
        val epoch: Any, val entry: Entry) {
        // A display-only claim for an explicit current local action. Never a grant.
        var preparationClaimed = false
    }
    private class CameraHandoff(val ticket: AgentCameraLaunchTicket, val source: AgentSessionActivity,
        val sourceEpoch: Any, val entry: Entry, val issuedAt: Long)
    private class CameraOperation(val observation: AgentCameraOperationObservation,
        val identity: Any, val entry: Entry)
    private class CameraTarget(val observation: AgentCameraTargetObservation, val handoff: CameraHandoff,
        val ownerKey: Any, val targetOwner: Any, val launchIdentity: Any,
        var activity: AgentSessionActivity, var epoch: Any) {
        var permissionExpected = false
        var permissionUsed = false
        var mounted = false
        var settingsVerified = false
        var settingsUnavailable = false
        // Opaque actual controller ticket identities, retained only for this live target.
        var setupBinding: Any? = null
        var setupApply: Any? = null
        val acceptedOperations = IdentityHashMap<Any, Boolean>()
        var operation: CameraOperation? = null
    }
    private class Entry(val id: Long, val kind: AgentTimelineKind, first: List<AgentSessionMessage>,
        initialEvent: AgentTimelineEvent, val quote: AgentMessageQuote? = null) {
        val messages = ArrayList(first)
        val events = arrayListOf(initialEvent)
        val chars: Int get() = messages.sumOf { it.text.length } + (quote?.text?.length ?: 0)
        val stage: AgentTimelineStage get() = events.last().stage
        fun snapshot() = AgentTimelineEntry(id,kind,messages,events,quote)
    }
    private class BrowsePending(
        val ticket: AgentPublicBrowseTicket, val source: AgentSessionActivity, val sourceEpoch: Any,
        val observation: AgentPublicPostObservation, val issuedAt: Long
    ) {
        var detail: AgentSessionActivity? = null
        var detailEpoch: Any? = null
        var visibleAt: Long? = null
    }
    private class Sample(val observation: AgentPublicPostObservation, val at: Long)
    private class Candidate(val region: AgentPublicRegion?, val style: AgentPublicStyle?, val count: Int)
    private class PendingSuggestion(val card: AgentProactiveSuggestion, val createdAt: Long)
    private class PendingOpen(val ticket: AgentSuggestionOpenTicket, val suggestion: PendingSuggestion,
        val home: AgentSessionActivity, val homeEpoch: Any, val issuedAt: Long)
    private class Session {
        val token = AgentConversationToken()
        val entries = ArrayDeque<Entry>()
        var messages = 0
        var chars = 0
        var nextMessageId = 1L
        var turn: TurnPending? = null
        val queue = ArrayDeque<QueuedTurn>()
        var tool: ToolPending? = null
        var cameraHandoff: CameraHandoff? = null
        var cameraTarget: CameraTarget? = null
        var browse: BrowsePending? = null
        val samples = ArrayDeque<Sample>()
        var evidenceRevision = 0L
        var lastSuggestedRevision = 0L
        var lastSuggestionAt: Long? = null
        var pending: PendingSuggestion? = null
        var opening: PendingOpen? = null
    }

    private val lock = Any()
    private val activities = IdentityHashMap<AgentSessionActivity, ActivityState>()
    private var lastNotice: AgentSessionNotice? = null
    private var conflictedSequence: Long? = null
    private var noticeKnown = false
    private var terminal = false
    private var session: Session? = null
    private var greeted = false
    private var proactiveEnabled = true
    private var lastClock: Long? = null

    /** Only the real process-level actual notice observer calls this; delayed lower sequences do not poison a new scope. */
    fun observeNotice(notice: AgentSessionNotice?): Boolean = synchronized(lock) {
        if (terminal) return@synchronized false
        val old = lastNotice
        if (notice == null || !notice.valid) {
            clearIdentityLocked()
            return@synchronized false
        }
        if (old != null && notice.sequence < old.sequence) return@synchronized false
        if (notice.terminal) {
            lastNotice = notice
            terminal = true
            clearIdentityLocked()
            return@synchronized false
        }
        if (old != null && notice.sequence == old.sequence && !old.same(notice)) {
            conflictedSequence = notice.sequence
            clearIdentityLocked()
            return@synchronized false
        }
        if (conflictedSequence?.let { notice.sequence <= it } == true) {
            clearIdentityLocked()
            return@synchronized false
        }
        if (noticeKnown && old?.same(notice) == true) return@synchronized true
        clearIdentityLocked()
        lastNotice = notice
        conflictedSequence = null
        noticeKnown = true
        session = Session()
        true
    }

    /** The real app lifecycle registers opaque handles, not Android Context/Activity objects. */
    fun registerActivity(role: AgentSessionActivityRole, ownerKey: Any = Any()): AgentSessionActivity? = synchronized(lock) {
        if (activities.size >= MAX_ACTIVITIES) return@synchronized null
        AgentSessionActivity(role,ownerKey).also { activities[it] = ActivityState() }
    }

    fun activityStarted(activity: AgentSessionActivity): Boolean = synchronized(lock) {
        val state = activities[activity] ?: return@synchronized false
        if (state.phase == Phase.CREATED || state.phase == Phase.STOPPED) state.phase = Phase.STARTED
        state.phase != Phase.STOPPED
    }

    fun activityResumed(activity: AgentSessionActivity): Boolean = synchronized(lock) {
        val state = activities[activity] ?: return@synchronized false
        if (state.phase == Phase.RESUMED) return@synchronized true
        if (state.phase != Phase.STARTED && state.phase != Phase.PAUSED) return@synchronized false
        state.phase = Phase.RESUMED
        state.visibleEpoch = Any()
        session?.let { s ->
            // A return to the original source without the expected detail/Assistant mount
            // is not a confirmation of the old navigation. A different unrelated route is not proof.
            s.browse?.let { b ->
                if ((activity === b.source && state.visibleEpoch !== b.sourceEpoch) ||
                    (activity !== b.source && activity.role != AgentSessionActivityRole.PUBLIC_DETAIL)) s.browse = null
            }
            s.opening?.let { o ->
                if ((activity === o.home && state.visibleEpoch !== o.homeEpoch) ||
                    (activity !== o.home && activity.role != AgentSessionActivityRole.ASSISTANT)) s.opening = null
            }
        }
        reconcileForegroundLocked()
        true
    }

    fun activityPaused(activity: AgentSessionActivity): Boolean = synchronized(lock) {
        val state = activities[activity] ?: return@synchronized false
        if (state.phase == Phase.PAUSED) return@synchronized true
        if (state.phase != Phase.RESUMED) return@synchronized false
        state.phase = Phase.PAUSED
        reconcileForegroundLocked()
        true
    }

    fun activityStopped(activity: AgentSessionActivity): Boolean = synchronized(lock) {
        val state = activities[activity] ?: return@synchronized false
        if (state.phase == Phase.CREATED) return@synchronized false
        state.phase = Phase.STOPPED
        state.homeVisible = false
        reconcileForegroundLocked()
        true
    }

    fun activityDestroyed(activity: AgentSessionActivity): Boolean = synchronized(lock) {
        if (activities.remove(activity) == null) return@synchronized false
        reconcileForegroundLocked()
        true
    }

    /** The real Activity was destroyed, not merely stopped. Expected permission
     * never transfers into another instance, even with the same opaque C0 ticket. */
    fun cameraOwnerDestroyed(ownerKey: Any) = synchronized(lock) {
        val s = session ?: return@synchronized
        if (s.cameraHandoff?.source?.ownerKey === ownerKey) s.cameraHandoff = null
        s.cameraTarget?.takeIf { it.ownerKey === ownerKey }?.let { interruptCameraTargetLocked(s,it) }
    }

    /** Actual root-tab/overlay visibility; a resumed MainActivity with Camera/other content is not Home. */
    fun setHomeSurfaceVisible(activity: AgentSessionActivity, visible: Boolean): Boolean = synchronized(lock) {
        val state = activities[activity] ?: return@synchronized false
        if (activity.role != AgentSessionActivityRole.HOME) return@synchronized false
        state.homeVisible = visible
        if (!visible && state.phase == Phase.RESUMED) session?.let { s ->
            if (s.opening?.home === activity) s.opening = null
            if (s.browse?.source === activity) s.browse = null
        }
        true
    }

    /** Opaque current token only, available to real foreground routes; never contains ordinary text. */
    fun conversationToken(activity: AgentSessionActivity, notice: AgentSessionNotice?): AgentConversationToken? =
        synchronized(lock) { currentLocked(activity, notice)?.token }

    /** Only the visible Assistant route reads the current visible timeline. */
    fun conversationSnapshot(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken): AgentConversationSnapshot? = synchronized(lock) {
        if (activity.role != AgentSessionActivityRole.ASSISTANT) return@synchronized null
        val s = currentLocked(activity, notice, expected) ?: return@synchronized null
        AgentConversationSnapshot(s.token, s.entries.map { it.snapshot() })
    }

    /** Explicit new conversation: old observations, suggestions and text cannot follow it. */
    fun newConversation(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken): AgentConversationToken? = synchronized(lock) {
        if (activity.role != AgentSessionActivityRole.ASSISTANT ||
            currentLocked(activity, notice, expected) == null) return@synchronized null
        Session().also { session = it }.token
    }

    /** Local greeting once per process, only while the actual Home or Assistant surface is visible. */
    fun claimColdGreeting(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken): AgentSessionMessage? = synchronized(lock) {
        val s = currentLocked(activity, notice, expected) ?: return@synchronized null
        if (greeted || (activity.role != AgentSessionActivityRole.ASSISTANT && !homeVisibleLocked(activity)))
            return@synchronized null
        val message = appendLocalLocked(s, AgentSessionMessageOrigin.COLD_GREETING,
            "你好，今天想聊聊摄影，还是看看有什么拍摄灵感？") ?: return@synchronized null
        greeted = true
        message
    }

    /** An actual accepted ordinary user send is visible immediately, before any request. */
    fun observeOrdinaryStarted(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken, userText: String,
        quote: AgentQuoteSelection? = null): AgentOrdinaryTurnObservation? = synchronized(lock) {
        if (activity.role != AgentSessionActivityRole.ASSISTANT || !validText(userText,MAX_USER_CHARS))
            return@synchronized null
        val s = currentLocked(activity, notice, expected) ?: return@synchronized null
        if (s.turn != null || s.queue.isNotEmpty() || s.nextMessageId > Long.MAX_VALUE - 2L)
            return@synchronized null
        // A quote is available only on an idle ordinary turn. Before any mutation,
        // independently resolve the stable source IDs/role/full text on the current
        // session under its lock. An evicted/foreign/stale quote cannot start a turn
        // or release a prepared tool. Accepted metadata may survive source eviction.
        val exactQuote = if (quote != null) {
            if (quote.token !== s.token || s.tool != null || s.cameraHandoff != null || s.cameraTarget != null)
                return@synchronized null
            MainAgentPresentation.selectQuote(AgentConversationSnapshot(s.token,s.entries.map { it.snapshot() }),
                quote.quote.sourceEntryId,quote.quote.sourceMessageId,quote.quote.role,quote.quote.text)
                ?.quote ?: return@synchronized null
        } else null
        if (!releasePreparedToolLocked(s)) return@synchronized null
        s.cameraHandoff = null
        val user = AgentSessionMessage(s.nextMessageId++,AgentSessionMessageRole.USER,
            AgentSessionMessageOrigin.ORDINARY,userText)
        val entry = appendEntryLocked(s,AgentTimelineKind.ORDINARY,listOf(user),AgentTimelineEvent.ACCEPTED,exactQuote)
        AgentOrdinaryTurnObservation(entry.id).also {
            s.turn = TurnPending(it,activity,activities.getValue(activity).visibleEpoch,entry)
        }
    }

    /**
     * Visible waiting text is accepted immediately, but no attempt or action authority
     * is implied. The actual no-image UI must conservatively classify before calling;
     * this session deliberately cannot queue selected workbench/paid/tool operations.
     */
    fun enqueueOrdinary(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken, userText: String): AgentQueuedOrdinaryObservation? = synchronized(lock) {
        if (activity.role != AgentSessionActivityRole.ASSISTANT || !validText(userText,MAX_USER_CHARS))
            return@synchronized null
        val s = currentLocked(activity,notice,expected) ?: return@synchronized null
        val epoch = activities.getValue(activity).visibleEpoch
        val active = s.turn
        if ((active == null && s.queue.isEmpty()) || s.tool != null ||
            s.queue.size >= MAX_WAITING_ORDINARY || s.nextMessageId > Long.MAX_VALUE - 2L ||
            active?.let { it.activity !== activity || it.epoch !== epoch } == true ||
            s.queue.any { it.activity !== activity || it.epoch !== epoch }) return@synchronized null
        if (!trimForProtectedLocked(s,1,userText.length,ordinaryProtectedEntries(s)))
            return@synchronized null
        val user = AgentSessionMessage(s.nextMessageId++,AgentSessionMessageRole.USER,
            AgentSessionMessageOrigin.ORDINARY,userText)
        val entry = appendEntryLocked(s,AgentTimelineKind.ORDINARY,listOf(user),AgentTimelineEvent.ORDINARY_QUEUED)
        AgentQueuedOrdinaryObservation(entry.id).also { s.queue.addLast(QueuedTurn(it,activity,epoch,entry)) }
    }

    /** Only the exact oldest waiting row may become the sole active observation.
     * Its original accepted message/entry ID and exact text are preserved. */
    fun promoteQueuedOrdinary(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken, exactQueued: AgentQueuedOrdinaryObservation,
        userText: String): AgentOrdinaryTurnObservation? = synchronized(lock) {
        if (activity.role != AgentSessionActivityRole.ASSISTANT) return@synchronized null
        val s = currentLocked(activity,notice,expected) ?: return@synchronized null
        val q = s.queue.peekFirst() ?: return@synchronized null
        if (s.turn != null || s.tool != null || q.ticket !== exactQueued || q.activity !== activity ||
            q.epoch !== activities[activity]?.visibleEpoch || q.entry !in s.entries ||
            q.entry.events != listOf(AgentTimelineEvent.ORDINARY_QUEUED) ||
            q.entry.messages.singleOrNull()?.text != userText) return@synchronized null
        s.queue.removeFirst()
        // Queued is an actual transient display state, not an outbound model-history fact.
        // Only a real promoted attempt/completion can later form the canonical plain pair.
        q.entry.events[0] = AgentTimelineEvent.ACCEPTED
        AgentOrdinaryTurnObservation(q.entry.id).also {
            s.turn = TurnPending(it,activity,q.epoch,q.entry)
        }
    }

    fun cancelQueuedOrdinary(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken, exactQueued: AgentQueuedOrdinaryObservation): Boolean = synchronized(lock) {
        val s = currentLocked(activity,notice,expected) ?: return@synchronized false
        val q = s.queue.firstOrNull { it.ticket === exactQueued && it.activity === activity &&
            it.epoch === activities[activity]?.visibleEpoch } ?: return@synchronized false
        if (!s.queue.remove(q)) return@synchronized false
        markQueuedNotSentLocked(s,q)
        true
    }

    fun cancelWaitingOrdinary(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken): Int = synchronized(lock) {
        val s = currentLocked(activity,notice,expected) ?: return@synchronized 0
        if (activity.role != AgentSessionActivityRole.ASSISTANT) return@synchronized 0
        cancelWaitingLocked(s)
    }

    private fun markQueuedNotSentLocked(s: Session,q: QueuedTurn) {
        if (q.entry in s.entries && q.entry.events == listOf(AgentTimelineEvent.ORDINARY_QUEUED))
            q.entry.events.add(AgentTimelineEvent.ORDINARY_QUEUE_NOT_SENT)
    }

    private fun cancelWaitingLocked(s: Session): Int {
        var count = 0
        while (s.queue.isNotEmpty()) {
            markQueuedNotSentLocked(s,s.queue.removeFirst())
            count++
        }
        return count
    }

    private fun currentTurnLocked(s: Session, activity: AgentSessionActivity,
        observation: AgentOrdinaryTurnObservation): TurnPending? =
        s.turn?.takeIf { it.ticket === observation && it.activity === activity &&
            it.epoch === activities[activity]?.visibleEpoch }

    /** Actual caller marks beginning its request flow before the possible dispatch.
     * This is not proof of an HTTP exchange, and does not authorize it. */
    fun markOrdinaryAttemptStarted(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken, observation: AgentOrdinaryTurnObservation): Boolean = synchronized(lock) {
        val s = currentLocked(activity,notice,expected) ?: return@synchronized false
        val pending = currentTurnLocked(s,activity,observation) ?: return@synchronized false
        if (pending.entry.stage != AgentTimelineStage.ACCEPTED) return@synchronized false
        pending.entry.events.add(AgentTimelineEvent.ORDINARY_ATTEMPT_STARTED)
        true
    }

    /** Actual completed ordinary result settles the same entry. The accepted user text
     * cannot be substituted by a late caller, and invalid/partial replies are not stored. */
    fun observeOrdinaryCompleted(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken, observation: AgentOrdinaryTurnObservation,
        userText: String, assistantText: String): Boolean =
        completeOrdinary(activity,notice,expected,observation,userText,assistantText,visibleOnly = false)

    /** A real safe visible explanation/rich result, but NOT a plain model-history reply.
     * The caller projects only the bounded display text, never a tool payload or private source. */
    fun observeOrdinaryVisibleOnly(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken, observation: AgentOrdinaryTurnObservation,
        userText: String, assistantText: String): Boolean =
        completeOrdinary(activity,notice,expected,observation,userText,assistantText,visibleOnly = true)

    private fun completeOrdinary(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken, observation: AgentOrdinaryTurnObservation,
        userText: String, assistantText: String, visibleOnly: Boolean): Boolean = synchronized(lock) {
        val s = currentLocked(activity,notice,expected) ?: return@synchronized false
        val pending = currentTurnLocked(s,activity,observation) ?: return@synchronized false
        val entry = pending.entry
        if (entry.stage != AgentTimelineStage.ATTEMPT_STARTED || entry.messages.firstOrNull()?.text != userText)
            return@synchronized false
        s.turn = null
        if (!validText(assistantText,MAX_ASSISTANT_CHARS) || s.nextMessageId == Long.MAX_VALUE ||
            !appendAssistantLocked(s,entry,assistantText,if (visibleOnly)
                AgentSessionMessageOrigin.VISIBLE_ONLY_REPLY else AgentSessionMessageOrigin.ORDINARY)) {
            entry.events.add(AgentTimelineEvent.ORDINARY_FAILED)
            cancelWaitingLocked(s)
            return@synchronized false
        }
        entry.events.add(if (visibleOnly) AgentTimelineEvent.ORDINARY_VISIBLE_ONLY else AgentTimelineEvent.ORDINARY_COMPLETED)
        if (visibleOnly) cancelWaitingLocked(s) // may require explanation or explicit action; never autoplay the queue
        true
    }

    /** Exact standalone acknowledgment after a genuine plain answer; not consent.
     * No fuzzy NLP, quoted/action text or pending question may manufacture a read mark. */
    fun acknowledgeOrdinary(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken, userText: String): Boolean = synchronized(lock) {
        if (activity.role != AgentSessionActivityRole.ASSISTANT || !validText(userText,32))
            return@synchronized false
        val trimmed = userText.trim()
        val word = if (trimmed.lastOrNull() in ACK_TRAILING_MARKS) trimmed.dropLast(1) else trimmed
        if (word !in ACK_WORDS) return@synchronized false
        val s = currentLocked(activity,notice,expected) ?: return@synchronized false
        if (s.turn != null || s.queue.isNotEmpty() || s.tool != null ||
            s.cameraHandoff != null || s.cameraTarget != null || s.nextMessageId == Long.MAX_VALUE)
            return@synchronized false
        val previous = s.entries.peekLast() ?: return@synchronized false
        if (previous.kind != AgentTimelineKind.ORDINARY || previous.events != listOf(
                AgentTimelineEvent.ACCEPTED,AgentTimelineEvent.ORDINARY_ATTEMPT_STARTED,
                AgentTimelineEvent.ORDINARY_COMPLETED) || previous.messages.size != 2 ||
            previous.messages[0].role != AgentSessionMessageRole.USER ||
            previous.messages[1].role != AgentSessionMessageRole.ASSISTANT ||
            previous.messages.any { it.origin != AgentSessionMessageOrigin.ORDINARY })
            return@synchronized false
        val answer = previous.messages[1].text.lowercase()
        if ('?' in answer || '？' in answer || ACK_QUESTION_CUES.any { it in answer })
            return@synchronized false
        val user = AgentSessionMessage(s.nextMessageId++,AgentSessionMessageRole.USER,
            AgentSessionMessageOrigin.ACKNOWLEDGEMENT,userText)
        appendEntryLocked(s,AgentTimelineKind.ACKNOWLEDGEMENT,listOf(user),AgentTimelineEvent.ORDINARY_ACKNOWLEDGED)
        true
    }

    /** Actual terminal ordinary failure; no arbitrary exception body or model/tool payload. */
    fun observeOrdinaryFailed(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken, observation: AgentOrdinaryTurnObservation): Boolean = synchronized(lock) {
        val s = currentLocked(activity,notice,expected) ?: return@synchronized false
        val pending = currentTurnLocked(s,activity,observation) ?: return@synchronized false
        s.turn = null
        pending.entry.events.add(AgentTimelineEvent.ORDINARY_FAILED)
        cancelWaitingLocked(s)
        true
    }

    fun cancelOrdinaryObservation(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken, observation: AgentOrdinaryTurnObservation): Boolean = synchronized(lock) {
        val s = currentLocked(activity,notice,expected) ?: return@synchronized false
        val pending = currentTurnLocked(s,activity,observation) ?: return@synchronized false
        interruptTurnLocked(s,pending)
        true
    }

    private fun interruptTurnLocked(s: Session, pending: TurnPending) {
        if (s.turn !== pending) return
        s.turn = null
        pending.entry.events.add(if (pending.entry.stage == AgentTimelineStage.ATTEMPT_STARTED)
            AgentTimelineEvent.INTERRUPTED_POSSIBLE_SEND else AgentTimelineEvent.CANCELLED_BEFORE_ATTEMPT)
        cancelWaitingLocked(s)
    }

    /** Actual accepted no-image local/action command. Protected or selected-source kinds
     * cannot use this raw-text overload. The true UI still checks privacy and admission. */
    fun observeNoImageToolAccepted(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken, kind: AgentTimelineKind, visibleUserText: String): AgentToolObservation? =
        synchronized(lock) {
            if (kind !in NO_IMAGE_TOOL_KINDS || !validText(visibleUserText,MAX_USER_CHARS)) return@synchronized null
            beginToolLocked(activity,notice,expected,kind,visibleUserText)
        }

    /** Actual selected/privacy acceptance records only a fixed redacted label. There is
     * deliberately no parameter for the image, original instruction, path or remote proof. */
    fun observeProtectedToolAccepted(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken, kind: AgentTimelineKind): AgentToolObservation? = synchronized(lock) {
        val label = when (kind) {
            AgentTimelineKind.LOCAL_EDITOR -> "打开本机照片编辑（不保留照片或路径）"
            AgentTimelineKind.PRIVACY_NOTICE -> "本次隐私或画面保护要求（不保存原文）"
            AgentTimelineKind.SELECTED_TEXT -> "确认仅发送本次文字（不保留原指令或照片）"
            AgentTimelineKind.CLOUD_REFINE -> "确认本次联网精修（不保留原指令或照片）"
            else -> return@synchronized null
        }
        beginToolLocked(activity,notice,expected,kind,label)
    }

    private fun beginToolLocked(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken, kind: AgentTimelineKind, userLabel: String): AgentToolObservation? {
        if (activity.role != AgentSessionActivityRole.ASSISTANT) return null
        val s = currentLocked(activity,notice,expected) ?: return null
        if (s.turn != null || s.queue.isNotEmpty() || s.nextMessageId == Long.MAX_VALUE || !releasePreparedToolLocked(s)) return null
        s.cameraHandoff = null
        val user = AgentSessionMessage(s.nextMessageId++,AgentSessionMessageRole.USER,
            AgentSessionMessageOrigin.TOOL_COMMAND,userLabel)
        val entry = appendEntryLocked(s,kind,listOf(user),AgentTimelineEvent.ACCEPTED)
        return AgentToolObservation(entry.id).also {
            s.tool = ToolPending(it,activity,activities.getValue(activity).visibleEpoch,entry)
        }
    }

    /** A displayed preparation can become read-only on a new accepted turn. No later
     * action, old card or consent is restored from the historical timeline. */
    private fun releasePreparedToolLocked(s: Session): Boolean {
        val pending = s.tool ?: return true
        if (pending.entry.stage != AgentTimelineStage.PREPARED) return false
        // Superseding a real preparation cancels it; a mere proposal stays history.
        if (pending.preparationClaimed && pending.entry.events.size < toolEventLimit(pending.entry))
            pending.entry.events.add(AgentTimelineEvent.CANCELLED_BEFORE_ATTEMPT)
        s.tool = null
        return true
    }

    /** The actual foreground caller selected this exact local action for preparation.
     * No tool handler, network request or UI action has been invoked by this claim. */
    fun beginLocalActionPreparation(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken, observation: AgentToolObservation): Boolean = synchronized(lock) {
        val s = currentLocked(activity,notice,expected) ?: return@synchronized false
        val p = s.tool ?: return@synchronized false
        if (activity.role != AgentSessionActivityRole.ASSISTANT || p.ticket !== observation ||
            p.activity !== activity || p.epoch !== activities[activity]?.visibleEpoch ||
            p.entry.kind !in LOCAL_TOOL_KINDS || p.preparationClaimed ||
            p.entry !in s.entries) return@synchronized false
        when (p.entry.events.last()) {
            AgentTimelineEvent.ACCEPTED -> {
                if (p.entry.events.size >= MAX_EVENTS_PER_ENTRY) return@synchronized false
                p.entry.events.add(AgentTimelineEvent.PREPARED)
            }
            AgentTimelineEvent.PREPARED -> Unit
            else -> return@synchronized false
        }
        p.preparationClaimed = true
        true
    }

    /** Only the exact live tool may expose its active steps to the renderer, never
     * a historical proposal or any user instruction, even a no-image command. */
    fun activeLocalToolEntry(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken, observation: AgentToolObservation): AgentTimelineEntry? = synchronized(lock) {
        val s = currentLocked(activity,notice,expected) ?: return@synchronized null
        val p = s.tool ?: return@synchronized null
        if (activity.role != AgentSessionActivityRole.ASSISTANT || p.ticket !== observation ||
            p.activity !== activity || p.epoch !== activities[activity]?.visibleEpoch ||
            p.entry.kind !in LOCAL_TOOL_KINDS || p.entry !in s.entries) return@synchronized null
        val active = when (p.entry.events.last()) {
            AgentTimelineEvent.PREPARED -> p.preparationClaimed
            AgentTimelineEvent.THEME_TARGET_MOUNTED, AgentTimelineEvent.THEME_ROW_LOCATED,
            AgentTimelineEvent.THEME_MENU_OPENED, AgentTimelineEvent.THEME_OPTION_READY ->
                p.entry.kind == AgentTimelineKind.THEME && p.preparationClaimed
            AgentTimelineEvent.LOCAL_ACTION_STARTED -> true
            else -> false
        }
        if (!active) return@synchronized null
        AgentTimelineEntry(p.entry.id,p.entry.kind,emptyList(),p.entry.events)
    }

    /** A real observed status or receipt, not a tool executor. Only the exact active
     * observation, current activity, session and monotonic typed transition may append. */
    fun recordToolEvent(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken, observation: AgentToolObservation, event: AgentTimelineEvent): Boolean =
        synchronized(lock) {
            val s = currentLocked(activity,notice,expected) ?: return@synchronized false
            val pending = s.tool ?: return@synchronized false
            if (pending.ticket !== observation || pending.activity !== activity ||
                pending.epoch !== activities[activity]?.visibleEpoch) return@synchronized false
            val entry = pending.entry
            if (entry.events.size >= toolEventLimit(entry) ||
                !validToolEvent(entry,event,pending.preparationClaimed))
                return@synchronized false
            entry.events.add(event)
            if (event.stage != AgentTimelineStage.ATTEMPT_STARTED && event.stage != AgentTimelineStage.PREPARED)
                s.tool = null
            true
        }

    /** Only an actual successful source startActivity returns here. A separate C0
     * consumed target must match this exact process-only ticket; no nonce is retained. */
    fun recordCameraHandoffRequested(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken, observation: AgentToolObservation,
        exactTicket: AgentCameraLaunchTicket): Boolean {
        val rawNow = readClock()
        return synchronized(lock) {
            val s = currentLocked(activity,notice,expected) ?: return@synchronized false
            val p = s.tool ?: return@synchronized false
            if (activity.role != AgentSessionActivityRole.ASSISTANT || p.ticket !== observation ||
                p.activity !== activity || p.epoch !== activities[activity]?.visibleEpoch ||
                p.entry.kind != AgentTimelineKind.CAMERA_RECIPE ||
                p.entry.stage != AgentTimelineStage.ATTEMPT_STARTED ||
                p.entry.events.size >= MAX_EVENTS_PER_ENTRY ||
                s.cameraHandoff != null || s.cameraTarget != null) return@synchronized false
            val now = clockLocked(rawNow) ?: return@synchronized false
            p.entry.events.add(AgentTimelineEvent.HANDOFF_REQUESTED)
            s.tool = null
            s.cameraHandoff = CameraHandoff(exactTicket,activity,p.epoch,p.entry,now)
            true
        }
    }

    /** C0 is independently consumed by the actual sole-resumed CameraActivity.
     * This associates a display receipt only; not permission or mount success. */
    fun claimCameraTarget(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken, sourceHandoffIdentity: AgentCameraLaunchTicket,
        launchIdentity: Any, targetOwner: Any): AgentCameraTargetObservation? {
        val rawNow = readClock()
        return synchronized(lock) {
            val s = currentLocked(activity,notice,expected) ?: return@synchronized null
            val h = s.cameraHandoff ?: return@synchronized null
            if (activity.role != AgentSessionActivityRole.CAMERA || h.ticket !== sourceHandoffIdentity ||
                activity.ownerKey === h.source.ownerKey || s.cameraTarget != null)
                return@synchronized null
            // A matching consumed transfer is single use, even if its receipt is stale.
            s.cameraHandoff = null
            val now = clockLocked(rawNow) ?: return@synchronized null
            if (now < h.issuedAt || now - h.issuedAt > CAMERA_HANDOFF_TTL_MS || h.entry !in s.entries)
                return@synchronized null
            AgentCameraTargetObservation(h.entry.id).also { observation ->
                s.cameraTarget = CameraTarget(observation,h,activity.ownerKey,targetOwner,launchIdentity,
                    activity,activities.getValue(activity).visibleEpoch)
            }
        }
    }

    private fun cameraTargetLocked(s: Session, activity: AgentSessionActivity,
        target: AgentCameraTargetObservation, allowPermissionReturn: Boolean = false): CameraTarget? {
        val t = s.cameraTarget ?: return null
        if (activity.role != AgentSessionActivityRole.CAMERA || t.observation !== target ||
            t.ownerKey !== activity.ownerKey) return null
        if (allowPermissionReturn && t.permissionExpected && !t.mounted) return t
        return t.takeIf { !it.permissionExpected && it.activity === activity &&
            it.epoch === activities[activity]?.visibleEpoch }
    }

    /** Before the ONE actual initial CAMERA permission request, no worker execution. */
    fun expectCameraPermissionPause(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken, target: AgentCameraTargetObservation): Boolean = synchronized(lock) {
        val s = currentLocked(activity,notice,expected) ?: return@synchronized false
        val t = cameraTargetLocked(s,activity,target) ?: return@synchronized false
        if (t.mounted || t.permissionUsed) return@synchronized false
        t.permissionUsed = true
        t.permissionExpected = true
        true
    }

    /** Only the same actual Activity owner may return from its expected initial trip.
     * A new lifecycle epoch still requires a newly minted runtime proof. */
    fun cameraPermissionReturned(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken, target: AgentCameraTargetObservation, granted: Boolean): Boolean =
        synchronized(lock) {
            val s = currentLocked(activity,notice,expected) ?: return@synchronized false
            val t = cameraTargetLocked(s,activity,target,true) ?: return@synchronized false
            if (!t.permissionExpected || t.mounted) return@synchronized false
            t.permissionExpected = false
            t.activity = activity
            t.epoch = activities.getValue(activity).visibleEpoch
            if (!granted) {
                addCameraRecipeEventLocked(s,t,AgentTimelineEvent.CAMERA_SETTINGS_UNAVAILABLE)
                s.cameraTarget = null
            }
            true
        }

    fun cameraTargetCurrent(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken, target: AgentCameraTargetObservation): Boolean = synchronized(lock) {
        val s = currentLocked(activity,notice,expected) ?: return@synchronized false
        cameraTargetLocked(s,activity,target)?.settingsUnavailable == false
    }

    private fun addCameraRecipeEventLocked(s: Session, t: CameraTarget, event: AgentTimelineEvent): Boolean {
        val entry = t.handoff.entry
        if (entry !in s.entries || entry.events.lastOrNull() == event) return false
        if (entry.events.size >= MAX_CAMERA_RECIPE_EVENTS) {
            // Preserve setup evidence. Only later fluctuating result facts may replace
            // the latest result, including the honest terminal interruption.
            if (entry.events.last() !in CAMERA_SETTINGS_EVENTS ||
                event !in CAMERA_SETTINGS_EVENTS && event != AgentTimelineEvent.LOCAL_OUTCOME_UNKNOWN)
                return false
            entry.events[entry.events.lastIndex] = event
        } else entry.events.add(event)
        return true
    }

    /** A claimed destination/permission is NOT proof the target screen really mounted. */
    fun observeCameraMounted(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken, target: AgentCameraTargetObservation): Boolean = synchronized(lock) {
        val s = currentLocked(activity,notice,expected) ?: return@synchronized false
        val t = cameraTargetLocked(s,activity,target) ?: return@synchronized false
        if (t.mounted || !addCameraRecipeEventLocked(s,t,AgentTimelineEvent.CAMERA_TARGET_MOUNTED))
            return@synchronized false
        t.mounted = true
        true
    }

    /** Actual setup stages are supplied only by the current mounted camera host.
     * The bind/apply ticket identities are observations, not permission to invoke
     * CameraX. A step announces the real workflow before its effect, never success. */
    fun recordCameraSetupStage(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken, target: AgentCameraTargetObservation,
        bindingIdentity: Any, applyIdentity: Any?, event: AgentTimelineEvent): Boolean = synchronized(lock) {
        val s = currentLocked(activity,notice,expected) ?: return@synchronized false
        val t = cameraTargetLocked(s,activity,target) ?: return@synchronized false
        if (!t.mounted || t.settingsUnavailable || t.settingsVerified || t.operation != null)
            return@synchronized false
        val previous = t.handoff.entry.events.lastOrNull()
        val sameBinding = t.setupBinding === bindingIdentity
        val sameApply = applyIdentity != null && t.setupApply === applyIdentity && sameBinding
        val valid = when (event) {
            AgentTimelineEvent.CAMERA_BIND_ATTEMPT_STARTED ->
                previous == AgentTimelineEvent.CAMERA_TARGET_MOUNTED && t.setupBinding == null &&
                    t.setupApply == null && applyIdentity == null
            AgentTimelineEvent.CAMERA_LOOK_CONFIGURE_STARTED ->
                previous == AgentTimelineEvent.CAMERA_BIND_ATTEMPT_STARTED &&
                    sameBinding && t.setupApply == null && applyIdentity == null
            AgentTimelineEvent.CAMERA_CAPABILITIES_OBSERVED ->
                previous == AgentTimelineEvent.CAMERA_LOOK_CONFIGURE_STARTED &&
                    sameBinding && t.setupApply == null && applyIdentity == null
            AgentTimelineEvent.CAMERA_ADJUSTMENT_REQUIRED ->
                previous == AgentTimelineEvent.CAMERA_CAPABILITIES_OBSERVED &&
                    sameBinding && t.setupApply == null && applyIdentity == null
            AgentTimelineEvent.CAMERA_CONTROL_RESET_STARTED ->
                previous in setOf(AgentTimelineEvent.CAMERA_CAPABILITIES_OBSERVED,
                    AgentTimelineEvent.CAMERA_ADJUSTMENT_REQUIRED) && sameBinding &&
                    t.setupApply == null && applyIdentity != null && applyIdentity !== bindingIdentity
            AgentTimelineEvent.CAMERA_ZOOM_APPLY_STARTED ->
                previous == AgentTimelineEvent.CAMERA_CONTROL_RESET_STARTED && sameApply
            AgentTimelineEvent.CAMERA_EV_APPLY_STARTED ->
                previous == AgentTimelineEvent.CAMERA_ZOOM_APPLY_STARTED && sameApply
            AgentTimelineEvent.CAMERA_READBACK_WAITING ->
                previous == AgentTimelineEvent.CAMERA_EV_APPLY_STARTED && sameApply
            else -> false
        }
        if (!valid || !addCameraRecipeEventLocked(s,t,event)) return@synchronized false
        if (event == AgentTimelineEvent.CAMERA_BIND_ATTEMPT_STARTED) t.setupBinding = bindingIdentity
        if (event == AgentTimelineEvent.CAMERA_CONTROL_RESET_STARTED) t.setupApply = applyIdentity
        true
    }

    /** The camera renderer receives one current setup entry containing typed steps
     * only. The original user command and all other conversation rows stay private. */
    fun cameraRecipeEntry(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken,target: AgentCameraTargetObservation): AgentTimelineEntry? = synchronized(lock) {
        val s = currentLocked(activity,notice,expected) ?: return@synchronized null
        val t = cameraTargetLocked(s,activity,target) ?: return@synchronized null
        val entry = t.handoff.entry
        if (!t.mounted || t.settingsUnavailable || entry !in s.entries ||
            entry.events.lastOrNull() !in CAMERA_ACTIVE_SETUP_EVENTS) return@synchronized null
        AgentTimelineEntry(entry.id,entry.kind,emptyList(),entry.events)
    }

    /** Device readback evidence is supplied only by the trusted actual camera host.
     * A matching bind/apply and actual readback stage are required for a verified/
     * partial outcome. Repeated polling is not repeated setup progress. */
    fun recordCameraTargetEvent(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken, target: AgentCameraTargetObservation, event: AgentTimelineEvent,
        bindingIdentity: Any? = null, applyIdentity: Any? = null): Boolean =
        synchronized(lock) {
            val s = currentLocked(activity,notice,expected) ?: return@synchronized false
            val t = cameraTargetLocked(s,activity,target) ?: return@synchronized false
            if (!t.mounted || t.settingsUnavailable || event !in CAMERA_SETTINGS_EVENTS ||
                bindingIdentity !== t.setupBinding || applyIdentity !== t.setupApply)
                return@synchronized false
            val unavailable = event == AgentTimelineEvent.CAMERA_SETTINGS_UNAVAILABLE
            if (!unavailable && (bindingIdentity == null || applyIdentity == null ||
                    t.handoff.entry.events.lastOrNull() !in setOf(
                        AgentTimelineEvent.CAMERA_READBACK_WAITING,AgentTimelineEvent.CAMERA_SETTINGS_PARTIAL,
                        AgentTimelineEvent.CAMERA_SETTINGS_VERIFIED))) return@synchronized false
            // Never change the live verified state without its actual ledger event.
            if (!addCameraRecipeEventLocked(s,t,event)) return@synchronized false
            t.settingsVerified = event == AgentTimelineEvent.CAMERA_SETTINGS_VERIFIED
            t.settingsUnavailable = unavailable
            true
        }

    fun acceptCameraCapture(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken, target: AgentCameraTargetObservation,
        captureIdentity: Any): AgentCameraOperationObservation? = synchronized(lock) {
        val s = currentLocked(activity,notice,expected) ?: return@synchronized null
        val t = cameraTargetLocked(s,activity,target) ?: return@synchronized null
        if (!t.settingsVerified || t.settingsUnavailable) return@synchronized null
        beginCameraOperationLocked(s,t,captureIdentity,AgentTimelineKind.CAMERA_CAPTURE,"手动拍摄本次照片")
    }

    fun acceptCameraOriginalSave(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken, target: AgentCameraTargetObservation,
        saveIdentity: Any): AgentCameraOperationObservation? = synchronized(lock) {
        val s = currentLocked(activity,notice,expected) ?: return@synchronized null
        val t = cameraTargetLocked(s,activity,target) ?: return@synchronized null
        if (t.acceptedOperations.isEmpty() || t.settingsUnavailable) return@synchronized null
        beginCameraOperationLocked(s,t,saveIdentity,AgentTimelineKind.CAMERA_ORIGINAL_SAVE,
            "手动另存本次原色照片（不保留照片或路径）")
    }

    private fun beginCameraOperationLocked(s: Session, t: CameraTarget, identity: Any,
        kind: AgentTimelineKind, label: String): AgentCameraOperationObservation? {
        if (!t.mounted || t.operation != null || t.acceptedOperations.size >= MAX_CAMERA_OPERATIONS ||
            t.acceptedOperations.containsKey(identity) || s.turn != null || s.tool != null ||
            s.nextMessageId == Long.MAX_VALUE) return null
        // Keep the one live recipe receipt even across many genuine manual captures.
        // A later actual partial readback must not retain stale verified authority
        // just because the oldest displayed entry was evicted.
        if (!trimForProtectedLocked(s,1,label.length,listOf(t.handoff.entry))) return null
        t.acceptedOperations[identity] = true
        val user = AgentSessionMessage(s.nextMessageId++,AgentSessionMessageRole.USER,
            AgentSessionMessageOrigin.TOOL_COMMAND,label)
        val entry = appendEntryLocked(s,kind,listOf(user),AgentTimelineEvent.ACCEPTED)
        return AgentCameraOperationObservation(entry.id).also {
            t.operation = CameraOperation(it,identity,entry)
        }
    }

    /** Camera may read only this active redacted operation, never the Assistant history. */
    fun cameraOperationEntry(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken, target: AgentCameraTargetObservation,
        operation: AgentCameraOperationObservation): AgentTimelineEntry? = synchronized(lock) {
        val s = currentLocked(activity,notice,expected) ?: return@synchronized null
        val t = cameraTargetLocked(s,activity,target) ?: return@synchronized null
        val op = t.operation ?: return@synchronized null
        op.entry.takeIf { op.observation === operation && it in s.entries }?.snapshot()
    }

    fun recordCameraOperationEvent(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken, target: AgentCameraTargetObservation,
        operation: AgentCameraOperationObservation, event: AgentTimelineEvent): Boolean = synchronized(lock) {
        val s = currentLocked(activity,notice,expected) ?: return@synchronized false
        val t = cameraTargetLocked(s,activity,target) ?: return@synchronized false
        val op = t.operation ?: return@synchronized false
        if (op.observation !== operation || op.entry !in s.entries ||
            op.entry.events.size >= MAX_CAMERA_EVENTS) return@synchronized false
        val previous = op.entry.events.last()
        val capture = op.entry.kind == AgentTimelineKind.CAMERA_CAPTURE
        val original = op.entry.kind == AgentTimelineKind.CAMERA_ORIGINAL_SAVE
        val beforeSave = (capture && previous == AgentTimelineEvent.CAMERA_CAPTURE_PREPARED) ||
            (original && previous == AgentTimelineEvent.ACCEPTED)
        val valid = when (event) {
            AgentTimelineEvent.CAMERA_CAPTURE_ATTEMPT_STARTED -> capture && previous == AgentTimelineEvent.ACCEPTED
            AgentTimelineEvent.CAMERA_CAPTURE_PROCESSING -> capture && previous == AgentTimelineEvent.CAMERA_CAPTURE_ATTEMPT_STARTED
            AgentTimelineEvent.CAMERA_CAPTURE_PREPARED -> capture && previous == AgentTimelineEvent.CAMERA_CAPTURE_PROCESSING
            AgentTimelineEvent.CAMERA_CAPTURE_FAILED -> capture && previous in setOf(
                AgentTimelineEvent.ACCEPTED,AgentTimelineEvent.CAMERA_CAPTURE_ATTEMPT_STARTED,
                AgentTimelineEvent.CAMERA_CAPTURE_PROCESSING)
            AgentTimelineEvent.CAMERA_RENDER_FAILED -> capture && previous == AgentTimelineEvent.CAMERA_CAPTURE_PROCESSING
            AgentTimelineEvent.CAMERA_SAVE_ATTEMPT_STARTED -> beforeSave
            AgentTimelineEvent.CAMERA_SAVE_NOT_SAVED -> beforeSave || previous == AgentTimelineEvent.CAMERA_SAVE_ATTEMPT_STARTED
            AgentTimelineEvent.CAMERA_SAVE_VERIFIED, AgentTimelineEvent.CAMERA_SAVE_UNKNOWN ->
                previous == AgentTimelineEvent.CAMERA_SAVE_ATTEMPT_STARTED
            else -> false
        }
        if (!valid) return@synchronized false
        op.entry.events.add(event)
        if (event in CAMERA_OPERATION_TERMINALS) t.operation = null
        true
    }

    fun closeCameraTarget(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken, target: AgentCameraTargetObservation): Boolean = synchronized(lock) {
        val s = currentLocked(activity,notice,expected) ?: return@synchronized false
        val t = cameraTargetLocked(s,activity,target,true) ?: return@synchronized false
        interruptCameraTargetLocked(s,t)
        true
    }

    private fun interruptCameraTargetLocked(s: Session, t: CameraTarget) {
        if (s.cameraTarget !== t) return
        s.cameraTarget = null
        val op = t.operation
        if (op != null && op.entry in s.entries && op.entry.events.size < MAX_CAMERA_EVENTS) {
            val outcome = when (op.entry.events.last()) {
                AgentTimelineEvent.ACCEPTED -> AgentTimelineEvent.CANCELLED_BEFORE_ATTEMPT
                AgentTimelineEvent.CAMERA_CAPTURE_PREPARED -> AgentTimelineEvent.CAMERA_SAVE_NOT_SAVED
                AgentTimelineEvent.CAMERA_SAVE_ATTEMPT_STARTED -> AgentTimelineEvent.CAMERA_SAVE_UNKNOWN
                else -> AgentTimelineEvent.LOCAL_OUTCOME_UNKNOWN
            }
            op.entry.events.add(outcome)
        }
        t.operation = null
        // A verified historical setting remains a verified observation, not a live
        // capability. A target lost before readback can never create a success.
        if (!t.settingsVerified && !t.settingsUnavailable && t.handoff.entry in s.entries)
            addCameraRecipeEventLocked(s,t,if (t.setupBinding != null) AgentTimelineEvent.LOCAL_OUTCOME_UNKNOWN
                else AgentTimelineEvent.CAMERA_SETTINGS_UNAVAILABLE)
    }

    /** A guided theme records four real presentation facts in addition to the existing
     * accepted/prepared, setter attempt and terminal receipt. Other tools keep their
     * original bound, and presentation milestones never authorize a physical setter. */
    private fun toolEventLimit(entry: Entry): Int =
        if (entry.kind == AgentTimelineKind.THEME &&
            AgentTimelineEvent.THEME_TARGET_MOUNTED in entry.events) MAX_GUIDED_THEME_EVENTS
        else MAX_EVENTS_PER_ENTRY

    private fun validGuidedThemeEvent(entry: Entry,event: AgentTimelineEvent): Boolean {
        val last = entry.events.last()
        if (event == AgentTimelineEvent.CANCELLED_BEFORE_ATTEMPT ||
            event == AgentTimelineEvent.LOCAL_NOT_APPLIED) {
            return entry.stage == AgentTimelineStage.PREPARED ||
                (event == AgentTimelineEvent.LOCAL_NOT_APPLIED &&
                    last == AgentTimelineEvent.LOCAL_ACTION_STARTED)
        }
        return when (last) {
            AgentTimelineEvent.THEME_TARGET_MOUNTED -> event == AgentTimelineEvent.THEME_ROW_LOCATED
            AgentTimelineEvent.THEME_ROW_LOCATED -> event == AgentTimelineEvent.THEME_MENU_OPENED
            AgentTimelineEvent.THEME_MENU_OPENED -> event == AgentTimelineEvent.THEME_OPTION_READY
            AgentTimelineEvent.THEME_OPTION_READY -> event == AgentTimelineEvent.LOCAL_ACTION_STARTED ||
                event in THEME_ALREADY_SET_EVENTS
            AgentTimelineEvent.LOCAL_ACTION_STARTED -> event in THEME_APPLIED_EVENTS ||
                event in THEME_ALREADY_SET_EVENTS || event == AgentTimelineEvent.LOCAL_OUTCOME_UNKNOWN
            else -> false
        }
    }

    private fun validToolEvent(entry: Entry, event: AgentTimelineEvent,
        preparationClaimed: Boolean): Boolean {
        val kind = entry.kind
        if (event == AgentTimelineEvent.THEME_TARGET_MOUNTED)
            return kind == AgentTimelineKind.THEME && preparationClaimed &&
                entry.events == listOf(AgentTimelineEvent.ACCEPTED,AgentTimelineEvent.PREPARED)
        if (kind == AgentTimelineKind.THEME &&
            AgentTimelineEvent.THEME_TARGET_MOUNTED in entry.events)
            return preparationClaimed && validGuidedThemeEvent(entry,event)
        if (event in THEME_GUIDED_TARGET_EVENTS) return false
        val stage = entry.stage
        val beforeAttempt = stage == AgentTimelineStage.ACCEPTED || stage == AgentTimelineStage.PREPARED
        val started = stage == AgentTimelineStage.ATTEMPT_STARTED
        val local = kind in LOCAL_TOOL_KINDS
        val remote = kind == AgentTimelineKind.SELECTED_TEXT || kind == AgentTimelineKind.CLOUD_REFINE
        return when (event) {
            AgentTimelineEvent.LOCAL_ACTION_STARTED -> local && beforeAttempt
            AgentTimelineEvent.PREPARED -> local && stage == AgentTimelineStage.ACCEPTED
            AgentTimelineEvent.HANDOFF_REQUESTED, AgentTimelineEvent.HANDOFF_FAILED -> local && started
            AgentTimelineEvent.THEME_LIGHT_APPLIED, AgentTimelineEvent.THEME_DARK_APPLIED,
            AgentTimelineEvent.THEME_SYSTEM_APPLIED -> kind == AgentTimelineKind.THEME && started
            AgentTimelineEvent.THEME_LIGHT_ALREADY_SET, AgentTimelineEvent.THEME_DARK_ALREADY_SET,
            AgentTimelineEvent.THEME_SYSTEM_ALREADY_SET -> kind == AgentTimelineKind.THEME && (beforeAttempt || started)
            AgentTimelineEvent.LOCAL_NOT_APPLIED -> local && (beforeAttempt || started)
            AgentTimelineEvent.LOCAL_OUTCOME_UNKNOWN -> local && started
            AgentTimelineEvent.LOCAL_EXPLANATION -> local && beforeAttempt
            AgentTimelineEvent.Q_EXECUTION_STARTED -> remote && stage == AgentTimelineStage.ACCEPTED
            AgentTimelineEvent.Q_TEXT_RETURNED -> kind == AgentTimelineKind.SELECTED_TEXT && started
            AgentTimelineEvent.Q_IMAGE_RESULT_REPORTED, AgentTimelineEvent.Q_UPLOAD_ACCEPTED_EDIT_UNKNOWN ->
                kind == AgentTimelineKind.CLOUD_REFINE && started
            AgentTimelineEvent.Q_NOT_SENT -> remote && (beforeAttempt || started)
            AgentTimelineEvent.Q_FAILED, AgentTimelineEvent.Q_UNKNOWN_POSSIBLE_SEND -> remote && started
            AgentTimelineEvent.PRIVACY_NOT_SENT -> kind == AgentTimelineKind.PRIVACY_NOTICE &&
                stage == AgentTimelineStage.ACCEPTED
            AgentTimelineEvent.CANCELLED_BEFORE_ATTEMPT -> beforeAttempt
            else -> false
        }
    }

    private fun interruptToolLocked(s: Session, pending: ToolPending) {
        if (s.tool !== pending) return
        s.tool = null
        val entry = pending.entry
        val event = when (entry.stage) {
            AgentTimelineStage.PREPARED -> if (pending.preparationClaimed)
                AgentTimelineEvent.CANCELLED_BEFORE_ATTEMPT else null // mere proposal remains history
            AgentTimelineStage.ATTEMPT_STARTED ->
                if (entry.kind == AgentTimelineKind.SELECTED_TEXT || entry.kind == AgentTimelineKind.CLOUD_REFINE)
                    AgentTimelineEvent.Q_UNKNOWN_POSSIBLE_SEND else AgentTimelineEvent.LOCAL_OUTCOME_UNKNOWN
            else -> AgentTimelineEvent.CANCELLED_BEFORE_ATTEMPT
        }
        if (event != null && entry.events.size < toolEventLimit(entry)) entry.events.add(event)
    }

    /** Explicit process-local opt-out. Re-enabling cannot resurrect old browsing observations. */
    fun setProactiveEnabled(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken, enabled: Boolean): Boolean = synchronized(lock) {
        val s = currentLocked(activity, notice, expected) ?: return@synchronized false
        if (activity.role != AgentSessionActivityRole.ASSISTANT && !homeVisibleLocked(activity))
            return@synchronized false
        if (proactiveEnabled != enabled) {
            proactiveEnabled = enabled
            s.browse = null
            s.samples.clear()
            s.pending = null
            s.opening = null
            s.lastSuggestedRevision = s.evidenceRevision
        }
        true
    }

    /** Called only by the actual explicitly clicked public-list result, not by a model or detail payload. */
    fun beginPublicBrowse(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken, observation: AgentPublicPostObservation): AgentPublicBrowseTicket? {
        val rawNow = readClock()
        return synchronized(lock) {
            val s = currentLocked(activity, notice, expected) ?: return@synchronized null
            if (!proactiveEnabled || !observation.valid ||
                (activity.role != AgentSessionActivityRole.PUBLIC_LIST && !homeVisibleLocked(activity)))
                return@synchronized null
            val now = clockLocked(rawNow) ?: return@synchronized null
            s.browse?.let { if (!elapsed(now,it.issuedAt,BROWSE_TTL_MS)) return@synchronized null }
            AgentPublicBrowseTicket().also {
                s.browse = BrowsePending(it, activity, activities.getValue(activity).visibleEpoch, observation, now)
            }
        }
    }

    /** Launch failure or a no-longer-visible result can consume only its own observation. */
    fun cancelPublicBrowse(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken, ticket: AgentPublicBrowseTicket): Boolean = synchronized(lock) {
        val s = currentLocked(activity, notice, expected) ?: return@synchronized false
        val b = s.browse ?: return@synchronized false
        val epoch = activities[activity]?.visibleEpoch
        if (b.ticket !== ticket ||
            !((b.source === activity && b.sourceEpoch === epoch) ||
                (b.detail === activity && b.detailEpoch === epoch))) return@synchronized false
        s.browse = null
        true
    }

    /** The exact destination really displayed the selected public post while foreground. */
    fun markPublicDetailVisible(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken, ticket: AgentPublicBrowseTicket, displayedPostId: Int): Boolean {
        val rawNow = readClock()
        return synchronized(lock) {
            val s = currentLocked(activity, notice, expected) ?: return@synchronized false
            val b = s.browse ?: return@synchronized false
            if (!proactiveEnabled || activity.role != AgentSessionActivityRole.PUBLIC_DETAIL || b.ticket !== ticket)
                return@synchronized false
            val epoch = activities.getValue(activity).visibleEpoch
            if (b.detail != null && (b.detail !== activity || b.detailEpoch !== epoch)) return@synchronized false
            val now = clockLocked(rawNow) ?: return@synchronized false
            if (elapsed(now,b.issuedAt,BROWSE_TTL_MS) || displayedPostId != b.observation.postId) {
                s.browse = null
                return@synchronized false
            }
            if (b.detail != null) return@synchronized true
            b.detail = activity
            b.detailEpoch = epoch
            b.visibleAt = now
            true
        }
    }

    /** Actual foreground dwell; each distinct public post contributes at most once in the window. */
    fun completePublicView(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken, ticket: AgentPublicBrowseTicket): Boolean {
        val rawNow = readClock()
        return synchronized(lock) {
            val s = currentLocked(activity, notice, expected) ?: return@synchronized false
            val b = s.browse ?: return@synchronized false
            if (!proactiveEnabled || b.ticket !== ticket || b.detail !== activity ||
                b.detailEpoch !== activities[activity]?.visibleEpoch) return@synchronized false
            val now = clockLocked(rawNow) ?: return@synchronized false
            if (elapsed(now,b.issuedAt,BROWSE_TTL_MS)) {
                s.browse = null
                return@synchronized false
            }
            val began = b.visibleAt ?: return@synchronized false
            if (!elapsed(now,began,MIN_DWELL_MS)) return@synchronized false
            s.browse = null // consumed even when duplicate or capacity-limited
            trimSamplesLocked(s,now)
            if (s.samples.any { it.observation.postId == b.observation.postId } ||
                s.samples.size >= MAX_PUBLIC_SAMPLES || s.evidenceRevision == Long.MAX_VALUE)
                return@synchronized false
            s.samples.addLast(Sample(b.observation,now))
            s.evidenceRevision++
            true
        }
    }

    /** Home-only local candidate: no prefetch, background notification, model call or route execution. */
    fun suggestionForHome(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken): AgentProactiveSuggestion? {
        val rawNow = readClock()
        return synchronized(lock) {
            val s = currentLocked(activity, notice, expected) ?: return@synchronized null
            if (!proactiveEnabled || !homeVisibleLocked(activity)) return@synchronized null
            val now = clockLocked(rawNow) ?: return@synchronized null
            trimSamplesLocked(s,now)
            refreshSuggestionLocked(s,now)
            s.pending?.let { return@synchronized if (s.opening == null) it.card else null }
            if (s.evidenceRevision <= s.lastSuggestedRevision ||
                s.lastSuggestionAt?.let { !elapsed(now,it,SUGGESTION_COOLDOWN_MS) } == true)
                return@synchronized null
            val candidate = chooseCandidateLocked(s) ?: return@synchronized null
            val card = AgentProactiveSuggestion(s.token,candidate.region,candidate.style,candidate.count,
                suggestionText(candidate))
            s.pending = PendingSuggestion(card,now)
            s.lastSuggestionAt = now
            s.lastSuggestedRevision = s.evidenceRevision
            card
        }
    }

    fun dismissSuggestion(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken, card: AgentProactiveSuggestion): Boolean = synchronized(lock) {
        val s = currentLocked(activity, notice, expected) ?: return@synchronized false
        if (!homeVisibleLocked(activity) || s.pending?.card !== card) return@synchronized false
        s.pending = null
        s.opening = null
        // Deliberate handling consumes all public evidence observed so far.
        s.lastSuggestedRevision = s.evidenceRevision
        true
    }

    /** Exact visible Home click claims only a local handoff; no message or request is emitted yet. */
    fun claimSuggestionOpen(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken, card: AgentProactiveSuggestion): AgentSuggestionOpenTicket? {
        val rawNow = readClock()
        return synchronized(lock) {
            val s = currentLocked(activity, notice, expected) ?: return@synchronized null
            if (!proactiveEnabled || !homeVisibleLocked(activity) || s.pending?.card !== card ||
                s.opening != null) return@synchronized null
            val now = clockLocked(rawNow) ?: return@synchronized null
            trimSamplesLocked(s,now)
            refreshSuggestionLocked(s,now)
            val p = s.pending ?: return@synchronized null
            if (p.card !== card || s.opening != null) return@synchronized null
            AgentSuggestionOpenTicket(s.token).also {
                s.opening = PendingOpen(it,p,activity,activities.getValue(activity).visibleEpoch,now)
            }
        }
    }

    /** Actual Assistant mount with the same opaque ticket/token, once. Adds only the local suggestion. */
    fun completeSuggestionOpen(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken, ticket: AgentSuggestionOpenTicket): AgentSessionMessage? {
        val rawNow = readClock()
        return synchronized(lock) {
            val s = currentLocked(activity, notice, expected) ?: return@synchronized null
            if (!proactiveEnabled || activity.role != AgentSessionActivityRole.ASSISTANT ||
                s.opening?.ticket !== ticket || ticket.conversation !== s.token) return@synchronized null
            val now = clockLocked(rawNow) ?: return@synchronized null
            trimSamplesLocked(s,now)
            refreshSuggestionLocked(s,now)
            val o = s.opening ?: return@synchronized null
            if (o.ticket !== ticket || ticket.conversation !== s.token || s.pending !== o.suggestion)
                return@synchronized null
            val message = appendLocalLocked(s, AgentSessionMessageOrigin.PUBLIC_BROWSE_SUGGESTION,
                o.suggestion.card.text) ?: return@synchronized null
            s.opening = null
            s.pending = null
            // Only the actual mounted Assistant's consumed suggestion, not a launch claim,
            // suppresses all evidence already observed up to this moment.
            s.lastSuggestedRevision = s.evidenceRevision
            message
        }
    }

    fun cancelSuggestionOpen(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken, ticket: AgentSuggestionOpenTicket): Boolean = synchronized(lock) {
        val s = currentLocked(activity, notice, expected) ?: return@synchronized false
        val o = s.opening ?: return@synchronized false
        if (!homeVisibleLocked(activity) || o.home !== activity || o.ticket !== ticket)
            return@synchronized false
        s.opening = null // preserve an otherwise current unread card
        true
    }

    private fun clearIdentityLocked() {
        session = null
        noticeKnown = false
    }

    private fun foregroundLocked(): AgentSessionActivity? {
        var one: AgentSessionActivity? = null
        for ((activity,state) in activities) if (state.phase == Phase.RESUMED) {
            if (one != null) return null // multi-resumed: conservatively ambiguous, not an action surface
            one = activity
        }
        return one
    }

    private fun currentLocked(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken? = null): Session? {
        if (!noticeKnown || terminal || notice?.valid != true || notice.terminal ||
            lastNotice?.same(notice) != true || foregroundLocked() !== activity) return null
        val s = session ?: return null
        return s.takeIf { expected == null || it.token === expected }
    }

    private fun homeVisibleLocked(activity: AgentSessionActivity): Boolean =
        activity.role == AgentSessionActivityRole.HOME && activities[activity]?.homeVisible == true

    private fun reconcileForegroundLocked() {
        val s = session ?: return
        val current = foregroundLocked()
        s.turn?.let {
            if (current !== it.activity || activities[it.activity]?.visibleEpoch !== it.epoch) interruptTurnLocked(s,it)
        }
        s.tool?.let {
            if (current !== it.activity || activities[it.activity]?.visibleEpoch !== it.epoch) interruptToolLocked(s,it)
        }
        s.queue.peekFirst()?.let { q ->
            if (current !== q.activity || activities[q.activity]?.visibleEpoch !== q.epoch) cancelWaitingLocked(s)
        }
        val ambiguous = activities.values.count { it.phase == Phase.RESUMED } > 1
        s.cameraHandoff?.let { h ->
            if (ambiguous || current != null && !(current.role == AgentSessionActivityRole.CAMERA ||
                    current === h.source && activities[current]?.visibleEpoch === h.sourceEpoch))
                s.cameraHandoff = null
        }
        s.cameraTarget?.let { t ->
            val exact = current === t.activity && activities[t.activity]?.visibleEpoch === t.epoch
            // The initial nonexecuting permission trip may stop and restart the same
            // actual Activity. Its stable owner key is not the old foreground handle.
            val expectedTrip = t.permissionExpected && !t.mounted && !ambiguous &&
                (current == null || current.role == AgentSessionActivityRole.CAMERA &&
                    current.ownerKey === t.ownerKey)
            if (ambiguous || !exact && !expectedTrip) interruptCameraTargetLocked(s,t)
        }
        s.browse?.let { b ->
            b.detail?.let { detail ->
                if (current !== detail || activities[detail]?.visibleEpoch !== b.detailEpoch) s.browse = null
            }
        }
        if (activities.values.none { it.phase in setOf(Phase.STARTED,Phase.RESUMED,Phase.PAUSED) }) {
            s.browse = null
            s.opening = null
        }
    }

    private fun appendLocalLocked(s: Session, origin: AgentSessionMessageOrigin, text: String): AgentSessionMessage? {
        // Do not insert a local greeting/suggestion between the accepted user message
        // and its ongoing operation. The actual mount may try again when it has no run.
        if (s.turn != null || s.tool != null || s.queue.isNotEmpty() || !validText(text,MAX_ASSISTANT_CHARS) ||
            s.nextMessageId == Long.MAX_VALUE) return null
        val kind = when (origin) {
            AgentSessionMessageOrigin.COLD_GREETING -> AgentTimelineKind.COLD_GREETING
            AgentSessionMessageOrigin.PUBLIC_BROWSE_SUGGESTION -> AgentTimelineKind.PUBLIC_BROWSE_SUGGESTION
            else -> return null
        }
        val message = AgentSessionMessage(s.nextMessageId++,AgentSessionMessageRole.ASSISTANT,origin,text)
        appendEntryLocked(s,kind,listOf(message),AgentTimelineEvent.LOCAL_MESSAGE)
        return message
    }

    private fun removeAgedEntryLocked(s: Session) {
        val aged = s.entries.removeFirst()
        s.messages -= aged.messages.size
        s.chars -= aged.chars
    }

    /**
     * Protect the exact active entry and every waiting entry from eviction.
     * A user may cancel and enqueue repeatedly while an earlier reply is running;
     * cancelled rows compete only with other completed history, never with the live rows.
     */
    private fun ordinaryProtectedEntries(s: Session): List<Entry> =
        listOfNotNull(s.turn?.entry) + s.queue.map { it.entry }

    private fun trimForProtectedLocked(s: Session, extraMessages: Int, extraChars: Int,
        protected: List<Entry>): Boolean {
        if (protected.any { it !in s.entries } ||
            protected.sumOf { it.messages.size } + extraMessages > MAX_MESSAGES ||
            protected.sumOf { it.chars } + extraChars > MAX_TEXT_CHARS) return false
        while (s.messages + extraMessages > MAX_MESSAGES || s.chars + extraChars > MAX_TEXT_CHARS) {
            val aged = s.entries.firstOrNull { it !in protected } ?: return false
            if (!s.entries.remove(aged)) return false
            s.messages -= aged.messages.size
            s.chars -= aged.chars
        }
        return true
    }

    /** Keep an entire visible entry together. Only accepted new entries or completed
     * real results consume capacity; no partial old record is restored or re-executed. */
    private fun appendEntryLocked(s: Session, kind: AgentTimelineKind, messages: List<AgentSessionMessage>,
        initialEvent: AgentTimelineEvent, quote: AgentMessageQuote? = null): Entry {
        val entry = Entry(messages.first().id,kind,messages,initialEvent,quote)
        while (s.entries.isNotEmpty() &&
            (s.messages + messages.size > MAX_MESSAGES || s.chars + entry.chars > MAX_TEXT_CHARS))
            removeAgedEntryLocked(s)
        s.entries.addLast(entry)
        s.messages += messages.size
        s.chars += entry.chars
        return entry
    }

    private fun appendAssistantLocked(s: Session, entry: Entry, text: String,
        origin: AgentSessionMessageOrigin): Boolean {
        if (entry !in s.entries || entry.messages.size != 1) return false
        // The caller has already cleared the exact active slot; keep its entry plus
        // every actual waiting row even though later submissions follow it.
        if (!trimForProtectedLocked(s,1,text.length,listOf(entry) + s.queue.map { it.entry })) return false
        val message = AgentSessionMessage(s.nextMessageId++,AgentSessionMessageRole.ASSISTANT,
            origin,text)
        entry.messages.add(message)
        s.messages++
        s.chars += text.length
        return true
    }

    private fun validText(text: String, limit: Int): Boolean {
        if (text.length > limit || text.isBlank() || '\u0000' in text) return false
        var i = 0
        while (i < text.length) {
            val c = text[i++]
            if (c.isHighSurrogate()) {
                if (i == text.length || !text[i++].isLowSurrogate()) return false
            } else if (c.isLowSurrogate()) return false
        }
        return true
    }

    /** Read injectable clock outside the monitor. Stale/backward observations are rejected, not reinterpreted. */
    private fun readClock(): Long? = try { elapsedMillis() } catch (_: Exception) { null }
    private fun clockLocked(now: Long?): Long? {
        if (now == null || now < 0L || lastClock?.let { now < it } == true) return null
        lastClock = now
        return now
    }
    private fun elapsed(now: Long, since: Long, duration: Long): Boolean = now >= since && now - since >= duration
    private fun trimSamplesLocked(s: Session, now: Long) {
        while (s.samples.peekFirst()?.let { elapsed(now,it.at,PUBLIC_WINDOW_MS) } == true) s.samples.removeFirst()
    }

    private fun countLocked(s: Session, region: AgentPublicRegion?, style: AgentPublicStyle?): Int =
        s.samples.count { (region == null || it.observation.region == region) &&
            (style == null || it.observation.style == style) }

    private fun refreshSuggestionLocked(s: Session, now: Long) {
        val p = s.pending
        if (p != null && (elapsed(now,p.createdAt,SUGGESTION_TTL_MS) ||
                countLocked(s,p.card.region,p.card.style) < p.card.distinctPostCount)) {
            s.pending = null
            s.opening = null
        }
        s.opening?.let { if (elapsed(now,it.issuedAt,OPEN_TTL_MS)) s.opening = null }
    }

    /** Prefer a well-supported joint public category, then region, then style; all counts are real distinct samples. */
    private fun chooseCandidateLocked(s: Session): Candidate? {
        val pairs = s.samples.mapNotNull {
            val r = it.observation.region ?: return@mapNotNull null
            val st = it.observation.style ?: return@mapNotNull null
            r to st
        }.distinct().map { (r,st) -> Candidate(r,st,countLocked(s,r,st)) }
        return pairs.filter { it.count >= MIN_MATCHES }.sortedWith(compareByDescending<Candidate> { it.count }
            .thenBy { it.region?.ordinal }.thenBy { it.style?.ordinal }).firstOrNull()
            ?: AgentPublicRegion.entries.map { Candidate(it,null,countLocked(s,it,null)) }
                .filter { it.count >= MIN_MATCHES }.maxWithOrNull(compareBy<Candidate> { it.count }
                    .thenByDescending { it.region?.ordinal })
            ?: AgentPublicStyle.entries.map { Candidate(null,it,countLocked(s,null,it)) }
                .filter { it.count >= MIN_MATCHES }.maxWithOrNull(compareBy<Candidate> { it.count }
                    .thenByDescending { it.style?.ordinal })
    }

    private fun suggestionText(candidate: Candidate): String {
        val subject = listOfNotNull(candidate.region?.label,candidate.style?.label).joinToString("")
        return "你刚才浏览了" + candidate.count + "条" + subject + "相关的公开作品。要不要一起整理拍摄思路？"
    }

    private companion object {
        const val MAX_ACTIVITIES = 16
        const val MAX_MESSAGES = 48
        const val MAX_EVENTS_PER_ENTRY = 6
        const val MAX_GUIDED_THEME_EVENTS = 8
        val THEME_GUIDED_TARGET_EVENTS = setOf(AgentTimelineEvent.THEME_TARGET_MOUNTED,
            AgentTimelineEvent.THEME_ROW_LOCATED,AgentTimelineEvent.THEME_MENU_OPENED,
            AgentTimelineEvent.THEME_OPTION_READY)
        val THEME_APPLIED_EVENTS = setOf(AgentTimelineEvent.THEME_LIGHT_APPLIED,
            AgentTimelineEvent.THEME_DARK_APPLIED,AgentTimelineEvent.THEME_SYSTEM_APPLIED)
        val THEME_ALREADY_SET_EVENTS = setOf(AgentTimelineEvent.THEME_LIGHT_ALREADY_SET,
            AgentTimelineEvent.THEME_DARK_ALREADY_SET,AgentTimelineEvent.THEME_SYSTEM_ALREADY_SET)
        const val MAX_CAMERA_EVENTS = 8
        const val MAX_CAMERA_RECIPE_EVENTS = 18
        val CAMERA_ACTIVE_SETUP_EVENTS = setOf(AgentTimelineEvent.CAMERA_BIND_ATTEMPT_STARTED,
            AgentTimelineEvent.CAMERA_LOOK_CONFIGURE_STARTED,AgentTimelineEvent.CAMERA_CONTROL_RESET_STARTED,
            AgentTimelineEvent.CAMERA_ZOOM_APPLY_STARTED,AgentTimelineEvent.CAMERA_EV_APPLY_STARTED,
            AgentTimelineEvent.CAMERA_READBACK_WAITING)
        const val MAX_CAMERA_OPERATIONS = 128
        const val CAMERA_HANDOFF_TTL_MS = 15_000L
        val CAMERA_SETTINGS_EVENTS = setOf(AgentTimelineEvent.CAMERA_SETTINGS_PARTIAL,
            AgentTimelineEvent.CAMERA_SETTINGS_VERIFIED,AgentTimelineEvent.CAMERA_SETTINGS_UNAVAILABLE)
        val CAMERA_OPERATION_TERMINALS = setOf(AgentTimelineEvent.CAMERA_CAPTURE_FAILED,
            AgentTimelineEvent.CAMERA_RENDER_FAILED,AgentTimelineEvent.CAMERA_SAVE_VERIFIED,
            AgentTimelineEvent.CAMERA_SAVE_NOT_SAVED,AgentTimelineEvent.CAMERA_SAVE_UNKNOWN)
        val NO_IMAGE_TOOL_KINDS = setOf(AgentTimelineKind.THEME,AgentTimelineKind.CAMERA_RECIPE,
            AgentTimelineKind.CAMERA_PRESET,AgentTimelineKind.APP_NAVIGATION,AgentTimelineKind.DISCOVERY)
        val LOCAL_TOOL_KINDS = NO_IMAGE_TOOL_KINDS + AgentTimelineKind.LOCAL_EDITOR
        const val MAX_TEXT_CHARS = 64 * 1024
        const val MAX_USER_CHARS = 8_000
        const val MAX_WAITING_ORDINARY = 4
        val ACK_WORDS = setOf("收到","很好","嗯","谢谢","谢谢你","明白了")
        val ACK_TRAILING_MARKS = setOf<Char?>('。','！','!','.')
        val ACK_QUESTION_CUES = setOf("吗","是否","要不要","确认","同意","授权","继续","请",
            "需要你","你想","你愿意","要我","想让我","告诉我",
            "would you","do you","can you","should i","may i","shall i","confirm","please",
            "let me know","tell me","want me to")
        const val MAX_ASSISTANT_CHARS = 16_000
        const val MAX_PUBLIC_SAMPLES = 24
        const val MIN_MATCHES = 3
        const val MIN_DWELL_MS = 700L
        const val BROWSE_TTL_MS = 20_000L
        const val OPEN_TTL_MS = 20_000L
        const val PUBLIC_WINDOW_MS = 30L * 60_000L
        const val SUGGESTION_COOLDOWN_MS = 10L * 60_000L
        const val SUGGESTION_TTL_MS = 5L * 60_000L
    }
}
