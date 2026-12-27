package com.example.mpfor200.screens.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiConversationScrollPolicyTest {
    private val policy = AiConversationScrollPolicy
    private val first = AiConversationScrollState()
    private val fence = AiConversationScrollFence(1, 9, 7, 3)

    private fun ticket(state: AiConversationScrollState = first): AiConversationScrollTicket =
        requireNotNull(policy.schedule(state, fence, 4, true, false, false, false))

    private fun canApply(
        ticket: AiConversationScrollTicket,
        state: AiConversationScrollState = first,
        liveFence: AiConversationScrollFence? = fence,
        index: Int? = 4,
        count: Int = 5,
        dragging: Boolean = false,
        scrolling: Boolean = false,
        tail: Boolean = false
    ): Boolean = policy.canApply(ticket, state, liveFence, index, count, dragging, scrolling, tail)

    private fun moving(state: AiConversationScrollState, dragging: Boolean = true,
                       own: Boolean = false): AiConversationScrollState =
        policy.observeMotion(state, dragging, true, own, false)

    private fun settled(state: AiConversationScrollState, tail: Boolean = true): AiConversationScrollState =
        policy.observeMotion(state, false, false, false, tail)

    @Test fun equalContentTurnsStillUseDistinctSlots() {
        val keys = (0..10).map { AiConversationKeys.turn(1, it) }
        assertEquals(11, keys.toSet().size)
        assertEquals(keys[2], AiConversationKeys.turn(1, 2))
    }

    @Test fun resetNamespaceNeverReusesEarlierRowKey() {
        val next = policy.newHistory(first, armFollow = true)
        assertEquals(2L, next.historyEpoch)
        assertNotEquals(AiConversationKeys.turn(first.historyEpoch, 0),
            AiConversationKeys.turn(next.historyEpoch, 0))
        assertNotEquals(AiConversationKeys.summary(first.historyEpoch),
            AiConversationKeys.summary(next.historyEpoch))
    }

    @Test fun semanticSummaryHeroFeedbackAndTailDoNotCollideWithTurns() {
        val keys = listOf(AiConversationKeys.summary(1), AiConversationKeys.empty(1),
            AiConversationKeys.feedback(1), AiConversationKeys.TAIL,
            AiConversationKeys.turn(1, 0), AiConversationKeys.turn(1, 1))
        assertEquals(keys.size, keys.toSet().size)
    }

    @Test fun streamingFinalReusesSameAppendSlotAndSuppressesTheTransientDuplicate() {
        val completedBefore = 6
        val streamSlot = completedBefore
        assertTrue(AiConversationKeys.renderStream(streamSlot, completedBefore))
        val streamKey = AiConversationKeys.turn(1, streamSlot)
        val finalKey = AiConversationKeys.turn(1, completedBefore)
        assertEquals(streamKey, finalKey)
        assertFalse(AiConversationKeys.renderStream(streamSlot, completedBefore + 1))
        assertFalse(AiConversationKeys.renderStream(null, completedBefore + 1))
    }

    @Test fun staleFutureOrInvalidStreamSlotsDoNotRender() {
        assertFalse(AiConversationKeys.renderStream(4, 3))
        assertFalse(AiConversationKeys.renderStream(2, 3))
        assertFalse(AiConversationKeys.renderStream(-1, -1))
        assertFalse(AiConversationKeys.renderStream(null, 0))
        assertTrue(AiConversationKeys.renderStream(0, 0))
    }

    @Test fun sentinelIndexCountsAllActualOrdinaryItems() {
        assertEquals(10, policy.tailIndex(4, true, true, true, true, true, true))
        assertEquals(3, policy.tailIndex(3, false, false, false, false, false, false))
        assertEquals(2, policy.tailIndex(0, false, true, false, false, true, false))
        val streaming = policy.tailIndex(6, true, false, false, false, true, false)
        val terminal = policy.tailIndex(7, true, false, false, false, false, false)
        assertEquals(streaming, terminal)
    }

    @Test fun invalidAndOverflowItemCountFailClosed() {
        assertNull(policy.tailIndex(-1, false, false, false, false, false, false))
        assertNull(policy.tailIndex(Int.MAX_VALUE, false, false, false, false, false, false))
        assertNull(policy.tailIndex(Int.MAX_VALUE - 1, true, false, false, false, false, false))
        assertEquals(Int.MAX_VALUE - 1,
            policy.tailIndex(Int.MAX_VALUE - 1, false, false, false, false, false, false))
    }

    @Test fun bulkyLastReplyWithoutSentinelIsNotTail() {
        assertFalse(policy.genuineTail(false, 0, 800, null, null))
        assertFalse(policy.genuineTail(true, 0, 800, 799, 1))
    }

    @Test fun genuineTailRequiresFullVisibleSentinelAndNoForwardScroll() {
        assertTrue(policy.genuineTail(false, -20, 800, 799, 1))
        assertTrue(policy.genuineTail(false, 0, 800, 0, 1))
        assertFalse(policy.genuineTail(false, 0, 800, 799, 2))
        assertFalse(policy.genuineTail(false, 0, 800, -1, 1))
        assertFalse(policy.genuineTail(false, 10, 0, 0, 1))
        assertFalse(policy.genuineTail(false, 0, 800, 799, 0))
        assertFalse(policy.genuineTail(false, 0, Int.MAX_VALUE, Int.MAX_VALUE, 1))
    }

    @Test fun latchedFollowingAllowsNewTailGrowthWhenIdle() {
        val run = ticket()
        assertEquals(4, run.tailIndex)
        assertTrue(canApply(run))
        val growth = policy.schedule(first, fence, 5, true, false, false, false)
        assertNotNull(growth)
        assertTrue(canApply(requireNotNull(growth), index = 5, count = 6))
    }

    @Test fun noAutomaticTicketWhenAlreadyAtTailOrNoConversation() {
        assertNull(policy.schedule(first, fence, 4, true, false, false, true))
        assertNull(policy.schedule(first, fence, 4, false, false, false, false))
        assertNull(policy.schedule(first, null, 4, true, false, false, false))
        assertNull(policy.schedule(first, fence, null, true, false, false, false))
        assertNull(policy.schedule(first, fence, -1, true, false, false, false))
    }

    @Test fun dragAndUnownedFlingBlockAutomaticTicketAndApply() {
        assertNull(policy.schedule(first, fence, 4, true, true, false, false))
        assertNull(policy.schedule(first, fence, 4, true, false, true, false))
        val run = ticket()
        assertFalse(canApply(run, dragging = true))
        assertFalse(canApply(run, scrolling = true))
    }

    @Test fun synchronousUserInputInvalidatesTicketBeforeFirstMotionFrame() {
        val run = ticket()
        val manual = policy.manualInput(first, towardTail = false)
        assertFalse(manual.following)
        assertTrue(manual.manualPending)
        assertFalse(manual.manualMotionSeen)
        assertFalse(canApply(run, manual))
        assertNull(policy.schedule(manual, fence, 4, true, false, false, false))
    }

    @Test fun idleTailSnapshotBeforeFirstManualMotionDoesNotRearm() {
        val manual = policy.manualInput(first, towardTail = true)
        assertEquals(manual, settled(manual, tail = true))
        assertFalse(manual.following)
    }

    @Test fun manualDragFlingAndSettleAwayKeepHistoryPosition() {
        val drag = moving(policy.manualInput(first, towardTail = false))
        assertTrue(drag.manualMotionSeen)
        val fling = moving(drag, dragging = false)
        assertTrue(fling.manualPending)
        assertFalse(fling.following)
        val end = settled(fling, tail = false)
        assertFalse(end.following)
        assertFalse(end.manualPending)
        assertNull(policy.schedule(end, fence, 12, true, false, false, false))
    }

    @Test fun manualHistoryIsNotRearmedByLaterLayoutGrowthOrShrink() {
        val manual = settled(moving(policy.manualInput(first, towardTail = false)), false)
        val shrink = settled(manual, true)
        assertEquals(manual, shrink)
        assertNull(policy.schedule(shrink, fence, 4, true, false, false, false))
        assertNull(policy.schedule(shrink, fence.copy(presentationRevision = 8), 8, true,
            false, false, false))
    }

    @Test fun genuineUserMovementTowardSettledTailRearms() {
        val manual = settled(moving(policy.manualInput(first, towardTail = false)), false)
        val towardTail = moving(policy.manualInput(manual, towardTail = true))
        val stillFlinging = moving(towardTail, dragging = false)
        assertFalse(stillFlinging.following)
        val end = settled(stillFlinging, tail = true)
        assertTrue(end.following)
        assertFalse(end.manualPending)
        assertNotNull(policy.schedule(end, fence, 8, true, false, false, false))
    }

    @Test fun movingAwayCannotRearmEvenIfContentShrankToTail() {
        val end = settled(moving(policy.manualInput(first, towardTail = false)), true)
        assertFalse(end.following)
        assertFalse(end.manualPending)
    }

    @Test fun reversalOfActualUserDirectionDoesNotRestoreFollowing() {
        val toward = moving(policy.manualInput(first, towardTail = true))
        val reversed = moving(policy.manualInput(toward, towardTail = false))
        assertFalse(settled(reversed, true).following)
    }

    @Test fun unknownDirectionUnownedMotionDoesNotPretendUserReachedTail() {
        val unowned = moving(first, dragging = false)
        assertTrue(unowned.manualPending)
        assertFalse(unowned.towardTail)
        assertFalse(settled(unowned, true).following)
    }

    @Test fun ownAutomaticScrollDoesNotBecomeManualButRealDragOverridesIt() {
        assertEquals(first, moving(first, dragging = false, own = true))
        val drag = moving(first, dragging = true, own = true)
        assertFalse(drag.following)
        assertTrue(drag.manualPending)
        assertTrue(drag.manualMotionSeen)
    }

    @Test fun explicitReturnToTailOrSendIsNewInteractionAndCanFollowAgain() {
        val run = ticket()
        val manuallyStopped = settled(moving(policy.manualInput(first, false)), false)
        val rearmed = policy.explicitFollow(manuallyStopped)
        assertTrue(rearmed.following)
        assertFalse(rearmed.manualPending)
        assertFalse(canApply(run, rearmed))
        assertTrue(canApply(ticket(rearmed), rearmed))
    }

    @Test fun repeatedExplicitFollowInvalidatesOlderScheduledTicket() {
        val run = ticket()
        val rearmed = policy.explicitFollow(first)
        assertTrue(rearmed.following)
        assertFalse(canApply(run, rearmed))
    }

    @Test fun staleAfterFrameFencesRejectModeAuthSessionAndHistoryChanges() {
        val run = ticket()
        assertFalse(canApply(run, liveFence = null))
        assertFalse(canApply(run, liveFence = fence.copy(sessionGeneration = 10)))
        assertFalse(canApply(run, liveFence = fence.copy(presentationRevision = 8)))
        assertFalse(canApply(run, liveFence = fence.copy(authSequence = 4)))
        assertFalse(canApply(run, liveFence = fence.copy(historyEpoch = 2)))
        assertFalse(canApply(run, state = policy.newHistory(first, true)))
    }

    @Test fun afterFrameTailIndexLayoutCountAndReachedTailAreRechecked() {
        val run = ticket()
        assertFalse(canApply(run, index = 5))
        assertFalse(canApply(run, index = null))
        assertFalse(canApply(run, count = 4))
        assertFalse(canApply(run, count = 6))
        assertFalse(canApply(run, tail = true))
        assertTrue(canApply(run))
    }

    @Test fun leavingOrdinarySurfaceCancelsPendingManualSettleWithoutRearm() {
        val moving = moving(policy.manualInput(first, towardTail = true))
        val left = policy.leaveSurface(moving)
        assertFalse(left.following)
        assertFalse(left.manualPending)
        assertEquals(left, settled(left, true))
        assertEquals(first, policy.leaveSurface(first))
    }

    @Test fun restoringHistoryCanPreserveManualStopAndResetMayArmFreshChat() {
        val stopped = settled(moving(policy.manualInput(first, false)), false)
        val restored = policy.newHistory(stopped, false)
        assertFalse(restored.following)
        assertEquals(2L, restored.historyEpoch)
        assertTrue(policy.newHistory(restored, true).following)
        assertFalse(restored.manualPending)
    }

    @Test fun interactionOrHistoryEpochOverflowPermanentlyStopsAutomation() {
        val interaction = policy.explicitFollow(first.copy(interactionEpoch = Long.MAX_VALUE))
        assertTrue(interaction.terminal)
        assertFalse(policy.explicitFollow(interaction).following)
        assertNull(policy.schedule(interaction, fence, 4, true, false, false, false))
        val history = policy.newHistory(first.copy(historyEpoch = Long.MAX_VALUE), true)
        assertTrue(history.terminal)
        assertFalse(history.following)
        assertEquals(Long.MAX_VALUE, history.historyEpoch)
    }
}
