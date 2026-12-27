package com.example.mpfor200.agent.session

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

internal enum class AgentSessionActivityRole { HOME, ASSISTANT, PUBLIC_LIST, PUBLIC_DETAIL, OTHER }

/** Opaque lifecycle identity, not an Activity reference; never put into an Intent or saved state. */
internal class AgentSessionActivity internal constructor(internal val role: AgentSessionActivityRole) {
    override fun toString() = "AgentSessionActivity(redacted)"
}

internal class AgentConversationToken internal constructor() {
    override fun toString() = "AgentConversationToken(redacted)"
}

/** An observation of an already-started ordinary turn, not permission to send it. */
internal class AgentOrdinaryTurnObservation internal constructor() {
    override fun toString() = "AgentOrdinaryTurnObservation(redacted)"
}

internal enum class AgentSessionMessageRole { USER, ASSISTANT }
internal enum class AgentSessionMessageOrigin { ORDINARY, COLD_GREETING, PUBLIC_BROWSE_SUGGESTION }

internal class AgentSessionMessage internal constructor(
    val id: Long, val role: AgentSessionMessageRole, val origin: AgentSessionMessageOrigin, val text: String
) {
    override fun toString() = "AgentSessionMessage(redacted)"
}

internal class AgentConversationSnapshot internal constructor(
    val token: AgentConversationToken, messages: List<AgentSessionMessage>
) {
    val messages: List<AgentSessionMessage> = Collections.unmodifiableList(messages.toList())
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
 * Only already completed ordinary text observations enter the bounded conversation.
 * Public browse signals require an explicit public-list click, exact visible matching
 * detail and dwell. Local suggestions are generated only when Home is actually visible.
 */
internal class MainAgentSession(
    private val elapsedMillis: () -> Long = sessionMonotonicClock()
) {
    private enum class Phase { CREATED, STARTED, RESUMED, PAUSED, STOPPED }
    private class ActivityState(var phase: Phase = Phase.CREATED, var visibleEpoch: Any = Any(), var homeVisible: Boolean = false)
    private class TurnPending(val ticket: AgentOrdinaryTurnObservation, val activity: AgentSessionActivity, val epoch: Any)
    private class Entry(val messages: List<AgentSessionMessage>, val chars: Int)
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
    fun registerActivity(role: AgentSessionActivityRole): AgentSessionActivity? = synchronized(lock) {
        if (activities.size >= MAX_ACTIVITIES) return@synchronized null
        AgentSessionActivity(role).also { activities[it] = ActivityState() }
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

    /** Only the visible Assistant route reads the ordinary completed text. */
    fun conversationSnapshot(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken): AgentConversationSnapshot? = synchronized(lock) {
        if (activity.role != AgentSessionActivityRole.ASSISTANT) return@synchronized null
        val s = currentLocked(activity, notice, expected) ?: return@synchronized null
        AgentConversationSnapshot(s.token, s.entries.flatMap { it.messages })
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

    /** Observe the actual accepted ordinary no-image run. No text is held until completion; no send occurs. */
    fun observeOrdinaryStarted(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken): AgentOrdinaryTurnObservation? = synchronized(lock) {
        if (activity.role != AgentSessionActivityRole.ASSISTANT) return@synchronized null
        val s = currentLocked(activity, notice, expected) ?: return@synchronized null
        if (s.turn != null) return@synchronized null
        AgentOrdinaryTurnObservation().also {
            s.turn = TurnPending(it, activity, activities.getValue(activity).visibleEpoch)
        }
    }

    /** Observe a real completed ordinary pair. No partial/unknown/admitted-but-not-sent turn is inserted. */
    fun observeOrdinaryCompleted(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken, observation: AgentOrdinaryTurnObservation,
        userText: String, assistantText: String): Boolean = synchronized(lock) {
        val s = currentLocked(activity, notice, expected) ?: return@synchronized false
        val pending = s.turn ?: return@synchronized false
        if (pending.ticket !== observation || pending.activity !== activity ||
            pending.epoch !== activities[activity]?.visibleEpoch) return@synchronized false
        s.turn = null
        if (!validText(userText, MAX_USER_CHARS) || !validText(assistantText, MAX_ASSISTANT_CHARS) ||
            s.nextMessageId > Long.MAX_VALUE - 2L) return@synchronized false
        val a = AgentSessionMessage(s.nextMessageId++, AgentSessionMessageRole.USER,
            AgentSessionMessageOrigin.ORDINARY, userText)
        val b = AgentSessionMessage(s.nextMessageId++, AgentSessionMessageRole.ASSISTANT,
            AgentSessionMessageOrigin.ORDINARY, assistantText)
        appendEntryLocked(s, listOf(a,b))
        true
    }

    fun cancelOrdinaryObservation(activity: AgentSessionActivity, notice: AgentSessionNotice?,
        expected: AgentConversationToken, observation: AgentOrdinaryTurnObservation): Boolean = synchronized(lock) {
        val s = currentLocked(activity, notice, expected) ?: return@synchronized false
        val pending = s.turn ?: return@synchronized false
        if (pending.ticket !== observation || pending.activity !== activity) return@synchronized false
        s.turn = null
        true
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
        s.turn?.let { if (current !== it.activity || activities[it.activity]?.visibleEpoch !== it.epoch) s.turn = null }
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
        if (!validText(text,MAX_ASSISTANT_CHARS) || s.nextMessageId == Long.MAX_VALUE) return null
        val message = AgentSessionMessage(s.nextMessageId++,AgentSessionMessageRole.ASSISTANT,origin,text)
        appendEntryLocked(s,listOf(message))
        return message
    }

    private fun appendEntryLocked(s: Session, messages: List<AgentSessionMessage>) {
        val size = messages.sumOf { it.text.length }
        while (s.entries.isNotEmpty() && (s.messages + messages.size > MAX_MESSAGES || s.chars + size > MAX_TEXT_CHARS)) {
            val aged = s.entries.removeFirst()
            s.messages -= aged.messages.size
            s.chars -= aged.chars
        }
        s.entries.addLast(Entry(messages,size))
        s.messages += messages.size
        s.chars += size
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
        const val MAX_TEXT_CHARS = 64 * 1024
        const val MAX_USER_CHARS = 8_000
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
