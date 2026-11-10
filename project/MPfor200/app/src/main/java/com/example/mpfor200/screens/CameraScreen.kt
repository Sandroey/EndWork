package com.example.mpfor200.screens

import com.example.mpfor200.ui.theme.AppColor
import android.Manifest
import android.content.ContentValues
import android.content.Context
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
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.example.mpfor200.imaging.PhotoStyle
import com.example.mpfor200.imaging.ImageIo
import com.example.mpfor200.agent.AgentOptions
import com.example.mpfor200.agent.AgentOrchestrator
import com.example.mpfor200.agent.AgentRun
import com.example.mpfor200.agent.AgentTimeline
import com.example.mpfor200.ui.theme.NegativeSpaceTheme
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Bg: Color get() = AppColor.background
private val Surface: Color get() = AppColor.backgroundElevated
private val Surface2: Color get() = AppColor.surfaceRaised
private val Muted: Color get() = AppColor.textMuted
private val Light: Color get() = AppColor.textSecondary
private val White: Color get() = AppColor.textPrimary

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
fun CameraScreen(innerPadding: PaddingValues) {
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
        CameraContent(innerPadding)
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
private fun CameraContent(innerPadding: PaddingValues) {
    val ctx = LocalContext.current
    SettingsManager.init(ctx)
    val lifecycleOwner = ctx as androidx.lifecycle.LifecycleOwner
    // 项目叫 200MP，图像质量必须优先：默认 captureMode 会为了速度降分辨率
    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .build()
    }
    var previewView by remember { mutableStateOf<PreviewView?>(null) }
    var cameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var camera by remember { mutableStateOf<androidx.camera.core.Camera?>(null) }
    var flashOn by remember { mutableStateOf(false) }
    var selectedStyle by rememberSaveable { mutableIntStateOf(0) }
    var selectedZoom by rememberSaveable { mutableFloatStateOf(1f) }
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

    // ===== Agent 相关状态 =====
    val agentOrchestrator = remember { AgentOrchestrator() }
    var agentRun by remember { mutableStateOf<AgentRun?>(null) }
    var agentOptions by remember { mutableStateOf<AgentOptions?>(null) }
    var agentSource by remember { mutableStateOf<Bitmap?>(null) }
    var agentJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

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
    LaunchedEffect(previewView, cameraProvider) {
        val provider = cameraProvider ?: return@LaunchedEffect
        val view = previewView ?: return@LaunchedEffect
        val preview = Preview.Builder()
            .build()
            .also {
                it.surfaceProvider = view.surfaceProvider
            }
        try {
            provider.unbindAll()
            val boundCamera = provider.bindToLifecycle(
                lifecycleOwner,
                CameraSelector.DEFAULT_BACK_CAMERA,
                preview,
                imageCapture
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
        animationSpec = tween(180),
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
    val styles = PhotoStyle.LABELS
    val filterDesc = PhotoStyle.ALL.map { it.desc }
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
            camera2Control.setCaptureRequestOptions(builder.build())
        } catch (e: Exception) {
            Log.e("CameraPro", "专业参数设置失败", e)
        }
    }
    LaunchedEffect(shutterValue, isoValue, evIndex, camera) {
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
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .aspectRatio(3f / 4f)
                    .background(Surface, RoundedCornerShape(6.dp))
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
                        .padding(4.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .graphicsLayer {
                            scaleX = animatedDigitalZoom
                            scaleY = animatedDigitalZoom
                        }
                        .background(Color.Black, RoundedCornerShape(4.dp))
                )
                CompositionGuides(enabled = compositionEnabled.value, mode = compositionMode.value)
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
                            color = Light.copy(0.6f)
                        )
                    } else {
                        Spacer(Modifier.width(1.dp))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // AI 一键处理开关：开启后每次拍照自动跑 Agent 流水线
                        Text(
                            if (aiEnabled) "AI ON" else "AI OFF",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.sp,
                            color = if (aiEnabled) Color(0xFF00D2FC) else Light.copy(0.3f),
                            modifier = Modifier
                                .clickable(remember { MutableInteractionSource() }, null) {
                                    aiEnabled = !aiEnabled
                                    statusText = if (aiEnabled) {
                                        "AI 一键处理已开启"
                                    } else {
                                        "AI 一键处理已关闭"
                                    }
                                }
                                .padding(end = 10.dp)
                        )
                        Text(
                            if (flashOn) "⚡ ON" else "⚡ OFF",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.sp,
                            color = if (flashOn) Light.copy(0.6f) else Light.copy(0.3f),
                            modifier = Modifier.clickable(
                                remember { MutableInteractionSource() },
                                null
                            ) {
                                flashOn = !flashOn
                            }
                        )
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
                    Text(
                        statusText,
                        Modifier
                            .alpha(statusAlpha)
                            .padding(bottom = 16.dp),
                        fontFamily = FontFamily.Serif,
                        fontSize = 13.sp,
                        color = White,
                        letterSpacing = 2.5.sp
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                CameraControlChip("倍率", formatZoom(selectedZoom), zoomExpanded) { togglePanel("zoom") }
                CameraControlChip("滤镜", styles[selectedStyle], filterExpanded) { togglePanel("filter") }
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
                        styles.forEachIndexed { i, style ->
                            Box(
                                Modifier
                                    .defaultMinSize(minWidth = 64.dp)
                                    .background(
                                        if (selectedStyle == i) White else Surface2,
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
                                    style,
                                    fontFamily = FontFamily.SansSerif,
                                    fontSize = 10.sp,
                                    color = if (selectedStyle == i) Bg else Light,
                                    letterSpacing = 1.sp
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(7.dp))
                    Text(
                        filterDesc[selectedStyle],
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
                                        if (selectedZoom == zoom) White else Surface2,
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
                                    color = if (selectedZoom == zoom) Bg else Light,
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
                        "硬件 ${formatZoom(safeMaxHardwareZoom)} · 数字 ${formatZoom(digitalZoom)} · ${filterDesc[selectedStyle]}"
                    } else {
                        filterDesc[selectedStyle]
                    },
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.sp,
                    color = Muted.copy(0.5f),
                    letterSpacing = 1.5.sp
                )
            }
            Spacer(Modifier.weight(1f))
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = 36.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        Modifier
                            .align(Alignment.CenterStart)
                            .padding(start = 24.dp)
                            .size(44.dp)
                            .background(if (compositionEnabled.value) White else Surface2, CircleShape)
                            .clickable(
                                remember { MutableInteractionSource() },
                                null
                            ) {
                                compositionEnabled.value = !compositionEnabled.value
                                SettingsManager.compositionEnabled = compositionEnabled.value
                                statusText = if (compositionEnabled.value) "构图辅助已开启" else "构图辅助已关闭"
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("构图", fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = if (compositionEnabled.value) Bg else Light, letterSpacing = 1.sp)
                    }
                    Box(
                        modifier = Modifier
                            .size(76.dp)
                            .background(Surface2, CircleShape)
                            .padding(4.dp)
                            .clickable(
                                remember { MutableInteractionSource() },
                                null
                            ) {
                                flashAnimating = true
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

                                                        // 关掉 AI 时保持"拍完立刻套滤镜存相册"的旧行为
                                                        val styled = FilterProcessor.apply(cropped, snapStyle)
                                                        if (styled !== cropped) cropped.recycle()
                                                        processed = styled

                                                        val savedUri = saveBitmap(ctx, styled)
                                                        if (savedUri == null) {
                                                            "保存失败"
                                                        } else {
                                                            when {
                                                                snapSelectedZoom > safeMaxHardwareZoom ->
                                                                    "${formatZoom(snapSelectedZoom)} 已保存 · 数字裁切"

                                                                else -> "${formatZoom(snapSelectedZoom)} 已保存"
                                                            }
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
                        .padding(horizontal = 10.dp, vertical = 12.dp)
                        .verticalScroll(rememberScrollState()),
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
                    onDismiss = {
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
    Box(
        Modifier
            .widthIn(min = 64.dp)
            .background(if (expanded) Surface2 else Surface, RoundedCornerShape(4.dp))
            .clickable(remember { MutableInteractionSource() }, null, onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label,fontFamily=FontFamily.Monospace,fontSize=7.sp,color=Muted,letterSpacing=1.2.sp)
            Spacer(Modifier.height(2.dp))
            Text(value,fontFamily=FontFamily.SansSerif,fontSize=10.sp,color=White,letterSpacing=0.5.sp)
        }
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
            .background(if(selected) White else Surface2,RoundedCornerShape(2.dp))
            .clickable(remember { MutableInteractionSource() },null,onClick=onClick)
            .padding(horizontal=10.dp,vertical=7.dp),
        contentAlignment=Alignment.Center
    ) {
        Text(text,fontFamily=FontFamily.Monospace,fontSize=9.sp,color=if(selected) Bg else Light,letterSpacing=0.3.sp)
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
private fun saveBitmap(
    ctx: android.content.Context,
    bitmap: Bitmap
): String? {
    return try {
        val values = ContentValues().apply {
            put(
                MediaStore.MediaColumns.DISPLAY_NAME,
                "IMG_${System.currentTimeMillis()}"
            )
            put(
                MediaStore.MediaColumns.MIME_TYPE,
                "image/jpeg"
            )
            if (Build.VERSION.SDK_INT > Build.VERSION_CODES.P) {
                put(
                    MediaStore.Images.Media.RELATIVE_PATH,
                    "Pictures/BlackWhite"
                )
            }
        }
        val uri = ctx.contentResolver.insert(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            values
        )
        uri?.let {
            ctx.contentResolver.openOutputStream(it)?.use { stream ->
                bitmap.compress(
                    Bitmap.CompressFormat.JPEG,
                    95,
                    stream
                )
            }
            it.toString()
        }
    } catch (e: Exception) {
        Log.e(
            "Save",
            "保存失败",
            e
        )
        null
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
    val cornerColor = Light.copy(0.35f)
    val guideColor = if (enabled) Color.White.copy(0.55f) else Color.White.copy(0.10f)
    val accentColor = if (enabled) Color(0xFF00D2FC).copy(0.7f) else Color.White.copy(0.08f)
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
                val lineColor = if (isLevel) Color(0xFF00FF88).copy(0.8f) else accentColor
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
                    drawCircle(Color(0xFF00FF88).copy(0.15f), 40f, Offset(size.width / 2, size.height / 2))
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
