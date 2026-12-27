package com.example.mpfor200.agent.task

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.os.Build
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer

/** Actual bounded full image decode. Header/URI alone and partial decode are never verification. */
internal object AndroidLocalImageProbe : LocalImageProbe {
    internal data class Decoded(val bitmap: Bitmap,val info: LocalImageInfo)
    override fun inspect(bytes: ByteArray): LocalImageInfo? =
        decode(bytes)?.let { result ->
            try { result.info } finally { result.bitmap.recycle() }
        }

    /** ImageDecoder applies the displayed EXIF orientation; no resizing or EXIF/GPS attribute reads. */
    internal fun decode(bytes: ByteArray,processing: Boolean = false): Decoded? {
        if (bytes.size !in 1..LocalImageDecodeLimits.MAX_ENCODED_BYTES) return null
        var mime = ""
        var headerW = 0
        var headerH = 0
        var bmp: Bitmap? = null
        return try {
            val decoded = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder,info,_ ->
                mime = info.mimeType
                headerW = info.size.width
                headerH = info.size.height
                require(LocalImageDecodeLimits.accepts(bytes.size,headerW,headerH,mime,processing,info.isAnimated))
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.setOnPartialImageListener { false }
            }
            bmp = decoded
            val exact = (decoded.width == headerW && decoded.height == headerH) ||
                (decoded.width == headerH && decoded.height == headerW)
            require(exact && LocalImageDecodeLimits.accepts(bytes.size,decoded.width,decoded.height,mime,processing))
            if (processing) {
                // Only lossless-to-our-pixel-buffer semantics. Don't silently flatten wide gamut,
                // high bit depth or known HDR gain maps into an ordinary sRGB candidate.
                require(decoded.config == Bitmap.Config.ARGB_8888 && decoded.colorSpace?.isSrgb == true)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) require(!decoded.hasGainmap())
                require(!LocalJpegMetadata.hasKnownMultiImageOrHdr(bytes,mime))
            }
            bmp = null
            Decoded(decoded,LocalImageInfo(decoded.width,decoded.height,mime))
        } catch (_: Exception) { null }
        catch (_: OutOfMemoryError) { null }
        finally { bmp?.recycle() }
    }
}

/** Real CPU-only subset. Candidate is a full displayed-resolution PNG, original bytes stay private. */
internal object AndroidLocalImageProcessor : LocalImageProcessor {
    override fun supports(step: LocalToolStep) = LocalPixelOperations.supports(step)
    override fun apply(step: LocalToolStep,input: ByteArray): ByteArray {
        require(LocalPixelOperations.supports(step))
        // Analyze is a readability check (no pseudo-enhancement output).
        if (step.tool == "analyze") {
            requireNotNull(AndroidLocalImageProbe.inspect(input))
            return input
        }
        try {
            val decoded = requireNotNull(AndroidLocalImageProbe.decode(input,processing=true))
            val w = decoded.info.width
            val h = decoded.info.height
            val pixels = try {
                IntArray(w*h).also { decoded.bitmap.getPixels(it,0,w,0,0,w,h) }
            } finally { decoded.bitmap.recycle() }
            if (!LocalPixelOperations.apply(step,pixels,w,h)) return input
            val output = Bitmap.createBitmap(pixels,w,h,Bitmap.Config.ARGB_8888)
            return try {
                val stream = BoundedImageOutput()
                check(output.compress(Bitmap.CompressFormat.PNG,100,stream))
                stream.toByteArray().also { require(it.isNotEmpty()) }
            } finally { output.recycle() }
        } catch (_: OutOfMemoryError) { throw IOException("local_image_memory_limit") }
    }

    private class BoundedImageOutput : ByteArrayOutputStream() {
        override fun write(b: Int) {
            require(size() < LocalImageDecodeLimits.MAX_ENCODED_BYTES)
            super.write(b)
        }
        override fun write(b: ByteArray,off: Int,len: Int) {
            require(len >= 0 && size().toLong()+len <= LocalImageDecodeLimits.MAX_ENCODED_BYTES)
            super.write(b,off,len)
        }
    }
}

/** Conservative JPEG APP header check for known multi-picture/HDR containers on pre-34 decoders. */
internal object LocalJpegMetadata {
    fun hasKnownMultiImageOrHdr(bytes: ByteArray,mime: String): Boolean {
        if (mime != "image/jpeg") return false
        if (bytes.size < 4 || (bytes[0].toInt() and 255) != 255 || (bytes[1].toInt() and 255) != 216) return true
        var i = 2
        while (i < bytes.size-1) {
            if ((bytes[i++].toInt() and 255) != 255) return true
            while (i < bytes.size && (bytes[i].toInt() and 255) == 255) i++
            if (i >= bytes.size) return true
            val marker = bytes[i++].toInt() and 255
            if (marker == 218 || marker == 217) return false // scan data or image end
            if (i+2 > bytes.size) return true
            val length = ((bytes[i].toInt() and 255) shl 8) or (bytes[i+1].toInt() and 255)
            if (length < 2 || i.toLong()+length > bytes.size) return true
            if (marker in 225..239 && !(marker == 225 && length >= 8 &&
                    String(bytes,i+2,6,Charsets.ISO_8859_1) == "Exif\u0000\u0000")) {
                // Inspect known JPEG container markers, not EXIF attribute data (including GPS).
                // Reject known MPF/gain-map/XMP containers instead of losing auxiliary images.
                val header = String(bytes,i+2,length-2,Charsets.ISO_8859_1)
                if (header.contains("MPF\u0000") || header.contains("hdrgm",ignoreCase=true) ||
                    header.contains("gainmap",ignoreCase=true) || header.contains("gain-map",ignoreCase=true) ||
                    header.contains("MotionPhoto",ignoreCase=true) || header.contains("MicroVideo",ignoreCase=true)) return true
            }
            i += length
        }
        return true
    }
}
