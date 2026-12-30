package com.example.mpfor200.screens.ai

/** Presentation only; this identity is not a transport or tool authorization. */
internal class ChatPresentationTicket(
    val page: Any,
    val notice: Any,
    val noticeSequence: Long,
    val historyEpoch: Long,
    val slot: Int,
    val run: Any
)

internal class ChatPresentationState private constructor(
    val ticket: ChatPresentationTicket,
    val raw: String,
    private val visibleEnd: Int,
    private val pendingSince: Long?,
    val terminal: Boolean
) {
    val visible: String get() = raw.substring(0, visibleEnd)
    val hasBacklog: Boolean get() = visibleEnd < renderableEnd(raw, terminal)
    // A cumulative snapshot can end in the first half of a surrogate pair.
    // There is nothing safe to tick yet, but the renderer must still use the prefix.
    val requiresVisibleOverride: Boolean get() = visibleEnd < raw.length
    override fun toString() = "ChatPresentationState(redacted)"

    companion object {
        const val TICK_MS = 50L
        const val MAX_BACKLOG_MS = 450L

        fun start(ticket: ChatPresentationTicket) =
            ChatPresentationState(ticket, "", 0, null, false)

        /**
         * A cumulative server snapshot replaces the previous snapshot. No per-event
         * animation backlog, transport delay, inferred text or assistant content is created.
         */
        fun offer(state: ChatPresentationState, expected: ChatPresentationTicket, actual: String,
            nowMs: Long, motionAllowed: Boolean): ChatPresentationState {
            if (state.ticket !== expected || state.terminal) return state
            return update(state, actual, nowMs, motionAllowed && !mustShowImmediately(actual), false)
        }

        /** Terminal data comes from the actual final turn, never from the animation. */
        fun finish(state: ChatPresentationState, expected: ChatPresentationTicket, actual: String,
            nowMs: Long, pacePlainText: Boolean): ChatPresentationState {
            if (state.ticket !== expected || state.terminal) return state
            return update(state, actual, nowMs, pacePlainText && !mustShowImmediately(actual), true)
        }

        fun flush(state: ChatPresentationState, expected: ChatPresentationTicket): ChatPresentationState {
            if (state.ticket !== expected) return state
            val end = renderableEnd(state.raw,state.terminal)
            if (state.visibleEnd == end && state.pendingSince == null) return state
            return ChatPresentationState(state.ticket,state.raw,end,null,state.terminal)
        }

        fun tick(state: ChatPresentationState, expected: ChatPresentationTicket, nowMs: Long,
            motionAllowed: Boolean): ChatPresentationState {
            if (state.ticket !== expected || !state.hasBacklog) return state
            if (!motionAllowed || expired(state.pendingSince,nowMs)) return flush(state,expected)
            val end = nextChunk(state.raw,state.visibleEnd,renderableEnd(state.raw,state.terminal))
            return ChatPresentationState(state.ticket,state.raw,end,
                state.pendingSince.takeIf { end < renderableEnd(state.raw,state.terminal) },state.terminal)
        }

        // Visible safety-related language must not be queued behind an animation.
        private val immediateTerms = listOf("费用","收费","付费","计费","扣费","退款","隐私","授权","权限",
            "失败","未确认","结果未知","风险","未发送","已发送","不要联网","不要上传",
            "危险","警告","许可","同意","确认","定位","联网","删除","发布","停止","不可撤回","撤回")
        private val immediateEnglish = Regex("""\b(?:payment|charge|fee|cost|privacy|permission|failed|unknown|authorization|not\s+sent)\b""",RegexOption.IGNORE_CASE)
        fun mustShowImmediately(text: String): Boolean =
            immediateTerms.any { text.contains(it) } || immediateEnglish.containsMatchIn(text)

        fun progressLabel(hasReply: Boolean, actualProgress: String): String =
            if (!hasReply || mustShowImmediately(actualProgress)) actualProgress else "正在回答…"

        private fun update(state: ChatPresentationState, actual: String, nowMs: Long,
            motionAllowed: Boolean, terminal: Boolean): ChatPresentationState {
            val limit = renderableEnd(actual,terminal)
            // Corrections and actual tool-round resets replace stale text immediately.
            if (!motionAllowed || !actual.startsWith(state.raw) || expired(state.pendingSince,nowMs))
                return ChatPresentationState(state.ticket,actual,limit,null,terminal)
            if (actual == state.raw && terminal == state.terminal) return state
            var end = state.visibleEnd.coerceAtMost(limit)
            // Begin with a short actual phrase instead of manufacturing a waiting delay.
            if (end == 0 && state.raw.isEmpty() && limit > 0) end = nextChunk(actual,0,limit)
            val since = if (end < limit) state.pendingSince ?: nowMs else null
            return ChatPresentationState(state.ticket,actual,end,since,terminal)
        }

        private fun expired(since: Long?, now: Long): Boolean =
            since != null && (since < 0 || now < since || now - since >= MAX_BACKLOG_MS)

        private fun renderableEnd(value: String, terminal: Boolean): Int =
            if (!terminal && value.isNotEmpty() && value.last().isHighSurrogate()) value.length - 1
            else value.length

        /** Bounded short phrase; do not introduce an artificial surrogate/combining/ZWJ split. */
        private fun nextChunk(text: String, start: Int, limit: Int): Int {
            if (start >= limit) return limit
            val budget = when {
                limit - start > 180 -> 24
                limit - start > 60 -> 12
                else -> 7
            }
            var end = start
            var count = 0
            while (end < limit && count < budget) {
                end = clusterEnd(text,end,limit)
                count++
                // Prefer real sentence or line boundaries; do not insert punctuation.
                if (count >= 2 && text[end-1] in "，。！？；,.!?;\n") break
            }
            return end
        }

        private fun isRegional(cp: Int) = cp in 0x1F1E6..0x1F1FF
        private fun isExtend(cp: Int): Boolean {
            val type = Character.getType(cp)
            return type == Character.NON_SPACING_MARK.toInt() ||
                type == Character.COMBINING_SPACING_MARK.toInt() ||
                type == Character.ENCLOSING_MARK.toInt() ||
                cp in 0xFE00..0xFE0F || cp in 0xE0100..0xE01EF ||
                cp in 0x1F3FB..0x1F3FF || cp in 0xE0020..0xE007F
        }

        /** Common extended grapheme cases; updates may extend a previously received cluster. */
        private fun clusterEnd(text: String, start: Int, limit: Int): Int {
            if (start >= limit) return limit
            val first = Character.codePointAt(text,start)
            var end = (start + Character.charCount(first)).coerceAtMost(limit)
            if (first == 0x0D && end < limit && text[end] == '\n') end++
            if (isRegional(first) && end < limit) {
                val next = Character.codePointAt(text,end)
                if (isRegional(next)) end = (end + Character.charCount(next)).coerceAtMost(limit)
            }
            // A new snapshot can append the joiner or marks of the previous grapheme.
            if (first == 0x200D && end < limit) {
                val next = Character.codePointAt(text,end)
                end = (end + Character.charCount(next)).coerceAtMost(limit)
            }
            while (end < limit) {
                val cp = Character.codePointAt(text,end)
                if (isExtend(cp)) {
                    end = (end + Character.charCount(cp)).coerceAtMost(limit)
                } else if (cp == 0x200D) {
                    end = (end + 1).coerceAtMost(limit)
                    if (end < limit) {
                        val next = Character.codePointAt(text,end)
                        end = (end + Character.charCount(next)).coerceAtMost(limit)
                    }
                } else break
            }
            return end
        }
    }
}
