package com.example.mpfor200.screens.postdetail

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.core.view.WindowCompat
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.mpfor200.imaging.ImageIo
import com.example.mpfor200.server.ApiClient
import com.example.mpfor200.server.CommentItem
import com.example.mpfor200.server.PostItem
import com.example.mpfor200.tools.UserManager
import com.example.mpfor200.ui.glass.GlassButton
import com.example.mpfor200.ui.glass.GlassChip
import com.example.mpfor200.ui.glass.GlassCounterButton
import com.example.mpfor200.ui.glass.GlassIconButton
import com.example.mpfor200.ui.glass.GlassPanel
import com.example.mpfor200.ui.glass.GlassTextField
import com.example.mpfor200.ui.glass.formatCount
import com.example.mpfor200.ui.glass.glassTint
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.Ease
import com.example.mpfor200.ui.theme.LocalPostTone
import com.example.mpfor200.ui.theme.Motion
import com.example.mpfor200.ui.theme.PostTone
import com.example.mpfor200.ui.theme.PostToneTheme
import com.example.mpfor200.ui.theme.Radius
import com.example.mpfor200.ui.theme.Space
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * 帖子详情页。
 *
 * 设计目标：**每一篇帖子都有自己的版面**。
 *  - 配色：`seedOf(post)` 取帖子主色 → [PostTone] 派生一套只在本页生效的 M3 配色；
 *  - 版式：照片比例决定首图高度与宽屏分栏（[editionOf] / [heroAspectRatio]）；
 *  - 内容：EXIF / AI 文案 / 定位 / 成片对比 有则显示、无则不占位；
 *  - 材质：按钮与输入框是液态玻璃，照片上的玻璃采样的是照片本身；
 *  - 尺寸：间距走 4dp 网格，触控区 48dp，文字走 M3 type scale。
 *
 * 状态（加载/错误/评论草稿）由 Activity 持有，这里只做纯展示，
 * 所以同一份 UI 能用真实数据渲染，也能被 Preview 喂假数据。
 */
@Composable
fun PostDetailScreen(
    post: PostItem?,
    comments: List<CommentItem>,
    state: PostDetailState,
    commentDraft: String,
    onCommentDraftChange: (String) -> Unit,
    actions: PostDetailActions,
    modifier: Modifier = Modifier
) {
    val dark = AppColor.isDark
    // 没有帖子时不套作品色板：否则会用空种子算出一套莫名其妙的颜色
    val palette = remember(post, dark) {
        post?.let { PostTone.palette(seedOf(it), dark) }
    }

    PostToneTheme(palette) {
        // 尺寸一变（旋转/分屏）就整页重建：玻璃采样的是上一帧的 GraphicsLayer，
        // 沿用它在新的尺寸下容易出现空图层采样，进而把 RenderThread 打崩。
        val configuration = LocalConfiguration.current
        key(configuration.screenWidthDp, configuration.screenHeightDp, configuration.orientation) {
        val scheme = MaterialTheme.colorScheme
        val snackbar = remember { SnackbarHostState() }
        val scope = rememberCoroutineScope()
        val context = LocalContext.current
        val clipboard = LocalClipboardManager.current

        // 页头永远是照片：状态栏图标强制白色，离开本页再交还给主题。
        // 否则浅色主题下进来看一张夜景，时间/电量是黑字，直接看不见。
        val view = LocalView.current
        DisposableEffect(view) {
            val window = (view.context as? android.app.Activity)?.window
            val controller = window?.let { WindowCompat.getInsetsController(it, view) }
            val previous = controller?.isAppearanceLightStatusBars
            controller?.isAppearanceLightStatusBars = false
            onDispose {
                if (controller != null && previous != null) {
                    controller.isAppearanceLightStatusBars = previous
                }
            }
        }

        val toast: (String) -> Unit = { message ->
            scope.launch { snackbar.showSnackbar(message) }
        }

        Box(
            modifier = modifier
                .fillMaxSize()
                .background(scheme.background)
        ) {
            PostGlow()

            when {
                state.phase == DetailPhase.ERROR -> DetailError(
                    message = state.error ?: "作品加载失败",
                    onRetry = actions.onRetry,
                    onBack = actions.onBack,
                    modifier = Modifier.fillMaxSize()
                )

                post == null -> DetailSkeleton(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                )

                else -> {
                    val pages = remember(post.id, post.image_url, post.processed_url, post.thumbnail_url) {
                        pagesOf(post)
                    }
                    val stats = remember(
                        post.id, post.aperture, post.shutter_speed, post.iso,
                        post.focal_length, post.ev_value, post.pixel_width, post.pixel_height
                    ) { exifStatsOf(post) }
                    val aiCaption = remember(post.id, post.ai_caption, post.description) {
                        aiCaptionOf(post)
                    }
                    val styleTags = remember(post.id, post.style) { styleTagsOf(post) }
                    val orderedComments = remember(comments, post.user_id, state.commentsAscending) {
                        sortComments(comments, post.user_id, state.commentsAscending)
                    }

                    val onShare: () -> Unit = {
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, titleOf(post))
                            putExtra(Intent.EXTRA_TEXT, shareTextOf(post))
                        }
                        context.startActivity(Intent.createChooser(intent, "分享作品"))
                    }
                    // 作品导出：把原图字节存进系统相册。任务书「创建、保存、
                    // 查看、收藏、删除、导出及发布管理」里的导出就是这一步。
                    var saving by remember { mutableStateOf(false) }
                    val onSave: () -> Unit = {
                        if (!saving) {
                            saving = true
                            scope.launch {
                                val ok = withContext(Dispatchers.IO) {
                                    val bytes = ApiClient.downloadBytes(post.image_url)
                                    bytes != null && ImageIo.saveBytesToMediaStore(
                                        ctx = context,
                                        bytes = bytes,
                                        fileName = "NEGATIVE_SPACE_${post.id}.jpg"
                                    ) != null
                                }
                                saving = false
                                toast(if (ok) "已保存到相册" else "保存失败，请检查网络后重试")
                            }
                        }
                    }
                    val onCopyCaption: () -> Unit = {
                        clipboard.setText(AnnotatedString(titleOf(post)))
                        toast("文案已复制")
                    }
                    val onOpenMap: () -> Unit = {
                        val uri = geoUriOf(post)
                        if (uri == null) {
                            toast("这篇作品没有留下定位")
                        } else {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)))
                            }.onFailure { toast("没有可打开地图的应用") }
                        }
                    }

                    DetailBody(
                        post = post,
                        pages = pages,
                        stats = stats,
                        aiCaption = aiCaption,
                        styleTags = styleTags,
                        comments = orderedComments,
                        state = state,
                        commentDraft = commentDraft,
                        onCommentDraftChange = onCommentDraftChange,
                        actions = actions,
                        onShare = onShare,
                        onCopyCaption = onCopyCaption,
                        onOpenMap = onOpenMap,
                        saving = saving,
                        onSave = onSave
                    )
                }
            }

            SnackbarHost(
                hostState = snackbar,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 88.dp, start = Space.l, end = Space.l)
            )
        }
        }
    }
}

