package com.example.mpfor200.agent.task

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.MediaStore

/**
 * Android Q+ scoped storage, only one deterministic app-owned image row per persisted approval.
 * No broad media permission, directory scan, deletion, import, upload, or legacy storage fallback.
 * Executor calls on IO; unknown allocation/readback is never retried automatically.
 */
internal class AndroidLocalGallerySaveAdapter(context: Context, private val store: PhotoTaskStore) : LocalGallerySaveAdapter {
    private val resolver = context.applicationContext.contentResolver
    private val packageName = context.applicationContext.packageName
    private fun current(binding: SaveBinding) =
        (store.read(binding.ref.taskId) as? TaskStoreResult.Found)?.record
    private fun claimed(binding: SaveBinding, artifact: TaskImageArtifact, uri: String? = null) =
        LocalGalleryClaimGuard.allows(current(binding),binding,artifact,uri)
    private val collection: Uri get() = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    private val supported get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    override fun prepare(binding: SaveBinding,artifact: TaskImageArtifact): GalleryAllocation {
        if (!supported) return GalleryAllocation.NotCreated
        if (!claimed(binding,artifact)) return GalleryAllocation.Unknown
        val key = LocalGalleryTarget.of(binding,artifact)
        // An unreadable query or a found/ambiguous prior row must be reconciled; never insert over it.
        val existing = findRows(key) ?: return GalleryAllocation.Unknown
        if (existing.isNotEmpty() || !claimed(binding,artifact)) return GalleryAllocation.Unknown
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME,key.displayName)
            put(MediaStore.MediaColumns.MIME_TYPE,key.mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH,key.relativePath)
            put(MediaStore.MediaColumns.IS_PENDING,1)
        }
        // insert() may have created a row before it failed; null/exception is unknown, never retry.
        val uri = resolver.insert(collection,values)?.toString() ?: return GalleryAllocation.Unknown
        if (LocalGalleryTarget.rowId(uri) == null) return GalleryAllocation.Unknown
        // The executor persists the exact returned URI before asking us to write. Recheck all row
        // attributes then (including ownership, pending state and deterministic binding).
        return GalleryAllocation.Pending(uri)
    }

    override fun writeFinalize(binding: SaveBinding, artifact: TaskImageArtifact, uri: String, bytes: ByteArray) {
        require(supported && claimed(binding,artifact,uri) && LocalGalleryClaimGuard.matchesArtifactBytes(artifact,bytes))
        val key = LocalGalleryTarget.of(binding,artifact)
        require(exactRow(key,uri)?.pending == 1 && claimed(binding,artifact,uri))
        val target = Uri.parse(uri)
        val fd = requireNotNull(resolver.openFileDescriptor(target,"wt"))
        ParcelFileDescriptor.AutoCloseOutputStream(fd).use { out ->
            out.write(bytes)
            out.flush()
            out.fd.sync()
        }
        // Finalize only this still-pending exact row. Any exception goes to read-only reconciliation.
        require(claimed(binding,artifact,uri) && exactRow(key,uri)?.pending == 1)
        val values = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING,0) }
        require(resolver.update(target,values,selection + " AND " + MediaStore.MediaColumns.IS_PENDING + " = 1",
            args(key)) == 1)
    }

    override fun readBack(binding: SaveBinding, artifact: TaskImageArtifact, uri: String): GalleryReadback {
        if (!supported || !claimed(binding,artifact,uri)) return GalleryReadback.Unknown
        val key = LocalGalleryTarget.of(binding,artifact)
        // A permission-filtered empty cursor or missing owner may hide a row; never treat it
        // as positive absence. Pending rows are not completed and never rewritten on recovery.
        if (exactRow(key,uri)?.pending != 0) return GalleryReadback.Unknown
        val bytes = try { resolver.openInputStream(Uri.parse(uri))?.use {
            readExactGalleryBytes(it,artifact.byteCount)
        } } catch (_: OutOfMemoryError) { null } ?: return GalleryReadback.Unknown
        if (!claimed(binding,artifact,uri) || exactRow(key,uri)?.pending != 0) return GalleryReadback.Unknown
        // Executor separately verifies original digest, exact decoded dimensions/mime and readability.
        return GalleryReadback.Readable(bytes,true)
    }

    override fun findAllocated(binding: SaveBinding,artifact: TaskImageArtifact): GalleryAllocation {
        if (!supported || !claimed(binding,artifact)) return GalleryAllocation.Unknown
        val row = findRows(LocalGalleryTarget.of(binding,artifact))?.singleOrNull() ?: return GalleryAllocation.Unknown
        val uri = "$collection/${row.id}"
        return if (LocalGalleryTarget.rowId(uri) != null) GalleryAllocation.Pending(uri) else GalleryAllocation.Unknown
    }

    private fun exactRow(key: LocalGalleryTarget,uri: String): LocalGalleryRow? {
        if (LocalGalleryTarget.rowId(uri) == null) return null
        return rows(Uri.parse(uri),null,null)?.singleOrNull()?.takeIf { key.matches(it,packageName,uri) }
    }
    private fun findRows(key: LocalGalleryTarget): List<LocalGalleryRow>? =
        rows(collection,selection,args(key))?.takeIf { result -> result.all { key.matches(it,packageName) } }

    private val selection = listOf(MediaStore.MediaColumns.OWNER_PACKAGE_NAME,MediaStore.MediaColumns.DISPLAY_NAME,
        MediaStore.MediaColumns.RELATIVE_PATH,MediaStore.MediaColumns.MIME_TYPE).joinToString(" AND ") { "$it = ?" }
    private fun args(key: LocalGalleryTarget) = arrayOf(packageName,key.displayName,key.relativePath,key.mimeType)
    private val projection = arrayOf(MediaStore.MediaColumns._ID,MediaStore.MediaColumns.OWNER_PACKAGE_NAME,
        MediaStore.MediaColumns.DISPLAY_NAME,MediaStore.MediaColumns.RELATIVE_PATH,
        MediaStore.MediaColumns.MIME_TYPE,MediaStore.MediaColumns.IS_PENDING)

    @Suppress("DEPRECATION")
    private fun rows(uri: Uri,sql: String?,values: Array<String>?): List<LocalGalleryRow>? {
        if (!supported) return null
        return try {
            val cursor = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val query = Bundle().apply {
                    putInt(MediaStore.QUERY_ARG_MATCH_PENDING,MediaStore.MATCH_INCLUDE)
                    if (sql != null) putString(ContentResolver.QUERY_ARG_SQL_SELECTION,sql)
                    if (values != null) putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS,values)
                }
                resolver.query(uri,projection,query,null)
            } else resolver.query(MediaStore.setIncludePending(uri),projection,sql,values,null)
            cursor?.use { c ->
                // Zero and one rows only. Ambiguous or missing projection cannot authorize any row.
                if (c.count !in 0..1) return null
                val columns = projection.map(c::getColumnIndexOrThrow)
                if (!c.moveToFirst()) return emptyList()
                if (c.isNull(columns[0]) || c.isNull(columns[5])) return null
                listOf(LocalGalleryRow(c.getLong(columns[0]),c.getString(columns[1]),c.getString(columns[2]),
                    c.getString(columns[3]),c.getString(columns[4]),c.getInt(columns[5])))
            }
        } catch (_: Exception) { null }
    }
}
