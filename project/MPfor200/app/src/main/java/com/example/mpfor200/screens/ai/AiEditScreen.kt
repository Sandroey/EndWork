package com.example.mpfor200.screens.ai

import android.animation.ValueAnimator
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalFocusManager
import com.example.mpfor200.ui.effects.AgentNavigationRim
import android.app.Activity
import com.example.mpfor200.agent.session.*
import com.example.mpfor200.agent.orchestration.*
import com.example.mpfor200.agent.photography.AgentCameraLaunchRegistry
import com.example.mpfor200.agent.photography.AgentCameraLaunchTicket
import com.example.mpfor200.agent.photography.RecipeClarification
import com.example.mpfor200.ui.effects.AgentActionVisualRun
import com.example.mpfor200.ui.effects.AgentActionVisualBoundary
import com.example.mpfor200.ui.effects.AgentActionVisualOverlay
import com.example.mpfor200.ui.effects.AgentActionTimelineSteps
import com.example.mpfor200.ui.effects.AuthCelebrationHost
import com.example.mpfor200.ui.effects.LocalAuthCelebrationLauncher
import com.example.mpfor200.ui.effects.EditorSuccessCelebrations
import com.example.mpfor200.ui.effects.SuccessCelebrationTicket
import com.example.mpfor200.ui.effects.SuccessCelebrationPulse
import com.example.mpfor200.ui.effects.SuccessCelebrationOverlay
import com.example.mpfor200.agent.consent.ConsentAuthUiNotice
import com.example.mpfor200.screens.editor.EditorExportProof
import com.example.mpfor200.screens.editor.EditorExportVerification
import com.example.mpfor200.ui.effects.AgentStagedVisualTicket
import com.example.mpfor200.ui.effects.AgentVisualTarget
import com.example.mpfor200.ui.effects.AgentVisualStep
import com.example.mpfor200.ui.effects.AgentVisualStepOutcome
import com.example.mpfor200.ui.effects.agentVisualAnchor
import com.example.mpfor200.ui.effects.rememberAgentStagedVisualHost
import android.content.Context
import android.os.SystemClock
import android.view.accessibility.AccessibilityManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Publish
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import com.example.mpfor200.ui.glass.AmbientStyle
import com.example.mpfor200.ui.glass.DynamicAmbientBackground
import com.example.mpfor200.ui.glass.LiquidGlassSurface
import com.example.mpfor200.ui.haptics.AppHaptics
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.catalog.components.LiquidBottomTab
import com.kyant.backdrop.catalog.components.LiquidBottomTabs
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.CancellationException
import com.example.mpfor200.screens.FeedPostDetailActivity
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mpfor200.ui.effects.MosaicImage
import coil.compose.AsyncImage
import com.example.mpfor200.ui.effects.GazeHost
import com.example.mpfor200.ui.effects.Ghost
import com.example.mpfor200.ui.effects.ThinkingOrb
import com.example.mpfor200.GalleryActivity
import com.example.mpfor200.LoginActivity
import com.example.mpfor200.MyFavoritesActivity
import com.example.mpfor200.MyPhotosActivity
import com.example.mpfor200.SettingsActivity
import com.example.mpfor200.UserInfoActivity
import com.example.mpfor200.screens.CameraActivity
import com.example.mpfor200.screens.CreatePostActivity
import com.example.mpfor200.screens.FeedSearchActivity
import com.example.mpfor200.screens.editor.PhotoEditorActivity
import com.example.mpfor200.screens.gallery.PhotoPickerActivity
import com.example.mpfor200.agent.appintent.LocalThemeSettingsPort
import com.example.mpfor200.agent.appintent.GuidedThemeTarget
import com.example.mpfor200.agent.appintent.GuidedThemeTargetFence
import com.example.mpfor200.agent.appintent.SetThemeAction
import com.example.mpfor200.agent.appintent.ThemeActionExecutor
import com.example.mpfor200.agent.appintent.ThemeCapabilityEvidence
import com.example.mpfor200.agent.appintent.ThemeDecision
import com.example.mpfor200.agent.appintent.ThemeDomain
import com.example.mpfor200.agent.appintent.ThemeExecutionFence
import com.example.mpfor200.agent.appintent.ThemeExecutionResult
import com.example.mpfor200.agent.appintent.ThemeExplanation
import com.example.mpfor200.agent.appintent.ThemeForegroundEpoch
import com.example.mpfor200.agent.appintent.ThemeIntentContext
import com.example.mpfor200.agent.appintent.ThemeIntentPlanner
import com.example.mpfor200.agent.appintent.ThemeIssue
import com.example.mpfor200.agent.appintent.ThemeMode
import com.example.mpfor200.agent.appintent.ThemePageScope
import com.example.mpfor200.agent.appintent.ThemePortReadback
import com.example.mpfor200.agent.consent.ConsentAuthInvalidationLease
import com.example.mpfor200.ui.theme.ThemeRuntime
import com.example.mpfor200.agent.consent.AgentPageAdmission
import com.example.mpfor200.agent.consent.AgentPageAdmissionLease
import com.example.mpfor200.agent.consent.AgentPageNotice
import com.example.mpfor200.agent.consent.AgentPagePickerTicket
import com.example.mpfor200.agent.consent.AgentPagePickerRoute
import com.example.mpfor200.agent.consent.AgentPagePickerAdmission
import com.example.mpfor200.agent.consent.ConsentImageSourceSyntax
import com.example.mpfor200.agent.consent.ConsentJpegPreparationResult
import com.example.mpfor200.agent.consent.RemoteConsentPayload
import com.example.mpfor200.agent.consent.RemoteConsentPhase
import com.example.mpfor200.server.AgentPlan
import com.example.mpfor200.server.AiChatAction
import com.example.mpfor200.server.AiChatRequest
import com.example.mpfor200.server.ApiClient
import com.example.mpfor200.tools.SettingsManager
import com.example.mpfor200.tools.UserManager
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.FontSize
import com.example.mpfor200.ui.theme.Motion
import com.example.mpfor200.ui.theme.PhotoOverlayText
import com.example.mpfor200.ui.theme.StatusBadgeTone
import com.example.mpfor200.ui.theme.Radius
import com.example.mpfor200.ui.theme.Space
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.cos
import kotlin.math.min
import kotlin.reflect.KProperty
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import retrofit2.HttpException

/**
 * AI 修图页（Material 3 / Gemini 风格）。
 *
 * 和之前那个纯文字聊天框的区别：这里唯一的任务是"拿一张图，用一句话改它"。
 * 链路复用已经验证过的后端 `/api/ai/agent/edit`：
 *   · 模型先把话拆成 grade / erase / add / recolor / reject 五类计划；
 *   · 调色走本地 LUT（快、确定），改内容走 Seedream 图生图；
 *   · 要求改画风（卡通、插画……）会被拒绝，返回 422 + code=reject；
 *   · 生成结果漂移过大也会被丢弃，返回 422 + code=drift。
 *
 * 每次成功后把 output_url 变成下一次的输入，所以能"一句话一句话地接着改"。
 */
private data class AiTurn(
    val instruction: String,
    val reply: String,
    val action: String,
    val outputUrl: String,
    val plan: AgentPlan?,
    val provider: String,
    val durationMs: Int,
    val notes: List<String>,
    /** 被红线拒绝（改画风） */
    val rejected: Boolean,
    /** 网络/服务端异常 */
    val failed: Boolean
)

private val ACTION_LABELS = mapOf(
    "grade" to "即梦影调",
    "enhance" to "即梦精修",
    "erase" to "即梦消除",
    "add" to "即梦添加",
    "recolor" to "即梦换色",
    "reject" to "审核不通过",
    "error" to "出错了"
)

/** 空状态和输入区上方的建议，点了直接填进输入框 */
private val START_SUGGESTIONS = listOf(
    "把这张调成胶片色",
    "去掉画面里的路人",
    "换成青橙色调",
    "在天空里加一只鸟"
)

private val CONTINUE_SUGGESTIONS = listOf(
    "再冷一点",
    "更通透一些",
    "把屋顶换成蓝色",
    "恢复原图"
)

@Composable
internal fun AiEditScreen(
    ownerActivity: Activity,
    initialUri: Uri? = null,
    exitGate: ConsentUiExitGate? = null,
    onBack: (origin: Offset?, startRadius: Float) -> Unit
) = GazeHost {
    // The real Activity/root stays the same across a successful guest identity
    // transition. The visual host never restores the old Assistant/Q authority.
    AuthCelebrationHost(ownerActivity=ownerActivity) {
        AiWorkspace(ownerActivity, initialUri, exitGate, onBack)
    }
}

/** Page-owned transient data only; never placed in the legacy session stores. */
private class ActualMainTool(
    val surface: MainAgentRuntimeBridge.ForegroundSurface,
    val token: AgentConversationToken,
    val kind: AgentTimelineKind,
    val observation: AgentToolObservation
)
private class ActualMainOrdinary(
    val surface: MainAgentRuntimeBridge.ForegroundSurface,
    val token: AgentConversationToken,
    val observation: AgentOrdinaryTurnObservation
)
/** A selected plain message from this exact actual page. No persisted draft, tool
 * capability, selected source, or remote authority is carried by the quotation. */
private class ActualQuoteDraft(
    val surface: MainAgentRuntimeBridge.ForegroundSurface,val token: AgentConversationToken,
    val selection: AgentQuoteSelection,val lease: AgentPageAdmissionLease,
    val notice: Any,val continuity: Any
) {
    override fun toString() = "ActualQuoteDraft(redacted)"
}
/** Page-local waiting text: the session owns its visible row, not execution permission. */
private class ActualQueuedOrdinary(
    val surface: MainAgentRuntimeBridge.ForegroundSurface, val token: AgentConversationToken,
    val observation: AgentQueuedOrdinaryObservation, val text: String,
    val lease: AgentPageAdmissionLease, val notice: Any, val continuity: Any, val ordinal: Long
) {
    override fun toString() = "ActualQueuedOrdinary(redacted)"
}
/** A source-only staged presentation. It has no camera/auth/paid capability. */
private class ActualSourceVisualStage(
    val tool: ActualMainTool, val ticket: AgentStagedVisualTicket
)
/** Only this live page can consume an offer. Tab changes never authorize execution. */
private class LiveWorkOffer(val tool: ActualMainTool, val plan: AgentWorkPlan, val launch: () -> Unit) {
    val confirmation = WorkConfirmation(tool.token,tool.observation.entryId,tool.kind)
}
private class LiveCameraCard(
    val proposal: MainCameraProposal, val context: MainIntentContext,
    val tool: ActualMainTool, val lease: AgentPageAdmissionLease
)
private class WorkbenchChoice(val fence: ConsentUiFence, val raw: String) {
    override fun toString() = "WorkbenchChoice(redacted)"
}

private class WorkbenchPreview(
    val ticket: ConsentUiOperationTicket, val card: ConsentPendingCard, val raw: String,
    val bitmap: Bitmap, val byteCount: Int, val displayIdentity: Any = Any()
) {
    override fun toString() = "WorkbenchPreview(redacted)"
}

private class WorkbenchPickResult(
    val route: ConsentFreshSelectionRoute, val nonce: String?, val uri: Uri?, val resultOk: Boolean,
    val editorCelebrationNonce: String? = null
) {
    override fun toString() = "WorkbenchPickResult(redacted)"
}

/** Local display-only editor decoration. The original U0/Q callback remains the
 * sole selection admission; neither ticket can authorize a new file, upload or save. */
private class EditorCelebrationLaunch(
    val ticket: SuccessCelebrationTicket, val picker: AgentPagePickerTicket,
    val notice: ConsentAuthUiNotice
) {
    override fun toString() = "EditorCelebrationLaunch(redacted)"
}
private class EditorCelebrationDisplay(
    val launch: EditorCelebrationLaunch, val uri: Uri, val selection: ConsentUiSelection,
    val lease: AgentPageAdmissionLease, val fence: ConsentUiFence, val expected: EditorExportProof
) {
    override fun toString() = "EditorCelebrationDisplay(redacted)"
}
/** Page-local actual layout proof, never transferred to a receipt registry. */
private class EditorCelebrationMount(
    val display: EditorCelebrationDisplay, val coordinates: LayoutCoordinates
)
private const val EDITOR_PREVIEW_ITEM_KEY = "agent_workbench_editor_source"

// Never make lifecycle cancellation synchronously close a transport on the UI thread.
private val workbenchCleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(2))
private fun cancelWorkbenchJob(job: Job?) {
    if (job != null) workbenchCleanupScope.launch { job.cancel() }
}
private fun AiMode.consentMode() = if (this == AiMode.Task) ConsentPageMode.EDIT else ConsentPageMode.CHAT
private fun observedWorkbenchAuth(): ConsentUiAuthMark {
    val actual = UserManager.consentAuthNoticeNow()
    return ConsentUiAuthMark(actual,actual.sequence,actual.available,actual.terminal)
}

