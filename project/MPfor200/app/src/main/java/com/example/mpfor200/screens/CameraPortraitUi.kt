package com.example.mpfor200.screens

import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mpfor200.camera.fx.PortraitLivePreview
import com.example.mpfor200.camera.pipeline.PortraitAperture
import com.example.mpfor200.camera.pipeline.PortraitFocalLength
import com.example.mpfor200.camera.pipeline.PortraitMatte
import com.example.mpfor200.camera.pipeline.PortraitPlane
import com.example.mpfor200.camera.pipeline.PortraitPoint
import com.example.mpfor200.camera.pipeline.PortraitSegmenter
import com.example.mpfor200.camera.pipeline.scalePortraitBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

private const val PORTRAIT_MASK_HOLD_MS = 550L

/** 取景小图只用于推理蒙版。取景的颜色由相机纹理逐帧提供。 */
@Composable
internal fun PortraitPreview(
    preview: PreviewView?,
    session: Int,
    cropZoom: Float,
    aperture: PortraitAperture,
    focus: PortraitPoint?,
    focusRevision: Int,
    onAutoFocus: (PortraitPoint) -> Unit,
    visionFeed: com.example.mpfor200.screens.vision.VisionFeed? = null
) {
    val latestFocus by rememberUpdatedState(focus)
    val autofocus by rememberUpdatedState(onAutoFocus)
    val live = remember(preview) {
        if (Build.VERSION.SDK_INT >= 33 && preview != null) {
            runCatching { PortraitLivePreview(preview) }.onFailure { Log.w("Portrait", "预览虚化不可用", it) }.getOrNull()
        } else null
    }
    var frame by remember(preview, session, cropZoom) { mutableStateOf<PortraitPreviewFrame?>(null) }
    var maskFresh by remember(preview, session, cropZoom) { mutableStateOf(false) }
    var manualPlane by remember(preview, session, cropZoom, focus, focusRevision) { mutableStateOf<PortraitPlane?>(null) }
    val plane = manualPlane ?: PortraitPlane.PERSON
    val visibility by animateFloatAsState(if (maskFresh) 1f else 0f, tween(220), label = "portraitPreviewBlur")
    DisposableEffect(live) {
        onDispose { if (Build.VERSION.SDK_INT >= 33) live?.clear() }
    }
    LaunchedEffect(live, frame, aperture, plane, cropZoom, visibility) {
        if (Build.VERSION.SDK_INT >= 33) live?.show(frame?.mask, aperture, plane, cropZoom, visibility)
    }
    LaunchedEffect(frame) {
        val sample = frame ?: return@LaunchedEffect
        val keepFor = (PORTRAIT_MASK_HOLD_MS - (SystemClock.elapsedRealtime() - sample.takenAt)).coerceAtLeast(0L)
        maskFresh = keepFor > 0
        delay(keepFor)
        maskFresh = false
    }
    LaunchedEffect(frame, focus, focusRevision) {
        val sample = frame ?: return@LaunchedEffect
        if (focus != null && manualPlane == null && SystemClock.elapsedRealtime() - sample.takenAt < PORTRAIT_MASK_HOLD_MS) {
            // 按下时选定焦平面，之后的分割边缘变化不会反复颠倒前后景。
            manualPlane = sample.matte.focus(focus)
        }
    }
    LaunchedEffect(preview, session, cropZoom) {
        val source = preview ?: return@LaunchedEffect
        try {
            PortraitSegmenter(stream = true).use { model ->
                var previousAuto: PortraitPoint? = null
                var lastAutoAt = 0L
                while (isActive) {
                    val takenAt = SystemClock.elapsedRealtime()
                    val snapshot = if (source.previewStreamState.value == PreviewView.StreamState.STREAMING) source.bitmap else null
                    if (snapshot == null) {
                        delay(100)
                        continue
                    }
                    val processed = try {
                        withContext(Dispatchers.Default) {
                            visionFeed?.offer(snapshot, cropZoom)
                            val cropped = cropBitmap(snapshot, cropZoom)
                            val small = scalePortraitBitmap(cropped, 384)
                            try {
                                val matte = model.detect(small)
                                PortraitPreviewFrame(matte, if (live != null && matte.usable) matte.alphaMask(small) else null,
                                    matte.autoFocusPoint(), takenAt)
                            } finally {
                                if (small !== cropped) small.recycle()
                                if (cropped !== snapshot) cropped.recycle()
                            }
                        }
                    } finally {
                        snapshot.recycle()
                    }
                    val now = SystemClock.elapsedRealtime()
                    // 单次空结果或推理波动期间沿用轮廓。过期时只淡出虚化，实时相机颜色始终继续更新。
                    val timely = now - takenAt < PORTRAIT_MASK_HOLD_MS
                    if (timely && processed.matte.usable) frame = processed
                    val point = processed.autoFocus.takeIf { timely }
                    val previous = previousAuto
                    if (latestFocus != null || point == null) previousAuto = null
                    else if (now - lastAutoAt >= 800L && (previous == null ||
                            kotlin.math.abs(previous.x - point.x) + kotlin.math.abs(previous.y - point.y) > .17f)) {
                        autofocus(point)
                        previousAuto = point
                        lastAutoAt = now
                    }
                    delay(55L)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Portrait", "预览分割不可用，继续显示相机画面", e)
        }
    }
    Box(Modifier.fillMaxSize().semantics {
        stateDescription = if (plane == PortraitPlane.BACKGROUND) "背景焦平面" else "人物优先"
    }.testTag("portraitPreview"))
}

private data class PortraitPreviewFrame(
    val matte: PortraitMatte,
    val mask: Bitmap?,
    val autoFocus: PortraitPoint?,
    val takenAt: Long
)

@Composable
internal fun PortraitFocalControl(selectedFocal: PortraitFocalLength, onSelect: (PortraitFocalLength) -> Unit,
    modifier: Modifier = Modifier) {
    Row(modifier.widthIn(max = 280.dp).fillMaxWidth().padding(horizontal = 6.dp)
        .testTag("portraitFocal").clip(CircleShape).background(Color.Black.copy(alpha = .72f))
        .padding(3.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        PortraitFocalLength.entries.forEach { focal ->
            val active = focal == selectedFocal
            val foreground = if (active) Color.Black else Color.White
            Column(Modifier.weight(1f).heightIn(min = 44.dp).clip(CircleShape)
                .background(if (active) Color(0xFFFFD77C) else Color.Transparent)
                .selectable(selected = active, role = Role.Tab) { onSelect(focal) },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text(focal.label, color = foreground, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Text("${focal.equivalentMm} mm", color = foreground.copy(alpha = .8f), fontSize = 10.sp)
            }
        }
    }
}

@Composable
internal fun PortraitApertureControl(aperture: PortraitAperture, onChange: (Float) -> Unit,
    onChangeFinished: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.widthIn(max = 280.dp).fillMaxWidth().padding(horizontal = 6.dp).testTag("portraitAperture")
        .clip(CircleShape).background(Color.Black.copy(alpha = .72f))
        .padding(start = 12.dp, end = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        val label = aperture.label
        Text(label, Modifier.widthIn(min = 42.dp), color = Color(0xFFFFD77C),
            fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Slider(value = aperture.strength, onValueChange = onChange, onValueChangeFinished = onChangeFinished,
            modifier = Modifier.weight(1f).semantics {
                contentDescription = "模拟光圈"
                stateDescription = label
            }.testTag("portraitApertureSlider"),
            colors = SliderDefaults.colors(thumbColor = Color(0xFFFFD77C), activeTrackColor = Color(0xFFFFD77C),
                inactiveTrackColor = Color.White.copy(alpha = .26f)))
    }
}
