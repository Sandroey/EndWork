package com.example.mpfor200.camera.recipe

import com.example.mpfor200.agent.photography.*
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import org.junit.Assert.*
import org.junit.Test

class RecipeLocalMediaWriterTest {
    /** Minimal synthetic marker fixtures, not a real decoded/encoded photograph. */
    private fun segment(marker: Int, content: ByteArray): ByteArray {
        val length = content.size + 2
        return byteArrayOf(0xff.toByte(),marker.toByte(),(length ushr 8).toByte(),length.toByte()) + content
    }
    private fun jpeg(width: Int = 4,height: Int = 3,beforeEoi: ByteArray = byteArrayOf()): ByteArray =
        byteArrayOf(0xff.toByte(),0xd8.toByte()) +
            segment(0xe0,byteArrayOf(74,70,73,70,0,1,1,0,0,1,0,1,0,0)) +
            segment(0xc0,byteArrayOf(8,(height ushr 8).toByte(),height.toByte(),
                (width ushr 8).toByte(),width.toByte(),1,1,0x11,0)) +
            segment(0xda,byteArrayOf(1,1,0,0,63,0)) +
            byteArrayOf(5,6,0xff.toByte(),0,7) + beforeEoi +
            byteArrayOf(0xff.toByte(),0xd9.toByte())

    private fun saveTicket(bytes: ByteArray = jpeg(), digest: String = recipeDigest(bytes),
                           size: Long = bytes.size.toLong(), width: Int = 4,height: Int = 3): RecipeSaveTicket {
        val recipe = (AgentCameraRecipePlanner.inferLocal("想拍原色",AgentCameraContext(true))
            as AgentCameraProposal.Proposed).recipe
        val caps = RecipeDeviceCaps(true,1f,4f,true,true,true,true,true,1,3,-6,6,Any())
        val resolved = AgentCameraDeviceResolver.resolve(recipe,caps) as AgentRecipeResolution.Resolved
        val capture = RecipeCaptureTicket(RecipeApplyTicket(RecipeBindTicket(),RecipeReadbackExpectation(resolved,Any())))
        val source = RecipePreparedJpeg(capture,RecipeSaveKind.PRIMARY,width,height,size,digest) {
            ByteArrayInputStream(bytes)
        }
        return RecipeSaveTicket(capture,RecipeSaveKind.PRIMARY,source)
    }

    private class FakePort : RecipeMediaPort {
        override var supported = true
        var row = RecipeMediaRow("content://media/external_primary/images/media/123")
        var insertNull = false
        var owner = true
        var pending = true
        var mime = true
        var missingInspect = false
        var finalizeCount = 1
        var deleteCount = 1
        var corruptPending = false
        var corruptVisible = false
        var writeError = false
        var failOutput = false
        var failInput = false
        var published = false
        var bytes = byteArrayOf()
        var creates = 0
        var writes = 0
        var reads = 0
        var finalizes = 0
        var deletes = 0
        var onOutputClosed: (() -> Unit)? = null
        var onFinalize: (() -> Unit)? = null
        var beforeDelete: (() -> Unit)? = null

        override fun createPending(): RecipeMediaRow? { creates++; return row.takeUnless { insertNull } }
        override fun inspect(row: RecipeMediaRow): RecipeMediaProof? =
            if (missingInspect) null else RecipeMediaProof(row,owner,pending,mime,bytes.size.toLong())
        override fun openOutput(row: RecipeMediaRow): OutputStream? {
            writes++
            if (failOutput) return null
            return object : ByteArrayOutputStream() {
                override fun write(b: ByteArray, off: Int, len: Int) {
                    if (writeError) throw IOException("synthetic write")
                    super.write(b,off,len)
                }
                override fun close() {
                    bytes = toByteArray()
                    onOutputClosed?.invoke()
                    super.close()
                }
            }
        }
        override fun openInput(row: RecipeMediaRow): InputStream? {
            reads++
            if (failInput) return null
            val copy = bytes.clone()
            if (copy.isNotEmpty() && (pending && corruptPending || !pending && corruptVisible)) copy[0] = 0
            return ByteArrayInputStream(copy)
        }
        override fun finalizePending(row: RecipeMediaRow): Int {
            finalizes++
            if (finalizeCount == 1) { pending = false; published = true }
            onFinalize?.invoke()
            return finalizeCount
        }
        override fun deletePending(row: RecipeMediaRow): Int {
            deletes++
            beforeDelete?.invoke()
            // The fake mutation mimics an atomic provider-side pending + owner predicate.
            if (!pending || !owner) return 0
            if (deleteCount == 1) bytes = byteArrayOf()
            return deleteCount
        }
    }

