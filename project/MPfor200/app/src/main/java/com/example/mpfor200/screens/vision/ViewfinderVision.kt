package com.example.mpfor200.screens.vision

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.SystemClock
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect as FrameRect
import com.example.mpfor200.camera.config.AspectRatioSpec
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.facemesh.FaceMeshDetection
import com.google.mlkit.vision.facemesh.FaceMeshDetectorOptions
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.roundToInt

internal enum class VisionTool(val maxEdge: Int, val intervalMs: Long) {
    Barcode(1136, 400),
    Text(1280, 860),
    Labels(640, 670),
    Face(640, 140),
    Mesh(640, 155);

    val portrait get() = this == Face || this == Mesh
}

internal data class VisionResult(
    val title: String,
    val text: String = "",
    val boxes: List<FrameRect> = emptyList(),
    val points: List<Offset> = emptyList(),
    val edges: List<Offset> = emptyList(),
    val url: String? = null,
    val labels: Map<String, Int> = emptyMap()
)

/** 归一化的画幅位置与取样范围。PreviewView 已应用镜头方向和硬件变焦，只补上 Compose 居中缩放。 */
internal fun visionArea(width: Int, height: Int, aspect: AspectRatioSpec): FrameRect {
    if (aspect == AspectRatioSpec.RATIO_4_3 || aspect == AspectRatioSpec.FULL) return FrameRect(0f, 0f, 1f, 1f)
    val ratio = aspect.previewAspect() * height / width
    val w = minOf(1f, ratio)
    val h = minOf(1f, 1f / ratio)
    return FrameRect((1f - w) / 2f, (1f - h) / 2f, (1f + w) / 2f, (1f + h) / 2f)
}

