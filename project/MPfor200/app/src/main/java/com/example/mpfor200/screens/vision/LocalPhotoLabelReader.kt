package com.example.mpfor200.screens.vision

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Build
import android.provider.BaseColumns
import android.provider.MediaStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.LinkOption

/**
 * Local labels only: called by the explicit "本机智能标签" panel action, never by public
 * search initialization, a restored session or any remote result. No PhotoLabels.init,
 * gallery enumeration, image decoding or inference. The UI cancels its scope/discards
 * generation-mismatched results when the panel closes or its context changes.
 *
 * This release exposes DeviceSample only. A future confirmed-selection or current-save
 * callback needs its own audited registration; a string alone cannot prove a user choice.
 */
internal object LocalPhotoLabelReader {
    suspend fun readDeviceSample(context: Context): LocalLabelCatalogResult =
        withContext(Dispatchers.IO) {
            val work = currentCoroutineContext()
            val check = { work.ensureActive() }
            check()
            val app = context.applicationContext
            val enabled = try {
                app.visionPrefs().getBoolean(VisionTool.Labels.name, true)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                return@withContext LocalLabelCatalogResult.Unavailable
            }
            check()
            if (!enabled) return@withContext LocalLabelCatalogResult.Disabled
            // There is no reliable automatic owner proof for the old media API.
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                return@withContext LocalLabelCatalogResult.Loaded(
                    entries = emptyList(), labels = emptyList(), topics = emptyList(),
                    inspected = 0, authorized = 0, unavailableCount = 0, noLabelsCount = 0,
                    duplicateCount = 0
                )
            }
            LocalLabelCatalogLoader.load(
                source = LocalLabelSource.DeviceSample.forUserOpenedPanel(),
                enabled = true,
                store = AndroidExistingLabelStore(app),
                access = AndroidOwnedLabelAccess(app),
                checkActive = check
            ).also { check() }
        }
}

private class AndroidExistingLabelStore(private val context: Context) : ExistingLabelStore {
    override fun open(): LabelStoreOpen {
        val root = context.noBackupFilesDir.toPath().toAbsolutePath().normalize()
        val file = root.resolve("capture_labels.db")
        return try {
            if (file.parent != root || !Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
                return LabelStoreOpen.Unavailable
            }
            if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) return LabelStoreOpen.Missing
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                return LabelStoreOpen.Unavailable
            }
            // Opening an existing absolute, non-symlink file in read-only mode only.
            // No SQLiteOpenHelper, schema setup, PRAGMA, migration, or write path.
            val db = SQLiteDatabase.openDatabase(file.toString(), null, SQLiteDatabase.OPEN_READONLY)
            LabelStoreOpen.Opened(AndroidExistingLabelSession(db))
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            LabelStoreOpen.Unavailable
        }
    }
}

private class AndroidExistingLabelSession(private val db: SQLiteDatabase) : ExistingLabelSession {
    override fun candidateUriKeys(limit: Int): List<String> {
        // CASE bounds corrupt URI keys before Cursor#getString. A malformed row counts
        // toward the same finite window; do not scan further to replace it.
        val boundedLimit = limit.coerceIn(0, LOCAL_LABEL_MAX_DEVICE_KEYS)
        if (boundedLimit == 0) return emptyList()
        return db.rawQuery(
            "SELECT CASE WHEN length(CAST(uri AS BLOB)) <= ? THEN uri ELSE NULL END " +
                "FROM labels ORDER BY rowid DESC LIMIT ?",
            arrayOf(LOCAL_LABEL_MAX_URI_BYTES.toString(), boundedLimit.toString())
        ).use { rows ->
            buildList {
                while (size < boundedLimit && rows.moveToNext()) {
                    // The empty sentinel is rejected by the strict URI parser.
                    add(if (rows.isNull(0) || rows.getType(0) != Cursor.FIELD_TYPE_STRING) "" else rows.getString(0))
                }
            }
        }
    }

    override fun tagsFor(exactUri: String): String? {
        // Revalidate the exact key; access proof is checked by the catalog loader before
        // this call. Length is checked in SQL before materializing a corrupt large value.
        check(LocalMediaLabelUri.parse(exactUri) != null)
        return db.rawQuery(
            "SELECT CASE WHEN length(CAST(tags AS BLOB)) <= ? THEN tags ELSE NULL END " +
                "FROM labels WHERE uri = ? LIMIT 2",
            arrayOf(LOCAL_LABEL_MAX_JSON_BYTES.toString(), exactUri)
        ).use { rows ->
            if (!rows.moveToFirst()) return@use null
            if (rows.isNull(0) || rows.getType(0) != Cursor.FIELD_TYPE_STRING) {
                error("Unavailable label row")
            }
            val tags = rows.getString(0)
            check(!rows.moveToNext()) { "Ambiguous label row" }
            tags
        }
    }

    override fun close() = db.close()
}

/** Only the own-app, current visible exact MediaStore row can authorize automatic reads. */
private class AndroidOwnedLabelAccess(private val context: Context) : LocalLabelUriAccess {
    override fun permits(uri: LocalMediaLabelUri, proof: LocalLabelProof): Boolean {
        if (proof != LocalLabelProof.DeviceOwned ||
            Build.VERSION.SDK_INT < Build.VERSION_CODES.Q
        ) return false
        val exact = Uri.parse(uri.exact)
        if (exact.toString() != uri.exact) return false
        val columns = mutableListOf(
            BaseColumns._ID, MediaStore.MediaColumns.OWNER_PACKAGE_NAME,
            MediaStore.MediaColumns.IS_PENDING
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            columns += MediaStore.MediaColumns.IS_TRASHED
        }
        return try {
            // Query one previously indexed URI, never a MediaStore collection or a path.
            // The OS/provider controls visibility. No permission request or pixel read.
            context.contentResolver.query(
                exact, columns.toTypedArray(), null, null, null
            )?.use { row ->
                if (!row.moveToFirst()) return@use false
                val id = row.integer(BaseColumns._ID) ?: return@use false
                val ownerIndex = row.getColumnIndex(MediaStore.MediaColumns.OWNER_PACKAGE_NAME)
                if (id != uri.id || ownerIndex < 0 || row.isNull(ownerIndex) ||
                    row.getType(ownerIndex) != Cursor.FIELD_TYPE_STRING ||
                    row.getString(ownerIndex) != context.packageName
                ) return@use false
                if (row.integer(MediaStore.MediaColumns.IS_PENDING) != 0L) return@use false
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                    row.integer(MediaStore.MediaColumns.IS_TRASHED) != 0L
                ) return@use false
                // Unknown/missing owner, revoked access, stale or ambiguous rows fail closed.
                !row.moveToNext()
            } ?: false
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            false
        }
    }

    private fun Cursor.integer(column: String): Long? {
        val index = getColumnIndex(column)
        if (index < 0 || isNull(index) || getType(index) != Cursor.FIELD_TYPE_INTEGER) return null
        return getLong(index)
    }
}
