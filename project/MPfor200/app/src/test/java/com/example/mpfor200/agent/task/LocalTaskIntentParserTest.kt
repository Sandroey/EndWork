package com.example.mpfor200.agent.task

import org.junit.Assert.*
import org.junit.Test

class LocalTaskIntentParserTest {
    @Test fun g01LocalMarketSyntheticTask() {
        val input = "帮我拍夜市摊主。人脸要清楚，保留暖色，招牌上的字别变。不要上传，只存手机。"
        val d = LocalTaskIntentParser.preflight(input, idFactory = { "demo_market_001" }) as LocalTaskPreflight.Draft
        assertEquals("portrait_at_night",d.task.goal)
        assertEquals(listOf("face_sharpness","preserve_warmth","reduce_noise"),d.task.priorities)
        assertEquals(listOf("sign_text"),d.task.protect)
        assertTrue(d.explicitNetworkDeny)
        assertTrue(d.explicitLocalDestination)
        assertTrue(d.task.policy.strictLocal)
        assertEquals(listOf("analyze","denoise","sharpen","apply_filter","auto_filter_local","save_gallery"),d.task.allowedTools)
    }
    @Test fun destinationAloneDoesNotAssertConsentOrExplicitDenial() {
        val d = LocalTaskIntentParser.preflight("帮我拍照，只存手机") as LocalTaskPreflight.Draft
        assertTrue(d.explicitLocalDestination)
        assertFalse(d.explicitNetworkDeny)
        assertTrue(d.task.policy.strictLocal)
    }
    @Test fun uncertainConstraintsStayLocal() {
        listOf("不要上传","帮我拍照不要上传但用即梦","帮我拍照保护护照","帮我拍照不是不要上传").forEach {
            assertTrue(LocalTaskIntentParser.preflight(it) is LocalTaskPreflight.Clarify)
        }
        assertEquals(LocalTaskPreflight.NormalChat,LocalTaskIntentParser.preflight("你好"))
        assertTrue(LocalTaskIntentParser.preflight("你好",activeTask=true) is LocalTaskPreflight.Clarify)
    }

    @Test fun privacySynonymsAndEnglishNeverFallThroughToOrdinaryChat() {
        val requests = listOf(
            "别发到网上","不许外传","不许上传","不能上传","不要传到服务器","仅在设备内处理",
            "拍照，不允许发送到服务器","不要把照片发送给别人","请勿外泄","别把照片传出去","照片不出手机","照片别改动",
            "do not upload this photo","don't share this picture","keep this photo private",
            "take a photo without sending it to a server","仅本地处理","拍照最好不上传"
        )
        requests.forEach { text ->
            assertFalse(text, LocalTaskIntentParser.preflight(text) == LocalTaskPreflight.NormalChat)
        }
        assertTrue(LocalTaskIntentParser.preflight("do not upload this photo") is LocalTaskPreflight.Clarify)
        assertTrue(LocalTaskIntentParser.preflight("帮我拍照，不许上传，但用即梦") is LocalTaskPreflight.Clarify)
    }

    @Test fun normalNonTaskChatAndExplicitTaskEntryRemainDistinct() {
        listOf("你好","我不想换手机","服务器是什么","今天有什么消息","what is a server?").forEach {
            assertEquals(it, LocalTaskPreflight.NormalChat, LocalTaskIntentParser.preflight(it))
        }
        assertTrue(LocalTaskIntentParser.preflight("你好", forcePhotoTask = true) is LocalTaskPreflight.Clarify)
        assertFalse(LocalTaskIntentParser.preflight("拍照") == LocalTaskPreflight.NormalChat)
    }

