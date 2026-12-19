package com.example.mpfor200.imaging

import com.example.mpfor200.camera.config.CameraUnifiedMode
import org.junit.Assert.*
import org.junit.Test

class CameraFilterTest {
    @Test fun catalogUsesSpecIdsAndShowsCloudOnlyLooksExclusivelyInCloud() {
        val localIds = CameraLook.options(false).map { it.id }
        val cloudIds = CameraLook.options(true).map { it.id }
        assertEquals((1..18).map { "S%02d".format(it) } + "F-01" + (1..11).map { "P-%02d".format(it) }, cloudIds)
        assertEquals(setOf("P-07", "P-08"), cloudIds.toSet() - localIds.toSet())
        assertEquals(cloudIds.size, cloudIds.toSet().size)
        assertEquals("S01", CameraLook.at(null).id)
        assertEquals("S01", CameraLook.at("retired").id)
        assertEquals("P-11", CameraLook.choices.single { it.backlightOnly }.id)
    }

    @Test fun oldSameStyleRequestsMapByLegacyMeaning() {
        val ids = PhotoStyle.ALL.indices.map { CameraLook.fromLegacyIndex(it).id }
        assertEquals(listOf("S04", "S07", "S14", "S02", "S06", "F-01", "S08", "S05"), ids)
        assertEquals("S01", CameraLook.fromLegacyIndex(-1).id)
    }

    @Test fun fastAlwaysUsesOriginalAndCloudOnlyDoesNotFallThroughToLocal() {
        for (look in CameraLook.options(true)) {
            for (cloud in listOf(false, true)) {
                val fast = CameraFilter.select(CameraUnifiedMode.FAST, look.id, cloud)
                assertTrue(fast.isOriginal)
                assertFalse(fast.cloud)
                val photo = CameraFilter.select(CameraUnifiedMode.PHOTO, look.id, cloud)
                assertEquals(look == CameraLook.original || (look.cloudOnly && !cloud), photo.isOriginal)
                assertEquals(cloud && look != CameraLook.original, photo.cloud)
            }
        }
    }

    @Test fun promptsCoverAllStylesAndUseSixParagraphsWithoutSceneCreation() {
        for (look in CameraLook.choices) {
            val prompt = CameraPrompts.forLook(look)
            assertTrue("${look.id} prompt length ${prompt.length}", prompt.length in 200..420)
            assertEquals(6, prompt.split("\n\n").size)
            assertTrue(prompt.contains("禁止添加、删除、复制或替换"))
            assertTrue(prompt.contains("文字和标识"))
            assertTrue(prompt.contains("保持原图画幅"))
        }
        assertTrue(CameraPrompts.forLook(CameraLook.at("P-08")).contains("没有明显拖影则维持静态形态"))
        assertTrue(CameraPrompts.forLook(CameraLook.at("P-10")).contains("未亮的窗户保持原状"))
    }

    @Test fun backlightGateOnlyAcceptsUnderexposureOrStrongBacklight() {
        fun gray(y: Int) = 0xff000000.toInt() or (y shl 16) or (y shl 8) or y
        val backlit = IntArray(200) { if (it < 120) gray(36 + it / 10) else gray(210) }
        val dark = IntArray(200) { gray(36 + it / 10) }
        val normal = IntArray(200) { gray(84 + it / 3) }
        assertTrue(CameraTone.measure(backlit).needsBacklightRecovery)
        assertTrue(CameraTone.measure(dark).needsBacklightRecovery)
        assertFalse(CameraTone.measure(normal).needsBacklightRecovery)
        assertFalse(CameraTone.measure(IntArray(200) { gray(250) }).needsBacklightRecovery)
    }
}
