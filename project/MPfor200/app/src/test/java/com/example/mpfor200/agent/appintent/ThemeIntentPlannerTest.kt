package com.example.mpfor200.agent.appintent

import org.junit.Assert.*
import org.junit.Test

class ThemeIntentPlannerTest {
    private val scope=ThemePageScope("session_synthetic",7)
    private val planner=ThemeIntentPlanner()
    private fun evidence(mode:ThemeMode?=ThemeMode.DARK,pref:ThemeMode?=mode,
        revision:Long?=3,direct:Boolean=true,handoff:Boolean=true,modes:Set<ThemeMode> = ThemeMode.entries.toSet(),
        observedScope:ThemePageScope=scope)=ThemeCapabilityEvidence(observedScope,"cap_synthetic",modes,
            mode,pref,revision,direct,handoff)
    private fun context(cap:ThemeCapabilityEvidence?=evidence(),domain:ThemeDomain=ThemeDomain.APP_ACTION,
        selected:Boolean=false,local:Boolean=false,foreground:Boolean=true,page:ThemePageScope=scope)=
        ThemeIntentContext(page,domain,selected,local,foreground,cap)
    private fun decide(raw:String,ctx:ThemeIntentContext=context(),model:ModelThemeCandidate?=null)=
        planner.plan(raw,ctx,model).decision
    private fun direct(raw:String,ctx:ThemeIntentContext=context(),model:ModelThemeCandidate?=null)=
        (decide(raw,ctx,model) as ThemeDecision.DirectApply).action
    private fun assertTarget(raw:String,expected:ThemeMode,ctx:ThemeIntentContext) {
        val a=direct(raw,ctx)
        assertEquals(raw,expected,a.target);assertTrue(a.currentFor(ctx))
    }
    private fun assertNotDirect(raw:String,ctx:ThemeIntentContext=context(),model:ModelThemeCandidate?=null) {
        assertFalse(raw,decide(raw,ctx,model) is ThemeDecision.DirectApply)
    }
    private fun model(target:String="light",version:Int=1,tool:String=THEME_TOOL_ID)=ModelThemeCandidate(version,tool,target)
    private fun obs(a:SetThemeAction,attempted:Boolean=true,runtime:ThemeMode?=a.target,
        pref:ThemeMode?=runtime,before:ThemeMode?=a.previous,prior:Long?=3,after:Long?=4,
        page:ThemePageScope=a.scope,actionId:String=a.actionId,evidenceId:String="cap_synthetic")=
        ThemeApplyObservation(page,actionId,evidenceId,attempted,before,runtime,pref,prior,after)

    @Test fun exactTypedModesAndToolAreStableNoUnknownStringFallback() {
        assertEquals("settings.set_theme",THEME_TOOL_ID)
        assertEquals(1,THEME_TOOL_VERSION)
        assertEquals(listOf("light","dark","system"),ThemeMode.entries.map{it.id})
        assertEquals(ThemeMode.SYSTEM,ThemeMode.exact("system"))
        assertNull(ThemeMode.exact("DARK"))
        assertNull(ThemeMode.exact("system_settings"))
    }

    @Test fun bareLightModeIsAnEllipticLocalActionInTrustedOrdinaryAppContext() {
        val ctx=context()
        val a=direct("浅色模式",ctx)
        assertEquals(ThemeMode.LIGHT,a.target)
        assertEquals(ThemeMode.DARK,a.previous)
        assertEquals(ThemeSpeech.ELLIPTIC_ACTION,a.speech)
        assertEquals(ThemeEffect.LOCAL_REVERSIBLE_SETTING,a.effect)
        assertEquals(scope,a.scope)
        assertTrue(a.currentFor(ctx))
    }

    @Test fun bareDarkModeAndPreciseAliasesAreInferredWithoutVerb() {
        val ctx=context(evidence(ThemeMode.LIGHT))
        for (raw in listOf("深色模式","暗色模式","深色主题","暗黑模式","dark mode","深色模式吧")) {
            assertTarget(raw,ThemeMode.DARK,ctx)
        }
    }

