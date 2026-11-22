package com.example.mpfor200.imaging

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 内容跟踪的标定。
 *
 * 这轮重点验证"不乱跑"：
 *   · 画面平移 → 跟着平移（原有）
 *   · 弱纹理（到处都长得像）→ 必须拒，而不是瞎给一个位置
 *   · 单帧位移过大（误匹配）→ 必须拒
 *   · 连续被拒后 rejects 要能反映出来，UI 据此提示"丢了"
 */
class RegionTrackerTest {

    private val w = 160
    private val h = 120

    /** 带纹理的合成帧：一个亮块 + 细网格，保证模板有足够特征 */
    private fun textured(cx: Int, cy: Int, noise: Float = 0f): FloatArray {
        val img = FloatArray(w * h) { 0.30f }
        for (y in 0 until h) {
            for (x in 0 until w) {
                if ((x / 4 + y / 4) % 2 == 0) img[y * w + x] = 0.35f
            }
        }
        for (y in cy - 10..cy + 10) {
            for (x in cx - 10..cx + 10) {
                if (x in 0 until w && y in 0 until h) img[y * w + x] = 0.85f
            }
        }
        if (noise > 0f) {
            val rnd = java.util.Random(11)
            for (i in img.indices) img[i] = (img[i] + (rnd.nextFloat() - 0.5f) * noise).coerceIn(0f, 1f)
        }
        return img
    }

    @Test
    fun tracksTranslation() {
        val tracker = RegionTracker()
        tracker.init(textured(40, 60), w, h, 40f / w, 60f / h, 0.10f)
        assertTrue(tracker.initialized)

        val moved = tracker.track(textured(52, 62), w, h)
        assertNotNull("平移后应能找回", moved)
        val (nx, ny) = moved!!
        assertTrue("x 应约 ${52f / w}，实际 $nx", abs(nx - 52f / w) < 0.03f)
        assertTrue("y 应约 ${62f / h}，实际 $ny", abs(ny - 62f / h) < 0.03f)
        assertTrue("命中后置信度应该高", tracker.confidence > 0.4f)
    }

    @Test
    fun toleratesNoise() {
        val tracker = RegionTracker()
        tracker.init(textured(50, 50), w, h, 50f / w, 50f / h, 0.10f)
        val hit = tracker.track(textured(53, 52, noise = 0.06f), w, h)
        assertNotNull("轻微噪声不该丢", hit)
    }

    @Test
    fun rejectsFeaturelessFrames() {
        val tracker = RegionTracker()
        tracker.init(textured(40, 60), w, h, 40f / w, 60f / h, 0.10f)
        // 纯色：模板在哪儿都"差不多"，必须拒
        val blank = FloatArray(w * h) { 0.6f }
        assertNull("弱纹理画面应判拒", tracker.track(blank, w, h))
        assertTrue("被拒次数要能反映出来", tracker.rejects > 0)
    }

    @Test
    fun rejectsImpossibleJump() {
        val tracker = RegionTracker()
        tracker.init(textured(40, 60), w, h, 40f / w, 60f / h, 0.10f)
        // 同样的块突然出现在 90px 外：物理上不可能，判误匹配
        val far = tracker.track(textured(130, 60), w, h)
        assertNull("单帧跳太远应判误匹配", far)
    }

    @Test
    fun givesUpWhenContentChanged() {
        val tracker = RegionTracker()
        tracker.init(textured(40, 60), w, h, 40f / w, 60f / h, 0.10f)
        val other = FloatArray(w * h) { 0.9f }
        assertNull(tracker.track(other, w, h))
    }
}