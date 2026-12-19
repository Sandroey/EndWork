package com.example.mpfor200.camera.pipeline

import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.os.StatFs
import android.os.SystemClock
import android.util.Log
import androidx.camera.core.ImageProxy
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * 长按连拍（最多 30 张）实时 UI 状态。
 */
data class Burst30UiState(
    val active: Boolean = false,
    val stopping: Boolean = false,
    val capturedCount: Int = 0,
    val savedCount: Int = 0,
    val targetCount: Int = 30,
    val savingPhase: Boolean = false,
    val groupId: String = ""
)

/**
 * 内存直通单帧载荷（零临时文件读写开销，保存完成后立即可被 GC 回收）。
 */
data class Burst30FrameItem(
    val seq: Int,
    val groupId: String,
    val jpegBytes: ByteArray,
    val rotationDegrees: Int,
    val capturedWallMs: Long
)

/**
 * 高速长按连拍（最多 30 张）流水线控制器：
 *  - 完全独立于单拍 4 槽 `fastSlots`，长按快门即刻启动，松手立刻停采并把已拍帧全部存完；
 *  - **3 槽流水线并行采集 + 零临时文件内存直通**：多帧在 Camera2 HAL 内重叠曝光/读出/JPEG 编码，
 *    消除串行等落盘的帧间气泡，实拍帧率远超手工快速点按；
 *  - **有界保存队列（容量 8）+ 2 路并行落盘**：既跑满 UFS 闪存写入，又把内存峰值严格锁在安全红线内；
 *  - 实时按最近单张 JPEG 大小与「保留原图」估算剩余存储空间，不足/切后台/松手/连续出错立即停采并保住已拍成片。
 */
object Burst30Controller {

    private const val TAG = "Burst30"
    const val DEFAULT_TARGET_COUNT = 30
    private const val MAX_IN_FLIGHT_CAPTURES = 3
    private const val QUEUE_CAPACITY = 8
    private const val SAVE_WORKERS = 2
    private const val MIN_RESERVE_BYTES = 120L * 1024L * 1024L // 至少预留 120MB 系统余量

    @OptIn(ExperimentalCoroutinesApi::class)
    private val saveDispatcher = Dispatchers.IO.limitedParallelism(SAVE_WORKERS)

    /** 估算还剩多少可用存储空间（取缓存分区与外部存储的较小值） */
    fun availableStorageBytes(ctx: Context): Long {
        val cacheAvail = runCatching { StatFs(ctx.cacheDir.absolutePath).availableBytes }.getOrDefault(Long.MAX_VALUE)
        val extDir = ctx.getExternalFilesDir(null)
        val extAvail = if (extDir != null) {
            runCatching { StatFs(extDir.absolutePath).availableBytes }.getOrDefault(Long.MAX_VALUE)
        } else cacheAvail
        return minOf(cacheAvail, extAvail)
    }

    /** 估算剩余张数所需空间（按最近实拍 JPEG 体积 × 保留原图系数） */
    fun hasEnoughStorage(
        ctx: Context,
        remainingShots: Int,
        recentJpegBytes: Long,
        keepOriginal: Boolean
    ): Boolean {
        val estPerShot = recentJpegBytes.coerceAtLeast(3L * 1024L * 1024L) * (if (keepOriginal) 2L else 1L)
        val need = MIN_RESERVE_BYTES + estPerShot * remainingShots.coerceIn(1, 4)
        return availableStorageBytes(ctx) >= need
    }

    data class CapturedRawJpeg(
        val bytes: ByteArray,
        val rotationDegrees: Int
    )

