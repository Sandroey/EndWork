package com.example.mpfor200

import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mpfor200.ui.effects.MosaicImage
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
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            NegativeSpaceTheme { GalleryContent(onBack = { finish() }) }
        }
    }
}

@Composable
private fun GalleryContent(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var loaded by remember { mutableStateOf(false) }
    var photos by remember { mutableStateOf(listOf<GalleryPhoto>()) }
    var viewerIndex by remember { mutableStateOf(-1) }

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

    /** 编辑/调色盘产出的临时文件 -> 写回系统相册，然后刷新网格。 */
    fun saveResultAndReload(path: String) {
        if (path.isBlank()) return
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val file = File(Uri.parse(path).path!!)
                    if (!file.exists()) return@runCatching false
                    saveJpegToGallery(ctx, file.readBytes())
                }.getOrDefault(false)
            }
            if (ok) {
                viewerIndex = -1
                Toast.makeText(ctx, "已保存到相册", Toast.LENGTH_SHORT).show()
                delay(250)
                reload()
            } else {
                Toast.makeText(ctx, "保存失败", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val editorLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode != android.app.Activity.RESULT_OK) return@rememberLauncherForActivityResult
        saveResultAndReload(
            result.data?.getStringExtra(PhotoEditorActivity.EXTRA_RESULT_URI).orEmpty()
        )
    }

    val studioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode != android.app.Activity.RESULT_OK) return@rememberLauncherForActivityResult
        saveResultAndReload(
            result.data?.getStringExtra(StudioActivity.EXTRA_RESULT_PATH).orEmpty()
        )
    }

    val aiLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { /* AI 页自己处理保存，回来只需刷新 */ reload() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColor.background)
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
                        Intent(ctx, PhotoEditorActivity::class.java)
                            .putExtra(PhotoEditorActivity.EXTRA_IMAGE_URI, photo.uri.toString())
                    )
                },
                onGrade = { photo ->
                    studioLauncher.launch(StudioActivity.intent(ctx, photo.uri))
                },
                onAiEnhance = { photo ->
                    aiLauncher.launch(
                        Intent(ctx, FeedAiActivity::class.java)
                            .putExtra(FeedAiActivity.EXTRA_IMAGE_URI, photo.uri.toString())
                    )
                }
            )
        }
    }
}

/** 把 JPEG 字节写进系统相册（不解码位图，避免大图 OOM）。 */
private fun saveJpegToGallery(ctx: android.content.Context, bytes: ByteArray): Boolean {
    return try {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "IMG_EDIT_${System.currentTimeMillis()}")
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT > Build.VERSION_CODES.P) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/BlackWhite")
            }
        }
        val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: return false
        ctx.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } ?: return false
        true
    } catch (e: Exception) {
        false
    }
}
