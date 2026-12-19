package com.example.mpfor200.imaging

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import com.example.mpfor200.camera.pipeline.Burst30Controller
import com.example.mpfor200.screens.saveJpegBytesReturningUri
import java.util.concurrent.atomic.AtomicBoolean
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.example.mpfor200.camera.pipeline.BurstYuvFrameGrabber
import com.example.mpfor200.camera.pipeline.fastBurstAnalysis
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** 在已授权的主摄上检查连续帧，读回测试照片并只清理本次创建的条目，不上传。 */
class FastBurstDeviceTest {
    @Test fun nativeBurstFrameSizeAndRate() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(ctx.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
        val provider = ProcessCameraProvider.getInstance(ctx).get(10, TimeUnit.SECONDS)
        val saved = java.util.concurrent.ConcurrentLinkedQueue<Uri>()
        val encoder = BurstYuvFrameGrabber()
        val executor = Executors.newSingleThreadExecutor()
        val analysis = fastBurstAnalysis()
        val preview = Preview.Builder().build()
        try {
            ActivityScenario.launch(ComponentActivity::class.java).use { activity ->
                activity.onActivity {
                    val surface = PreviewView(it)
                    it.setContentView(surface)
                    preview.surfaceProvider = surface.surfaceProvider
                    analysis.setAnalyzer(executor) { frame -> encoder.onFrame(frame) }
                    val lens = CameraSelector.DEFAULT_BACK_CAMERA
                    provider.bindToLifecycle(it, lens, preview, analysis)
                    Log.i("BurstProbe", "YUV=${analysis.resolutionInfo?.resolution}")
                }
                Thread.sleep(1200)
                val tap = runBlocking { checkNotNull(encoder.captureTap()) }
                val tapInfo = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(tap.bytes, 0, tap.bytes.size, tapInfo)
                assertEquals(4096, tapInfo.outWidth)
                assertEquals(3072, tapInfo.outHeight)
                encoder.startSession()
                val metrics = runBlocking {
                    Burst30Controller.runBurst(
                        ctx, "native-test", targetCount = 30, keepOriginal = false,
                        stopFlag = AtomicBoolean(false), captureNext = { encoder.nextFrame(1500) },
                        saveFrame = { frame ->
                            val uri = saveJpegBytesReturningUri(ctx, frame.jpegBytes,
                                "TEST_NATIVE_${frame.seq}", frame.capturedWallMs)
                            if (uri != null) saved.add(Uri.parse(uri))
                            uri != null
                        },
                        onState = {}
                    )
                }
                encoder.stopSession()
                Log.i("BurstProbe", "frames=${metrics.savedCount}, capture=${metrics.allCapturedMs}ms, saved=${metrics.allSavedMs}ms")
                assertEquals(30, metrics.savedCount)
                for (uri in saved) {
                    val info = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    ctx.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, info) }
                    assertEquals(4096, info.outWidth)
                    assertEquals(3072, info.outHeight)
                }
                activity.onActivity { provider.unbindAll() }
            }
        } finally {
            analysis.clearAnalyzer()
            executor.shutdown()
            encoder.release()
            saved.forEach { ctx.contentResolver.delete(it, null, null) }
        }
    }
}
