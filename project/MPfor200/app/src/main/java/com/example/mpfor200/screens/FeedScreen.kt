package com.example.mpfor200.screens
import android.app.Application
import android.content.Context
import android.content.Intent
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.lazy.items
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
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import com.amap.api.maps.TextureMapView
import com.amap.api.maps.model.LatLng
import com.amap.api.maps.model.Marker
import com.amap.api.maps.model.MarkerOptions
import kotlin.math.abs
import kotlin.math.roundToInt
import android.widget.Toast
import androidx.compose.material3.CircularProgressIndicator
import com.example.mpfor200.pages.AiAssistantPanel
import com.example.mpfor200.ui.glass.LiquidGlassBox
import com.example.mpfor200.ui.glass.LiquidGlassSurface
import com.example.mpfor200.ui.theme.GlassRole
import com.example.mpfor200.server.AiChatRequest
import com.example.mpfor200.server.ApiClient
import com.example.mpfor200.server.MapPostResponse
import com.example.mpfor200.server.PostItem
import com.example.mpfor200.tools.LocationHelper
import com.example.mpfor200.tools.PostInteractions
import com.example.mpfor200.tools.UserManager
import com.example.mpfor200.ui.components.ConnectingState
import com.example.mpfor200.ui.components.EmptyState
import com.example.mpfor200.ui.components.LineMapMark
import com.example.mpfor200.tools.FollowManager
import com.example.mpfor200.tools.FavoriteManager
import com.example.mpfor200.LoginActivity
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.FontSize
import com.example.mpfor200.ui.theme.Motion
import com.example.mpfor200.ui.theme.Radius
import com.example.mpfor200.ui.theme.Space
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.catalog.components.LiquidBottomTab
import com.kyant.backdrop.catalog.components.LiquidBottomTabs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import retrofit2.HttpException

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

/** 每页条数。后端 limit 上限 100，这里取 12：既能让分页快点触发，也不至于频繁请求 */
private const val PAGE_SIZE = 12

private enum class FeedInteraction(val label: String) {
    LIKE("点赞"),
    FAVORITE("收藏")
}

