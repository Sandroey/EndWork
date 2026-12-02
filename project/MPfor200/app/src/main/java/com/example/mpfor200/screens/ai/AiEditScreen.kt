package com.example.mpfor200.screens.ai

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.mpfor200.LoginActivity
import com.example.mpfor200.imaging.ImageIo
import com.example.mpfor200.screens.FeedPhotoViewerActivity
import com.example.mpfor200.screens.gallery.PhotoPickerActivity
import com.example.mpfor200.server.AgentEditRequest
import com.example.mpfor200.server.AgentPlan
import com.example.mpfor200.server.ApiClient
import com.example.mpfor200.tools.UserManager
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.FontSize
import com.example.mpfor200.ui.theme.Motion
import com.example.mpfor200.ui.theme.Radius
import com.example.mpfor200.ui.theme.Space
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.HttpException

/**
 * AI 修图页（Material 3 / Gemini 风格）。
 *
 * 和之前那个纯文字聊天框的区别：这里唯一的任务是"拿一张图，用一句话改它"。
 * 链路复用已经验证过的后端 `/api/ai/agent/edit`：
 *   · 模型先把话拆成 grade / erase / add / recolor / reject 五类计划；
 *   · 调色走本地 LUT（快、确定），改内容走 Seedream 图生图；
 *   · 要求改画风（卡通、插画……）会被拒绝，返回 422 + code=reject；
 *   · 生成结果漂移过大也会被丢弃，返回 422 + code=drift。
 *
 * 每次成功后把 output_url 变成下一次的输入，所以能"一句话一句话地接着改"。
 */
private data class AiTurn(
    val instruction: String,
    val reply: String,
    val action: String,
    val outputUrl: String,
    val plan: AgentPlan?,
    val provider: String,
    val durationMs: Int,
    val notes: List<String>,
    /** 被红线拒绝（改画风） */
    val rejected: Boolean,
    /** 网络/服务端异常 */
    val failed: Boolean
)

private val ACTION_LABELS = mapOf(
    "grade" to "色调调整",
    "erase" to "擦除",
    "add" to "添加元素",
    "recolor" to "局部换色",
    "reject" to "未执行",
    "error" to "出错了"
)

/** 空状态和输入区上方的建议，点了直接填进输入框 */
private val START_SUGGESTIONS = listOf(
    "把这张调成胶片色",
    "去掉画面里的路人",
    "换成青橙色调",
    "在天空里加一只鸟"
)

private val CONTINUE_SUGGESTIONS = listOf(
    "再冷一点",
    "更通透一些",
    "把屋顶换成蓝色",
    "恢复原图"
)

