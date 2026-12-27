package com.example.mpfor200.screens.gallery

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.mpfor200.ui.effects.MosaicImage
import com.example.mpfor200.tools.GalleryPhoto
import com.example.mpfor200.tools.PhotoDayGroup
import com.example.mpfor200.tools.PhotoLibrary
import com.example.mpfor200.ui.haptics.AppHaptics
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.NegativeSpaceTheme
import com.example.mpfor200.ui.theme.Radius
import com.example.mpfor200.ui.theme.Space

/**
 * 选图页（参考系统相册）：顶部「返回 · 选择照片发布 · 发布」，下方按天分组的照片网格。
 *
 * 点一张照片 → 进大图浏览（[PhotoViewerScreen]），可以左右翻、双指缩放、
 * 上滑看信息、下滑退出。浏览页底部有「用这张」的语义由返回键承担：
 * 退出浏览页后回到网格，再点右上「发布」带着选中项返回调用方。
 *
 * 为什么要自带一个相册页而不是用系统选择器：
 * 系统 Photo Picker 出图后拿不到拍摄时间/分辨率等元数据（只能再查一次 MediaStore），
 * 而且各家 ROM 的选择器长相差异极大（MIUI 会跳到相册 App）。
 * 自建页能保证「选图 → 看大图 → 确认」是一条连贯的链路。
 */
class PhotoPickerActivity : com.example.mpfor200.ui.transition.TransitionActivity() {

    companion object {
        /** 最多可选 9 张 —— 和后端发布校验用的是同一个上限 */
        const val MAX_SELECTION = 9

        const val EXTRA_SELECTED_URIS = "extra_selected_uris"
        /** Optional current in-app AI picker request; other callers do not use this extra. */
        const val EXTRA_CONSENT_SELECTION_REQUEST = "consent_selection_request"
        private const val EXTRA_MAX_COUNT = "extra_max_count"

        /** 启动选图页；结果通过 [EXTRA_SELECTED_URIS] 返回（按选择顺序） */
        fun intent(context: android.content.Context, maxCount: Int = MAX_SELECTION): Intent =
            Intent(context, PhotoPickerActivity::class.java)
                .putExtra(EXTRA_MAX_COUNT, maxCount.coerceIn(1, MAX_SELECTION))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val maxCount = intent.getIntExtra(EXTRA_MAX_COUNT, MAX_SELECTION)
            .coerceIn(1, MAX_SELECTION)
        val consentRequest = intent.getStringExtra(EXTRA_CONSENT_SELECTION_REQUEST)?.takeIf { nonce ->
            maxCount == 1 && runCatching { java.util.UUID.fromString(nonce).toString() == nonce }.getOrDefault(false)
        }
        // A canceled result can identify only this exact launch too, without changing old callers.
        if (consentRequest != null) setResult(RESULT_CANCELED,
            Intent().putExtra(EXTRA_CONSENT_SELECTION_REQUEST,consentRequest))
        setContent {
            NegativeSpaceTheme {
                PhotoPickerScreen(
                    maxCount = maxCount,
                    onCancel = { finish() },
                    onConfirm = { uris ->
                        setResult(
                            RESULT_OK,
                            Intent().putStringArrayListExtra(
                                EXTRA_SELECTED_URIS,
                                ArrayList(uris.map { it.toString() })
                            ).apply {
                                if (consentRequest != null) putExtra(EXTRA_CONSENT_SELECTION_REQUEST,consentRequest)
                            }
                        )
                        finish()
                    }
                )
            }
        }
    }
}