// 生命周期跟着列表走。LazyColumn 回收卡片时，已确认的状态和进行中的请求都还在。
private class FeedInteractionState(
    private val context: Context,
    private val scope: CoroutineScope,
    private val token: String
) {
    private val changes = mutableStateMapOf<Long, PostInteractions.Delta>()
    private val pending = mutableStateMapOf<Pair<Long, FeedInteraction>, Unit>()

    fun display(post: PostItem): PostItem {
        val change = changes[post.id] ?: return post
        return post.copy(
            liked = change.liked ?: post.liked,
            like_count = change.likeCount ?: post.like_count,
            favorited = change.favorited ?: post.favorited,
            comment_count = change.commentCount ?: post.comment_count
        )
    }

    fun accept(change: PostInteractions.Delta) {
        if (token != UserManager.token) return
        val previous = changes[change.postId]
        changes[change.postId] = change.copy(
            liked = change.liked ?: previous?.liked,
            likeCount = change.likeCount ?: previous?.likeCount,
            favorited = change.favorited ?: previous?.favorited,
            commentCount = change.commentCount ?: previous?.commentCount
        )
    }

    fun snapshot() = changes.toMap()

    fun reconcile(posts: List<PostItem>, beforeRequest: Map<Long, PostInteractions.Delta>) {
        // 列表响应覆盖发起请求前的旧变更，保留等待列表响应时刚确认的数据。
        for (post in posts) {
            val previous = beforeRequest[post.id] ?: continue
            if (changes[post.id] === previous) changes.remove(post.id)
        }
    }

    fun isPending(postId: Long, interaction: FeedInteraction) = pending.containsKey(postId to interaction)

    fun toggle(postId: Long, interaction: FeedInteraction) {
        if (token != UserManager.token) return
        if (token.isBlank()) {
            context.startActivity(Intent(context, LoginActivity::class.java))
            return
        }
        val key = postId to interaction
        if (pending.containsKey(key)) return
        pending[key] = Unit
        scope.launch {
            try {
                val authorization = "Bearer $token"
                val change = when (interaction) {
                    FeedInteraction.LIKE -> ApiClient.api.toggleLike(authorization, postId).let {
                        PostInteractions.Delta(postId, liked = it.liked, likeCount = it.like_count)
                    }
                    FeedInteraction.FAVORITE -> ApiClient.api.toggleFavorite(authorization, postId).let {
                        PostInteractions.Delta(postId, favorited = it.favorited)
                    }
                }
                if (token == UserManager.token) {
                    change.favorited?.let { FavoriteManager.update(postId, it) }
                    accept(change)
                    PostInteractions.publish(change)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (token == UserManager.token) {
                    val status = (e as? HttpException)?.code()
                    val message = when (status) {
                        401 -> "登录已过期，请重新登录"
                        404 -> "这条作品已不可用"
                        else -> "${interaction.label}失败，请稍后重试"
                    }
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                    if (status == 401) {
                        UserManager.logout(context)
                        context.startActivity(Intent(context, LoginActivity::class.java))
                    }
                }
            } finally {
                pending.remove(key)
            }
        }
    }
}

@Composable
private fun rememberFeedInteractions(token: String): FeedInteractionState {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state = remember(context, scope, token) { FeedInteractionState(context, scope, token) }
    LaunchedEffect(state) {
        PostInteractions.events.collect(state::accept)
    }
    return state
}

@Composable
fun FeedScreen(
    innerPadding: PaddingValues,
    navCompact: Boolean = false,
    onOpenPost: (Int) -> Unit = {},
    onOpenAi: () -> Unit = {}, // 保留参数，上层调用不变，但按钮不再触发跳转
    onOpenSearch: () -> Unit = {},
    onCreatePost: () -> Unit = {},
    /** 外部刷新信号：发布成功后 AppNavigation 自增，用来让取消的列表重新拉取 */
    externalRefreshToken: Int = 0,
    /** 悬浮面板打开时通知外层把底部导航栏淡出（否则导航栏会盖在面板上） */
    onOverlayVisibilityChanged: (Boolean) -> Unit = {},
    /** 进入/离开本地页时通知外层，让底部导航上下退出/进入 */
    onLocalModeChanged: (Boolean) -> Unit = {}
) {
    var selectedSection by rememberSaveable { mutableStateOf(FeedSection.DISCOVER) }

    // 从首页卡片的地址点进来时，记住要定位的那条作品，交给本地地图消费
    var mapFocusPostId by remember { mutableStateOf<Long?>(null) }
    var showAiAssistant by rememberSaveable { mutableStateOf(false) }
    val saveableStateHolder = rememberSaveableStateHolder()
    // 顶栏固定离屏幕顶部 44dp：不跟随滚动/insets 变化，避免上下跳
    val topInset = 44.dp
    val bottomInset = innerPadding.calculateBottomPadding()
    // 本地页地图单独一层：地图上的玻璃按钮/卡片都从这层采样，才有地图折射
    val localBackdrop = rememberLayerBackdrop()
    val refreshToken = externalRefreshToken

    // 顶栏高度：状态栏留白 + 图标行（关注/发现/本地 胶囊已去掉）
    val barHeight = TopBarRowHeight + Space.xs
    val gridTopPadding = topInset + barHeight + Space.m
    // 底部要让开：导航栏（bottomInset）+ 悬浮发布按钮（52dp）+ 手势区余量
    val gridBottomPadding = bottomInset + 76.dp

    // 悬浮面板打开时，让外层把底部导航栏一起淡出
    LaunchedEffect(showAiAssistant) {
        onOverlayVisibilityChanged(showAiAssistant)
    }

    LaunchedEffect(selectedSection) {
        onLocalModeChanged(selectedSection == FeedSection.LOCAL)
    }
    DisposableEffect(Unit) {
        onDispose { onLocalModeChanged(false) }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColor.background)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (selectedSection == FeedSection.LOCAL) {
                // 本地页直接全屏渲染，不进 AnimatedContent 的 padding/转场：
                // 否则 MapView 会在过渡期间按中间尺寸测量，之后不再重新布局。
                LocalFeed(
                    modifier = Modifier.fillMaxSize(),
                    backdrop = localBackdrop,
                    focusPostId = mapFocusPostId,
                    onFocusConsumed = { mapFocusPostId = null }
                )
            } else {
            AnimatedContent(
                targetState = selectedSection,
                transitionSpec = {
                    (fadeIn() + slideInHorizontally { it / 8 }) togetherWith
                            (fadeOut() + slideOutHorizontally { -it / 8 })
                },
                label = "feed_section_transition",
                modifier = Modifier
                    .fillMaxSize()
                    // 顶部留白只由列表的 contentPadding 负责（gridTopPadding），
                    // 这里再加一次 topInset 会让第一张卡片离顶栏多空出 47dp
                    .padding(bottom = 18.dp)
            ) { section ->
                saveableStateHolder.SaveableStateProvider(key = "feed_${section.name}") {
                    when (section) {
                        FeedSection.FOLLOWING -> FollowingFeed(
                            modifier = Modifier.fillMaxSize(),
                            refreshToken = refreshToken,
                            contentTopPadding = gridTopPadding,
                            contentBottomPadding = gridBottomPadding,
                            onPostClick = { post -> onOpenPost(post.id.toInt()) },
                            onOpenMap = { post ->
                                mapFocusPostId = post.id
                                selectedSection = FeedSection.LOCAL
                            }
                        )
                        FeedSection.DISCOVER -> DiscoverFeed(
                            modifier = Modifier.fillMaxSize(),
                            refreshToken = refreshToken,
                            contentTopPadding = gridTopPadding,
                            contentBottomPadding = gridBottomPadding,
                            onPostClick = { post -> onOpenPost(post.id.toInt()) },
                            onOpenMap = { post ->
                                mapFocusPostId = post.id
                                selectedSection = FeedSection.LOCAL
                            },
                            onCreatePost = onCreatePost
                        )
                        FeedSection.LOCAL -> Unit
                    }
                }
            }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .zIndex(6f)
            ) {
                CompactFeedTopBar(
                    hidden = navCompact,
                    statusInset = topInset,
                    // 左侧「导航」图标：暂无抽屉，沿用原来的悬浮 AI 面板入口，避免变成死按钮
                    onMenuClick = { showAiAssistant = true },
                    onSearchClick = onOpenSearch,
                    // 中线地图点击：切到「本地」地图页。顶部胶囊去掉后，这是进地图的入口
                    onMapClick = { selectedSection = FeedSection.LOCAL }
                )
            }
        }

        // 发布入口已移到下方导航条最右侧（navigation/NavOverlay 里的 PostEntryButton）：
        // 收起态是独立圆形按钮，下滑时展开成圆角矩形文字按钮，所以页面里不再放悬浮 FAB。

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

/** 顶栏第一行（菜单 / 线条地图 / 搜索）的高度 */
private val TopBarRowHeight = 58.dp

/** 分区胶囊所在行的高度 */
private val SectionCapsuleHeight = 38.dp

/**
 * 顶栏：纯色实心条 + 底部投影。左菜单 / 中线地图 / 右搜索。
 *
 * 上滑（内容往上滚、正在往下看）整条向上收起，下滑时重新落下。
 * 中线地图是静态绘制，点击切到「本地」地图页。
 */
@Composable
private fun CompactFeedTopBar(
    hidden: Boolean,
    statusInset: Dp,
    onMenuClick: () -> Unit,
    onSearchClick: () -> Unit,
    onMapClick: () -> Unit
) {
    val dark = AppColor.isDark
    val spec = spring<Dp>(dampingRatio = 0.9f, stiffness = 260f)

    // 关注/发现/本地 那一条已经去掉，顶栏只剩一行图标
    val totalHeight = TopBarRowHeight + Space.xs + statusInset
    // 位移用软弹簧（滑下来的过程有惯性），透明度用更长的缓动（逐渐显现，不是"啪"地出现）
    val shift by animateDpAsState(if (hidden) -totalHeight else 0.dp, spec, label = "top_shift")
    val reveal by animateFloatAsState(
        if (hidden) 0f else 1f,
        tween(durationMillis = 420, easing = FastOutSlowInEasing),
        label = "top_reveal"
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(totalHeight)
            .graphicsLayer {
                translationY = shift.toPx()
                alpha = reveal
            }
    ) {
        // 不透明实色：滚动的内容从条下面穿过去被整块挡住
        val barColor = if (dark) Color(0xFF121216) else Color.White
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(barColor)
        )

        // 底部投影：紧贴条的下边缘向下渐隐。
        // 不用 Modifier.shadow —— 直角边缘上 Compose 的 elevation 阴影只有 4 级灰差，
        // 实机上几乎看不出来；渐变带能精确控制浓度和长度。
        val shadowHeight = 12.dp
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(shadowHeight)
                .offset(y = shadowHeight)
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = if (dark) 0.60f else 0.16f),
                        0.5f to Color.Black.copy(alpha = if (dark) 0.20f else 0.05f),
                        1f to Color.Transparent
                    )
                )
        )

        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(TopBarRowHeight)
                    .padding(horizontal = 12.dp)
            ) {
                BarIcon(
                    icon = Icons.Rounded.Menu,
                    description = "导航",
                    onClick = onMenuClick,
                    modifier = Modifier.align(Alignment.CenterStart)
                )

                // 中线地图：细线勾勒，静态；点击预留给地图页
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(width = 118.dp, height = 34.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (dark) Color.White.copy(alpha = 0.06f)
                            else Color.Black.copy(alpha = 0.04f)
                        )
                        .border(
                            width = 0.8.dp,
                            color = if (dark) Color.White.copy(alpha = 0.16f)
                            else Color.Black.copy(alpha = 0.08f),
                            shape = RoundedCornerShape(12.dp)
                        )
                        .clickable(onClick = onMapClick)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    LineMapMark(modifier = Modifier.fillMaxSize())
                }

                BarIcon(
                    icon = Icons.Rounded.Search,
                    description = "搜索",
                    onClick = onSearchClick,
                    modifier = Modifier.align(Alignment.CenterEnd)
                )
            }
        }
    }
}

