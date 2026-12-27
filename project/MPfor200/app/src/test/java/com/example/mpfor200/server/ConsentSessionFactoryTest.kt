package com.example.mpfor200.server

import com.example.mpfor200.agent.consent.*
import com.example.mpfor200.screens.ai.*
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Test

class ConsentSessionFactoryTest {
    private val base = "https://consent.invalid:8443/backend/"
    private val origin = "https://consent.invalid:8443"
    private val uploaded = "/static/uploads/"+"a".repeat(32)+".jpg"
    private val edited = "/static/uploads/"+"b".repeat(32)+".jpg"
    private val rawText = "synthetic message"
    private val rawEdit = "synthetic edit"
    private val noPage = ConsentPageProvider { null }

    /** No real credentials, Android, device, provider, API, DB or socket in these tests. */
    private inner class FakeWire : ConsentWirePort {
        private val moshi = Moshi.Builder().add(KotlinJsonAdapterFactory()).build()
        var uploadCalls = 0
        var editCalls = 0
        var textCalls = 0
        var lastText: AiChatRequest? = null
        var lastEdit: AgentEditRequest? = null
        var lastBytes: ByteArray? = null
        var lastHeader: String? = null
        var uploadUrl = uploaded
        var editUrl = edited
        var onText: suspend (ConsentWireAttempt) -> ConsentWireReply<AiChatResponse> = {
            ConsentWireReply.Http(200,AiChatResponse(reply="synthetic reply"))
        }
        var onUpload: suspend (ConsentWireAttempt) -> Unit = {}
        override fun prepareUpload(payload: VerifiedUploadPayload): ConsentPreparedBody.Upload? {
            lastBytes = payload.bytesForUpload()
            return ConsentPreparedBody.Upload.prepare(payload)
        }
        override fun prepareEdit(request: AgentEditRequest): ConsentPreparedBody.Edit? {
            lastEdit = request
            return ConsentPreparedBody.Edit.prepare(moshi,request)
        }
        override fun prepareText(request: AiChatRequest): ConsentPreparedBody.Text? {
            lastText = request
            return ConsentPreparedBody.Text.prepare(moshi,request)
        }
        override suspend fun upload(prepared: ConsentPreparedBody.Upload, attempt: ConsentWireAttempt): ConsentWireReply<UploadResult> {
            assertTrue(attempt.active())
            uploadCalls++
            lastHeader = attempt.header()
            onUpload(attempt)
            return ConsentWireReply.Http(200,UploadResult(uploadUrl,width=2,height=3,size_bytes=6))
        }
        override suspend fun edit(prepared: ConsentPreparedBody.Edit, attempt: ConsentWireAttempt): ConsentWireReply<AgentEditResponse> {
            assertTrue(attempt.active())
            editCalls++
            lastHeader = attempt.header()
            return ConsentWireReply.Http(200,AgentEditResponse(action="grade",reply="synthetic edit result",
                output_url=editUrl,width=2,height=3,process_id=7))
        }
        override suspend fun text(prepared: ConsentPreparedBody.Text, attempt: ConsentWireAttempt): ConsentWireReply<AiChatResponse> {
            assertTrue(attempt.active())
            textCalls++
            lastHeader = attempt.header()
            return onText(attempt)
        }
        fun zeroCalls() { assertEquals(0,uploadCalls);assertEquals(0,editCalls);assertEquals(0,textCalls) }
    }

