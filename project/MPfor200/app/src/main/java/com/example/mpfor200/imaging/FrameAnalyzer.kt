package com.example.mpfor200.imaging

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.PointF
import android.media.FaceDetector
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.example.mpfor200.imaging.pose.PreviewPoseDetector

/** 换物理镜头或重拍创建新会话。仅人像手动调倍率时复用原场景。 */
internal class CompositionFrameAnalyzer(
    private val onState: (GuideState) -> Unit
) : ImageAnalysis.Analyzer {
    private class Scan(
        val guide: CompositionGuide, val digitalZoom: Float, val portrait: Boolean, val previewZoom: Float
    ) {
        var lastAt = 0L
        var failures = 0
    }

    // 仅在单线程分析器内复用，普通构图不执行人脸检测。
    private val poses = PreviewPoseDetector()
    private var detector: FaceDetector? = null
    private var detectorSize = 0 to 0
    private val faces = arrayOfNulls<FaceDetector.Face>(8)
    private var faceDetectionFailed = false

    private fun detectPeople(bitmap: Bitmap): PortraitTarget? {
        if (faceDetectionFailed) return null
        val w = bitmap.width and -2
        val h = bitmap.height
        if (w < 32 || h < 32) return null
        return try {
            if (detector == null || detectorSize != (w to h)) {
                detector = FaceDetector(w, h, faces.size)
                detectorSize = w to h
            }
            val rgb = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565)
            try {
                android.graphics.Canvas(rgb).drawBitmap(bitmap, 0f, 0f, null)
                val found = detector!!.findFaces(rgb, faces)
                val eyes = List(found) { index ->
                    val face = checkNotNull(faces[index])
                    val mid = PointF()
                    face.getMidPoint(mid)
                    EyePair(mid.x / w, mid.y / h, face.eyesDistance() / w, face.confidence())
                }
                PortraitTarget.estimate(eyes, w.toFloat() / h)
            } finally {
                rgb.recycle()
            }
        } catch (error: LinkageError) {
            faceDetectionFailed = true
            Log.w("CompositionFrame", "设备缺少人脸检测支持", error)
            null
        } catch (error: RuntimeException) {
            Log.w("CompositionFrame", "人脸检测暂不可用", error)
            null
        }
    }

    private val main = Handler(Looper.getMainLooper())
    @Volatile private var active: Scan? = null
    private var pausedPortrait: CompositionGuide? = null

    fun start(baseZoom: Float, maxZoom: Float, portrait: Boolean, allowCloud: Boolean) {
        val guide = pausedPortrait?.takeIf { portrait } ?: CompositionGuide(baseZoom, maxZoom, portrait, allowCloud)
        pausedPortrait = null
        active = Scan(guide, maxOf(1f, baseZoom / maxZoom), portrait, baseZoom)
    }

    /** 排在最后一帧之后，由单线程分析器释放原生模型。 */
    fun release() = poses.close()

    fun stop(keepPortrait: Boolean = false) {
        pausedPortrait = if (keepPortrait) active?.takeIf { it.portrait }?.guide ?: pausedPortrait else null
        active = null
    }

    override fun analyze(image: ImageProxy) {
        try {
            val scan = active ?: return
            val now = SystemClock.elapsedRealtime()
            if (now - scan.lastAt < 70L) return
            scan.lastAt = now
            val state = try {
                val raw = image.toBitmap()
                try {
                    analyzeBitmap(raw, image.imageInfo.rotationDegrees, scan, now)
                } finally {
                    raw.recycle()
                }
            } catch (error: Exception) {
                if (++scan.failures == 1) Log.w("CompositionFrame", "无法分析预览帧", error)
                GuideState(GuideStage.UNAVAILABLE, frameTime = now)
            }
            if (state.stage != GuideStage.UNAVAILABLE) scan.failures = 0
            main.post {
                if (active === scan && SystemClock.elapsedRealtime() - now < 500L) onState(state)
            }
        } finally {
            image.close()
        }
    }

    private fun analyzeBitmap(raw: Bitmap, degrees: Int, scan: Scan, now: Long): GuideState {
        // 旋转、居中裁切和缩放合在一次采样里，与 3:4 的 FILL_CENTER 预览对齐。
        val rotated = degrees % 180 != 0
        val aspect = if (rotated) 4f / 3f else 3f / 4f
        val width = (minOf(raw.width.toFloat(), raw.height * aspect) / scan.digitalZoom)
            .toInt().coerceIn(1, raw.width)
        val height = (minOf(raw.height.toFloat(), raw.width / aspect) / scan.digitalZoom)
            .toInt().coerceIn(1, raw.height)
        val scale = (if (scan.portrait) 480f else 320f) / maxOf(width, height)
        val matrix = Matrix().apply {
            postRotate(degrees.toFloat())
            postScale(scale, scale)
        }
        val preview = Bitmap.createBitmap(raw, (raw.width - width) / 2, (raw.height - height) / 2,
            width, height, matrix, true)
        try {
            val body = if (scan.portrait) poses.detect(preview) else null
            val scaled = if (scan.portrait) Bitmap.createScaledBitmap(preview, 240, 320, true) else preview
            try {
                val w = scaled.width
                val h = scaled.height
                val faces = if (scan.portrait) detectPeople(scaled) else null
                val pixels = IntArray(w * h)
                scaled.getPixels(pixels, 0, w, 0, 0, w, h)
                return scan.guide.analyze(pixels, w, h, now, faces, body, scan.previewZoom)
            } finally {
                if (scaled !== preview) scaled.recycle()
            }
        } finally {
            if (preview !== raw) preview.recycle()
        }
    }
}

