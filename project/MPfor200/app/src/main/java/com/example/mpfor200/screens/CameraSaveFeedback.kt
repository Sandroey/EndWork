package com.example.mpfor200.screens

import com.example.mpfor200.agent.AgentRun
import com.example.mpfor200.agent.AgentStatus
import com.example.mpfor200.agent.AgentStepResult
import com.example.mpfor200.agent.StepStatus
import kotlinx.coroutines.Job

internal const val CAMERA_SAVE_FAILURE_HINT = "相册写入失败 · 预览已保留"

internal fun hasGallerySaveFailure(run: AgentRun?): Boolean {
    if (run == null || run.status != AgentStatus.AWAITING_CONFIRM ||
        run.savedOnly || !run.savedUri.isNullOrBlank() || run.error.isNullOrBlank()
    ) return false
    val last = run.steps.lastOrNull() ?: return false
    return last.tool == "save_gallery" && last.status == StepStatus.FAILED
}

internal enum class CameraSaveFeedback(val message: String?, val saved: Boolean = false) {
    FAILED("保存失败，未发布，预览已保留"),
    POLISHED("即梦精修完成，已保存到相册（未发布）", true),
    CLOUD_SUPERRES("即梦精修未成功，已保存云端超分结果（未发布）", true),
    LOCAL_FALLBACK("即梦精修未成功，已保存本地处理结果（未发布）", true),
    SAVED("已保存到相册（未发布）", true),
    UNCONFIRMED("相册写入未确认，请检查相册"),
    NONE(null)
}

/** Only the current commit attempt may determine which processing actually succeeded. */
internal fun cameraSaveFeedback(run: AgentRun): CameraSaveFeedback {
    if (hasGallerySaveFailure(run)) return CameraSaveFeedback.FAILED
    if (run.status != AgentStatus.DONE) return CameraSaveFeedback.NONE
    if (!run.savedOnly || run.savedUri.isNullOrBlank()) return CameraSaveFeedback.UNCONFIRMED
    val lastPolishIndex = run.steps.indexOfLast { it.tool == "jimeng_polish" }
    if (lastPolishIndex < 0) return CameraSaveFeedback.SAVED
    if (run.steps[lastPolishIndex].status == StepStatus.OK) return CameraSaveFeedback.POLISHED
    val cloudSuperres = run.steps.drop(lastPolishIndex + 1).lastOrNull { it.tool == "cloud_superres" }
    return if (cloudSuperres?.status == StepStatus.OK) CameraSaveFeedback.CLOUD_SUPERRES
    else CameraSaveFeedback.LOCAL_FALLBACK
}

/**
 * Rendering feedback belongs only to the still-active commit and its current session.
 * This is a UI guard, not a way to retract storage or network side effects already performed.
 */
internal fun canDeliverCameraCommitFeedback(
    completedRun: AgentRun,
    currentRun: AgentRun?,
    completingJob: Job?,
    currentJob: Job?
): Boolean =
    currentRun === completedRun && completingJob != null &&
        currentJob === completingJob && completingJob.isActive &&
        (completedRun.status == AgentStatus.DONE ||
            completedRun.status == AgentStatus.AWAITING_CONFIRM ||
            completedRun.status == AgentStatus.FAILED)

/** A replay of a failed save may incur cloud processing again; never authorize a different run or attempt. */
internal class CameraSaveRetryConfirmation private constructor(
    private val run: AgentRun,
    private val failedStep: AgentStepResult,
    val publishToCommunity: Boolean
) {
    val message: String
        get() = "上次相册写入失败，预览仍保留。重试会再次尝试上传原图进行云端精修，可能再次消耗额度或产生费用。" +
            if (publishToCommunity) "确认后将尝试发布到社区。" else "这次仅保存到相册，不会发布。"

    fun matches(current: AgentRun?): Boolean =
        current === run && hasGallerySaveFailure(run) && run.steps.lastOrNull() === failedStep

    fun authorizes(current: AgentRun?, deferCloudCommit: Boolean, requestedPublish: Boolean): Boolean =
        deferCloudCommit && publishToCommunity == requestedPublish && matches(current)

    companion object {
        fun create(run: AgentRun, publishToCommunity: Boolean): CameraSaveRetryConfirmation? {
            if (!hasGallerySaveFailure(run)) return null
            return CameraSaveRetryConfirmation(run, run.steps.last(), publishToCommunity)
        }
    }
}
