package com.example.mpfor200.agent.consent

import com.example.mpfor200.server.AgentEditRequest
import com.example.mpfor200.server.AgentEditResponse
import com.example.mpfor200.server.AiChatAction
import com.example.mpfor200.server.AiChatRequest
import com.example.mpfor200.server.AiChatResponse
import com.example.mpfor200.server.ConsentPreparedBody
import com.example.mpfor200.server.ConsentWireAttempt
import com.example.mpfor200.server.ConsentWirePort
import com.example.mpfor200.server.ConsentWireReply
import com.example.mpfor200.server.UploadResult
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.util.concurrent.atomic.AtomicReference

class RemoteConsentTransportTest {
    private val uploadedUrl="/static/uploads/"+"a".repeat(32)+".jpg"
    private val editedUrl="/static/uploads/"+"b".repeat(32)+".jpg"
    private val origin="https://consent.invalid"
    private val instruction="synthetic edit"
    private val text="synthetic text"

    private fun jpeg()=byteArrayOf(0xff.toByte(),0xd8.toByte(),1,2,0xff.toByte(),0xd9.toByte())

    private inner class FakeWire : ConsentWirePort {
        val moshi=Moshi.Builder().add(KotlinJsonAdapterFactory()).build()
        var uploadCalls=0
        var editCalls=0
        var textCalls=0
        var uploadPrepares=0
        var editPrepares=0
        var textPrepares=0
        var uploadResult:ConsentWireReply<UploadResult> =
            ConsentWireReply.Http(200,UploadResult(uploadedUrl,width=2,height=3,size_bytes=6))
        var editResult:ConsentWireReply<AgentEditResponse> =
            ConsentWireReply.Http(200,AgentEditResponse(action="grade",reply="ok",output_url=editedUrl,
                width=2,height=3,process_id=7))
        var textResult:ConsentWireReply<AiChatResponse> =
            ConsentWireReply.Http(200,AiChatResponse(reply="ok"))
        var capturedEdit:AgentEditRequest?=null
        var capturedText:AiChatRequest?=null
        var afterPrepare:()->Unit={}
        var duringCall:suspend (ConsentWireAttempt)->Unit={}
        var observedHeader:String?=null

        override fun prepareUpload(payload:VerifiedUploadPayload):ConsentPreparedBody.Upload? {
            uploadPrepares++
            return ConsentPreparedBody.Upload.prepare(payload).also { afterPrepare() }
        }
        override fun prepareEdit(request:AgentEditRequest):ConsentPreparedBody.Edit? {
            editPrepares++;capturedEdit=request
            return ConsentPreparedBody.Edit.prepare(moshi,request).also { afterPrepare() }
        }
        override fun prepareText(request:AiChatRequest):ConsentPreparedBody.Text? {
            textPrepares++;capturedText=request
            return ConsentPreparedBody.Text.prepare(moshi,request).also { afterPrepare() }
        }
        private suspend fun admission(attempt:ConsentWireAttempt) {
            assertTrue(attempt.active())
            observedHeader=attempt.header()
            duringCall(attempt)
        }
        override suspend fun upload(prepared:ConsentPreparedBody.Upload,attempt:ConsentWireAttempt):ConsentWireReply<UploadResult> {
            uploadCalls++;admission(attempt);return uploadResult
        }
        override suspend fun edit(prepared:ConsentPreparedBody.Edit,attempt:ConsentWireAttempt):ConsentWireReply<AgentEditResponse> {
            editCalls++;admission(attempt);return editResult
        }
        override suspend fun text(prepared:ConsentPreparedBody.Text,attempt:ConsentWireAttempt):ConsentWireReply<AiChatResponse> {
            textCalls++;admission(attempt);return textResult
        }
    }

