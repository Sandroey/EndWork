package com.example.mpfor200.screens.ai

import com.example.mpfor200.agent.consent.*
import com.example.mpfor200.server.*
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Test

class ConsentPageControllerTest {
    private val origin = "https://consent.invalid"
    private val uploaded = "/static/uploads/" + "a".repeat(32) + ".jpg"
    private val edited = "/static/uploads/" + "b".repeat(32) + ".jpg"
    private val prompt = "synthetic edit"
    private val text = "synthetic text"
    private fun jpeg() = byteArrayOf(-1,-40,1,2,-1,-39)

    /** Actual existing gate/transport/payload builders, with only synthetic wire and identity. */
    private inner class FakeWire : ConsentWirePort {
        val moshi = Moshi.Builder().add(KotlinJsonAdapterFactory()).build()
        var uploadCalls=0
        var editCalls=0
        var textCalls=0
        var uploadPrepares=0
        var editPrepares=0
        var textPrepares=0
        var capturedBytes: ByteArray?=null
        var capturedEdit: AgentEditRequest?=null
        var capturedText: AiChatRequest?=null
        var onPrepare: (RemoteConsentPhase)->Unit={}
        var onCall: suspend (RemoteConsentPhase,ConsentWireAttempt)->Unit={_,_->}
        var uploadResult: ConsentWireReply<UploadResult> =
            ConsentWireReply.Http(200,UploadResult(uploaded,width=2,height=3,size_bytes=6))
        var editResult: ConsentWireReply<AgentEditResponse> =
            ConsentWireReply.Http(200,AgentEditResponse(action="grade",reply="synthetic result",
                output_url=edited,width=2,height=3,process_id=7))
        var textResult: ConsentWireReply<AiChatResponse> =
            ConsentWireReply.Http(200,AiChatResponse(reply="synthetic reply"))
        override fun prepareUpload(payload: VerifiedUploadPayload): ConsentPreparedBody.Upload? {
            uploadPrepares++
            capturedBytes=payload.bytesForUpload()
            return ConsentPreparedBody.Upload.prepare(payload).also { onPrepare(RemoteConsentPhase.UPLOAD) }
        }
        override fun prepareEdit(request: AgentEditRequest): ConsentPreparedBody.Edit? {
            editPrepares++;capturedEdit=request
            return ConsentPreparedBody.Edit.prepare(moshi,request).also { onPrepare(RemoteConsentPhase.EDIT) }
        }
        override fun prepareText(request: AiChatRequest): ConsentPreparedBody.Text? {
            textPrepares++;capturedText=request
            return ConsentPreparedBody.Text.prepare(moshi,request).also { onPrepare(RemoteConsentPhase.TEXT_ONLY) }
        }
        override suspend fun upload(prepared: ConsentPreparedBody.Upload, attempt: ConsentWireAttempt): ConsentWireReply<UploadResult> {
            assertTrue(attempt.active())
            uploadCalls++;onCall(RemoteConsentPhase.UPLOAD,attempt);return uploadResult
        }
        override suspend fun edit(prepared: ConsentPreparedBody.Edit, attempt: ConsentWireAttempt): ConsentWireReply<AgentEditResponse> {
            assertTrue(attempt.active())
            editCalls++;onCall(RemoteConsentPhase.EDIT,attempt);return editResult
        }
        override suspend fun text(prepared: ConsentPreparedBody.Text, attempt: ConsentWireAttempt): ConsentWireReply<AiChatResponse> {
            assertTrue(attempt.active())
            textCalls++;onCall(RemoteConsentPhase.TEXT_ONLY,attempt);return textResult
        }
    }

    private inner class Scenario(authenticated: Boolean = true, generation: Long = 0L) {
        val pageOwner=Any()
        val admission=AgentPageAdmission(pageOwner)
        val publisher=ConsentAuthEpochPublisher()
        var noticeUnavailable=false
        private val tickets=mutableMapOf<ConsentFreshSelectionHandle,AgentPagePickerTicket>()
        fun actualNotice(): AgentPageNotice? = if (noticeUnavailable) null else publisher.noticeNow().let {
            AgentPageNotice(it,it.sequence,it.terminal)
        }
        var actual=ConsentLegacyIdentity(0,"",false)
        val read: ()->ConsentLegacyIdentity={actual}
        val wire=FakeWire()
        var opens=0
        var offline=false
        var authorityReads=0
        var onAuthorityRead: ()->Unit={}
        val gates=mutableListOf<RemoteImageConsentGate>()
        val factory=object : ConsentPageRuntimeFactory {
            override fun currentAuthority(): ConsentAuthSnapshot? {
                authorityReads++
                onAuthorityRead()
                return publisher.current(read)
            }
            override fun currentNotice()=actualNotice()
            override fun open(expectedExact: ConsentAuthSnapshot,page: ConsentPageProvider): ConsentPageRuntime? {
                if (currentAuthority() !== expectedExact) return null
                val lease=publisher.bindInvalidation(expectedExact,read) ?: return null
                val gate=RemoteImageConsentGate(RemoteImageUrlPolicy(origin))
                opens++
                gates+=gate
                val transport=RemoteConsentTransport(gate,ConsentAuthProvider { currentAuthority() },page,wire) { offline }
                return ConsentPageRuntime(expectedExact,lease,gate,transport)
            }
        }
        val q=ConsentPageController(factory,admission,pageOwner,generation)
        init {
            if (authenticated) login()
            resumePage()
        }
        fun resumePage(expected: AgentPagePickerTicket? = null) {
            assertTrue(admission.resume(pageOwner,actualNotice(),expected))
        }
        fun bouncePage() { assertTrue(admission.pause(pageOwner)); resumePage() }
        fun beginSelection(route: ConsentFreshSelectionRoute): ConsentFreshSelectionHandle? {
            val handle=q.beginFreshSelection(route) ?: return null
            tickets[handle]=requireNotNull(q.pickerTicketFor(handle))
            return handle
        }
        fun ticket(handle: ConsentFreshSelectionHandle)=requireNotNull(tickets[handle])
        fun acceptSelection(handle: ConsentFreshSelectionHandle,route: ConsentFreshSelectionRoute,
            resumed: Boolean, nonce: String? = tickets[handle]?.nonce): ConsentSourceHandle? =
            q.acceptFreshSelection(handle,route,resumed,nonce)
        fun selectLocal(): ConsentSourceHandle? {
            val handle=beginSelection(ConsentFreshSelectionRoute.PICKER) ?: return null
            return acceptSelection(handle,ConsentFreshSelectionRoute.PICKER,resumed=true)
        }

        fun login(owner: Long=7L, token: String="synthetic-token"): ConsentAuthSnapshot {
            val t=publisher.begin(ConsentAuthTransitionKind.LOGIN,read)
            val expected=ConsentLegacyIdentity(owner,token,true)
            val receipt=publisher.observeLegacyMutation(t,read) { actual=expected }
            assertTrue(publisher.finishServer(t,receipt,expected,read))
            assertTrue(admission.observeNotice(pageOwner,actualNotice()))
            return requireNotNull(factory.currentAuthority())
        }
        fun beginEdit(raw: String=prompt): ConsentProposalResult.NeedsPreparation {
            q.changeMode(ConsentPageMode.EDIT)
            assertNotNull(selectLocal())
            q.changePrompt(raw)
            return q.propose(ConsentPageRequest.EDIT) as ConsentProposalResult.NeedsPreparation
        }
        fun prepareCard(raw: String=prompt, bytes: ByteArray=jpeg()): ConsentPendingCard {
            val prep=beginEdit(raw)
            return (q.finishPreparation(prep.handle,bytes) as ConsentProposalResult.Confirm).card
        }
        fun textCard(raw: String=text): ConsentPendingCard {
            q.changeMode(ConsentPageMode.CHAT)
            q.showHistoricalSelection()
            q.changePrompt(raw)
            return (q.propose(ConsentPageRequest.TEXT_ONLY) as ConsentProposalResult.Confirm).card
        }
        fun approve(card: ConsentPendingCard) = requireNotNull(q.approve(card))
        fun zeroCalls() { assertEquals(0,wire.uploadCalls);assertEquals(0,wire.editCalls);assertEquals(0,wire.textCalls) }
        fun ended() = (q.view() as ConsentPageView.Finished).outcome as ConsentPageOutcome.Ended
    }

