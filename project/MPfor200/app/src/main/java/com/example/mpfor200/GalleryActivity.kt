package com.example.mpfor200

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mpfor200.ui.effects.MosaicImage
import com.example.mpfor200.ui.effects.EditorSuccessCelebrations
import com.example.mpfor200.ui.effects.LocalAlbumSaveAttempt
import com.example.mpfor200.ui.effects.LocalAlbumSaveCelebrationGate
import com.example.mpfor200.ui.effects.LocalAlbumSaveOrigin
import com.example.mpfor200.ui.effects.SuccessCelebrationOverlay
import com.example.mpfor200.ui.effects.SuccessCelebrationPulse
import com.example.mpfor200.agent.consent.ConsentAuthUiNotice
import com.example.mpfor200.imaging.AlbumReturnedSourceKind
import com.example.mpfor200.imaging.AlbumSaveOutcome
import com.example.mpfor200.imaging.LocalAlbumSaveVerification
import com.example.mpfor200.screens.gallery.PhotoPickerActivity
import com.example.mpfor200.tools.UserManager
import com.example.mpfor200.screens.FeedAiActivity
import com.example.mpfor200.screens.StudioActivity
import com.example.mpfor200.screens.editor.PhotoEditorActivity
import com.example.mpfor200.screens.gallery.PhotoViewerScreen
import com.example.mpfor200.tools.GalleryPhoto
import com.example.mpfor200.tools.PhotoLibrary
import com.example.mpfor200.ui.haptics.AppHaptics
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.NegativeSpaceTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 相册页。
 *
 * 查看态直接复用 [PhotoViewerScreen] —— 也就是「发布作品 → 长按照片」看到的那套
 * 大图浏览界面，而不是另做一套。两者的底部动作（编辑 / 调色盘 / AI 一键美化）
 * 原本在 picker 里是三个空实现，这里一并接上真实功能。
 *
 * 相册网格从 [PhotoLibrary] 读取照片，
 * 这样能拿到 [GalleryPhoto]（含宽高、尺寸等），喂给同一个大图浏览页。
 */
class GalleryActivity : com.example.mpfor200.ui.transition.TransitionActivity() {
    internal var albumSurfaceDeparting by mutableStateOf(false)
        private set

    override fun finish() {
        // TransitionActivity defers actual super.finish until a capture callback.
        // Revoke the decoration when Back/exit commits, not only at ON_PAUSE.
        albumSurfaceDeparting = true
        super.finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            NegativeSpaceTheme { GalleryContent(this@GalleryActivity,onBack = { finish() }) }
        }
    }
}

