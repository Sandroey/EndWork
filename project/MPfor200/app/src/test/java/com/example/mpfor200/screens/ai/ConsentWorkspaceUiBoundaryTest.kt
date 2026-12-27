package com.example.mpfor200.screens.ai

import com.example.mpfor200.agent.consent.ConsentEditPresentation
import com.example.mpfor200.agent.consent.RemoteConsentPhase
import com.example.mpfor200.agent.consent.AgentPageAdmission
import com.example.mpfor200.agent.consent.AgentPageNotice
import com.example.mpfor200.agent.consent.AgentPagePickerAdmission
import com.example.mpfor200.agent.consent.AgentPagePickerRoute
import org.junit.Assert.*
import org.junit.Test

class ConsentWorkspaceUiBoundaryTest {
    private val ui = ConsentWorkspaceUiBoundary
    private val absent = ConsentUiImagePresence(false,false,false,false,false)
    private val raw = "Adjust the colours ☀"
    private val selectedSignals = listOf(
        absent.copy(pickedUri = true), absent.copy(currentUrl = true),
        absent.copy(uploadedUrl = true), absent.copy(consentSelection = true)
    )
    private val unclearSignals = listOf(
        absent.copy(pickedUri = null), absent.copy(currentUrl = null),
        absent.copy(uploadedUrl = null), absent.copy(consentSelection = null),
        absent.copy(selectionPending = null)
    )
    private fun initial(mode: ConsentPageMode = ConsentPageMode.CHAT,
        auth: ConsentUiAuthMark? = ConsentUiAuthMark(Any(),1,true,false),
        revision: Long = 0L): ConsentWorkspaceUiState =
        ui.initial(Any(),Any(),auth,mode,resumed = true,initialRevision = revision)

    private fun beginPicker(state: ConsentWorkspaceUiState, nonce: String = "nonce-one",
        route: ConsentFreshSelectionRoute = ConsentFreshSelectionRoute.PICKER): ConsentWorkspaceUiState =
        ui.beginSelection(state,ui.fence(state),ConsentFreshSelectionHandle(),route,nonce).also {
            assertNotNull(it.launch)
        }

    private fun fresh(state: ConsentWorkspaceUiState): ConsentWorkspaceUiState {
        val launching = beginPicker(state)
        val ticket = requireNotNull(launching.launch)
        val handle = ConsentSourceHandle("synthetic-source")
        return ui.completeSelection(launching,ticket,ticket.qHandle,ticket.route,ticket.nonce,true,handle).also {
            assertSame(handle,(it.selection as ConsentUiSelection.Fresh).handle)
            assertNull(it.launch)
        }
    }

    private fun historical(state: ConsentWorkspaceUiState) =
        ui.setHistoricalSelection(state,ui.fence(state),ConsentUiHistoricalMarker())

    private fun operation(state: ConsentWorkspaceUiState,
        request: ConsentPageRequest = if (state.mode == ConsentPageMode.EDIT) ConsentPageRequest.EDIT else ConsentPageRequest.TEXT_ONLY,
        prompt: String = raw): ConsentWorkspaceUiState =
        ui.beginOperation(state,ui.fence(state),request,prompt).also { assertNotNull(it.active) }

    private fun card(request: ConsentPageRequest, instruction: String = raw,
        upload: Boolean = false, bytes: Int? = if (upload) 128 else null,
        previousUncertain: Boolean = false) = ConsentPendingCard(request,instruction,upload,bytes,previousUncertain)

    private fun directCard(state: ConsentWorkspaceUiState): ConsentWorkspaceUiState {
        val started = operation(state)
        val ticket = requireNotNull(started.active).ticket
        val pending = card(ticket.request)
        return ui.applyProposal(started,ticket,raw,ConsentProposalResult.Confirm(pending)).also {
            assertSame(pending,(it.active?.stage as ConsentUiOperationStage.Card).card)
        }
    }

    private fun uploadCard(): ConsentWorkspaceUiState {
        val started = operation(fresh(initial(ConsentPageMode.EDIT)))
        val ticket = requireNotNull(started.active).ticket
        val handle = ConsentPreparationHandle()
        val source = (started.selection as ConsentUiSelection.Fresh).handle
        val preparing = ui.applyProposal(started,ticket,raw,ConsentProposalResult.NeedsPreparation(handle,source))
        assertTrue(preparing.active?.stage is ConsentUiOperationStage.Preparing)
        return ui.applyPreparedCard(preparing,ticket,raw,handle,source,
            ConsentProposalResult.Confirm(card(ConsentPageRequest.EDIT,upload = true)))
    }

    private fun executing(state: ConsentWorkspaceUiState): Triple<ConsentWorkspaceUiState,ConsentUiOperationTicket,ConsentExecutionHandle> {
        val stage = state.active?.stage as ConsentUiOperationStage.Card
        val ticket = requireNotNull(state.active).ticket
        val displayed = if (stage.card.includesUpload) Any() else null
        val ready = if (stage.card.includesUpload)
            ui.markQPreviewDisplayed(state,ticket,raw,stage.card,requireNotNull(displayed),requireNotNull(stage.card.jpegBytes))
            else state
        val handle = ConsentExecutionHandle()
        val approved = ui.markApproved(ready,ticket,raw,stage.card,displayed,handle)
        val executing = ui.markExecutionStarted(approved,ticket,raw,handle)
        assertTrue(executing.active?.stage is ConsentUiOperationStage.Executing)
        return Triple(executing,ticket,handle)
    }

    private fun edited() = ConsentPageOutcome.Edited("https://example.invalid/ignored-ui-marker",
        ConsentEditPresentation("synthetic","edit","fake","fake",1,false,1,128,128))