/** 顶栏两侧的图标按钮：视觉 40dp，触控区补到 48dp；底已经是玻璃，不再叠一层 */
@Composable
private fun BarIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .size(40.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = AppColor.textPrimary,
            modifier = Modifier.size(21.dp)
        )
    }
}

@Composable
private fun GlassIconButton(
    backdrop: LayerBackdrop,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    contentDescription: String? = null,
    content: @Composable () -> Unit
) {
    // 液态玻璃小按钮：视觉尺寸由调用方给，触控区强制补足到 Material 3 的 48dp
    LiquidGlassSurface(
        backdrop = backdrop,
        shape = CircleShape,
        tint = if (AppColor.isDark) Color(0xFF121214).copy(alpha = 0.52f) else Color.White.copy(alpha = 0.34f),
        pressScale = 1.10f,
        lensRefraction = 6.dp,
        lensAmount = 12.dp,
        shadowElevation = 6.dp,
        modifier = modifier.minimumInteractiveComponentSize(),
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
    pressProgress: Float,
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
            modifier = Modifier.graphicsLayer {
                if (selected) {
                    val s = 1f + 0.12f * pressProgress
                    scaleX = s
                    scaleY = s
                }
            },
            fontSize = 12.sp,
            fontWeight = if (selected) {
                FontWeight.SemiBold
            } else {
                FontWeight.Normal
            },
            color = animTextColor,
            style = TextStyle(
                shadow = Shadow(
                    color = if (AppColor.isDark) Color.Black.copy(alpha = 0.8f) else Color.White.copy(alpha = 0.8f),
                    offset = Offset.Zero,
                    blurRadius = 5f
                )
            )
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
    onOpenMap: (PostItem) -> Unit = {},
    /** 分页拉取：page 从 1 开始，返回空或不足一页即视为到底 */
    load: suspend (page: Int) -> List<PostItem>
) {
    val token = UserManager.token
    val interactions = rememberFeedInteractions(token)
    var posts by remember(token) { mutableStateOf(listOf<PostItem>()) }
    /** 是否成功加载过至少一次。没成功过就一直转圈，不显示空态 */
    var loadedOnce by remember(token) { mutableStateOf(false) }
    var attempt by remember(token) { mutableIntStateOf(0) }

    // ---- 分页状态 ----
    var nextPage by remember(token) { mutableIntStateOf(2) }     // 第 1 页由首屏加载负责
    var endReached by remember(token) { mutableStateOf(false) }  // 已经到底
    var loadingMore by remember(token) { mutableStateOf(false) }
    val listState = rememberLazyListState()

    suspend fun loadMore() {
        if (loadingMore || endReached || !loadedOnce) return
        loadingMore = true
        try {
            val beforeRequest = interactions.snapshot()
            val more = load(nextPage)
            if (more.isEmpty()) {
                endReached = true          // 空页 = 到底
            } else {
                // 去重：并发点赞/发布可能导致同一条出现在两页交界
                val existing = posts.map { it.id }.toSet()
                val fresh = more.filterNot { it.id in existing }
                interactions.reconcile(fresh, beforeRequest)
                posts = posts + fresh
                nextPage += 1
                if (more.size < PAGE_SIZE) endReached = true
            }
        } catch (_: Exception) {
            // 失败不清空已有内容，下次滑到底再试
        } finally {
            loadingMore = false
        }
    }

    // 登录身份变化后重新拉取点赞和收藏标记。
    // refreshToken 变化（发布成功后回来）或静默重试也会重新拉取第一页。
    // 失败时【不显示任何报错】：隔 2.5 秒自己再试，服务一回来列表就出现了。
    LaunchedEffect(refreshToken, attempt, token) {
        val beforeRequest = interactions.snapshot()
        val result = runCatching { load(1) }
        result.onSuccess {
            interactions.reconcile(it, beforeRequest)
            posts = it
            loadedOnce = true
            nextPage = 2
            endReached = it.size < PAGE_SIZE
        }
        if (result.isFailure) {
            delay(2500)
            attempt += 1
        }
    }

    // 滑到接近底部就自动续拉；底部会先显示「向上滑，继续加载」的提示条
    val shouldLoadMore by remember(token) {
        derivedStateOf {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            posts.isNotEmpty() && last >= posts.size - 2
        }
    }
    LaunchedEffect(shouldLoadMore, posts.size, token) {
        if (shouldLoadMore) loadMore()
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

            else -> LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = Space.m,
                    end = Space.m,
                    top = contentTopPadding,
                    bottom = contentBottomPadding
                ),
                verticalArrangement = Arrangement.spacedBy(Space.m)
            ) {
                items(posts, key = { it.id }) { post ->
                    FeedPostCard(
                        post = post,
                        interactions = interactions,
                        onClick = { onPostClick(post) },
                        onOpenMap = onOpenMap
                    )
                }
                item(key = "footer") {
                    LoadMoreFooter(
                        loading = loadingMore,
                        endReached = endReached,
                        onRetry = { attempt += 1 }
                    )
                }
            }
        }
    }
}

