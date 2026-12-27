package com.example.mpfor200.agent.task

/**
 * A-stage state projection of a trusted private record. Flags describe stored metadata only:
 * neither an image artifact nor a historical receipt proves that the bytes can still be read.
 * This boundary has no camera, image decoder, gallery, permission or network capability.
 */
internal sealed interface LocalTaskResumeState {
    val record: PhotoTaskRecord

    data class Draft(override val record: PhotoTaskRecord) : LocalTaskResumeState
    data class Ready(override val record: PhotoTaskRecord) : LocalTaskResumeState
    data class Interrupted(override val record: PhotoTaskRecord,
        val hasArtifactMetadata: Boolean) : LocalTaskResumeState
    data class Review(override val record: PhotoTaskRecord,
        val hasArtifactMetadata: Boolean, val hasUnclaimedApproval: Boolean) : LocalTaskResumeState
    /** Unknown claimed save: read-only state. No implication that a known target exists or is finalized. */
    data class SaveRecovery(override val record: PhotoTaskRecord,
        val hasArtifactMetadata: Boolean, val hasKnownTarget: Boolean) : LocalTaskResumeState
    /** Historical receipt only; a present URI is not verification of current Gallery readability. */
    data class SavedHistory(override val record: PhotoTaskRecord,
        val hasGalleryReceipt: Boolean) : LocalTaskResumeState
    data class Cancelled(override val record: PhotoTaskRecord) : LocalTaskResumeState
}

internal object LocalTaskResume {
    /** Purely classify an already-resolved record. Opening a page does not recover or restart work. */
    fun classify(record: PhotoTaskRecord): LocalTaskResumeState {
        val hasArtifactMetadata = record.versions.singleOrNull {
            it.versionId == record.selectedVersionId
        }?.artifact != null
        return when (record.phase) {
            TaskPhase.DRAFT -> LocalTaskResumeState.Draft(record)
            TaskPhase.READY -> LocalTaskResumeState.Ready(record)
            TaskPhase.PROCESSING -> LocalTaskResumeState.Interrupted(record,hasArtifactMetadata)
            TaskPhase.AWAITING_CONFIRM -> {
                val approval = record.approval
                if (approval?.claimed == true) LocalTaskResumeState.SaveRecovery(
                    record,hasArtifactMetadata,approval.pendingGalleryUri != null
                ) else LocalTaskResumeState.Review(record,hasArtifactMetadata,approval != null)
            }
            TaskPhase.SAVED -> LocalTaskResumeState.SavedHistory(record,record.receipts.any {
                record.currentBinding(it.binding) && it.galleryUri != null
            })
            TaskPhase.CANCELLED -> LocalTaskResumeState.Cancelled(record)
        }
    }

    /**
     * For an explicit user request to interrupt a persisted PROCESSING state only, on the IO
     * dispatcher. A single store CAS invalidates old callbacks and preserves an existing version.
     * No automatic call on resume. Rejected may mean the atomic write has already completed:
     * the caller must block mutation and explicitly reread, not replay or infer the old state.
     */
    fun interruptProcessing(store: PhotoTaskStore, expected: TaskScope): TaskStoreResult =
        store.update(expected) { current ->
            require(current.phase == TaskPhase.PROCESSING && current.approval?.claimed != true)
            current.failProcessing(expected)
        }
}
