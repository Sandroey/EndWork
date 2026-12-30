package com.example.mpfor200.screens.ai

import org.junit.Assert.*
import org.junit.Test

class ChatPresentationStateTest {
    private fun ticket() = ChatPresentationTicket(Any(),Any(),1,1,0,Any())
    private val long = "这是已经收到的真实文字，接着是下一段摄影建议。再继续描述实际内容。".repeat(12)

    @Test fun actualCumulativeTextOnlyAndShortFirstPhrase() {
        val t = ticket()
        val start = ChatPresentationState.start(t)
        assertEquals("",start.visible)
        val one = ChatPresentationState.offer(start,t,long,100,true)
        assertTrue(one.visible.isNotEmpty())
        assertTrue(long.startsWith(one.visible))
        assertTrue(one.hasBacklog)
        val next = ChatPresentationState.offer(one,t,long+"末尾",110,true)
        assertEquals(long+"末尾",next.raw)
        assertEquals(one.visible,next.visible)
    }

    @Test fun tickAdvancesOnlyCurrentActualRaw() {
        val t = ticket()
        val state = ChatPresentationState.offer(ChatPresentationState.start(t),t,long,0,true)
        val step = ChatPresentationState.tick(state,t,50,true)
        assertTrue(step.visible.length > state.visible.length)
        assertTrue(step.raw.startsWith(step.visible))
        assertEquals(long,step.raw)
    }

    @Test fun oldTicketCannotMutateNewPresentation() {
        val t = ticket()
        val old = ticket()
        val state = ChatPresentationState.offer(ChatPresentationState.start(t),t,long,1,true)
        assertSame(state,ChatPresentationState.offer(state,old,"foreign",2,true))
        assertSame(state,ChatPresentationState.tick(state,old,500,true))
        assertSame(state,ChatPresentationState.finish(state,old,"foreign terminal",3,true))
        assertSame(state,ChatPresentationState.flush(state,old))
    }

    @Test fun actualCorrectionAndToolRoundResetReplaceImmediately() {
        val t = ticket()
        val state = ChatPresentationState.offer(ChatPresentationState.start(t),t,long,0,true)
        val reset = ChatPresentationState.offer(state,t,"",10,true)
        assertEquals("",reset.raw)
        assertEquals("",reset.visible)
        assertFalse(reset.hasBacklog)
        val correction = ChatPresentationState.offer(state,t,"真实更正。",20,true)
        assertEquals("真实更正。",correction.visible)
        assertFalse(correction.hasBacklog)
    }

    @Test fun burstBacklogHasHardTimeBoundWithNoEventQueue() {
        val t = ticket()
        var state = ChatPresentationState.offer(ChatPresentationState.start(t),t,long,100,true)
        repeat(50) { state = ChatPresentationState.offer(state,t,state.raw+"新",110L+it,true) }
        assertTrue(state.hasBacklog)
        val final = ChatPresentationState.tick(state,t,100+ChatPresentationState.MAX_BACKLOG_MS,true)
        assertEquals(state.raw,final.visible)
        assertFalse(final.hasBacklog)
    }

    @Test fun terminalFinalDataIsImmediateButOnlyPlainVisibleTailCanCatchUp() {
        val t = ticket()
        val start = ChatPresentationState.start(t)
        val ended = ChatPresentationState.finish(start,t,long,100,true)
        assertTrue(ended.terminal)
        assertEquals(long,ended.raw)
        assertTrue(long.startsWith(ended.visible))
        assertTrue(ended.hasBacklog)
        assertSame(ended,ChatPresentationState.offer(ended,t,long+"late",101,true))
        val flushed = ChatPresentationState.tick(ended,t,550,true)
        assertEquals(long,flushed.visible)
        assertFalse(flushed.hasBacklog)
    }

    @Test fun terminalCorrectionIsNeverPacedAsOldText() {
        val t = ticket()
        val state = ChatPresentationState.offer(ChatPresentationState.start(t),t,long,0,true)
        val final = ChatPresentationState.finish(state,t,"更正后的实际答案",20,true)
        assertTrue(final.terminal)
        assertEquals("更正后的实际答案",final.visible)
    }

