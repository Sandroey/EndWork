package com.example.mpfor200.agent.session

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.ConcurrentLinkedQueue

class MainAgentSessionTest {
    private class Scenario(initial: AgentSessionActivityRole = AgentSessionActivityRole.HOME) {
        var now = 1_000L
        var clockFails = false
        val main = MainAgentSession { if (clockFails) error("synthetic clock unavailable") else now }
        var notice = AgentSessionNotice(Any(),1L)
        var active: AgentSessionActivity
        var token: AgentConversationToken
        init {
            assertTrue(main.observeNotice(notice))
            active = requireNotNull(main.registerActivity(initial))
            assertTrue(main.activityStarted(active))
            assertTrue(main.activityResumed(active))
            if (initial == AgentSessionActivityRole.HOME) assertTrue(main.setHomeSurfaceVisible(active,true))
            token = requireNotNull(main.conversationToken(active,notice))
        }
        fun go(role: AgentSessionActivityRole): AgentSessionActivity {
            val previous = active
            val next = requireNotNull(main.registerActivity(role))
            assertTrue(main.activityStarted(next))
            assertTrue(main.activityPaused(previous))
            assertTrue(main.activityResumed(next))
            assertTrue(main.activityStopped(previous))
            assertTrue(main.activityDestroyed(previous))
            active = next
            if (role == AgentSessionActivityRole.HOME) assertTrue(main.setHomeSurfaceVisible(next,true))
            return next
        }
        fun observeNewNotice(newNotice: AgentSessionNotice = AgentSessionNotice(Any(),notice.sequence + 1)) {
            assertTrue(main.observeNotice(newNotice))
            notice = newNotice
            token = requireNotNull(main.conversationToken(active,notice))
        }
        fun observeTurn(user: String, reply: String): Boolean {
            val pending = requireNotNull(main.observeOrdinaryStarted(active,notice,token))
            return main.observeOrdinaryCompleted(active,notice,token,pending,user,reply)
        }
        fun snapshot() = requireNotNull(main.conversationSnapshot(active,notice,token))
        fun startPublic(id: Int, region: AgentPublicRegion? = AgentPublicRegion.NANJING,
            style: AgentPublicStyle? = AgentPublicStyle.NIGHT): AgentPublicBrowseTicket =
            requireNotNull(main.beginPublicBrowse(active,notice,token,AgentPublicPostObservation(id,region,style)))
        fun visit(id: Int, region: AgentPublicRegion? = AgentPublicRegion.NANJING,
            style: AgentPublicStyle? = AgentPublicStyle.NIGHT): Boolean {
            val ticket = startPublic(id,region,style)
            go(AgentSessionActivityRole.PUBLIC_DETAIL)
            assertTrue(main.markPublicDetailVisible(active,notice,token,ticket,id))
            now += 700L
            val recorded = main.completePublicView(active,notice,token,ticket)
            go(AgentSessionActivityRole.HOME)
            return recorded
        }
        fun three(): AgentProactiveSuggestion {
            repeat(3) { assertTrue(visit(it+1)) }
            return requireNotNull(main.suggestionForHome(active,notice,token))
        }
    }

    @Test fun noConversationWithoutActualExclusiveForegroundAndCurrentNotice() {
        val main = MainAgentSession { 1L }
        val notice = AgentSessionNotice(Any(),1L)
        val home = requireNotNull(main.registerActivity(AgentSessionActivityRole.HOME))
        assertFalse(main.activityResumed(home))
        assertNull(main.conversationToken(home,notice))
        assertTrue(main.observeNotice(notice))
        assertTrue(main.activityStarted(home))
        assertNull(main.conversationToken(home,notice))
        assertTrue(main.activityResumed(home))
        val token = requireNotNull(main.conversationToken(home,notice))
        assertNull(main.claimColdGreeting(home,notice,token)) // Home tab not actually visible
        assertTrue(main.setHomeSurfaceVisible(home,true))
        assertNotNull(main.claimColdGreeting(home,notice,token))
        assertNull(main.claimColdGreeting(home,notice,token))
        assertNull(main.conversationSnapshot(home,notice,token)) // no ordinary history in Home
        assertNull(main.conversationToken(home,null))
        assertSame(token,main.conversationToken(home,notice)) // stale action did not clear actual notice
    }

