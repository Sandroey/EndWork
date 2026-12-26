package com.example.mpfor200.agent

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

class SaveOnlyCompletionTest {
    private class Fixture {
        val checkpoint = "checkpoint.json"
        val preview = "preview.jpg"
        val run = AgentRun("test").apply {
            status = AgentStatus.PUBLISHING
            savedOnly = true
            checkpointPath = checkpoint
            outputPath = preview
            steps = listOf(AgentStepResult(tool = "save_gallery", title = "save", status = StepStatus.RUNNING))
        }
        var saverCalls = 0
        val removedCheckpoints = mutableListOf<String>()
        var savedAudits = 0

        suspend fun complete(saver: suspend () -> String?): AgentRun = completeSaveOnly(
            run = run,
            saveStepIndex = 0,
            saver = { saverCalls += 1; saver() },
            removeCheckpoint = { removedCheckpoints += it },
            reportSaved = { savedAudits += 1 }
        )

        fun assertSaveFailed() {
            assertEquals(AgentStatus.AWAITING_CONFIRM, run.status)
            assertFalse(run.savedOnly)
            assertNull(run.savedUri)
            assertNotNull(run.error)
            assertEquals(StepStatus.FAILED, run.steps.single().status)
            assertEquals(preview, run.outputPath)
            assertEquals(checkpoint, run.checkpointPath)
            assertTrue(removedCheckpoints.isEmpty())
            assertEquals(0, savedAudits)
            assertEquals(1, saverCalls)
        }
    }

    @Test fun nullUriKeepsReviewAndCheckpoint() = runBlocking {
        val f = Fixture()
        assertSame(f.run, f.complete { null })
        f.assertSaveFailed()
    }

    @Test fun blankUriIsNotACompletedSave() = runBlocking {
        val f = Fixture()
        f.complete { "  " }
        f.assertSaveFailed()
    }

    @Test fun saverExceptionKeepsReviewAndCheckpoint() = runBlocking {
        val f = Fixture()
        f.complete { throw IOException("fake gallery failure") }
        f.assertSaveFailed()
    }

    @Test fun successCompletesAndCleansUpExactlyOnce() = runBlocking {
        val f = Fixture()
        val uri = "content://test/image/1"
        assertSame(f.run, f.complete { uri })
        assertEquals(AgentStatus.DONE, f.run.status)
        assertTrue(f.run.savedOnly)
        assertEquals(uri, f.run.savedUri)
        assertNull(f.run.error)
        assertEquals(StepStatus.OK, f.run.steps.single().status)
        assertEquals(f.preview, f.run.outputPath)
        assertNull(f.run.checkpointPath)
        assertEquals(listOf(f.checkpoint), f.removedCheckpoints)
        assertEquals(1, f.savedAudits)
        assertEquals(1, f.saverCalls)
    }

    @Test fun cancellationPropagatesWithoutCompletingOrRetrying() = runBlocking {
        val f = Fixture()
        try {
            f.complete { throw CancellationException("fake cancel") }
            fail("Cancellation must propagate to the existing commit handler")
        } catch (_: CancellationException) {
            assertEquals(AgentStatus.PUBLISHING, f.run.status)
            assertEquals(StepStatus.RUNNING, f.run.steps.single().status)
            assertEquals(f.checkpoint, f.run.checkpointPath)
            assertTrue(f.removedCheckpoints.isEmpty())
            assertEquals(0, f.savedAudits)
            assertEquals(1, f.saverCalls)
        }
    }
}
