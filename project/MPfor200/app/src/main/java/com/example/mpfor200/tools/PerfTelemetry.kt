package com.example.mpfor200.tools

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.ceil

/**
 * 端侧实测埋点与离线降级诊断中心。
 *
 * 为论文第 7 章性能评测与答辩现场演示提供一手实时指标：
 *  1. 专业编辑器预览渲染帧耗时环形缓冲（最近 60 帧，实时计算 p50 / p95 / p99 / avg ms）；
 *  2. 最近一次 Agent 流水线各步骤耗时、规划器来源、质量分变化与反思自修正标记；
 *  3. 全局「模拟断网 / 离线降级」开关（拦截 OkHttp 发出请求，真实触发端侧规则降级链路）。
 */
object PerfTelemetry {

    data class LatencyStats(
        val count: Int = 0,
        val lastMs: Double = 0.0,
        val avgMs: Double = 0.0,
        val p50Ms: Double = 0.0,
        val p95Ms: Double = 0.0,
        val p99Ms: Double = 0.0
    )

    data class AgentStepTrace(
        val title: String,
        val durationMs: Long,
        val status: String
    )

    data class AgentTraceSnapshot(
        val runId: String,
        val plannerSource: String,
        val totalMs: Long,
        val qualityBefore: Int,
        val qualityAfter: Int,
        val reflected: Boolean,
        val steps: List<AgentStepTrace>
    )

    private const val MAX_SAMPLES = 60
    private val lock = Any()
    private val editorSamples = ArrayDeque<Double>(MAX_SAMPLES)

    @Volatile
    private var latestAgent: AgentTraceSnapshot? = null

    /**
     * 离线降级模拟开关：开启后 ApiClient OkHttp 拦截器直接抛出 IOException，
     * 便于在手机连网状态下现场演示断网规则兜底与离线全链路可用性。
     */
    var simulateOffline: Boolean by mutableStateOf(false)

    fun recordEditorFrame(durationMs: Double) {
        if (durationMs < 0.0 || durationMs.isNaN()) return
        synchronized(lock) {
            if (editorSamples.size >= MAX_SAMPLES) {
                editorSamples.removeFirst()
            }
            editorSamples.addLast(durationMs)
        }
    }

    fun editorStats(): LatencyStats {
        val copy = synchronized(lock) { editorSamples.toList() }
        if (copy.isEmpty()) return LatencyStats()
        val sorted = copy.sorted()
        val avg = copy.sum() / copy.size
        return LatencyStats(
            count = copy.size,
            lastMs = copy.last(),
            avgMs = avg,
            p50Ms = percentile(sorted, 0.50),
            p95Ms = percentile(sorted, 0.95),
            p99Ms = percentile(sorted, 0.99)
        )
    }

    fun clearEditorStats() {
        synchronized(lock) { editorSamples.clear() }
    }

    fun recordAgentRun(snapshot: AgentTraceSnapshot) {
        latestAgent = snapshot
    }

    fun lastAgentRun(): AgentTraceSnapshot? = latestAgent

    private fun percentile(sorted: List<Double>, p: Double): Double {
        if (sorted.isEmpty()) return 0.0
        val idx = (ceil(p * sorted.size).toInt() - 1).coerceIn(0, sorted.lastIndex)
        return sorted[idx]
    }
}
