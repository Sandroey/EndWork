package com.example.mpfor200.agent.task

internal sealed interface GalleryAllocation {
    data class Pending(val uri: String) : GalleryAllocation {
        init { require(validLocalGalleryUri(uri)) }
    }
    /** Adapter has positive evidence that it did not allocate a row or file. */
    data object NotCreated : GalleryAllocation
    /** Allocation may have occurred; no automatic attempt is safe. */
    data object Unknown : GalleryAllocation
}
internal sealed interface GalleryReadback {
    /** Raw final bytes from this exact URI; finalized means not a pending MediaStore row. */
    data class Readable(val bytes: ByteArray, val finalized: Boolean) : GalleryReadback
    /** Trusted adapter verified this exact target does not exist. */
    data object Absent : GalleryReadback
    data object Unknown : GalleryReadback
}

/**
 * No network, upload, publish or model capability. Production adapter binds every row operation to the durable approval and immutable artifact.
 * Each write must target only the pending URI supplied by prepare; never allocate a new one.
 * Methods perform bounded local IO. An exception does not prove an absent side effect.
 */
internal interface LocalGallerySaveAdapter {
    fun prepare(binding: SaveBinding, artifact: TaskImageArtifact): GalleryAllocation
    fun writeFinalize(binding: SaveBinding, artifact: TaskImageArtifact, uri: String, bytes: ByteArray)
    fun readBack(binding: SaveBinding, artifact: TaskImageArtifact, uri: String): GalleryReadback
    /** Optional read-only lookup by this exact deterministic binding; must never allocate. */
    fun findAllocated(binding: SaveBinding, artifact: TaskImageArtifact): GalleryAllocation = GalleryAllocation.Unknown
}

/** Only deterministic, already-whitelisted local operations, no remote tool or fallback. */
internal fun interface LocalImageProcessor {
    fun apply(step: LocalToolStep, input: ByteArray): ByteArray
    fun supports(step: LocalToolStep): Boolean = true
}
internal class LocalToolStep(val tool: String, args: Map<String, Any?> = emptyMap()) {
    val args: Map<String, Any?> = java.util.Collections.unmodifiableMap(LinkedHashMap(args))
}
internal sealed interface LocalTaskExecution {
    data class Updated(val record: PhotoTaskRecord, val manualProtectionReview: Boolean = false) : LocalTaskExecution
    /** No new image version or improvement; retain the selected readable version. */
    data class Preserved(val record: PhotoTaskRecord, val reason: String) : LocalTaskExecution
    /** duplicate=true is historical receipt, not a new check of current Gallery readability. */
    data class Saved(val record: PhotoTaskRecord, val receipt: LocalSaveReceipt, val duplicate: Boolean = false) : LocalTaskExecution
    data class Rejected(val reason: String) : LocalTaskExecution
    data class SaveFailed(val record: PhotoTaskRecord, val reason: String) : LocalTaskExecution
    /** Possibly already allocated/written: no write or re-allocation is allowed automatically. */
    data class RecoveryRequired(val reason: String, val knownUri: String? = null) : LocalTaskExecution
}
