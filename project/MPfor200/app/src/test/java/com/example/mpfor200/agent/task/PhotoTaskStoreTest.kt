package com.example.mpfor200.agent.task

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class PhotoTaskStoreTest {
    @get:Rule val folder = TemporaryFolder()
    private fun localTask(rev: Int = 1) = PhotoTask("demo_market_001",rev,"portrait_at_night",
        listOf("face_sharpness","preserve_warmth"),listOf("sign_text"),TaskPolicy.local(),listOf("analyze","save_gallery"))
    private fun found(r: TaskStoreResult) = (r as TaskStoreResult.Found).record
    private fun advance(store: PhotoTaskStore,r: PhotoTaskRecord,f: (PhotoTaskRecord)->PhotoTaskRecord) =
        found(store.update(r.scope,f))

    @Test fun restoredOwnerAndIntentRoutesFailClosed() {
        val dir = folder.newFolder()
        val store = PhotoTaskStore(dir,"local_owner")
        assertEquals(TaskStoreResult.Legacy,store.resolve(null,explicitId=false))
        assertTrue(store.resolve(null,explicitId=true) is TaskStoreResult.Rejected)
        listOf("","../outside","bad/id","not_found").forEach { assertTrue(store.resolve(it) is TaskStoreResult.Rejected) }
        val r = found(store.createDraft(localTask(),"synthetic-private-history"))
        val loaded = found(PhotoTaskStore(dir,"local_owner").resolve(r.task.taskId))
        assertEquals(r.scope,loaded.scope)
        assertEquals(listOf("synthetic-private-history"),loaded.history.forTaskDisplay())
        assertTrue(PhotoTaskStore(dir,"other_owner").resolve(r.task.taskId) is TaskStoreResult.Rejected)
        assertTrue(store.createDraft(localTask(),"other") is TaskStoreResult.Rejected)
        assertFalse(PhotoTaskCodec.encode(loaded.task).contains("synthetic-private-history"))
        assertFalse(PhotoTaskCodec.encode(loaded.task).contains("local_owner"))
    }

    @Test fun atomicCasVersionRestoreAndRevisionRejectStale() {
        val dir = folder.newFolder()
        val s = PhotoTaskStore(dir,"local_owner")
        val draft = found(s.createDraft(localTask(),"synthetic"))
        val ready = advance(s,draft) { it.confirm(it.scope) }
        assertTrue(s.update(draft.scope) { it.confirm(it.scope) } is TaskStoreResult.Rejected)
        val shot = advance(s,ready) { it.startShot(it.scope,"shot_a","run_a") }
        val preview = advance(s,shot) { it.acceptVersion(it.scope,"version_a") }
        val restored = found(PhotoTaskStore(dir,"local_owner").read(preview.task.taskId))
        assertEquals(preview.scope,restored.scope)
        assertEquals("version_a",restored.selectedVersionId)
        val revised = advance(s,restored) { it.revise(it.scope,localTask(2)) }
        assertNull(revised.selectedVersionId)
        assertTrue(s.update(preview.scope) { it.cancel(it.scope) } is TaskStoreResult.Rejected)
        val ready2 = advance(s,revised) { it.confirm(it.scope) }
        assertEquals(2,ready2.task.revision)
        assertEquals((1L..ready2.events.size.toLong()).toList(),ready2.events.map { it.seq })
        assertEquals(listOf("version_a"),ready2.versions.map { it.versionId })
    }

    @Test fun readbackClaimSurvivesRestartAndCannotAutoReplay() {
        val dir = folder.newFolder()
        val s = PhotoTaskStore(dir,"local_owner")
        val draft = found(s.createDraft(localTask(),"synthetic"))
        val ready = advance(s,draft) { it.confirm(it.scope) }
        val shot = advance(s,ready) { it.startShot(it.scope,"shot","run") }
        val preview = advance(s,shot) { it.acceptVersion(it.scope,"version", TaskImageArtifact("version",1,"00".repeat(32),1,1,"image/jpeg")) }
        val approved = advance(s,preview) { it.approveSave(it.scope,"action","approval") }
        val binding = approved.approval!!.binding
        val claimed = advance(s,approved) { it.claimSave(it.scope,binding) }
        val reopened = found(PhotoTaskStore(dir,"local_owner").read(claimed.task.taskId))
        assertTrue(reopened.approval!!.claimed)
        assertTrue(PhotoTaskPolicy.local(reopened,reopened.scope,"save_gallery",saveBinding=binding) is TaskGateDecision.Denied)
        assertTrue(s.update(reopened.scope) { it.claimSave(it.scope,binding) } is TaskStoreResult.Rejected)
        val uri = "content://synthetic/images/1"
        val receipt = LocalSaveReceipt(binding,"synthetic_readback",true,uri)
        assertTrue(s.update(reopened.scope) { it.finishSave(it.scope,binding,receipt) } is TaskStoreResult.Rejected)
        val pending = advance(s,reopened) { it.attachPendingGallery(it.scope,binding,uri) }
        val saved = advance(s,pending) { it.finishSave(it.scope,binding,receipt) }
        val savedAgain = found(PhotoTaskStore(dir,"local_owner").read(saved.task.taskId))
        assertEquals(TaskPhase.SAVED,savedAgain.phase)
        assertEquals(TaskGateDecision.Duplicate(receipt),PhotoTaskPolicy.local(savedAgain,savedAgain.scope,"save_gallery",saveBinding=binding))
    }

    @Test fun revisionAndPrivateHistoryCommitTogetherExactlyOnce() {
        val dir=folder.newFolder()
        val s=PhotoTaskStore(dir,"local_owner")
        val draft=found(s.createDraft(localTask(),"synthetic old request"))
        val ready=advance(s,draft) { it.confirm(it.scope) }
        val shot=advance(s,ready) { it.startShot(it.scope,"shot","run") }
        val preview=advance(s,shot) { it.acceptVersion(it.scope,"version",TaskImageArtifact("version",1,"00".repeat(32),1,1,"image/jpeg")) }
        val approved=advance(s,preview) { it.approveSave(it.scope,"action","approval") }
        val file=File(dir,"demo_market_001.json")
        val before=file.readBytes()
        val failing=PhotoTaskStore(dir,"local_owner",AtomicTaskWriter { _,_->throw IOException("synthetic write failure") })
        assertTrue(failing.update(approved.scope) { it.reviseWithHistory(approved.scope,localTask(2),"synthetic changed request") } is TaskStoreResult.Rejected)
        assertTrue(s.update(approved.scope) { it.reviseWithHistory(approved.scope,localTask(2),"") } is TaskStoreResult.Rejected)
        assertTrue(s.update(approved.scope) { it.reviseWithHistory(approved.scope,localTask(2),"x".repeat(2001)) } is TaskStoreResult.Rejected)
        assertTrue(s.update(preview.scope) { it.reviseWithHistory(preview.scope,localTask(2),"stale request") } is TaskStoreResult.Rejected)
        assertArrayEquals(before,file.readBytes())
        assertEquals(approved.scope,found(s.read(approved.task.taskId)).scope)
        assertEquals(listOf("synthetic old request"),found(s.read(approved.task.taskId)).history.forTaskDisplay())
        val revised=advance(s,approved) { it.reviseWithHistory(approved.scope,localTask(2),"synthetic changed request") }
        assertEquals(approved.generation+1,revised.generation)
        assertEquals(2,revised.task.revision)
        assertEquals(TaskPhase.DRAFT,revised.phase)
        assertNull(revised.shotId); assertNull(revised.runId); assertNull(revised.selectedVersionId); assertNull(revised.approval)
        val reopened=found(PhotoTaskStore(dir,"local_owner").read(revised.task.taskId))
        assertEquals(revised.scope,reopened.scope)
        assertEquals(listOf("synthetic old request","synthetic changed request"),reopened.history.forTaskDisplay())
        assertEquals(listOf("version"),reopened.versions.map { it.versionId })
        assertTrue(s.update(approved.scope) { it.reviseWithHistory(approved.scope,localTask(2),"duplicate") } is TaskStoreResult.Rejected)
    }

    @Test fun revisionCannotBeUsedToEscapeClaimedSave() {
        val dir=folder.newFolder()
        val s=PhotoTaskStore(dir,"local_owner")
        val d=found(s.createDraft(localTask(),"synthetic"))
        val ready=advance(s,d) { it.confirm(it.scope) }
        val shot=advance(s,ready) { it.startShot(it.scope,"shot","run") }
        val preview=advance(s,shot) { it.acceptVersion(it.scope,"version",TaskImageArtifact("version",1,"00".repeat(32),1,1,"image/jpeg")) }
        val approved=advance(s,preview) { it.approveSave(it.scope,"action","approval") }
        val claimed=advance(s,approved) { it.claimSave(it.scope,approved.approval!!.binding) }
        assertTrue(s.update(claimed.scope) { it.reviseWithHistory(claimed.scope,localTask(2),"attempt to escape save") } is TaskStoreResult.Rejected)
        val reopened=found(s.read(claimed.task.taskId))
        assertEquals(claimed.scope,reopened.scope)
        assertTrue(reopened.approval!!.claimed)
        assertEquals(listOf("synthetic"),reopened.history.forTaskDisplay())
    }

    @Test fun failedWritePreservesOldRecordAndCorruptionIsNotLegacy() {
        val dir = folder.newFolder()
        val s = PhotoTaskStore(dir,"local_owner")
        val d = found(s.createDraft(localTask(),"synthetic"))
        val file = File(dir,"${d.task.taskId}.json")
        val previous = file.readBytes()
        val failing = PhotoTaskStore(dir,"local_owner",AtomicTaskWriter { _,_->throw IOException("fake write failure") })
        assertTrue(failing.update(d.scope) { it.confirm(it.scope) } is TaskStoreResult.Rejected)
        assertArrayEquals(previous,file.readBytes())
        assertEquals(d.scope,found(s.read(d.task.taskId)).scope)
        file.writeText("{\"store_version\":1}",Charsets.UTF_8)
        assertTrue(s.resolve(d.task.taskId) is TaskStoreResult.Rejected)
        assertTrue(s.createDraft(localTask(),"overwrite") is TaskStoreResult.Rejected)
    }
}