/**
 * 列表底部提示条。
 *
 * 三种状态：正在加载 / 已到底 / 还能继续（提示「向上滑，继续加载」）。
 * 滑到接近底部会自动触发加载，提示条同时存在，让用户知道「下面还有」。
 */
@Composable
private fun LoadMoreFooter(
    loading: Boolean,
    endReached: Boolean,
    onRetry: () -> Unit
) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(vertical = Space.l),
        contentAlignment = Alignment.Center
    ) {
        when {
            loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = AppColor.textSecondary
                )
                Spacer(Modifier.width(Space.s))
                Text("正在加载…", color = AppColor.textMuted, fontSize = FontSize.caption)
            }

            endReached -> Text(
                "没有更多了",
                color = AppColor.textMuted.copy(alpha = 0.6f),
                fontSize = FontSize.caption
            )

            else -> Text(
                "向上滑，继续加载",
                color = AppColor.textSecondary,
                fontSize = FontSize.caption,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable { onRetry() }
                    .padding(horizontal = Space.m, vertical = Space.xs)
            )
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
    onOpenMap: (PostItem) -> Unit = {},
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
        onOpenMap = onOpenMap,
        load = { it ->
            ApiClient.api.getPosts(
                token = if (UserManager.isLoggedIn) "Bearer ${UserManager.token}" else null,
                page = it,
                limit = PAGE_SIZE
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
    onPostClick: (PostItem) -> Unit,
    onOpenMap: (PostItem) -> Unit = {}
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
        onOpenMap = onOpenMap,
        load = { page -> ApiClient.api.getFollowingPosts("Bearer ${UserManager.token}", page = page, limit = PAGE_SIZE) }
    )
}

