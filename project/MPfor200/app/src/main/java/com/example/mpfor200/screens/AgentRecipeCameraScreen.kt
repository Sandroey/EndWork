package com.example.mpfor200.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.mpfor200.camera.fx.CameraFilterPreview
import com.example.mpfor200.camera.recipe.*
import com.example.mpfor200.agent.photography.AgentRecipeLook
import com.example.mpfor200.agent.photography.RecipeSettingsStatus
import com.example.mpfor200.ui.theme.AppColor
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Restricted real-camera content for a future verified C0 CameraActivity handoff.
 * No production caller or permission requester in this packet; never construct from
 * naked Intent parameters. Normal CameraScreen remains completely separate.
 */
@Composable
internal fun AgentRecipeCameraScreen(
    authority: RecipeCameraAuthority,
    onExit: () -> Unit,
    onExitToOrdinaryCamera: () -> Unit
) {
    val ctx = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val recipe = remember(authority) { authority.recipe }
    val controller = remember(authority, lifecycleOwner) { AgentRecipeSessionController(authority) }
    val port = remember(controller) { AndroidRecipeCameraPort(ctx,lifecycleOwner,authority,controller) }
    var state by remember(controller) { mutableStateOf(controller.view()) }
    var bindingTicket by remember(controller) { mutableStateOf<RecipeBindTicket?>(null) }
    var applyTicket by remember(controller) { mutableStateOf<RecipeApplyTicket?>(null) }
    var captureTicket by remember(controller) { mutableStateOf<RecipeCaptureTicket?>(null) }
    var preview by remember(controller) { mutableStateOf<PreviewView?>(null) }
    var measured by remember(controller) { mutableStateOf(IntSize.Zero) }
    var previewMethod by remember(controller) { mutableStateOf<CameraFilterPreview.Method?>(null) }
    var showResult by remember(controller) { mutableStateOf(false) }
    var showOriginal by remember(controller) { mutableStateOf(false) }
    var resultBitmap by remember(controller) { mutableStateOf<Bitmap?>(null) }
    val glass = rememberLayerBackdrop()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val aiMotion = remember(rtl) { CameraAiMotion(rtl) }

    fun refresh() {
        state = controller.view()
        if (state.phase == RecipeCameraPhase.CLOSED || state.phase == RecipeCameraPhase.UNSUPPORTED) {
            showResult = false
            resultBitmap = null
        }
        previewMethod = port.previewMethod()
    }

    fun leave(ordinary: Boolean) {
        port.close()
        resultBitmap = null
        showResult = false
        if (ordinary) onExitToOrdinaryCamera() else onExit()
    }

    suspend fun applyCurrent(ticket: RecipeBindTicket) {
        val applying = controller.claimApply(ticket) ?: return
        applyTicket = applying
        refresh()
        val actual = try { port.apply(applying) } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }
        if (actual != null) controller.observeReadback(applying,actual)
        else port.close()
        refresh()
    }

    DisposableEffect(port,lifecycleOwner) {
        val observer = LifecycleEventObserver { _,event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP ||
                event == Lifecycle.Event.ON_DESTROY) {
                // Expected permission prompts are handled before this content mounts by C0.
                // No backgrounded camera recipe can silently restart a binding or shutter.
                port.close()
                showResult = false
                resultBitmap = null
                refresh()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            port.close()
        }
    }
    BackHandler { leave(false) }

    // Logical authority can be revoked by an actual account or foreground-surface
    // change without a lifecycle event (e.g. multi-resume). Keep no camera binding
    // or result preview in that case, including while waiting for EV acceptance.
    LaunchedEffect(port,authority) {
        while (controller.view().phase != RecipeCameraPhase.CLOSED) {
            if (controller.closeIfAuthorityLost()) {
                port.close()
                showResult = false
                resultBitmap = null
                refresh()
                break
            }
            delay(50)
        }
    }

    LaunchedEffect(port) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            controller.unavailableBeforeBind(RecipeCameraIssue.STORAGE_UNSUPPORTED)
            refresh()
            return@LaunchedEffect
        }
        if (ContextCompat.checkSelfPermission(ctx,Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            controller.unavailableBeforeBind(RecipeCameraIssue.CAMERA_PERMISSION)
            refresh()
            return@LaunchedEffect
        }
        val target = snapshotFlow { preview?.takeIf { measured.width > 0 && measured.height > 0 } }
            .first { it != null } ?: return@LaunchedEffect
        val ticket = controller.beginBinding() ?: return@LaunchedEffect
        bindingTicket = ticket
        refresh()
        when (val result = port.bind(target,ticket)) {
            is AndroidRecipeBindResult.Failed -> controller.failBinding(ticket,result.issue)
            is AndroidRecipeBindResult.Bound -> {
                controller.observeCapabilities(ticket,result.caps)
                refresh()
                if (state.phase == RecipeCameraPhase.BOUND) applyCurrent(ticket)
                else if (state.phase == RecipeCameraPhase.UNSUPPORTED) port.stopBindingUnsupported()
            }
        }
        refresh()
    }

    // Read only current new CameraX evidence; never automatically resubmit a setting or capture.
    LaunchedEffect(port,applyTicket) {
        val applying = applyTicket ?: return@LaunchedEffect
        while (controller.applyCurrent(applying)) {
            val phase = controller.view().phase
            if (phase in setOf(RecipeCameraPhase.PARTIAL,RecipeCameraPhase.READY,RecipeCameraPhase.SAVED,
                    RecipeCameraPhase.CAPTURE_FAILED,RecipeCameraPhase.RENDER_FAILED,RecipeCameraPhase.SAVE_FAILED,
                    RecipeCameraPhase.SAVE_UNKNOWN)) {
                val observation = port.observation(applying)
                if (observation != null) controller.observeReadback(applying,observation)
                else {
                    port.close()
                    refresh()
                    break
                }
                refresh()
            }
            delay(250)
        }
    }

    LaunchedEffect(port,captureTicket,showResult,showOriginal) {
        resultBitmap = null
        val ticket = captureTicket ?: return@LaunchedEffect
        if (showResult) {
            val requestedOriginal = showOriginal
            val decoded = port.previewBitmap(ticket,requestedOriginal)
            // Actual decode is asynchronous. Never display a late private image after
            // a close, revocation, new manual capture or change of preview selection.
            if (showResult && showOriginal == requestedOriginal && captureTicket === ticket &&
                controller.captureCurrent(ticket) && controller.view().phase !in
                setOf(RecipeCameraPhase.CLOSED,RecipeCameraPhase.UNSUPPORTED)) resultBitmap = decoded
            else decoded?.recycle()
        }
    }

    suspend fun finishLocalSave(ticket: RecipeSaveTicket) {
        val result = try { port.save(ticket) }
        catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { RecipeLocalSaveResult.Unknown(RecipeSaveFailure.UNKNOWN) }
        catch (_: OutOfMemoryError) { RecipeLocalSaveResult.Unknown(RecipeSaveFailure.UNKNOWN) }
        controller.finishSave(ticket,result)
        refresh()
    }

    fun manualShutter() {
        val applying = applyTicket ?: return
        val observation = port.observation(applying) ?: return
        val ticket = controller.claimShutter(applying,observation) ?: run { refresh(); return }
        captureTicket = ticket
        showResult = false
        resultBitmap = null
        refresh()
        scope.launch {
            try {
                val result = port.captureAndPrepare(ticket,::refresh)
                if (result == null) controller.failCapture(ticket,RecipeCameraIssue.CAPTURE_FAILED)
                else if (controller.finishProcessing(ticket,result)) {
                    refresh()
                    val save = controller.claimPrimarySave(ticket)
                    if (save != null) {
                        refresh()
                        finishLocalSave(save)
                    }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                controller.failCapture(ticket,RecipeCameraIssue.CAPTURE_FAILED)
            } catch (_: OutOfMemoryError) {
                controller.failCapture(ticket,RecipeCameraIssue.MEMORY_LIMIT)
            }
            refresh()
        }
    }

    fun saveOriginal() {
        val capture = captureTicket ?: return
        val ticket = controller.claimOriginalSave(capture) ?: return
        refresh()
        scope.launch {
            finishLocalSave(ticket)
        }
    }

    val savedUri = (state.currentPrimaryReceipt ?: state.currentOriginalReceipt)?.row?.uri
        ?.takeIf(::isRecipeMediaItem)?.let(Uri::parse)
    val usable = state.phase != RecipeCameraPhase.CLOSED && state.phase != RecipeCameraPhase.UNSUPPORTED
    val configured = usable && state.readback == RecipeSettingsStatus.SETTINGS_VERIFIED
    val busy = state.phase in setOf(RecipeCameraPhase.CAPTURING,RecipeCameraPhase.PROCESSING,RecipeCameraPhase.SAVING)
    Box(Modifier.fillMaxSize().background(AppColor.background).testTag("agentRecipeCamera")) {
        CameraLight(glass)
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                CameraRoundButton(glass,Icons.Rounded.ArrowBack,"返回",onClick = { leave(false) })
                Column(Modifier.weight(1f).padding(horizontal = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("拍照 · 本次预设",fontSize = 18.sp,fontWeight = FontWeight.SemiBold,color = AppColor.textPrimary)
                    if (recipe.approximateBrandLook) Text("本机影调近似，不是官方相机配置",fontSize = 11.sp,color = AppColor.textSecondary)
                }
                TextButton(onClick = { leave(true) }) { Text("普通相机",color = AppColor.accent,fontSize = 12.sp) }
            }
            val desired = String.format(Locale.ROOT,"%+.1f",recipe.desiredEvTenths / 10.0)
            val actual = state.resolution?.let { String.format(Locale.ROOT,"%+.2f",it.deviceEv) }
            Surface(shape = RoundedCornerShape(22.dp),color = AppColor.backgroundElevated) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp,vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("后置 1× · 4:3 · 自动曝光 / 白平衡",fontSize = 12.sp,color = AppColor.textPrimary)
                    Text("EV 建议 $desired" + (actual?.let { " · 设备 " + it } ?: "") +
                        " · " + recipe.localLookLabel + " " + recipe.strengthPercent + "%",
                        fontSize = 12.sp,color = AppColor.textPrimary)
                    Text(if (configured) "应用参数已读回 · 本机单拍" else "以上是本次请求参数，等待设备核验",
                        color = if (configured) AppColor.accent else AppColor.textSecondary,fontSize = 11.sp)
                }
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(vertical = 8.dp),
                contentAlignment = Alignment.Center) {
                val width = minOf(maxWidth,maxHeight * .75f)
                Box(Modifier.width(width).height(width * 4f / 3f).clipToBounds().background(Color.Black),
                    contentAlignment = Alignment.Center) {
                    if (usable) AndroidView(
                        factory = { c ->
                            PreviewView(c).apply {
                                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                                scaleType = PreviewView.ScaleType.FILL_CENTER
                            }
                        },
                        update = { preview = it },
                        modifier = Modifier.fillMaxSize().onSizeChanged { measured = it }.testTag("recipeLivePreview")
                    )
                    if (state.phase == RecipeCameraPhase.ADJUSTMENT_REQUIRED) {
                        Surface(shape = RoundedCornerShape(16.dp),color = AppColor.backgroundElevated) {
                            Column(Modifier.padding(18.dp),horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("设备曝光档位需要调整",fontWeight = FontWeight.SemiBold,color = AppColor.textPrimary)
                                Text("你请求 $desired EV，设备实际 $actual EV",fontSize = 12.sp,color = AppColor.textSecondary)
                                TextButton(onClick = {
                                    val ticket = bindingTicket
                                    if (ticket != null && controller.confirmAdjustment(ticket)) {
                                        refresh()
                                        scope.launch { applyCurrent(ticket) }
                                    }
                                }) { Text("接受设备档位") }
                            }
                        }
                    }
                }
            }
            Text("预览：" + when (previewMethod) {
                CameraFilterPreview.Method.GPU_LUT -> "已配置 GPU 影调"
                CameraFilterPreview.Method.APPROXIMATE_MATRIX -> "兼容近似影调"
                CameraFilterPreview.Method.ORIGINAL -> "原色"
                null -> "未核验"
            },color = AppColor.textSecondary,fontSize = 11.sp)
            Text(recipeCameraStatus(state),color = if (configured && !busy) AppColor.accent else AppColor.textPrimary,
                fontSize = 13.sp,modifier = Modifier.padding(vertical = 6.dp).testTag("recipeCameraStatus"))
            if (state.originalSaveOutcome != null) Text(when (state.originalSaveOutcome) {
                is RecipeLocalSaveResult.Saved -> "原色照片已另存（已移除定位元数据）"
                is RecipeLocalSaveResult.NotSaved -> "原色另存未完成"
                else -> "原色另存结果未确认，不会自动重试"
            },fontSize = 12.sp,color = AppColor.textSecondary)
            Row(horizontalArrangement = Arrangement.Center) {
                if (captureTicket?.let(port::hasCurrentOriginal) == true && !busy && state.phase in setOf(RecipeCameraPhase.SAVED,
                        RecipeCameraPhase.RENDER_FAILED,RecipeCameraPhase.SAVE_FAILED,RecipeCameraPhase.SAVE_UNKNOWN)) {
                    TextButton(onClick = { showOriginal = true; showResult = true }) { Text("查看本次原片") }
                }
                if (state.canSaveOriginal) TextButton(onClick = ::saveOriginal) {
                    Text("保存原色（去定位元数据）")
                }
            }
            CameraShutterRowV2(backdrop = glass,aiMotion = aiMotion,latestPhotoUri = savedUri,
                capturing = busy,front = false,canFlip = false,longPressBurstEnabled = false,
                shutterEnabled = state.canShutter && configured && !busy,
                galleryEnabled = savedUri != null && !busy,
                galleryLabel = if (state.currentPrimaryReceipt != null) "本次成片" else "本次原色",
                onOpenGallery = {
                    if (savedUri != null) {
                        showOriginal = state.currentPrimaryReceipt == null
                        showResult = true
                    }
                },
                onShutter = ::manualShutter,onFlip = {})
        }
    }
    if (showResult && usable && captureTicket?.let(controller::captureCurrent) == true) Dialog(onDismissRequest = { showResult = false; resultBitmap = null }) {
        Surface(shape = RoundedCornerShape(20.dp),color = AppColor.backgroundElevated) {
            Column(Modifier.fillMaxWidth().padding(14.dp),horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (showOriginal) "本次原色预览" else "本次成片预览",color = AppColor.textPrimary,fontWeight = FontWeight.SemiBold)
                val bitmap = resultBitmap
                if (bitmap != null) Image(bitmap.asImageBitmap(),"本次照片",Modifier.fillMaxWidth().heightIn(max = 440.dp),
                    contentScale = ContentScale.Fit)
                else Text("本次照片预览未就绪或已失效",color = AppColor.textSecondary)
                Row(horizontalArrangement = Arrangement.Center) {
                    TextButton(onClick = { showOriginal = true }) { Text("原色") }
                    if (state.currentPrimaryReceipt != null) TextButton(onClick = { showOriginal = false }) { Text("成片") }
                    TextButton(onClick = { showResult = false; resultBitmap = null }) { Text("关闭") }
                }
            }
        }
    }
}