    @Test fun followSystemMeansAppPreferenceNotChangingOperatingSystem() {
        for(raw in listOf("跟随系统","主题跟随系统","自动主题","切换到跟随系统","follow system")) {
            assertTarget(raw,ThemeMode.SYSTEM,context())
        }
    }

    @Test fun lightThemeAliasesAndPoliteShortRequestsUseActualAppModes() {
        val ctx=context()
        for(raw in listOf("浅色主题","浅色外观","明亮模式","light mode","浅色模式吧","帮我切到浅色","请切换到浅色模式",
                "能不能切到浅色模式","可以帮我切换到浅色模式吗","我希望浅色模式","打开浅色模式","使用浅色模式")) {
            assertTarget(raw,ThemeMode.LIGHT,ctx)
        }
    }

    @Test fun incompleteColorNeedsTrustedThemeTopicNotArbitraryPhotoConversation() {
        val general=context()
        for(raw in listOf("浅色","深色","暗色","系统主题")) {
            assertEquals(ThemeDecision.Clarify(ThemeIssue.AMBIGUOUS_COLOR),decide(raw,general))
        }
        val topic=context(domain=ThemeDomain.THEME_CONTEXT)
        assertTarget("浅色",ThemeMode.LIGHT,topic)
        assertTarget("还是浅色吧",ThemeMode.LIGHT,topic)
        assertTarget("系统主题",ThemeMode.SYSTEM,topic)
    }

    @Test fun directionalEllipsisOnlyResolvesInTrustedThemeContext() {
        val topic=context(domain=ThemeDomain.THEME_CONTEXT)
        for(raw in listOf("亮一点","浅一些","亮点的","界面亮一点")) {
            assertTarget(raw,ThemeMode.LIGHT,topic)
        }
        val darkTopic=context(evidence(ThemeMode.LIGHT),ThemeDomain.THEME_CONTEXT)
        assertTarget("暗一点",ThemeMode.DARK,darkTopic)
        assertTarget("黑一点",ThemeMode.DARK,darkTopic)
        assertNotDirect("界面亮一点",context())
        assertNotDirect("亮一点",context())
    }

    @Test fun explicitUniqueDestinationCanMentionPreviousModeWithoutConfusingIt() {
        val ctx=context()
        for(raw in listOf("从深色模式切换到浅色模式","从深色改成浅色","深色主题切到浅色主题")) {
            assertTarget(raw,ThemeMode.LIGHT,ctx)
        }
    }

    @Test fun contradictoryOrPluralTargetsAskWhichRatherThanChooseByEnumOrder() {
        for (raw in listOf("浅色模式和深色模式","打开深色还是浅色模式","深色模式和浅色模式都打开","浅色模式、跟随系统")) {
            assertEquals(raw,ThemeDecision.Clarify(ThemeIssue.MULTIPLE_TARGETS),decide(raw))
        }
    }

    @Test fun multipleDifferentAppActionsNeverBecomeOneThemeMutation() {
        for(raw in listOf("切到浅色模式，再打开地图","同时打开浅色模式和水印","切换浅色模式并开启自动发布")) {
            assertEquals(ThemeDecision.Clarify(ThemeIssue.MULTIPLE_ACTIONS),decide(raw))
        }
    }

    @Test fun tutorialsRemainExplanationInsteadOfImplicitSet() {
        for(raw in listOf("深色模式怎么打开？","这个软件里的深色模式怎么调节？","怎样切换到浅色模式",
                "如何使用浅色主题","怎么设置跟随系统","浅色模式怎么用","深色主题设置教程")) {
            val d=decide(raw) as ThemeDecision.Explain
            assertEquals(raw,ThemeExplanation.HOW,d.kind)
            assertNotNull(d.manualRoute)
            assertFalse(d.manualRoute?.returnAutomatically==true)
        }
    }

