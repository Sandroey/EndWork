package com.example.mpfor200.screens

import android.content.Intent
import android.media.ExifInterface
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.mpfor200.imaging.FilterProcessor
import com.example.mpfor200.imaging.ImageIo
import com.example.mpfor200.imaging.PhotoStyle
import com.example.mpfor200.server.AiCaptionRequest
import com.example.mpfor200.server.ApiClient
import com.example.mpfor200.server.PostCreateRequest
import com.example.mpfor200.server.UploadResult
import com.example.mpfor200.tools.LocationHelper
import com.example.mpfor200.tools.UserManager
import com.example.mpfor200.ui.components.AppTopBar
import com.example.mpfor200.ui.components.CompactButton
import com.example.mpfor200.ui.components.EmptyState
import com.example.mpfor200.ui.components.LoadingState
import com.example.mpfor200.ui.components.TopBarTextButton
import com.example.mpfor200.screens.gallery.PhotoPickerActivity
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.FontSize
import com.example.mpfor200.ui.theme.LineHeight
import com.example.mpfor200.ui.theme.NegativeSpaceTheme
import com.example.mpfor200.ui.theme.Radius
import com.example.mpfor200.ui.theme.Space
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * 发布作品。
 *
 * 【为什么必须补这个页面】
 * 改造前，全 App 只有 Agent 自动流水线会调用 createPost ——
 * 也就是说：如果不开 AI、或者 AI 失败，用户根本无法发布任何作品，
 * 整个社区是只读的。这是产品闭环上最大的缺口。
 *
 * 这个页面提供最传统也最可靠的路径：
 *   相册选图 → 套风格（可选）→ 写文案（可一键 AI）→ 定位（可编辑）→ 发布
 */
class CreatePostActivity : ComponentActivity() {

    companion object {
        const val RESULT_POST_ID = "result_post_id"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            NegativeSpaceTheme {
                CreatePostScreen(
                    onClose = { finish() },
                    onPublished = { postId ->
                        setResult(
                            RESULT_OK,
                            Intent().putExtra(RESULT_POST_ID, postId)
                        )
                        finish()
                    }
                )
            }
        }
    }
}

/**
 * 已选图片的本地状态。
 *
 * 只存 URI + EXIF，不存 Bitmap：一条作品最多 9 张，9 张 2048px 的原图加起来
 * 上百 MB，很容易 OOM。预览和上传时按需解码（预览 900、上传 2560），用完即回收。
 */
private data class DraftImage(
    val uri: Uri,
    val exif: Map<String, String>
)

