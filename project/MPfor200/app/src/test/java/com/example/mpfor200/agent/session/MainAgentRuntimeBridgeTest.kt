package com.example.mpfor200.agent.session

import com.example.mpfor200.agent.photography.AgentCameraLaunchTicket
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.*
import org.junit.Test

class MainAgentRuntimeBridgeTest {
    private class Harness {
        private val ownerThread = Thread.currentThread()
        var notice: AgentSessionNotice? = AgentSessionNotice(Any(), 1)
        var overrideRead: (() -> AgentSessionNotice?)? = null
        var now = 1_000L
        val bridge = MainAgentRuntimeBridge(
            { Thread.currentThread() === ownerThread },
            { val read = overrideRead; if (read == null) notice else read() },
            { now }
        )
        fun create(role: AgentSessionActivityRole, owner: Any = Any()): Any = owner.also {
            assertTrue(bridge.activityCreated(it, role))
        }
        fun start(owner: Any) { assertTrue(bridge.activityStarted(owner)) }
        fun resume(owner: Any) { assertTrue(bridge.activityResumed(owner)) }
        fun pause(owner: Any) { assertTrue(bridge.activityPaused(owner)) }
        fun stop(owner: Any) { assertTrue(bridge.activityStopped(owner)) }
        fun destroy(owner: Any) { assertTrue(bridge.activityDestroyed(owner)) }
        fun open(role: AgentSessionActivityRole): Any = create(role).also { start(it); resume(it) }
        fun current(owner: Any) = requireNotNull(bridge.foregroundSurface(owner))
        fun token(surface: MainAgentRuntimeBridge.ForegroundSurface) = requireNotNull(surface.conversationToken())
        fun complete(surface: MainAgentRuntimeBridge.ForegroundSurface, token: AgentConversationToken,
            user: String = "想拍夜景", answer: String = "可以先找构图。") {
            val turn = requireNotNull(surface.observeOrdinaryStarted(token,user))
            assertTrue(surface.markOrdinaryAttemptStarted(token,turn))
            assertTrue(surface.observeOrdinaryCompleted(token, turn, user, answer))
        }
        fun go(from: Any, to: Any) {
            start(to); pause(from); resume(to); stop(from)
        }
        fun nextNotice(sequence: Long) = AgentSessionNotice(Any(), sequence).also { notice = it }
    }

    @Test fun onlyActualResumedActivityGetsSurfaceAndHomeIsNotInferredFromClass() {
        val h = Harness()
        val home = h.create(AgentSessionActivityRole.HOME)
        assertNull(h.bridge.foregroundSurface(home))
        h.start(home)
        assertNull(h.bridge.foregroundSurface(home))
        h.resume(home)
        val surface = h.current(home)
        val token = h.token(surface)
        assertNull(surface.conversationSnapshot(token))
        assertNull(surface.claimColdGreeting(token))
        assertNull(surface.suggestionForHome(token))
        assertNull(surface.beginPublicBrowse(token, AgentPublicPostObservation(1, AgentPublicRegion.NANJING, null)))
        assertTrue(surface.setHomeSurfaceVisible(true))
        assertNotNull(surface.claimColdGreeting(token))
        assertNull(surface.claimColdGreeting(token))
        assertNull(surface.conversationSnapshot(token)) // only Assistant reads completed text
    }

    @Test fun ordinaryConversationSurvivesNavigationAndBackgroundButNotOldSurface() {
        val h = Harness()
        val ai = h.open(AgentSessionActivityRole.ASSISTANT)
        val first = h.current(ai)
        val token = h.token(first)
        assertTrue(first.conversationSnapshot(token)!!.messages.isEmpty())
        h.complete(first, token)
        val other = h.create(AgentSessionActivityRole.OTHER)
        h.go(ai, other)
        val otherSurface = h.current(other)
        assertSame(token, h.token(otherSurface))
        assertNull(otherSurface.conversationSnapshot(token))
        assertNull(first.conversationToken())
        h.pause(other); h.stop(other)
        assertNull(h.bridge.foregroundSurface(other))
        h.start(ai); h.resume(ai)
        val returned = h.current(ai)
        assertNotSame(first, returned)
        assertSame(token, h.token(returned))
        assertEquals(listOf("想拍夜景", "可以先找构图。"), returned.conversationSnapshot(token)!!.messages.map { it.text })
        assertNull(first.conversationSnapshot(token))
        assertNull(first.observeOrdinaryStarted(token,"stale"))
    }

    @Test fun duplicateLifecycleAndStableReadsDoNotManufactureWakeOrGreeting() {
        val h = Harness()
        val ai = h.open(AgentSessionActivityRole.ASSISTANT)
        val surface = h.current(ai)
        val token = h.token(surface)
        val wake = h.bridge.changes.value
        assertTrue(h.bridge.activityCreated(ai, AgentSessionActivityRole.ASSISTANT))
        assertTrue(h.bridge.activityStarted(ai))
        assertTrue(h.bridge.activityResumed(ai))
        repeat(4) {
            h.bridge.noticeChanged()
            assertSame(surface, h.current(ai))
            assertSame(token, surface.conversationToken())
            assertTrue(surface.conversationSnapshot(token)!!.messages.isEmpty())
            assertSame(wake, h.bridge.changes.value)
        }
        assertNotNull(surface.claimColdGreeting(token))
        val changed = h.bridge.changes.value
        assertNotSame(wake, changed)
        assertNull(surface.claimColdGreeting(token))
        assertSame(changed, h.bridge.changes.value)
    }

