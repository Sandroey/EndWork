package com.example.mpfor200.agent.session

import com.example.mpfor200.agent.photography.AgentCameraLaunchTicket
import org.junit.Assert.*
import org.junit.Test

class MainAgentPresentationTest {
    private class Scenario {
        val main=MainAgentSession { 1_000L }
        var notice=AgentSessionNotice(Any(),1)
        val ai=requireNotNull(main.registerActivity(AgentSessionActivityRole.ASSISTANT))
        var token:AgentConversationToken
        init {
            assertTrue(main.observeNotice(notice))
            assertTrue(main.activityStarted(ai))
            assertTrue(main.activityResumed(ai))
            token=requireNotNull(main.conversationToken(ai,notice))
        }
        fun snapshot()=requireNotNull(main.conversationSnapshot(ai,notice,token))
        fun visible()=MainAgentPresentation.visibleEntries(snapshot())
        fun history()=MainAgentPresentation.ordinaryModelHistory(snapshot())
        fun ordinary(user:String,reply:String) {
            val turn=requireNotNull(main.observeOrdinaryStarted(ai,notice,token,user))
            assertTrue(main.markOrdinaryAttemptStarted(ai,notice,token,turn))
            assertTrue(main.observeOrdinaryCompleted(ai,notice,token,turn,user,reply))
        }
        fun local(kind:AgentTimelineKind,raw:String,event:AgentTimelineEvent): AgentToolObservation {
            val op=requireNotNull(main.observeNoImageToolAccepted(ai,notice,token,kind,raw))
            assertTrue(main.recordToolEvent(ai,notice,token,op,event))
            return op
        }
        fun redactedTool(kind:AgentTimelineKind,events:List<AgentTimelineEvent>): AgentToolObservation {
            val op=requireNotNull(main.observeProtectedToolAccepted(ai,notice,token,kind))
            events.forEach { assertTrue(main.recordToolEvent(ai,notice,token,op,it)) }
            return op
        }
    }

    @Test fun ordinaryUserVisibleAtAcceptanceAndRealAssistantCompletesSameStableRow() {
        val s=Scenario()
        val turn=requireNotNull(s.main.observeOrdinaryStarted(s.ai,s.notice,s.token,"南京在哪里拍照？"))
        val accepted=s.visible().single()
        assertEquals(turn.entryId,accepted.id)
        assertEquals(accepted.id,accepted.userMessageId)
        assertEquals("南京在哪里拍照？",accepted.userText)
        assertNull(accepted.assistantText)
        assertNull(accepted.assistantMessageId)
        assertEquals(listOf(AgentTimelineEvent.ACCEPTED),accepted.steps.map { it.event })
        assertTrue(s.history().isEmpty())
        assertTrue(s.main.markOrdinaryAttemptStarted(s.ai,s.notice,s.token,turn))
        assertTrue(s.history().isEmpty())
        assertTrue(s.main.observeOrdinaryCompleted(s.ai,s.notice,s.token,turn,"南京在哪里拍照？","真实普通回复"))
        val settled=s.visible().single()
        assertEquals(accepted.id,settled.id)
        assertEquals(accepted.userMessageId,settled.userMessageId)
        assertNotNull(settled.assistantMessageId)
        assertEquals("真实普通回复",settled.assistantText)
        assertEquals(AgentTimelineStage.COMPLETED,settled.stage)
        assertNull(accepted.assistantText) // previous snapshot stays immutable
    }

