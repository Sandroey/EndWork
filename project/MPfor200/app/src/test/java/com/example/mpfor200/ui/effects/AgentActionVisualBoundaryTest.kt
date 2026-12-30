package com.example.mpfor200.ui.effects

import com.example.mpfor200.agent.session.AgentCameraOperationObservation
import com.example.mpfor200.agent.session.AgentCameraTargetObservation
import com.example.mpfor200.agent.session.AgentConversationSnapshot
import com.example.mpfor200.agent.session.AgentConversationToken
import com.example.mpfor200.agent.session.AgentOrdinaryTurnObservation
import com.example.mpfor200.agent.session.AgentTimelineEntry
import com.example.mpfor200.agent.session.AgentTimelineEvent
import com.example.mpfor200.agent.session.AgentTimelineKind
import com.example.mpfor200.agent.session.AgentTimelineStage
import com.example.mpfor200.agent.session.AgentToolObservation
import com.example.mpfor200.agent.session.AgentVisibleTimelineEntry
import com.example.mpfor200.agent.session.AgentVisibleTimelineStep
import com.example.mpfor200.agent.session.MainAgentPresentation
import org.junit.Assert.*
import org.junit.Test

class AgentActionVisualBoundaryTest {
    private val owner = Any()
    private val token = AgentConversationToken()

    private fun entry(
        kind: AgentTimelineKind,
        event: AgentTimelineEvent,
        id: Long = 17,
        conversation: AgentConversationToken = token
    ): AgentVisibleTimelineEntry = MainAgentPresentation.visibleEntries(
        AgentConversationSnapshot(conversation, listOf(AgentTimelineEntry(id, kind,
            emptyList(), listOf(AgentTimelineEvent.ACCEPTED, event))))
    ).single()

    private fun ordinary(id: Long = 17) = requireNotNull(
        AgentActionVisualRun.ordinary(owner, token, AgentOrdinaryTurnObservation(id)))

    private fun tool(kind: AgentTimelineKind, id: Long = 17) = requireNotNull(
        AgentActionVisualRun.tool(owner, token, kind, AgentToolObservation(id)))

    private fun current(run: AgentActionVisualRun?, entry: AgentVisibleTimelineEntry?,
        surface: Any? = owner, conversation: AgentConversationToken? = token, foreground: Boolean = true) =
        AgentActionVisualBoundary.current(run, surface, conversation, foreground, entry)

    @Test fun actualOrdinaryAttemptUsesProjectionLabelAndExactRun() {
        val live = entry(AgentTimelineKind.ORDINARY, AgentTimelineEvent.ORDINARY_ATTEMPT_STARTED)
        val observation = AgentOrdinaryTurnObservation(17)
        val run = requireNotNull(AgentActionVisualRun.ordinary(owner, token, observation))
        val result = requireNotNull(current(run, live))
        assertSame(run, result.run)
        assertSame(observation, result.run.observationRef)
        assertEquals(live.steps.last().event, result.event)
        assertEquals(live.steps.last().text, result.stepLabel)
    }

    @Test fun allLocalToolKindsShowOnlyActualStartedStep() {
        for (kind in listOf(AgentTimelineKind.THEME, AgentTimelineKind.CAMERA_RECIPE,
            AgentTimelineKind.CAMERA_PRESET, AgentTimelineKind.APP_NAVIGATION,
            AgentTimelineKind.DISCOVERY, AgentTimelineKind.LOCAL_EDITOR)) {
            val run = tool(kind)
            val live = entry(kind, AgentTimelineEvent.LOCAL_ACTION_STARTED)
            assertEquals(live.steps.last().text, current(run, live)?.stepLabel)
            assertNull(current(run, entry(kind, AgentTimelineEvent.PREPARED)))
        }
    }

    @Test fun protectedOperationStartOnlyUsesActualQWorkflowLabel() {
        for (kind in listOf(AgentTimelineKind.SELECTED_TEXT, AgentTimelineKind.CLOUD_REFINE)) {
            val live = entry(kind, AgentTimelineEvent.Q_EXECUTION_STARTED)
            val model = requireNotNull(current(tool(kind), live))
            assertEquals(AgentTimelineEvent.Q_EXECUTION_STARTED, model.event)
            assertEquals(live.steps.last().text, model.stepLabel)
            assertNull(current(tool(kind), entry(kind, AgentTimelineEvent.LOCAL_ACTION_STARTED)))
        }
    }

    @Test fun historyWithoutCurrentRunNeverLightsTheScreen() {
        for (kind in AgentTimelineKind.entries) {
            assertNull(current(null, entry(kind, AgentTimelineEvent.LOCAL_ACTION_STARTED)))
        }
    }

    @Test fun acceptedPreparedAndHandoffRequestedAreNotActiveWork() {
        val run = tool(AgentTimelineKind.CAMERA_RECIPE)
        for (event in listOf(AgentTimelineEvent.ACCEPTED, AgentTimelineEvent.PREPARED,
            AgentTimelineEvent.HANDOFF_REQUESTED, AgentTimelineEvent.HANDOFF_FAILED)) {
            assertNull(current(run, entry(AgentTimelineKind.CAMERA_RECIPE, event)))
        }
    }

