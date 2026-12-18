package com.example.mpfor200.camera.pipeline

import android.annotation.SuppressLint
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.SystemClock
import android.util.Log
import android.util.Size
import android.view.Surface
import androidx.camera.core.CameraInfo
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.impl.ConstantObservable
import androidx.camera.core.impl.Observable
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.MediaSpec
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.VideoCapabilities
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoOutput
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 实况照片真实相机视频流硬件编码环形缓冲录制器：
 *
 * 取代旧版 480p `PreviewView.bitmap` 截屏轮询：
 *  1. 作为 CameraX [VideoOutput] 绑定到真实相机硬件视频流（优先 1080p，流冲突时自动退 720p）；
 *  2. 相机帧零拷贝直通硬件 H.264 `MediaCodec` Surface 编码器（每秒 1 个关键帧，连续预录，快门前后不重启流、无 AE/AWB 跳变）；
 *  3. 仅在内存中环形保留最近 ~4.5 秒的已编码 H.264 NAL 包（约 3~5MB，低内存零 OOM），
 *     快门按下后按真实采集时间戳对齐最近关键帧边界，直接 `MediaMuxer` 零重编码封装 MP4！
 */
class LiveVideoRingRecorder(
    private val ringWindowMs: Long = 4500L
) {
    companion object {
        private const val TAG = "LiveVideoRing"
    }

    data class EncodedPacket(
        val data: ByteArray,
        val ptsUs: Long,
        val flags: Int,
        val wallElapsedMs: Long
    ) {
        val isKeyFrame: Boolean get() = (flags and MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0
    }

    data class ExportedClip(
        val mp4Bytes: ByteArray,
        val presentationTimestampUs: Long,
        val durationMs: Long,
        val frameCount: Int,
        val width: Int,
        val height: Int
    )

    private val lock = Any()
    private val packets = ArrayDeque<EncodedPacket>(180)
    private var outputFormat: MediaFormat? = null
    private var videoWidth: Int = 0
    private var videoHeight: Int = 0
    private var rotationDegrees: Int = 0

    private val running = AtomicBoolean(false)
    private val setupExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "LiveVideoRingSetup").apply { isDaemon = true }
    }
    private val drainExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "LiveVideoRingDrain").apply { isDaemon = true }
    }

    @Volatile private var codec: MediaCodec? = null
    @Volatile private var inputSurface: Surface? = null
    @Volatile var isActive: Boolean = false
        private set

    val activeResolution: Size
        get() = Size(videoWidth, videoHeight)

    /** 构造绑定到 CameraX 的 [VideoCapture] 用例（优先 1080p，支持外部指定降级到 720p） */
    @SuppressLint("RestrictedApi")
    fun createVideoCaptureUseCase(targetMaxLongEdge: Int = 1920): VideoCapture<VideoOutput> {
        val qualitySelector = if (targetMaxLongEdge >= 1400) {
            QualitySelector.fromOrderedList(
                listOf(Quality.FHD, Quality.HD),
                FallbackStrategy.lowerQualityOrHigherThan(Quality.HD)
            )
        } else {
            QualitySelector.fromOrderedList(
                listOf(Quality.HD, Quality.SD),
                FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)
            )
        }
        val mediaSpec = MediaSpec.builder()
            .setOutputFormat(MediaSpec.OUTPUT_FORMAT_MPEG_4)
            .configureVideo { vb ->
                vb.setQualitySelector(qualitySelector)
            }
            .build()
        val mediaSpecObservable = ConstantObservable.withValue(mediaSpec)

        val output: VideoOutput = object : VideoOutput {
            override fun onSurfaceRequested(request: SurfaceRequest) {
                this@LiveVideoRingRecorder.onSurfaceRequested(request, targetMaxLongEdge)
            }

            override fun getMediaSpec(): Observable<MediaSpec> = mediaSpecObservable

            override fun getMediaCapabilities(cameraInfo: CameraInfo, videoCaptureSource: Int): VideoCapabilities {
                return Recorder.getVideoCapabilities(cameraInfo, videoCaptureSource)
            }
        }
        return VideoCapture.Builder(output).build()
    }

    private fun onSurfaceRequested(request: SurfaceRequest, targetMaxLongEdge: Int) {
        stopInternal()
        val rawSize = request.resolution
        // 保持相机流原始宽高（与 SurfaceRequest 一致，避免硬件缩放失败），但对齐偶数
        val w = (rawSize.width and 0xFFFE).coerceAtLeast(320)
        val h = (rawSize.height and 0xFFFE).coerceAtLeast(240)
        val is1080 = maxOf(w, h) >= 1400 && targetMaxLongEdge >= 1400
        val bitrate = if (is1080) 7_500_000 else 4_200_000

        request.setTransformationInfoListener(setupExecutor) { info ->
            rotationDegrees = info.rotationDegrees
        }

        setupExecutor.execute {
            try {
                val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
                    setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                    setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
                    setInteger(MediaFormat.KEY_FRAME_RATE, 30)
                    // 每 1 秒强制关键帧，确保快门前 1.5s 裁剪边界紧凑精准
                    setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                }
                val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
                enc.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                val surf = enc.createInputSurface()
                enc.start()

                codec = enc
                inputSurface = surf
                videoWidth = w
                videoHeight = h
                synchronized(lock) {
                    packets.clear()
                    outputFormat = null
                }
                running.set(true)
                isActive = true

                Log.i(TAG, "真实相机视频流环形缓冲已启动: ${w}x${h} bitrate=$bitrate")
                request.provideSurface(surf, setupExecutor) { result ->
                    Log.i(TAG, "视频流 Surface 释放: code=${result.resultCode}")
                    if (codec === enc) stopInternal()
                }
                drainExecutor.execute { drainLoop(enc) }
            } catch (e: Exception) {
                Log.w(TAG, "启动硬件视频环形编码失败 (${w}x${h}): ${e.message}")
                runCatching { request.willNotProvideSurface() }
                stopInternal()
            }
        }
    }

    private fun drainLoop(enc: MediaCodec) {
        val info = MediaCodec.BufferInfo()
        try {
            while (running.get() && codec === enc) {
                val outIdx = enc.dequeueOutputBuffer(info, 25_000L)
                when {
                    outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        synchronized(lock) {
                            outputFormat = enc.outputFormat
                        }
                    }
                    outIdx >= 0 -> {
                        val buf = enc.getOutputBuffer(outIdx)
                        if (buf != null && info.size > 0 &&
                            (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                        ) {
                            val bytes = ByteArray(info.size)
                            buf.position(info.offset)
                            buf.limit(info.offset + info.size)
                            buf.get(bytes)
                            val nowMs = SystemClock.elapsedRealtime()
                            val pkt = EncodedPacket(bytes, info.presentationTimeUs, info.flags, nowMs)
                            appendPacket(pkt)
                        }
                        enc.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                    }
                }
            }
        } catch (e: Exception) {
            if (running.get()) Log.w(TAG, "视频编码 drain 结束: ${e.message}")
        }
    }

    private fun appendPacket(pkt: EncodedPacket) {
        synchronized(lock) {
            packets.addLast(pkt)
            val cutoffMs = pkt.wallElapsedMs - ringWindowMs - 1000L
            // 始终保留窗口内第一个关键帧，防止裁剪出的开头不可解码
            while (packets.size > 15 && packets.first().wallElapsedMs < cutoffMs) {
                val nextKeyIdx = packets.indexOfFirst { it.wallElapsedMs >= cutoffMs && it.isKeyFrame }
                if (nextKeyIdx > 0) {
                    repeat(nextKeyIdx) { packets.removeFirst() }
                } else {
                    break
                }
            }
            // 硬上限保护（最多 ~240 包 ≈ 8s）
            while (packets.size > 240) {
                packets.removeFirst()
            }
        }
    }

    /**
     * 按快门真实时间戳 `[shutterElapsedMs - beforeMs, shutterElapsedMs + afterMs]` 裁剪出
     * 从合法关键帧开始的 MP4 片段（零重编码，耗时约 15~35ms）。
     */
    fun exportClipAroundShutter(
        shutterElapsedMs: Long,
        tempMp4File: File,
        beforeMs: Long = 1500L,
        afterMs: Long = 1500L
    ): ExportedClip? {
        val format: MediaFormat
        val snapshot: List<EncodedPacket>
        val rot: Int
        val w: Int
        val h: Int
        synchronized(lock) {
            format = outputFormat ?: return null
            if (packets.size < 6) return null
            snapshot = packets.toList()
            rot = rotationDegrees
            w = videoWidth
            h = videoHeight
        }

        val winStart = shutterElapsedMs - beforeMs
        val winEnd = shutterElapsedMs + afterMs

        // 找到 <= winStart 的最近关键帧；若没有则取窗口内第一个关键帧
        var startIdx = snapshot.indexOfLast { it.isKeyFrame && it.wallElapsedMs <= winStart }
        if (startIdx < 0) {
            startIdx = snapshot.indexOfFirst { it.isKeyFrame && it.wallElapsedMs <= winEnd }
        }
        if (startIdx < 0) return null

        val selected = snapshot.subList(startIdx, snapshot.size)
            .takeWhile { it.wallElapsedMs <= winEnd + 120L }
        if (selected.size < 6) return null

        var muxer: MediaMuxer? = null
        var started = false
        return try {
            val mx = MediaMuxer(tempMp4File.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).also { muxer = it }
            mx.setOrientationHint(((rot % 360) + 360) % 360)
            val track = mx.addTrack(format)
            mx.start()
            started = true

            val basePtsUs = selected.first().ptsUs
            var lastPtsUs = -1L
            val info = MediaCodec.BufferInfo()
            var coverPtsUs = 0L
            var minShutterDiff = Long.MAX_VALUE

            for (pkt in selected) {
                val relPtsUs = (pkt.ptsUs - basePtsUs).coerceAtLeast(lastPtsUs + 1L)
                lastPtsUs = relPtsUs
                val diff = kotlin.math.abs(pkt.wallElapsedMs - shutterElapsedMs)
                if (diff < minShutterDiff) {
                    minShutterDiff = diff
                    coverPtsUs = relPtsUs
                }
                info.offset = 0
                info.size = pkt.data.size
                info.presentationTimeUs = relPtsUs
                info.flags = pkt.flags
                mx.writeSampleData(track, ByteBuffer.wrap(pkt.data), info)
            }

            mx.stop()
            mx.release()
            muxer = null
            started = false

            val bytes = tempMp4File.takeIf { it.isFile && it.length() > 512L }?.readBytes() ?: return null
            val durationMs = (lastPtsUs / 1000L).coerceAtLeast(1L)
            ExportedClip(
                mp4Bytes = bytes,
                presentationTimestampUs = coverPtsUs.coerceIn(0L, lastPtsUs.coerceAtLeast(0L)),
                durationMs = durationMs,
                frameCount = selected.size,
                width = w,
                height = h
            )
        } catch (e: Exception) {
            Log.w(TAG, "实况 MP4 零重编码封装失败: ${e.message}")
            null
        } finally {
            runCatching { if (started) muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { if (tempMp4File.exists()) tempMp4File.delete() }
        }
    }

    fun stopInternal() {
        running.set(false)
        isActive = false
        val enc = codec
        val surf = inputSurface
        codec = null
        inputSurface = null
        runCatching { enc?.stop() }
        runCatching { enc?.release() }
        runCatching { surf?.release() }
        synchronized(lock) {
            packets.clear()
            outputFormat = null
        }
    }

    fun release() {
        stopInternal()
        runCatching { setupExecutor.shutdownNow() }
        runCatching { drainExecutor.shutdownNow() }
    }
}
