package com.example.mpfor200.screens.ai

import com.example.mpfor200.agent.consent.RemoteConsentPayload
import com.example.mpfor200.agent.consent.RemoteConsentPhase
import com.example.mpfor200.screens.localtask.LocalTaskSendRoute

/** An invalidation observation, never an authentication or transport grant. */
internal class ConsentUiAuthMark(
    val reference: Any, val sequence: Long, val available: Boolean, val terminal: Boolean
) {
    val valid: Boolean get() = sequence >= 0 && (!terminal || !available) &&
        (sequence != Long.MAX_VALUE || terminal)
    fun same(other: ConsentUiAuthMark?): Boolean = other != null &&
        reference === other.reference && sequence == other.sequence &&
        available == other.available && terminal == other.terminal
    override fun toString() = "ConsentUiAuthMark(redacted)"
}

internal enum class ConsentUiLifecycle { RESUMED, EXPECTED_SELECTION_PAUSE, PAUSED, EXITED }
internal enum class ConsentUiLocalBoundary { ORDINARY, LOCAL_OR_UNKNOWN }

/** Reference-only presentation evidence. The actual Q controller still owns source authority. */
internal class ConsentUiHistoricalMarker internal constructor()
internal sealed interface ConsentUiSelection {
    data object None : ConsentUiSelection
    class Historical(val marker: ConsentUiHistoricalMarker) : ConsentUiSelection
    /** Explicit current local-only preview, never a Q image or text authorization. */
    class LocalPreviewOnly(val marker: ConsentUiHistoricalMarker) : ConsentUiSelection
    class Fresh(val handle: ConsentSourceHandle) : ConsentUiSelection
    class AcceptedRemote(val accepted: ConsentPageOutcome.Edited) : ConsentUiSelection
}

/** Null means not established, not absence. Include every old and new image path. */
internal data class ConsentUiImagePresence(
    val pickedUri: Boolean?, val currentUrl: Boolean?, val uploadedUrl: Boolean?,
    val consentSelection: Boolean?, val selectionPending: Boolean?
) {
    val allKnown: Boolean get() = pickedUri != null && currentUrl != null &&
        uploadedUrl != null && consentSelection != null && selectionPending != null
    val anyImage: Boolean get() = pickedUri == true || currentUrl == true ||
        uploadedUrl == true || consentSelection == true
    val definitelyNone: Boolean get() = allKnown && !anyImage && selectionPending == false
    override fun toString() = "ConsentUiImagePresence(redacted)"
}

internal sealed interface ConsentUiSendDecision {
    data object Blocked : ConsentUiSendDecision
    data object SelectPhoto : ConsentUiSendDecision
    data object ConfirmTextOnly : ConsentUiSendDecision
    data object WorkChoice : ConsentUiSendDecision
    data object ReselectForCloud : ConsentUiSendDecision
    class Local(val route: LocalTaskSendRoute) : ConsentUiSendDecision
    class LegacyNoImage(val route: LocalTaskSendRoute) : ConsentUiSendDecision
}

/** Memory-only fence. It contains no identity credentials, URI, text, or image bytes. */
internal class ConsentUiFence internal constructor(
    internal val page: Any, internal val controller: Any?, internal val auth: ConsentUiAuthMark?,
    internal val revision: Long, internal val mode: ConsentPageMode,
    internal val local: ConsentUiLocalBoundary, internal val selection: ConsentUiSelection
) {
    override fun toString() = "ConsentUiFence(redacted)"
}

internal class ConsentUiLaunchTicket internal constructor(
    internal val fence: ConsentUiFence, val qHandle: ConsentFreshSelectionHandle,
    val route: ConsentFreshSelectionRoute, internal val nonce: String
) {
    override fun toString() = "ConsentUiLaunchTicket(redacted)"
}

/** Separate local-only launch; no Q handle, no photo preparation authority. */
internal class ConsentUiLocalLaunchTicket internal constructor(
    internal val fence: ConsentUiFence, val route: ConsentFreshSelectionRoute, internal val nonce: String
) {
    override fun toString() = "ConsentUiLocalLaunchTicket(redacted)"
}

internal enum class ConsentUiCallbackDecision { DROP, DEFER_UNTIL_RESUMED, ACCEPT_CURRENT }

internal class ConsentUiOperationTicket internal constructor(
    internal val fence: ConsentUiFence, val request: ConsentPageRequest, internal val promptDigest: String
) {
    override fun toString() = "ConsentUiOperationTicket(request=$request)"
}