    /**
     * 执行一次最多 [targetCount] 张的高速流水线长按连拍。
     *
     * @param captureNext 内存直采单帧 JPEG 字节（在后台线程回调，零临时文件 I/O）
     * @param saveFrame 后台处理并保存单帧（按 groupId 与序号命名，返回是否保存成功）
     * @param onFrameCaptured 每采到一帧的轻量回调（用于触感节拍等）
     */
    suspend fun runBurst(
        ctx: Context,
        lensId: String,
        targetCount: Int = DEFAULT_TARGET_COUNT,
        keepOriginal: Boolean,
        stopFlag: AtomicBoolean,
        shouldAbortReason: () -> String? = { null },
        captureNext: suspend () -> CapturedRawJpeg?,
        saveFrame: suspend (Burst30FrameItem) -> Boolean,
        onFrameCaptured: (Int) -> Unit = {},
        onState: (Burst30UiState) -> Unit
    ): Burst30Metrics {
        val appCtx = ctx.applicationContext
        val groupTs = System.currentTimeMillis()
        val groupId = "B$groupTs"
        val startElapsedMs = SystemClock.elapsedRealtime()

        val submittedCounter = AtomicInteger(0)
        val capturedCounter = AtomicInteger(0)
        val savedCounter = AtomicInteger(0)
        val consecutiveErrors = AtomicInteger(0)
        val recentBytes = AtomicLong(4L * 1024L * 1024L)
        val stopReasonRef = AtomicReference("")
        val firstShotMs = AtomicLong(-1L)
        val lastShotElapsedMs = AtomicLong(startElapsedMs)
        val intervalsMs = Collections.synchronizedList(ArrayList<Long>(targetCount))

        val queue = Channel<Burst30FrameItem>(capacity = QUEUE_CAPACITY)

        onState(
            Burst30UiState(
                active = true,
                capturedCount = 0,
                savedCount = 0,
                targetCount = targetCount,
                savingPhase = false,
                groupId = groupId
            )
        )

        return coroutineScope {
            // 2 路并行落盘消费者：直接把内存 JPEG 写入 MediaStore，不走磁盘临时文件中转
            val saverJobs = List(SAVE_WORKERS) {
                async(saveDispatcher) {
                    for (item in queue) {
                        val ok = runCatching { saveFrame(item) }.onFailure { err ->
                            Log.w(TAG, "保存第 ${item.seq} 张失败: ${err.message}")
                        }.getOrDefault(false)
                        if (ok) {
                            val s = savedCounter.incrementAndGet()
                            val cap = capturedCounter.get()
                            onState(
                                Burst30UiState(
                                    active = true,
                                    stopping = stopFlag.get(),
                                    capturedCount = cap,
                                    savedCount = s,
                                    targetCount = targetCount,
                                    savingPhase = cap >= targetCount || stopFlag.get(),
                                    groupId = groupId
                                )
                            )
                        }
                    }
                }
            }

            try {
                // 3 路流水线采集协程：在 Camera2 HAL 内重叠曝光/读出/编码，消灭帧间空闲等待
                val workerCount = MAX_IN_FLIGHT_CAPTURES.coerceAtMost(targetCount.coerceAtLeast(1))
                val captureJobs = List(workerCount) { workerIdx ->
                    launch(Dispatchers.Default) {
                        // 极微错峰（0 / 12 / 24ms）让 CameraX FIFO 排队更平稳
                        if (workerIdx > 0) delay(workerIdx * 12L)
                        while (true) {
                            if (stopFlag.get()) {
                                stopReasonRef.compareAndSet("", "user_stopped")
                                break
                            }
                            val externalAbort = shouldAbortReason()
                            if (externalAbort != null) {
                                stopReasonRef.compareAndSet("", externalAbort)
                                stopFlag.set(true)
                                break
                            }
                            val ticket = submittedCounter.incrementAndGet()
                            if (ticket > targetCount) {
                                submittedCounter.decrementAndGet()
                                break
                            }
                            if (!hasEnoughStorage(appCtx, targetCount - ticket + 1, recentBytes.get(), keepOriginal)) {
                                stopReasonRef.compareAndSet("", "low_storage")
                                stopFlag.set(true)
                                Log.w(TAG, "剩余存储不足，提前结束连拍（已采 ${capturedCounter.get()} 张）")
                                break
                            }

                            val captured = try {
                                captureNext()
                            } catch (cancel: CancellationException) {
                                stopReasonRef.compareAndSet("", "cancelled")
                                stopFlag.set(true)
                                break
                            } catch (e: Exception) {
                                Log.w(TAG, "连拍第 $ticket 帧采集异常: ${e.message}")
                                null
                            }

                            val nowElapsed = SystemClock.elapsedRealtime()
                            if (captured != null && captured.bytes.size > 1024) {
                                consecutiveErrors.set(0)
                                recentBytes.set(captured.bytes.size.toLong())
                                val seq = capturedCounter.incrementAndGet()
                                if (firstShotMs.compareAndSet(-1L, nowElapsed - startElapsedMs)) {
                                    lastShotElapsedMs.set(nowElapsed)
                                } else {
                                    val prev = lastShotElapsedMs.getAndSet(nowElapsed)
                                    intervalsMs.add((nowElapsed - prev).coerceAtLeast(1L))
                                }

                                onFrameCaptured(seq)
                                onState(
                                    Burst30UiState(
                                        active = true,
                                        stopping = stopFlag.get(),
                                        capturedCount = seq,
                                        savedCount = savedCounter.get(),
                                        targetCount = targetCount,
                                        savingPhase = false,
                                        groupId = groupId
                                    )
                                )
                                // 有界通道：磁盘极慢时自动背压，正常 UFS 闪存下零阻塞
                                queue.send(
                                    Burst30FrameItem(
                                        seq = seq,
                                        groupId = groupId,
                                        jpegBytes = captured.bytes,
                                        rotationDegrees = captured.rotationDegrees,
                                        capturedWallMs = groupTs + seq * 20L
                                    )
                                )
                            } else {
                                val errs = consecutiveErrors.incrementAndGet()
                                if (errs >= 3) {
                                    stopReasonRef.compareAndSet("", "consecutive_capture_errors")
                                    stopFlag.set(true)
                                    Log.w(TAG, "连续 $errs 次采集失败，提前结束连拍")
                                    break
                                }
                            }
                        }
                    }
                }
                captureJobs.forEach { it.join() }
            } finally {
                queue.close()
            }

            val allCapturedMs = SystemClock.elapsedRealtime() - startElapsedMs
            val finalCaptured = capturedCounter.get()
            if (savedCounter.get() < finalCaptured) {
                onState(
                    Burst30UiState(
                        active = true,
                        stopping = true,
                        capturedCount = finalCaptured,
                        savedCount = savedCounter.get(),
                        targetCount = targetCount,
                        savingPhase = true,
                        groupId = groupId
                    )
                )
            }
            // 等待已采帧全部落盘（松手或中断不丢任何已拍照片）
            saverJobs.awaitAll()
            val allSavedMs = SystemClock.elapsedRealtime() - startElapsedMs
            val finalSaved = savedCounter.get()

            onState(Burst30UiState())

            val avgInterval = if (intervalsMs.isNotEmpty()) {
                synchronized(intervalsMs) { intervalsMs.sum().toDouble() / intervalsMs.size }
            } else 0.0
            val stopReason = stopReasonRef.get()
            val metrics = Burst30Metrics(
                groupId = groupId,
                lensId = lensId,
                capturedCount = finalCaptured,
                savedCount = finalSaved,
                firstShotMs = firstShotMs.get().coerceAtLeast(0L),
                avgIntervalMs = avgInterval,
                allCapturedMs = allCapturedMs,
                allSavedMs = allSavedMs,
                stoppedEarly = stopReason.isNotEmpty() && finalCaptured < targetCount,
                stopReason = stopReason
            )
            CaptureTelemetry.recordBurst30(metrics)
            metrics
        }
    }

