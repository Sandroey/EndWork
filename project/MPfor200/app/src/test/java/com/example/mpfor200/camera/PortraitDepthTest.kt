package com.example.mpfor200.camera

import com.example.mpfor200.camera.pipeline.PortraitAperture
import com.example.mpfor200.camera.pipeline.PortraitFocalLength
import com.example.mpfor200.camera.pipeline.PortraitMatte
import com.example.mpfor200.camera.pipeline.PortraitPlane
import com.example.mpfor200.camera.pipeline.PortraitRetouch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PortraitDepthTest {
    // 中间一列是蒙版漏掉的细发，左侧两格是头发内部，右侧是背景。
    private fun strandAlpha(confidence: Float, sameColor: Boolean = false): Float {
        val size = 15
        val center = size / 2
        val matte = PortraitMatte(size, size, FloatArray(size * size) { i ->
            when (i % size - center) {
                in -center..-2 -> confidence
                -1 -> .58f
                0 -> .25f
                else -> .05f
            }
        })
        val pixels = IntArray(size * size) { i ->
            val x = i % size
            if (sameColor || x <= center - 2 || x == center) 0x30241d else 0xd8d8d8
        }
        return matte.alignedBoundary(pixels, size, size)[center * size + center]
    }

    @Test fun similarColorsDoNotProduceAnArtificialContour() {
        val baseline = strandAlpha(.80f, sameColor = true)
        for (p in listOf(.84f, .87f, .9f, 1f)) {
            assertEquals(baseline, strandAlpha(p, sameColor = true), .001f)
        }
    }

    @Test fun thinStrandCorrectionFadesInAsSegmentationBecomesReliable() {
        var last = strandAlpha(.80f)
        assertTrue(last < .4f)
        for (i in 801..950) {
            val alpha = strandAlpha(i / 1000f)
            assertTrue(alpha >= last - .0001f && alpha - last < .02f)
            last = alpha
        }
        assertTrue(last > .87f)
    }

    @Test fun retouchPreservesTheFocusAndVisibleGapsOfTheSavedPhoto() {
        val person = PortraitRetouch.prompt(PortraitFocalLength.FACE, PortraitAperture.F14, PortraitPlane.PERSON)
        val background = PortraitRetouch.prompt(PortraitFocalLength.HALF_BODY, PortraitAperture.F28, PortraitPlane.BACKGROUND)
        val original = PortraitRetouch.prompt(PortraitFocalLength.FULL_BODY, PortraitAperture.F80, null)
        assertTrue(person.contains("焦点在人物"))
        assertTrue(person.contains("较浅的景深"))
        assertTrue(background.contains("前景人物按原片保持失焦"))
        assertTrue(background.contains("适度的虚化"))
        assertTrue(original.contains("不新增虚化"))
        for (prompt in listOf(person, background, original)) {
            assertTrue(prompt.length <= 2000)
            assertTrue(prompt.contains("发丝间") && prompt.contains("指缝") && prompt.contains("不要二次虚化"))
        }
    }

    @Test fun retouchUsesTheSelectedFocalLengthAndContinuousAperture() {
        for (focalLength in PortraitFocalLength.entries) {
            for (aperture in listOf(PortraitAperture.F14, PortraitAperture(.18f), PortraitAperture.F80)) {
                val plane = PortraitPlane.PERSON.takeIf { aperture.radiusFraction > 0f }
                val prompt = PortraitRetouch.prompt(focalLength, aperture, plane)
                assertTrue(prompt.contains("等效 ${focalLength.equivalentMm}mm（${focalLength.label}）"))
                assertTrue(prompt.contains("模拟光圈 ${aperture.label}。"))
                when (aperture) {
                    PortraitAperture.F80 -> assertTrue(prompt.contains("不新增虚化"))
                    PortraitAperture.F14 -> assertTrue(prompt.contains("较浅的景深"))
                    else -> assertTrue(prompt.contains("较轻的虚化"))
                }
            }
        }
        val noOverlay = PortraitRetouch.prompt(PortraitFocalLength.FACE, PortraitAperture.F14, null)
        assertTrue(noOverlay.contains("不新增虚化"))
        assertTrue(!noOverlay.contains("较浅的景深"))
    }
}