/** Set only after the actual frozen Q preview was successfully decoded and displayed. */
internal class ConsentUiPreviewMark internal constructor(
    val card: ConsentPendingCard, internal val displayed: Any, val jpegBytes: Int
) {
    override fun toString() = "ConsentUiPreviewMark(redacted)"
}

internal sealed interface ConsentUiOperationStage {
    data object Proposing : ConsentUiOperationStage
    class Preparing(val handle: ConsentPreparationHandle, val source: ConsentSourceHandle) : ConsentUiOperationStage
    class Card(val card: ConsentPendingCard, val preview: ConsentUiPreviewMark? = null) : ConsentUiOperationStage
    class Approved(val handle: ConsentExecutionHandle, val includesUpload: Boolean) : ConsentUiOperationStage
    class Executing(val handle: ConsentExecutionHandle, val includesUpload: Boolean) : ConsentUiOperationStage
}

internal class ConsentUiActiveOperation(
    val ticket: ConsentUiOperationTicket, val stage: ConsentUiOperationStage
) {
    override fun toString() = "ConsentUiActiveOperation(redacted)"
}

internal enum class ConsentUiFinishKind { NOT_SENT, UNKNOWN, SERVER_REJECTED, EDITED, TEXT, IGNORED }

/** Redacted terminal presentation only. Never authorizes a repeat or a follow-up tool. */
internal class ConsentUiFinished(
    val kind: ConsentUiFinishKind, val mayHaveDispatched: Boolean, val uploadAccepted: Boolean,
    val phase: RemoteConsentPhase? = null, val httpStatus: Int? = null,
    val accepted: ConsentPageOutcome? = null, val requiresSeparateToolApproval: Boolean = false
) {
    override fun toString() = "ConsentUiFinished(kind=$kind, mayHaveDispatched=$mayHaveDispatched, uploadAccepted=$uploadAccepted)"
}

/** Immutable per-page memory; caller must separately revoke the actual Q controller on every real event. */
@ConsistentCopyVisibility
internal data class ConsentWorkspaceUiState internal constructor(
    val page: Any, val controller: Any?, val auth: ConsentUiAuthMark?, val revision: Long,
    val mode: ConsentPageMode, val local: ConsentUiLocalBoundary, val lifecycle: ConsentUiLifecycle,
    val closed: Boolean, val selection: ConsentUiSelection = ConsentUiSelection.None,
    val launch: ConsentUiLaunchTicket? = null, val active: ConsentUiActiveOperation? = null,
    val finished: ConsentUiFinished? = null, val block: ConsentPageBlock? = null,
    val localLaunch: ConsentUiLocalLaunchTicket? = null
) {
    override fun toString() = "ConsentWorkspaceUiState(redacted)"
}

/**
 * Pure frontend presentation/routing fence. It does not open the controller, read a photo,
 * authenticate, approve, dispatch, persist, retry, or execute tools. The caller must obtain
 * all Q handles/proposals/outcomes from its exact live controller and re-check real lifecycle,
 * local pointer and current auth observation; these UI checks cannot replace Q's own authority.
 */
internal object ConsentWorkspaceUiBoundary {
    fun initial(page: Any, controller: Any?, auth: ConsentUiAuthMark?, mode: ConsentPageMode,
        local: ConsentUiLocalBoundary = ConsentUiLocalBoundary.LOCAL_OR_UNKNOWN,
        resumed: Boolean = false, initialRevision: Long = 0L): ConsentWorkspaceUiState {
        val closed = initialRevision < 0 || initialRevision == Long.MAX_VALUE ||
            auth?.let { !it.valid || it.terminal } == true
        return ConsentWorkspaceUiState(page, if (closed) null else controller, auth,
            initialRevision.coerceAtLeast(0), mode, local,
            if (closed) ConsentUiLifecycle.EXITED else if (resumed) ConsentUiLifecycle.RESUMED else ConsentUiLifecycle.PAUSED,
            closed)
    }

    private fun authSame(a: ConsentUiAuthMark?, b: ConsentUiAuthMark?) =
        if (a == null) b == null else a.same(b)

    fun fence(state: ConsentWorkspaceUiState) = ConsentUiFence(state.page,state.controller,state.auth,
        state.revision,state.mode,state.local,state.selection)

