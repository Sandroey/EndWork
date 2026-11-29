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
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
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
        private const val EXTRA_INDEX = "extra_index"

        fun intent(context: Context, urls: List<String>, index: Int): Intent =
            Intent(context, FeedPhotoViewerActivity::class.java)
                .putStringArrayListExtra(EXTRA_URLS, ArrayList(urls))
                .putExtra(EXTRA_INDEX, index)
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
        setContent {
            NegativeSpaceTheme {
                FeedPhotoViewer(urls = urls, initialIndex = index, onClose = { finish() })
            }
        }
    }
}

@Composable
private fun FeedPhotoViewer(
    urls: List<String>,
    initialIndex: Int,
    onClose: () -> Unit
) {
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

    LaunchedEffect(pagerState.currentPage) { currentScale = 1f }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationY = offset
                    val s = 1f - dismissRatio * 0.12f
                    scaleX = s
                    scaleY = s
                    alpha = 1f - dismissRatio * 0.55f
                }
        ) {
            HorizontalPager(
                state = pagerState,
                // 放大后横滑应该是平移，不是翻页
                userScrollEnabled = currentScale <= 1.02f,
                modifier = Modifier.fillMaxSize()
            ) { page ->
                ZoomablePhoto(
                    model = urls[page],
                    contentDescription = "作品 ${page + 1}",
                    onScaleChanged = { if (page == pagerState.currentPage) currentScale = it },
                    onVerticalDrag = { dy ->
                        if (dy > 0f || dragOffset > 0f) {
                            dragOffset = (dragOffset + dy).coerceAtLeast(0f)
                        }
                    },
                    onVerticalDragEnd = {
                        if (dragOffset > dismissThreshold) onClose() else dragOffset = 0f
                    },
                    onTap = { uiVisible = !uiVisible }
                )
            }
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
                    Spacer(Modifier.width(12.dp))
                }
            }
        }
    }
}