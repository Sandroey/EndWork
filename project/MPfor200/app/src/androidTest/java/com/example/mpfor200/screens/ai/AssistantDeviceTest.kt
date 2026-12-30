package com.example.mpfor200.screens.ai

import android.graphics.Bitmap
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.example.mpfor200.agent.AgentRun
import com.example.mpfor200.agent.AgentStatus
import com.example.mpfor200.screens.AiPixelGridPreviewOverlay
import com.example.mpfor200.tools.SettingsManager
import com.example.mpfor200.ui.effects.*
import com.example.mpfor200.ui.theme.NegativeSpaceTheme
import com.example.mpfor200.ui.theme.ThemeRuntime
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File
import kotlin.math.sin

class AssistantDeviceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun openingTheWorkTabNeverConfirmsAndLeavingDoesNotReplay() {
        val original = ThemeRuntime.mode
        var visible by mutableStateOf(true)
        var work by mutableStateOf(false)
        var confirmations = 0
        val plan = AgentWorkPlan.theme("深色模式")
        compose.setContent {
            NegativeSpaceTheme {
                if (visible) {
                    if (work) AgentWorkPanel(plan,false,Modifier,
                        onConfirm = { confirmations++ },onCancel = { work = false })
                    else AgentWorkHint(plan.title,onOpen = { work = true },onDismiss = { visible = false })
                }
            }
        }
        compose.onNodeWithText("在「工作」中查看并确认").performClick()
        compose.onNodeWithTag("agentWorkConfirm").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(7000)
        compose.runOnIdle { visible = false }
        compose.waitForIdle()
        compose.runOnIdle { visible = true }
        compose.waitForIdle()
        assertEquals(0,confirmations)
        assertEquals(original,ThemeRuntime.mode)
        compose.onNodeWithText("取消").performClick()
        compose.onNodeWithTag("agentWorkConfirm").assertDoesNotExist()
        assertEquals(0,confirmations)
    }

    @Test fun runningCameraWorkCannotBeConfirmedAgainAndCanBeStopped() {
        var running by mutableStateOf(false)
        var starts = 0
        var stopped = false
        val plan = AgentWorkPlan("相机","胶片","后置 1×","确认调节相机")
        compose.setContent {
            NegativeSpaceTheme {
                AgentWorkPanel(plan,running,Modifier,onConfirm = { starts++; running = true },
                    onCancel = { stopped = true })
            }
        }
        compose.onNodeWithTag("agentWorkConfirm").performClick()
        compose.onNodeWithTag("agentWorkConfirm").assertIsNotEnabled()
        compose.onNodeWithText("停止").performClick()
        assertEquals(1,starts)
        assertTrue(stopped)
    }

    @Test fun watermarkGuideLocatesTheSettingWithoutChangingOrLeavingIt() {
        val guide = GuideSession()
        val original = SettingsManager.watermarkEnabled
        compose.setContent {
            NegativeSpaceTheme {
                GuideHost(guide) { guide.stop() }
            }
        }
        compose.runOnIdle { guide.open(AppShortcut.MarkMenu) }
        compose.waitUntil(5000) {
            compose.onAllNodesWithTag("agentRimNotice").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("署名水印").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(6000)
        assertNotNull(guide.visit)
        assertEquals(original,SettingsManager.watermarkEnabled)
        compose.onNodeWithContentDescription("返回").performClick()
        compose.waitForIdle()
        assertNull(guide.visit)
    }

    // 合成渐变图片，不读取相册、不打开相机或麦克风。
    @Test fun cameraMosaicRevealsDecodedImageAndAssistantReacts() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val export = InstrumentationRegistry.getArguments().getString("captureAssistant") == "true"
        val file = File.createTempFile("assistant-test", ".png", ctx.cacheDir)
        val art = Bitmap.createBitmap(560, 560, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(art)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, 0f, 560f, intArrayOf(0xff7d8fdd.toInt(),
            0xffffb797.toInt(), 0xffffde9f.toInt(), 0xff62406f.toInt()), null, Shader.TileMode.CLAMP)
        canvas.drawRect(0f,0f,560f,560f,paint)
        paint.shader = null
        paint.color = 0xfffff8de.toInt()
        canvas.drawCircle(339f, 207f, 66f, paint)
        for (j in 0..3) {
            paint.color = intArrayOf(0xffbb778b.toInt(),0xff8c597e.toInt(),0xff534673.toInt(),0xff293457.toInt())[j]
            for (x in 0 until 560) {
                val y = 293 + 55 * j + sin(x * .012f + j * 3) * 49 + sin(x * .026f) * 13
                canvas.drawRect(x.toFloat(), y, x + 1f, 560f, paint)
            }
        }
        file.outputStream().use { art.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val run = AgentRun().apply { status = AgentStatus.RUNNING; outputPath = file.absolutePath }
        var level by mutableFloatStateOf(.1f)
        var waiting by mutableStateOf(false)
        compose.setContent {
            NegativeSpaceTheme {
                GazeHost {
                    Column(Modifier.width(332.dp).testTag("preview").background(Color(0xFFF5F5FC)).padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Ghost(Modifier.size(66.dp), working = waiting, label = "Dot")
                        Box(Modifier.size(300.dp).clip(RoundedCornerShape(24.dp))) {
                            AiPixelGridPreviewOverlay(preparing = false, run = run)
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            ThinkingOrb(Modifier.size(48.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("正在思考…", color = Color(0xFF343353))
                        }
                        Box(Modifier.fillMaxWidth().height(60.dp).clip(RoundedCornerShape(30.dp)).background(Color.White)) {
                            VoiceGlow(level, waiting, Modifier.matchParentSize())
                            Text(if (waiting) "正在识别…" else "正在听，请说…",
                                Modifier.align(Alignment.CenterStart).padding(start = 23.dp), color = Color(0xFF29274B))
                        }
                    }
                }
            }
        }
        compose.mainClock.autoAdvance = false
        fun snap(name: Int) {
            val image = compose.onNodeWithTag("preview").captureToImage().asAndroidBitmap()
            val small = Bitmap.createScaledBitmap(image, 360, image.height * 360 / image.width, true)
            File(ctx.cacheDir, "assist-$name.png").outputStream().use { small.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        try {
            compose.mainClock.advanceTimeBy(180)
            compose.onNodeWithContentDescription("正在思考").assertIsDisplayed()
            val stage = compose.onNodeWithTag("aiPreviewStage")
            val initial = stage.captureToImage().asAndroidBitmap()
            for (i in 0 until 64) {
                compose.runOnUiThread {
                    level = .5f + .45f * sin(.43f * i)
                    waiting = i in 23..54
                    if (i == 30) run.status = AgentStatus.AWAITING_CONFIRM
                }
                if (i == 3 || i == 42) compose.onNodeWithTag("preview").performTouchInput {
                    click(percentOffset(if (i == 3) .12f else .88f, .68f))
                }
                compose.mainClock.advanceTimeBy(48)
                if (export) snap(i)
            }
            compose.waitUntil(5000) {
                compose.mainClock.advanceTimeBy(128)
                val frame = stage.captureToImage().asAndroidBitmap()
                android.graphics.Color.red(frame.getPixel(frame.width / 2, frame.height / 3)) > 185
            }
            val final = stage.captureToImage().asAndroidBitmap()
            assertTrue(initial.getPixel(initial.width / 2, initial.height / 3) !=
                final.getPixel(final.width / 2, final.height / 3))
        } finally { file.delete() }
    }
}
