package com.example.mpfor200.agent.task

import kotlinx.coroutines.CancellationException

/**
 * M1 local executor. No ApiClient, old AgentOrchestrator.commit, network queue or cloud fallback.
 * Call on IO thread with trusted store scope. Gallery adapter is injected; Android runtime uses only the owned local MediaStore adapter.
 */
internal class LocalTaskExecutor(
    private val store: PhotoTaskStore,
    private val artifacts: LocalTaskArtifactStore,
    private val processor: LocalImageProcessor,
    private val gallery: LocalGallerySaveAdapter
) {
    private fun current(expected: TaskScope): PhotoTaskRecord? =
        (store.read(expected.ref.taskId) as? TaskStoreResult.Found)?.record?.takeIf { it.matches(expected) }
    private fun selected(record: PhotoTaskRecord): TaskVersion? =
        record.versions.firstOrNull { it.versionId == record.selectedVersionId }

    /** A real user shutter must already have started a shot. Stores exactly the supplied local bytes. */
    fun captureOriginal(expected: TaskScope, bytes: ByteArray, versionId: String = newTaskId("version")): LocalTaskExecution {
        val r = current(expected) ?: return LocalTaskExecution.Rejected("stale_or_missing_scope")
        if (r.phase != TaskPhase.PROCESSING || r.selectedVersionId != null ||
            r.task.allowedTools.none { it in PhotoTaskV1.localTools })
            return LocalTaskExecution.Rejected("capture_not_allowed")
        return try {
            val artifact = artifacts.write(expected,versionId,bytes)
            accept(expected,artifact,r.task.protect.isNotEmpty())
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { processingFailed(expected,"source_unreadable") }
    }

    /** Start a new run before calling. Every step is preflighted and rechecked before its side effect. */
    fun processCandidate(expected: TaskScope, steps: List<LocalToolStep>, versionId: String = newTaskId("version")): LocalTaskExecution {
        val r = current(expected) ?: return LocalTaskExecution.Rejected("stale_or_missing_scope")
        val plan = frozenList(steps)
        val source = selected(r) ?: return LocalTaskExecution.Rejected("missing_source")
        val originalRef = source.artifact ?: return LocalTaskExecution.Rejected("missing_artifact")
        if (r.phase != TaskPhase.PROCESSING || plan.isEmpty() ||
            plan.any { it.tool == "save_gallery" || !processor.supports(it) || PhotoTaskPolicy.local(r,expected,it.tool,it.args) != TaskGateDecision.Allowed })
            return processingFailed(expected,"plan_not_allowed")
        return try {
            val originalBytes = artifacts.read(expected,source)
            // No mask/region verifier in M1. A hard-protection task never automatically edits
            // the selected image or claims that text/faces/background are preserved by a filter.
            if (r.task.protect.isNotEmpty() && plan.any { it.tool != "analyze" })
                return preserve(expected,"protected_source_kept")
            var bytes = originalBytes
            for (step in plan) {
                val live = current(expected) ?: return LocalTaskExecution.Rejected("stale_scope")
                if (PhotoTaskPolicy.local(live,expected,step.tool,step.args) != TaskGateDecision.Allowed)
                    return processingFailed(expected,"tool_not_allowed")
                bytes = processor.apply(step,bytes)
            }
            if (current(expected) == null) return LocalTaskExecution.Rejected("stale_scope")
            if (bytes.contentEquals(originalBytes)) return preserve(expected,"no_local_pixel_change")
            val candidate = artifacts.write(expected,versionId,bytes)
            if (candidate.width != originalRef.width || candidate.height != originalRef.height)
                return processingFailed(expected,"unexpected_dimensions")
            // A readable image alone proves neither region protection nor quality improvement.
            accept(expected,candidate,r.task.protect.isNotEmpty())
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { processingFailed(expected,"processor_or_artifact_failed") }
    }

    fun rollback(expected: TaskScope,targetVersionId: String): LocalTaskExecution {
        val r = current(expected) ?: return LocalTaskExecution.Rejected("stale_or_missing_scope")
        val version = r.versions.firstOrNull { it.versionId == targetVersionId }
            ?: return LocalTaskExecution.Rejected("missing_version")
        try { artifacts.read(expected,version) }
        catch (_: Exception) { return LocalTaskExecution.Rejected("rollback_target_unreadable") }
        val updated = store.update(expected) { it.rollback(expected,targetVersionId) } as? TaskStoreResult.Found
            ?: return LocalTaskExecution.Rejected("rollback_rejected")
        return LocalTaskExecution.Updated(updated.record,r.task.protect.isNotEmpty())
    }
    private fun accept(expected: TaskScope,ref: TaskImageArtifact,manualReview: Boolean): LocalTaskExecution {
        val result = store.update(expected) { it.acceptVersion(expected,ref.artifactId,ref) }
        // If CAS or persistence fails, never register stale artifacts or overwrite the original.
        return if (result is TaskStoreResult.Found) LocalTaskExecution.Updated(result.record,manualReview)
        else LocalTaskExecution.Rejected("version_not_committed")
    }
    private fun preserve(expected: TaskScope,reason: String): LocalTaskExecution {
        val result = store.update(expected) { it.preserveSelected(expected) } as? TaskStoreResult.Found
            ?: return LocalTaskExecution.Rejected("preserve_not_committed")
        return LocalTaskExecution.Preserved(result.record,reason)
    }
    private fun processingFailed(expected: TaskScope,reason: String): LocalTaskExecution {
        store.update(expected) { it.failProcessing(expected) }
        return LocalTaskExecution.Rejected(reason)
    }

    /** Trusted current UI approval must already be persisted. Never auto-replays a claimed action. */
    fun save(expected: TaskScope,binding: SaveBinding): LocalTaskExecution = synchronized(saveLock) {
        val r = current(expected) ?: return@synchronized LocalTaskExecution.Rejected("stale_or_missing_scope")
        when (val decision = PhotoTaskPolicy.local(r,expected,"save_gallery",saveBinding=binding)) {
            is TaskGateDecision.Duplicate -> return@synchronized duplicate(r,decision.receipt)
            TaskGateDecision.Allowed -> Unit
            is TaskGateDecision.Denied -> return@synchronized if (r.approval?.claimed == true && r.approval.binding == binding)
                LocalTaskExecution.RecoveryRequired("save_already_claimed",r.approval.pendingGalleryUri)
            else LocalTaskExecution.Rejected(decision.reason)
        }
        val version = selected(r) ?: return@synchronized LocalTaskExecution.Rejected("missing_version")
        val ref = version.artifact ?: return@synchronized LocalTaskExecution.Rejected("missing_artifact")
        val bytes = try { artifacts.read(expected,version) }
        catch (_: Exception) { return@synchronized LocalTaskExecution.Rejected("selected_artifact_unreadable") }
        // Idempotency journal is durable before prepare can allocate any MediaStore row.
        val claimed = store.update(expected) { it.claimSave(expected,binding) } as? TaskStoreResult.Found
            ?: return@synchronized LocalTaskExecution.Rejected("claim_not_committed")
        val allocation = try { gallery.prepare(binding,ref) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { GalleryAllocation.Unknown }
        when (allocation) {
            GalleryAllocation.NotCreated -> finishAbsent(claimed.record,binding,"gallery_not_created")
            GalleryAllocation.Unknown -> LocalTaskExecution.RecoveryRequired("allocation_unknown")
            is GalleryAllocation.Pending -> {
                val uri = allocation.uri
                val withUri = persistPending(claimed.record,binding,uri)
                    ?: return@synchronized LocalTaskExecution.RecoveryRequired("pending_uri_not_committed",uri)
                // Do not write until the exact URI and claim can be reloaded from durable storage.
                val live = current(withUri.scope)
                    ?: return@synchronized LocalTaskExecution.RecoveryRequired("pending_target_not_current",uri)
                val activeApproval = live.approval
                if (activeApproval == null || activeApproval.binding != binding || activeApproval.pendingGalleryUri != uri || !activeApproval.claimed)
                    return@synchronized LocalTaskExecution.RecoveryRequired("pending_target_not_current",uri)
                try { gallery.writeFinalize(binding,ref,uri,bytes) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { /* May already have written. Only readback is safe now. */ }
                readback(live,binding,ref,uri)
            }
        }
    }

    /** Explicit read-only reconciliation, safe on restart. Never invokes prepare or writeFinalize. */
    fun reconcile(expected: TaskScope,binding: SaveBinding): LocalTaskExecution = synchronized(saveLock) {
        val r = current(expected) ?: return@synchronized LocalTaskExecution.Rejected("stale_or_missing_scope")
        if (!r.currentBinding(binding)) return@synchronized LocalTaskExecution.Rejected("confirmation_mismatch")
        r.receipts.firstOrNull { it.binding == binding }?.let { return@synchronized duplicate(r,it) }
        val approval = r.approval
        if (approval == null || !approval.claimed || approval.binding != binding || !r.currentBinding(binding))
            return@synchronized LocalTaskExecution.Rejected("no_matching_claim")
        val ref = selected(r)?.artifact ?: return@synchronized LocalTaskExecution.RecoveryRequired("missing_verified_artifact",approval.pendingGalleryUri)
        val uri = approval.pendingGalleryUri
        if (uri != null) return@synchronized readback(r,binding,ref,uri)
        // Only adapter-verified lookup for this exact action may recover a lost allocation URI.
        val recovered = try { gallery.findAllocated(binding,ref) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { GalleryAllocation.Unknown }
        when (recovered) {
            GalleryAllocation.NotCreated -> finishAbsent(r,binding,"gallery_target_absent")
            GalleryAllocation.Unknown -> LocalTaskExecution.RecoveryRequired("allocation_unknown")
            is GalleryAllocation.Pending -> {
                val withUri = persistPending(r,binding,recovered.uri)
                    ?: return@synchronized LocalTaskExecution.RecoveryRequired("pending_uri_not_committed",recovered.uri)
                // Recovery never writes a pending target, even when newly found.
                readback(withUri,binding,ref,recovered.uri)
            }
        }
    }
    private fun persistPending(r: PhotoTaskRecord,binding: SaveBinding,uri: String): PhotoTaskRecord? =
        (store.update(r.scope) { it.attachPendingGallery(r.scope,binding,uri) } as? TaskStoreResult.Found)?.record

    private fun readback(r: PhotoTaskRecord,binding: SaveBinding,ref: TaskImageArtifact,uri: String): LocalTaskExecution {
        val live = current(r.scope) ?: return LocalTaskExecution.RecoveryRequired("pending_target_not_current",uri)
        val activeApproval = live.approval
        if (activeApproval == null || activeApproval.binding != binding || activeApproval.pendingGalleryUri != uri || !activeApproval.claimed)
            return LocalTaskExecution.RecoveryRequired("pending_target_not_current",uri)
        val result = try { gallery.readBack(binding,ref,uri) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { GalleryReadback.Unknown }
        return when (result) {
            GalleryReadback.Absent -> finishAbsent(live,binding,"gallery_target_absent")
            GalleryReadback.Unknown -> LocalTaskExecution.RecoveryRequired("readback_unknown",uri)
            is GalleryReadback.Readable -> {
                // Nonempty URI, a pending row, wrong bytes or unreadable image never proves success.
                if (!result.finalized || !artifacts.verifyBytes(ref,result.bytes))
                    return LocalTaskExecution.RecoveryRequired("readback_mismatch_or_pending",uri)
                val receipt = LocalSaveReceipt(binding,newTaskId("receipt"),true,uri)
                val saved = store.update(live.scope) { it.finishSave(live.scope,binding,receipt) } as? TaskStoreResult.Found
                    ?: return LocalTaskExecution.RecoveryRequired("receipt_not_committed",uri)
                LocalTaskExecution.Saved(saved.record,receipt)
            }
        }
    }
    private fun finishAbsent(r: PhotoTaskRecord,binding: SaveBinding,reason: String): LocalTaskExecution {
        val result = store.update(r.scope) { it.finishSave(r.scope,binding,null) } as? TaskStoreResult.Found
            ?: return LocalTaskExecution.RecoveryRequired("failure_not_committed",r.approval?.pendingGalleryUri)
        return LocalTaskExecution.SaveFailed(result.record,reason)
    }
    private fun duplicate(record: PhotoTaskRecord,receipt: LocalSaveReceipt): LocalTaskExecution =
        if (receipt.fileReadable && receipt.galleryUri != null)
            LocalTaskExecution.Saved(record,receipt,duplicate=true)
        else LocalTaskExecution.RecoveryRequired("legacy_receipt_without_verified_gallery_uri")
    private companion object { val saveLock = Any() }
}
