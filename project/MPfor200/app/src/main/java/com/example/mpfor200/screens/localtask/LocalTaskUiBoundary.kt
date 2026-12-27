package com.example.mpfor200.screens.localtask

import com.example.mpfor200.agent.task.LocalTaskIntentParser
import com.example.mpfor200.agent.task.LocalTaskPreflight
import com.example.mpfor200.agent.task.LocalTaskStoreAccess
import com.example.mpfor200.agent.task.LocalTaskResume
import com.example.mpfor200.agent.task.LocalTaskResumeState
import com.example.mpfor200.agent.task.TaskScope
import com.example.mpfor200.agent.task.PhotoTask
import com.example.mpfor200.agent.task.PhotoTaskRecord
import com.example.mpfor200.agent.task.PhotoTaskRecordCodec
import com.example.mpfor200.agent.task.TaskPhase
import com.example.mpfor200.agent.task.TaskStoreResult
import com.example.mpfor200.agent.task.validTaskId
import com.example.mpfor200.screens.ai.CapturePreset
import java.io.File
import java.io.FileOutputStream
import java.lang.ref.WeakReference
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.WeakHashMap

/** One app-private active pointer, never raw input, history, image URI or owner. */
internal sealed interface TaskUiIndexState {
    data object Inactive : TaskUiIndexState
    data object Pending : TaskUiIndexState // an empty existing file means forced local mode
    data class Active(val taskId: String) : TaskUiIndexState
    data object Rejected : TaskUiIndexState
}

/**
 * Process-local admission for an inactive private pointer, not permission to send.
 * Identity is the opaque stamp. Once revoked it cannot be revived by a later Inactive
 * state. It strongly retains the exact normalized Path used as the registry's weak key.
 */
internal class InactiveTaskPointerLease internal constructor(internal val root: Path) {
    @Volatile private var revoked = false
    fun isRevoked(): Boolean = revoked
    internal fun revoke() { revoked = true }
    override fun toString() = "InactiveTaskPointerLease(redacted)"
}

internal class LocalTaskUiIndex(directory: File) {
    private val root = directory.absoluteFile.toPath().normalize()
    private val target = root.resolve("ui_active_task")

    fun read(): TaskUiIndexState = synchronized(lock) {
        readPointerLocked().also { if (it != TaskUiIndexState.Inactive) revokeCurrentLeaseLocked() }
    }

