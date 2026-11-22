package com.example.mpfor200.imaging

import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy

/**
 * 相机帧 → 构图报告的适配器。
 *
 * 三个必须处理对的点：
 *   1. **旋转**：传感器出来的帧带着 rotationDegrees（竖拍通常是 90/270）。
 *      不先转正，水平线会被算成竖直线，倾角直接算废。
 *   2. **频率**：12fps 足够跟手，再快只是白烧电。用时间戳丢弃多余帧。
 *   3. **回收**：`ImageProxy` 不 close 会让相机管线卡死（表现为预览变卡、再也
 *      不出新帧），所以无论走哪条分支都放在 finally 里关。
 *
 * 分析用的分辨率固定压到 320 长边：`CompositionAnalyzer` 内部还要再降到 192，
 * 传原图只是多搬一遍内存。
 */
class CompositionFrameAnalyzer(
    /** 是否启用（关闭时立刻丢帧，几乎零开销） */
    private val enabled: () -> Boolean,
    /** 分析结果回调（切回主线程，方便直接写 Compose 状态） */
    private val onReport: (CompositionReport) -> Unit,
    /** 目标长边 */
    private val targetLongEdge: Int = 320,
    /** 最小处理间隔（毫秒） */
    private val minIntervalMs: Long = 85L
) : ImageAnalysis.Analyzer {

    private val main = Handler(Looper.getMainLooper())
    private var lastAt = 0L
    private var frameCount = 0
    private var errorLogged = false

    /** 内容跟踪：锁定后用它把"AI 框"锚在画面里的那块东西上 */
    private val tracker = RegionTracker()

    /** 当前跟踪到的框中心（归一化）；null 表示还没开始或已丢失 */
    @Volatile
    var trackedCenter: Pair<Float, Float>? = null
        private set

    @Volatile
    var trackingLost: Boolean = false
        private set

    private var missCount = 0

    /** 锁定取景框时调用：以框中心抠一块模板，之后每帧跟踪 */
    /**
     * 开始跟踪。会在 (cx, cy) 附近自动挑一个有纹理的位置当锚点，
     * 返回**实际使用**的归一化坐标（可能和传入的不同）。
     */
    fun startTracking(cx: Float, cy: Float, radius: Float): Pair<Float, Float> {
        val luma = lastLuma
        var weak = false
        val anchor = if (luma != null) {
            val (point, energy) = RegionTracker.findTexturedPointWithEnergy(
                luma, lastW, lastH, cx, cy, patchRadius = 9
            )
            // 能量低于阈值说明附近没东西可跟，直接标丢失，别让用户白等
            weak = energy < 25f
            point
        } else {
            cx to cy
        }
        pendingInit = Triple(anchor.first, anchor.second, radius)
        trackedCenter = anchor
        trackingLost = weak
        missCount = 0
        Log.d(TAG, "startTracking anchor=${"%.2f".format(anchor.first)},${"%.2f".format(anchor.second)}")
        return anchor
    }

    fun stopTracking() {
        pendingInit = null
        tracker.reset()
        trackedCenter = null
        trackingLost = false
        missCount = 0
    }

    private var pendingInit: Triple<Float, Float, Float>? = null

    /** 最近一帧的灰度网格：选锚点时要在这里找"有纹理"的位置 */
    private var lastLuma: FloatArray? = null
    private var lastW = 0
    private var lastH = 0

    /** 复用的像素缓冲，避免每帧都分配 */
    private var pixels = IntArray(0)
    /**
     * 最近一帧的 JPEG（长边 480，约 30–45KB）。
     * 云端 agent 要"看一眼画面"，但不可能每帧上传：
     * 这里按 [jpegIntervalMs] 低频重编一张，相机在锁定那一刻取走。
     */
    @Volatile
    var latestJpeg: ByteArray? = null
        private set

    private var lastJpegAt = 0L
    private val jpegIntervalMs = 1200L

    /** 上一帧的稀疏亮度采样，用来算"手抖没抖" */
    private var prevSample: FloatArray? = null
    private var motionEma = 0.02f

    override fun analyze(image: ImageProxy) {
        val started = SystemClock.elapsedRealtime()
        try {
            if (!enabled()) return
            if (started - lastAt < minIntervalMs) return
            lastAt = started

            val report = runCatching { buildReport(image) }.getOrElse { error ->
                if (!errorLogged) {
                    Log.w(TAG, "帧分析失败，后续静默", error)
                    errorLogged = true
                }
                null
            } ?: return

            frameCount++
            main.post { onReport(report) }
        } finally {
            image.close()
        }
    }

    private fun buildReport(image: ImageProxy): CompositionReport {
        val raw: Bitmap = image.toBitmap()
        val rotated = rotateIfNeeded(raw, image.imageInfo.rotationDegrees)
        val ratio = targetLongEdge.toFloat() / maxOf(rotated.width, rotated.height)
        val scaled = if (ratio >= 1f) {
            rotated
        } else {
            Bitmap.createScaledBitmap(
                rotated,
                (rotated.width * ratio).toInt().coerceAtLeast(8),
                (rotated.height * ratio).toInt().coerceAtLeast(8),
                false
            )
        }
        val w = scaled.width
        val h = scaled.height
        if (pixels.size != w * h) pixels = IntArray(w * h)
        scaled.getPixels(pixels, 0, w, 0, 0, w, h)
        // 跟踪：把锁定时的模板在当前帧里找回来
        runCatching {
            val lumaGrid = lumaOf(pixels, w * h)
            lastLuma = lumaGrid
            lastW = w
            lastH = h
            pendingInit?.let { (cx, cy, radius) ->
                tracker.init(lumaGrid, w, h, cx, cy, radius)
                pendingInit = null
            }
            if (tracker.initialized) {
                val hit = tracker.track(lumaGrid, w, h)
                if (hit != null) {
                    trackedCenter = hit
                    missCount = 0
                    if (trackingLost) {
                        trackingLost = false
                        Log.d(TAG, "跟踪恢复")
                    }
                } else {
                    missCount++
                    // 连续丢 12 帧（约 1 秒）才判定丢失，避免瞬间模糊就重置
                    if (missCount > 12) trackingLost = true
                }
            }
        }

        if (frameCount % 12 == 0 && tracker.initialized) {
            Log.d(
                TAG,
                "track score=${"%.3f".format(tracker.lastScore)} " +
                    "conf=${"%.2f".format(tracker.confidence)} rejects=${tracker.rejects} " +
                    "lost=$trackingLost at=${"%.2f".format(tracker.centerX)},${"%.2f".format(tracker.centerY)}"
            )
        }

        val base = CompositionAnalyzer.analyze(pixels, w, h)

        // 稳定度：稀疏采样后和上一帧比平均绝对差，做 EMA 平滑。
        // 云台/手抖会让差值飙升，这时候给取景框只会让人更晕。
        val sample = sparseLuma(pixels, w * h)
        val prev = prevSample
        if (prev != null && prev.size == sample.size) {
            var acc = 0f
            for (i in sample.indices) acc += kotlin.math.abs(sample[i] - prev[i])
            val diff = acc / sample.size
            motionEma = motionEma * 0.62f + diff * 0.38f
        }
        prevSample = sample
        val stability = (1f - motionEma / 0.055f).coerceIn(0f, 1f)
        val report = base.copy(stability = stability)

        // 低频生成一张给云端看的缩略图
        val nowMs = SystemClock.elapsedRealtime()
        if (nowMs - lastJpegAt > jpegIntervalMs) {
            lastJpegAt = nowMs
            runCatching {
                val forCloud = if (maxOf(scaled.width, scaled.height) > 480) {
                    val r = 480f / maxOf(scaled.width, scaled.height)
                    Bitmap.createScaledBitmap(
                        scaled,
                        (scaled.width * r).toInt().coerceAtLeast(16),
                        (scaled.height * r).toInt().coerceAtLeast(16),
                        true
                    )
                } else scaled
                val out = java.io.ByteArrayOutputStream(48 * 1024)
                forCloud.compress(Bitmap.CompressFormat.JPEG, 78, out)
                latestJpeg = out.toByteArray()
                if (forCloud !== scaled) forCloud.recycle()
            }
        }

        if (scaled !== rotated) scaled.recycle()
        if (rotated !== raw) rotated.recycle()
        raw.recycle()
        return report
    }

    /** 逐像素灰度（0..1），供跟踪使用 */
    private fun lumaOf(pixels: IntArray, count: Int): FloatArray {
        val out = FloatArray(count)
        var i = 0
        while (i < count) {
            val c = pixels[i]
            out[i] = (0.299f * ((c shr 16) and 0xFF) +
                0.587f * ((c shr 8) and 0xFF) +
                0.114f * (c and 0xFF)) / 255f
            i++
        }
        return out
    }

    /** 每 16 个像素取一个亮度值：足够判断"有没有动"，又不占 CPU */
    private fun sparseLuma(pixels: IntArray, count: Int): FloatArray {
        val step = 16
        val n = (count + step - 1) / step
        val out = FloatArray(n)
        var idx = 0
        var i = 0
        while (i < count && idx < n) {
            val c = pixels[i]
            out[idx] = (0.299f * ((c shr 16) and 0xFF) +
                0.587f * ((c shr 8) and 0xFF) +
                0.114f * (c and 0xFF)) / 255f
            idx++
            i += step
        }
        return out
    }

    private fun rotateIfNeeded(src: Bitmap, degrees: Int): Bitmap {
        val normalized = ((degrees % 360) + 360) % 360
        if (normalized == 0) return src
        val matrix = Matrix().apply { postRotate(normalized.toFloat()) }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, false)
    }

    fun stats(): Pair<Int, Long> = frameCount to lastAt

    companion object {
        private const val TAG = "CompositionFrame"
    }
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

    fun release() {
        runCatching { engine?.stop() }
        runCatching { engine?.shutdown() }
        engine = null
        ready = false
        lastText = ""
    }
}