package com.example.mpfor200.imaging

import com.example.mpfor200.imaging.pose.SceneTransform
import com.example.mpfor200.server.AgentComposeResponse
import com.example.mpfor200.server.AgentFraming
import com.example.mpfor200.server.AgentGround
import com.example.mpfor200.server.AgentPose
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class PortraitTargetTest {
    private val w = 120
    private val h = 160
    private val random = Random(4283)
    private val pixels = IntArray(w * h) { 0xff000000.toInt() or (random.nextInt(255) * 0x010101) }
    private val face = EyePair(0.5f, 0.40f, 0.06f, 0.89f)
    private fun people(vararg faces: EyePair) = PortraitTarget.estimate(faces.toList(), 0.75f)
    private val single = people(face)!!
    private val group = people(face, face.copy(x = 0.78f))!!

    private fun stable(target: PortraitTarget?, guide: CompositionGuide, start: Int = 1): GuideState {
        var state = GuideState()
        repeat(12) { state = guide.analyze(pixels, w, h, (start + it) * 100L, target) }
        return state
    }

    private fun shifted(dx: Int, dy: Int) = IntArray(w * h) { i ->
        val x = i % w - dx
        val y = i / w - dy
        if (x in 0 until w && y in 0 until h) pixels[y * w + x] else 0xff444444.toInt()
    }

    @Test fun missingFacesCanRecommendFromSceneWithoutInventingABody() {
        assertNull(people(face.copy(confidence = 0.15f)))
        assertNull(people(face.copy(spacing = Float.NaN)))
        assertNull(people(face.copy(x = 1.05f)))
        val state = stable(null, CompositionGuide(1f, 6f, true, false))
        assertFalse(state.recommendation!!.matched)
        assertNull(state.recommendation!!.ground)
        assertNull(state.recommendation!!.anchor)
        assertNull(state.plan)
        assertNull(state.review)
    }

    @Test fun neitherBodyMovementNorTimeCanMoveTheReferenceOrArmZoom() {
        val guide = CompositionGuide(2f, 8f, true, false)
        val source = stable(single, guide)
        val fixed = checkNotNull(source.recommendation)
        assertEquals(face.x, fixed.anchor!!.x, 0.001f)
        for (i in 13..68) {
            val target = when (i % 4) {
                0 -> people(face.copy(x = 0.2f))
                1 -> people(face.copy(x = 0.8f))
                2 -> group
                else -> null
            }
            val state = guide.analyze(pixels, w, h, i * 100L, target)
            assertSame(fixed, state.recommendation)
            assertEquals(SceneTransform(), state.scene)
            assertEquals(GuideStage.PLACING, state.stage)
            assertNull(state.marker)
            assertNull(state.plan)
            assertNull(state.review)
            assertEquals(1.35f, state.captureZoom(1.35f, 2f), 0f)
        }
    }

    @Test fun portraitWaitsForStillnessAndKeepsTheOriginalBackgroundDuringInference() = runBlocking {
        val guide = CompositionGuide(1f, 6f, true, true)
        repeat(12) {
            val moving = guide.analyze(shifted(it, 0), w, h, it * 100L)
            assertNull(moving.recommendation)
            assertNull(moving.review)
        }
        val request = checkNotNull(stable(null, guide, 12).review)
        val name = request.candidates!!.presets.first().pose.name
        assertTrue(request.portrait)
        assertNull(request.report.framing)
        val waiting = guide.analyze(shifted(-6, 3), w, h, 2400)
        assertSame(request, waiting.review)
        request.resolve {
            AgentComposeResponse(
                framing = AgentFraming(listOf(0.25f, 0.25f, 0.5f, 0.5f), 2f, "cloud"),
                pose = AgentPose(name, 0.5f, AgentGround("path", listOf(0.12f,0.68f,0.88f,0.96f),0.62f,0.87f))
            )
        }
        val pinned = guide.analyze(shifted(-12, 6), w, h, 2500)
        assertEquals(name, pinned.recommendation!!.preset.pose.name)
        assertNotNull(pinned.recommendation!!.ground)
        assertEquals(-12f / w, pinned.scene!!.dx, 0.003f)
        assertEquals(6f / h, pinned.scene!!.dy, 0.003f)
        assertNull(pinned.plan)
        assertNull(pinned.marker)
        val entered = guide.analyze(shifted(-18, 7), w, h, 2600, single)
        assertSame(pinned.recommendation, entered.recommendation)
        assertEquals(-18f / w, entered.scene!!.dx, 0.003f)
        val unrelated = IntArray(w * h) { 0xff000000.toInt() or random.nextInt(0xffffff) }
        for (i in 27..43) {
            val lost = guide.analyze(unrelated, w, h, i * 100L)
            assertEquals(GuideStage.LOST, lost.stage)
            assertNull(lost.scene)
            assertNull(lost.recommendation!!.ground)
            assertNull(lost.review)
        }
        val back = guide.analyze(pixels, w, h, 4400, single)
        assertEquals(SceneTransform(), back.scene)
        assertSame(pinned.recommendation, back.recommendation)
        assertNull(back.review)
    }

    @Test fun existingPersonIgnoresAnyCloudRequestToRepositionOrZoom() = runBlocking {
        val guide = CompositionGuide(1f, 6f, true, true)
        val request = stable(single, guide).review!!
        val name = request.candidates!!.presets.first().pose.name
        request.resolve {
            AgentComposeResponse(AgentFraming(listOf(0.2f, 0.2f, 0.6f, 0.6f), 1.67f, "cloud"),
                pose = AgentPose(name, 0.3f, AgentGround("path", listOf(0.1f,0.7f,0.8f,0.94f),0.62f,0.84f)))
        }
        val result = stable(people(face.copy(x = 0.71f)), guide, 13)
        assertEquals(0.5f, result.recommendation!!.anchor!!.x, 0.001f)
        assertNull(result.recommendation!!.ground)
        assertNull(result.plan)
        assertEquals(1f, result.captureZoom(1f, 1f), 0f)
    }

    @Test fun groupHasNoInventedSinglePersonAndNoCrop() {
        val result = stable(group, CompositionGuide(1f, 8f, true, false))
        assertNull(result.recommendation!!.anchor)
        assertNull(result.recommendation!!.ground)
        assertNull(result.plan)
        assertNull(result.marker)
    }
}