internal fun sampleVisionFrame(source: Bitmap, zoom: Float, aspect: AspectRatioSpec, edge: Int, unmirror: Boolean = false): Bitmap {
    val frame = visionArea(source.width, source.height, aspect)
    val w = source.width * frame.width / zoom.coerceAtLeast(1f)
    val h = source.height * frame.height / zoom.coerceAtLeast(1f)
    val scale = minOf(1f, edge / maxOf(w, h))
    val output = Bitmap.createBitmap((w * scale).roundToInt().coerceAtLeast(1),
        (h * scale).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    val x = (source.width - w) / 2f
    val y = (source.height - h) / 2f
    Canvas(output).apply {
        if (unmirror) {
            translate(output.width.toFloat(), 0f)
            scale(-1f, 1f)
        }
        scale(output.width / w, output.height / h)
        drawBitmap(source, -x, -y, Paint(Paint.FILTER_BITMAP_FLAG))
    }
    return output
}

/**
 * 复用拍照的防抖预览帧和人像的分割预览帧。只在检测器空闲时请求一帧。
 * 不保存相机持有的 Bitmap，不重绑 CameraX，也不在采集线程上等待 ML Kit。
 */
internal class VisionFeed {
    private class Request(val tool: VisionTool, val aspect: AspectRatioSpec, val unmirror: Boolean) {
        val frames = Channel<Bitmap>(1, onUndeliveredElement = { it.recycle() })
    }

    // 面部追踪独占一条队列，条码和文字轮流取帧。慢工具不会阻塞另一条队列或积压过期画面。
    private val faces = ConcurrentLinkedQueue<Request>()
    private val readers = ConcurrentLinkedQueue<Request>()

    fun offer(source: Bitmap, zoom: Float) {
        faces.poll()?.let { sample(it, source, zoom) }
        readers.poll()?.let { sample(it, source, zoom) }
    }

    private fun sample(request: Request, source: Bitmap, zoom: Float) {
        val image = try {
            sampleVisionFrame(source, zoom, request.aspect, request.tool.maxEdge, request.unmirror)
        } catch (e: RuntimeException) {
            // 单次取帧失败只通知识别层，避免中断原有的防抖或人像预览。
            request.frames.close(e)
            return
        }
        if (!request.frames.trySend(image).isSuccess) image.recycle()
    }

    suspend fun analyze(tool: VisionTool, aspect: AspectRatioSpec, front: Boolean, show: (VisionResult?) -> Unit) =
        withContext(Dispatchers.IO) {
            val queue = if (tool.portrait) faces else readers
            // 前置取景已镜像。文字、条码按原方向识别，再把框映射回预览坐标。
            val request = Request(tool, aspect, front && !tool.portrait)
            try {
                VisionDetector(tool).use { detector ->
                    var lastHit = 0L
                    while (currentCoroutineContext().isActive) {
                        queue.offer(request)
                        val frame = withTimeoutOrNull(3000L) { request.frames.receive() }
                            ?: throw IllegalStateException("无可用预览帧")
                        val start = SystemClock.elapsedRealtime()
                        val hit = try {
                            if (minOf(frame.width, frame.height) >= 32) detector.process(frame) else null
                        } finally {
                            frame.recycle()
                        }
                        val result = if (hit != null && request.unmirror) hit.copy(boxes = hit.boxes.map {
                            FrameRect(1f - it.right, it.top, 1f - it.left, it.bottom)
                        }) else hit
                        val now = SystemClock.elapsedRealtime()
                        if (result != null) lastHit = now
                        if (result != null || tool.portrait || now - lastHit >= tool.intervalMs + 300) {
                            withContext(Dispatchers.Main.immediate) { show(result) }
                        }
                        delay((tool.intervalMs - (now - start)).coerceAtLeast(1))
                    }
                }
            } finally {
                queue.remove(request)
                request.frames.cancel()
            }
        }
}

/** 单工具单实例，执行完推理后才允许回收图像。 */
internal class VisionDetector(private val tool: VisionTool) : AutoCloseable {
    private val codes = if (tool == VisionTool.Barcode) BarcodeScanning.getClient() else null
    private val ocr = if (tool == VisionTool.Text)
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build()) else null
    private val labels = if (tool == VisionTool.Labels) ImageLabeling.getClient(
        ImageLabelerOptions.Builder().setConfidenceThreshold(.55f).build()
    ) else null
    private val faces = if (tool == VisionTool.Face) FaceDetection.getClient(
        FaceDetectorOptions.Builder().setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL).build()
    ) else null
    private val mesh = if (tool == VisionTool.Mesh)
        FaceMeshDetection.getClient(FaceMeshDetectorOptions.Builder()
            .setUseCase(FaceMeshDetectorOptions.FACE_MESH).build()) else null

    fun process(bitmap: Bitmap): VisionResult? {
        val input = InputImage.fromBitmap(bitmap, 0)
        val w = bitmap.width.toFloat()
        val h = bitmap.height.toFloat()
        fun box(r: Rect) = FrameRect(r.left / w, r.top / h, r.right / w, r.bottom / h)
        return when (tool) {
            VisionTool.Barcode -> {
                val hits = Tasks.await(checkNotNull(codes).process(input))
                    .filter { !it.rawValue.isNullOrBlank() }.distinctBy { it.rawValue }
                    .sortedByDescending { it.boundingBox?.let { b -> b.width() * b.height() } ?: 0 }
                val first = hits.firstOrNull() ?: return null
                val value = hits.joinToString("\n\n") { it.rawValue.orEmpty() }
                val name = when (first.format) {
                    Barcode.FORMAT_QR_CODE -> "二维码"
                    Barcode.FORMAT_EAN_13 -> "EAN-13"
                    Barcode.FORMAT_EAN_8 -> "EAN-8"
                    Barcode.FORMAT_CODE_128 -> "Code 128"
                    Barcode.FORMAT_DATA_MATRIX -> "Data Matrix"
                    Barcode.FORMAT_PDF417 -> "PDF417"
                    Barcode.FORMAT_AZTEC -> "Aztec"
                    else -> "条形码"
                }
                VisionResult(if (hits.size > 1) "识别到 ${hits.size} 个码" else name, value,
                    hits.mapNotNull { it.boundingBox?.let(::box) },
                    url = if (hits.size == 1) webAddress(value) else null)
            }
            VisionTool.Text -> {
                val result = Tasks.await(checkNotNull(ocr).process(input))
                if (result.text.isBlank()) return null
                VisionResult("文字 · ${result.text.length} 字符", result.text,
                    result.textBlocks.mapNotNull { it.boundingBox?.let(::box) })
            }
            VisionTool.Labels -> {
                val hits = Tasks.await(checkNotNull(labels).process(input)).sortedByDescending { it.confidence }.take(6)
                if (hits.isEmpty()) return null
                val items = hits.associate { labelName(it.text) to (it.confidence * 100).roundToInt() }
                VisionResult("画面标签", items.entries.joinToString("\n") { "${it.key}  ${it.value}%" }, labels = items)
            }
            VisionTool.Face -> {
                val hits = Tasks.await(checkNotNull(faces).process(input))
                if (hits.isEmpty()) return null
                VisionResult("检测到 ${hits.size} 张人脸", boxes = hits.map { box(it.boundingBox) },
                    points = hits.flatMap { face -> face.allLandmarks.map { Offset(it.position.x / w, it.position.y / h) } })
            }
            VisionTool.Mesh -> {
                val hits = Tasks.await(checkNotNull(mesh).process(input))
                if (hits.isEmpty()) return null
                val points = ArrayList<Offset>()
                val edges = ArrayList<Offset>()
                for (face in hits) {
                    val nodes = face.allPoints.associate { it.index to Offset(it.position.x / w, it.position.y / h) }
                    points.addAll(nodes.values)
                    val seen = HashSet<Int>()
                    for (tri in face.allTriangles) {
                        val corners = tri.allPoints
                        for (i in 0..2) {
                            val a = corners[i].index
                            val b = corners[(i + 1) % 3].index
                            if (seen.add(minOf(a, b) * 1024 + maxOf(a, b))) {
                                edges.add(nodes.getValue(a))
                                edges.add(nodes.getValue(b))
                            }
                        }
                    }
                }
                if (points.isEmpty()) return null
                VisionResult("${hits.size} 张人脸 · ${points.size} 个网格点", points = points, edges = edges)
            }
        }
    }

    override fun close() {
        codes?.close()
        ocr?.close()
        labels?.close()
        faces?.close()
        mesh?.close()
    }
}

internal fun webAddress(value: String): String? {
    val uri = runCatching { java.net.URI(value) }.getOrNull() ?: return null
    return value.takeIf { uri.scheme?.lowercase() in setOf("https", "http") && !uri.host.isNullOrBlank() && uri.userInfo == null }
}