    @Test fun whatAndComparisonAreInformationEvenWithValidModelThemeSuggestion() {
        for(raw in listOf("浅色模式是什么","什么是暗色模式","浅色模式什么意思","我想知道浅色模式是啥","我想看看浅色模式","为什么要用深色模式",
                "深色模式和浅色模式哪个省电？","浅色和深色有什么区别","了解跟随系统")) {
            val r=planner.plan(raw,context(),model())
            assertTrue(raw,r.decision is ThemeDecision.Explain)
            assertEquals(ThemeCandidateAssessment.REJECTED,r.candidate)
        }
        assertEquals(ThemeExplanation.COMPARE,(decide("深色模式和浅色模式哪个省电？") as ThemeDecision.Explain).kind)
    }

    @Test fun questionWithoutVerbIsConservativeButPoliteCommandWithQuestionMarkIsAction() {
        assertTrue(decide("浅色模式？") is ThemeDecision.Explain)
        assertTrue(decide("浅色模式？",context(domain=ThemeDomain.THEME_CONTEXT)) is ThemeDecision.Explain)
        assertTarget("可以帮我切到浅色模式？",ThemeMode.LIGHT,context())
    }

    @Test fun askingWhereOnlyProvidesManualSettingsRoute() {
        val d=decide("深色模式在哪里？") as ThemeDecision.Explain
        assertEquals(ThemeExplanation.WHERE,d.kind)
        assertEquals(ThemeHandoffDestination.THEME_SETTINGS,d.manualRoute?.destination)
        assertEquals(ThemeMode.DARK,d.manualRoute?.suggestedMode)
        assertFalse(requireNotNull(d.manualRoute).returnAutomatically)
    }

    @Test fun currentModeQuestionUsesVerifiedStateAndNeverDeclaresSystemLightness() {
        val ctx=context(evidence(ThemeMode.SYSTEM),ThemeDomain.THEME_CONTEXT)
        val d=decide("现在是什么模式",ctx) as ThemeDecision.Explain
        assertEquals(ThemeExplanation.CURRENT,d.kind)
        assertEquals(ThemeMode.SYSTEM,d.currentMode)
        val mismatch=decide("现在是什么模式",context(evidence(ThemeMode.SYSTEM,ThemeMode.DARK),
            ThemeDomain.THEME_CONTEXT)) as ThemeDecision.Explain
        assertNull(mismatch.currentMode)
    }

    @Test fun explicitlyOpeningThemeSettingsIsManualHandoffNotASet() {
        for(raw in listOf("打开主题设置","查看主题设置","打开外观","主题设置")) {
            val d=decide(raw) as ThemeDecision.ManualHandoff
            assertEquals(ThemeHandoffDestination.THEME_SETTINGS,d.route.destination)
            assertEquals(ThemeEffect.MANUAL_HANDOFF,d.route.effect)
            assertNull(d.route.suggestedMode)
            assertFalse(d.route.returnAutomatically)
        }
    }

    @Test fun preferenceStatementDoesNotChangeCurrentSetting() {
        for(raw in listOf("我喜欢浅色模式","我更喜欢浅色主题","浅色模式更好看","我偏爱深色模式","深色模式舒服","我喜欢切换到深色模式的动画")) {
            assertTrue(raw,decide(raw) is ThemeDecision.Preference)
        }
        assertTarget("我喜欢浅色模式，切换到浅色模式",ThemeMode.LIGHT,context())
    }

    @Test fun negativeImpliedOppositeIsNeverASettingAction() {
        for(raw in listOf("不要深色模式","我不想浅色模式","不用跟随系统","别切换到浅色模式","禁止深色模式",
                "不能改浅色主题","我不需要深色模式","don't use light mode")) {
            assertEquals(raw,ThemeDecision.Negated,decide(raw))
        }
    }

    @Test fun turnOffWithoutReplacementAsksLightOrSystemInsteadOfGuessing() {
        for(raw in listOf("关闭深色模式","关掉浅色模式","退出跟随系统")) {
            assertEquals(ThemeDecision.Clarify(ThemeIssue.OFF_NEEDS_TARGET),decide(raw))
        }
    }

