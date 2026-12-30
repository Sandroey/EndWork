package com.example.mpfor200.camera.recipe

import com.example.mpfor200.agent.photography.AgentCameraDeviceResolver
import com.example.mpfor200.agent.photography.AgentCameraReadback
import com.example.mpfor200.agent.photography.AgentCameraRecipe
import com.example.mpfor200.agent.photography.AgentRecipeLook
import com.example.mpfor200.agent.photography.AgentRecipeResolution
import com.example.mpfor200.agent.photography.RecipeCapabilityFailure
import com.example.mpfor200.agent.photography.RecipeDeviceCaps
import com.example.mpfor200.agent.photography.RecipeReadback
import com.example.mpfor200.agent.photography.RecipeReadbackExpectation
import com.example.mpfor200.agent.photography.RecipeSettingsStatus
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The future CameraActivity composition must adapt its consumed C0 target session, not
 * raw Intent data, a UI checkbox or a model. No production caller exists in this packet.
 * isCurrent is a short memory-only, thread-safe authority check.
 */
internal interface RecipeCameraAuthority {
    val recipe: AgentCameraRecipe
    val launchIdentity: Any
    fun isCurrent(): Boolean
}

internal enum class RecipeCameraPhase {
    IDLE, BINDING, BOUND, ADJUSTMENT_REQUIRED, APPLYING, PARTIAL, UNSUPPORTED, READY,
    CAPTURING, PROCESSING, PROCESSED, SAVING, SAVED, CAPTURE_FAILED, RENDER_FAILED,
    SAVE_FAILED, SAVE_UNKNOWN, CLOSED
}

internal enum class RecipeCameraIssue {
    NOT_CURRENT, CAMERA_PERMISSION, STORAGE_UNSUPPORTED, CAMERA_UNAVAILABLE,
    BIND_FAILED, PREVIEW_UNAVAILABLE, CAPABILITY_UNAVAILABLE, SETTINGS_UNVERIFIED,
    MEMORY_LIMIT, CAPTURE_FAILED, FILE_LIMIT, INVALID_GEOMETRY, INVALID_JPEG,
    RENDER_FAILED, SAVE_FAILED, SAVE_UNKNOWN
}

internal class RecipeBindTicket internal constructor()
internal class RecipeApplyTicket internal constructor(
    val binding: RecipeBindTicket,
    val expectation: RecipeReadbackExpectation
)
internal class RecipeCaptureTicket internal constructor(val apply: RecipeApplyTicket)
internal enum class RecipeSaveKind { PRIMARY, ORIGINAL_COLOR }

/** A writer may claim this exact ticket only once, even if a callback was duplicated. */
internal class RecipeSaveTicket internal constructor(
    val capture: RecipeCaptureTicket,
    val kind: RecipeSaveKind,
    val prepared: RecipePreparedJpeg
) {
    private val claimed = AtomicBoolean(false)
    internal fun claimWriter(): Boolean = claimed.compareAndSet(false, true)
}

/** Private artifact identities from this capture only; not gallery or cloud authority. */
internal class RecipeCaptureArtifacts(
    val capture: RecipeCaptureTicket,
    val originalColor: RecipePreparedJpeg?,
    val primary: RecipePreparedJpeg?,
    val actualStyledRender: Boolean,
    val failure: RecipeCameraIssue? = null
)

internal data class RecipeCameraView(
    val phase: RecipeCameraPhase,
    val resolution: AgentRecipeResolution.Resolved?,
    val readback: RecipeSettingsStatus?,
    val capabilityFailure: RecipeCapabilityFailure?,
    val issue: RecipeCameraIssue?,
    val canShutter: Boolean,
    val canSaveOriginal: Boolean,
    val currentPrimaryReceipt: RecipeSavedReceipt?,
    val currentOriginalReceipt: RecipeSavedReceipt?,
    val originalSaveAttempted: Boolean,
    val originalSaveOutcome: RecipeLocalSaveResult?
)

/**
 * One ephemeral binding + one manual capture at a time. No camera/file/media operation
 * is performed here. All external authority checks run outside the short state monitor.
 * Android port must recheck the same live authority/ticket immediately before each effect.
 */
internal class AgentRecipeSessionController(private val authority: RecipeCameraAuthority) {
    private val frozenRecipe = authority.recipe
    private val frozenLaunch = authority.launchIdentity
    private val lock = Any()
    private var phase = RecipeCameraPhase.IDLE
    private var issue: RecipeCameraIssue? = null
    private var capabilityFailure: RecipeCapabilityFailure? = null
    private var binding: RecipeBindTicket? = null
    private var resolution: AgentRecipeResolution.Resolved? = null
    private var adjustmentConfirmed = false
    private var apply: RecipeApplyTicket? = null
    private var readback: RecipeSettingsStatus? = null
    private var capture: RecipeCaptureTicket? = null
    private var artifacts: RecipeCaptureArtifacts? = null
    private var save: RecipeSaveTicket? = null
    private var primaryAttempted = false
    private var originalAttempted = false
    private var primaryReceipt: RecipeSavedReceipt? = null
    private var originalReceipt: RecipeSavedReceipt? = null
    private var originalOutcome: RecipeLocalSaveResult? = null
    private var originalReturnPhase: RecipeCameraPhase? = null

