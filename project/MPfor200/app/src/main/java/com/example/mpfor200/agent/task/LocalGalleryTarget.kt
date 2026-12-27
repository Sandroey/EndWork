package com.example.mpfor200.agent.task

import java.security.MessageDigest
import java.io.InputStream

/** Exact M1 self-owned Gallery target; no model text, paths or arbitrary collection IDs. */
@ConsistentCopyVisibility
internal data class LocalGalleryTarget private constructor(
    val displayName: String, val relativePath: String, val mimeType: String
) {
    companion object {
        const val COLLECTION = "content://media/external_primary/images/media"
        private val uriPattern = Regex("""content://media/external_primary/images/media/([1-9][0-9]*)""")
        fun rowId(uri: String): Long? = uriPattern.matchEntire(uri)?.groupValues?.get(1)?.toLongOrNull()
        fun of(binding: SaveBinding, artifact: TaskImageArtifact): LocalGalleryTarget {
            require(binding.versionId == artifact.artifactId)
            val key = listOf(binding.ownerId, binding.ref.taskId, binding.ref.revision.toString(), binding.versionId,
                binding.actionId, binding.approvalId, artifact.sha256, artifact.byteCount.toString(),
                artifact.width.toString(), artifact.height.toString(), artifact.mimeType).joinToString("\u0000")
            val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
                .joinToString("") { (it.toInt() and 255).toString(16).padStart(2,'0') }
            val ext = when (artifact.mimeType) {
                "image/jpeg" -> "jpg"
                "image/png" -> "png"
                "image/webp" -> "webp"
                else -> error("unsupported_mime")
            }
            return LocalGalleryTarget("ns-local-$digest.$ext","Pictures/NegativeSpace/",artifact.mimeType)
        }
    }
    fun matches(row: LocalGalleryRow, packageName: String, expectedUri: String? = null): Boolean =
        row.id > 0 && (expectedUri == null || rowId(expectedUri) == row.id) &&
            row.ownerPackage == packageName && row.displayName == displayName &&
            row.relativePath == relativePath && row.mimeType == mimeType && row.pending in 0..1
}
internal data class LocalGalleryRow(val id: Long,val ownerPackage: String?,val displayName: String?,
    val relativePath: String?,val mimeType: String?,val pending: Int)

/** Independent authorization recheck for actual adapter; no external URI trust or historical receipt writes. */
internal object LocalGalleryClaimGuard {
    fun matchesArtifactBytes(artifact: TaskImageArtifact, bytes: ByteArray): Boolean =
        bytes.size.toLong() == artifact.byteCount &&
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { (it.toInt() and 255).toString(16).padStart(2,'0') } == artifact.sha256
    fun allows(record: PhotoTaskRecord?,binding: SaveBinding,artifact: TaskImageArtifact,uri: String? = null): Boolean {
        if (record == null || record.phase != TaskPhase.AWAITING_CONFIRM || !record.task.policy.strictLocal ||
            "save_gallery" !in record.task.allowedTools || !record.currentBinding(binding)) return false
        val a = record.approval ?: return false
        val v = record.versions.singleOrNull { it.versionId == binding.versionId } ?: return false
        return a.claimed && a.binding == binding && binding in record.claims &&
            v.artifact == artifact && a.pendingGalleryUri == uri &&
            (uri == null || LocalGalleryTarget.rowId(uri) != null)
    }
}

/** Exact bounded stream, including EOF; size alone is not success, executor separately verifies hash + pixels. */
internal fun readExactGalleryBytes(stream: InputStream, expected: Long, maxBytes: Int = 64 * 1024 * 1024): ByteArray? {
    if (expected !in 1L..maxBytes.toLong()) return null
    val bytes = ByteArray(expected.toInt())
    var n = 0
    while (n < bytes.size) {
        val count = stream.read(bytes,n,bytes.size - n)
        if (count <= 0) return null
        n += count
    }
    return if (stream.read() == -1) bytes else null
}
