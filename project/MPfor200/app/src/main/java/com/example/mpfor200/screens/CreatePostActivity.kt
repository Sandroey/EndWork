package com.example.mpfor200.screens

import android.Manifest
import android.content.Intent
import android.media.ExifInterface
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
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
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.key
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.example.mpfor200.agent.consent.ConsentAuthUiNotice
import com.example.mpfor200.agent.consent.ConsentImageSourceSyntax
import com.example.mpfor200.screens.editor.EditorExportProof
import com.example.mpfor200.screens.editor.EditorExportVerification
import com.example.mpfor200.ui.effects.EditorSuccessCelebrations
import com.example.mpfor200.ui.effects.SuccessCelebrationOverlay
import com.example.mpfor200.ui.effects.SuccessCelebrationPulse
import com.example.mpfor200.ui.effects.SuccessCelebrationTicket
import com.example.mpfor200.ui.effects.MosaicImage
import com.example.mpfor200.imaging.CardLayout
import com.example.mpfor200.imaging.FilterProcessor
import com.example.mpfor200.imaging.ImageIo
import com.example.mpfor200.imaging.PhotoCardComposer
import com.example.mpfor200.imaging.PhotoStyle
import com.example.mpfor200.screens.editor.PhotoEditorActivity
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
import com.example.mpfor200.ui.glass.AmbientStyle
import com.example.mpfor200.ui.glass.DynamicAmbientBackground
import com.example.mpfor200.ui.haptics.AppHaptics
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.FontSize
import com.example.mpfor200.ui.theme.LineHeight
import com.example.mpfor200.ui.theme.NegativeSpaceTheme
import com.example.mpfor200.ui.theme.Radius
import com.example.mpfor200.ui.theme.Space
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.util.concurrent.atomic.AtomicReference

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
class CreatePostActivity : com.example.mpfor200.ui.transition.TransitionActivity() {
    // TransitionActivity can delay super.finish() for its blur handoff. Revoke
    // decoration/admission immediately on the real Back/finish, not on that later callback.
    internal var editOwnerDeparting by mutableStateOf(false)
        private set

    override fun finish() {
        editOwnerDeparting = true
        super.finish()
    }