    @Test fun ordinaryConversationPersistsAcrossRealActivityTransitionsAndBackgroundWithoutReplay() {
        val s=Scenario(AgentSessionActivityRole.ASSISTANT)
        val first=s.token
        assertTrue(s.observeTurn("拍照有什么建议？","先确定主体和光线。"))
        val old=s.active
        s.go(AgentSessionActivityRole.HOME)
        assertSame(first,s.main.conversationToken(s.active,s.notice))
        assertNull(s.main.conversationSnapshot(s.active,s.notice,first))
        assertFalse(s.main.activityResumed(old))
        assertTrue(s.main.activityPaused(s.active))
        assertTrue(s.main.activityStopped(s.active))
        assertNull(s.main.conversationToken(s.active,s.notice))
        assertTrue(s.main.activityStarted(s.active))
        assertTrue(s.main.activityResumed(s.active))
        assertTrue(s.main.setHomeSurfaceVisible(s.active,true))
        s.go(AgentSessionActivityRole.ASSISTANT)
        assertSame(first,s.main.conversationToken(s.active,s.notice))
        assertEquals(listOf("拍照有什么建议？","先确定主体和光线。"),s.snapshot().messages.map { it.text })
    }

    @Test fun oldCompletedSourceCannotAppendInAnotherForegroundEpochOrNewConversation() {
        val s=Scenario(AgentSessionActivityRole.ASSISTANT)
        val token=s.token
        val old=requireNotNull(s.main.observeOrdinaryStarted(s.active,s.notice,token))
        assertTrue(s.main.activityPaused(s.active))
        assertTrue(s.main.activityResumed(s.active))
        val fresh=requireNotNull(s.main.observeOrdinaryStarted(s.active,s.notice,token))
        assertFalse(s.main.observeOrdinaryCompleted(s.active,s.notice,token,old,"old","late"))
        assertTrue(s.main.observeOrdinaryCompleted(s.active,s.notice,token,fresh,"new","actual"))
        assertFalse(s.main.observeOrdinaryCompleted(s.active,s.notice,token,fresh,"new","duplicate"))
        assertEquals(2,s.snapshot().messages.size)
        val next=requireNotNull(s.main.newConversation(s.active,s.notice,token))
        assertNotSame(token,next)
        assertNull(s.main.conversationSnapshot(s.active,s.notice,token))
        s.token=next
        assertTrue(s.snapshot().messages.isEmpty())
        assertFalse(s.main.observeOrdinaryCompleted(s.active,s.notice,token,fresh,"new","old token"))
    }

    @Test fun newNoticeSameAccountOpaqueReplacementCannotCarryHistoryOrPendingObservation() {
        val s=Scenario(AgentSessionActivityRole.ASSISTANT)
        assertTrue(s.observeTurn("前账号消息","旧回复"))
        val oldToken=s.token
        val oldNotice=s.notice
        val old=requireNotNull(s.main.observeOrdinaryStarted(s.active,s.notice,s.token))
        // A wrapper for the same actual notice is not a new conversation.
        assertTrue(s.main.observeNotice(AgentSessionNotice(oldNotice.reference,oldNotice.sequence)))
        assertSame(oldToken,s.main.conversationToken(s.active,s.notice))
        s.observeNewNotice()
        assertNotSame(oldToken,s.token)
        assertTrue(s.snapshot().messages.isEmpty())
        assertFalse(s.main.observeNotice(oldNotice))
        assertSame(s.token,s.main.conversationToken(s.active,s.notice))
        assertFalse(s.main.observeOrdinaryCompleted(s.active,oldNotice,oldToken,old,"private","late"))
        val current=requireNotNull(s.main.observeOrdinaryStarted(s.active,s.notice,s.token))
        assertFalse(s.main.cancelOrdinaryObservation(s.active,oldNotice,oldToken,old))
        assertTrue(s.main.observeOrdinaryCompleted(s.active,s.notice,s.token,current,"fresh","current"))
    }

