package com.example.mpfor200.camera

import com.example.mpfor200.camera.config.AspectRatioSpec
import com.example.mpfor200.camera.config.CameraUnifiedMode
import com.example.mpfor200.camera.config.CaptureEngineMode
import com.example.mpfor200.camera.config.ZoomRange
import com.example.mpfor200.imaging.analysisFrameSize
import com.example.mpfor200.tools.CameraHardware.Lens
import com.example.mpfor200.camera.pipeline.AutoCaptureAdvisor
import com.example.mpfor200.camera.pipeline.AutoStandardPath
import com.example.mpfor200.camera.pipeline.Burst30Metrics
import com.example.mpfor200.camera.pipeline.Burst30Controller
import com.example.mpfor200.camera.pipeline.BurstFusionEngine
import com.example.mpfor200.camera.pipeline.CameraExposureTelemetry
import com.example.mpfor200.camera.pipeline.CaptureAnomaly
import com.example.mpfor200.camera.pipeline.CaptureCapabilities
import com.example.mpfor200.camera.pipeline.CapturePlanResolver
import com.example.mpfor200.camera.pipeline.CaptureTelemetry
import com.example.mpfor200.camera.pipeline.CdfColorSync
import com.example.mpfor200.camera.pipeline.DngRawDecoder
import com.example.mpfor200.camera.pipeline.ExposureFrameRole
import com.example.mpfor200.camera.pipeline.ExposureFusionSession
import com.example.mpfor200.camera.pipeline.HdrBracketPlanner
import com.example.mpfor200.camera.pipeline.HdrBracketingEngine
import com.example.mpfor200.camera.pipeline.LinearRawImage
import com.example.mpfor200.camera.pipeline.MertensPyramidFusion
import com.example.mpfor200.camera.pipeline.MotionPhotoMuxer
import com.example.mpfor200.camera.pipeline.NightDurationMode
import com.example.mpfor200.camera.pipeline.NightExposurePlanner
import com.example.mpfor200.camera.pipeline.NightPlan
import com.example.mpfor200.camera.pipeline.NightQualityGate
import com.example.mpfor200.camera.pipeline.NightSceneProfile
import com.example.mpfor200.camera.pipeline.NightStreamSession
import com.example.mpfor200.camera.pipeline.PreviewMotionTracker
import com.example.mpfor200.camera.pipeline.RadianceToneProfile
import com.example.mpfor200.camera.pipeline.RawLocalHdr
import com.example.mpfor200.camera.pipeline.SceneAnalyzer
import com.example.mpfor200.camera.pipeline.SceneTier
import com.example.mpfor200.camera.pipeline.StabilityLevel
import com.example.mpfor200.camera.pipeline.StabilitySnapshot
import com.example.mpfor200.camera.pipeline.StabilityTracker
import com.example.mpfor200.camera.pipeline.StarletWaveletEnhance
import com.example.mpfor200.camera.pipeline.UltraHdrPipeline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random

class CameraProPipelineTest {

    @Test fun rawNightAlignsBetweenCoarseGridPointsAndHandlesEmptyInput() {
        assertEquals(null, MertensPyramidFusion.mergeLinearRawSequence(emptySequence()))
        val w = 432
        val h = 420
        val random = Random(193)
        val blocks = FloatArray(64 * 64) { random.nextFloat() * 0.5f + 0.1f }
        fun scene(x: Int, y: Int) = blocks[(y / 8) * 64 + x / 8] + x % 8 * 0.006f + y % 8 * 0.004f
        fun frame(dx: Int, dy: Int, bias: Float): LinearRawImage {
            val values = FloatArray(w * h) {
                scene((it % w - dx).coerceIn(0, w - 1), (it / w - dy).coerceIn(0, h - 1)) + bias
            }
            return LinearRawImage(w, h, values, values, values)
        }
        val frames = sequenceOf(frame(0, 0, -0.004f), frame(4, -2, 0.004f))
        val (merged, count) = requireNotNull(MertensPyramidFusion.mergeLinearRawSequence(frames))
        assertEquals(2, count)
        var residual = 0f
        for (y in 10 until h - 10) for (x in 10 until w - 10) {
            residual += abs(merged.g[y * w + x] - scene(x, y))
        }
        assertTrue("对齐后应抵消两帧相反的亮度偏差", residual / ((w - 20) * (h - 20)) < 0.0005f)
    }

    @Test fun guideFrameMatchesTheVisibleCropForEveryAspectAndOrientation() {
        for (spec in AspectRatioSpec.entries) {
            val bounds = spec.computeCropBounds(480, 640)
            val size = analysisFrameSize(480, 640, false, spec.previewAspect(), 1f)
            assertTrue(abs(size.first - bounds[2]) <= 1 && abs(size.second - bounds[3]) <= 1)
            val rotated = analysisFrameSize(640, 480, true, spec.previewAspect(), 1f)
            assertEquals(size.first to size.second, rotated.second to rotated.first)
        }
        // 16:9 的分析流必须先限制为 3:4 可见区域，再取中间的正方形。
        assertEquals(360 to 360, analysisFrameSize(1280, 720, true, 1f, 2f))
    }

    @Test fun zoomCrossesOneWithoutDeadZoneOrTelephotoConfusion() {
        val lenses = listOf(Lens("tele", "", 9f, 72f), Lens("wide", "", 2.31f, 15f), Lens("main", "", 5.56f, 24f))
        val dual = ZoomRange("main", lenses, 1f)
        val native = ZoomRange("main", lenses, 0.6f)
        assertFalse(ZoomRange("main", lenses.filter { it.id != "wide" }, 1f).hasWide)
        assertEquals(1f, dual.cameraZoom(0.5f), 0.0001f)
        assertEquals(0.6f, native.cameraZoom(0.5f), 0.0001f)
        for (z in listOf(0.5f, 0.7f, 0.96f, 0.998f, 0.999f, 1f, 1.001f, 2f, 120f)) {
            assertEquals(if (z < 1f) "wide" else "main", dual.lensId(z))
            assertEquals("main", native.lensId(z))
            for (range in listOf(dual, native)) {
                assertEquals(z, range.displayZoom(range.cameraZoom(z), range.lensId(z)), 0.0001f)
            }
        }
        assertEquals(24f, dual.equivalentMm(dual.cameraZoom(0.9999f), "wide"), 0.01f)
    }

    @Test fun decoupledPixelTierAndAgentSuppressionRules() {
        assertEquals("fast", CaptureEngineMode.FAST.id)
        assertEquals("一瞬闪拍", CaptureEngineMode.FAST.label)
        assertEquals(0, CaptureEngineMode.FAST.effectiveTier(200))
        assertEquals(32, CaptureEngineMode.LIVE.effectiveTier(32))
        assertEquals(0, CaptureEngineMode.LIVE.effectiveTier(200))
        assertEquals(50, CaptureEngineMode.HQ.effectiveTier(50))
        assertEquals(200, CaptureEngineMode.NIGHT_ART.effectiveTier(200))

        for (mode in CaptureEngineMode.entries) {
            if (mode != CaptureEngineMode.STANDARD && mode != CaptureEngineMode.FAST) {
                assertFalse(mode.supportsFlashPulse(0))
            }
        }
        assertFalse(CaptureEngineMode.STANDARD.supportsFlashPulse(50))
        assertFalse(CaptureEngineMode.STANDARD.supportsAgent(200, false))
        assertFalse(CaptureEngineMode.STANDARD.supportsAgent(0, false, localNightOnly = true))
        assertFalse(CaptureEngineMode.NIGHT_ART.supportsAgent(0, true))
        assertFalse(CaptureEngineMode.NIGHT_ART.supportsAgent(0, false, localNightOnly = true))
        assertTrue(CaptureEngineMode.NIGHT_ART.supportsAgent(0, false, localNightOnly = false))
    }

