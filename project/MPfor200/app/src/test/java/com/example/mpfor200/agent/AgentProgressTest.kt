package com.example.mpfor200.agent

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 断点续跑的进度判定（纯逻辑，不依赖 Android）。
 *
 * 这里锁住的是曾经踩过的坑：失败时编排器会把失败点之后的步骤统一标成 SKIPPED，
 * 如果"已完成"按 OK+SKIPPED 计数，续跑就会把失败的那一步一起跳过、直接出片。
 */
class AgentProgressTest {

    private fun step(status: StepStatus) = AgentStepResult(tool = "t", title = "t", status = status)

    @Test
    fun emptyPlanHasNothingCompleted() {
        assertEquals(0, AgentProgress.completedCount(emptyList()))
    }

    @Test
    fun allFinishedMeansWholePlanIsDone() {
        val steps = listOf(step(StepStatus.OK), step(StepStatus.OK), step(StepStatus.SKIPPED))
        assertEquals(3, AgentProgress.completedCount(steps))
    }

    @Test
    fun failurePointIsNotCountedAsCompleted() {
        // 第 3 步（下标 2）失败，后面被标成 SKIPPED
        val steps = listOf(
            step(StepStatus.OK),
            step(StepStatus.OK),
            step(StepStatus.FAILED),
            step(StepStatus.SKIPPED),
            step(StepStatus.SKIPPED)
        )
        assertEquals("失败步必须重跑", 2, AgentProgress.completedCount(steps))
    }

    @Test
    fun runningStepWillBeReExecutedAfterResume() {
        // 用户在第 2 步执行中取消：RUNNING 也当成"未完成"
        val steps = listOf(
            step(StepStatus.OK),
            step(StepStatus.RUNNING),
            step(StepStatus.PENDING)
        )
        assertEquals(1, AgentProgress.completedCount(steps))
    }

    @Test
    fun skippedStepsBeforeFailureStillCountAsDone() {
        // 工具自己 Skip（比如"不需要降噪"）是合法完成，不该重跑
        val steps = listOf(
            step(StepStatus.OK),
            step(StepStatus.SKIPPED),
            step(StepStatus.FAILED)
        )
        assertEquals(2, AgentProgress.completedCount(steps))
    }

    @Test
    fun pendingTailIsNotCompleted() {
        val steps = listOf(step(StepStatus.OK), step(StepStatus.PENDING), step(StepStatus.PENDING))
        assertEquals(1, AgentProgress.completedCount(steps))
    }
}