private fun recipeCameraStatus(state: RecipeCameraView): String = when (state.phase) {
    RecipeCameraPhase.IDLE, RecipeCameraPhase.BINDING -> "正在准备真实相机"
    RecipeCameraPhase.BOUND, RecipeCameraPhase.APPLYING -> "正在设置并核验设备参数"
    RecipeCameraPhase.ADJUSTMENT_REQUIRED -> "等待确认实际设备曝光档位"
    RecipeCameraPhase.PARTIAL -> "设备参数尚未完整核验，快门暂不可用"
    RecipeCameraPhase.UNSUPPORTED -> when (state.issue) {
        RecipeCameraIssue.CAMERA_PERMISSION -> "未取得相机权限，请返回"
        RecipeCameraIssue.STORAGE_UNSUPPORTED -> "系统版本不支持本次安全相册保存"
        RecipeCameraIssue.MEMORY_LIMIT -> "当前设备内存或像素范围不足"
        RecipeCameraIssue.INVALID_GEOMETRY -> "设备未能核实 4:3 取景与输出"
        RecipeCameraIssue.PREVIEW_UNAVAILABLE -> "本机滤镜预览尚不可用"
        else -> "该设备目前无法核实本次预设：" + (state.capabilityFailure?.name ?: "相机绑定失败")
    }
    RecipeCameraPhase.READY -> "参数已核验，点按快门"
    RecipeCameraPhase.CAPTURING -> "正在拍摄本次照片"
    RecipeCameraPhase.PROCESSING, RecipeCameraPhase.PROCESSED -> "正在本机处理照片"
    RecipeCameraPhase.SAVING -> "正在本机保存并读回"
    RecipeCameraPhase.SAVED -> "本次成片已保存并核验，可主动拍下一张"
    RecipeCameraPhase.CAPTURE_FAILED -> "本次拍摄未确认，请勿重复当前请求"
    RecipeCameraPhase.RENDER_FAILED -> "滤镜成片未完成；可查看原片或另存可用原色"
    RecipeCameraPhase.SAVE_FAILED -> "本次成片未保存；可查看本次原片"
    RecipeCameraPhase.SAVE_UNKNOWN -> "本次保存结果未确认，不会自动重试"
    RecipeCameraPhase.CLOSED -> if (state.issue == RecipeCameraIssue.SAVE_UNKNOWN)
        "本次保存结果未确认，不会自动重试；相机预设已失效" else "本次拍摄预设已失效，请返回重新选择"
}
