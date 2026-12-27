package com.example.mpfor200.screens.ai

import com.example.mpfor200.agent.consent.*
import com.example.mpfor200.screens.localtask.InactiveTaskPointerLease
import com.example.mpfor200.screens.localtask.LocalTaskUiIndex
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

/**
 * Internal composition seam, not a UI-supplied identity. The future trusted factory binds
 * actual UserManager current reference/lease and private consent-only wire. Q has no
 * production factory, URI reader, Android or network entrypoint.
 */
internal interface ConsentPageRuntimeFactory {
    fun currentAuthority(): ConsentAuthSnapshot?
    fun open(expectedExact: ConsentAuthSnapshot, page: ConsentPageProvider): ConsentPageRuntime?
}
internal class ConsentPageRuntime internal constructor(
    internal val authority: ConsentAuthSnapshot,
    internal val lease: ConsentAuthInvalidationLease,
    internal val gate: RemoteImageConsentGate,
    internal val transport: RemoteConsentTransport
) {
    override fun toString() = "ConsentPageRuntime(redacted)"
}

internal enum class ConsentPageMode { CHAT, EDIT }
internal enum class ConsentPageRequest { TEXT_ONLY, EDIT }
internal enum class ConsentFreshSelectionRoute { PICKER, EDITOR }
internal enum class ConsentPageBlock {
    CLOSED, NOT_ELIGIBLE, BUSY, NO_SELECTION, WRONG_MODE, INVALID_TEXT, UNVERIFIED_AUTH,
    LOCAL_POINTER, RESELECT_SOURCE, INVALID_IMAGE, STALE, GENERATION_EXHAUSTED
}
internal enum class ConsentPageEnd { NOT_SENT, UNKNOWN, SERVER_REJECTED }

internal class ConsentSourceHandle internal constructor(internal val version: String) {
    override fun toString() = "ConsentSourceHandle(redacted)"
}
internal class ConsentPreparationHandle internal constructor()
internal class ConsentFreshSelectionHandle internal constructor()
internal class ConsentExecutionHandle internal constructor()

/** Display only; no auth, ticket, source URI, digest or server URL. */
internal class ConsentPendingCard internal constructor(
    val request: ConsentPageRequest, val instruction: String,
    val includesUpload: Boolean, val jpegBytes: Int?, val previousOutcomeUncertain: Boolean
) {
    override fun toString() = "ConsentPendingCard(request=$request, includesUpload=$includesUpload)"
}

internal sealed interface ConsentProposalResult {
    class NeedsPreparation(val handle: ConsentPreparationHandle, val source: ConsentSourceHandle) : ConsentProposalResult
    class Confirm(val card: ConsentPendingCard) : ConsentProposalResult
    data class Rejected(val reason: ConsentPageBlock) : ConsentProposalResult
    data object Ignored : ConsentProposalResult
}
internal sealed interface ConsentPageOutcome {
    data class Ended(val disposition: ConsentPageEnd, val mayHaveDispatched: Boolean,
        val uploadAccepted: Boolean, val phase: RemoteConsentPhase?, val httpStatus: Int? = null) : ConsentPageOutcome
    class Edited(val canonicalUrl: String, val presentation: ConsentEditPresentation) : ConsentPageOutcome {
        override fun toString() = "ConsentPageOutcome.Edited(redacted)"
    }
    class Text(val reply: String, val requiresSeparateToolApproval: Boolean) : ConsentPageOutcome {
        override fun toString() = "ConsentPageOutcome.Text(redacted)"
    }
    data object Ignored : ConsentPageOutcome
}
internal sealed interface ConsentPageView {
    data object Idle : ConsentPageView
    class Preparing(val handle: ConsentPreparationHandle) : ConsentPageView
    class AwaitingConfirmation(val card: ConsentPendingCard) : ConsentPageView
    class Approved(val handle: ConsentExecutionHandle) : ConsentPageView
    data class Running(val phase: RemoteConsentPhase) : ConsentPageView
    class Finished(val outcome: ConsentPageOutcome) : ConsentPageView
}

/**
 * Page-scoped memory only. Never constructs auth or reads URI/history. Only its
 * exact injected consent transport can dispatch a current explicitly approved card.
 * Monitor protects short state and pure gate operations, never actual pointer disk,
 * authority callbacks or transport. Wire current() uses the P memory guard.
 */