    @Test fun explicitExactCardOnlyAndOneBundleOneUploadThenEditWithSamePageReference() = runBlocking {
        val s=Scenario()
        val card=s.prepareCard()
        assertTrue(card.includesUpload)
        assertEquals(prompt,card.instruction)
        assertNull(s.q.current())
        val forged=ConsentPendingCard(card.request,card.instruction,card.includesUpload,card.jpegBytes,false)
        assertNull(s.q.approve(forged))
        assertSame(ConsentPageOutcome.Ignored,s.q.execute(ConsentExecutionHandle()))
        s.zeroCalls()
        val handle=s.approve(card)
        val ref=requireNotNull(s.q.current())
        assertSame(ref,s.q.current())
        assertNull(s.q.approve(card))
        val phases=mutableListOf<RemoteConsentPhase>()
        s.wire.onCall={ phase,attempt ->
            phases+=phase
            assertSame(ref,s.q.current())
            assertTrue(attempt.active())
        }
        assertTrue(s.q.execute(handle) is ConsentPageOutcome.Edited)
        assertEquals(listOf(RemoteConsentPhase.UPLOAD,RemoteConsentPhase.EDIT),phases)
        assertEquals(1,s.wire.uploadCalls);assertEquals(1,s.wire.editCalls);assertEquals(0,s.wire.textCalls)
        assertEquals(origin+uploaded,s.wire.capturedEdit?.image_url)
        assertEquals(prompt,s.wire.capturedEdit?.instruction)
        assertNull(s.q.current())
        assertSame(ConsentPageOutcome.Ignored,s.q.execute(handle))
        assertEquals(1,s.wire.editCalls)
    }

    @Test fun preparedBytesAndPreviewAreFrozenBeforeApprovalAndUpload() = runBlocking {
        val s=Scenario()
        val input=jpeg()
        val expected=input.clone()
        val card=s.prepareCard(bytes=input)
        input[2]=99
        val preview=requireNotNull(s.q.previewJpeg(card))
        assertArrayEquals(expected,preview)
        preview[3]=88
        assertArrayEquals(expected,s.q.previewJpeg(card))
        val execution=s.approve(card)
        assertNull(s.q.previewJpeg(card))
        assertTrue(s.q.execute(execution) is ConsentPageOutcome.Edited)
        assertArrayEquals(expected,s.wire.capturedBytes)
    }

    @Test fun acceptedNewSourceRequiresFreshConsentForExistingEditWithoutNewUpload() = runBlocking {
        val s=Scenario()
        val first=s.approve(s.prepareCard())
        val before=requireNotNull(s.q.current())
        val result=s.q.execute(first) as ConsentPageOutcome.Edited
        assertEquals(origin+edited,result.canonicalUrl)
        s.q.changePrompt("synthetic next edit")
        val next=(s.q.propose(ConsentPageRequest.EDIT) as ConsentProposalResult.Confirm).card
        assertFalse(next.includesUpload)
        assertNull(s.q.previewJpeg(next))
        val second=s.approve(next)
        val after=requireNotNull(s.q.current())
        assertEquals(before.sessionId,after.sessionId)
        assertNotEquals(before.sourceVersion,after.sourceVersion)
        assertNotEquals(before.actionId,after.actionId)
        assertTrue(after.requestGeneration>before.requestGeneration)
        assertTrue(s.q.execute(second) is ConsentPageOutcome.Edited)
        assertEquals(1,s.wire.uploadCalls)
        assertEquals(2,s.wire.editCalls)
        assertEquals(origin+edited,s.wire.capturedEdit?.image_url)
        assertEquals("synthetic next edit",s.wire.capturedEdit?.instruction)
    }

    @Test fun historicalImageCannotBecomeEditableButTextOnlyIsOneEphemeralRequest() = runBlocking {
        val s=Scenario()
        s.q.showHistoricalSelection()
        s.q.changeMode(ConsentPageMode.EDIT)
        s.q.changePrompt(prompt)
        assertEquals(ConsentProposalResult.Rejected(ConsentPageBlock.RESELECT_SOURCE),s.q.propose(ConsentPageRequest.EDIT))
        s.zeroCalls()
        val card=s.textCard(" exact text \uD83D\uDE00 ")
        s.wire.textResult=ConsentWireReply.Http(200,AiChatResponse(reply="plain",
            context_summary="discard",actions=listOf(AiChatAction(type="app_shortcut")),
            need_client_tool="get_user_location"))
        val result=s.q.execute(s.approve(card)) as ConsentPageOutcome.Text
        assertEquals("plain",result.reply)
        assertTrue(result.requiresSeparateToolApproval)
        assertEquals(1,s.wire.textCalls);assertEquals(0,s.wire.uploadCalls);assertEquals(0,s.wire.editCalls)
        val body=requireNotNull(s.wire.capturedText)
        assertEquals(" exact text \uD83D\uDE00 ",body.message)
        assertEquals("",body.image_url);assertNull(body.image_stats)
        assertTrue(body.history.isEmpty());assertEquals("",body.context_summary)
        assertNull(body.latitude);assertNull(body.longitude);assertEquals("",body.local_date)
        assertEquals("",body.location_name);assertFalse(body.location_attempted)
    }

    @Test fun noSelectionWrongModeInvalidTextAndLocalModeNeverOpenOrSend() {
        val s=Scenario()
        s.q.changePrompt(text)
        assertEquals(ConsentProposalResult.Rejected(ConsentPageBlock.NO_SELECTION),s.q.propose(ConsentPageRequest.TEXT_ONLY))
        s.q.showHistoricalSelection()
        assertEquals(ConsentProposalResult.Rejected(ConsentPageBlock.WRONG_MODE),s.q.propose(ConsentPageRequest.EDIT))
        for (invalid in listOf(""," ","x\uD800","x\u0000","a".repeat(8001))) {
            s.q.changePrompt(invalid)
            assertEquals(ConsentProposalResult.Rejected(ConsentPageBlock.INVALID_TEXT),s.q.propose(ConsentPageRequest.TEXT_ONLY))
        }
        s.q.setRemoteEligible(false)
        s.q.changePrompt(text)
        assertNull(s.selectLocal())
        assertEquals(ConsentProposalResult.Rejected(ConsentPageBlock.NOT_ELIGIBLE),s.q.propose(ConsentPageRequest.TEXT_ONLY))
        assertEquals(0,s.opens)
        s.zeroCalls()
    }