    /** Real in-memory publisher with only synthetic legacy assignment events. */
    private inner class Scenario(authenticated: Boolean = true) {
        val publisher=ConsentAuthEpochPublisher()
        var actual=ConsentLegacyIdentity(0,"",false)
        private val read: ()->ConsentLegacyIdentity = { actual }
        var reads=0
        var binds=0
        var wireOpens=0
        var offline=false
        var onRead: ()->Unit={}
        var onBind: ()->Unit={}
        var onWire: ()->Unit={}
        var failBind=false
        var revokeOnBind=false
        val wire=FakeWire()
        val pageOwner=Any()
        val admission=AgentPageAdmission(pageOwner)
        var noticeReads=0
        var noticeUnavailable=false
        fun actualNotice(): AgentPageNotice? = if (noticeUnavailable) null else publisher.noticeNow().let {
            AgentPageNotice(it,it.sequence,it.terminal)
        }
        val factory=requireNotNull(ConsentSessionFactory.compose(
            base,base.toHttpUrl(),
            ConsentAuthProvider { reads++;onRead();publisher.current(read) },
            { expected ->
                binds++
                val lease=if (failBind) null else publisher.bindInvalidation(expected,read)
                if (revokeOnBind) lease?.revoke()
                onBind()
                lease
            },
            { wireOpens++;onWire();wire },
            { offline },
            { noticeReads++;actualNotice() }
        ))
        val q=ConsentPageController(factory,admission,pageOwner)

        init {
            if (authenticated) login()
            assertTrue(admission.resume(pageOwner,actualNotice()))
        }
        fun bouncePage() {
            assertTrue(admission.pause(pageOwner))
            assertTrue(admission.resume(pageOwner,actualNotice()))
        }

        fun login(owner: Long=7L, token: String="synthetic-token"): ConsentAuthSnapshot {
            val t=publisher.begin(ConsentAuthTransitionKind.LOGIN,read)
            val expected=ConsentLegacyIdentity(owner,token,true)
            val receipt=publisher.observeLegacyMutation(t,read) { actual=expected }
            assertTrue(publisher.finishServer(t,receipt,expected,read))
            assertTrue(admission.observeNotice(pageOwner,actualNotice()))
            // Direct fake sidecar read: constructor call counters must remain independent.
            return requireNotNull(publisher.current(read))
        }
        fun current()=requireNotNull(publisher.current(read))
        fun newPage(): ConsentPageController {
            val owner=Any()
            val active=AgentPageAdmission(owner)
            assertTrue(active.resume(owner,actualNotice()))
            return ConsentPageController(factory,active,owner)
        }
        fun textCard(page: ConsentPageController=q): ConsentPendingCard {
            page.changeMode(ConsentPageMode.CHAT)
            page.showHistoricalSelection()
            page.changePrompt(rawText)
            return (page.propose(ConsentPageRequest.TEXT_ONLY) as ConsentProposalResult.Confirm).card
        }
        fun editCard(page: ConsentPageController=q): ConsentPendingCard {
            page.changeMode(ConsentPageMode.EDIT)
            val handle=requireNotNull(page.beginFreshSelection(ConsentFreshSelectionRoute.PICKER))
            val ticket=requireNotNull(page.pickerTicketFor(handle))
            assertNotNull(page.acceptFreshSelection(handle,ConsentFreshSelectionRoute.PICKER,resumed=true,nonce=ticket.nonce))
            page.changePrompt(rawEdit)
            val prep=page.propose(ConsentPageRequest.EDIT) as ConsentProposalResult.NeedsPreparation
            // Marker-only synthetic fixture for Q, not a genuine image or R decoder.
            return (page.finishPreparation(prep.handle,byteArrayOf(-1,-40,1,2,-1,-39))
                as ConsentProposalResult.Confirm).card
        }
        fun ended(page: ConsentPageController=q) =
            (page.view() as ConsentPageView.Finished).outcome as ConsentPageOutcome.Ended
    }

    @Test fun factoryAndControllerConstructionDoesNotReadAuthorityBindWireOrAcquirePage() {
        val s=Scenario()
        assertEquals(0,s.reads)
        assertEquals(0,s.binds)
        assertEquals(0,s.wireOpens)
        assertEquals(0,s.noticeReads)
        assertSame(ConsentPageView.Idle,s.q.view())
        assertNull(s.q.current())
        s.wire.zeroCalls()
    }

