package com.example.mpfor200.screens.ai

import android.os.SystemClock
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Test
import org.junit.After

/** 直接向与麦克风相同的分帧入口送入 16kHz 单声道 PCM，不使用设备的录音权限。 */
class VoiceInputDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val dictation = MandarinDictation(instrumentation.targetContext.assets)

    @After fun release() = runBlocking { dictation.release() }

    private class Sample(input: InputStream) : VoiceSource {
        val data = ByteBuffer.wrap(input.use { it.readBytes() }).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        var closed = false
        override fun read(buffer: ShortArray): Int {
            val n = minOf(buffer.size, data.remaining())
            data.get(buffer, 0, n)
            return n
        }
        override fun close() { closed = true }
    }

    private fun decode(input: InputStream, stopAfter: Int = Int.MAX_VALUE): String = runBlocking {
        val source = Sample(input)
        var volume = 0f
        var frames = 0
        var finishing = false
        var partial = false
        val start = SystemClock.elapsedRealtime()
        val text = dictation.dictate({ source }, { frames >= stopAfter },
            onVolume = { level ->
                frames++
                volume = maxOf(volume, level)
            }, onPartial = { words -> partial = words.isNotEmpty() },
            onFinishing = { finishing = true })
        Log.i("VoiceFixture", "frames=$frames streaming=$partial elapsedMs=${SystemClock.elapsedRealtime() - start}")
        assertTrue(source.closed && finishing)
        assertTrue(volume > .05f)
        if (frames > 45) assertTrue(partial)
        text
    }

    @Test fun offlineChineseTranscribesNaturalSpeechAndFlushesOnStop() {
        val first = decode(instrumentation.context.assets.open("voice/0.pcm"))
        val second = decode(instrumentation.context.assets.open("voice/1.pcm"))
        val cut = decode(instrumentation.context.assets.open("voice/1.pcm"), stopAfter = 26)
        assertTrue(first, "介绍" in first && "感兴趣" in first)
        assertTrue(second, "三个问题" in second && "金融" in second)
        assertTrue(cut, "三个问题" in cut && "金融" !in cut)
    }

    @Test fun cancellationDoesNotFillTheDraftAndNextRecordingStillWorks() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val filled = CountDownLatch(1)
        val answers = mutableListOf<String>()
        val voice = VoiceInput(instrumentation.targetContext, scope, dictation,
            source = { Sample(instrumentation.context.assets.open("voice/0.pcm")) }) {
            answers.add(it)
            filled.countDown()
        }
        try {
            instrumentation.runOnMainSync {
                voice.listen()
                voice.cancel()
                assertFalse(voice.active)
                voice.listen()
            }
            assertTrue(filled.await(12, TimeUnit.SECONDS))
            instrumentation.runOnMainSync {
                assertFalse(voice.active)
                assertEquals(1, answers.size)
                assertTrue("感兴趣" in answers.single())
            }
        } finally {
            scope.cancel()
        }
    }

    /** 可选开发测试。仅处理开发机生成的短句，不读取用户录音。 */
    @Test fun checkSyntheticCommandsIfProvided() {
        if (InstrumentationRegistry.getArguments().getString("voiceFixtures") != "true") return
        val expected = listOf("打开水印", "帮我打开地图", "切换到深色模式", "把这张照片调亮一点",
            "今天天气怎么样", "把背景换成蓝色", "帮我关闭水印", "请帮我打开相机")
        var count = 0
        for (i in 0 until 16) {
            val file = File(instrumentation.targetContext.cacheDir, "voice-test-$i.pcm")
            val text = decode(file.inputStream())
            val target = expected[i % expected.size]
            Log.i("VoiceFixture", "test $i: $text")
            if (text == target) count++
        }
        Log.i("VoiceFixture", "exact=$count/16")
        assertTrue(count >= 12)
    }
}
