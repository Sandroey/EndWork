package com.example.mpfor200.agent

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.example.mpfor200.imaging.ImageAnalyzer
import com.example.mpfor200.imaging.ImageQuality
import com.example.mpfor200.imaging.ImageStats
import com.example.mpfor200.imaging.PhotoStyle
import com.example.mpfor200.imaging.Watermark
import com.example.mpfor200.server.AiAgentRunReportRequest
import com.example.mpfor200.server.AiPlanRequest
import com.example.mpfor200.server.ApiClient
import com.example.mpfor200.tools.UserManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Agent 编排器 —— 把"规划 → 执行 → 校验 → 反思"串起来。
 *
 * 分工：
 *   · **规划**：自定义配方 > 后端 LLM（/api/ai/plan）> 本地 [RulePlanner]
 *   · **执行**：调 [AgentTools] 里的确定性工具，逐步计时、记录指标、逐步留快照
 *   · **校验**：处理前后用同一套指标对比，并按"保真类 / 调色类"两种口径给结论
 *   · **反思**：单步失败可重试；整条流水线失败时回滚到最后一张好图并写断点
 *   · **人在回路**：处理完停在 AWAITING_CONFIRM，由用户确认后才发布
 *
 * 三个容易漏的工程点，这里都落实了：
 *   1. 回滚：每一步的成品落盘成 step_<n>.jpg，可退回任意一步；
 *   2. 断点续跑：中断/失败时写 checkpoint.json，下次从断点继续；
 *   3. 配方复用：满意的步骤序列可存下来，换张图直接套用（仍过工具安全兜底）。
 */
class AgentOrchestrator {

    companion object {
        private const val TAG = "AgentOrchestrator"
        private const val MAX_RETRY = 1
        private const val SOURCE_NAME = "source"
    }

    private var currentCtx: ToolContext? = null

    /** 上传结果；每次运行/续跑都要 [UploadUrls.reset]，否则会串上一张图的 URL */
    private val uploads = UploadUrls()
    private var currentLat: Double = 0.0
    private var currentLng: Double = 0.0
    private var currentStyle: PhotoStyle? = null
    private var currentOptions: AgentOptions = AgentOptions()
    private var currentPlan: List<AgentPlanStep> = emptyList()
    private var currentTail: List<AgentPlanStep> = emptyList()
    private var workDirRef: File? = null
    private var runStartedAtMs: Long = 0L
    private var reflectedInRun: Boolean = false

    /** run.steps 下标 → 该步处理后的中间图路径 */
    private val stepImages = mutableMapOf<Int, String>()