    @Test fun privatePreflightAlwaysWinsEvenForSelectedOrUnknownSources() {
        val privateNotice = AgentRequestPreflight.route("我要拍照，只存手机",false,true)
        assertSame(AgentRequestRoute.PrivateNotice,privateNotice)
        for (mode in ConsentPageMode.entries) {
            val state = initial(mode)
            for (images in selectedSignals + unclearSignals + absent) {
                assertSame(ConsentUiSendDecision.PrivateNotice,ui.routeSend(state,privateNotice,images))
                assertEquals(ConsentUiSendDecision.Blocked,ui.routeSend(state,AgentRequestRoute.NotReady,images))
            }
        }
    }

    @Test fun latePausedExpectedPickerOrClosedPageCannotStartEvenPrivateNotice() {
        val privateNotice = AgentRequestRoute.PrivateNotice
        val ready = initial()
        assertSame(ConsentUiSendDecision.PrivateNotice,ui.routeSend(ready,privateNotice,absent))
        val launching = beginPicker(initial())
        val expectedPause = ui.pause(launching,launching.page,launching.controller,launching.launch)
        val paused = ui.pause(ready,ready.page,ready.controller,null)
        val exited = ui.exit(ready,ready.page)
        for (state in listOf(paused,expectedPause,exited)) {
            assertEquals(ConsentUiSendDecision.Blocked,ui.routeSend(state,privateNotice,absent))
            assertEquals(ConsentUiSendDecision.Blocked,ui.routeSend(state,
                AgentRequestRoute.Legacy(true),absent.copy(pickedUri = true)))
        }
    }

    @Test fun anyConcreteImageSourceNeedsExplicitTextOrWorkChoiceNeverLegacy() {
        for (signals in selectedSignals) {
            assertEquals(ConsentUiSendDecision.ConfirmTextOnly,
                ui.routeSend(initial(),AgentRequestRoute.Legacy(true),signals))
            for (legacyChatFlag in listOf(false,true)) assertEquals(ConsentUiSendDecision.WorkChoice,
                ui.routeSend(initial(ConsentPageMode.EDIT),AgentRequestRoute.Legacy(legacyChatFlag),signals))
            assertEquals(ConsentUiSendDecision.Blocked,
                ui.routeSend(initial(),AgentRequestRoute.LegacyPreset(CapturePreset.Night),signals))
        }
        assertEquals(ConsentUiSendDecision.Blocked,ui.routeSend(initial(),
            AgentRequestRoute.Legacy(true),absent.copy(selectionPending = true)))
    }

    @Test fun unknownPresenceCannotBecomeNoImageOrCloudChoice() {
        for (signals in unclearSignals) {
            assertFalse(signals.definitelyNone)
            for (mode in ConsentPageMode.entries) {
                val state = initial(mode)
                assertEquals(ConsentUiSendDecision.Blocked,ui.routeSend(state,AgentRequestRoute.Legacy(true),signals))
                assertEquals(ConsentUiSendDecision.Blocked,ui.routeSend(state,
                    AgentRequestRoute.LegacyPreset(CapturePreset.Night),signals))
                assertEquals(ConsentUiSendDecision.Blocked,ui.routeSend(state,
                    AgentRequestRoute.Legacy(true),signals.copy(currentUrl = true, pickedUri = null)))
            }
        }
    }

    @Test fun ordinaryNoImageChatAndExactPresetRemainAvailableButEditMustSelect() {
        val chat = AgentRequestRoute.Legacy(true)
        val preset = AgentRequestRoute.LegacyPreset(CapturePreset.Night)
        val state = initial(auth = ConsentUiAuthMark(Any(),1,false,false))
        assertSame(chat,(ui.routeSend(state,chat,absent) as ConsentUiSendDecision.LegacyNoImage).route)
        assertSame(preset,(ui.routeSend(state,preset,absent) as ConsentUiSendDecision.LegacyNoImage).route)
        assertEquals(ConsentUiSendDecision.SelectPhoto,ui.routeSend(initial(ConsentPageMode.EDIT),
            AgentRequestRoute.Legacy(false),absent))
    }

    @Test fun actualWorkspaceSelectionAndPendingLaunchCannotBeMaskedByFalseLegacyFlags() {
        assertEquals(ConsentUiSendDecision.ConfirmTextOnly,ui.routeSend(historical(initial()),
            AgentRequestRoute.Legacy(true),absent))
        assertEquals(ConsentUiSendDecision.WorkChoice,ui.routeSend(fresh(initial(ConsentPageMode.EDIT)),
            AgentRequestRoute.Legacy(false),absent))
        assertEquals(ConsentUiSendDecision.Blocked,ui.routeSend(beginPicker(initial()),
            AgentRequestRoute.Legacy(true),absent))
    }

    @Test fun legacyFinalGateRequiresExactFenceLiveAdmissionAndNoImage() {
        val state = initial()
        val fence = ui.fence(state)
        val route = AgentRequestRoute.Legacy(true)
        assertTrue(ui.canDispatchLegacy(state,fence,route,absent,true))
        assertFalse(ui.canDispatchLegacy(state,fence,route,absent,false))
        assertFalse(ui.canDispatchLegacy(state,fence,route,absent.copy(currentUrl = true),true))
        val changed = historical(state)
        assertFalse(ui.canDispatchLegacy(changed,fence,route,absent,true))
        val local = ui.pause(state,state.page,state.controller,null)
        assertFalse(ui.canDispatchLegacy(local,ui.fence(local),route,absent,true))
    }

    @Test fun sameUnderlyingNoticeWrapperIsStableButNewNoticeRevokesEvenEqualFlags() {
        val state = historical(initial())
        val mark = requireNotNull(state.auth)
        val same = ConsentUiAuthMark(mark.reference,mark.sequence,mark.available,mark.terminal)
        assertSame(state,ui.observeAuth(state,state.page,same))
        val next = ui.observeAuth(state,state.page,ConsentUiAuthMark(Any(),mark.sequence + 1,true,false))
        assertNull(next.controller)
        assertSame(ConsentUiSelection.None,next.selection)
        assertFalse(ui.current(next,ui.fence(state)))
        assertSame(next,ui.observeAuth(next,next.page,mark))
        val replacement = Any()
        assertSame(replacement,ui.attachController(next,ui.fence(next),replacement).controller)
    }

