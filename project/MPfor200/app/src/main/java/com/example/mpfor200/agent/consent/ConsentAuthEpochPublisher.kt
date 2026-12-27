package com.example.mpfor200.agent.consent

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The ordinary UserManager tuple, read and written only through its authority boundary. */
internal data class ConsentLegacyIdentity(val ownerId: Long, val token: String, val loggedIn: Boolean) {
    override fun toString() = "ConsentLegacyIdentity(redacted)"
}

internal enum class ConsentAuthTransitionKind { INIT, LOGIN, REGISTER, LOGOUT }

/** Opaque, process-local handles. The publisher additionally checks reference identity. */
internal class ConsentAuthTransition internal constructor(
    val kind: ConsentAuthTransitionKind, val epoch: Long
) {
    override fun toString() = "ConsentAuthTransition(kind=$kind)"
}

internal class ConsentAuthMutationReceipt internal constructor()
internal class ConsentRestoreProfileAnchor internal constructor()

internal enum class ConsentRestoreOutcome { PENDING_PROFILE, REUSED_VERIFIED, UNAVAILABLE, IGNORED }

/**
 * Synchronous invalidation signal for one exact published authority object. It is one-way:
 * a replacement/clear revokes this lease before the identity transition returns. Future
 * page/gate owners must bind their own old epoch to this lease and revoke only that old
 * gate, outside the publisher lock. No UI callbacks, network or gate calls occur here.
 * A dispatched phase might already have sent bytes; revocation is not proof of no send.
 */
internal class ConsentAuthInvalidationLease internal constructor() {
    @Volatile private var revoked = false
    fun isRevoked(): Boolean = revoked
    internal fun revoke() { revoked = true }
}


/**
 * Redacted UI invalidation notice. Only sequence/ref and availability/terminal
 * information can escape; this carries no identity, authority, epoch or token.
 * A notice is NOT permission to send, read a photo, or use a restored session.
 */
internal class ConsentAuthUiNotice internal constructor(
    internal val sequence: Long, val available: Boolean, val terminal: Boolean
) {
    init { require(sequence >= 0 && (!terminal || !available)) }
    override fun toString() = "ConsentAuthUiNotice(available=$available, terminal=$terminal)"
}

/** Pure monotonic relay: concurrent delayed offers cannot replace a newer/terminal notice. */
internal class ConsentAuthNoticeRelay(initial: ConsentAuthUiNotice) {
    private val mutable = MutableStateFlow(initial)
    val notices: StateFlow<ConsentAuthUiNotice> = mutable.asStateFlow()

    fun offer(candidate: ConsentAuthUiNotice) {
        while (true) {
            val observed = mutable.value
            if (observed.terminal || candidate.sequence <= observed.sequence) return
            if (mutable.compareAndSet(observed,candidate)) return
        }
    }
}

/**
 * In-memory sidecar to the existing authentication flow. Legacy credentials, setters,
 * preferences and networking remain owned by UserManager. Only independently verified
 * current authority is published. All handles/snapshots are reference-bound and never
 * reconstructed from page data, restored credentials alone or delayed responses.
 */
internal class ConsentAuthEpochPublisher(initialEpoch: Long = 0L, initialNoticeSequence: Long = 0L) {
    private val lock = Any()
    private var epoch = initialEpoch.also { require(it >= 0) }
    private var stamp = Any()
    private var mutationDepth = 0
    private var lastObserved: ConsentLegacyIdentity? = null
    private var active: Active? = null
    private var published: Published? = null
    private var observationFaulted = false
    @Volatile private var latestNotice = ConsentAuthUiNotice(initialNoticeSequence,false,
        initialNoticeSequence == Long.MAX_VALUE)
    private val relay = ConsentAuthNoticeRelay(latestNotice)

