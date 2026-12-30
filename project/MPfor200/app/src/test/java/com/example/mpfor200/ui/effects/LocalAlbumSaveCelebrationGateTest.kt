package com.example.mpfor200.ui.effects

import com.example.mpfor200.agent.consent.ConsentAuthUiNotice
import com.example.mpfor200.imaging.AlbumJpegWitness
import com.example.mpfor200.imaging.AlbumSaveProof
import com.example.mpfor200.screens.editor.EditorExportProof
import com.example.mpfor200.screens.editor.editorOutputUriDigest
import org.junit.Assert.*
import org.junit.Test

class LocalAlbumSaveCelebrationGateTest {
    private class Fixture {
        var now = 100L
        val notice = ConsentAuthUiNotice(1L,true,false)
        val next = ConsentAuthUiNotice(2L,true,false)
        val returns = EditorSuccessCelebrationRegistry { now }
        val gate = LocalAlbumSaveCelebrationGate(returns) { now }
        val sourceOwner = Any()
        val uri = "file:///synthetic/cache/edit_123.jpg"
        val fingerprint = AlbumJpegWitness("a".repeat(64),1024L,1280,960)
        val proof = AlbumSaveProof(fingerprint,"b".repeat(64))
        val export = EditorExportProof(requireNotNull(editorOutputUriDigest(uri)),
            fingerprint.sha256,fingerprint.byteCount,fingerprint.width,fingerprint.height)
        fun camera() = requireNotNull(gate.beginCamera(notice,true,true,true))
        fun gallery(origin: LocalAlbumSaveOrigin = LocalAlbumSaveOrigin.GALLERY_EDITOR) =
            requireNotNull(gate.beginGallery(origin,notice,true,true,true))
        fun source(a: LocalAlbumSaveAttempt) = requireNotNull(returns.attachSource(
            requireNotNull(a.exportNonce),requireNotNull(a.selectionNonce),sourceOwner,notice))
        fun completeExport(a: LocalAlbumSaveAttempt) = assertTrue(returns.publishVerified(
            source(a),sourceOwner,notice,export,true))
        fun returned(a: LocalAlbumSaveAttempt, resultUri: String? = uri) =
            gate.acceptGalleryReturn(a.origin,a.selectionNonce,a.exportNonce,true,resultUri,notice,true)
        fun record(a: LocalAlbumSaveAttempt,p: AlbumSaveProof? = proof) =
            gate.recordVerified(a,p,notice,true)
        fun claim(a: LocalAlbumSaveAttempt,foreground: Boolean = true,mounted: Boolean = true) =
            gate.claimMounted(a,notice,true,foreground,mounted)
    }

    @Test fun cameraRequiresReadbackAndActualMountedForeground() {
        val f = Fixture()
        val a = f.camera()
        assertNull(f.claim(a))
        assertTrue(f.record(a))
        assertNull(f.claim(a,foreground=false))
        assertNull(f.claim(a,mounted=false))
        val pulse = requireNotNull(f.claim(a))
        assertEquals(SuccessCelebrationKind.ALBUM_SAVE,pulse.kind)
        assertTrue(pulse.consumeDisplay())
        assertFalse(pulse.consumeDisplay())
        assertFalse(a.isLive())
        assertNull(f.claim(a))
        assertFalse(f.record(a))
    }

    @Test fun editorAndStudioRequireIndependentExactExportAndAlbumReadback() {
        for (origin in listOf(LocalAlbumSaveOrigin.GALLERY_EDITOR,LocalAlbumSaveOrigin.GALLERY_STUDIO)) {
            val f = Fixture()
            val a = f.gallery(origin)
            f.gate.onPause() // expected child export
            assertTrue(a.isLive())
            f.completeExport(a)
            assertSame(a,f.returned(a))
            assertNull(f.claim(a))
            assertTrue(f.record(a))
            assertNull(f.claim(a,foreground=false)) // Activity result before resume
            assertEquals(SuccessCelebrationKind.ALBUM_SAVE,f.claim(a)?.kind)
        }
    }

    @Test fun echoedNonceAloneWithoutActualSourceExportIsNotSuccess() {
        val f = Fixture()
        val a = f.gallery()
        assertNull(f.returned(a))
        assertFalse(a.isLive())
        assertFalse(f.record(a))
    }

