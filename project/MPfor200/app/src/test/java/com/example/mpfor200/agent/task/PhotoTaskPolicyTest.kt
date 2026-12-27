package com.example.mpfor200.agent.task

import org.junit.Assert.*
import org.junit.Test

class PhotoTaskPolicyTest {
    private fun task(tools: List<String> = listOf("analyze","denoise","save_gallery"), rev: Int = 1) =
        PhotoTask("task_test", rev, "portrait_at_night", listOf("face_sharpness","preserve_warmth"), listOf("sign_text"), TaskPolicy.local(), tools)
    private fun draft(tools: List<String> = listOf("analyze","denoise","save_gallery")) =
        PhotoTaskRecord("local_owner", task(tools), history = LocalTaskHistory(listOf("synthetic-private-marker")))
    private fun preview(tools: List<String> = listOf("analyze","denoise","save_gallery")): PhotoTaskRecord {
        val d = draft(tools)
        val ready = d.confirm(d.scope)
        val shot = ready.startShot(ready.scope, "shot_1", "run_1")
        return shot.acceptVersion(shot.scope, "version_1", TaskImageArtifact("version_1",1,"00".repeat(32),1,1,"image/jpeg"))
    }
    private fun denied(block: () -> Unit) {
        try { block(); fail("expected fail closed") } catch (_: IllegalArgumentException) {}
    }
    @Test fun everyNetworkOperationDeniedWithoutTouchingTransport() {
        val record = preview(listOf("analyze","plan_remote","upload","publish"))
        val reached = mutableListOf<TaskNetworkOperation>()
        TaskNetworkOperation.entries.forEach { op ->
            assertTrue(dispatchTaskNetwork(record, record.scope, op) { reached.add(op) } is TaskGateDecision.Denied)
        }
        assertTrue(reached.isEmpty())
    }
    @Test fun emptyToolsAndUnknownToolFailClosed() {
        val r = preview(emptyList())
        assertTrue(PhotoTaskPolicy.local(r, r.scope, "analyze") is TaskGateDecision.Denied)
        denied { task(listOf("unknown_tool")) }
    }
    @Test fun allowlistCannotFollowCallerMutations() {
        val list = mutableListOf("analyze")
        val t = task(list)
        list.add("publish")
        assertEquals(listOf("analyze"), t.allowedTools)
        try { (t.allowedTools as MutableList<String>).add("publish"); fail("mutable") }
        catch (_: UnsupportedOperationException) {}
    }
    @Test fun lateOperationRejectedAcrossRollbackAndRevision() {
        val p = preview()
        val rerun = p.startRun(p.scope, "run_2")
        denied { rerun.acceptVersion(p.scope, "late") }
        val v2 = rerun.acceptVersion(rerun.scope, "version_2")
        assertEquals("version_1", v2.versions.last().parentVersionId)
        val rollback = v2.rollback(v2.scope, "version_1")
        assertEquals("version_1", rollback.selectedVersionId)
        denied { rollback.startRun(p.scope, "late_run") }
        val revised = rollback.revise(rollback.scope, task(rev = 2))
        assertNull(revised.selectedVersionId)
        assertEquals(TaskPhase.DRAFT, revised.phase)
        assertTrue(PhotoTaskPolicy.local(revised, rollback.scope, "analyze") is TaskGateDecision.Denied)
        val confirmed = revised.confirm(revised.scope)
        assertEquals((1L..confirmed.events.size.toLong()).toList(), confirmed.events.map { it.seq })
    }
    @Test fun saveClaimReceiptAndFailedApprovalCannotBeReused() {
        val p = preview()
        assertTrue(PhotoTaskPolicy.local(p,p.scope,"save_gallery") is TaskGateDecision.Denied)
        val approved = p.approveSave(p.scope, "action_1", "approval_1")
        val b = approved.approval!!.binding
        assertTrue(PhotoTaskPolicy.local(approved,approved.scope,"save_gallery",saveBinding=b,modelSuggested=true) is TaskGateDecision.Denied)
        assertEquals(TaskGateDecision.Allowed,PhotoTaskPolicy.local(approved,approved.scope,"save_gallery",saveBinding=b))
        val claimed = approved.claimSave(approved.scope,b)
        assertTrue(PhotoTaskPolicy.local(claimed,claimed.scope,"save_gallery",saveBinding=b) is TaskGateDecision.Denied)
        val failed = claimed.finishSave(claimed.scope,b,LocalSaveReceipt(b,"receipt_bad",false))
        assertEquals(TaskPhase.AWAITING_CONFIRM, failed.phase)
        assertEquals(p.selectedVersionId, failed.selectedVersionId)
        denied { failed.approveSave(failed.scope,"action_2","approval_1") }
        val second = failed.approveSave(failed.scope,"action_2","approval_2")
        val b2 = second.approval!!.binding
        val claimed2 = second.claimSave(second.scope,b2)
        val uri = "content://synthetic/images/2"
        val receipt = LocalSaveReceipt(b2,"receipt_2",true,uri)
        denied { claimed2.finishSave(claimed2.scope,b2,receipt) }
        val pending = claimed2.attachPendingGallery(claimed2.scope,b2,uri)
        denied { pending.finishSave(pending.scope,b2,receipt.copy(galleryUri=null)) }
        denied { pending.finishSave(pending.scope,b2,receipt.copy(galleryUri="content://synthetic/images/3")) }
        val saved = pending.finishSave(pending.scope,b2,receipt)
        assertEquals(TaskPhase.SAVED,saved.phase)
        assertEquals(TaskGateDecision.Duplicate(receipt),PhotoTaskPolicy.local(saved,saved.scope,"save_gallery",saveBinding=b2))
    }
    @Test fun cancelStalesOldScopesAndHistoryRemainsPrivate() {
        val p = preview()
        val cancelled = p.cancel(p.scope)
        assertTrue(PhotoTaskPolicy.local(cancelled,p.scope,"analyze") is TaskGateDecision.Denied)
        assertEquals(listOf("synthetic-private-marker"),cancelled.history.forTaskDisplay())
        assertFalse(cancelled.toString().contains("synthetic-private-marker"))
        assertFalse(cancelled.history.toString().contains("synthetic-private-marker"))
    }
    @Test fun localArgumentsAreTypedAndLimited() {
        val p = preview()
        assertEquals(TaskGateDecision.Allowed,PhotoTaskPolicy.local(p,p.scope,"denoise",mapOf("level" to 2)))
        listOf(mapOf("level" to 4),mapOf("level" to "2"),mapOf("unknown" to 2),mapOf("level" to true)).forEach {
            assertTrue(PhotoTaskPolicy.local(p,p.scope,"denoise",it) is TaskGateDecision.Denied)
        }
    }
}