    private class Published(val identity: ConsentLegacyIdentity, val snapshot: ConsentAuthSnapshot) {
        val lease = ConsentAuthInvalidationLease()
    }
    private class Active(val transition: ConsentAuthTransition, val initialStamp: Any,
        var reuseIdentity: ConsentLegacyIdentity?) {
        var receipt: ConsentAuthMutationReceipt? = null
        var receiptStamp: Any? = null
        var restore: Restore? = null
        var initFinished = false
        var faulted = false
    }
    private class Restore(val anchor: ConsentRestoreProfileAnchor, val expected: ConsentLegacyIdentity,
        val candidate: ConsentAuthSnapshot, val stamp: Any)

    /**
     * Actual init/login/register/logout start. Invalidate immediately, even for a failed
     * request or same-token re-login. Only same-process INIT may hold a private prior
     * verified identity for the narrow, no-concurrent-mutation reuse rule.
     */
    fun begin(kind: ConsentAuthTransitionKind, readActual: () -> ConsentLegacyIdentity): ConsentAuthTransition =
        withNoticeLock {
            val actual = readLocked(readActual)
            val prior = published?.identity?.takeIf {
                kind == ConsentAuthTransitionKind.INIT && mutationDepth == 0 && actual == it
            }
            clearPublished()
            stamp = Any()
            val canContinue = advanceNoticeLocked(available = false, forceTerminal = epoch == Long.MAX_VALUE)
            val next = if (canContinue) ++epoch else 0L
            val transition = ConsentAuthTransition(kind,next)
            active = if (canContinue) Active(transition,stamp,prior).also { it.faulted = actual == null }
                else null
            transition
        }

    /**
     * Wrap only the pre-existing short auth field assignments, never prefs/network.
     * The write runs exactly once even if its transition is obsolete; old ordinary
     * login behavior is not changed. Real conflicts invalidate consent, not legacy state.
     * A same-value stale write cannot poison a newer published identity. During INIT,
     * any non-own observation additionally disables proof reuse, even if same-value.
     */
    fun observeLegacyMutation(origin: ConsentAuthTransition?, readActual: () -> ConsentLegacyIdentity,
        write: () -> Unit): ConsentAuthMutationReceipt? = withNoticeLock {
        active?.takeIf { it.transition.kind == ConsentAuthTransitionKind.INIT && it.transition !== origin }
            ?.reuseIdentity = null
        readLocked(readActual)
        mutationDepth++
        var completed = false
        try {
            write()
            completed = true
        } finally {
            // Read even after a partially failed write. No bookkeeping error may replace
            // an exception from the legacy assignment.
            readLocked(readActual)
            mutationDepth--
            if (!completed) faultLocked(forceNotice = true)
        }
        val a = active
        if (a == null || a.transition !== origin || mutationDepth != 0 || a.initFinished || a.faulted)
            return@withNoticeLock null
        ConsentAuthMutationReceipt().also {
            a.receipt = it
            a.receiptStamp = stamp
        }
    }

    /** Failed ordinary transition (or logout completion); never clears a newer active event. */
    fun abandon(transition: ConsentAuthTransition) = withNoticeLock {
        if (active?.transition === transition) active = null
    }

    /**
     * Only a current successful LOGIN/REGISTER response, followed by original assignments
     * and successful ordinary saveLocal, may publish a new authenticated snapshot.
     */
    fun finishServer(transition: ConsentAuthTransition, receipt: ConsentAuthMutationReceipt?,
        expected: ConsentLegacyIdentity, readActual: () -> ConsentLegacyIdentity): Boolean {
        val candidate = candidate(transition,expected)
        return withNoticeLock {
            val a = active ?: return@withNoticeLock false
            if (a.transition !== transition || transition.kind !in
                setOf(ConsentAuthTransitionKind.LOGIN,ConsentAuthTransitionKind.REGISTER))
                return@withNoticeLock false
            val actual = readLocked(readActual)
            if (active !== a) return@withNoticeLock false
            if (candidate == null || actual != expected || !validReceipt(a,receipt)) {
                active = null
                return@withNoticeLock false
            }
            publishLocked(a,expected,candidate)
        }
    }

