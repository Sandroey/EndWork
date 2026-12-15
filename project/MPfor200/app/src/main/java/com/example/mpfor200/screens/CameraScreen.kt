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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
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
    val animatedDigitalZoom by animateFloatAsState(
        targetValue = digitalZoom.coerceIn(1f, 120f),
        animationSpec = tween(1100, easing = androidx.compose.animation.core.FastOutSlowInEasing),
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

            camera2Control.setCaptureRequestOptions(builder.build())
        } catch (e: Exception) {
            Log.e("CameraPro", "专业参数设置失败", e)
        }
    }
    LaunchedEffect(shutterValue, isoValue, evIndex, camera, burstLockAeAwb) {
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
    val manual = isoValue != "AUTO" || shutterValue != "AUTO" || evIndex != EV_DEFAULT_INDEX
    Box(
        Modifier.fillMaxSize().background(Bg).padding(innerPadding)
            .consumeWindowInsets(innerPadding).safeDrawingPadding()
    ) {
        CameraLight(cameraGlass)
        Column(
            Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            CameraToolbar(cameraGlass, panel, currentTier,
                if (selectedStyle == -1) null else PhotoStyle.fromIndex(selectedStyle).label,
                manual, flashOn, aiEnabled,
                onFlash = { if (!capturing) flashOn = !flashOn },
                onAi = {
                    if (!capturing) {
                        aiEnabled = !aiEnabled
                        statusText = if (aiEnabled) "AI 处理已开启 · 拍摄后将上传处理" else "AI 处理已关闭"
                    }
                },
                onExpand = ::togglePanel
            )
            // 面板展开前后占用同样的高度，始终按 3:4 等比取景。
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    Modifier
                        .aspectRatio(3f / 4f, matchHeightConstraintsFirst = true)
                        .testTag("cameraPreview")
                        .clip(RoundedCornerShape(18.dp))
                        .background(Surface)
                        .border(0.8.dp, AppColor.stroke, RoundedCornerShape(18.dp))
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
                            .clip(RoundedCornerShape(4.dp))
                            .graphicsLayer {
                                scaleX = animatedDigitalZoom * extraDigitalZoom
                                scaleY = scaleX
                            }
                            .background(Color.Black, RoundedCornerShape(4.dp))
                    )
                    if (!poseCoachEnabled) CompositionGuides(enabled = compositionEnabled.value, mode = compositionMode.value)
                    if (coachEnabled.value && !capturing) {
                        if (poseCoachEnabled) {
                            if (advice != null) {
                                PoseOverlay(advice, manualPose != null, guide.people, guide.body, guide.scene) {
                                    manualPose = advice.copy(preset = it)
                                }
                            }
                            PortraitControls(guide, advice != null,
                                onChangePose = { panel = null; picker = advice },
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
                    if (selectedZoom > safeMaxHardwareZoom && advice == null) {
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
                            Modifier.align(Alignment.BottomCenter).alpha(statusAlpha)
                                .padding(horizontal = 12.dp, vertical = if (coachEnabled.value) 90.dp else 16.dp)
                                .background(Color.Black.copy(0.63f), RoundedCornerShape(18.dp))
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            fontSize = 12.sp, lineHeight = 16.sp, color = Color.White
                        )
                    }
                }
            }
            Column(
                Modifier.fillMaxWidth().testTag("cameraControls"),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Crossfade(
                    targetState = panel, modifier = Modifier.fillMaxWidth().height(104.dp),
                    animationSpec = tween(180), label = "cameraPanel"
                ) { item ->
                    if (item == null) {
                        CameraQuickChoices(
                            cameraGlass, backLenses, lensId, currentZoom, mode,
                            onLens = { id ->
                                if (!capturing && id != lensId) {
                                    resetCoach()
                                    lensId = id
                                    selectedZoom = 1f
                                }
                            },
                            onZoom = ::setZoom, onMoreZoom = { togglePanel(CameraPanel.ZOOM) },
                            onMode = ::setMode
                        )
                    } else {
                        val (labels, index) = when (item) {
                            CameraPanel.ZOOM -> zoomOptions.map(::formatZoom) to zoomOptions.indexOf(selectedZoom)
                            CameraPanel.FILTER -> PhotoStyle.CHOICES.map { it.label } to styleChoices.indexOf(selectedStyle)
                            CameraPanel.RESOLUTION -> listOf("标准", "32MP", "50MP", "200MP") to tiers.indexOf(currentTier)
                            CameraPanel.SHUTTER -> shutterOptions to shutterOptions.indexOf(shutterValue)
                            CameraPanel.ISO -> isoOptions to isoOptions.indexOf(isoValue)
                            CameraPanel.EV -> EV_OPTIONS to evIndex
                        }
                        CameraAdjustments(cameraGlass, item, labels, index, ::togglePanel) { selectOption(item, it) }
                    }
                }
                Box(
                    Modifier.widthIn(max = 430.dp).fillMaxWidth().height(94.dp).padding(horizontal = 32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CameraRoundButton(
                        cameraGlass, Icons.Rounded.PhotoLibrary, "相册", Modifier.align(Alignment.CenterStart)
                    ) { ctx.startActivity(Intent(ctx, GalleryActivity::class.java)) }
                    CameraRoundButton(
                        cameraGlass, if (panel == null) Icons.Rounded.Tune else Icons.Rounded.Close,
                        if (panel == null) "展开拍摄参数" else "收起拍摄参数", Modifier.align(Alignment.CenterEnd),
                        active = panel != null || manual
                    ) { if (panel == null) togglePanel(CameraPanel.EV) else panel = null }
                    Box(
                        modifier = Modifier
                            .size(80.dp)
                            .semantics { contentDescription = "拍摄" }
                            .clip(CircleShape)
                            .border(2.5.dp, White, CircleShape)
                            .padding(7.dp)
                            .clickable(
                                remember { MutableInteractionSource() },
                                null
                            ) {
                                if (capturing || camera == null) return@clickable
                                panel = null
                                AppHaptics.shutter(view)
                                flashAnimating = true
                                // 在按快门这一刻冻结视野，拍摄期间禁止旧帧或网络回包再推动镜头。
                                val hardware = camera?.cameraInfo?.zoomState?.value?.zoomRatio ?: actualHardwareZoom
                                val snapZoom = if (poseCoachEnabled) animatedDigitalZoom
                                    else guide.captureZoom(animatedDigitalZoom, hardware)
                                val snapSelectedZoom = hardware * snapZoom
                                val snapTier = currentTier
                                capturing = true
                                resetCoach()
                                // ===== 50MP 模式：连拍 → 上传 → 服务端融合+放大 =====
                                if (snapTier == 50 || snapTier == 200) {
                                    statusText = "准备连拍..."
                                    hires50Scope.launch {
                                        var collectingFrames = true
                                        try {
                                            captureHires50(
                                                ctx = ctx,
                                                imageCapture = imageCapture,
                                                rotationProvider = { previewView?.display?.rotation ?: android.view.Surface.ROTATION_0 },
                                                onStatus = { statusText = it },
                                                onAeAwbLock = { burstLockAeAwb = it },
                                                targetMp = snapTier,
                                                remainingZoom = snapZoom,
                                                onFramesCaptured = {
                                                    collectingFrames = false
                                                    capturing = false
                                                }
                                            )
                                        } finally {
                                            if (collectingFrames) capturing = false
                                        }
                                    }
                                    return@clickable
                                }
                                statusText = "处理中..."
                                imageCapture.targetRotation =
                                    previewView?.display?.rotation
                                        ?: android.view.Surface.ROTATION_0
                                val tempFile = File(ctx.cacheDir, "negative_space_${System.currentTimeMillis()}.jpg")
                                val outputOptions = ImageCapture.OutputFileOptions.Builder(tempFile).build()
                                imageCapture.takePicture(
                                    outputOptions,
                                    ContextCompat.getMainExecutor(ctx),
                                    object : ImageCapture.OnImageSavedCallback {
                                        override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                                            capturing = false
                                            val snapStyleIndex = selectedStyle
                                            val snapShutter = shutterValue
                                            val snapIso = isoValue
                                            // 只保留一份 EV 来源：显示什么就记录什么
                                            val snapEv = EV_OPTIONS.getOrNull(evIndex) ?: "0.0"
                                            val snapStyle = PhotoStyle.fromIndex(selectedStyle)
                                            val runAgent = aiEnabled
                                            pipelineScope.launch {
                                                // 必须在 withContext 外面声明：
                                                // 它要在 IO 块里被赋值、在协程体（主线程）里被读取。
                                                // 之前写在 IO lambda 内部，出了作用域就是三个编译错误。
                                                var processed: Bitmap? = null

                                                // 拍摄地：只用于写进 EXIF，拿不到不影响出片
                                                val shootFix = try {
                                                    com.example.mpfor200.tools.LocationHelper
                                                        .locateDetailed(ctx, timeoutMs = 2500L)
                                                } catch (e: Exception) {
                                                    null
                                                }

                                                val result = withContext(Dispatchers.IO) {
                                                    try {
                                                        val decoded = ImageIo.decodeSampled(
                                                            tempFile.absolutePath,
                                                            maxEdge = 4096
                                                        ) ?: throw IllegalStateException("无法读取照片")

                                                        val original = fixOrientation(decoded, tempFile.absolutePath)
                                                        if (original !== decoded) decoded.recycle()

                                                        val cropped = cropBitmap(original, snapZoom)
                                                        if (cropped !== original) original.recycle()

                                                        // 硬件变焦和剩余数字裁切已在快门时合并，不重复应用实时分析框。
                                                        val styled = FilterProcessor.apply(cropped, snapStyle)
                                                        if (styled !== cropped) cropped.recycle()
                                                        processed = styled

                                                        // ---- 12.6MP → 32MP 经典超分（可开关）----
                                                        // 本机 50MP 通道被厂商 CFA 白名单锁死，用 Lanczos3 补像素。
                                                        // 内存够才做：32MP 位图约 128MB，加上中间缓冲容易 OOM。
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
                                                                Log.w(
                                                                    "CameraX",
                                                                    "超分内存不足 need=${needBytes / 1048576}MB budget=${budget / 1048576}MB，跳过"
                                                                )
                                                                upscaleNote = " · 内存不足未超分"
                                                            }
                                                        }
                                                        val finalBmp = upscaled ?: styled
                                                        if (finalBmp !== styled) styled.recycle()
                                                        processed = finalBmp

                                                        // 先把原始 JPEG 的 EXIF 读出来。
                                                        // 成品是 Bitmap 重新压缩的，EXIF 会被全部丢掉：
                                                        // 之前照片信息里光圈/快门/ISO 一直空，就是因为这一步没补回去。
                                                        val shotExif = readShootingExif(tempFile.absolutePath)
                                                            .toMutableMap()
                                                            .apply {
                                                                shootFix?.let {
                                                                    put("lat", it.latitude.toString())
                                                                    put("lon", it.longitude.toString())
                                                                }
                                                                // HAL 没写 ISO/光圈时，退回界面上的手动值
                                                                if (get("iso").isNullOrBlank() && snapIso != "AUTO") {
                                                                    put("iso", snapIso)
                                                                }
                                                                if (get("shutterSeconds").isNullOrBlank() && snapShutter != "AUTO") {
                                                                    shutterNanos(snapShutter)?.let {
                                                                        put("shutterSeconds", (it / 1_000_000_000.0).toString())
                                                                    }
                                                                }
                                                            }
                                                        val savedUri = saveBitmap(ctx, finalBmp, shotExif)
                                                        if (savedUri == null) {
                                                            "保存失败"
                                                        } else {
                                                            val zoomNote = if (snapSelectedZoom > safeMaxHardwareZoom) {
                                                                " · 数字裁切"
                                                            } else {
                                                                ""
                                                            }
                                                            "${formatZoom(snapSelectedZoom)} 已保存$zoomNote$upscaleNote"
                                                        }
                                                    } catch (e: Exception) {
                                                        Log.e("CameraX", "照片处理失败", e)
                                                        "处理失败"
                                                    } finally {
                                                        if (tempFile.exists()) tempFile.delete()
                                                    }
                                                }

                                                statusText = result

                                                // AI 开启时，把这张图交给 Agent 走完整流水线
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
                                            if (tempFile.exists()) tempFile.delete()
                                            statusText = "拍摄失败"
                                            Log.e("CameraX", "拍摄失败", exception)
                                        }
                                    }
                                )
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            Modifier
                                .size(if (capturing) 48.dp else 65.dp)
                                .background(if (capturing) AppColor.accent else White, CircleShape)
                        )
                    }
                }
            }
        }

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
    rotationProvider: () -> Int,
    onStatus: (String) -> Unit,
    onAeAwbLock: (Boolean) -> Unit,
    targetMp: Int,
    remainingZoom: Float,
    onFramesCaptured: () -> Unit,
) {
    val appCtx = ctx.applicationContext
    fun step(msg: String) {
        Log.i("Hires50", msg)
        onStatus(msg)
    }

    val count = 6
    val files = ArrayList<File>(count)
    try {
        imageCapture.targetRotation = rotationProvider()

        // 先锁 AE/AWB 再拍：保证 6 帧共用同一组曝光与白平衡参数
        step("锁定曝光与白平衡...")
        onAeAwbLock(true)
        try {
            // 给相机一点时间让 LOCK 真正生效到下发的帧上，否则第一帧可能还是未锁状态
            delay(400)

            for (i in 0 until count) {
                step("连拍 ${i + 1}/$count")
                val f = File(appCtx.cacheDir, "hires_${System.currentTimeMillis()}_$i.jpg")
                files.add(f)
                val frameStart = System.currentTimeMillis()
                val ok = captureOnce(appCtx, imageCapture, f)
                if (!ok) {
                    step("连拍第 ${i + 1} 帧失败，请重试")
                    return
                }
                Log.i("Hires50", "第 ${i + 1} 帧完成，用时 ${System.currentTimeMillis() - frameStart}ms")
                // 间隔不需要太长：帧间位移来自手持抖动，几十毫秒也够；
                // 留一点只是为了不和下一帧的 takePicture 撞车
                if (i < count - 1) delay(60)
            }
        } finally {
            // 只锁采集阶段。上传可能持续几分钟，期间用户已经可以拍下一张。
            onAeAwbLock(false)
        }
        onFramesCaptured()
        Log.i("Hires50", "连拍完成 ${files.size} 帧，开始上传")

        val urls = ArrayList<String>(files.size)
        for ((i, f) in files.withIndex()) {
            step("上传 ${i + 1}/${files.size}")
            val bytes = withContext(Dispatchers.IO) { burstFrameBytes(f, remainingZoom) }
            val part = MultipartBody.Part.createFormData(
                "file",
                f.name,
                bytes.toRequestBody("image/jpeg".toMediaType())
            )
            val res = ApiClient.api.uploadImage(file = part)
            urls.add(res.url)
        }
        Log.i("Hires50", "上传完成，提交异步任务 /api/ai/superres/jobs")

        step("已提交 ${targetMp}MP 异步超分任务，排队中…")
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
                kotlinx.coroutines.delay(1200L)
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