    companion object {
        const val RESULT_POST_ID = "result_post_id"
        const val EXTRA_INITIAL_URI = "extra_initial_uri"
        const val EXTRA_INITIAL_CAPTION = "extra_initial_caption"

        fun intent(
            context: android.content.Context,
            initialUri: Uri? = null,
            initialCaption: String = ""
        ): Intent = Intent(context, CreatePostActivity::class.java).apply {
            if (initialUri != null) putExtra(EXTRA_INITIAL_URI, initialUri.toString())
            if (initialCaption.isNotBlank()) putExtra(EXTRA_INITIAL_CAPTION, initialCaption)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val initialUri = intent.getStringExtra(EXTRA_INITIAL_URI)
            ?.takeIf { it.isNotBlank() }
            ?.let { runCatching { Uri.parse(it) }.getOrNull() }
        val initialCaption = intent.getStringExtra(EXTRA_INITIAL_CAPTION).orEmpty()
        setContent {
            NegativeSpaceTheme {
                CreatePostScreen(
                    initialUri = initialUri,
                    initialCaption = initialCaption,
                    ownerActivity = this@CreatePostActivity,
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
 * 上百 MB，很容易 OOM。预览和上传独立解码，发布时一次只处理一张。
 */
private val CAPTION_TONES = listOf(
    "minimal" to "极简留白",
    "poetic" to "胶片诗意",
    "documentary" to "城市纪实",
    "technical" to "专业参数"
)

private data class DraftImage(
    val uri: Uri,
    val exif: Map<String, String>
)

/** Receipt decorations are page-local; actual draft result admission stays independent. */
private class PostEditLaunchReceipt(val request: PostEditRequest, val ticket: SuccessCelebrationTicket,
                                    val notice: ConsentAuthUiNotice)
private class PostEditDisplay(val launch: PostEditLaunchReceipt, val draft: DraftImage,
                              val expected: EditorExportProof, val layout: CardLayout,
                              val caption: String, val location: String)
private class PostEditPreview(val display: PostEditDisplay, val bitmap: android.graphics.Bitmap,
                              val proof: EditorExportProof)
private class PostEditMount(val preview: PostEditPreview, val coordinates: LayoutCoordinates)

@Composable
fun CreatePostScreen(
    initialUri: Uri? = null,
    initialCaption: String = "",
    ownerActivity: CreatePostActivity,
    onClose: () -> Unit,
    onPublished: (Long) -> Unit
) {
    val ctx = LocalContext.current
    val view = androidx.compose.ui.platform.LocalView.current
    val scope = rememberCoroutineScope()

    // 多图草稿：1~9 张，和后端校验、选图页用的是同一个上限
    var drafts by remember { mutableStateOf<List<DraftImage>>(emptyList()) }
    var currentIndex by remember { mutableIntStateOf(0) }
    val current = drafts.getOrNull(currentIndex)
    var styleIndex by remember { mutableStateOf(-1) } // -1 = 原图
    var preview by remember { mutableStateOf<android.graphics.Bitmap?>(null) }

    var caption by remember { mutableStateOf(initialCaption.take(300)) }
    var captionTone by remember { mutableStateOf("minimal") }
    var captionSeed by remember { mutableIntStateOf(0) }
    var cardLayout by remember { mutableStateOf(CardLayout.NONE) }
    var exportingCard by remember { mutableStateOf(false) }
    var candidates by remember { mutableStateOf<List<String>>(emptyList()) }
    var locationName by remember { mutableStateOf("") }
    var locating by remember { mutableStateOf(false) }

    // 经纬度必须跟着地名一起提交：以前只发了名字、没发坐标，
    // 后端 latitude/longitude 落的是 0.0，地图上所有自己发的帖子都堆在几内亚湾。
    var latitude by remember { mutableDoubleStateOf(0.0) }
    var longitude by remember { mutableDoubleStateOf(0.0) }
    var accuracyM by remember { mutableFloatStateOf(0f) }
    var locationDenied by remember { mutableStateOf(!LocationHelper.hasPermission(ctx)) }

    var decoding by remember { mutableStateOf(false) }
    var uploading by remember { mutableStateOf(false) }
    var uploadNote by remember { mutableStateOf("") }
    var publishing by remember { mutableStateOf(false) }
    var captioning by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    // 已上传结果的缓存：key 是「uri + 风格」，风格一变就要整批重传
    var uploads by remember { mutableStateOf<Map<String, UploadResult>>(emptyMap()) }

    val editOwner = remember(ownerActivity) { Any() }
    val editGate = remember(editOwner) { PostEditResultGate() }
    var pendingEdit by remember(editOwner) { mutableStateOf<PostEditRequest?>(null) }
    var pendingReceipt by remember(editOwner) { mutableStateOf<PostEditLaunchReceipt?>(null) }
    var editDisplay by remember(editOwner) { mutableStateOf<PostEditDisplay?>(null) }
    val publishedEditDisplay = remember(editOwner) { AtomicReference<PostEditDisplay?>(null) }
    var verifiedEditPreview by remember(editOwner) { mutableStateOf<PostEditPreview?>(null) }
    var editMount by remember(editOwner) { mutableStateOf<PostEditMount?>(null) }
    var editPulse by remember(editOwner) { mutableStateOf<SuccessCelebrationPulse?>(null) }
    var editPulseDisplay by remember(editOwner) { mutableStateOf<PostEditDisplay?>(null) }
    var editForeground by remember(editOwner) { mutableStateOf(ownerActivity.lifecycle.currentState == Lifecycle.State.RESUMED) }
    val actualNotice by UserManager.consentAuthNotices.collectAsState()
    val postScroll = rememberScrollState()

    fun displayCurrent(display: PostEditDisplay): Boolean =
        !ownerActivity.editOwnerDeparting && !ownerActivity.isFinishing && !ownerActivity.isDestroyed &&
            !decoding && !uploading && !publishing && !exportingCard &&
            UserManager.consentAuthNoticeNow() === display.launch.notice &&
            currentIndex == display.launch.request.slot && drafts.getOrNull(currentIndex) === display.draft &&
            styleIndex == -1 && cardLayout == display.layout &&
            (cardLayout == CardLayout.NONE || currentIndex != 0 ||
                (caption == display.caption && locationName == display.location))

    fun clearEditDisplay(expected: PostEditDisplay? = editDisplay) {
        if (expected == null || editDisplay !== expected) return
        publishedEditDisplay.compareAndSet(expected, null)
        editDisplay = null
        verifiedEditPreview = null
        editMount = null
        runCatching { EditorSuccessCelebrations.returns.cancel(expected.launch.ticket, editOwner) }
    }
    fun clearEditPulse() {
        editPulse = null
        editPulseDisplay = null
    }
    fun cancelPendingReceipt(request: PostEditRequest) {
        val receipt = pendingReceipt?.takeIf { it.request === request } ?: return
        pendingReceipt = null
        runCatching { EditorSuccessCelebrations.returns.cancel(receipt.ticket, editOwner) }
    }

    DisposableEffect(editOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> editForeground = true
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    editForeground = false
                    clearEditDisplay()
                    clearEditPulse()
                    // Preserve only the exact outstanding local ActivityResult, not a pulse.
                }
                Lifecycle.Event.ON_DESTROY -> {
                    editForeground = false
                    clearEditDisplay()
                    clearEditPulse()
                    pendingEdit?.let { request -> cancelPendingReceipt(request); editGate.cancel(request) }
                    pendingEdit = null
                }
                else -> Unit
            }
        }
        ownerActivity.lifecycle.addObserver(observer)
        onDispose {
            ownerActivity.lifecycle.removeObserver(observer)
            editForeground = false
            clearEditDisplay()
            clearEditPulse()
            pendingEdit?.let { request -> cancelPendingReceipt(request); editGate.cancel(request) }
            pendingEdit = null
        }
    }

    LaunchedEffect(actualNotice, current, currentIndex, styleIndex, cardLayout, caption, locationName,
        decoding, uploading, publishing, exportingCard) {
        pendingReceipt?.takeIf { it.notice !== actualNotice }?.let { cancelPendingReceipt(it.request) }
        editDisplay?.takeUnless(::displayCurrent)?.let { clearEditDisplay(it) }
        if (editPulseDisplay?.let { !displayCurrent(it) } == true) clearEditPulse()
    }

    fun launchLocalEdit(route: PostEditRoute, launch: (Intent) -> Unit) {
        val draft = drafts.getOrNull(currentIndex) ?: return
        val notice = UserManager.consentAuthNoticeNow()
        if (notice.terminal || !editForeground || ownerActivity.lifecycle.currentState != Lifecycle.State.RESUMED ||
            ownerActivity.editOwnerDeparting || ownerActivity.isFinishing || ownerActivity.isDestroyed ||
            decoding || uploading || publishing || pendingEdit != null) return
        clearEditDisplay()
        clearEditPulse()
        val request = editGate.begin(route, editOwner, notice, currentIndex, draft) ?: return
        pendingEdit = request
        val ticket = runCatching {
            EditorSuccessCelebrations.returns.prepare(editOwner, notice, request.nonce)
        }.getOrNull()
        if (ticket != null) pendingReceipt = PostEditLaunchReceipt(request, ticket, notice)
        val destination = when (route) {
            PostEditRoute.STUDIO -> StudioActivity.intent(ctx, draft.uri)
            PostEditRoute.EDITOR -> Intent(ctx, PhotoEditorActivity::class.java)
                .putExtra(PhotoEditorActivity.EXTRA_IMAGE_URI, draft.uri.toString())
        }.putExtra(PhotoPickerActivity.EXTRA_CONSENT_SELECTION_REQUEST, request.nonce)
        ticket?.let { destination.putExtra(EditorSuccessCelebrations.EXTRA_NONCE, it.nonce) }
        if (pendingEdit !== request || !editGate.matches(request, editOwner, UserManager.consentAuthNoticeNow(),
                currentIndex, drafts.getOrNull(currentIndex)) ||
            !editForeground || ownerActivity.lifecycle.currentState != Lifecycle.State.RESUMED ||
            ownerActivity.editOwnerDeparting || ownerActivity.isFinishing || ownerActivity.isDestroyed ||
            decoding || uploading || publishing) {
            if (editGate.cancel(request) && pendingEdit === request) pendingEdit = null
            cancelPendingReceipt(request)
            return
        }
        try {
            launch(destination)
        } catch (_: Exception) {
            if (editGate.cancel(request) && pendingEdit === request) {
                pendingEdit = null
                error = "无法打开本机编辑器"
            }
            cancelPendingReceipt(request)
        }
    }

    fun admitEditReturn(route: PostEditRoute, result: androidx.activity.result.ActivityResult) {
        val notice = UserManager.consentAuthNoticeNow()
        val resultOk = result.resultCode == android.app.Activity.RESULT_OK
        val data = result.data
        val nonce = data?.getStringExtra(PhotoPickerActivity.EXTRA_CONSENT_SELECTION_REQUEST)
        val settled = editGate.consume(route, nonce, resultOk, editOwner, notice,
            currentIndex, drafts.getOrNull(currentIndex)) ?: return
        val request = settled.request
        if (pendingEdit !== request) return
        pendingEdit = null
        val receipt = pendingReceipt?.takeIf { it.request === request }
        if (receipt != null) pendingReceipt = null
        val raw = when (route) {
            PostEditRoute.EDITOR -> data?.getStringExtra(PhotoEditorActivity.EXTRA_RESULT_URI)
            PostEditRoute.STUDIO -> data?.getStringExtra(StudioActivity.EXTRA_RESULT_PATH)?.let { path ->
                File(path).takeIf { it.isAbsolute && it.path == path }?.let { Uri.fromFile(it).toString() }
            }
        }
        val acceptedPath = raw?.let { ConsentImageSourceSyntax.exactEditorPath(it, ctx.cacheDir.absolutePath) }
        if (!settled.accepted || notice.terminal || ownerActivity.editOwnerDeparting ||
            ownerActivity.isFinishing || ownerActivity.isDestroyed ||
            decoding || uploading || publishing || raw == null || acceptedPath == null || UserManager.consentAuthNoticeNow() !== notice ||
            drafts.getOrNull(request.slot) !== request.draft || request.slot != currentIndex) {
            receipt?.let { runCatching { EditorSuccessCelebrations.returns.cancel(it.ticket, editOwner) } }
            if (resultOk) error = "编辑结果已失效，未替换当前照片"
            return
        }
        clearEditDisplay()
        clearEditPulse()
        val original = drafts[request.slot]
        val replaced = DraftImage(Uri.parse(raw), original.exif)
        drafts = drafts.toMutableList().also { it[request.slot] = replaced }
        styleIndex = -1
        uploads = emptyMap()
        // Never let the old decoded bitmap stand in for the accepted new output.
        preview = null
        if (route == PostEditRoute.EDITOR) AppHaptics.confirm(view)
        if (receipt == null) return
        val expected = runCatching {
            EditorSuccessCelebrations.returns.acceptReturned(receipt.ticket, editOwner, notice, nonce,
                data?.getStringExtra(EditorSuccessCelebrations.EXTRA_NONCE), resultOk,
                selectionAccepted = true, returnedUri = raw)
        }.getOrNull()
        if (expected == null) {
            runCatching { EditorSuccessCelebrations.returns.cancel(receipt.ticket, editOwner) }
            return
        }
        val display = PostEditDisplay(receipt, replaced, expected, cardLayout, caption, locationName)
        if (!displayCurrent(display)) {
            runCatching { EditorSuccessCelebrations.returns.cancel(receipt.ticket, editOwner) }
            return
        }
        editDisplay = display
        publishedEditDisplay.set(display)
    }

    fun mountCurrent(mount: PostEditMount): Boolean {
        val proof = mount.preview
        val display = proof.display
        val coordinates = mount.coordinates
        if (editMount !== mount || verifiedEditPreview !== proof || editDisplay !== display ||
            preview !== proof.bitmap || !displayCurrent(display) || !editForeground ||
            ownerActivity.lifecycle.currentState != Lifecycle.State.RESUMED ||
            !view.isAttachedToWindow || !view.isShown || view.windowVisibility != android.view.View.VISIBLE ||
            !coordinates.isAttached) return false
        val bounds = runCatching { coordinates.boundsInWindow() }.getOrNull() ?: return false
        return coordinates.isAttached && bounds.width.isFinite() && bounds.height.isFinite() &&
            bounds.width > 0f && bounds.height > 0f
    }

    LaunchedEffect(editMount, verifiedEditPreview, editForeground,
        if (editDisplay != null) postScroll.value else 0) {
        val mount = editMount ?: return@LaunchedEffect
        if (!mountCurrent(mount)) return@LaunchedEffect
        withFrameNanos { }
        if (!mountCurrent(mount)) return@LaunchedEffect
        val display = mount.preview.display
        val pulse = runCatching {
            EditorSuccessCelebrations.returns.claimMounted(display.launch.ticket, editOwner,
                display.launch.notice, mount.preview.proof, foreground = true, mounted = true)
        }.getOrNull()
        val stillCurrent = mountCurrent(mount)
        clearEditDisplay(display)
        if (pulse != null && stillCurrent && displayCurrent(display)) {
            editPulseDisplay = display
            editPulse = pulse
        }
    }

    /** 定位动作：拿坐标 + 反查地名，一并写进状态 */
    fun resolveLocation() {
        if (!LocationHelper.hasPermission(ctx)) {
            locationDenied = true
            return
        }
        locating = true
        locationDenied = false
        scope.launch {
            val found = LocationHelper.locateWithName(ctx, timeoutMs = 6000L)
            if (found != null) {
                val (fix, name) = found
                latitude = fix.latitude
                longitude = fix.longitude
                accuracyM = fix.accuracyM
                locationName = name
            } else {
                // 手机定不出来（室内/没权限/飞行模式）就用照片自带的 GPS，
                // 总比提交 (0,0) 让帖子全堆到海里强
                val exifLat = current?.exif?.get("gps_lat")?.toDoubleOrNull()
                val exifLon = current?.exif?.get("gps_lon")?.toDoubleOrNull()
                if (exifLat != null && exifLon != null) {
                    latitude = exifLat
                    longitude = exifLon
                    if (locationName.isBlank()) {
                        locationName = LocationHelper.reverseGeocode(ctx, exifLat, exifLon)
                    }
                }
            }
            locating = false
        }
    }

    // 定位权限：首次进入就申请，拒绝后界面会显示「开启定位」按钮可以再试
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        val ok = granted[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            granted[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
            LocationHelper.hasPermission(ctx)
        locationDenied = !ok
        if (ok) resolveLocation()
    }

    // 进入发布页先申请一次（用户已经授权过就不会弹窗，直接定位）
    LaunchedEffect(Unit) {
        if (!LocationHelper.hasPermission(ctx)) {
            locationPermissionLauncher.launch(LocationHelper.requiredPermissions())
        }
    }

    // 从 AI 修图页等入口直接带图进来：自动载入首张草稿并触发定位
    LaunchedEffect(initialUri) {
        val uri = initialUri ?: return@LaunchedEffect
        if (drafts.isNotEmpty()) return@LaunchedEffect
        decoding = true
        val exif = withContext(Dispatchers.IO) { readExif(ctx, uri) }
        decoding = false
        drafts = listOf(DraftImage(uri, exif))
        currentIndex = 0
        styleIndex = -1
        uploads = emptyMap()
        if (latitude == 0.0 && longitude == 0.0) {
            resolveLocation()
        }
    }

    // Both local editors return to the exact original draft slot and request.
    val studioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result -> admitEditReturn(PostEditRoute.STUDIO, result) }

    val editorLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result -> admitEditReturn(PostEditRoute.EDITOR, result) }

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
        clearEditDisplay()
        clearEditPulse()
        pendingEdit?.let { request ->
            cancelPendingReceipt(request)
            if (editGate.cancel(request) && pendingEdit === request) pendingEdit = null
        }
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
            // 自动定位：只在还没拿到坐标时做，拿不到就让用户手填/重试，不阻塞主流程
            if (latitude == 0.0 && longitude == 0.0) {
                resolveLocation()
            }
        }
    }