    @Test fun oneOwnPendingWriteReadbackFinalizeAndVisibleProof() {
        val p = FakePort()
        val ticket = saveTicket()
        val result = RecipeLocalMediaWriter(p).write(ticket) { true } as RecipeLocalSaveResult.Saved
        assertSame(p.row,result.receipt.row)
        assertTrue(result.receipt.matches(ticket.prepared))
        assertEquals(ticket.prepared.sha256,result.receipt.sha256)
        assertEquals(ticket.prepared.byteCount,result.receipt.byteCount)
        assertEquals(listOf(1,1,2,1,0),listOf(p.creates,p.writes,p.reads,p.finalizes,p.deletes))
        assertTrue(p.published)
    }

    @Test fun duplicateAttemptDoesNotInsertOrPublishAgain() {
        val p = FakePort()
        val w = RecipeLocalMediaWriter(p)
        val t = saveTicket()
        assertTrue(w.write(t) { true } is RecipeLocalSaveResult.Saved)
        assertEquals(RecipeLocalSaveResult.NotSaved(RecipeSaveFailure.DUPLICATE),w.write(t) { true })
        assertEquals(1,p.creates)
        assertEquals(1,p.finalizes)
    }

    @Test fun unsupportedApiAndInactiveAuthorityCannotInsert() {
        val old = FakePort().apply { supported = false }
        assertEquals(RecipeLocalSaveResult.NotSaved(RecipeSaveFailure.UNSUPPORTED),
            RecipeLocalMediaWriter(old).write(saveTicket()) { true })
        val stale = FakePort()
        assertEquals(RecipeLocalSaveResult.NotSaved(RecipeSaveFailure.NOT_CURRENT),
            RecipeLocalMediaWriter(stale).write(saveTicket()) { false })
        assertEquals(0,old.creates)
        assertEquals(0,stale.creates)
    }

    @Test fun invalidMarkerBoundsOrUnsafeUriAreNotPublished() {
        val p = FakePort()
        val bad = saveTicket(jpeg(beforeEoi = segment(0xe1,byteArrayOf(1,2,3))))
        assertEquals(RecipeLocalSaveResult.NotSaved(RecipeSaveFailure.INVALID_SOURCE),
            RecipeLocalMediaWriter(p).write(bad) { true })
        assertEquals(0,p.creates)
        val wrong = FakePort().apply { row = RecipeMediaRow("https://example.invalid/image.jpg") }
        assertEquals(RecipeLocalSaveResult.Unknown(RecipeSaveFailure.OWNERSHIP),
            RecipeLocalMediaWriter(wrong).write(saveTicket()) { true })
        assertEquals(0,wrong.writes)
        assertEquals(0,wrong.deletes)
    }

    @Test fun nullInsertOrUnownedRowAreUnknownWithoutWritingOrDeleting() {
        val missing = FakePort().apply { insertNull = true }
        assertEquals(RecipeLocalSaveResult.Unknown(RecipeSaveFailure.INSERT),
            RecipeLocalMediaWriter(missing).write(saveTicket()) { true })
        val wrong = FakePort().apply { owner = false }
        assertEquals(RecipeLocalSaveResult.Unknown(RecipeSaveFailure.OWNERSHIP),
            RecipeLocalMediaWriter(wrong).write(saveTicket()) { true })
        assertEquals(0,wrong.writes)
        assertEquals(0,wrong.deletes)
        assertEquals(0,missing.deletes)
    }

