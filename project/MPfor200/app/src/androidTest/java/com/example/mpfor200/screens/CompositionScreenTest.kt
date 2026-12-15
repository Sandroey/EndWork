package com.example.mpfor200.screens

import android.Manifest
import android.content.pm.PackageManager.PERMISSION_GRANTED
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.example.mpfor200.ui.theme.AppTheme
import com.example.mpfor200.tools.CameraHardware
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import com.example.mpfor200.navigation.NavReservedSpace
import org.junit.Assert.assertEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.mpfor200.server.ApiClient
import com.example.mpfor200.tools.SettingsManager
import com.example.mpfor200.ui.theme.NegativeSpaceTheme
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CompositionScreenTest {
    @get:Rule val compose = createComposeRule()

    // 仅在显式请求时导出操作面板，裁切区域不含相机画面。
    private fun captureGallery(name: String, tag: String = "poseGallery") {
        if (InstrumentationRegistry.getArguments().getString("captureGallery") != "true") return
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val bitmap = compose.onNodeWithTag(tag).captureToImage().asAndroidBitmap()
        java.io.File(ctx.cacheDir, name).outputStream().use {
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test fun narrowDarkControlsKeepCameraModesAndOptionsReachable() {
        compose.setContent {
            NegativeSpaceTheme(theme = AppTheme.BLACK) {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, 1.25f)) {
                    Box(Modifier.width(320.dp).height(280.dp).testTag("compact")) {
                        val glass = rememberLayerBackdrop()
                        CameraLight(glass)
                        Column {
                            CameraToolbar(glass, null, 200, "胶片", manual = true, flash = true, ai = false,
                                onFlash = {}, onAi = {}, onExpand = {})
                            CameraQuickChoices(glass,
                                listOf(CameraHardware.Lens("0", "主摄", 5f), CameraHardware.Lens("1", "超广角", 2f)),
                                "0", 1f, CameraMode.PORTRAIT, false, {}, {}, {}, {}, {})
                            CameraAdjustments(glass, CameraPanel.SHUTTER,
                                listOf("AUTO", "1/1000", "1/500", "1/250", "1/125", "1/60"), 1, {}, {})
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("人像").assertIsSelected()
        compose.onNodeWithText("1/1000").assertIsSelected()
        compose.onNodeWithText("动作").assertIsDisplayed()
        compose.onNodeWithContentDescription("曝光").assertIsDisplayed()
        captureGallery("poses-compact.png", "compact")
    }

    @Test fun offlineCameraCanTogglePortraitZoomAndRecompose() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(ctx.checkSelfPermission(Manifest.permission.CAMERA) == PERMISSION_GRANTED)
        assumeTrue(ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PERMISSION_GRANTED)
        val offline = ApiClient.offlineCheck
        val enabled = SettingsManager.aiCoachEnabled
        val voice = SettingsManager.aiCoachVoice
        try {
            ApiClient.offlineCheck = { true }
            SettingsManager.aiCoachEnabled = true
            SettingsManager.aiCoachVoice = false
            compose.setContent {
                NegativeSpaceTheme {
                    val inset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                    CameraScreen(PaddingValues(bottom = NavReservedSpace + inset))
                }
            }
            val controls = hasText("重新构图")
            val detail = hasText("画面细节不足", substring = true) or hasText("暂未识别到清晰正脸", substring = true)
            fun awaitDecision() {
                compose.waitUntil(12000) {
                    compose.onAllNodes(controls or detail).fetchSemanticsNodes().isNotEmpty()
                }
                compose.onNodeWithText("云端").assertDoesNotExist()
                compose.onNodeWithText("构图暂不可用", substring = true).assertDoesNotExist()
            }
            awaitDecision()
            if (compose.onAllNodes(controls).fetchSemanticsNodes().isNotEmpty()) {
                compose.onNode(controls).performClick()
                awaitDecision()
            }
            val preview = compose.onNodeWithTag("cameraPreview")
            val shutter = compose.onNodeWithContentDescription("拍摄")
            val before = preview.fetchSemanticsNode().boundsInRoot
            val target = shutter.fetchSemanticsNode().boundsInRoot
            captureGallery("poses-top.png", "cameraTop")
            captureGallery("poses-controls.png", "cameraControls")
            compose.onNodeWithContentDescription("滤镜").performClick()
            compose.onNodeWithText("原图").assertIsSelected()
            compose.onNodeWithTag("cameraOptions").performTouchInput { swipeLeft() }
            compose.onNodeWithText("哈苏").assertIsDisplayed().performClick()
            compose.onNodeWithText("ISO").performClick()
            compose.onNodeWithText("AUTO").assertIsSelected()
            compose.onNodeWithContentDescription("曝光").performClick()
            compose.onNodeWithText("0.0").assertIsSelected()
            captureGallery("poses-expanded.png", "cameraControls")
            assertEquals(before, preview.fetchSemanticsNode().boundsInRoot)
            assertEquals(target, shutter.fetchSemanticsNode().boundsInRoot)
            compose.onNodeWithContentDescription("收起拍摄参数").performClick()
            compose.onNodeWithContentDescription("更多倍率").performClick()
            compose.onNodeWithTag("cameraOptions").performTouchInput { swipeLeft() }
            compose.onNodeWithText("120×").assertIsDisplayed()
            compose.onNodeWithContentDescription("收起拍摄参数").performClick()
            compose.onNodeWithTag("cameraModes").performTouchInput { swipeLeft() }
            compose.onNodeWithText("人像").assertIsSelected()
            awaitDecision()
            compose.onNodeWithText("动作").performClick()
            captureGallery("poses-front.png")
            compose.onNodeWithText("斜侧").performClick()
            compose.onNodeWithText("镜像").performClick()
            compose.onNodeWithText("自然偏重心").performClick()
            compose.onNodeWithText("斜侧").performClick()
            compose.onNodeWithText("侧面").assertExists()
            compose.onNodeWithContentDescription("镜像姿势").performClick()
            compose.onNodeWithContentDescription("重置参考线").performClick()
            compose.onNodeWithText("自然偏重心").performClick()
            compose.onNodeWithText("半身").performClick()
            compose.onNodeWithText("正面").performClick()
            captureGallery("poses-upper.png")
            compose.onNodeWithText("线稿").performClick()
            compose.onNodeWithText("心意在胸前").performClick()
            compose.onNodeWithContentDescription("移除姿势").performClick()
            awaitDecision()
            compose.onAllNodes(hasText("2×")).onLast().performClick()
            awaitDecision()
            compose.onNodeWithTag("cameraModes").performTouchInput { swipeRight() }
            compose.onNodeWithText("构图").assertIsSelected()
            compose.onNodeWithText("拍照").performClick()
            compose.onNode(controls).assertDoesNotExist()
            compose.onNode(detail).assertDoesNotExist()
            compose.onNodeWithText("动作").performClick()
            compose.onNodeWithText("自然偏重心").performClick()
            compose.onNodeWithContentDescription("移除姿势").performClick()
            compose.onNodeWithText("构图").performClick()
            awaitDecision()
        } finally {
            SettingsManager.aiCoachEnabled = enabled
            SettingsManager.aiCoachVoice = voice
            ApiClient.offlineCheck = offline
        }
    }
}
