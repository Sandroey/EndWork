package com.example.mpfor200.ui.effects

import com.example.mpfor200.agent.consent.ConsentAuthUiNotice
import com.example.mpfor200.screens.editor.EditorExportProof
import com.example.mpfor200.screens.editor.editorOutputUriDigest
import java.lang.ref.WeakReference

/** Opaque exact source attempt, never an editor/selection/cloud capability. */
internal class EditorSuccessSource internal constructor() {
    override fun toString() = "EditorSuccessSource(redacted)"
}

private fun editorReceiptClock(): () -> Long {
    val origin = System.nanoTime()
    return { (System.nanoTime() - origin) / 1_000_000L }
}

/**
 * Optional presentation-only bridge for an explicit local editor return.
 * It specializes the existing once-only celebration boundary with an independent
 * selection nonce, exact source, and verified output fingerprint. No raw URI,
 * pixels, credentials, account fields or authorization are retained.
 */
internal class EditorSuccessCelebrationRegistry(
    private val clockMs: () -> Long = editorReceiptClock()
) {
    private val lock = Any()
    private val gate = SuccessCelebrationBoundary(clockMs)
    private var lastClock = -1L
    private val entries = ArrayList<Pending>(4)

    private class Source(val identity: EditorSuccessSource,val underlying: SuccessCelebrationSource,
                         val owner: WeakReference<Any>)
    private class Ready(val proof: EditorExportProof,val completedAt: Long)
    private class Pending(val ticket: SuccessCelebrationTicket,val target: WeakReference<Any>,
                          val scope: ConsentAuthUiNotice,val selectionNonce: String,val issuedAt: Long) {
        var source: Source? = null
        var ready: Ready? = null
        var returned = false
    }

    private fun scopeValid(scope: ConsentAuthUiNotice) = !scope.terminal
    private fun nonceValid(nonce: String) =
        nonce.matches(Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))

    private fun removeLocked(p: Pending) {
        p.target.get()?.let { gate.cancel(p.ticket,it) }
        entries.remove(p)
    }
    private fun nowLocked(): Long? {
        val now = runCatching(clockMs).getOrNull()
        if (now == null || now < 0L || now < lastClock) {
            entries.toList().forEach(::removeLocked)
            return null
        }
        lastClock = now
        entries.filter {
            it.target.get() == null || (it.ready == null && it.source != null && it.source?.owner?.get() == null) ||
                now - it.issuedAt > 20 * 60_000L ||
                (it.ready?.let { ready -> now - ready.completedAt > 10_000L } == true)
        }.forEach(::removeLocked)
        return now
    }

    /** The actual AiEdit caller's explicit existing selection nonce is bound, not replaced. */
    fun prepare(targetOwner: Any,scope: ConsentAuthUiNotice,
                selectionNonce: String): SuccessCelebrationTicket? = synchronized(lock) {
        val now = nowLocked() ?: return@synchronized null
        if (!scopeValid(scope) || !nonceValid(selectionNonce)) return@synchronized null
        entries.filter { it.target.get() === targetOwner }.forEach(::removeLocked)
        if (entries.size >= 4) return@synchronized null
        val ticket = gate.prepare(targetOwner,scope,setOf(SuccessCelebrationKind.LOCAL_IMAGE_EDIT))
            ?: return@synchronized null
        entries.add(Pending(ticket,WeakReference(targetOwner),scope,selectionNonce,now))
        ticket
    }

    /** Only the exact fresh source Activity on its genuine explicit export can attach. */
    fun attachSource(nonce: String,selectionNonce: String,sourceOwner: Any,
                     scope: ConsentAuthUiNotice): EditorSuccessSource? = synchronized(lock) {
        nowLocked() ?: return@synchronized null
        val p = entries.singleOrNull { it.ticket.nonce == nonce } ?: return@synchronized null
        if (p.selectionNonce != selectionNonce || p.scope !== scope || !scopeValid(scope) ||
            p.source != null || p.ready != null || p.returned) return@synchronized null
        val source = gate.attachSource(nonce,sourceOwner,SuccessCelebrationKind.LOCAL_IMAGE_EDIT,scope)
            ?: return@synchronized null
        EditorSuccessSource().also { p.source = Source(it,source,WeakReference(sourceOwner)) }
    }

    /** Actual source only, after exact private JPEG compression, byte proof and readable decode. */
    fun publishVerified(source: EditorSuccessSource,sourceOwner: Any,scope: ConsentAuthUiNotice,
                        proof: EditorExportProof,foreground: Boolean): Boolean = synchronized(lock) {
        val now = nowLocked() ?: return@synchronized false
        val p = entries.singleOrNull { it.source?.identity === source } ?: return@synchronized false
        val attached = p.source ?: return@synchronized false
        if (attached.owner.get() !== sourceOwner || p.ready != null || p.returned) return@synchronized false
        if (!foreground || p.scope !== scope || !scopeValid(scope) || !proof.valid()) {
            removeLocked(p)
            return@synchronized false
        }
        if (!gate.publishVerified(attached.underlying,sourceOwner,
                SuccessCelebrationFact.EDIT_OUTPUT_READBACK,scope,foreground)) {
            removeLocked(p)
            return@synchronized false
        }
        // Retain only the weak opaque source until the actual return is admitted,
        // so a failure to setResult can revoke its own ready receipt. Source Activity
        // destruction after successful handoff does not prune a ready receipt.
        p.ready = Ready(proof,now)
        true
    }

    /**
     * The caller invokes this only AFTER its independent actual U0 selection/result admission.
     * A correct celebration nonce is never itself a selection or remote consent.
     * URI is hashed in this call and never retained.
     */
    fun acceptReturned(ticket: SuccessCelebrationTicket,targetOwner: Any,scope: ConsentAuthUiNotice,
                       selectionNonce: String?,returnedNonce: String?,resultOk: Boolean,
                       selectionAccepted: Boolean,returnedUri: String?): EditorExportProof? = synchronized(lock) {
        nowLocked() ?: return@synchronized null
        val p = entries.singleOrNull { it.ticket === ticket } ?: return@synchronized null
        if (p.target.get() !== targetOwner || p.returned) return@synchronized null
        val ready = p.ready
        if (p.scope !== scope || !scopeValid(scope) || !resultOk || !selectionAccepted ||
            selectionNonce != p.selectionNonce || returnedNonce != p.ticket.nonce ||
            ready == null || returnedUri == null ||
            editorOutputUriDigest(returnedUri) != ready.proof.uriDigest) {
            removeLocked(p)
            return@synchronized null
        }
        p.returned = true
        p.source = null
        ready.proof
    }

    /** The exact same result is still current, independently read, rendered and mounted; one pulse. */
    fun claimMounted(ticket: SuccessCelebrationTicket,targetOwner: Any,scope: ConsentAuthUiNotice,
                     actualProof: EditorExportProof,foreground: Boolean,mounted: Boolean): SuccessCelebrationPulse? =
        synchronized(lock) {
            nowLocked() ?: return@synchronized null
            val p = entries.singleOrNull { it.ticket === ticket } ?: return@synchronized null
            if (p.target.get() !== targetOwner) return@synchronized null
            if (p.scope !== scope || !scopeValid(scope) || !p.returned ||
                p.ready?.proof != actualProof || !actualProof.valid()) {
                removeLocked(p)
                return@synchronized null
            }
            if (!foreground || !mounted) return@synchronized null
            val result = gate.claimMounted(ticket,targetOwner,scope,foreground,mounted)
            removeLocked(p)
            result
        }

    fun releaseSource(source: EditorSuccessSource,sourceOwner: Any): Boolean = synchronized(lock) {
        nowLocked() ?: return@synchronized false
        val p = entries.singleOrNull { it.source?.identity === source &&
            it.source?.owner?.get() === sourceOwner } ?: return@synchronized false
        removeLocked(p)
        true
    }
    fun cancel(ticket: SuccessCelebrationTicket,targetOwner: Any): Boolean = synchronized(lock) {
        nowLocked() ?: return@synchronized false
        val p = entries.singleOrNull { it.ticket === ticket &&
            it.target.get() === targetOwner } ?: return@synchronized false
        removeLocked(p)
        true
    }
}

internal object EditorSuccessCelebrations {
    const val EXTRA_NONCE = "endwork_editor_success_nonce"
    val returns = EditorSuccessCelebrationRegistry()
}
