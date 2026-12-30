package com.example.mpfor200.ui.effects

import com.example.mpfor200.agent.session.AgentCameraOperationObservation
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

}
