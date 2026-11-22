package com.example.mpfor200.screens
import android.app.Application
import android.os.Bundle
import android.util.Log
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import com.amap.api.maps.AMap
import com.amap.api.maps.CameraUpdateFactory
import com.amap.api.maps.MapView
import com.amap.api.maps.model.LatLng
import com.amap.api.maps.model.Marker
import com.amap.api.maps.model.MarkerOptions
import kotlin.math.abs
import kotlin.math.roundToInt
import android.widget.Toast
import androidx.compose.material3.CircularProgressIndicator
import com.example.mpfor200.pages.AiAssistantPanel
import com.example.mpfor200.ui.glass.LiquidGlassBox
import com.example.mpfor200.ui.theme.GlassRole
import com.example.mpfor200.server.AiChatRequest
import com.example.mpfor200.server.ApiClient
import com.example.mpfor200.server.MapPostResponse
import com.example.mpfor200.server.PostItem
import com.example.mpfor200.tools.UserManager
import com.example.mpfor200.ui.components.ConnectingState
import com.example.mpfor200.ui.components.EmptyState
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.FontSize
import com.example.mpfor200.ui.theme.Radius
import com.example.mpfor200.ui.theme.Space
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class FeedSection {
    FOLLOWING,
    DISCOVER,
    LOCAL
}

private fun sectionToIndex(section: FeedSection): Int = when (section) {
    FeedSection.FOLLOWING -> 0
    FeedSection.DISCOVER -> 1
    FeedSection.LOCAL -> 2
}

private fun indexToSection(index: Int): FeedSection = when (index) {
    0 -> FeedSection.FOLLOWING
    1 -> FeedSection.DISCOVER
    else -> FeedSection.LOCAL
}

@Composable
fun FeedScreen(
    innerPadding: PaddingValues,
    /** 底部导航条是否处于滚动收缩态（旧版顶栏不使用，保留以匹配调用方） */
    navCompact: Boolean = false,
    onOpenPost: (Int) -> Unit = {},
    onOpenAi: () -> Unit = {}, // 保留参数，上层调用不变，但按钮不再触发跳转
    onOpenSearch: () -> Unit = {},
    onCreatePost: () -> Unit = {},
    /** 外部刷新信号：发布成功后 AppNavigation 自增，用来让取消的列表重新拉取 */
    externalRefreshToken: Int = 0,
    /** 悬浮面板打开时通知外层把底部导航栏淡出（否则导航栏会盖在面板上） */
    onOverlayVisibilityChanged: (Boolean) -> Unit = {},
    /** 切到「本地」地图时通知外层收起底部导航条 */
    onLocalModeChanged: (Boolean) -> Unit = {}
) {
    var selectedSection by rememberSaveable { mutableStateOf(FeedSection.DISCOVER) }
    var showAiAssistant by rememberSaveable { mutableStateOf(false) }
    val saveableStateHolder = rememberSaveableStateHolder()
    val topInset = innerPadding.calculateTopPadding()
    val bottomInset = innerPadding.calculateBottomPadding()
    val refreshToken = externalRefreshToken

    LaunchedEffect(selectedSection) {
        onLocalModeChanged(selectedSection == FeedSection.LOCAL)
    }

    // 悬浮玻璃条压在内容上方，高度 76dp（见下方 Box.height(76.dp)）。
    // 列表必须把这一截让出来，否则第一张卡的上半截会藏在玻璃条背后。
    val barHeight = 76.dp
    val gridTopPadding = barHeight + Space.m
    // 底部要让开：导航栏（bottomInset）+ 悬浮发布按钮（52dp）+ 手势区余量
    val gridBottomPadding = bottomInset + 76.dp

    // 悬浮面板打开时，让外层把底部导航栏一起淡出
    LaunchedEffect(showAiAssistant) {
        onOverlayVisibilityChanged(showAiAssistant)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColor.background)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            AnimatedContent(
                targetState = selectedSection,
                transitionSpec = {
                    (fadeIn() + slideInHorizontally { it / 8 }) togetherWith
                            (fadeOut() + slideOutHorizontally { -it / 8 })
                },
                label = "feed_section_transition",
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        top = topInset + 3.dp,
                        bottom = 18.dp
                    )
            ) { section ->
                saveableStateHolder.SaveableStateProvider(key = "feed_${section.name}") {
                    when (section) {
                        FeedSection.FOLLOWING -> FollowingFeed(
                            modifier = Modifier.fillMaxSize(),
                            refreshToken = refreshToken,
                            contentTopPadding = gridTopPadding,
                            contentBottomPadding = gridBottomPadding,
                            onPostClick = { post -> onOpenPost(post.id.toInt()) }
                        )
                        FeedSection.DISCOVER -> DiscoverFeed(
                            modifier = Modifier.fillMaxSize(),
                            refreshToken = refreshToken,
                            contentTopPadding = gridTopPadding,
                            contentBottomPadding = gridBottomPadding,
                            onPostClick = { post -> onOpenPost(post.id.toInt()) },
                            onCreatePost = onCreatePost
                        )
                        FeedSection.LOCAL -> LocalFeed(modifier = Modifier.fillMaxSize())
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = topInset)
                    .height(barHeight)
                    .align(Alignment.TopCenter)
            ) {
                CompactFeedTopBar(
                    selectedSection = selectedSection,
                    onSectionSelected = { selectedSection = it },
                    // 点击直接打开本页面悬浮AI面板，不再调用onOpenAi跳转页面
                    onAiClick = { showAiAssistant = true },
                    onSearchClick = onOpenSearch
                )
            }
        }

        // 发布入口：顶栏被"AI/搜索"两个按钮占满，再塞一个会挤掉中间的 Tab，
        // 所以用悬浮按钮放在导航栏上方（不是压在导航栏上）。
        // 面板打开时一起淡出，避免它浮在遮罩上面。
        AnimatedVisibility(
            visible = !showAiAssistant,
            enter = fadeIn(animationSpec = tween(180)) + scaleIn(initialScale = 0.85f),
            exit = fadeOut(animationSpec = tween(140)) + scaleOut(targetScale = 0.85f),
            modifier = Modifier.align(Alignment.BottomEnd)
        ) {
            LiquidGlassBox(
                role = GlassRole.Fab,
                modifier = Modifier
                    .padding(end = Space.l, bottom = bottomInset + Space.l)
                    .size(56.dp),
                cornerRadius = 28.dp,
                onClick = { onCreatePost() },
                onClickLabel = "发布作品"
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        tint = AppColor.accent,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
        }

        AiAssistantPanel(
            visible = showAiAssistant,
            onDismiss = { showAiAssistant = false },
            goFullAiPage = {
                showAiAssistant = false
                onOpenAi()
            },
            modifier = Modifier.zIndex(10f)
        )
    }
}

