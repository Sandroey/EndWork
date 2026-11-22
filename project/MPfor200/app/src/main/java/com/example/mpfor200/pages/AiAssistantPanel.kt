package com.example.mpfor200.pages

import androidx.compose.animation.AnimatedVisibility
import androidx.activity.compose.BackHandler
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mpfor200.server.AiChatRequest
import com.example.mpfor200.server.ApiClient
import com.example.mpfor200.tools.UserManager
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.FontSize
import com.example.mpfor200.ui.theme.Radius
import com.example.mpfor200.ui.theme.Space
import com.example.mpfor200.ui.theme.TouchTarget
import kotlinx.coroutines.launch
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle

data class AiMessage(val content: String, val isUser: Boolean)

/** 工具 id → 时间线中文名（与 Agent 时间线同一套命名，便于用户对照） */
private val PLAN_TOOL_TITLES = mapOf(
    "analyze" to "分析画面",
    "auto_exposure" to "自动曝光",
    "auto_white_balance" to "白平衡校正",
    "denoise" to "降噪",
    "clahe" to "局部对比度",
    "sharpen" to "锐化",
    "apply_filter" to "影调风格",
    "match_style" to "风格匹配",
    "vignette" to "暗角",
    "upscale" to "2× 超分",
    "caption" to "生成文案",
    "upload" to "上传",
    "publish" to "发布"
)

private fun planSummaryOf(plan: com.example.mpfor200.server.AiPlanData): String {
    val lines = plan.steps.mapIndexed { i, s ->
        val title = PLAN_TOOL_TITLES[s.tool] ?: s.tool
        "${i + 1}. $title"
    }
    return buildString {
        append("已按你的描述排好处理计划：\n")
        append(lines.joinToString("\n"))
        append("\n\n拍摄页开启「AI」拍一张就会照着执行；")
        append("也可以直接在拍摄页把这句话告诉 AI。")
    }
}

/**
 * 首页悬浮 AI 助手。
 *
 * 【这次的核心修复】
 * 改造前这个面板：初始两条欢迎语，**没有输入框**，`input` / `keyboardController`
 * 声明了但从未使用，所以用户点开只能看，什么也做不了 —— 一个纯粹的装饰。
 *
 * 现在它是一个可用的对话面板：输入 → 后端大模型（未配置时走本地规则）→ 消息流。
 * 顶部保留"全屏处理"入口，底部有快捷指令，避免用户不知道能问什么。
 */
