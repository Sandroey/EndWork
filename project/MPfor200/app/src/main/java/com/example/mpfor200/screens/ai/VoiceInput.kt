package com.example.mpfor200.screens.ai

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.mpfor200.ui.effects.VoiceGlow
import com.example.mpfor200.ui.theme.AppColor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

internal enum class VoiceStage { Idle, Starting, Listening, Finishing }

internal class VoiceInput(
    private val context: Context,
    private val scope: CoroutineScope,
    private val dictation: MandarinDictation,
    private val source: () -> VoiceSource = { MicrophoneSource(context) },
    private val onText: (String) -> Unit
) {
    var stage by mutableStateOf(VoiceStage.Idle)
        private set
    val active get() = stage != VoiceStage.Idle
    val waiting get() = stage == VoiceStage.Finishing
    var partial by mutableStateOf("")
        private set
    var level by mutableFloatStateOf(0f)
        private set
    var request: () -> Unit = {}
    private var job: Job? = null
    private var stopRequested = AtomicBoolean(false)

    private fun reset() {
        job = null
        stage = VoiceStage.Idle
        level = 0f
        partial = ""
    }

    fun cancel() {
        job?.cancel()
        reset()
    }

    fun fail(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    fun finish() {
        if (stage != VoiceStage.Listening) return
        stopRequested.set(true)
        stage = VoiceStage.Finishing
    }

    fun listen() {
        if (active) return
        val stop = AtomicBoolean(false)
        stopRequested = stop
        stage = VoiceStage.Starting
        job = scope.launch {
            try {
                val text = withContext(Dispatchers.IO) {
                    dictation.dictate(source, stop::get,
                        onVolume = { volume ->
                            withContext(Dispatchers.Main.immediate) {
                                if (!stop.get()) stage = VoiceStage.Listening
                                level = volume
                            }
                        },
                        onPartial = { words -> withContext(Dispatchers.Main.immediate) { partial = words } },
                        onFinishing = {
                            withContext(Dispatchers.Main.immediate) { stage = VoiceStage.Finishing }
                        }
                    )
                }
                if (text.isBlank()) fail("没有听清，请靠近麦克风说普通话") else onText(text)
            } catch (e: CancellationException) {
                throw e
            } catch (_: SecurityException) {
                fail("需要麦克风权限才能使用语音输入")
            } catch (_: MicrophoneFailure) {
                fail("麦克风启动失败，请检查是否被占用或关闭")
            } catch (e: LinkageError) {
                Log.e("VoiceInput", "语音运行库加载失败", e)
                fail("本机无法加载离线语音引擎")
            } catch (e: Exception) {
                Log.e("VoiceInput", "离线识别异常：${e.javaClass.simpleName}")
                fail("离线语音识别异常，请重试")
            } finally {
                if (stopRequested === stop) reset()
            }
        }
    }
}

@Composable
internal fun rememberVoiceInput(
    mode: AiMode,
    enabled: Boolean,
    onStart: () -> Unit,
    onText: (String) -> Unit
): VoiceInput {
    val ctx = LocalContext.current
    val focus = LocalFocusManager.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val latest by rememberUpdatedState(onText)
    val dictation = remember(ctx) { MandarinDictation(ctx.assets) }
    LaunchedEffect(dictation) {
        try {
            awaitCancellation()
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { dictation.release() }
        }
    }
    val voice = remember(ctx, mode) { VoiceInput(ctx, scope, dictation) { latest(it) } }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (!allowed) voice.fail("麦克风未授权，仍可使用键盘输入")
        else if (enabled) voice.listen()
    }
    SideEffect {
        voice.request = {
            focus.clearFocus()
            onStart()
            if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) voice.listen()
            else launcher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    DisposableEffect(lifecycle, voice) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) voice.cancel()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); voice.cancel() }
    }
    LaunchedEffect(enabled, voice) { if (!enabled) voice.cancel() }
    BackHandler(voice.active) { voice.cancel() }
    return voice
}

@Composable
internal fun VoiceStartButton(voice: VoiceInput) {
    IconButton(onClick = { voice.request() }) {
        Icon(Icons.Rounded.Mic, contentDescription = "语音输入", tint = AppColor.textPrimary)
    }
}

@Composable
internal fun VoiceCaptureBar(voice: VoiceInput) {
    Box(Modifier.fillMaxWidth().height(64.dp)) {
        VoiceGlow(voice.level, voice.waiting, Modifier.matchParentSize())
        Row(Modifier.fillMaxSize().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = voice::cancel) {
                Icon(Icons.Rounded.Close, "取消语音", tint = AppColor.textPrimary)
            }
            val prompt = when (voice.stage) {
                VoiceStage.Starting -> "正在启动离线识别…"
                VoiceStage.Finishing -> "正在转成文字…"
                else -> "正在听，请说普通话…"
            }
            Text(voice.partial.ifBlank { prompt },
                modifier = Modifier.weight(1f), color = AppColor.textPrimary, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            IconButton(onClick = voice::finish, enabled = voice.stage == VoiceStage.Listening) {
                Icon(Icons.Rounded.Stop, "结束并识别", tint = AppColor.accent)
            }
        }
    }
}