    @Test fun originIsActualRetrofitSchemeHostEffectivePortAndNotItsBasePath() {
        assertEquals(origin,configuredConsentOrigin(base,base.toHttpUrl()))
        val default="https://CONSENT.invalid:443/"
        assertEquals("https://consent.invalid",configuredConsentOrigin(default,default.toHttpUrl()))
        val clear="http://consent.invalid:80/api/"
        assertEquals("http://consent.invalid",configuredConsentOrigin(clear,clear.toHttpUrl()))
        val ip="http://[2001:db8::1]:8080/path/"
        assertEquals("http://[2001:db8::1]:8080",configuredConsentOrigin(ip,ip.toHttpUrl()))
        val policy=RemoteImageUrlPolicy(requireNotNull(configuredConsentOrigin(base,base.toHttpUrl())))
        assertEquals(origin+uploaded,policy.canonicalizeResponseUrl(uploaded))
        assertNull(policy.canonicalizeResponseUrl("https://other.invalid"+uploaded))
        assertNull(policy.canonicalizeResponseUrl("https://consent.invalid"+uploaded))
        assertNull(policy.canonicalizeResponseUrl(origin+"/backend"+uploaded))
        assertNull(policy.canonicalizeResponseUrl(origin+uploaded+"?x=1"))
        assertNull(policy.canonicalizeResponseUrl(origin+uploaded+"#x"))
    }

    @Test fun rejectsConfiguredUserinfoQueryFragmentWhitespaceMismatchOrNonRetrofitBase() {
        for (raw in listOf("https://user@consent.invalid/","https://user:pass@consent.invalid/",
            "https://@consent.invalid/","https://consent.invalid/?","https://consent.invalid/?q=x",
            "https://consent.invalid/#","https://consent.invalid/#x",
            " https://consent.invalid/","https://consent.invalid/ ",
            "https://consent.invalid/not-a-retrofit-directory")) {
            assertNull(raw,configuredConsentOrigin(raw,raw.toHttpUrl()))
        }
        assertNull(configuredConsentOrigin("https://other.invalid/",base.toHttpUrl()))
        assertNull(configuredConsentOrigin("https://consent.invalid:8443/elsewhere/",base.toHttpUrl()))
        assertNull(configuredConsentOrigin("/relative/",base.toHttpUrl()))
        assertNull(configuredConsentOrigin("ftp://consent.invalid/",base.toHttpUrl()))
        var seen=0
        assertNull(ConsentSessionFactory.compose("https://other.invalid/",base.toHttpUrl(),
            ConsentAuthProvider { seen++;null },{ seen++;null },{ error("wire must not open") },{ false },{ seen++;null }))
        assertEquals(0,seen)
    }

    @Test fun actualNoticeProviderFailurePreventsRuntimeOpeningEvenWithVerifiedAuth() {
        val s=Scenario()
        s.q.showHistoricalSelection()
        s.q.changePrompt(rawText)
        s.noticeUnavailable=true
        assertEquals(ConsentProposalResult.Rejected(ConsentPageBlock.PAGE_ADMISSION),s.q.propose(ConsentPageRequest.TEXT_ONLY))
        assertTrue(s.noticeReads > 0)
        assertEquals(0,s.binds)
        assertEquals(0,s.wireOpens)
        s.wire.zeroCalls()
    }

    @Test fun guestProposalFailsWithoutAuthorityLeaseWireOrPageAcquisition() {
        val s=Scenario(authenticated=false)
        s.q.showHistoricalSelection()
        s.q.changePrompt(rawText)
        assertEquals(ConsentProposalResult.Rejected(ConsentPageBlock.UNVERIFIED_AUTH),
            s.q.propose(ConsentPageRequest.TEXT_ONLY))
        assertEquals(0,s.binds)
        assertEquals(0,s.wireOpens)
        assertEquals(0,s.noticeReads)
        s.wire.zeroCalls()
    }