    @Test fun wrongSourceDigestRollsBackOnlyOurProvenPendingRow() {
        val p = FakePort()
        val t = saveTicket(digest = "0".repeat(64))
        assertEquals(RecipeLocalSaveResult.NotSaved(RecipeSaveFailure.WRITE),
            RecipeLocalMediaWriter(p).write(t) { true })
        assertEquals(1,p.deletes)
        assertEquals(0,p.finalizes)
        assertFalse(p.published)
    }

    @Test fun interruptedPendingWriteCleansExactOwnRowWithNoSecondAttempt() {
        var current = true
        val p = FakePort().apply { onOutputClosed = { current = false } }
        val t = saveTicket()
        assertEquals(RecipeLocalSaveResult.NotSaved(RecipeSaveFailure.NOT_CURRENT),
            RecipeLocalMediaWriter(p).write(t) { current })
        assertEquals(1,p.deletes)
        assertEquals(0,p.finalizes)
        assertEquals(RecipeLocalSaveResult.NotSaved(RecipeSaveFailure.DUPLICATE),
            RecipeLocalMediaWriter(p).write(t) { true })
    }

    @Test fun writeOutputFailureOrMissingOutputRollbackOwnPending() {
        for (p in listOf(FakePort().apply { writeError = true },FakePort().apply { failOutput = true })) {
            assertEquals(RecipeLocalSaveResult.NotSaved(RecipeSaveFailure.WRITE),
                RecipeLocalMediaWriter(p).write(saveTicket()) { true })
            assertEquals(1,p.deletes)
            assertEquals(0,p.finalizes)
        }
    }

    @Test fun pendingDigestReadbackMismatchNeverFinalizes() {
        val p = FakePort().apply { corruptPending = true }
        assertEquals(RecipeLocalSaveResult.NotSaved(RecipeSaveFailure.PENDING_PROOF),
            RecipeLocalMediaWriter(p).write(saveTicket()) { true })
        assertEquals(0,p.finalizes)
        assertEquals(1,p.deletes)
    }

    @Test fun pendingCleanupUncertainNeverClaimsNotSaved() {
        val p = FakePort().apply { corruptPending = true; deleteCount = 0 }
        assertEquals(RecipeLocalSaveResult.Unknown(RecipeSaveFailure.PENDING_PROOF),
            RecipeLocalMediaWriter(p).write(saveTicket()) { true })
        assertEquals(1,p.deletes)
        assertEquals(0,p.finalizes)
    }

    @Test fun ownershipLostAfterWriteCannotDeleteAnotherRowsData() {
        val p = FakePort().apply { onOutputClosed = { owner = false } }
        assertEquals(RecipeLocalSaveResult.Unknown(RecipeSaveFailure.PENDING_PROOF),
            RecipeLocalMediaWriter(p).write(saveTicket()) { true })
        assertEquals(0,p.deletes)
        assertEquals(0,p.finalizes)
    }

    @Test fun finalizeCountZeroOrMultipleUnknownNeverDeletesOrRetries() {
        for (n in listOf(0,2)) {
            val p = FakePort().apply { finalizeCount = n }
            val t = saveTicket()
            assertEquals(RecipeLocalSaveResult.Unknown(RecipeSaveFailure.FINALIZE),
                RecipeLocalMediaWriter(p).write(t) { true })
            assertEquals(0,p.deletes)
            assertEquals(1,p.finalizes)
            assertEquals(RecipeLocalSaveResult.NotSaved(RecipeSaveFailure.DUPLICATE),
                RecipeLocalMediaWriter(p).write(t) { true })
        }
    }

    @Test fun visibleDigestMismatchIsUnknownNotACompletedSaveOrRollback() {
        val p = FakePort().apply { corruptVisible = true }
        assertEquals(RecipeLocalSaveResult.Unknown(RecipeSaveFailure.READBACK),
            RecipeLocalMediaWriter(p).write(saveTicket()) { true })
        assertTrue(p.published)
        assertEquals(0,p.deletes)
    }