    @Test fun noVerifiedAuthAndOldSameTokenSelectionCannotAuthorizeEdit() {
        val s=Scenario(authenticated=false)
        s.q.changeMode(ConsentPageMode.EDIT)
        assertNull(s.selectLocal())
        s.q.setRemoteEligible(true)
        s.q.showHistoricalSelection()
        s.q.changePrompt(prompt)
        assertEquals(ConsentProposalResult.Rejected(ConsentPageBlock.UNVERIFIED_AUTH),s.q.propose(ConsentPageRequest.EDIT))
        s.login()
        s.q.setRemoteEligible(true)
        assertEquals(ConsentProposalResult.Rejected(ConsentPageBlock.RESELECT_SOURCE),s.q.propose(ConsentPageRequest.EDIT))
        val card=s.prepareCard()
        s.login() // same token, new real authority epoch
        assertNull(s.q.approve(card))
        assertEquals(ConsentPageEnd.NOT_SENT,s.ended().disposition)
        assertNull(s.q.current())
        assertEquals(ConsentProposalResult.Rejected(ConsentPageBlock.RESELECT_SOURCE),s.q.propose(ConsentPageRequest.EDIT))
        s.zeroCalls()
    }

    @Test fun sameValuePromptAndSameValueReselectionInvalidateOldHandlesAndProof() = runBlocking {
        val s=Scenario()
        val prep=s.beginEdit()
        s.q.changePrompt(prompt)
        assertSame(ConsentProposalResult.Ignored,s.q.finishPreparation(prep.handle,jpeg()))
        val fresh=s.q.propose(ConsentPageRequest.EDIT) as ConsentProposalResult.NeedsPreparation
        assertSame(prep.source,fresh.source)
        val old=(s.q.finishPreparation(fresh.handle,jpeg()) as ConsentProposalResult.Confirm).card
        val oldSource=fresh.source
        val replacement=requireNotNull(s.selectLocal())
        assertNotSame(oldSource,replacement)
        assertNotEquals(oldSource.version,replacement.version)
        assertNull(s.q.approve(old))
        val new=s.q.propose(ConsentPageRequest.EDIT) as ConsentProposalResult.NeedsPreparation
        assertSame(replacement,new.source)
        val card=(s.q.finishPreparation(new.handle,jpeg()) as ConsentProposalResult.Confirm).card
        val approved=s.approve(card)
        s.q.changePrompt(prompt) // same value is a genuine new event
        assertNull(s.q.current())
        assertSame(ConsentPageOutcome.Ignored,s.q.execute(approved))
        assertEquals(ConsentPageEnd.NOT_SENT,s.ended().disposition)
        s.zeroCalls()
    }

    @Test fun invalidPhotoAndCancelPreparationRequireNewExplicitProposal() {
        val s=Scenario()
        for (bad in listOf(byteArrayOf(),byteArrayOf(1,2,3,4),ByteArray(8*1024*1024+1))) {
            val p=s.beginEdit()
            assertEquals(ConsentProposalResult.Rejected(ConsentPageBlock.INVALID_IMAGE),s.q.finishPreparation(p.handle,bad))
            assertSame(ConsentProposalResult.Ignored,s.q.finishPreparation(p.handle,jpeg()))
        }
        val next=s.beginEdit()
        val cancelled=s.q.cancelPreparation(next.handle) as ConsentPageOutcome.Ended
        assertEquals(ConsentPageEnd.NOT_SENT,cancelled.disposition)
        assertFalse(cancelled.mayHaveDispatched)
        assertSame(ConsentProposalResult.Ignored,s.q.finishPreparation(next.handle,jpeg()))
        s.zeroCalls()
    }

    @Test fun foregroundAbaRevokeOldCardEvenWhenCurrentAgain() {
        val s=Scenario()
        val old=s.prepareCard()
        s.bouncePage()
        assertNull(s.q.approve(old))
        assertNull(s.q.current())
        assertEquals(ConsentPageEnd.NOT_SENT,s.ended().disposition)
        assertEquals(ConsentProposalResult.Rejected(ConsentPageBlock.RESELECT_SOURCE),s.q.propose(ConsentPageRequest.EDIT))
        val card=s.prepareCard()
        s.bouncePage() // actual route epoch changed despite same notice/value
        assertNull(s.q.approve(card))
        assertEquals(ConsentPageEnd.NOT_SENT,s.ended().disposition)
        s.zeroCalls()
    }

    @Test fun oldConfirmedHandleCannotPoisonNewActiveConfirmationOrGeneration() = runBlocking {
        val s=Scenario()
        val old=s.textCard()
        val oldHandle=s.approve(old)
        val before=requireNotNull(s.q.current())
        s.q.changePrompt(text)
        val card=(s.q.propose(ConsentPageRequest.TEXT_ONLY) as ConsentProposalResult.Confirm).card
        val new=s.approve(card)
        val after=requireNotNull(s.q.current())
        assertNotSame(before,after)
        assertTrue(after.requestGeneration>before.requestGeneration)
        assertNull(s.q.approve(old))
        assertSame(ConsentPageOutcome.Ignored,s.q.cancelExecution(oldHandle))
        assertSame(ConsentPageOutcome.Ignored,s.q.execute(oldHandle))
        assertSame(after,s.q.current())
        assertTrue(s.q.execute(new) is ConsentPageOutcome.Text)
        assertEquals(1,s.wire.textCalls)
    }

    @Test fun cancelBeforeExecutionClearsApprovalAndNoWirePreparationOrCall() = runBlocking {
        val s=Scenario()
        val card=s.textCard()
        val handle=s.approve(card)
        val stopped=s.q.cancelExecution(handle) as ConsentPageOutcome.Ended
        assertEquals(ConsentPageEnd.NOT_SENT,stopped.disposition)
        assertFalse(stopped.mayHaveDispatched)
        assertNull(s.q.current())
        assertSame(ConsentPageOutcome.Ignored,s.q.execute(handle))
        assertEquals(0,s.wire.textPrepares)
        s.zeroCalls()
    }

    @Test fun actualNoticeUnavailableBeforeBeginBlocksEvenUnobservedByUi() = runBlocking {
        val s=Scenario()
        val handle=s.approve(s.textCard())
        s.noticeUnavailable=true // actual provider now missing, even before the UI observer
        assertNull(s.q.current())
        val outcome=s.ended()
        assertSame(ConsentPageOutcome.Ignored,s.q.execute(handle))
        assertEquals(ConsentPageEnd.NOT_SENT,outcome.disposition)
        assertNull(s.q.current())
        assertEquals(0,s.wire.textPrepares)
        s.zeroCalls()
    }

