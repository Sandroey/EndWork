package com.example.mpfor200.agent.photography

import com.example.mpfor200.imaging.CameraLook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentCameraRecipeTest {
    private val current = AgentCameraContext(true)
    private val planner = AgentCameraRecipePlanner
    private val device = AgentCameraDeviceResolver
    private fun recipe(text: String, context: AgentCameraContext = current): AgentCameraRecipe {
        val result = planner.inferLocal(text, context)
        assertTrue("expected camera suggestion for fixture: " + text, result is AgentCameraProposal.Proposed)
        return (result as AgentCameraProposal.Proposed).recipe
    }
    private fun reason(text: String, context: AgentCameraContext = current): RecipeClarification {
        val result = planner.inferLocal(text, context)
        assertTrue("expected clarification for fixture: " + text, result is AgentCameraProposal.Clarify)
        return (result as AgentCameraProposal.Clarify).reason
    }
    private fun caps() = RecipeDeviceCaps(true, 0.7f, 5f, true, true, true, true,
        true, 1, 3, -6, 6, Any())
    private fun resolved(text: String = "白天想拍街景", caps: RecipeDeviceCaps = caps()) =
        device.resolve(recipe(text), caps) as AgentRecipeResolution.Resolved
    private fun failure(recipe: AgentCameraRecipe, caps: RecipeDeviceCaps): RecipeCapabilityFailure =
        (device.resolve(recipe, caps) as AgentRecipeResolution.Unsupported).reason

    @Test fun nanjingNikonCaptureWishesProduceApproximateLocalCandidate() {
        val plan = recipe("我想去南京拍照，喜欢尼康风格")
        assertEquals(RecipeBrand.NIKON_INSPIRED, plan.preferences.brand)
        assertEquals(AgentRecipeLook.CLEAN_DAYLIGHT, plan.look)
        assertEquals("S14", plan.look.id)
        assertTrue(plan.approximateBrandLook)
        assertFalse(plan.explicitEv)
        assertEquals(0, plan.desiredEvTenths) // no invented scene, no brand EV specification
    }

    @Test fun sonyRx100ExplicitCaptureIsConservativeAndNotBlackWhite() {
        val plan = recipe("想拍出索尼黑卡 RX100 风格的照片")
        assertEquals(RecipeBrand.RX100_INSPIRED, plan.preferences.brand)
        assertEquals(AgentRecipeLook.CLEAN_DAYLIGHT, plan.look)
        assertTrue(plan.approximateBrandLook)
        assertEquals(45, plan.strengthPercent)
        assertNotEquals(AgentRecipeLook.CLASSIC_MONO, plan.look)
    }

    @Test fun scenesInsteadOfManufacturersDetermineExposureRecommendation() {
        val day = recipe("白天拍照，尼康风格")
        val night = recipe("晚上拍照，尼康风格")
        val portrait = recipe("白天拍人像，索尼RX100风格")
        assertEquals(-3, day.desiredEvTenths)
        assertEquals(0, night.desiredEvTenths)
        assertEquals(0, portrait.desiredEvTenths)
        assertTrue(night.strengthPercent < day.strengthPercent)
        assertEquals("photo", night.modeId)
        assertEquals("photo", portrait.modeId)
    }

    @Test fun bareBrandWithoutContextDoesNotInventCaptureIntent() {
        assertEquals(RecipeClarification.CAPTURE_CONTEXT_MISSING, reason("索尼黑卡"))
        assertEquals(RecipeClarification.CAPTURE_CONTEXT_MISSING, reason("尼康风格"))
    }

    @Test fun precedingCurrentUserCaptureContextCanRefineAnIncompleteFollowingInstruction() {
        val previous = AgentCameraPreferences(lighting = RecipeLighting.DAYLIGHT, subject = RecipeSubject.STREET)
        val context = AgentCameraContext(true, previous)
        val result = recipe("尼康风格", context)
        assertEquals(RecipeLighting.DAYLIGHT, result.preferences.lighting)
        assertEquals(RecipeSubject.STREET, result.preferences.subject)
        assertEquals(RecipeBrand.NIKON_INSPIRED, result.preferences.brand)
        assertEquals(-3, result.desiredEvTenths)
        assertSame(AgentCameraProposal.NotApplicable, planner.inferLocal("谢谢", context))
    }

    @Test fun selectedImageExplanationShoppingAndExistingImageEditDoNotRoute() {
        val previous = AgentCameraPreferences(brand = RecipeBrand.NIKON_INSPIRED)
        for (text in listOf("尼康与索尼黑卡区别", "RX100 值得买吗", "不要拍照，告诉我相机是什么",
                "这张照片精修成尼康风格", "P图成Sony RX100风格", "camera specs RX100")) {
            assertSame(text, AgentCameraProposal.NotApplicable,
                planner.inferLocal(text, AgentCameraContext(true, previous)))
        }
        assertSame(AgentCameraProposal.NotApplicable,
            planner.inferLocal("帮我拍白天尼康风格", AgentCameraContext(false, previous)))
    }

    @Test fun typedSuggestionAloneCannotCreateCaptureOrInventCapabilities() {
        val invented = AgentCameraHint(true, AgentCameraPreferences(brand = RecipeBrand.RX100_INSPIRED))
        assertEquals(RecipeClarification.CAPTURE_CONTEXT_MISSING,
            (planner.inferLocal("你好", current, invented) as AgentCameraProposal.Clarify).reason)
        assertEquals(RecipeClarification.MODEL_HINT_CONFLICT,
            (planner.inferLocal("想拍尼康风格", current, invented) as AgentCameraProposal.Clarify).reason)
        val grounded = AgentCameraHint(true, AgentCameraPreferences(
            lighting = RecipeLighting.DAYLIGHT, brand = RecipeBrand.RX100_INSPIRED))
        assertTrue(planner.inferLocal("白天想拍索尼RX100风格", current, grounded) is AgentCameraProposal.Proposed)
        assertEquals(RecipeClarification.MODEL_HINT_CONFLICT,
            (planner.inferLocal("想拍照", current, AgentCameraHint(false, AgentCameraPreferences()))
                as AgentCameraProposal.Clarify).reason)
    }

    @Test fun explicitToneTakesPriorityOverApproximateBrandLook() {
        val plan = recipe("想拍索尼RX100风格的复古胶片")
        assertEquals(RecipeTone.FILM, plan.preferences.tone)
        assertEquals(AgentRecipeLook.RETRO_FILM, plan.look)
        assertEquals("S07", plan.look.id)
        assertTrue(plan.approximateBrandLook)
    }

    @Test fun daylightLowContrastUsesActualSoftCoolLook() {
        val plan = recipe("白天想拍照，清透低反差，尼康风格")
        assertEquals(RecipeContrast.LOW, plan.preferences.contrast)
        assertEquals(AgentRecipeLook.COOL_SOFT, plan.look)
        assertEquals("S04", plan.look.id)
    }

    @Test fun portraitSubjectAndWarmSoftPreferenceComposeWithoutPortraitMode() {
        val plan = recipe("室内想拍人像，暖色柔和")
        assertEquals(RecipeSubject.PORTRAIT, plan.preferences.subject)
        assertEquals(RecipeLighting.INDOOR, plan.preferences.lighting)
        assertEquals(RecipeContrast.LOW, plan.preferences.contrast)
        assertEquals(AgentRecipeLook.WARM_SOFT, plan.look)
        assertEquals("photo", plan.modeId)
    }

    @Test fun forestIsSpecificLandscapeAndExplicitCoolToneUsesLocalForestLook() {
        val plan = recipe("白天想拍森林风景，偏冷")
        assertEquals(RecipeSubject.FOREST, plan.preferences.subject)
        assertEquals(AgentRecipeLook.FOREST, plan.look)
    }

    @Test fun warmSunsetIsGoldenLightButNotInferredFromAnyBrand() {
        val plan = recipe("夕阳拍照，暖金")
        assertEquals(RecipeLighting.SUNSET, plan.preferences.lighting)
        assertEquals(AgentRecipeLook.GOLDEN_LIGHT, plan.look)
        assertEquals(-3, plan.desiredEvTenths)
    }

    @Test fun ordinaryNightDoesNotSilentlyBecomeCloudNightOrHongKongLook() {
        val ordinary = recipe("晚上拍照")
        assertEquals(AgentRecipeLook.ORIGINAL, ordinary.look)
        assertEquals(0, ordinary.strengthPercent)
        val explicit = recipe("夜景街拍，想拍港风")
        assertEquals(AgentRecipeLook.HONG_KONG_LIGHTS, explicit.look)
        assertTrue(explicit.nativeSingleCapture)
        assertTrue(explicit.cloudOff)
        assertEquals(RecipeClarification.CONFLICTING_PREFERENCES, reason("白天拍照，港风"))
    }

    @Test fun monochromeRequiresActualExplicitPreference() {
        val mono = recipe("我想拍黑白照片，高反差")
        assertEquals(AgentRecipeLook.CLASSIC_MONO, mono.look)
        assertNotEquals(AgentRecipeLook.CLASSIC_MONO, recipe("我想拍索尼黑卡风格").look)
    }

    @Test fun originalRequestPreservesNoFilterAndRejectsConflictingStyle() {
        val original = recipe("想拍照，不加滤镜")
        assertEquals(AgentRecipeLook.ORIGINAL, original.look)
        assertEquals(0, original.strengthPercent)
        assertEquals(0, original.desiredEvTenths)
        assertEquals(RecipeClarification.ORIGINAL_CONFLICT, reason("想拍尼康风格但不加滤镜"))
        assertEquals(RecipeClarification.ORIGINAL_CONFLICT, reason("想拍原色，加高对比"))
    }

    @Test fun cameraAndToneConflictsOrNegativePreferencesClarify() {
        for (text in listOf("拍照，尼康和索尼RX100风格", "白天又晚上拍照",
                "想拍照，低反差和高反差", "想拍照，不要黑白", "想拍照，不要暖调",
                "想拍照，清透柔和高对比", "想拍照，黑白低对比")) {
            assertEquals(text, RecipeClarification.CONFLICTING_PREFERENCES, reason(text))
        }
    }

    @Test fun unsupportedCameraModesManualLensAndOtherCaptureControlsAreNotAliases() {
        for (text in listOf("想拍照，用RAW", "想拍照ISO 100", "想拍照，1/1000快门",
                "想拍照，手动白平衡", "想拍照，色温5600K", "想拍照，35毫米",
                "想拍照，2x", "想拍照，0.5倍", "想拍照，16:9",
                "想拍夜景模式", "想拍人像模式", "想拍照，200MP", "想拍照，自动拍摄",
                "想拍照，即梦精修", "想拍照自动发布")) {
            assertEquals(text, RecipeClarification.UNSUPPORTED_CONTROL, reason(text))
        }
    }

    @Test fun supportedExplicitAutoRearOneTimesFourThreeDoesNotTriggerManualGuard() {
        val r = recipe("想拍照，自动ISO，自动白平衡，1x，4:3")
        assertTrue(r.rear)
        assertTrue(r.autoExposure && r.autoWhiteBalance && r.aeAwbUnlocked)
        assertEquals("4_3", r.aspectId)
        assertEquals(1f, r.zoom, 0f)
    }

    @Test fun explicitExposureOverridesDefaultOnlyAtExistingUiValues() {
        val plus = recipe("白天想拍照，曝光补偿+2EV")
        assertEquals(20, plus.desiredEvTenths)
        assertTrue(plus.explicitEv)
        val minus = recipe("想拍照，EV -0.7")
        assertEquals(-7, minus.desiredEvTenths)
        assertTrue(minus.explicitEv)
        assertEquals(12, planner.evUiIndex(20))
        assertEquals(6, planner.evUiIndex(0))
        assertNull(planner.evUiIndex(5))
    }

    @Test fun ambiguousOrUnsupportedExposureNeverFallsBackSilently() {
        for (text in listOf("想拍照，曝光补偿+0.5", "想拍照，3EV", "想拍照，1.2345EV",
                "想拍照，曝光补偿", "想拍照，曝光补偿+1或-1",
                "想拍照，EV+1，曝光补偿不确定")) {
            assertEquals(text, RecipeClarification.UNSUPPORTED_EV, reason(text))
        }
        assertEquals(RecipeClarification.CONFLICTING_PREFERENCES, reason("想拍照，EV+1，EV-1"))
    }

    @Test fun explicitStrengthIsValidatedAndNeverChangesOriginalIntoFilter() {
        assertEquals(25, recipe("想拍照，清透，滤镜强度25%").strengthPercent)
        assertEquals(RecipeClarification.UNSUPPORTED_STRENGTH, reason("想拍照，清透，滤镜强度101%"))
        assertEquals(RecipeClarification.UNSUPPORTED_STRENGTH, reason("想拍照，滤镜强度-20%"))
        assertEquals(RecipeClarification.ORIGINAL_CONFLICT, reason("想拍原图，滤镜强度70%"))
        assertEquals(RecipeClarification.ORIGINAL_CONFLICT, reason("想拍清透，滤镜强度0%"))
    }

    @Test fun selectedLocalLookIdsAllExistExactlyAndNeverUseCloudOnlyOrBacklight() {
        val options = CameraLook.options(false)
        for (look in AgentRecipeLook.entries) {
            val actual = options.single { it.id == look.id }
            assertFalse(actual.cloudOnly)
            assertFalse(actual.backlightOnly)
        }
        val plan = recipe("想拍清透")
        assertEquals(options.single { it.id == plan.look.id }.label, plan.localLookLabel)
    }

    @Test fun malformedOrOversizedRawNeverCreatesCandidate() {
        assertSame(AgentCameraProposal.NotApplicable, planner.inferLocal("想拍照\u0000", current))
        assertSame(AgentCameraProposal.NotApplicable, planner.inferLocal("想拍照\uD800", current))
        assertSame(AgentCameraProposal.NotApplicable, planner.inferLocal("想拍照" + "x".repeat(1001), current))
    }

    @Test fun fixedSessionRequiresLocalStandardPhotoAndNoAutomaticEffects() {
        val r = recipe("白天想拍街景，尼康风格")
        assertEquals("photo", r.modeId)
        assertEquals("4_3", r.aspectId)
        assertEquals(0, r.resolutionTier)
        assertTrue(r.flashOff && r.hdrOff && r.nativeSingleCapture && r.neutralPalette)
        assertTrue(r.cloudOff && r.coachOff && r.automaticAgentOff && r.gpsOff &&
            r.publicationOff && r.autoShutterOff)
        for (effect in RecipeEffect.entries) {
            val onlyLocalSetup = effect in listOf(RecipeEffect.CONFIGURE_LOCAL, RecipeEffect.PREVIEW_LOCAL)
            val manualCapture = effect in listOf(RecipeEffect.USER_SHUTTER, RecipeEffect.SAVE_CAPTURE_LOCAL)
            assertEquals(effect.name, onlyLocalSetup, AgentRecipeEffects.permits(effect))
            assertEquals(effect.name, onlyLocalSetup || manualCapture, AgentRecipeEffects.permits(effect, true))
        }
    }

    @Test fun unknownDeviceIsCandidateNotResolvedOrApplied() {
        val r = recipe("我想拍索尼RX100风格")
        val result = device.resolve(r, null) as AgentRecipeResolution.Candidate
        assertSame(r, result.recipe)
    }

    @Test fun actualRationalCompensationSeparatesRequestedUiAndDeviceIndex() {
        val r = resolved("想拍照，曝光补偿-0.3")
        assertEquals(-3, r.recipe.desiredEvTenths)
        assertEquals(5, r.uiEvIndex)
        assertEquals(-1, r.deviceEvIndex)
        assertEquals(-1.0 / 3.0, r.deviceEv, 0.000001)
        assertTrue(r.evAdjusted)
        assertTrue(r.requiresAdjustmentConfirmation)
    }

    @Test fun neutralAndExactlyRepresentableExposureDoNotClaimAnAdjustment() {
        val neutral = resolved("室内想拍人像")
        assertEquals(0, neutral.deviceEvIndex)
        assertEquals(0.0, neutral.deviceEv, 0.0)
        assertFalse(neutral.evAdjusted)
        val exact = resolved("想拍照，EV+1")
        assertEquals(3, exact.deviceEvIndex)
        assertEquals(1.0, exact.deviceEv, 0.000001)
        assertFalse(exact.requiresAdjustmentConfirmation)
        val recommend = resolved("白天想拍照")
        assertTrue(recommend.evAdjusted)
        assertFalse(recommend.requiresAdjustmentConfirmation)
    }

    @Test fun noRearOrSupportedNativeOneTimesOrAspectCannotBeSilentlySubstituted() {
        val r = recipe("拍照")
        assertEquals(RecipeCapabilityFailure.REAR, failure(r, caps().copy(rearAvailable = false)))
        assertEquals(RecipeCapabilityFailure.ZOOM, failure(r, caps().copy(nativeZoomMin = 1.2f)))
        assertEquals(RecipeCapabilityFailure.ZOOM, failure(r, caps().copy(nativeZoomMax = 0.8f)))
        assertEquals(RecipeCapabilityFailure.ZOOM, failure(r, caps().copy(nativeZoomMax = Float.NaN)))
        assertEquals(RecipeCapabilityFailure.ZOOM, failure(r, caps().copy(nativeZoomMin = 0f)))
        assertEquals(RecipeCapabilityFailure.ASPECT, failure(r, caps().copy(ratio4To3Available = false)))
    }

    @Test fun actualAutoAndLocalLookCapabilitiesMustBeSupported() {
        val r = recipe("想拍清透")
        assertEquals(RecipeCapabilityFailure.AUTO_EXPOSURE, failure(r, caps().copy(autoExposureAvailable = false)))
        assertEquals(RecipeCapabilityFailure.AUTO_WHITE_BALANCE, failure(r, caps().copy(autoWhiteBalanceAvailable = false)))
        assertEquals(RecipeCapabilityFailure.LOCAL_LOOK, failure(r, caps().copy(localPreviewAvailable = false)))
        assertTrue(device.resolve(recipe("想拍原色"), caps().copy(localPreviewAvailable = false))
            is AgentRecipeResolution.Resolved)
    }

    @Test fun unsupportedOrInvalidEvCompensationDoesNotFakeNeutralOrClamp() {
        val r = recipe("想拍照，EV+2")
        for (c in listOf(caps().copy(exposureCompensationSupported = false),
            caps().copy(evStepNumerator = 0), caps().copy(evStepDenominator = 0),
            caps().copy(evMinIndex = 1), caps().copy(evMaxIndex = -1))) {
            assertEquals(RecipeCapabilityFailure.EXPOSURE_COMPENSATION, failure(r, c))
        }
        assertEquals(RecipeCapabilityFailure.EV_RANGE, failure(r, caps().copy(evMaxIndex = 3)))
        assertEquals(RecipeCapabilityFailure.EV_RANGE, failure(recipe("想拍照，EV-2"), caps().copy(evMinIndex = -3)))
    }

    private fun expectation(resolved: AgentRecipeResolution.Resolved = resolved()) =
        RecipeReadbackExpectation(resolved, Any())
    private fun blank(e: RecipeReadbackExpectation) = RecipeReadback(e.launchIdentity, e.boundCameraIdentity, true)
    private fun realSettingsFixture(e: RecipeReadbackExpectation) = blank(e).copy(
        zoomFuture = RecipeFuture.SUCCESS, evFuture = RecipeFuture.SUCCESS,
        exposureOverrideClearFuture = RecipeFuture.SUCCESS, rear = true, actualZoom = 1f,
        actualEvIndex = e.resolved.deviceEvIndex,
        actualEvStepNumerator = e.resolved.evStepNumerator, actualEvStepDenominator = e.resolved.evStepDenominator,
        aeAuto = true, awbAuto = true, aeAwbUnlocked = true,
        configuredModeId = "photo", configuredAspectId = "4_3", actualBoundAspect4To3 = true,
        configuredLookId = e.resolved.recipe.look.id, configuredStrengthPercent = e.resolved.recipe.strengthPercent,
        restrictions = RecipeRestrictionReadback(true, true, true, true, true, true, true, true, true, true, true)
    )

    @Test fun pendingOrUiLabelsAloneDoNotProveActualSettingsWereApplied() {
        val e = expectation()
        assertEquals(RecipeSettingsStatus.PENDING, AgentCameraReadback.assess(e, blank(e)))
        val labels = blank(e).copy(configuredModeId = "photo", configuredAspectId = "4_3",
            configuredLookId = e.resolved.recipe.look.id, configuredStrengthPercent = e.resolved.recipe.strengthPercent)
        assertEquals(RecipeSettingsStatus.PARTIAL, AgentCameraReadback.assess(e, labels))
        assertEquals(RecipeSettingsStatus.PARTIAL,
            AgentCameraReadback.assess(e, realSettingsFixture(e).copy(evFuture = RecipeFuture.PENDING)))
    }

    @Test fun staleLaunchOrBindingOrLostCurrentCannotCompleteNewCameraSelection() {
        val e = expectation()
        val read = realSettingsFixture(e)
        for (stale in listOf(read.copy(launchIdentity = Any()), read.copy(boundCameraIdentity = Any()),
            read.copy(stillCurrent = false))) {
            assertEquals(RecipeSettingsStatus.NOT_CURRENT, AgentCameraReadback.assess(e, stale))
        }
    }

    @Test fun explicitDeviceAdjustmentRequiresSeparateConfirmationBeforeVerification() {
        val e = expectation(resolved("想拍照，EV-0.3"))
        assertEquals(RecipeSettingsStatus.ADJUSTMENT_REQUIRED,
            AgentCameraReadback.assess(e, realSettingsFixture(e)))
        val confirmed = RecipeReadbackExpectation(e.resolved, e.launchIdentity, true)
        assertEquals(RecipeSettingsStatus.SETTINGS_VERIFIED,
            AgentCameraReadback.assess(confirmed, realSettingsFixture(confirmed)))
    }

    @Test fun actualFutureFailureOrReadbackMismatchCannotBecomeApplied() {
        val e = expectation()
        val read = realSettingsFixture(e)
        for (bad in listOf(read.copy(zoomFuture = RecipeFuture.FAILURE),
            read.copy(evFuture = RecipeFuture.FAILURE), read.copy(exposureOverrideClearFuture = RecipeFuture.FAILURE),
            read.copy(actualZoom = 1.1f), read.copy(actualZoom = Float.NaN), read.copy(rear = false),
            read.copy(actualEvIndex = 0), read.copy(aeAuto = false), read.copy(awbAuto = false),
            read.copy(aeAwbUnlocked = false), read.copy(configuredAspectId = "16_9"),
            read.copy(configuredModeId = "night"), read.copy(configuredLookId = "S02"),
            read.copy(configuredStrengthPercent = 0))) {
            assertEquals(RecipeSettingsStatus.MISMATCH, AgentCameraReadback.assess(e, bad))
        }
    }

    @Test fun unavailableOrContradictorySideEffectRestrictionsPreventVerifiedStatus() {
        val e = expectation()
        val read = realSettingsFixture(e)
        val r = requireNotNull(read.restrictions)
        assertEquals(RecipeSettingsStatus.PARTIAL, AgentCameraReadback.assess(e, read.copy(restrictions = null)))
        assertEquals(RecipeSettingsStatus.PARTIAL, AgentCameraReadback.assess(e,
            read.copy(restrictions = r.copy(gpsOff = null))))
        for (bad in listOf(r.copy(cloudFilterOff = false), r.copy(cloudCoachOff = false),
            r.copy(autoAgentOff = false), r.copy(gpsOff = false), r.copy(publishOff = false),
            r.copy(autoShutterOff = false), r.copy(nativeResolution = false), r.copy(hdrOff = false))) {
            assertEquals(RecipeSettingsStatus.MISMATCH, AgentCameraReadback.assess(e, read.copy(restrictions = bad)))
        }
    }

    @Test fun cameraQualityQuestionsAreNotProposalsDespiteCaptureWords() {
        for (text in listOf("索尼黑卡拍照怎么样？", "尼康拍摄效果如何？", "索尼RX100拍照好不好？",
            "尼康拍照效果怎么样", "富士拍照效果如何")) {
            assertSame(text, AgentCameraProposal.NotApplicable, planner.inferLocal(text, current))
        }
        assertTrue(planner.inferLocal("能不能帮我拍出索尼RX100风格的照片？", current) is AgentCameraProposal.Proposed)
    }

    @Test fun originalColorAndNoFilterSynonymsAreHardConstraints() {
        for (text in listOf("想拍照，不要加滤镜", "想拍照，别加滤镜", "想拍照，保持原色",
            "想拍照，别调色", "想拍照，不允许滤镜", "想拍照，原始色彩")) {
            val p = recipe(text)
            assertEquals(text, AgentRecipeLook.ORIGINAL, p.look)
            assertEquals(0, p.strengthPercent)
        }
        assertEquals(RecipeClarification.ORIGINAL_CONFLICT, reason("想拍尼康风格，别加滤镜"))
        assertEquals(RecipeClarification.CONFLICTING_PREFERENCES, reason("想拍照，暖调但保持原色"))
    }

    @Test fun unsupportedOtherManufacturerOrSensorStyleCannotBecomeAGenericLook() {
        for (text in listOf("想拍富士风格", "想拍佳能风格", "想拍徕卡质感", "想拍哈苏风格",
            "想拍柯达风格", "想拍CCD风格", "想拍索尼A7风格")) {
            assertEquals(text, RecipeClarification.UNSUPPORTED_CONTROL, reason(text))
        }
        val prior = AgentCameraContext(true, AgentCameraPreferences())
        assertEquals(RecipeClarification.UNSUPPORTED_CONTROL, reason("富士风格", prior))
        assertTrue(planner.inferLocal("想拍出索尼RX100风格", current) is AgentCameraProposal.Proposed)
    }

    @Test fun rangeStrengthAndUnsupportedHdrCannotBeSilentlyIgnored() {
        for (text in listOf("想拍清透，滤镜强度30%或50%", "想拍清透，滤镜强度30或50%",
            "想拍清透，滤镜强度30%~50%")) {
            assertEquals(text, RecipeClarification.CONFLICTING_PREFERENCES, reason(text))
        }
        assertEquals(RecipeClarification.UNSUPPORTED_CONTROL, reason("想拍照，HDR"))
        assertEquals(RecipeClarification.UNSUPPORTED_CONTROL, reason("想拍照，HDR模式"))
        assertTrue(recipe("想拍照，关闭HDR").hdrOff)
    }

    @Test fun forgedRecipeFieldsCannotClaimCatalogStrengthOrExplicitEv() {
        val r = recipe("想拍清透，EV+1，滤镜强度25%")
        fun forged(look: AgentRecipeLook = r.look, label: String = r.localLookLabel,
                   strength: Int = r.strengthPercent, ev: Int = r.desiredEvTenths): Boolean =
            runCatching { AgentCameraRecipe(r.preferences, look, label, strength, ev) }.isFailure
        assertTrue(forged(label = "invented"))
        assertTrue(forged(strength = -1))
        assertTrue(forged(strength = 101))
        assertTrue(forged(strength = 50))
        assertTrue(forged(ev = 17))
        assertTrue(forged(ev = 5))
        assertTrue(forged(look = AgentRecipeLook.ORIGINAL))
        assertFalse(forged())
    }

    @Test fun capabilityResolutionCannotBeRelabelledAsAnIndependentCameraBinding() {
        val a = caps()
        val b = a.copy(boundCameraIdentity = Any(), evStepNumerator = 1, evStepDenominator = 2)
        val res = resolved("白天想拍照", a)
        val expectation = RecipeReadbackExpectation(res, Any())
        assertSame(a.boundCameraIdentity, expectation.boundCameraIdentity)
        val wrongBinding = realSettingsFixture(expectation).copy(boundCameraIdentity = b.boundCameraIdentity,
            actualEvStepNumerator = b.evStepNumerator, actualEvStepDenominator = b.evStepDenominator)
        assertEquals(RecipeSettingsStatus.NOT_CURRENT, AgentCameraReadback.assess(expectation, wrongBinding))
        val sameIndexWrongStep = wrongBinding.copy(boundCameraIdentity = a.boundCameraIdentity)
        assertEquals(RecipeSettingsStatus.MISMATCH, AgentCameraReadback.assess(expectation, sameIndexWrongStep))
        val equivalentRational = realSettingsFixture(expectation).copy(actualEvStepNumerator = 2, actualEvStepDenominator = 6)
        assertEquals(RecipeSettingsStatus.SETTINGS_VERIFIED, AgentCameraReadback.assess(expectation, equivalentRational))
    }

    @Test fun actualRationalAndBoundAspectRequireRealEvidenceBeyondUiChoice() {
        val e = expectation()
        val read = realSettingsFixture(e)
        assertEquals(RecipeSettingsStatus.PARTIAL,
            AgentCameraReadback.assess(e, read.copy(actualEvStepNumerator = null)))
        assertEquals(RecipeSettingsStatus.MISMATCH,
            AgentCameraReadback.assess(e, read.copy(actualEvStepDenominator = 0)))
        assertEquals(RecipeSettingsStatus.PARTIAL,
            AgentCameraReadback.assess(e, read.copy(actualBoundAspect4To3 = null)))
        assertEquals(RecipeSettingsStatus.MISMATCH,
            AgentCameraReadback.assess(e, read.copy(actualBoundAspect4To3 = false)))
    }

    @Test fun concisePortraitCaptureAndPortraitQualityQuestionRemainDistinct() {
        val proposed = recipe("白天拍人像，索尼RX100风格")
        assertEquals(RecipeSubject.PORTRAIT, proposed.preferences.subject)
        assertEquals(RecipeLighting.DAYLIGHT, proposed.preferences.lighting)
        assertEquals("photo", proposed.modeId)
        for (question in listOf("尼康拍人像怎么样？", "索尼RX100拍人像效果如何？",
            "拍人像效果怎么样", "尼康拍人像好不好", "不要拍人像")) {
            assertSame(question, AgentCameraProposal.NotApplicable, planner.inferLocal(question, current))
        }
        assertEquals(RecipeClarification.UNSUPPORTED_CONTROL, reason("拍人像模式"))
    }

    @Test fun futureCapturePlusJimengClarifiesButOlderPhotoEditingStaysSeparate() {
        assertEquals(RecipeClarification.UNSUPPORTED_CONTROL, reason("想拍照，即梦精修"))
        assertEquals(RecipeClarification.UNSUPPORTED_CONTROL, reason("白天拍人像，再即梦精修"))
        for (edit in listOf("这张照片即梦精修", "即梦精修", "不要拍照，即梦精修",
            "想把这张图精修成尼康风格", "想拍照，精修")) {
            assertSame(edit, AgentCameraProposal.NotApplicable, planner.inferLocal(edit, current))
        }
        assertFalse(AgentRecipeEffects.permits(RecipeEffect.CLOUD_FILTER, true))
        assertFalse(AgentRecipeEffects.permits(RecipeEffect.AUTO_AGENT, true))
    }

    @Test fun matchingFullyObservedSyntheticSettingsVerifyOnlySettingsNotPhoto() {
        val e = expectation()
        assertEquals(RecipeSettingsStatus.SETTINGS_VERIFIED,
            AgentCameraReadback.assess(e, realSettingsFixture(e)))
        // There is no operation here to open the camera, shoot, render or save a photo.
        assertFalse(AgentRecipeEffects.permits(RecipeEffect.AUTO_SHUTTER, true))
    }
}
