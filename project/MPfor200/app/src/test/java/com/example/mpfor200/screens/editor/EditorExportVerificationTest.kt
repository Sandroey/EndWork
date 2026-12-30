package com.example.mpfor200.screens.editor

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import org.junit.Assert.*
import org.junit.Test

/** Synthetic stream/decode evidence only; no Android Bitmap, image, device or actual cache access. */
class EditorExportVerificationTest {
    private val uri = "file:///data/user/0/test/cache/edit_123.jpg"
    private val digest = requireNotNull(editorOutputUriDigest(uri))
    private val bytes = byteArrayOf(1,2,3,4,5,6)
    private fun readback(w: Int = 4,h: Int = 3,sampleW: Int = 4,sampleH: Int = 3,jpeg: Boolean = true) =
        EditorDecodedReadback(w,h,sampleW,sampleH,jpeg)

    @Test fun exactDecimalEditorUriGrammarNotAliasesOrTraversal() {
        assertEquals(64,digest.length)
        assertNotNull(editorOutputUriDigest("file:///cache/edit_9223372036854775807.jpg"))
        for (bad in listOf("file:///cache/edit_ab.jpg","file:///cache/edit_12345678901234567890.jpg",
            "file:///cache/../edit_123.jpg","file:///cache/edit_123.jpg?x=1",
            "file:///cache/edit_%31.jpg","content://media/external/images/media/1",
            "file://other/cache/edit_123.jpg")) assertNull(bad,editorOutputUriDigest(bad))
    }

    @Test fun fingerprintExactCapAndRejectExtraByteOrZeroProgress() {
        assertEquals(6L,editorFingerprint(ByteArrayInputStream(bytes),6).count)
        assertTrue(runCatching { editorFingerprint(ByteArrayInputStream(bytes),5) }.isFailure)
        val zero = object : InputStream() {
            override fun read() = 0
            override fun read(b: ByteArray,off: Int,len: Int) = 0
        }
        assertTrue(runCatching { editorFingerprint(zero,6) }.isFailure)
        assertTrue(runCatching { editorFingerprint(ByteArrayInputStream(bytes),6,{false}) }.isFailure)
    }

    @Test fun actualSequenceRequiresTwoMatchingByteReadsAndReadableDimensions() {
        var opens = 0
        var decoded = 0
        val proof = verifiedEditorEvidence(digest,4,3,
            { opens++; ByteArrayInputStream(bytes) },{ decoded++; readback() })
        assertNotNull(proof)
        assertEquals(2,opens)
        assertEquals(1,decoded)
        assertEquals(6L,requireNotNull(proof).byteCount)
        assertEquals(editorFingerprint(ByteArrayInputStream(bytes)).sha256,proof.sha256)
        assertEquals(digest,proof.uriDigest)
        assertEquals("EditorExportProof(redacted)",proof.toString())
    }

    @Test fun changedBytesAfterDecodeAreNotAVerifiedOutput() {
        var opens = 0
        assertNull(verifiedEditorEvidence(digest,4,3,
            { ByteArrayInputStream(if (opens++ == 0) bytes else byteArrayOf(1,2,3,4,5,7)) },
            { readback() }))
    }

    @Test fun actualWrongDimensionsOrNonJpegOrUnreadableSampleAreRejected() {
        for (bad in listOf(readback(w = 5),readback(h = 4096),readback(sampleW = 0),
            readback(sampleW = 513),readback(jpeg = false))) {
            assertNull(verifiedEditorEvidence(digest,4,3,{ ByteArrayInputStream(bytes) },{bad}))
        }
        assertNull(verifiedEditorEvidence(digest,4,3,{ ByteArrayInputStream(bytes) },{null}))
        assertNull(verifiedEditorEvidence(digest,4,null,{ ByteArrayInputStream(bytes) },{readback()}))
    }

    @Test fun expiredAuthorityStopsBeforeAnyReadOrAfterActualDecode() {
        var opens = 0
        assertNull(verifiedEditorEvidence(digest,4,3,{ opens++; ByteArrayInputStream(bytes) },
            {readback()},{false}))
        assertEquals(0,opens)
        var current = true
        assertNull(verifiedEditorEvidence(digest,4,3,{ opens++; ByteArrayInputStream(bytes) },
            { current = false; readback() },{current}))
        assertEquals(1,opens)
    }

    @Test fun noSyntheticReadbackExceptionCanBecomeSuccess() {
        assertNull(verifiedEditorEvidence(digest,4,3,{ throw IOException("synthetic") },{readback()}))
        assertNull(verifiedEditorEvidence(digest,4,3,{ ByteArrayInputStream(bytes) },
            {throw OutOfMemoryError("synthetic")}))
    }

    private class CountOutput : ByteArrayOutputStream() {
        var closes = 0
        var failure = false
        override fun write(b: ByteArray,off: Int,len: Int) {
            if (failure) throw IOException("synthetic")
            super.write(b,off,len)
        }
        override fun close() { closes++; super.close() }
    }

    @Test fun compressionMustActuallySucceedAndStayWithinCap() {
        val out = CountOutput()
        val cap = EditorCappedOutput(out,6)
        cap.write(bytes)
        assertFalse(cap.accepted(false))
        assertTrue(cap.accepted(true))
        cap.close()
        cap.close()
        assertEquals(1,out.closes)
        assertFalse(cap.accepted(true))
    }

    @Test fun oversizeAndZeroOrLateWriteCannotBeAcceptedEvenIfCompressorReportsTrue() {
        val out = CountOutput()
        val cap = EditorCappedOutput(out,6)
        assertFalse(cap.accepted(true))
        cap.write(byteArrayOf(1,2,3,4,5))
        assertTrue(runCatching { cap.write(byteArrayOf(6,7)) }.isFailure)
        assertTrue(runCatching { cap.write(6) }.isFailure)
        assertFalse(cap.accepted(true))
        assertEquals(5,out.size())
        cap.close()
        assertEquals(1,out.closes)
    }

    @Test fun revokedOrFailedOutputIsSticky() {
        for (failWrite in listOf(false,true)) {
            var current = true
            val out = CountOutput().apply { failure = failWrite }
            val cap = EditorCappedOutput(out,6) { current }
            if (!failWrite) current = false
            assertTrue(runCatching { cap.write(bytes) }.isFailure)
            current = true
            out.failure = false
            assertFalse(cap.accepted(true))
            assertTrue(runCatching { cap.write(bytes) }.isFailure)
            cap.close()
            assertEquals(0,out.size())
        }
    }
}