    @Test fun actualExportButDifferentAlbumBytesCannotCelebrate() {
        val f = Fixture()
        val a = f.gallery()
        f.completeExport(a)
        assertSame(a,f.returned(a))
        assertFalse(f.record(a,f.proof.copy(source=f.fingerprint.copy(sha256="d".repeat(64)))))
        assertNull(f.claim(a))
    }

    @Test fun galleryWrongUriOrCancelledReturnCannotCelebrate() {
        val f = Fixture()
        val a = f.gallery()
        f.completeExport(a)
        assertNull(f.returned(a,"file:///synthetic/cache/edit_456.jpg"))
        assertNull(f.claim(a))
        val b = f.gallery()
        assertNull(f.gate.acceptGalleryReturn(b.origin,b.selectionNonce,b.exportNonce,false,null,f.notice,true))
        assertFalse(b.isLive())
    }

    @Test fun oldOrWrongRouteCallbacksNeverConsumeCurrentChallenge() {
        val f = Fixture()
        val old = f.gallery()
        val next = f.gallery(LocalAlbumSaveOrigin.GALLERY_STUDIO)
        assertFalse(old.isLive())
        assertNull(f.returned(old))
        assertNull(f.gate.acceptGalleryReturn(LocalAlbumSaveOrigin.GALLERY_EDITOR,
            next.selectionNonce,next.exportNonce,true,f.uri,f.notice,true))
        assertTrue(next.isLive())
        f.completeExport(next)
        assertSame(next,f.returned(next))
        assertTrue(f.record(next))
        assertNotNull(f.claim(next))
    }

    @Test fun duplicateReturnAndOldSaveCannotOverrideNextAttempt() {
        val f = Fixture()
        val a = f.gallery()
        f.completeExport(a)
        assertSame(a,f.returned(a))
        assertNull(f.returned(a))
        val b = f.camera()
        assertFalse(f.record(a))
        assertTrue(f.record(b))
        assertNotNull(f.claim(b))
    }

    @Test fun failureUnknownOrUnverifiedWriteRevokesAttempt() {
        val f = Fixture()
        val a = f.camera()
        assertFalse(f.record(a,null))
        assertFalse(a.isLive())
        assertNull(f.claim(a))
    }

    @Test fun newAuthNoticeEvenSameValuesAndInactiveRouteDropOldProof() {
        val f = Fixture()
        val a = f.camera()
        assertTrue(f.record(a))
        assertNull(f.gate.claimMounted(a,ConsentAuthUiNotice(1L,true,false),true,true,true))
        assertFalse(a.isLive())
        val b = f.camera()
        f.gate.retainCurrent(f.notice,false)
        assertFalse(b.isLive())
        f.gate.retainCurrent(f.notice,true)
        assertFalse(f.record(b))
    }

    @Test fun backgroundRevokesCameraAndAlreadyReturnedGallery() {
        val f = Fixture()
        val a = f.camera()
        f.gate.onPause()
        assertFalse(a.isLive())
        val b = f.gallery()
        f.completeExport(b)
        assertSame(b,f.returned(b))
        f.gate.onPause()
        assertFalse(b.isLive())
        assertFalse(f.record(b))
    }

    @Test fun missingCurrentSurfaceResumedMountOrTerminalNoticeCannotBegin() {
        val f = Fixture()
        assertNull(f.gate.beginCamera(f.notice,false,true,true))
        assertNull(f.gate.beginCamera(f.notice,true,false,true))
        assertNull(f.gate.beginCamera(f.notice,true,true,false))
        assertNull(f.gate.beginCamera(null,true,true,true))
        assertNull(f.gate.beginCamera(ConsentAuthUiNotice(3L,false,true),true,true,true))
    }

    @Test fun replacedOrExpiredResultCannotReplayAndOldCancelCannotPoisonNew() {
        val f = Fixture()
        val a = f.camera()
        assertTrue(f.record(a))
        f.now += 10_001L
        assertNull(f.claim(a))
        val b = f.camera()
        f.gate.cancel(a)
        assertTrue(f.record(b))
        assertNotNull(f.claim(b))
        f.gate.clear()
        assertNull(f.claim(b))
    }

    @Test fun failedVisualIdentityWhileChildOpenNeverResurrects() {
        val f = Fixture()
        val a = f.gallery()
        f.completeExport(a)
        f.gate.retainCurrent(f.next,true)
        f.gate.retainCurrent(f.notice,true)
        assertNull(f.returned(a))
        assertFalse(f.record(a))
    }
}
