package com.example.mpfor200.agent.task

/** Immutable task-local record; generation changes invalidate any frozen operation. */
internal class PhotoTaskRecord(
    val ownerId: String, val task: PhotoTask, val generation: Long = 1,
    val phase: TaskPhase = TaskPhase.DRAFT, val shotId: String? = null,
    val runId: String? = null, val selectedVersionId: String? = null,
    versions: List<TaskVersion> = emptyList(), val history: LocalTaskHistory = LocalTaskHistory(),
    val approval: LocalSaveApproval? = null, receipts: List<LocalSaveReceipt> = emptyList(),
    claims: List<SaveBinding> = emptyList(), events: List<LocalTaskEvent> = emptyList()
) {
    val versions = frozenList(versions)
    val receipts = frozenList(receipts)
    val claims = frozenList(claims)
    val events = frozenList(events)
    val scope get() = TaskScope(ownerId, task.ref, generation, shotId, runId, selectedVersionId)
    init {
        require(validTaskId(ownerId) && task.policy.strictLocal && generation > 0)
        require((shotId == null) == (runId == null) && listOfNotNull(shotId, runId).all(::validTaskId))
        require(this.versions.map { it.versionId }.distinct().size == this.versions.size)
        val seen = mutableMapOf<String, TaskVersion>()
        for (v in this.versions) {
            require(v.revision <= task.revision)
            if (v.parentVersionId != null) {
                val parent = seen[v.parentVersionId]
                require(parent != null && parent.shotId == v.shotId && parent.revision == v.revision)
            }
            seen[v.versionId] = v
        }
        if (selectedVersionId != null) {
            val selected = seen[selectedVersionId]
            require(selected != null && selected.revision == task.revision && selected.shotId == shotId)
        }
        if (phase in setOf(TaskPhase.DRAFT, TaskPhase.READY)) require(shotId == null && selectedVersionId == null)
        if (phase == TaskPhase.PROCESSING) require(shotId != null)
        if (phase in setOf(TaskPhase.AWAITING_CONFIRM, TaskPhase.SAVED)) require(selectedVersionId != null)
        require(this.claims.all { it.ownerId == ownerId && it.ref.taskId == task.taskId && it.ref.revision <= task.revision &&
            seen[it.versionId]?.revision == it.ref.revision })
        require(this.claims.map { it.actionId }.distinct().size == this.claims.size)
        require(this.claims.map { it.approvalId }.distinct().size == this.claims.size)
        require(this.receipts.all { it.binding in this.claims && it.fileReadable &&
            (seen[it.binding.versionId]?.artifact == null || it.galleryUri != null) })
        require(this.receipts.map { it.binding }.distinct().size == this.receipts.size)
        require(this.receipts.map { it.receiptId }.distinct().size == this.receipts.size)
        if (approval != null) {
            require(phase == TaskPhase.AWAITING_CONFIRM && currentBinding(approval.binding))
            require((approval.binding in this.claims) == approval.claimed)
            if (!approval.claimed) require(this.claims.none { it.actionId == approval.binding.actionId || it.approvalId == approval.binding.approvalId })
            require(this.receipts.none { it.binding == approval.binding })
        }
        if (phase == TaskPhase.SAVED) require(this.receipts.any { currentBinding(it.binding) })
        require(this.events.map { it.eventId }.distinct().size == this.events.size)
        require(this.events.withIndex().all { (i, e) -> e.seq == i.toLong() + 1 && e.revision <= task.revision &&
            (i == 0 || e.revision >= this.events[i - 1].revision) &&
            (e.versionId == null || seen[e.versionId]?.revision == e.revision) })
    }
    fun matches(expected: TaskScope) = scope == expected
    fun currentBinding(binding: SaveBinding) = binding.ownerId == ownerId && binding.ref == task.ref && binding.versionId == selectedVersionId
    private fun next(
        task: PhotoTask = this.task, phase: TaskPhase = this.phase, shotId: String? = this.shotId,
        runId: String? = this.runId, selectedVersionId: String? = this.selectedVersionId,
        versions: List<TaskVersion> = this.versions, history: LocalTaskHistory = this.history,
        approval: LocalSaveApproval? = this.approval, receipts: List<LocalSaveReceipt> = this.receipts,
        claims: List<SaveBinding> = this.claims, events: List<LocalTaskEvent> = this.events
    ) = PhotoTaskRecord(ownerId, task, Math.addExact(generation, 1L), phase, shotId, runId,
        selectedVersionId, versions, history, approval, receipts, claims, events)
    private fun newEvent(type: String, version: String? = null) =
        events + LocalTaskEvent(newTaskId("event"), events.size.toLong() + 1, task.revision, type, version)

    fun confirm(expected: TaskScope): PhotoTaskRecord {
        require(matches(expected) && phase == TaskPhase.DRAFT)
        return next(phase = TaskPhase.READY, events = newEvent("revision_started"))
    }
    fun appendHistory(expected: TaskScope, text: String): PhotoTaskRecord {
        require(matches(expected) && phase != TaskPhase.CANCELLED && approval?.claimed != true)
        return next(history = history.append(text))
    }
    fun revise(expected: TaskScope, replacement: PhotoTask): PhotoTaskRecord =
        reviseInternal(expected,replacement,history)

    /** Task card and its private revision text are a single durable CAS, never two updates. */
    fun reviseWithHistory(expected: TaskScope,replacement: PhotoTask,rawLocalText: String): PhotoTaskRecord {
        require(phase in setOf(TaskPhase.DRAFT,TaskPhase.READY,TaskPhase.AWAITING_CONFIRM))
        return reviseInternal(expected,replacement,history.append(rawLocalText))
    }

    private fun reviseInternal(expected: TaskScope,replacement: PhotoTask,updatedHistory: LocalTaskHistory): PhotoTaskRecord {
        require(matches(expected) && approval?.claimed != true)
        require(replacement.taskId == task.taskId && replacement.revision.toLong() == task.revision.toLong() + 1 && replacement.policy.strictLocal)
        return next(task = replacement, phase = TaskPhase.DRAFT, shotId = null, runId = null, selectedVersionId = null,
            history = updatedHistory, approval = null)
    }

    fun startShot(expected: TaskScope, shot: String = newTaskId("shot"), run: String = newTaskId("run")): PhotoTaskRecord {
        require(matches(expected) && phase in setOf(TaskPhase.READY, TaskPhase.PROCESSING, TaskPhase.AWAITING_CONFIRM) && approval?.claimed != true)
        require(shot != shotId && run != runId && versions.none { it.shotId == shot || it.runId == run })
        return next(phase = TaskPhase.PROCESSING, shotId = shot, runId = run, selectedVersionId = null, approval = null)
    }
    fun startRun(expected: TaskScope, run: String = newTaskId("run")): PhotoTaskRecord {
        require(matches(expected) && phase in setOf(TaskPhase.PROCESSING, TaskPhase.AWAITING_CONFIRM) && approval?.claimed != true)
        require(run != runId && versions.none { it.runId == run })
        return next(phase = TaskPhase.PROCESSING, runId = run, approval = null)
    }
    fun acceptVersion(expected: TaskScope, version: String = newTaskId("version"), artifact: TaskImageArtifact? = null): PhotoTaskRecord {
        require(matches(expected) && phase == TaskPhase.PROCESSING)
        val candidate = TaskVersion(task.revision, requireNotNull(shotId), requireNotNull(runId), version, selectedVersionId, artifact)
        require(versions.none { it.versionId == version })
        return next(phase = TaskPhase.AWAITING_CONFIRM, selectedVersionId = version, versions = versions + candidate,
            approval = null, events = newEvent("preview_ready", version))
    }
    /** No candidate is created when the local processor cannot safely modify the selected image. */
    fun preserveSelected(expected: TaskScope): PhotoTaskRecord {
        require(matches(expected) && phase == TaskPhase.PROCESSING && selectedVersionId != null)
        return next(phase = TaskPhase.AWAITING_CONFIRM, events = newEvent("preview_ready", selectedVersionId))
    }
    /** Local processor failure does not discard a previously verified selected version. */
    fun failProcessing(expected: TaskScope): PhotoTaskRecord {
        require(matches(expected) && phase == TaskPhase.PROCESSING)
        return if (selectedVersionId == null)
            next(phase = TaskPhase.READY, shotId = null, runId = null, events = newEvent("failed"))
        else next(phase = TaskPhase.AWAITING_CONFIRM, events = newEvent("failed", selectedVersionId))
    }
    fun rollback(expected: TaskScope, target: String): PhotoTaskRecord {
        require(matches(expected) && phase == TaskPhase.AWAITING_CONFIRM && approval?.claimed != true)
        require(versions.any { it.versionId == target && it.revision == task.revision && it.shotId == shotId })
        return next(selectedVersionId = target, approval = null, events = newEvent("rollback", target))
    }
    fun cancel(expected: TaskScope): PhotoTaskRecord {
        require(matches(expected) && phase !in setOf(TaskPhase.SAVED, TaskPhase.CANCELLED) && approval?.claimed != true)
        return next(phase = TaskPhase.CANCELLED, approval = null, events = newEvent("cancelled", selectedVersionId))
    }
    /** Trusted UI only. Task JSON and model output cannot create an approval. */
    fun approveSave(expected: TaskScope, action: String, approvalId: String): PhotoTaskRecord {
        require(matches(expected) && phase == TaskPhase.AWAITING_CONFIRM && "save_gallery" in task.allowedTools)
        require(versions.singleOrNull { it.versionId == selectedVersionId }?.artifact != null)
        require(approval == null && claims.none { it.actionId == action || it.approvalId == approvalId })
        return next(approval = LocalSaveApproval(SaveBinding(ownerId, task.ref, requireNotNull(selectedVersionId), action, approvalId)),
            events = newEvent("waiting_confirmation", selectedVersionId))
    }
    /** Persist claim BEFORE saver invocation; a claimed action is never automatically replayed. */
    fun claimSave(expected: TaskScope, binding: SaveBinding): PhotoTaskRecord {
        require(matches(expected) && phase == TaskPhase.AWAITING_CONFIRM && "save_gallery" in task.allowedTools)
        val a = requireNotNull(approval)
        require(a.binding == binding && !a.claimed && currentBinding(binding))
        require(versions.singleOrNull { it.versionId == selectedVersionId }?.artifact != null)
        return next(approval = a.copy(claimed = true), claims = claims + binding)
    }
    /** Persist a known MediaStore target before bytes are ever written to it. */
    fun attachPendingGallery(expected: TaskScope, binding: SaveBinding, uri: String): PhotoTaskRecord {
        require(matches(expected) && phase == TaskPhase.AWAITING_CONFIRM && currentBinding(binding) && validLocalGalleryUri(uri))
        val a = requireNotNull(approval)
        require(a.claimed && a.binding == binding && a.pendingGalleryUri == null)
        return next(approval = a.copy(pendingGalleryUri = uri))
    }
    /** Only trusted executor readback can complete. Failure stays in review, requires new action/approval. */
    fun finishSave(expected: TaskScope, binding: SaveBinding, receipt: LocalSaveReceipt?): PhotoTaskRecord {
        require(matches(expected) && phase == TaskPhase.AWAITING_CONFIRM && approval?.claimed == true &&
            approval.binding == binding && currentBinding(binding))
        require(receipt == null || receipt.binding == binding)
        if (receipt?.fileReadable == true) {
            val selected = versions.single { it.versionId == selectedVersionId }
            val pendingUri = approval.pendingGalleryUri
            // Historical v1 receipts can be read, but cannot create new unverified success.
            require(selected.artifact != null && pendingUri != null && receipt.galleryUri == pendingUri)
        }
        if (receipt == null || !receipt.fileReadable)
            return next(approval = null, events = newEvent("failed", selectedVersionId))
        return next(phase = TaskPhase.SAVED, approval = null, receipts = receipts + receipt, events = newEvent("saved", selectedVersionId))
    }
    override fun toString() = "PhotoTaskRecord(revision=${task.revision}, phase=$phase, generation=$generation)"
}