    @Test fun modelHistoryContainsOnlyActualCompletedOrdinaryPairsInOrder() {
        val s=Scenario()
        assertNotNull(s.main.claimColdGreeting(s.ai,s.notice,s.token))
        s.ordinary("第一个问题","第一个实际答复")
        s.local(AgentTimelineKind.THEME,"我想用浅色模式",AgentTimelineEvent.THEME_LIGHT_ALREADY_SET)
        s.redactedTool(AgentTimelineKind.PRIVACY_NOTICE,listOf(AgentTimelineEvent.PRIVACY_NOT_SENT))
        s.redactedTool(AgentTimelineKind.SELECTED_TEXT,listOf(AgentTimelineEvent.Q_EXECUTION_STARTED,AgentTimelineEvent.Q_TEXT_RETURNED))
        s.redactedTool(AgentTimelineKind.CLOUD_REFINE,listOf(AgentTimelineEvent.Q_EXECUTION_STARTED,AgentTimelineEvent.Q_IMAGE_RESULT_REPORTED))
        s.ordinary("第二个问题","第二个实际答复")
        val pending=requireNotNull(s.main.observeOrdinaryStarted(s.ai,s.notice,s.token,"未完成"))
        assertTrue(s.main.markOrdinaryAttemptStarted(s.ai,s.notice,s.token,pending))
        assertTrue(s.main.observeOrdinaryFailed(s.ai,s.notice,s.token,pending))
        val model=s.history()
        assertEquals(listOf("第一个问题","第一个实际答复","第二个问题","第二个实际答复"),model.map { it.text })
        assertEquals(listOf(AgentSessionMessageRole.USER,AgentSessionMessageRole.ASSISTANT,
            AgentSessionMessageRole.USER,AgentSessionMessageRole.ASSISTANT),model.map { it.role })
        assertEquals(8,s.visible().size)
    }

    @Test fun preparedAndHandoffRowsDoNotClaimTargetExecution() {
        val s=Scenario()
        val op=s.local(AgentTimelineKind.CAMERA_RECIPE,"想去南京拍照，喜欢尼康风格",AgentTimelineEvent.PREPARED)
        val prepared=s.visible().single()
        assertEquals(AgentTimelineStage.PREPARED,prepared.stage)
        assertTrue(prepared.steps.last().text.contains("尚未执行"))
        assertTrue(s.main.recordToolEvent(s.ai,s.notice,s.token,op,AgentTimelineEvent.LOCAL_ACTION_STARTED))
        assertTrue(s.main.recordToolEvent(s.ai,s.notice,s.token,op,AgentTimelineEvent.HANDOFF_REQUESTED))
        val sent=s.visible().single()
        assertEquals(prepared.id,sent.id)
        assertEquals(AgentTimelineStage.HANDOFF_REQUESTED,sent.stage)
        assertTrue(sent.steps.last().text.contains("尚未核实"))
        assertTrue(s.history().isEmpty())
    }

    @Test fun actualCloudStatusIsRedactedAndNotClaimedViewedSavedOrFree() {
        val s=Scenario()
        s.redactedTool(AgentTimelineKind.CLOUD_REFINE,listOf(AgentTimelineEvent.Q_EXECUTION_STARTED,
            AgentTimelineEvent.Q_IMAGE_RESULT_REPORTED))
        s.redactedTool(AgentTimelineKind.CLOUD_REFINE,listOf(AgentTimelineEvent.Q_EXECUTION_STARTED,
            AgentTimelineEvent.Q_UPLOAD_ACCEPTED_EDIT_UNKNOWN))
        val rows=s.visible()
        assertTrue(rows.all { it.userText!!.contains("不保留原指令或照片") && it.assistantText == null })
        assertEquals(AgentTimelineStage.RESULT_REPORTED,rows[0].stage)
        assertTrue(rows[0].steps.last().text.contains("尚未核实查看或保存"))
        assertEquals(AgentTimelineStage.UNKNOWN_POSSIBLE_SEND,rows[1].stage)
        assertTrue(rows[1].steps.last().text.contains("可能产生费用"))
        assertTrue(rows[1].steps.last().text.contains("不会自动重试"))
        assertTrue(s.history().isEmpty())
    }

    @Test fun cancelledBeforeAttemptAndInterruptedAfterStartRemainDifferentVisibleFacts() {
        val s=Scenario()
        val first=requireNotNull(s.main.observeOrdinaryStarted(s.ai,s.notice,s.token,"尚未开始"))
        assertTrue(s.main.cancelOrdinaryObservation(s.ai,s.notice,s.token,first))
        val second=requireNotNull(s.main.observeOrdinaryStarted(s.ai,s.notice,s.token,"可能发送"))
        assertTrue(s.main.markOrdinaryAttemptStarted(s.ai,s.notice,s.token,second))
        assertTrue(s.main.cancelOrdinaryObservation(s.ai,s.notice,s.token,second))
        val rows=s.visible()
        assertEquals(listOf(AgentTimelineStage.CANCELLED,AgentTimelineStage.UNKNOWN_POSSIBLE_SEND),rows.map { it.stage })
        assertTrue(rows[0].steps.last().text.contains("未开始"))
        assertTrue(rows[1].steps.last().text.contains("可能已发送"))
        assertNull(rows[0].assistantText)
        assertNull(rows[1].assistantText)
        assertTrue(s.history().isEmpty())
    }

