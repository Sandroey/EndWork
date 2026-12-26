package com.example.mpfor200.screens.vision

import com.example.mpfor200.camera.config.AspectRatioSpec
import com.example.mpfor200.camera.config.CameraUnifiedMode
import org.junit.Assert.*
import org.junit.Test

class VisionGeometryTest {
    @Test fun automaticToolsFollowLensAndModeWithoutShowingPhotoLabels() {
        val all = VisionTool.entries.toSet()
        val rear = setOf(VisionTool.Barcode, VisionTool.Text, VisionTool.Face)
        assertEquals(rear, liveTools(CameraUnifiedMode.PHOTO, false, all).toSet())
        assertEquals(rear + VisionTool.Mesh, liveTools(CameraUnifiedMode.PHOTO, true, all).toSet())
        assertEquals(listOf(VisionTool.Face), liveTools(CameraUnifiedMode.PORTRAIT, false, all))
        assertEquals(setOf(VisionTool.Face, VisionTool.Mesh), liveTools(CameraUnifiedMode.PORTRAIT, true, all).toSet())
        assertTrue(liveTools(CameraUnifiedMode.NIGHT, false, all).isEmpty())
        assertTrue(liveTools(CameraUnifiedMode.PHOTO, true, setOf(VisionTool.Labels)).isEmpty())
        assertTrue(liveTools(CameraUnifiedMode.PHOTO, false, all - VisionTool.Text).none { it == VisionTool.Text })
    }

    @Test fun scanAreaMatchesTheVisibleAspectMask() {
        for (mode in AspectRatioSpec.entries) {
            val frame = visionArea(1200, 1600, mode)
            assertEquals(.5f, frame.center.x, .0001f)
            assertEquals(.5f, frame.center.y, .0001f)
            assertTrue(frame.left >= 0 && frame.top >= 0 && frame.right <= 1 && frame.bottom <= 1)
            assertEquals(mode.previewAspect(), frame.width * 1200 / (frame.height * 1600), .0001f)
        }
        assertEquals(1f, visionArea(1210, 1480, AspectRatioSpec.FULL).height)
    }

    @Test fun scannedLinksOnlyOfferHttpOrHttps() {
        val url = "https://example.org/photo?q=12"
        assertEquals(url, webAddress(url))
        listOf("intent://example.org", "javascript:alert(1)", "file:///sdcard/file", "content://photo/1",
            "http://", "https://example.org@different.org", "4006381333931").forEach { assertNull(webAddress(it)) }
    }

    @Test fun commonLabelsAreTranslatedAndUnknownOnesRetained() {
        assertEquals("天空", labelName("Sky"))
        assertEquals("瀑布", labelName("Waterfall"))
        assertEquals("New label", labelName("New label"))
        assertEquals(setOf(VisionTool.Face, VisionTool.Mesh), VisionTool.entries.filter { it.portrait }.toSet())
    }
}
