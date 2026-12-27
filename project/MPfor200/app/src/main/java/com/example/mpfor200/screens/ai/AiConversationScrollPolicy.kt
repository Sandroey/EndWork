package com.example.mpfor200.screens.ai

/** UI-only keys; never text hashes, model IDs or persisted conversation fields. */
internal object AiConversationKeys {
    const val TAIL = "ai_conversation_tail"
    fun turn(epoch: Long, slot: Int): String = "ai_turn_" + epoch + "_" + slot
    fun summary(epoch: Long): String = "ai_summary_" + epoch
    fun empty(epoch: Long): String = "ai_empty_" + epoch
    fun feedback(epoch: Long): String = "ai_feedback_" + epoch

    /** Streaming occupies the next append slot only; a final turn replaces it, not duplicates it. */
    fun renderStream(frozenSlot: Int?, completed: Int): Boolean =
        frozenSlot != null && frozenSlot >= 0 && frozenSlot == completed
}

/** In-process conversation scroll state, independent of chat transport or saved history. */
internal data class AiConversationScrollState(
    val historyEpoch: Long = 1,
    val interactionEpoch: Long = 0,
    val following: Boolean = true,
    val manualPending: Boolean = false,
    val manualMotionSeen: Boolean = false,
    val towardTail: Boolean = false,
    val terminal: Boolean = false
)

/** Only scrolling presentation identity; no text, photo, credential or operation authority. */
internal data class AiConversationScrollFence(
    val historyEpoch: Long,
    val sessionGeneration: Long,
    val presentationRevision: Long,
    val authSequence: Long
)

internal data class AiConversationScrollMotion(
    val ordinaryChat: Boolean,
    val dragging: Boolean,
    val scrolling: Boolean,
    val ownAutomaticScroll: Boolean,
    val genuineTail: Boolean
)

internal data class AiConversationScrollTicket(
    val fence: AiConversationScrollFence,
    val interactionEpoch: Long,
    val tailIndex: Int
)

internal object AiConversationScrollPolicy {
    private fun bump(state: AiConversationScrollState): AiConversationScrollState =
        if (state.terminal || state.interactionEpoch == Long.MAX_VALUE)
            state.copy(following = false, manualPending = false, terminal = true)
        else state.copy(interactionEpoch = state.interactionEpoch + 1)

    /** Only explicit clear/new history restoration advances row-key namespace. */
    fun newHistory(state: AiConversationScrollState, armFollow: Boolean): AiConversationScrollState {
        val advanced = bump(state)
        if (advanced.terminal || state.historyEpoch == Long.MAX_VALUE)
            return advanced.copy(terminal = true, following = false, manualPending = false)
        return advanced.copy(historyEpoch = state.historyEpoch + 1, following = armFollow,
            manualPending = false, manualMotionSeen = false, towardTail = false)
    }

    /** Only an actual user send, explicit return-to-tail or fresh conversation may call this. */
    fun explicitFollow(state: AiConversationScrollState): AiConversationScrollState {
        val next = bump(state)
        return if (next.terminal) next else next.copy(following = true, manualPending = false,
            manualMotionSeen = false, towardTail = false)
    }

    /**
     * Synchronous on actual user input, before a suspended automatic scroll can be applied.
     * Track last user direction: content shrinking underneath history is not a user reaching tail.
     */
    fun manualInput(state: AiConversationScrollState, towardTail: Boolean): AiConversationScrollState {
        if (state.terminal) return state
        if (state.manualPending && !state.following && state.towardTail == towardTail) return state
        val next = bump(state)
        return if (next.terminal) next else next.copy(following = false, manualPending = true,
            manualMotionSeen = state.manualPending && state.manualMotionSeen, towardTail = towardTail)
    }