    @Test fun missingNoticeAndSameSequenceConflictFailClosedWithoutResurrectingOldText() {
        val s=Scenario(AgentSessionActivityRole.ASSISTANT)
        assertTrue(s.observeTurn("hello","there"))
        val first=s.token
        assertFalse(s.main.observeNotice(null))
        assertNull(s.main.conversationToken(s.active,s.notice))
        // Actual re-observation creates a new empty session, never old history.
        assertTrue(s.main.observeNotice(s.notice))
        s.token=requireNotNull(s.main.conversationToken(s.active,s.notice))
        assertNotSame(first,s.token)
        assertTrue(s.snapshot().messages.isEmpty())
        val conflict=AgentSessionNotice(Any(),s.notice.sequence)
        assertFalse(s.main.observeNotice(conflict))
        assertFalse(s.main.observeNotice(s.notice))
        assertFalse(s.main.observeNotice(conflict))
        assertNull(s.main.conversationToken(s.active,s.notice))
        s.observeNewNotice()
        assertTrue(s.snapshot().messages.isEmpty())
        assertFalse(s.main.observeNotice(conflict))
        assertSame(s.token,s.main.conversationToken(s.active,s.notice))
    }

    @Test fun actualTerminalNoticePermanentlyDisablesSessionEvenWithNewLifecycle() {
        val s=Scenario()
        val terminal=AgentSessionNotice(Any(),Long.MAX_VALUE,true)
        assertFalse(s.main.observeNotice(terminal))
        assertNull(s.main.conversationToken(s.active,terminal))
        assertFalse(s.main.observeNotice(AgentSessionNotice(Any(),2L)))
        s.go(AgentSessionActivityRole.ASSISTANT)
        assertNull(s.main.conversationToken(s.active,s.notice))
        assertNull(s.main.conversationSnapshot(s.active,s.notice,s.token))
    }

    @Test fun multiResumedActivityIsAmbiguousAndDoesNotGiveOrdinaryObservation() {
        val s=Scenario(AgentSessionActivityRole.ASSISTANT)
        val old=requireNotNull(s.main.observeOrdinaryStarted(s.active,s.notice,s.token))
        val other=requireNotNull(s.main.registerActivity(AgentSessionActivityRole.OTHER))
        assertTrue(s.main.activityStarted(other)); assertTrue(s.main.activityResumed(other))
        assertNull(s.main.conversationToken(s.active,s.notice))
        assertNull(s.main.conversationToken(other,s.notice))
        assertFalse(s.main.observeOrdinaryCompleted(s.active,s.notice,s.token,old,"old","late"))
        assertTrue(s.main.activityPaused(other));assertTrue(s.main.activityStopped(other));assertTrue(s.main.activityDestroyed(other))
        assertSame(s.token,s.main.conversationToken(s.active,s.notice))
        assertFalse(s.main.observeOrdinaryCompleted(s.active,s.notice,s.token,old,"old","late"))
        assertTrue(s.observeTurn("fresh","completed"))
    }

    @Test fun greetingIsProcessLocalOneTimeAndNeverClaimsAnUnknownAction() {
        val s=Scenario(AgentSessionActivityRole.OTHER)
        assertNull(s.main.claimColdGreeting(s.active,s.notice,s.token))
        s.go(AgentSessionActivityRole.ASSISTANT)
        val greet=requireNotNull(s.main.claimColdGreeting(s.active,s.notice,s.token))
        assertEquals(AgentSessionMessageOrigin.COLD_GREETING,greet.origin)
        assertEquals(AgentSessionMessageRole.ASSISTANT,greet.role)
        assertSame(greet,s.snapshot().messages.single())
        s.go(AgentSessionActivityRole.HOME)
        assertNull(s.main.claimColdGreeting(s.active,s.notice,s.token))
        s.observeNewNotice()
        s.go(AgentSessionActivityRole.ASSISTANT)
        assertTrue(s.snapshot().messages.isEmpty())
        assertNull(s.main.claimColdGreeting(s.active,s.notice,s.token))
    }

