package com.example.mpfor200.imaging

import com.example.mpfor200.server.AgentComposeResponse
import com.example.mpfor200.server.AgentFraming
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class CompositionGuideTest {
    private val w = 120
    private val h = 160
    private val blank = IntArray(w * h) { 0xff282828.toInt() }
    private fun scene(x: Int = 60, y: Int = 80, size: Int = 22): IntArray {
        val image = blank.copyOf()
        for (dy in -size / 2..size / 2) for (dx in -size / 2..size / 2) {
            if (x + dx !in 0 until w || y + dy !in 0 until h) continue
            image[(y + dy) * w + x + dx] = when {
                dx < 0 && dy < 0 -> 0xffbd8416.toInt()
                dx > 4 && dy > 5 -> 0xffab5642.toInt()
                else -> 0xffeddfb9.toInt()
            }
        }
        return image
    }

    private val report = CompositionAnalyzer.analyze(scene(), w, h)
    private fun remote(
        crop: List<Float> = listOf(0.2f, 0.2f, 0.6f, 0.6f), source: String = "merged"
    ) = AgentComposeResponse(AgentFraming(crop, 3.2f, source), provider = "remote")

    private fun advance(guide: CompositionGuide, image: IntArray, first: Int = 1, count: Int = 12): GuideState {
        var state = GuideState()
        repeat(count) { state = guide.analyze(image, w, h, (it + first) * 100L) }
        return state
    }

    @Test fun noDetailCanNeverLockOrClaimGoodComposition() {
        val guide = CompositionGuide(1f, 8f, false, true)
        for (color in listOf(0xff101010, 0xff808080, 0xffff2222, 0xffffffff)) {
            val s = advance(guide, IntArray(w * h) { color.toInt() })
            assertEquals(GuideStage.LOW_DETAIL, s.stage)
            assertNull(s.review)
            assertNull(s.plan)
            assertEquals(0, s.report!!.score)
            assertNull(s.report.suggestedCrop)
        }
    }

    @Test fun edgeSubjectsAndFullWidthHorizonAreNotCropped() {
        val edge = CompositionAnalyzer.analyze(scene(6, 28), w, h)
        assertNull(edge.framing)
        assertNull(edge.suggestedCrop)
        val horizon = IntArray(w * h) { if (it / w < 70) 0xff606060.toInt() else 0xff999999.toInt() }
        assertNull(CompositionAnalyzer.analyze(horizon, w, h).framing)
    }

    @Test fun zoomTargetsAnOffCenterDetailInsteadOfApplyingTheMinimumEverywhere() {
        val small = advance(CompositionGuide(1f, 6f, false, false), scene(39, 61, 16))
        val medium = advance(CompositionGuide(1f, 6f, false, false), scene(60, 80, 45))
        assertTrue(small.plan!!.targetZoom >= 2f)
        assertTrue(small.plan.targetZoom > medium.plan!!.targetZoom)
        assertEquals(GuideStage.TRACKING, small.stage)
        assertEquals(39f / w, small.marker!!.first, 0.025f)
        assertEquals(61f / h, small.marker.second, 0.025f)
        assertEquals(1f, small.captureZoom(1f, 1f), 0f)
    }

    @Test fun aSingleOutlierCannotChangeTheLockedZoom() {
        val session = ComposeSession(framesToLock = 4)
        assertNotNull(report.framing)
        repeat(3) { assertFalse(session.onReport(report)) }
        assertTrue(session.onReport(report.copy(framing = null)))
        assertEquals(report.framing, session.framing)
    }

    @Test fun alternatingSubjectsDoNotLockEvenWithStableBrightness() {
        val session = ComposeSession(framesToLock = 4)
        repeat(20) {
            assertFalse(session.onReport(report.copy(subjectX = if (it % 2 == 0) 0.1f else 0.8f)))
        }
    }

    @Test fun offlineCenteredSubjectAlignsAndOcclusionImmediatelyCancelsAlignment() {
        val guide = CompositionGuide(1f, 8f, false, false)
        val state = advance(guide, scene())
        assertEquals(GuideStage.ALIGNED, state.stage)
        assertFalse(state.plan!!.cloud)
        assertEquals(0.5f, state.marker!!.first, 0.01f)
        assertEquals(0.5f, state.marker.second, 0.01f)
        assertNull(state.review)
        val lost = guide.analyze(blank, w, h, 1300)
        assertEquals(GuideStage.LOST, lost.stage)
        assertFalse(lost.aligned)
        assertNull(lost.marker)
        assertEquals(1f, lost.captureZoom(1f, 1f), 0f)
        assertEquals(GuideStage.LOW_DETAIL, advance(guide, blank, 14).stage)
        assertEquals(GuideStage.ALIGNED, advance(guide, scene(), 26).stage)
    }

    @Test fun targetMovesByTheActualTranslationAndNotToTheTexturedCorner() {
        val guide = CompositionGuide(1f, 8f, false, false)
        val state = advance(guide, scene(41, 68))
        val crop = state.plan!!.crop
        assertEquals(crop.centerX, state.marker!!.first, 0.005f)
        assertEquals(crop.centerY, state.marker.second, 0.005f)
        val moved = guide.analyze(scene(46, 71), w, h, 1300)
        assertEquals(crop.centerX + 5f / w, moved.marker!!.first, 0.01f)
        assertEquals(crop.centerY + 3f / h, moved.marker.second, 0.01f)
    }

    @Test fun nullClientOrInvalidCloudCropAlwaysUsesTheLockedLocalGeometry() {
        assertNotNull(report.framing)
        val invalid = listOf(
            AgentComposeResponse(tips = listOf("旧场景建议"), provider = "remote"),
            remote(source = "client"), remote(source = "client-fallback"), remote(source = "client-rejected-cloud"),
            remote(listOf(Float.NaN, 0.2f, 0.6f)), remote(listOf(0f, 0f, Float.POSITIVE_INFINITY)),
            remote(listOf(0f, 0f)), remote(listOf(0.1f, 0.2f, 0.9f)), remote(listOf(0f, 0f, 0.4f, 0.9f)),
            remote(listOf(0f, 0f, 0.34f)), remote(listOf(0f, 0f, -0.5f))
        )
        for (bad in invalid) {
            val choice = FramingPlan.choose(report, 1f, 10f, bad)
            assertFalse(choice.cloud)
            assertEquals(report.framing!!.width, choice.crop.width, 0.001f)
            assertFalse(choice.tip.contains("旧场景"))
        }
    }

    @Test fun fullFrameCloudStillTightensAndEmptyTipsDoNotDiscardValidGeometry() {
        val keep = FramingPlan.choose(report, 2f, 8f, remote(listOf(0f, 0f, 1f)))
        assertFalse(keep.cloud)
        assertEquals(report.framing!!.width, keep.crop.width, 0.0001f)
        assertTrue(keep.targetZoom > 2.2f)
        val plan = FramingPlan.choose(report, 2f, 8f, remote())
        assertTrue(plan.cloud)
        assertEquals(2f / 0.6f, plan.targetZoom, 0.001f)
        assertTrue(plan.tip.isNotBlank())
    }

    @Test fun respectsExistingZoomAndNeverCropsTwice() {
        val choice = FramingPlan.choose(report, 2f, 3f, remote())
        assertEquals(3f, choice.targetZoom, 0f)
        assertEquals(2f / 3, choice.crop.width, 0.001f)
        val state = GuideState(GuideStage.ALIGNED, plan = choice)
        assertEquals(1.5f, state.captureZoom(1f, 2f), 0.001f)
        assertEquals(1.2f, state.copy(stage = GuideStage.ZOOMING).captureZoom(1f, 2.5f), 0.001f)
        assertEquals(1f, state.copy(stage = GuideStage.READY).captureZoom(1f, 3f), 0.001f)
        assertEquals(1f, state.copy(stage = GuideStage.TRACKING).captureZoom(1f, 2f), 0.001f)
        val maxed = FramingPlan.choose(report, 12f, 8f, remote())
        assertEquals(1.1f, maxed.crop.zoom, 0.0001f)
        assertEquals(13.2f, maxed.targetZoom, 0.0001f)
        assertEquals(1.65f, GuideState(GuideStage.READY, plan = maxed).captureZoom(1.5f, 8f), 0.0001f)
    }

    @Test fun timeoutAndNetworkFailureNeedOnlyOneRequest() = runBlocking {
        for (timeout in listOf(true, false)) {
            val guide = CompositionGuide(1f, 8f, false, true)
            val pending = advance(guide, scene())
            assertEquals(GuideStage.REVIEWING, pending.stage)
            var calls = 0
            pending.review!!.resolve(100) {
                calls++
                if (timeout) delay(5000)
                throw java.io.IOException("offline")
            }
            val local = advance(guide, scene(), 13)
            assertEquals(1, calls)
            assertFalse(local.plan!!.cloud)
            assertEquals(GuideStage.ALIGNED, local.stage)
        }
    }

    @Test fun cancellationDoesNotTurnIntoFallback() = runBlocking {
        val pending = advance(CompositionGuide(1f, 8f, false, true), scene()).review!!
        try {
            pending.resolve { throw CancellationException("reset") }
            fail("取消必须传播给调用方")
        } catch (_: CancellationException) {
            assertNull(pending.result)
        }
    }

    @Test fun delayedCloudResultCannotRestoreAnOldScene() = runBlocking {
        val guide = CompositionGuide(1f, 8f, false, true)
        val old = advance(guide, scene()).review!!
        val dark = advance(guide, blank, 13, 4)
        assertNull(dark.review)
        old.resolve { remote() }
        val local = advance(guide, scene(41, 68), 17)
        assertFalse(local.plan!!.cloud)
        assertNull(local.review)
        assertTrue(abs(local.plan.crop.centerX - 0.5f) > 0.025f)
    }

    @Test fun noUniqueAnchorStillProducesAndAppliesARealCrop() {
        val horizon = IntArray(w * h) { if (it / w < 70) 0xff606060.toInt() else 0xff999999.toInt() }
        val state = advance(CompositionGuide(1f, 1f, false, false), horizon, count = 22)
        assertEquals(GuideStage.ALIGNED, state.stage)
        assertEquals(1.1f, state.plan!!.targetZoom, 0.0001f)
        assertTrue(state.captureZoom(1f, 1f) > 1f)
    }

    @Test fun allValidReviewsLeadToInBoundsCropsIncludingAtHardwareLimit() {
        for (base in listOf(1f, 4.95f, 5f, 12f, 120f)) {
            for (x in listOf(0.01f, 0.35f, 0.95f)) for (side in listOf(0.34f, 0.91f, 0.95f, 1f, Float.NaN)) {
                val source = report.copy(subjectX = x, framing = null, subjectBox = CropRect(x - .04f, .3f, x + .04f, .45f))
                val plan = FramingPlan.choose(source, base, 5f, remote(listOf(0f, 0f, side)))
                assertTrue(plan.targetZoom >= base * 1.1f)
                assertTrue(plan.crop.left >= 0 && plan.crop.top >= 0 && plan.crop.right <= 1 && plan.crop.bottom <= 1)
                assertEquals(base, plan.crop.width * plan.targetZoom, 0.0001f)
            }
        }
    }

    @Test fun lockedSubjectMovesDuringReviewAndHoldingOffCenterNeverBypassesAlignment() = runBlocking {
        val guide = CompositionGuide(1f, 5f, false, true)
        val old = advance(guide, scene(), count = 7).review!!
        for (i in 1..4) {
            val state = guide.analyze(scene(60 + 5 * i), w, h, (7 + i) * 100L)
            assertSame(old, state.review)
        }
        old.resolve { remote() }
        val moving = guide.analyze(scene(80), w, h, 1200)
        assertTrue(moving.plan!!.cloud)
        assertEquals(0.5f + 20f / w, moving.marker!!.first, 0.015f)
        val settled = advance(guide, scene(80), 13, 35)
        assertEquals(GuideStage.TRACKING, settled.stage)
        assertEquals(1f, settled.captureZoom(1f, 1f), 0f)
        assertNotNull(settled.marker)
        for (i in 1..4) guide.analyze(scene(80 - i * 5), w, h, (47 + i) * 100L)
        val aligned = advance(guide, scene(60), 52, 8)
        assertEquals(GuideStage.ALIGNED, aligned.stage)
        assertTrue(aligned.captureZoom(1f, 1f) >= 1.1f)
        assertSame(moving.plan, aligned.plan)
        val shifted = guide.analyze(scene(66), w, h, 6000)
        assertFalse(shifted.aligned)
        assertEquals(1f, shifted.captureZoom(1f, 1f), 0f)
    }

    @Test fun briefOcclusionReacquiresOriginalPlanBeyondFirstSearchRadius() {
        val guide = CompositionGuide(1f, 8f, false, false)
        val before = advance(guide, scene())
        repeat(3) { assertEquals(GuideStage.LOST, guide.analyze(blank, w, h, 1300L + it * 100).stage) }
        val back = advance(guide, scene(80), 16, 4)
        assertSame(before.plan, back.plan)
        assertEquals(0.5f + 20f / w, back.marker!!.first, 0.015f)
    }

    @Test fun templateIsInvariantToExposureButRejectsRepeatedOrFlatPatterns() {
        val raw = FloatArray(w * h) { kotlin.random.Random(it).nextFloat() * 0.6f }
        val tracker = RegionTracker()
        tracker.init(raw, w, h, 0.5f, 0.5f, 0.09f)
        val brighter = FloatArray(w * h) { raw[it] * 0.9f + 0.23f }
        repeat(20) { assertEquals(0.5f to 0.5f, tracker.track(brighter, w, h)) }
        val stripes = FloatArray(w * h) { (it % 6) / 10f }
        tracker.init(stripes, w, h, 0.5f, 0.5f, 0.09f)
        assertNull(tracker.track(stripes, w, h))
        tracker.init(FloatArray(w * h) { 0.5f }, w, h, 0.5f, 0.5f, 0.09f)
        assertFalse(tracker.initialized)
    }

    @Test fun cloudFirstAcceptsValidSemanticCloudCropEvenWhenDifferentFromLocalEstimate() {
        val cloudResponse = remote(crop = listOf(0.08f, 0.12f, 0.45f, 0.45f), source = "cloud")
        val plan = FramingPlan.choose(report, 1f, 8f, cloudResponse)
        assertTrue(plan.cloud)
        assertEquals(1f / 0.45f, plan.targetZoom, 0.01f)
    }
}
