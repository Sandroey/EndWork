package com.example.mpfor200.agent

/**
 * 断点续跑与"运行态"的两块纯逻辑。
 *
 * 单独抽出来有两个原因：
 *   1. [AgentProgress] 是断点续跑语义的唯一出处，放在编排器里没法写 JVM 单测；
 *   2. [UploadUrls] 必须**每次运行清零**——它原先只是编排器上的两个裸字段，
 *      `run()` 重置时漏掉了，导致"这一张上传失败时，publish 拿上一张的 URL 去发帖"。
 */
object AgentProgress {

    /**
     * 已经完成到第几步（返回值 = 下一步该执行的下标）。
     *
     * 判定方式是"第一个还没终结的步骤"，而不是"数 OK + SKIPPED"：
     * 失败时编排器会把失败点之后的步骤统一标成 SKIPPED，
     * 如果把它们也算作已完成，续跑就会把失败的那一步一起跳过，直接出片。
     *
     * · 全部 OK/SKIPPED  → steps.size（整条跑完）
     * · 第 k 步 FAILED    → k（第 k 步会重跑）
     * · 第 k 步 RUNNING   → k（取消发生在第 k 步，续跑从它开始）
     */
    fun completedCount(steps: List<AgentStepResult>): Int {
        val firstUnfinished = steps.indexOfFirst {
            it.status == StepStatus.FAILED ||
                it.status == StepStatus.RUNNING ||
                it.status == StepStatus.PENDING
        }
        return if (firstUnfinished < 0) steps.size else firstUnfinished
    }
}

/** 一次运行的上传结果；`reset()` 必须在新运行/续跑入口调用。 */
class UploadUrls {
    var image: String = ""
        private set
    var thumb: String = ""
        private set

    fun set(imageUrl: String, thumbUrl: String) {
        image = imageUrl
        thumb = thumbUrl
    }

    fun reset() {
        image = ""
        thumb = ""
    }

    val hasImage: Boolean get() = image.isNotBlank()
}