    @Test fun completedPairsAreBoundedImmutableAndEvictWholeEntries() {
        val s=Scenario(AgentSessionActivityRole.ASSISTANT)
        repeat(35) { assertTrue(s.observeTurn("u"+it,"a"+it)) }
        val list=s.snapshot().messages
        assertEquals(48,list.size)
        assertEquals("u11",list.first().text)
        assertEquals("a34",list.last().text)
        assertEquals(list.size,list.map { it.id }.distinct().size)
        assertTrue(list.zipWithNext().all { (a,b) -> a.id < b.id })
        assertTrue(list.chunked(2).all { it[0].role == AgentSessionMessageRole.USER && it[1].role == AgentSessionMessageRole.ASSISTANT })
        try {
            (list as MutableList<AgentSessionMessage>).clear()
            fail("Snapshot messages must be immutable")
        } catch (_: UnsupportedOperationException) { }
        assertEquals(48,s.snapshot().messages.size)
        repeat(6) { assertTrue(s.observeTurn("u".repeat(8000),"a".repeat(16000))) }
        assertTrue(s.snapshot().messages.sumOf { it.text.length } <= 64*1024)
        assertTrue(s.snapshot().messages.size % 2 == 0)
        assertFalse(s.snapshot().toString().contains("a".repeat(20)))
    }

    @Test fun invalidOrUnknownOrdinaryObservationCannotReplayOrStorePartialText() {
        val s=Scenario(AgentSessionActivityRole.ASSISTANT)
        val o=requireNotNull(s.main.observeOrdinaryStarted(s.active,s.notice,s.token))
        assertNull(s.main.observeOrdinaryStarted(s.active,s.notice,s.token))
        assertFalse(s.main.observeOrdinaryCompleted(s.active,s.notice,s.token,o,"u",""))
        assertFalse(s.main.observeOrdinaryCompleted(s.active,s.notice,s.token,o,"u","later"))
        assertFalse(s.observeTurn("x".repeat(8001),"reply"))
        assertFalse(s.observeTurn("user","x".repeat(16001)))
        assertFalse(s.observeTurn("bad"+Char(0xD800),"reply"))
        assertFalse(s.observeTurn("bad"+Char(0),"reply"))
        val cancelled=requireNotNull(s.main.observeOrdinaryStarted(s.active,s.notice,s.token))
        assertTrue(s.main.cancelOrdinaryObservation(s.active,s.notice,s.token,cancelled))
        assertFalse(s.main.observeOrdinaryCompleted(s.active,s.notice,s.token,cancelled,"u","late"))
        assertTrue(s.snapshot().messages.isEmpty())
        assertTrue(s.observeTurn("合法📷","实际答复"))
    }

    @Test fun publicBrowseRequiresCurrentPublicListClickKnownCategoryAndExactDetailEvidence() {
        val s=Scenario()
        assertTrue(s.main.setHomeSurfaceVisible(s.active,false))
        assertNull(s.main.beginPublicBrowse(s.active,s.notice,s.token,AgentPublicPostObservation(1,AgentPublicRegion.NANJING,null)))
        assertTrue(s.main.setHomeSurfaceVisible(s.active,true))
        assertNull(s.main.beginPublicBrowse(s.active,s.notice,s.token,AgentPublicPostObservation(0,AgentPublicRegion.NANJING,null)))
        assertNull(s.main.beginPublicBrowse(s.active,s.notice,s.token,AgentPublicPostObservation(1,null,null)))
        val ticket=s.startPublic(1)
        assertFalse(s.main.markPublicDetailVisible(s.active,s.notice,s.token,ticket,1))
        s.go(AgentSessionActivityRole.PUBLIC_DETAIL)
        assertFalse(s.main.markPublicDetailVisible(s.active,s.notice,s.token,AgentPublicBrowseTicket(),1))
        assertFalse(s.main.markPublicDetailVisible(s.active,s.notice,s.token,ticket,2))
        assertFalse(s.main.completePublicView(s.active,s.notice,s.token,ticket))
        s.go(AgentSessionActivityRole.HOME)
        assertNull(s.main.suggestionForHome(s.active,s.notice,s.token))
    }

