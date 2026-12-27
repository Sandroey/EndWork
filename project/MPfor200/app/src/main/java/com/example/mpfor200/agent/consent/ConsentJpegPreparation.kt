package com.example.mpfor200.agent.consent

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import java.util.concurrent.CancellationException

internal const val CONSENT_RAW_SOURCE_LIMIT = 32 * 1024 * 1024
internal const val CONSENT_SOURCE_EDGE_LIMIT = 32768
internal const val CONSENT_SOURCE_PIXEL_LIMIT = 100_000_000L
internal const val CONSENT_JPEG_EDGE_LIMIT = 2560
internal const val CONSENT_JPEG_QUALITY = 92

internal data class ConsentPixelDimensions(val width: Int, val height: Int) {
    fun validSource(): Boolean = width in 1..CONSENT_SOURCE_EDGE_LIMIT &&
        height in 1..CONSENT_SOURCE_EDGE_LIMIT &&
        width.toLong() * height <= CONSENT_SOURCE_PIXEL_LIMIT

    fun validTarget(): Boolean = width in 1..CONSENT_JPEG_EDGE_LIMIT &&
        height in 1..CONSENT_JPEG_EDGE_LIMIT

    /** Preserve aspect ratio, never upscale, and bound either axis before decoding. */
    fun targetSize(): ConsentPixelDimensions? {
        if (!validSource()) return null
        val edge = maxOf(width, height)
        if (edge <= CONSENT_JPEG_EDGE_LIMIT) return this
        return ConsentPixelDimensions(
            (width.toLong() * CONSENT_JPEG_EDGE_LIMIT / edge).toInt().coerceAtLeast(1),
            (height.toLong() * CONSENT_JPEG_EDGE_LIMIT / edge).toInt().coerceAtLeast(1)
        )
    }
}

/** Only the existing, concrete MediaStore image item shape is accepted, never an album/provider URL. */
internal object ConsentImageSourceSyntax {
    private val mediaItem = Regex(
        "content://media/(external|external_primary|[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4})/images/media/([1-9][0-9]{0,18})"
    )
    private val editorName = Regex("edit_[0-9]{1,19}\\.jpg")

    fun isMediaItem(raw: String): Boolean = mediaItem.matchEntire(raw)?.groupValues?.get(2)
        ?.toLongOrNull()?.let { it > 0 } == true

    fun isEditorName(name: String): Boolean = editorName.matches(name)

    /** Reject URI aliases, encoded paths, traversal, authority, query and fragment. */
    fun editorPath(raw: String): String? {
        if (raw.length > 1024 || raw.any { it.isISOControl() }) return null
        val parsed = try { URI(raw) } catch (_: Exception) { return null }
        val path = parsed.path ?: return null
        if (parsed.scheme != "file" || parsed.rawAuthority != null || parsed.rawQuery != null ||
            parsed.rawFragment != null || parsed.rawPath != path || !path.startsWith("/") ||
            path.contains('\\') || path.split('/').drop(1).any { it.isEmpty() || it == "." || it == ".." } ||
            raw != "file://" + path || !isEditorName(path.substringAfterLast('/'))) return null
        return path
    }

    /** Direct lexical app cache child only; Android adapter additionally checks filesystem. */
    fun exactEditorPath(raw: String, cachePath: String): String? {
        val path = editorPath(raw) ?: return null
        if (!cachePath.startsWith("/") || cachePath.endsWith("/")) return null
        return path.takeIf { it == cachePath + "/" + path.substringAfterLast('/') }
    }
}

internal enum class ConsentPreparationFailure {
    STALE, SOURCE_UNAVAILABLE, SOURCE_TOO_LARGE, SOURCE_DIMENSIONS,
    UNSUPPORTED_IMAGE, ENCODING_FAILED, JPEG_TOO_LARGE, INVALID_JPEG, MEMORY_LIMIT
}

internal sealed interface ConsentJpegPreparationResult {
    class Ready(val jpeg: PreparedConsentJpeg) : ConsentJpegPreparationResult {
        override fun toString() = "ConsentJpegPreparationResult.Ready"
    }

    data class Rejected(val reason: ConsentPreparationFailure) : ConsentJpegPreparationResult
}

/** Owned immutable byte snapshot, independent of the URI, source file and encoder's mutable buffer. */
internal class PreparedConsentJpeg private constructor(
    private val encoded: ByteArray, val width: Int, val height: Int, val sha256: String
) {
    val byteCount: Int get() = encoded.size
    fun copyBytes(): ByteArray = encoded.clone()
    override fun toString() = "PreparedConsentJpeg(bytes=" + byteCount + ")"

    companion object {
        internal fun freeze(bytes: ByteArray, size: ConsentPixelDimensions): PreparedConsentJpeg? {
            // Clone before validating to prevent a mutable encoder buffer from changing the proof.
            if (bytes.size !in 1..MAX_CONSENT_JPEG_BYTES.toInt() || !size.validTarget()) return null
            val owned = bytes.clone()
            if (!ConsentJpegStructure.valid(owned, size)) return null
            return PreparedConsentJpeg(owned, size.width, size.height, RemoteConsentPayload.digestBytes(owned))
        }
    }
}

