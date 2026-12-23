package com.example.mpfor200.ui.transition

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PageBackTransitionTest {

    @Test
    fun wholePageBlursDeeplyFromStartAndLeftIsAlwaysDeeperThanRight() {
        // p = 0: 全屏清晰
        assertEquals(0f, PageBackSpec.spatialBlurAt(0f, 0f), 1e-5f)
        assertEquals(0f, PageBackSpec.spatialBlurAt(0.5f, 0f), 1e-5f)
        assertEquals(0f, PageBackSpec.spatialBlurAt(1f, 0f), 1e-5f)

        // 刚起步 (p = 0.12): 整页柔和起雾，且左侧 > 中间 > 右侧 > 0
        val bL1 = PageBackSpec.spatialBlurAt(0f, 0.12f)
        val bM1 = PageBackSpec.spatialBlurAt(0.5f, 0.12f)
        val bR1 = PageBackSpec.spatialBlurAt(1f, 0.12f)
        assertTrue("initial right blur should be gentle: $bR1", bR1 in 0.10f..0.22f)
        assertTrue("initial left blur should be balanced: $bL1", bL1 in 0.28f..0.42f)
        assertTrue("left=$bL1 > mid=$bM1 > right=$bR1", bL1 > bM1 && bM1 > bR1)

        // 继续滑动 (p = 0.45): 整页加深，左侧明显深于右侧
        val bL2 = PageBackSpec.spatialBlurAt(0f, 0.45f)
        val bM2 = PageBackSpec.spatialBlurAt(0.5f, 0.45f)
        val bR2 = PageBackSpec.spatialBlurAt(1f, 0.45f)
        assertTrue(bL2 > bL1 && bM2 > bM1 && bR2 > bR1)
        assertTrue("mid-swipe right blur=$bR2 should stay balanced", bR2 in 0.35f..0.55f)
        assertTrue("mid-swipe left blur=$bL2 should be much deeper than right=$bR2", bL2 - bR2 > 0.30f)

        // 终点 (p = 1.0): 全屏满柔焦
        assertEquals(1f, PageBackSpec.spatialBlurAt(0f, 1f), 1e-5f)
        assertEquals(1f, PageBackSpec.spatialBlurAt(1f, 1f), 1e-5f)
    }

    @Test
    fun slidingBackTowardEdgeWeakensGestureBlurContinuously() {
        val w = 1220f
        val startX = 40f

        // 往前滑：模糊加深
        val rStart = PageBackSpec.computeGestureRatio(40f, startX, w, fromRightEdge = false, fallbackProgress = 0f)
        val rMid = PageBackSpec.computeGestureRatio(220f, startX, w, fromRightEdge = false, fallbackProgress = 0.3f)
        val rFar = PageBackSpec.computeGestureRatio(420f, startX, w, fromRightEdge = false, fallbackProgress = 0.6f)
        assertTrue(rStart > 0f && rMid > rStart && rFar > rMid)

        val pFar = PageBackSpec.gestureToProgress(rFar)
        assertTrue("deep swipe progress=$pFar", pFar in 0.45f..0.68f)

        // 不松手往回滑向边缘：比例与模糊实时衰弱直至归零
        val rBack1 = PageBackSpec.computeGestureRatio(180f, startX, w, fromRightEdge = false, fallbackProgress = 0.25f)
        val rBack2 = PageBackSpec.computeGestureRatio(60f, startX, w, fromRightEdge = false, fallbackProgress = 0.05f)
        val rBackEdge = PageBackSpec.computeGestureRatio(10f, startX, w, fromRightEdge = false, fallbackProgress = 0f)

        val pBack1 = PageBackSpec.gestureToProgress(rBack1)
        val pBack2 = PageBackSpec.gestureToProgress(rBack2)
        val pBackEdge = PageBackSpec.gestureToProgress(rBackEdge)
        assertTrue("pFar=$pFar > pBack1=$pBack1 > pBack2=$pBack2 > pBackEdge=$pBackEdge",
            pFar > pBack1 && pBack1 > pBack2 && pBack2 > pBackEdge)
        assertEquals(0f, pBackEdge, 1e-5f)
        assertEquals(0f, PageBackSpec.spatialBlurAt(0f, pBackEdge), 1e-5f)
    }

    @Test
    fun gesturePreviewHoldsCoverZeroAndReleaseCouplesCoverToBlur() {
        val gP = PageBackSpec.gestureToProgress(0.45f)
        assertEquals(0f, PageBackSpec.coverAmountAt(0f, gP, coverRamp = 0f), 1e-5f)
        assertEquals(1f, PageBackSpec.outgoingAlphaAt(0f, gP, coverRamp = 0f), 1e-5f)

        val cL = PageBackSpec.coverAmountAt(0f, gP, coverRamp = 1f)
        val cM = PageBackSpec.coverAmountAt(0.5f, gP, coverRamp = 1f)
        val cR = PageBackSpec.coverAmountAt(1f, gP, coverRamp = 1f)
        assertTrue("cL=$cL >= cM=$cM > cR=$cR", cL >= cM && cM > cR && cR > 0f)

        assertEquals(1f, PageBackSpec.coverAmountAt(1f, 1f, coverRamp = 1f), 1e-5f)
        assertEquals(0f, PageBackSpec.outgoingAlphaAt(1f, 1f, coverRamp = 1f), 1e-5f)
    }

    @Test
    fun rightEdgeBackMirrorsBlurGradientAndIncomingSlideDirection() {
        val p = 0.40f
        val bLeftFromLeft = PageBackSpec.spatialBlurAt(0f, p, fromRightEdge = false)
        val bRightFromLeft = PageBackSpec.spatialBlurAt(1f, p, fromRightEdge = false)
        val bLeftFromRight = PageBackSpec.spatialBlurAt(0f, p, fromRightEdge = true)
        val bRightFromRight = PageBackSpec.spatialBlurAt(1f, p, fromRightEdge = true)

        // 右侧返回严格镜像：右侧比左侧更深，且数值与左侧返回互为镜像
        assertTrue(bRightFromRight > bLeftFromRight)
        assertEquals(bLeftFromLeft, bRightFromRight, 1e-5f)
        assertEquals(bRightFromLeft, bLeftFromRight, 1e-5f)

        // 覆盖比例同步镜像：右侧返回时右侧覆盖更多
        val cRight = PageBackSpec.coverAmountAt(1f, p, coverRamp = 1f, fromRightEdge = true)
        val cLeft = PageBackSpec.coverAmountAt(0f, p, coverRamp = 1f, fromRightEdge = true)
        assertTrue(cRight > cLeft)

        // 入场滑入方向镜像：左侧返回从负偏移滑入，右侧返回从正偏移滑入
        val (txLeft, _) = PageBackSpec.incomingTransform(1220f, 0.2f, fromRightEdge = false)
        val (txRight, _) = PageBackSpec.incomingTransform(1220f, 0.2f, fromRightEdge = true)
        assertTrue(txLeft < 0f && txRight > 0f)
        assertEquals(-txLeft, txRight, 1e-3f)
    }

    @Test
    fun controlsStartFaintAndNarrowWhilePageBackgroundStaysHidden() {
        // 起手阶段 (p = 0.16)：仅触发侧边缘淡现，中间和远端还不出现
        val earlyEdge = PageBackSpec.contentCoverAlphaAt(0.05f, 0.16f, fromRightEdge = false)
        val earlyMid = PageBackSpec.contentCoverAlphaAt(0.50f, 0.16f, fromRightEdge = false)
        assertTrue("early edge control should be faint: $earlyEdge", earlyEdge in 0.01f..0.22f)
        assertEquals("early mid should stay hidden", 0f, earlyMid, 1e-4f)

        // 随着模糊加深 (p = 0.55)：显现范围扩大到中段，且控件显著变清晰
        val deepEdge = PageBackSpec.contentCoverAlphaAt(0.05f, 0.55f, fromRightEdge = false)
        val deepMid = PageBackSpec.contentCoverAlphaAt(0.50f, 0.55f, fromRightEdge = false)
        assertTrue("deepEdge=$deepEdge should be much clearer than earlyEdge=$earlyEdge", deepEdge > 0.70f)
        assertTrue("deepMid=$deepMid should now be visible", deepMid > 0.30f)
        assertTrue(deepEdge > deepMid)

        // 跟手期与过渡主体段页面背景严格不出现（只出现控件）
        assertEquals(0f, PageBackSpec.backgroundCoverAlphaAt(0.65f, committing = false), 1e-5f)
        assertEquals(0f, PageBackSpec.backgroundCoverAlphaAt(0.65f, committing = true), 1e-5f)
        assertTrue(PageBackSpec.backgroundCoverAlphaAt(0.85f, committing = true) > 0.3f)
        assertEquals(1f, PageBackSpec.backgroundCoverAlphaAt(0.98f, committing = true), 1e-4f)

        // 末段平滑淡出覆盖层到实时页面
        assertEquals(1f, PageBackSpec.finalOverlayFade(0.85f), 1e-5f)
        assertTrue(PageBackSpec.finalOverlayFade(0.94f) in 0.2f..0.8f)
        assertEquals(0f, PageBackSpec.finalOverlayFade(1f), 1e-5f)
    }
}
