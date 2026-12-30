package com.example.mpfor200.imaging

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.example.mpfor200.agent.consent.ConsentImageSourceSyntax
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.CancellationException

internal const val ALBUM_MAX_BYTES = 64L * 1024L * 1024L
private const val ALBUM_MAX_EDGE = 16384
private const val ALBUM_MAX_PIXELS = 64_000_000L
private const val ALBUM_SAMPLE_EDGE = 512

internal enum class AlbumReturnedSourceKind { EDITOR, STUDIO }

internal data class AlbumJpegWitness internal constructor(
    val sha256: String, val byteCount: Long, val width: Int, val height: Int
) {
    fun valid(): Boolean = sha256.matches(Regex("[0-9a-f]{64}")) &&
        byteCount in 4L..ALBUM_MAX_BYTES && albumDimensions(width,height)
    override fun toString() = "AlbumJpegWitness(redacted)"
}

/** Evidence about the precise written file, never a raw image/URI or a save permission. */
internal data class AlbumSaveProof internal constructor(
    val source: AlbumJpegWitness, val mediaUriDigest: String
) {
    override fun toString() = "AlbumSaveProof(redacted)"
}

internal sealed interface AlbumSaveOutcome {
    data class Verified(val proof: AlbumSaveProof) : AlbumSaveOutcome
    /** Preserves the pre-Q write behavior; ownership/finalization cannot be independently proven. */
    data object LegacyWritten : AlbumSaveOutcome
    data object NotSaved : AlbumSaveOutcome
    data object Unknown : AlbumSaveOutcome
}

internal data class AlbumFingerprint(val count: Long,val hash: String) {
    override fun toString() = "AlbumFingerprint(redacted)"
}
internal data class AlbumDecodedReadback(
    val width: Int,val height: Int,val sampleWidth: Int,val sampleHeight: Int,val jpeg: Boolean
)
internal fun albumDimensions(width: Int,height: Int): Boolean =
    width in 1..ALBUM_MAX_EDGE && height in 1..ALBUM_MAX_EDGE &&
        width.toLong() * height <= ALBUM_MAX_PIXELS

private fun ByteArray.albumHex(): String = joinToString("") {
    val n = it.toInt() and 255
    "0123456789abcdef"[n ushr 4].toString() + "0123456789abcdef"[n and 15]
}
private fun albumDigest(raw: String): String =
    MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8)).albumHex()

/** Bounded streaming identity/copy; no full allocation, partial or zero-progress read. */
internal fun albumFingerprint(input: InputStream,limit: Long = ALBUM_MAX_BYTES,
                              current: () -> Boolean = { true },copy: OutputStream? = null): AlbumFingerprint {
    require(limit in 1L..ALBUM_MAX_BYTES)
    val digest = MessageDigest.getInstance("SHA-256")
    var count = 0L
    val buffer = ByteArray(64 * 1024)
    while (true) {
        if (!current()) throw IOException("Album operation stopped")
        val n = input.read(buffer,0,minOf(buffer.size.toLong(),limit - count + 1).toInt())
        if (n == -1) break
        if (n <= 0 || n.toLong() > limit - count || !current())
            throw IOException("Album input incomplete")
        digest.update(buffer,0,n)
        copy?.write(buffer,0,n)
        count += n
    }
    if (!current()) throw IOException("Album operation stopped")
    return AlbumFingerprint(count,digest.digest().albumHex())
}

/** Source bytes must be stable around a real bounded sample decode. */
internal fun verifiedAlbumWitness(open: () -> InputStream,decode: () -> AlbumDecodedReadback?,
                                  expectedWidth: Int? = null,expectedHeight: Int? = null,
                                  current: () -> Boolean = { true }): AlbumJpegWitness? {
    if ((expectedWidth == null) != (expectedHeight == null) ||
        (expectedWidth != null && expectedHeight != null && !albumDimensions(expectedWidth,expectedHeight))) return null
    return try {
        if (!current()) return null
        val first = open().use { albumFingerprint(it,current = current) }
        if (first.count < 4L || !current()) return null
        val decoded = decode() ?: return null
        if (!current() || !decoded.jpeg || !albumDimensions(decoded.width,decoded.height) ||
            decoded.sampleWidth !in 1..ALBUM_SAMPLE_EDGE || decoded.sampleHeight !in 1..ALBUM_SAMPLE_EDGE ||
            (expectedWidth != null && decoded.width != expectedWidth) ||
            (expectedHeight != null && decoded.height != expectedHeight)) return null
        val second = open().use { albumFingerprint(it,current = current) }
        if (first != second || !current()) null
        else AlbumJpegWitness(second.hash,second.count,decoded.width,decoded.height).takeIf { it.valid() }
    } catch (cancel: CancellationException) { throw cancel }
      catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }
}