    @Test fun equalNoticeSequenceDifferentActualReferenceOrFlagsIsTerminal() {
        val state = initial()
        val mark = requireNotNull(state.auth)
        val conflict = ui.observeAuth(state,state.page,ConsentUiAuthMark(Any(),mark.sequence,true,false))
        assertTrue(conflict.closed)
        assertNull(conflict.controller)
        val flagConflict = ui.observeAuth(state,state.page,ConsentUiAuthMark(mark.reference,mark.sequence,false,false))
        assertTrue(flagConflict.closed)
        assertSame(conflict,ui.observeAuth(conflict,conflict.page,ConsentUiAuthMark(Any(),2,true,false)))
    }

    @Test fun terminalOrUnknownAuthorityNeverGrantsSelectionAndOldNoticeCannotRevive() {
        val state = initial(auth = null)
        assertSame(state,ui.beginSelection(state,ui.fence(state),ConsentFreshSelectionHandle(),
            ConsentFreshSelectionRoute.PICKER,"nonce"))
        val live = fresh(initial())
        val missing = ui.observeAuth(live,live.page,null)
        assertTrue(missing.closed)
        assertSame(ConsentUiSelection.None,missing.selection)
        val terminal = ui.observeAuth(live,live.page,ConsentUiAuthMark(Any(),Long.MAX_VALUE,false,true))
        assertTrue(terminal.closed)
        assertSame(terminal,ui.observeAuth(terminal,terminal.page,requireNotNull(live.auth)))
    }

    @Test fun revisionExhaustionFailsClosedInsteadOfReusingAnOldFence() {
        val state = initial(revision = Long.MAX_VALUE - 1)
        val next = ui.promptWritten(state,ui.fence(state))
        assertTrue(next.closed)
        assertEquals(Long.MAX_VALUE,next.revision)
        assertNull(next.controller)
        assertFalse(ui.current(next,ui.fence(state)))
        assertSame(next,ui.promptWritten(next,ui.fence(next)))
    }

    @Test fun currentOneShotLaunchAcceptsExactlyOneQSourceAndNoUriAuthority() {
        val state = beginPicker(initial())
        val ticket = requireNotNull(state.launch)
        val source = ConsentSourceHandle("same-version")
        assertEquals(ConsentUiCallbackDecision.ACCEPT_CURRENT,
            ui.selectionCallback(state,ticket,ticket.qHandle,ticket.route,ticket.nonce,true))
        val accepted = ui.completeSelection(state,ticket,ticket.qHandle,ticket.route,ticket.nonce,true,source)
        assertSame(source,(accepted.selection as ConsentUiSelection.Fresh).handle)
        assertNull(accepted.launch)
        assertSame(accepted,ui.completeSelection(accepted,ticket,ticket.qHandle,ticket.route,ticket.nonce,true,
            ConsentSourceHandle("same-version")))
    }

    @Test fun wrongNonceRouteHandleAndForeignTicketNeverConsumePendingLaunch() {
        val state = beginPicker(initial(),route = ConsentFreshSelectionRoute.EDITOR)
        val ticket = requireNotNull(state.launch)
        val wrongHandle = ConsentFreshSelectionHandle()
        val wrongTicket = requireNotNull(beginPicker(initial()).launch)
        assertEquals(ConsentUiCallbackDecision.DROP,ui.selectionCallback(state,ticket,wrongHandle,ticket.route,ticket.nonce,true))
        assertEquals(ConsentUiCallbackDecision.DROP,ui.selectionCallback(state,ticket,ticket.qHandle,
            ConsentFreshSelectionRoute.PICKER,ticket.nonce,true))
        assertEquals(ConsentUiCallbackDecision.DROP,ui.selectionCallback(state,ticket,ticket.qHandle,ticket.route,null,true))
        assertEquals(ConsentUiCallbackDecision.DROP,ui.selectionCallback(state,ticket,ticket.qHandle,ticket.route,"old-nonce",true))
        assertEquals(ConsentUiCallbackDecision.DROP,ui.selectionCallback(state,wrongTicket,wrongTicket.qHandle,wrongTicket.route,wrongTicket.nonce,true))
        assertSame(state,ui.cancelSelection(state,wrongTicket))
        assertSame(ticket,state.launch)
    }
    @Test fun expectedPickerPausePreservesOnlyLaunchAndDefersEarlyResultWithoutConsumption() {
        val launching = beginPicker(historical(initial()))
        val ticket = requireNotNull(launching.launch)
        val early = ui.completeSelection(launching,ticket,ticket.qHandle,ticket.route,ticket.nonce,false,
            ConsentSourceHandle("early"))
        assertSame(launching,early)
        val paused = ui.pause(launching,launching.page,launching.controller,ticket)
        assertEquals(ConsentUiLifecycle.EXPECTED_SELECTION_PAUSE,paused.lifecycle)
        assertSame(ticket,paused.launch)
        assertNull(paused.active)
        assertNull(paused.finished)
        assertSame(ConsentUiSelection.None,paused.selection)
        assertEquals(ConsentUiCallbackDecision.DEFER_UNTIL_RESUMED,
            ui.selectionCallback(paused,ticket,ticket.qHandle,ticket.route,ticket.nonce,false))
        assertEquals(ConsentUiCallbackDecision.DEFER_UNTIL_RESUMED,
            ui.selectionCallback(paused,ticket,ticket.qHandle,ticket.route,ticket.nonce,true))
        val resumed = ui.resume(paused,paused.page,paused.controller)
        val source = ConsentSourceHandle("actual-result")
        assertSame(source,(ui.completeSelection(resumed,ticket,ticket.qHandle,ticket.route,ticket.nonce,true,
            source).selection as ConsentUiSelection.Fresh).handle)
    }