@Composable
private fun AiWorkspace(
    ownerActivity: Activity,
    initialUri: Uri?,
    exitGate: ConsentUiExitGate?,
    onBack: (Offset?, Float) -> Unit
) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val authCelebrationLauncher = LocalAuthCelebrationLauncher.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    // Page-local presentation state only; the existing DotChatTurn/disk schema is unchanged.
    var conversationScroll by remember { mutableStateOf(AiConversationScrollState()) }
    var streamingSlot by remember { mutableStateOf<Int?>(null) }
    var replyPresentation by remember { mutableStateOf<ChatPresentationState?>(null) }
    var presentedFinalTurn by remember { mutableStateOf<DotChatTurn?>(null) }
    fun clearReplyPresentation() {
        replyPresentation = null
        presentedFinalTurn = null
    }
    fun pacedMotionAllowed(): Boolean = runCatching {
        ValueAnimator.areAnimatorsEnabled() &&
            ctx.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled != true
    }.getOrDefault(false)
    var automaticScrollTicket by remember { mutableStateOf<AiConversationScrollTicket?>(null) }
    fun newScrollHistory(armFollow: Boolean) {
        conversationScroll = AiConversationScrollPolicy.newHistory(conversationScroll, armFollow)
        clearReplyPresentation()
        streamingSlot = null
    }
    val guide = remember { GuideSession() }
    val focusManager = LocalFocusManager.current
    var workOpen by remember { mutableStateOf(false) }
    var workOffer by remember { mutableStateOf<LiveWorkOffer?>(null) }
    val themeWorkspaceId = remember { "theme_page_" + UUID.randomUUID() }
    val themeExecutor = remember(themeWorkspaceId) { ThemeActionExecutor(themeWorkspaceId) }
    val themePlanner = remember { ThemeIntentPlanner() }
    val themeForegroundEpoch = remember { ThemeForegroundEpoch() }
    // This local tool's feedback never enters either ordinary history or Q's workbench.
    var latestThemeFeedback by remember { mutableStateOf<LocalThemeFeedback?>(null) }
    var sessionGeneration by remember { mutableLongStateOf(0L) }
    // The epoch is bumped synchronously by managed session writes, not a delayed effect.
    fun markSessionWrite() { sessionGeneration = nextAiResetGeneration(sessionGeneration) }

    /** 任务模式：本地选中的图（还没上传时用来预览） */
    var pickedUri by rememberResetTrackedState<Uri?>(null, ::markSessionWrite)
    /** 原图上传后的服务端地址 */
    var uploadedUrl by rememberResetTrackedState("", ::markSessionWrite)
    /** 当前可编辑的图：通常是上一张的结果 */
    var currentUrl by rememberResetTrackedState("", ::markSessionWrite)
    var turns by rememberResetTrackedState(listOf<AiTurn>(), ::markSessionWrite)
    // 只有刚生成的结果强制播放一次。恢复旧对话和滚回历史图片沿用普通加载策略。
    var freshResult by remember { mutableStateOf<AiTurn?>(null) }

    /** 聊天模式（Dot 单窗连续对话 + 自动压缩上下文） */
    var chatTurns by rememberResetTrackedState(listOf<DotChatTurn>(), ::markSessionWrite)
    var streamingTurn by remember { mutableStateOf<DotChatTurn?>(null) }

    var input by rememberResetTrackedState("", ::markSessionWrite)
    var mode by rememberResetTrackedState(if (initialUri != null) AiMode.Task else AiMode.Chat, ::markSessionWrite)
    var busy by remember { mutableStateOf(false) }
    var actionBusy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var needLogin by remember { mutableStateOf(!UserManager.isLoggedIn) }
    var sessionReady by remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val pageOwner = remember { Any() }
    val stagedVisualHost = rememberAgentStagedVisualHost(pageOwner)
    var sourceStage by remember { mutableStateOf<ActualSourceVisualStage?>(null) }
    var sourceStageJob by remember { mutableStateOf<Job?>(null) }
    val admission = remember(pageOwner) { AgentPageAdmission(pageOwner) }
    val boundary = ConsentWorkspaceUiBoundary
    val detachedScope = remember { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) }
    var consentState by remember {
        mutableStateOf(boundary.initial(pageOwner,null,observedWorkbenchAuth(),mode.consentMode(),
            resumed = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)))
    }
    val publishedConsent = remember { AtomicReference(consentState) }
    val foreground = remember { AtomicBoolean(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    var qController by remember { mutableStateOf<ConsentPageController?>(null) }
    var qEligible by remember { mutableStateOf(false) }
    var selectedLocalUri by remember { mutableStateOf<Uri?>(null) }
    var sourceCandidate by remember { mutableStateOf<ConsentLocalImageCandidate?>(null) }
    var workChoice by remember { mutableStateOf<WorkbenchChoice?>(null) }
    var workPreview by remember { mutableStateOf<WorkbenchPreview?>(null) }
    var workMessage by remember { mutableStateOf("") }
    var workJob by remember { mutableStateOf<Job?>(null) }
    var workJobOwner by remember { mutableStateOf<Any?>(null) }
    var expectedLaunch by remember { mutableStateOf<Any?>(null) }
    var expectedPagePicker by remember { mutableStateOf<AgentPagePickerTicket?>(null) }
    var editorCelebrationLaunch by remember { mutableStateOf<EditorCelebrationLaunch?>(null) }
    var editorCelebrationDisplay by remember { mutableStateOf<EditorCelebrationDisplay?>(null) }
    val publishedEditorDisplay = remember { AtomicReference<EditorCelebrationDisplay?>(null) }
    var editorVerifiedProof by remember { mutableStateOf<EditorExportProof?>(null) }
    var editorDecoded by remember { mutableStateOf<EditorCelebrationDisplay?>(null) }
    var editorMounted by remember { mutableStateOf<EditorCelebrationMount?>(null) }
    var editorVerificationJob by remember { mutableStateOf<Job?>(null) }
    var editorCelebrationPulse by remember { mutableStateOf<SuccessCelebrationPulse?>(null) }
    var legacyEditorAfterPick by remember { mutableStateOf<ConsentUiLocalLaunchTicket?>(null) }
    var earlyPick by remember { mutableStateOf<WorkbenchPickResult?>(null) }
    var legacyJob by remember { mutableStateOf<Job?>(null) }
    var legacyRun by remember { mutableStateOf<Any?>(null) }
    val publishedLegacyRun = remember { AtomicReference<Any?>(null) }
    var mainSurface by remember { mutableStateOf<MainAgentRuntimeBridge.ForegroundSurface?>(null) }
    var mainToken by remember { mutableStateOf<AgentConversationToken?>(null) }
    var mainSnapshot by remember { mutableStateOf<AgentConversationSnapshot?>(null) }
    // Keep only plain local replies, scoped to one conversation. Typing a new
    // prompt invalidates the action without deleting its answer from the chat.
    val localAnswers = remember(mainToken) { mutableStateMapOf<Long,String>() }
    var mainNotice by remember { mutableStateOf<ConsentUiAuthMark?>(null) }
    var visualRun by remember { mutableStateOf<AgentActionVisualRun?>(null) }
    var ordinaryObservation by remember { mutableStateOf<ActualMainOrdinary?>(null) }
    var waitingOrdinary by remember { mutableStateOf<List<ActualQueuedOrdinary>>(emptyList()) }
    var quoteDraft by remember { mutableStateOf<ActualQuoteDraft?>(null) }
    var liveOrdinary by remember { mutableStateOf<ActualMainOrdinary?>(null) }
    var preparedLocalTool by remember { mutableStateOf<ActualMainTool?>(null) }
    var preparedLocalTurn by remember { mutableStateOf<DotChatTurn?>(null) }
    var qTool by remember { mutableStateOf<ActualMainTool?>(null) }
    var qToolTicket by remember { mutableStateOf<ConsentUiOperationTicket?>(null) }
    var qStarted by remember { mutableStateOf(false) }
    var cameraCard by remember { mutableStateOf<LiveCameraCard?>(null) }
    var previousCamera by remember { mutableStateOf<MainCameraContinuity?>(null) }
    var continuityBoundary by remember { mutableStateOf(Any()) }
    var presentationFence by remember { mutableStateOf(Any()) }
    var requestOrdinal by remember { mutableLongStateOf(0L) }
    var pendingCamera by remember { mutableStateOf<AgentCameraLaunchTicket?>(null) }
    val cameraInventory = remember { AgentToolInventory(setOf(AgentToolId.CAMERA_RECIPE,AgentToolId.CAMERA_OPEN)) }
    var pauseUncertainty by remember { mutableStateOf(false) }
    var resetRequestedFor by remember { mutableStateOf<AiResetToken?>(null) }

    fun publishConsent(next: ConsentWorkspaceUiState) {
        if (next !== consentState) latestThemeFeedback = null
        publishedConsent.set(next)
        consentState = next
    }
    fun actualResumed(): Boolean = foreground.get() &&
        lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && !consentState.closed && guide.visit == null

    fun observedPageNotice(): AgentPageNotice? = try {
        val mark = observedWorkbenchAuth()
        if (mark.valid) AgentPageNotice(mark.reference,mark.sequence,mark.terminal) else null
    } catch (_: Exception) { null }
    fun capturePageLease(): AgentPageAdmissionLease? =
        if (actualResumed()) admission.acquire(pageOwner,observedPageNotice()) else null
    fun pageLeaseCurrent(lease: AgentPageAdmissionLease?): Boolean =
        lease != null && !lease.isRevoked() && admission.verify(lease,pageOwner,observedPageNotice())
    fun cancelPendingCamera() {
        val old = pendingCamera
        pendingCamera = null
        if (old != null) AgentCameraLaunchRegistry.process.cancel(old)
    }
    fun cancelStagedSource() {
        val old = sourceStage ?: return
        val job = sourceStageJob
        // Clear our exact pending reference before cancelling or signaling another observer.
        sourceStage = null
        sourceStageJob = null
        stagedVisualHost.cancel(old.ticket)
        job?.cancel()
        old.tool.surface.recordToolEvent(old.tool.token,old.tool.observation,
            AgentTimelineEvent.CANCELLED_BEFORE_ATTEMPT)
    }
    fun invalidateCards(resetContinuity: Boolean, retainDeparture: Boolean = false) {
        cancelStagedSource()
        workOffer = null
        if (resetContinuity) workOpen = false
        if (!retainDeparture) cancelPendingCamera()
        cameraCard = null
        preparedLocalTool = null
        preparedLocalTurn = null
        presentationFence = Any()
        if (resetContinuity) { previousCamera = null; continuityBoundary = Any(); quoteDraft = null }
    }
    fun dropLiveHistory() {
        workOffer = null
        visualRun = null
        liveOrdinary = null
        preparedLocalTurn = null
        preparedLocalTool = null
        chatTurns = emptyList()
        clearReplyPresentation()
    }
    fun cancelWaitingOrdinary() {
        val old = waitingOrdinary
        waitingOrdinary = emptyList()
        old.firstOrNull()?.let { it.surface.cancelWaitingOrdinary(it.token) }
    }
    fun refreshMain() {
        val actual = observedWorkbenchAuth()
        if (mainNotice?.same(actual) != true) {
            quoteDraft = null
            cancelStagedSource()
            stagedVisualHost.clear(pageOwner)
            cancelWaitingOrdinary()
            mainNotice = actual
            mainSnapshot = null
            mainToken = null
            mainSurface = null
            dropLiveHistory()
        }
        val surface = if (actualResumed()) AndroidMainAgentRuntime.foregroundSurface(ownerActivity) else null
        val token = surface?.conversationToken()
        if (surface == null || token == null) {
            quoteDraft = null
            cancelStagedSource()
            stagedVisualHost.clear(pageOwner)
            cancelWaitingOrdinary()
            // If the Activity did not pause but actually lost exclusive runtime
            // foreground (e.g. multi-resumed), revoke this route rather than
            // trying to continue an admitted cloud/recipe operation off-owner.
            if (mainSurface!=null && actualResumed()) {
                invalidateCards(true)
                val old=legacyJob
                publishedLegacyRun.set(null)
                legacyRun=null; legacyJob=null; ordinaryObservation=null
                streamingTurn=null; streamingSlot=null; busy=false; status=""
                cancelWorkbenchJob(old)
                admission.leaveRoute(pageOwner)
                foreground.set(false)
                if(consentState.active?.stage is ConsentUiOperationStage.Executing) pauseUncertainty=true
                val next=boundary.pause(consentState,pageOwner,qController,null)
                publishConsent(next)
                qController?.setRemoteEligible(false); qController?.reset(); qEligible=false
                cancelWorkbenchJob(workJob)
                workJob=null; workJobOwner=null; workChoice=null; workPreview=null
                qTool=null; qToolTicket=null; qStarted=false
                input=""; pickedUri=null; uploadedUrl=""; currentUrl=""; turns=emptyList()
                selectedLocalUri=null; sourceCandidate=null; freshResult=null
                dropLiveHistory()
            }
            mainSurface = null
            visualRun = null
            return
        }
        val snapshot = surface.conversationSnapshot(token) ?: return
        if (!actual.same(observedWorkbenchAuth())) return
        if (mainToken !== token) {
            cancelStagedSource()
            stagedVisualHost.clear(pageOwner)
            cancelWaitingOrdinary()
            newScrollHistory(armFollow = true)
            dropLiveHistory()
            invalidateCards(true)
        } else if (mainSurface !== surface && mainSurface != null) {
            cancelStagedSource()
            stagedVisualHost.clear(pageOwner)
            cancelWaitingOrdinary()
            dropLiveHistory()
            invalidateCards(true)
        }
        mainSurface = surface
        mainToken = token
        mainSnapshot = snapshot
        quoteDraft?.let { selected ->
            if (selected.surface !== surface || selected.token !== token ||
                selected.notice !== actual.reference || selected.continuity !== continuityBoundary ||
                !MainAgentPresentation.quoteCurrent(snapshot,selected.selection)) quoteDraft = null
        }
        // Terminal failure/leave may have already settled waiting rows; no history replay.
        waitingOrdinary = waitingOrdinary.filter { it.surface === surface && it.token === token &&
            AgentConversationUiProjection.isWaiting(snapshot,it.observation.entryId) }
        sessionReady = true
    }
    fun currentMain(): Pair<MainAgentRuntimeBridge.ForegroundSurface,AgentConversationToken>? {
        if (!actualResumed() || consentState.auth?.same(observedWorkbenchAuth()) != true ||
            capturePageLease() == null) return null
        val surface = AndroidMainAgentRuntime.foregroundSurface(ownerActivity) ?: return null
        val token = surface.conversationToken() ?: return null
        if (mainSurface !== surface || mainToken !== token) refreshMain()
        return if (mainSurface === surface && mainToken === token) surface to token else null
    }
    fun beginTool(kind: AgentTimelineKind, visibleUser: String? = null): ActualMainTool? {
        val (surface,token) = currentMain() ?: return null
        val obs = if (visibleUser != null) surface.observeNoImageToolAccepted(token,kind,visibleUser)
            else surface.observeProtectedToolAccepted(token,kind)
        if (obs == null) return null
        refreshMain()
        return ActualMainTool(surface,token,kind,obs)
    }
    fun recordTool(tool: ActualMainTool, event: AgentTimelineEvent): Boolean {
        val ok = tool.surface.recordToolEvent(tool.token,tool.observation,event)
        if (ok && event.stage == AgentTimelineStage.ATTEMPT_STARTED)
            visualRun = AgentActionVisualRun.tool(tool.surface,tool.token,tool.kind,tool.observation)
        else if (event.stage != AgentTimelineStage.ATTEMPT_STARTED &&
            visualRun?.observationRef===tool.observation) visualRun = null
        refreshMain()
        return ok
    }
    /** The renderer only acknowledges an actual visible frame. The real executor
     * remains here and independently rechecks its exact current scope immediately
     * before invoking the already-installed handler. No hardware/transport grant
     * is minted while waiting for presentation.
     */
    fun stageLocalSource(tool: ActualMainTool, step: AgentVisualStep,
        stillCurrent: () -> Boolean, invoke: (() -> Boolean) -> AgentVisualStepOutcome) {
        if (sourceStage != null) return
        fun ownsPreparation(): Boolean {
            if (!stillCurrent()) return false
            val current = currentMain() ?: return false
            return current.first === tool.surface && current.second === tool.token &&
                tool.surface.activeLocalToolEntry(tool.token,tool.observation)?.stage ==
                    AgentTimelineStage.PREPARED
        }
        if (!stillCurrent() || !tool.surface.beginLocalActionPreparation(tool.token,tool.observation)) {
            recordTool(tool,AgentTimelineEvent.CANCELLED_BEFORE_ATTEMPT)
            return
        }
        refreshMain()
        if (!ownsPreparation()) {
            recordTool(tool,AgentTimelineEvent.CANCELLED_BEFORE_ATTEMPT)
            return
        }
        val ticket = stagedVisualHost.begin(pageOwner,tool.observation,
            AgentVisualTarget.COMMAND_CARD,step)
        if (ticket == null) {
            recordTool(tool,AgentTimelineEvent.CANCELLED_BEFORE_ATTEMPT)
            return
        }
        if (!ownsPreparation() || sourceStage != null) {
            stagedVisualHost.cancel(ticket)
            recordTool(tool,AgentTimelineEvent.CANCELLED_BEFORE_ATTEMPT)
            return
        }
        val staged = ActualSourceVisualStage(tool,ticket)
        sourceStage = staged
        val job = scope.launch(start = CoroutineStart.LAZY) {
            var finished = false
            try {
                val visible = stagedVisualHost.awaitVisible(ticket,!pacedMotionAllowed()) {
                    sourceStage === staged && ownsPreparation()
                }
                if (!visible || sourceStage !== staged || !ownsPreparation()) return@launch
                if (!stagedVisualHost.invoked(ticket) || sourceStage !== staged ||
                    !ownsPreparation() || sourceStage !== staged ||
                    !stagedVisualHost.isInvokedCurrent(ticket)) return@launch
                // Display validity is independent of the actual action authority.
                val visualCurrent = { stagedVisualHost.isInvokedCurrent(ticket) }
                // From this point the existing local handler executes synchronously.
                // Its own deliberate departure must NOT cancel this coroutine between
                // C0 authorization, leaving the old page, and actual dispatch.
                sourceStage = null
                sourceStageJob = null
                val outcome = try { invoke(visualCurrent) } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    val current = tool.surface.activeLocalToolEntry(tool.token,tool.observation)
                    if (current?.stage == AgentTimelineStage.PREPARED)
                        recordTool(tool,AgentTimelineEvent.CANCELLED_BEFORE_ATTEMPT)
                    else if (current?.stage == AgentTimelineStage.ATTEMPT_STARTED)
                        recordTool(tool,AgentTimelineEvent.LOCAL_OUTCOME_UNKNOWN)
                    AgentVisualStepOutcome.UNKNOWN
                }
                stagedVisualHost.complete(ticket,outcome)
                finished = true
            } finally {
                if (!finished) stagedVisualHost.cancel(ticket)
                if (sourceStage === staged) {
                    sourceStage = null
                    sourceStageJob = null
                    stagedVisualHost.cancel(ticket)
                    if (workOffer?.tool === tool) workOffer = null
                    recordTool(tool,AgentTimelineEvent.CANCELLED_BEFORE_ATTEMPT)
                }
            }
        }
        sourceStageJob = job
        job.start()
    }

    fun finishQTool(ticket: ConsentUiOperationTicket, outcome: ConsentUiFinished?) {
        val tool = qTool?.takeIf { qToolTicket === ticket } ?: return
        if (outcome == null) return
        val event = when (outcome.kind) {
            ConsentUiFinishKind.NOT_SENT -> if (!outcome.mayHaveDispatched && !outcome.uploadAccepted)
                AgentTimelineEvent.Q_NOT_SENT else AgentTimelineEvent.Q_UNKNOWN_POSSIBLE_SEND
            ConsentUiFinishKind.EDITED -> AgentTimelineEvent.Q_IMAGE_RESULT_REPORTED
            ConsentUiFinishKind.TEXT -> AgentTimelineEvent.Q_TEXT_RETURNED
            ConsentUiFinishKind.SERVER_REJECTED -> AgentTimelineEvent.Q_FAILED
            ConsentUiFinishKind.UNKNOWN -> if (outcome.uploadAccepted && tool.kind == AgentTimelineKind.CLOUD_REFINE)
                AgentTimelineEvent.Q_UPLOAD_ACCEPTED_EDIT_UNKNOWN else AgentTimelineEvent.Q_UNKNOWN_POSSIBLE_SEND
            ConsentUiFinishKind.IGNORED -> AgentTimelineEvent.Q_UNKNOWN_POSSIBLE_SEND
        }
        recordTool(tool,event)
        if(qTool===tool && qToolTicket===ticket) { qTool=null; qToolTicket=null; qStarted=false }
    }
    fun ConsentFreshSelectionRoute.admissionRoute() = when (this) {
        ConsentFreshSelectionRoute.PICKER -> AgentPagePickerRoute.PICKER
        ConsentFreshSelectionRoute.EDITOR -> AgentPagePickerRoute.EDITOR
    }

    fun cancelWork() {
        val old = workJob
        workJobOwner = null
        workJob = null
        cancelWorkbenchJob(old)
    }
    fun cancelLegacy() {
        cancelStagedSource()
        stagedVisualHost.clear(pageOwner)
        cancelWaitingOrdinary()
        ordinaryObservation?.let { it.surface.cancelOrdinaryObservation(it.token,it.observation) }
        ordinaryObservation = null
        visualRun = null
        liveOrdinary = null
        chatTurns = emptyList()
        val old = legacyJob
        legacyRun = null
        publishedLegacyRun.set(null)
        legacyJob = null
        clearReplyPresentation()
        streamingTurn = null
        streamingSlot = null
        busy = false
        status = ""
        if (guide.visit == null) guide.stop()
        cancelWorkbenchJob(old)
    }
    fun clearEditorCelebration() {
        val launched = editorCelebrationLaunch
        val displaying = editorCelebrationDisplay
        val oldJob = editorVerificationJob
        // Synchronously revoke local display state first. Optional readback never
        // outlives the actual selection authority or blocks its ordinary preview.
        editorCelebrationLaunch = null
        editorCelebrationDisplay = null
        publishedEditorDisplay.set(null)
        editorVerifiedProof = null
        editorDecoded = null
        editorMounted = null
        editorVerificationJob = null
        editorCelebrationPulse = null
        oldJob?.cancel()
        launched?.let { runCatching { EditorSuccessCelebrations.returns.cancel(it.ticket,pageOwner) } }
        displaying?.let { runCatching { EditorSuccessCelebrations.returns.cancel(it.launch.ticket,pageOwner) } }
    }
    fun clearConsentPresentation(clearSelection: Boolean = true) {
        clearEditorCelebration()
        qTool?.let { old -> recordTool(old,if(qStarted) AgentTimelineEvent.Q_UNKNOWN_POSSIBLE_SEND
            else AgentTimelineEvent.CANCELLED_BEFORE_ATTEMPT) }
        qTool=null; qToolTicket=null; qStarted=false
        clearReplyPresentation()
        cancelWork()
        workChoice = null
        workPreview = null // never recycle a bitmap still retained by the previous rendered frame
        expectedPagePicker?.let { admission.cancelPicker(pageOwner,observedPageNotice(),it) }
        expectedPagePicker = null
        expectedLaunch = null
        legacyEditorAfterPick = null
        earlyPick = null
        workMessage = ""
        if (clearSelection) {
            selectedLocalUri = null
            sourceCandidate = null
        }
    }
    fun revokeQ(reset: Boolean = true) {
        qController?.setRemoteEligible(false)
        if (reset) qController?.reset()
        qEligible = false
    }
    fun syncNotice(): Boolean {
        val mark = observedWorkbenchAuth()
        val actual = if (mark.valid) AgentPageNotice(mark.reference,mark.sequence,mark.terminal) else null
        val admittedNotice = admission.observeNotice(pageOwner,actual)
        val next = boundary.observeAuth(consentState,pageOwner,mark)
        if (next === consentState) return admittedNotice && !consentState.closed
        // Synchronous presentation fence first. A current old run cannot write into a replacement.
        guide.cancelThemeTarget()
        themeForegroundEpoch.invalidate()
        latestThemeFeedback = null
        publishConsent(next)
        invalidateCards(true)
        mainSnapshot = null; mainToken = null; mainSurface = null; mainNotice = null
        qTool = null; qToolTicket = null; qStarted = false
        pauseUncertainty = false
        val old = qController
        qController = null
        qEligible = false
        old?.close()
        clearConsentPresentation()
        cancelLegacy()
        resetRequestedFor = null
        pickedUri = null
        uploadedUrl = ""
        currentUrl = ""
        turns = emptyList()
        freshResult = null
        newScrollHistory(armFollow = false)
        chatTurns = emptyList()
        input = ""
        needLogin = !UserManager.isLoggedIn
        // The event that noticed the transition never resumes an old user action.
        return false
    }
    fun ensureQ(): ConsentPageController? {
        if (!syncNotice() || !actualResumed() || capturePageLease() == null ||
            consentState.auth?.available != true || consentState.localLaunch != null || consentState.launch != null)
            return null
        val existing = qController
        if (existing != null && consentState.controller === existing) {
            if (!qEligible) { existing.setRemoteEligible(true); qEligible = true }
            return existing
        }
        val created = ApiClient.openConsentSession(admission,pageOwner) ?: return null
        val next = boundary.attachController(consentState,boundary.fence(consentState),created)
        if (next.controller !== created || next.closed) { created.close(); return null }
        publishConsent(next)
        qController = created
        created.changeMode(mode.consentMode())
        created.setRemoteEligible(true)
        qEligible = true
        return created
    }
    fun clearSelectedWorkbench() {
        cancelWaitingOrdinary()
        invalidateCards(true)
        pauseUncertainty = false
        publishConsent(boundary.clearSelectionOrReset(consentState,boundary.fence(consentState)))
        revokeQ()
        clearConsentPresentation()
        pickedUri = null
        uploadedUrl = ""
        currentUrl = ""
        turns = emptyList()
        freshResult = null
        resetRequestedFor = null
    }
    fun writeWorkbenchPrompt(raw: String) {
        if (!syncNotice() || !actualResumed()) return
        invalidateCards(false)
        // Typing the next ordinary no-photo draft does not invalidate an already-running ordinary reply.
        if (legacyRun != null && selectedLocalUri == null && consentState.selection === ConsentUiSelection.None) { input = raw; resetRequestedFor = null; return }
        publishConsent(boundary.promptWritten(consentState,boundary.fence(consentState)))
        qController?.changePrompt(raw)
        clearConsentPresentation(clearSelection = false)
        input = raw
        resetRequestedFor = null
    }
    fun writeWorkbenchMode(value: AiMode) {
        if (!syncNotice() || !actualResumed()) return
        cancelWaitingOrdinary()
        invalidateCards(true)
        publishConsent(boundary.modeWritten(consentState,boundary.fence(consentState),value.consentMode()))
        qController?.changeMode(value.consentMode())
        clearConsentPresentation(clearSelection = false)
        resetRequestedFor = null
        mode = value
        guide.stop()
    }
    fun currentImages(): ConsentUiImagePresence = if (!sessionReady)
        ConsentUiImagePresence(null,null,null,null,null)
    else ConsentUiImagePresence(pickedUri != null,currentUrl.isNotBlank(),uploadedUrl.isNotBlank(),
        consentState.selection !== ConsentUiSelection.None || selectedLocalUri != null || turns.isNotEmpty(),
        consentState.launch != null || consentState.localLaunch != null || expectedLaunch != null || workJob != null)
    fun noSelectedImage(): Boolean = currentImages().definitelyNone
    fun quoteDraftCurrent(draft: ActualQuoteDraft,requireSource: Boolean = true): Boolean {
        if (quoteDraft !== draft || !actualResumed() || !sessionReady || mode != AiMode.Chat ||
            !UserManager.isLoggedIn || !noSelectedImage() ||
            consentState.selection !== ConsentUiSelection.None || consentState.active != null ||
            workChoice != null || workJob != null || expectedLaunch != null ||
            mainSurface !== draft.surface || mainToken !== draft.token ||
            AndroidMainAgentRuntime.foregroundSurface(ownerActivity) !== draft.surface ||
            draft.surface.conversationToken() !== draft.token ||
            observedPageNotice()?.reference !== draft.notice || draft.continuity !== continuityBoundary ||
            !pageLeaseCurrent(draft.lease)) return false
        return !requireSource || draft.surface.conversationSnapshot(draft.token)?.let {
            MainAgentPresentation.quoteCurrent(it,draft.selection)
        } == true
    }
    fun sameInputOwner(expected: ConsentUiFence): Boolean = boundary.sameInputOwner(consentState,expected)
    fun startWork(block: suspend (Any) -> Unit) {
        cancelWork()
        val owner = Any()
        workJobOwner = owner
        val job = detachedScope.launch(start = CoroutineStart.LAZY) {
            try { block(owner) }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) {
                if (workJobOwner === owner && syncNotice()) {
                    val possiblySent = consentState.active?.stage is ConsentUiOperationStage.Executing
                    publishConsent(boundary.clearSelectionOrReset(consentState,boundary.fence(consentState)))
                    revokeQ()
                    clearConsentPresentation()
                    workMessage = if (possiblySent) "联网操作中断，若已发送可能仍产生费用；不会自动重试。"
                        else "本次准备中断，未自动发送，请重新确认。"
                }
            } finally {
                if (workJobOwner === owner) { workJobOwner = null; workJob = null }
            }
        }
        workJob = job
        job.start()
    }
    fun workCurrent(owner: Any, ticket: ConsentUiOperationTicket, raw: String): Boolean =
        workJobOwner === owner && syncNotice() && actualResumed() &&
            boundary.currentOperation(consentState,ticket,raw)
    fun currentOnWorker(ticket: ConsentUiOperationTicket, raw: String): Boolean =
        foreground.get() && publishedConsent.get().let { state ->
            state.auth?.same(observedWorkbenchAuth()) == true &&
                boundary.currentOperation(state,ticket,raw)
        }
    fun privateWorkbenchFrame(): Boolean = selectedLocalUri != null || workPreview != null || workChoice != null ||
        ((pickedUri != null || uploadedUrl.isNotBlank() || currentUrl.isNotBlank() || turns.isNotEmpty()) && input.isNotBlank()) ||
        consentState.selection !== ConsentUiSelection.None || consentState.active != null ||
        consentState.finished != null
    fun closeWorkbenchPage(): Boolean {
        val risk = privateWorkbenchFrame()
        guide.stop()
        themeForegroundEpoch.invalidate()
        latestThemeFeedback = null
        invalidateCards(true)
        visualRun = null
        admission.close(pageOwner)
        foreground.set(false)
        publishConsent(boundary.exit(consentState,pageOwner))
        pauseUncertainty = false
        val old = qController
        qController = null
        qEligible = false
        old?.close()
        clearConsentPresentation()
        cancelLegacy()
        cancelWorkbenchJob(detachedScope.coroutineContext[Job])
        return risk
    }
    DisposableEffect(exitGate,pageOwner) {
        exitGate?.claim(pageOwner,::closeWorkbenchPage)
        onDispose {
            exitGate?.release(pageOwner)
            closeWorkbenchPage()
        }
    }
    SideEffect { if (privateWorkbenchFrame()) exitGate?.notePrivateFrame(pageOwner) }
    LaunchedEffect(pageOwner) { UserManager.consentAuthNotices.collect { syncNotice(); refreshMain() } }

    fun currentResetToken() = AiResetToken(mode, sessionGeneration)

    val hasImage = currentImages().anyImage || consentState.selection !== ConsentUiSelection.None
    val workBusy = workJob != null || consentState.active?.stage.let {
        it === ConsentUiOperationStage.Proposing || it is ConsentUiOperationStage.Preparing ||
            it is ConsentUiOperationStage.Approved || it is ConsentUiOperationStage.Executing
    }
    fun canResetMode(): Boolean = sessionReady && actualResumed() && !busy && !workBusy && !actionBusy &&
        (hasImage || consentState.active != null || workChoice != null ||
            if (mode == AiMode.Chat) mainSnapshot?.entries?.isNotEmpty() == true
            else turns.isNotEmpty())
    val canReset = canResetMode()
    // Only an actually current local callback supplies this model. No legacy/server URL is rendered.
    val displayModel = selectedLocalUri?.toString()

    val density = LocalDensity.current
    var topHeight by remember { mutableStateOf(0.dp) }
    var dockHeight by remember { mutableStateOf(0.dp) }
    val dragging by listState.interactionSource.collectIsDraggedAsState()
    fun ordinaryChatSurface(): Boolean = guide.visit == null && noSelectedImage() &&
        workChoice == null && consentState.active == null && consentState.finished == null &&
        mode == AiMode.Chat

    // This is a UI-only fence: a terminal reply can keep a short visual tail after
    // its real run finishes, but may never change its actual stored text or actions.
    fun presentationCurrent(presentation: ChatPresentationState): Boolean {
        val mark = consentState.auth ?: return false
        val ticket = presentation.ticket
        if (!ordinaryChatSurface() || !actualResumed() || !mark.same(observedWorkbenchAuth()) ||
            ticket.page !== pageOwner || ticket.notice !== mark.reference ||
            ticket.noticeSequence != mark.sequence || ticket.historyEpoch != conversationScroll.historyEpoch) return false
        return if (presentation.terminal) {
            val final = presentedFinalTurn ?: return false
            chatTurns.getOrNull(ticket.slot) === final && ticket.slot == chatTurns.lastIndex &&
                final.reply == presentation.raw
        } else legacyRun === ticket.run && streamingSlot == ticket.slot &&
            streamingTurn?.reply == presentation.raw
    }

    fun actualConversationTail(): Boolean {
        val layout = listState.layoutInfo
        val tail = layout.visibleItemsInfo.firstOrNull { it.key == AiConversationKeys.TAIL }
        return AiConversationScrollPolicy.genuineTail(listState.canScrollForward,
            layout.viewportStartOffset, layout.viewportEndOffset, tail?.offset, tail?.size)
    }
    val tailAtEnd by remember(listState) { derivedStateOf { actualConversationTail() } }
    val layoutCount by remember(listState) { derivedStateOf { listState.layoutInfo.totalItemsCount } }
    val unownedScrolling by remember(listState) {
        derivedStateOf { listState.isScrollInProgress && automaticScrollTicket == null }
    }
    val conversationNestedScroll = remember(listState) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (ordinaryChatSurface() && source == NestedScrollSource.UserInput && available.y != 0f) {
                    cancelStagedSource()
                    conversationScroll = AiConversationScrollPolicy.manualInput(
                        conversationScroll, towardTail = available.y < 0f)
                }
                // No consumed pixels or changes to the user's normal drag/fling mechanics.
                return Offset.Zero
            }
        }
    }
    LaunchedEffect(listState) {
        snapshotFlow {
            AiConversationScrollMotion(ordinaryChatSurface(), dragging, listState.isScrollInProgress,
                automaticScrollTicket != null, actualConversationTail())
        }.collect { motion ->
            conversationScroll = if (motion.ordinaryChat)
                AiConversationScrollPolicy.observeMotion(conversationScroll,
                    motion.dragging, motion.scrolling, motion.ownAutomaticScroll, motion.genuineTail)
            else AiConversationScrollPolicy.leaveSurface(conversationScroll)
        }
    }


    // 入口初始化：恢复聊天单窗上下文与任务模式会话；外部带图进来直接进入任务模式
    // Actual process session is the only history source. Legacy ownerless bytes
    // are neither automatically imported/written nor erased by this page.
    LaunchedEffect(ownerActivity,initialUri) {
        if (syncNotice() && initialUri != null) {
            mode = AiMode.Task
            publishConsent(boundary.modeWritten(consentState,boundary.fence(consentState),mode.consentMode()))
            pickedUri = initialUri
            publishConsent(boundary.setHistoricalSelection(consentState,boundary.fence(consentState),ConsentUiHistoricalMarker()))
        }
        refreshMain()
        AndroidMainAgentRuntime.changes?.collect { syncNotice(); refreshMain() }
    }

    fun resetCurrentMode() {
        if (!syncNotice() || !actualResumed()) return
        cancelWaitingOrdinary()
        if (mode == AiMode.Chat) {
            val (surface,token) = currentMain() ?: return
            if (surface.newConversation(token) == null) return
            refreshMain()
        }
        clearSelectedWorkbench()
        guide.stop()
        freshResult = null
        input = ""
        status = ""
        if (mode == AiMode.Chat) {
            newScrollHistory(armFollow = true)
            chatTurns = emptyList()
            toast(ctx, "已开启新的摄影对话")
        } else {
            pickedUri = null
            uploadedUrl = ""
            currentUrl = ""
            turns = emptyList()
            toast(ctx, "已重置当前修图任务")
        }
    }

    fun validReturnedLocal(route: ConsentFreshSelectionRoute, str: String?): Uri? {
        if (str.isNullOrBlank()) return null
        val uri = Uri.parse(str)
        val valid = when (route) {
            ConsentFreshSelectionRoute.PICKER -> ConsentImageSourceSyntax.isMediaItem(uri.toString())
            ConsentFreshSelectionRoute.EDITOR ->
                ConsentImageSourceSyntax.exactEditorPath(uri.toString(),ctx.cacheDir.absolutePath) != null
        }
        return uri.takeIf { valid }
    }

    fun cancelPendingSelection(expected: Any?) {
        if (expected == null || expectedLaunch !== expected || !syncNotice()) return
        clearEditorCelebration()
        val pageTicket = expectedPagePicker
        when (val pending = expectedLaunch) {
            is ConsentUiLaunchTicket -> {
                qController?.cancelFreshSelection(pending.qHandle,pending.route)
                publishConsent(boundary.cancelSelection(consentState,pending))
                qEligible = false
            }
            is ConsentUiLocalLaunchTicket -> publishConsent(boundary.cancelLocalSelection(consentState,pending))
        }
        if (pageTicket != null) admission.cancelPicker(pageOwner,observedPageNotice(),pageTicket)
        expectedPagePicker = null
        expectedLaunch = null
        legacyEditorAfterPick = null
        earlyPick = null
        cancelWork()
        workMessage = "已取消本次选图。"
    }

    fun editorPreviewVisible(): Boolean {
        val layout = listState.layoutInfo
        return layout.visibleItemsInfo.any { it.key == EDITOR_PREVIEW_ITEM_KEY &&
            it.offset + it.size > layout.viewportStartOffset && it.offset < layout.viewportEndOffset }
    }
    fun editorMountCurrent(expected: EditorCelebrationDisplay): Boolean {
        val coordinates = editorMounted?.takeIf { it.display === expected }?.coordinates ?: return false
        if (!coordinates.isAttached || !editorPreviewVisible()) return false
        val bounds = runCatching { coordinates.boundsInWindow() }.getOrNull() ?: return false
        return coordinates.isAttached && bounds.width.isFinite() && bounds.height.isFinite() &&
            bounds.width > 0f && bounds.height > 0f
    }
    fun editorDisplayCurrent(expected: EditorCelebrationDisplay): Boolean =
        editorCelebrationDisplay === expected && publishedEditorDisplay.get() === expected &&
            actualResumed() && view.isAttachedToWindow && view.isShown &&
            view.windowVisibility == android.view.View.VISIBLE &&
            UserManager.consentAuthNoticeNow() === expected.launch.notice &&
            consentState.selection === expected.selection && selectedLocalUri == expected.uri &&
            boundary.current(consentState,expected.fence) && pageLeaseCurrent(expected.lease)

    fun maybeClaimEditorCelebration(expected: EditorCelebrationDisplay) {
        if (!syncNotice() || !editorDisplayCurrent(expected) ||
            editorDecoded !== expected || !editorMountCurrent(expected)) return
        val proof = editorVerifiedProof?.takeIf { it == expected.expected } ?: return
        val pulse = runCatching {
            EditorSuccessCelebrations.returns.claimMounted(expected.launch.ticket,pageOwner,
                expected.launch.notice,proof,foreground=true,mounted=true)
        }.getOrNull()
        // The claim is single-use even when an intervening identity/lifecycle wake
        // makes the actual owner no longer suitable for drawing the decoration.
        val stillMounted = editorDisplayCurrent(expected) && editorDecoded === expected &&
            editorMountCurrent(expected)
        if (editorCelebrationDisplay !== expected) return
        editorCelebrationDisplay = null
        publishedEditorDisplay.compareAndSet(expected,null)
        editorVerifiedProof = null
        editorDecoded = null
        editorMounted = null
        editorVerificationJob = null
        if (pulse != null && stillMounted) editorCelebrationPulse = pulse
        else runCatching { EditorSuccessCelebrations.returns.cancel(expected.launch.ticket,pageOwner) }
    }
    fun adoptEditorCelebration(result: WorkbenchPickResult, picker: AgentPagePickerTicket,
        uri: Uri, selection: ConsentUiSelection, acceptedLease: AgentPageAdmissionLease) {
        val launch = editorCelebrationLaunch ?: return
        if (result.route != ConsentFreshSelectionRoute.EDITOR || launch.picker !== picker) return
        editorCelebrationLaunch = null
        if (!syncNotice() || !actualResumed() ||
            UserManager.consentAuthNoticeNow() !== launch.notice ||
            result.nonce != picker.nonce || !pageLeaseCurrent(acceptedLease) ||
            selectedLocalUri != uri || consentState.selection !== selection ||
            (selection !is ConsentUiSelection.LocalPreviewOnly && selection !is ConsentUiSelection.Fresh)) {
            runCatching { EditorSuccessCelebrations.returns.cancel(launch.ticket,pageOwner) }
            return
        }
        // The existing result and U0 selection have already been accepted. This
        // independent exact receipt cannot promote a picker or authorize a source.
        val proof = runCatching {
            EditorSuccessCelebrations.returns.acceptReturned(launch.ticket,pageOwner,
                launch.notice,result.nonce,result.editorCelebrationNonce,result.resultOk,
                selectionAccepted=true,returnedUri=uri.toString())
        }.getOrNull() ?: run {
            runCatching { EditorSuccessCelebrations.returns.cancel(launch.ticket,pageOwner) }
            return
        }
        val display = EditorCelebrationDisplay(launch,uri,selection,acceptedLease,
            boundary.fence(consentState),proof)
        editorCelebrationDisplay = display
        publishedEditorDisplay.set(display)
        editorVerifiedProof = null
        editorDecoded = null
        editorMounted = null
        val verify = scope.launch(start=CoroutineStart.LAZY) {
            try {
                val actual = withContext(Dispatchers.IO) {
                    // Local readback only of the exact already-admitted editor output,
                    // never the previous image, cloud result or broader file library.
                    EditorExportVerification.inspect(ctx.cacheDir,uri.toString(),stillCurrent={
                        publishedEditorDisplay.get() === display && foreground.get() &&
                            !acceptedLease.isRevoked() && UserManager.consentAuthNoticeNow() === launch.notice &&
                            publishedConsent.get().let { state ->
                                state.selection === selection && boundary.current(state,display.fence)
                            }
                    },expectedWidth=proof.width,expectedHeight=proof.height)
                }
                currentCoroutineContext().ensureActive()
                if (!syncNotice() || !editorDisplayCurrent(display)) {
                    if (editorCelebrationDisplay === display) clearEditorCelebration()
                    return@launch
                }
                if (actual != proof) {
                    clearEditorCelebration()
                    return@launch
                }
                editorVerifiedProof = actual
                maybeClaimEditorCelebration(display)
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) {
                if (editorCelebrationDisplay === display) clearEditorCelebration()
            } finally {
                if (editorCelebrationDisplay === display) editorVerificationJob = null
            }
        }
        editorVerificationJob = verify
        verify.start()
    }

    fun handleWorkbenchPick(result: WorkbenchPickResult) {
        if (!syncNotice()) return
        val pending = expectedLaunch ?: return
        val pageTicket = expectedPagePicker ?: return
        if (result.nonce != pageTicket.nonce || result.route.admissionRoute() != pageTicket.route ||
            !admission.verifyPicker(pageTicket,pageOwner,observedPageNotice())) return
        val decision = when (pending) {
            is ConsentUiLaunchTicket -> boundary.selectionCallback(consentState,pending,pending.qHandle,
                result.route,result.nonce,actualResumed())
            is ConsentUiLocalLaunchTicket -> boundary.localSelectionCallback(consentState,pending,
                result.route,result.nonce,actualResumed())
            else -> ConsentUiCallbackDecision.DROP
        }
        if (decision == ConsentUiCallbackDecision.DROP) return
        if (decision == ConsentUiCallbackDecision.DEFER_UNTIL_RESUMED) {
            earlyPick = result
            return
        }
        if (workJob != null) { earlyPick = result; return } // only one consumer
        earlyPick = null
        val uri = result.uri
        if (!result.resultOk || uri == null) {
            cancelPendingSelection(pending)
            return
        }
        if (pending is ConsentUiLocalLaunchTicket) {
            val returned = admission.acceptPicker(pageOwner,observedPageNotice(),pageTicket,
                result.route.admissionRoute(),pageTicket.nonce)
            if (returned === AgentPagePickerAdmission.DeferUntilResumed) { earlyPick = result; return }
            val lease = (returned as? AgentPagePickerAdmission.Accepted)?.lease ?: return
            if (!pageLeaseCurrent(lease) || expectedLaunch !== pending || expectedPagePicker !== pageTicket ||
                boundary.localSelectionCallback(consentState,pending,result.route,result.nonce,true) !=
                    ConsentUiCallbackDecision.ACCEPT_CURRENT) return
            val next = boundary.completeLocalSelection(consentState,pending,result.route,result.nonce,true,true)
            if (next.selection !is ConsentUiSelection.LocalPreviewOnly) return
            expectedLaunch = null
            expectedPagePicker = null
            publishConsent(next)
            if (legacyEditorAfterPick === pending) {
                legacyEditorAfterPick = null
                publishConsent(boundary.clearSelectionOrReset(consentState,boundary.fence(consentState)))
                if (!pageLeaseCurrent(lease)) return
                admission.leaveRoute(pageOwner)
                foreground.set(false)
                publishConsent(boundary.pause(consentState,pageOwner,qController,null))
                revokeQ()
                try {
                    ctx.startActivity(Intent(ctx,PhotoEditorActivity::class.java)
                        .putExtra(PhotoEditorActivity.EXTRA_IMAGE_URI,uri.toString()))
                } catch (_: Exception) {
                    val resumed = admission.resume(pageOwner,observedPageNotice())
                    foreground.set(resumed)
                    if (resumed) publishConsent(boundary.resume(consentState,pageOwner,qController))
                    toast(ctx,"无法打开本地编辑器。")
                }
            } else {
                selectedLocalUri = uri
                sourceCandidate = null
                workMessage = "已选择本地照片。云端处理需重新选择并明确确认。"
                adoptEditorCelebration(result,pageTicket,uri,next.selection,lease)
            }
            return
        }
        pending as ConsentUiLaunchTicket
        val controller = qController ?: return
        // Q owns consumption; UI never converts its own foreground Boolean into a fresh lease.
        startWork { owner ->
            val accepted = withContext(Dispatchers.IO) {
                controller.acceptFreshSelection(pending.qHandle,pending.route,foreground.get(),pageTicket.nonce)
            }
            currentCoroutineContext().ensureActive()
            if (workJobOwner !== owner || !syncNotice() || !actualResumed() ||
                qController !== controller || consentState.launch !== pending ||
                expectedLaunch !== pending || expectedPagePicker !== pageTicket ||
                boundary.selectionCallback(consentState,pending,pending.qHandle,result.route,result.nonce,true) !=
                ConsentUiCallbackDecision.ACCEPT_CURRENT) return@startWork
            // Deferred results are not consumed. Retry only the same returned nonce upon real resume.
            if (accepted == null && admission.verifyPicker(pageTicket,pageOwner,observedPageNotice())) {
                earlyPick = result
                return@startWork
            }
            val candidate = if (accepted == null || capturePageLease() == null) null else when (result.route) {
                ConsentFreshSelectionRoute.PICKER -> ConsentLocalImageCandidate.currentMediaResult(uri)
                ConsentFreshSelectionRoute.EDITOR -> ConsentLocalImageCandidate.currentEditorResult(uri)
            }
            if (accepted != null && candidate == null) { controller.clearSource(); controller.setRemoteEligible(false) }
            val admitted = accepted.takeIf { candidate != null }
            val next = boundary.completeSelection(consentState,pending,pending.qHandle,result.route,result.nonce,true,admitted)
            expectedLaunch = null
            expectedPagePicker = null
            earlyPick = null
            publishConsent(next)
            qEligible = admitted != null
            if (admitted != null && next.selection is ConsentUiSelection.Fresh) {
                selectedLocalUri = uri
                sourceCandidate = candidate
                workMessage = "已选当前照片。上传和精修须单独确认。"
                AppHaptics.confirm(view)
                val lease = capturePageLease()
                if (lease != null) adoptEditorCelebration(result,pageTicket,uri,next.selection,lease)
                else if (editorCelebrationLaunch?.picker === pageTicket) clearEditorCelebration()
            } else {
                if (editorCelebrationLaunch?.picker === pageTicket) clearEditorCelebration()
                selectedLocalUri = null
                sourceCandidate = null
                workMessage = "选图权限或页面已变化，请重新选择。"
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uris = result.data?.getStringArrayListExtra(PhotoPickerActivity.EXTRA_SELECTED_URIS).orEmpty()
        handleWorkbenchPick(WorkbenchPickResult(ConsentFreshSelectionRoute.PICKER,
            result.data?.getStringExtra(PhotoPickerActivity.EXTRA_CONSENT_SELECTION_REQUEST),
            if (uris.size == 1) validReturnedLocal(ConsentFreshSelectionRoute.PICKER,uris.single()) else null,
            result.resultCode == android.app.Activity.RESULT_OK))
    }

    val editorLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        handleWorkbenchPick(WorkbenchPickResult(ConsentFreshSelectionRoute.EDITOR,
            result.data?.getStringExtra(PhotoPickerActivity.EXTRA_CONSENT_SELECTION_REQUEST),
            validReturnedLocal(ConsentFreshSelectionRoute.EDITOR,
                result.data?.getStringExtra(PhotoEditorActivity.EXTRA_RESULT_URI)),
            result.resultCode == android.app.Activity.RESULT_OK,
            result.data?.getStringExtra(EditorSuccessCelebrations.EXTRA_NONCE)))
    }

    fun launchWorkbenchSelection(route: ConsentFreshSelectionRoute, editorUri: Uri? = null,
        localOnly: Boolean = false, openLegacyEditor: Boolean = false): Boolean {
        if (!syncNotice() || !actualResumed() || !sessionReady ||
            busy || actionBusy || workJob != null || expectedLaunch != null ||
            (route == ConsentFreshSelectionRoute.EDITOR && (editorUri == null || selectedLocalUri != editorUri)) ||
            (openLegacyEditor && (!localOnly || route != ConsentFreshSelectionRoute.PICKER || !noSelectedImage()))) return false
        val originNotice = consentState.auth
        val originLease = capturePageLease() ?: return false
        guide.stop()
        clearSelectedWorkbench()
        input = ""
        val controller = if (!localOnly && consentState.auth?.available == true) ensureQ() else null
        if (!syncNotice() || originNotice?.same(consentState.auth) != true || !pageLeaseCurrent(originLease)) return false
        val useLocal = localOnly || consentState.auth?.available != true || controller == null
        val expected = boundary.fence(consentState)
        // beginFreshSelection performs only bounded memory operations; keep launch ownership
        // together on main, and never leave a pending ticket without its exact result nonce.
        if (useLocal) {
            val pageTicket = admission.beginPicker(pageOwner,observedPageNotice(),originLease,route.admissionRoute()) ?: return false
            val next = boundary.beginLocalSelection(consentState,expected,route,pageTicket.nonce)
            val ticket = next.localLaunch
            if (ticket == null) {
                admission.cancelPicker(pageOwner,observedPageNotice(),pageTicket)
                return false
            }
            publishConsent(next)
            expectedPagePicker = pageTicket
            expectedLaunch = ticket
            if (openLegacyEditor) legacyEditorAfterPick = ticket
        } else {
            val q = requireNotNull(controller)
            val handle = q.beginFreshSelection(route)
            val pageTicket = handle?.let(q::pickerTicketFor)
            if (handle == null || pageTicket == null || qController !== q || !syncNotice() ||
                !actualResumed() || !boundary.current(consentState,expected) ||
                !admission.verifyPicker(pageTicket,pageOwner,observedPageNotice())) {
                if (handle != null) q.cancelFreshSelection(handle,route)
                qEligible = false
                workMessage = "选图状态无法确认，请重新选择。"
                return false
            }
            qEligible = false
            val next = boundary.beginSelection(consentState,expected,handle,route,pageTicket.nonce)
            val ticket = next.launch
            if (ticket == null) { q.cancelFreshSelection(handle,route); return false }
            publishConsent(next)
            expectedPagePicker = pageTicket
            expectedLaunch = ticket
        }
        val issuedLaunch = expectedLaunch ?: return false
        val issuedPicker = expectedPagePicker ?: return false
        val nonce = issuedPicker.nonce
        try {
            if (route == ConsentFreshSelectionRoute.PICKER)
                picker.launch(PhotoPickerActivity.intent(ctx,maxCount = 1)
                    .putExtra(PhotoPickerActivity.EXTRA_CONSENT_SELECTION_REQUEST,nonce))
            else {
                val pickerTicket = issuedPicker
                val notice = UserManager.consentAuthNoticeNow()
                // The original picker ticket is already installed; mint an optional
                // separate visual receipt only for this exact explicit EDITOR launch.
                val celebration = if (nonce == pickerTicket.nonce &&
                    !notice.terminal && originNotice?.reference === notice &&
                    admission.verifyPicker(pickerTicket,pageOwner,observedPageNotice()))
                    runCatching { EditorSuccessCelebrations.returns.prepare(pageOwner,notice,nonce) }.getOrNull()
                    else null
                val editorIntent = Intent(ctx,PhotoEditorActivity::class.java)
                    .putExtra(PhotoEditorActivity.EXTRA_IMAGE_URI,requireNotNull(editorUri).toString())
                    .putExtra(PhotoPickerActivity.EXTRA_CONSENT_SELECTION_REQUEST,nonce)
                celebration?.let { editorIntent.putExtra(EditorSuccessCelebrations.EXTRA_NONCE,it.nonce) }
                // Optional receipt mint is not selection admission. Check the exact
                // original pending launch again before the physical Activity call.
                if (!syncNotice() || !actualResumed() || expectedLaunch !== issuedLaunch ||
                    expectedPagePicker !== pickerTicket || originNotice?.reference !== notice ||
                    UserManager.consentAuthNoticeNow() !== notice ||
                    !admission.verifyPicker(pickerTicket,pageOwner,observedPageNotice())) {
                    celebration?.let { runCatching { EditorSuccessCelebrations.returns.cancel(it,pageOwner) } }
                    if (expectedLaunch === issuedLaunch && expectedPagePicker === pickerTicket)
                        cancelPendingSelection(issuedLaunch)
                    return false
                }
                if (celebration != null) editorCelebrationLaunch =
                    EditorCelebrationLaunch(celebration,pickerTicket,notice)
                editorLauncher.launch(editorIntent)
            }
            return true
        } catch (_: Exception) {
            if (expectedLaunch === issuedLaunch && expectedPagePicker === issuedPicker) {
                cancelPendingSelection(issuedLaunch)
                workMessage = "无法打开选择页面。"
            }
            return false
        }
    }

    // Preserve only an already-launched non-grant picker ticket across its expected round trip.
    DisposableEffect(lifecycle,pageOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    invalidateCards(true)
                    dropLiveHistory()
                    syncNotice()
                    if (guide.visit != null) {
                        foreground.set(false)
                        admission.leaveRoute(pageOwner)
                    } else {
                        val exact = expectedPagePicker
                        val resumed = admission.resume(pageOwner,observedPageNotice(),exact)
                        foreground.set(resumed)
                        if (resumed) {
                            publishConsent(boundary.resume(consentState,pageOwner,qController))
                            earlyPick?.let(::handleWorkbenchPick)
                        } else {
                            revokeQ()
                            clearConsentPresentation()
                            publishConsent(boundary.pause(consentState,pageOwner,qController,null))
                        }
                    }
                }
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    // A guided local setting never survives a real pause or reconnect.
                    guide.cancelThemeTarget()
                    // Only this deliberate pending camera departure retains its ticket.
                    invalidateCards(true,retainDeparture = pendingCamera != null)
                    visualRun = null
                    mainSurface = null
                    // Revoke actual wire admission synchronously before presentation or cancellation.
                    val launchTicket = expectedPagePicker
                    admission.pause(pageOwner,launchTicket)
                    val exact = launchTicket?.takeIf(admission::isPickerCurrent)
                    foreground.set(false)
                    themeForegroundEpoch.invalidate()
                    latestThemeFeedback = null
                    val qTicket = if (exact != null) expectedLaunch as? ConsentUiLaunchTicket else null
                    val localTicket = if (exact != null) expectedLaunch as? ConsentUiLocalLaunchTicket else null
                    val private = privateWorkbenchFrame()
                    val possiblySent = consentState.active?.stage is ConsentUiOperationStage.Executing
                    val next = boundary.pause(consentState,pageOwner,qController,qTicket,localTicket)
                    publishConsent(next)
                    if (next.lifecycle != ConsentUiLifecycle.EXPECTED_SELECTION_PAUSE) {
                        revokeQ()
                        clearConsentPresentation()
                        if (private) {
                            input = ""
                            pickedUri = null
                            uploadedUrl = ""
                            currentUrl = ""
                            turns = emptyList()
                            freshResult = null
                        }
                        if (possiblySent) pauseUncertainty = true
                        cancelLegacy()
                    }
                }
                Lifecycle.Event.ON_DESTROY -> closeWorkbenchPage()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    // Explicit user handoffs leave the Agent route before presenting another destination.
    // They grant neither network permission nor a continuation of an old consent.
    fun departAgentSurface(retainCameraDeparture: Boolean = false) {
        stagedVisualHost.clear(pageOwner)
        invalidateCards(true,retainDeparture = retainCameraDeparture)
        val private = privateWorkbenchFrame()
        val possiblySent = consentState.active?.stage is ConsentUiOperationStage.Executing
        admission.leaveRoute(pageOwner)
        foreground.set(false)
        themeForegroundEpoch.invalidate()
        latestThemeFeedback = null
        publishConsent(boundary.pause(consentState,pageOwner,qController,null))
        revokeQ()
        clearConsentPresentation()
        if (private) {
            input = ""
            pickedUri = null
            uploadedUrl = ""
            currentUrl = ""
            turns = emptyList()
            freshResult = null
        }
        if (possiblySent) pauseUncertainty = true
        cancelLegacy()
    }

    fun resumeAgentSurfaceAfterManualBack() {
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) || consentState.closed) return
        syncNotice()
        val resumed = admission.resume(pageOwner,observedPageNotice())
        foreground.set(resumed)
        if (resumed) publishConsent(boundary.resume(consentState,pageOwner,qController))
        refreshMain()
    }

    fun launchAgentHandoff(intent: Intent, suppliedTool: ActualMainTool? = null,
        celebrateAuth: Boolean = false) {
        cancelStagedSource()
        val lease = capturePageLease() ?: return
        if (!syncNotice() || !pageLeaseCurrent(lease)) return
        val tool = suppliedTool ?: if(noSelectedImage())
            beginTool(AgentTimelineKind.APP_NAVIGATION,"打开应用页面") ?: return else null
        if(tool!=null && !recordTool(tool,AgentTimelineEvent.LOCAL_ACTION_STARTED)) return
        // Only the existing true guest Login click gets an optional return receipt.
        // Prepare on the real current origin, then close the old U0/Q before launch.
        val authLaunch = if (celebrateAuth) {
            if(!syncNotice() || !actualResumed() || !pageLeaseCurrent(lease)) {
                tool?.let { recordTool(it,AgentTimelineEvent.HANDOFF_FAILED) }
                return
            }
            // Optional preparation has not launched anything. If unavailable,
            // preserve the original single business launch.
            val prepared = runCatching { authCelebrationLauncher?.prepare(intent) }.getOrNull()
            if(!syncNotice() || !actualResumed() || !pageLeaseCurrent(lease)) {
                prepared?.let { runCatching { it.cancel() } }
                tool?.let { recordTool(it,AgentTimelineEvent.HANDOFF_FAILED) }
                return
            }
            prepared
        } else null
        departAgentSurface()
        try {
            val launched = if(authLaunch!=null) authLaunch.launch() else {
                ownerActivity.startActivity(intent)
                true
            }
            if(launched) {
                if(tool!=null) recordTool(tool,AgentTimelineEvent.HANDOFF_REQUESTED)
            } else {
                if(tool!=null) recordTool(tool,AgentTimelineEvent.HANDOFF_FAILED)
                resumeAgentSurfaceAfterManualBack()
            }
        } catch (_:Exception) {
            if(tool!=null) recordTool(tool,AgentTimelineEvent.HANDOFF_FAILED)
            resumeAgentSurfaceAfterManualBack()
            toast(ctx,"暂时无法打开目标页面。")
        }
    }

    fun openGuidedSetting(plan: AppSettingPlan, suppliedTool: ActualMainTool? = null) {
        cancelStagedSource()
        if (!syncNotice() || !actualResumed() || !noSelectedImage() || busy || actionBusy ||
            workJob != null || consentState.active != null || capturePageLease() == null) return
        val tool = suppliedTool ?: beginTool(AgentTimelineKind.APP_NAVIGATION,
            "${plan.actionVerb()}${plan.target.title}") ?: return
        if (!recordTool(tool, AgentTimelineEvent.LOCAL_ACTION_STARTED)) return
        departAgentSurface()
        try {
            val actionUi = if (plan.isLocateOnly) null else {
                var settled = false
                GuidedSettingVisitUi(
                    plan = plan,
                    reducedMotion = { !pacedMotionAllowed() },
                    onApplied = { verified ->
                        if (!settled) {
                            settled = true
                            localAnswers[tool.observation.entryId] = if (verified) {
                                plan.appliedReceipt()
                            } else {
                                "「${plan.target.title}」状态尚未核实，请在设置中确认。"
                            }
                        }
                    },
                    onCancelled = {
                        if (!settled) {
                            settled = true
                            localAnswers[tool.observation.entryId] =
                                "已停止自动操作「${plan.target.title}」，你可以手动调整。"
                        }
                    },
                    canReturn = {
                        !ownerActivity.isFinishing && !ownerActivity.isDestroyed &&
                            lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                            plan.target.readToggle() == plan.desiredToggle
                    }
                )
            }
            guide.openSetting(plan.target, actionUi)
            recordTool(tool, if (guide.visit != null) AgentTimelineEvent.HANDOFF_REQUESTED else AgentTimelineEvent.HANDOFF_FAILED)
        } catch (_: Exception) {
            recordTool(tool, AgentTimelineEvent.HANDOFF_FAILED)
            resumeAgentSurfaceAfterManualBack()
        }
    }

    fun openManualShortcut(command: AppShortcut, suppliedTool: ActualMainTool? = null) {
        cancelStagedSource()
        if (!syncNotice() || !actualResumed() || !noSelectedImage() || busy || actionBusy ||
            workJob != null || consentState.active != null || capturePageLease() == null) return
        val supplied = suppliedTool ?: preparedLocalTool?.takeIf {
            preparedLocalTurn?.actions?.any { a -> a.extra==command.name } == true
        }
        val tool = supplied ?: beginTool(AgentTimelineKind.APP_NAVIGATION,"打开"+command.title) ?: return
        if(!recordTool(tool,AgentTimelineEvent.LOCAL_ACTION_STARTED)) return
        departAgentSurface()
        try {
            guide.open(command)
            recordTool(tool,if(guide.visit!=null) AgentTimelineEvent.HANDOFF_REQUESTED else AgentTimelineEvent.HANDOFF_FAILED)
        } catch (_:Exception) {
            recordTool(tool,AgentTimelineEvent.HANDOFF_FAILED)
            resumeAgentSurfaceAfterManualBack()
        }
    }
    fun closeManualGuide() {
        if (guide.visit == null) return
        guide.stop()
        resumeAgentSurfaceAfterManualBack()
    }

    fun handleChatAction(action: AiChatAction) {
        if (!syncNotice() || !actualResumed() || !noSelectedImage() || busy || actionBusy ||
            workJob != null || capturePageLease() == null) return
        AppHaptics.tap(view)
        // Only an exact local DotIntent preset created on this current page may
        // choose the existing ordinary mode entry; server prepare cards never can.
        if (action.type == "prepare" && action.target == "camera") {
            val local=preparedLocalTool?.takeIf { it.kind==AgentTimelineKind.CAMERA_PRESET &&
                preparedLocalTurn?.actions?.any { a -> a===action }==true }
            val preset=if(local!=null) CapturePreset.entries.firstOrNull { it.key==action.extra } else null
            if(preset!=null) launchAgentHandoff(Intent(ctx,CameraActivity::class.java).putExtra("capturePreset",preset.key),local)
            else launchAgentHandoff(Intent(ctx,CameraActivity::class.java))
            return
        }
        manualShortcut(action)?.let { openManualShortcut(it); return }
        when (action.target) {
            "map", "local_map" -> openManualShortcut(AppShortcut.Map)
            "settings" -> {
                val hintText = listOf(action.label, action.subtitle, action.extra,
                    mainSnapshot?.entries?.lastOrNull()?.messages?.firstOrNull()?.text.orEmpty())
                    .joinToString(" ")
                val inferred = AppSettingPlanner.inferTargetForLocate(hintText)
                when {
                    inferred != null -> openGuidedSetting(AppSettingPlan(inferred, desiredToggle = null))
                    listOf("主题", "外观", "深色", "浅色").any(hintText::contains) ->
                        openManualShortcut(AppShortcut.ThemeMenu)
                    else -> openManualShortcut(AppShortcut.Settings)
                }
            }
            "camera" -> launchAgentHandoff(Intent(ctx,CameraActivity::class.java))
            "ai_task" -> writeWorkbenchMode(AiMode.Task)
            "photo_editor" -> launchWorkbenchSelection(ConsentFreshSelectionRoute.PICKER,localOnly = true,openLegacyEditor = true)
            "create_post" -> launchAgentHandoff(Intent(ctx,CreatePostActivity::class.java))
            "search" -> launchAgentHandoff(Intent(ctx,FeedSearchActivity::class.java).putExtra("query",action.extra))
            "gallery" -> launchAgentHandoff(Intent(ctx,GalleryActivity::class.java))
            "my_photos" -> launchAgentHandoff(Intent(ctx,MyPhotosActivity::class.java))
            "my_favorites" -> launchAgentHandoff(Intent(ctx,MyFavoritesActivity::class.java))
            "user_info" -> launchAgentHandoff(Intent(ctx,UserInfoActivity::class.java))
            else -> toast(ctx,"此入口暂不可用，请手动查看。")
        }
    }

    fun openSelectedInLocalEditor() {
        val uri = selectedLocalUri ?: return
        // Only the actual matching editor result could later feed Q; no URI in history.
        val tool=beginTool(AgentTimelineKind.LOCAL_EDITOR) ?: return
        if(!recordTool(tool,AgentTimelineEvent.LOCAL_ACTION_STARTED)) return
        val started=launchWorkbenchSelection(ConsentFreshSelectionRoute.EDITOR,uri,
            localOnly=consentState.selection is ConsentUiSelection.LocalPreviewOnly)
        recordTool(tool,if(started) AgentTimelineEvent.HANDOFF_REQUESTED else AgentTimelineEvent.HANDOFF_FAILED)
    }

    fun publishSelectedLocal() {
        if (!syncNotice() || !actualResumed() || workJob != null) return
        val uri = selectedLocalUri ?: return
        val fence = boundary.fence(consentState)
        val lease = capturePageLease() ?: return
        if (!pageLeaseCurrent(lease) || !boundary.current(consentState,fence) || selectedLocalUri != uri) return
        AppHaptics.tap(view)
        launchAgentHandoff(CreatePostActivity.intent(ctx,uri)) // only opens the user's explicit publish form
    }

    fun discardProposal(controller: ConsentPageController, proposal: ConsentProposalResult) {
        when (proposal) {
            is ConsentProposalResult.NeedsPreparation -> controller.cancelPreparation(proposal.handle)
            is ConsentProposalResult.Confirm -> controller.cancelCard(proposal.card)
            else -> Unit
        }
    }

    fun startConsentOperation(request: ConsentPageRequest, raw: String, expected: ConsentUiFence) {
        if (!syncNotice() || !actualResumed() || !boundary.current(consentState,expected) ||
            workJob != null || expectedLaunch != null ||
            consentState.selection is ConsentUiSelection.LocalPreviewOnly) return
        val selected = consentState.selection
        if (request == ConsentPageRequest.EDIT && selected !is ConsentUiSelection.Fresh &&
            selected !is ConsentUiSelection.AcceptedRemote) {
            workMessage = "历史或本机预览不能用于云端精修，请重新选择当前照片。"
            return
        }
        val mark = consentState.auth
        val controller = ensureQ()
        if (controller == null || mark?.same(consentState.auth) != true) {
            workMessage = "当前账号或联网状态无法核验，本次没有发送。"
            return
        }
        if (selected is ConsentUiSelection.Historical || selected === ConsentUiSelection.None) {
            if (request != ConsentPageRequest.TEXT_ONLY || selectedLocalUri != null || !currentImages().anyImage) return
            // Historical presence only permits a newly confirmed text-only proposal.
            controller.showHistoricalSelection()
            publishConsent(boundary.setHistoricalSelection(consentState,boundary.fence(consentState),ConsentUiHistoricalMarker()))
        } else if (consentState.selection !== selected) return
        controller.changePrompt(raw)
        pauseUncertainty = false
        workChoice = null
        workPreview = null
        workMessage = ""
        val begun = boundary.beginOperation(consentState,boundary.fence(consentState),request,raw)
        val ticket = begun.active?.ticket
        if (ticket == null || begun === consentState) {
            workMessage = "无法确认本次指令或来源，请重新选择。"
            return
        }
        publishConsent(begun)
        startWork { owner ->
            val proposal = withContext(Dispatchers.IO) { controller.propose(request) }
            if (!workCurrent(owner,ticket,raw)) { discardProposal(controller,proposal); return@startWork }
            val proposedState = boundary.applyProposal(consentState,ticket,raw,proposal)
            publishConsent(proposedState)
            when (proposal) {
                is ConsentProposalResult.Rejected -> {
                    workMessage = "本次确认未建立：请核对选图、指令及账号状态。未发送。"
                    return@startWork
                }
                ConsentProposalResult.Ignored -> { workMessage = "本次操作已失效。"; return@startWork }
                is ConsentProposalResult.Confirm -> {
                    if ((consentState.active?.stage as? ConsentUiOperationStage.Card)?.card !== proposal.card) {
                        discardProposal(controller,proposal)
                        workMessage = "确认卡不再有效。"
                    }
                    return@startWork
                }
                is ConsentProposalResult.NeedsPreparation -> Unit
            }
            val candidate = sourceCandidate
            val source = (consentState.selection as? ConsentUiSelection.Fresh)?.handle
            if (candidate == null || source !== proposal.source ||
                (consentState.active?.stage as? ConsentUiOperationStage.Preparing)?.handle !== proposal.handle) {
                val outcome = controller.cancelPreparation(proposal.handle)
                if (workCurrent(owner,ticket,raw))
                    publishConsent(boundary.applyCancellation(consentState,ticket,raw,proposal.handle,outcome))
                workMessage = "当前照片来源无法核验。未发送。"
                return@startWork
            }
            val prepared = AndroidConsentJpegPreparer.prepare(ctx,candidate) {
                currentOnWorker(ticket,raw) && controller.isPreparationCurrent(proposal.handle,proposal.source)
            }
            if (!workCurrent(owner,ticket,raw)) {
                controller.cancelPreparation(proposal.handle); return@startWork
            }
            val jpeg = (prepared as? ConsentJpegPreparationResult.Ready)?.jpeg
            if (jpeg == null) {
                val outcome = controller.cancelPreparation(proposal.handle)
                publishConsent(boundary.applyCancellation(consentState,ticket,raw,proposal.handle,outcome))
                workMessage = "无法生成当前照片的安全 JPEG 预览。未发送。"
                return@startWork
            }
            val result = withContext(Dispatchers.IO) { controller.finishPreparation(proposal.handle,jpeg.copyBytes()) }
            if (!workCurrent(owner,ticket,raw)) { discardProposal(controller,result); return@startWork }
            val next = boundary.applyPreparedCard(consentState,ticket,raw,proposal.handle,proposal.source,result)
            publishConsent(next)
            val card = (result as? ConsentProposalResult.Confirm)?.card
            if (card == null || (next.active?.stage as? ConsentUiOperationStage.Card)?.card !== card || !card.includesUpload) {
                discardProposal(controller,result)
                workMessage = "冻结照片确认卡无法核验。未发送。"
                return@startWork
            }
            val decoded = withContext(Dispatchers.IO) {
                val exact = controller.previewJpeg(card) ?: return@withContext null
                if (!currentOnWorker(ticket,raw) || exact.size != jpeg.byteCount ||
                    card.jpegBytes != exact.size || RemoteConsentPayload.digestBytes(exact) != jpeg.sha256)
                    return@withContext null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(exact,0,exact.size,bounds)
                if (bounds.outWidth != jpeg.width || bounds.outHeight != jpeg.height ||
                    bounds.outWidth !in 1..2560 || bounds.outHeight !in 1..2560) return@withContext null
                BitmapFactory.decodeByteArray(exact,0,exact.size)
            }
            if (!workCurrent(owner,ticket,raw)) {
                decoded?.recycle()
                controller.cancelCard(card)
                return@startWork
            }
            if (decoded == null) {
                val outcome = controller.cancelCard(card)
                publishConsent(boundary.applyCancellation(consentState,ticket,raw,card,outcome))
                workMessage = "冻结 JPEG 无法显示，未开放确认，未发送。"
            } else {
                workPreview = WorkbenchPreview(ticket,card,raw,decoded,jpeg.byteCount)
            }
        }
    }

    fun previewWasDisplayed(preview: WorkbenchPreview) {
        if (workPreview !== preview || !syncNotice() || !actualResumed() || input != preview.raw) return
        publishConsent(boundary.markQPreviewDisplayed(consentState,preview.ticket,preview.raw,
            preview.card,preview.displayIdentity,preview.byteCount))
    }

    fun approveCurrentConsent(card: ConsentPendingCard) {
        if (!syncNotice() || !actualResumed() || workJob != null) return
        val active = consentState.active ?: return
        val ticket = active.ticket
        val raw = input
        val displayed = workPreview?.takeIf { it.card === card }?.displayIdentity
        if (!boundary.canApprove(consentState,ticket,raw,card,displayed)) return
        val controller = qController ?: return
        val tool=beginTool(if(ticket.request==ConsentPageRequest.TEXT_ONLY)
            AgentTimelineKind.SELECTED_TEXT else AgentTimelineKind.CLOUD_REFINE) ?: return
        qTool=tool; qToolTicket=ticket; qStarted=false
        startWork { owner ->
            val handle = withContext(Dispatchers.IO) { controller.approve(card) }
            if (!workCurrent(owner,ticket,raw)) {
                if (handle != null) controller.cancelExecution(handle)
                return@startWork
            }
            if (handle == null) {
                finishQTool(ticket,ConsentUiFinished(ConsentUiFinishKind.NOT_SENT,false,false))
                publishConsent(boundary.promptWritten(consentState,boundary.fence(consentState)))
                workPreview = null
                workMessage = "确认已失效，未发送。"
                return@startWork
            }
            val approved = boundary.markApproved(consentState,ticket,raw,card,displayed,handle)
            val executing = boundary.markExecutionStarted(approved,ticket,raw,handle)
            if ((executing.active?.stage as? ConsentUiOperationStage.Executing)?.handle !== handle) {
                controller.cancelExecution(handle)
                finishQTool(ticket,ConsentUiFinished(ConsentUiFinishKind.NOT_SENT,false,false))
                return@startWork
            }
            if (qTool!==tool || qToolTicket!==ticket || !recordTool(tool,AgentTimelineEvent.Q_EXECUTION_STARTED)) {
                val outcome=controller.cancelExecution(handle)
                publishConsent(boundary.applyCancellation(approved,ticket,raw,handle,outcome))
                qTool=null; qToolTicket=null; qStarted=false
                return@startWork
            }
            qStarted=true
            publishConsent(executing)
            workPreview = null
            val result = withContext(Dispatchers.IO) { controller.execute(handle) }
            if (!workCurrent(owner,ticket,raw)) return@startWork
            val finished = boundary.applyOutcome(consentState,ticket,raw,handle,result)
            if (finished === consentState) return@startWork
            publishConsent(finished)
            finishQTool(ticket,finished.finished)
            if (result is ConsentPageOutcome.Edited) {
                // Accepted Q source is a server-side proof only. No legacy URL/Coil/GET.
                selectedLocalUri = null
                sourceCandidate = null
                pickedUri = null
                currentUrl = ""
                uploadedUrl = ""
                turns = emptyList()
                input = "" // Q already cleared raw; do not turn this into a new Q text event.
            } else if (result is ConsentPageOutcome.Text) input = ""
        }
    }

    fun cancelCurrentConsent(expectedTicket: ConsentUiOperationTicket, expectedHandle: Any) {
        if (!syncNotice() || !actualResumed()) return
        val active = consentState.active ?: return
        val controller = qController ?: return
        val raw = input
        val stage = active.stage
        val stageIdentity = when (stage) {
            is ConsentUiOperationStage.Preparing -> stage.handle
            is ConsentUiOperationStage.Card -> stage.card
            is ConsentUiOperationStage.Approved -> stage.handle
            is ConsentUiOperationStage.Executing -> stage.handle
            ConsentUiOperationStage.Proposing -> stage
        }
        if (active.ticket !== expectedTicket || stageIdentity !== expectedHandle) return
        val pair = when (stage) {
            is ConsentUiOperationStage.Preparing -> stage.handle to controller.cancelPreparation(stage.handle)
            is ConsentUiOperationStage.Card -> stage.card to controller.cancelCard(stage.card)
            is ConsentUiOperationStage.Approved -> stage.handle to controller.cancelExecution(stage.handle)
            is ConsentUiOperationStage.Executing -> stage.handle to controller.cancelExecution(stage.handle)
            ConsentUiOperationStage.Proposing -> null
        }
        if (pair != null) publishConsent(boundary.applyCancellation(consentState,active.ticket,raw,pair.first,pair.second))
        else {
            controller.changePrompt(raw)
            publishConsent(boundary.promptWritten(consentState,boundary.fence(consentState)))
            workMessage = "已取消本次准备，未授权联网。"
        }
        finishQTool(expectedTicket,consentState.finished)
        qTool?.takeIf { qToolTicket===expectedTicket }?.let {
            recordTool(it,if(qStarted) AgentTimelineEvent.Q_UNKNOWN_POSSIBLE_SEND else AgentTimelineEvent.CANCELLED_BEFORE_ATTEMPT)
            qTool=null; qToolTicket=null; qStarted=false
        }
        cancelWork()
        workPreview = null
        workChoice = null
    }

    var workPhase by remember { mutableStateOf<RemoteConsentPhase?>(null) }
    LaunchedEffect(consentState.active?.stage) {
        workPhase = null
        val running = consentState.active?.stage as? ConsentUiOperationStage.Executing ?: return@LaunchedEffect
        val controller = qController ?: return@LaunchedEffect
        while ((consentState.active?.stage as? ConsentUiOperationStage.Executing)?.handle === running.handle) {
            workPhase = (controller.view() as? ConsentPageView.Running)?.phase
            delay(100)
        }
    }

    fun sendLegacyChat(raw: String, pageLease: AgentPageAdmissionLease, approvedPreset: CapturePreset? = null,
        queued: ActualQueuedOrdinary? = null,quoted: ActualQuoteDraft? = null) {
        // A quote is an additional data context only. The new user message is not
        // rewritten or concatenated with quoted text.
        val text = if (quoted != null) raw else raw.trim()
        val quotedDraftFence = presentationFence
        if (text.isEmpty() || busy || !sessionReady || !syncNotice() || !actualResumed() ||
            !noSelectedImage() || !pageLeaseCurrent(pageLease)) return
        guide.stop()
        val preset = approvedPreset
        val settingPlan = if (preset == null && quoted == null && queued == null) AppSettingPlanner.plan(text) else null
        val shortcut = if (preset == null && settingPlan == null) ordinaryNonThemeShortcutFor(text) else null
        if (quoted != null && (queued != null || preset != null || shortcut != null ||
            input != raw || !quoteDraftCurrent(quoted) || quoted.lease !== pageLease)) return
        if (queued != null && (shortcut != null || preset != null)) return
        if (settingPlan == null && shortcut == null && preset == null && !UserManager.isLoggedIn) {
            needLogin = true
            toast(ctx,"登录后可以使用 AI 聊天")
            return
        }
        if (settingPlan != null) {
            if (mode != AiMode.Chat) writeWorkbenchMode(AiMode.Chat)
            if (!syncNotice() || !actualResumed() || !noSelectedImage() || !pageLeaseCurrent(pageLease)) return
            val tool = beginTool(AgentTimelineKind.APP_NAVIGATION, text) ?: return
            // If user explicitly asked to toggle a setting that is already in that exact state,
            // report honestly without redundant navigation.
            val currentVal = if (!settingPlan.isLocateOnly) settingPlan.target.readToggle() else null
            if (!settingPlan.isLocateOnly && currentVal == settingPlan.desiredToggle) {
                input = ""
                localAnswers[tool.observation.entryId] = settingPlan.alreadySetReply()
                recordTool(tool, AgentTimelineEvent.LOCAL_EXPLANATION)
                return
            }
            val workPlan = AgentWorkPlan.setting(settingPlan)
            if (!recordTool(tool, AgentTimelineEvent.PREPARED)) return
            input = ""
            localAnswers[tool.observation.entryId] = workPlan.answer
            workOffer = LiveWorkOffer(tool, workPlan) {
                fun current() = pageLeaseCurrent(pageLease) && noSelectedImage() && actualResumed()
                stageLocalSource(tool, AgentVisualStep.OPEN_SETTING_OR_MAP, stillCurrent = ::current) { visible ->
                    if (current() && visible()) openGuidedSetting(settingPlan, tool)
                    if (foreground.get()) {
                        recordTool(tool, AgentTimelineEvent.CANCELLED_BEFORE_ATTEMPT)
                        AgentVisualStepOutcome.NOT_APPLIED
                    } else AgentVisualStepOutcome.HANDOFF_REQUESTED
                }
            }
            return
        }
        if (shortcut != null || preset != null) {
            if (mode != AiMode.Chat) writeWorkbenchMode(AiMode.Chat)
            if (!syncNotice() || !actualResumed() || !noSelectedImage() || !pageLeaseCurrent(pageLease)) return
            val tool = beginTool(if (preset != null) AgentTimelineKind.CAMERA_PRESET else AgentTimelineKind.APP_NAVIGATION,text)
                ?: return
            val action = preset?.let {
                it.action().copy(label="打开普通相机："+it.title,
                    subtitle="仅请求现有模式入口；拍摄参数尚未核验")
            } ?: requireNotNull(shortcut).let {
                AiChatAction(type="app_shortcut",target=if(it==AppShortcut.Map) "map" else "settings",
                    label=it.title,subtitle="前往"+it.path,extra=it.name)
            }
            val plan = if (preset != null) AgentWorkPlan(preset.title, preset.advice,
                preset.detail + "。由你按快门。", "打开相机")
                else AgentWorkPlan.shortcut(requireNotNull(shortcut))
            if (!recordTool(tool,AgentTimelineEvent.PREPARED)) return
            input = ""
            val turn = DotChatTurn(text,plan.answer,actions=listOf(action))
            preparedLocalTool = tool
            preparedLocalTurn = turn
            workOffer = LiveWorkOffer(tool,plan) {
                fun current() = preparedLocalTool === tool && preparedLocalTurn === turn &&
                    pageLeaseCurrent(pageLease) && noSelectedImage() && actualResumed()
                val step = if (preset == null) AgentVisualStep.OPEN_SETTING_OR_MAP else AgentVisualStep.OPEN_PRESET
                stageLocalSource(tool,step,stillCurrent = ::current) { visible ->
                    if (current() && visible()) handleChatAction(action)
                    if (foreground.get()) {
                        recordTool(tool,AgentTimelineEvent.CANCELLED_BEFORE_ATTEMPT)
                        AgentVisualStepOutcome.NOT_APPLIED
                    } else AgentVisualStepOutcome.HANDOFF_REQUESTED
                }
            }
            return
        }

        val (surface,token) = currentMain() ?: return
        val snapshot = surface.conversationSnapshot(token) ?: return
        val historyPayload = AgentConversationUiProjection.ordinaryRequestHistory(snapshot,quoted?.selection)
            ?: return
        val accepted = if (queued == null) surface.observeOrdinaryStarted(token,text,quoted?.selection)
            else {
                if (waitingOrdinary.firstOrNull() !== queued || queued.surface !== surface ||
                    queued.token !== token || queued.lease !== pageLease || queued.text != text ||
                    queued.continuity !== continuityBoundary ||
                    observedPageNotice()?.reference !== queued.notice) return
                surface.promoteQueuedOrdinary(token,queued.observation,text)
            } ?: return
        if (queued != null) {
            // A synchronous session wake may already have removed the promoted head.
            // Never drop a position: it could now be the next waiting message.
            waitingOrdinary = waitingOrdinary.filterNot { it === queued }
            if (!syncNotice() || !actualResumed() || !sessionReady || busy || actionBusy ||
                mode != AiMode.Chat || !UserManager.isLoggedIn || !noSelectedImage() ||
                consentState.selection !== ConsentUiSelection.None || consentState.active != null ||
                workChoice != null || workJob != null || expectedLaunch != null ||
                mainSurface !== surface || mainToken !== token ||
                AndroidMainAgentRuntime.foregroundSurface(ownerActivity) !== surface ||
                surface.conversationToken() !== token || !pageLeaseCurrent(pageLease) ||
                queued.continuity !== continuityBoundary || observedPageNotice()?.reference !== queued.notice) {
                surface.cancelOrdinaryObservation(token,accepted)
                waitingOrdinary = waitingOrdinary.filterNot {
                    it.surface === queued.surface && it.token === queued.token &&
                        it.lease === queued.lease && it.notice === queued.notice
                }
                refreshMain()
                return
            }
        }
        if (quoted != null) {
            val acceptedEntry = surface.conversationSnapshot(token)?.entries?.singleOrNull {
                it.id == accepted.entryId
            }
            val exact = acceptedEntry?.quote
            val requested = quoted.selection.quote
            // Runtime admission may evict the original row while accepting its exact
            // immutable copy. Do not let a stale/foreign wake clear another draft.
            if (!syncNotice() || !actualResumed() || !sessionReady || busy || actionBusy ||
                mainSurface !== surface || mainToken !== token ||
                AndroidMainAgentRuntime.foregroundSurface(ownerActivity) !== surface ||
                surface.conversationToken() !== token || !pageLeaseCurrent(pageLease) ||
                observedPageNotice()?.reference !== quoted.notice || quoted.continuity !== continuityBoundary ||
                (quoteDraft != null && quoteDraft !== quoted) || input != raw ||
                presentationFence !== quotedDraftFence ||
                !noSelectedImage() || mode != AiMode.Chat || consentState.active != null ||
                exact == null || exact.sourceEntryId != requested.sourceEntryId ||
                exact.sourceMessageId != requested.sourceMessageId || exact.role != requested.role ||
                exact.text != requested.text) {
                surface.cancelOrdinaryObservation(token,accepted)
                refreshMain()
                return
            }
            quoteDraft = null
            previousCamera = null
            invalidateCards(false)
            dropLiveHistory()
            conversationScroll = AiConversationScrollPolicy.explicitFollow(conversationScroll)
            latestThemeFeedback = null
        }
        val actual = ActualMainOrdinary(surface,token,accepted)
        refreshMain()
        if (queued == null) input = "" // queued promotion does not own a newer draft
        val run = Any()
        val fence = boundary.fence(consentState)
        val frozenToken = UserManager.token
        legacyRun = run
        publishedLegacyRun.set(run)
        ordinaryObservation = actual
        liveOrdinary = actual
        busy = true
        chatTurns = emptyList()
        streamingSlot = 0
        clearReplyPresentation()
        val presentationTicket = consentState.auth?.let { mark ->
            ChatPresentationTicket(pageOwner,mark.reference,mark.sequence,conversationScroll.historyEpoch,0,run)
        }
        if (presentationTicket != null) replyPresentation = ChatPresentationState.start(presentationTicket)

        fun current(): Boolean = legacyRun === run && syncNotice() && actualResumed() &&
            boundary.current(consentState,fence) && noSelectedImage() && pageLeaseCurrent(pageLease) &&
            surface.conversationToken() === token
        fun workerCurrent(): Boolean = publishedLegacyRun.get() === run && foreground.get() &&
            pageLeaseCurrent(pageLease) && publishedConsent.get().let { state ->
                state.auth?.same(observedWorkbenchAuth()) == true && boundary.current(state,fence) &&
                    state.selection === ConsentUiSelection.None && state.launch == null && state.localLaunch == null
            }
        fun finishOrdinaryFailure() {
            if (current()) {
                surface.observeOrdinaryFailed(token,accepted)
                ordinaryObservation = null
                liveOrdinary = null
                clearReplyPresentation()
                refreshMain()
            }
        }
        fun completePresentation(turn: DotChatTurn, plainActualOrdinary: Boolean) {
            if (!current()) return
            // Safe visible-only local explanations and rich tool/action responses
            // are real display outcomes, not completed plain model-history pairs.
            val settled=if(plainActualOrdinary)
                surface.observeOrdinaryCompleted(token,accepted,text,turn.reply)
            else surface.observeOrdinaryVisibleOnly(token,accepted,text,turn.reply)
            if (!settled) {
                ordinaryObservation = null
                liveOrdinary = null
                clearReplyPresentation()
                refreshMain()
                return
            }
            ordinaryObservation = null
            refreshMain()
            chatTurns = listOf(turn) // page-local raw final, not timeline/model history
            val presentation = replyPresentation
            if (presentationTicket == null || presentation == null || presentation.ticket !== presentationTicket) {
                clearReplyPresentation()
                return
            }
            val finished = ChatPresentationState.finish(presentation,presentationTicket,turn.reply,
                SystemClock.elapsedRealtime(),plainActualOrdinary && pacedMotionAllowed())
            if (finished.hasBacklog) {
                presentedFinalTurn = turn
                replyPresentation = finished
            } else clearReplyPresentation()
        }
        status = "正在思考…"
        streamingTurn = DotChatTurn(userText=text,reply="")
        val request = AiChatRequest(message=text,history=historyPayload,context_summary="",
            local_date=SimpleDateFormat("yyyy-MM-dd",Locale.US).format(Date()))
        val job = detachedScope.launch(start=CoroutineStart.LAZY) {
            try {
                if (!current() || !surface.markOrdinaryAttemptStarted(token,accepted)) {
                    surface.cancelOrdinaryObservation(token,accepted)
                    refreshMain()
                    return@launch
                }
                visualRun=AgentActionVisualRun.ordinary(surface,token,accepted)
                refreshMain()
                val resp = withContext(Dispatchers.IO) {
                    if (!workerCurrent()) throw CancellationException("Ordinary workspace changed")
                    streamDotReply("Bearer "+frozenToken,request) { kind,value ->
                        scope.launch {
                            if (!current()) return@launch
                            val showing = streamingTurn ?: return@launch
                            when (kind) {
                                "text" -> {
                                    streamingTurn=showing.copy(reply=value)
                                    val presentation=replyPresentation
                                    if(presentationTicket!=null && presentation!=null && presentation.ticket===presentationTicket)
                                        replyPresentation=ChatPresentationState.offer(presentation,presentationTicket,value,
                                            SystemClock.elapsedRealtime(),pacedMotionAllowed())
                                }
                                "status" -> {
                                    status=value
                                    val presentation=replyPresentation
                                    if(presentationTicket!=null && presentation!=null && presentation.ticket===presentationTicket &&
                                        ChatPresentationState.mustShowImmediately(value))
                                        replyPresentation=ChatPresentationState.flush(presentation,presentationTicket)
                                }
                                "tool" -> {
                                    // Server-reported labels are attribution, never local action events.
                                    streamingTurn=showing.copy(toolsUsed=(showing.toolsUsed+value).distinct())
                                    val presentation=replyPresentation
                                    if(presentationTicket!=null && presentation!=null && presentation.ticket===presentationTicket)
                                        replyPresentation=ChatPresentationState.flush(presentation,presentationTicket)
                                    status="服务端返回工具提示"
                                }
                            }
                        }
                    }
                }
                if (!current()) return@launch
                val reply=if(resp.need_client_tool=="get_user_location")
                    "需要位置才能继续推荐。你可以直接告诉我城市或地点；本次没有自动定位。"
                    else resp.reply
                // No synthetic filler is a completed model reply.
                if (reply.isBlank()) { finishOrdinaryFailure(); return@launch }
                val actualActions=if (quoted == null)
                    AgentConversationUiProjection.honestServerActions(resp.actions) else emptyList()
                val finalTurn=DotChatTurn(userText=text,reply=reply,provider=resp.provider,
                    refusedOffTopic=resp.refused_off_topic,failed=false,actions=actualActions,
                    nearbySpots=if (quoted == null) resp.nearby_spots else emptyList(),
                    astronomy=if (quoted == null) resp.astronomy else null,
                    toolsUsed=(streamingTurn?.toolsUsed.orEmpty()+resp.tools_used).distinct())
                // Suppressing rich quoted-response affordances cannot turn a tool
                // response into a completed plain pair or a future quote source.
                val plainReply=resp.need_client_tool.isBlank() && resp.reply.isNotBlank() &&
                    reply==resp.reply && !finalTurn.refusedOffTopic && resp.actions.isEmpty() &&
                    resp.nearby_spots.isEmpty() && resp.astronomy==null && finalTurn.toolsUsed.isEmpty()
                completePresentation(finalTurn,plainReply)
            } catch (cancel: CancellationException) {
                surface.cancelOrdinaryObservation(token,accepted)
                refreshMain()
                throw cancel
            } catch (_: Exception) {
                finishOrdinaryFailure()
            } finally {
                if(legacyRun===run) {
                    ordinaryObservation=null
                    visualRun=null
                    legacyRun=null; publishedLegacyRun.set(null); legacyJob=null
                    if(replyPresentation?.terminal!=true) clearReplyPresentation()
                    streamingTurn=null; streamingSlot=null; busy=false; status=""
                    refreshMain()
                }
            }
        }
        legacyJob=job
        job.start()
    }

    fun legacyDispatchSnapshot() = LegacyDispatchSnapshot(
        mode,sessionGeneration,pickedUri?.toString(),currentUrl,uploadedUrl
    )

    fun currentThemeScope():ThemePageScope? =
        if(sessionGeneration in 0L until Long.MAX_VALUE) ThemePageScope(themeWorkspaceId,sessionGeneration+1) else null
    fun themeForeground()=actualResumed() && consentState.lifecycle == ConsentUiLifecycle.RESUMED
    fun currentThemeAccount():ThemeLocalAccount? = try {
        val owner=UserManager.userId
        val loggedIn=UserManager.isLoggedIn
        val authority=UserManager.consentAuthSnapshot()
        val lease=authority?.let { UserManager.consentAuthInvalidationLease(it) }
        if(UserManager.userId!=owner || UserManager.isLoggedIn!=loggedIn ||
            (loggedIn && owner<=0L) || (!loggedIn && owner!=0L) ||
            (authority!=null && (lease==null || !loggedIn || authority.ownerId!=owner))) null
        else ThemeLocalAccount(owner,loggedIn,authority?.authEpoch,lease)
    } catch (_:Exception) { null }
    // A verified authority has a one-way lease; an unverified low-risk local account
    // uses only the actual owner/logged mark and observed foreground/account epoch.
    // No token is retained or requested and unobserved same-value ABA is not proven.
    fun themeAccountCurrent(account:ThemeLocalAccount,verifyAuthority:Boolean)=try {
        val observed=if(verifyAuthority) UserManager.consentAuthSnapshot() else null
        UserManager.userId==account.userId && UserManager.isLoggedIn==account.loggedIn &&
            account.lease?.isRevoked()!=true &&
            (!verifyAuthority || (observed?.authEpoch==account.authEpoch &&
                (observed==null || observed.ownerId==account.userId)))
    } catch (_:Exception) { false }
    /** Both the presentation fence and actual foreground admission participate; guest is not a remote grant. */
    fun themeRouteIdle(images: ConsentUiImagePresence): Boolean =
        sessionReady && themeForeground() && !busy && !actionBusy &&
            images.allKnown &&
            images.selectionPending == false && consentState.launch == null && consentState.localLaunch == null &&
            expectedLaunch == null && legacyEditorAfterPick == null && consentState.active == null &&
            workChoice == null && workJob == null && legacyRun == null
    fun noThemeSelection(images: ConsentUiImagePresence): Boolean =
        images.definitelyNone && consentState.selection === ConsentUiSelection.None
    fun themeNoticeCurrent(fence: ConsentUiFence): Boolean =
        fence.auth?.same(observedWorkbenchAuth()) == true
    fun themeFeedbackCurrent(feedback: LocalThemeFeedback, verifyAuthority: Boolean): Boolean =
        currentThemeScope() == feedback.scope && themeRouteIdle(feedback.images) &&
            currentImages() == feedback.images && boundary.current(consentState,feedback.fence) &&
            themeForegroundEpoch.isCurrent(feedback.foregroundMark) && pageLeaseCurrent(feedback.pageLease) &&
            themeAccountCurrent(feedback.account,verifyAuthority) &&
            (!verifyAuthority || themeNoticeCurrent(feedback.fence))
    LaunchedEffect(sessionGeneration,consentState,sessionReady) {
        latestThemeFeedback?.let { if (!themeFeedbackCurrent(it,true)) latestThemeFeedback = null }
    }

    val actualThemePort=remember {
        object:LocalThemeSettingsPort {
            override fun read()=ThemePortReadback(ThemeMode.exact(ThemeRuntime.mode),
                ThemeMode.exact(SettingsManager.themeMode))
            // Chat may inspect and confirm an already-set mode, never change it offscreen.
            // The real enum setter exists only at the current mounted Settings target.
            override fun set(mode:ThemeMode) {
                error("Theme write requires the mounted Settings target")
            }
        }
    }
    fun themeModeName(value:ThemeMode?)=when(value) {
        ThemeMode.LIGHT->"浅色模式"
        ThemeMode.DARK->"深色模式"
        ThemeMode.SYSTEM->"跟随系统"
        null->"当前主题"
    }
    fun localThemeReply(decision:ThemeDecision):String=when(decision) {
        is ThemeDecision.Explain -> when(decision.kind) {
            ThemeExplanation.CURRENT -> decision.currentMode?.let { "当前外观为"+themeModeName(it)+"。" } ?: "当前主题尚未核实。"
            ThemeExplanation.COMPARE -> "浅色与深色改变留白界面的配色；跟随系统随手机的明暗外观变化。你可以在设置 · 外观自行选择。"
            else -> "在设置 · 外观中选择浅色、深色或跟随系统。本次没有更改主题。"
        }
        is ThemeDecision.Preference -> "了解，你偏好"+themeModeName(decision.mode)+"。本次没有更改主题。"
        ThemeDecision.Negated -> "保留当前主题，本次没有修改。"
        is ThemeDecision.Clarify -> when(decision.reason) {
            ThemeIssue.SELECTED_OR_PHOTO_CONTEXT -> "你是要调整应用界面主题，还是照片的色调？当前图片与主题均未修改。"
            ThemeIssue.CONDITIONAL_REQUEST -> "这是带条件的请求，条件尚未确认，本次不自动切换。"
            ThemeIssue.STATE_UNVERIFIED -> "当前主题状态未核实，可手动查看外观设置。"
            else -> "请明确是要切换到浅色、深色，还是跟随系统，本次没有修改主题。"
        }
        is ThemeDecision.Unsupported -> if(decision.reason==ThemeIssue.SYSTEM_SETTING_UNSUPPORTED)
            "留白可以调整应用自身外观，不能替你修改手机系统主题。"
            else "当前无法确认可用的主题设置，可手动查看外观。"
        else -> "请明确要切换应用主题或查看外观设置。"
    }

    fun themeLaunchCurrent(request: LegacyDispatchRequest, launch: ThemeLocalLaunch): Boolean =
        currentThemeScope() == launch.scope && themeRouteIdle(launch.images) &&
            request.snapshot == legacyDispatchSnapshot() && currentImages() == launch.images &&
            boundary.current(consentState,launch.fence) && themeNoticeCurrent(launch.fence) &&
            themeForegroundEpoch.isCurrent(launch.foregroundMark) && themeAccountCurrent(launch.account,true)

    /** Only a recognized current Legacy theme proposal may enter the actual Settings target.
     * No old source admission follows this one-shot local handoff. */
    fun handleLocalThemeRequest(request: LegacyDispatchRequest, pageLease: AgentPageAdmissionLease,
        launch: ThemeLocalLaunch) {
        val page = launch.scope
        val account = launch.account
        fun samePageForFeedback() = themeLaunchCurrent(request,launch) &&
            pageLeaseCurrent(pageLease)
        fun currentFence(): ThemeExecutionFence? {
            val now = currentThemeScope() ?: return null
            val images = currentImages()
            return ThemeExecutionFence(now,
                ordinaryReady = samePageForFeedback() && noThemeSelection(images),
                foreground = themeForeground(),currentPageAdmission = pageLeaseCurrent(pageLease),
                pickedUriPresent = images.pickedUri == true,currentUrlPresent = images.currentUrl == true,
                uploadedUrlPresent = images.uploadedUrl == true)
        }
        if (!samePageForFeedback()) return
        val observed = try { actualThemePort.read() } catch (_: Exception) { null }
        val capability = ThemeCapabilityEvidence(page,"theme_cap_"+UUID.randomUUID(),ThemeMode.entries.toSet(),
            observed?.runtimeMode,observed?.preferenceMode,observed?.settingGeneration,
            directApplyInstalled = true,settingsHandoffInstalled = true)
        val context = ThemeIntentContext(page,ThemeDomain.APP_ACTION,!noThemeSelection(launch.images),
            themeForeground(),capability)
        val decision = themePlanner.plan(request.text,context).decision
        val ambiguousThemeGuide = noThemeSelection(launch.images) && (
            decision is ThemeDecision.ManualHandoff ||
                (decision is ThemeDecision.Explain && decision.manualRoute != null)
            )
        val tool = if (noThemeSelection(launch.images)) beginTool(
            if (ambiguousThemeGuide) AgentTimelineKind.APP_NAVIGATION else AgentTimelineKind.THEME,
            request.text
        ) ?: return else null
        fun themeResultEvent(result:ThemeExecutionResult): AgentTimelineEvent = when(result) {
            is ThemeExecutionResult.Applied -> when(result.receipt.actual) {
                ThemeMode.LIGHT -> AgentTimelineEvent.THEME_LIGHT_APPLIED
                ThemeMode.DARK -> AgentTimelineEvent.THEME_DARK_APPLIED
                ThemeMode.SYSTEM -> AgentTimelineEvent.THEME_SYSTEM_APPLIED
            }
            is ThemeExecutionResult.AlreadySet -> when(result.mode) {
                ThemeMode.LIGHT -> AgentTimelineEvent.THEME_LIGHT_ALREADY_SET
                ThemeMode.DARK -> AgentTimelineEvent.THEME_DARK_ALREADY_SET
                ThemeMode.SYSTEM -> AgentTimelineEvent.THEME_SYSTEM_ALREADY_SET
            }
            is ThemeExecutionResult.NotApplied -> AgentTimelineEvent.LOCAL_NOT_APPLIED
            ThemeExecutionResult.Unknown -> AgentTimelineEvent.LOCAL_OUTCOME_UNKNOWN
        }

        fun openGuidedTheme(action: SetThemeAction, actualTool: ActualMainTool,
            visualCurrent: () -> Boolean): AgentVisualStepOutcome {
            fun sourceCurrent(): Boolean = samePageForFeedback() && currentFence()?.admits(page) == true &&
                currentMain()?.let { it.first === actualTool.surface && it.second === actualTool.token } == true &&
                visualCurrent()
            if (!sourceCurrent()) {
                recordTool(actualTool,AgentTimelineEvent.CANCELLED_BEFORE_ATTEMPT)
                return AgentVisualStepOutcome.NOT_APPLIED
            }
            val sourceNotice = observedPageNotice() ?: run {
                recordTool(actualTool,AgentTimelineEvent.CANCELLED_BEFORE_ATTEMPT)
                return AgentVisualStepOutcome.NOT_APPLIED
            }
            val targetOwner = Any()
            val targetAdmission = AgentPageAdmission(targetOwner)
            val permit = GuidedThemeTarget.prepare(action,context,actualTool.surface,actualTool.token,
                sourceNotice,pageLease,targetOwner) ?: run {
                recordTool(actualTool,AgentTimelineEvent.CANCELLED_BEFORE_ATTEMPT)
                return AgentVisualStepOutcome.NOT_APPLIED
            }
            var exactVisit: GuidedVisit? = null
            var mountedCheck: (() -> Boolean)? = null
            var targetLease: AgentPageAdmissionLease? = null
            var terminalSettled = false

            // Do not use currentMain()/actualResumed() of the old Chat route here.
            // The real same Activity's foreground runtime and exact new Settings visit,
            // separate local-only admission, and actual screen mount are all required.
            fun targetFence(): GuidedThemeTargetFence? {
                val visit = exactVisit ?: return null
                val lease = targetLease ?: return null
                val notice = observedPageNotice()
                val surface = AndroidMainAgentRuntime.foregroundSurface(ownerActivity) ?: return null
                val token = surface.conversationToken() ?: return null
                val attached = runCatching { mountedCheck?.invoke() == true }.getOrDefault(false)
                val currentVisit = guide.visit === visit && !visit.stopped && visit.navigationSettled
                val resumed = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                    !ownerActivity.isFinishing && !ownerActivity.isDestroyed && !consentState.closed &&
                    !foreground.get() && pageLease.isRevoked() && attached
                return GuidedThemeTargetFence(targetOwner,visit,surface,token,notice,lease,
                    targetAdmission.verify(lease,targetOwner,notice),resumed,currentVisit)
            }
            fun liveFence(): GuidedThemeTargetFence? =
                if (terminalSettled) null else targetFence()?.takeIf(permit::current)

            fun settle(result: ThemeExecutionResult?): Boolean {
                if (terminalSettled) return false
                // A current runtime/notice read can wake another observer. Own this
                // terminal before any such reentry; cancellation never waits on a read.
                terminalSettled = true
                val stillCurrent = result != null && targetFence()?.let(permit::current) == true
                // Distinguish an actual possibly-started setter from a stopped visual
                // preparation. Never turn a lost post-write readback into unchanged.
                val event = when {
                    result == null || !stillCurrent -> if (permit.setterStarted)
                        AgentTimelineEvent.LOCAL_OUTCOME_UNKNOWN else AgentTimelineEvent.LOCAL_NOT_APPLIED
                    result is ThemeExecutionResult.Applied && !permit.setterStarted ->
                        AgentTimelineEvent.LOCAL_NOT_APPLIED
                    result is ThemeExecutionResult.NotApplied && permit.setterStarted ->
                        AgentTimelineEvent.LOCAL_OUTCOME_UNKNOWN
                    else -> themeResultEvent(result)
                }
                if (result == null) permit.cancel() else permit.finish()
                targetAdmission.close(targetOwner)
                mountedCheck = null
                targetLease = null
                // The runtime itself rejects lost/foreign/old Activity, notice or token.
                val recorded = actualTool.surface.recordToolEvent(actualTool.token,actualTool.observation,event)
                return recorded && stillCurrent && themeReturnVerified(event,action.target)
            }

            fun canReturn(): Boolean {
                val visit = exactVisit ?: return false
                return terminalSettled && guide.visit === visit && !visit.stopped &&
                    !visit.interrupted && !ownerActivity.isFinishing && !ownerActivity.isDestroyed &&
                    lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                    sourceNotice.same(observedPageNotice()) &&
                    AndroidMainAgentRuntime.foregroundSurface(ownerActivity) === actualTool.surface &&
                    actualTool.surface.conversationToken() === actualTool.token &&
                    ThemeRuntime.mode == action.target.id && SettingsManager.themeMode == action.target.id
            }

            val target = GuidedThemeVisitUi(
                permit,actualTool.observation,actualTool.surface,actualTool.token,themeExecutor,
                reducedMotion = { !pacedMotionAllowed() },
                mount = mount@{ visit, mounted ->
                    if (terminalSettled || exactVisit != null || guide.visit !== visit || visit.stopped ||
                        !visit.navigationSettled || !pageLease.isRevoked() || foreground.get() ||
                        !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) ||
                        ownerActivity.isFinishing || ownerActivity.isDestroyed ||
                        !sourceNotice.same(observedPageNotice()) || !mounted() ||
                        AndroidMainAgentRuntime.foregroundSurface(ownerActivity) !== actualTool.surface ||
                        actualTool.surface.conversationToken() !== actualTool.token)
                        return@mount false
                    exactVisit = visit
                    mountedCheck = mounted
                    val notice = observedPageNotice()
                    if (!sourceNotice.same(notice) || !targetAdmission.resume(targetOwner,notice)) {
                        settle(null); return@mount false
                    }
                    targetLease = targetAdmission.acquire(targetOwner,notice)
                    val fence = targetFence()
                    if (fence == null || !permit.mount(fence) ||
                        !actualTool.surface.recordToolEvent(actualTool.token,actualTool.observation,
                            AgentTimelineEvent.THEME_TARGET_MOUNTED) || liveFence() == null) {
                        settle(null); return@mount false
                    }
                    true
                },
                fence = ::liveFence,
                record = record@{ event ->
                    if (event !in setOf(AgentTimelineEvent.THEME_ROW_LOCATED,AgentTimelineEvent.THEME_MENU_OPENED,
                            AgentTimelineEvent.THEME_OPTION_READY,AgentTimelineEvent.LOCAL_ACTION_STARTED) ||
                        liveFence() == null) return@record false
                    actualTool.surface.recordToolEvent(actualTool.token,actualTool.observation,event) && liveFence() != null
                },
                liveEntry = {
                    if (liveFence() == null) null else
                        actualTool.surface.activeLocalToolEntry(actualTool.token,actualTool.observation)
                            ?.takeIf { liveFence() != null }
                },
                finish = ::settle,
                canReturn = ::canReturn,
                cancel = { settle(null) }
            )
            if (!sourceCurrent() || !sourceNotice.same(observedPageNotice())) {
                permit.cancel()
                targetAdmission.close(targetOwner)
                recordTool(actualTool,AgentTimelineEvent.CANCELLED_BEFORE_ATTEMPT)
                return AgentVisualStepOutcome.NOT_APPLIED
            }
            val previousUnknown = consentState.finished?.let {
                it.kind == ConsentUiFinishKind.UNKNOWN && it.mayHaveDispatched
            } == true
            val command = when (action.target) {
                ThemeMode.LIGHT -> AppShortcut.Light
                ThemeMode.DARK -> AppShortcut.Dark
                ThemeMode.SYSTEM -> AppShortcut.System
            }
            // Actual source leave and new semantic visit open are the same main stack.
            // No target lease is acquired until its real mounted Settings content.
            departAgentSurface()
            if (previousUnknown) pauseUncertainty = true
            try {
                if (!pageLease.isRevoked() || !sourceNotice.same(observedPageNotice()) ||
                    AndroidMainAgentRuntime.foregroundSurface(ownerActivity) !== actualTool.surface ||
                    actualTool.surface.conversationToken() !== actualTool.token ||
                    !guide.openTheme(command,target)) {
                    target.cancel()
                    resumeAgentSurfaceAfterManualBack()
                    return AgentVisualStepOutcome.NOT_APPLIED
                }
                // User command is already recorded as its stable accepted row. Clear only
                // this deliberately departed, image-free composer; no new input or Q grant.
                if (input.trim() == request.text && input.isNotEmpty()) input = ""
                return AgentVisualStepOutcome.HANDOFF_REQUESTED
            } catch (_: Exception) {
                target.cancel()
                if (guide.visit?.themeTarget === target) guide.stop()
                resumeAgentSurfaceAfterManualBack()
                return AgentVisualStepOutcome.NOT_APPLIED
            }
        }

        // A true local action now takes the user to Settings and visibly operates on
        // the real target. Never fall through to a hidden direct setter in the chat.
        if (decision is ThemeDecision.DirectApply) {
            if (tool == null || !recordTool(tool,AgentTimelineEvent.PREPARED)) return
            workOffer = LiveWorkOffer(tool,AgentWorkPlan.theme(themeModeName(decision.action.target))) {
                stageLocalSource(tool,AgentVisualStep.THEME_CHANGE,
                    stillCurrent = { samePageForFeedback() && currentFence()?.admits(page) == true },
                    invoke = { visualCurrent -> openGuidedTheme(decision.action,tool,visualCurrent) })
            }
            return
        }
        // Ambiguous theme question/request: give concrete steps in chat and offer
        // a work handoff that opens Settings and expands the theme picker without changing it.
        if (ambiguousThemeGuide && tool != null) {
            if (!recordTool(tool,AgentTimelineEvent.PREPARED)) return
            val lead = if (decision is ThemeDecision.Explain && decision.kind != ThemeExplanation.HOW &&
                decision.kind != ThemeExplanation.WHERE) localThemeReply(decision) else null
            val plan = AgentWorkPlan.themeGuide(lead)
            workOffer = LiveWorkOffer(tool,plan) {
                fun current() = samePageForFeedback() && currentFence()?.admits(page) == true &&
                    noSelectedImage() && actualResumed()
                stageLocalSource(tool,AgentVisualStep.OPEN_SETTING_OR_MAP,stillCurrent = ::current) { visible ->
                    if (current() && visible()) openManualShortcut(AppShortcut.ThemeMenu,tool)
                    if (foreground.get()) {
                        recordTool(tool,AgentTimelineEvent.CANCELLED_BEFORE_ATTEMPT)
                        AgentVisualStepOutcome.NOT_APPLIED
                    } else AgentVisualStepOutcome.HANDOFF_REQUESTED
                }
            }
            return
        }
        fun presentThemeReply(): AgentVisualStepOutcome {
        val visualOutcome = AgentVisualStepOutcome.NOT_APPLIED
        if (!samePageForFeedback()) {
            tool?.let { recordTool(it,AgentTimelineEvent.CANCELLED_BEFORE_ATTEMPT) }
            return visualOutcome
        }
        guide.stop()
        var offerSettings = false
        var directManual = false
        fun describe(result:ThemeExecutionResult):String=when(result) {
            is ThemeExecutionResult.Applied -> "已切换到"+themeModeName(result.receipt.actual)+"。"
            is ThemeExecutionResult.AlreadySet -> "当前已经是"+themeModeName(result.mode)+"，没有重复设置。"
            is ThemeExecutionResult.NotApplied -> "本次没有修改主题，当前状态已变化或无法核实。"
            ThemeExecutionResult.Unknown -> "主题切换结果尚未确认，可手动查看外观。不会自动重复操作。"
        }
        val reply = when (decision) {
            is ThemeDecision.AlreadySet -> {
                val result=themeExecutor.confirmAlreadySet(decision.mode,context,::currentFence,actualThemePort)
                tool?.let { recordTool(it,themeResultEvent(result)) }
                describe(result)
            }
            is ThemeDecision.ManualHandoff -> {
                directManual = decision.route.suggestedMode == null && explicitlyOpenThemeSettings(request.text)
                offerSettings = !directManual
                "可在外观设置中手动选择主题。"
            }
            is ThemeDecision.Explain -> {
                offerSettings = decision.manualRoute != null
                localThemeReply(decision)
            }
            else -> localThemeReply(decision)
        }
        if(decision !is ThemeDecision.AlreadySet && !directManual)
            tool?.let { recordTool(it,AgentTimelineEvent.LOCAL_EXPLANATION) }
        if (!samePageForFeedback()) return visualOutcome
        val mayOpen = currentFence()?.admits(page) == true
        // A local theme change is not evidence that a previous cloud action was unsent.
        val previousUnknown = consentState.finished?.let {
            it.kind == ConsentUiFinishKind.UNKNOWN && it.mayHaveDispatched
        } == true
        // Use the real T1 prompt event; the feedback belongs to the resulting new revision.
        writeWorkbenchPrompt("")
        if (input.isNotEmpty() || !themeRouteIdle(launch.images) || currentImages() != launch.images ||
            !sameInputOwner(launch.fence) || !themeNoticeCurrent(launch.fence) ||
            !themeForegroundEpoch.isCurrent(launch.foregroundMark) || !themeAccountCurrent(account,true) ||
            !pageLeaseCurrent(pageLease)) return visualOutcome
        if (previousUnknown) pauseUncertainty = true
        val feedbackScope = currentThemeScope() ?: return visualOutcome
        val actions = if ((offerSettings || directManual) && mayOpen) listOf(AiChatAction(type="app_shortcut",
            target="settings",label="查看外观设置",subtitle="手动选择主题",extra=AppShortcut.ThemeMenu.name)) else emptyList()
        val feedback = LocalThemeFeedback(feedbackScope,account,pageLease,launch.foregroundMark,
            boundary.fence(consentState),currentImages(),DotChatTurn(userText="",reply=reply,actions=actions,
                toolsUsed=listOf("本机主题")),actions.isNotEmpty())
        if (directManual && mayOpen && noThemeSelection(currentImages()) && themeFeedbackCurrent(feedback,true)) {
            try {
                launchAgentHandoff(Intent(ctx,SettingsActivity::class.java),tool)
                latestThemeFeedback = null
                return visualOutcome
            } catch (_: Exception) { /* Keep the exact local handoff card available. */ }
        }
        if(directManual) tool?.let { recordTool(it,AgentTimelineEvent.LOCAL_NOT_APPLIED) }
        latestThemeFeedback = feedback
        return visualOutcome
        }
        presentThemeReply()
    }

    // Actual direct theme tool: use the exact current page lease, no old-task IO or remote fallback.
    fun dispatchThemeAfterAdmission(route: AgentRequestRoute.Legacy, text: String,
        images: ConsentUiImagePresence) {
        if (!syncNotice() || !themeRouteIdle(images) || currentImages() != images) {
            toast(ctx,"当前页面状态未核实，主题未修改。")
            return
        }
        // Clearing a composer changes sessionGeneration. Freeze the request afterwards.
        if (noThemeSelection(images) && input.trim() == text && input.isNotEmpty()) input = ""
        val page = currentThemeScope() ?: return
        val account = currentThemeAccount() ?: return
        val fence = boundary.fence(consentState)
        val lease = capturePageLease() ?: return
        if (!themeNoticeCurrent(fence) || !pageLeaseCurrent(lease)) return
        val request = LegacyDispatchRequest(legacyDispatchSnapshot(),route,text)
        val launch = ThemeLocalLaunch(page,account,themeForegroundEpoch.capture(),fence,images)
        if (themeLaunchCurrent(request,launch) && pageLeaseCurrent(lease))
            handleLocalThemeRequest(request,lease,launch)
    }

    /** A later explicit click must still own the SAME current page lease. */
    fun openThemeFeedback(feedback: LocalThemeFeedback) {
        if (latestThemeFeedback !== feedback || !feedback.manualSettings || !syncNotice() ||
            !noThemeSelection(currentImages()) || !themeFeedbackCurrent(feedback,true)) return
        latestThemeFeedback = null
        launchAgentHandoff(Intent(ctx,SettingsActivity::class.java))
    }

    fun cameraCurrent(card: LiveCameraCard): Boolean {
        if(cameraCard!==card || !syncNotice() || !actualResumed() || !noSelectedImage() ||
            mode!=AiMode.Chat || !pageLeaseCurrent(card.lease) || workJob!=null || busy || actionBusy ||
            presentationFence!==card.context.scope.presentationFence ||
            continuityBoundary!==card.context.scope.continuityBoundary ||
            observedPageNotice()?.reference!==card.context.scope.notice) return false
        val (surface,token)=currentMain() ?: return false
        return surface===card.tool.surface && token===card.tool.token &&
            card.proposal.canOfferHandoff(card.context)
    }

    fun performCameraRecipe(card: LiveCameraCard, visualCurrent: () -> Boolean): AgentVisualStepOutcome {
        if(!cameraCurrent(card) || !visualCurrent()) {
            recordTool(card.tool,AgentTimelineEvent.CANCELLED_BEFORE_ATTEMPT)
            return AgentVisualStepOutcome.NOT_APPLIED
        }
        val registry=AgentCameraLaunchRegistry.process
        // The actual one-shot C0 transfer is created only AFTER visible preparation,
        // not while waiting for a renderer or a cosmetic animation.
        val ticket=registry.prepareClick(card.proposal,cameraCard?.proposal,card.context,admission,
            card.lease,observedPageNotice()) ?: run {
            recordTool(card.tool,AgentTimelineEvent.LOCAL_NOT_APPLIED)
            return AgentVisualStepOutcome.NOT_APPLIED
        }
        if(!recordTool(card.tool,AgentTimelineEvent.LOCAL_ACTION_STARTED) || !cameraCurrent(card) ||
            !visualCurrent() ||
            !registry.authorizeDeparture(ticket,cameraCard?.proposal,card.context,observedPageNotice())) {
            registry.cancel(ticket)
            recordTool(card.tool,AgentTimelineEvent.LOCAL_NOT_APPLIED)
            invalidateCards(true)
            return AgentVisualStepOutcome.NOT_APPLIED
        }
        // Exact deliberate U0 leave has already happened. Clear Q/old visual state
        // on this same main stack before emitting the one opaque Activity extra.
        pendingCamera=ticket
        departAgentSurface(retainCameraDeparture=true)
        val nonce=registry.dispatchAfterDeparture(ticket,observedPageNotice(),card.tool.surface.conversationToken())
        if(nonce==null) {
            cancelPendingCamera()
            recordTool(card.tool,AgentTimelineEvent.HANDOFF_FAILED)
            resumeAgentSurfaceAfterManualBack()
            return AgentVisualStepOutcome.NOT_APPLIED
        }
        try {
            ownerActivity.startActivity(Intent(ownerActivity,CameraActivity::class.java)
                .putExtra(AgentCameraLaunchRegistry.EXTRA_NONCE,nonce))
            // The request to open is not target mount or applied parameters.
            val requested=card.tool.surface.recordCameraHandoffRequested(card.tool.token,card.tool.observation,ticket)
            if(!requested) cancelPendingCamera()
            visualRun=null
            refreshMain()
            return if(requested) AgentVisualStepOutcome.HANDOFF_REQUESTED else AgentVisualStepOutcome.UNKNOWN
        } catch (_:Exception) {
            cancelPendingCamera()
            recordTool(card.tool,AgentTimelineEvent.HANDOFF_FAILED)
            resumeAgentSurfaceAfterManualBack()
            toast(ctx,"暂时无法打开摄影相机。")
            return AgentVisualStepOutcome.UNKNOWN
        }
    }
    fun openCameraRecipe(card: LiveCameraCard) {
        if (sourceStage != null || !cameraCurrent(card)) return
        stageLocalSource(card.tool,AgentVisualStep.CAMERA_OPEN,
            stillCurrent = { cameraCurrent(card) },
            invoke = { visualCurrent -> performCameraRecipe(card,visualCurrent) })
    }

    /** Capture planning uses current actual ordinary page only; no model-proposed
     * authority, old card metadata or other conversation evidence is re-executed. */
    fun tryCameraIntent(raw: String, lease: AgentPageAdmissionLease): Boolean {
        if (!actualResumed() || !noSelectedImage() || mode!=AiMode.Chat || !pageLeaseCurrent(lease)) return false
        val (surface,token)=currentMain() ?: return true
        val notice=observedPageNotice()?.takeIf { it.valid && !it.terminal } ?: return true
        val mainScope=MainAgentScope(token,pageOwner,notice.reference,continuityBoundary,
            presentationFence,requestOrdinal,Any())
        val current=MainIntentContext(mainScope,true,MainAgentSurface.ASSISTANT,MainAgentSource.KNOWN_NONE,
            true,cameraInventory,previousCamera=previousCamera)
        when(val answer=MainAgentIntent.plan(raw,current).decision) {
            is MainIntentDecision.CameraSuggested -> {
                val tool=beginTool(AgentTimelineKind.CAMERA_RECIPE,raw) ?: return true
                if(!answer.proposal.canOfferHandoff(current) || tool.surface!==surface ||
                    tool.token!==token || !pageLeaseCurrent(lease) || !recordTool(tool,AgentTimelineEvent.PREPARED))
                    return true
                input=""
                previousCamera=answer.continuation
                val camera = LiveCameraCard(answer.proposal,current,tool,lease)
                cameraCard = camera
                workOffer = LiveWorkOffer(tool,AgentWorkPlan.camera(answer.proposal.recipe)) {
                    openCameraRecipe(camera)
                }
                return true
            }
            is MainIntentDecision.Clarify -> {
                previousCamera=null
                beginTool(AgentTimelineKind.CAMERA_RECIPE,raw)?.let {
                    recordTool(it,AgentTimelineEvent.LOCAL_EXPLANATION)
                }
                input = ""
                workMessage = when (answer.reason) {
                    RecipeClarification.UNSUPPORTED_CONTROL ->
                        "本次预设使用单拍，快门和 ISO 随光线自动调整。如需手动参数、HDR 或夜景合成，请使用普通相机。"
                    RecipeClarification.CONFLICTING_PREFERENCES ->
                        "这几种偏好无法同时应用。你更想保留哪一种？"
                    else -> "可以再说说想拍的场景、风格或参数吗？"
                }
                return true
            }
            MainIntentDecision.CameraWorkerUnavailable -> {
                previousCamera=null
                workMessage="当前摄影执行入口尚未就绪，本次未打开相机。"
                return true
            }
            is MainIntentDecision.Blocked, MainIntentDecision.PrivacyNotice,
            MainIntentDecision.ExistingSelectedOrWorkbench -> {
                previousCamera=null
                workMessage="当前请求无法安全核验，本次未打开相机。"
                return true
            }
            else -> { previousCamera=null; return false }
        }
    }


    /** No-image ordinary dispatch only with frozen input, route and actual live admission. */
    fun dispatchLegacyAfterAdmission(route: AgentRequestRoute, text: String) {
        if (!syncNotice() || !actualResumed() || !sessionReady || busy || actionBusy || waitingOrdinary.isNotEmpty() ||
            !noSelectedImage()) return
        if (boundary.routeSend(consentState,route,currentImages()) !is ConsentUiSendDecision.LegacyNoImage) return
        val request = LegacyDispatchRequest(legacyDispatchSnapshot(),route,text)
        val fence = boundary.fence(consentState)
        val lease = capturePageLease() ?: return
        if (decideLegacyDispatch(request,legacyDispatchSnapshot(),pageLeaseCurrent(lease),
                readyAndIdle = sessionReady && !busy && !actionBusy) != LegacyDispatchDecision.DISPATCH ||
            !boundary.canDispatchLegacy(consentState,fence,request.route,currentImages(),pageLeaseCurrent(lease))) return
        when (val approved = request.route) {
            is AgentRequestRoute.LegacyPreset -> { previousCamera=null; sendLegacyChat(request.text,lease,approved.preset) }
            is AgentRequestRoute.Legacy -> if (approved.chat && !tryCameraIntent(request.text,lease)) sendLegacyChat(request.text,lease)
            else -> Unit
        }
    }

    /** Waiting admission is for a currently visible ordinary conversation, never Q. */
    fun queueSurfaceReady(): Boolean = sessionReady && actualResumed() && !actionBusy &&
        mode == AiMode.Chat && UserManager.isLoggedIn && noSelectedImage() &&
        consentState.selection === ConsentUiSelection.None && consentState.active == null &&
        consentState.launch == null && consentState.localLaunch == null &&
        workChoice == null && workJob == null && expectedLaunch == null &&
        mainSurface != null && mainToken != null && mainNotice?.same(observedWorkbenchAuth()) == true

    fun queuedPlainRoute(text: String, surface: MainAgentRuntimeBridge.ForegroundSurface,
        token: AgentConversationToken, ordinal: Long): AgentRequestRoute.Legacy? {
        if (!queueSurfaceReady() || mainSurface !== surface || mainToken !== token ||
            !AgentConversationUiProjection.isClearlyInformationalQueueText(text)) return null
        val route = AgentRequestPreflight.route(text,false,true,
            exactPreset = { capturePresetFor(text) },ordinaryShortcut = { appShortcutFor(text) != null })
        if (route !is AgentRequestRoute.Legacy || !route.chat || appShortcutFor(text) != null) return null
        val notice = observedPageNotice()?.takeIf { it.valid && !it.terminal } ?: return null
        val previewPage = currentThemeScope() ?: return null
        val theme = themePlanner.plan(text,ThemeIntentContext(previewPage,ThemeDomain.APP_ACTION,
            false,themeForeground())).decision
        if (theme !== ThemeDecision.NotApplicable) return null
        val scope = MainAgentScope(token,pageOwner,notice.reference,continuityBoundary,
            presentationFence,ordinal,Any())
        val intent = MainAgentIntent.plan(text,MainIntentContext(scope,true,MainAgentSurface.ASSISTANT,
            MainAgentSource.KNOWN_NONE,true,cameraInventory,previousCamera=previousCamera)).decision
        return route.takeIf { intent === MainIntentDecision.OrdinaryQuestion }
    }

    fun enqueueFromComposer(raw: String) {
        val text = raw.trim()
        if (quoteDraft != null || !syncNotice() || !queueSurfaceReady() ||
            (legacyRun == null && waitingOrdinary.isEmpty())) return
        if (waitingOrdinary.size >= 4) {
            toast(ctx,"等待队列已满，已保留草稿")
            return
        }
        if (requestOrdinal >= Long.MAX_VALUE-1) return
        val (surface,token) = currentMain() ?: return
        val lease = capturePageLease() ?: return
        val notice = observedPageNotice()?.takeIf { it.valid && !it.terminal } ?: return
        val ordinal = requestOrdinal + 1
        if (queuedPlainRoute(text,surface,token,ordinal) == null || !pageLeaseCurrent(lease)) {
            toast(ctx,"当前回答中；这条内容请稍后单独发送，草稿已保留")
            return
        }
        val draftFence = presentationFence
        val continuity = continuityBoundary
        val accepted = surface.enqueueOrdinary(token,text) ?: run {
            toast(ctx,"暂时无法加入等待队列，已保留草稿")
            return
        }
        // Ledger mutation can wake the current observer before this call returns.
        // Reconfirm the source before adopting its ticket or touching the composer.
        if (!syncNotice() || !queueSurfaceReady() || mainSurface !== surface || mainToken !== token ||
            AndroidMainAgentRuntime.foregroundSurface(ownerActivity) !== surface ||
            surface.conversationToken() !== token || !pageLeaseCurrent(lease) ||
            observedPageNotice()?.reference !== notice.reference || continuityBoundary !== continuity ||
            requestOrdinal != ordinal-1) {
            surface.cancelQueuedOrdinary(token,accepted)
            refreshMain()
            return
        }
        requestOrdinal = ordinal
        waitingOrdinary = waitingOrdinary + ActualQueuedOrdinary(surface,token,accepted,text,
            lease,notice.reference,continuity,ordinal)
        previousCamera = null
        if (input == raw && presentationFence === draftFence) input = ""
        resetRequestedFor = null
        conversationScroll = AiConversationScrollPolicy.explicitFollow(conversationScroll)
        refreshMain()
    }

    fun drainOrdinary() {
        val next = waitingOrdinary.firstOrNull() ?: return
        // Finish the prior V1 visual response before advancing the accepted queue.
        if (legacyRun != null || busy || replyPresentation != null) return
        if (!syncNotice() || !queueSurfaceReady() || !pageLeaseCurrent(next.lease) ||
            next.surface !== mainSurface || next.token !== mainToken ||
            next.continuity !== continuityBoundary || observedPageNotice()?.reference !== next.notice) {
            cancelWaitingOrdinary()
            refreshMain()
            return
        }
        val route = queuedPlainRoute(next.text,next.surface,next.token,next.ordinal)
        val request = route?.let { LegacyDispatchRequest(legacyDispatchSnapshot(),it,next.text) }
        val fence = boundary.fence(consentState)
        if (route == null || request == null ||
            decideLegacyDispatch(request,legacyDispatchSnapshot(),pageLeaseCurrent(next.lease),
                readyAndIdle = sessionReady && !busy && !actionBusy) != LegacyDispatchDecision.DISPATCH ||
            !boundary.canDispatchLegacy(consentState,fence,route,currentImages(),pageLeaseCurrent(next.lease))) {
            cancelWaitingOrdinary()
            toast(ctx,"等待消息没有发送；请核对后单独发送")
            refreshMain()
            return
        }
        sendLegacyChat(next.text,next.lease,queued=next)
        if (waitingOrdinary.firstOrNull() === next) {
            cancelWaitingOrdinary()
            refreshMain()
        }
    }

    /** Quoted requests are admitted only as idle ordinary informational text.
     * No quote goes through ACK, a waiting queue, MainIntent execution, or Q. */
    fun sendQuoted(raw: String,draft: ActualQuoteDraft) {
        if (raw.isBlank() || input != raw || !syncNotice() || !quoteDraftCurrent(draft)) {
            if (quoteDraft === draft && !quoteDraftCurrent(draft)) quoteDraft = null
            return
        }
        if (busy || actionBusy || legacyRun != null || waitingOrdinary.isNotEmpty() ||
            replyPresentation != null) {
            toast(ctx,"请等待当前回复完成后再发送引用回复")
            return
        }
        if (requestOrdinal >= Long.MAX_VALUE-1 || sourceStage != null || preparedLocalTool != null ||
            cameraCard != null) {
            toast(ctx,"请先完成或取消当前操作，引用草稿已保留")
            return
        }
        val ordinal = requestOrdinal + 1
        val route = queuedPlainRoute(raw,draft.surface,draft.token,ordinal)
        val request = route?.let { LegacyDispatchRequest(legacyDispatchSnapshot(),it,raw) }
        val fence = boundary.fence(consentState)
        if (route == null || request == null ||
            decideLegacyDispatch(request,legacyDispatchSnapshot(),pageLeaseCurrent(draft.lease),
                readyAndIdle = sessionReady && !busy && !actionBusy) != LegacyDispatchDecision.DISPATCH ||
            !boundary.canDispatchLegacy(consentState,fence,route,currentImages(),pageLeaseCurrent(draft.lease)) ||
            !quoteDraftCurrent(draft)) {
            toast(ctx,"引用回复仅支持普通问答；操作、隐私或图片请求请先取消引用，草稿已保留")
            return
        }
        requestOrdinal = ordinal
        sendLegacyChat(raw,draft.lease,quoted=draft)
    }

    /** All typed, quick, and voice text passes private preflight before any cloud decision. */
    fun send(raw: String) {
        quoteDraft?.let { sendQuoted(raw,it); return }
        if (raw.isBlank() || !syncNotice() || !actualResumed() || !sessionReady || busy || actionBusy ||
            waitingOrdinary.isNotEmpty()) return
        if(requestOrdinal>=Long.MAX_VALUE-1 || currentMain()==null) return
        requestOrdinal++
        invalidateCards(false)
        dropLiveHistory()
        // This is an explicit input action, not a busy/stream/layout-triggered follow reset.
        if (mode == AiMode.Chat && noSelectedImage())
            conversationScroll = AiConversationScrollPolicy.explicitFollow(conversationScroll)
        latestThemeFeedback = null
        val lease = capturePageLease() ?: return
        val images = currentImages()
        val route = AgentRequestPreflight.route(raw,!images.definitelyNone,mode == AiMode.Chat,
            exactPreset = { capturePresetFor(raw.trim()) },
            ordinaryShortcut = { appShortcutFor(raw.trim()) != null || AppSettingPlanner.plan(raw.trim()) != null })
        if (!pageLeaseCurrent(lease)) return
        if (route is AgentRequestRoute.Legacy && route.chat && mode == AiMode.Chat &&
            noSelectedImage() && consentState.selection === ConsentUiSelection.None) {
            val main = currentMain()
            val draftFence = presentationFence
            val notice = observedPageNotice()?.reference
            if (main != null && notice != null && pageLeaseCurrent(lease) &&
                main.first.acknowledgeOrdinary(main.second,raw.trim())) {
                // Successful local ACK is consumed, never fall through into an ordinary
                // request. An obsolete wake must not clear another page's draft.
                if (syncNotice() && actualResumed() && mainSurface === main.first &&
                    mainToken === main.second &&
                    AndroidMainAgentRuntime.foregroundSurface(ownerActivity) === main.first &&
                    main.first.conversationToken() === main.second && pageLeaseCurrent(lease) &&
                    observedPageNotice()?.reference === notice && noSelectedImage() &&
                    mode == AiMode.Chat) {
                    previousCamera = null
                    if (input == raw && presentationFence === draftFence) input = ""
                    resetRequestedFor = null
                }
                refreshMain()
                return
            }
        }
        // Explicit privacy is a current-turn local answer, never a mode or stored task.
        // Recognized theme requests are consumed before any remote or selected-image route.
        if (route is AgentRequestRoute.Legacy) {
            val text = raw.trim()
            val previewPage = currentThemeScope() ?: ThemePageScope(themeWorkspaceId,1L)
            val selected = !noThemeSelection(images)
            val preview = themePlanner.plan(text,ThemeIntentContext(previewPage,ThemeDomain.APP_ACTION,
                selected,themeForeground())).decision
            if (handleThemeLocally(text,preview,selected)) {
                previousCamera=null
                dispatchThemeAfterAdmission(route,text,images)
                return
            }
        }
        when (val routed = boundary.routeSend(consentState,route,images)) {
            ConsentUiSendDecision.PrivateNotice -> {
                previousCamera=null
                beginTool(AgentTimelineKind.PRIVACY_NOTICE)?.let { recordTool(it,AgentTimelineEvent.PRIVACY_NOT_SENT) }
                val priorUnknown = consentState.finished?.let { it.kind == ConsentUiFinishKind.UNKNOWN && it.mayHaveDispatched } == true ||
                    consentState.active?.stage is ConsentUiOperationStage.Executing
                writeWorkbenchPrompt("")
                if (priorUnknown) pauseUncertainty = true
                workMessage = "已保留你的隐私或画面保护要求。本次不发送内容；可使用本地编辑，或重新说明拍摄需求。"
            }
            is ConsentUiSendDecision.LegacyNoImage -> dispatchLegacyAfterAdmission(routed.route,raw.trim())
            ConsentUiSendDecision.SelectPhoto -> workMessage = "请先选择需要处理的本机照片。"
            ConsentUiSendDecision.ReselectForCloud -> workMessage =
                "本机预览不会联网。云端操作请重新可信选图，或移除图片后普通聊天。"
            ConsentUiSendDecision.WorkChoice, ConsentUiSendDecision.ConfirmTextOnly -> {
                previousCamera=null
                // The selected prompt is frozen exactly as written, not trimmed/rebuilt from history.
                writeWorkbenchPrompt(raw)
                val fence = boundary.fence(consentState)
                if (routed === ConsentUiSendDecision.WorkChoice) workChoice = WorkbenchChoice(fence,raw)
                else startConsentOperation(ConsentPageRequest.TEXT_ONLY,raw,fence)
            }
            ConsentUiSendDecision.Blocked -> Unit
        }
    }

    LaunchedEffect(waitingOrdinary.firstOrNull()?.observation,legacyRun,busy,
        replyPresentation == null,mainSurface,mainToken) {
        drainOrdinary()
    }

    LaunchedEffect(editorCelebrationDisplay) {
        val expected = editorCelebrationDisplay ?: return@LaunchedEffect
        snapshotFlow { editorPreviewVisible() }.collect { visible ->
            if (visible && editorCelebrationDisplay === expected) maybeClaimEditorCelebration(expected)
        }
    }

    val aiBackdrop = rememberLayerBackdrop()
    val colors = AppColor
    val renderedFence = boundary.fence(consentState)
    val renderedSelection = selectedLocalUri

    fun currentVisibleStream(): DotChatTurn? = streamingTurn?.takeIf {
        noSelectedImage() &&
            AiConversationKeys.renderStream(streamingSlot, chatTurns.size)
    }
    fun currentVisibleFeedback(): LocalThemeFeedback? =
        latestThemeFeedback?.takeIf { themeFeedbackCurrent(it, false) }

    fun presentedReply(turn: DotChatTurn, slot: Int, terminal: Boolean): String? {
        val active = replyPresentation ?: return null
        return if (active.terminal == terminal && active.ticket.slot == slot &&
            active.raw == turn.reply && active.requiresVisibleOverride && presentationCurrent(active)) active.visible else null
    }

    val presentationTicketNow = replyPresentation?.ticket
    val presentationBacklog = replyPresentation?.hasBacklog == true
    LaunchedEffect(presentationTicketNow,presentationBacklog) {
        val expected = presentationTicketNow ?: return@LaunchedEffect
        while (true) {
            val active = replyPresentation?.takeIf { it.ticket === expected } ?: break
            if (!presentationCurrent(active)) { clearReplyPresentation(); break }
            if (!active.hasBacklog) {
                if (active.terminal) clearReplyPresentation()
                break
            }
            if (!pacedMotionAllowed()) {
                replyPresentation = ChatPresentationState.flush(active,expected)
                if (active.terminal) clearReplyPresentation()
                break
            }
            delay(ChatPresentationState.TICK_MS)
            val latest = replyPresentation?.takeIf { it.ticket === expected } ?: break
            if (!presentationCurrent(latest)) { clearReplyPresentation(); break }
            val next = ChatPresentationState.tick(latest,expected,SystemClock.elapsedRealtime(),pacedMotionAllowed())
            replyPresentation = next
            if (next.terminal && !next.hasBacklog) { clearReplyPresentation(); break }
        }
    }

    fun currentRows(): List<AgentConversationUiRow> {
        val notice=mainNotice ?: return emptyList()
        if(!notice.same(observedWorkbenchAuth())) return emptyList()
        val live=liveOrdinary
        val raw=chatTurns.lastOrNull() ?: currentVisibleStream()
        val payload=if(live!=null && raw!=null && actualResumed() && mainSurface===live.surface)
            AgentLiveOrdinaryRow(live.token,live.surface,live.observation.entryId,raw,
                presentedReply(raw,0,chatTurns.lastOrNull()===raw)) else null
        return AgentConversationUiProjection.rows(mainSnapshot,mainToken,
            mainSurface.takeIf { actualResumed() },payload)
    }
    fun selectDisplayedQuote(expected: AgentVisibleQuoteTarget,renderedToken: AgentConversationToken?,
                             renderedSurface: MainAgentRuntimeBridge.ForegroundSurface?) {
        if (!syncNotice() || !actualResumed() || !sessionReady || mode != AiMode.Chat ||
            !UserManager.isLoggedIn || !noSelectedImage() || consentState.selection !== ConsentUiSelection.None ||
            consentState.active != null || workChoice != null || workJob != null || expectedLaunch != null)
            return
        val (surface,token) = currentMain() ?: return
        if (surface !== renderedSurface || token !== renderedToken) return
        val row = currentRows().singleOrNull { it.entry.id == expected.entryId } ?: return
        val actual = AgentConversationUiProjection.quoteTarget(row,expected.role) ?: return
        if (actual.messageId != expected.messageId || actual.displayedText != expected.displayedText) return
        val lease = capturePageLease() ?: return
        val notice = observedPageNotice()?.takeIf { it.valid && !it.terminal } ?: return
        val snapshot = surface.conversationSnapshot(token) ?: return
        val selected = MainAgentPresentation.selectQuote(snapshot,actual.entryId,actual.messageId,
            actual.role,actual.displayedText) ?: return
        if (mainSurface !== surface || mainToken !== token || !pageLeaseCurrent(lease) ||
            observedPageNotice()?.reference !== notice.reference) return
        invalidateCards(false)
        workOpen = false
        quoteDraft = ActualQuoteDraft(surface,token,selected,lease,notice.reference,continuityBoundary)
        AppHaptics.lightTap(view)
    }
    fun currentTailIndex(): Int? {
        if (!ordinaryChatSurface()) return null
        val count=currentRows().size
        return AiConversationScrollPolicy.tailIndex(count,false,
            count==0 && !busy,pauseUncertainty,workMessage.isNotBlank(),
            false,currentVisibleFeedback()!=null)
    }
    fun scrollFence(): AiConversationScrollFence? {
        val mark = consentState.auth ?: return null
        if (!ordinaryChatSurface() || !sessionReady || !actualResumed() ||
            !mark.same(observedWorkbenchAuth())) return null
        return AiConversationScrollFence(conversationScroll.historyEpoch, sessionGeneration,
            boundary.fence(consentState).revision, mark.sequence)
    }
    fun hasChatContent(): Boolean =
        currentRows().isNotEmpty() || currentVisibleFeedback()!=null || workMessage.isNotBlank() || pauseUncertainty

    val renderedRows=currentRows()
    var dismissedHint by remember(mainToken) { mutableStateOf<Any?>(null) }
    val activeOffer = workOffer?.takeIf { offer ->
        val tool = offer.tool
        actualResumed() && tool.surface === mainSurface && tool.token === mainToken &&
            noSelectedImage() && quoteDraft == null && renderedRows.any {
                it.entry.id == tool.observation.entryId && it.entry.stage == AgentTimelineStage.PREPARED
            }
    }
    fun dismissOffer(offer: LiveWorkOffer) {
        if (workOffer !== offer) return
        val wasRunning = sourceStage != null
        invalidateCards(false)
        workOpen = false
        if (!wasRunning) recordTool(offer.tool,AgentTimelineEvent.CANCELLED_BEFORE_ATTEMPT)
        else refreshMain()
    }
    fun confirmOffer(offer: LiveWorkOffer) {
        if (!workOpen || sourceStage != null || workOffer !== offer ||
            !syncNotice() || !actualResumed() || !noSelectedImage() || busy || actionBusy ||
            workJob != null || quoteDraft != null || consentState.active != null ||
            capturePageLease() == null || workOffer !== offer) return
        val tool = offer.tool
        val (surface,token) = currentMain() ?: return
        val current = surface.conversationSnapshot(token)
        if (surface !== tool.surface || token !== tool.token || workOffer !== offer ||
            !offer.confirmation.claim(workOpen,current)) return
        AppHaptics.confirm(view)
        offer.launch()
        if (sourceStage == null && workOffer === offer) dismissOffer(offer)
    }
    LaunchedEffect(activeOffer) {
        if (activeOffer != null && activeOffer === workOffer) {
            focusManager.clearFocus()
            val ids = renderedRows.mapTo(mutableSetOf()) { it.entry.id }
            localAnswers.keys.filterNot { it in ids }.forEach { localAnswers.remove(it) }
            localAnswers[activeOffer.tool.observation.entryId] = activeOffer.plan.answer
        }
    }
    BackHandler(enabled = workOpen && guide.visit == null) {
        if (sourceStage != null) activeOffer?.let(::dismissOffer)
        else workOpen = false
    }
    val renderedQuoteToken = mainToken
    val renderedQuoteSurface = mainSurface
    val renderedQuote = quoteDraft?.takeIf { quoteDraftCurrent(it) }
    LaunchedEffect(quoteDraft,renderedQuote) {
        val selected = quoteDraft ?: return@LaunchedEffect
        if (renderedQuote == null && !quoteDraftCurrent(selected) && quoteDraft === selected)
            quoteDraft = null
    }
    // Preparation is admitted from the actual live tool projection, never a historical
    // PREPARED row. The run is stable for this exact staged observation across frames.
    val stagedForVisual = sourceStage
    val prepRun = remember(stagedForVisual) {
        stagedForVisual?.tool?.let {
            AgentActionVisualRun.preparation(it.surface,it.token,it.kind,it.observation)
        }
    }
    val prepEntry = stagedForVisual?.tool?.takeIf {
        actualResumed() && it.surface === mainSurface && it.token === mainToken
    }?.let { it.surface.activeLocalToolEntry(it.token,it.observation) }
    val visualState=AgentActionVisualBoundary.current(prepRun,mainSurface,mainToken,actualResumed(),prepEntry)
        ?: AgentActionVisualBoundary.current(visualRun?.takeUnless { it.kind == AgentTimelineKind.ORDINARY },
            mainSurface,mainToken,actualResumed(),
            renderedRows.firstOrNull { it.entry.id==visualRun?.entryId }?.entry)
    val renderedTailIndex = currentTailIndex()
    // Capture the namespace for this item provider, never a mutable key closure over the next epoch.
    val renderedConversationEpoch = conversationScroll.historyEpoch
    // Raw snapshots may arrive more often than the actual bubble changes.
    val displayedStreamForScroll = currentVisibleStream()?.let { actual ->
        val visible = streamingSlot?.let { presentedReply(actual,it,false) }
        if (visible == null) actual else actual.copy(reply = visible)
    }
    LaunchedEffect(conversationScroll, renderedTailIndex, layoutCount, mainSnapshot, displayedStreamForScroll,
        cameraCard, preparedLocalTurn, latestThemeFeedback, replyPresentation?.visible, dockHeight, topHeight, sessionReady, mode,
        consentState, sessionGeneration, dragging, unownedScrolling, tailAtEnd) {
        val ticket = AiConversationScrollPolicy.schedule(conversationScroll, scrollFence(),
            currentTailIndex(), hasChatContent(), dragging, listState.isScrollInProgress,
            actualConversationTail()) ?: return@LaunchedEffect
        // Wait for the new lazy layout; a new user drag, scope change or list shape can
        // invalidate this request while suspended. Never apply a stale item count.
        withFrameNanos { }
        fun stillCurrent() = AiConversationScrollPolicy.canApply(ticket, conversationScroll,
            scrollFence(), currentTailIndex(), listState.layoutInfo.totalItemsCount, dragging,
            listState.isScrollInProgress, actualConversationTail())
        if (!stillCurrent()) return@LaunchedEffect
        automaticScrollTicket = ticket
        try {
            // Last stable sentinel, not the top of the last (potentially very long) reply.
            // Default scroll priority: a real user drag can still cancel the mutation.
            if (stillCurrent()) listState.scrollToItem(ticket.tailIndex)
        } finally {
            if (automaticScrollTicket === ticket) automaticScrollTicket = null
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(AppColor.background)
    ) {
        // 关键：**渐变底色和列表一起**录进 backdrop。
        // 只录列表的话，底部栏采样到的是一片空白，玻璃就"透不到颜色"了。
        Box(
            Modifier
                .fillMaxSize()
                .layerBackdrop(aiBackdrop)
        ) {
            // GPU 流体极光动态背景（AI 专属强化版）：多色域扭曲流光 + 极光焦散丝带，处理时自动提速增亮
            DynamicAmbientBackground(
                style = AmbientStyle.AiHero,
                energetic = busy,
                modifier = Modifier.fillMaxSize()
            )

            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().padding(top = topHeight, bottom = dockHeight)
                    .nestedScroll(conversationNestedScroll).clipToBounds(),
                contentPadding = PaddingValues(horizontal = Space.l, vertical = Space.m),
                verticalArrangement = Arrangement.spacedBy(Space.m)
            ) {
                if (!noSelectedImage() || workChoice != null || consentState.active != null || consentState.finished != null) {
                    item(key=EDITOR_PREVIEW_ITEM_KEY) {
                        val renderedEditor = editorCelebrationDisplay?.takeIf {
                            it.uri == renderedSelection && it.selection === consentState.selection
                        }
                        WorkbenchSourcePanel(
                            model = displayModel,
                            previewIdentity = renderedEditor,
                            onPreviewMount = renderedEditor?.let { exact -> { coordinates: LayoutCoordinates? ->
                                if (editorCelebrationDisplay === exact) {
                                    editorMounted = coordinates?.let { EditorCelebrationMount(exact,it) }
                                    if (coordinates != null) maybeClaimEditorCelebration(exact)
                                }
                            } },
                            onPreviewSettled = renderedEditor?.let { exact -> { decoded: Boolean ->
                                if (editorCelebrationDisplay === exact) {
                                    if (!decoded) clearEditorCelebration()
                                    else {
                                        editorDecoded = exact
                                        maybeClaimEditorCelebration(exact)
                                    }
                                }
                            } },
                            historical = hasImage && displayModel == null && consentState.selection !is ConsentUiSelection.AcceptedRemote,
                            accepted = consentState.selection is ConsentUiSelection.AcceptedRemote,
                            localOnly = consentState.selection is ConsentUiSelection.LocalPreviewOnly,
                            enabled = !busy && !workBusy && !actionBusy && expectedLaunch == null,
                            onPick = {
                                if (boundary.current(consentState,renderedFence)) launchWorkbenchSelection(ConsentFreshSelectionRoute.PICKER)
                            },
                            onLocalEdit = {
                                if (boundary.current(consentState,renderedFence) && selectedLocalUri == renderedSelection)
                                    openSelectedInLocalEditor()
                            },
                            onPublishLocal = {
                                if (boundary.current(consentState,renderedFence) && selectedLocalUri == renderedSelection)
                                    publishSelectedLocal()
                            },
                            onClear = {
                                if (syncNotice() && actualResumed() &&
                                    boundary.current(consentState,renderedFence)) {
                                    clearSelectedWorkbench()
                                    input = ""
                                }
                            }
                        )
                    }
                    expectedLaunch?.let { pending -> item {
                        TextButton(onClick = { cancelPendingSelection(pending) },enabled = !workBusy) {
                            Text("取消本次选图")
                        }
                    } }
                    workChoice?.let { choice ->
                        item {
                            val canCloud = consentState.selection is ConsentUiSelection.Fresh ||
                                consentState.selection is ConsentUiSelection.AcceptedRemote
                            WorkbenchChoicePanel(
                                localAvailable = selectedLocalUri != null,
                                cloudAvailable = canCloud && consentState.auth?.available == true,
                                onLocal = {
                                    if (boundary.current(consentState,choice.fence) && input == choice.raw)
                                        openSelectedInLocalEditor()
                                },
                                onCloud = {
                                    if (boundary.current(consentState,choice.fence) && input == choice.raw)
                                        startConsentOperation(ConsentPageRequest.EDIT,choice.raw,choice.fence)
                                },
                                onReselect = {
                                    if (boundary.current(consentState,choice.fence) && input == choice.raw)
                                        launchWorkbenchSelection(ConsentFreshSelectionRoute.PICKER)
                                }
                            )
                        }
                    }
                    consentState.active?.let { op ->
                        item {
                            when (val stage = op.stage) {
                                is ConsentUiOperationStage.Card -> WorkbenchConfirmationPanel(
                                    card = stage.card,
                                    preview = workPreview?.takeIf { it.card === stage.card },
                                    canApprove = !workBusy && boundary.canApprove(consentState,op.ticket,input,stage.card,
                                        workPreview?.takeIf { it.card === stage.card }?.displayIdentity),
                                    onPreviewDisplayed = ::previewWasDisplayed,
                                    onApprove = { approveCurrentConsent(stage.card) },
                                    onCancel = { cancelCurrentConsent(op.ticket,stage.card) }
                                )
                                else -> Column {
                                    val label = when (op.stage) {
                                        is ConsentUiOperationStage.Preparing -> "正在本机生成待确认 JPEG，尚未发送"
                                        is ConsentUiOperationStage.Executing -> when (workPhase) {
                                            RemoteConsentPhase.UPLOAD -> "正在上传已确认的 JPEG"
                                            RemoteConsentPhase.EDIT -> "正在执行已确认的即梦精修"
                                            RemoteConsentPhase.TEXT_ONLY -> "正在处理本次已确认文字"
                                            else -> "正在执行已确认操作"
                                        }
                                        else -> "正在核对本次操作"
                                    }
                                    AiBusyCard(label)
                                    val handle = when (stage) {
                                        is ConsentUiOperationStage.Preparing -> stage.handle
                                        is ConsentUiOperationStage.Approved -> stage.handle
                                        is ConsentUiOperationStage.Executing -> stage.handle
                                        else -> stage
                                    }
                                    TextButton(onClick = { cancelCurrentConsent(op.ticket,handle) }) { Text("停止本次操作") }
                                }
                            }
                        }
                    }
                    consentState.finished?.let { result -> item { WorkbenchFinishedPanel(result) } }
                } else if (mode == AiMode.Chat) {
                    if (renderedRows.isEmpty() && !busy) {
                        item(key=AiConversationKeys.empty(renderedConversationEpoch)) {
                            DotChatEmptyHero(username=UserManager.username,locationLabel="",
                                onQuickPrompt={ prompt -> if(boundary.current(consentState,renderedFence)) send(prompt) })
                        }
                    }
                    items(renderedRows,key={ it.key(renderedConversationEpoch) }) { row ->
                        val entry=row.entry
                        entry.userText?.let {
                            entry.quote?.let { quoted -> QuoteReplyChip(quoted,modifier=Modifier.fillMaxWidth()) }
                            val target=AgentConversationUiProjection.quoteTarget(row,AgentSessionMessageRole.USER)
                            TurnUserBubble(it,acknowledged = row.acknowledged,modifier=Modifier,
                                onReplyLongPress=target?.let { source ->
                                    { selectDisplayedQuote(source,renderedQuoteToken,renderedQuoteSurface) }
                                })
                        }
                        val live=row.liveTurn
                        if(live!=null) {
                            val activeRun = liveOrdinary
                            val terminal=entry.stage==AgentTimelineStage.COMPLETED ||
                                entry.stage==AgentTimelineStage.RESULT_REPORTED
                            DotChatAiBlock(if (live.actions.isEmpty() && live.toolsUsed.isEmpty()) live
                                else live.copy(actions=emptyList(),toolsUsed=emptyList()),
                                displayReply=row.displayReply,
                                progress=if(terminal) null else status,
                                animateNewParagraph=!terminal && row.displayReply!=null &&
                                    conversationScroll.following && pacedMotionAllowed(),
                                onReplyLongPress=AgentConversationUiProjection.quoteTarget(row,AgentSessionMessageRole.ASSISTANT)
                                    ?.let { source -> { selectDisplayedQuote(source,renderedQuoteToken,renderedQuoteSurface) } },
                                onActionClick={},
                                onSpotClick={ spot ->
                                    if(entry.quote==null && terminal && activeRun!=null && liveOrdinary===activeRun &&
                                        mainToken===activeRun.token && mainSurface===activeRun.surface &&
                                        activeRun.observation.entryId==entry.id && chatTurns.lastOrNull()===live &&
                                        syncNotice() && actualResumed() && noSelectedImage() &&
                                        boundary.current(consentState,renderedFence) && live.nearbySpots.any { it===spot }) {
                                        AppHaptics.tap(view)
                                        guide.stop()
                                        val id=spot.post_id
                                        val destination=if(id!=null && id>0) FeedPostDetailActivity.intent(ctx,id)
                                            else Intent(ctx,FeedSearchActivity::class.java).putExtra("query",spot.name)
                                        launchAgentHandoff(destination)
                                    }
                                })
                        } else entry.assistantText?.let { text ->
                            DotChatAiBlock(DotChatTurn(entry.userText.orEmpty(),text),
                                onActionClick={},onSpotClick={},
                                onReplyLongPress=AgentConversationUiProjection.quoteTarget(row,AgentSessionMessageRole.ASSISTANT)
                                    ?.let { source -> { selectDisplayedQuote(source,renderedQuoteToken,renderedQuoteSurface) } })
                        }
                        if (live == null && entry.assistantText == null) {
                            val hasFeedback = entry.kind == AgentTimelineKind.THEME &&
                                entry.id == renderedRows.lastOrNull()?.entry?.id && currentVisibleFeedback() != null
                            val answer = if (hasFeedback) null else activeOffer?.takeIf {
                                it.tool.observation.entryId == entry.id
                            }?.plan?.answer ?: entry.chatReceipt() ?: localAnswers[entry.id]
                            if (!answer.isNullOrBlank())
                                DotChatAiBlock(DotChatTurn("",answer),onActionClick={},onSpotClick={})
                        }
                    }
                } else {
                    item {
                        AiEmptyHero(hasImage = false,
                            onPickImage = { if (boundary.current(consentState,renderedFence))
                                launchWorkbenchSelection(ConsentFreshSelectionRoute.PICKER) },
                            onQuickPrompt = { prompt -> if (boundary.current(consentState,renderedFence)) send(prompt) })
                    }
                }
                if (pauseUncertainty)
                    item(key = "ai_uncertainty_" + renderedConversationEpoch) {
                        Text("上一次联网操作已停止；已经发送的请求可能仍产生费用，不会自动重试。",
                            color = AppColor.accent,fontSize = FontSize.label)
                    }
                if (workMessage.isNotBlank())
                    item(key = "ai_work_message_" + renderedConversationEpoch) {
                        Text(workMessage,color = AppColor.textSecondary,fontSize = FontSize.label)
                    }
                currentVisibleFeedback()?.let { feedback ->
                    item(key = AiConversationKeys.feedback(renderedConversationEpoch)) {
                        DotChatAiBlock(feedback.turn.copy(actions=emptyList(),toolsUsed=emptyList()),
                            onActionClick={},onSpotClick={})
                    }
                }
                if (ordinaryChatSurface())
                    item(key = AiConversationKeys.TAIL) { Spacer(Modifier.height(1.dp)) }
            }
        }
        if (ordinaryChatSurface() && !conversationScroll.following && !conversationScroll.terminal &&
            !tailAtEnd && hasChatContent()) {
            TextButton(
                onClick = {
                    if (scrollFence() != null)
                        conversationScroll = AiConversationScrollPolicy.explicitFollow(conversationScroll)
                },
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = dockHeight + Space.s)
            ) { Text("回到底", color = AppColor.accent, fontSize = FontSize.label) }
        }

        AiTopBar(
            onBack = onBack,
            working = busy || workBusy,
            onReset = { if (canResetMode()) resetRequestedFor = currentResetToken() },
            mode = mode,
            canReset = canReset,
            modifier = Modifier.align(Alignment.TopCenter).onSizeChanged {
                topHeight = with(density) { it.height.toDp() }
            }
        )

        resetRequestedFor?.let { requestedToken ->
            val confirmAllowed = canConfirmAiReset(requestedToken, currentResetToken(), canReset)
            val isChat = requestedToken.mode == AiMode.Chat
            AlertDialog(
                onDismissRequest = { resetRequestedFor = null },
                title = { Text(if (isChat) "新建对话？" else "重置当前修图任务？") },
                text = {
                    Text(
                        if (!confirmAllowed) "会话已变化或暂不可重置，请取消后重新打开确认。"
                        else if (isChat) "当前摄影对话、记忆和未发送的输入将被清空。"
                        else "当前修图会话的预览、编辑历史和未发送的输入将被清空。"
                    )
                },
                confirmButton = {
                    TextButton(
                        enabled = confirmAllowed,
                        onClick = {
                            val pending = resetRequestedFor
                            resetRequestedFor = null
                            if (canConfirmAiReset(pending, currentResetToken(), canResetMode())) {
                                AppHaptics.confirm(view)
                                resetCurrentMode()
                            } else {
                                toast(ctx, "会话已变化，请重新确认。")
                            }
                        }
                    ) {
                        Text(if (isChat) "新建对话" else "重置任务")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { resetRequestedFor = null }) { Text("取消") }
                }
            )
        }

        val dockModifier = Modifier.align(Alignment.BottomCenter).onSizeChanged {
            dockHeight = with(density) { it.height.toDp() }
        }
            AiInputDock(
                backdrop = aiBackdrop,
                guide = guide,
                modifier = dockModifier,
                mode = if (workOpen) AiMode.Task else mode,
                workSelected = workOpen,
                running = sourceStage != null,
                onModeChange = { tab ->
                    if (!busy && !workBusy && boundary.current(consentState,renderedFence)) {
                        if (tab == AiMode.Chat && sourceStage != null) activeOffer?.let(::dismissOffer)
                        else if (noSelectedImage() && mode == AiMode.Chat && quoteDraft == null) {
                            // The tab is a projection of the current chat. Only a real photo
                            // edit switches the workbench consent mode and invalidates its draft.
                            workOpen = tab == AiMode.Task
                            if (workOpen) focusManager.clearFocus()
                        } else if (mode != tab) writeWorkbenchMode(tab)
                    }
                },
                value = input,
                onValueChange = { if (sameInputOwner(renderedFence)) writeWorkbenchPrompt(it) },
                busy = busy || workBusy || waitingOrdinary.isNotEmpty(),
                canQueueOrdinary = quoteDraft == null && queueSurfaceReady() &&
                    (legacyRun != null || waitingOrdinary.isNotEmpty()),
                quote = renderedQuote?.selection?.quote,
                onClearQuote = { if (quoteDraft === renderedQuote) quoteDraft = null },
                needLogin = needLogin,
                pickedModel = displayModel,
                selectedImagePresent = hasImage,
                allowVoice = sourceStage == null && quoteDraft == null && sessionReady && noSelectedImage() && actualResumed(),
                canStartVoice = { sourceStage == null && syncNotice() && actualResumed() && sameInputOwner(renderedFence) &&
                    noSelectedImage() && !busy },
                onVoiceValue = { value ->
                    if (syncNotice() && actualResumed() && sameInputOwner(renderedFence) &&
                        noSelectedImage()) writeWorkbenchPrompt(value)
                },
                onPickImage = {
                    if (sourceStage == null && boundary.current(consentState,renderedFence)) {
                        if (workOpen && mode == AiMode.Chat) writeWorkbenchMode(AiMode.Task)
                        launchWorkbenchSelection(ConsentFreshSelectionRoute.PICKER)
                    }
                },
                onClearImage = {
                    if (syncNotice() && actualResumed() &&
                        boundary.current(consentState,renderedFence)) {
                        clearSelectedWorkbench()
                        input = ""
                                }
                },
                onSend = { if (boundary.current(consentState,renderedFence)) {
                    if (quoteDraft != null) {
                        if (legacyRun == null && waitingOrdinary.isEmpty()) send(input)
                    } else if (legacyRun != null || waitingOrdinary.isNotEmpty()) enqueueFromComposer(input)
                    else send(input)
                } },
                onLogin = {
                    if (syncNotice() && actualResumed())
                        launchAgentHandoff(Intent(ctx, LoginActivity::class.java),celebrateAuth=true)
                },
                workContent = {
                    val latest = renderedRows.lastOrNull()
                    val live = latest?.liveTurn
                    val activeRun = liveOrdinary
                    val feedback = currentVisibleFeedback()?.takeIf { it.manualSettings }
                    val actions = live?.actions.orEmpty().takeIf {
                        latest != null && latest.entry.quote == null && activeRun != null &&
                            latest.entry.id == activeRun.observation.entryId &&
                            latest.entry.stage in setOf(AgentTimelineStage.COMPLETED,AgentTimelineStage.RESULT_REPORTED)
                    }.orEmpty()
                    val hint = activeOffer?.plan?.title ?: feedback?.turn?.actions?.firstOrNull()?.label
                        ?: actions.firstOrNull()?.label
                    when {
                        !workOpen && hint != null && quoteDraft == null && noSelectedImage() &&
                            (activeOffer != null || dismissedHint !== (feedback ?: activeRun)) ->
                            AgentWorkHint(hint,onOpen = {
                                if (actualResumed() && boundary.current(consentState,renderedFence)) {
                                    focusManager.clearFocus()
                                    workOpen = true
                                }
                            },onDismiss = {
                                if (activeOffer != null) dismissOffer(activeOffer)
                                else dismissedHint = feedback ?: activeRun
                            })
                        workOpen && activeOffer != null -> AgentWorkPanel(
                            activeOffer.plan,sourceStage != null,
                            Modifier.agentVisualAnchor(stagedVisualHost,AgentVisualTarget.COMMAND_CARD,
                                activeOffer.tool.observation),
                            onConfirm = { confirmOffer(activeOffer) },onCancel = { dismissOffer(activeOffer) })
                        workOpen && feedback != null -> TextButton(onClick = {
                            if (workOpen) openThemeFeedback(feedback)
                        }) { Text("前往外观设置",color = AppColor.accent) }
                        workOpen && actions.isNotEmpty() && live != null && activeRun != null ->
                            Column(Modifier.fillMaxWidth().heightIn(max = 172.dp).verticalScroll(rememberScrollState())) {
                                actions.forEach { action ->
                                    ChatActionCard(action) {
                                        if (workOpen && liveOrdinary === activeRun && mainToken === activeRun.token &&
                                            mainSurface === activeRun.surface && chatTurns.lastOrNull() === live &&
                                            boundary.current(consentState,renderedFence) && live.actions.any { it === action })
                                            handleChatAction(action)
                                    }
                                }
                            }
                        workOpen && latest != null && latest.entry.kind != AgentTimelineKind.ORDINARY &&
                            !latest.acknowledged && latest.entry.stage != AgentTimelineStage.PREPARED ->
                            AgentActionTimelineSteps(latest.entry,Modifier.heightIn(max = 156.dp)
                                .verticalScroll(rememberScrollState()).padding(bottom = 8.dp))
                        workOpen -> Text("说出想调整的设置或拍摄风格，也可以添加照片修图。",
                            Modifier.padding(bottom = 10.dp),color = AppColor.textSecondary,fontSize = 13.sp)
                    }
                }
            )
        GuideHost(guide,::closeManualGuide)
        AgentActionVisualOverlay(visualState,reducedMotion=!pacedMotionAllowed(),
            modifier=Modifier.matchParentSize(),stagedHost=stagedVisualHost)
        SuccessCelebrationOverlay(editorCelebrationPulse,reducedMotion=!pacedMotionAllowed(),
            modifier=Modifier.matchParentSize())

    }
}

