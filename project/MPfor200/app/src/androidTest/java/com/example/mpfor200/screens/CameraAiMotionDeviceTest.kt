package com.example.mpfor200.screens

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.example.mpfor200.camera.config.AspectRatioSpec
import com.example.mpfor200.camera.config.CaptureEngineMode
import com.example.mpfor200.ui.theme.AiPalettes
import com.example.mpfor200.ui.theme.LocalAppPalette
import com.example.mpfor200.ui.theme.NegativeSpaceTheme
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

class CameraAiMotionDeviceTest {
    @get:Rule val compose = createComposeRule()

    // 不开相机、不请求相册权限。在带偏移的合成取景器上验证真实按钮的轨迹。
    @Test fun realButtonsLandAtShutterAndRestoreWithoutTakingAPhoto() {
        val motion = CameraAiMotion(false)
        val enabled = mutableStateOf(false)
        val palette = mutableStateOf(AiPalettes.palette(262, true))
        var shots = 0
        compose.setContent {
            NegativeSpaceTheme {
                CompositionLocalProvider(LocalAppPalette provides palette.value) {
                    val glass = rememberLayerBackdrop()
                    Box(Modifier.fillMaxSize().padding(start = 6.dp, top = 36.dp, bottom = 70.dp)
                        .testTag("aiStage").then(cameraAiEffect(motion, enabled.value))
                        .background(palette.value.background)) {
                        CameraLight(glass)
                        Column {
                            CameraTopBarV2(
                                backdrop = glass, aiMotion = motion, flashMode = CameraFlashMode.OFF,
                                aiEnabled = enabled.value, resolutionTier = 0, filterLabel = null,
                                aspectSpec = AspectRatioSpec.RATIO_4_3, engineMode = CaptureEngineMode.STANDARD,
                                evText = "0.0", isoValue = "AUTO", shutterValue = "AUTO", gridEnabled = true,
                                gridShortLabel = "三分", activeOption = null, onCycleFlash = {},
                                onToggleAi = { enabled.value = !enabled.value; if (enabled.value) motion.start() },
                                onOpenOption = {}
                            )
                            Canvas(Modifier.weight(1f).fillMaxWidth().padding(12.dp).clip(RoundedCornerShape(24.dp))) {
                                drawRect(Brush.verticalGradient(listOf(Color(0xFF526575), Color(0xFF17232A))))
                                for (i in 1..12) {
                                    val y = size.height * i / 13
                                    drawLine(Color.White.copy(alpha = .45f), Offset(0f, y), Offset(size.width, y), 2f)
                                }
                            }
                            CameraShutterRowV2(glass, motion, null, capturing = false, paramsExpanded = false,
                                hasActiveParams = false, onOpenGallery = {}, onShutter = { shots++ }, onToggleParams = {})
                        }
                    }
                }
            }
        }
        val ai = compose.onNodeWithContentDescription("AI 一键处理")
        val shutter = compose.onNodeWithContentDescription("拍摄")
        val start = ai.fetchSemanticsNode().boundsInRoot.center
        val target = shutter.fetchSemanticsNode().boundsInRoot.center
        fun stageImage() = compose.onNodeWithTag("aiStage").captureToImage().asAndroidBitmap()
        fun edgeColors(img: Bitmap = stageImage()): List<Int> {
            val x = img.width / 2
            val y = img.height / 2
            val pad = img.width / 50
            // 顶部的参数栏和底部的快门会动，探针放在按钮触及范围以外。
            val top = img.width / 300
            return listOf(img.getPixel(x, top), img.getPixel(x / 2, img.height - 1 - pad),
                img.getPixel(pad, y), img.getPixel(img.width - 1 - pad, y))
        }
        val idleImage = stageImage()
        val idleEdges = edgeColors(idleImage)
        fun colorDistance(a: Int, b: Int) = listOf(0, 8, 16).sumOf {
            kotlin.math.abs(((a shr it) and 255) - ((b shr it) and 255))
        }
        fun checkRim(): List<Int> = edgeColors().also { edges ->
            idleEdges.zip(edges).forEachIndexed { index, (idle, glowing) ->
                assertTrue("edge $index idle=$idle glowing=$glowing", colorDistance(idle, glowing) > 55)
            }
        }
        val export = InstrumentationRegistry.getArguments().getString("captureAiMotion") == "true"
        fun capture(name: String) {
            val dir = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
            val image = stageImage()
            val small = Bitmap.createScaledBitmap(image, 360, 360 * image.height / image.width, true)
            File(dir, "ai-$name.png").outputStream().use { small.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        fun sample(ms: Int) {
            compose.mainClock.advanceTimeBy((ms - motion.frame.ms.toInt()).coerceAtLeast(1).toLong())
            compose.waitForIdle()
            if (export) capture(ms.toString())
        }
        compose.mainClock.autoAdvance = false
        ai.performClick()
        compose.mainClock.advanceTimeBy(80)
        sample(330)
        val center = ai.fetchSemanticsNode().boundsInRoot.center
        assertEquals(target.x, center.x, 2f)
        assertEquals(start.y, center.y, 2f)
        sample(630)
        val falling = ai.fetchSemanticsNode().boundsInRoot.center
        assertTrue((falling.y - center.y) / (target.y - center.y) in 0.16f..0.24f)
        sample(AiMotionFrame.IMPACT + 10)
        assertTrue((ai.fetchSemanticsNode().boundsInRoot.center - target).getDistance() <= 2f)
        sample(1020)
        assertTrue(motion.frame.energy > 0f)
        val early = edgeColors()
        assertTrue("top before sweep $idleEdges -> $early", colorDistance(idleEdges[0], early[0]) < 15)
        assertTrue("bottom during sweep $idleEdges -> $early", colorDistance(idleEdges[1], early[1]) > 55)
        sample(1270)
        // 在取景器中间三列比较扫过前后的像素，避免仅一条高亮细线通过验证。
        val band = stageImage()
        val span = minOf(band.width, band.height)
        val rows = (band.height * 15 / 100 until band.height * 82 / 100 step 4)
        val wideRows = rows.count { y ->
            (3..7 step 2).count { column ->
                val x = band.width * column / 10
                colorDistance(idleImage.getPixel(x, y), band.getPixel(x, y)) > 65
            } >= 2
        }
        assertTrue("colored sweep height=${wideRows * 4} short edge=$span", wideRows * 4 > span * .36f)
        sample(1550)
        sample(AiMotionFrame.END + 80)
        assertFalse(motion.running)
        val litEdges = checkRim()
        compose.mainClock.advanceTimeBy(6800)
        val movingEdges = checkRim()
        assertTrue("flow after the intro", litEdges.zip(movingEdges).count { (a, b) -> colorDistance(a, b) > 35 } >= 3)
        assertEquals(start, ai.fetchSemanticsNode().boundsInRoot.center)
        assertEquals(target, shutter.fetchSemanticsNode().boundsInRoot.center)
        assertEquals(0, shots)
        ai.performClick()
        compose.mainClock.advanceTimeBy(260)
        assertTrue("fading", motion.light > 0f && motion.light < 1f)
        compose.mainClock.advanceTimeBy(AiMotionFrame.FADE.toLong())
        assertFalse(motion.running)
        assertEquals(0f, motion.light, 0f)
        assertTrue(idleEdges.zip(edgeColors()).all { (a, b) -> colorDistance(a, b) < 15 })
        if (export) {
            capture("step0")
            ai.performClick()
            repeat(104) {
                if (it == 87) ai.performClick()
                compose.mainClock.advanceTimeBy(48)
                compose.waitForIdle()
                capture("step${it + 1}")
            }
        }
        palette.value = AiPalettes.palette(145, false)
        ai.performClick()
        compose.mainClock.advanceTimeBy(80)
        sample(AiMotionFrame.IMPACT + 20)
        shutter.performTouchInput { click() }
        assertEquals(1, shots)
        sample(1160)
        sample(AiMotionFrame.END + 120)
        enabled.value = false
        compose.mainClock.advanceTimeBy(100)
        assertFalse(motion.running)
        assertTrue(motion.light > 0f)
        // 在淡出时再次开始一个处理任务，应从当前亮度恢复，不重播下落。
        enabled.value = true
        compose.mainClock.advanceTimeBy(450)
        assertEquals(1f, motion.light, 0f)
        assertFalse(motion.running)
        enabled.value = false
        compose.mainClock.advanceTimeBy(750)
        ai.performClick()
        compose.mainClock.advanceTimeBy(470)
        enabled.value = false
        compose.mainClock.advanceTimeBy(100)
        assertEquals(0f, motion.light, 0f)
        assertFalse(motion.running)
        assertEquals(start, ai.fetchSemanticsNode().boundsInRoot.center)
        shutter.performClick()
        assertEquals(2, shots)
    }
}