@Composable
private fun GalleryContent(owner: GalleryActivity,onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var loaded by remember { mutableStateOf(false) }
    var photos by remember { mutableStateOf(listOf<GalleryPhoto>()) }
    var viewerIndex by remember { mutableStateOf(-1) }
    val albumCelebration = remember(owner) { LocalAlbumSaveCelebrationGate() }
    val rootView = LocalView.current
    var rootMounted by remember(owner) { mutableStateOf(false) }
    var rootResumed by remember(owner) {
        mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    var readyAttempt by remember(owner) { mutableStateOf<LocalAlbumSaveAttempt?>(null) }
    var pulse by remember(owner) { mutableStateOf<SuccessCelebrationPulse?>(null) }
    var pulseNotice by remember(owner) { mutableStateOf<ConsentAuthUiNotice?>(null) }
    val noticeSignal by UserManager.consentAuthNotices.collectAsState()
    fun actualNotice() = runCatching { UserManager.consentAuthNoticeNow() }.getOrNull()
    fun currentSurface() = !owner.albumSurfaceDeparting && !owner.isFinishing && !owner.isDestroyed
    fun foregroundNow() = currentSurface() &&
        owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
    fun mountedNow() = rootMounted && rootView.isAttachedToWindow && rootView.isShown &&
        rootView.windowVisibility == android.view.View.VISIBLE
    fun clearDecoration() {
        albumCelebration.clear()
        readyAttempt = null
        pulse = null
        pulseNotice = null
    }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            rootResumed = foregroundNow()
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                albumCelebration.onPause()
                readyAttempt = null
                pulse = null
                pulseNotice = null
            }
            if (event == Lifecycle.Event.ON_DESTROY) clearDecoration()
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            clearDecoration()
        }
    }
    LaunchedEffect(noticeSignal,owner.albumSurfaceDeparting) {
        val notice = actualNotice()
        albumCelebration.retainCurrent(notice,currentSurface())
        if (readyAttempt?.notice !== notice) readyAttempt = null
        if (!currentSurface() || pulseNotice !== notice) { pulse = null; pulseNotice = null }
    }
    LaunchedEffect(readyAttempt,rootResumed,rootMounted,viewerIndex,noticeSignal) {
        val ready = readyAttempt ?: return@LaunchedEffect
        if (viewerIndex >= 0 || !foregroundNow() || !mountedNow()) return@LaunchedEffect
        val notice = actualNotice()
        val claimed = albumCelebration.claimMounted(ready,notice,currentSurface(),foregroundNow(),mountedNow())
        readyAttempt = null
        if (claimed != null && actualNotice() === notice && foregroundNow() && mountedNow()) {
            pulseNotice = notice
            pulse = claimed
        }
    }
    LaunchedEffect(pulse) {
        if (pulse != null) {
            delay(900)
            pulse = null
            pulseNotice = null
        }
    }

    fun decorateLaunch(intent: Intent,origin: LocalAlbumSaveOrigin): Intent {
        clearDecoration()
        val attempt = runCatching {
            albumCelebration.beginGallery(origin,actualNotice(),currentSurface(),foregroundNow(),mountedNow())
        }.getOrNull() ?: return intent
        return intent.putExtra(PhotoPickerActivity.EXTRA_CONSENT_SELECTION_REQUEST,attempt.selectionNonce)
            .putExtra(EditorSuccessCelebrations.EXTRA_NONCE,attempt.exportNonce)
    }

    fun reload() {
        scope.launch {
            // 保持原相册的范围：只读 App 自己拍的 Pictures/BlackWhite，
            // 不要退化成整个系统相册（那会把截图、下载图全混进来）
            photos = PhotoLibrary.load(ctx, onlyAppFolder = true)
            loaded = true
        }
    }

    LaunchedEffect(Unit) {
        delay(120)
        reload()
    }

    /** Existing confirmed edit/grade result -> actual local album write, then reload. */
    fun saveResultAndReload(path: String,kind: AlbumReturnedSourceKind,attempt: LocalAlbumSaveAttempt?) {
        if (path.isBlank()) { albumCelebration.cancel(attempt); return }
        scope.launch {
            val job = currentCoroutineContext()[Job]
            val outcome = withContext(Dispatchers.IO) {
                LocalAlbumSaveVerification.saveReturnedJpeg(ctx,path,kind) { job?.isActive == true }
            }
            when (outcome) {
                is AlbumSaveOutcome.Verified, AlbumSaveOutcome.LegacyWritten -> {
                    viewerIndex = -1
                    Toast.makeText(ctx, "已保存到相册", Toast.LENGTH_SHORT).show()
                    if (attempt != null) {
                        val proof = (outcome as? AlbumSaveOutcome.Verified)?.proof
                        if (albumCelebration.recordVerified(attempt,proof,actualNotice(),currentSurface()))
                            readyAttempt = attempt
                    }
                    delay(250)
                    reload()
                }
                AlbumSaveOutcome.Unknown -> {
                    albumCelebration.cancel(attempt)
                    Toast.makeText(ctx,"保存结果未能核验，请在相册确认",Toast.LENGTH_SHORT).show()
                    reload()
                }
                AlbumSaveOutcome.NotSaved -> {
                    albumCelebration.cancel(attempt)
                    Toast.makeText(ctx, "保存失败", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun acceptReturn(result: androidx.activity.result.ActivityResult,origin: LocalAlbumSaveOrigin,
                     returnedUri: String?): LocalAlbumSaveAttempt? =
        albumCelebration.acceptGalleryReturn(origin,
            result.data?.getStringExtra(PhotoPickerActivity.EXTRA_CONSENT_SELECTION_REQUEST),
            result.data?.getStringExtra(EditorSuccessCelebrations.EXTRA_NONCE),
            result.resultCode == android.app.Activity.RESULT_OK,returnedUri,actualNotice(),currentSurface())

    val editorLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val path = result.data?.getStringExtra(PhotoEditorActivity.EXTRA_RESULT_URI).orEmpty()
        val attempt = acceptReturn(result,LocalAlbumSaveOrigin.GALLERY_EDITOR,path)
        if (result.resultCode != android.app.Activity.RESULT_OK) return@rememberLauncherForActivityResult
        saveResultAndReload(path,AlbumReturnedSourceKind.EDITOR,attempt)
    }

    val studioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val path = result.data?.getStringExtra(StudioActivity.EXTRA_RESULT_PATH).orEmpty()
        // Studio retains its existing absolute cache path result ABI. Its verified
        // export proof hashes the corresponding file URI, not an arbitrary alias.
        val returnedUri = path.takeIf { it.startsWith("/") }?.let { Uri.fromFile(File(it)).toString() }
        val attempt = acceptReturn(result,LocalAlbumSaveOrigin.GALLERY_STUDIO,returnedUri)
        if (result.resultCode != android.app.Activity.RESULT_OK) return@rememberLauncherForActivityResult
        saveResultAndReload(path,AlbumReturnedSourceKind.STUDIO,attempt)
    }

    val aiLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { /* AI 页自己处理保存，回来只需刷新 */ reload() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColor.background)
            .onGloballyPositioned { rootMounted = it.isAttached && it.size.width > 0 && it.size.height > 0 }
    ) {
        AnimatedVisibility(visible = loaded, enter = fadeIn(), exit = fadeOut()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
            ) {
                // 顶部栏（保持原样式）
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val galleryView = androidx.compose.ui.platform.LocalView.current
                    Icon(
                        imageVector = Icons.Default.ArrowBack,
                        contentDescription = "返回",
                        tint = AppColor.textPrimary,
                        modifier = Modifier
                            .size(24.dp)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                AppHaptics.lightTap(galleryView)
                                clearDecoration()
                                onBack()
                            }
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    Text(
                        text = "相册",
                        color = AppColor.textPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = 2.sp
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = "${photos.size} 张",
                        color = AppColor.textMuted,
                        fontSize = 13.sp
                    )
                }

                if (photos.isEmpty()) {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.PhotoLibrary,
                            contentDescription = null,
                            tint = AppColor.accent,
                            modifier = Modifier.size(64.dp)
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = "还没有照片",
                            color = AppColor.textSecondary,
                            fontSize = 15.sp
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "用相机拍摄后，照片会出现在这里",
                            color = AppColor.textMuted,
                            fontSize = 12.sp
                        )
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(photos) { photo ->
                            val index = photos.indexOf(photo)
                            val cellView = androidx.compose.ui.platform.LocalView.current
                            Box(
                                modifier = Modifier
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(AppColor.placeholder)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) {
                                        AppHaptics.lightTap(cellView)
                                        viewerIndex = index
                                    }
                            ) {
                                MosaicImage(
                                    model = photo.uri,
                                    contentDescription = photo.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    }
                }
            }
        }

        // 大图浏览：与「发布作品 → 长按照片」完全同一套界面
        AnimatedVisibility(
            visible = viewerIndex >= 0 && photos.isNotEmpty(),
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            PhotoViewerScreen(
                photos = photos,
                initialIndex = viewerIndex.coerceAtLeast(0),
                onClose = { viewerIndex = -1 },
                onEdit = { photo ->
                    editorLauncher.launch(
                        decorateLaunch(Intent(ctx, PhotoEditorActivity::class.java)
                            .putExtra(PhotoEditorActivity.EXTRA_IMAGE_URI, photo.uri.toString()),
                            LocalAlbumSaveOrigin.GALLERY_EDITOR)
                    )
                },
                onGrade = { photo ->
                    studioLauncher.launch(decorateLaunch(StudioActivity.intent(ctx,photo.uri),LocalAlbumSaveOrigin.GALLERY_STUDIO))
                },
                onAiEnhance = { photo ->
                    clearDecoration()
                    aiLauncher.launch(
                        Intent(ctx, FeedAiActivity::class.java)
                            .putExtra(FeedAiActivity.EXTRA_IMAGE_URI, photo.uri.toString())
                    )
                }
            )
        }
        SuccessCelebrationOverlay(
            pulse = pulse.takeIf { viewerIndex < 0 && foregroundNow() && mountedNow() &&
                pulseNotice === actualNotice() },
            reducedMotion = false,
            modifier = Modifier.matchParentSize()
        )
    }
}