    fun current(state: ConsentWorkspaceUiState, expected: ConsentUiFence): Boolean =
        !state.closed && state.page === expected.page && state.controller === expected.controller &&
            authSame(state.auth,expected.auth) && state.revision == expected.revision &&
            state.mode == expected.mode && state.local == expected.local && state.selection === expected.selection

    /** Repeated IME edits may share an owner; never cross source, page, auth or mode replacement. */
    fun sameInputOwner(state: ConsentWorkspaceUiState, expected: ConsentUiFence): Boolean =
        !state.closed && state.page === expected.page && state.controller === expected.controller &&
            authSame(state.auth,expected.auth) && state.mode == expected.mode &&
            state.local == expected.local && state.selection === expected.selection

    /** Caller separately re-observes actual notice immediately before/after the private disk write. */
    fun canWriteOrdinaryHistory(state: ConsentWorkspaceUiState, page: Any,
        notice: ConsentUiAuthMark, permitted: Boolean): Boolean = permitted && !state.closed &&
        state.page === page && state.auth?.same(notice) == true && state.local == ConsentUiLocalBoundary.ORDINARY &&
        state.selection === ConsentUiSelection.None && state.launch == null && state.localLaunch == null && state.active == null

    private fun ordinaryResumed(state: ConsentWorkspaceUiState) =
        !state.closed && state.local == ConsentUiLocalBoundary.ORDINARY &&
            state.lifecycle == ConsentUiLifecycle.RESUMED

    private fun remoteReady(state: ConsentWorkspaceUiState) = ordinaryResumed(state) &&
        state.controller != null && state.auth?.let { it.valid && it.available && !it.terminal } == true

    private fun advance(state: ConsentWorkspaceUiState, controller: Any? = state.controller,
        auth: ConsentUiAuthMark? = state.auth, mode: ConsentPageMode = state.mode,
        local: ConsentUiLocalBoundary = state.local, lifecycle: ConsentUiLifecycle = state.lifecycle,
        selection: ConsentUiSelection = ConsentUiSelection.None, forceClose: Boolean = false): ConsentWorkspaceUiState {
        if (state.closed) return state
        val terminal = forceClose || state.revision >= Long.MAX_VALUE - 1
        val next = if (state.revision == Long.MAX_VALUE) state.revision else state.revision + 1
        return ConsentWorkspaceUiState(state.page, if (terminal) null else controller, auth,
            next, mode,local, if (terminal) ConsentUiLifecycle.EXITED else lifecycle, terminal,
            if (terminal) ConsentUiSelection.None else selection)
    }

    /** Underlying opaque notice reference matters, not the temporary wrapper identity. */
    fun observeAuth(state: ConsentWorkspaceUiState, page: Any, mark: ConsentUiAuthMark?): ConsentWorkspaceUiState {
        if (state.closed || state.page !== page) return state
        if (mark == null || !mark.valid)
            return if (state.auth == null && state.controller == null && state.selection === ConsentUiSelection.None &&
                state.launch == null && state.localLaunch == null && state.active == null && state.finished == null) state
            else advance(state,controller = null,forceClose = true)
        val previous = state.auth
        if (previous != null && mark.sequence < previous.sequence) return state
        if (previous != null && mark.sequence == previous.sequence) {
            return if (previous.same(mark)) state else advance(state,controller = null,auth = mark,forceClose = true)
        }
        // A genuinely new notice invalidates even the same account/token and never reuses old Q.
        return advance(state,controller = null,auth = mark,forceClose = mark.terminal)
    }

    fun attachController(state: ConsentWorkspaceUiState, expected: ConsentUiFence,
        controller: Any): ConsentWorkspaceUiState {
        if (!current(state,expected) || state.auth?.let { it.valid && !it.terminal } != true) return state
        return if (state.controller === controller) state else advance(state,controller = controller)
    }

    /** Actual user writes, including equal text or mode, advance the presentation revision. */
    fun promptWritten(state: ConsentWorkspaceUiState, expected: ConsentUiFence): ConsentWorkspaceUiState =
        if (!current(state,expected)) state else advance(state,selection = state.selection)

    fun modeWritten(state: ConsentWorkspaceUiState, expected: ConsentUiFence,
        mode: ConsentPageMode): ConsentWorkspaceUiState =
        if (!current(state,expected)) state
        else advance(state,mode = mode,selection = when (val selected = state.selection) {
            is ConsentUiSelection.AcceptedRemote -> ConsentUiSelection.Historical(ConsentUiHistoricalMarker())
            else -> selected
        })