    @Test fun realLatestNoticeRevokesOldHistoryEvenBeforeCollectorDelivery() {
        val h = Harness()
        val ai = h.open(AgentSessionActivityRole.ASSISTANT)
        val first = h.current(ai)
        val token = h.token(first)
        h.complete(first, token, "旧用户文字", "旧用户结果")
        val wake = h.bridge.changes.value
        h.nextNotice(2) // do NOT call the asynchronous notice wake yet
        assertNull(first.conversationSnapshot(token))
        assertNull(first.conversationToken())
        assertNotSame(wake, h.bridge.changes.value)
        val current = h.current(ai)
        val newToken = h.token(current)
        assertNotSame(token, newToken)
        assertTrue(current.conversationSnapshot(newToken)!!.messages.isEmpty())
        val after = h.bridge.changes.value
        h.bridge.noticeChanged()
        assertSame(after, h.bridge.changes.value)
        assertSame(current, h.current(ai))
    }

    @Test fun stableIdentityUsesActualNoticeReferenceNotWrapperIdentity() {
        val h = Harness()
        val actual = Any()
        h.notice = AgentSessionNotice(actual, 4)
        val ai = h.open(AgentSessionActivityRole.ASSISTANT)
        val surface = h.current(ai)
        val token = h.token(surface)
        val wake = h.bridge.changes.value
        h.overrideRead = { AgentSessionNotice(actual, 4) }
        repeat(4) {
            h.bridge.noticeChanged()
            assertSame(surface, h.current(ai))
            assertSame(token, h.token(surface))
            assertSame(wake, h.bridge.changes.value)
        }
    }

    @Test fun lowerNoticeCannotPoisonNewConversationAndNeverReturnsOldDataWhileStale() {
        val h = Harness()
        val old = requireNotNull(h.notice)
        val ai = h.open(AgentSessionActivityRole.ASSISTANT)
        val first = h.current(ai)
        val firstToken = h.token(first)
        val currentNotice = h.nextNotice(2)
        val current = h.current(ai)
        val token = h.token(current)
        assertNotSame(firstToken, token)
        h.complete(current, token, "当前", "当前回复")
        h.notice = old
        h.bridge.noticeChanged()
        assertNull(h.bridge.foregroundSurface(ai))
        assertNull(current.conversationSnapshot(token))
        h.notice = currentNotice
        val recovered = h.current(ai)
        assertNotSame(current, recovered)
        assertSame(token, h.token(recovered))
        assertEquals(listOf("当前", "当前回复"), recovered.conversationSnapshot(token)!!.messages.map { it.text })
        assertNull(first.conversationToken())
        assertNull(current.conversationToken())
    }

    @Test fun equalSequenceConflictAndTerminalRemainFailClosed() {
        val h = Harness()
        val original = requireNotNull(h.notice)
        val ai = h.open(AgentSessionActivityRole.ASSISTANT)
        val surface = h.current(ai)
        val token = h.token(surface)
        h.complete(surface, token)
        h.notice = AgentSessionNotice(Any(), original.sequence)
        assertNull(h.bridge.foregroundSurface(ai))
        h.notice = original
        assertNull(h.bridge.foregroundSurface(ai))
        h.nextNotice(2)
        val recovered = h.current(ai)
        val newToken = h.token(recovered)
        assertNotSame(token, newToken)
        assertTrue(recovered.conversationSnapshot(newToken)!!.messages.isEmpty())
        h.notice = AgentSessionNotice(Any(), 3, terminal = true)
        assertNull(recovered.conversationSnapshot(newToken))
        h.notice = AgentSessionNotice(Any(), 4)
        assertNull(h.bridge.foregroundSurface(ai))
    }

    @Test fun missingOrThrowingActualNoticeClearsConversationWithoutGuessingAccount() {
        val h = Harness()
        val ai = h.open(AgentSessionActivityRole.ASSISTANT)
        val first = h.current(ai)
        val token = h.token(first)
        h.complete(first, token)
        h.overrideRead = { throw IllegalStateException("synthetic") }
        assertNull(first.conversationSnapshot(token))
        h.overrideRead = null
        val second = h.current(ai)
        val next = h.token(second)
        assertNotSame(token, next)
        assertTrue(second.conversationSnapshot(next)!!.messages.isEmpty())
        h.overrideRead = { null }
        assertNull(second.conversationToken())
        assertNull(h.bridge.foregroundSurface(ai))
    }

    @Test fun actualNoticeChangeDuringCompletionDoesNotReturnOrRetainOldResult() {
        val h = Harness()
        val ai = h.open(AgentSessionActivityRole.ASSISTANT)
        val first = h.current(ai)
        val token = h.token(first)
        val ticket = requireNotNull(first.observeOrdinaryStarted(token,"旧问题"))
        assertTrue(first.markOrdinaryAttemptStarted(token,ticket))
        val old = requireNotNull(h.notice)
        val next = AgentSessionNotice(Any(), 2)
        var reads = 0
        h.overrideRead = { if (++reads == 1) old else next }
        assertFalse(first.observeOrdinaryCompleted(token, ticket, "旧问题", "旧结果"))
        assertTrue(reads >= 2)
        h.notice = next
        h.overrideRead = null
        val current = h.current(ai)
        val newToken = h.token(current)
        assertNotSame(token, newToken)
        assertTrue(current.conversationSnapshot(newToken)!!.messages.isEmpty())
    }

