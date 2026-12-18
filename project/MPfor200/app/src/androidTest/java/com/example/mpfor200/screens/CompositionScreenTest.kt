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
import com.example.mpfor200.imaging.pose.PoseAdvice
import com.example.mpfor200.imaging.pose.PoseLibrary
import com.example.mpfor200.imaging.pose.PosePreset
import com.example.mpfor200.imaging.pose.PoseView
import com.example.mpfor200.imaging.pose.StandingArea
import com.example.mpfor200.imaging.pose.SceneTransform
import com.example.mpfor200.imaging.pose.place
import com.example.mpfor200.imaging.pose.project
import com.example.mpfor200.imaging.GuideState
import com.example.mpfor200.imaging.GuideStage
import com.example.mpfor200.imaging.CropRect
import androidx.compose.runtime.mutableStateOf
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import com.example.mpfor200.navigation.NavReservedSpace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.isSelectable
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
                                "0", 1f, CameraMode.PORTRAIT, {}, {}, {}, {})
                            CameraAdjustments(glass, CameraPanel.SHUTTER,
                                listOf("AUTO", "1/1000", "1/500", "1/250", "1/125", "1/60"), 1, {}, {})
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("人像").assertIsSelected()
        compose.onNodeWithText("1/1000").assertIsSelected()
        compose.onNodeWithText("动作").assertDoesNotExist()
        compose.onNodeWithText("动作不满意？换一个").assertDoesNotExist()
        compose.onNodeWithContentDescription("曝光").assertIsDisplayed()
        captureGallery("poses-compact.png", "compact")
    }

    @Test fun emptySceneShowsOnlyTheSampleUntilGroundIsConfirmed() {
        val preset = PosePreset(PoseLibrary.all.first(), PoseView.FRONT, false)
        val advice = mutableStateOf(PoseAdvice(preset, 0.5f, matched = false))
        compose.setContent {
            NegativeSpaceTheme {
                Box(Modifier.width(300.dp).height(400.dp)) {
                    PoseOverlay(advice.value, false, null, null, SceneTransform()) {}
                }
            }
        }
        compose.onNodeWithTag("poseSample").assertIsDisplayed()
        compose.onNodeWithTag("poseOutline").assertDoesNotExist()
        compose.runOnIdle {
            advice.value = advice.value.copy(ground = StandingArea(CropRect(.12f, .68f, .88f, .94f), .65f, .85f))
        }
        compose.onNodeWithTag("poseOutline").assertIsDisplayed()
        compose.onNodeWithTag("poseSample").assertDoesNotExist()
        compose.onNodeWithText("站位已固定", substring = true).assertIsDisplayed()
        compose.runOnIdle { advice.value = advice.value.copy(ground = null) }
        compose.onNodeWithTag("poseOutline").assertDoesNotExist()
    }

    @Test fun parkFootPositionRemainsVisibleAndMovesWithTheScene() {
        val preset = PosePreset(PoseLibrary.all.first(), PoseView.FRONT, false)
        val ground = StandingArea(CropRect(.38f, .72f, .62f, .98f), .55f, .95f)
        val advice = PoseAdvice(preset, 0.5f, matched = false, cloud = true, ground = ground)
        val motion = mutableStateOf(SceneTransform())
        compose.setContent {
            NegativeSpaceTheme {
                Box(Modifier.width(300.dp).height(400.dp)) {
                    val guide = GuideState(GuideStage.PLACING, recommendation = advice, scene = motion.value)
                    PoseOverlay(advice, false, null, null, motion.value) {}
                    PortraitControls(guide, true, {}, {})
                }
            }
        }
        val frame = compose.onNodeWithTag("poseOutline").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val controls = compose.onNodeWithTag("portraitControls").fetchSemanticsNode().boundsInRoot
        assertTrue(controls.bottom < frame.top + frame.height * 0.4f)
        val diagram = preset.diagram
        val layout = checkNotNull(advice.place(diagram, 0.75f))
        val before = layout.project(diagram, motion.value, frame.width, frame.height)
        val shoe = diagram.shoes.maxBy { it.b.y + it.to }
        assertEquals(0.95f, (before.map(shoe.b).y + shoe.to * before.scale) / frame.height, 0.001f)
        compose.runOnIdle { motion.value = SceneTransform(dx = -0.15f, dy = -0.08f) }
        val after = layout.project(diagram, motion.value, frame.width, frame.height)
        assertEquals(-0.15f, (after.map(shoe.b).x - before.map(shoe.b).x) / frame.width, 0.001f)
        assertEquals(-0.08f, (after.map(shoe.b).y - before.map(shoe.b).y) / frame.height, 0.001f)
        compose.onNodeWithTag("poseOutline").assertIsDisplayed()
        compose.onNodeWithText("重新构图").assertDoesNotExist()
    }

    @Test fun continuousDragSurvivesDialExpansionAndSmallStepsNearOne() {
        val zoom = mutableStateOf(1f)
        val expanded = mutableStateOf(false)
        compose.setContent {
            NegativeSpaceTheme {
                CameraZoomControlV2(zoom.value, 24, true, expanded.value, { expanded.value = it }, { zoom.value = it })
            }
        }
        val dial = compose.onNodeWithTag("cameraZoom")
        dial.performTouchInput { swipe(center, center + Offset(width * 0.18f, 0f), 1600) }
        compose.runOnIdle {
            assertEquals(0.5f, zoom.value, 0.001f)
            expanded.value = false
        }
        dial.performTouchInput { swipe(center, center - Offset(width * 0.18f, 0f), 1600) }
        compose.runOnIdle { assertTrue(zoom.value > 1f) }
    }

    @Test fun offlineCameraRebindsBothDirections() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(ctx.checkSelfPermission(Manifest.permission.CAMERA) == PERMISSION_GRANTED)
        assumeTrue(ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PERMISSION_GRANTED)
        assumeTrue(CameraHardware.backLenses(ctx).size >= 2)
        val offline = ApiClient.offlineCheck
        val enabled = SettingsManager.aiCoachEnabled
        try {
            ApiClient.offlineCheck = { true }
            SettingsManager.aiCoachEnabled = false
            compose.setContent { NegativeSpaceTheme { CameraScreen(PaddingValues()) } }
            val dial = compose.onNodeWithTag("cameraZoom")
            fun awaitLens(name: String) {
                compose.waitUntil(12000) {
                    compose.onAllNodes(hasTestTag("cameraZoom")).fetchSemanticsNodes().any {
                        it.config[SemanticsProperties.StateDescription].startsWith(name)
                    }
                }
            }
            awaitLens("主摄")
            repeat(2) {
                dial.performTouchInput { swipe(center, center + Offset(width * 0.26f, 0f), 1200) }
                awaitLens("超广角 0.5×")
                dial.performTouchInput { swipe(center, center - Offset(width * 0.22f, 0f), 1200) }
                awaitLens("主摄")
            }
        } finally {
            SettingsManager.aiCoachEnabled = enabled
            ApiClient.offlineCheck = offline
        }
    }

    private fun option(label: String) = compose.onNode(
        hasText(label) and isSelectable() and hasAnyAncestor(hasTestTag("cameraOptions"))
    )

    private fun openParam(label: String) {
        compose.onNodeWithContentDescription("展开拍摄参数").performClick()
        compose.onNode(hasText(label) and hasAnyAncestor(hasTestTag("cameraParameters"))).performClick()
    }

    private fun closeOptions() {
        compose.onNodeWithContentDescription("关闭选项框").performClick()
    }

    @Test fun offlineEnginesSwitchAndResolutionReturnsToStandard() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(ctx.checkSelfPermission(Manifest.permission.CAMERA) == PERMISSION_GRANTED)
        assumeTrue(ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PERMISSION_GRANTED)
        val offline = ApiClient.offlineCheck
        val coach = SettingsManager.aiCoachEnabled
        val multi = SettingsManager.multiFrameSuperRes
        val single = SettingsManager.superResolution32
        val target = SettingsManager.superResolutionTargetMp
        try {
            ApiClient.offlineCheck = { true }
            SettingsManager.aiCoachEnabled = false
            compose.setContent { NegativeSpaceTheme { CameraScreen(PaddingValues()) } }
            compose.onNodeWithContentDescription("分辨率").performClick()
            option("50 MP").performScrollTo().performClick()
            closeOptions()
            openParam("模式")
            for (name in listOf("HDR", "夜景", "RAW", "HQ", "FAST", "实况")) {
                option(name).performScrollTo().performClick()
                option(name).assertIsSelected()
                compose.onNode(hasText("12") and hasAnyAncestor(hasTestTag("cameraTop"))).assertExists()
                compose.waitUntil(8000) {
                    compose.onAllNodes(hasTestTag("cameraZoom")).fetchSemanticsNodes().any {
                        it.config[SemanticsProperties.StateDescription].startsWith("主摄")
                    }
                }
            }
            closeOptions()
            compose.onNodeWithContentDescription("分辨率").performClick()
            option("200 MP").performScrollTo().performClick()
            closeOptions()
            openParam("模式")
            option("标准").assertIsSelected()
            closeOptions()
        } finally {
            SettingsManager.superResolutionTargetMp = target
            SettingsManager.superResolution32 = single
            SettingsManager.multiFrameSuperRes = multi
            SettingsManager.aiCoachEnabled = coach
            ApiClient.offlineCheck = offline
        }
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
            val detail = hasText("画面细节不足", substring = true)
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
            option("原图").assertIsSelected()
            option("哈苏").performScrollTo().performClick()
            closeOptions()
            openParam("ISO")
            option("AUTO").assertIsSelected()
            closeOptions()
            openParam("曝光")
            option("0.0").assertIsSelected()
            closeOptions()
            captureGallery("poses-expanded.png", "cameraControls")
            assertEquals(before, preview.fetchSemanticsNode().boundsInRoot)
            assertEquals(target, shutter.fetchSemanticsNode().boundsInRoot)
            val zoomControl = compose.onNodeWithTag("cameraZoom")
            repeat(2) { zoomControl.performTouchInput { swipeLeft() } }
            compose.onNode(hasText("120×") and hasAnyAncestor(hasTestTag("cameraZoom"))).assertIsDisplayed()
            repeat(2) { zoomControl.performTouchInput { swipeRight() } }
            compose.waitUntil(6000) {
                compose.onAllNodes(hasText("1") and hasAnyAncestor(hasTestTag("cameraZoom")))
                    .fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNode(hasText("1") and hasAnyAncestor(hasTestTag("cameraZoom"))).performClick()
            compose.onNodeWithTag("cameraModes").performTouchInput { swipeLeft() }
            compose.onNodeWithText("人像").assertIsSelected()
            val change = "动作不满意？换一个"
            fun awaitPortrait() {
                compose.waitUntil(15000) { compose.onAllNodes(hasText(change)).fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithTag("portraitControls").assertIsDisplayed()
                val button = compose.onNodeWithTag("changePose").fetchSemanticsNode().boundsInRoot
                val dial = compose.onNodeWithTag("cameraZoom").fetchSemanticsNode().boundsInRoot
                assertTrue("人像操作不能被变焦手势区遮挡", button.bottom <= dial.top)
                compose.onNodeWithTag("poseReference").assertIsDisplayed()
                compose.onNodeWithText("重新推荐").assertIsDisplayed()
                compose.onNodeWithText("动作").assertDoesNotExist()
                compose.onNodeWithTag("poseGallery").assertDoesNotExist()
                compose.onNodeWithText("双圈", substring = true).assertDoesNotExist()
                compose.onNodeWithText("两个圈", substring = true).assertDoesNotExist()
                compose.onNodeWithText("变焦", substring = true).assertDoesNotExist()
                compose.onNodeWithText("评分", substring = true).assertDoesNotExist()
                compose.onNode(controls).assertDoesNotExist()
            }
            awaitPortrait()
            compose.onNodeWithText("重新推荐").performClick()
            awaitPortrait()
            fun galleryText(text: String) = compose.onNode(hasText(text) and hasAnyAncestor(hasTestTag("poseGallery")))
            compose.onNodeWithText(change).performClick()
            compose.onNodeWithTag("poseGallery").assertIsDisplayed()
            galleryText("站姿").performClick()
            captureGallery("poses-front.png")
            galleryText("斜侧").performClick()
            galleryText("镜像").performClick()
            galleryText("自然偏重心").performClick()
            compose.onNodeWithText("自选 · 自然偏重心").assertIsDisplayed()
            compose.onNodeWithText("斜侧").performClick()
            compose.onNodeWithText("侧面").assertExists()
            compose.onNodeWithContentDescription("镜像姿势").performClick()
            compose.onNodeWithText(change).performClick()
            galleryText("半身").performClick()
            galleryText("正面").performClick()
            captureGallery("poses-upper.png")
            galleryText("线稿").performClick()
            galleryText("心意在胸前").performClick()
            compose.onNodeWithText("自选 · 心意在胸前").assertIsDisplayed()
            awaitPortrait()
            compose.onNode(hasText("2") and hasAnyAncestor(hasTestTag("cameraZoom"))).performClick()
            awaitPortrait()
            compose.onNodeWithText("自选 · 心意在胸前").assertIsDisplayed()
            compose.onNodeWithTag("cameraModes").performTouchInput { swipeRight() }
            compose.onNodeWithText("智能构图").assertIsSelected()
            compose.onNodeWithTag("poseReference").assertDoesNotExist()
            compose.onNodeWithText(change).assertDoesNotExist()
            compose.onNodeWithText("拍照").performClick()
            compose.onNode(controls).assertDoesNotExist()
            compose.onNode(detail).assertDoesNotExist()
            compose.onNodeWithText("动作").assertDoesNotExist()
            compose.onNodeWithTag("poseGallery").assertDoesNotExist()
            compose.onNodeWithText("智能构图").performClick()
            awaitDecision()
        } finally {
            SettingsManager.aiCoachEnabled = enabled
            SettingsManager.aiCoachVoice = voice
            ApiClient.offlineCheck = offline
        }
    }
}