/** 页面底噪：作品主色在顶部晕开，往下回到 M3 的 surface */
@Composable
private fun PostGlow() {
    val scheme = MaterialTheme.colorScheme
    val seed = LocalPostTone.current?.seed ?: scheme.primary
    val dark = scheme.background.luminanceIsDark()
    Box(
        Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.6f)
            .background(
                Brush.verticalGradient(
                    0f to seed.copy(alpha = if (dark) 0.26f else 0.16f),
                    0.5f to seed.copy(alpha = if (dark) 0.07f else 0.05f),
                    1f to Color.Transparent
                )
            )
    )
}

// ============================================================
// 主体：手机单栏 / 宽屏双栏
// ============================================================

@Composable
private fun DetailBody(
    post: PostItem,
    pages: List<PhotoPage>,
    stats: List<ExifStat>,
    aiCaption: String?,
    styleTags: List<String>,
    comments: List<CommentItem>,
    state: PostDetailState,
    commentDraft: String,
    onCommentDraftChange: (String) -> Unit,
    actions: PostDetailActions,
    onShare: () -> Unit,
    onCopyCaption: () -> Unit,
    onOpenMap: () -> Unit,
    saving: Boolean,
    onSave: () -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // 有 ROM 在 IME 弹出时会把窗口 resize（根布局变矮），此时 WindowInsets.ime
        // 仍然报满高度；直接 imePadding() 会把输入框顶到屏幕中间。
        // 这里只补"窗口没被顶起来的那部分"，两套行为都能对上。
        val imeExtra = rememberImeExtraPadding(constraints.maxHeight)

        // M3 自适应断点：>= 720dp 视为"展开宽度"，照片与信息分成两栏
        if (maxWidth >= 720.dp) {
            WideDetail(
                post = post,
                pages = pages,
                stats = stats,
                aiCaption = aiCaption,
                styleTags = styleTags,
                comments = comments,
                state = state,
                commentDraft = commentDraft,
                onCommentDraftChange = onCommentDraftChange,
                actions = actions,
                onShare = onShare,
                onCopyCaption = onCopyCaption,
                onOpenMap = onOpenMap,
                saving = saving,
                onSave = onSave,
                imeExtra = imeExtra
            )
        } else {
            PhoneDetail(
                post = post,
                pages = pages,
                stats = stats,
                aiCaption = aiCaption,
                styleTags = styleTags,
                comments = comments,
                state = state,
                commentDraft = commentDraft,
                onCommentDraftChange = onCommentDraftChange,
                actions = actions,
                onShare = onShare,
                onCopyCaption = onCopyCaption,
                onOpenMap = onOpenMap,
                saving = saving,
                onSave = onSave,
                maxWidth = maxWidth,
                maxHeight = maxHeight,
                imeExtra = imeExtra
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhoneDetail(
    post: PostItem,
    pages: List<PhotoPage>,
    stats: List<ExifStat>,
    aiCaption: String?,
    styleTags: List<String>,
    comments: List<CommentItem>,
    state: PostDetailState,
    commentDraft: String,
    onCommentDraftChange: (String) -> Unit,
    actions: PostDetailActions,
    onShare: () -> Unit,
    onCopyCaption: () -> Unit,
    onOpenMap: () -> Unit,
    saving: Boolean,
    onSave: () -> Unit,
    maxWidth: Dp,
    maxHeight: Dp,
    imeExtra: Dp
) {
    // 内容层：录进 GraphicsLayer，顶栏/底栏的玻璃采样它（不是在采样自己）
    val pageBackdrop = rememberLayerBackdrop()
    val heroBackdrop = rememberLayerBackdrop()
    val listState = rememberLazyListState()
    val pagerState = rememberPagerState(pageCount = { pages.size.coerceAtLeast(1) })
    val navInset = navigationBarGap()
    val composerHeight = 72.dp + navInset
    val heroHeight = heroHeightFor(post, maxWidth, maxHeight)

    val scrolled by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 96
        }
    }

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .layerBackdrop(pageBackdrop)
        ) {
            PullToRefreshBox(
                isRefreshing = state.refreshing,
                onRefresh = actions.onRefresh,
                modifier = Modifier.fillMaxSize()
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = composerHeight + Space.xl)
                ) {
                    item(key = "hero") {
                        HeroSection(
                            post = post,
                            pages = pages,
                            styleTags = styleTags,
                            pagerState = pagerState,
                            heroHeight = heroHeight,
                            heroBackdrop = heroBackdrop,
                            listState = listState,
                            scrolled = scrolled,
                            actions = actions
                        )
                    }
                    item(key = "author") { AuthorSection(post = post, actions = actions) }
                    item(key = "title") {
                        TitleSection(post = post, commentCount = comments.size, onCopyCaption = onCopyCaption)
                    }
                    if (stats.isNotEmpty()) item(key = "exif") { ExifSection(stats = stats) }
                    if (aiCaption != null) {
                        item(key = "ai") { AiCaptionSection(caption = aiCaption, onCopy = onCopyCaption) }
                    }
                    if (hasLocation(post)) {
                        item(key = "location") { LocationSection(post = post, onOpenMap = onOpenMap) }
                    }
                    item(key = "comments_title") {
                        CommentsHeader(
                            count = comments.size,
                            ascending = state.commentsAscending,
                            onToggleOrder = actions.onToggleCommentOrder
                        )
                    }
                    if (comments.isEmpty()) {
                        item(key = "comments_empty") {
                            EmptyComments(loading = state.loadingComments)
                        }
                    } else {
                        items(comments, key = { it.id }) { comment ->
                            CommentRow(comment = comment, isAuthor = comment.user_id == post.user_id)
                        }
                    }
                    item(key = "bottom") { Spacer(Modifier.height(Space.xxl)) }
                }
            }
        }

        // 底栏压住内容时，让内容"渐隐"进去，而不是被硬生生截断
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(composerHeight + Space.l)
                .background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.55f to MaterialTheme.colorScheme.background.copy(alpha = 0.86f),
                        1f to MaterialTheme.colorScheme.background
                    )
                )
        )

        GlassTopBar(
            backdrop = pageBackdrop,
            title = post.username,
            subtitle = "的作品",
            titleVisible = scrolled,
            bookmarked = post.favorited,
            onBack = actions.onBack,
            onShare = onShare,
            onBookmark = actions.onBookmark,
            saving = saving,
            onSave = onSave,
            modifier = Modifier.align(Alignment.TopCenter)
        )

        ComposerBar(
            draft = commentDraft,
            onDraftChange = onCommentDraftChange,
            sending = state.sendingComment,
            backdrop = pageBackdrop,
            onSend = actions.onSendComment,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = imeExtra)
        )
    }
}