    @Test fun allNonRunningStagesAreOffEvenWithAnExistingVisualRun() {
        val run = tool(AgentTimelineKind.THEME)
        for (event in AgentTimelineEvent.entries.filter { it.stage != AgentTimelineStage.ATTEMPT_STARTED }) {
            assertNull("event=$event", current(run, entry(AgentTimelineKind.THEME, event)))
        }
    }

    @Test fun activeStartEventCannotBeReplacedByAnotherKindOfStart() {
        val run = ordinary()
        assertNull(current(run, entry(AgentTimelineKind.ORDINARY, AgentTimelineEvent.LOCAL_ACTION_STARTED)))
        assertNull(current(run, entry(AgentTimelineKind.ORDINARY, AgentTimelineEvent.Q_EXECUTION_STARTED)))
        val local = tool(AgentTimelineKind.THEME)
        assertNull(current(local, entry(AgentTimelineKind.THEME, AgentTimelineEvent.ORDINARY_ATTEMPT_STARTED)))
        assertNull(current(local, entry(AgentTimelineKind.THEME, AgentTimelineEvent.Q_EXECUTION_STARTED)))
    }

    @Test fun oldOrForeignSurfaceIsRejectedByIdentityNotValue() {
        val first = String(charArrayOf('s', 'u', 'r', 'f'))
        val second = String(charArrayOf('s', 'u', 'r', 'f'))
        assertEquals(first, second)
        assertNotSame(first, second)
        val run = AgentActionVisualRun.ordinary(first, token, AgentOrdinaryTurnObservation(17))
        val live = entry(AgentTimelineKind.ORDINARY, AgentTimelineEvent.ORDINARY_ATTEMPT_STARTED)
        assertNotNull(current(run, live, surface = first))
        assertNull(current(run, live, surface = second))
    }

    @Test fun reusedEntryIdInANewConversationCannotReplayLight() {
        val replacement = AgentConversationToken()
        val live = entry(AgentTimelineKind.ORDINARY, AgentTimelineEvent.ORDINARY_ATTEMPT_STARTED,
            conversation = replacement)
        assertNull(current(ordinary(), live, conversation = replacement))
    }

    @Test fun actualEntryIdAndKindMustMatch() {
        val run = tool(AgentTimelineKind.THEME)
        assertNull(current(run, entry(AgentTimelineKind.THEME, AgentTimelineEvent.LOCAL_ACTION_STARTED, id = 18)))
        assertNull(current(run, entry(AgentTimelineKind.LOCAL_EDITOR, AgentTimelineEvent.LOCAL_ACTION_STARTED)))
    }

    @Test fun pauseOrMissingCurrentSurfaceSnapshotTurnsLightOff() {
        val run = ordinary()
        val live = entry(AgentTimelineKind.ORDINARY, AgentTimelineEvent.ORDINARY_ATTEMPT_STARTED)
        assertNull(current(run, live, foreground = false))
        assertNull(current(run, live, surface = null))
        assertNull(current(run, live, conversation = null))
        assertNull(current(run, null))
    }

    @Test fun impossibleProjectionOrEmptyStepCannotDriveAnEffect() {
        val run = ordinary()
        val bad = AgentVisibleTimelineEntry(17, AgentTimelineKind.ORDINARY, AgentTimelineStage.ATTEMPT_STARTED,
            null, null, null, null, listOf(AgentVisibleTimelineStep(AgentTimelineEvent.ORDINARY_COMPLETED, "stale")))
        assertNull(current(run, bad))
        val empty = AgentVisibleTimelineEntry(17, AgentTimelineKind.ORDINARY, AgentTimelineStage.ATTEMPT_STARTED,
            null, null, null, null, emptyList())
        assertNull(current(run, empty))
        val blank = AgentVisibleTimelineEntry(17, AgentTimelineKind.ORDINARY, AgentTimelineStage.ATTEMPT_STARTED,
            null, null, null, null, listOf(AgentVisibleTimelineStep(AgentTimelineEvent.ORDINARY_ATTEMPT_STARTED, " ")))
        assertNull(current(run, blank))
    }

    @Test fun passiveMessagesAndPrivacyResponseCannotMintToolVisual() {
        for (kind in listOf(AgentTimelineKind.ORDINARY, AgentTimelineKind.COLD_GREETING,
            AgentTimelineKind.PUBLIC_BROWSE_SUGGESTION, AgentTimelineKind.PRIVACY_NOTICE)) {
            assertNull(AgentActionVisualRun.tool(owner, token, kind, AgentToolObservation(17)))
        }
    }

    @Test fun invalidEntryObservationsAreRejected() {
        for (id in listOf(-1L, 0L)) {
            assertNull(AgentActionVisualRun.ordinary(owner, token, AgentOrdinaryTurnObservation(id)))
            assertNull(AgentActionVisualRun.tool(owner, token, AgentTimelineKind.THEME, AgentToolObservation(id)))
        }
    }

    @Test fun terminalProjectionAfterStartClearsWithoutNewRun() {
        val run = tool(AgentTimelineKind.CLOUD_REFINE)
        assertNotNull(current(run, entry(AgentTimelineKind.CLOUD_REFINE, AgentTimelineEvent.Q_EXECUTION_STARTED)))
        for (event in listOf(AgentTimelineEvent.Q_IMAGE_RESULT_REPORTED,
            AgentTimelineEvent.Q_UPLOAD_ACCEPTED_EDIT_UNKNOWN, AgentTimelineEvent.Q_UNKNOWN_POSSIBLE_SEND,
            AgentTimelineEvent.Q_FAILED, AgentTimelineEvent.Q_NOT_SENT)) {
            assertNull(current(run, entry(AgentTimelineKind.CLOUD_REFINE, event)))
        }
    }