    // 当前这张 + 风格 + 展签排版变化时重算预览（文案输入期仅启用展签时轻微防抖）
    val cardPreviewCaption = if (cardLayout != CardLayout.NONE && currentIndex == 0) caption else ""
    val cardPreviewLocation = if (cardLayout != CardLayout.NONE && currentIndex == 0) locationName else ""
    LaunchedEffect(current, currentIndex, styleIndex, cardLayout, cardPreviewCaption, cardPreviewLocation) {
        verifiedEditPreview = null
        editMount = null
        val source = current ?: run {
            preview = null
            return@LaunchedEffect
        }
        if (cardLayout != CardLayout.NONE && currentIndex == 0 && preview != null) {
            delay(120L)
        }
        val renderedStyle = styleIndex
        val renderedLayout = cardLayout
        val renderedSlot = currentIndex
        val display = editDisplay?.takeIf { it.draft === source && displayCurrent(it) }
        val rendered = withContext(Dispatchers.Default) {
            val bmp = ImageIo.decodeSampledFromUri(ctx, source.uri, maxEdge = 900) ?: return@withContext null
            val styled = if (renderedStyle < 0) {
                bmp
            } else {
                FilterProcessor.applyPreview(
                    bmp,
                    PhotoStyle.fromIndex(renderedStyle),
                    maxEdge = 900
                )
            }
            if (renderedLayout != CardLayout.NONE && renderedSlot == 0) {
                val composed = PhotoCardComposer.compose(
                    source = styled,
                    layout = renderedLayout,
                    caption = cardPreviewCaption,
                    location = cardPreviewLocation,
                    exif = source.exif,
                    author = UserManager.username
                )
                if (styled !== bmp && styled !== composed) styled.recycle()
                if (bmp !== composed) bmp.recycle()
                composed
            } else {
                styled
            }
        }
        preview = rendered
        // Preview can appear immediately; receipt verification never delays ordinary editing.
        if (display != null && rendered != null && editDisplay === display && displayCurrent(display)) {
            val proof = withContext(Dispatchers.IO) {
                EditorExportVerification.inspect(ctx.cacheDir, display.draft.uri.toString(),
                    stillCurrent = { publishedEditDisplay.get() === display &&
                        UserManager.consentAuthNoticeNow() === display.launch.notice },
                    expectedWidth = display.expected.width, expectedHeight = display.expected.height)
            }
            if (proof != null && proof == display.expected && editDisplay === display && preview === rendered && displayCurrent(display))
                verifiedEditPreview = PostEditPreview(display, rendered, proof)
            else clearEditDisplay(display)
        } else if (display != null) clearEditDisplay(display)
    }