    @Test fun foregroundRevokeAfterAcceptedUploadBlocksEditPhaseAndRetainsPartialDisclosure() = runBlocking {
        val s=Scenario()
        val handle=s.approve(s.prepareCard())
        // The accepted upload proof already exists once the new EDIT payload is prepared.
        // Revoke admission here, before the EDIT network call may be invoked.
        s.wire.onPrepare={phase -> if (phase == RemoteConsentPhase.EDIT) s.bouncePage() }
        // The live transport guard synchronously revokes the executing child scope.
        // Cancellation propagates, but the exact page's UNKNOWN receipt is retained.
        try {
            s.q.execute(handle)
            fail("Current admission loss must cancel the executing scope")
        } catch (_: CancellationException) { /* expected structured cancellation */ }
        val outcome=s.ended()
        assertEquals(ConsentPageEnd.UNKNOWN,outcome.disposition)
        assertTrue(outcome.mayHaveDispatched)
        assertTrue(outcome.uploadAccepted)
        assertEquals(1,s.wire.uploadCalls)
        assertEquals(0,s.wire.editCalls);assertEquals(1,s.wire.editPrepares)
        assertNull(s.q.current())
        assertSame(ConsentPageOutcome.Ignored,s.q.execute(handle))
        assertEquals(1,s.wire.uploadCalls);assertEquals(0,s.wire.editCalls)
    }

    @Test fun unknownUploadIsNeverAutomaticallyEditedOrRetriedAndNewConsentWarns() = runBlocking {
        val s=Scenario()
        val first=s.approve(s.prepareCard())
        s.wire.uploadResult=ConsentWireReply.Failed
        val outcome=s.q.execute(first) as ConsentPageOutcome.Ended
        assertEquals(ConsentPageEnd.UNKNOWN,outcome.disposition)
        assertTrue(outcome.mayHaveDispatched)
        assertFalse(outcome.uploadAccepted)
        assertEquals(1,s.wire.uploadCalls);assertEquals(0,s.wire.editCalls)
        assertSame(ConsentPageOutcome.Ignored,s.q.execute(first))
        val next=s.q.propose(ConsentPageRequest.EDIT) as ConsentProposalResult.NeedsPreparation
        val card=(s.q.finishPreparation(next.handle,jpeg()) as ConsentProposalResult.Confirm).card
        assertTrue(card.previousOutcomeUncertain)
        assertEquals(1,s.wire.uploadCalls);assertEquals(0,s.wire.editCalls)
    }

    @Test fun knownRejectionDoesNotClaimNothingWasSentOrAutomaticallyRetry() = runBlocking {
        val s=Scenario()
        val h=s.approve(s.textCard())
        s.wire.textResult=ConsentWireReply.Http(422,null)
        val outcome=s.q.execute(h) as ConsentPageOutcome.Ended
        assertEquals(ConsentPageEnd.SERVER_REJECTED,outcome.disposition)
        assertTrue(outcome.mayHaveDispatched)
        assertEquals(422,outcome.httpStatus)
        assertEquals(1,s.wire.textCalls)
        assertSame(ConsentPageOutcome.Ignored,s.q.execute(h))
        assertEquals(1,s.wire.textCalls)
    }

    @Test fun revocationDuringWirePreparationIsNotSentAndNeverCallsWire() = runBlocking {
        val s=Scenario()
        val h=s.approve(s.textCard())
        s.wire.onPrepare={
            s.bouncePage() // real foreground epoch invalidation before dispatch
        }
        try { s.q.execute(h) } catch (_: CancellationException) { /* expected child revocation */ }
        val outcome=s.ended()
        assertEquals(ConsentPageEnd.NOT_SENT,outcome.disposition)
        assertFalse(outcome.mayHaveDispatched)
        assertEquals(1,s.wire.textPrepares)
        s.zeroCalls()
        assertNull(s.q.current())
    }

    @Test fun sameTokenReplacementAfterBeginIsUnknownAndCannotApplyLateResult() = runBlocking {
        val s=Scenario()
        val h=s.approve(s.textCard())
        val old=requireNotNull(s.q.current())
        s.wire.onCall={phase,attempt->
            assertEquals(RemoteConsentPhase.TEXT_ONLY,phase)
            s.login() // actual epoch+lease replacement while the fake call is in flight
            assertFalse(attempt.active())
        }
        try { s.q.execute(h) } catch (_: CancellationException) { /* expected child revocation */ }
        val outcome=s.ended()
        assertEquals(ConsentPageEnd.UNKNOWN,outcome.disposition)
        assertTrue(outcome.mayHaveDispatched)
        assertEquals(1,s.wire.textCalls)
        assertNull(s.q.current())
        s.wire.onCall={_,_->}
        val next=s.approve(s.textCard("new after epoch"))
        assertNotSame(old,s.q.current())
        assertTrue(s.q.execute(next) is ConsentPageOutcome.Text)
        assertEquals(2,s.wire.textCalls)
        assertTrue(s.opens>=2)
    }

    @Test fun promptChangeBetweenAcceptedUploadAndEditMakesOldBundleUnknownButAllowsNewExplicitEdit() = runBlocking {
        val s=Scenario()
        val h=s.approve(s.prepareCard())
        s.wire.onPrepare={phase->
            if (phase == RemoteConsentPhase.EDIT) s.q.changePrompt("new exact instruction")
        }
        try { s.q.execute(h) } catch (_: CancellationException) { /* explicit new prompt invalidates */ }
        val outcome=s.ended()
        assertEquals(ConsentPageEnd.UNKNOWN,outcome.disposition)
        assertTrue(outcome.uploadAccepted)
        assertTrue(outcome.mayHaveDispatched)
        assertEquals(1,s.wire.uploadCalls);assertEquals(0,s.wire.editCalls)
        s.wire.onPrepare={}
        val card=(s.q.propose(ConsentPageRequest.EDIT) as ConsentProposalResult.Confirm).card
        assertFalse(card.includesUpload) // current same-session accepted upload retained
        assertTrue(card.previousOutcomeUncertain)
        assertTrue(s.q.execute(s.approve(card)) is ConsentPageOutcome.Edited)
        assertEquals(1,s.wire.uploadCalls);assertEquals(1,s.wire.editCalls)
        assertEquals(origin+uploaded,s.wire.capturedEdit?.image_url)
        assertEquals("new exact instruction",s.wire.capturedEdit?.instruction)
    }

