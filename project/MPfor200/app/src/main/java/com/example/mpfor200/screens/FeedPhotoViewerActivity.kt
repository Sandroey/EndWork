package com.example.mpfor200.screens

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import android.widget.Toast
import com.example.mpfor200.server.ApiClient
import com.example.mpfor200.tools.PhotoProvenance
import com.example.mpfor200.tools.PhotoProvenanceStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.example.mpfor200.screens.gallery.ZoomablePhoto
import com.example.mpfor200.ui.theme.NegativeSpaceTheme

/**
 * 信息流里点图片进的全屏看图页。
 *
 * 手势和 [ZoomablePhoto]（相册那套）完全一致：
 *   · 双指缩放、放大后单指平移，放大时禁止翻页；
 *   · 1× 时横滑翻页、下滑退出，点一下切换上下 UI。
 *
 * 和相册看图页的区别只在内容：这里没有缩略图条、拍摄参数和编辑入口，
 * 因为帖子图是服务端资源，不参与本地编辑链路。
 */
class FeedPhotoViewerActivity : ComponentActivity() {

    companion object {
        private const val EXTRA_URLS = "extra_urls"
        private const val EXTRA_ORIGINALS = "extra_originals"
        private const val EXTRA_PROVENANCE = "extra_provenance"
        private const val EXTRA_INDEX = "extra_index"

        /**
         * @param urls 屏幕上要显示的地址（可能是 4096 的看图版本）
         * @param originalUrls 下载时用的原图地址，缺省则退回 [urls]
         * @param provenance 作品溯源信息（JSON），下载时写进 EXIF
         */
        fun intent(
            context: Context,
            urls: List<String>,
            index: Int,
            originalUrls: List<String>? = null,
            provenance: String? = null
        ): Intent = Intent(context, FeedPhotoViewerActivity::class.java)
            .putStringArrayListExtra(EXTRA_URLS, ArrayList(urls))
            .putExtra(EXTRA_INDEX, index)
            .also { intent ->
                if (!originalUrls.isNullOrEmpty()) {
                    intent.putStringArrayListExtra(EXTRA_ORIGINALS, ArrayList(originalUrls))
                }
                if (!provenance.isNullOrBlank()) {
                    intent.putExtra(EXTRA_PROVENANCE, provenance)
                }
            }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val urls = intent.getStringArrayListExtra(EXTRA_URLS).orEmpty().filter { it.isNotBlank() }
        if (urls.isEmpty()) {
            finish()
            return
        }
        // 全屏黑底，状态栏图标必须是白的
        WindowCompat.getInsetsController(window, window.decorView)
            .isAppearanceLightStatusBars = false

        val index = intent.getIntExtra(EXTRA_INDEX, 0)
        val originals = intent.getStringArrayListExtra(EXTRA_ORIGINALS).orEmpty()
        val provenance = intent.getStringExtra(EXTRA_PROVENANCE)
        setContent {
            NegativeSpaceTheme {
                FeedPhotoViewer(
                    urls = urls,
                    initialIndex = index,
                    originalUrls = originals,
                    provenanceJson = provenance,
                    onClose = { finish() }
                )
            }
        }
    }
}

@Composable
private fun FeedPhotoViewer(
    urls: List<String>,
    initialIndex: Int,
    originalUrls: List<String> = emptyList(),
    provenanceJson: String? = null,
    onClose: () -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    // 正在下载：按钮换成转圈，避免重复点击下成好几份
    var saving by remember { mutableStateOf(false) }
    val safeIndex = initialIndex.coerceIn(0, urls.lastIndex)
    val pagerState = rememberPagerState(initialPage = safeIndex, pageCount = { urls.size })
    var uiVisible by remember { mutableStateOf(true) }
    var currentScale by remember { mutableFloatStateOf(1f) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val dismissThreshold = with(LocalDensity.current) { 130.dp.toPx() }
    // 拖的时候跟手要硬，松手回弹要软，用同一个弹簧取中间值
    val offset by animateFloatAsState(
        targetValue = dragOffset,
        animationSpec = spring(dampingRatio = 0.9f, stiffness = 1400f),
        label = "viewer_drag"
    )
    val dismissRatio = (offset / (dismissThreshold * 2.4f)).coerceIn(0f, 1f)

    LaunchedEffect(pagerState.currentPage) {
        currentScale = 1f
        dragOffset = 0f
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = currentScale <= 1.02f,
            modifier = Modifier.fillMaxSize()
        ) { page ->
            ZoomablePhoto(
                model = urls[page],
                currentPage = page == pagerState.currentPage,
                contentDescription = "作品 ${page + 1}",
                onScaleChanged = { if (page == pagerState.currentPage) currentScale = it },
                onVerticalDrag = { dy ->
                    dragOffset = (dragOffset + dy).coerceAtLeast(0f)
                },
                onVerticalDragEnd = {
                    if (dragOffset > dismissThreshold) onClose() else dragOffset = 0f
                },
                onVerticalDragCancel = { dragOffset = 0f },
                onTap = { uiVisible = !uiVisible },
                imageModifier = Modifier.graphicsLayer {
                    translationY = offset
                    val sizeRatio = 1f - dismissRatio * 0.12f
                    scaleX = sizeRatio
                    scaleY = sizeRatio
                    alpha = 1f - dismissRatio * 0.55f
                }
            )
        }

        AnimatedVisibility(
            visible = uiVisible,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(140)),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Black.copy(alpha = 0.62f), Color.Transparent)
                        )
                    )
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.14f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onClose
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "关闭",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }

                Spacer(Modifier.weight(1f))

                if (urls.size > 1) {
                    Text(
                        text = "${pagerState.currentPage + 1} / ${urls.size}",
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(Modifier.width(10.dp))
                }

                // 右上角：下载原图。下载下来的图会带上 EXIF（拍摄参数 + 溯源 JSON），
                // 离开 App 之后也能自证出处，再被选回来时能读回这些信息。
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.14f))
                        .clickable(enabled = !saving) {
                            saving = true
                            scope.launch {
                                try {
                                    val page = pagerState.currentPage
                                    val original = originalUrls.getOrNull(page)
                                        ?: urls.getOrNull(page).orEmpty()
                                    val bytes = withContext(Dispatchers.IO) {
                                        ApiClient.downloadBytes(original)
                                    }
                                    if (bytes == null) {
                                        Toast.makeText(ctx, "下载失败，检查网络后重试", Toast.LENGTH_SHORT).show()
                                        return@launch
                                    }
                                    val provenance = PhotoProvenance.fromJson(provenanceJson)
                                        ?.copy(imageIndex = page)
                                    val stamp = System.currentTimeMillis()
                                    val fileName = "liubai_" +
                                        (provenance?.postId?.takeIf { it > 0 } ?: stamp) +
                                        "_${page + 1}_$stamp.jpg"
                                    val saved = PhotoProvenanceStore
                                        .saveToGallery(ctx, bytes, fileName, provenance)
                                    Toast.makeText(
                                        ctx,
                                        if (saved != null) {
                                            "已保存到相册 · 留白（含拍摄参数与出处）"
                                        } else {
                                            "保存失败，请检查相册权限"
                                        },
                                        Toast.LENGTH_SHORT
                                    ).show()
                                } finally {
                                    saving = false
                                }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (saving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(17.dp),
                            color = Color.White,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = "下载原图",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}
