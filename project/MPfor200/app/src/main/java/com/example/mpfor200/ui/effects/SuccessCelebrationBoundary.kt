package com.example.mpfor200.ui.effects

import com.example.mpfor200.agent.consent.ConsentAuthUiNotice
import java.lang.ref.WeakReference
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/** Only meaningful completed operations are permitted; a normal tool/start label is not one. */
internal enum class SuccessCelebrationKind { LOGIN, REGISTRATION, LOCAL_IMAGE_EDIT, ALBUM_SAVE }

/** These facts must originate at the real verified completion callback of the indicated task. */
internal enum class SuccessCelebrationFact(val kind: SuccessCelebrationKind) {
    AUTH_LOGIN_VERIFIED(SuccessCelebrationKind.LOGIN),
    AUTH_REGISTRATION_VERIFIED(SuccessCelebrationKind.REGISTRATION),
    EDIT_OUTPUT_READBACK(SuccessCelebrationKind.LOCAL_IMAGE_EDIT),
    ALBUM_OUTPUT_READBACK(SuccessCelebrationKind.ALBUM_SAVE)
}

/** Ephemeral return route challenge. No source image, user account, network or action capability. */
internal class SuccessCelebrationTicket internal constructor(val nonce: String) {
    override fun toString() = "SuccessCelebrationTicket(redacted)"
}

/** Exact single source attempt; a stale callback cannot complete the next attempt. */
internal class SuccessCelebrationSource internal constructor() {
    override fun toString() = "SuccessCelebrationSource(redacted)"
}

internal class SuccessCelebrationPulse internal constructor(
    val kind: SuccessCelebrationKind,
    private val issuedAtMs: Long,
    private val clockMs: () -> Long,
    val displayNotice: ConsentAuthUiNotice? = null
) {
    private val displayed = AtomicBoolean(false)

    // Consume even a late pulse. Recomposition, rotation and failed mounting cannot replay it.
    fun consumeDisplay(): Boolean {
        if (!displayed.compareAndSet(false, true)) return false
        val now = runCatching(clockMs).getOrNull() ?: return false
        return now >= issuedAtMs && now - issuedAtMs <= DISPLAY_TTL_MS
    }

    override fun toString() = "SuccessCelebrationPulse(redacted)"

    private companion object { const val DISPLAY_TTL_MS = 1_500L }
}

private fun monotonicCelebrationClock(): () -> Long {
    val origin = System.nanoTime()
    return { (System.nanoTime() - origin) / 1_000_000L }
}

/**
 * Process-local display receipt registry. Never authorizes execution, navigation, sending,
 * saving or restoring any operation. Every source fact must be raised by the real caller,
 * and each exact target claims only when its own successful result is mounted and resumed.
 *
 * Owner references are weak. Scope references must be actual redacted UI identity/notice
 * references, never credentials, private image URIs, photos, paths or request payloads.
 */