    @Test fun projectionRejectsMalformedOrNonOrdinaryPairsEvenWithCompletedStatus() {
        val goodUser=AgentSessionMessage(1,AgentSessionMessageRole.USER,AgentSessionMessageOrigin.ORDINARY,"u")
        val goodAssistant=AgentSessionMessage(2,AgentSessionMessageRole.ASSISTANT,AgentSessionMessageOrigin.ORDINARY,"a")
        val tool=AgentSessionMessage(3,AgentSessionMessageRole.USER,AgentSessionMessageOrigin.TOOL_COMMAND,"tool")
        val events=listOf(AgentTimelineEvent.ACCEPTED,AgentTimelineEvent.ORDINARY_ATTEMPT_STARTED,AgentTimelineEvent.ORDINARY_COMPLETED)
        val invalid=listOf(
            AgentTimelineEntry(1,AgentTimelineKind.THEME,listOf(goodUser,goodAssistant),events),
            AgentTimelineEntry(2,AgentTimelineKind.ORDINARY,listOf(tool,goodAssistant),events),
            AgentTimelineEntry(3,AgentTimelineKind.ORDINARY,listOf(goodAssistant,goodUser),events),
            AgentTimelineEntry(4,AgentTimelineKind.ORDINARY,listOf(goodUser,goodAssistant),listOf(AgentTimelineEvent.ORDINARY_COMPLETED)),
            AgentTimelineEntry(5,AgentTimelineKind.ORDINARY,listOf(goodUser),events))
        assertTrue(MainAgentPresentation.ordinaryModelHistory(AgentConversationSnapshot(AgentConversationToken(),invalid)).isEmpty())
    }

    @Test fun presentationAndHistoryAreImmutableAndDoNotExposeTextInDebugStrings() {
        val s=Scenario()
        s.ordinary("private ordinary text","private ordinary reply")
        val rows=s.visible()
        val history=s.history()
        assertFalse(rows.single().toString().contains("private"))
        assertFalse(history.first().toString().contains("private"))
        try { (rows as MutableList<AgentVisibleTimelineEntry>).clear(); fail("Immutable rows required") }
        catch (_: UnsupportedOperationException) { }
        try { (rows.single().steps as MutableList<AgentVisibleTimelineStep>).clear(); fail("Immutable steps required") }
        catch (_: UnsupportedOperationException) { }
        try { (history as MutableList<AgentOrdinaryModelMessage>).clear(); fail("Immutable model history required") }
        catch (_: UnsupportedOperationException) { }
        assertEquals(1,s.visible().size)
        assertEquals(2,s.history().size)
    }

    @Test fun waitingAndPromotedRowsKeepStableIdentityAndOnlyActualCompletedPairsReachHistory() {
        val s = Scenario()
        val a = requireNotNull(s.main.observeOrdinaryStarted(s.ai,s.notice,s.token,"当前用户"))
        assertTrue(s.main.markOrdinaryAttemptStarted(s.ai,s.notice,s.token,a))
        val q = requireNotNull(s.main.enqueueOrdinary(s.ai,s.notice,s.token,"等待用户"))
        val before = s.visible().last()
        assertEquals(q.entryId,before.id)
        assertEquals("等待用户",before.userText)
        assertNull(before.assistantText)
        assertEquals("排队等待，尚未发送",before.steps.single().text)
        assertTrue(s.history().isEmpty())
        assertTrue(s.main.observeOrdinaryCompleted(s.ai,s.notice,s.token,a,"当前用户","第一回复"))
        val promoted = requireNotNull(s.main.promoteQueuedOrdinary(s.ai,s.notice,s.token,q,"等待用户"))
        assertEquals(before.userMessageId,s.visible().last().userMessageId)
        assertEquals(before.id,promoted.entryId)
        assertEquals(listOf("当前用户","第一回复"),s.history().map { it.text })
        assertTrue(s.main.markOrdinaryAttemptStarted(s.ai,s.notice,s.token,promoted))
        assertTrue(s.main.observeOrdinaryCompleted(s.ai,s.notice,s.token,promoted,"等待用户","第二回复"))
        assertEquals(listOf("当前用户","第一回复","等待用户","第二回复"),s.history().map { it.text })
        assertEquals("排队等待，尚未发送",before.steps.single().text)
    }