@Composable
private fun CompactFeedTopBar(
    selectedSection: FeedSection,
    onSectionSelected: (FeedSection) -> Unit,
    onAiClick: () -> Unit, // 现在这个回调用于打开悬浮面板
    onSearchClick: () -> Unit
) {
    val tabList = remember {
        listOf("关注", "发现", "本地")
    }

    val density = LocalDensity.current
    val selectedIndex = sectionToIndex(selectedSection)

    var position by remember {
        mutableFloatStateOf(selectedIndex.toFloat())
    }

    var dragging by remember {
        mutableStateOf(false)
    }

    LaunchedEffect(selectedSection) {
        if (!dragging) {
            position = selectedIndex.toFloat()
        }
    }

    val animatedPosition by animateFloatAsState(
        targetValue = position,
        animationSpec = spring(
            dampingRatio = 0.78f,
            stiffness = 360f
        ),
        label = "feed_tab_position"
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(62.dp)
            .padding(
                horizontal = 14.dp,
                vertical = 8.dp
            )
    ) {

        // AI按钮：点击唤起AiAssistantPanel悬浮面板，不再跳转FeedAiScreen页面
        GlassIconButton(
            modifier = Modifier
                .size(38.dp)
                .align(Alignment.CenterStart),
            onClick = onAiClick
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = "AI",
                tint = AppColor.textPrimary,
                modifier = Modifier.size(18.dp)
            )
        }

        // 搜索
        GlassIconButton(
            modifier = Modifier
                .size(38.dp)
                .align(Alignment.CenterEnd),
            onClick = onSearchClick
        ) {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = "搜索",
                tint = AppColor.textPrimary,
                modifier = Modifier.size(19.dp)
            )
        }

        // 中间导航
        BoxWithConstraints(
            modifier = Modifier
                .align(Alignment.Center)
                .width(214.dp)
                .height(42.dp)
                .clip(
                    RoundedCornerShape(21.dp)
                )
                .background(
                    AppColor.surfaceSunken
                )
                .border(
                    1.dp,
                    AppColor.stroke,
                    RoundedCornerShape(21.dp)
                )
                .padding(4.dp)
        ) {

        
            val tabWidth =
                with(density) {
                    maxWidth.toPx()
                } / 3f

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(tabWidth) {

                        detectHorizontalDragGestures(
                            onDragStart = {
                                dragging = true
                            },
                            onHorizontalDrag = { _, amount ->
                                position =
                                    (
                                            position +
                                                    amount / tabWidth
                                            ).coerceIn(
                                            0f,
                                            2f
                                        )
                            },
                            onDragEnd = {
                                val target =
                                    position
                                        .roundToInt()
                                        .coerceIn(
                                            0,
                                            2
                                        )
                                position =
                                    target.toFloat()
                                onSectionSelected(
                                    indexToSection(target)
                                )
                                dragging = false
                            },
                            onDragCancel = {
                                position =
                                    selectedIndex.toFloat()
                                dragging = false
                            }
                        )
                    }
            ) {

                // 选中指示器：玻璃胶囊内部的"液体滑块"，拖动时同步位移并轻微放大
                Box(
                    Modifier
                        .graphicsLayer {
                            translationX = tabWidth * animatedPosition
                            scaleX = if (dragging) 1.06f else 1f
                            scaleY = if (dragging) 1.06f else 1f
                        }
                        .fillMaxHeight()
                        .width(with(density) { tabWidth.toDp() })
                        .padding(horizontal = 4.dp, vertical = 3.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.White.copy(alpha = 0.22f),
                                    Color.White.copy(alpha = 0.07f)
                                )
                            )
                        )
                        .border(
                            0.9.dp,
                            Color.White.copy(alpha = 0.24f),
                            RoundedCornerShape(18.dp)
                        )
                )

                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment =
                        Alignment.CenterVertically
                ) {

                    tabList.forEachIndexed { index, text ->
                        CompactFeedTab(
                            text = text,
                            selected =
                                index == selectedIndex,
                            onClick = {
                                position =
                                    index.toFloat()
                                onSectionSelected(
                                    indexToSection(index)
                                )
                            }
                        )
                    }
                }
            }
        }
    }
}


