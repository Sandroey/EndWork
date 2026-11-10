package com.example.mpfor200.agent

import android.graphics.Bitmap
import android.util.Log
import com.example.mpfor200.imaging.ImageAnalyzer
import com.example.mpfor200.imaging.ImageQuality
import com.example.mpfor200.imaging.ImageStats
import com.example.mpfor200.imaging.PhotoStyle
import com.example.mpfor200.server.AiPlanRequest
import com.example.mpfor200.server.ApiClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Agent 编排器 —— 把"规划 → 执行 → 校验 → 反思"串起来。
 *
 * 分工非常明确：
 *   · **规划**：优先问后端 LLM（/api/ai/plan），拿不到就用 [RulePlanner]
 *   · **执行**：调 [AgentTools] 里的确定性工具，逐步骤计时、记录指标
 *   · **反思**：工具失败且可重试时重试一次；最终指标反而变差时标记失败
 *   · **人在回路**：处理完停在 AWAITING_CONFIRM，由用户确认后才发布
 *
 * 所有 UI 状态写在 [AgentRun] 上，编排器本身无状态，可以被 Compose 直接调用。
 */
class AgentOrchestrator {

    companion object {
        private const val TAG = "AgentOrchestrator"
        private const val MAX_RETRY = 1
    }

    /** 执行过程中的可变上下文，供 publish 阶段复用 */
    private var currentCtx: ToolContext? = null
    private var currentImageUrl: String = ""
    private var currentThumbUrl: String = ""
    private var currentLat: Double = 0.0
    private var currentLng: Double = 0.0
    private var currentStyle: PhotoStyle? = null

