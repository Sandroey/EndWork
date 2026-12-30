package com.example.mpfor200.agent.orchestration

import com.example.mpfor200.agent.photography.AgentCameraContext
import com.example.mpfor200.agent.photography.AgentCameraPreferences
import com.example.mpfor200.agent.photography.AgentCameraProposal
import com.example.mpfor200.agent.photography.AgentCameraRecipePlanner
import com.example.mpfor200.agent.photography.RecipeClarification
import com.example.mpfor200.screens.ai.AgentRequestPreflight
import com.example.mpfor200.screens.ai.AgentRequestRoute
import com.example.mpfor200.screens.ai.CapturePreset
import com.example.mpfor200.screens.ai.appShortcutFor
import com.example.mpfor200.screens.ai.capturePresetFor
import java.util.Collections

internal enum class MainAgentSurface { ASSISTANT, OTHER }
internal enum class MainAgentSource { KNOWN_NONE, SELECTED, UNKNOWN }
internal enum class MainUserEvidenceRole { USER, ASSISTANT_OR_MODEL }

/** Trusted adapter projects actual bounded visible conversation observations into this transient
 * input. It supplies current opaque notice/conversation and the actual observed submitted
 * user-turn ordinal if known. Never accept server/model assertions about provenance.
 */
internal class MainUserEvidence(
    val conversation: Any, val page: Any, val notice: Any,
    val continuityBoundary: Any, val messageId: Long, val submittedOrdinal: Long?, val role: MainUserEvidenceRole, val text: String
) {
    override fun toString() = "MainUserEvidence(redacted)"
}
internal class MainExplicitQuote(val conversation: Any, val notice: Any, val messageId: Long) {
    override fun toString() = "MainExplicitQuote(redacted)"
}

/** One consecutive previously grounded camera request; stores typed preferences, not raw text. */
internal class MainCameraContinuity internal constructor(
    private val issuer: Any, internal val previous: MainAgentScope, internal val preferences: AgentCameraPreferences
) {
    internal fun currentFor(scope: MainAgentScope, expectedIssuer: Any): Boolean =
        issuer === expectedIssuer && scope.immediatelyFollows(previous)
    override fun toString() = "MainCameraContinuity(redacted)"
}

internal class MainIntentContext(
    val scope: MainAgentScope, val foreground: Boolean, val surface: MainAgentSurface,
    val source: MainAgentSource, val ordinaryChatMode: Boolean, val inventory: AgentToolInventory,
    recentEvidence: List<MainUserEvidence> = emptyList(),
    val quote: MainExplicitQuote? = null,
    val previousCamera: MainCameraContinuity? = null
) {
    // Keep bounded transient inputs even if composition accidentally provides a huge history.
    internal val evidenceOverflow = recentEvidence.size > 4
    internal val recentEvidence: List<MainUserEvidence> =
        Collections.unmodifiableList(recentEvidence.takeLast(4).toList())
    override fun toString() = "MainIntentContext(redacted)"
}

internal enum class MainIntentBlock { NOT_CURRENT, SOURCE_UNKNOWN, INVALID_INPUT, EVIDENCE_INVALID, QUOTE_NOT_CURRENT }
internal enum class MainCandidateAssessment { NONE, VALIDATED, REJECTED }
internal sealed interface MainIntentDecision {
    data class Blocked(val reason: MainIntentBlock) : MainIntentDecision
    data object PrivacyNotice : MainIntentDecision
    data object ExistingSelectedOrWorkbench : MainIntentDecision
    data class ExistingPreset(val preset: CapturePreset) : MainIntentDecision
    data object ExistingAppAction : MainIntentDecision
    data object OrdinaryQuestion : MainIntentDecision
    data class Clarify(val reason: RecipeClarification) : MainIntentDecision
    data object CameraWorkerUnavailable : MainIntentDecision
    class CameraSuggested(val proposal: MainCameraProposal, val continuation: MainCameraContinuity) : MainIntentDecision
}
internal class MainIntentResult(val decision: MainIntentDecision, val candidate: MainCandidateAssessment) {
    override fun toString() = "MainIntentResult(redacted)"
}