    @Test fun equalObjectsAndForgedSurfaceDoNotStandInForActualActivity() {
        class EqualOwner { override fun equals(other: Any?) = other is EqualOwner; override fun hashCode() = 1 }
        val h = Harness()
        val actual = h.create(AgentSessionActivityRole.ASSISTANT, EqualOwner())
        val other = h.create(AgentSessionActivityRole.ASSISTANT, EqualOwner())
        h.start(actual); h.resume(actual)
        assertEquals(actual, other)
        assertNull(h.bridge.foregroundSurface(other))
        val surface = h.current(actual)
        val token = h.token(surface)
        val forged = MainAgentRuntimeBridge.ForegroundSurface(h.bridge, surface.handle)
        assertNull(forged.conversationToken())
        assertNull(forged.observeOrdinaryStarted(token,"stale"))
        assertNull(forged.conversationSnapshot(token))
    }

    @Test fun multiResumedAmbiguityRevokesOldSurfaceAndPendingTurn() {
        val h = Harness()
        val ai = h.open(AgentSessionActivityRole.ASSISTANT)
        val first = h.current(ai)
        val token = h.token(first)
        val ticket = requireNotNull(first.observeOrdinaryStarted(token,"旧"))
        assertTrue(first.markOrdinaryAttemptStarted(token,ticket))
        val other = h.create(AgentSessionActivityRole.OTHER)
        h.start(other); h.resume(other)
        assertNull(h.bridge.foregroundSurface(ai))
        assertNull(h.bridge.foregroundSurface(other))
        assertFalse(first.observeOrdinaryCompleted(token, ticket, "旧", "旧"))
        h.pause(other); h.stop(other)
        val current = h.current(ai)
        assertNotSame(first, current)
        assertSame(token, h.token(current))
        assertFalse(current.observeOrdinaryCompleted(token, ticket, "旧", "旧"))
        h.complete(current, token)
        assertEquals(3, current.conversationSnapshot(token)!!.messages.size)
        assertEquals(AgentTimelineStage.UNKNOWN_POSSIBLE_SEND,current.conversationSnapshot(token)!!.entries.first().stage)
    }

    @Test fun unexpectedAndOldLifecycleCallbacksCannotResurrectOrRemoveNewSurface() {
        val h = Harness()
        val foreign = Any()
        assertFalse(h.bridge.activityStarted(foreign))
        assertFalse(h.bridge.activityResumed(foreign))
        val created = h.create(AgentSessionActivityRole.ASSISTANT)
        assertFalse(h.bridge.activityResumed(created))
        assertFalse(h.bridge.activityPaused(created))
        val ai = h.open(AgentSessionActivityRole.ASSISTANT)
        val first = h.current(ai)
        val token = h.token(first)
        h.pause(ai); h.stop(ai); h.destroy(ai)
        assertFalse(h.bridge.activityResumed(ai))
        val next = h.open(AgentSessionActivityRole.ASSISTANT)
        val current = h.current(next)
        assertNull(first.conversationToken())
        assertFalse(h.bridge.activityDestroyed(ai))
        assertSame(current, h.current(next))
        assertSame(token, h.token(current))
    }

    @Test fun wrongThreadCannotReadOrMutateOrDeliverLifecycleNotice() {
        val h = Harness()
        val ai = h.open(AgentSessionActivityRole.ASSISTANT)
        val first = h.current(ai)
        val token = h.token(first)
        val wake = h.bridge.changes.value
        val failure = AtomicReference<Throwable?>()
        val worker = Thread {
            try {
                assertNull(h.bridge.foregroundSurface(ai))
                assertNull(first.conversationToken())
                assertNull(first.observeOrdinaryStarted(token,"stale"))
                assertFalse(h.bridge.activityPaused(ai))
                h.bridge.noticeChanged()
            } catch (t: Throwable) { failure.set(t) }
        }
        worker.start(); worker.join(5_000)
        assertFalse(worker.isAlive)
        failure.get()?.let { throw AssertionError(it) }
        assertSame(wake, h.bridge.changes.value)
        assertSame(first, h.current(ai))
        h.complete(first, token)
    }

    @Test fun stoppedActivitiesReleaseCoreCapacityAndFreshStartGetsFreshSurface() {
        val h = Harness()
        // Keep the fake owners strongly reachable here to exercise stopped bookkeeping,
        // not nondeterministic garbage collection.
        val stopped = ArrayList<Any>()
        repeat(25) {
            val owner = h.open(AgentSessionActivityRole.ASSISTANT)
            stopped.add(owner)
            h.pause(owner); h.stop(owner)
        }
        val ai = h.open(AgentSessionActivityRole.ASSISTANT)
        val first = h.current(ai)
        val token = h.token(first)
        h.pause(ai); h.stop(ai)
        h.start(stopped.first()); h.resume(stopped.first())
        assertSame(token, h.token(h.current(stopped.first())))
        assertNull(first.conversationToken())
    }

    @Test fun incompleteTrackingFailsClosedInsteadOfGuessingSoleForeground() {
        val h = Harness()
        val ai = h.open(AgentSessionActivityRole.ASSISTANT)
        val first = h.current(ai)
        val owners = ArrayList<Any>()
        repeat(63) { owners.add(h.create(AgentSessionActivityRole.OTHER)) }
        assertFalse(h.bridge.activityCreated(Any(), AgentSessionActivityRole.OTHER))
        assertNull(first.conversationToken())
        assertNull(h.bridge.foregroundSurface(ai))
        h.nextNotice(2)
        assertNull(h.bridge.foregroundSurface(ai))
        assertEquals(63, owners.size)
    }

    @Test fun homeVisibilityMustBeObservedAgainOnReturnAndStableVisibilityDoesNotWake() {
        val h = Harness()
        val home = h.open(AgentSessionActivityRole.HOME)
        val first = h.current(home)
        val token = h.token(first)
        assertTrue(first.setHomeSurfaceVisible(true))
        val wake = h.bridge.changes.value
        assertTrue(first.setHomeSurfaceVisible(true))
        assertSame(wake, h.bridge.changes.value)
        h.pause(home); h.stop(home); h.start(home); h.resume(home)
        val current = h.current(home)
        assertSame(token, h.token(current))
        assertNotSame(first, current)
        assertNull(current.claimColdGreeting(token))
        assertNull(current.beginPublicBrowse(token, AgentPublicPostObservation(1, AgentPublicRegion.NANJING, null)))
        assertTrue(current.setHomeSurfaceVisible(true))
        assertNotNull(current.claimColdGreeting(token))
    }