    private inner class Scenario {
        val authority=AtomicReference<ConsentAuthSnapshot?>(requireNotNull(ConsentAuthSnapshot.fromAuthority(1,1,"synthetic.token")))
        val page=AtomicReference<ConsentPageSnapshot?>(null)
        val wire=FakeWire()
        val gate=RemoteImageConsentGate(RemoteImageUrlPolicy(origin))
        var offline=false
        val transport=RemoteConsentTransport(gate,ConsentAuthProvider { authority.get() },
            ConsentPageProvider { page.get() },wire) { offline }
        val scope=RemoteConsentScope(1,"session",1,requireNotNull(authority.get()).fingerprint,"source",0,
            selectedImagePresent=true,remoteEligible=true)

        fun localAction(bytes:ByteArray=jpeg(),raw:String=instruction):RemoteConsentAction.LocalImageEdit {
            return RemoteConsentAction.LocalImageEdit(
                LocalUploadSnapshot(scope.sourceVersion,"snapshot",RemoteConsentPayload.digestBytes(bytes),
                    bytes.size.toLong(),"image/jpeg"),
                requireNotNull(RemoteConsentPayload.approvedTextDigest(raw,RemoteConsentPhase.UPLOAD))
            )
        }
        fun textAction(raw:String=text)=RemoteConsentAction.TextOnlySelected(
            requireNotNull(RemoteConsentPayload.approvedTextDigest(raw,RemoteConsentPhase.TEXT_ONLY))
        )
        fun setPage(s:RemoteConsentScope,pending:PendingRemoteConsent,raw:String) {
            page.set(ConsentPageSnapshot(s.sessionId,s.sourceVersion,s.requestGeneration,
                pending.actionId,s.selectedImagePresent,s.remoteEligible,RemoteConsentPayload.digestText(raw)))
        }
        fun approved(action:RemoteConsentAction,phase:RemoteConsentPhase,
            raw:String,s:RemoteConsentScope=scope):Pair<RemoteConsentGrant,RemoteDispatchTicket> {
            val pending=requireNotNull(gate.propose(s,action))
            setPage(s,pending,raw)
            val grant=requireNotNull(gate.approve(pending,s,action))
            return grant to requireNotNull(gate.claim(grant,phase,s,action))
        }
    }

    @Test
    fun oneUserBundleAllowsOneUploadThenOneEditViaSameAcceptedProof() = runBlocking {
        val s=Scenario()
        val action=s.localAction()
        val (grant,ticket)=s.approved(action,RemoteConsentPhase.UPLOAD,instruction)
        val uploaded=s.transport.upload(ticket,jpeg(),instruction)
        assertTrue(uploaded is ConsentTransportResult.Uploaded)
        val proof=(uploaded as ConsentTransportResult.Uploaded).proof
        assertEquals(origin+uploadedUrl,proof.canonicalUrl)
        assertEquals(1,s.wire.uploadCalls)
        assertEquals(0,s.wire.editCalls)
        assertEquals(RemoteConsentState.EDIT_READY,s.gate.status().state)
        val editTicket=requireNotNull(s.gate.claim(grant,RemoteConsentPhase.EDIT,s.scope,action))
        assertSame(proof,editTicket.remoteImage)
        val edited=s.transport.edit(editTicket,instruction)
        assertTrue(edited is ConsentTransportResult.Edited)
        assertEquals(origin+editedUrl,(edited as ConsentTransportResult.Edited).proof.canonicalUrl)
        assertEquals(origin+uploadedUrl,s.wire.capturedEdit?.image_url)
        assertEquals(instruction,s.wire.capturedEdit?.instruction)
        assertEquals("jimeng",s.wire.capturedEdit?.engine)
        assertEquals(1,s.wire.editCalls)
        assertEquals(0,s.wire.textCalls)
        assertEquals("Bearer synthetic.token",s.wire.observedHeader)
        assertEquals(RemoteConsentState.SETTLED_SUCCESS,s.gate.status().state)
        assertSame(ConsentTransportResult.Ignored,s.transport.edit(editTicket,instruction))
        assertEquals(1,s.wire.editCalls)
    }

    @Test
    fun laterEditUsesCurrentInMemoryProofWithNewConsentAndNoNewUpload() = runBlocking {
        val s=Scenario()
        val action=s.localAction()
        val (grant,ticket)=s.approved(action,RemoteConsentPhase.UPLOAD,instruction)
        val uploaded=s.transport.upload(ticket,jpeg(),instruction) as ConsentTransportResult.Uploaded
        val editTicket=requireNotNull(s.gate.claim(grant,RemoteConsentPhase.EDIT,s.scope,action))
        val edited=s.transport.edit(editTicket,instruction) as ConsentTransportResult.Edited
        val nextScope=s.scope.copy(sourceVersion=edited.proof.sourceVersion,requestGeneration=1)
        val nextText="synthetic new color"
        val nextAction=RemoteConsentAction.ExistingRemoteEdit(edited.proof,
            requireNotNull(RemoteConsentPayload.approvedTextDigest(nextText,RemoteConsentPhase.EDIT)))
        val (_,nextTicket)=s.approved(nextAction,RemoteConsentPhase.EDIT,nextText,nextScope)
        assertTrue(s.transport.edit(nextTicket,nextText) is ConsentTransportResult.Edited)
        assertEquals(1,s.wire.uploadCalls)
        assertEquals(2,s.wire.editCalls)
        assertEquals(edited.proof.canonicalUrl,s.wire.capturedEdit?.image_url)
        assertNotSame(uploaded.proof,edited.proof)
    }

