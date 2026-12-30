package com.example.mpfor200.agent.session

import com.example.mpfor200.agent.photography.AgentCameraLaunchTicket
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
            val pending = main.observeOrdinaryStarted(active,notice,token,user) ?: return false
            assertTrue(main.markOrdinaryAttemptStarted(active,notice,token,pending))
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
        val old=requireNotNull(s.main.observeOrdinaryStarted(s.active,s.notice,token,"old"))
        assertEquals(listOf("old"),s.snapshot().messages.map { it.text })
        assertTrue(s.main.activityPaused(s.active))
        assertTrue(s.main.activityResumed(s.active))
        val fresh=requireNotNull(s.main.observeOrdinaryStarted(s.active,s.notice,token,"new"))
        assertTrue(s.main.markOrdinaryAttemptStarted(s.active,s.notice,token,fresh))
        assertFalse(s.main.observeOrdinaryCompleted(s.active,s.notice,token,old,"old","late"))
        assertTrue(s.main.observeOrdinaryCompleted(s.active,s.notice,token,fresh,"new","actual"))
        assertFalse(s.main.observeOrdinaryCompleted(s.active,s.notice,token,fresh,"new","duplicate"))
        assertEquals(listOf("old","new","actual"),s.snapshot().messages.map { it.text })
        assertEquals(AgentTimelineStage.CANCELLED,s.snapshot().entries.first().stage)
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
        val old=requireNotNull(s.main.observeOrdinaryStarted(s.active,s.notice,s.token,"private"))
        // A wrapper for the same actual notice is not a new conversation.
        assertTrue(s.main.observeNotice(AgentSessionNotice(oldNotice.reference,oldNotice.sequence)))
        assertSame(oldToken,s.main.conversationToken(s.active,s.notice))
        s.observeNewNotice()
        assertNotSame(oldToken,s.token)
        assertTrue(s.snapshot().messages.isEmpty())
        assertFalse(s.main.observeNotice(oldNotice))
        assertSame(s.token,s.main.conversationToken(s.active,s.notice))
        assertFalse(s.main.observeOrdinaryCompleted(s.active,oldNotice,oldToken,old,"private","late"))
        val current=requireNotNull(s.main.observeOrdinaryStarted(s.active,s.notice,s.token,"fresh"))
        assertTrue(s.main.markOrdinaryAttemptStarted(s.active,s.notice,s.token,current))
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
        val old=requireNotNull(s.main.observeOrdinaryStarted(s.active,s.notice,s.token,"old"))
        assertTrue(s.main.markOrdinaryAttemptStarted(s.active,s.notice,s.token,old))
        val other=requireNotNull(s.main.registerActivity(AgentSessionActivityRole.OTHER))
        assertTrue(s.main.activityStarted(other)); assertTrue(s.main.activityResumed(other))
        assertNull(s.main.conversationToken(s.active,s.notice))
        assertNull(s.main.conversationToken(other,s.notice))
        assertFalse(s.main.observeOrdinaryCompleted(s.active,s.notice,s.token,old,"old","late"))
        assertTrue(s.main.activityPaused(other));assertTrue(s.main.activityStopped(other));assertTrue(s.main.activityDestroyed(other))
        assertSame(s.token,s.main.conversationToken(s.active,s.notice))
        assertFalse(s.main.observeOrdinaryCompleted(s.active,s.notice,s.token,old,"old","late"))
        assertTrue(s.observeTurn("fresh","completed"))
        assertEquals(AgentTimelineStage.UNKNOWN_POSSIBLE_SEND,s.snapshot().entries.first().stage)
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
        val o=requireNotNull(s.main.observeOrdinaryStarted(s.active,s.notice,s.token,"u"))
        assertTrue(s.main.markOrdinaryAttemptStarted(s.active,s.notice,s.token,o))
        assertNull(s.main.observeOrdinaryStarted(s.active,s.notice,s.token,"duplicate"))
        assertFalse(s.main.observeOrdinaryCompleted(s.active,s.notice,s.token,o,"u",""))
        assertFalse(s.main.observeOrdinaryCompleted(s.active,s.notice,s.token,o,"u","later"))
        assertFalse(s.observeTurn("x".repeat(8001),"reply"))
        assertFalse(s.observeTurn("user","x".repeat(16001)))
        assertFalse(s.observeTurn("bad"+Char(0xD800),"reply"))
        assertFalse(s.observeTurn("bad"+Char(0),"reply"))
        val cancelled=requireNotNull(s.main.observeOrdinaryStarted(s.active,s.notice,s.token,"cancelled"))
        assertTrue(s.main.cancelOrdinaryObservation(s.active,s.notice,s.token,cancelled))
        assertFalse(s.main.observeOrdinaryCompleted(s.active,s.notice,s.token,cancelled,"cancelled","late"))
        // Accepted valid user commands remain visible; no invalid/late reply or invalid
        // user text was retained and none of these entries is completed model history.
        assertEquals(listOf("u","user","cancelled"),s.snapshot().messages.map { it.text })
        assertEquals(listOf(AgentTimelineStage.FAILED,AgentTimelineStage.FAILED,AgentTimelineStage.CANCELLED),
            s.snapshot().entries.map { it.stage })
        assertTrue(MainAgentPresentation.ordinaryModelHistory(s.snapshot()).isEmpty())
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
        race { s.main.observeOrdinaryStarted(s.active,s.notice,s.token,"user")?.let(turns::add) }
        assertEquals(1,turns.size)
        assertTrue(s.main.markOrdinaryAttemptStarted(s.active,s.notice,s.token,turns.single()))
        val receipts=ConcurrentLinkedQueue<Boolean>()
        race {
            receipts.add(s.main.observeOrdinaryCompleted(s.active,s.notice,s.token,turns.single(),"user","reply"))
        }
        assertEquals(1,receipts.count { it })
        assertEquals(3,s.snapshot().messages.size)
    }

    @Test fun acceptedOrdinaryCommandIsVisibleImmediatelyWithoutBecomingModelHistory() {
        val s=Scenario(AgentSessionActivityRole.ASSISTANT)
        val turn=requireNotNull(s.main.observeOrdinaryStarted(s.active,s.notice,s.token,"真实用户问题"))
        val accepted=s.snapshot().entries.single()
        assertEquals(turn.entryId,accepted.id)
        assertEquals(AgentTimelineStage.ACCEPTED,accepted.stage)
        assertEquals(listOf("真实用户问题"),accepted.messages.map { it.text })
        assertTrue(MainAgentPresentation.ordinaryModelHistory(s.snapshot()).isEmpty())
        assertFalse(s.main.observeOrdinaryCompleted(s.active,s.notice,s.token,turn,"真实用户问题","不能提前完成"))
        assertTrue(s.main.markOrdinaryAttemptStarted(s.active,s.notice,s.token,turn))
        assertFalse(s.main.markOrdinaryAttemptStarted(s.active,s.notice,s.token,turn))
        assertFalse(s.main.observeOrdinaryCompleted(s.active,s.notice,s.token,turn,"另一请求","旧结果"))
        assertTrue(s.main.observeOrdinaryCompleted(s.active,s.notice,s.token,turn,"真实用户问题","实际回复"))
        val completed=s.snapshot().entries.single()
        assertEquals(accepted.id,completed.id)
        assertEquals(AgentTimelineStage.COMPLETED,completed.stage)
        assertEquals(AgentTimelineStage.ACCEPTED,accepted.stage) // old immutable snapshot not mutated
        assertEquals(listOf("真实用户问题","实际回复"),MainAgentPresentation.ordinaryModelHistory(s.snapshot()).map { it.text })
    }

    @Test fun actualOrdinaryFailureRemainsVisibleAndDoesNotBecomeAReplyOrReplay() {
        val s=Scenario(AgentSessionActivityRole.ASSISTANT)
        val turn=requireNotNull(s.main.observeOrdinaryStarted(s.active,s.notice,s.token,"原始普通问题"))
        assertTrue(s.main.markOrdinaryAttemptStarted(s.active,s.notice,s.token,turn))
        assertTrue(s.main.observeOrdinaryFailed(s.active,s.notice,s.token,turn))
        assertFalse(s.main.observeOrdinaryFailed(s.active,s.notice,s.token,turn))
        assertFalse(s.main.observeOrdinaryCompleted(s.active,s.notice,s.token,turn,"原始普通问题","迟到"))
        s.go(AgentSessionActivityRole.OTHER); s.go(AgentSessionActivityRole.ASSISTANT)
        val entry=s.snapshot().entries.single()
        assertEquals(turn.entryId,entry.id)
        assertEquals(AgentTimelineStage.FAILED,entry.stage)
        assertEquals("原始普通问题",entry.messages.single().text)
        assertTrue(MainAgentPresentation.ordinaryModelHistory(s.snapshot()).isEmpty())
    }

    @Test fun actualThemeCommandAndVerifiedReceiptRemainOneEntryAcrossNavigation() {
        val s=Scenario(AgentSessionActivityRole.ASSISTANT)
        val token=s.token
        val theme=requireNotNull(s.main.observeNoImageToolAccepted(s.active,s.notice,s.token,
            AgentTimelineKind.THEME,"切换浅色模式"))
        assertEquals("切换浅色模式",s.snapshot().entries.single().messages.single().text)
        assertEquals(AgentTimelineStage.ACCEPTED,s.snapshot().entries.single().stage)
        assertFalse(s.main.recordToolEvent(s.active,s.notice,s.token,theme,AgentTimelineEvent.THEME_LIGHT_APPLIED))
        assertTrue(s.main.recordToolEvent(s.active,s.notice,s.token,theme,AgentTimelineEvent.LOCAL_ACTION_STARTED))
        assertFalse(s.main.recordToolEvent(s.active,s.notice,s.token,theme,AgentTimelineEvent.Q_IMAGE_RESULT_REPORTED))
        assertTrue(s.main.recordToolEvent(s.active,s.notice,s.token,theme,AgentTimelineEvent.THEME_LIGHT_APPLIED))
        assertFalse(s.main.recordToolEvent(s.active,s.notice,s.token,theme,AgentTimelineEvent.THEME_DARK_APPLIED))
        s.go(AgentSessionActivityRole.OTHER); s.go(AgentSessionActivityRole.ASSISTANT)
        assertSame(token,s.token)
        val entry=s.snapshot().entries.single()
        assertEquals(theme.entryId,entry.id)
        assertEquals(AgentTimelineStage.VERIFIED,entry.stage)
        assertEquals(listOf(AgentTimelineEvent.ACCEPTED,AgentTimelineEvent.LOCAL_ACTION_STARTED,
            AgentTimelineEvent.THEME_LIGHT_APPLIED),entry.events)
        assertTrue(MainAgentPresentation.ordinaryModelHistory(s.snapshot()).isEmpty())
    }

    @Test fun protectedWorkCannotStoreRawCommandAndOnlyMatchingActualOutcomeSettles() {
        val s=Scenario(AgentSessionActivityRole.ASSISTANT)
        assertNull(s.main.observeNoImageToolAccepted(s.active,s.notice,s.token,AgentTimelineKind.CLOUD_REFINE,
            "private source URI and text"))
        assertNull(s.main.observeProtectedToolAccepted(s.active,s.notice,s.token,AgentTimelineKind.THEME))
        val text=requireNotNull(s.main.observeProtectedToolAccepted(s.active,s.notice,s.token,AgentTimelineKind.SELECTED_TEXT))
        assertTrue(s.main.recordToolEvent(s.active,s.notice,s.token,text,AgentTimelineEvent.Q_EXECUTION_STARTED))
        assertFalse(s.main.recordToolEvent(s.active,s.notice,s.token,text,AgentTimelineEvent.Q_IMAGE_RESULT_REPORTED))
        assertTrue(s.main.recordToolEvent(s.active,s.notice,s.token,text,AgentTimelineEvent.Q_TEXT_RETURNED))
        val image=requireNotNull(s.main.observeProtectedToolAccepted(s.active,s.notice,s.token,AgentTimelineKind.CLOUD_REFINE))
        assertTrue(s.main.recordToolEvent(s.active,s.notice,s.token,image,AgentTimelineEvent.Q_EXECUTION_STARTED))
        assertFalse(s.main.recordToolEvent(s.active,s.notice,s.token,image,AgentTimelineEvent.Q_TEXT_RETURNED))
        assertTrue(s.main.recordToolEvent(s.active,s.notice,s.token,image,AgentTimelineEvent.Q_UPLOAD_ACCEPTED_EDIT_UNKNOWN))
        val snapshot=s.snapshot()
        assertEquals(listOf(AgentTimelineStage.RESULT_REPORTED,AgentTimelineStage.UNKNOWN_POSSIBLE_SEND),
            snapshot.entries.map { it.stage })
        assertTrue(snapshot.messages.all { it.origin == AgentSessionMessageOrigin.TOOL_COMMAND })
        assertFalse(snapshot.messages.any { it.text.contains("private source") })
        assertTrue(MainAgentPresentation.ordinaryModelHistory(snapshot).isEmpty())
    }

    @Test fun preparedEntryStaysReadOnlyWhenANewRealTurnSupersedesIt() {
        val s=Scenario(AgentSessionActivityRole.ASSISTANT)
        val proposal=requireNotNull(s.main.observeNoImageToolAccepted(s.active,s.notice,s.token,
            AgentTimelineKind.CAMERA_RECIPE,"喜欢尼康风格，想拍照"))
        assertTrue(s.main.recordToolEvent(s.active,s.notice,s.token,proposal,AgentTimelineEvent.PREPARED))
        assertFalse(s.main.recordToolEvent(s.active,s.notice,s.token,proposal,AgentTimelineEvent.PREPARED))
        val next=requireNotNull(s.main.observeOrdinaryStarted(s.active,s.notice,s.token,"换个问题"))
        assertFalse(s.main.recordToolEvent(s.active,s.notice,s.token,proposal,AgentTimelineEvent.LOCAL_ACTION_STARTED))
        assertTrue(s.main.markOrdinaryAttemptStarted(s.active,s.notice,s.token,next))
        assertTrue(s.main.observeOrdinaryCompleted(s.active,s.notice,s.token,next,"换个问题","当前回复"))
        assertEquals(listOf(AgentTimelineStage.PREPARED,AgentTimelineStage.COMPLETED),s.snapshot().entries.map { it.stage })
        assertEquals(listOf("换个问题","当前回复"),MainAgentPresentation.ordinaryModelHistory(s.snapshot()).map { it.text })
    }

    @Test fun actualHandoffRecordsRequestNotTargetSuccess() {
        val s=Scenario(AgentSessionActivityRole.ASSISTANT)
        val route=requireNotNull(s.main.observeNoImageToolAccepted(s.active,s.notice,s.token,
            AgentTimelineKind.CAMERA_PRESET,"拍人像"))
        assertTrue(s.main.recordToolEvent(s.active,s.notice,s.token,route,AgentTimelineEvent.PREPARED))
        assertFalse(s.main.recordToolEvent(s.active,s.notice,s.token,route,AgentTimelineEvent.HANDOFF_REQUESTED))
        assertTrue(s.main.recordToolEvent(s.active,s.notice,s.token,route,AgentTimelineEvent.LOCAL_ACTION_STARTED))
        assertTrue(s.main.recordToolEvent(s.active,s.notice,s.token,route,AgentTimelineEvent.HANDOFF_REQUESTED))
        s.go(AgentSessionActivityRole.OTHER)
        assertFalse(s.main.recordToolEvent(s.active,s.notice,s.token,route,AgentTimelineEvent.THEME_LIGHT_APPLIED))
        s.go(AgentSessionActivityRole.ASSISTANT)
        val entry=s.snapshot().entries.single()
        assertEquals(route.entryId,entry.id)
        assertEquals(AgentTimelineStage.HANDOFF_REQUESTED,entry.stage)
        assertFalse(s.main.recordToolEvent(s.active,s.notice,s.token,route,AgentTimelineEvent.HANDOFF_REQUESTED))
    }

    @Test fun actualBackgroundInterruptionPreservesVisibleToolAndRejectsLateResult() {
        val s=Scenario(AgentSessionActivityRole.ASSISTANT)
        val cloud=requireNotNull(s.main.observeProtectedToolAccepted(s.active,s.notice,s.token,AgentTimelineKind.CLOUD_REFINE))
        assertNull(s.main.observeOrdinaryStarted(s.active,s.notice,s.token,"不能同时发送"))
        assertNull(s.main.observeNoImageToolAccepted(s.active,s.notice,s.token,AgentTimelineKind.THEME,"不能同时执行"))
        assertTrue(s.main.recordToolEvent(s.active,s.notice,s.token,cloud,AgentTimelineEvent.Q_EXECUTION_STARTED))
        s.go(AgentSessionActivityRole.OTHER); s.go(AgentSessionActivityRole.ASSISTANT)
        assertEquals(AgentTimelineStage.UNKNOWN_POSSIBLE_SEND,s.snapshot().entries.single().stage)
        val current=requireNotNull(s.main.observeNoImageToolAccepted(s.active,s.notice,s.token,AgentTimelineKind.THEME,"深色模式"))
        assertFalse(s.main.recordToolEvent(s.active,s.notice,s.token,cloud,AgentTimelineEvent.Q_IMAGE_RESULT_REPORTED))
        assertTrue(s.main.recordToolEvent(s.active,s.notice,s.token,current,AgentTimelineEvent.THEME_DARK_ALREADY_SET))
        assertEquals(listOf(AgentTimelineStage.UNKNOWN_POSSIBLE_SEND,AgentTimelineStage.ALREADY_SET),
            s.snapshot().entries.map { it.stage })
    }

    @Test fun privacyAndLocalEditorHaveOnlyTypedCurrentReceipts() {
        val s=Scenario(AgentSessionActivityRole.ASSISTANT)
        val privacy=requireNotNull(s.main.observeProtectedToolAccepted(s.active,s.notice,s.token,AgentTimelineKind.PRIVACY_NOTICE))
        assertFalse(s.main.recordToolEvent(s.active,s.notice,s.token,privacy,AgentTimelineEvent.Q_EXECUTION_STARTED))
        assertTrue(s.main.recordToolEvent(s.active,s.notice,s.token,privacy,AgentTimelineEvent.PRIVACY_NOT_SENT))
        val local=requireNotNull(s.main.observeProtectedToolAccepted(s.active,s.notice,s.token,AgentTimelineKind.LOCAL_EDITOR))
        assertTrue(s.main.recordToolEvent(s.active,s.notice,s.token,local,AgentTimelineEvent.LOCAL_ACTION_STARTED))
        assertTrue(s.main.recordToolEvent(s.active,s.notice,s.token,local,AgentTimelineEvent.HANDOFF_REQUESTED))
        assertEquals(listOf(AgentTimelineStage.NOT_SENT,AgentTimelineStage.HANDOFF_REQUESTED),s.snapshot().entries.map { it.stage })
        assertTrue(MainAgentPresentation.ordinaryModelHistory(s.snapshot()).isEmpty())
    }

    @Test fun realNoticeChangeClearsToolReceiptAndOldObservationCannotPoisonFresh() {
        val s=Scenario(AgentSessionActivityRole.ASSISTANT)
        val oldToken=s.token
        val oldNotice=s.notice
        val old=requireNotNull(s.main.observeProtectedToolAccepted(s.active,s.notice,s.token,AgentTimelineKind.CLOUD_REFINE))
        s.observeNewNotice()
        assertTrue(s.snapshot().entries.isEmpty())
        val fresh=requireNotNull(s.main.observeNoImageToolAccepted(s.active,s.notice,s.token,AgentTimelineKind.THEME,"浅色模式"))
        assertFalse(s.main.recordToolEvent(s.active,oldNotice,oldToken,old,AgentTimelineEvent.Q_NOT_SENT))
        assertFalse(s.main.recordToolEvent(s.active,s.notice,s.token,old,AgentTimelineEvent.Q_NOT_SENT))
        assertTrue(s.main.recordToolEvent(s.active,s.notice,s.token,fresh,AgentTimelineEvent.THEME_LIGHT_ALREADY_SET))
        assertEquals(fresh.entryId,s.snapshot().entries.single().id)
    }

    @Test fun timelineCapacityEvictsWholeToolEntriesAndSnapshotsStayImmutable() {
        val s=Scenario(AgentSessionActivityRole.ASSISTANT)
        repeat(60) {
            val tool=requireNotNull(s.main.observeNoImageToolAccepted(s.active,s.notice,s.token,
                AgentTimelineKind.THEME,"浅色模式 "+it))
            assertTrue(s.main.recordToolEvent(s.active,s.notice,s.token,tool,AgentTimelineEvent.THEME_LIGHT_ALREADY_SET))
        }
        val snapshot=s.snapshot()
        assertEquals(48,snapshot.entries.size)
        assertEquals("浅色模式 12",snapshot.entries.first().messages.single().text)
        assertTrue(snapshot.entries.all { it.events.size == 2 && it.stage == AgentTimelineStage.ALREADY_SET })
        assertEquals(snapshot.entries.size,snapshot.entries.map { it.id }.distinct().size)
        try {
            (snapshot.entries.first().events as MutableList<AgentTimelineEvent>).clear()
            fail("Events must be immutable")
        } catch (_: UnsupportedOperationException) { }
        try {
            (snapshot.entries as MutableList<AgentTimelineEntry>).clear()
            fail("Entries must be immutable")
        } catch (_: UnsupportedOperationException) { }
        assertTrue(MainAgentPresentation.ordinaryModelHistory(snapshot).isEmpty())
    }

    @Test fun ordinaryVisibleOnlyUsesExactAcceptedAttemptAndCannotEnterModelHistory() {
        val s = Scenario(AgentSessionActivityRole.ASSISTANT)
        assertTrue(s.observeTurn("普通问题","真实普通回复"))
        val t = requireNotNull(s.main.observeOrdinaryStarted(s.active,s.notice,s.token,"附近在哪里拍照"))
        assertFalse(s.main.observeOrdinaryVisibleOnly(s.active,s.notice,s.token,t,"附近在哪里拍照","请提供城市"))
        assertTrue(s.main.markOrdinaryAttemptStarted(s.active,s.notice,s.token,t))
        assertFalse(s.main.observeOrdinaryVisibleOnly(s.active,s.notice,s.token,t,"其他用户输入","请提供城市"))
        assertTrue(s.main.observeOrdinaryVisibleOnly(s.active,s.notice,s.token,t,"附近在哪里拍照","请提供城市"))
        assertFalse(s.main.observeOrdinaryCompleted(s.active,s.notice,s.token,t,"附近在哪里拍照","晚到的普通回复"))
        val snapshot = s.snapshot()
        assertEquals(AgentTimelineEvent.ORDINARY_VISIBLE_ONLY,snapshot.entries.last().events.last())
        assertEquals(AgentSessionMessageOrigin.VISIBLE_ONLY_REPLY,snapshot.entries.last().messages.last().origin)
        assertEquals(listOf("附近在哪里拍照","请提供城市"),snapshot.entries.last().messages.map { it.text })
        assertEquals(listOf("普通问题","真实普通回复"),MainAgentPresentation.ordinaryModelHistory(snapshot).map { it.text })
    }

    @Test fun ordinaryQueueKeepsStableUserRowsAndPromotesOnlyExactHeadAfterActualCompletion() {
        val s = Scenario(AgentSessionActivityRole.ASSISTANT)
        assertNull(s.main.enqueueOrdinary(s.active,s.notice,s.token,"尚无活跃请求"))
        val active = requireNotNull(s.main.observeOrdinaryStarted(s.active,s.notice,s.token,"第一个问题"))
        assertTrue(s.main.markOrdinaryAttemptStarted(s.active,s.notice,s.token,active))
        val waiting = (1..4).map { i -> requireNotNull(s.main.enqueueOrdinary(s.active,s.notice,s.token,"排队问题"+i)) }
        assertNull(s.main.enqueueOrdinary(s.active,s.notice,s.token,"第五个排队问题"))
        val before = s.snapshot()
        assertEquals(listOf(active.entryId)+waiting.map { it.entryId },before.entries.map { it.id })
        assertTrue(before.entries.drop(1).all { it.events == listOf(AgentTimelineEvent.ORDINARY_QUEUED) })
        assertNull(s.main.promoteQueuedOrdinary(s.active,s.notice,s.token,waiting[0],"排队问题1"))
        assertTrue(s.main.observeOrdinaryCompleted(s.active,s.notice,s.token,active,"第一个问题","第一个回答"))
        assertEquals("第一个回答",s.snapshot().entries.first().messages.last().text)
        assertNull(s.main.observeOrdinaryStarted(s.active,s.notice,s.token,"插队"))
        assertNull(s.main.observeNoImageToolAccepted(s.active,s.notice,s.token,AgentTimelineKind.THEME,"切换主题"))
        assertNull(s.main.promoteQueuedOrdinary(s.active,s.notice,s.token,waiting[1],"排队问题2"))
        assertNull(s.main.promoteQueuedOrdinary(s.active,s.notice,s.token,waiting[0],"篡改的问题"))
        val next = requireNotNull(s.main.promoteQueuedOrdinary(s.active,s.notice,s.token,waiting[0],"排队问题1"))
        assertEquals(waiting[0].entryId,next.entryId)
        assertNull(s.main.promoteQueuedOrdinary(s.active,s.notice,s.token,waiting[0],"排队问题1"))
        assertTrue(s.main.markOrdinaryAttemptStarted(s.active,s.notice,s.token,next))
        assertTrue(s.main.observeOrdinaryCompleted(s.active,s.notice,s.token,next,"排队问题1","第二个回答"))
        assertEquals(waiting[0].entryId,s.snapshot().entries[1].messages.first().id)
        assertEquals(listOf("第一个问题","第一个回答","排队问题1","第二个回答"),
            MainAgentPresentation.ordinaryModelHistory(s.snapshot()).map { it.text })
        assertNull(before.entries.first().messages.getOrNull(1)) // old snapshots never mutate
        assertTrue(s.main.cancelQueuedOrdinary(s.active,s.notice,s.token,waiting[1]))
        assertFalse(s.main.cancelQueuedOrdinary(s.active,s.notice,s.token,waiting[1]))
        assertEquals(2,s.main.cancelWaitingOrdinary(s.active,s.notice,s.token))
        assertEquals(0,s.main.cancelWaitingOrdinary(s.active,s.notice,s.token))
        assertEquals(listOf(AgentTimelineStage.COMPLETED,AgentTimelineStage.COMPLETED,
            AgentTimelineStage.NOT_SENT,AgentTimelineStage.NOT_SENT,AgentTimelineStage.NOT_SENT),
            s.snapshot().entries.map { it.stage })
    }

    @Test fun repeatedCancelledWaitingRowsCannotEvictTheEarlierActiveOrCurrentFour() {
        val s = Scenario(AgentSessionActivityRole.ASSISTANT)
        repeat(8) { assertTrue(s.observeTurn("旧问题"+it,"旧回答"+it)) }
        val user = "甲".repeat(8000)
        val active = requireNotNull(s.main.observeOrdinaryStarted(s.active,s.notice,s.token,user))
        assertTrue(s.main.markOrdinaryAttemptStarted(s.active,s.notice,s.token,active))
        repeat(20) {
            val disposable = requireNotNull(s.main.enqueueOrdinary(s.active,s.notice,s.token,"乙".repeat(8000)))
            assertTrue(s.main.cancelQueuedOrdinary(s.active,s.notice,s.token,disposable))
        }
        val waiting = (1..4).map {
            requireNotNull(s.main.enqueueOrdinary(s.active,s.notice,s.token,"丙".repeat(8000)))
        }
        assertTrue(s.main.observeOrdinaryCompleted(s.active,s.notice,s.token,active,user,"答".repeat(16000)))
        val rows = s.snapshot().entries
        assertEquals(16000,rows.single { it.id == active.entryId }.messages.last().text.length)
        assertTrue(waiting.all { q -> rows.any { it.id == q.entryId && it.events.single() == AgentTimelineEvent.ORDINARY_QUEUED } })
        assertTrue(rows.sumOf { e -> e.messages.sumOf { it.text.length } } <= 64*1024)
        assertTrue(rows.sumOf { it.messages.size } <= 48)
    }

    @Test fun failedInvalidRichOrCancelledActiveNeverDispatchesWaitingRows() {
        repeat(4) { mode ->
            val s = Scenario(AgentSessionActivityRole.ASSISTANT)
            val a = requireNotNull(s.main.observeOrdinaryStarted(s.active,s.notice,s.token,"当前问题"))
            assertTrue(s.main.markOrdinaryAttemptStarted(s.active,s.notice,s.token,a))
            val q = requireNotNull(s.main.enqueueOrdinary(s.active,s.notice,s.token,"等待问题"))
            when (mode) {
                0 -> assertTrue(s.main.observeOrdinaryFailed(s.active,s.notice,s.token,a))
                1 -> assertFalse(s.main.observeOrdinaryCompleted(s.active,s.notice,s.token,a,"当前问题",""))
                2 -> assertTrue(s.main.observeOrdinaryVisibleOnly(s.active,s.notice,s.token,a,"当前问题","请明确城市"))
                else -> assertTrue(s.main.cancelOrdinaryObservation(s.active,s.notice,s.token,a))
            }
            assertNull(s.main.promoteQueuedOrdinary(s.active,s.notice,s.token,q,"等待问题"))
            val rows = s.snapshot().entries
            assertEquals(listOf(AgentTimelineEvent.ORDINARY_QUEUED,AgentTimelineEvent.ORDINARY_QUEUE_NOT_SENT),
                rows.last().events)
            assertFalse(s.main.observeOrdinaryCompleted(s.active,s.notice,s.token,a,"当前问题","迟到"))
            assertTrue(MainAgentPresentation.ordinaryModelHistory(s.snapshot()).isEmpty())
        }
    }

    @Test fun losingForegroundEvenBetweenPlainCompletionAndPromotionStopsWaiting() {
        val s = Scenario(AgentSessionActivityRole.ASSISTANT)
        val a = requireNotNull(s.main.observeOrdinaryStarted(s.active,s.notice,s.token,"旧问题"))
        assertTrue(s.main.markOrdinaryAttemptStarted(s.active,s.notice,s.token,a))
        val q = requireNotNull(s.main.enqueueOrdinary(s.active,s.notice,s.token,"待发问题"))
        assertTrue(s.main.observeOrdinaryCompleted(s.active,s.notice,s.token,a,"旧问题","真实回复"))
        val old = s.active
        s.go(AgentSessionActivityRole.CAMERA)
        s.go(AgentSessionActivityRole.ASSISTANT)
        assertNull(s.main.promoteQueuedOrdinary(s.active,s.notice,s.token,q,"待发问题"))
        assertFalse(s.main.cancelQueuedOrdinary(old,s.notice,s.token,q))
        assertEquals(AgentTimelineStage.NOT_SENT,s.snapshot().entries.last().stage)
        assertEquals(listOf("旧问题","真实回复"),MainAgentPresentation.ordinaryModelHistory(s.snapshot()).map { it.text })
        val next = requireNotNull(s.main.observeOrdinaryStarted(s.active,s.notice,s.token,"新的请求"))
        val waiting = requireNotNull(s.main.enqueueOrdinary(s.active,s.notice,s.token,"新的待发"))
        val oldToken = s.token
        s.observeNewNotice()
        assertNull(s.main.promoteQueuedOrdinary(s.active,s.notice,oldToken,waiting,"新的待发"))
        assertNull(s.main.promoteQueuedOrdinary(s.active,s.notice,s.token,waiting,"新的待发"))
        assertFalse(s.main.markOrdinaryAttemptStarted(s.active,s.notice,s.token,next))
        assertTrue(s.snapshot().entries.isEmpty())
    }

    @Test fun queueForeignCancelAndExplicitStopNeverConsumeAnotherWaitingRow() {
        val s = Scenario(AgentSessionActivityRole.ASSISTANT)
        val a = requireNotNull(s.main.observeOrdinaryStarted(s.active,s.notice,s.token,"当前"))
        val first = requireNotNull(s.main.enqueueOrdinary(s.active,s.notice,s.token,"第一个"))
        val second = requireNotNull(s.main.enqueueOrdinary(s.active,s.notice,s.token,"第二个"))
        assertFalse(s.main.cancelQueuedOrdinary(s.active,s.notice,s.token,AgentQueuedOrdinaryObservation(first.entryId)))
        assertTrue(s.main.cancelQueuedOrdinary(s.active,s.notice,s.token,first))
        assertTrue(s.main.markOrdinaryAttemptStarted(s.active,s.notice,s.token,a))
        assertTrue(s.main.observeOrdinaryCompleted(s.active,s.notice,s.token,a,"当前","真实答复"))
        assertNull(s.main.promoteQueuedOrdinary(s.active,s.notice,s.token,first,"第一个"))
        assertEquals(second.entryId,requireNotNull(s.main.promoteQueuedOrdinary(s.active,s.notice,s.token,second,"第二个")).entryId)
    }

    @Test fun acknowledgementIsExactVisibleUserReadMarkNotAnyModelTurnOrConsent() {
        listOf("收到","很好！","嗯","谢谢。","谢谢你","明白了!").forEach { text ->
            val s = Scenario(AgentSessionActivityRole.ASSISTANT)
            assertFalse(s.main.acknowledgeOrdinary(s.active,s.notice,s.token,text))
            assertTrue(s.observeTurn("摄影建议","白天可以拍摄建筑。"))
            assertTrue(s.main.acknowledgeOrdinary(s.active,s.notice,s.token,text))
            val snapshot = s.snapshot()
            val ack = snapshot.entries.last()
            assertEquals(AgentTimelineKind.ACKNOWLEDGEMENT,ack.kind)
            assertEquals(listOf(AgentTimelineEvent.ORDINARY_ACKNOWLEDGED),ack.events)
            assertEquals(AgentSessionMessageOrigin.ACKNOWLEDGEMENT,ack.messages.single().origin)
            assertEquals(text,ack.messages.single().text)
            assertEquals(listOf("摄影建议","白天可以拍摄建筑。"),MainAgentPresentation.ordinaryModelHistory(snapshot).map { it.text })
            assertFalse(s.main.acknowledgeOrdinary(s.active,s.notice,s.token,text))
        }
        listOf("好","好的","嗯？","收到吗","谢谢，帮我打开相机","‘收到’","不要，谢谢","收到!!").forEach { text ->
            val s = Scenario(AgentSessionActivityRole.ASSISTANT)
            assertTrue(s.observeTurn("摄影建议","白天可以拍摄建筑。"))
            assertFalse(s.main.acknowledgeOrdinary(s.active,s.notice,s.token,text))
        }
    }

    @Test fun acknowledgementRejectsQuestionsPendingQueueToolsAndVisibleOnlyReply() {
        listOf("需要我继续吗？","请确认本次方案。","要不要拍照","请发一张照片。",
            "Tell me your city","Would you like this","Please upload an image.").forEach { reply ->
            val s = Scenario(AgentSessionActivityRole.ASSISTANT)
            assertTrue(s.observeTurn("问题",reply))
            assertFalse(s.main.acknowledgeOrdinary(s.active,s.notice,s.token,"嗯"))
        }
        val queued = Scenario(AgentSessionActivityRole.ASSISTANT)
        val a = requireNotNull(queued.main.observeOrdinaryStarted(queued.active,queued.notice,queued.token,"当前"))
        assertTrue(queued.main.markOrdinaryAttemptStarted(queued.active,queued.notice,queued.token,a))
        assertNotNull(queued.main.enqueueOrdinary(queued.active,queued.notice,queued.token,"等待"))
        assertTrue(queued.main.observeOrdinaryCompleted(queued.active,queued.notice,queued.token,a,"当前","真实回复"))
        assertFalse(queued.main.acknowledgeOrdinary(queued.active,queued.notice,queued.token,"收到"))
        val tool = Scenario(AgentSessionActivityRole.ASSISTANT)
        assertTrue(tool.observeTurn("普通","真实回复"))
        assertNotNull(tool.main.observeNoImageToolAccepted(tool.active,tool.notice,tool.token,AgentTimelineKind.THEME,"深色模式"))
        assertFalse(tool.main.acknowledgeOrdinary(tool.active,tool.notice,tool.token,"很好"))
        val rich = Scenario(AgentSessionActivityRole.ASSISTANT)
        val r = requireNotNull(rich.main.observeOrdinaryStarted(rich.active,rich.notice,rich.token,"问题"))
        assertTrue(rich.main.markOrdinaryAttemptStarted(rich.active,rich.notice,rich.token,r))
        assertTrue(rich.main.observeOrdinaryVisibleOnly(rich.active,rich.notice,rich.token,r,"问题","本机说明"))
        assertFalse(rich.main.acknowledgeOrdinary(rich.active,rich.notice,rich.token,"收到"))
    }

    @Test fun localPreparationIsExactOneShotAndStepOnlyUntilActualStart() {
        val s = Scenario(AgentSessionActivityRole.ASSISTANT)
        val tool = requireNotNull(s.main.observeNoImageToolAccepted(s.active,s.notice,s.token,
            AgentTimelineKind.THEME,"浅色模式"))
        assertNull(s.main.activeLocalToolEntry(s.active,s.notice,s.token,tool))
        val foreign = AgentToolObservation(tool.entryId)
        assertFalse(s.main.beginLocalActionPreparation(s.active,s.notice,s.token,foreign))
        assertTrue(s.main.beginLocalActionPreparation(s.active,s.notice,s.token,tool))
        assertFalse(s.main.beginLocalActionPreparation(s.active,s.notice,s.token,tool))
        assertNull(s.main.activeLocalToolEntry(s.active,s.notice,s.token,foreign))
        val prepared = requireNotNull(s.main.activeLocalToolEntry(s.active,s.notice,s.token,tool))
        assertEquals(tool.entryId,prepared.id)
        assertEquals(AgentTimelineStage.PREPARED,prepared.stage)
        assertTrue(prepared.messages.isEmpty())
        assertEquals(listOf(AgentTimelineEvent.ACCEPTED,AgentTimelineEvent.PREPARED),prepared.events)
        assertFalse(s.main.recordToolEvent(s.active,s.notice,s.token,tool,AgentTimelineEvent.THEME_LIGHT_APPLIED))
        assertTrue(s.main.recordToolEvent(s.active,s.notice,s.token,tool,AgentTimelineEvent.LOCAL_ACTION_STARTED))
        assertEquals(AgentTimelineStage.ATTEMPT_STARTED,
            s.main.activeLocalToolEntry(s.active,s.notice,s.token,tool)!!.stage)
        assertTrue(s.main.recordToolEvent(s.active,s.notice,s.token,tool,AgentTimelineEvent.THEME_LIGHT_APPLIED))
        assertNull(s.main.activeLocalToolEntry(s.active,s.notice,s.token,tool))
        assertFalse(s.main.beginLocalActionPreparation(s.active,s.notice,s.token,tool))
        assertEquals("浅色模式",s.snapshot().entries.single().messages.single().text)
        assertTrue(MainAgentPresentation.ordinaryModelHistory(s.snapshot()).isEmpty())
    }

    @Test fun onlyClaimedPreparationCancelsOnSupersessionOrForegroundLoss() {
        val s = Scenario(AgentSessionActivityRole.ASSISTANT)
        val mere = requireNotNull(s.main.observeNoImageToolAccepted(s.active,s.notice,s.token,
            AgentTimelineKind.CAMERA_RECIPE,"相机提案"))
        assertTrue(s.main.recordToolEvent(s.active,s.notice,s.token,mere,AgentTimelineEvent.PREPARED))
        assertNull(s.main.activeLocalToolEntry(s.active,s.notice,s.token,mere))
        val claimed = requireNotNull(s.main.observeNoImageToolAccepted(s.active,s.notice,s.token,
            AgentTimelineKind.APP_NAVIGATION,"打开设置"))
        assertTrue(s.main.beginLocalActionPreparation(s.active,s.notice,s.token,claimed))
        val next = requireNotNull(s.main.observeNoImageToolAccepted(s.active,s.notice,s.token,
            AgentTimelineKind.THEME,"深色模式"))
        assertNull(s.main.activeLocalToolEntry(s.active,s.notice,s.token,claimed))
        assertEquals(AgentTimelineStage.PREPARED,s.snapshot().entries[0].stage)
        assertEquals(AgentTimelineEvent.CANCELLED_BEFORE_ATTEMPT,s.snapshot().entries[1].events.last())
        assertTrue(s.main.beginLocalActionPreparation(s.active,s.notice,s.token,next))
        val old = s.active
        s.go(AgentSessionActivityRole.OTHER)
        assertFalse(s.main.recordToolEvent(old,s.notice,s.token,next,AgentTimelineEvent.LOCAL_ACTION_STARTED))
        s.go(AgentSessionActivityRole.ASSISTANT)
        assertNull(s.main.activeLocalToolEntry(s.active,s.notice,s.token,next))
        assertEquals(AgentTimelineEvent.CANCELLED_BEFORE_ATTEMPT,s.snapshot().entries.last().events.last())
        val q = requireNotNull(s.main.observeProtectedToolAccepted(s.active,s.notice,s.token,AgentTimelineKind.CLOUD_REFINE))
        assertFalse(s.main.beginLocalActionPreparation(s.active,s.notice,s.token,q))
        assertNull(s.main.activeLocalToolEntry(s.active,s.notice,s.token,q))
    }

    private fun cameraHandoff(s: Scenario): AgentCameraLaunchTicket {
        val tool = requireNotNull(s.main.observeNoImageToolAccepted(s.active,s.notice,s.token,
            AgentTimelineKind.CAMERA_RECIPE,"索尼黑卡风格拍照"))
        assertTrue(s.main.recordToolEvent(s.active,s.notice,s.token,tool,AgentTimelineEvent.PREPARED))
        assertTrue(s.main.beginLocalActionPreparation(s.active,s.notice,s.token,tool))
        assertTrue(s.main.recordToolEvent(s.active,s.notice,s.token,tool,AgentTimelineEvent.LOCAL_ACTION_STARTED))
        val ticket = AgentCameraLaunchTicket()
        assertTrue(s.main.recordCameraHandoffRequested(s.active,s.notice,s.token,tool,ticket))
        assertFalse(s.main.recordCameraHandoffRequested(s.active,s.notice,s.token,tool,ticket))
        return ticket
    }

    private fun claimCamera(s: Scenario): AgentCameraTargetObservation {
        val ticket = cameraHandoff(s)
        s.go(AgentSessionActivityRole.CAMERA)
        assertNull(s.main.claimCameraTarget(s.active,s.notice,s.token,AgentCameraLaunchTicket(),Any(),Any()))
        val result = requireNotNull(s.main.claimCameraTarget(s.active,s.notice,s.token,ticket,Any(),Any()))
        assertNull(s.main.claimCameraTarget(s.active,s.notice,s.token,ticket,Any(),Any()))
        return result
    }

    private val bindingStages = listOf(AgentTimelineEvent.CAMERA_BIND_ATTEMPT_STARTED,
        AgentTimelineEvent.CAMERA_LOOK_CONFIGURE_STARTED,AgentTimelineEvent.CAMERA_CAPABILITIES_OBSERVED)
    private val applyStages = listOf(AgentTimelineEvent.CAMERA_CONTROL_RESET_STARTED,
        AgentTimelineEvent.CAMERA_ZOOM_APPLY_STARTED,AgentTimelineEvent.CAMERA_EV_APPLY_STARTED,
        AgentTimelineEvent.CAMERA_READBACK_WAITING)

    private fun setupCamera(s: Scenario,target: AgentCameraTargetObservation): Pair<Any,Any> {
        val binding = Any()
        val apply = Any()
        bindingStages.forEach {
            assertTrue(s.main.recordCameraSetupStage(s.active,s.notice,s.token,target,binding,null,it))
        }
        applyStages.forEach {
            assertTrue(s.main.recordCameraSetupStage(s.active,s.notice,s.token,target,binding,apply,it))
        }
        return binding to apply
    }

    @Test fun cameraHandoffRequiresExactOneShotTicketAndActualMountReadback() {
        val s = Scenario(AgentSessionActivityRole.ASSISTANT)
        val target = claimCamera(s)
        assertNull(s.main.acceptCameraCapture(s.active,s.notice,s.token,target,Any()))
        assertFalse(s.main.recordCameraTargetEvent(s.active,s.notice,s.token,target,AgentTimelineEvent.CAMERA_SETTINGS_VERIFIED))
        assertTrue(s.main.observeCameraMounted(s.active,s.notice,s.token,target))
        assertFalse(s.main.observeCameraMounted(s.active,s.notice,s.token,target))
        // A mounted route alone is still not actual parameter application.
        assertFalse(s.main.recordCameraTargetEvent(s.active,s.notice,s.token,target,AgentTimelineEvent.CAMERA_SETTINGS_PARTIAL))
        val (binding,apply) = setupCamera(s,target)
        assertTrue(s.main.recordCameraTargetEvent(s.active,s.notice,s.token,target,AgentTimelineEvent.CAMERA_SETTINGS_PARTIAL,binding,apply))
        assertNull(s.main.acceptCameraCapture(s.active,s.notice,s.token,target,Any()))
        assertTrue(s.main.recordCameraTargetEvent(s.active,s.notice,s.token,target,AgentTimelineEvent.CAMERA_SETTINGS_VERIFIED,binding,apply))
        assertFalse(s.main.recordCameraTargetEvent(s.active,s.notice,s.token,target,AgentTimelineEvent.CAMERA_SETTINGS_VERIFIED,binding,apply))
        s.go(AgentSessionActivityRole.ASSISTANT)
        assertEquals(listOf(AgentTimelineEvent.ACCEPTED,AgentTimelineEvent.PREPARED,
            AgentTimelineEvent.LOCAL_ACTION_STARTED,AgentTimelineEvent.HANDOFF_REQUESTED,
            AgentTimelineEvent.CAMERA_TARGET_MOUNTED) + bindingStages + applyStages +
            listOf(AgentTimelineEvent.CAMERA_SETTINGS_PARTIAL,
                AgentTimelineEvent.CAMERA_SETTINGS_VERIFIED),s.snapshot().entries.single().events)
        assertTrue(MainAgentPresentation.ordinaryModelHistory(s.snapshot()).isEmpty())
    }

    @Test fun cameraSetupRejectsSkippedDuplicateAndForeignTicketsAndWaitsForAdjustment() {
        val s = Scenario(AgentSessionActivityRole.ASSISTANT)
        val target = claimCamera(s)
        val binding = Any()
        val apply = Any()
        fun step(event: AgentTimelineEvent,b: Any = binding,a: Any? = null) =
            s.main.recordCameraSetupStage(s.active,s.notice,s.token,target,b,a,event)
        assertNull(s.main.cameraRecipeEntry(s.active,s.notice,s.token,target))
        assertFalse(step(AgentTimelineEvent.CAMERA_BIND_ATTEMPT_STARTED))
        assertTrue(s.main.observeCameraMounted(s.active,s.notice,s.token,target))
        assertFalse(step(AgentTimelineEvent.CAMERA_LOOK_CONFIGURE_STARTED))
        assertTrue(step(AgentTimelineEvent.CAMERA_BIND_ATTEMPT_STARTED))
        assertFalse(step(AgentTimelineEvent.CAMERA_BIND_ATTEMPT_STARTED))
        val active = requireNotNull(s.main.cameraRecipeEntry(s.active,s.notice,s.token,target))
        assertEquals(target.entryId,active.id)
        assertTrue(active.messages.isEmpty())
        assertEquals(AgentTimelineStage.ATTEMPT_STARTED,active.stage)
        assertFalse(step(AgentTimelineEvent.CAMERA_LOOK_CONFIGURE_STARTED,Any()))
        assertTrue(step(AgentTimelineEvent.CAMERA_LOOK_CONFIGURE_STARTED))
        assertTrue(step(AgentTimelineEvent.CAMERA_CAPABILITIES_OBSERVED))
        assertNull(s.main.cameraRecipeEntry(s.active,s.notice,s.token,target))
        assertTrue(step(AgentTimelineEvent.CAMERA_ADJUSTMENT_REQUIRED))
        assertFalse(step(AgentTimelineEvent.CAMERA_ADJUSTMENT_REQUIRED))
        assertNull(s.main.cameraRecipeEntry(s.active,s.notice,s.token,target))
        assertNull(s.main.acceptCameraCapture(s.active,s.notice,s.token,target,Any()))
        assertFalse(step(AgentTimelineEvent.CAMERA_CONTROL_RESET_STARTED,a=binding))
        assertFalse(step(AgentTimelineEvent.CAMERA_CONTROL_RESET_STARTED))
        assertTrue(step(AgentTimelineEvent.CAMERA_CONTROL_RESET_STARTED,a=apply))
        assertFalse(step(AgentTimelineEvent.CAMERA_EV_APPLY_STARTED,a=apply))
        assertFalse(step(AgentTimelineEvent.CAMERA_ZOOM_APPLY_STARTED,a=Any()))
        assertTrue(step(AgentTimelineEvent.CAMERA_ZOOM_APPLY_STARTED,a=apply))
        assertTrue(step(AgentTimelineEvent.CAMERA_EV_APPLY_STARTED,a=apply))
        assertFalse(s.main.recordCameraTargetEvent(s.active,s.notice,s.token,target,
            AgentTimelineEvent.CAMERA_SETTINGS_VERIFIED,binding,apply))
        assertTrue(step(AgentTimelineEvent.CAMERA_READBACK_WAITING,a=apply))
        assertFalse(s.main.recordCameraTargetEvent(s.active,s.notice,s.token,target,
            AgentTimelineEvent.CAMERA_SETTINGS_VERIFIED,binding,Any()))
        assertFalse(s.main.recordCameraTargetEvent(s.active,s.notice,s.token,target,
            AgentTimelineEvent.CAMERA_SETTINGS_UNAVAILABLE,Any(),apply))
        assertTrue(s.main.recordCameraTargetEvent(s.active,s.notice,s.token,target,
            AgentTimelineEvent.CAMERA_SETTINGS_VERIFIED,binding,apply))
        assertNull(s.main.cameraRecipeEntry(s.active,s.notice,s.token,target))
        assertFalse(step(AgentTimelineEvent.CAMERA_CONTROL_RESET_STARTED,a=apply))
        assertNotNull(s.main.acceptCameraCapture(s.active,s.notice,s.token,target,Any()))
    }

    @Test fun cameraSetupInterruptionNeverCreatesSettingsSuccessOrReplays() {
        val s = Scenario(AgentSessionActivityRole.ASSISTANT)
        val target = claimCamera(s)
        assertTrue(s.main.observeCameraMounted(s.active,s.notice,s.token,target))
        val binding = Any()
        assertTrue(s.main.recordCameraSetupStage(s.active,s.notice,s.token,target,binding,null,
            AgentTimelineEvent.CAMERA_BIND_ATTEMPT_STARTED))
        val departed = s.active
        s.go(AgentSessionActivityRole.ASSISTANT)
        assertNull(s.main.cameraRecipeEntry(departed,s.notice,s.token,target))
        assertFalse(s.main.recordCameraSetupStage(departed,s.notice,s.token,target,binding,null,
            AgentTimelineEvent.CAMERA_LOOK_CONFIGURE_STARTED))
        assertEquals(AgentTimelineEvent.LOCAL_OUTCOME_UNKNOWN,s.snapshot().entries.single().events.last())
        assertTrue(s.snapshot().entries.single().events.none { it == AgentTimelineEvent.CAMERA_SETTINGS_VERIFIED })
        // A newly mounted route that never began setup is not a verified success.
        val fresh = claimCamera(s)
        assertTrue(s.main.observeCameraMounted(s.active,s.notice,s.token,fresh))
        assertFalse(s.main.recordCameraSetupStage(s.active,s.notice,s.token,target,binding,null,
            AgentTimelineEvent.CAMERA_LOOK_CONFIGURE_STARTED))
        assertTrue(s.main.recordCameraTargetEvent(s.active,s.notice,s.token,fresh,
            AgentTimelineEvent.CAMERA_SETTINGS_UNAVAILABLE))
        assertNull(s.main.cameraRecipeEntry(s.active,s.notice,s.token,fresh))
        s.go(AgentSessionActivityRole.ASSISTANT)
        assertEquals(AgentTimelineEvent.CAMERA_SETTINGS_UNAVAILABLE,s.snapshot().entries.last().events.last())
    }

    @Test fun cameraReadbackFluctuationsPreserveSetupAndBoundTheHonestTerminal() {
        val s = Scenario(AgentSessionActivityRole.ASSISTANT)
        val target = claimCamera(s)
        assertTrue(s.main.observeCameraMounted(s.active,s.notice,s.token,target))
        val (binding,apply) = setupCamera(s,target)
        repeat(32) { index ->
            val event = if (index % 2 == 0) AgentTimelineEvent.CAMERA_SETTINGS_VERIFIED
                else AgentTimelineEvent.CAMERA_SETTINGS_PARTIAL
            assertTrue(s.main.recordCameraTargetEvent(s.active,s.notice,s.token,target,event,binding,apply))
        }
        assertNull(s.main.cameraRecipeEntry(s.active,s.notice,s.token,target))
        assertNull(s.main.acceptCameraCapture(s.active,s.notice,s.token,target,Any()))
        s.go(AgentSessionActivityRole.ASSISTANT)
        val events = s.snapshot().entries.single().events
        assertTrue(events.size <= 18)
        assertEquals(bindingStages + applyStages,events.drop(5).take(bindingStages.size + applyStages.size))
        assertEquals(AgentTimelineEvent.LOCAL_OUTCOME_UNKNOWN,events.last())
    }

    @Test fun manyManualCapturesCannotEvictTheActiveRecipeOrRetainStaleVerifiedSettings() {
        val s = Scenario(AgentSessionActivityRole.ASSISTANT)
        val target = claimCamera(s)
        assertTrue(s.main.observeCameraMounted(s.active,s.notice,s.token,target))
        val (binding,apply) = setupCamera(s,target)
        assertTrue(s.main.recordCameraTargetEvent(s.active,s.notice,s.token,target,
            AgentTimelineEvent.CAMERA_SETTINGS_VERIFIED,binding,apply))
        repeat(51) {
            val op = requireNotNull(s.main.acceptCameraCapture(s.active,s.notice,s.token,target,Any()))
            listOf(AgentTimelineEvent.CAMERA_CAPTURE_ATTEMPT_STARTED,
                AgentTimelineEvent.CAMERA_CAPTURE_PROCESSING,AgentTimelineEvent.CAMERA_CAPTURE_PREPARED,
                AgentTimelineEvent.CAMERA_SAVE_ATTEMPT_STARTED,AgentTimelineEvent.CAMERA_SAVE_VERIFIED).forEach {
                assertTrue(s.main.recordCameraOperationEvent(s.active,s.notice,s.token,target,op,it))
            }
        }
        assertTrue(s.main.recordCameraTargetEvent(s.active,s.notice,s.token,target,
            AgentTimelineEvent.CAMERA_SETTINGS_PARTIAL,binding,apply))
        assertNull(s.main.acceptCameraCapture(s.active,s.notice,s.token,target,Any()))
        s.go(AgentSessionActivityRole.ASSISTANT)
        val snapshot = s.snapshot()
        val recipe = snapshot.entries.single { it.id == target.entryId }
        assertEquals(AgentTimelineKind.CAMERA_RECIPE,recipe.kind)
        assertEquals(AgentTimelineEvent.LOCAL_OUTCOME_UNKNOWN,recipe.events.last())
        assertTrue(recipe.events.contains(AgentTimelineEvent.CAMERA_SETTINGS_PARTIAL))
        assertTrue(snapshot.messages.size <= 48)
    }

    @Test fun cameraActualShutterAndSeparateOriginalNeverRestoreAnOldOperation() {
        val s = Scenario(AgentSessionActivityRole.ASSISTANT)
        val t = claimCamera(s)
        assertTrue(s.main.observeCameraMounted(s.active,s.notice,s.token,t))
        val (binding,apply) = setupCamera(s,t)
        assertTrue(s.main.recordCameraTargetEvent(s.active,s.notice,s.token,t,AgentTimelineEvent.CAMERA_SETTINGS_VERIFIED,binding,apply))
        val capture = Any()
        val op = requireNotNull(s.main.acceptCameraCapture(s.active,s.notice,s.token,t,capture))
        assertNull(s.main.acceptCameraCapture(s.active,s.notice,s.token,t,Any()))
        assertFalse(s.main.recordCameraOperationEvent(s.active,s.notice,s.token,t,op,AgentTimelineEvent.CAMERA_SAVE_VERIFIED))
        val actual = listOf(AgentTimelineEvent.CAMERA_CAPTURE_ATTEMPT_STARTED,AgentTimelineEvent.CAMERA_CAPTURE_PROCESSING,
            AgentTimelineEvent.CAMERA_CAPTURE_PREPARED,AgentTimelineEvent.CAMERA_SAVE_ATTEMPT_STARTED,
            AgentTimelineEvent.CAMERA_SAVE_VERIFIED)
        actual.forEach { assertTrue(s.main.recordCameraOperationEvent(s.active,s.notice,s.token,t,op,it)) }
        assertNull(s.main.cameraOperationEntry(s.active,s.notice,s.token,t,op))
        assertNull(s.main.acceptCameraCapture(s.active,s.notice,s.token,t,capture))
        assertFalse(s.main.recordCameraOperationEvent(s.active,s.notice,s.token,t,op,AgentTimelineEvent.CAMERA_SAVE_VERIFIED))
        val original = Any()
        val copy = requireNotNull(s.main.acceptCameraOriginalSave(s.active,s.notice,s.token,t,original))
        assertFalse(s.main.recordCameraOperationEvent(s.active,s.notice,s.token,t,copy,AgentTimelineEvent.CAMERA_CAPTURE_ATTEMPT_STARTED))
        assertTrue(s.main.recordCameraOperationEvent(s.active,s.notice,s.token,t,copy,AgentTimelineEvent.CAMERA_SAVE_ATTEMPT_STARTED))
        assertTrue(s.main.recordCameraOperationEvent(s.active,s.notice,s.token,t,copy,AgentTimelineEvent.CAMERA_SAVE_UNKNOWN))
        assertNull(s.main.acceptCameraOriginalSave(s.active,s.notice,s.token,t,original))
        s.go(AgentSessionActivityRole.ASSISTANT)
        assertEquals(listOf(AgentTimelineKind.CAMERA_RECIPE,AgentTimelineKind.CAMERA_CAPTURE,
            AgentTimelineKind.CAMERA_ORIGINAL_SAVE),s.snapshot().entries.map { it.kind })
        assertEquals(listOf(AgentTimelineStage.VERIFIED,AgentTimelineStage.VERIFIED,AgentTimelineStage.UNKNOWN),
            s.snapshot().entries.map { it.stage })
    }

    @Test fun cameraSaveInterruptedIsUnknownButPrephysicalFailureIsNeverAnAttempt() {
        val s = Scenario(AgentSessionActivityRole.ASSISTANT)
        val t = claimCamera(s)
        assertTrue(s.main.observeCameraMounted(s.active,s.notice,s.token,t))
        val (binding,apply) = setupCamera(s,t)
        assertTrue(s.main.recordCameraTargetEvent(s.active,s.notice,s.token,t,AgentTimelineEvent.CAMERA_SETTINGS_VERIFIED,binding,apply))
        val first = requireNotNull(s.main.acceptCameraCapture(s.active,s.notice,s.token,t,Any()))
        assertTrue(s.main.recordCameraOperationEvent(s.active,s.notice,s.token,t,first,AgentTimelineEvent.CAMERA_CAPTURE_FAILED))
        val op = requireNotNull(s.main.acceptCameraCapture(s.active,s.notice,s.token,t,Any()))
        listOf(AgentTimelineEvent.CAMERA_CAPTURE_ATTEMPT_STARTED,AgentTimelineEvent.CAMERA_CAPTURE_PROCESSING,
            AgentTimelineEvent.CAMERA_CAPTURE_PREPARED,AgentTimelineEvent.CAMERA_SAVE_ATTEMPT_STARTED).forEach {
            assertTrue(s.main.recordCameraOperationEvent(s.active,s.notice,s.token,t,op,it))
        }
        val camera = s.active
        s.go(AgentSessionActivityRole.ASSISTANT)
        assertFalse(s.main.recordCameraOperationEvent(camera,s.notice,s.token,t,op,AgentTimelineEvent.CAMERA_SAVE_VERIFIED))
        assertEquals(listOf(AgentTimelineEvent.ACCEPTED,AgentTimelineEvent.CAMERA_CAPTURE_FAILED),
            s.snapshot().entries[1].events)
        assertEquals(AgentTimelineEvent.CAMERA_SAVE_UNKNOWN,s.snapshot().entries.last().events.last())
    }

    @Test fun cameraPermissionTripAllowsOnlySameOwnerAndOneReturnBeforeMount() {
        val s = Scenario(AgentSessionActivityRole.ASSISTANT)
        val t = claimCamera(s)
        val old = s.active
        assertTrue(s.main.expectCameraPermissionPause(old,s.notice,s.token,t))
        assertFalse(s.main.expectCameraPermissionPause(old,s.notice,s.token,t))
        assertFalse(s.main.cameraTargetCurrent(old,s.notice,s.token,t))
        assertFalse(s.main.observeCameraMounted(old,s.notice,s.token,t))
        assertTrue(s.main.activityPaused(old))
        assertTrue(s.main.activityStopped(old))
        assertTrue(s.main.activityDestroyed(old)) // releases the stopped handle
        s.now += 30_000 // nonce consumed already; permission may take longer
        val next = requireNotNull(s.main.registerActivity(AgentSessionActivityRole.CAMERA,old.ownerKey))
        assertTrue(s.main.activityStarted(next))
        assertTrue(s.main.activityResumed(next))
        assertFalse(s.main.cameraPermissionReturned(old,s.notice,s.token,t,true))
        assertTrue(s.main.cameraPermissionReturned(next,s.notice,s.token,t,true))
        assertFalse(s.main.cameraPermissionReturned(next,s.notice,s.token,t,true))
        assertTrue(s.main.cameraTargetCurrent(next,s.notice,s.token,t))
        assertTrue(s.main.observeCameraMounted(next,s.notice,s.token,t))
        assertFalse(s.main.expectCameraPermissionPause(next,s.notice,s.token,t))
    }

    @Test fun cameraPermissionDenialAndUnrelatedOwnerNeverOpenRecipe() {
        val denied = Scenario(AgentSessionActivityRole.ASSISTANT)
        val t = claimCamera(denied)
        assertTrue(denied.main.expectCameraPermissionPause(denied.active,denied.notice,denied.token,t))
        assertTrue(denied.main.cameraPermissionReturned(denied.active,denied.notice,denied.token,t,false))
        assertFalse(denied.main.observeCameraMounted(denied.active,denied.notice,denied.token,t))
        denied.go(AgentSessionActivityRole.ASSISTANT)
        assertEquals(AgentTimelineEvent.CAMERA_SETTINGS_UNAVAILABLE,denied.snapshot().entries.single().events.last())

        val foreign = Scenario(AgentSessionActivityRole.ASSISTANT)
        val old = claimCamera(foreign)
        assertTrue(foreign.main.expectCameraPermissionPause(foreign.active,foreign.notice,foreign.token,old))
        foreign.go(AgentSessionActivityRole.CAMERA)
        assertFalse(foreign.main.cameraPermissionReturned(foreign.active,foreign.notice,foreign.token,old,true))
        assertFalse(foreign.main.observeCameraMounted(foreign.active,foreign.notice,foreign.token,old))
    }

    @Test fun cameraHandoffExpiresAndUnrelatedRouteOrIdentityCannotClaim() {
        val expired = Scenario(AgentSessionActivityRole.ASSISTANT)
        val ticket = cameraHandoff(expired)
        expired.now += 15_001L
        expired.go(AgentSessionActivityRole.CAMERA)
        assertNull(expired.main.claimCameraTarget(expired.active,expired.notice,expired.token,ticket,Any(),Any()))
        val other = Scenario(AgentSessionActivityRole.ASSISTANT)
        val ticket2 = cameraHandoff(other)
        other.go(AgentSessionActivityRole.OTHER)
        assertNull(other.main.claimCameraTarget(other.active,other.notice,other.token,ticket2,Any(),Any()))
        other.go(AgentSessionActivityRole.CAMERA)
        assertNull(other.main.claimCameraTarget(other.active,other.notice,other.token,ticket2,Any(),Any()))
        val changed = Scenario(AgentSessionActivityRole.ASSISTANT)
        val t = claimCamera(changed)
        changed.observeNewNotice()
        assertFalse(changed.main.cameraTargetCurrent(changed.active,changed.notice,changed.token,t))
        changed.go(AgentSessionActivityRole.ASSISTANT)
        assertTrue(changed.snapshot().entries.isEmpty())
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

    @Test fun exactQuoteAcceptedAsNewRowMetadataAndNeverAThirdModelMessage() {
        val s = Scenario(AgentSessionActivityRole.ASSISTANT)
        assertTrue(s.observeTurn("真实原问题", "完整真实原回复"))
        val original = s.snapshot()
        val entry = original.entries.single()
        val prior = entry.messages[1]
        val selection = requireNotNull(MainAgentPresentation.selectQuote(original,entry.id,prior.id,prior.role,prior.text))
        val turn = requireNotNull(s.main.observeOrdinaryStarted(s.active,s.notice,s.token,"请展开这句",selection))
        val accepted = s.snapshot()
        val new = accepted.entries.last()
        assertEquals(turn.entryId,new.id)
        assertEquals(listOf("请展开这句"),new.messages.map { it.text })
        val quote = requireNotNull(new.quote)
        assertEquals(entry.id,quote.sourceEntryId)
        assertEquals(prior.id,quote.sourceMessageId)
        assertEquals(prior.role,quote.role)
        assertEquals(prior.text,quote.text)
        assertNotSame(selection.quote,quote) // independently resolved actual source under lock
        assertNull(original.entries.single().quote)
        assertEquals(listOf("真实原问题","完整真实原回复"),MainAgentPresentation.ordinaryModelHistory(accepted).map { it.text })
        assertTrue(s.main.markOrdinaryAttemptStarted(s.active,s.notice,s.token,turn))
        assertTrue(s.main.observeOrdinaryCompleted(s.active,s.notice,s.token,turn,"请展开这句","继续解释"))
        val completed = s.snapshot()
        assertSame(quote,completed.entries.last().quote)
        assertEquals(listOf("真实原问题","完整真实原回复","请展开这句","继续解释"),
            MainAgentPresentation.ordinaryModelHistory(completed).map { it.text })
        assertEquals(4,completed.messages.size)
    }

    @Test fun quoteIsRejectedIfSourceEvictedOrTokenReplacedWithoutMutatingCurrentRows() {
        val s = Scenario(AgentSessionActivityRole.ASSISTANT)
        assertTrue(s.observeTurn("旧源","旧回复"))
        val initial = s.snapshot()
        val row = initial.entries.single()
        val source = row.messages[1]
        val selected = requireNotNull(MainAgentPresentation.selectQuote(initial,row.id,source.id,source.role,source.text))
        repeat(4) { assertTrue(s.observeTurn("甲".repeat(8000),"乙".repeat(16000))) }
        val before = s.snapshot()
        assertFalse(MainAgentPresentation.quoteCurrent(before,selected))
        assertNull(s.main.observeOrdinaryStarted(s.active,s.notice,s.token,"不能重放",selected))
        assertEquals(before.messages.map { it.id },s.snapshot().messages.map { it.id })
        val shortTurn = requireNotNull(s.main.observeOrdinaryStarted(s.active,s.notice,s.token,"短句"))
        assertTrue(s.main.markOrdinaryAttemptStarted(s.active,s.notice,s.token,shortTurn))
        assertTrue(s.main.observeOrdinaryCompleted(s.active,s.notice,s.token,shortTurn,"短句","实际短回复"))
        val latest = s.snapshot().entries.last()
        val candidate = requireNotNull(MainAgentPresentation.selectQuote(s.snapshot(),latest.id,latest.messages[0].id,
            AgentSessionMessageRole.USER,"短句"))
        val next = requireNotNull(s.main.newConversation(s.active,s.notice,s.token))
        s.token = next
        assertNull(s.main.observeOrdinaryStarted(s.active,s.notice,next,"不能跨会话",candidate))
        assertTrue(s.snapshot().entries.isEmpty())
    }

    @Test fun quotedMetadataConsumesBoundedWholeEntryCapacityAndSurvivesOnlyAcceptedSourceEviction() {
        val s = Scenario(AgentSessionActivityRole.ASSISTANT)
        assertTrue(s.observeTurn("源".repeat(2000),"答".repeat(16000)))
        val first = s.snapshot().entries.single()
        val selection = requireNotNull(MainAgentPresentation.selectQuote(s.snapshot(),first.id,first.messages[0].id,
            AgentSessionMessageRole.USER,first.messages[0].text))
        assertTrue(s.observeTurn("甲".repeat(8000),"乙".repeat(16000)))
        assertTrue(s.observeTurn("丙".repeat(4000),"丁".repeat(16000)))
        assertTrue(MainAgentPresentation.quoteCurrent(s.snapshot(),selection))
        val turn = requireNotNull(s.main.observeOrdinaryStarted(s.active,s.notice,s.token,"问".repeat(8000),selection))
        val accepted = s.snapshot()
        assertTrue(accepted.entries.none { it.id == first.id })
        assertFalse(MainAgentPresentation.quoteCurrent(accepted,selection))
        assertEquals("源".repeat(2000),accepted.entries.last().quote?.text)
        assertTrue(s.main.markOrdinaryAttemptStarted(s.active,s.notice,s.token,turn))
        val waiting = (1..4).map {
            requireNotNull(s.main.enqueueOrdinary(s.active,s.notice,s.token,("待"+it).repeat(4000)))
        }
        assertTrue(s.main.observeOrdinaryCompleted(s.active,s.notice,s.token,turn,"问".repeat(8000),"答".repeat(16000)))
        val completed = s.snapshot()
        val active = completed.entries.first { it.id == turn.entryId }
        assertEquals(2000,active.quote?.text?.length)
        assertTrue(waiting.all { q -> completed.entries.any { it.id == q.entryId && it.quote == null } })
        assertTrue(completed.entries.sumOf { row -> row.messages.sumOf { it.text.length } +
            (row.quote?.text?.length ?: 0) } <= 64 * 1024)
    }

    @Test fun quoteCannotReleaseCurrentPreparedToolOrEnterActiveQueue() {
        val s = Scenario(AgentSessionActivityRole.ASSISTANT)
        assertTrue(s.observeTurn("前次问题","前次普通回答"))
        val prior = s.snapshot().entries.single()
        val quote = requireNotNull(MainAgentPresentation.selectQuote(s.snapshot(),prior.id,prior.messages[1].id,
            AgentSessionMessageRole.ASSISTANT,prior.messages[1].text))
        val tool = requireNotNull(s.main.observeNoImageToolAccepted(s.active,s.notice,s.token,
            AgentTimelineKind.CAMERA_RECIPE,"真实摄影操作"))
        assertTrue(s.main.recordToolEvent(s.active,s.notice,s.token,tool,AgentTimelineEvent.PREPARED))
        assertNull(s.main.observeOrdinaryStarted(s.active,s.notice,s.token,"解释",quote))
        assertTrue(s.main.beginLocalActionPreparation(s.active,s.notice,s.token,tool))
        assertTrue(s.main.recordToolEvent(s.active,s.notice,s.token,tool,AgentTimelineEvent.CANCELLED_BEFORE_ATTEMPT))
        val active = requireNotNull(s.main.observeOrdinaryStarted(s.active,s.notice,s.token,"当前普通问题"))
        assertNull(s.main.observeOrdinaryStarted(s.active,s.notice,s.token,"引用不能排队",quote))
        val waiting = requireNotNull(s.main.enqueueOrdinary(s.active,s.notice,s.token,"普通等待"))
        assertEquals(waiting.entryId,s.snapshot().entries.last().id)
        assertNull(s.snapshot().entries.last().quote)
        assertTrue(s.main.markOrdinaryAttemptStarted(s.active,s.notice,s.token,active))
        assertTrue(s.main.observeOrdinaryCompleted(s.active,s.notice,s.token,active,"当前普通问题","已答"))
        assertNull(s.main.observeOrdinaryStarted(s.active,s.notice,s.token,"不可越过队首",quote))
    }

    @Test fun forgedQuoteContentAndOldIdentityDoNotAcceptOrPoisonNormalTurn() {
        val s = Scenario(AgentSessionActivityRole.ASSISTANT)
        assertTrue(s.observeTurn("旧账户问题","普通原文"))
        val row = s.snapshot().entries.single()
        val message = row.messages[1]
        val forged = AgentQuoteSelection(s.token,AgentMessageQuote(row.id,message.id,message.role,"不同内容"))
        val before = s.snapshot()
        assertNull(s.main.observeOrdinaryStarted(s.active,s.notice,s.token,"提问",forged))
        assertEquals(before.messages.map { it.id },s.snapshot().messages.map { it.id })
        val old = requireNotNull(MainAgentPresentation.selectQuote(before,row.id,message.id,message.role,message.text))
        s.observeNewNotice()
        assertNull(s.main.observeOrdinaryStarted(s.active,s.notice,s.token,"提问",old))
        assertTrue(s.observeTurn("新账户真实问题","新回复"))
        assertNull(s.snapshot().entries.single().quote)
    }

    private fun guidedTheme(s: Scenario): AgentToolObservation {
        val op = requireNotNull(s.main.observeNoImageToolAccepted(s.active,s.notice,s.token,
            AgentTimelineKind.THEME,"请切换到浅色模式"))
        assertTrue(s.main.beginLocalActionPreparation(s.active,s.notice,s.token,op))
        return op
    }

    private val guidedThemeSteps = listOf(AgentTimelineEvent.THEME_TARGET_MOUNTED,
        AgentTimelineEvent.THEME_ROW_LOCATED,AgentTimelineEvent.THEME_MENU_OPENED,
        AgentTimelineEvent.THEME_OPTION_READY)

    @Test fun guidedThemeActualStagesSettleOneStableEntryInExactOrderWithoutHistory() {
        val s = Scenario(AgentSessionActivityRole.ASSISTANT)
        val op = guidedTheme(s)
        for (milestone in guidedThemeSteps) {
            assertTrue(s.main.recordToolEvent(s.active,s.notice,s.token,op,milestone))
            val active = requireNotNull(s.main.activeLocalToolEntry(s.active,s.notice,s.token,op))
            assertEquals(op.entryId,active.id)
            assertEquals(AgentTimelineStage.PREPARED,active.stage)
            assertEquals(milestone,active.events.last())
            assertTrue(active.messages.isEmpty())
            assertFalse(s.main.recordToolEvent(s.active,s.notice,s.token,op,milestone))
            assertFalse(s.main.recordToolEvent(s.active,s.notice,s.token,op,AgentTimelineEvent.THEME_LIGHT_APPLIED))
        }
        assertTrue(s.main.recordToolEvent(s.active,s.notice,s.token,op,AgentTimelineEvent.LOCAL_ACTION_STARTED))
        assertTrue(s.main.recordToolEvent(s.active,s.notice,s.token,op,AgentTimelineEvent.THEME_LIGHT_APPLIED))
        assertNull(s.main.activeLocalToolEntry(s.active,s.notice,s.token,op))
        assertFalse(s.main.recordToolEvent(s.active,s.notice,s.token,op,AgentTimelineEvent.THEME_DARK_APPLIED))
        val row = s.snapshot().entries.single()
        assertEquals(op.entryId,row.id)
        assertEquals(listOf(AgentTimelineEvent.ACCEPTED,AgentTimelineEvent.PREPARED) +
            guidedThemeSteps + listOf(AgentTimelineEvent.LOCAL_ACTION_STARTED,AgentTimelineEvent.THEME_LIGHT_APPLIED),
            row.events)
        assertEquals(8,row.events.size)
        assertEquals("请切换到浅色模式",row.messages.single().text)
        assertTrue(MainAgentPresentation.ordinaryModelHistory(s.snapshot()).isEmpty())
    }

    @Test fun guidedThemeStagesRejectUnclaimedNonThemeSkippedAndForeignObservations() {
        val s = Scenario(AgentSessionActivityRole.ASSISTANT)
        val mere = requireNotNull(s.main.observeNoImageToolAccepted(s.active,s.notice,s.token,
            AgentTimelineKind.THEME,"提案"))
        assertTrue(s.main.recordToolEvent(s.active,s.notice,s.token,mere,AgentTimelineEvent.PREPARED))
        assertFalse(s.main.recordToolEvent(s.active,s.notice,s.token,mere,guidedThemeSteps.first()))
        val other = requireNotNull(s.main.observeNoImageToolAccepted(s.active,s.notice,s.token,
            AgentTimelineKind.CAMERA_RECIPE,"摄影提案"))
        assertTrue(s.main.beginLocalActionPreparation(s.active,s.notice,s.token,other))
        guidedThemeSteps.forEach { assertFalse(s.main.recordToolEvent(s.active,s.notice,s.token,other,it)) }
        assertTrue(s.main.recordToolEvent(s.active,s.notice,s.token,other,AgentTimelineEvent.CANCELLED_BEFORE_ATTEMPT))
        val op = guidedTheme(s)
        val forged = AgentToolObservation(op.entryId)
        assertFalse(s.main.recordToolEvent(s.active,s.notice,s.token,forged,guidedThemeSteps.first()))
        guidedThemeSteps.drop(1).forEach { assertFalse(s.main.recordToolEvent(s.active,s.notice,s.token,op,it)) }
        assertTrue(s.main.recordToolEvent(s.active,s.notice,s.token,op,guidedThemeSteps.first()))
        assertFalse(s.main.recordToolEvent(s.active,s.notice,s.token,op,AgentTimelineEvent.LOCAL_ACTION_STARTED))
        assertFalse(s.main.recordToolEvent(s.active,s.notice,s.token,op,AgentTimelineEvent.HANDOFF_REQUESTED))
        assertFalse(s.main.recordToolEvent(s.active,s.notice,s.token,op,AgentTimelineEvent.THEME_LIGHT_ALREADY_SET))
        assertFalse(s.main.recordToolEvent(s.active,s.notice,s.token,op,guidedThemeSteps.last()))
        assertEquals(guidedThemeSteps.first(),s.main.activeLocalToolEntry(s.active,s.notice,s.token,op)!!.events.last())
        assertTrue(s.main.recordToolEvent(s.active,s.notice,s.token,op,guidedThemeSteps[1]))
        assertFalse(s.main.recordToolEvent(s.active,s.notice,s.token,op,AgentTimelineEvent.LOCAL_ACTION_STARTED))
    }

    @Test fun guidedThemeCanCancelBeforeSetterAtEveryActualPhaseWithoutReplay() {
        for (count in 1..guidedThemeSteps.size) {
            val s = Scenario(AgentSessionActivityRole.ASSISTANT)
            val op = guidedTheme(s)
            guidedThemeSteps.take(count).forEach {
                assertTrue(s.main.recordToolEvent(s.active,s.notice,s.token,op,it))
            }
            assertTrue(s.main.recordToolEvent(s.active,s.notice,s.token,op,AgentTimelineEvent.CANCELLED_BEFORE_ATTEMPT))
            assertFalse(s.main.recordToolEvent(s.active,s.notice,s.token,op,AgentTimelineEvent.LOCAL_ACTION_STARTED))
            assertNull(s.main.activeLocalToolEntry(s.active,s.notice,s.token,op))
            assertEquals(AgentTimelineStage.CANCELLED,s.snapshot().entries.single().stage)
            assertTrue(s.observeTurn("新的普通问题","实答"))
        }
    }

    @Test fun guidedThemeSupersessionAndActualPauseSettleBeforeAndAfterSetterTruthfully() {
        val s = Scenario(AgentSessionActivityRole.ASSISTANT)
        val before = guidedTheme(s)
        guidedThemeSteps.forEach { assertTrue(s.main.recordToolEvent(s.active,s.notice,s.token,before,it)) }
        val next = guidedTheme(s)
        assertEquals(AgentTimelineEvent.CANCELLED_BEFORE_ATTEMPT,
            s.snapshot().entries.first { it.id == before.entryId }.events.last())
        assertFalse(s.main.recordToolEvent(s.active,s.notice,s.token,before,AgentTimelineEvent.LOCAL_ACTION_STARTED))
        guidedThemeSteps.forEach { assertTrue(s.main.recordToolEvent(s.active,s.notice,s.token,next,it)) }
        val oldOwner = s.active
        s.go(AgentSessionActivityRole.OTHER)
        assertFalse(s.main.recordToolEvent(oldOwner,s.notice,s.token,next,AgentTimelineEvent.LOCAL_ACTION_STARTED))
        s.go(AgentSessionActivityRole.ASSISTANT)
        assertEquals(AgentTimelineEvent.CANCELLED_BEFORE_ATTEMPT,
            s.snapshot().entries.first { it.id == next.entryId }.events.last())
        val started = guidedTheme(s)
        guidedThemeSteps.forEach { assertTrue(s.main.recordToolEvent(s.active,s.notice,s.token,started,it)) }
        assertTrue(s.main.recordToolEvent(s.active,s.notice,s.token,started,AgentTimelineEvent.LOCAL_ACTION_STARTED))
        s.go(AgentSessionActivityRole.OTHER)
        s.go(AgentSessionActivityRole.ASSISTANT)
        val unknown = s.snapshot().entries.first { it.id == started.entryId }
        assertEquals(8,unknown.events.size)
        assertEquals(AgentTimelineEvent.LOCAL_OUTCOME_UNKNOWN,unknown.events.last())
        assertFalse(s.main.recordToolEvent(s.active,s.notice,s.token,started,AgentTimelineEvent.THEME_LIGHT_APPLIED))
    }

    @Test fun guidedThemeAlreadySetRequiresVisibleOptionAndNoSetterOrFalseSuccess() {
        val s = Scenario(AgentSessionActivityRole.ASSISTANT)
        val op = guidedTheme(s)
        guidedThemeSteps.dropLast(1).forEach { assertTrue(s.main.recordToolEvent(s.active,s.notice,s.token,op,it)) }
        assertFalse(s.main.recordToolEvent(s.active,s.notice,s.token,op,AgentTimelineEvent.THEME_LIGHT_ALREADY_SET))
        assertTrue(s.main.recordToolEvent(s.active,s.notice,s.token,op,guidedThemeSteps.last()))
        assertTrue(s.main.recordToolEvent(s.active,s.notice,s.token,op,AgentTimelineEvent.THEME_LIGHT_ALREADY_SET))
        assertFalse(s.main.recordToolEvent(s.active,s.notice,s.token,op,AgentTimelineEvent.LOCAL_ACTION_STARTED))
        assertEquals(listOf(AgentTimelineEvent.ACCEPTED,AgentTimelineEvent.PREPARED) +
            guidedThemeSteps + AgentTimelineEvent.THEME_LIGHT_ALREADY_SET,s.snapshot().entries.single().events)
    }

    @Test fun guidedThemeNewIdentityCannotAcceptOldMilestoneOrPoisonFreshObservation() {
        val s = Scenario(AgentSessionActivityRole.ASSISTANT)
        val stale = guidedTheme(s)
        assertTrue(s.main.recordToolEvent(s.active,s.notice,s.token,stale,guidedThemeSteps.first()))
        val oldToken = s.token
        val oldNotice = s.notice
        s.observeNewNotice()
        val fresh = guidedTheme(s)
        assertFalse(s.main.recordToolEvent(s.active,oldNotice,oldToken,stale,guidedThemeSteps[1]))
        assertFalse(s.main.recordToolEvent(s.active,s.notice,s.token,stale,guidedThemeSteps[1]))
        guidedThemeSteps.forEach { assertTrue(s.main.recordToolEvent(s.active,s.notice,s.token,fresh,it)) }
        assertTrue(s.main.recordToolEvent(s.active,s.notice,s.token,fresh,AgentTimelineEvent.LOCAL_NOT_APPLIED))
        assertEquals(fresh.entryId,s.snapshot().entries.single().id)
        assertEquals(AgentTimelineStage.NOT_APPLIED,s.snapshot().entries.single().stage)
    }

}