    /**
     * Existing init reads its ordinary fields unchanged and independently checks one
     * complete prefs snapshot against the values it actually read. That is NOT server
     * proof. Cold restore is pending; only verified same-process INIT with no intervening
     * identity mutation/foreign observation can reissue the proof at a new epoch.
     */
    fun finishInit(transition: ConsentAuthTransition, receipt: ConsentAuthMutationReceipt?,
        expected: ConsentLegacyIdentity?, consistentPrefs: Boolean,
        readActual: () -> ConsentLegacyIdentity): ConsentRestoreOutcome {
        val candidate = expected?.let { candidate(transition,it) }
        return withNoticeLock {
            val a = active ?: return@withNoticeLock ConsentRestoreOutcome.IGNORED
            if (a.transition !== transition || transition.kind != ConsentAuthTransitionKind.INIT || a.initFinished)
                return@withNoticeLock ConsentRestoreOutcome.IGNORED
            val actual = readLocked(readActual)
            if (active !== a) return@withNoticeLock ConsentRestoreOutcome.IGNORED
            if (!consistentPrefs || expected == null || candidate == null || actual != expected ||
                !validReceipt(a,receipt)) {
                active = null
                return@withNoticeLock ConsentRestoreOutcome.UNAVAILABLE
            }
            a.initFinished = true
            a.receipt = null
            a.receiptStamp = null
            if (a.reuseIdentity == expected && a.initialStamp === stamp) {
                return@withNoticeLock if (publishLocked(a,expected,candidate))
                    ConsentRestoreOutcome.REUSED_VERIFIED else ConsentRestoreOutcome.UNAVAILABLE
            }
            a.reuseIdentity = null
            a.restore = Restore(ConsentRestoreProfileAnchor(),expected,candidate,stamp)
            ConsentRestoreOutcome.PENDING_PROFILE
        }
    }

    /**
     * Capture only from a profile request that the existing application is ALREADY
     * making. This sidecar must never initiate a request or retry. Same-token request
     * from an earlier restore/epoch cannot validate a newer pending candidate.
     */
    fun captureRestoreProfile(requestToken: String,
        readActual: () -> ConsentLegacyIdentity): ConsentRestoreProfileAnchor? = withNoticeLock {
        val a = active ?: return@withNoticeLock null
        val r = a.restore ?: return@withNoticeLock null
        if (mutationDepth != 0 || r.expected.token != requestToken) return@withNoticeLock null
        val actual = readLocked(readActual)
        if (active !== a || a.restore !== r || stamp !== r.stamp || actual != r.expected)
            return@withNoticeLock null
        r.anchor
    }

    /** Accept a matching actual profile response only after the legacy owner write. */
    fun finishRestoreProfile(anchor: ConsentRestoreProfileAnchor?, requestToken: String,
        responseOwnerId: Long, readActual: () -> ConsentLegacyIdentity): Boolean = withNoticeLock {
        val a = active ?: return@withNoticeLock false
        val r = a.restore ?: return@withNoticeLock false
        if (r.anchor !== anchor) return@withNoticeLock false
        val actual = readLocked(readActual)
        if (active !== a || a.restore !== r) return@withNoticeLock false
        if (mutationDepth != 0 || stamp !== r.stamp || requestToken != r.expected.token ||
            responseOwnerId != r.expected.ownerId || actual != r.expected) {
            active = null
            return@withNoticeLock false
        }
        publishLocked(a,r.expected,r.candidate)
    }

    /** UserManager supplies a fresh actual tuple; callers cannot supply a page identity. */
    fun current(readActual: () -> ConsentLegacyIdentity): ConsentAuthSnapshot? = withNoticeLock {
        if (mutationDepth != 0 || latestNotice.terminal) return@withNoticeLock null
        val actual = readLocked(readActual)
        published?.takeIf { actual == it.identity }?.snapshot
    }

    /** Only the exact still-current object receives its one-way invalidation signal. */
    fun bindInvalidation(expected: ConsentAuthSnapshot,
        readActual: () -> ConsentLegacyIdentity): ConsentAuthInvalidationLease? = withNoticeLock {
        if (mutationDepth != 0 || latestNotice.terminal) return@withNoticeLock null
        val actual = readLocked(readActual)
        published?.takeIf { it.snapshot === expected && actual == it.identity }?.lease
    }