    @Test fun shortPrivacyAndSelectedImageContextCannotFallThrough() {
        listOf("这张图别传","别发","不要传","不外发","只留在手机","keep this photo local").forEach {
            assertFalse(it,LocalTaskIntentParser.preflight(it) == LocalTaskPreflight.NormalChat)
            assertFalse(it,LocalTaskIntentParser.preflight(it,selectedImagePresent=true) == LocalTaskPreflight.NormalChat)
        }
        listOf("这个原图别发给别人","仅本机","本地调色","别发出去").forEach {
            assertTrue(it,LocalTaskIntentParser.preflight(it,selectedImagePresent=true) is LocalTaskPreflight.Clarify)
        }
        val draft = LocalTaskIntentParser.preflight("帮我拍照，只留在手机") as LocalTaskPreflight.Draft
        assertTrue(draft.explicitLocalDestination)
        assertFalse(draft.explicitNetworkDeny)
        assertTrue(draft.task.policy.strictLocal)
    }
    @Test fun exactLegacyPhotographyPresetIsDistinctFromNormalChatAndComplexDraft() {
        val exact = setOf("帮我拍个夜景","切换到人像","抓拍")
        var calls = 0
        fun parse(text: String) = LocalTaskIntentParser.preflight(text,exactLegacyPreset={ calls++; text in exact })
        exact.forEach { assertEquals(it,LocalTaskPreflight.LegacyPreset,parse(it)) }
        assertEquals(LocalTaskPreflight.NormalChat,parse("你好"))
        assertTrue(parse("帮我拍夜市摊主，暖光") is LocalTaskPreflight.Draft)
        assertEquals(5,calls)
    }

    @Test fun privateSelectedActiveForcedOrAmbiguousInputNeverConsultsLegacyPreset() {
        var calls=0
        val unsafeMatcher = { calls++; true }
        listOf("帮我拍夜景，不许上传","帮我拍夜景，只存手机","帮我拍夜景，最好不要联网",
            "帮我拍夜景，招牌上的字别变","do not upload this photo","这张图别传").forEach { text ->
            val result=LocalTaskIntentParser.preflight(text,exactLegacyPreset=unsafeMatcher)
            assertTrue(text,result is LocalTaskPreflight.Draft || result is LocalTaskPreflight.Clarify)
        }
        assertNotEquals(LocalTaskPreflight.LegacyPreset,LocalTaskIntentParser.preflight("人像",activeTask=true,exactLegacyPreset=unsafeMatcher))
        assertNotEquals(LocalTaskPreflight.LegacyPreset,LocalTaskIntentParser.preflight("人像",forcePhotoTask=true,exactLegacyPreset=unsafeMatcher))
        assertNotEquals(LocalTaskPreflight.LegacyPreset,LocalTaskIntentParser.preflight("人像",selectedImagePresent=true,exactLegacyPreset=unsafeMatcher))
        assertEquals(0,calls)
    }

    @Test fun legacyMatcherExceptionCannotFallThroughToCloud() {
        assertTrue(LocalTaskIntentParser.preflight("帮我拍个夜景",exactLegacyPreset={ throw IllegalArgumentException("fake exact matcher error") }) is LocalTaskPreflight.Clarify)
    }

    @Test fun finiteNegatedTransferGrammarHandlesParticlesObjectsAndDirections() {
        val requests = listOf("别传吧","别发吧","这张图别传吧","别传呢","别发啦","别传哈","别发哦","别传啊",
            "别发图","不要发图","不许发图","不发图","不要发吧","请勿外发图","不连网",
            "别再发给别人","不要把这张图发出去","不要将照片直接发送","别自动上传","别先传照片",
            "这张图别发了","别发原图","不准把图片直接转发","不要发朋友圈","别发黄图","别发黄也别发图")
        var legacyCalls=0
        val exact={ legacyCalls++; true }
        requests.forEach { text ->
            val result=LocalTaskIntentParser.preflight(text,selectedImagePresent=true,exactLegacyPreset=exact)
            assertTrue(text,result is LocalTaskPreflight.Draft || result is LocalTaskPreflight.Clarify)
        }
        listOf("别传吧","这张图别传吧","不连网","不要把这张图发出去").forEach { text ->
            val result=LocalTaskIntentParser.preflight(text,exactLegacyPreset=exact)
            assertTrue(text,result is LocalTaskPreflight.Draft || result is LocalTaskPreflight.Clarify)
        }
        assertEquals(0,legacyCalls)
    }

