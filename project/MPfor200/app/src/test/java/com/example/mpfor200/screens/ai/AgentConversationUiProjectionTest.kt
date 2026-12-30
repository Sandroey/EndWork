package com.example.mpfor200.screens.ai

import com.example.mpfor200.agent.session.*
import org.junit.Assert.*
import org.junit.Test

class AgentConversationUiProjectionTest {
    private class Fixture {
        val core=MainAgentSession { 1_000L }
        val notice=AgentSessionNotice(Any(),1)
        val activity=requireNotNull(core.registerActivity(AgentSessionActivityRole.ASSISTANT))
        val surface=Any()
        val token: AgentConversationToken
        init {
            assertTrue(core.observeNotice(notice))
            assertTrue(core.activityStarted(activity))
            assertTrue(core.activityResumed(activity))
            token=requireNotNull(core.conversationToken(activity,notice))
        }
        fun snapshot()=requireNotNull(core.conversationSnapshot(activity,notice,token))
        fun begin(user:String)=requireNotNull(core.observeOrdinaryStarted(activity,notice,token,user))
        fun start(o:AgentOrdinaryTurnObservation)=assertTrue(core.markOrdinaryAttemptStarted(activity,notice,token,o))
        fun complete(o:AgentOrdinaryTurnObservation,user:String,reply:String)=
            assertTrue(core.observeOrdinaryCompleted(activity,notice,token,o,user,reply))
        fun rows(live:AgentLiveOrdinaryRow?=null,current:Any?=surface)=
            AgentConversationUiProjection.rows(snapshot(),token,current,live)
    }
    @Test fun acceptedStreamingAndTerminalAreOneStableCurrentRow() {
        val f=Fixture(); val o=f.begin("question"); val accepted=f.rows().single()
        f.start(o)
        val stream=AgentLiveOrdinaryRow(f.token,f.surface,o.entryId,DotChatTurn("question","partial"),"part")
        val running=f.rows(stream).single()
        assertEquals(accepted.key(1),running.key(1))
        assertEquals("part",running.displayReply)
        assertEquals("question",running.entry.userText)
        assertNull(running.entry.assistantText)
        f.complete(o,"question","final")
        val final=AgentLiveOrdinaryRow(f.token,f.surface,o.entryId,DotChatTurn("question","final"),"fin")
        val done=f.rows(final).single()
        assertEquals(accepted.key(1),done.key(1))
        assertEquals("final",done.entry.assistantText)
        assertEquals("fin",done.displayReply)
        assertNull(f.rows(stream).single().liveTurn)
    }
    @Test fun historicalOrDifferentSurfaceNeverReplaysRichPresentation() {
        val f=Fixture(); val o=f.begin("q"); f.start(o); f.complete(o,"q","answer")
        val live=AgentLiveOrdinaryRow(f.token,f.surface,o.entryId,DotChatTurn("q","answer"),null)
        assertNotNull(f.rows(live).single().liveTurn)
        assertNull(f.rows(live,Any()).single().liveTurn)
        assertNull(f.rows(live,null).single().liveTurn)
        assertEquals("answer",f.rows(live,Any()).single().entry.assistantText)
        assertTrue(AgentConversationUiProjection.rows(f.snapshot(),AgentConversationToken(),f.surface,live).isEmpty())
    }
    @Test fun wholeEntryEvictionDoesNotRenumberSurvivingStableKeysAndModelIsActual() {
        val f=Fixture()
        repeat(24){ val u="q"+it; val o=f.begin(u); f.start(o); f.complete(o,u,"actual") }
        val keys=f.rows().map { it.key(1) }
        val o=f.begin("new"); f.start(o); f.complete(o,"new","response")
        val now=f.rows()
        assertEquals(keys.drop(1),now.dropLast(1).map { it.key(1) })
        assertEquals(listOf("new","response"),MainAgentPresentation.ordinaryModelHistory(f.snapshot()).takeLast(2).map { it.text })
    }
    @Test fun protectedAndPreparedRowsCannotGainOrdinaryRawMetadata() {
        val f=Fixture()
        val privateOp=requireNotNull(f.core.observeProtectedToolAccepted(f.activity,f.notice,f.token,AgentTimelineKind.PRIVACY_NOTICE))
        assertTrue(f.core.recordToolEvent(f.activity,f.notice,f.token,privateOp,AgentTimelineEvent.PRIVACY_NOT_SENT))
        val fake=AgentLiveOrdinaryRow(f.token,f.surface,privateOp.entryId,
            DotChatTurn("secret","fake"),"fake")
        assertNull(f.rows(fake).single().liveTurn)
        assertTrue(MainAgentPresentation.ordinaryModelHistory(f.snapshot()).isEmpty())
        val prepared=requireNotNull(f.core.observeNoImageToolAccepted(f.activity,f.notice,f.token,AgentTimelineKind.CAMERA_RECIPE,"camera"))
        assertTrue(f.core.recordToolEvent(f.activity,f.notice,f.token,prepared,AgentTimelineEvent.PREPARED))
        assertNull(f.rows(AgentLiveOrdinaryRow(f.token,f.surface,prepared.entryId,DotChatTurn("camera","invented"),null)).last().liveTurn)
    }
    @Test fun visibleOnlyRichOrLocalExplanationRetainsSameRowButNeverEntersModelHistory() {
        val f=Fixture();val o=f.begin("local question");f.start(o)
        val liveReply="Safe local explanation; no location requested."
        assertTrue(f.core.observeOrdinaryVisibleOnly(f.activity,f.notice,f.token,o,"local question",liveReply))
        val turn=DotChatTurn("local question",liveReply,actions=listOf(
            com.example.mpfor200.server.AiChatAction(target="camera",label="Open")))
        val live=AgentLiveOrdinaryRow(f.token,f.surface,o.entryId,turn,null)
        val current=f.rows(live).single()
        assertEquals(AgentTimelineStage.RESULT_REPORTED,current.entry.stage)
        assertEquals(o.entryId,current.entry.id)
        assertSame(turn,current.liveTurn)
        assertEquals(liveReply,f.rows(live,Any()).single().entry.assistantText)
        assertNull(f.rows(live,Any()).single().liveTurn)
        assertTrue(MainAgentPresentation.ordinaryModelHistory(f.snapshot()).isEmpty())
    }
    @Test fun serverCameraPrepareCannotClaimOrCarryPresetParameters() {
        val api=com.example.mpfor200.server.AiChatAction(type="prepare",target="camera",
            label="preset applied",subtitle="3 seconds",extra="night")
        val generic=api.copy(type="navigate",extra="portrait")
        val other=api.copy(target="map")
        val sanitized=AgentConversationUiProjection.honestServerActions(listOf(api,generic,other))
        for(action in sanitized.take(2)) {
            assertEquals("navigate",action.type)
            assertEquals("camera",action.target)
            assertEquals("",action.extra)
            assertEquals("打开普通相机（未应用参数）",action.label)
            assertFalse(action.subtitle.contains("3 seconds"))
        }
        assertSame(other,sanitized.last())
    }
    @Test fun staleOrWrongUserOrWrongFinalCannotSubstituteActualReceipt() {
        val f=Fixture();val o=f.begin("real");f.start(o);f.complete(o,"real","actual")
        for(turn in listOf(DotChatTurn("wrong","actual"),DotChatTurn("real","wrong"))) {
            val row=f.rows(AgentLiveOrdinaryRow(f.token,f.surface,o.entryId,turn,"wrong")).single()
            assertNull(row.liveTurn)
            assertEquals("actual",row.entry.assistantText)
        }
    }
}
