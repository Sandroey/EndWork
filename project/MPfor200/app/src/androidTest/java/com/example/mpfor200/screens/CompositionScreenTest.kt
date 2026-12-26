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
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.click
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
import androidx.compose.ui.test.performScrollToKey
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
        compose.onNodeWithTag("cameraModeList").performScrollToKey("more")
        if (compose.onAllNodes(hasTestTag("cameraParameters")).fetchSemanticsNodes().isEmpty()) {
            compose.onNodeWithText("更多").performClick()
        }
        compose.onNode(hasText(label) and hasAnyAncestor(hasTestTag("cameraParameters"))).performClick()
    }

    private fun closeOptions() {
        compose.onNodeWithContentDescription("关闭选项框").performClick()
    }

    @Test fun localNightSavesWithCloudFiltersEnabledButNetworkUnavailable() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(ctx.checkSelfPermission(Manifest.permission.CAMERA) == PERMISSION_GRANTED)
        assumeTrue(ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PERMISSION_GRANTED)
        val images = android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val idColumn = android.provider.MediaStore.Images.Media._ID
        val nameColumn = android.provider.MediaStore.Images.Media.DISPLAY_NAME
        fun nightImages(): Set<android.net.Uri> =
            ctx.contentResolver.query(images, arrayOf(idColumn), "$nameColumn LIKE ?", arrayOf("IMG_NIGHT3S_%"), null)
                ?.use { cursor ->
                    buildSet {
                        while (cursor.moveToNext()) add(android.content.ContentUris.withAppendedId(images, cursor.getLong(0)))
                    }
                }.orEmpty()
        val before = nightImages()
        val offline = ApiClient.offlineCheck
        val coach = SettingsManager.aiCoachEnabled
        val cloud = SettingsManager.cloudCameraFilters
        val tier = SettingsManager.nightTierId
        try {
            ApiClient.offlineCheck = { true }
            SettingsManager.aiCoachEnabled = false
            SettingsManager.cloudCameraFilters = true
            SettingsManager.nightTierId = "3s"
            compose.setContent { NegativeSpaceTheme { CameraScreen(PaddingValues()) } }
            compose.onNodeWithContentDescription("滤镜").performClick()
            option("经典铬").performScrollTo().performClick()
            closeOptions()
            compose.onNodeWithTag("cameraModeList").performScrollToKey("night")
            compose.onNode(hasText("夜景") and hasAnyAncestor(hasTestTag("cameraModes"))).performClick()
            compose.waitUntil(12_000) {
                compose.onAllNodes(hasText("3s")).fetchSemanticsNodes().isNotEmpty() &&
                    compose.onAllNodes(hasTestTag("cameraZoom")).fetchSemanticsNodes()
                    .any { it.config[SemanticsProperties.StateDescription].startsWith("主摄") }
            }
            compose.onNodeWithContentDescription("拍摄").performClick()
            compose.waitUntil(22_000) { (nightImages() - before).isNotEmpty() }
            val captured = (nightImages() - before).single()
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            ctx.contentResolver.openInputStream(captured)!!.use {
                android.graphics.BitmapFactory.decodeStream(it, null, bounds)
            }
            assertTrue(bounds.outWidth > 1000 && bounds.outHeight > 1000)
            android.util.Log.i("NightDeviceTest", "3s JPEG saved ${bounds.outWidth}x${bounds.outHeight}")
        } finally {
            ApiClient.offlineCheck = offline
            SettingsManager.aiCoachEnabled = coach
            SettingsManager.cloudCameraFilters = cloud
            SettingsManager.nightTierId = tier
            (nightImages() - before).forEach { ctx.contentResolver.delete(it, null, null) }
        }
    }

    @Test fun standardFilterReleasesShutterWhileFirstPhotoIsSaving() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(ctx.checkSelfPermission(Manifest.permission.CAMERA) == PERMISSION_GRANTED)
        assumeTrue(ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PERMISSION_GRANTED)
        val image = android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val id = android.provider.MediaStore.Images.Media._ID
        val relativePath = android.provider.MediaStore.Images.Media.RELATIVE_PATH
        val owner = android.provider.MediaStore.Images.Media.OWNER_PACKAGE_NAME
        fun photos(): Set<android.net.Uri> =
            ctx.contentResolver.query(image, arrayOf(id), "$relativePath LIKE ? AND $owner = ?",
                arrayOf("Pictures/BlackWhite%", ctx.packageName), null)?.use { cursor ->
                buildSet {
                    while (cursor.moveToNext()) add(android.content.ContentUris.withAppendedId(image, cursor.getLong(0)))
                }
            }.orEmpty()
        val before = photos()
        val offline = ApiClient.offlineCheck
        val coach = SettingsManager.aiCoachEnabled
        val cloud = SettingsManager.cloudCameraFilters
        val originalHdr = SettingsManager.hdrPreference
        val original32 = SettingsManager.superResolution32
        try {
            ApiClient.offlineCheck = { true }
            SettingsManager.aiCoachEnabled = false
            SettingsManager.cloudCameraFilters = false
            SettingsManager.hdrPreference = false
            SettingsManager.superResolution32 = false
            compose.setContent { NegativeSpaceTheme { CameraScreen(PaddingValues()) } }
            compose.onNodeWithContentDescription("滤镜").performClick()
            option("翡翠绿").performScrollTo().performClick()
            closeOptions()
            compose.waitUntil(12_000) {
                compose.onAllNodes(hasTestTag("cameraZoom")).fetchSemanticsNodes().any {
                    it.config[SemanticsProperties.StateDescription].startsWith("主摄")
                }
            }
            val shutter = hasContentDescription("拍摄")
            val start = android.os.SystemClock.elapsedRealtime()
            compose.onNode(shutter).performClick()
            compose.waitUntil(10_000) {
                val ready = compose.onAllNodes(shutter).fetchSemanticsNodes().any {
                    it.config[SemanticsProperties.StateDescription] == "可拍摄"
                }
                ready && compose.onAllNodes(hasTestTag("filterSaving")).fetchSemanticsNodes().isNotEmpty()
            }
            val nextAt = android.os.SystemClock.elapsedRealtime() - start
            compose.onNode(shutter).performClick()
            compose.waitUntil(16_000) { (photos() - before).size >= 2 }
            val saved = photos() - before
            assertEquals(2, saved.size)
            for (photo in saved) {
                val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                ctx.contentResolver.openInputStream(photo)!!.use {
                    android.graphics.BitmapFactory.decodeStream(it, null, bounds)
                }
                assertTrue(bounds.outWidth > 1000 && bounds.outHeight > 1000)
            }
            android.util.Log.i("FilterShutterTest",
                "shutter available after ${nextAt}ms, two photos saved after ${android.os.SystemClock.elapsedRealtime() - start}ms")
        } finally {
            ApiClient.offlineCheck = offline
            SettingsManager.aiCoachEnabled = coach
            SettingsManager.cloudCameraFilters = cloud
            SettingsManager.hdrPreference = originalHdr
            SettingsManager.superResolution32 = original32
            (photos() - before).forEach { ctx.contentResolver.delete(it, null, null) }
        }
    }

    @Test fun fastModeSuspendsSelectedFilterAndRestoresItOnReturn() {
        val offline = ApiClient.offlineCheck
        val coach = SettingsManager.aiCoachEnabled
        try {
            ApiClient.offlineCheck = { true }
            SettingsManager.aiCoachEnabled = false
            compose.setContent { NegativeSpaceTheme { CameraScreen(PaddingValues()) } }
            compose.onNodeWithContentDescription("滤镜").performClick()
            option("经典铬").performScrollTo().performClick()
            option("经典铬").assertIsSelected()
            closeOptions()
            compose.onNodeWithText("一瞬闪拍").performClick()
            compose.onNodeWithContentDescription("滤镜").assertDoesNotExist()
            compose.onNodeWithText("12.6").assertExists()
            compose.onNodeWithText("拍照").performClick()
            compose.onNodeWithContentDescription("滤镜").performClick()
            option("经典铬").assertIsSelected()
        } finally {
            SettingsManager.aiCoachEnabled = coach
            ApiClient.offlineCheck = offline
        }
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
        val cloud = SettingsManager.cloudCameraFilters
        val image = android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val displayName = android.provider.MediaStore.Images.Media.DISPLAY_NAME
        val owner = android.provider.MediaStore.Images.Media.OWNER_PACKAGE_NAME
        fun portraits(): Set<android.net.Uri> = ctx.contentResolver.query(image, arrayOf("_id"),
            "$displayName LIKE ? AND $owner = ?",
            arrayOf("IMG_PORTRAIT_%", ctx.packageName), null)?.use { cursor ->
            buildSet {
                while (cursor.moveToNext()) add(android.content.ContentUris.withAppendedId(image, cursor.getLong(0)))
            }
        }.orEmpty()
        val beforePortrait = portraits()
        try {
            ApiClient.offlineCheck = { true }
            SettingsManager.aiCoachEnabled = true
            SettingsManager.aiCoachVoice = false
            SettingsManager.cloudCameraFilters = false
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
            option("翡翠绿").performScrollTo().performClick()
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
            compose.onNodeWithText("人像").performClick().assertIsSelected()
            compose.waitUntil(12_000) {
                compose.onAllNodes(hasTestTag("portraitAperture")).fetchSemanticsNodes().any {
                    it.config[SemanticsProperties.StateDescription] == "主摄 · 模拟光圈"
                }
            }
            zoomControl.assertDoesNotExist()
            compose.onNodeWithTag("poseReference").assertDoesNotExist()
            compose.onNodeWithText("全身").assertIsSelected()
            compose.onNodeWithText("f/2.8").assertIsDisplayed()
            val slider = compose.onNodeWithTag("portraitApertureSlider")
            assertEquals(0, slider.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].steps)
            slider.performTouchInput {
                swipe(Offset(width * .45f, height * .5f), Offset(width * .59f, height * .5f), durationMillis = 320)
            }
            val dragValue = slider.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current
            assertTrue("continuous aperture value was $dragValue", dragValue in .53f..0.67f)
            val cloudToggle = compose.onNodeWithContentDescription("人像云端精修")
            cloudToggle.performClick()
            assertTrue(SettingsManager.cloudCameraFilters)
            cloudToggle.performClick()
            assertTrue(!SettingsManager.cloudCameraFilters)
            preview.performTouchInput { click(Offset(width * .45f, height * .4f)) }
            assertEquals(dragValue, slider.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current, .001f)
            fun shoot(): Pair<Int, Int> {
                val alreadySaved = portraits()
                compose.onNodeWithContentDescription("拍摄").performClick()
                compose.waitUntil(12_000) { (portraits() - alreadySaved).isNotEmpty() }
                val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                ctx.contentResolver.openInputStream((portraits() - alreadySaved).single())!!.use {
                    android.graphics.BitmapFactory.decodeStream(it, null, bounds)
                }
                compose.waitUntil(4_000) {
                    compose.onAllNodes(hasText("人像已保存", substring = true)).fetchSemanticsNodes().isNotEmpty()
                }
                return bounds.outWidth to bounds.outHeight
            }
            val full = shoot()
            compose.onNodeWithText("半身").performClick().assertIsSelected()
            compose.onNodeWithText("面部").performClick().assertIsSelected()
            val face = shoot()
            assertTrue("35mm=$full, 85mm=$face", full.first > 1000 && full.second > 1000 &&
                face.first > 300 && face.second > 300 && face.first.toFloat() / full.first in .38f..0.45f)
            compose.onNodeWithText("智能构图").performClick().assertIsSelected()
            compose.onNodeWithTag("poseReference").assertDoesNotExist()
            compose.onNodeWithTag("portraitAperture").assertDoesNotExist()
            zoomControl.assertExists()
            repeat(2) { zoomControl.performTouchInput { swipeRight() } }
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
            SettingsManager.cloudCameraFilters = cloud
            ApiClient.offlineCheck = offline
            (portraits() - beforePortrait).forEach { ctx.contentResolver.delete(it, null, null) }
        }
    }
}
