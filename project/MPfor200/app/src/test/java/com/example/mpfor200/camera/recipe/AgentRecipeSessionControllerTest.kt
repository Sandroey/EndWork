package com.example.mpfor200.camera.recipe

import com.example.mpfor200.agent.photography.*
import java.io.ByteArrayInputStream
import org.junit.Assert.*
import org.junit.Test

class AgentRecipeSessionControllerTest {
    private class Authority(text: String = "白天想拍照，清透") : RecipeCameraAuthority {
        override val recipe = (AgentCameraRecipePlanner.inferLocal(text,AgentCameraContext(true))
            as AgentCameraProposal.Proposed).recipe
        override val launchIdentity = Any()
        var live = true
        override fun isCurrent() = live
    }

    private fun caps(binding: Any = Any()) = RecipeDeviceCaps(true,0.7f,4f,true,true,true,true,true,1,3,-6,6,binding)
    private class Fixture(text: String = "白天想拍照，清透") {
        val auth = Authority(text)
        val session = AgentRecipeSessionController(auth)
    }
    private class Ready(val f: Fixture,val bind: RecipeBindTicket,val apply: RecipeApplyTicket,val actual: RecipeReadback)
    private fun actual(ticket: RecipeApplyTicket): RecipeReadback {
        val r = ticket.expectation.resolved
        return RecipeReadback(
            launchIdentity = ticket.expectation.launchIdentity,boundCameraIdentity = ticket.expectation.boundCameraIdentity,
            stillCurrent = true,zoomFuture = RecipeFuture.SUCCESS,evFuture = RecipeFuture.SUCCESS,
            exposureOverrideClearFuture = RecipeFuture.SUCCESS,rear = true,actualZoom = 1f,
            actualEvIndex = r.deviceEvIndex,actualEvStepNumerator = r.evStepNumerator,
            actualEvStepDenominator = r.evStepDenominator,aeAuto = true,awbAuto = true,aeAwbUnlocked = true,
            configuredModeId = "photo",configuredAspectId = "4_3",actualBoundAspect4To3 = true,
            configuredLookId = r.recipe.look.id,configuredStrengthPercent = r.recipe.strengthPercent,
            restrictions = RecipeRestrictionReadback(true,true,true,true,true,true,true,true,true,true,true)
        )
    }
    private fun ready(text: String = "白天想拍照，清透"): Ready {
        val f = Fixture(text)
        val bind = requireNotNull(f.session.beginBinding())
        assertTrue(f.session.observeCapabilities(bind,caps()))
        if (f.session.view().phase == RecipeCameraPhase.ADJUSTMENT_REQUIRED)
            assertTrue(f.session.confirmAdjustment(bind))
        val apply = requireNotNull(f.session.claimApply(bind))
        val observed = actual(apply)
        assertTrue(f.session.observeReadback(apply,observed))
        assertEquals(RecipeCameraPhase.READY,f.session.view().phase)
        assertTrue(f.session.view().canShutter)
        return Ready(f,bind,apply,observed)
    }
    private fun prepared(ticket: RecipeCaptureTicket,kind: RecipeSaveKind,
                         width: Int = 4,height: Int = 3): RecipePreparedJpeg {
        val bytes = byteArrayOf(1,2,3,4)
        return RecipePreparedJpeg(ticket,kind,width,height,bytes.size.toLong(),recipeDigest(bytes)) {
            ByteArrayInputStream(bytes)
        }
    }
    private fun capture(r: Ready): RecipeCaptureTicket =
        requireNotNull(r.f.session.claimShutter(r.apply,r.actual))
    private fun process(r: Ready,capture: RecipeCaptureTicket,filterOk: Boolean = true): RecipeCaptureArtifacts {
        assertTrue(r.f.session.markProcessing(capture))
        val result = RecipeCaptureArtifacts(capture,prepared(capture,RecipeSaveKind.ORIGINAL_COLOR),
            if (filterOk) prepared(capture,RecipeSaveKind.PRIMARY) else null,
            filterOk && r.f.auth.recipe.look != AgentRecipeLook.ORIGINAL)
        assertTrue(r.f.session.finishProcessing(capture,result))
        return result
    }
    private fun receipt(save: RecipeSaveTicket,id: Long = 12L) = RecipeSavedReceipt(
        RecipeMediaRow("content://media/external_primary/images/media/" + id),save.prepared,
        save.prepared.byteCount,save.prepared.sha256)