internal sealed interface ConsentEncodeResult {
    data class Encoded(val size: ConsentPixelDimensions) : ConsentEncodeResult
    data class Rejected(val reason: ConsentPreparationFailure) : ConsentEncodeResult
}

/** Production encoder receives only the one bounded snapshot; no resolver or source URI is supplied. */
internal fun interface ConsentPixelEncoder {
    fun encode(source: ByteArray, output: OutputStream, stillCurrent: () -> Boolean): ConsentEncodeResult
}

private class PreparationStopped(val reason: ConsentPreparationFailure) : IOException()

/**
 * Grow no larger than maxBytes, and check before every write. The failure is sticky in
 * case a native encoder catches an OutputStream exception and returns normally.
 */
private class BoundedConsentBuffer(
    private val maxBytes: Int, private val overflow: ConsentPreparationFailure,
    private val stillCurrent: () -> Boolean
) : OutputStream() {
    private var buffer = ByteArray(minOf(8192, maxBytes))
    private var count = 0
    var stopReason: ConsentPreparationFailure? = null
        private set

    private fun stop(reason: ConsentPreparationFailure): Nothing {
        val first = stopReason ?: reason
        stopReason = first
        throw PreparationStopped(first)
    }

    private fun reserve(length: Int) {
        stopReason?.let { throw PreparationStopped(it) }
        if (!stillCurrent()) stop(ConsentPreparationFailure.STALE)
        if (length > maxBytes - count) stop(overflow)
        val required = count + length
        if (required > buffer.size) {
            val capacity = maxOf(required, minOf(buffer.size * 2, maxBytes))
            buffer = buffer.copyOf(capacity)
        }
    }

    override fun write(value: Int) {
        reserve(1)
        buffer[count++] = value.toByte()
    }

    override fun write(bytes: ByteArray, offset: Int, length: Int) {
        if (offset < 0 || length < 0 || offset > bytes.size - length) throw IndexOutOfBoundsException()
        reserve(length)
        bytes.copyInto(buffer, count, offset, offset + length)
        count += length
    }

    override fun flush() {
        reserve(0)
    }

    /** A new exact-length array; the accumulator no longer retains its backing bytes. */
    fun finish(): ByteArray {
        reserve(0)
        val result = buffer.copyOf(count)
        buffer = ByteArray(0)
        count = 0
        return result
    }
}