    @Test fun shortHighlightRespectsMotionLimitEvenWithSlowMetering() {
        val telemetry = CameraExposureTelemetry(exposureNs = 400_000_000L, iso = 1200,
            hasLiveMetering = true, supportsManualSensor = true, aeCompStep = 1f / 3f)
        val shot = NightExposurePlanner.buildShotSpec(telemetry, ExposureFrameRole.SHORT_HIGHLIGHT,
            -1f, 20_000_000L, false)
        assertEquals(20_000_000L, shot.targetExposureNs)
        assertTrue(shot.targetIso <= telemetry.iso)
        assertEquals(-2, telemetry.evOffsetToAeCompIndex(-0.6f))
        assertEquals(2, telemetry.evOffsetToAeCompIndex(0.6f))
    }

    // ==================== 1. 画幅比例几何裁切 ====================

    @Test
    fun aspectRatio_xpan65x24_cropsWideCentered() {
        val b = AspectRatioSpec.XPAN_65_24.computeCropBounds(4096, 3072)
        // left, top, width, height
        assertEquals(0, b[0])
        assertEquals(4096, b[2])
        val ratio = b[2].toFloat() / b[3].toFloat()
        assertEquals(65f / 24f, ratio, 0.02f)
        // 垂直居中
        assertEquals((3072 - b[3]) / 2, b[1])
    }

    @Test
    fun aspectRatio_squareAndFull() {
        val sq = AspectRatioSpec.RATIO_1_1.computeCropBounds(3000, 4000)
        assertEquals(3000, sq[2])
        assertEquals(3000, sq[3])
        assertEquals(500, sq[1])

        val full = AspectRatioSpec.FULL.computeCropBounds(3000, 4000)
        assertEquals(0, full[0])
        assertEquals(0, full[1])
        assertEquals(3000, full[2])
        assertEquals(4000, full[3])
    }

    // ==================== 2. 场景感知 EV100 + 滞回分级 + 锐度/噪声 ====================

    @Test
    fun sceneAnalyzer_ev100AndHysteresisTier() {
        // 标准晴天 Sunny 16: f/16, 1/100s (10_000_000ns), ISO 100 -> EV100 ≈ 14.64
        val sunnyEv = SceneAnalyzer.computeEv100(exposureNs = 10_000_000L, iso = 100, aperture = 16f)
        assertTrue("晴天 EV100 应高于 13，实际=$sunnyEv", sunnyEv > 13f)
        assertEquals(SceneTier.DAYLIGHT, SceneAnalyzer.classifyTier(sunnyEv, null))

        // 暗夜: f/1.8, 1/15s (66_666_667ns), ISO 3200 -> EV100 ≈ 0.6
        val nightEv = SceneAnalyzer.computeEv100(exposureNs = 66_666_667L, iso = 3200, aperture = 1.8f)
        assertTrue("暗夜 EV100 应低于 2.2，实际=$nightEv", nightEv < 2.2f)
        assertEquals(SceneTier.DARK, SceneAnalyzer.classifyTier(nightEv, null))

        // 滞回防抖：当前处于 DIM 时，EV100 稍微越过 6.0 阈值（6.2）不应立刻抖回 INDOOR
        assertEquals(SceneTier.DIM, SceneAnalyzer.classifyTier(6.2f, SceneTier.DIM))
        assertEquals(SceneTier.INDOOR, SceneAnalyzer.classifyTier(6.8f, SceneTier.DIM))
    }

    @Test
    fun sceneAnalyzer_sharpnessRanksCrispHigherThanBlurry() {
        val w = 64
        val h = 64
        val crisp = makeCheckerboard(w, h, block = 4)
        val blurry = boxBlur3x3(crisp, w, h)
        val sCrisp = SceneAnalyzer.estimateSharpness(crisp, w, h)
        val sBlurry = SceneAnalyzer.estimateSharpness(blurry, w, h)
        assertTrue("清晰图锐度($sCrisp)必须明显高于模糊图($sBlurry)", sCrisp > sBlurry * 2f)
    }

    // ==================== 3. 多帧融合 + Starlet 空洞小波 ====================

    @Test
    fun burstFusion_reducesNoiseVarianceOnShiftedStack() {
        val w = 64
        val h = 64
        val clean = makeSmoothGradientWithEdge(w, h)
        val rng = Random(42)

        // 构造 4 帧含独立高斯噪声且有轻微 1px 位移的连拍栈
        val frames = listOf(0 to 0, 1 to 0, 0 to 1, -1 to 0).map { (dx, dy) ->
            addNoise(shiftPixels(clean, w, h, dx, dy), sigma = 14f, rng = rng)
        }
        val (fused, report) = BurstFusionEngine.fusePixels(frames, w, h, applyStarlet = true)
        assertEquals(4, report.totalFrames)
        assertTrue("至少融合 2 帧以上，实际=${report.usedFrames}", report.usedFrames >= 2)

        // 在中心平坦区衡量噪声标准差应显著下降
        val singleErr = centerRegionRmse(frames[report.refIndex], clean, w, h)
        val fusedErr = centerRegionRmse(fused, clean, w, h)
        assertTrue(
            "多帧融合+Starlet 误差($fusedErr)应显著低于单帧($singleErr)",
            fusedErr < singleErr * 0.85f
        )
    }

    @Test
    fun starletWavelet_preservesImageRangeAndRunsCleanly() {
        val w = 48
        val h = 48
        val px = makeSmoothGradientWithEdge(w, h)
        StarletWaveletEnhance.enhance(px, w, h, noiseSigma = 0.03f)
        // 验证所有像素 alpha 与 RGB 完整有效无溢出
        for (p in px) {
            assertEquals(0xFF, p ushr 24)
        }
    }

    // ==================== 4. 夜景 ART 流式累加 ====================

    @Test
    fun nightStreamSession_rejectsBlurryOutlierAndProtectsHighlights() {
        val w = 48
        val h = 48
        val crisp = makeNightScene(w, h)
        val severelyBlurred = boxBlur3x3(boxBlur3x3(boxBlur3x3(crisp, w, h), w, h), w, h)

        val session = NightStreamSession(w, h)
        assertTrue(session.addFrame(crisp))
        assertTrue(session.addFrame(crisp))
        val acceptedBlurry = session.addFrame(severelyBlurred)
        assertFalse("严重糊帧应被质量门控拦截", acceptedBlurry)

        val (out, stats) = session.finishPixels(boost = 1.4f)
        assertEquals(2, stats.acceptedFrames)
        assertEquals(1, stats.droppedFrames)
        assertEquals(w * h, out.size)

        // 验证规划器：极暗且手持稳定时帧数更多
        val steadyDark = NightPlan.plan(ev100 = 0.2f, steady = true)
        val shakyBright = NightPlan.plan(ev100 = 4.0f, steady = false)
        assertTrue(steadyDark.targetFrames > shakyBright.targetFrames)
    }

    // ==================== 5. HQ RAW 线性域局部 HDR ====================

    @Test
    fun rawLocalHdr_normalizesCcmRowsAndPreventsHighlightClipping() {
        val rawCcm = floatArrayOf(
            1.6f, -0.4f, 0.0f,
            -0.2f, 1.4f, 0.0f,
            0.0f, -0.3f, 1.5f
        )
        val norm = RawLocalHdr.normalizeCcmRows(rawCcm)
        for (r in 0 until 3) {
            val sum = norm[r * 3] + norm[r * 3 + 1] + norm[r * 3 + 2]
            assertEquals(1f, sum, 1e-4f)
        }

        val w = 32
        val h = 32
        val px = makeNightScene(w, h)
        RawLocalHdr.applyLocalHdr(px, w, h)
        for (p in px) {
            assertEquals(0xFF, p ushr 24)
        }
    }

    // ==================== 6. LiveArt CDF 影调同步 + Motion Photo XMP 封装 ====================