    @Test fun unexpectedPauseExitAndOldControllerObserverCannotPoisonANewController() {
        val launching = beginPicker(initial())
        val ticket = requireNotNull(launching.launch)
        val paused = ui.pause(launching,launching.page,launching.controller,null)
        assertNull(paused.launch)
        val resumed = ui.resume(paused,paused.page,paused.controller)
        assertEquals(ConsentUiCallbackDecision.DROP,ui.selectionCallback(resumed,ticket,ticket.qHandle,ticket.route,ticket.nonce,true))
        val next = ui.observeAuth(resumed,resumed.page,ConsentUiAuthMark(Any(),2,true,false))
        val replacement = ui.attachController(next,ui.fence(next),Any())
        assertSame(replacement,ui.pause(replacement,replacement.page,launching.controller,ticket))
        assertSame(replacement,ui.exit(replacement,Any()))
        assertTrue(ui.exit(replacement,replacement.page).closed)
    }

    @Test fun nullAcceptedQSourceNeverFallsBackToHistoricalOrReusesPendingTicket() {
        val launching = beginPicker(initial())
        val ticket = requireNotNull(launching.launch)
        val denied = ui.completeSelection(launching,ticket,ticket.qHandle,ticket.route,ticket.nonce,true,null)
        assertSame(ConsentUiSelection.None,denied.selection)
        assertNull(denied.launch)
        val next = beginPicker(denied,"nonce-two")
        assertSame(next,ui.completeSelection(next,ticket,ticket.qHandle,ticket.route,ticket.nonce,true,
            ConsentSourceHandle("old-source")))
        assertSame(next,ui.cancelSelection(next,ticket))
    }

    @Test fun promptModePauseAndResetEventsInvalidateLaunchEvenWhenValuesRepeat() {
        val launching = beginPicker(initial())
        val ticket = requireNotNull(launching.launch)
        val changed = listOf(
            ui.promptWritten(launching,ui.fence(launching)),
            ui.modeWritten(launching,ui.fence(launching),launching.mode),
            ui.pause(launching,launching.page,launching.controller,null),
            ui.clearSelectionOrReset(launching,ui.fence(launching)),
            ui.observeAuth(launching,launching.page,ConsentUiAuthMark(Any(),2,true,false))
        )
        changed.forEach { current ->
            assertNull(current.launch)
            assertEquals(ConsentUiCallbackDecision.DROP,
                ui.selectionCallback(current,ticket,ticket.qHandle,ticket.route,ticket.nonce,true))
        }
    }

    @Test fun historicalSourceAllowsOnlyExplicitTextProposalNotCloudImageEdit() {
        val text = historical(initial())
        assertNotNull(operation(text,ConsentPageRequest.TEXT_ONLY).active)
        val oldImage = historical(initial(ConsentPageMode.EDIT))
        assertSame(oldImage,ui.beginOperation(oldImage,ui.fence(oldImage),ConsentPageRequest.EDIT,raw))
        assertSame(text,ui.beginOperation(text,ui.fence(text),ConsentPageRequest.EDIT,raw))
        assertSame(text,ui.beginOperation(text,ui.fence(text),ConsentPageRequest.TEXT_ONLY,"\uD800"))
        assertSame(text,ui.beginOperation(text,ui.fence(text),ConsentPageRequest.TEXT_ONLY," "))
    }

    @Test fun proposalPreparationRequiresExactFreshQHandleAndMatchingCurrentDigest() {
        val started = operation(fresh(initial(ConsentPageMode.EDIT)))
        val ticket = requireNotNull(started.active).ticket
        val source = (started.selection as ConsentUiSelection.Fresh).handle
        val prep = ConsentPreparationHandle()
        val wrongSource = ConsentSourceHandle("synthetic-source")
        assertSame(started,ui.applyProposal(started,ticket,raw,ConsentProposalResult.NeedsPreparation(prep,wrongSource)))
        assertSame(started,ui.applyProposal(started,ticket,raw + " ",ConsentProposalResult.NeedsPreparation(prep,source)))
        val preparing = ui.applyProposal(started,ticket,raw,ConsentProposalResult.NeedsPreparation(prep,source))
        val pending = card(ConsentPageRequest.EDIT,upload = true)
        assertSame(preparing,ui.applyPreparedCard(preparing,ticket,raw,ConsentPreparationHandle(),source,
            ConsentProposalResult.Confirm(pending)))
        assertSame(preparing,ui.applyPreparedCard(preparing,ticket,raw,prep,wrongSource,ConsentProposalResult.Confirm(pending)))
        assertTrue(ui.applyPreparedCard(preparing,ticket,raw,prep,source,
            ConsentProposalResult.Confirm(pending)).active?.stage is ConsentUiOperationStage.Card)
    }

    @Test fun uploadConfirmationCannotAppearBeforeExactPreparationCardOrOnTextOnly() {
        val state = operation(fresh(initial(ConsentPageMode.EDIT)))
        val ticket = requireNotNull(state.active).ticket
        assertSame(state,ui.applyProposal(state,ticket,raw,
            ConsentProposalResult.Confirm(card(ConsentPageRequest.EDIT,upload = true))))
        assertSame(state,ui.applyProposal(state,ticket,raw,
            ConsentProposalResult.Confirm(card(ConsentPageRequest.EDIT,instruction = raw + "!"))))
        val chat = operation(historical(initial()))
        val chatTicket = requireNotNull(chat.active).ticket
        assertSame(chat,ui.applyProposal(chat,chatTicket,raw,
            ConsentProposalResult.Confirm(card(ConsentPageRequest.TEXT_ONLY,upload = true))))
    }