    @Test fun sameFieldsDifferentAuthorityObjectCannotOpenRuntime() {
        val s=Scenario()
        val real=s.current()
        val fabricated=requireNotNull(ConsentAuthSnapshot.fromAuthority(real.ownerId,real.authEpoch,"synthetic-token"))
        assertEquals(real.fingerprint,fabricated.fingerprint)
        assertNotSame(real,fabricated)
        assertNull(s.factory.open(fabricated,noPage))
        assertEquals(0,s.binds)
        assertEquals(0,s.wireOpens)
        s.wire.zeroCalls()
    }

    @Test fun staleSameTokenReloginCannotReuseOldAuthorityOrOldLease() {
        val s=Scenario()
        val old=s.current()
        val runtime=requireNotNull(s.factory.open(old,noPage))
        val replacement=s.login()
        assertNotSame(old,replacement)
        assertTrue(runtime.lease.isRevoked())
        assertNull(s.factory.open(old,noPage))
        assertEquals(1,s.wireOpens)
        val fresh=requireNotNull(s.factory.open(replacement,noPage))
        assertNotSame(runtime.gate,fresh.gate)
        assertFalse(fresh.lease.isRevoked())
        s.wire.zeroCalls()
    }

    @Test fun nullOrAlreadyRevokedLeaseDoesNotConstructWire() {
        val s=Scenario()
        val expected=s.current()
        s.failBind=true
        assertNull(s.factory.open(expected,noPage))
        s.failBind=false
        s.revokeOnBind=true
        assertNull(s.factory.open(expected,noPage))
        assertEquals(2,s.binds)
        assertEquals(0,s.wireOpens)
        s.wire.zeroCalls()
    }

    @Test fun identityTransitionDuringBindCannotOpenWithReturnedOldLease() {
        val s=Scenario()
        val expected=s.current()
        s.onBind={ s.login() }
        assertNull(s.factory.open(expected,noPage))
        assertEquals(1,s.binds)
        assertEquals(0,s.wireOpens)
        assertNotSame(expected,s.current())
        s.wire.zeroCalls()
    }

    @Test fun identityTransitionDuringWireConstructionCannotReturnRuntime() {
        val s=Scenario()
        val expected=s.current()
        s.onWire={ s.login() }
        assertNull(s.factory.open(expected,noPage))
        assertEquals(1,s.wireOpens)
        assertNotSame(expected,s.current())
        s.wire.zeroCalls()
    }

    @Test fun identityTransitionAtLastAuthorityRecheckCannotReturnRuntime() {
        val s=Scenario()
        val expected=s.current()
        // After wire has been obtained, the first recheck still sees the current ref.
        // The next one invalidates it before runtime is returned.
        var readsAfterWire=0
        s.onRead={
            if (s.wireOpens==1 && ++readsAfterWire==2) s.login()
        }
        assertNull(s.factory.open(expected,noPage))
        assertNotSame(expected,s.current())
        s.wire.zeroCalls()
    }

    @Test fun unexpectedProviderFailuresAreSafeAndCancellationEscapes() {
        val s=Scenario()
        val expected=s.current()
        s.onRead={ error("synthetic private provider") }
        assertNull(s.factory.currentAuthority())
        assertNull(s.factory.open(expected,noPage))
        assertEquals(0,s.wireOpens)
        s.onRead={}
        s.onBind={ error("synthetic private lease") }
        assertNull(s.factory.open(expected,noPage))
        assertEquals(0,s.wireOpens)
        s.onBind={}
        s.onWire={ error("synthetic private wire") }
        assertNull(s.factory.open(expected,noPage))
        s.onWire={ throw CancellationException("synthetic") }
        try {
            s.factory.open(expected,noPage)
            fail("Cancellation must escape")
        } catch (_: CancellationException) {
            s.wire.zeroCalls()
        }
    }