    @Test fun queueUnsentAndAckHaveExplicitReadOnlyLabelsNoAssistantOrModelPair() {
        val s = Scenario()
        val a = requireNotNull(s.main.observeOrdinaryStarted(s.ai,s.notice,s.token,"当前"))
        assertTrue(s.main.markOrdinaryAttemptStarted(s.ai,s.notice,s.token,a))
        assertNotNull(s.main.enqueueOrdinary(s.ai,s.notice,s.token,"等待"))
        assertTrue(s.main.observeOrdinaryFailed(s.ai,s.notice,s.token,a))
        val waiting = s.visible().last()
        assertEquals(AgentTimelineStage.NOT_SENT,waiting.stage)
        assertTrue(waiting.steps.last().text.contains("未发送"))
        assertNull(waiting.assistantText)
        s.ordinary("下一问题","真实答复。")
        assertTrue(s.main.acknowledgeOrdinary(s.ai,s.notice,s.token,"收到"))
        val ack = s.visible().last()
        assertEquals(AgentTimelineKind.ACKNOWLEDGEMENT,ack.kind)
        assertEquals("收到",ack.userText)
        assertEquals("已读",ack.steps.single().text)
        assertNull(ack.assistantText)
        assertEquals(listOf("下一问题","真实答复。"),s.history().map { it.text })
    }

    @Test fun visibleOnlyLocalExplanationRemainsVisibleButNeverOutboundHistory() {
        val s = Scenario()
        s.ordinary("普通问题","普通回复")
        val turn = requireNotNull(s.main.observeOrdinaryStarted(s.ai,s.notice,s.token,"寻找附近地点"))
        assertTrue(s.main.markOrdinaryAttemptStarted(s.ai,s.notice,s.token,turn))
        assertTrue(s.main.observeOrdinaryVisibleOnly(s.ai,s.notice,s.token,turn,"寻找附近地点","请明确城市，不读取定位"))
        val row = s.visible().last()
        assertEquals(AgentTimelineStage.RESULT_REPORTED,row.stage)
        assertEquals("请明确城市，不读取定位",row.assistantText)
        assertTrue(row.steps.last().text.contains("不自动进入普通模型上下文"))
        assertEquals(listOf("普通问题","普通回复"),s.history().map { it.text })
    }

