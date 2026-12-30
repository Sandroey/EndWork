package com.example.mpfor200.screens

import android.Manifest
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.clip
import com.example.mpfor200.ui.effects.AgentRimNotice
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.mpfor200.camera.fx.CameraFilterPreview
import com.example.mpfor200.camera.recipe.*
import com.example.mpfor200.agent.photography.AgentRecipeLook
import com.example.mpfor200.agent.photography.RecipeSettingsStatus
import com.example.mpfor200.agent.session.AgentTimelineEvent
import com.example.mpfor200.ui.effects.AgentActionVisualOverlay
import com.example.mpfor200.ui.effects.AgentActionVisualState
import com.example.mpfor200.ui.effects.AgentStagedVisualTicket
import com.example.mpfor200.ui.effects.AgentVisualStep
import com.example.mpfor200.ui.effects.AgentVisualStepOutcome
import com.example.mpfor200.ui.effects.AgentVisualTarget
import com.example.mpfor200.ui.effects.agentVisualAnchor
import com.example.mpfor200.ui.effects.rememberAgentStagedVisualHost
import com.example.mpfor200.ui.effects.SuccessCelebrationBoundary
import com.example.mpfor200.ui.effects.SuccessCelebrationFact
import com.example.mpfor200.ui.effects.SuccessCelebrationKind
import com.example.mpfor200.ui.effects.SuccessCelebrationOverlay
import com.example.mpfor200.ui.effects.SuccessCelebrationRecipeDialogLayer
import com.example.mpfor200.tools.UserManager
import com.example.mpfor200.ui.effects.SuccessCelebrationPulse
import com.example.mpfor200.ui.effects.SuccessCelebrationTicket
import com.example.mpfor200.ui.theme.AppColor
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Locale

/** In-memory local display receipt for one actual accepted saved photo. */
private class RecipeSaveCelebration(val ticket: SuccessCelebrationTicket,val save: RecipeSaveTicket)

private class CurrentRecipeSetup(
    val handle: RecipeSetupHandle,val visual: AgentStagedVisualTicket,
    val binding: RecipeBindTicket,val apply: RecipeApplyTicket?,val step: RecipeSetupStep,
    val current: () -> Boolean
) {
    var invoked = false
}

private fun RecipeSetupStep.visualStep() = when (this) {
    RecipeSetupStep.BIND -> AgentVisualStep.CAMERA_BIND
    RecipeSetupStep.LOOK -> AgentVisualStep.CAMERA_PREVIEW_LOOK
    RecipeSetupStep.CONTROL_RESET -> AgentVisualStep.CAMERA_AUTO_RESET
    RecipeSetupStep.ZOOM -> AgentVisualStep.CAMERA_ZOOM
    RecipeSetupStep.EV -> AgentVisualStep.CAMERA_EXPOSURE
    RecipeSetupStep.READBACK -> AgentVisualStep.CAMERA_READBACK
}
private fun RecipeSetupStep.visualTarget() = when (this) {
    RecipeSetupStep.BIND,RecipeSetupStep.READBACK -> AgentVisualTarget.CAMERA_PREVIEW
    RecipeSetupStep.LOOK -> AgentVisualTarget.CAMERA_LOOK
    RecipeSetupStep.CONTROL_RESET -> AgentVisualTarget.CAMERA_AUTO
    RecipeSetupStep.ZOOM -> AgentVisualTarget.CAMERA_ZOOM
    RecipeSetupStep.EV -> AgentVisualTarget.CAMERA_EXPOSURE
}
private fun RecipeSetupOutcome.visualOutcome() = when (this) {
    RecipeSetupOutcome.VERIFIED -> AgentVisualStepOutcome.VERIFIED
    RecipeSetupOutcome.ALREADY_SET -> AgentVisualStepOutcome.ALREADY_SET
    RecipeSetupOutcome.PARTIAL -> AgentVisualStepOutcome.PARTIAL
    RecipeSetupOutcome.NOT_APPLIED -> AgentVisualStepOutcome.NOT_APPLIED
    RecipeSetupOutcome.UNKNOWN -> AgentVisualStepOutcome.UNKNOWN
}

/**
 * Restricted real-camera content for the verified C0 CameraActivity handoff.
 * Only the verified Activity host may construct it; no permission requester or
 * naked Intent parameter is accepted. Normal CameraScreen remains separate.
 */
