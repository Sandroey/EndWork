package com.example.mpfor200.agent.task

import java.util.Collections
import java.util.UUID

internal fun validTaskId(value: String): Boolean =
    value.length in 1..128 && value.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '_' || it == '-' }
internal fun newTaskId(prefix: String): String = "${prefix}_${UUID.randomUUID()}"
internal fun <T> frozenList(values: List<T>): List<T> = Collections.unmodifiableList(ArrayList(values))

internal enum class NetworkPermission(val wire: String) { DENY("deny"), ALLOW("allow") }
internal enum class TaskDestination(val wire: String) { LOCAL("local"), COMMUNITY("community") }

internal data class TaskPolicy(val network: NetworkPermission, val generativeEdit: Boolean,
    val destination: TaskDestination, val publishApproved: Boolean) {
    init {
        require(network != NetworkPermission.DENY || (!generativeEdit && destination == TaskDestination.LOCAL))
        require(destination != TaskDestination.LOCAL || !publishApproved)
    }
    val strictLocal: Boolean get() = network == NetworkPermission.DENY && !generativeEdit &&
        destination == TaskDestination.LOCAL && !publishApproved
    companion object { fun local() = TaskPolicy(NetworkPermission.DENY, false, TaskDestination.LOCAL, false) }
}

internal data class TaskCapture(val preferredMode: String? = null, val manualOverride: Boolean? = null) {
    init { require(preferredMode == null || preferredMode in setOf("photo", "night", "portrait", "pro")) }
}
internal data class TaskObservation(val subjectMotion: String? = null, val confidence: Double? = null) {
    init {
        require(subjectMotion == null || subjectMotion in setOf("static", "moving", "unknown"))
        require(confidence == null || confidence.isFinite() && confidence in 0.0..1.0)
    }
}
internal object PhotoTaskV1 {
    val goals = setOf("portrait_at_night", "motion_trails_at_night", "static_low_light", "backlit_portrait", "general_photo")
    val priorities = setOf("face_sharpness", "preserve_warmth", "reduce_noise", "preserve_motion_trails", "protect_highlights", "preserve_colors")
    val protections = setOf("sign_text", "person_face", "static_background", "original_geometry")
    val localTools = setOf("analyze", "auto_exposure", "auto_white_balance", "denoise", "clahe", "sharpen", "apply_filter", "auto_filter_local", "save_gallery")
    val remoteTools = setOf("plan_remote", "recommend_filter_remote", "jimeng_polish", "caption_remote", "audit_remote", "upload", "publish")
    val tools = localTools + remoteTools
}

/** G01 v1 task shape, no raw input, location, credential or claimed owner. */
internal class PhotoTask(val taskId: String, val revision: Int, val goal: String,
    priorities: List<String>, protect: List<String>, val policy: TaskPolicy, allowedTools: List<String>,
    val capture: TaskCapture? = null, val observations: TaskObservation? = null) {
    val schemaVersion = 1
    val priorities = frozenList(priorities)
    val protect = frozenList(protect)
    val allowedTools = frozenList(allowedTools)
    init {
        require(validTaskId(taskId) && revision > 0 && goal in PhotoTaskV1.goals)
        require(this.priorities.size in 1..10 && this.priorities.distinct().size == this.priorities.size && this.priorities.all { it in PhotoTaskV1.priorities })
        require(this.protect.size <= 10 && this.protect.distinct().size == this.protect.size && this.protect.all { it in PhotoTaskV1.protections })
        require(this.allowedTools.size <= 32 && this.allowedTools.distinct().size == this.allowedTools.size && this.allowedTools.all { it in PhotoTaskV1.tools })
    }
    val ref get() = TaskRef(taskId, revision)
    override fun toString() = "PhotoTask(v1, revision=$revision)"
}

internal data class TaskRef(val taskId: String, val revision: Int) {
    init { require(validTaskId(taskId) && revision > 0) }
}
internal data class TaskScope(val ownerId: String, val ref: TaskRef, val generation: Long,
    val shotId: String?, val runId: String?, val versionId: String?)
internal enum class TaskPhase { DRAFT, READY, PROCESSING, AWAITING_CONFIRM, SAVED, CANCELLED }
internal data class TaskVersion(val revision: Int, val shotId: String, val runId: String, val versionId: String, val parentVersionId: String?, val artifact: TaskImageArtifact? = null) {
    init {
        require(revision > 0 && listOf(shotId, runId, versionId).all(::validTaskId))
        require(parentVersionId == null || validTaskId(parentVersionId) && parentVersionId != versionId)
        require(artifact == null || artifact.artifactId == versionId)
    }
}
internal data class SaveBinding(val ownerId: String, val ref: TaskRef, val versionId: String, val actionId: String, val approvalId: String) {
    init { require(listOf(ownerId,versionId,actionId,approvalId).all(::validTaskId)) }
}
internal fun validLocalGalleryUri(uri: String): Boolean = uri.length in 11..1024 && uri.startsWith("content://") && uri.none { it.isWhitespace() || it.isISOControl() }
internal data class LocalSaveApproval(val binding: SaveBinding, val claimed: Boolean = false, val pendingGalleryUri: String? = null) {
    init { require(pendingGalleryUri == null || claimed && validLocalGalleryUri(pendingGalleryUri)) }
}
internal data class LocalSaveReceipt(val binding: SaveBinding, val receiptId: String, val fileReadable: Boolean, val galleryUri: String? = null) {
    init { require(validTaskId(receiptId) && (galleryUri == null || validLocalGalleryUri(galleryUri))) }
}
/** Deliberately not the ordinary chat's session/history/summary. */
internal class LocalTaskHistory(entries: List<String> = emptyList()) {
    private val items = frozenList(entries)
    init { require(items.size <= 64 && items.all { it.isNotBlank() && it.length <= 2000 }) }
    fun forTaskDisplay(): List<String> = items
    fun append(text: String): LocalTaskHistory = LocalTaskHistory((items + text).takeLast(64))
    override fun toString() = "LocalTaskHistory(${items.size} private entries)"
}
internal data class LocalTaskEvent(val eventId: String, val seq: Long, val revision: Int, val type: String, val versionId: String? = null) {
    init {
        require(validTaskId(eventId) && seq in 1..9007199254740991L && revision > 0)
        require(type in setOf("revision_started","preview_ready","waiting_confirmation","rollback","saved","failed","cancelled"))
        require(versionId == null || validTaskId(versionId))
    }
}
