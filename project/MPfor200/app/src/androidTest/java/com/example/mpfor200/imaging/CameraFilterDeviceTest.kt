package com.example.mpfor200.imaging

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import com.example.mpfor200.camera.config.CameraUnifiedMode
import com.example.mpfor200.camera.pipeline.CloudCameraFilter
import com.example.mpfor200.camera.pipeline.MotionPhotoMuxer
import com.example.mpfor200.camera.pipeline.PortraitAperture
import com.example.mpfor200.camera.pipeline.PortraitDepth
import com.example.mpfor200.camera.pipeline.PortraitMatte
import com.example.mpfor200.camera.pipeline.PortraitPlane
import com.example.mpfor200.camera.pipeline.PortraitPoint
import com.example.mpfor200.camera.pipeline.PortraitSegmenter
import com.example.mpfor200.camera.fx.PortraitLivePreview
import com.example.mpfor200.camera.pipeline.photoDigest
import com.example.mpfor200.screens.saveJpegBytesReturningUri
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class CameraFilterDeviceTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    private fun jpeg(color: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(color)
        val buf = ByteArrayOutputStream()
        check(bitmap.compress(Bitmap.CompressFormat.JPEG, 96, buf))
        bitmap.recycle()
        return buf.toByteArray()
    }

    @Test fun portraitApertureKeepsSelectedPlaneSharpAndUsesBundledModel() = runBlocking {
        val width = 400
        val height = 300
        val matte = PortraitMatte(width, height, FloatArray(width * height) { if (it % width < width / 2) 1f else 0f })
        val person = matte.focus(PortraitPoint(.25f, .5f))
        val background = matte.focus(PortraitPoint(.75f, .5f))
        assertEquals(PortraitPlane.PERSON, person)
        assertEquals(PortraitPlane.BACKGROUND, background)
        val source = Bitmap.createBitmap(IntArray(width * height) {
            val x = it % width
            if (x < width / 2) Color.RED else if (x % 8 < 4) Color.BLACK else Color.WHITE
        }, width, height, Bitmap.Config.ARGB_8888)
        val strong = checkNotNull(PortraitDepth.overlay(source, matte, PortraitAperture.F14, person))
        val subtle = checkNotNull(PortraitDepth.overlay(source, matte, PortraitAperture.F40, person))
        val reversed = checkNotNull(PortraitDepth.overlay(source, matte, PortraitAperture.F14, background))
        try {
            assertEquals(0, Color.alpha(strong.getPixel(100, 120)))
            assertEquals(255, Color.alpha(strong.getPixel(230, 120)))
            assertEquals(0, Color.alpha(reversed.getPixel(280, 120)))
            assertEquals(255, Color.alpha(reversed.getPixel(100, 120)))
            fun softening(overlay: Bitmap) = (224 until 384).map { x ->
                val original = Color.red(source.getPixel(x, 120))
                val layer = overlay.getPixel(x, 120)
                kotlin.math.abs(Color.red(layer) - original) * (Color.alpha(layer) / 255.0)
            }.average()
            val mild = softening(subtle)
            assertTrue("f/4 retains background detail ($mild)", mild in 5.0..52.0)
            assertTrue(softening(strong) > mild * 1.65)
            val edge = strong.getPixel(203, 120)
            assertTrue(kotlin.math.abs(Color.red(edge) - Color.green(edge)) <= 1)
            assertNull(PortraitDepth.overlay(source, matte, PortraitAperture.F80, person))
            val blank = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GRAY) }
            try {
                val empty = PortraitSegmenter().use { it.detect(blank) }
                assertFalse(empty.hasPerson)
                assertNull(PortraitDepth.overlay(blank, empty, PortraitAperture.F14, person))
            } finally { blank.recycle() }
        } finally {
            listOf(strong, subtle, reversed, source).forEach { it.recycle() }
        }
    }

    @Test fun portraitBoundaryFollowsImageEdgesAndKeepsForegroundColorOutOfTheBlur() {
        val width = 360
        val height = 240
        val boundary = width / 2
        val matte = PortraitMatte(width, height, FloatArray(width * height) { i ->
            (.5f - (i % width + .5f - boundary) * .10f).coerceIn(0f, 1f)
        })
        val subject = Color.rgb(233, 98, 92)
        val source = Bitmap.createBitmap(IntArray(width * height) { i ->
            val x = i % width
            if (x < boundary) subject else if (x % 8 < 4) Color.BLACK else Color.rgb(82, 82, 82)
        }, width, height, Bitmap.Config.ARGB_8888)
        val raw = matte.alphaMask()
        val aligned = matte.alphaMask(source)
        val blurred = checkNotNull(PortraitDepth.overlay(source, matte, PortraitAperture.F14, PortraitPlane.PERSON))
        try {
            val row = height / 2
            assertTrue(Color.alpha(aligned.getPixel(boundary - 1, row)) > Color.alpha(raw.getPixel(boundary - 1, row)) + 10)
            assertTrue(Color.alpha(aligned.getPixel(boundary, row)) < Color.alpha(raw.getPixel(boundary, row)) - 8)
            assertEquals(0, Color.alpha(blurred.getPixel(boundary - 1, row)))
            assertTrue(Color.alpha(blurred.getPixel(boundary + 2, row)) < Color.alpha(blurred.getPixel(boundary + 8, row)))
            for (x in boundary until boundary + 10) {
                val pixel = blurred.getPixel(x, row)
                assertTrue("foreground color bled into background at x=$x", kotlin.math.abs(Color.red(pixel) - Color.green(pixel)) <= 2)
            }
        } finally {
            listOf(blurred, aligned, raw, source).forEach { it.recycle() }
        }
    }

    @Test fun fineHairAndFingerGapsUseTheColorsOnBothSidesOfTheContour() {
        val width = 432
        val height = 320
        val boundary = width / 2
        val hairX = boundary + 2
        val gapX = boundary - 3
        // 同一张粗蒙版漏掉一根发丝，并把窄指缝当成了手指。
        val matte = PortraitMatte(width, height, FloatArray(width * height) { i ->
            (.5f - (i % width + .5f - boundary) / 8f).coerceIn(0f, 1f)
        })
        val source = Bitmap.createBitmap(IntArray(width * height) { i ->
            val x = i % width
            val y = i / width
            val background = if (y % 2 == 0) Color.rgb(208, 208, 208) else Color.rgb(185, 185, 185)
            if (y < height / 2) {
                if (x < boundary || x == hairX) Color.rgb(38, 26, 19) else background
            } else {
                if (x < boundary && x != gapX) Color.rgb(200, 129, 93) else background
            }
        }, width, height, Bitmap.Config.ARGB_8888)
        val mask = matte.alphaMask(source)
        val blur = checkNotNull(PortraitDepth.overlay(source, matte, PortraitAperture.F14, PortraitPlane.PERSON))
        val reverse = checkNotNull(PortraitDepth.overlay(source, matte, PortraitAperture.F14, PortraitPlane.BACKGROUND))
        try {
            assertTrue(Color.alpha(mask.getPixel(hairX, 80)) > 200)
            assertTrue(Color.alpha(mask.getPixel(gapX, 240)) < 55)
            assertEquals(0, Color.alpha(blur.getPixel(hairX, 80)))
            assertEquals(0, Color.alpha(blur.getPixel(gapX - 1, 240)))
            val gap = blur.getPixel(gapX, 240)
            assertTrue(Color.alpha(gap) > 20)
            assertTrue(kotlin.math.abs(Color.red(gap) - Color.green(gap)) <= 3)
            assertEquals(0, Color.alpha(reverse.getPixel(gapX, 240)))
            assertTrue(Color.alpha(reverse.getPixel(hairX, 80)) > 20)
        } finally {
            listOf(reverse, blur, mask, source).forEach { it.recycle() }
        }
    }

    @Test fun movingPortraitPreviewUsesTheNewTextureWithTheSameMatte() {
        org.junit.Assume.assumeTrue(android.os.Build.VERSION.SDK_INT >= 33)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val ready = java.util.concurrent.CountDownLatch(1)
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        val matte = PortraitMatte(32, 32, FloatArray(32 * 32) { if (it % 32 < 16) 1f else 0f }).alphaMask()
        androidx.test.core.app.ActivityScenario.launch(androidx.activity.ComponentActivity::class.java).use { scenario ->
            lateinit var texture: android.view.TextureView
            lateinit var window: android.view.Window
            lateinit var effect: PortraitLivePreview
            scenario.onActivity { activity ->
                window = activity.window
                val root = android.widget.FrameLayout(activity)
                texture = android.view.TextureView(activity)
                texture.surfaceTextureListener = object : android.view.TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(surface: android.graphics.SurfaceTexture, width: Int, height: Int) {
                        ready.countDown()
                    }
                    override fun onSurfaceTextureSizeChanged(surface: android.graphics.SurfaceTexture, width: Int, height: Int) = Unit
                    override fun onSurfaceTextureDestroyed(surface: android.graphics.SurfaceTexture) = true
                    override fun onSurfaceTextureUpdated(surface: android.graphics.SurfaceTexture) = Unit
                }
                root.addView(texture, android.widget.FrameLayout.LayoutParams(-1, -1))
                activity.setContentView(root)
                effect = PortraitLivePreview(root)
            }
            assertTrue(ready.await(5, java.util.concurrent.TimeUnit.SECONDS))
            fun paint(color: Int, edge: Float) = scenario.onActivity {
                val canvas = checkNotNull(texture.lockCanvas())
                try {
                    canvas.drawColor(Color.BLACK)
                    val p = android.graphics.Paint().apply { this.color = color }
                    canvas.drawRect((canvas.width * edge).toInt().toFloat(), 0f, canvas.width.toFloat(), canvas.height.toFloat(), p)
                } finally { texture.unlockCanvasAndPost(canvas) }
            }
            fun awaitPixel(edge: Float, match: (Int) -> Boolean): Int {
                val image = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
                try {
                    val deadline = android.os.SystemClock.elapsedRealtime() + 5000L
                    var last = 0
                    while (android.os.SystemClock.elapsedRealtime() < deadline) {
                        instrumentation.waitForIdleSync()
                        val result = java.util.concurrent.ArrayBlockingQueue<Int>(1)
                        scenario.onActivity {
                            val origin = IntArray(2).also(texture::getLocationInWindow)
                            val x = origin[0] + (texture.width * edge).toInt() - 1
                            val y = origin[1] + texture.height / 2
                            android.view.PixelCopy.request(window, android.graphics.Rect(x, y, x + 1, y + 1),
                                image, { result.offer(it) }, main)
                        }
                        if (result.poll(2, java.util.concurrent.TimeUnit.SECONDS) == android.view.PixelCopy.SUCCESS) {
                            last = image.getPixel(0, 0)
                            if (match(last)) return last
                        }
                        android.os.SystemClock.sleep(40)
                    }
                    fail("Preview at $edge was ${last.toUInt().toString(16)}")
                    return last
                } finally { image.recycle() }
            }
            try {
                paint(Color.GREEN, .68f)
                scenario.onActivity { effect.show(matte, PortraitAperture.F14, PortraitPlane.PERSON, 1f) }
                awaitPixel(.68f) { Color.green(it) in 25..160 && Color.blue(it) < 4 }
                // 纹理移动并更换颜色，分割蒙版故意保持不动。
                paint(Color.BLUE, .78f)
                val full = awaitPixel(.78f) { Color.blue(it) in 25..160 && Color.green(it) < 4 }
                awaitPixel(.68f) { Color.blue(it) < 4 && Color.green(it) < 4 }
                scenario.onActivity { effect.show(matte, PortraitAperture.F14, PortraitPlane.PERSON, 1f, visibility = .5f) }
                awaitPixel(.78f) { Color.blue(it) in 8..(Color.blue(full) - 5) && Color.green(it) < 4 }
                scenario.onActivity { effect.show(matte, PortraitAperture.F14, PortraitPlane.PERSON, 1f, visibility = 0f) }
                awaitPixel(.78f) { Color.blue(it) < 4 }
            } finally { scenario.onActivity { effect.clear() } }
        }
        matte.recycle()
    }

    @Test fun portraitCloudReplyOnlyRetouchesPersonAndKeepsNativeSize() = runBlocking {
        val width = 600
        val height = 450
        fun scene(blue: Boolean): ByteArray {
            val bitmap = Bitmap.createBitmap(IntArray(width * height) { i ->
                val x = i % width
                val y = i / width
                val shade = when {
                    x in 210..211 -> 45 // 指缝中与肤色相近的暗背景，被粗蒙版误判为人物
                    (x / 12 + y / 12) % 2 == 0 -> 100
                    else -> 160
                }
                val skin = y < height / 2
                Color.rgb(shade + if (skin) 22 else 0, shade, shade - (if (skin) 15 else 0) + (if (blue) 24 else 0))
            }, width, height, Bitmap.Config.ARGB_8888)
            return ByteArrayOutputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.JPEG, 97, it))
                bitmap.recycle()
                it.toByteArray()
            }
        }
        val original = scene(false)
        val uri = Uri.parse(checkNotNull(saveJpegBytesReturningUri(ctx, original, "TEST_PORTRAIT")))
        val mask = PortraitMatte(40, 30, FloatArray(40 * 30) { if (it % 40 < 20) 1f else 0f })
        try {
            CloudCameraFilter.process(ctx, uri, null, { true }, photoDigest(original.inputStream()), portrait = mask) {
                scene(true)
            }
            val output = checkNotNull(ctx.contentResolver.openInputStream(uri)).use { BitmapFactory.decodeStream(it) }
            try {
                assertEquals(width, output.width)
                assertEquals(height, output.height)
                val near = output.getPixel(126, 126)
                val gap = output.getPixel(210, 126)
                val far = output.getPixel(426, 126)
                val clothing = output.getPixel(126, 330)
                assertTrue(Color.blue(near) - Color.green(near) >= 4)
                assertTrue(Color.green(gap) - Color.blue(gap) >= 8)
                assertTrue(Color.green(far) - Color.blue(far) >= 10)
                assertTrue(kotlin.math.abs(Color.blue(clothing) - Color.red(clothing)) <= 4)
            } finally { output.recycle() }
        } finally { ctx.contentResolver.delete(uri, null, null) }
    }

    @Test fun localEffectsAreVisibleDistinctAndPreserveDimensions() {
        val width = 360
        val height = 240
        val palette = intArrayOf(0xffa16a50.toInt(), 0xff56744e.toInt(), 0xff4d8db6.toInt(),
            0xffb0a35d.toInt(), 0xffd1c4bd.toInt(), 0xff655073.toInt())
        val pixels = IntArray(width * height) { i ->
            val x = i % width
            val y = i / width
            val hue = palette[x * palette.size / width]
            val gain = if (y < height * .62f) .12f + y / height.toFloat() * .66f else .94f + (y % 4) * .025f
            fun channel(shift: Int) = (((hue ushr shift and 255) * gain).toInt()).coerceAtMost(255)
            Color.rgb(channel(16), channel(8), channel(0))
        }
        val source = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        fun delta(a: IntArray, b: IntArray): Double = a.indices.sumOf { i ->
            (kotlin.math.abs(Color.red(a[i]) - Color.red(b[i])) +
                kotlin.math.abs(Color.green(a[i]) - Color.green(b[i])) +
                kotlin.math.abs(Color.blue(a[i]) - Color.blue(b[i]))) / 3.0
        } / a.size
        val hashes = mutableSetOf<Int>()
        try {
            for (look in CameraLook.options(false).drop(1)) {
                val start = android.os.SystemClock.elapsedRealtime()
                val local = CameraFilter.select(CameraUnifiedMode.PHOTO, look.id, false).applyLocal(source)
                assertEquals(width, local.width)
                assertEquals(height, local.height)
                val rendered = IntArray(pixels.size)
                local.getPixels(rendered, 0, width, 0, 0, width, height)
                val change = delta(pixels, rendered)
                android.util.Log.i("CameraLookTest", "${look.id}: MAE=${"%.2f".format(change)} ms=${android.os.SystemClock.elapsedRealtime() - start}")
                assertTrue("${look.id} visibly changes the sample", change >= 3.0)
                assertTrue("${look.id} produces its own pixels", hashes.add(rendered.contentHashCode()))
                if (look.id == "S17") assertTrue(rendered.all { Color.red(it) == Color.green(it) && Color.green(it) == Color.blue(it) })
                if (look.id == "P-02" || look.id == "S06") {
                    val same = CameraTone.render(source, look)
                    try { assertTrue(local.sameAs(same)) } finally { same.recycle() }
                }
                if (local !== source) local.recycle()
                assertSame(source, CameraFilter.select(CameraUnifiedMode.PHOTO, look.id, true).applyLocal(source))
                assertSame(source, CameraFilter.select(CameraUnifiedMode.FAST, look.id, false).applyLocal(source))
            }
            val light = CameraTone.render(source, CameraLook.at("P-02"), .6f)
            val strong = CameraTone.render(source, CameraLook.at("P-02"), 1.4f)
            fun change(bitmap: Bitmap): Double {
                val rendered = IntArray(pixels.size)
                bitmap.getPixels(rendered, 0, width, 0, 0, width, height)
                return delta(pixels, rendered)
            }
            assertTrue(change(strong) > change(light) * 1.35)
            light.recycle()
            strong.recycle()
        } finally {
            source.recycle()
        }
    }

    @Test fun filterPreservesNativeCameraOutput() {
        val width = 4096
        val height = 3072
        val source = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(source)
        val paint = android.graphics.Paint().apply {
            shader = android.graphics.LinearGradient(0f, 0f, width.toFloat(), height.toFloat(),
                intArrayOf(0xff283b4d.toInt(), 0xff819578.toInt(), 0xffd8b4a0.toInt()), null,
                android.graphics.Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        try {
            val start = android.os.SystemClock.elapsedRealtime()
            val result = CameraFilter.select(CameraUnifiedMode.PHOTO, "P-02", false).applyLocal(source)
            try {
                assertEquals(width, result.width)
                assertEquals(height, result.height)
                assertFalse(result.sameAs(source))
                android.util.Log.i("CameraLookTest", "4096x3072 P-02 rendering: ${android.os.SystemClock.elapsedRealtime() - start} ms")
            } finally {
                if (result !== source) result.recycle()
            }
        } finally {
            source.recycle()
        }
    }

    @Test fun previewGradesLiveTextureAndClearsWithoutReplacingItsFrame() {
        val resolver = InstrumentationRegistry.getInstrumentation()
        val painted = java.util.concurrent.CountDownLatch(1)
        val sourceColor = Color.rgb(183, 106, 55)
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        androidx.test.core.app.ActivityScenario.launch(androidx.activity.ComponentActivity::class.java).use { scenario ->
            lateinit var texture: android.view.TextureView
            lateinit var window: android.view.Window
            lateinit var binding: com.example.mpfor200.camera.fx.CameraFilterPreview
            scenario.onActivity { activity ->
                window = activity.window
                val group = android.widget.FrameLayout(activity)
                texture = android.view.TextureView(activity)
                group.addView(texture, android.widget.FrameLayout.LayoutParams(-1, -1))
                texture.surfaceTextureListener = object : android.view.TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(surface: android.graphics.SurfaceTexture, width: Int, height: Int) {
                        val canvas = texture.lockCanvas() ?: return
                        try { canvas.drawColor(sourceColor) } finally { texture.unlockCanvasAndPost(canvas) }
                        painted.countDown()
                    }
                    override fun onSurfaceTextureSizeChanged(surface: android.graphics.SurfaceTexture, width: Int, height: Int) = Unit
                    override fun onSurfaceTextureDestroyed(surface: android.graphics.SurfaceTexture) = true
                    override fun onSurfaceTextureUpdated(surface: android.graphics.SurfaceTexture) = Unit
                }
                activity.setContentView(group)
                binding = com.example.mpfor200.camera.fx.CameraFilterPreview(group)
            }
            try {
                assertTrue(painted.await(5, java.util.concurrent.TimeUnit.SECONDS))
                fun sample(): Int? {
                    val out = Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888)
                    try {
                        val status = java.util.concurrent.ArrayBlockingQueue<Int>(1)
                        scenario.onActivity {
                            val position = IntArray(2).also(texture::getLocationInWindow)
                            val x = position[0] + texture.width / 2
                            val y = position[1] + texture.height / 2
                            android.view.PixelCopy.request(window, android.graphics.Rect(x - 10, y - 10, x + 10, y + 10),
                                out, { status.offer(it) }, main)
                        }
                        return if (status.poll(2, java.util.concurrent.TimeUnit.SECONDS) == android.view.PixelCopy.SUCCESS)
                            out.getPixel(10, 10) else null
                    } finally {
                        out.recycle()
                    }
                }
                fun awaitColor(label: String, ok: (Int) -> Boolean) {
                    val deadline = android.os.SystemClock.elapsedRealtime() + 5_000
                    var last: Int? = null
                    while (android.os.SystemClock.elapsedRealtime() < deadline) {
                        resolver.waitForIdleSync()
                        last = sample()
                        if (last != null && ok(last)) return
                        android.os.SystemClock.sleep(70)
                    }
                    fail("Texture $label color was ${last?.toUInt()?.toString(16)}")
                }
                fun warm(color: Int) = Color.red(color) > Color.blue(color) + 50
                awaitColor("original", ::warm)
                val gray = CameraTone.buildPreview(CameraLook.at("S17"), 1f)
                scenario.onActivity { binding.show(gray) }
                awaitColor("graded") {
                    kotlin.math.abs(Color.red(it) - Color.blue(it)) < 6 &&
                        kotlin.math.abs(Color.green(it) - Color.blue(it)) < 6 && Color.green(it) in 40..220
                }
                scenario.onActivity { binding.show(null) }
                awaitColor("restored", ::warm)
            } finally {
                scenario.onActivity { binding.dispose() }
            }
        }
    }

    @Test fun cloudBacklightSkipsNormalPicturesBeforeSending() = runBlocking {
        val original = jpeg(0xffa0a0a0.toInt())
        val uri = Uri.parse(checkNotNull(saveJpegBytesReturningUri(ctx, original, "TEST_BACKLIGHT")))
        try {
            var requested = false
            val outcome = runCatching {
                CloudCameraFilter.process(ctx, uri, null, { true }, look = CameraLook.at("P-11")) {
                    requested = true
                    original
                }
            }
            assertFalse(requested)
            assertTrue(outcome.isFailure)
            assertArrayEquals(original, ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() })
        } finally {
            ctx.contentResolver.delete(uri, null, null)
        }
    }

    @Test fun cloudTonalFilterKeepsOriginalResolutionAndRejectsInsertedObjects() = runBlocking {
        fun scene(width: Int, height: Int, blue: Boolean, inserted: Boolean = false): ByteArray {
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bitmap)
            canvas.drawColor(if (blue) 0xff233958.toInt() else 0xff736658.toInt())
            val paint = android.graphics.Paint().apply { color = if (blue) 0xffabc2da.toInt() else 0xffe6d4bb.toInt() }
            canvas.drawRect(width * .08f, height * .14f, width * .4f, height * .83f, paint)
            canvas.drawRect(width * .46f, height * .2f, width * .58f, height * .74f, paint)
            if (inserted) {
                paint.color = Color.WHITE
                canvas.drawCircle(width * .79f, height * .73f, width * .083f, paint)
            }
            return ByteArrayOutputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it))
                bitmap.recycle()
                it.toByteArray()
            }
        }
        val source = scene(1200, 900, blue = false)
        val uri = Uri.parse(checkNotNull(saveJpegBytesReturningUri(ctx, source, "TEST_PRESERVE")))
        fun read() = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
        try {
            val rejected = runCatching {
                CloudCameraFilter.process(ctx, uri, null, { true }, look = CameraLook.at("P-10")) {
                    scene(600, 450, blue = true, inserted = true)
                }
            }
            assertTrue(rejected.isFailure)
            assertArrayEquals(source, read())
            CloudCameraFilter.process(ctx, uri, null, { true }, look = CameraLook.at("P-10")) {
                scene(600, 450, blue = true)
            }
            val bytes = read()
            val output = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            try {
                assertEquals(1200, output.width)
                assertEquals(900, output.height)
                assertTrue(Color.blue(output.getPixel(1100, 100)) > Color.red(output.getPixel(1100, 100)) + 25)
            } finally {
                output.recycle()
            }
        } finally {
            ctx.contentResolver.delete(uri, null, null)
        }
    }

    @Test fun successfulReplyReplacesOnlyTheOriginalAndRejectsDamagedOrStaleReplies() = runBlocking {
        val original = jpeg(Color.RED)
        val uri = Uri.parse(checkNotNull(saveJpegBytesReturningUri(ctx, original, "TEST_FILTER")))
        fun read() = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
        try {
            val result = jpeg(Color.BLUE)
            for (authorized in listOf(false, true)) {
                val failure = runCatching {
                    CloudCameraFilter.process(ctx, uri, null, { authorized }) {
                        if (!authorized) result else result.copyOf(1300)
                    }
                }
                assertTrue(failure.isFailure)
                assertArrayEquals(original, read())
            }
            CloudCameraFilter.process(ctx, uri, null, { true }) { file ->
                val reference = BitmapFactory.decodeFile(file.path)
                assertTrue(Color.red(reference.getPixel(10, 10)) > 240)
                reference.recycle()
                result
            }
            val blue = read()
            val decoded = BitmapFactory.decodeByteArray(blue, 0, blue.size)
            assertTrue(Color.blue(decoded.getPixel(10, 10)) > 240)
            decoded.recycle()
            val modified = jpeg(Color.GREEN)
            val stale = runCatching {
                CloudCameraFilter.process(ctx, uri, null, { true }) {
                    ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(modified) }
                    result
                }
            }
            assertTrue(stale.isFailure)
            assertArrayEquals(modified, read())
        } finally {
            ctx.contentResolver.delete(uri, null, null)
        }
    }

    @Test fun nightPolishKeepsOriginalDimensionsAndRejectsDifferentStructure() = runBlocking {
        fun patterned(w: Int, h: Int, blue: Boolean): ByteArray {
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bitmap)
            canvas.drawColor(if (blue) 0xff1c3d66.toInt() else 0xff625341.toInt())
            val paint = android.graphics.Paint().apply { color = if (blue) 0xff689ada.toInt() else 0xffccb997.toInt() }
            val top = .18f
            canvas.drawRect(w * .24f, h * top, w * .53f, h * (top + .22f), paint)
            canvas.drawRect(w * .69f, h * .25f, w * .78f, h * .79f, paint)
            return ByteArrayOutputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it))
                bitmap.recycle()
                it.toByteArray()
            }
        }
        val base = patterned(1200, 900, blue = false)
        val uri = Uri.parse(checkNotNull(saveJpegBytesReturningUri(ctx, base, "TEST_BLUE_HOUR")))
        fun read() = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
        try {
            val hash = photoDigest(base.inputStream())
            assertTrue(runCatching {
                CloudCameraFilter.process(ctx, uri, null, { true }, ByteArray(32)) {
                    error("Pending night polish must never upload a changed photo")
                }
            }.isFailure)
            assertArrayEquals(base, read())
            assertTrue(runCatching {
                // 模拟模型丢失全部结构，不能改变原片。
                val different = Bitmap.createBitmap(600, 450, Bitmap.Config.ARGB_8888)
                different.eraseColor(Color.DKGRAY)
                val moved = ByteArrayOutputStream().use {
                    different.compress(Bitmap.CompressFormat.JPEG, 94, it)
                    different.recycle()
                    it.toByteArray()
                }
                CloudCameraFilter.process(ctx, uri, null, { true }, hash) { moved }
            }.isFailure)
            assertArrayEquals(base, read())
            CloudCameraFilter.process(ctx, uri, null, { true }, hash) { patterned(600, 450, blue = true) }
            val output = read()
            val merged = BitmapFactory.decodeByteArray(output, 0, output.size)
            try {
                assertEquals(1200, merged.width)
                assertEquals(900, merged.height)
                val shadow = merged.getPixel(75, 75)
                assertTrue(Color.blue(shadow) > Color.red(shadow) + 36)
            } finally {
                merged.recycle()
            }
        } finally {
            ctx.contentResolver.delete(uri, null, null)
        }
    }

    @Test fun motionVideoSurvivesCoverReplacement() = runBlocking {
        val video = ByteArray(8192) { it.toByte() }
        val source = MotionPhotoMuxer.buildMotionPhotoBytes(jpeg(Color.RED), video, 2000L)
        val uri = Uri.parse(checkNotNull(saveJpegBytesReturningUri(ctx, source, "TEST_MOTION")))
        try {
            CloudCameraFilter.process(ctx, uri, CloudCameraFilter.Motion(video.size, 2000L), { true }) {
                assertTrue(it.length() < video.size)
                jpeg(Color.BLUE)
            }
            val bytes = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            assertArrayEquals(video, bytes.copyOfRange(bytes.size - video.size, bytes.size))
        } finally {
            ctx.contentResolver.delete(uri, null, null)
        }
    }
}