    /**
     * 在标准 JPEG `FFD8` 头部后无损注入 36 字节 EXIF APP1 Orientation 标签（耗时 <0.05ms），
     * 让高帧率 YUV 编码直出的连拍照片无需解码旋转即可在所有相册保持正确竖屏/横屏方向。
     */
    fun injectExifOrientation(jpeg: ByteArray, rotationDegrees: Int): ByteArray {
        val normRot = ((rotationDegrees % 360) + 360) % 360
        if (normRot == 0 || jpeg.size < 4 || jpeg[0] != 0xFF.toByte() || jpeg[1] != 0xD8.toByte()) {
            return jpeg
        }
        val orientationCode: Byte = when (normRot) {
            90 -> 6
            180 -> 3
            270 -> 8
            else -> 1
        }
        // APP1 (FF E1) + Len(34 = 0x0022) + "Exif\0\0" + TIFF BE "MM\0*\0\0\0\8" + 1 entry (0x0112 SHORT) + nextIFD=0
        val app1 = byteArrayOf(
            0xFF.toByte(), 0xE1.toByte(), 0x00, 0x22,
            0x45, 0x78, 0x69, 0x66, 0x00, 0x00,
            0x4D, 0x4D, 0x00, 0x2A, 0x00, 0x00, 0x00, 0x08,
            0x00, 0x01,
            0x01, 0x12, 0x00, 0x03, 0x00, 0x00, 0x00, 0x01,
            0x00, orientationCode, 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00
        )
        val out = ByteArray(jpeg.size + app1.size)
        out[0] = jpeg[0]
        out[1] = jpeg[1]
        System.arraycopy(app1, 0, out, 2, app1.size)
        System.arraycopy(jpeg, 2, out, 2 + app1.size, jpeg.size - 2)
        return out
    }
}