/** First real specialist planner: CAMERA_RECIPE only. It chooses an existing safe route or
 * calls the installed camera planner on current actual user input and grounded typed
 * context. No requests, UI navigation, storage, camera or authorization are performed here.
 * The actual unified UI keeps its existing direct-theme, exact legacy preset and Q routes.
 */
internal object MainAgentIntent {
    private val continuityIssuer = Any()
    private val quoteAccept = setOf("就这个","按这个拍","按这条拍","用这个风格","按这条来")

    // Complete device-evaluation questions are conversational, even during a
    // photography exchange. Do not match a generic "怎么样" suffix on a
    // compound request that actually asks to take a photo.
    private val deviceEvaluation = Regex(
        """(?:索尼黑卡|rx\s*-?\s*100|尼康|nikon)(?:\s*相机)?\s*(?:怎么样|如何|好不好|值得买吗|是什么)[?？。]*""",
        RegexOption.IGNORE_CASE
    )
    private fun deviceQuestion(text: String): Boolean = deviceEvaluation.matches(text.trim())

    private fun validText(text: String): Boolean {
        if (text.isBlank() || text.length > 8000 || '\u0000' in text) return false
        var i = 0
        while (i < text.length) {
            val c = text[i++]
            if (c.isHighSurrogate()) {
                if (i == text.length || !text[i++].isLowSurrogate()) return false
            } else if (c.isLowSurrogate()) return false
        }
        return true
    }

    private fun preflight(raw: String, selected: Boolean, ordinary: Boolean): AgentRequestRoute =
        AgentRequestPreflight.route(raw,selected,ordinary,
            exactPreset = { capturePresetFor(raw.trim()) },
            ordinaryShortcut = { appShortcutFor(raw.trim()) != null })

    /** Only actual user CAMERA preferences can seed a new proposal. Never derive from
     * assistant text, privacy requests, old generic preset, image edit or unsupported inputs. */
    private fun preferences(text: String): AgentCameraPreferences? {
        if (!validText(text) || deviceQuestion(text) || preflight(text,false,true) !is AgentRequestRoute.Legacy ||
            appShortcutFor(text.trim()) != null) return null
        val recipe = AgentCameraRecipePlanner.inferLocal(text,AgentCameraContext(true))
        return (recipe as? AgentCameraProposal.Proposed)?.recipe?.preferences
    }