    /**
     * 跑完整条流水线。
     *
     * @param recipe 自定义配方；非空时跳过规划器，但仍过 [RulePlanner.sanitize]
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
        recipe: List<AgentPlanStep>? = null,
        recipeName: String = "",
        onProgress: (String) -> Unit = {}
    ): AgentRun {
        run.status = AgentStatus.RUNNING
        run.error = null
        run.rolledBackTo = -1
        run.checkpointPath = null
        run.snapshotPaths = emptyList()
        run.resumedFrom = -1
        // 先清掉上一次运行的残留（尤其是上传 URL）：这一张如果上传失败，
        // publish 不能拿上一张的地址去发帖。
        resetTransient()
        currentLat = latitude
        currentLng = longitude
        currentOptions = options
        currentStyle = options.style
        runStartedAtMs = System.currentTimeMillis()
        reflectedInRun = false

        val workDir = File(cacheDir, "agent/${run.id}").apply { mkdirs() }
        workDirRef = workDir

        try {
            // ---------- 0. 入口防 OOM 安全降采样 ----------
            // 32MP 原图直接进流水线会导致 original + current + 像素数组峰值超 250MB；
            // 先按 options.maxEdge 安全缩放，保证单步峰值内存可控。
            val safeMaxEdge = options.maxEdge.coerceIn(1024, 3072)
            val workingSource = withContext(Dispatchers.Default) {
                downscaleIfNeeded(source, safeMaxEdge)
            }

            // ---------- 1. 分析 ----------
            onProgress("分析画面")
            run.updateSteps(
                listOf(
                    AgentStepResult(
                        tool = "analyze",
                        title = "分析画面",
                        reason = "先量化亮度/对比度/噪声/清晰度，后面的每一步都依赖这些数字",
                        status = StepStatus.RUNNING
                    )
                )
            )
            val startedAt = System.currentTimeMillis()
            val stats = withContext(Dispatchers.Default) { ImageAnalyzer.analyze(workingSource) }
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
            val (imagePlan, plannerSource) = buildPlan(stats, options, recipe, recipeName)
            currentPlan = imagePlan
            val tail = buildTailSteps(options)
            currentTail = tail
            run.plannerSource = plannerSource
            run.recipeName = if (recipe != null) recipeName else ""

            val planStep = AgentStepResult(
                tool = "plan",
                title = "规划处理方案",
                reason = if (recipe != null) {
                    "套用自定义配方「${recipeName.ifBlank { "未命名" }}」，仍做安全过滤"
                } else {
                    "根据画面诊断结果选择处理步骤"
                },
                detail = imagePlan.mapIndexed { i, s -> "${i + 1}. ${s.tool}" }.joinToString("  "),
                metrics = "规划器 $plannerSource · ${imagePlan.size} 步",
                status = StepStatus.OK,
                durationMs = System.currentTimeMillis() - planStarted
            )

            run.updateSteps(buildStepTable(run.steps[0], planStep, imagePlan, tail, options.watermark))

            // ---------- 3. 执行 ----------
            val ctx = ToolContext(
                workDir = workDir,
                original = workingSource,
                current = workingSource.copy(Bitmap.Config.ARGB_8888, true),
                preferredStyle = options.style,
                locationName = locationName,
                exifNote = exif,
                maxEdge = safeMaxEdge
            )
            ctx.stats = stats
            currentCtx = ctx

            // 原图落盘：断点续跑要靠它重建上下文
            withContext(Dispatchers.Default) { ctx.saveIntermediate(workingSource, SOURCE_NAME) }

            val failure = executeBlocks(ctx, run, imagePlan, tail, options.watermark, workDir, onProgress)
            if (failure != null) {
                return failAndRollback(run, ctx, failure, workDir, locationName, latitude, longitude)
            }
            return finishRun(ctx, run, workingSource, options, cacheDir)
        } catch (ce: CancellationException) {
            // 用户主动取消：保留已完成的中间图与断点，方便"从断点继续"
            run.status = AgentStatus.CANCELLED
            writeCheckpoint(run, workDir, lastGoodImagePath(Int.MAX_VALUE), locationName, latitude, longitude)
            run.checkpointPath = AgentCheckpoint.fileIn(workDir).absolutePath
            throw ce
        } catch (e: Exception) {
            Log.e(TAG, "Agent 执行失败", e)
            run.status = AgentStatus.FAILED
            run.error = e.message ?: e.javaClass.simpleName
            // 非工具失败（OOM / 磁盘 / 意外异常）也留一个断点：
            // 界面上才有「从断点继续」，否则只能整条重来。
            if (run.steps.isNotEmpty() && File(workDir, "$SOURCE_NAME.jpg").isFile) {
                writeCheckpoint(run, workDir, lastGoodImagePath(Int.MAX_VALUE), locationName, latitude, longitude)
                run.checkpointPath = AgentCheckpoint.fileIn(workDir).absolutePath
            }
            return run
        }
    }

    // ==================== 断点续跑 ====================

    /**
     * 从断点继续。已完成的步骤不重跑，上游结果（文案/URL）也不丢。
     */
    suspend fun resume(
        checkpoint: AgentCheckpoint,
        run: AgentRun,
        cacheDir: File,
        onProgress: (String) -> Unit = {}
    ): AgentRun {
        val source = runCatching { BitmapFactory.decodeFile(checkpoint.sourcePath) }.getOrNull()
        val image = runCatching { BitmapFactory.decodeFile(checkpoint.imagePath) }.getOrNull()
        if (source == null || image == null) {
            run.status = AgentStatus.FAILED
            run.error = "断点已失效（中间图被清理了），需要重新处理"
            return run
        }

        val options = checkpoint.options
        val workDir = File(cacheDir, "agent/${checkpoint.runId}").apply { mkdirs() }
        workDirRef = workDir
        run.status = AgentStatus.RUNNING
        run.error = null
        run.rolledBackTo = -1
        run.resumedFrom = checkpoint.completed
        // 续跑同样要从干净的运行态开始，再按断点回填
        resetTransient()
        run.caption = checkpoint.caption
        run.uploadedUrl = checkpoint.uploadedUrl
        run.uploadedThumbUrl = checkpoint.uploadedThumbUrl
        run.width = checkpoint.width
        run.height = checkpoint.height
        run.recipeName = ""

        currentOptions = options
        currentPlan = checkpoint.plan
        currentTail = checkpoint.tail
        uploads.set(checkpoint.uploadedUrl, checkpoint.uploadedThumbUrl)
        currentLat = checkpoint.latitude
        currentLng = checkpoint.longitude
        currentStyle = options.style ?: checkpoint.styleLabel
            .takeIf { it.isNotBlank() }
            ?.let { PhotoStyle.fromLabel(it) }

        val steps = buildStepTable(
            // reason 留空：续跑时"上次已完成"只需要一行提示，别和下面的 detail 重复
            AgentStepResult("analyze", "分析画面", "", status = StepStatus.OK),
            AgentStepResult("plan", "规划处理方案", "", status = StepStatus.OK),
            checkpoint.plan,
            checkpoint.tail,
            options.watermark
        )
        run.updateSteps(
            steps.mapIndexed { index, step ->
                if (index < checkpoint.completed) {
                    step.copy(status = StepStatus.OK, detail = "（上次已完成，本次跳过）")
                } else {
                    step
                }
            }
        )

        val ctx = ToolContext(
            workDir = workDir,
            original = source,
            current = image.copy(Bitmap.Config.ARGB_8888, true),
            preferredStyle = options.style,
            locationName = checkpoint.locationName,
            maxEdge = options.maxEdge
        )
        ctx.stats = withContext(Dispatchers.Default) { ImageAnalyzer.analyze(image) }
        currentCtx = ctx
        stepImages.clear()
        if (checkpoint.completed > 0) stepImages[checkpoint.completed - 1] = checkpoint.imagePath

        val failure = executeBlocks(
            ctx, run, checkpoint.plan, checkpoint.tail, options.watermark, workDir, onProgress,
            skipBefore = checkpoint.completed
        )
        if (failure != null) {
            return failAndRollback(
                run, ctx, failure, workDir,
                checkpoint.locationName, checkpoint.latitude, checkpoint.longitude
            )
        }
        return finishRun(ctx, run, source, options, cacheDir)
    }