    @Test fun lateCancelledResponseCannotOverwriteNewApprovalOrClearItsBusyState() = runBlocking {
        val s=Scenario()
        val entered=CompletableDeferred<Unit>()
        val release=CompletableDeferred<Unit>()
        val old=s.approve(s.textCard())
        s.wire.onCall={_,_->
            if (s.wire.textCalls == 1) {
                entered.complete(Unit)
                // Synthetic delayed return after cancellation; real transport checks current.
                withContext(NonCancellable) { release.await() }
            }
        }
        val oldJob=async { s.q.execute(old) }
        entered.await()
        s.q.changePrompt("new independent text")
        assertEquals(ConsentPageEnd.UNKNOWN,s.ended().disposition)
        val nextCard=(s.q.propose(ConsentPageRequest.TEXT_ONLY) as ConsentProposalResult.Confirm).card
        val next=s.approve(nextCard)
        val ref=requireNotNull(s.q.current())
        release.complete(Unit)
        try { oldJob.await() } catch (_: CancellationException) {}
        assertSame(ref,s.q.current())
        assertTrue(s.q.view() is ConsentPageView.Approved)
        assertSame(ConsentPageOutcome.Ignored,s.q.cancelExecution(old))
        assertTrue(s.q.execute(next) is ConsentPageOutcome.Text)
        assertEquals(2,s.wire.textCalls)
        assertEquals("new independent text",s.wire.capturedText?.message)
    }

    @Test fun duplicateExecutionWhileFirstRunningDoesNotConsumeOrPoisonIt() = runBlocking {
        val s=Scenario()
        val entered=CompletableDeferred<Unit>()
        val release=CompletableDeferred<Unit>()
        val h=s.approve(s.textCard())
        s.wire.onCall={_,_->entered.complete(Unit);release.await()}
        val first=async { s.q.execute(h) }
        entered.await()
        assertTrue(s.q.view() is ConsentPageView.Running)
        assertSame(ConsentPageOutcome.Ignored,s.q.execute(h))
        assertEquals(1,s.wire.textCalls)
        release.complete(Unit)
        assertTrue(first.await() is ConsentPageOutcome.Text)
        assertEquals(1,s.wire.textCalls)
    }

    @Test fun newSelectionModeResetAndLocalEntryDoNotCarryAcceptedRemoteProof() = runBlocking {
        val s=Scenario()
        assertTrue(s.q.execute(s.approve(s.prepareCard())) is ConsentPageOutcome.Edited)
        assertNotNull(s.selectLocal())
        s.q.changePrompt(prompt)
        val fresh=s.q.propose(ConsentPageRequest.EDIT) as ConsentProposalResult.NeedsPreparation
        s.q.cancelPreparation(fresh.handle)
        s.q.setRemoteEligible(false)
        assertEquals(ConsentProposalResult.Rejected(ConsentPageBlock.NOT_ELIGIBLE),s.q.propose(ConsentPageRequest.EDIT))
        s.q.setRemoteEligible(true)
        assertEquals(ConsentProposalResult.Rejected(ConsentPageBlock.RESELECT_SOURCE),s.q.propose(ConsentPageRequest.EDIT))
        s.q.reset()
        s.q.changePrompt(prompt)
        assertEquals(ConsentProposalResult.Rejected(ConsentPageBlock.NO_SELECTION),s.q.propose(ConsentPageRequest.EDIT))
        assertEquals(1,s.wire.uploadCalls);assertEquals(1,s.wire.editCalls)
    }

    @Test fun preparationCancellationDoesNotInheritPriorTerminalDispatchHistory() = runBlocking {
        val s=Scenario()
        val h=s.approve(s.prepareCard())
        s.wire.uploadResult=ConsentWireReply.Failed
        assertEquals(ConsentPageEnd.UNKNOWN,(s.q.execute(h) as ConsentPageOutcome.Ended).disposition)
        val prep=s.q.propose(ConsentPageRequest.EDIT) as ConsentProposalResult.NeedsPreparation
        val stop=s.q.cancelPreparation(prep.handle) as ConsentPageOutcome.Ended
        assertEquals(ConsentPageEnd.NOT_SENT,stop.disposition)
        assertFalse(stop.mayHaveDispatched)
        assertEquals(1,s.wire.uploadCalls);assertEquals(0,s.wire.editCalls)
    }

    @Test fun generationExhaustionNeverWrapsOrAuthorizesAndCloseIsTerminal() {
        val s=Scenario(generation=Long.MAX_VALUE-2)
        assertNotNull(s.selectLocal())
        s.q.changePrompt(text)
        assertEquals(ConsentProposalResult.Rejected(ConsentPageBlock.GENERATION_EXHAUSTED),
            s.q.propose(ConsentPageRequest.TEXT_ONLY))
        assertNull(s.q.current())
        assertEquals(0,s.opens)
        s.q.close()
        assertEquals(ConsentProposalResult.Rejected(ConsentPageBlock.CLOSED),s.q.propose(ConsentPageRequest.TEXT_ONLY))
        s.zeroCalls()
    }

    @Test fun sameTokenReloginRevokesOldPendingPreviewBytesAndCannotPoisonFreshCard() {
        val s=Scenario()
        val old=s.prepareCard()
        assertNotNull(s.q.previewJpeg(old))
        s.login()
        assertNull(s.q.previewJpeg(old))
        assertNull(s.q.approve(old))
        assertEquals(ConsentPageEnd.NOT_SENT,s.ended().disposition)
        val fresh=s.prepareCard()
        assertNull(s.q.previewJpeg(old))
        assertArrayEquals(jpeg(),s.q.previewJpeg(fresh))
        assertNotNull(s.q.approve(fresh))
        s.zeroCalls()
    }

    @Test fun pageEpochRevokeOldPendingPreviewBytesAndCannotPoisonFreshCard() {
        val s=Scenario()
        val old=s.prepareCard()
        s.bouncePage()
        assertNull(s.q.previewJpeg(old))
        assertNull(s.q.approve(old))
        assertEquals(ConsentPageEnd.NOT_SENT,s.ended().disposition)
        val fresh=s.prepareCard()
        assertNull(s.q.previewJpeg(old))
        assertArrayEquals(jpeg(),s.q.previewJpeg(fresh))
        assertNotNull(s.q.approve(fresh))
        s.zeroCalls()
    }

    @Test fun pickerLaunchIsNonAuthorizingAndExactResumedCallbackConsumesOnce() {
        val s=Scenario()
        s.q.changeMode(ConsentPageMode.EDIT)
        val launch=requireNotNull(s.beginSelection(ConsentFreshSelectionRoute.PICKER))
        assertNull(s.q.current())
        assertEquals(ConsentProposalResult.Rejected(ConsentPageBlock.NOT_ELIGIBLE),
            s.q.propose(ConsentPageRequest.EDIT))
        assertNull(s.beginSelection(ConsentFreshSelectionRoute.EDITOR))
        // Old callers without the real nonce and forged/wrong nonce cannot bypass U0.
        assertNull(s.q.acceptFreshSelection(launch,ConsentFreshSelectionRoute.PICKER,resumed=true))
        assertNull(s.acceptSelection(launch,ConsentFreshSelectionRoute.PICKER,resumed=true,nonce="wrong"))
        val reads=s.authorityReads
        assertNull(s.acceptSelection(launch,ConsentFreshSelectionRoute.PICKER,resumed=false))
        assertNull(s.acceptSelection(launch,ConsentFreshSelectionRoute.EDITOR,resumed=true))
        assertNull(s.acceptSelection(ConsentFreshSelectionHandle(),ConsentFreshSelectionRoute.PICKER,resumed=true))
        assertFalse(s.q.cancelFreshSelection(launch,ConsentFreshSelectionRoute.EDITOR))
        assertEquals(reads,s.authorityReads) // wrong/early callback does not even read authority
        val selected=requireNotNull(s.acceptSelection(launch,ConsentFreshSelectionRoute.PICKER,resumed=true))
        assertNull(s.acceptSelection(launch,ConsentFreshSelectionRoute.PICKER,resumed=true))
        assertFalse(s.q.cancelFreshSelection(launch,ConsentFreshSelectionRoute.PICKER))
        assertEquals(0,s.opens)
        s.q.changePrompt(prompt)
        val prep=s.q.propose(ConsentPageRequest.EDIT) as ConsentProposalResult.NeedsPreparation
        assertSame(selected,prep.source)
        assertEquals(1,s.opens) // only a NEW explicit proposal may construct the restricted runtime
        s.zeroCalls()
    }

