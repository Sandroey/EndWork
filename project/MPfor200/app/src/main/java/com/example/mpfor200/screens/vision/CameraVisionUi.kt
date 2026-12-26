package com.example.mpfor200.screens.vision

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mpfor200.camera.config.AspectRatioSpec
import com.example.mpfor200.camera.config.CameraUnifiedMode
import com.example.mpfor200.ui.theme.AppColor
import kotlinx.coroutines.CancellationException

private val ReaderYellow = Color(0xFFFFD447)

internal fun liveTools(mode: CameraUnifiedMode, front: Boolean, enabled: Set<VisionTool>) =
    enabled.filter { tool ->
        when (tool) {
            VisionTool.Barcode, VisionTool.Text -> mode == CameraUnifiedMode.PHOTO
            VisionTool.Face, VisionTool.Mesh ->
                (mode == CameraUnifiedMode.PHOTO || mode == CameraUnifiedMode.PORTRAIT) &&
                    (tool != VisionTool.Mesh || front)
            VisionTool.Labels -> false
        }
    }

/** 每个工具独立收发结果。切镜头、切画幅、打开详情或退出页面时，丢弃旧结果并关闭模型。 */
@Composable
internal fun BoxScope.CameraVisionOverlay(
    feed: VisionFeed,
    mode: CameraUnifiedMode,
    visible: Boolean,
    aspect: AspectRatioSpec,
    cameraSession: Int,
    bottomInset: Dp,
    showStatus: Boolean,
    front: Boolean,
    enabled: Set<VisionTool>
) {
    var detail by remember(mode, cameraSession) { mutableStateOf<VisionResult?>(null) }
    detail?.let {
        VisionDetail(it) { detail = null }
        return
    }
    if (!visible) return
    val tools = remember(mode, front, enabled) { liveTools(mode, front, enabled) }
    if (tools.isEmpty()) return
    val hits = remember(feed, mode, front, cameraSession, aspect, tools) {
        mutableStateMapOf<VisionTool, VisionResult>()
    }
    for (tool in tools) key(tool) {
        LaunchedEffect(feed, mode, front, cameraSession, aspect, tools) {
            while (true) {
                try {
                    feed.analyze(tool, aspect, front) { hit ->
                        if (hit == null) hits.remove(tool) else hits[tool] = hit
                    }
                    break
                } catch (e: CancellationException) {
                    throw e
                } catch (_: LinkageError) {
                    hits.remove(tool)
                    break
                } catch (_: Exception) {
                    hits.remove(tool)
                    kotlinx.coroutines.delay(2500L)
                }
            }
        }
    }
    val mesh = hits[VisionTool.Mesh]
    if (mesh != null) VisionMarks(mesh, aspect, mesh = true)
    else hits[VisionTool.Face]?.let { VisionMarks(it, aspect, mesh = false, landmarks = false) }

    val code = hits[VisionTool.Barcode]
    val item = code ?: hits[VisionTool.Text] ?: return
    if (!showStatus) return
    if (code != null) VisionMarks(code, aspect, mesh = false, tint = ReaderYellow)
    val summary = when {
        code != null && item.text.startsWith("WIFI:", ignoreCase = true) -> "Wi-Fi 二维码，点按查看"
        else -> item.text.take(120).replace('\n', ' ').trim()
    }
    Row(Modifier.align(Alignment.BottomCenter).padding(horizontal = 18.dp).padding(bottom = bottomInset + 8.dp)
        .widthIn(max = 320.dp).clip(RoundedCornerShape(16.dp)).background(ReaderYellow)
        .clickable { detail = item }.testTag("visionResult")
        .heightIn(min = 44.dp).padding(horizontal = 13.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        Icon(if (code != null) Icons.Rounded.QrCodeScanner else Icons.Rounded.TextFields,
            if (code != null) "条码扫描" else "文字识别", tint = Color.Black, modifier = Modifier.size(19.dp))
        Text(summary, color = Color.Black, fontSize = 14.sp, fontWeight = FontWeight.Medium,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "查看识别结果",
            tint = Color.Black, modifier = Modifier.size(19.dp))
    }
}

@Composable
internal fun BoxScope.VisionMarks(hit: VisionResult, aspect: AspectRatioSpec, mesh: Boolean,
                                   landmarks: Boolean = true, tint: Color? = null) {
    val color = tint ?: lerp(AppColor.accent, Color.White, .57f)
    Canvas(Modifier.matchParentSize().testTag("visionMarks")) {
        val area = visionArea(size.width.toInt().coerceAtLeast(1), size.height.toInt().coerceAtLeast(1), aspect)
        val width = area.width * size.width
        val height = area.height * size.height
        fun map(p: Offset) = Offset(p.x * width, p.y * height)
        translate(area.left * size.width, area.top * size.height) {
            clipRect(0f, 0f, width, height) {
                for (rect in hit.boxes) {
                    val d = minOf(14.dp.toPx(), rect.width * width / 3, rect.height * height / 3)
                    if (d <= 0f) continue
                    for (sx in listOf(1, -1)) for (sy in listOf(1, -1)) {
                        val corner = Offset((if (sx == 1) rect.left else rect.right) * width,
                            (if (sy == 1) rect.top else rect.bottom) * height)
                        for (delta in listOf(Offset(sx * d, 0f), Offset(0f, sy * d))) {
                            drawLine(Color.Black.copy(alpha = .42f), corner, corner + delta, 3.dp.toPx(), cap = StrokeCap.Round)
                            drawLine(color, corner, corner + delta, 1.6.dp.toPx(), cap = StrokeCap.Round)
                        }
                    }
                }
                if (hit.edges.isNotEmpty()) drawPoints(hit.edges.map(::map), PointMode.Lines, color.copy(.56f), .5.dp.toPx())
                if (landmarks && hit.points.isNotEmpty()) drawPoints(hit.points.map(::map), PointMode.Points,
                    Color.White.copy(.9f), (if (mesh) 1.2.dp else 3.dp).toPx(), StrokeCap.Round)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VisionSheet(title: String, subtitle: String, onDismiss: () -> Unit, canDismiss: Boolean = true,
                         content: @Composable ColumnScope.() -> Unit) {
    val dismissible by rememberUpdatedState(canDismiss)
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true,
        confirmValueChange = { it != SheetValue.Hidden || dismissible })
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState,
        containerColor = AppColor.background, contentColor = AppColor.textPrimary) {
        Column(Modifier.fillMaxWidth().testTag("visionSheet").verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontSize = 21.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                IconButton(onClick = onDismiss, enabled = canDismiss) {
                    Icon(Icons.Rounded.Close, "关闭面板", tint = AppColor.textSecondary)
                }
            }
            Text(subtitle, color = AppColor.textSecondary, fontSize = 13.sp, lineHeight = 20.sp)
            Spacer(Modifier.height(18.dp))
            content()
        }
    }
}

@Composable
internal fun VisionDetail(hit: VisionResult, onDismiss: () -> Unit) {
    val context = LocalContext.current
    VisionSheet(hit.title, "已暂停识别，关闭后继续取景。", onDismiss) {
        SelectionContainer {
            Text(hit.text, color = AppColor.textPrimary, fontSize = 16.sp, lineHeight = 25.sp,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                    .background(AppColor.backgroundElevated).padding(16.dp))
        }
        Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = {
                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(hit.title, hit.text))
                if (android.os.Build.VERSION.SDK_INT < 33) Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
            }, modifier = Modifier.weight(1f)) {
                Icon(Icons.Rounded.ContentCopy, null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(7.dp))
                Text("复制全部")
            }
            hit.url?.let { url ->
                OutlinedButton(onClick = {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE))
                    }.onFailure { Toast.makeText(context, "没有可用的浏览器", Toast.LENGTH_SHORT).show() }
                }, modifier = Modifier.weight(1f)) { Text("打开网页") }
            }
        }
    }
}