    @Test fun trustedPublicBrowseHandoffAndSameConversationSuggestionRequireActualMount() {
        val h = Harness()
        val home = h.open(AgentSessionActivityRole.HOME)
        val token = h.token(h.current(home))
        repeat(3) { index ->
            val source = h.current(home)
            assertTrue(source.setHomeSurfaceVisible(true))
            val browse = requireNotNull(source.beginPublicBrowse(token,
                AgentPublicPostObservation(index + 1, AgentPublicRegion.NANJING, AgentPublicStyle.NIGHT)))
            val detail = h.create(AgentSessionActivityRole.PUBLIC_DETAIL)
            h.go(home, detail)
            assertNull(source.conversationToken())
            val foreground = h.current(detail)
            assertTrue(foreground.markPublicDetailVisible(token, browse, index + 1))
            assertFalse(foreground.completePublicView(token, browse))
            h.now += 700
            assertTrue(foreground.completePublicView(token, browse))
            assertFalse(foreground.completePublicView(token, browse))
            h.go(detail, home)
            h.destroy(detail)
        }
        val source = h.current(home)
        assertNull(source.suggestionForHome(token)) // actual Home tab still unobserved
        assertTrue(source.setHomeSurfaceVisible(true))
        val card = requireNotNull(source.suggestionForHome(token))
        assertEquals(3, card.distinctPostCount)
        assertEquals(AgentPublicRegion.NANJING, card.region)
        val ticket = requireNotNull(source.claimSuggestionOpen(token, card))
        assertNull(source.completeSuggestionOpen(token, ticket))
        val ai = h.create(AgentSessionActivityRole.ASSISTANT)
        h.go(home, ai)
        val foreground = h.current(ai)
        assertSame(token, h.token(foreground))
        assertTrue(foreground.conversationSnapshot(token)!!.messages.isEmpty())
        val message = requireNotNull(foreground.completeSuggestionOpen(token, ticket))
        assertEquals(AgentSessionMessageOrigin.PUBLIC_BROWSE_SUGGESTION, message.origin)
        assertEquals(1, foreground.conversationSnapshot(token)!!.messages.size)
        assertNull(foreground.completeSuggestionOpen(token, ticket))
    }

    @Test fun actualToolReceiptSurvivesTargetBackIntoSameSessionWithoutLiveAction() {
        val h=Harness()
        val ai=h.open(AgentSessionActivityRole.ASSISTANT)
        val source=h.current(ai)
        val token=h.token(source)
        val tool=requireNotNull(source.observeNoImageToolAccepted(token,AgentTimelineKind.CAMERA_RECIPE,"拍南京夜景"))
        assertEquals("拍南京夜景",source.conversationSnapshot(token)!!.entries.single().messages.single().text)
        assertTrue(source.recordToolEvent(token,tool,AgentTimelineEvent.PREPARED))
        assertTrue(source.recordToolEvent(token,tool,AgentTimelineEvent.LOCAL_ACTION_STARTED))
        assertTrue(source.recordToolEvent(token,tool,AgentTimelineEvent.HANDOFF_REQUESTED))
        val target=h.create(AgentSessionActivityRole.OTHER)
        h.go(ai,target)
        assertNull(source.conversationToken())
        assertNull(h.current(target).conversationSnapshot(token))
        h.go(target,ai)
        val returned=h.current(ai)
        assertSame(token,h.token(returned))
        val visible=MainAgentPresentation.visibleEntries(returned.conversationSnapshot(token)!!).single()
        assertEquals(tool.entryId,visible.id)
        assertEquals(AgentTimelineStage.HANDOFF_REQUESTED,visible.stage)
        assertFalse(returned.recordToolEvent(token,tool,AgentTimelineEvent.THEME_LIGHT_APPLIED))
        assertFalse(source.recordToolEvent(token,tool,AgentTimelineEvent.HANDOFF_REQUESTED))
    }

    @Test fun actualProtectedExecutionPauseRecordsUnknownEvenWhenUIIsNoLongerMounted() {
        val h=Harness()
        val ai=h.open(AgentSessionActivityRole.ASSISTANT)
        val source=h.current(ai)
        val token=h.token(source)
        val tool=requireNotNull(source.observeProtectedToolAccepted(token,AgentTimelineKind.CLOUD_REFINE))
        assertTrue(source.recordToolEvent(token,tool,AgentTimelineEvent.Q_EXECUTION_STARTED))
        h.pause(ai); h.stop(ai)
        h.start(ai); h.resume(ai)
        val returned=h.current(ai)
        assertNotSame(source,returned)
        assertEquals(AgentTimelineStage.UNKNOWN_POSSIBLE_SEND,returned.conversationSnapshot(token)!!.entries.single().stage)
        assertFalse(returned.recordToolEvent(token,tool,AgentTimelineEvent.Q_IMAGE_RESULT_REPORTED))
        assertTrue(MainAgentPresentation.ordinaryModelHistory(returned.conversationSnapshot(token)!!).isEmpty())
    }