    fun setHistoricalSelection(state: ConsentWorkspaceUiState, expected: ConsentUiFence,
        marker: ConsentUiHistoricalMarker): ConsentWorkspaceUiState =
        if (!current(state,expected) || !ordinaryResumed(state)) state
        else advance(state,selection = ConsentUiSelection.Historical(marker))

    fun clearSelectionOrReset(state: ConsentWorkspaceUiState, expected: ConsentUiFence): ConsentWorkspaceUiState =
        if (!current(state,expected)) state else advance(state)

    /** Even a same-value pointer transition can invalidate work, so not a boolean optimization. */
    fun localChanged(state: ConsentWorkspaceUiState, expected: ConsentUiFence,
        local: ConsentUiLocalBoundary): ConsentWorkspaceUiState =
        if (!current(state,expected)) state else advance(state,local = local)

    fun exit(state: ConsentWorkspaceUiState, page: Any): ConsentWorkspaceUiState =
        if (state.page !== page) state else advance(state,forceClose = true)

    fun pause(state: ConsentWorkspaceUiState, page: Any, controller: Any?,
        expectedLaunch: ConsentUiLaunchTicket?, expectedLocalLaunch: ConsentUiLocalLaunchTicket? = null): ConsentWorkspaceUiState {
        if (state.closed || state.page !== page || state.controller !== controller) return state
        val exactQ = expectedLaunch != null && state.launch === expectedLaunch &&
            current(state,expectedLaunch.fence)
        val exactLocal = expectedLocalLaunch != null && state.localLaunch === expectedLocalLaunch &&
            current(state,expectedLocalLaunch.fence)
        return if ((exactQ || exactLocal) && state.local == ConsentUiLocalBoundary.ORDINARY)
            // Only the already-launched OS roundtrip may survive; neither ticket grants transport.
            state.copy(lifecycle = ConsentUiLifecycle.EXPECTED_SELECTION_PAUSE)
        else advance(state,lifecycle = ConsentUiLifecycle.PAUSED)
    }

    fun resume(state: ConsentWorkspaceUiState, page: Any, controller: Any?): ConsentWorkspaceUiState =
        if (state.closed || state.page !== page || state.controller !== controller) state
        else state.copy(lifecycle = ConsentUiLifecycle.RESUMED)

    /** Existing private preflight must run before this function; no selected input goes to legacy. */
    fun routeSend(state: ConsentWorkspaceUiState, preflight: LocalTaskSendRoute,
        images: ConsentUiImagePresence): ConsentUiSendDecision {
        // Even a purely local write must not be started by a disposed/paused UI event.
        if (state.closed || state.lifecycle != ConsentUiLifecycle.RESUMED) return ConsentUiSendDecision.Blocked
        return when (preflight) {
            LocalTaskSendRoute.NotReady -> ConsentUiSendDecision.Blocked
            is LocalTaskSendRoute.Draft, is LocalTaskSendRoute.Clarify -> ConsentUiSendDecision.Local(preflight)
            is LocalTaskSendRoute.LegacyPreset, is LocalTaskSendRoute.Legacy -> {
                val selected = images.anyImage || state.selection !== ConsentUiSelection.None
                if (!ordinaryResumed(state) || !images.allKnown || images.selectionPending == true ||
                    state.launch != null || state.localLaunch != null || state.active != null)
                    ConsentUiSendDecision.Blocked
                else if (selected) {
                    if (preflight is LocalTaskSendRoute.LegacyPreset) ConsentUiSendDecision.Blocked
                    else if (state.mode == ConsentPageMode.CHAT && state.selection is ConsentUiSelection.LocalPreviewOnly)
                        ConsentUiSendDecision.ReselectForCloud
                    else if (state.mode == ConsentPageMode.CHAT) ConsentUiSendDecision.ConfirmTextOnly
                    else ConsentUiSendDecision.WorkChoice
                } else if (!images.definitelyNone) ConsentUiSendDecision.Blocked
                else if (preflight is LocalTaskSendRoute.LegacyPreset || (preflight is LocalTaskSendRoute.Legacy && preflight.chat))
                    ConsentUiSendDecision.LegacyNoImage(preflight)
                else ConsentUiSendDecision.SelectPhoto
            }
        }
    }

