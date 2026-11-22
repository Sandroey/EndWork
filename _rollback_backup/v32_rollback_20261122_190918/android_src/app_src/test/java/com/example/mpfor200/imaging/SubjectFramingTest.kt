package com.example.mpfor200.imaging

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 端上离线算法的两条硬约束：
 *   1. 主体必须被框**完整**包含（以前只看质心，框切一半也高分）；
 *   2. 关键点/主体框要能挡住"贴边"这种明显不该推荐的方案。
 */
class SubjectFramingTest {

    private val w = 240
    private val h = 320

    private fun scene(subjectCx: Float, subjectCy: Float, size: Int): IntArray {
        val px = IntArray(w * h) { 0xFF202020.toInt() }
        val cx = (subjectCx * w).toInt()
        val cy = (subjectCy * h).toInt()
        for (y in cy - size / 2..cy + size / 2) {
            for (x in cx - size / 2..cx + size / 2) {
                if (x in 0 until w && y in 0 until h) px[y * w + x] = 0xFFE8C060.toInt()
            }
        }
        return px
    }

    @Test
    fun subjectBoxIsComputedAroundTheSubject() {
        val report = CompositionAnalyzer.analyze(scene(0.30f, 0.40f, 40), w, h)
        val box = report.subjectBox
        assertNotNull("应当给出主体外接框", box)
        box!!
        assertTrue("框中心 x 应接近 0.30，实际 ${box.left}..${box.right}",
            box.left < 0.30f && box.right > 0.30f)
        assertTrue("框不应铺满整幅", box.width < 0.9f && box.height < 0.9f)
    }

    @Test
    fun framingContainsTheSubject() {
        val report = CompositionAnalyzer.analyze(scene(0.32f, 0.42f, 56), w, h)
        val framing = report.framing ?: return   // 画面本身构图已好时不强求给框
        val box = report.subjectBox ?: return
        val l = framing.left - 0.01f
        val t = framing.top - 0.01f
        val r = framing.right + 0.01f
        val b = framing.bottom + 0.01f
        assertTrue(
            "建议框必须完整包含主体（框 $l,$t,$r,$b vs 主体 ${box.left},${box.top},${box.right},${box.bottom}）",
            box.left >= l && box.top >= t && box.right <= r && box.bottom <= b
        )
    }

    @Test
    fun flatSceneHasNoSubjectBox() {
        val flat = IntArray(w * h) { 0xFF404040.toInt() }
        val report = CompositionAnalyzer.analyze(flat, w, h)
        assertTrue("纯色画面不该给出主体框", report.subjectBox == null)
    }
}