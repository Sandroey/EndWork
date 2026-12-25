package com.example.mpfor200.screens.ai

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.AssetManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.k2fsa.sherpa.onnx.EndpointConfig
import com.k2fsa.sherpa.onnx.EndpointRule
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.ensureActive
import java.io.Closeable
import kotlin.math.log10

internal const val VOICE_RATE = 16_000

/** 每次点击独立持有一条 PCM 流。麦克风和测试录音共用下方的分帧及识别逻辑。 */
internal interface VoiceSource : Closeable {
    fun read(buffer: ShortArray): Int
}

internal class MicrophoneSource(context: Context) : VoiceSource {
    private val mic: AudioRecord

    init {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            throw SecurityException("Microphone permission missing")
        }
        val input = AudioFormat.CHANNEL_IN_MONO
        val format = AudioFormat.ENCODING_PCM_16BIT
        val minimum = AudioRecord.getMinBufferSize(VOICE_RATE, input, format)
        if (minimum <= 0) throw MicrophoneFailure()
        mic = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, VOICE_RATE, input, format,
            maxOf(minimum * 2, VOICE_RATE * 4))
        try {
            if (mic.state != AudioRecord.STATE_INITIALIZED) throw MicrophoneFailure()
            mic.startRecording()
            if (mic.recordingState != AudioRecord.RECORDSTATE_RECORDING) throw MicrophoneFailure()
        } catch (e: Exception) {
            mic.release()
            throw e
        }
    }

    override fun read(buffer: ShortArray): Int {
        val n = mic.read(buffer, 0, buffer.size, AudioRecord.READ_BLOCKING)
        if (n <= 0) throw MicrophoneFailure()
        return n
    }

    override fun close() {
        try {
            if (mic.recordingState == AudioRecord.RECORDSTATE_RECORDING) mic.stop()
        } finally {
            mic.release()
        }
    }
}

internal class MicrophoneFailure : IllegalStateException()

private fun createRecognizer(assets: AssetManager): OnlineRecognizer {
    val directory = "speech-zh"
    return OnlineRecognizer(assets, OnlineRecognizerConfig(
        featConfig = FeatureConfig(sampleRate = VOICE_RATE, featureDim = 80),
        modelConfig = OnlineModelConfig(
            transducer = OnlineTransducerModelConfig(
                encoder = "$directory/encoder.int8.onnx",
                decoder = "$directory/decoder.int8.onnx",
                joiner = "$directory/joiner.int8.onnx"
            ),
            tokens = "$directory/tokens.txt",
            modelType = "zipformer",
            modelingUnit = "cjkchar",
            provider = "cpu",
            numThreads = 2
        ),
        enableEndpoint = true,
        endpointConfig = EndpointConfig(
            rule1 = EndpointRule(false, 8f, 0f),
            rule2 = EndpointRule(true, 1.6f, 0f),
            rule3 = EndpointRule(false, 0f, 30f)
        ),
        decodingMethod = "modified_beam_search",
        maxActivePaths = 8,
        hotwordsFile = "$directory/phrases.txt",
        hotwordsScore = 2.4f
    ))
}

// Online 表示流式解码。每次听写分配独立的 stream，模型只在当前 AI 页面内复用。
internal class MandarinDictation(private val assets: AssetManager) {
    private val lock = Mutex()
    private var recognizer: OnlineRecognizer? = null

    suspend fun release() = lock.withLock {
        recognizer?.release()
        recognizer = null
    }

    suspend fun dictate(
        openSource: () -> VoiceSource,
        shouldStop: () -> Boolean,
        onVolume: suspend (Float) -> Unit,
        onPartial: suspend (String) -> Unit,
        onFinishing: suspend () -> Unit
    ): String = lock.withLock {
        coroutineScope {
            // 冷启动加载模型的同时即开始采集。最多缓存约 5 秒，点击停止后也会解码已录入的声音。
            val audio = Channel<FloatArray>(64)
            val capture = launch(Dispatchers.IO) {
                try {
                    val pcm = ShortArray(VOICE_RATE * 80 / 1000)
                    var count = 0
                    openSource().use { source ->
                        onVolume(0f)
                        while (!shouldStop() && count < 30 * VOICE_RATE) {
                            ensureActive()
                            val n = source.read(pcm)
                            if (n <= 0) break
                            count += n
                            var power = 0f
                            val samples = FloatArray(n) { i ->
                                val sample = pcm[i] / 32768f
                                power += sample * sample
                                sample
                            }
                            val db = 10f * log10((power / n).coerceAtLeast(1e-9f))
                            onVolume(((db + 57f) / 42f).coerceIn(0f, 1f))
                            audio.send(samples)
                        }
                    }
                    onFinishing()
                } finally {
                    audio.close()
                }
            }
            val engine = recognizer ?: createRecognizer(assets).also { recognizer = it }
            ensureActive()
            val stream = engine.createStream()
            try {
                val context = currentCoroutineContext()
                fun decode(): String {
                    while (engine.isReady(stream)) {
                        context.ensureActive()
                        engine.decode(stream)
                    }
                    return engine.getResult(stream).text.trim()
                }
                var partial = ""
                for (samples in audio) {
                    context.ensureActive()
                    stream.acceptWaveform(samples, VOICE_RATE)
                    val words = decode()
                    if (words.isNotBlank() && words != partial) {
                        partial = words
                        onPartial(partial)
                    }
                    if (engine.isEndpoint(stream)) {
                        capture.cancelAndJoin()
                        onFinishing()
                        break
                    }
                }
                context.ensureActive()
                // 停止时补齐右侧上下文，让最后几个音节进入解码器。
                stream.acceptWaveform(FloatArray(VOICE_RATE * 6 / 10), VOICE_RATE)
                stream.inputFinished()
                decode().ifBlank { partial }
            } finally {
                stream.release()
            }
        }
    }
}
