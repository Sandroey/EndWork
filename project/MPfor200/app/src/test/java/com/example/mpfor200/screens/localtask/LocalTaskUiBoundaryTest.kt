package com.example.mpfor200.screens.localtask

import com.example.mpfor200.agent.task.*
import com.example.mpfor200.screens.ai.CapturePreset
import com.example.mpfor200.screens.ai.capturePresetFor
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean

class LocalTaskUiBoundaryTest {
    @get:Rule val temp = TemporaryFolder()

    private val localText = "帮我拍照，只存手机"
    private fun draft(id: String = "task_demo", raw: String = localText) =
        LocalTaskIntentParser.preflight(raw, idFactory = { id }) as LocalTaskPreflight.Draft

    private fun local(state: LocalTaskWorkspaceState) = state as LocalTaskWorkspaceState.Local

    @Test fun preflightRunsBeforeLegacyShortcutForBothChatAndEdit() {
        var shortcutCalls = 0
        fun route(raw: String, chat: Boolean, force: Boolean = false, active: Boolean = false,
                  ready: Boolean = true, image: Boolean = false) =
            routeLocalTaskSend(raw, ready, force, active, chat, image) { shortcutCalls++; true }
        for (chat in listOf(false, true)) {
            assertTrue(route(localText, chat) is LocalTaskSendRoute.Draft)
            assertTrue(route("不要上传这张照片", chat) !is LocalTaskSendRoute.Legacy)
            assertTrue(route("do not upload this photo", chat) is LocalTaskSendRoute.Clarify)
            assertTrue(route("你好", chat, force = true) is LocalTaskSendRoute.Clarify)
            assertTrue(route("你好", chat, active = true) is LocalTaskSendRoute.Clarify)
            assertEquals(LocalTaskSendRoute.NotReady, route("你好", chat, ready = false))
        }
        assertEquals(0, shortcutCalls)
        // A selected photo must not bypass abbreviated or ambiguous privacy instructions.
        assertTrue(route("别发", chat = false, image = true) !is LocalTaskSendRoute.Legacy)
        assertTrue(route("私密", chat = false, image = true) !is LocalTaskSendRoute.Legacy)
        assertEquals(LocalTaskSendRoute.Legacy(chat = false), route("调亮", chat = false, image = true))
        assertEquals(0, shortcutCalls)
        assertEquals(LocalTaskSendRoute.Legacy(chat = true), route("你好", chat = true))
        assertEquals(0, shortcutCalls)
        assertEquals(LocalTaskSendRoute.Legacy(chat = false), route("你好", chat = false, image = true))
        assertEquals(0, shortcutCalls)
        assertEquals(LocalTaskSendRoute.Legacy(chat = true), route("你好", chat = false))
        assertEquals(1, shortcutCalls)
    }

    @Test fun exactLegacyPresetOnlyAfterPrivacyAndActiveTaskGuards() {
        var matches = 0
        var otherShortcuts = 0
        fun route(raw: String, force: Boolean = false, active: Boolean = false, image: Boolean = false) =
            routeLocalTaskSend(
                raw, true, force, active, legacyChatMode = true, hasLegacyImage = image,
                exactLegacyPreset = { matches++; capturePresetFor(raw) },
                legacyShortcut = { otherShortcuts++; false }
            )
        assertEquals(LocalTaskSendRoute.LegacyPreset(CapturePreset.Night), route("我想拍摄夜景"))
        assertEquals(LocalTaskSendRoute.LegacyPreset(CapturePreset.Portrait), route("帮我拍一张人像"))
        assertEquals(LocalTaskSendRoute.LegacyPreset(CapturePreset.Fast), route("运动抓拍"))
        assertEquals(3, matches)
        assertEquals(0, otherShortcuts)
        fun assertLocal(result: LocalTaskSendRoute) {
            assertTrue(result is LocalTaskSendRoute.Draft || result is LocalTaskSendRoute.Clarify)
        }
        val protectedCases = listOf("帮我拍摄夜景，不要上传", "别发", "帮我拍人像，保留暖色，禁止上传",
            "keep this photo local")
        protectedCases.forEach { assertLocal(route(it)) }
        assertLocal(route("我想拍摄夜景", force = true))
        assertLocal(route("我想拍摄夜景", active = true))
        assertFalse(route("我想拍摄夜景", image = true) is LocalTaskSendRoute.LegacyPreset)
        assertEquals(3, matches)
        assertEquals(0, otherShortcuts)
        // A complex description may be checked only by the exact matcher; it cannot form a legacy card.
        assertLocal(route("帮我拍夜景，招牌文字别变"))
    }

    @Test fun failedRevisionAndHistoryWriteCannotPartiallyChangeOldTask() {
        val root = temp.newFolder()
        val index = LocalTaskUiIndex(root)
        val owner = "owner_atomic"
        var rejectWrite = false
        val writer = AtomicTaskWriter { target, bytes ->
            if (rejectWrite) throw java.io.IOException("fake failure")
            target.writeBytes(bytes)
        }
        val store = PhotoTaskStore(File(root, "records"), owner, writer)
        val gateway = LocalTaskUiGateway(index) { LocalTaskStoreAccess.Found(owner, store, File(root, "artifacts")) }
        val created = gateway.draft(gateway.enter(), draft("task_atomic"), localText)
        val old = gateway.confirm(created)
        val oldRecord = requireNotNull(old.record)
        val oldBytes = File(root, "records/task_atomic.json").readBytes()
        val raw = "帮我拍夜景，禁止上传"
        val replacement = draft("ignored", raw)

        rejectWrite = true
        val failed = gateway.draft(old, replacement, raw)
        assertFalse(failed.usable)
        assertNotNull(failed.pendingRevision)
        assertArrayEquals(oldBytes, File(root, "records/task_atomic.json").readBytes())
        rejectWrite = false
        val illegal = gateway.draft(old, replacement, " ")
        assertFalse(illegal.usable)
        assertArrayEquals(oldBytes, File(root, "records/task_atomic.json").readBytes())
        val persisted = (store.read("task_atomic") as TaskStoreResult.Found).record
        assertEquals(oldRecord.scope, persisted.scope)
        assertEquals(oldRecord.history.forTaskDisplay(), persisted.history.forTaskDisplay())
        assertEquals(oldRecord.phase, persisted.phase)
        assertEquals(oldRecord.approval, persisted.approval)
        val rereadOld = gateway.retry(failed)
        assertTrue(rereadOld.usable)
        assertNull(rereadOld.pendingRevision)
        assertFalse(rereadOld.revisionReviewRequired)
        assertEquals(oldRecord.scope, rereadOld.record?.scope)
        val accepted = gateway.draft(old, replacement, raw)
        assertEquals(2, accepted.record?.task?.revision)
        assertEquals(oldRecord.generation + 1, accepted.record?.generation)
        assertEquals(listOf(localText, raw), accepted.record?.history?.forTaskDisplay())
        val stale = gateway.draft(old, replacement, raw)
        assertFalse(stale.usable)
        assertEquals(accepted.record?.scope, (store.read("task_atomic") as TaskStoreResult.Found).record.scope)
    }