    @Test fun actualU0PickerPauseDefersEvenIfCallerClaimsResumedAndFreshNonceWinsOnce() {
        val s=Scenario()
        s.q.changeMode(ConsentPageMode.EDIT)
        val handle=requireNotNull(s.beginSelection(ConsentFreshSelectionRoute.PICKER))
        val ticket=s.ticket(handle)
        assertTrue(s.admission.pause(s.pageOwner,ticket))
        assertNull(s.admission.acquire(s.pageOwner,s.actualNotice()))
        assertNull(s.acceptSelection(handle,ConsentFreshSelectionRoute.PICKER,resumed=true))
        assertTrue(s.admission.isPickerCurrent(ticket))
        assertNull(s.q.current())
        s.resumePage(ticket)
        assertNull(s.admission.acquire(s.pageOwner,s.actualNotice()))
        assertNull(s.q.acceptFreshSelection(handle,ConsentFreshSelectionRoute.PICKER,resumed=true))
        assertNull(s.acceptSelection(handle,ConsentFreshSelectionRoute.PICKER,resumed=true,nonce="foreign"))
        val selected=requireNotNull(s.acceptSelection(handle,ConsentFreshSelectionRoute.PICKER,resumed=true))
        assertTrue(ticket.isRevoked())
        assertNull(s.acceptSelection(handle,ConsentFreshSelectionRoute.PICKER,resumed=true))
        s.q.changePrompt(prompt)
        assertSame(selected,(s.q.propose(ConsentPageRequest.EDIT) as ConsentProposalResult.NeedsPreparation).source)
        s.zeroCalls()
    }

    @Test fun oldU0ResumeAndQCallbackCannotReopenWireDuringNewPicker() {
        val s=Scenario()
        val old=requireNotNull(s.beginSelection(ConsentFreshSelectionRoute.PICKER))
        val oldTicket=s.ticket(old)
        assertTrue(s.q.cancelFreshSelection(old,ConsentFreshSelectionRoute.PICKER))
        s.q.setRemoteEligible(true)
        val next=requireNotNull(s.beginSelection(ConsentFreshSelectionRoute.EDITOR))
        val ticket=s.ticket(next)
        assertTrue(s.admission.pause(s.pageOwner,ticket))
        assertFalse(s.admission.resume(s.pageOwner,s.actualNotice(),oldTicket))
        assertNull(s.admission.acquire(s.pageOwner,s.actualNotice()))
        assertNull(s.acceptSelection(old,ConsentFreshSelectionRoute.PICKER,resumed=true))
        assertTrue(s.admission.isPickerCurrent(ticket))
        s.resumePage(ticket)
        assertNotNull(s.acceptSelection(next,ConsentFreshSelectionRoute.EDITOR,resumed=true))
        assertEquals(0,s.opens)
        s.zeroCalls()
    }

    @Test fun changedActualNoticeAfterBeginCannotAuthorizeEvenWhenUiObserverIsDelayed() = runBlocking {
        val s=Scenario()
        val handle=s.approve(s.textCard())
        s.noticeUnavailable=true
        assertNull(s.q.current())
        assertSame(ConsentPageOutcome.Ignored,s.q.execute(handle))
        assertEquals(ConsentPageEnd.NOT_SENT,s.ended().disposition)
        s.zeroCalls()
    }

    @Test fun editorMatchingRouteUsesSameHardSelectionFence() {
        val s=Scenario()
        s.q.changeMode(ConsentPageMode.EDIT)
        val launch=requireNotNull(s.beginSelection(ConsentFreshSelectionRoute.EDITOR))
        val source=requireNotNull(s.acceptSelection(launch,ConsentFreshSelectionRoute.EDITOR,resumed=true))
        assertEquals(0,s.opens)
        s.q.changePrompt(prompt)
        val prep=s.q.propose(ConsentPageRequest.EDIT) as ConsentProposalResult.NeedsPreparation
        assertSame(source,prep.source)
        assertTrue(s.q.isPreparationCurrent(prep.handle,source))
        s.zeroCalls()
    }

    @Test fun launchRevokesOldConfirmationBeforeUserLeavesAndDoesNotApproveAnything() {
        val s=Scenario()
        val previous=s.prepareCard()
        val launch=requireNotNull(s.beginSelection(ConsentFreshSelectionRoute.PICKER))
        assertNull(s.q.previewJpeg(previous))
        assertNull(s.q.approve(previous))
        assertNull(s.q.current())
        assertEquals(ConsentPageEnd.NOT_SENT,s.ended().disposition)
        assertTrue(s.q.cancelFreshSelection(launch,ConsentFreshSelectionRoute.PICKER))
        assertEquals(ConsentProposalResult.Rejected(ConsentPageBlock.NOT_ELIGIBLE),
            s.q.propose(ConsentPageRequest.EDIT))
        // An actual ordinary RESUMED page, not the source token, restores eligibility.
        s.q.setRemoteEligible(true)
        assertEquals(ConsentProposalResult.Rejected(ConsentPageBlock.RESELECT_SOURCE),
            s.q.propose(ConsentPageRequest.EDIT))
        s.zeroCalls()
    }

    @Test fun guestUnverifiedAndPausedPageCannotCreateFreshLaunch() {
        val guest=Scenario(authenticated=false)
        assertNull(guest.beginSelection(ConsentFreshSelectionRoute.PICKER))
        assertEquals(0,guest.opens)
        guest.login()
        guest.q.setRemoteEligible(true)
        assertEquals(ConsentProposalResult.Rejected(ConsentPageBlock.NO_SELECTION),
            guest.q.propose(ConsentPageRequest.TEXT_ONLY))
        guest.zeroCalls()

        val active=Scenario()
        assertTrue(active.admission.pause(active.pageOwner))
        assertNull(active.beginSelection(ConsentFreshSelectionRoute.PICKER))
        assertEquals(0,active.opens)
        active.resumePage()
        active.q.setRemoteEligible(true)
        assertNotNull(active.beginSelection(ConsentFreshSelectionRoute.PICKER))
        active.zeroCalls()
    }

