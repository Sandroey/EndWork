package com.example.mpfor200.camera.recipe

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.UUID

internal const val RECIPE_MAX_JPEG_BYTES = 32L * 1024 * 1024
internal const val RECIPE_MAX_PIXELS = 16_000_000L
internal const val RECIPE_MAX_EDGE = 4096

/** The port owns this exact private output. A failed/oversize/stale write cannot be
 * accepted later even when a producer swallows IOException and reports success.
 * No write delegates beyond the cap; close is serialized and the delegate closes once. */
internal class RecipeBoundedOutput(
    private val out: OutputStream,
    private val limit: Long = RECIPE_MAX_JPEG_BYTES,
    private val stillCurrent: () -> Boolean
) : OutputStream() {
    init { require(limit in 1L..RECIPE_MAX_JPEG_BYTES) }
    private val lock = Any()
    private var written = 0L
    private var failed = false
    private var closed = false
    private fun current() = try { stillCurrent() } catch (_: Exception) { false }
    private fun requireWritable(length: Int) {
        if (closed || failed || !current() || length < 0 || length.toLong() > limit - written) {
            failed = true
            throw IOException("Recipe output stopped")
        }
    }
    private inline fun writeBounded(length: Int, action: () -> Unit) = synchronized(lock) {
        requireWritable(length)
        try {
            action()
            written += length
        } catch (error: Throwable) {
            failed = true
            throw error
        }
    }
    override fun write(b: Int) = writeBounded(1) { out.write(b) }
    override fun write(b: ByteArray, off: Int, len: Int) {
        synchronized(lock) {
            if (off < 0 || len < 0 || off > b.size - len) {
                failed = true
                throw IOException("Invalid recipe output slice")
            }
        }
        writeBounded(len) { out.write(b,off,len) }
    }
    override fun flush() = synchronized(lock) {
        requireWritable(0)
        try { out.flush() } catch (error: Throwable) { failed = true; throw error }
    }
    /** Called off Main after the producer callback or in cancel/timeout cleanup.
     * A second successful close is inert, but an abort or late write can never
     * turn failed bytes into an accepted result. */
    fun finish(accepted: Boolean): Long? = synchronized(lock) {
        if (!accepted || !current()) failed = true
        if (!closed) {
            closed = true
            try {
                if (!failed) out.flush()
            } catch (_: Exception) { failed = true } catch (_: OutOfMemoryError) { failed = true }
            finally {
                try { out.close() }
                catch (_: Exception) { failed = true } catch (_: OutOfMemoryError) { failed = true }
            }
        }
        if (!current()) failed = true
        if (!failed) written else null
    }
    override fun close() {
        if (finish(true) == null) throw IOException("Recipe output incomplete")
    }
}

internal fun recipeSafeDimensions(width: Int, height: Int): Boolean =
    width in 1..RECIPE_MAX_EDGE && height in 1..RECIPE_MAX_EDGE &&
        width.toLong() * height <= RECIPE_MAX_PIXELS

internal fun recipeFourThree(width: Int, height: Int): Boolean =
    width > 0 && height > 0 && (width.toLong() * 3 == height.toLong() * 4 ||
        width.toLong() * 4 == height.toLong() * 3)

/** An actual private, pixel-encoded JPEG; the writer validates count and digest on every copy. */
internal class RecipePreparedJpeg internal constructor(
    val capture: RecipeCaptureTicket,
    val kind: RecipeSaveKind,
    val width: Int, val height: Int,
    val byteCount: Long,
    val sha256: String,
    private val opener: () -> InputStream
) {
    fun open(): InputStream = opener()
    fun valid(): Boolean = recipeSafeDimensions(width,height) &&
        byteCount in 4L..RECIPE_MAX_JPEG_BYTES && sha256.matches(Regex("[0-9a-f]{64}"))
    fun isFourThree(): Boolean = recipeFourThree(width,height)
    override fun toString() = "RecipePreparedJpeg(redacted)"
}