    @Test fun dwellAndForegroundAreActualAndShortOrInterruptedViewsDoNotCount() {
        val s=Scenario()
        val first=s.startPublic(1)
        s.go(AgentSessionActivityRole.PUBLIC_DETAIL)
        assertTrue(s.main.markPublicDetailVisible(s.active,s.notice,s.token,first,1))
        s.now+=699
        assertFalse(s.main.completePublicView(s.active,s.notice,s.token,first))
        assertTrue(s.main.activityPaused(s.active));assertTrue(s.main.activityResumed(s.active))
        s.now+=30
        assertFalse(s.main.completePublicView(s.active,s.notice,s.token,first))
        s.go(AgentSessionActivityRole.HOME)
        assertTrue(s.visit(1))
        assertTrue(s.visit(2))
        assertNull(s.main.suggestionForHome(s.active,s.notice,s.token))
        assertTrue(s.visit(3))
        assertEquals(3,requireNotNull(s.main.suggestionForHome(s.active,s.notice,s.token)).distinctPostCount)
    }

    @Test fun publicSamePostAndRecompositionCannotInflateSuggestion() {
        val s=Scenario()
        val ticket=s.startPublic(1)
        s.go(AgentSessionActivityRole.PUBLIC_DETAIL)
        assertTrue(s.main.markPublicDetailVisible(s.active,s.notice,s.token,ticket,1))
        s.now+=400
        assertTrue(s.main.markPublicDetailVisible(s.active,s.notice,s.token,ticket,1))
        s.now+=300
        assertTrue(s.main.completePublicView(s.active,s.notice,s.token,ticket))
        assertFalse(s.main.completePublicView(s.active,s.notice,s.token,ticket))
        s.go(AgentSessionActivityRole.HOME)
        assertFalse(s.visit(1))
        assertFalse(s.visit(1))
        assertTrue(s.visit(2))
        assertNull(s.main.suggestionForHome(s.active,s.notice,s.token))
        assertTrue(s.visit(3))
        val suggestion=requireNotNull(s.main.suggestionForHome(s.active,s.notice,s.token))
        assertEquals(3,suggestion.distinctPostCount)
        assertEquals(AgentPublicRegion.NANJING,suggestion.region)
        assertEquals(AgentPublicStyle.NIGHT,suggestion.style)
        assertSame(suggestion,s.main.suggestionForHome(s.active,s.notice,s.token))
    }

    @Test fun crossRegionSameStyleCanSuggestButUnrelatedSamplesCannotInventInterest() {
        val s=Scenario()
        assertTrue(s.visit(1,AgentPublicRegion.SHANGHAI,AgentPublicStyle.NIGHT))
        assertTrue(s.visit(2,AgentPublicRegion.NANJING,AgentPublicStyle.PORTRAIT))
        assertTrue(s.visit(3,AgentPublicRegion.HANGZHOU,AgentPublicStyle.STREET))
        assertNull(s.main.suggestionForHome(s.active,s.notice,s.token))
        assertTrue(s.visit(4,AgentPublicRegion.CHENGDU,AgentPublicStyle.NIGHT))
        assertTrue(s.visit(5,AgentPublicRegion.BEIJING,AgentPublicStyle.NIGHT))
        val suggestion=requireNotNull(s.main.suggestionForHome(s.active,s.notice,s.token))
        assertNull(suggestion.region)
        assertEquals(AgentPublicStyle.NIGHT,suggestion.style)
        assertEquals(3,suggestion.distinctPostCount)
        assertFalse(suggestion.text.contains("南京"))
    }

    @Test fun oldPublicTicketWrongRouteExpiredOrCancelledCannotCreateAView() {
        val s=Scenario()
        val old=s.startPublic(1)
        assertTrue(s.main.cancelPublicBrowse(s.active,s.notice,s.token,old))
        val current=s.startPublic(2)
        assertFalse(s.main.cancelPublicBrowse(s.active,s.notice,s.token,old))
        s.go(AgentSessionActivityRole.OTHER)
        s.go(AgentSessionActivityRole.PUBLIC_DETAIL)
        assertFalse(s.main.markPublicDetailVisible(s.active,s.notice,s.token,current,2))
        s.go(AgentSessionActivityRole.HOME)
        val expired=s.startPublic(3)
        s.now+=20_000
        s.go(AgentSessionActivityRole.PUBLIC_DETAIL)
        assertFalse(s.main.markPublicDetailVisible(s.active,s.notice,s.token,expired,3))
        s.go(AgentSessionActivityRole.HOME)
        assertTrue(s.visit(4))
        assertNull(s.main.suggestionForHome(s.active,s.notice,s.token))
    }

