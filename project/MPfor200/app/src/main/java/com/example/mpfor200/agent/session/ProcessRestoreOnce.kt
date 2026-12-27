package com.example.mpfor200.agent.session

/**
 * A process restore is not an account session or an action grant. The old synchronous
 * preference restore runs once after a successful, complete return (including a guest
 * restore); failures may be retried. A real already-verified in-process identity can
 * also make that initial restore unnecessary. A token string or cached owner ID alone
 * is not proof.
 *
 * Only the short claim/completion is synchronized, never the identity observer,
 * preference reads or legacy writes. A recursive/concurrent init cannot redo an active
 * restore or wait on the thread already doing it. Production init callers are the
 * existing main-thread Activity.onCreate paths; unrelated real auth transitions are
 * neither intercepted nor represented by this gate.
 */
internal class ProcessRestoreOnce {
    enum class Outcome { RESTORED, VERIFIED_IDENTITY_PRESENT, ALREADY_READY, IN_PROGRESS }

    private val lock = Any()
    private var claim: Any? = null
    private var ready = false

    fun restoreIfNeeded(hasVerifiedIdentity: () -> Boolean, restore: () -> Unit): Outcome {
        val attempt = synchronized(lock) {
            if (ready) return Outcome.ALREADY_READY
            if (claim != null) return Outcome.IN_PROGRESS
            Any().also { claim = it }
        }
        var complete = false
        return try {
            // Unavailable authority cannot replace the ordinary restore. This read is
            // used only before the first successful completion, outside our monitor.
            val verified = try { hasVerifiedIdentity() } catch (_: Exception) { false }
            if (verified) {
                complete = true
                Outcome.VERIFIED_IDENTITY_PRESENT
            } else {
                restore()
                complete = true
                Outcome.RESTORED
            }
        } finally {
            synchronized(lock) {
                if (claim === attempt) {
                    if (complete) ready = true
                    claim = null
                }
            }
        }
    }
}