    private fun readPointerLocked(): TaskUiIndexState {
        return try {
            if (Files.notExists(root, LinkOption.NOFOLLOW_LINKS)) return TaskUiIndexState.Inactive
            if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) return TaskUiIndexState.Rejected
            if (Files.notExists(target, LinkOption.NOFOLLOW_LINKS)) return TaskUiIndexState.Inactive
            if (!Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS) || Files.size(target) > 128)
                return TaskUiIndexState.Rejected
            val bytes = Files.readAllBytes(target)
            if (bytes.isEmpty()) return TaskUiIndexState.Pending
            if (bytes.size > 128) return TaskUiIndexState.Rejected
            val id = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
            if (validTaskId(id)) TaskUiIndexState.Active(id) else TaskUiIndexState.Rejected
        } catch (_: Exception) { TaskUiIndexState.Rejected }
    }

    /** Short actual pointer read before preparation/approval; creates no file. */
    fun acquireInactiveLease(): InactiveTaskPointerLease? = synchronized(lock) {
        if (read() != TaskUiIndexState.Inactive) return@synchronized null
        leases[root]?.get()?.takeUnless { it.isRevoked() }?.let { return@synchronized it }
        // WeakHashMap.put for an equal key may retain the old key object. Remove first,
        // so the live lease retains exactly the same Path object used by the registry.
        leases.remove(root)
        InactiveTaskPointerLease(root).also { leases[root] = WeakReference(it) }
    }

    /** Short actual pointer read at explicit approval and phase boundaries. */
    fun verifyInactive(lease: InactiveTaskPointerLease): Boolean = synchronized(lock) {
        if (!isCurrentLocked(lease)) return@synchronized false
        read() == TaskUiIndexState.Inactive && isCurrentLocked(lease)
    }

    /** Final transport/body-write guard: memory only, no pointer IO and no network lock. */
    fun isCurrent(lease: InactiveTaskPointerLease): Boolean = synchronized(lock) {
        isCurrentLocked(lease)
    }

    private fun isCurrentLocked(lease: InactiveTaskPointerLease): Boolean =
        lease.root == root && !lease.isRevoked() && leases[root]?.get() === lease

    private fun revokeCurrentLeaseLocked() {
        leases.remove(root)?.get()?.revoke()
    }

    /** Caller must first obtain the shared trusted provider; don't create its owner root here. */
    fun write(taskId: String?): Boolean = synchronized(lock) {
        // Every real attempt invalidates admission, including failure or same-value writes.
        revokeCurrentLeaseLocked()
        if (taskId != null && !validTaskId(taskId)) return@synchronized false
        try {
            if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS) ||
                (Files.exists(target, LinkOption.NOFOLLOW_LINKS) && !Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)))
                return@synchronized false
            val temp = Files.createTempFile(root, ".task-ui-", ".tmp")
            try {
                FileOutputStream(temp.toFile()).use {
                    it.write(taskId.orEmpty().toByteArray(Charsets.UTF_8))
                    it.fd.sync()
                }
                Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                true
            } finally { runCatching { Files.deleteIfExists(temp) } }
        } catch (_: Exception) { false }
    }

    /** Only an explicit exit clears the pointer. No task record or photograph is removed. */
    fun exit(): Boolean = synchronized(lock) {
        revokeCurrentLeaseLocked()
        try {
            if (Files.notExists(root, LinkOption.NOFOLLOW_LINKS)) return@synchronized true
            if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) return@synchronized false
            if (!Files.notExists(target, LinkOption.NOFOLLOW_LINKS) && !Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS))
                return@synchronized false
            Files.deleteIfExists(target)
            true
        } catch (_: Exception) { false }
    }

    /**
     * Final active-pointer check and short private record operation share the same monitor as
     * read/write/exit. Acquire the trusted provider before this call; do not use image IO, network,
     * callbacks into app navigation or camera here. Lock order is Index -> PhotoTaskStore.
     */
    fun withActiveTask(taskId: String, operation: () -> TaskStoreResult): TaskStoreResult = synchronized(lock) {
        if (read() != TaskUiIndexState.Active(taskId)) TaskStoreResult.Rejected("inactive_task")
        else operation()
    }

    private companion object {
        val lock = Any()
        val leases = WeakHashMap<Path,WeakReference<InactiveTaskPointerLease>>()
    }
}

/** Frontend route before any legacy shortcut/history/API/image-upload path. */
internal sealed interface LocalTaskSendRoute {
    data object NotReady : LocalTaskSendRoute
    data class Draft(val parsed: LocalTaskPreflight.Draft) : LocalTaskSendRoute
    data class Clarify(val message: String) : LocalTaskSendRoute
    data class Legacy(val chat: Boolean) : LocalTaskSendRoute
    data class LegacyPreset(val preset: CapturePreset) : LocalTaskSendRoute
}

internal fun routeLocalTaskSend(
    raw: String,
    indexReady: Boolean,
    localMode: Boolean,
    activeTask: Boolean,
    legacyChatMode: Boolean,
    hasLegacyImage: Boolean,
    exactLegacyPreset: () -> CapturePreset? = { null },
    legacyShortcut: () -> Boolean
): LocalTaskSendRoute {
    if (!indexReady) return LocalTaskSendRoute.NotReady
    var matchedPreset: CapturePreset? = null
    return when (val parsed = LocalTaskIntentParser.preflight(
        raw, activeTask = activeTask, forcePhotoTask = localMode, selectedImagePresent = hasLegacyImage,
        exactLegacyPreset = {
            matchedPreset = exactLegacyPreset()
            matchedPreset != null
        }
    )) {
        is LocalTaskPreflight.Draft -> LocalTaskSendRoute.Draft(parsed)
        is LocalTaskPreflight.Clarify -> LocalTaskSendRoute.Clarify(parsed.reason)
        LocalTaskPreflight.LegacyPreset -> {
            val preset = matchedPreset
            // Do not reinterpret even an inconsistent preset result as ordinary chat or upload.
            if (!localMode && !activeTask && !hasLegacyImage && preset != null)
                LocalTaskSendRoute.LegacyPreset(preset)
            else LocalTaskSendRoute.Clarify("快捷拍摄入口条件已变化，请重新明确描述。")
        }
        LocalTaskPreflight.NormalChat -> {
            if (localMode || activeTask) LocalTaskSendRoute.Clarify("请在本机任务中明确描述拍摄目标。")
            else LocalTaskSendRoute.Legacy(legacyChatMode || (!hasLegacyImage && legacyShortcut()))
        }
    }
}