// ============================================================
// 顶栏
// ============================================================

@Composable
private fun WorkbenchSourcePanel(
    model: String?, historical: Boolean, accepted: Boolean, localOnly: Boolean, enabled: Boolean,
    onPick: () -> Unit, onLocalEdit: () -> Unit, onPublishLocal: () -> Unit, onClear: () -> Unit,
    previewIdentity: Any? = null, onPreviewMount: ((LayoutCoordinates?) -> Unit)? = null,
    onPreviewSettled: ((Boolean) -> Unit)? = null
) {
    Surface(shape = RoundedCornerShape(Radius.l),color = AppColor.surfaceRaised,
        modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(Space.l),verticalArrangement = Arrangement.spacedBy(Space.s)) {
            Text("照片工作台",fontWeight = FontWeight.SemiBold,color = AppColor.textPrimary,fontSize = FontSize.body)
            when {
                model != null -> {
                    DisposableEffect(model,previewIdentity) {
                        onDispose { onPreviewMount?.invoke(null) }
                    }
                    MosaicImage(model = model,contentDescription = "当前本机照片预览",contentScale = ContentScale.Fit,
                        onSettled = onPreviewSettled,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 230.dp)
                            .clip(RoundedCornerShape(Radius.m)).onGloballyPositioned { coordinates ->
                                onPreviewMount?.invoke(coordinates.takeIf { it.isAttached })
                            })
                    Text(if (localOnly) "仅本机预览。云端操作需重新可信选图。"
                        else "本机原图预览。联网前将展示真正待发送的处理后 JPEG。",
                        color = AppColor.textSecondary,fontSize = FontSize.label)
                }
                accepted -> Text("当前服务端精修结果已确认。本版尚未接入安全成片查看、保存或下载。",
                    color = AppColor.textSecondary,fontSize = FontSize.label)
                historical -> Text("历史或外部选图未取得当前授权。不会打开旧图片地址；可重新选图。",
                    color = AppColor.textSecondary,fontSize = FontSize.label)
                else -> Text("正在等待当前选图。",color = AppColor.textSecondary,fontSize = FontSize.label)
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = onPick,enabled = enabled) { Text("重新选图") }
                TextButton(onClick = onClear,enabled = enabled) { Text("移除选图") }
            }
            if (model != null) Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = onLocalEdit,enabled = enabled) { Text("本机专业编辑") }
                TextButton(onClick = onPublishLocal,enabled = enabled) { Text("去发布本机照片") }
            }
        }
    }
}