@Composable
fun AiEditScreen(
    initialUri: Uri? = null,
    onBack: () -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    /** 本地选中的图（还没上传时用来预览） */
    var pickedUri by remember { mutableStateOf<Uri?>(null) }
    /** 原图上传后的服务端地址 */
    var uploadedUrl by remember { mutableStateOf("") }
    /** 当前可编辑的图：通常是上一张的结果 */
    var currentUrl by remember { mutableStateOf("") }
    var turns by remember { mutableStateOf(listOf<AiTurn>()) }
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var needLogin by remember { mutableStateOf(!UserManager.isLoggedIn) }

    val hasImage = pickedUri != null || currentUrl.isNotBlank()
    /** 显示用的模型：优先服务端地址（结果图），否则本地 URI */
    val displayModel: Any? = currentUrl.ifBlank { pickedUri?.toString() }

    // 新的一轮进来就滚到底
    LaunchedEffect(turns.size, busy) {
        if (turns.isNotEmpty()) {
            listState.animateScrollToItem((turns.size * 2 + if (busy) 1 else 0).coerceAtLeast(1))
        }
    }

    // 从相册「AI 一键美化」带图进来：直接当成已选，省掉再挑一次
    LaunchedEffect(initialUri) {
        val uri = initialUri ?: return@LaunchedEffect
        if (pickedUri != null) return@LaunchedEffect
        pickedUri = uri
        uploadedUrl = ""
        currentUrl = ""
        turns = emptyList()
    }
    fun resetAll() {
        pickedUri = null
        uploadedUrl = ""
        currentUrl = ""
        turns = emptyList()
        input = ""
        status = ""
    }

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode != android.app.Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val uris = result.data
            ?.getStringArrayListExtra(PhotoPickerActivity.EXTRA_SELECTED_URIS)
            .orEmpty()
        val first = uris.firstOrNull() ?: return@rememberLauncherForActivityResult
        pickedUri = Uri.parse(first)
        uploadedUrl = ""
        currentUrl = ""
        turns = emptyList()
    }

    /** 把本地图压到 2560 上传，返回服务端地址 */
    suspend fun uploadLocal(uri: Uri): String? {
        return try {
            val bytes = withContext(Dispatchers.Default) {
                val bitmap: Bitmap = ImageIo.decodeSampledFromUri(ctx, uri, maxEdge = 2560)
                    ?: return@withContext null
                ImageIo.compressToJpeg(bitmap, maxEdge = 2560, quality = 92)
            }
            if (bytes == null) {
                status = ""
                toast(ctx, "这张图片读不出来")
                return null
            }
            val part = MultipartBody.Part.createFormData(
                "file",
                "ai_edit_${System.currentTimeMillis()}.jpg",
                bytes.toRequestBody("image/jpeg".toMediaType())
            )
            val res = ApiClient.api.uploadImage(file = part)
            uploadedUrl = res.url
            res.url
        } catch (e: Exception) {
            status = ""
            toast(ctx, "上传失败：${e.message}")
            null
        }
    }

    fun send(raw: String) {
        val text = raw.trim()
        if (text.isEmpty() || busy) return
        if (!UserManager.isLoggedIn) {
            needLogin = true
            toast(ctx, "登录后才能用 AI 修图")
            return
        }
        if (!hasImage) {
            toast(ctx, "先选一张照片")
            return
        }
        input = ""
        busy = true
        scope.launch {
            try {
                val baseUrl = when {
                    currentUrl.isNotBlank() -> currentUrl
                    uploadedUrl.isNotBlank() -> uploadedUrl
                    else -> {
                        status = "正在上传照片…"
                        uploadLocal(pickedUri!!) ?: run {
                            busy = false
                            return@launch
                        }
                    }
                }
                status = "正在理解你的描述…"
                val resp = withContext(Dispatchers.IO) {
                    ApiClient.api.agentEdit(
                        token = "Bearer ${UserManager.token}",
                        body = AgentEditRequest(image_url = baseUrl, instruction = text)
                    )
                }
                status = ""
                if (resp.output_url.isNotBlank()) currentUrl = resp.output_url
                turns = turns + AiTurn(
                    instruction = text,
                    reply = resp.reply.ifBlank { "处理完成" },
                    action = resp.action,
                    outputUrl = resp.output_url,
                    plan = resp.plan,
                    provider = resp.provider,
                    durationMs = resp.duration_ms,
                    notes = resp.notes,
                    rejected = resp.action == "reject",
                    failed = false
                )
            } catch (e: HttpException) {
                status = ""
                val detail = ApiClient.parseAgentError(e.response()?.errorBody()?.string())
                val code = detail?.code.orEmpty()
                val reply = when (code) {
                    "reject" -> detail?.plan?.reply
                        ?: detail?.message
                        ?: "这个改法不行，只能改内容和色调"
                    "drift" -> "这次改动的幅度太大，结果没过画风校验，已经丢弃"
                    else -> detail?.message ?: "请求失败（HTTP ${e.code()}）"
                }
                turns = turns + AiTurn(
                    instruction = text,
                    reply = reply,
                    action = if (code == "reject" || code == "drift") "reject" else "error",
                    outputUrl = "",
                    plan = detail?.plan,
                    provider = "",
                    durationMs = 0,
                    notes = emptyList(),
                    rejected = code == "reject" || code == "drift",
                    failed = code != "reject" && code != "drift"
                )
            } catch (e: Exception) {
                status = ""
                turns = turns + AiTurn(
                    instruction = text,
                    reply = "网络不太行：${e.message ?: "请稍后再试"}",
                    action = "error",
                    outputUrl = "",
                    plan = null,
                    provider = "",
                    durationMs = 0,
                    notes = emptyList(),
                    rejected = false,
                    failed = true
                )
            } finally {
                busy = false
                status = ""
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(AppColor.background)
    ) {
        AiTopBar(
            onBack = onBack,
            canReset = hasImage || turns.isNotEmpty(),
            onReset = { resetAll() }
        )

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(start = Space.l, end = Space.l, top = Space.s, bottom = Space.l),
            verticalArrangement = Arrangement.spacedBy(Space.m)
        ) {
            if (turns.isEmpty() && !busy) {
                item { AiEmptyHero(hasImage = hasImage) }
            }

            if (displayModel != null) {
                item {
                    AiSourceCard(
                        model = displayModel,
                        isResult = currentUrl.isNotBlank(),
                        onPick = { picker.launch(PhotoPickerActivity.intent(ctx, maxCount = 1)) },
                        onOpen = {
                            val url = currentUrl.ifBlank { pickedUri?.toString().orEmpty() }
                            if (url.isNotBlank()) {
                                ctx.startActivity(
                                    FeedPhotoViewerActivity.intent(ctx, listOf(url), 0)
                                )
                            }
                        }
                    )
                }
            }

            items(turns) { turn ->
                TurnUserBubble(turn.instruction)
                TurnAiCard(turn, onOpenImage = { url ->
                    ctx.startActivity(FeedPhotoViewerActivity.intent(ctx, listOf(url), 0))
                })
            }

            if (busy) {
                item { AiBusyCard(status.ifBlank { "正在处理…" }) }
            }
        }

        AiInputDock(
            value = input,
            onValueChange = { input = it },
            busy = busy,
            needLogin = needLogin,
            pickedModel = pickedUri?.toString(),
            suggestions = if (hasImage) CONTINUE_SUGGESTIONS else START_SUGGESTIONS,
            onSuggestion = { label ->
                if (label == "恢复原图") {
                    if (uploadedUrl.isNotBlank()) currentUrl = uploadedUrl
                } else {
                    input = label
                }
            },
            onPickImage = { picker.launch(PhotoPickerActivity.intent(ctx, maxCount = 1)) },
            onClearImage = {
                resetAll()
            },
            onSend = { send(input) },
            onLogin = { ctx.startActivity(Intent(ctx, LoginActivity::class.java)) }
        )
    }
}

