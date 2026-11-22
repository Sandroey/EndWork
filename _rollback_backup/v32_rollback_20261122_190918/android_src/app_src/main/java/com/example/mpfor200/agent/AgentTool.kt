package com.example.mpfor200.agent

import android.graphics.Bitmap
import com.example.mpfor200.imaging.PhotoStyle
import java.io.File

/**
 * 工具（Tool）抽象 —— Agent 与真实世界交互的唯一通道。
 *
 * 设计原则：
 *   1. 每个工具只做一件可以被独立验证的事；
 *   2. 工具内部是**确定性**的（同样的输入给同样的输出），
 *      随机性只出现在"挑选哪些工具"这一层（规划），不出现在执行层；
 *   3. 每次执行都返回可读的 note / metrics，供 UI 和论文展示。
 *
 * 这样论文里就能写："Agent 的决策由 LLM 负责，执行由确定性工具负责，
 * 因此结果可复现、过程可审计。" —— 这是任务型 Agent 的标准说法。
 */

/** 工具共享的执行上下文：图像在内存里传递，避免每一步都重新解码 JPEG */
class ToolContext(
    val workDir: File,
    /** 原始图（只读） */
    val original: Bitmap,
    /** 当前工作图；每一步工具会返回新图替换它 */
    var current: Bitmap,
    /** 最近一次分析结果，由 analyze 工具写入 */
    var stats: com.example.mpfor200.imaging.ImageStats? = null,
    /** 用户指定风格 */
    val preferredStyle: PhotoStyle?,
    /** 位置信息，用于文案 */
    var locationName: String = "",
    /** 拍照参数，用于发布 */
    val exifNote: Map<String, String> = emptyMap(),
    val maxEdge: Int = 2560,
    /** 打日志，会显示在时间线上 */
    val log: (String) -> Unit = {}
) {
    /** 把一张 Bitmap 保存成中间产物文件，返回路径 */
    fun saveIntermediate(bitmap: Bitmap, name: String): String {
        val file = File(workDir, "$name.jpg")
        file.outputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 94, out)
        }
        return file.absolutePath
    }
}

/** 工具执行结果 */
sealed class ToolOutcome {
    /** 成功；newImage 不为空表示图像被替换了，data 用于把结构化结果回传给编排器 */
    data class Success(
        val newImage: Bitmap? = null,
        val note: String = "",
        val metrics: String = "",
        val data: Map<String, Any> = emptyMap()
    ) : ToolOutcome()

    data class Failure(
        val message: String,
        val retryable: Boolean = false
    ) : ToolOutcome()

    /** 条件不满足，主动跳过（不算失败） */
    data class Skip(val reason: String) : ToolOutcome()
}

/** 工具协议 */
interface AgentTool {
    /** 唯一 id，与后端 /api/ai/plan 的 tool 字段一致 */
    val id: String

    /** 显示名，出现在时间线上 */
    val title: String

    /** 给 LLM 看的描述（也可以导出成 tool schema 文档） */
    val description: String

    /** 参数说明，仅用于文档与调试 */
    val argsDoc: String get() = ""

    /**
     * 执行。约定：
     *  - 需要改图的工具在 Success 里返回 newImage，调度器负责回收旧图
     *  - 不改图的工具（文案/上传/发布）返回 note 即可
     *  - 抛异常视为失败
     */
    suspend fun run(ctx: ToolContext, args: Map<String, Any>): ToolOutcome
}