    /**
     * 跑完整条流水线。
     *
     * 调用方应在 Main 调度器上启动（例如 rememberCoroutineScope().launch），
     * 计算密集的步骤在本方法内部切到 Dispatchers.Default，网络请求由 Retrofit 自己调度。
     * 因此状态写入天然发生在主线程，Compose 可以直接 observe。
     */
    suspend fun run(
        source: Bitmap,
        options: AgentOptions,
        run: AgentRun,
        cacheDir: File,
        locationName: String = "",
        latitude: Double = 0.0,
        longitude: Double = 0.0,
        exif: Map<String, String> = emptyMap(),
        onProgress: (String) -> Unit = {}
    ): AgentRun {
        run.status = AgentStatus.RUNNING
        run.error = null
        currentLat = latitude
        currentLng = longitude

        val workDir = File(cacheDir, "agent/${run.id}").apply { mkdirs() }

        try {
            // ---------- 1. 分析 ----------
            onProgress("分析画面")
            val analyzeStep = AgentStepResult(
                tool = "analyze",
                title = "分析画面",
                reason = "先量化亮度/对比度/噪声/清晰度，后面的每一步都依赖这些数字",
                status = StepStatus.RUNNING
            )
            run.updateSteps(listOf(analyzeStep))

            val startedAt = System.currentTimeMillis()
            val stats = withContext(Dispatchers.Default) { ImageAnalyzer.analyze(source) }
            run.statsBefore = stats
            run.markStep(0) {
                it.copy(
                    status = StepStatus.OK,
                    detail = stats.diagnosis,
                    metrics = "亮度 ${fmt(stats.meanLuma)} · 对比度 ${fmt(stats.contrast)} · " +
                            "清晰度 ${stats.sharpness.toInt()} · 质量 ${stats.qualityScore}",
                    durationMs = System.currentTimeMillis() - startedAt
                )
            }

            // ---------- 2. 规划 ----------
            onProgress("规划处理方案")
            val planStarted = System.currentTimeMillis()
            val (imagePlan, plannerSource) = buildPlan(stats, options)
            run.plannerSource = plannerSource

            val planStep = AgentStepResult(
                tool = "plan",
                title = "规划处理方案",
                reason = "根据画面诊断结果选择处理步骤",
                detail = imagePlan.mapIndexed { i, s -> "${i + 1}. ${s.tool}" }.joinToString("  "),
                metrics = "规划器 $plannerSource · ${imagePlan.size} 步",
                status = StepStatus.OK,
                durationMs = System.currentTimeMillis() - planStarted
            )

            // 组装完整步骤表：分析 + 计划步骤 + 收尾步骤
            val tail = buildTailSteps(options)
            val allSteps = mutableListOf<AgentStepResult>()
            allSteps += run.steps[0]
            allSteps += planStep
            allSteps += imagePlan.map {
                AgentStepResult(tool = it.tool, title = titleOf(it.tool), reason = it.reason)
            }
            allSteps += tail.map { AgentStepResult(tool = it.tool, title = titleOf(it.tool), reason = it.reason) }
            run.updateSteps(allSteps)

            // ---------- 3. 执行 ----------
            val ctx = ToolContext(
                workDir = workDir,
                original = source,
                current = source.copy(Bitmap.Config.ARGB_8888, true),
                preferredStyle = options.style,
                locationName = locationName,
                exifNote = exif,
                maxEdge = options.maxEdge
            )
            ctx.stats = stats
            currentCtx = ctx
            currentStyle = options.style

            val executionPlan = imagePlan + tail

            for ((offset, spec) in executionPlan.withIndex()) {
                val index = offset + 2 // 前两步是 analyze / plan
                val tool = AgentTools.find(spec.tool)
                if (tool == null) {
                    run.markStep(index) {
                        it.copy(status = StepStatus.SKIPPED, detail = "未知工具 ${spec.tool}")
                    }
                    continue
                }

                onProgress(tool.title)
                run.markStep(index) { it.copy(status = StepStatus.RUNNING) }
                val stepStart = System.currentTimeMillis()

                var attempt = 0
                var outcome: ToolOutcome = ToolOutcome.Failure("未执行")
                while (true) {
                    outcome = try {
                        withContext(Dispatchers.Default) { tool.run(ctx, spec.args) }
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (e: Exception) {
                        ToolOutcome.Failure(e.message ?: e.javaClass.simpleName, retryable = true)
                    }
                    val failure = outcome as? ToolOutcome.Failure
                    if (failure == null || !failure.retryable || attempt >= MAX_RETRY) break
                    attempt++
                    run.markStep(index) { it.copy(detail = "重试第 $attempt 次…") }
                }

                // 收成一个 val：下面要在 lambda 里读它，
                // 直接捕获 var 会让 Kotlin 的智能转换失效。
                val result = outcome
                val cost = System.currentTimeMillis() - stepStart
                when (result) {
                    is ToolOutcome.Success -> {
                        val newImage = result.newImage
                        if (newImage != null && newImage !== ctx.current) {
                            val old = ctx.current
                            if (old !== ctx.original) old.recycle()
                            ctx.current = newImage
                            ctx.stats = ImageAnalyzer.analyze(newImage)
                        }
                        applyToolData(result, run)
                        val detailText = buildString {
                            append(result.note)
                            if (result.metrics.isNotBlank()) {
                                if (isNotEmpty()) append("  ·  ")
                                append(result.metrics)
                            }
                        }
                        run.markStep(index) {
                            it.copy(
                                status = StepStatus.OK,
                                detail = detailText,
                                metrics = result.metrics,
                                durationMs = cost
                            )
                        }
                    }

                    is ToolOutcome.Skip -> run.markStep(index) {
                        it.copy(
                            status = StepStatus.SKIPPED,
                            detail = result.reason,
                            durationMs = cost
                        )
                    }

                    is ToolOutcome.Failure -> {
                        run.markStep(index) {
                            it.copy(
                                status = StepStatus.FAILED,
                                detail = result.message,
                                durationMs = cost
                            )
                        }
                        run.error = "${tool.title}失败：${result.message}"
                        run.status = AgentStatus.FAILED
                        cleanup(workDir)
                        return run
                    }
                }
            }

            // ---------- 4. 保存成品与评估 ----------
            onProgress("保存与评估")
            val finalBitmap = ctx.current
            run.width = finalBitmap.width
            run.height = finalBitmap.height
            val outFile = withContext(Dispatchers.Default) {
                val f = File(cacheDir, "agent_${run.id}.jpg")
                f.outputStream().use { out ->
                    finalBitmap.compress(Bitmap.CompressFormat.JPEG, 94, out)
                }
                f
            }
            run.outputPath = outFile.absolutePath

            val statsAfter = withContext(Dispatchers.Default) { ImageAnalyzer.analyze(finalBitmap) }
            run.statsAfter = statsAfter
            run.delta = withContext(Dispatchers.Default) {
                ImageQuality.compare(source, finalBitmap, stats, statsAfter)
            }

            // ---------- 5. 反思：效果反而变差就提示（不强行回滚） ----------
            val delta = run.delta
            if (delta != null && delta.qualityGain < -6) {
                run.markStep(1) {
                    it.copy(
                        detail = "${it.detail}\n注意：处理后客观质量分下降 ${-delta.qualityGain}，" +
                                "可能是风格化本身带来的（调色会拉低 PSNR/质量分）"
                    )
                }
            }

            // ---------- 6. 人在回路 ----------
            // 默认停在"等待确认"：自动发布容易把不合适的图发出去，用户需要最后一道关。
            // 用户在设置里打开了"自动发布"时才直接发。
            run.status = AgentStatus.AWAITING_CONFIRM
            if (options.autoPublish && currentImageUrl.isNotBlank()) {
                return publish(run, options)
            }
            return run
        } catch (ce: CancellationException) {
            run.status = AgentStatus.CANCELLED
            cleanup(workDir)
            throw ce
        } catch (e: Exception) {
            Log.e(TAG, "Agent 执行失败", e)
            run.status = AgentStatus.FAILED
            run.error = e.message ?: e.javaClass.simpleName
            cleanup(workDir)
            return run
        }
    }

    /** 用户点了"就这么发"之后调用 */
    suspend fun publish(run: AgentRun, options: AgentOptions): AgentRun {
        val ctx = currentCtx ?: run {
            run.status = AgentStatus.FAILED
            run.error = "处理上下文已丢失，请重新处理"
            return run
        }
        val imageUrl = currentImageUrl
        if (imageUrl.isBlank()) {
            run.status = AgentStatus.FAILED
            run.error = "图片还没上传成功，无法发布"
            return run
        }

        run.status = AgentStatus.PUBLISHING
        val publishStep = AgentStepResult(
            tool = "publish",
            title = "发布作品",
            reason = "用户已确认",
            status = StepStatus.RUNNING
        )
        run.updateSteps(run.steps + publishStep)
        val index = run.steps.size - 1
        val started = System.currentTimeMillis()

        val publishTool = AgentTools.find("publish")!!
        val outcome = publishTool.run(
            ctx,
            mapOf(
                "image_url" to imageUrl,
                "thumbnail_url" to currentThumbUrl,
                "caption" to run.caption,
                "latitude" to currentLat,
                "longitude" to currentLng,
                "style" to (currentStyle?.label ?: ""),
                "width" to run.width,
                "height" to run.height
            )
        )
        val cost = System.currentTimeMillis() - started
        return when (outcome) {
            is ToolOutcome.Success -> {
                val postId = (outcome.data["post_id"] as? Number)?.toLong()
                run.postId = postId
                run.markStep(index) {
                    it.copy(
                        status = StepStatus.OK,
                        detail = outcome.note,
                        metrics = outcome.metrics,
                        durationMs = cost
                    )
                }
                run.status = AgentStatus.DONE
                run
            }

            is ToolOutcome.Failure -> {
                run.markStep(index) {
                    it.copy(status = StepStatus.FAILED, detail = outcome.message, durationMs = cost)
                }
                run.status = AgentStatus.FAILED
                run.error = outcome.message
                run
            }

            else -> {
                run.markStep(index) { it.copy(status = StepStatus.SKIPPED, durationMs = cost) }
                run.status = AgentStatus.FAILED
                run.error = "发布被跳过"
                run
            }
        }
    }

    /** 处理失败后重试出版本 */
    fun reset() {
        currentCtx = null
        currentImageUrl = ""
        currentThumbUrl = ""
    }

    // ==================== 内部 ====================

    private suspend fun buildPlan(
        stats: ImageStats,
        options: AgentOptions
    ): Pair<List<AgentPlanStep>, String> {
        val fallback = RulePlanner.planImageSteps(stats, options)

        // 先问后端 AI 规划器；未配置大模型时它会返回空 steps
        val remote = try {
            val resp = ApiClient.api.aiPlan(
                body = AiPlanRequest(
                    image_url = "",
                    intent = options.userIntent,
                    stats = stats.toMap(),
                    scene = "",
                    allowed_tools = AgentTools.ids()
                )
            )
            resp.steps.map {
                AgentPlanStep(
                    tool = it.tool,
                    args = it.args ?: emptyMap(),
                    reason = it.reason
                )
            } to resp.provider
        } catch (e: Exception) {
            Log.w(TAG, "远端规划不可用，使用规则规划：${e.message}")
            emptyList<AgentPlanStep>() to "local"
        }

        val sanitized = RulePlanner.sanitize(remote.first, fallback)
        val source = if (sanitized === fallback || remote.first.isEmpty()) "本地规则" else "LLM(${remote.second})"
        return sanitized to source
    }

    /** 图像处理之后的固定收尾步骤 */
    private fun buildTailSteps(options: AgentOptions): List<AgentPlanStep> {
        val tail = mutableListOf<AgentPlanStep>()
        if (options.upscale) {
            tail += AgentPlanStep(
                tool = "upscale",
                args = mapOf("scale" to 2),
                reason = "按需放大 2×，输出分辨率翻倍"
            )
        }
        if (options.caption) {
            tail += AgentPlanStep(
                tool = "caption",
                args = emptyMap(),
                reason = "结合画面与地点生成候选文案"
            )
        }
        if (options.upload) {
            tail += AgentPlanStep(
                tool = "upload",
                args = emptyMap(),
                reason = "上传成品图换取可被他人访问的 URL（本地 content:// 只有你自己能看到）"
            )
        }
        return tail
    }

    private fun applyToolData(outcome: ToolOutcome.Success, run: AgentRun) {
        val data = outcome.data
        data["caption"]?.let { run.caption = it.toString() }
        @Suppress("UNCHECKED_CAST")
        (data["candidates"] as? List<String>)?.let { run.candidates = it }
        data["url"]?.let {
            currentImageUrl = it.toString()
            run.uploadedUrl = it.toString()
        }
        data["thumbnail_url"]?.let {
            currentThumbUrl = it.toString()
            run.uploadedThumbUrl = it.toString()
        }
        data["width"]?.let { w -> (w as? Number)?.toInt()?.let { run.width = it } }
        data["height"]?.let { h -> (h as? Number)?.toInt()?.let { run.height = it } }
    }

    private fun titleOf(toolId: String): String =
        AgentTools.find(toolId)?.title ?: toolId

    private fun cleanup(workDir: File) {
        try {
            workDir.deleteRecursively()
        } catch (_: Exception) {
        }
    }

    private fun fmt(v: Float): String = String.format(java.util.Locale.US, "%.2f", v)
}