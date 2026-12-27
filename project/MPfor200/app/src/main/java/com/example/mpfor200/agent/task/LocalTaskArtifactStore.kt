package com.example.mpfor200.agent.task

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/** Private, write-once version store. All operations are local IO; no downscaling or remote adapter. */
internal class LocalTaskArtifactStore(
    directory: File,
    private val probe: LocalImageProbe,
    private val maxBytes: Int = 64 * 1024 * 1024
) {
    private val root = directory.absoluteFile.toPath().normalize()
    init { require(maxBytes > 0) }

    fun write(scope: TaskScope, versionId: String, bytes: ByteArray): TaskImageArtifact = synchronized(lock) {
        require(scope.shotId != null && scope.runId != null)
        require(bytes.size in 1..maxBytes)
        val stable = bytes.clone()
        val info = requireNotNull(probe.inspect(stable))
        val ref = TaskImageArtifact(versionId,stable.size.toLong(),sha256(stable),info.width,info.height,info.mimeType)
        val path = path(scope.ref.taskId,versionId)
        require(!Files.exists(path, LinkOption.NOFOLLOW_LINKS))
        Files.createDirectories(path.parent)
        checkDirectory(root)
        checkDirectory(path.parent)
        val temp = Files.createTempFile(path.parent,".artifact-",".tmp")
        try {
            FileOutputStream(temp.toFile()).use { out -> out.write(stable); out.fd.sync() }
            // Ownership is per opaque version ID. Never replace an original or prior candidate.
            require(!Files.exists(path,LinkOption.NOFOLLOW_LINKS))
            Files.move(temp,path,StandardCopyOption.ATOMIC_MOVE)
            require(verifyBytes(ref,readFile(path,ref)))
            ref
        } finally { runCatching { Files.deleteIfExists(temp) } }
    }

    /** Caller provides a version from the current trusted record, not a model/Intent file path. */
    fun read(scope: TaskScope, version: TaskVersion): ByteArray = synchronized(lock) {
        require(scope.ref.revision == version.revision && scope.shotId == version.shotId)
        val ref = requireNotNull(version.artifact)
        require(ref.artifactId == version.versionId)
        val path = path(scope.ref.taskId,ref.artifactId)
        val bytes = readFile(path,ref)
        require(verifyBytes(ref,bytes))
        bytes
    }

    fun verifyBytes(ref: TaskImageArtifact, bytes: ByteArray): Boolean {
        if (bytes.size !in 1..maxBytes || bytes.size.toLong() != ref.byteCount || sha256(bytes) != ref.sha256) return false
        val info = try { probe.inspect(bytes) } catch (_: Exception) { null } ?: return false
        return info.width == ref.width && info.height == ref.height && info.mimeType == ref.mimeType
    }

    private fun checkDirectory(path: Path) {
        if (Files.exists(path,LinkOption.NOFOLLOW_LINKS)) require(Files.isDirectory(path,LinkOption.NOFOLLOW_LINKS))
    }
    private fun path(taskId: String,versionId: String): Path {
        require(validTaskId(taskId) && validTaskId(versionId))
        checkDirectory(root)
        val dir = root.resolve(taskId).normalize()
        require(dir.parent == root)
        checkDirectory(dir)
        val path = dir.resolve("$versionId.img").normalize()
        require(path.parent == dir && !Files.isSymbolicLink(path))
        return path
    }
    private fun readFile(path: Path,ref: TaskImageArtifact): ByteArray {
        require(ref.byteCount in 1L..maxBytes.toLong() &&
            Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS) && Files.size(path) == ref.byteCount)
        return Files.readAllBytes(path).also { require(it.size.toLong() == ref.byteCount) }
    }
    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { (it.toInt() and 255).toString(16).padStart(2,'0') }
    private companion object { val lock = Any() }
}