    @Test fun eachAcceptedRuntimeHasDistinctGateAndTransportEvenForSameAuthority() {
        val s=Scenario()
        val expected=s.current()
        val a=requireNotNull(s.factory.open(expected,noPage))
        val b=requireNotNull(s.factory.open(expected,noPage))
        assertSame(expected,a.authority)
        assertSame(expected,b.authority)
        assertSame(a.lease,b.lease) // the single one-way signal belongs to the actual auth epoch
        assertNotSame(a.gate,b.gate)
        assertNotSame(a.transport,b.transport)
        a.gate.invalidate()
        assertEquals(RemoteConsentState.IDLE,b.gate.status().state)
        assertEquals(2,s.wireOpens)
        s.wire.zeroCalls()
    }

    @Test fun capturedTransportProviderRejectsEqualNewRefOrRevokedLeaseDespiteStablePage() = runBlocking {
        for (replaceWithoutSignal in listOf(true,false)) {
            // Adversarial synthetic authority seam: one invariant fails while the page
            // deliberately remains stable, proving this factory's own transport fence.
            val expected=requireNotNull(ConsentAuthSnapshot.fromAuthority(7,1,"synthetic-only"))
            var actual=expected
            val lease=ConsentAuthInvalidationLease()
            val wire=FakeWire()
            var page: ConsentPageSnapshot?=null
            val factory=requireNotNull(ConsentSessionFactory.compose(base,base.toHttpUrl(),
                ConsentAuthProvider { actual },{ lease },{ wire },{ false },{ AgentPageNotice(expected,1L) }))
            val runtime=requireNotNull(factory.open(expected,ConsentPageProvider { page }))
            val scope=RemoteConsentScope(expected.ownerId,"session_test",expected.authEpoch,expected.fingerprint,
                "source_test",1,true,true)
            val digest=requireNotNull(RemoteConsentPayload.approvedTextDigest(rawText,RemoteConsentPhase.TEXT_ONLY))
            val action=RemoteConsentAction.TextOnlySelected(digest)
            val pending=requireNotNull(runtime.gate.propose(scope,action))
            val grant=requireNotNull(runtime.gate.approve(pending,scope,action))
            val ticket=requireNotNull(runtime.gate.claim(grant,RemoteConsentPhase.TEXT_ONLY,scope,action))
            page=ConsentPageSnapshot(scope.sessionId,scope.sourceVersion,scope.requestGeneration,
                pending.actionId,true,true,digest)
            if (replaceWithoutSignal) {
                actual=requireNotNull(ConsentAuthSnapshot.fromAuthority(7,1,"synthetic-only"))
                assertNotSame(expected,actual)
                assertFalse(lease.isRevoked())
            } else lease.revoke()
            assertSame(ConsentTransportResult.Ignored,runtime.transport.textOnly(ticket,rawText))
            wire.zeroCalls()
        }
    }

    @Test fun approvedTextOnlyUsesExactCapturedHeaderAndOneFakeCall() = runBlocking {
        val s=Scenario()
        val card=s.textCard()
        assertNull(s.q.current())
        s.wire.zeroCalls()
        val execution=requireNotNull(s.q.approve(card))
        assertNotNull(s.q.current())
        val result=s.q.execute(execution) as ConsentPageOutcome.Text
        assertEquals("synthetic reply",result.reply)
        assertEquals(1,s.wire.textCalls)
        assertEquals(0,s.wire.uploadCalls)
        assertEquals(0,s.wire.editCalls)
        assertEquals("Bearer synthetic-token",s.wire.lastHeader)
        assertEquals(AiChatRequest(message=rawText),s.wire.lastText)
        assertSame(ConsentPageOutcome.Ignored,s.q.execute(execution))
        assertEquals(1,s.wire.textCalls)
    }