    @Test fun cameraActualMountedSettingsAndUnknownSaveHaveDistinctRedactedLabels() {
        val s = Scenario()
        s.ordinary("普通问题","普通答复")
        val command = s.local(AgentTimelineKind.CAMERA_RECIPE,"索尼黑卡风格拍照",AgentTimelineEvent.PREPARED)
        assertTrue(s.main.recordToolEvent(s.ai,s.notice,s.token,command,AgentTimelineEvent.LOCAL_ACTION_STARTED))
        val ticket = AgentCameraLaunchTicket()
        assertTrue(s.main.recordCameraHandoffRequested(s.ai,s.notice,s.token,command,ticket))
        val before = s.visible().last()
        assertTrue(before.steps.last().text.contains("尚未核实"))
        val camera = requireNotNull(s.main.registerActivity(AgentSessionActivityRole.CAMERA))
        assertTrue(s.main.activityStarted(camera))
        assertTrue(s.main.activityPaused(s.ai))
        assertTrue(s.main.activityResumed(camera))
        val target = requireNotNull(s.main.claimCameraTarget(camera,s.notice,s.token,ticket,Any(),Any()))
        assertTrue(s.main.observeCameraMounted(camera,s.notice,s.token,target))
        val binding = Any()
        val apply = Any()
        val initial = listOf(AgentTimelineEvent.CAMERA_BIND_ATTEMPT_STARTED,
            AgentTimelineEvent.CAMERA_LOOK_CONFIGURE_STARTED,
            AgentTimelineEvent.CAMERA_CAPABILITIES_OBSERVED)
        initial.forEach { assertTrue(s.main.recordCameraSetupStage(camera,s.notice,s.token,target,binding,null,it)) }
        listOf(AgentTimelineEvent.CAMERA_CONTROL_RESET_STARTED,
            AgentTimelineEvent.CAMERA_ZOOM_APPLY_STARTED,AgentTimelineEvent.CAMERA_EV_APPLY_STARTED,
            AgentTimelineEvent.CAMERA_READBACK_WAITING).forEach {
            assertTrue(s.main.recordCameraSetupStage(camera,s.notice,s.token,target,binding,apply,it))
        }
        assertTrue(s.main.recordCameraTargetEvent(camera,s.notice,s.token,target,
            AgentTimelineEvent.CAMERA_SETTINGS_VERIFIED,binding,apply))
        val operation = requireNotNull(s.main.acceptCameraCapture(camera,s.notice,s.token,target,Any()))
        listOf(AgentTimelineEvent.CAMERA_CAPTURE_ATTEMPT_STARTED,AgentTimelineEvent.CAMERA_CAPTURE_PROCESSING,
            AgentTimelineEvent.CAMERA_CAPTURE_PREPARED,AgentTimelineEvent.CAMERA_SAVE_ATTEMPT_STARTED,
            AgentTimelineEvent.CAMERA_SAVE_UNKNOWN).forEach {
            assertTrue(s.main.recordCameraOperationEvent(camera,s.notice,s.token,target,operation,it))
        }
        assertTrue(s.main.activityPaused(camera))
        assertTrue(s.main.activityResumed(s.ai))
        val rows = s.visible()
        assertEquals(before.id,rows[1].id)
        assertTrue(rows[1].steps.last().text.contains("未自动拍摄"))
        assertEquals(operation.entryId,rows[2].id)
        assertTrue(rows[2].steps.last().text.contains("可能已经保存"))
        assertFalse(rows[2].steps.last().text.contains("已核实"))
        assertEquals(listOf("普通问题","普通答复"),s.history().map { it.text })
        assertEquals(AgentTimelineStage.HANDOFF_REQUESTED,before.stage)
    }

    @Test fun preparationAndCameraSetupLabelsDoNotClaimEffectsOrLeakUserCommand() {
        val s = Scenario()
        val command = s.local(AgentTimelineKind.CAMERA_RECIPE,"仅当前用户的真实摄影命令",AgentTimelineEvent.PREPARED)
        assertTrue(s.main.beginLocalActionPreparation(s.ai,s.notice,s.token,command))
        val preparing = MainAgentPresentation.visibleEntry(
            requireNotNull(s.main.activeLocalToolEntry(s.ai,s.notice,s.token,command)))
        assertEquals(AgentTimelineStage.PREPARED,preparing.stage)
        assertTrue(preparing.steps.last().text.contains("尚未执行"))
        assertNull(preparing.userMessageId)
        assertNull(preparing.userText)
        assertTrue(s.main.recordToolEvent(s.ai,s.notice,s.token,command,AgentTimelineEvent.LOCAL_ACTION_STARTED))
        val ticket = AgentCameraLaunchTicket()
        assertTrue(s.main.recordCameraHandoffRequested(s.ai,s.notice,s.token,command,ticket))
        val camera = requireNotNull(s.main.registerActivity(AgentSessionActivityRole.CAMERA))
        assertTrue(s.main.activityStarted(camera))
        assertTrue(s.main.activityPaused(s.ai))
        assertTrue(s.main.activityResumed(camera))
        val target = requireNotNull(s.main.claimCameraTarget(camera,s.notice,s.token,ticket,Any(),Any()))
        assertTrue(s.main.observeCameraMounted(camera,s.notice,s.token,target))
        val binding = Any()
        assertTrue(s.main.recordCameraSetupStage(camera,s.notice,s.token,target,binding,null,
            AgentTimelineEvent.CAMERA_BIND_ATTEMPT_STARTED))
        val bindingView = MainAgentPresentation.visibleEntry(
            requireNotNull(s.main.cameraRecipeEntry(camera,s.notice,s.token,target)))
        assertEquals(command.entryId,bindingView.id)
        assertNull(bindingView.userText)
        assertNull(bindingView.assistantText)
        assertEquals(AgentTimelineStage.ATTEMPT_STARTED,bindingView.stage)
        assertTrue(bindingView.steps.last().text.contains("正在"))
        assertFalse(bindingView.steps.last().text.contains("已核实"))
        assertTrue(s.main.recordCameraSetupStage(camera,s.notice,s.token,target,binding,null,
            AgentTimelineEvent.CAMERA_LOOK_CONFIGURE_STARTED))
        assertTrue(s.main.recordCameraSetupStage(camera,s.notice,s.token,target,binding,null,
            AgentTimelineEvent.CAMERA_CAPABILITIES_OBSERVED))
        assertTrue(s.main.recordCameraSetupStage(camera,s.notice,s.token,target,binding,null,
            AgentTimelineEvent.CAMERA_ADJUSTMENT_REQUIRED))
        assertNull(s.main.cameraRecipeEntry(camera,s.notice,s.token,target))
        assertTrue(s.main.activityPaused(camera))
        assertTrue(s.main.activityResumed(s.ai))
        val last = s.visible().last()
        assertEquals("仅当前用户的真实摄影命令",last.userText)
        assertTrue(last.steps.any { it.event == AgentTimelineEvent.CAMERA_ADJUSTMENT_REQUIRED &&
            it.text.contains("需你确认") })
        assertEquals(AgentTimelineEvent.LOCAL_OUTCOME_UNKNOWN,last.steps.last().event)
        assertTrue(s.history().isEmpty())
    }

