package com.example.mpfor200.screens

import com.example.mpfor200.agent.AgentRun
import com.example.mpfor200.agent.AgentStatus
import com.example.mpfor200.agent.AgentStepResult
import com.example.mpfor200.agent.StepStatus
import kotlinx.coroutines.Job
import org.junit.Assert.*
import org.junit.Test

class CameraSaveFeedbackTest {
    private fun step(tool: String, status: StepStatus) =
        AgentStepResult(tool = tool, title = tool, status = status)

    private fun failedRun() = AgentRun().apply {
        status = AgentStatus.AWAITING_CONFIRM
        error = "相册写入失败"
        outputPath = "preview.jpg"
        checkpointPath = "checkpoint.json"
        steps = listOf(step("jimeng_polish", StepStatus.OK), step("save_gallery", StepStatus.FAILED))
    }

    private fun savedRun(vararg attemptSteps: AgentStepResult) = AgentRun().apply {
        status = AgentStatus.DONE
        savedOnly = true
        savedUri = "content://fake/gallery/1"
        steps = attemptSteps.toList() + step("save_gallery", StepStatus.OK)
    }

    @Test fun failureReportsFailureWithoutClaimingSuccess() {
        val run = failedRun()
        assertTrue(hasGallerySaveFailure(run))
        assertEquals(CameraSaveFeedback.FAILED, cameraSaveFeedback(run))
        assertFalse(cameraSaveFeedback(run).saved)
        assertTrue(cameraSaveFeedback(run).message!!.contains("保存失败"))
        assertEquals("preview.jpg", run.outputPath)
        assertEquals("checkpoint.json", run.checkpointPath)
    }

    @Test fun incompleteOrInvalidDoneNeverReportsSaveSuccess() {
        val preview = AgentRun().apply { status = AgentStatus.AWAITING_CONFIRM }
        assertNull(CameraSaveRetryConfirmation.create(preview, false))
        assertEquals(CameraSaveFeedback.NONE, cameraSaveFeedback(preview))
        val run = savedRun(step("jimeng_polish", StepStatus.OK))
        run.savedUri = null
        assertEquals(CameraSaveFeedback.UNCONFIRMED, cameraSaveFeedback(run))
        run.savedUri = " "
        assertFalse(cameraSaveFeedback(run).saved)
        run.savedUri = "content://fake/gallery/1"
        run.savedOnly = false
        assertFalse(cameraSaveFeedback(run).saved)
    }

    @Test fun latestAttemptDeterminesPolishAndFallback() {
        assertEquals(CameraSaveFeedback.POLISHED, cameraSaveFeedback(savedRun(
            step("jimeng_polish", StepStatus.OK)
        )))
        assertEquals(CameraSaveFeedback.LOCAL_FALLBACK, cameraSaveFeedback(savedRun(
            step("jimeng_polish", StepStatus.OK),
            step("cloud_superres", StepStatus.OK),
            step("save_gallery", StepStatus.FAILED),
            step("jimeng_polish", StepStatus.SKIPPED)
        )))
        assertEquals(CameraSaveFeedback.CLOUD_SUPERRES, cameraSaveFeedback(savedRun(
            step("jimeng_polish", StepStatus.SKIPPED),
            step("cloud_superres", StepStatus.OK)
        )))
        assertEquals(CameraSaveFeedback.LOCAL_FALLBACK, cameraSaveFeedback(savedRun(
            step("jimeng_polish", StepStatus.SKIPPED),
            step("cloud_superres", StepStatus.SKIPPED)
        )))
        assertEquals(CameraSaveFeedback.SAVED, cameraSaveFeedback(savedRun()))
    }

    @Test fun commitFeedbackRequiresActiveJobOwnedByTheSameRun() {
        val run = savedRun(step("jimeng_polish", StepStatus.OK))
        val otherRun = savedRun(step("jimeng_polish", StepStatus.OK))
        val job = Job()
        val replacementJob = Job()
        try {
            assertTrue(canDeliverCameraCommitFeedback(run, run, job, job))
            assertFalse(canDeliverCameraCommitFeedback(run, otherRun, job, job))
            assertFalse(canDeliverCameraCommitFeedback(run, null, job, job))
            assertFalse(canDeliverCameraCommitFeedback(run, run, job, replacementJob))
            assertFalse(canDeliverCameraCommitFeedback(run, run, job, null))
            assertFalse(canDeliverCameraCommitFeedback(run, run, null, null))
            job.cancel()
            // Simulate a swallowed cancellation with a result still marked DONE.
            assertEquals(AgentStatus.DONE, run.status)
            assertFalse(canDeliverCameraCommitFeedback(run, run, job, job))
        } finally {
            job.cancel()
            replacementJob.cancel()
        }
    }

    @Test fun commitFeedbackOnlyRendersFinishedOrReviewableStates() {
        val run = failedRun()
        val job = Job()
        try {
            for (state in listOf(AgentStatus.DONE, AgentStatus.FAILED, AgentStatus.AWAITING_CONFIRM)) {
                run.status = state
                assertTrue(canDeliverCameraCommitFeedback(run, run, job, job))
            }
            for (state in listOf(AgentStatus.CANCELLED, AgentStatus.IDLE, AgentStatus.RUNNING, AgentStatus.PUBLISHING)) {
                run.status = state
                assertFalse(canDeliverCameraCommitFeedback(run, run, job, job))
            }
            // A completed job is no longer an active owner even if the run is DONE.
            run.status = AgentStatus.DONE
            job.complete()
            assertFalse(canDeliverCameraCommitFeedback(run, run, job, job))
        } finally {
            job.cancel()
        }
    }

    @Test fun retryPromptBindsRunAttemptAndRequestedDestination() {
        val run = failedRun()
        val save = CameraSaveRetryConfirmation.create(run, false)!!
        val publish = CameraSaveRetryConfirmation.create(run, true)!!
        assertTrue(save.matches(run))
        assertTrue(publish.matches(run))
        assertFalse(save.publishToCommunity)
        assertTrue(publish.publishToCommunity)
        assertTrue(save.message.contains("上传原图"))
        assertTrue(save.message.contains("额度或产生费用"))
        assertTrue(save.message.contains("不会发布"))
        assertTrue(publish.message.contains("发布到社区"))
        assertFalse(save.matches(failedRun()))
        assertFalse(save.matches(null))
        assertTrue(save.authorizes(run, deferCloudCommit = true, requestedPublish = false))
        assertTrue(publish.authorizes(run, deferCloudCommit = true, requestedPublish = true))
        assertFalse(save.authorizes(run, deferCloudCommit = false, requestedPublish = false))
        assertFalse(save.authorizes(run, deferCloudCommit = true, requestedPublish = true))
        assertFalse(save.authorizes(failedRun(), deferCloudCommit = true, requestedPublish = false))

        run.status = AgentStatus.PUBLISHING
        assertFalse(save.matches(run))
        run.status = AgentStatus.AWAITING_CONFIRM
        run.steps = run.steps.dropLast(1) + run.steps.last().copy(durationMs = 1L)
        assertFalse(save.matches(run))
        assertTrue(CameraSaveRetryConfirmation.create(run, false)!!.matches(run))
    }
}
