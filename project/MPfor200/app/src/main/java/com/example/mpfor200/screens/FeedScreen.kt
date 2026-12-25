package com.example.mpfor200.screens
import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Path
import android.os.Build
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
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LocationCity
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.mpfor200.ui.effects.MosaicImage
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import com.amap.api.maps.AMap
import com.amap.api.maps.CameraUpdateFactory
import com.amap.api.maps.MapView
import com.amap.api.maps.TextureMapView
import com.amap.api.maps.model.LatLng
import com.amap.api.maps.model.BitmapDescriptorFactory
import com.amap.api.maps.model.MarkerOptions
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import android.widget.Toast
import androidx.compose.material3.CircularProgressIndicator
import com.example.mpfor200.pages.AiAssistantPanel
import com.example.mpfor200.ui.glass.AmbientStyle
import com.example.mpfor200.ui.glass.DynamicAmbientBackground
import com.example.mpfor200.ui.glass.LiquidGlassBox
import com.example.mpfor200.ui.glass.LiquidGlassSurface
import com.example.mpfor200.ui.glass.ProgressiveTopGlass
import com.example.mpfor200.ui.haptics.AppHaptics
import com.example.mpfor200.ui.theme.GlassRole
import com.example.mpfor200.server.AiChatRequest
import com.example.mpfor200.server.ApiClient
import com.example.mpfor200.server.MapPostResponse
import com.example.mpfor200.imaging.PhotoStyle
import com.example.mpfor200.server.PostItem
import com.example.mpfor200.server.SearchPlaceItem
import com.example.mpfor200.server.SearchSuggestItem
import com.example.mpfor200.server.SearchUserItem
import com.example.mpfor200.tools.LocationHelper
import com.example.mpfor200.tools.PhotoProvenance
import com.example.mpfor200.tools.PostInteractions
import com.example.mpfor200.tools.UserManager
import com.example.mpfor200.ui.components.ConnectingState
import com.example.mpfor200.ui.components.EmptyState
import com.example.mpfor200.ui.components.LineMapMark
import com.example.mpfor200.ui.components.formatCount
import com.example.mpfor200.ui.components.PostActionIcon
import com.example.mpfor200.ui.components.PostCard
import com.example.mpfor200.tools.FollowManager
import com.example.mpfor200.tools.FavoriteManager
import com.example.mpfor200.LoginActivity
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.AppPalette
import com.example.mpfor200.ui.theme.FontSize
import com.example.mpfor200.ui.theme.Motion
import com.example.mpfor200.ui.theme.Radius
import com.example.mpfor200.ui.theme.Space
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.catalog.components.LiquidBottomTab
import com.kyant.backdrop.catalog.components.LiquidBottomTabs
import com.kyant.backdrop.drawPlainBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.colorControls
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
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
            favorite_count = change.favoriteCount ?: post.favorite_count,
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
            favoriteCount = change.favoriteCount ?: previous?.favoriteCount,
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
                        PostInteractions.Delta(postId, favorited = it.favorited, favoriteCount = it.favorite_count)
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
    onLocalModeChanged: (Boolean) -> Unit = {},
    /** 地图卡片「拍同款」：上层切到相机页并套用这个滤镜下标 */
    onOpenCameraWithStyle: (Int) -> Unit = {}
) {
    var selectedSection by rememberSaveable { mutableStateOf(FeedSection.DISCOVER) }
    // 顶部地图按钮是双向的：进地图前记住原先停在哪一栏，退回来时回到那一栏
    var sectionBeforeMap by rememberSaveable { mutableStateOf(FeedSection.DISCOVER) }

    // 从首页卡片的地址点进来时，记住要定位的那条作品，交给本地地图消费
    var mapFocusPostId by remember { mutableStateOf<Long?>(null) }
    var showAiAssistant by rememberSaveable { mutableStateOf(false) }
    val saveableStateHolder = rememberSaveableStateHolder()
    // 顶栏固定离屏幕顶部 44dp：不跟随滚动/insets 变化，避免上下跳
    val topInset = 44.dp
    val bottomInset = innerPadding.calculateBottomPadding()
    // 本地页地图单独一层：地图上的玻璃按钮/卡片都从这层采样，才有地图折射
    val localBackdrop = rememberLayerBackdrop()
    val feedBackdrop = rememberLayerBackdrop()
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
                    onFocusConsumed = { mapFocusPostId = null },
                    onOpenCameraWithStyle = onOpenCameraWithStyle
                )
            } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .layerBackdrop(feedBackdrop)
            ) {
                DynamicAmbientBackground(
                    style = AmbientStyle.Page,
                    modifier = Modifier.fillMaxSize()
                )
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
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .zIndex(6f)
            ) {
                CompactFeedTopBar(
                    backdrop = if (selectedSection == FeedSection.LOCAL) localBackdrop else feedBackdrop,
                    hidden = navCompact,
                    statusInset = topInset,
                    // 左侧「导航」图标：暂无抽屉，沿用原来的悬浮 AI 面板入口，避免变成死按钮
                    onMenuClick = { showAiAssistant = true },
                    onSearchClick = onOpenSearch,
                    // 中线地图：首页 ⇄ 地图 的同一个按钮（在地图里变成「回首页」）
                    onMapClick = {
                        if (selectedSection == FeedSection.LOCAL) {
                            selectedSection = sectionBeforeMap
                        } else {
                            sectionBeforeMap = selectedSection
                            selectedSection = FeedSection.LOCAL
                        }
                    },
                    inMap = selectedSection == FeedSection.LOCAL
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
 * 顶栏使用带柔和过渡的磨砂玻璃，采样滚动内容或地图图层。
 */
@Composable
private fun CompactFeedTopBar(
    backdrop: LayerBackdrop,
    hidden: Boolean,
    statusInset: Dp,
    onMenuClick: () -> Unit,
    onSearchClick: () -> Unit,
    onMapClick: () -> Unit,
    /** 当前是否已经在地图里：中线按钮要在「去地图」和「回首页」之间切换 */
    inMap: Boolean = false
) {
    val dark = AppColor.isDark
    val spec = spring<Dp>(dampingRatio = 0.9f, stiffness = 260f)

    // 关注/发现/本地 那一条已经去掉，顶栏只剩一行图标
    val totalHeight = TopBarRowHeight + Space.xs + statusInset
    // 柔光玻璃向下自然延伸 54dp，给多阶渐进模糊留出充足的羽化过渡距离，消除硬边界。
    val glassHeight = totalHeight + 54.dp
    // 位移用软弹簧（滑下来的过程有惯性），透明度用更长的缓动（逐渐显现，不是"啪"地出现）
    val shift by animateDpAsState(if (hidden) -glassHeight else 0.dp, spec, label = "top_shift")
    val reveal by animateFloatAsState(
        if (hidden) 0f else 1f,
        tween(durationMillis = 420, easing = FastOutSlowInEasing),
        label = "top_reveal"
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(glassHeight)
            .graphicsLayer {
                translationY = shift.toPx()
                alpha = reveal
            }
    ) {
        FeedTopBarGlass(backdrop = backdrop, glassHeight = glassHeight, modifier = Modifier.matchParentSize())

        Column(Modifier.fillMaxWidth().height(totalHeight).statusBarsPadding()) {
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

                // 中线按钮：首页态画出细线地图（点我去地图），地图态变成「回首页」
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(width = 118.dp, height = 34.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(AppColor.accent.copy(alpha = if (dark) 0.10f else 0.055f))
                        .border(
                            width = 0.8.dp,
                            color = AppColor.stroke,
                            shape = RoundedCornerShape(12.dp)
                        )
                        .clickable(onClick = onMapClick)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    AnimatedContent(
                        targetState = inMap,
                        transitionSpec = {
                            fadeIn(tween(180)) togetherWith fadeOut(tween(120))
                        },
                        label = "map_button_state"
                    ) { mapMode ->
                        if (mapMode) {
                            Row(
                                modifier = Modifier.fillMaxSize(),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Home,
                                    contentDescription = null,
                                    tint = AppColor.textPrimary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "回首页",
                                    color = AppColor.textPrimary,
                                    fontSize = 12.sp
                                )
                            }
                        } else {
                            LineMapMark(modifier = Modifier.fillMaxSize())
                        }
                    }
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

@Composable
private fun FeedTopBarGlass(backdrop: LayerBackdrop, glassHeight: Dp, modifier: Modifier) {
    ProgressiveTopGlass(
        backdrop = backdrop,
        glassHeight = glassHeight,
        modifier = modifier
    )
}

/** 顶栏两侧的图标按钮：视觉 40dp，触控区补到 48dp；底已经是玻璃，不再叠一层 */
@Composable
private fun BarIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current
    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .size(40.dp)
            .clip(CircleShape)
            .clickable {
                AppHaptics.lightTap(view)
                onClick()
            },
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
        tint = AppColor.backgroundElevated.copy(alpha = if (AppColor.isDark) 0.52f else 0.34f),
        isDark = AppColor.isDark,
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
                // 通栏：左右不再留白，帖子之间用一条细横线隔断（不再是一帖一卡片）
                contentPadding = PaddingValues(
                    start = 0.dp,
                    end = 0.dp,
                    top = contentTopPadding,
                    bottom = contentBottomPadding
                )
            ) {
                itemsIndexed(posts, key = { _, post -> post.id }) { index, post ->
                    Column {
                        FeedPostCard(
                            post = post,
                            interactions = interactions,
                            onClick = { onPostClick(post) },
                            onOpenMap = onOpenMap
                        )
                        if (index != posts.lastIndex) {
                            HorizontalDivider(
                                thickness = 0.6.dp,
                                color = AppColor.divider,
                                modifier = Modifier.padding(vertical = Space.m)
                            )
                        }
                    }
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
 * 卡片骨架（头部、文案、图片轮播）来自 [com.example.mpfor200.ui.components.PostCard]，
 * 和「我的作品」共用同一份，所以两个页面的卡片不会再各长一副样子；
 * 这里只补首页特有的关注徽标和四项交互：
 *   · 图片：右侧露出下一张，横滑翻页；点图进全屏看图（缩放/下滑退出）；
 *   · 卡片其余区域（含评论图标）：进帖子详情；
 *   · 点赞 / 收藏：走接口并回写本地状态，未登录先跳登录；
 *   · 关注徽标：已关注则不显示，点击走 FollowManager；
 *   · 转发：暂无接口，只展示图标（预留）。
 */
@Composable
private fun FeedPostCard(
    post: PostItem,
    interactions: FeedInteractionState,
    onClick: () -> Unit,
    onOpenMap: (PostItem) -> Unit = {},
    flat: Boolean = true
) {
    val displayed = interactions.display(post)
    var followed by remember(post.id, post.followed) {
        mutableStateOf(post.followed || FollowManager.isFollowed(post.user_id))
    }
    var followBusy by remember(post.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val view = LocalView.current

    /** 没登录时统一走登录页：点赞/收藏/关注都依赖 token，静默失败最难排查 */
    fun requireLogin(): Boolean {
        if (UserManager.isLoggedIn) return true
        context.startActivity(Intent(context, LoginActivity::class.java))
        return false
    }

    PostCard(
        post = displayed,
        onClick = onClick,
        onOpenMap = onOpenMap,
        flat = flat,
        avatarBadge = {
            // 头像右下角的关注徽标：已关注 / 自己发的不显示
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
                            AppHaptics.tap(view)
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
                        tint = AppColor.accentOn,
                        modifier = Modifier.size(12.dp)
                    )
                }
            }
        },
        actions = {
            PostActionIcon(
                icon = if (displayed.liked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                tint = if (displayed.liked) AppColor.danger else AppColor.textSecondary,
                count = displayed.like_count,
                description = if (displayed.liked) "取消点赞" else "点赞",
                enabled = !interactions.isPending(post.id, FeedInteraction.LIKE),
                haptic = false,
                onClick = {
                    AppHaptics.like(view, liked = !displayed.liked)
                    interactions.toggle(post.id, FeedInteraction.LIKE)
                }
            )
            // 评论没有单独的浮层，进详情页看列表并发言
            PostActionIcon(
                icon = Icons.Rounded.ChatBubbleOutline,
                tint = AppColor.textSecondary,
                count = displayed.comment_count,
                description = "评论",
                onClick = onClick
            )
            PostActionIcon(
                icon = if (displayed.favorited) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                tint = if (displayed.favorited) AppColor.accent else AppColor.textSecondary,
                count = displayed.favorite_count,
                description = if (displayed.favorited) "取消收藏" else "收藏",
                enabled = !interactions.isPending(post.id, FeedInteraction.FAVORITE),
                haptic = false,
                onClick = {
                    AppHaptics.tap(view)
                    interactions.toggle(post.id, FeedInteraction.FAVORITE)
                }
            )
        }
    )
}

@Composable
internal fun LocalFeed(
    modifier: Modifier = Modifier,
    backdrop: LayerBackdrop,
    autoLocate: Boolean = true,
    onMapReady: () -> Unit = {},
    onMarkersAvailable: ((Boolean) -> Unit)? = null,
    /** 从首页卡片点地址进来时，要定位到的那条作品 */
    focusPostId: Long? = null,
    onFocusConsumed: () -> Unit = {},
    /** 拍同款：把滤镜下标交给上层切到相机页 */
    onOpenCameraWithStyle: (Int) -> Unit = {}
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
    // 地图接口只给缩略图；卡片要展示九宫格、滤镜、点赞/收藏状态，所以选中后再补一次详情
    var postDetail by remember { mutableStateOf<PostItem?>(null) }
    var didAutoSelect by remember { mutableStateOf(false) }
    var sheetExpanded by remember { mutableStateOf(false) }
    /** 定位按钮正在等 GPS：期间转圈并禁用，避免连点发出多次定位 */
    var locating by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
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

    // 选中变化就补一次详情：多图、滤镜标签、点赞/收藏状态都在这里
    LaunchedEffect(selectedPost?.id) {
        val id = selectedPost?.id ?: run {
            postDetail = null
            return@LaunchedEffect
        }
        postDetail = null
        postDetail = runCatching {
            withContext(Dispatchers.IO) {
                ApiClient.api.getPost(id, "Bearer ${UserManager.token}")
            }
        }.getOrNull()
    }

    // 附近点位：按离我的距离排序，切换才是"由近到远一个个看"的直觉；
    // 没定位到时退回接口返回的顺序，不至于一个都切不了。
    val nearby = remember(mapPosts, myLat, myLng) {
        val lat = myLat
        val lng = myLng
        if (lat == null || lng == null) {
            mapPosts
        } else {
            mapPosts.sortedBy { p ->
                val out = FloatArray(1)
                android.location.Location.distanceBetween(lat, lng, p.latitude, p.longitude, out)
                out[0]
            }
        }
    }
    val nearbyIndex = nearby.indexOfFirst { it.id == selectedPost?.id }

    /** 上一个 / 下一个点位：循环切换，选中后地图自己飞过去，卡片跟着换 */
    fun stepPoint(delta: Int) {
        if (nearby.isEmpty()) return
        val next = when {
            nearbyIndex < 0 -> if (delta > 0) 0 else nearby.lastIndex
            else -> (nearbyIndex + delta + nearby.size) % nearby.size
        }
        selectedPost = nearby[next]
        sheetExpanded = false
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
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
            onMarkersAvailable?.invoke(true)
            // 保留当前选中的帖子：相机为选中点做动画/用户拖动时，
            // 帖子可能短暂离开视口，直接清掉会让卡片突然消失。
        } catch (e: kotlinx.coroutines.CancellationException) {
            // 拖动地图时会 cancel 上一个 job，取消是正常流程。
            // 以前这里被 catch(Exception) 接住，弹出
            // 「地图数据加载失败：StandaloneCoroutine was cancelled」，纯属误报。
            throw e
        } catch (e: Exception) {
            withContext(Dispatchers.Main.immediate) {
                if (onMarkersAvailable != null) onMarkersAvailable(false)
                else Toast.makeText(context, "地图已打开，作品点位暂时无法加载", Toast.LENGTH_SHORT).show()
            }
        }
    }

    LaunchedEffect(Unit) {
        loading = true
        // 先定位，拿当前所在区作为初始视口（约 ±0.06 度 ≈ 6~7 公里，正好一个区）
        // 定不到才退回全国范围，避免开图是一片空白的大陆
        val fix = if (autoLocate) com.example.mpfor200.tools.LocationHelper.locateDetailed(context, timeoutMs = 5000L) else null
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
        if (!autoLocate || loading || didAutoSelect || mapPosts.isEmpty()) return@LaunchedEffect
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
            .background(AppColor.background)
    ) {
        // 地图区域：完全无外层手势，原生交互
        Box(
            Modifier
                .fillMaxSize()
                .layerBackdrop(localBackdrop)
        ) {
            LocalMap(
                modifier = Modifier.fillMaxSize(),
                onReady = onMapReady,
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
        val glassTint = AppColor.backgroundElevated.copy(alpha = if (dark) 0.56f else 0.62f)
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
                // 提到卡片之上：卡片是后绘制的，不提层时它的顶边会把这一行盖住，
                // 表现就是"定位按钮点不动"（点击被卡片吃掉了）
                .zIndex(1f)
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(
                    bottom = 22.dp + controlsLift
                ),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 附近点位切换：‹ 3/12 › —— 用按钮而不是手势，地图本身要留手势给拖动/缩放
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
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PointStepButton(
                        icon = Icons.Rounded.ChevronLeft,
                        description = "上一个点位",
                        enabled = nearby.size > 1,
                        tint = glassText
                    ) { stepPoint(-1) }
                    Text(
                        text = when {
                            nearby.isEmpty() -> "附近暂无点位"
                            nearbyIndex >= 0 -> "${nearbyIndex + 1} / ${nearby.size}"
                            else -> "${nearby.size} 个附近点位"
                        },
                        color = glassText,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 2.dp)
                    )
                    PointStepButton(
                        icon = Icons.Rounded.ChevronRight,
                        description = "下一个点位",
                        enabled = nearby.size > 1,
                        tint = glassText
                    ) { stepPoint(1) }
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
                // 定位中禁用点击：连点会排队发出多次定位请求，反而更慢
                onClick = if (locating) null else {
                    {
                        locating = true
                        scope.launch {
                            val startedAt = android.os.SystemClock.elapsedRealtime()
                            try {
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
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            } finally {
                                // 常走缓存时定位几十毫秒就返回，转圈一闪而过等于没有反馈；
                                // 这里补足最短可见时间，只影响"看得见"，不拖慢真正的定位。
                                val spent = android.os.SystemClock.elapsedRealtime() - startedAt
                                if (spent < 420L) kotlinx.coroutines.delay(420L - spent)
                                locating = false
                            }
                        }
                    }
                }
            ) {
                // 定位要等 GPS + 逆地理，期间给明确反馈，而不是点了没反应
                if (locating) {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(17.dp),
                        color = glassText,
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.MyLocation,
                        contentDescription = "定位到我的位置",
                        tint = glassText,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(18.dp)
                    )
                }
            }
        }

        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = AppColor.accent
            )
        }
        // 底部文章Sheet
        selectedPost?.let { post ->
            LocalPostSheet(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 12.dp),
                post = post,
                detail = postDetail,
                expanded = sheetExpanded,
                onExpandedChange = { sheetExpanded = it },
                height = sheetHeight,
                backdrop = localBackdrop,
                onSameStyle = onOpenCameraWithStyle
            )
        }
    }
}

