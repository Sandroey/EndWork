package com.example.mpfor200.screens.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import com.example.mpfor200.agent.appintent.ThemeDecision
import com.example.mpfor200.agent.appintent.ThemeIssue
import com.example.mpfor200.agent.appintent.ThemeCapabilityEvidence
import com.example.mpfor200.agent.appintent.ThemeIntentContext
import com.example.mpfor200.agent.appintent.ThemeIntentPlanner
import com.example.mpfor200.agent.appintent.ThemeDomain
import com.example.mpfor200.agent.appintent.ThemeMode
import com.example.mpfor200.agent.appintent.ThemePageScope
import com.example.mpfor200.screens.localtask.LocalTaskSendRoute
import com.example.mpfor200.screens.localtask.LocalTaskWorkspaceState
import org.junit.Test

class AppShortcutTest {
    @Test fun understandsSettingsAndMapRequests() {
        mapOf(
            "调节深色模式" to AppShortcut.Dark,
            "深色模式怎么打开？" to AppShortcut.Dark,
            "这个软件里的深色模式怎么调节？" to AppShortcut.Dark,
            "水印怎么关闭" to AppShortcut.MarkOff,
            "水印在哪里" to AppShortcut.MarkMenu,
            "署名水印？" to AppShortcut.MarkMenu,
            "深色模式" to AppShortcut.ThemeMenu,
            "主题设置在哪" to AppShortcut.ThemeMenu,
            "请帮我打开相机里的水印" to AppShortcut.MarkOn,
            "帮我把主题调成深色模式" to AppShortcut.Dark,
            "打开水印" to AppShortcut.MarkOn,
            "拍摄时怎么打开署名水印" to AppShortcut.MarkOn,
            "请帮我把照片水印关掉" to AppShortcut.MarkOff,
            "关闭深色模式" to AppShortcut.Light,
            "切换到浅色模式" to AppShortcut.Light,
            "主题跟随系统" to AppShortcut.System,
            "打开地图" to AppShortcut.Map,
            "本地地图在哪里？" to AppShortcut.Map,
            "可以帮我打开设置吗" to AppShortcut.Settings
        ).forEach { (text, expected) -> assertEquals(text, expected, appShortcutFor(text)) }
    }

    @Test fun noAutomaticActionsForNegationEditingOrMultipleCommands() {
        listOf("不要打开水印", "打不开地图怎么办", "怎么去除照片上的水印", "我不想打开地图",
            "深色模式和浅色模式哪个省电？", "关闭水印并打开地图", "删除照片", "开启自动发布",
            "请打开定位", "附近哪里能拍到好看的地图", "请给图片加上深色水印", "暗色调",
            "把这张照片调成深色", "关闭地图", "帮我打开系统设置").forEach {
            assertNull(it, appShortcutFor(it))
        }
    }

    @Test fun ordinaryNonThemeShortcutPreservesOtherExistingAppActionsButCannotAutoSetTheme() {
        mapOf("打开水印" to AppShortcut.MarkOn,"水印怎么关闭" to AppShortcut.MarkOff,
            "水印在哪里" to AppShortcut.MarkMenu,"打开地图" to AppShortcut.Map,
            "可以帮我打开设置吗" to AppShortcut.Settings).forEach { (raw,expected)->
            assertEquals(raw,expected,ordinaryNonThemeShortcutFor(raw))
        }
        for(raw in listOf("浅色模式","深色模式","主题跟随系统","切换到浅色模式","深色模式怎么打开？","外观")) {
            assertNull(raw,ordinaryNonThemeShortcutFor(raw))
        }
    }

    @Test fun allThreeImageSourcesPreventLegacyThemeApplicationButOrdinaryPhotoColorKeepsItsRoute() {
        val scope=ThemePageScope("theme_synthetic",1)
        val planner=ThemeIntentPlanner()
        val sources=listOf(LegacyDispatchSnapshot(AiMode.Chat,1,"content://synthetic/source","",""),
            LegacyDispatchSnapshot(AiMode.Chat,1,null,"synthetic-current",""),
            LegacyDispatchSnapshot(AiMode.Task,1,null,"","synthetic-uploaded"))
        for(source in sources) {
            assertTrue(source.hasImage)
            val ctx=ThemeIntentContext(scope,ThemeDomain.APP_ACTION,selectedImagePresent=source.hasImage)
            for(raw in listOf("浅色模式","浅色","切换到深色模式","请问浅色模式是什么","主题跟随系统")) {
                val decision=planner.plan(raw,ctx).decision
                assertEquals(ThemeDecision.Clarify(ThemeIssue.SELECTED_OR_PHOTO_CONTEXT),decision)
                assertTrue(raw,handleThemeLocally(raw,decision,source.hasImage))
            }
            for(raw in listOf("把这张照片调成深色","照片色调偏暗一点","给图片加上浅色滤镜")) {
                val decision=planner.plan(raw,ctx).decision
                assertFalse(raw,handleThemeLocally(raw,decision,source.hasImage))
            }
        }
    }

