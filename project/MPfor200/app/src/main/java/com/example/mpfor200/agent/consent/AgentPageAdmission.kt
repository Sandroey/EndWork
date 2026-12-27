package com.example.mpfor200.agent.consent

import java.util.UUID

/** Map the actual UserManager notice (including guest/non-verified) in trusted composition.
 * This is a lifecycle observation, NOT an authentication, token, owner or remote grant. */
internal class AgentPageNotice(val reference: Any, val sequence: Long, val terminal: Boolean = false) {
    val valid: Boolean get() = sequence >= 0 && (sequence != Long.MAX_VALUE || terminal)
    fun same(other: AgentPageNotice?): Boolean = other != null && reference === other.reference &&
        sequence == other.sequence && terminal == other.terminal
    override fun toString() = "AgentPageNotice(redacted)"
}

/** Opaque, process-only admission for the exact current foreground route epoch. */
internal class AgentPageAdmissionLease internal constructor(internal val issuer: Any,
    internal val epoch: Any) {
    @Volatile private var revoked = false
    fun isRevoked(): Boolean = revoked
    internal fun revoke() { revoked = true }
    override fun toString() = "AgentPageAdmissionLease(redacted)"
}

internal enum class AgentPagePickerRoute { PICKER, EDITOR }

/** Selection handoff only. No network, text, image upload, edit or other action is authorized. */
internal class AgentPagePickerTicket internal constructor(internal val issuer: Any,
    internal val epoch: Any, val route: AgentPagePickerRoute, val nonce: String) {
    @Volatile private var revoked = false
    fun isRevoked(): Boolean = revoked
    internal fun revoke() { revoked = true }
    override fun toString() = "AgentPagePickerTicket(redacted)"
}

internal sealed interface AgentPagePickerAdmission {
    data object Drop : AgentPagePickerAdmission
    data object DeferUntilResumed : AgentPagePickerAdmission
    class Accepted(val lease: AgentPageAdmissionLease) : AgentPagePickerAdmission
}

/**
 * Pure, page-lifetime route admission. Trusted composition supplies its actual opaque page
 * owner, current immutable authentication NOTICE, and real lifecycle events. This class
 * knows nothing about a local task record/path, user token, account credentials or model.
 * A real remote phase must ALSO win its separate explicit consent and verified authority
 * checks. No phase obtains a grant from merely acquiring an admission lease here.
 *
 * Every change revokes old wire admission synchronously under a short memory-only monitor.
 * A single expected picker/editor round trip preserves only a non-grant ticket and disables
 * ordinary wire admission until the exact foreground callback is consumed. No monitor is
 * held across IO, external callbacks or a network operation.
 */
internal class AgentPageAdmission(private val pageOwner: Any) {
    private enum class Phase { OUTSIDE, FOREGROUND, PAUSED, PICKER_PENDING, PICKER_PAUSED, PICKER_RESUMED, CLOSED }
    private enum class NoticeChange { SAME, CHANGED, STALE, INVALID }
    private val lock = Any()
    private val issuer = Any()
    private var epoch = Any()
    private var phase = Phase.OUTSIDE
    private var lastNotice: AgentPageNotice? = null
    private var noticeKnown = false
    // The high-water mark is retained across route departure. Equal-sequence conflicts
    // cannot recover by replaying either reference; a strictly newer actual notice is needed.
    private var conflictedSequence: Long? = null
    private var lease: AgentPageAdmissionLease? = null
    private var picker: AgentPagePickerTicket? = null

    /** Actual Agent-route resume/initial foreground event; no automatic remote grant. */
    fun resume(page: Any, notice: AgentPageNotice?, expectedPicker: AgentPagePickerTicket? = null): Boolean =
        synchronized(lock) {
            if (page !== pageOwner || phase == Phase.CLOSED) return@synchronized false
            when (applyNoticeLocked(notice)) {
                NoticeChange.STALE -> return@synchronized false // delayed old identity cannot rebind this page
                NoticeChange.INVALID -> {
                    if (phase != Phase.CLOSED) phase = Phase.FOREGROUND // actual foreground but no verified notice
                    return@synchronized false
                }
                NoticeChange.SAME, NoticeChange.CHANGED -> Unit
            }
            if (expectedPicker != null) {
                // A delayed resume from a previous trip must not clear a different current
                // pending/paused picker or turn its non-grant state into ordinary foreground.
                if (picker !== expectedPicker || !pickerCurrentLocked(expectedPicker)) return@synchronized false
                // A duplicate resume while the launcher has not yet paused is still pending.
                if (phase == Phase.PICKER_PAUSED) phase = Phase.PICKER_RESUMED
                return@synchronized true
            }
            // An actual ordinary resume carries no picker ticket and cannot revive an old lease.
            if (phase == Phase.FOREGROUND && picker == null) return@synchronized true
            revokeLocked()
            phase = Phase.FOREGROUND
            true
        }

