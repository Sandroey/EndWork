package com.example.mpfor200.screens.vision

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.util.Log
import android.view.ViewGroup
import androidx.camera.view.PreviewView
import androidx.core.view.descendants
import com.example.mpfor200.screens.CameraAiMotion
import com.example.mpfor200.screens.CameraShutterRowV2
import androidx.activity.ComponentActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import com.example.mpfor200.screens.CameraModeCarouselV2
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.example.mpfor200.camera.config.AspectRatioSpec
import com.example.mpfor200.camera.config.CameraUnifiedMode
import com.example.mpfor200.screens.CameraScreen
import com.example.mpfor200.server.ApiClient
import com.example.mpfor200.tools.SettingsManager
import com.example.mpfor200.ui.theme.AppTheme
import com.example.mpfor200.ui.theme.NegativeSpaceTheme
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import java.io.File
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class VisionDeviceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val inst = InstrumentationRegistry.getInstrumentation()
    private fun sample() = inst.context.assets.open("mediapipe-pose.jpg").use {
        requireNotNull(BitmapFactory.decodeStream(it))
    }

    private fun words(): Bitmap {
        val bitmap = Bitmap.createBitmap(960, 960, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 96f
            color = Color.BLACK
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("留白相机", 480f, 422f, paint)
        canvas.drawText("Camera 2026", 480f, 565f, paint)
        return bitmap
    }

    private fun save(tag: String, name: String) {
        if (InstrumentationRegistry.getArguments().getString("visionPreview") != "true") return
        val image = compose.onNodeWithTag(tag, useUnmergedTree = true).captureToImage().asAndroidBitmap()
        val thumb = Bitmap.createScaledBitmap(image, 430, image.height * 430 / image.width, true)
        File(inst.targetContext.cacheDir, "vision-$name.png").outputStream().use {
            thumb.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun codeImage(): Bitmap {
        val left = listOf("0001101", "0011001", "0010011", "0111101", "0100011",
            "0110001", "0101111", "0111011", "0110111", "0001011")
        val digits = "4006381333931"
        val pattern = buildString {
            append("101")
            for ((i, p) in "LGLLGG".withIndex()) {
                val l = left[digits[i + 1].digitToInt()]
                append(if (p == 'L') l else l.reversed().map { if (it == '1') '0' else '1' }.joinToString(""))
            }
            append("01010")
            for (c in digits.takeLast(6)) append(left[c.digitToInt()].map { if (it == '1') '0' else '1' }.joinToString(""))
            append("101")
        }
        val bitmap = Bitmap.createBitmap(760, 460, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        val paint = Paint().apply { color = Color.BLACK }
        pattern.forEachIndexed { i, digit ->
            if (digit == '1') canvas.drawRect(96f + 6 * i, 70f, 102f + 6 * i, 390f, paint)
        }
        return bitmap
    }

    @Test fun barcodeReadsStandardEan13() {
        val digits = "4006381333931"
        val bitmap = codeImage()
        val hit = VisionDetector(VisionTool.Barcode).use { it.process(bitmap) }
        assertEquals(digits, hit?.text)
        assertEquals("EAN-13", hit?.title)
        assertNull(hit?.url)
        assertEquals(1, hit?.boxes?.size)
    }

    @Test fun sceneLabelsAreReal() {
        val photo = sample()
        val result = VisionDetector(VisionTool.Labels).use { it.process(photo) }
        Log.i("VisionFixture", "label fixture: " + result?.text?.replace('\n', ' '))
        assertTrue(result?.text?.contains('%') == true)
        assertTrue(result?.text?.lineSequence()?.all { line -> line.any { it in '一'..'鿿' } } == true)
    }

    @Test fun detectsFaceAndTriangleMesh() {
        // Google MediaPipe 正面人像测试图，仅用于 androidTest。
        // https://storage.googleapis.com/mediapipe-assets/portrait.jpg
        val head = inst.context.assets.open("mediapipe-portrait.jpg").use {
            requireNotNull(BitmapFactory.decodeStream(it))
        }
        val face = VisionDetector(VisionTool.Face).use { it.process(head) }
        assertTrue("人脸检测", face?.boxes?.isNotEmpty() == true)
        val mesh = VisionDetector(VisionTool.Mesh).use { it.process(head) }
        assertEquals(468, mesh?.points?.size)
        assertTrue(mesh!!.edges.size > 1000 && mesh.edges.size % 2 == 0)
        compose.setContent {
            Box(Modifier.width(320.dp).aspectRatio(head.width.toFloat() / head.height).testTag("meshFixture")) {
                Image(head.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                VisionMarks(mesh, AspectRatioSpec.FULL, true)
            }
        }
        save("meshFixture", "mesh")
    }

    @Test fun digitalZoomSamplesOnlyVisibleArea() {
        val source = Bitmap.createBitmap(600, 800, Bitmap.Config.ARGB_8888)
        source.eraseColor(Color.RED)
        Canvas(source).drawRect(150f, 250f, 450f, 550f, Paint().apply { color = Color.BLUE })
        val result = sampleVisionFrame(source, 2f, AspectRatioSpec.RATIO_1_1, 240)
        assertEquals(240, result.width)
        assertEquals(240, result.height)
        assertEquals(Color.BLUE, result.getPixel(2, 2))
        assertEquals(Color.BLUE, result.getPixel(238, 238))
        result.recycle()
        assertFalse(source.isRecycled)
    }

    @Test fun cameraAndPortraitSupplyFramesWithoutTouchingTheShutter() {
        if (InstrumentationRegistry.getArguments().getString("livePreview") != "true") return
        val offline = ApiClient.offlineCheck
        val enabled = SettingsManager.aiCoachEnabled
        try {
            ApiClient.offlineCheck = { true }
            SettingsManager.aiCoachEnabled = false
            compose.setContent { NegativeSpaceTheme { CameraScreen(PaddingValues()) } }
            fun awaitPreview() {
                compose.waitUntil(16000) {
                    compose.runOnUiThread {
                        val root = compose.activity.window.decorView as ViewGroup
                        root.descendants.filterIsInstance<PreviewView>().any {
                            it.previewStreamState.value == PreviewView.StreamState.STREAMING
                        }
                    }
                }
            }
            fun awaitLens(name: String) {
                compose.waitUntil(16000) {
                    compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription))
                        .fetchSemanticsNodes().any {
                            it.config[SemanticsProperties.StateDescription].startsWith(name + " ")
                        } && compose.onAllNodes(hasContentDescription("反转镜头") and hasClickAction())
                        .fetchSemanticsNodes().isNotEmpty()
                }
                awaitPreview()
                compose.onNodeWithContentDescription("拍摄").assertIsDisplayed()
                compose.onNodeWithText("识别").assertDoesNotExist()
            }
            awaitLens("主摄")
            compose.onNodeWithContentDescription("反转镜头").performClick()
            awaitLens("前置")
            compose.onNodeWithText("人像").performClick()
            compose.waitUntil(15000) { compose.onAllNodes(hasStateDescription("前置 · 模拟光圈")).fetchSemanticsNodes().isNotEmpty() }
            awaitPreview()
            compose.onNodeWithTag("portraitFocal").assertIsDisplayed()
            compose.onNodeWithContentDescription("反转镜头").performClick()
            compose.waitUntil(15000) { compose.onAllNodes(hasStateDescription("主摄 · 模拟光圈")).fetchSemanticsNodes().isNotEmpty() }
            awaitPreview()
            compose.onNodeWithText("拍照").performClick()
            awaitLens("主摄")
            compose.onNodeWithTag("cameraModeList").performScrollToKey("more")
            if (compose.onAllNodesWithTag("cameraParameters").fetchSemanticsNodes().isEmpty()) {
                compose.onNodeWithText("更多").performClick()
            }
            compose.waitUntil(5000) { compose.onAllNodesWithText("自动识别").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("拍摄参数").assertIsDisplayed()
            compose.onNodeWithText("网格").assertIsDisplayed()
            save("cameraParameters", "more")
            compose.onNodeWithContentDescription("关闭更多").performClick()
            awaitLens("主摄")
            compose.onNodeWithText("拍照").assertIsSelected()

        } finally {
            SettingsManager.aiCoachEnabled = enabled
            ApiClient.offlineCheck = offline
        }
    }

    private fun showFixture(input: Bitmap, front: Boolean, portrait: Boolean = false, check: () -> Unit) {
        val feed = VisionFeed()
        val mode = if (portrait) CameraUnifiedMode.PORTRAIT else CameraUnifiedMode.PHOTO
        compose.setContent {
            NegativeSpaceTheme(AppTheme.WHITE) {
                Box(Modifier.fillMaxWidth().aspectRatio(input.width.toFloat() / input.height).testTag("live")) {
                    Image(input.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                    CameraVisionOverlay(feed, mode, true, AspectRatioSpec.FULL, 1, 14.dp, true,
                        front, VisionTool.entries.toSet())
                }
            }
        }
        val worker = java.util.concurrent.Executors.newSingleThreadScheduledExecutor()
        try {
            worker.scheduleWithFixedDelay({ feed.offer(input, 1f) }, 10, 140, TimeUnit.MILLISECONDS)
            check()
        } finally {
            worker.shutdownNow()
        }
    }

    @Test fun photoAutomaticallyReadsChineseWithoutChoosingATool() {
        showFixture(words(), false) {
            compose.onNodeWithText("识别").assertDoesNotExist()
            compose.waitUntil(16000) { compose.onAllNodesWithContentDescription("文字识别").fetchSemanticsNodes().isNotEmpty() }
            save("live", "text-auto")
            compose.onNodeWithTag("visionResult").performClick()
            compose.onNodeWithText("留白相机", substring = true).assertExists()
            compose.onNodeWithText("2026", substring = true).assertExists()
            compose.onNodeWithText("复制全部").assertIsDisplayed()
        }
    }

    @Test fun frontMirrorIsUndoneForText() {
        val flipped = sampleVisionFrame(words(), 1f, AspectRatioSpec.FULL, 960, true)
        showFixture(flipped, true) {
            compose.waitUntil(16000) { compose.onAllNodesWithText("留白相机", substring = true).fetchSemanticsNodes().isNotEmpty() }
        }
    }

    @Test fun codeTakesPriorityOverText() {
        val image = words()
        Canvas(image).drawBitmap(codeImage(), 100f, 0f, null)
        showFixture(image, false) {
            compose.waitUntil(16000) { compose.onAllNodesWithText("4006381333931").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("条码扫描").assertIsDisplayed()
            compose.onNodeWithTag("visionResult").assertIsDisplayed()
            save("live", "barcode-auto")
        }
    }

    @Test fun frontPortraitShowsOnlyFaceGeometry() {
        val portrait = inst.context.assets.open("mediapipe-portrait.jpg").use { requireNotNull(BitmapFactory.decodeStream(it)) }
        showFixture(portrait, true, portrait = true) {
            compose.waitUntil(16000) { compose.onAllNodesWithTag("visionMarks").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("visionResult").assertDoesNotExist()
            compose.onNodeWithText("识别").assertDoesNotExist()
        }
    }

    @Test fun automaticLabelsAreStoredPerPhoto() {
        val ctx = inst.targetContext
        val photo = File.createTempFile("label_fixture", ".jpg", ctx.cacheDir)
        val uri = Uri.fromFile(photo)
        try {
            inst.context.assets.open("mediapipe-pose.jpg").use { src -> photo.outputStream().use { src.copyTo(it) } }
            PhotoLabels.enqueue(ctx, uri)
            compose.waitUntil(18000) { PhotoLabels.read(ctx, uri).isNotEmpty() }
            assertTrue(PhotoLabels.read(ctx, uri).values.all { it in 55..100 })
        } finally {
            PhotoLabels.remove(ctx, uri)
            photo.delete()
        }
    }

    @Test fun documentIsItsOwnModeAndReturnsToPhoto() {
        var launches = 0
        var more = 0
        val motion = CameraAiMotion(false)
        compose.setContent {
            NegativeSpaceTheme(AppTheme.BLACK) {
                val backdrop = rememberLayerBackdrop()
                Column(Modifier.fillMaxWidth().testTag("shutterFixture")
                    .background(androidx.compose.ui.graphics.Color(0xFF101114)).padding(vertical = 12.dp),
                    horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                    CameraModeCarouselV2(backdrop, CameraUnifiedMode.PHOTO, {},
                        onDocument = { launches++ }, onMore = { more++ })
                    CameraShutterRowV2(backdrop, motion, null, capturing = false, front = false,
                        canFlip = true, onOpenGallery = {}, onShutter = {}, onFlip = {})
                }
            }
        }
        save("shutterFixture", "shutter")
        compose.onNodeWithContentDescription("反转镜头").assertIsDisplayed()
        compose.onNodeWithTag("cameraModeList").performScrollToKey("document")
        if (launches == 0) compose.onNodeWithText("文档").performClick()
        compose.waitUntil(5000) { launches > 0 }
        compose.waitForIdle()
        assertEquals(1, launches)
        compose.onNodeWithText("拍照").assertIsSelected()
        compose.onNodeWithTag("cameraModeList").performTouchInput { swipeLeft(durationMillis = 85) }
        compose.waitUntil(5000) { more > 0 }
        compose.waitForIdle()
        assertEquals(1, more)
        assertEquals(1, launches)
        compose.onNodeWithText("拍照").assertIsSelected()
    }

    @Test fun documentPdfKeepsBothPages() {
        val ctx = inst.targetContext
        val original = File.createTempFile("fixture", ".pdf", ctx.cacheDir)
        val target = File.createTempFile("export", ".pdf", ctx.cacheDir)
        try {
            val doc = PdfDocument()
            try {
                for (i in 1..2) {
                    val page = doc.startPage(PdfDocument.PageInfo.Builder(300, 400, i).create())
                    page.canvas.drawText("Page $i", 50f, 100f, Paint())
                    doc.finishPage(page)
                }
                original.outputStream().use(doc::writeTo)
            } finally {
                doc.close()
            }
            copyScanPdf(ctx.contentResolver, Uri.fromFile(original), Uri.fromFile(target))
            assertArrayEquals(original.readBytes(), target.readBytes())
        } finally {
            original.delete()
            target.delete()
        }
    }

    @Test fun googleScannerCanProvideLaunchIntent() {
        if (InstrumentationRegistry.getArguments().getString("probeScanner") != "true") return
        val task = GmsDocumentScanning.getClient(documentScannerOptions()).getStartScanIntent(compose.activity)
        assertNotNull(Tasks.await(task, 55, TimeUnit.SECONDS))
    }
}
