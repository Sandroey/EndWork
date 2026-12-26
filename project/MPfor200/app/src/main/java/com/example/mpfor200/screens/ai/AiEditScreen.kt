package com.example.mpfor200.screens.ai

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Publish
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import com.example.mpfor200.ui.glass.AmbientStyle
import com.example.mpfor200.ui.glass.DynamicAmbientBackground
import com.example.mpfor200.ui.glass.LiquidGlassSurface
import com.example.mpfor200.ui.haptics.AppHaptics
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.catalog.components.LiquidBottomTab
import com.kyant.backdrop.catalog.components.LiquidBottomTabs
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.CancellationException
import com.example.mpfor200.screens.FeedPostDetailActivity
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mpfor200.ui.effects.MosaicImage
import coil.compose.AsyncImage
import com.example.mpfor200.ui.effects.GazeHost
import com.example.mpfor200.ui.effects.Ghost
import com.example.mpfor200.ui.effects.ThinkingOrb
import com.example.mpfor200.GalleryActivity
import com.example.mpfor200.LoginActivity
import com.example.mpfor200.MyFavoritesActivity
import com.example.mpfor200.MyPhotosActivity
import com.example.mpfor200.SettingsActivity
import com.example.mpfor200.UserInfoActivity
import com.example.mpfor200.imaging.ImageIo
import com.example.mpfor200.imaging.Watermark
import com.example.mpfor200.screens.CameraActivity
import com.example.mpfor200.screens.CreatePostActivity
import com.example.mpfor200.screens.FeedPhotoViewerActivity
import com.example.mpfor200.screens.FeedSearchActivity
import com.example.mpfor200.screens.editor.PhotoEditorActivity
import com.example.mpfor200.screens.gallery.PhotoPickerActivity
import com.example.mpfor200.server.AgentEditRequest
import com.example.mpfor200.server.AgentPlan
import com.example.mpfor200.server.AiChatAction
import com.example.mpfor200.server.AiChatHistoryItem
import com.example.mpfor200.server.AiChatRequest
import com.example.mpfor200.server.ApiClient
import com.example.mpfor200.tools.LocationHelper
import com.example.mpfor200.tools.SettingsManager
import com.example.mpfor200.tools.UserManager
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.FontSize
import com.example.mpfor200.ui.theme.Motion
import com.example.mpfor200.ui.theme.PhotoOverlayText
import com.example.mpfor200.ui.theme.StatusBadgeTone
import com.example.mpfor200.ui.theme.Radius
import com.example.mpfor200.ui.theme.Space
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.min
import kotlin.reflect.KProperty
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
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
    "grade" to "即梦影调",
    "enhance" to "即梦精修",
    "erase" to "即梦消除",
    "add" to "即梦添加",
    "recolor" to "即梦换色",
    "reject" to "审核不通过",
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
    onBack: (origin: Offset?, startRadius: Float) -> Unit
) = GazeHost { AiWorkspace(initialUri, onBack) }