    @Test fun sameTokenNewEpochDuringPickerRejectsFreshCallbackAndNeverOpensWire() {
        val s=Scenario()
        val launch=requireNotNull(s.beginSelection(ConsentFreshSelectionRoute.PICKER))
        s.login()
        assertNull(s.acceptSelection(launch,ConsentFreshSelectionRoute.PICKER,resumed=true))
        assertEquals(0,s.opens)
        s.q.setRemoteEligible(true)
        val newLaunch=requireNotNull(s.beginSelection(ConsentFreshSelectionRoute.PICKER))
        assertNull(s.acceptSelection(launch,ConsentFreshSelectionRoute.PICKER,resumed=true))
        assertNotNull(s.acceptSelection(newLaunch,ConsentFreshSelectionRoute.PICKER,resumed=true))
        assertEquals(0,s.opens)
        s.zeroCalls()
    }

    @Test fun foregroundAbaDuringPickerOrActualNoticeLossRejectsFreshCallback() {
        val s=Scenario()
        val launch=requireNotNull(s.beginSelection(ConsentFreshSelectionRoute.PICKER))
        s.bouncePage()
        assertNull(s.acceptSelection(launch,ConsentFreshSelectionRoute.PICKER,resumed=true))
        assertEquals(0,s.opens)
        s.q.setRemoteEligible(true)
        val next=requireNotNull(s.beginSelection(ConsentFreshSelectionRoute.EDITOR))
        // Actual notice briefly unavailable, even if the foreground publisher still holds its old ticket.
        s.noticeUnavailable=true
        assertNull(s.acceptSelection(next,ConsentFreshSelectionRoute.EDITOR,resumed=true))
        assertEquals(0,s.opens)
        s.zeroCalls()
    }

    @Test fun foregroundAbaAfterFreshCallbackBeforeProposalRequiresReselection() {
        val s=Scenario()
        s.q.changeMode(ConsentPageMode.EDIT)
        val launch=requireNotNull(s.beginSelection(ConsentFreshSelectionRoute.PICKER))
        assertNotNull(s.acceptSelection(launch,ConsentFreshSelectionRoute.PICKER,resumed=true))
        s.bouncePage()
        s.q.changePrompt(prompt)
        assertEquals(ConsentProposalResult.Rejected(ConsentPageBlock.STALE),
            s.q.propose(ConsentPageRequest.EDIT))
        assertEquals(0,s.opens)
        assertEquals(ConsentProposalResult.Rejected(ConsentPageBlock.RESELECT_SOURCE),
            s.q.propose(ConsentPageRequest.EDIT))
        s.zeroCalls()
    }

    @Test fun oldCallbacksCancelAndCrossControllerHandlesCannotPoisonCurrentLaunch() {
        val s=Scenario()
        val original=requireNotNull(s.beginSelection(ConsentFreshSelectionRoute.PICKER))
        val otherPage=Any()
        val otherAdmission=AgentPageAdmission(otherPage)
        assertTrue(otherAdmission.resume(otherPage,s.actualNotice()))
        val other=ConsentPageController(s.factory,otherAdmission,otherPage)
        assertNull(other.acceptFreshSelection(original,ConsentFreshSelectionRoute.PICKER,resumed=true,
            nonce=s.ticket(original).nonce))
        assertFalse(other.cancelFreshSelection(original,ConsentFreshSelectionRoute.PICKER))
        assertTrue(s.q.cancelFreshSelection(original,ConsentFreshSelectionRoute.PICKER))
        s.q.setRemoteEligible(true)
        val current=requireNotNull(s.beginSelection(ConsentFreshSelectionRoute.EDITOR))
        assertNull(s.acceptSelection(original,ConsentFreshSelectionRoute.PICKER,resumed=true))
        assertFalse(s.q.cancelFreshSelection(original,ConsentFreshSelectionRoute.PICKER))
        assertNotNull(s.acceptSelection(current,ConsentFreshSelectionRoute.EDITOR,resumed=true))
        assertEquals(0,s.opens)
        s.zeroCalls()
    }

    @Test fun ordinarySourcePromptModeLocalResetAndUnexpectedPauseDiscardPendingLaunch() {
        val changes: List<(ConsentPageController)->Unit> = listOf(
            { it.changePrompt("") }, // same-value write is still a real event
            { it.changeMode(ConsentPageMode.CHAT) },
            { it.showHistoricalSelection() },
            { it.clearSource() },
            { it.setRemoteEligible(false) }, // unexpected pause/local entry
            { it.setRemoteEligible(true) }, // early resume must not carry pending launch
            { it.reset() },
            { it.close() }
        )
        for (change in changes) {
            val s=Scenario()
            val old=requireNotNull(s.beginSelection(ConsentFreshSelectionRoute.PICKER))
            change(s.q)
            assertNull(s.acceptSelection(old,ConsentFreshSelectionRoute.PICKER,resumed=true))
            assertFalse(s.q.cancelFreshSelection(old,ConsentFreshSelectionRoute.PICKER))
            assertEquals(0,s.opens)
            s.zeroCalls()
        }
    }

    @Test fun unavailableAuthorityAndCancellationDuringBeginClearOnlyOwnPending() {
        val s=Scenario()
        s.onAuthorityRead={ error("synthetic provider failure") }
        assertNull(s.beginSelection(ConsentFreshSelectionRoute.PICKER))
        s.onAuthorityRead={}
        s.q.setRemoteEligible(true)
        s.onAuthorityRead={ throw CancellationException("synthetic") }
        try {
            s.beginSelection(ConsentFreshSelectionRoute.PICKER)
            fail("Cancellation must escape")
        } catch (_: CancellationException) { /* expected */ }
        s.onAuthorityRead={}
        s.q.setRemoteEligible(true)
        assertNotNull(s.beginSelection(ConsentFreshSelectionRoute.PICKER))
        assertEquals(0,s.opens)
        s.zeroCalls()
    }

    @Test fun identityChangeBetweenBeginActualChecksDoesNotReturnLaunch() {
        val s=Scenario()
        var checks=0
        s.onAuthorityRead={
            checks++
            if (checks==2) {
                s.onAuthorityRead={}
                s.login()
            }
        }
        assertNull(s.beginSelection(ConsentFreshSelectionRoute.PICKER))
        assertEquals(0,s.opens)
        s.q.setRemoteEligible(true)
        val launch=requireNotNull(s.beginSelection(ConsentFreshSelectionRoute.PICKER))
        assertNotNull(s.acceptSelection(launch,ConsentFreshSelectionRoute.PICKER,resumed=true))
        s.zeroCalls()
    }

    @Test fun lateAcceptValidationCannotClearNewerPendingLaunch() {
        val s=Scenario()
        val old=requireNotNull(s.beginSelection(ConsentFreshSelectionRoute.PICKER))
        var replacement: ConsentFreshSelectionHandle?=null
        s.onAuthorityRead={
            s.onAuthorityRead={}
            s.q.setRemoteEligible(true) // actual page changed before old callback completed
            replacement=s.beginSelection(ConsentFreshSelectionRoute.EDITOR)
        }
        assertNull(s.acceptSelection(old,ConsentFreshSelectionRoute.PICKER,resumed=true))
        assertNotNull(s.acceptSelection(requireNotNull(replacement),
            ConsentFreshSelectionRoute.EDITOR,resumed=true))
        assertEquals(0,s.opens)
        s.zeroCalls()
    }

