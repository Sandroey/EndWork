package com.example.mpfor200.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 端侧实测延迟统计与离线模拟开关单元测试。
 */
class PerfTelemetryTest {

    @Test
    fun latencyPercentilesComputeAccuratelyAndCapRingBuffer() {
        PerfTelemetry.clearEditorStats()
        for (i in 1..100) {
            PerfTelemetry.recordEditorFrame(i.toDouble())
        }
        val stats = PerfTelemetry.editorStats()
        // 环形缓冲保留最近 60 帧（41..100）
        assertEquals(60, stats.count)
        assertEquals(100.0, stats.lastMs, 1e-6)
        assertEquals(70.5, stats.avgMs, 1e-6)
        assertEquals(70.0, stats.p50Ms, 1e-6)
        assertEquals(97.0, stats.p95Ms, 1e-6)
        assertEquals(100.0, stats.p99Ms, 1e-6)

        PerfTelemetry.clearEditorStats()
        assertEquals(0, PerfTelemetry.editorStats().count)
    }

    @Test
    fun offlineToggleDefaultsFalseAndUpdatesCleanly() {
        PerfTelemetry.simulateOffline = false
        assertFalse(PerfTelemetry.simulateOffline)
        PerfTelemetry.simulateOffline = true
        assertTrue(PerfTelemetry.simulateOffline)
        PerfTelemetry.simulateOffline = false
    }
}
