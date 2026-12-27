package com.example.mpfor200.agent.task

import java.io.File
import java.io.IOException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalTaskExecutorTest {
    @get:Rule val folder = TemporaryFolder()
    private class FakeGallery : LocalGallerySaveAdapter {
        val uri = "content://synthetic/image/1"
        var allocations = 0
        var writes = 0
        var reads = 0
        var finds = 0
        var allocation: GalleryAllocation = GalleryAllocation.Pending(uri)
        var lookup: GalleryAllocation = GalleryAllocation.Unknown
        var actual: ByteArray? = null
        var finalized = true
        var throwAfterWrite = false
        var overrideRead: GalleryReadback? = null
        var beforePrepare: ()->Unit = {}
        var beforeWrite: ()->Unit = {}
        override fun prepare(binding: SaveBinding,artifact: TaskImageArtifact): GalleryAllocation {
            allocations++; beforePrepare(); return allocation
        }
        override fun writeFinalize(binding: SaveBinding, artifact: TaskImageArtifact, uri: String,bytes: ByteArray) {
            assertEquals(binding.versionId,artifact.artifactId)
            assertEquals(this.uri,uri); writes++; beforeWrite(); actual=bytes.clone()
            if (throwAfterWrite) throw IOException("synthetic failure after write")
        }
        override fun readBack(binding: SaveBinding, artifact: TaskImageArtifact, uri: String): GalleryReadback {
            assertEquals(binding.versionId,artifact.artifactId)
            assertEquals(this.uri,uri); reads++
            return overrideRead ?: actual?.let { GalleryReadback.Readable(it.clone(),finalized) } ?: GalleryReadback.Unknown
        }
        override fun findAllocated(binding: SaveBinding,artifact: TaskImageArtifact): GalleryAllocation {
            finds++; return lookup
        }
    }
    private fun record(result: TaskStoreResult) = (result as TaskStoreResult.Found).record
    private fun updated(result: LocalTaskExecution) = (result as LocalTaskExecution.Updated).record
    private inner class Fixture(protect: List<String> = emptyList()) {
        val root = folder.newFolder()
        val dir = File(root,"records")
        val imageDir = File(root,"artifacts")
        val store = PhotoTaskStore(dir,"owner_test")
        val bytes = byteArrayOf(1,2,3,4,5)
        val artifacts = LocalTaskArtifactStore(imageDir,LocalImageProbe { data ->
            if (data.isNotEmpty() && data[0] == 1.toByte()) LocalImageInfo(4000,3000,"image/jpeg") else null
        })
        val gallery = FakeGallery()
        var processorCalls = 0
        val processor = LocalImageProcessor { _,input -> processorCalls++; input + byteArrayOf(9) }
        val executor = LocalTaskExecutor(store,artifacts,processor,gallery)
        val task = PhotoTask("task_test",1,"portrait_at_night",listOf("face_sharpness"),protect,TaskPolicy.local(),
            listOf("analyze","denoise","save_gallery","upload"))
        fun transition(r: PhotoTaskRecord,f: (PhotoTaskRecord)->PhotoTaskRecord) = record(store.update(r.scope,f))
        fun original(): PhotoTaskRecord {
            val d = record(store.createDraft(task,"synthetic-local"))
            val ready = transition(d) { it.confirm(it.scope) }
            val shot = transition(ready) { it.startShot(it.scope,"shot_a","run_a") }
            return updated(executor.captureOriginal(shot.scope,bytes,"original_a"))
        }
        fun approve(r: PhotoTaskRecord) = transition(r) { it.approveSave(it.scope,"action_a","approval_a") }
        fun current() = record(store.read(task.taskId))
    }

    @Test fun originalAndCandidateRemainDistinctAndRollbackReadsFullArtifact() {
        val f=Fixture()
        val original=f.original()
        val ref=original.versions.single().artifact!!
        assertEquals(4000,ref.width)
        assertEquals(3000,ref.height)
        assertArrayEquals(f.bytes,f.artifacts.read(original.scope,original.versions.single()))
        val run=f.transition(original) { it.startRun(it.scope,"run_b") }
        val output=f.executor.processCandidate(run.scope,listOf(LocalToolStep("denoise",mapOf("level" to 2))),"candidate_a") as LocalTaskExecution.Updated
        assertFalse(output.manualProtectionReview)
        assertEquals("original_a",output.record.versions.last().parentVersionId)
        assertArrayEquals(f.bytes+byteArrayOf(9),f.artifacts.read(output.record.scope,output.record.versions.last()))
        val rolled=updated(f.executor.rollback(output.record.scope,"original_a"))
        assertEquals("original_a",rolled.selectedVersionId)
        assertArrayEquals(f.bytes,f.artifacts.read(rolled.scope,rolled.versions.first()))
        assertTrue(f.executor.processCandidate(run.scope,listOf(LocalToolStep("denoise")),"late") is LocalTaskExecution.Rejected)
        assertEquals(1,f.processorCalls)
        assertEquals(0,f.gallery.allocations)
    }
    @Test fun protectedTaskKeepsReadableOriginalWithoutAnyProcessorCall() {
        val f=Fixture(listOf("sign_text"))
        val original=f.original()
        val run=f.transition(original) { it.startRun(it.scope,"run_protect") }
        val result=f.executor.processCandidate(run.scope,listOf(LocalToolStep("denoise",mapOf("level" to 1)))) as LocalTaskExecution.Preserved
        assertEquals("protected_source_kept",result.reason)
        assertEquals(TaskPhase.AWAITING_CONFIRM,result.record.phase)
        assertEquals(listOf("original_a"),result.record.versions.map { it.versionId })
        assertArrayEquals(f.bytes,f.artifacts.read(result.record.scope,result.record.versions.single()))
        assertEquals(0,f.processorCalls)
        assertEquals(0,f.gallery.allocations)
    }
    @Test fun unchangedOutputDoesNotCreateFakeImprovementVersion() {
        val f=Fixture()
        val original=f.original()
        val run=f.transition(original) { it.startRun(it.scope,"run_same") }
        val exec=LocalTaskExecutor(f.store,f.artifacts,LocalImageProcessor { _,bytes -> bytes },f.gallery)
        val result=exec.processCandidate(run.scope,listOf(LocalToolStep("analyze"))) as LocalTaskExecution.Preserved
        assertEquals("no_local_pixel_change",result.reason)
        assertEquals("original_a",result.record.selectedVersionId)
        assertEquals(1,result.record.versions.size)
    }
    @Test fun disallowedPlanDoesNotPartiallyProcessOrOverwriteOriginal() {
        val f=Fixture()
        val original=f.original()
        val run=f.transition(original) { it.startRun(it.scope,"run_b") }
        assertTrue(f.executor.processCandidate(run.scope,listOf(LocalToolStep("analyze"),LocalToolStep("upload"))) is LocalTaskExecution.Rejected)
        assertEquals(0,f.processorCalls)
        assertEquals(TaskPhase.AWAITING_CONFIRM,f.current().phase)
        assertEquals("original_a",f.current().selectedVersionId)
        assertArrayEquals(f.bytes,f.artifacts.read(f.current().scope,f.current().versions.first()))
    }
    @Test fun corruptArtifactIsRejectedBeforeGalleryClaimOrWrite() {
        val f=Fixture()
        val approved=f.approve(f.original())
        File(f.imageDir,"task_test/original_a.img").writeBytes(byteArrayOf(0,2,3,4,5))
        assertTrue(f.executor.save(approved.scope,approved.approval!!.binding) is LocalTaskExecution.Rejected)
        assertEquals(0,f.gallery.allocations)
        assertEquals(0,f.gallery.writes)
        assertFalse(f.current().approval!!.claimed)
    }

    @Test fun claimAndPendingPersistBeforeWriteAndExactReadbackCompletesOnce() {
        val f=Fixture()
        val approved=f.approve(f.original())
        val binding=approved.approval!!.binding
        f.gallery.beforePrepare = {
            val persisted=record(PhotoTaskStore(f.dir,"owner_test").read(f.task.taskId))
            assertTrue(persisted.approval!!.claimed)
            assertNull(persisted.approval.pendingGalleryUri)
        }
        f.gallery.beforeWrite = {
            val persisted=f.current()
            assertEquals(f.gallery.uri,persisted.approval!!.pendingGalleryUri)
            assertTrue(persisted.approval.claimed)
            assertArrayEquals(f.bytes, f.artifacts.read(persisted.scope,persisted.versions.single()))
        }
        val saved=f.executor.save(approved.scope,binding) as LocalTaskExecution.Saved
        assertEquals(TaskPhase.SAVED,saved.record.phase)
        assertEquals(f.gallery.uri,saved.receipt.galleryUri)
        assertTrue(saved.receipt.fileReadable)
        val reopened=record(PhotoTaskStore(f.dir,"owner_test").read(f.task.taskId))
        val duplicate=f.executor.save(reopened.scope,binding) as LocalTaskExecution.Saved
        assertTrue(duplicate.duplicate)
        assertEquals(saved.receipt,duplicate.receipt)
        assertEquals(1,f.gallery.allocations)
        assertEquals(1,f.gallery.writes)
        assertEquals(1,f.gallery.reads)
    }
    @Test fun wrongOrPendingReadbackNeverDoneThenExplicitReconcileDoesNotRewrite() {
        val f=Fixture()
        val approved=f.approve(f.original())
        val b=approved.approval!!.binding
        f.gallery.overrideRead=GalleryReadback.Readable(byteArrayOf(1,88),true)
        val result=f.executor.save(approved.scope,b) as LocalTaskExecution.RecoveryRequired
        assertEquals(f.gallery.uri,result.knownUri)
        val pending=f.current()
        assertEquals(TaskPhase.AWAITING_CONFIRM,pending.phase)
        assertEquals(f.gallery.uri,pending.approval!!.pendingGalleryUri)
        assertTrue(pending.approval.claimed)
        assertTrue(pending.receipts.isEmpty())
        assertTrue(f.executor.save(pending.scope,b) is LocalTaskExecution.RecoveryRequired)
        f.gallery.overrideRead=null; f.gallery.finalized=false
        assertTrue(f.executor.reconcile(pending.scope,b) is LocalTaskExecution.RecoveryRequired)
        f.gallery.finalized=true
        val saved=f.executor.reconcile(f.current().scope,b) as LocalTaskExecution.Saved
        assertEquals(TaskPhase.SAVED,saved.record.phase)
        assertEquals(1,f.gallery.allocations)
        assertEquals(1,f.gallery.writes)
    }
    @Test fun unknownAllocationDoesNotReplayAcrossRestore() {
        val f=Fixture()
        val approved=f.approve(f.original())
        val b=approved.approval!!.binding
        f.gallery.allocation=GalleryAllocation.Unknown
        assertTrue(f.executor.save(approved.scope,b) is LocalTaskExecution.RecoveryRequired)
        val restored=record(PhotoTaskStore(f.dir,"owner_test").read(f.task.taskId))
        assertTrue(restored.approval!!.claimed)
        assertNull(restored.approval.pendingGalleryUri)
        assertTrue(f.executor.save(restored.scope,b) is LocalTaskExecution.RecoveryRequired)
        assertTrue(f.executor.reconcile(restored.scope,b) is LocalTaskExecution.RecoveryRequired)
        assertEquals(1,f.gallery.allocations)
        assertEquals(0,f.gallery.writes)
        assertEquals(1,f.gallery.finds)
        f.gallery.lookup=GalleryAllocation.Pending(f.gallery.uri)
        f.gallery.actual=f.bytes.clone()
        assertTrue(f.executor.reconcile(f.current().scope,b) is LocalTaskExecution.Saved)
        assertEquals(1,f.gallery.allocations)
        assertEquals(0,f.gallery.writes)
    }
    @Test fun exceptionAfterActualWriteUsesReadbackNotAnotherWrite() {
        val f=Fixture()
        val approved=f.approve(f.original())
        f.gallery.throwAfterWrite=true
        assertTrue(f.executor.save(approved.scope,approved.approval!!.binding) is LocalTaskExecution.Saved)
        assertEquals(1,f.gallery.allocations)
        assertEquals(1,f.gallery.writes)
        assertEquals(1,f.gallery.reads)
    }
    @Test fun positiveNoTargetEvidenceAllowsExplicitFreshApprovalOnly() {
        val f=Fixture()
        val approved=f.approve(f.original())
        val b=approved.approval!!.binding
        f.gallery.allocation=GalleryAllocation.NotCreated
        val failed=f.executor.save(approved.scope,b) as LocalTaskExecution.SaveFailed
        assertEquals(TaskPhase.AWAITING_CONFIRM,failed.record.phase)
        assertNull(failed.record.approval)
        assertEquals("original_a",failed.record.selectedVersionId)
        assertTrue(f.executor.save(failed.record.scope,b) is LocalTaskExecution.Rejected)
        assertEquals(1,f.gallery.allocations)
        assertEquals(0,f.gallery.writes)
        assertArrayEquals(f.bytes,f.artifacts.read(f.current().scope,f.current().versions.single()))
    }

    @Test fun pendingUriPersistenceFailureNeverWritesAndUnknownClaimRequiresReconciliation() {
        val f=Fixture()
        val approved=f.approve(f.original())
        val b=approved.approval!!.binding
        val failing=PhotoTaskStore(f.dir,"owner_test",AtomicTaskWriter { target,bytes ->
            if (bytes.toString(Charsets.UTF_8).contains("\"pending_gallery_uri\":\"content://"))
                throw IOException("synthetic record write failure")
            LocalAtomicTaskWriter.write(target,bytes)
        })
        val exec=LocalTaskExecutor(failing,f.artifacts,f.processor,f.gallery)
        val blocked=exec.save(approved.scope,b) as LocalTaskExecution.RecoveryRequired
        assertEquals(f.gallery.uri,blocked.knownUri)
        assertEquals(1,f.gallery.allocations)
        assertEquals(0,f.gallery.writes)
        val restored=f.current()
        assertTrue(restored.approval!!.claimed)
        assertNull(restored.approval.pendingGalleryUri)
        f.gallery.lookup=GalleryAllocation.Pending(f.gallery.uri)
        assertTrue(f.executor.reconcile(restored.scope,b) is LocalTaskExecution.RecoveryRequired)
        assertEquals(f.gallery.uri,f.current().approval!!.pendingGalleryUri)
        assertEquals(1,f.gallery.allocations)
        assertEquals(0,f.gallery.writes)
    }
    @Test fun receiptPersistenceFailureReconcilesOnceWithoutAnotherGalleryWrite() {
        val f=Fixture()
        val approved=f.approve(f.original())
        val b=approved.approval!!.binding
        val failing=PhotoTaskStore(f.dir,"owner_test",AtomicTaskWriter { target,bytes ->
            if (bytes.toString(Charsets.UTF_8).contains("\"phase\":\"SAVED\""))
                throw IOException("synthetic receipt commit failure")
            LocalAtomicTaskWriter.write(target,bytes)
        })
        val first=LocalTaskExecutor(failing,f.artifacts,f.processor,f.gallery).save(approved.scope,b) as LocalTaskExecution.RecoveryRequired
        assertEquals(f.gallery.uri,first.knownUri)
        assertTrue(f.current().approval!!.claimed)
        assertTrue(f.current().receipts.isEmpty())
        val done=f.executor.reconcile(f.current().scope,b) as LocalTaskExecution.Saved
        assertEquals(TaskPhase.SAVED,done.record.phase)
        assertEquals(1,f.gallery.allocations)
        assertEquals(1,f.gallery.writes)
        assertEquals(2,f.gallery.reads)
    }
    @Test fun historicalV1MissingArtifactCannotSave() {
        val f=Fixture()
        val d=record(f.store.createDraft(f.task,"synthetic-old"))
        val ready=f.transition(d) { it.confirm(it.scope) }
        val shot=f.transition(ready) { it.startShot(it.scope,"old_shot","old_run") }
        val preview=f.transition(shot) { it.acceptVersion(it.scope,"old_version") }
        assertTrue(f.store.update(preview.scope) { it.approveSave(it.scope,"action_a","approval_a") } is TaskStoreResult.Rejected)
        // Synthetic historic v1 approval, created before real artifact references were mandatory.
        val binding=SaveBinding(preview.ownerId,preview.task.ref,"old_version","action_a","approval_a")
        val approved=PhotoTaskRecord(preview.ownerId,preview.task,preview.generation+1,preview.phase,preview.shotId,
            preview.runId,preview.selectedVersionId,preview.versions,preview.history,LocalSaveApproval(binding),events=preview.events)
        val file=File(f.dir,"task_test.json")
        val old=PhotoTaskRecordCodec.encode(approved).replace("\"store_version\":2","\"store_version\":1")
            .replace(",\"artifact\":null","").replace(",\"pending_gallery_uri\":null","")
        file.writeText(old,Charsets.UTF_8)
        val reopened=f.current()
        assertEquals("old_version",reopened.selectedVersionId)
        assertNull(reopened.versions.single().artifact)
        assertTrue(f.store.update(reopened.scope) { it.claimSave(it.scope,binding) } is TaskStoreResult.Rejected)
        // Old v1 claimed records remain decodable, but even a fabricated true receipt cannot complete one.
        val oldClaimed=PhotoTaskRecord(reopened.ownerId,reopened.task,reopened.generation+1,reopened.phase,reopened.shotId,
            reopened.runId,reopened.selectedVersionId,reopened.versions,reopened.history,LocalSaveApproval(binding,claimed=true),
            claims=listOf(binding),events=reopened.events)
        try { oldClaimed.finishSave(oldClaimed.scope,binding,LocalSaveReceipt(binding,"false_success",true)); fail("legacy false success") }
        catch (_: IllegalArgumentException) {}
        assertTrue(f.executor.save(reopened.scope,reopened.approval!!.binding) is LocalTaskExecution.Rejected)
        assertEquals(0,f.gallery.allocations)
        assertEquals(0,f.gallery.writes)
    }
}
