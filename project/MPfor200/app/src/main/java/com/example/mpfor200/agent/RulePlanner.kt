package com.example.mpfor200.agent

import com.example.mpfor200.imaging.AutoEnhancer
import com.example.mpfor200.imaging.ImageStats

/**
 * 规则规划器 —— 大模型不可用时的兜底决策器。
 *
 * 它不是"降级方案"那么简单：即使接入了 LLM，最终也要用规则做**安全兜底**
 * （例如 LLM 给出不存在的工具、或者给出会 OOM 的超分参数）。
 *
 * 所以正确的表述是：**规则负责"保底正确"，LLM 负责"更懂用户意图"**。
 */
object RulePlanner {

    /**
     * 依据图像统计量生成图像处理步骤。
     * 不包含 caption / upload / publish —— 那三步由编排器按固定流程追加。
     */
    fun planImageSteps(stats: ImageStats, options: AgentOptions): List<AgentPlanStep> {
        val steps = mutableListOf<AgentPlanStep>()

        // 1) 噪声大 → 先降噪（顺序很重要：先降噪再锐化，否则锐化放大噪点）
        if (stats.noise > 0.030f) {
            val level = when {
                stats.noise > 0.055f -> 3
                stats.noise > 0.038f -> 2
                else -> 1
            }
            steps += AgentPlanStep(
                tool = "denoise",
                args = mapOf("level" to level),
                reason = "检测到噪声 ${fmt(stats.noise)}，先降噪，避免后续锐化把噪点放大"
            )
        }

        // 2) 色偏 → 白平衡
        if (stats.isColorCast) {
            steps += AgentPlanStep(
                tool = "auto_white_balance",
                args = emptyMap(),
                reason = "整体色偏 ${fmt(stats.colorCast)}，做灰度世界白平衡"
            )
        }

        // 3) 曝光不对 → 自动曝光
        if (kotlin.math.abs(stats.meanLuma - 0.45f) > 0.08f) {
            steps += AgentPlanStep(
                tool = "auto_exposure",
                args = mapOf("target_luma" to 0.45),
                reason = if (stats.meanLuma < 0.45f) {
                    "平均亮度 ${fmt(stats.meanLuma)} 偏暗，提亮到 0.45"
                } else {
                    "平均亮度 ${fmt(stats.meanLuma)} 偏亮，压回 0.45"
                }
            )
        }

        // 4) 大光比 → CLAHE
        if (stats.isHighContrast || stats.isLowLight || stats.isFlat) {
            steps += AgentPlanStep(
                tool = "clahe",
                args = mapOf("strength" to if (stats.isHighContrast) 0.5 else 0.32),
                reason = if (stats.isHighContrast) {
                    "对比度 ${fmt(stats.contrast)} 偏大，用局部对比度拉开暗部层次"
                } else {
                    "整体反差 ${fmt(stats.contrast)} 不足，用 CLAHE 补充局部细节"
                }
            )
        }

        // 5) 影调
        // 用户选了「原图」就不要再套滤镜：这是"不做任何影调"的显式意图，
        // 不能被自动推荐覆盖。
        val style = options.style ?: AutoEnhancer.suggestStyle(stats)
        if (style != com.example.mpfor200.imaging.PhotoStyle.ORIGINAL) {
            steps += AgentPlanStep(
                tool = "apply_filter",
                args = mapOf("style" to style.label, "strength" to style.defaultStrength),
                reason = if (options.style != null) {
                    "按你选择的风格套用「${style.label}」"
                } else {
                    "根据画面特征推荐「${style.label}」：${style.desc}"
                }
            )
        }

        // 6) 锐化放最后（在滤镜之后，保证边缘是最终状态）
        val sharpen = when {
            stats.sharpness < 60f -> 0.9f
            stats.sharpness < 110f -> 0.6f
            stats.sharpness < 180f -> 0.35f
            else -> 0.2f
        }
        steps += AgentPlanStep(
            tool = "sharpen",
            args = mapOf("amount" to sharpen.toDouble()),
            reason = "清晰度 ${stats.sharpness.toInt()}，做 USM 收尾"
        )

        // 7) 氛围暗角
        if (style == com.example.mpfor200.imaging.PhotoStyle.CINEMA ||
            style == com.example.mpfor200.imaging.PhotoStyle.DARK
        ) {
            steps += AgentPlanStep(
                tool = "vignette",
                args = mapOf("strength" to 0.22),
                reason = "「${style.label}」需要暗角强化中心"
            )
        }
        return steps
    }

    /**
     * 把 LLM 返回的计划与规则计划对齐：
     *  · 丢弃未知工具
     *  · 丢弃超过 8 步的长计划（防止某些模型"话痨"）
     *  · 保证 upscale 在最后（如果不是，挪到最后）
     *  · 若 LLM 一个有效步骤都没给，退回规则计划
     */
    fun sanitize(
        remote: List<AgentPlanStep>,
        fallback: List<AgentPlanStep>,
        allowedTools: Set<String> = AgentTools.ids().toSet()
    ): List<AgentPlanStep> {
        val valid = remote
            .filter { it.tool in allowedTools && it.tool != "publish" && it.tool != "upload" }
            .take(8)
        if (valid.isEmpty()) return fallback

        val upscales = valid.filter { it.tool == "upscale" }
        val rest = valid.filter { it.tool != "upscale" }
        return rest + upscales
    }

    private fun fmt(v: Float): String = String.format(java.util.Locale.US, "%.2f", v)
}