/** 玻璃胶囊里的点位切换箭头：视觉 18dp，触控区 32dp（胶囊本身只有 38dp 高） */
@Composable
private fun PointStepButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    enabled: Boolean,
    tint: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = tint.copy(alpha = if (enabled) 0.92f else 0.28f),
            modifier = Modifier.size(18.dp)
        )
    }
}

// 高德预设图钉只支持少数几种颜色。每套主题共用一张同色的图钉。
private fun mapPin(colors: AppPalette, width: Int): Bitmap {
    val bitmap = Bitmap.createBitmap(width, width * 4 / 3, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    canvas.scale(width / 24f, width / 24f)
    val pin = Path().apply {
        moveTo(12f, 32f)
        cubicTo(10f, 28f, 0f, 20f, 0f, 12f)
        arcTo(0f, 0f, 24f, 24f, 180f, 180f, false)
        cubicTo(24f, 20f, 14f, 28f, 12f, 32f)
        close()
    }
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.color = colors.accent.toArgb()
    canvas.drawPath(pin, paint)
    paint.color = colors.accentOn.toArgb()
    canvas.drawCircle(12f, 12f, 5f, paint)
    return bitmap
}

@Composable
private fun LocalMap(
    modifier: Modifier = Modifier,
    onReady: () -> Unit,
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
    val colors = AppColor
    val mapType = if (colors.isDark) AMap.MAP_TYPE_NIGHT else AMap.MAP_TYPE_NORMAL
    val pinWidth = with(LocalDensity.current) { 24.dp.roundToPx() }
    val markerBitmap = remember(colors, pinWidth) { mapPin(colors, pinWidth) }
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
    LaunchedEffect(posts, aMap, mapInitialized, selectedPost, markerBitmap) {
        val map = aMap ?: return@LaunchedEffect
        if (posts.isEmpty()) return@LaunchedEffect
        try {
            val pin = BitmapDescriptorFactory.fromBitmap(markerBitmap)
            map.clear()
            var count = 0
            val bounds = com.amap.api.maps.model.LatLngBounds.Builder()
            posts.forEach { post ->
                if (post.latitude != 0.0 && post.longitude != 0.0 && post.latitude in -90.0..90.0 && post.longitude in -180.0..180.0) {
                    val (mLat, mLng) = com.example.mpfor200.tools.CoordConv
                        .wgs84ToGcj02(post.latitude, post.longitude)
                    val pos = LatLng(mLat, mLng)
                    val marker = map.addMarker(
                        MarkerOptions()
                            .position(pos)
                            .icon(pin)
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
            map.setOnMapLoadedListener { onReady() }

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
            if (map.mapType != mapType) map.mapType = mapType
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
    /** 地图接口只给缩略图和一句话；详情接口才有九宫格、滤镜标签、点赞/收藏状态 */
    detail: PostItem?,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    height: Dp,
    backdrop: LayerBackdrop? = null,
    /** 拍同款：把识别到的滤镜下标交给上层，切到相机页并套用 */
    onSameStyle: (Int) -> Unit = {}
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val glassTint = AppColor.backgroundElevated.copy(alpha = 0.84f)
    val titleColor = AppColor.textPrimary
    val secondary = AppColor.textSecondary
    val muted = AppColor.textMuted

    // 多图：详情里的 images 优先，老数据退回单张
    val images = remember(detail?.id, detail?.images, detail?.image_url, post.thumbnail_url) {
        val d = detail
        val fromDetail = d?.images?.filter { it.isNotBlank() } ?: emptyList()
        when {
            fromDetail.isNotEmpty() -> fromDetail
            d != null && d.image_url.isNotBlank() -> listOf(d.image_url)
            else -> listOf(post.thumbnail_url)
        }
    }
    val pagerState = rememberPagerState(pageCount = { images.size })
    // 换了一条作品，轮播从头开始
    LaunchedEffect(post.id) { pagerState.scrollToPage(0) }

    // 点赞 / 收藏：先本地乐观更新，再以接口返回为准
    var liked by remember(detail?.id) { mutableStateOf(detail?.liked ?: false) }
    var likeCount by remember(detail?.id) { mutableIntStateOf(detail?.like_count ?: post.like_count) }
    var favorited by remember(detail?.id) { mutableStateOf(detail?.favorited ?: false) }
    var favoriteCount by remember(detail?.id) { mutableIntStateOf(detail?.favorite_count ?: 0) }
    var likeBusy by remember(detail?.id) { mutableStateOf(false) }
    var favBusy by remember(detail?.id) { mutableStateOf(false) }

    fun toggleLike() {
        if (likeBusy || !UserManager.isLoggedIn) return
        likeBusy = true
        scope.launch {
            try {
                val res = withContext(Dispatchers.IO) {
                    ApiClient.api.toggleLike("Bearer ${UserManager.token}", post.id)
                }
                liked = res.liked
                likeCount = res.like_count
                PostInteractions.likeChanged(post.id, res.liked, res.like_count)
            } catch (_: Exception) {
            } finally {
                likeBusy = false
            }
        }
    }

    fun toggleFavorite() {
        if (favBusy || !UserManager.isLoggedIn) return
        favBusy = true
        scope.launch {
            try {
                val res = withContext(Dispatchers.IO) {
                    ApiClient.api.toggleFavorite("Bearer ${UserManager.token}", post.id)
                }
                favorited = res.favorited
                favoriteCount = res.favorite_count
                PostInteractions.favoriteChanged(post.id, res.favorited, res.favorite_count)
                FavoriteManager.update(post.id, res.favorited)
            } catch (_: Exception) {
            } finally {
                favBusy = false
            }
        }
    }

    // 拍同款：优先用作品里记录的滤镜标签；老作品没有这个字段，就靠画面识别
    val storedStyleIndex = remember(detail?.style) {
        PhotoStyle.LABELS.indexOf(detail?.style.orEmpty())
    }
    var styleBusy by remember(detail?.id) { mutableStateOf(false) }

    // 收起态整卡可上滑展开；展开态只让标题区响应收起，正文要留给滚动
    val dragToToggle = Modifier.pointerInput(Unit) {
        detectVerticalDragGestures(
            onDragEnd = {},
            onVerticalDrag = { _, dragAmount ->
                if (dragAmount < -18f) onExpandedChange(true)
                if (dragAmount > 18f) onExpandedChange(false)
            }
        )
    }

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
        isDark = AppColor.isDark
    ) {
        // 更厚的玻璃边：32dp 透镜 + 22dp 内缘高光带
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
                .then(if (expanded) Modifier else dragToToggle)
                .padding(horizontal = 18.dp, vertical = 14.dp)
        ) {
            // ---------- 头部：把手 + 标题 + 作者 ----------
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (expanded) dragToToggle else Modifier)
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
                    maxLines = if (expanded) 2 else 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (expanded) {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(AppColor.placeholder)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = post.username,
                            color = secondary,
                            fontSize = 13.sp
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))

            // ---------- 图片：滑动切换，不随正文滚动 ----------
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (expanded) 200.dp else 150.dp),
                pageSpacing = 8.dp
            ) { page ->
                // 和首页卡片同样的两层结构：缩略图永远铺在下面，
                // 原图只给当前页、加载完再淡入，翻页时不会出现空白帧。
                val isActive = page == pagerState.currentPage
                val raw = images.getOrNull(page) ?: post.thumbnail_url
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(18.dp))
                        .clickable {
                            if (images.isNotEmpty()) {
                                ctx.startActivity(
                                    FeedPhotoViewerActivity.intent(
                                        ctx,
                                        images.map { ApiClient.viewerImageUrl(it) },
                                        pagerState.currentPage,
                                        originalUrls = images.map { ApiClient.resolveImageUrl(it) },
                                        provenance = detail?.let {
                                            PhotoProvenance.fromPost(it, pagerState.currentPage).toJson()
                                        },
                                        post = detail
                                    )
                                )
                            }
                        }
                ) {
                    MosaicImage(
                        model = ApiClient.thumbnailOf(raw),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                    if (isActive) {
                        val full = rememberAsyncImagePainter(ApiClient.resolveImageUrl(raw))
                        val ready = full.state is AsyncImagePainter.State.Success
                        val alpha by animateFloatAsState(
                            targetValue = if (ready) 1f else 0f,
                            animationSpec = tween(180),
                            label = "sheetFullImageFade"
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

            // ---------- 轮播指示点（Material 3 样式：当前项是加长胶囊）----------
            if (expanded && images.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(
                        6.dp, Alignment.CenterHorizontally
                    )
                ) {
                    images.indices.forEach { index ->
                        val active = index == pagerState.currentPage
                        val dotWidth by animateDpAsState(
                            targetValue = if (active) 18.dp else 6.dp,
                            animationSpec = tween(220),
                            label = "dot_$index"
                        )
                        Box(
                            Modifier
                                .height(6.dp)
                                .width(dotWidth)
                                .clip(CircleShape)
                                .background(
                                    if (active) AppColor.accent else titleColor.copy(alpha = 0.22f)
                                )
                        )
                    }
                }
            }

            if (expanded) {
                Spacer(Modifier.height(10.dp))

                // ---------- 正文：可滚动，图片固定在上方 ----------
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                ) {
                    val meta = buildString {
                        detail?.style?.takeIf { it.isNotBlank() }?.let { append(it).append(" · ") }
                        detail?.aperture?.takeIf { it.isNotBlank() }
                            ?.let { append("f/").append(it.removePrefix("f/")).append(" · ") }
                        detail?.shutter_speed?.takeIf { it.isNotBlank() }?.let { append(it).append(" · ") }
                        detail?.iso?.takeIf { it > 0 }?.let { append("ISO ").append(it) }
                    }.trim().trimEnd('·').trim()
                    if (meta.isNotBlank()) {
                        Text(text = meta, color = muted, fontSize = 12.sp)
                        Spacer(Modifier.height(6.dp))
                    }
                    Text(
                        text = post.description
                            .ifBlank { detail?.description.orEmpty() }
                            .ifBlank { "作者没有写配文" },
                        color = secondary,
                        fontSize = 14.sp,
                        lineHeight = 21.sp
                    )
                    Spacer(Modifier.height(8.dp))
                }

                Spacer(Modifier.height(10.dp))

                // ---------- 操作行：展开后才有 ----------
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SheetPillAction(
                        icon = if (liked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                        text = if (likeCount > 0) formatCount(likeCount) else "点赞",
                        active = liked,
                        activeColor = AppColor.danger,
                        enabled = !likeBusy,
                        onClick = { toggleLike() }
                    )
                    SheetPillAction(
                        icon = if (favorited) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                        text = if (favoriteCount > 0) formatCount(favoriteCount) else "收藏",
                        active = favorited,
                        activeColor = AppColor.accent,
                        enabled = !favBusy,
                        onClick = { toggleFavorite() }
                    )
                    Spacer(Modifier.weight(1f))
                    // 拍同款：识别作品滤镜，切到相机页并套用
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(percent = 50))
                            .background(AppColor.accent)
                            .clickable(enabled = !styleBusy) {
                                if (storedStyleIndex >= 0) {
                                    // 发布时记了滤镜，直接用
                                    onSameStyle(storedStyleIndex)
                                } else {
                                    // 老作品没记：下载缩略图现场判断
                                    styleBusy = true
                                    scope.launch {
                                        val detected = com.example.mpfor200.imaging.StyleDetector
                                            .detectFromUrl(
                                                ctx,
                                                ApiClient.resolveImageUrl(images.firstOrNull().orEmpty())
                                            )
                                        styleBusy = false
                                        onSameStyle(detected?.ordinal ?: PhotoStyle.CLEAR.ordinal)
                                    }
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (styleBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                color = AppColor.accentOn,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.CameraAlt,
                                contentDescription = null,
                                tint = AppColor.accentOn,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (styleBusy) "识别中…" else "拍同款",
                            color = AppColor.accentOn,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}

/** 卡片操作行里的胶囊按钮（点赞 / 收藏）：固定最小宽高 + 等宽数字，切换状态不抖动 */
@Composable
private fun SheetPillAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    active: Boolean,
    activeColor: Color,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val idleColor = AppColor.textSecondary
    Row(
        modifier = Modifier
            .widthIn(min = 84.dp)
            .height(34.dp)
            .clip(RoundedCornerShape(percent = 50))
            .background(if (active) activeColor.copy(alpha = 0.12f) else AppColor.surfaceSunken)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier.size(18.dp),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = text,
                tint = if (active) activeColor else idleColor,
                modifier = Modifier.size(18.dp)
            )
        }
        Spacer(Modifier.width(6.dp))
        Text(
            text = text,
            color = if (active) activeColor else idleColor,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            style = TextStyle(fontFeatureSettings = "tnum"),
            maxLines = 1,
            softWrap = false
        )
    }
}

// ==================== 搜索页 ====================

private const val SEARCH_HISTORY_KEY = "search_history_v1"
private const val SEARCH_PAGE_SIZE = 20

private fun readSearchHistory(prefs: android.content.SharedPreferences): List<String> =
    prefs.getString(SEARCH_HISTORY_KEY, "").orEmpty()
        .split('\u0001')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .take(10)

private fun writeSearchHistory(prefs: android.content.SharedPreferences, list: List<String>) {
    prefs.edit().putString(SEARCH_HISTORY_KEY, list.take(10).joinToString("\u0001")).apply()
}

@Composable
internal fun FeedSearchScreen(initialQuery: String = "", onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("mpfor200_search", Context.MODE_PRIVATE) }
    val keyboard = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    val token = UserManager.token
    val interactions = rememberFeedInteractions(token)

    var query by rememberSaveable { mutableStateOf(initialQuery) }
    var searchType by rememberSaveable { mutableStateOf("综合") }
    var selectedCity by rememberSaveable { mutableStateOf<String?>(null) }
    var history by remember { mutableStateOf(readSearchHistory(prefs)) }
    val searchTypes = listOf("综合", "用户", "地点")

    var posts by remember(token) { mutableStateOf(listOf<PostItem>()) }
    var total by remember(token) { mutableIntStateOf(0) }
    var page by remember(token) { mutableIntStateOf(1) }
    var hasMore by remember(token) { mutableStateOf(false) }
    var users by remember(token) { mutableStateOf(listOf<SearchUserItem>()) }
    var places by remember(token) { mutableStateOf(listOf<SearchPlaceItem>()) }

    var loading by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    var hot by remember { mutableStateOf(listOf<SearchSuggestItem>()) }
    var related by remember { mutableStateOf(listOf<SearchSuggestItem>()) }

    val gridState = rememberLazyStaggeredGridState()

    fun rememberQuery(text: String) {
        val q = text.trim()
        if (q.isEmpty()) return
        history = (listOf(q) + history.filter { it != q }).take(10)
        writeSearchHistory(prefs, history)
    }

    suspend fun loadFirstPage() {
        loading = true
        error = null
        try {
            when (searchType) {
                "用户" -> users = withContext(Dispatchers.IO) { ApiClient.api.searchUsers(query) }
                "地点" -> places = withContext(Dispatchers.IO) { ApiClient.api.searchPlaces(query) }
                else -> {
                    val before = interactions.snapshot()
                    val resp = withContext(Dispatchers.IO) {
                        ApiClient.api.searchPosts(query, 1, SEARCH_PAGE_SIZE, city = selectedCity)
                    }
                    val body = resp.body().orEmpty()
                    interactions.reconcile(body, before)
                    posts = body
                    total = resp.headers()["X-Total-Count"]?.toIntOrNull() ?: body.size
                    hasMore = resp.headers()["X-Has-More"]?.toBooleanStrictOrNull()
                        ?: (body.size >= SEARCH_PAGE_SIZE)
                    page = 1
                }
            }
            // 相关搜索：搜风格给地点、搜地点给风格，由后端按公开作品统计
            related = withContext(Dispatchers.IO) {
                runCatching { ApiClient.api.searchSuggest(query) }.getOrNull()
            }?.related.orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "搜索失败"
        } finally {
            loading = false
        }
    }

    suspend fun loadNextPage() {
        if (loading || loadingMore || !hasMore || searchType != "综合") return
        loadingMore = true
        try {
            val next = page + 1
            val before = interactions.snapshot()
            val resp = withContext(Dispatchers.IO) {
                ApiClient.api.searchPosts(query, next, SEARCH_PAGE_SIZE, city = selectedCity)
            }
            val body = resp.body().orEmpty()
            interactions.reconcile(body, before)
            val seen = posts.map { it.id }.toSet()
            posts = posts + body.filter { it.id !in seen }
            page = next
            hasMore = resp.headers()["X-Has-More"]?.toBooleanStrictOrNull()
                ?: (body.size >= SEARCH_PAGE_SIZE)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "加载更多失败"
        } finally {
            loadingMore = false
        }
    }

    // 热门标签（空关键词）只在进入页面时拉一次
    LaunchedEffect(Unit) {
        hot = withContext(Dispatchers.IO) {
            runCatching { ApiClient.api.searchSuggest("") }.getOrNull()
        }?.items.orEmpty()
    }

    // 防抖：新输入会取消上一个协程，280ms 内不再发请求
    LaunchedEffect(query, searchType, selectedCity, token) {
        if (query.isBlank() && selectedCity.isNullOrBlank()) {
            posts = emptyList()
            users = emptyList()
            total = 0
            hasMore = false
            page = 1
            error = null
            related = emptyList()
            // 「地点」是浏览型入口：没有关键词时直接给热门城市与热门地名
            if (searchType == "地点") {
                loading = true
                places = withContext(Dispatchers.IO) {
                    runCatching { ApiClient.api.searchPlaces("") }.getOrDefault(emptyList())
                }
                loading = false
            } else {
                places = emptyList()
                loading = false
            }
            return@LaunchedEffect
        }
        if (selectedCity == null) delay(280)
        loadFirstPage()
    }

    // 滑到倒数第三张自动续页（只有"综合"有分页）
    LaunchedEffect(gridState, query, searchType, hasMore) {
        snapshotFlow {
            val info = gridState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            last >= info.totalItemsCount - 3
        }
            .distinctUntilChanged()
            .collect { nearEnd -> if (nearEnd) loadNextPage() }
    }

    Box(Modifier.fillMaxSize()) {
        DynamicAmbientBackground(
            style = AmbientStyle.Page,
            modifier = Modifier.fillMaxSize()
        )
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Rounded.ArrowBack, contentDescription = "返回", tint = AppColor.textPrimary)
            }
            Spacer(modifier = Modifier.width(2.dp))
            TextField(
                value = query,
                onValueChange = {
                    query = it
                    selectedCity = null
                },
                modifier = Modifier.weight(1f).height(50.dp),
                singleLine = true,
                placeholder = {
                    val hint = when (searchType) {
                        "地点" -> "搜城市或地名，如 泰州、南京"
                        "用户" -> "搜用户名或账号 ID"
                        else -> "搜内容、风格、城市、地点、作者"
                    }
                    Text(hint, color = AppColor.textMuted, fontSize = 14.sp)
                },
                leadingIcon = { Icon(Icons.Rounded.Search, null, tint = AppColor.textMuted) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = {
                            query = ""
                            selectedCity = null
                        }) {
                            Icon(Icons.Rounded.Close, null, tint = AppColor.textSecondary)
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    rememberQuery(query)
                    keyboard?.hide()
                }),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = AppColor.surfaceRaised,
                    unfocusedContainerColor = AppColor.surface,
                    disabledContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    cursorColor = AppColor.accent,
                    focusedTextColor = AppColor.textPrimary,
                    unfocusedTextColor = AppColor.textPrimary
                ),
                shape = RoundedCornerShape(25.dp)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            searchTypes.forEach { type ->
                val selected = searchType == type
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (selected) AppColor.accentSoft else AppColor.surface)
                        .clickable {
                            searchType = type
                            if (type != "综合") selectedCity = null
                        }
                        .padding(horizontal = 18.dp, vertical = 9.dp)
                ) {
                    Text(
                        text = type,
                        color = if (selected) AppColor.accent else AppColor.textSecondary,
                        fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                    )
                }
            }
        }

        if (query.isNotBlank() && related.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("相关搜索", color = AppColor.textMuted, fontSize = 11.sp)
                related.forEach { item ->
                    SuggestionChip(item.text, item.count, AppColor.textSecondary) {
                        selectedCity = null
                        query = item.text
                        rememberQuery(item.text)
                    }
                }
            }
        }

        Spacer(Modifier.height(6.dp))

        when {
            // 综合/用户：空关键词回到落地页；地点则直接展示热门城市与热门地名
            query.isBlank() && selectedCity.isNullOrBlank() && searchType != "地点" -> SearchLanding(
                hot = hot,
                history = history,
                onPick = { text ->
                    selectedCity = null
                    query = text
                    rememberQuery(text)
                },
                onClearHistory = {
                    history = emptyList()
                    writeSearchHistory(prefs, history)
                },
                onRemoveHistory = { text ->
                    history = history.filter { it != text }
                    writeSearchHistory(prefs, history)
                }
            )

            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = AppColor.accent, strokeWidth = 2.dp)
            }

            error != null -> EmptyState(
                title = "搜索失败",
                subtitle = error.orEmpty(),
                icon = Icons.Rounded.Refresh,
                actionLabel = "重试",
                onAction = { scope.launch { loadFirstPage() } }
            )

            searchType == "综合" -> {
                Column(Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val activeCity = selectedCity
                        Text(
                            text = when {
                                activeCity != null && total > 0 -> "城市「$activeCity」· 找到 $total 条"
                                activeCity != null -> "城市「$activeCity」暂无作品"
                                total > 0 -> "找到 $total 条"
                                else -> "没有找到相关内容"
                            },
                            color = AppColor.textMuted,
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f)
                        )
                        if (activeCity != null) {
                            Text(
                                text = "搜包含该词的全部",
                                color = AppColor.accent,
                                fontSize = 12.sp,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { selectedCity = null }
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    if (posts.isEmpty()) {
                        EmptyState(
                            title = if (selectedCity != null) "「$selectedCity」暂无作品" else "没有找到「$query」",
                            subtitle = if (selectedCity != null) "可点右上角搜包含该词的全部作品" else "换个关键词，或者试试上面的相关搜索",
                            icon = Icons.Rounded.Search
                        )
                    } else {
                        LazyVerticalStaggeredGrid(
                            state = gridState,
                            columns = StaggeredGridCells.Fixed(2),
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 30.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalItemSpacing = 10.dp
                        ) {
                            items(posts, key = { "search_${it.id}" }) { post ->
                                FeedPostCard(
                                    post,
                                    interactions,
                                    onClick = {
                                        rememberQuery(query)
                                        context.startActivity(
                                            FeedPostDetailActivity.intent(context, post.id.toInt())
                                        )
                                    },
                                    flat = false
                                )
                            }
                            if (hasMore || loadingMore) {
                                item(span = StaggeredGridItemSpan.FullLine) {
                                    Box(
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (loadingMore) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                color = AppColor.textMuted,
                                                strokeWidth = 2.dp
                                            )
                                        } else {
                                            Text("上滑加载更多", color = AppColor.textMuted, fontSize = 11.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            searchType == "用户" -> {
                if (users.isEmpty()) {
                    EmptyState(title = "没有找到相关用户", icon = Icons.Rounded.Person)
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(users, key = { "search_user_${it.id}" }) { user ->
                            SearchUserCard(user) {
                                rememberQuery(query)
                                context.startActivity(
                                    UserProfileActivity.intent(context, user.id, user.username)
                                )
                            }
                        }
                    }
                }
            }

            else -> {
                if (places.isEmpty()) {
                    EmptyState(title = "没有找到相关城市或地名", icon = Icons.Rounded.Place)
                } else {
                    val cityItems = places.filter { it.kind == "city" }
                    val placeItems = places.filter { it.kind != "city" }
                    val trimmed = query.trim()
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (cityItems.isNotEmpty()) {
                            item(key = "header_cities") {
                                Text(
                                    text = if (trimmed.isEmpty()) "热门城市" else "对应城市",
                                    color = AppColor.textMuted,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(start = 4.dp, top = 2.dp, bottom = 2.dp)
                                )
                            }
                            items(cityItems, key = { "search_city_${it.name}" }) { cityItem ->
                                SearchCityCard(cityItem) {
                                    selectedCity = cityItem.name
                                    query = cityItem.name
                                    searchType = "综合"
                                    rememberQuery(cityItem.name)
                                }
                            }
                        }
                        if (placeItems.isNotEmpty()) {
                            item(key = "header_places") {
                                Text(
                                    text = if (trimmed.isEmpty()) "热门地名" else "包含「$trimmed」的地名",
                                    color = AppColor.textMuted,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(
                                        start = 4.dp,
                                        top = if (cityItems.isNotEmpty()) 8.dp else 2.dp,
                                        bottom = 2.dp
                                    )
                                )
                            }
                            items(placeItems, key = { "search_place_${it.name}" }) { place ->
                                SearchPlaceCard(place) {
                                    selectedCity = null
                                    query = place.name
                                    searchType = "综合"
                                    rememberQuery(place.name)
                                }
                            }
                        }
                    }
                }
            }
        }
        }
    }
}

/** 空关键词时的落地页：热门标签 + 搜索历史 */
@Composable
private fun SearchLanding(
    hot: List<SearchSuggestItem>,
    history: List<String>,
    onPick: (String) -> Unit,
    onClearHistory: () -> Unit,
    onRemoveHistory: (String) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 30.dp)
    ) {
        item {
            Text("热门搜索", color = AppColor.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(12.dp))
        }
        item {
            if (hot.isEmpty()) {
                Text("还没有足够的数据，先发几件作品吧", color = AppColor.textMuted, fontSize = 12.sp)
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    hot.forEach { item ->
                        SuggestionChip(
                            text = if (item.type == "style") "风格 · ${item.text}" else item.text,
                            count = item.count,
                            color = AppColor.textSecondary
                        ) { onPick(item.text) }
                    }
                }
            }
            Spacer(Modifier.height(28.dp))
        }
        item {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "搜索历史",
                    color = AppColor.textPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                if (history.isNotEmpty()) {
                    Text(
                        "清空",
                        color = AppColor.textMuted,
                        fontSize = 12.sp,
                        modifier = Modifier.clickable { onClearHistory() }.padding(6.dp)
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
        }
        if (history.isEmpty()) {
            item {
                Text("还没有搜索记录", color = AppColor.textMuted, fontSize = 12.sp)
            }
        } else {
            items(history, key = { "history_$it" }) { text ->
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { onPick(text) }.padding(vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.History, null, tint = AppColor.textDisabled, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(text, color = AppColor.textSecondary, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    IconButton(onClick = { onRemoveHistory(text) }) {
                        Icon(Icons.Rounded.DeleteOutline, null, tint = AppColor.textDisabled, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun SuggestionChip(
    text: String,
    count: Int,
    color: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(18.dp))
            .background(AppColor.surfaceRaised)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text, color = color, fontSize = 13.sp)
        if (count > 0) {
            Spacer(Modifier.width(6.dp))
            Text("$count", color = AppColor.textMuted, fontSize = 10.sp)
        }
    }
}

@Composable
private fun SearchUserCard(user: SearchUserItem, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(AppColor.surfaceRaised)
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(
            model = ApiClient.resolveImageUrl(user.avatar_url),
            contentDescription = user.username,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(46.dp).clip(CircleShape)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = user.username.ifBlank { "用户" },
                color = AppColor.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = listOf(user.account_id, "${user.post_count} 件作品")
                    .filter { it.isNotBlank() }
                    .joinToString(" · "),
                color = AppColor.textMuted,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = AppColor.textDisabled, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun SearchCityCard(place: SearchPlaceItem, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(AppColor.surfaceRaised)
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.size(44.dp).clip(CircleShape).background(AppColor.accentSoft),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.LocationCity, null, tint = AppColor.accent)
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    place.name,
                    color = AppColor.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(AppColor.accentSoft)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text("城市", color = AppColor.accent, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                }
            }
            val countText = if (place.post_count > 0) "${place.post_count} 件作品" else "暂无作品"
            val subtitle = listOf(place.province, countText)
                .filter { it.isNotBlank() }
                .joinToString(" · ")
            Text(subtitle, color = AppColor.textMuted, fontSize = 11.sp)
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = AppColor.textDisabled, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun SearchPlaceCard(place: SearchPlaceItem, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(AppColor.surfaceRaised)
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.size(44.dp).clip(CircleShape).background(AppColor.surface),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.Place, null, tint = AppColor.textSecondary)
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                place.name,
                color = AppColor.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val subtitle = listOf(place.city, "${place.post_count} 件作品")
                .filter { it.isNotBlank() }
                .joinToString(" · ")
            Text(subtitle, color = AppColor.textMuted, fontSize = 11.sp)
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = AppColor.textDisabled, modifier = Modifier.size(18.dp))
    }
}