internal class SuccessCelebrationBoundary(
    private val clockMs: () -> Long = monotonicCelebrationClock()
) {
    private val lock = Any()
    private val noncePrefix = UUID.randomUUID().toString()
    private var nextNonce = 0L
    private var lastClock = -1L
    private val entries = ArrayList<Pending>(MAX_PENDING)

    private class Source(
        val ticket: SuccessCelebrationSource,
        val owner: WeakReference<Any>,
        val kind: SuccessCelebrationKind
    )
    private class Ready(
        val kind: SuccessCelebrationKind,
        val scopeRef: Any,
        val completedAt: Long
    )
    private class Pending(
        val ticket: SuccessCelebrationTicket,
        val target: WeakReference<Any>,
        var initialScopeRef: Any?,
        val allowedKinds: Set<SuccessCelebrationKind>,
        val issuedAt: Long
    ) {
        var source: Source? = null
        var ready: Ready? = null
        var retryOwner: WeakReference<Any>? = null
    }

    /** Called by the real destination before its explicit request/launch. */
    fun prepare(
        targetOwner: Any,
        initialScopeRef: Any?,
        allowedKinds: Set<SuccessCelebrationKind>
    ): SuccessCelebrationTicket? = synchronized(lock) {
        val now = nowAndPrune() ?: return@synchronized null
        if (allowedKinds.isEmpty() || nextNonce == Long.MAX_VALUE) return@synchronized null
        val isAuth = allowedKinds.all { isAuthKind(it) }
        if (!isAuth && (allowedKinds.any { isAuthKind(it) } || initialScopeRef == null))
            return@synchronized null

        // A new explicit request on the same target supersedes only its previous receipt.
        entries.removeAll { it.target.get() === targetOwner }
        if (entries.size >= MAX_PENDING) return@synchronized null
        val ticket = SuccessCelebrationTicket("$noncePrefix-${++nextNonce}")
        entries.add(Pending(ticket, WeakReference(targetOwner), initialScopeRef,
            allowedKinds.toSet(), now))
        ticket
    }

    /** Exact source binds its own real attempt to the challenge carried by the caller. */
    fun attachSource(
        nonce: String,
        sourceOwner: Any,
        kind: SuccessCelebrationKind,
        currentScopeRef: Any?
    ): SuccessCelebrationSource? = synchronized(lock) {
        nowAndPrune() ?: return@synchronized null
        val p = entries.singleOrNull { it.ticket.nonce == nonce } ?: return@synchronized null
        if (p.source != null || p.ready != null || kind !in p.allowedKinds ||
            currentScopeRef !== p.initialScopeRef ||
            (p.retryOwner != null && p.retryOwner?.get() !== sourceOwner)) return@synchronized null
        SuccessCelebrationSource().also { p.source = Source(it, WeakReference(sourceOwner), kind) }
    }

    /**
     * Record an observed, verified success only from the exact active source. For auth
     * this must be the newly published actual verified identity. For an edit/save no
     * identity change is allowed. Unsupported or uncertain outcomes have no success fact.
     */
    fun publishVerified(
        source: SuccessCelebrationSource,
        sourceOwner: Any,
        fact: SuccessCelebrationFact,
        verifiedScopeRef: Any,
        foreground: Boolean
    ): Boolean = synchronized(lock) {
        val now = nowAndPrune() ?: return@synchronized false
        val p = entries.singleOrNull { it.source?.ticket === source } ?: return@synchronized false
        val attached = p.source ?: return@synchronized false
        if (attached.owner.get() !== sourceOwner) return@synchronized false
        val expectedScope = if (isAuthKind(attached.kind)) verifiedScopeRef !== p.initialScopeRef
            else verifiedScopeRef === p.initialScopeRef
        if (!foreground || p.ready != null || fact.kind != attached.kind || !expectedScope) {
            entries.remove(p)
            return@synchronized false
        }
        p.source = null
        p.retryOwner = null
        p.ready = Ready(attached.kind, verifiedScopeRef, now)
        true
    }

    /** A real failed/cancelled source can release only its own unfinished attempt.
     * An explicit later retry must bind a different source handle to the original route. */
    fun releaseFailedSource(source: SuccessCelebrationSource, sourceOwner: Any): Boolean =
        synchronized(lock) {
            nowAndPrune() ?: return@synchronized false
            val p = entries.singleOrNull { it.source?.ticket === source } ?: return@synchronized false
            val attached = p.source ?: return@synchronized false
            if (attached.owner.get() !== sourceOwner || p.ready != null) return@synchronized false
            // Cancel an auth challenge unless its real failed guest retry is explicitly re-bound.
            if (isAuthKind(attached.kind)) entries.remove(p) else p.source = null
            true
        }


    /**
     * Only a real failed cold auth submission may rebind the same visual challenge to
     * the actual new guest notice. Its exact source Activity must own the next attempt.
     * A stale, logged-in, terminal, uncertain or non-foreground outcome cannot rebind.
     * The caller independently rechecks the actual current guest notice identity.
     */
    fun releaseFailedAuthSource(
        source: SuccessCelebrationSource,
        sourceOwner: Any,
        replacementGuestNotice: ConsentAuthUiNotice,
        foreground: Boolean,
        actualLoggedIn: Boolean
    ): Boolean = synchronized(lock) {
        nowAndPrune() ?: return@synchronized false
        val p = entries.singleOrNull { it.source?.ticket === source } ?: return@synchronized false
        val attached = p.source ?: return@synchronized false
        if (attached.owner.get() !== sourceOwner || p.ready != null || !isAuthKind(attached.kind))
            return@synchronized false
        val priorGuest = p.initialScopeRef as? ConsentAuthUiNotice
        if (!foreground || actualLoggedIn || priorGuest == null || priorGuest.available || priorGuest.terminal ||
            replacementGuestNotice.available || replacementGuestNotice.terminal ||
            replacementGuestNotice.sequence <= priorGuest.sequence) {
            entries.remove(p)
            return@synchronized false
        }
        p.source = null
        p.initialScopeRef = replacementGuestNotice
        p.retryOwner = WeakReference(sourceOwner)
        true
    }


    /**
     * Claim exactly once, only after the real destination displays this current success.
     * A not-yet-resumed mount does not consume it; an actual mismatched identity on that
     * destination does. A foreign owner never consumes or borrows somebody else's receipt.
     */
    fun claimMounted(
        ticket: SuccessCelebrationTicket,
        targetOwner: Any,
        currentScopeRef: Any?,
        foreground: Boolean,
        mounted: Boolean,
        enabled: Boolean = true,
        displayNotice: ConsentAuthUiNotice? = currentScopeRef as? ConsentAuthUiNotice
    ): SuccessCelebrationPulse? = synchronized(lock) {
        val now = nowAndPrune() ?: return@synchronized null
        val p = entries.singleOrNull { it.ticket === ticket } ?: return@synchronized null
        if (p.target.get() !== targetOwner || !foreground || !mounted) return@synchronized null
        val ready = p.ready ?: return@synchronized null
        entries.remove(p)
        if (!enabled || ready.scopeRef !== currentScopeRef || displayNotice?.terminal == true ||
            (currentScopeRef is ConsentAuthUiNotice && displayNotice !== currentScopeRef)) return@synchronized null
        SuccessCelebrationPulse(ready.kind, now, clockMs,displayNotice)
    }

    /** Explicit return cancellation, page disposal or a newer lifecycle request. */
    fun cancel(ticket: SuccessCelebrationTicket, targetOwner: Any): Boolean = synchronized(lock) {
        nowAndPrune() ?: return@synchronized false
        val p = entries.singleOrNull { it.ticket === ticket && it.target.get() === targetOwner }
            ?: return@synchronized false
        entries.remove(p)
    }

    private fun nowAndPrune(): Long? {
        val now = runCatching(clockMs).getOrNull()
        if (now == null || now < 0L || now < lastClock) {
            entries.clear()
            return null
        }
        lastClock = now
        entries.removeAll {
            it.target.get() == null || (it.source != null && it.source?.owner?.get() == null) ||
                (it.retryOwner != null && it.retryOwner?.get() == null) ||
                now - it.issuedAt > PENDING_TTL_MS ||
                (it.ready?.let { ready -> now - ready.completedAt > READY_TTL_MS } == true)
        }
        return now
    }

    private companion object {
        const val MAX_PENDING = 4
        const val PENDING_TTL_MS = 20 * 60_000L
        const val READY_TTL_MS = 10_000L

        fun isAuthKind(kind: SuccessCelebrationKind) =
            kind == SuccessCelebrationKind.LOGIN || kind == SuccessCelebrationKind.REGISTRATION
    }
}

/** Only the existing MainActivity cold-launch return challenge uses this registry.
 * No arbitrary next page or restored session can claim any receipt. */
internal object ColdAuthCelebrations {
    const val EXTRA_NONCE = "com.example.mpfor200.extra.COLD_AUTH_CELEBRATION"
    val returns = SuccessCelebrationBoundary()

    fun matchesReturn(ticket: SuccessCelebrationTicket?, resultOk: Boolean, nonce: String?): Boolean =
        ticket != null && resultOk && nonce != null && nonce == ticket.nonce
}