    @Test fun lostAuthorityAfterFinalizeDoesNotRetractOrAutoReadVisibleRow() {
        var current = true
        val p = FakePort().apply { onFinalize = { current = false } }
        assertEquals(RecipeLocalSaveResult.Unknown(RecipeSaveFailure.NOT_CURRENT),
            RecipeLocalMediaWriter(p).write(saveTicket()) { current })
        assertTrue(p.published)
        assertEquals(1,p.reads) // pending only
        assertEquals(0,p.deletes)
    }

    @Test fun safeMarkerFixtureExactDimensionsAndEnd() {
        val bytes = jpeg()
        assertTrue(RecipeSafeJpeg.valid({ ByteArrayInputStream(bytes) },bytes.size.toLong(),4,3))
        assertFalse(RecipeSafeJpeg.valid({ ByteArrayInputStream(bytes) },bytes.size.toLong(),8,6))
        assertFalse(RecipeSafeJpeg.valid({ ByteArrayInputStream(bytes) },bytes.size.toLong()-1,4,3))
        val tail = bytes + 0
        assertFalse(RecipeSafeJpeg.valid({ ByteArrayInputStream(tail) },tail.size.toLong(),4,3))
    }

    @Test fun metadataAndCommentsBetweenEntropyScansAreRejected() {
        for (marker in listOf(0xe1,0xed,0xef,0xfe)) {
            val bytes = jpeg(beforeEoi = segment(marker,"GPS private".encodeToByteArray()))
            assertFalse(RecipeSafeJpeg.valid({ ByteArrayInputStream(bytes) },bytes.size.toLong(),4,3))
        }
    }

    @Test fun onlyKnownBoundedJfifOrIccApplicationSegmentsAllowed() {
        val basic = jpeg()
        val icc = segment(0xe2,"ICC_PROFILE\u0000".encodeToByteArray() + byteArrayOf(1,1,9))
        val good = basic.copyOfRange(0,2) + icc + basic.copyOfRange(2,basic.size)
        assertTrue(RecipeSafeJpeg.valid({ ByteArrayInputStream(good) },good.size.toLong(),4,3))
        val badIcc = segment(0xe2,"unknown payload".encodeToByteArray())
        val bad = basic.copyOfRange(0,2) + badIcc + basic.copyOfRange(2,basic.size)
        assertFalse(RecipeSafeJpeg.valid({ ByteArrayInputStream(bad) },bad.size.toLong(),4,3))
    }

    @Test fun streamProofRejectsZeroProgressAndOversizeAndCancellation() {
        val zero = object : InputStream() {
            override fun read(): Int = 0
            override fun read(b: ByteArray, off: Int, len: Int): Int = 0
        }
        assertTrue(runCatching { recipeByteProof(zero,4) }.isFailure)
        assertTrue(runCatching { recipeByteProof(ByteArrayInputStream(byteArrayOf(1,2,3)),2) }.isFailure)
        assertTrue(runCatching { recipeByteProof(ByteArrayInputStream(byteArrayOf(1)),2,{false}) }.isFailure)
        val bytes = byteArrayOf(1,2,3)
        assertEquals(RecipeByteProof(3,recipeDigest(bytes)),recipeByteProof(ByteArrayInputStream(bytes),3))
    }

    @Test fun exactMediaUriAndDimensionBoundsExcludeUnknownInputs() {
        assertTrue(isRecipeMediaItem("content://media/external_primary/images/media/9"))
        assertTrue(isRecipeMediaItem("content://media/external/images/media/10"))
        for (uri in listOf("file:///tmp/a.jpg","content://media/external/images/media/0",
            "content://media/external/images/media/9?x=1","content://bad/external/images/media/9",
            "content://media/external/images/media/9223372036854775808")) assertFalse(uri,isRecipeMediaItem(uri))
        assertTrue(recipeSafeDimensions(4096,3072))
        assertFalse(recipeSafeDimensions(4096,4096))
        assertFalse(recipeSafeDimensions(5000,3000))
        assertTrue(recipeFourThree(4032,3024))
        assertTrue(recipeFourThree(3024,4032))
        assertFalse(recipeFourThree(4000,2000))
    }

