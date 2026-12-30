package com.example.mpfor200.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mpfor200.ui.effects.MosaicImage
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import com.example.mpfor200.screens.FeedPhotoViewerActivity
import com.example.mpfor200.server.ApiClient
import com.example.mpfor200.server.PostItem
import com.example.mpfor200.tools.PhotoProvenance
import com.example.mpfor200.ui.glass.LiquidRollingNumber
import com.example.mpfor200.ui.haptics.AppHaptics
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.FontSize
import com.example.mpfor200.ui.theme.Radius
import com.example.mpfor200.ui.theme.Space

/**
 * 作品卡片 —— 首页信息流与「我的作品」共用的一份结构。
 *
 * 【为什么抽出来】
 * 以前「我的作品」自己画了一套渐变占位块：没有图片、没有作者信息、圆角和间距也和首页不同，
 * 同一个作品在两个页面是两个长相。这里把卡片的骨架（头像 + 作者/时间 + 定位 + 文案 + 图片轮播 + 操作行）
 * 收成一份，各页面只负责往 [actions]（操作行）和 [mediaOverlay]（图片上的角标）里塞自己的东西，
 * 于是样式天然一致，改一处两边同时生效。
 *
 * @param avatarBadge 叠在头像右下角的角标（首页用它放「+关注」）
 * @param mediaOverlay 叠在图片区域上的内容（状态角标、删除中的遮罩等）
 * @param actions 底部操作行，调用方自己排图标
 */
