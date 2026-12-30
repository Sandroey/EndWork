package com.example.mpfor200.ui.effects

import com.example.mpfor200.agent.consent.ConsentAuthUiNotice
import com.example.mpfor200.screens.editor.EditorExportProof
import com.example.mpfor200.screens.editor.editorOutputUriDigest
import org.junit.Assert.*
import org.junit.Test

/** Pure process receipt tests; no user account, editor invocation, image, URI provider or device. */
class EditorSuccessCelebrationsTest {
    private val uri = "file:///data/user/0/test/cache/edit_123.jpg"
    private val other = "file:///data/user/0/test/cache/edit_456.jpg"
    private val selection = "00000000-0000-4000-8000-000000000001"
    private val otherSelection = "00000000-0000-4000-8000-000000000002"
    private val proof = EditorExportProof(requireNotNull(editorOutputUriDigest(uri)),"a".repeat(64),6L,4,3)
    private class Fixture(val available: Boolean = true) {
        var now = 0L
        val registry = EditorSuccessCelebrationRegistry { now }
        val target = Any()
        val sourceOwner = Any()
        val scope = ConsentAuthUiNotice(3L,available,false)
    }
    private fun prepare(f: Fixture) = requireNotNull(f.registry.prepare(f.target,f.scope,selection))
    private fun attach(f: Fixture,t: SuccessCelebrationTicket) =
        requireNotNull(f.registry.attachSource(t.nonce,selection,f.sourceOwner,f.scope))
    private fun ready(f: Fixture,t: SuccessCelebrationTicket): EditorSuccessSource {
        val source = attach(f,t)
        assertTrue(f.registry.publishVerified(source,f.sourceOwner,f.scope,proof,true))
        return source
    }
    private fun accept(f: Fixture,t: SuccessCelebrationTicket,valid: Boolean = true) =
        f.registry.acceptReturned(t,f.target,f.scope,selection,t.nonce,true,valid,uri)
    private fun claim(f: Fixture,t: SuccessCelebrationTicket,actual: EditorExportProof = proof,
                      foreground: Boolean = true,mounted: Boolean = true) =
        f.registry.claimMounted(t,f.target,f.scope,actual,foreground,mounted)

    @Test fun actualSuccessOnlyAfterExactAcceptedReturnAndMountedVerifiedReadback() {
        val f = Fixture()
        val t = prepare(f)
        ready(f,t)
        assertSame(proof,accept(f,t))
        assertNull(claim(f,t,foreground = false))
        assertNull(claim(f,t,mounted = false))
        val pulse = requireNotNull(claim(f,t))
        assertEquals(SuccessCelebrationKind.LOCAL_IMAGE_EDIT,pulse.kind)
        assertTrue(pulse.consumeDisplay())
        assertFalse(pulse.consumeDisplay())
        assertNull(claim(f,t))
    }

    @Test fun guestSameActualNonterminalScopeMayCelebrateLocalEditorWithoutAuth() {
        val f = Fixture(available = false)
        val t = prepare(f)
        ready(f,t)
        assertNotNull(accept(f,t))
        assertNotNull(claim(f,t))
    }

    @Test fun actualSelectionNonceRequiredAndForeignSourceCannotPoison() {
        val f = Fixture()
        val t = prepare(f)
        assertNull(f.registry.attachSource(t.nonce,otherSelection,f.sourceOwner,f.scope))
        val source = attach(f,t)
        assertFalse(f.registry.publishVerified(source,Any(),f.scope,proof,true))
        assertTrue(f.registry.publishVerified(source,f.sourceOwner,f.scope,proof,true))
        assertFalse(f.registry.publishVerified(source,f.sourceOwner,f.scope,proof,true))
        assertNotNull(accept(f,t))
        assertNotNull(claim(f,t))
    }

