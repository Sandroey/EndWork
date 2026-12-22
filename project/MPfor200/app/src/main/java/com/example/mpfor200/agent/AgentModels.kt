package com.example.mpfor200.agent

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.mpfor200.imaging.ImageQuality
import com.example.mpfor200.imaging.ImageStats

/**
 * Agent 任务的状态机与可观测数据。
 *
 * 这个文件是整个"智能 Agent"的数据契约：UI 只读 [AgentRun]，编排器只写它。
 * 每一步的耗时、指标变化、失败原因都留在这里 ——
 * 既是 UI 的数据源，也是论文"可追溯的智能处理流水线"的证据。
 */

/** 任务整体状态 */
enum class AgentStatus {
    IDLE,
    RUNNING,
    /** 处理完成，等待用户确认后发布（Human-in-the-loop） */
    AWAITING_CONFIRM,
    PUBLISHING,
    DONE,
    FAILED,
    CANCELLED
}

/** 单个步骤的状态 */
enum class StepStatus { PENDING, RUNNING, OK, FAILED, SKIPPED }

/** 单个步骤的执行结果 */
data class AgentStepResult(
    val tool: String,
    val title: String,
    val reason: String = "",
    val detail: String = "",
    val metrics: String = "",
    val status: StepStatus = StepStatus.PENDING,
    val durationMs: Long = 0L
) {
    val icon: String
        get() = when (status) {
            StepStatus.PENDING -> "○"
            StepStatus.RUNNING -> "◐"
            StepStatus.OK -> "●"
            StepStatus.FAILED -> "✕"
            StepStatus.SKIPPED -> "–"
        }

    val durationText: String
        get() = if (durationMs <= 0) "" else if (durationMs < 1000) "${durationMs}ms" else "%.1fs".format(durationMs / 1000f)
}

/**
 * 一次 Agent 运行的完整状态。Compose 直接 observe 这些字段。
 */
class AgentRun(val intent: String = "自动处理并发部") {

    val id: String = "run_" + System.currentTimeMillis()
    val startedAt: Long = System.currentTimeMillis()

    var status by mutableStateOf(AgentStatus.IDLE)
    var steps by mutableStateOf<List<AgentStepResult>>(emptyList())
    var plannerSource by mutableStateOf("local")

    /** 处理前后的指标 */
    var statsBefore by mutableStateOf<ImageStats?>(null)
    var statsAfter by mutableStateOf<ImageStats?>(null)
    var delta by mutableStateOf<ImageQuality.Delta?>(null)

    /**
     * 评价口径与结论。
     * 保真类看 PSNR/SSIM，调色类看质量分与噪声/清晰度走向——两者不能混着判。
     */
    var evalMode by mutableStateOf<ImageQuality.EvalMode?>(null)
    var verdict by mutableStateOf<ImageQuality.Verdict?>(null)

    /**
     * 回滚与断点。
     * [rolledBackTo] >= 0 表示发生了回滚，值是回滚到的执行步下标（-1 = 没回滚）。
     * [checkpointPath] 非空表示可以从这里续跑。
     */
    var rolledBackTo by mutableStateOf(-1)
    var checkpointPath by mutableStateOf<String?>(null)
    /** 每一步处理后的中间图（step_<n>.jpg），用于回滚到任意一步 */
    var snapshotPaths by mutableStateOf<List<String>>(emptyList())
    /** 这次运行套用的自定义配方名（空 = 走规划器） */
    var recipeName by mutableStateOf("")
    /** 续跑时从第几步开始（0 表示全新运行） */
    var resumedFrom by mutableStateOf(-1)

    /** 成品 */
    var sourcePath by mutableStateOf<String?>(null)
    var outputPath by mutableStateOf<String?>(null)
    var thumbnailPath by mutableStateOf<String?>(null)
    var width by mutableStateOf(0)
    var height by mutableStateOf(0)

    /** 文案 */
    var caption by mutableStateOf("")
    var candidates by mutableStateOf<List<String>>(emptyList())

    /** 自动筛选滤镜 + 即梦微调提示词（仅记录，确认保存/发布后才交即梦处理） */
    var selectedLookId by mutableStateOf("")
    var selectedLookLabel by mutableStateOf("")
    var filterReason by mutableStateOf("")
    var filterTweakPrompt by mutableStateOf("")
    var jimengPrompt by mutableStateOf("")
    /** 超分档位：12MP（原分辨率） / 32MP（端侧） / 50MP / 200MP（确认后云端超分） */
    var upscaleTier by mutableStateOf("12MP")

