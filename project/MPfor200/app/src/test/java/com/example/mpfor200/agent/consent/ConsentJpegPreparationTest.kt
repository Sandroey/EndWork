package com.example.mpfor200.agent.consent

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CancellationException

class ConsentJpegPreparationTest {
    private val size = ConsentPixelDimensions(2, 3)

    /**
     * Marker-only synthetic JPEG fixtures. No actual image, encoder, Android context,
     * media provider, socket, account, or model is used by these tests.
     * The structural validator intentionally isn't a pixel/entropy decoder.
     */
    private fun bytes(vararg data: Int) = ByteArray(data.size) { data[it].toByte() }
    private val soi = bytes(0xff,0xd8)
    private val eoi = bytes(0xff,0xd9)
    private fun seg(marker: Int, payload: ByteArray): ByteArray {
        val len = payload.size + 2
        return bytes(0xff,marker,len ushr 8,len and 255) + payload
    }

    private val jfif = seg(0xe0, bytes(0x4a,0x46,0x49,0x46,0,1,1,0,0,1,0,1,0,0))
    private val quant = seg(0xdb, bytes(0) + ByteArray(64) { 1 })
    private fun huff(table: Int) = bytes(table,1) + ByteArray(15) + bytes(0)
    private val huffman = seg(0xc4, huff(0) + huff(0x10))
    private fun frame(s: ConsentPixelDimensions = size, marker: Int = 0xc0) =
        seg(marker,bytes(8,s.height ushr 8,s.height and 255,s.width ushr 8,s.width and 255,1,1,0x11,0))
    private fun scan(first: Int = 0, last: Int = 63, approx: Int = 0, selector: Int = 0) =
        seg(0xda,bytes(1,1,selector,first,last,approx))
    private fun head(s: ConsentPixelDimensions = size, marker: Int = 0xc0) =
        soi + jfif + quant + frame(s, marker) + huffman
    private fun jpeg(s: ConsentPixelDimensions = size, entropy: ByteArray = bytes(1,2,3)) =
        head(s) + scan() + entropy + eoi
    private fun progressive(afterFirstScan: ByteArray = byteArrayOf()) =
        head(marker=0xc2) + scan(0,0) + bytes(1) + afterFirstScan + scan(1,63) + bytes(2) + eoi

    private fun prepare(raw: ByteArray = bytes(8,9), encoded: ByteArray = jpeg(),
        stillCurrent: () -> Boolean = { true }): ConsentJpegPreparationResult =
        ConsentJpegPreparation.prepare({ ByteArrayInputStream(raw) },
            ConsentPixelEncoder { _, out, _ ->
                out.write(encoded)
                ConsentEncodeResult.Encoded(size)
            }, stillCurrent)

    private fun ready(result: ConsentJpegPreparationResult) =
        (result as? ConsentJpegPreparationResult.Ready ?: error("Expected synthetic ready")).jpeg

    private fun reject(result: ConsentJpegPreparationResult, reason: ConsentPreparationFailure) {
        assertEquals(ConsentJpegPreparationResult.Rejected(reason), result)
    }

