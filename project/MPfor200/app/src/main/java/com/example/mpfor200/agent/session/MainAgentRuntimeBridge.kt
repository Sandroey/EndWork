package com.example.mpfor200.agent.session

import com.example.mpfor200.agent.photography.AgentCameraLaunchTicket
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * A read-only foreground witness for the exact consumed camera target. Worker threads
 * never enter MainAgentRuntimeBridge or touch a View/Activity. This is not a camera
 * admission: the actual host must independently check C0, OS permission and binding.
 */
internal class AgentCameraWorkerProof internal constructor(
    val conversation: AgentConversationToken,
    internal val target: AgentCameraTargetObservation,
    private val notice: AgentSessionNotice,
    private val owner: WeakReference<Any>,
    private val latestNotice: () -> AgentSessionNotice?
) {
    private val live = AtomicBoolean(true)
    fun revoke() { live.set(false) }
    fun isCurrent(): Boolean {
        if (!live.get() || owner.get() == null) { revoke(); return false }
        val actual = try { latestNotice() } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }
        if (actual == null || !notice.same(actual) || !actual.valid || actual.terminal || owner.get() == null) {
            revoke()
            return false
        }
        return live.get()
    }
    override fun toString() = "AgentCameraWorkerProof(redacted)"
}

/**
 * Process bridge for the actual Android lifecycle and redacted identity notice.
 *
 * All mutable bridge state is confined to the owner thread. The Android adapter, not a
 * model or a UI boolean, supplies lifecycle events and reads the latest actual notice.
 * The only exported signal is a wake-up identity, never a message, account or grant.
 * A surface is valid only during its exact foreground epoch; stopping and returning to
 * an Activity can retain the conversation, but cannot retain its old surface.
 */
