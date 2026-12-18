package com.example.mpfor200.camera.pipeline

import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 动态照片（LiveArt / Google Motion Photo v2）核心组件（Clean-Room 实现）。
 *
 * 包含三部分：
 *  1. [LiveFrameRingBuffer]：低内存 RGB565/下采样环形帧缓冲（快门前 1.5s + 后 1.5s，限帧防 OOM）；
 *  2. [CdfColorSync]：基于 CDF（累积分布函数）直方图匹配的 3×256 1D LUT，确保动态视频与
 *     静态成片（套滤镜/增强后）影调无缝衔接、播放无跳色；
 *  3. [MotionPhotoMuxer]：`MediaCodec` H.264 硬件编码 + 标准 Google Motion Photo / MicroVideo
 *     XMP APP1 段注入 + MP4 追加封装（严格在 EXIF 写入之后调用，避免破坏文件尾偏移）。
 */
data class LiveFrameSample(
    val timestampMs: Long,
    val width: Int,
    val height: Int,
    val pixels: IntArray
)

class LiveFrameRingBuffer(
    private val beforeMs: Long = 1500L,
    private val maxFrames: Int = 45,
    private val minIntervalMs: Long = 66L // ~15fps 采集，3s 约 45 帧，兼顾丝滑与内存 (<18MB)
) {
    private val lock = Any()
    private val buffer = ArrayDeque<LiveFrameSample>(maxFrames + 2)
    private var lastPushMs = 0L

    fun pushBitmap(bitmap: Bitmap, nowMs: Long = android.os.SystemClock.elapsedRealtime()) {
        synchronized(lock) {
            if (nowMs - lastPushMs < minIntervalMs) return
            lastPushMs = nowMs
        }
        // 降采样到偶数宽高（H.264 硬编要求 16/2 对齐，长边 480px 仅 ~0.6MB/帧）
        val maxEdge = 480
        val scale = min(1f, maxEdge.toFloat() / maxOf(bitmap.width, bitmap.height))
        val tw = ((bitmap.width * scale).roundToInt() and 0xFFFE).coerceAtLeast(64)
        val th = ((bitmap.height * scale).roundToInt() and 0xFFFE).coerceAtLeast(64)
        val scaled = if (tw == bitmap.width && th == bitmap.height) bitmap
        else Bitmap.createScaledBitmap(bitmap, tw, th, true)
        val px = IntArray(tw * th)
        scaled.getPixels(px, 0, tw, 0, 0, tw, th)
        if (scaled !== bitmap) scaled.recycle()

        synchronized(lock) {
            val cutoff = nowMs - beforeMs - 300L
            while (buffer.isNotEmpty() && buffer.first().timestampMs < cutoff) {
                buffer.removeFirst()
            }
            while (buffer.size >= maxFrames) {
                buffer.removeFirst()
            }
            buffer.addLast(LiveFrameSample(nowMs, tw, th, px))
        }
    }

    /** 拷贝当前已收集的窗口帧（按时间升序） */
    fun snapshot(windowStartMs: Long = 0L, windowEndMs: Long = Long.MAX_VALUE): List<LiveFrameSample> =
        synchronized(lock) { buffer.filter { it.timestampMs in windowStartMs..windowEndMs } }

    fun clear() = synchronized(lock) {
        buffer.clear()
        lastPushMs = 0L
    }
}

/**
 * CDF（累积分布函数）直方图色彩同步：
 * 计算快门预览帧 → 最终成片静态图的 3×256 1D LUT，应用到动态照片所有帧，消除动静跳色。
 */
object CdfColorSync {

    fun buildLut(previewPixels: IntArray, finalStillPixels: IntArray): Array<IntArray> {
        val srcHist = Array(3) { IntArray(256) }
        val dstHist = Array(3) { IntArray(256) }

        val srcStep = maxOf(1, previewPixels.size / 16_000)
        var i = 0
        while (i < previewPixels.size) {
            val p = previewPixels[i]
            srcHist[0][(p shr 16) and 0xFF]++
            srcHist[1][(p shr 8) and 0xFF]++
            srcHist[2][p and 0xFF]++
            i += srcStep
        }

        val dstStep = maxOf(1, finalStillPixels.size / 16_000)
        i = 0
        while (i < finalStillPixels.size) {
            val p = finalStillPixels[i]
            dstHist[0][(p shr 16) and 0xFF]++
            dstHist[1][(p shr 8) and 0xFF]++
            dstHist[2][p and 0xFF]++
            i += dstStep
        }

        return Array(3) { ch ->
            val srcCdf = toCdf(srcHist[ch])
            val dstCdf = toCdf(dstHist[ch])
            val lut = IntArray(256)
            var d = 0
            for (s in 0 until 256) {
                val target = srcCdf[s]
                while (d < 255 && dstCdf[d] < target) d++
                // 混合 80% 匹配结果与 20% 原值，防止极端直方图出现色阶断层
                lut[s] = (s * 0.20f + d * 0.80f).roundToInt().coerceIn(0, 255)
            }
            lut
        }
    }

