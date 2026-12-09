package com.example.mpfor200.imaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 质量评价的口径（纯函数层，不碰 Bitmap）。
 *
 * 回归背景：超分/放大之后图幅变了，compare() 原来把 PSNR/SSIM 记成 0.0，
 * 于是保真口径必然判"不达标"——评估结果说谎，且会污染论文里的对比表。
 */
class ImageQualityTest {

    private fun delta(
        psnr: Double,
        ssim: Double,
        gain: Int,
        comparable: Boolean = true
    ) = ImageQuality.Delta(
        qualityBefore = 60,
        qualityAfter = 60 + gain,
        sharpnessBefore = 10f,
        sharpnessAfter = 12f,
        noiseBefore = 0.02f,
        noiseAfter = 0.01f,
        meanLumaBefore = 0.40f,
        meanLumaAfter = 0.45f,
        psnr = psnr,
        ssim = ssim,
        fidelityComparable = comparable
    )

    @Test
    fun identicalPixelsGetCappedPsnr() {
        val px = IntArray(64) { 0xFF3366AA.toInt() }
        assertEquals(100.0, ImageQuality.psnr(px, px.copyOf()), 1e-6)
    }

    @Test
    fun psnrRejectsDifferentPixelCounts() {
        try {
            ImageQuality.psnr(IntArray(4), IntArray(5))
            fail("尺寸不同应当直接报错，而不是返回 0 分")
        } catch (expected: IllegalArgumentException) {
            // 期望行为
        }
    }

    @Test
    fun sizeChangeDoesNotFailFidelity() {
        val verdict = ImageQuality.evaluate(
            delta(psnr = Double.NaN, ssim = Double.NaN, gain = 3, comparable = false),
            ImageQuality.EvalMode.FIDELITY
        )
        assertTrue("尺寸变化 + 质量分提升，应判通过：${verdict.detail}", verdict.passed)
        assertTrue("结论里要说明为什么不看 PSNR", verdict.detail.contains("分辨率"))
        assertFalse("不能把 NaN 打给用户", verdict.detail.contains("NaN"))
    }

    @Test
    fun sizeChangeStillFailsWhenQualityDrops() {
        val verdict = ImageQuality.evaluate(
            delta(psnr = Double.NaN, ssim = Double.NaN, gain = -5, comparable = false),
            ImageQuality.EvalMode.FIDELITY
        )
        assertFalse(verdict.passed)
        assertTrue(verdict.detail.contains("质量分下降"))
    }

    @Test
    fun comparableDeltaPassesWithGoodMetrics() {
        val verdict = ImageQuality.evaluate(delta(psnr = 40.0, ssim = 0.98, gain = 0), ImageQuality.EvalMode.FIDELITY)
        assertTrue(verdict.passed)
        assertTrue(verdict.detail.contains("PSNR 40.0dB"))
    }

    @Test
    fun lowPsnrStillFailsNormalFidelity() {
        val verdict = ImageQuality.evaluate(delta(psnr = 20.0, ssim = 0.80, gain = 0), ImageQuality.EvalMode.FIDELITY)
        assertFalse(verdict.passed)
        assertTrue(verdict.detail.contains("PSNR 20.0dB < 32dB"))
    }

    @Test
    fun gradingNeverPrintsNan() {
        val verdict = ImageQuality.evaluate(
            delta(psnr = Double.NaN, ssim = Double.NaN, gain = 3, comparable = false),
            ImageQuality.EvalMode.GRADING
        )
        assertTrue(verdict.passed)
        assertFalse("调色口径也不能出现 NaN：${verdict.detail}", verdict.detail.contains("NaN"))
        assertTrue("不可比时应显示占位符", verdict.detail.contains("—"))
    }

    @Test
    fun gradingPassesOnQualityGainOnly() {
        val verdict = ImageQuality.evaluate(delta(psnr = 15.0, ssim = 0.60, gain = 4), ImageQuality.EvalMode.GRADING)
        assertTrue("调色类不以 PSNR 判优", verdict.passed)
    }

    @Test
    fun modeDependsOnPlanHavingGradingStep() {
        assertEquals(ImageQuality.EvalMode.GRADING, ImageQuality.modeOf(true))
        assertEquals(ImageQuality.EvalMode.FIDELITY, ImageQuality.modeOf(false))
    }
}