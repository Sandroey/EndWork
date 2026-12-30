package com.example.mpfor200.screens.ai

import com.example.mpfor200.agent.appintent.*
import com.example.mpfor200.agent.orchestration.*
import com.example.mpfor200.agent.photography.*
import com.example.mpfor200.agent.session.*
import com.example.mpfor200.camera.recipe.RecipeMetering
import com.example.mpfor200.ui.effects.*
import org.junit.Assert.*
import org.junit.Test

class AgentWorkPlanTest {
    private fun context(source: MainAgentSource = MainAgentSource.KNOWN_NONE) = MainIntentContext(
        MainAgentScope(Any(),Any(),Any(),Any(),Any(),1L,Any()),true,MainAgentSurface.ASSISTANT,source,
        true,AgentToolInventory(setOf(AgentToolId.CAMERA_RECIPE,AgentToolId.CAMERA_OPEN)))

    private fun camera(text: String): AgentCameraRecipe {
        val current = context()
        val result = MainAgentIntent.plan(text,current).decision as MainIntentDecision.CameraSuggested
        assertTrue(result.proposal.canOfferHandoff(current))
        assertFalse(result.proposal.canOfferHandoff(context()))
        return result.proposal.recipe
    }

    @Test fun liveSessionOnlyExposesTheCommandToTheRimAfterConfirmation() {
        var now = 1000L
        val session = MainAgentSession { now }
        val notice = AgentSessionNotice(Any(),1L)
        assertTrue(session.observeNotice(notice))
        val activity = requireNotNull(session.registerActivity(AgentSessionActivityRole.ASSISTANT))
        assertTrue(session.activityStarted(activity))
        assertTrue(session.activityResumed(activity))
        val token = requireNotNull(session.conversationToken(activity,notice))
        val examples = listOf(
            "打开深色模式" to AgentVisualStep.THEME_CHANGE,
            "水印" to AgentVisualStep.OPEN_SETTING_OR_MAP,
            "我喜欢胶片风格" to AgentVisualStep.CAMERA_OPEN,
            "打开夜景模式" to AgentVisualStep.OPEN_PRESET)
        for ((text,stage) in examples) {
            val tool = requireNotNull(session.observeNoImageToolAccepted(activity,notice,token,stage.kind,text))
            assertTrue(session.recordToolEvent(activity,notice,token,tool,AgentTimelineEvent.PREPARED))
            fun current() = session.activeLocalToolEntry(activity,notice,token,tool)
            val button = WorkConfirmation(token,tool.entryId,stage.kind)
            val snapshot = session.conversationSnapshot(activity,notice,token)
            assertFalse(button.claim(false,snapshot))
            assertNull(current())
            assertTrue(button.claim(true,snapshot))
            assertTrue(session.beginLocalActionPreparation(activity,notice,token,tool))
            assertFalse(session.beginLocalActionPreparation(activity,notice,token,tool))
            val live = MainAgentPresentation.visibleEntry(requireNotNull(current()))
            val run = AgentActionVisualRun.preparation(activity,token,stage.kind,tool)
            val rim = requireNotNull(AgentActionVisualBoundary.current(run,activity,token,true,live))
            val gate = AgentStagedVisualGate(activity) { now }
            val anchor = Any()
            val root = Any()
            val target = AgentVisualTarget.COMMAND_CARD
            val ticket = requireNotNull(gate.begin(activity,tool,target,stage))
            assertTrue(gate.attachRoot(root))
            assertTrue(gate.positionRoot(root,AgentVisualRect(0f,0f,360f,800f)))
            assertTrue(gate.attachAnchor(target,tool,anchor))
            assertTrue(gate.positionAnchor(target,tool,anchor,AgentVisualRect(130f,585f,320f,630f)))
            val frame = requireNotNull(gate.frame(root,rim))
            assertNotNull(frame.focus)
            assertFalse(gate.ready(ticket,320L))
            assertTrue(gate.schedule(frame))
            assertTrue(gate.acknowledge(frame,true))
            now += 320L
            assertTrue(gate.ready(ticket,320L))
            assertTrue(gate.invoked(ticket))
            assertTrue(gate.complete(ticket,AgentVisualStepOutcome.HANDOFF_REQUESTED))
            assertTrue(session.recordToolEvent(activity,notice,token,tool,AgentTimelineEvent.CANCELLED_BEFORE_ATTEMPT))
            assertNull(current())
            assertFalse(button.claim(true,snapshot))
        }
    }