    @Test fun acceptedLocalBundleUsesConfiguredOriginAndExactPreparedBytesWithoutRDependency() = runBlocking {
        val s=Scenario()
        val card=s.editCard()
        val preview=requireNotNull(s.q.previewJpeg(card))
        s.wire.zeroCalls()
        val result=s.q.execute(requireNotNull(s.q.approve(card))) as ConsentPageOutcome.Edited
        assertArrayEquals(preview,s.wire.lastBytes)
        assertEquals(origin+uploaded,s.wire.lastEdit?.image_url)
        assertEquals(rawEdit,s.wire.lastEdit?.instruction)
        assertEquals(origin+edited,result.canonicalUrl)
        assertEquals(1,s.wire.uploadCalls)
        assertEquals(1,s.wire.editCalls)
        assertEquals(0,s.wire.textCalls)
    }

    @Test fun unknownResponseOriginCannotGrantAnEditOrAddNewTrust() = runBlocking {
        val s=Scenario()
        s.wire.uploadUrl="https://other.invalid"+uploaded
        val card=s.editCard()
        val result=s.q.execute(requireNotNull(s.q.approve(card))) as ConsentPageOutcome.Ended
        assertEquals(ConsentPageEnd.UNKNOWN,result.disposition)
        assertTrue(result.mayHaveDispatched)
        assertEquals(1,s.wire.uploadCalls)
        assertEquals(0,s.wire.editCalls)
        assertEquals(0,s.wire.textCalls)
    }

    @Test fun dynamicOfflineChangeAfterApprovalRejectsBeforeAnyCall() = runBlocking {
        val s=Scenario()
        val execution=requireNotNull(s.q.approve(s.textCard()))
        s.offline=true
        val result=s.q.execute(execution) as ConsentPageOutcome.Ended
        assertEquals(ConsentPageEnd.NOT_SENT,result.disposition)
        assertFalse(result.mayHaveDispatched)
        s.wire.zeroCalls()
        s.offline=false
        assertSame(ConsentPageOutcome.Ignored,s.q.execute(execution))
        s.wire.zeroCalls()
    }

    @Test fun offlineChangeDuringBegunFakeCallIsUnknownAndCannotReplay() = runBlocking {
        val s=Scenario()
        val execution=requireNotNull(s.q.approve(s.textCard()))
        s.wire.onText={ attempt ->
            s.offline=true
            assertFalse(attempt.active())
            ConsentWireReply.Failed
        }
        val result=s.q.execute(execution) as ConsentPageOutcome.Ended
        assertEquals(ConsentPageEnd.UNKNOWN,result.disposition)
        assertTrue(result.mayHaveDispatched)
        assertEquals(1,s.wire.textCalls)
        s.offline=false
        assertSame(ConsentPageOutcome.Ignored,s.q.execute(execution))
        assertEquals(1,s.wire.textCalls)
    }

    @Test fun cancelCardAndForegroundAbaInvalidateWithoutCallOrAutoApproval() = runBlocking {
        val s=Scenario()
        val canceled=s.q.cancelCard(s.textCard()) as ConsentPageOutcome.Ended
        assertEquals(ConsentPageEnd.NOT_SENT,canceled.disposition)
        s.wire.zeroCalls()
        val card=s.textCard()
        val handle=requireNotNull(s.q.approve(card))
        s.bouncePage()
        val result=s.q.execute(handle) as ConsentPageOutcome.Ended
        assertEquals(ConsentPageEnd.NOT_SENT,result.disposition)
        assertFalse(result.mayHaveDispatched)
        assertNull(s.q.current())
        s.wire.zeroCalls()
    }

    @Test fun staleAuthAfterApprovalDoesNotInvokeFakeWire() = runBlocking {
        val s=Scenario()
        val handle=requireNotNull(s.q.approve(s.textCard()))
        s.login()
        val ended=s.q.execute(handle) as ConsentPageOutcome.Ended
        assertEquals(ConsentPageEnd.NOT_SENT,ended.disposition)
        assertFalse(ended.mayHaveDispatched)
        assertNull(s.q.current())
        s.wire.zeroCalls()
    }