    fun plan(raw: String, context: MainIntentContext, model: AgentModelToolCandidate? = null): MainIntentResult {
        fun result(decision: MainIntentDecision, assessment: MainCandidateAssessment =
            if (model == null) MainCandidateAssessment.NONE else MainCandidateAssessment.REJECTED) =
            MainIntentResult(decision,assessment)
        val scope = context.scope
        if (!scope.valid() || !context.foreground || context.surface != MainAgentSurface.ASSISTANT)
            return result(MainIntentDecision.Blocked(MainIntentBlock.NOT_CURRENT))
        if (!validText(raw)) return result(MainIntentDecision.Blocked(MainIntentBlock.INVALID_INPUT))
        // Unknown or selected sources cannot be reclassified into an ordinary camera request.
        // Privacy notice wins without sending any text or image. Q handles the remaining selected routes.
        val route = preflight(raw,context.source != MainAgentSource.KNOWN_NONE,context.ordinaryChatMode)
        if (route == AgentRequestRoute.PrivateNotice) return result(MainIntentDecision.PrivacyNotice)
        if (route == AgentRequestRoute.NotReady) return result(MainIntentDecision.Blocked(MainIntentBlock.INVALID_INPUT))
        if (context.source == MainAgentSource.UNKNOWN) return result(MainIntentDecision.Blocked(MainIntentBlock.SOURCE_UNKNOWN))
        if (context.source == MainAgentSource.SELECTED) return result(MainIntentDecision.ExistingSelectedOrWorkbench)
        if (route is AgentRequestRoute.LegacyPreset) return result(MainIntentDecision.ExistingPreset(route.preset))
        if (appShortcutFor(raw.trim()) != null) return result(MainIntentDecision.ExistingAppAction)
        if (!context.ordinaryChatMode) return result(MainIntentDecision.ExistingSelectedOrWorkbench)

        val evidence = context.recentEvidence
        if (context.evidenceOverflow || evidence.any { it.conversation !== scope.conversation ||
                it.notice !== scope.notice || it.messageId <= 0L || !validText(it.text) ||
                it.submittedOrdinal?.let { n -> n !in 1L until scope.requestOrdinal } == true } ||
            evidence.zipWithNext().any { (a,b) -> a.messageId >= b.messageId })
            return result(MainIntentDecision.Blocked(MainIntentBlock.EVIDENCE_INVALID))

        val quote = context.quote
        val quoted = if (quote == null) null else {
            if (quote.conversation !== scope.conversation || quote.notice !== scope.notice || quote.messageId <= 0L)
                return result(MainIntentDecision.Blocked(MainIntentBlock.QUOTE_NOT_CURRENT))
            evidence.singleOrNull { it.messageId == quote.messageId }
                ?: return result(MainIntentDecision.Blocked(MainIntentBlock.QUOTE_NOT_CURRENT))
        }
        // The current utterance decides speech intent; previous grounded camera
        // context or a validated hint cannot turn a pure equipment question into a proposal.
        if (deviceQuestion(raw)) return result(MainIntentDecision.OrdinaryQuestion)
        // Explicit user-referenced USER text may supply prior preferences; assistant/model quote
        // is a question/reference only, never promoted to a user camera instruction.
        val quotedPrefs = quoted?.takeIf { it.role == MainUserEvidenceRole.USER }?.let { preferences(it.text) }
        val previous = if (quoted != null) quotedPrefs else {
            context.previousCamera?.takeIf { it.currentFor(scope,continuityIssuer) }?.preferences
                ?: evidence.lastOrNull { it.role == MainUserEvidenceRole.USER }?.takeIf {
                    it.page === scope.page && it.continuityBoundary === scope.continuityBoundary &&
                        it.submittedOrdinal == scope.requestOrdinal - 1L
                }?.let { preferences(it.text) }
        }
        val explicitQuoteAcceptance = quoted != null && raw.trim().trimEnd('。','！','!') in quoteAccept
        if (explicitQuoteAcceptance && quotedPrefs == null)
            return result(MainIntentDecision.Clarify(RecipeClarification.CAPTURE_CONTEXT_MISSING))
        val actualText = if (explicitQuoteAcceptance) requireNotNull(quoted).text else raw
        val cameraContext = AgentCameraContext(true,if (explicitQuoteAcceptance) null else previous)
        val actual = AgentCameraRecipePlanner.inferLocal(actualText,cameraContext)
        when (actual) {
            AgentCameraProposal.NotApplicable -> return result(MainIntentDecision.OrdinaryQuestion)
            is AgentCameraProposal.Clarify -> return result(MainIntentDecision.Clarify(actual.reason))
            is AgentCameraProposal.Proposed -> {
                val proposal = AgentToolContract.cameraProposal(scope,context.inventory,actual.recipe)
                    ?: return result(MainIntentDecision.CameraWorkerUnavailable)
                // Model validation cannot change the actual local answer. Hint must match
                // the independent existing worker's exact grounded preferences.
                val assessment = if (model == null) MainCandidateAssessment.NONE else {
                    val hint = AgentToolContract.cameraHint(model,context.inventory)
                    if (hint != null && AgentCameraRecipePlanner.inferLocal(actualText,cameraContext,hint) is AgentCameraProposal.Proposed)
                        MainCandidateAssessment.VALIDATED else MainCandidateAssessment.REJECTED
                }
                return result(MainIntentDecision.CameraSuggested(proposal,
                    MainCameraContinuity(continuityIssuer,scope,actual.recipe.preferences)),assessment)
            }
        }
    }
}