    @Test fun cancellationDuringAcceptDiscardsExactHandleWithoutCloudEligibility() {
        val s=Scenario()
        val launch=requireNotNull(s.beginSelection(ConsentFreshSelectionRoute.PICKER))
        s.onAuthorityRead={ throw CancellationException("synthetic") }
        try {
            s.acceptSelection(launch,ConsentFreshSelectionRoute.PICKER,resumed=true)
            fail("Cancellation must escape")
        } catch (_: CancellationException) { /* expected */ }
        s.onAuthorityRead={}
        assertFalse(s.q.cancelFreshSelection(launch,ConsentFreshSelectionRoute.PICKER))
        assertEquals(ConsentProposalResult.Rejected(ConsentPageBlock.NOT_ELIGIBLE),
            s.q.propose(ConsentPageRequest.TEXT_ONLY))
        s.q.setRemoteEligible(true)
        assertNotNull(s.beginSelection(ConsentFreshSelectionRoute.EDITOR))
        assertEquals(0,s.opens)
        s.zeroCalls()
    }

    @Test fun launchingPickerDuringBegunWorkRetainsUnknownAndLateReplyCannotReplaceSelection() = runBlocking {
        val s=Scenario()
        val execution=s.approve(s.prepareCard())
        val entered=CompletableDeferred<Unit>()
        val release=CompletableDeferred<Unit>()
        s.wire.onCall={ phase,_ ->
            if (phase==RemoteConsentPhase.UPLOAD) {
                entered.complete(Unit)
                withContext(NonCancellable) { release.await() }
            }
        }
        val old=async {
            try { s.q.execute(execution) } catch (_: CancellationException) { ConsentPageOutcome.Ignored }
        }
        entered.await()
        val newSource=try {
            val launch=requireNotNull(s.beginSelection(ConsentFreshSelectionRoute.PICKER))
            val outcome=s.ended()
            assertEquals(ConsentPageEnd.UNKNOWN,outcome.disposition)
            assertTrue(outcome.mayHaveDispatched)
            requireNotNull(s.acceptSelection(launch,ConsentFreshSelectionRoute.PICKER,resumed=true))
        } finally {
            release.complete(Unit)
        }
        try { old.await() } catch (_: CancellationException) { /* old work intentionally stopped */ }
        s.q.changePrompt(prompt)
        val prep=s.q.propose(ConsentPageRequest.EDIT) as ConsentProposalResult.NeedsPreparation
        assertSame(newSource,prep.source)
        assertTrue(s.q.isPreparationCurrent(prep.handle,prep.source))
        assertEquals(1,s.wire.uploadCalls)
        assertEquals(0,s.wire.editCalls)
    }

    @Test fun identityChangeAfterAcceptPublicationStillRejectsExactAcceptedSource() {
        val s=Scenario()
        s.q.changeMode(ConsentPageMode.EDIT)
        val launch=requireNotNull(s.beginSelection(ConsentFreshSelectionRoute.PICKER))
        var checks=0
        s.onAuthorityRead={
            if (++checks==5) {
                s.onAuthorityRead={}
                s.login()
            }
        }
        assertNull(s.acceptSelection(launch,ConsentFreshSelectionRoute.PICKER,resumed=true))
        assertEquals(ConsentProposalResult.Rejected(ConsentPageBlock.NOT_ELIGIBLE),
            s.q.propose(ConsentPageRequest.EDIT))
        s.q.setRemoteEligible(true)
        s.q.changePrompt(prompt)
        assertEquals(ConsentProposalResult.Rejected(ConsentPageBlock.RESELECT_SOURCE),
            s.q.propose(ConsentPageRequest.EDIT))
        s.zeroCalls()
    }

    @Test fun selectionGenerationExhaustionNeverWrapsOrConsumesIntoFreshSource() {
        val s=Scenario(generation=Long.MAX_VALUE-1)
        val launch=requireNotNull(s.beginSelection(ConsentFreshSelectionRoute.PICKER))
        assertNull(s.acceptSelection(launch,ConsentFreshSelectionRoute.PICKER,resumed=true))
        assertNull(s.acceptSelection(launch,ConsentFreshSelectionRoute.PICKER,resumed=true))
        assertEquals(ConsentProposalResult.Rejected(ConsentPageBlock.GENERATION_EXHAUSTED),
            s.q.propose(ConsentPageRequest.TEXT_ONLY))
        assertEquals(0,s.opens)
        s.zeroCalls()
    }

    @Test fun readOnlyPreparationFenceIsTrueBeforeApprovalWithoutPublishedPageAndChecksExactSource() {
        val s=Scenario()
        s.q.changeMode(ConsentPageMode.EDIT)
        val launch=requireNotNull(s.beginSelection(ConsentFreshSelectionRoute.PICKER))
        val source=requireNotNull(s.acceptSelection(launch,ConsentFreshSelectionRoute.PICKER,resumed=true))
        s.q.changePrompt(prompt)
        val prep=s.q.propose(ConsentPageRequest.EDIT) as ConsentProposalResult.NeedsPreparation
        assertSame(source,prep.source)
        assertNull(s.q.current())
        assertTrue(s.q.isPreparationCurrent(prep.handle,source))
        val view=s.q.view()
        assertFalse(s.q.isPreparationCurrent(ConsentPreparationHandle(),source))
        assertFalse(s.q.isPreparationCurrent(prep.handle,ConsentSourceHandle(source.version)))
        assertSame(view,s.q.view())
        val card=(s.q.finishPreparation(prep.handle,jpeg()) as ConsentProposalResult.Confirm).card
        assertFalse(s.q.isPreparationCurrent(prep.handle,source))
        assertNotNull(s.q.previewJpeg(card))
        s.zeroCalls()
    }

    @Test fun readOnlyPreparationFenceRevokedByPageOrAuthOrUserEventWithoutMutatingCurrentView() {
        val p=Scenario()
        val pp=p.beginEdit()
        assertTrue(p.q.isPreparationCurrent(pp.handle,pp.source))
        val priorView=p.q.view()
        p.bouncePage()
        assertFalse(p.q.isPreparationCurrent(pp.handle,pp.source))
        assertSame(priorView,p.q.view()) // pure non-consuming observation
        assertEquals(ConsentProposalResult.Rejected(ConsentPageBlock.STALE),
            p.q.finishPreparation(pp.handle,jpeg()))
        p.zeroCalls()

        val a=Scenario()
        val ap=a.beginEdit()
        assertTrue(a.q.isPreparationCurrent(ap.handle,ap.source))
        val oldView=a.q.view()
        a.login()
        assertFalse(a.q.isPreparationCurrent(ap.handle,ap.source))
        assertSame(oldView,a.q.view())
        a.zeroCalls()

        val input=Scenario()
        val before=input.beginEdit()
        input.q.changePrompt(prompt)
        val newer=input.q.propose(ConsentPageRequest.EDIT) as ConsentProposalResult.NeedsPreparation
        assertFalse(input.q.isPreparationCurrent(before.handle,before.source))
        assertTrue(input.q.isPreparationCurrent(newer.handle,newer.source))
        input.zeroCalls()
    }

}
