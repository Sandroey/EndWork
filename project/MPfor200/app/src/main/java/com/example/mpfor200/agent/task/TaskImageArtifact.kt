package com.example.mpfor200.agent.task

/** Metadata for an immutable, app-private full image. No absolute path or image bytes in task wire. */
internal data class TaskImageArtifact(
    val artifactId: String, val byteCount: Long, val sha256: String,
    val width: Int, val height: Int, val mimeType: String
) {
    init {
        require(validTaskId(artifactId) && byteCount > 0 && sha256.matches(Regex("[0-9a-f]{64}")))
        require(width > 0 && height > 0 && mimeType in setOf("image/jpeg","image/png","image/webp"))
    }
}
internal data class LocalImageInfo(val width: Int, val height: Int, val mimeType: String)
/** Full image decoder/verification boundary; JVM tests inject a synthetic probe. */
internal fun interface LocalImageProbe { fun inspect(bytes: ByteArray): LocalImageInfo? }