    @Test fun safetyAndExplicitImmediateTerminalFlush() {
        val t = ticket()
        val state = ChatPresentationState.offer(ChatPresentationState.start(t),t,long,0,true)
        val actual = long+"本次可能产生费用，仍未确认。"
        val warning = ChatPresentationState.offer(state,t,actual,5,true)
        assertEquals(actual,warning.visible)
        val ended = ChatPresentationState.finish(state,t,long,10,false)
        assertEquals(long,ended.visible)
        assertFalse(ended.hasBacklog)
    }

    @Test fun reducedMotionAndManualFlushDoNotDelayText() {
        val t = ticket()
        val start = ChatPresentationState.start(t)
        val off = ChatPresentationState.offer(start,t,long,0,false)
        assertEquals(long,off.visible)
        val moving = ChatPresentationState.offer(start,t,long,0,true)
        assertEquals(long,ChatPresentationState.tick(moving,t,5,false).visible)
        assertEquals(long,ChatPresentationState.flush(moving,t).visible)
    }

    @Test fun partialSurrogateNotRevealedBeforeItsActualPair() {
        val t = ticket()
        val high = "\uD83D"
        val start = ChatPresentationState.offer(ChatPresentationState.start(t),t,high,0,true)
        assertEquals("",start.visible)
        assertFalse(start.hasBacklog)
        assertTrue(start.requiresVisibleOverride)
        val full = ChatPresentationState.offer(start,t,"\uD83D\uDE00"+long,10,true)
        val tick = ChatPresentationState.tick(full,t,60,true)
        val v = tick.visible
        assertTrue(v.isNotEmpty())
        assertFalse(v.last().isHighSurrogate())
        assertTrue(tick.raw.startsWith(v))
        val complete = ChatPresentationState.flush(tick,t)
        assertFalse(complete.requiresVisibleOverride)
    }

    @Test fun commonGraphemeClustersRemainWholeAtChunkBoundary() {
        val t = ticket()
        val unit = "a\u0301"+"👩‍🎨"+"🇨🇳"+"👍🏽"+"\u2764\uFE0F"
        val raw = unit.repeat(20)
        var state = ChatPresentationState.offer(ChatPresentationState.start(t),t,raw,0,true)
        var now = 50L
        while (state.hasBacklog) {
            val visible = state.visible
            assertFalse(visible.last().isHighSurrogate())
            assertFalse(visible.endsWith("\u200D"))
            assertTrue(raw.startsWith(visible))
            if (visible.length < raw.length) {
                val following = raw.codePointAt(visible.length)
                assertFalse(Character.getType(following)==Character.NON_SPACING_MARK.toInt())
                assertFalse(following in 0x1F3FB..0x1F3FF)
                assertFalse(following == 0x200D)
            }
            state = ChatPresentationState.tick(state,t,now,true)
            now += 50
        }
        assertEquals(raw,state.visible)
    }

    @Test fun backwardsClockFlushesRatherThanHoldingOldBacklog() {
        val t = ticket()
        val state = ChatPresentationState.offer(ChatPresentationState.start(t),t,long,100,true)
        assertEquals(long,ChatPresentationState.tick(state,t,99,true).visible)
    }

    @Test fun sameSnapshotDoesNotCreateNewWait() {
        val t = ticket()
        val state = ChatPresentationState.offer(ChatPresentationState.start(t),t,long,100,true)
        assertSame(state,ChatPresentationState.offer(state,t,long,300,true))
        assertEquals(long,ChatPresentationState.tick(state,t,550,true).visible)
    }

    @Test fun actualSafetyTermsDoNotMistakeCoffeeForFee() {
        assertFalse(ChatPresentationState.mustShowImmediately("Warm light on a cup of coffee"))
        assertTrue(ChatPresentationState.mustShowImmediately("A fee may apply."))
        assertTrue(ChatPresentationState.mustShowImmediately("请确认上传授权。"))
    }


    @Test fun actualCriticalProgressOverridesGenericReplyStatus() {
        assertEquals("可能产生费用",ChatPresentationState.progressLabel(true,"可能产生费用"))
        assertEquals("权限不足",ChatPresentationState.progressLabel(true,"权限不足"))
        assertEquals("请求失败",ChatPresentationState.progressLabel(true,"请求失败"))
        assertEquals("正在回答…",ChatPresentationState.progressLabel(true,"准备普通文本"))
        assertEquals("准备普通文本",ChatPresentationState.progressLabel(false,"准备普通文本"))
    }

}