    private fun live() = try {
        authority.isCurrent() && authority.recipe === frozenRecipe && authority.launchIdentity === frozenLaunch
    } catch (_: Exception) { false }

    private fun settled() = phase in setOf(
        RecipeCameraPhase.READY, RecipeCameraPhase.SAVED, RecipeCameraPhase.CAPTURE_FAILED,
        RecipeCameraPhase.RENDER_FAILED, RecipeCameraPhase.SAVE_FAILED, RecipeCameraPhase.SAVE_UNKNOWN
    )

    // S01 primary and optional original are the same bytes. An uncertain primary
    // write must not be revived via a differently named button.
    private fun originalIsDistinctOrKnownUnsaved() =
        frozenRecipe.look != AgentRecipeLook.ORIGINAL ||
            (primaryReceipt == null && phase != RecipeCameraPhase.SAVE_UNKNOWN)

    fun view(): RecipeCameraView {
        val allowed = live()
        return synchronized(lock) {
            RecipeCameraView(phase,resolution,readback,capabilityFailure,issue,
                allowed && settled() && readback == RecipeSettingsStatus.SETTINGS_VERIFIED && save == null,
                allowed && settled() && artifacts?.originalColor != null && !originalAttempted &&
                    originalIsDistinctOrKnownUnsaved(),
                primaryReceipt,originalReceipt,originalAttempted,originalOutcome)
        }
    }

    fun unavailableBeforeBind(reason: RecipeCameraIssue) {
        synchronized(lock) {
            if (phase == RecipeCameraPhase.IDLE) {
                phase = RecipeCameraPhase.UNSUPPORTED
                issue = reason
            }
        }
    }

    fun beginBinding(): RecipeBindTicket? {
        if (!live()) return null
        return synchronized(lock) {
            if (phase != RecipeCameraPhase.IDLE) return@synchronized null
            RecipeBindTicket().also {
                binding = it
                phase = RecipeCameraPhase.BINDING
            }
        }
    }

    fun bindingCurrent(ticket: RecipeBindTicket): Boolean =
        live() && synchronized(lock) { binding === ticket && phase != RecipeCameraPhase.CLOSED }

    fun failBinding(ticket: RecipeBindTicket, reason: RecipeCameraIssue): Boolean =
        synchronized(lock) {
            if (binding !== ticket || phase != RecipeCameraPhase.BINDING) return@synchronized false
            issue = reason
            phase = RecipeCameraPhase.UNSUPPORTED
            true
        }

    fun observeCapabilities(ticket: RecipeBindTicket, caps: RecipeDeviceCaps): Boolean {
        if (!live()) return false
        val proposed = AgentCameraDeviceResolver.resolve(frozenRecipe,caps)
        return synchronized(lock) {
            if (binding !== ticket || phase != RecipeCameraPhase.BINDING) return@synchronized false
            when (proposed) {
                is AgentRecipeResolution.Unsupported -> {
                    capabilityFailure = proposed.reason
                    issue = RecipeCameraIssue.CAPABILITY_UNAVAILABLE
                    phase = RecipeCameraPhase.UNSUPPORTED
                }
                is AgentRecipeResolution.Resolved -> {
                    resolution = proposed
                    phase = if (proposed.requiresAdjustmentConfirmation)
                        RecipeCameraPhase.ADJUSTMENT_REQUIRED else RecipeCameraPhase.BOUND
                }
                is AgentRecipeResolution.Candidate -> return@synchronized false
            }
            true
        }
    }

    /** Called only by the actual explicit adjustment UI for this exact binding. */
    fun confirmAdjustment(ticket: RecipeBindTicket): Boolean {
        if (!live()) return false
        return synchronized(lock) {
            if (binding !== ticket || phase != RecipeCameraPhase.ADJUSTMENT_REQUIRED) return@synchronized false
            adjustmentConfirmed = true
            phase = RecipeCameraPhase.BOUND
            true
        }
    }

