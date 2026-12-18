package com.example.mpfor200.imaging

import android.Manifest
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaExtractor
import com.example.mpfor200.camera.config.AspectRatioSpec
import com.example.mpfor200.camera.pipeline.LiveFrameRingBuffer
import com.example.mpfor200.camera.pipeline.LinearRawImage
import com.example.mpfor200.camera.pipeline.UltraHdrPipeline
import com.example.mpfor200.camera.pipeline.MertensPyramidFusion
import com.example.mpfor200.camera.pipeline.MotionPhotoMuxer
import androidx.compose.ui.graphics.asAndroidBitmap
import com.example.mpfor200.imaging.pose.PoseBookmarks
import com.example.mpfor200.imaging.pose.PoseLibrary
import com.example.mpfor200.imaging.pose.PosePreset
import com.example.mpfor200.imaging.pose.PoseView
import com.example.mpfor200.imaging.pose.PreviewPoseDetector
import com.example.mpfor200.imaging.pose.referenceImage
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CompositionDeviceTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun burstFrameUsesOnlyTheZoomedPreviewAreaAndKeepsOutputDimensions() {
        val file = java.io.File.createTempFile("test_burst_", ".jpg", ctx.cacheDir)
        try {
            val image = android.graphics.Bitmap.createBitmap(320, 240, android.graphics.Bitmap.Config.ARGB_8888)
            image.eraseColor(android.graphics.Color.RED)
            android.graphics.Canvas(image).drawRect(80f, 60f, 240f, 180f, android.graphics.Paint().apply {
                color = android.graphics.Color.GREEN
            })
            file.outputStream().use {
                assertTrue(image.compress(android.graphics.Bitmap.CompressFormat.JPEG, 99, it))
            }
            image.recycle()
            assertArrayEquals(file.readBytes(), burstFrameBytes(file, 1f))

            // 竖幅照片不能因编码而丢失旋转信息。
            android.media.ExifInterface(file.absolutePath).apply {
                setAttribute(android.media.ExifInterface.TAG_ORIENTATION, "6")
                saveAttributes()
            }
            val bytes = burstFrameBytes(file, 2f)
            val frame = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            assertEquals(240, frame.width)
            assertEquals(320, frame.height)
            for (x in listOf(12, 120, 228)) for (y in listOf(12, 160, 308)) {
                assertTrue(android.graphics.Color.green(frame.getPixel(x, y)) > 210)
            }
            frame.recycle()
            val squareBytes = burstFrameBytes(file, 2f, AspectRatioSpec.RATIO_1_1, PhotoStyle.DARK)
            val square = BitmapFactory.decodeByteArray(squareBytes, 0, squareBytes.size)
            assertEquals(240, square.width)
            assertEquals(240, square.height)
            assertTrue(Color.green(square.getPixel(120, 120)) > Color.red(square.getPixel(120, 120)))
            square.recycle()
        } finally {
            file.delete()
        }
    }

    @Test fun softwareHdrGainmapUsesSameZoomAndAspectAsTheImage() {
        assumeTrue(android.os.Build.VERSION.SDK_INT >= 34)
        val plane = FloatArray(240 * 320) { i -> if (i % 240 in 104..135) 1.5f else 0.2f }
        val raw = LinearRawImage(240, 320, plane, plane, plane)
        val target = Bitmap.createBitmap(240, 240, Bitmap.Config.ARGB_8888)
        try {
            assertTrue(UltraHdrPipeline.attachRawSoftwareGainmapIfSupported(target, raw,
                digitalZoom = 2f, aspectSpec = AspectRatioSpec.RATIO_1_1))
            val map = requireNotNull(target.gainmap).gainmapContents
            assertEquals(60, map.width)
            assertEquals(60, map.height)
            assertTrue(Color.red(map.getPixel(30, 30)) > 200)
            assertTrue(Color.red(map.getPixel(3, 30)) < 10)
        } finally {
            target.recycle()
        }
    }

    @Test fun rawDetailRestorationCoversTheLastPartialStripe() {
        assumeTrue(Runtime.getRuntime().maxMemory() >= 384L * 1024 * 1024)
        val ref = Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888)
        ref.eraseColor(Color.GRAY)
        val raw = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)
        raw.eraseColor(Color.rgb(42, 42, 42))
        val out = MertensPyramidFusion.restoreReferenceDetail(raw, ref, naturalAnchor = true)
        assertEquals(800, out.width)
        assertEquals(600, out.height)
        assertTrue(Color.green(out.getPixel(20, 599)) > 60)
        assertEquals(out.getPixel(20, 1), out.getPixel(20, 599))
        ref.recycle()
        out.recycle()
    }

    @Test fun liveClipKeepsBothSidesOfShutterAndActualFrameTimes() {
        val buffer = LiveFrameRingBuffer()
        val bitmap = Bitmap.createBitmap(320, 240, Bitmap.Config.ARGB_8888)
        val video = java.io.File.createTempFile("live_test_", ".mp4", ctx.cacheDir)
        val extractor = MediaExtractor()
        try {
            fun addFrame(ms: Long) {
                bitmap.eraseColor(Color.rgb((ms / 20L).toInt(), 64, 128))
                buffer.pushBitmap(bitmap, ms)
            }
            for (ms in 400L..2000L step 100) addFrame(ms)
            val before = buffer.snapshot(500L, 2000L)
            for (ms in 2100L..3500L step 100) addFrame(ms)
            val clip = before + buffer.snapshot(2001L, 3500L)
            assertEquals(31, clip.size)
            assertEquals(1, clip.count { it.timestampMs == 2000L })
            val data = requireNotNull(MotionPhotoMuxer.encodeFramesToMp4(clip, null, video, fps = 14))
            video.writeBytes(data)
            extractor.setDataSource(video.absolutePath)
            extractor.selectTrack(0)
            val timestamps = mutableListOf<Long>()
            do {
                timestamps += extractor.sampleTime
            } while (extractor.advance())
            assertEquals(31, timestamps.size)
            assertEquals(3_000_000L, timestamps.last() - timestamps.first())
            buffer.clear()
            assertTrue(buffer.snapshot().isEmpty())
        } finally {
            extractor.release()
            video.delete()
            bitmap.recycle()
        }
    }

    @Test fun poseCanBeSavedAndRenderedWithoutCamera() {
        val preset = PosePreset(PoseLibrary.all.first(), PoseView.FRONT, true)
        val bookmarks = PoseBookmarks(ctx)
        val existing = bookmarks.load()
        try {
            if (preset !in existing) bookmarks.toggle(preset)
            assertTrue(preset in PoseBookmarks(ctx).load())
            for (depth in listOf(true, false)) {
                val bitmap = preset.referenceImage(384, 512, depth).asAndroidBitmap()
                val background = if (depth) android.graphics.Color.BLACK else android.graphics.Color.WHITE
                assertEquals(384, bitmap.width)
                assertEquals(512, bitmap.height)
                assertEquals(background, bitmap.getPixel(0, 0))
                val pixels = IntArray(bitmap.width * bitmap.height)
                bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                assertTrue(pixels.count { it != background } > 500)
                bitmap.recycle()
            }
        } finally {
            if (preset !in existing && preset in bookmarks.load()) bookmarks.toggle(preset)
            assertEquals(existing, bookmarks.load())
        }
    }

    @Test fun onDevicePoseModelRecognizesPersonAndRecommendsFromDetectedJoints() {
        // Google MediaPipe 测试照片，仅装入测试包。https://storage.googleapis.com/mediapipe-assets/pose.jpg
        val image = InstrumentationRegistry.getInstrumentation().context.assets.open("mediapipe-pose.jpg")
            .use { BitmapFactory.decodeStream(it) }
        try {
            PreviewPoseDetector().use { detector ->
                val body = checkNotNull(detector.detect(image)) { "未识别出样本人物" }
                assertTrue(body.points.size >= 10)
                assertNotNull(body.target.body)
                val preview = android.graphics.Bitmap.createScaledBitmap(image, 320, 213, true)
                val pixels = IntArray(preview.width * preview.height)
                preview.getPixels(pixels, 0, preview.width, 0, 0, preview.width, preview.height)
                val guide = CompositionGuide(1f, 8f, true, false)
                var state = GuideState()
                repeat(18) { i -> state = guide.analyze(pixels, preview.width, preview.height, 100L * i, body = body) }
                assertTrue(state.recommendation!!.matched)
                assertFalse(state.recommendation!!.preset.pose.upperOnly)
                assertEquals(GuideStage.PLACING, state.stage)
                assertNotNull(state.scene)
                assertNull(state.marker)
                assertNull(state.plan)
                assertEquals(1f, state.captureZoom(1f, 1f), 0f)
                val review = CompositionGuide(1f, 8f, true, true)
                repeat(12) { state = review.analyze(pixels, preview.width, preview.height, 100L * it, body = body) }
                val request = checkNotNull(state.review).requestBody()
                assertEquals("portrait", request.mode)
                assertTrue(request.pose_options.isNotEmpty())
                assertNull(request.client_crop)
                Log.i("CompositionTest", "sample joints=${body.points.size} pose=${request.pose_options.first()}")
                preview.recycle()
            }
        } finally {
            image.recycle()
        }
    }

    @Test fun localCameraStreamCanStopAndResumeWithoutUploadingFrames() {
        assumeTrue(ctx.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
        val executor = Executors.newSingleThreadExecutor()
        val frames = LinkedBlockingQueue<GuideState>()
        val analyzer = CompositionFrameAnalyzer { frames.offer(it) }
        val provider = ProcessCameraProvider.getInstance(ctx).get(10, TimeUnit.SECONDS)
        val analysis = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
        try {
            ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
                scenario.onActivity {
                    analysis.setAnalyzer(executor, analyzer)
                    provider.bindToLifecycle(it, CameraSelector.DEFAULT_BACK_CAMERA, analysis)
                }
                repeat(2) { pass ->
                    scenario.onActivity { analyzer.start(1f, 8f, pass != 0, allowCloud = false) }
                    val results = List(15) {
                        checkNotNull(frames.poll(6, TimeUnit.SECONDS)) { "相机没有返回预览分析帧" }
                    }
                    assertTrue(results.all { it.report != null && it.review == null && it.plan?.cloud != true })
                    assertTrue(results.all { it.report!!.height == 320 && it.report.width in 238..242 })
                    Log.i("CompositionTest", "frames=${results.size} ms=${results.last().frameTime - results.first().frameTime} stages=${results.map { it.stage }.distinct()}")
                    scenario.onActivity {
                        analyzer.stop()
                        frames.clear()
                    }
                    assertNull(frames.poll(350, TimeUnit.MILLISECONDS))
                }
                scenario.onActivity { provider.unbind(analysis) }
            }
        } finally {
            analyzer.stop()
            analysis.clearAnalyzer()
            executor.execute { analyzer.release() }
            executor.shutdown()
        }
    }

    @Test fun deterministicStreamAndCloudThumbnailOnDevice() {
        val w = 240
        val h = 320
        val pixels = IntArray(w * h) { i ->
            when {
                i % w in 101..123 && i / w in 132..155 -> 0xffbd8416.toInt()
                i % w in 98..142 && i / w in 132..184 -> 0xffeddfb9.toInt()
                else -> 0xff282828.toInt()
            }
        }
        val cloud = CompositionGuide(1f, 8f, false, true)
        val pending = (1..10).map { cloud.analyze(pixels, w, h, it * 100L) }.last().review!!
        val body = pending.requestBody()
        val jpeg = Base64.decode(body.image_b64, Base64.NO_WRAP)
        val image = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
        assertEquals(w, image.width)
        assertEquals(h, image.height)
        image.recycle()
        assertEquals("balanced", body.prefer)
        assertTrue(body.pose_deltas.isEmpty())
        assertEquals(pending.report.framing!!.width, body.client_crop!![2], 0.0001f)
        val local = CompositionGuide(1f, 8f, false, false)
        val times = (1..75).map { i ->
            val start = SystemClock.elapsedRealtimeNanos()
            val state = local.analyze(pixels, w, h, i * 100L)
            if (i > 12) assertEquals(GuideStage.ALIGNED, state.stage)
            (SystemClock.elapsedRealtimeNanos() - start) / 1_000_000f
        }.drop(12).sorted()
        Log.i("CompositionTest", "steady medianMs=${times[times.size / 2]} p95Ms=${times[(times.size * 0.95f).toInt()]}")
    }
}