@Composable
private fun WideDetail(
    post: PostItem,
    pages: List<PhotoPage>,
    stats: List<ExifStat>,
    aiCaption: String?,
    styleTags: List<String>,
    comments: List<CommentItem>,
    state: PostDetailState,
    commentDraft: String,
    onCommentDraftChange: (String) -> Unit,
    actions: PostDetailActions,
    onShare: () -> Unit,
    onCopyCaption: () -> Unit,
    onOpenMap: () -> Unit,
    saving: Boolean,
    onSave: () -> Unit,
    imeExtra: Dp
) {
    val heroBackdrop = rememberLayerBackdrop()
    val listBackdrop = rememberLayerBackdrop()
    val listState = rememberLazyListState()
    val pagerState = rememberPagerState(pageCount = { pages.size.coerceAtLeast(1) })
    val navInset = navigationBarGap()
    val composerHeight = 72.dp + navInset

    Row(Modifier.fillMaxSize()) {
        // 左：作品本体铺满一栏，玻璃按钮浮在照片上
        Box(Modifier.weight(1.15f).fillMaxHeight()) {
            HeroPane(
                post = post,
                pages = pages,
                styleTags = styleTags,
                pagerState = pagerState,
                heroBackdrop = heroBackdrop,
                actions = actions,
                shape = RoundedCornerShape(topEnd = Radius.hero, bottomEnd = Radius.hero)
            )
            GlassIconButton(
                backdrop = heroBackdrop,
                icon = Icons.Rounded.ArrowBack,
                contentDescription = "返回",
                onClick = actions.onBack,
                onImage = true,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(Space.l)
            )
        }

        // 右：信息与评论，独立滚动
        Column(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.94f))
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .layerBackdrop(listBackdrop),
                contentPadding = PaddingValues(top = Space.xs, bottom = composerHeight + Space.l)
            ) {
                item(key = "head") {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Space.xl, vertical = Space.m),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "作品",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.weight(1f))
                        // 注意：这两个按钮在 listBackdrop 录制的图层内部，
                        // 传 backdrop = listBackdrop 会采到自己 → RenderNode 递归 → 原生崩溃。
                        // 层内一律用静态玻璃，层的采样只留给层外的顶栏/底栏。
                        GlassIconButton(
                            backdrop = null,
                            icon = Icons.Rounded.Share,
                            contentDescription = "分享",
                            onClick = onShare,
                            size = 40.dp
                        )
                        Spacer(Modifier.width(Space.s))
                        GlassIconButton(
                            backdrop = null,
                            icon = Icons.Rounded.Download,
                            contentDescription = "保存到相册",
                            onClick = onSave,
                            enabled = !saving,
                            size = 40.dp
                        )
                        Spacer(Modifier.width(Space.s))
                        GlassIconButton(
                            backdrop = null,
                            icon = if (post.favorited) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                            contentDescription = if (post.favorited) "取消收藏" else "收藏",
                            onClick = actions.onBookmark,
                            iconTint = if (post.favorited) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface,
                            size = 40.dp
                        )
                    }
                }
                item(key = "author") { AuthorSection(post = post, actions = actions) }
                item(key = "title") {
                    TitleSection(post = post, commentCount = comments.size, onCopyCaption = onCopyCaption)
                }
                if (stats.isNotEmpty()) item(key = "exif") { ExifSection(stats = stats) }
                if (aiCaption != null) {
                    item(key = "ai") { AiCaptionSection(caption = aiCaption, onCopy = onCopyCaption) }
                }
                if (hasLocation(post)) {
                    item(key = "location") { LocationSection(post = post, onOpenMap = onOpenMap) }
                }
                item(key = "comments_title") {
                    CommentsHeader(
                        count = comments.size,
                        ascending = state.commentsAscending,
                        onToggleOrder = actions.onToggleCommentOrder
                    )
                }
                if (comments.isEmpty()) {
                    item(key = "comments_empty") {
                        EmptyComments(loading = state.loadingComments)
                    }
                } else {
                    items(comments, key = { it.id }) { comment ->
                        CommentRow(comment = comment, isAuthor = comment.user_id == post.user_id)
                    }
                }
            }
            ComposerBar(
                draft = commentDraft,
                onDraftChange = onCommentDraftChange,
                sending = state.sendingComment,
                backdrop = listBackdrop,
                onSend = actions.onSendComment,
                modifier = Modifier.padding(bottom = imeExtra)
            )
        }
    }
}