    @Test fun postMoveFailureRequiresExactReadbackAndExplicitReviewWithoutResubmitting() {
        val root = temp.newFolder()
        val index = LocalTaskUiIndex(root)
        val owner = "owner_after_move"
        var throwAfterMove = false
        val writer = AtomicTaskWriter { target, bytes ->
            val scratch = java.nio.file.Files.createTempFile(target.toPath().parent, ".ui-fixture-", ".tmp")
            try {
                java.nio.file.Files.write(scratch, bytes)
                java.nio.file.Files.move(scratch, target.toPath(),
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                if (throwAfterMove) throw java.io.IOException("fake after move")
            } finally { java.nio.file.Files.deleteIfExists(scratch) }
        }
        val store = PhotoTaskStore(File(root, "records"), owner, writer)
        val gateway = LocalTaskUiGateway(index) { LocalTaskStoreAccess.Found(owner, store, File(root, "artifacts")) }
        val old = gateway.confirm(gateway.draft(gateway.enter(), draft("task_after"), localText))
        val raw = "帮我拍夜景，禁止上传"
        val replacement = draft("ignore_id", raw)
        throwAfterMove = true
        val uncertain = gateway.draft(old, replacement, raw)
        assertFalse(uncertain.usable)
        assertNotNull(uncertain.pendingRevision)
        assertFalse(uncertain.revisionReviewRequired)
        val file = File(root, "records/task_after.json")
        val committed = file.readBytes()
        throwAfterMove = false
        val reread = gateway.retry(uncertain)
        assertTrue(reread.usable)
        assertTrue(reread.revisionReviewRequired)
        assertNotNull(reread.pendingRevision)
        assertEquals(2, reread.record?.task?.revision)
        assertEquals(listOf(localText, raw), reread.record?.history?.forTaskDisplay())
        assertFalse(canContinueLocalTask(reread, TaskPhase.DRAFT, false, false, false))
        assertFalse(gateway.draft(reread, replacement, raw).usable)
        assertArrayEquals(committed, file.readBytes())

        val reviewed = gateway.acknowledgeWrittenRevision(reread)
        assertTrue(reviewed.usable)
        assertNull(reviewed.pendingRevision)
        assertFalse(reviewed.revisionReviewRequired)
        assertTrue(canContinueLocalTask(reviewed, TaskPhase.DRAFT, false, false, false))
        assertEquals(reread.record?.scope, reviewed.record?.scope)
        assertArrayEquals(committed, file.readBytes())
    }

    @Test fun uncertainWriteReadErrorOrInconsistentHistoryRemainBlocked() {
        val root = temp.newFolder()
        val index = LocalTaskUiIndex(root)
        val owner = "owner_unknown"
        var throwAfter = false
        val writer = AtomicTaskWriter { target, bytes ->
            target.writeBytes(bytes)
            if (throwAfter) throw java.io.IOException("fixture ambiguous write")
        }
        val store = PhotoTaskStore(File(root, "records"), owner, writer)
        val gateway = LocalTaskUiGateway(index) { LocalTaskStoreAccess.Found(owner, store, File(root, "artifacts")) }
        val old = gateway.confirm(gateway.draft(gateway.enter(), draft("task_unknown"), localText))
        val raw = "帮我拍夜景，禁止上传"
        throwAfter = true
        val uncertain = gateway.draft(old, draft("ignore_id", raw), raw)
        val pending = requireNotNull(uncertain.pendingRevision)
        val file = File(root, "records/task_unknown.json")
        val actualBytes = file.readBytes()
        throwAfter = false

        file.writeText("{malformed")
        val failedRead = gateway.retry(uncertain)
        assertFalse(failedRead.usable)
        assertSame(pending, failedRead.pendingRevision)

        val before = requireNotNull(old.record)
        val inconsistent = before.reviseWithHistory(before.scope, pending.intended.task, "不同的本机描述")
        file.writeText(PhotoTaskRecordCodec.encode(inconsistent))
        val wrongHistory = gateway.retry(failedRead)
        assertFalse(wrongHistory.usable)
        assertSame(pending, wrongHistory.pendingRevision)
        assertFalse(wrongHistory.revisionReviewRequired)
        assertFalse(canContinueLocalTask(wrongHistory, TaskPhase.DRAFT, false, false, false))

        file.writeBytes(actualBytes)
        val matched = gateway.retry(wrongHistory)
        assertTrue(matched.usable)
        assertTrue(matched.revisionReviewRequired)
        assertSame(pending, matched.pendingRevision)
        assertArrayEquals(actualBytes, file.readBytes())
    }

    @Test fun cameraAbsenceIsLegacyButExplicitNullBadMissingAndDraftNeverAre() {
        var resolves = 0
        fun camera(explicit: Boolean, id: String?, result: TaskStoreResult) =
            resolveLocalCameraEntry(explicit, id) { resolves++; result }
        assertEquals(LocalCameraEntry.Legacy, camera(false, null, TaskStoreResult.Absent))
        assertTrue(camera(true, null, TaskStoreResult.Absent) is LocalCameraEntry.Rejected)
        assertTrue(camera(true, "../bad", TaskStoreResult.Absent) is LocalCameraEntry.Rejected)
        assertTrue(camera(false, "task_demo", TaskStoreResult.Absent) is LocalCameraEntry.Rejected)
        assertEquals(0, resolves)
        assertTrue(camera(true, "task_demo", TaskStoreResult.Absent) is LocalCameraEntry.Rejected)
        val record = PhotoTaskRecord("owner_demo", draft().task)
        assertTrue(camera(true, record.task.taskId, TaskStoreResult.Found(record)) is LocalCameraEntry.Rejected)
        val ready = record.confirm(record.scope)
        val entry = camera(true, ready.task.taskId, TaskStoreResult.Found(ready))
        assertTrue(entry is LocalCameraEntry.Ready)
        assertTrue(camera(true, "other", TaskStoreResult.Found(ready)) is LocalCameraEntry.Rejected)
        val interrupted = camera(true, ready.task.taskId, TaskStoreResult.Found(ready.startShot(ready.scope)))
        assertTrue((interrupted as LocalCameraEntry.Resume).state is LocalTaskResumeState.Interrupted)
        assertTrue(camera(true, ready.task.taskId, TaskStoreResult.Found(ready.cancel(ready.scope))) is LocalCameraEntry.Rejected)
        assertTrue(camera(true, ready.task.taskId, TaskStoreResult.Rejected("owner_mismatch")) is LocalCameraEntry.Rejected)
    }

    @Test fun uiIndexStoresOnlyIdOrEmptyLocalMarkerAndRemovesOnlyPointer() {
        val root = temp.newFolder()
        val pointer = LocalTaskUiIndex(root)
        val recordFile = File(root, "record-kept").apply { writeText("fixture") }
        assertEquals(TaskUiIndexState.Inactive, pointer.read())
        assertTrue(pointer.write(null))
        assertEquals(0L, File(root, "ui_active_task").length())
        assertEquals(TaskUiIndexState.Pending, LocalTaskUiIndex(root).read())
        assertFalse(pointer.write("some private text with spaces"))
        assertTrue(pointer.write("task_demo"))
        assertEquals("task_demo", File(root, "ui_active_task").readText())
        assertEquals(TaskUiIndexState.Active("task_demo"), LocalTaskUiIndex(root).read())
        File(root, "ui_active_task").writeText("../unsafe")
        assertEquals(TaskUiIndexState.Rejected, pointer.read())
        assertTrue(pointer.exit())
        assertEquals(TaskUiIndexState.Inactive, pointer.read())
        assertTrue(recordFile.exists())
    }

    @Test fun createReviseConfirmRestoreAndExitKeepLocalRecordSeparate() {
        val root = temp.newFolder()
        val index = LocalTaskUiIndex(root)
        val owner = "owner_fixture"
        val store = PhotoTaskStore(File(root, "records"), owner)
        val gateway = LocalTaskUiGateway(index) { LocalTaskStoreAccess.Found(owner, store, File(root, "artifacts")) }
        val pending = gateway.enter()
        assertTrue(pending.usable)
        assertNull(pending.record)
        val parsed = draft()
        val created = gateway.draft(pending, parsed, localText)
        assertEquals("task_demo", created.taskId)
        assertEquals(TaskPhase.DRAFT, created.record?.phase)
        assertEquals(listOf(localText), created.record?.history?.forTaskDisplay())
        assertEquals(TaskUiIndexState.Active("task_demo"), index.read())
        assertEquals(created.record?.scope, local(gateway.restore()).record?.scope)
        assertTrue(gateway.verifyReady(created).record?.phase != TaskPhase.READY)
        val confirmed = gateway.confirm(created)
        assertEquals(TaskPhase.READY, confirmed.record?.phase)
        assertTrue(gateway.verifyReady(confirmed).usable)
        // A stale card cannot confirm/revise a changed record.
        assertFalse(gateway.confirm(created).usable)
        val updatedText = "帮我拍夜景，禁止上传"
        val updated = gateway.draft(confirmed, draft("ignored_new_id", updatedText), updatedText)
        assertEquals("task_demo", updated.taskId)
        assertEquals(2, updated.record?.task?.revision)
        assertEquals(confirmed.record!!.generation + 1L, updated.record?.generation)
        assertEquals(TaskPhase.DRAFT, updated.record?.phase)
        assertEquals(listOf(localText, updatedText), updated.record?.history?.forTaskDisplay())
        assertEquals(updated.record?.scope, gateway.refreshOriginal("task_demo").record?.scope)
        assertFalse(gateway.refreshOriginal("wrong_id").usable)
        assertTrue(gateway.exit())
        assertEquals(LocalTaskWorkspaceState.Legacy, gateway.restore())
        assertTrue(store.read("task_demo") is TaskStoreResult.Found)
    }

    @Test fun pendingDescriptionOrUnreviewedRestorationBlocksLocalContinuation() {
        val record = PhotoTaskRecord("owner_demo", draft().task)
        val draftState = LocalTaskWorkspaceState.Local(record.task.taskId, record)
        assertFalse(needsLocalTaskResumeReview(draftState))
        assertTrue(canContinueLocalTask(draftState, TaskPhase.DRAFT, false, false, false))
        assertFalse(canContinueLocalTask(draftState, TaskPhase.DRAFT, false, true, false))
        assertFalse(canContinueLocalTask(draftState, TaskPhase.READY, false, false, false))
        val ready = record.confirm(record.scope)
        val readyState = LocalTaskWorkspaceState.Local(ready.task.taskId, ready)
        assertTrue(needsLocalTaskResumeReview(readyState))
        assertFalse(canContinueLocalTask(readyState, TaskPhase.READY, false, false, true))
        assertFalse(canContinueLocalTask(readyState, TaskPhase.READY, true, false, false))
        assertFalse(canContinueLocalTask(readyState, TaskPhase.READY, false, true, false))
        assertFalse(canContinueLocalTask(readyState.copy(usable = false), TaskPhase.READY, false, false, false))
        assertTrue(canContinueLocalTask(readyState, TaskPhase.READY, false, false, false))
    }

    @Test fun rejectedProviderOrCorruptPointerCannotBecomeLegacyUntilExplicitExit() {
        val root = temp.newFolder()
        val index = LocalTaskUiIndex(root)
        val gateway = LocalTaskUiGateway(index) { LocalTaskStoreAccess.Rejected("invalid_owner") }
        assertFalse(gateway.enter().usable)
        assertEquals(TaskUiIndexState.Inactive, index.read())
        File(root, "ui_active_task").writeText("task_demo")
        assertFalse(local(gateway.restore()).usable)
        File(root, "ui_active_task").writeText("bad/identifier")
        assertFalse(local(gateway.restore()).usable)
        assertTrue(gateway.exit())
        assertEquals(LocalTaskWorkspaceState.Legacy, gateway.restore())
    }

    private val resumeArtifact = TaskImageArtifact("version_ui", 1, "00".repeat(32), 2, 2, "image/jpeg")
    private fun resumeTask() = PhotoTask("task_resume_ui", 1, "general_photo",
        listOf("preserve_colors"), emptyList(), TaskPolicy.local(), listOf("analyze", "save_gallery"))

    private fun cameraEntry(record: PhotoTaskRecord): LocalCameraEntry =
        resolveLocalCameraEntry(true, record.task.taskId) { TaskStoreResult.Found(record) }

    @Test fun allTrustedRecoveryPhasesAreStateViewsNotLegacyOrExecution() {
        val draft = PhotoTaskRecord("owner_ui", resumeTask())
        val ready = draft.confirm(draft.scope)
        val processing = ready.startShot(ready.scope, "shot_ui", "run_ui")
        val review = processing.acceptVersion(processing.scope, resumeArtifact.artifactId, resumeArtifact)
        val approved = review.approveSave(review.scope, "action_ui", "approval_ui")
        val binding = approved.approval!!.binding
        val claimed = approved.claimSave(approved.scope, binding)
        val pending = claimed.attachPendingGallery(claimed.scope, binding, "content://synthetic/images/1")
        val saved = pending.finishSave(pending.scope, binding,
            LocalSaveReceipt(binding, "receipt_ui", true, "content://synthetic/images/1"))
        val cancelled = draft.cancel(draft.scope)
        val records = listOf(draft, ready, processing, review, approved, claimed, pending, saved, cancelled)
        val before = records.map(PhotoTaskRecordCodec::encode)
        assertTrue(cameraEntry(draft) is LocalCameraEntry.Rejected)
        assertTrue(cameraEntry(cancelled) is LocalCameraEntry.Rejected)
        assertSame(ready, cameraEntry(ready).trustedRecordOrNull())
        assertTrue((cameraEntry(processing) as LocalCameraEntry.Resume).state is LocalTaskResumeState.Interrupted)
        assertTrue((cameraEntry(review) as LocalCameraEntry.Resume).state is LocalTaskResumeState.Review)
        assertTrue(((cameraEntry(approved) as LocalCameraEntry.Resume).state as LocalTaskResumeState.Review).hasUnclaimedApproval)
        assertFalse(((cameraEntry(claimed) as LocalCameraEntry.Resume).state as LocalTaskResumeState.SaveRecovery).hasKnownTarget)
        assertTrue(((cameraEntry(pending) as LocalCameraEntry.Resume).state as LocalTaskResumeState.SaveRecovery).hasKnownTarget)
        assertTrue(((cameraEntry(saved) as LocalCameraEntry.Resume).state as LocalTaskResumeState.SavedHistory).hasGalleryReceipt)
        assertSame(saved, cameraEntry(saved).trustedRecordOrNull())
        assertNull(cameraEntry(cancelled).trustedRecordOrNull())
        assertNull(LocalCameraEntry.Legacy.trustedRecordOrNull())
        assertEquals(before, records.map(PhotoTaskRecordCodec::encode))
        var calls = 0
        for (record in listOf(draft, ready, review, approved, claimed, pending, saved, cancelled)) {
            val entry = cameraEntry(record)
            assertFalse(canInterruptLocalEntry(entry, record.scope, false))
            assertTrue(interruptLocalCameraEntry(entry, record.scope) { calls++; TaskStoreResult.Absent } is LocalCameraEntry.Rejected)
        }
        assertEquals(0, calls)
    }

    @Test fun statusOpeningChecksPendingInputRestorationScopeAndTrustedPointer() {
        val root = temp.newFolder()
        val owner = "owner_ui"
        val index = LocalTaskUiIndex(root)
        var writes = 0
        val store = PhotoTaskStore(File(root, "records"), owner, AtomicTaskWriter { target, bytes ->
            writes++
            LocalAtomicTaskWriter.write(target, bytes)
        })
        val gateway = LocalTaskUiGateway(index) { LocalTaskStoreAccess.Found(owner, store, File(root, "artifacts")) }
        val initial = gateway.enter()
        val created = gateway.draft(initial, LocalTaskPreflight.Draft(resumeTask(), true, true), localText)
        val draft = requireNotNull(created.record)
        assertFalse(canOpenLocalTaskState(created, false, false, false))
        assertFalse(gateway.verifyOpen(created).usable)
        val ready = gateway.confirm(created)
        val record = requireNotNull(ready.record)
        val pre = writes
        assertTrue(needsLocalTaskResumeReview(ready))
        assertTrue(canOpenLocalTaskState(ready, false, false, false))
        assertFalse(canOpenLocalTaskState(ready, true, false, false))
        assertFalse(canOpenLocalTaskState(ready, false, true, false))
        assertFalse(canOpenLocalTaskState(ready, false, false, true))
        assertFalse(canOpenLocalTaskState(ready.copy(usable = false), false, false, false))
        assertFalse(canOpenLocalTaskState(ready.copy(taskId = "other"), false, false, false))
        assertFalse(canOpenLocalTaskState(ready.copy(pendingRevision = PendingRevisionVerification(draft, record)), false, false, false))
        assertFalse(canOpenLocalTaskState(ready.copy(revisionReviewRequired = true), false, false, false))
        assertEquals(record.scope, gateway.verifyOpen(ready).record?.scope)
        assertEquals(pre, writes)

        val processing = (store.update(record.scope) { it.startShot(record.scope, "shot_ui", "run_ui") } as TaskStoreResult.Found).record
        val restored = local(gateway.restore())
        assertTrue(needsLocalTaskResumeReview(restored))
        assertTrue(canOpenLocalTaskState(restored, false, false, false))
        assertFalse(gateway.verifyOpen(ready).usable)
        assertEquals(processing.scope, gateway.verifyOpen(restored).record?.scope)
        val review = (store.update(processing.scope) { it.acceptVersion(processing.scope, resumeArtifact.artifactId, resumeArtifact) } as TaskStoreResult.Found).record
        val reviewed = gateway.refreshOriginal(review.task.taskId)
        assertTrue(needsLocalTaskResumeReview(reviewed))
        assertFalse(canOpenLocalTaskState(reviewed, false, false, true))
        assertTrue(canOpenLocalTaskState(reviewed, false, false, false))
        assertFalse(gateway.verifyOpen(restored).usable)
        assertFalse(gateway.refreshOriginal("different_id").usable)
        assertTrue(gateway.resolveActiveRecord(review.task.taskId) is TaskStoreResult.Found)
        val currentWrites = writes
        assertTrue(index.write("different_id"))
        assertFalse(gateway.verifyOpen(reviewed).usable)
        assertTrue(gateway.resolveActiveRecord(review.task.taskId) is TaskStoreResult.Rejected)
        assertTrue(gateway.interruptActiveRecord(processing.scope) is TaskStoreResult.Rejected)
        assertEquals(currentWrites, writes)
    }

    @Test fun interruptRequiresExplicitCurrentTokenAndPreservesVersionWithoutReplaying() {
        val root = temp.newFolder()
        val owner = "owner_ui"
        var writes = 0
        val store = PhotoTaskStore(root, owner, AtomicTaskWriter { target, bytes ->
            writes++
            LocalAtomicTaskWriter.write(target, bytes)
        })
        val draft = (store.createDraft(resumeTask(), localText) as TaskStoreResult.Found).record
        val ready = (store.update(draft.scope) { it.confirm(draft.scope) } as TaskStoreResult.Found).record
        val shot = (store.update(ready.scope) { it.startShot(ready.scope, "shot_ui", "run_ui") } as TaskStoreResult.Found).record
        val review = (store.update(shot.scope) { it.acceptVersion(shot.scope, resumeArtifact.artifactId, resumeArtifact) } as TaskStoreResult.Found).record
        val processing = (store.update(review.scope) { it.startRun(review.scope, "next_run_ui") } as TaskStoreResult.Found).record
        val entry = resolveLocalCameraEntry(true, processing.task.taskId) { store.resolve(it, true) }
        val beforeWrites = writes
        var callbacks = 0
        fun interrupt(current: LocalCameraEntry, scope: TaskScope) =
            interruptLocalCameraEntry(current, scope) { callbacks++; LocalTaskResume.interruptProcessing(store, it) }
        assertTrue(canInterruptLocalEntry(entry, processing.scope, false))
        assertFalse(canInterruptLocalEntry(entry, processing.scope, true))
        assertFalse(canInterruptLocalEntry(entry, null, false))
        assertFalse(canInterruptLocalEntry(entry, shot.scope, false))
        assertTrue(interrupt(entry, shot.scope) is LocalCameraEntry.Rejected)
        assertEquals(0, callbacks)
        assertEquals(beforeWrites, writes)
        val updated = interrupt(entry, processing.scope) as LocalCameraEntry.Resume
        assertTrue(updated.state is LocalTaskResumeState.Review)
        assertEquals(processing.selectedVersionId, updated.state.record.selectedVersionId)
        assertEquals(processing.versions, updated.state.record.versions)
        assertEquals(processing.generation + 1, updated.state.record.generation)
        assertEquals(beforeWrites + 1, writes)
        assertEquals(1, callbacks)
        assertFalse(canInterruptLocalEntry(updated, processing.scope, false))
        assertTrue(interrupt(updated, processing.scope) is LocalCameraEntry.Rejected)
        assertEquals(1, callbacks)
        assertTrue(interrupt(entry, processing.scope) is LocalCameraEntry.Rejected)
        assertEquals(2, callbacks) // stale explicit token reaches CAS, which rejects without writing
        assertEquals(beforeWrites + 1, writes)
    }

    @Test fun interruptFailureAfterAtomicMoveBlocksUntilReadbackWithoutRepeatingWrite() {
        val root = temp.newFolder()
        val owner = "owner_ui"
        var failure = 0
        var writes = 0
        val store = PhotoTaskStore(root, owner, AtomicTaskWriter { target, bytes ->
            if (failure == 1) throw java.io.IOException("fixture before move")
            writes++
            LocalAtomicTaskWriter.write(target, bytes)
            if (failure == 2) throw java.io.IOException("fixture after move")
        })
        val draft = (store.createDraft(resumeTask(), localText) as TaskStoreResult.Found).record
        val ready = (store.update(draft.scope) { it.confirm(draft.scope) } as TaskStoreResult.Found).record
        val processing = (store.update(ready.scope) { it.startShot(ready.scope, "shot_ui", "run_ui") } as TaskStoreResult.Found).record
        fun read() = resolveLocalCameraEntry(true, processing.task.taskId) { store.resolve(it, true) }
        var entry = read()
        val before = writes
        var calls = 0
        fun interrupt(current: LocalCameraEntry) = interruptLocalCameraEntry(current, processing.scope) {
            calls++
            LocalTaskResume.interruptProcessing(store, it)
        }
        failure = 1
        val preMove = interrupt(entry)
        assertTrue(preMove is LocalCameraEntry.Rejected)
        assertNull(preMove.trustedRecordOrNull())
        assertFalse(canInterruptLocalEntry(preMove, processing.scope, false))
        assertTrue(interrupt(preMove) is LocalCameraEntry.Rejected)
        assertEquals(1, calls)
        assertEquals(before, writes)
        entry = read()
        assertTrue(canInterruptLocalEntry(entry, processing.scope, false))
        failure = 2
        val unknown = interrupt(entry)
        assertTrue(unknown is LocalCameraEntry.Rejected)
        assertFalse(canInterruptLocalEntry(unknown, processing.scope, false))
        assertEquals(2, calls)
        assertEquals(before + 1, writes)
        val rejectedRead = resolveLocalCameraEntry(true, processing.task.taskId) { TaskStoreResult.Rejected("fixture read failure") }
        assertTrue(rejectedRead is LocalCameraEntry.Rejected)
        assertFalse(canInterruptLocalEntry(rejectedRead, processing.scope, false))
        val reread = read() as LocalCameraEntry.Ready
        assertEquals(processing.generation + 1, reread.record.generation)
        assertFalse(canInterruptLocalEntry(reread, processing.scope, false))
        assertEquals(before + 1, writes)
        assertEquals(2, calls)
    }

    @Test fun providerLookupChangingActivePointerCannotResolveOrInterruptOldTask() {
        val root = temp.newFolder()
        val owner = "owner_ui"
        val index = LocalTaskUiIndex(root)
        var writes = 0
        val store = PhotoTaskStore(File(root, "records"), owner, AtomicTaskWriter { file, bytes ->
            writes++
            LocalAtomicTaskWriter.write(file, bytes)
        })
        val draft = (store.createDraft(resumeTask(), localText) as TaskStoreResult.Found).record
        val ready = (store.update(draft.scope) { it.confirm(draft.scope) } as TaskStoreResult.Found).record
        val processing = (store.update(ready.scope) { it.startShot(ready.scope, "shot_ui", "run_ui") } as TaskStoreResult.Found).record
        val id = processing.task.taskId
        val before = writes
        var changePointer = true
        val gateway = LocalTaskUiGateway(index) {
            // Deterministic interleaving at provider acquisition, after the optimistic pointer check.
            if (changePointer) assertTrue(LocalTaskUiIndex(root).write("other_task"))
            LocalTaskStoreAccess.Found(owner, store, File(root, "artifacts"))
        }
        assertTrue(index.write(id))
        assertTrue(gateway.resolveActiveRecord(id) is TaskStoreResult.Rejected)
        assertEquals(TaskUiIndexState.Active("other_task"), index.read())
        assertTrue(index.write(id))
        assertTrue(gateway.interruptActiveRecord(processing.scope) is TaskStoreResult.Rejected)
        assertEquals(before, writes)
        assertEquals(processing.scope, (store.read(id) as TaskStoreResult.Found).record.scope)
        changePointer = false
        assertTrue(index.write(id))
        assertEquals(processing.scope, (gateway.resolveActiveRecord(id) as TaskStoreResult.Found).record.scope)
        assertEquals(before, writes)
        val interrupted = (gateway.interruptActiveRecord(processing.scope) as TaskStoreResult.Found).record
        assertEquals(TaskPhase.READY, interrupted.phase)
        assertEquals(processing.generation + 1, interrupted.generation)
        assertEquals(before + 1, writes)
    }

    @Test fun startedInterruptOrdersBeforeConcurrentExitAndOnlyWritesOnce() {
        val root = temp.newFolder()
        val owner = "owner_ui"
        val index = LocalTaskUiIndex(root)
        val writerEntered = CountDownLatch(1)
        val finishWrite = CountDownLatch(1)
        val exitStarted = CountDownLatch(1)
        val holdWrite = AtomicBoolean(false)
        var writes = 0
        val store = PhotoTaskStore(File(root, "records"), owner, AtomicTaskWriter { file, bytes ->
            if (holdWrite.get()) {
                writerEntered.countDown()
                check(finishWrite.await(5, TimeUnit.SECONDS))
            }
            writes++
            LocalAtomicTaskWriter.write(file, bytes)
        })
        val draft = (store.createDraft(resumeTask(), localText) as TaskStoreResult.Found).record
        val ready = (store.update(draft.scope) { it.confirm(draft.scope) } as TaskStoreResult.Found).record
        val processing = (store.update(ready.scope) { it.startShot(ready.scope, "shot_ui", "run_ui") } as TaskStoreResult.Found).record
        val id = processing.task.taskId
        assertTrue(index.write(id))
        val gateway = LocalTaskUiGateway(index) { LocalTaskStoreAccess.Found(owner, store, File(root, "artifacts")) }
        val before = writes
        val threads = Executors.newFixedThreadPool(2)
        holdWrite.set(true)
        try {
            val interrupt = threads.submit(Callable { gateway.interruptActiveRecord(processing.scope) })
            assertTrue(writerEntered.await(5, TimeUnit.SECONDS))
            val exit = threads.submit(Callable {
                exitStarted.countDown()
                // Different index object must still use the shared process monitor.
                LocalTaskUiIndex(root).exit()
            })
            assertTrue(exitStarted.await(5, TimeUnit.SECONDS))
            try {
                exit.get(250, TimeUnit.MILLISECONDS)
                fail("Exit must wait for the already-started private record CAS")
            } catch (_: TimeoutException) {
                // The active-pointer operation precedes exit in the same lock order.
            } finally {
                finishWrite.countDown()
            }
            assertTrue(interrupt.get(5, TimeUnit.SECONDS) is TaskStoreResult.Found)
            assertTrue(exit.get(5, TimeUnit.SECONDS))
            assertEquals(TaskUiIndexState.Inactive, index.read())
            assertEquals(before + 1, writes)
            assertTrue(gateway.resolveActiveRecord(id) is TaskStoreResult.Rejected)
            assertTrue(gateway.interruptActiveRecord(processing.scope) is TaskStoreResult.Rejected)
            assertEquals(before + 1, writes)
        } finally {
            finishWrite.countDown()
            threads.shutdownNow()
        }
    }

    @Test fun ambiguousActiveInterruptReleasesPointerLockAndRequiresExplicitReadback() {
        val root = temp.newFolder()
        val owner = "owner_ui"
        val index = LocalTaskUiIndex(root)
        var throwAfterMove = false
        var writes = 0
        val store = PhotoTaskStore(File(root, "records"), owner, AtomicTaskWriter { file, bytes ->
            writes++
            LocalAtomicTaskWriter.write(file, bytes)
            if (throwAfterMove) throw java.io.IOException("fixture uncertain active write")
        })
        val draft = (store.createDraft(resumeTask(), localText) as TaskStoreResult.Found).record
        val ready = (store.update(draft.scope) { it.confirm(draft.scope) } as TaskStoreResult.Found).record
        val processing = (store.update(ready.scope) { it.startShot(ready.scope, "shot_ui", "run_ui") } as TaskStoreResult.Found).record
        val id = processing.task.taskId
        assertTrue(index.write(id))
        val gateway = LocalTaskUiGateway(index) { LocalTaskStoreAccess.Found(owner, store, File(root, "artifacts")) }
        val before = writes
        throwAfterMove = true
        val observed = resolveLocalCameraEntry(true, id) { gateway.resolveActiveRecord(it) }
        val unknown = interruptLocalCameraEntry(observed, processing.scope, gateway::interruptActiveRecord)
        assertTrue(unknown is LocalCameraEntry.Rejected)
        assertFalse(canInterruptLocalEntry(unknown, processing.scope, false))
        assertEquals(before + 1, writes)
        val pool = Executors.newSingleThreadExecutor()
        try {
            assertTrue(pool.submit(Callable { LocalTaskUiIndex(root).write("other_task") }).get(5, TimeUnit.SECONDS))
        } finally { pool.shutdownNow() }
        assertTrue(gateway.resolveActiveRecord(id) is TaskStoreResult.Rejected)
        assertTrue(gateway.interruptActiveRecord(processing.scope) is TaskStoreResult.Rejected)
        assertEquals(before + 1, writes)
        assertTrue(index.write(id))
        val reread = resolveLocalCameraEntry(true, id) { gateway.resolveActiveRecord(it) } as LocalCameraEntry.Ready
        assertEquals(processing.generation + 1, reread.record.generation)
        assertFalse(canInterruptLocalEntry(reread, processing.scope, false))
        assertEquals(before + 1, writes)
    }

    @Test fun inactiveAdmissionIsSharedAcrossWorkspacesAndCannotSurvivePointerAba() {
        val root = temp.newFolder()
        val first = LocalTaskUiIndex(root)
        val second = LocalTaskUiIndex(File(root, "."))
        val old = requireNotNull(first.acquireInactiveLease())
        assertSame(old, second.acquireInactiveLease())
        assertTrue(second.verifyInactive(old))
        assertTrue(first.isCurrent(old))
        assertTrue(root.listFiles().orEmpty().isEmpty()) // read/lease does not write a file
        assertTrue(second.write(null))
        assertEquals(TaskUiIndexState.Pending, first.read())
        assertTrue(old.isRevoked())
        assertFalse(first.isCurrent(old))
        assertNull(first.acquireInactiveLease())
        assertTrue(second.exit())
        assertEquals(TaskUiIndexState.Inactive, first.read())
        assertFalse(first.verifyInactive(old))
        val fresh = requireNotNull(second.acquireInactiveLease())
        assertNotSame(old, fresh)
        assertSame(fresh, first.acquireInactiveLease())
        assertFalse(first.verifyInactive(old)) // obsolete ticket cannot revoke newer admission
        assertTrue(first.verifyInactive(fresh))
        assertTrue(first.write("task_demo"))
        assertEquals(TaskUiIndexState.Active("task_demo"), second.read())
        assertTrue(fresh.isRevoked())
        assertTrue(second.exit())
        assertEquals(TaskUiIndexState.Inactive, first.read())
        assertFalse(second.isCurrent(fresh))
        val newest = requireNotNull(first.acquireInactiveLease())
        assertNotSame(fresh, newest)
        assertTrue(second.verifyInactive(newest))
    }

    @Test fun failedInvalidAndIdempotentMutationAttemptsRevokeWithoutChangingFileSemantics() {
        val absent = File(temp.newFolder(), "not_created")
        val index = LocalTaskUiIndex(absent)
        val first = requireNotNull(index.acquireInactiveLease())
        assertFalse(absent.exists())
        assertFalse(index.write(null)) // existing write fails when trusted root is missing
        assertTrue(first.isRevoked())
        assertFalse(index.isCurrent(first))
        assertFalse(absent.exists())
        val second = requireNotNull(index.acquireInactiveLease())
        assertTrue(index.exit()) // old behavior: exit missing root succeeds and creates nothing
        assertTrue(second.isRevoked())
        assertFalse(absent.exists())

        val root = temp.newFolder()
        val a = LocalTaskUiIndex(root)
        val b = LocalTaskUiIndex(root)
        val invalid = requireNotNull(a.acquireInactiveLease())
        assertFalse(b.write("../invalid"))
        assertEquals(TaskUiIndexState.Inactive, a.read())
        assertTrue(invalid.isRevoked())
        assertTrue(root.listFiles().orEmpty().isEmpty())
        repeat(2) {
            val lease = requireNotNull(a.acquireInactiveLease())
            assertTrue(b.exit()) // idempotent same-state transition still invalidates
            assertTrue(lease.isRevoked())
            assertFalse(a.verifyInactive(lease))
        }
        assertTrue(a.write(null))
        assertTrue(b.write(null)) // same Pending write still has original success semantics
        assertEquals(TaskUiIndexState.Pending, a.read())
        assertNull(a.acquireInactiveLease())
        assertTrue(a.write("task_demo"))
        assertTrue(b.write("task_demo")) // same Active write
        assertEquals(TaskUiIndexState.Active("task_demo"), a.read())
        assertNull(b.acquireInactiveLease())
    }

    @Test fun wrongRootOrOldAdmissionRejectsWithoutPoisoningCurrentOtherRoot() {
        val aRoot = temp.newFolder()
        val bRoot = temp.newFolder()
        val a = LocalTaskUiIndex(aRoot)
        val b = LocalTaskUiIndex(bRoot)
        val aLease = requireNotNull(a.acquireInactiveLease())
        val bLease = requireNotNull(b.acquireInactiveLease())
        assertNotSame(aLease, bLease)
        assertFalse(a.isCurrent(bLease))
        assertFalse(b.verifyInactive(aLease))
        assertFalse(aLease.isRevoked())
        assertFalse(bLease.isRevoked())
        assertTrue(a.verifyInactive(aLease))
        assertTrue(b.verifyInactive(bLease))
        assertTrue(a.exit())
        assertTrue(aLease.isRevoked())
        assertTrue(b.isCurrent(bLease))
        val fresh = requireNotNull(a.acquireInactiveLease())
        assertFalse(a.verifyInactive(aLease))
        assertTrue(a.verifyInactive(fresh))
        assertTrue(b.verifyInactive(bLease))
    }

    @Test fun finalMemoryGuardDoesNotReadDiskAndShortActualCheckRevokesObservedCorruption() {
        val root = temp.newFolder()
        val index = LocalTaskUiIndex(root)
        val pointer = File(root, "ui_active_task")
        val lease = requireNotNull(index.acquireInactiveLease())
        // Test-only out-of-band change bypasses the production write/exit observation.
        pointer.writeText("../corrupt")
        assertTrue(index.isCurrent(lease)) // memory guard deliberately does not open files
        assertFalse(lease.isRevoked())
        assertFalse(index.verifyInactive(lease)) // phase boundary observes actual invalid state
        assertTrue(lease.isRevoked())
        assertEquals(TaskUiIndexState.Rejected, index.read())
        assertNull(index.acquireInactiveLease())
        assertTrue(pointer.delete())
        val fresh = requireNotNull(index.acquireInactiveLease())
        assertNotSame(lease, fresh)
        pointer.writeText("task_demo")
        assertEquals(TaskUiIndexState.Active("task_demo"), LocalTaskUiIndex(root).read())
        assertTrue(fresh.isRevoked()) // ordinary observation is fail closed too
        assertFalse(index.isCurrent(fresh))
        assertTrue(pointer.delete())
        assertFalse(index.verifyInactive(fresh))
    }

    @Test fun replacingEqualPathAdmissionPreservesLiveLeaseAcrossDifferentIndexInstances() {
        val root = temp.newFolder()
        val first = LocalTaskUiIndex(root)
        val second = LocalTaskUiIndex(File(root, "."))
        val old = requireNotNull(first.acquireInactiveLease())
        assertEquals(root.absoluteFile.toPath().normalize(), old.root)
        assertSame(old, second.acquireInactiveLease())
        assertTrue(first.exit())
        val fresh = requireNotNull(second.acquireInactiveLease())
        assertNotSame(old, fresh)
        assertNotSame(old.root, fresh.root) // equal normalized paths from distinct instances
        assertEquals(old.root, fresh.root)
        // Repeated acquire must return the exact live lease with its strongly retained key.
        repeat(15) {
            val third = LocalTaskUiIndex(File(root, "."))
            assertSame(fresh, third.acquireInactiveLease())
            assertTrue(third.isCurrent(fresh))
            assertFalse(third.isCurrent(old))
        }
        assertFalse(fresh.isRevoked())
    }

    @Test fun concurrentWorkspaceWriteExitAbaCannotRevalidateAnOldLeaseOrPoisonNewLease() {
        val root = temp.newFolder()
        val initial = LocalTaskUiIndex(root)
        val old = requireNotNull(initial.acquireInactiveLease())
        val mutationDone = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val writer = pool.submit(Callable {
                val other = LocalTaskUiIndex(root)
                assertTrue(other.write("task_concurrent"))
                assertTrue(other.exit())
                mutationDone.countDown()
                true
            })
            val reader = pool.submit(Callable {
                assertTrue(mutationDone.await(5, TimeUnit.SECONDS))
                val another = LocalTaskUiIndex(root)
                assertEquals(TaskUiIndexState.Inactive, another.read())
                assertTrue(old.isRevoked())
                assertFalse(another.isCurrent(old))
                assertFalse(another.verifyInactive(old))
                val fresh = requireNotNull(another.acquireInactiveLease())
                assertNotSame(old, fresh)
                assertFalse(initial.verifyInactive(old))
                assertTrue(initial.isCurrent(fresh))
                assertTrue(initial.verifyInactive(fresh))
                fresh
            })
            assertTrue(writer.get(5, TimeUnit.SECONDS))
            val current = reader.get(5, TimeUnit.SECONDS)
            assertSame(current, initial.acquireInactiveLease())
            assertTrue(initial.isCurrent(current))
        } finally {
            mutationDone.countDown()
            pool.shutdownNow()
        }
    }
}