@Composable
private fun WorkbenchChoicePanel(localAvailable: Boolean, cloudAvailable: Boolean,
    onLocal: () -> Unit,onCloud: () -> Unit,onReselect: () -> Unit) {
    Surface(shape = RoundedCornerShape(Radius.l),color = AppColor.surfaceRaised,modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(Space.l),verticalArrangement = Arrangement.spacedBy(Space.s)) {
            Text("选择本次处理方式",fontWeight = FontWeight.SemiBold,color = AppColor.textPrimary)
            Text("选择不会自动联网或发布。",color = AppColor.textSecondary,fontSize = FontSize.label)
            if (localAvailable) TextButton(onClick = onLocal) { Text("本机专业编辑（手动调整）") }
            if (cloudAvailable) TextButton(onClick = onCloud) { Text("即梦云端精修 · 先预览并确认") }
            else TextButton(onClick = onReselect) { Text("重新可信选择照片后使用云端功能") }
        }
    }
}

@Composable
private fun WorkbenchConfirmationPanel(card: ConsentPendingCard, preview: WorkbenchPreview?, canApprove: Boolean,
    onPreviewDisplayed: (WorkbenchPreview) -> Unit,onApprove: () -> Unit,onCancel: () -> Unit) {
    Surface(shape = RoundedCornerShape(Radius.l),color = AppColor.surfaceRaised,modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(Space.l),verticalArrangement = Arrangement.spacedBy(Space.s)) {
            Text(if (card.request == ConsentPageRequest.TEXT_ONLY) "仅本次文字联网确认" else "即梦云端精修确认",
                fontWeight = FontWeight.SemiBold,color = AppColor.textPrimary)
            if (card.request == ConsentPageRequest.TEXT_ONLY) {
                Text("只发送下面的当前文字，不附带照片、图片地址、历史、摘要、位置或工具请求。",
                    color = AppColor.textSecondary,fontSize = FontSize.label)
            } else if (card.includesUpload) {
                Text("上传下方重新编码的 JPEG 后执行即梦精修。原始照片、EXIF/GPS 元数据不发送，但照片像素仍可能包含私人信息。",
                    color = AppColor.textSecondary,fontSize = FontSize.label)
                if (preview != null && preview.card === card) {
                    Image(preview.bitmap.asImageBitmap(),contentDescription = "实际待发送 JPEG",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 230.dp).clip(RoundedCornerShape(Radius.m)))
                    Text("待发 JPEG：" + preview.bitmap.width + " × " + preview.bitmap.height +
                        " · " + preview.byteCount + " 字节",color = AppColor.textSecondary,fontSize = FontSize.label)
                    LaunchedEffect(preview.displayIdentity) {
                        withFrameNanos { }
                        onPreviewDisplayed(preview)
                    }
                } else Text("等待冻结 JPEG 的真实预览，暂不可确认。",
                    color = AppColor.textSecondary,fontSize = FontSize.label)
            } else Text("将使用当前已确认的服务端成片执行新的精修，不重新上传本机照片。",
                color = AppColor.textSecondary,fontSize = FontSize.label)
            Text(card.instruction,color = AppColor.textPrimary,fontSize = FontSize.body)
            Text("联网模型可能产生费用，服务器可能保留已发送内容。本次不会自动发布或重试；已经发送的请求无法保证撤回或退款。",
                color = AppColor.textSecondary,fontSize = FontSize.label)
            if (card.previousOutcomeUncertain) Text("此前联网结果未确认，可能已经发送或计费。本次是新的人工授权。",
                color = AppColor.accent,fontSize = FontSize.label)
            Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onCancel) { Text("取消") }
                TextButton(onClick = onApprove,enabled = canApprove) { Text("同意并开始") }
            }
        }
    }
}