@Composable
private fun GlassIconButton(
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    contentDescription: String? = null,
    content: @Composable () -> Unit
) {
    // 液态玻璃小按钮：视觉尺寸由调用方给，触控区强制补足到 Material 3 的 48dp
    LiquidGlassBox(
        role = GlassRole.Action,
        modifier = modifier.minimumInteractiveComponentSize(),
        cornerRadius = 22.dp,
        onClick = onClick,
        onClickLabel = contentDescription
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            content()
        }
    }
}

@Composable
private fun RowScope.CompactFeedTab(
    text: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val targetColor = if (selected) {
        AppColor.textPrimary
    } else {
        AppColor.textMuted
    }

    val animTextColor by animateColorAsState(
        targetValue = targetColor,
        animationSpec = tween(160),
        label = "compact_feed_tab_color"
    )

    Box(
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .clickable(
                interactionSource = remember {
                    androidx.compose.foundation.interaction.MutableInteractionSource()
                },
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            fontSize = 12.sp,
            fontWeight = if (selected) {
                FontWeight.SemiBold
            } else {
                FontWeight.Normal
            },
            color = animTextColor
        )
    }
}

@Composable
private fun PostGridSection(
    modifier: Modifier = Modifier,
    refreshToken: Int = 0,
    /** 顶部留白：要让开悬浮的「关注/发现/本地」玻璃条 */
    contentTopPadding: Dp = 88.dp,
    /** 底部留白：要让开导航栏 + 右下角发布按钮 + 手势区 */
    contentBottomPadding: Dp = 128.dp,
    emptyTitle: String = "还没有内容",
    emptySubtitle: String = "",
    emptyActionLabel: String? = null,
    onEmptyAction: (() -> Unit)? = null,
    onPostClick: (PostItem) -> Unit,
    load: suspend () -> List<PostItem>
) {
    var posts by remember { mutableStateOf(listOf<PostItem>()) }
    /** 是否成功加载过至少一次。没成功过就一直转圈，不显示空态 */
    var loadedOnce by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }

    // refreshToken 变化（发布成功后回来）或静默重试都会重新拉取。
    // 失败时【不显示任何报错】：隔 2.5 秒自己再试，服务一回来列表就出现了。
    LaunchedEffect(refreshToken, attempt) {
        val result = runCatching { load() }
        result.onSuccess {
            posts = it
            loadedOnce = true
        }
        if (result.isFailure) {
            delay(2500)
            attempt += 1
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        when {
            // 还没成功过 —— 无论是首次加载还是后台没起，都只转圈
            !loadedOnce -> ConnectingState(modifier = Modifier.align(Alignment.Center))

            posts.isEmpty() -> EmptyState(
                title = emptyTitle,
                subtitle = emptySubtitle,
                actionLabel = emptyActionLabel,
                onAction = onEmptyAction ?: { attempt += 1 },
                modifier = Modifier.align(Alignment.Center)
            )

            else -> LazyVerticalStaggeredGrid(
                columns = StaggeredGridCells.Fixed(2),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = Space.m,
                    end = Space.m,
                    top = contentTopPadding,
                    bottom = contentBottomPadding
                ),
                horizontalArrangement = Arrangement.spacedBy(Space.s),
                verticalItemSpacing = Space.s
            ) {
                items(items = posts, key = { it.id }) { post ->
                    FeedPostCard(post = post, onClick = { onPostClick(post) })
                }
            }
        }
    }
}

