package com.example.mpfor200.agent

import com.example.mpfor200.imaging.ImageStats
import com.example.mpfor200.imaging.PhotoStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 端侧规则规划器与安全过滤（RulePlanner）核心不变量单测。
 */
class RulePlannerTest {

    private fun stats(
        meanLuma: Float = 0.45f,
        contrast: Float = 0.22f,
        noise: Float = 0.015f,
        sharpness: Float = 120f,
        meanR: Float = 0.45f,
        meanG: Float = 0.45f,
        meanB: Float = 0.45f
    ) = ImageStats(
        meanLuma = meanLuma,
        contrast = contrast,
        p2 = 0.05f,
        p98 = 0.95f,
        meanR = meanR,
        meanG = meanG,
        meanB = meanB,
        sharpness = sharpness,
        noise = noise,
        width = 1600,
        height = 1200
    )

    @Test
    fun highNoiseImageSchedulesDenoiseBeforeSharpen() {
        val steps = RulePlanner.planImageSteps(
            stats(meanLuma = 0.25f, noise = 0.06f, meanR = 0.55f, meanG = 0.22f, meanB = 0.18f, sharpness = 55f),
            AgentOptions(style = PhotoStyle.FILM)
        )
        val tools = steps.map { it.tool }
        assertTrue("应包含降噪", "denoise" in tools)
        assertTrue("应包含白平衡", "auto_white_balance" in tools)
        assertTrue("应包含自动曝光", "auto_exposure" in tools)
        assertTrue("应包含锐化", "sharpen" in tools)
        assertTrue(
            "降噪必须排在锐化之前，否则锐化会放大噪点：$tools",
            tools.indexOf("denoise") < tools.indexOf("sharpen")
        )
    }

    @Test
    fun originalStyleSkipsFilterStep() {
        val steps = RulePlanner.planImageSteps(
            stats(),
            AgentOptions(style = PhotoStyle.ORIGINAL)
        )
        assertFalse("显式原图意图不能套用滤镜", steps.any { it.tool == "apply_filter" })
    }

    @Test
    fun sanitizeDropsUnknownAndForbiddenToolsAndMovesUpscaleLast() {
        val fallback = listOf(AgentPlanStep("sharpen", mapOf("amount" to 0.4), "fallback"))
        val remote = listOf(
            AgentPlanStep("upscale", mapOf("scale" to 2), "先放大"),
            AgentPlanStep("hallucinated_tool", emptyMap(), "幻觉工具"),
            AgentPlanStep("publish", emptyMap(), "禁止跳步发布"),
            AgentPlanStep("upload", emptyMap(), "禁止跳步上传"),
            AgentPlanStep("denoise", mapOf("level" to 2), "降噪"),
            AgentPlanStep("auto_exposure", mapOf("target_luma" to 0.45), "曝光")
        )
        val cleaned = RulePlanner.sanitize(remote, fallback)
        assertEquals(listOf("denoise", "auto_exposure", "upscale"), cleaned.map { it.tool })
    }

    @Test
    fun sanitizeFallsBackWhenRemoteHasNoValidSteps() {
        val fallback = listOf(AgentPlanStep("auto_exposure", emptyMap(), "兜底"))
        val remote = listOf(
            AgentPlanStep("unknown_a"),
            AgentPlanStep("publish")
        )
        assertEquals(fallback, RulePlanner.sanitize(remote, fallback))
    }

    @Test
    fun oneTapEnhanceIsRegisteredInAgentTools() {
        assertTrue("one_tap_enhance 应接入 AgentTools 注册表", "one_tap_enhance" in AgentTools.ids())
    }

    @Test
    fun normalizeImagePlanStripsDuplicateUpscaleAndTailManagedTools() {
        val orchestrator = AgentOrchestrator()
        val raw = listOf(
            AgentPlanStep("analyze", emptyMap(), "重复分析"),
            AgentPlanStep("denoise", mapOf("level" to 2), "降噪"),
            AgentPlanStep("denoise", mapOf("level" to 1), "重复降噪"),
            AgentPlanStep("apply_filter", mapOf("style" to "胶片"), "旧滤镜"),
            AgentPlanStep("sharpen", mapOf("amount" to 0.6), "锐化"),
            AgentPlanStep("upscale", mapOf("scale" to 2), "LLM 塞入的超分"),
            AgentPlanStep("caption", emptyMap(), "LLM 塞入的文案"),
            AgentPlanStep("watermark", emptyMap(), "LLM 塞入的水印")
        )
        val normalized = orchestrator.normalizeImagePlan(
            raw,
            AgentOptions(
                autoSelectFilter = true,
                deferCloudCommit = true,
                caption = false,
                defaultUpscaleTier = "12MP"
            )
        )
        assertEquals(
            listOf("denoise", "auto_filter", "sharpen"),
            normalized.map { it.tool }
        )
    }
}