@Composable
internal fun AgentRecipeCameraScreen(
    authority: RecipeCameraAuthority,
    timeline: RecipeCameraTimeline,
    onExit: () -> Unit,
    onExitToOrdinaryCamera: () -> Unit
) {
    val ctx = LocalContext.current
    val recipeOwnerView = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val recipe = remember(authority) { authority.recipe }
    val controller = remember(authority, lifecycleOwner) { AgentRecipeSessionController(authority) }
    val port = remember(controller,timeline) { AndroidRecipeCameraPort(ctx,lifecycleOwner,authority,controller,timeline) }
    var state by remember(controller) { mutableStateOf(controller.view()) }
    var bindingTicket by remember(controller) { mutableStateOf<RecipeBindTicket?>(null) }
    var applyTicket by remember(controller) { mutableStateOf<RecipeApplyTicket?>(null) }
    var captureTicket by remember(controller) { mutableStateOf<RecipeCaptureTicket?>(null) }
    var preview by remember(controller) { mutableStateOf<PreviewView?>(null) }
    var measured by remember(controller) { mutableStateOf(IntSize.Zero) }
    var previewMethod by remember(controller) { mutableStateOf<CameraFilterPreview.Method?>(null) }
    var showResult by remember(controller) { mutableStateOf(false) }
    var showOriginal by remember(controller) { mutableStateOf(false) }
    var resultBitmap by remember(controller) { mutableStateOf<Bitmap?>(null) }
    var recordedSettings by remember(controller) { mutableStateOf<AgentTimelineEvent?>(null) }
    var metering by remember(controller) { mutableStateOf<RecipeMetering?>(null) }
    var actionVisual by remember(controller) { mutableStateOf<AgentActionVisualState?>(null) }
    var mountedCurrent by remember(controller) { mutableStateOf(false) }
    val stagedHost = rememberAgentStagedVisualHost(controller)
    val setupIdentity = remember(controller,timeline) { timeline.setupVisualIdentity() }
    var setupOutcomes by remember(controller) { mutableStateOf<Map<RecipeSetupStep,RecipeSetupOutcome>>(emptyMap()) }
    val celebration = remember(controller) { SuccessCelebrationBoundary() }
    val celebrationOwner = remember(controller) { Any() }
    var pendingCelebration by remember(controller) { mutableStateOf<RecipeSaveCelebration?>(null) }
    var celebrationPulse by remember(controller) { mutableStateOf<SuccessCelebrationPulse?>(null) }
    val glass = rememberLayerBackdrop()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val aiMotion = remember(rtl) { CameraAiMotion(rtl) }

    fun clearCelebration() {
        pendingCelebration?.let { celebration.cancel(it.ticket,celebrationOwner) }
        pendingCelebration = null
        celebrationPulse = null
    }

    fun refresh() {
        state = controller.view()
        if (state.phase == RecipeCameraPhase.CLOSED || state.phase == RecipeCameraPhase.UNSUPPORTED) {
            showResult = false
            resultBitmap = null
            mountedCurrent = false
            stagedHost.clear(controller)
            setupOutcomes = emptyMap()
            clearCelebration()
        }
        // A genuine pre-shutter check can downgrade the controller readback before
        // its phase changes. Disable shutter via configured and immediately remove
        // stale verified-looking labels; only the accepted polling/readback phase
        // below is permitted to create a PARTIAL timeline event.
        if (state.readback != null && state.readback != RecipeSettingsStatus.SETTINGS_VERIFIED) {
            setupOutcomes = setupOutcomes.mapValues { (_,outcome) ->
                if (outcome in setOf(RecipeSetupOutcome.VERIFIED,RecipeSetupOutcome.ALREADY_SET))
                    RecipeSetupOutcome.PARTIAL else outcome
            }
        }
        previewMethod = port.previewMethod()
        // Only actual controller/device evidence can be presented to the same live
        // conversation. Polling and recomposition never create duplicate stage rows.
        val event = when {
            state.phase == RecipeCameraPhase.UNSUPPORTED -> AgentTimelineEvent.CAMERA_SETTINGS_UNAVAILABLE
            state.phase == RecipeCameraPhase.CLOSED -> null
            state.readback == RecipeSettingsStatus.SETTINGS_VERIFIED -> AgentTimelineEvent.CAMERA_SETTINGS_VERIFIED
            state.phase == RecipeCameraPhase.PARTIAL -> AgentTimelineEvent.CAMERA_SETTINGS_PARTIAL
            else -> null
        }
        if (event != null && event != recordedSettings) {
            if (timeline.recordSettings(event,bindingTicket,applyTicket)) recordedSettings = event
            else if (event != AgentTimelineEvent.CAMERA_SETTINGS_UNAVAILABLE) {
                // No real admitted final device observation means no claim of readiness.
                port.close()
                state = controller.view()
                mountedCurrent = false
                stagedHost.clear(controller)
                setupOutcomes = emptyMap()
                showResult = false
                resultBitmap = null
                clearCelebration()
            }
        }
        actionVisual = if (mountedCurrent && authority.isCurrent() &&
            state.phase !in setOf(RecipeCameraPhase.CLOSED,RecipeCameraPhase.UNSUPPORTED))
            timeline.visualState() else null
    }

    fun leave(ordinary: Boolean) {
        port.close()
        stagedHost.clear(controller)
        mountedCurrent = false
        actionVisual = null
        clearCelebration()
        resultBitmap = null
        showResult = false
        if (ordinary) onExitToOrdinaryCamera() else onExit()
    }

    // This bridge never invokes a camera setter. It first obtains the current
    // typed runtime stage, then waits for the real measured/drawn host frame.
    // The port independently checks its binding/controller authority at invocation.
    val setupPresentation = remember(controller,timeline,stagedHost,setupIdentity) {
        object : RecipeSetupPresentation {
            private var pending: CurrentRecipeSetup? = null
            override suspend fun begin(binding: RecipeBindTicket,apply: RecipeApplyTicket?,
                                       step: RecipeSetupStep,stillCurrent: () -> Boolean): RecipeSetupHandle? {
                if (pending != null || !mountedCurrent || !authority.isCurrent() || !stillCurrent()) return null
                if (!timeline.recordSetupStage(binding,apply,step.event)) return null
                refresh()
                val visual = stagedHost.begin(controller,setupIdentity,step.visualTarget(),step.visualStep())
                if (visual == null) {
                    timeline.clearSetupVisual(binding,apply,step.event)
                    setupOutcomes = setupOutcomes + (step to RecipeSetupOutcome.NOT_APPLIED)
                    refresh()
                    return null
                }
                val handle = RecipeSetupHandle()
                val stage = CurrentRecipeSetup(handle,visual,binding,apply,step) {
                    mountedCurrent && authority.isCurrent() && stillCurrent() &&
                        timeline.setupStageCurrent(binding,apply,step.event)
                }
                pending = stage
                try {
                    val acknowledged = stagedHost.awaitVisible(visual,reducedMotion = false,stillCurrent = stage.current)
                    if (!acknowledged || pending !== stage || !stage.current()) {
                        cancel(handle)
                        return null
                    }
                    return handle
                } catch (cancelled: CancellationException) {
                    cancel(handle)
                    throw cancelled
                } catch (_: Exception) {
                    cancel(handle)
                    return null
                } catch (_: OutOfMemoryError) {
                    cancel(handle)
                    return null
                }
            }

            override fun invoked(handle: RecipeSetupHandle): Boolean {
                val stage = pending?.takeIf { it.handle === handle } ?: return false
                if (!stage.current() || !stagedHost.invoked(stage.visual)) {
                    cancel(handle)
                    return false
                }
                stage.invoked = true
                return current(handle)
            }

            override fun current(handle: RecipeSetupHandle): Boolean {
                val stage = pending?.takeIf { it.handle === handle } ?: return false
                // Later async continuations require the same real invoked root as
                // well as this exact runtime and actual controller binding.
                return stage.invoked && stage.current() &&
                    stagedHost.isInvokedCurrent(stage.visual) && stage.current()
            }

            override fun complete(handle: RecipeSetupHandle,outcome: RecipeSetupOutcome) {
                val stage = pending?.takeIf { it.handle === handle } ?: return
                if (!current(handle)) { cancel(handle); return }
                pending = null
                stagedHost.complete(stage.visual,outcome.visualOutcome())
                setupOutcomes = setupOutcomes + (stage.step to outcome)
                timeline.clearSetupVisual(stage.binding,stage.apply,stage.step.event)
                refresh()
            }

            override fun cancel(handle: RecipeSetupHandle) {
                val stage = pending?.takeIf { it.handle === handle } ?: return
                pending = null
                stagedHost.cancel(stage.visual)
                if (mountedCurrent && authority.isCurrent()) {
                    setupOutcomes = setupOutcomes + (stage.step to
                        if (stage.invoked) RecipeSetupOutcome.UNKNOWN else RecipeSetupOutcome.NOT_APPLIED)
                }
                timeline.clearSetupVisual(stage.binding,stage.apply,stage.step.event)
                refresh()
            }
        }
    }

    fun applyFinalSetupEvidence(verified: Boolean) {
        // A later fresh readback can lose previously confirmed hardware state.
        // Do not leave current-looking "verified" chips after a partial frame.
        setupOutcomes = if (verified) RecipeSetupStep.entries.associateWith { step ->
            if (setupOutcomes[step] == RecipeSetupOutcome.ALREADY_SET) RecipeSetupOutcome.ALREADY_SET
            else RecipeSetupOutcome.VERIFIED
        } else setupOutcomes.mapValues { (_,outcome) ->
            if (outcome in setOf(RecipeSetupOutcome.VERIFIED,RecipeSetupOutcome.ALREADY_SET))
                RecipeSetupOutcome.PARTIAL else outcome
        } + (RecipeSetupStep.READBACK to RecipeSetupOutcome.PARTIAL)
    }

    suspend fun applyCurrent(ticket: RecipeBindTicket) {
        val applying = controller.claimApply(ticket) ?: return
        applyTicket = applying
        refresh()
        val actual = try { port.apply(applying,setupPresentation) } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }
        if (actual != null && controller.observeReadback(applying,actual)) {
            applyFinalSetupEvidence(controller.view().readback == RecipeSettingsStatus.SETTINGS_VERIFIED)
        } else {
            timeline.recordSettings(AgentTimelineEvent.CAMERA_SETTINGS_UNAVAILABLE,ticket,applying)
            port.close()
        }
        refresh()
    }

    DisposableEffect(port,lifecycleOwner) {
        val observer = LifecycleEventObserver { _,event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP ||
                event == Lifecycle.Event.ON_DESTROY) {
                // Expected permission prompts are handled before this content mounts by C0.
                // No backgrounded camera recipe can silently restart a binding or shutter.
                port.close()
                showResult = false
                resultBitmap = null
                refresh()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mountedCurrent = false
            actionVisual = null
            stagedHost.clear(controller)
            clearCelebration()
            port.close()
        }
    }
    BackHandler { leave(false) }

    // Logical authority can be revoked by an actual account or foreground-surface
    // change without a lifecycle event (e.g. multi-resume). Keep no camera binding
    // or result preview in that case, including while waiting for EV acceptance.
    LaunchedEffect(port,authority) {
        while (controller.view().phase != RecipeCameraPhase.CLOSED) {
            if (controller.closeIfAuthorityLost()) {
                port.close()
                showResult = false
                resultBitmap = null
                refresh()
                break
            }
            delay(50)
        }
    }

    LaunchedEffect(port) {
        // This effect runs only after the actual recipe content is composed; it
        // supplies a target mount receipt before any CameraX capability/acquisition.
        if (!authority.isCurrent() || !timeline.mounted()) {
            port.close()
            refresh()
            return@LaunchedEffect
        }
        mountedCurrent = true
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            controller.unavailableBeforeBind(RecipeCameraIssue.STORAGE_UNSUPPORTED)
            refresh()
            return@LaunchedEffect
        }
        if (ContextCompat.checkSelfPermission(ctx,Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            controller.unavailableBeforeBind(RecipeCameraIssue.CAMERA_PERMISSION)
            refresh()
            return@LaunchedEffect
        }
        val target = snapshotFlow { preview?.takeIf { measured.width > 0 && measured.height > 0 } }
            .first { it != null } ?: return@LaunchedEffect
        val ticket = controller.beginBinding() ?: return@LaunchedEffect
        bindingTicket = ticket
        refresh()
        when (val result = port.bind(target,ticket,setupPresentation)) {
            is AndroidRecipeBindResult.Failed -> controller.failBinding(ticket,result.issue)
            is AndroidRecipeBindResult.Bound -> {
                if (!controller.observeCapabilities(ticket,result.caps) ||
                    !timeline.recordSetupStage(ticket,null,AgentTimelineEvent.CAMERA_CAPABILITIES_OBSERVED)) {
                    port.close()
                    refresh()
                    return@LaunchedEffect
                }
                refresh()
                if (state.phase == RecipeCameraPhase.BOUND) applyCurrent(ticket)
                else if (state.phase == RecipeCameraPhase.ADJUSTMENT_REQUIRED) {
                    if (!timeline.recordSetupStage(ticket,null,AgentTimelineEvent.CAMERA_ADJUSTMENT_REQUIRED))
                        port.close()
                } else if (state.phase == RecipeCameraPhase.UNSUPPORTED) port.stopBindingUnsupported()
            }
        }
        refresh()
    }

    // Read only current new CameraX evidence; never automatically resubmit a setting or capture.
    LaunchedEffect(port,applyTicket) {
        val applying = applyTicket ?: return@LaunchedEffect
        while (controller.applyCurrent(applying)) {
            val phase = controller.view().phase
            if (phase in setOf(RecipeCameraPhase.PARTIAL,RecipeCameraPhase.READY,RecipeCameraPhase.SAVED,
                    RecipeCameraPhase.CAPTURE_FAILED,RecipeCameraPhase.RENDER_FAILED,RecipeCameraPhase.SAVE_FAILED,
                    RecipeCameraPhase.SAVE_UNKNOWN)) {
                val observation = port.observation(applying)
                metering = if (observation == null) null else port.metering(applying)
                if (observation != null) {
                    if (controller.observeReadback(applying,observation)) {
                        applyFinalSetupEvidence(controller.view().readback == RecipeSettingsStatus.SETTINGS_VERIFIED)
                    }
                } else {
                    timeline.recordSettings(AgentTimelineEvent.CAMERA_SETTINGS_UNAVAILABLE,
                        applying.binding,applying)
                    port.close()
                    refresh()
                    break
                }
                refresh()
            }
            delay(250)
        }
    }

    LaunchedEffect(port,captureTicket,showResult,showOriginal) {
        resultBitmap = null
        val ticket = captureTicket ?: return@LaunchedEffect
        if (showResult) {
            val requestedOriginal = showOriginal
            val decoded = port.previewBitmap(ticket,requestedOriginal)
            // Actual decode is asynchronous. Never display a late private image after
            // a close, revocation, new manual capture or change of preview selection.
            if (showResult && showOriginal == requestedOriginal && captureTicket === ticket &&
                controller.captureCurrent(ticket) && controller.view().phase !in
                setOf(RecipeCameraPhase.CLOSED,RecipeCameraPhase.UNSUPPORTED)) resultBitmap = decoded
            else decoded?.recycle()
        }
    }

    fun recordSave(ticket: RecipeSaveTicket,event: AgentTimelineEvent): Boolean =
        if (ticket.kind == RecipeSaveKind.PRIMARY) timeline.recordCapture(ticket.capture,event)
        else timeline.recordOriginalSave(ticket,event)

    /** Consume a celebration only after the same visible mounted result has its verified
     * receipt in the current composed view. No history, photo, URI or unknown outcome can mint it. */
    LaunchedEffect(pendingCelebration) {
        val pending = pendingCelebration ?: return@LaunchedEffect
        val save = pending.save
        val visibleReceipt = if (save.kind == RecipeSaveKind.PRIMARY)
            state.currentPrimaryReceipt else state.currentOriginalReceipt
        val actual = controller.view()
        val currentReceipt = if (save.kind == RecipeSaveKind.PRIMARY)
            actual.currentPrimaryReceipt else actual.currentOriginalReceipt
        val foreground = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        if (mountedCurrent && foreground && authority.isCurrent() && captureTicket === save.capture &&
            visibleReceipt?.matches(save.prepared) == true && currentReceipt?.matches(save.prepared) == true) {
            val notice = runCatching { UserManager.consentAuthNoticeNow() }.getOrNull()
            val pulse = if (notice != null && !notice.terminal && authority.isCurrent())
                celebration.claimMounted(pending.ticket,celebrationOwner,authority.launchIdentity,
                    foreground = true,mounted = true,displayNotice=notice) else null
            if (pulse != null && authority.isCurrent() && captureTicket === save.capture &&
                UserManager.consentAuthNoticeNow() === notice)
                celebrationPulse = pulse
            else celebration.cancel(pending.ticket,celebrationOwner)
        } else celebration.cancel(pending.ticket,celebrationOwner)
        if (pendingCelebration === pending) pendingCelebration = null
    }

    suspend fun finishLocalSave(ticket: RecipeSaveTicket) {
        // Claiming a writer and recording its actual boundary are separate from success;
        // no write starts if the current target/operation can no longer be observed.
        if (!controller.saveCurrent(ticket) ||
            !recordSave(ticket,AgentTimelineEvent.CAMERA_SAVE_ATTEMPT_STARTED) ||
            !controller.saveCurrent(ticket)) {
            if (controller.finishSave(ticket,RecipeLocalSaveResult.NotSaved(RecipeSaveFailure.NOT_CURRENT)))
                recordSave(ticket,AgentTimelineEvent.CAMERA_SAVE_NOT_SAVED)
            refresh()
            return
        }
        refresh()
        if (!controller.saveCurrent(ticket)) {
            if (controller.finishSave(ticket,RecipeLocalSaveResult.NotSaved(RecipeSaveFailure.NOT_CURRENT)))
                recordSave(ticket,AgentTimelineEvent.CAMERA_SAVE_NOT_SAVED)
            refresh()
            return
        }
        // An optional display challenge is prepared before the actual writer for
        // this exact local save. It never affects the writer or its authorization.
        clearCelebration()
        val displayTicket = if (mountedCurrent && authority.isCurrent())
            celebration.prepare(celebrationOwner,authority.launchIdentity,setOf(SuccessCelebrationKind.ALBUM_SAVE))
            else null
        val source = displayTicket?.let { celebration.attachSource(it.nonce,ticket,
            SuccessCelebrationKind.ALBUM_SAVE,authority.launchIdentity) }
        var displayReady = false
        try {
            val result = try { port.save(ticket) }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { RecipeLocalSaveResult.Unknown(RecipeSaveFailure.UNKNOWN) }
            catch (_: OutOfMemoryError) { RecipeLocalSaveResult.Unknown(RecipeSaveFailure.UNKNOWN) }
            if (controller.finishSave(ticket,result)) {
                // The controller can downgrade a nominal Saved if its exact byte proof
                // or ticket does not match; only the accepted matching receipt is success.
                val accepted = controller.view()
                val receipt = if (ticket.kind == RecipeSaveKind.PRIMARY)
                    accepted.currentPrimaryReceipt else accepted.currentOriginalReceipt
                val notSaved = if (ticket.kind == RecipeSaveKind.PRIMARY)
                    accepted.phase == RecipeCameraPhase.SAVE_FAILED
                    else accepted.originalSaveOutcome is RecipeLocalSaveResult.NotSaved
                val event = when {
                    receipt?.matches(ticket.prepared) == true -> AgentTimelineEvent.CAMERA_SAVE_VERIFIED
                    notSaved -> AgentTimelineEvent.CAMERA_SAVE_NOT_SAVED
                    else -> AgentTimelineEvent.CAMERA_SAVE_UNKNOWN
                }
                val recorded = recordSave(ticket,event)
                refresh()
                val foreground = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                if (recorded && event == AgentTimelineEvent.CAMERA_SAVE_VERIFIED &&
                    displayTicket != null && source != null && mountedCurrent && foreground &&
                    authority.isCurrent() && captureTicket === ticket.capture &&
                    celebration.publishVerified(source,ticket,SuccessCelebrationFact.ALBUM_OUTPUT_READBACK,
                        authority.launchIdentity,foreground = true)) {
                    pendingCelebration = RecipeSaveCelebration(displayTicket,ticket)
                    displayReady = true
                }
            }
        } finally {
            if (!displayReady && displayTicket != null) celebration.cancel(displayTicket,celebrationOwner)
        }
        refresh()
    }

    fun failCurrentCapture(ticket: RecipeCaptureTicket,reason: RecipeCameraIssue) {
        if (controller.failCapture(ticket,reason))
            timeline.recordCapture(ticket,AgentTimelineEvent.CAMERA_CAPTURE_FAILED)
    }

    fun manualShutter() {
        val applying = applyTicket ?: return
        val observation = port.observation(applying) ?: return
        val ticket = controller.claimShutter(applying,observation) ?: run { refresh(); return }
        if (!timeline.acceptCapture(ticket) || !controller.captureCurrent(ticket)) {
            controller.failCapture(ticket,RecipeCameraIssue.NOT_CURRENT)
            refresh()
            return
        }
        captureTicket = ticket
        clearCelebration()
        showResult = false
        resultBitmap = null
        refresh()
        scope.launch {
            try {
                val result = port.captureAndPrepare(ticket,::refresh)
                if (result == null) failCurrentCapture(ticket,RecipeCameraIssue.CAPTURE_FAILED)
                else if (controller.finishProcessing(ticket,result)) {
                    refresh()
                    if (state.phase == RecipeCameraPhase.PROCESSED) {
                        if (!timeline.recordCapture(ticket,AgentTimelineEvent.CAMERA_CAPTURE_PREPARED)) {
                            port.close()
                            refresh()
                            return@launch
                        }
                        val save = controller.claimPrimarySave(ticket)
                        if (save != null) {
                            refresh()
                            finishLocalSave(save)
                        }
                    } else if (state.phase == RecipeCameraPhase.RENDER_FAILED) {
                        timeline.recordCapture(ticket,AgentTimelineEvent.CAMERA_RENDER_FAILED)
                    }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                failCurrentCapture(ticket,RecipeCameraIssue.CAPTURE_FAILED)
            } catch (_: OutOfMemoryError) {
                failCurrentCapture(ticket,RecipeCameraIssue.MEMORY_LIMIT)
            }
            refresh()
        }
    }

    fun saveOriginal() {
        val capture = captureTicket ?: return
        val ticket = controller.claimOriginalSave(capture) ?: return
        if (!timeline.acceptOriginalSave(ticket) || !controller.saveCurrent(ticket)) {
            controller.finishSave(ticket,RecipeLocalSaveResult.NotSaved(RecipeSaveFailure.NOT_CURRENT))
            refresh()
            return
        }
        refresh()
        scope.launch { finishLocalSave(ticket) }
    }

    val savedUri = (state.currentPrimaryReceipt ?: state.currentOriginalReceipt)?.row?.uri
        ?.takeIf(::isRecipeMediaItem)?.let(Uri::parse)
    val usable = state.phase != RecipeCameraPhase.CLOSED && state.phase != RecipeCameraPhase.UNSUPPORTED
    val configured = usable && state.readback == RecipeSettingsStatus.SETTINGS_VERIFIED
    val busy = state.phase in setOf(RecipeCameraPhase.CAPTURING,RecipeCameraPhase.PROCESSING,RecipeCameraPhase.SAVING)
    Box(Modifier.fillMaxSize().background(AppColor.background).testTag("agentRecipeCamera")) {
        CameraLight(glass)
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                CameraRoundButton(glass,Icons.Rounded.ArrowBack,"返回",onClick = { leave(false) })
                Column(Modifier.weight(1f).padding(horizontal = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("拍照 · 本次预设",fontSize = 18.sp,fontWeight = FontWeight.SemiBold,color = AppColor.textPrimary)
                    if (recipe.approximateBrandLook) Text("本机影调近似，不是官方相机配置",fontSize = 11.sp,color = AppColor.textSecondary)
                }
                TextButton(onClick = { leave(true) }) { Text("普通相机",color = AppColor.accent,fontSize = 12.sp) }
            }
            val desired = String.format(Locale.ROOT,"%+.1f",recipe.desiredEvTenths / 10.0)
            val actual = state.resolution?.let { String.format(Locale.ROOT,"%+.2f",it.deviceEv) }
            val currentStep = RecipeSetupStep.entries.firstOrNull { it.event == actionVisual?.event }
            Surface(shape = RoundedCornerShape(22.dp),color = AppColor.backgroundElevated) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp,vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    // Stable, measured controls. Focus and markers follow the real
                    // CameraX calls and receipts; no timer can advance the sequence.
                    Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        RecipeControl("滤镜",recipe.localLookLabel + " " + recipe.strengthPercent + "%",
                            currentStep == RecipeSetupStep.LOOK,setupOutcomes[RecipeSetupStep.LOOK],
                            Modifier.weight(1.45f).agentVisualAnchor(stagedHost,AgentVisualTarget.CAMERA_LOOK,setupIdentity),
                            setting = recipe.strengthPercent / 100f)
                        RecipeControl("白平衡","自动",currentStep == RecipeSetupStep.CONTROL_RESET,
                            setupOutcomes[RecipeSetupStep.CONTROL_RESET],
                            Modifier.weight(.95f).agentVisualAnchor(stagedHost,AgentVisualTarget.CAMERA_AUTO,setupIdentity))
                        RecipeControl("焦段","1×",currentStep == RecipeSetupStep.ZOOM,
                            setupOutcomes[RecipeSetupStep.ZOOM],
                            Modifier.weight(.75f).agentVisualAnchor(stagedHost,AgentVisualTarget.CAMERA_ZOOM,setupIdentity))
                        RecipeControl("曝光 EV",if (configured) actual ?: desired else desired,
                            currentStep == RecipeSetupStep.EV,setupOutcomes[RecipeSetupStep.EV],
                            Modifier.weight(1f).agentVisualAnchor(stagedHost,AgentVisualTarget.CAMERA_EXPOSURE,setupIdentity),
                            setting = (((state.resolution?.deviceEv?.toFloat() ?: recipe.desiredEvTenths / 10f)
                                + 2f) / 4f).coerceIn(0f,1f), neutral = .5f)
                    }
                    val detail = when (currentStep) {
                        RecipeSetupStep.BIND -> "打开后置相机 · 4:3"
                        RecipeSetupStep.LOOK -> "选择" + recipe.localLookLabel + " · 强度 " + recipe.strengthPercent + "%"
                        RecipeSetupStep.CONTROL_RESET -> "快门、ISO、白平衡交给相机自动调节"
                        RecipeSetupStep.ZOOM -> "切换到 1×"
                        RecipeSetupStep.EV -> "曝光补偿 $desired EV" + (actual?.let { " · 设备档位 $it" } ?: "")
                        RecipeSetupStep.READBACK -> "核对滤镜、焦段与曝光"
                        null -> if (configured && !busy) metering?.let { "实时测光 · " + it.label() }
                            ?: "快门与 ISO 自动" else "后置 4:3 · 快门与 ISO 自动"
                    }
                    Text(detail, Modifier.padding(top = 6.dp).testTag("recipeControlDetail"),
                        fontSize = 12.sp,color = AppColor.textPrimary)
                    Text("单拍 · 不启用 HDR 和夜景合成",
                        fontSize = 11.sp,color = AppColor.textSecondary)
                }
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(vertical = 8.dp),
                contentAlignment = Alignment.Center) {
                val width = minOf(maxWidth,maxHeight * .75f)
                Box(Modifier.width(width).height(width * 4f / 3f).clipToBounds().background(Color.Black)
                    .agentVisualAnchor(stagedHost,AgentVisualTarget.CAMERA_PREVIEW,setupIdentity),
                    contentAlignment = Alignment.Center) {
                    if (usable) AndroidView(
                        factory = { c ->
                            PreviewView(c).apply {
                                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                                scaleType = PreviewView.ScaleType.FILL_CENTER
                            }
                        },
                        update = { preview = it },
                        modifier = Modifier.fillMaxSize().onSizeChanged { measured = it }.testTag("recipeLivePreview")
                    )
                    if (state.phase == RecipeCameraPhase.ADJUSTMENT_REQUIRED) {
                        Surface(shape = RoundedCornerShape(16.dp),color = AppColor.backgroundElevated) {
                            Column(Modifier.padding(18.dp),horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("设备曝光档位需要调整",fontWeight = FontWeight.SemiBold,color = AppColor.textPrimary)
                                Text("你请求 $desired EV，设备实际 $actual EV",fontSize = 12.sp,color = AppColor.textSecondary)
                                TextButton(onClick = {
                                    val ticket = bindingTicket
                                    if (ticket != null && controller.confirmAdjustment(ticket)) {
                                        refresh()
                                        scope.launch { applyCurrent(ticket) }
                                    }
                                }) { Text("接受设备档位") }
                            }
                        }
                    }
                }
            }
            Text("预览：" + when (previewMethod) {
                CameraFilterPreview.Method.GPU_LUT -> "已配置 GPU 影调"
                CameraFilterPreview.Method.APPROXIMATE_MATRIX -> "兼容近似影调"
                CameraFilterPreview.Method.ORIGINAL -> "原色"
                null -> "未核验"
            },color = AppColor.textSecondary,fontSize = 11.sp)
            Text(actionVisual?.stepLabel ?: recipeCameraStatus(state),
                color = if (configured && !busy) AppColor.accent else AppColor.textPrimary,
                fontSize = 13.sp,modifier = Modifier.padding(vertical = 6.dp).testTag("recipeCameraStatus"))
            if (state.originalSaveOutcome != null) Text(when (state.originalSaveOutcome) {
                is RecipeLocalSaveResult.Saved -> "原色照片已另存（已移除定位元数据）"
                is RecipeLocalSaveResult.NotSaved -> "原色另存未完成"
                else -> "原色另存结果未确认，不会自动重试"
            },fontSize = 12.sp,color = AppColor.textSecondary)
            Row(horizontalArrangement = Arrangement.Center) {
                if (captureTicket?.let(port::hasCurrentOriginal) == true && !busy && state.phase in setOf(RecipeCameraPhase.SAVED,
                        RecipeCameraPhase.RENDER_FAILED,RecipeCameraPhase.SAVE_FAILED,RecipeCameraPhase.SAVE_UNKNOWN)) {
                    TextButton(onClick = { showOriginal = true; showResult = true }) { Text("查看本次原片") }
                }
                if (state.canSaveOriginal) TextButton(onClick = ::saveOriginal) {
                    Text("保存原色（去定位元数据）")
                }
            }
            CameraShutterRowV2(backdrop = glass,aiMotion = aiMotion,latestPhotoUri = savedUri,
                capturing = busy,front = false,canFlip = false,longPressBurstEnabled = false,
                shutterEnabled = state.canShutter && configured && !busy,
                galleryEnabled = savedUri != null && !busy,
                galleryLabel = if (state.currentPrimaryReceipt != null) "本次成片" else "本次原色",
                onOpenGallery = {
                    if (savedUri != null) {
                        showOriginal = state.currentPrimaryReceipt == null
                        showResult = true
                    }
                },
                onShutter = ::manualShutter,onFlip = {})
        }
        // Nonintercepting page-edge light for real active manual camera receipts;
        // the optional celebration is a separate one-shot from verified album bytes.
        if (mountedCurrent && authority.isCurrent()) {
            AgentActionVisualOverlay(actionVisual,reducedMotion = false,
                modifier = Modifier.matchParentSize(),stagedHost = stagedHost)
            if (configured && state.canShutter && state.phase == RecipeCameraPhase.READY &&
                recordedSettings == AgentTimelineEvent.CAMERA_SETTINGS_VERIFIED && actionVisual == null) {
                AgentRimNotice(controller,"已调好，按快门拍照",156.dp,Modifier.matchParentSize())
            }
            SuccessCelebrationOverlay(celebrationPulse,reducedMotion = false,modifier = Modifier.matchParentSize())
        }
    }
    if (showResult && usable && captureTicket?.let(controller::captureCurrent) == true) Dialog(onDismissRequest = { showResult = false; resultBitmap = null }) {
        SuccessCelebrationRecipeDialogLayer(recipeOwnerView)
        Surface(shape = RoundedCornerShape(20.dp),color = AppColor.backgroundElevated) {
            Column(Modifier.fillMaxWidth().padding(14.dp),horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (showOriginal) "本次原色预览" else "本次成片预览",color = AppColor.textPrimary,fontWeight = FontWeight.SemiBold)
                val bitmap = resultBitmap
                if (bitmap != null) Image(bitmap.asImageBitmap(),"本次照片",Modifier.fillMaxWidth().heightIn(max = 440.dp),
                    contentScale = ContentScale.Fit)
                else Text("本次照片预览未就绪或已失效",color = AppColor.textSecondary)
                Row(horizontalArrangement = Arrangement.Center) {
                    TextButton(onClick = { showOriginal = true }) { Text("原色") }
                    if (state.currentPrimaryReceipt != null) TextButton(onClick = { showOriginal = false }) { Text("成片") }
                    TextButton(onClick = { showResult = false; resultBitmap = null }) { Text("关闭") }
                }
            }
        }
    }
}