    @Test fun actualManualCameraCaptureProcessingAndSaveHaveSeparateTruthfulLivePhases() {
        val kind = AgentTimelineKind.CAMERA_CAPTURE
        val observation = AgentCameraOperationObservation(17)
        val run = requireNotNull(AgentActionVisualRun.camera(owner, token, kind, observation))
        val start = entry(kind, AgentTimelineEvent.CAMERA_CAPTURE_ATTEMPT_STARTED)
        val processing = entry(kind, AgentTimelineEvent.CAMERA_CAPTURE_PROCESSING)
        assertSame(observation, current(run, start)?.run?.observationRef)
        assertEquals(start.steps.last().text, current(run, start)?.stepLabel)
        assertEquals(processing.steps.last().text, current(run, processing)?.stepLabel)
        assertNull(current(run, entry(kind, AgentTimelineEvent.CAMERA_CAPTURE_PREPARED)))
        val save = entry(kind, AgentTimelineEvent.CAMERA_SAVE_ATTEMPT_STARTED)
        assertEquals(save.steps.last().text, current(run, save)?.stepLabel)
        for (event in listOf(AgentTimelineEvent.CAMERA_SAVE_VERIFIED,
            AgentTimelineEvent.CAMERA_SAVE_NOT_SAVED, AgentTimelineEvent.CAMERA_SAVE_UNKNOWN,
            AgentTimelineEvent.CAMERA_CAPTURE_FAILED, AgentTimelineEvent.CAMERA_RENDER_FAILED)) {
            assertNull(current(run, entry(kind, event)))
        }
    }

    @Test fun explicitOriginalSaveOnlyLightsItsActualSaveAttempt() {
        val kind = AgentTimelineKind.CAMERA_ORIGINAL_SAVE
        val run = requireNotNull(AgentActionVisualRun.camera(owner, token, kind, AgentCameraOperationObservation(17)))
        val save = entry(kind, AgentTimelineEvent.CAMERA_SAVE_ATTEMPT_STARTED)
        assertEquals(save.steps.last().text, current(run, save)?.stepLabel)
        assertNull(current(run, entry(kind, AgentTimelineEvent.CAMERA_CAPTURE_ATTEMPT_STARTED)))
        assertNull(current(run, entry(kind, AgentTimelineEvent.CAMERA_CAPTURE_PROCESSING)))
        assertNull(current(run, entry(kind, AgentTimelineEvent.CAMERA_SAVE_VERIFIED)))
    }

    @Test fun targetHandoffMountAndSettingsReceiptAreNeverLiveCameraProcessing() {
        val kind = AgentTimelineKind.CAMERA_CAPTURE
        val run = requireNotNull(AgentActionVisualRun.camera(owner, token, kind, AgentCameraOperationObservation(17)))
        for (event in listOf(AgentTimelineEvent.HANDOFF_REQUESTED, AgentTimelineEvent.CAMERA_TARGET_MOUNTED,
            AgentTimelineEvent.CAMERA_SETTINGS_PARTIAL, AgentTimelineEvent.CAMERA_SETTINGS_VERIFIED,
            AgentTimelineEvent.CAMERA_SETTINGS_UNAVAILABLE)) {
            assertNull(current(run, entry(kind, event)))
        }
        val actual = entry(kind, AgentTimelineEvent.CAMERA_CAPTURE_PROCESSING)
        assertNull(current(null, actual))
        assertNull(current(run, actual, surface = Any()))
        assertNull(current(run, actual, conversation = AgentConversationToken()))
    }

    @Test fun wrongCameraKindOrObservationTypeCannotStartTargetGlow() {
        assertNull(AgentActionVisualRun.camera(owner, token, AgentTimelineKind.CAMERA_RECIPE,
            AgentCameraOperationObservation(17)))
        assertNull(AgentActionVisualRun.camera(owner, token, AgentTimelineKind.CAMERA_CAPTURE,
            AgentCameraOperationObservation(0)))
        assertNull(AgentActionVisualRun.tool(owner, token, AgentTimelineKind.CAMERA_CAPTURE,
            AgentToolObservation(17)))
        val capture = requireNotNull(AgentActionVisualRun.camera(owner, token, AgentTimelineKind.CAMERA_CAPTURE,
            AgentCameraOperationObservation(17)))
        assertNull(current(capture, entry(AgentTimelineKind.CAMERA_ORIGINAL_SAVE,
            AgentTimelineEvent.CAMERA_SAVE_ATTEMPT_STARTED)))
    }