    /** Called after the authoritative private pointer re-read, immediately before old dispatch. */
    fun canDispatchLegacy(state: ConsentWorkspaceUiState, expected: ConsentUiFence,
        preflight: LocalTaskSendRoute, currentImages: ConsentUiImagePresence,
        pointerStillOrdinary: Boolean): Boolean = pointerStillOrdinary && current(state,expected) &&
        routeSend(state,preflight,currentImages) is ConsentUiSendDecision.LegacyNoImage

    /** Called only with the exact non-null Q beginFreshSelection handle. Does not launch anything. */
    fun beginSelection(state: ConsentWorkspaceUiState, expected: ConsentUiFence,
        handle: ConsentFreshSelectionHandle, route: ConsentFreshSelectionRoute,
        nonce: String): ConsentWorkspaceUiState {
        if (!current(state,expected) || !remoteReady(state) || state.launch != null || state.localLaunch != null ||
            nonce.isBlank() || nonce.length > 128) return state
        val next = advance(state)
        if (next.closed) return next
        return next.copy(launch = ConsentUiLaunchTicket(fence(next),handle,route,nonce))
    }

    fun selectionCallback(state: ConsentWorkspaceUiState, ticket: ConsentUiLaunchTicket,
        handle: ConsentFreshSelectionHandle, route: ConsentFreshSelectionRoute, nonce: String?,
        actuallyResumed: Boolean): ConsentUiCallbackDecision {
        if (state.launch !== ticket || ticket.qHandle !== handle || ticket.route != route ||
            nonce == null || ticket.nonce != nonce || !current(state,ticket.fence) ||
            state.local != ConsentUiLocalBoundary.ORDINARY ||
            state.auth?.let { it.valid && it.available && !it.terminal } != true || state.controller == null)
            return ConsentUiCallbackDecision.DROP
        if (!actuallyResumed || state.lifecycle != ConsentUiLifecycle.RESUMED) {
            return if (state.lifecycle == ConsentUiLifecycle.RESUMED ||
                state.lifecycle == ConsentUiLifecycle.EXPECTED_SELECTION_PAUSE)
                ConsentUiCallbackDecision.DEFER_UNTIL_RESUMED else ConsentUiCallbackDecision.DROP
        }
        return ConsentUiCallbackDecision.ACCEPT_CURRENT
    }

    /** A null Q response never becomes historical preview. Old/early callbacks cannot consume a ticket. */
    fun completeSelection(state: ConsentWorkspaceUiState, ticket: ConsentUiLaunchTicket,
        handle: ConsentFreshSelectionHandle, route: ConsentFreshSelectionRoute, nonce: String?,
        actuallyResumed: Boolean, acceptedSource: ConsentSourceHandle?): ConsentWorkspaceUiState {
        if (selectionCallback(state,ticket,handle,route,nonce,actuallyResumed) != ConsentUiCallbackDecision.ACCEPT_CURRENT)
            return state
        return advance(state,selection = acceptedSource?.let { ConsentUiSelection.Fresh(it) } ?: ConsentUiSelection.None)
    }

    /** Explicit user cancel of this exact expected launch, not a missing-nonce late result. */
    fun cancelSelection(state: ConsentWorkspaceUiState, ticket: ConsentUiLaunchTicket): ConsentWorkspaceUiState =
        if (state.launch !== ticket || !current(state,ticket.fence)) state else advance(state)

    /** Actual user requested local selection; may work without verified cloud authority. */
    fun beginLocalSelection(state: ConsentWorkspaceUiState, expected: ConsentUiFence,
        route: ConsentFreshSelectionRoute, nonce: String): ConsentWorkspaceUiState {
        if (!current(state,expected) || !ordinaryResumed(state) || state.launch != null ||
            state.localLaunch != null || state.auth?.let { it.valid && !it.terminal } != true ||
            nonce.isBlank() || nonce.length > 128) return state
        val next = advance(state)
        return if (next.closed) next else next.copy(localLaunch = ConsentUiLocalLaunchTicket(fence(next),route,nonce))
    }