    @Test fun unknownAuthorityCannotBindOrClaimAnyShutter() {
        val f = Fixture()
        f.auth.live = false
        assertNull(f.session.beginBinding())
        assertFalse(f.session.view().canShutter)
        assertFalse(f.session.view().canSaveOriginal)
    }

    @Test fun unsupportedStorageOrMissingPermissionPreventsBinding() {
        for (reason in listOf(RecipeCameraIssue.STORAGE_UNSUPPORTED,RecipeCameraIssue.CAMERA_PERMISSION)) {
            val f = Fixture()
            f.session.unavailableBeforeBind(reason)
            assertEquals(RecipeCameraPhase.UNSUPPORTED,f.session.view().phase)
            assertEquals(reason,f.session.view().issue)
            assertNull(f.session.beginBinding())
        }
    }

    @Test fun exactBindingOnlyAndActualCapabilityFailureDoesNotEnableShutter() {
        val f = Fixture()
        val binding = requireNotNull(f.session.beginBinding())
        assertNull(f.session.beginBinding())
        assertFalse(f.session.observeCapabilities(RecipeBindTicket(),caps()))
        assertTrue(f.session.observeCapabilities(binding,caps().copy(rearAvailable = false)))
        assertEquals(RecipeCapabilityFailure.REAR,f.session.view().capabilityFailure)
        assertEquals(RecipeCameraPhase.UNSUPPORTED,f.session.view().phase)
        assertNull(f.session.claimApply(binding))
        assertFalse(f.session.view().canShutter)
    }

    @Test fun explicitDeviceAdjustmentRequiresActualSeparateConfirmation() {
        val f = Fixture("想拍照，EV-0.3")
        val binding = requireNotNull(f.session.beginBinding())
        assertTrue(f.session.observeCapabilities(binding,caps()))
        assertEquals(RecipeCameraPhase.ADJUSTMENT_REQUIRED,f.session.view().phase)
        assertFalse(f.session.confirmAdjustment(RecipeBindTicket()))
        assertNull(f.session.claimApply(binding))
        assertTrue(f.session.confirmAdjustment(binding))
        val apply = requireNotNull(f.session.claimApply(binding))
        assertTrue(apply.expectation.adjustedEvExplicitlyConfirmed)
        assertFalse(f.session.confirmAdjustment(binding))
        assertNull(f.session.claimApply(binding))
        assertTrue(f.session.observeReadback(apply,actual(apply)))
        assertTrue(f.session.view().canShutter)
    }

    @Test fun pendingActualReadbackAndWrongRationalCannotEnableShutter() {
        val f = Fixture()
        val b = requireNotNull(f.session.beginBinding())
        assertTrue(f.session.observeCapabilities(b,caps()))
        val a = requireNotNull(f.session.claimApply(b))
        assertTrue(f.session.observeReadback(a,actual(a).copy(actualBoundAspect4To3 = null)))
        assertEquals(RecipeCameraPhase.PARTIAL,f.session.view().phase)
        assertFalse(f.session.view().canShutter)
        assertNull(f.session.claimShutter(a,actual(a)))
        assertTrue(f.session.observeReadback(a,actual(a).copy(actualEvStepDenominator = 2)))
        assertEquals(RecipeSettingsStatus.MISMATCH,f.session.view().readback)
        assertFalse(f.session.view().canShutter)
        assertTrue(f.session.observeReadback(a,actual(a)))
        assertEquals(RecipeCameraPhase.READY,f.session.view().phase)
    }

    @Test fun staleBindingReadbackNeverProvesSettingsCurrent() {
        val r = ready()
        val wrong = r.actual.copy(boundCameraIdentity = Any())
        assertTrue(r.f.session.observeReadback(r.apply,wrong))
        assertFalse(r.f.session.view().canShutter)
        assertNull(r.f.session.claimShutter(r.apply,wrong))
    }

    @Test fun shutterRechecksActualCurrentSettingsEvenAfterReadiness() {
        val r = ready()
        assertNull(r.f.session.claimShutter(r.apply,r.actual.copy(actualZoom = 1.2f)))
        assertFalse(r.f.session.view().canShutter)
        assertTrue(r.f.session.observeReadback(r.apply,r.actual))
        assertNotNull(r.f.session.claimShutter(r.apply,r.actual))
    }

    @Test fun oneManualCaptureClaimOnlyWhileActualCameraIsReady() {
        val r = ready()
        val ticket = capture(r)
        assertEquals(RecipeCameraPhase.CAPTURING,r.f.session.view().phase)
        assertFalse(r.f.session.view().canShutter)
        assertNull(r.f.session.claimShutter(r.apply,r.actual))
        assertNull(r.f.session.claimPrimarySave(ticket))
        assertTrue(r.f.session.captureCurrent(ticket))
    }

