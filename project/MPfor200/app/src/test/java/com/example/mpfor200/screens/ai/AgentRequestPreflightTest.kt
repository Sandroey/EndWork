package com.example.mpfor200.screens.ai

import org.junit.Assert.*
import org.junit.Test

class AgentRequestPreflightTest {
    private fun route(raw: String, selected: Boolean = false, chat: Boolean = true) =
        AgentRequestPreflight.route(raw,selected,chat,{ capturePresetFor(raw) })

    @Test fun selectedExplicitTransferAndProtectionRemainLocalNotice() {
        for (raw in listOf("别传吧","别发吧","这张图别传吧","别发图","不要发图","不许发图",
            "别给别人发","别往群里发","别给别人看","别发这个","别传这个",
            "招牌上的字别变","脸别变","别发黄也别发图","用即梦但不要传","do not upload this photo")) {
            assertEquals(raw,AgentRequestRoute.PrivateNotice,route(raw,true))
        }
    }

    @Test fun explicitNoNetworkAndLocalDestinationRemainLocalWithoutSelectedImage() {
        for (raw in listOf("不要联网拍照","仅在设备内处理","只存手机","不要上传照片","别发到网上",
            "不许外传","不能上传","不要传到服务器","拍照不允许发送到服务器",
            "do not upload this photo","keep this photo local"))
            assertEquals(raw,AgentRequestRoute.PrivateNotice,route(raw))
    }

    @Test fun ordinaryColorEditsAndExplicitCloudAreNotImplicitPermissionsOrPrivateTasks() {
        for (raw in listOf("别发黄","别发白","不要发紫","这张照片别发黄也别发白","调亮","把这张图调暖一点",
            "如果允许调暖一点","用即梦修图")) {
            assertEquals(raw,AgentRequestRoute.Legacy(false),route(raw,true,false))
        }
        assertEquals(AgentRequestRoute.Legacy(true),route("字别变"))
    }

    @Test fun knownRecipientAndSocialDisclosureProhibitionsNeverBecomeCloudRequests() {
        for (raw in listOf("别给外人发","别给陌生人发","别给其他用户发","别给人家看",
            "别给外人看","不要让陌生人看","别给其他用户看","不要随便给外人发",
            "别让陌生人看到","不要让人家看到","别晒出去","不要晒出去",
            "用即梦修图但别给外人发")) {
            assertSame(raw,AgentRequestRoute.PrivateNotice,route(raw,true,false))
        }
        assertSame(AgentRequestRoute.PrivateNotice,route("别晒出去"))
        assertEquals(AgentRequestRoute.Legacy(false),route("不要晒太阳，调亮一点",true,false))
        assertEquals(AgentRequestRoute.Legacy(false),route("别发黄，调亮一点",true,false))
        assertEquals(AgentRequestRoute.Legacy(false),route("发给其他用户",true,false))
    }

    @Test fun exactPresetIsOnlyNoImageAndCannotOverridePrivacy() {
        assertEquals(AgentRequestRoute.LegacyPreset(CapturePreset.Night),route("我想拍摄夜景"))
        assertEquals(AgentRequestRoute.LegacyPreset(CapturePreset.Portrait),route("帮我拍一张人像"))
        assertEquals(AgentRequestRoute.Legacy(true),route("拍夜景",true))
        var matched=0
        assertEquals(AgentRequestRoute.PrivateNotice,
            AgentRequestPreflight.route("只存手机，拍夜景",false,true,{matched++;CapturePreset.Night}))
        assertEquals(0,matched)
    }

    @Test fun normalChatAndUninstalledComplexPhotographyRemainOrdinaryProposals() {
        assertEquals(AgentRequestRoute.Legacy(true),route("你好"))
        assertEquals(AgentRequestRoute.Legacy(true),route("想去南京拍照，喜欢尼康风格"))
        assertEquals(AgentRequestRoute.Legacy(false),route("修图",false,false))
        assertEquals(AgentRequestRoute.Legacy(true),
            AgentRequestPreflight.route("设置",false,false,ordinaryShortcut={true}))
    }

    @Test fun invalidOrThrowingPreflightCannotFallThrough() {
        assertEquals(AgentRequestRoute.NotReady,route(" "))
        assertEquals(AgentRequestRoute.NotReady,route("x".repeat(8001)))
        assertEquals(AgentRequestRoute.NotReady,route("a"+0.toChar()))
        assertEquals(AgentRequestRoute.NotReady,route("a"+0xD800.toChar()))
        assertEquals(AgentRequestRoute.NotReady,
            AgentRequestPreflight.route("夜景",false,true,{error("synthetic")}))
    }
}