@Composable
fun CreatePostScreen(
    onClose: () -> Unit,
    onPublished: (Long) -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    // 多图草稿：1~9 张，和后端校验、选图页用的是同一个上限
    var drafts by remember { mutableStateOf<List<DraftImage>>(emptyList()) }
    var currentIndex by remember { mutableIntStateOf(0) }
    val current = drafts.getOrNull(currentIndex)
    var styleIndex by remember { mutableStateOf(-1) } // -1 = 原图
    var preview by remember { mutableStateOf<android.graphics.Bitmap?>(null) }

    var caption by remember { mutableStateOf("") }
    var candidates by remember { mutableStateOf<List<String>>(emptyList()) }
    var locationName by remember { mutableStateOf("") }
    var locating by remember { mutableStateOf(false) }

    var decoding by remember { mutableStateOf(false) }
    var uploading by remember { mutableStateOf(false) }
    var uploadNote by remember { mutableStateOf("") }
    var publishing by remember { mutableStateOf(false) }
    var captioning by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    // 已上传结果的缓存：key 是「uri + 风格」，风格一变就要整批重传
    var uploads by remember { mutableStateOf<Map<String, UploadResult>>(emptyMap()) }

    // 调色盘 / 智能构图：处理完把图交回来，替换掉当前这一张（风格归零，因为已经手动调过）
    val studioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode != android.app.Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val path = result.data?.getStringExtra(StudioActivity.EXTRA_RESULT_PATH).orEmpty()
        if (path.isBlank()) return@rememberLauncherForActivityResult
        if (drafts.isEmpty()) return@rememberLauncherForActivityResult
        val replaced = DraftImage(
            uri = Uri.fromFile(java.io.File(path)),
            exif = current?.exif ?: emptyMap()
        )
        drafts = drafts.toMutableList().also { it[currentIndex] = replaced }
        styleIndex = -1
        uploads = emptyMap()
    }

    // 选图：走自建相册页（PhotoPickerActivity），支持 1~9 张多选
    // 不用系统 PickVisualMedia —— 系统选择器只给一个 URI，拿不到拍摄时间/分辨率，
    // 而且 MIUI 等 ROM 会跳去相册 App 的"设为壁纸"流程。
    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode != android.app.Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val uris = result.data
            ?.getStringArrayListExtra(PhotoPickerActivity.EXTRA_SELECTED_URIS)
            .orEmpty()
            .mapNotNull { runCatching { Uri.parse(it) }.getOrNull() }
            .take(PhotoPickerActivity.MAX_SELECTION)
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        error = null
        decoding = true
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                uris.map { uri -> DraftImage(uri, readExif(ctx, uri)) }
            }
            decoding = false
            if (loaded.isEmpty()) {
                error = "这些图片读取失败，换几张试试"
                return@launch
            }
            drafts = loaded
            currentIndex = 0
            styleIndex = -1
            uploads = emptyMap()
            // 自动定位：只在还没填过地点时做，拿不到就让用户手填，不阻塞主流程
            if (locationName.isBlank()) {
                locating = true
                val found = try {
                    LocationHelper.locateWithName(ctx)
                } catch (e: Exception) {
                    null
                }
                locationName = found?.third.orEmpty()
                locating = false
            }
        }
    }

    // 当前这张 + 风格变化时重算预览
    LaunchedEffect(current, styleIndex) {
        val source = current ?: run {
            preview = null
            return@LaunchedEffect
        }
        preview = null
        preview = withContext(Dispatchers.Default) {
            val bmp = ImageIo.decodeSampledFromUri(ctx, source.uri, maxEdge = 900) ?: return@withContext null
            if (styleIndex < 0) {
                bmp
            } else {
                FilterProcessor.applyPreview(
                    bmp,
                    PhotoStyle.fromIndex(styleIndex),
                    maxEdge = 900
                )
            }
        }
    }

    /** 把第 [index] 张按当前风格编码上传，结果按「uri-风格」缓存 */
    suspend fun uploadOne(index: Int): UploadResult? {
        val src = drafts.getOrNull(index) ?: return null
        val key = "${src.uri}-$styleIndex"
        uploads[key]?.let { return it }

        return try {
            val bytes = withContext(Dispatchers.Default) {
                val full = ImageIo.decodeSampledFromUri(ctx, src.uri, maxEdge = 2560)
                    ?: return@withContext null
                val styled = if (styleIndex < 0) {
                    full
                } else {
                    FilterProcessor.applyPreview(
                        full,
                        PhotoStyle.fromIndex(styleIndex),
                        maxEdge = 2560
                    )
                }
                ImageIo.compressToJpeg(styled, maxEdge = 2560, quality = 92)
            }
            if (bytes == null) {
                error = "图片编码失败"
                return null
            }
            val part = MultipartBody.Part.createFormData(
                "file",
                "publish_${System.currentTimeMillis()}_$index.jpg",
                bytes.toRequestBody("image/jpeg".toMediaType())
            )
            val result = ApiClient.api.uploadImage(file = part)
            uploads = uploads + (key to result)
            result
        } catch (e: Exception) {
            error = "图片上传失败：${e.message}"
            null
        }
    }

    /** 逐张上传全部草稿；任意一张失败就整体失败，避免发出缺图的帖子 */
    suspend fun uploadAll(): List<UploadResult>? {
        uploading = true
        uploadNote = ""
        return try {
            val results = mutableListOf<UploadResult>()
            drafts.forEachIndexed { index, _ ->
                uploadNote = "上传中 ${index + 1}/${drafts.size}"
                val up = uploadOne(index) ?: return null
                results += up
            }
            results
        } finally {
            uploading = false
            uploadNote = ""
        }
    }

    fun requestCaption() {
        if (drafts.isEmpty() || captioning) return
        captioning = true
        scope.launch {
            try {
                uploading = true
                uploadNote = "上传中 1/${drafts.size}"
                val up = uploadOne(0)
                uploading = false
                uploadNote = ""
                if (up == null) {
                    captioning = false
                    return@launch
                }
                val resp = ApiClient.api.aiCaption(
                    body = AiCaptionRequest(
                        image_url = up.url,
                        location_name = locationName,
                        style = if (styleIndex >= 0) PhotoStyle.fromIndex(styleIndex).label else "",
                        count = 3
                    )
                )
                val list = resp.candidates.ifEmpty {
                    listOf(resp.caption).filter { it.isNotBlank() }
                }
                candidates = list
                if (list.isNotEmpty()) caption = list.first()
            } catch (e: Exception) {
                uploading = false
                uploadNote = ""
                error = "文案生成失败：${e.message}"
            } finally {
                captioning = false
            }
        }
    }

    fun publish() {
        if (drafts.isEmpty() || publishing) return
        if (!UserManager.isLoggedIn) {
            error = "请先登录后再发布"
            return
        }
        publishing = true
        error = null
        scope.launch {
            try {
                val ups = uploadAll()
                if (ups == null || ups.isEmpty()) {
                    publishing = false
                    return@launch
                }
                val first = ups.first()
                val post = ApiClient.api.createPost(
                    body = PostCreateRequest(
                        image_urls = ups.map { it.url },
                        image_url = first.url,
                        thumbnail_url = first.thumbnail_url,
                        description = caption.trim(),
                        ai_caption = caption.trim(),
                        location_name = locationName.trim(),
                        style = if (styleIndex >= 0) PhotoStyle.fromIndex(styleIndex).label else "",
                        aperture = current?.exif?.get("aperture") ?: "",
                        shutter_speed = current?.exif?.get("shutter") ?: "",
                        iso = current?.exif?.get("iso")?.toIntOrNull() ?: 100,
                        focal_length = current?.exif?.get("focal") ?: "",
                        pixel_width = first.width,
                        pixel_height = first.height
                    )
                )
                onPublished(post.id)
            } catch (e: Exception) {
                error = "发布失败：${e.message}"
                publishing = false
            }
        }
    }

    val canPublish = drafts.isNotEmpty() && !publishing && !uploading && !decoding

    Column(
        Modifier
            .fillMaxSize()
            .background(AppColor.background)
    ) {
        AppTopBar(
            title = "发布作品",
            subtitle = if (publishing) "正在发布…" else "分享你捕捉到的那一束光",
            onBack = onClose,
            actions = {
                TopBarTextButton(
                    text = if (publishing) "发布中" else "发布",
                    onClick = { publish() },
                    enabled = canPublish
                )
            }
        )

        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Space.l)
                .padding(bottom = Space.huge)
        ) {
            Spacer(Modifier.height(Space.m))

            // ============ 图片区域 ============
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(4f / 3f)
                    .clip(RoundedCornerShape(Radius.l))
                    .background(AppColor.placeholder)
                    .border(0.8.dp, AppColor.stroke, RoundedCornerShape(Radius.l))
                    .clickable { picker.launch(PhotoPickerActivity.intent(ctx)) },
                contentAlignment = Alignment.Center
            ) {
                val p = preview
                when {
                    decoding -> LoadingState(label = "正在读取图片")
                    p != null -> Image(
                        bitmap = p.asImageBitmap(),
                        contentDescription = "待发布的作品",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )

                    else -> EmptyState(
                        title = "选择照片",
                        subtitle = "1~9 张，一次可以发布一组",
                        icon = Icons.Rounded.AddPhotoAlternate
                    )
                }

                // 多图时标出"第几张 / 共几张"，顺序就是发布顺序
                if (drafts.size > 1) {
                    Text(
                        text = "${currentIndex + 1} / ${drafts.size}",
                        color = Color.White,
                        fontSize = FontSize.caption,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(Space.s)
                            .clip(RoundedCornerShape(percent = 50))
                            .background(Color.Black.copy(alpha = 0.55f))
                            .padding(horizontal = Space.s, vertical = 2.dp)
                    )
                }

                if (p != null) {
                    Row(
                        Modifier
                            .align(Alignment.BottomEnd)
                            .padding(Space.m)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.55f))
                            .padding(horizontal = Space.m, vertical = Space.xs + 2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AddPhotoAlternate,
                            contentDescription = null,
                            tint = AppColor.textPrimary,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(Space.xs))
                        Text("重选", color = AppColor.textPrimary, fontSize = FontSize.caption)
                    }
                }
                if (uploading) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.45f)),
                        contentAlignment = Alignment.Center
                    ) {
                        LoadingState(label = uploadNote.ifBlank { "上传中" })
                    }
                }
            }

            // ============ 已选图片：缩略图条（点一下切换预览）============
            if (drafts.isNotEmpty()) {
                Spacer(Modifier.height(Space.s))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                    items(count = drafts.size) { index ->
                        Box(
                            Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(Radius.s))
                                .background(AppColor.surface)
                                .then(
                                    if (index == currentIndex) {
                                        Modifier.border(2.dp, AppColor.accent, RoundedCornerShape(Radius.s))
                                    } else Modifier
                                )
                                .clickable { currentIndex = index }
                        ) {
                            AsyncImage(
                                model = drafts[index].uri,
                                contentDescription = "第 ${index + 1} 张",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                    item {
                        Box(
                            Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(Radius.s))
                                .background(AppColor.surface)
                                .border(0.8.dp, AppColor.stroke, RoundedCornerShape(Radius.s))
                                .clickable(enabled = !uploading && !decoding) {
                                    picker.launch(PhotoPickerActivity.intent(ctx))
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AddPhotoAlternate,
                                contentDescription = "重新选择图片",
                                tint = AppColor.textSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }

            // ============ 风格 ============
            AnimatedVisibility(visible = drafts.isNotEmpty()) {
                Column {
                    Spacer(Modifier.height(Space.l))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(Space.s)
                    ) {
                        StyleChip("原图", styleIndex == -1) { styleIndex = -1 }
                        PhotoStyle.ALL.forEachIndexed { index, style ->
                            StyleChip(style.label, styleIndex == index) { styleIndex = index }
                        }
                    }
                    if (styleIndex >= 0) {
                        Spacer(Modifier.height(Space.xs))
                        Text(
                            text = PhotoStyle.fromIndex(styleIndex).desc,
                            color = AppColor.textMuted,
                            fontSize = FontSize.caption
                        )
                    }
                    Spacer(Modifier.height(Space.s))
                    // 调色盘与智能构图：比"选一个滤镜"更细的手动控制
                    Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                        CompactButton(
                            text = "调色盘 · 构图",
                            onClick = {
                                current?.uri?.let { uri ->
                                    studioLauncher.launch(StudioActivity.intent(ctx, uri))
                                }
                            },
                            enabled = !decoding && !uploading,
                            icon = Icons.Rounded.Tune
                        )
                        Text(
                            text = "色温/分离色调 + 水平与三分校正",
                            color = AppColor.textMuted,
                            fontSize = FontSize.caption,
                            modifier = Modifier.align(Alignment.CenterVertically)
                        )
                    }
                }
            }

            // ============ 文案 ============
            AnimatedVisibility(visible = drafts.isNotEmpty()) {
                Column {
                    Spacer(Modifier.height(Space.xl))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "文案",
                            color = AppColor.textSecondary,
                            fontSize = FontSize.body,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(Modifier.weight(1f))
                        CompactButton(
                            text = if (captioning) "生成中" else "AI 帮我写",
                            onClick = { requestCaption() },
                            enabled = !captioning && !uploading,
                            icon = Icons.Rounded.AutoAwesome
                        )
                    }
                    Spacer(Modifier.height(Space.s))
                    TextField(
                        value = caption,
                        onValueChange = { if (it.length <= 300) caption = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(112.dp),
                        placeholder = {
                            Text(
                                "写点什么，让这张照片有故事",
                                color = AppColor.textDisabled,
                                fontSize = FontSize.body
                            )
                        },
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = AppColor.surface,
                            unfocusedContainerColor = AppColor.surface,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                            cursorColor = AppColor.accent,
                            focusedTextColor = AppColor.textPrimary,
                            unfocusedTextColor = AppColor.textPrimary
                        ),
                        shape = RoundedCornerShape(Radius.m),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default)
                    )
                    Row(Modifier.fillMaxWidth()) {
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = "${caption.length}/300",
                            color = AppColor.textDisabled,
                            fontSize = FontSize.caption
                        )
                    }

                    // AI 候选文案
                    if (candidates.size > 1) {
                        Spacer(Modifier.height(Space.s))
                        Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                            candidates.filter { it != caption }.take(2).forEach { alt ->
                                Text(
                                    text = "试试：「$alt」",
                                    color = AppColor.accent.copy(alpha = 0.85f),
                                    fontSize = FontSize.caption,
                                    lineHeight = LineHeight.caption,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(Radius.xs))
                                        .clickable { caption = alt }
                                        .padding(Space.xs)
                                )
                            }
                        }
                    }
                }
            }

            // ============ 位置 ============
            AnimatedVisibility(visible = drafts.isNotEmpty()) {
                Column {
                    Spacer(Modifier.height(Space.xl))
                    Text(
                        text = "拍摄地点",
                        color = AppColor.textSecondary,
                        fontSize = FontSize.body,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(Modifier.height(Space.s))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(Radius.m))
                            .background(AppColor.surface)
                            .padding(horizontal = Space.m, vertical = Space.xs),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LocationOn,
                            contentDescription = null,
                            tint = AppColor.textMuted,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(Space.s))
                        TextField(
                            value = locationName,
                            onValueChange = { locationName = it },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            placeholder = {
                                Text(
                                    if (locating) "正在定位…" else "未标注地点",
                                    color = AppColor.textDisabled,
                                    fontSize = FontSize.body
                                )
                            },
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                                cursorColor = AppColor.accent,
                                focusedTextColor = AppColor.textPrimary,
                                unfocusedTextColor = AppColor.textPrimary
                            )
                        )
                    }
                }
            }

            // ============ 拍摄参数（有 EXIF 才展示）============
            val exif = current?.exif
            if (exif != null && exif.isNotEmpty()) {
                Spacer(Modifier.height(Space.l))
                Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                    exif["aperture"]?.let { ExifChip("光圈", it) }
                    exif["shutter"]?.let { ExifChip("快门", it) }
                    exif["iso"]?.let { ExifChip("ISO", it) }
                }
            }

            // ============ 错误 ============
            AnimatedVisibility(visible = error != null) {
                Column {
                    Spacer(Modifier.height(Space.l))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(Radius.s))
                            .background(AppColor.danger.copy(alpha = 0.12f))
                            .padding(Space.m)
                    ) {
                        Text(
                            text = error.orEmpty(),
                            color = AppColor.danger,
                            fontSize = FontSize.body,
                            lineHeight = LineHeight.body
                        )
                    }
                }
            }

            Spacer(Modifier.height(Space.xxl))

            // ============ 主按钮 ============
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .clip(RoundedCornerShape(Radius.m))
                    .background(
                        if (canPublish) AppColor.accent.copy(alpha = 0.9f)
                        else AppColor.surface
                    )
                    .clickable(enabled = canPublish) { publish() },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = when {
                        publishing -> "发布中…"
                        drafts.isEmpty() -> "请先选择照片"
                        else -> "发布作品"
                    },
                    color = if (canPublish) Color.Black else AppColor.textDisabled,
                    fontSize = FontSize.bodyLarge,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun StyleChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(Radius.pill))
            .background(if (selected) AppColor.textPrimary else AppColor.surface)
            .border(
                0.8.dp,
                if (selected) Color.Transparent else AppColor.stroke,
                RoundedCornerShape(Radius.pill)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = Space.l),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) Color.Black else AppColor.textSecondary,
            fontSize = FontSize.body,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