    /** 把第 [index] 张按当前风格（及可选展签排版）编码上传，结果按组合键缓存 */
    suspend fun uploadOne(index: Int, applyCard: Boolean = false): UploadResult? {
        val src = drafts.getOrNull(index) ?: return null
        val style = styleIndex
        val layout = if (applyCard) cardLayout else CardLayout.NONE
        val cardKey = if (layout != CardLayout.NONE) {
            "${layout.id}-${caption.trim().hashCode()}-${locationName.trim().hashCode()}"
        } else {
            "raw"
        }
        val key = "${src.uri}-$style-$cardKey"
        uploads[key]?.let { return it }

        return try {
            val bytes = withContext(Dispatchers.Default) {
                val full = ImageIo.decodeForPost(ctx, src.uri)
                val styled = try {
                    if (style < 0) full else FilterProcessor.apply(full, PhotoStyle.fromIndex(style))
                } finally {
                    if (style >= 0) full.recycle()
                }
                val finalBmp = try {
                    if (layout != CardLayout.NONE) {
                        PhotoCardComposer.compose(
                            source = styled,
                            layout = layout,
                            caption = caption,
                            location = locationName,
                            exif = src.exif,
                            author = UserManager.username
                        )
                    } else {
                        styled
                    }
                } finally {
                    if (layout != CardLayout.NONE) styled.recycle()
                }
                try {
                    ImageIo.compressToJpeg(finalBmp, maxEdge = ImageIo.POST_LONG_EDGE, quality = 95)
                } finally {
                    finalBmp.recycle()
                }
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
                val up = uploadOne(index, applyCard = (index == 0 && cardLayout != CardLayout.NONE)) ?: return null
                results += up
            }
            results
        } finally {
            uploading = false
            uploadNote = ""
        }
    }

