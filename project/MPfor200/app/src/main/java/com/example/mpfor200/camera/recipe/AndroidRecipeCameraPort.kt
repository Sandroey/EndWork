package com.example.mpfor200.camera.recipe

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorSpace
import android.graphics.Matrix
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.media.ExifInterface
import android.os.Build
import android.os.SystemClock
import android.util.Rational
import android.util.Size
import android.view.TextureView
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.TorchState
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.ViewPort
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.example.mpfor200.agent.photography.AgentCameraReadback
import com.example.mpfor200.agent.photography.AgentRecipeLook
import com.example.mpfor200.agent.photography.RecipeDeviceCaps
import com.example.mpfor200.agent.photography.RecipeFuture
import com.example.mpfor200.agent.photography.RecipeReadback
import com.example.mpfor200.agent.photography.RecipeRestrictionReadback
import com.example.mpfor200.agent.photography.RecipeSettingsStatus
import com.example.mpfor200.agent.session.AgentTimelineEvent
import com.example.mpfor200.ui.effects.AgentActionVisualState
import com.example.mpfor200.camera.fx.CameraFilterPreview
import com.example.mpfor200.imaging.CameraLook
import com.example.mpfor200.imaging.CameraTone
import com.example.mpfor200.imaging.CameraTonePalette
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlin.math.roundToInt
import kotlin.math.abs

/** Typed, redacted receipt bridge into the exact current Main Agent camera target.
 * All callbacks occur on Main, and carry only opaque controller tickets and event codes.
 * The runtime's observations never themselves grant camera/storage authority. */
internal interface RecipeCameraTimeline {
    fun mounted(): Boolean
    fun visualState(): AgentActionVisualState?
    fun setupVisualIdentity(): Any
    fun recordSetupStage(binding: RecipeBindTicket,apply: RecipeApplyTicket?,event: AgentTimelineEvent): Boolean
    fun setupStageCurrent(binding: RecipeBindTicket,apply: RecipeApplyTicket?,event: AgentTimelineEvent): Boolean
    fun clearSetupVisual(binding: RecipeBindTicket,apply: RecipeApplyTicket?,event: AgentTimelineEvent)
    fun recordSettings(event: AgentTimelineEvent,binding: RecipeBindTicket?,apply: RecipeApplyTicket?): Boolean
    fun acceptCapture(ticket: RecipeCaptureTicket): Boolean
    fun recordCapture(ticket: RecipeCaptureTicket,event: AgentTimelineEvent): Boolean
    fun acceptOriginalSave(ticket: RecipeSaveTicket): Boolean
    fun recordOriginalSave(ticket: RecipeSaveTicket,event: AgentTimelineEvent): Boolean
}

/** Real ordered setup boundaries. The UI may describe/request presentation of one
 * actual supported effect, but only this port can execute it. */
internal enum class RecipeSetupStep(val event: AgentTimelineEvent) {
    BIND(AgentTimelineEvent.CAMERA_BIND_ATTEMPT_STARTED),
    LOOK(AgentTimelineEvent.CAMERA_LOOK_CONFIGURE_STARTED),
    CONTROL_RESET(AgentTimelineEvent.CAMERA_CONTROL_RESET_STARTED),
    ZOOM(AgentTimelineEvent.CAMERA_ZOOM_APPLY_STARTED),
    EV(AgentTimelineEvent.CAMERA_EV_APPLY_STARTED),
    READBACK(AgentTimelineEvent.CAMERA_READBACK_WAITING)
}
internal enum class RecipeSetupOutcome { VERIFIED, ALREADY_SET, PARTIAL, NOT_APPLIED, UNKNOWN }
internal class RecipeSetupHandle internal constructor()
internal interface RecipeSetupPresentation {
    suspend fun begin(binding: RecipeBindTicket,apply: RecipeApplyTicket?,step: RecipeSetupStep,
                      stillCurrent: () -> Boolean): RecipeSetupHandle?
    fun invoked(handle: RecipeSetupHandle): Boolean
    fun current(handle: RecipeSetupHandle): Boolean
    fun complete(handle: RecipeSetupHandle,outcome: RecipeSetupOutcome)
    fun cancel(handle: RecipeSetupHandle)
}

internal sealed interface AndroidRecipeBindResult {
    data class Bound(val caps: RecipeDeviceCaps) : AndroidRecipeBindResult
    data class Failed(val issue: RecipeCameraIssue) : AndroidRecipeBindResult
}

private val recipeCleanup = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