internal fun isAlbumMediaItem(raw: String): Boolean {
    val match = Regex("""content://media/(external|external_primary|[a-fA-F0-9-]{1,36})/images/media/([1-9][0-9]{0,18})""")
        .matchEntire(raw) ?: return false
    return (match.groupValues[2].toLongOrNull() ?: 0L) > 0L
}

/** Source path grammar only; the real callback and private regular file are separately checked. */
internal fun exactAlbumReturnedPath(raw: String,cachePath: String,kind: AlbumReturnedSourceKind): String? {
    return when (kind) {
        AlbumReturnedSourceKind.EDITOR -> ConsentImageSourceSyntax.exactEditorPath(raw,cachePath)
        AlbumReturnedSourceKind.STUDIO -> {
            val prefix = cachePath.trimEnd('/') + "/"
            val name = raw.takeIf { it.startsWith(prefix) }?.substring(prefix.length) ?: return null
            raw.takeIf { name.matches(Regex("""(?:studio|edit)_[0-9]{1,19}\.jpg""")) }
        }
    }
}

/** Pure exact-row port. The new Gallery write never searches existing photos. */
internal class AlbumMediaRow internal constructor(val uri: String,val displayName: String? = null) {
    override fun toString() = "AlbumMediaRow(redacted)"
}
internal data class AlbumRowProof(
    val row: AlbumMediaRow,val ownerMatches: Boolean,val pending: Boolean,val jpegMime: Boolean,
    val nameMatches: Boolean,val byteCount: Long?
)
internal interface AlbumMediaPort {
    fun insertPending(): AlbumMediaRow?
    fun inspect(row: AlbumMediaRow): AlbumRowProof?
    fun openOutput(row: AlbumMediaRow): OutputStream?
    fun openInput(row: AlbumMediaRow): InputStream?
    fun finalizePending(row: AlbumMediaRow): Int
    fun deletePending(row: AlbumMediaRow): Int
}

private fun proves(row: AlbumMediaRow,proof: AlbumRowProof?,pending: Boolean): Boolean =
    proof != null && proof.row === row && proof.ownerMatches && proof.pending == pending &&
        proof.jpegMime && proof.nameMatches

private fun AlbumFingerprint.matches(source: AlbumJpegWitness): Boolean =
    count == source.byteCount && hash == source.sha256

/** Exact visible owned item, identical to the previously sampled/verified source bytes.
 * Optional camera proof: no mutations, no search for latest, no read of other album items. */
internal fun verifyVisibleAlbum(port: AlbumMediaPort,row: AlbumMediaRow,source: AlbumJpegWitness,
                                current: () -> Boolean): AlbumSaveProof? {
    return try {
        if (!isAlbumMediaItem(row.uri) || !source.valid() || !current()) return null
        val before = port.inspect(row)
        if (!proves(row,before,false) || before?.byteCount != source.byteCount || !current()) return null
        val read = port.openInput(row)?.use { albumFingerprint(it,source.byteCount,current) } ?: return null
        if (!read.matches(source) || !current()) return null
        val after = port.inspect(row)
        if (!proves(row,after,false) || after?.byteCount != source.byteCount || !current()) null
        else AlbumSaveProof(source,albumDigest(row.uri))
    } catch (cancel: CancellationException) { throw cancel }
      catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }
}