    @Test fun directTextCardRequiresExactCardAndCurrentPromptButNoImagePreview() {
        val state = directCard(historical(initial()))
        val ticket = requireNotNull(state.active).ticket
        val pending = (state.active.stage as ConsentUiOperationStage.Card).card
        assertTrue(ui.canApprove(state,ticket,raw,pending,null))
        assertFalse(ui.canApprove(state,ticket,raw,card(ConsentPageRequest.TEXT_ONLY),null))
        assertFalse(ui.canApprove(state,ticket,raw + " ",pending,null))
        assertFalse(ui.canApprove(state,ticket,"\uD800",pending,null))
        val updated = ui.promptWritten(state,ui.fence(state))
        assertFalse(ui.canApprove(updated,ticket,raw,pending,null))
    }

    @Test fun uploadCardRequiresExactFrozenQPreviewDisplayedAndRejectsWrongSizeOrOldVisual() {
        val state = uploadCard()
        val ticket = requireNotNull(state.active).ticket
        val pending = (state.active.stage as ConsentUiOperationStage.Card).card
        val displayed = Any()
        assertFalse(ui.canApprove(state,ticket,raw,pending,displayed))
        assertSame(state,ui.markQPreviewDisplayed(state,ticket,raw,pending,displayed,127))
        assertSame(state,ui.markQPreviewDisplayed(state,ticket,raw,card(ConsentPageRequest.EDIT,upload = true),displayed,128))
        val ready = ui.markQPreviewDisplayed(state,ticket,raw,pending,displayed,128)
        assertTrue(ui.canApprove(ready,ticket,raw,pending,displayed))
        assertFalse(ui.canApprove(ready,ticket,raw,pending,Any()))
        val newDisplay = Any()
        val replacement = ui.markQPreviewDisplayed(ready,ticket,raw,pending,newDisplay,128)
        assertFalse(ui.canApprove(replacement,ticket,raw,pending,displayed))
        assertTrue(ui.canApprove(replacement,ticket,raw,pending,newDisplay))
        assertFalse(ui.canApprove(ui.clearSelectionOrReset(replacement,ui.fence(replacement)),ticket,raw,pending,newDisplay))
    }

    @Test fun approvalAndExecutionAreExactOneShotPresentationTransitions() {
        val state = directCard(historical(initial()))
        val ticket = requireNotNull(state.active).ticket
        val pending = (state.active.stage as ConsentUiOperationStage.Card).card
        val handle = ConsentExecutionHandle()
        val approved = ui.markApproved(state,ticket,raw,pending,null,handle)
        assertTrue(approved.active?.stage is ConsentUiOperationStage.Approved)
        assertSame(approved,ui.markApproved(approved,ticket,raw,pending,null,ConsentExecutionHandle()))
        assertSame(approved,ui.markExecutionStarted(approved,ticket,raw,ConsentExecutionHandle()))
        val started = ui.markExecutionStarted(approved,ticket,raw,handle)
        assertTrue(started.active?.stage is ConsentUiOperationStage.Executing)
        assertSame(started,ui.markExecutionStarted(started,ticket,raw,handle))
    }

    @Test fun oldOperationOutcomeCancellationOrSameValueWriteCannotClearReplacement() {
        val (old,ticket,handle) = executing(directCard(historical(initial())))
        val changed = ui.promptWritten(old,ui.fence(old))
        val replacement = directCard(changed)
        assertSame(replacement,ui.applyOutcome(replacement,ticket,raw,handle,ConsentPageOutcome.Text("old",false)))
        assertSame(replacement,ui.applyCancellation(replacement,ticket,raw,handle,
            ConsentPageOutcome.Ended(ConsentPageEnd.UNKNOWN,true,false,RemoteConsentPhase.TEXT_ONLY)))
        assertNull(replacement.finished)
        assertNotNull(replacement.active)
    }

    @Test fun endSummarySeparatesNotSentUnknownUploadAcceptedAndServerRejectionWithoutRetry() {
        val inputs = listOf(
            ConsentPageOutcome.Ended(ConsentPageEnd.NOT_SENT,false,false,null) to ConsentUiFinishKind.NOT_SENT,
            ConsentPageOutcome.Ended(ConsentPageEnd.UNKNOWN,true,false,RemoteConsentPhase.EDIT) to ConsentUiFinishKind.UNKNOWN,
            ConsentPageOutcome.Ended(ConsentPageEnd.NOT_SENT,false,true,RemoteConsentPhase.UPLOAD) to ConsentUiFinishKind.UNKNOWN,
            ConsentPageOutcome.Ended(ConsentPageEnd.SERVER_REJECTED,true,true,RemoteConsentPhase.EDIT,502) to ConsentUiFinishKind.SERVER_REJECTED
        )
        inputs.forEach { (outcome,kind) ->
            val (state,ticket,handle) = executing(uploadCard())
            val finished = ui.applyOutcome(state,ticket,raw,handle,outcome)
            val summary = requireNotNull(finished.finished)
            assertEquals(kind,summary.kind)
            assertEquals(outcome.uploadAccepted,summary.uploadAccepted)
            assertEquals(kind != ConsentUiFinishKind.NOT_SENT,summary.mayHaveDispatched)
            assertEquals(outcome.httpStatus,summary.httpStatus)
            assertNull(finished.active)
            assertSame(finished,ui.applyOutcome(finished,ticket,raw,handle,outcome))
        }
    }