@Composable
private fun WorkbenchFinishedPanel(result: ConsentUiFinished) {
    Surface(shape = RoundedCornerShape(Radius.l),color = AppColor.surfaceRaised,modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(Space.l),verticalArrangement = Arrangement.spacedBy(Space.s)) {
            val title = when (result.kind) {
                ConsentUiFinishKind.EDITED -> "即梦精修已确认完成"
                ConsentUiFinishKind.TEXT -> "本次文字回复"
                ConsentUiFinishKind.NOT_SENT -> "本次未发送"
                ConsentUiFinishKind.UNKNOWN -> "联网结果未确认"
                ConsentUiFinishKind.SERVER_REJECTED -> "服务端返回拒绝或失败"
                ConsentUiFinishKind.IGNORED -> "本次操作已失效"
            }
            Text(title,color = AppColor.textPrimary,fontWeight = FontWeight.SemiBold)
            when (val accepted = result.accepted) {
                is ConsentPageOutcome.Text -> {
                    Text(accepted.reply,color = AppColor.textPrimary)
                    if (result.requiresSeparateToolApproval) Text("其他客户端工具未执行，需要单独明确授权。",
                        color = AppColor.textSecondary,fontSize = FontSize.label)
                }
                is ConsentPageOutcome.Edited -> {
                    val presentation = accepted.presentation
                    if (presentation.width > 0 && presentation.height > 0)
                        Text("返回尺寸：" + presentation.width + " × " + presentation.height,
                            color = AppColor.textSecondary,fontSize = FontSize.label)
                    Text("本版暂未接入安全成片读回；未自动查看、下载、保存或发布。",
                        color = AppColor.textSecondary,fontSize = FontSize.label)
                }
                else -> {
                    if (result.uploadAccepted) Text("服务端已接受本次照片上传。",
                        color = AppColor.textSecondary,fontSize = FontSize.label)
                    if (result.mayHaveDispatched) Text("请求可能已发送或产生费用，不能保证撤回或退款。",
                        color = AppColor.textSecondary,fontSize = FontSize.label)
                    Text("不会自动重新发起联网请求。",color = AppColor.textSecondary,fontSize = FontSize.label)
                }
            }
        }
    }
}

