package com.example.mpfor200.screens.gallery

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import com.example.mpfor200.ui.haptics.AppHaptics
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.AppTheme
import com.example.mpfor200.ui.theme.NegativeSpaceTheme
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mpfor200.ui.effects.MosaicImage
import com.example.mpfor200.tools.GalleryPhoto
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 大图浏览页（参考系统相册的看图界面）。
 *
 * 布局分三层：
 *   · **底层**：HorizontalPager + 可缩放照片，铺满整屏；
 *   · **上层 UI**：顶部（返回 + 拍摄时间地点）、底部（缩略图条 + 三个动作按钮），
 *     点一下照片就整体淡出，再点回来 —— 看图时不该有东西挡着；
 *   · **详情面板**：从底部升起的卡片，上滑手势拉起，展示时间 / 地点 / 分辨率 / 体积。
 *
 * 手势的边界（和 [ZoomablePhoto] 约定）：
 *   · 照片放大时 Pager 禁止翻页，单指变成平移；
 *   · 照片 1× 时：横向 → Pager 翻页，竖向 → 下滑退出 / 上滑详情。
 */
@Composable
fun PhotoViewerScreen(
    photos: List<GalleryPhoto>,
    initialIndex: Int,
    onClose: () -> Unit,
    onEdit: (GalleryPhoto) -> Unit = {},
    onGrade: (GalleryPhoto) -> Unit = {},
    onAiEnhance: (GalleryPhoto) -> Unit = {}
) {
    NegativeSpaceTheme(theme = AppTheme.BLACK) {
        PhotoViewerContent(photos, initialIndex, onClose, onEdit, onGrade, onAiEnhance)
    }
}