    @Test
    fun textOnlyUsesOneTextCallAndNeverExposesAuxiliaryActionsOrLocationFlow() = runBlocking {
        val s=Scenario()
        val (_,ticket)=s.approved(s.textAction(),RemoteConsentPhase.TEXT_ONLY,text)
        s.wire.textResult=ConsentWireReply.Http(200,AiChatResponse(reply="please review",context_summary="discard",
            actions=listOf(AiChatAction(type="app_shortcut")),need_client_tool="get_user_location"))
        val result=s.transport.textOnly(ticket,text) as ConsentTransportResult.Text
        assertEquals("please review",result.reply)
        assertTrue(result.requiresSeparateToolApproval)
        val body=requireNotNull(s.wire.capturedText)
        assertEquals(text,body.message)
        assertEquals("",body.image_url)
        assertNull(body.image_stats)
        assertTrue(body.history.isEmpty())
        assertEquals("",body.context_summary)
        assertNull(body.latitude)
        assertNull(body.longitude)
        assertEquals("",body.location_name)
        assertEquals("",body.local_date)
        assertFalse(body.location_attempted)
        assertEquals("",body.location_error)
        assertEquals(1,s.wire.textCalls)
        assertEquals(0,s.wire.uploadCalls+s.wire.editCalls)
        assertSame(ConsentTransportResult.Ignored,s.transport.textOnly(ticket,text))
        assertFalse(result.toString().contains(result.reply))
    }

    @Test
    fun forgedTicketDoesNotSendOrInvalidateRealClaim() = runBlocking {
        val s=Scenario()
        val (grant,ticket)=s.approved(s.textAction(),RemoteConsentPhase.TEXT_ONLY,text)
        val forged=RemoteDispatchTicket(grant,RemoteConsentPhase.TEXT_ONLY,null)
        assertSame(ConsentTransportResult.Ignored,s.transport.textOnly(forged,text))
        assertEquals(0,s.wire.textCalls)
        assertEquals(RemoteConsentState.CLAIMED,s.gate.status().state)
        assertTrue(s.transport.textOnly(ticket,text) is ConsentTransportResult.Text)
        assertEquals(1,s.wire.textCalls)
    }

    @Test
    fun wrongPhaseDoesNotInvokeOrConsumeTheCorrectTicket() = runBlocking {
        val s=Scenario()
        val (_,ticket)=s.approved(s.localAction(),RemoteConsentPhase.UPLOAD,instruction)
        assertSame(ConsentTransportResult.Ignored,s.transport.textOnly(ticket,text))
        assertEquals(0,s.wire.textCalls)
        assertTrue(s.transport.upload(ticket,jpeg(),instruction) is ConsentTransportResult.Uploaded)
    }

    @Test
    fun tamperedBytesOrRawInstructionAreNotSentAndTerminateTheClaim() = runBlocking {
        for (tamperText in listOf(false,true)) {
            val s=Scenario()
            val (_,ticket)=s.approved(s.localAction(),RemoteConsentPhase.UPLOAD,instruction)
            val bytes=jpeg()
            if (!tamperText) bytes[2]=33
            val result=s.transport.upload(ticket,bytes,if(tamperText) "other instruction" else instruction)
                as ConsentTransportResult.Ended
            assertEquals(RemoteConsentState.NOT_SENT,result.status.state)
            assertFalse(result.status.mayHaveDispatched)
            assertEquals(0,s.wire.uploadCalls)
            assertEquals(0,s.wire.editCalls)
        }
    }

    @Test
    fun currentTextDigestInvalidOrNewSourceOrRemoteIneligibleDoesNotSend() = runBlocking {
        for (which in 0..2) {
            val s=Scenario()
            val (_,ticket)=s.approved(s.textAction(),RemoteConsentPhase.TEXT_ONLY,text)
            val p=requireNotNull(s.page.get())
            s.page.set(when(which) {
                0 -> p.copy(currentTextDigest=null)
                1 -> p.copy(sourceVersion="changed")
                else -> p.copy(remoteEligible=false)
            })
            assertSame(ConsentTransportResult.Ignored,s.transport.textOnly(ticket,text))
            assertEquals(0,s.wire.textCalls)
            assertEquals(0,s.wire.textPrepares)
        }
    }

