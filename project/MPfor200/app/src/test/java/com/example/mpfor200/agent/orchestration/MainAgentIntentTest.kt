package com.example.mpfor200.agent.orchestration

import com.example.mpfor200.agent.photography.*
import com.example.mpfor200.screens.ai.CapturePreset
import org.junit.Assert.*
import org.junit.Test

class MainAgentIntentTest {
    private val convo=Any();private val page=Any();private val notice=Any();private val continuity=Any()
    private val installed=AgentToolInventory(setOf(AgentToolId.CAMERA_RECIPE))
    private fun scope(ordinal:Long=1,conversation:Any=convo,owner:Any=page,auth:Any=notice,
        boundary:Any=continuity)=MainAgentScope(conversation,owner,auth,boundary,Any(),ordinal,Any())
    private fun ctx(scope:MainAgentScope=scope(),inventory:AgentToolInventory=installed,
        source:MainAgentSource=MainAgentSource.KNOWN_NONE, foreground:Boolean=true,
        surface:MainAgentSurface=MainAgentSurface.ASSISTANT,chat:Boolean=true,
        evidence:List<MainUserEvidence> = emptyList(),quote:MainExplicitQuote?=null,
        previous:MainCameraContinuity?=null) =
        MainIntentContext(scope,foreground,surface,source,chat,inventory,evidence,quote,previous)
    private fun plan(raw:String,c:MainIntentContext=ctx(),model:AgentModelToolCandidate?=null)=MainAgentIntent.plan(raw,c,model)
    private fun camera(raw:String,c:MainIntentContext=ctx())=plan(raw,c).decision as MainIntentDecision.CameraSuggested
    private fun ev(id:Long,text:String,ordinal:Long?=null,role:MainUserEvidenceRole=MainUserEvidenceRole.USER,
        c:Any=convo,p:Any=page,n:Any=notice,b:Any=continuity) = MainUserEvidence(c,p,n,b,id,ordinal,role,text)