    @Test fun duplicateProcessingAndUnrelatedCaptureResultAreRejected() {
        val r = ready()
        val ticket = capture(r)
        assertTrue(r.f.session.markProcessing(ticket))
        assertFalse(r.f.session.markProcessing(ticket))
        val old = RecipeCaptureTicket(r.apply)
        assertFalse(r.f.session.finishProcessing(ticket,RecipeCaptureArtifacts(old,
            prepared(old,RecipeSaveKind.ORIGINAL_COLOR),prepared(old,RecipeSaveKind.PRIMARY),true)))
        assertEquals(RecipeCameraPhase.PROCESSING,r.f.session.view().phase)
    }

    @Test fun nonOriginalCannotClaimPrimarySuccessWithoutActualStyledRender() {
        val r = ready()
        val ticket = capture(r)
        assertTrue(r.f.session.markProcessing(ticket))
        assertTrue(r.f.session.finishProcessing(ticket,RecipeCaptureArtifacts(ticket,
            prepared(ticket,RecipeSaveKind.ORIGINAL_COLOR),prepared(ticket,RecipeSaveKind.PRIMARY),false)))
        assertEquals(RecipeCameraPhase.RENDER_FAILED,r.f.session.view().phase)
        assertNull(r.f.session.claimPrimarySave(ticket))
        assertTrue(r.f.session.view().canSaveOriginal)
    }

    @Test fun mismatchedActualPrimaryGeometryOrCaptureCannotBecomeSave() {
        val r = ready()
        val ticket = capture(r)
        assertTrue(r.f.session.markProcessing(ticket))
        assertTrue(r.f.session.finishProcessing(ticket,RecipeCaptureArtifacts(ticket,
            prepared(ticket,RecipeSaveKind.ORIGINAL_COLOR),prepared(ticket,RecipeSaveKind.PRIMARY,16,9),true)))
        assertNull(r.f.session.claimPrimarySave(ticket))
        assertTrue(r.f.session.view().canSaveOriginal)
    }

    @Test fun successfulRenderClaimsOnePrimaryWriteAndNoAutomaticSecondPhoto() {
        val r = ready()
        val ticket = capture(r)
        process(r,ticket)
        val save = requireNotNull(r.f.session.claimPrimarySave(ticket))
        assertEquals(RecipeSaveKind.PRIMARY,save.kind)
        assertTrue(save.claimWriter())
        assertFalse(save.claimWriter())
        assertNull(r.f.session.claimPrimarySave(ticket))
        assertNull(r.f.session.claimOriginalSave(ticket))
        assertNull(r.f.session.claimShutter(r.apply,r.actual))
        assertTrue(r.f.session.saveCurrent(save))
        assertTrue(r.f.session.finishSave(save,RecipeLocalSaveResult.Saved(receipt(save))))
        assertEquals(RecipeCameraPhase.SAVED,r.f.session.view().phase)
        assertTrue(r.f.session.view().canSaveOriginal)
        assertNull(r.f.session.view().currentOriginalReceipt)
    }

    @Test fun explicitOriginalSaveHasSeparateTicketAndCanBeClaimedOnlyOnce() {
        val r = ready()
        val ticket = capture(r)
        process(r,ticket)
        val primary = requireNotNull(r.f.session.claimPrimarySave(ticket))
        val firstReceipt = receipt(primary)
        assertTrue(r.f.session.finishSave(primary,RecipeLocalSaveResult.Saved(firstReceipt)))
        val orig = requireNotNull(r.f.session.claimOriginalSave(ticket))
        assertNotSame(primary,orig)
        assertEquals(RecipeSaveKind.ORIGINAL_COLOR,orig.kind)
        assertNull(r.f.session.claimOriginalSave(ticket))
        val original = receipt(orig,13L)
        assertTrue(r.f.session.finishSave(orig,RecipeLocalSaveResult.Saved(original)))
        assertSame(firstReceipt,r.f.session.view().currentPrimaryReceipt)
        assertSame(original,r.f.session.view().currentOriginalReceipt)
        assertFalse(r.f.session.view().canSaveOriginal)
        assertNull(r.f.session.claimOriginalSave(ticket))
    }