    fun applyLut(pixels: IntArray, lut: Array<IntArray>): IntArray {
        val lr = lut[0]
        val lg = lut[1]
        val lb = lut[2]
        return IntArray(pixels.size) { i ->
            val p = pixels[i]
            val a = p ushr 24
            (a shl 24) or
                (lr[(p shr 16) and 0xFF] shl 16) or
                (lg[(p shr 8) and 0xFF] shl 8) or
                lb[p and 0xFF]
        }
    }

    private fun toCdf(hist: IntArray): FloatArray {
        val total = hist.sum().coerceAtLeast(1).toFloat()
        val cdf = FloatArray(256)
        var acc = 0
        for (i in 0 until 256) {
            acc += hist[i]
            cdf[i] = acc / total
        }
        return cdf
    }
}

/**
 * H.264 编码 + Google Motion Photo XMP 封装器。
 */
object MotionPhotoMuxer {

    private const val TAG = "MotionPhotoMuxer"

    /**
     * 构造符合 Google Motion Photo + MicroVideo 规范的 XMP APP1 段并拼接 MP4 尾流。
     * 注意：必须在所有 ExifInterface 写入完成之后再调用此方法，避免重写 EXIF 破坏文件尾 MP4。
     */
    fun buildMotionPhotoBytes(
        jpegBytes: ByteArray,
        mp4Bytes: ByteArray,
        presentationTimestampUs: Long
    ): ByteArray {
        if (jpegBytes.size < 4 || jpegBytes[0] != 0xFF.toByte() || jpegBytes[1] != 0xD8.toByte()) {
            return jpegBytes
        }
        val mp4Len = mp4Bytes.size
        val xmpXml = """
            |<x:xmpmeta xmlns:x="adobe:ns:meta/" x:xmptk="MPfor200 LiveArt">
            | <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
            |  <rdf:Description rdf:about=""
            |   xmlns:GCamera="http://ns.google.com/photos/1.0/camera/"
            |   xmlns:Container="http://ns.google.com/photos/1.0/container/"
            |   xmlns:Item="http://ns.google.com/photos/1.0/container/item/"
            |   GCamera:MotionPhoto="1"
            |   GCamera:MotionPhotoVersion="1"
            |   GCamera:MotionPhotoPresentationTimestampUs="$presentationTimestampUs"
            |   GCamera:MicroVideo="1"
            |   GCamera:MicroVideoVersion="1"
            |   GCamera:MicroVideoOffset="$mp4Len"
            |   GCamera:MicroVideoPresentationTimestampUs="$presentationTimestampUs">
            |   <Container:Directory>
            |    <rdf:Seq>
            |     <rdf:li rdf:parseType="Resource">
            |      <Container:Item Item:Mime="image/jpeg" Item:Semantic="Primary" Item:Length="0" Item:Padding="0"/>
            |     </rdf:li>
            |     <rdf:li rdf:parseType="Resource">
            |      <Container:Item Item:Mime="video/mp4" Item:Semantic="MotionPhoto" Item:Length="$mp4Len" Item:Padding="0"/>
            |     </rdf:li>
            |    </rdf:Seq>
            |   </Container:Directory>
            |  </rdf:Description>
            | </rdf:RDF>
            |</x:xmpmeta>
        """.trimMargin()

        val header = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray(Charsets.UTF_8)
        val xmlBytes = xmpXml.toByteArray(Charsets.UTF_8)
        val payloadLen = header.size + xmlBytes.size + 2

        val out = ByteArrayOutputStream(jpegBytes.size + payloadLen + 2 + mp4Len)
        // SOI (FF D8)
        out.write(jpegBytes, 0, 2)
        // APP1 XMP segment (FF E1 + length + header + xml)
        out.write(0xFF)
        out.write(0xE1)
        out.write((payloadLen shr 8) and 0xFF)
        out.write(payloadLen and 0xFF)
        out.write(header)
        out.write(xmlBytes)
        // 原始 JPEG 剩余字节（含已写好的 EXIF）
        out.write(jpegBytes, 2, jpegBytes.size - 2)
        // 尾部追加 MP4 视频字节流
        out.write(mp4Bytes)
        return out.toByteArray()
    }

