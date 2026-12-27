package com.example.mpfor200.screens.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.net.Uri
import com.example.mpfor200.agent.consent.CONSENT_JPEG_QUALITY
import com.example.mpfor200.agent.consent.ConsentEncodeResult
import com.example.mpfor200.agent.consent.ConsentImageSourceSyntax
import com.example.mpfor200.agent.consent.ConsentJpegPreparation
import com.example.mpfor200.agent.consent.ConsentJpegPreparationResult
import com.example.mpfor200.agent.consent.ConsentPixelDimensions
import com.example.mpfor200.agent.consent.ConsentPixelEncoder
import com.example.mpfor200.agent.consent.ConsentPreparationFailure
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardOpenOption
import java.util.concurrent.CancellationException

/**
 * A local-only candidate, NOT an authorization or proof of a user's current selection.
 * The future trusted UI must create/consume it only from its matching current picker or
 * editor launch callback. Do not reconstruct it from persisted sessions, arbitrary
 * Intents, model/remote URLs, or historical file strings. There is no production caller
 * in this package and no raw/remote upload entrypoint here.
 */
internal class ConsentLocalImageCandidate private constructor(
    internal val uri: Uri, internal val kind: Kind
) {
    internal enum class Kind { CURRENT_MEDIA_RESULT, CURRENT_EDITOR_RESULT }

    override fun toString() = "ConsentLocalImageCandidate(redacted)"

    companion object {
        /** Syntax fence only; the actual current callback and page proof are a caller obligation. */
        fun currentMediaResult(uri: Uri): ConsentLocalImageCandidate? =
            if (ConsentImageSourceSyntax.isMediaItem(uri.toString()))
                ConsentLocalImageCandidate(uri, Kind.CURRENT_MEDIA_RESULT) else null

        fun currentEditorResult(uri: Uri): ConsentLocalImageCandidate? =
            if (ConsentImageSourceSyntax.editorPath(uri.toString()) != null)
                ConsentLocalImageCandidate(uri, Kind.CURRENT_EDITOR_RESULT) else null
    }
}

internal object AndroidConsentJpegPreparer {
    /**
     * Only after the current user's in-app source selection (and never for text-only).
     * This blocking local work runs on IO; cancellation cannot promise that a framework
     * decoder already running stops instantly, but its late result is never admitted.
     */
    suspend fun prepare(
        context: Context, source: ConsentLocalImageCandidate, stillCurrent: () -> Boolean
    ): ConsentJpegPreparationResult = withContext(Dispatchers.IO) {
        val jobContext = currentCoroutineContext()
        val current = {
            jobContext.ensureActive()
            stillCurrent()
        }

        ConsentJpegPreparation.prepare(
            open = {
                if (!current()) null else when (source.kind) {
                    ConsentLocalImageCandidate.Kind.CURRENT_MEDIA_RESULT -> {
                        // The exact item received from the current trusted selection callback;
                        // no album scans, path lookup, network URI or metadata query.
                        if (!ConsentImageSourceSyntax.isMediaItem(source.uri.toString())) null
                        else context.contentResolver.openInputStream(source.uri)
                    }
                    ConsentLocalImageCandidate.Kind.CURRENT_EDITOR_RESULT -> {
                        val file = checkedCurrentEditorFile(context, source.uri)
                        if (file == null) null
                        else Files.newInputStream(file.toPath(),
                            StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)
                    }
                }
            },
            encoder = ConsentPixelEncoder(::encodeStaticSrgb),
            stillCurrent = current
        )
    }

