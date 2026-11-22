package com.example.mpfor200.imaging

import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 手动裁剪/旋转（P0-2）像素级验证——仪器化测试，在真机 Android 上跑。
 *
 * JVM 单测环境里 Bitmap 被 stub 成 null，旋转/裁剪的真实像素行为只能
 * 在设备上验证：尺寸交换、角点落位、裁剪像素一致性、无操作零拷贝。
 */
@RunWith(AndroidJUnit4::class)
class CropOpsRenderTest {

    private fun bitmap(w: Int, h: Int, paint: (Int, Int) -> Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        for (y in 0 until h) for (x in 0 until w) bmp.setPixel(x, y, paint(x, y))
        return bmp
    }

    @Test
    fun rotateZeroReturnsSameInstance() {
        val src = bitmap(8, 8) { x, _ -> 0xFF000000.toInt() or x }
        assertSame(src, CropOps.rotate(src, 0f))
        assertSame("360° 也等于没转", src, CropOps.rotate(src, 360f))
    }

    @Test
    fun rotateNinetySwapsDimensionsAndMovesCorners() {
        val src = bitmap(4, 2) { _, _ -> 0xFF808080.toInt() }
        src.setPixel(0, 0, 0xFFFF0000.toInt())          // 左上角红星
        src.setPixel(3, 0, 0xFF00FF00.toInt())          // 右上角绿星
        val out = CropOps.rotate(src, 90f)
        assertEquals(2, out.width)
        assertEquals(4, out.height)
        // 顺时针 90°：原左上角 → 新图右上角；原右上角 → 新图右下角
        assertEquals(0xFFFF0000.toInt(), out.getPixel(1, 0))
        assertEquals(0xFF00FF00.toInt(), out.getPixel(1, 3))
    }

    @Test
    fun rotateFortyFiveKeepsBounds() {
        val src = bitmap(60, 40) { _, _ -> 0xFF777777.toInt() }
        val out = CropOps.rotate(src, 45f)
        // 外接矩形：60·√2/2 + 40·√2/2 ≈ 70.7 → 71（取整误差在 ±2 内）
        assertEquals(71.0, out.width.toDouble(), 2.0)
        assertEquals(71.0, out.height.toDouble(), 2.0)
    }

    @Test
    fun cropHalfKeepsTopLeftPixels() {
        val src = bitmap(100, 50) { x, y -> 0xFF000000.toInt() or (x * 255 / 99 shl 16) or y }
        val half = CropOps.crop(src, CropOps.Rect(0.5f, 0f, 1f, 1f))
        assertEquals(50, half.width)
        assertEquals(50, half.height)
        // 裁剪结果的 (0,0) 应该等于原图的 (50,0)
        assertEquals(src.getPixel(50, 0), half.getPixel(0, 0))
        assertEquals(src.getPixel(99, 49), half.getPixel(49, 49))
    }

    @Test
    fun cropFullReturnsSameInstance() {
        val src = bitmap(8, 8) { x, _ -> 0xFF00FF00.toInt() or x }
        assertSame(src, CropOps.crop(src, CropOps.RECT_FULL))
    }

    @Test
    fun applyRotatesThenCropsInRotatedSpace() {
        val src = bitmap(200, 100) { x, y -> 0xFF000000.toInt() or (x and 0xFF shl 16) or (y and 0xFF) }
        // 旋转 90° → 100×200；再取旋转后图像的右半 → 50×200
        val out = CropOps.apply(src, 90f, CropOps.Rect(0.5f, 0f, 1f, 1f))
        assertEquals(50, out.width)
        assertEquals(200, out.height)
        assertNotSame("旋转+裁剪必须产出新图", src, out)
    }

    @Test
    fun applyNoopReturnsSameInstance() {
        val src = bitmap(8, 8) { x, _ -> 0xFF0000FF.toInt() or x }
        assertSame(src, CropOps.apply(src, 0f, CropOps.RECT_FULL))
    }
}