    @Test fun workConfirmationConsumesOnlyTheLatestProposalOnce() {
        val owner = AgentConversationToken()
        val kind = AgentTimelineKind.THEME
        val accepted = AgentTimelineEvent.ACCEPTED
        val prepared = AgentTimelineEvent.PREPARED
        fun row(id: Long, vararg events: AgentTimelineEvent) =
            AgentTimelineEntry(id,kind,emptyList(),events.toList())
        val entry = row(41L,accepted,prepared)
        val current = AgentConversationSnapshot(owner,listOf(entry))
        val claim = WorkConfirmation(owner,41L,kind)
        assertFalse(claim.claim(false,current))
        assertFalse(claim.claim(true,null))
        assertFalse(claim.claim(true,AgentConversationSnapshot(AgentConversationToken(),listOf(entry))))
        assertFalse(claim.claim(true,AgentConversationSnapshot(owner,listOf(entry,row(42L,accepted)))))
        assertFalse(claim.claim(true,AgentConversationSnapshot(owner,listOf(row(41L,accepted)))))
        assertFalse(claim.claim(true,AgentConversationSnapshot(owner,listOf(
            row(41L,accepted,prepared,AgentTimelineEvent.CANCELLED_BEFORE_ATTEMPT)))))
        assertTrue(claim.claim(true,current))
        assertFalse(claim.claim(true,current))
    }

    @Test fun appNavigationAndCameraWorkCannotConsumeEachOthersConfirmation() {
        val owner = AgentConversationToken()
        val entry = AgentTimelineEntry(7L,AgentTimelineKind.APP_NAVIGATION,emptyList(),
            listOf(AgentTimelineEvent.ACCEPTED,AgentTimelineEvent.PREPARED))
        val snapshot = AgentConversationSnapshot(owner,listOf(entry))
        assertFalse(WorkConfirmation(owner,7L,AgentTimelineKind.CAMERA_RECIPE).claim(true,snapshot))
        assertFalse(WorkConfirmation(owner,6L,AgentTimelineKind.APP_NAVIGATION).claim(true,snapshot))
        assertTrue(WorkConfirmation(owner,7L,AgentTimelineKind.APP_NAVIGATION).claim(true,snapshot))
    }

    @Test fun simplePreferenceBecomesALocalFilmSuggestionWithoutAutoshutter() {
        val recipe = camera("我喜欢胶片风格")
        assertEquals(AgentRecipeLook.RETRO_FILM,recipe.look)
        assertEquals(60,recipe.strengthPercent)
        assertEquals(-3,recipe.desiredEvTenths)
        assertTrue(recipe.autoExposure && recipe.autoWhiteBalance && recipe.hdrOff && recipe.nativeSingleCapture)
        assertTrue(recipe.autoShutterOff && recipe.cloudOff)
        val plan = AgentWorkPlan.camera(recipe)
        assertTrue(plan.answer.contains(recipe.localLookLabel))
        assertTrue(plan.answer.contains("-0.3"))
        assertTrue(plan.detail.contains("ISO") && plan.detail.contains("夜景") && plan.detail.contains("HDR"))
    }

    @Test fun sceneAndExplicitExposureTakePriorityOverTheFilmDefault() {
        val night = camera("晚上想拍胶片风格")
        assertEquals(40,night.strengthPercent)
        assertEquals(0,night.desiredEvTenths)
        assertEquals(45,camera("拍人像，胶片风格").strengthPercent)
        assertEquals(7,camera("想拍胶片风格，曝光补偿 +0.7").desiredEvTenths)
    }

    @Test fun aQuestionANegationAndAnEditDoNotBecomeCameraWork() {
        val first = context()
        for (text in listOf("胶片风格是什么？","我不喜欢胶片风格","为什么我喜欢胶片风格",
            "我喜欢胶片风格吗？","这张照片修图成胶片风格","我喜欢胶片风格，别拍照")) {
            assertFalse(text, MainAgentIntent.plan(text,first).decision is MainIntentDecision.CameraSuggested)
        }
        assertSame(MainIntentDecision.ExistingSelectedOrWorkbench,
            MainAgentIntent.plan("我喜欢胶片风格",context(MainAgentSource.SELECTED)).decision)
    }