    private fun checkedCurrentEditorFile(context: Context, uri: Uri): File? {
        val cache = context.cacheDir.absoluteFile
        val path = ConsentImageSourceSyntax.exactEditorPath(uri.toString(),cache.path) ?: return null
        val supplied = File(path)
        val name = supplied.name
        val expected = File(cache, name)
        // Check BOTH the original direct lexical location and the canonical parent. Do not
        // follow a final symlink, and don't trust a file in another cache subdirectory.
        if (supplied.path != expected.path || supplied.parentFile != cache ||
            supplied.canonicalFile.parentFile != cache.canonicalFile ||
            supplied.canonicalFile.name != name || Files.isSymbolicLink(supplied.toPath()) ||
            !Files.isRegularFile(supplied.toPath(), LinkOption.NOFOLLOW_LINKS)) return null
        return supplied
    }

    private class HeaderRejected(val reason: ConsentPreparationFailure) : IOException()

    private fun encodeStaticSrgb(
        sourceBytes: ByteArray, output: java.io.OutputStream, current: () -> Boolean
    ): ConsentEncodeResult {
        var bitmap: Bitmap? = null
        var expected: ConsentPixelDimensions? = null
        var headerFailure: ConsentPreparationFailure? = null
        try {
            if (!current()) return ConsentEncodeResult.Rejected(ConsentPreparationFailure.STALE)
            // ByteBuffer overload is API 28. Decoder sees ONLY the bounded snapshot, not
            // the original resolver/file/EXIF source. Platform orientation is baked into
            // decoded pixels; don't copy original metadata or apply orientation again.
            val raw = ImageDecoder.createSource(ByteBuffer.wrap(sourceBytes))
            val decoded = ImageDecoder.decodeBitmap(raw) { decoder, info, _ ->
                if (!current()) {
                    headerFailure = ConsentPreparationFailure.STALE
                    throw HeaderRejected(ConsentPreparationFailure.STALE)
                }
                if (info.isAnimated) {
                    headerFailure = ConsentPreparationFailure.UNSUPPORTED_IMAGE
                    throw HeaderRejected(ConsentPreparationFailure.UNSUPPORTED_IMAGE)
                }
                val target = ConsentPixelDimensions(info.size.width, info.size.height).targetSize()
                if (target == null) {
                    headerFailure = ConsentPreparationFailure.SOURCE_DIMENSIONS
                    throw HeaderRejected(ConsentPreparationFailure.SOURCE_DIMENSIONS)
                }
                expected = target
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE)
                decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
                decoder.setTargetSize(target.width, target.height)
                decoder.setOnPartialImageListener { false }
            }
            bitmap = decoded
            if (!current()) return ConsentEncodeResult.Rejected(ConsentPreparationFailure.STALE)
            val actual = ConsentPixelDimensions(decoded.width, decoded.height)
            if (actual != expected || !actual.validTarget())
                return ConsentEncodeResult.Rejected(ConsentPreparationFailure.SOURCE_DIMENSIONS)
            // Conservative: reject any alpha-capable decoded bitmap rather than silently
            // compositing transparency or selecting a different background from the preview.
            if (decoded.hasAlpha())
                return ConsentEncodeResult.Rejected(ConsentPreparationFailure.UNSUPPORTED_IMAGE)
            // Exactly one fresh Q92 encode. The bounded OutputStream refuses overflow DURING
            // encoding. There's no quality fallback, metadata copy, or automatic recompress.
            if (!decoded.compress(Bitmap.CompressFormat.JPEG, CONSENT_JPEG_QUALITY, output))
                return ConsentEncodeResult.Rejected(ConsentPreparationFailure.ENCODING_FAILED)
            if (!current()) return ConsentEncodeResult.Rejected(ConsentPreparationFailure.STALE)
            return ConsentEncodeResult.Encoded(actual)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (rejected: HeaderRejected) {
            return ConsentEncodeResult.Rejected(rejected.reason)
        } catch (_: Exception) {
            if (!current()) return ConsentEncodeResult.Rejected(ConsentPreparationFailure.STALE)
            return ConsentEncodeResult.Rejected(headerFailure ?: ConsentPreparationFailure.ENCODING_FAILED)
        } finally {
            bitmap?.recycle()
        }
    }
}
