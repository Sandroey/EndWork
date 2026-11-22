package com.example.mpfor200.imaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 手动裁剪/旋转（P0-2）几何层验证（纯函数，JVM 可跑）。
 *
 * 归一化矩形的语义：比例保持、锚点固定、入界钳制、最小尺寸。
 * 像素级（Bitmap）验证见 androidTest 下的 CropOpsRenderTest——
 * JVM 单测环境 isReturnDefaultValues，Bitmap 全部返回 null。
 */
class CropOpsTest {

    // ==================== 几何：纯函数层 ====================

    @Test
    fun moveByClampsIntoUnitSquare() {
        val r = CropOps.Rect(0.1f, 0.1f, 0.3f, 0.3f)
        val moved = CropOps.moveBy(r, 0.9f, 0.9f)
        assertEquals(0.8f, moved.left, 1e-4f)
        assertEquals(0.8f, moved.top, 1e-4f)
        assertEquals(1f, moved.right, 1e-4f)
        assertEquals(1f, moved.bottom, 1e-4f)
    }

    @Test
    fun moveByKeepsSize() {
        val r = CropOps.Rect(0.2f, 0.2f, 0.5f, 0.6f)
        val moved = CropOps.moveBy(r, -0.1f, 0.05f)
        assertEquals(r.width, moved.width, 1e-5f)
        assertEquals(r.height, moved.height, 1e-5f)
    }

    @Test
    fun resizeCornerAnchorsOppositeCorner() {
        val r = CropOps.Rect(0.2f, 0.2f, 0.6f, 0.6f)
        // 拖右下角到 (0.4, 0.7)：左上角锚点必须纹丝不动
        val resized = CropOps.resizeCorner(r, 2, 0.4f, 0.7f, null)
        assertEquals(r.left, resized.left, 1e-5f)
        assertEquals(r.top, resized.top, 1e-5f)
        assertEquals(0.4f, resized.right, 1e-5f)
        assertEquals(0.7f, resized.bottom, 1e-5f)
    }

    @Test
    fun resizeCornerKeepsAspect() {
        val r = CropOps.Rect(0.2f, 0.2f, 0.6f, 0.6f)
        // 拖右下角到 (0.7, 0.7)：1:1 锁定后应保持锚点并成为 0.5 正方形
        val resized = CropOps.resizeCorner(r, 2, 0.7f, 0.7f, 1f)
        assertEquals(r.left, resized.left, 1e-5f)
        assertEquals(r.top, resized.top, 1e-5f)
        assertEquals(0.5f, resized.width, 1e-4f)
        assertEquals(resized.width, resized.height, 1e-4f)
    }

    @Test
    fun resizeCornerClampedToUnitSquare() {
        val r = CropOps.Rect(0.2f, 0.2f, 0.6f, 0.6f)
        val resized = CropOps.resizeCorner(r, 2, 5f, 5f, null)
        assertTrue(resized.right <= 1f + 1e-5f)
        assertTrue(resized.bottom <= 1f + 1e-5f)
    }

    @Test
    fun resizeCornerRejectsBelowMinSide() {
        val r = CropOps.Rect(0.2f, 0.2f, 0.6f, 0.6f)
        val tiny = CropOps.resizeCorner(r, 2, 0.21f, 0.6f, null)
        // 宽度会小于 MIN_SIDE → 保持原框
        assertEquals(r, tiny)
    }

    @Test
    fun resizeEdgeMovesOnlyOneSide() {
        val r = CropOps.Rect(0.2f, 0.2f, 0.6f, 0.6f)
        val resized = CropOps.resizeEdge(r, 2, 0.8f)
        assertEquals(0.8f, resized.right, 1e-5f)
        assertEquals(r.left, resized.left, 1e-5f)
        assertEquals(r.top, resized.top, 1e-5f)
        assertEquals(r.bottom, resized.bottom, 1e-5f)
    }

    @Test
    fun fitAspectKeepsCenterAndRatio() {
        val r = CropOps.Rect(0.25f, 0.25f, 0.75f, 0.75f)
        val fitted = CropOps.fitAspect(r, 2f)
        assertEquals("中心不动", 0.5f, fitted.centerX, 1e-4f)
        assertEquals(0.5f, fitted.centerY, 1e-4f)
        assertEquals("2:1 比例", 2f, fitted.width / fitted.height, 1e-3f)
    }

    @Test
    fun fitAspectNeverExceedsImage() {
        val r = CropOps.RECT_FULL
        listOf(1f, 3f / 4f, 4f / 3f, 16f / 9f).forEach { ratio ->
            val fitted = CropOps.fitAspect(r, ratio)
            assertTrue("right<=1 for $ratio", fitted.right <= 1f + 1e-5f)
            assertTrue("bottom<=1 for $ratio", fitted.bottom <= 1f + 1e-5f)
            assertTrue("left>=0 for $ratio", fitted.left >= -1e-5f)
            assertTrue("top>=0 for $ratio", fitted.top >= -1e-5f)
        }
    }

    @Test
    fun fitAspectPortraitRatio() {
        val fitted = CropOps.fitAspect(CropOps.RECT_FULL, 3f / 4f)
        assertEquals("3:4 竖构图", 3f / 4f, fitted.width / fitted.height, 1e-3f)
        assertEquals("3:4 时高度应占满", 1f, fitted.bottom, 1e-4f)
    }

    // 像素级（Bitmap）验证见 androidTest 下的 CropOpsRenderTest——
    // JVM 单测环境 isReturnDefaultValues，Bitmap 全部返回 null。
}