    @Test fun actualNoticeChangesDuringToolReceiptRejectOldResultAndClearOldCommand() {
        val h=Harness()
        val ai=h.open(AgentSessionActivityRole.ASSISTANT)
        val source=h.current(ai)
        val token=h.token(source)
        val tool=requireNotNull(source.observeNoImageToolAccepted(token,AgentTimelineKind.THEME,"浅色模式"))
        assertTrue(source.recordToolEvent(token,tool,AgentTimelineEvent.LOCAL_ACTION_STARTED))
        val old=requireNotNull(h.notice)
        val next=AgentSessionNotice(Any(),2)
        var reads=0
        h.overrideRead={ if (++reads==1) old else next }
        assertFalse(source.recordToolEvent(token,tool,AgentTimelineEvent.THEME_LIGHT_APPLIED))
        h.notice=next; h.overrideRead=null
        val current=h.current(ai)
        val currentToken=h.token(current)
        assertNotSame(token,currentToken)
        assertTrue(current.conversationSnapshot(currentToken)!!.entries.isEmpty())
        assertFalse(current.recordToolEvent(currentToken,tool,AgentTimelineEvent.THEME_LIGHT_APPLIED))
    }

    @Test fun invalidActualTerminalOrdinaryReplyWakesForVisibleFailureNotOldResult() {
        val h=Harness()
        val ai=h.open(AgentSessionActivityRole.ASSISTANT)
        val surface=h.current(ai)
        val token=h.token(surface)
        val turn=requireNotNull(surface.observeOrdinaryStarted(token,"用户命令"))
        assertTrue(surface.markOrdinaryAttemptStarted(token,turn))
        val before=h.bridge.changes.value
        assertFalse(surface.observeOrdinaryCompleted(token,turn,"用户命令",""))
        assertNotSame(before,h.bridge.changes.value)
        val after=h.bridge.changes.value
        assertFalse(surface.observeOrdinaryCompleted(token,turn,"用户命令","late"))
        assertSame(after,h.bridge.changes.value)
        val entry=surface.conversationSnapshot(token)!!.entries.single()
        assertEquals(AgentTimelineStage.FAILED,entry.stage)
        assertEquals("用户命令",entry.messages.single().text)
    }

    @Test fun queueInvalidNonTailCompletionWakesVisibleFailureAndStopsAllWaiting() {
        val h = Harness()
        val ai = h.open(AgentSessionActivityRole.ASSISTANT)
        val surface = h.current(ai)
        val token = h.token(surface)
        val a = requireNotNull(surface.observeOrdinaryStarted(token,"当前请求"))
        assertTrue(surface.markOrdinaryAttemptStarted(token,a))
        val q = requireNotNull(surface.enqueueOrdinary(token,"等待请求"))
        val before = h.bridge.changes.value
        assertFalse(surface.observeOrdinaryCompleted(token,a,"当前请求",""))
        assertNotSame(before,h.bridge.changes.value)
        val rows = surface.conversationSnapshot(token)!!.entries
        assertEquals(AgentTimelineStage.FAILED,rows.first().stage)
        assertEquals(AgentTimelineStage.NOT_SENT,rows.last().stage)
        val after = h.bridge.changes.value
        assertNull(surface.promoteQueuedOrdinary(token,q,"等待请求"))
        assertFalse(surface.observeOrdinaryCompleted(token,a,"当前请求","迟到"))
        assertSame(after,h.bridge.changes.value)
    }

    @Test fun queueBackKeepsVisibleUnsentRowsAndNeverReplaysOnNewSurface() {
        val h = Harness()
        val ai = h.open(AgentSessionActivityRole.ASSISTANT)
        val surface = h.current(ai)
        val token = h.token(surface)
        val a = requireNotNull(surface.observeOrdinaryStarted(token,"当前"))
        assertTrue(surface.markOrdinaryAttemptStarted(token,a))
        val q = requireNotNull(surface.enqueueOrdinary(token,"等待"))
        val camera = h.create(AgentSessionActivityRole.CAMERA)
        h.go(ai,camera)
        h.go(camera,ai)
        val resumed = h.current(ai)
        assertNotSame(surface,resumed)
        assertSame(token,h.token(resumed))
        assertNull(surface.promoteQueuedOrdinary(token,q,"等待"))
        assertNull(resumed.promoteQueuedOrdinary(token,q,"等待"))
        val rows = resumed.conversationSnapshot(token)!!.entries
        assertEquals(listOf(AgentTimelineStage.UNKNOWN_POSSIBLE_SEND,AgentTimelineStage.NOT_SENT),rows.map { it.stage })
    }

    @Test fun queueExplicitCancelAndAckWakeOnlyForActuallyAcceptedChanges() {
        val h = Harness()
        val ai = h.open(AgentSessionActivityRole.ASSISTANT)
        val surface = h.current(ai)
        val token = h.token(surface)
        val a = requireNotNull(surface.observeOrdinaryStarted(token,"当前"))
        assertNotNull(surface.enqueueOrdinary(token,"等待"))
        assertTrue(surface.markOrdinaryAttemptStarted(token,a))
        val before = h.bridge.changes.value
        assertEquals(1,surface.cancelWaitingOrdinary(token))
        assertNotSame(before,h.bridge.changes.value)
        val after = h.bridge.changes.value
        assertEquals(0,surface.cancelWaitingOrdinary(token))
        assertSame(after,h.bridge.changes.value)
        assertTrue(surface.observeOrdinaryCompleted(token,a,"当前","真实应答"))
        // The latest visible row is NOT_SENT, so a short text isn't inferred as ACK here.
        assertFalse(surface.acknowledgeOrdinary(token,"很好"))
        h.complete(surface,token,"第二个真实请求","摄影建议。")
        val ackBefore = h.bridge.changes.value
        assertTrue(surface.acknowledgeOrdinary(token,"收到"))
        assertNotSame(ackBefore,h.bridge.changes.value)
        assertEquals(AgentTimelineKind.ACKNOWLEDGEMENT,surface.conversationSnapshot(token)!!.entries.last().kind)
    }