    fun claimApply(ticket: RecipeBindTicket): RecipeApplyTicket? {
        if (!live()) return null
        return synchronized(lock) {
            if (binding !== ticket || phase != RecipeCameraPhase.BOUND) return@synchronized null
            val resolved = resolution ?: return@synchronized null
            if (resolved.requiresAdjustmentConfirmation && !adjustmentConfirmed) return@synchronized null
            RecipeApplyTicket(ticket,RecipeReadbackExpectation(resolved,frozenLaunch,
                adjustedEvExplicitlyConfirmed = adjustmentConfirmed)).also {
                apply = it
                phase = RecipeCameraPhase.APPLYING
            }
        }
    }

    fun applyCurrent(ticket: RecipeApplyTicket): Boolean =
        live() && synchronized(lock) { apply === ticket && binding === ticket.binding && phase != RecipeCameraPhase.CLOSED }

    /** Evidence can only be for the exact apply ticket; no callback can install a different camera. */
    fun observeReadback(ticket: RecipeApplyTicket, observation: RecipeReadback): Boolean {
        if (!live()) return false
        val assessed = AgentCameraReadback.assess(ticket.expectation,observation)
        return synchronized(lock) {
            if (apply !== ticket || binding !== ticket.binding ||
                !(phase == RecipeCameraPhase.APPLYING || phase == RecipeCameraPhase.PARTIAL || settled()))
                return@synchronized false
            readback = assessed
            if (assessed == RecipeSettingsStatus.SETTINGS_VERIFIED) {
                if (phase == RecipeCameraPhase.APPLYING || phase == RecipeCameraPhase.PARTIAL) {
                    phase = RecipeCameraPhase.READY
                    issue = null
                }
            } else if (phase == RecipeCameraPhase.APPLYING || phase == RecipeCameraPhase.PARTIAL || phase == RecipeCameraPhase.READY) {
                phase = RecipeCameraPhase.PARTIAL
                issue = RecipeCameraIssue.SETTINGS_UNVERIFIED
            }
            true
        }
    }

    /** A fresh real observation is required at each genuine manual shutter callback. */
    fun claimShutter(ticket: RecipeApplyTicket, observation: RecipeReadback): RecipeCaptureTicket? {
        if (!live()) return null
        val assessed = AgentCameraReadback.assess(ticket.expectation,observation)
        return synchronized(lock) {
            if (apply !== ticket || !settled() || save != null) return@synchronized null
            readback = assessed
            if (assessed != RecipeSettingsStatus.SETTINGS_VERIFIED) {
                issue = RecipeCameraIssue.SETTINGS_UNVERIFIED
                return@synchronized null
            }
            // A new deliberate shutter replaces the old temporary artifacts, not the old album row.
            artifacts = null
            primaryReceipt = null
            originalReceipt = null
            originalOutcome = null
            primaryAttempted = false
            originalAttempted = false
            issue = null
            RecipeCaptureTicket(ticket).also {
                capture = it
                phase = RecipeCameraPhase.CAPTURING
            }
        }
    }

    fun captureCurrent(ticket: RecipeCaptureTicket): Boolean =
        live() && synchronized(lock) {
            capture === ticket && apply === ticket.apply &&
                phase in setOf(RecipeCameraPhase.CAPTURING,RecipeCameraPhase.PROCESSING,
                    RecipeCameraPhase.PROCESSED,RecipeCameraPhase.SAVING,RecipeCameraPhase.SAVED,
                    RecipeCameraPhase.RENDER_FAILED,RecipeCameraPhase.SAVE_FAILED,RecipeCameraPhase.SAVE_UNKNOWN)
        }

    fun markProcessing(ticket: RecipeCaptureTicket): Boolean {
        if (!live()) return false
        return synchronized(lock) {
            if (capture !== ticket || phase != RecipeCameraPhase.CAPTURING) return@synchronized false
            phase = RecipeCameraPhase.PROCESSING
            true
        }
    }

    fun failCapture(ticket: RecipeCaptureTicket, reason: RecipeCameraIssue): Boolean =
        synchronized(lock) {
            if (capture !== ticket || phase !in setOf(RecipeCameraPhase.CAPTURING,RecipeCameraPhase.PROCESSING))
                return@synchronized false
            phase = RecipeCameraPhase.CAPTURE_FAILED
            issue = reason
            true
        }

    /** The actual port proves the rendered file and whether non-original CPU render succeeded. */
    fun finishProcessing(ticket: RecipeCaptureTicket, result: RecipeCaptureArtifacts): Boolean {
        if (!live()) return false
        return synchronized(lock) {
            if (capture !== ticket || result.capture !== ticket || phase != RecipeCameraPhase.PROCESSING)
                return@synchronized false
            val original = result.originalColor?.takeIf {
                it.capture === ticket && it.kind == RecipeSaveKind.ORIGINAL_COLOR && it.valid()
            }
            val primary = result.primary?.takeIf {
                original != null && it.capture === ticket && it.kind == RecipeSaveKind.PRIMARY && it.valid() && it.isFourThree() &&
                    (frozenRecipe.look == AgentRecipeLook.ORIGINAL || result.actualStyledRender)
            }
            artifacts = RecipeCaptureArtifacts(ticket,original,primary,result.actualStyledRender,result.failure)
            phase = if (primary == null) RecipeCameraPhase.RENDER_FAILED else RecipeCameraPhase.PROCESSED
            issue = if (primary == null) result.failure ?: RecipeCameraIssue.RENDER_FAILED else null
            true
        }
    }