/** 只接受原生尺寸，组合不支持时回退到硬件 JPEG，绝不把预览截图当成 12.6MP。 */
internal fun fastBurstAnalysis(): ImageAnalysis = ImageAnalysis.Builder()
    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_NV21)
    .setResolutionSelector(
        ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
            .setResolutionStrategy(ResolutionStrategy(android.util.Size(4096, 3072), ResolutionStrategy.FALLBACK_RULE_NONE))
            .build()
    )
    .build()

class BurstYuvFrameGrabber(
    private val minIntervalMs: Long = 60L,
    private val jpegQuality: Int = 93
) {
    private val active = AtomicBoolean(false)
    private val lastGrabMs = AtomicLong(0L)
    private val inFlightEncodes = AtomicInteger(0)
    // 4096×3072 的 NV21 帧约占 18 MiB，复用三个缓冲区，不在热路径分配 U/V 副本。
    private val pool = java.util.concurrent.ArrayBlockingQueue<ByteArray>(3)
    private val execLock = Any()
    @Volatile
    private var encodeExecutor = newEncodeExecutor()

    private fun newEncodeExecutor() = Executors.newFixedThreadPool(2) { r ->
        Thread(r, "BurstYuvEnc").apply { isDaemon = true }
    }

    private fun ensureExecutor() = synchronized(execLock) {
        if (encodeExecutor.isShutdown || encodeExecutor.isTerminated) {
            encodeExecutor = newEncodeExecutor()
        }
        encodeExecutor
    }

    @Volatile
    private var channel: Channel<Burst30Controller.CapturedRawJpeg>? = null

    private val taps = java.util.concurrent.ConcurrentLinkedQueue<CompletableDeferred<Burst30Controller.CapturedRawJpeg>>()

    // 每次点按只取快门之后的下一帧，绝不复用连拍缓冲中的旧图。
    suspend fun captureTap(): Burst30Controller.CapturedRawJpeg? {
        val tap = CompletableDeferred<Burst30Controller.CapturedRawJpeg>()
        taps.add(tap)
        return try {
            withTimeoutOrNull(2200L) { tap.await() }
        } finally {
            taps.remove(tap)
            tap.cancel()
        }
    }

    fun startSession() {
        ensureExecutor()
        channel?.close()
        channel = Channel(capacity = 6)
        lastGrabMs.set(0L)
        active.set(true)
    }

    fun stopSession() {
        active.set(false)
        channel?.close()
        channel = null
    }

    suspend fun nextFrame(timeoutMs: Long = 1200L): Burst30Controller.CapturedRawJpeg? {
        val ch = channel ?: return null
        return withTimeoutOrNull(timeoutMs) {
            runCatching { ch.receive() }.getOrNull()
        }
    }

    fun onFrame(image: ImageProxy) {
        if (!active.get() && taps.isEmpty()) {
            image.close()
            return
        }
        val now = SystemClock.elapsedRealtime()
        val prev = lastGrabMs.get()
        if (now - prev < minIntervalMs || inFlightEncodes.get() >= 3) {
            image.close()
            return
        }
        if (!lastGrabMs.compareAndSet(prev, now)) {
            image.close()
            return
        }

        val w = image.width
        val h = image.height
        val rot = image.imageInfo.rotationDegrees
        val tap = taps.poll()
        val targetChannel = channel
        if (tap == null && targetChannel == null) return image.close()
        val nv21 = try {
            yuv420888ToNv21(image)
        } catch (e: Exception) {
            Log.w("Burst30", "提取 YUV 帧失败: ${e.message}")
            null
        } finally {
            image.close()
        }

        if (nv21 == null) {
            tap?.cancel()
            return
        }
        val exec = ensureExecutor()
        inFlightEncodes.incrementAndGet()
        try {
            exec.execute {
                try {
                    if (tap == null && channel !== targetChannel) return@execute
                    val baos = ByteArrayOutputStream(w * h / 4)
                    val ok = YuvImage(nv21, ImageFormat.NV21, w, h, null)
                        .compressToJpeg(Rect(0, 0, w, h), jpegQuality, baos)
                    if (ok) {
                        val rawJpeg = baos.toByteArray()
                        val orientedJpeg = Burst30Controller.injectExifOrientation(rawJpeg, rot)
                        val frame = Burst30Controller.CapturedRawJpeg(orientedJpeg, rot)
                        if (tap != null) tap.complete(frame) else targetChannel?.trySend(frame)
                    }
                } catch (e: Exception) {
                    Log.w("Burst30", "YUV 转 JPEG 失败: ${e.message}")
                } finally {
                    if (tap?.isActive == true) tap.cancel()
                    pool.offer(nv21)
                    inFlightEncodes.decrementAndGet()
                }
            }
        } catch (e: Exception) {
            inFlightEncodes.decrementAndGet()
            tap?.cancel()
            Log.w("Burst30", "提交 YUV 编码任务失败: ${e.message}")
        }
    }

    private fun yuv420888ToNv21(image: ImageProxy): ByteArray {
        val w = image.width
        val h = image.height
        val ySize = w * h
        val size = ySize + ySize / 2
        val nv21 = pool.poll()?.takeIf { it.size == size } ?: ByteArray(size)
        // CameraX OUTPUT_IMAGE_FORMAT_NV21 保证第三平面是交错的 VU。
        fun copyRows(plane: ImageProxy.PlaneProxy, rows: Int, offset: Int) {
            val buffer = plane.buffer.duplicate()
            val start = buffer.position()
            val length = rows * w
            if (plane.rowStride == w && buffer.remaining() >= length) {
                buffer.get(nv21, offset, length)
                return
            }
            for (row in 0 until rows) {
                buffer.position(start + row * plane.rowStride)
                val count = minOf(w, buffer.remaining())
                buffer.get(nv21, offset + row * w, count)
                if (count == w - 1 && offset > 0 && row == rows - 1) {
                    val u = image.planes[1].buffer
                    nv21[size - 1] = u.get(u.limit() - 1)
                } else check(count == w)
            }
        }
        copyRows(image.planes[0], h, 0)
        copyRows(image.planes[2], h / 2, ySize)
        return nv21
    }

    fun markUnbound() {
        while (true) (taps.poll() ?: break).cancel()
        pool.clear()
    }

    fun release() {
        stopSession()
        markUnbound()
        runCatching { encodeExecutor.shutdownNow() }
    }
}