    private class StagedFixture {
        val owner = Any()
        val surface = Any()
        val token = AgentConversationToken()
        val observation = AgentToolObservation(17)
        val root = Any()
        var now = 100L
        val gate = AgentStagedVisualGate(owner) { now }
        val rootRect = AgentVisualRect(10f,20f,410f,820f)
        fun begin(target: AgentVisualTarget? = AgentVisualTarget.COMMAND_CARD) =
            requireNotNull(gate.begin(owner,observation,target,AgentVisualStep.THEME_CHANGE))
        fun mount() {
            assertTrue(gate.attachRoot(root))
            assertTrue(gate.positionRoot(root,rootRect))
        }
        fun state(event: AgentTimelineEvent = AgentTimelineEvent.PREPARED,
            observation: AgentToolObservation = this.observation): AgentActionVisualState {
            val run = requireNotNull(
                if (event == AgentTimelineEvent.PREPARED)
                    AgentActionVisualRun.preparation(surface,token,AgentTimelineKind.THEME,observation)
                else AgentActionVisualRun.tool(surface,token,AgentTimelineKind.THEME,observation))
            return AgentActionVisualState(run,event,"Actual typed step")
        }
        fun draw(): AgentStagedVisualFrame = requireNotNull(gate.frame(root,state()))
        fun ack() {
            val frame = draw()
            assertTrue(gate.schedule(frame))
            assertTrue(gate.acknowledge(frame,true))
        }
    }

    @Test fun exactCurrentSourcePreparationIsDistinctFromOrdinaryPreparedHistory() {
        val observation = AgentToolObservation(17)
        val prepared = requireNotNull(AgentActionVisualRun.preparation(owner,token,AgentTimelineKind.THEME,observation))
        assertNotNull(current(prepared,entry(AgentTimelineKind.THEME,AgentTimelineEvent.PREPARED)))
        assertNull(current(prepared,entry(AgentTimelineKind.THEME,AgentTimelineEvent.ACCEPTED)))
        assertNull(current(prepared,entry(AgentTimelineKind.THEME,AgentTimelineEvent.THEME_LIGHT_APPLIED)))
        assertNull(current(tool(AgentTimelineKind.THEME),entry(AgentTimelineKind.THEME,AgentTimelineEvent.PREPARED)))
        assertNull(current(prepared,entry(AgentTimelineKind.THEME,AgentTimelineEvent.PREPARED),foreground = false))
        assertNull(AgentActionVisualRun.preparation(owner,token,AgentTimelineKind.DISCOVERY,observation))
    }

    @Test fun cameraSetupAdmitsOnlyActualActiveTypedSettingStages() {
        val observation = com.example.mpfor200.agent.session.AgentCameraTargetObservation(17)
        val run = requireNotNull(AgentActionVisualRun.cameraSetup(owner,token,observation))
        assertSame(observation,run.observationRef)
        val valid = setOf(AgentTimelineEvent.CAMERA_BIND_ATTEMPT_STARTED,
            AgentTimelineEvent.CAMERA_LOOK_CONFIGURE_STARTED,AgentTimelineEvent.CAMERA_CONTROL_RESET_STARTED,
            AgentTimelineEvent.CAMERA_ZOOM_APPLY_STARTED,AgentTimelineEvent.CAMERA_EV_APPLY_STARTED,
            AgentTimelineEvent.CAMERA_READBACK_WAITING)
        AgentTimelineEvent.entries.forEach { e ->
            assertEquals(e.name,e in valid,current(run,entry(AgentTimelineKind.CAMERA_RECIPE,e)) != null)
        }
        assertNull(current(run,entry(AgentTimelineKind.CAMERA_RECIPE,AgentTimelineEvent.CAMERA_BIND_ATTEMPT_STARTED),
            surface = Any()))
        assertNull(current(run,entry(AgentTimelineKind.CAMERA_CAPTURE,AgentTimelineEvent.CAMERA_CAPTURE_ATTEMPT_STARTED)))
    }

    @Test fun stagedGateRequiresExactOwnerTypedObservationAndSemanticTarget() {
        val f = StagedFixture()
        assertNull(f.gate.begin(Any(),f.observation,AgentVisualTarget.COMMAND_CARD,AgentVisualStep.THEME_CHANGE))
        assertNull(f.gate.begin(f.owner,Any(),AgentVisualTarget.COMMAND_CARD,AgentVisualStep.THEME_CHANGE))
        assertNull(f.gate.begin(f.owner,f.observation,AgentVisualTarget.CAMERA_LOOK,AgentVisualStep.THEME_CHANGE))
        assertNull(f.gate.begin(f.owner,f.observation,AgentVisualTarget.CAMERA_PREVIEW,AgentVisualStep.CAMERA_BIND))
        val ticket = f.begin()
        assertNull(f.gate.begin(f.owner,f.observation,AgentVisualTarget.COMMAND_CARD,AgentVisualStep.THEME_CHANGE))
        assertTrue(f.gate.cancel(ticket))
    }

    @Test fun measuredLayoutAndTimerAloneCannotAuthorizeVisibleInvocation() {
        val f = StagedFixture()
        val ticket = f.begin()
        f.mount()
        f.now += 300L
        assertFalse(f.gate.ready(ticket,0L))
        assertFalse(f.gate.invoked(ticket))
        val frame = f.draw()
        assertTrue(f.gate.schedule(frame))
        assertFalse(f.gate.ready(ticket,0L))
        assertFalse(f.gate.invoked(ticket))
        assertFalse(f.gate.complete(ticket,AgentVisualStepOutcome.VERIFIED))
    }