/** This URI is solely the new row created for the actual manual save, never a model or gallery input. */
internal class RecipeMediaRow internal constructor(val uri: String) {
    override fun toString() = "RecipeMediaRow(redacted)"
}

internal data class RecipeMediaProof(
    val row: RecipeMediaRow,
    val ownerMatches: Boolean,
    val pending: Boolean,
    val jpegMime: Boolean,
    val byteCount: Long?
)

internal class RecipeSavedReceipt internal constructor(
    val row: RecipeMediaRow,
    private val prepared: RecipePreparedJpeg,
    val byteCount: Long, val sha256: String
) {
    fun matches(source: RecipePreparedJpeg): Boolean = source === prepared &&
        source.byteCount == byteCount && source.sha256 == sha256 && isRecipeMediaItem(row.uri)
    override fun toString() = "RecipeSavedReceipt(redacted)"
}

internal enum class RecipeSaveFailure {
    UNSUPPORTED, NOT_CURRENT, DUPLICATE, INVALID_SOURCE, INSERT, OWNERSHIP,
    WRITE, PENDING_PROOF, FINALIZE, READBACK, UNKNOWN
}

internal sealed interface RecipeLocalSaveResult {
    class Saved(val receipt: RecipeSavedReceipt) : RecipeLocalSaveResult
    data class NotSaved(val reason: RecipeSaveFailure) : RecipeLocalSaveResult
    data class Unknown(val reason: RecipeSaveFailure) : RecipeLocalSaveResult
}

internal fun isRecipeMediaItem(raw: String): Boolean {
    val match = Regex("""content://media/(external|external_primary|[a-fA-F0-9-]{1,36})/images/media/([1-9][0-9]{0,18})""")
        .matchEntire(raw) ?: return false
    return (match.groupValues[2].toLongOrNull() ?: 0) > 0
}

/** Pure fake port seam; production uses only a newly inserted Q+ local media row. */
internal interface RecipeMediaPort {
    val supported: Boolean
    fun createPending(): RecipeMediaRow?
    fun inspect(row: RecipeMediaRow): RecipeMediaProof?
    fun openOutput(row: RecipeMediaRow): OutputStream?
    fun openInput(row: RecipeMediaRow): InputStream?
    fun finalizePending(row: RecipeMediaRow): Int
    fun deletePending(row: RecipeMediaRow): Int
}