    /** 将动态帧序列经 MediaCodec 硬编为 H.264 MP4（全异常安全，失败返回 null 自动退回普通 JPEG） */
    fun encodeFramesToMp4(
        frames: List<LiveFrameSample>,
        colorLut: Array<IntArray>?,
        tempMp4File: File,
        fps: Int = 15
    ): ByteArray? {
        if (frames.size < 4) return null
        val w = (frames.first().width and 0xFFFE).coerceAtLeast(64)
        val h = (frames.first().height and 0xFFFE).coerceAtLeast(64)

        var codec: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        return try {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
                setInteger(
                    MediaFormat.KEY_COLOR_FORMAT,
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
                )
                setInteger(MediaFormat.KEY_BIT_RATE, 2_500_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).also { codec = it }
            enc.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            enc.start()

            val mx = MediaMuxer(tempMp4File.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).also { muxer = it }
            var trackIndex = -1
            val info = MediaCodec.BufferInfo()
            val startMs = frames.first().timestampMs
            var lastTimestampUs = -1L
            val yuvSize = w * h * 3 / 2
            val nv12 = ByteArray(yuvSize)

            fun drain(endOfStream: Boolean) {
                val deadline = android.os.SystemClock.elapsedRealtime() + 2500L
                while (true) {
                    check(android.os.SystemClock.elapsedRealtime() < deadline) { "编码器未能结束输出" }
                    val outIdx = enc.dequeueOutputBuffer(info, if (endOfStream) 10_000L else 0L)
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!endOfStream) break
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (!muxerStarted) {
                                trackIndex = mx.addTrack(enc.outputFormat)
                                mx.start()
                                muxerStarted = true
                            }
                        }
                        outIdx >= 0 -> {
                            val encoded = enc.getOutputBuffer(outIdx)
                            if (encoded != null && info.size > 0 && muxerStarted &&
                                (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                            ) {
                                encoded.position(info.offset)
                                encoded.limit(info.offset + info.size)
                                mx.writeSampleData(trackIndex, encoded, info)
                            }
                            enc.releaseOutputBuffer(outIdx, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                        }
                    }
                }
            }

            fun nextInputBuffer(): Int {
                repeat(40) {
                    drain(false)
                    val index = enc.dequeueInputBuffer(15_000L)
                    if (index >= 0) return index
                }
                error("等待编码器输入超时")
            }

            for (frame in frames) {
                if (frame.width != w || frame.height != h) continue
                val graded = if (colorLut != null) CdfColorSync.applyLut(frame.pixels, colorLut) else frame.pixels
                argbToNv12(graded, w, h, nv12)
                val index = nextInputBuffer()
                val input = checkNotNull(enc.getInputBuffer(index))
                input.clear()
                input.put(nv12)
                lastTimestampUs = ((frame.timestampMs - startMs) * 1000L).coerceAtLeast(lastTimestampUs + 1L)
                enc.queueInputBuffer(index, 0, nv12.size, lastTimestampUs, 0)
            }

            val eosIdx = nextInputBuffer()
            enc.queueInputBuffer(eosIdx, 0, 0, lastTimestampUs + 1_000_000L / fps, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            drain(true)

            enc.stop()
            enc.release()
            codec = null
            if (muxerStarted) mx.stop()
            mx.release()
            muxer = null

            tempMp4File.takeIf { it.isFile && it.length() > 100 }?.readBytes()
        } catch (e: Exception) {
            Log.w(TAG, "实况 H.264 编码跳过: ${e.message}")
            null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { if (muxerStarted) muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { tempMp4File.delete() }
        }
    }

    private fun argbToNv12(argb: IntArray, w: Int, h: Int, out: ByteArray) {
        var yIndex = 0
        var uvIndex = w * h
        for (j in 0 until h) {
            val row = j * w
            for (i in 0 until w) {
                val p = argb[row + i]
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                val y = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
                out[yIndex++] = y.coerceIn(0, 255).toByte()
                if ((j and 1) == 0 && (i and 1) == 0 && uvIndex + 1 < out.size) {
                    val u = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                    val v = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                    out[uvIndex++] = u.coerceIn(0, 255).toByte()
                    out[uvIndex++] = v.coerceIn(0, 255).toByte()
                }
            }
        }
    }
}