@Composable
private fun DiscoverFeed(
    modifier: Modifier = Modifier,
    refreshToken: Int = 0,
    contentTopPadding: Dp = 88.dp,
    contentBottomPadding: Dp = 128.dp,
    onPostClick: (PostItem) -> Unit,
    onCreatePost: () -> Unit = {}
) {
    PostGridSection(
        modifier = modifier,
        refreshToken = refreshToken,
        contentTopPadding = contentTopPadding,
        contentBottomPadding = contentBottomPadding,
        emptyTitle = "还没有人发布作品",
        emptySubtitle = "做第一个分享的人吧",
        emptyActionLabel = "去发布",
        onEmptyAction = onCreatePost,
        onPostClick = onPostClick,
        load = {
            ApiClient.api.getPosts(
                token = if (UserManager.isLoggedIn) "Bearer ${UserManager.token}" else null
            )
        }
    )
}

@Composable
private fun FollowingFeed(
    modifier: Modifier = Modifier,
    refreshToken: Int = 0,
    contentTopPadding: Dp = 88.dp,
    contentBottomPadding: Dp = 128.dp,
    onPostClick: (PostItem) -> Unit
) {
    if (!UserManager.isLoggedIn) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            EmptyState(
                title = "登录后查看关注动态",
                subtitle = "关注喜欢的摄影师，第一时间看到新作品",
                icon = Icons.Rounded.Person
            )
        }
        return
    }
    PostGridSection(
        modifier = modifier,
        refreshToken = refreshToken,
        contentTopPadding = contentTopPadding,
        contentBottomPadding = contentBottomPadding,
        emptyTitle = "还没有关注动态",
        emptySubtitle = "去「发现」看看，找到想关注的人",
        onPostClick = onPostClick,
        load = { ApiClient.api.getFollowingPosts("Bearer ${UserManager.token}") }
    )
}

@Composable
private fun FeedPostCard(
    post: PostItem,
    onClick: () -> Unit
) {
    var liked by remember(post.id, post.liked) { mutableStateOf(post.liked) }
    var likeCount by remember(post.id, post.like_count) { mutableIntStateOf(post.like_count) }
    var likeBusy by remember(post.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.l))
            .background(AppColor.surface)
            .clickable(onClick = onClick)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(if (post.id % 2L == 0L) 230.dp else 285.dp)
        ) {
            AsyncImage(
                model = ApiClient.resolveImageUrl(post.thumbnail_url.ifBlank { post.image_url }),
                contentDescription = post.description.ifBlank { "作品" },
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(topStart = Radius.l, topEnd = Radius.l))
            )

            // 卡片内直接点赞：不用进详情页，减少一次跳转
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(Space.s)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.52f))
                    .clickable(enabled = !likeBusy) {
                        if (!UserManager.isLoggedIn) return@clickable
                        likeBusy = true
                        scope.launch {
                            try {
                                val res = ApiClient.api.toggleLike(postId = post.id)
                                liked = res.liked
                                likeCount = res.like_count
                            } catch (_: Exception) {
                                // 失败保持原状，不弹 Toast 打断浏览
                            } finally {
                                likeBusy = false
                            }
                        }
                    }
                    .padding(horizontal = Space.s, vertical = Space.xs + 1.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (liked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                        contentDescription = if (liked) "取消点赞" else "点赞",
                        tint = if (liked) AppColor.danger else Color.White,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(Modifier.width(Space.xxs + 1.dp))
                    Text(text = likeCount.toString(), color = Color.White, fontSize = FontSize.caption)
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Space.m, vertical = Space.s + 1.dp)
        ) {
            Text(
                text = post.description.ifBlank { post.ai_caption }.ifBlank { "无题" },
                color = AppColor.textPrimary,
                fontSize = FontSize.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                lineHeight = 21.sp
            )
            Spacer(Modifier.height(Space.s))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AsyncImage(
                    model = ApiClient.resolveImageUrl(post.avatar_url),
                    contentDescription = post.username,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(AppColor.surfaceRaised)
                )
                Spacer(Modifier.width(Space.xs + 3.dp))
                Text(
                    text = post.username,
                    color = AppColor.textMuted,
                    fontSize = FontSize.label,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "评 ${post.comment_count}",
                    color = AppColor.textDisabled,
                    fontSize = FontSize.caption
                )
            }
        }
    }
}