    // ==================== 回滚 ====================

    /**
     * 后台线程安全回滚（避免在主线程解码大图与重编码 JPEG 导致界面掉帧）。
     */
    suspend fun rollbackToAsync(run: AgentRun, index: Int): Boolean =
        withContext(Dispatchers.Default) { rollbackTo(run, index) }

    /**
     * 回滚到某一步之后的状态（index = run.steps 下标，-1 = 回到原图）。
     * 用于"这一步不满意，退回去重来"。
     */
    fun rollbackTo(run: AgentRun, index: Int): Boolean {
        val ctx = currentCtx ?: return false
        val bitmap = if (index < 0) {
            ctx.original.copy(Bitmap.Config.ARGB_8888, true)
        } else {
            stepImages[index]?.let { path ->
                runCatching { BitmapFactory.decodeFile(path) }.getOrNull()
            }
        } ?: return false

        val old = ctx.current
        ctx.current = bitmap
        if (old !== ctx.original && old !== bitmap) old.recycle()
        val stats = ImageAnalyzer.analyze(bitmap)
        ctx.stats = stats

        run.snapshotPaths = run.snapshotPaths.take(index + 1)
        run.steps = run.steps.mapIndexed { i, step ->
            when {
                i < index -> step
                i == index -> step.copy(status = StepStatus.OK, detail = "${step.detail}（已回滚到这一步）")
                else -> step.copy(status = StepStatus.SKIPPED, detail = "已回滚，未参与出片")
            }
        }
        val before = run.statsBefore
        if (before != null) {
            val delta = ImageQuality.compare(ctx.original, bitmap, before, stats)
            run.delta = delta
            run.verdict = run.evalMode?.let { ImageQuality.evaluate(delta, it) }
        }
        run.outputPath = runCatching {
            ctx.saveIntermediate(bitmap, "agent_${run.id}_rb_${index}_${System.currentTimeMillis()}")
        }.getOrNull() ?: run.outputPath
        run.status = AgentStatus.AWAITING_CONFIRM
        run.rolledBackTo = index
        run.error = null
        return true
    }