    @Test fun groundedThemeIntentLocalEvenWhenLegacyTaskRoutingWouldNotRecognizeShortRequest() {
        val scope=ThemePageScope("theme_synthetic",1)
        val ctx=ThemeIntentContext(scope,ThemeDomain.APP_ACTION,capability=ThemeCapabilityEvidence(
            scope,"cap_synthetic",ThemeMode.entries.toSet(),ThemeMode.DARK,ThemeMode.DARK,null,true,true))
        val planner=ThemeIntentPlanner()
        for(raw in listOf("浅色模式","请问浅色模式？","我喜欢浅色模式","不要浅色模式","如果晚上，打开浅色模式")) {
            val decision=planner.plan(raw,ctx).decision
            assertTrue(raw,handleThemeLocally(raw,decision,false))
        }
        assertFalse(handleThemeLocally("打开地图",planner.plan("打开地图",ctx).decision,false))
        assertFalse(handleThemeLocally("帮我拍照",planner.plan("帮我拍照",ctx).decision,false))
        assertTrue(handleThemeLocally("夜间模式",ThemeDecision.NotApplicable,false))
        assertNull(ordinaryNonThemeShortcutFor("打开夜间模式"))
    }

    @Test fun exactPreflightPresetAndActiveOrChangedWorkspaceCannotRouteOrdinaryThemeAction() {
        val ordinary=LegacyDispatchSnapshot(AiMode.Chat,1,null,"","")
        val route=LegacyDispatchRequest(ordinary,LocalTaskSendRoute.Legacy(chat=true),"浅色模式")
        val legacy=LocalTaskWorkspaceState.Legacy
        assertEquals(LegacyDispatchDecision.DISPATCH,decideLegacyDispatch(route,ordinary,legacy,legacy,true))
        assertEquals(LegacyDispatchDecision.STALE,decideLegacyDispatch(route,ordinary.copy(uploadedUrl="synthetic"),legacy,legacy,true))
        assertEquals(LegacyDispatchDecision.REFRESH_LOCAL,decideLegacyDispatch(route,ordinary,legacy,
            LocalTaskWorkspaceState.Local(taskId="synthetic"),true))
        assertEquals(CapturePreset.Night,capturePresetFor("我想拍摄夜景"))
        assertEquals(CapturePreset.Portrait,capturePresetFor("帮我拍一张人像"))
    }

    @Test fun onlyExplicitFixedSettingsNavigationMayOpenPageDirectly() {
        for(raw in listOf("打开主题设置","打开外观","查看主题设置","进入主题设置"))
            assertTrue(raw,explicitlyOpenThemeSettings(raw))
        for(raw in listOf("浅色模式","浅色模式是什么？","我喜欢浅色主题","不要打开主题设置","主题设置","打开系统设置"))
            assertFalse(raw,explicitlyOpenThemeSettings(raw))
    }

    @Test fun generalSystemSettingsOrCameraPermissionQuestionsKeepTheirOrdinaryRoute() {
        val ctx=ThemeIntentContext(ThemePageScope("theme_synthetic",1),ThemeDomain.APP_ACTION)
        val planner=ThemeIntentPlanner()
        for(raw in listOf("手机设置相机权限在哪里","系统设置怎么打开","帮我打开系统设置")) {
            assertFalse(raw,handleThemeLocally(raw,planner.plan(raw,ctx).decision,false))
        }
        for(raw in listOf("手机主题怎么切换","打开系统深色模式","切换Android theme")) {
            assertTrue(raw,handleThemeLocally(raw,planner.plan(raw,ctx).decision,false))
        }
    }
}