/** 只编码锁定帧，避免把上一秒的缩略图和本帧坐标一起送给模型。 */
internal fun PreviewReview.requestBody(): com.example.mpfor200.server.AgentComposeRequest {
    val bitmap = Bitmap.createBitmap(pixels, report.width, report.height, Bitmap.Config.ARGB_8888)
    val jpeg = try {
        val out = java.io.ByteArrayOutputStream(32 * 1024)
        check(bitmap.compress(Bitmap.CompressFormat.JPEG, 84, out))
        android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)
    } finally {
        bitmap.recycle()
    }
    return com.example.mpfor200.server.AgentComposeRequest(
        image_b64 = jpeg,
        features = CoachDispatcher.featuresOf(report),
        scene = if (portrait) "人像" else "",
        client_crop = report.framing?.let { listOf(it.left, it.top, it.width) },
        mode = if (portrait) "portrait" else "compose",
        prefer = "balanced",
        subject_hint = report.portrait?.let { listOf(it.eyesX, it.eyesY) },
        pose_options = candidates?.presets.orEmpty().map { it.pose.name }
    )
}

/** 语音播报：只报"变化过"的那一条，避免一路碎碎念 */
class VoiceCoach {

    private var engine: android.speech.tts.TextToSpeech? = null
    private var ready = false
    private var lastText = ""
    private var lastAt = 0L

    fun init(context: android.content.Context) {
        if (engine != null) return
        engine = android.speech.tts.TextToSpeech(context.applicationContext) { status ->
            ready = status == android.speech.tts.TextToSpeech.SUCCESS
            if (ready) {
                engine?.language = java.util.Locale.CHINA
                engine?.setSpeechRate(0.95f)
            }
        }
    }

    /** 返回是否真的播报了（UI 上可以用来做"正在提示"的闪烁） */
    fun speak(text: String, minGapMs: Long = 3000L): Boolean {
        if (!ready) return false
        val clean = text.trim()
        if (clean.isEmpty() || clean == lastText) return false
        val now = SystemClock.elapsedRealtime()
        if (now - lastAt < minGapMs) return false
        lastText = clean
        lastAt = now
        engine?.speak(clean, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "coach")
        return true
    }

    fun stop() {
        engine?.stop()
        lastText = ""
    }

    fun release() {
        runCatching { engine?.stop() }
        runCatching { engine?.shutdown() }
        engine = null
        ready = false
        lastText = ""
    }
}
