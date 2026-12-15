package com.example.mpfor200.imaging

import com.example.mpfor200.server.AgentComposeResponse
import com.example.mpfor200.server.AgentFraming
import org.junit.Assert.*
import org.junit.Test

class PortraitTargetTest {
    private val w = 120
    private val h = 160
    private val pixels = IntArray(w * h) { i ->
        if (i % w in 50..70 && i / w in 41..74) 0xffede0d1.toInt() else 0xff202020.toInt()
    }
    private val face = EyePair(0.5f, 0.40f, 0.06f, 0.89f)
    private fun people(vararg faces: EyePair) = PortraitTarget.estimate(faces.toList(), 0.75f)
    private val single = people(face)!!
    private val group = people(face, face.copy(x = 0.78f))!!

    private fun stable(target: PortraitTarget?, guide: CompositionGuide, start: Int = 1): GuideState {
        var state = GuideState()
        repeat(12) { state = guide.analyze(pixels, w, h, (start + it) * 100L, target) }
        return state
    }

    @Test fun lowConfidenceAndMissingFacesNeverStartZoomOrNetwork() {
        assertNull(people(face.copy(confidence = 0.15f)))
        assertNull(people(face.copy(spacing = Float.NaN)))
        assertNull(people(face.copy(x = 1.05f)))
        val state = stable(null, CompositionGuide(1f, 6f, true, true))
        assertEquals(GuideStage.NO_FACE, state.stage)
        assertNull(state.plan)
        assertNull(state.review)
    }

    @Test fun singlePortraitLeavesHeadroomAndTracksEyesInsteadOfBackground() {
        val guide = CompositionGuide(1f, 6f, true, false)
        val state = stable(single, guide)
        val crop = state.plan!!.crop!!
        assertTrue(single.containsAll(crop))
        assertEquals(0.36f, (face.y - crop.top) / crop.height, 0.005f)
        val moved = guide.analyze(pixels, w, h, 1300, people(face.copy(x = 0.56f)))
        assertEquals(state.marker!!.first + 0.06f, moved.marker!!.first, 0.001f)
    }

    @Test fun enteringSecondPersonOrLostFaceImmediatelyDisarmsZoom() {
        val guide = CompositionGuide(1f, 8f, true, false)
        val centered = people(face.copy(y = 0.40f))!!
        val state = stable(centered, guide)
        assertEquals(GuideStage.ALIGNED, state.stage)
        val next = guide.analyze(pixels, w, h, 1300, group)
        assertFalse(next.aligned)
        assertNull(next.plan)
        assertEquals(1f, next.captureZoom(1f, 1f), 0.001f)
        assertEquals(GuideStage.KEEP, stable(group, guide, 14).stage)
        val absent = guide.analyze(pixels, w, h, 2600)
        assertEquals(GuideStage.NO_FACE, absent.stage)
        assertNull(absent.plan)
    }

    @Test fun groupAndEdgeFacesRejectEvenACloudCrop() {
        val cloud = AgentComposeResponse(AgentFraming(listOf(0.1f, 0.1f, 0.75f, 0.75f), 1.3f, "cloud"))
        for (target in listOf(group, people(face.copy(y = 0.07f))!!, people(face.copy(x = 0.96f))!!)) {
            val state = stable(target, CompositionGuide(1f, 6f, true, false))
            assertEquals(GuideStage.KEEP, state.stage)
            val plan = FramingPlan.choose(state.report!!, 1f, 6f, true, cloud)
            assertNull(plan.crop)
            assertFalse(plan.cloud)
            assertEquals(1f, plan.targetZoom, 0f)
        }
    }

    @Test fun pendingSinglePortraitReviewCannotOverrideAGroup() {
        val guide = CompositionGuide(1f, 6f, true, true)
        val first = stable(single, guide)
        assertNotNull(first.review)
        val second = stable(group, guide, 13)
        assertNull(second.review)
        assertNull(second.plan!!.crop)
    }
}