    /** 发布 / 保存结果 */
    var uploadedUrl by mutableStateOf("")
    var uploadedThumbUrl by mutableStateOf("")
    var postId by mutableStateOf<Long?>(null)
    var savedUri by mutableStateOf<String?>(null)
    var savedOnly by mutableStateOf(false)

    var error by mutableStateOf<String?>(null)

    val elapsedMs: Long get() = System.currentTimeMillis() - startedAt

    val isBusy: Boolean
        get() = status == AgentStatus.RUNNING || status == AgentStatus.PUBLISHING

    /** 一句话总结，显示在卡片标题下方 */
    val summary: String
        get() = when (status) {
            AgentStatus.IDLE -> "待开始"
            AgentStatus.RUNNING -> "正在处理…（${steps.count { it.status == StepStatus.OK }}/${steps.size}）"
            AgentStatus.AWAITING_CONFIRM -> "已处理完成，等你确认发布"
            AgentStatus.PUBLISHING -> "正在上传发布…"
            AgentStatus.DONE -> if (savedOnly) "已保存到相册（未发布）" else "已发布 #${postId ?: "-"}"
            AgentStatus.FAILED -> "失败：${error ?: "未知错误"}"
            AgentStatus.CANCELLED -> "已取消"
        }

    // ---------- 编排器用来更新步骤 ----------

    fun updateSteps(list: List<AgentStepResult>) {
        steps = list
    }

    fun markStep(index: Int, transform: (AgentStepResult) -> AgentStepResult) {
        if (index !in steps.indices) return
        val copy = steps.toMutableList()
        copy[index] = transform(copy[index])
        steps = copy
    }

    fun reset() {
        status = AgentStatus.IDLE
        steps = emptyList()
        statsBefore = null
        statsAfter = null
        delta = null
        evalMode = null
        verdict = null
        rolledBackTo = -1
        checkpointPath = null
        snapshotPaths = emptyList()
        recipeName = ""
        resumedFrom = -1
        outputPath = null
        thumbnailPath = null
        sourcePath = null
        caption = ""
        candidates = emptyList()
        selectedLookId = ""
        selectedLookLabel = ""
        filterReason = ""
        filterTweakPrompt = ""
        jimengPrompt = ""
        upscaleTier = "12MP"
        uploadedUrl = ""
        uploadedThumbUrl = ""
        postId = null
        savedUri = null
        savedOnly = false
        error = null
        width = 0
        height = 0
        plannerSource = "local"
    }
}

/** 规划出的一步（与后端 /api/ai/plan 返回的 JSON 结构对齐） */
data class AgentPlanStep(
    val tool: String,
    val args: Map<String, Any> = emptyMap(),
    val reason: String = ""
)

/** 运行选项 */
data class AgentOptions(
    /** 用户手动选的风格；null = 让算法决定 */
    val style: com.example.mpfor200.imaging.PhotoStyle? = null,
    /** 是否做 2× 超分 */
    val upscale: Boolean = false,
    /** 是否生成文案 */
    val caption: Boolean = true,
    /** 处理结果是否需要上传（拍照后自动上传需要 true） */
    val upload: Boolean = true,
    /** 是否自动发布（false = 停在人工确认） */
    val autoPublish: Boolean = false,
    /** 最长边，控制内存与耗时 */
    val maxEdge: Int = 2560,
    /** 用户意图描述，会带给 LLM 规划器 */
    val userIntent: String = "自动优化这张照片并配一段文案",
    /** 出片时是否压水印（发布链路里的一个开关） */
    val watermark: Boolean = false,
    /** 水印主文字；空则用"留白 NEGATIVE SPACE" */
    val watermarkText: String = "",
    /** 启用缩略图交给 DeepSeek 自动筛选最合适滤镜 + 微调提示词 */
    val autoSelectFilter: Boolean = false,
    /** 延迟云端提交：预览阶段不上传原图、不调用即梦，全部等用户确认保存/发布后再执行 */
    val deferCloudCommit: Boolean = false,
    /** 默认超分档位（"12MP" / "32MP" / "50MP" / "200MP"） */
    val defaultUpscaleTier: String = "12MP",
    /** 未开自动发布时预览阶段不生成文案；若用户手动切换为发布且此项为 true，发布前自动补全一段文案 */
    val autoCaptionOnPublish: Boolean = false
)