/** Actual single Gallery write. Once publish is attempted, never delete or silently retry. */
internal class AlbumSaveTransaction(private val port: AlbumMediaPort) {
    fun write(source: AlbumJpegWitness,openSource: () -> InputStream,
              current: () -> Boolean): AlbumSaveOutcome {
        var row: AlbumMediaRow? = null
        var insertAttempted = false
        var publishAttempted = false
        fun rollback(): AlbumSaveOutcome {
            if (!insertAttempted) return AlbumSaveOutcome.NotSaved
            if (publishAttempted) return AlbumSaveOutcome.Unknown
            val exact = row ?: return AlbumSaveOutcome.Unknown
            if (!isAlbumMediaItem(exact.uri)) return AlbumSaveOutcome.Unknown
            return try {
                if (proves(exact,port.inspect(exact),true) && port.deletePending(exact) == 1)
                    AlbumSaveOutcome.NotSaved else AlbumSaveOutcome.Unknown
            } catch (_: Exception) { AlbumSaveOutcome.Unknown }
              catch (_: OutOfMemoryError) { AlbumSaveOutcome.Unknown }
        }
        try {
            if (!source.valid() || !current()) return AlbumSaveOutcome.NotSaved
            // If the provider throws after creating a row, its identity is unknown.
            insertAttempted = true
            val exact = port.insertPending() ?: return AlbumSaveOutcome.Unknown
            row = exact
            if (!isAlbumMediaItem(exact.uri) || !proves(exact,port.inspect(exact),true))
                return AlbumSaveOutcome.Unknown
            if (!current()) return rollback()
            val written = port.openOutput(exact)?.use { out ->
                openSource().use { albumFingerprint(it,source.byteCount,current,out) }
            } ?: return rollback()
            if (!written.matches(source) || !current()) return rollback()
            val pending = port.inspect(exact)
            if (!proves(exact,pending,true) || pending?.byteCount?.let { it > 0 && it != source.byteCount } == true)
                return rollback()
            val read = port.openInput(exact)?.use { albumFingerprint(it,source.byteCount,current) }
                ?: return rollback()
            if (!read.matches(source) || !current()) return rollback()
            publishAttempted = true
            if (port.finalizePending(exact) != 1 || !current()) return AlbumSaveOutcome.Unknown
            return verifyVisibleAlbum(port,exact,source,current)?.let { AlbumSaveOutcome.Verified(it) }
                ?: AlbumSaveOutcome.Unknown
        } catch (cancel: CancellationException) {
            rollback()
            throw cancel
        } catch (_: Exception) { return rollback() }
          catch (_: OutOfMemoryError) { return rollback() }
    }
}

/** Limit even the real decoder's stream, not just its advertised file length. */
private class AlbumDecodeInput(input: InputStream,private val limit: Long,
                               private val current: () -> Boolean) : FilterInputStream(input) {
    private var count = 0L
    private fun checkCurrent() { if (!current()) throw IOException("Album decode stopped") }
    override fun read(): Int {
        checkCurrent()
        val value = super.read()
        if (value >= 0 && ++count > limit) throw IOException("Album decode exceeded bound")
        return value
    }
    override fun read(b: ByteArray,off: Int,len: Int): Int {
        if (len == 0) return 0
        checkCurrent()
        val n = super.read(b,off,minOf(len.toLong(),limit-count+1).coerceAtLeast(1L).toInt())
        if (n == 0 || (n > 0 && n.toLong() > limit-count)) throw IOException("Album decode incomplete")
        if (n > 0) count += n
        checkCurrent()
        return n
    }
    override fun read(b: ByteArray): Int = read(b,0,b.size)
    override fun skip(n: Long): Long {
        if (n <= 0) return 0
        val buffer = ByteArray(minOf(n,8192L).toInt())
        var skipped = 0L
        while (skipped < n) {
            val part = read(buffer,0,minOf(buffer.size.toLong(),n-skipped).toInt())
            if (part < 0) break
            skipped += part
        }
        return skipped
    }
    override fun available(): Int = minOf(super.available().toLong(),(limit-count).coerceAtLeast(0L)).toInt()
    override fun markSupported() = false
    override fun mark(readlimit: Int) = Unit
    override fun reset() { throw IOException("Album decode reset unsupported") }
}

internal object LocalAlbumSaveVerification {
    private fun exactFile(cache: File,file: File): Boolean =
        cache.isAbsolute && cache.isDirectory && file.parentFile == cache &&
            file.name.matches(Regex("[A-Za-z0-9_-]{1,128}\\.jpg")) &&
            file.canonicalFile.parentFile == cache.canonicalFile && file.canonicalFile.name == file.name &&
            !Files.isSymbolicLink(file.toPath()) && Files.isRegularFile(file.toPath(),LinkOption.NOFOLLOW_LINKS)