    @Test
    fun sameOwnerSameTokenReLoginEpochInvalidatesBeforeInvocation() = runBlocking {
        val s=Scenario()
        val (_,ticket)=s.approved(s.textAction(),RemoteConsentPhase.TEXT_ONLY,text)
        s.authority.set(requireNotNull(ConsentAuthSnapshot.fromAuthority(1,2,"synthetic.token")))
        assertSame(ConsentTransportResult.Ignored,s.transport.textOnly(ticket,text))
        assertEquals(0,s.wire.textCalls)
        assertNull(ConsentAuthSnapshot.fromAuthority(0,1,"synthetic"))
        assertNull(ConsentAuthSnapshot.fromAuthority(1,0,"synthetic"))
        assertNull(ConsentAuthSnapshot.fromAuthority(1,1,"synthetic\r\nheader"))
    }

    @Test
    fun absentAuthoritativeSnapshotNeverFallsBackToAnyUiToken() = runBlocking {
        val s=Scenario()
        val (_,ticket)=s.approved(s.textAction(),RemoteConsentPhase.TEXT_ONLY,text)
        s.authority.set(null)
        assertSame(ConsentTransportResult.Ignored,s.transport.textOnly(ticket,text))
        assertEquals(0,s.wire.textPrepares)
        assertEquals(0,s.wire.textCalls)
    }

    @Test
    fun changedAuthorityDuringPreparationDoesNotInvokeWire() = runBlocking {
        val s=Scenario()
        val (_,ticket)=s.approved(s.textAction(),RemoteConsentPhase.TEXT_ONLY,text)
        s.wire.afterPrepare={s.authority.set(requireNotNull(
            ConsentAuthSnapshot.fromAuthority(1,2,"synthetic.token")))}
        assertSame(ConsentTransportResult.Ignored,s.transport.textOnly(ticket,text))
        assertEquals(1,s.wire.textPrepares)
        assertEquals(0,s.wire.textCalls)
    }

    @Test
    fun offlineBeforeBeginIsNotSentNoActualWireCall() = runBlocking {
        val s=Scenario()
        val (_,ticket)=s.approved(s.textAction(),RemoteConsentPhase.TEXT_ONLY,text)
        s.offline=true
        val ended=s.transport.textOnly(ticket,text) as ConsentTransportResult.Ended
        assertEquals(ConsentStopReason.OFFLINE,ended.reason)
        assertEquals(RemoteConsentState.NOT_SENT,ended.status.state)
        assertFalse(ended.status.mayHaveDispatched)
        assertEquals(0,s.wire.textCalls)
    }

    @Test
    fun offlineFlipAfterBeginBlocksFinalAdmissionAndIsUnknownNotNotSent() = runBlocking {
        val s=Scenario()
        val (_,ticket)=s.approved(s.textAction(),RemoteConsentPhase.TEXT_ONLY,text)
        s.wire.duringCall={attempt->
            s.offline=true
            assertFalse(attempt.active())
        }
        s.wire.textResult=ConsentWireReply.Failed
        val result=s.transport.textOnly(ticket,text) as ConsentTransportResult.Ended
        assertEquals(RemoteConsentState.UNKNOWN,result.status.state)
        assertTrue(result.status.mayHaveDispatched)
        assertEquals(1,s.wire.textCalls)
        assertSame(ConsentTransportResult.Ignored,s.transport.textOnly(ticket,text))
    }

    @Test
    fun serverRejectionIsKnownFailureButDoesNotClaimNoDispatchOrRetry() = runBlocking {
        for (code in listOf(400,401,403,404,405,409,413,415,422)) {
            val s=Scenario()
            val (_,ticket)=s.approved(s.textAction(),RemoteConsentPhase.TEXT_ONLY,text)
            s.wire.textResult=ConsentWireReply.Http(code,null)
            val ended=s.transport.textOnly(ticket,text) as ConsentTransportResult.Ended
            assertEquals(RemoteConsentState.KNOWN_FAILURE,ended.status.state)
            assertTrue(ended.status.mayHaveDispatched)
            assertEquals(code,ended.httpStatus)
            assertSame(ConsentTransportResult.Ignored,s.transport.textOnly(ticket,text))
            assertEquals(1,s.wire.textCalls)
        }
    }