/** Standalone CameraX port. No entry Activity, permission, location or network dependency. */
@OptIn(ExperimentalCamera2Interop::class)
internal class AndroidRecipeCameraPort(
    context: Context,
    private val lifecycleOwner: LifecycleOwner,
    private val authority: RecipeCameraAuthority,
    private val controller: AgentRecipeSessionController,
    private val timeline: RecipeCameraTimeline
) {
    private val app = context.applicationContext
    private val mainExecutor = ContextCompat.getMainExecutor(app)
    private val active = AtomicBoolean(true)
    private val frozenRecipe = authority.recipe
    private val frozenLaunch = authority.launchIdentity
    private val previewReceipt = AtomicReference<CameraFilterPreview.ConfigurationReceipt?>(null)
    private val owned = LinkedHashSet<File>()
    private val filesLock = Any()
    private var fileUsers = 0
    private val mediaWriter = RecipeLocalMediaWriter(AndroidRecipeMediaPort(app))

    private data class Frame(
        val number: Long, val receivedAt: Long, val ae: Int?, val awb: Int?,
        val aeLock: Boolean?, val awbLock: Boolean?, val flash: Int?,
        val iso: Int?, val exposureNs: Long?
    )
    private class Bound(
        val identity: Any, val provider: ProcessCameraProvider, val camera: Camera,
        val preview: Preview, val capture: ImageCapture, val view: PreviewView,
        val rotation: Int, val frames: AtomicReference<Frame?>
    ) {
        var filter: CameraFilterPreview? = null
        var look: CameraTone.PreviewLook? = null
        var zoomFuture = RecipeFuture.NOT_OBSERVED
        var evFuture = RecipeFuture.NOT_OBSERVED
        var clearFuture = RecipeFuture.NOT_OBSERVED
        var torchOff = false
        var appliedFrame = Long.MAX_VALUE
        var applyTicket: RecipeApplyTicket? = null
    }
    private class PrivateArtifacts(val capture: RecipeCaptureTicket, val raw: File,
                                   val original: File?, val primary: File?)
    private class FutureValue<T>(val value: T?)
    @Volatile private var bound: Bound? = null
    @Volatile private var artifacts: PrivateArtifacts? = null

    private fun current(): Boolean = active.get() && try {
        authority.isCurrent() && authority.recipe === frozenRecipe && authority.launchIdentity === frozenLaunch
    } catch (_: Exception) { false }
    private fun foreground(): Boolean = current() &&
        lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
        ContextCompat.checkSelfPermission(app,Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private suspend fun <T> await(future: ListenableFuture<T>, ownedFuture: Boolean): FutureValue<T>? =
        withTimeoutOrNull(4000L) {
            suspendCancellableCoroutine { c ->
                future.addListener({
                    if (c.isActive) {
                        val value = try { FutureValue(future.get()) } catch (_: Exception) { null }
                        c.resume(value)
                    }
                },mainExecutor)
                if (ownedFuture) c.invokeOnCancellation { future.cancel(false) }
            }
        }

    /** The renderer's finite real-frame acknowledgment is necessary, never sufficient:
     * re-check the actual hardware/session scope before and after it marks invocation. */
    private suspend fun stageForEffect(presentation: RecipeSetupPresentation,binding: RecipeBindTicket,
                                       apply: RecipeApplyTicket?,step: RecipeSetupStep,
                                       stillCurrent: () -> Boolean): RecipeSetupHandle? {
        if (!stillCurrent()) return null
        val handle = presentation.begin(binding,apply,step,stillCurrent) ?: return null
        if (!stillCurrent() || !presentation.invoked(handle) ||
            !presentation.current(handle) || !stillCurrent()) {
            presentation.cancel(handle)
            return null
        }
        return handle
    }

    suspend fun bind(view: PreviewView, ticket: RecipeBindTicket,
                     presentation: RecipeSetupPresentation): AndroidRecipeBindResult = try {
        bindChecked(view,ticket,presentation)
    } catch (cancel: CancellationException) {
        bound?.let(::releaseBinding)
        throw cancel
    } catch (_: Exception) {
        bound?.let(::releaseBinding)
        AndroidRecipeBindResult.Failed(RecipeCameraIssue.BIND_FAILED)
    } catch (_: OutOfMemoryError) {
        bound?.let(::releaseBinding)
        AndroidRecipeBindResult.Failed(RecipeCameraIssue.MEMORY_LIMIT)
    }

    // The outer boundary includes the provider acquisition and use-case builders,
    // even before there are any bound use cases to release.
    private suspend fun bindChecked(view: PreviewView,ticket: RecipeBindTicket,
                                    presentation: RecipeSetupPresentation): AndroidRecipeBindResult {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q)
            return AndroidRecipeBindResult.Failed(RecipeCameraIssue.STORAGE_UNSUPPORTED)
        if (!foreground() || !controller.bindingCurrent(ticket))
            return AndroidRecipeBindResult.Failed(RecipeCameraIssue.NOT_CURRENT)
        if (view.width <= 0 || view.height <= 0)
            return AndroidRecipeBindResult.Failed(RecipeCameraIssue.PREVIEW_UNAVAILABLE)
        val rotation = view.display?.rotation
            ?: return AndroidRecipeBindResult.Failed(RecipeCameraIssue.PREVIEW_UNAVAILABLE)
        val bindStage = stageForEffect(presentation,ticket,null,RecipeSetupStep.BIND) {
            foreground() && controller.bindingCurrent(ticket) &&
                view.isAttachedToWindow && view.width > 0 && view.height > 0 &&
                view.display?.rotation == rotation
        } ?: return AndroidRecipeBindResult.Failed(RecipeCameraIssue.PREVIEW_UNAVAILABLE)
        var openStage: RecipeSetupHandle? = bindStage
        try {
        val provider = await(ProcessCameraProvider.getInstance(app),false)?.value
            ?: return AndroidRecipeBindResult.Failed(RecipeCameraIssue.CAMERA_UNAVAILABLE)
        if (!foreground() || !controller.bindingCurrent(ticket) || !presentation.current(bindStage))
            return AndroidRecipeBindResult.Failed(RecipeCameraIssue.NOT_CURRENT)
        val identity = Any()
        val frames = AtomicReference<Frame?>(null)
        val previewBuilder = Preview.Builder().setResolutionSelector(resolutions(preview = true))
        Camera2Interop.Extender(previewBuilder).setSessionCaptureCallback(
            object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest,
                                                result: TotalCaptureResult) {
                    if (!current()) return
                    frames.set(Frame(result.frameNumber,SystemClock.elapsedRealtime(),
                        result.get(CaptureResult.CONTROL_AE_MODE),result.get(CaptureResult.CONTROL_AWB_MODE),
                        result.get(CaptureResult.CONTROL_AE_LOCK),result.get(CaptureResult.CONTROL_AWB_LOCK),
                        result.get(CaptureResult.FLASH_MODE) ?: request.get(CaptureRequest.FLASH_MODE),
                        result.get(CaptureResult.SENSOR_SENSITIVITY),
                        result.get(CaptureResult.SENSOR_EXPOSURE_TIME)))
                }
            })
        val preview = previewBuilder.build().also { it.surfaceProvider = view.surfaceProvider }
        val capture = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .setResolutionSelector(resolutions(preview = false))
            .setOutputFormat(ImageCapture.OUTPUT_FORMAT_JPEG)
            .setTargetRotation(rotation)
            .build().also { it.flashMode = ImageCapture.FLASH_MODE_OFF }
        val group = UseCaseGroup.Builder()
            .setViewPort(ViewPort.Builder(Rational(3,4),rotation).setScaleType(ViewPort.FILL_CENTER).build())
            .addUseCase(preview).addUseCase(capture).build()
        try {
            if (!provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA))
                return AndroidRecipeBindResult.Failed(RecipeCameraIssue.CAMERA_UNAVAILABLE)
            if (!foreground() || !controller.bindingCurrent(ticket) || !presentation.current(bindStage) ||
                !view.isAttachedToWindow || view.width <= 0 || view.height <= 0 || view.display?.rotation != rotation)
                return AndroidRecipeBindResult.Failed(RecipeCameraIssue.NOT_CURRENT)
            val camera = provider.bindToLifecycle(lifecycleOwner,CameraSelector.DEFAULT_BACK_CAMERA,group)
            val b = Bound(identity,provider,camera,preview,capture,view,rotation,frames)
            bound = b
            if (!boundCurrent(b)) return bindFailed(b,RecipeCameraIssue.NOT_CURRENT)
            val cameraSize = withTimeoutOrNull(3000L) {
                while (boundCurrent(b)) {
                    val size = capture.resolutionInfo?.resolution
                    if (size != null && preview.resolutionInfo != null) return@withTimeoutOrNull size
                    delay(30)
                }
                null
            } ?: return bindFailed(b,RecipeCameraIssue.CAPABILITY_UNAVAILABLE)
            if (!recipeSafeDimensions(cameraSize.width,cameraSize.height) ||
                !enoughMemory(cameraSize.width,cameraSize.height))
                return bindFailed(b,RecipeCameraIssue.MEMORY_LIMIT)
            if (!actualAspectFourThree(b)) return bindFailed(b,RecipeCameraIssue.INVALID_GEOMETRY)
            if (!presentation.current(bindStage)) return bindFailed(b,RecipeCameraIssue.NOT_CURRENT)
            // Actual use-case binding and 4:3 crop, not yet a complete recipe.
            presentation.complete(bindStage,RecipeSetupOutcome.VERIFIED)
            openStage = null
            val actualLook = localLook() ?: return bindFailed(b,RecipeCameraIssue.PREVIEW_UNAVAILABLE)
            val lookStage = stageForEffect(presentation,ticket,null,RecipeSetupStep.LOOK) {
                boundCurrent(b) && controller.bindingCurrent(ticket)
            } ?: return bindFailed(b,RecipeCameraIssue.PREVIEW_UNAVAILABLE)
            openStage = lookStage
            val requested = if (frozenRecipe.look == AgentRecipeLook.ORIGINAL) null else
                withContext(Dispatchers.Default) {
                    CameraTone.buildPreview(actualLook,frozenRecipe.strengthPercent / 100f,CameraTonePalette.Neutral)
                }
            if (!boundCurrent(b) || !presentation.current(lookStage)) {
                requested?.lutBitmap?.recycle()
                return bindFailed(b,RecipeCameraIssue.NOT_CURRENT)
            }
            b.look = requested
            b.filter = CameraFilterPreview(view) { receipt ->
                if (bound === b && current()) previewReceipt.set(receipt)
            }.also { it.show(requested) }
            val ready = withTimeoutOrNull(4500L) {
                while (boundCurrent(b)) {
                    if (previewConfigured(b) && camera.cameraInfo.zoomState.value != null) return@withTimeoutOrNull true
                    delay(40)
                }
                false
            } == true
            if (!ready) return bindFailed(b,RecipeCameraIssue.PREVIEW_UNAVAILABLE)
            if (!presentation.current(lookStage)) return bindFailed(b,RecipeCameraIssue.NOT_CURRENT)
            val caps = actualCaps(b) ?: return bindFailed(b,RecipeCameraIssue.CAPABILITY_UNAVAILABLE)
            // Only actual configured/streaming look preview. No still pixels exist yet.
            presentation.complete(lookStage,RecipeSetupOutcome.VERIFIED)
            openStage = null
            return AndroidRecipeBindResult.Bound(caps)
        } catch (cancel: CancellationException) {
            bound?.let(::releaseBinding)
            runCatching { provider.unbind(preview,capture) }
            throw cancel
        } catch (_: Exception) {
            bound?.let(::releaseBinding)
            runCatching { provider.unbind(preview,capture) }
            return AndroidRecipeBindResult.Failed(RecipeCameraIssue.BIND_FAILED)
        } catch (_: OutOfMemoryError) {
            bound?.let(::releaseBinding)
            runCatching { provider.unbind(preview,capture) }
            return AndroidRecipeBindResult.Failed(RecipeCameraIssue.MEMORY_LIMIT)
        }
        } finally {
            openStage?.let(presentation::cancel)
        }
    }

    private fun resolutions(preview: Boolean): ResolutionSelector = ResolutionSelector.Builder()
        .setAspectRatioStrategy(AspectRatioStrategy(AspectRatio.RATIO_4_3,AspectRatioStrategy.FALLBACK_RULE_NONE))
        .setResolutionStrategy(ResolutionStrategy(if (preview) Size(1440,1080) else Size(4096,3072),
            ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
        .setResolutionFilter { sizes, _ -> sizes.filter { recipeSafeDimensions(it.width,it.height) } }
        .build()

    private fun bindFailed(b: Bound, issue: RecipeCameraIssue): AndroidRecipeBindResult.Failed {
        releaseBinding(b)
        return AndroidRecipeBindResult.Failed(issue)
    }

    private fun localLook(): CameraLook? = CameraLook.options(false).singleOrNull {
        it.id == frozenRecipe.look.id && it.label == frozenRecipe.localLookLabel &&
            !it.cloudOnly && !it.backlightOnly
    }

    private fun boundCurrent(b: Bound): Boolean = try {
        foreground() && bound === b && b.view.display?.rotation == b.rotation &&
            b.provider.isBound(b.preview) && b.provider.isBound(b.capture)
    } catch (_: Exception) { false }

    private fun actualAspectFourThree(b: Bound): Boolean {
        fun valid(info: androidx.camera.core.ResolutionInfo?): Boolean {
            val size = info?.resolution ?: return false
            val crop = info.cropRect
            return info.rotationDegrees in listOf(0,90,180,270) &&
                crop.left >= 0 && crop.top >= 0 && crop.right <= size.width && crop.bottom <= size.height &&
                recipeFourThree(crop.width(),crop.height())
        }
        return valid(b.preview.resolutionInfo) && valid(b.capture.resolutionInfo)
    }

    private fun previewConfigured(b: Bound): Boolean {
        // Texture availability can change without a global-layout callback. This
        // probe is recipe-only and checks the actual current descendant target.
        b.filter?.refreshConfiguration()
        val receipt = previewReceipt.get() ?: return false
        val texture = receipt.targetIdentity as? TextureView ?: return false
        return receipt.requested === b.look && texture.isAvailable && texture.isAttachedToWindow &&
            receipt.width > 0 && receipt.height > 0 && texture.width == receipt.width &&
            texture.height == receipt.height && b.view.previewStreamState.value == PreviewView.StreamState.STREAMING
    }

    fun previewMethod(): CameraFilterPreview.Method? = try {
        bound?.takeIf(::previewConfigured)?.let { previewReceipt.get()?.method }
    } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }

    private fun actualCaps(b: Bound): RecipeDeviceCaps? {
        if (!boundCurrent(b)) return null
        val info = b.camera.cameraInfo
        val c2 = Camera2CameraInfo.from(info)
        val zoom = info.zoomState.value ?: return null
        val ev = info.exposureState
        val step = ev.exposureCompensationStep
        return RecipeDeviceCaps(
            c2.getCameraCharacteristic(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK,
            zoom.minZoomRatio,zoom.maxZoomRatio,
            c2.getCameraCharacteristic(CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES)
                ?.contains(CaptureRequest.CONTROL_AE_MODE_ON) == true,
            c2.getCameraCharacteristic(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES)
                ?.contains(CaptureRequest.CONTROL_AWB_MODE_AUTO) == true,
            actualAspectFourThree(b),previewConfigured(b),ev.isExposureCompensationSupported,
            step.numerator,step.denominator,ev.exposureCompensationRange.lower,ev.exposureCompensationRange.upper,b.identity
        )
    }

    suspend fun apply(ticket: RecipeApplyTicket,presentation: RecipeSetupPresentation): RecipeReadback? {
        val b = bound ?: return null
        if (!boundCurrent(b) || !controller.applyCurrent(ticket) ||
            ticket.expectation.boundCameraIdentity !== b.identity || b.applyTicket != null) return null
        b.applyTicket = ticket
        val controls = b.camera.cameraControl
        fun sameBinding() = boundCurrent(b) && controller.applyCurrent(ticket) && b.applyTicket === ticket

        // Real automatic-control reset. A device without flash never receives a fake
        // torch action; the existing clearCaptureRequestOptions is the actual reset.
        val reset = stageForEffect(presentation,ticket.binding,ticket,RecipeSetupStep.CONTROL_RESET,::sameBinding)
            ?: return null
        try {
            if (!sameBinding() || !presentation.current(reset)) return null
            b.torchOff = if (b.camera.cameraInfo.hasFlashUnit()) await(controls.enableTorch(false),true) != null else true
            if (!sameBinding() || !presentation.current(reset)) return null
            b.clearFuture = if (await(Camera2CameraControl.from(controls).clearCaptureRequestOptions(),true) != null)
                RecipeFuture.SUCCESS else RecipeFuture.FAILURE
            if (!sameBinding() || !presentation.current(reset)) return null
            // Future success cannot by itself prove AE/AWB or lock bits; wait for a fresh frame.
            presentation.complete(reset,if (b.torchOff && b.clearFuture == RecipeFuture.SUCCESS)
                RecipeSetupOutcome.PARTIAL else RecipeSetupOutcome.UNKNOWN)
        } finally { presentation.cancel(reset) }
        if (!sameBinding()) return null

        fun zoomMatches() = b.camera.cameraInfo.zoomState.value?.zoomRatio?.let {
            it.isFinite() && abs(it - frozenRecipe.zoom) <= 0.001f
        } == true
        val zoom = stageForEffect(presentation,ticket.binding,ticket,RecipeSetupStep.ZOOM,::sameBinding)
            ?: return null
        try {
            val already = zoomMatches()
            if (!sameBinding() || !presentation.current(zoom)) return null
            b.zoomFuture = if (await(controls.setZoomRatio(frozenRecipe.zoom),true) != null)
                RecipeFuture.SUCCESS else RecipeFuture.FAILURE
            if (!sameBinding() || !presentation.current(zoom)) return null
            val verified = b.zoomFuture == RecipeFuture.SUCCESS && zoomMatches()
            presentation.complete(zoom,when {
                verified && already -> RecipeSetupOutcome.ALREADY_SET
                verified -> RecipeSetupOutcome.VERIFIED
                b.zoomFuture == RecipeFuture.SUCCESS -> RecipeSetupOutcome.PARTIAL
                else -> RecipeSetupOutcome.UNKNOWN
            })
        } finally { presentation.cancel(zoom) }
        if (!sameBinding()) return null

        val index = ticket.expectation.resolved.deviceEvIndex
        fun evMatches(): Boolean {
            val actual = b.camera.cameraInfo.exposureState
            val step = actual.exposureCompensationStep
            val expected = ticket.expectation.resolved
            return actual.exposureCompensationIndex == index && step.numerator > 0 && step.denominator > 0 &&
                step.numerator.toLong() * expected.evStepDenominator ==
                expected.evStepNumerator.toLong() * step.denominator
        }
        val exposure = stageForEffect(presentation,ticket.binding,ticket,RecipeSetupStep.EV,::sameBinding)
            ?: return null
        try {
            val already = evMatches()
            if (!sameBinding() || !presentation.current(exposure)) return null
            b.evFuture = if (await(controls.setExposureCompensationIndex(index),true)?.value == index)
                RecipeFuture.SUCCESS else RecipeFuture.FAILURE
            if (!sameBinding() || !presentation.current(exposure)) return null
            val verified = b.evFuture == RecipeFuture.SUCCESS && evMatches()
            presentation.complete(exposure,when {
                verified && already -> RecipeSetupOutcome.ALREADY_SET
                verified -> RecipeSetupOutcome.VERIFIED
                b.evFuture == RecipeFuture.SUCCESS -> RecipeSetupOutcome.PARTIAL
                else -> RecipeSetupOutcome.UNKNOWN
            })
        } finally { presentation.cancel(exposure) }
        if (!sameBinding()) return null

        val readback = stageForEffect(presentation,ticket.binding,ticket,RecipeSetupStep.READBACK,::sameBinding)
            ?: return null
        try {
            b.appliedFrame = b.frames.get()?.number ?: -1L
            val observed = withTimeoutOrNull(3500L) {
                while (sameBinding() && presentation.current(readback)) {
                    val actual = observation(ticket) ?: return@withTimeoutOrNull null
                    if (AgentCameraReadback.assess(ticket.expectation,actual) == RecipeSettingsStatus.SETTINGS_VERIFIED)
                        return@withTimeoutOrNull actual
                    if (listOf(b.clearFuture,b.zoomFuture,b.evFuture).contains(RecipeFuture.FAILURE))
                        return@withTimeoutOrNull actual
                    delay(40)
                }
                null
            } ?: observation(ticket)
            if (!sameBinding() || !presentation.current(readback)) return null
            // The exact controller must still accept this actual observation before
            // the Screen can publish final verified/partial receipt or enable shutter.
            if (observed != null) presentation.complete(readback,RecipeSetupOutcome.PARTIAL)
            return observed
        } finally { presentation.cancel(readback) }
    }

    fun observation(ticket: RecipeApplyTicket): RecipeReadback? = try {
        observeChecked(ticket)
    } catch (cancel: CancellationException) { throw cancel }
      catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }

    /** Optional preview telemetry, never a manual override or evidence of a saved shot. */
    fun metering(ticket: RecipeApplyTicket): RecipeMetering? {
        val b = bound ?: return null
        if (b.applyTicket !== ticket || !boundCurrent(b) || !controller.applyCurrent(ticket)) return null
        val frame = b.frames.get() ?: return null
        return RecipeMetering.fresh(frame.number,b.appliedFrame,SystemClock.elapsedRealtime() - frame.receivedAt,
            frame.iso,frame.exposureNs)
    }

    private fun observeChecked(ticket: RecipeApplyTicket): RecipeReadback? {
        val b = bound ?: return null
        if (b.applyTicket !== ticket || !boundCurrent(b) || !controller.applyCurrent(ticket)) return null
        val info = b.camera.cameraInfo
        val c2 = Camera2CameraInfo.from(info)
        val ev = info.exposureState
        val step = ev.exposureCompensationStep
        val frame = b.frames.get()?.takeIf {
            it.number > b.appliedFrame && SystemClock.elapsedRealtime() - it.receivedAt in 0L..2000L
        }
        fun unlocked(actual: Boolean?, available: Boolean?): Boolean? =
            if (frame == null) null else actual?.not() ?: if (available == false) true else null
        val aeUnlocked = unlocked(frame?.aeLock,c2.getCameraCharacteristic(CameraCharacteristics.CONTROL_AE_LOCK_AVAILABLE))
        val awbUnlocked = unlocked(frame?.awbLock,c2.getCameraCharacteristic(CameraCharacteristics.CONTROL_AWB_LOCK_AVAILABLE))
        val unlocked = when {
            aeUnlocked == false || awbUnlocked == false -> false
            aeUnlocked == true && awbUnlocked == true -> true
            else -> null
        }
        val flashOff = when {
            !b.torchOff || b.capture.flashMode != ImageCapture.FLASH_MODE_OFF -> false
            frame == null -> null
            !info.hasFlashUnit() -> true
            info.torchState.value == null || frame.flash == null -> null
            else -> info.torchState.value == TorchState.OFF && frame.flash == CaptureRequest.FLASH_MODE_OFF
        }
        val previewReady = previewConfigured(b)
        val size = b.capture.resolutionInfo?.resolution
        return RecipeReadback(
            launchIdentity = frozenLaunch,boundCameraIdentity = b.identity,stillCurrent = true,
            zoomFuture = b.zoomFuture,evFuture = b.evFuture,exposureOverrideClearFuture = b.clearFuture,
            rear = c2.getCameraCharacteristic(CameraCharacteristics.LENS_FACING)?.let { it == CameraCharacteristics.LENS_FACING_BACK },
            actualZoom = info.zoomState.value?.zoomRatio,actualEvIndex = ev.exposureCompensationIndex,
            actualEvStepNumerator = step.numerator,actualEvStepDenominator = step.denominator,
            aeAuto = frame?.ae?.let { it == CaptureRequest.CONTROL_AE_MODE_ON },
            awbAuto = frame?.awb?.let { it == CaptureRequest.CONTROL_AWB_MODE_AUTO },
            aeAwbUnlocked = unlocked,configuredModeId = "photo",configuredAspectId = "4_3",
            actualBoundAspect4To3 = actualAspectFourThree(b),
            configuredLookId = if (previewReady) b.look?.id ?: "S01" else null,
            configuredStrengthPercent = if (previewReady) b.look?.let { (it.strength * 100).roundToInt() } ?: 0 else null,
            restrictions = RecipeRestrictionReadback(
                flashOff = flashOff,hdrOff = b.capture.outputFormat == ImageCapture.OUTPUT_FORMAT_JPEG,nativeSingle = true,
                nativeResolution = size?.let { recipeSafeDimensions(it.width,it.height) },
                neutralPalette = true,cloudFilterOff = true,cloudCoachOff = true,autoAgentOff = true,
                gpsOff = true,publishOff = true,autoShutterOff = true)
        )
    }

    /** Actual camera shutter is reachable only after the controller claimed a current manual ticket. */
    suspend fun captureAndPrepare(ticket: RecipeCaptureTicket, onStateChanged: () -> Unit): RecipeCaptureArtifacts? {
        val b = bound ?: return null
        if (!boundCurrent(b) || !controller.captureCurrent(ticket) || b.applyTicket !== ticket.apply) return null
        if (!beginFileUse()) return null
        var rawFile: File? = null
        var sink: RecipeBoundedOutput? = null
        var keepCurrentRaw = false
        try {
            // Assign ownership in IO before returning to Main so cancellation at the
            // suspension boundary still leaves cleanup with the exact path and stream.
            withContext(Dispatchers.IO) {
                deleteAllOwned()
                val own = newTemp("recipe_raw_")
                rawFile = own
                sink = RecipeBoundedOutput(FileOutputStream(own)) {
                    current() && controller.captureCurrent(ticket)
                }
            }
            val raw = rawFile ?: return null
            val output = sink ?: return null
            // Fresh readback after file preparation, immediately before this one shutter.
            val verified = observation(ticket.apply)
            if (verified == null || !controller.captureCurrent(ticket) ||
                AgentCameraReadback.assess(ticket.apply.expectation,verified) != RecipeSettingsStatus.SETTINGS_VERIFIED)
                return null
            // The actual CameraX app-owned output is capped BEFORE any bytes go into
            // the raw file, not only by a length check after capture. The platform's
            // own internal pipeline memory is not represented by this cap.
            val options = ImageCapture.OutputFileOptions.Builder(output)
                .setMetadata(ImageCapture.Metadata()).build()
            val captured = withTimeoutOrNull(10000L) {
                suspendCancellableCoroutine { c ->
                    val callbackOnce = AtomicBoolean(false)
                    // This is the actual physical submission boundary, not a UI animation
                    // or a claimed result. The previously accepted user ticket remains the
                    // sole camera authority, independently rechecked after the observation.
                    if (!boundCurrent(b) || !controller.captureCurrent(ticket) ||
                        !timeline.recordCapture(ticket,AgentTimelineEvent.CAMERA_CAPTURE_ATTEMPT_STARTED) ||
                        !boundCurrent(b) || !controller.captureCurrent(ticket)) {
                        c.resume(false)
                        return@suspendCancellableCoroutine
                    }
                    onStateChanged()
                    if (!boundCurrent(b) || !controller.captureCurrent(ticket)) {
                        c.resume(false)
                        return@suspendCancellableCoroutine
                    }
                    b.capture.takePicture(options,mainExecutor,object : ImageCapture.OnImageSavedCallback {
                        override fun onImageSaved(results: ImageCapture.OutputFileResults) {
                            if (!callbackOnce.compareAndSet(false,true)) return
                            if (c.isActive) c.resume(boundCurrent(b) && controller.captureCurrent(ticket))
                            // The suspending owner exclusively closes the stream and
                            // removes failed/expired output. No late callback processes it.
                        }
                        override fun onError(exception: ImageCaptureException) {
                            if (callbackOnce.compareAndSet(false,true) && c.isActive) c.resume(false)
                        }
                    })
                }
            } == true
            val exactBytes = withContext(NonCancellable + Dispatchers.IO) {
                val count = output.finish(captured && current() && controller.captureCurrent(ticket))
                count?.takeIf { it in 4L..RECIPE_MAX_JPEG_BYTES && raw.length() == it }
            }
            if (exactBytes == null || !boundCurrent(b) || !controller.markProcessing(ticket)) return null
            // Exact bounded raw capture accepted by the controller; no photo path,
            // image, coordinates or raw prompt goes to the process-visible timeline.
            if (!timeline.recordCapture(ticket,AgentTimelineEvent.CAMERA_CAPTURE_PROCESSING) ||
                !boundCurrent(b) || !controller.captureCurrent(ticket)) return null
            onStateChanged()
            val result = withContext(Dispatchers.IO) { process(raw,ticket) }
            keepCurrentRaw = current() && controller.captureCurrent(ticket)
            return result
        } finally {
            // No producer can write after this exact cap is closed, even if the
            // CameraX error/late callback occurs after the user has left the page.
            try {
                withContext(NonCancellable + Dispatchers.IO) {
                    if (!keepCurrentRaw) {
                        sink?.finish(false)
                        rawFile?.let(::removeOwned)
                    }
                }
            } finally { endFileUse() }
        }
    }

    private fun enoughMemory(width: Int, height: Int): Boolean {
        val runtime = Runtime.getRuntime()
        val freeHeap = runtime.maxMemory() - (runtime.totalMemory() - runtime.freeMemory())
        // A full original and one full styled ARGB buffer, plus bounded transient work.
        return recipeSafeDimensions(width,height) && freeHeap >= width.toLong() * height * 8L + 24L * 1024L * 1024L
    }

    private fun process(raw: File, ticket: RecipeCaptureTicket): RecipeCaptureArtifacts {
        fun stillCurrent() = current() && controller.captureCurrent(ticket)
        var originalBitmap: Bitmap? = null
        var styledBitmap: Bitmap? = null
        var originalFile: File? = null
        var primaryFile: File? = null
        var original: RecipePreparedJpeg? = null
        var primary: RecipePreparedJpeg? = null
        var issue: RecipeCameraIssue? = null
        var styled = false
        try {
            if (!stillCurrent()) throw IOException("Recipe capture stopped")
            if (raw.length() !in 4L..RECIPE_MAX_JPEG_BYTES) {
                removeOwned(raw)
                return RecipeCaptureArtifacts(ticket,null,null,false,RecipeCameraIssue.FILE_LIMIT)
            }
            else {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(raw.absolutePath,bounds)
                if (!recipeSafeDimensions(bounds.outWidth,bounds.outHeight)) issue = RecipeCameraIssue.INVALID_GEOMETRY
                else if (!enoughMemory(bounds.outWidth,bounds.outHeight)) issue = RecipeCameraIssue.MEMORY_LIMIT
                else {
                    val opts = BitmapFactory.Options().apply {
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                        inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
                    }
                    val decoded = BitmapFactory.decodeFile(raw.absolutePath,opts) ?: throw IOException("Decode failed")
                    originalBitmap = decoded
                    val rotated = orient(decoded,raw)
                    originalBitmap = rotated
                    if (rotated !== decoded) decoded.recycle()
                    if (!recipeSafeDimensions(rotated.width,rotated.height)) throw IOException("Invalid photo dimensions")
                    if (!stillCurrent()) throw IOException("Recipe capture stopped")
                    originalFile = newTemp("recipe_original_color_")
                    original = encode(rotated,originalFile,ticket,RecipeSaveKind.ORIGINAL_COLOR,::stillCurrent)
                    if (!recipeFourThree(rotated.width,rotated.height)) issue = RecipeCameraIssue.INVALID_GEOMETRY
                    else if (frozenRecipe.look == AgentRecipeLook.ORIGINAL) {
                        primaryFile = originalFile
                        primary = prepared(originalFile,rotated.width,rotated.height,ticket,RecipeSaveKind.PRIMARY)
                        if (primary == null) issue = RecipeCameraIssue.INVALID_JPEG
                    } else {
                        val look = localLook() ?: throw IOException("Local recipe look unavailable")
                        val rendered = CameraTone.render(rotated,look,frozenRecipe.strengthPercent / 100f,CameraTonePalette.Neutral)
                        styledBitmap = rendered
                        if (rendered === rotated || rendered.width != rotated.width || rendered.height != rotated.height)
                            issue = RecipeCameraIssue.RENDER_FAILED
                        else {
                            if (!stillCurrent()) throw IOException("Recipe capture stopped")
                            primaryFile = newTemp("recipe_styled_")
                            primary = encode(rendered,primaryFile,ticket,RecipeSaveKind.PRIMARY,::stillCurrent)
                            styled = true
                        }
                    }
                }
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: OutOfMemoryError) {
            issue = RecipeCameraIssue.MEMORY_LIMIT
            primary = null
            styled = false
        } catch (_: Exception) {
            issue = RecipeCameraIssue.RENDER_FAILED
            primary = null
            styled = false
        } finally {
            styledBitmap?.takeIf { it !== originalBitmap }?.recycle()
            originalBitmap?.recycle()
        }
        if (!stillCurrent()) {
            removeLater(raw); originalFile?.let(::removeLater); primaryFile?.takeIf { it != originalFile }?.let(::removeLater)
            return RecipeCaptureArtifacts(ticket,null,null,false,RecipeCameraIssue.NOT_CURRENT)
        }
        val goodOriginalFile = originalFile.takeIf { original != null }
        val goodPrimaryFile = primaryFile.takeIf { primary != null }
        if (originalFile != null && goodOriginalFile == null && originalFile != goodPrimaryFile) removeLater(originalFile)
        if (primaryFile != null && goodPrimaryFile == null && primaryFile != goodOriginalFile) removeLater(primaryFile)
        artifacts = PrivateArtifacts(ticket,raw,goodOriginalFile,goodPrimaryFile)
        return RecipeCaptureArtifacts(ticket,original,primary,styled,issue)
    }

    private fun orient(source: Bitmap, raw: File): Bitmap {
        val orientation = ExifInterface(raw.absolutePath).getAttributeInt(ExifInterface.TAG_ORIENTATION,ExifInterface.ORIENTATION_NORMAL)
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_NORMAL -> return source
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f,1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f,-1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.postRotate(90f); matrix.postScale(-1f,1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.postRotate(270f); matrix.postScale(-1f,1f) }
            else -> throw IOException("Unknown photo orientation")
        }
        return Bitmap.createBitmap(source,0,0,source.width,source.height,matrix,true)
    }

    private fun encode(bitmap: Bitmap, file: File, capture: RecipeCaptureTicket, kind: RecipeSaveKind,
                       stillCurrent: () -> Boolean): RecipePreparedJpeg {
        val bounded = RecipeBoundedOutput(FileOutputStream(file),stillCurrent = stillCurrent)
        var accepted = false
        try {
            val compressed = bitmap.compress(Bitmap.CompressFormat.JPEG,95,bounded)
            val count = bounded.finish(compressed)
            if (count == null || count !in 4L..RECIPE_MAX_JPEG_BYTES || file.length() != count)
                throw IOException("JPEG encode failed")
            accepted = true
        } finally {
            if (!accepted) bounded.finish(false)
        }
        if (!stillCurrent()) throw IOException("Recipe JPEG stopped")
        // Pixel-only encoding; never copy any metadata from the camera's private raw file.
        return prepared(file,bitmap.width,bitmap.height,capture,kind) ?: throw IOException("Invalid sanitized JPEG")
    }

    private fun prepared(file: File, width: Int, height: Int, capture: RecipeCaptureTicket,
                         kind: RecipeSaveKind): RecipePreparedJpeg? {
        val length = file.length()
        if (!isOwned(file) || !RecipeSafeJpeg.valid(file::inputStream,length,width,height,
                { current() && controller.captureCurrent(capture) })) return null
        val proof = file.inputStream().use { recipeByteProof(it,length,{ current() && controller.captureCurrent(capture) }) }
        if (proof.count != length) return null
        // Prove our own encoded bytes can actually be decoded within a bounded thumbnail.
        val decodedBounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath,decodedBounds)
        if (decodedBounds.outWidth != width || decodedBounds.outHeight != height) return null
        var sample = 1
        while (maxOf(width,height) / sample > 512) sample *= 2
        val check = BitmapFactory.decodeFile(file.absolutePath,BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return null
        try { if (check.width <= 0 || check.height <= 0) return null } finally { check.recycle() }
        return RecipePreparedJpeg(capture,kind,width,height,length,proof.sha256) {
            if (!isOwned(file)) throw IOException("Recipe file no longer owned")
            file.inputStream()
        }
    }

    suspend fun save(ticket: RecipeSaveTicket): RecipeLocalSaveResult {
        if (!beginFileUse()) return RecipeLocalSaveResult.NotSaved(RecipeSaveFailure.NOT_CURRENT)
        return try {
            withContext(Dispatchers.IO) { mediaWriter.write(ticket) { current() && controller.saveCurrent(ticket) } }
        } finally { endFileUse() }
    }

    /** Memory-only check; the subsequent decode independently validates the exact bounded file. */
    fun hasCurrentOriginal(capture: RecipeCaptureTicket): Boolean =
        current() && controller.captureCurrent(capture) &&
            artifacts?.takeIf { it.capture === capture }?.let { isOwned(it.original ?: it.raw) } == true

    /** Only this camera's bounded private current capture, never a general gallery/cache query. */
    suspend fun previewBitmap(capture: RecipeCaptureTicket, original: Boolean): Bitmap? = withContext(Dispatchers.IO) {
        if (!current() || !controller.captureCurrent(capture)) return@withContext null
        val a = artifacts?.takeIf { it.capture === capture } ?: return@withContext null
        val file = if (original) a.original ?: a.raw else a.primary
        if (file == null || !isOwned(file) || file.length() !in 4L..RECIPE_MAX_JPEG_BYTES) return@withContext null
        var bitmap: Bitmap? = null
        try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath,bounds)
            if (!recipeSafeDimensions(bounds.outWidth,bounds.outHeight)) return@withContext null
            var sample = 1
            while (maxOf(bounds.outWidth,bounds.outHeight) / sample > 1200) sample *= 2
            val decoded = BitmapFactory.decodeFile(file.absolutePath,BitmapFactory.Options().apply { inSampleSize = sample })
                ?: return@withContext null
            bitmap = decoded
            if (file == a.raw) {
                val rotated = orient(decoded,file)
                bitmap = rotated
                if (rotated !== decoded) decoded.recycle()
            }
            if (!current() || !controller.captureCurrent(capture)) {
                bitmap?.recycle()
                return@withContext null
            }
            bitmap
        } catch (_: Exception) {
            bitmap?.recycle()
            null
        } catch (_: OutOfMemoryError) {
            bitmap?.recycle()
            null
        }
    }

    private fun newTemp(prefix: String): File {
        if (!current()) throw IOException("Recipe session stopped")
        val file = File.createTempFile(prefix,".jpg",app.cacheDir)
        synchronized(filesLock) { owned.add(file) }
        if (!current()) {
            removeOwned(file)
            throw IOException("Recipe session stopped")
        }
        return file
    }
    private fun isOwned(file: File): Boolean = synchronized(filesLock) { file in owned }
    private fun removeOwned(file: File) {
        if (synchronized(filesLock) { owned.remove(file) }) runCatching { file.delete() }
    }
    private fun removeLater(file: File) { recipeCleanup.launch { removeOwned(file) } }
    private fun beginFileUse(): Boolean = synchronized(filesLock) {
        if (!active.get()) return@synchronized false
        fileUsers++
        true
    }
    private fun endFileUse() {
        val clean = synchronized(filesLock) { fileUsers--; !active.get() && fileUsers == 0 }
        if (clean) recipeCleanup.launch { deleteAllOwned() }
    }
    private fun deleteAllOwned() {
        val files = synchronized(filesLock) { owned.toList() }
        files.forEach(::removeOwned)
        artifacts = null
    }

    private fun releaseBinding(b: Bound) {
        if (bound === b) bound = null
        previewReceipt.set(null)
        runCatching { b.filter?.dispose() }
        // Clearing the target disowns the LUT; let GC release it after the last render frame.
        b.filter = null; b.look = null
        // Only these two use-cases: never unbind a different ordinary camera surface.
        runCatching { b.provider.unbind(b.preview,b.capture) }
    }

    /** Call on the host main thread. No later callback can start an operation. */
    fun stopBindingUnsupported() {
        stopPort()
    }

    private fun stopPort() {
        if (!active.getAndSet(false)) return
        bound?.let(::releaseBinding)
        val clean = synchronized(filesLock) { fileUsers == 0 }
        if (clean) recipeCleanup.launch { deleteAllOwned() }
    }

    fun close() {
        stopPort()
        controller.close()
    }
}