    @Test fun ordinaryVisibleOnlyInvalidTextWakesFailureAndCannotConfirmLatePlainReply() {
        val h = Harness()
        val ai = h.open(AgentSessionActivityRole.ASSISTANT)
        val surface = h.current(ai)
        val token = h.token(surface)
        val t = requireNotNull(surface.observeOrdinaryStarted(token,"当前请求"))
        assertTrue(surface.markOrdinaryAttemptStarted(token,t))
        val wake = h.bridge.changes.value
        assertFalse(surface.observeOrdinaryVisibleOnly(token,t,"当前请求",""))
        assertNotSame(wake,h.bridge.changes.value)
        val after = h.bridge.changes.value
        assertFalse(surface.observeOrdinaryCompleted(token,t,"当前请求","迟到"))
        assertSame(after,h.bridge.changes.value)
        assertEquals(AgentTimelineEvent.ORDINARY_FAILED,surface.conversationSnapshot(token)!!.entries.single().events.last())
        assertSame(surface,h.current(ai))
    }

    @Test fun preparationWakesExactlyOnceAndCannotBeReadFromAFormerForeground() {
        val h = Harness()
        val ai = h.open(AgentSessionActivityRole.ASSISTANT)
        val surface = h.current(ai)
        val token = h.token(surface)
        val tool = requireNotNull(surface.observeNoImageToolAccepted(token,AgentTimelineKind.THEME,"浅色模式"))
        assertNull(surface.activeLocalToolEntry(token,tool))
        val before = h.bridge.changes.value
        assertTrue(surface.beginLocalActionPreparation(token,tool))
        val changed = h.bridge.changes.value
        assertNotSame(before,changed)
        assertFalse(surface.beginLocalActionPreparation(token,tool))
        assertSame(changed,h.bridge.changes.value)
        val view = requireNotNull(surface.activeLocalToolEntry(token,tool))
        assertNull(view.userText)
        assertNull(view.userMessageId)
        assertEquals(AgentTimelineEvent.PREPARED,view.steps.last().event)
        assertSame(changed,h.bridge.changes.value)
        val other = h.create(AgentSessionActivityRole.OTHER)
        h.go(ai,other)
        assertNull(surface.activeLocalToolEntry(token,tool))
        assertFalse(surface.recordToolEvent(token,tool,AgentTimelineEvent.LOCAL_ACTION_STARTED))
        h.go(other,ai)
        val fresh = h.current(ai)
        assertNull(fresh.activeLocalToolEntry(token,tool))
        assertEquals(AgentTimelineEvent.CANCELLED_BEFORE_ATTEMPT,
            fresh.conversationSnapshot(token)!!.entries.single().events.last())
    }

    private class CameraScenario(val h: Harness = Harness()) {
        val ai = h.open(AgentSessionActivityRole.ASSISTANT)
        val source = h.current(ai)
        val token = h.token(source)
        val ticket = AgentCameraLaunchTicket()
        val owner = h.create(AgentSessionActivityRole.CAMERA)
        val target: AgentCameraTargetObservation
        init {
            val tool = requireNotNull(source.observeNoImageToolAccepted(token,AgentTimelineKind.CAMERA_RECIPE,"相机预设"))
            assertTrue(source.recordToolEvent(token,tool,AgentTimelineEvent.PREPARED))
            assertTrue(source.beginLocalActionPreparation(token,tool))
            assertTrue(source.recordToolEvent(token,tool,AgentTimelineEvent.LOCAL_ACTION_STARTED))
            assertTrue(source.recordCameraHandoffRequested(token,tool,ticket))
            h.go(ai,owner)
            target = requireNotNull(h.current(owner).claimCameraTarget(token,ticket,Any(),Any()))
        }
        fun current() = h.current(owner)
        fun proof() = requireNotNull(current().captureCameraWorkerReadProof(token,target))
        val binding = Any()
        val apply = Any()
        fun setup() {
            val surface = current()
            listOf(AgentTimelineEvent.CAMERA_BIND_ATTEMPT_STARTED,
                AgentTimelineEvent.CAMERA_LOOK_CONFIGURE_STARTED,
                AgentTimelineEvent.CAMERA_CAPABILITIES_OBSERVED).forEach {
                assertTrue(surface.recordCameraSetupStage(token,target,binding,null,it))
            }
            listOf(AgentTimelineEvent.CAMERA_CONTROL_RESET_STARTED,
                AgentTimelineEvent.CAMERA_ZOOM_APPLY_STARTED,
                AgentTimelineEvent.CAMERA_EV_APPLY_STARTED,
                AgentTimelineEvent.CAMERA_READBACK_WAITING).forEach {
                assertTrue(surface.recordCameraSetupStage(token,target,binding,apply,it))
            }
        }
    }