@Composable
fun AiAssistantPanel(
    visible: Boolean,
    onDismiss: () -> Unit,
    goFullAiPage: () -> Unit,
    modifier: Modifier = Modifier
) {
    // 面板打开时让返回键只关闭面板，而不是直接退出 App
    BackHandler(enabled = visible) { onDismiss() }

    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val listState = rememberLazyListState()

    var input by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }

    val messages = remember {
        mutableStateListOf(
            AiMessage("你好，我是「留白」的摄影助手。", false),
            AiMessage("可以问我构图、调色、超分，或者让我帮你走一遍自动处理。", false)
        )
    }

    // 新消息进来后滚到底部
    LaunchedEffect(messages.size, sending) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size.coerceAtLeast(1) - 1)
        }
    }

    fun send(raw: String) {
        val text = raw.trim()
        if (text.isEmpty() || sending) return
        if (!UserManager.isLoggedIn) {
            messages.add(AiMessage("登录后就能用了：点「我的」→ 登录", false))
            return
        }
        messages.add(AiMessage(text, true))
        input = ""
        focusManager.clearFocus()
        sending = true
        scope.launch {
            try {
                val resp = ApiClient.api.chatWithAi(body = AiChatRequest(message = text))
                messages.add(AiMessage(resp.reply.ifBlank { "（没有回复）" }, false))
                // 处理指令 → 后端附了结构化计划：追加一条"计划摘要"气泡，
                // 让用户看到自然语言是怎么落成工具步骤的（P0-3）。
                val plan = resp.plan
                if (plan != null && plan.steps.isNotEmpty()) {
                    messages.add(AiMessage(planSummaryOf(plan), false))
                }
            } catch (e: Exception) {
                messages.add(AiMessage("网络不太行：${e.message ?: "请稍后再试"}", false))
            } finally {
                sending = false
            }
        }
    }

    AnimatedVisibility(
        visible = visible,
        // 遮罩只做透明度，不动位置，避免"整块黑幕一起滑"的廉价感
        enter = fadeIn(animationSpec = tween(220)),
        exit = fadeOut(animationSpec = tween(180)),
        modifier = modifier
    ) {
        Box(Modifier.fillMaxSize()) {
            // ---- 遮罩 ----
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.55f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { onDismiss() }
            )

            // ---- 面板本体 ----
            AnimatedVisibility(
                visible = visible,
                enter = slideInVertically(
                    // 从上方 1/4 屏高处落下，配弹性曲线，落底时轻微回弹
                    animationSpec = spring(
                        dampingRatio = 0.82f,
                        stiffness = 380f
                    ),
                    initialOffsetY = { fullHeight -> -fullHeight / 4 }
                ) + fadeIn(animationSpec = tween(200)) +
                        scaleIn(
                            initialScale = 0.94f,
                            animationSpec = tween(240),
                            transformOrigin = TransformOrigin(0.5f, 0f)
                        ),
                exit = slideOutVertically(
                    animationSpec = tween(200),
                    targetOffsetY = { fullHeight -> -fullHeight / 5 }
                ) + fadeOut(animationSpec = tween(160)),
                modifier = Modifier.align(Alignment.TopCenter)
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        // 占屏 88%：键盘弹出时消息区自己收缩，不会顶出屏幕
                        .fillMaxHeight(0.94f)
                        .clip(RoundedCornerShape(bottomStart = Radius.hero, bottomEnd = Radius.hero))
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    AppColor.backgroundElevated.copy(alpha = 0.97f),
                                    AppColor.background.copy(alpha = 0.99f)
                                )
                            )
                        )
                        // 先吃掉状态栏，再让键盘顶起输入区
                        .statusBarsPadding()
                        .imePadding()
                        // 让面板整体参与命中测试，挡住下面的遮罩（点空白面板不该关闭）。
                        // 注意不能用 clickable —— 它会消费掉点击，导致面板里的按钮全失效。
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    awaitPointerEvent()
                                }
                            }
                        }
                        .padding(horizontal = Space.l)
                        .padding(top = Space.s, bottom = Space.m)
                ) {
                    // 拖拽把手：下滑收起
                    var dragAccum by remember { mutableStateOf(0f) }
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(20.dp)
                            .pointerInput(Unit) {
                                detectDragGestures(
                                    onDragEnd = {
                                        if (dragAccum > 60f) onDismiss()
                                        dragAccum = 0f
                                    },
                                    onDragCancel = { dragAccum = 0f }
                                ) { _, amount ->
                                    dragAccum += amount.y
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            Modifier
                                .width(38.dp)
                                .height(3.5.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.42f))
                        )
                    }

                    Spacer(Modifier.height(Space.s))

                    // ---- 标题栏 ----
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(AppColor.accentSoft),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = AppColor.accent,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Spacer(Modifier.width(Space.m))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "AI 摄影助手",
                                color = AppColor.textPrimary,
                                fontSize = FontSize.bodyLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "构图 · 调色 · 超分 · 文案",
                                color = AppColor.textMuted,
                                fontSize = FontSize.caption
                            )
                        }
                        // 清空对话：对话长了以后需要退回初始状态
                        if (messages.size > 2) {
                            Box(
                                Modifier
                                    .size(TouchTarget.icon)
                                    .clip(CircleShape)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) {
                                        val keep = messages.take(2)
                                        messages.clear()
                                        messages.addAll(keep)
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = "清空对话",
                                    tint = AppColor.textMuted,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        }
                        Box(
                            Modifier
                                .size(TouchTarget.icon)
                                .clip(CircleShape)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) { onDismiss() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "关闭",
                                tint = AppColor.textMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(Space.m))

                    // ---- 消息流（weight 撑满剩余空间，不再写死 300dp）----
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.spacedBy(Space.s),
                        contentPadding = PaddingValues(vertical = Space.xs)
                    ) {
                        items(messages) { msg ->
                            AiBubble(msg)
                        }
                        if (sending) {
                            item {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(12.dp),
                                        color = AppColor.accent,
                                        strokeWidth = 1.6.dp
                                    )
                                    Spacer(Modifier.width(Space.s))
                                    Text(
                                        text = "思考中…",
                                        color = AppColor.textMuted,
                                        fontSize = FontSize.caption
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(Space.s))

                    // ---- 快捷指令 ----
                    // 用 FlowRow 自动换行：横滑 Row 会把第 4 个 chip 硬切在屏幕边缘，很难看
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Space.s),
                        verticalArrangement = Arrangement.spacedBy(Space.xs + 2.dp),
                        maxItemsInEachRow = 3
                    ) {
                        QuickChip("这张图怎么调？") { send(it) }
                        QuickChip("构图有什么建议") { send(it) }
                        QuickChip("超分能提升多少") { send(it) }
                        QuickChip("帮我想个文案") { send(it) }
                    }

                    Spacer(Modifier.height(Space.m))

                    // ---- 输入区 ----
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // 用 BasicTextField 而不是 M3 TextField：
                        // M3 的 TextField 最小高度是 56dp，强行压到 46dp 会把文字竖向裁掉一半。
                        BasicTextField(
                            value = input,
                            onValueChange = { input = it },
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .clip(RoundedCornerShape(Radius.pill))
                                .background(AppColor.surface),
                            singleLine = true,
                            textStyle = TextStyle(
                                color = AppColor.textPrimary,
                                fontSize = FontSize.body
                            ),
                            cursorBrush = SolidColor(AppColor.accent),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = { send(input) }),
                            decorationBox = { innerTextField ->
                                Box(
                                    Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = Space.l),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    if (input.isEmpty()) {
                                        Text(
                                            text = "问问摄影的事…",
                                            color = AppColor.textDisabled,
                                            fontSize = FontSize.body
                                        )
                                    }
                                    innerTextField()
                                }
                            }
                        )
                        Spacer(Modifier.width(Space.s))
                        Box(
                            Modifier
                                .size(46.dp)
                                .clip(CircleShape)
                                .background(
                                    if (sending || input.isBlank()) AppColor.surface
                                    else AppColor.accent
                                )
                                .clickable(enabled = !sending && input.isNotBlank()) { send(input) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Send,
                                contentDescription = "发送",
                                tint = if (sending || input.isBlank()) AppColor.textDisabled else Color.Black,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(Space.s))

                    // ---- 底部入口：一行放完，不再单独占两段 ----
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "要自动修图？去相机页开「AI ON」",
                            color = AppColor.textDisabled,
                            fontSize = FontSize.micro,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(Space.s))
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(Radius.pill))
                                .background(AppColor.accentSoft)
                                .clickable { goFullAiPage() }
                                .padding(horizontal = Space.m, vertical = Space.xs + 2.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "完整 AI 页",
                                color = AppColor.accent,
                                fontSize = FontSize.label,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AiBubble(msg: AiMessage) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (msg.isUser) Arrangement.End else Arrangement.Start
    ) {
        Box(
            Modifier
                .widthIn(max = 280.dp)
                .clip(RoundedCornerShape(Radius.m))
                .background(
                    if (msg.isUser) AppColor.accentSoft
                    else AppColor.surfaceRaised
                )
                .padding(horizontal = Space.m, vertical = Space.s)
        ) {
            Text(
                text = msg.content,
                color = if (msg.isUser) AppColor.accent else AppColor.textPrimary,
                fontSize = FontSize.body,
                lineHeight = 19.sp
            )
        }
    }
}

@Composable
private fun QuickChip(text: String, onClick: (String) -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(Radius.pill))
            .background(AppColor.surface)
            .clickable { onClick(text) }
            .padding(horizontal = Space.m, vertical = Space.xs + 2.dp)
    ) {
        Text(text = text, color = AppColor.textSecondary, fontSize = FontSize.caption)
    }
}
