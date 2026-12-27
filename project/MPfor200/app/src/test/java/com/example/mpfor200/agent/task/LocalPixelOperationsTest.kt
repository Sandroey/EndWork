package com.example.mpfor200.agent.task

import org.junit.Assert.*
import org.junit.Test

class LocalPixelOperationsTest {
    private fun gray(v: Int) = (255 shl 24) or (v shl 16) or (v shl 8) or v
    private fun denied(block: ()->Unit) {
        try { block(); fail("expected fail closed") } catch (_: IllegalArgumentException) {}
    }
    @Test fun boundedDecodeRejectsOversizeAnimatedAndUnknownMime() {
        assertTrue(LocalImageDecodeLimits.accepts(1000,4000,3000,"image/jpeg",processing=true))
        assertTrue(LocalImageDecodeLimits.accepts(1000,5000,4000,"image/png"))
        assertFalse(LocalImageDecodeLimits.accepts(1000,5000,4000,"image/png",processing=true))
        assertFalse(LocalImageDecodeLimits.accepts(1000,100000,10,"image/jpeg"))
        assertFalse(LocalImageDecodeLimits.accepts(1000,Int.MAX_VALUE,Int.MAX_VALUE,"image/jpeg"))
        assertFalse(LocalImageDecodeLimits.accepts(1000,100,100,"image/webp",animated=true))
        assertFalse(LocalImageDecodeLimits.accepts(1000,100,100,"image/heif"))
        assertFalse(LocalImageDecodeLimits.accepts(Int.MAX_VALUE,100,100,"image/jpeg"))
    }
    @Test fun exposureAndWarmFilterAreRepeatableBoundedAndDoNotChangeDimensions() {
        val pixels=IntArray(9) { gray(75) }; val copy=pixels.clone()
        val exposure=LocalToolStep("auto_exposure",mapOf("target_luma" to 0.45))
        assertTrue(LocalPixelOperations.apply(exposure,pixels,3,3))
        assertTrue(LocalPixelOperations.apply(exposure,copy,3,3))
        assertArrayEquals(pixels,copy)
        assertTrue((pixels[0] and 255)>75)
        val warm=LocalToolStep("apply_filter",mapOf("style" to "warm","strength" to 0.8))
        assertTrue(LocalPixelOperations.apply(warm,pixels,3,3))
        assertEquals(9,pixels.size)
        assertTrue(pixels.all { it ushr 24 == 255 && ((it shr 16) and 255) > (it and 255) })
    }
    @Test fun lightDenoiseAndSharpenPreserveBorderAndHaveBoundedLocalEffect() {
        val source=IntArray(9){ gray(100) }.also { it[4]=gray(112) }
        val smoothed=source.clone()
        assertTrue(LocalPixelOperations.apply(LocalToolStep("denoise",mapOf("level" to 2)),smoothed,3,3))
        assertTrue((smoothed[4] and 255) in 101..111)
        val sharper=source.clone()
        assertTrue(LocalPixelOperations.apply(LocalToolStep("sharpen",mapOf("amount" to 0.6)),sharper,3,3))
        assertTrue((sharper[4] and 255) in 113..128)
        (0..8).filter { it != 4 }.forEach { assertEquals(source[it],smoothed[it]); assertEquals(source[it],sharper[it]) }
    }
    @Test fun unsupportedOrMalformedToolCannotModifyPixelsAndAnalyzeIsNoOp() {
        val pixels=IntArray(4){ gray(100) }; val before=pixels.clone()
        assertFalse(LocalPixelOperations.apply(LocalToolStep("analyze"),pixels,2,2))
        assertFalse(LocalPixelOperations.apply(LocalToolStep("apply_filter",mapOf("style" to "original")),pixels,2,2))
        listOf(LocalToolStep("jimeng_polish"),LocalToolStep("auto_filter_local"),LocalToolStep("clahe"),
            LocalToolStep("denoise",mapOf("level" to 9)),LocalToolStep("apply_filter",mapOf("style" to "unknown")))
            .forEach {
                assertFalse(LocalPixelOperations.supports(it))
                denied { LocalPixelOperations.apply(it,pixels,2,2) }
            }
        assertArrayEquals(before,pixels)
        denied { LocalPixelOperations.apply(LocalToolStep("analyze"),pixels,3,2) }
    }
    @Test fun knownJpegMultiPictureOrHdrHeadersAreNotFlattened() {
        fun jpegApp(marker: Int,payload: String): ByteArray {
            val data=payload.toByteArray(Charsets.ISO_8859_1)
            val len=data.size+2
            return byteArrayOf(-1,-40,-1,marker.toByte(),(len shr 8).toByte(),len.toByte()) + data + byteArrayOf(-1,-38)
        }
        assertTrue(LocalJpegMetadata.hasKnownMultiImageOrHdr(jpegApp(226,"MPF\u0000payload"),"image/jpeg"))
        assertTrue(LocalJpegMetadata.hasKnownMultiImageOrHdr(jpegApp(225,"xmp hdrgm:GainMap"),"image/jpeg"))
        assertTrue(LocalJpegMetadata.hasKnownMultiImageOrHdr(jpegApp(225,"xmp MotionPhoto=1"),"image/jpeg"))
        assertFalse(LocalJpegMetadata.hasKnownMultiImageOrHdr(jpegApp(224,"JFIF\u0000sample"),"image/jpeg"))
        assertTrue(LocalJpegMetadata.hasKnownMultiImageOrHdr(byteArrayOf(-1,-40,-1,-31,0,20),"image/jpeg"))
    }
}
