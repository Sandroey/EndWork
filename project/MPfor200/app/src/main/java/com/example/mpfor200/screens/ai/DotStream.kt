package com.example.mpfor200.screens.ai

import com.example.mpfor200.server.AiChatRequest
import com.example.mpfor200.server.AiChatResponse
import com.example.mpfor200.server.ApiClient
import com.example.mpfor200.server.ApiService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import retrofit2.HttpException
import java.io.IOException

private data class DotEvent(val kind: String, val value: String)

/** 后台读流，离开工作区时立即关闭请求；收到完整 done 后才保存整轮。 */
private fun dotEvents(api: ApiService, token: String, request: AiChatRequest) = channelFlow {
    val call = api.streamDot(token, request)
    launch(Dispatchers.IO) {
        try {
            val response = call.execute()
            if (!response.isSuccessful) throw HttpException(response)
            val body = response.body() ?: throw IOException("未收到回复")
            body.use {
                val lines = it.source()
                while (true) {
                    val line = lines.readUtf8Line() ?: throw IOException("回答中断，请重试")
                    if (line.isBlank()) continue
                    val event = JSONObject(line)
                    val kind = event.getString("kind")
                    send(DotEvent(kind, event.get("value").toString()))
                    if (kind == "done" || kind == "error") break
                }
            }
            close()
        } catch (e: Exception) {
            close(e)
        }
    }
    awaitClose { call.cancel() }
}

internal suspend fun streamDotReply(
    token: String,
    request: AiChatRequest,
    api: ApiService = ApiClient.streamingApi,
    onProgress: (String, String) -> Unit
): AiChatResponse {
    var result: AiChatResponse? = null
    var shown = ""
    try {
        dotEvents(api, token, request).collect { event ->
            when (event.kind) {
                "done" -> result = ApiClient.chatAdapter.fromJson(event.value)
                "error" -> throw IOException(event.value)
                "text", "status", "tool" -> {
                    if (event.kind == "text") shown = event.value
                    onProgress(event.kind, event.value)
                }
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: HttpException) {
        // 旧服务没有流式入口。只对明确不支持的路径回退一次，避免重复生成。
        if (e.code() !in listOf(404, 405)) throw e
        e.response()?.errorBody()?.close()
        val previous = request.history.lastOrNull()?.takeIf { it.role == "assistant" }?.content.orEmpty()
        val legacy = if (acceptsDotOffer(request.message, previous))
            request.copy(message = "请按照上一条建议继续完成，沿用原来的拍摄要求和地点。")
        else request
        result = api.chatWithAi(token, legacy)
    }
    val reply = result ?: throw IOException("回答未完成，请重试")
    if (reply.need_client_tool.isBlank() && reply.reply.startsWith(shown)) {
        revealDotText(reply.reply, shown.length) { onProgress("text", it) }
    }
    return reply
}

// 本地回复和旧接口没有逐字数据。按 Unicode 码点补齐，避免拆开表情。
internal suspend fun revealDotText(text: String, start: Int = 0, display: (String) -> Unit) {
    var end = start
    val step = 1 + (text.length - start) / 65
    while (end < text.length) {
        repeat(step) { if (end < text.length) end += Character.charCount(text.codePointAt(end)) }
        display(text.substring(0, end))
        if (end < text.length) delay(22)
    }
}