    @Test fun suggestionIsHomeOnlyAndOpenRequiresActualMatchingAssistantMountOnce() {
        val s=Scenario()
        val card=s.three()
        val token=s.token
        val open=requireNotNull(s.main.claimSuggestionOpen(s.active,s.notice,token,card))
        assertSame(token,open.conversation)
        assertNull(s.main.claimSuggestionOpen(s.active,s.notice,token,card))
        assertNull(s.main.completeSuggestionOpen(s.active,s.notice,token,open))
        assertNull(s.main.suggestionForHome(s.active,s.notice,token))
        s.go(AgentSessionActivityRole.ASSISTANT)
        assertTrue(s.snapshot().messages.isEmpty()) // nothing appended on Home click
        assertNull(s.main.completeSuggestionOpen(s.active,s.notice,token,AgentSuggestionOpenTicket(token)))
        val message=requireNotNull(s.main.completeSuggestionOpen(s.active,s.notice,token,open))
        assertEquals(AgentSessionMessageOrigin.PUBLIC_BROWSE_SUGGESTION,message.origin)
        assertEquals(card.text,message.text)
        assertSame(token,s.main.conversationToken(s.active,s.notice))
        assertSame(message,s.snapshot().messages.single())
        assertNull(s.main.completeSuggestionOpen(s.active,s.notice,token,open))
        assertNull(s.main.suggestionForHome(s.active,s.notice,token))
        s.go(AgentSessionActivityRole.HOME)
        assertNull(s.main.suggestionForHome(s.active,s.notice,token))
    }

    @Test fun cancelledSuggestionLaunchKeepsUnreadOnlyWhileCurrentAndCannotPoisonNewOpen() {
        val s=Scenario()
        val card=s.three()
        val old=requireNotNull(s.main.claimSuggestionOpen(s.active,s.notice,s.token,card))
        assertTrue(s.main.cancelSuggestionOpen(s.active,s.notice,s.token,old))
        assertSame(card,s.main.suggestionForHome(s.active,s.notice,s.token))
        val next=requireNotNull(s.main.claimSuggestionOpen(s.active,s.notice,s.token,card))
        assertFalse(s.main.cancelSuggestionOpen(s.active,s.notice,s.token,old))
        s.go(AgentSessionActivityRole.ASSISTANT)
        assertNull(s.main.completeSuggestionOpen(s.active,s.notice,s.token,old))
        assertNotNull(s.main.completeSuggestionOpen(s.active,s.notice,s.token,next))
        assertEquals(1,s.snapshot().messages.size)
    }

    @Test fun actualAccountChangeClearsBrowseCardAndPendingHandoff() {
        val s=Scenario()
        val card=s.three()
        val oldToken=s.token
        val oldNotice=s.notice
        val open=requireNotNull(s.main.claimSuggestionOpen(s.active,s.notice,s.token,card))
        s.observeNewNotice()
        assertNull(s.main.suggestionForHome(s.active,s.notice,s.token))
        assertFalse(s.main.dismissSuggestion(s.active,oldNotice,oldToken,card))
        s.go(AgentSessionActivityRole.ASSISTANT)
        assertNull(s.main.completeSuggestionOpen(s.active,oldNotice,oldToken,open))
        assertNull(s.main.completeSuggestionOpen(s.active,s.notice,s.token,open))
        assertTrue(s.snapshot().messages.isEmpty())
    }

    @Test fun cooldownAndDismissRequireFreshEvidenceNotSameOldViews() {
        val s=Scenario()
        val card=s.three()
        assertTrue(s.main.dismissSuggestion(s.active,s.notice,s.token,card))
        assertNull(s.main.suggestionForHome(s.active,s.notice,s.token))
        s.now+=600_000
        assertNull(s.main.suggestionForHome(s.active,s.notice,s.token)) // same evidence
        assertTrue(s.visit(4))
        val second=requireNotNull(s.main.suggestionForHome(s.active,s.notice,s.token))
        assertNotSame(card,second)
        assertEquals(4,second.distinctPostCount)
        assertFalse(s.main.dismissSuggestion(s.active,s.notice,s.token,card))
        assertSame(second,s.main.suggestionForHome(s.active,s.notice,s.token))
    }