internal fun recipeDigest(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

private fun ByteArray.toHex() = joinToString("") {
    val n = it.toInt() and 255
    "0123456789abcdef"[n ushr 4].toString() + "0123456789abcdef"[n and 15]
}

internal data class RecipeByteProof(val count: Long, val sha256: String)

/** Stream one bounded source exactly; no content-provider available() or full copy in memory. */
internal fun recipeByteProof(input: InputStream, limit: Long, current: () -> Boolean = { true },
                             output: OutputStream? = null): RecipeByteProof {
    require(limit in 1L..RECIPE_MAX_JPEG_BYTES)
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    var count = 0L
    while (true) {
        if (!current()) throw IOException("Recipe operation stopped")
        val max = minOf(buffer.size.toLong(),limit - count + 1).toInt()
        val read = input.read(buffer,0,max)
        if (read == -1) break
        if (read <= 0 || count + read > limit) throw IOException("Invalid bounded recipe stream")
        if (!current()) throw IOException("Recipe operation stopped")
        digest.update(buffer,0,read)
        output?.write(buffer,0,read)
        count += read
    }
    if (!current()) throw IOException("Recipe operation stopped")
    output?.flush()
    return RecipeByteProof(count,digest.digest().toHex())
}

/**
 * Restrictive marker gate for our own pixel-encoded output. This is not an untrusted
 * JPEG decoder. No EXIF/XMP/IPTC/comments or unknown application payload is copied,
 * including between scans. Only JFIF (no thumbnail) and bounded ICC_PROFILE chunks
 * from the clean sRGB encode are permitted.
 */
internal object RecipeSafeJpeg {
    fun valid(open: () -> InputStream, expectedBytes: Long, width: Int, height: Int,
              current: () -> Boolean = { true }): Boolean {
        if (!recipeSafeDimensions(width,height) || expectedBytes !in 4L..RECIPE_MAX_JPEG_BYTES) return false
        return try {
            current() && open().buffered().use { inspect(it,expectedBytes,width,height,current) } && current()
        } catch (_: Exception) { false }
    }

    private fun inspect(input: InputStream, limit: Long, width: Int, height: Int, current: () -> Boolean): Boolean {
        var count = 0L
        fun byte(): Int {
            if (count % 16384L == 0L && !current()) throw IOException("Recipe JPEG check stopped")
            val v = input.read()
            if (v < 0 || ++count > limit) throw IOException("Truncated recipe JPEG")
            return v
        }
        fun marker(): Int {
            if (byte() != 0xff) throw IOException("Invalid JPEG marker")
            var b = byte()
            while (b == 0xff) b = byte()
            if (b == 0) throw IOException("Invalid JPEG marker")
            return b
        }
        fun segment(): ByteArray {
            val size = ((byte() shl 8) or byte()) - 2
            if (size < 0 || count + size > limit) throw IOException("Invalid JPEG segment")
            return ByteArray(size) { byte().toByte() }
        }
        fun entropyEnd(): Int {
            while (true) {
                if (byte() != 0xff) continue
                var b = byte()
                while (b == 0xff) b = byte()
                if (b == 0 || b in 0xd0..0xd7) continue
                return b
            }
        }
        fun hasPrefix(data: ByteArray, prefix: String): Boolean {
            val p = prefix.encodeToByteArray()
            return data.size >= p.size && p.indices.all { data[it] == p[it] }
        }
        if (byte() != 0xff || byte() != 0xd8) return false
        var frame = false
        var scans = 0
        var jfif = false
        var iccCount = 0
        var iccSeen = 0
        var next = marker()
        while (true) {
            when (next) {
                0xd9 -> return frame && scans > 0 && iccSeen == iccCount && count == limit && input.read() == -1
                0xe0 -> {
                    val data = segment()
                    if (jfif || data.size != 14 || !hasPrefix(data,"JFIF\u0000") ||
                        data[12].toInt() != 0 || data[13].toInt() != 0) return false
                    jfif = true
                }
                0xe2 -> {
                    val data = segment()
                    if (data.size < 14 || !hasPrefix(data,"ICC_PROFILE\u0000")) return false
                    val number = data[12].toInt() and 255
                    val chunks = data[13].toInt() and 255
                    if (chunks !in 1..4 || number != iccSeen + 1 || number > chunks ||
                        (iccCount != 0 && iccCount != chunks)) return false
                    iccCount = chunks
                    iccSeen++
                }
                0xc0,0xc2 -> {
                    val data = segment()
                    if (frame || data.size < 9 || data[0].toInt() != 8) return false
                    val h = ((data[1].toInt() and 255) shl 8) or (data[2].toInt() and 255)
                    val w = ((data[3].toInt() and 255) shl 8) or (data[4].toInt() and 255)
                    val components = data[5].toInt() and 255
                    if (w != width || h != height || components !in listOf(1,3) ||
                        data.size != 6 + 3 * components) return false
                    frame = true
                }
                0xc4,0xdb,0xdd -> if (segment().isEmpty()) return false
                0xda -> {
                    val data = segment()
                    if (!frame || data.size < 6 || ++scans > 16) return false
                    next = entropyEnd()
                    continue
                }
                else -> return false
            }
            next = marker()
        }
    }
}

/**
 * Single local pending transaction. After finalize is attempted, a missing/ambiguous
 * acknowledgement never causes a delete or retry. Before that, roll back only a
 * still-proven exact owned pending row, not any already visible photo.
 */
internal class RecipeLocalMediaWriter(private val port: RecipeMediaPort) {
    fun write(ticket: RecipeSaveTicket, stillCurrent: () -> Boolean): RecipeLocalSaveResult {
        fun current() = try { stillCurrent() } catch (_: Exception) { false }
        val source = ticket.prepared
        if (!port.supported) return RecipeLocalSaveResult.NotSaved(RecipeSaveFailure.UNSUPPORTED)
        if (!current()) return RecipeLocalSaveResult.NotSaved(RecipeSaveFailure.NOT_CURRENT)
        if (!ticket.claimWriter()) return RecipeLocalSaveResult.NotSaved(RecipeSaveFailure.DUPLICATE)
        if (!source.valid() || source.capture !== ticket.capture || source.kind != ticket.kind ||
            !RecipeSafeJpeg.valid(source::open,source.byteCount,source.width,source.height,::current))
            return RecipeLocalSaveResult.NotSaved(RecipeSaveFailure.INVALID_SOURCE)
        if (!current()) return RecipeLocalSaveResult.NotSaved(RecipeSaveFailure.NOT_CURRENT)
        var row: RecipeMediaRow? = null
        var publishAttempted = false
        fun proven(proof: RecipeMediaProof?, exact: RecipeMediaRow, pending: Boolean) =
            proof != null && proof.row === exact && proof.ownerMatches && proof.pending == pending && proof.jpegMime
        fun rollback(reason: RecipeSaveFailure): RecipeLocalSaveResult {
            if (publishAttempted) return RecipeLocalSaveResult.Unknown(reason)
            val exact = row ?: return RecipeLocalSaveResult.Unknown(reason)
            return try {
                if (proven(port.inspect(exact),exact,true) && port.deletePending(exact) == 1)
                    RecipeLocalSaveResult.NotSaved(reason)
                else RecipeLocalSaveResult.Unknown(reason)
            } catch (_: Exception) { RecipeLocalSaveResult.Unknown(reason) }
              catch (_: OutOfMemoryError) { RecipeLocalSaveResult.Unknown(reason) }
        }
        try {
            val exact = port.createPending() ?: return RecipeLocalSaveResult.Unknown(RecipeSaveFailure.INSERT)
            row = exact
            if (!isRecipeMediaItem(exact.uri) || !proven(port.inspect(exact),exact,true))
                return RecipeLocalSaveResult.Unknown(RecipeSaveFailure.OWNERSHIP)
            if (!current()) return rollback(RecipeSaveFailure.NOT_CURRENT)
            val written = port.openOutput(exact)?.use { out ->
                source.open().use { recipeByteProof(it,source.byteCount,::current,out) }
            } ?: return rollback(RecipeSaveFailure.WRITE)
            if (written.count != source.byteCount || written.sha256 != source.sha256)
                return rollback(RecipeSaveFailure.WRITE)
            if (!current()) return rollback(RecipeSaveFailure.NOT_CURRENT)
            val pending = port.inspect(exact)
            if (!proven(pending,exact,true) || (pending?.byteCount?.let { it > 0 && it != source.byteCount } == true))
                return rollback(RecipeSaveFailure.PENDING_PROOF)
            val before = port.openInput(exact)?.use { recipeByteProof(it,source.byteCount,::current) }
            if (before == null || before.count != source.byteCount || before.sha256 != source.sha256)
                return rollback(RecipeSaveFailure.PENDING_PROOF)
            if (!current()) return rollback(RecipeSaveFailure.NOT_CURRENT)
            publishAttempted = true
            if (port.finalizePending(exact) != 1) return RecipeLocalSaveResult.Unknown(RecipeSaveFailure.FINALIZE)
            if (!current()) return RecipeLocalSaveResult.Unknown(RecipeSaveFailure.NOT_CURRENT)
            val visible = port.inspect(exact)
            if (!proven(visible,exact,false) || visible?.byteCount != source.byteCount)
                return RecipeLocalSaveResult.Unknown(RecipeSaveFailure.READBACK)
            val after = port.openInput(exact)?.use { recipeByteProof(it,source.byteCount,::current) }
            if (after == null || after.count != source.byteCount || after.sha256 != source.sha256 || !current())
                return RecipeLocalSaveResult.Unknown(RecipeSaveFailure.READBACK)
            val confirmed = port.inspect(exact)
            if (!proven(confirmed,exact,false) || confirmed?.byteCount != source.byteCount || !current())
                return RecipeLocalSaveResult.Unknown(RecipeSaveFailure.READBACK)
            return RecipeLocalSaveResult.Saved(RecipeSavedReceipt(exact,source,after.count,after.sha256))
        } catch (_: Exception) {
            return rollback(if (publishAttempted) RecipeSaveFailure.UNKNOWN else RecipeSaveFailure.WRITE)
        } catch (_: OutOfMemoryError) {
            return rollback(if (publishAttempted) RecipeSaveFailure.UNKNOWN else RecipeSaveFailure.WRITE)
        }
    }
}

/** Android Q+ implementation: no photo enumeration, no labels, no new permissions. */
internal class AndroidRecipeMediaPort(context: Context) : RecipeMediaPort {
    private val app = context.applicationContext
    private val resolver = app.contentResolver
    override val supported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    override fun createPending(): RecipeMediaRow? {
        if (!supported) return null
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME,"IMG_RECIPE_" + UUID.randomUUID().toString() + ".jpg")
            put(MediaStore.MediaColumns.MIME_TYPE,"image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH,"Pictures/BlackWhite")
            put(MediaStore.MediaColumns.IS_PENDING,1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values) ?: return null
        return RecipeMediaRow(uri.toString())
    }

    private fun uri(row: RecipeMediaRow): Uri? =
        row.uri.takeIf(::isRecipeMediaItem)?.let(Uri::parse)

    override fun inspect(row: RecipeMediaRow): RecipeMediaProof? {
        if (!supported) return null
        val exact = uri(row) ?: return null
        val id = exact.lastPathSegment?.toLongOrNull() ?: return null
        val cols = arrayOf(MediaStore.MediaColumns._ID,MediaStore.MediaColumns.OWNER_PACKAGE_NAME,
            MediaStore.MediaColumns.IS_PENDING,MediaStore.MediaColumns.MIME_TYPE,MediaStore.MediaColumns.SIZE)
        return resolver.query(exact,cols,null,null,null)?.use { c ->
            if (!c.moveToFirst() || c.count != 1 || c.isNull(0) || c.getLong(0) != id ||
                c.isNull(1) || c.isNull(2) || c.isNull(3) || c.getInt(2) !in 0..1) return@use null
            RecipeMediaProof(row,c.getString(1) == app.packageName,c.getInt(2) == 1,
                c.getString(3) == "image/jpeg",if (c.isNull(4)) null else c.getLong(4))
        }
    }

    override fun openOutput(row: RecipeMediaRow): OutputStream? {
        val proof = inspect(row)
        if (proof?.ownerMatches != true || !proof.pending || !proof.jpegMime) return null
        return uri(row)?.let { resolver.openOutputStream(it,"w") }
    }

    override fun openInput(row: RecipeMediaRow): InputStream? {
        val proof = inspect(row)
        if (proof?.ownerMatches != true || !proof.jpegMime) return null
        return uri(row)?.let(resolver::openInputStream)
    }

    override fun finalizePending(row: RecipeMediaRow): Int {
        val proof = inspect(row)
        if (proof?.ownerMatches != true || !proof.pending || !proof.jpegMime) return 0
        val exact = uri(row) ?: return 0
        // Atomically require the same owned row to still be pending when the provider mutates it.
        // A provider rejecting selection is an ambiguous failure; never fall back to an
        // unconditional item mutation or delete a photo that became visible.
        return resolver.update(exact,ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING,0) },
            pendingOwnerSelection,arrayOf("1",app.packageName))
    }

    override fun deletePending(row: RecipeMediaRow): Int {
        val proof = inspect(row)
        if (proof?.ownerMatches != true || !proof.pending || !proof.jpegMime) return 0
        val exact = uri(row) ?: return 0
        return resolver.delete(exact,pendingOwnerSelection,arrayOf("1",app.packageName))
    }

    private val pendingOwnerSelection =
        "${MediaStore.MediaColumns.IS_PENDING}=? AND ${MediaStore.MediaColumns.OWNER_PACKAGE_NAME}=?"
}
