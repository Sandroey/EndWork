package com.example.mpfor200.screens.ai

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.mpfor200.SettingsContent
import com.example.mpfor200.screens.CameraAiMotion
import com.example.mpfor200.screens.LocalFeed
import com.example.mpfor200.screens.cameraAiEffect
import com.example.mpfor200.ui.theme.AppColor
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

internal class GuidedVisit(val command: AppShortcut, val automatic: Boolean) {
    var stopped by mutableStateOf(false)
    var status by mutableStateOf("正在打开${command.path}")
    var success by mutableStateOf<Boolean?>(null)
    var markersAvailable by mutableStateOf<Boolean?>(null)
    fun finish(ok: Boolean) {
        if (stopped) return
        success = ok
        status = if (ok) "已完成 · ${command.title}" else "未能确认操作结果"
    }
}

internal class GuideSession {
    var pending by mutableStateOf<AppShortcut?>(null)
        private set
    var visit by mutableStateOf<GuidedVisit?>(null)
        private set
    var seconds by mutableIntStateOf(5)
    var completed by mutableStateOf<String?>(null)
    var generation by mutableIntStateOf(0)
        private set

    fun offer(command: AppShortcut) {
        stop()
        seconds = 5
        pending = command
    }
    fun open(command: AppShortcut, automatic: Boolean) {
        stop()
        visit = GuidedVisit(command, automatic)
    }
    fun stop() {
        generation++
        completed = null
        pending = null
        visit?.stopped = true
        visit = null
    }
}

@Composable
internal fun GuideOffer(guide: GuideSession) {
    val command = guide.pending ?: return
    val shape = RoundedCornerShape(21.dp)
    val colors = AppColor
    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(shape)
        .background(colors.backgroundElevated).border(1.dp, colors.stroke, shape).padding(6.dp)
        .testTag("guideOffer"), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clip(shape).clickable { guide.open(command, false) }
            .padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(command.title, color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text("前往${command.path}", fontSize = 11.sp, color = colors.textSecondary)
            }
            Icon(Icons.Rounded.ArrowForward, "手动跳转", tint = colors.accent, modifier = Modifier.size(18.dp))
        }
        Column(Modifier.clip(RoundedCornerShape(15.dp)).background(colors.accentSoft)
            .clickable { guide.open(command, true) }.padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text("自动操作？", color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text("${guide.seconds} 秒后开始", color = colors.textSecondary, fontSize = 11.sp)
        }
        IconButton(onClick = guide::stop) {
            Icon(Icons.Rounded.Close, "取消自动操作", tint = colors.textSecondary, modifier = Modifier.size(19.dp))
        }
    }
}

/** 倒计时绑定当前前台会话。只保留可手动点击的历史卡片，不保存计时或执行状态。 */
@Composable
internal fun GuideHost(guide: GuideSession, onResult: (String) -> Unit) {
    GuideExecution(guide, onResult)
    val visit = guide.visit
    val motion = remember { CameraAiMotion(false) }
    val rim = cameraAiEffect(motion, visit?.automatic == true)
    Box(Modifier.fillMaxSize().then(rim)) {
        AnimatedContent(
            modifier = Modifier.fillMaxSize(),
            targetState = visit,
            transitionSpec = {
                (fadeIn(tween(250)) + slideInHorizontally(tween(330)) { if (targetState == null) 0 else it / 3 })
                    .togetherWith(fadeOut(tween(275)) + slideOutHorizontally(tween(290)) { it / 4 })
            }, label = "应用内跳转"
        ) { step ->
            if (step != null) key(step) {
                VisitDestination(step, onBack = { if (guide.visit === step) guide.stop() })
            }
        }
    }
}

@Composable
internal fun GuideExecution(guide: GuideSession, onResult: (String) -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val focus = LocalFocusManager.current
    val result by rememberUpdatedState(onResult)
    val pending = guide.pending
    val visit = guide.visit
    DisposableEffect(lifecycle, guide) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) guide.stop()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); guide.stop() }
    }
    BackHandler(pending != null || visit != null) { guide.stop() }
    LaunchedEffect(guide.generation, pending) {
        if (pending == null) return@LaunchedEffect
        focus.clearFocus()
        val token = guide.generation
        for (second in 5 downTo 1) {
            guide.seconds = second
            delay(1000)
        }
        if (token == guide.generation && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            guide.open(pending, true)
        } else if (token == guide.generation) guide.stop()
    }
    LaunchedEffect(visit) {
        if (visit == null) return@LaunchedEffect
        focus.clearFocus()
        if (!visit.automatic) return@LaunchedEffect
        val ok = withTimeoutOrNull(10000) { snapshotFlow { visit.success }.first { it != null } } == true
        delay(1100)
        if (visit.stopped) return@LaunchedEffect
        guide.stop()
        guide.completed = when {
            !ok -> "未能确认${visit.command.title}，请手动查看。"
            visit.command == AppShortcut.Map && visit.markersAvailable == false -> "已完成 · 打开地图，作品点位暂不可用"
            else -> "已完成 · ${visit.command.title}"
        }
    }
    LaunchedEffect(guide.completed) {
        val message = guide.completed ?: return@LaunchedEffect
        delay(620)
        result(message)
        guide.completed = null
    }
}

@Composable
private fun VisitDestination(visit: GuidedVisit, onBack: () -> Unit) {
    val colors = AppColor
    val map = visit.command == AppShortcut.Map
    Box(Modifier.fillMaxSize().background(colors.background).testTag("guidedDestination")) {
        Box(Modifier.fillMaxSize().pointerInput(visit) {
            // 自动演示期间隔离下面的其他开关，退出按钮独立保留。
            if (visit.automatic) awaitPointerEventScope {
                while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
            }
        }) {
            if (map) {
                val backdrop = rememberLayerBackdrop()
                val context = LocalContext.current
                LocalFeed(backdrop = backdrop, autoLocate = !visit.automatic,
                    onMapReady = { if (visit.automatic) visit.finish(true) },
                    onMarkersAvailable = if (visit.automatic) { ready -> visit.markersAvailable = ready } else null,
                    onOpenCameraWithStyle = { index ->
                        if (!visit.automatic) {
                            context.startActivity(android.content.Intent(context,
                                com.example.mpfor200.screens.CameraActivity::class.java).putExtra("cameraStyleIndex", index))
                        }
                    })
            } else {
                SettingsContent(onBack = onBack, visit = visit)
            }
        }
        if (visit.automatic || map) {
            Row(Modifier.align(if (map) Alignment.TopCenter else Alignment.BottomCenter)
                .systemBarsPadding().padding(16.dp).clip(RoundedCornerShape(28.dp))
                .background(colors.backgroundElevated).padding(start = 18.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(if (visit.automatic) visit.status else "本地地图", color = colors.textPrimary,
                    fontSize = 14.sp, modifier = Modifier.weight(1f, fill = false))
                TextButton(onClick = onBack) {
                    Text(if (visit.automatic && visit.success == null) "停止" else "返回", color = colors.accent)
                }
            }
        }
    }
}