/**
 * 首图高度：按照片比例算，并按照片"版式"设上限。
 * 上限除了按比例，还要给"第一屏至少露出作者 + 标题"留位置，
 * 所以再夹一道屏高 52% —— 竖幅长图不会把正文全部推到折叠线以下。
 */
@Composable
private fun heroHeightFor(post: PostItem, maxWidth: Dp, maxHeight: Dp): Dp {
    val raw = maxWidth / heroAspectRatio(post)
    val byEdition = when (editionOf(post)) {
        PostEdition.ULTRA_WIDE -> 300.dp
        PostEdition.LANDSCAPE -> 330.dp
        PostEdition.PORTRAIT -> 520.dp
        PostEdition.ULTRA_TALL -> 560.dp
        PostEdition.UNKNOWN -> 440.dp
    }
    val cap = minOf(byEdition, maxHeight * 0.52f)
    return raw.coerceIn(240.dp, cap)
}

// ============================================================
// 首图
// ============================================================

@Composable
private fun HeroSection(
    post: PostItem,
    pages: List<PhotoPage>,
    styleTags: List<String>,
    pagerState: PagerState,
    heroHeight: Dp,
    heroBackdrop: LayerBackdrop,
    listState: LazyListState,
    scrolled: Boolean,
    actions: PostDetailActions
) {
    // 只有列表还在顶部时才计算视差，划走之后不做无谓的读取
    val offsetPx by remember {
        derivedStateOf {
            if (listState.firstVisibleItemIndex == 0) listState.firstVisibleItemScrollOffset else 0
        }
    }
    val density = LocalDensity.current

    Box(
        Modifier
            .fillMaxWidth()
            .height(heroHeight)
            .clip(RoundedCornerShape(bottomStart = Radius.hero, bottomEnd = Radius.hero))
    ) {
        // 视差只挪照片：标签和按钮停在原位，不会被放大到裁切边界外
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationY = -offsetPx * 0.16f
                }
        ) {
            HeroPager(
                pages = pages,
                pagerState = pagerState,
                heroBackdrop = heroBackdrop,
                liked = post.liked,
                onDoubleTapLike = actions.onLike
            )
        }

        // 顶部压暗：逆光/夜景照片上状态栏和返回键也要看得清
        Box(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.42f)
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.52f),
                        0.55f to Color.Black.copy(alpha = 0.18f),
                        1f to Color.Transparent
                    )
                )
        )
        // 底部只压一层很轻的暗角给标签垫底：照片不能被"白雾"糊掉下半截
        Box(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.22f)
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.26f)
                    )
                )
        )

        // 成片/原图 + 风格标签，玻璃背后是真实像素
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(horizontal = Space.xl, vertical = Space.l),
            horizontalArrangement = Arrangement.spacedBy(Space.s),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (pages.size > 1) {
                val scope = rememberCoroutineScope()
                pages.forEachIndexed { index, page ->
                    val selected = pagerState.currentPage == index
                    GlassChip(
                        text = page.label,
                        backdrop = heroBackdrop,
                        tint = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.46f) else null,
                        contentColor = Color.White,
                        onClick = { scope.launch { pagerState.animateScrollToPage(index) } }
                    )
                }
            }
            styleTags.take(2).forEach { tag ->
                GlassChip(text = tag, backdrop = heroBackdrop, contentColor = Color.White)
            }
        }

        // 浮在照片上的操作：点赞（双击同效）与收藏。
        // 页面往下滚、这些按钮滑进顶栏区域后就淡出——否则会和顶栏的分享/收藏叠在一起。
        androidx.compose.animation.AnimatedVisibility(
            visible = !scrolled,
            enter = androidx.compose.animation.fadeIn(
                androidx.compose.animation.core.tween(Motion.fast)
            ),
            exit = androidx.compose.animation.fadeOut(
                androidx.compose.animation.core.tween(Motion.fast)
            ),
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = Space.m)
                .offset(y = with(density) { (-offsetPx * 0.05f).toDp() }.coerceIn(-40.dp, 0.dp))
        ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(Space.s),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            GlassCounterButton(
                backdrop = heroBackdrop,
                icon = if (post.liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                count = post.like_count,
                contentDescription = if (post.liked) "取消点赞" else "点赞",
                active = post.liked,
                activeColor = MaterialTheme.colorScheme.error,
                onClick = actions.onLike
            )
            GlassCounterButton(
                backdrop = heroBackdrop,
                icon = if (post.favorited) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                count = null,
                contentDescription = if (post.favorited) "取消收藏" else "收藏",
                active = post.favorited,
                activeColor = MaterialTheme.colorScheme.primary,
                onClick = actions.onBookmark
            )
        }
        }
    }
}