    private class CountOutput : ByteArrayOutputStream() {
        var closes = 0
        var flushes = 0
        var failWrite = false
        var failClose = false
        override fun write(b: ByteArray, off: Int, len: Int) {
            if (failWrite) throw IOException("synthetic output failure")
            super.write(b,off,len)
        }
        override fun flush() { flushes++; super.flush() }
        override fun close() { closes++; if (failClose) throw IOException("synthetic close failure"); super.close() }
    }

    @Test fun boundedCameraOutputAcceptsExactCapAndClosesDelegateOnce() {
        val raw = CountOutput()
        val cap = RecipeBoundedOutput(raw,4) { true }
        cap.write(1)
        cap.write(byteArrayOf(2,3,4))
        assertEquals(4L,cap.finish(true))
        assertEquals(4L,cap.finish(true))
        cap.close()
        assertEquals(1,raw.closes)
        assertArrayEquals(byteArrayOf(1,2,3,4),raw.toByteArray())
    }

    @Test fun boundedCameraOutputRejectsCapPlusOneBeforeDelegatingAndStaysFailed() {
        val raw = CountOutput()
        val cap = RecipeBoundedOutput(raw,4) { true }
        cap.write(byteArrayOf(1,2,3))
        assertTrue(runCatching { cap.write(byteArrayOf(4,5)) }.isFailure)
        assertTrue(runCatching { cap.write(4) }.isFailure)
        assertNull(cap.finish(true))
        assertNull(cap.finish(true))
        assertEquals(3,raw.size())
        assertEquals(1,raw.closes)
    }

    @Test fun boundedCameraOutputRevocationCannotBeRevivedByLaterCallback() {
        var authority = true
        val raw = CountOutput()
        val cap = RecipeBoundedOutput(raw,4) { authority }
        cap.write(1)
        authority = false
        assertTrue(runCatching { cap.write(2) }.isFailure)
        authority = true
        assertNull(cap.finish(true))
        assertEquals(1,raw.size())
        assertEquals(1,raw.closes)
    }

    @Test fun boundedCameraOutputAbortAndLateWriteCannotProcessOrReopen() {
        val raw = CountOutput()
        val cap = RecipeBoundedOutput(raw,4) { true }
        cap.write(1)
        assertNull(cap.finish(false))
        assertTrue(runCatching { cap.write(2) }.isFailure)
        assertNull(cap.finish(true))
        assertEquals(1,raw.size())
        assertEquals(1,raw.closes)
    }

    @Test fun boundedCameraOutputWriteOrCloseFailureCannotBecomeSuccess() {
        for (writeFailure in listOf(true,false)) {
            val raw = CountOutput().apply { failWrite = writeFailure; failClose = !writeFailure }
            val cap = RecipeBoundedOutput(raw,4) { true }
            val attempt = runCatching { cap.write(byteArrayOf(1,2)) }
            assertEquals(writeFailure,attempt.isFailure)
            assertNull(cap.finish(true))
            assertNull(cap.finish(true))
            assertEquals(1,raw.closes)
        }
    }

    @Test fun boundedCameraOutputFinalAuthorityFailureRemainsStickyAfterClose() {
        var authority = true
        val raw = CountOutput()
        val cap = RecipeBoundedOutput(raw,4) { authority }
        cap.write(1)
        authority = false
        assertNull(cap.finish(true))
        authority = true
        assertNull(cap.finish(true))
        assertEquals(1,raw.closes)
    }

    @Test fun pendingMutationRaceZeroConfirmationCannotDeleteOrRetryVisiblePhoto() {
        val port = FakePort().apply {
            corruptPending = true
            beforeDelete = { pending = false; published = true }
        }
        val ticket = saveTicket()
        val writer = RecipeLocalMediaWriter(port)
        assertEquals(RecipeLocalSaveResult.Unknown(RecipeSaveFailure.PENDING_PROOF),writer.write(ticket) { true })
        assertTrue(port.bytes.isNotEmpty())
        assertTrue(port.published)
        assertEquals(1,port.deletes)
        assertEquals(0,port.finalizes)
        assertEquals(RecipeLocalSaveResult.NotSaved(RecipeSaveFailure.DUPLICATE),writer.write(ticket) { true })
        assertEquals(1,port.deletes)
    }
}
