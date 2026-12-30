package com.example.mpfor200.agent.orchestration

import com.example.mpfor200.agent.photography.AgentCameraHint
import com.example.mpfor200.agent.photography.AgentCameraRecipe
import java.util.Collections

/** Stable typed inventory. Availability is supplied by actual local composition, never a model. */
internal enum class AgentToolId(val wireId: String) {
    CAMERA_RECIPE("camera.recipe"), CAMERA_OPEN("camera.open"),
    APP_THEME("app.theme"), APP_SETTINGS("app.settings"), DISCOVER_OPEN("discover.open"),
    DISCOVER_QUERY("discover.query"), IMAGE_LOCAL_EDITOR("image.local_editor"),
    SELECTED_TEXT("image.text_only"), CLOUD_REFINE("image.cloud_refine"),
    CAMERA_SAVE("camera.save"), PUBLISH_FORM("publish.form")
}
internal enum class AgentToolEffect {
    LOCAL_PROPOSAL, LOCAL_SETTING, USER_HANDOFF, PUBLIC_QUERY, PRIVATE_TEXT, PAID_IMAGE, LOCAL_SAVE, PUBLISH
}
internal enum class AgentInvocation {
    PROPOSAL_ONLY, CURRENT_LOCAL_ACTION, EXACT_USER_CLICK, SEPARATE_PUBLIC_QUERY_APPROVAL,
    EXISTING_Q_TEXT_CONFIRMATION, EXISTING_Q_IMAGE_CONFIRMATION, USER_SHUTTER_ONLY, EXPLICIT_PUBLISH_FORM
}
internal data class AgentToolSpec internal constructor(
    val id: AgentToolId, val version: Int, val effect: AgentToolEffect, val invocation: AgentInvocation
)

internal object AgentToolContract {
    private val specs = mapOf(
        AgentToolId.CAMERA_RECIPE to AgentToolSpec(AgentToolId.CAMERA_RECIPE,1,AgentToolEffect.LOCAL_PROPOSAL,AgentInvocation.PROPOSAL_ONLY),
        AgentToolId.CAMERA_OPEN to AgentToolSpec(AgentToolId.CAMERA_OPEN,1,AgentToolEffect.USER_HANDOFF,AgentInvocation.EXACT_USER_CLICK),
        AgentToolId.APP_THEME to AgentToolSpec(AgentToolId.APP_THEME,1,AgentToolEffect.LOCAL_SETTING,AgentInvocation.CURRENT_LOCAL_ACTION),
        AgentToolId.APP_SETTINGS to AgentToolSpec(AgentToolId.APP_SETTINGS,1,AgentToolEffect.USER_HANDOFF,AgentInvocation.EXACT_USER_CLICK),
        AgentToolId.DISCOVER_OPEN to AgentToolSpec(AgentToolId.DISCOVER_OPEN,1,AgentToolEffect.USER_HANDOFF,AgentInvocation.EXACT_USER_CLICK),
        AgentToolId.DISCOVER_QUERY to AgentToolSpec(AgentToolId.DISCOVER_QUERY,1,AgentToolEffect.PUBLIC_QUERY,AgentInvocation.SEPARATE_PUBLIC_QUERY_APPROVAL),
        AgentToolId.IMAGE_LOCAL_EDITOR to AgentToolSpec(AgentToolId.IMAGE_LOCAL_EDITOR,1,AgentToolEffect.USER_HANDOFF,AgentInvocation.EXACT_USER_CLICK),
        AgentToolId.SELECTED_TEXT to AgentToolSpec(AgentToolId.SELECTED_TEXT,1,AgentToolEffect.PRIVATE_TEXT,AgentInvocation.EXISTING_Q_TEXT_CONFIRMATION),
        AgentToolId.CLOUD_REFINE to AgentToolSpec(AgentToolId.CLOUD_REFINE,1,AgentToolEffect.PAID_IMAGE,AgentInvocation.EXISTING_Q_IMAGE_CONFIRMATION),
        AgentToolId.CAMERA_SAVE to AgentToolSpec(AgentToolId.CAMERA_SAVE,1,AgentToolEffect.LOCAL_SAVE,AgentInvocation.USER_SHUTTER_ONLY),
        AgentToolId.PUBLISH_FORM to AgentToolSpec(AgentToolId.PUBLISH_FORM,1,AgentToolEffect.PUBLISH,AgentInvocation.EXPLICIT_PUBLISH_FORM)
    )
    fun spec(id: AgentToolId): AgentToolSpec = specs.getValue(id)
    fun exactSpec(id: String, version: Int): AgentToolSpec? =
        specs.values.singleOrNull { it.id.wireId == id && it.version == version }

