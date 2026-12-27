package com.example.mpfor200.screens.ai

import android.content.Context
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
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
import com.example.mpfor200.agent.task.TaskPhase
import com.example.mpfor200.agent.consent.ConsentImageSourceSyntax
import com.example.mpfor200.agent.consent.ConsentJpegPreparationResult
import com.example.mpfor200.agent.consent.RemoteConsentPayload
import com.example.mpfor200.agent.consent.RemoteConsentPhase
import com.example.mpfor200.screens.localtask.LocalTaskInputDock
import com.example.mpfor200.screens.localtask.LocalTaskSendRoute
import com.example.mpfor200.screens.localtask.LocalTaskUiGateway
import com.example.mpfor200.screens.localtask.LocalTaskUiIndex
import com.example.mpfor200.screens.localtask.InactiveTaskPointerLease
import com.example.mpfor200.screens.localtask.LocalTaskWorkspacePanel
import com.example.mpfor200.screens.localtask.LocalTaskWorkspaceState
import com.example.mpfor200.screens.localtask.canContinueLocalTask
import com.example.mpfor200.screens.localtask.canOpenLocalTaskState
import com.example.mpfor200.screens.localtask.needsLocalTaskResumeReview
import com.example.mpfor200.screens.localtask.localTaskUiGateway
import com.example.mpfor200.screens.localtask.routeLocalTaskSend
import com.example.mpfor200.server.AgentPlan
import com.example.mpfor200.server.AiChatAction
import com.example.mpfor200.server.AiChatHistoryItem
import com.example.mpfor200.server.AiChatRequest
import com.example.mpfor200.server.ApiClient
import com.example.mpfor200.tools.LocationHelper
import com.example.mpfor200.tools.SettingsManager
import com.example.mpfor200.tools.UserManager
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.FontSize
import com.example.mpfor200.ui.theme.Motion
import com.example.mpfor200.ui.theme.PhotoOverlayText
import com.example.mpfor200.ui.theme.StatusBadgeTone
import com.example.mpfor200.ui.theme.Radius
import com.example.mpfor200.ui.theme.Space
import java.io.File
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
    initialUri: Uri? = null,
    exitGate: ConsentUiExitGate? = null,
    onBack: (origin: Offset?, startRadius: Float) -> Unit
) = GazeHost { AiWorkspace(initialUri, exitGate, onBack) }