/**
 * 社区流卡片：头像+关注徽标 / 用户名+发布时间 / 定位 · 文案 · 露边轮播 · 四项交互。
 *
 * 交互：
 *   · 图片：右侧露出下一张，横滑翻页；点图进全屏看图（缩放/下滑退出）；
 *   · 卡片其余区域（含评论图标）：进帖子详情；
 *   · 点赞 / 收藏：走接口并回写本地状态，未登录先跳登录；
 *   · 关注徽标：已关注则不显示，点击走 FollowManager；
 *   · 转发：暂无接口，只展示图标（预留）；
 *   · 右上角定位图标：预留跳转地图，暂不响应。
 */
@Composable
private fun FeedPostCard(
    post: PostItem,
    interactions: FeedInteractionState,
    onClick: () -> Unit,
    onOpenMap: (PostItem) -> Unit = {}
) {
    val displayed = interactions.display(post)
    var followed by remember(post.id, post.followed) {
        mutableStateOf(post.followed || FollowManager.isFollowed(post.user_id))
    }
    var followBusy by remember(post.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    // 多图：后端按顺序返回 images（1~9 张），单图老数据兜底成 [image_url]
    val images = remember(post.id, post.images, post.image_url, post.thumbnail_url) {
        post.images.filter { it.isNotBlank() }
            .ifEmpty { listOf(post.image_url.ifBlank { post.thumbnail_url }) }
    }
    val pagerState = rememberPagerState(pageCount = { images.size })
    val dark = AppColor.isDark
    // 只有一张图就铺满；多图才留出右侧的露边，否则单图右边会空一条
    val peekPadding = if (images.size > 1) 48.dp else 0.dp

    /** 没登录时统一走登录页：点赞/收藏/关注都依赖 token，静默失败最难排查 */
    fun requireLogin(): Boolean {
        if (UserManager.isLoggedIn) return true
        context.startActivity(Intent(context, LoginActivity::class.java))
        return false
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.l))
            .background(AppColor.surface)
            // 点卡片空白处进详情；图片、头像徽标、交互图标各自消费自己的点击
            .clickable(onClick = onClick)
    ) {
        // ---------- 头部 ----------
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = Space.m, end = Space.s, top = Space.s, bottom = Space.s),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 头像 + 关注徽标（已关注不显示加号）
            Box {
                AsyncImage(
                    model = ApiClient.resolveImageUrl(post.avatar_url),
                    contentDescription = post.username,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(AppColor.surfaceRaised)
                )
                if (!followed && post.user_id != UserManager.userId) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .offset(x = 3.dp, y = 3.dp)
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(AppColor.accent)
                            .border(1.5.dp, AppColor.surface, CircleShape)
                            .clickable(enabled = !followBusy) {
                                if (!requireLogin()) return@clickable
                                followBusy = true
                                scope.launch {
                                    followed = FollowManager.toggle(post.user_id)
                                    followBusy = false
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "关注 ${post.username}",
                            tint = Color.White,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.width(Space.s))

            Column(Modifier.weight(1f)) {
                Text(
                    text = post.username.ifBlank { "匿名用户" },
                    color = AppColor.textPrimary,
                    fontSize = FontSize.label,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = rememberRelativeTime(post.created_at),
                    color = AppColor.textMuted,
                    fontSize = FontSize.caption,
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

        // ---------- 文案（按需求放在图片上方）----------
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
                    .padding(start = Space.m, end = Space.m, bottom = Space.s)
            )
        }

        // ---------- 图片：露边轮播（右侧露出下一张），点图放大 ----------
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = Space.m)
                .height(340.dp)
        ) {
            HorizontalPager(
                state = pagerState,
                // 一页占满可视宽度减去 peekPadding，下一张就从右边露出约 40dp（扣掉间距）
                contentPadding = PaddingValues(end = peekPadding),
                pageSpacing = Space.s,
                modifier = Modifier.fillMaxSize()
            ) { page ->
                // 缩略图优先：只有「当前正在看的那一页」才拉全像素，
                // 其余页（露边的那几张、还没滑到的）用 720px 缩略图，省流量也省内存。
                // 滑到哪一页，哪一页自动升级成全像素。
                val isActive = page == pagerState.currentPage
                val model = if (isActive) {
                    ApiClient.resolveImageUrl(images[page])
                } else {
                    ApiClient.thumbnailOf(images[page])
                }
                AsyncImage(
                    model = model,
                    contentDescription = post.description.ifBlank { "作品" },
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(Radius.m))
                        .clickable {
                            context.startActivity(
                                FeedPhotoViewerActivity.intent(
                                    context,
                                    images.map { ApiClient.viewerImageUrl(it) },
                                    page
                                )
                            )
                        }
                )
            }
        }

        // ---------- 交互行 ----------
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Space.m, vertical = Space.s),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.l)
        ) {
            FeedActionIcon(
                icon = if (displayed.liked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                tint = if (displayed.liked) AppColor.danger else AppColor.textSecondary,
                count = displayed.like_count,
                description = if (displayed.liked) "取消点赞" else "点赞",
                enabled = !interactions.isPending(post.id, FeedInteraction.LIKE),
                onClick = { interactions.toggle(post.id, FeedInteraction.LIKE) }
            )
            // 评论没有单独的浮层，进详情页看列表并发言
            FeedActionIcon(
                icon = Icons.Rounded.ChatBubbleOutline,
                tint = AppColor.textSecondary,
                count = displayed.comment_count,
                description = "评论",
                onClick = onClick
            )
            FeedActionIcon(
                icon = Icons.Rounded.Repeat,
                tint = AppColor.textSecondary,
                count = null,
                description = "转发"
            )
            Spacer(Modifier.weight(1f))
            FeedActionIcon(
                icon = if (displayed.favorited) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                tint = if (displayed.favorited) AppColor.accent else AppColor.textSecondary,
                count = null,
                description = if (displayed.favorited) "取消收藏" else "收藏",
                enabled = !interactions.isPending(post.id, FeedInteraction.FAVORITE),
                onClick = { interactions.toggle(post.id, FeedInteraction.FAVORITE) }
            )
        }
    }
}

