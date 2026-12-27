package com.example.mpfor200.agent.consent

import com.example.mpfor200.server.AiChatRequest
import org.junit.Assert.*
import org.junit.Test

class RemoteConsentPayloadTest {
    private val origin = "https://api.example.test"
    private val uploadPath = "/static/uploads/" + "c".repeat(32) + ".jpg"
    private val editPath = "/static/uploads/" + "d".repeat(32) + ".jpg"
    private val scope = RemoteConsentScope(3,"session_payload",1,"33".repeat(32),"source_payload",9,
        selectedImagePresent=true,remoteEligible=true)
    // Synthetic format markers only. No real image, decoder, MediaStore or network.
    private val bytes = byteArrayOf(-1,-40,7,8,9,-1,-39)
    private val snapshot = LocalUploadSnapshot(scope.sourceVersion,"snapshot_payload",
        RemoteConsentPayload.digestBytes(bytes),bytes.size.toLong(),"image/jpeg")
    private val instruction = "synthetic edit instruction"
    private val bundle = RemoteConsentAction.LocalImageEdit(snapshot,knownDigest(instruction))

    private fun knownDigest(text: String) = requireNotNull(RemoteConsentPayload.digestText(text))
    private fun gate() = RemoteImageConsentGate(RemoteImageUrlPolicy(origin))
    private fun approve(g: RemoteImageConsentGate, action: RemoteConsentAction = bundle): RemoteConsentGrant =
        requireNotNull(g.approve(requireNotNull(g.propose(scope,action)),scope,action))

    @Test fun uploadUsesByteForByteApprovedSnapshotNotAMutableSource() {
        val g=gate()
        val grant=approve(g)
        val ticket=requireNotNull(g.claim(grant,RemoteConsentPhase.UPLOAD,scope,bundle))
        val callerBytes=bytes.clone()
        val payload=requireNotNull(RemoteConsentPayload.upload(ticket,callerBytes,instruction))
        assertEquals(snapshot.sha256,payload.sha256)
        assertEquals("image/jpeg",payload.mimeType)
        callerBytes[2]=42
        assertArrayEquals(bytes,payload.bytesForUpload())
        val first=payload.bytesForUpload()
        first[2]=55
        assertArrayEquals(bytes,payload.bytesForUpload())
        assertNull(RemoteConsentPayload.upload(ticket,callerBytes,instruction))
        assertNull(RemoteConsentPayload.upload(ticket,bytes.copyOf(bytes.size-1),instruction))
        assertFalse(payload.toString().contains(snapshot.sha256))
    }

    @Test fun evenMatchingDigestDoesNotTurnAnUnmarkedFileIntoAnApprovedJpeg() {
        val invalid=byteArrayOf(1,2,3,4)
        val action=bundle.copy(snapshot=snapshot.copy(sha256=RemoteConsentPayload.digestBytes(invalid),byteCount=4))
        val g=gate()
        val ticket=requireNotNull(g.claim(approve(g,action),RemoteConsentPhase.UPLOAD,scope,action))
        assertNull(RemoteConsentPayload.upload(ticket,invalid,instruction))
        assertFalse(g.status().mayHaveDispatched)
    }

    @Test fun editRequestOnlyUsesTheExactTrustedReceiptAndApprovedInstruction() {
        val g=gate()
        val grant=approve(g)
        val upload=requireNotNull(g.claim(grant,RemoteConsentPhase.UPLOAD,scope,bundle))
        assertTrue(g.beginDispatch(upload,scope,bundle))
        val receipt=(g.settleUpload(upload,scope,bundle,uploadPath) as RemoteConsentSettlement.EditReady).proof
        val edit=requireNotNull(g.claim(grant,RemoteConsentPhase.EDIT,scope,bundle))
        val body=requireNotNull(RemoteConsentPayload.editRequest(edit,instruction))
        assertEquals(receipt.canonicalUrl,body.image_url)
        assertEquals(instruction,body.instruction)
        assertEquals("jimeng",body.engine)
        assertEquals("auto",body.model)
        assertNull(RemoteConsentPayload.editRequest(edit,"$instruction "))
        assertNull(RemoteConsentPayload.editRequest(edit,"different"))
        assertNull(RemoteConsentPayload.editRequest(upload,instruction))
        // A manufactured ticket is not usable at the gate and cannot replace the trusted source.
        val forged=TrustedRemoteImage(receipt.identity,receipt.sourceVersion,receipt.receiptId,"another_action",
            receipt.issuedBy,origin+editPath,knownDigest(origin+editPath),receipt.uploadedSnapshotDigest)
        val forgedTicket=RemoteDispatchTicket(grant,RemoteConsentPhase.EDIT,forged)
        assertNull(RemoteConsentPayload.editRequest(forgedTicket,instruction))
        assertFalse(g.beginDispatch(forgedTicket,scope,bundle))
    }