@Composable
private fun AiTopBar(
    onBack: (origin: Offset?, startRadius: Float) -> Unit,
    working: Boolean,
    onReset: () -> Unit,
    mode: AiMode,
    canReset: Boolean,
    modifier: Modifier = Modifier
) {
    var backCenter by remember { mutableStateOf(Offset.Zero) }
    var backRadius by remember { mutableStateOf(0f) }

    // 严格照 Gemini：左返回圆片 · 标题+灰色模型名 · 右用户头像；整条不铺底，浮在内容上
    Row(
        modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = Space.l, vertical = Space.s),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(42.dp)
                .onGloballyPositioned { coords ->
                    val bounds = coords.boundsInWindow()
                    backCenter = bounds.center
                    backRadius = min(bounds.width, bounds.height) / 2f
                }
                .clip(CircleShape)
                .background(AppColor.surfaceRaised)
                .border(0.7.dp, AppColor.stroke.copy(alpha = 0.6f), CircleShape)
                .clickable {
                    onBack(backCenter.takeIf { it != Offset.Zero }, backRadius)
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "返回",
                tint = AppColor.textPrimary,
                modifier = Modifier.size(20.dp)
            )
        }

        Spacer(Modifier.weight(1f))
        Ghost(Modifier.size(51.dp), working, label = "Dot 小幽灵")
        Spacer(Modifier.weight(1f))

        // 重新开始是独立动作，不再伪装成用户名头像。
        val resetLabel = if (mode == AiMode.Chat) "新建对话" else "重置修图任务"
        Box(
            Modifier
                .size(48.dp)
                .clip(CircleShape)
                .clickable(
                    enabled = canReset,
                    onClickLabel = resetLabel,
                    role = Role.Button,
                    onClick = onReset
                ),
            contentAlignment = Alignment.Center
        ) {
            Box(
                Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(if (canReset) AppColor.accent else AppColor.surfaceRaised),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (mode == AiMode.Chat) Icons.Rounded.Add else Icons.Rounded.RestartAlt,
                    contentDescription = resetLabel,
                    tint = if (canReset) AppColor.accentOn else AppColor.textDisabled,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

// ============================================================
// 空状态：说明能做什么 + 示例
// ============================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiEmptyHero(
    hasImage: Boolean,
    onPickImage: () -> Unit,
    onQuickPrompt: (String) -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = if (hasImage) 24.dp else 64.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            Icons.Rounded.AutoAwesome,
            contentDescription = null,
            tint = AppColor.accent,
            modifier = Modifier.size(if (hasImage) 44.dp else 56.dp)
        )
        Spacer(Modifier.height(Space.l))
        Text(
            text = if (hasImage) "这张照片，想怎么改？" else "即梦写实修图任务",
            color = AppColor.textPrimary,
            fontSize = if (hasImage) 24.sp else 28.sp,
            lineHeight = 36.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(Space.xs))
        Text(
            text = "自动生成优化提示词交由即梦处理 · 严格保持真实摄影质感\n涉及画面材质或画风变化、脱离写实的请求将不予通过",
            color = AppColor.textMuted,
            fontSize = FontSize.caption,
            lineHeight = 19.sp,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(Space.xl))
        if (!hasImage) {
            Row(
                Modifier
                    .clip(RoundedCornerShape(percent = 50))
                    .background(AppColor.accentSoft)
                    .border(0.8.dp, AppColor.accent.copy(alpha = 0.4f), RoundedCornerShape(percent = 50))
                    .clickable(onClick = onPickImage)
                    .padding(horizontal = 22.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Rounded.AddPhotoAlternate,
                    contentDescription = null,
                    tint = AppColor.accent,
                    modifier = Modifier.size(19.dp)
                )
                Spacer(Modifier.width(Space.s))
                Text(
                    text = "添加图片开始修改",
                    color = AppColor.accent,
                    fontSize = FontSize.body,
                    fontWeight = FontWeight.Medium
                )
            }
        } else {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TASK_QUICK_PROMPTS.forEach { prompt ->
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(percent = 50))
                            .background(AppColor.backgroundElevated.copy(alpha = if (AppColor.isDark) 0.76f else 0.88f))
                            .border(0.7.dp, AppColor.stroke.copy(alpha = 0.55f), RoundedCornerShape(percent = 50))
                            .clickable { onQuickPrompt(prompt) }
                            .padding(horizontal = 14.dp, vertical = 9.dp)
                    ) {
                        Text(
                            text = prompt,
                            color = AppColor.textPrimary,
                            fontSize = FontSize.caption,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CapabilityRow(title: String, desc: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = Space.m),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            Modifier
                .padding(top = 6.dp)
                .size(6.dp)
                .clip(CircleShape)
                .border(1.1.dp, AppColor.accent.copy(alpha = 0.75f), CircleShape)
        )
        Spacer(Modifier.width(Space.s))
        Column {
            Text(
                text = title,
                color = AppColor.textPrimary,
                fontSize = FontSize.label,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = desc,
                color = AppColor.textMuted,
                fontSize = FontSize.caption,
                lineHeight = 17.sp
            )
        }
    }
}