    /**
     * State and synchronous lease invalidation stay under the original publisher
     * lock. StateFlow may resume an unconfined collector synchronously, so never
     * offer there. A legacy write/read can reenter this publisher on the same
     * thread: skip inner finally and let the genuinely outermost one flush.
     */
    private inline fun <T> withNoticeLock(action: () -> T): T = try {
        synchronized(lock) { action() }
    } finally {
        if (!Thread.holdsLock(lock)) {
            try {
                relay.offer(latestNotice)
            } catch (_: Exception) {
                // Notification is ancillary; never replace a legacy write/read result.
            }
        }
    }

    /** Pure memory getters. Reading a UI notice never reads the actual identity tuple. */
    val notices: StateFlow<ConsentAuthUiNotice> get() = relay.notices
    fun noticeNow(): ConsentAuthUiNotice = latestNotice

    /**
     * Reserve the last sequence for terminal, permanently unavailable consent.
     * Auth epoch exhaustion is also terminal. Legacy writes and results continue;
     * only the sidecar is prevented from issuing a snapshot or lease.
     */
    private fun advanceNoticeLocked(available: Boolean, forceTerminal: Boolean = false): Boolean {
        val before = latestNotice
        if (before.terminal) return false
        val next = before.sequence + 1 // a nonterminal notice is always below MAX
        if (forceTerminal || next == Long.MAX_VALUE) {
            clearPublished()
            active = null
            stamp = Any()
            latestNotice = ConsentAuthUiNotice(next,false,true)
            return false
        }
        latestNotice = ConsentAuthUiNotice(next,available,false)
        return true
    }

    private fun candidate(transition: ConsentAuthTransition, expected: ConsentLegacyIdentity): ConsentAuthSnapshot? =
        if (!latestNotice.terminal && expected.loggedIn && transition.epoch > 0)
            ConsentAuthSnapshot.fromAuthority(expected.ownerId,transition.epoch,expected.token)
        else null

    private fun validReceipt(a: Active, receipt: ConsentAuthMutationReceipt?): Boolean =
        !latestNotice.terminal && mutationDepth == 0 && !a.faulted && receipt != null &&
            a.receipt === receipt && a.receiptStamp === stamp

    private fun publishLocked(a: Active, expected: ConsentLegacyIdentity, snapshot: ConsentAuthSnapshot): Boolean {
        // Caller already checked exact current transition/receipt or restore anchor.
        clearPublished()
        active = null
        a.reuseIdentity = null
        a.restore = null
        a.receipt = null
        a.receiptStamp = null
        if (latestNotice.terminal) return false
        published = Published(expected,snapshot)
        return advanceNoticeLocked(available = true)
    }

    private fun clearPublished() {
        published?.lease?.revoke()
        published = null
    }

    private fun invalidateStateLocked() {
        stamp = Any()
        clearPublished()
        active?.let {
            it.reuseIdentity = null
            it.restore = null
            it.receipt = null
            it.receiptStamp = null
        }
    }

    /** Actual field changes, even ABA, invalidate the sidecar and create a fresh notice. */
    private fun conflictLocked() {
        invalidateStateLocked()
        advanceNoticeLocked(available = false)
    }

    private fun faultLocked(forceNotice: Boolean = false) {
        val changed = forceNotice || !observationFaulted
        observationFaulted = true
        invalidateStateLocked()
        active?.faulted = true
        // Repeated failures of the same read episode are not new UI events. A
        // distinct failed legacy write is a real fault even within that episode.
        if (changed) advanceNoticeLocked(available = false)
    }

    private fun readLocked(readActual: () -> ConsentLegacyIdentity): ConsentLegacyIdentity? {
        val actual = try { readActual() } catch (_: Exception) {
            lastObserved = null
            faultLocked()
            return null
        }
        observationFaulted = false
        if (lastObserved?.let { it != actual } == true) conflictLocked()
        lastObserved = actual
        if (published?.identity?.let { it != actual } == true) conflictLocked()
        return actual
    }
}