internal class MainAgentRuntimeBridge(
    private val onOwnerThread: () -> Boolean,
    private val latestNotice: () -> AgentSessionNotice?,
    elapsedMillis: (() -> Long)? = null
) {
    private enum class Phase { CREATED, STARTED, RESUMED, PAUSED, STOPPED }

    private class Entry(owner: Any, val role: AgentSessionActivityRole) {
        val owner = WeakReference(owner)
        val ownerKey = Any()
        var phase = Phase.CREATED
        var activity: AgentSessionActivity? = null
        var surface: ForegroundSurface? = null
        var homeVisible = false
    }

    private val session = if (elapsedMillis == null) MainAgentSession() else MainAgentSession(elapsedMillis)
    private val entries = ArrayList<Entry>()
    private var lastRead: AgentSessionNotice? = null
    private var acceptedNotice: AgentSessionNotice? = null
    private var trackingLost = false
    private var callDepth = 0
    private var changed = false
    private val mutableChanges = MutableStateFlow<Any>(Any())
    val changes: StateFlow<Any> = mutableChanges.asStateFlow()

    // Stopped Activities keep only weak bookkeeping; the core's bounded active handles
    // are released until a fresh actual start. If even tracking overflows, do not infer
    // a foreground owner from a partial set of Activities.
    private companion object { const val MAX_TRACKED_ACTIVITIES = 64 }

    fun activityCreated(owner: Any, role: AgentSessionActivityRole): Boolean = lifecycle(false) {
        val existing = find(owner)
        if (existing != null) return@lifecycle existing.role == role
        if (entries.size >= MAX_TRACKED_ACTIVITIES) {
            loseTracking()
            return@lifecycle false
        }
        entries.add(Entry(owner, role))
        signal()
        true
    }

    fun activityStarted(owner: Any): Boolean = lifecycle(false) {
        val entry = find(owner) ?: return@lifecycle false
        if (entry.phase == Phase.STARTED || entry.phase == Phase.RESUMED || entry.phase == Phase.PAUSED)
            return@lifecycle true
        val handle = session.registerActivity(entry.role,entry.ownerKey)
        if (handle == null) {
            loseTracking()
            return@lifecycle false
        }
        entry.activity = handle
        if (!session.activityStarted(handle)) {
            loseTracking()
            return@lifecycle false
        }
        entry.phase = Phase.STARTED
        signal()
        true
    }

    fun activityResumed(owner: Any): Boolean = lifecycle(false) {
        val entry = find(owner) ?: return@lifecycle false
        if (entry.phase == Phase.RESUMED) return@lifecycle true
        if (entry.phase != Phase.STARTED && entry.phase != Phase.PAUSED) return@lifecycle false
        val handle = entry.activity ?: return@lifecycle false
        // Before accepting a second genuinely resumed Activity, revoke any old
        // camera worker witness without waiting for the subsequent lifecycle reconciliation.
        entries.forEach { if (it !== entry) it.surface?.revokeCameraProof() }
        if (!session.activityResumed(handle)) {
            loseTracking()
            return@lifecycle false
        }
        entry.phase = Phase.RESUMED
        reconcileSurfaces()
        signal()
        true
    }

    fun activityPaused(owner: Any): Boolean = lifecycle(false) {
        val entry = find(owner) ?: return@lifecycle false
        if (entry.phase == Phase.PAUSED) return@lifecycle true
        if (entry.phase != Phase.RESUMED) return@lifecycle false
        val handle = entry.activity ?: return@lifecycle false
        entry.surface?.revokeCameraProof()
        if (!session.activityPaused(handle)) {
            loseTracking()
            return@lifecycle false
        }
        entry.phase = Phase.PAUSED
        // Clear Home AFTER pause, not while visible: a genuine pending Home click can
        // still be completed by its matching Assistant mount across the activity handoff.
        revokeSurface(entry)
        reconcileSurfaces()
        signal()
        true
    }

    fun activityStopped(owner: Any): Boolean = lifecycle(false) {
        val entry = find(owner) ?: return@lifecycle false
        if (entry.phase == Phase.STOPPED) return@lifecycle true
        if (entry.phase == Phase.CREATED) return@lifecycle false
        val handle = entry.activity ?: return@lifecycle false
        entry.surface?.revokeCameraProof()
        if (!session.activityStopped(handle)) {
            loseTracking()
            return@lifecycle false
        }
        entry.phase = Phase.STOPPED
        revokeSurface(entry)
        session.activityDestroyed(handle)
        entry.activity = null
        reconcileSurfaces()
        signal()
        true
    }

    fun activityDestroyed(owner: Any): Boolean = lifecycle(false) {
        val entry = find(owner) ?: return@lifecycle false
        entry.surface?.revokeCameraProof()
        session.cameraOwnerDestroyed(entry.ownerKey)
        entries.remove(entry)
        entry.surface = null
        entry.activity?.let { session.activityDestroyed(it) }
        entry.activity = null
        reconcileSurfaces()
        signal()
        true
    }

    /** A flow emission is merely a wake. Never trust the emitted value over the actual getter. */
    fun noticeChanged() {
        lifecycle(Unit) { }
    }

    fun foregroundSurface(owner: Any): ForegroundSurface? = onOwner(null) {
        pruneCollected()
        val before = refreshNotice() ?: return@onOwner null
        val entry = soleResumed() ?: return@onOwner null
        if (entry.owner.get() !== owner) return@onOwner null
        val handle = entry.activity ?: return@onOwner null
        if (session.conversationToken(handle, before) == null) return@onOwner null
        val surface = entry.surface ?: ForegroundSurface(this, handle).also { entry.surface = it }
        // The actual notice can change on another thread during an observation.
        if (!before.same(refreshNotice()) || soleResumed()?.surface !== surface) null else surface
    }

    /**
     * Future UI uses this exact, ephemeral foreground surface, never the process's
     * mutable session directly. It contains no Android Activity (even weakly), account
     * credential, private image or action capability. Every method rechecks the real
     * current notice and the exact current lifecycle before returning data.
     */
    internal class ForegroundSurface internal constructor(
        private val bridge: MainAgentRuntimeBridge,
        internal val handle: AgentSessionActivity
    ) {
        // Accessed only by the owner-thread bridge; the proof itself is worker-safe.
        internal var cameraWorkerProof: AgentCameraWorkerProof? = null
        internal fun revokeCameraProof(clear: Boolean = false) {
            cameraWorkerProof?.revoke()
            if (clear) cameraWorkerProof = null
        }

        fun conversationToken(): AgentConversationToken? =
            bridge.read(this, null) { activity, notice -> conversationToken(activity, notice) }

        fun conversationSnapshot(expected: AgentConversationToken): AgentConversationSnapshot? =
            bridge.read(this, null) { activity, notice -> conversationSnapshot(activity, notice, expected) }

        fun setHomeSurfaceVisible(visible: Boolean): Boolean = bridge.setHomeVisible(this, visible)

        fun newConversation(expected: AgentConversationToken): AgentConversationToken? =
            bridge.mutate(this, null, { it != null }) { activity, notice -> newConversation(activity, notice, expected) }

        fun claimColdGreeting(expected: AgentConversationToken): AgentSessionMessage? =
            bridge.mutate(this, null, { it != null }) { activity, notice -> claimColdGreeting(activity, notice, expected) }

        fun observeOrdinaryStarted(expected: AgentConversationToken, userText: String,
            quote: AgentQuoteSelection? = null): AgentOrdinaryTurnObservation? =
            bridge.mutate(this, null, { it != null }) { activity, notice ->
                observeOrdinaryStarted(activity,notice,expected,userText,quote)
            }

        fun enqueueOrdinary(expected: AgentConversationToken, userText: String): AgentQueuedOrdinaryObservation? =
            bridge.mutate(this,null,{ it != null }) { activity,notice ->
                enqueueOrdinary(activity,notice,expected,userText)
            }

        fun promoteQueuedOrdinary(expected: AgentConversationToken, exactQueued: AgentQueuedOrdinaryObservation,
            userText: String): AgentOrdinaryTurnObservation? =
            bridge.mutate(this,null,{ it != null }) { activity,notice ->
                promoteQueuedOrdinary(activity,notice,expected,exactQueued,userText)
            }

        fun cancelQueuedOrdinary(expected: AgentConversationToken, exactQueued: AgentQueuedOrdinaryObservation): Boolean =
            bridge.mutate(this,false,{ it }) { activity,notice ->
                cancelQueuedOrdinary(activity,notice,expected,exactQueued)
            }

        fun cancelWaitingOrdinary(expected: AgentConversationToken): Int =
            bridge.mutate(this,0,{ it > 0 }) { activity,notice -> cancelWaitingOrdinary(activity,notice,expected) }

        fun acknowledgeOrdinary(expected: AgentConversationToken, userText: String): Boolean =
            bridge.mutate(this,false,{ it }) { activity,notice -> acknowledgeOrdinary(activity,notice,expected,userText) }

        fun markOrdinaryAttemptStarted(expected: AgentConversationToken, observation: AgentOrdinaryTurnObservation): Boolean =
            bridge.mutate(this,false,{ it }) { activity,notice ->
                markOrdinaryAttemptStarted(activity,notice,expected,observation)
            }

        fun observeOrdinaryCompleted(expected: AgentConversationToken, observation: AgentOrdinaryTurnObservation,
            userText: String, assistantText: String): Boolean =
            bridge.completeOrdinary(this,expected,observation,userText,assistantText,visibleOnly = false)

        fun observeOrdinaryVisibleOnly(expected: AgentConversationToken, observation: AgentOrdinaryTurnObservation,
            userText: String, assistantText: String): Boolean =
            bridge.completeOrdinary(this,expected,observation,userText,assistantText,visibleOnly = true)

        fun observeOrdinaryFailed(expected: AgentConversationToken, observation: AgentOrdinaryTurnObservation): Boolean =
            bridge.mutate(this,false,{ it }) { activity,notice ->
                observeOrdinaryFailed(activity,notice,expected,observation)
            }

        fun cancelOrdinaryObservation(expected: AgentConversationToken, observation: AgentOrdinaryTurnObservation): Boolean =
            bridge.mutate(this, false, { it }) { activity, notice -> cancelOrdinaryObservation(activity, notice, expected, observation) }

        fun observeNoImageToolAccepted(expected: AgentConversationToken, kind: AgentTimelineKind,
            visibleUserText: String): AgentToolObservation? =
            bridge.mutate(this,null,{ it != null }) { activity,notice ->
                observeNoImageToolAccepted(activity,notice,expected,kind,visibleUserText)
            }

        fun observeProtectedToolAccepted(expected: AgentConversationToken, kind: AgentTimelineKind): AgentToolObservation? =
            bridge.mutate(this,null,{ it != null }) { activity,notice ->
                observeProtectedToolAccepted(activity,notice,expected,kind)
            }

        fun beginLocalActionPreparation(expected: AgentConversationToken, observation: AgentToolObservation): Boolean =
            bridge.mutate(this,false,{ it }) { activity,notice ->
                beginLocalActionPreparation(activity,notice,expected,observation)
            }

        fun activeLocalToolEntry(expected: AgentConversationToken,
            observation: AgentToolObservation): AgentVisibleTimelineEntry? =
            bridge.read(this,null) { activity,notice ->
                activeLocalToolEntry(activity,notice,expected,observation)?.let(MainAgentPresentation::visibleEntry)
            }

        fun recordToolEvent(expected: AgentConversationToken, observation: AgentToolObservation,
            event: AgentTimelineEvent): Boolean =
            bridge.mutate(this,false,{ it }) { activity,notice ->
                recordToolEvent(activity,notice,expected,observation,event)
            }

        fun recordCameraHandoffRequested(expected: AgentConversationToken, observation: AgentToolObservation,
            exactTicket: AgentCameraLaunchTicket): Boolean =
            bridge.mutate(this,false,{ it }) { activity,notice ->
                recordCameraHandoffRequested(activity,notice,expected,observation,exactTicket)
            }

        fun claimCameraTarget(expected: AgentConversationToken, sourceHandoffIdentity: AgentCameraLaunchTicket,
            launchIdentity: Any, targetOwner: Any): AgentCameraTargetObservation? =
            bridge.mutate(this,null,{ it != null }) { activity,notice ->
                claimCameraTarget(activity,notice,expected,sourceHandoffIdentity,launchIdentity,targetOwner)
            }

        fun expectCameraPermissionPause(expected: AgentConversationToken, target: AgentCameraTargetObservation): Boolean =
            bridge.mutate(this,false,{ it }) { activity,notice ->
                expectCameraPermissionPause(activity,notice,expected,target).also {
                    if (it) this@ForegroundSurface.revokeCameraProof(clear = true)
                }
            }

        fun cameraPermissionReturned(expected: AgentConversationToken, target: AgentCameraTargetObservation,
            granted: Boolean): Boolean = bridge.mutate(this,false,{ it }) { activity,notice ->
                cameraPermissionReturned(activity,notice,expected,target,granted)
            }

        fun captureCameraWorkerReadProof(expected: AgentConversationToken,
            target: AgentCameraTargetObservation): AgentCameraWorkerProof? =
            bridge.cameraWorkerProof(this,expected,target)

        fun observeCameraMounted(expected: AgentConversationToken, target: AgentCameraTargetObservation): Boolean =
            bridge.mutate(this,false,{ it }) { activity,notice -> observeCameraMounted(activity,notice,expected,target) }

        fun recordCameraSetupStage(expected: AgentConversationToken,target: AgentCameraTargetObservation,
            bindingIdentity: Any,applyIdentity: Any?,event: AgentTimelineEvent): Boolean =
            bridge.mutate(this,false,{ it }) { activity,notice ->
                recordCameraSetupStage(activity,notice,expected,target,bindingIdentity,applyIdentity,event)
            }

        fun cameraRecipeEntry(expected: AgentConversationToken,
            target: AgentCameraTargetObservation): AgentVisibleTimelineEntry? =
            bridge.read(this,null) { activity,notice ->
                cameraRecipeEntry(activity,notice,expected,target)?.let(MainAgentPresentation::visibleEntry)
            }

        fun recordCameraTargetEvent(expected: AgentConversationToken, target: AgentCameraTargetObservation,
            event: AgentTimelineEvent,bindingIdentity: Any? = null,applyIdentity: Any? = null): Boolean =
            bridge.mutate(this,false,{ it }) { activity,notice ->
                recordCameraTargetEvent(activity,notice,expected,target,event,bindingIdentity,applyIdentity).also {
                    if (it && event == AgentTimelineEvent.CAMERA_SETTINGS_UNAVAILABLE)
                        this@ForegroundSurface.revokeCameraProof()
                }
            }

        fun acceptCameraCapture(expected: AgentConversationToken, target: AgentCameraTargetObservation,
            captureIdentity: Any): AgentCameraOperationObservation? =
            bridge.mutate(this,null,{ it != null }) { activity,notice ->
                acceptCameraCapture(activity,notice,expected,target,captureIdentity)
            }

        fun acceptCameraOriginalSave(expected: AgentConversationToken, target: AgentCameraTargetObservation,
            saveIdentity: Any): AgentCameraOperationObservation? =
            bridge.mutate(this,null,{ it != null }) { activity,notice ->
                acceptCameraOriginalSave(activity,notice,expected,target,saveIdentity)
            }

        fun cameraOperationEntry(expected: AgentConversationToken, target: AgentCameraTargetObservation,
            operation: AgentCameraOperationObservation): AgentVisibleTimelineEntry? =
            bridge.read(this,null) { activity,notice ->
                cameraOperationEntry(activity,notice,expected,target,operation)?.let(MainAgentPresentation::visibleEntry)
            }

        fun recordCameraOperationEvent(expected: AgentConversationToken, target: AgentCameraTargetObservation,
            operation: AgentCameraOperationObservation, event: AgentTimelineEvent): Boolean =
            bridge.mutate(this,false,{ it }) { activity,notice ->
                recordCameraOperationEvent(activity,notice,expected,target,operation,event)
            }

        fun closeCameraTarget(expected: AgentConversationToken, target: AgentCameraTargetObservation): Boolean =
            bridge.mutate(this,false,{ it }) { activity,notice ->
                closeCameraTarget(activity,notice,expected,target).also {
                    if (it) this@ForegroundSurface.revokeCameraProof()
                }
            }

        fun setProactiveEnabled(expected: AgentConversationToken, enabled: Boolean): Boolean =
            bridge.mutate(this, false, { it }) { activity, notice -> setProactiveEnabled(activity, notice, expected, enabled) }

        fun beginPublicBrowse(expected: AgentConversationToken, observation: AgentPublicPostObservation): AgentPublicBrowseTicket? =
            bridge.mutate(this, null, { it != null }) { activity, notice -> beginPublicBrowse(activity, notice, expected, observation) }

        fun markPublicDetailVisible(expected: AgentConversationToken, ticket: AgentPublicBrowseTicket, displayedPostId: Int): Boolean =
            bridge.mutate(this, false, { it }) { activity, notice -> markPublicDetailVisible(activity, notice, expected, ticket, displayedPostId) }

        fun completePublicView(expected: AgentConversationToken, ticket: AgentPublicBrowseTicket): Boolean =
            bridge.mutate(this, false, { it }) { activity, notice -> completePublicView(activity, notice, expected, ticket) }

        fun cancelPublicBrowse(expected: AgentConversationToken, ticket: AgentPublicBrowseTicket): Boolean =
            bridge.mutate(this, false, { it }) { activity, notice -> cancelPublicBrowse(activity, notice, expected, ticket) }

        fun suggestionForHome(expected: AgentConversationToken): AgentProactiveSuggestion? =
            bridge.read(this, null) { activity, notice -> suggestionForHome(activity, notice, expected) }

        fun dismissSuggestion(expected: AgentConversationToken, card: AgentProactiveSuggestion): Boolean =
            bridge.mutate(this, false, { it }) { activity, notice -> dismissSuggestion(activity, notice, expected, card) }

        fun claimSuggestionOpen(expected: AgentConversationToken, card: AgentProactiveSuggestion): AgentSuggestionOpenTicket? =
            bridge.mutate(this, null, { it != null }) { activity, notice -> claimSuggestionOpen(activity, notice, expected, card) }

        fun completeSuggestionOpen(expected: AgentConversationToken, ticket: AgentSuggestionOpenTicket): AgentSessionMessage? =
            bridge.mutate(this, null, { it != null }) { activity, notice -> completeSuggestionOpen(activity, notice, expected, ticket) }

        fun cancelSuggestionOpen(expected: AgentConversationToken, ticket: AgentSuggestionOpenTicket): Boolean =
            bridge.mutate(this, false, { it }) { activity, notice -> cancelSuggestionOpen(activity, notice, expected, ticket) }

        override fun toString() = "MainAgentForegroundSurface(redacted)"
    }

    private fun cameraWorkerProof(surface: ForegroundSurface, expected: AgentConversationToken,
        target: AgentCameraTargetObservation): AgentCameraWorkerProof? = access(surface,null) { entry,notice ->
        if (entry.role != AgentSessionActivityRole.CAMERA ||
            !session.cameraTargetCurrent(surface.handle,notice,expected,target)) return@access null
        val previous = surface.cameraWorkerProof
        if (previous != null) return@access previous.takeIf {
            it.target === target && it.conversation === expected && it.isCurrent()
        }
        AgentCameraWorkerProof(expected,target,notice,entry.owner,latestNotice).also {
            surface.cameraWorkerProof = it
        }.takeIf { it.isCurrent() }
    }

    private fun setHomeVisible(surface: ForegroundSurface, visible: Boolean): Boolean =
        access(surface, false) { entry, _ ->
            if (entry.role != AgentSessionActivityRole.HOME) return@access false
            // A stable Compose visibility observation must not generate another wake.
            if (entry.homeVisible == visible) return@access true
            if (!session.setHomeSurfaceVisible(surface.handle, visible)) return@access false
            entry.homeVisible = visible
            signal()
            true
        }

    private fun completeOrdinary(surface: ForegroundSurface, expected: AgentConversationToken,
        observation: AgentOrdinaryTurnObservation, userText: String, assistantText: String,
        visibleOnly: Boolean): Boolean =
        access(surface,false) { _,notice ->
            val before = session.conversationSnapshot(surface.handle,notice,expected)?.entries
                ?.firstOrNull { it.id == observation.entryId }
            val result = if (visibleOnly)
                session.observeOrdinaryVisibleOnly(surface.handle,notice,expected,observation,userText,assistantText)
            else session.observeOrdinaryCompleted(surface.handle,notice,expected,observation,userText,assistantText)
            val after = session.conversationSnapshot(surface.handle,notice,expected)?.entries
                ?.firstOrNull { it.id == observation.entryId }
            // Invalid actual terminal text settles as FAILED rather than accepting it or
            // losing the user's command. Wake for that change too, not stale/duplicate results.
            if (result || (before != null && after != null && after.id == before.id && after.stage != before.stage)) signal()
            result
        }

    private fun <T> read(surface: ForegroundSurface, fallback: T,
        block: MainAgentSession.(AgentSessionActivity, AgentSessionNotice) -> T): T =
        access(surface, fallback) { _, notice -> session.block(surface.handle, notice) }

    private fun <T> mutate(surface: ForegroundSurface, fallback: T, didChange: (T) -> Boolean,
        block: MainAgentSession.(AgentSessionActivity, AgentSessionNotice) -> T): T =
        access(surface, fallback) { _, notice ->
            session.block(surface.handle, notice).also { if (didChange(it)) signal() }
        }

    private fun <T> access(surface: ForegroundSurface, fallback: T,
        block: (Entry, AgentSessionNotice) -> T): T = onOwner(fallback) {
        pruneCollected()
        val before = refreshNotice() ?: return@onOwner fallback
        val entry = soleResumed() ?: return@onOwner fallback
        if (entry.surface !== surface || entry.activity !== surface.handle) return@onOwner fallback
        val result = block(entry, before)
        // Invalidate old results as well as future entry if identity changed mid-call.
        if (!before.same(refreshNotice()) || soleResumed()?.surface !== surface) fallback else result
    }

    private fun <T> lifecycle(fallback: T, block: () -> T): T = onOwner(fallback) {
        pruneCollected()
        refreshNotice()
        if (trackingLost) fallback else block()
    }

    private fun <T> onOwner(fallback: T, block: () -> T): T {
        if (!onOwnerThread()) return fallback
        callDepth++
        return try { block() } finally {
            callDepth--
            if (callDepth == 0 && changed) {
                changed = false
                // Deliver only after the state is coherent; collectors may be reentrant.
                mutableChanges.value = Any()
            }
        }
    }

    private fun signal() { changed = true }

    private fun refreshNotice(): AgentSessionNotice? {
        if (trackingLost) return null
        val actual = try { latestNotice() } catch (_: Exception) { null }
        val same = (lastRead == null && actual == null) || lastRead?.same(actual) == true
        val previouslyAccepted = acceptedNotice != null
        if (!same) entries.forEach { it.surface?.revokeCameraProof() }
        val accepted = session.observeNotice(actual)
        if (!same || accepted != previouslyAccepted) {
            entries.forEach(::revokeSurface)
            signal()
        }
        lastRead = actual
        acceptedNotice = if (accepted) actual else null
        return acceptedNotice
    }

    private fun find(owner: Any): Entry? = entries.firstOrNull { it.owner.get() === owner }

    private fun soleResumed(): Entry? =
        if (trackingLost) null else entries.singleOrNull { it.phase == Phase.RESUMED }?.takeIf { it.owner.get() != null }

    private fun revokeSurface(entry: Entry) {
        entry.surface?.revokeCameraProof()
        entry.surface = null
        if (entry.homeVisible) {
            entry.activity?.let { session.setHomeSurfaceVisible(it, false) }
            entry.homeVisible = false
        }
    }

    private fun reconcileSurfaces() {
        val sole = soleResumed()
        entries.forEach { if (it !== sole) revokeSurface(it) }
    }

    private fun pruneCollected() {
        if (trackingLost) return
        val iterator = entries.iterator()
        var removed = false
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.owner.get() == null) {
                entry.surface?.revokeCameraProof()
                session.cameraOwnerDestroyed(entry.ownerKey)
                entry.surface = null
                entry.activity?.let { session.activityDestroyed(it) }
                entry.activity = null
                iterator.remove()
                removed = true
            }
        }
        if (removed) {
            reconcileSurfaces()
            signal()
        }
    }

    private fun loseTracking() {
        trackingLost = true
        entries.forEach { entry ->
            entry.surface?.revokeCameraProof()
            entry.surface = null
            entry.activity?.let { session.activityDestroyed(it) }
            entry.activity = null
        }
        entries.clear()
        session.observeNotice(null)
        acceptedNotice = null
        lastRead = null
        signal()
    }
}