    @Test fun stagedCameraProjectionIsCurrentStepOnlyAndRejectsLateOrForeignProof() {
        val c = CameraScenario()
        val surface = c.current()
        val proof = c.proof()
        assertTrue(surface.observeCameraMounted(c.token,c.target))
        assertNull(surface.cameraRecipeEntry(c.token,c.target))
        val before = c.h.bridge.changes.value
        assertTrue(surface.recordCameraSetupStage(c.token,c.target,c.binding,null,
            AgentTimelineEvent.CAMERA_BIND_ATTEMPT_STARTED))
        val changed = c.h.bridge.changes.value
        assertNotSame(before,changed)
        val active = requireNotNull(surface.cameraRecipeEntry(c.token,c.target))
        assertEquals(c.target.entryId,active.id)
        assertNull(active.userText)
        assertNull(active.userMessageId)
        assertNull(active.assistantText)
        assertNull(surface.conversationSnapshot(c.token))
        assertNull(surface.cameraRecipeEntry(c.token,AgentCameraTargetObservation(c.target.entryId)))
        assertFalse(surface.recordCameraSetupStage(c.token,c.target,Any(),null,
            AgentTimelineEvent.CAMERA_LOOK_CONFIGURE_STARTED))
        assertSame(changed,c.h.bridge.changes.value)
        val other = c.h.open(AgentSessionActivityRole.OTHER)
        assertFalse(proof.isCurrent())
        assertNull(surface.cameraRecipeEntry(c.token,c.target))
        assertFalse(surface.recordCameraSetupStage(c.token,c.target,c.binding,null,
            AgentTimelineEvent.CAMERA_LOOK_CONFIGURE_STARTED))
        c.h.pause(other); c.h.stop(other); c.h.destroy(other)
        assertNull(c.current().cameraRecipeEntry(c.token,c.target))
    }

    @Test fun cameraWorkerProofIsMemoryOnlyOffMainAndActualNoticeChangeRevokesWithoutFlow() {
        val c = CameraScenario()
        val actual = AtomicReference(c.h.notice)
        c.h.overrideRead = { actual.get() }
        val surface = c.current()
        val proof = c.proof()
        assertSame(c.token,proof.conversation)
        assertSame(proof,c.proof())
        val observed = AtomicReference<Boolean>()
        val forbidden = AtomicReference<AgentCameraWorkerProof?>()
        val worker = Thread {
            observed.set(proof.isCurrent())
            forbidden.set(surface.captureCameraWorkerReadProof(c.token,c.target))
        }
        worker.start(); worker.join(5000)
        assertFalse(worker.isAlive)
        assertTrue(observed.get())
        assertNull(forbidden.get())
        val old = actual.get()
        actual.set(AgentSessionNotice(Any(),2))
        assertFalse(proof.isCurrent()) // no Main flow or lifecycle notification yet
        actual.set(old)
        assertFalse(proof.isCurrent()) // a revoked proof cannot be revived
        assertNull(surface.captureCameraWorkerReadProof(c.token,c.target))
    }

    @Test fun secondActualResumedActivityInvalidatesCameraWitnessAndReceipt() {
        val c = CameraScenario()
        val surface = c.current()
        val proof = c.proof()
        assertTrue(surface.observeCameraMounted(c.token,c.target))
        c.setup()
        assertTrue(surface.recordCameraTargetEvent(c.token,c.target,AgentTimelineEvent.CAMERA_SETTINGS_VERIFIED,c.binding,c.apply))
        val other = c.h.open(AgentSessionActivityRole.OTHER)
        assertFalse(proof.isCurrent())
        assertNull(c.h.bridge.foregroundSurface(c.owner))
        c.h.pause(other); c.h.stop(other); c.h.destroy(other)
        val fresh = c.current()
        assertNotSame(surface,fresh)
        assertNull(fresh.captureCameraWorkerReadProof(c.token,c.target))
        assertFalse(fresh.observeCameraMounted(c.token,c.target))
    }

    @Test fun initialPermissionStopAndResumeNeedsFreshProofForSameActualOwner() {
        val c = CameraScenario()
        val before = c.current()
        val old = c.proof()
        assertTrue(before.expectCameraPermissionPause(c.token,c.target))
        assertFalse(old.isCurrent())
        assertNull(before.captureCameraWorkerReadProof(c.token,c.target))
        c.h.pause(c.owner); c.h.stop(c.owner)
        c.h.now += 30_000
        c.h.start(c.owner); c.h.resume(c.owner)
        val after = c.current()
        assertNotSame(before,after)
        assertFalse(before.cameraPermissionReturned(c.token,c.target,true))
        assertNull(after.captureCameraWorkerReadProof(c.token,c.target))
        assertTrue(after.cameraPermissionReturned(c.token,c.target,true))
        assertFalse(after.cameraPermissionReturned(c.token,c.target,true))
        val proof = requireNotNull(after.captureCameraWorkerReadProof(c.token,c.target))
        assertNotSame(old,proof)
        assertTrue(proof.isCurrent())
        assertTrue(after.observeCameraMounted(c.token,c.target))
        assertTrue(after.closeCameraTarget(c.token,c.target))
        assertFalse(proof.isCurrent())
        assertNull(after.captureCameraWorkerReadProof(c.token,c.target))
    }

    @Test fun cameraPermissionCannotTransferThroughActualActivityDestroy() {
        val c = CameraScenario()
        val before = c.current()
        assertTrue(before.expectCameraPermissionPause(c.token,c.target))
        c.h.pause(c.owner); c.h.stop(c.owner); c.h.destroy(c.owner)
        // Even the synthetic reuse of the same external owner object has a new actual
        // registration epoch. The old target receipt never follows a new Activity.
        c.h.create(AgentSessionActivityRole.CAMERA,c.owner)
        c.h.start(c.owner); c.h.resume(c.owner)
        val after = c.current()
        assertFalse(after.cameraPermissionReturned(c.token,c.target,true))
        assertNull(after.captureCameraWorkerReadProof(c.token,c.target))
    }