    @Test fun wrongU0AdmissionOrUnsuccessfulOrWrongSelectionOrReturnCannotCelebrate() {
        for (case in 0..3) {
            val f = Fixture()
            val t = prepare(f)
            ready(f,t)
            assertNull(f.registry.acceptReturned(t,f.target,f.scope,
                if (case == 2) otherSelection else selection,
                if (case == 3) "wrong" else t.nonce,
                case != 1,case != 0,uri))
            assertNull(accept(f,t))
            assertNull(claim(f,t))
        }
    }

    @Test fun returnedUriIdentityAndCurrentBytesBothMustMatch() {
        val f = Fixture()
        val t = prepare(f)
        ready(f,t)
        assertNull(f.registry.acceptReturned(t,f.target,f.scope,selection,t.nonce,true,true,other))
        assertNull(claim(f,t))
        val second = prepare(f)
        ready(f,second)
        assertNotNull(accept(f,second))
        assertNull(claim(f,second,proof.copy(sha256 = "b".repeat(64))))
        assertNull(claim(f,second))
    }

    @Test fun forgedDimensionsOrByteCountRejectedAndRawUriNeverRetainedInProof() {
        for (bad in listOf(proof.copy(width = 5),proof.copy(height = 5),proof.copy(byteCount = 7))) {
            val f = Fixture()
            val t = prepare(f)
            ready(f,t)
            assertNotNull(accept(f,t))
            assertNull(claim(f,t,bad))
        }
        assertEquals("EditorExportProof(redacted)",proof.toString())
    }

    @Test fun sameValuesNewNoticeReferenceCannotReuseOldAuthorization() {
        val f = Fixture()
        val t = prepare(f)
        ready(f,t)
        val newer = ConsentAuthUiNotice(3L,true,false)
        assertNotSame(newer,f.scope)
        assertNull(f.registry.acceptReturned(t,f.target,newer,selection,t.nonce,true,true,uri))
        assertNull(claim(f,t))
    }

    @Test fun foreignTargetAndDuplicateReturnCannotConsumeGenuineCurrentReceipt() {
        val f = Fixture()
        val t = prepare(f)
        ready(f,t)
        assertNull(f.registry.acceptReturned(t,Any(),f.scope,selection,t.nonce,true,true,uri))
        assertNotNull(accept(f,t))
        assertNull(accept(f,t))
        assertNull(f.registry.claimMounted(t,Any(),f.scope,proof,true,true))
        assertNotNull(claim(f,t))
    }

    @Test fun noDirectClaimBeforeActualU0AdmittedReturn() {
        val f = Fixture()
        val t = prepare(f)
        ready(f,t)
        assertNull(claim(f,t))
        assertNull(accept(f,t))
    }

    @Test fun sourceFailureOrCancelledSetResultReleasesOnlyItsOwnChallenge() {
        val f = Fixture()
        val t = prepare(f)
        val source = attach(f,t)
        assertFalse(f.registry.releaseSource(source,Any()))
        assertTrue(f.registry.releaseSource(source,f.sourceOwner))
        assertFalse(f.registry.publishVerified(source,f.sourceOwner,f.scope,proof,true))
        val second = prepare(f)
        val published = ready(f,second)
        assertTrue(f.registry.releaseSource(published,f.sourceOwner))
        assertNull(accept(f,second))
    }

    @Test fun staleExpiredAndSupersededTargetReceiptCannotReplay() {
        val f = Fixture()
        val t = prepare(f)
        ready(f,t)
        f.now = 10_001L
        assertNull(accept(f,t))
        val t2 = prepare(f)
        ready(f,t2)
        val t3 = prepare(f)
        assertNull(accept(f,t2))
        ready(f,t3)
        assertNotNull(accept(f,t3))
        assertNotNull(claim(f,t3))
    }

    @Test fun unavailableTerminalOrNonforegroundSourceCannotMintSuccess() {
        val f = Fixture()
        assertNull(f.registry.prepare(f.target,ConsentAuthUiNotice(4L,false,true),selection))
        assertNull(f.registry.prepare(f.target,f.scope,"not-selection"))
        val t = prepare(f)
        val source = attach(f,t)
        assertFalse(f.registry.publishVerified(source,f.sourceOwner,f.scope,proof,false))
        assertNull(accept(f,t))
    }
}