@Composable
fun PostCard(
    post: PostItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** 信息流样式：去掉卡片底/圆角，图片通栏，靠列表的分隔线分帖 */
    flat: Boolean = false,
    onOpenMap: (PostItem) -> Unit = {},
    avatarBadge: (@Composable BoxScope.() -> Unit)? = null,
    mediaOverlay: (@Composable BoxScope.() -> Unit)? = null,
    editorial: Boolean = false,
    actions: @Composable RowScope.() -> Unit
) {
    if (editorial) {
        EditorialPostCard(post,onClick,modifier,onOpenMap,avatarBadge,mediaOverlay,actions)
        return
    }
    val context = LocalContext.current
    val view = LocalView.current
    // 信息流样式下所有元素共用一个左边界（16dp），头像也略放大一点
    val side = if (flat) Space.l else Space.m
    val avatarSize = if (flat) 46.dp else 42.dp
    // 信息流：昵称 / 文案 / 图片 / 操作行共用同一条起始线 —— 头像右侧；头像悬在这条线左边
    val contentStart = if (flat) side + avatarSize + Space.s else side

    // 多图：后端按顺序返回 images（1~9 张），单图老数据兜底成 [image_url]
    val images = remember(post.id, post.images, post.image_url, post.thumbnail_url) {
        post.images.filter { it.isNotBlank() }
            .ifEmpty { listOf(post.image_url.ifBlank { post.thumbnail_url }) }
    }
    val pagerState = rememberPagerState(pageCount = { images.size })
    var lastHapticPage by remember(post.id) { mutableIntStateOf(0) }
    LaunchedEffect(pagerState.currentPage) {
        if (pagerState.currentPage != lastHapticPage) {
            lastHapticPage = pagerState.currentPage
            AppHaptics.microTick(view, intensity = 0.28f)
        }
    }
    // 只有一张图就铺满；多图才留出右侧的露边，否则单图右边会空一条
    val peekPadding = if (images.size > 1) 48.dp else 0.dp

    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (flat) Modifier
                else Modifier
                    .clip(RoundedCornerShape(Radius.l))
                    .background(AppColor.surface)
            )
            // 点卡片空白处进详情；图片、头像徽标、交互图标各自消费自己的点击
            .clickable {
                AppHaptics.lightTap(view)
                onClick()
            }
    ) {
        // ---------- 头部 ----------
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = side, end = Space.s, top = Space.s, bottom = Space.s),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box {
                AsyncImage(
                    model = ApiClient.resolveImageUrl(post.avatar_url),
                    contentDescription = post.username,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(avatarSize)
                        .clip(CircleShape)
                        .background(AppColor.surfaceRaised)
                )
                avatarBadge?.invoke(this)
            }

            Spacer(Modifier.width(Space.s))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = post.username.ifBlank { "匿名用户" },
                    color = AppColor.textPrimary,
                    fontSize = 15.5.sp,
                    lineHeight = 19.sp,
                    fontWeight = FontWeight.Bold,
                    style = TextStyle(
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                        lineHeightStyle = LineHeightStyle(
                            alignment = LineHeightStyle.Alignment.Center,
                            trim = LineHeightStyle.Trim.Both
                        )
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = rememberRelativeTime(post.created_at),
                    color = AppColor.textMuted,
                    fontSize = 11.5.sp,
                    lineHeight = 14.sp,
                    style = TextStyle(
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                        lineHeightStyle = LineHeightStyle(
                            alignment = LineHeightStyle.Alignment.Center,
                            trim = LineHeightStyle.Trim.Both
                        )
                    ),
                    maxLines = 1
                )
            }

            // 右侧定位：显示地名，点击进「本地」地图并定位到这条作品
            if (post.location_name.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(50))
                        .clickable { onOpenMap(post) }
                        .padding(horizontal = Space.xs, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Place,
                        contentDescription = null,
                        tint = AppColor.accent,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(2.dp))
                    Text(
                        text = post.location_name,
                        color = AppColor.textSecondary,
                        fontSize = FontSize.caption,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 132.dp)
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(34.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Place,
                        contentDescription = "位置",
                        tint = AppColor.textDisabled,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        // ---------- 文案（放在图片上方）----------
        val caption = post.description.ifBlank { post.ai_caption }
        if (caption.isNotBlank()) {
            Text(
                text = caption,
                color = AppColor.textPrimary,
                fontSize = FontSize.bodyLarge,
                lineHeight = 21.sp,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = contentStart, end = side, bottom = Space.s)
            )
        }

        // ---------- 图片：露边轮播（右侧露出下一张），点图放大 ----------
        Box(
            Modifier
                .fillMaxWidth()
                .padding(start = contentStart, end = side)
                .height(340.dp)
        ) {
            HorizontalPager(
                state = pagerState,
                // 一页占满可视宽度减去 peekPadding，下一张就从右边露出约 40dp（扣掉间距）
                contentPadding = PaddingValues(end = peekPadding),
                pageSpacing = Space.s,
                modifier = Modifier.fillMaxSize()
            ) { page ->
                // 两层图：底层永远是 720px 缩略图（小、到得快），
                // 只有「本页是当前页」时，才在上面叠一层原图，加载完成后淡入。
                //
                // 旧写法是同一个 AsyncImage 在 page == currentPage 时把 model
                // 从缩略图换成原图：换的那一帧旧图被丢弃、新图还没解码完，于是闪一下。
                // 拆成两层之后，任何时刻都至少有一张图铺在下面，滑动过程中不会出现空白帧。
                val isActive = page == pagerState.currentPage
                Box(
                    Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(Radius.m))
                        .clickable {
                            AppHaptics.lightTap(view)
                            context.startActivity(
                                FeedPhotoViewerActivity.intent(
                                    context,
                                    images.map { ApiClient.viewerImageUrl(it) },
                                    page,
                                    // 下载用原图地址；看点用的可能是 4096 的看图版本
                                    originalUrls = images.map { ApiClient.resolveImageUrl(it) },
                                    provenance = PhotoProvenance.fromPost(post, page).toJson(),
                                    post = post
                                )
                            )
                        }
                ) {
                    MosaicImage(
                        model = ApiClient.thumbnailOf(images[page]),
                        contentDescription = post.description.ifBlank { "作品" },
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    if (isActive) {
                        val full = rememberAsyncImagePainter(
                            ApiClient.resolveImageUrl(images[page])
                        )
                        val ready = full.state is AsyncImagePainter.State.Success
                        val alpha by animateFloatAsState(
                            targetValue = if (ready) 1f else 0f,
                            animationSpec = tween(180),
                            label = "postFullImageFade"
                        )
                        Image(
                            painter = full,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .alpha(alpha)
                        )
                    }
                }
            }

            mediaOverlay?.invoke(this)
        }

        // ---------- 操作行 ----------
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = contentStart,
                    end = side,
                    // 信息流：上面接图片、下面接分隔线（线距 12dp），上下留白配平后图标正好居中
                    top = if (flat) Space.l else Space.s,
                    bottom = if (flat) Space.xs else Space.s
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.xs),
            content = actions
        )
    }
}