@Composable
private fun AiWorkspace(
    initialUri: Uri?,
    onBack: (Offset?, Float) -> Unit
) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val guide = remember { GuideSession() }
    var sessionGeneration by remember { mutableLongStateOf(0L) }
    // The epoch is bumped synchronously by managed session writes, not a delayed effect.
    fun markSessionWrite() { sessionGeneration = nextAiResetGeneration(sessionGeneration) }

    /** 任务模式：本地选中的图（还没上传时用来预览） */
    var pickedUri by rememberResetTrackedState<Uri?>(null, ::markSessionWrite)
    /** 原图上传后的服务端地址 */
    var uploadedUrl by rememberResetTrackedState("", ::markSessionWrite)
    /** 当前可编辑的图：通常是上一张的结果 */
    var currentUrl by rememberResetTrackedState("", ::markSessionWrite)
    var turns by rememberResetTrackedState(listOf<AiTurn>(), ::markSessionWrite)
    // 只有刚生成的结果强制播放一次。恢复旧对话和滚回历史图片沿用普通加载策略。
    var freshResult by remember { mutableStateOf<AiTurn?>(null) }

    /** 聊天模式（Dot 单窗连续对话 + 自动压缩上下文） */
    var chatTurns by rememberResetTrackedState(listOf<DotChatTurn>(), ::markSessionWrite)
    var streamingTurn by remember { mutableStateOf<DotChatTurn?>(null) }
    var chatSummary by rememberResetTrackedState("", ::markSessionWrite)
    var chatCompressedUpTo by rememberResetTrackedState(0, ::markSessionWrite)
    var userLat by remember { mutableStateOf<Double?>(null) }
    var userLng by remember { mutableStateOf<Double?>(null) }
    var userLocationLabel by remember { mutableStateOf(UserManager.location) }
    var lastLocateTimeMs by remember { mutableStateOf(0L) }

    var input by rememberResetTrackedState("", ::markSessionWrite)
    var mode by rememberResetTrackedState(if (initialUri != null) AiMode.Task else AiMode.Chat, ::markSessionWrite)
    var busy by remember { mutableStateOf(false) }
    var actionBusy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var needLogin by remember { mutableStateOf(!UserManager.isLoggedIn) }
    var sessionReady by remember { mutableStateOf(false) }
    var resetRequestedFor by remember { mutableStateOf<AiResetToken?>(null) }
    fun currentResetToken() = AiResetToken(mode, sessionGeneration)

    val hasImage = pickedUri != null || currentUrl.isNotBlank()
    fun canResetMode(): Boolean = sessionReady && !busy && !actionBusy && if (mode == AiMode.Chat) {
        chatTurns.isNotEmpty() || chatSummary.isNotBlank()
    } else {
        pickedUri != null || currentUrl.isNotBlank() || turns.isNotEmpty()
    }
    val canReset = canResetMode()
    /** 显示用的模型：优先服务端地址（结果图），否则本地 URI */
    val displayModel: Any? = currentUrl
        .takeIf { it.isNotBlank() }
        ?.let { ApiClient.resolveImageUrl(it) }
        ?: pickedUri?.toString()
    /** 用于长按对比的原图模型：优先服务端已上传原图（跨会话稳定），否则本地 URI */
    val originalModel: Any? = uploadedUrl
        .takeIf { it.isNotBlank() }
        ?.let { ApiClient.resolveImageUrl(it) }
        ?: pickedUri?.toString()

    // 定位改为按需触发：仅当用户问到附近打卡地、路线或日落/天象时才在 sendChat 中获取 GPS，
    // 避免普通问答、器材咨询、软件设置或礼貌回复触发不必要的定位。

    // 只跟随最新一条。向上翻历史时不抢滚动，滑回底部后恢复跟随。
    val density = LocalDensity.current
    var topHeight by remember { mutableStateOf(0.dp) }
    var dockHeight by remember { mutableStateOf(0.dp) }
    var follow by remember { mutableStateOf(true) }
    val dragging by listState.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(dragging) {
        if (dragging) follow = false else if (!listState.canScrollForward) follow = true
    }
    LaunchedEffect(mode, sessionReady) { follow = true }
    LaunchedEffect(busy) { if (busy) follow = true }
    LaunchedEffect(mode, chatTurns.size, turns.size, busy, streamingTurn, dockHeight, topHeight, follow) {
        if (!follow || dragging || (chatTurns.isEmpty() && turns.isEmpty() && !busy)) return@LaunchedEffect
        withFrameNanos { }
        val count = listState.layoutInfo.totalItemsCount
        if (count > 0) listState.scrollToItem(count - 1)
    }

    // 入口初始化：恢复聊天单窗上下文与任务模式会话；外部带图进来直接进入任务模式
    LaunchedEffect(initialUri) {
        if (!sessionReady) {
            val savedChat = withContext(Dispatchers.IO) { DotChatSessionStore.load(ctx) }
            if (savedChat != null) {
                chatSummary = savedChat.summary
                chatCompressedUpTo = savedChat.compressedUpTo
                chatTurns = savedChat.turns
            }
        }
        if (initialUri != null) {
            mode = AiMode.Task
            pickedUri = initialUri
            uploadedUrl = ""
            currentUrl = ""
            turns = emptyList()
            AiSessionStore.clear(ctx)
        } else if (!sessionReady) {
            val saved = withContext(Dispatchers.IO) { AiSessionStore.load(ctx) }
            if (saved != null) {
                pickedUri = saved.pickedUri.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
                uploadedUrl = saved.uploadedUrl
                currentUrl = saved.currentUrl
                turns = saved.turns
            }
        }
        sessionReady = true
    }

    // 任务会话自动持久化
    LaunchedEffect(sessionReady, pickedUri, uploadedUrl, currentUrl, turns) {
        if (!sessionReady) return@LaunchedEffect
        val pStr = pickedUri?.toString().orEmpty()
        withContext(Dispatchers.IO) {
            if (pStr.isBlank() && uploadedUrl.isBlank() && currentUrl.isBlank() && turns.isEmpty()) {
                AiSessionStore.clear(ctx)
            } else {
                AiSessionStore.save(ctx, pStr, uploadedUrl, currentUrl, turns)
            }
        }
    }

    // 聊天单窗会话与压缩记忆自动持久化
    LaunchedEffect(sessionReady, chatSummary, chatCompressedUpTo, chatTurns) {
        if (!sessionReady) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            if (chatSummary.isBlank() && chatTurns.isEmpty()) {
                DotChatSessionStore.clear(ctx)
            } else {
                DotChatSessionStore.save(ctx, chatSummary, chatCompressedUpTo, chatTurns)
            }
        }
    }

    fun resetCurrentMode() {
        guide.stop()
        freshResult = null
        input = ""
        status = ""
        if (mode == AiMode.Chat) {
            chatTurns = emptyList()
            chatSummary = ""
            chatCompressedUpTo = 0
            DotChatSessionStore.clear(ctx)
            toast(ctx, "已开启新的摄影对话")
        } else {
            pickedUri = null
            uploadedUrl = ""
            currentUrl = ""
            turns = emptyList()
            AiSessionStore.clear(ctx)
            toast(ctx, "已重置当前修图任务")
        }
    }

    val editorPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode != android.app.Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val first = result.data
            ?.getStringArrayListExtra(PhotoPickerActivity.EXTRA_SELECTED_URIS)
            ?.firstOrNull()
            ?: return@rememberLauncherForActivityResult
        ctx.startActivity(
            Intent(ctx, PhotoEditorActivity::class.java).apply {
                putExtra(PhotoEditorActivity.EXTRA_IMAGE_URI, first)
            }
        )
    }

    fun handleChatAction(action: AiChatAction) {
        AppHaptics.tap(view)
        guide.stop()
        manualShortcut(action)?.let {
            guide.open(it, false)
            return
        }
        if (action.type == "prepare" && action.target == "camera") {
            val preset = CapturePreset.entries.firstOrNull { it.key == action.extra }
            if (preset == null) toast(ctx, "当前版本暂不支持这个拍摄预设")
            else ctx.startActivity(Intent(ctx, CameraActivity::class.java).putExtra("capturePreset", preset.key))
            return
        }
        when (action.target) {
            "map", "local_map" -> guide.open(AppShortcut.Map, false)
            "settings" -> ctx.startActivity(Intent(ctx, SettingsActivity::class.java))
            "camera" -> ctx.startActivity(Intent(ctx, CameraActivity::class.java))
            "ai_task" -> mode = AiMode.Task
            "photo_editor" -> editorPicker.launch(PhotoPickerActivity.intent(ctx, maxCount = 1))
            "create_post" -> ctx.startActivity(Intent(ctx, CreatePostActivity::class.java))
            "search" -> ctx.startActivity(Intent(ctx, FeedSearchActivity::class.java).putExtra("query", action.extra))
            "gallery" -> ctx.startActivity(Intent(ctx, GalleryActivity::class.java))
            "my_photos" -> ctx.startActivity(Intent(ctx, MyPhotosActivity::class.java))
            "my_favorites" -> ctx.startActivity(Intent(ctx, MyFavoritesActivity::class.java))
            "user_info" -> ctx.startActivity(Intent(ctx, UserInfoActivity::class.java))
            else -> toast(ctx, "这个入口暂不可用，请更新应用后重试")
        }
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

    // 专业编辑器精修回传：把精修成片设为当前编辑基图，方便继续 AI 迭代或直接去发布
    val editorLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode != android.app.Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val outStr = result.data?.getStringExtra(PhotoEditorActivity.EXTRA_RESULT_URI).orEmpty()
        if (outStr.isBlank()) return@rememberLauncherForActivityResult
        pickedUri = Uri.parse(outStr)
        uploadedUrl = ""
        currentUrl = ""
        AppHaptics.confirm(view)
        toast(ctx, "精修图已载入，可继续 AI 修图或直接发布")
    }

    /** 把服务端结果图原始字节写入缓存文件，避免二次压缩损画质 */
    suspend fun downloadResultToCache(url: String, prefix: String): Uri? = withContext(Dispatchers.IO) {
        val resolved = ApiClient.resolveImageUrl(url)
        val bytes = ApiClient.downloadBytes(resolved) ?: return@withContext null
        runCatching {
            val file = File(ctx.cacheDir, "${prefix}_${System.currentTimeMillis()}.jpg")
            file.writeBytes(bytes)
            Uri.fromFile(file)
        }.getOrNull()
    }

    /** 一键保存 AI 成片至系统相册（遵循设置页水印开关） */
    fun saveResultToGallery(url: String) {
        if (actionBusy || url.isBlank()) return
        actionBusy = true
        scope.launch {
            try {
                val savedUri = withContext(Dispatchers.IO) {
                    val resolved = ApiClient.resolveImageUrl(url)
                    val bytes = ApiClient.downloadBytes(resolved) ?: return@withContext null
                    val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@withContext null
                    val finalBmp = try {
                        if (SettingsManager.watermarkEnabled) {
                            Watermark.apply(
                                decoded,
                                Watermark.Style(
                                    text = UserManager.username.ifBlank { "留白" },
                                    subText = "留白 · AI 精修"
                                )
                            )
                        } else {
                            decoded
                        }
                    } finally {
                        if (SettingsManager.watermarkEnabled) decoded.recycle()
                    }
                    try {
                        ImageIo.saveToMediaStore(ctx, finalBmp)
                    } finally {
                        finalBmp.recycle()
                    }
                }
                if (savedUri != null) {
                    AppHaptics.confirm(view)
                    toast(ctx, "已保存到相册")
                } else {
                    toast(ctx, "保存失败，请检查网络")
                }
            } finally {
                actionBusy = false
            }
        }
    }

    /** 送入专业编辑器二次精修 */
    fun sendResultToEditor(url: String) {
        if (actionBusy || url.isBlank()) return
        actionBusy = true
        scope.launch {
            try {
                val localUri = downloadResultToCache(url, "ai_refine")
                if (localUri == null) {
                    toast(ctx, "图片下载失败，请稍后重试")
                    return@launch
                }
                val intent = Intent(ctx, PhotoEditorActivity::class.java).apply {
                    putExtra(PhotoEditorActivity.EXTRA_IMAGE_URI, localUri.toString())
                }
                editorLauncher.launch(intent)
            } finally {
                actionBusy = false
            }
        }
    }

    /** 一键带图与简要摘要跳转到发布页 */
    fun publishResult(url: String, captionHint: String) {
        if (actionBusy || url.isBlank()) return
        actionBusy = true
        scope.launch {
            try {
                val localUri = downloadResultToCache(url, "ai_publish")
                if (localUri == null) {
                    toast(ctx, "图片下载失败，请稍后重试")
                    return@launch
                }
                ctx.startActivity(CreatePostActivity.intent(ctx, localUri, captionHint))
            } finally {
                actionBusy = false
            }
        }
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

    fun sendChat(raw: String) {
        val text = raw.trim()
        if (text.isEmpty() || busy) return
        guide.stop()
        if (!sessionReady) return
        val shortcut = appShortcutFor(text)
        val preset = capturePresetFor(text)
        if (shortcut != null || preset != null) {
            input = ""
            mode = AiMode.Chat
            val action = preset?.action() ?: requireNotNull(shortcut).let {
                AiChatAction(type = "app_shortcut", target = if (it == AppShortcut.Map) "map" else "settings",
                    label = it.title, subtitle = "前往${it.path}", extra = it.name)
            }
            val answer = preset?.advice ?: requireNotNull(shortcut).let {
                when (it) {
                    AppShortcut.Map -> "可以从首页进入本地地图，查看社区实拍机位。"
                    AppShortcut.Settings -> "我找到了设置入口。"
                    else -> "可以在「${it.path}」中${it.title}。"
                }
            }
            val pending = DotChatTurn(text, "", toolsUsed = listOf("意图识别", if (preset == null) "查找入口" else "匹配拍摄预设"))
            streamingTurn = pending
            busy = true
            status = "正在准备入口…"
            val generation = guide.generation
            scope.launch {
                try {
                    revealDotText(answer) { streamingTurn = pending.copy(reply = it) }
                    chatTurns = chatTurns + pending.copy(reply = answer, actions = listOf(action))
                    if (shortcut != null && guide.generation == generation) guide.offer(shortcut)
                } finally {
                    streamingTurn = null
                    busy = false
                    status = ""
                }
            }
            return
        }
        if (!UserManager.isLoggedIn) {
            needLogin = true
            toast(ctx, "登录后才能使用 AI 助手")
            return
        }
        input = ""
        busy = true
        status = "正在思考…"
        streamingTurn = DotChatTurn(userText = text, reply = "")
        scope.launch {
            try {
                // 仅发送压缩水位线之后的近期对话 + 自动压缩后的记忆摘要
                val recentWindow = chatTurns.drop(chatCompressedUpTo.coerceIn(0, chatTurns.size))
                val historyPayload = buildList {
                    recentWindow.forEach { t ->
                        if (t.userText.isNotBlank()) add(AiChatHistoryItem("user", t.userText))
                        if (t.reply.isNotBlank() && !t.failed) add(AiChatHistoryItem("assistant", t.reply))
                    }
                }
                val localDateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

                val request = AiChatRequest(message = text, history = historyPayload,
                    context_summary = chatSummary, local_date = localDateStr)
                suspend fun ask(body: AiChatRequest) = streamDotReply("Bearer ${UserManager.token}", body) { kind, value ->
                    val current = streamingTurn ?: return@streamDotReply
                    when (kind) {
                        "text" -> streamingTurn = current.copy(reply = value)
                        "status" -> status = value
                        "tool" -> {
                            streamingTurn = current.copy(toolsUsed = (current.toolsUsed + value).distinct())
                            status = "正在整理结果…"
                        }
                    }
                }
                var resp = ask(request)

                // 第 2 步：若 Agent 主动发起手机定位工具调用，由端侧执行 GPS 并把结果回传给 Agent 继续推理
                if (resp.need_client_tool == "get_user_location") {
                    status = resp.tool_reason.ifBlank { "AI 正在调用手机定位…" }
                    var locError = ""
                    val now = System.currentTimeMillis()
                    val cacheFresh = userLat != null && userLng != null && (now - lastLocateTimeMs <= 3 * 60_000L)
                    if (!cacheFresh) {
                        if (!LocationHelper.hasPermission(ctx)) {
                            locError = "未授予定位权限"
                        } else {
                            val fix = LocationHelper.locateDetailed(ctx, timeoutMs = 4500L)
                            if (fix != null && !fix.isCoarse) {
                                userLat = fix.latitude
                                userLng = fix.longitude
                                lastLocateTimeMs = now
                                val geo = LocationHelper.reverseGeocode(ctx, fix.latitude, fix.longitude)
                                if (geo.isNotBlank()) userLocationLabel = geo
                            } else {
                                locError = "暂时未获取到 GPS 定位信号"
                            }
                        }
                    }
                    status = if (userLat != null) "已定位到当前位置，正在计算…" else "正在思考…"
                    resp = ask(request.copy(
                        latitude = userLat.takeIf { locError.isBlank() },
                        longitude = userLng.takeIf { locError.isBlank() },
                        location_name = userLocationLabel,
                        location_attempted = true,
                        location_error = locError
                    ))
                }

                if (resp.compressed && resp.context_summary.isNotBlank()) {
                    chatSummary = resp.context_summary
                    // 后端保留最近 2 轮（4 条消息）原话，其余纳入记忆摘要
                    chatCompressedUpTo = (chatTurns.size - 2).coerceAtLeast(0)
                } else if (resp.context_summary.isNotBlank()) {
                    chatSummary = resp.context_summary
                }
                chatTurns = chatTurns + DotChatTurn(
                    userText = text,
                    reply = resp.reply.ifBlank { "我在听，可以再具体说说你想拍什么。" },
                    provider = resp.provider,
                    refusedOffTopic = resp.refused_off_topic,
                    failed = false,
                    actions = resp.actions,
                    nearbySpots = resp.nearby_spots,
                    astronomy = resp.astronomy,
                    toolsUsed = (streamingTurn?.toolsUsed.orEmpty() + resp.tools_used).distinct()
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpException) {
                val detail = ApiClient.parseAgentError(e.response()?.errorBody()?.string())
                chatTurns = chatTurns + DotChatTurn(
                    userText = text,
                    reply = detail?.message?.ifBlank { null } ?: "请求失败（HTTP ${e.code()}），请稍后再试",
                    failed = true
                )
            } catch (e: Exception) {
                chatTurns = chatTurns + DotChatTurn(
                    userText = text,
                    reply = "网络不太顺畅：${e.message ?: "请检查网络后重试"}",
                    failed = true
                )
            } finally {
                streamingTurn = null
                busy = false
                status = ""
            }
        }
    }

    fun sendTask(raw: String) {
        val text = raw.trim()
        if (text.isEmpty() || busy) return
        if (!UserManager.isLoggedIn) {
            needLogin = true
            toast(ctx, "登录后才能用 AI 修图")
            return
        }
        if (!hasImage) {
            toast(ctx, "请先点击左下角 + 添加一张照片")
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
                status = "正在审核写实风格、优化提示词并交由即梦处理…"
                val resp = withContext(Dispatchers.IO) {
                    ApiClient.api.agentEdit(
                        token = "Bearer ${UserManager.token}",
                        body = AgentEditRequest(
                            image_url = baseUrl,
                            instruction = text,
                            engine = "jimeng"
                        )
                    )
                }
                status = ""
                if (resp.output_url.isNotBlank()) currentUrl = resp.output_url
                val completed = AiTurn(
                    instruction = text,
                    reply = resp.reply.ifBlank { "即梦处理完成" },
                    action = resp.action,
                    outputUrl = resp.output_url,
                    plan = resp.plan,
                    provider = resp.provider,
                    durationMs = resp.duration_ms,
                    notes = resp.notes,
                    rejected = resp.action == "reject",
                    failed = false
                )
                freshResult = completed.takeIf { it.outputUrl.isNotBlank() }
                turns = turns + completed
            } catch (e: HttpException) {
                status = ""
                val detail = ApiClient.parseAgentError(e.response()?.errorBody()?.string())
                val code = detail?.code.orEmpty()
                val reply = when (code) {
                    "reject" -> detail?.plan?.reply
                        ?: detail?.message
                        ?: "审核不通过：该请求涉及画面材质或画风变化，脱离写实摄影风格"
                    "drift" -> "审核不通过：即梦生成结果偏离真实摄影材质或画风，已自动拦截"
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

    fun send(raw: String) {
        if (mode == AiMode.Chat || (!hasImage && (appShortcutFor(raw) != null || capturePresetFor(raw) != null))) sendChat(raw) else sendTask(raw)
    }

    // 顶栏和输入坞要"真的"磨砂掉下面的内容：把列表录进 LayerBackdrop，两条玻璃直接采样它。
    // 这是 Gemini 那种质感的来源 —— 不是加一层半透明白，而是真的把后面的东西糊掉。
    val aiBackdrop = rememberLayerBackdrop()
    val colors = AppColor

    Box(
        Modifier
            .fillMaxSize()
            .background(AppColor.background)
    ) {
        // 关键：**渐变底色和列表一起**录进 backdrop。
        // 只录列表的话，底部栏采样到的是一片空白，玻璃就"透不到颜色"了。
        Box(
            Modifier
                .fillMaxSize()
                .layerBackdrop(aiBackdrop)
        ) {
            // GPU 流体极光动态背景（AI 专属强化版）：多色域扭曲流光 + 极光焦散丝带，处理时自动提速增亮
            DynamicAmbientBackground(
                style = AmbientStyle.AiHero,
                energetic = busy,
                modifier = Modifier.fillMaxSize()
            )

            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().padding(top = topHeight, bottom = dockHeight).clipToBounds(),
                contentPadding = PaddingValues(horizontal = Space.l, vertical = Space.m),
                verticalArrangement = Arrangement.spacedBy(Space.m)
            ) {
                if (mode == AiMode.Chat) {
                    if (chatSummary.isNotBlank()) {
                        item { DotMemoryBanner(summary = chatSummary) }
                    }
                    if (chatTurns.isEmpty() && !busy) {
                        item {
                            DotChatEmptyHero(
                                username = UserManager.username,
                                locationLabel = userLocationLabel,
                                onQuickPrompt = { prompt -> sendChat(prompt) }
                            )
                        }
                    }
                    items(chatTurns) { cTurn ->
                        TurnUserBubble(cTurn.userText)
                        DotChatAiBlock(
                            turn = if (guide.pending != null && cTurn === chatTurns.lastOrNull())
                                cTurn.copy(actions = emptyList()) else cTurn,
                            onActionClick = { act -> handleChatAction(act) },
                            onSpotClick = { spot ->
                                AppHaptics.tap(view)
                                guide.stop()
                                val id = spot.post_id
                                val destination = if (id != null && id > 0) FeedPostDetailActivity.intent(ctx, id)
                                    else Intent(ctx, FeedSearchActivity::class.java).putExtra("query", spot.name)
                                ctx.startActivity(destination)
                            }
                        )
                    }
                } else {
                    if (turns.isEmpty() && !busy) {
                        item {
                            AiEmptyHero(
                                hasImage = hasImage,
                                onPickImage = {
                                    AppHaptics.tap(view)
                                    picker.launch(PhotoPickerActivity.intent(ctx, maxCount = 1))
                                },
                                onQuickPrompt = { prompt -> sendTask(prompt) }
                            )
                        }
                    }

                    if (displayModel != null) {
                        item {
                            AiSourceCard(
                                model = displayModel,
                                generating = busy,
                                revealResult = freshResult?.outputUrl == currentUrl,
                                isResult = currentUrl.isNotBlank(),
                                canQuickPublish = pickedUri != null && currentUrl.isBlank(),
                                onPick = {
                                    AppHaptics.tap(view)
                                    picker.launch(PhotoPickerActivity.intent(ctx, maxCount = 1))
                                },
                                onQuickPublish = {
                                    pickedUri?.let { uri ->
                                        AppHaptics.tap(view)
                                        ctx.startActivity(CreatePostActivity.intent(ctx, uri))
                                    }
                                },
                                onOpen = {
                                    val url = displayModel.toString()
                                    if (url.isNotBlank()) {
                                        AppHaptics.tap(view)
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
                        TurnAiCard(
                            turn = turn,
                            revealResult = turn === freshResult,
                            onRevealed = { if (freshResult === turn) freshResult = null },
                            originalModel = originalModel,
                            actionBusy = actionBusy,
                            onOpenImage = { url ->
                                ctx.startActivity(FeedPhotoViewerActivity.intent(ctx, listOf(url), 0))
                            },
                            onSaveToGallery = { url -> saveResultToGallery(url) },
                            onEditInEditor = { url -> sendResultToEditor(url) },
                            onPublish = { url, summary -> publishResult(url, summary) }
                        )
                    }
                }

                if (busy && mode == AiMode.Task) item { AiBusyCard(status.ifBlank { "正在处理…" }) }
                streamingTurn?.let { turn ->
                    item {
                        TurnUserBubble(turn.userText)
                        DotChatAiBlock(turn, onActionClick = {}, onSpotClick = {}, progress = status)
                    }
                }
            }
        }

        AiTopBar(
            onBack = onBack,
            working = busy,
            onReset = { if (canResetMode()) resetRequestedFor = currentResetToken() },
            mode = mode,
            canReset = canReset,
            modifier = Modifier.align(Alignment.TopCenter).onSizeChanged {
                topHeight = with(density) { it.height.toDp() }
            }
        )

        resetRequestedFor?.let { requestedToken ->
            val confirmAllowed = canConfirmAiReset(requestedToken, currentResetToken(), canReset)
            val isChat = requestedToken.mode == AiMode.Chat
            AlertDialog(
                onDismissRequest = { resetRequestedFor = null },
                title = { Text(if (isChat) "新建对话？" else "重置当前修图任务？") },
                text = {
                    Text(
                        if (!confirmAllowed) "会话已变化或暂不可重置，请取消后重新打开确认。"
                        else if (isChat) "当前摄影对话、记忆和未发送的输入将被清空。"
                        else "当前修图会话的预览、编辑历史和未发送的输入将被清空。"
                    )
                },
                confirmButton = {
                    TextButton(
                        enabled = confirmAllowed,
                        onClick = {
                            val pending = resetRequestedFor
                            resetRequestedFor = null
                            if (canConfirmAiReset(pending, currentResetToken(), canResetMode())) {
                                AppHaptics.confirm(view)
                                resetCurrentMode()
                            } else {
                                toast(ctx, "会话已变化，请重新确认。")
                            }
                        }
                    ) {
                        Text(if (isChat) "新建对话" else "重置任务")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { resetRequestedFor = null }) { Text("取消") }
                }
            )
        }

        AiInputDock(
            backdrop = aiBackdrop,
            guide = guide,
            modifier = Modifier.align(Alignment.BottomCenter).onSizeChanged {
                dockHeight = with(density) { it.height.toDp() }
            },
            mode = mode,
            onModeChange = { if (mode != it && !busy) { guide.stop(); mode = it } },
            value = input,
            onValueChange = { if (guide.pending != null) guide.stop(); input = it },
            busy = busy,
            needLogin = needLogin,
            pickedModel = pickedUri?.toString(),
            onPickImage = { picker.launch(PhotoPickerActivity.intent(ctx, maxCount = 1)) },
            onClearImage = {
                pickedUri = null
                uploadedUrl = ""
                currentUrl = ""
                turns = emptyList()
                AiSessionStore.clear(ctx)
            },
            onSend = { send(input) },
            onLogin = { ctx.startActivity(Intent(ctx, LoginActivity::class.java)) }
        )
        GuideHost(guide) { message ->
            val last = chatTurns.lastOrNull()
            if (last?.actions?.firstOrNull()?.type == "app_shortcut") {
                chatTurns = chatTurns.dropLast(1) + last.copy(reply = message, actions = if (message.startsWith("已完成")) emptyList() else last.actions)
            }
            toast(ctx, message)
        }
    }
}

// ============================================================
// 顶栏
// ============================================================

@Composable
private fun AiTopBar(
    onBack: (origin: Offset?, startRadius: Float) -> Unit,
    working: Boolean,
    onReset: () -> Unit,
    mode: AiMode,
    canReset: Boolean,
    modifier: Modifier = Modifier
) {
    var backCenter by remember { mutableStateOf(Offset.Zero) }
    var backRadius by remember { mutableStateOf(0f) }

    // 严格照 Gemini：左返回圆片 · 标题+灰色模型名 · 右用户头像；整条不铺底，浮在内容上
    Row(
        modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = Space.l, vertical = Space.s),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(42.dp)
                .onGloballyPositioned { coords ->
                    val bounds = coords.boundsInWindow()
                    backCenter = bounds.center
                    backRadius = min(bounds.width, bounds.height) / 2f
                }
                .clip(CircleShape)
                .background(AppColor.surfaceRaised)
                .border(0.7.dp, AppColor.stroke.copy(alpha = 0.6f), CircleShape)
                .clickable {
                    onBack(backCenter.takeIf { it != Offset.Zero }, backRadius)
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "返回",
                tint = AppColor.textPrimary,
                modifier = Modifier.size(20.dp)
            )
        }

        Spacer(Modifier.weight(1f))
        Ghost(Modifier.size(51.dp), working, label = "Dot 小幽灵")
        Spacer(Modifier.weight(1f))

        // 重新开始是独立动作，不再伪装成用户名头像。
        val resetLabel = if (mode == AiMode.Chat) "新建对话" else "重置修图任务"
        Box(
            Modifier
                .size(48.dp)
                .clip(CircleShape)
                .clickable(
                    enabled = canReset,
                    onClickLabel = resetLabel,
                    role = Role.Button,
                    onClick = onReset
                ),
            contentAlignment = Alignment.Center
        ) {
            Box(
                Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(if (canReset) AppColor.accent else AppColor.surfaceRaised),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (mode == AiMode.Chat) Icons.Rounded.Add else Icons.Rounded.RestartAlt,
                    contentDescription = resetLabel,
                    tint = if (canReset) AppColor.accentOn else AppColor.textDisabled,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

// ============================================================
// 空状态：说明能做什么 + 示例
// ============================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiEmptyHero(
    hasImage: Boolean,
    onPickImage: () -> Unit,
    onQuickPrompt: (String) -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = if (hasImage) 24.dp else 64.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            Icons.Rounded.AutoAwesome,
            contentDescription = null,
            tint = AppColor.accent,
            modifier = Modifier.size(if (hasImage) 44.dp else 56.dp)
        )
        Spacer(Modifier.height(Space.l))
        Text(
            text = if (hasImage) "这张照片，想怎么改？" else "即梦写实修图任务",
            color = AppColor.textPrimary,
            fontSize = if (hasImage) 24.sp else 28.sp,
            lineHeight = 36.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(Space.xs))
        Text(
            text = "自动生成优化提示词交由即梦处理 · 严格保持真实摄影质感\n涉及画面材质或画风变化、脱离写实的请求将不予通过",
            color = AppColor.textMuted,
            fontSize = FontSize.caption,
            lineHeight = 19.sp,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(Space.xl))
        if (!hasImage) {
            Row(
                Modifier
                    .clip(RoundedCornerShape(percent = 50))
                    .background(AppColor.accentSoft)
                    .border(0.8.dp, AppColor.accent.copy(alpha = 0.4f), RoundedCornerShape(percent = 50))
                    .clickable(onClick = onPickImage)
                    .padding(horizontal = 22.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Rounded.AddPhotoAlternate,
                    contentDescription = null,
                    tint = AppColor.accent,
                    modifier = Modifier.size(19.dp)
                )
                Spacer(Modifier.width(Space.s))
                Text(
                    text = "添加图片开始修改",
                    color = AppColor.accent,
                    fontSize = FontSize.body,
                    fontWeight = FontWeight.Medium
                )
            }
        } else {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TASK_QUICK_PROMPTS.forEach { prompt ->
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(percent = 50))
                            .background(AppColor.backgroundElevated.copy(alpha = if (AppColor.isDark) 0.76f else 0.88f))
                            .border(0.7.dp, AppColor.stroke.copy(alpha = 0.55f), RoundedCornerShape(percent = 50))
                            .clickable { onQuickPrompt(prompt) }
                            .padding(horizontal = 14.dp, vertical = 9.dp)
                    ) {
                        Text(
                            text = prompt,
                            color = AppColor.textPrimary,
                            fontSize = FontSize.caption,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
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
                .size(6.dp)
                .clip(CircleShape)
                .border(1.1.dp, AppColor.accent.copy(alpha = 0.75f), CircleShape)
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
    generating: Boolean,
    revealResult: Boolean,
    isResult: Boolean,
    canQuickPublish: Boolean,
    onPick: () -> Unit,
    onQuickPublish: () -> Unit,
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
                MosaicImage(
                    model = model,
                    contentDescription = "当前编辑的图片",
                    generating = generating,
                    revealResult = revealResult,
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
                if (canQuickPublish) {
                    Text(
                        text = "去发布",
                        color = AppColor.accent,
                        fontSize = FontSize.label,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(percent = 50))
                            .clickable(onClick = onQuickPublish)
                            .padding(horizontal = Space.s, vertical = Space.xs)
                    )
                }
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
    // 用户气泡使用同色相的浅染色。
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Box(
            Modifier
                .widthIn(max = 300.dp)
                .clip(RoundedCornerShape(26.dp))
                .background(AppColor.accent.copy(alpha = if (AppColor.isDark) .21f else .12f))
                .padding(horizontal = 16.dp, vertical = 11.dp)
        ) {
            Text(
                text = text,
                color = AppColor.textPrimary,
                fontSize = 15.sp,
                lineHeight = 23.sp
            )
        }
    }
}

@Composable
private fun TurnAiCard(
    turn: AiTurn,
    revealResult: Boolean,
    onRevealed: () -> Unit,
    originalModel: Any?,
    actionBusy: Boolean,
    onOpenImage: (String) -> Unit,
    onSaveToGallery: (String) -> Unit,
    onEditInEditor: (String) -> Unit,
    onPublish: (String, String) -> Unit
) {
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val palette = AppColor
    val tone = when {
        turn.failed -> StatusBadgeTone.Error
        turn.rejected -> StatusBadgeTone.Warning
        else -> StatusBadgeTone.Accent
    }
    val badge = remember(palette, tone) { palette.statusBadge(tone) }
    Surface(
        color = Color.Transparent,
        shape = RoundedCornerShape(0.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(vertical = Space.xs)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(percent = 50))
                        .background(badge.container)
                        .padding(horizontal = Space.s, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (turn.rejected || turn.failed) Icons.Rounded.Close else Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = badge.content,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(Modifier.width(Space.xs))
                    Text(
                        text = ACTION_LABELS[turn.action] ?: turn.action.ifBlank { "处理" },
                        color = badge.content,
                        fontSize = if (turn.failed || turn.rejected) FontSize.label else FontSize.caption,
                        fontWeight = FontWeight.Medium
                    )
                }
                Spacer(Modifier.width(Space.s))
                val meta = listOfNotNull(
                    providerLabel(turn.provider).ifBlank { null },
                    if (turn.durationMs > 0) "${turn.durationMs / 1000.0}".let { "${it.take(4)}s" } else null
                ).joinToString(" · ")
                if (meta.isNotBlank()) {
                    Text(meta, color = AppColor.activeHintText, fontSize = FontSize.caption)
                }
            }

            Spacer(Modifier.height(Space.s))
            Text(
                text = turn.reply,
                color = AppColor.textPrimary,
                fontSize = 16.sp,
                lineHeight = 27.sp,
                fontWeight = FontWeight.Normal
            )

            val plan = turn.plan
            if (plan != null && !turn.failed) {
                Spacer(Modifier.height(Space.m))
                PlanRows(plan, turn.action)
            }

            if (turn.outputUrl.isNotBlank()) {
                Spacer(Modifier.height(Space.m))
                val resolvedOut = ApiClient.resolveImageUrl(turn.outputUrl)
                var comparing by remember(turn.outputUrl) { mutableStateOf(false) }
                var skipNextTap by remember(turn.outputUrl) { mutableStateOf(false) }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp)
                        .clip(RoundedCornerShape(Radius.l))
                        .background(AppColor.placeholder)
                        .pointerInput(resolvedOut, originalModel) {
                            detectTapGestures(
                                onPress = {
                                    skipNextTap = false
                                    val holdJob = if (originalModel != null) {
                                        scope.launch {
                                            delay(150L)
                                            skipNextTap = true
                                            comparing = true
                                            AppHaptics.detent(view)
                                        }
                                    } else {
                                        null
                                    }
                                    tryAwaitRelease()
                                    holdJob?.cancel()
                                    if (comparing) {
                                        comparing = false
                                        AppHaptics.lightTap(view)
                                    }
                                },
                                onTap = {
                                    if (!skipNextTap) {
                                        AppHaptics.tap(view)
                                        onOpenImage(resolvedOut)
                                    }
                                    skipNextTap = false
                                }
                            )
                        }
                ) {
                    MosaicImage(
                        model = resolvedOut,
                        contentDescription = "处理结果",
                        revealResult = revealResult,
                        onSettled = { onRevealed() },
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    if (comparing && originalModel != null) {
                        AsyncImage(
                            model = originalModel,
                            contentDescription = "原图对比",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    if (originalModel != null) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(Space.s)
                                .clip(RoundedCornerShape(percent = 50))
                                .background(
                                    if (comparing) AppColor.accent
                                    else PhotoOverlayText.container
                                )
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = if (comparing) "原图" else "长按对比原图",
                                color = if (comparing) AppColor.accentOn else PhotoOverlayText.content,
                                fontSize = FontSize.caption,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }

                // 出片闭环动作条：一键保存相册 / 送去专业编辑器精修 / 一键带图发布
                Spacer(Modifier.height(Space.s))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Space.s)
                ) {
                    ResultActionPill(
                        label = "保存相册",
                        icon = Icons.Rounded.Download,
                        enabled = !actionBusy,
                        primary = false,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            AppHaptics.tap(view)
                            onSaveToGallery(turn.outputUrl)
                        }
                    )
                    ResultActionPill(
                        label = "专业精修",
                        icon = Icons.Rounded.Tune,
                        enabled = !actionBusy,
                        primary = false,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            AppHaptics.tap(view)
                            onEditInEditor(turn.outputUrl)
                        }
                    )
                    ResultActionPill(
                        label = "去发布",
                        icon = Icons.Rounded.Publish,
                        enabled = !actionBusy,
                        primary = true,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            AppHaptics.tap(view)
                            val hint = turn.reply
                                .takeIf { !turn.rejected && !turn.failed && it.isNotBlank() }
                                .orEmpty()
                                .take(80)
                            onPublish(turn.outputUrl, hint)
                        }
                    )
                }
            }

            if (turn.notes.isNotEmpty()) {
                Spacer(Modifier.height(Space.s))
                // Gemini 的 ○ 悬挂缩进：圆点是空心的，正文和上面一行左对齐
                turn.notes.forEach { note ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                    ) {
                        Box(
                            Modifier
                                .padding(top = 8.dp)
                                .size(6.dp)
                                .clip(CircleShape)
                                .border(1.1.dp, AppColor.textMuted.copy(alpha = 0.7f), CircleShape)
                        )
                        Spacer(Modifier.width(14.dp))
                        Text(
                            text = note,
                            color = AppColor.textSecondary,
                            fontSize = 14.sp,
                            lineHeight = 23.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ResultActionPill(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    enabled: Boolean,
    primary: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val bg = if (primary) AppColor.accentSoft else AppColor.surfaceRaised
    val fg = if (primary) AppColor.accent else AppColor.textPrimary
    val borderColor = if (primary) AppColor.accent.copy(alpha = 0.35f) else AppColor.stroke.copy(alpha = 0.6f)
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(bg)
            .border(0.7.dp, borderColor, RoundedCornerShape(percent = 50))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = Space.s, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = fg.copy(alpha = if (enabled) 1f else 0.45f),
            modifier = Modifier.size(15.dp)
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = label,
            color = fg.copy(alpha = if (enabled) 1f else 0.45f),
            fontSize = FontSize.caption,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
    }
}

/** 把计划摊开给用户看：优化后的即梦提示词、目标对象、拒绝原因 */
@Composable
private fun PlanRows(plan: AgentPlan, action: String) {
    val rows = buildList {
        when (action) {
            "reject" -> {
                if (plan.reason.isNotBlank()) add("原因" to plan.reason)
            }
            else -> {
                if (plan.target.isNotBlank()) add("对象" to plan.target)
                if (plan.edit_prompt.isNotBlank()) {
                    add("提示词" to plan.edit_prompt)
                } else {
                    if (plan.preset.isNotBlank()) add("预设" to plan.preset)
                    if (plan.strength > 0.0) add("强度" to "${(plan.strength * 100).toInt()}%")
                }
            }
        }
        if (plan.source.isNotBlank()) {
            add("审核" to if (plan.source == "llm") "写实通过 · 大模型优化" else if (plan.source == "guard") "写实红线拦截" else "本地规则优化")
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
                    modifier = Modifier.width(46.dp)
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
            ThinkingOrb(Modifier.size(44.dp))
            Spacer(Modifier.width(Space.m))
            Text(status, color = AppColor.textSecondary, fontSize = FontSize.body)
        }
    }
}

// ============================================================
// 底部输入坞（Gemini 那种"一个圆角输入条 + 建议"）
// ============================================================

/** 底部「聊天 / 工作」两个视图 */
internal enum class AiMode { Chat, Task }

// Only explicit confirmation for this exact workspace revision may clear its session.
internal data class AiResetToken(val mode: AiMode, val generation: Long)

internal fun nextAiResetGeneration(generation: Long): Long = Math.addExact(generation, 1L)

internal fun canConfirmAiReset(
    requested: AiResetToken?,
    current: AiResetToken,
    canReset: Boolean
): Boolean = requested != null && requested == current && canReset

/** Even a same-value replacement is a new write. No sensitive text is captured in the token. */
internal class ResetTrackedState<T>(
    private val state: MutableState<T>,
    private val onAssigned: () -> Unit
) {
    operator fun getValue(thisRef: Any?, property: KProperty<*>): T = state.value
    operator fun setValue(thisRef: Any?, property: KProperty<*>, value: T) {
        onAssigned()
        state.value = value
    }
}

@Composable
private fun <T> rememberResetTrackedState(initial: T, onAssigned: () -> Unit): ResetTrackedState<T> {
    val state = remember { mutableStateOf(initial) }
    val latestOnAssigned by rememberUpdatedState(onAssigned)
    return remember(state) { ResetTrackedState(state) { latestOnAssigned() } }
}

@Composable
private fun ModeSwitch(
    backdrop: LayerBackdrop,
    mode: AiMode,
    onChange: (AiMode) -> Unit
) {
    // 直接用底部导航那颗组件（LiquidBottomTabs）：胶囊容器 + 会折射的玻璃药丸 + 拖动/按压
    LiquidBottomTabs(
        selectedTabIndex = { if (mode == AiMode.Chat) 0 else 1 },
        onTabSelected = { onChange(if (it == 0) AiMode.Chat else AiMode.Task) },
        backdrop = backdrop,
        tabsCount = 2,
        isDark = AppColor.isDark,
        accentColor = AppColor.accent,
        containerColor = AppColor.navigationGlass,
        barHeight = 44.dp,
        contentPadding = 5.dp,
        edgeInset = 4.dp,
        // 文字会被透镜"复制"一份，位移参数越小重影越轻
        lensDepth = 4.dp,
        lensAmount = 6.dp,
        blurRadius = 3.dp,
        pillColor = AppColor.accentSoft,
        modifier = Modifier.width(180.dp)
    ) {
        ModeTab("聊天", mode == AiMode.Chat) { onChange(AiMode.Chat) }
        ModeTab("工作", mode == AiMode.Task) { onChange(AiMode.Task) }
    }
}

@Composable
private fun RowScope.ModeTab(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    LiquidBottomTab(
        onClick = onClick,
        modifier = Modifier.semantics { this.selected = selected }
    ) {
        Text(
            text = label,
            color = if (selected) AppColor.accent else AppColor.textSecondary,
            fontSize = 15.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal
        )
    }
}

@Composable
private fun AiInputDock(
    backdrop: LayerBackdrop,
    guide: GuideSession,
    value: String,
    onValueChange: (String) -> Unit,
    busy: Boolean,
    needLogin: Boolean,
    pickedModel: String?,
    mode: AiMode,
    onModeChange: (AiMode) -> Unit,
    onPickImage: () -> Unit,
    onClearImage: () -> Unit,
    onSend: () -> Unit,
    onLogin: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ctx = LocalContext.current
    val voice = rememberVoiceInput(mode, enabled = !busy && !needLogin && guide.visit == null,
        onStart = { guide.stop() }) { transcript ->
        val draft = value + transcript
        if (draft.length > 300) toast(ctx, "输入最多 300 字，超出的语音内容未添加")
        onValueChange(draft.take(300))
    }
    // 底部：聊天/任务 分段 + 一颗大胶囊（严格照 Gemini 图二）
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = Space.xxl, vertical = Space.s)
            .navigationBarsPadding()
            .imePadding(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
            GuideOffer(guide)
            if (!needLogin) {
                // 聊天 / 任务：药丸玻璃开关，滑块是另一颗小玻璃，弹簧滑过去
                ModeSwitch(backdrop = backdrop, mode = mode, onChange = onModeChange)
                Spacer(Modifier.height(Space.m))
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
                        text = "登录后即可使用 AI 聊天与即梦修图",
                        color = AppColor.accent,
                        fontSize = FontSize.body,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f)
                    )
                    Text("去登录", color = AppColor.accent, fontSize = FontSize.label)
                }
                return@Column
            }

            // 输入胶囊：真玻璃。图三那种"半透、带一点点蓝、边缘有一道亮线"的感觉就是它
            LiquidGlassSurface(
                backdrop = backdrop,
                shape = RoundedCornerShape(percent = 50),
                tint = AppColor.surfaceRaised.copy(alpha = if (AppColor.isDark) 0.12f else 0.22f),
                pressScale = 1f,
                lensRefraction = 6.dp,
                lensAmount = 12.dp,
                blurRadius = 14.dp,
                shadowElevation = 0.dp,
                isDark = AppColor.isDark,
                modifier = Modifier.fillMaxWidth()
            ) {
            if (voice.active) {
                VoiceCaptureBar(voice)
                return@LiquidGlassSurface
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 64.dp)
                    .padding(start = Space.l, end = Space.m),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 工作模式保留选图与缩略图，语音识别后仍由用户确认发送。
                if (mode == AiMode.Task) {
                    if (pickedModel == null) {
                        Box(
                            Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .clickable(enabled = !busy, onClick = onPickImage),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Rounded.Add,
                                contentDescription = "选择照片",
                                tint = AppColor.textPrimary,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    } else {
                        Box(Modifier.padding(end = Space.xs)) {
                            MosaicImage(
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
                }

                val placeholderText = when {
                    mode == AiMode.Chat -> "问路线、日落天象、器材或软件设置…"
                    pickedModel == null -> "先点左侧 + 加照片，再说怎么改…"
                    else -> "描述你想怎么修改这张照片…"
                }

                Box(
                    Modifier
                        .weight(1f)
                        .padding(horizontal = Space.s),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (value.isEmpty()) {
                        Text(
                            text = placeholderText,
                            color = AppColor.activeHintText,
                            fontSize = 16.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = value,
                        onValueChange = { if (it.length <= 300) onValueChange(it) },
                        textStyle = TextStyle(
                            color = AppColor.textPrimary,
                            fontSize = 17.sp,
                            lineHeight = 23.sp
                        ),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(AppColor.accent),
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (!busy) VoiceStartButton(voice)
                val enabled = value.isNotBlank() && !busy
                val alpha by animateFloatAsState(if (enabled) 1f else 0.30f, label = "send_alpha")
                val dockView = LocalView.current
                // 纯图标发送：没有圆底，只留箭头本身
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(enabled = enabled) {
                            AppHaptics.aiRipple(dockView)
                            onSend()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (busy) {
                        ThinkingOrb(Modifier.size(30.dp))
                    } else {
                        Icon(
                            Icons.Rounded.Send,
                            contentDescription = "发送",
                            tint = AppColor.accent.copy(alpha = alpha),
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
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

// ============================================================
// 会话轻量持久化（SharedPreferences JSON，保留最近 20 轮）
// ============================================================

private data class SavedAiSession(
    val pickedUri: String,
    val uploadedUrl: String,
    val currentUrl: String,
    val turns: List<AiTurn>
)

private object AiSessionStore {
    private const val PREF = "ai_edit_session_v1"
    private const val KEY_JSON = "session_json"
    private const val MAX_TURNS = 20

    fun save(
        ctx: Context,
        pickedUri: String,
        uploadedUrl: String,
        currentUrl: String,
        turns: List<AiTurn>
    ) {
        runCatching {
            val root = JSONObject().apply {
                put("pickedUri", pickedUri)
                put("uploadedUrl", uploadedUrl)
                put("currentUrl", currentUrl)
                val arr = JSONArray()
                turns.takeLast(MAX_TURNS).forEach { t ->
                    val obj = JSONObject().apply {
                        put("instruction", t.instruction)
                        put("reply", t.reply)
                        put("action", t.action)
                        put("outputUrl", t.outputUrl)
                        put("provider", t.provider)
                        put("durationMs", t.durationMs)
                        put("rejected", t.rejected)
                        put("failed", t.failed)
                        put("notes", JSONArray(t.notes))
                        t.plan?.let { p ->
                            put(
                                "plan",
                                JSONObject().apply {
                                    put("action", p.action)
                                    put("preset", p.preset)
                                    put("strength", p.strength)
                                    put("edit_prompt", p.edit_prompt)
                                    put("target", p.target)
                                    put("reason", p.reason)
                                    put("reply", p.reply)
                                    put("source", p.source)
                                }
                            )
                        }
                    }
                    arr.put(obj)
                }
                put("turns", arr)
            }
            ctx.applicationContext
                .getSharedPreferences(PREF, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_JSON, root.toString())
                .apply()
        }
    }

    fun load(ctx: Context): SavedAiSession? = runCatching {
        val raw = ctx.applicationContext
            .getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .getString(KEY_JSON, null)
            ?.takeIf { it.isNotBlank() }
            ?: return null
        val root = JSONObject(raw)
        val arr = root.optJSONArray("turns") ?: JSONArray()
        val turns = buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val notesArr = o.optJSONArray("notes")
                val notes = buildList {
                    if (notesArr != null) {
                        for (j in 0 until notesArr.length()) {
                            notesArr.optString(j).takeIf { it.isNotBlank() }?.let(::add)
                        }
                    }
                }
                val planObj = o.optJSONObject("plan")
                val plan = planObj?.let { p ->
                    AgentPlan(
                        action = p.optString("action", ""),
                        preset = p.optString("preset", ""),
                        strength = p.optDouble("strength", 0.0),
                        edit_prompt = p.optString("edit_prompt", ""),
                        target = p.optString("target", ""),
                        reason = p.optString("reason", ""),
                        reply = p.optString("reply", ""),
                        source = p.optString("source", "")
                    )
                }
                add(
                    AiTurn(
                        instruction = o.optString("instruction", ""),
                        reply = o.optString("reply", ""),
                        action = o.optString("action", ""),
                        outputUrl = o.optString("outputUrl", ""),
                        plan = plan,
                        provider = o.optString("provider", ""),
                        durationMs = o.optInt("durationMs", 0),
                        notes = notes,
                        rejected = o.optBoolean("rejected", false),
                        failed = o.optBoolean("failed", false)
                    )
                )
            }
        }
        SavedAiSession(
            pickedUri = root.optString("pickedUri", ""),
            uploadedUrl = root.optString("uploadedUrl", ""),
            currentUrl = root.optString("currentUrl", ""),
            turns = turns
        )
    }.getOrNull()

    fun clear(ctx: Context) {
        ctx.applicationContext
            .getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_JSON)
            .apply()
    }
}