    @Test fun selectedHardProtectionStaysLocalWithoutChangingUnselectedOrdinaryChat() {
        listOf("招牌上的字别变","字别变","保护招牌文字","不要改背景","保持构图","人脸不要动","保留牌匾文字").forEach { text ->
            val result=LocalTaskIntentParser.preflight(text,selectedImagePresent=true)
            assertTrue(text,result is LocalTaskPreflight.Draft || result is LocalTaskPreflight.Clarify)
        }
        listOf("字别变","招牌上的字别变","如果允许调暖一点").forEach { text ->
            assertEquals(text,LocalTaskPreflight.NormalChat,LocalTaskIntentParser.preflight(text))
        }
    }

    @Test fun ordinaryColorEditsAndOldExactPresetRemainNormalOrLegacyPreset() {
        listOf("别发黄","别发白","不要发紫","把这张图调暖一点","如果允许调暖一点",
            "这张照片别发黄吧","照片不要发白。").forEach { text ->
            assertEquals(text,LocalTaskPreflight.NormalChat,LocalTaskIntentParser.preflight(text,selectedImagePresent=true))
        }
        assertTrue(LocalTaskIntentParser.preflight("这张照片别发黄，也别发图",selectedImagePresent=true) is LocalTaskPreflight.Clarify)
        assertEquals(LocalTaskPreflight.LegacyPreset,
            LocalTaskIntentParser.preflight("帮我拍个夜景",exactLegacyPreset={true}))
    }

    @Test fun frontedRecipientsReferentialObjectsAndPrivateDisclosureStayLocal() {
        val requests = listOf("别给别人发","别往群里发","别给别人看","别发这个","别传这个","脸别变",
            "别向服务器传","别在群聊发","不要把这张图给别人发","别往外发","不许给朋友直接发送",
            "不要把这个传给别人","不要把这个给别人看","别让别人看","别把图片给其他人看",
            "脸别变，别发黄","别发这个黄图")
        var legacyCalls=0
        val exact={ legacyCalls++; true }
        requests.forEach { text ->
            val result=LocalTaskIntentParser.preflight(text,selectedImagePresent=true,exactLegacyPreset=exact)
            assertTrue(text,result is LocalTaskPreflight.Draft || result is LocalTaskPreflight.Clarify)
        }
        listOf("这张图别给别人看","别让别人看这张照片","不要往群里发").forEach { text ->
            val result=LocalTaskIntentParser.preflight(text,exactLegacyPreset=exact)
            assertTrue(text,result is LocalTaskPreflight.Draft || result is LocalTaskPreflight.Clarify)
        }
        assertEquals(0,legacyCalls)
        // No selected/explicit photo: don't convert ordinary unresolved objects or body words into tasks.
        listOf("别给别人看","别发这个","别传这个","脸别变","字别变","你好").forEach { text ->
            assertEquals(text,LocalTaskPreflight.NormalChat,LocalTaskIntentParser.preflight(text))
        }
    }

    @Test fun compoundColorAppearanceDoesNotMaskOriginalTransferOrProtectionSignals() {
        listOf("这张照片别发黄也别发白","照片别发黄且不要发紫","照片别发黄吧","脸别发黄",
            "别发黄","别发白","不要发紫","调亮一点","如果允许调暖一点").forEach { text ->
            assertEquals(text,LocalTaskPreflight.NormalChat,LocalTaskIntentParser.preflight(text,selectedImagePresent=true))
        }
        listOf("这张照片别发黄也别给别人发","别发黄也别发图","别发黄也别发这个","脸别变，别发黄",
            "这张照片别发黄也别发白图","照片别发黄也别发白，但不要往朋友圈发").forEach { text ->
            val result=LocalTaskIntentParser.preflight(text,selectedImagePresent=true)
            assertTrue(text,result is LocalTaskPreflight.Draft || result is LocalTaskPreflight.Clarify)
        }
        assertEquals(LocalTaskPreflight.LegacyPreset,
            LocalTaskIntentParser.preflight("帮我拍个夜景",exactLegacyPreset={true}))
    }

    @Test fun ordinarySelectedImageEditsKeepExistingRouteWithoutPrivacyCue() {
        listOf("调亮一点","把照片调亮","不要太亮","别发黄","把这张图调暖一点").forEach {
            assertEquals(it,LocalTaskPreflight.NormalChat,LocalTaskIntentParser.preflight(it,selectedImagePresent=true))
        }
    }
}
