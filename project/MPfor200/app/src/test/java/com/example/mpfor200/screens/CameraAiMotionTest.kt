package com.example.mpfor200.screens

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import com.example.mpfor200.agent.AgentStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraAiMotionTest {
    @Test fun dropAcceleratesFromRestAndTheWholeRimStaysLitAfterTheWave() {
        val steps = (AiMotionFrame.FALL..AiMotionFrame.IMPACT step 54).map {
            AiMotionFrame(it.toFloat()).descent
        }
        assertEquals(0f, steps.first(), 0f)
        assertEquals(.1875f, steps[5], .001f)
        assertEquals(1f, steps.last(), 0f)
        val distances = steps.zipWithNext { a, b -> b - a }
        assertTrue(distances.zipWithNext().all { (a, b) -> b > a })
        for (elapsed in AiMotionFrame.END - AiMotionFrame.IMPACT..6500 step 50) {
            val f = AiMotionFrame((AiMotionFrame.IMPACT + elapsed).toFloat())
            assertEquals(1f, f.travel, 0f)
            assertEquals(1f, f.afterglow, 0f)
        }
    }

    @Test fun gatherBeforeFallingAndWaitForImpactBeforeReleasingLight() {
        for (ms in 0..AiMotionFrame.END) {
            val f = AiMotionFrame(ms.toFloat())
            if (f.descent > 0f) assertEquals(1f, f.gather, 0f)
            if (ms <= AiMotionFrame.IMPACT) {
                assertEquals(0f, f.travel, 0f)
                assertEquals(0f, f.afterglow, 0f)
                assertEquals(0f, f.energy, 0f)
            }
            if (ms in 310..AiMotionFrame.IMPACT) {
                assertEquals(0f, f.toolsAlpha, 0f)
                assertEquals(1f, f.badgeAlpha, 0f)
            }
        }
        val contact = AiMotionFrame(AiMotionFrame.IMPACT.toFloat())
        assertEquals(1f, contact.descent, 0f)
        val end = AiMotionFrame(AiMotionFrame.END.toFloat())
        assertEquals(1f, end.toolsAlpha, 0f)
        assertEquals(1f, end.badgeAlpha, 0f)
        assertEquals(0f, end.folded, 0f)
        assertEquals(1f, end.afterglow, 0f)
        assertEquals(0f, end.energy, 0f)
    }

    @Test fun sweepStartsAtShutterAndMovesUpPastTheTopEdge() {
        val origin = Offset(260f, 697f)
        val unit = sweepUnit(Size(440f, 860f), 1f)
        var y = AiMotionFrame(AiMotionFrame.IMPACT.toFloat()).sweepY(origin, unit)
        assertEquals(origin.y, y, 0f)
        for (ms in AiMotionFrame.IMPACT + 1..AiMotionFrame.END) {
            val next = AiMotionFrame(ms.toFloat()).sweepY(origin, unit)
            assertTrue(next < y)
            y = next
        }
        assertTrue(y + (155f + 34f + 7f + 3f) * unit < 0f)
    }

    @Test fun sweepFollowsPortraitWidthAndIsBoundedInLandscape() {
        assertEquals(2f * sweepUnit(Size(360f, 720f), 1f), sweepUnit(Size(720f, 1440f), 2f), .001f)
        assertTrue(sweepUnit(Size(880f, 390f), 1f) * 310f < 390f)
    }

    @Test fun taskKeepsLightThroughConfirmationUntilDismissedOrCancelled() {
        assertFalse(showAiLight(false, null))
        assertTrue(showAiLight(true, null))
        for (status in listOf(AgentStatus.IDLE, AgentStatus.RUNNING, AgentStatus.AWAITING_CONFIRM,
                AgentStatus.PUBLISHING, AgentStatus.DONE, AgentStatus.FAILED)) {
            assertTrue(showAiLight(false, status))
        }
        assertFalse(showAiLight(true, AgentStatus.CANCELLED))
        assertFalse(showAiLight(false, null))
    }
}