/** In-memory only. A rejected IO result may still have committed the complete new record. */
internal class PendingRevisionVerification(
    val before: PhotoTaskRecord,
    val intended: PhotoTaskRecord
) {
    enum class Outcome { Old, New, Unknown }
    fun classify(actual: PhotoTaskRecord): Outcome = try {
        // Compare canonical *complete* private records, including scope, exact history and approval.
        val bytes = PhotoTaskRecordCodec.encode(actual)
        when {
            bytes == PhotoTaskRecordCodec.encode(before) -> Outcome.Old
            bytes == PhotoTaskRecordCodec.encode(intended) -> Outcome.New
            else -> Outcome.Unknown
        }
    } catch (_: Exception) { Outcome.Unknown }
    override fun toString() = "PendingRevisionVerification(revision=${intended.task.revision})"
}

internal sealed interface LocalTaskWorkspaceState {
    data object Loading : LocalTaskWorkspaceState
    data object Legacy : LocalTaskWorkspaceState
    data class Local(
        val taskId: String? = null,
        val record: PhotoTaskRecord? = null,
        val usable: Boolean = true,
        val message: String? = null,
        val pendingRevision: PendingRevisionVerification? = null,
        val revisionReviewRequired: Boolean = false
    ) : LocalTaskWorkspaceState
}

/** Restored confirmed cards require review; a new input must never start an old execution. */
internal fun needsLocalTaskResumeReview(state: LocalTaskWorkspaceState): Boolean =
    (state as? LocalTaskWorkspaceState.Local)?.record?.phase in
        setOf(TaskPhase.READY, TaskPhase.PROCESSING, TaskPhase.AWAITING_CONFIRM)

internal fun canContinueLocalTask(
    state: LocalTaskWorkspaceState.Local?,
    phase: TaskPhase,
    busy: Boolean,
    pendingInput: Boolean,
    reviewRequired: Boolean
): Boolean = state?.usable == true && state.record?.phase == phase &&
    state.pendingRevision == null && !state.revisionReviewRequired &&
    phase in setOf(TaskPhase.DRAFT, TaskPhase.READY) && !busy && !pendingInput && !reviewRequired

/** Opening the state page is not execution. Only these trusted phases may be inspected. */
private fun canInspectPhase(phase: TaskPhase) = phase in setOf(
    TaskPhase.READY, TaskPhase.PROCESSING, TaskPhase.AWAITING_CONFIRM, TaskPhase.SAVED
)

internal fun canOpenLocalTaskState(
    state: LocalTaskWorkspaceState.Local?,
    busy: Boolean,
    pendingInput: Boolean,
    reviewRequired: Boolean
): Boolean {
    val record = state?.record ?: return false
    return state.usable && state.taskId == record.task.taskId && record.task.policy.strictLocal &&
        canInspectPhase(record.phase) && state.pendingRevision == null && !state.revisionReviewRequired &&
        !busy && !pendingInput && !reviewRequired
}