    @Test fun originalRecipeDoesNotInviteDuplicateAlreadySavedOriginal() {
        val r = ready("想拍照，原色")
        val ticket = capture(r)
        process(r,ticket)
        val primary = requireNotNull(r.f.session.claimPrimarySave(ticket))
        assertTrue(r.f.session.finishSave(primary,RecipeLocalSaveResult.Saved(receipt(primary))))
        assertFalse(r.f.session.view().canSaveOriginal)
        assertNull(r.f.session.claimOriginalSave(ticket))
    }

    @Test fun saveUnknownDoesNotReissueSamePrimaryAndOnlyExplicitNewCaptureMayFollow() {
        val r = ready()
        val ticket = capture(r)
        process(r,ticket)
        val save = requireNotNull(r.f.session.claimPrimarySave(ticket))
        assertTrue(r.f.session.finishSave(save,RecipeLocalSaveResult.Unknown(RecipeSaveFailure.FINALIZE)))
        assertEquals(RecipeCameraPhase.SAVE_UNKNOWN,r.f.session.view().phase)
        assertNull(r.f.session.claimPrimarySave(ticket))
        assertNull(r.f.session.view().currentPrimaryReceipt)
        val next = capture(r)
        assertNotSame(ticket,next)
        assertFalse(r.f.session.captureCurrent(ticket))
        assertFalse(r.f.session.finishSave(save,RecipeLocalSaveResult.Saved(receipt(save))))
    }

    @Test fun receiptFromAnotherPreparedFileCannotConfirmCurrentSave() {
        val r = ready()
        val ticket = capture(r)
        val result = process(r,ticket)
        val save = requireNotNull(r.f.session.claimPrimarySave(ticket))
        val unrelated = requireNotNull(result.originalColor)
        val falseReceipt = RecipeSavedReceipt(RecipeMediaRow("content://media/external/images/media/42"),
            unrelated,unrelated.byteCount,unrelated.sha256)
        assertTrue(r.f.session.finishSave(save,RecipeLocalSaveResult.Saved(falseReceipt)))
        assertEquals(RecipeCameraPhase.SAVE_UNKNOWN,r.f.session.view().phase)
        assertNull(r.f.session.view().currentPrimaryReceipt)
    }

    @Test fun renderFailurePreservesOnlyOptionalCurrentOriginalAndNoPrimaryWrite() {
        val r = ready()
        val ticket = capture(r)
        process(r,ticket,false)
        assertEquals(RecipeCameraPhase.RENDER_FAILED,r.f.session.view().phase)
        assertNull(r.f.session.claimPrimarySave(ticket))
        val original = requireNotNull(r.f.session.claimOriginalSave(ticket))
        assertTrue(r.f.session.finishSave(original,RecipeLocalSaveResult.Unknown(RecipeSaveFailure.READBACK)))
        assertEquals(RecipeCameraPhase.RENDER_FAILED,r.f.session.view().phase)
        assertFalse(r.f.session.view().canSaveOriginal)
        assertNull(r.f.session.claimOriginalSave(ticket))
    }

    @Test fun logicalExitClosesEveryTicketAndRejectsLateReceipt() {
        val r = ready()
        val ticket = capture(r)
        process(r,ticket)
        val save = requireNotNull(r.f.session.claimPrimarySave(ticket))
        r.f.session.close()
        assertEquals(RecipeCameraPhase.CLOSED,r.f.session.view().phase)
        assertEquals(RecipeCameraIssue.SAVE_UNKNOWN,r.f.session.view().issue)
        assertFalse(r.f.session.saveCurrent(save))
        assertFalse(r.f.session.finishSave(save,RecipeLocalSaveResult.Saved(receipt(save))))
        assertNull(r.f.session.beginBinding())
        assertNull(r.f.session.claimShutter(r.apply,r.actual))
        assertFalse(r.f.session.observeReadback(r.apply,r.actual))
    }

    @Test fun changingActualAuthorityBeforeCaptureProcessingOrSavingFailsClosed() {
        val r = ready()
        val ticket = capture(r)
        r.f.auth.live = false
        assertFalse(r.f.session.captureCurrent(ticket))
        assertFalse(r.f.session.markProcessing(ticket))
        assertNull(r.f.session.claimPrimarySave(ticket))
        assertFalse(r.f.session.view().canShutter)
        assertFalse(r.f.session.view().canSaveOriginal)
    }