    fun exportGalleryCard() {
        val cover = drafts.firstOrNull() ?: return
        if (cardLayout == CardLayout.NONE || exportingCard) return
        exportingCard = true
        scope.launch {
            try {
                val saved = withContext(Dispatchers.Default) {
                    val full = ImageIo.decodeForPost(ctx, cover.uri)
                    val styled = try {
                        if (styleIndex < 0) full else FilterProcessor.apply(full, PhotoStyle.fromIndex(styleIndex))
                    } finally {
                        if (styleIndex >= 0) full.recycle()
                    }
                    val composed = try {
                        PhotoCardComposer.compose(
                            source = styled,
                            layout = cardLayout,
                            caption = caption,
                            location = locationName,
                            exif = cover.exif,
                            author = UserManager.username
                        )
                    } finally {
                        styled.recycle()
                    }
                    try {
                        ImageIo.saveToMediaStore(ctx, composed)
                    } finally {
                        composed.recycle()
                    }
                }
                if (saved != null) {
                    AppHaptics.confirm(view)
                    Toast.makeText(ctx, "展签图文成片已保存到相册", Toast.LENGTH_SHORT).show()
                } else {
                    error = "展签导出失败，请重试"
                }
            } finally {
                exportingCard = false
            }
        }
    }

    fun requestCaption(regenerate: Boolean = false) {
        if (drafts.isEmpty() || captioning) return
        val nextSeed = if (regenerate) captionSeed + 1 else captionSeed
        captionSeed = nextSeed
        captioning = true
        scope.launch {
            try {
                uploading = true
                uploadNote = "上传中 1/${drafts.size}"
                val up = uploadOne(0, applyCard = false)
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
                        tone = captionTone,
                        seed = nextSeed,
                        count = 3
                    )
                )
                val list = resp.candidates.ifEmpty {
                    listOf(resp.caption).filter { it.isNotBlank() }
                }
                candidates = list
                if (list.isNotEmpty()) {
                    caption = list.first()
                    AppHaptics.confirm(view)
                }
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
                        latitude = latitude,
                        longitude = longitude,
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

    Box(Modifier.fillMaxSize()) {
        DynamicAmbientBackground(
            style = AmbientStyle.Page,
            modifier = Modifier.fillMaxSize()
        )
        Column(Modifier.fillMaxSize()) {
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
                .verticalScroll(postScroll)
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
                    .clickable {
                        clearEditDisplay()
                        clearEditPulse()
                        picker.launch(PhotoPickerActivity.intent(ctx))
                    },
                contentAlignment = Alignment.Center
            ) {
                val p = preview
                when {
                    decoding -> LoadingState(label = "正在读取图片")
                    p != null -> {
                        val receipt = verifiedEditPreview?.takeIf { it.bitmap === p && it.display === editDisplay }
                        key(p, receipt) {
                            DisposableEffect(receipt) {
                                onDispose {
                                    if (receipt != null && editMount?.preview === receipt) editMount = null
                                }
                            }
                            Image(
                                bitmap = p.asImageBitmap(),
                                contentDescription = "待发布的作品",
                                contentScale = if (cardLayout != CardLayout.NONE && currentIndex == 0) {
                                    ContentScale.Fit
                                } else {
                                    ContentScale.Crop
                                },
                                modifier = Modifier.fillMaxSize().onGloballyPositioned { coordinates ->
                                    if (receipt != null && verifiedEditPreview === receipt &&
                                        editDisplay === receipt.display && preview === p) {
                                        if (!coordinates.isAttached) {
                                            if (editMount?.preview === receipt) editMount = null
                                        } else if (editMount?.let { it.preview === receipt && it.coordinates === coordinates } != true) {
                                            editMount = PostEditMount(receipt, coordinates)
                                        }
                                    }
                                }
                            )
                        }
                    }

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
                            tint = Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(Space.xs))
                        Text("重选", color = Color.White, fontSize = FontSize.caption)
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
                                .clickable {
                                    if (currentIndex != index) {
                                        clearEditDisplay()
                                        clearEditPulse()
                                        currentIndex = index
                                    }
                                }
                        ) {
                            MosaicImage(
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
                                    clearEditDisplay()
                                    clearEditPulse()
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
                        StyleChip("原图", styleIndex == -1) {
                            if (styleIndex != -1) { clearEditDisplay(); clearEditPulse(); styleIndex = -1 }
                        }
                        PhotoStyle.ALL.forEachIndexed { index, style ->
                            StyleChip(style.label, styleIndex == index) {
                                if (styleIndex != index) { clearEditDisplay(); clearEditPulse(); styleIndex = index }
                            }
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
                    // 调色盘与智能构图 + 专业精修直达
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(Space.s),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CompactButton(
                            text = "调色盘 · 构图",
                            onClick = {
                                AppHaptics.tap(view)
                                launchLocalEdit(PostEditRoute.STUDIO) { studioLauncher.launch(it) }
                            },
                            enabled = !decoding && !uploading && !publishing && pendingEdit == null,
                            icon = Icons.Rounded.Tune
                        )
                        CompactButton(
                            text = "专业精修",
                            onClick = {
                                AppHaptics.tap(view)
                                launchLocalEdit(PostEditRoute.EDITOR) { editorLauncher.launch(it) }
                            },
                            enabled = !decoding && !uploading && !publishing && pendingEdit == null,
                            icon = Icons.Rounded.Edit
                        )
                    }

                    // ============ 图文展签排版 ============
                    Spacer(Modifier.height(Space.l))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "图文展签排版",
                            color = AppColor.textSecondary,
                            fontSize = FontSize.body,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(Modifier.weight(1f))
                        if (cardLayout != CardLayout.NONE) {
                            CompactButton(
                                text = if (exportingCard) "导出中" else "保存展签图",
                                onClick = {
                                    AppHaptics.tap(view)
                                    exportGalleryCard()
                                },
                                enabled = !exportingCard && !decoding && !uploading,
                                icon = Icons.Rounded.Download
                            )
                        }
                    }
                    Spacer(Modifier.height(Space.s))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(Space.s)
                    ) {
                        CardLayout.entries.forEach { layout ->
                            StyleChip(layout.label, cardLayout == layout) {
                                AppHaptics.detent(view)
                                if (cardLayout != layout || currentIndex != 0) {
                                    clearEditDisplay()
                                    clearEditPulse()
                                }
                                cardLayout = layout
                                currentIndex = 0
                            }
                        }
                    }
                    Spacer(Modifier.height(Space.xs))
                    Text(
                        text = cardLayout.desc,
                        color = AppColor.textMuted,
                        fontSize = FontSize.caption
                    )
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
                        if (candidates.isNotEmpty() && !captioning) {
                            CompactButton(
                                text = "换一批",
                                onClick = {
                                    AppHaptics.tap(view)
                                    requestCaption(regenerate = true)
                                },
                                enabled = !captioning && !uploading,
                                icon = Icons.Rounded.Refresh
                            )
                            Spacer(Modifier.width(Space.s))
                        }
                        CompactButton(
                            text = if (captioning) "生成中" else "AI 帮我写",
                            onClick = {
                                AppHaptics.tap(view)
                                requestCaption(regenerate = false)
                            },
                            enabled = !captioning && !uploading,
                            icon = Icons.Rounded.AutoAwesome
                        )
                    }
                    Spacer(Modifier.height(Space.s))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(Space.s)
                    ) {
                        CAPTION_TONES.forEach { (toneId, toneLabel) ->
                            StyleChip(toneLabel, captionTone == toneId) {
                                AppHaptics.detent(view)
                                if (captionTone != toneId) {
                                    captionTone = toneId
                                    captionSeed = 0
                                }
                            }
                        }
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
                                color = AppColor.activeHintText,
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
                            color = AppColor.activeHintText,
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
                                    when {
                                        locating -> "正在定位…"
                                        locationDenied -> "未授权定位，点右侧按钮开启"
                                        else -> "未标注地点，可手动填写"
                                    },
                                    color = AppColor.activeHintText,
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
                        // 右侧动作：没权限就申请，有权限就重新定位
                        Text(
                            text = if (locationDenied) "开启定位" else "重定位",
                            color = AppColor.accent,
                            fontSize = FontSize.caption,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable(enabled = !locating) {
                                    if (locationDenied) {
                                        locationPermissionLauncher.launch(LocationHelper.requiredPermissions())
                                    } else {
                                        resolveLocation()
                                    }
                                }
                                .padding(horizontal = Space.s, vertical = Space.xs)
                        )
                    }
                    // 坐标行：让用户知道「定位到底成没成」，而不是只看一个可能为空的地名
                    if (latitude != 0.0 || longitude != 0.0) {
                        Spacer(Modifier.height(Space.xs))
                        Text(
                            text = buildString {
                                append("纬度 %.5f".format(latitude))
                                append("   ")
                                append("经度 %.5f".format(longitude))
                                if (accuracyM in 0.1f..99_999f) {
                                    append("   ±")
                                    append(if (accuracyM >= 1000) "%.1fkm".format(accuracyM / 1000) else "%.0fm".format(accuracyM))
                                }
                            },
                            color = AppColor.textMuted,
                            fontSize = FontSize.caption,
                            modifier = Modifier.padding(start = 26.dp)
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
                    exif["ev"]?.let { ExifChip("曝光补偿", it) }
                }
                Spacer(Modifier.height(Space.s))
                Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                    exif["focal35"]?.let { ExifChip("等效焦距", it) }
                        ?: exif["focal"]?.let { ExifChip("焦距", it) }
                    exif["lens"]?.let { ExifChip("镜头", it.take(14)) }
                        ?: exif["model"]?.let { ExifChip("机身", it.take(14)) }
                }
                // 图片自带出处（从本 App 下载/导出时写入的溯源信息）
                exif["source"]?.let { source ->
                    Spacer(Modifier.height(Space.s))
                    Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                        ExifChip("来源", source.take(28))
                    }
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
                        if (canPublish) AppColor.accent
                        else AppColor.surface
                    )
                    .clickable(enabled = canPublish) {
                        AppHaptics.confirm(view)
                        publish()
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = when {
                        publishing -> "发布中…"
                        drafts.isEmpty() -> "请先选择照片"
                        else -> "发布作品"
                    },
                    color = if (canPublish) AppColor.accentOn else AppColor.textDisabled,
                    fontSize = FontSize.bodyLarge,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
        }
        SuccessCelebrationOverlay(
            pulse = editPulse.takeIf { editForeground && editPulseDisplay?.let(::displayCurrent) == true },
            reducedMotion = false, modifier = Modifier.matchParentSize()
        )
    }
}