/** IO-only UI adapter. Uses the shared trusted provider, not a UI-derived owner. */
internal class LocalTaskUiGateway(
    private val index: LocalTaskUiIndex,
    private val access: () -> LocalTaskStoreAccess
) {
    fun restore(): LocalTaskWorkspaceState = when (val pointer = index.read()) {
        TaskUiIndexState.Inactive -> LocalTaskWorkspaceState.Legacy
        TaskUiIndexState.Rejected -> blocked("本机任务入口无法读取。不会切换到普通联网模式。")
        TaskUiIndexState.Pending -> {
            if (access() is LocalTaskStoreAccess.Found) LocalTaskWorkspaceState.Local()
            else blocked("本机任务存储不可用。不会发送任务。")
        }
        is TaskUiIndexState.Active -> load(pointer.taskId)
    }

    fun enter(): LocalTaskWorkspaceState.Local {
        val restored = restore()
        if (restored is LocalTaskWorkspaceState.Local) return restored
        if (access() !is LocalTaskStoreAccess.Found) return blocked("本机任务存储不可用。不会发送任务。")
        return if (index.write(null)) LocalTaskWorkspaceState.Local()
        else blocked("无法记录本机模式入口。不会发送任务。")
    }

    private fun load(id: String): LocalTaskWorkspaceState.Local {
        val provider = access() as? LocalTaskStoreAccess.Found
            ?: return blocked("本机任务存储不可用。不会发送任务。", id)
        return fromResult(provider.store.resolve(id, explicitId = true), id)
    }

    private fun fromResult(result: TaskStoreResult, id: String): LocalTaskWorkspaceState.Local =
        if (result is TaskStoreResult.Found && result.record.task.taskId == id &&
            result.record.task.policy.strictLocal
        ) LocalTaskWorkspaceState.Local(id, result.record)
        else blocked("本机任务不存在、状态已变化或无法读取。未执行任何外发。", id)

    private fun blocked(message: String, id: String? = null, record: PhotoTaskRecord? = null) =
        LocalTaskWorkspaceState.Local(id, record, usable = false, message = message)

    private fun current(expected: LocalTaskWorkspaceState.Local): LocalTaskWorkspaceState.Local {
        if (!expected.usable || expected.pendingRevision != null || expected.revisionReviewRequired)
            return expected.copy(usable = false, message = "请重新读取并核对本机任务卡，勿重复提交。")
        val restored = restore()
        if (restored !is LocalTaskWorkspaceState.Local) return blocked("本机任务入口已改变，请重新进入。")
        if (!restored.usable || restored.taskId != expected.taskId || restored.record?.scope != expected.record?.scope) {
            return restored.copy(usable = false, message = "任务已变化，请重新读取后核对任务卡。")
        }
        return restored
    }

    fun retry(expected: LocalTaskWorkspaceState.Local): LocalTaskWorkspaceState.Local {
        expected.pendingRevision?.let { pending ->
            val id = pending.before.task.taskId
            if (index.read() != TaskUiIndexState.Active(id)) {
                return expected.copy(usable = false, message = "任务入口已改变，修改结果仍无法确认。")
            }
            val actual = load(id)
            val record = actual.record
            if (!actual.usable || record == null) {
                return expected.copy(usable = false, revisionReviewRequired = false,
                    message = "本机记录重新读取失败，保留输入且继续阻断。")
            }
            return when (pending.classify(record)) {
                PendingRevisionVerification.Outcome.Old -> actual.copy(
                    message = "已核对：原任务卡及历史未变更，可以手动重试修改。"
                )
                PendingRevisionVerification.Outcome.New -> actual.copy(
                    pendingRevision = pending, revisionReviewRequired = true,
                    message = "已核对：新修订和本机描述完整写入。请核对任务卡，不要重复提交。"
                )
                PendingRevisionVerification.Outcome.Unknown -> actual.copy(
                    usable = false, pendingRevision = pending,
                    message = "读回记录与本次修改前后均不完全一致，仍禁止确认或执行。"
                )
            }
        }

        val id = expected.taskId
        // A record may be durable even if linking the new pointer failed. Relink only that exact record.
        if (id != null && expected.record != null && index.read() == TaskUiIndexState.Pending) {
            val found = load(id)
            if (found.usable && found.record?.scope == expected.record.scope && index.write(id)) return found
            return blocked("无法重新关联当前本机任务。", id, expected.record)
        }
        val state = restore()
        return if (state is LocalTaskWorkspaceState.Local) state else enter()
    }

    /** Verify once more on explicit review; only the exact already-written record can clear the gate. */
    fun acknowledgeWrittenRevision(expected: LocalTaskWorkspaceState.Local): LocalTaskWorkspaceState.Local {
        if (!expected.usable || !expected.revisionReviewRequired || expected.pendingRevision == null)
            return expected.copy(usable = false, message = "请重新读取并核对本机任务卡。")
        val reread = retry(expected)
        return if (reread.usable && reread.revisionReviewRequired &&
            reread.pendingRevision === expected.pendingRevision
        ) reread.copy(pendingRevision = null, revisionReviewRequired = false, message = null)
        else reread
    }

    fun draft(
        expected: LocalTaskWorkspaceState.Local,
        parsed: LocalTaskPreflight.Draft,
        raw: String
    ): LocalTaskWorkspaceState.Local {
        val restored = current(expected)
        if (!restored.usable) return restored
        val store = (access() as? LocalTaskStoreAccess.Found)?.store
            ?: return blocked("本机任务存储不可用。不会发送任务。", restored.taskId, restored.record)
        if (restored.record == null && restored.taskId == null) {
            val created = store.createDraft(parsed.task, raw)
            if (created !is TaskStoreResult.Found) return restored.copy(message = "本机任务草稿写入失败，请重试。")
            val id = created.record.task.taskId
            if (!index.write(id)) return blocked("草稿已存本机，但入口关联失败，请重试读取。", id, created.record)
            return LocalTaskWorkspaceState.Local(id, created.record)
        }
        val record = restored.record ?: return blocked("当前任务无法读取。", restored.taskId)
        if (record.phase !in setOf(TaskPhase.DRAFT, TaskPhase.READY, TaskPhase.AWAITING_CONFIRM) ||
            record.approval?.claimed == true
        ) return restored.copy(message = "当前任务处理中或已结束，不能修改；请返回后重新确认。")
        val requested = parsed.task
        val replacement = try {
            PhotoTask(record.task.taskId, Math.addExact(record.task.revision, 1),
                requested.goal, requested.priorities, requested.protect, requested.policy,
                requested.allowedTools, requested.capture, requested.observations)
        } catch (_: Exception) { return restored.copy(message = "无法生成有效的本机任务修改。") }
        val intended = try {
            record.reviseWithHistory(record.scope, replacement, raw)
        } catch (_: Exception) {
            // Deterministic validation before touching the store; no revision write was attempted.
            return blocked("任务描述无效，未提交修改。请重新读取并修改。", record.task.taskId, record)
        }
        val updated = store.update(record.scope) { it.reviseWithHistory(record.scope, replacement, raw) }
        if (updated !is TaskStoreResult.Found) {
            // Rejected can be before or after atomic move. Keep the pending input and block execution.
            return blocked("任务修改结果尚未确认，请重新读取本机记录后核对。", record.task.taskId, record)
                .copy(pendingRevision = PendingRevisionVerification(record, intended))
        }
        return LocalTaskWorkspaceState.Local(record.task.taskId, updated.record)
    }

    fun confirm(expected: LocalTaskWorkspaceState.Local): LocalTaskWorkspaceState.Local {
        val restored = current(expected)
        if (!restored.usable) return restored
        val record = restored.record ?: return restored.copy(message = "请先创建任务卡。")
        if (record.phase != TaskPhase.DRAFT) return restored.copy(message = "当前任务不能再次确认。")
        val store = (access() as? LocalTaskStoreAccess.Found)?.store
            ?: return blocked("本机任务存储不可用。", record.task.taskId)
        return fromResult(store.update(record.scope) { it.confirm(record.scope) }, record.task.taskId)
    }

    /** Recheck the exact ID/current scope before opening the local camera boundary. */
    fun verifyReady(expected: LocalTaskWorkspaceState.Local): LocalTaskWorkspaceState.Local {
        val restored = current(expected)
        if (!restored.usable) return restored
        return if (restored.record?.phase == TaskPhase.READY) restored
        else restored.copy(message = "请确认当前任务卡后再进入本机相机。")
    }

    /** Recheck the active pointer and the exact scope before opening a local status page. */
    fun verifyOpen(expected: LocalTaskWorkspaceState.Local): LocalTaskWorkspaceState.Local {
        val restored = current(expected)
        if (!restored.usable) return restored
        return if (canOpenLocalTaskState(restored, false, false, false)) restored
        else restored.copy(usable = false, message = "当前任务不可查看执行状态，请重新读取任务卡。")
    }

    /** A status activity may only inspect the app-private active task, never a stale pointer. */
    fun resolveActiveRecord(id: String): TaskStoreResult {
        if (index.read() != TaskUiIndexState.Active(id)) return TaskStoreResult.Rejected("inactive_task")
        // First check is only a cheap reject; provider lookup can take time and stays outside the lock.
        val provider = access()
        return when (provider) {
            is LocalTaskStoreAccess.Found -> index.withActiveTask(id) {
                provider.store.resolve(id, explicitId = true)
            }
            is LocalTaskStoreAccess.Rejected -> TaskStoreResult.Rejected(provider.reason)
        }
    }

    /** The core CAS validates the full frozen scope; the active pointer is also rechecked. */
    fun interruptActiveRecord(expected: TaskScope): TaskStoreResult {
        if (index.read() != TaskUiIndexState.Active(expected.ref.taskId))
            return TaskStoreResult.Rejected("inactive_task")
        val provider = access() // outside the pointer monitor; finally recheck below
        return when (provider) {
            is LocalTaskStoreAccess.Found -> index.withActiveTask(expected.ref.taskId) {
                LocalTaskResume.interruptProcessing(provider.store, expected)
            }
            is LocalTaskStoreAccess.Rejected -> TaskStoreResult.Rejected(provider.reason)
        }
    }

    /** Never use the returned Intent payload as a task identity. */
    fun refreshOriginal(id: String): LocalTaskWorkspaceState.Local {
        return if (index.read() == TaskUiIndexState.Active(id)) load(id)
        else blocked("本机任务入口已变化，请重新读取。", id)
    }

    fun exit(): Boolean = index.exit()
}