// ============================================================
// 顶栏
// ============================================================

@Composable
private fun AiTopBar(
    onBack: () -> Unit,
    canReset: Boolean,
    onReset: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = Space.s, vertical = Space.s),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .clickable(onClick = onBack),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "返回",
                tint = AppColor.textPrimary,
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(Modifier.width(Space.s))
        Column(Modifier.weight(1f)) {
            Text(
                text = "AI 修图",
                color = AppColor.textPrimary,
                fontSize = 19.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "一句话改照片 · 只改内容和色调",
                color = AppColor.textMuted,
                fontSize = FontSize.caption
            )
        }
        if (canReset) {
            Row(
                Modifier
                    .clip(RoundedCornerShape(percent = 50))
                    .clickable(onClick = onReset)
                    .padding(horizontal = Space.m, vertical = Space.xs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Rounded.RestartAlt,
                    contentDescription = null,
                    tint = AppColor.textSecondary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(Space.xs))
                Text("重新开始", color = AppColor.textSecondary, fontSize = FontSize.caption)
            }
        }
    }
}

// ============================================================
// 空状态：说明能做什么 + 示例
// ============================================================

@Composable
private fun AiEmptyHero(hasImage: Boolean) {
    Surface(
        color = AppColor.backgroundElevated,
        shape = RoundedCornerShape(Radius.hero),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(Space.xl)) {
            Box(
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(AppColor.accentSoft),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = AppColor.accent,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(Modifier.height(Space.l))
            Text(
                text = if (hasImage) "说说想怎么改这张照片" else "用一句话修一张照片",
                color = AppColor.textPrimary,
                fontSize = 22.sp,
                lineHeight = 30.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(Space.s))
            Text(
                text = "选一张照片，然后直接说想怎么改：调色、擦掉杂物、加元素、给某个东西换颜色。",
                color = AppColor.textSecondary,
                fontSize = FontSize.body,
                lineHeight = 22.sp
            )
            Spacer(Modifier.height(Space.l))
            CapabilityRow("调色", "胶片、青橙、通透、暖调…（本地确定性处理，不生成新内容）")
            CapabilityRow("擦除", "去掉画面里的路人、杂物")
            CapabilityRow("添加 / 换色", "加一朵云、把屋顶换成蓝色")
            CapabilityRow("不改画风", "卡通、插画、油画这类会被直接拒绝")
        }
    }
}