    @Test fun pausedPageBeforeProposalPreventsRuntimeWireConstruction() {
        val s=Scenario()
        assertTrue(s.admission.pause(s.pageOwner))
        s.q.showHistoricalSelection()
        s.q.changePrompt(rawText)
        assertEquals(ConsentProposalResult.Rejected(ConsentPageBlock.PAGE_ADMISSION),
            s.q.propose(ConsentPageRequest.TEXT_ONLY))
        assertEquals(0,s.wireOpens)
        s.wire.zeroCalls()
    }

    @Test fun acceptedRemoteProofDoesNotCrossControllersEvenWithSameAuthorityAndPrivateWire() = runBlocking {
        val s=Scenario()
        val first=s.q.execute(requireNotNull(s.q.approve(s.editCard())))
        assertTrue(first is ConsentPageOutcome.Edited)
        val second=s.newPage()
        second.changeMode(ConsentPageMode.EDIT)
        second.showHistoricalSelection()
        second.changePrompt(rawEdit)
        assertEquals(ConsentProposalResult.Rejected(ConsentPageBlock.RESELECT_SOURCE),
            second.propose(ConsentPageRequest.EDIT))
        assertEquals(1,s.wire.uploadCalls)
        assertEquals(1,s.wire.editCalls)
        assertEquals(0,s.wire.textCalls)
    }

    @Test fun lateReplyOnRevokedOldRuntimeDoesNotPoisonNewAuthorityPage() = runBlocking {
        val s=Scenario()
        val oldHandle=requireNotNull(s.q.approve(s.textCard()))
        val entered=CompletableDeferred<Unit>()
        val release=CompletableDeferred<Unit>()
        s.wire.onText={ attempt ->
            if (s.wire.textCalls==1) {
                entered.complete(Unit)
                // Synthetic late response even if old page closes its network coroutine.
                withContext(NonCancellable) { release.await() }
                assertFalse(attempt.active())
            }
            ConsentWireReply.Http(200,AiChatResponse(reply="synthetic reply"))
        }
        val oldCall=async {
            try { s.q.execute(oldHandle) } catch (_: CancellationException) { ConsentPageOutcome.Ignored }
        }
        entered.await()
        val stalePage=s.newPage()
        lateinit var newPage: ConsentPageController
        val fresh=try {
            s.login(8L,"synthetic-new")
            s.q.close()
            val oldEnded=s.ended()
            assertEquals(ConsentPageEnd.UNKNOWN,oldEnded.disposition)
            assertTrue(oldEnded.mayHaveDispatched)
            // The page created before login has only observed the old actual notice.
            // It must not silently acquire admission for the new identity.
            stalePage.changeMode(ConsentPageMode.CHAT)
            stalePage.showHistoricalSelection()
            stalePage.changePrompt(rawText)
            val opensBefore=s.wireOpens
            assertEquals(ConsentProposalResult.Rejected(ConsentPageBlock.PAGE_ADMISSION),
                stalePage.propose(ConsentPageRequest.TEXT_ONLY))
            assertEquals(opensBefore,s.wireOpens)
            assertEquals(1,s.wire.textCalls)
            assertNull(stalePage.current())
            // A real new foreground-page event observes the current notice.
            newPage=s.newPage()
            val freshHandle=requireNotNull(newPage.approve(s.textCard(newPage)))
            newPage.execute(freshHandle).also {
                assertTrue(it is ConsentPageOutcome.Text)
                assertEquals("Bearer synthetic-new",s.wire.lastHeader)
            }
        } finally {
            release.complete(Unit)
        }
        try { oldCall.await() } catch (_: CancellationException) { /* old job was cancelled */ }
        assertSame(fresh,(newPage.view() as ConsentPageView.Finished).outcome)
        assertEquals(2,s.wire.textCalls)
        assertEquals(0,s.wire.uploadCalls)
        assertEquals(0,s.wire.editCalls)
    }
}