    fun localSelectionCallback(state: ConsentWorkspaceUiState, ticket: ConsentUiLocalLaunchTicket,
        route: ConsentFreshSelectionRoute, nonce: String?, actuallyResumed: Boolean): ConsentUiCallbackDecision {
        if (state.localLaunch !== ticket || ticket.route != route || nonce == null || ticket.nonce != nonce ||
            !current(state,ticket.fence) || state.local != ConsentUiLocalBoundary.ORDINARY ||
            state.auth?.let { it.valid && !it.terminal } != true) return ConsentUiCallbackDecision.DROP
        if (!actuallyResumed || state.lifecycle != ConsentUiLifecycle.RESUMED)
            return if (state.lifecycle == ConsentUiLifecycle.RESUMED ||
                state.lifecycle == ConsentUiLifecycle.EXPECTED_SELECTION_PAUSE)
                ConsentUiCallbackDecision.DEFER_UNTIL_RESUMED else ConsentUiCallbackDecision.DROP
        return ConsentUiCallbackDecision.ACCEPT_CURRENT
    }

    /** URI syntax/actual selection is the caller's obligation; this marker owns no path. */
    fun completeLocalSelection(state: ConsentWorkspaceUiState, ticket: ConsentUiLocalLaunchTicket,
        route: ConsentFreshSelectionRoute, nonce: String?, actuallyResumed: Boolean,
        validLocalResult: Boolean): ConsentWorkspaceUiState {
        if (localSelectionCallback(state,ticket,route,nonce,actuallyResumed) != ConsentUiCallbackDecision.ACCEPT_CURRENT)
            return state
        return advance(state,selection = if (validLocalResult)
            ConsentUiSelection.LocalPreviewOnly(ConsentUiHistoricalMarker()) else ConsentUiSelection.None)
    }

    fun cancelLocalSelection(state: ConsentWorkspaceUiState, ticket: ConsentUiLocalLaunchTicket): ConsentWorkspaceUiState =
        if (state.localLaunch !== ticket || !current(state,ticket.fence)) state else advance(state)

    private fun digest(request: ConsentPageRequest, raw: String): String? =
        RemoteConsentPayload.approvedTextDigest(raw,
            if (request == ConsentPageRequest.TEXT_ONLY) RemoteConsentPhase.TEXT_ONLY else RemoteConsentPhase.EDIT)

    /** Explicit WorkChoice/only-text action; no proposal on typing, route changes or restore. */
    fun beginOperation(state: ConsentWorkspaceUiState, expected: ConsentUiFence,
        request: ConsentPageRequest, raw: String): ConsentWorkspaceUiState {
        if (!current(state,expected) || !remoteReady(state) || state.launch != null || state.localLaunch != null || state.active != null ||
            state.selection === ConsentUiSelection.None || state.selection is ConsentUiSelection.LocalPreviewOnly ||
            (request == ConsentPageRequest.EDIT) != (state.mode == ConsentPageMode.EDIT) ||
            (request == ConsentPageRequest.EDIT && state.selection is ConsentUiSelection.Historical)) return state
        val approvedDigest = digest(request,raw) ?: return state
        val next = advance(state,selection = state.selection)
        if (next.closed) return next
        return next.copy(active = ConsentUiActiveOperation(
            ConsentUiOperationTicket(fence(next),request,approvedDigest),ConsentUiOperationStage.Proposing))
    }

    fun currentOperation(state: ConsentWorkspaceUiState, ticket: ConsentUiOperationTicket,
        currentRaw: String): Boolean = remoteReady(state) && current(state,ticket.fence) &&
        state.active?.ticket === ticket && digest(ticket.request,currentRaw) == ticket.promptDigest

    private fun cardMatches(ticket: ConsentUiOperationTicket, card: ConsentPendingCard): Boolean =
        card.request == ticket.request && digest(card.request,card.instruction) == ticket.promptDigest &&
            (!card.includesUpload || (card.request == ConsentPageRequest.EDIT && (card.jpegBytes ?: 0) > 0)) &&
            (card.includesUpload || card.jpegBytes == null)

    fun applyProposal(state: ConsentWorkspaceUiState, ticket: ConsentUiOperationTicket,
        currentRaw: String, proposal: ConsentProposalResult): ConsentWorkspaceUiState {
        if (!currentOperation(state,ticket,currentRaw) || state.active?.stage !== ConsentUiOperationStage.Proposing)
            return state
        return when (proposal) {
            is ConsentProposalResult.NeedsPreparation -> {
                val selected = state.selection as? ConsentUiSelection.Fresh ?: return state
                if (ticket.request != ConsentPageRequest.EDIT || selected.handle !== proposal.source) state
                else state.copy(active = ConsentUiActiveOperation(ticket,
                    ConsentUiOperationStage.Preparing(proposal.handle,proposal.source)))
            }
            is ConsentProposalResult.Confirm -> if (!cardMatches(ticket,proposal.card) || proposal.card.includesUpload) state
                else state.copy(active = ConsentUiActiveOperation(ticket,ConsentUiOperationStage.Card(proposal.card)))
            is ConsentProposalResult.Rejected -> state.copy(active = null,block = proposal.reason)
            ConsentProposalResult.Ignored -> state.copy(active = null)
        }
    }

