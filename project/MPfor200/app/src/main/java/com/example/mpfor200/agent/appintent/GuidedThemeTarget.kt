package com.example.mpfor200.agent.appintent

import com.example.mpfor200.agent.consent.AgentPageAdmissionLease
import com.example.mpfor200.agent.consent.AgentPageNotice

/** Trusted composition supplies actual current target-only local UI facts, not a remote grant. */
internal class GuidedThemeTargetFence(
    val targetOwner: Any, val visit: Any, val surface: Any, val conversation: Any,
    val notice: AgentPageNotice?, val lease: AgentPageAdmissionLease?,
    val admissionCurrent: Boolean, val foreground: Boolean, val visitCurrent: Boolean
) {
    override fun toString() = "GuidedThemeTargetFence(redacted)"
}

private fun guidedThemeClock(): () -> Long {
    val origin = System.nanoTime()
    return { (System.nanoTime()-origin)/1_000_000L }
}

/**
 * One explicitly recognized local app-theme request transfers only a typed proposal
 * to the exact in-page Settings visit. The actual old chat admission MUST be revoked,
 * and a different target-only foreground admission must be acquired on a real mount.
 * No photo, Q permission, model request, Activity Intent, or old route lease is revived.
 */
internal class GuidedThemeTarget private constructor(
    val action: SetThemeAction, val context: ThemeIntentContext,
    private val sourceSurface: Any, private val conversation: Any,
    private val notice: AgentPageNotice, private val sourceLease: AgentPageAdmissionLease,
    val targetOwner: Any, private val issuedAt: Long, private val clockMs: () -> Long
) {
    private val lock = Any()
    private var visit: Any? = null
    private var targetLease: AgentPageAdmissionLease? = null
    private var lastAt = issuedAt
    private var claimed = false
    private var physicalStarted = false
    private var ended = false

    val setterStarted: Boolean get() = synchronized(lock) { physicalStarted }

    companion object {
        private const val TTL_MS = 15_000L

        fun prepare(action: SetThemeAction, context: ThemeIntentContext,
            sourceSurface: Any, conversation: Any, notice: AgentPageNotice,
            sourceLease: AgentPageAdmissionLease, targetOwner: Any,
            clockMs: () -> Long = guidedThemeClock()): GuidedThemeTarget? {
            if (!action.currentFor(context) || !notice.valid || notice.terminal || sourceLease.isRevoked()) return null
            val now = runCatching(clockMs).getOrNull()?.takeIf { it >= 0L } ?: return null
            return GuidedThemeTarget(action,context,sourceSurface,conversation,notice,sourceLease,targetOwner,now,clockMs)
        }
    }

    private fun now(): Long? = runCatching(clockMs).getOrNull()
    private fun aliveAt(now: Long?): Boolean {
        if (ended) return false
        if (now == null || now < lastAt || now < issuedAt || now-issuedAt > TTL_MS) {
            ended = true
            return false
        }
        lastAt = now
        return true
    }

    /** The real GuideSession binds exactly one visit; this is not a mount or execution. */
    fun bindVisit(exactVisit: Any): Boolean {
        val at = now()
        return synchronized(lock) {
            if (visit != null || !aliveAt(at)) return@synchronized false
            visit = exactVisit
            true
        }
    }

    private fun exactOwner(fence: GuidedThemeTargetFence): Boolean =
        fence.targetOwner === targetOwner && visit != null && fence.visit === visit &&
            fence.surface === sourceSurface && fence.conversation === conversation

    private fun matchTarget(fence: GuidedThemeTargetFence): Boolean {
        val lease = fence.lease ?: return false
        return notice.same(fence.notice) && sourceLease.isRevoked() &&
            lease !== sourceLease && lease.issuer !== sourceLease.issuer && !lease.isRevoked() &&
            fence.admissionCurrent && fence.foreground && fence.visitCurrent
    }

    /** A fresh actual target mount supplies the distinct page lease only once. */
    fun mount(fence: GuidedThemeTargetFence): Boolean {
        val at = now()
        return synchronized(lock) {
            if (!exactOwner(fence) || targetLease != null || !aliveAt(at) || !matchTarget(fence))
                return@synchronized false
            targetLease = requireNotNull(fence.lease)
            true
        }
    }

    private fun currentLocked(fence: GuidedThemeTargetFence, at: Long?): Boolean {
        if (!exactOwner(fence) || targetLease == null || !aliveAt(at)) return false
        // Loss of an actual bound target is one-way. An unrelated old visit/owner
        // rejected above cannot end a different live permit.
        if (targetLease !== fence.lease || !matchTarget(fence)) {
            ended = true
            return false
        }
        return true
    }

    fun current(fence: GuidedThemeTargetFence): Boolean {
        val at = now()
        return synchronized(lock) { currentLocked(fence,at) }
    }

    /** Consume exactly once before actual read/setting attempt. Readback may yield no-write success. */
    fun claimExecution(fence: GuidedThemeTargetFence): Boolean {
        val at = now()
        return synchronized(lock) {
            if (!currentLocked(fence,at) || claimed) return@synchronized false
            claimed = true
            true
        }
    }

    /** Immediately before the actual setter, after the real option frame and ledger wake. */
    fun markSetterStarted(fence: GuidedThemeTargetFence): Boolean {
        val at = now()
        return synchronized(lock) {
            if (!currentLocked(fence,at) || !claimed || physicalStarted) return@synchronized false
            physicalStarted = true
            true
        }
    }

    fun cancel(): Boolean = synchronized(lock) {
        if (ended) false else { ended = true; true }
    }

    fun finish(): Boolean = synchronized(lock) {
        if (ended) false else { ended = true; true }
    }

    override fun toString() = "GuidedThemeTarget(redacted)"
}