    @Test fun textOnlyBuilderExplicitlyOmitsImageStatsHistorySummaryLocationAndDate() {
        val message="synthetic text https://example.test/typed-link"
        val action=RemoteConsentAction.TextOnlySelected(knownDigest(message))
        val g=gate()
        val grant=approve(g,action)
        val ticket=requireNotNull(g.claim(grant,RemoteConsentPhase.TEXT_ONLY,scope,action))
        val body=requireNotNull(RemoteConsentPayload.textRequest(ticket,message))
        assertEquals(message,body.message)
        assertEquals("",body.image_url)
        assertNull(body.image_stats)
        assertTrue(body.history.isEmpty())
        assertEquals("",body.context_summary)
        assertNull(body.latitude); assertNull(body.longitude)
        assertEquals("",body.location_name)
        assertEquals("",body.local_date)
        assertFalse(body.location_attempted)
        assertEquals("",body.location_error)
        assertNull(ticket.remoteImage)
        assertNull(RemoteConsentPayload.textRequest(ticket,"different"))
        assertNull(RemoteConsentPayload.upload(ticket,bytes,instruction))
        assertNull(RemoteConsentPayload.editRequest(ticket,message))
    }

    @Test fun blankNulAndOversizeTextIsRejectedRatherThanSilentlyRewritten() {
        listOf(" ","hello\u0000world","a".repeat(8001)).forEach { raw ->
            val action=RemoteConsentAction.TextOnlySelected(knownDigest(raw))
            val g=gate()
            val grant=approve(g,action)
            val ticket=requireNotNull(g.claim(grant,RemoteConsentPhase.TEXT_ONLY,scope,action))
            assertNull(RemoteConsentPayload.textRequest(ticket,raw))
            assertFalse(g.status().mayHaveDispatched)
        }
    }

    @Test fun fakeActualPhasePortsDispatchOnlyAnExactPayloadAndWinTheGateOnce() {
        val g=gate()
        val grant=approve(g)
        val upload=requireNotNull(g.claim(grant,RemoteConsentPhase.UPLOAD,scope,bundle))
        var uploads=0
        var edits=0
        fun fakeUpload(ticket: RemoteDispatchTicket, source: ByteArray): RemoteConsentSettlement? {
            val payload=RemoteConsentPayload.upload(ticket,source,instruction) ?: return null
            if (!g.beginDispatch(ticket,scope,bundle)) return null
            assertArrayEquals(bytes,payload.bytesForUpload())
            uploads++
            return g.settleUpload(ticket,scope,bundle,uploadPath)
        }
        fun fakeEdit(ticket: RemoteDispatchTicket, typed: String): RemoteConsentSettlement? {
            val body=RemoteConsentPayload.editRequest(ticket,typed) ?: return null
            if (!g.beginDispatch(ticket,scope,bundle)) return null
            assertEquals(origin+uploadPath,body.image_url)
            assertEquals(instruction,body.instruction)
            edits++
            return g.settleEdit(ticket,scope,bundle,editPath)
        }
        assertNull(fakeUpload(upload,bytes.clone().also { it[2]=55 }))
        assertEquals(0,uploads)
        assertTrue(fakeUpload(upload,bytes) is RemoteConsentSettlement.EditReady)
        assertEquals(1,uploads)
        assertEquals(0,edits)
        assertNull(fakeUpload(upload,bytes))
        val edit=requireNotNull(g.claim(grant,RemoteConsentPhase.EDIT,scope,bundle))
        assertNull(fakeEdit(edit,"changed"))
        assertEquals(0,edits)
        assertTrue(fakeEdit(edit,instruction) is RemoteConsentSettlement.ImageSucceeded)
        assertNull(fakeEdit(edit,instruction))
        assertEquals(1,uploads)
        assertEquals(1,edits)
    }