    @Test fun actualNanjingNikonRequestUsesExistingRecipeWorkerAndApproximateLocalLook() {
        val c=ctx();val card=camera("我想去南京拍照，喜欢尼康风格",c)
        assertEquals(RecipeBrand.NIKON_INSPIRED,card.proposal.recipe.preferences.brand)
        assertEquals(AgentRecipeLook.CLEAN_DAYLIGHT,card.proposal.recipe.look)
        assertTrue(card.proposal.matchesCurrent(c))
        assertFalse(card.proposal.handoffAvailable)
    }
    @Test fun incompleteSonyBrandUsesOnlyExactConsecutiveGroundedPhotographyContext() {
        val first=camera("想去南京拍照，街拍",ctx(scope(1)))
        val next=camera("索尼黑卡",ctx(scope(2),previous=first.continuation))
        assertEquals(RecipeBrand.RX100_INSPIRED,next.proposal.recipe.preferences.brand)
        assertEquals(RecipeSubject.STREET,next.proposal.recipe.preferences.subject)
        assertEquals(AgentRecipeLook.CLEAN_DAYLIGHT,next.proposal.recipe.look)
        assertTrue(next.proposal.recipe.strengthPercent in 1..100)
    }
    @Test fun currentExplicitPreferencesModifyTheExistingTypedRecipeNotAnInventedProfile() {
        val first=camera("拍一张照片，喜欢尼康风格",ctx(scope(1)))
        val next=camera("索尼黑卡，EV -0.3，滤镜强度40%",ctx(scope(2),previous=first.continuation))
        assertEquals(RecipeBrand.RX100_INSPIRED,next.proposal.recipe.preferences.brand)
        assertEquals(-3,next.proposal.recipe.desiredEvTenths)
        assertEquals(40,next.proposal.recipe.strengthPercent)
    }
    @Test fun isolatedBrandNeedsContextAndCameraQuestionsRemainQuestions() {
        for (raw in listOf("索尼黑卡","尼康")) {
            assertEquals(MainIntentDecision.Clarify(RecipeClarification.CAPTURE_CONTEXT_MISSING),plan(raw).decision)
        }
        for (raw in listOf("索尼黑卡怎么样","索尼黑卡是什么","尼康值得买吗","相机参数对比","你好")) {
            assertSame(raw,MainIntentDecision.OrdinaryQuestion,plan(raw).decision)
        }
    }
    @Test fun evaluationQuestionsDoNotReusePriorCaptureContextOrModelAuthority() {
        val first=camera("想去南京街拍，想拍照",ctx(scope(1)))
        val hint=AgentModelToolCandidate(1,"camera.recipe",AgentCameraHint(true,
            AgentCameraPreferences(brand=RecipeBrand.RX100_INSPIRED)))
        for (raw in listOf("索尼黑卡怎么样？","尼康怎么样","RX100如何","尼康相机好不好？")) {
            val answer=plan(raw,ctx(scope(2),previous=first.continuation),hint)
            assertSame(raw,MainIntentDecision.OrdinaryQuestion,answer.decision)
            assertEquals(MainCandidateAssessment.REJECTED,answer.candidate)
        }
        val question=ev(1,"索尼黑卡怎么样？",1)
        assertEquals(MainIntentDecision.Clarify(RecipeClarification.CAPTURE_CONTEXT_MISSING),
            plan("尼康",ctx(scope(2),evidence=listOf(question))).decision)
        assertEquals(MainIntentDecision.Clarify(RecipeClarification.CAPTURE_CONTEXT_MISSING),
            plan("就这个",ctx(scope(2),evidence=listOf(question),
                quote=MainExplicitQuote(convo,notice,1))).decision)
    }
    @Test fun compoundExplicitCaptureWithEvaluationWordingStillUsesCameraWorker() {
        val card=camera("想去南京拍照，索尼黑卡风格怎么样")
        assertEquals(RecipeBrand.RX100_INSPIRED,card.proposal.recipe.preferences.brand)
        assertEquals(AgentRecipeLook.CLEAN_DAYLIGHT,card.proposal.recipe.look)
        assertFalse(card.proposal.handoffAvailable)
    }
    @Test fun noSelectedSourceOrUnknownSourceCanBecomeCameraProposal() {
        assertSame(MainIntentDecision.ExistingSelectedOrWorkbench,
            plan("想拍照，喜欢索尼黑卡",ctx(source=MainAgentSource.SELECTED)).decision)
        assertEquals(MainIntentDecision.Blocked(MainIntentBlock.SOURCE_UNKNOWN),
            plan("想拍照，喜欢索尼黑卡",ctx(source=MainAgentSource.UNKNOWN)).decision)
        assertSame(MainIntentDecision.ExistingSelectedOrWorkbench,plan("拍照",ctx(chat=false)).decision)
    }
    @Test fun explicitPrivacyAndProtectionDoNotEnterAnyNewToolEvenWithModelHint() {
        val hint=AgentModelToolCandidate(1,"camera.recipe",AgentCameraHint(true,AgentCameraPreferences()))
        for (raw in listOf("想去南京拍照，只存手机","不要上传照片","用即梦但别给外人发","别晒出去","脸别变")) {
            val answer=plan(raw,ctx(source=if(raw=="脸别变") MainAgentSource.SELECTED else MainAgentSource.KNOWN_NONE),hint)
            assertSame(raw,MainIntentDecision.PrivacyNotice,answer.decision)
            assertEquals(MainCandidateAssessment.REJECTED,answer.candidate)
        }
    }
    @Test fun legacyExactPresetsAndExistingAppThemeSettingsKeepPriority() {
        assertEquals(MainIntentDecision.ExistingPreset(CapturePreset.Night),plan("我想拍摄夜景").decision)
        assertEquals(MainIntentDecision.ExistingPreset(CapturePreset.Portrait),plan("帮我拍一张人像").decision)
        for (raw in listOf("浅色模式","打开地图","设置","关闭水印"))
            assertSame(raw,MainIntentDecision.ExistingAppAction,plan(raw).decision)
    }
    @Test fun oldPageOldAccountChangedSourceBoundaryOrSkippedTurnCannotCarryCameraPreference() {
        val first=camera("拍照，喜欢尼康风格",ctx(scope(1)))
        for (next in listOf(scope(3),scope(2,auth=Any()),scope(2,owner=Any()),scope(2,boundary=Any()),
            scope(2,conversation=Any()))) {
            assertEquals(MainIntentDecision.Clarify(RecipeClarification.CAPTURE_CONTEXT_MISSING),
                plan("索尼黑卡",ctx(next,previous=first.continuation)).decision)
        }
    }
    @Test fun forgedContinuityOrUnrelatedInterveningTurnNeverRestoresPreviousContext() {
        val previous=scope(1)
        val fake=MainCameraContinuity(Any(),previous,AgentCameraPreferences(brand=RecipeBrand.NIKON_INSPIRED))
        assertEquals(MainIntentDecision.Clarify(RecipeClarification.CAPTURE_CONTEXT_MISSING),
            plan("索尼黑卡",ctx(scope(2),previous=fake)).decision)
        val first=camera("拍照，喜欢尼康风格",ctx(previous))
        assertSame(MainIntentDecision.OrdinaryQuestion,plan("谢谢",ctx(scope(2),previous=first.continuation)).decision)
        assertEquals(MainIntentDecision.Clarify(RecipeClarification.CAPTURE_CONTEXT_MISSING),
            plan("索尼黑卡",ctx(scope(3),previous=first.continuation)).decision)
    }
    @Test fun actualLatestCompletedUserEvidenceMayGroundShortFollowup() {
        val actual=ev(10,"想去南京拍照，街拍",1)
        val result=camera("索尼黑卡",ctx(scope(2),evidence=listOf(actual)))
        assertEquals(RecipeSubject.STREET,result.proposal.recipe.preferences.subject)
        assertEquals(RecipeBrand.RX100_INSPIRED,result.proposal.recipe.preferences.brand)
    }
    @Test fun assistantTextOlderObservationAndDifferentSceneAreNotUserCaptureContext() {
        for (evidence in listOf(listOf(ev(1,"拍照，喜欢尼康风格",1,MainUserEvidenceRole.ASSISTANT_OR_MODEL)),
            listOf(ev(1,"拍照，喜欢尼康风格",null)),listOf(ev(1,"拍照，喜欢尼康风格",1,p=Any())),
            listOf(ev(1,"拍照，喜欢尼康风格",1,b=Any())),listOf(ev(1,"索尼黑卡怎么样",1)),
            listOf(ev(1,"拍照，只存手机",1)))) {
            assertEquals(MainIntentDecision.Clarify(RecipeClarification.CAPTURE_CONTEXT_MISSING),
                plan("索尼黑卡",ctx(scope(2),evidence=evidence)).decision)
        }
    }
    @Test fun explicitCurrentUserQuoteAcceptanceReusesGroundedRequestOnlyAsSuggestion() {
        val user=ev(7,"去南京拍照，喜欢尼康风格",1,p=Any())
        val quote=MainExplicitQuote(convo,notice,7)
        val answer=camera("就这个",ctx(scope(2),evidence=listOf(user),quote=quote))
        assertEquals(RecipeBrand.NIKON_INSPIRED,answer.proposal.recipe.preferences.brand)
        assertFalse(answer.proposal.handoffAvailable)
        val refinement=camera("索尼黑卡",ctx(scope(2),evidence=listOf(user),quote=quote))
        assertEquals(RecipeBrand.RX100_INSPIRED,refinement.proposal.recipe.preferences.brand)
    }
    @Test fun assistantQuoteCannotBecomeAUserCaptureInstruction() {
        val message=ev(7,"去南京拍照，喜欢尼康风格",1,MainUserEvidenceRole.ASSISTANT_OR_MODEL)
        assertEquals(MainIntentDecision.Clarify(RecipeClarification.CAPTURE_CONTEXT_MISSING),
            plan("就这个",ctx(scope(2),evidence=listOf(message),quote=MainExplicitQuote(convo,notice,7))).decision)
    }
    @Test fun foreignMissingOrInvalidQuoteCannotSelectAnAction() {
        val user=ev(7,"拍照，喜欢尼康风格",1)
        for (quote in listOf(MainExplicitQuote(Any(),notice,7),MainExplicitQuote(convo,Any(),7),
            MainExplicitQuote(convo,notice,8),MainExplicitQuote(convo,notice,0))) {
            assertEquals(MainIntentDecision.Blocked(MainIntentBlock.QUOTE_NOT_CURRENT),
                plan("就这个",ctx(scope(2),evidence=listOf(user),quote=quote)).decision)
        }
    }
    @Test fun invalidEvidenceListFailsClosedAndCannotPoisonAnotherRequest() {
        for (list in listOf(listOf(ev(1,"拍照",1,c=Any())),listOf(ev(1,"拍照",2)),
            listOf(ev(2,"拍照",1),ev(2,"尼康",1)),(1L..5L).map { ev(it,"拍照",1) },
            listOf(ev(1,"x".repeat(8001),1)))) {
            assertEquals(MainIntentDecision.Blocked(MainIntentBlock.EVIDENCE_INVALID),
                plan("拍照",ctx(scope(2),evidence=list)).decision)
        }
        assertTrue(plan("拍照",ctx(scope(2))).decision is MainIntentDecision.CameraSuggested)
    }
    @Test fun uninstalledCameraWorkerCannotEmitClickableSuggestionOrPretendItRan() {
        assertSame(MainIntentDecision.CameraWorkerUnavailable,
            plan("去南京拍照",ctx(inventory=AgentToolInventory())).decision)
        assertSame(MainIntentDecision.CameraWorkerUnavailable,
            plan("去南京拍照",ctx(inventory=AgentToolInventory(setOf(AgentToolId.CAMERA_OPEN)))).decision)
    }
    @Test fun installedHandoffMayOfferCardButDoesNotClaimExecution() {
        val actual=AgentToolInventory(setOf(AgentToolId.CAMERA_RECIPE,AgentToolId.CAMERA_OPEN))
        val c=ctx(inventory=actual)
        val card=camera("拍照，喜欢尼康风格",c).proposal
        assertTrue(card.canOfferHandoff(c))
        assertFalse(card.canOfferHandoff(ctx(scope(2),inventory=actual)))
    }
    @Test fun invalidOrOtherForegroundScopeCannotProposeTools() {
        for (c in listOf(ctx(scope(0)),ctx(scope(Long.MAX_VALUE)),ctx(foreground=false),ctx(surface=MainAgentSurface.OTHER))) {
            assertEquals(MainIntentDecision.Blocked(MainIntentBlock.NOT_CURRENT),plan("拍照",c).decision)
        }
        for(raw in listOf("  ","x".repeat(8001),"a"+0.toChar(),"a"+0xD800.toChar())) {
            assertEquals(MainIntentDecision.Blocked(MainIntentBlock.INVALID_INPUT),plan(raw).decision)
        }
    }
    @Test fun validatedModelHintDoesNotReplaceIndependentGroundedRecipe() {
        val c=ctx();val grounded=camera("想拍照，喜欢尼康风格",c).proposal.recipe
        val hint=AgentModelToolCandidate(1,"camera.recipe",AgentCameraHint(true,grounded.preferences))
        val answer=plan("想拍照，喜欢尼康风格",c,hint)
        assertEquals(MainCandidateAssessment.VALIDATED,answer.candidate)
        val proposed=(answer.decision as MainIntentDecision.CameraSuggested).proposal
        assertEquals(grounded.preferences,proposed.recipe.preferences)
        assertEquals(grounded.look,proposed.recipe.look)
        assertFalse(proposed.handoffAvailable)
    }
    @Test fun mismatchedOrMaliciousModelCannotChangeAnActualNikonCameraRequest() {
        val wrong=AgentCameraHint(true,AgentCameraPreferences(brand=RecipeBrand.RX100_INSPIRED))
        for(model in listOf(AgentModelToolCandidate(1,"camera.recipe",wrong),
            AgentModelToolCandidate(1,"image.cloud_refine",wrong),AgentModelToolCandidate(1,"camera.open",wrong),
            AgentModelToolCandidate(2,"camera.recipe",wrong),AgentModelToolCandidate(1,"https://example.invalid",wrong))) {
            val answer=plan("想拍照，喜欢尼康风格",ctx(),model)
            assertEquals(MainCandidateAssessment.REJECTED,answer.candidate)
            assertEquals(RecipeBrand.NIKON_INSPIRED,(answer.decision as MainIntentDecision.CameraSuggested).proposal.recipe.preferences.brand)
        }
    }
    @Test fun modelCannotInventCameraIntentFromQuestionOrPreviouslyMissingContext() {
        val hint=AgentModelToolCandidate(1,"camera.recipe",AgentCameraHint(true,AgentCameraPreferences(brand=RecipeBrand.RX100_INSPIRED)))
        val plain=plan("你好",ctx(),hint)
        assertSame(MainIntentDecision.OrdinaryQuestion,plain.decision)
        assertEquals(MainCandidateAssessment.REJECTED,plain.candidate)
        val bare=plan("索尼黑卡",ctx(),hint)
        assertEquals(MainIntentDecision.Clarify(RecipeClarification.CAPTURE_CONTEXT_MISSING),bare.decision)
        assertEquals(MainCandidateAssessment.REJECTED,bare.candidate)
    }
    @Test fun unsupportedCameraControlNegationAndPhotoEditingAreNeverSilentlyApplied() {
        for(raw in listOf("拍照，ISO100","拍照，EV -9","拍照，2x", "拍照，尼康和索尼黑卡")) {
            assertTrue(raw,plan(raw).decision is MainIntentDecision.Clarify)
        }
        for(raw in listOf("不要拍照，喜欢尼康","修图","P图","编辑旧照片")) {
            assertFalse(raw,plan(raw).decision is MainIntentDecision.CameraSuggested)
        }
    }
}