@Composable
private fun CapabilityRow(title: String, desc: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = Space.m),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            Modifier
                .padding(top = 6.dp)
                .size(5.dp)
                .clip(CircleShape)
                .background(AppColor.accent)
        )
        Spacer(Modifier.width(Space.s))
        Column {
            Text(
                text = title,
                color = AppColor.textPrimary,
                fontSize = FontSize.label,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = desc,
                color = AppColor.textMuted,
                fontSize = FontSize.caption,
                lineHeight = 17.sp
            )
        }
    }
}

// ============================================================
// 当前图
// ============================================================

@Composable
private fun AiSourceCard(
    model: Any,
    isResult: Boolean,
    onPick: () -> Unit,
    onOpen: () -> Unit
) {
    Surface(
        color = AppColor.backgroundElevated,
        shape = RoundedCornerShape(Radius.xl),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(Space.s)) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .clip(RoundedCornerShape(Radius.l))
                    .background(AppColor.placeholder)
                    .clickable(onClick = onOpen)
            ) {
                AsyncImage(
                    model = model,
                    contentDescription = "当前编辑的图片",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(240.dp)
                )
                Row(
                    Modifier
                        .align(Alignment.TopStart)
                        .padding(Space.s)
                        .clip(RoundedCornerShape(percent = 50))
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(horizontal = Space.m, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Rounded.Image,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(Modifier.width(Space.xs))
                    Text(
                        text = if (isResult) "AI 结果" else "当前图",
                        color = Color.White,
                        fontSize = FontSize.caption
                    )
                }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Space.s, vertical = Space.s),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isResult) "可以继续在上面改" else "准备好了，说一句话试试",
                    color = AppColor.textMuted,
                    fontSize = FontSize.caption,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "换一张",
                    color = AppColor.accent,
                    fontSize = FontSize.label,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(percent = 50))
                        .clickable(onClick = onPick)
                        .padding(horizontal = Space.m, vertical = Space.xs)
                )
            }
        }
    }
}

// ============================================================
// 对话
// ============================================================

@Composable
private fun TurnUserBubble(text: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Box(
            Modifier
                .widthIn(max = 280.dp)
                .clip(RoundedCornerShape(Radius.l))
                .background(AppColor.accentSoft)
                .padding(horizontal = Space.m, vertical = Space.s)
        ) {
            Text(
                text = text,
                color = AppColor.textPrimary,
                fontSize = FontSize.body,
                lineHeight = 20.sp
            )
        }
    }
}