    /** One primary local write is covered by the explicit manual shutter, not by the recipe card. */
    fun claimPrimarySave(ticket: RecipeCaptureTicket): RecipeSaveTicket? {
        if (!live()) return null
        return synchronized(lock) {
            if (capture !== ticket || phase != RecipeCameraPhase.PROCESSED || primaryAttempted || save != null)
                return@synchronized null
            val prepared = artifacts?.primary ?: return@synchronized null
            primaryAttempted = true
            RecipeSaveTicket(ticket,RecipeSaveKind.PRIMARY,prepared).also {
                save = it
                phase = RecipeCameraPhase.SAVING
            }
        }
    }

    /** Optional one separate user click; never write a second album photo automatically. */
    fun claimOriginalSave(ticket: RecipeCaptureTicket): RecipeSaveTicket? {
        if (!live()) return null
        return synchronized(lock) {
            if (capture !== ticket || !settled() || save != null || originalAttempted ||
                !originalIsDistinctOrKnownUnsaved()) return@synchronized null
            val prepared = artifacts?.originalColor ?: return@synchronized null
            originalAttempted = true
            originalReturnPhase = phase
            RecipeSaveTicket(ticket,RecipeSaveKind.ORIGINAL_COLOR,prepared).also {
                save = it
                phase = RecipeCameraPhase.SAVING
            }
        }
    }

    fun saveCurrent(ticket: RecipeSaveTicket): Boolean =
        live() && synchronized(lock) { capture === ticket.capture && save === ticket && phase == RecipeCameraPhase.SAVING }

    fun finishSave(ticket: RecipeSaveTicket, outcome: RecipeLocalSaveResult): Boolean {
        if (!live()) return false
        return synchronized(lock) {
            if (save !== ticket || capture !== ticket.capture || phase != RecipeCameraPhase.SAVING)
                return@synchronized false
            save = null
            // Even a nominal receipt from the wrong source cannot confirm the current write.
            val verified = when (outcome) {
                is RecipeLocalSaveResult.Saved -> outcome.receipt.takeIf { it.matches(ticket.prepared) }
                else -> null
            }
            val effective = if (outcome is RecipeLocalSaveResult.Saved && verified == null)
                RecipeLocalSaveResult.Unknown(RecipeSaveFailure.READBACK) else outcome
            if (ticket.kind == RecipeSaveKind.ORIGINAL_COLOR) {
                originalReceipt = verified
                originalOutcome = effective
                phase = originalReturnPhase ?: RecipeCameraPhase.SAVE_UNKNOWN
                originalReturnPhase = null
            } else {
                primaryReceipt = verified
                phase = when (effective) {
                    is RecipeLocalSaveResult.Saved -> RecipeCameraPhase.SAVED
                    is RecipeLocalSaveResult.NotSaved -> RecipeCameraPhase.SAVE_FAILED
                    is RecipeLocalSaveResult.Unknown -> RecipeCameraPhase.SAVE_UNKNOWN
                }
                issue = when (effective) {
                    is RecipeLocalSaveResult.Saved -> null
                    is RecipeLocalSaveResult.NotSaved -> RecipeCameraIssue.SAVE_FAILED
                    is RecipeLocalSaveResult.Unknown -> RecipeCameraIssue.SAVE_UNKNOWN
                }
            }
            true
        }
    }

    /** An opaque actual lease can become invalid while Activity remains RESUMED.
     * A memory-only watch invokes this; a lost lease never causes another bind. */
    fun closeIfAuthorityLost(): Boolean {
        if (live()) return false
        close()
        return true
    }

    /** Logical revocation is immediate; platform unbind/temp cleanup is the port's responsibility. */
    fun close() = synchronized(lock) {
        if (phase != RecipeCameraPhase.CLOSED) {
            if (save != null || phase == RecipeCameraPhase.SAVE_UNKNOWN ||
                originalOutcome is RecipeLocalSaveResult.Unknown) issue = RecipeCameraIssue.SAVE_UNKNOWN
            phase = RecipeCameraPhase.CLOSED
            readback = null
            binding = null
            apply = null
            capture = null
            save = null
            artifacts = null
            primaryReceipt = null
            originalReceipt = null
            originalOutcome = null
        }
    }
}
