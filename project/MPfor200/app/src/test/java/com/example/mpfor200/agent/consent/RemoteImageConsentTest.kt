package com.example.mpfor200.agent.consent

import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class RemoteImageConsentTest {
    private val origin = "https://api.example.test"
    private val firstPath = "/static/uploads/" + "a".repeat(32) + ".jpg"
    private val nextPath = "/static/uploads/" + "b".repeat(32) + ".jpg"
    private val authDigest = "10".repeat(32)
    private val scope = RemoteConsentScope(7,"session_a",1,authDigest,"local_source",4,
        selectedImagePresent=true,remoteEligible=true)
    private val prompt = "synthetic edit request"
    private val bytes = byteArrayOf(-1,-40,1,2,3,-1,-39)
    private val snapshot = LocalUploadSnapshot(scope.sourceVersion,"prepared_jpeg",
        RemoteConsentPayload.digestBytes(bytes),bytes.size.toLong(),"image/jpeg")
    private val bundle = RemoteConsentAction.LocalImageEdit(snapshot,knownDigest(prompt))
    private val textAction = RemoteConsentAction.TextOnlySelected(knownDigest("synthetic text"))

    private fun knownDigest(text: String) = requireNotNull(RemoteConsentPayload.digestText(text))
    private fun gate() = RemoteImageConsentGate(RemoteImageUrlPolicy(origin))
    private fun grant(gate: RemoteImageConsentGate, current: RemoteConsentScope = scope,
        action: RemoteConsentAction = bundle): RemoteConsentGrant {
        val pending=requireNotNull(gate.propose(current,action))
        return requireNotNull(gate.approve(pending,current,action))
    }
    private fun dispatch(gate: RemoteImageConsentGate, grant: RemoteConsentGrant, phase: RemoteConsentPhase,
        current: RemoteConsentScope = scope, action: RemoteConsentAction = bundle): RemoteDispatchTicket {
        val ticket=requireNotNull(gate.claim(grant,phase,current,action))
        assertTrue(gate.beginDispatch(ticket,current,action))
        return ticket
    }
    private fun uploadProof(gate: RemoteImageConsentGate): Pair<RemoteConsentGrant,TrustedRemoteImage> {
        val grant=grant(gate)
        val ticket=dispatch(gate,grant,RemoteConsentPhase.UPLOAD)
        val ready=gate.settleUpload(ticket,scope,bundle,firstPath) as RemoteConsentSettlement.EditReady
        return grant to ready.proof
    }

    @Test fun oneExplicitBundleAllowsExactlyOneUploadThenOneMatchingEdit() {
        val g=gate()
        val pending=requireNotNull(g.propose(scope,bundle))
        assertEquals(RemoteConsentState.PENDING,g.status().state)
        val fakeGrant=RemoteConsentGrant(pending)
        assertNull(g.claim(fakeGrant,RemoteConsentPhase.UPLOAD,scope,bundle))
        val approved=requireNotNull(g.approve(pending,scope,bundle))
        assertNull(g.approve(pending,scope,bundle))
        assertNull(g.claim(approved,RemoteConsentPhase.EDIT,scope,bundle))
        val up=requireNotNull(g.claim(approved,RemoteConsentPhase.UPLOAD,scope,bundle))
        assertNull(g.claim(approved,RemoteConsentPhase.UPLOAD,scope,bundle))
        assertEquals(RemoteConsentSettlement.Ignored,g.settleUpload(up,scope,bundle,firstPath))
        assertFalse(g.status().mayHaveDispatched)
        assertTrue(g.beginDispatch(up,scope,bundle))
        assertFalse(g.beginDispatch(up,scope,bundle))
        assertTrue(g.status().mayHaveDispatched)
        val ready=g.settleUpload(up,scope,bundle,firstPath) as RemoteConsentSettlement.EditReady
        assertEquals(RemoteConsentState.EDIT_READY,g.status().state)
        assertEquals(RemoteConsentPhase.EDIT,g.status().phase)
        assertEquals(approved.actionId,ready.proof.originatingActionId)
        assertEquals(origin+firstPath,ready.proof.canonicalUrl)
        assertEquals(RemoteConsentSettlement.Ignored,g.settleUpload(up,scope,bundle,nextPath))
        assertNull(g.claim(approved,RemoteConsentPhase.UPLOAD,scope,bundle))
        val edit=dispatch(g,approved,RemoteConsentPhase.EDIT)
        assertSame(ready.proof,edit.remoteImage)
        assertEquals(prompt,RemoteConsentPayload.editRequest(edit,prompt)?.instruction)
        assertFalse(g.beginDispatch(edit,scope,bundle))
        val final=g.settleEdit(edit,scope,bundle,nextPath) as RemoteConsentSettlement.ImageSucceeded
        assertEquals(RemoteConsentState.SETTLED_SUCCESS,g.status().state)
        assertTrue(g.status().mayHaveDispatched)
        assertEquals(origin+nextPath,final.proof.canonicalUrl)
        assertNotEquals(scope.sourceVersion,final.proof.sourceVersion)
        val now=scope.copy(sourceVersion=final.proof.sourceVersion,requestGeneration=5)
        assertSame(final.proof,g.trustedImageFor(now))
        assertNull(g.claim(approved,RemoteConsentPhase.EDIT,now,bundle))
        assertEquals(RemoteConsentSettlement.Ignored,g.settleEdit(edit,scope,bundle,nextPath))
        assertSame(final.proof,g.trustedImageFor(now))
    }

    @Test fun invalidScopeSnapshotEngineAndDigestCannotMakePendingGrant() {
        listOf(scope.copy(ownerId=0),scope.copy(sessionId=""),scope.copy(authEpoch=0),
            scope.copy(authFingerprint=""),scope.copy(sourceVersion=""),scope.copy(requestGeneration=-1),
            scope.copy(selectedImagePresent=false),scope.copy(remoteEligible=false)).forEach { invalid ->
            assertNull(gate().propose(invalid,bundle))
        }
        listOf(bundle.copy(instructionDigest="not a digest"),bundle.copy(engine="auto"),
            bundle.copy(snapshot=snapshot.copy(sourceVersion="other_source")),
            bundle.copy(snapshot=snapshot.copy(mimeType="image/png")),
            bundle.copy(snapshot=snapshot.copy(byteCount=0)),
            bundle.copy(snapshot=snapshot.copy(sha256=""))).forEach { action ->
            assertNull(gate().propose(scope,action))
        }
    }

    @Test fun approvalForChangedInstructionOrDifferentSnapshotIsRevoked() {
        listOf(bundle.copy(instructionDigest=knownDigest("changed")),
            bundle.copy(snapshot=snapshot.copy(snapshotId="different")),
            bundle.copy(engine="other")).forEach { changed ->
            val g=gate()
            val p=requireNotNull(g.propose(scope,bundle))
            assertNull(g.approve(p,scope,changed))
            assertEquals(RemoteConsentState.REVOKED,g.status().state)
            assertFalse(g.status().mayHaveDispatched)
            assertNull(g.approve(p,scope,bundle))
        }
    }

    @Test fun wrongOwnerSessionAuthSourceGenerationAndLocalBoundaryInvalidateClaim() {
        listOf(scope.copy(ownerId=8),scope.copy(sessionId="session_b"),scope.copy(authEpoch=2),
            scope.copy(authFingerprint="20".repeat(32)),scope.copy(sourceVersion="changed_photo"),
            scope.copy(requestGeneration=5),scope.copy(selectedImagePresent=false),
            scope.copy(remoteEligible=false)).forEach { changed ->
            val g=gate()
            val approved=grant(g)
            assertNull(g.claim(approved,RemoteConsentPhase.UPLOAD,changed,bundle))
            assertEquals(RemoteConsentState.REVOKED,g.status().state)
            assertFalse(g.status().mayHaveDispatched)
            assertNull(g.claim(approved,RemoteConsentPhase.UPLOAD,scope,bundle))
        }
        val outOfOrder=gate()
        val g=grant(outOfOrder)
        assertNull(outOfOrder.claim(g,RemoteConsentPhase.EDIT,scope.copy(remoteEligible=false),bundle))
        assertEquals(RemoteConsentState.REVOKED,outOfOrder.status().state)
        assertNull(outOfOrder.claim(g,RemoteConsentPhase.UPLOAD,scope,bundle))
    }

    @Test fun changedPromptAfterUploadCannotConsumeEditUnderOldApproval() {
        val g=gate()
        val (approved,_) = uploadProof(g)
        val changed = bundle.copy(instructionDigest=knownDigest("different instruction"))
        assertNull(g.claim(approved,RemoteConsentPhase.EDIT,scope,changed))
        assertEquals(RemoteConsentState.REVOKED,g.status().state)
        assertTrue(g.status().mayHaveDispatched)
        assertNull(g.claim(approved,RemoteConsentPhase.EDIT,scope,bundle))
    }

    @Test fun localBoundaryChangeBetweenClaimAndTransportRevokesWithoutDispatch() {
        val g=gate()
        val approved=grant(g)
        val up=requireNotNull(g.claim(approved,RemoteConsentPhase.UPLOAD,scope,bundle))
        assertFalse(g.beginDispatch(up,scope.copy(remoteEligible=false),bundle))
        assertFalse(g.status().mayHaveDispatched)
        assertEquals(RemoteConsentState.REVOKED,g.status().state)
        assertEquals(RemoteConsentSettlement.Ignored,g.settleUpload(up,scope,bundle,firstPath))
        assertNull(g.trustedImageFor(scope))
    }

    @Test fun cancellationBeforeTransportCannotAuthorizeLateResponsesOrReplay() {
        val g=gate()
        val approved=grant(g)
        val up=requireNotNull(g.claim(approved,RemoteConsentPhase.UPLOAD,scope,bundle))
        val revoked=g.invalidate()
        assertEquals(RemoteConsentState.REVOKED,revoked.state)
        assertFalse(revoked.mayHaveDispatched)
        assertFalse(g.beginDispatch(up,scope,bundle))
        assertEquals(RemoteConsentSettlement.Ignored,g.settleUpload(up,scope,bundle,firstPath))
        assertNull(g.claim(approved,RemoteConsentPhase.UPLOAD,scope,bundle))
        assertNull(g.trustedImageFor(scope))
    }

    @Test fun cancellationAfterTransportDoesNotPretendNothingWasSentOrRegisterLateProof() {
        val g=gate()
        val approved=grant(g)
        val up=dispatch(g,approved,RemoteConsentPhase.UPLOAD)
        assertTrue(g.invalidate().mayHaveDispatched)
        assertEquals(RemoteConsentSettlement.Ignored,g.settleUpload(up,scope,bundle,firstPath))
        assertNull(g.trustedImageFor(scope))
        assertNull(g.claim(approved,RemoteConsentPhase.EDIT,scope,bundle))
    }

    @Test fun contextChangedDuringUploadIgnoresReceiptAndCannotContinueEdit() {
        val g=gate()
        val approved=grant(g)
        val up=dispatch(g,approved,RemoteConsentPhase.UPLOAD)
        val changed=scope.copy(sourceVersion="fresh_photo",requestGeneration=5)
        assertEquals(RemoteConsentSettlement.Ignored,g.settleUpload(up,changed,bundle,firstPath))
        assertEquals(RemoteConsentState.REVOKED,g.status().state)
        assertTrue(g.status().mayHaveDispatched)
        assertNull(g.trustedImageFor(changed))
        assertNull(g.claim(approved,RemoteConsentPhase.EDIT,scope,bundle))
    }

    @Test fun unknownOrKnownFailureNeverReplaysOrContinuesBundle() {
        listOf(RemoteFailureKind.NOT_SENT,RemoteFailureKind.UNKNOWN,RemoteFailureKind.KNOWN_FAILURE).forEach { failure ->
            val g=gate()
            val approved=grant(g)
            val up=dispatch(g,approved,RemoteConsentPhase.UPLOAD)
            val done=g.settleFailure(up,scope,bundle,failure) as RemoteConsentSettlement.Terminal
            assertEquals(if(failure==RemoteFailureKind.KNOWN_FAILURE) RemoteConsentState.KNOWN_FAILURE
                else RemoteConsentState.UNKNOWN,done.status.state)
            assertTrue(done.status.mayHaveDispatched)
            assertNull(g.claim(approved,RemoteConsentPhase.UPLOAD,scope,bundle))
            assertNull(g.claim(approved,RemoteConsentPhase.EDIT,scope,bundle))
            assertEquals(RemoteConsentSettlement.Ignored,g.settleUpload(up,scope,bundle,firstPath))
            assertNull(g.trustedImageFor(scope))
        }
    }

    @Test fun notDispatchedClaimCanBeTerminatedAsNotSent() {
        val g=gate()
        val approved=grant(g)
        val up=requireNotNull(g.claim(approved,RemoteConsentPhase.UPLOAD,scope,bundle))
        val ended=g.settleFailure(up,scope,bundle,RemoteFailureKind.NOT_SENT) as RemoteConsentSettlement.Terminal
        assertEquals(RemoteConsentState.NOT_SENT,ended.status.state)
        assertFalse(ended.status.mayHaveDispatched)
        assertFalse(g.beginDispatch(up,scope,bundle))
    }

    @Test fun invalidServerImagePathNeverCreatesProofOrNextPhase() {
        listOf("https://untrusted.example.test$firstPath",firstPath.replace(".jpg","_t.jpg"),
            "content://synthetic/image/1","", "$firstPath?override=true").forEach { url ->
            val g=gate()
            val approved=grant(g)
            val up=dispatch(g,approved,RemoteConsentPhase.UPLOAD)
            val ended=g.settleUpload(up,scope,bundle,url) as RemoteConsentSettlement.Terminal
            assertEquals(RemoteConsentState.UNKNOWN,ended.status.state)
            assertNull(g.claim(approved,RemoteConsentPhase.EDIT,scope,bundle))
            assertNull(g.trustedImageFor(scope))
        }
    }

    @Test fun completedUploadAndCancelledEditRequireNewExplicitExistingRemoteEditGrant() {
        val g=gate()
        val (old,proof)=uploadProof(g)
        assertEquals(RemoteConsentState.EDIT_READY,g.status().state)
        // A prompt-only revision can retain the exact already accepted server reference,
        // but it revokes the old bundle and cannot grant another edit automatically.
        val newer=scope.copy(requestGeneration=5)
        assertTrue(g.invalidate(newer).mayHaveDispatched)
        assertNull(g.claim(old,RemoteConsentPhase.EDIT,newer,bundle))
        assertSame(proof,g.trustedImageFor(newer))
        val editAction=RemoteConsentAction.ExistingRemoteEdit(proof,knownDigest("new edit"))
        val p=requireNotNull(g.propose(newer,editAction))
        assertNull(g.claim(old,RemoteConsentPhase.EDIT,newer,editAction))
        val approved=requireNotNull(g.approve(p,newer,editAction))
        assertNotEquals(old.actionId,approved.actionId)
        assertNull(g.claim(approved,RemoteConsentPhase.UPLOAD,newer,editAction))
        val edit=dispatch(g,approved,RemoteConsentPhase.EDIT,newer,editAction)
        assertSame(proof,edit.remoteImage)
        assertEquals("new edit",RemoteConsentPayload.editRequest(edit,"new edit")?.instruction)
    }

    @Test fun restoredOrForgedOrOtherSessionReferenceCannotAuthorizeAnExistingEdit() {
        val g=gate()
        val (_,proof)=uploadProof(g)
        g.invalidate(scope)
        val action=RemoteConsentAction.ExistingRemoteEdit(proof,knownDigest(prompt))
        assertNull(gate().propose(scope,action)) // no in-memory receipt after restart
        val forged=TrustedRemoteImage(proof.identity,proof.sourceVersion,proof.receiptId,
            proof.originatingActionId,proof.issuedBy,proof.canonicalUrl,proof.urlDigest,proof.uploadedSnapshotDigest)
        assertNull(g.propose(scope,action.copy(proof=forged)))
        assertNull(g.propose(scope.copy(sessionId="different_session"),action))
        assertNull(g.propose(scope,action))
    }

    @Test fun oldResponseCannotRevokeOrContaminateNewPendingOperation() {
        val g=gate()
        val old=grant(g)
        val up=dispatch(g,old,RemoteConsentPhase.UPLOAD)
        g.invalidate()
        val fresh=scope.copy(requestGeneration=5)
        val next=requireNotNull(g.propose(fresh,bundle))
        assertEquals(RemoteConsentSettlement.Ignored,g.settleUpload(up,scope,bundle,firstPath))
        assertEquals(RemoteConsentState.PENDING,g.status().state)
        assertNotNull(g.approve(next,fresh,bundle))
        assertNull(g.trustedImageFor(fresh))
    }

    @Test fun selectedTextOnlyIsOneMutuallyExclusiveActionAndCreatesNoImageProof() {
        val g=gate()
        val approved=grant(g,scope,textAction)
        assertNull(g.claim(approved,RemoteConsentPhase.UPLOAD,scope,textAction))
        assertNull(g.claim(approved,RemoteConsentPhase.EDIT,scope,textAction))
        val ticket=dispatch(g,approved,RemoteConsentPhase.TEXT_ONLY,scope,textAction)
        assertNull(ticket.remoteImage)
        assertNull(RemoteConsentPayload.editRequest(ticket,prompt))
        assertEquals(RemoteConsentSettlement.Ignored,g.settleUpload(ticket,scope,textAction,firstPath))
        assertEquals(RemoteConsentSettlement.TextSucceeded,g.settleText(ticket,scope,textAction))
        assertNull(g.claim(approved,RemoteConsentPhase.TEXT_ONLY,scope,textAction))
        assertNull(g.trustedImageFor(scope))
    }

    @Test fun simultaneousClaimsAndTransportStartsOnlyAuthorizeOneInvocation() {
        val g=gate()
        val approved=grant(g)
        val executor=Executors.newFixedThreadPool(2)
        try {
            val start=CountDownLatch(1)
            val claims=(1..2).map {
                executor.submit(Callable { start.await(); g.claim(approved,RemoteConsentPhase.UPLOAD,scope,bundle) })
            }
            start.countDown()
            val ticket=claims.mapNotNull { it.get(3,TimeUnit.SECONDS) }.single()
            val next=CountDownLatch(1)
            val starts=(1..2).map {
                executor.submit(Callable { next.await(); g.beginDispatch(ticket,scope,bundle) })
            }
            next.countDown()
            assertEquals(1,starts.count { it.get(3,TimeUnit.SECONDS) })
            assertTrue(g.status().mayHaveDispatched)
        } finally { executor.shutdownNow() }
    }

    @Test fun urlPolicyAcceptsOnlyConfiguredOriginsAndExactPrimaryUuidJpeg() {
        val policy=RemoteImageUrlPolicy("$origin/",setOf("https://images.example.test"))
        assertEquals(origin+firstPath,policy.canonicalizeResponseUrl(firstPath))
        assertEquals(origin+firstPath,policy.canonicalizeResponseUrl("https://API.EXAMPLE.TEST:443$firstPath"))
        assertEquals("https://images.example.test$firstPath",policy.canonicalizeResponseUrl("https://images.example.test$firstPath"))
        listOf("https://other.example.test$firstPath","http://api.example.test$firstPath",
            "https://api.example.test:444$firstPath","https://user:secret@api.example.test$firstPath",
            "https://api.example.test$firstPath?x=1","$firstPath#fragment","//api.example.test$firstPath",
            "$origin/static/uploads/not-a-uuid.jpg",firstPath.replace(".jpg",".png"),
            firstPath.replace(".jpg","_t.jpg"),firstPath.replace("/uploads/","/uploads/../uploads/"),
            firstPath.replace("/uploads/","/uploads/%2e%2e/uploads/"),firstPath.replace("/uploads/","/uploads%2f"),
            "file://$firstPath","content://synthetic/image/1","http://127.0.0.1$firstPath",
            " $firstPath","$firstPath/child").forEach { assertNull(it,policy.canonicalizeResponseUrl(it)) }
    }

    @Test fun requestAndProofDescriptionsDoNotExposeSensitivePayloadOrReference() {
        val g=gate()
        val (approved,proof)=uploadProof(g)
        val edit=requireNotNull(g.claim(approved,RemoteConsentPhase.EDIT,scope,bundle))
        val values=listOf(scope.toString(),bundle.toString(),snapshot.toString(),proof.toString(),
            approved.toString(),edit.toString())
        values.forEach { value ->
            assertFalse(value.contains(authDigest))
            assertFalse(value.contains(prompt))
            assertFalse(value.contains(snapshot.sha256))
            assertFalse(value.contains(origin))
            assertFalse(value.contains(firstPath))
        }
    }

    @Test fun continueDispatchIsNonConsumingAndExclusiveToTheCurrentStartedPhase() {
        val g=gate()
        val approved=grant(g)
        val upload=requireNotNull(g.claim(approved,RemoteConsentPhase.UPLOAD,scope,bundle))
        assertFalse(g.canContinueDispatch(upload,scope,bundle))
        assertFalse(g.status().mayHaveDispatched)
        assertTrue(g.beginDispatch(upload,scope,bundle))
        repeat(3) { assertTrue(g.canContinueDispatch(upload,scope,bundle)) }
        assertEquals(RemoteConsentState.DISPATCH_STARTED,g.status().state)
        assertFalse(g.beginDispatch(upload,scope,bundle))
        assertNull(g.claim(approved,RemoteConsentPhase.UPLOAD,scope,bundle))
        val ready=g.settleUpload(upload,scope,bundle,firstPath) as RemoteConsentSettlement.EditReady
        assertFalse(g.canContinueDispatch(upload,scope,bundle))
        val edit=requireNotNull(g.claim(approved,RemoteConsentPhase.EDIT,scope,bundle))
        assertSame(ready.proof,edit.remoteImage)
        assertFalse(g.canContinueDispatch(edit,scope,bundle))
        assertTrue(g.beginDispatch(edit,scope,bundle))
        // Obsolete or manufactured ticket must not apply its stale scope to the current grant.
        val stale=scope.copy(remoteEligible=false,requestGeneration=9)
        assertFalse(g.canContinueDispatch(upload,stale,bundle))
        val forged=RemoteDispatchTicket(approved,RemoteConsentPhase.EDIT,ready.proof)
        assertFalse(g.canContinueDispatch(forged,stale,bundle))
        assertTrue(g.canContinueDispatch(edit,scope,bundle))
        assertTrue(g.settleEdit(edit,scope,bundle,nextPath) is RemoteConsentSettlement.ImageSucceeded)
        assertFalse(g.canContinueDispatch(edit,scope,bundle))
    }

    @Test fun freshScopeAndActionChangesAtWriteBoundaryRevokeOnlyTheMatchingDispatch() {
        val changes=listOf(scope.copy(ownerId=8),scope.copy(sessionId="other_session"),
            scope.copy(authEpoch=2),scope.copy(authFingerprint="44".repeat(32)),
            scope.copy(sourceVersion="another_photo"),scope.copy(requestGeneration=5),
            scope.copy(selectedImagePresent=false),scope.copy(remoteEligible=false))
        for (changed in changes) {
            val g=gate()
            val up=dispatch(g,grant(g),RemoteConsentPhase.UPLOAD)
            assertTrue(g.canContinueDispatch(up,scope,bundle))
            assertFalse(g.canContinueDispatch(up,changed,bundle))
            assertEquals(RemoteConsentState.REVOKED,g.status().state)
            assertTrue(g.status().mayHaveDispatched)
            assertFalse(g.canContinueDispatch(up,scope,bundle))
            assertEquals(RemoteConsentSettlement.Ignored,g.settleUpload(up,scope,bundle,firstPath))
        }
        val g=gate()
        val up=dispatch(g,grant(g),RemoteConsentPhase.UPLOAD)
        assertFalse(g.canContinueDispatch(up,scope,bundle.copy(instructionDigest=knownDigest("changed now"))))
        assertEquals(RemoteConsentState.REVOKED,g.status().state)
        assertTrue(g.status().mayHaveDispatched)
        assertFalse(g.beginDispatch(up,scope,bundle))
    }

    @Test fun oldStartedTicketAfterCancellationCannotPoisonANewStartedTextAction() {
        val g=gate()
        val up=dispatch(g,grant(g),RemoteConsentPhase.UPLOAD)
        assertTrue(g.invalidate().mayHaveDispatched)
        val fresh=scope.copy(requestGeneration=scope.requestGeneration+1)
        val text=dispatch(g,grant(g,fresh,textAction),RemoteConsentPhase.TEXT_ONLY,fresh,textAction)
        assertFalse(g.canContinueDispatch(up,scope.copy(ownerId=8),bundle))
        assertTrue(g.canContinueDispatch(text,fresh,textAction))
        assertEquals(RemoteConsentState.DISPATCH_STARTED,g.status().state)
        assertEquals(RemoteConsentSettlement.Ignored,g.settleUpload(up,scope,bundle,firstPath))
        val done=g.settleFailure(text,fresh,textAction,RemoteFailureKind.UNKNOWN) as RemoteConsentSettlement.Terminal
        assertEquals(RemoteConsentState.UNKNOWN,done.status.state)
        assertFalse(g.canContinueDispatch(text,fresh,textAction))
    }
}
