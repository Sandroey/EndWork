package com.example.mpfor200.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 上传结果的"每次运行清零"契约。
 *
 * 回归背景：这两个值原本是 AgentOrchestrator 上的裸字段，run() 重置时漏掉了，
 * 于是"上一张上传成功、这一张上传失败"时会拿上一张的 URL 去发帖。
 */
class UploadUrlsTest {

    @Test
    fun startsEmpty() {
        val urls = UploadUrls()
        assertFalse(urls.hasImage)
        assertEquals("", urls.image)
        assertEquals("", urls.thumb)
    }

    @Test
    fun setStoresBothValues() {
        val urls = UploadUrls()
        urls.set("https://x/a.jpg", "https://x/a_t.jpg")
        assertTrue(urls.hasImage)
        assertEquals("https://x/a.jpg", urls.image)
        assertEquals("https://x/a_t.jpg", urls.thumb)
    }

    @Test
    fun resetClearsPreviousRun() {
        val urls = UploadUrls()
        urls.set("https://x/old.jpg", "https://x/old_t.jpg")
        urls.reset()
        assertFalse("上一次运行的 URL 必须被清掉", urls.hasImage)
        assertEquals("", urls.image)
        assertEquals("", urls.thumb)
    }

    @Test
    fun thumbnailCanBeUpdatedWithoutLosingImage() {
        val urls = UploadUrls()
        urls.set("https://x/a.jpg", "https://x/a_t.jpg")
        urls.set(urls.image, "https://x/a_t2.jpg")
        assertEquals("https://x/a.jpg", urls.image)
        assertEquals("https://x/a_t2.jpg", urls.thumb)
    }
}