    fun applyPreparedCard(state: ConsentWorkspaceUiState, ticket: ConsentUiOperationTicket,
        currentRaw: String, handle: ConsentPreparationHandle, source: ConsentSourceHandle,
        result: ConsentProposalResult): ConsentWorkspaceUiState {
        val stage = state.active?.stage as? ConsentUiOperationStage.Preparing ?: return state
        if (!currentOperation(state,ticket,currentRaw) || stage.handle !== handle || stage.source !== source ||
            (state.selection as? ConsentUiSelection.Fresh)?.handle !== source) return state
        return when (result) {
            is ConsentProposalResult.Confirm -> if (cardMatches(ticket,result.card) && result.card.includesUpload)
                state.copy(active = ConsentUiActiveOperation(ticket,ConsentUiOperationStage.Card(result.card))) else state
            is ConsentProposalResult.Rejected -> state.copy(active = null,block = result.reason)
            ConsentProposalResult.Ignored -> state.copy(active = null)
            is ConsentProposalResult.NeedsPreparation -> state
        }
    }

    /** Caller must supply actual Q.previewJpeg-derived rendered image identity, never old URI bytes. */
    fun markQPreviewDisplayed(state: ConsentWorkspaceUiState, ticket: ConsentUiOperationTicket,
        currentRaw: String, card: ConsentPendingCard, displayed: Any, qJpegBytes: Int): ConsentWorkspaceUiState {
        val stage = state.active?.stage as? ConsentUiOperationStage.Card ?: return state
        if (!currentOperation(state,ticket,currentRaw) || stage.card !== card || !card.includesUpload ||
            qJpegBytes <= 0 || card.jpegBytes != qJpegBytes) return state
        return state.copy(active = ConsentUiActiveOperation(ticket,
            ConsentUiOperationStage.Card(card,ConsentUiPreviewMark(card,displayed,qJpegBytes))))
    }

    fun canApprove(state: ConsentWorkspaceUiState, ticket: ConsentUiOperationTicket, currentRaw: String,
        card: ConsentPendingCard, displayed: Any?): Boolean {
        val stage = state.active?.stage as? ConsentUiOperationStage.Card ?: return false
        if (!currentOperation(state,ticket,currentRaw) || stage.card !== card || !cardMatches(ticket,card)) return false
        return if (!card.includesUpload) true else stage.preview?.let {
            it.card === card && displayed != null && it.displayed === displayed && it.jpegBytes == card.jpegBytes
        } == true
    }

    fun markApproved(state: ConsentWorkspaceUiState, ticket: ConsentUiOperationTicket, currentRaw: String,
        card: ConsentPendingCard, displayed: Any?, qExecution: ConsentExecutionHandle): ConsentWorkspaceUiState =
        if (!canApprove(state,ticket,currentRaw,card,displayed)) state
        else state.copy(active = ConsentUiActiveOperation(ticket,ConsentUiOperationStage.Approved(qExecution,card.includesUpload)))

    fun markExecutionStarted(state: ConsentWorkspaceUiState, ticket: ConsentUiOperationTicket,
        currentRaw: String, handle: ConsentExecutionHandle): ConsentWorkspaceUiState {
        val stage = state.active?.stage as? ConsentUiOperationStage.Approved ?: return state
        return if (!currentOperation(state,ticket,currentRaw) || stage.handle !== handle) state
        else state.copy(active = ConsentUiActiveOperation(ticket,ConsentUiOperationStage.Executing(handle,stage.includesUpload)))
    }

    /** Only the actual current Q outcome can finish the current UI operation. No automatic re-proposal. */
    fun applyOutcome(state: ConsentWorkspaceUiState, ticket: ConsentUiOperationTicket, currentRaw: String,
        handle: ConsentExecutionHandle, outcome: ConsentPageOutcome): ConsentWorkspaceUiState {
        val stage = state.active?.stage as? ConsentUiOperationStage.Executing ?: return state
        if (!currentOperation(state,ticket,currentRaw) || stage.handle !== handle) return state
        if ((outcome is ConsentPageOutcome.Edited && ticket.request != ConsentPageRequest.EDIT) ||
            (outcome is ConsentPageOutcome.Text && ticket.request != ConsentPageRequest.TEXT_ONLY)) return state
        return finish(state,outcome)
    }