/** 照片层独立录进 backdrop：上面的玻璃采样的是照片本身 */
@Composable
private fun HeroPager(
    pages: List<PhotoPage>,
    pagerState: PagerState,
    heroBackdrop: LayerBackdrop,
    liked: Boolean,
    onDoubleTapLike: () -> Unit
) {
    val burst = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()

    fun fireBurst() {
        scope.launch {
            burst.snapTo(0.62f)
            burst.animateTo(1.02f, spring(dampingRatio = 0.42f, stiffness = 520f))
            burst.animateTo(0f, tween(240))
        }
    }

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .layerBackdrop(heroBackdrop)
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize()
            ) { page ->
                val item = pages.getOrNull(page)
                AsyncImage(
                    model = ApiClient.resolveImageUrl(item?.url ?: ""),
                    contentDescription = "作品照片",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(item?.url) {
                            detectTapGestures(
                                onDoubleTap = {
                                    if (!liked) onDoubleTapLike()
                                    fireBurst()
                                }
                            )
                        }
                )
            }
        }

        if (burst.value > 0.01f) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = burst.value
                        scaleY = burst.value
                        alpha = (burst.value * 1.4f).coerceIn(0f, 1f)
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Favorite,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.92f),
                    modifier = Modifier.size(96.dp)
                )
            }
        }

        // 极轻的暗角，让照片像"印出来"的
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        0.55f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.18f)
                    )
                )
        )
    }
}

/** 宽屏左栏：照片铺满，不做视差 */
@Composable
private fun HeroPane(
    post: PostItem,
    pages: List<PhotoPage>,
    styleTags: List<String>,
    pagerState: PagerState,
    heroBackdrop: LayerBackdrop,
    actions: PostDetailActions,
    shape: RoundedCornerShape
) {
    val scope = rememberCoroutineScope()
    Box(
        Modifier
            .fillMaxSize()
            .clip(shape)
    ) {
        HeroPager(
            pages = pages,
            pagerState = pagerState,
            heroBackdrop = heroBackdrop,
            liked = post.liked,
            onDoubleTapLike = actions.onLike
        )
        Box(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.3f)
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.35f),
                        1f to Color.Transparent
                    )
                )
        )
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(Space.xl),
            horizontalArrangement = Arrangement.spacedBy(Space.s)
        ) {
            if (pages.size > 1) {
                pages.forEachIndexed { index, page ->
                    GlassChip(
                        text = page.label,
                        backdrop = heroBackdrop,
                        tint = if (pagerState.currentPage == index)
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.46f) else null,
                        contentColor = Color.White,
                        onClick = { scope.launch { pagerState.animateScrollToPage(index) } }
                    )
                }
            }
            styleTags.take(2).forEach { GlassChip(text = it, backdrop = heroBackdrop, contentColor = Color.White) }
        }
    }
}

// ============================================================
// 作者 / 标题 / 参数 / AI / 定位
// ============================================================

@Composable
private fun AuthorSection(post: PostItem, actions: PostDetailActions) {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminanceIsDark()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.xl, vertical = Space.s),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CommentAvatar(name = post.username, size = 44.dp)
        Spacer(Modifier.width(Space.m))
        Column(
            Modifier
                .weight(1f)
                .clip(RoundedCornerShape(Radius.s))
                .clickableNoIndication(actions.onOpenAuthor)
                .padding(vertical = Space.xs)
        ) {
            Text(
                text = post.username.ifBlank { "匿名摄影师" },
                style = MaterialTheme.typography.titleMedium,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "查看主页 · 更多作品",
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant
            )
        }
        if (UserManager.userId == post.user_id && UserManager.isLoggedIn) {
            GlassIconButton(
                backdrop = null,
                icon = Icons.Rounded.Edit,
                contentDescription = "编辑作品",
                onClick = actions.onEdit,
                tint = glassTint(dark),
                size = 40.dp,
                iconSize = 18.dp,
                iconTint = scheme.onSurface
            )
        } else {
            GlassButton(
                backdrop = null,
                text = if (post.followed) "已关注" else "关注",
                onClick = actions.onFollow,
                leadingIcon = if (post.followed) null else Icons.Rounded.PersonAdd,
                accent = !post.followed,
                selected = post.followed
            )
        }
    }
}

