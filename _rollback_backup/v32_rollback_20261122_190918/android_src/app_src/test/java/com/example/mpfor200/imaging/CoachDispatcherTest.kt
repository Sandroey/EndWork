package com.example.mpfor200.imaging

import com.example.mpfor200.server.CoachRequest
import com.example.mpfor200.server.CoachResponse
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 教练调度器的行为标定（纯逻辑，不联网）。
 *
 * 相机会每帧调用它，所以这里要保证三件事：
 *   1. 频繁调用不会打爆云端（节流 + 量化去重）；
 *   2. 画面真的变了要能立刻问；
 *   3. 云端挂了照样有话可说。
 */
class CoachDispatcherTest {

    private fun report(
        score: Int = 65,
        tilt: Float = 3.0f,
        x: Float = 0.18f,
        y: Float = 0.55f,
        rules: List<ComposeRule> = listOf(
            ComposeRule("thirds", "三分构图", 42, "主体偏离三分点"),
            ComposeRule("level", "水平", 74, "画面右边偏低约 3.0°")
        )
    ) = CompositionReport(
        score = score,
        tiltDegrees = tilt,
        subjectX = x,
        subjectY = y,
        subjectCoverage = 0.12f,
        edgeCutRatio = 0.05f,
        balanceDelta = 0.05f,
        rules = rules,
        diagnosis = "测试",
        suggestedCrop = null,
        width = 640,
        height = 480
    )

    private fun fakeCaller(ans: String = "云端建议") = object : (CoachRequest) -> CoachResponse {
        var calls = 0
        override fun invoke(p: CoachRequest): CoachResponse {
            calls++
            return CoachResponse(tips = listOf(ans), provider = "remote")
        }
    }

    @Test
    fun secondCallWithinIntervalIsReused() = runBlocking {
        var hits = 0
        val dispatcher = CoachDispatcher(minIntervalMs = 2500) {
            hits++
            CoachResponse(tips = listOf("往右半步"), provider = "remote")
        }
        val r = report()
        val t0 = 1_000_000L

        val first = dispatcher.request(r, now = t0)
        val second = dispatcher.request(r, now = t0 + 300)

        assertEquals("云端只该被调用一次", 1, hits)
        assertEquals(first.tips, second.tips)
        assertEquals(1, dispatcher.requestCount)
        assertEquals(1, dispatcher.reuseCount)
    }

    @Test
    fun changedFramingTriggersNewRequest() = runBlocking {
        var hits = 0
        val dispatcher = CoachDispatcher(minIntervalMs = 2500) {
            hits++
            CoachResponse(tips = listOf("ok"), provider = "remote")
        }
        dispatcher.request(report(x = 0.18f), now = 1_000_000L)
        // 主体从 18% 挪到 42%：量化后不同，过了 2.2s 的"变化间隔"就该重新问
        dispatcher.request(report(x = 0.42f), now = 1_002_300L)
        assertEquals(2, hits)
    }

    @Test
    fun failureFallsBackToLocalTemplate() = runBlocking {
        val dispatcher = CoachDispatcher(minIntervalMs = 0) {
            throw RuntimeException("断网")
        }
        val result = dispatcher.request(report(), now = 0L)
        assertEquals("local", result.provider)
        assertTrue("兜底也要给出提示", result.tips.isNotEmpty())
        assertTrue(
            "3° 倾斜应出现在兜底提示里",
            result.tips.any { it.contains("地平线") || it.contains("回正") }
        )
    }

    @Test
    fun poseModeConvertsAnglesToWords() {
        val result = CoachDispatcher.localFallback(
            report(tilt = 0f, rules = emptyList()),
            mode = "pose",
            poseDeltas = mapOf("left_arm" to 26f, "head" to 4f)
        )
        assertTrue(result.tips.first().contains("左臂"))
        assertTrue(result.tips.first().contains("抬高"))
        assertTrue(result.tips.first().contains("26"))
    }

    @Test
    fun quantizedKeyIgnoresSubPixelChanges() {
        val a = CoachDispatcher.keyOf(report(x = 0.181f), "compose", emptyMap())
        val b = CoachDispatcher.keyOf(report(x = 0.184f), "compose", emptyMap())
        assertEquals("同一 10% 档位内不该触发请求", a, b)

        val c = CoachDispatcher.keyOf(report(x = 0.26f), "compose", emptyMap())
        assertTrue("跨档位的位移必须触发请求", a != c)
    }

    @Test
    fun perMinuteCapStopsRunawayRequests() = runBlocking {
        var hits = 0
        val dispatcher = CoachDispatcher(minIntervalMs = 0, minChangedIntervalMs = 0, maxPerMinute = 2) {
            hits++
            CoachResponse(tips = listOf("ok"), provider = "remote")
        }
        // 每次都在动，间隔足够，但仍然不允许超过 2 次/分钟
        dispatcher.request(report(x = 0.1f), now = 0L)
        dispatcher.request(report(x = 0.3f), now = 2_000L)
        dispatcher.request(report(x = 0.5f), now = 4_000L)
        assertEquals(2, hits)
        // 过了窗口就恢复
        dispatcher.request(report(x = 0.7f), now = 61_500L)
        assertEquals(3, hits)
    }
}