@Composable
private fun LocalFeed(
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var mapPosts by remember { mutableStateOf(listOf<MapPostResponse>()) }
    var loading by remember { mutableStateOf(true) }
    var selectedPost by remember { mutableStateOf<MapPostResponse?>(null) }
    // 视口拉取的并发保护：地图快速拖动时只保留最后一次请求
    var fetchJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    /** 按当前可视区域拉取点位 —— 这是"拖动地图具体查看"的实现入口 */
    suspend fun fetchForBounds(minLat: Double, minLng: Double, maxLat: Double, maxLng: Double) {
        try {
            val result = withContext(Dispatchers.IO) {
                ApiClient.api.getMapPosts(
                    minLat = minLat,
                    maxLat = maxLat,
                    minLng = minLng,
                    maxLng = maxLng,
                    limit = 300
                )
            }
            mapPosts = result
            // 已经选中的点如果不在新视口里，就清掉，避免底部卡片显示看不见的点
            selectedPost = selectedPost?.takeIf { sel ->
                result.any { it.id == sel.id }
            }
        } catch (e: Exception) {
            Toast.makeText(context, "地图数据加载失败：${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(Unit) {
        loading = true
        // 首次加载全国范围（视口回调会紧接着按真实视口刷新一次）
        fetchForBounds(-85.0, -180.0, 85.0, 180.0)
        loading = false
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // 地图区域：完全无外层手势，原生交互
        LocalMap(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.74f),
            posts = mapPosts,
            selectedPost = selectedPost,
            onMarkerClick = { selectedPost = it },
            onBoundsChanged = { minLat, minLng, maxLat, maxLng ->
                fetchJob?.cancel()
                fetchJob = scope.launch {
                    kotlinx.coroutines.delay(320) // 防抖：等地图停稳再请求
                    fetchForBounds(minLat, minLng, maxLat, maxLng)
                }
            }
        )
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = Color.White.copy(alpha = 0.6f)
            )
        }
        // 底部文章Sheet
        selectedPost?.let { post ->
            LocalPostSheet(
                modifier = Modifier
                    .align(Alignment.BottomCenter),
                post = post
            )
        }
    }
}