    @Test fun exactStageCancelCanFinishButWrongCardOrFabricatedSuccessCannot() {
        val state = directCard(historical(initial()))
        val ticket = requireNotNull(state.active).ticket
        val pending = (state.active.stage as ConsentUiOperationStage.Card).card
        val notSent = ConsentPageOutcome.Ended(ConsentPageEnd.NOT_SENT,false,false,null)
        assertSame(state,ui.applyCancellation(state,ticket,raw,card(ConsentPageRequest.TEXT_ONLY),notSent))
        assertSame(state,ui.applyCancellation(state,ticket,raw,pending,ConsentPageOutcome.Text("fake success",false)))
        val done = ui.applyCancellation(state,ticket,raw,pending,notSent)
        assertEquals(ConsentUiFinishKind.NOT_SENT,done.finished?.kind)
        assertNull(done.active)
    }

    @Test fun exactAcceptedEditAndTextAreSeparateEphemeralResultsNeverLegacyOrToolExecution() {
        val (editing,editTicket,editHandle) = executing(uploadCard())
        val edit = edited()
        val accepted = ui.applyOutcome(editing,editTicket,raw,editHandle,edit)
        assertSame(edit,(accepted.selection as ConsentUiSelection.AcceptedRemote).accepted)
        assertSame(edit,accepted.finished?.accepted)
        assertTrue(requireNotNull(accepted.finished).uploadAccepted)
        assertEquals(ConsentUiSendDecision.WorkChoice,ui.routeSend(accepted,AgentRequestRoute.Legacy(false),absent))
        val (chat,textTicket,textHandle) = executing(directCard(historical(initial())))
        val reply = ConsentPageOutcome.Text("private current reply",true)
        val text = ui.applyOutcome(chat,textTicket,raw,textHandle,reply)
        assertSame(reply,text.finished?.accepted)
        assertTrue(requireNotNull(text.finished).requiresSeparateToolApproval)
        assertTrue(text.selection is ConsentUiSelection.Historical)
        assertEquals(ConsentUiSendDecision.ConfirmTextOnly,ui.routeSend(text,AgentRequestRoute.Legacy(true),absent))
        assertNull(text.active)
    }

    @Test fun wrongOutcomeTypeOrExecutionRefCannotProduceSuccessAndIgnoredExecutionIsUncertain() {
        val (state,ticket,handle) = executing(directCard(historical(initial())))
        assertSame(state,ui.applyOutcome(state,ticket,raw,handle,edited()))
        assertSame(state,ui.applyOutcome(state,ticket,raw,ConsentExecutionHandle(),ConsentPageOutcome.Text("wrong",false)))
        val unknown = ui.applyOutcome(state,ticket,raw,handle,ConsentPageOutcome.Ignored)
        assertEquals(ConsentUiFinishKind.UNKNOWN,unknown.finished?.kind)
        assertTrue(requireNotNull(unknown.finished).mayHaveDispatched)
    }
    @Test fun acceptedRemoteModeSwitchOrDepartureCannotAuthorizeOldResultByUrl() {
        val (editing,ticket,handle) = executing(uploadCard())
        val accepted = ui.applyOutcome(editing,ticket,raw,handle,edited())
        val mode = ui.modeWritten(accepted,ui.fence(accepted),ConsentPageMode.EDIT)
        assertTrue(mode.selection is ConsentUiSelection.Historical)
        assertNull(mode.finished)
        assertSame(mode,ui.beginOperation(mode,ui.fence(mode),ConsentPageRequest.EDIT,raw))
        val local = ui.pause(accepted,accepted.page,accepted.controller,null)
        assertSame(ConsentUiSelection.None,local.selection)
        assertNull(local.finished)
        assertEquals(ConsentUiSendDecision.Blocked,ui.routeSend(local,AgentRequestRoute.Legacy(true),absent))
    }

    @Test fun unavailableAuthorityAndUnexpectedPauseBlockExplicitCloudOperation() {
        val unavailable = historical(initial(auth = ConsentUiAuthMark(Any(),1,false,false)))
        assertSame(unavailable,ui.beginOperation(unavailable,ui.fence(unavailable),ConsentPageRequest.TEXT_ONLY,raw))
        val state = historical(initial())
        val local = ui.pause(state,state.page,state.controller,null)
        assertSame(local,ui.beginSelection(local,ui.fence(local),ConsentFreshSelectionHandle(),ConsentFreshSelectionRoute.PICKER,"nonce"))
        val paused = ui.pause(state,state.page,state.controller,null)
        assertSame(paused,ui.beginOperation(paused,ui.fence(paused),ConsentPageRequest.TEXT_ONLY,raw))
        assertSame(ConsentUiSelection.None,ui.resume(paused,paused.page,paused.controller).selection)
    }

    @Test fun historicalDowngradeRetainsOnlyAnEmptyOpaqueMarkerNotOldEditedResult() {
        val (editing,ticket,handle) = executing(uploadCard())
        val oldResult = edited()
        val accepted = ui.applyOutcome(editing,ticket,raw,handle,oldResult)
        val modeChanged = ui.modeWritten(accepted,ui.fence(accepted),ConsentPageMode.EDIT)
        val afterMode = (modeChanged.selection as ConsentUiSelection.Historical).marker
        assertNotSame(oldResult,afterMode)
        assertEquals(0,afterMode.javaClass.declaredFields.count {
            !(java.lang.reflect.Modifier.isStatic(it.modifiers) && it.name == "\$stable" &&
                it.type == Int::class.javaPrimitiveType)
        })
        assertNull(modeChanged.finished)
        val (reediting,newTicket,newHandle) = executing(directCard(accepted))
        val ended = ui.applyOutcome(reediting,newTicket,raw,newHandle,
            ConsentPageOutcome.Ended(ConsentPageEnd.UNKNOWN,true,false,RemoteConsentPhase.EDIT))
        val afterFailure = (ended.selection as ConsentUiSelection.Historical).marker
        assertNotSame(oldResult,afterFailure)
        assertNotSame(afterMode,afterFailure)
        assertEquals(0,afterFailure.javaClass.declaredFields.count {
            !(java.lang.reflect.Modifier.isStatic(it.modifiers) && it.name == "\$stable" &&
                it.type == Int::class.javaPrimitiveType)
        })
        assertNull(requireNotNull(ended.finished).accepted)
        assertSame(ended,ui.beginOperation(ended,ui.fence(ended),ConsentPageRequest.EDIT,raw))
    }