    @Test fun fakeSelectedTextPortOneMessageAndNoImageOrAuxiliaryRequest() {
        val g=gate()
        val message="local test message selected photo"
        val action=RemoteConsentAction.TextOnlySelected(knownDigest(message))
        val grant=approve(g,action)
        val ticket=requireNotNull(g.claim(grant,RemoteConsentPhase.TEXT_ONLY,scope,action))
        val sent=mutableListOf<AiChatRequest>()
        fun fakeText(typed: String) {
            val request=RemoteConsentPayload.textRequest(ticket,typed) ?: return
            if (!g.beginDispatch(ticket,scope,action)) return
            sent+=request
            g.settleText(ticket,scope,action)
        }
        fakeText("changed")
        fakeText(message)
        fakeText(message)
        assertEquals(1,sent.size)
        assertEquals(AiChatRequest(message=message),sent.single())
        assertNull(RemoteConsentPayload.upload(ticket,bytes,instruction))
        assertNull(RemoteConsentPayload.editRequest(ticket,message))
        assertNull(g.trustedImageFor(scope))
    }

    @Test fun exactUtf8DigestRejectsMalformedSurrogatesAndPreservesSupplementaryCharacters() {
        val malformed = listOf("x\uD800","x\uDC00","x\uD800y",
            "x\uDC00\uD800","x\uD83D\uDE00\uD800","\uD800\uD800")
        malformed.forEach { assertNull(RemoteConsentPayload.digestText(it)) }
        assertEquals(RemoteConsentPayload.digestBytes(byteArrayOf(120,63)),knownDigest("x?"))
        // Explicit UTF-8 bytes for x and U+1F600; no normalization or replacement.
        val valid = "x\uD83D\uDE00"
        assertEquals(RemoteConsentPayload.digestBytes(byteArrayOf(120,-16,-97,-104,-128)),knownDigest(valid))
        assertNotEquals(knownDigest(valid),knownDigest("x?"))
        assertNotEquals(knownDigest("\u00e9"),knownDigest("e\u0301"))
    }

    @Test fun invalidUnicodeCannotPrepareSelectedTextConsentOrMatchAnApprovedTextPayload() {
        val g=gate()
        val malformed = listOf("x\uD800","x\uDC00")
        // Preparation callers must return before proposal if the exact digest does not exist.
        malformed.forEach { raw ->
            val candidate = RemoteConsentPayload.digestText(raw)?.let { RemoteConsentAction.TextOnlySelected(it) }
            assertNull(candidate)
            assertNull(candidate?.let { g.propose(scope,it) })
        }
        assertEquals(RemoteConsentState.IDLE,g.status().state)
        val approvedText="x?"
        val action=RemoteConsentAction.TextOnlySelected(knownDigest(approvedText))
        val ticket=requireNotNull(g.claim(approve(g,action),RemoteConsentPhase.TEXT_ONLY,scope,action))
        var sends=0
        fun fakeSend(raw: String) {
            val request=RemoteConsentPayload.textRequest(ticket,raw) ?: return
            if (g.beginDispatch(ticket,scope,action)) {
                assertEquals(approvedText,request.message)
                sends++
                g.settleText(ticket,scope,action)
            }
        }
        malformed.forEach(::fakeSend)
        assertEquals(0,sends)
        assertFalse(g.status().mayHaveDispatched)
        assertEquals(RemoteConsentState.CLAIMED,g.status().state)
        fakeSend(approvedText)
        assertEquals(1,sends)
    }