/**
 * 操作行图标：固定槽宽 + 固定高度 + 等宽数字（tnum）。
 * 计数在 0 / 1 / 10 间变化，或图标在空心/实心间切换时，
 * 右侧图标与卡片高度都不会跟着左右/上下抖动。
 */

/** Home-only editorial composition. Other uses of the shared PostCard retain their prior layout. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditorialPostCard(
    post: PostItem,
    onClick: () -> Unit,
    modifier: Modifier,
    onOpenMap: (PostItem) -> Unit,
    avatarBadge: (@Composable BoxScope.() -> Unit)?,
    mediaOverlay: (@Composable BoxScope.() -> Unit)?,
    actions: @Composable RowScope.() -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val colors = AppColor
    val images = remember(post.id,post.images,post.image_url,post.thumbnail_url) {
        editorialImageUrls(post.images,post.image_url,post.thumbnail_url)
    }
    val time = rememberRelativeTime(post.created_at)
    var more by remember(post.id) { mutableStateOf(false) }
    val caption = post.description.ifBlank { post.ai_caption }

    Row(
        modifier = modifier.fillMaxWidth()
            .clickable {
                AppHaptics.lightTap(view)
                onClick()
            }
            .padding(start = 16.dp,end = 14.dp,top = 10.dp,bottom = 3.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(Modifier.size(40.dp)) {
            AsyncImage(
                model = ApiClient.resolveImageUrl(post.avatar_url),
                contentDescription = post.username,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().clip(CircleShape).background(colors.surfaceRaised)
            )
            avatarBadge?.invoke(this)
        }
        Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f)) {
            // Top-right menu has a real 48dp target; author and caption remain a compact column.
            Box(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(end = 44.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = post.username.ifBlank { "留白用户" },
                            color = colors.textPrimary,
                            fontSize = 15.5.sp,
                            lineHeight = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f,fill = false)
                        )
                        if (time.isNotBlank()) {
                            Spacer(Modifier.width(5.dp))
                            Text("· $time",color = colors.textMuted,fontSize = 12.sp,
                                maxLines = 1,overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (caption.isNotBlank()) {
                        Spacer(Modifier.height(3.dp))
                        Text(caption,color = colors.textPrimary,fontSize = FontSize.bodyLarge,
                            lineHeight = 21.sp,maxLines = 4,overflow = TextOverflow.Ellipsis)
                    }
                }
                Box(Modifier.align(Alignment.TopEnd)) {
                    IconButton(onClick = {
                        AppHaptics.lightTap(view)
                        more = true
                    },modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Rounded.MoreHoriz,contentDescription = "作品更多",
                            tint = colors.textSecondary,modifier = Modifier.size(24.dp))
                    }
                    DropdownMenu(expanded = more,onDismissRequest = { more = false }) {
                        DropdownMenuItem(
                            text = { Text("查看作品详情") },
                            onClick = { more = false; onClick() },
                            leadingIcon = {
                                Icon(Icons.Rounded.ChevronRight,contentDescription = null,
                                    modifier = Modifier.size(24.dp))
                            }
                        )
                        // Retain the existing map entry only where the real post supplies a location.
                        if (post.location_name.isNotBlank()) DropdownMenuItem(
                            text = { Text("查看拍摄地点") },
                            onClick = { more = false; onOpenMap(post) },
                            leadingIcon = {
                                Icon(Icons.Rounded.Place,contentDescription = null,
                                    modifier = Modifier.size(24.dp))
                            }
                        )
                    }
                }
            }

            if (images.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val geometry = editorialMediaGeometry(maxWidth.value,images.size,
                        post.pixel_width,post.pixel_height,EditorialPostSurface.HOME)
                    if (geometry != null) {
                        val pagerState = rememberPagerState(pageCount = { images.size })
                        var lastHaptic by remember(post.id) { mutableIntStateOf(0) }
                        LaunchedEffect(pagerState.currentPage) {
                            if (pagerState.currentPage != lastHaptic) {
                                lastHaptic = pagerState.currentPage
                                AppHaptics.microTick(view,intensity = 0.28f)
                            }
                        }
                        Box(Modifier.fillMaxWidth().height(geometry.itemHeightDp.dp)) {
                            HorizontalPager(
                                state = pagerState,
                                pageSize = if (images.size > 1) PageSize.Fixed(geometry.itemWidthDp.dp) else PageSize.Fill,
                                pageSpacing = geometry.gapDp.dp,
                                modifier = Modifier.fillMaxSize()
                            ) { page ->
                                val url = images.getOrNull(page) ?: return@HorizontalPager
                                Box(
                                    Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)).clickable {
                                        AppHaptics.lightTap(view)
                                        context.startActivity(
                                            FeedPhotoViewerActivity.intent(
                                                context,
                                                images.map { ApiClient.viewerImageUrl(it) },
                                                page,
                                                originalUrls = images.map { ApiClient.resolveImageUrl(it) },
                                                provenance = PhotoProvenance.fromPost(post,page).toJson(),
                                                post = post
                                            )
                                        )
                                    }
                                ) {
                                    MosaicImage(
                                        model = ApiClient.thumbnailOf(url),
                                        contentDescription = "作品照片 ${page + 1}",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    // Same existing thumbnail/active-page policy: no prefetch of new originals.
                                    if (page == pagerState.currentPage) {
                                        val full = rememberAsyncImagePainter(ApiClient.resolveImageUrl(url))
                                        val ready = full.state is AsyncImagePainter.State.Success
                                        val alpha by animateFloatAsState(if (ready) 1f else 0f,tween(180),
                                            label = "editorialFullImageFade")
                                        Image(full,contentDescription = null,contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize().alpha(alpha))
                                    }
                                }
                            }
                            if (images.size > 1) Text(
                                "${pagerState.currentPage.coerceIn(0,images.lastIndex) + 1}/${images.size}",
                                color = Color.White,fontSize = 11.sp,
                                modifier = Modifier.align(Alignment.TopEnd).padding(7.dp)
                                    .clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.54f))
                                    .padding(horizontal = 6.dp,vertical = 2.dp)
                            )
                            mediaOverlay?.invoke(this)
                        }
                    }
                }
            }
            // Four real slots. At compact widths/large fonts wrap rather than shrink targets.
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(0.dp),
                maxItemsInEachRow = 4
            ) { actions() }
        }
    }
}

@Composable
fun PostActionIcon(
    icon: ImageVector,
    tint: Color,
    count: Int?,
    description: String,
    enabled: Boolean = true,
    haptic: Boolean = true,
    editorial: Boolean = false,
    onClick: (() -> Unit)? = null
) {
    val view = LocalView.current
    val iconSize = if (editorial) 24.dp else 19.dp
    Row(
        modifier = Modifier
            .widthIn(min = if (editorial) 48.dp else if (count != null) 52.dp else 40.dp)
            .height(if (editorial) 48.dp else 26.dp)
            .clip(RoundedCornerShape(10.dp))
            .then(
                if (onClick != null) Modifier.clickable(enabled = enabled) {
                    if (haptic) AppHaptics.lightTap(view)
                    onClick()
                }
                else Modifier
            )
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.size(iconSize),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = if (editorial && count != null && count > 0) "$description $count" else description,
                tint = tint,
                modifier = Modifier.size(iconSize)
            )
        }
        if (count != null) {
            Spacer(Modifier.width(5.dp))
            if (count > 0) {
                LiquidRollingNumber(
                    count = count,
                    formatter = { formatCount(it) },
                    color = AppColor.textMuted,
                    fontSize = FontSize.label
                )
            }
        }
    }
}

fun formatCount(value: Int): String = when {
    value >= 10000 -> String.format("%.1fw", value / 10000f)
    value >= 1000 -> String.format("%.1fk", value / 1000f)
    else -> value.toString()
}

/** created_at（后端本地时间字符串）→ 相对时间 */
@Composable
fun rememberRelativeTime(raw: String): String {
    val now = remember(raw) { System.currentTimeMillis() }
    return remember(raw, now) {
        if (raw.isBlank()) return@remember ""
        val patterns = listOf("yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd'T'HH:mm:ss")
        val parsed = patterns.firstNotNullOfOrNull { pattern ->
            runCatching {
                java.text.SimpleDateFormat(pattern, java.util.Locale.getDefault()).parse(raw)
            }.getOrNull()
        } ?: return@remember raw.take(10)

        val diff = now - parsed.time
        when {
            diff < 60_000L -> "刚刚"
            diff < 3_600_000L -> "${diff / 60_000L} 分钟前"
            diff < 86_400_000L -> "${diff / 3_600_000L} 小时前"
            diff < 7 * 86_400_000L -> "${diff / 86_400_000L} 天前"
            else -> raw.take(10)
        }
    }
}