    @Test fun presentationTokensAndStateDoNotLogPrivatePromptNonceOrRemoteUrl() {
        val launching = beginPicker(initial(),"private-nonce-marker")
        assertFalse(launching.toString().contains("private-nonce-marker"))
        assertFalse(requireNotNull(launching.launch).toString().contains("private-nonce-marker"))
        val state = operation(historical(initial()),prompt = "private-text-marker")
        assertFalse(state.toString().contains("private-text-marker"))
        assertFalse(requireNotNull(state.active).ticket.toString().contains("private-text-marker"))
        assertFalse(edited().toString().contains("example.invalid"))
    }

    @Test fun localOnlyPickerUsesIndependentExactNonceAndDefersUntilActuallyResumed() {
        val guest = initial(auth = ConsentUiAuthMark(Any(),1,false,false))
        val selecting = ui.beginLocalSelection(guest,ui.fence(guest),ConsentFreshSelectionRoute.PICKER,"local-one")
        val ticket = requireNotNull(selecting.localLaunch)
        assertNull(selecting.launch)
        assertEquals(ConsentUiSendDecision.Blocked,ui.routeSend(selecting,AgentRequestRoute.Legacy(true),absent))
        assertEquals(ConsentUiCallbackDecision.DROP,ui.localSelectionCallback(selecting,ticket,ticket.route,"wrong",true))
        assertEquals(ConsentUiCallbackDecision.DROP,ui.localSelectionCallback(selecting,ticket,
            ConsentFreshSelectionRoute.EDITOR,ticket.nonce,true))
        val paused = ui.pause(selecting,selecting.page,selecting.controller,null,ticket)
        assertEquals(ConsentUiLifecycle.EXPECTED_SELECTION_PAUSE,paused.lifecycle)
        assertEquals(ConsentUiCallbackDecision.DEFER_UNTIL_RESUMED,
            ui.localSelectionCallback(paused,ticket,ticket.route,ticket.nonce,false))
        assertSame(paused,ui.completeLocalSelection(paused,ticket,ticket.route,ticket.nonce,false,true))
        val resumed = ui.resume(paused,paused.page,paused.controller)
        val completed = ui.completeLocalSelection(resumed,ticket,ticket.route,ticket.nonce,true,true)
        assertTrue(completed.selection is ConsentUiSelection.LocalPreviewOnly)
        assertNull(completed.localLaunch)
        assertSame(completed,ui.completeLocalSelection(completed,ticket,ticket.route,ticket.nonce,true,true))
    }

    @Test fun localOnlyPreviewCannotBecomeQEvenWhenVerifiedUntilNewActualSelection() {
        for (mode in ConsentPageMode.entries) {
            val state = initial(mode)
            val selecting = ui.beginLocalSelection(state,ui.fence(state),ConsentFreshSelectionRoute.EDITOR,"local-editor")
            val ticket = requireNotNull(selecting.localLaunch)
            val current = ui.completeLocalSelection(selecting,ticket,ticket.route,ticket.nonce,true,true)
            assertTrue(current.selection is ConsentUiSelection.LocalPreviewOnly)
            assertSame(current,ui.beginOperation(current,ui.fence(current),ConsentPageRequest.TEXT_ONLY,raw))
            assertSame(current,ui.beginOperation(current,ui.fence(current),ConsentPageRequest.EDIT,raw))
            assertEquals(if (mode == ConsentPageMode.CHAT) ConsentUiSendDecision.ReselectForCloud
                else ConsentUiSendDecision.WorkChoice,ui.routeSend(current,AgentRequestRoute.Legacy(true),absent))
            val reselected = fresh(current)
            assertTrue(reselected.selection is ConsentUiSelection.Fresh)
        }
    }

    @Test fun localOnlyOldCallbackAndCancellationCannotAffectReplacementOrDifferentAuthority() {
        val state = initial()
        val first = ui.beginLocalSelection(state,ui.fence(state),ConsentFreshSelectionRoute.PICKER,"first")
        val ticket = requireNotNull(first.localLaunch)
        val canceled = ui.cancelLocalSelection(first,ticket)
        val second = ui.beginLocalSelection(canceled,ui.fence(canceled),ConsentFreshSelectionRoute.PICKER,"second")
        assertSame(second,ui.completeLocalSelection(second,ticket,ticket.route,ticket.nonce,true,true))
        assertSame(second,ui.cancelLocalSelection(second,ticket))
        val replacement = ui.observeAuth(second,second.page,ConsentUiAuthMark(Any(),2,true,false))
        val secondTicket = requireNotNull(second.localLaunch)
        assertEquals(ConsentUiCallbackDecision.DROP,
            ui.localSelectionCallback(replacement,secondTicket,secondTicket.route,secondTicket.nonce,true))
        assertSame(ConsentUiSelection.None,replacement.selection)
        assertNull(replacement.localLaunch)
    }

    @Test fun unexpectedPauseClearsLocalOnlyLaunchAndNoPickerCoexistsWithQLaunch() {
        val state = initial()
        val local = ui.beginLocalSelection(state,ui.fence(state),ConsentFreshSelectionRoute.PICKER,"local")
        val ticket = requireNotNull(local.localLaunch)
        assertSame(local,ui.beginSelection(local,ui.fence(local),ConsentFreshSelectionHandle(),
            ConsentFreshSelectionRoute.PICKER,"q"))
        val paused = ui.pause(local,local.page,local.controller,null)
        assertNull(paused.localLaunch)
        assertEquals(ConsentUiCallbackDecision.DROP,
            ui.localSelectionCallback(ui.resume(paused,paused.page,paused.controller),ticket,ticket.route,ticket.nonce,true))
        val cloud = beginPicker(state)
        assertSame(cloud,ui.beginLocalSelection(cloud,ui.fence(cloud),ConsentFreshSelectionRoute.PICKER,"local"))
    }