@Composable
private fun PhotoPickerScreen(
    maxCount: Int = PhotoPickerActivity.MAX_SELECTION,
    onCancel: () -> Unit,
    onConfirm: (List<Uri>) -> Unit
) {
    val ctx = LocalContext.current
    val pickerView = androidx.compose.ui.platform.LocalView.current
    var granted by remember { mutableStateOf(hasMediaPermission(ctx)) }
    var loading by remember { mutableStateOf(true) }
    var groups by remember { mutableStateOf(listOf<PhotoDayGroup>()) }
    var flat by remember { mutableStateOf(listOf<GalleryPhoto>()) }
    // 选中顺序就是发布顺序：用户先点的那张排在前面
    val selectedUris = remember { mutableStateListOf<String>() }
    var viewing by remember { mutableStateOf(false) }
    var viewIndex by remember { mutableIntStateOf(0) }
    var reloadKey by remember { mutableIntStateOf(0) }

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { ok ->
        granted = ok
        if (ok) reloadKey += 1
    }

    LaunchedEffect(Unit) {
        if (!granted) permLauncher.launch(mediaPermission())
    }

    LaunchedEffect(reloadKey, granted) {
        if (!granted) {
            loading = false
            return@LaunchedEffect
        }
        loading = true
        val photos = PhotoLibrary.load(ctx, onlyAppFolder = false)
        flat = photos
        groups = PhotoLibrary.groupByDay(photos)
        loading = false
    }

    fun toggle(photo: GalleryPhoto) {
        val key = photo.uri.toString()
        if (selectedUris.contains(key)) {
            selectedUris.remove(key)
        } else if (selectedUris.size >= maxCount) {
            android.widget.Toast.makeText(
                ctx,
                "最多选 $maxCount 张",
                android.widget.Toast.LENGTH_SHORT
            ).show()
        } else {
            selectedUris.add(key)
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(AppColor.background)
    ) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            // ---------- 顶栏 ----------
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Space.s, vertical = Space.s),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onCancel
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.ArrowBack,
                        contentDescription = "返回",
                        tint = AppColor.textPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(Modifier.width(Space.s))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "选择照片",
                        color = AppColor.textPrimary,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "点图选择 · 长按看大图 · 最多 $maxCount 张",
                        color = AppColor.textMuted,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                val enabled = selectedUris.isNotEmpty()
                val btnAlpha by animateFloatAsState(if (enabled) 1f else 0.35f, label = "confirm_alpha")
                Box(
                    Modifier
                        .clip(RoundedCornerShape(percent = 50))
                        .background(AppColor.accent.copy(alpha = btnAlpha))
                        .clickable(enabled = enabled) {
                            AppHaptics.confirm(pickerView)
                            val uris = selectedUris.map { Uri.parse(it) }
                            if (uris.isNotEmpty()) onConfirm(uris)
                        }
                        .padding(horizontal = Space.l, vertical = 9.dp)
                ) {
                    Text(
                        text = if (enabled) "完成 ${selectedUris.size}" else "完成",
                        color = AppColor.accentOn.copy(alpha = btnAlpha),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            // ---------- 内容 ----------
            when {
                !granted -> PermissionHint(
                    onRequest = { permLauncher.launch(mediaPermission()) }
                )

                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = AppColor.accent, strokeWidth = 2.dp)
                }

                groups.isEmpty() -> EmptyHint(onRetry = { reloadKey += 1 })

                else -> PhotoGrid(
                    groups = groups,
                    selectedUris = selectedUris,
                    onToggle = {
                        AppHaptics.tap(pickerView)
                        toggle(it)
                    },
                    onOpenViewer = { photo ->
                        AppHaptics.lightTap(pickerView)
                        val idx = flat.indexOfFirst { it.uri == photo.uri }
                        if (idx >= 0) {
                            viewIndex = idx
                            viewing = true
                        }
                    }
                )
            }
        }

        // 已选提示条：缩略图按选择顺序排开，点一下从选择里去掉
        AnimatedVisibility(
            visible = selectedUris.isNotEmpty() && !viewing,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(AppColor.backgroundElevated)
                    .navigationBarsPadding()
                    .padding(horizontal = Space.m, vertical = Space.m)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "已选 ${selectedUris.size} / $maxCount",
                        color = AppColor.textPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = "清空",
                        color = AppColor.textMuted,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(percent = 50))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { selectedUris.clear() }
                            .padding(horizontal = Space.s, vertical = 4.dp)
                    )
                }
                Spacer(Modifier.height(Space.s))
                androidx.compose.foundation.lazy.LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(Space.s)
                ) {
                    items(selectedUris.size) { i ->
                        Box(
                            Modifier
                                .size(52.dp)
                                .clip(RoundedCornerShape(Radius.s))
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) { selectedUris.removeAt(i) }
                        ) {
                            MosaicImage(
                                model = Uri.parse(selectedUris[i]),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            Box(
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(2.dp)
                                    .size(16.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.55f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "×",
                                    color = Color.White,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }

        // ---------- 大图浏览（覆盖全屏） ----------
        AnimatedVisibility(
            visible = viewing,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            PhotoViewerScreen(
                photos = flat,
                initialIndex = viewIndex.coerceAtLeast(0),
                onClose = { viewing = false },
                // 三个动作接真实页面：编辑 -> 专业编辑器，调色盘 -> Studio，AI -> AI 修图页
                onEdit = { photo ->
                    ctx.startActivity(
                        android.content.Intent(ctx, com.example.mpfor200.screens.editor.PhotoEditorActivity::class.java)
                            .putExtra(
                                com.example.mpfor200.screens.editor.PhotoEditorActivity.EXTRA_IMAGE_URI,
                                photo.uri.toString()
                            )
                    )
                },
                onGrade = { photo ->
                    ctx.startActivity(com.example.mpfor200.screens.StudioActivity.intent(ctx, photo.uri))
                },
                onAiEnhance = { photo ->
                    ctx.startActivity(
                        android.content.Intent(ctx, com.example.mpfor200.screens.FeedAiActivity::class.java)
                            .putExtra(
                                com.example.mpfor200.screens.FeedAiActivity.EXTRA_IMAGE_URI,
                                photo.uri.toString()
                            )
                    )
                }
            )
        }
    }
}

// ============================================================
// 网格
// ============================================================

@Composable
private fun PhotoGrid(
    groups: List<PhotoDayGroup>,
    selectedUris: List<String>,
    onToggle: (GalleryPhoto) -> Unit,
    onOpenViewer: (GalleryPhoto) -> Unit
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        contentPadding = PaddingValues(
            start = 3.dp, end = 3.dp, top = 4.dp, bottom = 120.dp
        ),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        groups.forEach { group ->
            item(key = "h_${group.title}", span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    text = group.title,
                    color = AppColor.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(
                        start = Space.m, top = Space.m, bottom = Space.s
                    )
                )
            }
            items(
                count = group.photos.size,
                key = { idx -> "p_${group.photos[idx].id}" }
            ) { idx ->
                val photo = group.photos[idx]
                // indexOf + 1 就是"第几张"，0 表示没选中
                val order = selectedUris.indexOf(photo.uri.toString()) + 1
                PhotoCell(
                    photo = photo,
                    order = order,
                    onClick = { onToggle(photo) },
                    onLongClick = { onOpenViewer(photo) }
                )
            }
        }
    }
}