    /** Actual auth/identity-notice observation, including a same-token new publication. */
    fun observeNotice(page: Any, notice: AgentPageNotice?): Boolean = synchronized(lock) {
        if (page !== pageOwner || phase == Phase.CLOSED) return@synchronized false
        val change = applyNoticeLocked(notice)
        change == NoticeChange.SAME || change == NoticeChange.CHANGED
    }

    /** A genuine pause may retain ONLY the exact first expected non-grant round trip. */
    fun pause(page: Any, expectedPicker: AgentPagePickerTicket? = null): Boolean = synchronized(lock) {
        if (page !== pageOwner || phase == Phase.CLOSED) return@synchronized false
        if (phase == Phase.OUTSIDE) return@synchronized true
        if (expectedPicker != null && picker === expectedPicker && pickerCurrentLocked(expectedPicker) &&
            (phase == Phase.PICKER_PENDING || phase == Phase.PICKER_PAUSED)) {
            // A normal ON_PAUSE followed by ON_STOP for the same launch is not a new trip.
            phase = Phase.PICKER_PAUSED
        } else {
            // Including a second actual pause after resume without acceptance, wrong/absent
            // expected ticket, or an ordinary background transition. Never revive old grants.
            revokeLocked()
            phase = Phase.PAUSED
        }
        true
    }

    /** Actual navigation away from the Agent route; retained old notice is a high-water mark only. */
    fun leaveRoute(page: Any): Boolean = synchronized(lock) {
        if (page !== pageOwner || phase == Phase.CLOSED) return@synchronized false
        revokeLocked()
        phase = Phase.OUTSIDE
        true
    }

    /** Disposal is terminal, including later stale actual-UI events. */
    fun close(page: Any): Boolean = synchronized(lock) {
        if (page !== pageOwner || phase == Phase.CLOSED) return@synchronized false
        revokeLocked()
        phase = Phase.CLOSED
        noticeKnown = false
        true
    }

    /** Explicit new work may acquire admission only inside the actual current foreground epoch. */
    fun acquire(page: Any, notice: AgentPageNotice?): AgentPageAdmissionLease? = synchronized(lock) {
        if (page !== pageOwner || !noticeCurrentLocked(notice) || phase != Phase.FOREGROUND || picker != null)
            return@synchronized null
        lease?.takeIf(::leaseCurrentLocked) ?: AgentPageAdmissionLease(issuer,epoch).also { lease = it }
    }

    /** Memory-only readback against the actual observed page/notice; a stale caller cannot mutate state. */
    fun verify(expected: AgentPageAdmissionLease, page: Any, notice: AgentPageNotice?): Boolean = synchronized(lock) {
        page === pageOwner && noticeCurrentLocked(notice) && leaseCurrentLocked(expected)
    }

    /** Final worker/body guard: never a pointer disk read, network, or caller-provided Boolean. */
    fun isCurrent(expected: AgentPageAdmissionLease): Boolean = synchronized(lock) { leaseCurrentLocked(expected) }

    /** Revoke the ordinary wire lease BEFORE minting a selection-only expected launch. */
    fun beginPicker(page: Any, notice: AgentPageNotice?, expected: AgentPageAdmissionLease,
        route: AgentPagePickerRoute): AgentPagePickerTicket? = synchronized(lock) {
        if (page !== pageOwner || !noticeCurrentLocked(notice) || !leaseCurrentLocked(expected)) return@synchronized null
        revokeLocked()
        phase = Phase.PICKER_PENDING
        AgentPagePickerTicket(issuer,epoch,route,UUID.randomUUID().toString()).also { picker = it }
    }

    /** Selection-only evidence (including expected pause); never valid for an ordinary wire. */
    fun isPickerCurrent(expected: AgentPagePickerTicket): Boolean = synchronized(lock) { pickerCurrentLocked(expected) }
    fun verifyPicker(expected: AgentPagePickerTicket, page: Any, notice: AgentPageNotice?): Boolean =
        synchronized(lock) { page === pageOwner && noticeCurrentLocked(notice) && pickerCurrentLocked(expected) }