internal class ConsentPageController(
    private val factory: ConsentPageRuntimeFactory,
    private val index: LocalTaskUiIndex,
    initialGeneration: Long = 0L
) : ConsentPageProvider {
    private val lock = Any()
    private val sessionId = "session_" + UUID.randomUUID()
    private var generation = initialGeneration.also { require(it >= 0) }
    private var exhausted = false
    private var closed = false
    private var eligible = true
    private var mode = ConsentPageMode.CHAT
    private var raw = ""
    private var source: Source? = null
    private var runtime: RuntimeBinding? = null
    private var active: Operation? = null
    private var freshSelection: FreshSelection? = null
    private var view: ConsentPageView = ConsentPageView.Idle
    private var previousUncertain = false
    private val live = AtomicReference<Published?>(null)

    private enum class SourceKind { FRESH_LOCAL, HISTORICAL, ACCEPTED_REMOTE }
    private class Source(val handle: ConsentSourceHandle, val kind: SourceKind,
        val authority: ConsentAuthSnapshot?, val selectionPointer: InactiveTaskPointerLease? = null)
    private class SelectionAuthority(
        val authority: ConsentAuthSnapshot, val pointer: InactiveTaskPointerLease
    )
    private class FreshSelection(
        val handle: ConsentFreshSelectionHandle, val route: ConsentFreshSelectionRoute,
        val generation: Long, val mode: ConsentPageMode, val source: Source?
    ) {
        var binding: SelectionAuthority? = null
    }
    private class AcceptedFreshSelection(val source: Source, val generation: Long)
    private class RuntimeBinding(val runtime: ConsentPageRuntime, val pointer: InactiveTaskPointerLease)
    private class FrozenPhoto(val snapshot: LocalUploadSnapshot, val bytes: ByteArray)
    private class Operation(val binding: RuntimeBinding, val source: Source, val scope: RemoteConsentScope,
        val request: ConsentPageRequest, val raw: String, val digest: String) {
        var preparation: ConsentPreparationHandle? = null
        var photo: FrozenPhoto? = null
        var action: RemoteConsentAction? = null
        var pending: PendingRemoteConsent? = null
        var card: ConsentPendingCard? = null
        var grant: RemoteConsentGrant? = null
        var execution: ConsentExecutionHandle? = null
        var published: Published? = null
        var started = false
        var job: Job? = null
        var phase: RemoteConsentPhase? = null
        var uploadAccepted = false
    }
    private class Published(val operation: Operation, val page: ConsentPageSnapshot)
    private class Attempt(val generation: Long, val source: Source, val raw: String, val mode: ConsentPageMode,
        val request: ConsentPageRequest, val digest: String, val existing: RuntimeBinding?)
    private class Revoked(val outcome: ConsentPageOutcome.Ended?, val job: Job?)

    fun view(): ConsentPageView = synchronized(lock) { view }

    /** Legacy synthetic fixture entry; production T must use launch-bound begin/accept below. */
    fun selectFreshLocal(): ConsentSourceHandle? {
        val selection = synchronized(lock) {
            if (closed || exhausted || !eligible) return null
            val old = changeLocked(preserveProof = false, markHistorical = false)
            val handle = if (!exhausted) newSource() else null
            if (handle != null) {
                source = Source(handle,SourceKind.FRESH_LOCAL,null)
                previousUncertain = false
            }
            Triple(handle,generation,old)
        }
        selection.third.job?.cancel()
        val handle=selection.first ?: return null
        val auth=authority()
        return synchronized(lock) {
            if (closed || exhausted || !eligible || generation != selection.second || source?.handle !== handle)
                return@synchronized null
            source=Source(handle,SourceKind.FRESH_LOCAL,auth)
            handle
        }
    }

    /**
     * A genuine external source launch only. This is deliberately NOT a consent grant.
     * Close old cloud activity synchronously before the picker/editor opens, then
     * acquire the actual authority and inactive pointer outside the page monitor.
     * A normal expected Activity pause needs no second eligibility change: this
     * already disables cloud dispatch. Unexpected events cancel the handle.
     */
    fun beginFreshSelection(route: ConsentFreshSelectionRoute): ConsentFreshSelectionHandle? {
        val started = synchronized(lock) {
            if (closed || exhausted || !eligible || freshSelection != null) return null
            val old = changeLocked(preserveProof = false, markHistorical = true)
            eligible = false
            val selection = if (exhausted) null else FreshSelection(
                ConsentFreshSelectionHandle(),route,generation,mode,source
            ).also { freshSelection = it }
            selection to old
        }
        started.second.job?.cancel()
        val selection = started.first ?: return null
        val binding = try {
            val auth = authority()
            if (auth == null) {
                discardFreshSelection(selection)
                return null
            }
            val pointer = index.acquireInactiveLease()
            if (pointer == null) {
                discardFreshSelection(selection)
                return null
            }
            val proposed = SelectionAuthority(auth,pointer)
            if (!verifySelectionActual(proposed)) {
                discardFreshSelection(selection)
                return null
            }
            proposed
        } catch (cancel: CancellationException) {
            discardFreshSelection(selection)
            throw cancel
        } catch (_: Exception) {
            discardFreshSelection(selection)
            return null
        }
        val installed = synchronized(lock) {
            if (!matchesSelectionLocked(selection) || selection.binding != null)
                return@synchronized false
            if (binding.pointer.isRevoked()) {
                discardFreshSelectionLocked(selection)
                return@synchronized false
            }
            selection.binding = binding
            true
        }
        if (!installed) return null
        try {
            if (!selectionStillLive(binding)) {
                discardFreshSelection(selection)
                return null
            }
        } catch (cancel: CancellationException) {
            discardFreshSelection(selection)
            throw cancel
        }
        val ready = synchronized(lock) {
            matchesSelectionLocked(selection) && selection.binding === binding &&
                !binding.pointer.isRevoked()
        }
        if (!ready) {
            discardFreshSelection(selection)
            return null
        }
        return selection.handle
    }

    /**
     * Called only for the actual matching one-shot launch callback. Being RESUMED is
     * an additional caller obligation, not a permission from the result Intent.
     * An early callback is not consumed. Wrong route/handle/old callbacks cannot
     * cancel or replace an unrelated pending launch.
     */
    fun acceptFreshSelection(handle: ConsentFreshSelectionHandle, route: ConsentFreshSelectionRoute,
        resumed: Boolean): ConsentSourceHandle? {
        if (!resumed) return null
        val observation = synchronized(lock) {
            val selection = freshSelection ?: return null
            if (selection.handle !== handle || selection.route != route ||
                !matchesSelectionLocked(selection)) return null
            val binding = selection.binding ?: return null
            selection to binding
        }
        val (selection,binding) = observation
        try {
            if (!verifySelectionActual(binding)) {
                discardFreshSelection(selection)
                return null
            }
        } catch (cancel: CancellationException) {
            discardFreshSelection(selection)
            throw cancel
        }
        val accepted = synchronized(lock) {
            if (!matchesSelectionLocked(selection) || selection.binding !== binding)
                return@synchronized null
            if (binding.pointer.isRevoked()) {
                discardFreshSelectionLocked(selection)
                return@synchronized null
            }
            freshSelection = null // single consumption, even if generation is exhausted
            if (!advanceLocked()) return@synchronized null
            val selected = Source(newSource(),SourceKind.FRESH_LOCAL,binding.authority,binding.pointer)
            source = selected
            eligible = true
            previousUncertain = false
            AcceptedFreshSelection(selected,generation)
        } ?: return null

        // Authority is not queried under the page lock. Re-observe after publishing the
        // source and revoke only this exact accepted source on a concurrent change.
        // A new proposal independently checks its captured authority/pointer again.
        try {
            if (!selectionStillLive(binding)) {
                discardAcceptedFreshSelection(accepted)
                return null
            }
        } catch (cancel: CancellationException) {
            discardAcceptedFreshSelection(accepted)
            throw cancel
        }
        val stillAccepted = synchronized(lock) {
            !closed && !exhausted && eligible && generation == accepted.generation &&
                source === accepted.source && !binding.pointer.isRevoked()
        }
        if (!stillAccepted) {
            discardAcceptedFreshSelection(accepted)
            return null
        }
        return accepted.source.handle
    }

    /** Cancellation never restores cloud eligibility; the actual page/lifecycle decides that. */
    fun cancelFreshSelection(handle: ConsentFreshSelectionHandle, route: ConsentFreshSelectionRoute): Boolean =
        synchronized(lock) {
            val selection = freshSelection ?: return@synchronized false
            if (selection.handle !== handle || selection.route != route ||
                !matchesSelectionLocked(selection)) return@synchronized false
            discardFreshSelectionLocked(selection)
        }

    /**
     * R's bounded local preparation runs BEFORE approval, when current() is
     * intentionally null. Check the exact preparation and source, its actual
     * authority and memory pointer lease, and then the exact operation again.
     * No pointer disk read, claim, gate mutation, approval or I/O under the page
     * lock. False is not a cancellation of a different operation.
     */
    fun isPreparationCurrent(handle: ConsentPreparationHandle, selectedSource: ConsentSourceHandle): Boolean {
        val op = synchronized(lock) {
            active?.takeIf { matchesPreparationLocked(it,handle,selectedSource) }
        } ?: return false
        if (!liveBinding(op.binding)) return false
        return synchronized(lock) {
            matchesPreparationLocked(op,handle,selectedSource) && leasesAlive(op.binding)
        }
    }

    /** Historical preview counts as selected for text-only, never edit authority. */
    fun showHistoricalSelection() = event(preserveProof = false, markHistorical = false) {
        source = Source(newSource(),SourceKind.HISTORICAL,null)
        previousUncertain = false
    }
    fun clearSource() = event(preserveProof = false, markHistorical = false) {
        source = null
        previousUncertain = false
    }
    /** Every genuine write, including equal text, invalidates previous approval. */
    fun changePrompt(raw: String) = event(preserveProof = true, markHistorical = false) { this.raw = raw }
    fun changeMode(mode: ConsentPageMode) = event(preserveProof = false, markHistorical = false) {
        this.mode = mode
        if (source?.kind == SourceKind.ACCEPTED_REMOTE) historicalLocked()
    }
    /** Page/local lifecycle changes revoke; never automatically resume a grant. */
    fun setRemoteEligible(value: Boolean) = event(preserveProof = false, markHistorical = !value) {
        eligible = value
    }
    fun reset() = event(preserveProof = false, markHistorical = false) {
        source = null
        raw = ""
        previousUncertain = false
    }
    fun close() {
        val old = synchronized(lock) {
            if (closed) return
            closed = true
            eligible = false
            changeLocked(preserveProof = false, markHistorical = false).also { source = null; raw = "" }
        }
        old.job?.cancel()
    }
    private fun event(preserveProof: Boolean, markHistorical: Boolean, update: () -> Unit) {
        val old = synchronized(lock) {
            if (closed || exhausted) return
            changeLocked(preserveProof,markHistorical).also { if (!exhausted) update() }
        }
        old.job?.cancel()
    }

    /**
     * Proposal only. Actual short pointer read belongs on IO. No approval, claim or call.
     * Concurrent proposals cannot both install an active operation.
     */
    fun propose(request: ConsentPageRequest): ConsentProposalResult {
        val attempt = synchronized(lock) {
            fun reject(r: ConsentPageBlock) = ConsentProposalResult.Rejected(r)
            if (closed) return reject(ConsentPageBlock.CLOSED)
            if (exhausted) return reject(ConsentPageBlock.GENERATION_EXHAUSTED)
            if (!eligible) return reject(ConsentPageBlock.NOT_ELIGIBLE)
            if (active != null) return reject(ConsentPageBlock.BUSY)
            val selected = source ?: return reject(ConsentPageBlock.NO_SELECTION)
            if ((request == ConsentPageRequest.EDIT) != (mode == ConsentPageMode.EDIT))
                return reject(ConsentPageBlock.WRONG_MODE)
            val phase = if (request == ConsentPageRequest.EDIT) RemoteConsentPhase.EDIT else RemoteConsentPhase.TEXT_ONLY
            val digest = RemoteConsentPayload.approvedTextDigest(raw,phase)
                ?: return reject(ConsentPageBlock.INVALID_TEXT)
            if (!advanceLocked()) {
                runtime?.runtime?.gate?.invalidate()
                runtime = null
                return reject(ConsentPageBlock.GENERATION_EXHAUSTED)
            }
            Attempt(generation,selected,raw,mode,request,digest,runtime)
        }
        val auth = authority() ?: return rejectAttempt(attempt,ConsentPageBlock.UNVERIFIED_AUTH)
        val pointer = try { index.acquireInactiveLease() } catch (_: Exception) { null }
            ?: return rejectAttempt(attempt,ConsentPageBlock.LOCAL_POINTER)
        // A T-selected local source must retain the launch pointer all the way to its
        // first remote edit proposal. Enter/exit ABA after selection is not freshness.
        if (request == ConsentPageRequest.EDIT && attempt.source.kind == SourceKind.FRESH_LOCAL &&
            attempt.source.selectionPointer?.let { it !== pointer } == true)
            return rejectAttempt(attempt,ConsentPageBlock.STALE)
        val existing = attempt.existing
        val binding = if (existing != null) {
            if (existing.runtime.authority !== auth || existing.pointer !== pointer || !liveBinding(existing))
                return rejectAttempt(attempt,ConsentPageBlock.STALE)
            existing
        } else {
            val opened = try { factory.open(auth,this) } catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { null }
                ?: return rejectAttempt(attempt,ConsentPageBlock.UNVERIFIED_AUTH)
            if (opened.authority !== auth || opened.lease.isRevoked())
                return rejectAttempt(attempt,ConsentPageBlock.UNVERIFIED_AUTH)
            RuntimeBinding(opened,pointer)
        }
        if (!verifyActual(binding)) return rejectAttempt(attempt,ConsentPageBlock.STALE)
        return synchronized(lock) {
            if (!matchesAttemptLocked(attempt)) return@synchronized ConsentProposalResult.Ignored
            if (!leasesAlive(binding)) {
                changeLocked(preserveProof = false, markHistorical = true)
                return@synchronized ConsentProposalResult.Rejected(ConsentPageBlock.STALE)
            }
            runtime = binding
            val currentScope = scopeFor(binding,attempt.source,generation)
            val op = Operation(binding,attempt.source,currentScope,request,attempt.raw,attempt.digest)
            if (request == ConsentPageRequest.TEXT_ONLY) {
                active = op
                return@synchronized makePendingLocked(op,RemoteConsentAction.TextOnlySelected(op.digest))
            }
            val proof = binding.runtime.gate.trustedImageFor(currentScope)
            if (proof != null) {
                active = op
                return@synchronized makePendingLocked(op,RemoteConsentAction.ExistingRemoteEdit(proof,op.digest))
            }
            if (attempt.source.kind != SourceKind.FRESH_LOCAL || attempt.source.authority !== auth)
                return@synchronized ConsentProposalResult.Rejected(ConsentPageBlock.RESELECT_SOURCE)
            val preparation = ConsentPreparationHandle()
            op.preparation = preparation
            active = op
            view = ConsentPageView.Preparing(preparation)
            ConsentProposalResult.NeedsPreparation(preparation,attempt.source.handle)
        }
    }

    /**
     * R supplies exact pixel-reencoded JPEG later. Q freezes same current preparation
     * bytes before confirmation; marker/cap check is not Android decoding/metadata proof.
     */
    fun finishPreparation(handle: ConsentPreparationHandle, jpeg: ByteArray): ConsentProposalResult {
        val op = synchronized(lock) {
            active?.takeIf { it.preparation === handle && it.pending == null }
        } ?: return ConsentProposalResult.Ignored
        if (!verifyActual(op.binding)) return rejectOperation(op,ConsentPageBlock.STALE)
        if (jpeg.size.toLong() !in 4L..MAX_CONSENT_JPEG_BYTES)
            return rejectOperation(op,ConsentPageBlock.INVALID_IMAGE)
        val frozen = jpeg.clone()
        if (!jpegSignature(frozen)) return rejectOperation(op,ConsentPageBlock.INVALID_IMAGE)
        val snapshot = LocalUploadSnapshot(op.source.handle.version,"snapshot_" + UUID.randomUUID(),
            RemoteConsentPayload.digestBytes(frozen),frozen.size.toLong(),"image/jpeg")
        return synchronized(lock) {
            if (!matchesOperationLocked(op) || op.preparation !== handle || op.pending != null)
                return@synchronized ConsentProposalResult.Ignored
            if (!leasesAlive(op.binding)) {
                changeLocked(preserveProof = false, markHistorical = true)
                return@synchronized ConsentProposalResult.Rejected(ConsentPageBlock.STALE)
            }
            op.photo = FrozenPhoto(snapshot,frozen)
            op.preparation = null
            makePendingLocked(op,RemoteConsentAction.LocalImageEdit(snapshot,op.digest))
        }
    }

    /** Display from these exact frozen bytes, never a later URI read. */
    fun previewJpeg(card: ConsentPendingCard): ByteArray? {
        val op = synchronized(lock) { active?.takeIf { it.card === card && it.grant == null } } ?: return null
        // Even local preview bytes are scoped to the current authority and pointer lease.
        if (!liveBinding(op.binding)) { revokeExact(op); return null }
        return synchronized(lock) {
            if (!matchesOperationLocked(op) || op.card !== card || op.grant != null ||
                !leasesAlive(op.binding)) null else op.photo?.bytes?.clone()
        }
    }

    private fun makePendingLocked(op: Operation, action: RemoteConsentAction): ConsentProposalResult {
        val pending = op.binding.runtime.gate.propose(op.scope,action)
        if (pending == null) {
            active = null
            op.photo = null
            view = ConsentPageView.Idle
            return ConsentProposalResult.Rejected(ConsentPageBlock.STALE)
        }
        op.action = action
        op.pending = pending
        val card = ConsentPendingCard(op.request,op.raw,
            action is RemoteConsentAction.LocalImageEdit,op.photo?.bytes?.size,previousUncertain)
        op.card = card
        view = ConsentPageView.AwaitingConfirmation(card)
        return ConsentProposalResult.Confirm(card)
    }

    /** Only explicit current card click may publish a one-shot execution. */
    fun approve(card: ConsentPendingCard): ConsentExecutionHandle? {
        val op = synchronized(lock) { active?.takeIf { it.card === card && it.grant == null } } ?: return null
        if (!verifyActual(op.binding)) { revokeExact(op); return null }
        return synchronized(lock) {
            if (!matchesOperationLocked(op) || op.card !== card || op.grant != null) return@synchronized null
            if (!leasesAlive(op.binding)) {
                changeLocked(preserveProof = false, markHistorical = true)
                return@synchronized null
            }
            val pending = op.pending ?: return@synchronized null
            val action = op.action ?: return@synchronized null
            val grant = op.binding.runtime.gate.approve(pending,op.scope,action) ?: return@synchronized null
            val handle = ConsentExecutionHandle()
            val page = ConsentPageSnapshot(sessionId,op.scope.sourceVersion,op.scope.requestGeneration,
                pending.actionId,true,true,op.digest)
            val publication = Published(op,page)
            op.grant = grant
            op.execution = handle
            op.published = publication
            live.set(publication)
            view = ConsentPageView.Approved(handle)
            handle
        }
    }

    /**
     * Stable same object for entire bundle including UPLOAD -> EDIT. No pointer disk read,
     * UI/Compose or network here. Stale checks can revoke only the exact observed op.
     */
    override fun current(): ConsentPageSnapshot? {
        val publication = live.get() ?: return null
        if (!liveBinding(publication.operation.binding)) {
            revokeExact(publication.operation)
            return null
        }
        return publication.page.takeIf { live.get() === publication }
    }

    /** Idle/confirm UI can explicitly re-observe, with actual short pointer check on IO. */
    fun refresh() {
        val observed = synchronized(lock) { active to runtime }
        val binding = observed.second ?: return
        if (verifyActual(binding)) return
        val old = synchronized(lock) {
            if (active !== observed.first || runtime !== binding) return
            changeLocked(preserveProof = false, markHistorical = true)
        }
        old.job?.cancel()
    }

    fun cancelPreparation(handle: ConsentPreparationHandle): ConsentPageOutcome =
        cancelExact { it.preparation === handle }
    fun cancelCard(card: ConsentPendingCard): ConsentPageOutcome =
        cancelExact { it.card === card && it.grant == null }
    fun cancelExecution(handle: ConsentExecutionHandle): ConsentPageOutcome =
        cancelExact { it.execution === handle }
    private fun cancelExact(match: (Operation) -> Boolean): ConsentPageOutcome {
        val old = synchronized(lock) {
            val op = active ?: return ConsentPageOutcome.Ignored
            if (!match(op)) return ConsentPageOutcome.Ignored
            changeLocked(preserveProof = false, markHistorical = false)
        }
        old.job?.cancel()
        return old.outcome ?: ConsentPageOutcome.Ignored
    }

    /** Only one execution of an approved handle. UI never receives or claims a ticket. */
    suspend fun execute(handle: ConsentExecutionHandle): ConsentPageOutcome = coroutineScope {
        val job = currentCoroutineContext()[Job]
        val op = synchronized(lock) {
            val current = active ?: return@coroutineScope ConsentPageOutcome.Ignored
            if (current.execution !== handle || current.grant == null || current.started ||
                live.get() !== current.published) return@coroutineScope ConsentPageOutcome.Ignored
            current.started = true
            current.job = job
            current
        }
        try {
            val transport = op.binding.runtime.transport
            when (op.action) {
                is RemoteConsentAction.LocalImageEdit -> {
                    val upload = claim(op,RemoteConsentPhase.UPLOAD) ?: return@coroutineScope finishInterrupted(op)
                    val bytes = synchronized(lock) {
                        if (matchesOperationLocked(op)) op.photo?.bytes?.clone() else null
                    } ?: return@coroutineScope finishInterrupted(op)
                    val result = transport.upload(upload,bytes,op.raw)
                    if (result !is ConsentTransportResult.Uploaded)
                        return@coroutineScope finishResult(op,result,RemoteConsentPhase.UPLOAD)
                    if (!acceptUpload(op,result.proof)) return@coroutineScope finishInterrupted(op)
                    // Same immutable page/source/action. New actual pointer check before EDIT.
                    val edit = claim(op,RemoteConsentPhase.EDIT) ?: return@coroutineScope finishInterrupted(op)
                    finishResult(op,transport.edit(edit,op.raw),RemoteConsentPhase.EDIT)
                }
                is RemoteConsentAction.ExistingRemoteEdit -> {
                    val edit = claim(op,RemoteConsentPhase.EDIT) ?: return@coroutineScope finishInterrupted(op)
                    finishResult(op,transport.edit(edit,op.raw),RemoteConsentPhase.EDIT)
                }
                is RemoteConsentAction.TextOnlySelected -> {
                    val text = claim(op,RemoteConsentPhase.TEXT_ONLY) ?: return@coroutineScope finishInterrupted(op)
                    finishResult(op,transport.textOnly(text,op.raw),RemoteConsentPhase.TEXT_ONLY)
                }
                null -> finishInterrupted(op)
            }
        } catch (cancel: CancellationException) {
            revokeExact(op,cancelJob = false)
            throw cancel
        } catch (_: Exception) {
            finishInterrupted(op)
        }
    }

    private suspend fun claim(op: Operation, phase: RemoteConsentPhase): RemoteDispatchTicket? {
        currentCoroutineContext().ensureActive()
        if (!verifyActual(op.binding)) return null
        currentCoroutineContext().ensureActive()
        return synchronized(lock) {
            if (!isPublishedLocked(op) || !leasesAlive(op.binding)) return@synchronized null
            val grant = op.grant ?: return@synchronized null
            val action = op.action ?: return@synchronized null
            val ticket = op.binding.runtime.gate.claim(grant,phase,op.scope,action) ?: return@synchronized null
            op.phase = phase
            view = ConsentPageView.Running(phase)
            ticket
        }
    }

    private fun acceptUpload(op: Operation, proof: TrustedRemoteImage): Boolean = synchronized(lock) {
        if (!isPublishedLocked(op) || !leasesAlive(op.binding) || op.phase != RemoteConsentPhase.UPLOAD ||
            op.binding.runtime.gate.status().state != RemoteConsentState.EDIT_READY ||
            op.binding.runtime.gate.trustedImageFor(op.scope) !== proof) return@synchronized false
        op.uploadAccepted = true
        op.photo = null
        true
    }

    private suspend fun finishResult(op: Operation, result: ConsentTransportResult,
        phase: RemoteConsentPhase): ConsentPageOutcome {
        currentCoroutineContext().ensureActive()
        if (!verifyActual(op.binding)) return finishInterrupted(op)
        currentCoroutineContext().ensureActive()
        return synchronized(lock) {
            if (!isPublishedLocked(op)) return@synchronized ConsentPageOutcome.Ignored
            if (!leasesAlive(op.binding)) return@synchronized endLocked(op)
            val outcome = when (result) {
                is ConsentTransportResult.Edited -> {
                    if (phase != RemoteConsentPhase.EDIT ||
                        op.binding.runtime.gate.status().state != RemoteConsentState.SETTLED_SUCCESS)
                        return@synchronized endLocked(op)
                    val proof = result.proof
                    live.set(null)
                    if (!advanceLocked()) return@synchronized endLocked(op)
                    // Actual edit minted NEW source; do not query its proof in the old scope.
                    val newScope = op.scope.copy(sourceVersion = proof.sourceVersion,requestGeneration = generation)
                    if (proof.originatingActionId != op.pending?.actionId ||
                        proof.issuedBy != RemoteConsentPhase.EDIT ||
                        op.binding.runtime.gate.trustedImageFor(newScope) !== proof || !leasesAlive(op.binding))
                        return@synchronized endLocked(op)
                    source = Source(ConsentSourceHandle(proof.sourceVersion),SourceKind.ACCEPTED_REMOTE,
                        op.binding.runtime.authority)
                    raw = ""
                    previousUncertain = false
                    ConsentPageOutcome.Edited(proof.canonicalUrl,result.presentation)
                }
                is ConsentTransportResult.Text -> {
                    if (phase != RemoteConsentPhase.TEXT_ONLY ||
                        op.binding.runtime.gate.status().state != RemoteConsentState.SETTLED_SUCCESS)
                        return@synchronized endLocked(op)
                    live.set(null)
                    if (!advanceLocked() || !leasesAlive(op.binding)) return@synchronized endLocked(op)
                    raw = ""
                    ConsentPageOutcome.Text(result.reply,result.requiresSeparateToolApproval)
                }
                is ConsentTransportResult.Ended -> {
                    val known = result.status.state == RemoteConsentState.KNOWN_FAILURE
                    val may = result.status.mayHaveDispatched || op.uploadAccepted
                    val disposition = if (known) ConsentPageEnd.SERVER_REJECTED
                        else if (may) ConsentPageEnd.UNKNOWN else ConsentPageEnd.NOT_SENT
                    if (disposition == ConsentPageEnd.UNKNOWN) previousUncertain = true
                    ConsentPageOutcome.Ended(disposition,may,op.uploadAccepted,phase,result.httpStatus)
                }
                ConsentTransportResult.Ignored, is ConsentTransportResult.Uploaded -> return@synchronized endLocked(op)
            }
            finishLocked(op,outcome)
        }
    }

    private fun finishInterrupted(op: Operation): ConsentPageOutcome = synchronized(lock) {
        if (active !== op) return@synchronized ConsentPageOutcome.Ignored
        endLocked(op)
    }

    private fun endLocked(op: Operation): ConsentPageOutcome.Ended {
        live.set(null)
        val status = op.binding.runtime.gate.invalidate()
        runtime = null
        if (source?.kind == SourceKind.ACCEPTED_REMOTE) historicalLocked()
        val outcome = stopped(op,status)
        if (outcome.mayHaveDispatched) previousUncertain = true
        finishLocked(op,outcome)
        return outcome
    }

    private fun finishLocked(op: Operation, outcome: ConsentPageOutcome): ConsentPageOutcome {
        live.set(null)
        active = null
        op.photo = null
        op.job = null
        view = ConsentPageView.Finished(outcome)
        return outcome
    }

    /** Invalidate only the exact observed old op, cancel coroutine outside the monitor. */
    private fun revokeExact(op: Operation, cancelJob: Boolean = true) {
        val old = synchronized(lock) {
            if (active !== op) return
            changeLocked(preserveProof = false, markHistorical = true)
        }
        if (cancelJob) old.job?.cancel()
    }

    private fun rejectOperation(op: Operation, reason: ConsentPageBlock): ConsentProposalResult {
        val old = synchronized(lock) {
            if (active !== op) return ConsentProposalResult.Ignored
            changeLocked(preserveProof = false, markHistorical = reason == ConsentPageBlock.STALE)
        }
        old.job?.cancel()
        return ConsentProposalResult.Rejected(reason)
    }

    private fun rejectAttempt(attempt: Attempt, reason: ConsentPageBlock): ConsentProposalResult {
        synchronized(lock) {
            if (!matchesAttemptLocked(attempt)) return ConsentProposalResult.Ignored
            if (reason in setOf(ConsentPageBlock.STALE,ConsentPageBlock.UNVERIFIED_AUTH,ConsentPageBlock.LOCAL_POINTER))
                changeLocked(preserveProof = false, markHistorical = true)
        }
        return ConsentProposalResult.Rejected(reason)
    }

    /** Page lock only. Gate is pure and never calls the provider. */
    private fun changeLocked(preserveProof: Boolean, markHistorical: Boolean): Revoked {
        freshSelection = null
        live.set(null)
        val op = active
        val binding = runtime
        val next = advanceLocked()
        val selected = source
        val preserve = preserveProof && next && eligible && !closed && selected != null && binding != null &&
            leasesAlive(binding) && selected.authority === binding.runtime.authority
        val status = if (binding == null) null else if (preserve)
            binding.runtime.gate.invalidate(scopeFor(binding,requireNotNull(selected),generation))
        else binding.runtime.gate.invalidate()
        val outcome = op?.let { stopped(it,status) }
        val oldJob = op?.job
        op?.photo = null
        op?.job = null
        active = null
        if (!preserve) {
            runtime = null
            if (markHistorical || source?.kind == SourceKind.ACCEPTED_REMOTE) historicalLocked()
        }
        if (outcome?.mayHaveDispatched == true) previousUncertain = true
        view = outcome?.let { ConsentPageView.Finished(it) } ?: ConsentPageView.Idle
        return Revoked(outcome,oldJob)
    }

    private fun stopped(op: Operation, status: RemoteConsentStatus?): ConsentPageOutcome.Ended {
        // A preparation has no grant; do not inherit dispatch history from an earlier terminal action.
        val may = (op.grant != null && status?.mayHaveDispatched == true) || op.uploadAccepted
        return ConsentPageOutcome.Ended(if (may) ConsentPageEnd.UNKNOWN else ConsentPageEnd.NOT_SENT,
            may,op.uploadAccepted,op.phase)
    }
    private fun advanceLocked(): Boolean {
        if (exhausted || generation == Long.MAX_VALUE) {
            exhausted = true
            return false
        }
        generation++
        return true
    }
    private fun historicalLocked() {
        if (source != null) source = Source(newSource(),SourceKind.HISTORICAL,null)
    }
    private fun matchesSelectionLocked(selection: FreshSelection): Boolean =
        !closed && !exhausted && !eligible && active == null && runtime == null &&
            freshSelection === selection && generation == selection.generation &&
            mode == selection.mode && source === selection.source

    private fun discardFreshSelectionLocked(selection: FreshSelection): Boolean {
        if (freshSelection !== selection) return false
        freshSelection = null
        // A failed/cancelled external selection never restores cloud eligibility.
        // Only the actual page may do that after the proper lifecycle/local checks.
        advanceLocked()
        return true
    }

    private fun discardFreshSelection(selection: FreshSelection) =
        synchronized(lock) { discardFreshSelectionLocked(selection) }

    private fun discardAcceptedFreshSelection(accepted: AcceptedFreshSelection) {
        val old = synchronized(lock) {
            if (source !== accepted.source || generation != accepted.generation) return
            eligible = false
            changeLocked(preserveProof = false, markHistorical = true)
        }
        old.job?.cancel()
    }

    /** Real short source-selection pointer reads are always outside the page monitor. */
    private fun verifySelectionActual(binding: SelectionAuthority): Boolean = try {
        !binding.pointer.isRevoked() && authority() === binding.authority &&
            index.verifyInactive(binding.pointer) && authority() === binding.authority &&
            !binding.pointer.isRevoked()
    } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { false }

    /** No disk at the final selection boundary; P writers revoke the exact memory lease. */
    private fun selectionStillLive(binding: SelectionAuthority): Boolean = try {
        !binding.pointer.isRevoked() && index.isCurrent(binding.pointer) &&
            authority() === binding.authority && !binding.pointer.isRevoked()
    } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { false }

    private fun matchesPreparationLocked(op: Operation, handle: ConsentPreparationHandle,
        selectedSource: ConsentSourceHandle): Boolean =
        matchesOperationLocked(op) && op.source.handle === selectedSource &&
            op.preparation === handle && op.pending == null && op.grant == null &&
            op.card == null && op.photo == null && !op.started

    private fun newSource() = ConsentSourceHandle("source_" + UUID.randomUUID())
    private fun scopeFor(binding: RuntimeBinding, selected: Source, generation: Long): RemoteConsentScope {
        val auth = binding.runtime.authority
        return RemoteConsentScope(auth.ownerId,sessionId,auth.authEpoch,auth.fingerprint,
            selected.handle.version,generation,true,true)
    }
    private fun matchesAttemptLocked(attempt: Attempt): Boolean =
        !closed && !exhausted && eligible && active == null && generation == attempt.generation &&
            source === attempt.source && mode == attempt.mode && raw == attempt.raw && runtime === attempt.existing
    private fun matchesOperationLocked(op: Operation): Boolean =
        active === op && runtime === op.binding && !closed && !exhausted && eligible &&
            source === op.source && generation == op.scope.requestGeneration && raw == op.raw
    private fun isPublishedLocked(op: Operation): Boolean =
        matchesOperationLocked(op) && op.published != null && live.get() === op.published
    private fun authority(): ConsentAuthSnapshot? =
        try { factory.currentAuthority() } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { null }
    /** Volatile flags only; never acquire a foreign monitor under the page lock. */
    private fun leasesAlive(binding: RuntimeBinding): Boolean =
        !binding.runtime.lease.isRevoked() && !binding.pointer.isRevoked()
    /** Actual short phase checks outside page monitor; no network. */
    private fun verifyActual(binding: RuntimeBinding): Boolean = try {
        leasesAlive(binding) && authority() === binding.runtime.authority &&
            index.verifyInactive(binding.pointer) && authority() === binding.runtime.authority && leasesAlive(binding)
    } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { false }
    /** Final wire guard never touches disk; P writes revoke the memory lease. */
    private fun liveBinding(binding: RuntimeBinding): Boolean = try {
        leasesAlive(binding) && index.isCurrent(binding.pointer) &&
            authority() === binding.runtime.authority && leasesAlive(binding)
    } catch (_: Exception) { false }
    private fun jpegSignature(bytes: ByteArray): Boolean =
        bytes.size >= 4 && bytes[0] == (-1).toByte() && bytes[1] == (-40).toByte() &&
            bytes[bytes.size-2] == (-1).toByte() && bytes.last() == (-39).toByte()
}