/** 底部交互图标：图标 + 计数（count 为 null 时只画图标） */
@Composable
private fun FeedActionIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    count: Int?,
    description: String,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .then(
                if (onClick != null) Modifier.clickable(enabled = enabled, onClick = onClick)
                else Modifier
            )
            .padding(vertical = Space.xxs, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = tint,
            modifier = Modifier.size(19.dp)
        )
        if (count != null && count > 0) {
            Spacer(Modifier.width(5.dp))
            Text(
                text = formatCount(count),
                color = AppColor.textMuted,
                fontSize = FontSize.caption
            )
        }
    }
}

private fun formatCount(value: Int): String = when {
    value >= 10000 -> String.format("%.1fw", value / 10000f)
    value >= 1000 -> String.format("%.1fk", value / 1000f)
    else -> value.toString()
}

/** created_at（后端本地时间字符串）→ 相对时间 */
@Composable
private fun rememberRelativeTime(raw: String): String {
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

@Composable
private fun LocalFeed(
    modifier: Modifier = Modifier,
    backdrop: LayerBackdrop,
    /** 从首页卡片点地址进来时，要定位到的那条作品 */
    focusPostId: Long? = null,
    onFocusConsumed: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var mapPosts by remember { mutableStateOf(listOf<MapPostResponse>()) }

    // 我的位置：进图时用它把镜头拉到「区」这一级，而不是停在全国视图
    var myLat by remember { mutableStateOf<Double?>(null) }
    var myLng by remember { mutableStateOf<Double?>(null) }
    // 点「定位」按钮时自增，用来强制相机再飞一次（坐标相同时 state 不会触发 LaunchedEffect）
    var recenterTick by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var selectedPost by remember { mutableStateOf<MapPostResponse?>(null) }
    var didAutoSelect by remember { mutableStateOf(false) }
    var sheetExpanded by remember { mutableStateOf(false) }
    // 收起高度 = 图片高度 + 标题/把手/内边距，不再用固定 260dp
    val collapsedImageHeight = 150.dp
    val collapsedCardHeight = collapsedImageHeight + 92.dp
    val sheetHeight by animateDpAsState(
        targetValue = if (sheetExpanded) 500.dp else collapsedCardHeight,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 360f),
        label = "local_sheet_height"
    )
    val dark = AppColor.isDark
    val localBackdrop = backdrop

    // 新选中/自动选中时先收起，只显示标题和图片
    LaunchedEffect(selectedPost?.id) {
        sheetExpanded = false
    }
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
            // 保留当前选中的帖子：相机为选中点做动画/用户拖动时，
            // 帖子可能短暂离开视口，直接清掉会让卡片突然消失。
        } catch (e: kotlinx.coroutines.CancellationException) {
            // 拖动地图时会 cancel 上一个 job，取消是正常流程。
            // 以前这里被 catch(Exception) 接住，弹出
            // 「地图数据加载失败：StandaloneCoroutine was cancelled」，纯属误报。
            throw e
        } catch (e: Exception) {
            Toast.makeText(context, "地图数据加载失败：${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(Unit) {
        loading = true
        // 先定位，拿当前所在区作为初始视口（约 ±0.06 度 ≈ 6~7 公里，正好一个区）
        // 定不到才退回全国范围，避免开图是一片空白的大陆
        val fix = com.example.mpfor200.tools.LocationHelper.locateDetailed(context, timeoutMs = 5000L)
        if (fix != null && !fix.isCoarse) {
            myLat = fix.latitude
            myLng = fix.longitude
            fetchForBounds(
                fix.latitude - 0.06, fix.longitude - 0.06,
                fix.latitude + 0.06, fix.longitude + 0.06
            )
        } else {
            fetchForBounds(-85.0, -180.0, 85.0, 180.0)
        }
        loading = false
    }

    // 从首页地址点进来：等点位到位后选中目标作品，相机会跟着飞过去
    LaunchedEffect(focusPostId, mapPosts) {
        val target = focusPostId ?: return@LaunchedEffect
        val hit = mapPosts.firstOrNull { it.id == target }
        if (hit != null) {
            selectedPost = hit
            didAutoSelect = true
            sheetExpanded = true
            onFocusConsumed()
        }
    }

    // 进入本地页：默认选中离当前定位最近的帖子，并展开底部卡片
    LaunchedEffect(mapPosts, loading) {
        if (loading || didAutoSelect || mapPosts.isEmpty()) return@LaunchedEffect
        val loc = LocationHelper.locateOnce(context)
        val nearest = if (loc != null) {
            mapPosts.minByOrNull { post ->
                val out = FloatArray(1)
                android.location.Location.distanceBetween(
                    loc.first, loc.second, post.latitude, post.longitude, out
                )
                out[0]
            }
        } else {
            mapPosts.firstOrNull()
        }
        if (nearest != null) {
            selectedPost = nearest
            didAutoSelect = true
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // 地图区域：完全无外层手势，原生交互
        Box(
            Modifier
                .fillMaxSize()
                .layerBackdrop(localBackdrop)
        ) {
            LocalMap(
                modifier = Modifier.fillMaxSize(),
                posts = mapPosts,
                selectedPost = selectedPost,
                onMarkerClick = { selectedPost = it },
                centerLat = myLat,
                centerLng = myLng,
                recenterTick = recenterTick,
                onBoundsChanged = { minLat, minLng, maxLat, maxLng ->
                    fetchJob?.cancel()
                    fetchJob = scope.launch {
                        kotlinx.coroutines.delay(320) // 防抖：等地图停稳再请求
                        fetchForBounds(minLat, minLng, maxLat, maxLng)
                    }
                }
            )
        }
        val glassTint = if (dark) Color(0xFF121214).copy(alpha = 0.56f) else Color.White.copy(alpha = 0.62f)
        val glassText = AppColor.textPrimary
        val controlsLift by animateDpAsState(
            targetValue = if (selectedPost != null) sheetHeight else 0.dp,
            animationSpec = spring(dampingRatio = 0.78f, stiffness = 360f),
            label = "local_controls_lift"
        )

        // 附近点位提示 + 定位按钮：放在帖子卡片正上方，随卡片展开上移
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(
                    bottom = 22.dp + controlsLift
                ),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            LiquidGlassSurface(
                backdrop = localBackdrop,
                modifier = Modifier.height(38.dp),
                shape = RoundedCornerShape(percent = 50),
                tint = glassTint,
                lensRefraction = 8.dp,
                lensAmount = 16.dp,
                shadowElevation = 6.dp,
                isDark = dark
            ) {
                Row(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Place,
                        contentDescription = null,
                        tint = glassText.copy(alpha = 0.9f),
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "${mapPosts.size} 个附近点位",
                        color = glassText,
                        fontSize = 12.sp
                    )
                }
            }

            LiquidGlassSurface(
                backdrop = localBackdrop,
                modifier = Modifier.size(40.dp),
                shape = CircleShape,
                tint = glassTint,
                pressScale = 1.08f,
                lensRefraction = 8.dp,
                lensAmount = 16.dp,
                shadowElevation = 6.dp,
                isDark = dark,
                onClick = {
                    scope.launch {
                        val fix = com.example.mpfor200.tools.LocationHelper
                            .locateDetailed(context, timeoutMs = 4000L)
                        if (fix == null) {
                            Toast.makeText(context, "定位失败，检查是否开启定位服务", Toast.LENGTH_SHORT).show()
                            return@launch
                        }
                        // 先把我拉回自己所在区，再看附近有没有帖子
                        myLat = fix.latitude
                        myLng = fix.longitude
                        recenterTick += 1
                        fetchForBounds(
                            fix.latitude - 0.06, fix.longitude - 0.06,
                            fix.latitude + 0.06, fix.longitude + 0.06
                        )
                        val nearest = mapPosts.minByOrNull { post ->
                            val out = FloatArray(1)
                            android.location.Location.distanceBetween(
                                fix.latitude, fix.longitude, post.latitude, post.longitude, out
                            )
                            out[0]
                        }
                        if (nearest != null) selectedPost = nearest
                    }
                }
            ) {
                Icon(
                    imageVector = Icons.Rounded.MyLocation,
                    contentDescription = "定位最近帖子",
                    tint = glassText,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(18.dp)
                )
            }
        }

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
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 12.dp),
                post = post,
                expanded = sheetExpanded,
                onExpandedChange = { sheetExpanded = it },
                height = sheetHeight,
                backdrop = localBackdrop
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
    /** 进入地图时的中心点（当前定位）。null 表示还没定位到 */
    centerLat: Double? = null,
    centerLng: Double? = null,
    /** 自增计数：同样的中心点也要能再次触发相机动画 */
    recenterTick: Int = 0,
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
                    Lifecycle.Event.ON_RESUME -> mapContainer.getChildAt(0)?.let { (it as TextureMapView).onResume() }
                    Lifecycle.Event.ON_PAUSE -> mapContainer.getChildAt(0)?.let { (it as TextureMapView).onPause() }
                    Lifecycle.Event.ON_DESTROY -> {
                        mapContainer.getChildAt(0)?.let { (it as TextureMapView).onDestroy() }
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
                    (it as TextureMapView).apply {
                        onPause()
                        onDestroy()
                    }
                }
            }
        }
    }

    // 进图先飞到自己所在区：zoom 13 ≈ 区级视野（约 4~8 公里）
    LaunchedEffect(centerLat, centerLng, aMap, recenterTick) {
        val map = aMap ?: return@LaunchedEffect
        val lat = centerLat ?: return@LaunchedEffect
        val lng = centerLng ?: return@LaunchedEffect
        if (lat == 0.0 && lng == 0.0) return@LaunchedEffect
        runCatching {
            val (gLat, gLng) = com.example.mpfor200.tools.CoordConv.wgs84ToGcj02(lat, lng)
            map.animateCamera(
                CameraUpdateFactory.newLatLngZoom(
                    com.amap.api.maps.model.LatLng(gLat, gLng),
                    13f
                )
            )
        }
    }

    // 选中点位变化时移动相机
    LaunchedEffect(selectedPost, aMap) {
        val map = aMap ?: return@LaunchedEffect
        val post = selectedPost ?: return@LaunchedEffect
        runCatching {
            if (post.latitude in -90.0..90.0 && post.longitude in -180.0..180.0) {
                // GPS 是 WGS-84，高德要 GCJ-02，不转的话点位会偏几百米
                val (pLat, pLng) = com.example.mpfor200.tools.CoordConv
                    .wgs84ToGcj02(post.latitude, post.longitude)
                map.animateCamera(
                    CameraUpdateFactory.newLatLngZoom(
                        LatLng(pLat, pLng),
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
    LaunchedEffect(posts, aMap, mapInitialized, selectedPost) {
        val map = aMap ?: return@LaunchedEffect
        if (posts.isEmpty()) return@LaunchedEffect
        try {
            map.clear()
            var count = 0
            val bounds = com.amap.api.maps.model.LatLngBounds.Builder()
            posts.forEach { post ->
                if (post.latitude != 0.0 && post.longitude != 0.0 && post.latitude in -90.0..90.0 && post.longitude in -180.0..180.0) {
                    val (mLat, mLng) = com.example.mpfor200.tools.CoordConv
                    .wgs84ToGcj02(post.latitude, post.longitude)
                val pos = LatLng(mLat, mLng)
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
            if (count > 0 && !didInitialFit && selectedPost == null) {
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
            val mapView = TextureMapView(context).apply {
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
    post: MapPostResponse,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    height: Dp,
    backdrop: LayerBackdrop? = null
) {
    // 帖子卡固定浅色 UI，不跟随深色主题变暗
    val glassTint = Color.White.copy(alpha = 0.84f)
    val titleColor = Color(0xFF141418)
    val secondary = Color(0xFF4A4A52)
    val muted = Color(0xFF8A8A92)

    LiquidGlassSurface(
        backdrop = backdrop,
        modifier = modifier
            .fillMaxWidth()
            .height(height),
        shape = RoundedCornerShape(28.dp),
        tint = glassTint,
        // 本地文章卡片：更厚的边缘折射带
        lensRefraction = 32.dp,
        lensAmount = 48.dp,
        chromaticAberration = true,
        shadowElevation = 18.dp,
        isDark = false
    ) {
        // 更厚的玻璃边缘：32dp 透镜 + 22dp 内缘高光带
        Box(
            Modifier
                .matchParentSize()
                .drawWithContent {
                    drawContent()
                    val radius = 28.dp.toPx()
                    val band = 22.dp.toPx()
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            0f to Color.White.copy(alpha = 0.30f),
                            0.35f to Color.White.copy(alpha = 0.10f),
                            1f to Color.Black.copy(alpha = 0.05f)
                        ),
                        style = Stroke(width = band),
                        cornerRadius = CornerRadius(radius)
                    )
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.55f),
                        style = Stroke(width = 1.5.dp.toPx()),
                        cornerRadius = CornerRadius(radius)
                    )
                }
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragEnd = {},
                        onVerticalDrag = { _, dragAmount ->
                            if (dragAmount < -18f) onExpandedChange(true)
                            if (dragAmount > 18f) onExpandedChange(false)
                        }
                    )
                }
                .padding(horizontal = 18.dp, vertical = 14.dp)
        ) {
            Box(
                Modifier
                    .width(40.dp)
                    .height(4.dp)
                    .background(muted.copy(alpha = 0.35f), RoundedCornerShape(4.dp))
                    .align(Alignment.CenterHorizontally)
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = post.location_name.ifBlank { post.description },
                color = titleColor,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = if (expanded) 2 else 1
            )
            if (expanded) {
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFE6E6EA))
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = post.username,
                        color = secondary,
                        fontSize = 13.sp
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            AsyncImage(
                model = ApiClient.resolveImageUrl(post.thumbnail_url),
                contentDescription = null,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (expanded) 210.dp else 150.dp)
                    .clip(RoundedCornerShape(18.dp)),
                contentScale = ContentScale.Crop
            )
            if (expanded) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = post.description,
                    color = secondary,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
            }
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
    val token = UserManager.token
    val interactions = rememberFeedInteractions(token)
    var searchResults by remember(token) { mutableStateOf(listOf<PostItem>()) }
    var searchLoading by remember(token) { mutableStateOf(false) }
    LaunchedEffect(query, token) {
        if (query.isBlank()) {
            searchResults = emptyList()
            searchLoading = false
            return@LaunchedEffect
        }
        searchLoading = true
        try {
            val beforeRequest = interactions.snapshot()
            val results = withContext(Dispatchers.IO) {
                ApiClient.api.searchPosts(query)
            }
            interactions.reconcile(results, beforeRequest)
            searchResults = results
        } catch (e: CancellationException) {
            throw e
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
                        FeedPostCard(post, interactions, onClick = {})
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