internal object ConsentJpegPreparation {
    /**
     * Exactly one open and one stream traversal. Read at most raw cap + 1, don't rely on
     * metadata length or available(), reject zero progress, close even on cancellation.
     * Encoder is invoked no more than once and sees the immutable-in-this-operation raw
     * snapshot. Only the new bounded JPEG is retained, never the raw source or location.
     */
    fun prepare(
        open: () -> InputStream?, encoder: ConsentPixelEncoder, stillCurrent: () -> Boolean
    ): ConsentJpegPreparationResult {
        return try {
            requireCurrent(stillCurrent)
            val raw = readSource(open, stillCurrent)
            requireCurrent(stillCurrent)
            if (raw.isEmpty()) return rejected(ConsentPreparationFailure.SOURCE_UNAVAILABLE)
            val out = BoundedConsentBuffer(MAX_CONSENT_JPEG_BYTES.toInt(),
                ConsentPreparationFailure.JPEG_TOO_LARGE, stillCurrent)
            val encoded = try {
                encoder.encode(raw, out, stillCurrent)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (stopped: PreparationStopped) {
                return rejected(stopped.reason)
            } catch (_: Exception) {
                requireCurrent(stillCurrent)
                return rejected(out.stopReason ?: ConsentPreparationFailure.ENCODING_FAILED)
            }
            requireCurrent(stillCurrent)
            out.stopReason?.let { return rejected(it) }
            val size = when (encoded) {
                is ConsentEncodeResult.Rejected -> return rejected(encoded.reason)
                is ConsentEncodeResult.Encoded -> encoded.size
            }
            if (!size.validTarget()) return rejected(ConsentPreparationFailure.SOURCE_DIMENSIONS)
            val prepared = PreparedConsentJpeg.freeze(out.finish(), size)
                ?: return rejected(ConsentPreparationFailure.INVALID_JPEG)
            requireCurrent(stillCurrent)
            ConsentJpegPreparationResult.Ready(prepared)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (stopped: PreparationStopped) {
            rejected(stopped.reason)
        } catch (_: OutOfMemoryError) {
            // Decoder/codec working memory is framework-dependent; do not promise a heap bound.
            rejected(ConsentPreparationFailure.MEMORY_LIMIT)
        } catch (_: Exception) {
            rejected(ConsentPreparationFailure.SOURCE_UNAVAILABLE)
        }
    }

    private fun readSource(open: () -> InputStream?, current: () -> Boolean): ByteArray {
        val sink = BoundedConsentBuffer(CONSENT_RAW_SOURCE_LIMIT,
            ConsentPreparationFailure.SOURCE_TOO_LARGE, current)
        requireCurrent(current)
        val stream = open() ?: throw PreparationStopped(ConsentPreparationFailure.SOURCE_UNAVAILABLE)
        stream.use {
            val chunk = ByteArray(64 * 1024)
            var readTotal = 0
            while (true) {
                requireCurrent(current)
                val requested = minOf(chunk.size, CONSENT_RAW_SOURCE_LIMIT - readTotal + 1)
                val got = it.read(chunk, 0, requested)
                requireCurrent(current)
                if (got == -1) break
                if (got !in 1..requested)
                    throw PreparationStopped(ConsentPreparationFailure.SOURCE_UNAVAILABLE)
                sink.write(chunk, 0, got)
                readTotal += got
            }
        }
        return sink.finish()
    }

    private fun requireCurrent(current: () -> Boolean) {
        if (!current()) throw PreparationStopped(ConsentPreparationFailure.STALE)
    }

    private fun rejected(reason: ConsentPreparationFailure) = ConsentJpegPreparationResult.Rejected(reason)
}

/**
 * Structural check of a freshly encoded JPEG, not a substitute for decoding an untrusted
 * JPEG or a proof that its visual content is harmless. Scan the ENTIRE container, including
 * all entropy-coded scans and markers following SOS. Only marker types needed by an
 * ordinary 8-bit Huffman sequential/progressive JPEG are accepted. APP0 must be exactly
 * a thumbnail-free JFIF header; every other APP/COM/extension is rejected.
 */
internal object ConsentJpegStructure {
    fun valid(bytes: ByteArray, expected: ConsentPixelDimensions): Boolean {
        if (!expected.validTarget() || bytes.size !in 4..MAX_CONSENT_JPEG_BYTES.toInt() ||
            u(bytes, 0) != 0xff || u(bytes, 1) != 0xd8) return false

        var i = 2
        var inScan = false
        var scanHasData = false
        var marker = -1
        var scanCount = 0
        var restartInterval = 0
        var nextRestart = 0
        var jfif = false
        var frame = 0
        val components = LinkedHashMap<Int, Int>() // component ID -> quantization table
        val scanned = mutableSetOf<Int>()
        val dcStarted = mutableSetOf<Int>()
        var quantTables = 0
        var dcTables = 0
        var acTables = 0

        while (i < bytes.size) {
            if (inScan) {
                var found = false
                while (i < bytes.size) {
                    if (u(bytes, i++) != 0xff) {
                        scanHasData = true
                        continue
                    }
                    val afterFirst = i
                    while (i < bytes.size && u(bytes, i) == 0xff) i++
                    if (i >= bytes.size) return false
                    marker = u(bytes, i++)
                    if (marker == 0) {
                        // An entropy FF must be byte-stuffed exactly once.
                        if (i - afterFirst != 1) return false
                        scanHasData = true
                        continue
                    }
                    if (marker in 0xd0..0xd7) {
                        if (restartInterval == 0 || !scanHasData || marker != 0xd0 + nextRestart)
                            return false
                        nextRestart = (nextRestart + 1) % 8
                        scanHasData = false
                        continue
                    }
                    if (!scanHasData) return false
                    inScan = false
                    found = true
                    break
                }
                if (!found) return false
            } else {
                if (u(bytes, i++) != 0xff) return false
                while (i < bytes.size && u(bytes, i) == 0xff) i++
                if (i >= bytes.size) return false
                marker = u(bytes, i++)
            }

            if (marker == 0xd9) {
                return i == bytes.size && frame != 0 && scanCount > 0 &&
                    if (frame == 0xc0) scanned == components.keys else dcStarted == components.keys
            }
            if (marker == 0xd8 || marker == 0 || marker in 0xd0..0xd7) return false
            if (i > bytes.size - 2) return false
            val length = word(bytes, i)
            if (length < 2 || length > bytes.size - i) return false
            val start = i + 2
            val end = i + length
            val payload = length - 2

            when (marker) {
                0xe0 -> {
                    if (jfif || frame != 0 || scanCount != 0 || payload != 14 ||
                        u(bytes,start) != 0x4a || u(bytes,start+1) != 0x46 ||
                        u(bytes,start+2) != 0x49 || u(bytes,start+3) != 0x46 ||
                        u(bytes,start+4) != 0 || u(bytes,start+5) != 1 ||
                        u(bytes,start+6) !in 0..2 || u(bytes,start+7) !in 0..2 ||
                        word(bytes,start+8) == 0 || word(bytes,start+10) == 0 ||
                        u(bytes,start+12) != 0 || u(bytes,start+13) != 0) return false
                    jfif = true
                }
                0xc0, 0xc2 -> {
                    if (frame != 0 || scanCount != 0 || payload < 6 || u(bytes,start) != 8 ||
                        word(bytes,start+1) != expected.height || word(bytes,start+3) != expected.width)
                        return false
                    val n = u(bytes,start+5)
                    if (n !in setOf(1,3) || payload != 6 + 3*n) return false
                    var at = start + 6
                    repeat(n) {
                        val id = u(bytes,at)
                        val sampling = u(bytes,at+1)
                        val table = u(bytes,at+2)
                        if (id in components || sampling ushr 4 !in 1..4 ||
                            sampling and 15 !in 1..4 || table !in 0..3) return false
                        components[id] = table
                        at += 3
                    }
                    frame = marker
                }
                0xdb -> {
                    var at = start
                    if (at == end) return false
                    while (at < end) {
                        val table = u(bytes,at++)
                        // Fresh 8-bit Q92 JPEG only, so no 16-bit quantization tables.
                        if (table !in 0..3 || end - at < 64) return false
                        repeat(64) { if (u(bytes,at++) == 0) return false }
                        quantTables = quantTables or (1 shl table)
                    }
                }
                0xc4 -> {
                    var at = start
                    if (at == end) return false
                    while (at < end) {
                        if (end - at < 17) return false
                        val table = u(bytes,at++)
                        val kind = table ushr 4
                        val id = table and 15
                        if (kind !in 0..1 || id !in 0..3) return false
                        var symbols = 0
                        var slots = 1
                        repeat(16) {
                            val count = u(bytes,at++)
                            slots = slots * 2 - count
                            if (slots < 0) return false
                            symbols += count
                        }
                        if (symbols !in 1..256 || end - at < symbols) return false
                        at += symbols
                        if (kind == 0) dcTables = dcTables or (1 shl id)
                        else acTables = acTables or (1 shl id)
                    }
                }
                0xdd -> {
                    if (payload != 2) return false
                    restartInterval = word(bytes,start)
                }
                0xda -> {
                    if (frame == 0 || payload < 4) return false
                    val n = u(bytes,start)
                    if (n !in 1..components.size || payload != 4 + 2*n) return false
                    val ids = mutableSetOf<Int>()
                    val selectors = mutableListOf<Int>()
                    var at = start + 1
                    repeat(n) {
                        val id = u(bytes,at++)
                        val selection = u(bytes,at++)
                        val quant = components[id] ?: return false
                        if (!ids.add(id) || selection ushr 4 !in 0..3 ||
                            selection and 15 !in 0..3 || quantTables and (1 shl quant) == 0)
                            return false
                        selectors.add(selection)
                    }
                    val first = u(bytes,at++)
                    val last = u(bytes,at++)
                    val approx = u(bytes,at)
                    val high = approx ushr 4
                    val low = approx and 15
                    if (frame == 0xc0) {
                        if (first != 0 || last != 63 || approx != 0 || ids.any { it in scanned })
                            return false
                        scanned.addAll(ids)
                    } else {
                        if (first !in 0..63 || last !in first..63 || low > 13 || high > 13 ||
                            (high != 0 && high != low + 1) || (first == 0 && last != 0) ||
                            (first != 0 && n != 1)) return false
                        if (first == 0 && high == 0) {
                            if (ids.any { it in dcStarted }) return false
                            dcStarted.addAll(ids)
                        } else if (ids.any { it !in dcStarted }) return false
                    }
                    for (selection in selectors) {
                        val needDc = frame == 0xc0 || (first == 0 && high == 0)
                        val needAc = frame == 0xc0 || first != 0
                        if (needDc && dcTables and (1 shl (selection ushr 4)) == 0) return false
                        if (needAc && acTables and (1 shl (selection and 15)) == 0) return false
                    }
                    scanCount++
                    inScan = true
                    scanHasData = false
                    nextRestart = 0
                }
                // No EXIF/XMP/ICC/IPTC/comments, application-private extensions, alternate frame
                // encodings, or metadata anywhere in the container (including between scans).
                else -> return false
            }
            i = end
        }
        return false
    }

    private fun u(bytes: ByteArray, i: Int) = bytes[i].toInt() and 255
    private fun word(bytes: ByteArray, i: Int) = (u(bytes,i) shl 8) or u(bytes,i+1)
}