/** Only absence of the task extra allows the old camera path, not a malformed explicit ID. */
internal sealed interface LocalCameraEntry {
    data object Legacy : LocalCameraEntry
    data object Loading : LocalCameraEntry
    data class Ready(val record: PhotoTaskRecord) : LocalCameraEntry
    data class Resume(val state: LocalTaskResumeState) : LocalCameraEntry
    data class Rejected(val message: String) : LocalCameraEntry
}

internal fun resolveLocalCameraEntry(
    explicitId: Boolean,
    id: String?,
    resolve: (String) -> TaskStoreResult
): LocalCameraEntry {
    if (!explicitId && id == null) return LocalCameraEntry.Legacy
    if (!explicitId || id == null || !validTaskId(id))
        return LocalCameraEntry.Rejected("本机任务标识无效。不会进入普通相机。")
    val result = resolve(id)
    val record = (result as? TaskStoreResult.Found)?.record
    if (record == null || record.task.taskId != id || !record.task.policy.strictLocal ||
        !canInspectPhase(record.phase)
    ) return LocalCameraEntry.Rejected("本机任务不存在、未确认或状态已变化，请返回重新核对。")
    return when (val state = LocalTaskResume.classify(record)) {
        is LocalTaskResumeState.Ready -> LocalCameraEntry.Ready(record)
        is LocalTaskResumeState.Interrupted,
        is LocalTaskResumeState.Review,
        is LocalTaskResumeState.SaveRecovery,
        is LocalTaskResumeState.SavedHistory -> LocalCameraEntry.Resume(state)
        is LocalTaskResumeState.Draft,
        is LocalTaskResumeState.Cancelled -> LocalCameraEntry.Rejected("当前任务不可进入本机状态页。")
    }
}