    @Test
    fun ambiguousStatusOrWireFailureAfterBeginIsUnknownAndNoRetry() = runBlocking {
        for (response in listOf<ConsentWireReply<AiChatResponse>>(
            ConsentWireReply.Http(302,null),ConsentWireReply.Http(408,null),ConsentWireReply.Http(429,null),
            ConsentWireReply.Http(503,null),ConsentWireReply.Http(204,null),ConsentWireReply.Failed)) {
            val s=Scenario()
            val (_,ticket)=s.approved(s.textAction(),RemoteConsentPhase.TEXT_ONLY,text)
            s.wire.textResult=response
            val ended=s.transport.textOnly(ticket,text) as ConsentTransportResult.Ended
            assertEquals(RemoteConsentState.UNKNOWN,ended.status.state)
            assertTrue(ended.status.mayHaveDispatched)
            assertEquals(1,s.wire.textCalls)
            assertSame(ConsentTransportResult.Ignored,s.transport.textOnly(ticket,text))
        }
    }

    @Test
    fun invalidUploadReceiptNeverStartsEditAndMalformedEditReplyDoesNotRegisterProof() = runBlocking {
        val s=Scenario()
        val action=s.localAction()
        val (grant,ticket)=s.approved(action,RemoteConsentPhase.UPLOAD,instruction)
        s.wire.uploadResult=ConsentWireReply.Http(200,UploadResult(
            "https://foreign.invalid/static/uploads/"+"a".repeat(32)+".jpg",width=2,height=3,size_bytes=6))
        val failed=s.transport.upload(ticket,jpeg(),instruction) as ConsentTransportResult.Ended
        assertEquals(RemoteConsentState.UNKNOWN,failed.status.state)
        assertNull(s.gate.claim(grant,RemoteConsentPhase.EDIT,s.scope,action))
        assertEquals(1,s.wire.uploadCalls)
        assertEquals(0,s.wire.editCalls)

        val good=Scenario()
        val a=good.localAction()
        val (g,u)=good.approved(a,RemoteConsentPhase.UPLOAD,instruction)
        assertTrue(good.transport.upload(u,jpeg(),instruction) is ConsentTransportResult.Uploaded)
        val e=requireNotNull(good.gate.claim(g,RemoteConsentPhase.EDIT,good.scope,a))
        good.wire.editResult=ConsentWireReply.Http(200,AgentEditResponse(output_url=editedUrl))
        val bad=good.transport.edit(e,instruction) as ConsentTransportResult.Ended
        assertEquals(RemoteConsentState.UNKNOWN,bad.status.state)
        assertTrue(bad.status.mayHaveDispatched)
        assertEquals(1,good.wire.editCalls)
    }

    @Test
    fun afterBeginWithIOExceptionNeverClaimsNotSent() = runBlocking {
        val s=Scenario()
        val (_,ticket)=s.approved(s.textAction(),RemoteConsentPhase.TEXT_ONLY,text)
        s.wire.duringCall={throw IOException("synthetic indeterminate")}
        val ended=s.transport.textOnly(ticket,text) as ConsentTransportResult.Ended
        assertEquals(RemoteConsentState.UNKNOWN,ended.status.state)
        assertTrue(ended.status.mayHaveDispatched)
        assertEquals(1,s.wire.textCalls)
    }

    @Test
    fun cancelBeforeAndAfterBeginPropagatesAndKeepsConservativeState() = runBlocking {
        val before=Scenario()
        val (_,t1)=before.approved(before.textAction(),RemoteConsentPhase.TEXT_ONLY,text)
        before.wire.afterPrepare={throw CancellationException("synthetic before begin")}
        try {
            before.transport.textOnly(t1,text)
            fail("Cancellation must escape")
        } catch (_:CancellationException) {}
        assertEquals(RemoteConsentState.NOT_SENT,before.gate.status().state)
        assertEquals(0,before.wire.textCalls)

        val after=Scenario()
        val (_,t2)=after.approved(after.textAction(),RemoteConsentPhase.TEXT_ONLY,text)
        after.wire.duringCall={throw CancellationException("synthetic after begin")}
        try {
            after.transport.textOnly(t2,text)
            fail("Cancellation must escape")
        } catch (_:CancellationException) {}
        assertEquals(RemoteConsentState.UNKNOWN,after.gate.status().state)
        assertTrue(after.gate.status().mayHaveDispatched)
        assertEquals(1,after.wire.textCalls)
    }

