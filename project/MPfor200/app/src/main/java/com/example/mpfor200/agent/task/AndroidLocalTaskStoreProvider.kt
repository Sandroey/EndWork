package com.example.mpfor200.agent.task

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption

internal sealed interface LocalTaskStoreAccess {
    data class Found(val ownerId: String, val store: PhotoTaskStore, val artifactRoot: File) : LocalTaskStoreAccess
    data class Rejected(val reason: String) : LocalTaskStoreAccess
}

/**
 * Single app-private owner, independent of login, Intent and UI lifecycle.
 * noBackupFilesDir prevents ordinary Android backup of task history/artifacts.
 * Calls perform local IO and belong on Dispatchers.IO.
 */
internal object AndroidLocalTaskStoreProvider {
    private val lock = Any()
    private val ownerPattern = Regex("owner_[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")

    fun get(context: Context): LocalTaskStoreAccess =
        try { open(File(context.noBackupFilesDir, "photo_tasks/v1")) }
        catch (_: Exception) { LocalTaskStoreAccess.Rejected("private_store_unavailable") }

    /** Pure entry for temporary-directory tests. Never pass a user/model-derived path. */
    internal fun open(directory: File): LocalTaskStoreAccess = synchronized(lock) {
        try {
            val root = directory.absoluteFile.toPath().normalize()
            if (Files.exists(root, LinkOption.NOFOLLOW_LINKS) && !Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS))
                return@synchronized LocalTaskStoreAccess.Rejected("invalid_private_store")
            Files.createDirectories(root)
            val ownerPath = root.resolve("owner.id")
            val owner = if (Files.exists(ownerPath, LinkOption.NOFOLLOW_LINKS)) {
                if (!Files.isRegularFile(ownerPath, LinkOption.NOFOLLOW_LINKS) || Files.size(ownerPath) !in 1L..128L)
                    return@synchronized LocalTaskStoreAccess.Rejected("invalid_local_owner")
                Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(Files.readAllBytes(ownerPath))).toString().also {
                    if (!ownerPattern.matches(it)) return@synchronized LocalTaskStoreAccess.Rejected("invalid_local_owner")
                }
            } else {
                // Missing identity with any existing data is not a new installation.
                if (Files.newDirectoryStream(root).use { it.iterator().hasNext() })
                    return@synchronized LocalTaskStoreAccess.Rejected("local_owner_missing")
                newTaskId("owner").also { id ->
                    check(ownerPattern.matches(id))
                    val temp = Files.createTempFile(root, ".owner-", ".tmp")
                    try {
                        FileOutputStream(temp.toFile()).use { out -> out.write(id.toByteArray(Charsets.UTF_8)); out.fd.sync() }
                        Files.move(temp, ownerPath, StandardCopyOption.ATOMIC_MOVE)
                    } finally { runCatching { Files.deleteIfExists(temp) } }
                }
            }
            val records = root.resolve("records")
            val artifacts = root.resolve("artifacts")
            if (listOf(records,artifacts).any { Files.exists(it,LinkOption.NOFOLLOW_LINKS) && !Files.isDirectory(it,LinkOption.NOFOLLOW_LINKS) })
                return@synchronized LocalTaskStoreAccess.Rejected("invalid_private_store")
            LocalTaskStoreAccess.Found(owner, PhotoTaskStore(records.toFile(),owner), artifacts.toFile())
        } catch (_: Exception) { LocalTaskStoreAccess.Rejected("private_store_unavailable") }
    }
}