    @Test fun bareWatermarkHasNoDesiredValueAndOffersLocationOnly() {
        for (text in listOf("水印","署名水印？","水印在哪里")) {
            assertSame(MainIntentDecision.ExistingAppAction, MainAgentIntent.plan(text,context()).decision)
            val shortcut = requireNotNull(ordinaryNonThemeShortcutFor(text))
            assertEquals(AppShortcut.MarkMenu,shortcut)
            assertNull(shortcut.watermark)
            val plan = AgentWorkPlan.shortcut(shortcut)
            assertEquals("仅前往查看",plan.button)
            assertTrue(plan.answer.contains("1.") && plan.answer.contains("2.") && plan.answer.contains("署名水印"))
        }
    }

    @Test fun ambiguousThemeOffersStepByStepGuideWithoutAutoApplying() {
        val page = ThemePageScope("theme_guide_test",1)
        val capability = ThemeCapabilityEvidence(page,"cap_guide",ThemeMode.entries.toSet(),ThemeMode.LIGHT,
            ThemeMode.LIGHT,1,true,true)
        val handoff = ThemeIntentPlanner().plan("主题",
            ThemeIntentContext(page,ThemeDomain.APP_ACTION,false,true,capability)).decision
        assertTrue(handoff is ThemeDecision.ManualHandoff)
        val plan = AgentWorkPlan.themeGuide()
        assertEquals("仅前往展开",plan.button)
        assertTrue(plan.answer.contains("1.") && plan.answer.contains("2.") && plan.answer.contains("主题"))
        assertTrue(plan.detail.contains("不会自动修改"))
    }

    @Test fun stagedGateReportsRootAndAnchorReadinessBeforeStartingClock() {
        var now = 500L
        val owner = Any()
        val gate = AgentStagedVisualGate(owner) { now }
        val obs = AgentToolObservation(12L)
        assertFalse(gate.hasRoot())
        assertFalse(gate.hasAnchor(AgentVisualTarget.THEME_CONTROL,obs))
        val root = Any()
        assertTrue(gate.attachRoot(root))
        assertFalse(gate.hasRoot())
        assertTrue(gate.positionRoot(root,AgentVisualRect(0f,0f,400f,800f)))
        assertTrue(gate.hasRoot())
        val anchor = Any()
        assertTrue(gate.attachAnchor(AgentVisualTarget.THEME_CONTROL,obs,anchor))
        assertFalse(gate.hasAnchor(AgentVisualTarget.THEME_CONTROL,obs))
        assertTrue(gate.positionAnchor(AgentVisualTarget.THEME_CONTROL,obs,anchor,
            AgentVisualRect(240f,180f,360f,220f)))
        assertTrue(gate.hasAnchor(AgentVisualTarget.THEME_CONTROL,obs))
    }

    @Test fun unifiedSettingPlannerHandlesExplicitAndAmbiguousSettingsAcrossAllItems() {
        // Explicit toggle ON / OFF
        assertEquals(AppSettingPlan(AppSettingTarget.WATERMARK, true), AppSettingPlanner.plan("打开水印"))
        assertEquals(AppSettingPlan(AppSettingTarget.WATERMARK, false), AppSettingPlanner.plan("关闭署名水印"))
        assertEquals(AppSettingPlan(AppSettingTarget.AUTO_PUBLISH, true), AppSettingPlanner.plan("打开自动发布作品"))
        assertEquals(AppSettingPlan(AppSettingTarget.AUTO_PUBLISH, false), AppSettingPlanner.plan("关闭自动发布"))
        assertEquals(AppSettingPlan(AppSettingTarget.AUTO_LOCATION, true), AppSettingPlanner.plan("帮我开启自动记录拍摄地点"))
        assertEquals(AppSettingPlan(AppSettingTarget.AUTO_LOCATION, false), AppSettingPlanner.plan("关掉拍照定位"))
        assertEquals(AppSettingPlan(AppSettingTarget.CLOUD_FILTERS, true), AppSettingPlanner.plan("开启云端滤镜"))
        assertEquals(AppSettingPlan(AppSettingTarget.CLOUD_FILTERS, false), AppSettingPlanner.plan("切回本地滤镜"))

        // Ambiguous / inquiry -> locate-only (desiredToggle == null) + numbered manual steps
        for ((text, expected) in listOf(
            "水印" to AppSettingTarget.WATERMARK,
            "水印怎么开？" to AppSettingTarget.WATERMARK,
            "自动发布作品" to AppSettingTarget.AUTO_PUBLISH,
            "自动发布在哪" to AppSettingTarget.AUTO_PUBLISH,
            "自动记录拍摄地点" to AppSettingTarget.AUTO_LOCATION,
            "云端滤镜" to AppSettingTarget.CLOUD_FILTERS,
            "清除图片缓存" to AppSettingTarget.CLEAR_CACHE,
            "清理缓存" to AppSettingTarget.CLEAR_CACHE,
            "版本号" to AppSettingTarget.ABOUT
        )) {
            val plan = requireNotNull(AppSettingPlanner.plan(text)) { text }
            assertEquals(text, expected, plan.target)
            assertTrue(text, plan.isLocateOnly)
            val work = AgentWorkPlan.setting(plan)
            assertEquals("仅前往查看", work.button)
            assertTrue(work.answer.contains("1.") && work.answer.contains("2."))
        }

        // Explicit work plan button & impact notice
        val publishOn = AgentWorkPlan.setting(AppSettingPlan(AppSettingTarget.AUTO_PUBLISH, true))
        assertEquals("确认开启", publishOn.button)
        assertTrue(publishOn.detail.contains("社区"))
        val watermarkOff = AgentWorkPlan.setting(AppSettingPlan(AppSettingTarget.WATERMARK, false))
        assertEquals("确认关闭", watermarkOff.button)

        // Never hijacks negations, photo editing, ordinary photography questions, or multi-commands
        for (text in listOf(
            "不要打开水印", "怎么去除照片上的水印", "推荐南京的拍摄地点",
            "关于夜景构图怎么拍", "关闭水印并打开地图", "帮我打开系统设置"
        )) {
            assertNull(text, AppSettingPlanner.plan(text))
        }

        // Server settings card target inference
        assertEquals(AppSettingTarget.AUTO_PUBLISH,
            AppSettingPlanner.inferTargetForLocate("前往设置 开启自动发布作品"))
        assertEquals(AppSettingTarget.WATERMARK,
            AppSettingPlanner.inferTargetForLocate("设置 · 署名水印"))
    }

