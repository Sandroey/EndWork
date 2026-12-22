package com.example.mpfor200.agent

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.example.mpfor200.imaging.CameraLook
import com.example.mpfor200.imaging.CameraPrompts
import com.example.mpfor200.imaging.ImageAnalyzer
import com.example.mpfor200.imaging.ImageIo
import com.example.mpfor200.imaging.ImageQuality
import com.example.mpfor200.imaging.ImageStats
import com.example.mpfor200.imaging.PhotoStyle
import com.example.mpfor200.imaging.Upscaler
import com.example.mpfor200.imaging.Watermark
import com.example.mpfor200.server.AiAgentRunReportRequest
import com.example.mpfor200.server.AiPlanRequest
import com.example.mpfor200.server.AiSuperResRequest
import com.example.mpfor200.server.ApiClient
import com.example.mpfor200.server.CameraEditRequest
import com.example.mpfor200.tools.UserManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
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
    private var currentWatermarkSlot: Boolean = false
    private var currentWatermarkEnabled: Boolean = false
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
        currentWatermarkSlot = options.watermark
        currentWatermarkEnabled = options.watermark
        run.upscaleTier = options.defaultUpscaleTier.ifBlank { if (options.upscale) "32MP" else "12MP" }
        run.selectedLookId = ""
        run.selectedLookLabel = ""
        run.filterReason = ""
        run.filterTweakPrompt = ""
        run.jimengPrompt = ""
        run.caption = ""
        run.candidates = emptyList()
        run.postId = null
        run.savedOnly = false
        run.savedUri = null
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
            val (rawImagePlan, plannerSource) = buildPlan(stats, options, recipe, recipeName)
            val imagePlan = normalizeImagePlan(rawImagePlan, options)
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
        currentWatermarkSlot = options.watermark
        currentWatermarkEnabled = options.watermark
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

    /**
     * 非破坏性步骤重跑：选择任意一步（index >= 2）并传入新参数（如换滤镜 look_id、切超分 32MP/50MP/200MP/12MP、
     * 调整降噪/锐化/曝光强度或开关水印），恢复该步之前的画面，重新执行该步及之后的所有步骤，
     * 后续步骤完整保留、不会消失。
     */
    suspend fun rerunFromStep(
        run: AgentRun,
        stepIndex: Int,
        overrideArgs: Map<String, Any> = emptyMap(),
        cacheDir: File,
        onProgress: (String) -> Unit = {}
    ): Boolean {
        val ctx = currentCtx ?: return false
        val workDir = workDirRef ?: File(cacheDir, "agent/${run.id}").apply { mkdirs() }
        if (stepIndex !in 2 until run.steps.size) return false

        // 1. 恢复 stepIndex 之前最近一张有效中间图（或原图）
        val prevBitmap = withContext(Dispatchers.Default) {
            val prevKey = stepImages.keys.filter { it < stepIndex }.maxOrNull()
            val decoded = prevKey?.let { stepImages[it] }
                ?.let { path -> runCatching { BitmapFactory.decodeFile(path) }.getOrNull() }
            decoded ?: ctx.original.copy(Bitmap.Config.ARGB_8888, true)
        }
        val old = ctx.current
        ctx.current = prevBitmap
        if (old !== ctx.original && old !== prevBitmap) old.recycle()
        ctx.stats = withContext(Dispatchers.Default) { ImageAnalyzer.analyze(prevBitmap) }

        // 2. 更新目标步骤参数（仅修改这一步，保留其余全部步骤）
        val planEnd = 2 + currentPlan.size
        val watermarkIdx = if (currentWatermarkSlot) planEnd else -1
        val tailStart = planEnd + if (currentWatermarkSlot) 1 else 0

        when {
            stepIndex in 2 until planEnd -> {
                val planPos = stepIndex - 2
                val updated = currentPlan.toMutableList()
                val existing = updated[planPos]
                val mergedArgs = existing.args.toMutableMap()
                mergedArgs.putAll(overrideArgs)
                // 滤镜换款处理：
                // 1) 点「AI 重选」时清除已锁定 look_id，重新让 DeepSeek 推荐；
                // 2) 切到「原图」时清空微调提示词，保证即梦仅做画质精修；
                // 3) 切到其他滤镜时沿用已有的画面微调提示词。
                if (existing.tool == "auto_filter") {
                    if (overrideArgs["re_recommend"] == true) {
                        mergedArgs.remove("look_id")
                        mergedArgs.remove("tweak_prompt")
                    } else if ("look_id" in overrideArgs) {
                        mergedArgs.remove("re_recommend")
                        val targetLook = (overrideArgs["look_id"] as? String)?.trim().orEmpty()
                        if (targetLook == CameraLook.original.id) {
                            mergedArgs["tweak_prompt"] = ""
                        } else if ("tweak_prompt" !in overrideArgs && run.filterTweakPrompt.isNotBlank()) {
                            mergedArgs["tweak_prompt"] = run.filterTweakPrompt
                        }
                    }
                }
                if (existing.tool == "upscale") {
                    (overrideArgs["tier"] as? String)?.uppercase()?.let { run.upscaleTier = it }
                }
                // 取消跳过标记（若用户切回了实际强度）
                if ("skip" !in overrideArgs && overrideArgs.isNotEmpty()) {
                    mergedArgs.remove("skip")
                }
                updated[planPos] = existing.copy(args = mergedArgs)
                currentPlan = updated
            }
            stepIndex == watermarkIdx -> {
                val enabled = overrideArgs["enabled"] as? Boolean ?: !currentWatermarkEnabled
                currentWatermarkEnabled = enabled
            }
            stepIndex >= tailStart && (stepIndex - tailStart) in currentTail.indices -> {
                val tailPos = stepIndex - tailStart
                val updated = currentTail.toMutableList()
                val existing = updated[tailPos]
                val mergedArgs = existing.args.toMutableMap()
                mergedArgs.putAll(overrideArgs)
                if ("skip" !in overrideArgs && overrideArgs.isNotEmpty()) {
                    mergedArgs.remove("skip")
                }
                updated[tailPos] = existing.copy(args = mergedArgs)
                currentTail = updated
                if (existing.tool == "upscale") {
                    if (currentOptions.deferCloudCommit) {
                        mergedArgs["defer_upscale"] = true
                        updated[tailPos] = existing.copy(args = mergedArgs)
                        currentTail = updated
                    }
                    (overrideArgs["tier"] as? String)?.uppercase()?.let { run.upscaleTier = it }
                }
            }
            else -> return false
        }

        // 3. 清理 stepIndex 及之后的旧快照，重置状态为 PENDING，再从 stepIndex 起完整续跑后续所有步骤
        stepImages.keys.filter { it >= stepIndex }.forEach { stepImages.remove(it) }
        run.snapshotPaths = run.snapshotPaths.take(stepIndex)
        run.steps = run.steps.mapIndexed { i, step ->
            if (i >= stepIndex) step.copy(status = StepStatus.PENDING, detail = "", metrics = "", durationMs = 0L)
            else step
        }
        run.status = AgentStatus.RUNNING
        run.error = null
        run.rolledBackTo = stepIndex

        val failure = executeBlocks(
            ctx = ctx,
            run = run,
            imagePlan = currentPlan,
            tail = currentTail,
            watermark = currentWatermarkSlot,
            workDir = workDir,
            onProgress = onProgress,
            skipBefore = stepIndex,
            watermarkActive = currentWatermarkEnabled
        )
        if (failure != null) {
            failAndRollback(run, ctx, failure, workDir, ctx.locationName, currentLat, currentLng)
            return false
        }
        finishRun(ctx, run, ctx.original, currentOptions, cacheDir)
        return true
    }

    /**
     * 确认保存 / 确认发布后的最终云端提交管线：
     *  1. 将【照片原图】+【预设提示词与 DeepSeek 微调提示词的整合文本】一并交给即梦处理；
     *  2. 若选择了 50MP/200MP 超分则上传执行云端超分（或补 32MP 端侧超分与水印）；
     *  3. 写入系统相册（保存不发布 & 发布作品都会落本地相册）；
     *  4. 仅当 publishToCommunity=true 时上传成品并发布到社区。
     * 所有上传即梦与发帖网络请求一律在用户确认之后执行。
     */
    suspend fun commit(
        run: AgentRun,
        options: AgentOptions,
        publishToCommunity: Boolean,
        cacheDir: File,
        saveToGallery: suspend (Bitmap, Map<String, String>) -> String?,
        saveJpegBytesToGallery: (suspend (ByteArray, String) -> String?)? = null
    ): AgentRun {
        val ctx = currentCtx ?: run {
            run.status = AgentStatus.FAILED
            run.error = "处理上下文已丢失，请重新拍摄"
            return run
        }
        run.status = AgentStatus.PUBLISHING
        run.error = null
        run.savedOnly = !publishToCommunity

        var workingBitmap: Bitmap = ctx.current
        var ownsWorking = false
        var uploadedJimengUrl = ""
        var uploadedJimengThumb = ""
        var directSuperResBytes: ByteArray? = null
        var directSuperResWidth = 0
        var directSuperResHeight = 0

        try {
            // ---------- 1. 将原图 + 整合后的滤镜提示词交给即梦精修 ----------
            val chosenLook = CameraLook.at(run.selectedLookId.ifBlank { CameraLook.original.id })
            val finalPrompt = run.jimengPrompt.ifBlank {
                CameraPrompts.combine(chosenLook, run.filterTweakPrompt)
            }
            run.jimengPrompt = finalPrompt
            val jimengStepIdx = appendRunningStep(
                run,
                tool = "jimeng_polish",
                title = "即梦精修",
                reason = "将原图与「${chosenLook.label}」整合提示词提交即梦处理"
            )
            val jimengStart = System.currentTimeMillis()
            val jimengOutcome = runCatching {
                withContext(Dispatchers.IO) {
                    val origBytes = ImageIo.compressToJpeg(ctx.original, maxEdge = 3072, quality = 96)
                    val part = MultipartBody.Part.createFormData(
                        "file",
                        "ai_orig_${run.id}.jpg",
                        origBytes.toRequestBody("image/jpeg".toMediaType())
                    )
                    val uploaded = ApiClient.api.uploadImage(file = part)
                    check(uploaded.url.isNotBlank()) { "原图上传返回空 URL" }
                    val edited = ApiClient.api.editCameraPhoto(CameraEditRequest(uploaded.url, finalPrompt))
                    check(edited.output_url.isNotBlank()) { "即梦未返回成品链接" }
                    val outBytes = checkNotNull(ApiClient.downloadBytes(ApiClient.resolveImageUrl(edited.output_url))) {
                        "即梦成品下载失败"
                    }
                    val bmp = BitmapFactory.decodeByteArray(outBytes, 0, outBytes.size)
                        ?: throw IllegalStateException("即梦成品解码失败")
                    Triple(bmp, edited.output_url, edited.output_url)
                }
            }
            val jimengCost = System.currentTimeMillis() - jimengStart
            val jimengTriple = jimengOutcome.getOrNull()
            if (jimengTriple != null) {
                workingBitmap = jimengTriple.first
                ownsWorking = true
                uploadedJimengUrl = jimengTriple.second
                uploadedJimengThumb = jimengTriple.third
                run.markStep(jimengStepIdx) {
                    it.copy(
                        status = StepStatus.OK,
                        detail = "即梦「${chosenLook.label}」精修完成",
                        metrics = "${workingBitmap.width}×${workingBitmap.height}",
                        durationMs = jimengCost
                    )
                }
            } else {
                val err = jimengOutcome.exceptionOrNull()
                if (err is CancellationException) throw err
                Log.w(TAG, "即梦精修降级，保留本地成品：${err?.message}")
                run.markStep(jimengStepIdx) {
                    it.copy(
                        status = StepStatus.SKIPPED,
                        detail = "即梦暂不可用，已保留本地成品",
                        durationMs = jimengCost
                    )
                }
            }

            // ---------- 2. 延迟超分（50MP/200MP 云端精确超分；32MP 端侧条带超分；12MP 还原即梦缩放损失）与水印 ----------
            val tier = run.upscaleTier.uppercase()
            var needLocalFallback32 = false
            if (tier == "50MP" || tier == "200MP") {
                val targetMp = if (tier == "50MP") 50 else 200
                val srIdx = appendRunningStep(
                    run,
                    tool = "cloud_superres",
                    title = "$tier 云端超分",
                    reason = "按所选 $tier 档位执行后端精确超分放大"
                )
                val srStart = System.currentTimeMillis()
                val srResult = runCatching {
                    withContext(Dispatchers.IO) {
                        val srcUrl = if (uploadedJimengUrl.isNotBlank()) {
                            uploadedJimengUrl
                        } else {
                            val bytes = ImageIo.compressToJpeg(workingBitmap, maxEdge = 4096, quality = 95)
                            val part = MultipartBody.Part.createFormData(
                                "file",
                                "ai_sr_${run.id}.jpg",
                                bytes.toRequestBody("image/jpeg".toMediaType())
                            )
                            ApiClient.api.uploadImage(file = part).url
                        }
                        check(srcUrl.isNotBlank()) { "超分底图上传失败" }
                        val submitted = ApiClient.api.aiSuperResSubmit(
                            body = AiSuperResRequest(
                                image_urls = listOf(srcUrl),
                                target_mp = targetMp,
                                robust = false,
                                quality = 94,
                                exact_target_mp = true,
                                skip_polish = true
                            )
                        )
                        var status = submitted
                        var polls = 0
                        while (status.status !in setOf("done", "failed") && polls < 180) {
                            delay(1000L)
                            polls++
                            status = ApiClient.api.aiSuperResJob(submitted.job_id)
                        }
                        val res = status.result
                        check(status.status == "done" && res != null && res.output_url.isNotBlank()) {
                            status.error.ifBlank { "云端超分超时" }
                        }
                        val srBytes = checkNotNull(ApiClient.downloadBytes(ApiClient.resolveImageUrl(res.output_url))) {
                            "云端超分成品下载失败"
                        }
                        Pair(srBytes, res)
                    }
                }
                val srCost = System.currentTimeMillis() - srStart
                val srPair = srResult.getOrNull()
                if (srPair != null) {
                    val (srBytes, res) = srPair
                    directSuperResBytes = srBytes
                    directSuperResWidth = res.width
                    directSuperResHeight = res.height
                    uploadedJimengUrl = res.output_url
                    uploadedJimengThumb = res.thumbnail_url
                    // 50MP/200MP 禁止全尺寸解码成 Bitmap（200MP 解码需 800MB 会直接 OOM），只解码轻量预览图用于界面展示
                    val previewBmp = withContext(Dispatchers.IO) {
                        val tmp = File(cacheDir, "agent_${run.id}_sr_raw.jpg")
                        tmp.writeBytes(srBytes)
                        val sampled = ImageIo.decodeSampled(tmp.absolutePath, maxEdge = 2560)
                        runCatching { tmp.delete() }
                        sampled
                    }
                    if (previewBmp != null) {
                        if (ownsWorking && workingBitmap !== ctx.current && !workingBitmap.isRecycled) {
                            workingBitmap.recycle()
                        }
                        workingBitmap = previewBmp
                        ownsWorking = true
                    }
                    val mpText = if (res.megapixels > 0) "${res.megapixels}MP" else tier
                    run.markStep(srIdx) {
                        it.copy(
                            status = StepStatus.OK,
                            detail = "$tier 云端超分完成（$mpText）",
                            metrics = "${res.width}×${res.height}",
                            durationMs = srCost
                        )
                    }
                } else {
                    val err = srResult.exceptionOrNull()
                    if (err is CancellationException) throw err
                    Log.w(TAG, "$tier 云端超分失败，降级为本地 32MP 条带超分：${err?.message}")
                    needLocalFallback32 = true
                    run.markStep(srIdx) {
                        it.copy(status = StepStatus.SKIPPED, detail = "$tier 云端超分不可用，自动降级为 32MP 本地超分", durationMs = srCost)
                    }
                }
            }

            // 32MP 端侧条带超分（或 50/200MP 失败兜底），以及 12MP 下还原即梦 ~4.7MP 输出至完整 12.6MP
            val curPixels = workingBitmap.width.toLong() * workingBitmap.height.toLong()
            val desiredLocalMp: Float? = when {
                directSuperResBytes != null -> null
                (tier == "32MP" || needLocalFallback32) && curPixels < 28_000_000L -> 32f
                tier == "12MP" && ownsWorking && curPixels < 10_500_000L -> 12.6f
                else -> null
            }
            if (desiredLocalMp != null) {
                val labelMp = if (desiredLocalMp >= 20f) "32MP" else "12MP"
                val localSrIdx = appendRunningStep(
                    run,
                    tool = "local_superres",
                    title = if (desiredLocalMp >= 20f) "32MP 端侧超分" else "12MP 画质还原",
                    reason = if (desiredLocalMp >= 20f) "对即梦精修成片执行条带 32MP 超分辨率重建" else "将即梦输出无损还原至 12MP 满血分辨率"
                )
                val localSrStart = System.currentTimeMillis()
                val upscaled = withContext(Dispatchers.Default) {
                    val budget = Runtime.getRuntime().maxMemory() * 72L / 100L
                    val candidates = if (desiredLocalMp >= 20f) listOf(32f, 24f, 16f) else listOf(12.6f)
                    val chosenMp = candidates.firstOrNull { mp ->
                        val (dw, dh) = Upscaler.targetSize(workingBitmap.width, workingBitmap.height, mp)
                        Upscaler.estimatePeakBytes(workingBitmap.width, workingBitmap.height, dw, dh) <= budget
                    } ?: candidates.last()
                    runCatching {
                        Upscaler.upscaleSuperTo(
                            src = workingBitmap,
                            targetMegapixels = chosenMp,
                            sharpenAmount = if (desiredLocalMp >= 20f) 0.45f else 0.30f,
                            denoiseLevel = if (desiredLocalMp >= 20f) 1 else 0
                        )
                    }.onFailure { err ->
                        Log.w(TAG, "$labelMp 条带超分失败：${err.message}", err)
                    }.getOrNull()
                }
                val localSrCost = System.currentTimeMillis() - localSrStart
                if (upscaled != null && upscaled !== workingBitmap) {
                    if (ownsWorking && workingBitmap !== ctx.current && !workingBitmap.isRecycled) {
                        workingBitmap.recycle()
                    }
                    workingBitmap = upscaled
                    ownsWorking = true
                    uploadedJimengUrl = ""
                    val outMp = String.format(Locale.US, "%.1f", workingBitmap.width.toLong() * workingBitmap.height.toLong() / 1_000_000.0)
                    run.markStep(localSrIdx) {
                        it.copy(
                            status = StepStatus.OK,
                            detail = "$labelMp 超分完成（${outMp}MP）",
                            metrics = "${workingBitmap.width}×${workingBitmap.height}",
                            durationMs = localSrCost
                        )
                    }
                } else {
                    run.markStep(localSrIdx) {
                        it.copy(status = StepStatus.SKIPPED, detail = "内存受限，保留当前分辨率", durationMs = localSrCost)
                    }
                }
            }

            // 若即梦/超分出了新图且用户开启了水印，补压水印（50/200MP 直写字节时不解码以免 OOM）
            if (currentWatermarkEnabled && ownsWorking && directSuperResBytes == null) {
                val marked = withContext(Dispatchers.Default) {
                    val text = options.watermarkText.ifBlank { "留白  NEGATIVE SPACE" }
                    val exifLine = Watermark.exifLine(ctx.exifNote)
                    val date = SimpleDateFormat("yyyy.MM.dd", Locale.CHINA).format(Date())
                    val sub = exifLine.ifBlank { Watermark.captionLine(ctx.locationName, date) }
                    Watermark.apply(workingBitmap, Watermark.Style(text = text, subText = sub))
                }
                if (marked !== workingBitmap && !workingBitmap.isRecycled) workingBitmap.recycle()
                workingBitmap = marked
                uploadedJimengUrl = ""
            }

            // 同步更新成品预览图（控制预览文件尺寸，避免把 32MP 位图重复编码两次拖慢耗时）
            val finalFile = withContext(Dispatchers.IO) {
                val f = File(cacheDir, "agent_${run.id}_final_${System.currentTimeMillis()}.jpg")
                val previewForCache = downscaleIfNeeded(workingBitmap, 2560)
                f.outputStream().use { out -> previewForCache.compress(Bitmap.CompressFormat.JPEG, 92, out) }
                if (previewForCache !== workingBitmap) previewForCache.recycle()
                f
            }
            run.outputPath = finalFile.absolutePath
            run.width = if (directSuperResWidth > 0) directSuperResWidth else workingBitmap.width
            run.height = if (directSuperResHeight > 0) directSuperResHeight else workingBitmap.height

            // ---------- 3. 保存到手机相册 ----------
            val saveIdx = appendRunningStep(
                run,
                tool = "save_gallery",
                title = "保存到相册",
                reason = if (publishToCommunity) "发布前保存成品到系统相册" else "仅保存到系统相册（不发布）"
            )
            val saveStart = System.currentTimeMillis()
            val savedUri = withContext(Dispatchers.IO) {
                val rawBytes = directSuperResBytes
                if (rawBytes != null && saveJpegBytesToGallery != null) {
                    saveJpegBytesToGallery(rawBytes, "IMG_AI_$tier")
                } else {
                    saveToGallery(workingBitmap, ctx.exifNote)
                }
            }
            val saveCost = System.currentTimeMillis() - saveStart
            run.savedUri = savedUri
            run.markStep(saveIdx) {
                it.copy(
                    status = if (savedUri != null) StepStatus.OK else StepStatus.SKIPPED,
                    detail = if (savedUri != null) "已保存至系统相册" else "相册写入失败",
                    durationMs = saveCost
                )
            }

            if (!publishToCommunity) {
                run.savedOnly = true
                run.status = AgentStatus.DONE
                run.checkpointPath?.let { runCatching { File(it).delete() } }
                run.checkpointPath = null
                reportRunAuditAsync(run, status = "saved", postId = null)
                return run
            }

            // ---------- 4. 发布到社区（按需补文案 + 上传最终图 + 发帖） ----------
            if (run.caption.isBlank() && options.autoCaptionOnPublish) {
                val capIdx = appendRunningStep(
                    run,
                    tool = "caption",
                    title = "生成文案",
                    reason = "手动确认发布，补全作品文案"
                )
                val capStart = System.currentTimeMillis()
                val capOutcome = runCatching {
                    withContext(Dispatchers.IO) { AgentTools.Caption.run(ctx, emptyMap()) }
                }.getOrNull()
                val capCost = System.currentTimeMillis() - capStart
                if (capOutcome is ToolOutcome.Success) {
                    applyToolData(capOutcome, run)
                    run.markStep(capIdx) {
                        it.copy(status = StepStatus.OK, detail = capOutcome.note, metrics = capOutcome.metrics, durationMs = capCost)
                    }
                } else {
                    run.markStep(capIdx) {
                        it.copy(status = StepStatus.SKIPPED, detail = "文案补全跳过，继续发布", durationMs = capCost)
                    }
                }
            }
            var finalImageUrl = uploadedJimengUrl
            var finalThumbUrl = uploadedJimengThumb
            if (finalImageUrl.isBlank()) {
                val upIdx = appendRunningStep(
                    run,
                    tool = "upload",
                    title = "上传成品图",
                    reason = "上传即梦精修后的成品图用于社区发布"
                )
                val upStart = System.currentTimeMillis()
                val uploaded = withContext(Dispatchers.IO) {
                    val bytes = ImageIo.compressToJpeg(workingBitmap, maxEdge = maxOf(ctx.maxEdge, 3072), quality = 93)
                    val part = MultipartBody.Part.createFormData(
                        "file",
                        "agent_pub_${run.id}.jpg",
                        bytes.toRequestBody("image/jpeg".toMediaType())
                    )
                    ApiClient.api.uploadImage(file = part)
                }
                finalImageUrl = uploaded.url
                finalThumbUrl = uploaded.thumbnail_url
                run.markStep(upIdx) {
                    it.copy(
                        status = StepStatus.OK,
                        detail = "上传成功",
                        metrics = "${uploaded.width}×${uploaded.height}",
                        durationMs = System.currentTimeMillis() - upStart
                    )
                }
            }
            uploads.set(finalImageUrl, finalThumbUrl)
            run.uploadedUrl = finalImageUrl
            run.uploadedThumbUrl = finalThumbUrl

            val pubIdx = appendRunningStep(
                run,
                tool = "publish",
                title = "发布作品",
                reason = "用户已确认发布"
            )
            val pubStart = System.currentTimeMillis()
            val publishTool = AgentTools.find("publish")!!
            val outcome = publishTool.run(
                ctx,
                mapOf(
                    "image_url" to finalImageUrl,
                    "thumbnail_url" to finalThumbUrl.ifBlank { finalImageUrl },
                    "caption" to run.caption,
                    "latitude" to currentLat,
                    "longitude" to currentLng,
                    "style" to (run.selectedLookLabel.ifBlank {
                        currentStyle?.takeIf { it != PhotoStyle.ORIGINAL }?.label ?: ""
                    }),
                    "width" to run.width,
                    "height" to run.height
                )
            )
            val pubCost = System.currentTimeMillis() - pubStart
            return when (outcome) {
                is ToolOutcome.Success -> {
                    run.postId = (outcome.data["post_id"] as? Number)?.toLong()
                    run.savedOnly = false
                    run.markStep(pubIdx) {
                        it.copy(
                            status = StepStatus.OK,
                            detail = outcome.note,
                            metrics = outcome.metrics,
                            durationMs = pubCost
                        )
                    }
                    run.status = AgentStatus.DONE
                    run.checkpointPath?.let { runCatching { File(it).delete() } }
                    run.checkpointPath = null
                    reportRunAuditAsync(run, status = "success", postId = run.postId)
                    run
                }
                is ToolOutcome.Failure -> {
                    run.markStep(pubIdx) {
                        it.copy(status = StepStatus.FAILED, detail = outcome.message, durationMs = pubCost)
                    }
                    run.status = AgentStatus.FAILED
                    run.error = outcome.message
                    run
                }
                else -> {
                    run.markStep(pubIdx) { it.copy(status = StepStatus.SKIPPED, durationMs = pubCost) }
                    run.status = AgentStatus.FAILED
                    run.error = "发布被跳过"
                    run
                }
            }
        } catch (ce: CancellationException) {
            run.status = AgentStatus.CANCELLED
            throw ce
        } catch (e: Exception) {
            Log.e(TAG, "确认提交失败", e)
            run.status = AgentStatus.FAILED
            run.error = e.message ?: "提交失败"
            return run
        } finally {
            if (ownsWorking && workingBitmap !== ctx.current && !workingBitmap.isRecycled) {
                workingBitmap.recycle()
            }
        }
    }

    private fun appendRunningStep(run: AgentRun, tool: String, title: String, reason: String): Int {
        run.updateSteps(
            run.steps + AgentStepResult(
                tool = tool,
                title = title,
                reason = reason,
                status = StepStatus.RUNNING
            )
        )
        return run.steps.size - 1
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

    /** 把这次运行的"图像处理步骤"抽成配方（不含文案/上传/发布/水印/提交后步骤） */
    fun recipeSteps(run: AgentRun): List<AgentPlanStep> =
        run.steps
            .drop(2)
            .filter { it.status == StepStatus.OK }
            .filter {
                it.tool !in setOf(
                    "watermark", "caption", "upload", "publish", "chat",
                    "jimeng_polish", "cloud_superres", "local_superres", "save_gallery"
                )
            }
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
        skipBefore: Int = 0,
        watermarkActive: Boolean = watermark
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
                    if (!watermarkActive) {
                        run.markStep(index) { it.copy(status = StepStatus.SKIPPED, detail = "已关闭水印") }
                        snapshot(ctx, run, index)
                        continue
                    }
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
                        } else if (spec.tool in setOf("auto_filter", "apply_filter", "upscale")) {
                            snapshot(ctx, run, index)
                        }
                        applyToolData(finalResult, run)
                        // 首次 DeepSeek 推荐完滤镜后锁定到当前计划中，避免重跑前序步骤（如降噪/曝光）时重复请求并改变滤镜
                        if (spec.tool == "auto_filter") {
                            val planPos = index - 2
                            if (planPos in currentPlan.indices) {
                                val lockedLookId = finalResult.data["look_id"]?.toString()?.takeIf { it.isNotBlank() }
                                if (lockedLookId != null) {
                                    val nextArgs = currentPlan[planPos].args.toMutableMap()
                                    nextArgs["look_id"] = lockedLookId
                                    nextArgs["tweak_prompt"] = finalResult.data["tweak_prompt"]?.toString().orEmpty()
                                    nextArgs.remove("re_recommend")
                                    val updatedPlan = currentPlan.toMutableList()
                                    updatedPlan[planPos] = currentPlan[planPos].copy(args = nextArgs)
                                    currentPlan = updatedPlan
                                }
                            }
                        }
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

                    is ToolOutcome.Skip -> {
                        snapshot(ctx, run, index)
                        run.markStep(index) {
                            it.copy(status = StepStatus.SKIPPED, detail = result.reason, durationMs = cost)
                        }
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
            val f = File(cacheDir, "agent_${run.id}_${System.currentTimeMillis()}.jpg")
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

        val graded = currentPlan.any { it.tool == "apply_filter" || it.tool == "match_style" || it.tool == "auto_filter" }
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
        if (!options.deferCloudCommit && options.autoPublish && uploads.hasImage) {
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

    /**
     * 规范化图像阶段计划：
     *  1. 剔除非图像阶段或由尾部固定流程接管的工具（analyze / plan / watermark / caption / upload / publish / chat），
     *     防止后端 LLM 塞入冗余步骤导致重复执行或在「保存不发布」模式下意外生成文案；
     *  2. 当启用尾部超分管线（deferCloudCommit 或 upscale）时，剔除图像阶段里的 upscale，
     *     彻底杜绝「流程出现 2 次超分」以及「第二次 12MP 超分覆盖用户刚选的 32MP」；
     *  3. 去重同名工具；启用 autoSelectFilter 时确保唯一一次 auto_filter 位于 sharpen 之前。
     */
    internal fun normalizeImagePlan(
        plan: List<AgentPlanStep>,
        options: AgentOptions
    ): List<AgentPlanStep> {
        val tailManagedTools = setOf(
            "analyze", "plan", "watermark", "caption", "upload", "publish", "chat",
            "jimeng_polish", "cloud_superres", "local_superres", "save_gallery"
        )
        val stripUpscale = options.deferCloudCommit || options.upscale
        val seen = mutableSetOf<String>()
        val cleaned = mutableListOf<AgentPlanStep>()
        for (step in plan) {
            if (step.tool in tailManagedTools) continue
            if (stripUpscale && step.tool == "upscale") continue
            if (options.autoSelectFilter && step.tool in setOf("apply_filter", "match_style", "auto_filter")) continue
            if (!seen.add(step.tool)) continue
            cleaned += step
        }
        if (!options.autoSelectFilter) return cleaned

        val autoFilterStep = AgentPlanStep(
            tool = "auto_filter",
            args = mapOf("intent" to options.userIntent),
            reason = "把缩略图交给 DeepSeek 筛选最适合的滤镜并整合即梦微调提示词"
        )
        val sharpenIdx = cleaned.indexOfFirst { it.tool == "sharpen" }
        return if (sharpenIdx >= 0) {
            cleaned.take(sharpenIdx) + autoFilterStep + cleaned.drop(sharpenIdx)
        } else {
            cleaned + autoFilterStep
        }
    }

    private fun buildTailSteps(options: AgentOptions): List<AgentPlanStep> {
        val tail = mutableListOf<AgentPlanStep>()
        if (options.deferCloudCommit) {
            // 始终保留超分步骤（默认按设置决定 12MP / 32MP / 50MP / 200MP），回滚任意步时可直接切换档位重跑；
            // 实际超分在确认保存/发布并完成即梦精修后执行，避免即梦出图把分辨率打回 4.7MP 或预览期 OOM。
            val tier = options.defaultUpscaleTier.ifBlank { if (options.upscale) "32MP" else "12MP" }
            tail += AgentPlanStep(
                tool = "upscale",
                args = mapOf("scale" to 2, "tier" to tier, "defer_upscale" to true),
                reason = "可按需切换 12MP / 32MP / 50MP / 200MP 分辨率档位"
            )
        } else if (options.upscale) {
            tail += AgentPlanStep(
                tool = "upscale",
                args = mapOf("scale" to 2, "tier" to "32MP"),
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
        // 延迟云端提交模式：预览阶段不提前上传，所有上传即梦与发帖均在用户确认保存/发布后执行
        if (options.upload && !options.deferCloudCommit) {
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
        data["look_id"]?.toString()?.takeIf { it.isNotBlank() }?.let { run.selectedLookId = it }
        data["look_label"]?.toString()?.takeIf { it.isNotBlank() }?.let { run.selectedLookLabel = it }
        data["filter_reason"]?.toString()?.let { run.filterReason = it }
        data["tweak_prompt"]?.toString()?.let { run.filterTweakPrompt = it }
        data["jimeng_prompt"]?.toString()?.let { run.jimengPrompt = it }
        data["upscale_tier"]?.toString()?.takeIf { it.isNotBlank() }?.let { run.upscaleTier = it }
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