    @Test fun realDrawWithoutAnchorUsesOnlyPerimeterAndReducedMotionCanInvokeOnce() {
        val f = StagedFixture()
        val ticket = f.begin()
        f.mount()
        val frame = f.draw()
        assertNull(frame.focus)
        assertTrue(f.gate.schedule(frame))
        assertTrue(f.gate.acknowledge(frame,true))
        assertTrue(f.gate.ready(ticket,0L))
        assertTrue(f.gate.invoked(ticket))
        assertTrue(f.gate.isInvokedCurrent(ticket))
        assertFalse(f.gate.invoked(ticket))
        assertTrue(f.gate.complete(ticket,AgentVisualStepOutcome.VERIFIED))
        assertFalse(f.gate.isInvokedCurrent(ticket))
        assertFalse(f.gate.complete(ticket,AgentVisualStepOutcome.VERIFIED))
    }

    @Test fun exactVisibleAnchorUsesRootClippedRectNotAnyOtherInstance() {
        val f = StagedFixture()
        f.begin()
        f.mount()
        val wrong = AgentToolObservation(17)
        val wrongReg = Any()
        f.gate.attachAnchor(AgentVisualTarget.COMMAND_CARD,wrong,wrongReg)
        f.gate.positionAnchor(AgentVisualTarget.COMMAND_CARD,wrong,wrongReg,AgentVisualRect(90f,90f,100f,100f))
        assertNull(f.draw().focus)
        val actualReg = Any()
        f.gate.attachAnchor(AgentVisualTarget.COMMAND_CARD,f.observation,actualReg)
        f.gate.positionAnchor(AgentVisualTarget.COMMAND_CARD,f.observation,actualReg,
            AgentVisualRect(0f,10f,80f,100f))
        assertEquals(AgentVisualRect(10f,20f,80f,100f),f.draw().focus)
        f.gate.positionAnchor(AgentVisualTarget.COMMAND_CARD,f.observation,actualReg,
            AgentVisualRect(500f,900f,550f,1000f))
        assertNull(f.draw().focus)
    }

    @Test fun wrongStepObservationOrRootCannotEvenMintDrawFrame() {
        val f = StagedFixture()
        f.begin()
        f.mount()
        assertNull(f.gate.frame(Any(),f.state()))
        assertNull(f.gate.frame(f.root,f.state(observation = AgentToolObservation(17))))
        assertNull(f.gate.frame(f.root,f.state(AgentTimelineEvent.LOCAL_ACTION_STARTED)))
        assertNull(f.gate.frame(f.root,f.state(AgentTimelineEvent.THEME_LIGHT_APPLIED)))
    }

    @Test fun postsOnlyOneAckAndBackgroundRejectsWithoutConsumingNewDraw() {
        val f = StagedFixture()
        val ticket = f.begin()
        f.mount()
        val first = f.draw()
        val second = f.draw()
        assertTrue(f.gate.schedule(first))
        assertFalse(f.gate.schedule(second))
        assertFalse(f.gate.acknowledge(second,true))
        assertFalse(f.gate.acknowledge(first,false))
        assertFalse(f.gate.ready(ticket,0L))
        assertTrue(f.gate.schedule(second))
        assertTrue(f.gate.acknowledge(second,true))
        assertTrue(f.gate.ready(ticket,0L))
    }

    @Test fun actualMotionDwellIsMeasuredFromAcknowledgedDrawAndNeverAfterResult() {
        val f = StagedFixture()
        val ticket = f.begin()
        f.mount()
        f.now += 50
        f.ack()
        f.now += 279
        assertFalse(f.gate.ready(ticket,280L))
        f.now += 1
        assertTrue(f.gate.ready(ticket,280L))
        assertTrue(f.gate.invoked(ticket))
        assertTrue(f.gate.complete(ticket,AgentVisualStepOutcome.VERIFIED))
        assertFalse(f.gate.current(ticket))
    }

    @Test fun movingAnchorInvalidatesUninvokedAckAndOldRegistrationCannotPoisonReplacement() {
        val f = StagedFixture()
        val ticket = f.begin()
        f.mount()
        val reg1 = Any()
        f.gate.attachAnchor(AgentVisualTarget.COMMAND_CARD,f.observation,reg1)
        f.gate.positionAnchor(AgentVisualTarget.COMMAND_CARD,f.observation,reg1,AgentVisualRect(30f,30f,100f,100f))
        val old = f.draw()
        assertTrue(f.gate.schedule(old))
        val reg2 = Any()
        f.gate.attachAnchor(AgentVisualTarget.COMMAND_CARD,f.observation,reg2)
        f.gate.positionAnchor(AgentVisualTarget.COMMAND_CARD,f.observation,reg2,AgentVisualRect(40f,40f,110f,110f))
        assertFalse(f.gate.detachAnchor(AgentVisualTarget.COMMAND_CARD,f.observation,reg1))
        assertFalse(f.gate.acknowledge(old,true))
        f.ack()
        assertTrue(f.gate.ready(ticket,0))
        f.gate.positionAnchor(AgentVisualTarget.COMMAND_CARD,f.observation,reg2,AgentVisualRect(40f,45f,110f,115f))
        assertFalse(f.gate.invoked(ticket))
        f.ack()
        assertTrue(f.gate.ready(ticket,0))
    }