@Composable
private fun LocalMap(
    modifier: Modifier = Modifier,
    posts: List<MapPostResponse>,
    selectedPost: MapPostResponse?,
    onMarkerClick: (MapPostResponse) -> Unit,
    onBoundsChanged: (Double, Double, Double, Double) -> Unit = { _, _, _, _ -> }
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var mapInitialized by remember { mutableStateOf(false) }
    var aMap by remember { mutableStateOf<AMap?>(null) }

    val mapContainer = remember {
        FrameLayout(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
    }

    // 生命周期绑定
    DisposableEffect(lifecycleOwner) {
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            runCatching {
                when (event) {
                    Lifecycle.Event.ON_RESUME -> mapContainer.getChildAt(0)?.let { (it as MapView).onResume() }
                    Lifecycle.Event.ON_PAUSE -> mapContainer.getChildAt(0)?.let { (it as MapView).onPause() }
                    Lifecycle.Event.ON_DESTROY -> {
                        mapContainer.getChildAt(0)?.let { (it as MapView).onDestroy() }
                    }
                    else -> {}
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
            runCatching {
                mapContainer.getChildAt(0)?.let {
                    (it as MapView).apply {
                        onPause()
                        onDestroy()
                    }
                }
            }
        }
    }

    // 选中点位变化时移动相机
    LaunchedEffect(selectedPost, aMap) {
        val map = aMap ?: return@LaunchedEffect
        val post = selectedPost ?: return@LaunchedEffect
        runCatching {
            if (post.latitude in -90.0..90.0 && post.longitude in -180.0..180.0) {
                map.animateCamera(
                    CameraUpdateFactory.newLatLngZoom(
                        LatLng(post.latitude, post.longitude),
                        12f
                    ),
                    300,
                    null
                )
            }
        }
    }

    // 数据变化时重绘 Marker。
    // 注意：只在首次加载时自动把镜头缩放到全部点位；之后是按视口拉取，
    // 如果每次数据变化都 animateCamera，会和用户拖动互相打断，甚至形成请求死循环。
    var didInitialFit by remember { mutableStateOf(false) }
    LaunchedEffect(posts, aMap, mapInitialized) {
        val map = aMap ?: return@LaunchedEffect
        if (posts.isEmpty()) return@LaunchedEffect
        try {
            map.clear()
            var count = 0
            val bounds = com.amap.api.maps.model.LatLngBounds.Builder()
            posts.forEach { post ->
                if (post.latitude != 0.0 && post.longitude != 0.0 && post.latitude in -90.0..90.0 && post.longitude in -180.0..180.0) {
                    val pos = LatLng(post.latitude, post.longitude)
                    // TODO(缩略图 Marker): 目前用统一色标，后续可换成点位缩略图
                    //   BitmapDescriptorFactory.fromBitmap(圆形裁切的 48dp 缩略图)
                    val marker = map.addMarker(
                        MarkerOptions()
                            .position(pos)
                            .icon(
                                com.amap.api.maps.model.BitmapDescriptorFactory
                                    .defaultMarker(com.amap.api.maps.model.BitmapDescriptorFactory.HUE_AZURE)
                            )
                            .title(post.location_name.ifBlank { post.description })
                    )
                    marker?.`object` = post
                    bounds.include(pos)
                    count++
                }
            }
            if (count > 0 && !didInitialFit) {
                didInitialFit = true
                try {
                    map.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds.build(), 80))
                } catch (_: Exception) {
                    val first = posts.firstOrNull { it.latitude != 0.0 }
                    if (first != null) map.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(first.latitude, first.longitude), 5f))
                }
            }
            map.setOnMarkerClickListener { marker ->
                val post = marker.`object` as? MapPostResponse
                post?.let { onMarkerClick(it) }
                true
            }
        } catch (e: Exception) {
            Log.e("LocalMap", "添加标记点失败", e)
        }
    }

    AndroidView(
        modifier = modifier,
        factory = {
            val mapView = MapView(context).apply {
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
                onCreate(Bundle())
                onResume()
            }
            mapContainer.addView(mapView)
            val map = mapView.map
            map.mapType = AMap.MAP_TYPE_NORMAL

            // ===== 关键：拖动/缩放地图结束后，按新的可视范围拉取点位 =====
            // 旧实现只在地图初始化时拉一次全表，拖动地图什么都不会发生。
            map.setOnCameraChangeListener(object : AMap.OnCameraChangeListener {
                override fun onCameraChange(position: com.amap.api.maps.model.CameraPosition?) {
                    // 拖动过程中不请求，等停稳
                }

                override fun onCameraChangeFinish(position: com.amap.api.maps.model.CameraPosition?) {
                    try {
                        val region = map.projection.visibleRegion
                        val latLngBounds: com.amap.api.maps.model.LatLngBounds = region.latLngBounds
                        onBoundsChanged(
                            latLngBounds.southwest.latitude,
                            latLngBounds.southwest.longitude,
                            latLngBounds.northeast.latitude,
                            latLngBounds.northeast.longitude
                        )
                    } catch (e: Exception) {
                        Log.w("LocalMap", "获取可视区域失败", e)
                    }
                }
            })

            aMap = map
            mapContainer
        },
        update = {
            val map = aMap ?: return@AndroidView
            if (!mapInitialized) {
                map.uiSettings.apply {
                    isZoomControlsEnabled = false
                    isScaleControlsEnabled = false
                    isZoomGesturesEnabled = true
                    isScrollGesturesEnabled = true
                }
                mapInitialized = true
            }
        }
    )
}

@Composable
private fun LocalPostSheet(
    modifier: Modifier,
    post: MapPostResponse
) {
    var expanded by remember {
        mutableStateOf(false)
    }

    val height by animateDpAsState(
        if (expanded)
            650.dp
        else
            260.dp
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(
                RoundedCornerShape(
                    topStart = 28.dp,
                    topEnd = 28.dp
                )
            )
            .background(
                Color(0xff111111)
            )
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragEnd = {},
                    onVerticalDrag = { _, dragAmount ->
                        if (dragAmount < -30) {
                            expanded = true
                        }
                        if (dragAmount > 30) {
                            expanded = false
                        }
                    }
                )
            }
            .padding(18.dp)
    ) {
        // 内部UI保持不变
        Box(
            Modifier
                .width(40.dp)
                .height(4.dp)
                .background(Color.Gray, RoundedCornerShape(4.dp))
                .align(Alignment.CenterHorizontally)
        )
        Spacer(Modifier.height(15.dp))
        Text(
            post.location_name.ifBlank { post.description },
            color = Color.White,
            fontSize = 20.sp
        )
        Spacer(Modifier.height(10.dp))
        Row {
            Box(
                Modifier
                    .size(35.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.12f))
            )
            Spacer(Modifier.width(10.dp))
            Text(post.username, color = Color.White)
        }
        Spacer(Modifier.height(20.dp))
        AsyncImage(
            model = ApiClient.resolveImageUrl(post.thumbnail_url),
            contentDescription = null,
            modifier = Modifier
                .fillMaxWidth()
                .height(if (expanded) 300.dp else 120.dp)
                .clip(RoundedCornerShape(15.dp)),
            contentScale = ContentScale.Crop
        )
        if (expanded) {
            Spacer(Modifier.height(15.dp))
            Text(
                post.description,
                color = Color.White.copy(.75f),
                fontSize = 15.sp
            )
        }
    }
}