    @Test
    fun liveArt_cdfSyncAndMotionPhotoXmpInjection() {
        val w = 32
        val h = 32
        // 源偏暗，目标静态成片偏亮 -> CDF LUT 应单调递增且整体提亮
        val dark = IntArray(w * h) { argb(60, 50, 40) }
        val bright = IntArray(w * h) { argb(180, 170, 160) }
        val lut = CdfColorSync.buildLut(dark, bright)
        val synced = CdfColorSync.applyLut(dark, lut)
        val syncedR = (synced[0] shr 16) and 0xFF
        assertTrue("CDF 同步后亮度($syncedR)应向静态成片靠拢 (> 120)", syncedR > 120)

        // 构造极简合法 JPEG (SOI + payload + EOI) 与伪 MP4 尾流
        val fakeJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte())
        val fakeMp4 = "FAKE_FTYP_MP4_PAYLOAD_1234567890".toByteArray(Charsets.UTF_8)
        val muxed = MotionPhotoMuxer.buildMotionPhotoBytes(fakeJpeg, fakeMp4, presentationTimestampUs = 1_500_000L)

        // 1. 头部仍是 JPEG SOI + APP1 XMP 标记
        assertEquals(0xFF.toByte(), muxed[0])
        assertEquals(0xD8.toByte(), muxed[1])
        assertEquals(0xFF.toByte(), muxed[2])
        assertEquals(0xE1.toByte(), muxed[3])

        // 2. XMP 中包含标准 Google MotionPhoto 与精准 MicroVideoOffset
        val text = String(muxed, Charsets.UTF_8)
        assertTrue(text.contains("GCamera:MotionPhoto=\"1\""))
        assertTrue(text.contains("GCamera:MicroVideoOffset=\"${fakeMp4.size}\""))
        assertTrue(text.contains("Item:Length=\"${fakeMp4.size}\""))