@Composable
private fun TurnAiCard(turn: AiTurn, onOpenImage: (String) -> Unit) {
    val accent = when {
        turn.failed -> AppColor.danger
        turn.rejected -> AppColor.warning
        else -> AppColor.accent
    }
    Surface(
        color = AppColor.backgroundElevated,
        shape = RoundedCornerShape(Radius.xl),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(Space.l)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(percent = 50))
                        .background(accent.copy(alpha = 0.14f))
                        .padding(horizontal = Space.s, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (turn.rejected || turn.failed) Icons.Rounded.Close else Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(Modifier.width(Space.xs))
                    Text(
                        text = ACTION_LABELS[turn.action] ?: turn.action.ifBlank { "处理" },
                        color = accent,
                        fontSize = FontSize.caption,
                        fontWeight = FontWeight.Medium
                    )
                }
                Spacer(Modifier.width(Space.s))
                val meta = listOfNotNull(
                    providerLabel(turn.provider).ifBlank { null },
                    if (turn.durationMs > 0) "${turn.durationMs / 1000.0}".let { "${it.take(4)}s" } else null
                ).joinToString(" · ")
                if (meta.isNotBlank()) {
                    Text(meta, color = AppColor.textMuted, fontSize = FontSize.micro)
                }
            }

            Spacer(Modifier.height(Space.s))
            Text(
                text = turn.reply,
                color = AppColor.textPrimary,
                fontSize = FontSize.bodyLarge,
                lineHeight = 23.sp,
                fontWeight = FontWeight.Medium
            )

            val plan = turn.plan
            if (plan != null && !turn.failed) {
                Spacer(Modifier.height(Space.m))
                PlanRows(plan, turn.action)
            }

            if (turn.outputUrl.isNotBlank()) {
                Spacer(Modifier.height(Space.m))
                AsyncImage(
                    model = ApiClient.resolveImageUrl(turn.outputUrl),
                    contentDescription = "处理结果",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp)
                        .clip(RoundedCornerShape(Radius.l))
                        .background(AppColor.placeholder)
                        .clickable { onOpenImage(ApiClient.resolveImageUrl(turn.outputUrl)) }
                )
            }

            if (turn.notes.isNotEmpty()) {
                Spacer(Modifier.height(Space.s))
                turn.notes.forEach { note ->
                    Text(
                        text = "· $note",
                        color = AppColor.textMuted,
                        fontSize = FontSize.caption,
                        lineHeight = 17.sp
                    )
                }
            }
        }
    }
}