@Composable
private fun RecipeControl(label: String, value: String, active: Boolean,
    outcome: RecipeSetupOutcome?, modifier: Modifier, setting: Float = 1f, neutral: Float = 0f) {
    val background by animateColorAsState(if (active) AppColor.accentSoft else Color.Transparent,
        tween(150),label = "参数焦点")
    val completed = outcome == RecipeSetupOutcome.VERIFIED || outcome == RecipeSetupOutcome.ALREADY_SET
    val progress by animateFloatAsState(if (completed || active) setting else neutral,
        tween(260),label = "参数刻度")
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(background)
        .padding(horizontal = 3.dp,vertical = 5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label + (if (completed) " ✓" else ""),color = if (active || completed) AppColor.accent
            else AppColor.textSecondary,fontSize = 10.sp,maxLines = 1)
        Text(value,fontWeight = FontWeight.Medium,color = AppColor.textPrimary,fontSize = 12.sp,
            maxLines = 1,overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        Box(Modifier.fillMaxWidth().padding(top = 4.dp).height(2.dp)
            .clip(RoundedCornerShape(2.dp)).background(AppColor.stroke)) {
            Spacer(Modifier.fillMaxHeight().fillMaxWidth(progress)
                .background(if (completed || active) AppColor.accent else AppColor.textSecondary))
        }
    }
}

