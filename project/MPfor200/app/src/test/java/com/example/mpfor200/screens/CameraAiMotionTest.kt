package com.example.mpfor200.screens

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import com.example.mpfor200.agent.AgentRun
import com.example.mpfor200.agent.AgentStatus
import com.example.mpfor200.agent.AgentStepResult
import com.example.mpfor200.agent.StepStatus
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

    @Test fun singleLineStatusFormatsEveryLifecycleStage() {
        assertEquals("", formatAiSingleLineStatus(null, preparing = false))
        assertTrue(formatAiSingleLineStatus(null, preparing = true).contains("AI"))

        val run = AgentRun(intent = "测试").apply {
            status = AgentStatus.RUNNING
            steps = listOf(
                AgentStepResult(tool = "analyze", title = "分析场景", status = StepStatus.OK),
                AgentStepResult(tool = "polish", title = "画质精修", status = StepStatus.RUNNING, reason = "提亮暗部细节"),
                AgentStepResult(tool = "caption", title = "生成文案", status = StepStatus.PENDING)
            )
        }
        assertEquals("画质精修（2/3）· 提亮暗部细节", formatAiSingleLineStatus(run, preparing = false))

        run.status = AgentStatus.AWAITING_CONFIRM
        run.caption = "晚风里的光影"
        assertEquals("处理完成 · 「晚风里的光影」", formatAiSingleLineStatus(run, preparing = false))

        run.status = AgentStatus.PUBLISHING
        assertTrue(formatAiSingleLineStatus(run, preparing = false).contains("发布"))

        run.status = AgentStatus.DONE
        run.postId = 42
        assertEquals("已发布作品 #42", formatAiSingleLineStatus(run, preparing = false))

        run.status = AgentStatus.FAILED
        run.error = "网络超时"
        assertTrue(formatAiSingleLineStatus(run, preparing = false).contains("网络超时"))

        run.status = AgentStatus.CANCELLED
        assertEquals("已取消 AI 处理", formatAiSingleLineStatus(run, preparing = false))
    }

    @Test fun reviewActionsFollowLeftToRightSequentialOrderAndBuildRollbackCandidates() {
        val run = AgentRun(intent = "测试").apply {
            status = AgentStatus.AWAITING_CONFIRM
            sourcePath = "/tmp/src.jpg"
            outputPath = "/tmp/final.jpg"
            caption = "城市微光"
            steps = listOf(
                AgentStepResult(tool = "analyze", title = "分析画面", status = StepStatus.OK),
                AgentStepResult(tool = "denoise", title = "智能降噪", status = StepStatus.OK, detail = "去噪完成"),
                AgentStepResult(tool = "tone", title = "影调增强", status = StepStatus.OK, detail = "拉升动态范围")
            )
            snapshotPaths = listOf("", "/tmp/s1.jpg", "/tmp/s2.jpg")
        }

        val candidates = buildAiRollbackCandidates(run)
        assertEquals(3, candidates.size)
        assertEquals(-1, candidates[0].stepIndex)
        assertEquals("原图", candidates[0].label)
        assertFalse(candidates[0].isCurrentLatest)
        assertEquals(1, candidates[1].stepIndex)
        assertEquals(2, candidates[2].stepIndex)
        assertTrue(candidates[2].isCurrentLatest)
        assertEquals("/tmp/final.jpg", candidates[2].imagePath)

        val actions = buildAiReviewActions(run, canRollback = candidates.size > 1, hasRecipe = true)
        assertEquals(
            listOf(
                AiReviewAction.ROLLBACK,
                AiReviewAction.CAPTION,
                AiReviewAction.SAVE_RECIPE,
                AiReviewAction.PUBLISH,
                AiReviewAction.RETAKE
            ),
            actions
        )

        run.status = AgentStatus.DONE
        assertEquals(listOf(AiReviewAction.NEXT_SHOT), buildAiReviewActions(run, canRollback = true, hasRecipe = true))

        run.status = AgentStatus.FAILED
        run.checkpointPath = "/tmp/cp.jpg"
        assertEquals(
            listOf(AiReviewAction.RESUME, AiReviewAction.RETRY, AiReviewAction.DISCARD),
            buildAiReviewActions(run, canRollback = true, hasRecipe = true)
        )
    }
}
