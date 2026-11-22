package com.example.mpfor200.imaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 构图会话的锁定规则。
 *
 * 之前的问题：每帧都重算取景框，用户一动框就跟着变，体验上像"每次移动都重新开始"。
 * 现在有明确契约：稳定 → 锁一次 → 之后只更新实时主体，不再出框。
 */
class ComposeSessionTest {

    private fun report(stability: Float, zoom: Float = 1.6f, score: Int = 70) = CompositionReport(
        score = score,
        tiltDegrees = 1.0f,
        subjectX = 0.3f,
        subjectY = 0.4f,
        subjectCoverage = 0.12f,
        edgeCutRatio = 0.05f,
        balanceDelta = 0.05f,
        rules = emptyList(),
        diagnosis = "test",
        suggestedCrop = null,
        width = 640,
        height = 480,
        framing = FramingSuggestion(
            left = 0.2f, top = 0.25f, right = 0.2f + 1f / zoom, bottom = 0.25f + 1f / zoom,
            zoom = zoom, gain = 12, reason = "测试"
        ),
        stability = stability
    )

    @Test
    fun locksOnlyAfterTwoStableFrames() {
        val session = ComposeSession()
        assertFalse("第一帧稳定还不够", session.onReport(report(0.9f)))
        assertFalse(session.locked)
        assertTrue("第二帧稳定才锁定", session.onReport(report(0.9f)))
        assertTrue(session.locked)
        assertNotNull(session.framing)
    }

    @Test
    fun unstableFramesNeverLock() {
        val session = ComposeSession()
        repeat(10) { assertFalse(session.onReport(report(0.2f))) }
        assertFalse(session.locked)
        assertNull(session.framing)
    }

    @Test
    fun streakResetsWhenShaken() {
        val session = ComposeSession()
        assertFalse(session.onReport(report(0.9f)))
        assertFalse("中途抖一下要清零", session.onReport(report(0.1f)))
        assertFalse("清零后重新计数", session.onReport(report(0.9f)))
        assertTrue(session.onReport(report(0.9f)))
    }

    @Test
    fun lockedSessionIgnoresLaterFrames() {
        val session = ComposeSession()
        session.onReport(report(0.9f))
        session.onReport(report(0.9f))
        val locked = session.framing

        // 用户移动、画面完全变了，也不允许再改框
        repeat(5) {
            assertFalse(session.onReport(report(0.9f, zoom = 2.4f, score = 91)))
        }
        assertEquals("锁定后的框不能被后续帧替换", locked, session.framing)
    }

    @Test
    fun resetAllowsNewComposition() {
        val session = ComposeSession()
        session.onReport(report(0.9f))
        session.onReport(report(0.9f))
        session.reset()
        assertFalse(session.locked)
        assertNull(session.framing)
        assertFalse(session.onReport(report(0.9f, zoom = 2.0f)))
        assertTrue(session.onReport(report(0.9f, zoom = 2.0f)))
        assertEquals(2.0f, session.framing!!.zoom, 0.001f)
    }

    @Test
    fun locksEvenWhenNoFramingSuggested() {
        // 构图已经不错（framing = null）时也要锁定，否则会反复"扫描"
        val session = ComposeSession()
        val flat = report(0.9f).copy(framing = null)
        session.onReport(flat)
        assertTrue(session.onReport(flat))
        assertTrue(session.locked)
        assertNull(session.framing)
    }
}