    // ==================== 发布 ====================

    /** 用户点了"就这么发"之后调用 */
    suspend fun publish(run: AgentRun, options: AgentOptions): AgentRun {
        val ctx = currentCtx ?: run {
            run.status = AgentStatus.FAILED
            run.error = "处理上下文已丢失，请重新处理"
            return run
        }
        val imageUrl = uploads.image.ifBlank { run.uploadedUrl }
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
                "thumbnail_url" to uploads.thumb,
                "caption" to run.caption,
                "latitude" to currentLat,
                "longitude" to currentLng,
                "style" to (currentStyle?.takeIf { it != PhotoStyle.ORIGINAL }?.label ?: ""),
                "width" to run.width,
                "height" to run.height
            )
        )
        val cost = System.currentTimeMillis() - started
        return when (outcome) {
            is ToolOutcome.Success -> {
                run.postId = (outcome.data["post_id"] as? Number)?.toLong()
                run.markStep(index) {
                    it.copy(
                        status = StepStatus.OK,
                        detail = outcome.note,
                        metrics = outcome.metrics,
                        durationMs = cost
                    )
                }
                run.status = AgentStatus.DONE
                run.checkpointPath?.let { runCatching { File(it).delete() } }
                run.checkpointPath = null
                reportRunAuditAsync(run, status = "success", postId = run.postId)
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

    fun reset() {
        currentCtx = null
        uploads.reset()
        stepImages.clear()
        currentPlan = emptyList()
        currentTail = emptyList()
    }

    /**
     * 清空"只属于上一次运行"的状态。
     * 调用点只有两个：run() 开头、resume() 开头——两处都必须先清零再回填。
     */
    private fun resetTransient() {
        uploads.reset()
        currentLat = 0.0
        currentLng = 0.0
        currentStyle = null
        stepImages.clear()
    }

    /** 运行目录清理（用户关掉时间线时调用；成品图 agent_<id>.jpg 不删） */
    fun dispose(runId: String, cacheDir: File) {
        runCatching { File(cacheDir, "agent/$runId").deleteRecursively() }
        stepImages.clear()
    }

    fun hasCheckpoint(run: AgentRun): Boolean = !run.checkpointPath.isNullOrBlank()

    /** 把这次运行的"图像处理步骤"抽成配方（不含文案/上传/发布/水印） */
    fun recipeSteps(run: AgentRun): List<AgentPlanStep> =
        run.steps
            .drop(2)
            .filter { it.status == StepStatus.OK }
            .filter { it.tool !in setOf("watermark", "caption", "upload", "publish", "chat") }
            .map { AgentPlanStep(tool = it.tool, args = emptyMap(), reason = it.reason) }

    /** 从缓存目录读断点（App 重启后也能找回） */
    fun findCheckpoint(cacheDir: File, runId: String): AgentCheckpoint? =
        AgentCheckpoint.readFrom(AgentCheckpoint.fileIn(File(cacheDir, "agent/$runId")))

    // ==================== 内部：步骤表 / 执行 ====================

    private fun buildStepTable(
        analyze: AgentStepResult,
        plan: AgentStepResult,
        imagePlan: List<AgentPlanStep>,
        tail: List<AgentPlanStep>,
        watermark: Boolean
    ): List<AgentStepResult> {
        val list = mutableListOf<AgentStepResult>()
        list += analyze
        list += plan
        list += imagePlan.map { AgentStepResult(tool = it.tool, title = titleOf(it.tool), reason = it.reason) }
        if (watermark) {
            list += AgentStepResult(
                tool = "watermark",
                title = "压水印",
                reason = "发布前压制署名水印（右下角，随图幅等比）"
            )
        }
        list += tail.map { AgentStepResult(tool = it.tool, title = titleOf(it.tool), reason = it.reason) }
        return list
    }

    private data class Failure(val runStepIndex: Int, val toolTitle: String, val message: String)

    /**
     * 顺序执行 [imagePlan] →（水印）→ [tail]。
     * 每完成一步落一张 step_<runStepIndex>.jpg 供回滚。
     */
    private suspend fun executeBlocks(
        ctx: ToolContext,
        run: AgentRun,
        imagePlan: List<AgentPlanStep>,
        tail: List<AgentPlanStep>,
        watermark: Boolean,
        workDir: File,
        onProgress: (String) -> Unit,
        skipBefore: Int = 0
    ): Failure? {
        val blocks = buildList {
            add(imagePlan to 2)
            if (watermark) add(listOf(watermarkSpec()) to (2 + imagePlan.size))
            add(tail to (2 + imagePlan.size + if (watermark) 1 else 0))
        }

        for ((specs, offset) in blocks) {
            for ((i, spec) in specs.withIndex()) {
                val index = offset + i
                if (index < skipBefore) continue

                if (spec.tool == "watermark") {
                    onProgress("压水印")
                    run.markStep(index) { it.copy(status = StepStatus.RUNNING) }
                    val started = System.currentTimeMillis()
                    val note = applyWatermark(ctx, run)
                    if (note == null) return Failure(index, "压水印", "水印绘制失败")
                    run.markStep(index) {
                        it.copy(
                            status = StepStatus.OK,
                            detail = note,
                            durationMs = System.currentTimeMillis() - started
                        )
                    }
                    snapshot(ctx, run, index)
                    continue
                }

                val tool = AgentTools.find(spec.tool)
                if (tool == null) {
                    run.markStep(index) { it.copy(status = StepStatus.SKIPPED, detail = "未知工具 ${spec.tool}") }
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

                val result = outcome
                val cost = System.currentTimeMillis() - stepStart
                when (result) {
                    is ToolOutcome.Success -> {
                        var finalResult = result
                        var reflectionTag = ""
                        val newImage = result.newImage
                        if (newImage != null && newImage !== ctx.current) {
                            val prevStats = ctx.stats
                            val newStats = withContext(Dispatchers.Default) { ImageAnalyzer.analyze(newImage) }
                            val degraded = prevStats != null &&
                                spec.tool in REFLECTABLE_TOOLS &&
                                (
                                    newStats.qualityScore < prevStats.qualityScore - 4 ||
                                        (spec.tool != "denoise" && newStats.noise > prevStats.noise + 0.015f)
                                    )
                            if (degraded && prevStats != null) {
                                reflectedInRun = true
                                // 触发最小反思自修正闭环：保留原 ctx.current，按降幅参数重跑一次
                                val dampened = dampenArgs(spec.tool, spec.args, prevStats)
                                val retryOutcome = runCatching {
                                    withContext(Dispatchers.Default) { tool.run(ctx, dampened) }
                                }.getOrNull() as? ToolOutcome.Success
                                val retryBmp = retryOutcome?.newImage
                                if (retryBmp != null && retryBmp !== ctx.current) {
                                    val retryStats = withContext(Dispatchers.Default) { ImageAnalyzer.analyze(retryBmp) }
                                    if (retryStats.qualityScore >= prevStats.qualityScore - 2 ||
                                        retryStats.qualityScore > newStats.qualityScore
                                    ) {
                                        newImage.recycle()
                                        val old = ctx.current
                                        if (old !== ctx.original) old.recycle()
                                        ctx.current = retryBmp
                                        ctx.stats = retryStats
                                        snapshot(ctx, run, index)
                                        finalResult = retryOutcome
                                        reflectionTag = "触发反思自修正：降幅重跑（质量 ${prevStats.qualityScore}→${retryStats.qualityScore}）"
                                    } else {
                                        // 降幅后仍劣化：自动撤销该步，回退至本步前画面
                                        newImage.recycle()
                                        retryBmp.recycle()
                                        reflectionTag = "触发反思自修正：检测到画质回退，已自动撤销该步"
                                    }
                                } else {
                                    newImage.recycle()
                                    reflectionTag = "触发反思自修正：检测到画质回退，已自动撤销该步"
                                }
                            } else {
                                val old = ctx.current
                                if (old !== ctx.original) old.recycle()
                                ctx.current = newImage
                                ctx.stats = newStats
                                snapshot(ctx, run, index)
                            }
                        }
                        applyToolData(finalResult, run)
                        val detail = buildString {
                            append(finalResult.note)
                            if (finalResult.metrics.isNotBlank()) {
                                if (isNotEmpty()) append("  ·  ")
                                append(finalResult.metrics)
                            }
                            if (reflectionTag.isNotBlank()) {
                                if (isNotEmpty()) append("\n")
                                append(reflectionTag)
                            }
                        }
                        run.markStep(index) {
                            it.copy(
                                status = StepStatus.OK,
                                detail = detail,
                                metrics = finalResult.metrics,
                                durationMs = cost
                            )
                        }
                    }

                    is ToolOutcome.Skip -> run.markStep(index) {
                        it.copy(status = StepStatus.SKIPPED, detail = result.reason, durationMs = cost)
                    }

                    is ToolOutcome.Failure -> return Failure(index, tool.title, result.message)
                }
            }
        }
        return null
    }

    private fun snapshot(ctx: ToolContext, run: AgentRun, index: Int) {
        val path = runCatching { ctx.saveIntermediate(ctx.current, "step_$index") }.getOrNull() ?: return
        stepImages[index] = path
        val list = run.snapshotPaths.toMutableList()
        while (list.size <= index) list += ""
        list[index] = path
        run.snapshotPaths = list
    }

    private fun applyWatermark(ctx: ToolContext, run: AgentRun): String? = runCatching {
        val options = currentOptions
        val text = options.watermarkText.ifBlank { "留白  NEGATIVE SPACE" }
        val exifLine = Watermark.exifLine(ctx.exifNote)
        val date = SimpleDateFormat("yyyy.MM.dd", Locale.CHINA).format(Date())
        val sub = exifLine.ifBlank { Watermark.captionLine(ctx.locationName, date) }
        val marked = Watermark.apply(ctx.current, Watermark.Style(text = text, subText = sub))
        val old = ctx.current
        ctx.current = marked
        if (old !== ctx.original) old.recycle()
        run.width = marked.width
        run.height = marked.height
        "右下角「$text」" + if (sub.isNotBlank()) " · $sub" else ""
    }.getOrNull()

    /** 失败：回滚到最后一张好图 + 写断点 */
    private fun failAndRollback(
        run: AgentRun,
        ctx: ToolContext,
        failure: Failure,
        workDir: File,
        locationName: String,
        latitude: Double,
        longitude: Double
    ): AgentRun {
        val lastGood = stepImages.keys.filter { it < failure.runStepIndex }.maxOrNull()
        val restored = lastGood?.let { stepImages[it] }
            ?.let { runCatching { BitmapFactory.decodeFile(it) }.getOrNull() }
        if (restored != null) {
            val old = ctx.current
            ctx.current = restored
            if (old !== ctx.original && old !== restored) old.recycle()
            ctx.stats = ImageAnalyzer.analyze(restored)
        }

        run.steps = run.steps.mapIndexed { i, step ->
            when {
                i == failure.runStepIndex -> step.copy(status = StepStatus.FAILED, detail = failure.message)
                i > failure.runStepIndex -> step.copy(status = StepStatus.SKIPPED, detail = "因上一步失败已跳过")
                else -> step
            }
        }
        run.status = AgentStatus.FAILED
        run.error = "${failure.toolTitle}失败：${failure.message}"
        run.rolledBackTo = lastGood ?: -1
        run.outputPath = if (restored != null) {
            runCatching { ctx.saveIntermediate(restored, "agent_${run.id}_rollback") }.getOrNull()
        } else {
            run.outputPath
        }

        writeCheckpoint(run, workDir, lastGoodImagePath(failure.runStepIndex), locationName, latitude, longitude)
        run.checkpointPath = AgentCheckpoint.fileIn(workDir).absolutePath
        Log.w(TAG, "流水线在 ${failure.toolTitle} 失败，回滚到 ${run.rolledBackTo}")
        return run
    }

    /** 小于 beforeIndex 的最大快照路径；没有就返回原图 */
    private fun lastGoodImagePath(beforeIndex: Int): String {
        val key = stepImages.keys.filter { it < beforeIndex }.maxOrNull()
        return key?.let { stepImages[it] }
            ?: workDirRef?.let { File(it, "$SOURCE_NAME.jpg").absolutePath }
            ?: ""
    }

    private fun writeCheckpoint(
        run: AgentRun,
        workDir: File,
        imagePath: String,
        locationName: String,
        latitude: Double,
        longitude: Double
    ) {
        runCatching {
            val checkpoint = AgentCheckpoint(
                runId = run.id,
                createdAt = System.currentTimeMillis(),
                sourcePath = File(workDir, "$SOURCE_NAME.jpg").absolutePath,
                imagePath = imagePath,
                // 已完成到第几步：只看第一个未终结的步骤，
                // 失败点之后被标成 SKIPPED 的步骤不算"已完成"（否则续跑会跳过失败步）
                completed = AgentProgress.completedCount(run.steps),
                plan = currentPlan,
                tail = currentTail,
                options = currentOptions,
                caption = run.caption,
                uploadedUrl = run.uploadedUrl,
                uploadedThumbUrl = run.uploadedThumbUrl,
                width = run.width,
                height = run.height,
                locationName = locationName,
                latitude = latitude,
                longitude = longitude,
                styleLabel = currentStyle?.label ?: ""
            )
            checkpoint.writeTo(AgentCheckpoint.fileIn(workDir))
        }.onFailure { Log.w(TAG, "写断点失败", it) }
    }

    /** 收尾：落盘 → 评估（保真/调色两种口径）→ 停在人工确认 */
    private suspend fun finishRun(
        ctx: ToolContext,
        run: AgentRun,
        source: Bitmap,
        options: AgentOptions,
        cacheDir: File
    ): AgentRun {
        val finalBitmap = ctx.current
        run.width = finalBitmap.width
        run.height = finalBitmap.height
        val outFile = withContext(Dispatchers.Default) {
            val f = File(cacheDir, "agent_${run.id}.jpg")
            f.outputStream().use { out -> finalBitmap.compress(Bitmap.CompressFormat.JPEG, 94, out) }
            f
        }
        run.outputPath = outFile.absolutePath

        val statsAfter = withContext(Dispatchers.Default) { ImageAnalyzer.analyze(finalBitmap) }
        run.statsAfter = statsAfter
        val before = run.statsBefore ?: statsAfter
        val delta = withContext(Dispatchers.Default) {
            ImageQuality.compare(source, finalBitmap, before, statsAfter)
        }
        run.delta = delta

        val graded = currentPlan.any { it.tool == "apply_filter" || it.tool == "match_style" }
        val mode = ImageQuality.modeOf(graded)
        run.evalMode = mode
        val verdict = ImageQuality.evaluate(delta, mode)
        run.verdict = verdict
        if (!verdict.passed && mode == ImageQuality.EvalMode.FIDELITY) {
            markPlanNote(run, "⚠ ${verdict.title}：${verdict.detail}")
        } else if (verdict.passed) {
            markPlanNote(run, "✓ ${verdict.title}：${verdict.detail}")
        }

        val elapsed = (System.currentTimeMillis() - runStartedAtMs).coerceAtLeast(0L)
        com.example.mpfor200.tools.PerfTelemetry.recordAgentRun(
            com.example.mpfor200.tools.PerfTelemetry.AgentTraceSnapshot(
                runId = run.id,
                plannerSource = run.plannerSource.ifBlank { "rule" },
                totalMs = elapsed,
                qualityBefore = run.statsBefore?.qualityScore ?: 0,
                qualityAfter = run.statsAfter?.qualityScore ?: 0,
                reflected = reflectedInRun,
                steps = run.steps.map { s ->
                    com.example.mpfor200.tools.PerfTelemetry.AgentStepTrace(
                        title = s.title,
                        durationMs = s.durationMs,
                        status = s.status.name.lowercase()
                    )
                }
            )
        )
        run.status = AgentStatus.AWAITING_CONFIRM
        if (options.autoPublish && uploads.hasImage) {
            return publish(run, options)
        }
        reportRunAuditAsync(run, status = "success", postId = run.postId)
        return run
    }

    private val REFLECTABLE_TOOLS = setOf("auto_exposure", "clahe", "sharpen", "denoise")

    private fun downscaleIfNeeded(src: Bitmap, maxEdge: Int): Bitmap {
        val longEdge = maxOf(src.width, src.height)
        if (longEdge <= maxEdge) return src
        val scale = maxEdge.toFloat() / longEdge.toFloat()
        val w = (src.width * scale).toInt().coerceAtLeast(1)
        val h = (src.height * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(src, w, h, true)
    }

    private fun dampenArgs(toolId: String, args: Map<String, Any>, prev: ImageStats): Map<String, Any> {
        val next = args.toMutableMap()
        when (toolId) {
            "auto_exposure" -> {
                val orig = (args["target_luma"] as? Number)?.toFloat() ?: 0.45f
                next["target_luma"] = (prev.meanLuma + (orig - prev.meanLuma) * 0.5f).coerceIn(0.32f, 0.58f)
            }
            "clahe" -> {
                val orig = (args["strength"] as? Number)?.toFloat() ?: 0.35f
                next["strength"] = (orig * 0.5f).coerceAtLeast(0.12f)
            }
            "sharpen" -> {
                val orig = (args["amount"] as? Number)?.toFloat() ?: 0.6f
                next["amount"] = (orig * 0.5f).coerceAtLeast(0.25f)
            }
            "denoise" -> {
                val orig = (args["level"] as? Number)?.toInt() ?: 2
                next["level"] = (orig - 1).coerceAtLeast(1)
            }
        }
        return next
    }

    private suspend fun reportRunAuditAsync(run: AgentRun, status: String, postId: Long? = null) {
        if (!UserManager.isLoggedIn) return
        val elapsed = (System.currentTimeMillis() - runStartedAtMs).coerceAtLeast(0L).toInt()
        val stepMaps = run.steps.map { s ->
            mapOf<String, Any>(
                "tool" to s.tool,
                "title" to s.title,
                "status" to s.status.name.lowercase(),
                "duration_ms" to s.durationMs,
                "detail" to s.detail.take(120)
            )
        }
        runCatching {
            withContext(Dispatchers.IO) {
                ApiClient.api.reportAgentRun(
                    body = AiAgentRunReportRequest(
                        run_id = run.id,
                        planner_source = run.plannerSource.ifBlank { "rule" },
                        input_url = run.uploadedUrl,
                        output_url = run.uploadedUrl,
                        post_id = postId,
                        status = status,
                        error_msg = run.error.orEmpty().take(500),
                        duration_ms = elapsed,
                        quality_before = run.statsBefore?.qualityScore ?: 0,
                        quality_after = run.statsAfter?.qualityScore ?: 0,
                        reflected = reflectedInRun,
                        steps = stepMaps
                    )
                )
            }
        }.onFailure { Log.d(TAG, "Agent 审计回传跳过: ${it.message}") }
    }

    private fun markPlanNote(run: AgentRun, note: String) {
        if (run.steps.size < 2) return
        run.markStep(1) { it.copy(detail = "${it.detail}\n$note") }
    }

    // ==================== 内部：规划 ====================

    private suspend fun buildPlan(
        stats: ImageStats,
        options: AgentOptions,
        recipe: List<AgentPlanStep>?,
        recipeName: String
    ): Pair<List<AgentPlanStep>, String> {
        val fallback = RulePlanner.planImageSteps(stats, options)

        // 1) 自定义配方优先
        if (!recipe.isNullOrEmpty()) {
            val safe = RulePlanner.sanitize(recipe, fallback)
            return safe to if (recipeName.isNotBlank()) "配方「$recipeName」" else "自定义配方"
        }

        // 2) 后端 LLM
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
                AgentPlanStep(tool = it.tool, args = it.args ?: emptyMap(), reason = it.reason)
            } to resp.provider
        } catch (e: Exception) {
            Log.w(TAG, "远端规划不可用，使用规则规划：${e.message}")
            emptyList<AgentPlanStep>() to "local"
        }

        // 3) 规则兜底 + 安全过滤
        val sanitized = RulePlanner.sanitize(remote.first, fallback)
        val source = if (sanitized === fallback || remote.first.isEmpty()) "本地规则" else "LLM(${remote.second})"
        return sanitized to source
    }

    private fun watermarkSpec(): AgentPlanStep = AgentPlanStep(
        tool = "watermark",
        args = emptyMap(),
        reason = "发布前压制署名水印（右下角，随图幅等比）"
    )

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
        val newUrl = data["url"]?.toString()
        val newThumb = data["thumbnail_url"]?.toString()
        if (newUrl != null || newThumb != null) {
            uploads.set(newUrl ?: uploads.image, newThumb ?: uploads.thumb)
            newUrl?.let { run.uploadedUrl = it }
            newThumb?.let { run.uploadedThumbUrl = it }
        }
        data["width"]?.let { w -> (w as? Number)?.toInt()?.let { run.width = it } }
        data["height"]?.let { h -> (h as? Number)?.toInt()?.let { run.height = it } }
    }

    private fun titleOf(toolId: String): String =
        AgentTools.find(toolId)?.title ?: toolId

    private fun fmt(v: Float): String = String.format(Locale.US, "%.2f", v)
}