        // 3. 文件末尾逐字节等于原始 MP4 字节流
        val tail = muxed.copyOfRange(muxed.size - fakeMp4.size, muxed.size)
        assertTrue(tail.contentEquals(fakeMp4))
    }

    // ==================== 7. 四档稳定度追踪 + 稳手十字线 ====================

    @Test
    fun stabilityTracker_classifiesTripodSteadyHandheldShakyAndTracksCrosshair() {
        val tracker = StabilityTracker()
        // 持续静置 1.5s -> 识别为三脚架静置
        var ts = 1_000_000_000L
        var now = 1000L
        repeat(20) {
            tracker.onAccelerometer(0f, 9.81f, 0f, now)
            tracker.onGyroscope(0.002f, -0.001f, 0.001f, ts, now)
            ts += 80_000_000L
            now += 80L
        }
        assertEquals(StabilityLevel.TRIPOD, tracker.snapshot.level)

        // 开启拍摄十字线追踪并施加明显偏航手抖 -> 切换为 SHAKY 且十字线产生正向漂移
        tracker.setCaptureTracking(true)
        repeat(10) {
            tracker.onGyroscope(0.05f, 0.45f, 0.02f, ts, now)
            ts += 50_000_000L
            now += 50L
        }
        assertEquals(StabilityLevel.SHAKY, tracker.snapshot.level)
        assertTrue("偏航角速度应驱动十字线水平漂移，实际=${tracker.snapshot.driftX}", tracker.snapshot.driftX > 0.25f)
    }

    // ==================== 8. 自适应夜景长短曝光规划 & 途中防抖降速 ====================

    @Test
    fun nightExposurePlanner_adaptsProfilesAndShortensOnShake() {
        val darkTelemetry = CameraExposureTelemetry(
            exposureNs = 33_333_333L, // 1/30s
            iso = 3200,
            aperture = 1.8f,
            ev100 = 0.2f,
            sceneTier = SceneTier.DARK,
            hasLiveMetering = true,
            supportsManualSensor = true,
            minExposureNs = 100_000L,
            maxExposureNs = 1_000_000_000L,
            minIso = 50,
            maxIso = 6400
        )

        val steadyDark = NightExposurePlanner.plan(darkTelemetry, StabilityLevel.STEADY)
        assertEquals(NightSceneProfile.EXTREME_DARK, steadyDark.profile)
        assertTrue("应包含短曝高光保护帧", steadyDark.shortFrameCount >= 1)
        assertTrue("应包含多帧长曝暗部帧", steadyDark.longFrameCount >= 4)
        assertTrue(
            "自适应长曝累计进光(${steadyDark.totalExposureSec}s)应大幅超过传统 8×1/30s (0.27s)",
            steadyDark.totalExposureSec > 1.0f
        )

        // 3s 和 10s 共用基于场景的采集策略，且旧 AUTO/MAX 配置迁移为 3s
        val cloud10sPlan = NightExposurePlanner.plan(darkTelemetry, StabilityLevel.STEADY, durationMode = NightDurationMode.CLOUD_10S)
        assertEquals(steadyDark.frameCount, cloud10sPlan.frameCount)
        assertEquals(NightDurationMode.LOCAL_3S, NightDurationMode.fromStored("AUTO"))
        assertEquals(NightDurationMode.LOCAL_3S, NightDurationMode.fromStored("MAX"))
        assertEquals(NightDurationMode.CLOUD_10S, NightDurationMode.fromStored("10s"))

        // 三脚架静置应启用长曝光方案（单帧 >= 500ms）
        val tripodPlan = NightExposurePlanner.plan(darkTelemetry, StabilityLevel.TRIPOD)
        assertEquals(NightSceneProfile.TRIPOD_LONG, tripodPlan.profile)
        val longestTripodShutter = tripodPlan.shots.maxOf { it.targetExposureNs }
        assertTrue("三脚架单帧应达长曝级 (>= 500ms)，实际=${longestTripodShutter / 1_000_000}ms", longestTripodShutter >= 500_000_000L)

        // 夜间人像单帧快门受控 <= 80ms 防人脸糊掉
        val portraitPlan = NightExposurePlanner.plan(darkTelemetry, StabilityLevel.STEADY, portraitMode = true)
        assertEquals(NightSceneProfile.NIGHT_PORTRAIT, portraitPlan.profile)
        assertTrue(portraitPlan.shots.all { it.targetExposureNs <= 85_000_000L })

        // 途中抖动降速：长曝帧应自动压短快门至 <= 66ms
        val longShot = steadyDark.shots.first { it.role == ExposureFrameRole.LONG_SHADOW }
        val adapted = NightExposurePlanner.adaptShotForShake(longShot, darkTelemetry, StabilityLevel.SHAKY)
        assertTrue("抖动降速后快门应 <= 66ms，实际=${adapted.targetExposureNs / 1_000_000}ms", adapted.targetExposureNs <= 66_000_000L)
        assertTrue("降速后应相应提高 ISO 补偿", adapted.targetIso >= longShot.targetIso)
    }

    // ==================== 9. 多帧 HDR+ 包围规划与真实高光恢复 + 暗部降噪 ====================

    @Test
    fun hdrBracketPlanner_and_hdrEngine_recoverHighlightsAndLiftShadows() {
        val brightBacklit = CameraExposureTelemetry(
            exposureNs = 8_000_000L,
            iso = 100,
            aperture = 1.8f,
            ev100 = 8.6f,
            sceneTier = SceneTier.INDOOR,
            hasLiveMetering = true,
            supportsManualSensor = true
        )
        val fastHdr = HdrBracketPlanner.plan(brightBacklit, StabilityLevel.SHAKY)
        val stdHdr = HdrBracketPlanner.plan(brightBacklit, StabilityLevel.HANDHELD)
        val tripodHdr = HdrBracketPlanner.plan(brightBacklit, StabilityLevel.TRIPOD)
        assertEquals(3, fastHdr.frameCount)
        assertEquals(5, stdHdr.frameCount)
        assertEquals(6, tripodHdr.frameCount)
        assertTrue(tripodHdr.evSpanStops > stdHdr.evSpanStops)

        // 构造真实 HDR 场景（线性辐照度最高 3.6：0EV 与 +2EV 灯牌完全死白截断，仅 -2EV 保留网格纹理；暗部 0.03）
        val w = 64
        val h = 64
        val sceneLin = FloatArray(w * h) { i ->
            val x = i % w
            val y = i / w
            when {
                // 高光灯牌区（内含 2.2 / 3.6 交替棋盘格纹理，在 0EV 全裁成 1.0 死白）
                x in 22..42 && y in 12..28 -> if (((x / 3) + (y / 3)) % 2 == 0) 3.6f else 1.8f
                // 暗部阴影区
                y > 38 -> 0.035f
                // 中灰背景
                else -> 0.25f
            }
        }
        val rng = Random(2026)
        val fUnder = renderLinearScene(sceneLin, relExp = 0.25f, noiseSigma = 0.008f, rng = rng) // -2EV
        val fMid = renderLinearScene(sceneLin, relExp = 1.0f, noiseSigma = 0.014f, rng = rng)    // 0EV
        val fOver = renderLinearScene(sceneLin, relExp = 3.5f, noiseSigma = 0.010f, rng = rng)   // +1.8EV

        val (hdrOut, stats) = HdrBracketingEngine.fuseBracketPixels(
            frames = listOf(fUnder, fMid, fOver),
            relativeExposures = listOf(0.25f, 1.0f, 3.5f),
            width = w,
            height = h,
            applyStarlet = false,
            calibrateExposureRatio = false
        )
        assertEquals(3, stats.acceptedFrames)
        assertEquals(1, stats.shortFramesUsed)
        assertEquals(1, stats.longFramesUsed)
        assertTrue(
            "短曝帧应重建出 > 2.2 的真实高光线性辐照度，实际=${stats.maxRecoveredRadiance}",
            stats.maxRecoveredRadiance > 2.2f
        )

        // 验证 0EV 在高光区已死白无纹理，而 HDR 融合结果在灯牌内部恢复了明暗层次对比
        val midLampMinMax = regionMinMaxLuma(fMid, w, 24..40, 14..26)
        val hdrLampMinMax = regionMinMaxLuma(hdrOut, w, 24..40, 14..26)
        assertTrue("0EV 原图灯牌应几乎死白 (${midLampMinMax.second - midLampMinMax.first})", (midLampMinMax.second - midLampMinMax.first) <= 8)
        assertTrue(
            "HDR 融合后灯牌应恢复明显纹理反差，实际=${hdrLampMinMax.second - hdrLampMinMax.first}",
            (hdrLampMinMax.second - hdrLampMinMax.first) >= 12
        )
    }

    // ==================== 10. 跨曝光配准 + 3×3 局部块去鬼影验证 ====================

    @Test
    fun exposureFusion_suppressesMovingGhostInBracketedLongFrame() {
        val w = 64
        val h = 64
        val staticBg = FloatArray(w * h) { i ->
            val x = i % w
            val y = i / w
            // 带棋盘结构边缘的暗街背景
            if (((x / 6) + (y / 6)) % 2 == 0) 0.16f else 0.08f
        }
        val movingFrameLin = staticBg.copyOf()
        // 在长曝帧右侧放入一个突然闯入的极亮移动行人块（应该被 3×3 去鬼影抑制！）
        for (y in 20..44) {
            for (x in 38..54) {
                movingFrameLin[y * w + x] = 0.48f
            }
        }
        val rng = Random(7)
        val refPx = renderLinearScene(staticBg, relExp = 1.0f, noiseSigma = 0.005f, rng = rng)
        val ghostPx = renderLinearScene(movingFrameLin, relExp = 2.0f, noiseSigma = 0.005f, rng = rng)

        val session = ExposureFusionSession(w, h)
        assertTrue(session.addFrame(refPx, relativeExposure = 1.0f, role = ExposureFrameRole.ANCHOR_MID, calibrateExposureRatio = false))
        assertTrue(session.addFrame(ghostPx, relativeExposure = 2.0f, role = ExposureFrameRole.LONG_SHADOW, calibrateExposureRatio = false))
        val (out, stats) = session.finishPixels(profile = RadianceToneProfile.HDR_NATURAL, boost = 1.0f, applyStarlet = false)
        assertEquals(2, stats.acceptedFrames)

        // 对比无移动的左侧对称区域与移动行人闯入的右侧区域平均亮度：去鬼影生效时两者应接近而非出现大白块
        val leftMean = regionMeanLuma(out, w, 10..26, 22..42)
        val rightGhostMean = regionMeanLuma(out, w, 40..52, 22..42)
        assertTrue(
            "3×3 局部去鬼影应抑制闯入亮块残影（左=$leftMean, 右=$rightGhostMean）",
            abs(rightGhostMean - leftMean) < 28f
        )
    }

    // ==================== 11. 夜景暗部平滑提亮与零死黑红斑回归测试 ====================

    @Test
    fun nightStreamSession_liftsDarkShadowsSmoothlyWithoutCrushingBlacks() {
        val w = 48
        val h = 48
        // 模拟极暗弱光下的暗棕墙面（RGB 约 18,14,12 — 旧版 BP_MAX=0.004 会把 G/B 截成 0 形成红黑斑！）
        val darkScene = IntArray(w * h) { i ->
            val x = i % w
            val y = i / w
            val r = (14 + (x * 16) / w).coerceIn(0, 255)
            val g = (11 + (x * 13) / w).coerceIn(0, 255)
            val b = (10 + (x * 11) / w).coerceIn(0, 255)
            if (x in 36..44 && y in 36..44) argb(235, 225, 200) else argb(r, g, b)
        }
        val session = NightStreamSession(w, h)
        assertTrue(session.addFrame(darkScene))
        assertTrue(session.addFrame(darkScene))
        val (out, _) = session.finishPixels(boost = 1.25f)

        // 暗部左侧像素必须被平滑提亮（> 25）且绝不能把 G/B 裁成 0 产生红斑
        val darkSample = out[10 * w + 6]
        val r = (darkSample shr 16) and 0xFF
        val g = (darkSample shr 8) and 0xFF
        val b = darkSample and 0xFF
        assertTrue("夜景暗部应明显提亮，实际 RGB=($r,$g,$b)", g > 25 && b > 20)
        assertTrue("暗部不应出现 G/B 归零偏红斑块，实际 RGB=($r,$g,$b)", r - b < 35)
    }

    private fun renderLinearScene(sceneLin: FloatArray, relExp: Float, noiseSigma: Float, rng: Random): IntArray {
        return IntArray(sceneLin.size) { i ->
            val n = (rng.nextFloat() + rng.nextFloat() - 1f) * noiseSigma
            val v = (sceneLin[i] * relExp + n).coerceIn(0f, 1f)
            val s = NightStreamSession.linearToSrgb(v)
            argb(s, s, s)
        }
    }

    private fun regionMinMaxLuma(px: IntArray, w: Int, xs: IntRange, ys: IntRange): Pair<Int, Int> {
        var mn = 255
        var mx = 0
        for (y in ys) {
            for (x in xs) {
                val r = (px[y * w + x] shr 16) and 0xFF
                if (r < mn) mn = r
                if (r > mx) mx = r
            }
        }
        return mn to mx
    }

    private fun regionMeanLuma(px: IntArray, w: Int, xs: IntRange, ys: IntRange): Float {
        var sum = 0.0
        var cnt = 0
        for (y in ys) {
            for (x in xs) {
                sum += (px[y * w + x] shr 16) and 0xFF
                cnt++
            }
        }
        return (sum / cnt.coerceAtLeast(1)).toFloat()
    }

    // ==================== 辅助合成测试图像 ====================

    private fun argb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

    private fun makeCheckerboard(w: Int, h: Int, block: Int): IntArray = IntArray(w * h) { i ->
        val x = i % w
        val y = i / w
        val v = if (((x / block) + (y / block)) % 2 == 0) 220 else 35
        argb(v, v, v)
    }

    private fun makeSmoothGradientWithEdge(w: Int, h: Int): IntArray = IntArray(w * h) { i ->
        val x = i % w
        val y = i / w
        val v = if (x > w / 2) 150 + (y * 30 / h) else 90 + (y * 20 / h)
        argb(v, v, v)
    }

    private fun makeNightScene(w: Int, h: Int): IntArray = IntArray(w * h) { i ->
        val x = i % w
        val y = i / w
        // 暗背景 + 中央高亮暖光灯牌 + 锐利建筑边缘
        when {
            x in (w / 2 - 4)..(w / 2 + 4) && y in (h / 2 - 4)..(h / 2 + 4) -> argb(255, 220, 140)
            ((x / 3) + (y / 3)) % 2 == 0 && x in 10..(w - 10) -> argb(55, 48, 42)
            else -> argb(18, 20, 26)
        }
    }

    private fun boxBlur3x3(src: IntArray, w: Int, h: Int): IntArray {
        val out = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                var r = 0
                var g = 0
                var b = 0
                var c = 0
                for (dy in -1..1) {
                    val ny = (y + dy).coerceIn(0, h - 1)
                    for (dx in -1..1) {
                        val nx = (x + dx).coerceIn(0, w - 1)
                        val p = src[ny * w + nx]
                        r += (p shr 16) and 0xFF
                        g += (p shr 8) and 0xFF
                        b += p and 0xFF
                        c++
                    }
                }
                out[y * w + x] = argb(r / c, g / c, b / c)
            }
        }
        return out
    }

    private fun shiftPixels(src: IntArray, w: Int, h: Int, dx: Int, dy: Int): IntArray = IntArray(w * h) { i ->
        val x = ((i % w) - dx).coerceIn(0, w - 1)
        val y = ((i / w) - dy).coerceIn(0, h - 1)
        src[y * w + x]
    }

    private fun addNoise(src: IntArray, sigma: Float, rng: Random): IntArray = IntArray(src.size) { i ->
        val p = src[i]
        // Box-Muller 近似高斯噪声
        val n = ((rng.nextFloat() + rng.nextFloat() + rng.nextFloat() - 1.5f) * 2f * sigma).roundToInt()
        argb(
            (((p shr 16) and 0xFF) + n).coerceIn(0, 255),
            (((p shr 8) and 0xFF) + n).coerceIn(0, 255),
            ((p and 0xFF) + n).coerceIn(0, 255)
        )
    }

    private fun centerRegionRmse(a: IntArray, b: IntArray, w: Int, h: Int): Float {
        var sq = 0.0
        var cnt = 0
        for (y in 8 until h - 8) {
            for (x in 8 until w - 8) {
                // 避开正中阶跃边界，专注衡量去噪稳定性
                if (abs(x - w / 2) <= 2) continue
                val pa = (a[y * w + x] shr 16) and 0xFF
                val pb = (b[y * w + x] shr 16) and 0xFF
                val d = (pa - pb).toDouble()
                sq += d * d
                cnt++
            }
        }
        return sqrt(sq / cnt.coerceAtLeast(1)).toFloat()
    }

    @Test
    fun dngRawDecoderParses16BitGbrgDngAndEncodes16BitPng() {
        val rawW = 64
        val rawH = 48
        val dngBytes = buildMinimalGbrgDng(rawW, rawH)
        val decoded = DngRawDecoder.decodeBytes(dngBytes)
        assertTrue("DNG 解码不应为空", decoded != null)
        val raw = decoded!!
        assertEquals(rawW / 2, raw.width)
        assertEquals(rawH / 2, raw.height)
        assertEquals(90, raw.rotationDegrees)
        assertTrue("有效线性位深应接近 10-bit: ${raw.effectiveBitDepth}", raw.effectiveBitDepth > 9.5f)

        // 左半暗区 vs 右半亮区线性比例验证
        var leftLum = 0.0
        var rightLum = 0.0
        var lc = 0
        var rc = 0
        for (y in 2 until raw.height - 2) {
            for (x in 2 until raw.width - 2) {
                val i = y * raw.width + x
                val lum = 0.2126 * raw.r[i] + 0.7152 * raw.g[i] + 0.0722 * raw.b[i]
                if (x < raw.width / 2) {
                    leftLum += lum; lc++
                } else {
                    rightLum += lum; rc++
                }
            }
        }
        val leftMean = leftLum / lc
        val rightMean = rightLum / rc
        assertTrue("右半亮区 ($rightMean) 应显著亮于左半暗区 ($leftMean)", rightMean > leftMean * 6.0)

        // 旋正验证
        val rotated = DngRawDecoder.rotateIfNeeded(raw)
        assertEquals(raw.height, rotated.width)
        assertEquals(raw.width, rotated.height)
        assertEquals(0, rotated.rotationDegrees)

        // 16-bit 无损 RGB PNG 编码格式验证
        val png = DngRawDecoder.encodeLinear16BitPng(rotated, maxVal = 2.0f)
        assertTrue("PNG 字节流过短", png.size > 64)
        assertEquals(0x89.toByte(), png[0])
        assertEquals('P'.code.toByte(), png[1])
        assertEquals('N'.code.toByte(), png[2])
        assertEquals('G'.code.toByte(), png[3])
        // IHDR: offset 12..15 = "IHDR", bitDepth at 24 = 16, colorType at 25 = 2 (RGB)
        assertEquals('I'.code.toByte(), png[12])
        assertEquals('H'.code.toByte(), png[13])
        assertEquals(16.toByte(), png[24])
        assertEquals(2.toByte(), png[25])
    }

    @Test
    fun mertensPyramidFusionInstantHdrLiftsDarkRoomAndPreservesBrightScreen() {
        val w = 128
        val h = 96
        val n = w * h
        val r = FloatArray(n) { 0.008f }
        val g = FloatArray(n) { 0.008f }
        val b = FloatArray(n) { 0.009f }

        // 右上角高亮电脑屏幕（0.92 线性）+ 屏幕内深色文字条（0.18 线性）
        for (y in 20 until 72) {
            for (x in 52 until 114) {
                val i = y * w + x
                val isTextBar = (y in 34..38 || y in 46..50 || y in 58..62) && (x in 62..104)
                val v = if (isTextBar) 0.18f else 0.92f
                r[i] = v
                g[i] = v
                b[i] = v
            }
        }
        val raw = LinearRawImage(w, h, r, g, b, rotationDegrees = 0, effectiveBitDepth = 10f)
        val out = MertensPyramidFusion.developRawInstantHdr(raw)
        assertEquals(n, out.size)

        fun regionLuma(x0: Int, y0: Int, x1: Int, y1: Int): Double {
            var s = 0.0; var c = 0
            for (y in y0 until y1) {
                for (x in x0 until x1) {
                    val p = out[y * w + x]
                    s += 0.299 * ((p shr 16) and 0xFF) + 0.587 * ((p shr 8) and 0xFF) + 0.114 * (p and 0xFF)
                    c++
                }
            }
            return s / c.coerceAtLeast(1)
        }

        val darkWall = regionLuma(4, 4, 42, 90)
        val screenWhite = regionLuma(62, 24, 104, 32)
        val screenText = regionLuma(64, 35, 102, 38)
        assertTrue("暗室墙面应显著提亮（非死黑）: $darkWall", darkWall > 42.0)
        assertTrue("亮屏应保持高亮清晰: $screenWhite", screenWhite > 155.0)
        assertTrue(
            "亮屏内深色文字应保持高对比度可读（bg=$screenWhite, text=$screenText）",
            screenWhite - screenText > 40.0
        )
    }

    @Test
    fun mertensPyramidFusionMergesMultiFrameLinearRawAndReducesNoise() {
        val w = 96
        val h = 72
        val n = w * h
        val baseSignal = FloatArray(n) { i ->
            val x = i % w
            val y = i / w
            // 暗部纹理，便于线性配准
            val pattern = if (((x / 12) + (y / 12)) % 2 == 0) 0.032f else 0.018f
            pattern
        }
        val frames = (0 until 4).map { k ->
            val r = FloatArray(n)
            val g = FloatArray(n)
            val b = FloatArray(n)
            var seed = 1337L + k * 9973L
            for (i in 0 until n) {
                seed = (seed * 6364136223846793005L + 1442695040888963407L)
                val noise = (((seed ushr 33).toInt() and 0xFFFF) / 65535f - 0.5f) * 0.014f
                val v = (baseSignal[i] + noise).coerceAtLeast(0f)
                r[i] = v; g[i] = v; b[i] = v
            }
            LinearRawImage(w, h, r, g, b, rotationDegrees = 0, effectiveBitDepth = 10f)
        }
        val (merged, used) = MertensPyramidFusion.mergeLinearRawStack(frames)
        assertEquals(4, used)

        fun mse(img: LinearRawImage): Double {
            var s = 0.0
            for (i in 0 until n) {
                val d = img.g[i] - baseSignal[i]
                s += d * d
            }
            return s / n
        }

        val singleMse = mse(frames[0])
        val mergedMse = mse(merged)
        assertTrue(
            "4 帧线性合并后均方噪声 ($mergedMse) 应远低于单帧 ($singleMse)",
            mergedMse < singleMse * 0.50
        )
    }

    @Test
    fun ultraHdrPipeline_rawGainMapHighlightsBrightRegionAndKeepsShadowsZero() {
        val w = 64
        val h = 48
        val n = w * h
        val r = FloatArray(n) { 0.05f }
        val g = FloatArray(n) { 0.05f }
        val b = FloatArray(n) { 0.05f }
        // 右侧亮灯区（线性亮度 1.4）
        for (y in 8 until 40) {
            for (x in 36 until 58) {
                val i = y * w + x
                r[i] = 1.4f; g[i] = 1.4f; b[i] = 1.4f
            }
        }
        val raw = LinearRawImage(w, h, r, g, b)
        val (gw, gh, plane) = UltraHdrPipeline.computeRawGainMapPlane(raw, maxRatio = 3.5f)
        assertEquals(w / 2, gw)
        assertEquals(h / 2, gh)

        // 暗部左侧应保持为 0（不抬亮暗部防灰雾）
        val darkGain = plane[(gh / 2) * gw + 4].toInt() and 0xFF
        // 亮部右侧应显著激活（> 160 / 255，触发 OLED 亮部激发）
        val brightGain = plane[(gh / 2) * gw + (gw * 3 / 4)].toInt() and 0xFF
        assertTrue("暗部增益图应接近 0，避免暗部漂灰: $darkGain", darkGain <= 2)
        assertTrue("高光区增益图应强激活以触发 OLED HDR 激发: $brightGain", brightGain > 160)
    }

    // ==================== 11. 拍摄时延埋点、夜景质检门槛、自动决策与 HDR/高像素冲突规则 ====================

    @Test
    fun captureTelemetry_groupsPercentilesAndIsolatesAnomalies() {
        CaptureTelemetry.clear()
        val latencies = listOf(320L, 410L, 520L, 640L, 1180L)
        latencies.forEachIndexed { idx, ms ->
            val tr = CaptureTelemetry.start("j$idx", "0", "std", "single", true, 0, nowMs = 1000L)
            tr.markFirstFrame(1000L + ms / 2)
            tr.markOpenable(1000L + ms, 4096, 3072)
            tr.markFinalPublish(1000L + ms, 4096, 3072)
            tr.commit(1000L + ms)
        }
        // 异常记录不混入常规分位
        val anom = CaptureTelemetry.start("anom", "0", "std", "single", true, 0, nowMs = 2000L)
        anom.markAnomaly(CaptureAnomaly.LENS_NOT_READY)
        anom.commit(2050L)

        val summaries = CaptureTelemetry.summarizeByGroup()
        val stdGroup = summaries.first { it.groupKey == "std:single:hdr:lens0" }
        assertEquals(5, stdGroup.count)
        assertEquals(1, stdGroup.anomalyCount)
        assertEquals(520.0, stdGroup.p50OpenableMs, 0.1)
        assertEquals(1180.0, stdGroup.p95OpenableMs, 0.1)
        assertEquals(0.20, stdGroup.over1000MsRatio, 0.01)

        CaptureTelemetry.recordBurst30(
            Burst30Metrics("B1", "0", 30, 30, 180L, 140.0, 4240L, 5100L, false)
        )
        assertEquals(1, CaptureTelemetry.snapshotBurst30().size)
        CaptureTelemetry.clear()
    }

    @Test
    fun nightQualityGate_adoptsCleanCloudAndRejectsDarkCheatOrCast() {
        val w = 96
        val h = 96
        val rng = Random(2026)
        // 构造含暗部彩噪 + 清晰中亮边缘的本地基线图
        val localPx = IntArray(w * h)
        val cleanCloudPx = IntArray(w * h)
        val darkCheatPx = IntArray(w * h)
        val castCloudPx = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val i = y * w + x
                val isBrightBox = x in 52..88 && y in 52..88
                if (isBrightBox) {
                    val v = if ((x + y) % 4 < 2) 190 else 135
                    val p = argb(v, v, v)
                    localPx[i] = p
                    cleanCloudPx[i] = p
                    darkCheatPx[i] = argb(v / 2, v / 2, v / 2)
                    castCloudPx[i] = argb((v + 24).coerceAtMost(255), v, (v - 20).coerceAtLeast(0))
                } else {
                    val base = 54
                    val nr = (rng.nextInt(-18, 19))
                    val ng = (rng.nextInt(-12, 13))
                    val nb = (rng.nextInt(-18, 19))
                    localPx[i] = argb(base + nr, base + ng, base + nb)
                    cleanCloudPx[i] = argb(base + nr / 5, base + ng / 5, base + nb / 5)
                    darkCheatPx[i] = argb(20, 20, 20)
                    castCloudPx[i] = argb(base + 22, base, base - 16)
                }
            }
        }
        val good = NightQualityGate.evaluate(localPx, cleanCloudPx, w, h)
        assertTrue("干净云端图应通过质检: $good", good.adoptCloud)
        assertTrue("暗部色度噪声下降应 > 30%: ${good.chromaReductionRatio}", good.chromaReductionRatio > 0.30f)

        val darkCheat = NightQualityGate.evaluate(localPx, darkCheatPx, w, h)
        assertFalse("压黑作弊云图必须被拦截", darkCheat.adoptCloud)
        assertEquals("cloud_too_dark", darkCheat.reason)

        val cast = NightQualityGate.evaluate(localPx, castCloudPx, w, h)
        assertFalse("严重偏色云图必须被拦截", cast.adoptCloud)
    }

    @Test
    fun previewMotionTracker_ignoresGlobalPanAndDetectsLocalSubjectMotion() {
        val w = 48
        val h = 36
        fun buildScene(shiftX: Int, subjectX: Int): FloatArray {
            val out = FloatArray(w * h)
            for (y in 0 until h) {
                for (x in 0 until w) {
                    val sx = (x - shiftX).coerceIn(0, w - 1)
                    // 静态背景条纹 + 局部高对比运动方块
                    var v = 0.25f + 0.15f * ((sx / 6) % 2)
                    if (x in subjectX..(subjectX + 8) && y in 12..24) v = 0.92f
                    out[y * w + x] = v
                }
            }
            return out
        }

        val tracker = PreviewMotionTracker()
        tracker.pushLumaFrame(buildScene(0, 16), w, h, 1000L)
        // 纯全局镜头平移 2px（主体相对背景未动）：运动分应很低
        val panScore = tracker.pushLumaFrame(buildScene(2, 18), w, h, 1180L)
        assertTrue("纯全局镜头平移后局部残差应很低: $panScore", panScore < 0.14f)

        // 主体相对背景大幅移动（18 -> 30）：局部运动分应明显上升
        val moveScore = tracker.pushLumaFrame(buildScene(2, 30), w, h, 1360L)
        assertTrue("真实主体移动应产生显著局部运动分: $moveScore > $panScore", moveScore > panScore + 0.08f)
    }

    @Test
    fun autoCaptureAdvisor_confirmsAndFallsBackSafely() {
        val advisor = AutoCaptureAdvisor(confirmFramesRequired = 3)
        val dimTele = CameraExposureTelemetry(
            exposureNs = 33_333_333L, iso = 800, ev100 = 4.5f, hasLiveMetering = true, aeConverged = true, lastMeteringMs = 2000L
        )
        val darkTele = dimTele.copy(ev100 = 1.1f)
        val steady = StabilitySnapshot(level = StabilityLevel.STEADY, angularSpeedRadSec = 0.04f)
        val shaky = StabilitySnapshot(level = StabilityLevel.SHAKY, angularSpeedRadSec = 0.45f)

        // 前 2 帧尚未达到连续 3 帧确认，保持 SINGLE
        assertEquals(AutoStandardPath.SINGLE, advisor.update(dimTele, steady, 0.04f, true, true, false, false, true))
        assertEquals(AutoStandardPath.SINGLE, advisor.update(dimTele, steady, 0.04f, true, true, false, false, true))
        // 第 3 帧确认进入 FAST_HQ
        assertEquals(AutoStandardPath.FAST_HQ, advisor.update(dimTele, steady, 0.04f, true, true, false, false, true))

        // 手抖或主体明显移动立即回落 SINGLE
        assertEquals(AutoStandardPath.SINGLE, advisor.update(dimTele, shaky, 0.04f, true, true, false, false, true))

        // 极暗稳景连续 3 帧进入 FAST_NIGHT
        repeat(3) { advisor.update(darkTele, steady, 0.03f, true, true, false, false, true) }
        assertEquals(AutoStandardPath.FAST_NIGHT, advisor.currentPath)

        // 手动曝光或测光未收敛立即回落 SINGLE
        assertEquals(AutoStandardPath.SINGLE, advisor.update(darkTele, steady, 0.03f, true, false, false, false, true))
    }

    @Test
    fun capturePlanResolver_handlesHdrConflictsNightIsolationAndHighResDecoupling() {
        val fullCaps = CaptureCapabilities(
            supportsUltraHdr = true, supportsRawDual = true, supportsLiveVideo = true, cloudAvailable = true
        )
        // 默认标准 + HDR 开 -> HDR 生效
        val stdPlan = CapturePlanResolver.resolve(
            CaptureEngineMode.STANDARD, 0, true, NightDurationMode.LOCAL_3S, AutoStandardPath.SINGLE, fullCaps
        )
        assertTrue(stdPlan.hdrEffective)
        assertTrue(stdPlan.allowAgent)

        // 200MP + HDR 偏好开 -> 暂停 HDR，退出后恢复；主动点击 HDR 切回原生
        val sr200Plan = CapturePlanResolver.resolve(
            CaptureEngineMode.HQ, 200, true, NightDurationMode.LOCAL_3S, AutoStandardPath.SINGLE, fullCaps
        )
        assertEquals(200, sr200Plan.effectiveTier)
        assertFalse(sr200Plan.hdrEffective)
        assertFalse(sr200Plan.allowAgent)

        val toggleRes = CapturePlanResolver.onUserToggleHdr(
            currentPreference = true,
            currentEffective = false,
            engineMode = CaptureEngineMode.HQ,
            requestedTier = 200
        )
        assertTrue(toggleRes.hdrPreference)
        assertEquals(0, toggleRes.newRequestedTier)
        assertTrue(toggleRes.notice.contains("HDR"))

        // 夜景 3s 即使登录且联网也绝不允许云端夜景和自动 Agent 上传
        val night3s = CapturePlanResolver.resolve(
            CaptureEngineMode.NIGHT_ART, 0, true, NightDurationMode.LOCAL_3S, AutoStandardPath.SINGLE, fullCaps
        )
        assertFalse(night3s.allowCloudNight)
        assertFalse(night3s.allowAgent)

        // 夜景 10s 允许云端夜景
        val night10s = CapturePlanResolver.resolve(
            CaptureEngineMode.NIGHT_ART, 0, true, NightDurationMode.CLOUD_10S, AutoStandardPath.SINGLE, fullCaps
        )
        assertTrue(night10s.allowCloudNight)

        // 标准模式快速夜景屏蔽自动 Agent 上传
        val fastNight = CapturePlanResolver.resolve(
            CaptureEngineMode.STANDARD, 0, true, NightDurationMode.LOCAL_3S, AutoStandardPath.FAST_NIGHT, fullCaps
        )
        assertFalse(fastNight.allowAgent)

        // 主体移动时自动跳过 200MP 并给出说明
        val moving200 = CapturePlanResolver.resolve(
            CaptureEngineMode.STANDARD, 200, true, NightDurationMode.LOCAL_3S, AutoStandardPath.SINGLE, fullCaps,
            subjectMoving = true
        )
        assertEquals(0, moving200.effectiveTier)
        assertTrue(moving200.tierNote?.contains("200MP") == true)

        // 夜景或环境快速夜景下暂挂 HDR（无直接用户冲突项）时，点击 HDR 开关应顺滑关闭而非卡死
        val togglePausedNight = CapturePlanResolver.onUserToggleHdr(
            currentPreference = true,
            currentEffective = false,
            engineMode = CaptureEngineMode.NIGHT_ART,
            requestedTier = 0
        )
        assertFalse(togglePausedNight.hdrPreference)
        assertEquals("HDR 已关闭", togglePausedNight.notice)
    }

    @Test
    fun dngRawDecoder_subFilterPngRoundtripAndDownsampleLinear2x() {
        val w = 8
        val h = 6
        val n = w * h
        val r = FloatArray(n) { i -> 0.10f + (i % w) * 0.15f }
        val g = FloatArray(n) { i -> 0.25f + (i / w) * 0.12f }
        val b = FloatArray(n) { i -> 0.05f + ((i * 7) % 13) * 0.08f }
        val raw = LinearRawImage(w, h, r, g, b, rotationDegrees = 90, effectiveBitDepth = 12f)

        // 1) 2× 线性下采样保持尺寸与元数据
        val ds = DngRawDecoder.downsampleLinear2x(raw)
        assertEquals(4, ds.width)
        assertEquals(3, ds.height)
        assertEquals(90, ds.rotationDegrees)
        val expectedR00 = (r[0] + r[1] + r[w] + r[w + 1]) * 0.25f
        assertEquals(expectedR00, ds.r[0], 1e-5f)

        // 2) Sub-filter 16-bit PNG 无损解码还原校验
        val png = DngRawDecoder.encodeLinear16BitPng(raw, maxVal = 2.0f)
        // 校验 PNG 文件头与 IHDR
        assertEquals(0x89.toByte(), png[0])
        assertEquals('P'.code.toByte(), png[1])
        assertEquals('N'.code.toByte(), png[2])
        assertEquals('G'.code.toByte(), png[3])
        // 提取 IDAT 并 inflate 还原 Sub 滤波（bpp=6）
        val bb = java.nio.ByteBuffer.wrap(png).order(java.nio.ByteOrder.BIG_ENDIAN)
        var pos = 8
        var idat: ByteArray? = null
        while (pos + 8 <= png.size) {
            val len = bb.getInt(pos)
            val type = String(png, pos + 4, 4, Charsets.US_ASCII)
            if (type == "IDAT") {
                idat = png.copyOfRange(pos + 8, pos + 8 + len)
                break
            }
            pos += 12 + len
        }
        assertTrue("应包含 IDAT 块", idat != null)
        val inflater = java.util.zip.Inflater()
        inflater.setInput(idat!!)
        val stride = 1 + w * 6
        val scanlines = ByteArray(h * stride)
        val inflated = inflater.inflate(scanlines)
        inflater.end()
        assertEquals(scanlines.size, inflated)

        val invMax = 65535f / 2.0f
        for (y in 0 until h) {
            val rowOff = y * stride
            assertEquals("每行应采用 Sub 滤波 (1)", 1, scanlines[rowOff].toInt() and 0xFF)
            val recon = IntArray(w * 6)
            for (k in 0 until w * 6) {
                val cur = scanlines[rowOff + 1 + k].toInt() and 0xFF
                val left = if (k >= 6) recon[k - 6] else 0
                recon[k] = (cur + left) and 0xFF
            }
            for (x in 0 until w) {
                val idx = y * w + x
                val r16 = (recon[x * 6] shl 8) or recon[x * 6 + 1]
                val g16 = (recon[x * 6 + 2] shl 8) or recon[x * 6 + 3]
                val b16 = (recon[x * 6 + 4] shl 8) or recon[x * 6 + 5]
                assertEquals(kotlin.math.round(r[idx] * invMax).toInt(), r16)
                assertEquals(kotlin.math.round(g[idx] * invMax).toInt(), g16)
                assertEquals(kotlin.math.round(b[idx] * invMax).toInt(), b16)
            }
        }
    }

    @Test
    fun burst30Controller_injectsValidExifOrientationHeader() {
        val fakeJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xDB.toByte(), 0x01, 0x02)
        val rot90 = Burst30Controller.injectExifOrientation(fakeJpeg, 90)
        assertEquals(fakeJpeg.size + 36, rot90.size)
        assertEquals(0xFF.toByte(), rot90[0])
        assertEquals(0xD8.toByte(), rot90[1])
        assertEquals(0xFF.toByte(), rot90[2])
        assertEquals(0xE1.toByte(), rot90[3])
        // Orientation tag value byte at offset 2 + 29 = 31 should be 6 (ROTATE_90)
        assertEquals(6.toByte(), rot90[31])
        // Original payload preserved immediately after APP1 segment
        assertEquals(0xFF.toByte(), rot90[38])
        assertEquals(0xDB.toByte(), rot90[39])
        // 0° returns unchanged bytes
        assertEquals(fakeJpeg.size, Burst30Controller.injectExifOrientation(fakeJpeg, 0).size)
    }

    @Test
    fun unifiedModeAndUltra200Mp_enforcePriorityAndAutoIsolation() {
        val labels = CameraUnifiedMode.entries.map { it.label }
        assertTrue("底部模式条应包含两亿超清", "两亿超清" in labels)
        assertFalse("底部模式条不应包含 HDR 模式", "HDR" in labels)
        assertEquals(listOf(CameraUnifiedMode.PHOTO), CameraUnifiedMode.entries.filter { it.isAutoCapable })

        val fullCaps = CaptureCapabilities(
            supportsUltraHdr = true,
            supportsHwHdrExt = false,
            supportsHwNightExt = false,
            supportsRawDual = true,
            supportsLiveVideo = true,
            cloudAvailable = true
        )
        // 两亿超清为最高优先级，即使主体移动或环境触发快速夜景也绝不被打断
        val ultraPlan = CapturePlanResolver.resolve(
            engineMode = CaptureEngineMode.ULTRA_200MP,
            requestedTier = 200,
            hdrPreference = true,
            nightTier = NightDurationMode.LOCAL_3S,
            autoStandardPath = AutoStandardPath.FAST_NIGHT,
            capabilities = fullCaps,
            subjectMoving = true
        )
        assertEquals(200, ultraPlan.effectiveTier)
        assertEquals(AutoStandardPath.SINGLE, ultraPlan.autoStandardPath)
        assertFalse(ultraPlan.hdrEffective)
        assertFalse(ultraPlan.allowAgent)

        // 智能构图/人像（allowAutoDecision=false）不被自动快速夜景/HQ 打断
        val framePlan = CapturePlanResolver.resolve(
            engineMode = CaptureEngineMode.STANDARD,
            requestedTier = 0,
            hdrPreference = true,
            nightTier = NightDurationMode.LOCAL_3S,
            autoStandardPath = AutoStandardPath.FAST_NIGHT,
            capabilities = fullCaps,
            allowAutoDecision = false
        )
        assertEquals(AutoStandardPath.SINGLE, framePlan.autoStandardPath)
        assertTrue(framePlan.hdrEffective)
    }

    /** 构造最小合法 16-bit 未压缩 GBRG Adobe DNG（匹配本机 Motorola Edge 70 传感器参数） */
    private fun buildMinimalGbrgDng(w: Int, h: Int): ByteArray {
        val pixelBytes = w * h * 2
        val headerSize = 8
        val entryCount = 13
        val ifdOffset = headerSize
        val ifdSize = 2 + entryCount * 12 + 4
        val extraOffset = ifdOffset + ifdSize
        // 存放 AsShotNeutral (3*8=24 bytes) + ColorMatrix1 (9*8=72 bytes)
        val neutralOffset = extraOffset
        val cm1Offset = neutralOffset + 24
        val stripOffset = cm1Offset + 72
        val totalSize = stripOffset + pixelBytes

        val buf = java.nio.ByteBuffer.allocate(totalSize).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        buf.put('I'.code.toByte()); buf.put('I'.code.toByte())
        buf.putShort(42)
        buf.putInt(ifdOffset)

        buf.position(ifdOffset)
        buf.putShort(entryCount.toShort())

        fun putTag(tag: Int, type: Int, count: Int, valueOrOffset: Int) {
            buf.putShort(tag.toShort())
            buf.putShort(type.toShort())
            buf.putInt(count)
            buf.putInt(valueOrOffset)
        }

        // TIFF tags sorted ascending
        putTag(256, 4, 1, w)                  // ImageWidth
        putTag(257, 4, 1, h)                  // ImageLength
        putTag(258, 3, 1, 16)                 // BitsPerSample
        putTag(259, 3, 1, 1)                  // Compression = None
        putTag(262, 3, 1, 32803)              // Photometric = CFA
        putTag(273, 4, 1, stripOffset)        // StripOffsets
        putTag(274, 3, 1, 6)                  // Orientation = Rotate 90 CW
        putTag(277, 3, 1, 1)                  // SamplesPerPixel
        putTag(279, 4, 1, pixelBytes)         // StripByteCounts
        // CFAPattern GBRG = [1, 2, 0, 1] inline in 4 bytes
        val gbrgPacked = (1) or (2 shl 8) or (0 shl 16) or (1 shl 24)
        putTag(33422, 1, 4, gbrgPacked)
        putTag(50714, 4, 1, 64)               // BlackLevel = 64
        putTag(50717, 4, 1, 1023)             // WhiteLevel = 1023
        putTag(50728, 5, 3, neutralOffset)    // AsShotNeutral (3 RATIONAL)
        buf.putInt(0) // next IFD = 0

        // AsShotNeutral = [1/2, 1/1, 7/10]
        buf.position(neutralOffset)
        buf.putInt(1); buf.putInt(2)
        buf.putInt(1); buf.putInt(1)
        buf.putInt(7); buf.putInt(10)

        // Pixel data: left half dim (104 = 64 + 40), right half bright (900 = 64 + 836)
        buf.position(stripOffset)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val dn = if (x < w / 2) 104 else 900
                buf.putShort(dn.toShort())
            }
        }
        return buf.array()
    }
}