internal fun LocalCameraEntry.trustedRecordOrNull(): PhotoTaskRecord? = when (this) {
    is LocalCameraEntry.Ready -> record
    is LocalCameraEntry.Resume -> state.record.takeIf { canInspectPhase(it.phase) }
    else -> null
}

/** A dialog token belongs to the exact currently-inspected PROCESSING scope, never a later run. */
internal fun canInterruptLocalEntry(entry: LocalCameraEntry, requested: TaskScope?, busy: Boolean): Boolean {
    val interrupted = (entry as? LocalCameraEntry.Resume)?.state as? LocalTaskResumeState.Interrupted
    return !busy && requested != null && interrupted != null &&
        interrupted.record.scope == requested && interrupted.record.approval?.claimed != true
}

/** IO-only; a rejected/ambiguous write must be read back explicitly, not replayed. */
internal fun interruptLocalCameraEntry(
    entry: LocalCameraEntry,
    requested: TaskScope,
    interrupt: (TaskScope) -> TaskStoreResult
): LocalCameraEntry {
    if (!canInterruptLocalEntry(entry, requested, false))
        return LocalCameraEntry.Rejected("任务状态已变化，请重新读取；未重复中断。")
    val result = interrupt(requested)
    val record = (result as? TaskStoreResult.Found)?.record
    if (record == null || record.ownerId != requested.ownerId || record.task.ref != requested.ref ||
        requested.generation == Long.MAX_VALUE || record.generation != requested.generation + 1 ||
        (if (requested.versionId == null) record.phase != TaskPhase.READY
        else record.phase != TaskPhase.AWAITING_CONFIRM || record.selectedVersionId != requested.versionId ||
            record.shotId != requested.shotId || record.runId != requested.runId) ||
        record.approval != null
    ) return LocalCameraEntry.Rejected("中断结果尚未核实，请重新读取本机记录。不会自动重试。")
    return resolveLocalCameraEntry(true, requested.ref.taskId) { result }
}