    /** IO only. Invoked for one exact current camera temporary file or admitted editor return. */
    fun fingerprintCacheJpeg(ctx: Context,file: File,expectedWidth: Int? = null,expectedHeight: Int? = null,
                             stillCurrent: () -> Boolean = { true }): AlbumJpegWitness? = try {
        val cache = ctx.cacheDir
        if (!stillCurrent() || !exactFile(cache,file)) null else {
            val size = file.length()
            if (size !in 4L..ALBUM_MAX_BYTES) null else {
                fun exactCurrent() = stillCurrent() && exactFile(cache,file) && file.length() == size
                fun open(): InputStream {
                    if (!exactCurrent()) throw IOException("Album source changed")
                    return Files.newInputStream(file.toPath(),StandardOpenOption.READ,LinkOption.NOFOLLOW_LINKS)
                }
                fun sampled(): AlbumDecodedReadback? {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    AlbumDecodeInput(open(),size,::exactCurrent).use { BitmapFactory.decodeStream(it,null,bounds) }
                    if (!exactCurrent() || bounds.outMimeType != "image/jpeg" ||
                        !albumDimensions(bounds.outWidth,bounds.outHeight)) return null
                    var sample = 1
                    val longest = maxOf(bounds.outWidth,bounds.outHeight)
                    while ((longest + sample - 1) / sample > ALBUM_SAMPLE_EDGE) sample *= 2
                    val options = BitmapFactory.Options().apply {
                        inSampleSize = sample
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    }
                    val bmp = AlbumDecodeInput(open(),size,::exactCurrent).use {
                        BitmapFactory.decodeStream(it,null,options)
                    } ?: return null
                    return try {
                        if (!exactCurrent()) null else AlbumDecodedReadback(
                            bounds.outWidth,bounds.outHeight,bmp.width,bmp.height,true)
                    } finally { bmp.recycle() }
                }
                verifiedAlbumWitness(::open,::sampled,expectedWidth,expectedHeight,::exactCurrent)
                    ?.takeIf { it.byteCount == size && exactCurrent() }
            }
        }
    } catch (cancel: CancellationException) { throw cancel }
      catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }

    /** Ordinary camera writer outcome is unchanged by missing optional decorative proof. */
    fun verifyVisible(ctx: Context,uriText: String?,expected: AlbumJpegWitness,
                      stillCurrent: () -> Boolean = { true }): AlbumSaveProof? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || uriText == null || !stillCurrent()) return null
        return verifyVisibleAlbum(AndroidAlbumMediaPort(ctx),AlbumMediaRow(uriText),expected,stillCurrent)
    }

    /** Existing explicit Gallery editor/studio result save; caller independently validates
     * its current result/visual operation. No identity/visual cancellation is a save grant. */
    fun saveReturnedJpeg(ctx: Context,path: String,kind: AlbumReturnedSourceKind,
                         stillCurrent: () -> Boolean): AlbumSaveOutcome {
        return try {
            if (!stillCurrent()) return AlbumSaveOutcome.NotSaved
            val cache = ctx.cacheDir
            val exactPath = exactAlbumReturnedPath(path,cache.path,kind) ?: return AlbumSaveOutcome.NotSaved
            val file = File(exactPath)
            if (file.path != exactPath || !exactFile(cache,file)) return AlbumSaveOutcome.NotSaved
            val witness = fingerprintCacheJpeg(ctx,file,stillCurrent = stillCurrent) ?: return AlbumSaveOutcome.NotSaved
            fun open(): InputStream {
                if (!stillCurrent() || !exactFile(cache,file) || file.length() != witness.byteCount)
                    throw IOException("Album source changed")
                return Files.newInputStream(file.toPath(),StandardOpenOption.READ,LinkOption.NOFOLLOW_LINKS)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
                AlbumSaveTransaction(AndroidAlbumMediaPort(ctx)).write(witness,::open,stillCurrent)
            else legacyWrite(ctx,witness,::open,stillCurrent)
        } catch (cancel: CancellationException) { throw cancel }
          catch (_: Exception) { AlbumSaveOutcome.NotSaved } catch (_: OutOfMemoryError) { AlbumSaveOutcome.NotSaved }
    }

    /** Pre-Q keeps the original local write, without claiming an owned visible receipt. */
    private fun legacyWrite(ctx: Context,witness: AlbumJpegWitness,openSource: () -> InputStream,
                            current: () -> Boolean): AlbumSaveOutcome {
        if (!current()) return AlbumSaveOutcome.NotSaved
        return try {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME,"IMG_EDIT_" + System.currentTimeMillis())
                put(MediaStore.MediaColumns.MIME_TYPE,"image/jpeg")
            }
            val resolver = ctx.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values)
                ?: return AlbumSaveOutcome.Unknown
            if (!isAlbumMediaItem(uri.toString()) || !current()) return AlbumSaveOutcome.Unknown
            val bytes = resolver.openOutputStream(uri)?.use { out ->
                openSource().use { albumFingerprint(it,witness.byteCount,current,out) }
            } ?: return AlbumSaveOutcome.Unknown
            if (bytes.matches(witness) && current()) AlbumSaveOutcome.LegacyWritten else AlbumSaveOutcome.Unknown
        } catch (cancel: CancellationException) { throw cancel }
          catch (_: Exception) { AlbumSaveOutcome.Unknown } catch (_: OutOfMemoryError) { AlbumSaveOutcome.Unknown }
    }
}

