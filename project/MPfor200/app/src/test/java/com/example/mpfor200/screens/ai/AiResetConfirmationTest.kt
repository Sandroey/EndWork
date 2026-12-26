package com.example.mpfor200.screens.ai

import androidx.compose.runtime.MutableState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiResetConfirmationTest {
    private fun token(mode: AiMode, generation: Long = 0) = AiResetToken(mode, generation)

    @Test fun cancelledOrDismissedDoesNotResetEitherMode() {
        for (mode in AiMode.entries) {
            assertFalse(canConfirmAiReset(null, token(mode), true))
        }
    }

    @Test fun staleModeConfirmationDoesNotClearDifferentSession() {
        assertFalse(canConfirmAiReset(token(AiMode.Chat), token(AiMode.Task), true))
        assertFalse(canConfirmAiReset(token(AiMode.Task), token(AiMode.Chat), true))
    }

    @Test fun busyOrUnavailableSessionCannotBeReset() {
        for (mode in AiMode.entries) {
            assertFalse(canConfirmAiReset(token(mode), token(mode), false))
        }
    }

    @Test fun confirmedCurrentRevisionIsAllowed() {
        for (mode in AiMode.entries) {
            assertTrue(canConfirmAiReset(token(mode, 12), token(mode, 12), true))
        }
    }

    @Test fun replacementWithinSameModeInvalidatesOldDialog() {
        for (mode in AiMode.entries) {
            val requested = token(mode, 9)
            val replacement = token(mode, nextAiResetGeneration(requested.generation))
            assertFalse(canConfirmAiReset(requested, replacement, true))
            assertTrue(canConfirmAiReset(replacement, replacement, true))
        }
    }

    @Test fun aSwitchAwayAndBackCannotRestoreAnOldApproval() {
        val pending = token(AiMode.Chat, 0)
        val away = token(AiMode.Task, nextAiResetGeneration(pending.generation))
        val back = token(AiMode.Chat, nextAiResetGeneration(away.generation))
        assertEquals(2L, back.generation)
        assertFalse(canConfirmAiReset(pending, away, true))
        assertFalse(canConfirmAiReset(pending, back, true))
    }

    @Test fun trackedStateDelegateChangesGenerationSynchronouslyEvenOnSameValueWrite() {
        val fake = object : MutableState<String> {
            override var value: String = "old"
            override fun component1(): String = value
            override fun component2(): (String) -> Unit = { value = it }
        }
        var revision = 0L
        var photo by ResetTrackedState(fake) { revision = nextAiResetGeneration(revision) }
        val pending = token(AiMode.Task, revision)
        assertEquals("old", photo)
        assertEquals(0L, revision)
        photo = "new"
        assertEquals(1L, revision)
        assertEquals("new", fake.value)
        assertFalse(canConfirmAiReset(pending, token(AiMode.Task, revision), true))
        val second = token(AiMode.Task, revision)
        photo = "new"
        assertEquals(2L, revision)
        assertFalse(canConfirmAiReset(second, token(AiMode.Task, revision), true))
    }

    @Test fun lateSameModeCompletionAndEvenSameValueReplacementInvalidate() {
        val pending = token(AiMode.Task, 17)
        val lateCompletion = token(AiMode.Task, nextAiResetGeneration(pending.generation))
        val sameValueReplacement = token(AiMode.Task, nextAiResetGeneration(lateCompletion.generation))
        assertFalse(canConfirmAiReset(pending, lateCompletion, true))
        assertFalse(canConfirmAiReset(lateCompletion, sameValueReplacement, true))
        assertTrue(canConfirmAiReset(sameValueReplacement, sameValueReplacement, true))
    }
}