    @Test fun conversationReplacedByActualNoticeCannotProvidePreviousModelOrVisibleHistory() {
        val s=Scenario()
        s.ordinary("旧身份问题","旧身份回复")
        s.local(AgentTimelineKind.THEME,"深色模式",AgentTimelineEvent.THEME_DARK_ALREADY_SET)
        val old=s.token
        s.notice=AgentSessionNotice(Any(),2)
        assertTrue(s.main.observeNotice(s.notice))
        assertNull(s.main.conversationSnapshot(s.ai,s.notice,old))
        s.token=requireNotNull(s.main.conversationToken(s.ai,s.notice))
        assertNotSame(old,s.token)
        assertTrue(s.visible().isEmpty())
        assertTrue(s.history().isEmpty())
    }

    @Test fun exactLongPressSelectionRequiresFullCompletedPlainTextAndMatchingStableIdsRole() {
        val s = Scenario()
        s.ordinary("相机怎么用","完整答复请参考光线与构图")
        val snapshot = s.snapshot()
        val row = s.visible().single()
        val user = requireNotNull(MainAgentPresentation.selectQuote(snapshot,row.id,requireNotNull(row.userMessageId),
            AgentSessionMessageRole.USER,"相机怎么用"))
        val reply = requireNotNull(MainAgentPresentation.selectQuote(snapshot,row.id,requireNotNull(row.assistantMessageId),
            AgentSessionMessageRole.ASSISTANT,"完整答复请参考光线与构图"))
        assertSame(snapshot.token,user.token)
        assertEquals(row.id,reply.quote.sourceEntryId)
        assertEquals(requireNotNull(row.assistantMessageId),reply.quote.sourceMessageId)
        assertEquals(AgentSessionMessageRole.ASSISTANT,reply.quote.role)
        assertTrue(MainAgentPresentation.quoteCurrent(snapshot,reply))
        assertNull(MainAgentPresentation.selectQuote(snapshot,row.id,reply.quote.sourceMessageId,
            AgentSessionMessageRole.ASSISTANT,"完整答复"))
        assertNull(MainAgentPresentation.selectQuote(snapshot,row.id,reply.quote.sourceMessageId,
            AgentSessionMessageRole.USER,reply.quote.text))
        assertNull(MainAgentPresentation.selectQuote(snapshot,row.id+9,reply.quote.sourceMessageId,
            AgentSessionMessageRole.ASSISTANT,reply.quote.text))
        assertNull(MainAgentPresentation.selectQuote(snapshot,row.id,reply.quote.sourceMessageId+9,
            AgentSessionMessageRole.ASSISTANT,reply.quote.text))
        assertFalse(MainAgentPresentation.quoteCurrent(AgentConversationSnapshot(AgentConversationToken(),snapshot.entries),reply))
        assertFalse(reply.toString().contains(reply.quote.text))
        assertFalse(reply.quote.toString().contains(reply.quote.text))
    }

