package com.example.mpfor200.agent.task

import java.io.File
import java.io.IOException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalTaskResumeStateTest {
    @get:Rule val folder = TemporaryFolder()
    private val owner = "owner_resume"
    private val artifact = TaskImageArtifact("version_resume",1,"00".repeat(32),2,2,"image/jpeg")
    private val gallery = "content://synthetic/images/1"
    private fun task() = PhotoTask("task_resume",1,"general_photo",listOf("preserve_colors"),emptyList(),
        TaskPolicy.local(),listOf("analyze","save_gallery"))
    private fun draft() = PhotoTaskRecord(owner,task(),history=LocalTaskHistory(listOf("synthetic local request")))
    private fun record(result: TaskStoreResult) = (result as TaskStoreResult.Found).record
    private fun ready(r: PhotoTaskRecord) = r.confirm(r.scope)
    private fun processing(r: PhotoTaskRecord) = r.startShot(r.scope,"shot_resume","run_resume")
    private fun preview(r: PhotoTaskRecord, withArtifact: Boolean = true) =
        r.acceptVersion(r.scope,artifact.artifactId,artifact.takeIf { withArtifact })

    @Test fun everyPhaseIsClassifiedWithoutChangingThePrivateRecord() {
        val d=draft()
        val ready=ready(d)
        val processing=processing(ready)
        val review=preview(processing)
        val cancelled=d.cancel(d.scope)
        assertTrue(LocalTaskResume.classify(d) is LocalTaskResumeState.Draft)
        assertTrue(LocalTaskResume.classify(ready) is LocalTaskResumeState.Ready)
        assertFalse((LocalTaskResume.classify(processing) as LocalTaskResumeState.Interrupted).hasArtifactMetadata)
        val state=LocalTaskResume.classify(review) as LocalTaskResumeState.Review
        assertTrue(state.hasArtifactMetadata)
        assertFalse(state.hasUnclaimedApproval)
        assertTrue(LocalTaskResume.classify(cancelled) is LocalTaskResumeState.Cancelled)
        val records=listOf(d,ready,processing,review,cancelled)
        val before=records.map(PhotoTaskRecordCodec::encode)
        records.forEach { r -> assertSame(r,LocalTaskResume.classify(r).record) }
        assertEquals(before,records.map(PhotoTaskRecordCodec::encode))
    }

    @Test fun unclaimedApprovalAndClaimedPendingStatesAreDistinctFromHistoricalReceipt() {
        val review=preview(processing(ready(draft())))
        val approved=review.approveSave(review.scope,"action_resume","approval_resume")
        val state=LocalTaskResume.classify(approved) as LocalTaskResumeState.Review
        assertTrue(state.hasArtifactMetadata)
        assertTrue(state.hasUnclaimedApproval)
        val binding=approved.approval!!.binding
        val claimed=approved.claimSave(approved.scope,binding)
        val noTarget=LocalTaskResume.classify(claimed) as LocalTaskResumeState.SaveRecovery
        assertTrue(noTarget.hasArtifactMetadata)
        assertFalse(noTarget.hasKnownTarget)
        val pending=claimed.attachPendingGallery(claimed.scope,binding,gallery)
        val recovery=LocalTaskResume.classify(pending) as LocalTaskResumeState.SaveRecovery
        assertTrue(recovery.hasKnownTarget)
        // This synthetic old receipt models only a stored historical outcome, not MediaStore readback.
        val saved=pending.finishSave(pending.scope,binding,LocalSaveReceipt(binding,"receipt_resume",true,gallery))
        assertTrue((LocalTaskResume.classify(saved) as LocalTaskResumeState.SavedHistory).hasGalleryReceipt)
        assertSame(pending,recovery.record)
        assertFalse(recovery.toString().contains(gallery))
    }

    @Test fun legacyMissingArtifactAndReceiptRemainLocalAndUnverified() {
        val old=preview(processing(ready(draft())),withArtifact=false)
        val unverified=LocalTaskResume.classify(old) as LocalTaskResumeState.Review
        assertFalse(unverified.hasArtifactMetadata)
        val binding=SaveBinding(old.ownerId,old.task.ref,requireNotNull(old.selectedVersionId),"old_action","old_approval")
        val claim=PhotoTaskRecord(old.ownerId,old.task,old.generation+1,old.phase,old.shotId,old.runId,
            old.selectedVersionId,old.versions,old.history,LocalSaveApproval(binding,claimed=true),
            claims=listOf(binding),events=old.events)
        val recovery=LocalTaskResume.classify(claim) as LocalTaskResumeState.SaveRecovery
        assertFalse(recovery.hasArtifactMetadata)
        assertFalse(recovery.hasKnownTarget)
        val historical=PhotoTaskRecord(old.ownerId,old.task,old.generation+2,TaskPhase.SAVED,old.shotId,old.runId,
            old.selectedVersionId,old.versions,old.history,
            receipts=listOf(LocalSaveReceipt(binding,"old_receipt",true)),claims=listOf(binding),events=old.events)
        assertFalse((LocalTaskResume.classify(historical) as LocalTaskResumeState.SavedHistory).hasGalleryReceipt)
    }

    private inner class Fixture {
        val dir=folder.newFolder()
        val file=File(dir,"task_resume.json")
        val store=PhotoTaskStore(dir,owner)
        val initial=record(store.createDraft(task(),"synthetic local request"))
        fun update(expected: PhotoTaskRecord, f: (PhotoTaskRecord)->PhotoTaskRecord) =
            record(store.update(expected.scope,f))
        fun inFlight(): PhotoTaskRecord {
            val ready=update(initial) { ready(it) }
            return update(ready) { processing(it) }
        }
        fun inFlightWithVersion(): PhotoTaskRecord {
            val current=inFlight()
            val review=update(current) { preview(it) }
            return update(review) { it.startRun(it.scope,"new_run_resume") }
        }
        fun read()=record(store.read(initial.task.taskId))
    }

    @Test fun explicitInterruptionWithNoSelectedVersionReturnsReadyAndExpiresScope() {
        val f=Fixture()
        val inFlight=f.inFlight()
        val before=PhotoTaskRecordCodec.encode(f.read())
        val state=LocalTaskResume.classify(f.read())
        assertTrue(state is LocalTaskResumeState.Interrupted)
        assertEquals(before,PhotoTaskRecordCodec.encode(f.read()))
        val recovered=record(LocalTaskResume.interruptProcessing(f.store,inFlight.scope))
        assertEquals(TaskPhase.READY,recovered.phase)
        assertEquals(inFlight.generation+1,recovered.generation)
        assertNull(recovered.shotId); assertNull(recovered.runId); assertNull(recovered.selectedVersionId)
        assertEquals("failed",recovered.events.last().type)
        val after=f.file.readBytes()
        assertTrue(LocalTaskResume.interruptProcessing(f.store,inFlight.scope) is TaskStoreResult.Rejected)
        assertTrue(f.store.update(inFlight.scope) { it.acceptVersion(inFlight.scope,artifact.artifactId,artifact) } is TaskStoreResult.Rejected)
        assertArrayEquals(after,f.file.readBytes())
    }

    @Test fun interruptRetainsExistingVersionMetadataWithoutClaimingAFileRead() {
        val f=Fixture()
        val inFlight=f.inFlightWithVersion()
        assertTrue((LocalTaskResume.classify(inFlight) as LocalTaskResumeState.Interrupted).hasArtifactMetadata)
        val recovered=record(LocalTaskResume.interruptProcessing(f.store,inFlight.scope))
        val state=LocalTaskResume.classify(recovered) as LocalTaskResumeState.Review
        assertEquals(TaskPhase.AWAITING_CONFIRM,recovered.phase)
        assertEquals(inFlight.generation+1,recovered.generation)
        assertEquals(inFlight.selectedVersionId,recovered.selectedVersionId)
        assertEquals(inFlight.versions,recovered.versions)
        assertEquals(inFlight.history.forTaskDisplay(),recovered.history.forTaskDisplay())
        assertTrue(state.hasArtifactMetadata)
        assertFalse(state.hasUnclaimedApproval)
        assertEquals(recovered.scope,f.read().scope)
        assertTrue(f.store.update(inFlight.scope) { it.acceptVersion(inFlight.scope,"late_candidate",artifact.copy(artifactId="late_candidate")) } is TaskStoreResult.Rejected)
    }

    @Test fun wrongPhaseWrongOwnerAndClaimedSaveCannotBeInterrupted() {
        val f=Fixture()
        val before=f.file.readBytes()
        assertTrue(LocalTaskResume.interruptProcessing(f.store,f.initial.scope) is TaskStoreResult.Rejected)
        assertArrayEquals(before,f.file.readBytes())
        val processing=f.inFlight()
        val beforeProcessing=f.file.readBytes()
        assertTrue(LocalTaskResume.interruptProcessing(f.store,processing.scope.copy(ownerId="other_owner")) is TaskStoreResult.Rejected)
        assertArrayEquals(beforeProcessing,f.file.readBytes())
        val review=f.update(processing) { preview(it) }
        val approved=f.update(review) { it.approveSave(it.scope,"action_resume","approval_resume") }
        val claimed=f.update(approved) { it.claimSave(it.scope,approved.approval!!.binding) }
        val beforeClaim=f.file.readBytes()
        assertTrue(LocalTaskResume.interruptProcessing(f.store,claimed.scope) is TaskStoreResult.Rejected)
        assertArrayEquals(beforeClaim,f.file.readBytes())
        assertTrue((LocalTaskResume.classify(f.read()) as LocalTaskResumeState.SaveRecovery).record.approval!!.claimed)
    }

    @Test fun ambiguousWriteRequiresRereadAndNeverReplaysTheTransition() {
        val f=Fixture()
        val inFlight=f.inFlightWithVersion()
        val before=f.file.readBytes()
        val beforeMove=PhotoTaskStore(f.dir,owner,AtomicTaskWriter { _,_->throw IOException("synthetic pre-move failure") })
        assertTrue(LocalTaskResume.interruptProcessing(beforeMove,inFlight.scope) is TaskStoreResult.Rejected)
        assertArrayEquals(before,f.file.readBytes())
        assertTrue(LocalTaskResume.classify(f.read()) is LocalTaskResumeState.Interrupted)
        var writes=0
        val afterMove=PhotoTaskStore(f.dir,owner,AtomicTaskWriter { target,bytes ->
            writes++
            LocalAtomicTaskWriter.write(target,bytes)
            throw IOException("synthetic post-move failure")
        })
        assertTrue(LocalTaskResume.interruptProcessing(afterMove,inFlight.scope) is TaskStoreResult.Rejected)
        val observed=f.read()
        assertEquals(inFlight.generation+1,observed.generation)
        assertEquals(inFlight.versions,observed.versions)
        assertTrue(LocalTaskResume.classify(observed) is LocalTaskResumeState.Review)
        assertTrue(LocalTaskResume.interruptProcessing(afterMove,inFlight.scope) is TaskStoreResult.Rejected)
        assertEquals(1,writes)
    }
}
