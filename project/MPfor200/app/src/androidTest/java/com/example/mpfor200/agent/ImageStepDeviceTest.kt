package com.example.mpfor200.agent

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.platform.app.InstrumentationRegistry
import com.example.mpfor200.imaging.ImageAnalyzer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** 用小尺寸灰阶条纹跑真实分析器和选图逻辑。横向差分可单独引入噪声。 */
class ImageStepDeviceTest {
    private fun stripes(mean: Int, amplitude: Int, expected: Int, jitter: Int = 0): Bitmap {
        val pixels = IntArray(64) { i ->
            val y = mean + (if (i / 8 % 2 == 0) amplitude else -amplitude) +
                (if (i % 2 == 0) jitter else -jitter)
            Color.rgb(y, y, y)
        }
        return Bitmap.createBitmap(pixels, 8, 8, Bitmap.Config.ARGB_8888).also {
            assertEquals(expected, ImageAnalyzer.analyze(it).qualityScore)
        }
    }

    private fun context(): ToolContext {
        val original = stripes(43, 36, 80)
        return ToolContext(
            workDir = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir,
            original = original,
            current = original.copy(Bitmap.Config.ARGB_8888, true),
            stats = ImageAnalyzer.analyze(original),
            preferredStyle = null
        )
    }

    private fun checkRollback(retry: Bitmap, reason: String) = runBlocking {
        val ctx = context()
        val kept = ctx.current
        val stats = ctx.stats
        val first = stripes(233, 5, 60)
        var attempts = 0
        val result = applyImageStep(ctx, ToolOutcome.Success(first)) {
            attempts++
            assertSame(kept, ctx.current)
            assertSame(stats, it)
            ToolOutcome.Success(retry)
        }
        assertEquals(1, attempts)
        assertTrue((result as ToolOutcome.Skip).reason.contains(reason))
        assertSame(kept, ctx.current)
        assertSame(stats, ctx.stats)
        assertFalse(kept.isRecycled)
        assertFalse(ctx.original.isRecycled)
        assertTrue(first.isRecycled)
        assertTrue(retry.isRecycled)
    }

    @Test fun v07Keeps80After60And65() = checkRollback(stripes(18, 7, 65), "80 → 60 → 65")

    @Test fun noisy81CannotReplace80() = checkRollback(stripes(55, 47, 81, jitter = 4), "噪声")

    @Test fun unknownStatsCannotReplace80() =
        checkRollback(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888), "评价不可用")

    @Test fun clean81Replaces80AndOnlyReturnsAcceptedMetrics() = runBlocking {
        val ctx = context()
        val old = ctx.current
        val first = stripes(233, 5, 60)
        val second = stripes(41, 40, 81)
        val result = applyImageStep(ctx, ToolOutcome.Success(first, metrics = "first")) {
            ToolOutcome.Success(second, metrics = "second")
        } as ToolOutcome.Success
        assertSame(second, ctx.current)
        assertEquals(81, ctx.stats?.qualityScore)
        assertEquals("second", result.metrics)
        assertTrue(result.note.contains("80 → 60 → 81"))
        assertTrue(first.isRecycled && old.isRecycled)
        assertFalse(ctx.original.isRecycled || second.isRecycled)
    }

    @Test fun noBaselineOrFailedRetryLeavesWorkingCopyIntact() = runBlocking {
        val ctx = context()
        val kept = ctx.current
        val stats = ctx.stats
        for (outcome in listOf(ToolOutcome.Failure("test"), ToolOutcome.Skip("test"),
            ToolOutcome.Success(), ToolOutcome.Success(kept), ToolOutcome.Success(ctx.original))) {
            val first = stripes(233, 5, 60)
            val result = applyImageStep(ctx, ToolOutcome.Success(first)) { outcome }
            assertTrue(result is ToolOutcome.Skip)
            assertSame(stats, ctx.stats)
            assertSame(kept, ctx.current)
            assertTrue(first.isRecycled)
            assertFalse(kept.isRecycled || ctx.original.isRecycled)
        }
        ctx.stats = null
        val first = stripes(41, 40, 81)
        val result = applyImageStep(ctx, ToolOutcome.Success(first)) { error("不应重试") }
        assertTrue((result as ToolOutcome.Skip).reason.contains("处理前评价不可用"))
        assertSame(kept, ctx.current)
        assertTrue(first.isRecycled)
    }

    @Test fun goodFirstPassAndUnguardedToolsNeedNoRetry() = runBlocking {
        val ctx = context()
        val first = stripes(41, 40, 81)
        val accepted = applyImageStep(ctx, ToolOutcome.Success(first)) { error("不应重试") }
        assertTrue(accepted is ToolOutcome.Success)
        assertSame(first, ctx.current)
        val other = stripes(233, 5, 60)
        assertTrue(applyImageStep(ctx, ToolOutcome.Success(other)) is ToolOutcome.Success)
        assertSame(other, ctx.current)
        assertEquals(60, ctx.stats?.qualityScore)
        assertTrue(first.isRecycled)
        assertFalse(ctx.original.isRecycled || other.isRecycled)
    }

    @Test fun cancelledRetryPropagatesAndReleasesOnlyCandidate() = runBlocking {
        val ctx = context()
        val kept = ctx.current
        val first = stripes(233, 5, 60)
        try {
            applyImageStep(ctx, ToolOutcome.Success(first)) { throw CancellationException("stop") }
            fail("取消信号应传给编排器")
        } catch (e: CancellationException) {
            assertEquals("stop", e.message)
        }
        assertSame(kept, ctx.current)
        assertTrue(first.isRecycled)
        assertFalse(kept.isRecycled || ctx.original.isRecycled)
    }
}