// ============================================================
// 当前图
// ============================================================

/** Metadata is displayed as a small inert reply reference, not a duplicate message. */
@Composable
private fun QuoteReplyChip(quote: AgentMessageQuote,modifier: Modifier = Modifier,onClear: (() -> Unit)? = null) {
    Surface(
        modifier=modifier.padding(vertical=4.dp),
        shape=RoundedCornerShape(Radius.l),color=AppColor.surfaceRaised
    ) {
        Row(Modifier.fillMaxWidth().padding(start=12.dp,end=if(onClear==null) 12.dp else 4.dp,top=6.dp,bottom=6.dp),
            verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.width(3.dp).height(30.dp).clip(RoundedCornerShape(2.dp)).background(AppColor.accent))
            Column(Modifier.weight(1f).padding(start=9.dp)) {
                Text(if (quote.role==AgentSessionMessageRole.USER) "引用 · 用户" else "引用 · 助手",
                    color=AppColor.textSecondary,fontSize=FontSize.caption,fontWeight=FontWeight.Medium)
                Text(quote.text,color=AppColor.textPrimary,fontSize=FontSize.caption,maxLines=2,
                    overflow=TextOverflow.Ellipsis)
            }
            if (onClear != null) IconButton(onClick=onClear) {
                Icon(Icons.Rounded.Close,contentDescription="取消引用",tint=AppColor.textSecondary)
            }
        }
    }
}

