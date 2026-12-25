package com.example.mpfor200.screens.ai

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.ContentScale
import com.example.mpfor200.ui.effects.mosaicBounds
import org.junit.Assert.*
import org.junit.Test

class DotIntentTest {
    @Test fun photoBoundsRespectLetterboxingAndRotation() {
        val view = Size(1200f, 2700f)
        assertEquals(Size(1200f, 900f), mosaicBounds(view, Size(4f, 3f), ContentScale.Fit))
        assertEquals(Size(1200f, 1600f), mosaicBounds(view, Size(3f, 4f), ContentScale.Fit))
        assertEquals(Size(675f, 2700f), mosaicBounds(view, Size(1f, 4f), ContentScale.Fit))
        assertNull(mosaicBounds(view, Size.Unspecified, ContentScale.Fit))
        assertEquals(view, mosaicBounds(view, Size.Unspecified, ContentScale.Crop))
    }

    @Test fun settingsAndPhotoAreDistinct() {
        assertEquals(AppShortcut.Dark, appShortcutFor("我想要深色模式"))
        assertEquals(AppShortcut.ThemeMenu, appShortcutFor("深色模式在哪里？"))
        assertNull(appShortcutFor("我想拍摄夜景"))
        assertEquals(CapturePreset.Night, capturePresetFor("我想拍摄夜景"))
        assertEquals(CapturePreset.Portrait, capturePresetFor("帮我拍一张人像"))
        assertEquals(CapturePreset.Fast, capturePresetFor("打开抓拍模式"))
        listOf("别打开夜景", "把这张照片调成夜景", "夜景和人像哪个好", "我想去南京拍照，玄武湖的夜景").forEach {
            assertNull(capturePresetFor(it))
        }
    }

    @Test fun contextAndParagraphs() {
        assertTrue(acceptsDotOffer("好的", "要不要我帮你把玄武湖夜景排进当天的完整路线里？"))
        assertFalse(acceptsDotOffer("好的", "设置已完成。"))
        assertFalse(acceptsDotOffer("谢谢", "我帮你安排吗？"))
        assertEquals(listOf("建议", "第一条", "第二条", "继续吗？"),
            dotParagraphs("建议\n\n· 第一条\n· 第二条\n\n继续吗？"))
    }
}