    @Test fun bothEditPortsRejectMalformedInstructionBeforeTransportAndAcceptExactValidUnicode() {
        val approvedText="x?"
        val action=bundle.copy(instructionDigest=knownDigest(approvedText))
        val g=gate()
        val grant=approve(g,action)
        val upload=requireNotNull(g.claim(grant,RemoteConsentPhase.UPLOAD,scope,action))
        assertTrue(g.beginDispatch(upload,scope,action))
        val proof=(g.settleUpload(upload,scope,action,uploadPath) as RemoteConsentSettlement.EditReady).proof
        val edit=requireNotNull(g.claim(grant,RemoteConsentPhase.EDIT,scope,action))
        var localEditSends=0
        for (raw in listOf("x\uDC00","x\uD800","x\uD800\uD800")) {
            assertNull(RemoteConsentPayload.digestText(raw))
            val body=RemoteConsentPayload.editRequest(edit,raw) ?: continue
            if (g.beginDispatch(edit,scope,action)) {
                localEditSends++
                g.settleEdit(edit,scope,action,editPath)
            }
        }
        assertEquals(0,localEditSends)
        // Upload has already occurred; refusal before edit does not pretend nothing was sent.
        assertTrue(g.status().mayHaveDispatched)
        val stopped=g.settleFailure(edit,scope,action,RemoteFailureKind.NOT_SENT) as RemoteConsentSettlement.Terminal
        assertEquals(RemoteConsentState.NOT_SENT,stopped.status.state)
        assertTrue(stopped.status.mayHaveDispatched)
        assertFalse(g.beginDispatch(edit,scope,action))

        // A fresh explicit edit of the already trusted same-session source is independent.
        val nextScope=scope.copy(requestGeneration=scope.requestGeneration+1)
        val nextText="x\uD83D\uDE00?"
        val nextAction=RemoteConsentAction.ExistingRemoteEdit(proof,knownDigest(nextText))
        val nextPending=requireNotNull(g.propose(nextScope,nextAction))
        val nextGrant=requireNotNull(g.approve(nextPending,nextScope,nextAction))
        val nextEdit=requireNotNull(g.claim(nextGrant,RemoteConsentPhase.EDIT,nextScope,nextAction))
        var existingEditSends=0
        fun fakeEdit(raw: String) {
            val body=RemoteConsentPayload.editRequest(nextEdit,raw) ?: return
            if (g.beginDispatch(nextEdit,nextScope,nextAction)) {
                assertEquals(nextText,body.instruction)
                existingEditSends++
                g.settleEdit(nextEdit,nextScope,nextAction,editPath)
            }
        }
        fakeEdit("x\uD83D\uDE00\uD800")
        fakeEdit("x\uD83D\uDE00\uDC00")
        assertEquals(0,existingEditSends)
        assertFalse(g.status().mayHaveDispatched)
        fakeEdit(nextText)
        assertEquals(1,existingEditSends)
        assertEquals(RemoteConsentState.SETTLED_SUCCESS,g.status().state)
    }

    @Test fun preparationUsesPhaseSpecificUnicodeLimitsAndDoesNotNormalize() {
        val emoji="\uD83D\uDE00"
        val exactlyEdit=emoji.repeat(1000)
        val exactlyText=emoji.repeat(4000)
        for (phase in listOf(RemoteConsentPhase.UPLOAD,RemoteConsentPhase.EDIT)) {
            assertEquals(knownDigest(exactlyEdit),RemoteConsentPayload.approvedTextDigest(exactlyEdit,phase))
            assertEquals(knownDigest("a".repeat(1000)),RemoteConsentPayload.approvedTextDigest("a".repeat(1000),phase))
            assertNull(RemoteConsentPayload.approvedTextDigest(exactlyEdit+"a",phase))
            assertNull(RemoteConsentPayload.approvedTextDigest("a".repeat(1001),phase))
            assertNotEquals(RemoteConsentPayload.approvedTextDigest("\u00e9",phase),
                RemoteConsentPayload.approvedTextDigest("e\u0301",phase))
        }
        assertEquals(knownDigest(exactlyText),RemoteConsentPayload.approvedTextDigest(exactlyText,RemoteConsentPhase.TEXT_ONLY))
        assertNull(RemoteConsentPayload.approvedTextDigest(exactlyText+"a",RemoteConsentPhase.TEXT_ONLY))
        assertNotNull(RemoteConsentPayload.approvedTextDigest("a".repeat(1001),RemoteConsentPhase.TEXT_ONLY))
        for (phase in RemoteConsentPhase.entries) {
            listOf(""," ","\u0000x","x\uD800","x\uDC00").forEach { raw ->
                assertNull(RemoteConsentPayload.approvedTextDigest(raw,phase))
            }
        }
    }

