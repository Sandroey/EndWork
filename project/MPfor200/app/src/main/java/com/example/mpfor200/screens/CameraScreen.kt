package com.example.mpfor200.screens

import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.screens.vision.VisionFeed
import com.example.mpfor200.screens.vision.CameraVisionOverlay
import com.example.mpfor200.screens.vision.PhotoLabels
import com.example.mpfor200.screens.vision.enabledVisionTools
import com.example.mpfor200.screens.vision.rememberDocumentScan
import com.example.mpfor200.screens.vision.visionPrefs
import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import java.io.File
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.ActivityResultLauncher
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.example.mpfor200.agent.consent.AgentPageNotice
import com.example.mpfor200.agent.consent.ConsentAuthUiNotice
import com.example.mpfor200.imaging.AlbumSaveProof
import com.example.mpfor200.imaging.LocalAlbumSaveVerification
import com.example.mpfor200.ui.effects.LocalAlbumSaveCelebrationGate
import com.example.mpfor200.ui.effects.SuccessCelebrationOverlay
import com.example.mpfor200.ui.effects.SuccessCelebrationPulse
import com.example.mpfor200.agent.photography.AgentCameraLaunchRegistry
import com.example.mpfor200.agent.photography.AgentCameraRecipeSession
import com.example.mpfor200.agent.session.AgentCameraOperationObservation
import com.example.mpfor200.agent.session.AgentCameraTargetObservation
import com.example.mpfor200.agent.session.AgentCameraWorkerProof
import com.example.mpfor200.agent.session.AgentConversationToken
import com.example.mpfor200.agent.session.AgentTimelineEvent
import com.example.mpfor200.agent.session.AgentTimelineKind
import com.example.mpfor200.ui.effects.AgentActionVisualBoundary
import com.example.mpfor200.ui.effects.AgentActionVisualRun
import com.example.mpfor200.ui.effects.AgentActionVisualState
import com.example.mpfor200.agent.session.AndroidMainAgentRuntime
import com.example.mpfor200.agent.session.MainAgentRuntimeBridge
import com.example.mpfor200.camera.recipe.RecipeCameraAuthority
import com.example.mpfor200.camera.recipe.RecipeCameraTimeline
import com.example.mpfor200.camera.recipe.RecipeCaptureTicket
import com.example.mpfor200.camera.recipe.RecipeBindTicket
import com.example.mpfor200.camera.recipe.RecipeApplyTicket
import com.example.mpfor200.camera.recipe.RecipeSetupStep
import com.example.mpfor200.camera.recipe.RecipeSaveTicket
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.yield
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import com.example.mpfor200.imaging.Upscaler
import com.example.mpfor200.tools.CameraHardware
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionsManager
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.zIndex
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.foundation.border
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect as ComposeRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.example.mpfor200.camera.config.AspectRatioSpec
import com.example.mpfor200.camera.config.CameraUnifiedMode
import com.example.mpfor200.camera.config.CaptureEngineMode
import com.example.mpfor200.camera.config.DeviceBlacklistStore
import com.example.mpfor200.camera.fx.BackgroundFusionState
import com.example.mpfor200.camera.fx.CaptureFxController
import com.example.mpfor200.camera.fx.LiveBracketCaptureState
import com.example.mpfor200.camera.fx.NightAndHdrLiveOverlay
import com.example.mpfor200.camera.fx.SaveFlyToThumbOverlay
import com.example.mpfor200.camera.fx.ViewfinderCaptureFxOverlay
import com.example.mpfor200.camera.pipeline.AutoCaptureAdvisor
import com.example.mpfor200.camera.pipeline.AutoStandardPath
import com.example.mpfor200.camera.pipeline.BracketShotSpec
import com.example.mpfor200.camera.pipeline.Burst30Controller
import com.example.mpfor200.camera.pipeline.fastBurstAnalysis
import com.example.mpfor200.camera.pipeline.Burst30FrameItem
import com.example.mpfor200.camera.pipeline.Burst30UiState
import com.example.mpfor200.camera.pipeline.BurstYuvFrameGrabber
import com.example.mpfor200.camera.pipeline.BurstFusionEngine
import com.example.mpfor200.camera.pipeline.CameraExposureTelemetry
import com.example.mpfor200.camera.pipeline.CaptureAnomaly
import com.example.mpfor200.camera.pipeline.CaptureCapabilities
import com.example.mpfor200.camera.pipeline.CapturePlan
import com.example.mpfor200.camera.pipeline.CapturePlanResolver
import com.example.mpfor200.camera.pipeline.CaptureTelemetry
import com.example.mpfor200.camera.pipeline.CdfColorSync
import com.example.mpfor200.camera.pipeline.DngRawDecoder
import com.example.mpfor200.camera.pipeline.ExposureFrameRole
import com.example.mpfor200.camera.pipeline.ExposureFusionSession
import com.example.mpfor200.camera.config.ZoomRange
import com.example.mpfor200.camera.pipeline.HdrBracketingEngine
import com.example.mpfor200.camera.pipeline.LinearRawImage
import com.example.mpfor200.camera.pipeline.LiveFrameRingBuffer
import com.example.mpfor200.camera.pipeline.LiveVideoRingRecorder
import com.example.mpfor200.camera.pipeline.MertensPyramidFusion
import com.example.mpfor200.camera.pipeline.MotionPhotoMuxer
import com.example.mpfor200.camera.pipeline.NightCloudStageTimings
import com.example.mpfor200.camera.pipeline.NightDurationMode
import com.example.mpfor200.camera.pipeline.NightExposurePlanner
import com.example.mpfor200.camera.pipeline.NightQualityGate
import com.example.mpfor200.camera.pipeline.LocalNightTone
import com.example.mpfor200.camera.pipeline.PreviewMotionTracker
import com.example.mpfor200.camera.pipeline.PortraitAperture
import com.example.mpfor200.camera.pipeline.PortraitDepth
import com.example.mpfor200.camera.pipeline.PortraitFocalLength
import com.example.mpfor200.camera.pipeline.PortraitPoint
import com.example.mpfor200.camera.pipeline.PortraitSegmenter
import com.example.mpfor200.camera.pipeline.RadianceToneProfile
import com.example.mpfor200.camera.pipeline.RawDngPipeline
import com.example.mpfor200.camera.pipeline.RawLocalHdr
import com.example.mpfor200.camera.pipeline.SceneAnalyzer
import com.example.mpfor200.camera.pipeline.StabilityLevel
import com.example.mpfor200.camera.pipeline.StabilitySnapshot
import com.example.mpfor200.camera.pipeline.StabilityTracker
import com.example.mpfor200.camera.pipeline.UltraHdrPipeline
import com.example.mpfor200.imaging.CameraLook
import com.example.mpfor200.imaging.CameraFilter
import com.example.mpfor200.imaging.CameraTone
import com.example.mpfor200.imaging.CameraTonePalette
import com.example.mpfor200.camera.fx.CameraFilterPreview
import com.example.mpfor200.camera.pipeline.CloudCameraFilter
import com.example.mpfor200.camera.pipeline.PhotoRecoveryRequired
import com.example.mpfor200.camera.pipeline.photoDigest
import com.example.mpfor200.camera.pipeline.replaceSavedPhoto
import com.example.mpfor200.camera.pipeline.onSaved
import com.example.mpfor200.GalleryActivity
import com.example.mpfor200.imaging.GuideState
import com.example.mpfor200.imaging.GuideStage
import com.example.mpfor200.imaging.requestBody
import com.example.mpfor200.imaging.burstFrameBytes
import com.example.mpfor200.imaging.CompositionFrameAnalyzer
import com.example.mpfor200.imaging.PhotoStyle
import com.example.mpfor200.imaging.VoiceCoach
import com.example.mpfor200.imaging.ImageIo
import com.example.mpfor200.agent.AgentOptions
import com.example.mpfor200.agent.AgentOrchestrator
import com.example.mpfor200.agent.AgentRun
import com.example.mpfor200.agent.AgentStatus
import com.example.mpfor200.agent.AgentTimeline
import com.example.mpfor200.ui.haptics.AppHaptics
import com.example.mpfor200.ui.theme.NegativeSpaceTheme
import com.example.mpfor200.ui.theme.rememberPalette
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds

import androidx.annotation.OptIn
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import android.graphics.Matrix
import android.media.ExifInterface
import android.annotation.SuppressLint
import android.location.LocationManager
import com.example.mpfor200.server.AiCaptionRequest
import com.example.mpfor200.server.ApiClient
import com.example.mpfor200.tools.SettingsManager
import com.example.mpfor200.tools.UserManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import com.example.mpfor200.server.AiSuperResRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Bg: Color @Composable get() = AppColor.background
private val Surface: Color @Composable get() = AppColor.backgroundElevated
private val Light: Color @Composable get() = AppColor.textSecondary
private val White: Color @Composable get() = AppColor.textPrimary

/** 曝光补偿档位。显示、下发 Camera2、写入数据库都只用这一份。 */
private val EV_OPTIONS = listOf(
    "-2.0", "-1.7", "-1.3", "-1.0", "-0.7", "-0.3",
    "0.0",
    "+0.3", "+0.7", "+1.0", "+1.3", "+1.7", "+2.0"
)
private val EV_VALUES: List<Float> = EV_OPTIONS.map { it.toFloat() }

/** 默认档必须落在 0.0EV —— 改造前默认下标是 0，等于一进相机就欠曝两档。 */
private val EV_DEFAULT_INDEX: Int = EV_OPTIONS.indexOf("0.0").coerceAtLeast(0)
class CameraActivity : com.example.mpfor200.ui.transition.TransitionActivity() {
    companion object {
        const val EXTRA_PHOTO_TASK_ID = "photo_task_id"

        private fun currentRecipeNotice(): AgentPageNotice {
            val notice = UserManager.consentAuthNoticeNow()
            return AgentPageNotice(notice,notice.sequence,notice.terminal)
        }
    }

    // The recipe entry is process-only and deliberately never saved or restored.
    // Ordinary camera launches do not enter any of these permission/receipt paths.
    private var recipeRoute = false
    internal var ordinaryAlbumDeparting by mutableStateOf(false)
        private set
    private val recipeOwner = Any()
    private val recipeCanExecute = AtomicBoolean(false)
    private var recipeNonce: String? = null
    private var recipeExtrasValid = false
    private var recipeFresh = false
    private var recipeTerminal = false
    private var recipeAdvancing = false
    private var recipeUnavailable = false
    private var recipeSaveUncertain = false
    private var recipePermissionPending = false
    private var recipePermissionPaused = false
    private var recipePermissionResult: Boolean? = null
    private var recipePermissionLauncher: ActivityResultLauncher<String>? = null
    private var recipeSession: AgentCameraRecipeSession? = null
    private var recipeConversation: AgentConversationToken? = null
    private var recipeTarget: AgentCameraTargetObservation? = null
    private var recipeProof: AgentCameraWorkerProof? = null
    private var recipeMount by mutableStateOf<RecipeMount?>(null)
    private var recipeStatus by mutableStateOf("正在确认本次相机方案")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // This explicit route must be handled before any legacy task, settings,
        // auth restore, ordinary permission, camera or location work. A malformed
        // or stale recipe Intent can never degrade into an ordinary camera launch.
        if (runCatching { intent.hasExtra(AgentCameraLaunchRegistry.EXTRA_NONCE) }.getOrDefault(true)) {
            startRecipeRoute(savedInstanceState == null)
            return
        }

        // Retired task deep links are deliberately not ordinary camera launches. Never read,
        // migrate or delete old task files and never request CAMERA/location on this route.
        if (runCatching { intent.hasExtra(EXTRA_PHOTO_TASK_ID) }.getOrDefault(true)) {
            enableEdgeToEdge()
            setContent {
                NegativeSpaceTheme {
                    Box(Modifier.fillMaxSize().background(AppColor.background).padding(24.dp),
                        contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("此旧摄影任务入口已停用", color = AppColor.textPrimary)
                            TextButton(onClick = { finish() }) { Text("返回") }
                        }
                    }
                }
            }
            setResult(android.app.Activity.RESULT_CANCELED)
            return
        }

        SettingsManager.init(this)
        UserManager.init(this)
        enableEdgeToEdge()
        setContent {
            NegativeSpaceTheme {
                val style = intent.getIntExtra("cameraStyleIndex", -1)
                com.example.mpfor200.ui.effects.GazeHost {
                    CameraScreen(PaddingValues(), initialStyleIndex = style, styleRequestToken = if (style >= 0) 1 else 0,
                        initialMode = when (intent.getStringExtra("capturePreset")) {
                            "night" -> CameraUnifiedMode.NIGHT
                            "portrait" -> CameraUnifiedMode.PORTRAIT
                            "fast" -> CameraUnifiedMode.FAST
                            else -> CameraUnifiedMode.PHOTO
                        })
                }
            }
        }
    }

    private data class RecipeMount(val authority: RecipeCameraAuthority,val timeline: RecipeCameraTimeline)

    /** Only immutable session/owner and revocable memory proof cross into camera IO.
     * No Activity reference, source admission, raw prompt or restored account. */
    private class MountedRecipeAuthority(
        private val session: AgentCameraRecipeSession,
        private val proof: AgentCameraWorkerProof,
        private val owner: Any,
        private val canExecute: AtomicBoolean
    ) : RecipeCameraAuthority {
        override val recipe = session.recipe
        override val launchIdentity = session.launchIdentity
        override fun isCurrent(): Boolean = try {
            canExecute.get() && proof.isCurrent() &&
                AgentCameraLaunchRegistry.process.isCurrent(session,currentRecipeNotice(),proof.conversation,owner) &&
                canExecute.get() && proof.isCurrent()
        } catch (_: Exception) { false }
    }

    /** Main-only, exact target observations; an opaque receipt is not camera authority. */
    private class MountedRecipeTimeline(
        private val activity: CameraActivity,
        private val token: AgentConversationToken,
        private val target: AgentCameraTargetObservation,
        private val authority: RecipeCameraAuthority
    ) : RecipeCameraTimeline {
        private var capture: RecipeCaptureTicket? = null
        private var captureObservation: AgentCameraOperationObservation? = null
        private var original: RecipeSaveTicket? = null
        private var originalObservation: AgentCameraOperationObservation? = null
        private var visualRun: AgentActionVisualRun? = null
        private var visualOperation: AgentCameraOperationObservation? = null
        private var visualSurface: MainAgentRuntimeBridge.ForegroundSurface? = null
        private var visualSetup = false
        private var setupBinding: RecipeBindTicket? = null
        private var setupApply: RecipeApplyTicket? = null
        private var setupEvent: AgentTimelineEvent? = null
        private fun clearVisual() {
            visualRun = null
            visualOperation = null
            visualSurface = null
            visualSetup = false
        }
        private fun current(): MainAgentRuntimeBridge.ForegroundSurface? =
            if (!authority.isCurrent()) null else AndroidMainAgentRuntime.foregroundSurface(activity)
                ?.takeIf { it.conversationToken() === token }
        override fun mounted(): Boolean = current()?.observeCameraMounted(token,target) == true
        override fun setupVisualIdentity(): Any = target

        override fun recordSetupStage(binding: RecipeBindTicket,apply: RecipeApplyTicket?,
                                      event: AgentTimelineEvent): Boolean {
            val surface = current() ?: run { clearVisual(); return false }
            if (!surface.recordCameraSetupStage(token,target,binding,apply,event)) {
                clearVisual()
                return false
            }
            setupBinding = binding
            setupApply = apply
            setupEvent = event
            clearVisual()
            // Only actual accepted active setup phases can create a target recipe run.
            // Capability observation and awaiting a user EV confirmation are not action.
            if (RecipeSetupStep.entries.any { it.event == event } && current() === surface) {
                visualSurface = surface
                visualSetup = true
                visualRun = AgentActionVisualRun.cameraSetup(surface,token,target)
            }
            return true
        }

        override fun setupStageCurrent(binding: RecipeBindTicket,apply: RecipeApplyTicket?,
                                       event: AgentTimelineEvent): Boolean {
            if (setupBinding !== binding || setupApply !== apply || setupEvent != event) return false
            val surface = current() ?: return false
            // Real single redacted entry, not the full conversation, UI guesses or history.
            return surface.cameraRecipeEntry(token,target)?.steps?.lastOrNull()?.event == event &&
                authority.isCurrent()
        }

        override fun clearSetupVisual(binding: RecipeBindTicket,apply: RecipeApplyTicket?,event: AgentTimelineEvent) {
            if (visualSetup && setupBinding === binding && setupApply === apply && setupEvent == event)
                clearVisual()
        }

        override fun recordSettings(event: AgentTimelineEvent,binding: RecipeBindTicket?,
                                    apply: RecipeApplyTicket?): Boolean {
            val surface = current() ?: return false
            if (event != AgentTimelineEvent.CAMERA_SETTINGS_UNAVAILABLE) {
                // Successful/partial readback still requires the caller's exact
                // runtime-accepted bind and apply references unchanged.
                val recorded = surface.recordCameraTargetEvent(token,target,event,binding,apply)
                if (recorded) clearVisual()
                return recorded
            }
            // A local controller may create a fresh ticket but fail before its
            // first staged observation is accepted (e.g. no measured root/frame).
            // Close this exact current target using ONLY its actual accepted refs.
            // Do not borrow an older accepted reference if the caller mismatches it.
            if ((setupBinding != null && setupBinding !== binding) ||
                (setupApply != null && setupApply !== apply)) {
                clearVisual()
                activity.closeRecipeRoute("本次相机方案已失效")
                return false
            }
            activity.recipeUnavailable = true
            val recorded = surface.recordCameraTargetEvent(token,target,event,setupBinding,setupApply)
            clearVisual()
            // This caller has a real local failed setup for this exact current target,
            // not an inferred success. Ensure terminal close even if the ledger refuses.
            if (!recorded && current() === surface) {
                activity.closeRecipeRoute("本设备未能核实本次相机预设")
            }
            return recorded
        }
        override fun acceptCapture(ticket: RecipeCaptureTicket): Boolean {
            val observed = current()?.acceptCameraCapture(token,target,ticket) ?: return false
            capture = ticket
            captureObservation = observed
            original = null
            originalObservation = null
            clearVisual()
            return true
        }
        override fun recordCapture(ticket: RecipeCaptureTicket,event: AgentTimelineEvent): Boolean {
            val observed = captureObservation ?: return false
            if (capture !== ticket) return false
            return recordOperation(observed,AgentTimelineKind.CAMERA_CAPTURE,event)
        }
        override fun acceptOriginalSave(ticket: RecipeSaveTicket): Boolean {
            val observed = current()?.acceptCameraOriginalSave(token,target,ticket) ?: return false
            original = ticket
            originalObservation = observed
            clearVisual()
            return true
        }
        override fun recordOriginalSave(ticket: RecipeSaveTicket,event: AgentTimelineEvent): Boolean {
            val observed = originalObservation ?: return false
            if (original !== ticket) return false
            return recordOperation(observed,AgentTimelineKind.CAMERA_ORIGINAL_SAVE,event)
        }

        private fun recordOperation(observed: AgentCameraOperationObservation,kind: AgentTimelineKind,
                                    event: AgentTimelineEvent): Boolean {
            val surface = current() ?: run { clearVisual(); return false }
            if (!surface.recordCameraOperationEvent(token,target,observed,event)) {
                clearVisual()
                return false
            }
            when (event) {
                AgentTimelineEvent.CAMERA_SAVE_ATTEMPT_STARTED, AgentTimelineEvent.CAMERA_SAVE_UNKNOWN ->
                    activity.recipeSaveUncertain = true
                AgentTimelineEvent.CAMERA_SAVE_VERIFIED, AgentTimelineEvent.CAMERA_SAVE_NOT_SAVED ->
                    activity.recipeSaveUncertain = false
                else -> Unit
            }
            val active = when (kind) {
                AgentTimelineKind.CAMERA_CAPTURE -> event in setOf(
                    AgentTimelineEvent.CAMERA_CAPTURE_ATTEMPT_STARTED,
                    AgentTimelineEvent.CAMERA_CAPTURE_PROCESSING,
                    AgentTimelineEvent.CAMERA_SAVE_ATTEMPT_STARTED)
                AgentTimelineKind.CAMERA_ORIGINAL_SAVE -> event == AgentTimelineEvent.CAMERA_SAVE_ATTEMPT_STARTED
                else -> false
            }
            if (active && current() === surface) {
                if (visualOperation !== observed || visualSurface !== surface || visualRun == null) {
                    visualOperation = observed
                    visualSurface = surface
                    visualRun = AgentActionVisualRun.camera(surface,token,kind,observed)
                }
            } else clearVisual()
            return true
        }

        override fun visualState(): AgentActionVisualState? {
            val activeRun = visualRun ?: return null
            val surface = current() ?: run { clearVisual(); return null }
            if (visualSurface !== surface) { clearVisual(); return null }
            // Only the current exact setup target or manual camera operation is
            // projectable. CAMERA never receives the complete Assistant history.
            val entry = if (visualSetup) surface.cameraRecipeEntry(token,target)
                else surface.cameraOperationEntry(token,target,visualOperation ?: return null)
            return AgentActionVisualBoundary.current(activeRun,surface,token,authority.isCurrent(),entry)
        }
    }

    private fun startRecipeRoute(fresh: Boolean) {
        recipeRoute = true
        recipeFresh = fresh
        recipeNonce = runCatching { intent.getStringExtra(AgentCameraLaunchRegistry.EXTRA_NONCE) }.getOrNull()
        recipeExtrasValid = runCatching {
            recipeNonce != null && intent.extras?.keySet() == setOf(AgentCameraLaunchRegistry.EXTRA_NONCE)
        }.getOrDefault(false)

        // Override the normal camera back-capture transition for this sensitive
        // route only. The previous real Assistant Activity remains directly beneath.
        onBackPressedDispatcher.addCallback(this,object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { finish() }
        })
        recipePermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!recipeTerminal && recipePermissionPending && recipePermissionResult == null) {
                recipePermissionResult = granted
                // The result may arrive while STARTED. Actual RESUMED and the new
                // exact runtime surface are independently required before continuing.
                lifecycleScope.launch { yield(); advanceRecipeRoute() }
            }
        }
        enableEdgeToEdge()
        setContent {
            NegativeSpaceTheme {
                val mount = recipeMount
                if (mount != null) {
                    AgentRecipeCameraScreen(authority = mount.authority,timeline = mount.timeline,
                        onExit = { finish() },onExitToOrdinaryCamera = ::openOrdinaryFromRecipe)
                } else {
                    Box(Modifier.fillMaxSize().background(AppColor.background).padding(24.dp),
                        contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(recipeStatus,color = AppColor.textPrimary)
                            TextButton(onClick = { finish() }) { Text("返回") }
                        }
                    }
                }
            }
        }
        val changes = AndroidMainAgentRuntime.changes
        if (changes == null) {
            closeRecipeRoute("本次方案已失效，请返回重新选择")
            return
        }
        lifecycleScope.launch { changes.collect { advanceRecipeRoute() } }
        lifecycleScope.launch {
            delay(AgentCameraLaunchRegistry.TTL_MILLIS)
            if (!recipeTerminal && recipeSession == null)
                closeRecipeRoute("本次相机方案已过期，请返回重新选择")
        }
    }

    private fun advanceRecipeRoute() {
        if (!recipeRoute || recipeTerminal || recipeAdvancing || isFinishing || isDestroyed ||
            !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        recipeAdvancing = true
        try {
            advanceRecipeCurrentSurface()
        } catch (_: Exception) {
            closeRecipeRoute("本次相机方案无法继续，请返回")
        } finally {
            recipeAdvancing = false
        }
    }

    private fun advanceRecipeCurrentSurface() {
        val existing = recipeMount
        if (existing != null) {
            if (!existing.authority.isCurrent() ||
                ContextCompat.checkSelfPermission(this,Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)
                closeRecipeRoute("本次相机方案已失效。若正在保存，请查看相册；不会自动重试")
            return
        }
        val surface = AndroidMainAgentRuntime.foregroundSurface(this) ?: return
        val token = surface.conversationToken() ?: return
        val registry = AgentCameraLaunchRegistry.process
        if (recipeSession == null) {
            val session = registry.consume(recipeNonce,currentRecipeNotice(),token,recipeOwner,
                freshActivity = recipeFresh,extrasValid = recipeExtrasValid)
            recipeNonce = null
            if (session == null) {
                closeRecipeRoute("本次相机方案无效或已使用，请返回重新选择")
                return
            }
            recipeSession = session
            recipeConversation = token
            val target = surface.claimCameraTarget(token,session.sourceHandoffIdentity,session.launchIdentity,recipeOwner)
            if (target == null) {
                closeRecipeRoute("本次方案的会话已失效")
                return
            }
            recipeTarget = target
        }
        val session = recipeSession ?: return
        val target = recipeTarget ?: return
        if (recipeConversation !== token || !registry.isCurrent(session,currentRecipeNotice(),token,recipeOwner)) {
            closeRecipeRoute("本次相机方案已失效")
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            closeRecipeRoute("当前系统不支持本次安全相册保存")
            return
        }
        val permissionGranted = ContextCompat.checkSelfPermission(this,Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (recipePermissionPending) {
            val actual = recipePermissionResult ?: return
            // The expected permission observation is not a grant. Check the real
            // OS result and actual newly resumed surface before requesting a proof.
            recipePermissionPending = false
            if (!surface.cameraPermissionReturned(token,target,actual && permissionGranted) ||
                !actual || !permissionGranted) {
                closeRecipeRoute("未取得相机权限，请返回")
                return
            }
        } else if (!permissionGranted) {
            if (recipePermissionResult != null || !surface.expectCameraPermissionPause(token,target)) {
                closeRecipeRoute("相机权限方案已失效")
                return
            }
            recipePermissionPending = true
            recipePermissionPaused = false
            recipeStatus = "等待本次相机权限"
            val launcher = recipePermissionLauncher ?: run {
                closeRecipeRoute("无法请求本次相机权限")
                return
            }
            // Never call the ordinary CAMERA + location permission launcher.
            launcher.launch(Manifest.permission.CAMERA)
            return
        }
        val proof = surface.captureCameraWorkerReadProof(token,target)
        if (proof == null || !proof.isCurrent() || proof.conversation !== token ||
            !registry.isCurrent(session,currentRecipeNotice(),token,recipeOwner)) {
            proof?.revoke()
            closeRecipeRoute("本次相机方案已失效")
            return
        }
        recipeProof = proof
        recipeCanExecute.set(true)
        val authority = MountedRecipeAuthority(session,proof,recipeOwner,recipeCanExecute)
        if (!authority.isCurrent()) {
            closeRecipeRoute("本次相机方案已失效")
            return
        }
        // Actual mount is reported by the child's composed Main effect; neither
        // this assignment nor the source request claims parameters are applied.
        recipeMount = RecipeMount(authority,MountedRecipeTimeline(this,token,target,authority))
    }

    private fun closeRecipeRoute(status: String) {
        if (!recipeRoute || recipeTerminal) return
        recipeTerminal = true
        // Revoke worker operations synchronously before removing private UI.
        recipeCanExecute.set(false)
        recipeProof?.revoke()
        recipeProof = null
        val token = recipeConversation
        val target = recipeTarget
        val session = recipeSession
        if (token != null && target != null) {
            runCatching {
                AndroidMainAgentRuntime.foregroundSurface(this)?.takeIf { it.conversationToken() === token }
                    ?.closeCameraTarget(token,target)
            }
        }
        if (session != null) AgentCameraLaunchRegistry.process.closeSession(session,recipeOwner)
        recipeSession = null
        recipeTarget = null
        recipeConversation = null
        recipeNonce = null
        recipePermissionPending = false
        recipeMount = null
        recipeStatus = when {
            recipeSaveUncertain -> "本次保存结果未确认，请查看相册；不会自动重试"
            recipeUnavailable -> "本设备未能核实本次相机预设，快门不可用"
            else -> status
        }
    }

    private fun openOrdinaryFromRecipe() {
        closeRecipeRoute("本次相机方案已结束")
        // Only an explicit user choice reaches the existing ordinary camera, in
        // a new ordinary Activity without any recipe/task/preset extras.
        try {
            startActivity(Intent(this,CameraActivity::class.java))
            finishImmediately()
        } catch (_: Exception) {
            recipeStatus = "普通相机未能打开，请返回"
        }
    }

    override fun onResume() {
        super.onResume()
        if (recipeRoute && !recipeTerminal) lifecycleScope.launch { yield(); advanceRecipeRoute() }
    }

    override fun onPause() {
        if (recipeRoute && !recipeTerminal) {
            recipeCanExecute.set(false)
            if (recipePermissionPending && !recipePermissionPaused && recipeMount == null) {
                // One exact nonexecuting initial permission trip only.
                recipePermissionPaused = true
            } else closeRecipeRoute("本次相机方案已失效。若正在保存，请查看相册；不会自动重试")
        }
        super.onPause()
    }

    override fun onStop() {
        if (recipeRoute && !recipeTerminal &&
            !(recipePermissionPending && recipePermissionPaused && recipeMount == null))
            closeRecipeRoute("本次相机方案已失效")
        super.onStop()
    }

    override fun onDestroy() {
        if (recipeRoute) closeRecipeRoute("本次相机方案已结束")
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // This is not a fresh Activity. Never rebind a nonce or keep an ordinary
        // camera acting on a newly delivered recipe Intent.
        if (recipeRoute || runCatching { intent.hasExtra(AgentCameraLaunchRegistry.EXTRA_NONCE) }.getOrDefault(true)) {
            recipeRoute = true
            finish()
        }
    }

    override fun finish() {
        if (recipeRoute) {
            closeRecipeRoute("本次相机方案已结束")
            finishImmediately()
        } else {
            // Ordinary back/exit commits before the deferred transition finishes.
            ordinaryAlbumDeparting = true
            super.finish()
        }
    }
}
@Composable
fun CameraScreen(
    innerPadding: PaddingValues,
    /** 「拍同款」请求的滤镜下标；-1 表示没有请求 */
    initialStyleIndex: Int = -1,
    /** 请求序号：同一个滤镜连点两次也要能重新应用 */
    styleRequestToken: Int = 0,
    initialMode: CameraUnifiedMode = CameraUnifiedMode.PHOTO,
    /** 沉浸 AI 拍摄模式开关回调，用于同步隐藏/恢复外层底部导航栏 */
    onImmersiveModeChanged: (Boolean) -> Unit = {},
    isCurrentSurface: () -> Boolean = { true }
) {
    val ctx = LocalContext.current
    var hasPermission by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        // 只补申请定位时回调中没有 CAMERA。拒绝定位也应能继续拍摄。
        hasPermission = results[Manifest.permission.CAMERA]
            ?: (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
        if (!hasPermission) Toast.makeText(ctx, "需要相机权限", Toast.LENGTH_SHORT).show()
    }
    LaunchedEffect(Unit) {
        val camOk = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        val locOk = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (camOk) {
            hasPermission = true
            if (!locOk) {
                launcher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION))
            }
        } else {
            launcher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.ACCESS_FINE_LOCATION))
        }
    }
    if (hasPermission) {
        CameraContent(innerPadding, initialStyleIndex, styleRequestToken, initialMode, onImmersiveModeChanged,isCurrentSurface)
    } else {
        Box(
            Modifier
                .fillMaxSize()
                .background(Bg)
                .padding(innerPadding),
            contentAlignment = Alignment.Center
        ) {
            Text(
                "需要相机权限",
                fontFamily = FontFamily.Serif,
                fontSize = 18.sp,
                color = Light
            )
        }
    }
}
@OptIn(androidx.camera.camera2.interop.ExperimentalCamera2Interop::class)
@Composable
private fun CameraContent(
    innerPadding: PaddingValues,
    initialStyleIndex: Int = -1,
    styleRequestToken: Int = 0,
    initialMode: CameraUnifiedMode = CameraUnifiedMode.PHOTO,
    onImmersiveModeChanged: (Boolean) -> Unit = {},
    isCurrentSurface: () -> Boolean = { true }
) {
    val ctx = LocalContext.current
    SettingsManager.init(ctx)
    val lifecycleOwner = ctx as androidx.lifecycle.LifecycleOwner
    // 项目叫 200MP，图像质量必须优先：默认 captureMode 会为了速度降分辨率
    // 目标分辨率固定为硬件上限 4096x3072（12.6MP）—— 这是本机主摄能出的最大 JPEG，
    // 再往上（8192x6144 / 50MP）被厂商 CFA 白名单锁死，第三方包拿不到。
    // 不指定目标时 CameraX 会按预览尺寸自己挑，实测会在 1.0~12.6MP 之间乱跳。
    val imageCapture = remember {
        ImageCapture.Builder()
// 用低延迟模式：MAXIMIZE_QUALITY 每次拍摄都会清空流水线做 HAL 层的多帧合成，
            // 单张要接近 1 秒。我们自己就要连拍多帧再融合，HAL 再合成一遍纯属重复，
            // 而且拖慢连拍（实测 6 帧要 10 秒）。切到 MINIMIZE_LATENCY 后单张几百毫秒。
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            android.util.Size(4096, 3072),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER
                        )
                    )
                    .build()
            )
            .build()
    }
    var previewView by remember { mutableStateOf<PreviewView?>(null) }
    val visionFeed = remember { VisionFeed() }
    var visionTools by remember { mutableStateOf(ctx.enabledVisionTools()) }
    val view = LocalView.current
    var cameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var extensionsManager by remember { mutableStateOf<ExtensionsManager?>(null) }
    var hwHdrExtensionActive by remember { mutableStateOf(false) }
    var hwNightExtensionActive by remember { mutableStateOf(false) }
    var ultraHdrImageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var rawJpegImageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var camera by remember { mutableStateOf<androidx.camera.core.Camera?>(null) }
    var flashModeId by rememberSaveable { mutableStateOf(CameraFlashMode.OFF.id) }
    var focusUiState by remember { mutableStateOf<CameraFocusUiState?>(null) }
    var focusToken by remember { mutableIntStateOf(0) }
    var focusResetJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var portraitMode by rememberSaveable { mutableStateOf(initialMode == CameraUnifiedMode.PORTRAIT) }
    var apertureStrength by key("portrait-aperture-slider") { rememberSaveable { mutableFloatStateOf(PortraitAperture.F28.strength) } }
    val portraitAperture = PortraitAperture(apertureStrength)
    var portraitFocalName by rememberSaveable { mutableStateOf(PortraitFocalLength.FULL_BODY.name) }
    val portraitFocal = PortraitFocalLength.valueOf(portraitFocalName)
    var portraitFocus by remember { mutableStateOf<PortraitPoint?>(null) }
    var portraitFocusFuture by remember { mutableStateOf<com.google.common.util.concurrent.ListenableFuture<*>?>(null) }
    var portraitCloud by remember { mutableStateOf(SettingsManager.cloudCameraFilters) }
    var boundForPortrait by remember { mutableStateOf(false) }
    // 默认「原图」：-1 表示不套滤镜（和发布页、编辑器一致）
    var selectedStyleId by key("camera-look-id") { rememberSaveable { mutableStateOf(CameraLook.original.id) } }
    var filterStrength by rememberSaveable { mutableFloatStateOf(1f) }
    var paletteTone by rememberSaveable { mutableIntStateOf(0) }
    var paletteColor by rememberSaveable { mutableIntStateOf(0) }
    val tonePalette = CameraTonePalette(paletteTone, paletteColor)
    var requestedZoom by rememberSaveable { mutableFloatStateOf(1f) }
    var wideBindFailed by remember { mutableStateOf(false) }
    var frontRequested by rememberSaveable { mutableStateOf(false) }
    val frontInfo = remember(cameraProvider) {
        runCatching { cameraProvider?.getCameraInfo(CameraSelector.DEFAULT_FRONT_CAMERA) }.getOrNull()
    }
    val front = frontRequested && frontInfo != null
    val zoomRange = remember(cameraProvider, wideBindFailed, front) {
        if (front && frontInfo != null) {
            val id = Camera2CameraInfo.from(frontInfo).cameraId
            return@remember ZoomRange(id, CameraHardware.lenses(ctx, listOf(id)), 1f)
        }
        val provider = cameraProvider
        val lenses = CameraHardware.backLenses(ctx)
        val available = provider?.availableCameraInfos?.map { Camera2CameraInfo.from(it).cameraId }
        val main = provider?.let { runCatching { it.getCameraInfo(CameraSelector.DEFAULT_BACK_CAMERA) }.getOrNull() }
        val mainId = main?.let { Camera2CameraInfo.from(it).cameraId } ?: lenses.firstOrNull()?.id ?: "0"
        val usable = lenses.filter { (available == null || it.id in available) && (!wideBindFailed || it.id == mainId) }
        ZoomRange(mainId, usable, main?.zoomState?.value?.minZoomRatio ?: 1f)
    }
    val hasUltraWide = zoomRange.hasWide
    val lensId = if (portraitMode) zoomRange.mainId else zoomRange.lensId(requestedZoom)
    val isUltraWideActive = lensId != zoomRange.mainId
    val selectedZoom = if (portraitMode) 1f else zoomRange.cameraZoom(requestedZoom)
    // 固定主摄采集，在预览和成片使用同一个中心裁切。避免逻辑相机在长焦档切换物理镜头。
    val portraitCropZoom = portraitFocal.cropZoom(zoomRange.mainMm)
    var boundLensId by remember { mutableStateOf<String?>(null) }
    var bindingRevision by remember { mutableIntStateOf(0) }
    var sessionGeneration by remember { mutableIntStateOf(0) }
    var analysisBound by remember { mutableStateOf(false) }
    var maxHardwareZoom by remember { mutableFloatStateOf(1f) }
    var shutterValue by rememberSaveable { mutableStateOf("AUTO") }
    var isoValue by rememberSaveable { mutableStateOf("AUTO") }
    var evIndex by rememberSaveable { mutableIntStateOf(EV_DEFAULT_INDEX) }
    // AI 一键处理开关：打开后进入沉浸式智能构图拍摄，拍完自动跑 Agent 流水线
    var aiRequested by rememberSaveable { mutableStateOf(false) }
    // 关闭处理面板只收起光效，保留下一次拍摄的 AI 偏好。
    var aiLightArmed by rememberSaveable { mutableStateOf(false) }
    // AI 沉浸模式：向上扫过动效后仅保留取景预览框、快门/确认与底部 AI 开关，自动切到智能构图
    var aiFocusMode by rememberSaveable { mutableStateOf(false) }
    var preAiUnifiedModeId by rememberSaveable { mutableStateOf(CameraUnifiedMode.PHOTO.id) }
    var preAiStyleId by rememberSaveable { mutableStateOf(CameraLook.original.id) }
    var aiCapturingForAgent by remember { mutableStateOf(false) }
    var aiCaptureCancelled by remember { mutableStateOf(false) }
    var preferCloudNextAnalysis by remember { mutableStateOf(false) }
    /**
     * 连拍期间锁定 AE / AWB。
     *
     * 50/200MP 模式需要连拍 4 帧再做融合，如果每帧的曝光/白平衡还在自动调整，
     * 帧间亮度与色温会漂移，融合出来就是色块和亮度台阶 —— 中值鲁棒加权能压制一部分，
     * 但那是补救，不是解决。锁定后所有帧共用同一组曝光与白平衡参数。
     */
    var burstLockAeAwb by remember { mutableStateOf(false) }
    /** HQ 多帧采集中关闭硬件涂抹降噪与锐化，保留原始高频供 Starlet 小波恢复 */
    var disableHalAnr by remember { mutableStateOf(false) }
    var aspectSpecId by rememberSaveable { mutableStateOf(AspectRatioSpec.RATIO_4_3.id) }
    val aspectSpec = AspectRatioSpec.fromId(aspectSpecId)
    var keepOriginal by rememberSaveable { mutableStateOf(false) }
    var engineModeId by rememberSaveable { mutableStateOf(initialMode.engineMode.id) }
    val engineMode = CaptureEngineMode.fromId(engineModeId)
    var hdrPreference by rememberSaveable { mutableStateOf(SettingsManager.hdrPreference) }
    val captureFx = remember { CaptureFxController() }
    val liveRingBuffer = remember { LiveFrameRingBuffer() }
    val liveVideoRecorder = remember { LiveVideoRingRecorder() }
    var liveVideoBound by remember { mutableStateOf(false) }
    val burstYuvGrabber = remember { BurstYuvFrameGrabber() }
    var burstYuvBound by remember { mutableStateOf(false) }
    var viewfinderBounds by remember { mutableStateOf<ComposeRect?>(null) }
    var thumbBounds by remember { mutableStateOf<ComposeRect?>(null) }
    // 自适应夜景 & 标准自动决策 & 多帧 HDR+ 遥测、稳手追踪、主体运动、30 连拍与后台融合状态
    var exposureTelemetry by remember { mutableStateOf(CameraExposureTelemetry()) }
    val stabilityTracker = remember { StabilityTracker() }
    var stabilitySnapshot by remember { mutableStateOf(StabilitySnapshot()) }
    val previewMotionTracker = remember { PreviewMotionTracker() }
    val autoCaptureAdvisor = remember { AutoCaptureAdvisor() }
    var autoStandardPath by remember { mutableStateOf(AutoStandardPath.SINGLE) }
    var lensReadyAtMs by remember { mutableLongStateOf(0L) }
    // Dot 只为本次拍摄预置本地夜景，不覆盖常用档位，也不触发拍摄。
    var nightTierId by rememberSaveable { mutableStateOf(
        if (initialMode == CameraUnifiedMode.NIGHT) NightDurationMode.LOCAL_3S.id else SettingsManager.nightTierId
    ) }
    val nightDurationMode = NightDurationMode.fromStored(nightTierId)
    var liveBracketCapture by remember { mutableStateOf(LiveBracketCaptureState()) }
    var bgFusionState by remember { mutableStateOf(BackgroundFusionState()) }
    var burst30State by remember { mutableStateOf(Burst30UiState()) }
    val burst30StopFlag = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
    val earlyStopBracket = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
    val bracketingActiveRef = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
    var bracketingActive by remember { mutableStateOf(false) }

    // ===== Agent 相关状态 =====
    val agentOrchestrator = remember { AgentOrchestrator() }
    var agentRun by remember { mutableStateOf<AgentRun?>(null) }
    var agentOptions by remember { mutableStateOf<AgentOptions?>(null) }
    var agentSource by remember { mutableStateOf<Bitmap?>(null) }
    var agentJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var pendingSaveRetry by remember { mutableStateOf<CameraSaveRetryConfirmation?>(null) }

    // ===== 智能构图 =====
    val coachEnabled = remember { mutableStateOf(initialMode == CameraUnifiedMode.PHOTO && SettingsManager.aiCoachEnabled) }
    val coachVoice = remember { mutableStateOf(SettingsManager.aiCoachVoice) }
    var guide by remember { mutableStateOf(GuideState()) }
    // 手选倍率独立于本次自动构图。连拍结束或重构图后不在上次结果上继续放大。
    var autoZoom by remember { mutableFloatStateOf(1f) }
    var extraDigitalZoom by remember { mutableFloatStateOf(1f) }
    val currentZoom = selectedZoom * autoZoom
    val frameAnalyzer = remember { CompositionFrameAnalyzer { guide = it } }
    var analysisRevision by remember { mutableIntStateOf(0) }
    var foreground by remember { mutableStateOf(false) }
    // Only decoration for a primary ordinary standard manual save. Detached or
    // AnimatedContent's outgoing Camera tab cannot celebrate a late callback.
    val albumCelebration = remember { LocalAlbumSaveCelebrationGate() }
    val albumActivity = ctx as? ComponentActivity
    val currentCameraSurface by rememberUpdatedState(isCurrentSurface)
    var albumRootMounted by remember { mutableStateOf(false) }
    var albumPulse by remember { mutableStateOf<SuccessCelebrationPulse?>(null) }
    var albumPulseNotice by remember { mutableStateOf<ConsentAuthUiNotice?>(null) }
    val albumNoticeSignal by UserManager.consentAuthNotices.collectAsState()
    fun albumNotice() = runCatching { UserManager.consentAuthNoticeNow() }.getOrNull()
    fun albumSurfaceCurrent() = albumActivity != null && !albumActivity.isFinishing &&
        !albumActivity.isDestroyed &&
        (albumActivity as? CameraActivity)?.ordinaryAlbumDeparting != true && currentCameraSurface()
    fun albumForeground() = albumSurfaceCurrent() &&
        lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
    fun albumMounted() = albumRootMounted && view.isAttachedToWindow && view.isShown &&
        view.windowVisibility == android.view.View.VISIBLE
    fun clearAlbumDecoration() {
        albumCelebration.clear()
        albumPulse = null
        albumPulseNotice = null
    }
    val actualCameraTab = albumSurfaceCurrent()
    LaunchedEffect(albumNoticeSignal,actualCameraTab) {
        val notice = albumNotice()
        albumCelebration.retainCurrent(notice,albumSurfaceCurrent())
        if (!albumSurfaceCurrent() || albumPulseNotice !== notice) {
            albumPulse = null
            albumPulseNotice = null
        }
    }
    LaunchedEffect(albumPulse) {
        if (albumPulse != null) {
            delay(900)
            albumPulse = null
            albumPulseNotice = null
        }
    }
    var capturing by remember { mutableStateOf(false) }
    var zoomJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var nextReviewAt by remember { mutableLongStateOf(0L) }
    val voiceCoach = remember { VoiceCoach() }

    var activeGuides by remember { mutableStateOf(SettingsManager.compositionModes) }
    val pipelineScope = rememberCoroutineScope()
    var flashAnimating by remember { mutableStateOf(false) }
    val flashAlpha by animateFloatAsState(
        if (flashAnimating) 0.6f else 0f,
        tween(150)
    )
    LaunchedEffect(flashAnimating) {
        if (flashAnimating) {
            kotlinx.coroutines.delay(200.milliseconds)
            flashAnimating = false
        }
    }
    var statusText by remember { mutableStateOf("") }

    // 地图卡片「拍同款」带过来的滤镜：按请求序号只应用一次，
    // 之后用户自己改滤镜不会被反复套回去；连点两次同一款也能重新应用。
    var appliedStyleToken by rememberSaveable { mutableIntStateOf(-1) }
    LaunchedEffect(styleRequestToken, initialStyleIndex) {
        if (styleRequestToken > appliedStyleToken &&
            (initialStyleIndex == -1 || initialStyleIndex in PhotoStyle.ALL.indices)
        ) {
            val look = CameraLook.fromLegacyIndex(initialStyleIndex)
            selectedStyleId = look.id
            appliedStyleToken = styleRequestToken
            if (styleRequestToken > 0) statusText = "已套用「${look.label}」风格"
        }
    }
    val statusAlpha by animateFloatAsState(
        if (statusText.isNotEmpty()) 1f else 0f,
        tween(300)
    )
    LaunchedEffect(statusText) {
        if (statusText.isNotEmpty()) {
            kotlinx.coroutines.delay(2500.milliseconds)
            statusText = ""
        }
    }
    // 分析线程只消费最新的预览帧。
    val analysisExecutor = remember { java.util.concurrent.Executors.newSingleThreadExecutor() }
    fun resetCoach(prioritizeCloud: Boolean = false) {
        frameAnalyzer.stop()
        zoomJob?.cancel()
        zoomJob = null
        autoZoom = 1f
        extraDigitalZoom = 1f
        guide = GuideState()
        voiceCoach.stop()
        if (prioritizeCloud) {
            // 主动触发重新构图时清空云端节流冷却，优先走云端构图复核
            nextReviewAt = 0L
            preferCloudNextAnalysis = true
        }
        analysisRevision++
    }

    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> {
                    foreground = true
                    portraitCloud = SettingsManager.cloudCameraFilters
                }
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> {
                    foreground = false
                    clearAlbumDecoration()
                    burst30StopFlag.set(true)
                    liveVideoRecorder.stopInternal()
                    resetCoach()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            clearAlbumDecoration()
            burst30StopFlag.set(true)
            burstYuvGrabber.release()
            liveVideoRecorder.release()
            frameAnalyzer.stop()
        }
    }

    // 同一锁定帧只请求一次。复核在单独协程等待，相机继续处理每帧位置和场景变化。
    LaunchedEffect(guide.review) {
        val review = guide.review ?: return@LaunchedEffect
        val next = android.os.SystemClock.elapsedRealtime() + 4000L
        nextReviewAt = next
        review.resolve {
            val body = withContext(Dispatchers.Default) { review.requestBody() }
            ApiClient.api.agentCompose(body = body)
        }
    }

    LaunchedEffect(guide.plan) {
        val plan = guide.plan ?: return@LaunchedEffect
        Log.d("CompositionGuide", "source=${if (plan.cloud) "cloud" else "local"} zoom=${plan.targetZoom}")
        if (coachVoice.value && guide.stage != GuideStage.LOST) voiceCoach.speak(plan.tip)
    }

    fun applyGuideZoom() {
        val current = camera ?: return
        val plan = guide.plan ?: return
        if (guide.stage != GuideStage.ALIGNED || capturing || !foreground) return
        if (android.os.SystemClock.elapsedRealtime() - guide.frameTime > 350L) {
            resetCoach()
            return
        }
        val from = selectedZoom
        val useLens = plan.targetZoom <= maxHardwareZoom
        // 缩放本身会改变模板大小。已确认对齐后停止跟踪，防止推镜自我中断。
        frameAnalyzer.stop()
        guide = guide.copy(stage = GuideStage.ZOOMING, marker = null)
        zoomJob = pipelineScope.launch {
            try {
                // 以帧时间控制推镜，按倍率比例平滑过渡。高刷新率屏幕也限制镜头指令频率。
                val duration = (530f + 360f * (plan.crop.zoom - 1f)).coerceAtMost(1040f)
                val started = withFrameNanos { it }
                var previousFrame = 0L
                while (true) {
                    val frame = withFrameNanos { it }
                    val t = ((frame - started) / 1_000_000f / duration).coerceIn(0f, 1f)
                    if (t < 1f && frame - previousFrame < 24_000_000L) continue
                    previousFrame = frame
                    val progress = t * t * (3f - 2f * t)
                    autoZoom = plan.crop.zoom.pow(progress)
                    if (useLens) {
                        val applied = current.cameraControl.setZoomRatio(minOf(from * autoZoom, maxHardwareZoom))
                        if (t >= 1f) {
                            withContext(Dispatchers.IO) { applied.get(1500, java.util.concurrent.TimeUnit.MILLISECONDS) }
                        }
                    } else {
                        extraDigitalZoom = autoZoom
                    }
                    if (t >= 1f) break
                }
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (error: Exception) {
                Log.w("CompositionGuide", "镜头未完成变焦，补齐数字裁切", error)
                val hardware = current.cameraInfo.zoomState.value?.zoomRatio ?: from
                autoZoom = plan.crop.zoom
                extraDigitalZoom = (plan.targetZoom / hardware).coerceAtLeast(1f)
            }
            guide = guide.copy(stage = GuideStage.READY)
        }
    }
    LaunchedEffect(guide.stage, guide.plan) {
        if (guide.stage == GuideStage.ALIGNED) {
            delay(450L)
            if (guide.stage == GuideStage.ALIGNED) applyGuideZoom()
        }
    }
    DisposableEffect(Unit) {
        voiceCoach.init(ctx)
        onDispose { voiceCoach.release() }
    }
    DisposableEffect(Unit) {
        onDispose {
            frameAnalyzer.stop()
            analysisExecutor.execute { frameAnalyzer.release() }
            analysisExecutor.shutdown()
        }
    }

    DisposableEffect(Unit) {
        val future = ProcessCameraProvider.getInstance(ctx)
        future.addListener(
            {
                val provider = future.get()
                cameraProvider = provider
                runCatching {
                    val extFuture = ExtensionsManager.getInstanceAsync(ctx, provider)
                    extFuture.addListener(
                        {
                            runCatching { extensionsManager = extFuture.get() }
                                .onFailure { Log.w("CameraExt", "获取 ExtensionsManager 失败: ${it.message}") }
                        },
                        ContextCompat.getMainExecutor(ctx)
                    )
                }
            },
            ContextCompat.getMainExecutor(ctx)
        )
        onDispose {
            try {
                cameraProvider?.unbindAll()
            } catch (_: Exception) {
            }
            cameraProvider = null
            previewView = null
            camera = null
        }
    }
    var normalResolutionTier by rememberSaveable {
        mutableIntStateOf(if (SettingsManager.superResolution32) 32 else 0)
    }
    var ultraResolutionTier by rememberSaveable {
        mutableIntStateOf(if (SettingsManager.superResolutionTargetMp == 50) 50 else 200)
    }
    val isUltra200Mode = engineMode == CaptureEngineMode.ULTRA_200MP
    val requestedTier = when (engineMode) {
        CaptureEngineMode.ULTRA_200MP -> ultraResolutionTier
        CaptureEngineMode.FAST -> 0
        else -> if (portraitMode) 0 else normalResolutionTier
    }
    val isAutoPhotoMode = !portraitMode && !coachEnabled.value && engineMode == CaptureEngineMode.STANDARD
    val manualExposure = shutterValue != "AUTO" || isoValue != "AUTO"
    val liveCapabilities = CaptureCapabilities(
        supportsUltraHdr = ultraHdrImageCapture != null,
        supportsHwHdrExt = hwHdrExtensionActive,
        supportsHwNightExt = hwNightExtensionActive,
        supportsRawDual = rawJpegImageCapture != null,
        supportsLiveVideo = liveVideoBound,
        cloudAvailable = UserManager.isLoggedIn && !ApiClient.offlineCheck()
    )
    val livePlan = CapturePlanResolver.resolve(
        engineMode = engineMode,
        requestedTier = requestedTier,
        hdrPreference = hdrPreference,
        nightTier = nightDurationMode,
        autoStandardPath = if (isAutoPhotoMode) autoStandardPath else AutoStandardPath.SINGLE,
        capabilities = liveCapabilities,
        manualExposure = manualExposure,
        burst30Active = burst30State.active,
        subjectMoving = previewMotionTracker.localMotionScore > 0.18f,
        allowAutoDecision = isAutoPhotoMode
    )
    val currentTier = livePlan.effectiveTier
    val agentSupported = livePlan.allowAgent
    val aiEnabled = if (portraitMode) portraitCloud else (aiFocusMode || (aiRequested && agentSupported))
    fun clearAiSession(exitFocusMode: Boolean) {
        pendingSaveRetry = null
        agentJob?.cancel()
        agentJob = null
        val activeRun = agentRun
        if (activeRun != null) {
            agentOrchestrator.dispose(activeRun.id, ctx.cacheDir)
            agentOrchestrator.reset()
        }
        agentRun = null
        agentOptions = null
        agentSource = null
        aiCapturingForAgent = false
        aiCaptureCancelled = exitFocusMode && capturing
        if (exitFocusMode) {
            aiFocusMode = false
            aiRequested = false
            aiLightArmed = false
            onImmersiveModeChanged(false)
            selectedStyleId = preAiStyleId
            val restoreMode = CameraUnifiedMode.entries.firstOrNull { it.id == preAiUnifiedModeId }
                ?: CameraUnifiedMode.PHOTO
            engineModeId = restoreMode.engineMode.id
            portraitMode = restoreMode == CameraUnifiedMode.PORTRAIT
            coachEnabled.value = restoreMode == CameraUnifiedMode.FRAME
            SettingsManager.aiCoachEnabled = coachEnabled.value
            if (restoreMode.engineMode.managesExposure) {
                shutterValue = "AUTO"
                isoValue = "AUTO"
            }
            autoCaptureAdvisor.reset()
            autoStandardPath = AutoStandardPath.SINGLE
            resetCoach()
            statusText = ""
        } else if (aiFocusMode) {
            resetCoach()
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            onImmersiveModeChanged(false)
        }
    }
    fun toggleAgent() {
        if (burst30State.active) return
        if (portraitMode) {
            if (capturing) return
            portraitCloud = !portraitCloud
            SettingsManager.cloudCameraFilters = portraitCloud
            statusText = if (portraitCloud) "云端处理 · 添加即梦人像精修" else "本地处理 · 模拟光圈"
            return
        }
        if (aiFocusMode || aiRequested) {
            clearAiSession(exitFocusMode = true)
            return
        }
        if (capturing) return
        preAiUnifiedModeId = when {
            engineMode == CaptureEngineMode.ULTRA_200MP -> CameraUnifiedMode.ULTRA_200MP.id
            engineMode == CaptureEngineMode.NIGHT_ART -> CameraUnifiedMode.NIGHT.id
            engineMode == CaptureEngineMode.FAST -> CameraUnifiedMode.FAST.id
            engineMode == CaptureEngineMode.LIVE -> CameraUnifiedMode.LIVE.id
            engineMode == CaptureEngineMode.HQ -> CameraUnifiedMode.HQ.id
            engineMode == CaptureEngineMode.HQ_RAW -> CameraUnifiedMode.RAW.id
            coachEnabled.value -> CameraUnifiedMode.FRAME.id
            else -> CameraUnifiedMode.PHOTO.id
        }
        preAiStyleId = selectedStyleId
        aiRequested = true
        aiLightArmed = true
        aiFocusMode = true
        aiCapturingForAgent = false
        aiCaptureCancelled = false
        statusText = ""
    }
    fun toggleHdr() {
        if (capturing || burst30State.active) return
        val res = CapturePlanResolver.onUserToggleHdr(
            currentPreference = hdrPreference,
            currentEffective = livePlan.hdrEffective,
            engineMode = engineMode,
            requestedTier = requestedTier
        )
        hdrPreference = res.hdrPreference
        SettingsManager.hdrPreference = res.hdrPreference
        if (res.newEngineMode != engineMode) {
            engineModeId = res.newEngineMode.id
        }
        if (res.newRequestedTier == 0 && !isUltra200Mode) {
            normalResolutionTier = 0
            SettingsManager.superResolution32 = false
        }
        statusText = res.notice
    }
    val flashPulseAllowed = engineMode.supportsFlashPulse(currentTier) &&
        (!manualExposure || engineMode == CaptureEngineMode.STANDARD)
    val flashMode = CameraFlashMode.fromId(flashModeId).let {
        when {
            camera?.cameraInfo?.hasFlashUnit() == false -> CameraFlashMode.OFF
            manualExposure && it == CameraFlashMode.AUTO -> CameraFlashMode.OFF
            !flashPulseAllowed && it != CameraFlashMode.TORCH -> CameraFlashMode.OFF
            else -> it
        }
    }
    val needsAnalysis = coachEnabled.value && !portraitMode
    // 中断、写盘失败或相机被抢占不代表硬件长期不可用。仅在本次相机页面中降级。
    var failedStreams by remember { mutableStateOf(emptySet<Pair<String, String>>()) }
    fun streamAvailable(feature: String): Boolean =
        (lensId to feature) !in failedStreams && !DeviceBlacklistStore.isBroken(ctx, feature, lensId)
    fun suspendStream(id: String, feature: String) {
        failedStreams = failedStreams + (id to feature)
    }
    val wantUltraHdr = !portraitMode && hdrPreference &&
        (engineMode == CaptureEngineMode.STANDARD || engineMode == CaptureEngineMode.LIVE) &&
        !isUltra200Mode &&
        !manualExposure &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
        streamAvailable("ultra_hdr_capture")
    val desiredExtensionMode = when {
        // 仅 3s 本地夜景可走硬件夜视扩展；10s 端云夜景优先走 16-bit 线性 RAW+JPEG 双流
        engineMode == CaptureEngineMode.NIGHT_ART && nightDurationMode == NightDurationMode.LOCAL_3S &&
            streamAvailable("ext_night") -> ExtensionMode.NIGHT
        else -> ExtensionMode.NONE
    }
    val wantRawDualCapture = !isUltra200Mode &&
        (engineMode == CaptureEngineMode.NIGHT_ART || engineMode == CaptureEngineMode.HQ_RAW) &&
        streamAvailable("raw_jpeg_capture")
    val wantLiveVideo = engineMode == CaptureEngineMode.LIVE && streamAvailable("live_video_stream")
    // 原生 YUV 与全尺寸 JPEG 同时绑定会迫使部分机型降低分辨率。脉冲闪光优先走硬件 JPEG。
    val wantBurstYuv = engineMode == CaptureEngineMode.FAST && !needsAnalysis &&
        flashMode != CameraFlashMode.AUTO && flashMode != CameraFlashMode.ON
    val extMgr = extensionsManager.takeIf { desiredExtensionMode != ExtensionMode.NONE }
    val pendingFastShots = remember { mutableIntStateOf(0) }
    var portraitSaving by remember { mutableStateOf(false) }
    var pendingStyleSaves by remember { mutableIntStateOf(0) }
    fun reserveStyleSave(): (() -> Unit)? {
        if (!styleSaveSlots.tryAcquire()) return null
        pendingStyleSaves++
        var held = true
        return {
            if (held) {
                held = false
                pendingStyleSaves--
                styleSaveSlots.release()
            }
        }
    }

    LaunchedEffect(previewView, cameraProvider, extMgr, lensId, desiredExtensionMode, wantUltraHdr,
        wantRawDualCapture, wantLiveVideo, wantBurstYuv, needsAnalysis, bindingRevision, portraitMode) {
        val provider = cameraProvider ?: return@LaunchedEffect
        val view = previewView ?: return@LaunchedEffect
        // 合并在 1× 附近短暂的反向切换，已接收的快门结束后再拆旧会话。
        if (boundLensId != null && boundLensId != lensId) delay(55)
        while (pendingFastShots.intValue > 0 || capturing || burst30State.active) delay(16)
        resetCoach()
        val generation = ++sessionGeneration
        focusResetJob?.cancel()
        focusUiState = null
        portraitFocus = null
        portraitFocusFuture = null
        liveRingBuffer.clear()
        liveVideoRecorder.stopInternal()
        liveVideoBound = false
        burstYuvGrabber.stopSession()
        burstYuvGrabber.markUnbound()
        burstYuvBound = false
        previewMotionTracker.reset()
        autoCaptureAdvisor.reset()
        autoStandardPath = AutoStandardPath.SINGLE
        camera = null
        boundLensId = null
        analysisBound = false
        ultraHdrImageCapture = null
        rawJpegImageCapture = null
        hwHdrExtensionActive = false
        hwNightExtensionActive = false
        val baseLensSelector = CameraSelector.Builder()
            .requireLensFacing(if (front) CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK)
            .addCameraFilter { infos -> infos.filter { Camera2CameraInfo.from(it).cameraId == lensId } }
            .build()

        // 探测 Tier 1 原生硬件 Ultra HDR (JPEG_R) 能力（标准模式走低延迟以守住 1s 出片预算，专用 HDR 模式优先质量）
        val ultraHdrCandidate: ImageCapture? = if (wantUltraHdr) {
            val supportsUltraHdr = runCatching {
                val info = provider.getCameraInfo(baseLensSelector)
                ImageCapture.getImageCaptureCapabilities(info)
                    .supportedOutputFormats
                    .contains(ImageCapture.OUTPUT_FORMAT_JPEG_ULTRA_HDR)
            }.getOrDefault(false)
            Log.i("UltraHdr", "镜头 id=$lensId OUTPUT_FORMAT_JPEG_ULTRA_HDR supported=$supportsUltraHdr")
            if (supportsUltraHdr) {
                runCatching {
                    val isDedicatedHdr = engineMode == CaptureEngineMode.HDR
                    val uhdrBuilder = ImageCapture.Builder()
                        .setCaptureMode(
                            if (isDedicatedHdr) ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY
                            else ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
                        )
                        .setOutputFormat(ImageCapture.OUTPUT_FORMAT_JPEG_ULTRA_HDR)
                        .setResolutionSelector(
                            ResolutionSelector.Builder()
                                .setResolutionStrategy(
                                    ResolutionStrategy(
                                        android.util.Size(4096, 3072),
                                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER
                                    )
                                )
                                .build()
                        )
                    if (isDedicatedHdr) {
                        Camera2Interop.Extender(uhdrBuilder)
                            .setCaptureRequestOption(
                                android.hardware.camera2.CaptureRequest.NOISE_REDUCTION_MODE,
                                android.hardware.camera2.CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY
                            )
                            .setCaptureRequestOption(
                                android.hardware.camera2.CaptureRequest.EDGE_MODE,
                                android.hardware.camera2.CaptureRequest.EDGE_MODE_HIGH_QUALITY
                            )
                    }
                    uhdrBuilder.build()
                }.onFailure {
                    Log.w("UltraHdr", "创建 Ultra HDR ImageCapture 失败: ${it.message}")
                }.getOrNull()
            } else null
        } else null

        exposureTelemetry = queryCameraExposureCapabilities(ctx, lensId, CameraExposureTelemetry())
        val lastTelemetryUpdateMs = java.util.concurrent.atomic.AtomicLong(0L)
        val previewBuilder = Preview.Builder()
        Camera2Interop.Extender(previewBuilder).setSessionCaptureCallback(
            object : android.hardware.camera2.CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(
                    session: android.hardware.camera2.CameraCaptureSession,
                    request: android.hardware.camera2.CaptureRequest,
                    result: android.hardware.camera2.TotalCaptureResult
                ) {
                    if (bracketingActiveRef.get()) return
                    val now = android.os.SystemClock.elapsedRealtime()
                    val prev = lastTelemetryUpdateMs.get()
                    if (now - prev < 200L || !lastTelemetryUpdateMs.compareAndSet(prev, now)) return
                    val expNs = result.get(android.hardware.camera2.CaptureResult.SENSOR_EXPOSURE_TIME) ?: return
                    val isoVal = result.get(android.hardware.camera2.CaptureResult.SENSOR_SENSITIVITY) ?: return
                    val apVal = result.get(android.hardware.camera2.CaptureResult.LENS_APERTURE)
                        ?: exposureTelemetry.aperture
                    val aeState = result.get(android.hardware.camera2.CaptureResult.CONTROL_AE_STATE)
                    val converged = aeState == null ||
                        aeState == android.hardware.camera2.CaptureResult.CONTROL_AE_STATE_CONVERGED ||
                        aeState == android.hardware.camera2.CaptureResult.CONTROL_AE_STATE_LOCKED ||
                        aeState == android.hardware.camera2.CaptureResult.CONTROL_AE_STATE_FLASH_REQUIRED
                    view.post {
                        if (!bracketingActiveRef.get() && generation == sessionGeneration && boundLensId == lensId) {
                            exposureTelemetry = CameraExposureTelemetry.fromLiveResult(
                                previous = exposureTelemetry,
                                exposureNs = expNs,
                                iso = isoVal,
                                aperture = apVal,
                                aeConverged = converged,
                                nowMs = now
                            )
                        }
                    }
                }
            }
        )
        val preview = previewBuilder
            .build()
            .also {
                it.surfaceProvider = view.surfaceProvider
            }
        try {
            // 构图分析：640×480 足够（内部还会降到 320），KEEP_ONLY_LATEST 丢旧帧
            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setResolutionSelector(
                    ResolutionSelector.Builder()
                        .setResolutionStrategy(
                            ResolutionStrategy(
                                android.util.Size(640, 480),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER
                            )
                        )
                        .build()
                )
                .build()
                .also { it.setAnalyzer(analysisExecutor, frameAnalyzer) }

            // 高速长按连拍 YUV 流（仅空闲时零开销 close，长按时直出 ~12-15fps，绝不牺牲 UltraHDR/引导）
            val burstYuvAnalysis = if (wantBurstYuv) {
                fastBurstAnalysis()
                    .also { it.setAnalyzer(analysisExecutor, burstYuvGrabber::onFrame) }
            } else null

            provider.unbindAll()

            // 引导依赖分析流。专用格式只能绑定双流时，优先保留实时引导。
            fun bind(selector: CameraSelector, capture: ImageCapture, allowDual: Boolean): androidx.camera.core.Camera? {
                if (needsAnalysis) {
                    try {
                        val bound = provider.bindToLifecycle(lifecycleOwner, selector, preview, capture, analysis)
                        analysisBound = true
                        return bound
                    } catch (error: Exception) {
                        Log.i("CameraX", "镜头 $lensId 三流不可用: ${error.message}")
                        provider.unbindAll()
                    }
                } else if (burstYuvAnalysis != null) {
                    try {
                        val bound = provider.bindToLifecycle(lifecycleOwner, selector, preview, burstYuvAnalysis)
                        Log.i("Burst30", "闪拍流 YUV=${burstYuvAnalysis.resolutionInfo?.resolution}")
                        burstYuvBound = true
                        return bound
                    } catch (error: Exception) {
                        Log.i("CameraX", "镜头 $lensId 原生 YUV 不可用，改用硬件 JPEG: ${error.message}")
                        burstYuvBound = false
                        provider.unbindAll()
                    }
                }
                if (!allowDual) return null
                return runCatching { provider.bindToLifecycle(lifecycleOwner, selector, preview, capture) }
                    .onFailure {
                        Log.w("CameraX", "镜头 $lensId 双流不可用: ${it.message}")
                        provider.unbindAll()
                    }.getOrNull()
            }

            // 实况真实相机视频流绑定：优先 1080p，冲突退 720p；若开启实时引导优先保引导并按能力尝试 4 流组合
            fun bindLiveWithVideo(capture: ImageCapture, markUltraHdr: Boolean): androidx.camera.core.Camera? {
                if (!wantLiveVideo) return null
                for (edge in listOf(1920, 1280)) {
                    val videoUseCase = liveVideoRecorder.createVideoCaptureUseCase(targetMaxLongEdge = edge)
                    if (needsAnalysis) {
                        try {
                            val bound = provider.bindToLifecycle(
                                lifecycleOwner, baseLensSelector, preview, capture, videoUseCase, analysis
                            )
                            analysisBound = true
                            liveVideoBound = true
                            if (markUltraHdr) ultraHdrImageCapture = capture
                            return bound
                        } catch (error: Exception) {
                            Log.i("CameraLive", "镜头 $lensId 实况 4 流(${edge}p)不可用: ${error.message}")
                            liveVideoRecorder.stopInternal()
                            provider.unbindAll()
                        }
                    } else {
                        try {
                            val bound = provider.bindToLifecycle(
                                lifecycleOwner, baseLensSelector, preview, capture, videoUseCase
                            )
                            liveVideoBound = true
                            if (markUltraHdr) ultraHdrImageCapture = capture
                            return bound
                        } catch (error: Exception) {
                            Log.i("CameraLive", "镜头 $lensId 实况 3 流(${edge}p)不可用: ${error.message}")
                            liveVideoRecorder.stopInternal()
                            provider.unbindAll()
                        }
                    }
                }
                return null
            }

            fun bindExtension(mode: Int): androidx.camera.core.Camera? {
                if (extMgr == null || desiredExtensionMode != mode) return null
                val selector = runCatching {
                    if (!extMgr.isExtensionAvailable(baseLensSelector, mode)) return null
                    extMgr.getExtensionEnabledCameraSelector(baseLensSelector, mode)
                }.getOrNull() ?: return null
                return bind(selector, imageCapture, !needsAnalysis)?.also {
                    hwNightExtensionActive = mode == ExtensionMode.NIGHT
                    hwHdrExtensionActive = mode == ExtensionMode.HDR
                }
            }

            fun bindRaw(): androidx.camera.core.Camera? {
                if (!wantRawDualCapture) return null
                val raw = runCatching {
                    val info = provider.getCameraInfo(baseLensSelector)
                    val formats = ImageCapture.getImageCaptureCapabilities(info).supportedOutputFormats
                    if (ImageCapture.OUTPUT_FORMAT_RAW_JPEG !in formats) return null
                    ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                        .setOutputFormat(ImageCapture.OUTPUT_FORMAT_RAW_JPEG)
                        .build()
                }.getOrNull() ?: return null
                return bind(baseLensSelector, raw, !needsAnalysis)?.also { rawJpegImageCapture = raw }
            }

            val boundCamera = if (wantLiveVideo) {
                // 实况优先保视频流可用：先试 Ultra HDR 封面 + 视频流，再试 SDR 封面 + 视频流；若开启引导且 4 流受限则保引导退回静态/缓冲
                (ultraHdrCandidate?.let { bindLiveWithVideo(it, markUltraHdr = true) }
                    ?: bindLiveWithVideo(imageCapture, markUltraHdr = false)
                    ?: bind(baseLensSelector, imageCapture, true))
            } else {
                ultraHdrCandidate?.let { capture ->
                    bind(baseLensSelector, capture, !needsAnalysis)?.also { ultraHdrImageCapture = capture }
                } ?: bindExtension(ExtensionMode.NIGHT)
                    ?: bindRaw()
                    ?: bindExtension(ExtensionMode.HDR)
                    ?: bind(baseLensSelector, imageCapture, true)
            } ?: error("镜头 $lensId 没有可用的预览和拍照组合")

            camera = boundCamera
            boundLensId = lensId
            boundForPortrait = portraitMode
            lensReadyAtMs = android.os.SystemClock.elapsedRealtime()
            if (needsAnalysis && !analysisBound) guide = GuideState(GuideStage.UNAVAILABLE)
            if (wantLiveVideo && !liveVideoBound) {
                statusText = if (needsAnalysis) "引导开启时流受限，实况将优先保静态封面" else "当前镜头使用兼容实况缓冲"
            }
            if (engineMode == CaptureEngineMode.HQ_RAW && rawJpegImageCapture == null) {
                statusText = "当前组合使用 JPEG 高光优化"
            }
            if (!boundCamera.cameraInfo.hasFlashUnit()) flashModeId = CameraFlashMode.OFF.id
            if (!exposureTelemetry.supportsManualSensor && manualExposure) {
                shutterValue = "AUTO"
                isoValue = "AUTO"
                statusText = "当前镜头已恢复自动曝光"
            }
            val maxZoom = boundCamera.cameraInfo.zoomState.value?.maxZoomRatio ?: 1f
            maxHardwareZoom = maxZoom.coerceAtLeast(1f)
            Log.i("CameraZoom", "镜头已绑定 id=$lensId max=$maxHardwareZoom analysis=$analysisBound " +
                "ultraHdr=${ultraHdrImageCapture != null} raw=${rawJpegImageCapture != null} " +
                "liveVideo=$liveVideoBound burstYuv=$burstYuvBound nightExt=$hwNightExtensionActive hdrExt=$hwHdrExtensionActive")
        } catch (error: Exception) {
            camera = null
            boundLensId = null
            liveVideoRecorder.stopInternal()
            liveVideoBound = false
            if (front) {
                frontRequested = false
                requestedZoom = 1f
                statusText = "前置镜头暂不可用，已返回后摄"
            } else if (isUltraWideActive) {
                requestedZoom = 1f
                wideBindFailed = true
                statusText = "超广角暂不可用，已切回主摄"
            } else {
                statusText = "相机打开失败，点快门重试"
            }
            Log.e("CameraX", "镜头 $lensId 绑定失败", error)
        }
    }
    LaunchedEffect(flashMode, camera, foreground, ultraHdrImageCapture, rawJpegImageCapture, sessionGeneration) {
        val cam = camera
        (ultraHdrImageCapture ?: rawJpegImageCapture ?: imageCapture).flashMode = when (flashMode) {
            CameraFlashMode.ON -> ImageCapture.FLASH_MODE_ON
            CameraFlashMode.AUTO -> ImageCapture.FLASH_MODE_AUTO
            else -> ImageCapture.FLASH_MODE_OFF
        }
        if (cam != null && cam.cameraInfo.hasFlashUnit()) {
            runCatching {
                cam.cameraControl.enableTorch(foreground && flashMode == CameraFlashMode.TORCH)
            }
        }
    }
    DisposableEffect(camera) {
        val bound = camera
        onDispose {
            runCatching {
                if (bound?.cameraInfo?.hasFlashUnit() == true) {
                    bound.cameraControl.enableTorch(false)
                }
            }
        }
    }
    val safeMaxHardwareZoom = maxHardwareZoom.coerceAtLeast(1f)
    val actualHardwareZoom = selectedZoom.coerceAtMost(safeMaxHardwareZoom)
    val digitalZoom = (selectedZoom / actualHardwareZoom).coerceAtLeast(1f)
    var activeOption by remember { mutableStateOf<CameraOptionKind?>(null) }
    var paramsDrawerOpen by remember { mutableStateOf(false) }
    var zoomDialExpanded by remember { mutableStateOf(false) }
    val animatedDigitalZoom by animateFloatAsState(
        targetValue = digitalZoom.coerceIn(1f, 120f),
        animationSpec = tween(
            durationMillis = if (zoomDialExpanded) 90 else 480,
            easing = androidx.compose.animation.core.FastOutSlowInEasing
        ),
        label = "digitalZoom"
    )
    val acquiring = capturing || pendingFastShots.intValue > 0
    LaunchedEffect(analysisRevision, needsAnalysis, camera, foreground, acquiring, analysisBound, lensId) {
        if (boundLensId != lensId || !foreground || !needsAnalysis || acquiring) return@LaunchedEffect
        if (!analysisBound) {
            guide = GuideState(GuideStage.UNAVAILABLE)
            return@LaunchedEffect
        }
        // 给镜头和数字预览一点收敛时间，再采集同一视野里的帧。
        delay(220)
        while (abs(animatedDigitalZoom - digitalZoom) > 0.01f) delay(32)
        val network = ctx.getSystemService(android.net.ConnectivityManager::class.java)
        val online = network?.getNetworkCapabilities(network.activeNetwork)
            ?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        val forceCloud = preferCloudNextAnalysis
        if (forceCloud) preferCloudNextAnalysis = false
        val review = UserManager.isLoggedIn && online && (
            forceCloud || (!ApiClient.offlineCheck() && android.os.SystemClock.elapsedRealtime() >= nextReviewAt)
        )
        frameAnalyzer.start(selectedZoom, safeMaxHardwareZoom, false, review, aspectSpec.previewAspect())
    }
    LaunchedEffect(selectedZoom, camera, safeMaxHardwareZoom, analysisRevision, acquiring, boundLensId, lensId, sessionGeneration) {
        if (boundLensId != lensId || acquiring || guide.stage == GuideStage.ZOOMING || guide.stage == GuideStage.READY) return@LaunchedEffect
        val currentCamera = camera ?: return@LaunchedEffect
        try {
            val zoomState = currentCamera.cameraInfo.zoomState.value
            val minZoom = zoomState?.minZoomRatio ?: 1f
            val hardwareZoom = selectedZoom.coerceIn(minZoom, safeMaxHardwareZoom)
            currentCamera.cameraControl.setZoomRatio(hardwareZoom)
            Log.d(
                "CameraZoom",
                "预览倍率变化：选择=${selectedZoom}x，硬件=${hardwareZoom}x，数字=${selectedZoom / hardwareZoom}x，最大硬件=${safeMaxHardwareZoom}x"
            )
        } catch (e: Exception) {
            Log.e("CameraZoom", "设置倍率失败", e)
        }
    }
    val shutterOptions = listOf("AUTO","1/1000","1/500","1/250","1/125","1/60","1/30","1/15","1/8","1/4","1/2","1s")
        .filter { it == "AUTO" || shutterNanos(it) in exposureTelemetry.minExposureNs..exposureTelemetry.maxExposureNs }
    val isoOptions = listOf("AUTO","100","200","400","800","1600","3200","6400")
        .filter { it == "AUTO" || it.toInt() in exposureTelemetry.minIso..exposureTelemetry.maxIso }
    val unifiedMode = when {
        portraitMode -> CameraUnifiedMode.PORTRAIT
        engineMode == CaptureEngineMode.ULTRA_200MP -> CameraUnifiedMode.ULTRA_200MP
        engineMode == CaptureEngineMode.NIGHT_ART -> CameraUnifiedMode.NIGHT
        engineMode == CaptureEngineMode.FAST -> CameraUnifiedMode.FAST
        engineMode == CaptureEngineMode.LIVE -> CameraUnifiedMode.LIVE
        engineMode == CaptureEngineMode.HQ -> CameraUnifiedMode.HQ
        engineMode == CaptureEngineMode.HQ_RAW -> CameraUnifiedMode.RAW
        coachEnabled.value -> CameraUnifiedMode.FRAME
        else -> CameraUnifiedMode.PHOTO
    }
    fun selectUnifiedMode(next: CameraUnifiedMode) {
        if (capturing || burst30State.active) return
        activeOption = null
        paramsDrawerOpen = false
        zoomDialExpanded = false
        engineModeId = next.engineMode.id
        resetCoach()
        portraitMode = next == CameraUnifiedMode.PORTRAIT
        coachEnabled.value = next == CameraUnifiedMode.FRAME
        SettingsManager.aiCoachEnabled = coachEnabled.value
        if (next.engineMode.managesExposure) {
            shutterValue = "AUTO"
            isoValue = "AUTO"
        }
        if (!next.isAutoCapable) {
            autoCaptureAdvisor.reset()
            autoStandardPath = AutoStandardPath.SINGLE
        }
        statusText = when (next) {
            CameraUnifiedMode.ULTRA_200MP -> "两亿超清 · ${ultraResolutionTier}MP（顶部可切 50 / 200MP）"
            CameraUnifiedMode.FAST -> "一瞬闪拍 · 点按抓拍，长按快门高速连拍"
            CameraUnifiedMode.NIGHT -> "夜景 · ${nightDurationMode.label}"
            CameraUnifiedMode.LIVE -> "实况照片 · 真实视频流预录"
            CameraUnifiedMode.HQ -> "HQ 高质量多帧融合"
            CameraUnifiedMode.RAW -> "HQ RAW · 16-bit DNG + 线性显影"
            CameraUnifiedMode.FRAME -> "智能构图 · 实时引导"
            CameraUnifiedMode.PORTRAIT -> if (front) "前置人像 · 点击画面切换焦点" else "主摄 · 点击画面切换焦点"
            CameraUnifiedMode.PHOTO -> "拍照 · 自动画质与场景优化"
        }
    }
    fun applyCameraControls() {
        val currentCamera = camera ?: return
        // 包围曝光采集中由 bracketing 协程独占 Camera2 曝光控制，采集结束立即恢复
        if (bracketingActiveRef.get()) return
        try {
            // 曝光补偿必须按"补偿步长"换算成 Index，
            // 旧实现直接把 0..12 的下标当档位下发，实际范围变成 0~+4EV。
            val exposureState = currentCamera.cameraInfo.exposureState
            val step = exposureState.exposureCompensationStep.toFloat()
            if (step > 0f) {
                val range = exposureState.exposureCompensationRange
                val index = (EV_VALUES[evIndex] / step).roundToInt()
                    .coerceIn(range.lower, range.upper)
                currentCamera.cameraControl.setExposureCompensationIndex(index)
            }

            val camera2Control = Camera2CameraControl.from(currentCamera.cameraControl)
            val builder = CaptureRequestOptions.Builder()

            // 手动曝光必须同时锁 ISO 和快门，只锁一个会让 AE 停摆、取景发黑。
            // 关键修复：自动曝光下绝不能覆写 CONTROL_AE_MODE=ON，否则会直接屏蔽 CameraX 的
            // FLASH_MODE_ON / FLASH_MODE_AUTO 硬件闪光灯（Camera2 中 AE_MODE_ON 等价于禁用闪光）！
            val isoManual = isoValue != "AUTO"
            val shutterManual = shutterValue != "AUTO"
            var hasOverrides = false
            if (isoManual || shutterManual) {
                hasOverrides = true
                builder.setCaptureRequestOption(
                    android.hardware.camera2.CaptureRequest.CONTROL_AE_MODE,
                    android.hardware.camera2.CaptureRequest.CONTROL_AE_MODE_OFF
                )
                val iso = if (isoManual) isoValue.toInt() else 200
                val nanos = if (shutterManual) shutterNanos(shutterValue) else 16_666_667L
                builder.setCaptureRequestOption(
                    android.hardware.camera2.CaptureRequest.SENSOR_SENSITIVITY,
                    exposureTelemetry.clampIso(iso)
                )
                builder.setCaptureRequestOption(
                    android.hardware.camera2.CaptureRequest.SENSOR_EXPOSURE_TIME,
                    exposureTelemetry.clampExposureNs(nanos)
                )
            }

            // 连拍期间锁 AE/AWB：冻结当前已收敛的曝光与白平衡，保证多帧参数一致。
            if (burstLockAeAwb) {
                hasOverrides = true
                if (!isoManual && !shutterManual) {
                    builder.setCaptureRequestOption(android.hardware.camera2.CaptureRequest.CONTROL_AE_LOCK, true)
                }
                builder.setCaptureRequestOption(
                    android.hardware.camera2.CaptureRequest.CONTROL_AWB_LOCK,
                    true
                )
            }
            // HQ 多帧采样阶段关闭 HAL 层硬件降噪/涂抹与锐化（遵守硬件黑名单降级）
            if (disableHalAnr && !DeviceBlacklistStore.isBroken(ctx, "anr_off", lensId)) {
                runCatching {
                    hasOverrides = true
                    builder.setCaptureRequestOption(
                        android.hardware.camera2.CaptureRequest.NOISE_REDUCTION_MODE,
                        android.hardware.camera2.CaptureRequest.NOISE_REDUCTION_MODE_OFF
                    )
                    builder.setCaptureRequestOption(
                        android.hardware.camera2.CaptureRequest.EDGE_MODE,
                        android.hardware.camera2.CaptureRequest.EDGE_MODE_OFF
                    )
                }.onFailure {
                    DeviceBlacklistStore.markBroken(ctx, "anr_off", lensId)
                }
            }

            if (hasOverrides) {
                camera2Control.setCaptureRequestOptions(builder.build())
            } else {
                // 清空 Camera2 覆盖项，把 AE / 闪光灯控制权完整交还给 CameraX
                camera2Control.clearCaptureRequestOptions()
            }
        } catch (e: Exception) {
            Log.e("CameraPro", "专业参数设置失败", e)
        }
    }
    LaunchedEffect(shutterValue, isoValue, evIndex, camera, burstLockAeAwb, disableHalAnr, bracketingActive, sessionGeneration) {
        if (!bracketingActive) applyCameraControls()
    }

    /** 启动一次 Agent 流水线：分析 → 处理 → 文案 → 上传 → 等待确认 */
    fun launchAgent(
        source: Bitmap,
        options: AgentOptions,
        shutter: String,
        iso: String,
        ev: String
    ) {
        if (aiFocusMode && aiCaptureCancelled) {
            aiCapturingForAgent = false
            aiCaptureCancelled = false
            if (!source.isRecycled) source.recycle()
            return
        }
        if (!UserManager.isLoggedIn) {
            aiCapturingForAgent = false
            Toast.makeText(ctx, "请先登录后再使用 AI 一键处理", Toast.LENGTH_SHORT).show()
            return
        }
        val run = AgentRun(intent = options.userIntent).apply {
            status = AgentStatus.RUNNING
        }
        agentRun = run
        aiCapturingForAgent = false
        if (!aiFocusMode) aiLightArmed = false
        agentOptions = options
        agentSource = source

        agentJob?.cancel()
        agentJob = pipelineScope.launch {
            try {
                // 所有磁盘 JPEG 编码与阻塞定位/反向地理编码均下沉至 IO 线程并设超时，彻底消除按快门后的主线程卡顿与短时假死
                val savedSourcePath = withContext(Dispatchers.IO) {
                    try {
                        ImageIo.saveToCache(ctx, source, "agent_src_${run.id}.jpg").absolutePath
                    } catch (e: Exception) {
                        Log.w("CameraAgent", "保存原图失败", e)
                        null
                    }
                }
                run.sourcePath = savedSourcePath
                val (gps, locName) = withContext(Dispatchers.IO) {
                    val loc = if (SettingsManager.autoTagLocation) getLastKnownLocation(ctx) else null
                    val name = if (loc != null) {
                        kotlinx.coroutines.withTimeoutOrNull(1200L) {
                            reverseGeocode(ctx, loc.first, loc.second)
                        } ?: ""
                    } else ""
                    loc to name
                }
                agentOrchestrator.run(
                    source = source,
                    options = options,
                    run = run,
                    cacheDir = ctx.cacheDir,
                    locationName = locName,
                    latitude = gps?.first ?: 0.0,
                    longitude = gps?.second ?: 0.0,
                    exif = mapOf(
                        "shutter" to shutter,
                        "iso" to iso,
                        "ev" to ev,
                        "focal" to ""
                    )
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("CameraAgent", "Agent 执行失败", e)
                run.status = com.example.mpfor200.agent.AgentStatus.FAILED
                run.error = e.message ?: "未知错误"
            }
        }
    }

    val cameraGlass = rememberLayerBackdrop()
    val effectiveZoom = if (autoZoom == 1f && hasUltraWide) requestedZoom
        else zoomRange.displayZoom(currentZoom, lensId)
    val focalMm = zoomRange.equivalentMm(currentZoom, lensId).roundToInt()

    var watermarkEnabled by remember { mutableStateOf(SettingsManager.watermarkEnabled) }
    var latestPhotoUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var photoRefreshTick by remember { mutableIntStateOf(0) }
    val documentScan = rememberDocumentScan { photoRefreshTick++ }

    // LIVE 动态照片模式：优先由真实相机视频流 [liveVideoRecorder] 硬件预录；仅在流受限未绑定视频流时退回轻量级缓冲
    var liveShotZoom by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(engineMode, liveVideoBound, foreground, previewView, aspectSpecId, camera, lensId, boundLensId) {
        liveRingBuffer.clear()
        if (engineMode != CaptureEngineMode.LIVE || liveVideoBound || !foreground || boundLensId != lensId) {
            return@LaunchedEffect
        }
        val pv = previewView ?: return@LaunchedEffect
        while (foreground) {
            val timestamp = android.os.SystemClock.elapsedRealtime()
            val scale = liveShotZoom ?: (animatedDigitalZoom * extraDigitalZoom)
            val bmp = pv.bitmap
            if (bmp != null) {
                try {
                    withContext(Dispatchers.Default) {
                        val zoomed = cropBitmap(bmp, scale)
                        val cropped = aspectSpec.cropBitmap(zoomed)
                        liveRingBuffer.pushBitmap(cropped, timestamp)
                        if (cropped !== zoomed) cropped.recycle()
                        if (zoomed !== bmp) zoomed.recycle()
                    }
                } finally {
                    bmp.recycle()
                }
            }
            delay((72L - (android.os.SystemClock.elapsedRealtime() - timestamp)).coerceAtLeast(1L))
        }
    }

    // 仅「拍照」模式运行低分辨率主体运动检测 + 自动拍摄路径决策（其他任何模式均不被自动判断打断）
    LaunchedEffect(unifiedMode, foreground, previewView, boundLensId, lensId, manualExposure, flashMode) {
        if (unifiedMode != CameraUnifiedMode.PHOTO || !foreground || boundLensId != lensId) {
            autoCaptureAdvisor.reset()
            autoStandardPath = AutoStandardPath.SINGLE
            return@LaunchedEffect
        }
        val pv = previewView ?: return@LaunchedEffect
        val mw = 64
        val mh = 48
        val pxBuf = IntArray(mw * mh)
        val lumaBuf = FloatArray(mw * mh)
        while (foreground && unifiedMode == CameraUnifiedMode.PHOTO && boundLensId == lensId) {
            val nowMs = android.os.SystemClock.elapsedRealtime()
            if (!capturing && !burst30State.active) {
                val rawBmp = pv.bitmap
                if (rawBmp != null) {
                    val visionZoom = animatedDigitalZoom * extraDigitalZoom
                    try {
                        withContext(Dispatchers.Default) {
                            visionFeed.offer(rawBmp, visionZoom)
                            val tiny = Bitmap.createScaledBitmap(rawBmp, mw, mh, false)
                            tiny.getPixels(pxBuf, 0, mw, 0, 0, mw, mh)
                            if (tiny !== rawBmp) tiny.recycle()
                            for (i in 0 until mw * mh) {
                                val p = pxBuf[i]
                                lumaBuf[i] = (0.299f * ((p shr 16) and 0xFF) +
                                    0.587f * ((p shr 8) and 0xFF) +
                                    0.114f * (p and 0xFF)) / 255f
                            }
                            previewMotionTracker.pushLumaFrame(lumaBuf, mw, mh, nowMs)
                        }
                    } finally {
                        rawBmp.recycle()
                    }
                }
                val tele = exposureTelemetry
                val nextAuto = autoCaptureAdvisor.update(
                    telemetry = tele,
                    stability = stabilityTracker.snapshot,
                    subjectMotionScore = previewMotionTracker.localMotionScore,
                    hasFreshMotion = previewMotionTracker.hasReliableSignal(nowMs),
                    meteringConverged = tele.aeConverged && tele.isMeteringFresh(nowMs),
                    manualExposure = manualExposure,
                    flashActive = flashMode == CameraFlashMode.ON || flashMode == CameraFlashMode.TORCH,
                    lensSettled = lensReadyAtMs > 0L && (nowMs - lensReadyAtMs) >= 750L,
                    zoomRatio = selectedZoom
                )
                if (nextAuto != autoStandardPath) {
                    autoStandardPath = nextAuto
                }
            }
            delay(180L)
        }
    }

    // 陀螺仪 + 加速度计稳定度追踪：仅「拍照」自动决策与「夜景」模式按需开启
    val needStabilitySensor = foreground && (
        isAutoPhotoMode ||
            engineMode == CaptureEngineMode.NIGHT_ART ||
            liveBracketCapture.active
        )
    DisposableEffect(needStabilitySensor, liveBracketCapture.active, engineMode) {
        if (!needStabilitySensor) {
            stabilityTracker.reset()
            stabilitySnapshot = StabilitySnapshot()
            return@DisposableEffect onDispose {}
        }
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as? android.hardware.SensorManager
        val gyro = sm?.getDefaultSensor(android.hardware.Sensor.TYPE_GYROSCOPE)
        val accel = sm?.getDefaultSensor(android.hardware.Sensor.TYPE_ACCELEROMETER)
        if (sm == null || gyro == null) {
            return@DisposableEffect onDispose {}
        }
        val highRate = liveBracketCapture.active
        val lowRateStd = engineMode == CaptureEngineMode.STANDARD && !highRate
        val minIntervalMs = when {
            highRate -> 28L
            lowRateStd -> 180L
            else -> 95L
        }
        var lastPublishMs = 0L
        val listener = object : android.hardware.SensorEventListener {
            override fun onSensorChanged(event: android.hardware.SensorEvent) {
                val nowMs = android.os.SystemClock.elapsedRealtime()
                val snap = when (event.sensor.type) {
                    android.hardware.Sensor.TYPE_GYROSCOPE ->
                        stabilityTracker.onGyroscope(event.values[0], event.values[1], event.values[2], event.timestamp, nowMs)
                    android.hardware.Sensor.TYPE_ACCELEROMETER ->
                        stabilityTracker.onAccelerometer(event.values[0], event.values[1], event.values[2], nowMs)
                    else -> return
                }
                if (nowMs - lastPublishMs >= minIntervalMs) {
                    lastPublishMs = nowMs
                    stabilitySnapshot = snap
                }
            }
            override fun onAccuracyChanged(sensor: android.hardware.Sensor?, accuracy: Int) = Unit
        }
        val rate = when {
            highRate -> android.hardware.SensorManager.SENSOR_DELAY_GAME
            lowRateStd -> android.hardware.SensorManager.SENSOR_DELAY_NORMAL
            else -> android.hardware.SensorManager.SENSOR_DELAY_UI
        }
        sm.registerListener(listener, gyro, rate)
        if (accel != null) sm.registerListener(listener, accel, rate)
        onDispose { sm.unregisterListener(listener) }
    }

    // 拍前实时规划（供取景器顶部胶囊实时显示预计夜景秒数与 HDR 包围帧数）
    val previewNightPlan = remember(exposureTelemetry, stabilitySnapshot.level, nightDurationMode) {
        NightExposurePlanner.plan(
            telemetry = exposureTelemetry,
            stability = stabilitySnapshot.level,
            portraitMode = false,
            durationMode = nightDurationMode
        )
    }
    val filterRevision by CloudCameraFilter.revision.collectAsState()
    val pendingFilters by CloudCameraFilter.pending.collectAsState()
    LaunchedEffect(photoRefreshTick, filterRevision) {
        latestPhotoUri = withContext(Dispatchers.IO) { queryLatestGalleryPhoto(ctx) }
    }

    fun setUnifiedZoom(target: Float) {
        if (capturing || portraitMode) return
        val next = target.coerceIn(if (hasUltraWide) 0.5f else 1f, 120f)
        if (requestedZoom == next && autoZoom == 1f) return
        resetCoach()
        requestedZoom = next
        statusText = when {
            next == 0.5f -> "0.5× 超广角"
            next > safeMaxHardwareZoom && !isUltraWideActive -> "${formatZoom(next)} 数字裁切"
            else -> ""
        }
    }

    fun selectFlashMode(next: CameraFlashMode) {
        if (capturing) return
        if (next != CameraFlashMode.OFF && camera?.cameraInfo?.hasFlashUnit() == false) {
            statusText = "当前镜头无闪光灯（请切回 1× 主摄）"
            return
        }
        val pulse = next == CameraFlashMode.ON || next == CameraFlashMode.AUTO
        if (manualExposure && next == CameraFlashMode.AUTO) {
            statusText = "手动曝光请选强制闪光或常亮"
            return
        }
        if (pulse && !flashPulseAllowed) {
            statusText = "当前组合仅支持常亮补光"
            return
        }
        flashModeId = next.id
        statusText = "闪光灯：${next.label}"
    }

    fun triggerManualFocus(offset: Offset, lock: Boolean) {
        val cam = camera ?: return
        val pv = previewView ?: return
        if (boundLensId != lensId) return
        val crop = aspectSpec.computeCropBounds(pv.width, pv.height)
        if (offset.x < crop[0] || offset.x >= crop[0] + crop[2] ||
            offset.y < crop[1] || offset.y >= crop[1] + crop[3]) return
        if (portraitMode) {
            if (!boundForPortrait) return
            portraitFocus = PortraitPoint(offset.x / pv.width, offset.y / pv.height)
        }
        val scale = if (portraitMode) portraitCropZoom else animatedDigitalZoom * extraDigitalZoom
        val center = Offset(pv.width / 2f, pv.height / 2f)
        val sensorPoint = center + (offset - center) / scale
        val point = pv.meteringPointFactory.createPoint(sensorPoint.x, sensorPoint.y)
        val builder = FocusMeteringAction.Builder(
            point,
            FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
        )
        if (lock || portraitMode) {
            builder.disableAutoCancel()
        } else {
            builder.setAutoCancelDuration(5L, java.util.concurrent.TimeUnit.SECONDS)
        }
        val token = ++focusToken
        focusUiState = CameraFocusUiState(
            point = offset,
            locked = lock,
            status = FocusStatus.FOCUSING,
            token = token
        )
        if (lock) AppHaptics.confirm(view) else AppHaptics.lightTap(view)

        focusResetJob?.cancel()
        runCatching {
            val future = cam.cameraControl.startFocusAndMetering(builder.build())
            if (portraitMode) portraitFocusFuture = future
            future.addListener(
                {
                    val ok = runCatching { future.get().isFocusSuccessful }.getOrDefault(false)
                    if (focusUiState?.token == token) {
                        focusUiState = focusUiState?.copy(
                            status = if (ok) FocusStatus.FOCUSED else FocusStatus.FAILED
                        )
                        if (ok) AppHaptics.detent(view)
                    }
                },
                ContextCompat.getMainExecutor(ctx)
            )
        }.onFailure {
            focusUiState = focusUiState?.copy(status = FocusStatus.FAILED)
        }
        if (!lock) {
            // 与 setAutoCancelDuration(5s) 同步，5 秒后静默切回连续自动对焦指示
            focusResetJob = pipelineScope.launch {
                delay(5000L)
                if (focusUiState?.token == token && focusUiState?.locked == false) {
                    focusUiState = null
                }
            }
        }
    }

    fun resetToAutoFocus(showStatus: Boolean = true) {
        focusResetJob?.cancel()
        runCatching { camera?.cameraControl?.cancelFocusAndMetering() }
        focusUiState = null
        portraitFocus = null
        portraitFocusFuture = null
        if (showStatus) statusText = "已恢复连续自动对焦"
    }

    fun focusDetectedPortrait(point: PortraitPoint) {
        val pv = previewView ?: return
        val cam = camera ?: return
        if (!portraitMode || !boundForPortrait || portraitFocus != null || capturing || pv.width == 0 || pv.height == 0) return
        if (point.inCrop(pv.width.toFloat() / pv.height, aspectSpec.previewAspect()) == null) return
        val x = (.5f + (point.x - .5f) / portraitCropZoom) * pv.width
        val y = (.5f + (point.y - .5f) / portraitCropZoom) * pv.height
        val target = pv.meteringPointFactory.createPoint(x, y)
        val action = FocusMeteringAction.Builder(target, FocusMeteringAction.FLAG_AF).disableAutoCancel().build()
        portraitFocusFuture = runCatching { cam.cameraControl.startFocusAndMetering(action) }.getOrNull()
    }

    val gridChoices = remember {
        listOf(
            Triple("", "关闭", "关闭全部构图辅助线"),
            Triple("thirds", "三分", "三分法井字构图线（支持多选叠加）"),
            Triple("golden", "黄金", "黄金分割比例线与螺旋（支持多选叠加）"),
            Triple("diagonal", "对角", "对角线引导（支持多选叠加）"),
            Triple("center", "中心", "中心十字与对称框（支持多选叠加）"),
            Triple("level", "水平仪", "实时姿态水平仪，可与任意构图线叠加")
        )
    }
    val gridEnabled = activeGuides.isNotEmpty()
    val activeGridLabels = remember(activeGuides) {
        gridChoices.filter { it.first.isNotEmpty() && it.first in activeGuides }.map { it.second }
    }
    val currentGridIndex = if (!gridEnabled) 0
    else gridChoices.indexOfFirst { it.first in activeGuides }.coerceAtLeast(1)
    val multiSelectedGridIndices = remember(activeGuides) {
        if (activeGuides.isEmpty()) setOf(0)
        else gridChoices.mapIndexedNotNull { idx, item ->
            if (item.first.isNotEmpty() && item.first in activeGuides) idx else null
        }.toSet().ifEmpty { setOf(0) }
    }
    val currentGridShort = when (activeGridLabels.size) {
        0 -> "关"
        1 -> activeGridLabels.first()
        2 -> activeGridLabels.joinToString("+") { it.replace("水平仪", "水平") }
        else -> "构图×${activeGridLabels.size}"
    }
    val gridMultiTitle = when (activeGridLabels.size) {
        0 -> "辅助线关闭"
        1 -> "${activeGridLabels.first()}构图"
        2 -> activeGridLabels.joinToString(" + ")
        else -> "已叠加 ${activeGridLabels.size} 项辅助线"
    }

    val evText = EV_OPTIONS.getOrNull(evIndex) ?: "0.0"
    val exclusiveNightPolish = SettingsManager.cloudCameraFilters && engineMode == CaptureEngineMode.NIGHT_ART &&
        nightDurationMode == NightDurationMode.CLOUD_10S
    val cloudFiltersAvailable = SettingsManager.cloudCameraFilters && engineMode != CaptureEngineMode.NIGHT_ART
    val styleChoices = CameraLook.options(cloudFiltersAvailable)
    val selectedLook = CameraLook.at(selectedStyleId).takeIf { !exclusiveNightPolish && it in styleChoices }
        ?: CameraLook.original
    val activeTonePalette = if (unifiedMode.allowsFilter && !exclusiveNightPolish) tonePalette else CameraTonePalette.Neutral
    val previewLook = selectedLook.takeIf { unifiedMode.allowsFilter && (it != CameraLook.original || !activeTonePalette.isNeutral) }
    val previewStrength = if (cloudFiltersAvailable) 1f else filterStrength
    val previewFilterBinding = remember { mutableStateOf<CameraFilterPreview?>(null) }
    DisposableEffect(previewView) {
        val binding = previewView?.let(::CameraFilterPreview)
        previewFilterBinding.value = binding
        onDispose {
            binding?.dispose()
            previewFilterBinding.value = null
        }
    }
    LaunchedEffect(previewFilterBinding.value, previewLook, previewStrength, activeTonePalette) {
        val binding = previewFilterBinding.value ?: return@LaunchedEffect
        if (previewLook == null) {
            binding.show(null)
        } else {
            val effect = withContext(Dispatchers.Default) {
                CameraTone.buildPreview(previewLook, previewStrength, activeTonePalette)
            }
            binding.show(effect)
        }
    }

    fun openOptionSheet(kind: CameraOptionKind) {
        if (portraitMode && (kind == CameraOptionKind.FILTER || kind == CameraOptionKind.RESOLUTION)) {
            statusText = if (kind == CameraOptionKind.FILTER) "人像模式使用模拟光圈与专用精修" else "人像模式使用镜头原生分辨率"
            return
        }
        if (kind == CameraOptionKind.FILTER && exclusiveNightPolish) {
            statusText = "10 秒夜景使用专用即梦夜景精修"
            return
        }
        if (unifiedMode == CameraUnifiedMode.FAST &&
            (kind == CameraOptionKind.FILTER || kind == CameraOptionKind.RESOLUTION)) {
            statusText = "一瞬闪拍使用原生分辨率，不叠加滤镜"
            return
        }
        if (capturing) return
        if (kind == CameraOptionKind.SHUTTER || kind == CameraOptionKind.ISO) {
            if (engineMode.managesExposure || !exposureTelemetry.supportsManualSensor) {
                statusText = if (engineMode.managesExposure) "当前模式自动控制曝光" else "镜头不支持手动曝光"
                paramsDrawerOpen = false
                return
            }
        }
        if (kind == CameraOptionKind.EV && manualExposure) {
            statusText = "快门和 ISO 恢复自动后可调 EV"
            paramsDrawerOpen = false
            return
        }
        paramsDrawerOpen = false
        zoomDialExpanded = false
        activeOption = kind.takeUnless { activeOption == it }
    }

    fun buildOptionItems(kind: CameraOptionKind): Pair<List<CameraOptionItem>, Int> = when (kind) {
        CameraOptionKind.FLASH -> {
            val items = CameraFlashMode.entries.map { m ->
                CameraOptionItem(m.shortLabel, m.label, m.desc)
            }
            items to CameraFlashMode.entries.indexOf(flashMode).coerceAtLeast(0)
        }
        CameraOptionKind.RESOLUTION -> {
            if (isUltra200Mode) {
                val items = listOf(
                    CameraOptionItem("50 MP", "50 MP", "高速连拍 4 帧融合 + ESPCN×2 超分 + 即梦 AI 画质通透精修。"),
                    CameraOptionItem("200 MP", "200 MP", "高速连拍 4 帧融合 + 二阶段 200MP 重建 + 即梦 AI 画质通透精修。")
                )
                items to if (ultraResolutionTier == 50) 0 else 1
            } else {
                val items = listOf(
                    CameraOptionItem("12 MP", "12 MP", "单张直出，极速响应。"),
                    CameraOptionItem("32 MP", "32 MP", "端侧 Lanczos3 + 降噪 + USM 经典超分，离线可用。")
                )
                items to if (normalResolutionTier == 32) 1 else 0
            }
        }
        CameraOptionKind.FILTER -> {
            val items = styleChoices.map { s ->
                val route = if (cloudFiltersAvailable) "即梦 · 取景为近似效果" else "本地处理"
                CameraOptionItem(s.label, s.label, if (s == CameraLook.original) s.desc else "$route · ${s.desc}")
            }
            items to styleChoices.indexOf(selectedLook).coerceAtLeast(0)
        }
        CameraOptionKind.ASPECT -> {
            val items = AspectRatioSpec.entries.map { sp ->
                CameraOptionItem(sp.shortLabel, sp.label, sp.desc)
            }
            items to AspectRatioSpec.entries.indexOf(aspectSpec).coerceAtLeast(0)
        }
        CameraOptionKind.ENGINE -> {
            val items = CaptureEngineMode.entries.map { m ->
                CameraOptionItem(m.shortLabel, m.label, m.desc)
            }
            items to CaptureEngineMode.entries.indexOf(engineMode).coerceAtLeast(0)
        }
        CameraOptionKind.EV -> {
            val items = EV_OPTIONS.map { v ->
                val desc = if (v == "0.0") "默认自动测光曝光补偿" else "手动曝光补偿 $v EV"
                CameraOptionItem(v, "$v EV", desc)
            }
            items to evIndex.coerceIn(0, EV_OPTIONS.lastIndex)
        }
        CameraOptionKind.SHUTTER -> {
            val items = shutterOptions.map { s ->
                CameraOptionItem(
                    shortLabel = s,
                    displayValue = if (s == "AUTO") "自动快门" else "${s}s",
                    description = if (s == "AUTO") "由相机自动控制快门速度" else "手动快门锁定 $s 秒（同时接管手动曝光）"
                )
            }
            items to shutterOptions.indexOf(shutterValue).coerceAtLeast(0)
        }
        CameraOptionKind.ISO -> {
            val items = isoOptions.map { s ->
                CameraOptionItem(
                    shortLabel = s,
                    displayValue = if (s == "AUTO") "自动 ISO" else "ISO $s",
                    description = if (s == "AUTO") "由相机自动调节感光度" else "手动感光度 ISO $s（同时接管手动曝光）"
                )
            }
            items to isoOptions.indexOf(isoValue).coerceAtLeast(0)
        }
        CameraOptionKind.GRID -> {
            val items = gridChoices.map { (_, label, desc) ->
                CameraOptionItem(label, if (label == "关闭") "辅助线关闭" else "${label}构图", desc)
            }
            items to currentGridIndex
        }
    }

    fun onSelectOptionItem(kind: CameraOptionKind, index: Int) {
        if (capturing) return
        when (kind) {
            CameraOptionKind.FLASH -> {
                val chosen = CameraFlashMode.entries.getOrElse(index) { CameraFlashMode.OFF }
                selectFlashMode(chosen)
            }
            CameraOptionKind.RESOLUTION -> {
                if (isUltra200Mode) {
                    val chosen = if (index == 0) 50 else 200
                    ultraResolutionTier = chosen
                    SettingsManager.superResolutionTargetMp = chosen
                    statusText = "两亿超清 · ${chosen}MP + 即梦 AI 画质精修"
                } else {
                    val tier = if (index == 1) 32 else 0
                    normalResolutionTier = tier
                    SettingsManager.superResolution32 = tier == 32
                    statusText = if (tier == 32) "${unifiedMode.label} · 32MP 本地超分" else "12MP · 原生像素"
                }
            }
            CameraOptionKind.FILTER -> {
                val style = styleChoices.getOrElse(index) { CameraLook.original }
                selectedStyleId = style.id
                if (activeOption != CameraOptionKind.FILTER) {
                    val route = if (cloudFiltersAvailable) "云端" else "本地"
                    statusText = if (style == CameraLook.original) "已关闭滤镜" else "$route · ${style.label} · ${style.desc}"
                }
            }
            CameraOptionKind.ASPECT -> {
                val chosen = AspectRatioSpec.entries.getOrElse(index) { AspectRatioSpec.RATIO_4_3 }
                if (chosen != aspectSpec) resetCoach()
                aspectSpecId = chosen.id
                statusText = "画幅：${chosen.label}"
            }
            CameraOptionKind.ENGINE -> {
                val chosen = CaptureEngineMode.entries.getOrElse(index) { CaptureEngineMode.STANDARD }
                engineModeId = chosen.id
                if (chosen.managesExposure) {
                    shutterValue = "AUTO"
                    isoValue = "AUTO"
                }
                val previewPlan = CapturePlanResolver.resolve(
                    engineMode = chosen,
                    requestedTier = requestedTier,
                    hdrPreference = hdrPreference,
                    nightTier = nightDurationMode,
                    autoStandardPath = AutoStandardPath.SINGLE,
                    capabilities = liveCapabilities,
                    manualExposure = manualExposure
                )
                statusText = buildString {
                    append(chosen.label)
                    if (requestedTier != 0) {
                        append(if (previewPlan.effectiveTier == 0) " · 原生像素" else " · ${previewPlan.effectiveTier}MP")
                    }
                    if (chosen == CaptureEngineMode.NIGHT_ART) {
                        append(" · ${nightDurationMode.label}")
                    }
                    if (hdrPreference && !previewPlan.hdrEffective && previewPlan.hdrSuspendReason != null) {
                        append(" · HDR暂停")
                    }
                    if (aiRequested && !previewPlan.allowAgent) append(" · AI暂停")
                }
            }
            CameraOptionKind.EV -> evIndex = index.coerceIn(0, EV_OPTIONS.lastIndex)
            CameraOptionKind.SHUTTER, CameraOptionKind.ISO -> {
                if (kind == CameraOptionKind.SHUTTER) shutterValue = shutterOptions.getOrElse(index) { "AUTO" }
                else isoValue = isoOptions.getOrElse(index) { "AUTO" }
                if (shutterValue != "AUTO" || isoValue != "AUTO") {
                    evIndex = EV_DEFAULT_INDEX
                    statusText = "手动曝光 · ISO ${isoValue.takeUnless { it == "AUTO" } ?: 200} · " +
                        (shutterValue.takeUnless { it == "AUTO" } ?: "1/60")
                }
            }
            CameraOptionKind.GRID -> {
                val (key, label, _) = gridChoices.getOrElse(index) { gridChoices.first() }
                if (key.isEmpty()) {
                    activeGuides = emptySet()
                    SettingsManager.compositionModes = emptySet()
                    statusText = "构图线已全部关闭"
                } else {
                    val next = if (key in activeGuides) activeGuides - key else activeGuides + key
                    activeGuides = next
                    SettingsManager.compositionModes = next
                    statusText = if (next.isEmpty()) {
                        "构图线已关闭"
                    } else {
                        val names = gridChoices.filter { it.first in next }.map { it.second }
                        "构图线：${names.joinToString(" + ")}"
                    }
                }
            }
        }
    }

    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    val aiMotion = remember(rtl) { CameraAiMotion(rtl) }
    val aiWavePassed = !aiMotion.running || aiMotion.frame.ms >= AiMotionFrame.IMPACT + 240f
    val aiImmersiveActive = aiFocusMode && !portraitMode && aiWavePassed
    val activeAgentRun = agentRun
    val gallerySaveFailed = hasGallerySaveFailure(activeAgentRun)
    val aiProcessing = aiFocusMode && (aiCapturingForAgent || (activeAgentRun != null && (
        activeAgentRun.status == AgentStatus.IDLE ||
            activeAgentRun.status == AgentStatus.RUNNING ||
            activeAgentRun.status == AgentStatus.PUBLISHING
    )))
    val aiReviewing = aiFocusMode && !aiCapturingForAgent && activeAgentRun != null && (
        activeAgentRun.status == AgentStatus.AWAITING_CONFIRM ||
            activeAgentRun.status == AgentStatus.DONE ||
            activeAgentRun.status == AgentStatus.FAILED ||
            activeAgentRun.status == AgentStatus.CANCELLED
    )
    val aiStageBusy = aiProcessing || aiReviewing
    val shutterEnabled = !aiStageBusy
    val prewarmedPixelShader = com.example.mpfor200.ui.effects.rememberMosaicShader(aiFocusMode)

    // 智能构图完成放大后四周流光收缩到拍照按钮；按快门或重新构图后自动展开回屏幕四周
    val rimShrinkToShutter = aiImmersiveActive && !aiStageBusy && !capturing && guide.stage == GuideStage.READY

    // 确认阶段的顺序选项条状态（从左到右：回滚 -> 换文案 -> 存配方 -> 保存相册/就这么发 -> 重拍）
    val rollbackCandidates = remember(
        activeAgentRun?.id,
        activeAgentRun?.snapshotPaths,
        activeAgentRun?.steps,
        activeAgentRun?.outputPath,
        activeAgentRun?.selectedLookId,
        activeAgentRun?.upscaleTier
    ) { buildAiRollbackCandidates(activeAgentRun) }
    val canRollback = rollbackCandidates.size > 1
    val hasRecipe = activeAgentRun != null && agentOrchestrator.recipeSteps(activeAgentRun).isNotEmpty()
    val autoPublishPref = SettingsManager.autoPublish
    val reviewActions = remember(
        activeAgentRun?.id,
        activeAgentRun?.status,
        activeAgentRun?.caption,
        activeAgentRun?.postId,
        canRollback,
        hasRecipe,
        autoPublishPref
    ) { buildAiReviewActions(activeAgentRun, canRollback, hasRecipe, autoPublishDefault = autoPublishPref) }
    var selectedReviewAction by remember(activeAgentRun?.id, activeAgentRun?.status, gallerySaveFailed) {
        mutableStateOf(if (gallerySaveFailed && AiReviewAction.SAVE_ONLY in reviewActions) AiReviewAction.SAVE_ONLY
            else reviewActions.firstOrNull())
    }
    LaunchedEffect(reviewActions) {
        if (selectedReviewAction == null || selectedReviewAction !in reviewActions) {
            selectedReviewAction = reviewActions.firstOrNull()
        }
    }
    var selectedRollbackPos by remember(activeAgentRun?.id, rollbackCandidates.size) {
        mutableIntStateOf((rollbackCandidates.size - 1).coerceAtLeast(0))
    }
    var selectedStepParam by remember(activeAgentRun?.id, selectedRollbackPos) {
        mutableStateOf<AiStepParamOption?>(null)
    }
    var aiCaptionDraft by remember(activeAgentRun?.id, activeAgentRun?.caption) {
        mutableStateOf(activeAgentRun?.caption ?: "")
    }
    val isRollbackSelected = aiReviewing && selectedReviewAction == AiReviewAction.ROLLBACK && rollbackCandidates.isNotEmpty()
    val rollbackPreviewCandidate = if (isRollbackSelected) {
        rollbackCandidates.getOrNull(selectedRollbackPos.coerceIn(0, rollbackCandidates.lastIndex))
    } else null

    LaunchedEffect(aiImmersiveActive) {
        if (aiImmersiveActive) {
            activeOption = null
            paramsDrawerOpen = false
            zoomDialExpanded = false
            statusText = ""
            if (engineMode != CaptureEngineMode.STANDARD || !coachEnabled.value || portraitMode ||
                selectedStyleId != CameraLook.original.id || !tonePalette.isNeutral) {
                engineModeId = CaptureEngineMode.STANDARD.id
                portraitMode = false
                coachEnabled.value = true
                SettingsManager.aiCoachEnabled = true
                selectedStyleId = CameraLook.original.id
                paletteTone = 0
                paletteColor = 0
                autoCaptureAdvisor.reset()
                autoStandardPath = AutoStandardPath.SINGLE
                resetCoach()
            }
        }
    }

    androidx.activity.compose.BackHandler(
        activeOption != null || paramsDrawerOpen || zoomDialExpanded || aiFocusMode
    ) {
        if (aiFocusMode) {
            clearAiSession(exitFocusMode = true)
        } else {
            activeOption = null
            paramsDrawerOpen = false
            zoomDialExpanded = false
        }
    }

    fun handleAgentCancel() {
        val r = agentRun
        if (r != null) {
            agentJob?.cancel()
            r.status = AgentStatus.CANCELLED
        } else if (aiCapturingForAgent) {
            aiCaptureCancelled = true
            aiCapturingForAgent = false
        }
    }
    fun handleAgentCommit(
        publishToCommunity: Boolean,
        confirmedRetry: CameraSaveRetryConfirmation? = null
    ) {
        val r = agentRun ?: return
        val opts = agentOptions ?: return
        if (confirmedRetry != null && !confirmedRetry.authorizes(r, opts.deferCloudCommit, publishToCommunity)) return
        if (opts.deferCloudCommit) {
            if (r.status != AgentStatus.AWAITING_CONFIRM) return
            if (confirmedRetry != null) {
                if (agentJob?.isActive == true) {
                    Toast.makeText(ctx, "上一轮处理还未结束，请稍后重试", Toast.LENGTH_SHORT).show()
                    return
                }
            } else {
                CameraSaveRetryConfirmation.create(r, publishToCommunity)?.let {
                    pendingSaveRetry = it
                    return
                }
            }
        }
        agentJob?.cancel()
        val commitJob = pipelineScope.launch(start = CoroutineStart.LAZY) {
            val owner = currentCoroutineContext()[Job]
            try {
                if (opts.deferCloudCommit) {
                    agentOrchestrator.commit(
                        run = r,
                        options = opts,
                        publishToCommunity = publishToCommunity,
                        cacheDir = ctx.cacheDir,
                        saveToGallery = { bmp, exif -> saveBitmap(ctx, bmp, exif) },
                        saveJpegBytesToGallery = { bytes, prefix -> saveJpegBytesReturningUri(ctx, bytes, prefix)?.toString() }
                    )
                    // A cancelled transport/audit can return normally. The old session must not
                    // show a toast or refresh the new session's gallery state.
                    currentCoroutineContext().ensureActive()
                    if (!canDeliverCameraCommitFeedback(r, agentRun, owner, agentJob)) return@launch
                    if (publishToCommunity) {
                        photoRefreshTick++
                        if (r.status == AgentStatus.DONE) {
                            val msg = if (r.savedOnly) {
                                "即梦精修完成，已保存到相册（未发布）"
                            } else {
                                "即梦精修并已发布作品 #${r.postId ?: ""}"
                            }
                            Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        val feedback = cameraSaveFeedback(r)
                        if (feedback.saved) photoRefreshTick++
                        feedback.message?.let { Toast.makeText(ctx, it, Toast.LENGTH_LONG).show() }
                    }
                } else {
                    agentOrchestrator.publish(r, opts)
                }
            } finally {
                // Never clear a newer job registered by a retake or a replacement session.
                if (owner != null && agentJob === owner) agentJob = null
            }
        }
        agentJob = commitJob
        if (!commitJob.start() && agentJob === commitJob && !commitJob.isActive) agentJob = null
    }
    fun handleAgentPublish() {
        handleAgentCommit(publishToCommunity = true)
    }
    fun handleAgentRegenerateCaption() {
        val r = agentRun ?: return
        pipelineScope.launch {
            try {
                val resp = com.example.mpfor200.server.ApiClient.api.aiCaption(
                    body = com.example.mpfor200.server.AiCaptionRequest(
                        image_url = r.uploadedUrl,
                        location_name = "",
                        style = agentOptions?.style?.label ?: "",
                        count = 3
                    )
                )
                val candidates = resp.candidates.filter { it != r.caption }
                if (candidates.isNotEmpty()) {
                    r.caption = candidates.first()
                    aiCaptionDraft = r.caption
                } else if (resp.caption.isNotBlank()) {
                    r.caption = resp.caption
                    aiCaptionDraft = r.caption
                }
            } catch (e: Exception) {
                Toast.makeText(ctx, "换文案失败：${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }
    fun handleAgentRetry() {
        val src = agentSource
        val opts = agentOptions
        if (src != null && opts != null && !src.isRecycled) {
            aiCaptureCancelled = false
            launchAgent(src, opts, "AUTO", "AUTO", "0.0")
        }
    }
    fun handleAgentRollback() {
        val r = agentRun ?: return
        val lastOk = r.steps.indexOfLast {
            it.status == com.example.mpfor200.agent.StepStatus.OK
        }
        val target = lastOk - 1
        if (target < 2) {
            Toast.makeText(ctx, "没有可回滚的步骤", Toast.LENGTH_SHORT).show()
        } else {
            pipelineScope.launch {
                val ok = agentOrchestrator.rollbackToAsync(r, target)
                Toast.makeText(
                    ctx,
                    if (ok) "已回滚到上一步" else "没有可回滚的步骤",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }
    fun handleAgentResume() {
        val r = agentRun ?: return
        val checkpoint = agentOrchestrator.findCheckpoint(ctx.cacheDir, r.id)
        if (checkpoint == null) {
            Toast.makeText(ctx, "断点已失效，请重试", Toast.LENGTH_SHORT).show()
        } else {
            pipelineScope.launch {
                agentOrchestrator.resume(checkpoint, r, ctx.cacheDir)
            }
        }
    }
    fun handleAgentSaveRecipe() {
        val r = agentRun ?: return
        val steps = agentOrchestrator.recipeSteps(r)
        if (steps.isEmpty()) {
            Toast.makeText(ctx, "这次没有可复用的处理步骤", Toast.LENGTH_SHORT).show()
        } else {
            val name = "配方 ${com.example.mpfor200.agent.AgentRecipes.list(ctx).size + 1}"
            if (com.example.mpfor200.agent.AgentRecipes.save(ctx, name, steps)) {
                Toast.makeText(ctx, "已存为「$name」", Toast.LENGTH_SHORT).show()
            }
        }
    }
    fun handleAgentDismiss() {
        clearAiSession(exitFocusMode = false)
    }
    fun advanceToNextReviewAction() {
        val idx = reviewActions.indexOf(selectedReviewAction)
        if (idx >= 0 && idx + 1 < reviewActions.size) {
            selectedReviewAction = reviewActions[idx + 1]
        }
    }
    fun confirmCurrentReviewAction() {
        val r = agentRun ?: return
        when (selectedReviewAction ?: reviewActions.firstOrNull()) {
            AiReviewAction.ROLLBACK -> {
                val chosen = rollbackCandidates.getOrNull(selectedRollbackPos)
                val param = selectedStepParam
                when {
                    chosen == null -> advanceToNextReviewAction()
                    chosen.stepIndex == -1 -> {
                        pipelineScope.launch {
                            val ok = agentOrchestrator.rollbackToAsync(r, -1)
                            if (ok) {
                                Toast.makeText(ctx, "已回滚至原图", Toast.LENGTH_SHORT).show()
                                advanceToNextReviewAction()
                            } else {
                                Toast.makeText(ctx, "无法回滚至原图", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                    param != null -> {
                        val args = param.args
                        val actionDesc = "${chosen.label} → ${param.label}"
                        selectedStepParam = null
                        agentJob?.cancel()
                        agentJob = pipelineScope.launch {
                            val ok = agentOrchestrator.rerunFromStep(
                                run = r,
                                stepIndex = chosen.stepIndex,
                                overrideArgs = args,
                                cacheDir = ctx.cacheDir
                            )
                            Toast.makeText(
                                ctx,
                                if (ok) "已重跑「$actionDesc」，后续步骤已保留" else "步骤重跑失败",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                    else -> advanceToNextReviewAction()
                }
            }
            AiReviewAction.CAPTION -> {
                val trimmed = aiCaptionDraft.trim()
                if (trimmed.isNotEmpty() && trimmed != r.caption) {
                    r.caption = trimmed
                }
                advanceToNextReviewAction()
            }
            AiReviewAction.SAVE_RECIPE -> {
                handleAgentSaveRecipe()
                advanceToNextReviewAction()
            }
            AiReviewAction.SAVE_ONLY -> handleAgentCommit(publishToCommunity = false)
            AiReviewAction.PUBLISH -> handleAgentCommit(publishToCommunity = true)
            AiReviewAction.RETAKE, AiReviewAction.NEXT_SHOT, AiReviewAction.DISCARD -> handleAgentDismiss()
            AiReviewAction.RESUME -> handleAgentResume()
            AiReviewAction.RETRY -> handleAgentRetry()
            null -> Unit
        }
    }
    fun handleLeftSecondaryReviewAction() {
        if (aiProcessing) {
            handleAgentCancel()
            return
        }
        when (selectedReviewAction) {
            AiReviewAction.SAVE_RECIPE -> advanceToNextReviewAction()
            AiReviewAction.SAVE_ONLY -> {
                val pub = reviewActions.firstOrNull { it == AiReviewAction.PUBLISH }
                if (pub != null) selectedReviewAction = pub else handleAgentDismiss()
            }
            AiReviewAction.PUBLISH -> {
                val save = reviewActions.firstOrNull { it == AiReviewAction.SAVE_ONLY }
                if (save != null) selectedReviewAction = save else handleAgentDismiss()
            }
            AiReviewAction.RETAKE -> {
                val fallbackCommit = reviewActions.firstOrNull {
                    it == if (autoPublishPref) AiReviewAction.PUBLISH else AiReviewAction.SAVE_ONLY
                } ?: reviewActions.firstOrNull { it == AiReviewAction.SAVE_ONLY || it == AiReviewAction.PUBLISH }
                if (fallbackCommit != null) selectedReviewAction = fallbackCommit else handleAgentDismiss()
            }
            else -> handleAgentDismiss()
        }
    }

    val filterStudioOpen = activeOption == CameraOptionKind.FILTER
    val selectedStyleIndex = styleChoices.indexOf(selectedLook).coerceAtLeast(0)
    val latestStyleIndex by rememberUpdatedState(selectedStyleIndex)
    val latestStyleCount by rememberUpdatedState(styleChoices.size)
    val filterAnimScope = rememberCoroutineScope()
    // 顶部预览框定向滑动动画状态：拖动期同步写 rawDrag（零协程竞争），松手后单一 Job 接续滑入并必回正中 0f
    val previewSlideAnim = remember { androidx.compose.animation.core.Animatable(0f) }
    var previewAnimJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var previewRawDrag by remember { mutableFloatStateOf(0f) }
    var paletteLiveScrollFraction by remember { mutableFloatStateOf(0f) }
    var isPreviewDragging by remember { mutableStateOf(false) }
    val previewDragForPalette = if (isPreviewDragging) previewRawDrag else 0f
    val combinedPreviewFraction = when {
        isPreviewDragging -> previewRawDrag
        previewSlideAnim.isRunning -> previewSlideAnim.value
        else -> paletteLiveScrollFraction
    }
    val filterShutterHolder = remember { arrayOf<(() -> Unit)?>(null) }
    var sidePreviewSnapshot by remember { mutableStateOf<ImageBitmap?>(null) }
    val prevLook = styleChoices.getOrNull(selectedStyleIndex - 1)
    val nextLook = styleChoices.getOrNull(selectedStyleIndex + 1)
    val lookMatrixCache = remember { mutableStateMapOf<String, FloatArray?>() }

    LaunchedEffect(filterStudioOpen, previewView) {
        if (!filterStudioOpen) {
            sidePreviewSnapshot = null
            paletteLiveScrollFraction = 0f
            isPreviewDragging = false
            previewRawDrag = 0f
            previewAnimJob?.cancel()
            previewSlideAnim.snapTo(0f)
            return@LaunchedEffect
        }
        fun findTexture(node: android.view.View?): android.view.TextureView? {
            if (node == null) return null
            if (node is android.view.TextureView) return node
            if (node is android.view.ViewGroup) {
                for (i in 0 until node.childCount) findTexture(node.getChildAt(i))?.let { return it }
            }
            return null
        }
        while (true) {
            val tex = findTexture(previewView)
            if (tex != null && tex.isAvailable && tex.width > 0 && tex.height > 0) {
                runCatching { tex.getBitmap(216, 288)?.asImageBitmap() }.getOrNull()?.let {
                    sidePreviewSnapshot = it
                }
            }
            kotlinx.coroutines.delay(180L)
        }
    }

    // 预热当前及前后各 2 格滤镜的色彩矩阵，切换时侧边预览零闪烁
    val matrixCacheSalt = "${previewStrength}_${activeTonePalette.tone}_${activeTonePalette.color}"
    LaunchedEffect(filterStudioOpen, selectedStyleIndex, matrixCacheSalt) {
        if (!filterStudioOpen) {
            lookMatrixCache.clear()
            return@LaunchedEffect
        }
        val window = ((selectedStyleIndex - 2).coerceAtLeast(0)..(selectedStyleIndex + 2).coerceAtMost(styleChoices.lastIndex))
            .map { styleChoices[it] }
        val computed = withContext(Dispatchers.Default) {
            window.mapNotNull { look ->
                val key = "${look.id}_$matrixCacheSalt"
                if (lookMatrixCache.containsKey(key)) return@mapNotNull null
                val mat = if (look == CameraLook.original && activeTonePalette.isNeutral) null
                else CameraTone.buildPreview(look, previewStrength, activeTonePalette).matrix.array.copyOf()
                key to mat
            }
        }
        for ((k, v) in computed) lookMatrixCache[k] = v
    }
    val prevLookMatrix = prevLook?.let { lookMatrixCache["${it.id}_$matrixCacheSalt"] }
    val nextLookMatrix = nextLook?.let { lookMatrixCache["${it.id}_$matrixCacheSalt"] }

    fun animatePreviewSwitchTo(targetIndex: Int, fromDragOffset: Float? = null) {
        val curIdx = latestStyleIndex
        val count = latestStyleCount
        val clamped = targetIndex.coerceIn(0, (count - 1).coerceAtLeast(0))
        previewAnimJob?.cancel()
        if (clamped == curIdx) {
            previewAnimJob = filterAnimScope.launch {
                if (fromDragOffset != null) previewSlideAnim.snapTo(fromDragOffset)
                previewSlideAnim.animateTo(0f, spring(dampingRatio = 0.86f, stiffness = 460f))
            }
            return
        }
        val dir = if (clamped > curIdx) 1f else -1f
        val startOffset = fromDragOffset?.let { it + dir } ?: (dir * 0.78f)
        onSelectOptionItem(CameraOptionKind.FILTER, clamped)
        previewAnimJob = filterAnimScope.launch {
            previewSlideAnim.snapTo(startOffset.coerceIn(-1f, 1f))
            previewSlideAnim.animateTo(0f, spring(dampingRatio = 0.86f, stiffness = 430f))
        }
    }

    fun onFilterCarouselDrag(deltaPx: Float, spanPx: Float) {
        if (!isPreviewDragging) {
            previewAnimJob?.cancel()
            previewRawDrag = 0f
            isPreviewDragging = true
        }
        val curIdx = latestStyleIndex
        val lastIdx = (latestStyleCount - 1).coerceAtLeast(0)
        val raw = previewRawDrag + deltaPx / (spanPx * 0.52f).coerceAtLeast(1f)
        val damped = when {
            raw > 0f && curIdx == 0 -> raw * 0.24f
            raw < 0f && curIdx >= lastIdx -> raw * 0.24f
            else -> raw
        }
        previewRawDrag = damped.coerceIn(-0.95f, 0.95f)
    }

    fun onFilterCarouselDragEnd() {
        val current = previewRawDrag
        previewRawDrag = 0f
        isPreviewDragging = false
        val curIdx = latestStyleIndex
        val lastIdx = (latestStyleCount - 1).coerceAtLeast(0)
        val threshold = 0.20f
        if (current > threshold && curIdx > 0) {
            AppHaptics.detent(view)
            animatePreviewSwitchTo(curIdx - 1, fromDragOffset = current)
        } else if (current < -threshold && curIdx < lastIdx) {
            AppHaptics.detent(view)
            animatePreviewSwitchTo(curIdx + 1, fromDragOffset = current)
        } else {
            animatePreviewSwitchTo(curIdx, fromDragOffset = current)
        }
    }

    val retryPrompt = pendingSaveRetry
    if (retryPrompt != null && retryPrompt.matches(agentRun) && agentOptions?.deferCloudCommit == true) {
        AlertDialog(
            onDismissRequest = { if (pendingSaveRetry === retryPrompt) pendingSaveRetry = null },
            containerColor = AppColor.backgroundElevated,
            title = { Text("确认重新精修", color = AppColor.textPrimary) },
            text = { Text(retryPrompt.message, color = AppColor.textSecondary) },
            confirmButton = {
                TextButton(onClick = {
                    if (pendingSaveRetry === retryPrompt) {
                        pendingSaveRetry = null
                        handleAgentCommit(retryPrompt.publishToCommunity, retryPrompt)
                    }
                }) {
                    Text(if (retryPrompt.publishToCommunity) "继续精修并发布" else "继续精修并保存")
                }
            },
            dismissButton = {
                TextButton(onClick = { if (pendingSaveRetry === retryPrompt) pendingSaveRetry = null }) {
                    Text("取消")
                }
            }
        )
    }

    val aiEffect = cameraAiEffect(
        motion = aiMotion,
        enabled = foreground && showAiLight(
            armed = (aiLightArmed || aiFocusMode) && aiEnabled && !portraitMode,
            status = agentRun?.status
        ),
        shrinkToShutter = rimShrinkToShutter
    )
    Box(
        Modifier.fillMaxSize().then(aiEffect).background(Bg)
            .onGloballyPositioned {
                albumRootMounted = it.isAttached && it.size.width > 0 && it.size.height > 0
            }
    ) {
        // 环境柔光背景铺满整屏（含状态栏与底部悬浮导航下方），消除顶部/底部色块硬分界
        CameraLight(cameraGlass)
        Box(
            Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .safeDrawingPadding()
        ) {
        Column(
            Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // ==================== 1. 顶部栏（常规模式：闪光|参数|AI；沉浸 AI 模式：预览框外顶部文字；滤镜页：向上收起隐藏） ====================
            AnimatedVisibility(
                visible = !filterStudioOpen,
                modifier = Modifier.zIndex(if (aiMotion.running) 10f else 0f),
                enter = fadeIn(tween(180)) + expandVertically(tween(220), clip = false) + slideInVertically(tween(220)) { -it },
                exit = fadeOut(tween(140)) + shrinkVertically(tween(200), clip = false) + slideOutVertically(tween(200)) { -it }
            ) {
            if (aiImmersiveActive) {
                val topPalette = AppColor
                val topAccent = when {
                    aiProcessing -> topPalette.accent
                    gallerySaveFailed || activeAgentRun?.status == AgentStatus.FAILED -> topPalette.danger
                    activeAgentRun?.status == AgentStatus.DONE || activeAgentRun?.status == AgentStatus.AWAITING_CONFIRM -> topPalette.success
                    guide.stage == GuideStage.READY || guide.stage == GuideStage.ALIGNED -> topPalette.success
                    else -> topPalette.accent
                }
                val topLineText = when {
                    !aiStageBusy -> formatAiFramingStatus(guide, effectiveZoom)
                    aiProcessing -> formatAiSingleLineStatus(activeAgentRun, aiCapturingForAgent)
                    gallerySaveFailed -> CAMERA_SAVE_FAILURE_HINT
                    else -> when (selectedReviewAction) {
                        AiReviewAction.CAPTION -> if (aiCaptionDraft.isNotBlank()) "文案 · 「$aiCaptionDraft」" else "可自定义输入或点 ✦ AI 生成文案"
                        AiReviewAction.SAVE_RECIPE -> "可保存 ${activeAgentRun?.let { agentOrchestrator.recipeSteps(it).size } ?: 0} 步处理配方 · 按 ✓ 存入"
                        AiReviewAction.SAVE_ONLY -> {
                            val lookName = activeAgentRun?.selectedLookLabel?.takeIf { it.isNotBlank() } ?: "智能精修"
                            "仅保存不发布 · 确认后原图+「$lookName」交即梦处理"
                        }
                        AiReviewAction.PUBLISH -> {
                            val lookName = activeAgentRun?.selectedLookLabel?.takeIf { it.isNotBlank() } ?: "智能精修"
                            "确认发布 · 原图+「$lookName」交即梦精修并发布"
                        }
                        AiReviewAction.RETAKE -> "放弃当前成片并重新构图拍摄"
                        else -> formatAiSingleLineStatus(activeAgentRun, false)
                    }
                }
                AiTopStatusBar(
                    text = topLineText,
                    busy = aiProcessing || (!aiStageBusy && (guide.stage == GuideStage.REVIEWING || guide.stage == GuideStage.ZOOMING)),
                    accent = topAccent,
                    rollbackExpanded = isRollbackSelected,
                    rollbackCandidates = rollbackCandidates,
                    selectedRollbackPos = selectedRollbackPos,
                    onSelectRollbackPos = {
                        selectedRollbackPos = it
                        selectedStepParam = null
                    },
                    selectedStepParamKey = selectedStepParam?.key,
                    onSelectStepParam = { opt ->
                        selectedStepParam = if (selectedStepParam?.key == opt.key) null else opt
                    }
                )
            } else {
                CameraTopBarV2(
                    backdrop = cameraGlass,
                    aiMotion = aiMotion,
                    flashMode = flashMode,
                    aiEnabled = aiEnabled,
                    portraitMode = portraitMode,
                    aiImmersive = false,
                    hdrPreference = hdrPreference,
                    hdrEffective = livePlan.hdrEffective,
                    resolutionTier = currentTier,
                    filterLabel = when {
                        !unifiedMode.allowsFilter -> null
                        selectedLook != CameraLook.original -> selectedLook.label
                        !activeTonePalette.isNeutral -> "调色"
                        else -> null
                    },
                    aspectSpec = aspectSpec,
                    engineMode = engineMode,
                    evText = evText,
                    isoValue = isoValue,
                    shutterValue = shutterValue,
                    gridEnabled = gridEnabled,
                    gridShortLabel = currentGridShort,
                    activeOption = activeOption,
                    onCycleFlash = {
                        if (!flashPulseAllowed && flashMode == CameraFlashMode.OFF) selectFlashMode(CameraFlashMode.TORCH)
                        else if (manualExposure && flashMode == CameraFlashMode.OFF) selectFlashMode(CameraFlashMode.ON)
                        else selectFlashMode(flashMode.next())
                    },
                    onToggleHdr = ::toggleHdr,
                    onToggleAi = {
                        val wasFocus = aiFocusMode
                        toggleAgent()
                        if (!wasFocus && aiFocusMode) {
                            activeOption = null
                            paramsDrawerOpen = false
                            zoomDialExpanded = false
                            aiMotion.start()
                        }
                    },
                    onOpenOption = ::openOptionSheet
                )
            }
            }

            // 滤镜页顶部标题区：将滤镜名、描述与实时调色坐标移至预览框上方，填满顶部留白且不遮挡取景画面
            AnimatedVisibility(
                visible = filterStudioOpen,
                enter = fadeIn(tween(180)) + expandVertically(tween(220)),
                exit = fadeOut(tween(140)) + shrinkVertically(tween(180))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Text(
                            text = selectedLook.label,
                            color = Color.White,
                            fontSize = 17.sp,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                            maxLines = 1
                        )
                        if (selectedLook != CameraLook.original) {
                            Text(
                                text = if (cloudFiltersAvailable) "即梦" else "本地",
                                color = Color.White.copy(alpha = 0.78f),
                                fontSize = 10.5.sp,
                                fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.12f))
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                        if (!tonePalette.isNeutral) {
                            Text(
                                text = tonePalette.summaryLabel(),
                                color = Color(0xFFF47B20),
                                fontSize = 11.5.sp,
                                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = selectedLook.desc,
                        color = Color.White.copy(alpha = 0.56f),
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                    )
                }
            }

            // ==================== 2. 较大圆角取景预览框 + 底部悬浮变焦（滤镜页切换为三联侧边滑动预览） ====================
            val previewVertPad by animateDpAsState(
                targetValue = if (filterStudioOpen) 6.dp else 4.dp,
                animationSpec = tween(220),
                label = "previewVertPad"
            )
            val previewHorizPad by animateDpAsState(
                targetValue = if (filterStudioOpen) 0.dp else 8.dp,
                animationSpec = tween(220),
                label = "previewHorizPad"
            )
            BoxWithConstraints(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = previewHorizPad, vertical = previewVertPad)
                    .pointerInput(filterStudioOpen) {
                        if (!filterStudioOpen) return@pointerInput
                        try {
                            detectHorizontalDragGestures(
                                onHorizontalDrag = { change, dragAmount ->
                                    change.consume()
                                    onFilterCarouselDrag(dragAmount, size.width.toFloat().coerceAtLeast(1f))
                                },
                                onDragEnd = { onFilterCarouselDragEnd() },
                                onDragCancel = { onFilterCarouselDragEnd() }
                            )
                        } finally {
                            if (isPreviewDragging) onFilterCarouselDragEnd()
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                val previewDensity = LocalDensity.current
                val fullCenterW = minOf(maxWidth, maxHeight * 3f / 4f)
                val studioCenterW = minOf(maxWidth * 0.76f, maxHeight * 3f / 4f)
                val animatedCenterW by animateDpAsState(
                    targetValue = if (filterStudioOpen) studioCenterW else fullCenterW,
                    animationSpec = spring(dampingRatio = 0.84f, stiffness = 420f),
                    label = "previewCenterWidth"
                )
                val animatedCenterH = animatedCenterW * 4f / 3f
                val sideW = studioCenterW * 0.86f
                val sideH = sideW * 4f / 3f
                val previewGap = 12.dp
                val previewStepPx = with(previewDensity) { (studioCenterW + previewGap).toPx() }
                val sideOffsetPx = with(previewDensity) { (studioCenterW / 2f + sideW / 2f + previewGap).toPx() }
                val previewDragPx = if (filterStudioOpen) combinedPreviewFraction * previewStepPx else 0f

                if (filterStudioOpen && prevLook != null) {
                    SideFilterPreviewCard(
                        look = prevLook,
                        snapshot = sidePreviewSnapshot,
                        matrixArray = prevLookMatrix,
                        alignRightEdge = true,
                        onClick = {
                            AppHaptics.detent(view)
                            animatePreviewSwitchTo(selectedStyleIndex - 1)
                        },
                        modifier = Modifier
                            .width(sideW)
                            .height(sideH)
                            .graphicsLayer {
                                translationX = -sideOffsetPx + previewDragPx * 0.96f
                                val boost = combinedPreviewFraction.coerceIn(0f, 1f)
                                alpha = 0.72f + boost * 0.28f
                                val sc = 0.92f + boost * 0.14f
                                scaleX = sc
                                scaleY = sc
                            }
                    )
                }

                if (filterStudioOpen && nextLook != null) {
                    SideFilterPreviewCard(
                        look = nextLook,
                        snapshot = sidePreviewSnapshot,
                        matrixArray = nextLookMatrix,
                        alignRightEdge = false,
                        onClick = {
                            AppHaptics.detent(view)
                            animatePreviewSwitchTo(selectedStyleIndex + 1)
                        },
                        modifier = Modifier
                            .width(sideW)
                            .height(sideH)
                            .graphicsLayer {
                                translationX = sideOffsetPx + previewDragPx * 0.96f
                                val boost = (-combinedPreviewFraction).coerceIn(0f, 1f)
                                alpha = 0.72f + boost * 0.28f
                                val sc = 0.92f + boost * 0.14f
                                scaleX = sc
                                scaleY = sc
                            }
                    )
                }

                Box(
                    Modifier
                        .width(animatedCenterW)
                        .height(animatedCenterH)
                        .graphicsLayer {
                            translationX = previewDragPx
                            if (filterStudioOpen) {
                                val dist = kotlin.math.abs(combinedPreviewFraction).coerceIn(0f, 1f)
                                val sc = 1f - dist * 0.10f
                                scaleX = sc
                                scaleY = sc
                                alpha = 1f - dist * 0.16f
                            }
                        }
                        .onGloballyPositioned { coords ->
                            viewfinderBounds = coords.boundsInRoot()
                        }
                        .testTag("cameraPreview")
                        .clip(RoundedCornerShape(if (filterStudioOpen) 22.dp else 24.dp))
                        .background(Color.Black)
                        .border(
                            width = if (filterStudioOpen) 1.dp else 0.8.dp,
                            color = if (filterStudioOpen) Color.White.copy(alpha = 0.30f) else AppColor.stroke.copy(alpha = 0.65f),
                            shape = RoundedCornerShape(if (filterStudioOpen) 22.dp else 24.dp)
                        )
                        .pointerInput(camera, previewView, activeOption, paramsDrawerOpen, zoomDialExpanded, capturing, aiStageBusy, aspectSpecId, lensId, portraitMode, boundForPortrait, portraitCropZoom) {
                            detectTapGestures(
                                onTap = { offset ->
                                    if (aiStageBusy) return@detectTapGestures
                                    if (activeOption == CameraOptionKind.FILTER) {
                                        if (!capturing) triggerManualFocus(offset, lock = false)
                                    } else if (activeOption != null || paramsDrawerOpen || zoomDialExpanded) {
                                        // 有抽屉/选项框/变焦盘展开时，首次点击先收起不误触对焦
                                        activeOption = null
                                        paramsDrawerOpen = false
                                        zoomDialExpanded = false
                                    } else if (!capturing) {
                                        triggerManualFocus(offset, lock = false)
                                    }
                                },
                                onLongPress = { offset ->
                                    if (aiStageBusy) return@detectTapGestures
                                    if (!capturing) {
                                        activeOption = null
                                        paramsDrawerOpen = false
                                        zoomDialExpanded = false
                                        triggerManualFocus(offset, lock = true)
                                    }
                                }
                            )
                        }
                ) {
                    AndroidView(
                        factory = {
                            PreviewView(it).apply {
                                scaleType = PreviewView.ScaleType.FILL_CENTER
                                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                            }
                        },
                        update = {
                            previewView = it
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = if (portraitMode) portraitCropZoom else animatedDigitalZoom * extraDigitalZoom
                                scaleY = scaleX
                            }
                            .background(Color.Black)
                    )
                    if (portraitMode && boundForPortrait && camera != null && foreground && !capturing) {
                        PortraitPreview(previewView, sessionGeneration, portraitCropZoom, portraitAperture,
                            portraitFocus, focusToken, ::focusDetectedPortrait, visionFeed)
                    }
                    val guideBounds = Modifier.align(Alignment.Center).aspectRatio(aspectSpec.previewAspect())
                    if (activeGuides.isNotEmpty()) {
                        Box(guideBounds) { CompositionGuides(activeModes = activeGuides) }
                    }
                    // 暗房负片显影动效 + FAST 瞬时快门帘 + HQ/夜景多帧 HUD（位于画幅遮罩之下，1:1 像素对齐零跳变）
                    ViewfinderCaptureFxOverlay(controller = captureFx)
                    // 实时画幅裁切遮罩（XPAN 65:24 / 1:1 / 16:9 / 3:2）
                    AspectRatioMaskOverlay(aspectSpec = aspectSpec)
                    // 夜景 ART / 瞬时 HDR 拍前预告、Apple 风格双十字稳手瞄准器、环形倒计时与非阻塞后台融合进度胶囊
                    if (!aiImmersiveActive) {
                        NightAndHdrLiveOverlay(
                            engineMode = engineMode,
                            stability = stabilitySnapshot,
                            nightDurationMode = nightDurationMode,
                            previewNightSeconds = if (rawJpegImageCapture != null) {
                                rawNightFrameCount(nightDurationMode, stabilitySnapshot.level) * 0.55f
                            } else {
                                previewNightPlan.estimatedCaptureSec
                            },
                            previewNightProfile = previewNightPlan.profile.label,
                            hwHdrExtensionActive = hwHdrExtensionActive,
                            hwNightExtensionActive = hwNightExtensionActive,
                            ultraHdrActive = ultraHdrImageCapture != null,
                            rawDualCaptureActive = rawJpegImageCapture != null,
                            liveCapture = liveBracketCapture,
                            backgroundFusion = bgFusionState,
                            onToggleNightDuration = {
                                if (!capturing) {
                                    val nextNight = if (nightDurationMode == NightDurationMode.LOCAL_3S) {
                                        NightDurationMode.CLOUD_10S
                                    } else {
                                        NightDurationMode.LOCAL_3S
                                    }
                                    nightTierId = nextNight.id
                                    SettingsManager.nightTierId = nextNight.id
                                    statusText = if (nextNight == NightDurationMode.CLOUD_10S) {
                                        "夜景 10s · 端云降噪后进行即梦夜景精修"
                                    } else {
                                        "夜景 3s · 全程本地采集融合显影"
                                    }
                                }
                            }
                        )
                    }
                    // 仅「拍照」模式显示自动触发路径微胶囊（偏暗稳景提示自动 HQ / 极暗提示快速夜景）
                    if (!filterStudioOpen && !aiImmersiveActive && unifiedMode == CameraUnifiedMode.PHOTO &&
                        autoStandardPath != AutoStandardPath.SINGLE &&
                        !capturing && !bgFusionState.active && focusUiState == null
                    ) {
                        Text(
                            text = autoStandardPath.label,
                            color = Color(0xFFFFD60A),
                            fontSize = 11.sp,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 12.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.56f))
                                .border(0.7.dp, Color(0xFFFFD60A).copy(alpha = 0.45f), CircleShape)
                                .padding(horizontal = 11.dp, vertical = 4.dp)
                        )
                    }
                    // 实况模式真实视频流预录徽章
                    if (!aiImmersiveActive && engineMode == CaptureEngineMode.LIVE && !capturing && !bgFusionState.active && focusUiState == null) {
                        val liveBadge = if (liveVideoBound) {
                            val res = liveVideoRecorder.activeResolution
                            val pLabel = if (maxOf(res.width, res.height) >= 1400) "1080P" else if (res.width > 0) "720P" else "VIDEO"
                            "实况预录 · $pLabel"
                        } else {
                            "实况 · 兼容缓冲"
                        }
                        Text(
                            text = liveBadge,
                            color = Color(0xFFFFD60A),
                            fontSize = 11.sp,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 12.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.56f))
                                .border(0.7.dp, Color(0xFFFFD60A).copy(alpha = 0.45f), CircleShape)
                                .padding(horizontal = 11.dp, vertical = 4.dp)
                        )
                    }
                    // 手动对焦框 / 长按 AE·AF 锁定指示与一键恢复自动对焦胶囊
                    if (!capturing && !aiStageBusy) {
                        FocusReticleOverlay(
                            focusState = focusUiState,
                            onResetAutoFocus = { resetToAutoFocus() }
                        )
                    }
                    // 变焦胶囊高 56dp，刻度盘高 148dp。辅助操作与整条横向拖动区域分离。
                    val controlsInset = when {
                        aiImmersiveActive -> 16.dp
                        portraitMode -> 114.dp
                        zoomDialExpanded -> 156.dp
                        else -> 64.dp
                    }
                    if (!filterStudioOpen && needsAnalysis && !capturing && !aiStageBusy) {
                        CoachOverlay(
                            guide = guide,
                            currentZoom = currentZoom,
                            aspect = aspectSpec.previewAspect(),
                            bottomInset = controlsInset,
                            showInlineStatus = !aiImmersiveActive
                        ) {
                            resetCoach(prioritizeCloud = true)
                            if (!aiImmersiveActive) statusText = "重新分析构图（优先云端）…"
                        }
                    }
                    // 超长焦画中画取景雷达（>= 10× 激活）
                    if (!aiImmersiveActive && !portraitMode && !isUltraWideActive) {
                        ZoomPipRadarOverlay(
                            effectiveZoom = effectiveZoom,
                            focalMm = focalMm,
                            maxHardwareZoom = safeMaxHardwareZoom,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(10.dp)
                        )
                    }
                    if (!aiImmersiveActive && !portraitMode && !isUltraWideActive && effectiveZoom < 9.8f && selectedZoom > safeMaxHardwareZoom) {
                        Text(
                            "数字裁切 ${formatZoom(digitalZoom * extraDigitalZoom)}",
                            Modifier.align(Alignment.TopEnd).padding(10.dp)
                                .background(Color.Black.copy(0.5f), CircleShape).padding(horizontal = 9.dp, vertical = 5.dp),
                            fontSize = 10.sp, color = Color.White
                        )
                    }
                    Box(
                        Modifier
                            .fillMaxSize()
                            .alpha(flashAlpha)
                            .background(Color.White)
                    )
                    val savingHint = when {
                        portraitSaving && !capturing -> "正在保存人像"
                        pendingStyleSaves > 0 -> "正在保存滤镜照片 · $pendingStyleSaves"
                        pendingFilters > 0 -> "即梦处理中 · $pendingFilters"
                        else -> ""
                    }
                    if (!aiImmersiveActive && !filterStudioOpen && (statusText.isNotEmpty() || savingHint.isNotEmpty())) {
                        Text(
                            statusText.ifEmpty { savingHint },
                            Modifier
                                .align(Alignment.BottomCenter)
                                .alpha(if (savingHint.isNotEmpty()) 1f else statusAlpha)
                                .then(if (pendingStyleSaves > 0) Modifier.testTag("filterSaving") else Modifier)
                                .padding(
                                    start = 12.dp, end = 12.dp,
                                    bottom = controlsInset + if (coachEnabled.value) 82.dp else 0.dp
                                )
                                .background(Color.Black.copy(0.62f), RoundedCornerShape(18.dp))
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            color = Color.White
                        )
                    }

                    CameraVisionOverlay(
                        feed = visionFeed,
                        mode = unifiedMode,
                        visible = foreground && !acquiring && !burst30State.active && !aiFocusMode &&
                            !aiStageBusy && !documentScan.busy && !paramsDrawerOpen && activeOption == null && !zoomDialExpanded &&
                            camera != null && boundLensId == lensId && (!portraitMode || boundForPortrait),
                        aspect = aspectSpec,
                        cameraSession = sessionGeneration,
                        bottomInset = controlsInset,
                        showStatus = statusText.isEmpty() && savingHint.isEmpty(),
                        front = front,
                        enabled = visionTools
                    )

                    // 悬浮在取景框底部的变焦条 / 图 2 半圆弧滑动刻度盘
                    if (!aiImmersiveActive && !capturing && !paramsDrawerOpen && portraitMode) {
                        Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            PortraitFocalControl(portraitFocal, onSelect = { focal ->
                                if (portraitFocalName != focal.name) {
                                    activeOption = null
                                    portraitFocalName = focal.name
                                    resetToAutoFocus(showStatus = false)
                                    AppHaptics.detent(view)
                                }
                            })
                            PortraitApertureControl(portraitAperture, onChange = {
                                activeOption = null
                                apertureStrength = it
                            }, onChangeFinished = { AppHaptics.lightTap(view) }, modifier = Modifier.semantics {
                                stateDescription = when {
                                    boundLensId != lensId || !boundForPortrait -> "镜头切换中"
                                    front -> "前置 · 模拟光圈"
                                    else -> "主摄 · 模拟光圈"
                                }
                            })
                        }
                    } else if (!filterStudioOpen && !aiImmersiveActive && !capturing && !paramsDrawerOpen) {
                        CameraZoomControlV2(
                            effectiveZoom = effectiveZoom,
                            focalMm = focalMm,
                            hasUltraWide = hasUltraWide,
                            mainMm = zoomRange.mainMm,
                            wideMm = zoomRange.equivalentMm(zoomRange.cameraZoom(0.5f), zoomRange.lensId(0.5f)),
                            dialExpanded = zoomDialExpanded,
                            onDialExpandedChange = { open ->
                                zoomDialExpanded = open
                                if (open) {
                                    activeOption = null
                                    paramsDrawerOpen = false
                                }
                            },
                            onZoomChange = ::setUnifiedZoom,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .graphicsLayer {
                                    alpha = if (aiFocusMode && aiMotion.running) (1f - aiMotion.frame.folded).coerceIn(0f, 1f) else 1f
                                }
                                .semantics {
                                    stateDescription = when {
                                        boundLensId != lensId -> "镜头切换中"
                                        front -> "前置 ${formatCameraZoomLabel(effectiveZoom)}"
                                        effectiveZoom < 1f -> "超广角 ${formatCameraZoomLabel(effectiveZoom)}"
                                        else -> "主摄 ${formatCameraZoomLabel(effectiveZoom)}"
                                    }
                                }
                        )
                    }

                    // 滤镜页专属：预览框靠下方居中显示拍照快门按钮（滤镜名已移至预览框上方）
                    if (filterStudioOpen) {
                        FilterModeShutterButton(
                            capturing = capturing,
                            enabled = shutterEnabled,
                            onClick = { filterShutterHolder[0]?.invoke() },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 14.dp)
                        )
                    }

                    // 沉浸 AI 模式：拍摄后的彩色网格颗粒像素动效 + 成片/回滚实时预览（顶部状态已移至预览框外）
                    if (aiStageBusy) {
                        AiPixelGridPreviewOverlay(
                            preparing = aiCapturingForAgent,
                            run = activeAgentRun,
                            previewOverridePath = rollbackPreviewCandidate?.takeIf { !it.isCurrentLatest }?.imagePath,
                            previewOverrideLabel = rollbackPreviewCandidate?.takeIf { !it.isCurrentLatest }?.let { "回滚预览 · ${it.label}" },
                            prewarmedShader = prewarmedPixelShader,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }

            // ==================== 3. 功能快速切换条 + 4. 快门控制行 / 滤镜调色盘卡片 ====================
            Column(
                Modifier
                    .fillMaxWidth()
                    .testTag("cameraControls")
                    .padding(top = if (filterStudioOpen) 2.dp else 6.dp, bottom = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(if (filterStudioOpen) 0.dp else 4.dp)
            ) {
                CameraTonePaletteCard(
                    visible = filterStudioOpen,
                    looks = styleChoices,
                    selectedIndex = selectedStyleIndex,
                    palette = tonePalette,
                    strength = filterStrength,
                    strengthEnabled = !cloudFiltersAvailable && selectedLook != CameraLook.original,
                    previewDragFraction = previewDragForPalette,
                    onLiveScrollFraction = { paletteLiveScrollFraction = it },
                    onSelectLook = { idx -> onSelectOptionItem(CameraOptionKind.FILTER, idx) },
                    onPaletteChange = { next ->
                        paletteTone = next.tone
                        paletteColor = next.color
                    },
                    onStrengthChange = { filterStrength = it },
                    onReset = {
                        paletteTone = 0
                        paletteColor = 0
                        filterStrength = 1f
                    },
                    onClose = { activeOption = null },
                    modifier = Modifier.padding(bottom = 2.dp)
                )
                // 长按连拍进行中或后台落盘时显示的轻量进度胶囊（不占位，日常无多余按钮）
                if (burst30State.active) {
                    val b30 = burst30State
                    val bLabel = if (b30.savingPhase) {
                        "连拍保存中 ${b30.savedCount}/${b30.capturedCount}"
                    } else {
                        "高速连拍 ${b30.capturedCount}/${b30.targetCount}"
                    }
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color(0xFFD93838).copy(alpha = 0.88f))
                            .border(0.9.dp, Color(0xFFFFD60A).copy(alpha = 0.72f), CircleShape)
                            .padding(horizontal = 14.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(Color.White)
                        )
                        Text(
                            text = bLabel,
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                        )
                    }
                }
                if (aiImmersiveActive) {
                    val showRecomposePill = !aiStageBusy &&
                        guide.stage != GuideStage.SCANNING &&
                        guide.stage != GuideStage.PLACING &&
                        guide.stage != GuideStage.LOW_DETAIL
                    val activeStepShort = when {
                        aiCapturingForAgent -> "采集画面"
                        activeAgentRun?.status == AgentStatus.PUBLISHING -> activeAgentRun.steps
                            .lastOrNull { it.status == com.example.mpfor200.agent.StepStatus.RUNNING }?.title
                            ?: if (activeAgentRun.savedOnly) "即梦精修保存" else "即梦精修发布"
                        else -> activeAgentRun?.steps?.firstOrNull { it.status == com.example.mpfor200.agent.StepStatus.RUNNING }?.title
                            ?: "AI 处理中"
                    }
                    AiAboveShutterBar(
                        isFraming = !aiStageBusy,
                        showRecompose = showRecomposePill,
                        onRecompose = { resetCoach(prioritizeCloud = true) },
                        isProcessing = aiProcessing,
                        processingLabel = activeStepShort,
                        reviewActions = reviewActions,
                        selectedAction = selectedReviewAction,
                        onSelectAction = { selectedReviewAction = it }
                    )
                } else if (!filterStudioOpen) {
                    Box(
                        Modifier.graphicsLayer {
                            alpha = if (aiFocusMode && aiMotion.running) (1f - aiMotion.frame.folded).coerceIn(0f, 1f) else 1f
                        }
                    ) {
                        CameraModeCarouselV2(
                            backdrop = cameraGlass,
                            selectedMode = unifiedMode,
                            onModeChange = ::selectUnifiedMode,
                            onMore = {
                                if (!capturing && !burst30State.active && !aiFocusMode) {
                                    activeOption = null
                                    zoomDialExpanded = false
                                    paramsDrawerOpen = true
                                }
                            },
                            onDocument = {
                                if (!capturing && !burst30State.active && !aiFocusMode) {
                                    activeOption = null
                                    zoomDialExpanded = false
                                    paramsDrawerOpen = false
                                    documentScan.launch()
                                }
                            }
                        )
                    }
                }
                val canLongPressBurst = unifiedMode.supportsBurst && !aiFocusMode && pendingFastShots.intValue == 0 &&
                    !liveBracketCapture.active && !capturing
                CameraShutterRowV2(
                    backdrop = cameraGlass,
                    aiMotion = aiMotion,
                    latestPhotoUri = latestPhotoUri,
                    filterRevision = filterRevision,
                    capturing = capturing,
                    front = front,
                    canFlip = frontInfo != null && camera != null && boundLensId == lensId &&
                        boundForPortrait == portraitMode && !aiFocusMode && !acquiring &&
                        !burst30State.active && !documentScan.busy,
                    aiImmersive = aiImmersiveActive,
                    shutterEnabled = shutterEnabled,
                    hideForFilterStudio = filterStudioOpen,
                    onBindShutter = { filterShutterHolder[0] = it },
                    aiImmersiveRow = { triggerShutter ->
                        AiImmersiveBottomRow(
                            aiMotion = aiMotion,
                            isFraming = !aiStageBusy,
                            isProcessing = aiProcessing,
                            isReviewing = aiReviewing,
                            selectedAction = selectedReviewAction,
                            coachVoiceEnabled = coachVoice.value,
                            onToggleVoice = {
                                val nextVoice = !coachVoice.value
                                coachVoice.value = nextVoice
                                SettingsManager.aiCoachVoice = nextVoice
                                if (!nextVoice) voiceCoach.stop()
                            },
                            rollbackPos = selectedRollbackPos,
                            rollbackCount = rollbackCandidates.size,
                            onRollbackStepDelta = { delta ->
                                if (rollbackCandidates.isNotEmpty()) {
                                    selectedRollbackPos = (selectedRollbackPos + delta)
                                        .coerceIn(0, rollbackCandidates.lastIndex)
                                }
                            },
                            captionDraft = aiCaptionDraft,
                            onCaptionDraftChange = { aiCaptionDraft = it },
                            onRegenerateCaption = ::handleAgentRegenerateCaption,
                            onLeftSecondaryAction = ::handleLeftSecondaryReviewAction,
                            onPrimaryAction = {
                                if (aiReviewing) confirmCurrentReviewAction() else triggerShutter()
                            },
                            onExitAi = { clearAiSession(exitFocusMode = true) }
                        )
                    },
                    countdownProgress = if (liveBracketCapture.active) liveBracketCapture.progress else null,
                    canStopEarly = liveBracketCapture.active && liveBracketCapture.canStopEarly,
                    burstCount = if (burst30State.active && !burst30State.savingPhase) burst30State.capturedCount else null,
                    burstTarget = burst30State.targetCount,
                    longPressBurstEnabled = canLongPressBurst,
                    onLongPressBurstStart = {
                        if (!canLongPressBurst || burst30State.active) return@CameraShutterRowV2
                        if (camera == null || boundLensId != lensId) {
                            statusText = "镜头准备中，请稍候"
                            return@CameraShutterRowV2
                        }
                        activeOption = null
                        paramsDrawerOpen = false
                        zoomDialExpanded = false
                        AppHaptics.confirm(view)
                        burst30StopFlag.set(false)
                        // 同步立刻切入 active 状态，杜绝快速松手时协程尚未调度导致的竞态漏停或无响应
                        burst30State = Burst30UiState(
                            active = true,
                            capturedCount = 0,
                            savedCount = 0,
                            targetCount = Burst30Controller.DEFAULT_TARGET_COUNT,
                            savingPhase = false,
                            groupId = "pending"
                        )

                        val hardware = camera?.cameraInfo?.zoomState?.value?.zoomRatio ?: actualHardwareZoom
                        val snapZoom = animatedDigitalZoom
                        val snapSelectedZoom = zoomRange.displayZoom(hardware * snapZoom, lensId)
                        val snapAspect = aspectSpec
                        val snapKeepOrig = keepOriginal
                        val snapIso = isoValue
                        val snapShutter = shutterValue
                        val snapLensId = lensId
                        val rot = previewView?.display?.rotation ?: android.view.Surface.ROTATION_0
                        val activeBurstCapture = ultraHdrImageCapture ?: imageCapture
                        activeBurstCapture.targetRotation = rot
                        val appCtx = ctx.applicationContext

                        photoSaveScope.launch {
                            // 仅使用传感器全尺寸帧，YUV 不可用时走硬件 JPEG。
                            val useLiveYuv = burstYuvBound
                            val prevFlash = activeBurstCapture.flashMode
                            activeBurstCapture.flashMode = ImageCapture.FLASH_MODE_OFF
                            if (useLiveYuv) burstYuvGrabber.startSession()
                            Log.i("Burst30", "长按连拍启动: mode=${unifiedMode.id} useLiveYuv=$useLiveYuv")

                            try {
                                val metrics = Burst30Controller.runBurst(
                                    ctx = appCtx,
                                    lensId = snapLensId,
                                    targetCount = Burst30Controller.DEFAULT_TARGET_COUNT,
                                    keepOriginal = snapKeepOrig,
                                    stopFlag = burst30StopFlag,
                                    shouldAbortReason = {
                                        if (!foreground) "background" else null
                                    },
                                    captureNext = {
                                        if (useLiveYuv) {
                                            burstYuvGrabber.nextFrame(650L)
                                        } else {
                                            captureBurstJpegBytes(activeBurstCapture)
                                        }
                                    },
                                    saveFrame = { item ->
                                        val prefix = "IMG_BURST_${item.groupId}_${String.format(java.util.Locale.US, "%02d", item.seq)}"
                                        processBurstJpegItem(
                                            ctx = appCtx,
                                            item = item,
                                            digitalZoom = snapZoom,
                                            aspectSpec = snapAspect,
                                            keepOriginal = snapKeepOrig,
                                            iso = snapIso,
                                            shutter = snapShutter,
                                            namePrefix = prefix
                                        )
                                    },
                                    onFrameCaptured = {
                                        view.post { AppHaptics.lightTap(view) }
                                    },
                                    onState = { st -> burst30State = st }
                                )
                                photoRefreshTick++
                                val fps = if (metrics.allCapturedMs > 0L && metrics.capturedCount > 0) {
                                    String.format(java.util.Locale.US, "%.1f", metrics.capturedCount * 1000.0 / metrics.allCapturedMs)
                                } else "--"
                                statusText = if (metrics.savedCount > 0) {
                                    "连拍已保存 ${metrics.savedCount} 张（${fps} 张/秒）"
                                } else {
                                    "连拍已取消"
                                }
                            } catch (e: Exception) {
                                Log.e("Burst30", "长按连拍异常", e)
                                burst30State = Burst30UiState()
                                statusText = "连拍异常中断"
                            } finally {
                                if (useLiveYuv) burstYuvGrabber.stopSession()
                                activeBurstCapture.flashMode = prevFlash
                            }
                        }
                    },
                    onLongPressBurstStop = {
                        burst30StopFlag.set(true)
                        burstYuvGrabber.stopSession()
                    },
                    onThumbBoundsChanged = { thumbBounds = it },
                    onOpenGallery = { ctx.startActivity(Intent(ctx, GalleryActivity::class.java)) },
                    onFlip = {
                        activeOption = null
                        paramsDrawerOpen = false
                        zoomDialExpanded = false
                        resetCoach()
                        requestedZoom = 1f
                        frontRequested = !front
                        statusText = ""
                    },
                    onShutter = {
                        if (!shutterEnabled) return@CameraShutterRowV2
                        // 夜景采集中再按快门：允许用户提前结束，立即用已采集的有效帧融合出片
                        if (liveBracketCapture.active) {
                            if (liveBracketCapture.canStopEarly) {
                                earlyStopBracket.set(true)
                                AppHaptics.confirm(view)
                                statusText = "提前结束采集，正在用已采集帧融合…"
                            }
                            return@CameraShutterRowV2
                        }
                        if (capturing || burst30State.active) return@CameraShutterRowV2
                        if (pendingFastShots.intValue > 0 && engineMode != CaptureEngineMode.FAST) {
                            statusText = "正在完成上一组连拍"
                            return@CameraShutterRowV2
                        }
                        if (camera == null || boundLensId != lensId || boundForPortrait != portraitMode) {
                            val nowAnom = android.os.SystemClock.elapsedRealtime()
                            CaptureTelemetry.start(
                                jobId = "anom_$nowAnom",
                                lensId = lensId,
                                engineId = engineMode.id,
                                actualPath = "lens_not_ready",
                                hdrEffective = false,
                                requestedTier = requestedTier,
                                nowMs = nowAnom
                            ).apply {
                                markAnomaly(CaptureAnomaly.LENS_NOT_READY)
                                commit(nowAnom)
                            }
                            if (camera == null) bindingRevision++
                            statusText = "镜头准备中，请稍候"
                            return@CameraShutterRowV2
                        }
                        if (bgFusionState.active && engineMode != CaptureEngineMode.FAST) {
                            statusText = "正在完成上一张多帧融合"
                            return@CameraShutterRowV2
                        }
                        if (engineMode == CaptureEngineMode.FAST && !fastSlots.tryAcquire()) {
                            statusText = "正在保存抓拍，请稍候"
                            return@CameraShutterRowV2
                        }
                        activeOption = null
                        paramsDrawerOpen = false
                        zoomDialExpanded = false
                        AppHaptics.shutter(view)
                        clearAlbumDecoration()

                        if (portraitMode) {
                            if (!portraitSaveSlot.tryAcquire()) {
                                statusText = "正在保存上一张人像"
                                return@CameraShutterRowV2
                            }
                            val pv = previewView
                            val focusAt = portraitFocus?.inCrop(
                                pv?.takeIf { it.height > 0 }?.let { it.width.toFloat() / it.height } ?: .75f,
                                aspectSpec.previewAspect()
                            )?.let { point ->
                                // 自拍取景已镜像，成片按真实方向保存。
                                if (front) point.copy(x = 1f - point.x) else point
                            }
                            val focusJob = portraitFocusFuture
                            val options = PortraitShotOptions(portraitFocal, portraitAperture, portraitCropZoom, focusAt, aspectSpec, keepOriginal,
                                portraitCloud, if (portraitCloud) ApiClient.tokenProvider() else null)
                            imageCapture.targetRotation = pv?.display?.rotation ?: android.view.Surface.ROTATION_0
                            val shutterTime = System.currentTimeMillis()
                            capturing = true
                            portraitSaving = true
                            photoSaveScope.launch {
                                var file: File? = null
                                var acquiringPortrait = true
                                try {
                                    val output = withContext(Dispatchers.IO) { File.createTempFile("portrait_", ".jpg", ctx.cacheDir) }
                                    file = output
                                    if (focusJob != null && !focusJob.isDone) {
                                        kotlinx.coroutines.withTimeoutOrNull(420L) {
                                            while (!focusJob.isDone) delay(16L)
                                        }
                                    }
                                    captureFx.triggerFastCurtain()
                                    val acquired = captureOnce(ctx, imageCapture, output)
                                    acquiringPortrait = false
                                    capturing = false
                                    if (!acquired) {
                                        statusText = "人像拍摄失败"
                                        return@launch
                                    }
                                    statusText = "正在保存人像"
                                    val result = withContext(Dispatchers.IO) {
                                        savePortraitShot(ctx.applicationContext, output, options, shutterTime)
                                    }
                                    photoRefreshTick++
                                    statusText = result
                                } catch (e: Exception) {
                                    Log.w("Portrait", "人像拍摄未完成", e)
                                    statusText = "人像保存失败"
                                } finally {
                                    if (acquiringPortrait) capturing = false
                                    portraitSaving = false
                                    file?.delete()
                                    portraitSaveSlot.release()
                                }
                            }
                            return@CameraShutterRowV2
                        }

                        // 在按快门这一刻冻结视野、参数与统一拍摄计划，拍摄期间禁止旧帧或网络回包再推动镜头。
                        val shutterElapsedMs = android.os.SystemClock.elapsedRealtime()
                        val jobId = "shot_${System.currentTimeMillis()}"
                        val hardware = camera?.cameraInfo?.zoomState?.value?.zoomRatio ?: actualHardwareZoom
                        val snapZoom = guide.captureZoom(animatedDigitalZoom, hardware)
                        val snapSelectedZoom = zoomRange.displayZoom(hardware * snapZoom, lensId)
                        val snapPlan = CapturePlanResolver.resolve(
                            engineMode = engineMode,
                            requestedTier = requestedTier,
                            hdrPreference = hdrPreference,
                            nightTier = nightDurationMode,
                            autoStandardPath = if (isAutoPhotoMode && !aiFocusMode) autoStandardPath else AutoStandardPath.SINGLE,
                            capabilities = liveCapabilities,
                            manualExposure = manualExposure,
                            burst30Active = false,
                            subjectMoving = previewMotionTracker.localMotionScore > 0.18f,
                            allowAutoDecision = isAutoPhotoMode && !aiFocusMode
                        )
                        val snapTier = snapPlan.effectiveTier
                        val snapAspect = aspectSpec
                        val snapKeepOrig = keepOriginal
                        val snapEngine = snapPlan.engineMode
                        val snapNightTier = snapPlan.nightTier
                        val snapShutter = shutterValue
                        val snapIso = isoValue
                        val snapEv = EV_OPTIONS.getOrNull(evIndex) ?: "0.0"
                        // 10 秒夜景已经有专用即梦阶段，避免同一张照片同时提交两套云端提示词。
                        val snapStyle = CameraFilter.select(
                            unifiedMode,
                            selectedLook.id,
                            cloudFiltersAvailable,
                            filterStrength,
                            activeTonePalette
                        )
                        val snapLensId = lensId
                        val runAgent = (aiFocusMode || aiRequested) && snapPlan.allowAgent && !snapStyle.cloud
                        if (runAgent) {
                            aiLightArmed = true
                            if (aiFocusMode) {
                                aiCaptureCancelled = false
                                aiCapturingForAgent = true
                            }
                        }
                        val boundCapture = ultraHdrImageCapture ?: imageCapture
                        val rot = previewView?.display?.rotation ?: android.view.Surface.ROTATION_0
                        imageCapture.targetRotation = rot
                        ultraHdrImageCapture?.targetRotation = rot
                        rawJpegImageCapture?.targetRotation = rot
                        resetCoach()

                        // ===== 1. 最高优先级「两亿超清」(50MP / 200MP)：后端多帧超分 + 即梦 AI 画质通透精修，绝不被任何自动判断打断 =====
                        if (snapEngine == CaptureEngineMode.ULTRA_200MP || snapTier == 50 || snapTier == 200) {
                            val actualMp = if (snapTier == 50) 50 else 200
                            val tracker = CaptureTelemetry.start(
                                jobId = jobId,
                                lensId = snapLensId,
                                engineId = snapEngine.id,
                                actualPath = "ultra_${actualMp}mp_jimeng",
                                hdrEffective = false,
                                requestedTier = actualMp,
                                nowMs = shutterElapsedMs
                            )
                            flashAnimating = true
                            capturing = true
                            statusText = "两亿超清 ${actualMp}MP · 准备连拍…"
                            photoSaveScope.launch {
                                var collectingFrames = true
                                try {
                                    captureHires50(
                                        ctx = ctx,
                                        imageCapture = boundCapture,
                                        lensId = snapLensId,
                                        rotationProvider = { previewView?.display?.rotation ?: android.view.Surface.ROTATION_0 },
                                        onStatus = { statusText = it },
                                        onAeAwbLock = { burstLockAeAwb = it },
                                        onDisableAnr = { disableHalAnr = it },
                                        targetMp = actualMp,
                                        remainingZoom = snapZoom,
                                        aspect = snapAspect,
                                        style = snapStyle,
                                        keepOriginal = snapKeepOrig,
                                        telemetryTracker = tracker,
                                        onFramesCaptured = {
                                            collectingFrames = false
                                            capturing = false
                                        }
                                    )
                                    photoRefreshTick++
                                } finally {
                                    tracker.commit(android.os.SystemClock.elapsedRealtime())
                                    if (collectingFrames) capturing = false
                                }
                            }
                            return@CameraShutterRowV2
                        }

                        // ===== 2. 一瞬闪拍（原 FAST 单拍：保留 110ms 非阻塞黑帘、触感、画质、连点与 4 槽队列） =====
                        if (snapEngine == CaptureEngineMode.FAST) {
                            val tracker = CaptureTelemetry.start(
                                jobId = jobId,
                                lensId = snapLensId,
                                engineId = snapEngine.id,
                                actualPath = "fast_tap",
                                hdrEffective = false,
                                requestedTier = requestedTier,
                                nowMs = shutterElapsedMs
                            )
                            captureFx.triggerFastCurtain()
                            val appCtx = ctx.applicationContext
                            val job = if (burstYuvBound) null else FastShotJob(
                                File(appCtx.cacheDir, "fast_shot_${System.nanoTime()}.jpg"),
                                snapZoom, snapSelectedZoom, snapAspect, snapKeepOrig, snapIso, snapShutter
                            )
                            val tappedAt = System.currentTimeMillis()
                            pendingFastShots.intValue++
                            photoSaveScope.launch {
                                try {
                                    var frame: Burst30Controller.CapturedRawJpeg? = null
                                    val captured = try {
                                        if (job == null) {
                                            frame = burstYuvGrabber.captureTap()
                                            frame != null
                                        } else captureOnce(appCtx, imageCapture, job.file)
                                    } finally {
                                        pendingFastShots.intValue--
                                    }
                                    if (captured) {
                                        tracker.markFirstFrame(android.os.SystemClock.elapsedRealtime())
                                        val savedMsg = withContext(fastSaveDispatcher) {
                                            val raw = frame
                                            if (raw == null) processFastShotJob(appCtx, checkNotNull(job))
                                            else {
                                                val item = Burst30FrameItem(1, jobId, raw.bytes, raw.rotationDegrees, tappedAt)
                                                if (processBurstJpegItem(appCtx, item, snapZoom, snapAspect,
                                                        snapKeepOrig, snapIso, snapShutter, "IMG_FAST"))
                                                    "一瞬闪拍 ${formatCameraZoomLabel(snapSelectedZoom)} 已保存" else null
                                            }
                                        }
                                        val nowOpen = android.os.SystemClock.elapsedRealtime()
                                        if (savedMsg != null) {
                                            tracker.markOpenable(nowOpen)
                                            tracker.markFinalPublish(nowOpen)
                                            statusText = snapPlan.tierNote?.let { "$savedMsg · $it" } ?: savedMsg
                                        } else {
                                            tracker.markAnomaly(CaptureAnomaly.DISK_ERROR)
                                            statusText = "一瞬闪拍保存失败"
                                        }
                                    } else {
                                        tracker.markAnomaly(CaptureAnomaly.CAMERA_ERROR)
                                        statusText = "一瞬闪拍失败"
                                    }
                                    photoRefreshTick++
                                } catch (error: Exception) {
                                    Log.e("CameraFast", "一瞬闪拍拍摄失败", error)
                                    tracker.markAnomaly(CaptureAnomaly.CAMERA_ERROR)
                                    statusText = "一瞬闪拍失败"
                                } finally {
                                    tracker.commit(android.os.SystemClock.elapsedRealtime())
                                    fastSlots.release()
                                    job?.file?.delete()
                                }
                            }
                            return@CameraShutterRowV2
                        }

                        // ===== 2b. 三层自适应瞬时 HDR（Tier 1 硬件 12.6MP Ultra HDR JPEG_R → Tier 2 满血 16-bit RAW + 软件 GainMap → Tier 3 硬件扩展/线性 HDR）=====
                        if (snapEngine == CaptureEngineMode.HDR) {
                            val activeUltraHdrCap = ultraHdrImageCapture
                            val usingHwExt = hwHdrExtensionActive
                            val activeRawCap = rawJpegImageCapture
                            capturing = true
                            captureFx.triggerFastCurtain()

                            // Tier 1：硬件原生 Ultra HDR（JPEG_R，4096×3072 满血 + 10-bit OLED 高光增益图，0.3s 极速直出！）
                            if (activeUltraHdrCap != null) {
                                val tShot = android.os.SystemClock.elapsedRealtime()
                                val tempFile = File(ctx.cacheDir, "uhdr_shot_${System.currentTimeMillis()}.jpg")
                                val outputOptions = ImageCapture.OutputFileOptions.Builder(tempFile).build()
                                activeUltraHdrCap.takePicture(
                                    outputOptions,
                                    ContextCompat.getMainExecutor(ctx),
                                    object : ImageCapture.OnImageSavedCallback {
                                        override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                                            pipelineScope.launch {
                                                var processed: Bitmap? = null
                                                val msg = withContext(Dispatchers.IO) {
                                                    try {
                                                        val directPass = snapZoom <= 1.001f &&
                                                            (snapAspect == AspectRatioSpec.RATIO_4_3 || snapAspect == AspectRatioSpec.FULL) &&
                                                            snapStyle.isOriginal
                                                        if (directPass) {
                                                            // 零损直出：直接保留 4096×3072 原始字节、硬件 3A EXIF 与 hdrgm 增益图！
                                                            val uri = UltraHdrPipeline.saveUltraHdrFileDirect(ctx, tempFile, "IMG_HDR")
                                                            val elapsed = android.os.SystemClock.elapsedRealtime() - tShot
                                                            Log.i(
                                                                "UltraHdr",
                                                                "Tier1 12.6MP Ultra HDR 零损直出完成: bytes=${tempFile.length()} cost=${elapsed}ms uri=$uri"
                                                            )
                                                            if (runAgent && uri != null) {
                                                                val dec = ImageIo.decodeSampled(tempFile.absolutePath, maxEdge = 2560)
                                                                if (dec != null) {
                                                                    val ori = fixOrientation(dec, tempFile.absolutePath)
                                                                    if (ori !== dec) dec.recycle()
                                                                    processed = ori
                                                                }
                                                            }
                                                            return@withContext if (uri != null) "Ultra HDR 已保存" else "Ultra HDR 保存失败"
                                                        }

                                                        // 有画幅裁切 / 数字变焦 / 滤镜：同步变换 Gainmap 并无损重封装为 Ultra HDR JPEG！
                                                        val decoded = android.graphics.BitmapFactory.decodeFile(tempFile.absolutePath)
                                                            ?: return@withContext "Ultra HDR 解码失败"
                                                        val origGainmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                                                            decoded.gainmap
                                                        } else null
                                                        val ori = fixOrientation(decoded, tempFile.absolutePath)
                                                        if (ori !== decoded) decoded.recycle()
                                                        val zoomed = cropBitmap(ori, snapZoom)
                                                        if (zoomed !== ori) ori.recycle()
                                                        val shotExif = readShootingExif(tempFile.absolutePath)
                                                        val cropped = snapAspect.cropBitmap(zoomed)
                                                        if (snapKeepOrig && cropped !== zoomed) {
                                                            UltraHdrPipeline.saveUltraHdrFileDirect(ctx, tempFile, "IMG_HDR_ORIG")
                                                        }
                                                        if (cropped !== zoomed) zoomed.recycle()
                                                        val styled = applyShotStyle(cropped, snapStyle)
                                                        if (styled !== cropped) cropped.recycle()

                                                        var keptGainmap = false
                                                        if (origGainmap != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                                                            val alignedGm = UltraHdrPipeline.transformGainmapToMatch(
                                                                source = origGainmap,
                                                                exifPath = tempFile.absolutePath,
                                                                digitalZoom = snapZoom,
                                                                aspectSpec = snapAspect
                                                            )
                                                            if (alignedGm != null) {
                                                                styled.gainmap = alignedGm
                                                                keptGainmap = true
                                                            }
                                                        }
                                                        processed = styled
                                                        val uri = if (keptGainmap) {
                                                            UltraHdrPipeline.saveBitmapPreservingGainmap(ctx, styled, "IMG_HDR")
                                                        } else {
                                                            saveBitmap(ctx, styled, shotExif)
                                                        }.also { snapStyle.onSaved(ctx, it) }
                                                        val elapsed = android.os.SystemClock.elapsedRealtime() - tShot
                                                        Log.i(
                                                            "UltraHdr",
                                                            "Tier1 Ultra HDR 裁切/滤镜保存完成: ${styled.width}x${styled.height} gainmap=$keptGainmap cost=${elapsed}ms"
                                                        )
                                                        if (uri != null) {
                                                            if (keptGainmap) "Ultra HDR 已保存" else "HDR 已保存"
                                                        } else "HDR 保存失败"
                                                    } catch (e: Exception) {
                                                        Log.e("UltraHdr", "Ultra HDR 处理异常", e)
                                                        "Ultra HDR 处理失败"
                                                    } finally {
                                                        runCatching { if (tempFile.exists()) tempFile.delete() }
                                                    }
                                                }
                                                capturing = false
                                                statusText = msg
                                                photoRefreshTick++
                                                val base = processed
                                                if (runAgent && base != null && !base.isRecycled) {
                                                    val options = AgentOptions(
                                                        style = PhotoStyle.ORIGINAL,
                                                        upscale = SettingsManager.resolutionUpscale,
                                                        caption = SettingsManager.autoCaption,
                                                        upload = true,
                                                        autoPublish = SettingsManager.autoPublish,
                                                        maxEdge = 2560,
                                                        watermark = SettingsManager.watermarkEnabled,
                                                        watermarkText = UserManager.username,
                                                        userIntent = "把这张 Ultra HDR 照片处理到最好并配文案"
                                                    )
                                                    launchAgent(base, options, snapShutter, snapIso, snapEv)
                                                }
                                            }
                                        }

                                        override fun onError(exception: ImageCaptureException) {
                                            runCatching { if (tempFile.exists()) tempFile.delete() }
                                            Log.e("UltraHdr", "Ultra HDR 拍摄失败，本次会话改用兼容模式", exception)
                                            suspendStream(snapLensId, "ultra_hdr_capture")
                                            capturing = false
                                            statusText = "Ultra HDR 失败，正在切换兼容模式"
                                        }
                                    }
                                )
                                return@CameraShutterRowV2
                            }

                            // Tier 2：16-bit RAW+JPEG 满血 12.6MP 自然反差显影 + Android 14+ 软件 Gain Map 合成
                            if (activeRawCap != null && !usingHwExt) {
                                val ts = System.currentTimeMillis()
                                val dngFile = File(ctx.cacheDir, "hdr_raw_$ts.dng")
                                val jpegFile = File(ctx.cacheDir, "hdr_ref_$ts.jpg")
                                pipelineScope.launch {
                                    var processed: Bitmap? = null
                                    val ok = captureRawJpegOnce(ctx, activeRawCap, dngFile, jpegFile)
                                    if (!ok) {
                                        runCatching { if (dngFile.exists()) dngFile.delete() }
                                        runCatching { if (jpegFile.exists()) jpegFile.delete() }
                                        capturing = false
                                        suspendStream(snapLensId, "raw_jpeg_capture")
                                        statusText = "RAW 拍摄失败，正在切换兼容模式"
                                        return@launch
                                    }
                                    val msg = withContext(Dispatchers.Default) {
                                        try {
                                            val t0 = android.os.SystemClock.elapsedRealtime()
                                            val decRef = ImageIo.decodeSampled(jpegFile.absolutePath, maxEdge = 4096)
                                                ?: return@withContext "HDR 参考帧解码失败"
                                            val refOri = fixOrientation(decRef, jpegFile.absolutePath)
                                            if (refOri !== decRef) decRef.recycle()
                                            val shotExif = readShootingExif(jpegFile.absolutePath).toMutableMap().apply {
                                                if (get("iso").isNullOrBlank() && snapIso != "AUTO") put("iso", snapIso)
                                                if (get("shutterSeconds").isNullOrBlank() && snapShutter != "AUTO") {
                                                    shutterNanos(snapShutter).takeIf { it > 0L }?.let {
                                                        put("shutterSeconds", (it / 1_000_000_000.0).toString())
                                                    }
                                                }
                                            }
                                            val rawDecoded = DngRawDecoder.decodeFile(dngFile)
                                            val tDec = android.os.SystemClock.elapsedRealtime()
                                            val fullHdr: Bitmap
                                            val usedRealRaw: Boolean
                                            var rawForGainmap: LinearRawImage? = null
                                            if (rawDecoded != null) {
                                                val rawOri = alignRawToReference(rawDecoded, jpegFile.absolutePath, refOri)
                                                DngRawDecoder.calibrateToReferenceBitmap(rawOri, refOri)
                                                rawForGainmap = rawOri
                                                fullHdr = MertensPyramidFusion.developRawToBitmap(
                                                    raw = rawOri,
                                                    refFullRes = refOri,
                                                    isNight = false
                                                )
                                                refOri.recycle()
                                                usedRealRaw = true
                                                val nowMs = android.os.SystemClock.elapsedRealtime()
                                                Log.i(
                                                    "CameraRaw",
                                                    "Tier2 满血 16-bit RAW HDR 完成: raw=${rawOri.width}x${rawOri.height} " +
                                                        "out=${fullHdr.width}x${fullHdr.height} " +
                                                        "bits=${"%.1f".format(rawOri.effectiveBitDepth)} " +
                                                        "decode=${tDec - t0}ms fuse=${nowMs - tDec}ms total=${nowMs - t0}ms"
                                                )
                                            } else {
                                                Log.w("CameraRaw", "DNG 解码返回空，降级单帧 Guided HDR")
                                                fullHdr = HdrBracketingEngine.enhanceSingleFrameHdr(refOri).also {
                                                    if (it !== refOri) refOri.recycle()
                                                }
                                                usedRealRaw = false
                                            }
                                            val zoomed = cropBitmap(fullHdr, snapZoom)
                                            if (zoomed !== fullHdr) fullHdr.recycle()
                                            val cropped = snapAspect.cropBitmap(zoomed)
                                            if (snapKeepOrig && cropped !== zoomed) {
                                                saveBitmap(ctx, zoomed, shotExif)
                                            }
                                            if (cropped !== zoomed) zoomed.recycle()
                                            val styled = applyShotStyle(cropped, snapStyle)
                                            if (styled !== cropped) cropped.recycle()

                                            val attachedGainmap = rawForGainmap != null &&
                                                UltraHdrPipeline.attachRawSoftwareGainmapIfSupported(
                                                    styled, rawForGainmap, digitalZoom = snapZoom, aspectSpec = snapAspect
                                                )
                                            processed = styled
                                            val uri = if (attachedGainmap) {
                                                UltraHdrPipeline.saveBitmapPreservingGainmap(ctx, styled, "IMG_HDR")
                                            } else {
                                                saveBitmap(ctx, styled, shotExif)
                                            }.also { snapStyle.onSaved(ctx, it) }
                                            if (uri != null) {
                                                when {
                                                    attachedGainmap -> "Ultra HDR (16-bit RAW) 已保存"
                                                    usedRealRaw -> "HDR 16-bit RAW 已保存"
                                                    else -> "HDR 已保存"
                                                }
                                            } else "HDR 保存失败"
                                        } catch (e: Exception) {
                                            Log.e("CameraRaw", "16-bit RAW 瞬时 HDR 失败", e)
                                            "HDR 处理失败"
                                        } finally {
                                            runCatching { if (dngFile.exists()) dngFile.delete() }
                                            runCatching { if (jpegFile.exists()) jpegFile.delete() }
                                        }
                                    }
                                    capturing = false
                                    statusText = msg
                                    photoRefreshTick++
                                    val base = processed
                                    if (runAgent && base != null && !base.isRecycled) {
                                        val options = AgentOptions(
                                            style = PhotoStyle.ORIGINAL,
                                            upscale = SettingsManager.resolutionUpscale,
                                            caption = SettingsManager.autoCaption,
                                            upload = true,
                                            autoPublish = SettingsManager.autoPublish,
                                            maxEdge = 2560,
                                            watermark = SettingsManager.watermarkEnabled,
                                            watermarkText = UserManager.username,
                                            userIntent = "把这张 16-bit RAW HDR 照片处理到最好并配文案"
                                        )
                                        launchAgent(base, options, snapShutter, snapIso, snapEv)
                                    }
                                }
                                return@CameraShutterRowV2
                            }
                            val tempFile = File(ctx.cacheDir, "hdr_instant_${System.currentTimeMillis()}.jpg")
                            val outputOptions = ImageCapture.OutputFileOptions.Builder(tempFile).build()
                            imageCapture.takePicture(
                                outputOptions,
                                ContextCompat.getMainExecutor(ctx),
                                object : ImageCapture.OnImageSavedCallback {
                                    override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                                        pipelineScope.launch {
                                            var processed: Bitmap? = null
                                            val msg = withContext(Dispatchers.Default) {
                                                try {
                                                    val decoded = ImageIo.decodeSampled(tempFile.absolutePath, maxEdge = 4096)
                                                        ?: return@withContext "HDR 解码失败"
                                                    val ori = fixOrientation(decoded, tempFile.absolutePath)
                                                    if (ori !== decoded) decoded.recycle()
                                                    val zoomed = cropBitmap(ori, snapZoom)
                                                    if (zoomed !== ori) ori.recycle()
                                                    val shotExif = readShootingExif(tempFile.absolutePath).toMutableMap().apply {
                                                        if (get("iso").isNullOrBlank() && snapIso != "AUTO") put("iso", snapIso)
                                                        if (get("shutterSeconds").isNullOrBlank() && snapShutter != "AUTO") {
                                                            shutterNanos(snapShutter).takeIf { it > 0L }?.let {
                                                                put("shutterSeconds", (it / 1_000_000_000.0).toString())
                                                            }
                                                        }
                                                    }
                                                    val cropped = snapAspect.cropBitmap(zoomed)
                                                    if (snapKeepOrig && cropped !== zoomed) {
                                                        saveBitmap(ctx, zoomed, shotExif)
                                                    }
                                                    if (cropped !== zoomed) zoomed.recycle()

                                                    // 若硬件扩展已生效直接走 ISP 成片；否则用 4 核线性 Guided HDR 瞬时提暗压亮（零鬼影）
                                                    val hdrBmp = if (usingHwExt) {
                                                        cropped
                                                    } else {
                                                        HdrBracketingEngine.enhanceSingleFrameHdr(cropped).also {
                                                            if (it !== cropped) cropped.recycle()
                                                        }
                                                    }
                                                    val styled = applyShotStyle(hdrBmp, snapStyle)
                                                    if (styled !== hdrBmp) hdrBmp.recycle()
                                                    processed = styled
                                                    val uri = saveBitmap(ctx, styled, shotExif).also { snapStyle.onSaved(ctx, it) }
                                                    if (uri != null) {
                                                        if (usingHwExt) "HDR 硬件直出已保存" else "HDR 已保存"
                                                    } else "HDR 保存失败"
                                                } catch (e: Exception) {
                                                    Log.e("CameraHDR", "瞬时 HDR 失败", e)
                                                    "HDR 处理失败"
                                                } finally {
                                                    runCatching { if (tempFile.exists()) tempFile.delete() }
                                                }
                                            }
                                            capturing = false
                                            statusText = msg
                                            photoRefreshTick++
                                            val base = processed
                                            if (runAgent && base != null && !base.isRecycled) {
                                                val options = AgentOptions(
                                                    style = PhotoStyle.ORIGINAL,
                                                    upscale = SettingsManager.resolutionUpscale,
                                                    caption = SettingsManager.autoCaption,
                                                    upload = true,
                                                    autoPublish = SettingsManager.autoPublish,
                                                    maxEdge = 2560,
                                                    watermark = SettingsManager.watermarkEnabled,
                                                    watermarkText = UserManager.username,
                                                    userIntent = "把这张 HDR 照片处理到最好并配文案"
                                                )
                                                launchAgent(base, options, snapShutter, snapIso, snapEv)
                                            }
                                        }
                                    }
                                    override fun onError(exception: ImageCaptureException) {
                                        runCatching { if (tempFile.exists()) tempFile.delete() }
                                        capturing = false
                                        if (usingHwExt) suspendStream(snapLensId, "ext_hdr")
                                        statusText = "HDR 拍摄失败"
                                        Log.e("CameraHDR", "瞬时 HDR 拍摄失败", exception)
                                    }
                                }
                            )
                            return@CameraShutterRowV2
                        }

                        // ===== 抓取暗房负片显影冻帧（保持与取景器 1:1 像素对齐，由上层画幅遮罩自然框定） =====
                        fun startDarkroomFx(mode: CaptureEngineMode, stage: String) {
                            val raw = previewView?.bitmap
                            captureFx.startCapture(raw, mode, stage)
                            if (raw != null && !raw.isRecycled) raw.recycle()
                        }

                        capturing = true

                        // ===== 3. HQ 多帧融合 + Starlet À Trous 空洞小波精修（支持 32MP 本地超分共存） =====
                        if (snapEngine == CaptureEngineMode.HQ) {
                            val tracker = CaptureTelemetry.start(
                                jobId = jobId,
                                lensId = snapLensId,
                                engineId = snapEngine.id,
                                actualPath = "manual_hq",
                                hdrEffective = snapPlan.hdrEffective,
                                requestedTier = requestedTier,
                                nowMs = shutterElapsedMs
                            )
                            startDarkroomFx(CaptureEngineMode.HQ, "锁定曝光采集多帧…")
                            pipelineScope.launch {
                                var processed: Bitmap? = null
                                try {
                                    val (bmp, msg) = runHqBurstCapture(
                                        ctx = ctx,
                                        imageCapture = imageCapture,
                                        lensId = snapLensId,
                                        snapZoom = snapZoom,
                                        aspectSpec = snapAspect,
                                        keepOriginal = snapKeepOrig,
                                        style = snapStyle,
                                        iso = snapIso,
                                        shutter = snapShutter,
                                        targetLocal32Mp = snapTier == 32,
                                        telemetryTracker = tracker,
                                        onAeAwbLock = { burstLockAeAwb = it },
                                        onDisableAnr = { disableHalAnr = it },
                                        onProgress = { pct, label -> captureFx.updateProgress(pct, label) }
                                    )
                                    processed = bmp
                                    statusText = snapPlan.tierNote?.let { "$msg · $it" } ?: msg
                                    photoRefreshTick++
                                    captureFx.completeCapture(bmp)
                                } catch (e: Exception) {
                                    Log.e("CameraHQ", "HQ 多帧失败", e)
                                    tracker.markAnomaly(CaptureAnomaly.CAMERA_ERROR)
                                    statusText = "HQ 多帧失败：${e.message}"
                                    captureFx.cancel()
                                } finally {
                                    tracker.commit(android.os.SystemClock.elapsedRealtime())
                                    capturing = false
                                }
                                val base = processed
                                if (runAgent && base != null && !base.isRecycled) {
                                    val options = AgentOptions(
                                        style = PhotoStyle.ORIGINAL,
                                        upscale = SettingsManager.resolutionUpscale,
                                        caption = SettingsManager.autoCaption,
                                        upload = true,
                                        autoPublish = SettingsManager.autoPublish,
                                        maxEdge = 2560,
                                        watermark = SettingsManager.watermarkEnabled,
                                        watermarkText = UserManager.username,
                                        userIntent = "把这张 HQ 多帧融合的${snapStyle.label}照片处理到最好并配文案"
                                    )
                                    launchAgent(base, options, snapShutter, snapIso, snapEv)
                                }
                            }
                            return@CameraShutterRowV2
                        }

                        // ===== 4. 夜景 3s（全程本地）/ 10s（端侧融合 + 云端精细降噪，保留本地兜底）=====
                        if (snapEngine == CaptureEngineMode.NIGHT_ART) {
                            val isCloud10s = snapNightTier == NightDurationMode.CLOUD_10S
                            val nightPathLabel = if (isCloud10s) "night_10s_cloud" else "night_3s_local"
                            val tracker = CaptureTelemetry.start(
                                jobId = jobId,
                                lensId = snapLensId,
                                engineId = snapEngine.id,
                                actualPath = nightPathLabel,
                                hdrEffective = false,
                                requestedTier = requestedTier,
                                nowMs = shutterElapsedMs
                            )
                            // 4a. 3s 本地硬件夜视扩展（10s 绝不走硬件扩展，留给 16-bit 线性 RAW 端云管线）
                            if (!isCloud10s && hwNightExtensionActive) {
                                liveBracketCapture = LiveBracketCaptureState(
                                    active = true,
                                    mode = CaptureEngineMode.NIGHT_ART,
                                    profileLabel = "夜景 3s · 硬件夜视",
                                    totalFrames = 1,
                                    capturedFrames = 0,
                                    remainingSeconds = 1.8f,
                                    totalSeconds = 1.8f,
                                    progress = 0.35f,
                                    currentRoleLabel = "硬件夜视采集中",
                                    canStopEarly = false
                                )
                                val tempFile = File(ctx.cacheDir, "night_ext_${System.currentTimeMillis()}.jpg")
                                imageCapture.takePicture(
                                    ImageCapture.OutputFileOptions.Builder(tempFile).build(),
                                    ContextCompat.getMainExecutor(ctx),
                                    object : ImageCapture.OnImageSavedCallback {
                                        override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                                            tracker.markFirstFrame(android.os.SystemClock.elapsedRealtime())
                                            liveBracketCapture = LiveBracketCaptureState()
                                            capturing = false
                                            pipelineScope.launch {
                                                val msg = withContext(Dispatchers.Default) {
                                                    try {
                                                        val dec = ImageIo.decodeSampled(tempFile.absolutePath, maxEdge = 4096)
                                                            ?: return@withContext "夜景解码失败"
                                                        val ori = fixOrientation(dec, tempFile.absolutePath)
                                                        if (ori !== dec) dec.recycle()
                                                        val z = cropBitmap(ori, snapZoom)
                                                        if (z !== ori) ori.recycle()
                                                        val exif = readShootingExif(tempFile.absolutePath)
                                                        val cropped = snapAspect.cropBitmap(z)
                                                        if (snapKeepOrig && cropped !== z) saveBitmap(ctx, z, exif)
                                                        if (cropped !== z) z.recycle()
                                                        val developed = LocalNightTone.apply(cropped)
                                                        if (developed !== cropped) cropped.recycle()
                                                        val styled = applyShotStyle(developed, snapStyle)
                                                        if (styled !== developed) developed.recycle()
                                                        val (finalBmp, upNote) = applyOptional32MpUpscale(styled, snapTier == 32)
                                                        val uri = saveBitmap(ctx, finalBmp, exif, namePrefix = "IMG_NIGHT3S")
                                                        val fw = finalBmp.width
                                                        val fh = finalBmp.height
                                                        finalBmp.recycle()
                                                        val nowDone = android.os.SystemClock.elapsedRealtime()
                                                        if (uri != null) {
                                                            tracker.markOpenable(nowDone, fw, fh)
                                                            tracker.markFinalPublish(nowDone, fw, fh)
                                                            "夜景 3s 本地已保存$upNote"
                                                        } else {
                                                            tracker.markAnomaly(CaptureAnomaly.DISK_ERROR)
                                                            "夜景保存失败"
                                                        }
                                                    } catch (e: Exception) {
                                                        Log.e("CameraNight", "硬件夜景处理失败", e)
                                                        tracker.markAnomaly(CaptureAnomaly.CAMERA_ERROR)
                                                        "夜景处理失败"
                                                    } finally {
                                                        tracker.commit(android.os.SystemClock.elapsedRealtime())
                                                        runCatching { if (tempFile.exists()) tempFile.delete() }
                                                    }
                                                }
                                                statusText = msg
                                                photoRefreshTick++
                                            }
                                        }
                                        override fun onError(exception: ImageCaptureException) {
                                            liveBracketCapture = LiveBracketCaptureState()
                                            capturing = false
                                            tracker.markAnomaly(CaptureAnomaly.CAMERA_ERROR)
                                            tracker.commit(android.os.SystemClock.elapsedRealtime())
                                            runCatching { if (tempFile.exists()) tempFile.delete() }
                                            suspendStream(snapLensId, "ext_night")
                                            hwNightExtensionActive = false
                                            statusText = "硬件夜景异常，已切换自研夜景"
                                        }
                                    }
                                )
                                return@CameraShutterRowV2
                            }

                            // 4b. 16-bit 线性 RAW+JPEG 夜景管线：3s 严格全程本地；10s 先出本地基线再云端线性降噪质检择优
                            val activeRawCap = rawJpegImageCapture
                            if (activeRawCap != null) {
                                val rawCamera = camera ?: run {
                                    capturing = false
                                    tracker.markAnomaly(CaptureAnomaly.LENS_NOT_READY)
                                    tracker.commit(android.os.SystemClock.elapsedRealtime())
                                    return@CameraShutterRowV2
                                }
                                val frameCount = rawNightFrameCount(snapNightTier, stabilityTracker.snapshot.level, exposureTelemetry.ev100)
                                val estSec = frameCount * (if (isCloud10s) .72f else .52f)
                                val profileLabel = if (isCloud10s) "夜景 10s · 端云精修" else "夜景 3s · 本地显影"
                                val toneBoost = 1.05f

                                earlyStopBracket.set(false)
                                bracketingActiveRef.set(true)
                                bracketingActive = true
                                stabilityTracker.setCaptureTracking(true)
                                liveBracketCapture = LiveBracketCaptureState(
                                    active = true,
                                    mode = snapEngine,
                                    profileLabel = profileLabel,
                                    totalFrames = frameCount,
                                    capturedFrames = 0,
                                    remainingSeconds = estSec,
                                    totalSeconds = estSec,
                                    progress = 0.06f,
                                    currentRoleLabel = "拍摄中 · 16-bit RAW",
                                    shakeShortened = false,
                                    canStopEarly = false
                                )

                                pipelineScope.launch {
                                    var processed: Bitmap? = null
                                    var acquisitionReleased = false
                                    fun releaseViewfinder() {
                                        if (acquisitionReleased) return
                                        acquisitionReleased = true
                                        bracketingActiveRef.set(false)
                                        bracketingActive = false
                                        stabilityTracker.setCaptureTracking(false)
                                        liveBracketCapture = LiveBracketCaptureState()
                                        capturing = false
                                    }
                                    try {
                                        val control = Camera2CameraControl.from(rawCamera.cameraControl)
                                        val lock = CaptureRequestOptions.Builder()
                                            .setCaptureRequestOption(android.hardware.camera2.CaptureRequest.CONTROL_AE_LOCK, true)
                                            .setCaptureRequestOption(android.hardware.camera2.CaptureRequest.CONTROL_AWB_LOCK, true)
                                            .build()
                                        runCatching { awaitFutureSafe(ctx, control.setCaptureRequestOptions(lock), 600L) }
                                        val (bmp, msg) = runRouteBRawNightCapture(
                                            ctx = ctx,
                                            jobId = jobId,
                                            rawCapture = activeRawCap,
                                            allowCloud = isCloud10s,
                                            targetLocal32Mp = snapTier == 32,
                                            telemetryTracker = tracker,
                                            isShaky = { stabilityTracker.snapshot.level == StabilityLevel.SHAKY },
                                            onCaptureFailure = { suspendStream(snapLensId, "raw_jpeg_capture") },
                                            frameCount = frameCount,
                                            profileLabel = profileLabel,
                                            estimatedSec = estSec,
                                            toneBoost = toneBoost,
                                            earlyStopFlag = earlyStopBracket,
                                            snapZoom = snapZoom,
                                            aspectSpec = snapAspect,
                                            keepOriginal = snapKeepOrig,
                                            style = snapStyle,
                                            iso = snapIso,
                                            shutter = snapShutter,
                                            onLiveCaptureUpdate = { state -> liveBracketCapture = state },
                                            onAcquisitionComplete = {
                                                releaseViewfinder()
                                                bgFusionState = BackgroundFusionState(
                                                    active = true,
                                                    label = "可移动手机 · 端侧融合中",
                                                    progress = 42
                                                )
                                            },
                                            onLocalPublished = { photoRefreshTick++ },
                                            onBackgroundProgress = { pct, label ->
                                                bgFusionState = BackgroundFusionState(
                                                    active = true,
                                                    label = label,
                                                    progress = pct
                                                )
                                            }
                                        )
                                        processed = bmp
                                        statusText = msg
                                        photoRefreshTick++
                                    } catch (e: Exception) {
                                        Log.e("CameraRaw", "16-bit RAW 夜景失败", e)
                                        tracker.markAnomaly(CaptureAnomaly.CAMERA_ERROR)
                                        statusText = "夜景处理失败：${e.message}"
                                    } finally {
                                        tracker.commit(android.os.SystemClock.elapsedRealtime())
                                        releaseViewfinder()
                                        bgFusionState = BackgroundFusionState()
                                    }
                                    processed?.recycle()
                                }
                                return@CameraShutterRowV2
                            }

                            // 4c. 降级路径（无 RAW 线性输入时直接本地完成，避免把普通 JPEG 当线性 RAW 送云端）
                            val activeCamera = camera ?: run {
                                capturing = false
                                tracker.markAnomaly(CaptureAnomaly.LENS_NOT_READY)
                                tracker.commit(android.os.SystemClock.elapsedRealtime())
                                return@CameraShutterRowV2
                            }
                            val snapTelemetry = exposureTelemetry
                            val snapStability = stabilityTracker.snapshot.level
                            val nightPlanSnap = NightExposurePlanner.plan(
                                telemetry = snapTelemetry,
                                stability = snapStability,
                                portraitMode = false,
                                durationMode = snapNightTier
                            )
                            val shots = nightPlanSnap.shots
                            val profileLabel = if (isCloud10s) "夜景 10s · 本地降级" else "夜景 3s · ${nightPlanSnap.profile.label}"
                            val estSec = nightPlanSnap.estimatedCaptureSec
                            val toneBoost = nightPlanSnap.toneBoost

                            earlyStopBracket.set(false)
                            bracketingActiveRef.set(true)
                            bracketingActive = true
                            stabilityTracker.setCaptureTracking(true)
                            liveBracketCapture = LiveBracketCaptureState(
                                active = true,
                                mode = snapEngine,
                                profileLabel = profileLabel,
                                totalFrames = shots.size,
                                capturedFrames = 0,
                                remainingSeconds = estSec,
                                totalSeconds = estSec,
                                progress = 0.04f,
                                currentRoleLabel = shots.firstOrNull()?.role?.label ?: "准备中",
                                shakeShortened = false,
                                canStopEarly = false
                            )

                            pipelineScope.launch {
                                var processed: Bitmap? = null
                                var acquisitionReleased = false
                                fun releaseViewfinder() {
                                    if (acquisitionReleased) return
                                    acquisitionReleased = true
                                    stabilityTracker.setCaptureTracking(false)
                                    liveBracketCapture = LiveBracketCaptureState()
                                    bracketingActiveRef.set(false)
                                    bracketingActive = false
                                    capturing = false
                                }
                                try {
                                    val (bmp, msg) = runAdaptiveBracketCapture(
                                        ctx = ctx,
                                        camera = activeCamera,
                                        imageCapture = imageCapture,
                                        lensId = snapLensId,
                                        mode = snapEngine,
                                        nightDuration = snapNightTier,
                                        telemetry = snapTelemetry,
                                        plannedShots = shots,
                                        profileLabel = profileLabel,
                                        estimatedSec = estSec,
                                        toneBoost = toneBoost,
                                        stabilityProvider = { stabilityTracker.snapshot.level },
                                        earlyStopFlag = earlyStopBracket,
                                        snapZoom = snapZoom,
                                        aspectSpec = snapAspect,
                                        keepOriginal = snapKeepOrig,
                                        style = snapStyle,
                                        iso = snapIso,
                                        shutter = snapShutter,
                                        targetLocal32Mp = snapTier == 32,
                                        telemetryTracker = tracker,
                                        onLiveCaptureUpdate = { state -> liveBracketCapture = state },
                                        onAcquisitionComplete = {
                                            releaseViewfinder()
                                            bgFusionState = BackgroundFusionState(
                                                active = true,
                                                label = "可移动手机 · 夜景本地融合中",
                                                progress = 72
                                            )
                                        },
                                        onBackgroundProgress = { pct, label ->
                                            bgFusionState = BackgroundFusionState(
                                                active = true,
                                                label = label,
                                                progress = pct
                                            )
                                        }
                                    )
                                    processed = bmp
                                    statusText = if (isCloud10s) "$msg（无 RAW 输入，已使用本地结果）" else msg
                                    photoRefreshTick++
                                } catch (e: Exception) {
                                    Log.e("CameraBracket", "夜景失败", e)
                                    tracker.markAnomaly(CaptureAnomaly.CAMERA_ERROR)
                                    statusText = "夜景失败：${e.message}"
                                } finally {
                                    tracker.commit(android.os.SystemClock.elapsedRealtime())
                                    releaseViewfinder()
                                    bgFusionState = BackgroundFusionState()
                                }
                                processed?.recycle()
                            }
                            return@CameraShutterRowV2
                        }

                        // ===== 5. 实况照片：静态封面走照片流先落盘 + 真实相机视频流环形预录后台封装 Motion Photo =====
                        if (snapEngine == CaptureEngineMode.LIVE) {
                            val tracker = CaptureTelemetry.start(
                                jobId = jobId,
                                lensId = snapLensId,
                                engineId = snapEngine.id,
                                actualPath = if (liveVideoBound) "live_real_video" else "live_fallback_ring",
                                hdrEffective = snapPlan.hdrEffective && ultraHdrImageCapture != null,
                                requestedTier = requestedTier,
                                nowMs = shutterElapsedMs
                            )
                            val liveStillCapture = boundCapture
                            liveShotZoom = snapZoom
                            captureFx.triggerFastCurtain()
                            pipelineScope.launch {
                                try {
                                    val (bmp, msg) = runLivePhotoCapture(
                                        ctx = ctx,
                                        imageCapture = liveStillCapture,
                                        videoRecorder = liveVideoRecorder.takeIf { liveVideoBound && it.isActive },
                                        ringBuffer = liveRingBuffer,
                                        shutterMs = shutterElapsedMs,
                                        snapZoom = snapZoom,
                                        aspectSpec = snapAspect,
                                        keepOriginal = snapKeepOrig,
                                        style = snapStyle,
                                        iso = snapIso,
                                        shutter = snapShutter,
                                        targetLocal32Mp = snapTier == 32,
                                        preserveUltraHdr = snapPlan.hdrEffective && ultraHdrImageCapture != null,
                                        telemetryTracker = tracker,
                                        onStillSaved = {
                                            capturing = false
                                            photoRefreshTick++
                                            bgFusionState = BackgroundFusionState(
                                                active = true,
                                                label = "静态照已保存 · 后台封装实况片段",
                                                progress = 68
                                            )
                                        },
                                        onProgress = { pct, label ->
                                            bgFusionState = BackgroundFusionState(active = true, label = label, progress = pct)
                                        }
                                    )
                                    statusText = snapPlan.tierNote?.let { "$msg · $it" } ?: msg
                                    photoRefreshTick++
                                    if (bmp != null && !bmp.isRecycled) bmp.recycle()
                                } catch (e: Exception) {
                                    Log.e("CameraLive", "实况照片失败", e)
                                    tracker.markAnomaly(CaptureAnomaly.CAMERA_ERROR)
                                    statusText = "实况照片失败：${e.message}"
                                } finally {
                                    tracker.commit(android.os.SystemClock.elapsedRealtime())
                                    liveShotZoom = null
                                    bgFusionState = BackgroundFusionState()
                                    capturing = false
                                }
                            }
                            return@CameraShutterRowV2
                        }

                        // ===== 6. HQ RAW（真 16-bit DNG 落盘 + RAW Mertens 显影）/ 标准显影 =====
                        if (snapEngine == CaptureEngineMode.HQ_RAW && rawJpegImageCapture != null) {
                            val activeRawCap = rawJpegImageCapture!!
                            startDarkroomFx(CaptureEngineMode.HQ_RAW, "采集 16-bit DNG + 线性显影…")
                            val ts = System.currentTimeMillis()
                            val dngFile = File(ctx.cacheDir, "hq_raw_$ts.dng")
                            val jpegFile = File(ctx.cacheDir, "hq_ref_$ts.jpg")
                            pipelineScope.launch {
                                var processed: Bitmap? = null
                                val ok = captureRawJpegOnce(ctx, activeRawCap, dngFile, jpegFile)
                                if (!ok) {
                                    capturing = false
                                    runCatching { if (dngFile.exists()) dngFile.delete() }
                                    runCatching { if (jpegFile.exists()) jpegFile.delete() }
                                    captureFx.cancel()
                                    suspendStream(snapLensId, "raw_jpeg_capture")
                                    statusText = "HQ RAW 拍摄失败，正在切换兼容模式"
                                    return@launch
                                }
                                val shootFix = async {
                                    com.example.mpfor200.tools.LocationHelper.locateDetailed(ctx, timeoutMs = 1500L)
                                }
                                val result = withContext(Dispatchers.IO) {
                                    try {
                                        captureFx.updateProgress(28, "保存 16-bit Adobe DNG 负片…")
                                        val dngUri = RawDngPipeline.saveDngFileToMediaStore(ctx, dngFile)

                                        captureFx.updateProgress(48, "16-bit 线性 RAW Mertens 显影…")
                                        val decRef = ImageIo.decodeSampled(jpegFile.absolutePath, maxEdge = 4096)
                                            ?: throw IllegalStateException("无法读取参考图")
                                        val refOri = fixOrientation(decRef, jpegFile.absolutePath)
                                        if (refOri !== decRef) decRef.recycle()
                                        val shotExif = readShootingExif(jpegFile.absolutePath).toMutableMap().apply {
                                            shootFix.await()?.let {
                                                put("lat", it.latitude.toString())
                                                put("lon", it.longitude.toString())
                                            }
                                            if (get("iso").isNullOrBlank() && snapIso != "AUTO") put("iso", snapIso)
                                            if (get("shutterSeconds").isNullOrBlank() && snapShutter != "AUTO") {
                                                shutterNanos(snapShutter).takeIf { it > 0L }?.let {
                                                    put("shutterSeconds", (it / 1_000_000_000.0).toString())
                                                }
                                            }
                                        }
                                        val rawDecoded = DngRawDecoder.decodeFile(dngFile)
                                        val developed = if (rawDecoded != null) {
                                            val rawOri = alignRawToReference(rawDecoded, jpegFile.absolutePath, refOri)
                                            DngRawDecoder.calibrateToReferenceBitmap(rawOri, refOri)
                                            MertensPyramidFusion.developRawToBitmap(
                                                raw = rawOri,
                                                refFullRes = refOri,
                                                isNight = false
                                            ).also { refOri.recycle() }
                                        } else {
                                            RawLocalHdr.applyLocalHdrBitmap(refOri).also {
                                                if (it !== refOri) refOri.recycle()
                                            }
                                        }
                                        val zoomed = cropBitmap(developed, snapZoom)
                                        if (zoomed !== developed) developed.recycle()
                                        val cropped = snapAspect.cropBitmap(zoomed)
                                        if (snapKeepOrig && cropped !== zoomed) saveBitmap(ctx, zoomed, shotExif)
                                        if (cropped !== zoomed) zoomed.recycle()
                                        captureFx.updateProgress(80, "影调显影与保存…")
                                        val styled = applyShotStyle(cropped, snapStyle)
                                        if (styled !== cropped) cropped.recycle()
                                        processed = styled
                                        val savedUri = saveBitmap(ctx, styled, shotExif).also { snapStyle.onSaved(ctx, it) }
                                        if (savedUri == null) "保存失败"
                                        else {
                                            val dngTag = if (dngUri != null) " · 16-bit DNG+HDR" else " · RAW HDR"
                                            "${formatCameraZoomLabel(snapSelectedZoom)} 已保存$dngTag"
                                        }
                                    } catch (e: Exception) {
                                        Log.e("CameraRaw", "HQ RAW 显影失败", e)
                                        "HQ RAW 处理失败"
                                    } finally {
                                        runCatching { if (dngFile.exists()) dngFile.delete() }
                                        runCatching { if (jpegFile.exists()) jpegFile.delete() }
                                    }
                                }
                                statusText = result
                                photoRefreshTick++
                                captureFx.completeCapture(processed)
                                capturing = false
                            }
                            return@CameraShutterRowV2
                        }

                        // ===== 6b. 标准模式自动决策（自动 HQ / 快速夜景，严格 1 秒出片预算；一旦发布不替换）=====
                        if (!aiFocusMode &&
                            snapEngine == CaptureEngineMode.STANDARD &&
                            snapPlan.autoStandardPath != AutoStandardPath.SINGLE &&
                            snapTier == 0
                        ) {
                            val queuedStyle = !snapStyle.isOriginal
                            val releaseStyleSave = if (queuedStyle) reserveStyleSave() else null
                            if (queuedStyle && releaseStyleSave == null) {
                                capturing = false
                                statusText = "正在保存滤镜照片，请稍候"
                                return@CameraShutterRowV2
                            }
                            val autoPath = snapPlan.autoStandardPath
                            val tracker = CaptureTelemetry.start(
                                jobId = jobId,
                                lensId = snapLensId,
                                engineId = snapEngine.id,
                                actualPath = autoPath.id,
                                hdrEffective = false,
                                requestedTier = requestedTier,
                                nowMs = shutterElapsedMs
                            )
                            captureFx.triggerFastCurtain()
                            val autoScope = if (queuedStyle) photoSaveScope else pipelineScope
                            autoScope.launch {
                                var processed: Bitmap? = null
                                var acquisitionFinished = false
                                try {
                                    val (bmp, msg) = runStandardFastAutoCapture(
                                        ctx = ctx,
                                        imageCapture = boundCapture,
                                        autoPath = autoPath,
                                        shutterElapsedMs = shutterElapsedMs,
                                        snapZoom = snapZoom,
                                        aspectSpec = snapAspect,
                                        keepOriginal = snapKeepOrig,
                                        style = snapStyle,
                                        iso = snapIso,
                                        shutter = snapShutter,
                                        telemetryTracker = tracker,
                                        onAcquired = {
                                            if (queuedStyle) {
                                                acquisitionFinished = true
                                                capturing = false
                                                statusText = if (snapStyle.cloud) "正在保存原片" else "正在处理滤镜"
                                            }
                                        }
                                    )
                                    processed = bmp
                                    statusText = snapPlan.tierNote?.let { "$msg · $it" } ?: msg
                                    photoRefreshTick++
                                } catch (e: Exception) {
                                    Log.e("CameraAuto", "标准自动增强失败", e)
                                    tracker.markAnomaly(CaptureAnomaly.CAMERA_ERROR)
                                    statusText = "拍摄失败"
                                } finally {
                                    tracker.commit(android.os.SystemClock.elapsedRealtime())
                                    if (!acquisitionFinished) capturing = false
                                    releaseStyleSave?.invoke()
                                }
                                // 标准快速夜景屏蔽自动 Agent 上传；自动 HQ 遵循 runAgent
                                val base = processed
                                if (runAgent && autoPath != AutoStandardPath.FAST_NIGHT && base != null && !base.isRecycled) {
                                    val options = AgentOptions(
                                        style = PhotoStyle.ORIGINAL,
                                        upscale = SettingsManager.resolutionUpscale,
                                        caption = SettingsManager.autoCaption,
                                        upload = true,
                                        autoPublish = SettingsManager.autoPublish,
                                        maxEdge = 2560,
                                        watermark = SettingsManager.watermarkEnabled,
                                        watermarkText = UserManager.username,
                                        userIntent = "把这张${snapStyle.label}风格的照片处理到最好并配文案"
                                    )
                                    launchAgent(base, options, snapShutter, snapIso, snapEv)
                                } else {
                                    base?.recycle()
                                }
                            }
                            return@CameraShutterRowV2
                        }

                        // ===== 7. 标准单拍（<1s 目标，非关键路径移除阻塞定位，直出无重编码，支持 Ultra HDR 与 32MP）=====
                        val stdUseUltraHdr = snapEngine == CaptureEngineMode.STANDARD &&
                            snapPlan.hdrEffective && ultraHdrImageCapture != null
                        val activeStdCapture = boundCapture
                        val stdTracker = CaptureTelemetry.start(
                            jobId = jobId,
                            lensId = snapLensId,
                            engineId = snapEngine.id,
                            actualPath = if (stdUseUltraHdr) "single_uhdr" else "single",
                            hdrEffective = stdUseUltraHdr,
                            requestedTier = requestedTier,
                            nowMs = shutterElapsedMs
                        )
                        val fastSingleDirect = snapEngine == CaptureEngineMode.STANDARD &&
                            snapZoom <= 1.001f &&
                            (snapAspect == AspectRatioSpec.RATIO_4_3 || snapAspect == AspectRatioSpec.FULL) &&
                            (snapStyle.isOriginal || snapStyle.cloud) &&
                            snapTier == 0
                        // 滤镜单拍在相机交付 JPEG 后释放快门。限制排队数量，避免连续拍摄堆积全尺寸位图。
                        val queuedStyle = snapEngine == CaptureEngineMode.STANDARD && !snapStyle.isOriginal
                        val releaseStyleSave = if (queuedStyle) reserveStyleSave() else null
                        if (queuedStyle && releaseStyleSave == null) {
                            capturing = false
                            statusText = "正在保存滤镜照片，请稍候"
                            return@CameraShutterRowV2
                        }
                        val useDarkroom = !fastSingleDirect && !queuedStyle && !aiFocusMode
                        if (!useDarkroom) {
                            captureFx.triggerFastCurtain()
                        } else {
                            startDarkroomFx(
                                snapEngine,
                                if (snapEngine == CaptureEngineMode.HQ_RAW) "线性 RAW 局部 HDR 显影…" else "暗房显影中…"
                            )
                        }
                        // 手动曝光（AE=OFF）下若用户开了「强制闪光」，通过瞬时开启补光灯实现可靠硬件闪光
                        val manualTorchPulse = flashMode == CameraFlashMode.ON &&
                            (isoValue != "AUTO" || shutterValue != "AUTO") &&
                            camera?.cameraInfo?.hasFlashUnit() == true
                        if (manualTorchPulse) {
                            runCatching { camera?.cameraControl?.enableTorch(true) }
                        }
                        val tempFile = File(ctx.cacheDir, "negative_space_${System.currentTimeMillis()}.jpg")
                        val outputOptions = ImageCapture.OutputFileOptions.Builder(tempFile).build()
                        val albumAttempt = if (snapEngine == CaptureEngineMode.STANDARD &&
                            !aiFocusMode && !runAgent && !snapStyle.cloud)
                            runCatching { albumCelebration.beginCamera(albumNotice(),albumSurfaceCurrent(),
                                albumForeground(),albumMounted()) }.getOrNull() else null
                        // IO reads only the exact newly written JPEG for decoration.
                        // No Compose state or Activity access on this background check.
                        val albumProofCurrent = {
                            runCatching {
                                albumAttempt != null && albumAttempt.isLive() &&
                                    UserManager.consentAuthNoticeNow() === albumAttempt.notice
                            }.getOrDefault(false)
                        }
                        val stillCallback = object : ImageCapture.OnImageSavedCallback {
                            override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                                stdTracker.markFirstFrame(android.os.SystemClock.elapsedRealtime())
                                if (manualTorchPulse) {
                                    runCatching { camera?.cameraControl?.enableTorch(false) }
                                }
                                if (queuedStyle) {
                                    capturing = false
                                    statusText = if (snapStyle.cloud) "正在保存原片" else "正在处理滤镜"
                                }
                                val saveScope = if (queuedStyle) photoSaveScope else pipelineScope
                                saveScope.launch {
                                    var processed: Bitmap? = null
                                    var albumProof: AlbumSaveProof? = null
                                    try {
                                        val result = withStyleSaveTurn(queuedStyle) {
                                            try {
                                                // 几何无需改动且不做本地滤镜时，相机 JPEG 可以直接保存；
                                                // 沉浸 AI 模式延后到确认保存/发布后经即梦精修再落相册，避免重复写入原片。
                                                if (fastSingleDirect) {
                                                    if (aiFocusMode && runAgent) {
                                                        val dec = ImageIo.decodeSampled(tempFile.absolutePath, maxEdge = 2560)
                                                        if (dec != null) {
                                                            val ori = fixOrientation(dec, tempFile.absolutePath)
                                                            if (ori !== dec) dec.recycle()
                                                            processed = ori
                                                        }
                                                        val nowOpen = android.os.SystemClock.elapsedRealtime()
                                                        stdTracker.markOpenable(nowOpen, processed?.width ?: 0, processed?.height ?: 0)
                                                        stdTracker.markFinalPublish(nowOpen, processed?.width ?: 0, processed?.height ?: 0)
                                                        return@withStyleSaveTurn "AI 画面已采集"
                                                    }
                                                    val prefix = if (stdUseUltraHdr) "IMG_HDR" else "IMG"
                                                    val witness = if (albumProofCurrent()) runCatching {
                                                        LocalAlbumSaveVerification.fingerprintCacheJpeg(ctx,tempFile,
                                                            stillCurrent=albumProofCurrent)
                                                    }.getOrNull() else null
                                                    var finalizedUri: String? = null
                                                    val savedUri = UltraHdrPipeline.saveUltraHdrFileDirect(ctx,tempFile,prefix,
                                                        onFinalized = if (witness != null) ({ uri -> finalizedUri = uri }) else null)
                                                    if (witness != null && savedUri != null && finalizedUri == savedUri &&
                                                        albumProofCurrent()) {
                                                        albumProof = runCatching {
                                                            LocalAlbumSaveVerification.verifyVisible(ctx,savedUri,witness,albumProofCurrent)
                                                        }.getOrNull()
                                                    }
                                                    val nowOpen = android.os.SystemClock.elapsedRealtime()
                                                    val optsBounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                                                    android.graphics.BitmapFactory.decodeFile(tempFile.absolutePath, optsBounds)
                                                    if (savedUri != null) {
                                                        snapStyle.onSaved(ctx, savedUri)
                                                        stdTracker.markOpenable(nowOpen, optsBounds.outWidth, optsBounds.outHeight)
                                                        stdTracker.markFinalPublish(nowOpen, optsBounds.outWidth, optsBounds.outHeight)
                                                        if (runAgent) {
                                                            val dec = ImageIo.decodeSampled(tempFile.absolutePath, maxEdge = 2560)
                                                            if (dec != null) {
                                                                val ori = fixOrientation(dec, tempFile.absolutePath)
                                                                if (ori !== dec) dec.recycle()
                                                                processed = ori
                                                            }
                                                        }
                                                        val hdrTag = if (stdUseUltraHdr) " · HDR" else ""
                                                        val tierNote = snapPlan.tierNote?.let { " · $it" } ?: ""
                                                        val saveNote = if (snapStyle.cloud) "原片已保存 · 即梦处理中" else "已保存"
                                                        return@withStyleSaveTurn "${formatCameraZoomLabel(snapSelectedZoom)} $saveNote$hdrTag$tierNote"
                                                    } else {
                                                        stdTracker.markAnomaly(CaptureAnomaly.DISK_ERROR)
                                                        return@withStyleSaveTurn "保存失败"
                                                    }
                                                }

                                                if (useDarkroom) captureFx.updateProgress(35, "解码与画幅裁切…")
                                                val decoded = if (stdUseUltraHdr && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                                                    android.graphics.BitmapFactory.decodeFile(tempFile.absolutePath)
                                                } else {
                                                    ImageIo.decodeSampled(tempFile.absolutePath, maxEdge = 4096)
                                                } ?: throw IllegalStateException("无法读取照片")
                                                val origGainmap = if (stdUseUltraHdr && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                                                    decoded.gainmap
                                                } else null

                                                val original = fixOrientation(decoded, tempFile.absolutePath)
                                                if (original !== decoded) decoded.recycle()

                                                val zoomCropped = cropBitmap(original, snapZoom)
                                                if (zoomCropped !== original) original.recycle()

                                                // 使用即时缓存定位（零阻塞，不拖慢 1s 落盘关键路径）
                                                val instantGps = if (SettingsManager.autoTagLocation) getLastKnownLocation(ctx) else null
                                                val shotExif = readShootingExif(tempFile.absolutePath)
                                                    .toMutableMap()
                                                    .apply {
                                                        instantGps?.let { (lat, lon) ->
                                                            put("lat", lat.toString())
                                                            put("lon", lon.toString())
                                                        }
                                                        if (get("iso").isNullOrBlank() && snapIso != "AUTO") {
                                                            put("iso", snapIso)
                                                        }
                                                        if (get("shutterSeconds").isNullOrBlank() && snapShutter != "AUTO") {
                                                            shutterNanos(snapShutter).takeIf { it > 0L }?.let {
                                                                put("shutterSeconds", (it / 1_000_000_000.0).toString())
                                                            }
                                                        }
                                                    }

                                                val aspectCropped = snapAspect.cropBitmap(zoomCropped)
                                                if (snapKeepOrig && aspectCropped !== zoomCropped) {
                                                    saveBitmap(ctx, zoomCropped, shotExif)
                                                }
                                                if (aspectCropped !== zoomCropped) zoomCropped.recycle()

                                                var rawNote = ""
                                                val baseForStyle = if (snapEngine == CaptureEngineMode.HQ_RAW) {
                                                    if (useDarkroom) captureFx.updateProgress(62, "线性域局部 HDR + 高光滚降…")
                                                    val hdrBmp = RawLocalHdr.applyLocalHdrBitmap(aspectCropped)
                                                    if (hdrBmp !== aspectCropped) aspectCropped.recycle()
                                                    rawNote = " · JPEG 高光优化"
                                                    hdrBmp
                                                } else {
                                                    aspectCropped
                                                }

                                                if (useDarkroom) captureFx.updateProgress(78, "影调显影与保存…")
                                                val styled = applyShotStyle(baseForStyle, snapStyle)
                                                if (styled !== baseForStyle) baseForStyle.recycle()

                                                val (finalBmp, upscaleNote) = applyOptional32MpUpscale(styled, snapTier == 32)
                                                var keptGainmap = false
                                                if (origGainmap != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                                                    val aligned = UltraHdrPipeline.transformGainmapToMatch(
                                                        source = origGainmap,
                                                        exifPath = tempFile.absolutePath,
                                                        digitalZoom = snapZoom,
                                                        aspectSpec = snapAspect
                                                    )
                                                    val scaledGm = if (aligned != null && snapTier == 32) {
                                                        UltraHdrPipeline.scaleGainmapForTarget(aligned, finalBmp.width, finalBmp.height)
                                                    } else aligned
                                                    if (scaledGm != null) {
                                                        finalBmp.gainmap = scaledGm
                                                        keptGainmap = true
                                                    }
                                                }
                                                processed = finalBmp

                                                if (aiFocusMode && runAgent) {
                                                    val nowOpen = android.os.SystemClock.elapsedRealtime()
                                                    stdTracker.markOpenable(nowOpen, finalBmp.width, finalBmp.height)
                                                    stdTracker.markFinalPublish(nowOpen, finalBmp.width, finalBmp.height)
                                                    return@withStyleSaveTurn "AI 画面已采集"
                                                }

                                                val savedUri = if (keptGainmap) {
                                                    UltraHdrPipeline.saveBitmapPreservingGainmap(ctx, finalBmp, "IMG_HDR")
                                                } else {
                                                    saveBitmap(ctx,finalBmp,shotExif,
                                                        onVerifiedAlbumSave = if (albumAttempt != null)
                                                            ({ proof -> albumProof = proof }) else null,
                                                        albumProofCurrent=albumProofCurrent)
                                                }.also { snapStyle.onSaved(ctx, it) }
                                                val nowOpen = android.os.SystemClock.elapsedRealtime()
                                                if (savedUri == null) {
                                                    stdTracker.markAnomaly(CaptureAnomaly.DISK_ERROR)
                                                    "保存失败"
                                                } else {
                                                    stdTracker.markOpenable(nowOpen, finalBmp.width, finalBmp.height)
                                                    stdTracker.markFinalPublish(nowOpen, finalBmp.width, finalBmp.height)
                                                    val zoomNote = if (!isUltraWideActive && snapSelectedZoom > safeMaxHardwareZoom) {
                                                        " · 数字裁切"
                                                    } else ""
                                                    val aspectNote = if (snapAspect != AspectRatioSpec.RATIO_4_3) {
                                                        " · ${snapAspect.shortLabel}"
                                                    } else ""
                                                    val hdrTag = if (keptGainmap) " · HDR" else ""
                                                    val tierExtra = snapPlan.tierNote?.let { " · $it" } ?: ""
                                                    "${formatCameraZoomLabel(snapSelectedZoom)} 已保存$aspectNote$hdrTag$rawNote$zoomNote$upscaleNote$tierExtra"
                                                }
                                            } catch (e: Exception) {
                                                albumProof = null
                                                Log.e("CameraX", "照片处理失败", e)
                                                stdTracker.markAnomaly(CaptureAnomaly.CAMERA_ERROR)
                                                "处理失败"
                                            } finally {
                                                stdTracker.commit(android.os.SystemClock.elapsedRealtime())
                                                if (tempFile.exists()) tempFile.delete()
                                            }
                                        }

                                        statusText = result
                                        photoRefreshTick++
                                        if (useDarkroom) captureFx.completeCapture(processed)
                                        if (!queuedStyle) capturing = false
                                        if (albumAttempt != null) {
                                            val notice = albumNotice()
                                            if (albumForeground() && albumMounted() &&
                                                albumCelebration.recordVerified(albumAttempt,albumProof,notice,albumSurfaceCurrent())) {
                                                val claimed = albumCelebration.claimMounted(albumAttempt,notice,
                                                    albumSurfaceCurrent(),albumForeground(),albumMounted())
                                                if (claimed != null && albumNotice() === notice &&
                                                    albumForeground() && albumMounted()) {
                                                    albumPulseNotice = notice
                                                    albumPulse = claimed
                                                }
                                            }
                                            albumCelebration.cancel(albumAttempt)
                                        }

                                        val baseBitmap = processed
                                        if (runAgent && baseBitmap != null && !baseBitmap.isRecycled) {
                                            val defaultTier = when {
                                                SettingsManager.multiFrameSuperRes && SettingsManager.superResolutionTargetMp == 200 -> "200MP"
                                                SettingsManager.multiFrameSuperRes && SettingsManager.superResolutionTargetMp == 50 -> "50MP"
                                                normalResolutionTier == 32 || SettingsManager.resolutionUpscale || SettingsManager.superResolution32 -> "32MP"
                                                else -> "12MP"
                                            }
                                            val autoPublishEnabled = SettingsManager.autoPublish
                                            val shouldGenerateCaption = if (aiFocusMode) {
                                                autoPublishEnabled && SettingsManager.autoCaption
                                            } else {
                                                SettingsManager.autoCaption
                                            }
                                            val options = AgentOptions(
                                                style = if (aiFocusMode) null else PhotoStyle.ORIGINAL,
                                                upscale = if (aiFocusMode) defaultTier != "12MP" else SettingsManager.resolutionUpscale,
                                                caption = shouldGenerateCaption,
                                                upload = !aiFocusMode,
                                                autoPublish = autoPublishEnabled,
                                                maxEdge = 2560,
                                                watermark = SettingsManager.watermarkEnabled,
                                                watermarkText = UserManager.username,
                                                userIntent = if (aiFocusMode) {
                                                    if (autoPublishEnabled) "自动优化这张照片，由 DeepSeek 选择最适合的滤镜并配文案"
                                                    else "自动优化这张照片，由 DeepSeek 选择最适合的滤镜"
                                                } else {
                                                    "把这张${snapStyle.label}风格的照片处理到最好并配文案"
                                                },
                                                autoSelectFilter = aiFocusMode,
                                                deferCloudCommit = aiFocusMode,
                                                defaultUpscaleTier = defaultTier,
                                                autoCaptionOnPublish = SettingsManager.autoCaption
                                            )
                                            launchAgent(baseBitmap, options, snapShutter, snapIso, snapEv)
                                            processed = null // Agent 接管该位图
                                        }
                                    } finally {
                                        if (!queuedStyle) capturing = false
                                        if (aiCapturingForAgent && agentRun == null) {
                                            aiCapturingForAgent = false
                                        }
                                        processed?.recycle()
                                        releaseStyleSave?.invoke()
                                        albumCelebration.cancel(albumAttempt)
                                    }
                                }
                            }
                            override fun onError(exception: ImageCaptureException) {
                                albumCelebration.cancel(albumAttempt)
                                if (manualTorchPulse) {
                                    runCatching { camera?.cameraControl?.enableTorch(false) }
                                }
                                if (stdUseUltraHdr) suspendStream(snapLensId, "ultra_hdr_capture")
                                stdTracker.markAnomaly(CaptureAnomaly.CAMERA_ERROR)
                                stdTracker.commit(android.os.SystemClock.elapsedRealtime())
                                capturing = false
                                if (aiCapturingForAgent && agentRun == null) {
                                    aiCapturingForAgent = false
                                }
                                if (useDarkroom) captureFx.cancel()
                                releaseStyleSave?.invoke()
                                if (tempFile.exists()) tempFile.delete()
                                statusText = "拍摄失败"
                                Log.e("CameraX", "拍摄失败", exception)
                            }
                        }
                        try {
                            activeStdCapture.takePicture(outputOptions, ContextCompat.getMainExecutor(ctx), stillCallback)
                        } catch (error: Exception) {
                            stillCallback.onError(ImageCaptureException(ImageCapture.ERROR_UNKNOWN, "照片请求失败", error))
                        }
                    }
                )
            }
        }

        // 模式条末尾的「更多」包含拍摄参数和智能识别开关。
        if (paramsDrawerOpen) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.25f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { paramsDrawerOpen = false }
            )
        }
        CameraParamsGridSheet(
            visible = paramsDrawerOpen,
            visionTools = visionTools,
            onToggleVision = { tool ->
                val enable = tool !in visionTools
                ctx.visionPrefs().edit().putBoolean(tool.name, enable).apply()
                visionTools = if (enable) visionTools + tool else visionTools - tool
            },
            flashMode = flashMode,
            aiEnabled = aiEnabled,
            portraitMode = portraitMode,
            resolutionTier = currentTier,
            filterLabel = selectedLook.takeIf { unifiedMode.allowsFilter && it != CameraLook.original }?.label,
            aspectSpec = aspectSpec,
            engineMode = engineMode,
            keepOriginal = keepOriginal,
            evText = evText,
            shutterValue = shutterValue,
            isoValue = isoValue,
            gridEnabled = gridEnabled,
            gridShortLabel = currentGridShort,
            watermarkEnabled = watermarkEnabled,
            onToggleAi = ::toggleAgent,
            onToggleWatermark = {
                watermarkEnabled = !watermarkEnabled
                SettingsManager.watermarkEnabled = watermarkEnabled
                statusText = if (watermarkEnabled) "出片水印已开启" else "出片水印已关闭"
            },
            onToggleKeepOriginal = {
                keepOriginal = !keepOriginal
                statusText = if (keepOriginal) "裁切同时保留未裁切原图" else "仅保存裁切画幅"
            },
            onOpenOption = ::openOptionSheet,
            onDismiss = { paramsDrawerOpen = false },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 90.dp)
        )

        // ==================== 成片阻尼弹簧飞入相册缩略图覆层（330ms） ====================
        SaveFlyToThumbOverlay(
            controller = captureFx,
            viewfinderBounds = viewfinderBounds,
            thumbBounds = thumbBounds
        )

        // ==================== 图 4：点击顶部/宫格选项后的底部选择显示框 ====================
        val optKind = activeOption
        val regularOptKind = optKind?.takeIf { it != CameraOptionKind.FILTER }
        val (optItems, optIndex) = if (regularOptKind != null) buildOptionItems(regularOptKind) else emptyList<CameraOptionItem>() to 0
        CameraOptionBottomSheet(
            kind = regularOptKind,
            items = optItems,
            selectedIndex = optIndex,
            multiSelectedIndices = if (regularOptKind == CameraOptionKind.GRID) multiSelectedGridIndices else null,
            multiDisplayTitle = if (regularOptKind == CameraOptionKind.GRID) gridMultiTitle else null,
            onSelect = { idx -> regularOptKind?.let { onSelectOptionItem(it, idx) } },
            onClose = { activeOption = null },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 6.dp)
        )

        // ==================== Agent 时间线（仅非沉浸模式兜底弹窗） ====================
        val run = agentRun
        if (!aiFocusMode && run != null && run.status != AgentStatus.IDLE) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.78f)),
                contentAlignment = Alignment.BottomCenter
            ) {
                AgentTimeline(
                    run = run,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 12.dp),
                    onCancel = ::handleAgentCancel,
                    onConfirmPublish = ::handleAgentPublish,
                    onRegenerateCaption = ::handleAgentRegenerateCaption,
                    onRetry = ::handleAgentRetry,
                    onRollback = ::handleAgentRollback,
                    onResume = ::handleAgentResume,
                    onSaveRecipe = ::handleAgentSaveRecipe,
                    onDismiss = ::handleAgentDismiss
                )
            }
        }
        }
        SuccessCelebrationOverlay(
            pulse = albumPulse.takeIf { albumForeground() && albumMounted() &&
                albumPulseNotice === albumNotice() },
            reducedMotion = false,
            modifier = Modifier.matchParentSize()
        )
    }
}
internal fun formatZoom(zoom: Float): String {
    return if (zoom % 1f == 0f) {
        "${zoom.toInt()}×"
    } else {
        "${"%.1f".format(zoom)}×"
    }
}

/** 读取系统相册最新一张照片 URI，用于快门左侧圆形相册缩略图预览 */
private fun queryLatestGalleryPhoto(ctx: android.content.Context): android.net.Uri? {
    return runCatching {
        val projection = arrayOf(android.provider.MediaStore.Images.Media._ID)
        ctx.contentResolver.query(
            android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            projection,
            null,
            null,
            "${android.provider.MediaStore.Images.Media.DATE_ADDED} DESC"
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val id = cursor.getLong(0)
                android.content.ContentUris.withAppendedId(
                    android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    id
                )
            } else null
        }
    }.getOrNull()
}

/** 快门字符串 -> 曝光时间（纳秒）。未知值返回 0，由调用方兜底。 */
private fun shutterNanos(shutter: String): Long = when (shutter) {
    "1/1000" -> 1_000_000L
    "1/500" -> 2_000_000L
    "1/250" -> 4_000_000L
    "1/125" -> 8_000_000L
    "1/60" -> 16_666_667L
    "1/30" -> 33_333_333L
    "1/15" -> 66_666_667L
    "1/8" -> 125_000_000L
    "1/4" -> 250_000_000L
    "1/2" -> 500_000_000L
    "1s" -> 1_000_000_000L
    else -> 0L
}

/** 3s 和 10s 共用基于场景（光线 + 稳定度）的采集帧数规划 */
private fun rawNightFrameCount(
    mode: NightDurationMode,
    stability: StabilityLevel,
    ev100: Float = 2.0f
): Int = when {
    stability == StabilityLevel.SHAKY -> 2
    mode == NightDurationMode.CLOUD_10S && stability == StabilityLevel.TRIPOD -> 7
    mode == NightDurationMode.CLOUD_10S && stability == StabilityLevel.STEADY -> 6
    mode == NightDurationMode.CLOUD_10S && ev100 < 0.8f -> 5
    mode == NightDurationMode.CLOUD_10S -> 4
    stability == StabilityLevel.TRIPOD -> 4
    ev100 < 0.8f -> 4
    else -> 3
}

/** 可选 32MP 本地超分（用于标准 / HQ / 夜景 / 实况静态封面共存；内存不足时回落原生并说明） */
private fun applyOptional32MpUpscale(src: Bitmap, enable32Mp: Boolean): Pair<Bitmap, String> {
    if (!enable32Mp) return src to ""
    val (dw, dh) = Upscaler.targetSize(src.width, src.height, 32f)
    val needBytes = Upscaler.estimatePeakBytes(src.width, src.height, dw, dh)
    val budget = Runtime.getRuntime().maxMemory() * 7L / 10L
    if (needBytes > budget) {
        return src to " · 内存不足，已保留原生 ${src.width}x${src.height}"
    }
    val up = runCatching { Upscaler.upscaleSuperTo(src, 32f) }
        .onFailure { Log.w("CameraX", "32MP 本地超分失败，保留原生", it) }
        .getOrNull()
    return if (up != null) {
        if (up !== src) src.recycle()
        up to " · 32MP(${up.width}x${up.height})"
    } else {
        src to " · 已保留原生 ${src.width}x${src.height}"
    }
}

private fun applyShotStyle(bitmap: Bitmap, style: CameraFilter): Bitmap = style.applyLocal(bitmap)

internal fun cropBitmap(bitmap: Bitmap, digitalZoom: Float): Bitmap {
    if (digitalZoom <= 1.001f) return bitmap
    val safeZoom = digitalZoom.coerceAtLeast(1f)
    val width = bitmap.width
    val height = bitmap.height
    val cropWidth = (width / safeZoom).roundToInt().coerceIn(1, width)
    val cropHeight = (height / safeZoom).roundToInt().coerceIn(1, height)
    val left = ((width - cropWidth) / 2).coerceAtLeast(0)
    val top = ((height - cropHeight) / 2).coerceAtLeast(0)
    return Bitmap.createBitmap(bitmap, left, top, cropWidth, cropHeight)
}
private fun fixOrientation(
    bitmap: Bitmap,
    path: String
): Bitmap {

    val exif = ExifInterface(path)

    val orientation = exif.getAttributeInt(
        ExifInterface.TAG_ORIENTATION,
        ExifInterface.ORIENTATION_NORMAL
    )

    val matrix = Matrix()

    when (orientation) {

        ExifInterface.ORIENTATION_ROTATE_90 -> {
            matrix.postRotate(90f)
        }

        ExifInterface.ORIENTATION_ROTATE_180 -> {
            matrix.postRotate(180f)
        }

        ExifInterface.ORIENTATION_ROTATE_270 -> {
            matrix.postRotate(270f)
        }

        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> {
            matrix.preScale(-1f, 1f)
        }

        ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
            matrix.preScale(1f, -1f)
        }

        else -> {
            return bitmap
        }
    }


    return Bitmap.createBitmap(
        bitmap,
        0,
        0,
        bitmap.width,
        bitmap.height,
        matrix,
        true
    )
}
/** FAST 和云端超分共用应用级保存任务，页面重建时继续处理已接收的照片。 */
private val photoSaveScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
private val fastSlots = kotlinx.coroutines.sync.Semaphore(4)
private val styleSaveSlots = kotlinx.coroutines.sync.Semaphore(2)
private val portraitSaveSlot = kotlinx.coroutines.sync.Semaphore(1)
private val styleSaveTurn = kotlinx.coroutines.sync.Semaphore(1)
private suspend fun <T> withStyleSaveTurn(queued: Boolean, save: suspend () -> T): T =
    if (queued) styleSaveTurn.withPermit { withContext(Dispatchers.IO) { save() } }
    else withContext(Dispatchers.IO) { save() }
private val fastSaveDispatcher = Dispatchers.IO.limitedParallelism(1)
private val burstDecodePermit = kotlinx.coroutines.sync.Semaphore(1)

private data class PortraitShotOptions(
    val focalLength: PortraitFocalLength,
    val aperture: PortraitAperture,
    val cropZoom: Float,
    val focus: PortraitPoint?,
    val aspect: AspectRatioSpec,
    val keepOriginal: Boolean,
    val cloud: Boolean,
    val cloudToken: String?
)

private suspend fun savePortraitShot(ctx: Context, file: File, options: PortraitShotOptions, takenAt: Long): String {
    fun saveSource() = saveJpegBytesReturningUri(ctx, file.readBytes(), "IMG_PORTRAIT", takenAt)

    val source = try {
        PortraitDepth.decode(file)
    } catch (e: Exception) {
        Log.w("Portrait", "无法解码成片，保留相机 JPEG", e)
        return if (saveSource() == null) "人像保存失败" else "人像原片已保存"
    } catch (e: OutOfMemoryError) {
        return if (saveSource() == null) "人像保存失败" else "人像原片已保存"
    }
    var focalCrop = source
    var photo = source
    try {
        focalCrop = cropBitmap(source, options.cropZoom)
        photo = options.aspect.cropBitmap(focalCrop)
        val matte = if (options.aperture.radiusFraction > 0f || options.cloud) {
            try {
                PortraitSegmenter().use { it.detect(photo) }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Log.w("Portrait", "人物分割失败，保留清晰成片", e)
                null
            }
        } else null
        val focusedPlane = matte?.focus(options.focus)
        val overlay = if (focusedPlane != null) PortraitDepth.overlay(photo, matte, options.aperture, focusedPlane) else null
        val exif = readShootingExif(file.absolutePath)
        val uri = if (overlay == null && photo === source) {
            saveSource()
        } else {
            // 裁切后的位图可能为只读。直接合成到原始尺寸，保留清晰平面的像素和拍摄 EXIF。
            val output = if (photo.isMutable || overlay == null) photo else photo.copy(Bitmap.Config.ARGB_8888, true)
            try {
                if (overlay != null) {
                    val bounds = android.graphics.Rect(0, 0, output.width, output.height)
                    android.graphics.Canvas(output).drawBitmap(overlay, null, bounds,
                        android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
                }
                saveBitmap(ctx, output, exif, "IMG_PORTRAIT", takenAt)
            } finally {
                overlay?.recycle()
                if (output !== photo) output.recycle()
            }
        } ?: return "人像保存失败"
        if (options.keepOriginal && photo !== source) {
            saveJpegBytesReturningUri(ctx, file.readBytes(), "IMG_PORTRAIT_ORIG", takenAt)
        }
        if (options.cloud && matte?.hasPerson == true) {
            if (options.cloudToken.isNullOrBlank() || options.cloudToken != ApiClient.tokenProvider()) {
                return "人像已保存 · 登录后可用云端精修"
            }
            val digest = runCatching {
                photoDigest(checkNotNull(ctx.contentResolver.openInputStream(android.net.Uri.parse(uri))))
            }.getOrNull()
            if (digest != null) {
                CloudCameraFilter.enqueuePortrait(
                    ctx, uri, matte, digest, options.cloudToken,
                    focalLength = options.focalLength,
                    aperture = options.aperture,
                    focusedPlane = focusedPlane.takeIf { overlay != null }
                )
                return "本地人像已保存 · 即梦精修排队中"
            }
        }
        return when {
            options.cloud && matte?.hasPerson != true -> "未识别到人物 · 清晰成片已保存"
            overlay == null && options.aperture.radiusFraction > 0f -> "人像已保存 · 当前画面未应用虚化"
            else -> "人像已保存 · ${options.aperture.label}"
        }
    } catch (oom: OutOfMemoryError) {
        Log.w("Portrait", "内存不足，保留相机 JPEG", oom)
        return if (saveSource() == null) "人像保存失败" else "人像原片已保存"
    } finally {
        if (photo !== focalCrop) photo.recycle()
        if (focalCrop !== source) focalCrop.recycle()
        source.recycle()
    }
}

/**
 * 50/200MP 模式：连拍 4 帧 → 筛选上传 → 服务端多帧融合 + ESPCN 放大 → 下载落盘。
 *
 * 为什么端侧只做"拍+传"：
 *   50MP 的 float32 累加器要 576MB，手机必 OOM。重计算放服务端
 *   （backend/app/services/multiframe.py + learned_sr.py）。
 *
 * 为什么下载用字节而不解码：
 *   6144x8192 的 ARGB_8888 位图要 201MB，解码即崩。服务端给的就是成品 JPEG。
 *
 */
private suspend fun captureHires50(
    ctx: android.content.Context,
    imageCapture: ImageCapture,
    lensId: String,
    rotationProvider: () -> Int,
    onStatus: (String) -> Unit,
    onAeAwbLock: (Boolean) -> Unit,
    onDisableAnr: (Boolean) -> Unit,
    targetMp: Int,
    remainingZoom: Float,
    aspect: AspectRatioSpec,
    style: CameraFilter,
    keepOriginal: Boolean,
    telemetryTracker: CaptureTelemetry.Tracker? = null,
    onFramesCaptured: () -> Unit,
) {
    val appCtx = ctx.applicationContext
    fun step(msg: String) {
        Log.i("Hires50", msg)
        onStatus(msg)
    }

    // 4 帧高速连拍：相比 6 帧大幅缩短手持曝光窗口，显著降低手抖微旋发糊与上传耗时
    val count = 4
    val files = ArrayList<File>(count)
    var reference: File? = null
    var originalSaved = false
    try {
        imageCapture.targetRotation = rotationProvider()

        // 先锁 AE/AWB 并关闭 HAL 硬件涂抹降噪，保留原生纹理高频供服务端仿射融合 + ESPCN 重建
        step("锁定曝光与高频采样...")
        onAeAwbLock(true)
        onDisableAnr(!DeviceBlacklistStore.isBroken(appCtx, "anr_off", lensId))
        try {
            delay(160)

            for (i in 0 until count) {
                step("高速连拍 ${i + 1}/$count")
                val f = File(appCtx.cacheDir, "hires_${System.currentTimeMillis()}_$i.jpg")
                files.add(f)
                val frameStart = System.currentTimeMillis()
                val ok = captureOnce(appCtx, imageCapture, f)
                if (!ok || f.length() == 0L) {
                    if (reference == null) error("未能采集首帧")
                    files.remove(f)
                    f.delete()
                    break
                }
                if (reference == null) {
                    reference = f
                    telemetryTracker?.markFirstFrame(android.os.SystemClock.elapsedRealtime())
                }
                Log.i("Hires50", "第 ${i + 1} 帧完成，用时 ${System.currentTimeMillis() - frameStart}ms")
                if (i < count - 1) delay(20)
            }
        } finally {
            onAeAwbLock(false)
            onDisableAnr(false)
        }
        onFramesCaptured()
        Log.i("Hires50", "连拍完成 ${files.size} 帧，开始端侧锐度筛选与并发上传")

        // 锐度优选 + 模糊帧剔除：最清晰帧排首位，明显糊帧 (< 55% 最高锐度) 直接舍弃（保底 ≥ 2 帧）
        val orderedFiles = withContext(Dispatchers.Default) {
            if (files.size <= 2) files
            else {
                val scored = files.map { f ->
                    val thumb = ImageIo.decodeSampled(f.absolutePath, maxEdge = 480)
                    val score = if (thumb != null) {
                        val px = IntArray(thumb.width * thumb.height)
                        thumb.getPixels(px, 0, thumb.width, 0, 0, thumb.width, thumb.height)
                        val s = SceneAnalyzer.estimateSharpness(px, thumb.width, thumb.height)
                        thumb.recycle()
                        s
                    } else 0f
                    f to score
                }.sortedByDescending { it.second }
                val bestScore = scored.firstOrNull()?.second ?: 0f
                val kept = scored.filterIndexed { idx, (_, s) ->
                    idx < 2 || bestScore <= 0f || s >= bestScore * 0.55f
                }.map { it.first }
                if (kept.size < scored.size) {
                    Log.i("Hires50", "端侧锐度筛选：保留 ${kept.size}/${scored.size} 帧（已剔除糊帧）")
                }
                kept
            }
        }

        val best = orderedFiles.first()
        reference = best
        if (keepOriginal && aspect != AspectRatioSpec.RATIO_4_3 && aspect != AspectRatioSpec.FULL) {
            originalSaved = withContext(Dispatchers.IO) {
                burstDecodePermit.withPermit {
                    saveJpegBytes(appCtx, burstFrameBytes(best, remainingZoom), "IMG_ORIG")
                }
            }
        }
        check(orderedFiles.size >= 2) { "连拍有效帧不足" }
        check(UserManager.isLoggedIn && !ApiClient.offlineCheck()) { "云端超分不可用" }
        check(!ApiClient.offlineCheck()) { "当前为离线模式" }
        check(orderedFiles.size >= 2) { "有效帧不足" }
        // 全尺寸裁切和滤镜逐帧执行，网络传输仍然并行。
        step("并发上传 ${orderedFiles.size} 帧...")
        val uploadedCount = java.util.concurrent.atomic.AtomicInteger(0)
        val urls = coroutineScope {
            orderedFiles.map { f ->
                async(Dispatchers.IO) {
                    val bytes = burstDecodePermit.withPermit {
                        burstFrameBytes(f, remainingZoom, aspect, filter = style)
                    }
                    val part = MultipartBody.Part.createFormData(
                        "file",
                        f.name,
                        bytes.toRequestBody("image/jpeg".toMediaType())
                    )
                    val res = ApiClient.api.uploadImage(file = part)
                    val done = uploadedCount.incrementAndGet()
                    withContext(Dispatchers.Main) { step("并发上传 $done/${orderedFiles.size}") }
                    res.url
                }
            }.awaitAll()
        }
        Log.i("Hires50", "并发上传完成 ${urls.size} 帧，提交异步任务 /api/ai/superres/jobs")

        step("已提交 ${targetMp}MP 异步超分任务，处理中…")
        val reqBody = AiSuperResRequest(image_urls = urls, target_mp = targetMp)
        val resp = try {
            val submitted = ApiClient.api.aiSuperResSubmit(body = reqBody)
            var current = submitted
            val deadline = System.currentTimeMillis() + 600_000L
            while (current.status == "queued" || current.status == "running") {
                val hint = current.message.ifBlank { "云端处理中…" }
                step("$hint (${current.progress}%)")
                if (System.currentTimeMillis() > deadline) {
                    throw IllegalStateException("异步超分轮询超时")
                }
                kotlinx.coroutines.delay(500L)
                current = ApiClient.api.aiSuperResJob(jobId = submitted.job_id)
            }
            if (current.status != "done" || current.result == null) {
                throw IllegalStateException(current.error.ifBlank { "服务端超分任务失败" })
            }
            current.result
        } catch (e: retrofit2.HttpException) {
            if (e.code() == 404 && e.response()?.raw()?.request?.url?.encodedPath?.endsWith("/superres/jobs") == true) {
                // 兼容旧版服务端：回退同步 /api/ai/superres
                step("云端融合中（${if (targetMp > 60) "约 120" else "约 90"} 秒，可切后台）...")
                ApiClient.api.aiSuperRes(body = reqBody)
            } else {
                throw e
            }
        }
        Log.i("Hires50", "融合返回 ${resp.width}x${resp.height} ${resp.megapixels}MP")
        check(resp.output_url.isNotBlank()) { "服务端没有返回图片" }
        step("下载 ${resp.width}x${resp.height}...")
        val out = withContext(Dispatchers.IO) { ApiClient.downloadBytes(resp.output_url) }
        check(out != null && out.isNotEmpty()) { "下载高像素图失败" }
        val savedHires = withContext(Dispatchers.IO) {
            saveJpegBytesReturningUri(appCtx, out, "IMG_${targetMp}MP").also { style.onSaved(appCtx, it) } != null
        }
        check(savedHires) { "写入相册失败" }
        val nowPub = android.os.SystemClock.elapsedRealtime()
        telemetryTracker?.markOpenable(nowPub, resp.width, resp.height)
        telemetryTracker?.markFinalPublish(nowPub, resp.width, resp.height)
        val done = "已保存 ${resp.width}x${resp.height}（${resp.megapixels}MP）"
        step(done)
        // 页面可能已经不在前台，补一条 Toast 让用户知道结果
        withContext(Dispatchers.Main) {
            android.widget.Toast.makeText(appCtx, done, android.widget.Toast.LENGTH_LONG).show()
        }
    } catch (e: Exception) {
        Log.e("Hires50", "${targetMp}MP 流程失败", e)
        val fallbackSaved = withContext(Dispatchers.IO) {
            val best = reference ?: return@withContext false
            val saved = runCatching {
                burstDecodePermit.withPermit {
                    val data = burstFrameBytes(best, remainingZoom, aspect, filter = style)
                    saveJpegBytesReturningUri(appCtx, data, "IMG_LOCAL").also { style.onSaved(appCtx, it) } != null
                }
            }.getOrDefault(false)
            saved || originalSaved || UltraHdrPipeline.saveUltraHdrFileDirect(appCtx, best, "IMG_ORIG") != null
        }
        val msg = if (fallbackSaved) "已保存原生照片 · ${targetMp}MP 超分未完成（${e.message?.take(28) ?: "回落本地"}）"
            else "${targetMp}MP 失败：${e.message?.take(48) ?: e.javaClass.simpleName}"
        if (fallbackSaved) {
            val nowFb = android.os.SystemClock.elapsedRealtime()
            telemetryTracker?.markOpenable(nowFb)
            telemetryTracker?.markFinalPublish(nowFb)
        } else {
            telemetryTracker?.markAnomaly(CaptureAnomaly.CAMERA_ERROR)
        }
        onStatus(msg)
        withContext(Dispatchers.Main) {
            android.widget.Toast.makeText(appCtx, msg, android.widget.Toast.LENGTH_LONG).show()
        }
    } finally {
        files.forEach { runCatching { it.delete() } }
    }
}

private val BURST_CAPTURE_EXECUTOR: java.util.concurrent.ExecutorService =
    java.util.concurrent.Executors.newFixedThreadPool(2) { r ->
        Thread(r, "BurstCaptureIO").apply { isDaemon = true }
    }

/**
 * 零临时文件内存直采单帧 JPEG 字节（后台线程直接回调，不切主线程、不落 cache 盘），
 * 专供长按高速连拍使用，配合 3 槽流水线可将单帧间隔压到硬件极限。
 */
private suspend fun captureBurstJpegBytes(
    imageCapture: ImageCapture
): Burst30Controller.CapturedRawJpeg? = suspendCancellableCoroutine { cont ->
    imageCapture.takePicture(
        BURST_CAPTURE_EXECUTOR,
        object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: androidx.camera.core.ImageProxy) {
                try {
                    val rot = image.imageInfo.rotationDegrees
                    val buf = image.planes[0].buffer
                    buf.rewind()
                    val bytes = ByteArray(buf.remaining())
                    buf.get(bytes)
                    if (cont.isActive) {
                        cont.resume(Burst30Controller.CapturedRawJpeg(bytes, rot))
                    }
                } catch (e: Exception) {
                    Log.w("Burst30", "提取内存 JPEG 失败: ${e.message}")
                    if (cont.isActive) cont.resume(null)
                } finally {
                    image.close()
                }
            }

            override fun onError(exception: ImageCaptureException) {
                Log.w("Burst30", "连拍帧捕获失败: ${exception.message}")
                if (cont.isActive) cont.resume(null)
            }
        }
    )
}

/**
 * 内存直通连拍单帧保存器：
 *  - 默认无裁切/无滤镜场景直接把 JPEG 字节写入 MediaStore（~6ms，零 Bitmap 解码、零临时文件）；
 *  - 有数字变焦/画幅裁切时直接从内存字节流解码处理后落盘。
 */
private fun processBurstJpegItem(
    ctx: Context,
    item: Burst30FrameItem,
    digitalZoom: Float,
    aspectSpec: AspectRatioSpec,
    keepOriginal: Boolean,
    iso: String,
    shutter: String,
    namePrefix: String
): Boolean {
    return try {
        val directPass = digitalZoom <= 1.001f &&
            (aspectSpec == AspectRatioSpec.RATIO_4_3 || aspectSpec == AspectRatioSpec.FULL)
        if (directPass) {
            return saveJpegBytesReturningUri(ctx, item.jpegBytes, namePrefix, item.capturedWallMs) != null
        }

        val opts = android.graphics.BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
        val decoded = android.graphics.BitmapFactory.decodeByteArray(item.jpegBytes, 0, item.jpegBytes.size, opts)
            ?: return false
        val exifOri = runCatching {
            androidx.exifinterface.media.ExifInterface(java.io.ByteArrayInputStream(item.jpegBytes))
                .getAttributeInt(
                    androidx.exifinterface.media.ExifInterface.TAG_ORIENTATION,
                    androidx.exifinterface.media.ExifInterface.ORIENTATION_NORMAL
                )
        }.getOrDefault(androidx.exifinterface.media.ExifInterface.ORIENTATION_NORMAL)
        val rotDeg = when (exifOri) {
            androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90
            androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180
            androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
        }
        val oriented = if (rotDeg != 0) {
            val m = android.graphics.Matrix().apply { postRotate(rotDeg.toFloat()) }
            Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, m, true).also {
                if (it !== decoded) decoded.recycle()
            }
        } else decoded

        val zoomed = cropBitmap(oriented, digitalZoom)
        if (zoomed !== oriented) oriented.recycle()
        val shotExif = mutableMapOf<String, String>().apply {
            if (iso != "AUTO") put("iso", iso)
            if (shutter != "AUTO") {
                shutterNanos(shutter).takeIf { it > 0L }?.let {
                    put("shutterSeconds", (it / 1_000_000_000.0).toString())
                }
            }
        }
        val cropped = aspectSpec.cropBitmap(zoomed)
        if (keepOriginal && cropped !== zoomed) {
            saveBitmap(ctx, zoomed, shotExif, namePrefix = "${namePrefix}_ORIG", takenAtMs = item.capturedWallMs)
        }
        if (cropped !== zoomed) zoomed.recycle()
        val uri = saveBitmap(ctx, cropped, shotExif, namePrefix = namePrefix, takenAtMs = item.capturedWallMs)
        cropped.recycle()
        uri != null
    } catch (e: Exception) {
        Log.e("Burst30", "保存连拍帧失败", e)
        false
    }
}

/** 拍一张到指定文件，用协程等待结果。 */
private suspend fun captureOnce(
    ctx: android.content.Context,
    imageCapture: ImageCapture,
    file: File,
): Boolean = suspendCancellableCoroutine { cont ->
    val opts = ImageCapture.OutputFileOptions.Builder(file).build()
    imageCapture.takePicture(
        opts,
        ContextCompat.getMainExecutor(ctx),
        object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(results: ImageCapture.OutputFileResults) {
                if (cont.isActive) cont.resume(true)
            }

            override fun onError(exception: ImageCaptureException) {
                Log.e("CameraX", "连拍单帧失败", exception)
                if (cont.isActive) cont.resume(false)
            }
        }
    )
}

/**
 * 直接把 JPEG 字节写进相册 —— 不经过 Bitmap。
 *
 * 为什么不用 saveBitmap：50MP（6144x8192）解码成 ARGB_8888 要 201MB，
 * 手机上必然 OOM。服务端已经给了成品 JPEG，原样落盘即可。
 */
private fun saveJpegBytes(
    ctx: android.content.Context,
    bytes: ByteArray,
    namePrefix: String = "IMG_HIRES"
): Boolean = saveJpegBytesReturningUri(ctx, bytes, namePrefix) != null

internal fun saveJpegBytesReturningUri(
    ctx: android.content.Context,
    bytes: ByteArray,
    namePrefix: String = "IMG_HIRES",
    takenAtMs: Long = 0L
): String? {
    return try {
        val isQ = Build.VERSION.SDK_INT > Build.VERSION_CODES.P
        val ts = if (takenAtMs > 0L) takenAtMs else System.currentTimeMillis()
        val values = ContentValues().apply {
            put(
                MediaStore.MediaColumns.DISPLAY_NAME,
                "${namePrefix}_${ts}.jpg"
            )
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            if (takenAtMs > 0L) {
                put(MediaStore.Images.Media.DATE_TAKEN, takenAtMs)
            }
            if (isQ) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/BlackWhite")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }
        val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: return null
        try {
            ctx.contentResolver.openOutputStream(uri)?.use { stream ->
                stream.write(bytes)
            } ?: error("无法打开相册输出流")
        } catch (e: Exception) {
            Log.e("CameraX", "写入 JPEG 失败，回滚占位行", e)
            runCatching { ctx.contentResolver.delete(uri, null, null) }
            return null
        }
        if (isQ) {
            ctx.contentResolver.update(
                uri,
                ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                null,
                null
            )
        }
        if (!namePrefix.startsWith("SCAN_")) PhotoLabels.enqueue(ctx, uri)
        uri.toString()
    } catch (e: Exception) {
        Log.e("CameraX", "保存 JPEG 失败", e)
        null
    }
}

/**
 * 把拍摄参数写回刚保存的 JPEG。
 *
 * Bitmap.compress 只产出像素，不产出任何元数据；不补这一步，
 * 成片在任何看图软件里都显示「无参数」。
 */
/**
 * 把拍摄参数写进一个**普通文件**（缓存目录里的 JPEG）。
 *
 * 为什么不在 MediaStore 的 Uri 上原地改：ExifInterface.saveAttributes() 需要
 * 重写整个文件，通过 content provider 的 fd 做这件事在部分机型上会失败，
 * 更糟的是可能留下截断的 JPEG（相册里点开是坏的）。改成先落临时文件、
 * 在这里补 EXIF、最后整体拷进相册，任何一步失败都不会污染相册。
 *
 * @return 是否写入成功；失败不影响图片本身
 */
private fun writeExifToPath(path: String, exif: Map<String, String>): Boolean {
    if (exif.isEmpty()) return true
    return try {
        val e = android.media.ExifInterface(path)

        exif["aperture"]?.removePrefix("f/")?.toDoubleOrNull()
            ?.let { e.setAttribute(android.media.ExifInterface.TAG_F_NUMBER, it.toString()) }

        exif["shutterSeconds"]?.toDoubleOrNull()
            ?.let { e.setAttribute(android.media.ExifInterface.TAG_EXPOSURE_TIME, it.toString()) }

        exif["iso"]?.toIntOrNull()
            ?.let { e.setAttribute("PhotographicSensitivity", it.toString()) }

        exif["focalMm"]?.toDoubleOrNull()
            ?.let { e.setAttribute(android.media.ExifInterface.TAG_FOCAL_LENGTH, "$it/1") }

        e.setAttribute(android.media.ExifInterface.TAG_MAKE, android.os.Build.MANUFACTURER ?: "")
        e.setAttribute(android.media.ExifInterface.TAG_MODEL, android.os.Build.MODEL ?: "")
        e.setAttribute(
            android.media.ExifInterface.TAG_DATETIME_ORIGINAL,
            java.text.SimpleDateFormat("yyyy:MM:dd HH:mm:ss", java.util.Locale.US)
                .format(java.util.Date())
        )
        e.setAttribute(android.media.ExifInterface.TAG_SOFTWARE, "留白 MPfor200")

        // GPS：有坐标就一并写进去，外部相册也能看到拍摄地
        exif["lat"]?.toDoubleOrNull()?.let { lat ->
            exif["lon"]?.toDoubleOrNull()?.let { lon ->
                if (lat != 0.0 || lon != 0.0) {
                    e.setAttribute(android.media.ExifInterface.TAG_GPS_LATITUDE, decimalToDms(lat))
                    e.setAttribute(android.media.ExifInterface.TAG_GPS_LATITUDE_REF, if (lat >= 0) "N" else "S")
                    e.setAttribute(android.media.ExifInterface.TAG_GPS_LONGITUDE, decimalToDms(lon))
                    e.setAttribute(android.media.ExifInterface.TAG_GPS_LONGITUDE_REF, if (lon >= 0) "E" else "W")
                }
            }
        }

        e.saveAttributes()
        true
    } catch (e: Exception) {
        Log.w("CameraX", "写入拍摄参数失败", e)
        false
    }
}

/** 十进制度数 → EXIF 的 度/分/秒 字符串 */
private fun decimalToDms(value: Double): String {
    val abs = kotlin.math.abs(value)
    val deg = abs.toInt()
    val minFloat = (abs - deg) * 60
    val min = minFloat.toInt()
    val sec = (minFloat - min) * 60
    return "$deg/1,$min/1,${String.format(java.util.Locale.US, "%.4f", sec)}/1"
}

/** 从 CameraX 落盘的原始 JPEG 里读拍摄参数（HAL 会写真实的 3A 结果） */
private fun readShootingExif(path: String): Map<String, String> {
    return try {
        val e = android.media.ExifInterface(path)
        val out = mutableMapOf<String, String>()
        e.getAttribute(android.media.ExifInterface.TAG_F_NUMBER)?.let { out["aperture"] = it }
        e.getAttribute(android.media.ExifInterface.TAG_EXPOSURE_TIME)?.let { out["shutterSeconds"] = it }
        (e.getAttribute("PhotographicSensitivity")
            ?: e.getAttribute("ISOSpeed"))
            ?.let { out["iso"] = it }
        e.getAttribute(android.media.ExifInterface.TAG_FOCAL_LENGTH)?.let { raw ->
            val mm = if (raw.contains("/")) {
                raw.split("/").let { p -> p.getOrNull(0)?.toDoubleOrNull()?.div(p.getOrNull(1)?.toDoubleOrNull() ?: 1.0) }
            } else raw.toDoubleOrNull()
            mm?.let { out["focalMm"] = it.toString() }
        }
        out
    } catch (e: Exception) {
        Log.w("CameraX", "读取原始 EXIF 失败", e)
        emptyMap()
    }
}

/**
 * 保存一张成片到相册。
 *
 * 事务式写入，任何一步失败都不会在相册里留下半张图：
 *   1. 先压到缓存目录的临时文件（普通文件，可 seek，便于写 EXIF）；
 *   2. 在临时文件上补拍摄参数；
 *   3. 以 IS_PENDING 占位插入 MediaStore，整文件拷进去，最后才置为可见；
 *   4. 中途抛异常就删掉占位行。
 *
 * 旧实现是「先 insert 再直接往 outputStream 压」+「通过 content fd 原地改 EXIF」，
 * 一旦压缩或改 EXIF 中途失败，相册里就会留下 0 字节/截断的条目，
 * 表现出来就是「拍了但相册里存不下来」。
 */
private fun saveBitmap(
    ctx: android.content.Context,
    bitmap: Bitmap,
    exif: Map<String, String> = emptyMap(),
    namePrefix: String = "IMG",
    takenAtMs: Long = 0L,
    onVerifiedAlbumSave: ((AlbumSaveProof) -> Unit)? = null,
    albumProofCurrent: () -> Boolean = { false }
): String? {
    val ts = if (takenAtMs > 0L) takenAtMs else System.currentTimeMillis()
    val tmp = java.io.File(ctx.cacheDir, "shot_${ts}_${System.nanoTime() and 0xFFFF}.jpg")
    var inserted: android.net.Uri? = null
    return try {
        java.io.FileOutputStream(tmp).use { out ->
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)) {
                Log.e("Save", "JPEG 编码失败：Bitmap.compress 返回 false")
                return null
            }
        }
        if (tmp.length() <= 0L) {
            Log.e("Save", "JPEG 编码结果为空")
            return null
        }
        if (exif.isNotEmpty() && !writeExifToPath(tmp.absolutePath, exif)) {
            Log.w("Save", "拍摄参数写入失败，图片照常保存")
        }
        val witness = if (onVerifiedAlbumSave != null && albumProofCurrent()) runCatching {
            LocalAlbumSaveVerification.fingerprintCacheJpeg(ctx,tmp,bitmap.width,bitmap.height,albumProofCurrent)
        }.getOrNull() else null

        val isQ = Build.VERSION.SDK_INT > Build.VERSION_CODES.P
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "${namePrefix}_${ts}.jpg")
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            if (takenAtMs > 0L) {
                put(MediaStore.Images.Media.DATE_TAKEN, takenAtMs)
            }
            if (isQ) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/BlackWhite")
                // 写完之前对相册不可见，避免出现半张图
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }
        inserted = ctx.contentResolver.insert(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            values
        )
        val uri = inserted ?: run {
            Log.e("Save", "插入 MediaStore 失败")
            return null
        }
        ctx.contentResolver.openOutputStream(uri)?.use { out ->
            tmp.inputStream().use { it.copyTo(out, 64 * 1024) }
        } ?: error("打开相册输出流失败")
        val finalized = if (isQ) {
            ctx.contentResolver.update(
                uri,
                ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                null,
                null
            ) == 1
        } else false
        PhotoLabels.enqueue(ctx, uri)
        if (finalized && witness != null && onVerifiedAlbumSave != null && albumProofCurrent()) {
            runCatching {
                LocalAlbumSaveVerification.verifyVisible(ctx,uri.toString(),witness,albumProofCurrent)
                    ?.let(onVerifiedAlbumSave)
            }
        }
        uri.toString()
    } catch (e: Exception) {
        Log.e("Save", "保存失败", e)
        // 回滚：别在相册里留下占位/半成品
        runCatching { inserted?.let { ctx.contentResolver.delete(it, null, null) } }
        null
    } finally {
        runCatching { tmp.delete() }
    }
}

// ==================== GPS 定位 ====================
// 无 ACCESS_FINE_LOCATION 权限时跳过 GPS，返回 null（发布时经纬度为 0.0）
@SuppressLint("MissingPermission")
/** 获取 GPS 坐标：先用 lastKnown，没有则请求一次更新（等待最多3秒） */
private fun getLastKnownLocation(ctx: android.content.Context): Pair<Double, Double>? {
    if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION)
        != PackageManager.PERMISSION_GRANTED
    ) {
        return null
    }
    return try {
        val lm = ctx.getSystemService(android.content.Context.LOCATION_SERVICE) as LocationManager
        // 先尝试 lastKnown
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        for (p in providers) {
            val loc = try { lm.getLastKnownLocation(p) } catch (_: Exception) { null }
            if (loc != null) return loc.latitude to loc.longitude
        }
        // lastKnown 为空，请求一次位置更新（阻塞等待3秒）
        val latch = java.util.concurrent.CountDownLatch(1)
        var result: Pair<Double, Double>? = null
        val listener = object : android.location.LocationListener {
            override fun onLocationChanged(location: android.location.Location) {
                result = location.latitude to location.longitude
                latch.countDown()
            }
            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {}
        }
        for (p in providers) {
            try {
                lm.requestSingleUpdate(p, listener, ctx.mainLooper)
            } catch (_: Exception) {}
        }
        latch.await(3, java.util.concurrent.TimeUnit.SECONDS)
        result
    } catch (e: Exception) {
        Log.e("SmartPipeline", "获取 GPS 失败", e)
        null
    }
}

/** 反向地理编码：经纬度 → 地名 */
private fun reverseGeocode(ctx: android.content.Context, lat: Double, lon: Double): String {
    return try {
        val geocoder = android.location.Geocoder(ctx, java.util.Locale.getDefault())
        @Suppress("DEPRECATION")
        val addresses = geocoder.getFromLocation(lat, lon, 1)
        if (!addresses.isNullOrEmpty()) {
            val addr = addresses[0]
            // 优先取更精确的层级：地址行 > 区县 > 城市
            addr.thoroughfare ?: addr.subLocality ?: addr.locality ?: addr.adminArea ?: ""
        } else ""
    } catch (e: Exception) {
        Log.e("SmartPipeline", "反向地理编码失败", e)
        ""
    }
}
@Composable
private fun CompositionGuides(activeModes: Set<String>) {
    val enabled = activeModes.isNotEmpty()
    val overlay = rememberPalette(dark = true)
    val cornerColor = overlay.textSecondary.copy(0.35f)
    // 叠加多层构图线时略微降低线条透明度，保证画面通透不杂乱
    val layerFactor = if (activeModes.size >= 2) 0.80f else 1.0f
    val guideColor = if (enabled) Color.White.copy(0.55f * layerFactor) else Color.White.copy(0.10f)
    val accentColor = if (enabled) overlay.accent.copy(0.72f * layerFactor) else Color.White.copy(0.08f)
    // 水平仪传感器数据（仅当叠加集合包含 "level" 时注册传感器）
    val pitchRoll = remember { mutableStateOf(Pair(0f, 0f)) }
    if ("level" in activeModes) {
        LevelSensorEffect(pitchRoll)
    }
    Canvas(
        Modifier
            .fillMaxSize()
            .padding(4.dp)
    ) {
        val w = 2f
        val l = 28f
        // 四角标记（始终显示）
        drawLine(cornerColor, Offset(0f, 0f), Offset(l, 0f), w)
        drawLine(cornerColor, Offset(0f, 0f), Offset(0f, l), w)
        drawLine(cornerColor, Offset(size.width, 0f), Offset(size.width - l, 0f), w)
        drawLine(cornerColor, Offset(size.width, 0f), Offset(size.width, l), w)
        drawLine(cornerColor, Offset(0f, size.height), Offset(l, size.height), w)
        drawLine(cornerColor, Offset(0f, size.height), Offset(0f, size.height - l), w)
        drawLine(cornerColor, Offset(size.width, size.height), Offset(size.width - l, size.height), w)
        drawLine(cornerColor, Offset(size.width, size.height), Offset(size.width, size.height - l), w)

        if (!enabled) return@Canvas

        if ("thirds" in activeModes) {
            val g = guideColor
            val gw = 1.2f
            drawLine(g, Offset(size.width / 3, 0f), Offset(size.width / 3, size.height), gw)
            drawLine(g, Offset(size.width * 2 / 3, 0f), Offset(size.width * 2 / 3, size.height), gw)
            drawLine(g, Offset(0f, size.height / 3), Offset(size.width, size.height / 3), gw)
            drawLine(g, Offset(0f, size.height * 2 / 3), Offset(size.width, size.height * 2 / 3), gw)
            val r = 7f
            listOf(
                Offset(size.width / 3, size.height / 3),
                Offset(size.width * 2 / 3, size.height / 3),
                Offset(size.width / 3, size.height * 2 / 3),
                Offset(size.width * 2 / 3, size.height * 2 / 3)
            ).forEach { pt ->
                drawCircle(accentColor, r, pt)
                drawCircle(Color.White.copy(0.8f), 2.8f, pt)
            }
        }
        if ("golden" in activeModes) {
            val g = guideColor
            val gw = 1.2f
            drawLine(g, Offset(size.width * 0.382f, 0f), Offset(size.width * 0.382f, size.height), gw)
            drawLine(g, Offset(size.width * 0.618f, 0f), Offset(size.width * 0.618f, size.height), gw)
            drawLine(g, Offset(0f, size.height * 0.382f), Offset(size.width, size.height * 0.382f), gw)
            drawLine(g, Offset(0f, size.height * 0.618f), Offset(size.width, size.height * 0.618f), gw)
            drawArc(
                color = accentColor, startAngle = 180f, sweepAngle = 90f, useCenter = false,
                topLeft = Offset(size.width * 0.618f - size.height * 0.382f, 0f),
                size = androidx.compose.ui.geometry.Size(size.height * 0.382f * 2, size.height * 0.382f * 2),
                style = androidx.compose.ui.graphics.drawscope.Stroke(2f)
            )
            drawArc(
                color = accentColor, startAngle = 90f, sweepAngle = 90f, useCenter = false,
                topLeft = Offset(size.width * 0.382f, size.height * 0.382f),
                size = androidx.compose.ui.geometry.Size(size.height * 0.236f * 2, size.height * 0.236f * 2),
                style = androidx.compose.ui.graphics.drawscope.Stroke(2f)
            )
            drawCircle(accentColor, 9f, Offset(size.width * 0.618f, size.height * 0.382f))
            drawCircle(Color.White.copy(0.9f), 3.6f, Offset(size.width * 0.618f, size.height * 0.382f))
        }
        if ("diagonal" in activeModes) {
            val g = guideColor
            drawLine(g, Offset(0f, 0f), Offset(size.width, size.height), 1.4f)
            drawLine(g, Offset(size.width, 0f), Offset(0f, size.height), 1.4f)
            val tri = accentColor
            drawLine(tri, Offset(0f, 0f), Offset(size.width * 0.28f, 0f), 2.5f)
            drawLine(tri, Offset(0f, 0f), Offset(0f, size.height * 0.28f), 2.5f)
            drawLine(tri, Offset(size.width, size.height), Offset(size.width * 0.72f, size.height), 2.5f)
            drawLine(tri, Offset(size.width, size.height), Offset(size.width, size.height * 0.72f), 2.5f)
        }
        if ("center" in activeModes) {
            val g = guideColor
            drawLine(g, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), 1.2f)
            drawLine(g, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 1.2f)
            drawCircle(accentColor, 22f, Offset(size.width / 2, size.height / 2), style = androidx.compose.ui.graphics.drawscope.Stroke(1.6f))
            drawCircle(accentColor, 4.5f, Offset(size.width / 2, size.height / 2))
            val rw = size.width * 0.6f
            val rh = size.height * 0.6f
            drawRect(accentColor, topLeft = Offset((size.width - rw) / 2, (size.height - rh) / 2),
                size = androidx.compose.ui.geometry.Size(rw, rh), style = androidx.compose.ui.graphics.drawscope.Stroke(1.4f))
        }
        if ("level" in activeModes) {
            // 竖屏手持校准后的真实姿态水平仪（roll=左右地平线倾角，pitch=前后俯仰角，竖直拿稳时趋近 0°）
            val (pitch, roll) = pitchRoll.value
            val levelY = size.height / 2 + (pitch * 3f).coerceIn(-size.height * 0.28f, size.height * 0.28f)
            val levelX = size.width / 2 + (roll * 3f).coerceIn(-size.width * 0.28f, size.width * 0.28f)
            val isLevel = abs(roll) < 1.8f
            val lineColor = if (isLevel) overlay.success.copy(0.90f) else Color(0xFFFFD60A).copy(0.88f)
            val tiltDy = (kotlin.math.tan(Math.toRadians(roll.coerceIn(-35f, 35f).toDouble())).toFloat() * size.width * 0.36f)
                .coerceIn(-size.height * 0.35f, size.height * 0.35f)
            drawLine(lineColor, Offset(size.width * 0.14f, levelY - tiltDy), Offset(size.width * 0.86f, levelY + tiltDy), 2.4f)
            for (i in 1..7) {
                val x = size.width * 0.14f + (size.width * 0.72f) * i / 8
                val tickH = if (i == 4) 16f else 9f
                drawLine(guideColor, Offset(x, size.height / 2 - tickH), Offset(x, size.height / 2 + tickH), 1.2f)
            }
            drawLine(lineColor, Offset(size.width / 2 - 14, size.height / 2), Offset(size.width / 2 + 14, size.height / 2), 2.2f)
            drawLine(lineColor, Offset(size.width / 2, size.height / 2 - 14), Offset(size.width / 2, size.height / 2 + 14), 2.2f)
            drawCircle(lineColor, 7f, Offset(levelX, levelY))
            drawCircle(Color.White.copy(0.9f), 2.8f, Offset(levelX, levelY))
            if (isLevel) {
                drawCircle(overlay.success.copy(0.16f), 34f, Offset(size.width / 2, size.height / 2))
            }
        }
    }
}

@Composable
private fun LevelSensorEffect(pitchRoll: androidx.compose.runtime.MutableState<Pair<Float, Float>>) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    DisposableEffect(Unit) {
        val sensorManager = ctx.getSystemService(Context.SENSOR_SERVICE) as android.hardware.SensorManager
        val sensor = sensorManager.getDefaultSensor(android.hardware.Sensor.TYPE_ACCELEROMETER)
        var emaPitch = 0f
        var emaRoll = 0f
        val listener = object : android.hardware.SensorEventListener {
            override fun onSensorChanged(event: android.hardware.SensorEvent) {
                val x = event.values[0].toDouble()
                val y = event.values[1].toDouble()
                val z = event.values[2].toDouble()
                // 竖屏拍照姿态：重力主要沿 +Y，roll = 左右歪斜角，pitch = 前后俯仰角（拿正时均趋近 0°）
                val roll = Math.toDegrees(kotlin.math.atan2(x, kotlin.math.hypot(y, 0.001))).toFloat()
                val pitch = Math.toDegrees(kotlin.math.atan2(z, kotlin.math.hypot(x, y))).toFloat()
                emaRoll = emaRoll * 0.78f + roll * 0.22f
                emaPitch = emaPitch * 0.78f + pitch * 0.22f
                pitchRoll.value = Pair(emaPitch, emaRoll)
            }
            override fun onAccuracyChanged(sensor: android.hardware.Sensor?, accuracy: Int) {}
        }
        sensor?.let {
            sensorManager.registerListener(listener, it, android.hardware.SensorManager.SENSOR_DELAY_UI)
        }
        onDispose {
            sensorManager.unregisterListener(listener)
        }
    }
}
/** 稳定后锁定建议框，跟踪主体相对移动，映射到与分析帧相同的 3:4 取景区。 */
@Composable
internal fun BoxScope.PortraitControls(
    guide: GuideState, hasPose: Boolean, onChangePose: () -> Unit, onRestart: () -> Unit,
    bottomInset: Dp = 10.dp
) {
    val accent = rememberPalette(dark = true).accent
    val hint = when (guide.stage) {
        GuideStage.SCANNING -> "稳住手机，正在识别场景"
        GuideStage.REVIEWING -> "正在推荐动作和站位…"
        GuideStage.LOW_DETAIL -> "画面细节不足，请对准人物或地面"
        GuideStage.UNAVAILABLE -> "暂时无法识别，可直接拍摄"
        GuideStage.LOST -> "请转回原场景，或重新推荐"
        else -> if (guide.scene == null && guide.people == null) "未确认可站立的地面，请让人物入镜" else null
    }
    // 原始站位决定控件布局，跟踪过程不反复换边。低处的鞋底留在两个按钮之间。
    val site = guide.recommendation?.ground
    val roomAbove = site != null && site.feetY > 0.80f && site.feetY - site.height >= 0.3f
    val dock = if (roomAbove) Modifier.align(Alignment.TopCenter).padding(top = 74.dp)
        else Modifier.align(Alignment.BottomCenter).padding(bottom = bottomInset)
    Column(dock.fillMaxWidth().padding(horizontal = 8.dp).testTag("portraitControls")) {
        val chip = Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.62f))
        if (hint != null) Text(hint, color = Color.White, fontSize = 12.sp,
            modifier = chip.padding(horizontal = 12.dp, vertical = 7.dp))
        if (hasPose) {
            if (hint != null) Spacer(Modifier.height(5.dp))
            val left = (guide.recommendation?.x ?: 0.5f) < 0.48f
            Box(Modifier.fillMaxWidth()) {
                Text("动作不满意？换一个", color = accent, fontSize = 12.sp,
                    modifier = Modifier.align(if (left) Alignment.CenterEnd else Alignment.CenterStart)
                        .then(chip).testTag("changePose").clickable(onClick = onChangePose)
                        .padding(horizontal = 9.dp, vertical = 11.dp))
                Text("重新推荐", color = Color.White, fontSize = 12.sp,
                    modifier = Modifier.align(if (left) Alignment.CenterStart else Alignment.CenterEnd)
                        .then(chip).clickable(onClick = onRestart).padding(horizontal = 9.dp, vertical = 11.dp))
            }
        }
    }
}

@Composable
private fun CoachOverlay(
    guide: GuideState,
    currentZoom: Float,
    aspect: Float,
    bottomInset: Dp,
    showInlineStatus: Boolean = true,
    onRecompose: () -> Unit
) {
    val report = guide.report
    val plan = guide.plan
    val stage = guide.stage
    val overlay = rememberPalette(dark = true)
    val accent = overlay.accent
    val ok = overlay.success
    val aligned = guide.aligned
    val marker = guide.marker
    val scanning = stage == GuideStage.SCANNING
    val boxAlpha by animateFloatAsState(if (aligned) 1f else 0f, tween(180), label = "boxAlpha")
    // 首帧直接出现在真实坐标，再对后续定位插值，避免从左上角飞入。
    val markerX = marker?.let { animateFloatAsState(it.first, tween(95), label = "markerX").value }
    val markerY = marker?.let { animateFloatAsState(it.second, tween(95), label = "markerY").value }

    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.align(Alignment.Center).aspectRatio(aspect)) {
            if (aligned && plan != null) {
                val side = (currentZoom / plan.targetZoom).coerceIn(0f, 1f)
                val l = size.width * (1f - side) / 2
                val t = size.height * (1f - side) / 2
                val r = size.width - l
                val b = size.height - t
                val dim = Color.Black.copy(alpha = 0.26f * boxAlpha)
                drawRect(dim, Offset.Zero, androidx.compose.ui.geometry.Size(size.width, t))
                drawRect(dim, Offset(0f, b), androidx.compose.ui.geometry.Size(size.width, t))
                drawRect(dim, Offset(0f, t), androidx.compose.ui.geometry.Size(l, b - t))
                drawRect(dim, Offset(r, t), androidx.compose.ui.geometry.Size(l, b - t))
                drawRect(
                    ok.copy(alpha = boxAlpha), Offset(l, t), androidx.compose.ui.geometry.Size(r - l, b - t),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(2.5f)
                )
            }
            if (markerX != null && markerY != null) {
                val targetCx = markerX * size.width
                val targetCy = markerY * size.height
                val screenCx = size.width / 2f
                val screenCy = size.height / 2f
                val ringRadius = minOf(size.width, size.height) * 0.055f
                val ringColor = if (aligned) ok else accent
                val outline = Color.Black.copy(alpha = 0.48f)
                // 跟踪时先标出即将放大的具体区域。重合后由收边动画接管。
                if (stage == GuideStage.TRACKING && plan != null) {
                    val halfW = size.width * plan.crop.width / 2
                    val halfH = size.height * plan.crop.height / 2
                    val length = minOf(halfW, halfH) * 0.16f
                    for (sx in listOf(-1f, 1f)) for (sy in listOf(-1f, 1f)) {
                        val corner = Offset(targetCx + sx * halfW, targetCy + sy * halfH)
                        val right = corner - Offset(sx * length, 0f)
                        val down = corner - Offset(0f, sy * length)
                        drawLine(outline, corner, right, strokeWidth = 3.dp.toPx())
                        drawLine(outline, corner, down, strokeWidth = 3.dp.toPx())
                        drawLine(accent, corner, right, strokeWidth = 1.6.dp.toPx())
                        drawLine(accent, corner, down, strokeWidth = 1.6.dp.toPx())
                    }
                }
                drawCircle(outline, ringRadius, Offset(screenCx, screenCy), style = androidx.compose.ui.graphics.drawscope.Stroke(2.3.dp.toPx()))
                drawCircle(outline, ringRadius, Offset(targetCx, targetCy), style = androidx.compose.ui.graphics.drawscope.Stroke(2.3.dp.toPx()))

                // 屏幕中心圈（固定不动）
                drawCircle(
                    color = Color.White.copy(alpha = if (aligned) 0.95f else 0.82f),
                    radius = ringRadius,
                    center = Offset(screenCx, screenCy),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(1.2.dp.toPx())
                )
                // AI 框中心圈（跟着内容走）
                drawCircle(
                    color = ringColor,
                    radius = ringRadius,
                    center = Offset(targetCx, targetCy),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(1.6.dp.toPx())
                )
                drawCircle(ringColor, radius = 3f, center = Offset(targetCx, targetCy))

                // 连接两个圈心的虚线路径 + 箭头（指向 AI 圈，即"往这边移"）
                val ddx = targetCx - screenCx
                val ddy = targetCy - screenCy
                val dist = kotlin.math.hypot(ddx.toDouble(), ddy.toDouble()).toFloat()
                if (!aligned && dist > ringRadius * 1.4f) {
                    val ux = ddx / dist
                    val uy = ddy / dist
                    val fromX = screenCx + ux * ringRadius
                    val fromY = screenCy + uy * ringRadius
                    val toX = targetCx - ux * ringRadius
                    val toY = targetCy - uy * ringRadius
                    val len = kotlin.math.hypot((toX - fromX).toDouble(), (toY - fromY).toDouble()).toFloat()
                    val segments = (len / 18f).toInt().coerceIn(2, 40)
                    for (i in 0 until segments) {
                        if (i % 2 != 0) continue
                        val f0 = i / segments.toFloat()
                        val f1 = (i + 1) / segments.toFloat()
                        drawLine(
                            ringColor.copy(alpha = 0.95f),
                            Offset(fromX + (toX - fromX) * f0, fromY + (toY - fromY) * f0),
                            Offset(fromX + (toX - fromX) * f1, fromY + (toY - fromY) * f1),
                            strokeWidth = 2.5f
                        )
                    }
                    val head = 12f
                    drawLine(ringColor, Offset(toX, toY),
                        Offset(toX - ux * head - uy * head * 0.6f, toY - uy * head + ux * head * 0.6f), 3f)
                    drawLine(ringColor, Offset(toX, toY),
                        Offset(toX - ux * head + uy * head * 0.6f, toY - uy * head - ux * head * 0.6f), 3f)
                }
            }

            if (report != null && report.needsStraighten &&
                stage != GuideStage.ZOOMING && stage != GuideStage.READY) {
                val rise = kotlin.math.tan(Math.toRadians(report.tiltDegrees.toDouble())).toFloat() * size.width * 0.48f
                val centerY = report.horizonY * size.height
                drawLine(
                    overlay.warning.copy(alpha = 0.8f),
                    Offset(0.02f * size.width, centerY - rise),
                    Offset(0.98f * size.width, centerY + rise),
                    strokeWidth = 2f
                )
            }
        }

        if (report != null && report.hasDetail && !scanning && stage != GuideStage.LOST &&
            stage != GuideStage.ZOOMING && stage != GuideStage.READY) {
            Row(
                Modifier.align(Alignment.TopStart).padding(10.dp)
                    .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (plan != null) {
                    Text(if (plan.cloud) "云端" else "本地", color = accent, fontSize = 10.sp)
                    Spacer(Modifier.width(6.dp))
                }
                Text("评分 ${report.score}", fontFamily = FontFamily.Monospace, fontSize = 10.sp,
                    color = if (report.isGood) ok else overlay.textPrimary)
                if (!plan?.style.isNullOrBlank()) {
                    Text("  ·  ${plan?.style}", fontSize = 10.sp, color = overlay.textSecondary,
                        maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
            }
        }

        val message = when (stage) {
            GuideStage.SCANNING, GuideStage.PLACING -> "保持稳定，正在分析画面"
            GuideStage.LOW_DETAIL -> "画面细节不足，试试补光或换个角度"
            GuideStage.REVIEWING -> "正在选择取景主体…"
            GuideStage.TRACKING -> guide.direction()
            GuideStage.LOST -> "正在重新定位主体"
            GuideStage.ALIGNED -> "双圈已重合，保持稳定"
            GuideStage.ZOOMING -> "正在拉近  ${formatZoom(currentZoom)}  →  ${formatZoom(plan?.targetZoom ?: currentZoom)}"
            GuideStage.READY -> "${formatZoom(currentZoom)} · 可以拍摄"
            GuideStage.UNAVAILABLE -> "构图暂不可用，可直接拍摄"
        }
        if (showInlineStatus) {
            Column(
                Modifier.align(Alignment.BottomStart)
                    .padding(start = 10.dp, end = 10.dp, bottom = bottomInset)
                    .background(Color.Black.copy(alpha = 0.56f), RoundedCornerShape(15.dp))
                    .padding(horizontal = 9.dp, vertical = 6.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        message, fontSize = 11.sp, lineHeight = 16.sp,
                        modifier = Modifier.weight(1f, fill = false),
                        color = when (stage) {
                            GuideStage.ALIGNED, GuideStage.READY -> ok
                            GuideStage.LOST, GuideStage.LOW_DETAIL, GuideStage.UNAVAILABLE -> overlay.warning
                            else -> overlay.textPrimary
                        }
                    )
                    if (!scanning && stage != GuideStage.LOW_DETAIL) {
                        Spacer(Modifier.width(8.dp))
                        RecomposeChip(accent, onRecompose)
                    }
                }
                if (stage == GuideStage.TRACKING && plan != null) {
                    Text("对齐后自动变焦到 ${formatZoom(plan.targetZoom)}", fontSize = 10.sp, color = overlay.textSecondary)
                    if (plan.tip.isNotBlank()) {
                        Text(plan.tip, fontSize = 10.sp, color = overlay.textPrimary, lineHeight = 14.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun RecomposeChip(accent: Color, onRecompose: () -> Unit) {
    Text(
        "重新构图",
        fontSize = 9.5.sp,
        color = accent,
        modifier = Modifier
            .background(accent.copy(alpha = 0.16f), RoundedCornerShape(3.dp))
            .clickable { onRecompose() }
            .padding(horizontal = 6.dp, vertical = 2.dp)
    )
}

// ==================== Hassle-Kam 拍摄计算管线执行器 ====================

private data class FastShotJob(
    val file: File,
    val digitalZoom: Float,
    val selectedZoom: Float,
    val aspectSpec: AspectRatioSpec,
    val keepOriginal: Boolean,
    val iso: String,
    val shutter: String,
    val namePrefix: String = "IMG_FAST",
    val takenAtMs: Long = 0L
)

/** 一瞬闪拍（原 FAST）后台消费者：解码 → 旋转 → 变焦/画幅裁切 → EXIF 落盘（30 连拍复用同一直存路径） */
private fun processFastShotJob(ctx: Context, job: FastShotJob): String? {
    return try {
        if (job.digitalZoom <= 1.001f &&
            (job.aspectSpec == AspectRatioSpec.RATIO_4_3 || job.aspectSpec == AspectRatioSpec.FULL)) {
            val saved = if (job.takenAtMs > 0L) {
                saveJpegBytesReturningUri(ctx, job.file.readBytes(), job.namePrefix, job.takenAtMs)
            } else {
                UltraHdrPipeline.saveUltraHdrFileDirect(ctx, job.file, job.namePrefix)
            }
            return if (saved != null) "一瞬闪拍 ${formatCameraZoomLabel(job.selectedZoom)} 已保存" else null
        }
        val decoded = ImageIo.decodeSampled(job.file.absolutePath, maxEdge = 4096) ?: return null
        val oriented = fixOrientation(decoded, job.file.absolutePath)
        if (oriented !== decoded) decoded.recycle()

        val zoomed = cropBitmap(oriented, job.digitalZoom)
        if (zoomed !== oriented) oriented.recycle()

        val shotExif = readShootingExif(job.file.absolutePath).toMutableMap().apply {
            if (get("iso").isNullOrBlank() && job.iso != "AUTO") put("iso", job.iso)
            if (get("shutterSeconds").isNullOrBlank() && job.shutter != "AUTO") {
                shutterNanos(job.shutter).takeIf { it > 0L }?.let {
                    put("shutterSeconds", (it / 1_000_000_000.0).toString())
                }
            }
        }

        val cropped = job.aspectSpec.cropBitmap(zoomed)
        if (job.keepOriginal && cropped !== zoomed) {
            saveBitmap(ctx, zoomed, shotExif, namePrefix = "${job.namePrefix}_ORIG", takenAtMs = job.takenAtMs)
        }
        if (cropped !== zoomed) zoomed.recycle()

        val uri = saveBitmap(ctx, cropped, shotExif, namePrefix = job.namePrefix, takenAtMs = job.takenAtMs)
        cropped.recycle()
        if (uri != null) {
            val aspectTag = if (job.aspectSpec != AspectRatioSpec.RATIO_4_3) " · ${job.aspectSpec.shortLabel}" else ""
            "一瞬闪拍 ${formatCameraZoomLabel(job.selectedZoom)}$aspectTag 已保存"
        } else {
            "一瞬闪拍保存失败"
        }
    } catch (e: Exception) {
        Log.e("CameraFast", "一瞬闪拍后台处理失败", e)
        null
    }
}

/**
 * 标准模式自动 HQ / 快速夜景管线（严格遵循 1 秒内落盘可打开约束）：
 *  1. 立即采集首帧；
 *  2. 仅当耗时余量充足（< 420ms）才补拍第 2 帧（快速夜景或稳景自动 HQ 最多 2~3 帧）；
 *  3. 融合前检查锐度与配准残差，预算紧或主体明显移动则直接交付清晰首帧；
 *  4. 一旦发布成片，后续任务绝不替换；快速夜景全程本地并屏蔽云端/Agent 上传。
 */
private suspend fun runStandardFastAutoCapture(
    ctx: Context,
    imageCapture: ImageCapture,
    autoPath: AutoStandardPath,
    shutterElapsedMs: Long,
    snapZoom: Float,
    aspectSpec: AspectRatioSpec,
    keepOriginal: Boolean,
    style: CameraFilter,
    iso: String,
    shutter: String,
    telemetryTracker: CaptureTelemetry.Tracker,
    onAcquired: () -> Unit
): Pair<Bitmap?, String> {
    val isFastNight = autoPath == AutoStandardPath.FAST_NIGHT
    val files = ArrayList<File>(3)
    try {
        val f0 = File(ctx.cacheDir, "auto_std_${System.currentTimeMillis()}_0.jpg")
        files += f0
        if (!captureOnce(ctx, imageCapture, f0) || f0.length() <= 1024L) {
            throw IllegalStateException("首帧采集失败")
        }
        val firstDoneMs = android.os.SystemClock.elapsedRealtime()
        telemetryTracker.markFirstFrame(firstDoneMs)

        // 仅当距快门 < 420ms 有余量时才补拍第 2 帧（留足 >= 500ms 给融合与落盘，严守 1s 红线）
        val validFiles = ArrayList<File>(3)
        validFiles += f0
        val maxExtra = if (isFastNight) 2 else 1
        for (i in 1..maxExtra) {
            val elapsed = android.os.SystemClock.elapsedRealtime() - shutterElapsedMs
            val capDeadline = if (i == 1) 420L else 560L
            if (elapsed > capDeadline) break
            val fi = File(ctx.cacheDir, "auto_std_${System.currentTimeMillis()}_$i.jpg")
            files += fi
            if (captureOnce(ctx, imageCapture, fi) && fi.length() > 1024L) {
                validFiles += fi
            }
        }

        onAcquired()
        // 若没有补拍余量，且无变焦/裁切/滤镜，或者已接近 1s 预算上限（> 520ms），直接零解码交付清晰首帧（严守 1s 红线）
        val elapsedAfterCap = android.os.SystemClock.elapsedRealtime() - shutterElapsedMs
        val canDirectPassGeometry = snapZoom <= 1.001f && (style.isOriginal || style.cloud) &&
            (aspectSpec == AspectRatioSpec.RATIO_4_3 || aspectSpec == AspectRatioSpec.FULL)
        val canDirectFirst = validFiles.size == 1 && canDirectPassGeometry &&
            (!isFastNight || elapsedAfterCap > 520L)
        if (canDirectFirst) {
            val saved = withContext(Dispatchers.IO) {
                UltraHdrPipeline.saveUltraHdrFileDirect(ctx, f0, "IMG").also { style.onSaved(ctx, it) }
            }
            val nowOpen = android.os.SystemClock.elapsedRealtime()
            val optsBounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeFile(f0.absolutePath, optsBounds)
            if (saved != null) {
                telemetryTracker.actualPath = if (isFastNight) "fast_night_budget_fallback" else "single_budget_fallback"
                telemetryTracker.markOpenable(nowOpen, optsBounds.outWidth, optsBounds.outHeight)
                telemetryTracker.markFinalPublish(nowOpen, optsBounds.outWidth, optsBounds.outHeight)
                return null to when {
                    style.cloud -> "原片已保存 · 即梦处理中"
                    isFastNight -> "快速夜景已保存"
                    else -> "已保存"
                }
            }
        }

        return withStyleSaveTurn(!style.isOriginal) {
            val baseExif = readShootingExif(f0.absolutePath).toMutableMap().apply {
                if (get("iso").isNullOrBlank() && iso != "AUTO") put("iso", iso)
                if (get("shutterSeconds").isNullOrBlank() && shutter != "AUTO") {
                    shutterNanos(shutter).takeIf { it > 0L }?.let {
                        put("shutterSeconds", (it / 1_000_000_000.0).toString())
                    }
                }
            }

            // 预算紧迫（> 520ms）时跳过多帧融合直接交付首帧，保证 1s 内可打开
            val runMulti = validFiles.size >= 2 && (android.os.SystemClock.elapsedRealtime() - shutterElapsedMs) < 520L
            val resultBmp: Bitmap
            val usedCount: Int
            if (runMulti) {
                // 自动路径控制工作分辨率上限在 2048px 以确保 2 帧融合在 180ms 内完成
                val autoEdge = 2048
                var session: BurstFusionEngine.StreamSession? = null
                var reusePx: IntArray? = null
                var refBmpForFallback: Bitmap? = null
                for ((idx, f) in validFiles.withIndex()) {
                    val dec = ImageIo.decodeSampled(f.absolutePath, maxEdge = autoEdge) ?: continue
                    val ori = fixOrientation(dec, f.absolutePath)
                    if (ori !== dec) dec.recycle()
                    val z = cropBitmap(ori, snapZoom)
                    if (z !== ori) ori.recycle()
                    val asp = aspectSpec.cropBitmap(z)
                    if (idx == 0 && keepOriginal && asp !== z) saveBitmap(ctx, z, baseExif)
                    if (asp !== z) z.recycle()

                    val s = session ?: BurstFusionEngine.StreamSession(asp.width, asp.height).also { session = it }
                    val aligned = if (asp.width == s.width && asp.height == s.height) asp
                    else Bitmap.createScaledBitmap(asp, s.width, s.height, true).also { asp.recycle() }
                    val px = reusePx ?: IntArray(s.width * s.height).also { reusePx = it }
                    aligned.getPixels(px, 0, s.width, 0, 0, s.width, s.height)
                    if (idx == 0) {
                        s.setReference(px)
                        refBmpForFallback = aligned
                    } else {
                        aligned.recycle()
                        s.addFrame(px)
                    }
                    // 检查总时延余量，防止超时
                    if ((android.os.SystemClock.elapsedRealtime() - shutterElapsedMs) > 680L) break
                }
                val activeSession = session ?: throw IllegalStateException("解码失败")
                val applyStarlet = (android.os.SystemClock.elapsedRealtime() - shutterElapsedMs) < 580L
                val (fused, report) = activeSession.finishBitmap(applyStarlet = applyStarlet)
                refBmpForFallback?.recycle()
                usedCount = report.usedFrames
                resultBmp = if (isFastNight && (android.os.SystemClock.elapsedRealtime() - shutterElapsedMs) < 780L) {
                    fastNightLumaLiftInPlace(fused)
                } else {
                    fused
                }
            } else {
                val decodeEdge = if (isFastNight) 2560 else 4096
                val dec = ImageIo.decodeSampled(f0.absolutePath, maxEdge = decodeEdge)
                    ?: throw IllegalStateException("解码失败")
                val ori = fixOrientation(dec, f0.absolutePath)
                if (ori !== dec) dec.recycle()
                val z = cropBitmap(ori, snapZoom)
                if (z !== ori) ori.recycle()
                val asp = aspectSpec.cropBitmap(z)
                if (keepOriginal && asp !== z) saveBitmap(ctx, z, baseExif)
                if (asp !== z) z.recycle()
                usedCount = 1
                resultBmp = if (isFastNight && (android.os.SystemClock.elapsedRealtime() - shutterElapsedMs) < 780L) {
                    fastNightLumaLiftInPlace(asp)
                } else asp
            }

            val styled = applyShotStyle(resultBmp, style)
            if (styled !== resultBmp) resultBmp.recycle()
            val uri = saveBitmap(ctx, styled, baseExif).also { style.onSaved(ctx, it) }
            val nowOpen = android.os.SystemClock.elapsedRealtime()
            val msg = if (uri != null) {
                telemetryTracker.markOpenable(nowOpen, styled.width, styled.height)
                telemetryTracker.markFinalPublish(nowOpen, styled.width, styled.height)
                when {
                    isFastNight && usedCount >= 2 -> "快速夜景已保存 · 融合 $usedCount 帧"
                    isFastNight -> "快速夜景已保存"
                    usedCount >= 2 -> "自动 HQ 已保存 · 融合 $usedCount 帧"
                    else -> "已保存"
                }
            } else {
                telemetryTracker.markAnomaly(CaptureAnomaly.DISK_ERROR)
                "保存失败"
            }
            styled to msg
        }
    } finally {
        files.forEach { runCatching { if (it.exists()) it.delete() } }
    }
}

/**
 * 标准模式「快速夜景」极速 O(N) 256-LUT 保守暗部提亮（~18ms，不走 8 秒重型多尺度单帧 HDR）：
 * 温和抬升暗部并平滑压制高光，零偏色、零内存抖动，严守 1 秒出片红线。
 */
private fun fastNightLumaLiftInPlace(src: Bitmap): Bitmap {
    val bmp = if (src.isMutable && src.config == Bitmap.Config.ARGB_8888) src
    else src.copy(Bitmap.Config.ARGB_8888, true).also { if (it !== src) src.recycle() }
    val w = bmp.width
    val h = bmp.height
    if (w <= 0 || h <= 0) return bmp
    // 预计算保守暗部提亮比值 LUT（暗部最大提亮 ~1.45×，中高亮平滑回落至 1.0×，避免高光爆白与暗噪爆发）
    val gainLut = IntArray(256) { y ->
        if (y <= 4) 256
        else {
            val yn = y / 255f
            val lifted = Math.pow(yn.toDouble(), 0.80).toFloat()
            val ratio = (lifted / yn).coerceIn(1.0f, 1.48f)
            // 极暗区轻微回落防止抬噪
            val darkGuard = if (y < 24) 0.55f + 0.45f * (y / 24f) else 1f
            ((1f + (ratio - 1f) * darkGuard) * 256f).toInt().coerceIn(256, 384)
        }
    }
    val row = IntArray(w)
    for (y in 0 until h) {
        bmp.getPixels(row, 0, w, 0, y, w, 1)
        for (x in 0 until w) {
            val p = row[x]
            val r = (p ushr 16) and 0xFF
            val g = (p ushr 8) and 0xFF
            val b = p and 0xFF
            val luma = (77 * r + 150 * g + 29 * b) ushr 8
            val gain = gainLut[luma]
            if (gain != 256) {
                val nr = ((r * gain) ushr 8).coerceAtMost(255)
                val ng = ((g * gain) ushr 8).coerceAtMost(255)
                val nb = ((b * gain) ushr 8).coerceAtMost(255)
                row[x] = (p and -0x1000000) or (nr shl 16) or (ng shl 8) or nb
            }
        }
        bmp.setPixels(row, 0, w, 0, y, w, 1)
    }
    return bmp
}

/**
 * HQ 高质量多帧融合管线：
 *  1. 锁 AE/AWB 并关闭 HAL 硬件降噪/锐化涂抹；
 *  2. 连拍 4 帧（单帧上限 2560px 防 OOM）；
 *  3. 锐度优选基准帧 → 4-DOF 相似变换抗鬼影融合 → Starlet À Trous 空洞小波精修；
 *  4. 套滤镜 + 写 EXIF 落盘。
 */
private suspend fun runHqBurstCapture(
    ctx: Context,
    imageCapture: ImageCapture,
    lensId: String,
    snapZoom: Float,
    aspectSpec: AspectRatioSpec,
    keepOriginal: Boolean,
    style: CameraFilter,
    iso: String,
    shutter: String,
    targetLocal32Mp: Boolean = false,
    telemetryTracker: CaptureTelemetry.Tracker? = null,
    onAeAwbLock: (Boolean) -> Unit,
    onDisableAnr: (Boolean) -> Unit,
    onProgress: (Int, String) -> Unit
): Pair<Bitmap?, String> {
    val frameCount = 4
    val files = ArrayList<File>(frameCount)
    val validFiles = ArrayList<File>(frameCount)
    try {
        onProgress(10, "锁定曝光采集 $frameCount 帧…")
        onAeAwbLock(true)
        onDisableAnr(!DeviceBlacklistStore.isBroken(ctx, "anr_off", lensId))
        try {
            delay(220L)
            for (i in 0 until frameCount) {
                onProgress(14 + i * 11, "HQ 采集 ${i + 1}/$frameCount…")
                val f = File(ctx.cacheDir, "hq_${System.currentTimeMillis()}_$i.jpg")
                files.add(f)
                val ok = captureOnce(ctx, imageCapture, f)
                if (ok && f.length() > 0L) {
                    if (validFiles.isEmpty()) telemetryTracker?.markFirstFrame(android.os.SystemClock.elapsedRealtime())
                    validFiles.add(f)
                }
                if (i == 1 && validFiles.isEmpty()) throw IllegalStateException("连续采集失败")
                if (i < frameCount - 1) delay(45L)
            }
        } finally {
            onAeAwbLock(false)
            onDisableAnr(false)
        }

        return withContext(Dispatchers.Default) {
            // 第一遍：480px 缩略图快速评锐度，将最锐利帧排在首位作基准锚点（几乎零内存开销）
            onProgress(52, "锐度评估优选基准帧…")
            if (validFiles.isEmpty()) throw IllegalStateException("未采集到有效帧")
            val orderedFiles = if (validFiles.size <= 1) validFiles else {
                val scored = validFiles.map { f ->
                    val thumb = ImageIo.decodeSampled(f.absolutePath, maxEdge = 480)
                    val score = if (thumb != null) {
                        val px = IntArray(thumb.width * thumb.height)
                        thumb.getPixels(px, 0, thumb.width, 0, 0, thumb.width, thumb.height)
                        val s = SceneAnalyzer.estimateSharpness(px, thumb.width, thumb.height)
                        thumb.recycle()
                        s
                    } else 0f
                    f to score
                }.sortedByDescending { it.second }
                scored.map { it.first }
            }

            // 第二遍：满血原生 4096px（12.6MP）流式逐帧解码进入 StreamSession，单帧喂入后立即回收防 OOM
            val fullEdge = if (Runtime.getRuntime().maxMemory() >= 384L * 1024L * 1024L) 4096 else 2560
            var baseExif = mutableMapOf<String, String>()
            var session: BurstFusionEngine.StreamSession? = null
            var framePixels: IntArray? = null

            for ((idx, f) in orderedFiles.withIndex()) {
                onProgress(
                    56 + (idx * 24 / orderedFiles.size.coerceAtLeast(1)),
                    if (idx == 0) "满像素解码基准帧…" else "4-DOF 配准融合 ${idx + 1}/${orderedFiles.size}…"
                )
                val dec = ImageIo.decodeSampled(f.absolutePath, maxEdge = fullEdge) ?: continue
                val firstValid = session == null
                if (firstValid) baseExif = readShootingExif(f.absolutePath).toMutableMap()
                val ori = fixOrientation(dec, f.absolutePath)
                if (ori !== dec) dec.recycle()
                val z = cropBitmap(ori, snapZoom)
                if (z !== ori) ori.recycle()
                val asp = aspectSpec.cropBitmap(z)
                if (firstValid && keepOriginal && asp !== z) {
                    saveBitmap(ctx, z, baseExif)
                }
                if (asp !== z) z.recycle()

                val activeSession = session ?: BurstFusionEngine.StreamSession(asp.width, asp.height).also {
                    session = it
                }
                val aligned = if (asp.width == activeSession.width && asp.height == activeSession.height) {
                    asp
                } else {
                    Bitmap.createScaledBitmap(asp, activeSession.width, activeSession.height, true).also {
                        asp.recycle()
                    }
                }
                // setReference 内部保留副本，addFrame 同步消费，下一帧可复用整个像素缓冲。
                val px = framePixels ?: IntArray(activeSession.width * activeSession.height).also { framePixels = it }
                aligned.getPixels(px, 0, activeSession.width, 0, 0, activeSession.width, activeSession.height)
                aligned.recycle()

                if (firstValid) activeSession.setReference(px) else activeSession.addFrame(px)
            }

            val finalSession = session ?: throw IllegalStateException("未采集到有效帧")
            onProgress(84, "Starlet 分条带空洞小波精修…")
            val (fused, report) = finalSession.finishBitmap(applyStarlet = true)

            onProgress(94, "写入 EXIF 并保存…")
            if (baseExif["iso"].isNullOrBlank() && iso != "AUTO") baseExif["iso"] = iso
            if (baseExif["shutterSeconds"].isNullOrBlank() && shutter != "AUTO") {
                shutterNanos(shutter).takeIf { it > 0L }?.let {
                    baseExif["shutterSeconds"] = (it / 1_000_000_000.0).toString()
                }
            }
            val styled = applyShotStyle(fused, style)
            if (styled !== fused) fused.recycle()

            val (finalBmp, upNote) = applyOptional32MpUpscale(styled, targetLocal32Mp)
            val uri = saveBitmap(ctx, finalBmp, baseExif).also { style.onSaved(ctx, it) }
            val nowDone = android.os.SystemClock.elapsedRealtime()
            val mpText = String.format(java.util.Locale.US, "%.1fMP", (finalBmp.width.toLong() * finalBmp.height) / 1_000_000.0)
            val msg = if (uri != null) {
                telemetryTracker?.markOpenable(nowDone, finalBmp.width, finalBmp.height)
                telemetryTracker?.markFinalPublish(nowDone, finalBmp.width, finalBmp.height)
                "HQ $mpText 已保存 · 融合 ${report.usedFrames}/${report.totalFrames} 帧$upNote"
            } else {
                telemetryTracker?.markAnomaly(CaptureAnomaly.DISK_ERROR)
                "HQ 保存失败"
            }
            finalBmp to msg
        }
    } finally {
        files.forEach { runCatching { if (it.exists()) it.delete() } }
    }
}

/**
 * 查询当前物理镜头的 Camera2 硬件曝光能力（是否开放 MANUAL_SENSOR、快门范围、ISO 范围、AE 补偿步长与光圈）。
 */
private fun queryCameraExposureCapabilities(
    ctx: Context,
    lensId: String,
    previous: CameraExposureTelemetry
): CameraExposureTelemetry {
    return runCatching {
        val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as? android.hardware.camera2.CameraManager
            ?: return previous
        val chars = cm.getCameraCharacteristics(lensId)
        val caps = chars.get(android.hardware.camera2.CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
            ?: IntArray(0)
        val manualSensor = android.hardware.camera2.CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR in caps
        val expRange = chars.get(android.hardware.camera2.CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
        val isoRange = chars.get(android.hardware.camera2.CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
        val ap = chars.get(android.hardware.camera2.CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)
            ?.firstOrNull() ?: previous.aperture
        val aeRange = chars.get(android.hardware.camera2.CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
        val aeStep = chars.get(android.hardware.camera2.CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)
            ?.toFloat()?.takeIf { it > 0f } ?: previous.aeCompStep

        previous.copy(
            aperture = ap.coerceIn(0.95f, 22f),
            supportsManualSensor = manualSensor && !DeviceBlacklistStore.isBroken(ctx, "manual_bracket", lensId),
            minExposureNs = (expRange?.lower ?: 100_000L).coerceAtLeast(10_000L),
            // 移动端安全单帧上限 1.2s，防止极端长曝拖垮驱动超时
            maxExposureNs = (expRange?.upper ?: 1_000_000_000L).coerceAtMost(1_200_000_000L),
            minIso = (isoRange?.lower ?: 50).coerceAtLeast(25),
            maxIso = (isoRange?.upper ?: 6400).coerceAtMost(25600),
            aeCompMin = aeRange?.lower ?: -12,
            aeCompMax = aeRange?.upper ?: 12,
            aeCompStep = aeStep
        )
    }.onFailure { e ->
        Log.w("CameraBracket", "查询镜头曝光能力失败 id=$lensId: ${e.message}")
    }.getOrDefault(previous)
}

/** 轻量挂起等待 CameraX / Guava ListenableFuture，带超时防止 HAL 卡死 */
private suspend fun <T> awaitFutureSafe(
    ctx: Context,
    future: com.google.common.util.concurrent.ListenableFuture<T>,
    timeoutMs: Long = 800L
): Boolean {
    return kotlinx.coroutines.withTimeoutOrNull(timeoutMs) {
        suspendCancellableCoroutine { cont ->
            future.addListener(
                {
                    if (cont.isActive) {
                        val ok = runCatching { future.get(); true }.getOrDefault(false)
                        cont.resume(ok)
                    }
                },
                ContextCompat.getMainExecutor(ctx)
            )
        }
    } ?: false
}

/**
 * 下发单档包围曝光参数：
 *  - 优先使用 Camera2 手动传感（`CONTROL_AE_MODE_OFF + SENSOR_EXPOSURE_TIME + SENSOR_SENSITIVITY + AWB_LOCK`），
 *    精确实现长曝低 ISO / 短曝保高光，且同档连续连拍零切换延迟；
 *  - 若设备不支持手动传感或被黑名单标记，平滑回退到 `CONTROL_AWB_LOCK + setExposureCompensationIndex`。
 */
@OptIn(ExperimentalCamera2Interop::class)
private suspend fun applyBracketExposure(
    ctx: Context,
    camera: androidx.camera.core.Camera,
    telemetry: CameraExposureTelemetry,
    spec: BracketShotSpec,
    lensId: String
) {
    val c2 = Camera2CameraControl.from(camera.cameraControl)
    val useManual = spec.useManualSensor && !DeviceBlacklistStore.isBroken(ctx, "manual_bracket", lensId)
    if (useManual) {
        val ok = runCatching {
            val opts = CaptureRequestOptions.Builder()
                .setCaptureRequestOption(
                    android.hardware.camera2.CaptureRequest.CONTROL_AE_MODE,
                    android.hardware.camera2.CaptureRequest.CONTROL_AE_MODE_OFF
                )
                .setCaptureRequestOption(
                    android.hardware.camera2.CaptureRequest.CONTROL_AWB_LOCK,
                    true
                )
                .setCaptureRequestOption(
                    android.hardware.camera2.CaptureRequest.SENSOR_EXPOSURE_TIME,
                    telemetry.clampExposureNs(spec.targetExposureNs)
                )
                .setCaptureRequestOption(
                    android.hardware.camera2.CaptureRequest.SENSOR_SENSITIVITY,
                    telemetry.clampIso(spec.targetIso)
                )
                .build()
            awaitFutureSafe(ctx, c2.setCaptureRequestOptions(opts), timeoutMs = 800L)
        }.onFailure {
            DeviceBlacklistStore.markBroken(ctx, "manual_bracket", lensId)
        }.getOrDefault(false)
        if (ok) {
            // 等待 2 帧传感流水线生效，避免首帧读到上一档曝光
            delay(110L)
            return
        }
    }

    // 降级路径：锁定白平衡 + 步进硬件 AE 曝光补偿
    runCatching {
        val opts = CaptureRequestOptions.Builder()
            .setCaptureRequestOption(android.hardware.camera2.CaptureRequest.CONTROL_AWB_LOCK, true)
            .build()
        awaitFutureSafe(ctx, c2.setCaptureRequestOptions(opts), timeoutMs = 600L)
        val idx = telemetry.evOffsetToAeCompIndex(spec.evOffset)
        awaitFutureSafe(ctx, camera.cameraControl.setExposureCompensationIndex(idx), timeoutMs = 700L)
        delay(210L)
    }
}

private data class BracketCapturedPayload(
    val file: File,
    val spec: BracketShotSpec,
    val frameIndex: Int
)

/**
 * 自适应多帧长短曝光夜景 ART & 多帧包围曝光 HDR+ 统一管线：
 *
 * 工程亮点：
 *  1. **生产者-消费者并发重叠（Channel capacity = 2）**：
 *     传感器曝光第 `k+1` 帧的同时，后台线程已在解码、4-DOF 对齐并累加第 `k` 帧到线性辐照度缓冲，
 *     把用户手持等待的每一秒都真正用于采集光线，而不是浪费在串行编解码等待上！
 *  2. **真实物理包围曝光 + EXIF 实测曝光比**：
 *     同档曝光连续拍摄零切换开销；每帧解码时读取真实 EXIF `(shutter × ISO)` 计算精确 `relExp`，
 *     并由 `ExposureFusionSession` 做经验中灰比微校准，彻底杜绝接缝；
 *  3. **途中防抖动态降速 + 允许提前结束**：
 *     夜景长曝中途检测到剧烈抖动自动压短剩余快门；采集 ≥ 2 帧后点快门可随时提前出片；
 *  4. **采集完毕立即恢复活体取景**：
 *     最后一帧快门落盘即刻调用 [onAcquisitionComplete] 解锁相机预览，用户立刻可以放下手机，
 *     剩余 1~2 帧累加与 Fast Guided Filter 局部色调映射在后台无阻塞完成。
 */
@OptIn(ExperimentalCamera2Interop::class)
private suspend fun runAdaptiveBracketCapture(
    ctx: Context,
    camera: androidx.camera.core.Camera,
    imageCapture: ImageCapture,
    lensId: String,
    mode: CaptureEngineMode,
    telemetry: CameraExposureTelemetry,
    plannedShots: List<BracketShotSpec>,
    profileLabel: String,
    estimatedSec: Float,
    toneBoost: Float,
    stabilityProvider: () -> StabilityLevel,
    earlyStopFlag: java.util.concurrent.atomic.AtomicBoolean,
    snapZoom: Float,
    aspectSpec: AspectRatioSpec,
    keepOriginal: Boolean,
    style: CameraFilter,
    iso: String,
    shutter: String,
    nightDuration: NightDurationMode? = null,
    targetLocal32Mp: Boolean = false,
    telemetryTracker: CaptureTelemetry.Tracker? = null,
    onLiveCaptureUpdate: (LiveBracketCaptureState) -> Unit,
    onAcquisitionComplete: () -> Unit,
    onBackgroundProgress: (Int, String) -> Unit
): Pair<Bitmap?, String> {
    val isNight = mode == CaptureEngineMode.NIGHT_ART
    val frameChannel = Channel<BracketCapturedPayload>(capacity = 2)
    var session: ExposureFusionSession? = null
    var baseExif = mutableMapOf<String, String>()
    var refExpProduct = 0.0
    var cumulativeExpSec = 0.0
    val acquiredFiles = java.util.concurrent.ConcurrentLinkedQueue<File>()

    // 按堆内存自适应工作分辨率：参考 LunaNight 9MP 上限（3456px 长边），兼顾高像素锐度、低内存峰值与 ~1.5s 极速后台出片
    val maxHeapMb = Runtime.getRuntime().maxMemory() / (1024L * 1024L)
    val workMaxEdge = when {
        maxHeapMb >= 480L -> 3456
        maxHeapMb >= 320L -> 2880
        else -> 2304
    }

    return coroutineScope {
        // ===== 消费者：边拍边解码 + 曝光无关 4-DOF 对齐 + 3×3 去鬼影 + 泊松 MLE 累加 =====
        val consumerJob = async(Dispatchers.Default) {
            var reusablePx: IntArray? = null
            var processedCount = 0
            var referenceExposure = 1f
            for (payload in frameChannel) {
                val f = payload.file
                try {
                    if (!f.exists() || f.length() <= 0L) continue
                    val frameExif = readShootingExif(f.absolutePath)
                    val expSec = frameExif["shutterSeconds"]?.toDoubleOrNull()
                        ?: (payload.spec.targetExposureNs / 1_000_000_000.0)
                    val isoVal = frameExif["iso"]?.toIntOrNull() ?: payload.spec.targetIso
                    val prod = (expSec.coerceAtLeast(1e-5) * isoVal.coerceAtLeast(25))

                    val dec = ImageIo.decodeSampled(f.absolutePath, maxEdge = workMaxEdge) ?: continue
                    val ori = fixOrientation(dec, f.absolutePath)
                    if (ori !== dec) dec.recycle()
                    val z = cropBitmap(ori, snapZoom)
                    if (z !== ori) ori.recycle()
                    val asp = aspectSpec.cropBitmap(z)
                    if (processedCount == 0) {
                        baseExif = frameExif.toMutableMap()
                        refExpProduct = prod
                        referenceExposure = payload.spec.relativeExposure()
                        if (keepOriginal && asp !== z) {
                            saveBitmap(ctx, z, baseExif)
                        }
                    }
                    if (asp !== z) z.recycle()

                    val curSession = session ?: ExposureFusionSession(asp.width, asp.height).also {
                        session = it
                    }
                    val alignedBmp = if (asp.width == curSession.width && asp.height == curSession.height) {
                        asp
                    } else {
                        Bitmap.createScaledBitmap(asp, curSession.width, curSession.height, true).also {
                            asp.recycle()
                        }
                    }
                    val needLen = curSession.width * curSession.height
                    val px = reusablePx?.takeIf { it.size == needLen }
                        ?: IntArray(needLen).also { reusablePx = it }
                    alignedBmp.getPixels(px, 0, curSession.width, 0, 0, curSession.width, curSession.height)
                    alignedBmp.recycle()

                    val relExp = if (processedCount == 0 || refExpProduct <= 0.0) {
                        1.0f
                    } else {
                        val exifRatio = (prod / refExpProduct).toFloat()
                        val theoretical = payload.spec.relativeExposure() / referenceExposure
                        // 若 HAL 未真实回写手动 EXIF（全部显示相同值），自动回落理论包围比并开启经验自校准
                        if (abs(exifRatio - 1f) < 0.04f && abs(theoretical - 1f) > 0.20f) {
                            theoretical
                        } else {
                            exifRatio.coerceIn(0.08f, 16.0f)
                        }
                    }

                    val ok = curSession.addFrame(
                        pixels = px,
                        relativeExposure = relExp,
                        role = payload.spec.role,
                        calibrateExposureRatio = processedCount > 0
                    )
                    Log.i(
                        "CameraBracket",
                        "帧#${payload.frameIndex} role=${payload.spec.role.name} exp=${"%.4f".format(expSec)}s iso=$isoVal " +
                            "relExp=${"%.2f".format(relExp)} ok=$ok ${if (!ok) curSession.lastRejectReason else ""}"
                    )
                    if (ok) {
                        cumulativeExpSec += expSec
                        processedCount++
                    }
                } catch (e: Exception) {
                    Log.w("CameraBracket", "消费第 ${payload.frameIndex} 帧异常: ${e.message}")
                } finally {
                    runCatching { if (f.exists()) f.delete() }
                }
            }
            reusablePx = null
        }

        // ===== 生产者：按自适应长短曝光计划高速连续采集 =====
        var lastAppliedKey: Triple<Long, Int, Float>? = null
        var captured = 0
        var shakeShortenedAny = false
        val startMs = android.os.SystemClock.elapsedRealtime()

        try {
            for (idx in plannedShots.indices) {
                if (isNight && earlyStopFlag.get() && captured >= 2) {
                    Log.i("CameraBracket", "用户主动提前结束夜景采集，已采 $captured 帧")
                    break
                }

                val curStability = stabilityProvider()
                val rawSpec = plannedShots[idx]
                val shotSpec = if (isNight) {
                    NightExposurePlanner.adaptShotForShake(rawSpec, telemetry, curStability).also { adapted ->
                        if (adapted.targetExposureNs < rawSpec.targetExposureNs) {
                            shakeShortenedAny = true
                        }
                    }
                } else {
                    rawSpec
                }

                val elapsedSec = (android.os.SystemClock.elapsedRealtime() - startMs) / 1000f
                val remSec = (estimatedSec - elapsedSec).coerceAtLeast(0.1f)
                onLiveCaptureUpdate(
                    LiveBracketCaptureState(
                        active = true,
                        mode = mode,
                        profileLabel = profileLabel,
                        totalFrames = plannedShots.size,
                        capturedFrames = captured,
                        remainingSeconds = remSec,
                        totalSeconds = estimatedSec,
                        progress = ((idx.toFloat() / plannedShots.size.coerceAtLeast(1)) * 0.92f + 0.05f)
                            .coerceIn(0.05f, 0.98f),
                        currentRoleLabel = shotSpec.role.label,
                        shakeShortened = shakeShortenedAny || curStability == StabilityLevel.SHAKY,
                        canStopEarly = isNight && captured >= 2
                    )
                )

                // 帧#0（基准锚点）直接使用当前已收敛 AE 瞬拍，省去 ~1.8s 首次手动传感流水线刷新等待；
                // 仅在后续切换到短曝/长曝档位时下发 Camera2 请求，同档连拍零切换等待！
                val key = Triple(shotSpec.targetExposureNs, shotSpec.targetIso, shotSpec.evOffset)
                if (idx > 0 && key != lastAppliedKey) {
                    applyBracketExposure(ctx, camera, telemetry, shotSpec, lensId)
                    lastAppliedKey = key
                }

                val tempFile = File(ctx.cacheDir, "bracket_${mode.id}_${System.currentTimeMillis()}_$idx.jpg")
                acquiredFiles.add(tempFile)
                val ok = captureOnce(ctx, imageCapture, tempFile)
                if (ok && tempFile.exists() && tempFile.length() > 0L) {
                    if (captured == 0) telemetryTracker?.markFirstFrame(android.os.SystemClock.elapsedRealtime())
                    captured++
                    frameChannel.send(BracketCapturedPayload(tempFile, shotSpec, idx))
                } else {
                    runCatching { if (tempFile.exists()) tempFile.delete() }
                    if (captured == 0 && idx >= 1) {
                        throw IllegalStateException("连续采集失败，请重试")
                    }
                }
            }
        } finally {
            frameChannel.close()
            // 立即恢复 Camera2 自动曝光与白平衡，并解除取景锁定，用户即刻可放下手机！
            runCatching {
                val c2 = Camera2CameraControl.from(camera.cameraControl)
                awaitFutureSafe(ctx, c2.clearCaptureRequestOptions(), timeoutMs = 500L)
            }
            onAcquisitionComplete()
        }

        // ===== 后台收尾：等待剩余 1~2 帧入栈 → 局部色调映射 → 写 EXIF 落盘 =====
        onBackgroundProgress(78, if (isNight) "夜景线性光对齐收尾…" else "HDR 曝光融合收尾…")
        consumerJob.await()
        // 清理任何残留临时文件
        while (true) {
            val f = acquiredFiles.poll() ?: break
            runCatching { if (f.exists()) f.delete() }
        }

        val activeSession = session ?: throw IllegalStateException("未能采集到有效帧")
        withContext(Dispatchers.Default) {
            val toneProfile = if (isNight) RadianceToneProfile.NIGHT_ART else RadianceToneProfile.HDR_NATURAL
            onBackgroundProgress(
                88,
                if (isNight) "夜景高光滚降与局部暗部映射…" else "HDR Fast Guided 局部色调映射…"
            )
            val (fusedBmp, stats) = activeSession.finishBitmap(
                profile = toneProfile,
                boost = toneBoost,
                applyStarlet = true
            )

            onBackgroundProgress(96, "保存成片并写入 EXIF…")
            if (baseExif["iso"].isNullOrBlank() && iso != "AUTO") baseExif["iso"] = iso
            if (baseExif["shutterSeconds"].isNullOrBlank() && shutter != "AUTO") {
                shutterNanos(shutter).takeIf { it > 0L }?.let {
                    baseExif["shutterSeconds"] = (it / 1_000_000_000.0).toString()
                }
            }
            val developed = if (nightDuration == NightDurationMode.LOCAL_3S) LocalNightTone.apply(fusedBmp) else fusedBmp
            if (developed !== fusedBmp) fusedBmp.recycle()
            val styled = applyShotStyle(developed, style)
            if (styled !== developed) developed.recycle()

            val (finalBmp, upNote) = applyOptional32MpUpscale(styled, targetLocal32Mp)
            val prefix = when (nightDuration) {
                NightDurationMode.LOCAL_3S -> "IMG_NIGHT3S"
                NightDurationMode.CLOUD_10S -> "IMG_NIGHT10S"
                null -> "IMG"
            }
            val uri = saveBitmap(ctx, finalBmp, baseExif, namePrefix = prefix)
            if (!isNight) style.onSaved(ctx, uri)
            val nowDone = android.os.SystemClock.elapsedRealtime()
            val msg = if (uri != null) {
                telemetryTracker?.markOpenable(nowDone, finalBmp.width, finalBmp.height)
                telemetryTracker?.markFinalPublish(nowDone, finalBmp.width, finalBmp.height)
                if (isNight) {
                    val expText = String.format(java.util.Locale.US, "%.1fs", cumulativeExpSec.coerceAtLeast(0.1))
                    val detail = buildString {
                        append("累加 ${stats.acceptedFrames} 帧")
                        if (stats.shortFramesUsed > 0 || stats.longFramesUsed > 0) {
                            append("（短${stats.shortFramesUsed}+长${stats.longFramesUsed} · 累计 $expText）")
                        }
                        if (stats.droppedFrames > 0) append(" · 滤除 ${stats.droppedFrames} 糊帧")
                    }
                    "夜景已保存 · $detail$upNote"
                } else {
                    val radNote = if (stats.maxRecoveredRadiance > 1.15f) {
                        String.format(java.util.Locale.US, " · 扩展高光 %.1f×", stats.maxRecoveredRadiance)
                    } else ""
                    "多帧 HDR 已保存 · 融合 ${stats.acceptedFrames} 帧$radNote$upNote"
                }
            } else {
                telemetryTracker?.markAnomaly(CaptureAnomaly.DISK_ERROR)
                "${mode.label} 保存失败"
            }
            Log.i(
                "CameraBracket",
                "完成 mode=${mode.id} accepted=${stats.acceptedFrames} dropped=${stats.droppedFrames} " +
                    "short=${stats.shortFramesUsed} anchor=${stats.anchorFramesUsed} long=${stats.longFramesUsed} " +
                    "cumExp=${"%.2f".format(cumulativeExpSec)}s maxRad=${"%.2f".format(stats.maxRecoveredRadiance)}"
            )
            finalBmp to msg
        }
    }
}

/**
 * 实况照片（Google Motion Photo v2）升级管线：
 *  1. 静态封面走照片流并第一时间保存可打开照片（支持 Ultra HDR 封面与 32MP 本地超分）；
 *  2. 动态片段优先采用 [LiveVideoRingRecorder] 真实相机硬件视频流（1080p/720p，无流重启、无 AE/AWB 跳变），
 *     快门前后各约 1.5s 按关键帧边界零重编码封装；流受限时安全回退至 [LiveFrameRingBuffer]；
 *  3. 后台完成 Motion Photo XMP + MP4 封装后原子升级同一 MediaStore 条目，封装失败保留已保存静态照。
 */
private suspend fun runLivePhotoCapture(
    ctx: Context,
    imageCapture: ImageCapture,
    videoRecorder: LiveVideoRingRecorder?,
    ringBuffer: LiveFrameRingBuffer,
    shutterMs: Long,
    snapZoom: Float,
    aspectSpec: AspectRatioSpec,
    keepOriginal: Boolean,
    style: CameraFilter,
    iso: String,
    shutter: String,
    targetLocal32Mp: Boolean = false,
    preserveUltraHdr: Boolean = false,
    telemetryTracker: CaptureTelemetry.Tracker? = null,
    onStillSaved: () -> Unit = {},
    onProgress: (Int, String) -> Unit
): Pair<Bitmap?, String> {
    val stillFile = File(ctx.cacheDir, "live_still_${System.currentTimeMillis()}.jpg")
    val exifTmp = File(ctx.cacheDir, "live_exif_${System.currentTimeMillis()}.jpg")
    val mp4Tmp = File(ctx.cacheDir, "live_vid_${System.currentTimeMillis()}.mp4")
    try {
        val beforeFallback = if (videoRecorder == null) ringBuffer.snapshot(shutterMs - 1500L, shutterMs) else emptyList()
        val ok = captureOnce(ctx, imageCapture, stillFile)
        if (!ok) throw IllegalStateException("静态帧采集失败")
        telemetryTracker?.markFirstFrame(android.os.SystemClock.elapsedRealtime())

        // 1) 静态封面先行显影并立即原子落盘，用户可以立刻在相册看到静态封面
        val coverResult = withContext(Dispatchers.IO) {
            val decoded = if (preserveUltraHdr && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                android.graphics.BitmapFactory.decodeFile(stillFile.absolutePath)
            } else {
                ImageIo.decodeSampled(stillFile.absolutePath, maxEdge = 4096)
            } ?: throw IllegalStateException("静态图解码失败")
            val origGainmap = if (preserveUltraHdr && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                decoded.gainmap
            } else null
            val oriented = fixOrientation(decoded, stillFile.absolutePath)
            if (oriented !== decoded) decoded.recycle()
            val zoomed = cropBitmap(oriented, snapZoom)
            if (zoomed !== oriented) oriented.recycle()
            val cropped = aspectSpec.cropBitmap(zoomed)
            if (keepOriginal && cropped !== zoomed) saveBitmap(ctx, zoomed, readShootingExif(stillFile.absolutePath))
            if (cropped !== zoomed) zoomed.recycle()
            val styled = applyShotStyle(cropped, style)
            if (styled !== cropped) cropped.recycle()

            val (finalStill, upNote) = applyOptional32MpUpscale(styled, targetLocal32Mp)
            var keptGainmap = false
            if (origGainmap != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val aligned = UltraHdrPipeline.transformGainmapToMatch(origGainmap, stillFile.absolutePath, snapZoom, aspectSpec)
                val scaledGm = if (aligned != null && targetLocal32Mp) {
                    UltraHdrPipeline.scaleGainmapForTarget(aligned, finalStill.width, finalStill.height)
                } else aligned
                if (scaledGm != null) {
                    finalStill.gainmap = scaledGm
                    keptGainmap = true
                }
            }

            val shotExif = readShootingExif(stillFile.absolutePath).toMutableMap().apply {
                if (get("iso").isNullOrBlank() && iso != "AUTO") put("iso", iso)
                if (get("shutterSeconds").isNullOrBlank() && shutter != "AUTO") {
                    shutterNanos(shutter).takeIf { it > 0L }?.let {
                        put("shutterSeconds", (it / 1_000_000_000.0).toString())
                    }
                }
            }
            java.io.FileOutputStream(exifTmp).use { out ->
                finalStill.compress(Bitmap.CompressFormat.JPEG, 95, out)
            }
            if (!keptGainmap) {
                writeExifToPath(exifTmp.absolutePath, shotExif)
            }
            val jpegWithExif = exifTmp.readBytes()
            val coverUri = saveJpegBytesReturningUri(ctx, jpegWithExif, namePrefix = "MVIMG")
                ?: throw IllegalStateException("静态封面保存失败")
            telemetryTracker?.markOpenable(android.os.SystemClock.elapsedRealtime(), finalStill.width, finalStill.height)
            Triple(finalStill, jpegWithExif, Triple(coverUri, upNote, keptGainmap))
        }
        val finalStillBmp = coverResult.first
        val jpegWithExif = coverResult.second
        val (coverUri, upNote, keptGainmap) = coverResult.third

        // 静态照已落盘，立即通知上层解锁快门并刷新相册缩略图
        onStillSaved()

        // 2) 后台等待快门后剩余 ~1.5s 片段并封装 Motion Photo
        onProgress(74, "后台采集快门后实况片段…")
        val endMs = shutterMs + 1500L
        delay((endMs - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0L))

        return withContext(Dispatchers.IO) {
            onProgress(86, "封装 Motion Photo XMP…")
            var motion: CloudCameraFilter.Motion? = null
            val msg: String
            if (videoRecorder != null && videoRecorder.isActive) {
                val clip = videoRecorder.exportClipAroundShutter(shutterMs, mp4Tmp, beforeMs = 1500L, afterMs = 1500L)
                if (clip != null && clip.mp4Bytes.isNotEmpty()) {
                    val muxed = MotionPhotoMuxer.buildMotionPhotoBytes(jpegWithExif, clip.mp4Bytes, clip.presentationTimestampUs)
                    val upgraded = UltraHdrPipeline.replaceMediaStoreFileBytes(ctx, coverUri, muxed)
                    if (upgraded) motion = CloudCameraFilter.Motion(clip.mp4Bytes.size, clip.presentationTimestampUs)
                    telemetryTracker?.markFinalPublish(android.os.SystemClock.elapsedRealtime(), finalStillBmp.width, finalStillBmp.height)
                    val resTag = if (maxOf(clip.width, clip.height) >= 1400) "1080p" else "${minOf(clip.width, clip.height)}p"
                    val hdrTag = if (keptGainmap) " · Ultra HDR" else ""
                    msg = if (upgraded) {
                        "实况照片已保存（$resTag · ${String.format(java.util.Locale.US, "%.1fs", clip.durationMs / 1000f)}$hdrTag$upNote）"
                    } else {
                        "实况封装写入受限，已保留静态照$upNote"
                    }
                } else {
                    telemetryTracker?.markFinalPublish(android.os.SystemClock.elapsedRealtime(), finalStillBmp.width, finalStillBmp.height)
                    msg = "视频片段不足，已保留静态照$upNote"
                }
            } else {
                val frames = beforeFallback + ringBuffer.snapshot(shutterMs + 1L, endMs)
                val mp4Bytes = if (frames.size >= 4) {
                    val refFrame = frames.minByOrNull { kotlin.math.abs(it.timestampMs - shutterMs) } ?: frames.first()
                    val stillThumb = Bitmap.createScaledBitmap(finalStillBmp, refFrame.width, refFrame.height, true)
                    val stillPx = IntArray(refFrame.width * refFrame.height)
                    stillThumb.getPixels(stillPx, 0, refFrame.width, 0, 0, refFrame.width, refFrame.height)
                    if (stillThumb !== finalStillBmp) stillThumb.recycle()
                    val lut = CdfColorSync.buildLut(refFrame.pixels, stillPx)
                    MotionPhotoMuxer.encodeFramesToMp4(frames, lut, mp4Tmp, fps = 14)
                } else null
                if (mp4Bytes != null && mp4Bytes.isNotEmpty()) {
                    val startTs = frames.first().timestampMs
                    val presUs = (shutterMs.coerceIn(startTs, frames.last().timestampMs) - startTs) * 1000L
                    val muxed = MotionPhotoMuxer.buildMotionPhotoBytes(jpegWithExif, mp4Bytes, presUs)
                    val upgraded = UltraHdrPipeline.replaceMediaStoreFileBytes(ctx, coverUri, muxed)
                    if (upgraded) motion = CloudCameraFilter.Motion(mp4Bytes.size, presUs)
                    telemetryTracker?.markFinalPublish(android.os.SystemClock.elapsedRealtime(), finalStillBmp.width, finalStillBmp.height)
                    msg = if (upgraded) "实况照片已保存（兼容缓冲 ${frames.size} 帧$upNote）" else "已保留静态照$upNote"
                } else {
                    telemetryTracker?.markFinalPublish(android.os.SystemClock.elapsedRealtime(), finalStillBmp.width, finalStillBmp.height)
                    msg = "实况视频不可用，已保存静态照片$upNote"
                }
            }
            style.onSaved(ctx, coverUri, motion)
            finalStillBmp to msg
        }
    } finally {
        runCatching { if (stillFile.exists()) stillFile.delete() }
        runCatching { if (exifTmp.exists()) exifTmp.delete() }
        runCatching { if (mp4Tmp.exists()) mp4Tmp.delete() }
    }
}

/**
 * CameraX 1.5.3 `OUTPUT_FORMAT_RAW_JPEG` 单次同步双流拍摄辅助：
 * 注意 CameraX 会对同一拍调用 **2 次** `onImageSaved`（一次为 `.dng`、一次为 `.jpg`），
 * 必须等两次都落盘后才恢复协程。
 */
private suspend fun captureRawJpegOnce(
    ctx: Context,
    rawCapture: ImageCapture,
    dngFile: File,
    jpegFile: File,
    timeoutMs: Long = 10_000L
): Boolean {
    return kotlinx.coroutines.withTimeoutOrNull(timeoutMs) {
        suspendCancellableCoroutine { cont ->
            val rawOpts = ImageCapture.OutputFileOptions.Builder(dngFile).build()
            val jpegOpts = ImageCapture.OutputFileOptions.Builder(jpegFile).build()
            val savedCount = java.util.concurrent.atomic.AtomicInteger(0)
            val finished = java.util.concurrent.atomic.AtomicBoolean(false)
            runCatching {
                rawCapture.takePicture(
                    rawOpts,
                    jpegOpts,
                    ContextCompat.getMainExecutor(ctx),
                    object : ImageCapture.OnImageSavedCallback {
                        override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                            if (savedCount.incrementAndGet() >= 2 && finished.compareAndSet(false, true)) {
                                if (cont.isActive) cont.resume(true)
                            }
                        }

                        override fun onError(exception: ImageCaptureException) {
                            Log.e("CameraRaw", "RAW+JPEG 双流拍摄失败: ${exception.message}", exception)
                            if (finished.compareAndSet(false, true) && cont.isActive) {
                                cont.resume(false)
                            }
                        }
                    }
                )
            }.onFailure { err ->
                Log.e("CameraRaw", "调用 takePicture(RAW+JPEG) 异常: ${err.message}", err)
                if (finished.compareAndSet(false, true) && cont.isActive) {
                    cont.resume(false)
                }
            }
        }
    } ?: false
}

/** 读取 JPEG EXIF 旋转角度（0/90/180/270） */
private fun exifRotationDegrees(jpegPath: String): Int = runCatching {
    when (ExifInterface(jpegPath).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
        ExifInterface.ORIENTATION_ROTATE_90 -> 90
        ExifInterface.ORIENTATION_ROTATE_180 -> 180
        ExifInterface.ORIENTATION_ROTATE_270 -> 270
        else -> 0
    }
}.getOrDefault(0)

/**
 * 将解码后的线性 RAW 旋正到与旋正后参考 JPEG 完全一致的宽高朝向：
 * 部分 Android HAL 在 DNG TIFF Orientation 中写 1（未旋转），但实际传感方向需按 JPEG EXIF 旋正。
 */
private fun alignRawToReference(raw: LinearRawImage, jpegPath: String, refOriented: Bitmap): LinearRawImage {
    val rotated = DngRawDecoder.rotateIfNeeded(raw)
    val rawLandscape = rotated.width >= rotated.height
    val refLandscape = refOriented.width >= refOriented.height
    if (rawLandscape == refLandscape) return rotated
    val jpegDeg = exifRotationDegrees(jpegPath)
    return if (jpegDeg != 0) DngRawDecoder.rotateByDegrees(rotated, jpegDeg) else rotated
}

/**
 * 16-bit 线性 RAW 夜景管线（严格区分 3s 全程本地 与 10s 端云协同）：
 *  - **3s（[allowCloud] = false）**：本地采集 → 线性配准融合 → 端侧 5 级 Mertens 金字塔显影直接发布，不受登录/联网状态影响；
 *  - **10s（[allowCloud] = true）**：
 *      1. 先由同一份配准线性素材生成端侧本地基线并立刻保存为可打开照片（同一任务 ID 去重、无重复照片）；
 *      2. 若已登录且在线，上传 16-bit PNG 并协商 `algo_version = "v2"`（14s 超时）；
 *      3. 校验响应版本、尺寸、可解码性，并通过 [NightQualityGate] 在同位置对比暗部彩噪、色斑、亮度与细节；
 *      4. 仅通过质检时原子升级同一 MediaStore 条目，否则保留本地结果并显示「已使用本地结果」。
 */
private suspend fun runRouteBRawNightCapture(
    ctx: Context,
    jobId: String,
    isShaky: () -> Boolean,
    onCaptureFailure: () -> Unit,
    rawCapture: ImageCapture,
    allowCloud: Boolean,
    targetLocal32Mp: Boolean = false,
    telemetryTracker: CaptureTelemetry.Tracker? = null,
    frameCount: Int,
    profileLabel: String,
    estimatedSec: Float,
    toneBoost: Float,
    earlyStopFlag: java.util.concurrent.atomic.AtomicBoolean,
    snapZoom: Float,
    aspectSpec: AspectRatioSpec,
    keepOriginal: Boolean,
    style: CameraFilter,
    iso: String,
    shutter: String,
    onLiveCaptureUpdate: (LiveBracketCaptureState) -> Unit,
    onAcquisitionComplete: () -> Unit,
    onLocalPublished: () -> Unit = {},
    onBackgroundProgress: (Int, String) -> Unit
): Pair<Bitmap?, String> {
    val ts = System.currentTimeMillis()
    val dngFiles = ArrayList<File>(frameCount)
    val jpegFiles = ArrayList<File>(frameCount)
    val startMs = android.os.SystemClock.elapsedRealtime()
    var captured = 0
    var localSnapshot: File? = null
    var retainSnapshot = false

    try {
        val validDngs = ArrayList<File>(frameCount)
        var firstJpeg: File? = null
        try {
            for (idx in 0 until frameCount) {
                val captureBudget = if (allowCloud) 9_000L else 2_850L
                val budgetUsed = android.os.SystemClock.elapsedRealtime() - startMs >= captureBudget
                if (captured >= 2 && (earlyStopFlag.get() || isShaky() || budgetUsed)) {
                    Log.i("CameraRaw", "提前结束 RAW 夜景采集，已采 $captured 帧")
                    break
                }
                val elapsedSec = (android.os.SystemClock.elapsedRealtime() - startMs) / 1000f
                val remSec = (estimatedSec - elapsedSec).coerceAtLeast(0.1f)
                onLiveCaptureUpdate(
                    LiveBracketCaptureState(
                        active = true,
                        mode = CaptureEngineMode.NIGHT_ART,
                        profileLabel = profileLabel,
                        totalFrames = frameCount,
                        capturedFrames = captured,
                        remainingSeconds = remSec,
                        totalSeconds = estimatedSec,
                        progress = ((idx.toFloat() / frameCount.coerceAtLeast(1)) * 0.90f + 0.06f)
                            .coerceIn(0.06f, 0.96f),
                        currentRoleLabel = "拍摄中 #${idx + 1}/$frameCount",
                        shakeShortened = false,
                        canStopEarly = captured >= 2
                    )
                )
                val dng = File(ctx.cacheDir, "night_raw_${ts}_$idx.dng")
                val jpg = File(ctx.cacheDir, "night_ref_${ts}_$idx.jpg")
                dngFiles.add(dng)
                jpegFiles.add(jpg)
                val ok = captureRawJpegOnce(ctx, rawCapture, dng, jpg)
                if (jpg.length() > 1024L && firstJpeg == null) {
                    firstJpeg = jpg
                    telemetryTracker?.markFirstFrame(android.os.SystemClock.elapsedRealtime())
                }
                if (ok && dng.length() > 1024L && jpg.length() > 1024L) {
                    validDngs.add(dng)
                    captured++
                } else {
                    dng.delete()
                    if (captured == 0 && idx >= 1) {
                        onCaptureFailure()
                        if (firstJpeg == null) error("RAW 夜景未返回照片，下次快门使用包围曝光")
                        break
                    }
                }
                if (firstJpeg !== jpg) jpg.delete()
            }
        } finally {
            onAcquisitionComplete()
        }

        val refJpegFile = firstJpeg
            ?: throw IllegalStateException("未采集到有效夜景参考帧")

        return withContext(Dispatchers.Default) {
            onBackgroundProgress(46, "可移动手机 · 解码 ${validDngs.size} 帧线性 RAW…")
            val decRef = ImageIo.decodeSampled(refJpegFile.absolutePath, maxEdge = 4096)
                ?: throw IllegalStateException("参考帧解码失败")
            val refOri = fixOrientation(decRef, refJpegFile.absolutePath)
            if (refOri !== decRef) decRef.recycle()
            val baseExif = readShootingExif(refJpegFile.absolutePath).toMutableMap().apply {
                if (get("iso").isNullOrBlank() && iso != "AUTO") put("iso", iso)
                if (get("shutterSeconds").isNullOrBlank() && shutter != "AUTO") {
                    shutterNanos(shutter).takeIf { it > 0L }?.let {
                        put("shutterSeconds", (it / 1_000_000_000.0).toString())
                    }
                }
            }

            val rawFrames = validDngs.asSequence().mapIndexedNotNull { i, f ->
                val decoded = DngRawDecoder.decodeFile(f) ?: return@mapIndexedNotNull null
                onBackgroundProgress(46 + (i + 1) * 12 / validDngs.size, "可移动手机 · 配准 RAW #${i + 1}/${validDngs.size}…")
                alignRawToReference(decoded, refJpegFile.absolutePath, refOri)
            }
            val merged = MertensPyramidFusion.mergeLinearRawSequence(rawFrames)
            // 释放磁盘 RAW 文件，降低低内存压力
            dngFiles.forEach { runCatching { if (it.exists()) it.delete() } }

            if (merged == null) {
                Log.w("CameraRaw", "所有 DNG 解码均失败，降级本地参考帧增强（不上传普通 JPEG）")
                val fallback = LocalNightTone.apply(refOri).also { if (it !== refOri) refOri.recycle() }
                val z = cropBitmap(fallback, snapZoom).also { if (it !== fallback) fallback.recycle() }
                val asp = aspectSpec.cropBitmap(z)
                if (asp !== z) {
                    if (keepOriginal) saveBitmap(ctx, z, baseExif)
                    z.recycle()
                }
                val styled = applyShotStyle(asp, style).also { if (it !== asp) asp.recycle() }
                val (finalFb, upNote) = applyOptional32MpUpscale(styled, targetLocal32Mp)
                val uri = saveBitmap(
                    ctx, finalFb, baseExif, namePrefix = if (allowCloud) "IMG_NIGHT10S" else "IMG_NIGHT3S"
                )
                val nowDone = android.os.SystemClock.elapsedRealtime()
                if (uri != null) {
                    telemetryTracker?.markOpenable(nowDone, finalFb.width, finalFb.height)
                    telemetryTracker?.markFinalPublish(nowDone, finalFb.width, finalFb.height)
                }
                return@withContext finalFb to if (uri != null) {
                    if (allowCloud) "夜景 10s · 已使用本地结果（无合格线性输入）$upNote" else "夜景 3s 已保存$upNote"
                } else "夜景保存失败"
            }

            onBackgroundProgress(60, "端侧融合 · 校准白平衡并生成本地成片…")
            val (mergedRaw, usedFrames) = merged
            DngRawDecoder.calibrateToReferenceBitmap(mergedRaw, refOri)

            // 无论 3s 还是 10s，始终先由同一份配准线性素材生成端侧本地基线成片！
            val localDeveloped = MertensPyramidFusion.developRawToBitmap(
                raw = mergedRaw,
                refFullRes = refOri,
                isNight = true,
                localNight = !allowCloud
            )

            fun finalizeFromBase(baseBmp: Bitmap, saveOrig: Boolean): Pair<Bitmap, String> {
                val z = cropBitmap(baseBmp, snapZoom)
                if (z !== baseBmp) baseBmp.recycle()
                val asp = aspectSpec.cropBitmap(z)
                if (saveOrig && keepOriginal && asp !== z) saveBitmap(ctx, z, baseExif)
                if (asp !== z) z.recycle()
                val st = applyShotStyle(asp, style)
                if (st !== asp) asp.recycle()
                return applyOptional32MpUpscale(st, targetLocal32Mp)
            }

            val (localFinalBmp, localUpNote) = finalizeFromBase(localDeveloped, saveOrig = true)
            val savedLocalUri = saveBitmap(ctx, localFinalBmp, baseExif, namePrefix = if (allowCloud) "IMG_NIGHT10S" else "IMG_NIGHT3S")
            if (allowCloud && savedLocalUri != null && UserManager.isLoggedIn && !ApiClient.offlineCheck()) {
                localSnapshot = withContext(Dispatchers.IO) {
                    val copy = File(ctx.cacheDir, "night_snapshot_$jobId.jpg")
                    try {
                        checkNotNull(ctx.contentResolver.openInputStream(android.net.Uri.parse(savedLocalUri))).use { input ->
                            copy.outputStream().use { input.copyTo(it) }
                        }
                        copy
                    } catch (e: Exception) {
                        copy.delete()
                        Log.w("CameraRaw", "无法备份本地夜景，跳过替换", e)
                        null
                    }
                }
            }
            val nowLocalOpen = android.os.SystemClock.elapsedRealtime()
            if (savedLocalUri != null) {
                telemetryTracker?.markOpenable(nowLocalOpen, localFinalBmp.width, localFinalBmp.height)
                withContext(Dispatchers.Main) { onLocalPublished() }
            }

            // ===== 3s 全程本地路径：直接发布，绝不发起任何云端请求 =====
            if (!allowCloud) {
                refOri.recycle()
                telemetryTracker?.markFinalPublish(nowLocalOpen, localFinalBmp.width, localFinalBmp.height)
                val msg = if (savedLocalUri != null) {
                    "夜景 3s 本地已保存 · 融合 ${usedFrames} 帧$localUpNote"
                } else "夜景保存失败"
                return@withContext localFinalBmp to msg
            }

            // ===== 10s 端云协同路径：上传 16-bit PNG → 校验版本 → 对比本地基线 → 通过才原子升级 =====
            var encodeMs = 0L
            var uploadAndServerMs = 0L
            var serverDurationMs = 0L
            var downloadMs = 0L
            var qcMs = 0L
            var publishMs = 0L
            var adoptedCloud = false
            var fallbackReason = ""
            var returnedBmp: Bitmap = localFinalBmp
            var finalMsg = if (savedLocalUri != null) "夜景 10s · 已使用本地结果$localUpNote" else "夜景保存失败"

            val original = localSnapshot
            var polishSourceHash: ByteArray? = null
            if (savedLocalUri == null || original == null || !UserManager.isLoggedIn || ApiClient.offlineCheck()) {
                fallbackReason = if (savedLocalUri == null) "local_save_failed"
                else if (!UserManager.isLoggedIn) "not_logged_in"
                else if (ApiClient.offlineCheck()) "offline"
                else "local_snapshot_failed"
            } else {
                val cloudOutcome = kotlinx.coroutines.withTimeoutOrNull(25_000L) {
                    runCatching {
                        onBackgroundProgress(72, "云端处理中 · 编码 16-bit 线性素材…")
                        val tEnc0 = android.os.SystemClock.elapsedRealtime()
                        // 超过 1536px 时先在线性域 2× 盒式降采样（2048×1536 -> 1024×768），PNG 体积降至 ~2MB，
                        // 端侧下载后再经 SNR 门控 restoreReferenceDetail 还原 12.6MP 原生细节
                        val uploadRaw = if (maxOf(mergedRaw.width, mergedRaw.height) > 1536) {
                            DngRawDecoder.downsampleLinear2x(mergedRaw)
                        } else mergedRaw
                        val pngBytes = DngRawDecoder.encodeLinear16BitPng(uploadRaw, maxVal = 2.0f)
                        encodeMs = android.os.SystemClock.elapsedRealtime() - tEnc0
                        Log.i("CameraRaw", "10s 云端线性 16-bit PNG 编码完成: ${uploadRaw.width}x${uploadRaw.height} bytes=${pngBytes.size} cost=${encodeMs}ms")

                        onBackgroundProgress(78, "云端处理中 · 精细降彩噪与显影…")
                        val tUp0 = android.os.SystemClock.elapsedRealtime()
                        val filePart = MultipartBody.Part.createFormData(
                            "file",
                            "night10s_${jobId}.png",
                            pngBytes.toRequestBody("image/png".toMediaType())
                        )
                        val textType = "text/plain".toMediaType()
                        val resp = withContext(Dispatchers.IO) {
                            ApiClient.api.aiNightRaw(
                                file = filePart,
                                mode = "night".toRequestBody(textType),
                                maxVal = "2.0".toRequestBody(textType),
                                framesMerged = usedFrames.toString().toRequestBody(textType),
                                boost = toneBoost.toString().toRequestBody(textType),
                                algoVersion = "v3".toRequestBody(textType)
                            )
                        }
                        uploadAndServerMs = android.os.SystemClock.elapsedRealtime() - tUp0
                        serverDurationMs = resp.duration_ms.toLong()

                        if (resp.algo_version.lowercase() !in setOf("v2", "v3")) {
                            fallbackReason = "server_version_${resp.algo_version.ifBlank { "legacy" }}"
                            return@runCatching null
                        }
                        val fullUrl = ApiClient.resolveImageUrl(resp.output_url)
                        if (fullUrl.isBlank()) {
                            fallbackReason = "empty_output_url"
                            return@runCatching null
                        }

                        onBackgroundProgress(88, "云端处理中 · 下载并执行画质检查…")
                        val tDl0 = android.os.SystemClock.elapsedRealtime()
                        val outBytes = withContext(Dispatchers.IO) { ApiClient.downloadBytes(fullUrl) }
                        downloadMs = android.os.SystemClock.elapsedRealtime() - tDl0
                        if (outBytes == null || outBytes.size < 1024) {
                            fallbackReason = "download_failed"
                            return@runCatching null
                        }
                        val decodedCloud = android.graphics.BitmapFactory.decodeByteArray(outBytes, 0, outBytes.size)
                        if (decodedCloud == null || decodedCloud.width < 64 || decodedCloud.height < 64) {
                            decodedCloud?.recycle()
                            fallbackReason = "decode_failed"
                            return@runCatching null
                        }
                        // 尺寸/方向一致性校验
                        val cloudRatio = decodedCloud.width.toFloat() / decodedCloud.height.toFloat()
                        val refRatio = refOri.width.toFloat() / refOri.height.toFloat()
                        if (abs(cloudRatio - refRatio) > 0.04f) {
                            decodedCloud.recycle()
                            fallbackReason = "aspect_mismatch"
                            return@runCatching null
                        }

                        // 仅对高信噪比清晰边缘恢复原生 12.6MP 细节（不向云端降噪暗部引回参考 JPEG 噪点）
                        val cloudRestored = MertensPyramidFusion.restoreReferenceDetail(
                            hdrBmp = decodedCloud,
                            refFullRes = refOri,
                            naturalAnchor = false,
                            snrGatedForCloudNight = true
                        )
                        val (cloudFinalBmp, cloudUpNote) = finalizeFromBase(cloudRestored, saveOrig = false)

                        // 质量门槛对比（同一位置 256px 缩略图比对亮度、平坦暗区彩噪、低频色斑、中性偏色与细节）
                        val tQc0 = android.os.SystemClock.elapsedRealtime()
                        val qcW = 256
                        val qcH = (qcW * localFinalBmp.height / localFinalBmp.width.coerceAtLeast(1)).coerceIn(64, 320)
                        val locThumb = Bitmap.createScaledBitmap(localFinalBmp, qcW, qcH, true)
                        val cldThumb = Bitmap.createScaledBitmap(cloudFinalBmp, qcW, qcH, true)
                        val locPx = IntArray(qcW * qcH)
                        val cldPx = IntArray(qcW * qcH)
                        locThumb.getPixels(locPx, 0, qcW, 0, 0, qcW, qcH)
                        cldThumb.getPixels(cldPx, 0, qcW, 0, 0, qcW, qcH)
                        if (locThumb !== localFinalBmp) locThumb.recycle()
                        if (cldThumb !== cloudFinalBmp) cldThumb.recycle()
                        val verdict = NightQualityGate.evaluate(locPx, cldPx, qcW, qcH)
                        qcMs = android.os.SystemClock.elapsedRealtime() - tQc0
                        Log.i(
                            "CameraRaw",
                            "夜景 10s 质检 job=$jobId adopt=${verdict.adoptCloud} reason=${verdict.reason} " +
                                "lumaRatio=${"%.2f".format(verdict.lumaRatio)} " +
                                "chroma=${"%.2f".format(verdict.localChromaNoise)}->${"%.2f".format(verdict.cloudChromaNoise)} " +
                                "blotch=${"%.2f".format(verdict.localBlotchNoise)}->${"%.2f".format(verdict.cloudBlotchNoise)} " +
                                "red=${"%.1f".format(verdict.chromaReductionRatio * 100f)}% detail=${"%.2f".format(verdict.detailRatio)}"
                        )
                        if (!verdict.adoptCloud) {
                            cloudFinalBmp.recycle()
                            fallbackReason = "qc_${verdict.reason}"
                            return@runCatching null
                        }

                        Triple(cloudFinalBmp, cloudUpNote, resp.dynamic_range_stops)
                    }.onFailure { err ->
                        if (err is kotlinx.coroutines.CancellationException) throw err
                        fallbackReason = err.javaClass.simpleName
                        Log.w("CameraRaw", "夜景 10s 云端处理回退本地: ${err.message}")
                    }.getOrNull()
                }
                if (cloudOutcome == null && fallbackReason.isBlank()) {
                    fallbackReason = "timeout"
                }
                if (cloudOutcome != null) {
                    val (cloudBmp, cloudUpNote, drStops) = cloudOutcome
                    onBackgroundProgress(95, "画质检查通过 · 保存端云夜景…")
                    val startPublish = android.os.SystemClock.elapsedRealtime()
                    val tmpUpgrade = File(ctx.cacheDir, "night10s_up_$jobId.jpg")
                    try {
                        withContext(Dispatchers.IO) {
                            tmpUpgrade.outputStream().use { check(cloudBmp.compress(Bitmap.CompressFormat.JPEG, 95, it)) }
                            writeExifToPath(tmpUpgrade.absolutePath, baseExif)
                            val expected = photoDigest(tmpUpgrade.inputStream())
                            replaceSavedPhoto(ctx, android.net.Uri.parse(savedLocalUri), original, tmpUpgrade)
                            polishSourceHash = expected
                        }
                        publishMs = android.os.SystemClock.elapsedRealtime() - startPublish
                        adoptedCloud = true
                        localFinalBmp.recycle()
                        returnedBmp = cloudBmp
                        val drText = if (drStops > 1f) " · ${String.format(java.util.Locale.US, "%.1f", drStops)}EV" else ""
                        finalMsg = "夜景 10s 端云降噪已保存 · 融合 ${usedFrames} 帧$drText$cloudUpNote"
                    } catch (e: Exception) {
                        cloudBmp.recycle()
                        if (e is PhotoRecoveryRequired) retainSnapshot = true
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        fallbackReason = e.javaClass.simpleName
                        Log.w("CameraRaw", "夜景 10s 相册更新未完成", e)
                    } finally {
                        tmpUpgrade.delete()
                    }
                }
            }

            refOri.recycle()
            val nowFinal = android.os.SystemClock.elapsedRealtime()
            telemetryTracker?.attachNightStages(
                NightCloudStageTimings(
                    encodeMs = encodeMs,
                    uploadMs = (uploadAndServerMs - serverDurationMs).coerceAtLeast(0L),
                    queueAndServerMs = serverDurationMs,
                    downloadMs = downloadMs,
                    qualityCheckMs = qcMs,
                    publishMs = publishMs,
                    adoptedCloud = adoptedCloud,
                    fallbackReason = fallbackReason
                )
            )
            telemetryTracker?.markFinalPublish(nowFinal, returnedBmp.width, returnedBmp.height)
            val expected = polishSourceHash
            if (adoptedCloud && savedLocalUri != null && expected != null) {
                CloudCameraFilter.enqueueNight(ctx, savedLocalUri, expected)
                finalMsg = "$finalMsg · 等待即梦夜景精修"
            } else if (retainSnapshot) {
                finalMsg = "夜景写回失败，原片备份在 ${localSnapshot?.absolutePath}"
            }
            returnedBmp to finalMsg
        }
    } finally {
        if (!retainSnapshot) localSnapshot?.delete()
        dngFiles.forEach { runCatching { if (it.exists()) it.delete() } }
        jpegFiles.forEach { runCatching { if (it.exists()) it.delete() } }
    }
}