@Composable
private fun PhotoCell(
    photo: GalleryPhoto,
    /** 选中顺序（1 起）；0 = 未选中 */
    order: Int,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val selected = order > 0
    Box(
        Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(4.dp))
            .background(AppColor.placeholder)
            .pointerInput(photo.uri) {
                detectTapGestures(
                    onTap = { onClick() },
                    onLongPress = { onLongClick() }
                )
            }
    ) {
        MosaicImage(
            model = photo.uri,
            contentDescription = photo.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        if (selected) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(AppColor.accent.copy(alpha = 0.22f))
            )
            // 选中角标：显示是第几张，保证发布顺序可见
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(5.dp)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(AppColor.accent),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = order.toString(),
                    color = AppColor.accentOn,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

// ============================================================
// 状态页
// ============================================================

@Composable
private fun PermissionHint(onRequest: () -> Unit) {
    Column(
        Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            Icons.Rounded.PhotoLibrary,
            contentDescription = null,
            tint = AppColor.textDisabled,
            modifier = Modifier.size(56.dp)
        )
        Spacer(Modifier.height(Space.m))
        Text("需要相册访问权限", color = AppColor.textSecondary, fontSize = 15.sp)
        Spacer(Modifier.height(Space.s))
        Text(
            "授权后才能浏览手机里的照片",
            color = AppColor.textMuted,
            fontSize = 12.sp
        )
        Spacer(Modifier.height(Space.l))
        Box(
            Modifier
                .clip(RoundedCornerShape(percent = 50))
                .background(AppColor.accent)
                .clickable(onClick = onRequest)
                .padding(horizontal = Space.xl, vertical = 10.dp)
        ) {
            Text("去授权", color = AppColor.accentOn, fontSize = 14.sp)
        }
    }
}

@Composable
private fun EmptyHint(onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            Icons.Rounded.PhotoLibrary,
            contentDescription = null,
            tint = AppColor.textDisabled,
            modifier = Modifier.size(56.dp)
        )
        Spacer(Modifier.height(Space.m))
        Text("相册里还没有照片", color = AppColor.textSecondary, fontSize = 15.sp)
        Spacer(Modifier.height(Space.s))
        Text("先去拍一张，或者换台有照片的设备", color = AppColor.textMuted, fontSize = 12.sp)
        Spacer(Modifier.height(Space.l))
        Row(
            Modifier
                .clip(RoundedCornerShape(percent = 50))
                .background(AppColor.surfaceRaised)
                .clickable(onClick = onRetry)
                .padding(horizontal = Space.xl, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Rounded.Refresh,
                contentDescription = null,
                tint = AppColor.textPrimary,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text("重新扫描", color = AppColor.textPrimary, fontSize = 14.sp)
        }
    }
}

// ============================================================
// 工具
// ============================================================

private fun mediaPermission(): String =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_IMAGES
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

private fun hasMediaPermission(ctx: android.content.Context): Boolean =
    ContextCompat.checkSelfPermission(ctx, mediaPermission()) == PackageManager.PERMISSION_GRANTED