    @Test fun photocolorAndNightSceneDoNotBecomeAppThemeSetting() {
        for(raw in listOf("把这张照片调成深色","浅色调","深色滤镜","我要拍夜景","相机拍夜景","照片亮一点","夜景模式",
                "深色人像照片","把这张图调亮")) {
            assertNotDirect(raw)
        }
        assertEquals(ThemeDecision.NotApplicable,decide("深色调"))
    }

    @Test fun selectedSourceOrCurrentPhotoTaskNeverAutomaticallyChangeAppTheme() {
        for(raw in listOf("浅色模式","深色模式","跟随系统","帮我切换APP浅色模式")) {
            assertEquals(ThemeDecision.Clarify(ThemeIssue.SELECTED_OR_PHOTO_CONTEXT),decide(raw,context(selected=true)))
            assertEquals(ThemeDecision.Clarify(ThemeIssue.LOCAL_TASK_ACTIVE),decide(raw,context(local=true)))
            assertEquals(ThemeDecision.Clarify(ThemeIssue.SELECTED_OR_PHOTO_CONTEXT),decide(raw,context(domain=ThemeDomain.PHOTO_EDIT)))
        }
    }

    @Test fun systemLevelThemeSettingsAreUnsupportedNotMappedToAppSystemMode() {
        for(raw in listOf("把手机主题改成深色模式","打开系统设置并切换深色模式","使用系统深色模式","切换Android theme",
                "切换系统级的浅色模式")) {
            assertEquals(raw,ThemeDecision.Unsupported(ThemeIssue.SYSTEM_SETTING_UNSUPPORTED),decide(raw))
        }
    }

    @Test fun unrelatedToolsStayOutsideThisRegistryAndBareAgreementIsNotAuthorization() {
        for(raw in listOf("打开地图","关闭水印","开启自动发布","删除照片","去南京拍照","好","可以","继续","谢谢")) {
            assertEquals(raw,ThemeDecision.NotApplicable,decide(raw))
        }
    }

    @Test fun absentInstalledCapabilityCannotProduceExecutableAction() {
        val d=decide("浅色模式",context(cap=null))
        assertEquals(ThemeDecision.Unsupported(ThemeIssue.CAPABILITY_UNAVAILABLE),d)
        val unsupported=decide("浅色模式",context(evidence(modes=setOf(ThemeMode.DARK))))
        assertEquals(ThemeDecision.Unsupported(ThemeIssue.CAPABILITY_UNAVAILABLE),unsupported)
    }

    @Test fun withoutDirectAdapterCanOfferInstalledManualHandoffButCannotClaimChange() {
        val ctx=context(evidence(direct=false,handoff=true))
        val d=decide("浅色模式",ctx) as ThemeDecision.ManualHandoff
        assertEquals(ThemeMode.LIGHT,d.route.suggestedMode)
        assertEquals(scope,d.route.scope)
        assertFalse(d.route.returnAutomatically)
        assertEquals(ThemeDecision.Unsupported(ThemeIssue.CAPABILITY_UNAVAILABLE),
            decide("浅色模式",context(evidence(direct=false,handoff=false))))
    }

    @Test fun alreadySelectedModeIsNoChangeEvenWithoutSetterAndSystemIsNotLight() {
        assertEquals(ThemeDecision.AlreadySet(ThemeMode.LIGHT),
            decide("浅色模式",context(evidence(ThemeMode.LIGHT,direct=false))))
        assertEquals(ThemeDecision.AlreadySet(ThemeMode.SYSTEM),
            decide("跟随系统",context(evidence(ThemeMode.SYSTEM))))
        assertTarget("浅色模式",ThemeMode.LIGHT,context(evidence(ThemeMode.SYSTEM)))
    }

    @Test fun runtimePreferenceMismatchOrUnknownCannotClaimAlreadySetOrDirect() {
        for(cap in listOf(evidence(ThemeMode.LIGHT,ThemeMode.DARK),evidence(null,null),
                evidence(ThemeMode.LIGHT,null),evidence(ThemeMode.DARK,revision=Long.MAX_VALUE))) {
            assertEquals(ThemeDecision.Clarify(ThemeIssue.STATE_UNVERIFIED),decide("浅色模式",context(cap)))
        }
    }