    @Test fun noSilentRetryOrRebindAfterFailedActualBinding() {
        val f = Fixture()
        val b = requireNotNull(f.session.beginBinding())
        assertTrue(f.session.failBinding(b,RecipeCameraIssue.PREVIEW_UNAVAILABLE))
        assertEquals(RecipeCameraPhase.UNSUPPORTED,f.session.view().phase)
        assertNull(f.session.beginBinding())
        assertNull(f.session.claimApply(b))
    }

    @Test fun originalPrimaryUnknownCannotWriteSameCaptureViaOptionalOriginal() {
        val r = ready("拍照，原色")
        val ticket = capture(r)
        process(r,ticket)
        val primary = requireNotNull(r.f.session.claimPrimarySave(ticket))
        assertTrue(r.f.session.finishSave(primary,RecipeLocalSaveResult.Unknown(RecipeSaveFailure.FINALIZE)))
        assertEquals(RecipeCameraPhase.SAVE_UNKNOWN,r.f.session.view().phase)
        assertFalse(r.f.session.view().canSaveOriginal)
        assertNull(r.f.session.claimOriginalSave(ticket))
        r.f.session.close()
        assertEquals(RecipeCameraIssue.SAVE_UNKNOWN,r.f.session.view().issue)
        assertNull(r.f.session.view().readback)
    }

    @Test fun originalKnownNotSavedAllowsOnlySeparateExplicitOptionalSave() {
        val r = ready("拍照，原色")
        val ticket = capture(r)
        process(r,ticket)
        val primary = requireNotNull(r.f.session.claimPrimarySave(ticket))
        assertTrue(r.f.session.finishSave(primary,RecipeLocalSaveResult.NotSaved(RecipeSaveFailure.WRITE)))
        assertTrue(r.f.session.view().canSaveOriginal)
        val original = requireNotNull(r.f.session.claimOriginalSave(ticket))
        assertNull(r.f.session.claimOriginalSave(ticket))
        assertTrue(r.f.session.finishSave(original,RecipeLocalSaveResult.Saved(receipt(original))))
        assertFalse(r.f.session.view().canSaveOriginal)
    }

    @Test fun styledUnknownDoesNotRevivePrimaryButDistinctOriginalMayBeRequested() {
        val r = ready()
        val ticket = capture(r)
        process(r,ticket)
        val primary = requireNotNull(r.f.session.claimPrimarySave(ticket))
        assertTrue(r.f.session.finishSave(primary,RecipeLocalSaveResult.Unknown(RecipeSaveFailure.FINALIZE)))
        assertNull(r.f.session.claimPrimarySave(ticket))
        assertTrue(r.f.session.view().canSaveOriginal)
        val original = requireNotNull(r.f.session.claimOriginalSave(ticket))
        assertNotSame(primary,original)
        assertNull(r.f.session.claimOriginalSave(ticket))
    }

    @Test fun authorityWatchRevokesBeforeBindAndCannotReopenEvenIfSyntheticAuthorityReturns() {
        val f = Fixture()
        assertFalse(f.session.closeIfAuthorityLost())
        f.auth.live = false
        assertTrue(f.session.closeIfAuthorityLost())
        assertEquals(RecipeCameraPhase.CLOSED,f.session.view().phase)
        f.auth.live = true
        assertNull(f.session.beginBinding())
    }

    @Test fun authorityWatchPreservesUnknownForInFlightSaveAndRejectsLateReceipt() {
        val r = ready()
        val ticket = capture(r)
        process(r,ticket)
        val save = requireNotNull(r.f.session.claimPrimarySave(ticket))
        r.f.auth.live = false
        assertTrue(r.f.session.closeIfAuthorityLost())
        assertEquals(RecipeCameraPhase.CLOSED,r.f.session.view().phase)
        assertEquals(RecipeCameraIssue.SAVE_UNKNOWN,r.f.session.view().issue)
        assertFalse(r.f.session.finishSave(save,RecipeLocalSaveResult.Saved(receipt(save))))
        assertFalse(r.f.session.view().canSaveOriginal)
    }

    @Test fun originalOptionalUnknownWarningSurvivesClosureEvenAfterSeparateRenderFailure() {
        val r = ready()
        val ticket = capture(r)
        process(r,ticket,false)
        val save = requireNotNull(r.f.session.claimOriginalSave(ticket))
        assertTrue(r.f.session.finishSave(save,RecipeLocalSaveResult.Unknown(RecipeSaveFailure.READBACK)))
        assertEquals(RecipeCameraPhase.RENDER_FAILED,r.f.session.view().phase)
        r.f.session.close()
        assertEquals(RecipeCameraIssue.SAVE_UNKNOWN,r.f.session.view().issue)
    }
}