@Composable
private fun TurnUserBubble(text: String, acknowledged: Boolean = false, modifier: Modifier = Modifier,
                           onReplyLongPress: (() -> Unit)? = null) {
    val currentReply by rememberUpdatedState(onReplyLongPress)
    val longPress = if (onReplyLongPress == null) Modifier else Modifier
        .pointerInput(text) { detectTapGestures(onLongPress = { currentReply?.invoke() }) }
        .semantics { onLongClick(label="引用回复") { currentReply?.invoke(); true } }

    // 用户气泡使用同色相的浅染色。
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Box(
            Modifier
                .widthIn(max = 300.dp)
                .then(modifier)
                .then(longPress)
                .clip(RoundedCornerShape(26.dp))
                .background(AppColor.accent.copy(alpha = if (AppColor.isDark) .21f else .12f))
                .padding(horizontal = 16.dp, vertical = 11.dp)
        ) {
            Text(
                text = text,
                color = AppColor.textPrimary,
                fontSize = 15.sp,
                lineHeight = 23.sp
            )
        }
        }
        if (acknowledged) Row(
            Modifier.padding(end=8.dp,top=3.dp),verticalAlignment=Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.Check,contentDescription=null,modifier=Modifier.size(12.dp),tint=AppColor.textMuted)
            Text("已读",color=AppColor.textMuted,fontSize=FontSize.caption,modifier=Modifier.padding(start=3.dp))
        }
    }
}

@Composable
private fun AiBusyCard(status: String) {
    Surface(
        color = AppColor.backgroundElevated,
        shape = RoundedCornerShape(Radius.xl),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            Modifier.padding(Space.l),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ThinkingOrb(Modifier.size(44.dp))
            Spacer(Modifier.width(Space.m))
            Text(status, color = AppColor.textSecondary, fontSize = FontSize.body)
        }
    }
}

// ============================================================
// 底部输入坞（Gemini 那种"一个圆角输入条 + 建议"）
// ============================================================

/** 底部「聊天 / 工作」两个视图 */
internal enum class AiMode { Chat, Task }
private data class ThemeLocalAccount(val userId: Long,val loggedIn: Boolean,val authEpoch: Long?,
    val lease: ConsentAuthInvalidationLease?)
private class ThemeLocalLaunch(val scope: ThemePageScope,val account: ThemeLocalAccount,val foregroundMark: Any,
    val fence: ConsentUiFence,val images: ConsentUiImagePresence)
private data class LocalThemeFeedback(val scope: ThemePageScope,val account: ThemeLocalAccount,
    val pageLease: AgentPageAdmissionLease,val foregroundMark: Any,val fence: ConsentUiFence,
    val images: ConsentUiImagePresence,val turn: DotChatTurn,val manualSettings: Boolean)

/**
 * A legacy dispatch may only use the exact ordinary workspace snapshot that preceded the
 * actual foreground admission check. These are UI source pointers, not image-byte grants.
 */
internal data class LegacyDispatchSnapshot(
    val mode: AiMode, val generation: Long, val pickedUri: String?,
    val currentUrl: String, val uploadedUrl: String
) {
    val hasImage: Boolean get() = pickedUri != null || currentUrl.isNotBlank() || uploadedUrl.isNotBlank()
    override fun toString() = "LegacyDispatchSnapshot(mode=$mode, generation=$generation, hasImage=$hasImage)"
}
internal class LegacyDispatchRequest(
    val snapshot: LegacyDispatchSnapshot, val route: AgentRequestRoute, val text: String
) {
    init {
        require(text.isNotBlank() && (route is AgentRequestRoute.Legacy || route is AgentRequestRoute.LegacyPreset))
    }
    override fun toString() = "LegacyDispatchRequest(mode=${snapshot.mode}, generation=${snapshot.generation})"
}
internal enum class LegacyDispatchDecision { DISPATCH, STALE }

internal fun decideLegacyDispatch(
    request: LegacyDispatchRequest, current: LegacyDispatchSnapshot,
    currentPageAdmission: Boolean, readyAndIdle: Boolean
): LegacyDispatchDecision =
    if (!currentPageAdmission || !readyAndIdle || request.snapshot != current || current.hasImage ||
        (request.route is AgentRequestRoute.Legacy && !request.route.chat))
        LegacyDispatchDecision.STALE else LegacyDispatchDecision.DISPATCH


// Only explicit confirmation for this exact workspace revision may clear its session.
internal data class AiResetToken(val mode: AiMode, val generation: Long)

internal fun nextAiResetGeneration(generation: Long): Long = Math.addExact(generation, 1L)

internal fun canConfirmAiReset(
    requested: AiResetToken?,
    current: AiResetToken,
    canReset: Boolean
): Boolean = requested != null && requested == current && canReset

/** Even a same-value replacement is a new write. No sensitive text is captured in the token. */
internal class ResetTrackedState<T>(
    private val state: MutableState<T>,
    private val onAssigned: () -> Unit
) {
    operator fun getValue(thisRef: Any?, property: KProperty<*>): T = state.value
    operator fun setValue(thisRef: Any?, property: KProperty<*>, value: T) {
        onAssigned()
        state.value = value
    }
}

@Composable
private fun <T> rememberResetTrackedState(initial: T, onAssigned: () -> Unit): ResetTrackedState<T> {
    val state = remember { mutableStateOf(initial) }
    val latestOnAssigned by rememberUpdatedState(onAssigned)
    return remember(state) { ResetTrackedState(state) { latestOnAssigned() } }
}

@Composable
private fun ModeSwitch(
    backdrop: LayerBackdrop,
    mode: AiMode,
    onChange: (AiMode) -> Unit
) {
    // 直接用底部导航那颗组件（LiquidBottomTabs）：胶囊容器 + 会折射的玻璃药丸 + 拖动/按压
    LiquidBottomTabs(
        selectedTabIndex = { if (mode == AiMode.Chat) 0 else 1 },
        onTabSelected = { onChange(if (it == 0) AiMode.Chat else AiMode.Task) },
        backdrop = backdrop,
        tabsCount = 2,
        isDark = AppColor.isDark,
        accentColor = AppColor.accent,
        containerColor = AppColor.navigationGlass,
        barHeight = 44.dp,
        contentPadding = 5.dp,
        edgeInset = 4.dp,
        // 文字会被透镜"复制"一份，位移参数越小重影越轻
        lensDepth = 4.dp,
        lensAmount = 6.dp,
        blurRadius = 3.dp,
        pillColor = AppColor.accentSoft,
        modifier = Modifier.width(180.dp)
    ) {
        ModeTab("聊天", mode == AiMode.Chat) { onChange(AiMode.Chat) }
        ModeTab("工作", mode == AiMode.Task) { onChange(AiMode.Task) }
    }
}

@Composable
private fun RowScope.ModeTab(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    LiquidBottomTab(
        onClick = onClick,
        modifier = Modifier.semantics { this.selected = selected }
    ) {
        Text(
            text = label,
            color = if (selected) AppColor.accent else AppColor.textSecondary,
            fontSize = 15.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal
        )
    }
}

@Composable
private fun AiInputDock(
    backdrop: LayerBackdrop,
    guide: GuideSession,
    value: String,
    onValueChange: (String) -> Unit,
    busy: Boolean,
    canQueueOrdinary: Boolean,
    quote: AgentMessageQuote?,
    onClearQuote: () -> Unit,
    needLogin: Boolean,
    pickedModel: String?,
    selectedImagePresent: Boolean,
    allowVoice: Boolean,
    canStartVoice: () -> Boolean,
    onVoiceValue: (String) -> Unit,
    mode: AiMode,
    onModeChange: (AiMode) -> Unit,
    onPickImage: () -> Unit,
    onClearImage: () -> Unit,
    onSend: () -> Unit,
    onLogin: () -> Unit,
    workSelected: Boolean,
    running: Boolean,
    workContent: @Composable () -> Unit,
    modifier: Modifier = Modifier
) {
    val ctx = LocalContext.current
    val voice = rememberVoiceInput(mode, enabled = allowVoice && !busy && !needLogin && guide.visit == null,
        onStart = { guide.stop() }) { transcript ->
        val draft = value + transcript
        if (draft.length > 300) toast(ctx, "输入最多 300 字，超出的语音内容未添加")
        if (allowVoice) onVoiceValue(draft.take(300))
    }
    // 底部：聊天/任务 分段 + 一颗大胶囊（严格照 Gemini 图二）
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = Space.xxl, vertical = Space.s)
            .navigationBarsPadding()
            .imePadding(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
            if (!voice.active) workContent()
            if (!needLogin || workSelected) {
                // 聊天 / 任务：药丸玻璃开关，滑块是另一颗小玻璃，弹簧滑过去
                Box {
                    ModeSwitch(backdrop = backdrop, mode = mode, onChange = onModeChange)
                    AgentNavigationRim(running,Modifier.align(Alignment.CenterEnd)
                        .width(90.dp).height(44.dp))
                }
                Spacer(Modifier.height(Space.m))
            }

            if (needLogin) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(Radius.l))
                        .background(AppColor.accentSoft)
                        .clickable(onClick = onLogin)
                        .padding(horizontal = Space.l, vertical = Space.m),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = AppColor.accent,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(Space.m))
                    Text(
                        text = "登录后即可使用 AI 聊天与即梦修图",
                        color = AppColor.accent,
                        fontSize = FontSize.body,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f)
                    )
                    Text("去登录", color = AppColor.accent, fontSize = FontSize.label)
                }
                return@Column
            }

            if (quote != null && mode == AiMode.Chat && !selectedImagePresent)
                QuoteReplyChip(quote,Modifier.fillMaxWidth(),onClear=onClearQuote)

            // 输入胶囊：真玻璃。图三那种"半透、带一点点蓝、边缘有一道亮线"的感觉就是它
            LiquidGlassSurface(
                backdrop = backdrop,
                shape = RoundedCornerShape(percent = 50),
                tint = AppColor.surfaceRaised.copy(alpha = if (AppColor.isDark) 0.12f else 0.22f),
                pressScale = 1f,
                lensRefraction = 6.dp,
                lensAmount = 12.dp,
                blurRadius = 14.dp,
                shadowElevation = 0.dp,
                isDark = AppColor.isDark,
                modifier = Modifier.fillMaxWidth()
            ) {
            if (voice.active) {
                VoiceCaptureBar(voice)
                return@LiquidGlassSurface
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 64.dp)
                    .padding(start = Space.l, end = Space.m),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 工作模式保留选图与缩略图，语音识别后仍由用户确认发送。
                if (mode == AiMode.Task) {
                    if (!selectedImagePresent) {
                        Box(
                            Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .clickable(enabled = !busy, onClick = onPickImage),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Rounded.Add,
                                contentDescription = "选择照片",
                                tint = AppColor.textPrimary,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    } else {
                        Box(Modifier.padding(end = Space.xs)) {
                            if (pickedModel != null) MosaicImage(
                                model = pickedModel,
                                contentDescription = "已选照片",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(Radius.s))
                            ) else Icon(Icons.Rounded.Image,contentDescription = "历史或未授权的照片",
                                tint = AppColor.textSecondary,modifier = Modifier.size(40.dp))
                            Box(
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .size(16.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.6f))
                                    .clickable(enabled = !busy, onClick = onClearImage),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = "移除",
                                    tint = Color.White,
                                    modifier = Modifier.size(11.dp)
                                )
                            }
                        }
                    }
                }

                val placeholderText = when {
                    mode == AiMode.Chat -> "问路线、日落天象、器材或软件设置…"
                    workSelected -> "说出要操作的功能或拍摄风格…"
                    pickedModel == null -> "先点左侧 + 加照片，再说怎么改…"
                    else -> "描述你想怎么修改这张照片…"
                }

                Box(
                    Modifier
                        .weight(1f)
                        .padding(horizontal = Space.s),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (value.isEmpty()) {
                        Text(
                            text = placeholderText,
                            color = AppColor.activeHintText,
                            fontSize = 16.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = value,
                        onValueChange = { if (it.length <= 300) onValueChange(it) },
                        textStyle = TextStyle(
                            color = AppColor.textPrimary,
                            fontSize = 17.sp,
                            lineHeight = 23.sp
                        ),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(AppColor.accent),
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (!busy && allowVoice) IconButton(onClick = { if (canStartVoice()) voice.request() }) {
                    Icon(Icons.Rounded.Mic,contentDescription = "语音输入",tint = AppColor.textPrimary)
                }
                val enabled = value.isNotBlank() && (!busy || canQueueOrdinary)
                val alpha by animateFloatAsState(if (enabled) 1f else 0.30f, label = "send_alpha")
                val dockView = LocalView.current
                // 纯图标发送：没有圆底，只留箭头本身
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(enabled = enabled) {
                            AppHaptics.aiRipple(dockView)
                            onSend()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (busy && !(canQueueOrdinary && value.isNotBlank())) {
                        ThinkingOrb(Modifier.size(30.dp))
                    } else {
                        Icon(
                            Icons.Rounded.Send,
                            contentDescription = "发送",
                            tint = AppColor.accent.copy(alpha = alpha),
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
            }
            }
        }
}

private fun providerLabel(raw: String): String = when {
    raw.isBlank() -> ""
    raw.contains("volcengine", true) || raw.contains("seedream", true) ||
        raw.contains("ark", true) -> "Seedream"
    raw.contains("deepseek", true) || raw.contains("llm", true) -> "DeepSeek"
    raw.contains("local", true) -> "本地调色"
    else -> raw
}

private fun toast(ctx: android.content.Context, text: String) {
    Toast.makeText(ctx, text, Toast.LENGTH_SHORT).show()
}

// ============================================================
// 会话轻量持久化（SharedPreferences JSON，保留最近 20 轮）
// ============================================================

private data class SavedAiSession(
    val pickedUri: String,
    val uploadedUrl: String,
    val currentUrl: String,
    val turns: List<AiTurn>
)

private object AiSessionStore {
    private const val PREF = "ai_edit_session_v1"
    private const val KEY_JSON = "session_json"
    private const val MAX_TURNS = 20

    fun save(
        ctx: Context,
        pickedUri: String,
        uploadedUrl: String,
        currentUrl: String,
        turns: List<AiTurn>
    ) {
        runCatching {
            val root = JSONObject().apply {
                put("pickedUri", pickedUri)
                put("uploadedUrl", uploadedUrl)
                put("currentUrl", currentUrl)
                val arr = JSONArray()
                turns.takeLast(MAX_TURNS).forEach { t ->
                    val obj = JSONObject().apply {
                        put("instruction", t.instruction)
                        put("reply", t.reply)
                        put("action", t.action)
                        put("outputUrl", t.outputUrl)
                        put("provider", t.provider)
                        put("durationMs", t.durationMs)
                        put("rejected", t.rejected)
                        put("failed", t.failed)
                        put("notes", JSONArray(t.notes))
                        t.plan?.let { p ->
                            put(
                                "plan",
                                JSONObject().apply {
                                    put("action", p.action)
                                    put("preset", p.preset)
                                    put("strength", p.strength)
                                    put("edit_prompt", p.edit_prompt)
                                    put("target", p.target)
                                    put("reason", p.reason)
                                    put("reply", p.reply)
                                    put("source", p.source)
                                }
                            )
                        }
                    }
                    arr.put(obj)
                }
                put("turns", arr)
            }
            ctx.applicationContext
                .getSharedPreferences(PREF, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_JSON, root.toString())
                .apply()
        }
    }

    fun load(ctx: Context): SavedAiSession? = runCatching {
        val raw = ctx.applicationContext
            .getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .getString(KEY_JSON, null)
            ?.takeIf { it.isNotBlank() }
            ?: return null
        val root = JSONObject(raw)
        val arr = root.optJSONArray("turns") ?: JSONArray()
        val turns = buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val notesArr = o.optJSONArray("notes")
                val notes = buildList {
                    if (notesArr != null) {
                        for (j in 0 until notesArr.length()) {
                            notesArr.optString(j).takeIf { it.isNotBlank() }?.let(::add)
                        }
                    }
                }
                val planObj = o.optJSONObject("plan")
                val plan = planObj?.let { p ->
                    AgentPlan(
                        action = p.optString("action", ""),
                        preset = p.optString("preset", ""),
                        strength = p.optDouble("strength", 0.0),
                        edit_prompt = p.optString("edit_prompt", ""),
                        target = p.optString("target", ""),
                        reason = p.optString("reason", ""),
                        reply = p.optString("reply", ""),
                        source = p.optString("source", "")
                    )
                }
                add(
                    AiTurn(
                        instruction = o.optString("instruction", ""),
                        reply = o.optString("reply", ""),
                        action = o.optString("action", ""),
                        outputUrl = o.optString("outputUrl", ""),
                        plan = plan,
                        provider = o.optString("provider", ""),
                        durationMs = o.optInt("durationMs", 0),
                        notes = notes,
                        rejected = o.optBoolean("rejected", false),
                        failed = o.optBoolean("failed", false)
                    )
                )
            }
        }
        SavedAiSession(
            pickedUri = root.optString("pickedUri", ""),
            uploadedUrl = root.optString("uploadedUrl", ""),
            currentUrl = root.optString("currentUrl", ""),
            turns = turns
        )
    }.getOrNull()

    fun clear(ctx: Context) {
        ctx.applicationContext
            .getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_JSON)
            .apply()
    }
}
