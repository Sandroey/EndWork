package com.example.mpfor200.agent.task

internal enum class TaskNetworkOperation {
    CHAT, REMOTE_ASR, GPS_REMOTE, PREVIEW, PLAN, FILTER_RECOMMEND, CAPTION, UPLOAD,
    REMOTE_EDIT, SUPER_RESOLUTION, AUDIT, HANDSHAKE, BACKGROUND_RETRY, PUBLISH, LOG_UPLOAD
}
internal sealed interface TaskGateDecision {
    data object Allowed : TaskGateDecision
    data class Denied(val reason: String) : TaskGateDecision
    data class Duplicate(val receipt: LocalSaveReceipt) : TaskGateDecision
}
/** M1 has no v1 remote adapter. This gate runs before any request or queueing. */
internal object PhotoTaskPolicy {
    fun network(record: PhotoTaskRecord, expected: TaskScope, operation: TaskNetworkOperation): TaskGateDecision {
        if (!record.matches(expected)) return TaskGateDecision.Denied("stale_scope")
        return when (operation) {
            TaskNetworkOperation.CHAT, TaskNetworkOperation.REMOTE_ASR, TaskNetworkOperation.GPS_REMOTE,
            TaskNetworkOperation.PREVIEW, TaskNetworkOperation.PLAN, TaskNetworkOperation.FILTER_RECOMMEND,
            TaskNetworkOperation.CAPTION, TaskNetworkOperation.UPLOAD, TaskNetworkOperation.REMOTE_EDIT,
            TaskNetworkOperation.SUPER_RESOLUTION, TaskNetworkOperation.AUDIT, TaskNetworkOperation.HANDSHAKE,
            TaskNetworkOperation.BACKGROUND_RETRY, TaskNetworkOperation.PUBLISH, TaskNetworkOperation.LOG_UPLOAD ->
                TaskGateDecision.Denied("network_denied")
        }
    }
    fun local(record: PhotoTaskRecord, expected: TaskScope, tool: String, args: Map<String, Any?> = emptyMap(),
        saveBinding: SaveBinding? = null, modelSuggested: Boolean = false): TaskGateDecision {
        if (!record.matches(expected)) return TaskGateDecision.Denied("stale_scope")
        if (!record.task.policy.strictLocal || tool !in PhotoTaskV1.localTools || tool !in record.task.allowedTools)
            return TaskGateDecision.Denied("tool_not_allowed")
        if (!validLocalArgs(tool, args)) return TaskGateDecision.Denied("invalid_args")
        if (tool == "save_gallery") {
            if (modelSuggested || saveBinding == null) return TaskGateDecision.Denied("save_confirmation_required")
            if (!record.currentBinding(saveBinding)) return TaskGateDecision.Denied("confirmation_mismatch")
            record.receipts.firstOrNull { it.binding.actionId == saveBinding.actionId }?.let {
                return if (it.binding == saveBinding) TaskGateDecision.Duplicate(it) else TaskGateDecision.Denied("action_conflict")
            }
            val approval = record.approval
            if (record.versions.singleOrNull { it.versionId == record.selectedVersionId }?.artifact == null)
                return TaskGateDecision.Denied("missing_artifact")
            if (record.phase != TaskPhase.AWAITING_CONFIRM || approval == null || approval.binding != saveBinding || approval.claimed)
                return TaskGateDecision.Denied("save_confirmation_required_or_claimed")
        } else if (record.phase !in setOf(TaskPhase.PROCESSING, TaskPhase.AWAITING_CONFIRM) || record.approval?.claimed == true) {
            return TaskGateDecision.Denied("not_executable")
        }
        return TaskGateDecision.Allowed
    }
    internal fun validLocalArgs(tool: String, args: Map<String, Any?>): Boolean {
        fun number(key: String, low: Double, high: Double): Boolean {
            if (!args.containsKey(key)) return true
            val n = args[key] as? Number ?: return false
            return n.toDouble().isFinite() && n.toDouble() in low..high
        }
        return when (tool) {
            "auto_exposure" -> args.keys.all { it == "target_luma" } && number("target_luma", 0.35, 0.55)
            "denoise" -> args.keys.all { it == "level" } &&
                (!args.containsKey("level") || (args["level"] as? Int)?.let { it in 1..3 } == true)
            "clahe" -> args.keys.all { it == "strength" } && number("strength", 0.0, 1.0)
            "sharpen" -> args.keys.all { it == "amount" } && number("amount", 0.3, 1.2)
            "apply_filter" -> args.keys.all { it in setOf("style", "strength") } &&
                (!args.containsKey("style") || args["style"] in setOf("original", "warm", "neutral", "film")) &&
                number("strength", 0.0, 1.0)
            else -> args.isEmpty()
        }
    }
}
/** The callback is the transport side-effect boundary; never invoked for M1. */
internal fun dispatchTaskNetwork(record: PhotoTaskRecord, expected: TaskScope,
    operation: TaskNetworkOperation, transport: () -> Unit): TaskGateDecision =
    PhotoTaskPolicy.network(record, expected, operation).also {
        if (it == TaskGateDecision.Allowed) transport()
    }