    @Test fun cameraSaveReceiptSurvivesBackButOldSurfaceCannotConfirmUnknown() {
        val c = CameraScenario()
        val camera = c.current()
        val proof = c.proof()
        assertTrue(camera.observeCameraMounted(c.token,c.target))
        c.setup()
        assertTrue(camera.recordCameraTargetEvent(c.token,c.target,AgentTimelineEvent.CAMERA_SETTINGS_VERIFIED,c.binding,c.apply))
        val op = requireNotNull(camera.acceptCameraCapture(c.token,c.target,Any()))
        assertNull(camera.conversationSnapshot(c.token)) // never disclose whole history to Camera
        assertEquals(op.entryId,camera.cameraOperationEntry(c.token,c.target,op)!!.id)
        assertNull(camera.cameraOperationEntry(c.token,c.target,AgentCameraOperationObservation(op.entryId)))
        listOf(AgentTimelineEvent.CAMERA_CAPTURE_ATTEMPT_STARTED,AgentTimelineEvent.CAMERA_CAPTURE_PROCESSING,
            AgentTimelineEvent.CAMERA_CAPTURE_PREPARED,AgentTimelineEvent.CAMERA_SAVE_ATTEMPT_STARTED).forEach {
            assertTrue(camera.recordCameraOperationEvent(c.token,c.target,op,it))
        }
        assertEquals(AgentTimelineEvent.CAMERA_SAVE_ATTEMPT_STARTED,
            camera.cameraOperationEntry(c.token,c.target,op)!!.steps.last().event)
        c.h.go(c.owner,c.ai)
        assertFalse(proof.isCurrent())
        assertNull(camera.cameraOperationEntry(c.token,c.target,op))
        assertFalse(camera.recordCameraOperationEvent(c.token,c.target,op,AgentTimelineEvent.CAMERA_SAVE_VERIFIED))
        val returned = c.h.current(c.ai)
        assertSame(c.token,c.h.token(returned))
        val rows = returned.conversationSnapshot(c.token)!!.entries
        assertEquals(AgentTimelineEvent.CAMERA_SETTINGS_VERIFIED,rows.first().events.last())
        assertEquals(AgentTimelineEvent.CAMERA_SAVE_UNKNOWN,rows.last().events.last())
        assertTrue(MainAgentPresentation.ordinaryModelHistory(returned.conversationSnapshot(c.token)!!).isEmpty())
        assertNull(returned.cameraOperationEntry(c.token,c.target,op))
    }

    @Test fun newConversationExplicitlyRotatesTokenAndInvalidatesOldTurn() {
        val h = Harness()
        val ai = h.open(AgentSessionActivityRole.ASSISTANT)
        val surface = h.current(ai)
        val token = h.token(surface)
        h.complete(surface, token)
        val turn = requireNotNull(surface.observeOrdinaryStarted(token,"旧"))
        val next = requireNotNull(surface.newConversation(token))
        assertNotSame(token, next)
        assertSame(next, h.token(surface))
        assertNull(surface.conversationSnapshot(token))
        assertFalse(surface.observeOrdinaryCompleted(token, turn, "旧", "旧"))
        assertTrue(surface.conversationSnapshot(next)!!.messages.isEmpty())
    }

    @Test fun bridgePassesExactQuoteToCurrentAcceptedEntryAndRejectsOldForegroundSurface() {
        val h = Harness()
        val ai = h.open(AgentSessionActivityRole.ASSISTANT)
        val first = h.current(ai)
        val token = h.token(first)
        h.complete(first,token,"实际问题","实际回复")
        val snapshot = requireNotNull(first.conversationSnapshot(token))
        val row = snapshot.entries.single()
        val quote = requireNotNull(MainAgentPresentation.selectQuote(snapshot,row.id,row.messages[1].id,
            AgentSessionMessageRole.ASSISTANT,"实际回复"))
        h.pause(ai); h.resume(ai)
        val current = h.current(ai)
        assertNotSame(first,current)
        assertNull(first.observeOrdinaryStarted(token,"旧页不得发送",quote))
        val accepted = requireNotNull(current.observeOrdinaryStarted(token,"新实际请求",quote))
        val acceptedRow = current.conversationSnapshot(token)!!.entries.last()
        assertEquals(accepted.entryId,acceptedRow.id)
        assertEquals("新实际请求",acceptedRow.messages.single().text)
        assertEquals("实际回复",acceptedRow.quote?.text)
        assertFalse(current.acknowledgeOrdinary(token,"收到"))
        assertTrue(current.markOrdinaryAttemptStarted(token,accepted))
        assertTrue(current.observeOrdinaryCompleted(token,accepted,"新实际请求","真实新回复"))
        assertEquals(listOf("实际问题","实际回复","新实际请求","真实新回复"),
            MainAgentPresentation.ordinaryModelHistory(current.conversationSnapshot(token)!!).map { it.text })
    }

    @Test fun latestActualNoticeInvalidatesOldQuoteEvenBeforeWakeAndNoForeignHistoryRestored() {
        val h = Harness()
        val ai = h.open(AgentSessionActivityRole.ASSISTANT)
        val surface = h.current(ai)
        val token = h.token(surface)
        h.complete(surface,token,"旧身份问题","旧身份回复")
        val snapshot = requireNotNull(surface.conversationSnapshot(token))
        val row = snapshot.entries.single()
        val old = requireNotNull(MainAgentPresentation.selectQuote(snapshot,row.id,row.messages[0].id,
            AgentSessionMessageRole.USER,"旧身份问题"))
        h.nextNotice(2)
        assertNull(surface.observeOrdinaryStarted(token,"旧引用",old))
        val current = h.current(ai)
        val newToken = h.token(current)
        assertNotSame(token,newToken)
        assertNull(current.observeOrdinaryStarted(newToken,"不能跨身份",old))
        assertTrue(current.conversationSnapshot(newToken)!!.entries.isEmpty())
        h.complete(current,newToken,"新身份问题","新身份普通回复")
        assertNull(current.conversationSnapshot(newToken)!!.entries.single().quote)
    }
}