@Composable
private fun StyleChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val view = androidx.compose.ui.platform.LocalView.current
    Box(
        Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(Radius.pill))
            .background(if (selected) AppColor.accent else AppColor.surface)
            .border(
                0.8.dp,
                if (selected) Color.Transparent else AppColor.stroke,
                RoundedCornerShape(Radius.pill)
            )
            .clickable {
                AppHaptics.microTick(view, intensity = 0.28f)
                onClick()
            }
            .padding(horizontal = Space.l),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) AppColor.accentOn else AppColor.textSecondary,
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
        Text(text = label, color = AppColor.activeHintText, fontSize = FontSize.caption)
        Spacer(Modifier.width(Space.xxs + 2.dp))
        Text(text = value, color = AppColor.textPrimary, fontSize = FontSize.caption)
    }
}

/** 读取 EXIF 里的拍摄参数；读不到就返回空 Map，页面自动隐藏这一块 */
/** EXIF 的度分秒字符串（"32/1,3/1,1234/100" + "N"/"E"）→ 十进制度数 */
private fun dmsToDecimal(dms: String?, ref: String?): Double? {
    if (dms.isNullOrBlank()) return null
    val parts = dms.split(",").mapNotNull { seg ->
        val p = seg.trim().split("/")
        if (p.size == 2) {
            p[0].toDoubleOrNull()?.div(p[1].toDoubleOrNull() ?: 1.0)
        } else {
            seg.trim().toDoubleOrNull()
        }
    }
    if (parts.isEmpty()) return null
    val deg = parts.getOrElse(0) { 0.0 }
    val min = parts.getOrElse(1) { 0.0 }
    val sec = parts.getOrElse(2) { 0.0 }
    val value = deg + min / 60.0 + sec / 3600.0
    return if (ref.equals("S", true) || ref.equals("W", true)) -value else value
}
private fun readExif(ctx: android.content.Context, uri: Uri): Map<String, String> {
    return try {
        ctx.contentResolver.openInputStream(uri)?.use { stream ->
            val exif = ExifInterface(stream)
            val result = mutableMapOf<String, String>()

            // 光圈
            exif.getAttribute(ExifInterface.TAG_F_NUMBER)?.let { result["aperture"] = "f/$it" }

            // 快门：框架给的是秒数（0.008），转成摄影师习惯的 1/125
            exif.getAttribute(ExifInterface.TAG_EXPOSURE_TIME)?.let { raw ->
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

            // ISO：新机型写 PhotographicSensitivity，老机型写 ISOSpeedRatings，两个都试
            val iso = exif.getAttribute("PhotographicSensitivity")
                ?: exif.getAttribute("ISOSpeed")
                ?: run {
                    @Suppress("DEPRECATION")
                    exif.getAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS)
                }
            iso?.takeIf { it.isNotBlank() }?.let { result["iso"] = it }

            // 焦距：优先真实焦距，另外记一份 35mm 等效
            exif.getAttribute(ExifInterface.TAG_FOCAL_LENGTH)?.let { raw ->
                val mm = raw.split("/").let { parts ->
                    if (parts.size == 2) {
                        parts[0].toDoubleOrNull()?.div(parts[1].toDoubleOrNull() ?: 1.0)
                    } else {
                        raw.toDoubleOrNull()
                    }
                }
                if (mm != null) result["focal"] = "${mm.toInt()}mm"
            }
            exif.getAttribute("FocalLengthIn35mmFilm")
                ?.takeIf { it.isNotBlank() && it != "0" }
                ?.let { result["focal35"] = "${it}mm" }

            // 机身与镜头
            exif.getAttribute(ExifInterface.TAG_MAKE)?.takeIf { it.isNotBlank() }?.let {
                result["make"] = it
            }
            exif.getAttribute(ExifInterface.TAG_MODEL)?.takeIf { it.isNotBlank() }?.let {
                result["model"] = it
            }
            exif.getAttribute("LensModel")?.takeIf { it.isNotBlank() }?.let {
                result["lens"] = it
            }

            // 曝光补偿
            exif.getAttribute(ExifInterface.TAG_EXPOSURE_BIAS_VALUE)?.let { raw ->
                val v = raw.toDoubleOrNull() ?: raw.split("/").let { p ->
                    p.getOrNull(0)?.toDoubleOrNull()?.div(p.getOrNull(1)?.toDoubleOrNull() ?: 1.0)
                }
                v?.let { result["ev"] = if (it > 0) "+%.1f".format(it) else "%.1f".format(it) }
            }

            // 拍摄时间
            exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)?.takeIf { it.isNotBlank() }?.let {
                result["taken_at"] = it
            }

            // 图中自带的 GPS：手机定位不可用时的兜底。
            // 平台 ExifInterface 只给 DMS 字符串（"32/1,3/1,1234/100"），要自己换算。
            val lat = dmsToDecimal(
                exif.getAttribute(ExifInterface.TAG_GPS_LATITUDE),
                exif.getAttribute(ExifInterface.TAG_GPS_LATITUDE_REF)
            )
            val lon = dmsToDecimal(
                exif.getAttribute(ExifInterface.TAG_GPS_LONGITUDE),
                exif.getAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF)
            )
            if (lat != null && lon != null && (lat != 0.0 || lon != 0.0)) {
                result["gps_lat"] = lat.toString()
                result["gps_lon"] = lon.toString()
            }

            // 这张图如果是本 App 导出的（EXIF UserComment 里有溯源 JSON），把出处带出来。
            // 用户从相册把别人作品下载的图再选回来时，就能看到它是哪条作品、什么风格。
            runCatching {
                com.example.mpfor200.tools.PhotoProvenanceStore.readFrom(ctx, uri)?.let { prov ->
                    val summary = prov.summary()
                    if (summary.isNotBlank()) result["source"] = summary
                }
            }

            android.util.Log.i("PostExif", "readExif $uri -> ${result.keys}")
            result
        } ?: emptyMap()
    } catch (e: Exception) {
        emptyMap()
    }
}