@Composable
private fun TitleSection(post: PostItem, commentCount: Int, onCopyCaption: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val title = titleOf(post)
    val body = bodyOf(post)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.xl, vertical = Space.xs)
    ) {
        ReviewBanner(post)
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            color = scheme.onSurface,
            modifier = Modifier
                .clip(RoundedCornerShape(Radius.s))
                .clickableNoIndication(onCopyCaption)
        )
        if (body.isNotBlank() && body != title) {
            Spacer(Modifier.height(Space.s))
            Text(
                text = body,
                style = MaterialTheme.typography.bodyLarge,
                color = scheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(Space.m))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.xs)
        ) {
            MetaDot()
            Text(
                text = relativeTime(post.created_at),
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant
            )
            MetaDot()
            Text(
                text = "${formatCount(post.view_count)} 浏览",
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant
            )
            MetaDot()
            Text(
                text = "$commentCount 评论",
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant
            )
        }
    }
}

/**
 * 审核状态横幅：只有作者本人看自己的作品时才出现。
 *
 * 社区产品里"作品被拒了但作者不知道为什么"是最容易引发投诉的点，
 * 所以这里把结论和原因直接摆在标题上方，并告诉作者下一步该做什么。
 */
@Composable
private fun ReviewBanner(post: PostItem) {
    if (!UserManager.isLoggedIn || UserManager.userId != post.user_id) return
    val status = post.status.ifBlank { "approved" }
    if (status == "approved") return

    val scheme = MaterialTheme.colorScheme
    val rejected = status == "rejected"
    val container = if (rejected) scheme.errorContainer else scheme.secondaryContainer
    val content = if (rejected) scheme.onErrorContainer else scheme.onSecondaryContainer
    val title = if (rejected) "未通过审核" else "审核中"
    val hint = if (rejected) {
        val note = post.review_note.ifBlank { "文案或图片不符合社区规范" }
        "$note。修改文案保存后会自动重新审核。"
    } else {
        "作品已提交，规则审核结果稍后更新。"
    }

    Row(
        Modifier
            .fillMaxWidth()
            .padding(bottom = Space.m)
            .clip(RoundedCornerShape(Radius.m))
            .background(container.copy(alpha = 0.55f))
            .padding(horizontal = Space.m, vertical = Space.s),
        verticalAlignment = Alignment.Top
    ) {
        Icon(
            imageVector = if (rejected) Icons.Rounded.Info else Icons.Rounded.Schedule,
            contentDescription = null,
            tint = content,
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(Space.s))
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = content
            )
            Text(
                text = hint,
                style = MaterialTheme.typography.labelMedium,
                color = content.copy(alpha = 0.82f)
            )
        }
    }
}

@Composable
private fun MetaDot() {
    Box(
        Modifier
            .size(3.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.outlineVariant)
    )
}

@Composable
private fun ExifSection(stats: List<ExifStat>) {
    val scheme = MaterialTheme.colorScheme
    GlassPanel(
        backdrop = null,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.xl, vertical = Space.xs)
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = null,
                    tint = scheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(Space.s))
                Text(
                    text = "拍摄参数",
                    style = MaterialTheme.typography.labelLarge,
                    color = scheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(Space.m))
            stats.chunked(3).forEachIndexed { rowIndex, row ->
                if (rowIndex > 0) Spacer(Modifier.height(Space.m))
                Row(Modifier.fillMaxWidth()) {
                    row.forEach { stat ->
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = stat.value,
                                style = MaterialTheme.typography.titleMedium,
                                color = scheme.onSurface
                            )
                            Text(
                                text = stat.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = scheme.onSurfaceVariant
                            )
                        }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun AiCaptionSection(caption: String, onCopy: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    GlassPanel(
        backdrop = null,
        tint = scheme.primaryContainer.copy(alpha = 0.34f),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.xl, vertical = Space.s)
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = scheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(Space.s))
                Text(
                    text = "AI 文案",
                    style = MaterialTheme.typography.labelLarge,
                    color = scheme.primary
                )
                Spacer(Modifier.weight(1f))
                GlassChip(
                    text = "复制",
                    onImage = false,
                    leadingIcon = Icons.Rounded.ContentCopy,
                    onClick = onCopy
                )
            }
            Spacer(Modifier.height(Space.s))
            Text(
                text = caption,
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurface
            )
        }
    }
}