    @Test fun rootReplacementAfterInvocationCannotAuthorizeContinuation() {
        val f = StagedFixture()
        val ticket = f.begin()
        f.mount()
        f.ack()
        assertTrue(f.gate.ready(ticket,0L))
        assertTrue(f.gate.invoked(ticket))
        val newerRoot = Any()
        f.gate.attachRoot(newerRoot)
        f.gate.positionRoot(newerRoot,f.rootRect)
        assertFalse(f.gate.detachRoot(f.root))
        assertFalse(f.gate.isInvokedCurrent(ticket))
    }

    @Test fun timeoutOrClockRollbackCannotConsumePreparedAction() {
        val f = StagedFixture()
        val ticket = f.begin()
        f.mount()
        val frame = f.draw()
        f.now += 651L
        assertFalse(f.gate.schedule(frame))
        assertFalse(f.gate.ready(ticket,0L))
        assertFalse(f.gate.invoked(ticket))
        assertTrue(f.gate.cancel(ticket))
        val next = f.begin()
        f.now -= 1L
        assertFalse(f.gate.schedule(f.draw()))
        assertFalse(f.gate.ready(next,0L))
    }

    @Test fun staleCancellationAndDrawCannotTouchFreshExplicitWork() {
        val f = StagedFixture()
        val first = f.begin()
        f.mount()
        val old = f.draw()
        f.gate.schedule(old)
        assertFalse(f.gate.clear(Any()))
        assertTrue(f.gate.clear(f.owner))
        val second = f.begin()
        assertFalse(f.gate.cancel(first))
        assertFalse(f.gate.acknowledge(old,true))
        assertFalse(f.gate.invoked(first))
        f.ack()
        assertTrue(f.gate.ready(second,0L))
        assertTrue(f.gate.invoked(second))
        assertTrue(f.gate.complete(second,AgentVisualStepOutcome.HANDOFF_REQUESTED))
    }

    @Test fun cameraReadbackRequiresItsOwnActualEventAndTargetObservation() {
        val f = StagedFixture()
        val camera = com.example.mpfor200.agent.session.AgentCameraTargetObservation(27)
        val run = requireNotNull(AgentActionVisualRun.cameraSetup(f.surface,f.token,camera))
        val ticket = requireNotNull(f.gate.begin(f.owner,camera,AgentVisualTarget.CAMERA_PREVIEW,AgentVisualStep.CAMERA_READBACK))
        f.mount()
        val wrong = AgentActionVisualState(run,AgentTimelineEvent.CAMERA_EV_APPLY_STARTED,"actual other step")
        assertNull(f.gate.frame(f.root,wrong))
        val right = AgentActionVisualState(run,AgentTimelineEvent.CAMERA_READBACK_WAITING,"actual waiting")
        val frame = requireNotNull(f.gate.frame(f.root,right))
        assertTrue(f.gate.schedule(frame))
        assertTrue(f.gate.acknowledge(frame,true))
        assertTrue(f.gate.ready(ticket,0L))
        assertTrue(f.gate.invoked(ticket))
        assertTrue(f.gate.isInvokedCurrent(ticket))
        assertTrue(f.gate.complete(ticket,AgentVisualStepOutcome.PARTIAL))
        assertFalse(f.gate.isInvokedCurrent(ticket))
    }

    @Test fun invokedRootDetachAndSameRegistrationReattachNeverReviveProof() {
        val f = StagedFixture()
        val ticket = f.begin()
        f.mount()
        f.ack()
        assertTrue(f.gate.ready(ticket,0L))
        assertTrue(f.gate.invoked(ticket))
        assertTrue(f.gate.isInvokedCurrent(ticket))
        assertTrue(f.gate.detachRoot(f.root))
        assertFalse(f.gate.isInvokedCurrent(ticket))
        assertTrue(f.gate.attachRoot(f.root))
        assertTrue(f.gate.positionRoot(f.root,f.rootRect))
        assertFalse(f.gate.isInvokedCurrent(ticket))
        assertNull(f.gate.frame(f.root,f.state()))
    }

    @Test fun validRootResizeRetainsInvocationButInvalidThenRestoredRootCannotReviveProof() {
        val f = StagedFixture()
        val ticket = f.begin()
        f.mount()
        f.ack()
        assertTrue(f.gate.ready(ticket,0L))
        assertTrue(f.gate.invoked(ticket))
        assertTrue(f.gate.positionRoot(f.root,AgentVisualRect(10f,20f,400f,800f)))
        assertTrue(f.gate.isInvokedCurrent(ticket))
        assertFalse(f.gate.positionRoot(Any(),null))
        assertTrue(f.gate.isInvokedCurrent(ticket))
        assertTrue(f.gate.positionRoot(f.root,null))
        assertFalse(f.gate.isInvokedCurrent(ticket))
        assertTrue(f.gate.positionRoot(f.root,f.rootRect))
        assertFalse(f.gate.isInvokedCurrent(ticket))
        assertNull(f.gate.frame(f.root,f.state()))
    }
    private class GuidedThemeFixture {
        val owner=Any()
        val surface=Any()
        val token=AgentConversationToken()
        val observation=AgentToolObservation(91)
        val root=Any()
        val rootRect=AgentVisualRect(0f,0f,400f,820f)
        val row=AgentVisualRect(20f,100f,380f,156f)
        val option=AgentVisualRect(100f,180f,300f,238f)
        var now=100L
        val gate=AgentStagedVisualGate(owner){now}
        val run=requireNotNull(AgentActionVisualRun.guidedTheme(surface,token,observation))
        fun state(event: AgentTimelineEvent) = AgentActionVisualState(run,event,"actual target phase")
        fun begin(step:AgentVisualStep,target:AgentVisualTarget?=step.target) =
            requireNotNull(gate.begin(owner,observation,target,step))
        fun mount() {
            assertTrue(gate.attachRoot(root));assertTrue(gate.positionRoot(root,rootRect))
        }
        fun anchor(target:AgentVisualTarget,rect:AgentVisualRect,registration:Any=Any(),
                   instance:Any=observation):Any {
            assertTrue(gate.attachAnchor(target,instance,registration))
            assertTrue(gate.positionAnchor(target,instance,registration,rect))
            return registration
        }
        fun draw(event:AgentTimelineEvent)=requireNotNull(gate.frame(root,state(event)))
        fun ack(event:AgentTimelineEvent):AgentStagedVisualFrame {
            val f=draw(event);assertTrue(gate.schedule(f));assertTrue(gate.acknowledge(f,true));return f
        }
    }

