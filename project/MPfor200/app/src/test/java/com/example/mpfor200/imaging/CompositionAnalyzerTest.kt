package com.example.mpfor200.imaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 智能构图的合成图标定。
 *
 * 用"自己造的图"验证算法行为，不依赖真机、不依赖网络：
 *   · 水平边倾斜 3° → 倾角估计应落在 3° 附近（容差 1.2°）
 *   · 主体在三分点 → 三分项分数应明显高于贴在边角的情况
 *   · 纯色图 → 没有梯度、没有主体，分数不应虚高
 */
class CompositionAnalyzerTest {

    private val w = 240
    private val h = 180

    private fun blank(color: Int = 0xFF808080.toInt()): IntArray =
        IntArray(w * h) { color }

    /** 画一条倾斜的亮暗分界线（模拟地平线） */
    private fun horizon(angleDeg: Float, bgTop: Int = 0xFF2A3038.toInt(), bgBottom: Int = 0xFFB9C6D2.toInt()): IntArray {
        val px = blank(bgTop)
        val slope = Math.tan(Math.toRadians(angleDeg.toDouble())).toFloat()
        val cx = w / 2f
        val cy = h / 2f
        for (y in 0 until h) {
            for (x in 0 until w) {
                val yLine = cy + (x - cx) * slope
                if (y > yLine) px[y * w + x] = bgBottom
            }
        }
        return px
    }

    /** 在指定归一化位置放一个亮块（模拟主体） */
    private fun withSubject(px: IntArray, nx: Float, ny: Float, size: Int = 26): IntArray {
        val out = px.copyOf()
        val cx = (nx * w).toInt()
        val cy = (ny * h).toInt()
        for (y in (cy - size / 2)..(cy + size / 2)) {
            for (x in (cx - size / 2)..(cx + size / 2)) {
                if (x in 0 until w && y in 0 until h) {
                    out[y * w + x] = 0xFFF2E6C8.toInt()
                }
            }
        }
        return out
    }

    @Test
    fun levelHorizonIsDetectedAsLevel() {
        val report = CompositionAnalyzer.analyze(horizon(0f), w, h)
        assertTrue("水平线应判为水平，实际 ${report.tiltDegrees}", kotlin.math.abs(report.tiltDegrees) <= 0.8f)
        assertEquals(100, report.rules.first { it.key == "level" }.score)
    }

    @Test
    fun tiltedHorizonIsDetected() {
        val report = CompositionAnalyzer.analyze(horizon(3f), w, h)
        assertTrue(
            "3° 倾斜应估出约 3°，实际 ${report.tiltDegrees}",
            report.tiltDegrees in 1.8f..4.2f
        )
        assertTrue(report.needsStraighten)
        assertTrue("倾斜图水平项应扣分", report.rules.first { it.key == "level" }.score < 100)
    }

    @Test
    fun subjectOnThirdsScoresHigherThanCorner() {
        val base = horizon(0f)
        val onThird = CompositionAnalyzer.analyze(withSubject(base, 1f / 3f, 1f / 3f), w, h)
        val corner = CompositionAnalyzer.analyze(withSubject(base, 0.05f, 0.05f, size = 30), w, h)

        val thirdRule = onThird.rules.first { it.key == "thirds" }.score
        val cornerRule = corner.rules.first { it.key == "thirds" }.score
        assertTrue("三分点($thirdRule) 应高于边角($cornerRule)", thirdRule > cornerRule)
        assertTrue("贴角应触发边缘扣分", corner.rules.first { it.key == "edge" }.score < 60)
    }

    @Test
    fun flatImageHasNoGradient() {
        val report = CompositionAnalyzer.analyze(blank(0xFF7A7A7A.toInt()), w, h)
        assertEquals(0f, report.tiltDegrees, 0.001f)
        assertTrue("纯色图不该有主体量感", report.subjectCoverage < 0.02f)
    }

    @Test
    fun suggestedCropKeepsValidAspect() {
        val rect = CompositionAnalyzer.analyze(withSubject(horizon(0f), 0.12f, 0.5f), w, h).suggestedCrop
        if (rect != null) {
            assertTrue(rect.isValid)
            assertTrue(rect.left >= 0f && rect.right <= 1f)
            assertTrue(rect.top >= 0f && rect.bottom <= 1f)
        }
    }

    @Test
    fun framingSuggestsTighterShotForSmallSubject() {
        // 大背景 + 角落一个小主体：应当建议拉近
        val px = horizon(0f)
        val report = CompositionAnalyzer.analyze(withSubject(px, 0.5f, 0.5f, size = 16), w, h)
        val framing = report.framing
        assertTrue("小主体应给出取景建议", framing != null)
        framing!!
        assertTrue("建议倍率应在 1.0–3.2", framing.zoom in 1.0f..3.2f)
        assertTrue("框宽应小于整幅", framing.width < 0.99f)
        assertTrue("要能说明为什么裁", framing.reason.isNotBlank())
    }

    @Test
    fun framingIsNullForFlatImage() {
        val report = CompositionAnalyzer.analyze(blank(0xFF7A7A7A.toInt()), w, h)
        assertTrue("纯色图不该给出取景框", report.framing == null)
    }
}