@Composable
private fun LocationSection(post: PostItem, onOpenMap: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val coords = if (post.latitude != 0.0 || post.longitude != 0.0) {
        String.format(Locale.CHINA, "%.4f, %.4f", post.latitude, post.longitude)
    } else {
        ""
    }
    val altitude = if (post.gps_altitude > 0.0) {
        String.format(Locale.CHINA, " · 海拔 %.0fm", post.gps_altitude)
    } else {
        ""
    }

    GlassPanel(
        backdrop = null,
        onClick = onOpenMap,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.xl, vertical = Space.xs)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(scheme.secondaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Place,
                    contentDescription = null,
                    tint = scheme.onSecondaryContainer,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(Modifier.width(Space.m))
            Column(Modifier.weight(1f)) {
                Text(
                    text = post.location_name.ifBlank { "未知地点" },
                    style = MaterialTheme.typography.titleSmall,
                    color = scheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (coords.isNotBlank() || altitude.isNotBlank()) {
                    Text(
                        text = coords + altitude,
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurfaceVariant
                    )
                }
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

// ============================================================
// 评论
// ============================================================

@Composable
private fun CommentsHeader(count: Int, ascending: Boolean, onToggleOrder: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = Space.xl, end = Space.m, top = Space.l, bottom = Space.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "评论",
            style = MaterialTheme.typography.titleMedium,
            color = scheme.onSurface
        )
        Spacer(Modifier.width(Space.s))
        Text(
            text = if (count > 99) "99+" else count.toString(),
            style = MaterialTheme.typography.labelMedium,
            color = scheme.onPrimaryContainer,
            modifier = Modifier
                .clip(RoundedCornerShape(percent = 50))
                .background(scheme.primaryContainer)
                .padding(horizontal = 8.dp, vertical = 2.dp)
        )
        Spacer(Modifier.weight(1f))
        TextButton(onClick = onToggleOrder) {
            Icon(
                imageVector = Icons.Rounded.SwapVert,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(Space.xs))
            Text(
                text = if (ascending) "最早在前" else "最新在前",
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}

/** 评论区空态：做成一行说明，不用 64dp 的插画圈 —— 那个会把页面顶成一屏空白 */
@Composable
private fun EmptyComments(loading: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.xl, vertical = Space.l),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 1.6.dp,
                color = scheme.primary
            )
        } else {
            Icon(
                imageVector = Icons.Outlined.ChatBubbleOutline,
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
        Spacer(Modifier.width(Space.m))
        Column {
            Text(
                text = if (loading) "正在加载评论…" else "还没有评论",
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurface
            )
            if (!loading) {
                Text(
                    text = "说点什么，让这张照片被记住",
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun CommentRow(comment: CommentItem, isAuthor: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.xl, vertical = Space.s),
        verticalAlignment = Alignment.Top
    ) {
        CommentAvatar(name = comment.username, size = 34.dp)
        Spacer(Modifier.width(Space.m))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = comment.username.ifBlank { "匿名" },
                    style = MaterialTheme.typography.titleSmall,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (isAuthor) {
                    Spacer(Modifier.width(Space.xs + 2.dp))
                    Text(
                        text = "作者",
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onPrimaryContainer,
                        modifier = Modifier
                            .clip(RoundedCornerShape(Radius.xs))
                            .background(scheme.primaryContainer)
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
                Spacer(Modifier.weight(1f))
                Text(
                    text = commentAge(comment.created_at),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(3.dp))
            Text(
                text = comment.content,
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurface.copy(alpha = 0.88f)
            )
        }
    }
}

@Composable
private fun CommentAvatar(name: String, size: Dp) {
    val scheme = MaterialTheme.colorScheme
    val palette = LocalPostTone.current
    val bg = if (palette != null) avatarColorOf(name, palette.scheme) else avatarColorOf(name, scheme)
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(bg),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = avatarInitialOf(name),
            style = MaterialTheme.typography.titleSmall,
            color = PostTone.readableOn(bg),
            fontWeight = FontWeight.SemiBold,
            fontSize = (size.value * 0.4f).sp
        )
    }
}

// ============================================================
// 顶栏 / 底栏（不在内容层里，因此能真实采样到滚动内容）
// ============================================================

@Composable
private fun GlassTopBar(
    backdrop: LayerBackdrop,
    title: String,
    subtitle: String,
    titleVisible: Boolean,
    bookmarked: Boolean,
    onBack: () -> Unit,
    onShare: () -> Unit,
    onBookmark: () -> Unit,
    saving: Boolean,
    onSave: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminanceIsDark()
    val titleAlpha by animateFloatAsState(
        targetValue = if (titleVisible) 1f else 0f,
        animationSpec = tween(Motion.normal, easing = Ease.emphasized),
        label = "topbar_title"
    )
    Box(
        modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .height(64.dp)
    ) {
        Row(
            Modifier
                .fillMaxSize()
                .padding(horizontal = Space.m),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GlassIconButton(
                backdrop = backdrop,
                icon = Icons.Rounded.ArrowBack,
                contentDescription = "返回",
                onClick = onBack,
                onImage = titleAlpha < 0.5f
            )
            Spacer(Modifier.weight(1f))
            GlassIconButton(
                backdrop = backdrop,
                icon = Icons.Rounded.Share,
                contentDescription = "分享",
                onClick = onShare,
                onImage = titleAlpha < 0.5f
            )
            Spacer(Modifier.width(Space.s))
            GlassIconButton(
                backdrop = backdrop,
                icon = Icons.Rounded.Download,
                contentDescription = "保存到相册",
                onClick = onSave,
                enabled = !saving,
                onImage = titleAlpha < 0.5f
            )
            Spacer(Modifier.width(Space.s))
            GlassIconButton(
                backdrop = backdrop,
                icon = if (bookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                contentDescription = if (bookmarked) "取消收藏" else "收藏",
                onClick = onBookmark,
                iconTint = if (bookmarked) scheme.primary else scheme.onSurface,
                onImage = titleAlpha < 0.5f
            )
        }
        // 标题胶囊：滚动之后才出现，本身也是一块玻璃
        Box(
            Modifier
                .align(Alignment.Center)
                .alpha(titleAlpha)
                .clip(RoundedCornerShape(percent = 50))
                .background(glassTint(dark, emphasis = 0.9f, strong = true))
                .padding(horizontal = Space.l, vertical = 6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title.ifBlank { "作品" },
                    style = MaterialTheme.typography.labelLarge,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 150.dp)
                )
                Spacer(Modifier.width(Space.xs))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ComposerBar(
    draft: String,
    onDraftChange: (String) -> Unit,
    sending: Boolean,
    backdrop: LayerBackdrop,
    onSend: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminanceIsDark()
    val enabled = draft.trim().isNotEmpty() && !sending
    val sendScale by animateFloatAsState(
        targetValue = if (enabled) 1f else 0.94f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 500f),
        label = "send_scale"
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = navigationBarGap())
            .padding(horizontal = Space.m, vertical = Space.m - 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GlassTextField(
            value = draft,
            onValueChange = onDraftChange,
            backdrop = backdrop,
            placeholder = "说点什么…",
            enabled = !sending,
            maxLines = 3,
            onSend = { onSend(draft.trim()) },
            blur = 0.dp,
            strongGlass = true,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(Space.s))
        Box(
            Modifier
                .graphicsLayer {
                    scaleX = sendScale
                    scaleY = sendScale
                }
                .size(48.dp)
        ) {
            if (sending) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                        .background(scheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = scheme.primary
                    )
                }
            } else {
                GlassIconButton(
                    backdrop = backdrop,
                    icon = Icons.Rounded.Send,
                    contentDescription = "发送评论",
                    onClick = { onSend(draft.trim()) },
                    enabled = enabled,
                    tint = if (enabled) scheme.primary.copy(alpha = 0.9f)
                    else glassTint(dark),
                    iconTint = if (enabled) scheme.onPrimary else scheme.onSurfaceVariant,
                    chromatic = false,
                    size = 48.dp,
                    iconSize = 20.dp
                )
            }
        }
    }
}

// ============================================================
// 加载 / 错误
// ============================================================

@Composable
private fun DetailSkeleton(modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val pulse = remember { Animatable(0.45f) }
    LaunchedEffect(Unit) {
        pulse.animateTo(0.85f, tween(700, easing = Ease.standard))
    }
    Column(modifier) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(420.dp)
                .background(scheme.surfaceContainerHigh.copy(alpha = pulse.value))
        )
        Column(Modifier.padding(Space.xl)) {
            repeat(3) { index ->
                Box(
                    Modifier
                        .fillMaxWidth(if (index == 0) 0.62f else 1f)
                        .height(if (index == 0) 22.dp else 14.dp)
                        .clip(RoundedCornerShape(Radius.s))
                        .background(scheme.surfaceContainerHigh.copy(alpha = pulse.value))
                )
                Spacer(Modifier.height(Space.m))
            }
        }
    }
}

@Composable
private fun DetailError(
    message: String,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(Space.xxl),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "这篇作品暂时看不到",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(Space.s))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(Space.xl))
        Row(horizontalArrangement = Arrangement.spacedBy(Space.m)) {
            GlassButton(backdrop = null, text = "重试", onClick = onRetry, accent = true)
            GlassButton(backdrop = null, text = "返回", onClick = onBack)
        }
    }
}

