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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.example.mpfor200.tools.GalleryPhoto
import com.example.mpfor200.tools.PhotoDayGroup
import com.example.mpfor200.tools.PhotoLibrary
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
class PhotoPickerActivity : ComponentActivity() {

    companion object {
        const val EXTRA_SELECTED_URI = "extra_selected_uri"

        /** 启动选图页；结果通过 [EXTRA_SELECTED_URI] 返回 */
        fun intent(context: android.content.Context): Intent =
            Intent(context, PhotoPickerActivity::class.java)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val activity = this
        setContent {
            NegativeSpaceTheme {
                PhotoPickerScreen(
                    onCancel = { finish() },
                    onConfirm = { uri ->
                        setResult(
                            RESULT_OK,
                            Intent().putExtra(EXTRA_SELECTED_URI, uri.toString())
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
    onCancel: () -> Unit,
    onConfirm: (Uri) -> Unit
) {
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf(hasMediaPermission(ctx)) }
    var loading by remember { mutableStateOf(true) }
    var groups by remember { mutableStateOf(listOf<PhotoDayGroup>()) }
    var flat by remember { mutableStateOf(listOf<GalleryPhoto>()) }
    var selectedIndex by remember { mutableIntStateOf(-1) }
    var viewing by remember { mutableStateOf(false) }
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

    val selected = flat.getOrNull(selectedIndex)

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
                Text(
                    text = "选择照片发布",
                    color = AppColor.textPrimary,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                val enabled = selected != null
                val btnAlpha by animateFloatAsState(if (enabled) 1f else 0.35f, label = "confirm_alpha")
                Box(
                    Modifier
                        .clip(RoundedCornerShape(percent = 50))
                        .background(AppColor.accent.copy(alpha = btnAlpha))
                        .clickable(enabled = enabled) {
                            selected?.let { onConfirm(it.uri) }
                        }
                        .padding(horizontal = Space.l, vertical = 9.dp)
                ) {
                    Text(
                        text = if (selected == null) "发布" else "发布",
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
                    flat = flat,
                    selected = selected,
                    // 点一下就进大图浏览（同时记为选中）：
                    // 用户的心智是「点开看看这张行不行」，看完返回时选中态自然保留
                    onOpenViewer = { photo ->
                        val idx = flat.indexOfFirst { it.uri == photo.uri }
                        if (idx >= 0) {
                            selectedIndex = idx
                            viewing = true
                        }
                    }
                )
            }
        }

        // 已选提示条
        AnimatedVisibility(
            visible = selected != null && !viewing,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(AppColor.backgroundElevated)
                    .navigationBarsPadding()
                    .padding(horizontal = Space.l, vertical = Space.m),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AsyncImage(
                    model = selected?.uri,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(Radius.s))
                )
                Spacer(Modifier.width(Space.m))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = selected?.takenAtText().orEmpty(),
                        color = AppColor.textPrimary,
                        fontSize = 13.sp
                    )
                    val res = if (selected?.hasSize == true) {
                        "${selected?.width} × ${selected?.height}"
                    } else ""
                    Text(
                        text = res.ifBlank { "已选择 1 张" },
                        color = AppColor.textMuted,
                        fontSize = 11.sp
                    )
                }
                Text(
                    text = "查看大图",
                    color = AppColor.accent,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(percent = 50))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { viewing = true }
                        .padding(horizontal = Space.m, vertical = 6.dp)
                )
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
                initialIndex = selectedIndex.coerceAtLeast(0),
                onClose = { viewing = false },
                // 三个动作本轮只做 UI：先给出明确反馈，功能后续接
                onEdit = { },
                onGrade = { },
                onAiEnhance = { }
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
    flat: List<GalleryPhoto>,
    selected: GalleryPhoto?,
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
                val isSel = selected?.uri == photo.uri
                PhotoCell(
                    photo = photo,
                    selected = isSel,
                    onClick = { onOpenViewer(photo) }
                )
            }
        }
    }
}

@Composable
private fun PhotoCell(
    photo: GalleryPhoto,
    selected: Boolean,
    onClick: () -> Unit
) {
    Box(
        Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(4.dp))
            .background(AppColor.placeholder)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
    ) {
        AsyncImage(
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
        }
        // 选中角标
        if (selected) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(5.dp)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(AppColor.accent),
                contentAlignment = Alignment.Center
            ) {
                Text("✓", color = AppColor.accentOn, fontSize = 12.sp, fontWeight = FontWeight.Bold)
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