private fun recipeCameraStatus(state: RecipeCameraView): String = when (state.phase) {
    RecipeCameraPhase.IDLE, RecipeCameraPhase.BINDING -> "正在准备真实相机"
    RecipeCameraPhase.BOUND, RecipeCameraPhase.APPLYING -> "正在设置并核验设备参数"
    RecipeCameraPhase.ADJUSTMENT_REQUIRED -> "等待确认实际设备曝光档位"
    RecipeCameraPhase.PARTIAL -> "设备参数尚未完整核验，快门暂不可用"
    RecipeCameraPhase.UNSUPPORTED -> when (state.issue) {
        RecipeCameraIssue.CAMERA_PERMISSION -> "未取得相机权限，请返回"
        RecipeCameraIssue.STORAGE_UNSUPPORTED -> "系统版本不支持本次安全相册保存"
        RecipeCameraIssue.MEMORY_LIMIT -> "当前设备内存或像素范围不足"
        RecipeCameraIssue.INVALID_GEOMETRY -> "设备未能核实 4:3 取景与输出"
        RecipeCameraIssue.PREVIEW_UNAVAILABLE -> "本机滤镜预览尚不可用"
        else -> "该设备目前无法核实本次预设：" + (state.capabilityFailure?.name ?: "相机绑定失败")
    }
    RecipeCameraPhase.READY -> if (state.readback == RecipeSettingsStatus.SETTINGS_VERIFIED)
        "参数已核验，点按快门"
    else "当前参数待核验，快门暂不可用"
    RecipeCameraPhase.CAPTURING -> "正在拍摄本次照片"
    RecipeCameraPhase.PROCESSING, RecipeCameraPhase.PROCESSED -> "正在本机处理照片"
    RecipeCameraPhase.SAVING -> "正在本机保存并读回"
    RecipeCameraPhase.SAVED -> if (state.readback == RecipeSettingsStatus.SETTINGS_VERIFIED)
        "本次成片已保存并核验，可主动拍下一张"
    else "本次成片已保存并核验；当前参数待核验"
    RecipeCameraPhase.CAPTURE_FAILED -> "本次拍摄未确认，请勿重复当前请求"
    RecipeCameraPhase.RENDER_FAILED -> "滤镜成片未完成；可查看原片或另存可用原色"
    RecipeCameraPhase.SAVE_FAILED -> "本次成片未保存；可查看本次原片"
    RecipeCameraPhase.SAVE_UNKNOWN -> "本次保存结果未确认，不会自动重试"
    RecipeCameraPhase.CLOSED -> if (state.issue == RecipeCameraIssue.SAVE_UNKNOWN)
        "本次保存结果未确认，不会自动重试；相机预设已失效" else "本次拍摄预设已失效，请返回重新选择"
}