@Composable
private fun PhotoViewerContent(
    photos: List<GalleryPhoto>,
    initialIndex: Int,
    onClose: () -> Unit,
    onEdit: (GalleryPhoto) -> Unit,
    onGrade: (GalleryPhoto) -> Unit,
    onAiEnhance: (GalleryPhoto) -> Unit
) {
    if (photos.isEmpty()) {
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            Text("没有照片", color = Color.White.copy(alpha = 0.6f))
        }
        return
    }

    val safeIndex = initialIndex.coerceIn(0, photos.lastIndex)
    val pagerState = rememberPagerState(initialPage = safeIndex, pageCount = { photos.size })
    val thumbState = rememberLazyListState(initialFirstVisibleItemIndex = safeIndex)
    val thumbSnapFling = rememberSnapFlingBehavior(lazyListState = thumbState)
    val thumbDragged by thumbState.interactionSource.collectIsDraggedAsState()
    var thumbDrivingPager by remember { mutableStateOf(false) }
    var lastHapticPage by remember { mutableIntStateOf(safeIndex) }
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val density = LocalDensity.current

    val thumbSize = 46.dp
    val thumbSpacing = 8.dp
    val thumbPitchPx = with(density) { (thumbSize + thumbSpacing).toPx() }

    var uiVisible by remember { mutableStateOf(true) }
    var currentScale by remember { mutableFloatStateOf(1f) }
    /** 下滑退出的位移（>=0） */
    var dismissOffset by remember { mutableFloatStateOf(0f) }
    /** 上滑详情面板的展开进度 0..1 */
    var sheetProgress by remember { mutableFloatStateOf(0f) }

    val threshold = 360f
    val currentPhoto = photos.getOrNull(pagerState.currentPage) ?: photos[safeIndex]

    // 切页时：缩放归位、详情收起，并触发轻快震动反馈（大图横滑、小图滑动、点按小图均生效）
    LaunchedEffect(pagerState.currentPage) {
        currentScale = 1f
        dismissOffset = 0f
        sheetProgress = 0f
        if (pagerState.currentPage != lastHapticPage) {
            lastHapticPage = pagerState.currentPage
            AppHaptics.microTick(view, intensity = 0.30f)
        }
    }

    // 追踪当前处于小图条正中间的索引
    val centeredThumbIndex by remember {
        derivedStateOf {
            val info = thumbState.layoutInfo
            val items = info.visibleItemsInfo
            if (items.isEmpty()) {
                pagerState.currentPage
            } else {
                val viewportCenter = (info.viewportStartOffset + info.viewportEndOffset) / 2
                items.minByOrNull { item ->
                    abs((item.offset + item.size / 2) - viewportCenter)
                }?.index ?: pagerState.currentPage
            }
        }
    }

    // 1) 用户主动拖动/惯性滑动下方小图条 → 实时驱动上方大图切换
    LaunchedEffect(thumbDragged) {
        if (thumbDragged) thumbDrivingPager = true
    }
    LaunchedEffect(thumbState.isScrollInProgress) {
        if (!thumbState.isScrollInProgress && thumbDrivingPager) {
            thumbDrivingPager = false
            if (centeredThumbIndex != pagerState.currentPage) {
                pagerState.scrollToPage(centeredThumbIndex)
            }
        }
    }
    LaunchedEffect(photos.size) {
        if (photos.size <= 1) return@LaunchedEffect
        snapshotFlow { centeredThumbIndex }
            .distinctUntilChanged()
            .collect { target ->
                if (thumbDrivingPager && target != pagerState.currentPage) {
                    pagerState.scrollToPage(target)
                }
            }
    }

    // 2) 用户滑动上方大图（或点按小图）→ 下方小图条连续跟手，选中项始终居中
    LaunchedEffect(photos.size, thumbPitchPx) {
        if (photos.size <= 1) return@LaunchedEffect
        snapshotFlow { pagerState.currentPage to pagerState.currentPageOffsetFraction }
            .collect { (page, fraction) ->
                if (!thumbDrivingPager && !thumbState.isScrollInProgress) {
                    val exactPos = (page + fraction).coerceIn(0f, (photos.size - 1).toFloat())
                    val baseIndex = exactPos.toInt()
                    val baseOffsetPx = ((exactPos - baseIndex) * thumbPitchPx).roundToInt()
                    thumbState.scrollToItem(baseIndex, baseOffsetPx)
                }
            }
    }

    val dismissRatio = (dismissOffset / threshold).coerceIn(0f, 1f)
    val sheetHeightRatio = sheetProgress.coerceIn(0f, 1f)

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // ---------- 照片区（随下滑位移/缩放/渐隐） ----------
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = currentScale <= 1.02f && sheetHeightRatio < 0.05f,
            modifier = Modifier.fillMaxSize()
        ) { page ->
            val photo = photos[page]
            ZoomablePhoto(
                model = photo.uri,
                sizeHint = if (photo.hasSize) {
                    val width = photo.width.toFloat()
                    val height = photo.height.toFloat()
                    if (photo.rotation % 180 != 0) androidx.compose.ui.geometry.Size(height, width)
                    else androidx.compose.ui.geometry.Size(width, height)
                } else androidx.compose.ui.geometry.Size.Unspecified,
                currentPage = page == pagerState.currentPage,
                contentDescription = photo.name,
                onScaleChanged = { if (page == pagerState.currentPage) currentScale = it },
                onVerticalDrag = { dy ->
                    // 从当前打开的面板继续拖；其余情况向下拖图片，向上拉起详情。
                    if (sheetProgress > 0f || (dy < 0f && dismissOffset == 0f)) {
                        sheetProgress = (sheetProgress - dy / 420f).coerceIn(0f, 1f)
                    } else {
                        dismissOffset = (dismissOffset + dy).coerceAtLeast(0f)
                    }
                },
                onVerticalDragEnd = {
                    if (dismissOffset > threshold * 0.32f) {
                        onClose()
                    } else {
                        dismissOffset = 0f
                        sheetProgress = if (sheetProgress > 0.35f) 1f else 0f
                    }
                },
                onVerticalDragCancel = {
                    dismissOffset = 0f
                    sheetProgress = 0f
                },
                onTap = { uiVisible = !uiVisible },
                imageModifier = Modifier.graphicsLayer {
                    translationY = dismissOffset
                    val sizeRatio = 1f - dismissRatio * 0.18f
                    scaleX = sizeRatio
                    scaleY = sizeRatio
                    alpha = 1f - dismissRatio * 0.55f
                }
            )
        }

        // ---------- 顶部：返回 + 拍摄时间地点 ----------
        AnimatedVisibility(
            visible = uiVisible && sheetHeightRatio < 0.2f,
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
                RoundIconButton(Icons.Rounded.ArrowBack, "返回", onClose)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = headerDateText(currentPhoto),
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val place = placeText(currentPhoto)
                    if (place.isNotBlank()) {
                        Text(
                            text = place,
                            color = Color.White.copy(alpha = 0.62f),
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // ---------- 底部：缩略图条 + 三个动作按钮 ----------
        AnimatedVisibility(
            visible = uiVisible && sheetHeightRatio < 0.2f,
            enter = fadeIn(tween(200)),
            exit = fadeOut(tween(140)),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))
                        )
                    )
                    .navigationBarsPadding()
                    .padding(bottom = 10.dp)
            ) {
                // 缩略图条：左右留白精确等于 (屏幕宽 - 缩略图宽)/2，确保任意选中项始终居中并支持滑动吸附切图
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp)
                        .height(thumbSize + 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val sidePad = ((maxWidth - thumbSize) / 2).coerceAtLeast(16.dp)
                    LazyRow(
                        state = thumbState,
                        flingBehavior = thumbSnapFling,
                        contentPadding = PaddingValues(horizontal = sidePad),
                        horizontalArrangement = Arrangement.spacedBy(thumbSpacing),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(photos.size, key = { photos[it].id }) { index ->
                            ThumbStripItem(
                                photo = photos[index],
                                thumbSize = thumbSize,
                                selected = index == pagerState.currentPage,
                                onClick = {
                                    thumbDrivingPager = false
                                    scope.launch { pagerState.animateScrollToPage(index) }
                                }
                            )
                        }
                    }
                }

                // 三个动作：编辑 / 调色盘 / AI 一键美化（本轮只做 UI）
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ActionButton(
                        icon = Icons.Rounded.Edit,
                        label = "编辑",
                        onClick = { onEdit(currentPhoto) }
                    )
                    ActionButton(
                        icon = Icons.Rounded.Tune,
                        label = "调色盘",
                        onClick = { onGrade(currentPhoto) }
                    )
                    ActionButton(
                        icon = Icons.Rounded.AutoAwesome,
                        label = "AI 一键美化",
                        tint = AppColor.accent,
                        onClick = { onAiEnhance(currentPhoto) }
                    )
                }
            }
        }

        // ---------- 详情面板（上滑展开） ----------
        AnimatedVisibility(
            visible = sheetHeightRatio > 0.02f,
            enter = slideInVertically(spring(dampingRatio = 0.82f, stiffness = 320f)) { it } + fadeIn(tween(150)),
            exit = slideOutVertically(tween(180)) { it } + fadeOut(tween(120)),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            PhotoInfoSheet(
                photo = currentPhoto,
                onClose = { sheetProgress = 0f }
            )
        }

        // 下滑时顶部的提示：松手退出
        if (dismissRatio > 0.05f) {
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 6.dp)
            ) {
                Text(
                    text = if (dismissRatio > 0.32f) "松手退出" else "下滑退出",
                    color = Color.White.copy(alpha = 0.55f + 0.4f * dismissRatio),
                    fontSize = 12.sp
                )
            }
        }
    }
}