    @Test fun dismissalAlsoConsumesNewEvidenceObservedWhileOldCardWasPending() {
        val s=Scenario()
        val card=s.three()
        assertTrue(s.visit(4))
        assertSame(card,s.main.suggestionForHome(s.active,s.notice,s.token))
        assertTrue(s.main.dismissSuggestion(s.active,s.notice,s.token,card))
        s.now+=600_000
        assertNull(s.main.suggestionForHome(s.active,s.notice,s.token))
        assertTrue(s.visit(5))
        assertEquals(5,requireNotNull(s.main.suggestionForHome(s.active,s.notice,s.token)).distinctPostCount)
    }

    @Test fun actualMountedOpenConsumesAllPriorEvidenceButLaunchClaimAloneDoesNot() {
        val s=Scenario()
        val card=s.three()
        assertTrue(s.visit(4))
        val cancelled=requireNotNull(s.main.claimSuggestionOpen(s.active,s.notice,s.token,card))
        assertTrue(s.main.cancelSuggestionOpen(s.active,s.notice,s.token,cancelled))
        assertSame(card,s.main.suggestionForHome(s.active,s.notice,s.token))
        val open=requireNotNull(s.main.claimSuggestionOpen(s.active,s.notice,s.token,card))
        s.go(AgentSessionActivityRole.ASSISTANT)
        assertEquals(0,s.snapshot().messages.size)
        assertNotNull(s.main.completeSuggestionOpen(s.active,s.notice,s.token,open))
        assertEquals(1,s.snapshot().messages.size)
        s.go(AgentSessionActivityRole.HOME)
        s.now+=600_000
        assertNull(s.main.suggestionForHome(s.active,s.notice,s.token))
        assertTrue(s.visit(5))
        assertEquals(5,requireNotNull(s.main.suggestionForHome(s.active,s.notice,s.token)).distinctPostCount)
    }

    @Test fun optOutClearsPublicEvidenceAndCannotBeUndoReplayedOrReenabledFromStaleSurface() {
        val s=Scenario()
        val card=s.three()
        assertTrue(s.main.setProactiveEnabled(s.active,s.notice,s.token,false))
        assertNull(s.main.suggestionForHome(s.active,s.notice,s.token))
        assertNull(s.main.beginPublicBrowse(s.active,s.notice,s.token,AgentPublicPostObservation(9,AgentPublicRegion.NANJING,AgentPublicStyle.NIGHT)))
        assertNull(s.main.claimSuggestionOpen(s.active,s.notice,s.token,card))
        s.observeNewNotice()
        assertNull(s.main.beginPublicBrowse(s.active,s.notice,s.token,AgentPublicPostObservation(9,AgentPublicRegion.NANJING,AgentPublicStyle.NIGHT)))
        assertTrue(s.main.setProactiveEnabled(s.active,s.notice,s.token,true))
        s.now+=600_000
        assertTrue(s.visit(1));assertTrue(s.visit(2))
        assertNull(s.main.suggestionForHome(s.active,s.notice,s.token))
        assertTrue(s.visit(3))
        assertEquals(3,requireNotNull(s.main.suggestionForHome(s.active,s.notice,s.token)).distinctPostCount)
    }

    @Test fun sampleBudgetAndWindowBoundTheEvidenceAndClockDoesNotInventObservations() {
        val s=Scenario()
        repeat(24) { assertTrue(s.visit(it+1)) }
        assertFalse(s.visit(25))
        val card=requireNotNull(s.main.suggestionForHome(s.active,s.notice,s.token))
        assertEquals(24,card.distinctPostCount)
        s.clockFails=true
        assertNull(s.main.claimSuggestionOpen(s.active,s.notice,s.token,card))
        s.clockFails=false
        val saved=s.now
        s.now=1L
        assertNull(s.main.suggestionForHome(s.active,s.notice,s.token))
        s.now=saved+30*60_000
        assertNull(s.main.suggestionForHome(s.active,s.notice,s.token))
        assertTrue(s.visit(25))
        assertNull(s.main.suggestionForHome(s.active,s.notice,s.token))
    }