/** Android Q+ exact URI adapter. No album enumeration, labels, EXIF reading or permissions. */
private class AndroidAlbumMediaPort(context: Context) : AlbumMediaPort {
    private val app = context.applicationContext
    private val resolver = app.contentResolver
    private fun uri(row: AlbumMediaRow): Uri? = row.uri.takeIf(::isAlbumMediaItem)?.let(Uri::parse)
    override fun insertPending(): AlbumMediaRow? {
        val name = "IMG_EDIT_" + System.currentTimeMillis() + "_" + UUID.randomUUID() + ".jpg"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME,name)
            put(MediaStore.MediaColumns.MIME_TYPE,"image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH,"Pictures/BlackWhite")
            put(MediaStore.MediaColumns.IS_PENDING,1)
        }
        val created = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values) ?: return null
        return AlbumMediaRow(created.toString(),name)
    }
    override fun inspect(row: AlbumMediaRow): AlbumRowProof? {
        val exact = uri(row) ?: return null
        val id = exact.lastPathSegment?.toLongOrNull() ?: return null
        val cols = arrayOf(MediaStore.MediaColumns._ID,MediaStore.MediaColumns.OWNER_PACKAGE_NAME,
            MediaStore.MediaColumns.IS_PENDING,MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.SIZE,MediaStore.MediaColumns.DISPLAY_NAME)
        return resolver.query(exact,cols,null,null,null)?.use { c ->
            if (!c.moveToFirst() || c.count != 1 || c.isNull(0) || c.getLong(0) != id ||
                c.isNull(1) || c.isNull(2) || c.isNull(3) || c.getInt(2) !in 0..1 ||
                (row.displayName != null && c.isNull(5))) return@use null
            AlbumRowProof(row,c.getString(1) == app.packageName,c.getInt(2) == 1,c.getString(3) == "image/jpeg",
                row.displayName == null || c.getString(5) == row.displayName,
                if (c.isNull(4)) null else c.getLong(4))
        }
    }

    override fun openOutput(row: AlbumMediaRow): OutputStream? =
        if (proves(row,inspect(row),true)) uri(row)?.let { resolver.openOutputStream(it,"w") } else null

    override fun openInput(row: AlbumMediaRow): InputStream? {
        val p = inspect(row)
        if (p == null || p.row !== row || !p.ownerMatches || !p.nameMatches || !p.jpegMime) return null
        return uri(row)?.let(resolver::openInputStream)
    }

    private val pendingSelection = "${MediaStore.MediaColumns.IS_PENDING}=? AND " +
        "${MediaStore.MediaColumns.OWNER_PACKAGE_NAME}=? AND ${MediaStore.MediaColumns.DISPLAY_NAME}=?"
    private fun selectionArgs(row: AlbumMediaRow): Array<String>? =
        row.displayName?.let { arrayOf("1",app.packageName,it) }

    override fun finalizePending(row: AlbumMediaRow): Int {
        if (!proves(row,inspect(row),true)) return 0
        val exact = uri(row) ?: return 0
        val args = selectionArgs(row) ?: return 0
        return resolver.update(exact,ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING,0) },
            pendingSelection,args)
    }

    override fun deletePending(row: AlbumMediaRow): Int {
        if (!proves(row,inspect(row),true)) return 0
        val exact = uri(row) ?: return 0
        val args = selectionArgs(row) ?: return 0
        // Never unconditionally mutate or delete an item after its pending ownership changes.
        return resolver.delete(exact,pendingSelection,args)
    }
}
