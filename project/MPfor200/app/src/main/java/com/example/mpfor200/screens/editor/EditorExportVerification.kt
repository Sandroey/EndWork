package com.example.mpfor200.screens.editor

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.example.mpfor200.agent.consent.ConsentImageSourceSyntax
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.CancellationException

internal const val EDITOR_EXPORT_MAX_BYTES = 32L * 1024 * 1024
internal const val EDITOR_EXPORT_EDGE = 2560
private const val EDITOR_READBACK_EDGE = 512

/** Redacted identity of the exact private output and actual readable JPEG bytes. No URI/pixels. */
internal data class EditorExportProof(
    val uriDigest: String,val sha256: String,val byteCount: Long,val width: Int,val height: Int
) {
    fun valid(): Boolean = uriDigest.matches(Regex("[0-9a-f]{64}")) &&
        sha256.matches(Regex("[0-9a-f]{64}")) && byteCount in 4L..EDITOR_EXPORT_MAX_BYTES &&
        width in 1..EDITOR_EXPORT_EDGE && height in 1..EDITOR_EXPORT_EDGE
    override fun toString() = "EditorExportProof(redacted)"
}

internal data class EditorDecodedReadback(
    val width: Int,val height: Int,val sampleWidth: Int,val sampleHeight: Int,val jpeg: Boolean
)
internal data class EditorFileFingerprint(val count: Long,val sha256: String) {
    override fun toString() = "EditorFileFingerprint(redacted)"
}

private fun ByteArray.hexDigest(): String = joinToString("") {
    val n = it.toInt() and 255
    "0123456789abcdef"[n ushr 4].toString() + "0123456789abcdef"[n and 15]
}

/** This validates syntax only; callers independently bind the exact current editor return. */
internal fun editorOutputUriDigest(raw: String): String? {
    if (ConsentImageSourceSyntax.editorPath(raw) == null) return null
    return MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8)).hexDigest()
}

/** Streaming bounded read. No in-memory full image bytes or available() assumption. */
internal fun editorFingerprint(input: InputStream,limit: Long = EDITOR_EXPORT_MAX_BYTES,
                               current: () -> Boolean = { true }): EditorFileFingerprint {
    require(limit in 1L..EDITOR_EXPORT_MAX_BYTES)
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    var count = 0L
    while (true) {
        if (!current()) throw IOException("Editor output stopped")
        val max = minOf(buffer.size.toLong(),limit - count + 1).toInt()
        val read = input.read(buffer,0,max)
        if (read == -1) break
        if (read <= 0 || count + read > limit) throw IOException("Invalid bounded editor output")
        if (!current()) throw IOException("Editor output stopped")
        digest.update(buffer,0,read)
        count += read
    }
    if (!current()) throw IOException("Editor output stopped")
    return EditorFileFingerprint(count,digest.digest().hexDigest())
}

/** Enforce the cap before bytes delegate, including compressors that swallow an IOException. */
internal class EditorCappedOutput(private val output: OutputStream,
                                  private val limit: Long = EDITOR_EXPORT_MAX_BYTES,
                                  private val current: () -> Boolean = { true }) : OutputStream() {
    init { require(limit in 1L..EDITOR_EXPORT_MAX_BYTES) }
    private var count = 0L
    private var failed = false
    private var closed = false
    private fun reserve(n: Int) {
        if (closed || failed || !current() || n < 0 || n.toLong() > limit - count) {
            failed = true
            throw IOException("Editor output stopped")
        }
    }
    override fun write(b: Int) {
        reserve(1)
        try { output.write(b); count++ } catch (error: Throwable) { failed = true; throw error }
    }
    override fun write(b: ByteArray,off: Int,len: Int) {
        if (off < 0 || len < 0 || off > b.size - len) { failed = true; throw IOException("Invalid editor slice") }
        reserve(len)
        try { output.write(b,off,len); count += len } catch (error: Throwable) { failed = true; throw error }
    }
    override fun flush() {
        reserve(0)
        try { output.flush() } catch (error: Throwable) { failed = true; throw error }
    }
    fun accepted(compressSucceeded: Boolean): Boolean =
        compressSucceeded && !failed && !closed && current() && count in 4L..limit
    override fun close() {
        if (!closed) {
            closed = true
            try { output.close() } catch (error: Throwable) { failed = true; throw error }
        }
    }
}

/** Pure sequencing used by the actual Android adapter; independent of Android decoder/test fixtures. */
internal fun verifiedEditorEvidence(
    uriDigest: String,expectedWidth: Int?,expectedHeight: Int?,
    open: () -> InputStream,decode: () -> EditorDecodedReadback?,
    current: () -> Boolean = { true }
): EditorExportProof? {
    if (!uriDigest.matches(Regex("[0-9a-f]{64}")) || (expectedWidth == null) != (expectedHeight == null) ||
        (expectedWidth != null && expectedWidth !in 1..EDITOR_EXPORT_EDGE) ||
        (expectedHeight != null && expectedHeight !in 1..EDITOR_EXPORT_EDGE)) return null
    return try {
        if (!current()) return null
        val before = open().use { editorFingerprint(it,current = current) }
        if (before.count !in 4L..EDITOR_EXPORT_MAX_BYTES || !current()) return null
        val actual = decode() ?: return null
        if (!current() || !actual.jpeg || actual.width !in 1..EDITOR_EXPORT_EDGE ||
            actual.height !in 1..EDITOR_EXPORT_EDGE || actual.sampleWidth !in 1..EDITOR_READBACK_EDGE ||
            actual.sampleHeight !in 1..EDITOR_READBACK_EDGE ||
            (expectedWidth != null && actual.width != expectedWidth) ||
            (expectedHeight != null && actual.height != expectedHeight)) return null
        val after = open().use { editorFingerprint(it,current = current) }
        if (before != after || !current()) null
        else EditorExportProof(uriDigest,after.sha256,after.count,actual.width,actual.height)
            .takeIf(EditorExportProof::valid)
    } catch (cancel: CancellationException) { throw cancel }
      catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }
}

