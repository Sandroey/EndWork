package com.example.mpfor200.agent.photography

import com.example.mpfor200.agent.consent.AgentPageAdmission
import com.example.mpfor200.agent.consent.AgentPageAdmissionLease
import com.example.mpfor200.agent.consent.AgentPageNotice
import com.example.mpfor200.agent.orchestration.MainCameraProposal
import com.example.mpfor200.agent.orchestration.MainIntentContext
import java.util.UUID
import java.lang.ref.WeakReference

/** A click-bound opaque transfer handle, not a camera or remote authorization. */
internal class AgentCameraLaunchTicket internal constructor() {
    override fun toString() = "AgentCameraLaunchTicket(redacted)"
}

/** A consumed, local-only recipe session for one exact target owner. This is not a
 * device capability, capture receipt, permission grant, Q authority or persisted task.
 * The target adapter must additionally enforce its actual foreground, Camera permission,
 * device binding/readback and manual shutter for all capture/save effects. */
internal class AgentCameraRecipeSession internal constructor(
    val recipe: AgentCameraRecipe,
    val launchIdentity: Any,
    internal val sourceHandoffIdentity: AgentCameraLaunchTicket, // observation correlation only
    internal val targetOwner: Any,
    internal val notice: AgentPageNotice,
    internal val conversation: Any
) {
    override fun toString() = "AgentCameraRecipeSession(redacted)"
}

/**
 * A single memory-only transfer registry. The actual source composition supplies the
 * displayed card and live MainIntentContext, real U0 page admission/lease and current
 * UserManager notice; its click/departure/startActivity calls run synchronously on the
 * main thread. The actual target supplies an independently observed current conversation,
 * current notice, opaque target owner and exact fresh CameraActivity launch shape.
 *
 * No Android dependency, raw text, URL, credentials, file, persisted task, network,
 * hardware access or remote grant. One exact submitted request identity can prepare once;
 * the only serialized value is a short-lived random nonce. Older cancellation/target
 * callbacks cannot change a replacement. Source composition retains its pending ticket
 * and synchronously cancels that exact ticket BEFORE a genuine later resume/new request,
 * source/reset/account change or close. Only the expected single departure's normal
 * PAUSE/STOP retain it. A current U0 check alone does not prove historical no-reentry.
 * A consumed session can outlive the nonce TTL
 * only until its real target lifecycle/notice/conversation is invalidated.
 */