    @Test fun staleCapabilityInvalidContextAndBackgroundBlockAction() {
        assertEquals(ThemeDecision.Unsupported(ThemeIssue.CAPABILITY_UNAVAILABLE),
            decide("浅色模式",context(evidence(observedScope=scope.copy(generation=6)))))
        assertEquals(ThemeDecision.Clarify(ThemeIssue.INVALID_CONTEXT),decide("浅色模式",
            context(page=scope.copy(generation=0))))
        assertEquals(ThemeDecision.Clarify(ThemeIssue.NOT_FOREGROUND),decide("浅色模式",context(foreground=false)))
        assertNotDirect("浅色模式",context(domain=ThemeDomain.GENERAL))
    }

    @Test fun malformedOrOversizeTextIsNotSilentlyRewrittenIntoAction() {
        for(raw in listOf(""," ","浅色模式\u0000","浅色模式\uD800","\uDC00浅色模式","a".repeat(2001))) {
            assertEquals(ThemeDecision.Clarify(ThemeIssue.INVALID_INPUT),decide(raw))
        }
    }

    @Test fun compoundStatementsAndAmbiguousDirectionsDoNotInferUnrequestedChange() {
        for(raw in listOf("应用深色主题很漂亮","浅色模式是应用默认的外观","浅色模式跟照片比哪个好看","界面亮一点",
                "换一种","亮一点也暗一点","不是深色模式，是浅色模式")) {
            val ctx=if(raw in setOf("换一种","亮一点也暗一点")) context(domain=ThemeDomain.THEME_CONTEXT) else context()
            assertNotDirect(raw,ctx,model())
        }
    }

    @Test fun fakeModelCorroboratesOnlyGroundedTargetAndLocalActionRemainsOwnedByUser() {
        val ctx=context()
        val exact=planner.plan("浅色模式",ctx,model("light"))
        assertEquals(ThemeCandidateAssessment.VALIDATED,exact.candidate)
        assertEquals(ThemeMode.LIGHT,(exact.decision as ThemeDecision.DirectApply).action.target)
        for(candidate in listOf(model("dark"),model("system"),model("LIGHT"),model("light",2),model("light",1,"theme.reset_all"))) {
            val r=planner.plan("浅色模式",ctx,candidate)
            assertEquals(ThemeCandidateAssessment.REJECTED,r.candidate)
            assertEquals(ThemeMode.LIGHT,(r.decision as ThemeDecision.DirectApply).action.target)
        }
    }

    @Test fun fakeModelCannotOverrideQuestionPreferenceNegationUnsupportedOrOtherTool() {
        for(raw in listOf("浅色模式是什么","我喜欢浅色模式","不要浅色模式","打开地图","切换手机主题","换一种","我说浅色哪个好")) {
            val ctx=context(domain=if(raw=="换一种") ThemeDomain.THEME_CONTEXT else ThemeDomain.APP_ACTION)
            val r=planner.plan(raw,ctx,model())
            assertEquals(raw,ThemeCandidateAssessment.REJECTED,r.candidate)
            assertFalse(r.decision is ThemeDecision.DirectApply)
        }
        assertNotDirect("浅色模式",context(selected=true),model())
        assertNotDirect("浅色模式",context(local=true),model())
        assertNotDirect("浅色模式",context(cap=null),model())
    }

    @Test fun actionCannotBeReusedWithDifferentContextOrCapabilityIdentity() {
        val ctx=context()
        val a=direct("浅色模式",ctx)
        assertTrue(a.currentFor(ctx))
        assertFalse(a.currentFor(context(ctx.capability)))
        assertFalse(a.currentFor(context()))
        val forged=SetThemeAction("forged_action",scope,ThemeMode.LIGHT,ThemeMode.DARK,
            ThemeSpeech.EXPLICIT_ACTION,ctx,requireNotNull(ctx.capability))
        assertFalse(forged.currentFor(ctx))
    }

