package com.example.mpfor200.agent.task

import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption

internal sealed interface TaskStoreResult {
    data class Found(val record: PhotoTaskRecord) : TaskStoreResult
    data object Absent : TaskStoreResult
    data object Legacy : TaskStoreResult
    data class Rejected(val reason: String) : TaskStoreResult
}

/** The caller injects an app-private directory and trusted local owner, never from Intent or model. */
internal fun interface AtomicTaskWriter { fun write(target: File, bytes: ByteArray) }

internal object LocalAtomicTaskWriter : AtomicTaskWriter {
    override fun write(target: File, bytes: ByteArray) {
        val path = target.toPath()
        val temp = Files.createTempFile(path.parent, ".photo-task-", ".tmp")
        try {
            FileOutputStream(temp.toFile()).use { out -> out.write(bytes); out.fd.sync() }
            // Do not fall back to a non-atomic overwrite if the volume cannot support this.
            Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            runCatching { Files.deleteIfExists(temp) }
        }
    }
}

/** IO-only API; call from Dispatchers.IO. Single-process writer lock shared across instances. */
internal class PhotoTaskStore(private val directory: File, private val ownerId: String,
    private val writer: AtomicTaskWriter = LocalAtomicTaskWriter) {
    private val root = directory.absoluteFile.toPath().normalize()
    init { require(validTaskId(ownerId)) }

    fun createDraft(task: PhotoTask, rawLocalText: String): TaskStoreResult = synchronized(lock) {
        if (!task.policy.strictLocal || task.revision != 1) return@synchronized TaskStoreResult.Rejected("m1_local_only")
        try {
            when (readLocked(task.taskId)) {
                TaskStoreResult.Absent -> Unit
                else -> return@synchronized TaskStoreResult.Rejected("already_exists_or_invalid")
            }
            val record = PhotoTaskRecord(ownerId, task, history = LocalTaskHistory(listOf(rawLocalText)))
            persist(record)
            TaskStoreResult.Found(record)
        } catch (_: Exception) { TaskStoreResult.Rejected("store_write_failed") }
    }
    fun read(taskId: String): TaskStoreResult = synchronized(lock) { readLocked(taskId) }

    /** Only absence of the extra is legacy. Empty/malformed/missing/corrupt explicit ID fails closed. */
    fun resolve(taskId: String?, explicitId: Boolean = taskId != null): TaskStoreResult = synchronized(lock) {
        if (!explicitId && taskId == null) return@synchronized TaskStoreResult.Legacy
        if (!explicitId || taskId == null) return@synchronized TaskStoreResult.Rejected("invalid_task_id")
        when (val result = readLocked(taskId)) {
            TaskStoreResult.Absent -> TaskStoreResult.Rejected("task_not_found")
            else -> result
        }
    }

    /** CAS on owner, task/revision, generation, shot/run/version. Transition must be pure and trusted code. */
    fun update(expected: TaskScope, transition: (PhotoTaskRecord) -> PhotoTaskRecord): TaskStoreResult = synchronized(lock) {
        val current = readLocked(expected.ref.taskId)
        if (current !is TaskStoreResult.Found || !current.record.matches(expected))
            return@synchronized TaskStoreResult.Rejected("stale_or_missing_scope")
        val next = try {
            transition(current.record).also {
                require(it.ownerId == ownerId && it.task.taskId == current.record.task.taskId &&
                    it.generation == Math.addExact(current.record.generation, 1L) &&
                    it.task.revision.toLong() in current.record.task.revision.toLong()..current.record.task.revision.toLong() + 1L)
            }
        } catch (_: Exception) { return@synchronized TaskStoreResult.Rejected("invalid_transition") }
        // Defend against a re-entrant store update; only one CAS can commit.
        val beforeWrite = readLocked(expected.ref.taskId)
        if (beforeWrite !is TaskStoreResult.Found || !beforeWrite.record.matches(expected))
            return@synchronized TaskStoreResult.Rejected("stale_or_missing_scope")
        try { persist(next); TaskStoreResult.Found(next) }
        catch (_: Exception) { TaskStoreResult.Rejected("store_write_failed") }
    }

    private fun file(id: String): File {
        require(validTaskId(id) && !Files.isSymbolicLink(root))
        val path = root.resolve("$id.json").normalize()
        require(path.parent == root && !Files.isSymbolicLink(path))
        return path.toFile()
    }
    private fun readLocked(id: String): TaskStoreResult {
        if (!validTaskId(id)) return TaskStoreResult.Rejected("invalid_task_id")
        return try {
            val file = file(id).toPath()
            if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) return TaskStoreResult.Absent
            taskJsonRequire(Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS) && Files.size(file) <= StrictTaskJson.MAX_BYTES)
            val bytes = Files.readAllBytes(file)
            taskJsonRequire(bytes.size <= StrictTaskJson.MAX_BYTES)
            val text = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
            val record = PhotoTaskRecordCodec.decode(text)
            taskJsonRequire(record.ownerId == ownerId && record.task.taskId == id && record.task.policy.strictLocal)
            TaskStoreResult.Found(record)
        } catch (_: Exception) { TaskStoreResult.Rejected("invalid_store") }
    }
    private fun persist(record: PhotoTaskRecord) {
        require(record.ownerId == ownerId && record.task.policy.strictLocal)
        val target = file(record.task.taskId)
        Files.createDirectories(root)
        require(Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(root))
        val bytes = PhotoTaskRecordCodec.encode(record).toByteArray(Charsets.UTF_8)
        taskJsonRequire(bytes.size <= StrictTaskJson.MAX_BYTES)
        writer.write(target,bytes)
    }
    private companion object { val lock = Any() }
}
