package com.example.mpfor200.agent

import kotlinx.coroutines.CancellationException

/**
 * Save-only delivery is complete only when the local saver returns a nonblank URI.
 * Keep the review and checkpoint on failure; retries require another user action.
 * This helper must not start any cloud processing or publication.
 */
internal suspend fun completeSaveOnly(
    run: AgentRun,
    saveStepIndex: Int,
    saver: suspend () -> String?,
    removeCheckpoint: (String) -> Unit,
    reportSaved: suspend () -> Unit
): AgentRun {
    val saveStart = System.currentTimeMillis()
    val savedUri = try {
        saver()?.takeIf { it.isNotBlank() }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
    val saveCost = (System.currentTimeMillis() - saveStart).coerceAtLeast(0L)
    run.savedUri = savedUri
    if (savedUri == null) {
        run.markStep(saveStepIndex) {
            it.copy(status = StepStatus.FAILED, detail = "相册写入失败", durationMs = saveCost)
        }
        run.savedOnly = false
        run.error = "相册写入失败，已保留预览。再次保存可能重新调用云端精修。"
        run.status = AgentStatus.AWAITING_CONFIRM
        return run
    }

    run.markStep(saveStepIndex) {
        it.copy(status = StepStatus.OK, detail = "已保存至系统相册", durationMs = saveCost)
    }
    run.savedOnly = true
    run.error = null
    run.status = AgentStatus.DONE
    run.checkpointPath?.let(removeCheckpoint)
    run.checkpointPath = null
    reportSaved()
    return run
}