// ============================================================
// 子组件
// ============================================================

@Composable
private fun RoundIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Box(
        Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.14f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun ThumbStripItem(
    photo: GalleryPhoto,
    thumbSize: Dp,
    selected: Boolean,
    onClick: () -> Unit
) {
    val thumbShape = RoundedCornerShape(10.dp)
    val thumbBorder = if (selected) AppColor.accent else AppColor.strokeStrong
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.08f else 0.94f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 520f),
        label = "gallery_thumb_scale"
    )
    val thumbAlpha by animateFloatAsState(
        targetValue = if (selected) 1f else 0.52f,
        animationSpec = tween(160),
        label = "gallery_thumb_alpha"
    )
    Box(
        Modifier
            .size(thumbSize)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = thumbAlpha
            }
            .clip(thumbShape)
            .background(AppColor.placeholder)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
    ) {
        MosaicImage(
            model = photo.uri,
            contentDescription = photo.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = (if (selected) 2.2.dp else 0.8.dp).toPx()
            val half = strokePx / 2f
            val corner = (10.dp.toPx() - half).coerceAtLeast(0f)
            drawRoundRect(
                color = thumbBorder,
                topLeft = Offset(half, half),
                size = Size(size.width - strokePx, size.height - strokePx),
                cornerRadius = CornerRadius(corner, corner),
                style = Stroke(width = strokePx)
            )
        }
    }
}