    @Test fun backgroundExpiresOpenAttemptButNeverAutoAppendsSuggestion() {
        val s=Scenario()
        val card=s.three()
        val open=requireNotNull(s.main.claimSuggestionOpen(s.active,s.notice,s.token,card))
        assertTrue(s.main.activityPaused(s.active)); assertTrue(s.main.activityStopped(s.active))
        assertNull(s.main.conversationToken(s.active,s.notice))
        assertTrue(s.main.activityStarted(s.active));assertTrue(s.main.activityResumed(s.active))
        assertTrue(s.main.setHomeSurfaceVisible(s.active,true))
        assertSame(card,s.main.suggestionForHome(s.active,s.notice,s.token))
        s.go(AgentSessionActivityRole.ASSISTANT)
        assertNull(s.main.completeSuggestionOpen(s.active,s.notice,s.token,open))
        assertTrue(s.snapshot().messages.isEmpty())
    }

    @Test fun activityCapacityAndForeignHandlesNeverPoisonCurrentPage() {
        val s=Scenario()
        val handles=(1..15).map { requireNotNull(s.main.registerActivity(AgentSessionActivityRole.OTHER)) }
        assertNull(s.main.registerActivity(AgentSessionActivityRole.OTHER))
        val fake=AgentSessionActivity(AgentSessionActivityRole.HOME)
        assertFalse(s.main.activityStarted(fake));assertFalse(s.main.activityDestroyed(fake))
        assertSame(s.token,s.main.conversationToken(s.active,s.notice))
        assertTrue(s.main.activityDestroyed(handles.first()))
        assertNotNull(s.main.registerActivity(AgentSessionActivityRole.OTHER))
        assertFalse(s.main.activityResumed(handles.first()))
    }

    @Test fun oneConcurrentClaimOfSameCardAndOneCompletedObservationWin() {
        val s=Scenario()
        val card=s.three()
        val tickets=ConcurrentLinkedQueue<AgentSuggestionOpenTicket>()
        race {
            s.main.claimSuggestionOpen(s.active,s.notice,s.token,card)?.let(tickets::add)
        }
        assertEquals(1,tickets.size)
        s.go(AgentSessionActivityRole.ASSISTANT)
        val winner=tickets.single()
        val messages=ConcurrentLinkedQueue<AgentSessionMessage>()
        race { s.main.completeSuggestionOpen(s.active,s.notice,s.token,winner)?.let(messages::add) }
        assertEquals(1,messages.size)
        assertEquals(1,s.snapshot().messages.size)
        val turns=ConcurrentLinkedQueue<AgentOrdinaryTurnObservation>()
        race { s.main.observeOrdinaryStarted(s.active,s.notice,s.token)?.let(turns::add) }
        assertEquals(1,turns.size)
        val receipts=ConcurrentLinkedQueue<Boolean>()
        race {
            receipts.add(s.main.observeOrdinaryCompleted(s.active,s.notice,s.token,turns.single(),"user","reply"))
        }
        assertEquals(1,receipts.count { it })
        assertEquals(3,s.snapshot().messages.size)
    }

    private fun race(block: () -> Unit) {
        val ready=CountDownLatch(2)
        val go=CountDownLatch(1)
        val done=CountDownLatch(2)
        val exceptions=ConcurrentLinkedQueue<Throwable>()
        repeat(2) {
            Thread {
                try {
                    ready.countDown()
                    check(go.await(5,TimeUnit.SECONDS))
                    block()
                } catch (t: Throwable) { exceptions.add(t) }
                finally { done.countDown() }
            }.start()
        }
        assertTrue(ready.await(5,TimeUnit.SECONDS))
        go.countDown()
        assertTrue(done.await(5,TimeUnit.SECONDS))
        assertTrue(exceptions.toString(),exceptions.isEmpty())
    }
}