    /** Only the installed camera recipe worker can produce a camera card in this first vertical.
     * No general-purpose executor, model-issued approval, URL/Intent, camera or network invocation.
     */
    fun cameraProposal(scope: MainAgentScope, inventory: AgentToolInventory,
        recipe: AgentCameraRecipe): MainCameraProposal? {
        if (!scope.valid() || !inventory.has(AgentToolId.CAMERA_RECIPE)) return null
        return MainCameraProposal.mint(scope,inventory,recipe)
    }

    /** An optional model hint is strictly typed, not a tool invocation or authority. */
    fun cameraHint(candidate: AgentModelToolCandidate, inventory: AgentToolInventory): AgentCameraHint? {
        val exact = exactSpec(candidate.toolId,candidate.schemaVersion) ?: return null
        if (exact.id != AgentToolId.CAMERA_RECIPE || !inventory.has(exact.id)) return null
        return candidate.cameraHint?.takeIf { it.capture }
    }
}

/** Immutable, explicit installed inventory snapshot; unknown tools are never implicitly installed.
 * This is not an authentication or user-consent grant. Future actual callers must verify their
 * own current handler, page lease, account notice, source and explicit action before execution.
 */
internal class AgentToolInventory(installed: Set<AgentToolId> = emptySet()) {
    private val available: Set<AgentToolId> = Collections.unmodifiableSet(installed.toSet())
    fun has(id: AgentToolId): Boolean = id in available
    fun installedSpec(id: String, version: Int): AgentToolSpec? =
        AgentToolContract.exactSpec(id,version)?.takeIf { has(it.id) }
    override fun toString() = "AgentToolInventory(redacted)"
}

/** Identity labels only. The actual adapter owns the true live U0/lifecycle/notice check.
 * Ordinal is an actual submitted-user-turn count in this page, not a model-provided sequence.
 * Continuity boundary changes on real source/mode/reset/lifecycle; presentation fence changes
 * whenever the displayed action/input is replaced, preventing an old card from regaining validity.
 */
internal class MainAgentScope(
    val conversation: Any, val page: Any, val notice: Any,
    val continuityBoundary: Any, val presentationFence: Any,
    val requestOrdinal: Long, val requestIdentity: Any
) {
    fun valid(): Boolean = requestOrdinal in 1L until Long.MAX_VALUE
    fun sameRequest(other: MainAgentScope): Boolean = valid() && other.valid() &&
        conversation === other.conversation && page === other.page && notice === other.notice &&
        continuityBoundary === other.continuityBoundary && presentationFence === other.presentationFence &&
        requestOrdinal == other.requestOrdinal && requestIdentity === other.requestIdentity
    fun immediatelyFollows(previous: MainAgentScope): Boolean = valid() && previous.valid() &&
        conversation === previous.conversation && page === previous.page && notice === previous.notice &&
        continuityBoundary === previous.continuityBoundary && requestIdentity !== previous.requestIdentity && requestOrdinal == previous.requestOrdinal + 1L
    override fun toString() = "MainAgentScope(redacted)"
}

internal class AgentModelToolCandidate(
    val schemaVersion: Int, val toolId: String, val cameraHint: AgentCameraHint?
) {
    override fun toString() = "AgentModelToolCandidate(redacted)"
}

/** Frozen proposal only. Handoff is unavailable until that exact actual handler is installed.
 * No API here claims, opens, applies, shoots, saves, approves or sends an action. */
internal class MainCameraProposal private constructor(
    val scope: MainAgentScope, private val inventory: AgentToolInventory, val recipe: AgentCameraRecipe
) {
    val handoffAvailable: Boolean get() = inventory.has(AgentToolId.CAMERA_OPEN)
    fun matchesCurrent(current: MainIntentContext): Boolean =
        scope.sameRequest(current.scope) && inventory === current.inventory &&
            current.inventory.has(AgentToolId.CAMERA_RECIPE) && current.foreground &&
            current.surface == MainAgentSurface.ASSISTANT && current.source == MainAgentSource.KNOWN_NONE &&
            current.ordinaryChatMode
    fun canOfferHandoff(current: MainIntentContext): Boolean =
        matchesCurrent(current) && handoffAvailable
    override fun toString() = "MainCameraProposal(redacted)"
    companion object {
        internal fun mint(scope: MainAgentScope, inventory: AgentToolInventory, recipe: AgentCameraRecipe) =
            MainCameraProposal(scope,inventory,recipe)
    }
}
