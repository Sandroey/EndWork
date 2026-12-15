package com.example.mpfor200.imaging

import com.example.mpfor200.imaging.pose.*
import com.example.mpfor200.server.AgentComposeResponse
import com.example.mpfor200.server.AgentPose
import com.example.mpfor200.server.AgentGround
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class PoseRecommendationTest {
    private val w = 120
    private val h = 160
    private fun background(left: Boolean) = IntArray(w * h) {
        if ((it % w < w / 2) == left && it / w % 8 < 4) 0xff303030.toInt() else 0xffeeeeee.toInt()
    }

    private fun body(preset: PosePreset): BodyPose {
        val diagram = preset.diagram
        val scale = 0.72f / (diagram.bottom - diagram.top)
        fun map(p: Point3) = Point3(0.5f + p.x * scale * h / w, 0.13f + (p.y - diagram.top) * scale)
        return checkNotNull(BodyPose.from(diagram.joints.mapValues { map(it.value) }, map(diagram.eyes), w.toFloat() / h))
    }

    @Test fun matchesScaleIndependentLimbDirectionsAndMirrorInBothFramings() {
        val pixels = background(true)
        for (name in listOf("单臂向上", "俏皮单 V")) for (mirror in listOf(true, false)) {
            val preset = PosePreset(PoseLibrary.all.first { it.name == name }, PoseView.FRONT, mirror)
            val detected = body(preset)
            val report = CompositionAnalyzer.analyze(pixels, w, h).copy(portrait = detected.target)
            val candidates = PoseRecommender.shortlist(report, pixels, detected)
            val advice = candidates.choose(null)
            assertTrue(advice.matched)
            assertEquals(preset, advice.preset)
            assertTrue(candidates.presets.all { it.pose.upperOnly == preset.pose.upperOnly })
            assertEquals(advice, candidates.choose(AgentPose("未知动作", 0.33f)))
            assertEquals(advice, candidates.choose(AgentPose(name, Float.NaN)))
        }
    }

    @Test fun sceneFirstThenSkeletonCanReplaceItWithoutASecondRequest() = runBlocking {
        val image = background(true)
        val guide = CompositionGuide(1f, 6f, true, true)
        var state = GuideState()
        repeat(10) { state = guide.analyze(image, w, h, (it + 1) * 100L) }
        val review = checkNotNull(state.review)
        val choices = checkNotNull(review.candidates)
        assertTrue(choices.choose(null).x > 0.5f)
        val right = background(false)
        assertTrue(PoseRecommender.shortlist(CompositionAnalyzer.analyze(right, w, h), right, null).choose(null).x < 0.5f)
        review.resolve {
            AgentComposeResponse(pose = AgentPose(choices.presets.last().pose.name, 0.67f))
        }
        state = guide.analyze(image, w, h, 1100)
        assertEquals(choices.presets.last(), state.recommendation!!.preset)
        assertTrue(state.recommendation!!.cloud)
        assertEquals(0.67f, state.recommendation!!.x, 0f)
        assertNull(state.plan)
        assertNull(state.marker)
        assertEquals(GuideStage.PLACING, state.stage)
        assertEquals(1f, state.captureZoom(1f, 1f), 0f)
        assertNull(state.recommendation!!.ground)
        val detected = body(PosePreset(PoseLibrary.all.first { it.name == "单臂向上" }, PoseView.FRONT, true))
        repeat(14) { state = guide.analyze(image, w, h, (it + 12) * 100L, body = detected) }
        assertTrue(state.recommendation!!.matched)
        assertEquals("单臂向上", state.recommendation!!.preset.pose.name)
        assertNull(state.review)
        assertNull(state.plan)
        assertNotNull(state.recommendation!!.anchor)
        assertEquals(GuideStage.PLACING, state.stage)
        assertEquals(1f, state.captureZoom(1f, 1f), 0f)
    }

    @Test fun flatSceneDoesNotUploadAndOnlyOffersLocalStandIn() {
        val guide = CompositionGuide(1f, 6f, true, true)
        var state = GuideState()
        repeat(8) { state = guide.analyze(IntArray(w * h), w, h, 100L * it) }
        assertEquals(GuideStage.LOW_DETAIL, state.stage)
        assertNull(state.review)
        assertNull(state.plan)
        assertFalse(state.recommendation!!.matched)
        val advice = state.recommendation!!
        assertNull(advice.place(advice.preset.diagram, 0.75f))
    }

    @Test fun emptySpaceRequiresARealStandingSurfaceAndBothFeetInsideIt() {
        val image = background(true)
        val options = PoseRecommender.shortlist(CompositionAnalyzer.analyze(image, w, h), image, null)
        val pose = options.presets.first()
        val diagram = pose.diagram
        val zone = listOf(0.2f, 0.73f, 0.8f, 0.94f)
        val ground = AgentGround("path", zone, 0.64f, 0.87f)
        fun choice(g: AgentGround?) = options.choose(AgentPose(pose.pose.name, 0.67f, g))
        for (surface in listOf("wall", "water", "table", "bed", "chair", "none")) {
            assertNull(choice(ground.copy(surface = surface)).place(diagram, 0.75f))
        }
        assertNull(choice(null).place(diagram, 0.75f))
        assertNull(choice(ground.copy(feet_y = 0.99f)).place(diagram, 0.75f))
        assertNull(choice(ground.copy(feet_y = null)).place(diagram, 0.75f))
        assertNull(choice(ground.copy(zone = listOf(.2f,.73f,.56f,.94f))).ground)
        assertNull(choice(ground.copy(zone = listOf(0.1f, 0.2f, 0.8f, 0.35f))).place(diagram, 0.75f))
        val advice = choice(ground)
        // 模型所选的开腿动作越过右边界，应固定原位置并换为脚距更小的动作。
        assertNotEquals(pose, advice.preset)
        assertEquals(0.67f, advice.x, 0f)
        val selected = advice.preset.diagram
        val layout = checkNotNull(advice.place(selected, 0.75f))
        val bottom = layout.cy + layout.scale * (selected.bottom - selected.top) / 2
        assertEquals(ground.feet_y!!, bottom, 0.001f)
        for (shoe in selected.shoes) {
            fun x(u: Float) = layout.cx + (u - (selected.left + selected.right) / 2) * layout.scale / 0.75f
            assertTrue(x(shoe.a.x - shoe.from) >= zone[0] && x(shoe.a.x + shoe.from) <= zone[2])
            assertTrue(x(shoe.b.x - shoe.to) >= zone[0] && x(shoe.b.x + shoe.to) <= zone[2])
        }
    }

    @Test fun existingBodyOverridesConflictingRemotePositionAndKeepsTheEyeAnchor() {
        val preset = PosePreset(PoseLibrary.all.first { it.name == "单臂向上" }, PoseView.FRONT, false)
        val observed = body(preset)
        val image = background(true)
        val report = CompositionAnalyzer.analyze(image, w, h).copy(portrait = observed.target)
        val options = PoseRecommender.shortlist(report, image, observed)
        val advice = options.choose(AgentPose(preset.pose.name, 0.7f))
        assertTrue(advice.x < 0.6f)
        val diagram = advice.preset.diagram
        val layout = checkNotNull(advice.place(diagram, 0.75f))
        val x = layout.cx + (diagram.eyes.x - (diagram.left + diagram.right) / 2) * layout.scale / 0.75f
        val y = layout.cy + (diagram.eyes.y - (diagram.top + diagram.bottom) / 2) * layout.scale
        assertEquals(observed.target.eyesX, x, 0.01f)
        assertEquals(observed.target.eyesY, y, 0.01f)
    }

    @Test fun sceneChangeRemovesTheOldLandingSpotImmediately() = runBlocking {
        val image = background(true)
        val guide = CompositionGuide(1f, 4f, true, true)
        var state = GuideState()
        repeat(10) { state = guide.analyze(image, w, h, it * 100L) }
        val review = checkNotNull(state.review)
        val option = checkNotNull(review.candidates).presets.first()
        review.resolve {
            val site = AgentGround("floor", listOf(.12f, .68f, .88f, .94f), .65f, .86f)
            AgentComposeResponse(pose = AgentPose(option.pose.name, .5f, site))
        }
        val result = guide.analyze(image, w, h, 1000L)
        assertNotNull(result.recommendation!!.ground)
        val hidden = guide.analyze(IntArray(w * h), w, h, 1100L)
        assertNull(hidden.recommendation!!.ground)
        assertEquals(1f, hidden.captureZoom(1f, 1f), 0f)
    }
}