/** 把计划摊开给用户看：预设、强度、改动说明、拒绝原因 */
@Composable
private fun PlanRows(plan: AgentPlan, action: String) {
    val rows = buildList {
        when (action) {
            "grade" -> {
                if (plan.preset.isNotBlank()) add("预设" to plan.preset)
                if (plan.strength > 0.0) add("强度" to "${(plan.strength * 100).toInt()}%")
            }
            "erase", "add", "recolor" -> {
                if (plan.target.isNotBlank()) add("对象" to plan.target)
                if (plan.edit_prompt.isNotBlank()) add("改动" to plan.edit_prompt)
            }
            "reject" -> if (plan.reason.isNotBlank()) add("原因" to plan.reason)
        }
        if (plan.source.isNotBlank()) {
            add("规划" to if (plan.source == "llm") "大模型理解" else "本地规则兜底")
        }
    }
    if (rows.isEmpty()) return
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.m))
            .background(AppColor.surfaceSunken)
            .padding(horizontal = Space.m, vertical = Space.s),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        rows.forEach { (label, value) ->
            Row {
                Text(
                    text = label,
                    color = AppColor.textMuted,
                    fontSize = FontSize.caption,
                    modifier = Modifier.width(38.dp)
                )
                Text(
                    text = value,
                    color = AppColor.textSecondary,
                    fontSize = FontSize.caption,
                    lineHeight = 17.sp,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun AiBusyCard(status: String) {
    Surface(
        color = AppColor.backgroundElevated,
        shape = RoundedCornerShape(Radius.xl),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            Modifier.padding(Space.l),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CircularProgressIndicator(
                color = AppColor.accent,
                strokeWidth = 2.dp,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(Space.m))
            Text(status, color = AppColor.textSecondary, fontSize = FontSize.body)
        }
    }
}

// ============================================================
// 底部输入坞（Gemini 那种"一个圆角输入条 + 建议"）
// ============================================================

@Composable
private fun AiInputDock(
    value: String,
    onValueChange: (String) -> Unit,
    busy: Boolean,
    needLogin: Boolean,
    pickedModel: String?,
    suggestions: List<String>,
    onSuggestion: (String) -> Unit,
    onPickImage: () -> Unit,
    onClearImage: () -> Unit,
    onSend: () -> Unit,
    onLogin: () -> Unit
) {
    Surface(
        color = AppColor.backgroundElevated,
        shape = RoundedCornerShape(topStart = Radius.hero, topEnd = Radius.hero),
        shadowElevation = 8.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = Space.l, vertical = Space.m)
        ) {
            if (!needLogin) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                    items(suggestions) { label ->
                        Row(
                            Modifier
                                .clip(RoundedCornerShape(percent = 50))
                                .background(AppColor.surface)
                                .border(0.8.dp, AppColor.stroke, RoundedCornerShape(percent = 50))
                                .clickable(enabled = !busy) { onSuggestion(label) }
                                .padding(horizontal = Space.m, vertical = 6.dp)
                        ) {
                            Text(
                                text = label,
                                color = AppColor.textSecondary,
                                fontSize = FontSize.caption
                            )
                        }
                    }
                }
                Spacer(Modifier.height(Space.s))
            }

            if (needLogin) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(Radius.l))
                        .background(AppColor.accentSoft)
                        .clickable(onClick = onLogin)
                        .padding(horizontal = Space.l, vertical = Space.m),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = AppColor.accent,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(Space.m))
                    Text(
                        text = "登录后就能用 AI 修图",
                        color = AppColor.accent,
                        fontSize = FontSize.body,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f)
                    )
                    Text("去登录", color = AppColor.accent, fontSize = FontSize.label)
                }
                return@Column
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(Radius.hero))
                    .background(AppColor.surface)
                    .border(0.8.dp, AppColor.stroke, RoundedCornerShape(Radius.hero))
                    .padding(start = Space.xs, end = Space.xs, top = Space.xs, bottom = Space.xs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 左侧：选图 / 已选缩略图
                if (pickedModel == null) {
                    Box(
                        Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .clickable(enabled = !busy, onClick = onPickImage),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.AddPhotoAlternate,
                            contentDescription = "选择照片",
                            tint = AppColor.textSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                } else {
                    Box(Modifier.padding(end = Space.xs)) {
                        AsyncImage(
                            model = pickedModel,
                            contentDescription = "已选照片",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(Radius.s))
                        )
                        Box(
                            Modifier
                                .align(Alignment.TopEnd)
                                .size(16.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.6f))
                                .clickable(enabled = !busy, onClick = onClearImage),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = "移除",
                                tint = Color.White,
                                modifier = Modifier.size(11.dp)
                            )
                        }
                    }
                }

                Box(Modifier.weight(1f).padding(horizontal = Space.s)) {
                    if (value.isEmpty()) {
                        Text(
                            text = "描述你想怎么改…",
                            color = AppColor.textDisabled,
                            fontSize = FontSize.body
                        )
                    }
                    BasicTextField(
                        value = value,
                        onValueChange = { if (it.length <= 300) onValueChange(it) },
                        textStyle = TextStyle(
                            color = AppColor.textPrimary,
                            fontSize = FontSize.body
                        ),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(AppColor.accent),
                        maxLines = 4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 40.dp)
                            .padding(vertical = 10.dp)
                    )
                }

                val enabled = value.isNotBlank() && !busy
                val alpha by animateFloatAsState(if (enabled) 1f else 0.35f, label = "send_alpha")
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(AppColor.accent.copy(alpha = alpha))
                        .clickable(enabled = enabled, onClick = onSend),
                    contentAlignment = Alignment.Center
                ) {
                    if (busy) {
                        CircularProgressIndicator(
                            color = AppColor.accentOn,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp)
                        )
                    } else {
                        Icon(
                            Icons.Rounded.Send,
                            contentDescription = "发送",
                            tint = AppColor.accentOn,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(Space.xs))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Rounded.Delete,
                    contentDescription = null,
                    tint = AppColor.textDisabled,
                    modifier = Modifier.size(11.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "只改内容和色调，改画风的请求会被拒绝",
                    color = AppColor.textDisabled,
                    fontSize = FontSize.micro
                )
            }
        }
    }
}

private fun providerLabel(raw: String): String = when {
    raw.isBlank() -> ""
    raw.contains("volcengine", true) || raw.contains("seedream", true) ||
        raw.contains("ark", true) -> "Seedream"
    raw.contains("deepseek", true) || raw.contains("llm", true) -> "DeepSeek"
    raw.contains("local", true) -> "本地调色"
    else -> raw
}

private fun toast(ctx: android.content.Context, text: String) {
    Toast.makeText(ctx, text, Toast.LENGTH_SHORT).show()
}