    @Test fun quoteRefusesPartialStatusRichProtectedAndOtherNonCanonicalRows() {
        val s = Scenario()
        assertNotNull(s.main.claimColdGreeting(s.ai,s.notice,s.token))
        s.local(AgentTimelineKind.THEME,"浅色模式",AgentTimelineEvent.THEME_LIGHT_ALREADY_SET)
        s.redactedTool(AgentTimelineKind.SELECTED_TEXT,listOf(AgentTimelineEvent.Q_EXECUTION_STARTED,AgentTimelineEvent.Q_TEXT_RETURNED))
        val rich = requireNotNull(s.main.observeOrdinaryStarted(s.ai,s.notice,s.token,"本地说明"))
        assertTrue(s.main.markOrdinaryAttemptStarted(s.ai,s.notice,s.token,rich))
        assertTrue(s.main.observeOrdinaryVisibleOnly(s.ai,s.notice,s.token,rich,"本地说明","可见而非普通模型答复"))
        val pending = requireNotNull(s.main.observeOrdinaryStarted(s.ai,s.notice,s.token,"尚未完成"))
        assertTrue(s.main.markOrdinaryAttemptStarted(s.ai,s.notice,s.token,pending))
        val waiting = requireNotNull(s.main.enqueueOrdinary(s.ai,s.notice,s.token,"等待"))
        val snapshot = s.snapshot()
        snapshot.entries.forEach { row -> row.messages.forEach { message ->
            assertNull(MainAgentPresentation.selectQuote(snapshot,row.id,message.id,message.role,message.text))
        } }
        assertTrue(snapshot.entries.any { it.id == waiting.entryId })
    }

    @Test fun quoteBoundAndMalformedUtf16DuplicateIdsAreRejectedWithoutTruncation() {
        fun pair(text:String): AgentConversationSnapshot {
            val user = AgentSessionMessage(1,AgentSessionMessageRole.USER,AgentSessionMessageOrigin.ORDINARY,"问题")
            val assistant = AgentSessionMessage(2,AgentSessionMessageRole.ASSISTANT,AgentSessionMessageOrigin.ORDINARY,text)
            return AgentConversationSnapshot(AgentConversationToken(),listOf(AgentTimelineEntry(1,AgentTimelineKind.ORDINARY,
                listOf(user,assistant),listOf(AgentTimelineEvent.ACCEPTED,AgentTimelineEvent.ORDINARY_ATTEMPT_STARTED,
                    AgentTimelineEvent.ORDINARY_COMPLETED))))
        }
        val exact = "甲".repeat(MAX_AGENT_QUOTE_CHARS)
        assertEquals(exact,MainAgentPresentation.selectQuote(pair(exact),1,2,AgentSessionMessageRole.ASSISTANT,exact)?.quote?.text)
        for (text in listOf(exact+"乙"," ",String(charArrayOf(0xD800.toChar())),String(charArrayOf(0.toChar())))) {
            assertNull(MainAgentPresentation.selectQuote(pair(text),1,2,AgentSessionMessageRole.ASSISTANT,text))
        }
        val snapshot = pair("原文")
        assertNull(MainAgentPresentation.selectQuote(AgentConversationSnapshot(snapshot.token,snapshot.entries+snapshot.entries),
            1,2,AgentSessionMessageRole.ASSISTANT,"原文"))
    }

    @Test fun acceptedQuoteVisibleOnlyAsMetadataNotAsSyntheticMessagesOrHistory() {
        val s = Scenario()
        s.ordinary("原问题","原回复")
        val first = s.snapshot().entries.single()
        val selected = requireNotNull(MainAgentPresentation.selectQuote(s.snapshot(),first.id,first.messages[1].id,
            AgentSessionMessageRole.ASSISTANT,"原回复"))
        val current = requireNotNull(s.main.observeOrdinaryStarted(s.ai,s.notice,s.token,"请补充",selected))
        val visible = s.visible().last()
        assertEquals(current.entryId,visible.id)
        assertEquals("请补充",visible.userText)
        assertEquals("原回复",visible.quote?.text)
        assertNull(visible.assistantText)
        assertNull(MainAgentPresentation.selectQuote(s.snapshot(),visible.id,visible.userMessageId!!,
            AgentSessionMessageRole.USER,"请补充")) // not yet a completed canonical pair
        assertEquals(listOf("原问题","原回复"),s.history().map { it.text })
        assertTrue(s.main.markOrdinaryAttemptStarted(s.ai,s.notice,s.token,current))
        assertTrue(s.main.observeOrdinaryCompleted(s.ai,s.notice,s.token,current,"请补充","已补充"))
        assertEquals(listOf("原问题","原回复","请补充","已补充"),s.history().map { it.text })
        assertEquals("原回复",s.visible().last().quote?.text)
    }