    @Test
    fun realCoroutineCancellationRevokesAttemptAdmissionDuringEveryPhase() = runBlocking {
        val upload=Scenario()
        val (_,uploadTicket)=upload.approved(upload.localAction(),RemoteConsentPhase.UPLOAD,instruction)
        upload.wire.duringCall={attempt->
            requireNotNull(currentCoroutineContext()[Job]).cancel()
            assertFalse(attempt.active())
            currentCoroutineContext().ensureActive()
        }
        val uploadJob=launch { upload.transport.upload(uploadTicket,jpeg(),instruction) }
        uploadJob.join()
        assertTrue(uploadJob.isCancelled)
        assertEquals(RemoteConsentState.UNKNOWN,upload.gate.status().state)
        assertEquals(1,upload.wire.uploadCalls)
        assertEquals(0,upload.wire.editCalls)

        val edit=Scenario()
        val action=edit.localAction()
        val (grant,initial)=edit.approved(action,RemoteConsentPhase.UPLOAD,instruction)
        assertTrue(edit.transport.upload(initial,jpeg(),instruction) is ConsentTransportResult.Uploaded)
        val editTicket=requireNotNull(edit.gate.claim(grant,RemoteConsentPhase.EDIT,edit.scope,action))
        edit.wire.duringCall={attempt->
            requireNotNull(currentCoroutineContext()[Job]).cancel()
            assertFalse(attempt.active())
            currentCoroutineContext().ensureActive()
        }
        val editJob=launch { edit.transport.edit(editTicket,instruction) }
        editJob.join()
        assertTrue(editJob.isCancelled)
        assertEquals(RemoteConsentState.UNKNOWN,edit.gate.status().state)
        assertEquals(1,edit.wire.editCalls)

        val reply=Scenario()
        val (_,textTicket)=reply.approved(reply.textAction(),RemoteConsentPhase.TEXT_ONLY,text)
        reply.wire.duringCall={attempt->
            requireNotNull(currentCoroutineContext()[Job]).cancel()
            assertFalse(attempt.active())
            currentCoroutineContext().ensureActive()
        }
        val textJob=launch { reply.transport.textOnly(textTicket,text) }
        textJob.join()
        assertTrue(textJob.isCancelled)
        assertEquals(RemoteConsentState.UNKNOWN,reply.gate.status().state)
        assertTrue(reply.gate.status().mayHaveDispatched)
        assertEquals(1,reply.wire.textCalls)
    }

    @Test
    fun lateResultAfterRevocationIsIgnoredAndCannotMutateNewGrant() = runBlocking {
        val s=Scenario()
        val (_,old)=s.approved(s.textAction(),RemoteConsentPhase.TEXT_ONLY,text)
        val newText="other current text"
        val next=s.textAction(newText)
        var newPending:PendingRemoteConsent?=null
        s.wire.duringCall={attempt->
            assertTrue(attempt.active())
            s.gate.invalidate(s.scope)
            newPending=requireNotNull(s.gate.propose(s.scope,next))
            s.setPage(s.scope,requireNotNull(newPending),newText)
            assertFalse(attempt.active())
        }
        assertSame(ConsentTransportResult.Ignored,s.transport.textOnly(old,text))
        assertEquals(RemoteConsentState.PENDING,s.gate.status().state)
        s.wire.duringCall={}
        val grant=requireNotNull(s.gate.approve(requireNotNull(newPending),s.scope,next))
        val ticket=requireNotNull(s.gate.claim(grant,RemoteConsentPhase.TEXT_ONLY,s.scope,next))
        assertTrue(s.transport.textOnly(ticket,newText) is ConsentTransportResult.Text)
        assertEquals(2,s.wire.textCalls)
    }

    @Test
    fun authorityAndPageSnapshotsAreRedactedAndUiCannotSupplyAuthFields() {
        val s=Scenario()
        val auth=requireNotNull(s.authority.get())
        assertFalse(auth.toString().contains("synthetic.token"))
        assertFalse(auth.toString().contains(auth.fingerprint))
        val p=ConsentPageSnapshot("session","source",0,"action",true,true,"digest")
        assertFalse(p.toString().contains("digest"))
    }
}