    /** Cancel results also require the exact old Q stage handle; never clear a replacement card. */
    fun applyCancellation(state: ConsentWorkspaceUiState, ticket: ConsentUiOperationTicket,
        currentRaw: String, exactQHandle: Any, outcome: ConsentPageOutcome): ConsentWorkspaceUiState {
        if (!currentOperation(state,ticket,currentRaw) ||
            (outcome !is ConsentPageOutcome.Ended && outcome !== ConsentPageOutcome.Ignored)) return state
        val stageHandle = when (val stage = state.active?.stage) {
            is ConsentUiOperationStage.Preparing -> stage.handle
            is ConsentUiOperationStage.Card -> stage.card
            is ConsentUiOperationStage.Approved -> stage.handle
            is ConsentUiOperationStage.Executing -> stage.handle
            else -> return state
        }
        return if (stageHandle !== exactQHandle) state else finish(state,outcome)
    }

    private fun finish(state: ConsentWorkspaceUiState, outcome: ConsentPageOutcome): ConsentWorkspaceUiState {
        val summary = when (outcome) {
            is ConsentPageOutcome.Edited -> ConsentUiFinished(ConsentUiFinishKind.EDITED,true,
                (state.active?.stage as? ConsentUiOperationStage.Executing)?.includesUpload == true,accepted = outcome)
            is ConsentPageOutcome.Text -> ConsentUiFinished(ConsentUiFinishKind.TEXT,true,false,
                accepted = outcome, requiresSeparateToolApproval = outcome.requiresSeparateToolApproval)
            is ConsentPageOutcome.Ended -> {
                val possible = outcome.mayHaveDispatched || outcome.uploadAccepted ||
                    outcome.disposition == ConsentPageEnd.UNKNOWN
                val kind = when {
                    outcome.disposition == ConsentPageEnd.SERVER_REJECTED -> ConsentUiFinishKind.SERVER_REJECTED
                    possible -> ConsentUiFinishKind.UNKNOWN
                    else -> ConsentUiFinishKind.NOT_SENT
                }
                ConsentUiFinished(kind,possible,outcome.uploadAccepted,outcome.phase,outcome.httpStatus)
            }
            ConsentPageOutcome.Ignored -> if (state.active?.stage is ConsentUiOperationStage.Executing)
                ConsentUiFinished(ConsentUiFinishKind.UNKNOWN,true,false)
            else ConsentUiFinished(ConsentUiFinishKind.IGNORED,false,false)
        }
        val selection = when {
            outcome is ConsentPageOutcome.Edited -> ConsentUiSelection.AcceptedRemote(outcome)
            (outcome is ConsentPageOutcome.Ended || outcome === ConsentPageOutcome.Ignored) &&
                state.selection is ConsentUiSelection.AcceptedRemote ->
                ConsentUiSelection.Historical(ConsentUiHistoricalMarker())
            else -> state.selection
        }
        val next = advance(state,selection = selection)
        return if (next.closed) next else next.copy(finished = summary)
    }
}
/** Activity-scoped committed-exit gate. A stale Compose dispose never clears the new owner. */
internal class ConsentUiExitGate {
    private var owner: Any? = null
    private var beforeExit: (() -> Boolean)? = null
    private var privateFrameSeen = false
    private var committed = false

    fun claim(owner: Any, revokeBeforeExit: () -> Boolean) {
        if (committed) return
        this.owner = owner
        beforeExit = revokeBeforeExit
    }

    fun notePrivateFrame(owner: Any) {
        if (this.owner === owner && !committed) privateFrameSeen = true
    }

    fun release(owner: Any) {
        if (this.owner === owner) { this.owner = null; beforeExit = null }
        // Do not unmark a previously presented private frame just because composition disposed.
    }

    /** Only actual Back/finish commit calls this, not a speculative/cancelled gesture. */
    fun commit(): Boolean {
        if (!committed) {
            committed = true
            val callback = beforeExit
            owner = null
            beforeExit = null
            if (callback != null) {
                val risk = try { callback() } catch (_: Exception) { true }
                privateFrameSeen = privateFrameSeen || risk
            }
        }
        return privateFrameSeen
    }
}