    @Test fun malformedProtectedOrWaitingProjectionCannotCarryQuoteText() {
        val source = AgentMessageQuote(1,2,AgentSessionMessageRole.ASSISTANT,"普通原回复")
        val protectedLabel = AgentSessionMessage(3,AgentSessionMessageRole.USER,
            AgentSessionMessageOrigin.TOOL_COMMAND,"仅固定状态")
        val protected = AgentTimelineEntry(3,AgentTimelineKind.CLOUD_REFINE,listOf(protectedLabel),
            listOf(AgentTimelineEvent.ACCEPTED),source)
        val waitingUser = AgentSessionMessage(4,AgentSessionMessageRole.USER,AgentSessionMessageOrigin.ORDINARY,"排队问题")
        val waiting = AgentTimelineEntry(4,AgentTimelineKind.ORDINARY,listOf(waitingUser),
            listOf(AgentTimelineEvent.ORDINARY_QUEUED),source)
        val snapshot = AgentConversationSnapshot(AgentConversationToken(),listOf(protected,waiting))
        assertTrue(MainAgentPresentation.visibleEntries(snapshot).all { it.quote == null })
        assertTrue(MainAgentPresentation.ordinaryModelHistory(snapshot).isEmpty())
    }

    @Test fun guidedThemeVisibleStepsAreActualPreparationNotASettingReceipt() {
        val s = Scenario()
        s.ordinary("普通问题","实际回复")
        val tool = requireNotNull(s.main.observeNoImageToolAccepted(s.ai,s.notice,s.token,
            AgentTimelineKind.THEME,"请切换浅色模式"))
        assertTrue(s.main.beginLocalActionPreparation(s.ai,s.notice,s.token,tool))
        val expected = listOf(AgentTimelineEvent.THEME_TARGET_MOUNTED to "已打开外观设置，尚未修改主题",
            AgentTimelineEvent.THEME_ROW_LOCATED to "已定位主题入口，尚未修改主题",
            AgentTimelineEvent.THEME_MENU_OPENED to "已打开主题选项，尚未修改主题",
            AgentTimelineEvent.THEME_OPTION_READY to "已定位可用的目标选项，尚未应用主题")
        for ((event,label) in expected) {
            assertTrue(s.main.recordToolEvent(s.ai,s.notice,s.token,tool,event))
            val step = MainAgentPresentation.visibleEntry(
                requireNotNull(s.main.activeLocalToolEntry(s.ai,s.notice,s.token,tool)))
            assertEquals(tool.entryId,step.id)
            assertEquals(AgentTimelineStage.PREPARED,step.stage)
            assertEquals(label,step.steps.last().text)
            assertNull(step.userText)
            assertNull(step.assistantText)
            assertEquals(listOf("普通问题","实际回复"),s.history().map { it.text })
        }
        assertTrue(s.main.recordToolEvent(s.ai,s.notice,s.token,tool,AgentTimelineEvent.LOCAL_ACTION_STARTED))
        assertTrue(s.main.recordToolEvent(s.ai,s.notice,s.token,tool,AgentTimelineEvent.THEME_LIGHT_APPLIED))
        val completed = s.visible().last()
        assertEquals(tool.entryId,completed.id)
        assertEquals("请切换浅色模式",completed.userText)
        assertEquals("已核实切换到浅色模式",completed.steps.last().text)
        assertEquals(8,completed.steps.size)
        assertNull(completed.quote)
        assertEquals(listOf("普通问题","实际回复"),s.history().map { it.text })
    }

}