/** No account/album/provider scan. Trust a private cache path only after explicit editor result binding. */
internal object EditorExportVerification {
    private fun exactFile(cache: File,file: File): Boolean =
        cache.isAbsolute && cache.isDirectory && file.parentFile == cache &&
            ConsentImageSourceSyntax.isEditorName(file.name) &&
            file.canonicalFile.parentFile == cache.canonicalFile &&
            file.canonicalFile.name == file.name && !Files.isSymbolicLink(file.toPath()) &&
            Files.isRegularFile(file.toPath(),LinkOption.NOFOLLOW_LINKS)

    /** The existing R contract accepts decimal 1..19 digits. Never overwrite or reuse a cache name. */
    fun allocateOwned(cacheDir: File): File? {
        val cache = cacheDir.absoluteFile
        if (!cacheDir.isAbsolute || !cache.isDirectory) return null
        repeat(8) {
            val value = UUID.randomUUID().mostSignificantBits and Long.MAX_VALUE
            val file = File(cache,"edit_" + value + ".jpg")
            if (file.createNewFile()) {
                if (exactFile(cache,file)) return file
                // A path whose identity is no longer provable is not safe to open or delete.
                return null
            }
        }
        return null
    }

    /** Only the one explicitly minted output from a cancelled/failed editor attempt. */
    fun removeOwned(cacheDir: File,file: File) {
        runCatching {
            if (exactFile(cacheDir.absoluteFile,file)) Files.deleteIfExists(file.toPath())
        }
    }

    /** Writes only the exact freshly allocated private file, never a provider/album or another cache path. */
    fun openOwnedOutput(cacheDir: File,file: File): OutputStream {
        if (!exactFile(cacheDir.absoluteFile,file)) throw IOException("Editor output unavailable")
        return Files.newOutputStream(file.toPath(),StandardOpenOption.WRITE,
            StandardOpenOption.TRUNCATE_EXISTING,LinkOption.NOFOLLOW_LINKS)
    }

    /**
     * IO only. This is readback evidence, not an admission grant. The source calls it
     * on its own freshly created file and the receiver ONLY on the exact admitted editor result.
     * Hash before and after independently decoded bounds/sample, with no full image copy.
     */
    fun inspect(cacheDir: File,uriText: String,stillCurrent: () -> Boolean = { true },
                expectedWidth: Int? = null,expectedHeight: Int? = null): EditorExportProof? {
        return try {
        if (!stillCurrent() || !cacheDir.isAbsolute) return null
        val cache = cacheDir.absoluteFile
        val path = ConsentImageSourceSyntax.exactEditorPath(uriText,cache.path) ?: return null
        val file = File(path)
        if (file.path != path || !exactFile(cache,file)) return null
        val initialSize = file.length()
        if (initialSize !in 4L..EDITOR_EXPORT_MAX_BYTES) return null
        fun current() = stillCurrent()
        fun exactCurrent() = current() && exactFile(cache,file) && file.length() == initialSize
        fun open(): InputStream {
            if (!exactCurrent()) throw IOException("Editor output changed")
            return Files.newInputStream(file.toPath(),StandardOpenOption.READ,LinkOption.NOFOLLOW_LINKS)
        }
        fun decoded(): EditorDecodedReadback? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            open().use { BitmapFactory.decodeStream(it,null,bounds) }
            if (!exactCurrent() || bounds.outMimeType != "image/jpeg" ||
                bounds.outWidth !in 1..EDITOR_EXPORT_EDGE || bounds.outHeight !in 1..EDITOR_EXPORT_EDGE) return null
            val longest = maxOf(bounds.outWidth,bounds.outHeight)
            var sample = 1
            while ((longest + sample - 1) / sample > EDITOR_READBACK_EDGE) sample *= 2
            val options = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val bitmap = open().use { BitmapFactory.decodeStream(it,null,options) } ?: return null
            return try {
                if (!exactCurrent()) null else EditorDecodedReadback(bounds.outWidth,bounds.outHeight,
                    bitmap.width,bitmap.height,true)
            } finally { bitmap.recycle() }
        }
        val uriDigest = editorOutputUriDigest(uriText) ?: return null
        verifiedEditorEvidence(uriDigest,expectedWidth,expectedHeight,::open,::decoded,::current)
            ?.takeIf { it.byteCount == initialSize && exactCurrent() }
        } catch (cancel: CancellationException) { throw cancel }
          catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }
    }
}