    /**
     * Current nonce/route callback is deferred while truly paused. Once consumed on the
     * actual foreground page, mint a DIFFERENT ordinary admission lease (not a remote grant).
     * A duplicate, old, wrong-route, wrong-notice or foreign callback cannot touch the new page.
     */
    fun acceptPicker(page: Any, notice: AgentPageNotice?, expected: AgentPagePickerTicket,
        route: AgentPagePickerRoute, nonce: String): AgentPagePickerAdmission = synchronized(lock) {
        if (page !== pageOwner || !noticeCurrentLocked(notice) || !pickerCurrentLocked(expected) ||
            expected.route != route || expected.nonce != nonce) return@synchronized AgentPagePickerAdmission.Drop
        if (phase == Phase.PICKER_PAUSED) return@synchronized AgentPagePickerAdmission.DeferUntilResumed
        if (phase != Phase.PICKER_PENDING && phase != Phase.PICKER_RESUMED) return@synchronized AgentPagePickerAdmission.Drop
        revokeLocked()
        phase = Phase.FOREGROUND
        AgentPagePickerAdmission.Accepted(AgentPageAdmissionLease(issuer,epoch).also { lease = it })
    }

    /** Cancelling a current selection never restores its pre-launch wire lease. */
    fun cancelPicker(page: Any, notice: AgentPageNotice?, expected: AgentPagePickerTicket): Boolean = synchronized(lock) {
        if (page !== pageOwner || !noticeCurrentLocked(notice) || !pickerCurrentLocked(expected)) return@synchronized false
        val paused = phase == Phase.PICKER_PAUSED
        revokeLocked()
        phase = if (paused) Phase.PAUSED else Phase.FOREGROUND
        true
    }

    private fun leaseCurrentLocked(expected: AgentPageAdmissionLease): Boolean =
        phase == Phase.FOREGROUND && picker == null && noticeKnown && lease === expected &&
            expected.issuer === issuer && expected.epoch === epoch && !expected.isRevoked()
    private fun pickerCurrentLocked(expected: AgentPagePickerTicket): Boolean =
        noticeKnown && picker === expected && expected.issuer === issuer && expected.epoch === epoch &&
            !expected.isRevoked() && (phase == Phase.PICKER_PENDING || phase == Phase.PICKER_PAUSED || phase == Phase.PICKER_RESUMED)
    private fun noticeCurrentLocked(notice: AgentPageNotice?): Boolean = noticeKnown &&
        notice?.valid == true && !notice.terminal && lastNotice?.same(notice) == true

    /** A real notice transition retains actual foreground status but discards every prior epoch. */
    private fun invalidateNoticeLocked() {
        revokeLocked()
        phase = when (phase) {
            Phase.PICKER_PENDING, Phase.PICKER_RESUMED -> Phase.FOREGROUND
            Phase.PICKER_PAUSED -> Phase.PAUSED
            else -> phase
        }
        noticeKnown = false
    }

    private fun applyNoticeLocked(notice: AgentPageNotice?): NoticeChange {
        val old = lastNotice
        if (notice == null || !notice.valid) {
            invalidateNoticeLocked()
            return NoticeChange.INVALID
        }
        if (old != null && notice.sequence < old.sequence) return NoticeChange.STALE
        if (old != null && notice.sequence == old.sequence && !old.same(notice)) {
            conflictedSequence = notice.sequence
            invalidateNoticeLocked()
            return NoticeChange.INVALID
        }
        if (conflictedSequence?.let { notice.sequence <= it } == true) {
            invalidateNoticeLocked()
            return NoticeChange.INVALID
        }
        if (notice.terminal) {
            lastNotice = notice
            invalidateNoticeLocked()
            phase = Phase.CLOSED
            return NoticeChange.INVALID
        }
        if (noticeKnown && old?.same(notice) == true) return NoticeChange.SAME
        invalidateNoticeLocked()
        lastNotice = notice
        conflictedSequence = null
        noticeKnown = true
        return NoticeChange.CHANGED
    }

    private fun revokeLocked() {
        lease?.revoke()
        picker?.revoke()
        lease = null
        picker = null
        epoch = Any()
    }
}
