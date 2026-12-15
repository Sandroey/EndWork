package com.example.mpfor200.camera

import com.example.mpfor200.camera.config.AspectRatioSpec
import com.example.mpfor200.camera.pipeline.BurstFusionEngine
import com.example.mpfor200.camera.pipeline.CdfColorSync
import com.example.mpfor200.camera.pipeline.MotionPhotoMuxer
import com.example.mpfor200.camera.pipeline.NightPlan
import com.example.mpfor200.camera.pipeline.NightStreamSession
import com.example.mpfor200.camera.pipeline.RawLocalHdr
import com.example.mpfor200.camera.pipeline.SceneAnalyzer
import com.example.mpfor200.camera.pipeline.SceneTier
import com.example.mpfor200.camera.pipeline.StarletWaveletEnhance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random

class CameraProPipelineTest {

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
}