    @Test fun guidedThemeUsesOnlyActualTargetEventsAndNeverTerminalOrForeignRun() {
        val observation=AgentToolObservation(17)
        val run=requireNotNull(AgentActionVisualRun.guidedTheme(owner,token,observation))
        for(event in listOf(AgentTimelineEvent.THEME_TARGET_MOUNTED,AgentTimelineEvent.THEME_ROW_LOCATED,
            AgentTimelineEvent.THEME_MENU_OPENED,AgentTimelineEvent.THEME_OPTION_READY,AgentTimelineEvent.LOCAL_ACTION_STARTED)) {
            assertEquals(event,current(run,entry(AgentTimelineKind.THEME,event))?.event)
            assertNull(current(run,entry(AgentTimelineKind.THEME,event),surface=Any()))
            assertNull(current(run,entry(AgentTimelineKind.THEME,event),foreground=false))
        }
        for(event in listOf(AgentTimelineEvent.ACCEPTED,AgentTimelineEvent.PREPARED,
            AgentTimelineEvent.THEME_DARK_APPLIED,AgentTimelineEvent.HANDOFF_REQUESTED))
            assertNull(current(run,entry(AgentTimelineKind.THEME,event)))
        assertNull(AgentActionVisualRun.guidedTheme(owner,token,AgentToolObservation(0)))
    }

    @Test fun actualSettingsScrollMayUseMountedPerimeterButClicksHaveMandatoryTarget() {
        val f=GuidedThemeFixture()
        val ticket=f.begin(AgentVisualStep.THEME_SETTINGS_SCROLL,null)
        f.mount()
        assertNull(f.gate.frame(f.root,f.state(AgentTimelineEvent.THEME_ROW_LOCATED)))
        assertNull(f.ack(AgentTimelineEvent.THEME_TARGET_MOUNTED).focus)
        assertTrue(f.gate.ready(ticket,0))
        assertTrue(f.gate.invoked(ticket))
        assertTrue(f.gate.complete(ticket,AgentVisualStepOutcome.VERIFIED))
        assertNull(f.gate.begin(f.owner,f.observation,null,AgentVisualStep.THEME_CONTROL_OPEN))
        assertNull(f.gate.begin(f.owner,f.observation,AgentVisualTarget.COMMAND_CARD,AgentVisualStep.THEME_MODE_SELECT))
        assertNull(f.gate.begin(f.owner,AgentCameraTargetObservation(91),AgentVisualTarget.THEME_CONTROL,
            AgentVisualStep.THEME_CONTROL_OPEN))
    }

    @Test fun strictControlCannotAcknowledgePerimeterOrForeignOffscreenAnchor() {
        val f=GuidedThemeFixture()
        val ticket=f.begin(AgentVisualStep.THEME_CONTROL_OPEN)
        f.mount()
        val event=AgentTimelineEvent.THEME_ROW_LOCATED
        assertNull(f.gate.frame(f.root,f.state(event)))
        f.anchor(AgentVisualTarget.THEME_CONTROL,f.row,instance=AgentToolObservation(91))
        assertNull(f.gate.frame(f.root,f.state(event)))
        val reg=f.anchor(AgentVisualTarget.THEME_CONTROL,AgentVisualRect(430f,10f,500f,70f))
        assertNull(f.gate.frame(f.root,f.state(event)))
        assertFalse(f.gate.ready(ticket,0))
        assertFalse(f.gate.invoked(ticket))
        assertTrue(f.gate.positionAnchor(AgentVisualTarget.THEME_CONTROL,f.observation,reg,f.row))
        assertEquals(f.row,f.ack(event).focus)
        assertTrue(f.gate.ready(ticket,0))
        assertTrue(f.gate.invoked(ticket))
        assertTrue(f.gate.isInvokedCurrent(ticket))
    }