@Composable
private fun ExifChip(label: String, value: String) {
    Row(
        Modifier
            .clip(RoundedCornerShape(Radius.xs))
            .background(AppColor.surface)
            .padding(horizontal = Space.s, vertical = Space.xxs + 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, color = AppColor.textDisabled, fontSize = FontSize.micro)
        Spacer(Modifier.width(Space.xxs + 2.dp))
        Text(text = value, color = AppColor.textSecondary, fontSize = FontSize.micro)
    }
}

/** 读取 EXIF 里的拍摄参数；读不到就返回空 Map，页面自动隐藏这一块 */
private fun readExif(ctx: android.content.Context, uri: Uri): Map<String, String> {
    return try {
        ctx.contentResolver.openInputStream(uri)?.use { stream ->
            val exif = ExifInterface(stream)
            val result = mutableMapOf<String, String>()

            exif.getAttribute(ExifInterface.TAG_F_NUMBER)?.let {
                result["aperture"] = "f/$it"
            }
            exif.getAttribute(ExifInterface.TAG_EXPOSURE_TIME)?.let { raw ->
                // 框架返回的是秒数（如 0.008），转成摄影师习惯的 1/125
                val seconds = raw.toDoubleOrNull()
                if (seconds != null && seconds > 0) {
                    result["shutter"] = if (seconds >= 1.0) {
                        "${seconds.toInt()}s"
                    } else {
                        "1/${Math.round(1.0 / seconds)}"
                    }
                } else {
                    result["shutter"] = raw
                }
            }
            @Suppress("DEPRECATION")
            exif.getAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS)?.let {
                result["iso"] = it
            }
            exif.getAttribute(ExifInterface.TAG_FOCAL_LENGTH)?.let { raw ->
                val mm = raw.split("/").let { parts ->
                    if (parts.size == 2) {
                        parts[0].toDoubleOrNull()
                            ?.div(parts[1].toDoubleOrNull() ?: 1.0)
                    } else {
                        raw.toDoubleOrNull()
                    }
                }
                if (mm != null) result["focal"] = "${mm.toInt()}mm"
            }
            result
        } ?: emptyMap()
    } catch (e: Exception) {
        emptyMap()
    }
}