// ============================================================
// 小工具
// ============================================================

/**
 * 底部虚拟导航条要留的高度。
 *
 * 注意：键盘弹出时 `WindowInsets.navigationBars` 在部分 ROM 上会被撑成键盘高度，
 * 此时底部空间已经由 IME 处理，不能再让一次，否则输入框会被顶到屏幕中间。
 */
@Composable
private fun navigationBarGap(): Dp {
    val density = LocalDensity.current
    val imeBottom = WindowInsets.ime.getBottom(density)
    if (imeBottom > 0) return 0.dp
    return WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
}

/**
 * IME 还要额外让出多少高度。
 *
 * 两种宿主行为都见过：
 *  · 窗口被 resize（根布局已经变矮）→ 已经让过了，这里返回 0；
 *  · 真·edge-to-edge（窗口不变）→ 返回完整的 IME 高度。
 * 用"屏幕高度 − 当前根布局高度"当作已被让出的量，取差额，避免双重 padding。
 */
@Composable
private fun rememberImeExtraPadding(rootHeightPx: Int): Dp {
    val density = LocalDensity.current
    val imeBottom = WindowInsets.ime.getBottom(density)
    // 记住"没有键盘时"窗口有多高：键盘弹出后窗口若被 resize，这个差值就是已经被让出的量
    var tallest by remember { mutableIntStateOf(rootHeightPx) }
    if (imeBottom == 0 && rootHeightPx > tallest) tallest = rootHeightPx
    val lostByResize = (tallest - rootHeightPx).coerceAtLeast(0)
    val extraPx = (imeBottom - lostByResize).coerceAtLeast(0)
    return with(density) { extraPx.toDp() }
}

private fun Color.luminanceIsDark(): Boolean =
    0.2126f * red + 0.7152f * green + 0.0722f * blue < 0.5f

/** 只要点击不要涟漪：照片/标题这种大块区域，涟漪会破坏"图片"的实体感 */
private fun Modifier.clickableNoIndication(onClick: () -> Unit): Modifier =
    this.then(
        Modifier.pointerInput(onClick) {
            detectTapGestures(onTap = { onClick() })
        }
    )