    @Test fun aThemeOfferHasNoAutomaticNavigationOrSetter() {
        val page = ThemePageScope("theme_test",1)
        val capability = ThemeCapabilityEvidence(page,"cap_test",ThemeMode.entries.toSet(),ThemeMode.LIGHT,
            ThemeMode.LIGHT,3,true,true)
        val intent = ThemeIntentPlanner().plan("打开深色模式",
            ThemeIntentContext(page,ThemeDomain.APP_ACTION,false,true,capability)).decision
        assertEquals(ThemeMode.DARK,(intent as ThemeDecision.DirectApply).action.target)
        val guide = GuideSession()
        val plan = AgentWorkPlan.theme("深色模式")
        assertEquals("确认切换",plan.button)
        assertNull(guide.visit)
    }

    @Test fun verifiedReturnRequiresTheExactThemeAndNeverAFailedOrUnknownOutcome() {
        for (event in AgentTimelineEvent.entries) {
            val expected = event == AgentTimelineEvent.THEME_DARK_APPLIED ||
                event == AgentTimelineEvent.THEME_DARK_ALREADY_SET
            assertEquals(event.name,expected,themeReturnVerified(event,ThemeMode.DARK))
        }
        assertTrue(themeReturnVerified(AgentTimelineEvent.THEME_LIGHT_APPLIED,ThemeMode.LIGHT))
        assertTrue(themeReturnVerified(AgentTimelineEvent.THEME_SYSTEM_APPLIED,ThemeMode.SYSTEM))
    }

    @Test fun manualTakeoverCancelsAScheduledReturnButLeavesThePageOpen() {
        val guide = GuideSession()
        guide.open(AppShortcut.MarkMenu)
        val visit = requireNotNull(guide.visit)
        visit.returning = true
        guide.cancelThemeTarget()
        assertTrue(visit.interrupted)
        assertFalse(visit.returning)
        assertSame(visit,guide.visit)
        guide.stop()
        assertTrue(visit.stopped)
        assertNull(guide.visit)
    }

    @Test fun staleOrMissingSensorDataIsNeverShownAsRealMetering() {
        assertNull(RecipeMetering.fresh(40,40,1,80,10_000_000))
        assertNull(RecipeMetering.fresh(41,40,2001,80,10_000_000))
        assertNull(RecipeMetering.fresh(41,40,-1,80,10_000_000))
        assertNull(RecipeMetering.fresh(41,40,10,-1,0))
        assertEquals("快门 1/125 s  ·  ISO 80",RecipeMetering.fresh(41,40,10,80,8_000_000)?.label())
        assertEquals("快门 自动  ·  ISO 100",RecipeMetering.fresh(41,40,10,100,null)?.label())
    }
}