    @Test fun committedExitRevokesOnlyCurrentOwnerOnceAndKeepsOrdinaryRippleEligible() {
        val gate = ConsentUiExitGate()
        val old = Any()
        val current = Any()
        var oldCalls = 0
        var newCalls = 0
        gate.claim(old) { oldCalls++; true }
        gate.claim(current) { newCalls++; false }
        gate.release(old)
        assertFalse(gate.commit())
        assertFalse(gate.commit())
        assertEquals(0,oldCalls)
        assertEquals(1,newCalls)
    }

    @Test fun privateFrameRiskSurvivesClearOrDisposeAndCommittedExitNeverCapturesIt() {
        val gate = ConsentUiExitGate()
        val owner = Any()
        var revokes = 0
        gate.claim(owner) { revokes++; false }
        gate.notePrivateFrame(owner)
        assertTrue(gate.commit())
        assertTrue(gate.commit())
        assertEquals(1,revokes)
        val disposed = ConsentUiExitGate()
        disposed.claim(owner) { false }
        disposed.notePrivateFrame(owner)
        disposed.release(owner)
        assertTrue(disposed.commit())
        val failed = ConsentUiExitGate()
        failed.claim(owner) { error("synthetic revoke failure") }
        assertTrue(failed.commit())
    }



    @Test fun successiveImeWritesKeepOnlyTheSameInputOwnerNeverNewSourceOrAccount() {
        val state = historical(initial())
        val owner = ui.fence(state)
        val typed = ui.promptWritten(state,owner)
        assertTrue(ui.sameInputOwner(typed,owner))
        assertFalse(ui.current(typed,owner)) // submit/confirm still require exact revision
        assertFalse(ui.sameInputOwner(fresh(typed),owner))
        assertFalse(ui.sameInputOwner(ui.modeWritten(typed,ui.fence(typed),ConsentPageMode.EDIT),owner))
        assertFalse(ui.sameInputOwner(ui.observeAuth(typed,typed.page,ConsentUiAuthMark(Any(),2,true,false)),owner))
    }

    @Test fun guestSelectionUsesExactActualPageNonceAndNeverPromotesToCloudSource() {
        val state=initial(auth=ConsentUiAuthMark(Any(),1,false,false))
        val actual=requireNotNull(state.auth).let { AgentPageNotice(it.reference,it.sequence,it.terminal) }
        val admission=AgentPageAdmission(state.page)
        assertTrue(admission.resume(state.page,actual))
        val lease=requireNotNull(admission.acquire(state.page,actual))
        val picker=requireNotNull(admission.beginPicker(state.page,actual,lease,AgentPagePickerRoute.PICKER))
        val pending=ui.beginLocalSelection(state,ui.fence(state),ConsentFreshSelectionRoute.PICKER,picker.nonce)
        val ticket=requireNotNull(pending.localLaunch)
        assertNull(admission.acquire(state.page,actual))
        assertTrue(admission.pause(state.page,picker))
        val paused=ui.pause(pending,pending.page,pending.controller,null,ticket)
        assertEquals(ConsentUiCallbackDecision.DEFER_UNTIL_RESUMED,
            ui.localSelectionCallback(paused,ticket,ticket.route,picker.nonce,true))
        assertSame(AgentPagePickerAdmission.DeferUntilResumed,
            admission.acceptPicker(state.page,actual,picker,picker.route,picker.nonce))
        assertTrue(admission.resume(state.page,actual,picker))
        val resumed=ui.resume(paused,state.page,state.controller)
        assertSame(AgentPagePickerAdmission.Drop,
            admission.acceptPicker(state.page,actual,picker,picker.route,"wrong"))
        val fresh=admission.acceptPicker(state.page,actual,picker,picker.route,picker.nonce)
        assertTrue(fresh is AgentPagePickerAdmission.Accepted)
        assertFalse(admission.verify(lease,state.page,actual))
        val completed=ui.completeLocalSelection(resumed,ticket,ticket.route,picker.nonce,true,true)
        assertTrue(completed.selection is ConsentUiSelection.LocalPreviewOnly)
        assertEquals(ConsentUiSendDecision.ReselectForCloud,
            ui.routeSend(completed,AgentRequestRoute.Legacy(true),absent))
        assertSame(AgentPagePickerAdmission.Drop,
            admission.acceptPicker(state.page,actual,picker,picker.route,picker.nonce))
    }

    @Test fun oldHistoryPersistenceRequiresCurrentNoticePageAndExplicitOrdinaryWritePermission() {
        val state = initial()
        val notice = requireNotNull(state.auth)
        assertTrue(ui.canWriteOrdinaryHistory(state,state.page,notice,true))
        assertFalse(ui.canWriteOrdinaryHistory(state,state.page,notice,false))
        assertFalse(ui.canWriteOrdinaryHistory(state,Any(),notice,true))
        assertFalse(ui.canWriteOrdinaryHistory(historical(state),state.page,notice,true))
        val local = ui.pause(state,state.page,state.controller,null)
        assertFalse(ui.canWriteOrdinaryHistory(local,state.page,notice,true))
        val changed = ui.observeAuth(state,state.page,ConsentUiAuthMark(Any(),2,true,false))
        assertFalse(ui.canWriteOrdinaryHistory(changed,state.page,notice,true))
        assertFalse(ui.canWriteOrdinaryHistory(changed,state.page,requireNotNull(changed.auth),false))
    }
}
