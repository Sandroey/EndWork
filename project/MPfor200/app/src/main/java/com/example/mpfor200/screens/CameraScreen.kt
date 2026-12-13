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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.foundation.border
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.example.mpfor200.imaging.FilterProcessor
import com.example.mpfor200.GalleryActivity
import com.example.mpfor200.imaging.CoachDispatcher
import com.example.mpfor200.imaging.CompositionReport
import com.example.mpfor200.imaging.CompositionFrameAnalyzer
import com.example.mpfor200.imaging.PhotoStyle
import com.example.mpfor200.imaging.VoiceCoach
import com.example.mpfor200.imaging.ImageIo
import com.example.mpfor200.agent.AgentOptions
import com.example.mpfor200.agent.AgentOrchestrator
import com.example.mpfor200.agent.AgentRun
import com.example.mpfor200.agent.AgentTimeline
import com.example.mpfor200.ui.theme.NegativeSpaceTheme
import com.example.mpfor200.ui.theme.rememberPalette
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random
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
private val Surface2: Color @Composable get() = AppColor.surfaceRaised
private val Muted: Color @Composable get() = AppColor.textMuted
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
        hasPermission = results[Manifest.permission.CAMERA] == true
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
    var filterExpanded by remember { mutableStateOf(false) }
    var zoomExpanded by remember { mutableStateOf(false) }
    var shutterExpanded by remember { mutableStateOf(false) }
    var isoExpanded by remember { mutableStateOf(false) }
    var evExpanded by remember { mutableStateOf(false) }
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

    // ===== 现场教练（AI 构图） =====
    val coachEnabled = remember { mutableStateOf(SettingsManager.aiCoachEnabled) }
    val coachVoice = remember { mutableStateOf(SettingsManager.aiCoachVoice) }
    var liveReport by remember { mutableStateOf<CompositionReport?>(null) }
    // 一次拍摄只做一次构图决策：锁定后不再随画面重算取景框
    var lockedFraming by remember { mutableStateOf<com.example.mpfor200.imaging.FramingSuggestion?>(null) }
    // 预览框的像素尺寸：把"锁定的框"换算成屏幕像素后钉死，之后任何一帧都不再重算
    var previewSize by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    var lockedRect by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    // 平滑后的主体位置（显著性重心逐帧跳动，不平滑的话引导箭头会抖）
    var smoothSubject by remember { mutableStateOf<androidx.compose.ui.geometry.Offset?>(null) }
    // "框中心那个圈"的屏幕坐标：跟着画面内容跑，用来和屏幕中心圈比对
    var trackedScreen by remember { mutableStateOf<androidx.compose.ui.geometry.Offset?>(null) }
    // 原型阶段：锚点是随机取的，用来验证"跟踪 + 对齐"这套手感
    var anchorRandom by remember { mutableStateOf(false) }
    // 云端请求进行中：这期间不要下"构图不错"的结论，否则会出现"先说不错、再跳框"
    var awaitingCloud by remember { mutableStateOf(false) }
    // 当前建议的来源：cloud / local（端侧兜底）
    var framingSource by remember { mutableStateOf("") }
    // 云端明确判定"不需要调整"（crop ≈ 整幅）：此时不画白框，只给"可以直接拍"的结论
    var noAdjust by remember { mutableStateOf(false) }
    var alignHold by remember { mutableIntStateOf(0) }
    var alignedNow by remember { mutableStateOf(false) }
    var composeLocked by remember { mutableStateOf(false) }
    val composeSession = remember { com.example.mpfor200.imaging.ComposeSession() }
    var frameZoomApplied by remember { mutableStateOf(false) }
    // 相机"此刻"的实际倍率：推镜动画逐帧写入，白框尺寸跟着它走
    var liveZoom by remember { mutableStateOf(1f) }
    var coachTips by remember { mutableStateOf<List<String>>(emptyList()) }
    var coachStyle by remember { mutableStateOf("") }
    val coachDispatcher = remember { CoachDispatcher() }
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
            statusText = "已套用「${PhotoStyle.fromIndex(initialStyleIndex).label}」风格"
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
    // 自动变焦：主体进框后执行一次，之后不再动镜头
    LaunchedEffect(alignedNow, lockedFraming, composeLocked) {
        if (!composeLocked || !alignedNow || frameZoomApplied) return@LaunchedEffect
        val framing = lockedFraming ?: return@LaunchedEffect
        val wanted = framing.zoom.coerceIn(1f, maxOf(1f, maxHardwareZoom))
        if (kotlin.math.abs(wanted - selectedZoom) < 0.15f) {
            frameZoomApplied = true
            return@LaunchedEffect
        }

        // ① 先让"白框 + 周围压黑"停住，让用户看清成片范围
        kotlinx.coroutines.delay(1500)

        // ② 再用 1.1s 平滑推镜。
        //    关键：setZoomRatio 本身是瞬间生效的，必须逐帧写，硬件才会跟着缓动
        val from = liveZoom
        val frames = 33
        for (i in 1..frames) {
            val t = i / frames.toFloat()
            val eased = t * t * (3f - 2f * t)          // smoothstep
            val z = from + (wanted - from) * eased
            runCatching { camera?.cameraControl?.setZoomRatio(z) }
            liveZoom = z
            kotlinx.coroutines.delay(34)
        }
        liveZoom = wanted
        selectedZoom = wanted
        frameZoomApplied = true
        statusText = "已按取景框变焦到 ${formatZoom(wanted)}"
    }

    // 分析线程通过"合并通道"把最新一帧交给主线程：
    // 用 LaunchedEffect(liveReport) 会被每一帧重启、把进行中的请求取消掉，
    // 表现为永远只拿到本地兜底。这里改成单条常驻协程顺序消费。
    val reportChannel = remember { kotlinx.coroutines.channels.Channel<CompositionReport>(kotlinx.coroutines.channels.Channel.CONFLATED) }
    val frameAnalyzer = remember {
        CompositionFrameAnalyzer(
            enabled = { coachEnabled.value },
            onReport = { report -> reportChannel.trySend(report) }
        )
    }
    LaunchedEffect(Unit) {
        for (report in reportChannel) {
            liveReport = report
            // 主体位置做 EMA 平滑：没有它，引导箭头会跟着噪声乱跳
            val prev = smoothSubject
            val target = androidx.compose.ui.geometry.Offset(report.subjectX, report.subjectY)
            smoothSubject = if (prev == null) target else androidx.compose.ui.geometry.Offset(
                prev.x * 0.62f + target.x * 0.38f,
                prev.y * 0.62f + target.y * 0.38f
            )

            // 白框 = 最终成片范围：当前视野 × 倍率后，框应占据 framing.width × zoom 的比例
            if (composeLocked && !noAdjust && lockedFraming != null && previewSize.width > 0) {
                val shownSide = (lockedFraming!!.width * liveZoom).coerceIn(0.05f, 1.2f)
                lockedRect = if (shownSide >= 0.98f) {
                    null   // 放大到位后画面本身就是成片范围，不需要白框
                } else {
                    screenRectCentered(0.5f, 0.5f, shownSide, report, previewSize)
                }
            }
            // ---------- 内容跟踪：只让"圈"跟着内容走，框本身钉死不动 ----------
            if (composeLocked && previewSize.width > 0 && lockedFraming != null) {
                val tracked = frameAnalyzer.trackedCenter
                val box = lockedRect
                trackedScreen = tracked?.let { (tx, ty) ->
                    val p = normalizedToScreen(tx, ty, report, previewSize)
                    // 跟踪点被限制在框内：跑到框外说明已经跟丢或漂了，
                    // 让它贴边停住，用户至少还能看到"目标在哪个方向"
                    if (p != null && box != null) {
                        val margin = 4f
                        androidx.compose.ui.geometry.Offset(
                            p.x.coerceIn(box.left + margin, box.right - margin),
                            p.y.coerceIn(box.top + margin, box.bottom - margin)
                        )
                    } else p
                }
            }

            // ---------- 对齐判定：跟踪到的圈 ↔ 屏幕中心圈 ----------
            val marker = trackedScreen
            if (lockedRect != null && marker != null && previewSize.width > 0) {
                val screenCx = previewSize.width / 2f
                val screenCy = previewSize.height / 2f
                val dist = kotlin.math.hypot(
                    (marker.x - screenCx).toDouble(),
                    (marker.y - screenCy).toDouble()
                ).toFloat()
                // 阈值取预览短边的 5%：大约 30px，手持能稳定达成
                val threshold = minOf(previewSize.width, previewSize.height) * 0.05f
                if (dist <= threshold) {
                    alignHold = (alignHold + 1).coerceAtMost(8)
                } else {
                    alignHold = (alignHold - 1).coerceAtLeast(0)
                }
                alignedNow = alignHold >= 2
            }
            if (composeLocked) continue          // 已锁定：只更新实时主体，不重算框

            // 交给会话状态机：连续稳定两帧才锁定，锁完不再变
            if (!composeSession.onReport(report)) continue
            lockedFraming = composeSession.framing
            // 框一律画在屏幕正中：成片按中心裁切，AI 的"偏心"通过跟踪点表达——
            // 也就是"把当初落在框中心的那个内容，移到屏幕中心来"
            lockedRect = composeSession.framing?.let { f ->
                screenRectCentered(0.5f, 0.5f, f.width, report, previewSize)
            }
            // 原型阶段：锚点随机取（离中心 15%~30%，保证"看得见、够得着"），
            // 然后交给跟踪器钉在画面内容上——这就是"空间中固定"的含义
            val cloudFirst = true
            awaitingCloud = cloudFirst
            framingSource = if (cloudFirst) "" else "local"

            if (cloudFirst) {
                // 云端模式：出结果之前不显示任何框/结论，避免"端侧兜底先冒出来"
                lockedFraming = null
                lockedRect = null
                frameAnalyzer.stopTracking()
                trackedScreen = null
                alignHold = 0
                alignedNow = false
            }
            run {
            val base = composeSession.framing
            val ax: Float
            val ay: Float
            val trackRadius: Float
            if (cloudFirst) {
                // 云端主导：锚点就用 AI 框中心那块内容（正式态）
                ax = base?.centerX ?: 0.5f
                ay = base?.centerY ?: 0.5f
                trackRadius = ((base?.width ?: 0.7f) * 0.22f).coerceIn(0.05f, 0.18f)
                anchorRandom = false
            } else {
                // 端上主导（原型态）：随机取一个可达位置，验证双圈手感
                val angle = Math.random() * 2 * Math.PI
                val boxSide = base?.width ?: 0.7f
                val maxRadius = (boxSide * 0.32f).coerceIn(0.08f, 0.24f)
                val radius = maxRadius * (0.55f + Math.random().toFloat() * 0.45f)
                ax = (0.5f + (Math.cos(angle) * radius).toFloat()).coerceIn(0.12f, 0.88f)
                ay = (0.5f + (Math.sin(angle) * radius).toFloat()).coerceIn(0.12f, 0.88f)
                trackRadius = 0.09f
                anchorRandom = true
            }
            val anchor = frameAnalyzer.startTracking(ax, ay, trackRadius)
            trackedScreen = normalizedToScreen(anchor.first, anchor.second, report, previewSize)
            }
            composeLocked = true
            alignHold = 0
            // ---------- 多 agent 协作（云端） ----------
            // 端上先给出框，云端看图"复核或微调"；编排器已做 IoU 校验，
            // 云端若给了一个完全不同的框会被拒掉，不会出现"框乱跳"。
            var tips = emptyList<String>()
            var style = ""
            val jpeg = frameAnalyzer.latestJpeg
            if (jpeg != null && UserManager.isLoggedIn) {
                val outcome = runCatching {
                    com.example.mpfor200.server.ApiClient.api.agentCompose(
                        body = com.example.mpfor200.server.AgentComposeRequest(
                            image_b64 = android.util.Base64.encodeToString(
                                jpeg, android.util.Base64.NO_WRAP
                            ),
                            features = CoachDispatcher.featuresOf(report),
                            scene = "",
                            client_crop = composeSession.framing?.let {
                                listOf(it.left, it.top, it.width)
                            },
                            mode = "compose",
                            prefer = if (cloudFirst) "cloud" else "balanced",
                        )
                    )
                }.getOrNull()
                awaitingCloud = false
                if (outcome != null) {
                    tips = outcome.tips
                    style = outcome.style
                    framingSource = "cloud"
                    val f = outcome.framing
                    if (f != null && f.crop.size >= 3 && f.source != "client" && f.source != "none") {
                        val left = f.crop[0]
                        val top = f.crop[1]
                        val side = f.crop[2].coerceIn(0.34f, 0.98f)
                        val merged = com.example.mpfor200.imaging.FramingSuggestion(
                            left = left.coerceIn(0f, 1f - side),
                            top = top.coerceIn(0f, 1f - side),
                            right = left.coerceIn(0f, 1f - side) + side,
                            bottom = top.coerceIn(0f, 1f - side) + side,
                            zoom = f.zoom.coerceIn(1f, 3.2f),
                            gain = 0,
                            reason = f.reason.ifBlank { "云端取景建议" }
                        )
                        lockedFraming = merged
                        lockedRect = screenRectCentered(0.5f, 0.5f, merged.width, report, previewSize)
                        if (cloudFirst) {
                            noAdjust = merged.width >= 0.92f
                            if (merged.width >= 0.92f) {
                                lockedRect = null
                                // 云端判断"不需要调整"：锚点直接放在正中，两圈一开始就重合，
                                // 用户立刻得到"已经是好的构图"的反馈
                                frameAnalyzer.stopTracking()
                                trackedScreen = normalizedToScreen(0.5f, 0.5f, report, previewSize)
                                alignHold = 8
                                alignedNow = true
                            } else {
                                // 云端给了新框：锚点重新落在它的中心，双圈从头开始对齐
                                val a2 = frameAnalyzer.startTracking(
                                    merged.centerX, merged.centerY,
                                    (merged.width * 0.22f).coerceIn(0.05f, 0.18f)
                                )
                                trackedScreen = normalizedToScreen(a2.first, a2.second, report, previewSize)
                                alignHold = 0
                                alignedNow = false
                            }
                        }
                        statusText = "云端已复核取景框（${f.source}）"
                    }
                }
            }
            if (tips.isEmpty()) {
                // 云端不可用：退回端侧（本地阈值），并明确告诉用户这是端侧兜底
                awaitingCloud = false
                framingSource = "local"
                val fallback = coachDispatcher.request(report)
                tips = fallback.tips
                style = fallback.style
            }
            coachTips = tips
            coachStyle = style
            if (coachVoice.value && tips.isNotEmpty()) {
                voiceCoach.speak(tips.first())
            }
            statusText = if (report.framing != null) {
                "构图方案已确定，按提示移动手机"
            } else {
                "构图已经不错，可以直接拍"
            }
        }
    }
    DisposableEffect(Unit) {
        voiceCoach.init(ctx)
        onDispose { voiceCoach.release() }
    }
    DisposableEffect(Unit) {
        onDispose {
            runCatching { analysisExecutor.shutdown() }
            coachDispatcher.reset()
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
    LaunchedEffect(selectedZoom, camera, safeMaxHardwareZoom) {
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
    // EV 的唯一真相：显示、下发、入库都用这一份，避免"屏幕上 0.0 / 数据库里 +0.5"
    fun closePanels() {
        filterExpanded = false
        zoomExpanded = false
        shutterExpanded = false
        isoExpanded = false
        evExpanded = false
    }
    fun togglePanel(name: String) {
        val wasOpen = when(name) {
            "filter" -> filterExpanded
            "zoom" -> zoomExpanded
            "shutter" -> shutterExpanded
            "iso" -> isoExpanded
            else -> evExpanded
        }
        closePanels()
        if (!wasOpen) when(name) {
            "filter" -> filterExpanded = true
            "zoom" -> zoomExpanded = true
            "shutter" -> shutterExpanded = true
            "iso" -> isoExpanded = true
            else -> evExpanded = true
        }
    }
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

    Box(
        Modifier
            .fillMaxSize()
            .background(Bg)
            .padding(innerPadding)
    ) {
        Column(
            Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // 取景框：吃掉剩余高度，且始终保持 3:4（预览比例 = 成片比例）。
            // 以前是固定 3:4 + 底下 weight 撑开，屏幕一长中间就空出一条带。
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
            Box(
                Modifier
                    .fillMaxHeight()
                    .aspectRatio(3f / 4f, matchHeightConstraintsFirst = true)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Surface)
                    .border(0.8.dp, AppColor.stroke, RoundedCornerShape(18.dp))
                    .onSizeChanged { previewSize = it }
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
                        .onSizeChanged { previewSize = it }
                        .graphicsLayer {
                            scaleX = animatedDigitalZoom
                            scaleY = animatedDigitalZoom
                        }
                        .background(Color.Black, RoundedCornerShape(4.dp))
                )
                CompositionGuides(enabled = compositionEnabled.value, mode = compositionMode.value)
                if (coachEnabled.value) {
                    CoachOverlay(
                        report = liveReport,
                        boxRect = if (alignedNow) lockedRect else null,
                        subject = smoothSubject,
                        marker = trackedScreen,
                        lost = frameAnalyzer.trackingLost,
                        pending = awaitingCloud,
                        source = framingSource,
                        noAdjust = noAdjust,
                        hasFraming = lockedFraming != null,
                        wantedZoom = if (anchorRandom) selectedZoom else (lockedFraming?.zoom ?: 1f),
                        locked = composeLocked,
                        aligned = alignedNow,
                        tips = coachTips,
                        style = coachStyle,
                        currentZoom = selectedZoom,
                        onApplyZoom = { target ->
                            val clamped = target.coerceIn(1f, maxOf(1f, maxHardwareZoom))
                            selectedZoom = clamped
                            liveZoom = clamped
                            camera?.cameraControl?.setZoomRatio(clamped)
                            frameZoomApplied = true
                        },
                        onRecompose = {
                            composeLocked = false
                            lockedFraming = null
                            lockedRect = null
                            frameAnalyzer.stopTracking()
                            smoothSubject = null
                            trackedScreen = null
                            anchorRandom = false
                            alignHold = 0
                            alignedNow = false
                            // 重新构图：倍率退回 1×
                            selectedZoom = 1f
                            liveZoom = 1f
                            camera?.cameraControl?.setZoomRatio(1f)
                            frameZoomApplied = false
                            awaitingCloud = true
                            framingSource = ""
                            composeSession.reset()
                            frameZoomApplied = false
                            coachTips = emptyList()
                            statusText = "重新分析构图…"
                        }
                    )
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    if (selectedZoom > safeMaxHardwareZoom) {
                        Text(
                            "DIGITAL ${formatZoom(digitalZoom)}",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.sp,
                            color = Color.White.copy(0.8f)
                        )
                    } else {
                        Spacer(Modifier.width(1.dp))
                    }
                }
                Box(
                    Modifier
                        .fillMaxSize()
                        .alpha(flashAlpha)
                        .background(Color.White)
                )
                Box(
                    Modifier.fillMaxSize(),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    if (!composeLocked) {
                        Text(
                            statusText,
                        Modifier
                            .alpha(statusAlpha)
                            .padding(bottom = 16.dp),
                        fontFamily = FontFamily.Serif,
                        fontSize = 13.sp,
                        color = Color.White,
                        letterSpacing = 2.5.sp
                    )
                    }
                }
            }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                CameraControlChip("倍率", formatZoom(selectedZoom), zoomExpanded) { togglePanel("zoom") }
                CameraControlChip("滤镜", PhotoStyle.fromIndex(selectedStyle).label, filterExpanded) { togglePanel("filter") }
                CameraControlChip("快门", shutterValue, shutterExpanded) { togglePanel("shutter") }
                CameraControlChip("ISO", isoValue, isoExpanded) { togglePanel("iso") }
                CameraControlChip("EV", EV_OPTIONS[evIndex], evExpanded) { togglePanel("ev") }
            }
            AnimatedVisibility(visible = filterExpanded) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp, start = 20.dp, end = 20.dp)
                        .background(Surface, RoundedCornerShape(4.dp))
                        .padding(8.dp)
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        styleChoices.forEach { i ->
                            Box(
                                Modifier
                                    .defaultMinSize(minWidth = 64.dp)
                                    .background(
                                        if (selectedStyle == i) AppColor.accent else Surface2,
                                        RoundedCornerShape(2.dp)
                                    )
                                    .clickable(
                                        remember { MutableInteractionSource() },
                                        null
                                    ) {
                                        selectedStyle = i
                                        filterExpanded = false
                                    }
                                    .padding(
                                        horizontal = 14.dp,
                                        vertical = 7.dp
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    PhotoStyle.fromIndex(i).label,
                                    fontFamily = FontFamily.SansSerif,
                                    fontSize = 10.sp,
                                    color = if (selectedStyle == i) AppColor.accentOn else Light,
                                    letterSpacing = 1.sp
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(7.dp))
                    Text(
                        PhotoStyle.fromIndex(selectedStyle).desc,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 8.sp,
                        color = Muted.copy(0.7f),
                        letterSpacing = 1.sp,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            }
            AnimatedVisibility(visible = zoomExpanded) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp, start = 20.dp, end = 20.dp)
                        .background(Surface, RoundedCornerShape(4.dp))
                        .padding(8.dp)
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        zoomOptions.forEach { zoom ->
                            Box(
                                Modifier
                                    .defaultMinSize(minWidth = 52.dp)
                                    .background(
                                        if (selectedZoom == zoom) AppColor.accent else Surface2,
                                        RoundedCornerShape(2.dp)
                                    )
                                    .clickable(
                                        remember { MutableInteractionSource() },
                                        null
                                    ) {
                                        selectedZoom = zoom
                                        zoomExpanded = false
                                        statusText = if (zoom > safeMaxHardwareZoom) {
                                            "${formatZoom(zoom)} 数字裁切"
                                        } else {
                                            "${formatZoom(zoom)} 已切换"
                                        }
                                    }
                                    .padding(
                                        horizontal = 10.dp,
                                        vertical = 7.dp
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    formatZoom(zoom),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    color = if (selectedZoom == zoom) AppColor.accentOn else Light,
                                    letterSpacing = 0.5.sp
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(7.dp))
                    Text(
                        "1× / 2× / 5× 常用 · 超过设备硬件上限后使用数字裁切",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 8.sp,
                        color = Muted.copy(0.7f),
                        letterSpacing = 0.7.sp,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            }
            AnimatedVisibility(visible = shutterExpanded) {
                ControlPanel {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        shutterOptions.forEach { value -> OptionChip(value,shutterValue==value) { shutterValue=value; shutterExpanded=false; statusText="快门 $value" } }
                    }
                }
            }
            AnimatedVisibility(visible = isoExpanded) {
                ControlPanel {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        isoOptions.forEach { value -> OptionChip(value,isoValue==value) { isoValue=value; isoExpanded=false; statusText="ISO $value" } }
                    }
                }
            }
            AnimatedVisibility(visible = evExpanded) {
                ControlPanel {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        EV_OPTIONS.forEachIndexed { index,value -> OptionChip(value,evIndex==index) { evIndex=index; evExpanded=false; statusText="曝光补偿 $value EV" } }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            if (!filterExpanded && !zoomExpanded && !shutterExpanded && !isoExpanded && !evExpanded) {
                Text(
                    if (selectedZoom > safeMaxHardwareZoom) {
                        "硬件 ${formatZoom(safeMaxHardwareZoom)} · 数字 ${formatZoom(digitalZoom)} · ${PhotoStyle.fromIndex(selectedStyle).desc}"
                    } else {
                        PhotoStyle.fromIndex(selectedStyle).desc
                    },
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.sp,
                    color = Muted.copy(0.5f),
                    letterSpacing = 1.5.sp
                )
            }
            Spacer(Modifier.height(10.dp))

            // 倍率快捷：1× / 2× / 5× 是这个 App 最常用的三档，直接摆出来
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                zoomOptions.take(3).forEach { zoom ->
                    ZoomPill(
                        label = formatZoom(zoom),
                        active = selectedZoom == zoom,
                        onClick = {
                            selectedZoom = zoom
                            statusText = if (zoom > safeMaxHardwareZoom) {
                                "${formatZoom(zoom)} 数字裁切"
                            } else {
                                "${formatZoom(zoom)} 已切换"
                            }
                        }
                    )
                }
            }

            // 物理镜头切换：只有真拿到多颗后置镜头时才出现。
            // 默认包名只放出主摄；借壳厂商白名单包名后超广角才会出现（详见 CameraHardware）。
            if (backLenses.size > 1) {
                Spacer(Modifier.height(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    backLenses.forEach { lens ->
                        ZoomPill(
                            label = lens.label,
                            active = lensId == lens.id,
                            onClick = {
                                lensId = lens.id
                                selectedZoom = 1f
                                statusText = "已切到${lens.label}"
                            }
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))

            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 22.dp),
                    contentAlignment = Alignment.Center
                ) {
                    // 左：相册入口（刚拍完的照片都在系统相册）
                    GalleryEntry(
                        modifier = Modifier.align(Alignment.CenterStart),
                        onClick = { ctx.startActivity(Intent(ctx, GalleryActivity::class.java)) }
                    )
                    // 右：功能开关竖排，拇指够得到
                    Column(
                        Modifier.align(Alignment.CenterEnd),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        FuncToggle("构图", coachEnabled.value) {
                            coachEnabled.value = !coachEnabled.value
                            SettingsManager.aiCoachEnabled = coachEnabled.value
                            if (!coachEnabled.value) {
                                liveReport = null
                                coachTips = emptyList()
                                coachStyle = ""
                                composeLocked = false
                                lockedFraming = null
                                lockedRect = null
                                frameAnalyzer.stopTracking()
                                composeSession.reset()
                                frameZoomApplied = false
                            }
                            statusText = if (coachEnabled.value) {
                                "AI 构图已开启，移动手机找角度"
                            } else {
                                "AI 构图已关闭"
                            }
                        }
                        FuncToggle("AI", aiEnabled) {
                            aiEnabled = !aiEnabled
                            statusText = if (aiEnabled) "AI 一键处理已开启" else "AI 一键处理已关闭"
                        }
                        FuncToggle("闪光", flashOn) {
                            flashOn = !flashOn
                            statusText = if (flashOn) "闪光灯已开启" else "闪光灯已关闭"
                        }
                        // 三档高像素，互斥（同一时刻只能选一档）：
                        //   32MP  —— 端侧 Lanczos3，拍完立刻出图，离线可用，不产生新细节
                        //   50MP  —— 连拍 6 帧上传，服务端融合 + ESPCN×1，约 90 秒
                        //   200MP —— 同上，但中间多一级 Lanczos×2 再 ESPCN×1，约 120 秒
                        // 50/200 的细节都来自网络先验（感知清晰度），不是真实光学采样。
                        var superRes32 by remember { mutableStateOf(SettingsManager.superResolution32) }
                        var multiFrame by remember { mutableStateOf(SettingsManager.multiFrameSuperRes) }
                        var targetMp by remember { mutableStateOf(SettingsManager.superResolutionTargetMp) }

                        // 统一设置档位：0=关，32/50/200
                        fun setTier(tier: Int) {
                            superRes32 = tier == 32
                            multiFrame = tier == 50 || tier == 200
                            if (tier == 50 || tier == 200) targetMp = tier
                            SettingsManager.superResolution32 = superRes32
                            SettingsManager.multiFrameSuperRes = multiFrame
                            if (tier == 50 || tier == 200) SettingsManager.superResolutionTargetMp = tier
                        }
                        val currentTier = when {
                            superRes32 -> 32
                            multiFrame -> targetMp
                            else -> 0
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            FuncToggle("32MP", currentTier == 32) {
                                val next = if (currentTier == 32) 0 else 32
                                setTier(next)
                                statusText = if (next == 32)
                                    "32MP：端侧放大（12.6MP 插值，不新增细节）"
                                else "高像素已关闭，按 12.6MP 单张保存"
                            }
                            Spacer(Modifier.width(5.dp))
                            FuncToggle("50MP", currentTier == 50) {
                                val next = if (currentTier == 50) 0 else 50
                                setTier(next)
                                statusText = if (next == 50)
                                    "50MP：连拍 6 帧上传融合，约 90 秒"
                                else "高像素已关闭，按 12.6MP 单张保存"
                            }
                            Spacer(Modifier.width(5.dp))
                            FuncToggle("200MP", currentTier == 200) {
                                val next = if (currentTier == 200) 0 else 200
                                setTier(next)
                                statusText = if (next == 200)
                                    "200MP：连拍 6 帧，中间加一级插值，约 120 秒"
                                else "高像素已关闭，按 12.6MP 单张保存"
                            }
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(80.dp)
                            .clip(CircleShape)
                            .border(2.5.dp, White, CircleShape)
                            .padding(7.dp)
                            .clickable(
                                remember { MutableInteractionSource() },
                                null
                            ) {
                                flashAnimating = true
                                // ===== 50MP 模式：连拍 → 上传 → 服务端融合+放大 =====
                                if (SettingsManager.multiFrameSuperRes) {
                                    statusText = "准备连拍..."
                                    hires50Scope.launch {
                                        captureHires50(
                                            ctx = ctx,
                                            imageCapture = imageCapture,
                                            rotationProvider = { previewView?.display?.rotation ?: android.view.Surface.ROTATION_0 },
                                            onStatus = { statusText = it },
                                            onAeAwbLock = { burstLockAeAwb = it },
                                            targetMp = SettingsManager.superResolutionTargetMp,
                                        )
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
                                            val snapZoom = digitalZoom
                                            val snapSelectedZoom = selectedZoom
                                            val snapStyleIndex = selectedStyle
                                            val snapFraming = liveReport?.framing
                                            val snapShutter = shutterValue
                                            val snapIso = isoValue
                                            // 只保留一份 EV 来源：显示什么就记录什么
                                            val snapEv = EV_OPTIONS.getOrNull(evIndex) ?: "0.0"
                                            val snapStyle = PhotoStyle.fromIndex(selectedStyle)
                                            val runAgent = aiEnabled
                                            // 一张照片一次构图：拍完就解锁，下一张重新分析
                                            composeLocked = false
                                            lockedFraming = null
                                            lockedRect = null
                                            frameAnalyzer.stopTracking()
                                            composeSession.reset()
                                            frameZoomApplied = false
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

                                                        // AI 建议框：把"框住的那块"真正裁出来，
                                                        // 保证成片和屏幕上看到的取景框一致
                                                        // 取景框钉死、内容被用户移到中心：
                                                        // 成片就按"以画面中心、边长=framing 宽度"裁
                                                        val framed = snapFraming?.let { f ->
                                                            val side = f.width.coerceIn(0.2f, 1f)
                                                            val half = side / 2f
                                                            cropFraming(
                                                                cropped,
                                                                f.copy(
                                                                    left = (0.5f - half).coerceAtLeast(0f),
                                                                    top = (0.5f - half).coerceAtLeast(0f),
                                                                    right = (0.5f + half).coerceAtMost(1f),
                                                                    bottom = (0.5f + half).coerceAtMost(1f)
                                                                ),
                                                                snapZoom
                                                            )
                                                        } ?: cropped
                                                        if (framed !== cropped) cropped.recycle()

                                                        // 关掉 AI 时保持"拍完立刻套滤镜存相册"的旧行为
                                                        val styled = FilterProcessor.apply(framed, snapStyle)
                                                        if (styled !== framed) framed.recycle()
                                                        processed = styled

                                                        // ---- 12.6MP → 32MP 经典超分（可开关）----
                                                        // 本机 50MP 通道被厂商 CFA 白名单锁死，用 Lanczos3 补像素。
                                                        // 内存够才做：32MP 位图约 128MB，加上中间缓冲容易 OOM。
                                                        var upscaled: Bitmap? = null
                                                        var upscaleNote = ""
                                                        if (SettingsManager.superResolution32) {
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
                                .size(56.dp)
                                .background(White, CircleShape)
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    "轻 按 拍 摄",
                    fontFamily = FontFamily.Serif,
                    fontSize = 10.sp,
                    color = Muted,
                    letterSpacing = 3.5.sp
                )
            }
        }
        CamGrain()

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
                    // 回滚：退到上一个成功的处理步骤（分析/规划不算）
                    onRollback = {
                        val lastOk = run.steps.indexOfLast {
                            it.status == com.example.mpfor200.agent.StepStatus.OK
                        }
                        val target = lastOk - 1
                        if (target >= 2 && agentOrchestrator.rollbackTo(run, target)) {
                            Toast.makeText(ctx, "已回滚到上一步", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(ctx, "没有可回滚的步骤", Toast.LENGTH_SHORT).show()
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
@Composable
private fun CameraControlChip(label: String, value: String, expanded: Boolean, onClick: () -> Unit) {
    // 单行胶囊：标签 + 当前值，比原来两行的方块省下约 30dp 竖向空间
    Row(
        Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(if (expanded) AppColor.accentSoft else Surface)
            .border(
                width = 0.8.dp,
                color = if (expanded) AppColor.accent else AppColor.stroke,
                shape = RoundedCornerShape(percent = 50)
            )
            .clickable(remember { MutableInteractionSource() }, null, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontFamily = FontFamily.Monospace,
            fontSize = 9.sp,
            color = Muted,
            letterSpacing = 0.6.sp
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = value,
            fontFamily = FontFamily.SansSerif,
            fontSize = 11.sp,
            color = White,
            fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
            letterSpacing = 0.3.sp
        )
    }
}
@Composable
private fun ControlPanel(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top=8.dp,start=20.dp,end=20.dp)
            .background(Surface,RoundedCornerShape(4.dp))
            .padding(8.dp),
        content = content
    )
}
@Composable
private fun OptionChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .defaultMinSize(minWidth=52.dp)
            .background(if (selected) AppColor.accent else Surface2,RoundedCornerShape(2.dp))
            .clickable(remember { MutableInteractionSource() },null,onClick=onClick)
            .padding(horizontal=10.dp,vertical=7.dp),
        contentAlignment=Alignment.Center
    ) {
        Text(text,fontFamily=FontFamily.Monospace,fontSize=9.sp,color=if (selected) AppColor.accentOn else Light,letterSpacing=0.3.sp)
    }
}
private fun formatZoom(zoom: Float): String {
    return if (zoom % 1f == 0f) {
        "${zoom.toInt()}×"
    } else {
        "${zoom}×"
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

/**
 * 按 AI 建议框裁切。
 *
 * 先把"框"从整帧坐标换算到「数字裁切后的可视区」坐标：
 *   digitalZoom 裁掉的是四周，可视区宽度 = 1/zoom、左上偏移 = (1 - 1/zoom)/2。
 * 换算完再按归一化矩形裁，成片就和屏幕上的框一致了。
 */
private fun cropFraming(
    bitmap: Bitmap,
    framing: com.example.mpfor200.imaging.FramingSuggestion,
    digitalZoom: Float
): Bitmap {
    val safeZoom = digitalZoom.coerceAtLeast(1f)
    val visible = 1f / safeZoom
    val offset = (1f - visible) / 2f
    val left = ((framing.left - offset) / visible).coerceIn(0f, 0.999f)
    val top = ((framing.top - offset) / visible).coerceIn(0f, 0.999f)
    val w = (framing.width / visible).coerceIn(0.05f, 1f - left)
    val h = (framing.height / visible).coerceIn(0.05f, 1f - top)
    val x = (left * bitmap.width).toInt().coerceIn(0, bitmap.width - 1)
    val y = (top * bitmap.height).toInt().coerceIn(0, bitmap.height - 1)
    val cw = (w * bitmap.width).toInt().coerceIn(8, bitmap.width - x)
    val ch = (h * bitmap.height).toInt().coerceIn(8, bitmap.height - y)
    return Bitmap.createBitmap(bitmap, x, y, cw, ch)
}

/**
 * 把"锁定的取景框"从帧坐标换算成预览框内的像素矩形。
 *
 * 只在锁定那一刻算一次，之后框就是死坐标——用户移动手机时，
 * 动的只有画面和主体点，框不会跟着跑。这是"永远对不上"的直接解法。
 */
/** 主体归一化坐标 → 预览框内像素坐标（与 screenRectOf 用同一套映射） */
private fun subjectPxOf(
    subject: androidx.compose.ui.geometry.Offset,
    report: CompositionReport,
    size: androidx.compose.ui.unit.IntSize
): androidx.compose.ui.geometry.Offset? {
    if (size.width <= 0 || size.height <= 0) return null
    val w = size.width.toFloat()
    val h = size.height.toFloat()
    val frameAspect = report.width.toFloat() / report.height.coerceAtLeast(1)
    val boxAspect = w / h
    val x = if (frameAspect >= boxAspect) {
        val visible = boxAspect / frameAspect
        ((subject.x - (1f - visible) / 2f) / visible) * w
    } else subject.x * w
    val y = if (frameAspect >= boxAspect) subject.y * h
    else {
        val visible = frameAspect / boxAspect
        ((subject.y - (1f - visible) / 2f) / visible) * h
    }
    return androidx.compose.ui.geometry.Offset(x, y)
}

/** 屏幕坐标 → 归一化坐标（点选主体用） */
private fun screenToNormalized(
    p: androidx.compose.ui.geometry.Offset,
    report: CompositionReport,
    size: androidx.compose.ui.unit.IntSize
): Pair<Float, Float>? {
    if (size.width <= 0 || size.height <= 0) return null
    val w = size.width.toFloat()
    val h = size.height.toFloat()
    val frameAspect = report.width.toFloat() / report.height.coerceAtLeast(1)
    val boxAspect = w / h
    val nx: Float
    val ny: Float
    if (frameAspect >= boxAspect) {
        val visible = boxAspect / frameAspect
        nx = (p.x / w) * visible + (1f - visible) / 2f
        ny = p.y / h
    } else {
        val visible = frameAspect / boxAspect
        nx = p.x / w
        ny = (p.y / h) * visible + (1f - visible) / 2f
    }
    return nx.coerceIn(0f, 1f) to ny.coerceIn(0f, 1f)
}

/** 以某个点为中心给一版取景框（用户点选主体时用） */
private fun framingAround(
    point: androidx.compose.ui.geometry.Offset,
    side: Float = 0.70f
): com.example.mpfor200.imaging.FramingSuggestion {
    val half = side / 2f
    val left = (point.x - half).coerceIn(0f, 1f - side)
    val top = (point.y - half).coerceIn(0f, 1f - side)
    val zoom = (1f / side * 10f).toInt() / 10f
    return com.example.mpfor200.imaging.FramingSuggestion(
        left, top, left + side, top + side, zoom, 0, "以你选的主体为中心"
    )
}

/** 归一化坐标 → 预览框内像素坐标 */
private fun normalizedToScreen(
    nx: Float,
    ny: Float,
    report: CompositionReport,
    size: androidx.compose.ui.unit.IntSize
): androidx.compose.ui.geometry.Offset? {
    if (size.width <= 0 || size.height <= 0) return null
    val w = size.width.toFloat()
    val h = size.height.toFloat()
    val frameAspect = report.width.toFloat() / report.height.coerceAtLeast(1)
    val boxAspect = w / h
    val x = if (frameAspect >= boxAspect) {
        val visible = boxAspect / frameAspect
        ((nx - (1f - visible) / 2f) / visible) * w
    } else nx * w
    val y = if (frameAspect >= boxAspect) ny * h
    else {
        val visible = frameAspect / boxAspect
        ((ny - (1f - visible) / 2f) / visible) * h
    }
    return androidx.compose.ui.geometry.Offset(x, y)
}

/** 由"框中心 + 归一化边长"算出屏幕像素矩形（跟踪每帧都会用到） */
private fun screenRectCentered(
    cx: Float,
    cy: Float,
    side: Float,
    report: CompositionReport,
    size: androidx.compose.ui.unit.IntSize
): androidx.compose.ui.geometry.Rect? {
    if (size.width <= 0 || size.height <= 0 || side <= 0f) return null
    val w = size.width.toFloat()
    val h = size.height.toFloat()
    val frameAspect = report.width.toFloat() / report.height.coerceAtLeast(1)
    val boxAspect = w / h
    fun mapX(nx: Float): Float =
        if (frameAspect >= boxAspect) {
            val visible = boxAspect / frameAspect
            ((nx - (1f - visible) / 2f) / visible) * w
        } else nx * w

    fun mapY(ny: Float): Float =
        if (frameAspect >= boxAspect) ny * h
        else {
            val visible = frameAspect / boxAspect
            ((ny - (1f - visible) / 2f) / visible) * h
        }
    val half = side / 2f
    val leftN = (cx - half).coerceIn(0f, 1f - side)
    val topN = (cy - half).coerceIn(0f, 1f - side)
    return androidx.compose.ui.geometry.Rect(
        mapX(leftN), mapY(topN), mapX(leftN + side), mapY(topN + side)
    )
}

private fun screenRectOf(
    framing: com.example.mpfor200.imaging.FramingSuggestion,
    report: CompositionReport,
    size: androidx.compose.ui.unit.IntSize
): androidx.compose.ui.geometry.Rect? {
    if (size.width <= 0 || size.height <= 0) return null
    val w = size.width.toFloat()
    val h = size.height.toFloat()
    val frameAspect = report.width.toFloat() / report.height.coerceAtLeast(1)
    val boxAspect = w / h
    fun mapX(nx: Float): Float =
        if (frameAspect >= boxAspect) {
            val visible = boxAspect / frameAspect
            ((nx - (1f - visible) / 2f) / visible) * w
        } else nx * w

    fun mapY(ny: Float): Float =
        if (frameAspect >= boxAspect) ny * h
        else {
            val visible = frameAspect / boxAspect
            ((ny - (1f - visible) / 2f) / visible) * h
        }
    return androidx.compose.ui.geometry.Rect(
        mapX(framing.left), mapY(framing.top), mapX(framing.right), mapY(framing.bottom)
    )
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
 * 已知限制：连拍期间没有锁 AE/AWB，帧间曝光可能有轻微漂移；
 *   后端的中值鲁棒加权能吸收一部分，但暗光下仍可能出色块。
 */
private suspend fun captureHires50(
    ctx: android.content.Context,
    imageCapture: ImageCapture,
    rotationProvider: () -> Int,
    onStatus: (String) -> Unit,
    onAeAwbLock: (Boolean) -> Unit,
    targetMp: Int,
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
        // 给相机一点时间让 LOCK 真正生效到下发的帧上，否则第一帧可能还是未锁状态
        delay(400)

        for (i in 0 until count) {
            step("连拍 ${i + 1}/$count")
            val f = File(appCtx.cacheDir, "hires_${System.currentTimeMillis()}_$i.jpg")
            val frameStart = System.currentTimeMillis()
            val ok = captureOnce(appCtx, imageCapture, f)
            if (!ok) {
                step("连拍第 ${i + 1} 帧失败，请重试")
                return
            }
files.add(f)
            Log.i("Hires50", "第 ${i + 1} 帧完成，用时 ${System.currentTimeMillis() - frameStart}ms")
            // 间隔不需要太长：帧间位移来自手持抖动，几十毫秒也够；
            // 留一点只是为了不和下一帧的 takePicture 撞车
            delay(60)
        }
        Log.i("Hires50", "连拍完成 ${files.size} 帧，开始上传")

        val urls = ArrayList<String>(files.size)
        for ((i, f) in files.withIndex()) {
            step("上传 ${i + 1}/${files.size}")
            val bytes = withContext(Dispatchers.IO) { f.readBytes() }
            val part = MultipartBody.Part.createFormData(
                "file",
                f.name,
                bytes.toRequestBody("image/jpeg".toMediaType())
            )
            val res = ApiClient.api.uploadImage(file = part)
            urls.add(res.url)
        }
        Log.i("Hires50", "上传完成，调用 /api/ai/superres")

        step("云端融合中（${if (targetMp > 60) "约 120" else "约 90"} 秒，可切后台）...")
        val resp = ApiClient.api.aiSuperRes(
            body = AiSuperResRequest(image_urls = urls, target_mp = targetMp)
        )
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
        val msg = "50MP 失败：${e.message?.take(48) ?: e.javaClass.simpleName}"
        onStatus(msg)
        withContext(Dispatchers.Main) {
            android.widget.Toast.makeText(appCtx, msg, android.widget.Toast.LENGTH_LONG).show()
        }
    } finally {
        // 无论成功失败都要解锁，否则回到预览会一直是锁死的曝光
        onAeAwbLock(false)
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
@Composable
private fun CamGrain() {
    val d = remember {
        List(500) {
            Triple(
                Random.nextFloat(),
                Random.nextFloat(),
                Random.nextFloat() * 1.2f + 0.3f
            )
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        d.forEach { (x, y, r) ->
            drawCircle(
                Color.White.copy(0.012f),
                r,
                Offset(
                    x * size.width,
                    y * size.height
                )
            )
        }
    }
}

/**
 * AI 构图叠加层：分数、主体点、地平线、建议。
 *
 * 坐标系有个坑：PreviewView 用的是 FILL_CENTER，分析帧（4:3）会被裁掉两侧或上下。
 * 直接按 0..1 画，点会偏。这里按"等比铺满 + 居中裁剪"反算回屏幕坐标。
 */
/**
 * AI 取景引导的四段式叠加层。
 *
 *   ① 稳定 → 画面不抖了才开始分析（抖着给框只会让人更晕）
 *   ② 框选 → 压暗框外，画出建议取景框
 *   ③ 移动 → 屏幕正中一个准星 + 一条指向框中心的虚线路径 + 方位/距离
 *   ④ 对准 → 框变绿，自动把倍率落到建议值，提示可以按快门
 *
 * 坐标换算：PreviewView 是 FILL_CENTER，分析帧会被居中裁剪，
 * 所以归一化坐标要先按"铺满 + 居中裁"反算回屏幕。
 */
/**
 * AI 取景引导（一次决策 + 逐步引导）。
 *
 * 关键：取景框在"锁定"之后**不再随画面重算**。
 * 用户移动手机时，变的只是"主体现在在哪"，框始终钉在原地——
 * 否则框会跟着镜头跑，用起来像每次移动都重新开始。
 *
 * 四个阶段：
 *   ① 扫描（未锁定、画面在抖）→ 顶部"保持稳定" + 进度
 *   ② 锁定（框出现）         → 框外压暗 + 中心准星
 *   ③ 移动（未对准）         → 主体点 → 框中心的箭头 + 距离百分比
 *   ④ 对准                   → 框变绿、自动落到建议倍率
 */
/**
 * AI 取景引导（框钉死在屏幕上，移动的只有画面和主体点）。
 *
 * 关键修复：框在锁定那一刻就换算成**预览像素坐标**，之后不再参与任何计算。
 * 用户移动手机时，画面在动、主体点在动，框不动——这才可能"移到位"。
 * 判定也从"主体压到框中心"改成"主体进了框（内缩 12%）"，并带滞回防抖。
 */
/** 倍率快捷胶囊：选中用实心深色，未选是描边浅底 */
@Composable
private fun ZoomPill(label: String, active: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(width = 48.dp, height = 30.dp)
            .clip(CircleShape)
            .background(if (active) AppColor.accent else Surface)
            .border(
                width = 0.8.dp,
                color = if (active) Color.Transparent else AppColor.stroke,
                shape = CircleShape
            )
            .clickable(remember { MutableInteractionSource() }, null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontFamily = FontFamily.SansSerif,
            fontSize = 11.sp,
            fontWeight = if (active) androidx.compose.ui.text.font.FontWeight.SemiBold
            else androidx.compose.ui.text.font.FontWeight.Normal,
            color = if (active) AppColor.accentOn else Light.copy(alpha = 0.75f),
            letterSpacing = 0.3.sp
        )
    }
}

/** 左下角相册入口：拍完想马上看一眼时不用绕回首页 */
@Composable
private fun GalleryEntry(modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .size(46.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Surface)
            .border(0.8.dp, AppColor.stroke, RoundedCornerShape(12.dp))
            .clickable(remember { MutableInteractionSource() }, null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        androidx.compose.material3.Icon(
            imageVector = Icons.Rounded.PhotoLibrary,
            contentDescription = "相册",
            tint = Light,
            modifier = Modifier.size(20.dp)
        )
    }
}

/** 底部功能键：一个小胶囊开关，开启时高亮 */
@Composable
private fun FuncToggle(label: String, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(width = 52.dp, height = 30.dp)
            .background(if (on) AppColor.accent.copy(alpha = 0.18f) else Surface2, RoundedCornerShape(15.dp))
            .border(
                width = 1.dp,
                color = if (on) AppColor.accent.copy(alpha = 0.7f) else Color.Transparent,
                shape = RoundedCornerShape(15.dp)
            )
            .clickable(remember { MutableInteractionSource() }, null) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            letterSpacing = 0.5.sp,
            color = if (on) AppColor.accent else Light.copy(alpha = 0.45f)
        )
    }
}

@Composable
private fun CoachOverlay(
    report: CompositionReport?,
    boxRect: androidx.compose.ui.geometry.Rect?,
    subject: androidx.compose.ui.geometry.Offset?,
    marker: androidx.compose.ui.geometry.Offset?,
    lost: Boolean,
    pending: Boolean,
    source: String,
    noAdjust: Boolean,
    hasFraming: Boolean,
    wantedZoom: Float,
    locked: Boolean,
    aligned: Boolean,
    tips: List<String>,
    style: String,
    currentZoom: Float,
    onApplyZoom: (Float) -> Unit,
    onRecompose: () -> Unit
) {
    if (report == null) return

    val overlay = rememberPalette(dark = true)
    val accent = overlay.accent
    val ok = overlay.success
    val scoreColor = when {
        report.score >= 85 -> ok
        report.score >= 70 -> overlay.warning
        else -> overlay.danger
    }
    // 跟踪是 12fps 的，直接画会有"一格一格"的跳动；
    // 用 120ms 的线性插值把两次更新之间补平，视觉上是连续移动
    val markerAnimX by androidx.compose.animation.core.animateFloatAsState(
        targetValue = marker?.x ?: 0f,
        animationSpec = androidx.compose.animation.core.tween(280, easing = androidx.compose.animation.core.FastOutSlowInEasing),
        label = "markerX"
    )
    val markerAnimY by androidx.compose.animation.core.animateFloatAsState(
        targetValue = marker?.y ?: 0f,
        animationSpec = androidx.compose.animation.core.tween(280, easing = androidx.compose.animation.core.FastOutSlowInEasing),
        label = "markerY"
    )

    // 白框 + 压黑淡入淡出，避免"啪"地出现
    val boxAlpha by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (aligned && boxRect != null) 1f else 0f,
        animationSpec = androidx.compose.animation.core.tween(420),
        label = "boxAlpha"
    )

    val scanning = !locked
    val zoomAligned = kotlin.math.abs(wantedZoom - currentZoom) <= 0.2f

    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            val frameAspect = report.width.toFloat() / report.height.coerceAtLeast(1)
            val boxAspect = size.width / size.height
            fun mapX(nx: Float): Float =
                if (frameAspect >= boxAspect) {
                    val visible = boxAspect / frameAspect
                    ((nx - (1f - visible) / 2f) / visible) * size.width
                } else nx * size.width

            fun mapY(ny: Float): Float =
                if (frameAspect >= boxAspect) ny * size.height
                else {
                    val visible = frameAspect / boxAspect
                    ((ny - (1f - visible) / 2f) / visible) * size.height
                }

            // ② 框：坐标来自锁定那一刻，这里只负责画
            if (locked && (boxRect != null || marker != null)) {
                val l = boxRect?.left ?: 0f
                val t = boxRect?.top ?: 0f
                val r = boxRect?.right ?: 0f
                val b = boxRect?.bottom ?: 0f
                // 框可能有、也可能没有（放大到位后就不需要白框了），
                // 但双圈和主体框必须照常画——它们才是引导的主体
                if (boxRect != null) {
                val dim = Color.Black.copy(alpha = (if (aligned) 0.26f else 0.46f) * boxAlpha)
                drawRect(dim, Offset(0f, 0f), androidx.compose.ui.geometry.Size(size.width, t))
                drawRect(dim, Offset(0f, b), androidx.compose.ui.geometry.Size(size.width, size.height - b))
                drawRect(dim, Offset(0f, t), androidx.compose.ui.geometry.Size(l, b - t))
                drawRect(dim, Offset(r, t), androidx.compose.ui.geometry.Size(size.width - r, b - t))

                val boxColor = (if (aligned) ok else Color.White).copy(alpha = boxAlpha)
                drawRect(
                    color = boxColor,
                    topLeft = Offset(l, t),
                    size = androidx.compose.ui.geometry.Size(r - l, b - t),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(if (aligned) 2.5f else 1.5f)
                )
                val corner = minOf(r - l, b - t) * 0.14f
                listOf(
                    Offset(l, t) to Offset(l + corner, t),
                    Offset(l, t) to Offset(l, t + corner),
                    Offset(r, t) to Offset(r - corner, t),
                    Offset(r, t) to Offset(r, t + corner),
                    Offset(l, b) to Offset(l + corner, b),
                    Offset(l, b) to Offset(l, b - corner),
                    Offset(r, b) to Offset(r - corner, b),
                    Offset(r, b) to Offset(r, b - corner)
                ).forEach { (a, c) -> drawLine(boxColor, a, c, strokeWidth = 4f) }

                }

                // ③ 双圈：跟踪标记（跟着画面内容跑）↔ 屏幕中心圈
                //    注意：框本身是钉死不动的，动的只有这个标记和画面
                val hasMarker = marker != null
                val targetCx = if (hasMarker) markerAnimX else (l + r) / 2f
                val targetCy = if (hasMarker) markerAnimY else (t + b) / 2f
                val screenCx = size.width / 2f
                val screenCy = size.height / 2f
                val ringRadius = minOf(size.width, size.height) * 0.055f
                val ringColor = if (aligned) ok else accent

                // 屏幕中心圈（固定不动）
                drawCircle(
                    color = Color.White.copy(alpha = if (aligned) 0.9f else 0.55f),
                    radius = ringRadius,
                    center = Offset(screenCx, screenCy),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(2f)
                )
                // AI 框中心圈（跟着内容走）
                drawCircle(
                    color = ringColor,
                    radius = ringRadius,
                    center = Offset(targetCx, targetCy),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(2.5f)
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

            // 地平线
            if (kotlin.math.abs(report.tiltDegrees) > 0.3f) {
                val slope = kotlin.math.tan(Math.toRadians(report.tiltDegrees.toDouble())).toFloat()
                drawLine(
                    overlay.warning.copy(alpha = 0.8f),
                    Offset(mapX(0.02f), mapY(report.horizonY - 0.5f * slope)),
                    Offset(mapX(0.98f), mapY(report.horizonY + 0.5f * slope)),
                    strokeWidth = 2f
                )
            }
        }

        // 评分
        Row(
            Modifier
                .align(Alignment.TopStart)
                .padding(10.dp)
                .background(Color.Black.copy(alpha = 0.38f), RoundedCornerShape(4.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 来源徽标：一眼看出这条建议是云端给的，还是端侧兜底
            if (source.isNotEmpty()) {
                val isCloud = source == "cloud"
                Text(
                    if (isCloud) "云端" else "端侧兜底",
                    fontSize = 9.sp,
                    color = if (isCloud) overlay.accent else overlay.warning,
                    modifier = Modifier
                        .background(
                            (if (isCloud) overlay.accent else overlay.warning).copy(alpha = 0.18f),
                            RoundedCornerShape(4.dp)
                        )
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                )
                Spacer(Modifier.width(6.dp))
            }
            Text("评分 ${report.score}", fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = scoreColor)
            if (style.isNotBlank()) {
                Text(
                    "  ·  $style",
                    fontFamily = FontFamily.SansSerif,
                    fontSize = 9.sp,
                    color = overlay.textSecondary.copy(0.75f),
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 110.dp)
                )
            }
        }

        if (scanning) {
            Column(
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 12.dp)
                    .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(20.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("保持稳定 · 正在分析画面", fontSize = 10.5.sp, color = overlay.textPrimary.copy(0.92f))
                Spacer(Modifier.height(4.dp))
                Box(
                    Modifier
                        .width(96.dp)
                        .height(3.dp)
                        .background(overlay.textPrimary.copy(0.22f), RoundedCornerShape(2.dp))
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(report.stability.coerceIn(0.05f, 1f))
                            .height(3.dp)
                            .background(accent, RoundedCornerShape(2.dp))
                    )
                }
            }
        }

        Column(
            Modifier
                .align(Alignment.BottomStart)
                .padding(start = 10.dp, end = 10.dp, bottom = 66.dp)
                .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(4.dp))
                .padding(horizontal = 9.dp, vertical = 6.dp)
        ) {
            when {
                scanning -> Text("等画面稳定后再给建议", fontSize = 10.5.sp, color = overlay.textPrimary.copy(0.9f))

                // 云端还在算：先说"正在判断"，不要提前下"构图不错"的结论
                pending -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("云端正在判断构图…", fontSize = 10.5.sp, color = overlay.accent)
                }

                // 云端明确说"不用调整"：不再要求用户对齐，直接给结论
                noAdjust -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (source == "cloud") "云端判断：当前构图已好，可以直接拍"
                        else "构图已经不错，直接拍就行",
                        fontSize = 10.5.sp,
                        color = ok
                    )
                    Spacer(Modifier.width(8.dp))
                    RecomposeChip(accent, onRecompose)
                }

                // 还没拿到任何建议（端上也没框）：这时候才说"构图不错"
                !hasFraming -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (source == "cloud") "云端判断：当前构图已好，可以直接拍"
                        else "构图已经不错，直接拍就行",
                        fontSize = 10.5.sp,
                        color = ok
                    )
                    Spacer(Modifier.width(8.dp))
                    RecomposeChip(accent, onRecompose)
                }

                aligned -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("●", fontSize = 9.sp, color = ok)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (zoomAligned) "已重合 · ${formatZoom(currentZoom)} · 可以拍"
                        else "已重合 · 正在变焦…",
                        fontSize = 10.5.sp,
                        color = ok
                    )
                    Spacer(Modifier.width(8.dp))
                    RecomposeChip(accent, onRecompose)
                }

                lost -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("这块画面纹理不足，挪一下手机或点重新构图", fontSize = 10.5.sp, color = overlay.danger)
                    Spacer(Modifier.width(8.dp))
                    RecomposeChip(accent, onRecompose)
                }

                else -> {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "移动手机，让两个圈重合",
                                fontSize = 10.5.sp,
                                color = overlay.textPrimary.copy(0.95f)
                            )
                        }
                        Spacer(Modifier.height(3.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "对准后自动变焦到 ${formatZoom(wantedZoom)}",
                                fontSize = 10.sp,
                                color = overlay.textSecondary.copy(0.85f)
                            )
                            if (wantedZoom > currentZoom + 0.2f) {
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "立即变焦",
                                    fontSize = 9.5.sp,
                                    color = accent,
                                    modifier = Modifier
                                        .background(accent.copy(alpha = 0.18f), RoundedCornerShape(3.dp))
                                        .clickable { onApplyZoom(wantedZoom) }
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            RecomposeChip(accent, onRecompose)
                        }
                    }
                }
            }
            tips.firstOrNull()?.takeIf { !scanning }?.let {
                Text("· $it", fontSize = 10.sp, color = overlay.textPrimary.copy(0.85f), lineHeight = 14.sp)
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