    @Test fun uploadRequiresCurrentExactInstructionBeforeReturningApprovedBytes() {
        val g=gate()
        val ticket=requireNotNull(g.claim(approve(g),RemoteConsentPhase.UPLOAD,scope,bundle))
        var sends=0
        fun prepareThenSend(raw: String) {
            val prepared=RemoteConsentPayload.upload(ticket,bytes,raw) ?: return
            if (g.beginDispatch(ticket,scope,bundle)) {
                assertArrayEquals(bytes,prepared.bytesForUpload())
                sends++
            }
        }
        listOf(""," ",instruction+" ","x\uD800","x\uDC00","a".repeat(1001)).forEach { changed ->
            assertFalse(RemoteConsentPayload.matchesApprovedText(ticket,changed))
            prepareThenSend(changed)
        }
        assertEquals(0,sends)
        assertFalse(g.status().mayHaveDispatched)
        assertTrue(RemoteConsentPayload.matchesApprovedText(ticket,instruction))
        prepareThenSend(instruction)
        assertEquals(1,sends)
        prepareThenSend(instruction)
        assertEquals(1,sends)

        // A digest obtained outside the approved-text preparation API cannot bypass limits.
        val oversized="a".repeat(1001)
        val invalid=bundle.copy(instructionDigest=knownDigest(oversized))
        val other=gate()
        val bad=requireNotNull(other.claim(approve(other,invalid),RemoteConsentPhase.UPLOAD,scope,invalid))
        assertFalse(RemoteConsentPayload.matchesApprovedText(bad,oversized))
        assertNull(RemoteConsentPayload.upload(bad,bytes,oversized))
        assertFalse(other.status().mayHaveDispatched)
    }

    @Test fun jpegSnapshotExactlyEightMibIsAllowedAndOversizedSnapshotRejectedBeforeDispatch() {
        val limit=8*1024*1024
        assertEquals(limit.toLong(),MAX_CONSENT_JPEG_BYTES)
        val boundary=ByteArray(limit).also { it[0]=-1; it[1]=-40; it[it.size-2]=-1; it[it.size-1]=-39 }
        val meta=snapshot.copy(byteCount=boundary.size.toLong(),sha256=RemoteConsentPayload.digestBytes(boundary))
        val allowed=bundle.copy(snapshot=meta)
        val g=gate()
        val ticket=requireNotNull(g.claim(approve(g,allowed),RemoteConsentPhase.UPLOAD,scope,allowed))
        val payload=requireNotNull(RemoteConsentPayload.upload(ticket,boundary,instruction))
        assertEquals(limit,payload.byteCount)
        assertEquals(meta.sha256,payload.sha256)
        val tooLarge=bundle.copy(snapshot=meta.copy(byteCount=limit.toLong()+1L))
        assertNull(gate().propose(scope,tooLarge))
        assertNull(RemoteConsentPayload.upload(ticket,ByteArray(limit+1),instruction))
        assertFalse(g.status().mayHaveDispatched)
    }

    @Test fun existingEditAndTextBuildersEnforceTheirLimitsEvenWithAnExactRawDigest() {
        val g=gate()
        val original=approve(g)
        val upload=requireNotNull(g.claim(original,RemoteConsentPhase.UPLOAD,scope,bundle))
        assertTrue(g.beginDispatch(upload,scope,bundle))
        val proof=(g.settleUpload(upload,scope,bundle,uploadPath) as RemoteConsentSettlement.EditReady).proof
        val nextScope=scope.copy(requestGeneration=scope.requestGeneration+1)
        g.invalidate(nextScope)
        val overEdit="\uD83D\uDE00".repeat(1000)+"a"
        val invalidEdit=RemoteConsentAction.ExistingRemoteEdit(proof,knownDigest(overEdit))
        val pending=requireNotNull(g.propose(nextScope,invalidEdit))
        val editGrant=requireNotNull(g.approve(pending,nextScope,invalidEdit))
        val edit=requireNotNull(g.claim(editGrant,RemoteConsentPhase.EDIT,nextScope,invalidEdit))
        assertFalse(RemoteConsentPayload.matchesApprovedText(edit,overEdit))
        assertNull(RemoteConsentPayload.editRequest(edit,overEdit))
        assertFalse(g.status().mayHaveDispatched)
        val tooLong="\uD83D\uDE00".repeat(4000)+"a"
        val t=gate()
        val invalidText=RemoteConsentAction.TextOnlySelected(knownDigest(tooLong))
        val text=requireNotNull(t.claim(approve(t,invalidText),RemoteConsentPhase.TEXT_ONLY,scope,invalidText))
        assertFalse(RemoteConsentPayload.matchesApprovedText(text,tooLong))
        assertNull(RemoteConsentPayload.textRequest(text,tooLong))
        assertFalse(t.status().mayHaveDispatched)
    }
}