    /**
     * A drag or unowned scroll stays manual through fling. An initial idle/layout snapshot
     * after user input is not proof of settling. Only observed user motion followed by
     * genuine settled tail in the user's toward-tail direction may restore following.
     */
    fun observeMotion(
        state: AiConversationScrollState,
        dragging: Boolean,
        scrolling: Boolean,
        ownAutomaticScroll: Boolean,
        genuineTail: Boolean
    ): AiConversationScrollState {
        if (state.terminal) return state
        val userMotion = dragging || (scrolling && !ownAutomaticScroll)
        if (userMotion) {
            val next = if (state.manualPending) state else manualInput(state, towardTail = false)
            return if (next.terminal || next.manualMotionSeen) next else next.copy(manualMotionSeen = true)
        }
        if (!dragging && !scrolling && !ownAutomaticScroll &&
            state.manualPending && state.manualMotionSeen) {
            val next = bump(state)
            return if (next.terminal) next else next.copy(
                following = state.towardTail && genuineTail,
                manualPending = false, manualMotionSeen = false, towardTail = false
            )
        }
        return state
    }

    /** An interrupted manual gesture must not settle against a different panel's layout. */
    fun leaveSurface(state: AiConversationScrollState): AiConversationScrollState {
        if (!state.manualPending || state.terminal) return state
        return bump(state).copy(following = false, manualPending = false,
            manualMotionSeen = false, towardTail = false)
    }

    /** A bulky final reply is not the tail; only the last semantic sentinel fully visible qualifies. */
    fun genuineTail(
        canScrollForward: Boolean,
        viewportStart: Int,
        viewportEnd: Int,
        sentinelOffset: Int?,
        sentinelSize: Int?
    ): Boolean = !canScrollForward && viewportEnd >= viewportStart &&
        sentinelOffset != null && sentinelSize != null && sentinelSize > 0 &&
        sentinelOffset >= viewportStart &&
        sentinelOffset.toLong() + sentinelSize <= viewportEnd.toLong()

    /** Number of actual ordinary-chat items BEFORE the last fixed sentinel. */
    fun tailIndex(
        completed: Int,
        summary: Boolean,
        emptyHero: Boolean,
        uncertainty: Boolean,
        message: Boolean,
        stream: Boolean,
        feedback: Boolean
    ): Int? {
        if (completed < 0) return null
        val count = completed.toLong() +
            listOf(summary, emptyHero, uncertainty, message, stream, feedback).count { it }
        // Index plus the sentinel must be representable.
        return count.takeIf { it < Int.MAX_VALUE }?.toInt()
    }

    /** A prior latched tail may grow offscreen on content growth; manual history cannot. */
    fun schedule(
        state: AiConversationScrollState,
        fence: AiConversationScrollFence?,
        tailIndex: Int?,
        hasConversation: Boolean,
        dragging: Boolean,
        scrolling: Boolean,
        genuineTail: Boolean
    ): AiConversationScrollTicket? {
        if (state.terminal || !state.following || state.manualPending ||
            fence == null || fence.historyEpoch != state.historyEpoch ||
            tailIndex == null || tailIndex < 0 || !hasConversation ||
            dragging || scrolling || genuineTail) return null
        return AiConversationScrollTicket(fence, state.interactionEpoch, tailIndex)
    }

    /** Rechecked after a layout frame immediately before a default-priority sentinel jump. */
    fun canApply(
        ticket: AiConversationScrollTicket,
        state: AiConversationScrollState,
        liveFence: AiConversationScrollFence?,
        liveTailIndex: Int?,
        actualLayoutCount: Int,
        dragging: Boolean,
        scrolling: Boolean,
        genuineTail: Boolean
    ): Boolean = !state.terminal && state.following && !state.manualPending &&
        state.historyEpoch == ticket.fence.historyEpoch &&
        state.interactionEpoch == ticket.interactionEpoch &&
        liveFence == ticket.fence && liveTailIndex == ticket.tailIndex &&
        ticket.tailIndex >= 0 && ticket.tailIndex.toLong() + 1 == actualLayoutCount.toLong() &&
        !dragging && !scrolling && !genuineTail
}