internal class AgentCameraLaunchRegistry(
    private val monotonicMillis: () -> Long = { System.nanoTime() / 1_000_000L }
) {
    private enum class Phase { PREPARED, DEPARTURE_AUTHORIZED, DISPATCHED }

    private class Pending(
        val ticket: AgentCameraLaunchTicket,
        val nonce: String,
        val proposal: MainCameraProposal,
        val admission: AgentPageAdmission,
        val lease: AgentPageAdmissionLease,
        val notice: AgentPageNotice,
        val issuedAt: Long,
        var phase: Phase = Phase.PREPARED
    )

    private val lock = Any()
    private var pending: Pending? = null
    private var active: AgentCameraRecipeSession? = null
    // Exact opaque submitted request identity, NOT a possibly re-minted card, equals(),
    // text or a bounded eviction. Retain a weak key while any actual scope/card can still
    // hold that identity strongly. Released identities can never be replayed by reference.
    private val issuedRequests = ArrayList<WeakReference<Any>>()
    private fun wasIssuedLocked(requestIdentity: Any): Boolean {
        issuedRequests.removeAll { it.get() == null }
        return issuedRequests.any { it.get() === requestIdentity }
    }

    private fun now(): Long? = try { monotonicMillis() } catch (_: Exception) { null }
    private fun fresh(p: Pending, time: Long?): Boolean =
        time != null && time >= p.issuedAt && time - p.issuedAt in 0L..TTL_MILLIS
    private fun sameNotice(a: AgentPageNotice, b: AgentPageNotice?): Boolean =
        a.valid && !a.terminal && b?.valid == true && !b.terminal && a.same(b)

    private fun sourceCurrent(
        proposal: MainCameraProposal, displayed: MainCameraProposal?, current: MainIntentContext,
        admission: AgentPageAdmission, lease: AgentPageAdmissionLease, notice: AgentPageNotice?
    ): Boolean = displayed === proposal && notice?.valid == true && !notice.terminal &&
        proposal.scope.notice === notice.reference && proposal.canOfferHandoff(current) &&
        admission.verify(lease,proposal.scope.page,notice)

    /** The actual explicit user click must still own the exact displayed proposal and U0 lease. */
    fun prepareClick(
        proposal: MainCameraProposal, displayedProposal: MainCameraProposal?, current: MainIntentContext,
        sourceAdmission: AgentPageAdmission, sourceLease: AgentPageAdmissionLease, notice: AgentPageNotice?
    ): AgentCameraLaunchTicket? {
        val nonce = UUID.randomUUID().toString()
        return synchronized(lock) {
            val time = now() ?: return@synchronized null
            if (wasIssuedLocked(proposal.scope.requestIdentity) ||
                !sourceCurrent(proposal,displayedProposal,current,sourceAdmission,sourceLease,notice))
                return@synchronized null
            val ticket = AgentCameraLaunchTicket()
            // Only a new exact accepted current foreground click can supersede old state.
            // A stale/duplicate caller above cannot retire another pending or active target.
            issuedRequests += WeakReference(proposal.scope.requestIdentity)
            active = null
            pending = Pending(ticket,nonce,proposal,sourceAdmission,sourceLease,requireNotNull(notice),time)
            ticket
        }
    }

    /**
     * Recheck on the actual source main thread and deliberately leave the U0 route NOW.
     * This is not mere observation of a revoked/paused lease. After it wins, the actual
     * caller must synchronously revoke its Q/presentation state with departAgentSurface,
     * then call dispatchAfterDeparture without suspending or re-entering the source route.
     */
    fun authorizeDeparture(ticket: AgentCameraLaunchTicket, displayedProposal: MainCameraProposal?,
        current: MainIntentContext, notice: AgentPageNotice?): Boolean {
        return synchronized(lock) {
            val time = now()
            val p = pending ?: return@synchronized false
            if (p.ticket !== ticket || p.phase != Phase.PREPARED) return@synchronized false
            if (!fresh(p,time) || !sameNotice(p.notice,notice) ||
                !sourceCurrent(p.proposal,displayedProposal,current,p.admission,p.lease,notice) ||
                !p.admission.leaveRoute(p.proposal.scope.page) ||
                !p.lease.isRevoked() || p.admission.isCurrent(p.lease)) {
                pending = null
                return@synchronized false
            }
            p.phase = Phase.DEPARTURE_AUTHORIZED
            true
        }
    }

    /** The source leaves first; then get the fixed Activity extra once. A failed actual
     * startActivity must cancel this exact ticket. No automatic retry or old lease recovery. */
    fun dispatchAfterDeparture(ticket: AgentCameraLaunchTicket, notice: AgentPageNotice?,
        currentConversation: Any?): String? {
        return synchronized(lock) {
            val time = now()
            val p = pending ?: return@synchronized null
            if (p.ticket !== ticket || p.phase != Phase.DEPARTURE_AUTHORIZED) return@synchronized null
            if (!fresh(p,time) || !sameNotice(p.notice,notice) ||
                p.proposal.scope.conversation !== currentConversation ||
                !sourceStillDeparted(p,notice)) {
                pending = null
                return@synchronized null
            }
            p.phase = Phase.DISPATCHED
            p.nonce
        }
    }

    // This is a current-state check, not historical lifecycle proof. U0 acquire may
    // return/create a new foreground admission only if the source really resumed;
    // never return/transfer that lease. The actual source's exact cancel BEFORE any
    // later resume/close/reset/change is necessary to reject even resume->pause ABA.
    private fun sourceStillDeparted(p: Pending, notice: AgentPageNotice?): Boolean =
        p.lease.isRevoked() && !p.admission.isCurrent(p.lease) &&
            p.admission.acquire(p.proposal.scope.page,notice) == null

    /** Source integration must call this on its exact pending ticket BEFORE genuine
     * later resume/new request/source/reset/account change/close (NOT the routine
     * expected departure PAUSE/STOP). Cannot clear a newer click or consumed target. */
    fun cancel(ticket: AgentCameraLaunchTicket): Boolean = synchronized(lock) {
        if (pending?.ticket !== ticket) return@synchronized false
        pending = null
        true
    }

    /**
     * Sole actual entry for the explicit recipe route, on the actual target RESUMED. The caller must first reject old
     * task/mixed extras, use real savedInstanceState freshness, and get the current Main
     * session/notice from trusted runtime observation (not from the ticket or Intent).
     * A matching invalid target attempt is burned; an unrelated/old nonce is inert.
     */
    fun consume(nonce: String?, notice: AgentPageNotice?, currentConversation: Any?,
        targetOwner: Any, freshActivity: Boolean, extrasValid: Boolean): AgentCameraRecipeSession? {
        return synchronized(lock) {
            val time = now()
            val p = pending ?: return@synchronized null
            if (p.phase != Phase.DISPATCHED || nonce != p.nonce) return@synchronized null
            pending = null
            if (!fresh(p,time) || !freshActivity || !extrasValid ||
                !sameNotice(p.notice,notice) || p.proposal.scope.conversation !== currentConversation ||
                p.proposal.scope.page === targetOwner || !sourceStillDeparted(p,notice)) return@synchronized null
            AgentCameraRecipeSession(p.proposal.recipe,Any(),p.ticket,targetOwner,p.notice,p.proposal.scope.conversation)
                .also { active = it }
        }
    }

    /** An exact live target additionally checks actual lifecycle/permission before applying,
     * previewing, manual capture or local save. A real identity/conversation mismatch retires
     * only its own session and is not recoverable via an old callback. */
    fun isCurrent(session: AgentCameraRecipeSession, notice: AgentPageNotice?,
        currentConversation: Any?, targetOwner: Any): Boolean = synchronized(lock) {
        if (active !== session || session.targetOwner !== targetOwner) return@synchronized false
        if (!sameNotice(session.notice,notice) || session.conversation !== currentConversation) {
            active = null
            return@synchronized false
        }
        true
    }

    /** Real target background/exit/recreation/permission failure closes the active local
     * session, except a separately observed expected nonexecuting initial permission trip. */
    fun closeSession(session: AgentCameraRecipeSession, targetOwner: Any): Boolean = synchronized(lock) {
        if (active !== session || session.targetOwner !== targetOwner) return@synchronized false
        active = null
        true
    }

    companion object {
        const val EXTRA_NONCE = "agent_camera_recipe_nonce"
        const val TTL_MILLIS = 15_000L
        val process = AgentCameraLaunchRegistry()
    }
}