    @Test fun strictOptionDrawAckCannotUseMenuOpenedOrWrongSemanticTarget() {
        val f=GuidedThemeFixture()
        val ticket=f.begin(AgentVisualStep.THEME_MODE_SELECT)
        f.mount()
        f.anchor(AgentVisualTarget.THEME_CONTROL,f.row)
        assertNull(f.gate.frame(f.root,f.state(AgentTimelineEvent.THEME_OPTION_READY)))
        f.anchor(AgentVisualTarget.THEME_MODE_OPTION,f.option)
        assertNull(f.gate.frame(f.root,f.state(AgentTimelineEvent.THEME_MENU_OPENED)))
        assertNull(f.gate.frame(f.root,f.state(AgentTimelineEvent.LOCAL_ACTION_STARTED)))
        assertEquals(f.option,f.ack(AgentTimelineEvent.THEME_OPTION_READY).focus)
        assertTrue(f.gate.ready(ticket,0))
        assertTrue(f.gate.invoked(ticket))
        assertNotNull(f.gate.frame(f.root,f.state(AgentTimelineEvent.LOCAL_ACTION_STARTED)))
        assertTrue(f.gate.complete(ticket,AgentVisualStepOutcome.VERIFIED))
        assertNull(f.gate.frame(f.root,f.state(AgentTimelineEvent.LOCAL_ACTION_STARTED)))
    }

    @Test fun strictAnchorChangesInvalidatePendingPriorDrawAndRequireFreshDraw() {
        val f=GuidedThemeFixture()
        val ticket=f.begin(AgentVisualStep.THEME_CONTROL_OPEN);f.mount()
        val first=f.anchor(AgentVisualTarget.THEME_CONTROL,f.row)
        val frame=f.draw(AgentTimelineEvent.THEME_ROW_LOCATED)
        assertTrue(f.gate.schedule(frame))
        val second=f.anchor(AgentVisualTarget.THEME_CONTROL,f.row)
        assertFalse(f.gate.detachAnchor(AgentVisualTarget.THEME_CONTROL,f.observation,first))
        assertFalse(f.gate.acknowledge(frame,true))
        assertFalse(f.gate.invoked(ticket))
        f.ack(AgentTimelineEvent.THEME_ROW_LOCATED)
        assertTrue(f.gate.ready(ticket,0))
        assertTrue(f.gate.positionAnchor(AgentVisualTarget.THEME_CONTROL,f.observation,second,null))
        assertFalse(f.gate.invoked(ticket))
        assertTrue(f.gate.positionAnchor(AgentVisualTarget.THEME_CONTROL,f.observation,second,f.row))
        f.ack(AgentTimelineEvent.THEME_ROW_LOCATED)
        assertTrue(f.gate.ready(ticket,0));assertTrue(f.gate.invoked(ticket))
    }

    @Test fun invokedStrictAnchorDetachSameRefRestoreCannotReviveOldPhysicalStep() {
        val f=GuidedThemeFixture()
        val ticket=f.begin(AgentVisualStep.THEME_MODE_SELECT);f.mount()
        val reg=f.anchor(AgentVisualTarget.THEME_MODE_OPTION,f.option)
        f.ack(AgentTimelineEvent.THEME_OPTION_READY)
        assertTrue(f.gate.ready(ticket,0));assertTrue(f.gate.invoked(ticket))
        assertTrue(f.gate.isInvokedCurrent(ticket))
        assertTrue(f.gate.detachAnchor(AgentVisualTarget.THEME_MODE_OPTION,f.observation,reg))
        assertFalse(f.gate.isInvokedCurrent(ticket))
        f.anchor(AgentVisualTarget.THEME_MODE_OPTION,f.option,reg)
        assertFalse(f.gate.isInvokedCurrent(ticket))
        assertNull(f.gate.frame(f.root,f.state(AgentTimelineEvent.LOCAL_ACTION_STARTED)))
        assertFalse(f.gate.invoked(ticket))
    }

    @Test fun strictInvokedGeometryMoveOrRootResizeRevokesWhileUnrelatedAnchorDoesNot() {
        val f=GuidedThemeFixture()
        val ticket=f.begin(AgentVisualStep.THEME_CONTROL_OPEN);f.mount()
        val reg=f.anchor(AgentVisualTarget.THEME_CONTROL,f.row)
        f.ack(AgentTimelineEvent.THEME_ROW_LOCATED)
        assertTrue(f.gate.ready(ticket,0));assertTrue(f.gate.invoked(ticket))
        f.anchor(AgentVisualTarget.THEME_MODE_OPTION,f.option)
        assertTrue(f.gate.isInvokedCurrent(ticket))
        assertTrue(f.gate.positionAnchor(AgentVisualTarget.THEME_CONTROL,f.observation,reg,
            AgentVisualRect(20f,110f,380f,166f)))
        assertFalse(f.gate.isInvokedCurrent(ticket))
        assertTrue(f.gate.positionAnchor(AgentVisualTarget.THEME_CONTROL,f.observation,reg,f.row))
        assertFalse(f.gate.isInvokedCurrent(ticket))
        assertTrue(f.gate.cancel(ticket))
        val next=f.begin(AgentVisualStep.THEME_CONTROL_OPEN)
        f.ack(AgentTimelineEvent.THEME_ROW_LOCATED)
        assertTrue(f.gate.ready(next,0));assertTrue(f.gate.invoked(next))
        assertTrue(f.gate.positionRoot(f.root,AgentVisualRect(0f,0f,390f,810f)))
        assertFalse(f.gate.isInvokedCurrent(next))
        assertTrue(f.gate.positionRoot(f.root,f.rootRect))
        assertFalse(f.gate.isInvokedCurrent(next))
    }

}
