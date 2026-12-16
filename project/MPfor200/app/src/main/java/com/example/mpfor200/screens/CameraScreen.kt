package com.example.mpfor200.screens

import com.example.mpfor200.ui.theme.AppColor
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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import com.example.mpfor200.imaging.Upscaler
import com.example.mpfor200.tools.CameraHardware
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.example.mpfor200.camera.config.AspectRatioSpec
import com.example.mpfor200.camera.config.CaptureEngineMode
import com.example.mpfor200.camera.config.DeviceBlacklistStore
import com.example.mpfor200.camera.fx.CaptureFxController
import com.example.mpfor200.camera.fx.SaveFlyToThumbOverlay
import com.example.mpfor200.camera.fx.ViewfinderCaptureFxOverlay
import com.example.mpfor200.camera.pipeline.BurstFusionEngine
import com.example.mpfor200.camera.pipeline.CdfColorSync
import com.example.mpfor200.camera.pipeline.LiveFrameRingBuffer
import com.example.mpfor200.camera.pipeline.MotionPhotoMuxer
import com.example.mpfor200.camera.pipeline.NightPlan
import com.example.mpfor200.camera.pipeline.NightStreamSession
import com.example.mpfor200.camera.pipeline.RawDngPipeline
import com.example.mpfor200.camera.pipeline.RawLocalHdr
import com.example.mpfor200.camera.pipeline.SceneAnalyzer
import com.example.mpfor200.imaging.FilterProcessor
import com.example.mpfor200.GalleryActivity
import com.example.mpfor200.imaging.pose.PoseLibrary
import com.example.mpfor200.imaging.pose.PosePreset
import com.example.mpfor200.imaging.pose.PoseAdvice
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
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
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
class CameraActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SettingsManager.init(this)
        enableEdgeToEdge()
        setContent {
            NegativeSpaceTheme {
                CameraScreen(PaddingValues())
            }
        }
    }
}
@Composable
fun CameraScreen(
    innerPadding: PaddingValues,
    /** 「拍同款」请求的滤镜下标；-1 表示没有请求 */
    initialStyleIndex: Int = -1,
    /** 请求序号：同一个滤镜连点两次也要能重新应用 */
    styleRequestToken: Int = 0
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
        CameraContent(innerPadding, initialStyleIndex, styleRequestToken)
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
    styleRequestToken: Int = 0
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
    val view = LocalView.current
    var cameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var camera by remember { mutableStateOf<androidx.camera.core.Camera?>(null) }
    var flashOn by remember { mutableStateOf(false) }
    // 默认「原图」：-1 表示不套滤镜（和发布页、编辑器一致）
    var selectedStyle by rememberSaveable { mutableIntStateOf(-1) }
    var selectedZoom by rememberSaveable { mutableFloatStateOf(1f) }
    // 后置镜头列表（默认只有主摄；借壳包名后会多出超广角，见 CameraHardware.backLenses）
    val backLenses = remember { CameraHardware.backLenses(ctx) }
    var lensId by rememberSaveable { mutableStateOf(backLenses.firstOrNull()?.id ?: "0") }
    var maxHardwareZoom by remember { mutableFloatStateOf(1f) }
    var panel by remember { mutableStateOf<CameraPanel?>(null) }
    var shutterValue by rememberSaveable { mutableStateOf("AUTO") }
    var isoValue by rememberSaveable { mutableStateOf("AUTO") }
    var evIndex by rememberSaveable { mutableIntStateOf(EV_DEFAULT_INDEX) }
    // AI 一键处理开关：打开后每次拍照结束都会自动跑一遍 Agent 流水线
    var aiEnabled by rememberSaveable { mutableStateOf(false) }
    /**
     * 连拍期间锁定 AE / AWB。
     *
     * 为什么必须锁：50MP 模式要连拍 6 帧再做融合，如果每帧的曝光/白平衡还在自动调整，
     * 帧间亮度与色温会漂移，融合出来就是色块和亮度台阶 —— 中值鲁棒加权能压制一部分，
     * 但那是补救，不是解决。锁定后所有帧共用同一组曝光与白平衡参数。
     */
    var burstLockAeAwb by remember { mutableStateOf(false) }
    /** HQ 多帧采集中关闭硬件涂抹降噪与锐化，保留原始高频供 Starlet 小波恢复 */
    var disableHalAnr by remember { mutableStateOf(false) }
    var aspectSpecId by rememberSaveable { mutableStateOf(AspectRatioSpec.RATIO_4_3.id) }
    val aspectSpec = AspectRatioSpec.fromId(aspectSpecId)
    var keepOriginal by rememberSaveable { mutableStateOf(false) }
    var engineModeId by rememberSaveable { mutableStateOf(CaptureEngineMode.STANDARD.id) }
    val engineMode = CaptureEngineMode.fromId(engineModeId)
    val captureFx = remember { CaptureFxController() }
    val liveRingBuffer = remember { LiveFrameRingBuffer() }
    var viewfinderBounds by remember { mutableStateOf<ComposeRect?>(null) }
    var thumbBounds by remember { mutableStateOf<ComposeRect?>(null) }
    var gyroSteady by remember { mutableStateOf(true) }

    // ===== Agent 相关状态 =====
    val agentOrchestrator = remember { AgentOrchestrator() }
    var agentRun by remember { mutableStateOf<AgentRun?>(null) }
    var agentOptions by remember { mutableStateOf<AgentOptions?>(null) }
    var agentSource by remember { mutableStateOf<Bitmap?>(null) }
    var agentJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    // ===== 智能构图与人像取景 =====
    val coachEnabled = remember { mutableStateOf(SettingsManager.aiCoachEnabled) }
    var poseCoachEnabled by rememberSaveable { mutableStateOf(false) }
    var picker by remember { mutableStateOf<PoseAdvice?>(null) }
    val poseSheetOpen = picker != null
    var manualPose by remember { mutableStateOf<PoseAdvice?>(null) }
    val coachVoice = remember { mutableStateOf(SettingsManager.aiCoachVoice) }
    var guide by remember { mutableStateOf(GuideState()) }
    val advice = if (poseCoachEnabled) manualPose?.let { picked ->
        guide.recommendation?.copy(preset = picked.preset) ?: picked.copy(ground = null, anchor = null)
    } ?: guide.recommendation else null
    // 手选倍率独立于本次自动构图。连拍结束或重构图后不在上次结果上继续放大。
    var autoZoom by remember { mutableFloatStateOf(1f) }
    var extraDigitalZoom by remember { mutableFloatStateOf(1f) }
    val currentZoom = selectedZoom * autoZoom
    val frameAnalyzer = remember { CompositionFrameAnalyzer { guide = it } }
    var analysisRevision by remember { mutableIntStateOf(0) }
    var foreground by remember { mutableStateOf(false) }
    var capturing by remember { mutableStateOf(false) }
    var zoomJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var nextReviewAt by remember { mutableLongStateOf(0L) }
    var nextPortraitReviewAt by remember { mutableLongStateOf(0L) }
    val voiceCoach = remember { VoiceCoach() }

    val compositionEnabled = remember { mutableStateOf(SettingsManager.compositionEnabled) }
    val compositionMode = remember { mutableStateOf(SettingsManager.compositionMode) }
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
            selectedStyle = initialStyleIndex
            appliedStyleToken = styleRequestToken
            if (styleRequestToken > 0) statusText = "已套用「${PhotoStyle.fromIndex(initialStyleIndex).label}」风格"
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
    // 分析线程：单线程足够，KEEP_ONLY_LATEST 会帮我们丢旧帧
    val analysisExecutor = remember { java.util.concurrent.Executors.newSingleThreadExecutor() }
    fun resetCoach(keepPortrait: Boolean = false) {
        frameAnalyzer.stop(keepPortrait)
        zoomJob?.cancel()
        zoomJob = null
        autoZoom = 1f
        extraDigitalZoom = 1f
        guide = if (keepPortrait) guide.copy(scene = null, people = null, body = null) else GuideState()
        voiceCoach.stop()
        analysisRevision++
    }

    picker?.let { opened ->
        val preset = opened.preset
        PoseSheet(PoseLibrary.all.indexOf(preset.pose), preset.view, preset.mirrored,
            onDismiss = { picker = null }) { index, angle, flip ->
            manualPose = opened.copy(preset = PosePreset(PoseLibrary.all[index], angle, flip))
            picker = null
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> foreground = true
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> {
                    foreground = false
                    resetCoach()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            frameAnalyzer.stop()
        }
    }

    // 同一锁定帧只请求一次。复核在单独协程等待，相机继续处理每帧位置和场景变化。
    LaunchedEffect(guide.review) {
        val review = guide.review ?: return@LaunchedEffect
        val next = android.os.SystemClock.elapsedRealtime() + 4000L
        if (review.portrait) nextPortraitReviewAt = next else nextReviewAt = next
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
        if (poseCoachEnabled || guide.stage != GuideStage.ALIGNED) return
        if (poseSheetOpen || capturing || !foreground) return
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
    LaunchedEffect(guide.stage, guide.plan, poseCoachEnabled) {
        if (!poseCoachEnabled && guide.stage == GuideStage.ALIGNED) {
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
                cameraProvider = future.get()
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
    LaunchedEffect(previewView, cameraProvider, lensId) {
        val provider = cameraProvider ?: return@LaunchedEffect
        val view = previewView ?: return@LaunchedEffect
        resetCoach()
        // 按 id 选具体物理镜头（主摄 / 超广角）；该 id 不存在时退回默认后摄
        val lensSelector = runCatching {
            CameraSelector.Builder()
                .addCameraFilter { infos ->
                    val hit = infos.filter { Camera2CameraInfo.from(it).cameraId == lensId }
                    if (hit.isNotEmpty()) hit else infos
                }
                .build()
        }.getOrDefault(CameraSelector.DEFAULT_BACK_CAMERA)
        val preview = Preview.Builder()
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

            provider.unbindAll()
            val boundCamera = provider.bindToLifecycle(
                lifecycleOwner,
                lensSelector,
                preview,
                imageCapture,
                analysis
            )
            camera = boundCamera
            imageCapture.flashMode = if (flashOn) {
                ImageCapture.FLASH_MODE_ON
            } else {
                ImageCapture.FLASH_MODE_OFF
            }
            val maxZoom = boundCamera.cameraInfo.zoomState.value?.maxZoomRatio ?: 1f
            maxHardwareZoom = maxZoom.coerceAtLeast(1f)
            val actualZoom = selectedZoom.coerceIn(1f, maxHardwareZoom)
            boundCamera.cameraControl.setZoomRatio(actualZoom)
            Log.d(
                "CameraZoom",
                "相机绑定成功，设备最大倍率=$maxHardwareZoom，选择倍率=$selectedZoom，硬件倍率=$actualZoom，数字倍率=${selectedZoom / actualZoom}"
            )
        } catch (e: Exception) {
            Log.e("CameraX", "绑定失败", e)
        }
    }
    LaunchedEffect(flashOn) {
        imageCapture.flashMode = if (flashOn) {
            ImageCapture.FLASH_MODE_ON
        } else {
            ImageCapture.FLASH_MODE_OFF
        }
    }
    val safeMaxHardwareZoom = maxHardwareZoom.coerceAtLeast(1f)
    val actualHardwareZoom = selectedZoom.coerceIn(1f, safeMaxHardwareZoom)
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
    LaunchedEffect(analysisRevision, coachEnabled.value, poseCoachEnabled, camera, foreground, capturing) {
        if (camera == null || !foreground || !coachEnabled.value || capturing) return@LaunchedEffect
        // 给镜头和数字预览一点收敛时间，再采集同一视野里的帧。
        delay(220)
        while (abs(animatedDigitalZoom - digitalZoom) > 0.01f) delay(32)
        val network = ctx.getSystemService(android.net.ConnectivityManager::class.java)
        val online = network?.getNetworkCapabilities(network.activeNetwork)
            ?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        val earliest = if (poseCoachEnabled) nextPortraitReviewAt else nextReviewAt
        val review = UserManager.isLoggedIn && online && !ApiClient.offlineCheck() &&
            android.os.SystemClock.elapsedRealtime() >= earliest
        frameAnalyzer.start(selectedZoom, safeMaxHardwareZoom, poseCoachEnabled, review)
    }
    LaunchedEffect(selectedZoom, camera, safeMaxHardwareZoom, analysisRevision, capturing) {
        if (capturing || guide.stage == GuideStage.ZOOMING || guide.stage == GuideStage.READY) return@LaunchedEffect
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
    // 风格统一由 PhotoStyle 枚举驱动，不再靠"列表下标"和 FilterProcessor 对齐
    // 滤镜选项：-1 = 原图，其余是 PhotoStyle.ALL 的下标（0..7）
    val styleChoices = remember { listOf(-1) + PhotoStyle.ALL.indices.toList() }
    val zoomOptions = listOf(
        1f,
        2f,
        5f,
        10f,
        20f,
        50f,
        100f,
        120f
    )
    val shutterOptions = listOf("AUTO","1/1000","1/500","1/250","1/125","1/60","1/30","1/15","1/8","1/4","1/2","1s")
    val isoOptions = listOf("AUTO","100","200","400","800","1600","3200","6400")
    val tiers = listOf(0, 32, 50, 200)
    var currentTier by remember {
        mutableIntStateOf(when {
            SettingsManager.multiFrameSuperRes -> SettingsManager.superResolutionTargetMp
            SettingsManager.superResolution32 -> 32
            else -> 0
        })
    }
    val mode = when {
        !coachEnabled.value -> CameraMode.PHOTO
        poseCoachEnabled -> CameraMode.PORTRAIT
        else -> CameraMode.FRAME
    }
    fun setMode(next: CameraMode) {
        if (capturing) return
        resetCoach()
        manualPose = null
        picker = null
        coachEnabled.value = next != CameraMode.PHOTO
        SettingsManager.aiCoachEnabled = coachEnabled.value
        poseCoachEnabled = next == CameraMode.PORTRAIT
    }
    fun setZoom(zoom: Float) {
        if (capturing) return
        resetCoach(keepPortrait = poseCoachEnabled && guide.recommendation != null &&
            (guide.scene != null || guide.stage == GuideStage.LOST))
        selectedZoom = zoom
        statusText = if (zoom > safeMaxHardwareZoom) "${formatZoom(zoom)} 数字裁切" else ""
    }
    fun togglePanel(item: CameraPanel) {
        if (!capturing) panel = item.takeUnless { panel == it }
    }
    fun selectOption(item: CameraPanel, index: Int) {
        if (capturing || panel != item) return
        when (item) {
            CameraPanel.ZOOM -> setZoom(zoomOptions[index])
            CameraPanel.FILTER -> {
                selectedStyle = styleChoices[index]
                val style = PhotoStyle.fromIndex(selectedStyle)
                statusText = "${style.label} · ${style.desc}"
            }
            CameraPanel.RESOLUTION -> {
                val tier = tiers[index]
                currentTier = tier
                SettingsManager.superResolution32 = tier == 32
                SettingsManager.multiFrameSuperRes = tier == 50 || tier == 200
                if (tier == 50 || tier == 200) SettingsManager.superResolutionTargetMp = tier
                statusText = when (tier) {
                    32 -> "32MP · 本地插值放大"
                    50, 200 -> "${tier}MP · 连拍 6 帧并上传融合"
                    else -> "标准单张拍摄"
                }
            }
            CameraPanel.SHUTTER -> shutterValue = shutterOptions[index]
            CameraPanel.ISO -> isoValue = isoOptions[index]
            CameraPanel.EV -> evIndex = index
        }
    }
    androidx.activity.compose.BackHandler(panel != null && !poseSheetOpen) { panel = null }
    fun applyCameraControls() {
        val currentCamera = camera ?: return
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
            // 所以：任一参数为手动，就整体切 AE_OFF，另一项用安全默认值补齐。
            val isoManual = isoValue != "AUTO"
            val shutterManual = shutterValue != "AUTO"
            if (isoManual || shutterManual) {
                builder.setCaptureRequestOption(
                    android.hardware.camera2.CaptureRequest.CONTROL_AE_MODE,
                    android.hardware.camera2.CaptureRequest.CONTROL_AE_MODE_OFF
                )
                val iso = if (isoManual) isoValue.toInt() else 200
                val nanos = if (shutterManual) shutterNanos(shutterValue) else 16_666_667L
                builder.setCaptureRequestOption(
                    android.hardware.camera2.CaptureRequest.SENSOR_SENSITIVITY,
                    iso
                )
                builder.setCaptureRequestOption(
                    android.hardware.camera2.CaptureRequest.SENSOR_EXPOSURE_TIME,
                    nanos.coerceAtLeast(1_000L)
                )
            } else {
                builder.setCaptureRequestOption(
                    android.hardware.camera2.CaptureRequest.CONTROL_AE_MODE,
                    android.hardware.camera2.CaptureRequest.CONTROL_AE_MODE_ON
                )
            }

            // 连拍期间锁 AE/AWB：冻结当前已收敛的曝光与白平衡，保证多帧参数一致。
            // 手动曝光时 AE_LOCK 无意义（AE 已经 OFF），所以只在 AUTO 下加锁。
            if (burstLockAeAwb && !isoManual && !shutterManual) {
                builder.setCaptureRequestOption(
                    android.hardware.camera2.CaptureRequest.CONTROL_AE_LOCK,
                    true
                )
                builder.setCaptureRequestOption(
                    android.hardware.camera2.CaptureRequest.CONTROL_AWB_LOCK,
                    true
                )
            }
            // HQ 多帧采样阶段关闭 HAL 层硬件降噪/涂抹与锐化（遵守硬件黑名单降级）
            if (disableHalAnr && !DeviceBlacklistStore.isBroken(ctx, "anr_off", lensId)) {
                runCatching {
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

            camera2Control.setCaptureRequestOptions(builder.build())
        } catch (e: Exception) {
            Log.e("CameraPro", "专业参数设置失败", e)
        }
    }
    LaunchedEffect(shutterValue, isoValue, evIndex, camera, burstLockAeAwb, disableHalAnr) {
        applyCameraControls()
    }

    /** 启动一次 Agent 流水线：分析 → 处理 → 文案 → 上传 → 等待确认 */
    fun launchAgent(
        source: Bitmap,
        options: AgentOptions,
        shutter: String,
        iso: String,
        ev: String
    ) {
        if (!UserManager.isLoggedIn) {
            Toast.makeText(ctx, "请先登录后再使用 AI 一键处理", Toast.LENGTH_SHORT).show()
            return
        }
        val run = AgentRun(intent = options.userIntent)
        run.sourcePath = try {
            ImageIo.saveToCache(ctx, source, "agent_src_${run.id}.jpg").absolutePath
        } catch (e: Exception) {
            Log.w("CameraAgent", "保存原图失败", e)
            null
        }
        agentRun = run
        agentOptions = options
        agentSource = source

        agentJob?.cancel()
        agentJob = pipelineScope.launch {
            try {
                val gps = if (SettingsManager.autoTagLocation) getLastKnownLocation(ctx) else null
                val locName = gps?.let { (lat, lon) -> reverseGeocode(ctx, lat, lon) } ?: ""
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
    val mainLens = remember(backLenses) { backLenses.firstOrNull() }
    val ultraWideLens = remember(backLenses) {
        backLenses.firstOrNull { it.label == "超广角" } ?: backLenses.getOrNull(1)
    }
    val hasUltraWide = ultraWideLens != null
    val isUltraWideActive = hasUltraWide && lensId == ultraWideLens?.id
    val effectiveZoom = if (isUltraWideActive) {
        (0.5f * currentZoom).coerceIn(0.5f, 0.99f)
    } else {
        currentZoom
    }

    var watermarkEnabled by remember { mutableStateOf(SettingsManager.watermarkEnabled) }
    var latestPhotoUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var photoRefreshTick by remember { mutableIntStateOf(0) }

    // FAST 模式有界异步保存队列（上限 4 帧，满载时丢最旧防止连拍堆爆内存）
    val fastSaveChannel = remember {
        Channel<FastShotJob>(capacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    }
    LaunchedEffect(Unit) {
        for (job in fastSaveChannel) {
            val savedNote = withContext(Dispatchers.IO) {
                processFastShotJob(ctx, job)
            }
            if (savedNote != null) {
                statusText = savedNote
                photoRefreshTick++
            }
        }
    }

    // LIVE 动态照片模式：轻量级后台环形帧采样（约 12~15fps，长边 480px，离场自动清空释放内存）
    LaunchedEffect(engineMode, foreground, previewView, aspectSpecId) {
        if (engineMode != CaptureEngineMode.LIVE || !foreground) {
            liveRingBuffer.clear()
            return@LaunchedEffect
        }
        val pv = previewView ?: return@LaunchedEffect
        while (engineMode == CaptureEngineMode.LIVE && foreground) {
            val bmp = pv.bitmap
            if (bmp != null) {
                withContext(Dispatchers.Default) {
                    val cropped = aspectSpec.cropBitmap(bmp)
                    liveRingBuffer.pushBitmap(cropped)
                    if (cropped !== bmp) cropped.recycle()
                    bmp.recycle()
                }
            }
            delay(75L)
        }
    }

    // 夜景 ART 陀螺仪稳定度监测（仅在夜景模式 + 前台注册，退出即注销零耗电）
    DisposableEffect(engineMode, foreground) {
        if (engineMode != CaptureEngineMode.NIGHT_ART || !foreground) {
            gyroSteady = true
            return@DisposableEffect onDispose {}
        }
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as? android.hardware.SensorManager
        val gyro = sm?.getDefaultSensor(android.hardware.Sensor.TYPE_GYROSCOPE)
        if (sm == null || gyro == null) {
            gyroSteady = true
            return@DisposableEffect onDispose {}
        }
        var ema = 0f
        val listener = object : android.hardware.SensorEventListener {
            override fun onSensorChanged(event: android.hardware.SensorEvent) {
                val mag = kotlin.math.sqrt(
                    event.values[0] * event.values[0] +
                        event.values[1] * event.values[1] +
                        event.values[2] * event.values[2]
                )
                ema = ema * 0.8f + mag * 0.2f
                gyroSteady = ema < 0.22f
            }
            override fun onAccuracyChanged(sensor: android.hardware.Sensor?, accuracy: Int) = Unit
        }
        sm.registerListener(listener, gyro, android.hardware.SensorManager.SENSOR_DELAY_UI)
        onDispose { sm.unregisterListener(listener) }
    }

    LaunchedEffect(photoRefreshTick) {
        latestPhotoUri = withContext(Dispatchers.IO) { queryLatestGalleryPhoto(ctx) }
    }

    fun setUnifiedZoom(target: Float) {
        if (capturing) return
        if (hasUltraWide && target < 0.96f) {
            if (!isUltraWideActive) {
                resetCoach(keepPortrait = poseCoachEnabled && guide.recommendation != null &&
                    (guide.scene != null || guide.stage == GuideStage.LOST))
                lensId = ultraWideLens!!.id
            }
            selectedZoom = (target / 0.5f).coerceIn(1f, 1.92f)
            statusText = if (abs(target - 0.5f) < 0.06f) "0.5× 超广角镜头" else ""
        } else {
            if (isUltraWideActive) {
                resetCoach(keepPortrait = poseCoachEnabled && guide.recommendation != null &&
                    (guide.scene != null || guide.stage == GuideStage.LOST))
                lensId = mainLens?.id ?: "0"
            }
            setZoom(target.coerceIn(1f, 120f))
        }
    }

    val gridChoices = remember {
        listOf(
            Triple("", "关闭", "不显示构图辅助线"),
            Triple("thirds", "三分", "三分法井字构图线，主体落在交叉点更稳"),
            Triple("golden", "黄金", "黄金分割比例线（0.618），视觉更柔和"),
            Triple("diagonal", "对角", "对角线引导，强化纵深与动感"),
            Triple("center", "中心", "中心十字定位，适合对称构图"),
            Triple("level", "水平仪", "实时姿态水平仪，保持地平线端正")
        )
    }
    val currentGridIndex = if (!compositionEnabled.value) 0
    else gridChoices.indexOfFirst { it.first == compositionMode.value }.coerceAtLeast(1)
    val currentGridShort = gridChoices.getOrNull(currentGridIndex)?.second ?: "网格"

    val evText = EV_OPTIONS.getOrNull(evIndex) ?: "0.0"
    val manual = isoValue != "AUTO" || shutterValue != "AUTO" || evIndex != EV_DEFAULT_INDEX
    val hasNonDefaultParams = manual || currentTier != 0 || selectedStyle != -1 ||
        compositionEnabled.value || aspectSpec != AspectRatioSpec.RATIO_4_3 ||
        engineMode != CaptureEngineMode.STANDARD

    fun openOptionSheet(kind: CameraOptionKind) {
        if (capturing) return
        paramsDrawerOpen = false
        zoomDialExpanded = false
        activeOption = kind.takeUnless { activeOption == it }
    }

    fun buildOptionItems(kind: CameraOptionKind): Pair<List<CameraOptionItem>, Int> = when (kind) {
        CameraOptionKind.RESOLUTION -> {
            val items = listOf(
                CameraOptionItem("12 MP", "12 MP", "主摄原生 12.6MP 单张直出，极速响应。"),
                CameraOptionItem("32 MP", "32 MP", "端侧 Lanczos3 + 降噪 + USM 经典超分，离线可用。"),
                CameraOptionItem("50 MP", "50 MP", "高速连拍 4 帧（锐度筛选）→ 仿射配准融合 + 并行 ESPCN×2 细节精修。"),
                CameraOptionItem("200 MP", "200 MP", "高速连拍 4 帧 → ESPCN×2 锐利基图 + 二阶段 200MP 边缘细节重建。")
            )
            items to tiers.indexOf(currentTier).coerceAtLeast(0)
        }
        CameraOptionKind.FILTER -> {
            val items = PhotoStyle.CHOICES.map { s ->
                CameraOptionItem(s.label, s.label, s.desc)
            }
            items to styleChoices.indexOf(selectedStyle).coerceAtLeast(0)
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
            CameraOptionKind.RESOLUTION -> {
                val tier = tiers.getOrElse(index) { 0 }
                currentTier = tier
                SettingsManager.superResolution32 = tier == 32
                SettingsManager.multiFrameSuperRes = tier == 50 || tier == 200
                if (tier == 50 || tier == 200) SettingsManager.superResolutionTargetMp = tier
                statusText = when (tier) {
                    32 -> "32MP · 本地经典超分"
                    50, 200 -> "${tier}MP · 4 帧高速仿射超分"
                    else -> "12MP · 原生直出"
                }
            }
            CameraOptionKind.FILTER -> {
                selectedStyle = styleChoices.getOrElse(index) { -1 }
                val style = PhotoStyle.fromIndex(selectedStyle)
                statusText = "${style.label} · ${style.desc}"
            }
            CameraOptionKind.ASPECT -> {
                val chosen = AspectRatioSpec.entries.getOrElse(index) { AspectRatioSpec.RATIO_4_3 }
                aspectSpecId = chosen.id
                statusText = "画幅：${chosen.label}"
            }
            CameraOptionKind.ENGINE -> {
                val chosen = CaptureEngineMode.entries.getOrElse(index) { CaptureEngineMode.STANDARD }
                engineModeId = chosen.id
                statusText = when (chosen) {
                    CaptureEngineMode.HQ_RAW -> {
                        val hasRaw = RawDngPipeline.hasRawCapability(ctx, lensId)
                        if (hasRaw) "HQ RAW · 支持 16-bit DNG + 线性 HDR"
                        else "HQ RAW · 本机降级至线性高宽容度 HDR"
                    }
                    else -> "${chosen.label} · ${chosen.desc.take(18)}"
                }
            }
            CameraOptionKind.EV -> evIndex = index.coerceIn(0, EV_OPTIONS.lastIndex)
            CameraOptionKind.SHUTTER -> shutterValue = shutterOptions.getOrElse(index) { "AUTO" }
            CameraOptionKind.ISO -> isoValue = isoOptions.getOrElse(index) { "AUTO" }
            CameraOptionKind.GRID -> {
                val (key, label, _) = gridChoices.getOrElse(index) { gridChoices.first() }
                val on = key.isNotEmpty()
                compositionEnabled.value = on
                SettingsManager.compositionEnabled = on
                if (on) {
                    compositionMode.value = key
                    SettingsManager.compositionMode = key
                }
                statusText = if (on) "构图线：$label" else "构图线已关闭"
            }
        }
    }

    androidx.activity.compose.BackHandler(
        (activeOption != null || paramsDrawerOpen || zoomDialExpanded) && !poseSheetOpen
    ) {
        activeOption = null
        paramsDrawerOpen = false
        zoomDialExpanded = false
    }

    Box(
        Modifier.fillMaxSize().background(Bg).padding(innerPadding)
            .consumeWindowInsets(innerPadding).safeDrawingPadding()
    ) {
        CameraLight(cameraGlass)
        Column(
            Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // ==================== 1. 顶部栏（闪光 | 可变选项胶囊 | AI） ====================
            CameraTopBarV2(
                backdrop = cameraGlass,
                flashOn = flashOn,
                aiEnabled = aiEnabled,
                resolutionTier = currentTier,
                filterLabel = if (selectedStyle == -1) null else PhotoStyle.fromIndex(selectedStyle).label,
                aspectSpec = aspectSpec,
                engineMode = engineMode,
                evText = evText,
                isoValue = isoValue,
                shutterValue = shutterValue,
                gridEnabled = compositionEnabled.value,
                gridShortLabel = currentGridShort,
                activeOption = activeOption,
                onToggleFlash = { if (!capturing) flashOn = !flashOn },
                onToggleAi = {
                    if (!capturing) {
                        aiEnabled = !aiEnabled
                        statusText = if (aiEnabled) "AI 处理已开启 · 拍摄后自动增强" else "AI 处理已关闭"
                    }
                },
                onOpenOption = ::openOptionSheet
            )

            // ==================== 2. 较大圆角取景预览框 + 底部悬浮变焦（图 1 & 图 2） ====================
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    Modifier
                        .aspectRatio(3f / 4f, matchHeightConstraintsFirst = true)
                        .onGloballyPositioned { coords ->
                            viewfinderBounds = coords.boundsInRoot()
                        }
                        .testTag("cameraPreview")
                        .clip(RoundedCornerShape(24.dp))
                        .background(Color.Black)
                        .border(0.8.dp, AppColor.stroke.copy(alpha = 0.65f), RoundedCornerShape(24.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            // 轻点取景画面收起已展开的参数/选项/弧形刻度盘
                            if (activeOption != null) activeOption = null
                            if (paramsDrawerOpen) paramsDrawerOpen = false
                            if (zoomDialExpanded) zoomDialExpanded = false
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
                                scaleX = animatedDigitalZoom * extraDigitalZoom
                                scaleY = scaleX
                            }
                            .background(Color.Black)
                    )
                    if (!poseCoachEnabled) CompositionGuides(enabled = compositionEnabled.value, mode = compositionMode.value)
                    // 暗房负片显影动效 + FAST 瞬时快门帘 + HQ/夜景多帧 HUD（位于画幅遮罩之下，1:1 像素对齐零跳变）
                    ViewfinderCaptureFxOverlay(controller = captureFx)
                    // 实时画幅裁切遮罩（XPAN 65:24 / 1:1 / 16:9 / 3:2）
                    AspectRatioMaskOverlay(aspectSpec = aspectSpec)
                    if (coachEnabled.value && !capturing) {
                        if (poseCoachEnabled) {
                            if (advice != null) {
                                PoseOverlay(advice, manualPose != null, guide.people, guide.body, guide.scene) {
                                    manualPose = advice.copy(preset = it)
                                }
                            }
                            PortraitControls(guide, advice != null,
                                onChangePose = {
                                    activeOption = null
                                    paramsDrawerOpen = false
                                    picker = advice
                                },
                                onRestart = {
                                    manualPose = null
                                    nextPortraitReviewAt = 0L
                                    resetCoach()
                                })
                        } else {
                            CoachOverlay(guide, currentZoom) {
                                resetCoach()
                                statusText = "重新分析构图…"
                            }
                        }
                    }
                    // 超长焦画中画取景雷达（>= 10× 激活，最高 120× / 3120MM）
                    if (!isUltraWideActive && advice == null) {
                        ZoomPipRadarOverlay(
                            effectiveZoom = effectiveZoom,
                            maxHardwareZoom = safeMaxHardwareZoom,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(10.dp)
                        )
                    }
                    if (!isUltraWideActive && effectiveZoom < 9.8f && selectedZoom > safeMaxHardwareZoom && advice == null) {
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
                    if (statusText.isNotEmpty()) {
                        Text(
                            statusText,
                            Modifier
                                .align(Alignment.BottomCenter)
                                .alpha(statusAlpha)
                                .padding(
                                    horizontal = 12.dp,
                                    vertical = if (zoomDialExpanded) 156.dp else if (coachEnabled.value) 96.dp else 64.dp
                                )
                                .background(Color.Black.copy(0.62f), RoundedCornerShape(18.dp))
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            color = Color.White
                        )
                    }

                    // 悬浮在取景框底部的变焦条 / 图 2 半圆弧滑动刻度盘
                    if (!capturing && !paramsDrawerOpen) {
                        CameraZoomControlV2(
                            effectiveZoom = effectiveZoom,
                            hasUltraWide = hasUltraWide,
                            dialExpanded = zoomDialExpanded,
                            onDialExpandedChange = { open ->
                                zoomDialExpanded = open
                                if (open) {
                                    activeOption = null
                                    paramsDrawerOpen = false
                                }
                            },
                            onZoomChange = ::setUnifiedZoom,
                            modifier = Modifier.align(Alignment.BottomCenter)
                        )
                    }
                }
            }

            // ==================== 3. 功能快速切换条 + 4. 快门控制行 ====================
            Column(
                Modifier
                    .fillMaxWidth()
                    .testTag("cameraControls")
                    .padding(top = 6.dp, bottom = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                CameraModeStripV2(
                    backdrop = cameraGlass,
                    mode = mode,
                    onModeChange = { next ->
                        activeOption = null
                        paramsDrawerOpen = false
                        setMode(next)
                    }
                )
                CameraShutterRowV2(
                    backdrop = cameraGlass,
                    latestPhotoUri = latestPhotoUri,
                    capturing = capturing,
                    paramsExpanded = paramsDrawerOpen,
                    hasActiveParams = hasNonDefaultParams,
                    onThumbBoundsChanged = { thumbBounds = it },
                    onOpenGallery = { ctx.startActivity(Intent(ctx, GalleryActivity::class.java)) },
                    onToggleParams = {
                        if (!capturing) {
                            activeOption = null
                            zoomDialExpanded = false
                            paramsDrawerOpen = !paramsDrawerOpen
                        }
                    },
                    onShutter = {
                        val isFastMode = engineMode == CaptureEngineMode.FAST && currentTier != 50 && currentTier != 200
                        if (camera == null || (!isFastMode && capturing)) return@CameraShutterRowV2
                        panel = null
                        activeOption = null
                        paramsDrawerOpen = false
                        zoomDialExpanded = false
                        AppHaptics.shutter(view)

                        // 在按快门这一刻冻结视野与参数快照，拍摄期间禁止旧帧或网络回包再推动镜头。
                        val hardware = camera?.cameraInfo?.zoomState?.value?.zoomRatio ?: actualHardwareZoom
                        val snapZoom = if (poseCoachEnabled) animatedDigitalZoom
                            else guide.captureZoom(animatedDigitalZoom, hardware)
                        val snapSelectedZoom = if (isUltraWideActive) 0.5f * hardware * snapZoom else hardware * snapZoom
                        val snapTier = currentTier
                        val snapAspect = aspectSpec
                        val snapKeepOrig = keepOriginal
                        val snapEngine = engineMode
                        val snapStyleIndex = selectedStyle
                        val snapShutter = shutterValue
                        val snapIso = isoValue
                        val snapEv = EV_OPTIONS.getOrNull(evIndex) ?: "0.0"
                        val snapStyle = PhotoStyle.fromIndex(selectedStyle)
                        val snapLensId = lensId
                        val runAgent = aiEnabled
                        val rot = previewView?.display?.rotation ?: android.view.Surface.ROTATION_0
                        imageCapture.targetRotation = rot
                        resetCoach()

                        // ===== 1. 50MP / 200MP 服务端异步多帧超分（含锐度优选首帧重排） =====
                        if (snapTier == 50 || snapTier == 200) {
                            flashAnimating = true
                            capturing = true
                            statusText = "准备连拍..."
                            hires50Scope.launch {
                                var collectingFrames = true
                                try {
                                    captureHires50(
                                        ctx = ctx,
                                        imageCapture = imageCapture,
                                        lensId = snapLensId,
                                        rotationProvider = { previewView?.display?.rotation ?: android.view.Surface.ROTATION_0 },
                                        onStatus = { statusText = it },
                                        onAeAwbLock = { burstLockAeAwb = it },
                                        onDisableAnr = { disableHalAnr = it },
                                        targetMp = snapTier,
                                        remainingZoom = snapZoom,
                                        onFramesCaptured = {
                                            collectingFrames = false
                                            capturing = false
                                        }
                                    )
                                    photoRefreshTick++
                                } finally {
                                    if (collectingFrames) capturing = false
                                }
                            }
                            return@CameraShutterRowV2
                        }

                        // ===== 2. FAST 极速抓拍：110ms 非阻塞黑帘 + 有界异步队列，支持连续高速连拍 =====
                        if (snapEngine == CaptureEngineMode.FAST) {
                            captureFx.triggerFastCurtain()
                            val tempFile = File(ctx.cacheDir, "fast_shot_${System.currentTimeMillis()}.jpg")
                            val outputOptions = ImageCapture.OutputFileOptions.Builder(tempFile).build()
                            imageCapture.takePicture(
                                outputOptions,
                                ContextCompat.getMainExecutor(ctx),
                                object : ImageCapture.OnImageSavedCallback {
                                    override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                                        fastSaveChannel.trySend(
                                            FastShotJob(
                                                file = tempFile,
                                                digitalZoom = snapZoom,
                                                selectedZoom = snapSelectedZoom,
                                                aspectSpec = snapAspect,
                                                keepOriginal = snapKeepOrig,
                                                style = snapStyle,
                                                iso = snapIso,
                                                shutter = snapShutter
                                            )
                                        )
                                    }
                                    override fun onError(exception: ImageCaptureException) {
                                        if (tempFile.exists()) tempFile.delete()
                                        statusText = "极速抓拍失败"
                                        Log.e("CameraFast", "FAST 拍摄失败", exception)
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

                        // ===== 3. HQ 多帧融合 + Starlet À Trous 空洞小波精修 =====
                        if (snapEngine == CaptureEngineMode.HQ) {
                            startDarkroomFx(CaptureEngineMode.HQ, "锁定曝光采集 4 帧…")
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
                                        onAeAwbLock = { burstLockAeAwb = it },
                                        onDisableAnr = { disableHalAnr = it },
                                        onProgress = { pct, label -> captureFx.updateProgress(pct, label) }
                                    )
                                    processed = bmp
                                    statusText = msg
                                    photoRefreshTick++
                                    captureFx.completeCapture(bmp)
                                } catch (e: Exception) {
                                    Log.e("CameraHQ", "HQ 多帧失败", e)
                                    statusText = "HQ 多帧失败：${e.message}"
                                    captureFx.cancel()
                                } finally {
                                    capturing = false
                                }
                                val base = processed
                                if (runAgent && base != null && !base.isRecycled) {
                                    val options = AgentOptions(
                                        style = PhotoStyle.fromIndex(snapStyleIndex),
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

                        // ===== 4. 夜景 ART：流式线性光累加 + Reinhard-Knee 暗调映射 =====
                        if (snapEngine == CaptureEngineMode.NIGHT_ART) {
                            startDarkroomFx(CaptureEngineMode.NIGHT_ART, "准备流式夜景采集…")
                            pipelineScope.launch {
                                var processed: Bitmap? = null
                                try {
                                    val (bmp, msg) = runNightArtCapture(
                                        ctx = ctx,
                                        imageCapture = imageCapture,
                                        steady = gyroSteady,
                                        snapZoom = snapZoom,
                                        aspectSpec = snapAspect,
                                        keepOriginal = snapKeepOrig,
                                        style = snapStyle,
                                        iso = snapIso,
                                        shutter = snapShutter,
                                        onAeAwbLock = { burstLockAeAwb = it },
                                        onProgress = { pct, label -> captureFx.updateProgress(pct, label) }
                                    )
                                    processed = bmp
                                    statusText = msg
                                    photoRefreshTick++
                                    captureFx.completeCapture(bmp)
                                } catch (e: Exception) {
                                    Log.e("CameraNight", "夜景 ART 失败", e)
                                    statusText = "夜景 ART 失败：${e.message}"
                                    captureFx.cancel()
                                } finally {
                                    capturing = false
                                }
                                val base = processed
                                if (runAgent && base != null && !base.isRecycled) {
                                    val options = AgentOptions(
                                        style = PhotoStyle.fromIndex(snapStyleIndex),
                                        upscale = SettingsManager.resolutionUpscale,
                                        caption = SettingsManager.autoCaption,
                                        upload = true,
                                        autoPublish = SettingsManager.autoPublish,
                                        maxEdge = 2560,
                                        watermark = SettingsManager.watermarkEnabled,
                                        watermarkText = UserManager.username,
                                        userIntent = "把这张夜景 ART 照片处理到最好并配文案"
                                    )
                                    launchAgent(base, options, snapShutter, snapIso, snapEv)
                                }
                            }
                            return@CameraShutterRowV2
                        }

                        // ===== 5. LIVE 动态照片：环形缓冲 3s + CDF 影调同步 + Motion Photo XMP 封装 =====
                        if (snapEngine == CaptureEngineMode.LIVE) {
                            val shutterMs = System.currentTimeMillis()
                            startDarkroomFx(CaptureEngineMode.LIVE, "采集静态高清帧…")
                            pipelineScope.launch {
                                try {
                                    val (bmp, msg) = runLivePhotoCapture(
                                        ctx = ctx,
                                        imageCapture = imageCapture,
                                        ringBuffer = liveRingBuffer,
                                        shutterMs = shutterMs,
                                        snapZoom = snapZoom,
                                        aspectSpec = snapAspect,
                                        style = snapStyle,
                                        iso = snapIso,
                                        shutter = snapShutter,
                                        onProgress = { pct, label -> captureFx.updateProgress(pct, label) }
                                    )
                                    statusText = msg
                                    photoRefreshTick++
                                    captureFx.completeCapture(bmp)
                                } catch (e: Exception) {
                                    Log.e("CameraLive", "实况照片失败", e)
                                    statusText = "实况照片失败：${e.message}"
                                    captureFx.cancel()
                                } finally {
                                    capturing = false
                                }
                            }
                            return@CameraShutterRowV2
                        }

                        // ===== 6. HQ RAW / 标准显影：均走暗房 AGSL 负片显影 → 中性灰 → 弹簧飞入相册 =====
                        startDarkroomFx(
                            snapEngine,
                            if (snapEngine == CaptureEngineMode.HQ_RAW) "线性 RAW 局部 HDR 显影…" else "暗房显影中…"
                        )
                        val tempFile = File(ctx.cacheDir, "negative_space_${System.currentTimeMillis()}.jpg")
                        val outputOptions = ImageCapture.OutputFileOptions.Builder(tempFile).build()
                        imageCapture.takePicture(
                            outputOptions,
                            ContextCompat.getMainExecutor(ctx),
                            object : ImageCapture.OnImageSavedCallback {
                                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                                    capturing = false
                                    pipelineScope.launch {
                                        var processed: Bitmap? = null
                                        val shootFix = try {
                                            com.example.mpfor200.tools.LocationHelper
                                                .locateDetailed(ctx, timeoutMs = 2000L)
                                        } catch (e: Exception) {
                                            null
                                        }

                                        val result = withContext(Dispatchers.IO) {
                                            try {
                                                captureFx.updateProgress(35, "解码与画幅裁切…")
                                                val decoded = ImageIo.decodeSampled(
                                                    tempFile.absolutePath,
                                                    maxEdge = 4096
                                                ) ?: throw IllegalStateException("无法读取照片")

                                                val original = fixOrientation(decoded, tempFile.absolutePath)
                                                if (original !== decoded) decoded.recycle()

                                                val zoomCropped = cropBitmap(original, snapZoom)
                                                if (zoomCropped !== original) original.recycle()

                                                val shotExif = readShootingExif(tempFile.absolutePath)
                                                    .toMutableMap()
                                                    .apply {
                                                        shootFix?.let {
                                                            put("lat", it.latitude.toString())
                                                            put("lon", it.longitude.toString())
                                                        }
                                                        if (get("iso").isNullOrBlank() && snapIso != "AUTO") {
                                                            put("iso", snapIso)
                                                        }
                                                        if (get("shutterSeconds").isNullOrBlank() && snapShutter != "AUTO") {
                                                            shutterNanos(snapShutter)?.let {
                                                                put("shutterSeconds", (it / 1_000_000_000.0).toString())
                                                            }
                                                        }
                                                    }

                                                // 画幅裁切（若用户开启“保留原图”，额外保存未裁切原图）
                                                val aspectCropped = snapAspect.cropBitmap(zoomCropped)
                                                if (snapKeepOrig && aspectCropped !== zoomCropped) {
                                                    saveBitmap(ctx, zoomCropped, shotExif)
                                                }
                                                if (aspectCropped !== zoomCropped) zoomCropped.recycle()

                                                // 若为 HQ RAW 模式：探测硬件 RAW 能力 + 执行线性域局部 HDR 防高光断层显影
                                                var rawNote = ""
                                                val baseForStyle = if (snapEngine == CaptureEngineMode.HQ_RAW) {
                                                    captureFx.updateProgress(62, "线性域局部 HDR + 高光滚降…")
                                                    val hasRaw = RawDngPipeline.hasRawCapability(ctx, snapLensId)
                                                    if (!hasRaw) DeviceBlacklistStore.markBroken(ctx, "raw_dng", snapLensId)
                                                    val hdrBmp = RawLocalHdr.applyLocalHdrBitmap(aspectCropped)
                                                    if (hdrBmp !== aspectCropped) aspectCropped.recycle()
                                                    rawNote = if (hasRaw) " · RAW HDR" else " · 线性 HDR"
                                                    hdrBmp
                                                } else {
                                                    aspectCropped
                                                }

                                                captureFx.updateProgress(78, "影调显影与保存…")
                                                val styled = FilterProcessor.apply(baseForStyle, snapStyle)
                                                if (styled !== baseForStyle) baseForStyle.recycle()
                                                processed = styled

                                                var upscaled: Bitmap? = null
                                                var upscaleNote = ""
                                                if (snapTier == 32) {
                                                    val mp = SettingsManager.superResolutionMegapixels
                                                    val (dw, dh) = Upscaler.targetSize(styled.width, styled.height, mp)
                                                    val needBytes = Upscaler.estimatePeakBytes(
                                                        styled.width, styled.height, dw, dh
                                                    )
                                                    val budget = Runtime.getRuntime().maxMemory() * 7L / 10L
                                                    if (needBytes <= budget) {
                                                        upscaled = runCatching {
                                                            Upscaler.upscaleSuperTo(styled, mp)
                                                        }.onFailure {
                                                            Log.w("CameraX", "超分失败，保留原图", it)
                                                        }.getOrNull()
                                                        if (upscaled != null) {
                                                            upscaleNote = " · ${upscaled.width}x${upscaled.height}"
                                                        }
                                                    } else {
                                                        upscaleNote = " · 内存不足未超分"
                                                    }
                                                }
                                                val finalBmp = upscaled ?: styled
                                                if (finalBmp !== styled) styled.recycle()
                                                processed = finalBmp

                                                val savedUri = saveBitmap(ctx, finalBmp, shotExif)
                                                if (savedUri == null) {
                                                    "保存失败"
                                                } else {
                                                    val zoomNote = if (!isUltraWideActive && snapSelectedZoom > safeMaxHardwareZoom) {
                                                        " · 数字裁切"
                                                    } else ""
                                                    val aspectNote = if (snapAspect != AspectRatioSpec.RATIO_4_3) {
                                                        " · ${snapAspect.shortLabel}"
                                                    } else ""
                                                    "${formatCameraZoomLabel(snapSelectedZoom)} 已保存$aspectNote$rawNote$zoomNote$upscaleNote"
                                                }
                                            } catch (e: Exception) {
                                                Log.e("CameraX", "照片处理失败", e)
                                                "处理失败"
                                            } finally {
                                                if (tempFile.exists()) tempFile.delete()
                                            }
                                        }

                                        statusText = result
                                        photoRefreshTick++
                                        captureFx.completeCapture(processed)

                                        val baseBitmap = processed
                                        if (runAgent && baseBitmap != null && !baseBitmap.isRecycled) {
                                            val options = AgentOptions(
                                                style = PhotoStyle.fromIndex(snapStyleIndex),
                                                upscale = SettingsManager.resolutionUpscale,
                                                caption = SettingsManager.autoCaption,
                                                upload = true,
                                                autoPublish = SettingsManager.autoPublish,
                                                maxEdge = 2560,
                                                watermark = SettingsManager.watermarkEnabled,
                                                watermarkText = UserManager.username,
                                                userIntent = "把这张${snapStyle.label}风格的照片处理到最好并配文案"
                                            )
                                            launchAgent(baseBitmap, options, snapShutter, snapIso, snapEv)
                                        }
                                    }
                                }
                                override fun onError(exception: ImageCaptureException) {
                                    capturing = false
                                    captureFx.cancel()
                                    if (tempFile.exists()) tempFile.delete()
                                    statusText = "拍摄失败"
                                    Log.e("CameraX", "拍摄失败", exception)
                                }
                            }
                        )
                    }
                )
            }
        }

        // ==================== 图 3：右下角参数展开 3×3 液态玻璃宫格面板 ====================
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
            flashOn = flashOn,
            aiEnabled = aiEnabled,
            resolutionTier = currentTier,
            filterLabel = if (selectedStyle == -1) null else PhotoStyle.fromIndex(selectedStyle).label,
            aspectSpec = aspectSpec,
            engineMode = engineMode,
            keepOriginal = keepOriginal,
            evText = evText,
            shutterValue = shutterValue,
            isoValue = isoValue,
            gridEnabled = compositionEnabled.value,
            gridShortLabel = currentGridShort,
            watermarkEnabled = watermarkEnabled,
            onToggleFlash = { if (!capturing) flashOn = !flashOn },
            onToggleAi = {
                if (!capturing) {
                    aiEnabled = !aiEnabled
                    statusText = if (aiEnabled) "AI 处理已开启" else "AI 处理已关闭"
                }
            },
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
        val (optItems, optIndex) = if (optKind != null) buildOptionItems(optKind) else emptyList<CameraOptionItem>() to 0
        CameraOptionBottomSheet(
            kind = optKind,
            items = optItems,
            selectedIndex = optIndex,
            onSelect = { idx -> optKind?.let { onSelectOptionItem(it, idx) } },
            onClose = { activeOption = null },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 6.dp)
        )

        // ==================== Agent 时间线 ====================
        val run = agentRun
        if (run != null && run.status != com.example.mpfor200.agent.AgentStatus.IDLE) {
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
                    onCancel = {
                        agentJob?.cancel()
                        run.status = com.example.mpfor200.agent.AgentStatus.CANCELLED
                    },
                    onConfirmPublish = {
                        val opts = agentOptions
                        if (opts != null) {
                            pipelineScope.launch {
                                agentOrchestrator.publish(run, opts)
                            }
                        }
                    },
                    onRegenerateCaption = {
                        pipelineScope.launch {
                            try {
                                val resp = com.example.mpfor200.server.ApiClient.api.aiCaption(
                                    body = com.example.mpfor200.server.AiCaptionRequest(
                                        image_url = run.uploadedUrl,
                                        location_name = "",
                                        style = agentOptions?.style?.label ?: "",
                                        count = 3
                                    )
                                )
                                val candidates = resp.candidates.filter { it != run.caption }
                                if (candidates.isNotEmpty()) {
                                    run.caption = candidates.first()
                                } else if (resp.caption.isNotBlank()) {
                                    run.caption = resp.caption
                                }
                            } catch (e: Exception) {
                                Toast.makeText(ctx, "换文案失败：${e.message}", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    onRetry = {
                        val src = agentSource
                        val opts = agentOptions
                        if (src != null && opts != null && !src.isRecycled) {
                            launchAgent(src, opts, "AUTO", "AUTO", "0.0")
                        }
                    },
                    // 回滚：放到后台线程解码与重编码，避免主线程掉帧
                    onRollback = {
                        val lastOk = run.steps.indexOfLast {
                            it.status == com.example.mpfor200.agent.StepStatus.OK
                        }
                        val target = lastOk - 1
                        if (target < 2) {
                            Toast.makeText(ctx, "没有可回滚的步骤", Toast.LENGTH_SHORT).show()
                        } else {
                            pipelineScope.launch {
                                val ok = agentOrchestrator.rollbackToAsync(run, target)
                                Toast.makeText(
                                    ctx,
                                    if (ok) "已回滚到上一步" else "没有可回滚的步骤",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    },
                    // 断点续跑：从失败的那一步继续，已完成的步骤不重跑
                    onResume = {
                        val checkpoint = agentOrchestrator.findCheckpoint(ctx.cacheDir, run.id)
                        if (checkpoint == null) {
                            Toast.makeText(ctx, "断点已失效，请重试", Toast.LENGTH_SHORT).show()
                        } else {
                            pipelineScope.launch {
                                agentOrchestrator.resume(checkpoint, run, ctx.cacheDir)
                            }
                        }
                    },
                    // 存为配方：把这次的处理步骤序列留下来，换张图直接套用
                    onSaveRecipe = {
                        val steps = agentOrchestrator.recipeSteps(run)
                        if (steps.isEmpty()) {
                            Toast.makeText(ctx, "这次没有可复用的处理步骤", Toast.LENGTH_SHORT).show()
                        } else {
                            val name = "配方 ${com.example.mpfor200.agent.AgentRecipes.list(ctx).size + 1}"
                            if (com.example.mpfor200.agent.AgentRecipes.save(ctx, name, steps)) {
                                Toast.makeText(ctx, "已存为「$name」", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    onDismiss = {
                        agentOrchestrator.dispose(run.id, ctx.cacheDir)
                        agentRun = null
                        agentOrchestrator.reset()
                    }
                )
            }
        }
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

private fun cropBitmap(bitmap: Bitmap, digitalZoom: Float): Bitmap {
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
/**
 * 50MP 流程专用的应用级作用域。
 *
 * 为什么不用 rememberCoroutineScope：它绑定 composition，页面重建（旋转、切后台被回收）
 * 就会取消任务。50MP 要跑 60 秒，中途被打断的话用户既看不到结果也看不到报错
 * （实测就是"上传完 6 帧就没了动静"）。挂在应用级作用域上，切后台也能跑完并落盘。
 */
private val hires50Scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

/**
 * 50MP 模式：连拍 6 帧 → 逐帧上传 → 服务端多帧融合 + ESPCN 放大 → 下载落盘。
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
                if (!ok) {
                    step("连拍第 ${i + 1} 帧失败，请重试")
                    return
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

        // 并发上传所有入选帧（保持锐度排序顺序，耗时降低 ~3×）
        step("并发上传 ${orderedFiles.size} 帧...")
        val uploadedCount = java.util.concurrent.atomic.AtomicInteger(0)
        val urls = coroutineScope {
            orderedFiles.map { f ->
                async(Dispatchers.IO) {
                    val bytes = burstFrameBytes(f, remainingZoom)
                    val part = MultipartBody.Part.createFormData(
                        "file",
                        f.name,
                        bytes.toRequestBody("image/jpeg".toMediaType())
                    )
                    val res = ApiClient.api.uploadImage(file = part)
                    val done = uploadedCount.incrementAndGet()
                    step("并发上传 $done/${orderedFiles.size}")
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
            if (e.code() == 404) {
                // 兼容旧版服务端：回退同步 /api/ai/superres
                step("云端融合中（${if (targetMp > 60) "约 120" else "约 90"} 秒，可切后台）...")
                ApiClient.api.aiSuperRes(body = reqBody)
            } else {
                throw e
            }
        }
        Log.i("Hires50", "融合返回 ${resp.width}x${resp.height} ${resp.megapixels}MP")
        if (resp.output_url.isBlank()) {
            step("融合失败：服务端没有返回图片")
            return
        }

        step("下载 ${resp.width}x${resp.height}...")
        val out = withContext(Dispatchers.IO) { ApiClient.downloadBytes(resp.output_url) }
        if (out == null) {
            step("下载高像素图失败")
            return
        }

        val saved = withContext(Dispatchers.IO) { saveJpegBytes(appCtx, out) }
        val done = if (saved) "已保存 ${resp.width}x${resp.height}（${resp.megapixels}MP）"
        else "写入相册失败"
        step(done)
        // 页面可能已经不在前台，补一条 Toast 让用户知道结果
        withContext(Dispatchers.Main) {
            android.widget.Toast.makeText(appCtx, done, android.widget.Toast.LENGTH_LONG).show()
        }
    } catch (e: Exception) {
        Log.e("Hires50", "50MP 流程失败", e)
        val msg = "${targetMp}MP 失败：${e.message?.take(48) ?: e.javaClass.simpleName}"
        onStatus(msg)
        withContext(Dispatchers.Main) {
            android.widget.Toast.makeText(appCtx, msg, android.widget.Toast.LENGTH_LONG).show()
        }
    } finally {
        files.forEach { runCatching { it.delete() } }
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
): Boolean {
    return try {
        val isQ = Build.VERSION.SDK_INT > Build.VERSION_CODES.P
        val values = ContentValues().apply {
            put(
                MediaStore.MediaColumns.DISPLAY_NAME,
                "${namePrefix}_${System.currentTimeMillis()}.jpg"
            )
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            if (isQ) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/BlackWhite")
                // 同 saveBitmap：写完才可见，失败则删掉占位行
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }
        val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: return false
        try {
            ctx.contentResolver.openOutputStream(uri)?.use { stream ->
                stream.write(bytes)
            } ?: return false
        } catch (e: Exception) {
            Log.e("CameraX", "写入高像素图失败，回滚占位行", e)
            runCatching { ctx.contentResolver.delete(uri, null, null) }
            return false
        }
        if (isQ) {
            ctx.contentResolver.update(
                uri,
                ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                null,
                null
            )
        }
        true
    } catch (e: Exception) {
        Log.e("CameraX", "保存高像素图失败", e)
        false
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
    exif: Map<String, String> = emptyMap()
): String? {
    val tmp = java.io.File(ctx.cacheDir, "shot_${System.currentTimeMillis()}.jpg")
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

        val isQ = Build.VERSION.SDK_INT > Build.VERSION_CODES.P
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "IMG_${System.currentTimeMillis()}.jpg")
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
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
        } ?: run {
            Log.e("Save", "打开相册输出流失败")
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
private fun CompositionGuides(enabled: Boolean, mode: String) {
    val overlay = rememberPalette(dark = true)
    val cornerColor = overlay.textSecondary.copy(0.35f)
    val guideColor = if (enabled) Color.White.copy(0.55f) else Color.White.copy(0.10f)
    val accentColor = if (enabled) overlay.accent.copy(0.7f) else Color.White.copy(0.08f)
    // 水平仪传感器数据
    val pitchRoll = remember { mutableStateOf(Pair(0f, 0f)) }
    if (enabled && mode == "level") {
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

        when (mode) {
            "thirds" -> {
                val g = guideColor
                val gw = 1.2f
                drawLine(g, Offset(size.width / 3, 0f), Offset(size.width / 3, size.height), gw)
                drawLine(g, Offset(size.width * 2 / 3, 0f), Offset(size.width * 2 / 3, size.height), gw)
                drawLine(g, Offset(0f, size.height / 3), Offset(size.width, size.height / 3), gw)
                drawLine(g, Offset(0f, size.height * 2 / 3), Offset(size.width, size.height * 2 / 3), gw)
                val r = 8f
                listOf(
                    Offset(size.width / 3, size.height / 3),
                    Offset(size.width * 2 / 3, size.height / 3),
                    Offset(size.width / 3, size.height * 2 / 3),
                    Offset(size.width * 2 / 3, size.height * 2 / 3)
                ).forEach { pt ->
                    drawCircle(accentColor, r, pt)
                    drawCircle(Color.White.copy(0.8f), 3f, pt)
                }
            }
            "golden" -> {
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
                drawCircle(accentColor, 10f, Offset(size.width * 0.618f, size.height * 0.382f))
                drawCircle(Color.White.copy(0.9f), 4f, Offset(size.width * 0.618f, size.height * 0.382f))
            }
            "diagonal" -> {
                val g = guideColor
                drawLine(g, Offset(0f, 0f), Offset(size.width, size.height), 1.5f)
                drawLine(g, Offset(size.width, 0f), Offset(0f, size.height), 1.5f)
                val tri = accentColor
                drawLine(tri, Offset(0f, 0f), Offset(size.width * 0.3f, 0f), 3f)
                drawLine(tri, Offset(0f, 0f), Offset(0f, size.height * 0.3f), 3f)
                drawLine(tri, Offset(size.width, size.height), Offset(size.width * 0.7f, size.height), 3f)
                drawLine(tri, Offset(size.width, size.height), Offset(size.width, size.height * 0.7f), 3f)
            }
            "center" -> {
                val g = guideColor
                drawLine(g, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), 1.2f)
                drawLine(g, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 1.2f)
                drawCircle(accentColor, 24f, Offset(size.width / 2, size.height / 2), style = androidx.compose.ui.graphics.drawscope.Stroke(1.8f))
                drawCircle(accentColor, 5f, Offset(size.width / 2, size.height / 2))
                val rw = size.width * 0.6f
                val rh = size.height * 0.6f
                drawRect(accentColor, topLeft = Offset((size.width - rw) / 2, (size.height - rh) / 2),
                    size = androidx.compose.ui.geometry.Size(rw, rh), style = androidx.compose.ui.graphics.drawscope.Stroke(1.5f))
            }
            "level" -> {
                // 真实传感器水平仪
                val (pitch, roll) = pitchRoll.value
                val levelY = size.height / 2 + (pitch * 3f).coerceIn(-size.height * 0.3f, size.height * 0.3f)
                val levelX = size.width / 2 + (roll * 3f).coerceIn(-size.width * 0.3f, size.width * 0.3f)
                val isLevel = abs(pitch) < 2f && abs(roll) < 2f
                val lineColor = if (isLevel) overlay.success.copy(0.8f) else accentColor
                // 倾斜的水平线（跟随设备姿态）
                drawLine(lineColor, Offset(size.width * 0.1f, levelY - roll * 2f), Offset(size.width * 0.9f, levelY + roll * 2f), 2.5f)
                // 刻度
                for (i in 1..7) {
                    val x = size.width * 0.1f + (size.width * 0.8f) * i / 8
                    val tickH = if (i == 4) 18f else 10f
                    drawLine(guideColor, Offset(x, size.height / 2 - tickH), Offset(x, size.height / 2 + tickH), 1.2f)
                }
                // 中心十字（固定参考点）
                drawLine(lineColor, Offset(size.width / 2 - 16, size.height / 2), Offset(size.width / 2 + 16, size.height / 2), 2.5f)
                drawLine(lineColor, Offset(size.width / 2, size.height / 2 - 16), Offset(size.width / 2, size.height / 2 + 16), 2.5f)
                // 倾斜角指示圆
                drawCircle(lineColor, 8f, Offset(levelX, levelY))
                drawCircle(Color.White.copy(0.9f), 3f, Offset(levelX, levelY))
                // 水平/倾斜状态提示
                if (isLevel) {
                    drawCircle(overlay.success.copy(0.15f), 40f, Offset(size.width / 2, size.height / 2))
                }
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
        val listener = object : android.hardware.SensorEventListener {
            override fun onSensorChanged(event: android.hardware.SensorEvent) {
                val x = event.values[0]
                val y = event.values[1]
                val z = event.values[2]
                val pitch = Math.toDegrees(Math.atan2(y.toDouble(), Math.sqrt((x * x + z * z).toDouble()))).toFloat()
                val roll = Math.toDegrees(Math.atan2(x.toDouble(), z.toDouble())).toFloat()
                pitchRoll.value = Pair(pitch, roll)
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
    guide: GuideState, hasPose: Boolean, onChangePose: () -> Unit, onRestart: () -> Unit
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
        else Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp)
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
private fun CoachOverlay(guide: GuideState, currentZoom: Float, onRecompose: () -> Unit) {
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
        Canvas(Modifier.fillMaxSize()) {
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
        Column(
            Modifier.align(Alignment.BottomStart)
                .padding(start = 10.dp, end = 10.dp, bottom = 10.dp)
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
    val style: PhotoStyle,
    val iso: String,
    val shutter: String
)

/** FAST 极速抓拍后台消费者：解码 → 旋转 → 变焦/画幅裁切 → 滤镜 → EXIF 落盘 */
private fun processFastShotJob(ctx: Context, job: FastShotJob): String? {
    return try {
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
            saveBitmap(ctx, zoomed, shotExif)
        }
        if (cropped !== zoomed) zoomed.recycle()

        val styled = FilterProcessor.apply(cropped, job.style)
        if (styled !== cropped) cropped.recycle()

        val uri = saveBitmap(ctx, styled, shotExif)
        styled.recycle()
        if (uri != null) {
            val aspectTag = if (job.aspectSpec != AspectRatioSpec.RATIO_4_3) " · ${job.aspectSpec.shortLabel}" else ""
            "FAST ${formatCameraZoomLabel(job.selectedZoom)}$aspectTag 已保存"
        } else {
            "FAST 保存失败"
        }
    } catch (e: Exception) {
        Log.e("CameraFast", "FAST 后台处理失败", e)
        null
    } finally {
        runCatching { if (job.file.exists()) job.file.delete() }
    }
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
    style: PhotoStyle,
    iso: String,
    shutter: String,
    onAeAwbLock: (Boolean) -> Unit,
    onDisableAnr: (Boolean) -> Unit,
    onProgress: (Int, String) -> Unit
): Pair<Bitmap?, String> {
    val frameCount = 4
    val files = ArrayList<File>(frameCount)
    val bitmaps = ArrayList<Bitmap>(frameCount)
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
                if (!ok && i == 0) throw IllegalStateException("首帧采集失败")
                if (i < frameCount - 1) delay(45L)
            }
        } finally {
            onAeAwbLock(false)
            onDisableAnr(false)
        }

        return withContext(Dispatchers.Default) {
            // 第一遍：480px 缩略图快速评锐度，将最锐利帧排在首位作基准锚点（几乎零内存开销）
            onProgress(52, "锐度评估优选基准帧…")
            val validFiles = files.filter { it.exists() && it.length() > 0L }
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

            for ((idx, f) in orderedFiles.withIndex()) {
                onProgress(
                    56 + (idx * 24 / orderedFiles.size.coerceAtLeast(1)),
                    if (idx == 0) "满像素解码基准帧…" else "4-DOF 配准融合 ${idx + 1}/${orderedFiles.size}…"
                )
                if (idx == 0) baseExif = readShootingExif(f.absolutePath).toMutableMap()
                val dec = ImageIo.decodeSampled(f.absolutePath, maxEdge = fullEdge) ?: continue
                val ori = fixOrientation(dec, f.absolutePath)
                if (ori !== dec) dec.recycle()
                val z = cropBitmap(ori, snapZoom)
                if (z !== ori) ori.recycle()
                val asp = aspectSpec.cropBitmap(z)
                if (idx == 0 && keepOriginal && asp !== z) {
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
                val px = IntArray(activeSession.width * activeSession.height)
                aligned.getPixels(px, 0, activeSession.width, 0, 0, activeSession.width, activeSession.height)
                aligned.recycle()

                if (idx == 0) activeSession.setReference(px) else activeSession.addFrame(px)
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
            val styled = FilterProcessor.apply(fused, style)
            if (styled !== fused) fused.recycle()

            val uri = saveBitmap(ctx, styled, baseExif)
            val mpText = String.format(java.util.Locale.US, "%.1fMP", (styled.width.toLong() * styled.height) / 1_000_000.0)
            val msg = if (uri != null) {
                "HQ $mpText 已保存 · 融合 ${report.usedFrames}/${report.totalFrames} 帧"
            } else {
                "HQ 保存失败"
            }
            styled to msg
        }
    } finally {
        bitmaps.forEach { if (!it.isRecycled) it.recycle() }
        files.forEach { runCatching { if (it.exists()) it.delete() } }
    }
}

/**
 * 夜景 ART 流式管线：
 * 逐帧采集 → 逐帧解码进入 [NightStreamSession] 线性光累加后立即回收，保持峰值内存恒定低位，
 * 最后执行 Reinhard-Knee 高光滚降与克制暖色白平衡映射。
 */
private suspend fun runNightArtCapture(
    ctx: Context,
    imageCapture: ImageCapture,
    steady: Boolean,
    snapZoom: Float,
    aspectSpec: AspectRatioSpec,
    keepOriginal: Boolean,
    style: PhotoStyle,
    iso: String,
    shutter: String,
    onAeAwbLock: (Boolean) -> Unit,
    onProgress: (Int, String) -> Unit
): Pair<Bitmap?, String> {
    var session: NightStreamSession? = null
    var baseExif = mutableMapOf<String, String>()
    var plan = NightPlan.plan(ev100 = 1.5f, steady = steady)
    val maxFrames = plan.targetFrames.coerceIn(5, 8)
    onAeAwbLock(true)
    try {
        delay(200L)
        var i = 0
        var targetCount = maxFrames
        while (i < targetCount) {
            val f = File(ctx.cacheDir, "night_${System.currentTimeMillis()}_$i.jpg")
            onProgress(12 + (i * 68 / targetCount.coerceAtLeast(1)), "夜景采集 ${i + 1}/$targetCount…")
            val ok = captureOnce(ctx, imageCapture, f)
            if (ok && f.exists() && f.length() > 0L) {
                withContext(Dispatchers.Default) {
                    if (i == 0) {
                        baseExif = readShootingExif(f.absolutePath).toMutableMap()
                        val ap = baseExif["aperture"]?.removePrefix("f/")?.toFloatOrNull() ?: 1.8f
                        val expS = baseExif["shutterSeconds"]?.toFloatOrNull() ?: 0.033f
                        val isoVal = baseExif["iso"]?.toIntOrNull() ?: 800
                        val ev100 = SceneAnalyzer.computeEv100(
                            exposureNs = (expS * 1_000_000_000f).toLong(),
                            iso = isoVal,
                            aperture = ap
                        )
                        plan = NightPlan.plan(ev100, steady)
                        targetCount = plan.targetFrames.coerceIn(5, 8)
                    }
                    val nightEdge = if (Runtime.getRuntime().maxMemory() >= 384L * 1024L * 1024L) 4096 else 2560
                    val dec = ImageIo.decodeSampled(f.absolutePath, maxEdge = nightEdge)
                    if (dec != null) {
                        val ori = fixOrientation(dec, f.absolutePath)
                        if (ori !== dec) dec.recycle()
                        val z = cropBitmap(ori, snapZoom)
                        if (z !== ori) ori.recycle()
                        val asp = aspectSpec.cropBitmap(z)
                        if (i == 0 && keepOriginal && asp !== z) {
                            saveBitmap(ctx, z, baseExif)
                        }
                        if (asp !== z) z.recycle()

                        val curSession = session ?: NightStreamSession(asp.width, asp.height).also {
                            session = it
                        }
                        val aligned = if (asp.width == curSession.width && asp.height == curSession.height) {
                            asp
                        } else {
                            Bitmap.createScaledBitmap(asp, curSession.width, curSession.height, true).also {
                                asp.recycle()
                            }
                        }
                        val px = IntArray(curSession.width * curSession.height)
                        aligned.getPixels(px, 0, curSession.width, 0, 0, curSession.width, curSession.height)
                        aligned.recycle()
                        curSession.addFrame(px)
                    }
                }
            }
            runCatching { if (f.exists()) f.delete() }
            i++
        }
    } finally {
        onAeAwbLock(false)
    }

    val activeSession = session ?: throw IllegalStateException("未能采集到有效夜景帧")
    return withContext(Dispatchers.Default) {
        onProgress(86, "线性暗调与高光滚降映射…")
        val (nightBmp, stats) = activeSession.finishBitmap(boost = plan.exposureBoost)
        onProgress(95, "保存夜景成片…")
        if (baseExif["iso"].isNullOrBlank() && iso != "AUTO") baseExif["iso"] = iso
        if (baseExif["shutterSeconds"].isNullOrBlank() && shutter != "AUTO") {
            shutterNanos(shutter).takeIf { it > 0L }?.let {
                baseExif["shutterSeconds"] = (it / 1_000_000_000.0).toString()
            }
        }
        val styled = FilterProcessor.apply(nightBmp, style)
        if (styled !== nightBmp) nightBmp.recycle()

        val uri = saveBitmap(ctx, styled, baseExif)
        val msg = if (uri != null) {
            "夜景 ART 已保存 · 累加 ${stats.acceptedFrames} 帧" +
                if (stats.droppedFrames > 0) "（滤除 ${stats.droppedFrames} 糊帧）" else ""
        } else {
            "夜景保存失败"
        }
        styled to msg
    }
}

/**
 * LIVE 动态照片（Google Motion Photo v2）管线：
 *  1. 采集静态高清成片并套画幅/滤镜；
 *  2. 同步等待快门后 ~1.0s 动态帧汇入 [LiveFrameRingBuffer]；
 *  3. 用 [CdfColorSync] 匹配动静影调消除跳色，再用 [MotionPhotoMuxer] 编码 H.264 MP4；
 *  4. 严格在 [writeExifToPath] 写入 EXIF **之后** 注入 XMP APP1 并拼接 MP4 尾流落盘！
 */
private suspend fun runLivePhotoCapture(
    ctx: Context,
    imageCapture: ImageCapture,
    ringBuffer: LiveFrameRingBuffer,
    shutterMs: Long,
    snapZoom: Float,
    aspectSpec: AspectRatioSpec,
    style: PhotoStyle,
    iso: String,
    shutter: String,
    onProgress: (Int, String) -> Unit
): Pair<Bitmap?, String> {
    val stillFile = File(ctx.cacheDir, "live_still_${System.currentTimeMillis()}.jpg")
    val exifTmp = File(ctx.cacheDir, "live_exif_${System.currentTimeMillis()}.jpg")
    val mp4Tmp = File(ctx.cacheDir, "live_vid_${System.currentTimeMillis()}.mp4")
    try {
        val ok = captureOnce(ctx, imageCapture, stillFile)
        if (!ok) throw IllegalStateException("静态帧采集失败")

        onProgress(42, "录制快门后动态画面…")
        // 给后台 LiveFrameRingBuffer 约 1000ms 采集快门后动作
        val remainWait = (shutterMs + 1050L - System.currentTimeMillis()).coerceIn(250L, 1100L)
        delay(remainWait)

        return withContext(Dispatchers.IO) {
            onProgress(60, "静态成片显影与写 EXIF…")
            val decoded = ImageIo.decodeSampled(stillFile.absolutePath, maxEdge = 4096)
                ?: throw IllegalStateException("静态图解码失败")
            val oriented = fixOrientation(decoded, stillFile.absolutePath)
            if (oriented !== decoded) decoded.recycle()
            val zoomed = cropBitmap(oriented, snapZoom)
            if (zoomed !== oriented) oriented.recycle()
            val cropped = aspectSpec.cropBitmap(zoomed)
            if (cropped !== zoomed) zoomed.recycle()
            val styled = FilterProcessor.apply(cropped, style)
            if (styled !== cropped) cropped.recycle()

            val shotExif = readShootingExif(stillFile.absolutePath).toMutableMap().apply {
                if (get("iso").isNullOrBlank() && iso != "AUTO") put("iso", iso)
                if (get("shutterSeconds").isNullOrBlank() && shutter != "AUTO") {
                    shutterNanos(shutter).takeIf { it > 0L }?.let {
                        put("shutterSeconds", (it / 1_000_000_000.0).toString())
                    }
                }
            }
            java.io.FileOutputStream(exifTmp).use { out ->
                styled.compress(Bitmap.CompressFormat.JPEG, 94, out)
            }
            writeExifToPath(exifTmp.absolutePath, shotExif)
            val jpegWithExif = exifTmp.readBytes()

            // 收集快门前 1.5s ~ 后 1.2s 的动态帧序列
            val frames = ringBuffer.snapshot(windowStartMs = shutterMs - 1500L)
            onProgress(76, "CDF 影调同步与 H.264 编码…")
            val mp4Bytes = if (frames.size >= 4) {
                val refFrame = frames.minByOrNull { kotlin.math.abs(it.timestampMs - shutterMs) } ?: frames.first()
                val stillThumb = Bitmap.createScaledBitmap(styled, refFrame.width, refFrame.height, true)
                val stillPx = IntArray(refFrame.width * refFrame.height)
                stillThumb.getPixels(stillPx, 0, refFrame.width, 0, 0, refFrame.width, refFrame.height)
                stillThumb.recycle()
                val lut = CdfColorSync.buildLut(refFrame.pixels, stillPx)
                MotionPhotoMuxer.encodeFramesToMp4(frames, lut, mp4Tmp, fps = 14)
            } else null

            onProgress(92, "封装 Motion Photo XMP…")
            val savedOk: Boolean
            val msg: String
            if (mp4Bytes != null && mp4Bytes.isNotEmpty()) {
                val startTs = frames.first().timestampMs
                val presUs = ((shutterMs - startTs).coerceAtLeast(0L)) * 1000L
                val finalBytes = MotionPhotoMuxer.buildMotionPhotoBytes(jpegWithExif, mp4Bytes, presUs)
                savedOk = saveJpegBytes(ctx, finalBytes, namePrefix = "MVIMG")
                msg = if (savedOk) "动态照片已保存（${frames.size} 帧 Motion Photo）" else "动态照片保存失败"
            } else {
                savedOk = saveJpegBytes(ctx, jpegWithExif, namePrefix = "IMG_LIVE")
                msg = if (savedOk) "动态照片已保存（静态帧）" else "保存失败"
            }
            styled to msg
        }
    } finally {
        runCatching { if (stillFile.exists()) stillFile.delete() }
        runCatching { if (exifTmp.exists()) exifTmp.delete() }
        runCatching { if (mp4Tmp.exists()) mp4Tmp.delete() }
    }
}