@Composable
private fun ActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color = AppColor.textPrimary,
    onClick: () -> Unit
) {
    Column(
        Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(23.dp))
        Spacer(Modifier.height(5.dp))
        Text(label, color = tint, fontSize = 11.sp, maxLines = 1)
    }
}

/** 上滑展开的详情：时间 / 地点 / 分辨率 / 体积 / 文件名 */
@Composable
private fun PhotoInfoSheet(
    photo: GalleryPhoto,
    onClose: () -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
            .background(AppColor.backgroundElevated)
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .width(36.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.28f))
            )
            Spacer(Modifier.weight(1f))
            Box(
                Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClose
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = "收起",
                    tint = Color.White.copy(alpha = 0.8f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = "照片信息",
            color = Color.White,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(14.dp))

        InfoRow(Icons.Rounded.Schedule, "拍摄时间", photo.takenAtText())
        if (photo.hasLocation) {
            InfoRow(
                Icons.Rounded.Place,
                "拍摄地点",
                String.format("%.5f, %.5f", photo.latitude ?: 0.0, photo.longitude ?: 0.0)
            )
        }
        if (photo.hasSize) {
            InfoRow(null, "分辨率", "${photo.width} × ${photo.height}（${photo.megapixels}）")
        }
        val size = photo.sizeText()
        if (size.isNotBlank()) InfoRow(null, "文件大小", size)
        InfoRow(null, "文件名", photo.name)
    }
}

@Composable
private fun InfoRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector?,
    label: String,
    value: String
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(
                icon,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.5f),
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(8.dp))
        } else {
            Spacer(Modifier.width(24.dp))
        }
        Text(
            text = label,
            color = Color.White.copy(alpha = 0.52f),
            fontSize = 13.sp,
            modifier = Modifier.width(76.dp)
        )
        Text(
            text = value,
            color = Color.White.copy(alpha = 0.92f),
            fontSize = 13.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

// ============================================================
// 文本工具
// ============================================================

/** 顶部时间：今天 14:37 / 昨天 14:37 / 11月20日 14:37 */
private fun headerDateText(photo: GalleryPhoto): String {
    val now = System.currentTimeMillis()
    val fmtDay = java.text.SimpleDateFormat("M月d日", java.util.Locale.CHINA)
    val fmtTime = java.text.SimpleDateFormat("HH:mm", java.util.Locale.CHINA)
    val cal = java.util.Calendar.getInstance().apply {
        timeInMillis = photo.takenAt
        set(java.util.Calendar.HOUR_OF_DAY, 0)
        set(java.util.Calendar.MINUTE, 0)
        set(java.util.Calendar.SECOND, 0)
        set(java.util.Calendar.MILLISECOND, 0)
    }
    val day = cal.timeInMillis
    val today = java.util.Calendar.getInstance().apply {
        timeInMillis = now
        set(java.util.Calendar.HOUR_OF_DAY, 0)
        set(java.util.Calendar.MINUTE, 0)
        set(java.util.Calendar.SECOND, 0)
        set(java.util.Calendar.MILLISECOND, 0)
    }.timeInMillis
    val yesterday = today - 24 * 60 * 60 * 1000L
    val dayText = when (day) {
        today -> "今天"
        yesterday -> "昨天"
        else -> fmtDay.format(java.util.Date(day))
    }
    return "$dayText ${fmtTime.format(java.util.Date(photo.takenAt))}"
}

/** 地点：有坐标就先显示坐标（逆地理编码需要网络，这里不做阻塞） */
private fun placeText(photo: GalleryPhoto): String =
    if (photo.hasLocation) {
        String.format("%.4f, %.4f", photo.latitude ?: 0.0, photo.longitude ?: 0.0)
    } else ""