    private class GeneratedInput(private val length: Int, private val trigger: () -> Unit = {}) : InputStream() {
        var consumed = 0
            private set
        var reads = 0
            private set
        var closes = 0
            private set
        override fun read(): Int = error("Bulk read required")
        override fun available(): Int = error("Do not trust available()")
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            reads++
            if (consumed == length) return -1
            val n = minOf(len,length-consumed)
            b.fill(9, off, off+n)
            consumed += n
            trigger()
            return n
        }
        override fun close() { closes++ }
    }

    @Test fun preparationOpensReadsEncodesAndClosesExactlyOnce() {
        val input = GeneratedInput(123)
        var opens = 0
        var encodes = 0
        val prepared = ready(ConsentJpegPreparation.prepare(
            { opens++; input },
            ConsentPixelEncoder { raw, out, _ ->
                encodes++
                assertEquals(123,raw.size)
                assertTrue(raw.all { it == 9.toByte() })
                out.write(jpeg())
                ConsentEncodeResult.Encoded(size)
            }, { true }
        ))
        assertEquals(1,opens)
        assertEquals(1,encodes)
        assertEquals(1,input.closes)
        assertEquals(123,input.consumed)
        assertEquals(2,input.reads) // one bulk read, then exactly one EOF observation
        assertEquals(size.width,prepared.width)
        assertEquals(size.height,prepared.height)
        assertArrayEquals(jpeg(),prepared.copyBytes())
    }

    @Test fun frozenBytesHashSizeAndIndependentCopiesMatchThePreviewAndUpload() {
        val mutableEncoderBuffer = jpeg()
        val result = ready(prepare(encoded=mutableEncoderBuffer))
        val approved = result.copyBytes()
        mutableEncoderBuffer.fill(0)
        val previewCopy = result.copyBytes()
        previewCopy.fill(1)
        assertArrayEquals(approved,result.copyBytes())
        assertEquals(approved.size,result.byteCount)
        assertEquals(RemoteConsentPayload.digestBytes(approved),result.sha256)
        assertFalse(result.toString().contains(result.sha256))
    }

    @Test fun freezingRejectsOversizeWrongDimensionsAndInvalidMarkers() {
        assertNull(PreparedConsentJpeg.freeze(bytes(1,2,3),size))
        assertNull(PreparedConsentJpeg.freeze(jpeg(),ConsentPixelDimensions(3,2)))
        assertNull(PreparedConsentJpeg.freeze(jpeg(),ConsentPixelDimensions(0,3)))
        assertNull(PreparedConsentJpeg.freeze(ByteArray(MAX_CONSENT_JPEG_BYTES.toInt()+1),size))
    }

    @Test fun rawExactly32MibAllowedSingleTraversal() {
        val input = GeneratedInput(CONSENT_RAW_SOURCE_LIMIT)
        var opens = 0
        var encodes = 0
        val result = ConsentJpegPreparation.prepare(
            { opens++; input },
            ConsentPixelEncoder { raw, out, _ ->
                encodes++
                assertEquals(CONSENT_RAW_SOURCE_LIMIT,raw.size)
                out.write(jpeg())
                ConsentEncodeResult.Encoded(size)
            }, { true })
        ready(result)
        assertEquals(CONSENT_RAW_SOURCE_LIMIT,input.consumed)
        assertEquals(1,opens)
        assertEquals(1,encodes)
        assertEquals(1,input.closes)
    }

    @Test fun rawOverLimitReadsOnlyCapPlusOneAndNeverEncodes() {
        val input = GeneratedInput(CONSENT_RAW_SOURCE_LIMIT+70000)
        var opens = 0
        var encodes = 0
        val result = ConsentJpegPreparation.prepare({ opens++; input },
            ConsentPixelEncoder { _,_,_ -> encodes++; error("Must not encode") }, { true })
        reject(result,ConsentPreparationFailure.SOURCE_TOO_LARGE)
        assertEquals(CONSENT_RAW_SOURCE_LIMIT+1,input.consumed)
        assertEquals(1,opens)
        assertEquals(0,encodes)
        assertEquals(1,input.closes)
    }

    @Test fun zeroProgressRejectsWithoutLoopOrEncode() {
        var closed = 0
        val input = object : InputStream() {
            override fun read() = 0
            override fun read(b: ByteArray, off: Int, len: Int) = 0
            override fun close() { closed++ }
        }
        reject(ConsentJpegPreparation.prepare({ input },noEncode(),{ true }),
            ConsentPreparationFailure.SOURCE_UNAVAILABLE)
        assertEquals(1,closed)
    }

    @Test fun invalidReadCountAndEmptyOrMissingSourceAreSafeFailures() {
        val bad = object : InputStream() {
            override fun read() = 1
            override fun read(b: ByteArray, off: Int, len: Int) = len+1
        }
        reject(ConsentJpegPreparation.prepare({ bad },noEncode(),{ true }),
            ConsentPreparationFailure.SOURCE_UNAVAILABLE)
        reject(ConsentJpegPreparation.prepare({ null },noEncode(),{ true }),
            ConsentPreparationFailure.SOURCE_UNAVAILABLE)
        reject(ConsentJpegPreparation.prepare({ ByteArrayInputStream(byteArrayOf()) },noEncode(),{ true }),
            ConsentPreparationFailure.SOURCE_UNAVAILABLE)
    }

    @Test fun sourceExceptionClosesAndDoesNotRetryOrLogRawDetails() {
        var opened = 0
        var closed = 0
        val input = object : InputStream() {
            override fun read(): Int = throw IOException("private synthetic path")
            override fun read(b: ByteArray, off: Int, len: Int): Int = throw IOException("private synthetic path")
            override fun close() { closed++ }
        }
        val result = ConsentJpegPreparation.prepare({ opened++; input },noEncode(),{ true })
        reject(result,ConsentPreparationFailure.SOURCE_UNAVAILABLE)
        assertEquals(1,opened)
        assertEquals(1,closed)
        assertFalse(result.toString().contains("private"))
    }

    @Test fun staleBeforeOpenDoesNotTouchSource() {
        var opened = 0
        reject(ConsentJpegPreparation.prepare({ opened++; ByteArrayInputStream(bytes(1)) },
            noEncode(),{ false }),ConsentPreparationFailure.STALE)
        assertEquals(0,opened)
    }

    @Test fun staleDuringReadClosesAndDoesNotEncode() {
        var current = true
        val src = GeneratedInput(100) { current = false }
        reject(ConsentJpegPreparation.prepare({ src },noEncode(),{ current }),
            ConsentPreparationFailure.STALE)
        assertEquals(1,src.closes)
    }

    @Test fun cancellationDuringReadEscapesAndClosesSource() {
        val src = GeneratedInput(100) { throw CancellationException("synthetic") }
        try {
            ConsentJpegPreparation.prepare({ src },noEncode(),{ true })
            fail("Cancellation must escape")
        } catch (_: CancellationException) {
            assertEquals(1,src.closes)
        }
    }

    @Test fun cancellationDuringEncodingEscapesWithoutFallback() {
        val src = GeneratedInput(10)
        var encodes = 0
        try {
            ConsentJpegPreparation.prepare({ src },ConsentPixelEncoder { _,_,_ ->
                encodes++
                throw CancellationException("synthetic")
            },{ true })
            fail("Cancellation must escape")
        } catch (_: CancellationException) {
            assertEquals(1,src.closes)
            assertEquals(1,encodes)
        }
    }

    @Test fun staleDuringOutputWriteOrAfterEncodingRejectsPreparedData() {
        var current = true
        val beforeWrite = ConsentJpegPreparation.prepare({ ByteArrayInputStream(bytes(1)) },
            ConsentPixelEncoder { _,out,_ ->
                current = false
                out.write(jpeg())
                ConsentEncodeResult.Encoded(size)
            },{ current })
        reject(beforeWrite,ConsentPreparationFailure.STALE)
        current = true
        val afterWrite = ConsentJpegPreparation.prepare({ ByteArrayInputStream(bytes(1)) },
            ConsentPixelEncoder { _,out,_ ->
                out.write(jpeg())
                current = false
                ConsentEncodeResult.Encoded(size)
            },{ current })
        reject(afterWrite,ConsentPreparationFailure.STALE)
    }

    @Test fun declaredEncoderFailureAndExceptionNeverRetry() {
        var encodes = 0
        val rejected = ConsentJpegPreparation.prepare({ ByteArrayInputStream(bytes(1)) },
            ConsentPixelEncoder { _,_,_ ->
                encodes++
                ConsentEncodeResult.Rejected(ConsentPreparationFailure.UNSUPPORTED_IMAGE)
            }, { true })
        reject(rejected,ConsentPreparationFailure.UNSUPPORTED_IMAGE)
        assertEquals(1,encodes)
        val thrown = ConsentJpegPreparation.prepare({ ByteArrayInputStream(bytes(1)) },
            ConsentPixelEncoder { _,_,_ ->
                encodes++
                throw IOException("synthetic private")
            }, { true })
        reject(thrown,ConsentPreparationFailure.ENCODING_FAILED)
        assertEquals(2,encodes)
        assertFalse(thrown.toString().contains("private"))
    }

    @Test fun decoderMemoryPressureIsAConservativeFailure() {
        val result = ConsentJpegPreparation.prepare({ ByteArrayInputStream(bytes(1)) },
            ConsentPixelEncoder { _,_,_ -> throw OutOfMemoryError("synthetic only") }, { true })
        reject(result,ConsentPreparationFailure.MEMORY_LIMIT)
    }

    @Test fun outputExactly8MibAcceptedWithoutRecompression() {
        val prefix = head() + scan()
        val total = MAX_CONSENT_JPEG_BYTES.toInt()
        var encodes = 0
        val result = ConsentJpegPreparation.prepare({ ByteArrayInputStream(bytes(9)) },
            ConsentPixelEncoder { _,out,_ ->
                encodes++
                out.write(prefix)
                writeSyntheticEntropy(out,total-prefix.size-eoi.size)
                out.write(eoi)
                ConsentEncodeResult.Encoded(size)
            }, { true })
        assertEquals(total,ready(result).byteCount)
        assertEquals(1,encodes)
    }

    @Test fun outputCapPlusOneRejectedDuringWriteAndStickyIfEncoderSwallows() {
        var encodes = 0
        var refused = false
        var writeAfterRefusalRefused = false
        val result = ConsentJpegPreparation.prepare({ ByteArrayInputStream(bytes(9)) },
            ConsentPixelEncoder { _,out,_ ->
                encodes++
                writeSyntheticEntropy(out,MAX_CONSENT_JPEG_BYTES.toInt())
                try { out.write(1) } catch (_: IOException) { refused = true }
                try { out.write(2) } catch (_: IOException) { writeAfterRefusalRefused = true }
                ConsentEncodeResult.Encoded(size)
            }, { true })
        reject(result,ConsentPreparationFailure.JPEG_TOO_LARGE)
        assertTrue(refused)
        assertTrue(writeAfterRefusalRefused)
        assertEquals(1,encodes)
    }

    @Test fun invalidOrMismatchedEncodedDimensionsAreRejected() {
        val invalid = ConsentJpegPreparation.prepare({ ByteArrayInputStream(bytes(9)) },
            ConsentPixelEncoder { _,out,_ ->
                out.write(jpeg())
                ConsentEncodeResult.Encoded(ConsentPixelDimensions(2561,3))
            },{ true })
        reject(invalid,ConsentPreparationFailure.SOURCE_DIMENSIONS)
        reject(prepare(encoded=jpeg(ConsentPixelDimensions(3,2))),ConsentPreparationFailure.INVALID_JPEG)
    }

    @Test fun sourceHeaderDimensionBoundsAndTargetAreExact() {
        assertEquals(size,size.targetSize())
        assertEquals(ConsentPixelDimensions(2560,1920),ConsentPixelDimensions(4000,3000).targetSize())
        assertEquals(ConsentPixelDimensions(1,2560),ConsentPixelDimensions(1,32768).targetSize())
        assertEquals(ConsentPixelDimensions(2560,2560),ConsentPixelDimensions(10000,10000).targetSize())
        assertNull(ConsentPixelDimensions(32769,1).targetSize())
        assertNull(ConsentPixelDimensions(10000,10001).targetSize())
        assertNull(ConsentPixelDimensions(0,1).targetSize())
        assertNull(ConsentPixelDimensions(Int.MAX_VALUE,Int.MAX_VALUE).targetSize())
    }

    @Test fun exactMediaItemSyntaxRejectsProvidersQueriesAndAliases() {
        for (s in listOf("content://media/external/images/media/1",
            "content://media/external_primary/images/media/987",
            "content://media/01AB-23cd/images/media/9223372036854775807"))
            assertTrue(ConsentImageSourceSyntax.isMediaItem(s))
        for (s in listOf("content://media/external/images/media","content://media/external/images/media/0",
            "content://media/external/images/media/01","content://media/external/images/media/-1",
            "content://media/external/images/media/9223372036854775808",
            "content://media/external/images/media/1?ref=x",
            "content://media/external/images/media/1#x","content://other/external/images/media/1",
            "content://media/external/images/media/%31","content://media/external/images/media/1/",
            "content://media/external/images/thumbnails/1", "content://media/picker/1",
            "file:///cache/edit_1.jpg","https://invalid/image.jpg"))
            assertFalse(ConsentImageSourceSyntax.isMediaItem(s))
        assertTrue(ConsentImageSourceSyntax.isEditorName("edit_1780000000000.jpg"))
        for (name in listOf("edit_.jpg","edit_-1.jpg","../edit_1.jpg","edit_1.JPG","edit_1.jpg.exe",
            "photo.jpg","edit_1.jpg/","edit_12345678901234567890.jpg"))
            assertFalse(ConsentImageSourceSyntax.isEditorName(name))
    }

    @Test fun exactEditorFileSyntaxAllowsOnlyDirectCanonicalShapeForActualAdapter() {
        val root = "/synthetic/app/cache"
        val good = "file:///synthetic/app/cache/edit_1.jpg"
        assertEquals(root+"/edit_1.jpg",ConsentImageSourceSyntax.exactEditorPath(good,root))
        for (raw in listOf("file:///synthetic/app/cache/sub/edit_1.jpg",
            "file:///synthetic/app/other/edit_1.jpg","file:///synthetic/app/cache/../cache/edit_1.jpg",
            "file:///synthetic/app/cache/edit_%31.jpg","file:///synthetic/app/cache/edit_1.jpg?x=1",
            "file:///synthetic/app/cache/edit_1.jpg#x","file://host/synthetic/app/cache/edit_1.jpg",
            "file:/synthetic/app/cache/edit_1.jpg","file:///synthetic/app/cache//edit_1.jpg",
            "content://media/external/images/media/1","https://invalid/edit_1.jpg"))
            assertNull(ConsentImageSourceSyntax.exactEditorPath(raw,root))
    }

    @Test fun jpegRequiresExactSoiEoiAndNoTrailingOrConcatenatedBytes() {
        assertTrue(ConsentJpegStructure.valid(jpeg(),size))
        for (b in listOf(jpeg().drop(1).toByteArray(),jpeg().dropLast(1).toByteArray(),
            jpeg()+bytes(0),jpeg()+jpeg(),soi+eoi,soi+frame()+eoi))
            assertFalse(ConsentJpegStructure.valid(b,size))
    }

    @Test fun jpegRejectsEveryUnknownAppCommentOrSourceMetadata() {
        for (marker in 0xe1..0xef) {
            assertFalse(ConsentJpegStructure.valid(soi+seg(marker,bytes(1,2))+jpeg().drop(2).toByteArray(),size))
        }
        assertFalse(ConsentJpegStructure.valid(soi+seg(0xfe,bytes(1,2))+jpeg().drop(2).toByteArray(),size))
    }

    @Test fun jfifIsTheOnlyAllowedExactThumbnailFreeApplicationHeader() {
        val after = quant+frame()+huffman+scan()+bytes(1)+eoi
        assertTrue(ConsentJpegStructure.valid(soi+after,size)) // JFIF is optional
        assertFalse(ConsentJpegStructure.valid(soi+jfif+jfif+after,size))
        val thumb = jfif.clone().also { it[it.size-2]=1 }
        assertFalse(ConsentJpegStructure.valid(soi+thumb+after,size))
        val notJfif = jfif.clone().also { it[4]=0 }
        assertFalse(ConsentJpegStructure.valid(soi+notJfif+after,size))
        assertFalse(ConsentJpegStructure.valid(soi+quant+frame()+jfif+huffman+scan()+bytes(1)+eoi,size))
    }

    @Test fun multiScanMetadataAndEvenLateCommentsAreRejected() {
        assertTrue(ConsentJpegStructure.valid(progressive(),size))
        assertFalse(ConsentJpegStructure.valid(progressive(seg(0xe1,bytes(1,2))),size))
        assertFalse(ConsentJpegStructure.valid(progressive(seg(0xed,bytes(1,2))),size))
        assertFalse(ConsentJpegStructure.valid(progressive(seg(0xfe,bytes(1,2))),size))
        assertFalse(ConsentJpegStructure.valid(head()+scan()+bytes(1)+seg(0xe1,bytes(1))+eoi,size))
    }

    @Test fun entropyStuffingRestartAndScanStructureAreChecked() {
        assertTrue(ConsentJpegStructure.valid(jpeg(entropy=bytes(1,0xff,0,2)),size))
        val dri = seg(0xdd,bytes(0,1))
        assertTrue(ConsentJpegStructure.valid(head()+dri+scan()+bytes(1,0xff,0xd0,2)+eoi,size))
        assertFalse(ConsentJpegStructure.valid(jpeg(entropy=byteArrayOf()),size))
        assertFalse(ConsentJpegStructure.valid(jpeg(entropy=bytes(1,0xff,0xff,0,2)),size))
        assertFalse(ConsentJpegStructure.valid(jpeg(entropy=bytes(1,0xff,0xd0,2)),size))
        assertFalse(ConsentJpegStructure.valid(head()+dri+scan()+bytes(1,0xff,0xd3,2)+eoi,size))
        assertFalse(ConsentJpegStructure.valid(head()+scan()+bytes(1)+scan()+bytes(2)+eoi,size))
        assertFalse(ConsentJpegStructure.valid(head(marker=0xc2)+scan(1,63)+bytes(1)+eoi,size))
    }

    @Test fun frameSegmentLengthsAndRequiredTablesAreValidated() {
        for (s in listOf(ConsentPixelDimensions(0,3),ConsentPixelDimensions(3,0),
            ConsentPixelDimensions(2561,3),ConsentPixelDimensions(3,2561)))
            assertFalse(ConsentJpegStructure.valid(jpeg(s),size))
        assertFalse(ConsentJpegStructure.valid(soi+quant+frame()+scan()+bytes(1)+eoi,size))
        assertFalse(ConsentJpegStructure.valid(soi+frame()+huffman+scan()+bytes(1)+eoi,size))
        assertFalse(ConsentJpegStructure.valid(head()+scan(selector=0x44)+bytes(1)+eoi,size))
        assertFalse(ConsentJpegStructure.valid(head()+bytes(0xff,0xda,0,1)+eoi,size))
        assertFalse(ConsentJpegStructure.valid(head()+bytes(0xff,0xda,0xff,0xff)+eoi,size))
        val zeroQuant = seg(0xdb,bytes(0)+ByteArray(64))
        assertFalse(ConsentJpegStructure.valid(soi+zeroQuant+frame()+huffman+scan()+bytes(1)+eoi,size))
        val badHuff = seg(0xc4,bytes(0,3)+ByteArray(15)+bytes(1,2,3))
        assertFalse(ConsentJpegStructure.valid(soi+quant+frame()+badHuff+scan()+bytes(1)+eoi,size))
    }

    private fun noEncode() = ConsentPixelEncoder { _,_,_ -> error("Should not encode") }

    private fun writeSyntheticEntropy(out: OutputStream, count: Int) {
        var remaining = count
        val block = ByteArray(65536) { 1 }
        while (remaining > 0) {
            val n = minOf(remaining,block.size)
            out.write(block,0,n)
            remaining -= n
        }
    }
}