    @Test fun capabilityModesAreImmutableDefensiveEvidenceNotModelChoice() {
        val modes=mutableSetOf(ThemeMode.LIGHT,ThemeMode.DARK)
        val ctx=context(evidence(modes=modes))
        modes.clear()
        assertTarget("浅色模式",ThemeMode.LIGHT,ctx)
        assertEquals(ThemeDecision.Unsupported(ThemeIssue.CAPABILITY_UNAVAILABLE),decide("跟随系统",ctx))
    }

    @Test fun actualReadbackMustMatchRuntimeAndPreferenceAfterOneKnownGeneration() {
        val ctx=context()
        val a=direct("浅色模式",ctx)
        val r=ThemeReceiptContract.verify(a,ctx,scope,obs(a)) as ThemeApplyVerification.Verified
        assertEquals(a.actionId,r.receipt.actionId)
        assertEquals(ThemeMode.DARK,r.receipt.previous)
        assertEquals(ThemeMode.LIGHT,r.receipt.actual)
        assertEquals(4L,r.receipt.settingGeneration)
    }

    @Test fun wrongScopeActionOrEvidenceIsIgnoredNotAppliedToNewSession() {
        val ctx=context()
        val a=direct("浅色模式",ctx)
        val bad=listOf(obs(a,page=scope.copy(generation=8)),obs(a,actionId="other_action"),obs(a,evidenceId="other_cap"))
        for(o in bad) assertEquals(ThemeApplyVerification.Ignore,ThemeReceiptContract.verify(a,ctx,scope,o))
        assertEquals(ThemeApplyVerification.Ignore,ThemeReceiptContract.verify(a,ctx,scope.copy(generation=8),obs(a)))
        assertEquals(ThemeApplyVerification.Ignore,ThemeReceiptContract.verify(a,context(ctx.capability),scope,obs(a)))
    }

    @Test fun mismatchOrUnknownActualSettingDoesNotBecomeSuccessfulReceipt() {
        val ctx=context()
        val a=direct("浅色模式",ctx)
        for(o in listOf(obs(a,runtime=ThemeMode.DARK),obs(a,pref=ThemeMode.SYSTEM),obs(a,runtime=null),
                obs(a,before=ThemeMode.SYSTEM),obs(a,prior=null),obs(a,after=3),obs(a,after=5),obs(a,after=null))) {
            assertEquals(ThemeApplyVerification.Unknown,ThemeReceiptContract.verify(a,ctx,scope,o))
        }
    }

    @Test fun knownNotAttemptedRequiresUnchangedObservedStateAndRevision() {
        val ctx=context()
        val a=direct("浅色模式",ctx)
        assertEquals(ThemeApplyVerification.NotApplied,ThemeReceiptContract.verify(a,ctx,scope,
            obs(a,attempted=false,runtime=ThemeMode.DARK,pref=ThemeMode.DARK,after=3)))
        assertEquals(ThemeApplyVerification.Unknown,ThemeReceiptContract.verify(a,ctx,scope,obs(a,attempted=false)))
    }

    @Test fun noTrustedSettingGenerationMayVerifyObservedModeButCannotOfferReversal() {
        val ctx=context(evidence(revision=null))
        val a=direct("浅色模式",ctx)
        val r=ThemeReceiptContract.verify(a,ctx,scope,obs(a,prior=null,after=null)) as ThemeApplyVerification.Verified
        assertNull(r.receipt.settingGeneration)
        assertNull(ThemeReceiptContract.reversalTarget(r.receipt,context(evidence(ThemeMode.LIGHT,revision=null))))
        assertEquals(ThemeApplyVerification.Unknown,ThemeReceiptContract.verify(a,ctx,scope,obs(a)))
    }