/** Page-owned transient data only; never placed in the legacy session stores. */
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
    val route: ConsentFreshSelectionRoute, val nonce: String?, val uri: Uri?, val resultOk: Boolean
) {
    override fun toString() = "WorkbenchPickResult(redacted)"
}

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
    initialUri: Uri?,
    exitGate: ConsentUiExitGate?,
    onBack: (Offset?, Float) -> Unit
) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val guide = remember { GuideSession() }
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
    var chatSummary by rememberResetTrackedState("", ::markSessionWrite)
    var chatCompressedUpTo by rememberResetTrackedState(0, ::markSessionWrite)
    var userLat by remember { mutableStateOf<Double?>(null) }
    var userLng by remember { mutableStateOf<Double?>(null) }
    var userLocationLabel by remember { mutableStateOf(UserManager.location) }
    var lastLocateTimeMs by remember { mutableStateOf(0L) }

    var input by rememberResetTrackedState("", ::markSessionWrite)
    var mode by rememberResetTrackedState(if (initialUri != null) AiMode.Task else AiMode.Chat, ::markSessionWrite)
    var busy by remember { mutableStateOf(false) }
    var actionBusy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var needLogin by remember { mutableStateOf(!UserManager.isLoggedIn) }
    var sessionReady by remember { mutableStateOf(false) }
    // Do not render/dispatch ordinary mode until the app-private task pointer has been read.
    var localWorkspace by remember { mutableStateOf<LocalTaskWorkspaceState>(LocalTaskWorkspaceState.Loading) }
    var localInput by remember { mutableStateOf("") }
    var localNeedsClarification by remember { mutableStateOf(false) }
    var localResumeReviewRequired by remember { mutableStateOf(false) }
    var localBusy by remember { mutableStateOf(false) }
    var exitLocalDialog by remember { mutableStateOf(false) }
    var openedLocalTaskId by rememberSaveable { mutableStateOf<String?>(null) }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val pageOwner = remember { Any() }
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
    var legacyEditorAfterPick by remember { mutableStateOf<ConsentUiLocalLaunchTicket?>(null) }
    var earlyPick by remember { mutableStateOf<WorkbenchPickResult?>(null) }
    var legacyJob by remember { mutableStateOf<Job?>(null) }
    var legacyRun by remember { mutableStateOf<Any?>(null) }
    val publishedLegacyRun = remember { AtomicReference<Any?>(null) }
    var ordinaryPersistAllowed by remember { mutableStateOf(false) }
    val ordinaryPersistGate = remember { AtomicBoolean(false) }
    var historyQuarantined by remember { mutableStateOf(false) }
    var pauseUncertainty by remember { mutableStateOf(false) }
    val pointerIndex = remember(ctx.applicationContext) {
        try {
            val root: File? = ctx.applicationContext.noBackupFilesDir
            root?.takeIf { it.isAbsolute }?.let { LocalTaskUiIndex(File(it,"photo_tasks/v1")) }
        } catch (_: Exception) { null }
    }
    var resetRequestedFor by remember { mutableStateOf<AiResetToken?>(null) }

    fun publishConsent(next: ConsentWorkspaceUiState) {
        if (next !== consentState) latestThemeFeedback = null
        publishedConsent.set(next)
        consentState = next
    }
    fun actualResumed(): Boolean = foreground.get() &&
        lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && !consentState.closed

    fun cancelWork() {
        val old = workJob
        workJobOwner = null
        workJob = null
        cancelWorkbenchJob(old)
    }
    fun cancelLegacy() {
        val old = legacyJob
        legacyRun = null
        publishedLegacyRun.set(null)
        legacyJob = null
        streamingTurn = null
        busy = false
        status = ""
        guide.stop()
        cancelWorkbenchJob(old)
    }
    fun clearConsentPresentation(clearSelection: Boolean = true) {
        cancelWork()
        workChoice = null
        workPreview = null // never recycle a bitmap still retained by the previous rendered frame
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
        val next = boundary.observeAuth(consentState,pageOwner,mark)
        if (next === consentState) return !consentState.closed
        // Synchronous presentation fence first. A current old run cannot write into a replacement.
        themeForegroundEpoch.invalidate()
        latestThemeFeedback = null
        publishConsent(next)
        historyQuarantined = true
        pauseUncertainty = false
        ordinaryPersistGate.set(false)
        ordinaryPersistAllowed = false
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
        chatTurns = emptyList()
        chatSummary = ""
        chatCompressedUpTo = 0
        input = ""
        userLat = null
        userLng = null
        userLocationLabel = ""
        lastLocateTimeMs = 0L
        needLogin = !UserManager.isLoggedIn
        // The event that noticed the transition never resumes an old user action.
        return false
    }
    fun ensureQ(): ConsentPageController? {
        if (!syncNotice() || !actualResumed() || consentState.local != ConsentUiLocalBoundary.ORDINARY ||
            consentState.auth?.available != true || consentState.localLaunch != null || consentState.launch != null)
            return null
        val existing = qController
        if (existing != null && consentState.controller === existing) {
            if (!qEligible) { existing.setRemoteEligible(true); qEligible = true }
            return existing
        }
        val created = ApiClient.openConsentSession(ctx) ?: return null
        val next = boundary.attachController(consentState,boundary.fence(consentState),created)
        if (next.controller !== created || next.closed) { created.close(); return null }
        publishConsent(next)
        qController = created
        created.changeMode(mode.consentMode())
        created.setRemoteEligible(true)
        qEligible = true
        return created
    }
    fun setConsentLocal(local: Boolean) {
        publishConsent(boundary.localChanged(consentState,boundary.fence(consentState),
            if (local) ConsentUiLocalBoundary.LOCAL_OR_UNKNOWN else ConsentUiLocalBoundary.ORDINARY))
        revokeQ()
        clearConsentPresentation()
        resetRequestedFor = null
        if (local) {
            input = ""
            pickedUri = null
            uploadedUrl = ""
            currentUrl = ""
            turns = emptyList()
            freshResult = null
            cancelLegacy()
        }
    }
    fun clearSelectedWorkbench() {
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
        consentState.finished != null || (localWorkspace is LocalTaskWorkspaceState.Local &&
            ((localWorkspace as? LocalTaskWorkspaceState.Local)?.record != null || localInput.isNotBlank()))
    fun closeWorkbenchPage(): Boolean {
        val risk = privateWorkbenchFrame()
        themeForegroundEpoch.invalidate()
        latestThemeFeedback = null
        foreground.set(false)
        publishConsent(boundary.exit(consentState,pageOwner))
        pauseUncertainty = false
        ordinaryPersistGate.set(false)
        ordinaryPersistAllowed = false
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
    LaunchedEffect(pageOwner) { UserManager.consentAuthNotices.collect { syncNotice() } }

    fun localBoundaryActive(): Boolean = localWorkspace != LocalTaskWorkspaceState.Legacy
    fun localPendingInput(): Boolean = localInput.isNotBlank() || localNeedsClarification
    suspend fun <T> localIo(fallback: T, block: (LocalTaskUiGateway) -> T): T = try {
        withContext(Dispatchers.IO) { block(localTaskUiGateway(ctx)) }
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        fallback
    }

    /** The inactive lease shares the exact index registry with Q/local gateway. */
    suspend fun observeOrdinaryPointer(): Pair<LocalTaskWorkspaceState, InactiveTaskPointerLease?> {
        val fallback = LocalTaskWorkspaceState.Local(usable = false,message = "本机任务状态无法核对。")
        val observed = localIo<LocalTaskWorkspaceState>(fallback) { it.restore() }
        if (observed != LocalTaskWorkspaceState.Legacy) return observed to null
        val index = pointerIndex ?: return fallback to null
        val lease = withContext(Dispatchers.IO) {
            try { index.acquireInactiveLease()?.takeIf(index::verifyInactive) }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { null }
        }
        if (lease != null) return observed to lease
        val reread = localIo<LocalTaskWorkspaceState>(fallback) { it.restore() }
        return (if (reread == LocalTaskWorkspaceState.Legacy) fallback else reread) to null
    }
    fun pointerStillOrdinary(lease: InactiveTaskPointerLease?): Boolean =
        lease != null && !lease.isRevoked() && pointerIndex?.isCurrent(lease) == true
    fun blockOnPointer(observed: LocalTaskWorkspaceState) {
        setConsentLocal(true)
        localWorkspace = if (observed == LocalTaskWorkspaceState.Legacy)
            LocalTaskWorkspaceState.Local(usable = false,message = "本机任务状态已变化，请重新核对。") else observed
        localResumeReviewRequired = needsLocalTaskResumeReview(localWorkspace)
    }
    fun currentResetToken() = AiResetToken(mode, sessionGeneration)

    val hasImage = currentImages().anyImage || consentState.selection !== ConsentUiSelection.None
    val workBusy = workJob != null || consentState.active?.stage.let {
        it === ConsentUiOperationStage.Proposing || it is ConsentUiOperationStage.Preparing ||
            it is ConsentUiOperationStage.Approved || it is ConsentUiOperationStage.Executing
    }
    fun canResetMode(): Boolean = sessionReady && !busy && !workBusy && !actionBusy && !localBusy &&
        !localBoundaryActive() && (hasImage || consentState.active != null || workChoice != null ||
            if (mode == AiMode.Chat) chatTurns.isNotEmpty() || chatSummary.isNotBlank()
            else turns.isNotEmpty())
    val canReset = canResetMode()
    // Only an actually current local callback supplies this model. No legacy/server URL is rendered.
    val displayModel = selectedLocalUri?.toString()

    val density = LocalDensity.current
    var topHeight by remember { mutableStateOf(0.dp) }
    var dockHeight by remember { mutableStateOf(0.dp) }
    var follow by remember { mutableStateOf(true) }
    val dragging by listState.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(dragging) {
        if (dragging) follow = false else if (!listState.canScrollForward) follow = true
    }
    LaunchedEffect(mode, sessionReady) { follow = true }
    LaunchedEffect(busy) { if (busy) follow = true }
    LaunchedEffect(localBoundaryActive()) {
        if (localBoundaryActive()) {
            resetRequestedFor = null
            listState.scrollToItem(0)
        }
    }
    LaunchedEffect(mode, chatTurns.size, turns.size, busy, streamingTurn, latestThemeFeedback, dockHeight, topHeight, follow) {
        if (localBoundaryActive() || !follow || dragging ||
            (chatTurns.isEmpty() && turns.isEmpty() && !busy && latestThemeFeedback == null)) return@LaunchedEffect
        withFrameNanos { }
        val count = listState.layoutInfo.totalItemsCount
        if (count > 0) listState.scrollToItem(count - 1)
    }

    // 入口初始化：恢复聊天单窗上下文与任务模式会话；外部带图进来直接进入任务模式
    // Restore old disk history only while its actual page/notice remains current. Old image
    // strings are historical presence, never fresh permissions and never auto-loaded remotely.
    LaunchedEffect(initialUri) {
        if (localWorkspace == LocalTaskWorkspaceState.Loading) {
            localWorkspace = localIo<LocalTaskWorkspaceState>(
                LocalTaskWorkspaceState.Local(usable = false, message = "无法恢复本机任务，不会联网发送。")
            ) { it.restore() }
            localResumeReviewRequired = needsLocalTaskResumeReview(localWorkspace)
            setConsentLocal(localBoundaryActive())
        }
        if (!sessionReady && !localBoundaryActive() && !historyQuarantined && syncNotice()) {
            val expected = boundary.fence(consentState)
            val mark = consentState.auth
            val savedChat = withContext(Dispatchers.IO) {
                if (mark?.same(observedWorkbenchAuth()) == true && boundary.current(publishedConsent.get(),expected))
                    DotChatSessionStore.load(ctx) else null
            }
            if (syncNotice() && !historyQuarantined && boundary.current(consentState,expected) && savedChat != null) {
                chatSummary = savedChat.summary
                chatCompressedUpTo = savedChat.compressedUpTo
                chatTurns = savedChat.turns
            }
            if (syncNotice() && !historyQuarantined && boundary.current(consentState,expected)) {
                if (initialUri != null) {
                    // Intent-provided source is not a current trusted picker callback.
                    mode = AiMode.Task
                    publishConsent(boundary.modeWritten(consentState,boundary.fence(consentState),mode.consentMode()))
                    pickedUri = initialUri
                    turns = emptyList()
                } else {
                    val saved = withContext(Dispatchers.IO) {
                        if (mark?.same(observedWorkbenchAuth()) == true && boundary.current(publishedConsent.get(),expected))
                            AiSessionStore.load(ctx) else null
                    }
                    if (syncNotice() && !historyQuarantined && boundary.current(consentState,expected) && saved != null) {
                        pickedUri = saved.pickedUri.takeIf { it.isNotBlank() }?.let(Uri::parse)
                        uploadedUrl = saved.uploadedUrl
                        currentUrl = saved.currentUrl
                        turns = saved.turns
                    }
                }
                if (pickedUri != null || uploadedUrl.isNotBlank() || currentUrl.isNotBlank() || turns.isNotEmpty()) {
                    publishConsent(boundary.setHistoricalSelection(consentState,boundary.fence(consentState),ConsentUiHistoricalMarker()))
                }
            }
        }
        if (initialUri != null && localBoundaryActive()) {
            val local = localWorkspace as? LocalTaskWorkspaceState.Local
            if (local != null && local.usable)
                localWorkspace = local.copy(message = "已有本机任务，外部选图未进入普通 AI 工作台。")
        }
        sessionReady = true
    }

    // New workbench photo/card/results are memory-only. Do not auto-save or clear the old
    // ownerless image history when an authority change cleared this page's presentation.
    // Ordinary no-photo chat writes only after a current explicit ordinary conversation action.
    LaunchedEffect(sessionReady, ordinaryPersistAllowed, chatSummary, chatCompressedUpTo, chatTurns) {
        if (!sessionReady || !ordinaryPersistAllowed || !noSelectedImage() || !syncNotice()) return@LaunchedEffect
        val mark = consentState.auth ?: return@LaunchedEffect
        val summary = chatSummary
        val compressed = chatCompressedUpTo
        val snapshot = chatTurns
        if (summary.isBlank() && snapshot.isEmpty()) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            val current = publishedConsent.get()
            if (boundary.canWriteOrdinaryHistory(current,pageOwner,mark,ordinaryPersistGate.get()) &&
                mark.same(observedWorkbenchAuth()))
                DotChatSessionStore.save(ctx,summary,compressed,snapshot)
        }
        // A disk write already underway is not revocable; never apply its old result to the new page.
        syncNotice()
    }

    fun resetCurrentMode() {
        if (!syncNotice() || !actualResumed() || localBoundaryActive()) return
        clearSelectedWorkbench()
        guide.stop()
        freshResult = null
        input = ""
        status = ""
        if (mode == AiMode.Chat) {
            chatTurns = emptyList()
            chatSummary = ""
            chatCompressedUpTo = 0
            if (!historyQuarantined) DotChatSessionStore.clear(ctx)
            toast(ctx, "已开启新的摄影对话")
        } else {
            pickedUri = null
            uploadedUrl = ""
            currentUrl = ""
            turns = emptyList()
            if (!historyQuarantined) AiSessionStore.clear(ctx)
            toast(ctx, "已重置当前修图任务")
        }
    }

    fun enterLocalMode() {
        if (!syncNotice() || !actualResumed() || !sessionReady || busy || actionBusy || localBusy || localBoundaryActive()) return
        val pendingLocal = input
        setConsentLocal(true)
        resetRequestedFor = null
        guide.stop()
        localInput = pendingLocal
        input = ""
        localNeedsClarification = false
        localResumeReviewRequired = false
        localWorkspace = LocalTaskWorkspaceState.Local(usable = false)
        localBusy = true
        scope.launch {
            try {
                val next = localIo(
                    LocalTaskWorkspaceState.Local(usable = false, message = "无法开启本机任务。不会发送内容。")
                ) { it.enter() }
                currentCoroutineContext().ensureActive()
                localWorkspace = next
                localResumeReviewRequired = needsLocalTaskResumeReview(next)
            } finally { localBusy = false }
        }
    }

    fun submitLocalText(route: LocalTaskSendRoute, raw: String) {
        if (!sessionReady || busy || actionBusy || localBusy || localWorkspace == LocalTaskWorkspaceState.Loading) return
        val previous = localWorkspace as? LocalTaskWorkspaceState.Local
        if (!syncNotice() || !actualResumed() || (previous != null && (!previous.usable || previous.pendingRevision != null || previous.revisionReviewRequired))) return
        if (previous == null) setConsentLocal(true)
        resetRequestedFor = null
        guide.stop()
        // No ordinary-session input/history may retain a local task's raw description.
        input = ""
        localInput = raw
        localNeedsClarification = route is LocalTaskSendRoute.Clarify
        if (previous == null) localWorkspace = LocalTaskWorkspaceState.Local(usable = false)
        localBusy = true
        scope.launch {
            try {
                val fallback = previous?.copy(usable = false, message = "本机任务处理失败。不会发送内容。")
                    ?: LocalTaskWorkspaceState.Local(usable = false, message = "本机任务处理失败。不会发送内容。")
                val next = localIo(fallback) { gateway ->
                    val entered = previous ?: gateway.enter()
                    when {
                        !entered.usable -> entered
                        previous == null && entered.record != null ->
                            entered.copy(message = "已恢复本机任务，请核对后再修改。新描述尚未应用。")
                        route is LocalTaskSendRoute.Draft -> gateway.draft(entered, route.parsed, raw)
                        route is LocalTaskSendRoute.Clarify -> entered.copy(message = route.message)
                        else -> entered.copy(message = "没有提交有效本机任务。")
                    }
                }
                currentCoroutineContext().ensureActive()
                localWorkspace = next
                if (previous == null) localResumeReviewRequired = needsLocalTaskResumeReview(next)
                // A failed/stale write or clarification leaves the local draft visible for user action.
                if (route is LocalTaskSendRoute.Draft && next.usable && next.record != null &&
                    next.message == null && next.record.scope != previous?.record?.scope
                ) {
                    localInput = ""
                    localNeedsClarification = false
                    localResumeReviewRequired = false
                }
            } finally { localBusy = false }
        }
    }

    fun updateLocal(reviewRestored: Boolean = false, reviewChanged: Boolean = false, block: (LocalTaskUiGateway, LocalTaskWorkspaceState.Local) -> LocalTaskWorkspaceState.Local) {
        val expected = localWorkspace as? LocalTaskWorkspaceState.Local ?: return
        if (busy || actionBusy || localBusy) return
        localBusy = true
        scope.launch {
            try {
                val next = localIo(expected.copy(usable = false, message = "无法读取本机任务。不会发送内容。")) {
                    block(it, expected)
                }
                currentCoroutineContext().ensureActive()
                if (localWorkspace === expected) {
                    localWorkspace = next
                    if (reviewRestored || (reviewChanged && next.record?.scope != expected.record?.scope)) {
                        localResumeReviewRequired = needsLocalTaskResumeReview(next)
                    }
                }
            } finally { localBusy = false }
        }
    }

    val localCameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        val originalId = openedLocalTaskId
        openedLocalTaskId = null
        // Ignore the result extras; only read the task ID already trusted when we launched.
        val current = localWorkspace as? LocalTaskWorkspaceState.Local
        if (originalId != null && current?.taskId == originalId) {
            updateLocal(reviewChanged = true) { gateway, _ -> gateway.refreshOriginal(originalId) }
        }
    }

    fun acknowledgeWrittenRevision() {
        val expected = localWorkspace as? LocalTaskWorkspaceState.Local ?: return
        if (localBusy || !expected.usable || !expected.revisionReviewRequired || expected.pendingRevision == null) return
        localBusy = true
        scope.launch {
            try {
                val next = localIo(expected.copy(usable = false, message = "无法再次核对新修订结果。")) {
                    it.acknowledgeWrittenRevision(expected)
                }
                currentCoroutineContext().ensureActive()
                if (localWorkspace !== expected) return@launch
                localWorkspace = next
                // Clear the already-written local input only after an explicit, exact readback review.
                if (next.usable && next.pendingRevision == null && !next.revisionReviewRequired &&
                    next.message == null && next.record?.scope == expected.record?.scope
                ) {
                    localInput = ""
                    localNeedsClarification = false
                    localResumeReviewRequired = false
                } else if (next.usable) {
                    localResumeReviewRequired = needsLocalTaskResumeReview(next)
                }
            } finally { localBusy = false }
        }
    }

    fun openLocalState() {
        val expected = localWorkspace as? LocalTaskWorkspaceState.Local ?: return
        if (!canOpenLocalTaskState(expected, busy || actionBusy || localBusy,
                localPendingInput(), localResumeReviewRequired)) return
        localBusy = true
        scope.launch {
            try {
                val verified = localIo(expected.copy(usable = false, message = "无法验证本机任务。")) {
                    it.verifyOpen(expected)
                }
                currentCoroutineContext().ensureActive()
                if (localWorkspace !== expected) return@launch
                localWorkspace = verified
                val record = verified.record
                if (canOpenLocalTaskState(verified, busy || actionBusy, localPendingInput(), localResumeReviewRequired) &&
                    record != null && verified.message == null && record.scope == expected.record?.scope
                ) {
                    openedLocalTaskId = record.task.taskId
                    try {
                        localCameraLauncher.launch(Intent(ctx, CameraActivity::class.java)
                            .putExtra(CameraActivity.EXTRA_PHOTO_TASK_ID, record.task.taskId))
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (_: Exception) {
                        openedLocalTaskId = null
                        localWorkspace = verified.copy(message = "本机相机入口暂时无法打开。")
                    }
                }
            } finally { localBusy = false }
        }
    }

    fun exitLocalMode() {
        val expected = localWorkspace as? LocalTaskWorkspaceState.Local ?: return
        if (localBusy || busy || actionBusy) return
        exitLocalDialog = false
        localBusy = true
        scope.launch {
            try {
                val cleared = localIo(false) { it.exit() }
                currentCoroutineContext().ensureActive()
                if (localWorkspace !== expected) return@launch
                if (cleared) {
                    localInput = ""
                    input = ""
                    localNeedsClarification = false
                    localResumeReviewRequired = false
                    openedLocalTaskId = null
                    localWorkspace = LocalTaskWorkspaceState.Legacy
                    setConsentLocal(false)
                } else {
                    localWorkspace = expected.copy(usable = false, message = "本机任务入口未成功解除，仍留在本机模式。")
                }
            } finally { localBusy = false }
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
        when (val pending = expectedLaunch) {
            is ConsentUiLaunchTicket -> {
                qController?.cancelFreshSelection(pending.qHandle,pending.route)
                publishConsent(boundary.cancelSelection(consentState,pending))
                qEligible = false
            }
            is ConsentUiLocalLaunchTicket -> publishConsent(boundary.cancelLocalSelection(consentState,pending))
        }
        expectedLaunch = null
        legacyEditorAfterPick = null
        earlyPick = null
        cancelWork()
        workMessage = "已取消本次选图。"
    }

    fun handleWorkbenchPick(result: WorkbenchPickResult) {
        if (!syncNotice()) return
        val pending = expectedLaunch ?: return
        val decision = when (pending) {
            is ConsentUiLaunchTicket -> boundary.selectionCallback(consentState,pending,pending.qHandle,
                result.route,result.nonce,actualResumed())
            is ConsentUiLocalLaunchTicket -> boundary.localSelectionCallback(consentState,pending,
                result.route,result.nonce,actualResumed())
            else -> ConsentUiCallbackDecision.DROP
        }
        if (decision == ConsentUiCallbackDecision.DROP) return // no stale/absent nonce may mutate a replacement
        if (decision == ConsentUiCallbackDecision.DEFER_UNTIL_RESUMED) {
            earlyPick = result
            return
        }
        earlyPick = null
        val uri = result.uri
        if (!result.resultOk || uri == null) {
            cancelPendingSelection(pending)
            return
        }
        if (pending is ConsentUiLocalLaunchTicket) {
            expectedLaunch = null // real result returned; a subsequent pause is no longer an expected launch
            startWork { owner ->
                val (observed,lease) = observeOrdinaryPointer()
                if (workJobOwner !== owner || !syncNotice() || !actualResumed() ||
                    boundary.localSelectionCallback(consentState,pending,result.route,result.nonce,true) !=
                        ConsentUiCallbackDecision.ACCEPT_CURRENT) return@startWork
                if (!pointerStillOrdinary(lease) || observed != LocalTaskWorkspaceState.Legacy) {
                    blockOnPointer(observed)
                    return@startWork
                }
                val next = boundary.completeLocalSelection(consentState,pending,result.route,result.nonce,true,true)
                if (next.selection !is ConsentUiSelection.LocalPreviewOnly) return@startWork
                publishConsent(next)
                if (legacyEditorAfterPick === pending) {
                    legacyEditorAfterPick = null
                    publishConsent(boundary.clearSelectionOrReset(consentState,boundary.fence(consentState)))
                    if (!pointerStillOrdinary(lease)) { blockOnPointer(observed); return@startWork }
                    // Preserve the ordinary user's direct manual editor action using this exact local pick.
                    ctx.startActivity(Intent(ctx,PhotoEditorActivity::class.java)
                        .putExtra(PhotoEditorActivity.EXTRA_IMAGE_URI,uri.toString()))
                } else {
                    selectedLocalUri = uri
                    sourceCandidate = null
                    workMessage = "已选择本机照片。云端处理需要重新可信选图并明确确认。"
                }
            }
            return
        }
        pending as ConsentUiLaunchTicket
        val controller = qController ?: return
        expectedLaunch = null // returned from the picker; background now revokes, not preserves launch
        startWork { owner ->
            val accepted = withContext(Dispatchers.IO) {
                controller.acceptFreshSelection(pending.qHandle,pending.route,foreground.get())
            }
            currentCoroutineContext().ensureActive()
            if (workJobOwner !== owner || !syncNotice() || !actualResumed() ||
                qController !== controller || consentState.launch !== pending ||
                boundary.selectionCallback(consentState,pending,pending.qHandle,result.route,result.nonce,true) !=
                    ConsentUiCallbackDecision.ACCEPT_CURRENT) return@startWork
            val candidate = if (accepted == null) null else when (result.route) {
                ConsentFreshSelectionRoute.PICKER -> ConsentLocalImageCandidate.currentMediaResult(uri)
                ConsentFreshSelectionRoute.EDITOR -> ConsentLocalImageCandidate.currentEditorResult(uri)
            }
            if (accepted != null && candidate == null) { controller.clearSource(); controller.setRemoteEligible(false) }
            val admitted = accepted.takeIf { candidate != null }
            val next = boundary.completeSelection(consentState,pending,pending.qHandle,result.route,result.nonce,true,admitted)
            publishConsent(next)
            expectedLaunch = null
            qEligible = admitted != null
            if (admitted != null && next.selection is ConsentUiSelection.Fresh) {
                selectedLocalUri = uri
                sourceCandidate = candidate
                workMessage = "已选择当前照片。联网精修需单独确认。"
                AppHaptics.confirm(view)
            } else {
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
            result.resultCode == android.app.Activity.RESULT_OK))
    }

    fun launchWorkbenchSelection(route: ConsentFreshSelectionRoute, editorUri: Uri? = null,
        localOnly: Boolean = false, openLegacyEditor: Boolean = false) {
        if (!syncNotice() || !actualResumed() || !sessionReady || localBoundaryActive() ||
            busy || actionBusy || localBusy || workJob != null || expectedLaunch != null ||
            (route == ConsentFreshSelectionRoute.EDITOR && (editorUri == null || selectedLocalUri != editorUri)) ||
            (openLegacyEditor && (!localOnly || route != ConsentFreshSelectionRoute.PICKER || !noSelectedImage()))) return
        val originNotice = consentState.auth
        ordinaryPersistAllowed = false
        ordinaryPersistGate.set(false)
        guide.stop()
        clearSelectedWorkbench()
        input = ""
        // An unavailable cloud session may still use the already-permitted in-app local picker;
        // a Q rejection after beginning never silently falls back to this route.
        val controller = if (!localOnly && consentState.auth?.available == true) ensureQ() else null
        if (!syncNotice() || originNotice?.same(consentState.auth) != true) return
        val useLocal = localOnly || consentState.auth?.available != true || controller == null
        val expected = boundary.fence(consentState)
        startWork { owner ->
            val (observed,lease) = observeOrdinaryPointer()
            if (workJobOwner !== owner || !syncNotice() || !actualResumed() ||
                !boundary.current(consentState,expected)) return@startWork
            if (observed != LocalTaskWorkspaceState.Legacy || !pointerStillOrdinary(lease)) {
                blockOnPointer(observed)
                return@startWork
            }
            val nonce = UUID.randomUUID().toString()
            if (useLocal) {
                val next = boundary.beginLocalSelection(consentState,expected,route,nonce)
                val ticket = next.localLaunch ?: return@startWork
                publishConsent(next)
                expectedLaunch = ticket
                if (openLegacyEditor) legacyEditorAfterPick = ticket
            } else {
                val q = requireNotNull(controller)
                val handle = withContext(Dispatchers.IO) { q.beginFreshSelection(route) }
                currentCoroutineContext().ensureActive()
                if (workJobOwner !== owner || !syncNotice() || !actualResumed() ||
                    qController !== q || !boundary.current(consentState,expected)) {
                    if (handle != null) q.cancelFreshSelection(handle,route)
                    return@startWork
                }
                if (handle == null) {
                    qEligible = false
                    workMessage = "选图状态无法确认，请重选或使用本机编辑。"
                    return@startWork
                }
                qEligible = false
                val next = boundary.beginSelection(consentState,expected,handle,route,nonce)
                val ticket = next.launch
                if (ticket == null) { q.cancelFreshSelection(handle,route); return@startWork }
                publishConsent(next)
                expectedLaunch = ticket
            }
            try {
                if (route == ConsentFreshSelectionRoute.PICKER)
                    picker.launch(PhotoPickerActivity.intent(ctx,maxCount = 1)
                        .putExtra(PhotoPickerActivity.EXTRA_CONSENT_SELECTION_REQUEST,nonce))
                else editorLauncher.launch(Intent(ctx,PhotoEditorActivity::class.java)
                    .putExtra(PhotoEditorActivity.EXTRA_IMAGE_URI,requireNotNull(editorUri).toString())
                    .putExtra(PhotoPickerActivity.EXTRA_CONSENT_SELECTION_REQUEST,nonce))
            } catch (_: Exception) {
                cancelPendingSelection(expectedLaunch)
                workMessage = "无法打开所选本机页面。"
            }
        }
    }

    // Preserve only an already-launched non-grant picker ticket across its expected round trip.
    DisposableEffect(lifecycle,pageOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    foreground.set(true)
                    syncNotice()
                    publishConsent(boundary.resume(consentState,pageOwner,qController))
                    earlyPick?.let(::handleWorkbenchPick)
                }
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    themeForegroundEpoch.invalidate()
                    latestThemeFeedback = null
                    foreground.set(false)
                    val qTicket = expectedLaunch as? ConsentUiLaunchTicket
                    val localTicket = expectedLaunch as? ConsentUiLocalLaunchTicket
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

    fun handleChatAction(action: AiChatAction) {
        if (!syncNotice() || !actualResumed() || localBoundaryActive() || !noSelectedImage()) return
        AppHaptics.tap(view)
        guide.stop()
        manualShortcut(action)?.let {
            guide.open(it, false)
            return
        }
        if (action.type == "prepare" && action.target == "camera") {
            val preset = CapturePreset.entries.firstOrNull { it.key == action.extra }
            if (preset == null) toast(ctx, "当前版本暂不支持这个拍摄预设")
            else ctx.startActivity(Intent(ctx, CameraActivity::class.java).putExtra("capturePreset", preset.key))
            return
        }
        when (action.target) {
            "map", "local_map" -> guide.open(AppShortcut.Map, false)
            "settings" -> ctx.startActivity(Intent(ctx, SettingsActivity::class.java))
            "camera" -> ctx.startActivity(Intent(ctx, CameraActivity::class.java))
            "ai_task" -> writeWorkbenchMode(AiMode.Task)
            "photo_editor" -> launchWorkbenchSelection(ConsentFreshSelectionRoute.PICKER,localOnly = true,openLegacyEditor = true)
            "create_post" -> ctx.startActivity(Intent(ctx, CreatePostActivity::class.java))
            "search" -> ctx.startActivity(Intent(ctx, FeedSearchActivity::class.java).putExtra("query", action.extra))
            "gallery" -> ctx.startActivity(Intent(ctx, GalleryActivity::class.java))
            "my_photos" -> ctx.startActivity(Intent(ctx, MyPhotosActivity::class.java))
            "my_favorites" -> ctx.startActivity(Intent(ctx, MyFavoritesActivity::class.java))
            "user_info" -> ctx.startActivity(Intent(ctx, UserInfoActivity::class.java))
            else -> toast(ctx, "这个入口暂不可用，请更新应用后重试")
        }
    }

    fun openSelectedInLocalEditor() {
        val uri = selectedLocalUri ?: return
        // For an editor output only the actual matching fresh editor result could later feed Q.
        launchWorkbenchSelection(ConsentFreshSelectionRoute.EDITOR,uri,
            localOnly = consentState.selection is ConsentUiSelection.LocalPreviewOnly)
    }

    fun publishSelectedLocal() {
        if (!syncNotice() || !actualResumed() || localBoundaryActive() || workJob != null) return
        val uri = selectedLocalUri ?: return
        val fence = boundary.fence(consentState)
        startWork { owner ->
            val (observed,lease) = observeOrdinaryPointer()
            if (workJobOwner !== owner || !syncNotice() || !actualResumed() ||
                !boundary.current(consentState,fence) || selectedLocalUri != uri) return@startWork
            if (observed != LocalTaskWorkspaceState.Legacy || !pointerStillOrdinary(lease)) {
                blockOnPointer(observed)
                return@startWork
            }
            AppHaptics.tap(view)
            ctx.startActivity(CreatePostActivity.intent(ctx,uri))
        }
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
            localBoundaryActive() || workJob != null || expectedLaunch != null ||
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
        startWork { owner ->
            val handle = withContext(Dispatchers.IO) { controller.approve(card) }
            if (!workCurrent(owner,ticket,raw)) {
                if (handle != null) controller.cancelExecution(handle)
                return@startWork
            }
            if (handle == null) {
                publishConsent(boundary.promptWritten(consentState,boundary.fence(consentState)))
                workPreview = null
                workMessage = "确认已失效，未发送。"
                return@startWork
            }
            val approved = boundary.markApproved(consentState,ticket,raw,card,displayed,handle)
            val executing = boundary.markExecutionStarted(approved,ticket,raw,handle)
            if ((executing.active?.stage as? ConsentUiOperationStage.Executing)?.handle !== handle) {
                controller.cancelExecution(handle)
                return@startWork
            }
            publishConsent(executing)
            workPreview = null
            val result = withContext(Dispatchers.IO) { controller.execute(handle) }
            if (!workCurrent(owner,ticket,raw)) return@startWork
            val finished = boundary.applyOutcome(consentState,ticket,raw,handle,result)
            if (finished === consentState) return@startWork
            publishConsent(finished)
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

    fun sendLegacyChat(raw: String, approvedPreset: CapturePreset? = null) {
        val text = raw.trim()
        if (text.isEmpty() || busy || localBoundaryActive() || !sessionReady ||
            !syncNotice() || !actualResumed() || !noSelectedImage()) return
        guide.stop()
        val preset = approvedPreset
        // Actual theme decisions are consumed only by the dedicated local tool below.
        val shortcut = if (preset == null) ordinaryNonThemeShortcutFor(text) else null
        if (shortcut == null && preset == null && !UserManager.isLoggedIn) {
            needLogin = true
            toast(ctx,"登录后可以使用 AI 聊天")
            return
        }
        if (shortcut != null || preset != null) {
            if (mode != AiMode.Chat) writeWorkbenchMode(AiMode.Chat)
            if (!syncNotice() || !actualResumed() || !noSelectedImage()) return
        }
        input = ""
        val run = Any()
        val fence = boundary.fence(consentState)
        val frozenToken = UserManager.token
        legacyRun = run
        publishedLegacyRun.set(run)
        pauseUncertainty = false
        if (!historyQuarantined) {
            ordinaryPersistGate.set(true)
            ordinaryPersistAllowed = true
        }
        busy = true
        fun current(): Boolean = legacyRun === run && syncNotice() && actualResumed() &&
            boundary.current(consentState,fence) && !localBoundaryActive() && noSelectedImage()
        fun workerCurrent(): Boolean = publishedLegacyRun.get() === run && foreground.get() &&
            publishedConsent.get().let { state ->
                state.auth?.same(observedWorkbenchAuth()) == true && boundary.current(state,fence) &&
                    state.local == ConsentUiLocalBoundary.ORDINARY && state.selection === ConsentUiSelection.None &&
                    state.launch == null && state.localLaunch == null
            }
        if (shortcut != null || preset != null) {
            val action = preset?.action() ?: requireNotNull(shortcut).let {
                AiChatAction(type = "app_shortcut",target = if (it == AppShortcut.Map) "map" else "settings",
                    label = it.title,subtitle = "前往" + it.path,extra = it.name)
            }
            val answer = preset?.advice ?: requireNotNull(shortcut).let {
                when (it) {
                    AppShortcut.Map -> "你可以从首页进入本地地图，查看实际机位。"
                    AppShortcut.Settings -> "在我的页面中可以打开设置。"
                    else -> "可以在" + it.path + "找到" + it.title + "。"
                }
            }
            val pending = DotChatTurn(text,"",toolsUsed = listOf("意图识别",if (preset == null) "应用导航" else "匹配相机预设"))
            streamingTurn = pending
            status = "正在准备入口…"
            val generation = guide.generation
            val job = detachedScope.launch(start = CoroutineStart.LAZY) {
                try {
                    revealDotText(answer) { if (current()) streamingTurn = pending.copy(reply = it) }
                    if (current()) {
                        chatTurns = chatTurns + pending.copy(reply = answer,actions = listOf(action))
                        if (shortcut != null && guide.generation == generation) guide.offer(shortcut)
                    }
                } finally {
                    if (legacyRun === run) {
                        legacyRun = null; publishedLegacyRun.set(null); legacyJob = null
                        streamingTurn = null; busy = false; status = ""
                    }
                }
            }
            legacyJob = job
            job.start()
            return
        }
        status = "正在思考…"
        streamingTurn = DotChatTurn(userText = text,reply = "")
        val recentWindow = chatTurns.drop(chatCompressedUpTo.coerceIn(0,chatTurns.size))
        val historyPayload = buildList {
            recentWindow.forEach { t ->
                if (t.userText.isNotBlank()) add(AiChatHistoryItem("user",t.userText))
                if (t.reply.isNotBlank() && !t.failed) add(AiChatHistoryItem("assistant",t.reply))
            }
        }
        val request = AiChatRequest(message = text,history = historyPayload,context_summary = chatSummary,
            local_date = SimpleDateFormat("yyyy-MM-dd",Locale.US).format(Date()))
        val job = detachedScope.launch(start = CoroutineStart.LAZY) {
            try {
                suspend fun ask(body: AiChatRequest) = withContext(Dispatchers.IO) {
                    if (!workerCurrent()) throw CancellationException("Ordinary workspace changed")
                    streamDotReply("Bearer " + frozenToken,body) { kind,value ->
                        scope.launch {
                            if (!current()) return@launch
                            val showing = streamingTurn ?: return@launch
                            when (kind) {
                                "text" -> streamingTurn = showing.copy(reply = value)
                                "status" -> status = value
                                "tool" -> {
                                    streamingTurn = showing.copy(toolsUsed = (showing.toolsUsed + value).distinct())
                                    status = "正在准备工具…"
                                }
                            }
                        }
                    }
                }
                var resp = ask(request)
                if (!current()) return@launch
                // Preserve the original no-photo chat's client tool only while it remains current.
                if (resp.need_client_tool == "get_user_location") {
                    status = resp.tool_reason.ifBlank { "AI 正在请求手机位置" }
                    var locError = ""
                    val now = System.currentTimeMillis()
                    val cacheFresh = userLat != null && userLng != null && now - lastLocateTimeMs <= 3 * 60_000L
                    if (!cacheFresh) {
                        if (!LocationHelper.hasPermission(ctx)) locError = "未授予定位权限"
                        else {
                            val fix = LocationHelper.locateDetailed(ctx,timeoutMs = 4500L)
                            if (!current()) return@launch
                            if (fix != null && !fix.isCoarse) {
                                userLat = fix.latitude; userLng = fix.longitude; lastLocateTimeMs = now
                                val geo = LocationHelper.reverseGeocode(ctx,fix.latitude,fix.longitude)
                                if (!current()) return@launch
                                if (geo.isNotBlank()) userLocationLabel = geo
                            } else locError = "暂时未获取 GPS 位置"
                        }
                    }
                    if (!current()) return@launch
                    status = if (userLat != null) "已定位，正在计算…" else "正在思考…"
                    resp = ask(request.copy(
                        latitude = userLat.takeIf { locError.isBlank() },
                        longitude = userLng.takeIf { locError.isBlank() },
                        location_name = userLocationLabel,location_attempted = true,location_error = locError))
                }
                if (!current()) return@launch
                if (resp.context_summary.isNotBlank()) {
                    chatSummary = resp.context_summary
                    if (resp.compressed) chatCompressedUpTo = (chatTurns.size - 2).coerceAtLeast(0)
                }
                chatTurns = chatTurns + DotChatTurn(userText = text,
                    reply = resp.reply.ifBlank { "我刚才没有说清楚，可以再问我一次。" },
                    provider = resp.provider,refusedOffTopic = resp.refused_off_topic,failed = false,
                    actions = resp.actions,nearbySpots = resp.nearby_spots,astronomy = resp.astronomy,
                    toolsUsed = (streamingTurn?.toolsUsed.orEmpty() + resp.tools_used).distinct())
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: HttpException) {
                val detail = ApiClient.parseAgentError(error.response()?.errorBody()?.string())
                if (current()) chatTurns = chatTurns + DotChatTurn(text,
                    detail?.message?.ifBlank { null } ?: "请求失败，请稍后重新尝试（HTTP "+error.code()+"）。",failed = true)
            } catch (_: Exception) {
                if (current()) chatTurns = chatTurns + DotChatTurn(text,"请求未完成，请稍后再试。",failed = true)
            } finally {
                if (legacyRun === run) {
                    legacyRun = null; publishedLegacyRun.set(null); legacyJob = null
                    streamingTurn = null; busy = false; status = ""
                }
            }
        }
        legacyJob = job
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
    /** Both the T1 UI fence and the real P lease participate; guest is not a remote grant. */
    fun themeRouteIdle(images: ConsentUiImagePresence): Boolean =
        sessionReady && themeForeground() && !localBoundaryActive() && !busy && !actionBusy &&
            consentState.local == ConsentUiLocalBoundary.ORDINARY && images.allKnown &&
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
            themeForegroundEpoch.isCurrent(feedback.foregroundMark) && pointerStillOrdinary(feedback.pointerLease) &&
            themeAccountCurrent(feedback.account,verifyAuthority) &&
            (!verifyAuthority || themeNoticeCurrent(feedback.fence))
    LaunchedEffect(sessionGeneration,localWorkspace,consentState,sessionReady) {
        latestThemeFeedback?.let { if (!themeFeedbackCurrent(it,true)) latestThemeFeedback = null }
    }

    val actualThemePort=remember {
        object:LocalThemeSettingsPort {
            override fun read()=ThemePortReadback(ThemeMode.exact(ThemeRuntime.mode),
                ThemeMode.exact(SettingsManager.themeMode))
            // Enum only: no arbitrary setting key or model string. No real observed
            // mutation generation is available on ThemeRuntime, so no undo is claimed.
            override fun set(mode:ThemeMode) {
                check(android.os.Looper.myLooper()==android.os.Looper.getMainLooper())
                ThemeRuntime.set(mode.id)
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

    /** Only a recognized Legacy theme candidate may reach this synchronous local setter. */
    fun handleLocalThemeRequest(request: LegacyDispatchRequest, pointerLease: InactiveTaskPointerLease,
        launch: ThemeLocalLaunch) {
        val page = launch.scope
        val account = launch.account
        fun samePageForFeedback() = themeLaunchCurrent(request,launch) && !localBusy &&
            pointerStillOrdinary(pointerLease)
        fun currentFence(): ThemeExecutionFence? {
            val now = currentThemeScope() ?: return null
            val images = currentImages()
            return ThemeExecutionFence(now,
                ordinaryReady = samePageForFeedback() && noThemeSelection(images),
                foreground = themeForeground(),inactivePointerLeaseCurrent = pointerStillOrdinary(pointerLease),
                pickedUriPresent = images.pickedUri == true,currentUrlPresent = images.currentUrl == true,
                uploadedUrlPresent = images.uploadedUrl == true)
        }
        if (!samePageForFeedback()) return
        val observed = try { actualThemePort.read() } catch (_: Exception) { null }
        val capability = ThemeCapabilityEvidence(page,"theme_cap_"+UUID.randomUUID(),ThemeMode.entries.toSet(),
            observed?.runtimeMode,observed?.preferenceMode,observed?.settingGeneration,
            directApplyInstalled = true,settingsHandoffInstalled = true)
        val context = ThemeIntentContext(page,ThemeDomain.APP_ACTION,!noThemeSelection(launch.images),
            localBoundaryActive(),themeForeground(),capability)
        val decision = themePlanner.plan(request.text,context).decision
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
            is ThemeDecision.DirectApply -> {
                val result = themeExecutor.execute(decision.action,context,::currentFence,actualThemePort)
                offerSettings = result is ThemeExecutionResult.Unknown || result is ThemeExecutionResult.NotApplied
                describe(result)
            }
            is ThemeDecision.AlreadySet -> describe(themeExecutor.confirmAlreadySet(decision.mode,context,::currentFence,actualThemePort))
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
        if (!samePageForFeedback()) return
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
            !pointerStillOrdinary(pointerLease)) return
        if (previousUnknown) pauseUncertainty = true
        val feedbackScope = currentThemeScope() ?: return
        val actions = if ((offerSettings || directManual) && mayOpen) listOf(AiChatAction(type="app_shortcut",
            target="settings",label="查看外观设置",subtitle="手动选择主题",extra=AppShortcut.ThemeMenu.name)) else emptyList()
        val feedback = LocalThemeFeedback(feedbackScope,account,pointerLease,launch.foregroundMark,
            boundary.fence(consentState),currentImages(),DotChatTurn(userText="",reply=reply,actions=actions,
                toolsUsed=listOf("本机主题")),actions.isNotEmpty())
        if (directManual && mayOpen && noThemeSelection(currentImages()) && themeFeedbackCurrent(feedback,true)) {
            try {
                ctx.startActivity(Intent(ctx,SettingsActivity::class.java))
                latestThemeFeedback = null
                return
            } catch (_: Exception) { /* Keep the exact local handoff card available. */ }
        }
        latestThemeFeedback = feedback
    }

    // Dedicated local route: the T1 no-image legacy dispatcher remains untouched.
    fun dispatchThemeAfterPointerCheck(route: LocalTaskSendRoute.Legacy, text: String,
        images: ConsentUiImagePresence) {
        if (!syncNotice() || localBusy || !themeRouteIdle(images) || currentImages() != images) {
            toast(ctx,"当前操作或本机入口尚未核实，主题未修改。")
            return
        }
        val page = currentThemeScope()
        val account = currentThemeAccount()
        val fence = boundary.fence(consentState)
        if (page == null || account == null || !themeNoticeCurrent(fence)) return
        val request = LegacyDispatchRequest(legacyDispatchSnapshot(),route,text)
        val launch = ThemeLocalLaunch(page,account,themeForegroundEpoch.capture(),fence,images)
        localBusy = true
        scope.launch {
            try {
                val (observed,lease) = observeOrdinaryPointer()
                currentCoroutineContext().ensureActive()
                if (!syncNotice() || !themeLaunchCurrent(request,launch)) return@launch
                if (observed != LocalTaskWorkspaceState.Legacy || lease == null || !pointerStillOrdinary(lease)) {
                    blockOnPointer(observed)
                    return@launch
                }
                localBusy = false
                handleLocalThemeRequest(request,lease,launch)
            } finally { localBusy = false }
        }
    }

    /** A later explicit click needs the SAME inactive pointer lease and fresh actual read. */
    fun openThemeFeedback(feedback: LocalThemeFeedback) {
        if (latestThemeFeedback !== feedback || !feedback.manualSettings || !syncNotice() || localBusy ||
            !noThemeSelection(currentImages()) || !themeFeedbackCurrent(feedback,true)) return
        localBusy = true
        scope.launch {
            try {
                val (observed,lease) = observeOrdinaryPointer()
                currentCoroutineContext().ensureActive()
                if (latestThemeFeedback !== feedback || !syncNotice() || !actualResumed() ||
                    !boundary.current(consentState,feedback.fence)) return@launch
                if (observed != LocalTaskWorkspaceState.Legacy || lease !== feedback.pointerLease || !pointerStillOrdinary(lease)) {
                    latestThemeFeedback = null
                    blockOnPointer(observed)
                    return@launch
                }
                if (!noThemeSelection(currentImages()) || !themeFeedbackCurrent(feedback,true)) return@launch
                localBusy = false
                latestThemeFeedback = null
                try { ctx.startActivity(Intent(ctx,SettingsActivity::class.java)) }
                catch (_: Exception) { toast(ctx,"外观设置暂时无法打开。") }
            } finally { localBusy = false }
        }
    }

    /** No-image legacy dispatch only, after the current private-pointer read. */
    fun dispatchLegacyAfterPointerCheck(route: LocalTaskSendRoute, text: String) {
        if (!syncNotice() || !actualResumed() || !sessionReady || busy || actionBusy || localBusy ||
            localBoundaryActive() || !noSelectedImage()) return
        if (boundary.routeSend(consentState,route,currentImages()) !is ConsentUiSendDecision.LegacyNoImage) return
        val request = LegacyDispatchRequest(legacyDispatchSnapshot(),route,text)
        val fence = boundary.fence(consentState)
        localBusy = true
        scope.launch {
            try {
                val restored = localIo<LocalTaskWorkspaceState>(
                    LocalTaskWorkspaceState.Local(usable = false,message = "本机任务状态无法核验，输入未发送。")
                ) { it.restore() }
                currentCoroutineContext().ensureActive()
                if (!syncNotice() || !actualResumed() || !boundary.current(consentState,fence)) return@launch
                when (decideLegacyDispatch(request,legacyDispatchSnapshot(),localWorkspace,restored,
                    readyAndIdle = sessionReady && localBusy && !busy && !actionBusy)) {
                    LegacyDispatchDecision.REFRESH_LOCAL -> {
                        setConsentLocal(true)
                        resetRequestedFor = null
                        guide.stop()
                        localInput = ""
                        localNeedsClarification = false
                        openedLocalTaskId = null
                        localWorkspace = (restored as? LocalTaskWorkspaceState.Local)?.let { observed ->
                            observed.copy(message = observed.message ?: "发现本机任务，请先核对，输入未发送。")
                        } ?: LocalTaskWorkspaceState.Local(usable = false,message = "无法核验本机任务，输入未发送。")
                        localResumeReviewRequired = needsLocalTaskResumeReview(localWorkspace)
                    }
                    LegacyDispatchDecision.STALE -> if (!localBoundaryActive())
                        toast(ctx,"会话或选图已变化，本次未发送。")
                    LegacyDispatchDecision.DISPATCH -> {
                        if (!boundary.canDispatchLegacy(consentState,fence,request.route,currentImages(),
                            pointerStillOrdinary = restored == LocalTaskWorkspaceState.Legacy)) return@launch
                        localBusy = false
                        when (val approved = request.route) {
                            is LocalTaskSendRoute.LegacyPreset -> sendLegacyChat(request.text,approvedPreset = approved.preset)
                            is LocalTaskSendRoute.Legacy -> if (approved.chat) sendLegacyChat(request.text)
                            else -> Unit
                        }
                    }
                }
            } finally { localBusy = false }
        }
    }

    /** All typed, quick, and voice text passes private preflight before any cloud decision. */
    fun send(raw: String) {
        if (raw.isBlank() || !syncNotice() || !actualResumed() || !sessionReady || busy || actionBusy || localBusy) return
        latestThemeFeedback = null
        val local = localWorkspace as? LocalTaskWorkspaceState.Local
        if (local != null && (!local.usable || local.pendingRevision != null || local.revisionReviewRequired)) return
        val images = currentImages()
        val route = routeLocalTaskSend(
            raw = raw,indexReady = localWorkspace != LocalTaskWorkspaceState.Loading,
            localMode = localBoundaryActive(),activeTask = local?.taskId != null,
            legacyChatMode = mode == AiMode.Chat,hasLegacyImage = !images.definitelyNone,
            exactLegacyPreset = { capturePresetFor(raw.trim()) },
            legacyShortcut = { appShortcutFor(raw.trim()) != null }
        )
        // Keep private Draft/Clarify and exact legacy presets first. A recognized APP theme
        // is consumed here even when its local action is blocked; never reinterpret it as
        // selected-image consent, pick-a-photo, ordinary transport, or the old Guide.
        if (route is LocalTaskSendRoute.Legacy) {
            val text = raw.trim()
            val previewPage = currentThemeScope() ?: ThemePageScope(themeWorkspaceId,1L)
            val selected = !noThemeSelection(images)
            val preview = themePlanner.plan(text,ThemeIntentContext(previewPage,ThemeDomain.APP_ACTION,
                selected,localBoundaryActive(),themeForeground())).decision
            if (handleThemeLocally(text,preview,selected)) {
                dispatchThemeAfterPointerCheck(route,text,images)
                return
            }
        }
        when (val routed = boundary.routeSend(consentState,route,images)) {
            is ConsentUiSendDecision.Local -> submitLocalText(routed.route,raw)
            is ConsentUiSendDecision.LegacyNoImage -> dispatchLegacyAfterPointerCheck(routed.route,raw.trim())
            ConsentUiSendDecision.SelectPhoto -> workMessage = "请先选择需要处理的本机照片。"
            ConsentUiSendDecision.ReselectForCloud -> workMessage =
                "本机预览不会联网。云端操作请重新可信选图，或移除图片后普通聊天。"
            ConsentUiSendDecision.WorkChoice, ConsentUiSendDecision.ConfirmTextOnly -> {
                // The selected prompt is frozen exactly as written, not trimmed/rebuilt from history.
                writeWorkbenchPrompt(raw)
                val fence = boundary.fence(consentState)
                if (routed === ConsentUiSendDecision.WorkChoice) workChoice = WorkbenchChoice(fence,raw)
                else startConsentOperation(ConsentPageRequest.TEXT_ONLY,raw,fence)
            }
            ConsentUiSendDecision.Blocked -> Unit
        }
    }

    val aiBackdrop = rememberLayerBackdrop()
    val colors = AppColor
    val renderedFence = boundary.fence(consentState)
    val renderedSelection = selectedLocalUri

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
                modifier = Modifier.fillMaxSize().padding(top = topHeight, bottom = dockHeight).clipToBounds(),
                contentPadding = PaddingValues(horizontal = Space.l, vertical = Space.m),
                verticalArrangement = Arrangement.spacedBy(Space.m)
            ) {
                if (localBoundaryActive()) {
                    item {
                        LocalTaskWorkspacePanel(
                            state = localWorkspace,
                            busy = localBusy,
                            pendingInput = localPendingInput(),
                            reviewRequired = localResumeReviewRequired,
                            onRetry = { updateLocal(reviewRestored = true) { gateway, expected -> gateway.retry(expected) } },
                            onReview = {
                                val current = localWorkspace as? LocalTaskWorkspaceState.Local
                                if (current?.revisionReviewRequired == true) {
                                    acknowledgeWrittenRevision()
                                } else if (!localBusy && !localPendingInput() && current?.usable == true &&
                                    current.pendingRevision == null && needsLocalTaskResumeReview(current)
                                ) localResumeReviewRequired = false
                            },
                            onEdit = {
                                val current = localWorkspace as? LocalTaskWorkspaceState.Local
                                val record = current?.record
                                if (!localBusy && current?.usable == true && current.pendingRevision == null &&
                                    !current.revisionReviewRequired && record != null && record.phase in setOf(TaskPhase.DRAFT, TaskPhase.READY, TaskPhase.AWAITING_CONFIRM) &&
                                    record.approval?.claimed != true
                                ) {
                                    localInput = record.history.forTaskDisplay().lastOrNull().orEmpty()
                                    localNeedsClarification = true
                                }
                            },
                            onDiscardPending = {
                                val current = localWorkspace as? LocalTaskWorkspaceState.Local
                                if (!localBusy && current?.pendingRevision == null && current?.revisionReviewRequired != true) {
                                    localInput = ""
                                    localNeedsClarification = false
                                    if (current?.usable == true) localWorkspace = current.copy(message = null)
                                }
                            },
                            onConfirm = {
                                val current = localWorkspace as? LocalTaskWorkspaceState.Local
                                if (canContinueLocalTask(current, TaskPhase.DRAFT, busy || actionBusy || localBusy,
                                        localPendingInput(), localResumeReviewRequired)) {
                                    updateLocal { gateway, expected -> gateway.confirm(expected) }
                                }
                            },
                            onOpenState = ::openLocalState,
                            onExit = { exitLocalDialog = true }
                        )
                    }
                } else if (!noSelectedImage() || workChoice != null || consentState.active != null || consentState.finished != null) {
                    item {
                        WorkbenchSourcePanel(
                            model = displayModel,
                            historical = hasImage && displayModel == null && consentState.selection !is ConsentUiSelection.AcceptedRemote,
                            accepted = consentState.selection is ConsentUiSelection.AcceptedRemote,
                            localOnly = consentState.selection is ConsentUiSelection.LocalPreviewOnly,
                            enabled = !busy && !workBusy && !actionBusy && !localBusy && expectedLaunch == null,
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
                                if (syncNotice() && actualResumed() && !localBoundaryActive() &&
                                    boundary.current(consentState,renderedFence)) {
                                    clearSelectedWorkbench()
                                    input = ""
                                    if (!historyQuarantined) AiSessionStore.clear(ctx) // explicit user clear, not authority quarantine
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
                    if (chatSummary.isNotBlank()) {
                        item { DotMemoryBanner(summary = chatSummary) }
                    }
                    if (chatTurns.isEmpty() && !busy) {
                        item {
                            DotChatEmptyHero(username = UserManager.username,locationLabel = userLocationLabel,
                                onQuickPrompt = { prompt -> if (boundary.current(consentState,renderedFence)) send(prompt) })
                        }
                    }
                    items(chatTurns) { cTurn ->
                        TurnUserBubble(cTurn.userText)
                        DotChatAiBlock(
                            turn = if (guide.pending != null && cTurn === chatTurns.lastOrNull())
                                cTurn.copy(actions = emptyList()) else cTurn,
                            onActionClick = { act ->
                                if (boundary.current(consentState,renderedFence) && chatTurns.any { it === cTurn })
                                    handleChatAction(act)
                            },
                            onSpotClick = { spot ->
                                if (syncNotice() && actualResumed() && noSelectedImage() && !localBoundaryActive() &&
                                    boundary.current(consentState,renderedFence) && chatTurns.any { it === cTurn }) {
                                    AppHaptics.tap(view)
                                    guide.stop()
                                    val id = spot.post_id
                                    val destination = if (id != null && id > 0) FeedPostDetailActivity.intent(ctx,id)
                                        else Intent(ctx,FeedSearchActivity::class.java).putExtra("query",spot.name)
                                    ctx.startActivity(destination)
                                }
                            }
                        )
                    }
                } else {
                    item {
                        AiEmptyHero(hasImage = false,
                            onPickImage = { if (boundary.current(consentState,renderedFence))
                                launchWorkbenchSelection(ConsentFreshSelectionRoute.PICKER) },
                            onQuickPrompt = { prompt -> if (boundary.current(consentState,renderedFence)) send(prompt) })
                    }
                }
                if (!localBoundaryActive() && pauseUncertainty) item {
                    Text("上一次联网操作已停止；已经发送的请求可能仍产生费用，不会自动重试。",
                        color = AppColor.accent,fontSize = FontSize.label)
                }
                if (!localBoundaryActive() && workMessage.isNotBlank()) item {
                    Text(workMessage,color = AppColor.textSecondary,fontSize = FontSize.label)
                }
                streamingTurn?.takeIf { !localBoundaryActive() && noSelectedImage() }?.let { turn ->
                    item {
                        TurnUserBubble(turn.userText)
                        DotChatAiBlock(turn, onActionClick = {}, onSpotClick = {}, progress = status)
                    }
                }
                latestThemeFeedback?.takeIf { themeFeedbackCurrent(it,false) }?.let { feedback ->
                    item {
                        DotChatAiBlock(feedback.turn,onActionClick={ action ->
                            if (action.type == "app_shortcut" && action.target == "settings" &&
                                action.extra == AppShortcut.ThemeMenu.name) openThemeFeedback(feedback)
                        },onSpotClick={})
                    }
                }
            }
        }

        AiTopBar(
            onBack = onBack,
            working = busy || localBusy || workBusy,
            onReset = { if (canResetMode()) resetRequestedFor = currentResetToken() },
            mode = mode,
            canReset = canReset,
            modifier = Modifier.align(Alignment.TopCenter).onSizeChanged {
                topHeight = with(density) { it.height.toDp() }
            }
        )

        resetRequestedFor?.takeIf { !localBoundaryActive() }?.let { requestedToken ->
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
        if (localBoundaryActive()) {
            val current = localWorkspace as? LocalTaskWorkspaceState.Local
            val record = current?.record
            val editable = record == null || (record.phase in setOf(
                TaskPhase.DRAFT, TaskPhase.READY, TaskPhase.AWAITING_CONFIRM
            ) && record.approval?.claimed != true)
            LocalTaskInputDock(
                modifier = dockModifier,
                value = localInput,
                onValueChange = {
                    val latest = localWorkspace as? LocalTaskWorkspaceState.Local
                    if (!localBusy && latest?.usable == true && latest.pendingRevision == null &&
                        !latest.revisionReviewRequired) localInput = it
                },
                enabled = sessionReady && current?.usable == true && current.pendingRevision == null &&
                    !current.revisionReviewRequired && editable && !localBusy && !busy && !actionBusy,
                editing = record != null,
                onSend = { send(localInput) }
            )
        } else {
            // The local dock is separate; it never composes the ordinary voice/attachment controls.
            AiInputDock(
                backdrop = aiBackdrop,
                guide = guide,
                modifier = dockModifier,
                mode = mode,
                onModeChange = { if (!localBoundaryActive() && mode != it && !busy && !workBusy &&
                    boundary.current(consentState,renderedFence)) writeWorkbenchMode(it) },
                value = input,
                onValueChange = { if (!localBoundaryActive() && sameInputOwner(renderedFence)) writeWorkbenchPrompt(it) },
                busy = busy || workBusy || localBusy,
                needLogin = needLogin,
                pickedModel = displayModel,
                selectedImagePresent = hasImage,
                allowVoice = sessionReady && noSelectedImage() && actualResumed(),
                canStartVoice = { syncNotice() && actualResumed() && sameInputOwner(renderedFence) &&
                    noSelectedImage() && !busy && !localBoundaryActive() },
                onVoiceValue = { value ->
                    if (syncNotice() && actualResumed() && sameInputOwner(renderedFence) &&
                        noSelectedImage() && !localBoundaryActive()) writeWorkbenchPrompt(value)
                },
                onPickImage = { if (boundary.current(consentState,renderedFence))
                    launchWorkbenchSelection(ConsentFreshSelectionRoute.PICKER) },
                onClearImage = {
                    if (syncNotice() && actualResumed() && !localBoundaryActive() &&
                        boundary.current(consentState,renderedFence)) {
                        clearSelectedWorkbench()
                        input = ""
                        if (!historyQuarantined) AiSessionStore.clear(ctx)
                    }
                },
                onSend = { if (boundary.current(consentState,renderedFence)) send(input) },
                onLogin = {
                    if (syncNotice() && actualResumed() && !localBoundaryActive()) ctx.startActivity(Intent(ctx, LoginActivity::class.java))
                },
                localEntryEnabled = sessionReady && !busy && !workBusy && !actionBusy && !localBusy,
                onEnterLocal = ::enterLocalMode
            )
            if (noSelectedImage()) GuideHost(guide) { message ->
                if (!syncNotice() || !actualResumed() || localBoundaryActive() || !noSelectedImage() ||
                    !boundary.current(consentState,renderedFence)) return@GuideHost
            val last = chatTurns.lastOrNull()
            if (last?.actions?.firstOrNull()?.type == "app_shortcut") {
                chatTurns = chatTurns.dropLast(1) + last.copy(reply = message, actions = if (message.startsWith("已完成")) emptyList() else last.actions)
            }
                toast(ctx, message)
            }
        }

        if (exitLocalDialog && localBoundaryActive()) {
            AlertDialog(
                onDismissRequest = { exitLocalDialog = false },
                title = { Text("退出本机任务模式？") },
                text = {
                    Text("已有任务及本机记录不会删除。未提交的描述将被丢弃，普通AI功能可能联网，但不会带入本机任务文字或历史。")
                },
                confirmButton = {
                    TextButton(onClick = ::exitLocalMode, enabled = !localBusy) { Text("确认退出") }
                },
                dismissButton = {
                    TextButton(onClick = { exitLocalDialog = false }) { Text("取消") }
                }
            )
        }
    }
}

// ============================================================
// 顶栏
// ============================================================

@Composable
private fun WorkbenchSourcePanel(
    model: String?, historical: Boolean, accepted: Boolean, localOnly: Boolean, enabled: Boolean,
    onPick: () -> Unit, onLocalEdit: () -> Unit, onPublishLocal: () -> Unit, onClear: () -> Unit
) {
    Surface(shape = RoundedCornerShape(Radius.l),color = AppColor.surfaceRaised,
        modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(Space.l),verticalArrangement = Arrangement.spacedBy(Space.s)) {
            Text("照片工作台",fontWeight = FontWeight.SemiBold,color = AppColor.textPrimary,fontSize = FontSize.body)
            when {
                model != null -> {
                    MosaicImage(model = model,contentDescription = "当前本机照片预览",contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 230.dp).clip(RoundedCornerShape(Radius.m)))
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

@Composable
private fun TurnUserBubble(text: String) {
    // 用户气泡使用同色相的浅染色。
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Box(
            Modifier
                .widthIn(max = 300.dp)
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
    val pointerLease: InactiveTaskPointerLease,val foregroundMark: Any,val fence: ConsentUiFence,
    val images: ConsentUiImagePresence,val turn: DotChatTurn,val manualSettings: Boolean)

/**
 * A legacy dispatch may only use the exact ordinary workspace snapshot that preceded the
 * authoritative private-pointer re-read. These are UI source pointers, not image-byte grants.
 */
internal data class LegacyDispatchSnapshot(
    val mode: AiMode, val generation: Long, val pickedUri: String?,
    val currentUrl: String, val uploadedUrl: String
) {
    val hasImage: Boolean get() = pickedUri != null || currentUrl.isNotBlank() || uploadedUrl.isNotBlank()
    override fun toString() = "LegacyDispatchSnapshot(mode=$mode, generation=$generation, hasImage=$hasImage)"
}
internal class LegacyDispatchRequest(
    val snapshot: LegacyDispatchSnapshot, val route: LocalTaskSendRoute, val text: String
) {
    init {
        require(text.isNotBlank() && (route is LocalTaskSendRoute.Legacy || route is LocalTaskSendRoute.LegacyPreset))
    }
    override fun toString() = "LegacyDispatchRequest(mode=${snapshot.mode}, generation=${snapshot.generation})"
}
internal enum class LegacyDispatchDecision { DISPATCH, REFRESH_LOCAL, STALE }

internal fun decideLegacyDispatch(
    request: LegacyDispatchRequest,
    current: LegacyDispatchSnapshot,
    workspace: LocalTaskWorkspaceState,
    authoritative: LocalTaskWorkspaceState,
    readyAndIdle: Boolean
): LegacyDispatchDecision {
    if (workspace != LocalTaskWorkspaceState.Legacy) return LegacyDispatchDecision.STALE
    if (authoritative != LocalTaskWorkspaceState.Legacy) return LegacyDispatchDecision.REFRESH_LOCAL
    if (!readyAndIdle || request.snapshot != current ||
        (request.route is LocalTaskSendRoute.LegacyPreset && current.hasImage))
        return LegacyDispatchDecision.STALE
    return LegacyDispatchDecision.DISPATCH
}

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
    localEntryEnabled: Boolean,
    onEnterLocal: () -> Unit,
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
            if (allowVoice) GuideOffer(guide)
            TextButton(
                onClick = onEnterLocal,
                enabled = localEntryEnabled && !voice.active && !busy,
                modifier = Modifier.align(Alignment.End).heightIn(min = 48.dp)
            ) {
                Text("本机任务 · 禁联网", color = AppColor.textPrimary)
            }
            if (!needLogin) {
                // 聊天 / 任务：药丸玻璃开关，滑块是另一颗小玻璃，弹簧滑过去
                ModeSwitch(backdrop = backdrop, mode = mode, onChange = onModeChange)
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
                val enabled = value.isNotBlank() && !busy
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
                    if (busy) {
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