@Composable
internal fun FeedSearchScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    var searchType by rememberSaveable { mutableStateOf("综合") }
    var history by rememberSaveable { mutableStateOf(listOf("风景", "人像", "城市")) }
    val hotSearches = listOf("雪山", "海边", "夜景", "街头纪实", "森林", "日出")
    val searchTypes = listOf("综合", "用户", "地点")
    var searchResults by remember { mutableStateOf(listOf<PostItem>()) }
    var searchLoading by remember { mutableStateOf(false) }
    LaunchedEffect(query) {
        if (query.isBlank()) {
            searchResults = emptyList()
            searchLoading = false
            return@LaunchedEffect
        }
        searchLoading = true
        try {
            searchResults = withContext(Dispatchers.IO) {
                ApiClient.api.searchPosts(query)
            }
        } catch (e: Exception) {
            Toast.makeText(context, "搜索失败：${e.message}", Toast.LENGTH_SHORT).show()
        } finally {
            searchLoading = false
        }
    }
    Column(
        modifier = Modifier.fillMaxSize().background(Color(0xFF050505)).statusBarsPadding()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Rounded.ArrowBack, contentDescription = "返回", tint = Color.White)
            }
            Spacer(modifier = Modifier.width(4.dp))
            TextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.weight(1f).height(52.dp),
                singleLine = true,
                placeholder = { Text("搜索内容、用户、地点", color = Color.White.copy(alpha = 0.38f)) },
                leadingIcon = { Icon(Icons.Rounded.Search, null, tint = Color.White.copy(alpha = 0.5f)) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Rounded.Close, null, tint = Color.White.copy(alpha = 0.55f))
                        }
                    }
                },
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.White.copy(alpha = 0.08f),
                    unfocusedContainerColor = Color.White.copy(alpha = 0.06f),
                    disabledContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    cursorColor = Color.White,
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White
                ),
                shape = RoundedCornerShape(26.dp)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            searchTypes.forEach { type ->
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (searchType == type) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.045f))
                        .clickable { searchType = type }
                        .padding(horizontal = 18.dp, vertical = 9.dp)
                ) {
                    Text(
                        text = type,
                        color = if (searchType == type) Color.White else Color.White.copy(alpha = 0.48f),
                        fontSize = 13.sp,
                        fontWeight = if (searchType == type) FontWeight.SemiBold else FontWeight.Normal
                    )
                }
            }
        }
        if (query.isBlank()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 30.dp)
            ) {
                item {
                    Text("热搜", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(modifier = Modifier.height(14.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(hotSearches.size) { idx ->
                            val item = hotSearches[idx]
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(Color.White.copy(alpha = 0.06f))
                                    .clickable {
                                        query = item
                                        history = (listOf(item) + history.filter { it != item }).take(8)
                                    }
                                    .padding(horizontal = 14.dp, vertical = 9.dp)
                            ) {
                                Text("#$item", color = Color.White.copy(alpha = 0.72f), fontSize = 13.sp)
                            }
                        }
                    }
                }
                item {
                    Spacer(modifier = Modifier.height(32.dp))
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("搜索历史", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        if (history.isNotEmpty()) {
                            Text("清空", color = Color.White.copy(alpha = 0.4f), fontSize = 12.sp, modifier = Modifier.clickable { history = emptyList() })
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }
                items(history.size) { idx ->
                    val item = history[idx]
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { query = item }.padding(vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.History, null, tint = Color.White.copy(alpha = 0.35f), modifier = Modifier.size(19.dp))
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(item, color = Color.White.copy(alpha = 0.68f), fontSize = 14.sp, modifier = Modifier.weight(1f))
                        IconButton(onClick = { history = history.filter { it != item } }) {
                            Icon(Icons.Rounded.DeleteOutline, null, tint = Color.White.copy(alpha = 0.3f), modifier = Modifier.size(19.dp))
                        }
                    }
                }
            }
        } else {
            LazyVerticalStaggeredGrid(
                columns = StaggeredGridCells.Fixed(2),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 14.dp, bottom = 30.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalItemSpacing = 10.dp
            ) {
                if (searchLoading) {
                    item {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(top = 40.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = Color.White.copy(alpha = 0.6f))
                        }
                    }
                } else if (searchType == "综合") {
                    items(searchResults, key = { "search_${it.id}" }) { post ->
                        FeedPostCard(post, onClick = {})
                    }
                } else if (searchType == "用户") {
                    items(searchResults.distinctBy { it.username }.filter { it.username.contains(query, ignoreCase = true) }, key = { "user_${it.id}" }) { post ->
                        SearchUserCard(post)
                    }
                } else {
                    items(searchResults.map { it.location_name }.filter { it.contains(query, ignoreCase = true) }.distinct()) { place ->
                        SearchPlaceCard(place)
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchUserCard(post: PostItem) {
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.White.copy(alpha = 0.05f)).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(
            model = ApiClient.resolveImageUrl(post.avatar_url),
            contentDescription = post.username,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(48.dp).clip(CircleShape)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(post.username, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text("@${post.username.lowercase()}", color = Color.White.copy(alpha = 0.4f), fontSize = 11.sp)
        }
    }
}

@Composable
private fun SearchPlaceCard(place: String) {
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.White.copy(alpha = 0.05f)).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.size(44.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.08f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.Place, null, tint = Color.White.copy(alpha = 0.7f))
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column {
            Text(place, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text("地点", color = Color.White.copy(alpha = 0.4f), fontSize = 11.sp)
        }
    }
}

@Composable
internal fun FeedAiScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by rememberSaveable { mutableStateOf("") }
    var messages by rememberSaveable { mutableStateOf(listOf("欢迎使用Negative Space AI", "你可以描述想要生成的图片风格、场景")) }
    var sending by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier.fillMaxSize().background(Color(0xFF050505)).statusBarsPadding()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Rounded.ArrowBack, contentDescription = "返回", tint = Color.White)
            }
            Column(modifier = Modifier.padding(start = 4.dp)) {
                Text("AI创作", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Text("NEGATIVE SPACE AI", color = Color.White.copy(alpha = 0.38f), fontSize = 9.sp)
            }
        }
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(messages.size) { index ->
                val text = messages[index]
                val isUser = index >= 2 && index % 2 == 0
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
                ) {
                    Box(
                        modifier = Modifier
                            .widthIn(max = 300.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(if (isUser) Color.White.copy(alpha = 0.13f) else Color.White.copy(alpha = 0.055f))
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        Text(
                            text = text,
                            color = if (isUser) Color.White.copy(alpha = 0.9f) else Color.White.copy(alpha = 0.72f),
                            fontSize = 14.sp,
                            lineHeight = 21.sp
                        )
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextField(
                value = message,
                onValueChange = { message = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                placeholder = { Text("输入AI提示词", color = Color.White.copy(alpha = 0.35f)) },
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.White.copy(alpha = 0.07f),
                    unfocusedContainerColor = Color.White.copy(alpha = 0.055f),
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    cursorColor = Color.White,
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White
                ),
                shape = RoundedCornerShape(25.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            IconButton(
                onClick = {
                    val t = message.trim()
                    if (t.isNotEmpty() && !sending) {
                        messages = messages + t
                        message = ""
                        if (!UserManager.isLoggedIn) {
                            messages = messages + "请先登录后再使用AI助手"
                            Toast.makeText(context, "请先登录", Toast.LENGTH_SHORT).show()
                        } else {
                            sending = true
                            scope.launch {
                                try {
                                    val resp = withContext(Dispatchers.IO) {
                                        ApiClient.api.chatWithAi(
                                            "Bearer ${UserManager.token}",
                                            AiChatRequest(message = t)
                                        )
                                    }
                                    messages = messages + resp.reply.ifBlank { "（AI暂无回复）" }
                                } catch (e: Exception) {
                                    messages = messages + "AI回复失败：${e.message}"
                                    Toast.makeText(context, "AI回复失败：${e.message}", Toast.LENGTH_SHORT).show()
                                } finally {
                                    sending = false
                                }
                            }
                        }
                    }
                },
                enabled = !sending,
                modifier = Modifier.size(50.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f))
            ) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = "发送", tint = Color.White)
            }
        }
    }
}
