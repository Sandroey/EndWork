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
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.snap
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
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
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
import com.amap.api.maps.model.Marker
import com.example.mpfor200.screens.map.*
import com.example.mpfor200.screens.feed.*
import com.example.mpfor200.screens.search.*
import com.example.mpfor200.screens.vision.LocalPhotoLabelReader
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
import com.example.mpfor200.ui.glass.LiquidGlassMenuPopup
import com.example.mpfor200.ui.glass.LiquidMenuAction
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
import com.example.mpfor200.ui.components.editorialVisibleViewCount
import com.example.mpfor200.ui.components.PostCard
import com.example.mpfor200.tools.FollowManager
import com.example.mpfor200.tools.FavoriteManager
import com.example.mpfor200.ui.effects.AuthCelebrationLauncher
import com.example.mpfor200.ui.effects.LocalAuthCelebrationLauncher
import com.example.mpfor200.ui.effects.launchLoginWithCelebration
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
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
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
    private var authLauncher: AuthCelebrationLauncher? = null
    fun updateAuthLauncher(launcher: AuthCelebrationLauncher?) { authLauncher = launcher }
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
        // Capture this originating route for the eventual asynchronous 401 branch.
        val loginLauncher = authLauncher
        if (token.isBlank()) {
            launchLoginWithCelebration(context,loginLauncher)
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
                        launchLoginWithCelebration(context,loginLauncher)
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
    val offeredAuthLauncher = LocalAuthCelebrationLauncher.current
    SideEffect { state.updateAuthLauncher(offeredAuthLauncher) }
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
    var homeFilter by rememberSaveable {
        mutableStateOf(if (selectedSection == FeedSection.FOLLOWING) HomeFeedFilter.FOLLOWING else HomeFeedFilter.ALL)
    }
    val observedNotice = UserManager.consentAuthNotices.collectAsState().value
    val observedToken = UserManager.token
    val observedUser = UserManager.userId
    val observedLoggedIn = UserManager.isLoggedIn
    val sampleOwner = remember(observedNotice, observedToken, observedUser, observedLoggedIn) { Any() }
    val sampleGate = remember(sampleOwner) { HomeFeedSampleGate(sampleOwner) }
    var routeEpoch by remember(sampleOwner) { mutableStateOf(Any()) }
    var publicTicket by remember(sampleOwner) {
        mutableStateOf(if (selectedSection == FeedSection.DISCOVER && homeFilter.source == HomeFeedSource.PUBLIC)
            sampleGate.beginPublisher(sampleOwner) else null)
    }
    var hotSnapshot by remember(sampleOwner) { mutableStateOf<List<PostItem>>(emptyList()) }
    var showHomeFilterMenu by remember { mutableStateOf(false) }
    var menuMorphActive by remember { mutableStateOf(false) }
    var feedRootCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var filterTriggerBounds by remember { mutableStateOf<Rect?>(null) }
    var filterTriggerCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

    fun refreshFilterBounds() {
        val root = feedRootCoords
        val target = filterTriggerCoords
        filterTriggerBounds = if (root != null && root.isAttached && target != null && target.isAttached)
            root.localBoundingBoxOf(target, clipBounds = false) else null
    }

    fun feedAccountCurrent(): Boolean =
        UserManager.consentAuthNoticeNow() === observedNotice &&
            UserManager.token == observedToken && UserManager.userId == observedUser &&
            UserManager.isLoggedIn == observedLoggedIn

    fun leavePublicPublisher() {
        publicTicket?.let(sampleGate::retire)
        publicTicket = null
    }

    fun enterPublicPublisherIfNeeded() {
        if (selectedSection == FeedSection.DISCOVER && homeFilter.source == HomeFeedSource.PUBLIC &&
            publicTicket == null && feedAccountCurrent()) {
            publicTicket = sampleGate.beginPublisher(sampleOwner)
        }
    }

    fun selectHomeFilter(next: HomeFeedFilter) {
        showHomeFilterMenu = false
        if (selectedSection == FeedSection.LOCAL || !feedAccountCurrent() || next == homeFilter) return
        if (homeFeedSourceChanges(homeFilter, next)) {
            leavePublicPublisher()
            routeEpoch = Any()
            if (next == HomeFeedFilter.POPULAR) {
                // Freeze exactly what public pages already succeeded in loading.
                hotSnapshot = if (!observedNotice.terminal) sampleGate.freezePopular(sampleOwner) else emptyList()
            }
        }
        homeFilter = next
        selectedSection = if (next == HomeFeedFilter.FOLLOWING) FeedSection.FOLLOWING else FeedSection.DISCOVER
        enterPublicPublisherIfNeeded()
    }

    fun enterMap() {
        showHomeFilterMenu = false
        if (selectedSection == FeedSection.LOCAL) return
        sectionBeforeMap = selectedSection
        leavePublicPublisher()
        routeEpoch = Any()
        selectedSection = FeedSection.LOCAL
    }

    fun leaveMap() {
        showHomeFilterMenu = false
        onLocalModeChanged(false)
        routeEpoch = Any()
        selectedSection = sectionBeforeMap
        if (selectedSection == FeedSection.FOLLOWING) homeFilter = HomeFeedFilter.FOLLOWING
        else if (homeFilter == HomeFeedFilter.FOLLOWING) homeFilter = HomeFeedFilter.ALL
        enterPublicPublisherIfNeeded()
    }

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
        // The map itself owns the concrete-post navigation request; browsing never hides it.
        if (selectedSection != FeedSection.LOCAL) onLocalModeChanged(false)
    }
    DisposableEffect(Unit) {
        onDispose { onLocalModeChanged(false) }
    }
    DisposableEffect(sampleGate) {
        onDispose { sampleGate.close() }
    }
    BackHandler(enabled = showHomeFilterMenu) { showHomeFilterMenu = false }
    LaunchedEffect(navCompact, selectedSection, sampleOwner) { showHomeFilterMenu = false }
    val homeLifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(homeLifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP)
                showHomeFilterMenu = false
        }
        homeLifecycle.addObserver(observer)
        onDispose { homeLifecycle.removeObserver(observer) }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColor.background)
            .onGloballyPositioned { feedRootCoords = it; refreshFilterBounds() }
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
                    onOpenCameraWithStyle = onOpenCameraWithStyle,
                    reservedBottom = bottomInset,
                    onPostPanelNavigationChanged = { hidden ->
                        if (selectedSection == FeedSection.LOCAL) onLocalModeChanged(hidden)
                    }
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
                    targetState = HomeFeedRouteEntry(homeFilter.source, sampleOwner, routeEpoch, publicTicket),
                    contentKey = { it.source },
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
                ) { route ->
                    val source = route.source
                    saveableStateHolder.SaveableStateProvider(key = "feed_${source.name}") {
                        val issuedPublisher = route.publisher
                        fun sourceCurrent(): Boolean =
                            feedAccountCurrent() && selectedSection != FeedSection.LOCAL &&
                                route.matches(homeFilter.source, sampleOwner, routeEpoch)
                        val openPost: (PostItem) -> Unit = { post ->
                            if (sourceCurrent() && post.id in 1L..Int.MAX_VALUE.toLong()) onOpenPost(post.id.toInt())
                        }
                        val openMap: (PostItem) -> Unit = { post ->
                            if (sourceCurrent()) {
                                mapFocusPostId = post.id
                                enterMap()
                            }
                        }
                        when (source) {
                            HomeFeedSource.FOLLOWING -> FollowingFeed(
                                modifier = Modifier.fillMaxSize(),
                                refreshToken = refreshToken,
                                contentTopPadding = gridTopPadding,
                                contentBottomPadding = gridBottomPadding,
                                onPostClick = openPost,
                                onOpenMap = openMap,
                                sourceKey = route.epoch,
                                isSourceCurrent = { sourceCurrent() && homeFeedAllowsNetwork(source, observedLoggedIn) }
                            )
                            HomeFeedSource.PUBLIC -> DiscoverFeed(
                                modifier = Modifier.fillMaxSize(),
                                refreshToken = refreshToken,
                                contentTopPadding = gridTopPadding,
                                contentBottomPadding = gridBottomPadding,
                                onPostClick = openPost,
                                onOpenMap = openMap,
                                onCreatePost = onCreatePost,
                                sourceKey = issuedPublisher,
                                isSourceCurrent = {
                                    sourceCurrent() && homeFeedAllowsNetwork(source, observedLoggedIn) &&
                                        issuedPublisher != null && sampleGate.accepts(issuedPublisher, sampleOwner)
                                },
                                onSampleLoaded = { posts ->
                                    if (sourceCurrent() && !observedNotice.terminal && issuedPublisher != null)
                                        sampleGate.publish(issuedPublisher, sampleOwner, posts)
                                }
                            )
                            HomeFeedSource.POPULAR -> PopularFeed(
                                posts = if (route.owner === sampleOwner && feedAccountCurrent())
                                    hotSnapshot else emptyList(),
                                modifier = Modifier.fillMaxSize(),
                                contentTopPadding = gridTopPadding,
                                contentBottomPadding = gridBottomPadding,
                                onPostClick = openPost,
                                onOpenMap = openMap,
                                onOpenAll = { if (sourceCurrent()) selectHomeFilter(HomeFeedFilter.ALL) }
                            )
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
                    onMenuClick = {
                        if (selectedSection == FeedSection.LOCAL) showAiAssistant = true
                        else if (!navCompact && filterTriggerCoords?.isAttached == true &&
                            filterTriggerBounds != null && feedAccountCurrent()) showHomeFilterMenu = !showHomeFilterMenu
                    },
                    homeFilter = homeFilter,
                    menuMorphActive = menuMorphActive,
                    onMenuPositioned = { coords ->
                        filterTriggerCoords = coords
                        refreshFilterBounds()
                    },
                    onSearchClick = onOpenSearch,
                    // 中线地图：首页 ⇄ 地图 的同一个按钮（在地图里变成「回首页」）
                    onMapClick = {
                        if (selectedSection == FeedSection.LOCAL) leaveMap() else enterMap()
                    },
                    inMap = selectedSection == FeedSection.LOCAL
                )
            }
        }

        // 发布入口已移到下方导航条最右侧（navigation/NavOverlay 里的 PostEntryButton）：
        // 收起态是独立圆形按钮，下滑时展开成圆角矩形文字按钮，所以页面里不再放悬浮 FAB。

        if (selectedSection != FeedSection.LOCAL || menuMorphActive) {
            val view = LocalView.current
            val menuItems = HomeFeedFilter.entries.map { filter ->
                LiquidMenuAction(
                    label = filter.label,
                    icon = if (homeFilter == filter) Icons.Rounded.Check else when (filter) {
                        HomeFeedFilter.ALL -> Icons.Rounded.Home
                        HomeFeedFilter.FOLLOWING -> Icons.Rounded.Person
                        HomeFeedFilter.LATEST -> Icons.Rounded.AccessTime
                        HomeFeedFilter.POPULAR -> Icons.Rounded.LocalFireDepartment
                    },
                    tint = if (homeFilter == filter) AppColor.accent else null,
                    selected = homeFilter == filter
                ) { selectHomeFilter(filter) }
            }
            LiquidGlassMenuPopup(
                expanded = showHomeFilterMenu && selectedSection != FeedSection.LOCAL,
                anchorBounds = filterTriggerBounds,
                backdrop = feedBackdrop,
                items = menuItems,
                triggerIcon = Icons.Rounded.MoreHoriz,
                triggerIconSize = 18.dp,
                triggerIconTint = AppColor.textPrimary,
                onToggleTrigger = {
                    if (!navCompact && selectedSection != FeedSection.LOCAL && feedAccountCurrent()) {
                        AppHaptics.lightTap(view)
                        showHomeFilterMenu = !showHomeFilterMenu
                    }
                },
                onDismiss = { showHomeFilterMenu = false },
                onMorphActiveChange = { menuMorphActive = it },
                pageBg = AppColor.background,
                menuWidth = 212.dp,
                itemHeight = 48.dp,
                triggerContentDescription = "作品筛选，当前${homeFilter.label}",
                modifier = Modifier.zIndex(8f)
            )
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
    homeFilter: HomeFeedFilter = HomeFeedFilter.ALL,
    menuMorphActive: Boolean = false,
    onMenuPositioned: (LayoutCoordinates) -> Unit = {},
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
                if (inMap) {
                    BarIcon(
                        icon = Icons.Rounded.Menu,
                        description = "导航",
                        onClick = onMenuClick,
                        modifier = Modifier.align(Alignment.CenterStart)
                    )
                } else {
                    val view = LocalView.current
                    IconButton(
                        onClick = { AppHaptics.lightTap(view); onMenuClick() },
                        enabled = !menuMorphActive,
                        modifier = Modifier.align(Alignment.CenterStart).size(48.dp)
                    ) {
                        Box(
                            modifier = Modifier.size(36.dp)
                                .onGloballyPositioned(onMenuPositioned)
                                .graphicsLayer { alpha = if (menuMorphActive) 0f else 1f },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier.size(23.dp)
                                    .border(1.5.dp, AppColor.textPrimary, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreHoriz,
                                    contentDescription = "作品筛选，当前${homeFilter.label}",
                                    tint = AppColor.textPrimary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }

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
    load: suspend (page: Int) -> List<PostItem>,
    sourceKey: Any? = null,
    isSourceCurrent: () -> Boolean = { true },
    onSampleLoaded: (List<PostItem>) -> Unit = {}
) {
    val token = UserManager.token
    val interactions = rememberFeedInteractions(token)
    var posts by remember(token, sourceKey) { mutableStateOf(listOf<PostItem>()) }
    /** 是否成功加载过至少一次。没成功过就一直转圈，不显示空态 */
    var loadedOnce by remember(token, sourceKey) { mutableStateOf(false) }
    var attempt by remember(token, sourceKey) { mutableIntStateOf(0) }

    // ---- 分页状态 ----
    var nextPage by remember(token, sourceKey) { mutableIntStateOf(2) }     // 第 1 页由首屏加载负责
    var endReached by remember(token, sourceKey) { mutableStateOf(false) }  // 已经到底
    var loadingMore by remember(token, sourceKey) { mutableStateOf(false) }
    val listState = rememberLazyListState()
    var requestEpoch by remember(token, sourceKey) { mutableStateOf(Any()) }
    var firstPagePending by remember(token, sourceKey) { mutableStateOf(false) }
    fun requestCurrent(epoch: Any) = requestEpoch === epoch && isSourceCurrent() && token == UserManager.token

    suspend fun loadMore() {
        val issued = requestEpoch
        if (!requestCurrent(issued) || firstPagePending || loadingMore || endReached || !loadedOnce) return
        loadingMore = true
        try {
            val beforeRequest = interactions.snapshot()
            val more = load(nextPage)
            currentCoroutineContext().ensureActive()
            if (!requestCurrent(issued)) return
            if (more.isEmpty()) {
                endReached = true          // 空页 = 到底
            } else {
                // 去重：并发点赞/发布可能导致同一条出现在两页交界
                val existing = posts.map { it.id }.toSet()
                val fresh = more.filterNot { it.id in existing }
                interactions.reconcile(fresh, beforeRequest)
                posts = posts + fresh
                onSampleLoaded(posts)
                nextPage += 1
                if (more.size < PAGE_SIZE) endReached = true
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            // 失败不清空已有内容，下次滑到底再试
        } finally {
            if (requestEpoch === issued) loadingMore = false
        }
    }

    // 登录身份变化后重新拉取点赞和收藏标记。
    // refreshToken 变化（发布成功后回来）或静默重试也会重新拉取第一页。
    // 失败时【不显示任何报错】：隔 2.5 秒自己再试，服务一回来列表就出现了。
    LaunchedEffect(refreshToken, attempt, token, sourceKey) {
        if (!isSourceCurrent()) return@LaunchedEffect
        val issued = Any()
        requestEpoch = issued
        firstPagePending = true
        loadingMore = false
        val beforeRequest = interactions.snapshot()
        val result = try { Result.success(load(1)) } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) { Result.failure(error) }
        currentCoroutineContext().ensureActive()
        if (!requestCurrent(issued)) return@LaunchedEffect
        firstPagePending = false
        result.onSuccess {
            interactions.reconcile(it, beforeRequest)
            posts = it
            onSampleLoaded(posts)
            loadedOnce = true
            nextPage = 2
            endReached = it.size < PAGE_SIZE
        }
        if (result.isFailure) {
            delay(2500)
            if (requestCurrent(issued)) attempt += 1
        }
    }

    // 滑到接近底部就自动续拉；底部会先显示「向上滑，继续加载」的提示条
    val shouldLoadMore by remember(token, sourceKey) {
        derivedStateOf {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            posts.isNotEmpty() && last >= posts.size - 2
        }
    }
    LaunchedEffect(shouldLoadMore, posts.size, token, sourceKey, firstPagePending) {
        if (shouldLoadMore && !firstPagePending) loadMore()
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
                            onOpenMap = onOpenMap,
                            editorial = true
                        )
                        if (index != posts.lastIndex) {
                            HorizontalDivider(
                                thickness = 0.6.dp,
                                color = AppColor.divider,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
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
    onCreatePost: () -> Unit = {},
    sourceKey: Any? = null,
    isSourceCurrent: () -> Boolean = { true },
    onSampleLoaded: (List<PostItem>) -> Unit = {}
) {
    val bearer = if (UserManager.isLoggedIn) "Bearer ${UserManager.token}" else null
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
                token = bearer,
                page = it,
                limit = PAGE_SIZE
            )
        },
        sourceKey = sourceKey,
        isSourceCurrent = isSourceCurrent,
        onSampleLoaded = onSampleLoaded
    )
}

@Composable
private fun FollowingFeed(
    modifier: Modifier = Modifier,
    refreshToken: Int = 0,
    contentTopPadding: Dp = 88.dp,
    contentBottomPadding: Dp = 128.dp,
    onPostClick: (PostItem) -> Unit,
    onOpenMap: (PostItem) -> Unit = {},
    sourceKey: Any? = null,
    isSourceCurrent: () -> Boolean = { true }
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
    val bearer = "Bearer ${UserManager.token}"
    PostGridSection(
        modifier = modifier,
        refreshToken = refreshToken,
        contentTopPadding = contentTopPadding,
        contentBottomPadding = contentBottomPadding,
        emptyTitle = "还没有关注动态",
        emptySubtitle = "去「发现」看看，找到想关注的人",
        onPostClick = onPostClick,
        onOpenMap = onOpenMap,
        load = { page -> ApiClient.api.getFollowingPosts(bearer, page = page, limit = PAGE_SIZE) },
        sourceKey = sourceKey,
        isSourceCurrent = isSourceCurrent
    )
}

@Composable
private fun PopularFeed(
    posts: List<PostItem>,
    modifier: Modifier,
    contentTopPadding: Dp,
    contentBottomPadding: Dp,
    onPostClick: (PostItem) -> Unit,
    onOpenMap: (PostItem) -> Unit,
    onOpenAll: () -> Unit
) {
    // A static, already loaded public snapshot: no loader, retry, live ranking
    // or near-end pagination effect belongs to this view.
    val interactions = rememberFeedInteractions(UserManager.token)
    if (posts.isEmpty()) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            EmptyState(title = "还没有已加载的公开作品",
                subtitle = "先查看全部，再按已加载作品的点赞和浏览量排序",
                actionLabel = "查看全部", onAction = onOpenAll)
        }
        return
    }
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(top = contentTopPadding, bottom = contentBottomPadding)
    ) {
        item(key = "popular_sample_scope") {
            Text(
                "已加载${posts.size}条作品 · 按点赞/浏览量",
                color = AppColor.textSecondary, fontSize = FontSize.caption,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
        itemsIndexed(posts, key = { _, post -> post.id }) { index, post ->
            Column {
                FeedPostCard(post = post, interactions = interactions,
                    onClick = { onPostClick(post) }, onOpenMap = onOpenMap, editorial = true)
                if (index != posts.lastIndex) HorizontalDivider(
                    thickness = 0.6.dp, color = AppColor.divider,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                )
            }
        }
    }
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
    flat: Boolean = true,
    editorial: Boolean = false
) {
    val displayed = interactions.display(post)
    var followed by remember(post.id, post.followed) {
        mutableStateOf(post.followed || FollowManager.isFollowed(post.user_id))
    }
    var followBusy by remember(post.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val loginLauncher = LocalAuthCelebrationLauncher.current
    val view = LocalView.current

    /** 没登录时统一走登录页：点赞/收藏/关注都依赖 token，静默失败最难排查 */
    fun requireLogin(): Boolean {
        if (UserManager.isLoggedIn) return true
        launchLoginWithCelebration(context,loginLauncher)
        return false
    }

    PostCard(
        post = displayed,
        onClick = onClick,
        onOpenMap = onOpenMap,
        flat = flat,
        editorial = editorial,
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
            val like: @Composable () -> Unit = {
                PostActionIcon(
                    icon = if (editorial) {
                        if (displayed.liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder
                    } else {
                        if (displayed.liked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder
                    },
                    tint = if (displayed.liked) AppColor.danger else AppColor.textSecondary,
                    count = displayed.like_count,
                    description = if (displayed.liked) "取消点赞" else "点赞",
                    enabled = !interactions.isPending(post.id, FeedInteraction.LIKE),
                    haptic = false,
                    editorial = editorial,
                    onClick = {
                        AppHaptics.like(view, liked = !displayed.liked)
                        interactions.toggle(post.id, FeedInteraction.LIKE)
                    }
                )
            }
            val comment: @Composable () -> Unit = {
                PostActionIcon(
                    icon = Icons.Rounded.ChatBubbleOutline,
                    tint = AppColor.textSecondary,
                    count = displayed.comment_count,
                    description = "评论",
                    editorial = editorial,
                    onClick = onClick
                )
            }
            // Home editorial order; search and all other cards keep their old ordering.
            if (editorial) { comment(); like() } else { like(); comment() }
            PostActionIcon(
                icon = if (displayed.favorited) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                tint = if (displayed.favorited) AppColor.accent else AppColor.textSecondary,
                count = displayed.favorite_count,
                description = if (displayed.favorited) "取消收藏" else "收藏",
                enabled = !interactions.isPending(post.id, FeedInteraction.FAVORITE),
                haptic = false,
                editorial = editorial,
                onClick = {
                    AppHaptics.tap(view)
                    interactions.toggle(post.id, FeedInteraction.FAVORITE)
                }
            )
            if (editorial) editorialVisibleViewCount(post.view_count)?.let { count ->
                // Read-only server number. Scrolling/displaying a card never increments it.
                PostActionIcon(
                    icon = Icons.Rounded.Visibility,
                    tint = AppColor.textSecondary,
                    count = count,
                    description = "浏览次数",
                    editorial = true
                )
            }
        }
    )
}

private data class ClosingMapPanel(val ticket: MapPanelExit, val state: MapCState, val detail: PostItem?)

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
    onOpenCameraWithStyle: (Int) -> Unit = {},
    reservedBottom: Dp = 0.dp,
    onPostPanelNavigationChanged: ((Boolean) -> Unit)? = null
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
    var mapState by remember { mutableStateOf(MapCState()) }
    val selectedPost = mapState.post
    val postScope = mapState.sheet.postScope
    val accountToken = UserManager.token
    var postDetail by remember(postScope, accountToken) { mutableStateOf<PostItem?>(null) }
    var exitingState by remember { mutableStateOf<ClosingMapPanel?>(null) }
    var sheetDragging by remember { mutableStateOf(false) }
    var sheetDeltaDp by remember { mutableFloatStateOf(0f) }
    var guidedAutoPending by remember { mutableStateOf(reservedBottom == 0.dp && autoLocate) }
    var locating by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val dark = AppColor.isDark
    val localBackdrop = backdrop
    val thumbnailOrigin = com.example.mpfor200.BuildConfig.IMAGE_BASE_URL.ifBlank { ApiClient.baseUrl }
    val thumbnailLoader = remember(thumbnailOrigin) { MapThumbnailMarkerLoader(thumbnailOrigin) }
    DisposableEffect(thumbnailLoader) { onDispose { thumbnailLoader.close() } }
    val rootHosted = onPostPanelNavigationChanged != null
    val latestNavRequest by rememberUpdatedState(onPostPanelNavigationChanged)
    val systemNavBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    DisposableEffect(Unit) { onDispose { latestNavRequest?.invoke(false) } }
    SideEffect {
        // The existing root overlay alone changes visibility, not this map's mounted content.
        latestNavRequest?.invoke(mapPostPanelGrounded(rootHosted, mapState.sheet, exitingState?.ticket))
    }

    fun updateMap(next: MapCState) {
        val previous = mapState
        if (next === previous) return
        val wasGrounded = mapPostPanelGrounded(rootHosted, previous.sheet, exitingState?.ticket)
        val closing = mapPanelExit(previous.sheet, next.sheet)
        if (next.sheet.selectionGeneration != previous.sheet.selectionGeneration || closing != null) {
            sheetDragging = false
            sheetDeltaDp = 0f
            exitingState = closing?.let { ClosingMapPanel(it, previous, postDetail) }
        }
        mapState = next
        val grounded = mapPostPanelGrounded(rootHosted, next.sheet, exitingState?.ticket)
        if (wasGrounded != grounded) latestNavRequest?.invoke(grounded)
    }

    fun chooseMarker(tap: MapMarkerTap) {
        val next = mapState.tap(tap)
        if (next !== mapState) guidedAutoPending = false
        updateMap(next)
    }

    fun moveSheet(event: MapSheetEvent) { updateMap(mapState.move(event)) }

    fun selectVisiblePost(id: Long, expand: Boolean): Boolean {
        val mirror = mapState.mirror ?: return false
        val group = mirror.groups.singleOrNull { id in it.key.postIds } ?: return false
        if (mirror.postsById[id] == null) return false
        var next = mapState.tap(MapMarkerTap(mirror.generation, group.key))
        // Only a deliberate focus action on this exact known post can select a cluster member.
        val cluster = next.sheet.clusterScope
        if (cluster != null && expand) next = next.choose(cluster, id)
        if (expand && next.post?.id == id) next = next.move(MapSheetEvent.Expand(next.sheet.selectionGeneration))
        updateMap(next)
        return if (expand) next.post?.id == id else next.sheet.target != null
    }

    BackHandler(enabled = mapState.sheet.anchor != MapSheetAnchor.HIDDEN) {
        guidedAutoPending = false
        moveSheet(MapSheetEvent.Back)
    }

    LaunchedEffect(postScope, accountToken) {
        val frozen = postScope ?: return@LaunchedEffect
        val loaded = try {
            withContext(Dispatchers.IO) { ApiClient.api.getPost(frozen.postId, "Bearer $accountToken") }
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { null }
        currentCoroutineContext().ensureActive()
        if (mapState.sheet.accepts(frozen) && UserManager.token == accountToken &&
            loaded?.id == frozen.postId
        ) postDetail = loaded
    }

    val nearby = remember(mapState.mirror, myLat, myLng) {
        val mirror = mapState.mirror
        val groups = mirror?.groups.orEmpty()
        val lat = myLat
        val lng = myLng
        if (lat == null || lng == null) groups else groups.sortedBy { group ->
            val post = mirror?.postsById?.get(group.anchorPostId)
            if (post == null) Float.MAX_VALUE else {
                val distance = FloatArray(1)
                android.location.Location.distanceBetween(lat, lng, post.latitude, post.longitude, distance)
                distance[0]
            }
        }
    }
    val nearbyIndex = nearby.indexOfFirst { group ->
        when (val target = mapState.sheet.target) {
            is MapSheetTarget.Post -> target.postId in group.key.postIds
            is MapSheetTarget.Cluster -> target.key == group.key
            null -> false
        }
    }

    fun stepPoint(delta: Int) {
        val mirror = mapState.mirror ?: return
        if (nearby.isEmpty()) return
        val next = if (nearbyIndex < 0) {
            if (delta > 0) 0 else nearby.lastIndex
        } else (nearbyIndex + delta + nearby.size) % nearby.size
        chooseMarker(MapMarkerTap(mirror.generation, nearby[next].key))
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    var fetchJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var fetchGeneration by remember { mutableLongStateOf(0L) }
    fun nextFetchGeneration(): Long { fetchGeneration += 1; return fetchGeneration }

    /** The public viewport sample is replaced only by its own latest request. */
    suspend fun fetchForBounds(minLat: Double, minLng: Double, maxLat: Double, maxLng: Double,
                               generation: Long = nextFetchGeneration()) {
        try {
            val result = withContext(Dispatchers.IO) {
                ApiClient.api.getMapPosts(minLat = minLat, maxLat = maxLat,
                    minLng = minLng, maxLng = maxLng, limit = 300)
            }
            currentCoroutineContext().ensureActive()
            if (generation != fetchGeneration) return
            mapPosts = if (result.size <= MAX_PROJECTED_MAP_POSTS) result else emptyList()
            onMarkersAvailable?.invoke(result.size <= MAX_PROJECTED_MAP_POSTS)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (generation == fetchGeneration) {
                mapPosts = emptyList()
                if (onMarkersAvailable != null) onMarkersAvailable(false)
                else Toast.makeText(context, "地图已打开，作品点位暂时无法加载", Toast.LENGTH_SHORT).show()
            }
        } finally {
            if (generation == fetchGeneration) loading = false
        }
    }

    LaunchedEffect(Unit) {
        loading = true
        // Existing location path only. Without a fix, the SDK's visible region is used, not a world request.
        val fix = if (autoLocate) LocationHelper.locateDetailed(context, timeoutMs = 5000L) else null
        if (fix != null && !fix.isCoarse) {
            myLat = fix.latitude
            myLng = fix.longitude
            fetchForBounds((fix.latitude - 0.06).coerceAtLeast(-90.0), (fix.longitude - 0.06).coerceAtLeast(-180.0),
                (fix.latitude + 0.06).coerceAtMost(90.0), (fix.longitude + 0.06).coerceAtMost(180.0))
        }
    }

    // Existing deliberate focus from a post may center it; open only after it is a valid mirrored member.
    val explicitFocusPost = focusPostId?.let { id -> mapPosts.firstOrNull { it.id == id } }
    LaunchedEffect(focusPostId, mapState.mirror?.generation) {
        val target = focusPostId ?: return@LaunchedEffect
        if (selectVisiblePost(target, expand = true)) {
            guidedAutoPending = false
            onFocusConsumed()
        }
    }
    // Guided standalone map retains initial nearby selection, but never auto-picks a cluster member.
    LaunchedEffect(mapState.mirror?.generation) {
        if (guidedAutoPending && nearby.isNotEmpty()) {
            val mirror = mapState.mirror ?: return@LaunchedEffect
            guidedAutoPending = false
            chooseMarker(MapMarkerTap(mirror.generation, nearby.first().key))
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(AppColor.background)
    ) {
        val grounded = mapPostPanelGrounded(rootHosted, mapState.sheet, exitingState?.ticket)
        val layout = mapPanelLayout(maxHeight.value, reservedBottom.value, systemNavBottom.value, grounded)
        val fullHeight = layout.fullHeightDp.dp
        val halfHeight = layout.halfHeightDp.dp
        val anchor = mapState.sheet.anchor
        val baseHeight = when (anchor) {
            MapSheetAnchor.HIDDEN -> 0.dp
            MapSheetAnchor.HALF -> halfHeight
            MapSheetAnchor.EXPANDED -> fullHeight
        }
        val dragHeight = if (sheetDragging) (baseHeight - sheetDeltaDp.dp).coerceIn(0.dp, fullHeight) else baseHeight
        val sheetHeight by animateDpAsState(dragHeight,
            animationSpec = if (sheetDragging) snap() else spring(dampingRatio = .88f, stiffness = 380f),
            label = "map_sheet_height")
        val controlsLift = sheetHeight.coerceAtLeast(0.dp)
        val closeGeneration = mapState.sheet.selectionGeneration
        LaunchedEffect(anchor, closeGeneration, sheetHeight <= 0.dp) {
            val closing = exitingState ?: return@LaunchedEffect
            if (mapCanFinishPanelExit(mapState.sheet, closing.ticket, closeGeneration, sheetHeight.value)) {
                exitingState = null
                latestNavRequest?.invoke(false)
            }
        }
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
                explicitFocusPost = explicitFocusPost,
                loader = thumbnailLoader,
                onMirrorPublished = { mirror -> updateMap(mapState.publish(mirror)) },
                onMarkerClick = ::chooseMarker,
                onCameraMotionStarted = {
                    fetchJob?.cancel()
                    nextFetchGeneration()
                },
                centerLat = myLat,
                centerLng = myLng,
                recenterTick = recenterTick,
                onBoundsChanged = { minLat, minLng, maxLat, maxLng ->
                    fetchJob?.cancel()
                    val generation = nextFetchGeneration()
                    fetchJob = scope.launch {
                        kotlinx.coroutines.delay(320) // 防抖：等地图停稳再请求
                        fetchForBounds(minLat, minLng, maxLat, maxLng, generation)
                    }
                }
            )
        }
        val glassTint = AppColor.backgroundElevated.copy(alpha = if (dark) 0.56f else 0.62f)
        val glassText = AppColor.textPrimary
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                // 提到卡片之上：卡片是后绘制的，不提层时它的顶边会把这一行盖住，
                // 表现就是"定位按钮点不动"（点击被卡片吃掉了）
                .zIndex(1f)
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(
                    bottom = layout.controlsBottomBaseDp.dp + controlsLift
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
                            nearbyIndex >= 0 -> "${nearbyIndex + 1} / ${nearby.size} 组"
                            else -> "${nearby.size} 组点位"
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
                                if (reservedBottom == 0.dp && autoLocate) guidedAutoPending = true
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
        val leaving = anchor == MapSheetAnchor.HIDDEN
        val outgoing = exitingState?.takeIf { mapPanelExitIsCurrent(mapState.sheet, it.ticket) }
        val rendered = if (leaving) outgoing?.state else mapState
        if (rendered != null && (sheetHeight > 1.dp || (sheetDragging && !leaving))) {
            val frozenSheet = rendered.sheet
            val interactive = !leaving
            fun dragProgress(deltaDp: Float) {
                if (interactive && mapState.sheet.selectionGeneration == frozenSheet.selectionGeneration) {
                    sheetDragging = true
                    sheetDeltaDp = deltaDp
                }
            }
            fun dragFinished(deltaDp: Float, cancelled: Boolean) {
                if (!interactive || mapState.sheet.selectionGeneration != frozenSheet.selectionGeneration) return
                val travelDp = if (deltaDp > 0f && frozenSheet.anchor == MapSheetAnchor.HALF) halfHeight.value
                    else (fullHeight - halfHeight).coerceAtLeast(halfHeight * .3f).value
                val event = mapSheetDragEvent(frozenSheet, deltaDp, travelDp, cancelled)
                sheetDragging = false
                sheetDeltaDp = 0f
                event?.let(::moveSheet)
            }
            val insetModifier = Modifier.align(Alignment.BottomCenter).padding(bottom = layout.outerBottomDp.dp)
            key(frozenSheet.selectionGeneration) {
                val post = rendered.post
                val cluster = frozenSheet.clusterScope
                if (post != null) {
                    val frozenScope = requireNotNull(frozenSheet.postScope)
                    LocalPostSheet(modifier = insetModifier, post = post,
                        detail = if (leaving) outgoing?.detail else postDetail,
                        expanded = frozenSheet.anchor == MapSheetAnchor.EXPANDED,
                        interactive = interactive, onDrag = ::dragProgress, onDragFinished = ::dragFinished,
                        onExpand = { if (interactive) moveSheet(MapSheetEvent.Expand(frozenSheet.selectionGeneration)) },
                        onCollapse = { if (interactive) moveSheet(MapSheetEvent.Collapse(frozenSheet.selectionGeneration)) },
                        onClose = { if (interactive) moveSheet(MapSheetEvent.Close(frozenSheet.selectionGeneration)) },
                        height = sheetHeight.coerceAtLeast(1.dp), grounded = grounded,
                        systemContentBottom = layout.contentSystemInsetDp.dp,
                        backdrop = localBackdrop, thumbnailOrigin = thumbnailOrigin,
                        thumbnailLoader = thumbnailLoader, mirrorGeneration = rendered.mirror?.generation ?: 0L,
                        canFetchThumbnail = interactive && rendered.mirror?.postsById?.get(post.id) == post,
                        selectionStillCurrent = { mapState.sheet.accepts(frozenScope) && UserManager.token == accountToken },
                        onSameStyle = { index ->
                            if (mapState.sheet.accepts(frozenScope) && UserManager.token == accountToken) onOpenCameraWithStyle(index)
                        })
                } else if (cluster != null) {
                    LocalClusterSheet(modifier = insetModifier, selection = cluster,
                        members = rendered.selected, membersCurrent = interactive && rendered.clusterCurrent,
                        interactive = interactive,
                        height = sheetHeight.coerceAtLeast(1.dp), thumbnailOrigin = thumbnailOrigin,
                        thumbnailLoader = thumbnailLoader, mirrorGeneration = rendered.mirror?.generation ?: 0L,
                        onDrag = ::dragProgress, onDragFinished = ::dragFinished,
                        onClose = { if (interactive) moveSheet(MapSheetEvent.Close(cluster.selectionGeneration)) },
                        onMember = { id -> if (interactive) updateMap(mapState.choose(cluster, id)) })
                }
            }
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
    explicitFocusPost: MapPostResponse?,
    loader: MapThumbnailMarkerLoader,
    onMirrorPublished: (MapPublishedMirror) -> Unit,
    onMarkerClick: (MapMarkerTap) -> Unit,
    onCameraMotionStarted: () -> Unit,
    centerLat: Double? = null,
    centerLng: Double? = null,
    recenterTick: Int = 0,
    onBoundsChanged: (Double, Double, Double, Double) -> Unit = { _, _, _, _ -> }
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val colors = AppColor
    val mapType = if (colors.isDark) AMap.MAP_TYPE_NIGHT else AMap.MAP_TYPE_NORMAL
    val density = LocalDensity.current
    val markerEdge = with(density) { 64.dp.roundToPx() }.coerceIn(48, 192)
    val thumbEdge = with(density) { 72.dp.roundToPx() }.coerceIn(48, 192)
    val collisionDistance = with(density) { 60.dp.toPx().toDouble() }
    val markerColors = MapMarkerColors(colors.backgroundElevated.toArgb(), colors.placeholder.toArgb(),
        colors.stroke.toArgb(), colors.accent.toArgb(), colors.accentOn.toArgb(), colors.textMuted.toArgb())
    val thumbnailOrigin = com.example.mpfor200.BuildConfig.IMAGE_BASE_URL.ifBlank { ApiClient.baseUrl }

    val latestReady by rememberUpdatedState(onReady)
    val latestBounds by rememberUpdatedState(onBoundsChanged)
    val latestPublish by rememberUpdatedState(onMirrorPublished)
    val latestTap by rememberUpdatedState(onMarkerClick)
    val latestMotionStarted by rememberUpdatedState(onCameraMotionStarted)
    val latestSelectedId by rememberUpdatedState(selectedPost?.id)

    var mapInitialized by remember { mutableStateOf(false) }
    var aMap by remember { mutableStateOf<AMap?>(null) }
    var viewportWidth by remember { mutableIntStateOf(0) }
    var viewportHeight by remember { mutableIntStateOf(0) }
    var cameraMoving by remember { mutableStateOf(false) }
    var cameraRevision by remember { mutableLongStateOf(0L) }
    var mirrorGeneration by remember { mutableLongStateOf(0L) }
    var publishedMirror by remember { mutableStateOf<MapPublishedMirror?>(null) }
    val markers = remember { mutableMapOf<String, Marker>() }
    var highlightedId by remember { mutableStateOf<Long?>(null) }
    var didInitialFit by remember { mutableStateOf(false) }

    val mapContainer = remember {
        FrameLayout(context).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
    }
    DisposableEffect(lifecycleOwner, loader) {
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            runCatching {
                when (event) {
                    Lifecycle.Event.ON_RESUME -> (mapContainer.getChildAt(0) as? TextureMapView)?.onResume()
                    Lifecycle.Event.ON_PAUSE -> (mapContainer.getChildAt(0) as? TextureMapView)?.onPause()
                    Lifecycle.Event.ON_DESTROY -> (mapContainer.getChildAt(0) as? TextureMapView)?.onDestroy()
                    else -> Unit
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)

            markers.clear()
            runCatching { (mapContainer.getChildAt(0) as? TextureMapView)?.apply { onPause(); onDestroy() } }
        }
    }

    fun mapPosition(post: MapPostResponse): LatLng? {
        if (!post.latitude.isFinite() || !post.longitude.isFinite() ||
            post.latitude !in -90.0..90.0 || post.longitude !in -180.0..180.0 ||
            (post.latitude == 0.0 && post.longitude == 0.0)) return null
        val (lat, lng) = com.example.mpfor200.tools.CoordConv.wgs84ToGcj02(post.latitude, post.longitude)
        return if (lat.isFinite() && lng.isFinite()) LatLng(lat, lng) else null
    }
    fun readVisibleBounds(map: AMap) {
        try {
            val region = map.projection.visibleRegion.latLngBounds
            // The map projection is GCJ-02 while the existing public posts API stores WGS-84.
            val sw = region.southwest
            val ne = region.northeast
            if (sw.longitude > ne.longitude) return
            val corners = listOf(sw.latitude to sw.longitude, sw.latitude to ne.longitude,
                ne.latitude to sw.longitude, ne.latitude to ne.longitude)
                .map { (lat, lng) -> com.example.mpfor200.tools.CoordConv.gcj02ToWgs84(lat, lng) }
            if (corners.any { !it.first.isFinite() || !it.second.isFinite() }) return
            latestBounds(corners.minOf { it.first }.coerceIn(-90.0, 90.0),
                corners.minOf { it.second }.coerceIn(-180.0, 180.0),
                corners.maxOf { it.first }.coerceIn(-90.0, 90.0),
                corners.maxOf { it.second }.coerceIn(-180.0, 180.0))
        } catch (_: Exception) { Log.w("LocalMap", "viewport unavailable") }
    }
    fun thumbKey(post: MapPostResponse): MapThumbKey? =
        publicMapThumbnailUrl(post.thumbnail_url, thumbnailOrigin)?.let { MapThumbKey(it, thumbEdge) }
    fun markerIcon(group: MapMarkerGroup, mirror: MapPublishedMirror): Bitmap {
        val photos = group.previews.mapNotNull { preview ->
            val post = mirror.postsById[preview.postId] ?: return@mapNotNull null
            loader.cached(thumbKey(post))?.let { preview.postId to it }
        }.toMap()
        return renderMapThumbnailMarker(group, photos, markerEdge, markerColors,
            latestSelectedId?.let { it in group.key.postIds } == true)
    }
    fun updateMarkerIcon(group: MapMarkerGroup, mirror: MapPublishedMirror) {
        markers[group.key.stableId]?.setIcon(BitmapDescriptorFactory.fromBitmap(markerIcon(group, mirror)))
    }

    LaunchedEffect(centerLat, centerLng, aMap, recenterTick) {
        val map = aMap ?: return@LaunchedEffect
        val lat = centerLat ?: return@LaunchedEffect
        val lng = centerLng ?: return@LaunchedEffect
        if (lat == 0.0 && lng == 0.0) return@LaunchedEffect
        runCatching {
            val (gLat, gLng) = com.example.mpfor200.tools.CoordConv.wgs84ToGcj02(lat, lng)
            map.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(gLat, gLng), 13f))
        }
    }

    val cameraTarget = explicitFocusPost ?: selectedPost
    LaunchedEffect(cameraTarget?.id, aMap) {
        val map = aMap ?: return@LaunchedEffect
        val post = cameraTarget ?: return@LaunchedEffect
        val position = mapPosition(post) ?: return@LaunchedEffect
        runCatching {
            val zoom = map.cameraPosition.zoom.takeIf { it.isFinite() } ?: 12f
            map.animateCamera(CameraUpdateFactory.newLatLngZoom(position,
                if (explicitFocusPost != null) maxOf(12f, zoom) else zoom), 300, null)
        }
    }

    LaunchedEffect(posts, aMap, mapInitialized, viewportWidth, viewportHeight, cameraRevision, markerColors) {
        val map = aMap ?: return@LaunchedEffect
        if (!mapInitialized || (cameraMoving && posts.isNotEmpty())) return@LaunchedEffect
        val generation = ++mirrorGeneration
        val actualZoom = runCatching { map.cameraPosition.zoom.toDouble() }.getOrDefault(Double.NaN)
        val input = MapClusterInput(generation, actualZoom,
            viewportWidth, viewportHeight, collisionDistance)
        val rows = if (posts.size > MAX_PROJECTED_MAP_POSTS) emptyList() else posts.map { post ->
            val position = mapPosition(post)
            val screen = position?.let { runCatching { map.projection.toScreenLocation(it) }.getOrNull() }
            MapProjectedPublicRow(post, ProjectedMapPost(post.id,
                screen?.x?.toDouble() ?: Double.NaN, screen?.y?.toDouble() ?: Double.NaN,
                thumbKey(post) != null))
        }
        val result = MapMarkerClusters.cluster(input, rows.map { it.projected })
        val candidate = MapPublishedMirror.from(input, result, rows)
        // A mirror describes only successfully installed markers: failed overlays cannot receive taps.
        val installed = mutableListOf<MapMarkerGroup>()
        for (group in candidate.groups) {
            val post = candidate.postsById[group.anchorPostId] ?: continue
            val position = mapPosition(post) ?: continue
            try {
                val descriptor = BitmapDescriptorFactory.fromBitmap(markerIcon(group, candidate))
                val marker = markers[group.key.stableId]?.apply {
                    setPosition(position)
                    setIcon(descriptor)
                } ?: map.addMarker(MarkerOptions().position(position).icon(descriptor)
                    .anchor(.5f, 1f))?.also { markers[group.key.stableId] = it }
                if (marker != null) {
                    marker.setObject(MapMarkerTap(generation, group.key))
                    installed += group
                }
            } catch (_: Exception) {
                // A failed marker gets removed with obsolete handles below.
            }
        }
        val liveKeys = installed.map { it.key.stableId }.toSet()
        (markers.keys - liveKeys).forEach { id -> runCatching { markers.remove(id)?.remove() } }
        val mirror = candidate.onlyInstalled(liveKeys)
        loader.beginMirror(generation)
        publishedMirror = mirror
        latestPublish(mirror)

        if (mirror.groups.isNotEmpty() && !didInitialFit && selectedPost == null &&
            explicitFocusPost == null && centerLat == null
        ) {
            didInitialFit = true
            runCatching {
                val bounds = com.amap.api.maps.model.LatLngBounds.Builder()
                mirror.groups.forEach { g ->
                    mirror.postsById[g.anchorPostId]?.let(::mapPosition)?.let(bounds::include)
                }
                map.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds.build(), 80))
            }
        }

        val requested = mapThumbRequestPlan(mirror, viewportWidth, viewportHeight, ::thumbKey, loader.cachedKeys())
        // At most three enqueued calls at a time, at most 24 new keys for this generation.
        // An obsolete effect is cancelled (including its HTTP calls), not queued for replay.
        for (batch in requested.chunked(3)) {
            coroutineScope { batch.map { item -> async { loader.load(generation, item) } }.awaitAll() }
            currentCoroutineContext().ensureActive()
            if (publishedMirror?.generation != generation || cameraMoving) break
            mirror.groups.filter { group ->
                group.previews.any { preview ->
                    mirror.postsById[preview.postId]?.let(::thumbKey)?.let { it in batch } == true
                }
            }.forEach { group -> runCatching { updateMarkerIcon(group, mirror) } }
        }
    }

    LaunchedEffect(loader, markerColors, markerEdge, thumbEdge) {
        var seen = loader.cachedKeys()
        loader.cacheVersion.collect {
            val now = loader.cachedKeys()
            val arrived = now - seen
            seen = now
            val mirror = publishedMirror ?: return@collect
            if (!cameraMoving && arrived.isNotEmpty()) mirror.groups.filter { group ->
                group.previews.any { preview ->
                    mirror.postsById[preview.postId]?.let(::thumbKey)?.let { it in arrived } == true
                }
            }.forEach { group -> runCatching { updateMarkerIcon(group, mirror) } }
        }
    }

    // Redraw the changed highlight without changing the mirror or its selection scope.
    LaunchedEffect(selectedPost?.id, publishedMirror?.generation) {
        val mirror = publishedMirror ?: return@LaunchedEffect
        val old = highlightedId
        highlightedId = selectedPost?.id
        mirror.groups.filter { group ->
            old?.let { it in group.key.postIds } == true ||
                highlightedId?.let { it in group.key.postIds } == true
        }.forEach { runCatching { updateMarkerIcon(it, mirror) } }
    }

    AndroidView(
        modifier = modifier.onGloballyPositioned {
            viewportWidth = it.size.width
            viewportHeight = it.size.height
        },
        factory = {
            val mapView = TextureMapView(context).apply {
                layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
                onCreate(Bundle())
                onResume()
            }
            mapContainer.addView(mapView)
            val map = mapView.map
            map.setOnMapLoadedListener {
                latestReady()
                cameraRevision += 1
                readVisibleBounds(map)
            }
            map.setOnMarkerClickListener { marker ->
                val tap = marker.getObject() as? MapMarkerTap
                if (!cameraMoving && tap != null && publishedMirror?.eventFor(tap) != null) latestTap(tap)
                true
            }
            map.setOnCameraChangeListener(object : AMap.OnCameraChangeListener {
                override fun onCameraChange(position: com.amap.api.maps.model.CameraPosition?) {
                    if (!cameraMoving) {
                        cameraMoving = true
                        latestMotionStarted()
                    }
                }
                override fun onCameraChangeFinish(position: com.amap.api.maps.model.CameraPosition?) {
                    cameraMoving = false
                    cameraRevision += 1
                    readVisibleBounds(map)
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

/** Stable accumulated drag; only the header owns vertical dragging during expanded body scroll. */
@Composable
private fun mapSheetDragModifier(enabled: Boolean, token: Any, onDrag: (Float) -> Unit,
                                 onFinished: (Float, Boolean) -> Unit): Modifier {
    val density = LocalDensity.current.density
    val latestDrag by rememberUpdatedState(onDrag)
    val latestFinish by rememberUpdatedState(onFinished)
    return Modifier.pointerInput(enabled, token, density) {
        if (!enabled) return@pointerInput
        var net = 0f
        var active = false
        try {
            detectVerticalDragGestures(
                onDragStart = { active = true; net = 0f; latestDrag(0f) },
                onVerticalDrag = { change, amount ->
                    if (active) {
                        net += amount / density
                        change.consume()
                        latestDrag(net)
                    }
                },
                onDragEnd = { if (active) { active = false; latestFinish(net, false) } },
                onDragCancel = { if (active) { active = false; latestFinish(net, true) } }
            )
        } finally {
            if (active) latestFinish(net, true)
        }
    }
}

@Composable
private fun MapCachedThumbnail(
    post: MapPostResponse, origin: String, loader: MapThumbnailMarkerLoader,
    generation: Long, allowFetch: Boolean, modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val edge = with(density) { 72.dp.roundToPx() }.coerceIn(48, 192)
    val key = remember(post.thumbnail_url, origin, edge) {
        publicMapThumbnailUrl(post.thumbnail_url, origin)?.let { MapThumbKey(it, edge) }
    }
    val version by loader.cacheVersion.collectAsState()
    val bitmap = remember(key, version) { loader.cached(key) }
    LaunchedEffect(key, generation, allowFetch) {
        if (allowFetch && generation > 0 && key != null && loader.cached(key) == null) {
            loader.load(generation, key)
        }
    }
    Box(modifier.background(AppColor.placeholder), contentAlignment = Alignment.Center) {
        if (bitmap != null) {
            Image(bitmap = bitmap.asImageBitmap(), contentDescription = "公开作品缩略图",
                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Icon(Icons.Rounded.Place, contentDescription = "暂无可用缩略图",
                tint = AppColor.textMuted, modifier = Modifier.size(32.dp))
        }
    }
}

@Composable
private fun MapSheetHeader(expanded: Boolean, interactive: Boolean, canExpand: Boolean,
                           onExpand: () -> Unit, onCollapse: () -> Unit, onClose: () -> Unit,
                           modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(48.dp)) {
        Box(Modifier.align(Alignment.Center).size(width = 84.dp, height = 48.dp)
            .clickable(enabled = interactive, role = Role.Button,
                onClick = if (expanded || !canExpand) onCollapse else onExpand)
            .semantics { contentDescription = if (expanded) "收起为半屏" else if (canExpand) "展开作品详情" else "收起点位列表" },
            contentAlignment = Alignment.Center) {
            Box(Modifier.width(40.dp).height(4.dp)
                .background(AppColor.textMuted.copy(alpha = .45f), RoundedCornerShape(4.dp)))
        }
        IconButton(onClick = onClose, enabled = interactive, modifier = Modifier.align(Alignment.CenterEnd)) {
            Icon(Icons.Rounded.Close, "完全收起", tint = AppColor.textSecondary)
        }
    }
}

@Composable
private fun LocalPostSheet(
    modifier: Modifier, post: MapPostResponse, detail: PostItem?, expanded: Boolean,
    interactive: Boolean, onDrag: (Float) -> Unit, onDragFinished: (Float, Boolean) -> Unit,
    onExpand: () -> Unit, onCollapse: () -> Unit, onClose: () -> Unit, height: Dp,
    grounded: Boolean, systemContentBottom: Dp,
    backdrop: LayerBackdrop? = null, thumbnailOrigin: String,
    thumbnailLoader: MapThumbnailMarkerLoader, mirrorGeneration: Long, canFetchThumbnail: Boolean,
    selectionStillCurrent: () -> Boolean, onSameStyle: (Int) -> Unit = {}
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val safeDetail = detail?.takeIf { it.id == post.id }
    val account = UserManager.token
    val fullImages = remember(safeDetail?.id, safeDetail?.images, safeDetail?.image_url, thumbnailOrigin) {
        val actual = safeDetail?.images.orEmpty().ifEmpty { listOfNotNull(safeDetail?.image_url) }
        actual.mapNotNull { publicMapDetailUrl(it, thumbnailOrigin) }.distinct()
    }
    var liked by remember(post.id, safeDetail?.id, account) { mutableStateOf(safeDetail?.liked ?: false) }
    var likeCount by remember(post.id, safeDetail?.id, account) { mutableIntStateOf(safeDetail?.like_count ?: post.like_count) }
    var favorited by remember(post.id, safeDetail?.id, account) { mutableStateOf(safeDetail?.favorited ?: false) }
    var favoriteCount by remember(post.id, safeDetail?.id, account) { mutableIntStateOf(safeDetail?.favorite_count ?: 0) }
    var likeBusy by remember(post.id, account) { mutableStateOf(false) }
    var favBusy by remember(post.id, account) { mutableStateOf(false) }
    var styleBusy by remember(post.id, account) { mutableStateOf(false) }
    val storedStyleIndex = remember(safeDetail?.style) { PhotoStyle.LABELS.indexOf(safeDetail?.style.orEmpty()) }
    val latestCurrent by rememberUpdatedState(selectionStillCurrent)

    fun toggleLike() {
        if (!interactive || likeBusy || !UserManager.isLoggedIn || !latestCurrent()) return
        likeBusy = true
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) { ApiClient.api.toggleLike("Bearer $account", post.id) }
                currentCoroutineContext().ensureActive()
                if (latestCurrent() && UserManager.token == account) {
                    liked = result.liked
                    likeCount = result.like_count
                    PostInteractions.likeChanged(post.id, result.liked, result.like_count)
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) {}
            finally { likeBusy = false }
        }
    }
    fun toggleFavorite() {
        if (!interactive || favBusy || !UserManager.isLoggedIn || !latestCurrent()) return
        favBusy = true
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) { ApiClient.api.toggleFavorite("Bearer $account", post.id) }
                currentCoroutineContext().ensureActive()
                if (latestCurrent() && UserManager.token == account) {
                    favorited = result.favorited
                    favoriteCount = result.favorite_count
                    PostInteractions.favoriteChanged(post.id, result.favorited, result.favorite_count)
                    FavoriteManager.update(post.id, result.favorited)
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) {}
            finally { favBusy = false }
        }
    }
    val drag = mapSheetDragModifier(interactive, post.id to expanded, onDrag, onDragFinished)
    val glass = AppColor.backgroundElevated.copy(alpha = .84f)

    LiquidGlassSurface(backdrop = backdrop,
        modifier = modifier.fillMaxWidth().height(height),
        shape = if (grounded) RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
            else RoundedCornerShape(28.dp),
        tint = glass, lensRefraction = 32.dp, lensAmount = 48.dp, chromaticAberration = true,
        shadowElevation = 18.dp, isDark = AppColor.isDark) {
        Column(Modifier.fillMaxSize().clipToBounds().then(if (expanded) Modifier else drag)
            .padding(start = 18.dp, top = 8.dp, end = 18.dp, bottom = 8.dp + systemContentBottom)) {
            MapSheetHeader(expanded, interactive, true, onExpand, onCollapse, onClose,
                modifier = if (expanded) drag else Modifier)
            Text(post.location_name.ifBlank { "摄影作品" }, color = AppColor.textPrimary, fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold, maxLines = if (expanded) 2 else 1, overflow = TextOverflow.Ellipsis)
            if (post.username.isNotBlank()) Text(post.username, fontSize = 13.sp, color = AppColor.textSecondary,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(6.dp))
            if (!expanded) {
                MapCachedThumbnail(post, thumbnailOrigin, thumbnailLoader, mirrorGeneration,
                    canFetchThumbnail && latestCurrent(), Modifier.fillMaxWidth().weight(1f)
                        .clip(RoundedCornerShape(18.dp))
                        .clickable(enabled = interactive, role = Role.Button, onClick = onExpand))
                if (post.description.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(post.description, color = AppColor.textSecondary, fontSize = 13.sp,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                TextButton(onClick = onExpand, enabled = interactive, modifier = Modifier.align(Alignment.End)) {
                    Text("展开详情")
                }
            } else {
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Detail remains on the same post scope; the larger photo viewer is user-triggered.
                    MapCachedThumbnail(post, thumbnailOrigin, thumbnailLoader, mirrorGeneration,
                        canFetchThumbnail && latestCurrent(), Modifier.fillMaxWidth().height(230.dp)
                            .clip(RoundedCornerShape(18.dp)).clickable(
                                enabled = interactive && fullImages.isNotEmpty(),
                                role = Role.Button,
                                onClick = {
                                    if (latestCurrent() && fullImages.isNotEmpty()) ctx.startActivity(
                                        FeedPhotoViewerActivity.intent(ctx, fullImages, 0, originalUrls = fullImages,
                                            provenance = safeDetail?.let { PhotoProvenance.fromPost(it, 0).toJson() },
                                            post = safeDetail)
                                    )
                                }))
                    if (fullImages.isNotEmpty()) Text("点击查看作品图片（${fullImages.size} 张）",
                        fontSize = 12.sp, color = AppColor.textSecondary)
                    val meta = listOfNotNull(
                        safeDetail?.style?.takeIf { it.isNotBlank() },
                        safeDetail?.aperture?.takeIf { it.isNotBlank() }?.let { "f/${it.removePrefix("f/")}" },
                        safeDetail?.shutter_speed?.takeIf { it.isNotBlank() },
                        safeDetail?.iso?.takeIf { it > 0 }?.let { "ISO $it" }
                    ).joinToString(" · ")
                    if (meta.isNotBlank()) Text(meta, color = AppColor.textMuted, fontSize = 12.sp)
                    Text(safeDetail?.description.orEmpty().ifBlank { post.description }.ifBlank { "作者未填写描述" },
                        color = AppColor.textSecondary, fontSize = 14.sp, lineHeight = 21.sp)
                    if (safeDetail == null) Text("详细记录暂不可用，当前显示地图公开摘要。",
                        fontSize = 12.sp, color = AppColor.textMuted)
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SheetPillAction(icon = if (liked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                        text = if (likeCount > 0) formatCount(likeCount) else "喜欢", active = liked,
                        activeColor = AppColor.danger, enabled = interactive && !likeBusy, onClick = ::toggleLike)
                    SheetPillAction(icon = if (favorited) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                        text = if (favoriteCount > 0) formatCount(favoriteCount) else "收藏", active = favorited,
                        activeColor = AppColor.accent, enabled = interactive && !favBusy, onClick = ::toggleFavorite)
                    Spacer(Modifier.weight(1f))
                    Row(Modifier.clip(RoundedCornerShape(percent = 50)).background(AppColor.accent)
                        .clickable(enabled = interactive && !styleBusy && (storedStyleIndex >= 0 || fullImages.isNotEmpty())) {
                            if (!latestCurrent()) return@clickable
                            if (storedStyleIndex >= 0) onSameStyle(storedStyleIndex)
                            else {
                                val image = fullImages.firstOrNull() ?: return@clickable
                                styleBusy = true
                                scope.launch {
                                    try {
                                        val detected = com.example.mpfor200.imaging.StyleDetector.detectFromUrl(ctx, image)
                                        currentCoroutineContext().ensureActive()
                                        if (latestCurrent() && UserManager.token == account)
                                            onSameStyle(detected?.ordinal ?: PhotoStyle.CLEAR.ordinal)
                                    } finally { styleBusy = false }
                                }
                            }
                        }.padding(horizontal = 16.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        if (styleBusy) CircularProgressIndicator(Modifier.size(14.dp), color = AppColor.accentOn, strokeWidth = 2.dp)
                        else Icon(Icons.Rounded.CameraAlt, null, tint = AppColor.accentOn, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (styleBusy) "识别中" else "拍同款", fontSize = 13.sp,
                            color = AppColor.accentOn, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

@Composable
private fun LocalClusterSheet(
    modifier: Modifier, selection: MapClusterSelectionScope, members: List<MapPostResponse>,
    membersCurrent: Boolean, interactive: Boolean, height: Dp, thumbnailOrigin: String,
    thumbnailLoader: MapThumbnailMarkerLoader, mirrorGeneration: Long,
    onDrag: (Float) -> Unit, onDragFinished: (Float, Boolean) -> Unit,
    onClose: () -> Unit, onMember: (Long) -> Unit
) {
    val drag = mapSheetDragModifier(interactive, selection, onDrag, onDragFinished)
    LiquidGlassSurface(backdrop = null, modifier = modifier.fillMaxWidth().height(height),
        shape = RoundedCornerShape(28.dp), tint = AppColor.backgroundElevated.copy(alpha = .94f),
        lensRefraction = 12.dp, lensAmount = 16.dp, shadowElevation = 12.dp, isDark = AppColor.isDark) {
        Column(Modifier.fillMaxSize().clipToBounds().padding(horizontal = 18.dp, vertical = 8.dp)) {
            MapSheetHeader(expanded = false, interactive = interactive, canExpand = false,
                onExpand = {}, onCollapse = onClose, onClose = onClose, modifier = drag)
            Text("${members.size} 个作品点位", fontSize = 20.sp, color = AppColor.textPrimary,
                fontWeight = FontWeight.SemiBold)
            Text(if (membersCurrent) "当前地图返回的作品样本，选择一张查看详情。"
                else "地图点位已变化，请重新选择当前叠图。",
                fontSize = 13.sp, color = AppColor.textSecondary)
            LazyColumn(Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(members, key = { it.id }) { post ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 74.dp).clip(RoundedCornerShape(14.dp))
                        .background(AppColor.surfaceRaised)
                        .clickable(enabled = membersCurrent, role = Role.Button) { onMember(post.id) }
                        .padding(8.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        MapCachedThumbnail(post, thumbnailOrigin, thumbnailLoader, mirrorGeneration,
                            membersCurrent, Modifier.size(68.dp).clip(RoundedCornerShape(10.dp)))
                        Column(Modifier.weight(1f)) {
                            Text(post.location_name.ifBlank { "摄影作品" }, fontSize = 15.sp,
                                color = AppColor.textPrimary, fontWeight = FontWeight.Medium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(post.description.ifBlank { post.username }, fontSize = 12.sp,
                                color = AppColor.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        Icon(Icons.Rounded.ChevronRight, contentDescription = "查看该作品",
                            tint = if (membersCurrent) AppColor.textSecondary else AppColor.textMuted)
                    }
                }
            }
        }
    }
}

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
    val userId = UserManager.userId
    val interactions = rememberFeedInteractions(token)
    val lifecycleOwner = LocalLifecycleOwner.current

    var query by rememberSaveable { mutableStateOf(initialQuery) }
    var searchType by rememberSaveable { mutableStateOf(SearchAPublicKind.COMBINED.title) }
    var selectedCity by rememberSaveable { mutableStateOf<String?>(null) }
    var history by remember { mutableStateOf(readSearchHistory(prefs)) }
    val searchTypes = SearchAPublicKind.entries.map { it.title }

    var posts by remember(token, userId) { mutableStateOf(listOf<PostItem>()) }
    var total by remember(token, userId) { mutableIntStateOf(0) }
    var page by remember(token, userId) { mutableIntStateOf(1) }
    var hasMore by remember(token, userId) { mutableStateOf(false) }
    var users by remember(token, userId) { mutableStateOf(listOf<SearchUserItem>()) }
    var places by remember(token, userId) { mutableStateOf(listOf<SearchPlaceItem>()) }
    var loading by remember(token, userId) { mutableStateOf(false) }
    var loadingMore by remember(token, userId) { mutableStateOf(false) }
    var error by remember(token, userId) { mutableStateOf<String?>(null) }
    var pageError by remember(token, userId) { mutableStateOf<String?>(null) }
    var hot by remember(token, userId) { mutableStateOf(listOf<SearchSuggestItem>()) }
    var related by remember(token, userId) { mutableStateOf(listOf<SearchSuggestItem>()) }
    var popularCities by remember(token, userId) { mutableStateOf(listOf<SearchPlaceItem>()) }
    var hotStatus by remember(token, userId) { mutableStateOf(SearchLandingStatus.LOADING) }
    var cityStatus by remember(token, userId) { mutableStateOf(SearchLandingStatus.LOADING) }
    var latestStatus by remember(token, userId) { mutableStateOf(SearchLandingStatus.LOADING) }
    var latestPosts by remember(token, userId) { mutableStateOf(listOf<SearchLatestPublicPost>()) }
    val landingRetryJobs = remember { mutableMapOf<SearchLandingSection, Job>() }
    val publicImageOrigin = com.example.mpfor200.BuildConfig.IMAGE_BASE_URL.ifBlank { ApiClient.baseUrl }
    var publicGeneration by remember { mutableLongStateOf(0L) }
    var loadedRequest by remember(token, userId) { mutableStateOf<SearchPublicRequest?>(null) }
    val accountEpoch = remember { SearchAccountEpoch() }
    val gridState = rememberLazyStaggeredGridState()

    // Deliberately not saveable; restoring or entering the screen never initiates a private read.
    val localGate = remember { SearchLocalReadGate() }
    var localJob by remember { mutableStateOf<Job?>(null) }
    var localTicket by remember { mutableStateOf<SearchLocalReadTicket?>(null) }
    var localContent by remember { mutableStateOf<SearchLocalContent?>(null) }
    var localFilter by remember { mutableStateOf<SearchLocalFilter>(SearchLocalFilter.All) }

    fun currentRequest() = SearchPublicRequest(publicGeneration, query,
        SearchAPublicKind.fromTitle(searchType), selectedCity, accountEpoch.observe(UserManager.token, UserManager.userId))
    fun accepts(issued: SearchPublicRequest) = searchAAccepts(issued, currentRequest())
    fun foreground() = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
    fun closeLocalPanel(expected: SearchLocalReadTicket? = null) {
        if (expected != null && localTicket !== expected) return
        if (!localGate.close(expected)) return
        localJob?.cancel()
        localJob = null
        localTicket = null
        localContent = null
        localFilter = SearchLocalFilter.All
    }
    fun readLocalPanel() {
        // Only this explicit panel-button callback can call the DeviceSample reader.
        val ticket = localGate.open(currentRequest(), foreground()) ?: return
        localTicket = ticket
        localContent = SearchLocalContent.Loading
        localFilter = SearchLocalFilter.All
        localJob = scope.launch {
            currentCoroutineContext().ensureActive()
            if (!localGate.accepts(ticket, currentRequest(), foreground())) {
                // A delayed launch must neither read nor close a replacement panel.
                closeLocalPanel(ticket)
                return@launch
            }
            val result = try {
                searchALocalContent(LocalPhotoLabelReader.readDeviceSample(context))
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                SearchLocalContent.Unavailable
            }
            currentCoroutineContext().ensureActive()
            if (localGate.accepts(ticket, currentRequest(), foreground())) {
                localContent = result
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP ||
                event == Lifecycle.Event.ON_DESTROY) closeLocalPanel()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            closeLocalPanel()
        }
    }
    // Dispose only the old account's exact ticket, never a newly opened replacement panel.
    val localAccountAtComposition = accountEpoch.observe(token, userId)
    DisposableEffect(localAccountAtComposition) {
        onDispose {
            val ticket = localTicket
            if (ticket != null && ticket.route.account === localAccountAtComposition)
                closeLocalPanel(ticket)
        }
    }

    fun rememberQuery(text: String) {
        val q = text.trim()
        if (q.isEmpty()) return
        history = (listOf(q) + history.filter { it != q }).take(10)
        writeSearchHistory(prefs, history)
    }

    fun clearPublicResults() {
        landingRetryJobs.values.forEach { it.cancel() }
        landingRetryJobs.clear()
        loadedRequest = null
        posts = emptyList()
        users = emptyList()
        places = emptyList()
        total = 0
        page = 1
        hasMore = false
        loading = false
        loadingMore = false
        error = null
        pageError = null
        related = emptyList()
        hot = emptyList()
        popularCities = emptyList()
        latestPosts = emptyList()
        hotStatus = SearchLandingStatus.LOADING
        cityStatus = SearchLandingStatus.LOADING
        latestStatus = SearchLandingStatus.LOADING
    }

    fun changePublicRoute(nextQuery: String = query, nextType: String = searchType,
                          nextCity: String? = selectedCity, retry: Boolean = false) {
        if (!retry && nextQuery == query && nextType == searchType && nextCity == selectedCity) return
        // Advance before mutating query/tab/city so a late A -> B -> A cannot match old A.
        publicGeneration++
        closeLocalPanel()
        query = nextQuery
        searchType = nextType
        selectedCity = nextCity
        clearPublicResults()
        val next = currentRequest()
        loading = !next.landing

    }

    fun pickPublicKeyword(text: String, keepType: Boolean = false) {
        changePublicRoute(nextQuery = text, nextType = if (keepType) searchType else SearchAPublicKind.COMBINED.title,
            nextCity = null)
        rememberQuery(text)
    }

    fun pickPublicCity(place: SearchPlaceItem) {
        changePublicRoute(nextQuery = place.name, nextType = SearchAPublicKind.COMBINED.title, nextCity = place.name)
        rememberQuery(place.name)
    }

    fun landingStatus(section: SearchLandingSection): SearchLandingStatus = when (section) {
        SearchLandingSection.HOT -> hotStatus
        SearchLandingSection.CITIES -> cityStatus
        SearchLandingSection.LATEST -> latestStatus
    }

    fun setLandingStatus(section: SearchLandingSection, status: SearchLandingStatus) {
        when (section) {
            SearchLandingSection.HOT -> hotStatus = status
            SearchLandingSection.CITIES -> cityStatus = status
            SearchLandingSection.LATEST -> latestStatus = status
        }
    }

    suspend fun loadLandingSection(issued: SearchPublicRequest, section: SearchLandingSection) {
        currentCoroutineContext().ensureActive()
        if (!accepts(issued) || !searchALandingAllows(issued, section)) return
        when (section) {
            SearchLandingSection.HOT -> {
                val result = try {
                    withContext(Dispatchers.IO) { ApiClient.api.searchSuggest("", limit = SEARCH_A_PUBLIC_LIMIT) }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) { null }
                currentCoroutineContext().ensureActive()
                if (!accepts(issued)) return
                hot = searchAHotItems(result?.items.orEmpty())
                hotStatus = searchALandingStatus(result?.let { hot.size })
            }
            SearchLandingSection.CITIES -> {
                val result = try {
                    withContext(Dispatchers.IO) { ApiClient.api.searchPlaces("", limit = SEARCH_A_PUBLIC_LIMIT) }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) { null }
                currentCoroutineContext().ensureActive()
                if (!accepts(issued)) return
                popularCities = searchACityItems(result.orEmpty())
                cityStatus = searchALandingStatus(result?.let { popularCities.size })
            }
            SearchLandingSection.LATEST -> {
                // The existing public feed is ordered newest first, not an invented curation.
                // No local tag, photo, GPS or search history is an input to this GET.
                val result = try {
                    withContext(Dispatchers.IO) {
                        ApiClient.api.getPosts(page = 1, limit = SEARCH_A_LATEST_LIMIT)
                    }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) { null }
                currentCoroutineContext().ensureActive()
                if (!accepts(issued) || !issued.discovery) return
                latestPosts = searchALatestPosts(result.orEmpty(), publicImageOrigin)
                latestStatus = searchALandingStatus(result?.let { latestPosts.size })
            }
        }
    }

    suspend fun loadLanding(issued: SearchPublicRequest) {
        if (!accepts(issued) || !issued.landing) return
        // Three bounded public reads on the combined landing, independent section states.
        coroutineScope {
            SearchLandingSection.entries.filter { searchALandingAllows(issued, it) }.forEach { section ->
                launch { loadLandingSection(issued, section) }
            }
        }
    }

    fun retryLandingSection(issued: SearchPublicRequest, section: SearchLandingSection) {
        if (!searchACanRetryLanding(issued, currentRequest(), section, landingStatus(section))) return
        // Mark synchronously before scheduling so double taps cannot queue duplicate reads.
        // This does not mutate the route, history, successful sections or the private panel ticket.
        setLandingStatus(section, SearchLandingStatus.LOADING)
        landingRetryJobs[section]?.cancel()
        landingRetryJobs[section] = scope.launch { loadLandingSection(issued, section) }
    }


    suspend fun loadFirstPage(issued: SearchPublicRequest) {
        if (!accepts(issued)) return
        loading = true
        error = null
        try {
            when (issued.kind) {
                SearchAPublicKind.PEOPLE -> {
                    val found = withContext(Dispatchers.IO) { ApiClient.api.searchUsers(issued.query) }
                    currentCoroutineContext().ensureActive()
                    if (!accepts(issued)) return
                    users = found
                }
                SearchAPublicKind.PLACES -> {
                    val found = withContext(Dispatchers.IO) { ApiClient.api.searchPlaces(issued.query) }
                    currentCoroutineContext().ensureActive()
                    if (!accepts(issued)) return
                    places = found
                }
                SearchAPublicKind.COMBINED -> {
                    val before = interactions.snapshot()
                    val resp = withContext(Dispatchers.IO) {
                        ApiClient.api.searchPosts(issued.query, 1, SEARCH_PAGE_SIZE, city = issued.city)
                    }
                    currentCoroutineContext().ensureActive()
                    if (!accepts(issued)) return
                    if (!resp.isSuccessful) throw HttpException(resp)
                    val body = resp.body().orEmpty().distinctBy { it.id }
                    interactions.reconcile(body, before)
                    posts = body
                    total = resp.headers()["X-Total-Count"]?.toIntOrNull()?.takeIf { it >= 0 } ?: body.size
                    hasMore = resp.headers()["X-Has-More"]?.toBooleanStrictOrNull()
                        ?: (body.size >= SEARCH_PAGE_SIZE)
                    page = 1
                }
            }
            loadedRequest = issued
            if (issued.query.isNotBlank()) {
                val response = try {
                    withContext(Dispatchers.IO) { ApiClient.api.searchSuggest(issued.query) }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) { null }
                currentCoroutineContext().ensureActive()
                if (accepts(issued)) related = response?.related.orEmpty()
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            if (accepts(issued)) error = "搜索暂时不可用，请重试"
        } finally {
            if (accepts(issued)) loading = false
        }
    }

    suspend fun loadNextPage(issued: SearchPublicRequest, explicitRetry: Boolean = false) {
        if (!searchACanStartPage(issued, currentRequest(), loadedRequest, page, loading,
                loadingMore, hasMore, pageError != null, explicitRetry)) return
        loadingMore = true
        pageError = null
        try {
            val next = page + 1
            val before = interactions.snapshot()
            val resp = withContext(Dispatchers.IO) {
                ApiClient.api.searchPosts(issued.query, next, SEARCH_PAGE_SIZE, city = issued.city)
            }
            currentCoroutineContext().ensureActive()
            if (!searchACanApplyPage(issued, currentRequest(), loadedRequest, page, next)) return
            if (!resp.isSuccessful) throw HttpException(resp)
            val body = resp.body().orEmpty().distinctBy { it.id }
            interactions.reconcile(body, before)
            val seen = posts.map { it.id }.toSet()
            posts = posts + body.filter { it.id !in seen }
            page = next
            hasMore = resp.headers()["X-Has-More"]?.toBooleanStrictOrNull()
                ?: (body.size >= SEARCH_PAGE_SIZE)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            if (accepts(issued)) pageError = "加载更多暂时不可用"
        } finally {
            if (accepts(issued)) loadingMore = false
        }
    }

    val issuedNow = currentRequest()
    LaunchedEffect(issuedNow) {
        if (!accepts(issuedNow)) return@LaunchedEffect
        clearPublicResults()
        if (issuedNow.landing) {
            loadLanding(issuedNow)
        } else {
            loading = true
            if (!issuedNow.blank && issuedNow.city == null) delay(280)
            if (accepts(issuedNow)) loadFirstPage(issuedNow)
        }
    }

    LaunchedEffect(gridState, issuedNow, loadedRequest, hasMore, loading, pageError != null) {
        if (loading || pageError != null || loadedRequest != issuedNow || !hasMore ||
            issuedNow.kind != SearchAPublicKind.COMBINED) return@LaunchedEffect
        snapshotFlow {
            val info = gridState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            info.totalItemsCount > 0 && last >= info.totalItemsCount - 3
        }.distinctUntilChanged().collect { nearEnd -> if (nearEnd) loadNextPage(issuedNow) }
    }

    // A fresh, standalone bounded thumbnail loader belongs only to this discovery route.
    // Closing/replacing the route cancels old loads; no private image source or original fallback.
    val latestThumbLoader = if (issuedNow.discovery) {
        remember(issuedNow, publicImageOrigin) {
            MapThumbnailMarkerLoader(publicImageOrigin).apply { beginMirror(1L) }
        }
    } else null
    DisposableEffect(latestThumbLoader) { onDispose { latestThumbLoader?.close() } }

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
            IconButton(onClick = { closeLocalPanel(); onBack() }) {
                Icon(Icons.Rounded.ArrowBack, contentDescription = "返回", tint = AppColor.textPrimary)
            }
            Spacer(modifier = Modifier.width(2.dp))
            TextField(
                value = query,
                onValueChange = { changePublicRoute(nextQuery = it, nextCity = null) },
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
                        IconButton(onClick = { changePublicRoute(nextQuery = "", nextCity = null) }) {
                            Icon(Icons.Rounded.Close, "清空搜索", tint = AppColor.textSecondary)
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
                val selectedTab = selected
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (selected) AppColor.accentSoft else AppColor.surface)
                        .clickable(role = Role.Tab) {
                            changePublicRoute(nextType = type,
                                nextCity = if (type == SearchAPublicKind.COMBINED.title) selectedCity else null)
                        }
                        .semantics { this.selected = selectedTab }
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .padding(horizontal = 18.dp, vertical = 9.dp),
                    contentAlignment = Alignment.Center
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
                        if (accepts(issuedNow)) pickPublicKeyword(item.text, keepType = true)
                    }
                }
            }
        }

        Spacer(Modifier.height(6.dp))

        when {
            issuedNow.landing -> {
                val visibleTicket = localTicket?.takeIf { localGate.accepts(it, currentRequest(), foreground()) }
                SearchLanding(
                    discovery = issuedNow.discovery,
                    hot = hot,
                    cities = popularCities,
                    hotStatus = hotStatus,
                    cityStatus = cityStatus,
                    latestStatus = latestStatus,
                    latestPosts = latestPosts,
                    latestLoader = latestThumbLoader,
                    history = history,
                    localContent = if (visibleTicket != null) localContent else null,
                    localFilter = localFilter,
                    onPickTopic = { text -> if (accepts(issuedNow)) pickPublicKeyword(text) },
                    onPick = { text -> if (accepts(issuedNow)) pickPublicKeyword(text, keepType = true) },
                    onPickCity = { city -> if (accepts(issuedNow) && city in popularCities) pickPublicCity(city) },
                    onLatestPost = { post ->
                        if (searchACanOpenLatest(issuedNow, currentRequest(), post, latestPosts)) {
                            context.startActivity(FeedPostDetailActivity.intent(context, post.id.toInt()))
                        }
                    },
                    onMoreCities = {
                        if (accepts(issuedNow)) changePublicRoute("", SearchAPublicKind.PLACES.title, null)
                    },
                    onRetrySection = { section -> retryLandingSection(issuedNow, section) },
                    onLocalOpen = { if (accepts(issuedNow) && issuedNow.discovery) readLocalPanel() },
                    onLocalClose = {
                        if (visibleTicket != null && localGate.accepts(visibleTicket, currentRequest(), foreground()))
                            closeLocalPanel(visibleTicket)
                    },
                    onLocalRetry = {
                        if (visibleTicket != null && localGate.accepts(visibleTicket, currentRequest(), foreground())) {
                            closeLocalPanel(visibleTicket)
                            readLocalPanel()
                        }
                    },
                    onLocalFilter = { filter ->
                        if (visibleTicket != null && localGate.accepts(visibleTicket, currentRequest(), foreground()) &&
                            localContent is SearchLocalContent.Loaded) localFilter = filter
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
            }

            (loading || (loadedRequest != issuedNow && error == null)) -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = AppColor.accent, strokeWidth = 2.dp)
            }

            error != null -> EmptyState(
                title = "搜索失败",
                subtitle = error.orEmpty(),
                icon = Icons.Rounded.Refresh,
                actionLabel = "重试",
                onAction = { changePublicRoute(retry = true) }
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
                                    .clickable { changePublicRoute(nextCity = null) }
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
                                        if (accepts(issuedNow) && loadedRequest == issuedNow &&
                                            posts.any { it.id == post.id }) {
                                            rememberQuery(query)
                                            context.startActivity(
                                                FeedPostDetailActivity.intent(context, post.id.toInt())
                                            )
                                        }
                                    },
                                    flat = false
                                )
                            }
                            if (hasMore || loadingMore || pageError != null) {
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
                                        } else if (pageError != null) {
                                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                Text(pageError.orEmpty(), color = AppColor.textSecondary, fontSize = 12.sp)
                                                TextButton(onClick = {
                                                    if (accepts(issuedNow)) scope.launch {
                                                        loadNextPage(issuedNow, explicitRetry = true)
                                                    }
                                                }) { Text("重试加载更多", color = AppColor.accent) }
                                            }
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
                                if (accepts(issuedNow) && loadedRequest == issuedNow &&
                                    users.any { it.id == user.id }) {
                                    rememberQuery(query)
                                    context.startActivity(
                                        UserProfileActivity.intent(context, user.id, user.username)
                                    )
                                }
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
                                    if (accepts(issuedNow) && loadedRequest == issuedNow &&
                                        cityItem in places) pickPublicCity(cityItem)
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
                                    if (accepts(issuedNow) && loadedRequest == issuedNow &&
                                        place in places) pickPublicKeyword(place.name)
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

/** Public landing discovery and explicitly opened, private on-device tag panel. */
@Composable
private fun SearchLanding(
    discovery: Boolean,
    hot: List<SearchSuggestItem>,
    cities: List<SearchPlaceItem>,
    hotStatus: SearchLandingStatus,
    cityStatus: SearchLandingStatus,
    latestStatus: SearchLandingStatus,
    latestPosts: List<SearchLatestPublicPost>,
    latestLoader: MapThumbnailMarkerLoader?,
    history: List<String>,
    localContent: SearchLocalContent?,
    localFilter: SearchLocalFilter,
    onPickTopic: (String) -> Unit,
    onPick: (String) -> Unit,
    onPickCity: (SearchPlaceItem) -> Unit,
    onLatestPost: (SearchLatestPublicPost) -> Unit,
    onMoreCities: () -> Unit,
    onRetrySection: (SearchLandingSection) -> Unit,
    onLocalOpen: () -> Unit,
    onLocalClose: () -> Unit,
    onLocalRetry: () -> Unit,
    onLocalFilter: (SearchLocalFilter) -> Unit,
    onClearHistory: () -> Unit,
    onRemoveHistory: (String) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 30.dp)
    ) {
        if (discovery) {
            item(key = "public_photo_topics") {
                Text("摄影题材", color = AppColor.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text("按题材关键词查找公开作品", color = AppColor.textMuted, fontSize = 12.sp)
                Spacer(Modifier.height(10.dp))
                searchAPhotoTopicRows.forEach { topics ->
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        topics.forEach { topic ->
                            SearchTopicChip(topic, selected = false, onClick = { onPickTopic(topic) })
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                Spacer(Modifier.height(14.dp))
            }
        }
        item(key = "public_hot") {
            Text("热门搜索", color = AppColor.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            if (hot.isEmpty()) {
                SearchLandingStatusLine(hotStatus, "正在加载公开热门", "暂无公开热门标签", "公开热门暂时不可用") {
                    onRetrySection(SearchLandingSection.HOT)
                }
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
            Spacer(Modifier.height(22.dp))
        }
        if (discovery) {
            item(key = "public_cities_header") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("热门城市", color = AppColor.textPrimary, fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    TextButton(onClick = onMoreCities) {
                        Text("更多城市", color = AppColor.accent, fontSize = 12.sp)
                    }
                }
                if (cities.isEmpty()) {
                    SearchLandingStatusLine(cityStatus, "正在加载公开城市", "暂无公开城市数据", "公开城市暂时不可用") {
                        onRetrySection(SearchLandingSection.CITIES)
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
            items(cities.take(4), key = { "landing_city_${it.name}" }) { city ->
                SearchCityCard(city) { onPickCity(city) }
                Spacer(Modifier.height(8.dp))
            }
        }
        if (discovery) {
            item(key = "public_latest_header") {
                Spacer(Modifier.height(12.dp))
                Text("最新公开作品", color = AppColor.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Text("按公开发布时间展示 · 最多6条作品", color = AppColor.textMuted, fontSize = 12.sp)
                Spacer(Modifier.height(10.dp))
                if (latestPosts.isEmpty()) SearchLandingStatusLine(latestStatus,
                    "正在加载公开作品", "暂无公开作品", "公开作品暂时不可用") {
                    onRetrySection(SearchLandingSection.LATEST)
                }
            }
            items(latestPosts.chunked(2), key = { "latest_public_${it.first().id}" }) { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    pair.forEach { post ->
                        SearchLatestPublicCard(post, latestLoader, Modifier.weight(1f)) { onLatestPost(post) }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
                Spacer(Modifier.height(10.dp))
            }
        }

        if (discovery) {
            item(key = "private_local_labels") {
                Spacer(Modifier.height(12.dp))
                SearchLocalLabelsPanel(localContent, localFilter, onLocalOpen, onLocalClose,
                    onLocalRetry, onLocalFilter)
                Spacer(Modifier.height(24.dp))
            }
        }
        item(key = "history_header") {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "搜索历史", color = AppColor.textPrimary, fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f)
                )
                if (history.isNotEmpty()) {
                    TextButton(onClick = onClearHistory) {
                        Text("清空", color = AppColor.textMuted, fontSize = 12.sp)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        }
        if (history.isEmpty()) {
            item(key = "history_empty") {
                Text("暂无搜索记录", color = AppColor.textMuted, fontSize = 12.sp)
            }
        } else {
            items(history, key = { "history_$it" }) { text ->
                Row(
                    modifier = Modifier.fillMaxWidth().clickable(role = Role.Button) { onPick(text) }
                        .padding(vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.History, null, tint = AppColor.textDisabled, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(text, color = AppColor.textSecondary, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    IconButton(onClick = { onRemoveHistory(text) }) {
                        Icon(Icons.Rounded.DeleteOutline, "移除搜索历史", tint = AppColor.textDisabled,
                            modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchLandingStatusLine(status: SearchLandingStatus, loading: String, empty: String,
                                    unavailable: String, onRetry: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (status == SearchLandingStatus.LOADING) {
            CircularProgressIndicator(Modifier.size(14.dp), color = AppColor.accent, strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
        }
        Text(when (status) {
            SearchLandingStatus.LOADING -> loading
            SearchLandingStatus.UNAVAILABLE -> unavailable
            SearchLandingStatus.EMPTY, SearchLandingStatus.READY -> empty
        }, color = AppColor.textMuted, fontSize = 12.sp, modifier = Modifier.weight(1f))
        if (status == SearchLandingStatus.UNAVAILABLE) {
            TextButton(onClick = onRetry) { Text("重试", color = AppColor.accent, fontSize = 12.sp) }
        }
    }
}

/** Actual public thumbnail only. A missing or invalid path remains a neutral placeholder. */
@Composable
private fun SearchLatestPublicCard(
    post: SearchLatestPublicPost, loader: MapThumbnailMarkerLoader?,
    modifier: Modifier = Modifier, onClick: () -> Unit
) {
    val key = post.thumbnail
    val bitmap = if (loader != null && key != null) {
        val version by loader.cacheVersion.collectAsState()
        LaunchedEffect(loader, key) {
            if (loader.cached(key) == null) loader.load(1L, key)
        }
        remember(loader, key, version) { loader.cached(key) }
    } else null
    Column(modifier.clip(RoundedCornerShape(18.dp)).background(AppColor.surfaceRaised)
        .clickable(role = Role.Button, onClick = onClick).padding(9.dp)) {
        Box(Modifier.fillMaxWidth().height(108.dp).clip(RoundedCornerShape(12.dp))
            .background(AppColor.placeholder), contentAlignment = Alignment.Center) {
            if (bitmap != null && !bitmap.isRecycled) {
                Image(bitmap.asImageBitmap(), contentDescription = "公开作品缩略图",
                    modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else {
                Icon(Icons.Rounded.Place, contentDescription = "暂无可用缩略图",
                    tint = AppColor.textMuted, modifier = Modifier.size(28.dp))
            }
        }
        Spacer(Modifier.height(7.dp))
        Text(post.description.ifBlank { post.place }.ifBlank { "摄影作品" },
            color = AppColor.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        val meta = listOf(post.author, post.place).filter { it.isNotBlank() }.distinct().joinToString(" · ")
        if (meta.isNotBlank()) Text(meta, color = AppColor.textMuted, fontSize = 11.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}


@Composable
private fun SearchTopicChip(text: String, selected: Boolean, count: Int? = null, onClick: () -> Unit) {
    val isSelected = selected
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(18.dp))
            .background(if (selected) AppColor.accentSoft else AppColor.surfaceRaised)
            .border(1.dp, AppColor.textMuted.copy(alpha = 0.13f), RoundedCornerShape(18.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .then(if (count != null) Modifier.semantics { this.selected = isSelected } else Modifier)
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text, color = if (selected) AppColor.accent else AppColor.textPrimary,
            fontSize = 13.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
        if (count != null) {
            Spacer(Modifier.width(6.dp))
            Text("$count", color = if (selected) AppColor.accent else AppColor.textMuted, fontSize = 11.sp)
        }
    }
}

/** The private panel has no public-search callback, image loader, URI or account payload. */
@Composable
private fun SearchLocalLabelsPanel(
    content: SearchLocalContent?,
    filter: SearchLocalFilter,
    onOpen: () -> Unit,
    onClose: () -> Unit,
    onRetry: () -> Unit,
    onFilter: (SearchLocalFilter) -> Unit
) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(AppColor.surfaceRaised)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.AutoAwesome, null, tint = AppColor.accent, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("本机智能标签", color = AppColor.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text("此设备 · 不联网", color = AppColor.textMuted, fontSize = 12.sp)
            }
            TextButton(onClick = if (content == null) onOpen else onClose) {
                Text(if (content == null) "查看" else "收起", color = AppColor.accent, fontSize = 13.sp)
            }
        }
        if (content == null) {
            Text("查看此设备已标注照片的有限样本，不读取相册图片，不上传标签。",
                color = AppColor.textSecondary, fontSize = 12.sp)
            return@Column
        }
        Spacer(Modifier.height(10.dp))
        val message = when (content) {
            SearchLocalContent.Loading -> "正在读取已有本机标签…"
            SearchLocalContent.Disabled -> "本机智能标签功能已关闭。"
            SearchLocalContent.MissingIndex -> "此设备还没有可用的本机标签索引。"
            SearchLocalContent.Unavailable -> "本机标签暂时无法读取。"
            is SearchLocalContent.Loaded -> if (content.samples.isEmpty()) "暂无可用的本机标签样本。"
                else "本次找到 ${content.samples.size} 张已标注样本，检查候选 ${content.inspected} 条（最多24条，不是全相册统计）。"
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (content == SearchLocalContent.Loading) {
                CircularProgressIndicator(Modifier.size(16.dp), color = AppColor.accent, strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
            }
            Text(message, color = AppColor.textSecondary, fontSize = 12.sp, modifier = Modifier.weight(1f))
        }
        if (content is SearchLocalContent.Loaded && content.samples.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SearchTopicChip("全部", filter == SearchLocalFilter.All, content.samples.size) { onFilter(SearchLocalFilter.All) }
                content.topics.forEach { topic ->
                    val selected = SearchLocalFilter.Topic(topic.topic)
                    SearchTopicChip(topic.topic.displayName, filter == selected, topic.count) { onFilter(selected) }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("模型标签 · 仅本机筛选", color = AppColor.textMuted, fontSize = 12.sp)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                content.labels.forEach { label ->
                    val selected = SearchLocalFilter.Label(label.key)
                    SearchTopicChip(label.displayName, filter == selected, label.count) { onFilter(selected) }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("匹配 ${content.matching(filter).size} 张本机样本", color = AppColor.textPrimary,
                fontSize = 14.sp, fontWeight = FontWeight.Medium)
        }
        if (content != SearchLocalContent.Loading) {
            TextButton(onClick = onRetry) { Text("重新读取本机标签", color = AppColor.accent, fontSize = 12.sp) }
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
            .clickable(role = Role.Button, onClick = onClick)
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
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