    @Test fun reversalIsJustTargetProposalForExactCurrentScopeAndGeneration() {
        val ctx=context()
        val a=direct("浅色模式",ctx)
        val r=(ThemeReceiptContract.verify(a,ctx,scope,obs(a)) as ThemeApplyVerification.Verified).receipt
        val current=context(evidence(ThemeMode.LIGHT,revision=4))
        assertEquals(ThemeMode.DARK,ThemeReceiptContract.reversalTarget(r,current))
        val forged=ThemeAppliedReceipt(r.actionId,scope,ThemeMode.DARK,ThemeMode.LIGHT,4)
        assertNull(ThemeReceiptContract.reversalTarget(forged,current))
        // Same-setting manual write/ABA or a different page invalidates the old reversal.
        for(next in listOf(context(evidence(ThemeMode.LIGHT,revision=5)),
                context(evidence(ThemeMode.DARK,revision=4)),context(evidence(ThemeMode.LIGHT,ThemeMode.SYSTEM,4)),
                context(evidence(ThemeMode.LIGHT,revision=4),selected=true),
                context(evidence(ThemeMode.LIGHT,revision=4),local=true),
                context(evidence(ThemeMode.LIGHT,revision=4,observedScope=scope.copy(generation=8)),page=scope.copy(generation=8)),
                context(evidence(ThemeMode.LIGHT,revision=4,direct=false)))) {
            assertNull(ThemeReceiptContract.reversalTarget(r,next))
        }
    }

    @Test fun completedOrConditionalStatementsAreNotReinterpretedAsCommands() {
        val ctx=context()
        for(raw in listOf("浅色模式已经打开","我打开了浅色模式","当用户切换到浅色模式",
                "之前切换到了浅色模式","切换到浅色模式了","如果打开浅色模式","浅色模式打开成功",
                "我希望了解浅色模式","浅色模式可以打开","你说切换到浅色模式","应用浅色主题已经完成")) {
            assertNotDirect(raw,ctx,model())
        }
        for(raw in listOf("帮我把主题调成浅色模式","将界面设为浅色模式","浅色模式打开",
                "把浅色模式打开","请切换到浅色模式","我想用浅色模式","从深色改成浅色")) {
            assertTarget(raw,ThemeMode.LIGHT,ctx)
        }
        assertEquals(ThemeDecision.Clarify(ThemeIssue.MULTIPLE_TARGETS),
            decide("打开深色模式。打开浅色模式",ctx))
    }

    @Test fun crossClauseConditionalCommandsDoNotBecomeImmediateActions() {
        val ctx=context()
        for(raw in listOf("如果晚上，打开浅色模式","当用户点击按钮，切换到浅色模式",
                "只有我确认后，切换浅色模式","等到明天，打开浅色模式")) {
            assertEquals(raw,ThemeDecision.Clarify(ThemeIssue.CONDITIONAL_REQUEST),decide(raw,ctx,model()))
        }
        for(raw in listOf("我喜欢深色，帮我切换到浅色","之前是深色，现在切换到浅色",
                "当前是深色模式，切换到浅色模式")) {
            assertTarget(raw,ThemeMode.LIGHT,ctx)
        }
    }

    @Test fun questionOnlyPreambleAndExplicitConditionalPhrasesNeverAuthorizeAnImmediateChange() {
        val ctx=context()
        val question=planner.plan("请问浅色模式？",ctx,model())
        assertTrue(question.decision is ThemeDecision.Explain)
        assertEquals(ThemeCandidateAssessment.REJECTED,question.candidate)
        assertNotDirect("请问浅色模式",ctx,model())
        for (raw in listOf("切到浅色模式，前提是我同意","要是我同意，切到浅色模式")) {
            assertEquals(raw,ThemeDecision.Clarify(ThemeIssue.CONDITIONAL_REQUEST),decide(raw,ctx,model()))
        }
        for (raw in listOf("可以帮我切到浅色模式吗？","请问，能帮我切换到浅色模式吗？",
                "请问能帮我切换到浅色模式吗？","浅色模式")) {
            assertTarget(raw,ThemeMode.LIGHT,ctx)
        }
    }
}
