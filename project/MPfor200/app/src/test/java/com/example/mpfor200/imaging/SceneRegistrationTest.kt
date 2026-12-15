package com.example.mpfor200.imaging

import com.example.mpfor200.imaging.pose.SceneRegistration
import com.example.mpfor200.imaging.pose.SceneTransform
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

class SceneRegistrationTest {
    private val w = 120
    private val h = 160
    private val random = Random(514)
    private val image = FloatArray(w * h) { random.nextFloat() }
    private val reference = FloatArray(w * h) { i ->
        if (i % w == 0 || i < w) image[i]
        else (image[i] + image[i - 1] + image[i - w] + image[i - w - 1]) * 0.25f
    }

    private fun moved(scale: Float, angle: Float): FloatArray {
        val a = cos(angle) / scale
        val b = sin(angle) / scale
        return FloatArray(w * h) { i ->
            val dx = i % w - w / 2
            val dy = i / w - h / 2
            val x = a * dx + b * dy + w / 2
            val y = -b * dx + a * dy + h / 2
            val p = y.toInt() * w + x.toInt()
            val u = x - x.toInt()
            val v = y - y.toInt()
            if (x < 0 || y < 0 || x >= w - 1 || y >= h - 1) 0f
            else (reference[p] * (1 - u) + reference[p + 1] * u) * (1 - v) +
                (reference[p + w] * (1 - u) + reference[p + w + 1] * u) * v
        }
    }

    @Test fun rotationAndApproachTransformTheOriginalFootPositionWithoutClamping() {
        val scene = SceneRegistration(w, h)
        scene.lock(reference, null)
        for (i in 1..5) {
            val scale = 1f + 0.041f * i
            val angle = i * 0.023f
            val transform = checkNotNull(scene.track(moved(scale, angle), null)) { "frame $i" }
            val expectedX = 0.5f + scale * (0.17f * cos(angle) - 0.36f / 0.75f * sin(angle))
            val expectedY = 0.5f + scale * (0.17f * 0.75f * sin(angle) + 0.36f * cos(angle))
            assertEquals(expectedX, transform.x(0.67f, 0.86f, 0.75f), 0.013f)
            assertEquals(expectedY, transform.y(0.67f, 0.86f, 0.75f), 0.013f)
            assertEquals(scale, transform.scale, 0.014f)
        }
        assertEquals(SceneTransform(), scene.track(reference, null))
    }

    @Test fun aManualZoomChangeReusesTheOriginalFeaturesAndCanReturnToWide() {
        val scene = SceneRegistration(w, h)
        scene.lock(reference, null)
        val zoomed = checkNotNull(scene.track(moved(2f, 0f), null, 2f))
        assertEquals(0.72f, zoomed.x(0.61f, 0.65f, 0.75f), 0.01f)
        assertEquals(0.8f, zoomed.y(0.61f, 0.65f, 0.75f), 0.01f)
        assertNull(scene.track(image, null, 10f))
        assertEquals(SceneTransform(), scene.track(reference, null, 1f))
    }

    @Test fun movingForegroundCannotDragTheBackgroundOrStealTheAnchor() {
        val scene = SceneRegistration(w, h)
        fun person(x: Float) = PortraitTarget(1, x, 0.25f, CropRect(x - .07f,.15f,x + .07f,.34f),
            CropRect(x - .15f,.15f,x + .15f,.9f))
        fun frame(cx: Int) = FloatArray(w * h) {
            val x = it % w
            if (x in cx - 17..cx + 17 && it / w in 24..143) image[it - cx + 50] else reference[it]
        }
        scene.lock(frame(40), person(40f / w))
        val recovered = checkNotNull(scene.track(frame(51), person(51f / w)))
        assertEquals(0f, recovered.dx, 0.003f)
        assertEquals(0f, recovered.dy, 0.003f)
        assertNull(scene.track(FloatArray(w * h), null))
        assertNotNull(scene.track(frame(40), null))
    }
}
