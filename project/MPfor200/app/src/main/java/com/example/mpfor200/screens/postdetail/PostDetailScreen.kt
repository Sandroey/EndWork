package com.example.mpfor200.screens.postdetail

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.zIndex
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mpfor200.ui.effects.MosaicImage
import coil.compose.AsyncImage
import com.example.mpfor200.screens.FeedPhotoViewerActivity
import com.example.mpfor200.server.ApiClient
import com.example.mpfor200.server.CommentItem
import com.example.mpfor200.server.PostItem
import com.example.mpfor200.tools.PhotoProvenance
import com.example.mpfor200.tools.UserManager
import com.example.mpfor200.ui.glass.AmbientStyle
import com.example.mpfor200.ui.glass.DynamicAmbientBackground
import com.example.mpfor200.ui.glass.LiquidButtonVariant
import com.example.mpfor200.ui.glass.LiquidGlassButton
import com.example.mpfor200.ui.glass.LiquidGlassMenuPopup
import com.example.mpfor200.ui.glass.LiquidMenuAction
import com.example.mpfor200.ui.glass.LiquidRollingNumber
import com.example.mpfor200.ui.glass.ProgressiveTopGlass
import com.example.mpfor200.ui.glass.formatCount
import com.example.mpfor200.ui.haptics.AppHaptics
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.Ease
import com.example.mpfor200.ui.theme.PostTone
import com.example.mpfor200.ui.theme.Radius
import com.example.mpfor200.ui.theme.Space
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.launch
import java.util.Locale

private data class ReplyTarget(
    val username: String,
    val preview: String,
    val isComment: Boolean
)

/**
 * 帖子详情页（极简串文风格）。
 *
 * 布局结构：
 *  - 顶部极简导航栏：返回 / 居中「帖子 + 浏览数」/ 收藏 + 圆圈更多菜单；
 *  - 正文区：作者头像与关注 / 正文文案 / 横向并排圆角露边图片流（多图同屏露出下一张，点击全屏看图、双击点赞）/ 单色四项操作栏；
 *  - 回复区控制条：左侧「最近 ∨ / 最早 ∨」排序切换，右侧「查看动态 >」展开拍摄参数与位置面板；
 *  - 回复列表：细分隔线、真实头像、用户名+简洁相对时间、回复正文、单色点赞/回复/分享图标；
 *  - 底部固定回复栏：默认浅灰胶囊（含当前用户头像 + 「添加回复...」），聚焦或点回复评论时平滑展开「正在回复 xxx + 原文摘录」上下文条。
 */
@OptIn(ExperimentalMaterial3Api::class)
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
    val canvasColor = AppColor.background
    val dividerColor = AppColor.divider
    val pillColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val subtleSurface = MaterialTheme.colorScheme.surfaceContainerLow

    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val toast: (String) -> Unit = { message ->
        scope.launch { snackbar.showSnackbar(message) }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(canvasColor)
    ) {
        when {
            state.phase == DetailPhase.ERROR -> DetailError(
                message = state.error ?: "帖子加载失败",
                onRetry = actions.onRetry,
                onBack = actions.onBack,
                modifier = Modifier.fillMaxSize()
            )

            post == null -> DetailSkeleton(
                canvasColor = canvasColor,
                pillColor = pillColor,
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
            )

            else -> {
                val pages = remember(post.id, post.images, post.image_url, post.processed_url, post.thumbnail_url) {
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
                    context.startActivity(Intent.createChooser(intent, "分享帖子"))
                }
                val onShareComment: (CommentItem) -> Unit = { comment ->
                    val shareBody = buildString {
                        append(comment.username.ifBlank { "用户" })
                        append(" 在「")
                        append(titleOf(post))
                        append("」下评论：\n")
                        append(comment.content)
                        append("\n来自「留白」")
                    }
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, "分享评论")
                        putExtra(Intent.EXTRA_TEXT, shareBody)
                    }
                    context.startActivity(Intent.createChooser(intent, "分享评论"))
                }
                val onCopyCaption: () -> Unit = {
                    clipboard.setText(AnnotatedString(titleOf(post)))
                    toast("文案已复制")
                }
                val onCopyText: (String, String) -> Unit = { text, hint ->
                    clipboard.setText(AnnotatedString(text))
                    toast(hint)
                }
                val onOpenMap: () -> Unit = {
                    val uri = geoUriOf(post)
                    if (uri == null) {
                        toast("这篇帖子没有留下定位")
                    } else {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)))
                        }.onFailure { toast("没有可打开地图的应用") }
                    }
                }
                val onOpenPhoto: (Int) -> Unit = { pageIndex ->
                    val urls = pages.map { ApiClient.viewerImageUrl(it.url) }
                    val originals = pages.map { ApiClient.resolveImageUrl(it.url) }
                    context.startActivity(
                        FeedPhotoViewerActivity.intent(
                            context = context,
                            urls = urls,
                            index = pageIndex,
                            originalUrls = originals,
                            provenance = PhotoProvenance.fromPost(post, pageIndex).toJson(),
                            post = post
                        )
                    )
                }

                ThreadPostDetailBody(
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
                    canvasColor = canvasColor,
                    dividerColor = dividerColor,
                    pillColor = pillColor,
                    subtleSurface = subtleSurface,
                    onShare = onShare,
                    onShareComment = onShareComment,
                    onCopyCaption = onCopyCaption,
                    onCopyText = onCopyText,
                    onNotify = toast,
                    onOpenMap = onOpenMap,
                    onOpenPhoto = onOpenPhoto
                )
            }
        }

        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 84.dp, start = Space.l, end = Space.l)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ThreadPostDetailBody(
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
    canvasColor: Color,
    dividerColor: Color,
    pillColor: Color,
    subtleSurface: Color,
    onShare: () -> Unit,
    onShareComment: (CommentItem) -> Unit,
    onCopyCaption: () -> Unit,
    onCopyText: (String, String) -> Unit,
    onNotify: (String) -> Unit,
    onOpenMap: () -> Unit,
    onOpenPhoto: (Int) -> Unit
) {
    val listState = rememberLazyListState()
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val haptic = LocalHapticFeedback.current
    val configuration = LocalConfiguration.current
    val screenWidthDp = configuration.screenWidthDp.dp

    var showMoreMenu by remember { mutableStateOf(false) }
    var showActivitySheet by remember { mutableStateOf(false) }
    var inputFocused by remember { mutableStateOf(false) }
    var specificReplyTarget by remember(post.id) { mutableStateOf<ReplyTarget?>(null) }
    var menuComment by remember(post.id) { mutableStateOf<CommentItem?>(null) }
    var reportingComment by remember(post.id) { mutableStateOf<CommentItem?>(null) }
    val reportedCommentIds = remember(post.id) { mutableStateMapOf<Long, Boolean>() }
    // 评论点赞（本页轻量反馈，点一下变红心 +1）
    val likedCommentIds = remember(post.id) { mutableStateMapOf<Long, Boolean>() }

    val postPreviewText = remember(post.description, post.ai_caption, post.location_name) {
        post.description.ifBlank { post.ai_caption }.ifBlank { post.location_name }.ifBlank { "这条作品" }
    }
    val activeReplyTarget = specificReplyTarget ?: ReplyTarget(
        username = post.username.ifBlank { "作者" },
        preview = postPreviewText,
        isComment = false
    )

    fun startReplying(target: ReplyTarget? = null) {
        specificReplyTarget = target
        runCatching { focusRequester.requestFocus() }
        keyboardController?.show()
    }

    fun submitReply() {
        val raw = commentDraft.trim()
        if (raw.isEmpty() || state.sendingComment) return
        val target = specificReplyTarget
        val finalText = if (target != null && target.isComment && !raw.contains("@${target.username}")) {
            "回复 @${target.username}：$raw"
        } else {
            raw
        }
        actions.onSendComment(finalText)
        specificReplyTarget = null
        focusManager.clearFocus()
        keyboardController?.hide()
    }

    val isOwnPost = UserManager.isLoggedIn && UserManager.userId == post.user_id

    // ---------- 到底继续上滑返回 ----------
    // 列表滚到底后，手指继续上推的距离（已乘阻尼）。超过阈值时震动一次，松手即返回。
    // 只认手指拖动（UserInput），惯性滑到底不会误触发。
    val density = LocalDensity.current
    val view = LocalView.current
    val pullTriggerPx = with(density) { 84.dp.toPx() }
    val pullMaxPx = with(density) { 150.dp.toPx() }
    val pullStepPx = with(density) { 10.dp.toPx() }.coerceAtLeast(1f)
    var pullPx by remember(post.id) { mutableFloatStateOf(0f) }
    var pullArmed by remember(post.id) { mutableStateOf(false) }
    var pullExiting by remember(post.id) { mutableStateOf(false) }
    val latestOnBack by rememberUpdatedState(actions.onBack)
    val pullConnection = remember(post.id, pullTriggerPx, pullMaxPx, pullStepPx) {
        val resistance = 0.5f
        var lastPullStep = 0
        fun setPull(value: Float) {
            pullPx = value.coerceIn(0f, pullMaxPx)
            val nowArmed = pullPx >= pullTriggerPx
            val step = (pullPx / pullStepPx).toInt()
            if (nowArmed && !pullArmed) {
                lastPullStep = step
                AppHaptics.confirm(view)
            } else if (!nowArmed && step != lastPullStep && pullPx > 0f) {
                lastPullStep = step
                val ratio = (pullPx / pullTriggerPx).coerceIn(0f, 1f)
                AppHaptics.microTick(
                    view = view,
                    intensity = 0.18f + ratio * 0.36f,
                    minIntervalMs = 22L
                )
            } else if (pullPx <= 0f) {
                lastPullStep = 0
            }
            pullArmed = nowArmed
        }
        object : NestedScrollConnection {
            // 已经拉出箭头时往回拖：先收回箭头，再交给列表滚动
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (pullPx <= 0f || available.y <= 0f || source != NestedScrollSource.UserInput) {
                    return Offset.Zero
                }
                val before = pullPx
                setPull(before - available.y * resistance)
                return Offset(0f, (before - pullPx) / resistance)
            }

            // 列表已经到底、还剩向上的拖动量：记作上拉距离
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (pullExiting || available.y >= 0f || source != NestedScrollSource.UserInput) {
                    return Offset.Zero
                }
                setPull(pullPx - available.y * resistance)
                return Offset(0f, available.y)
            }

            // 松手：过阈值就返回，否则弹回
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (pullPx <= 0f) return Velocity.Zero
                if (pullArmed && !pullExiting) {
                    pullExiting = true
                    latestOnBack()
                    return available
                }
                animate(
                    initialValue = pullPx,
                    targetValue = 0f,
                    animationSpec = spring(dampingRatio = 0.8f, stiffness = 500f)
                ) { value, _ -> pullPx = value }
                pullArmed = false
                return available
            }
        }
    }

    // 兜底：若手势被系统打断或回弹动画中途取消导致 pullPx 未归零，列表静止后自动平滑归位
    LaunchedEffect(listState.isScrollInProgress, pullExiting) {
        if (!listState.isScrollInProgress && !pullExiting && pullPx > 0f) {
            animate(
                initialValue = pullPx,
                targetValue = 0f,
                animationSpec = spring(dampingRatio = 0.8f, stiffness = 500f)
            ) { value, _ -> pullPx = value }
            pullArmed = false
        }
    }

    val detailBackdrop = rememberLayerBackdrop()
    val refreshState = rememberPullToRefreshState()
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val topBarRowHeight = 54.dp
    val topBarHeight = statusBarTop + topBarRowHeight
    val topGlassHeight = topBarHeight + 36.dp
    var contentRootCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var moreTriggerBounds by remember { mutableStateOf<Rect?>(null) }
    var moreMorphActive by remember { mutableStateOf(false) }

    val moreMenuItems = remember(isOwnPost, post.id, post.location_name, post.latitude, post.longitude) {
        buildList {
            if (isOwnPost) {
                add(LiquidMenuAction("编辑作品", Icons.Rounded.Edit) {
                    showMoreMenu = false
                    actions.onEdit()
                })
            }
            add(LiquidMenuAction("查看动态与拍摄参数", Icons.Rounded.Tune) {
                showMoreMenu = false
                showActivitySheet = true
            })
            add(LiquidMenuAction("复制文案", Icons.Rounded.ContentCopy) {
                showMoreMenu = false
                onCopyCaption()
            })
            if (hasLocation(post)) {
                add(LiquidMenuAction("查看拍摄地点", Icons.Rounded.Place) {
                    showMoreMenu = false
                    onOpenMap()
                })
            }
            add(LiquidMenuAction("分享帖子", Icons.Rounded.Share) {
                showMoreMenu = false
                onShare()
            })
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val imeExtra = rememberImeExtraPadding(constraints.maxHeight)

        Column(
            Modifier
                .fillMaxSize()
                .background(canvasColor)
        ) {
            // ---------- 主内容区 + 悬浮渐进式柔光玻璃顶栏 ----------
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .zIndex(0f)
                    .clipToBounds()
                    .onGloballyPositioned { contentRootCoords = it }
            ) {
                PullToRefreshBox(
                    isRefreshing = state.refreshing,
                    onRefresh = actions.onRefresh,
                    state = refreshState,
                    indicator = {
                        PullToRefreshDefaults.Indicator(
                            state = refreshState,
                            isRefreshing = state.refreshing,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = topBarHeight)
                        )
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .layerBackdrop(detailBackdrop)
                ) {
                    DynamicAmbientBackground(
                        style = AmbientStyle.Page,
                        baseColor = canvasColor,
                        modifier = Modifier.fillMaxSize()
                    )
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .nestedScroll(pullConnection)
                            // 跟手把内容往上带，下方露出返回箭头，上方滑入柔光玻璃顶栏下
                            .graphicsLayer { translationY = -pullPx },
                        contentPadding = PaddingValues(top = topBarHeight + 8.dp, bottom = 24.dp)
                    ) {
                    // 审核状态横幅（仅作者看自己未过审/审核中帖子）
                    item(key = "review") {
                        ReviewBanner(post)
                    }

                    // 作者行
                    item(key = "author") {
                        ThreadAuthorRow(
                            post = post,
                            isOwnPost = isOwnPost,
                            onOpenAuthor = actions.onOpenAuthor,
                            onFollow = actions.onFollow,
                            onEdit = actions.onEdit,
                            onOpenMap = onOpenMap
                        )
                    }

                    // 正文 + 风格标签 + AI 文案（按需展示）
                    val mainText = post.description.ifBlank { post.ai_caption }.trim()
                    if (mainText.isNotBlank() || styleTags.isNotEmpty() || aiCaption != null) {
                        item(key = "caption") {
                            ThreadCaptionBlock(
                                text = mainText,
                                styleTags = styleTags,
                                aiCaption = aiCaption,
                                subtleSurface = subtleSurface,
                                onCopyCaption = onCopyCaption,
                                onCopyAi = { aiCaption?.let { onCopyText(it, "AI 文案已复制") } }
                            )
                        }
                    }

                    // 照片区：多图横向并排露边展示，单图圆角卡片；点图全屏看图、双击点赞
                    if (pages.isNotEmpty()) {
                        item(key = "media") {
                            ThreadMediaStrip(
                                post = post,
                                pages = pages,
                                screenWidth = screenWidthDp,
                                dividerColor = dividerColor,
                                liked = post.liked,
                                onOpenPhoto = onOpenPhoto,
                                onDoubleTapLike = actions.onLike
                            )
                        }
                    }

                    // 四项单色交互栏：点赞 / 评论 / 收藏 / 分享
                    item(key = "actions") {
                        ThreadActionBar(
                            liked = post.liked,
                            likeCount = post.like_count,
                            commentCount = comments.size,
                            bookmarked = post.favorited,
                            favoriteCount = post.favorite_count,
                            onLike = actions.onLike,
                            onComment = { startReplying(null) },
                            onBookmark = actions.onBookmark,
                            onShare = onShare
                        )
                    }

                    item(key = "divider_after_post") {
                        HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                    }

                    // 评论排序栏：最近 ∨  |  查看动态 >
                    item(key = "comments_bar") {
                        ThreadCommentsBar(
                            ascending = state.commentsAscending,
                            onToggleOrder = actions.onToggleCommentOrder,
                            onOpenActivity = { showActivitySheet = true }
                        )
                        HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                    }

                    // 评论列表
                    if (comments.isEmpty()) {
                        item(key = "comments_empty") {
                            ThreadEmptyComments(loading = state.loadingComments)
                        }
                    } else {
                        itemsIndexed(comments, key = { _, c -> c.id }) { index, comment ->
                            val isLiked = likedCommentIds[comment.id] == true
                            ThreadCommentItem(
                                comment = comment,
                                isAuthor = comment.user_id == post.user_id,
                                liked = isLiked,
                                onToggleLike = { likedCommentIds[comment.id] = !isLiked },
                                onReply = {
                                    startReplying(
                                        ReplyTarget(
                                            username = comment.username.ifBlank { "用户" },
                                            preview = comment.content,
                                            isComment = true
                                        )
                                    )
                                },
                                onShare = { onShareComment(comment) },
                                onLongPress = {
                                    AppHaptics.longPress(view)
                                    menuComment = comment
                                }
                            )
                            if (index != comments.lastIndex) {
                                HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
                            }
                        }
                    }
                }

                    PullBackIndicator(
                        pullPx = pullPx,
                        triggerPx = pullTriggerPx,
                        armed = pullArmed,
                        canvasColor = canvasColor,
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                }

                // ---------- 顶部悬浮栏：与首页一致的渐进式柔光玻璃 ----------
                ThreadTopBar(
                    backdrop = detailBackdrop,
                    topBarHeight = topBarHeight,
                    glassHeight = topGlassHeight,
                    viewCount = post.view_count,
                    bookmarked = post.favorited,
                    moreMorphActive = moreMorphActive,
                    canvasColor = canvasColor,
                    onBack = {
                        AppHaptics.lightTap(view)
                        actions.onBack()
                    },
                    onBookmark = {
                        AppHaptics.tap(view)
                        actions.onBookmark()
                    },
                    onToggleMore = {
                        AppHaptics.lightTap(view)
                        showMoreMenu = !showMoreMenu
                    },
                    onMorePositioned = { coords ->
                        val root = contentRootCoords
                        if (root != null && root.isAttached && coords.isAttached) {
                            moreTriggerBounds = root.localBoundingBoxOf(coords, clipBounds = false)
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .zIndex(2f)
                )

                // ---------- 右上角「更多」液态玻璃水滴分离下拉菜单 ----------
                LiquidGlassMenuPopup(
                    expanded = showMoreMenu,
                    anchorBounds = moreTriggerBounds,
                    backdrop = detailBackdrop,
                    items = moreMenuItems,
                    triggerIcon = Icons.Rounded.MoreHoriz,
                    triggerIconSize = 18.dp,
                    triggerIconTint = AppColor.textPrimary,
                    onToggleTrigger = {
                        AppHaptics.lightTap(view)
                        showMoreMenu = !showMoreMenu
                    },
                    onDismiss = { showMoreMenu = false },
                    onMorphActiveChange = { moreMorphActive = it },
                    pageBg = canvasColor,
                    menuWidth = 212.dp,
                    modifier = Modifier.zIndex(4f)
                )
            }

            // ---------- 底部固定回复栏（空闲态如参考图1，聚焦/回复态如参考图2） ----------
            ThreadReplyBar(
                draft = commentDraft,
                onDraftChange = onCommentDraftChange,
                sending = state.sendingComment,
                focused = inputFocused,
                replyTarget = activeReplyTarget,
                showReplyContext = inputFocused || specificReplyTarget != null,
                canClearTarget = specificReplyTarget != null,
                canvasColor = canvasColor,
                dividerColor = dividerColor,
                pillColor = pillColor,
                imeExtra = imeExtra,
                focusRequester = focusRequester,
                onFocusChanged = { inputFocused = it },
                onClearTarget = { specificReplyTarget = null },
                onQuickMention = {
                    val mention = "@${activeReplyTarget.username} "
                    if (!commentDraft.contains(mention)) {
                        onCommentDraftChange(commentDraft + mention)
                    }
                    runCatching { focusRequester.requestFocus() }
                    keyboardController?.show()
                },
                onSend = { submitReply() }
            )
        }
    }

    // 「查看动态 >」弹窗：展示浏览/点赞/收藏/回复汇总 + EXIF 拍摄参数 + 拍摄地点 + AI 文案
    if (showActivitySheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showActivitySheet = false },
            sheetState = sheetState,
            containerColor = canvasColor,
            contentColor = AppColor.textPrimary
        ) {
            PostActivitySheetContent(
                post = post,
                commentCount = comments.size,
                stats = stats,
                aiCaption = aiCaption,
                subtleSurface = subtleSurface,
                dividerColor = dividerColor,
                onOpenMap = {
                    showActivitySheet = false
                    onOpenMap()
                },
                onCopyAi = {
                    aiCaption?.let { onCopyText(it, "AI 文案已复制") }
                }
            )
        }
    }

    // 长按评论弹出的操作菜单：复制 / 回复 / 举报
    val activeMenuComment = menuComment
    if (activeMenuComment != null) {
        val commentSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val alreadyReported = reportedCommentIds[activeMenuComment.id] == true
        ModalBottomSheet(
            onDismissRequest = { menuComment = null },
            sheetState = commentSheetState,
            containerColor = canvasColor,
            contentColor = AppColor.textPrimary
        ) {
            CommentActionSheetContent(
                comment = activeMenuComment,
                alreadyReported = alreadyReported,
                dividerColor = dividerColor,
                onCopy = {
                    menuComment = null
                    onCopyText(activeMenuComment.content, "评论已复制")
                },
                onReply = {
                    menuComment = null
                    startReplying(
                        ReplyTarget(
                            username = activeMenuComment.username.ifBlank { "用户" },
                            preview = activeMenuComment.content,
                            isComment = true
                        )
                    )
                },
                onReport = {
                    menuComment = null
                    if (alreadyReported) {
                        onNotify("你已举报过这条评论")
                    } else {
                        reportingComment = activeMenuComment
                    }
                }
            )
        }
    }

    // 举报原因选择面板
    val activeReportComment = reportingComment
    if (activeReportComment != null) {
        val reportSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { reportingComment = null },
            sheetState = reportSheetState,
            containerColor = canvasColor,
            contentColor = AppColor.textPrimary
        ) {
            CommentReportSheetContent(
                dividerColor = dividerColor,
                onPickReason = { reason ->
                    reportedCommentIds[activeReportComment.id] = true
                    reportingComment = null
                    onNotify("已举报（$reason），感谢反馈")
                }
            )
        }
    }
}

// ============================================================
// 顶栏（参考图1/2/3：左返回 / 中「帖子 + 浏览数」/ 右收藏 + 圆圈更多）
// ============================================================

@Composable
private fun ThreadTopBar(
    backdrop: LayerBackdrop,
    topBarHeight: Dp,
    glassHeight: Dp,
    viewCount: Int,
    bookmarked: Boolean,
    moreMorphActive: Boolean,
    canvasColor: Color,
    onBack: () -> Unit,
    onBookmark: () -> Unit,
    onToggleMore: () -> Unit,
    onMorePositioned: (LayoutCoordinates) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(glassHeight)
    ) {
        ProgressiveTopGlass(
            backdrop = backdrop,
            glassHeight = glassHeight,
            baseColor = canvasColor,
            modifier = Modifier.matchParentSize()
        )

        Column(
            Modifier
                .fillMaxWidth()
                .height(topBarHeight)
                .statusBarsPadding()
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .padding(horizontal = 6.dp)
            ) {
            // 左：返回箭头
            IconButton(
                onClick = onBack,
                modifier = Modifier.align(Alignment.CenterStart)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                    contentDescription = "返回",
                    tint = AppColor.textPrimary,
                    modifier = Modifier.size(30.dp)
                )
            }

            // 中：标题 + 浏览量
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "帖子",
                    color = AppColor.textPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
                LiquidRollingNumber(
                    count = viewCount,
                    formatter = { formatExactCount(it) },
                    suffix = "次浏览",
                    color = AppColor.textMuted,
                    fontSize = 11.5.sp
                )
            }

            // 右：收藏 + 圆圈更多菜单
            Row(
                modifier = Modifier.align(Alignment.CenterEnd),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBookmark) {
                    Icon(
                        imageVector = if (bookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                        contentDescription = if (bookmarked) "取消收藏" else "收藏",
                        tint = if (bookmarked) AppColor.accent else AppColor.textPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                }

                IconButton(onClick = onToggleMore) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .onGloballyPositioned(onMorePositioned)
                            .graphicsLayer { alpha = if (moreMorphActive) 0f else 1f },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(23.dp)
                                .border(1.5.dp, AppColor.textPrimary, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreHoriz,
                                contentDescription = "更多",
                                tint = AppColor.textPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
}

// ============================================================
// 作者行 + 正文 + 横向并排图片流 + 四项单色操作栏
// ============================================================

@Composable
private fun ThreadAuthorRow(
    post: PostItem,
    isOwnPost: Boolean,
    onOpenAuthor: () -> Unit,
    onFollow: () -> Unit,
    onEdit: () -> Unit,
    onOpenMap: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        UserAvatar(
            name = post.username,
            avatarUrl = post.avatar_url,
            size = 38.dp,
            onClick = onOpenAuthor
        )
        Spacer(Modifier.width(10.dp))
        Column(
            modifier = Modifier
                .weight(1f)
                .clickableNoIndication(onOpenAuthor)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = post.username.ifBlank { "匿名用户" },
                    color = AppColor.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                val timeText = compactRelativeTime(post.created_at)
                if (timeText.isNotBlank()) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = timeText,
                        color = AppColor.textMuted,
                        fontSize = 13.sp,
                        maxLines = 1
                    )
                }
            }
            if (post.location_name.isNotBlank()) {
                Spacer(Modifier.height(1.dp))
                Row(
                    modifier = Modifier.clickableNoIndication(onOpenMap),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Place,
                        contentDescription = null,
                        tint = AppColor.textMuted,
                        modifier = Modifier.size(12.dp)
                    )
                    Spacer(Modifier.width(2.dp))
                    Text(
                        text = post.location_name,
                        color = AppColor.textMuted,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        if (isOwnPost) {
            LiquidGlassButton(
                text = "编辑",
                variant = LiquidButtonVariant.Clear,
                onClick = onEdit,
                height = 32.dp,
                fontSize = 12.5.sp,
                cornerRadius = 12.dp,
                contentPadding = PaddingValues(horizontal = 14.dp),
                modifier = Modifier.widthIn(min = 66.dp)
            )
        } else {
            val followed = post.followed
            LiquidGlassButton(
                text = if (followed) "已关注" else "关注",
                variant = if (followed) LiquidButtonVariant.Clear else LiquidButtonVariant.Accent,
                onClick = onFollow,
                height = 32.dp,
                fontSize = 12.5.sp,
                cornerRadius = 12.dp,
                contentPadding = PaddingValues(horizontal = 14.dp),
                modifier = Modifier.widthIn(min = 66.dp)
            )
        }
    }
}

@Composable
private fun ThreadCaptionBlock(
    text: String,
    styleTags: List<String>,
    aiCaption: String?,
    subtleSurface: Color,
    onCopyCaption: () -> Unit,
    onCopyAi: () -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 10.dp)
    ) {
        if (text.isNotBlank()) {
            Text(
                text = text,
                color = AppColor.textPrimary,
                fontSize = 15.5.sp,
                lineHeight = 22.sp,
                modifier = Modifier.clickableNoIndication(onCopyCaption)
            )
        }
        if (styleTags.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                styleTags.forEach { tag ->
                    Text(
                        text = "#$tag",
                        color = AppColor.textMuted,
                        fontSize = 13.sp
                    )
                }
            }
        }
        if (aiCaption != null) {
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(subtleSurface)
                    .clickable(onClick = onCopyAi)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.Top
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = AppColor.textSecondary,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(14.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = aiCaption,
                    color = AppColor.textSecondary,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun ThreadMediaStrip(
    post: PostItem,
    pages: List<PhotoPage>,
    screenWidth: Dp,
    dividerColor: Color,
    liked: Boolean,
    onOpenPhoto: (Int) -> Unit,
    onDoubleTapLike: () -> Unit
) {
    val burst = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()

    fun triggerLikeBurst() {
        if (!liked) onDoubleTapLike()
        scope.launch {
            burst.snapTo(0.6f)
            burst.animateTo(1.05f, spring(dampingRatio = 0.45f, stiffness = 500f))
            burst.animateTo(0f, tween(220))
        }
    }

    Box(Modifier.fillMaxWidth()) {
        if (pages.size > 1) {
            // 多图横向并排露边展示（参考图1/2/3：首图占 ~58% 宽，第二张直接并排露出）
            val itemWidth = ((screenWidth - 32.dp) * 0.60f).coerceIn(195.dp, 260.dp)
            val itemHeight = (itemWidth * 1.28f).coerceIn(250.dp, 320.dp)
            LazyRow(
                contentPadding = PaddingValues(horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                itemsIndexed(pages, key = { idx, p -> "${p.url}_$idx" }) { index, page ->
                    Box(
                        modifier = Modifier
                            .width(itemWidth)
                            .height(itemHeight)
                            .clip(RoundedCornerShape(12.dp))
                            .border(0.6.dp, dividerColor, RoundedCornerShape(12.dp))
                            .background(AppColor.surface)
                            .pointerInput(page.url, liked) {
                                detectTapGestures(
                                    onTap = { onOpenPhoto(index) },
                                    onDoubleTap = { triggerLikeBurst() }
                                )
                            }
                    ) {
                        MosaicImage(
                            model = ApiClient.resolveImageUrl(page.url),
                            contentDescription = "作品照片 ${index + 1}",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        if (page.isProcessed) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(8.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color.Black.copy(alpha = 0.56f))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text("成片", color = Color.White, fontSize = 10.sp)
                            }
                        }
                    }
                }
            }
        } else {
            // 单图：干净圆角卡片，按比例自适应高度，保证第一屏就能看到操作栏与首条评论
            val page = pages.first()
            val cardWidth = (screenWidth - 28.dp).coerceAtLeast(240.dp)
            val aspect = heroAspectRatio(post)
            val cardHeight = (cardWidth / aspect).coerceIn(220.dp, 370.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp)
                    .height(cardHeight)
                    .clip(RoundedCornerShape(12.dp))
                    .border(0.6.dp, dividerColor, RoundedCornerShape(12.dp))
                    .background(AppColor.surface)
                    .pointerInput(page.url, liked) {
                        detectTapGestures(
                            onTap = { onOpenPhoto(0) },
                            onDoubleTap = { triggerLikeBurst() }
                        )
                    }
            ) {
                MosaicImage(
                    model = ApiClient.resolveImageUrl(page.url),
                    contentDescription = "作品照片",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        if (burst.value > 0.01f) {
            Box(
                modifier = Modifier
                    .matchParentSize()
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
                    tint = Color.White.copy(alpha = 0.94f),
                    modifier = Modifier.size(84.dp)
                )
            }
        }
    }
}

@Composable
private fun ThreadActionBar(
    liked: Boolean,
    likeCount: Int,
    commentCount: Int,
    bookmarked: Boolean,
    favoriteCount: Int,
    onLike: () -> Unit,
    onComment: () -> Unit,
    onBookmark: () -> Unit,
    onShare: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        ThreadActionItem(
            icon = if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            tint = if (liked) AppColor.danger else AppColor.textPrimary,
            textColor = if (liked) AppColor.danger else AppColor.textPrimary,
            count = likeCount,
            contentDescription = if (liked) "取消点赞" else "点赞",
            slotMinWidth = 56.dp,
            slotHeight = 28.dp,
            onClick = onLike
        )
        ThreadActionItem(
            icon = Icons.Outlined.ChatBubbleOutline,
            tint = AppColor.textPrimary,
            textColor = AppColor.textPrimary,
            count = commentCount,
            contentDescription = "回复",
            slotMinWidth = 56.dp,
            slotHeight = 28.dp,
            onClick = onComment
        )
        ThreadActionItem(
            icon = if (bookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
            tint = if (bookmarked) AppColor.accent else AppColor.textPrimary,
            textColor = if (bookmarked) AppColor.accent else AppColor.textPrimary,
            count = favoriteCount,
            contentDescription = if (bookmarked) "取消收藏" else "收藏",
            slotMinWidth = 56.dp,
            slotHeight = 28.dp,
            onClick = onBookmark
        )
        ThreadActionItem(
            icon = Icons.AutoMirrored.Outlined.Send,
            tint = AppColor.textPrimary,
            textColor = AppColor.textPrimary,
            count = null,
            contentDescription = "分享",
            slotMinWidth = 44.dp,
            slotHeight = 28.dp,
            onClick = onShare
        )
    }
}

/**
 * 固定槽宽 + 固定高度 + 等宽数字（tnum）：
 * 无论计数在 0 / 1 / 10 / 99 之间切换，或图标在空心/实心间切换，
 * 本项宽高与右侧所有兄弟图标位置都保持绝对静止，不产生任何横纵向抖动。
 */
@Composable
private fun ThreadActionItem(
    icon: ImageVector,
    tint: Color,
    textColor: Color,
    count: Int?,
    contentDescription: String,
    iconSize: Dp = 21.dp,
    slotMinWidth: Dp = 48.dp,
    slotHeight: Dp = 24.dp,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .widthIn(min = slotMinWidth)
            .height(slotHeight)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.size(iconSize),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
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
                    color = textColor,
                    fontSize = 13.5.sp
                )
            }
        }
    }
}

// ============================================================
// 评论控制条（「最近 ∨」 / 「查看动态 >」）与评论列表
// ============================================================

@Composable
private fun ThreadCommentsBar(
    ascending: Boolean,
    onToggleOrder: () -> Unit,
    onOpenActivity: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onToggleOrder)
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (ascending) "最早" else "最近",
                color = AppColor.textPrimary,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.width(2.dp))
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = "切换排序",
                tint = AppColor.textSecondary,
                modifier = Modifier.size(18.dp)
            )
        }

        Spacer(Modifier.weight(1f))

        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onOpenActivity)
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "查看动态",
                color = AppColor.textMuted,
                fontSize = 13.5.sp
            )
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = AppColor.textMuted,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun ThreadEmptyComments(loading: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 22.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 1.6.dp,
                color = AppColor.textMuted
            )
            Spacer(Modifier.width(10.dp))
            Text("正在加载回复…", color = AppColor.textMuted, fontSize = 13.5.sp)
        } else {
            Text(
                text = "还没有回复，点击下方添加第一条回复",
                color = AppColor.textMuted,
                fontSize = 13.5.sp
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ThreadCommentItem(
    comment: CommentItem,
    isAuthor: Boolean,
    liked: Boolean,
    onToggleLike: () -> Unit,
    onReply: () -> Unit,
    onShare: () -> Unit,
    onLongPress: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = {},
                onLongClick = onLongPress
            )
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.Top
    ) {
        UserAvatar(
            name = comment.username,
            avatarUrl = comment.avatar_url,
            size = 36.dp
        )
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = comment.username.ifBlank { "匿名" },
                    color = AppColor.textPrimary,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (isAuthor) {
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = "作者",
                        color = AppColor.textSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(AppColor.surfaceRaised)
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
                val age = compactRelativeTime(comment.created_at)
                if (age.isNotBlank()) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = age,
                        color = AppColor.textMuted,
                        fontSize = 13.sp,
                        maxLines = 1
                    )
                }
            }
            Spacer(Modifier.height(3.dp))
            Text(
                text = comment.content,
                color = AppColor.textPrimary,
                fontSize = 15.sp,
                lineHeight = 21.sp
            )
            Spacer(Modifier.height(9.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                ThreadActionItem(
                    icon = if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    tint = if (liked) AppColor.danger else AppColor.textSecondary,
                    textColor = if (liked) AppColor.danger else AppColor.textSecondary,
                    count = if (liked) 1 else 0,
                    contentDescription = if (liked) "取消点赞" else "点赞回复",
                    iconSize = 17.5.dp,
                    slotMinWidth = 46.dp,
                    slotHeight = 24.dp,
                    onClick = onToggleLike
                )
                ThreadActionItem(
                    icon = Icons.Outlined.ChatBubbleOutline,
                    tint = AppColor.textSecondary,
                    textColor = AppColor.textSecondary,
                    count = null,
                    contentDescription = "回复此评论",
                    iconSize = 17.dp,
                    slotMinWidth = 42.dp,
                    slotHeight = 24.dp,
                    onClick = onReply
                )
                ThreadActionItem(
                    icon = Icons.AutoMirrored.Outlined.Send,
                    tint = AppColor.textSecondary,
                    textColor = AppColor.textSecondary,
                    count = null,
                    contentDescription = "分享评论",
                    iconSize = 16.5.dp,
                    slotMinWidth = 38.dp,
                    slotHeight = 24.dp,
                    onClick = onShare
                )
            }
        }
    }
}

// ============================================================
// 底部固定回复栏（空闲胶囊如参考图1，聚焦/回复上下文如参考图2）
// ============================================================

@Composable
private fun ThreadReplyBar(
    draft: String,
    onDraftChange: (String) -> Unit,
    sending: Boolean,
    focused: Boolean,
    replyTarget: ReplyTarget,
    showReplyContext: Boolean,
    canClearTarget: Boolean,
    canvasColor: Color,
    dividerColor: Color,
    pillColor: Color,
    imeExtra: Dp,
    focusRequester: FocusRequester,
    onFocusChanged: (Boolean) -> Unit,
    onClearTarget: () -> Unit,
    onQuickMention: () -> Unit,
    onSend: () -> Unit
) {
    val canSend = draft.trim().isNotEmpty() && !sending
    val navGap = navigationBarGap()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(2f)
            .background(canvasColor)
            .padding(bottom = imeExtra + navGap)
    ) {
        HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

        // 参考图2：聚焦或点回复时，在输入框上方展示「正在回复 xxx」与原文摘录
        AnimatedVisibility(
            visible = showReplyContext,
            enter = expandVertically(tween(180)) + fadeIn(tween(150)),
            exit = shrinkVertically(tween(150)) + fadeOut(tween(120))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "正在回复 ${replyTarget.username}",
                        color = AppColor.textMuted,
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (canClearTarget) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .clickable(onClick = onClearTarget),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "取消回复指定评论",
                                tint = AppColor.textMuted,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = replyTarget.preview,
                    color = AppColor.textPrimary,
                    fontSize = 13.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // 浅灰胶囊输入框（参考图1/2）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 9.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(pillColor)
                .padding(start = 10.dp, end = 10.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 空闲态显示当前用户小头像（参考图1）；聚焦输入时隐藏，光标贴左侧（参考图2）
            if (!focused) {
                UserAvatar(
                    name = UserManager.username.ifBlank { "我" },
                    avatarUrl = UserManager.avatarUrl,
                    size = 28.dp
                )
                Spacer(Modifier.width(10.dp))
            } else {
                Spacer(Modifier.width(6.dp))
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 28.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                if (draft.isEmpty()) {
                    Text(
                        text = "添加回复...",
                        color = AppColor.textMuted,
                        fontSize = 14.5.sp
                    )
                }
                BasicTextField(
                    value = draft,
                    onValueChange = onDraftChange,
                    enabled = !sending,
                    maxLines = 4,
                    textStyle = TextStyle(
                        color = AppColor.textPrimary,
                        fontSize = 14.5.sp,
                        lineHeight = 20.sp
                    ),
                    cursorBrush = SolidColor(AppColor.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { if (canSend) onSend() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .onFocusChanged { onFocusChanged(it.isFocused) }
                )
            }

            Spacer(Modifier.width(8.dp))

            Box(
                modifier = Modifier
                    .width(56.dp)
                    .height(28.dp),
                contentAlignment = Alignment.CenterEnd
            ) {
                when {
                    sending -> {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = AppColor.textPrimary
                        )
                    }

                    canSend -> {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(AppColor.accent)
                                .clickable(onClick = onSend)
                                .padding(horizontal = 12.dp, vertical = 5.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "发布",
                                color = AppColor.accentOn,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }

                    else -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AlternateEmail,
                                contentDescription = "提及作者",
                                tint = AppColor.textSecondary,
                                modifier = Modifier
                                    .size(20.dp)
                                    .clickableNoIndication(onQuickMention)
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Send,
                                contentDescription = "发送",
                                tint = AppColor.textDisabled,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

// ============================================================
// 「查看动态 >」底部面板（浏览/点赞/回复 + 拍摄参数 + 定位 + AI文案）
// ============================================================

@Composable
private fun PostActivitySheetContent(
    post: PostItem,
    commentCount: Int,
    stats: List<ExifStat>,
    aiCaption: String?,
    subtleSurface: Color,
    dividerColor: Color,
    onOpenMap: () -> Unit,
    onCopyAi: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 20.dp, end = 20.dp, bottom = 24.dp)
    ) {
        Text(
            text = "作品动态与拍摄信息",
            color = AppColor.textPrimary,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(14.dp))

        // 互动四项统计
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(subtleSurface)
                .padding(vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            ActivityMetric("浏览", formatExactCount(post.view_count))
            ActivityMetric("点赞", formatExactCount(post.like_count))
            ActivityMetric("收藏", formatExactCount(post.favorite_count))
            ActivityMetric("回复", formatExactCount(commentCount))
        }

        if (stats.isNotEmpty()) {
            Spacer(Modifier.height(18.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Tune, null, tint = AppColor.textSecondary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("拍摄参数", color = AppColor.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(10.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(subtleSurface)
                    .padding(14.dp)
            ) {
                stats.chunked(3).forEachIndexed { rowIdx, row ->
                    if (rowIdx > 0) Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth()) {
                        row.forEach { stat ->
                            Column(Modifier.weight(1f)) {
                                Text(stat.value, color = AppColor.textPrimary, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                                Text(stat.label, color = AppColor.textMuted, fontSize = 11.5.sp)
                            }
                        }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }

        if (hasLocation(post)) {
            Spacer(Modifier.height(16.dp))
            val coords = if (post.latitude != 0.0 || post.longitude != 0.0) {
                String.format(Locale.CHINA, "%.4f, %.4f", post.latitude, post.longitude)
            } else ""
            val altitude = if (post.gps_altitude > 0.0) {
                String.format(Locale.CHINA, " · 海拔 %.0fm", post.gps_altitude)
            } else ""
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(subtleSurface)
                    .clickable(onClick = onOpenMap)
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Place, null, tint = AppColor.textPrimary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = post.location_name.ifBlank { "未知地点" },
                        color = AppColor.textPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (coords.isNotBlank() || altitude.isNotBlank()) {
                        Text(coords + altitude, color = AppColor.textMuted, fontSize = 11.5.sp)
                    }
                }
                Icon(Icons.Rounded.ChevronRight, null, tint = AppColor.textMuted, modifier = Modifier.size(18.dp))
            }
        }

        if (aiCaption != null) {
            Spacer(Modifier.height(16.dp))
            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.AutoAwesome, null, tint = AppColor.textSecondary, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(6.dp))
                Text("AI 文案", color = AppColor.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                Text(
                    text = "复制",
                    color = AppColor.accent,
                    fontSize = 12.5.sp,
                    modifier = Modifier.clickable(onClick = onCopyAi)
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(aiCaption, color = AppColor.textPrimary, fontSize = 13.5.sp, lineHeight = 20.sp)
        }
    }
}

/** 到底上拉时出现的黑色圆形返回箭头：随拉动距离淡入放大，过阈值后变实心并轻微弹一下 */
@Composable
private fun PullBackIndicator(
    pullPx: Float,
    triggerPx: Float,
    armed: Boolean,
    canvasColor: Color,
    modifier: Modifier = Modifier
) {
    if (pullPx <= 0.5f) return
    val progress = (pullPx / triggerPx).coerceIn(0f, 1f)
    val armedScale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (armed) 1.08f else 1f,
        animationSpec = spring(dampingRatio = 0.45f, stiffness = 600f),
        label = "pull_back_pop"
    )
    val density = LocalDensity.current
    // 圆心落在内容被带上去后露出的那段空白中间
    val lift = with(density) { (pullPx / 2f).toDp() } - 26.dp
    Box(
        modifier = modifier
            .padding(bottom = lift.coerceAtLeast(4.dp))
            .size(52.dp)
            .graphicsLayer {
                alpha = progress
                val s = (0.55f + 0.45f * progress) * armedScale
                scaleX = s
                scaleY = s
            }
            .clip(CircleShape)
            .background(if (armed) AppColor.textPrimary else AppColor.textPrimary.copy(alpha = 0.55f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
            contentDescription = "松手返回",
            tint = canvasColor,
            modifier = Modifier.size(32.dp)
        )
    }
}

@Composable
private fun ActivityMetric(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            color = AppColor.textPrimary,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            style = TextStyle(fontFeatureSettings = "tnum")
        )
        Spacer(Modifier.height(2.dp))
        Text(label, color = AppColor.textMuted, fontSize = 12.sp)
    }
}

@Composable
private fun CommentActionSheetContent(
    comment: CommentItem,
    alreadyReported: Boolean,
    dividerColor: Color,
    onCopy: () -> Unit,
    onReply: () -> Unit,
    onReport: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(bottom = 16.dp)
    ) {
        Text(
            text = "${comment.username.ifBlank { "用户" }}：${comment.content}",
            color = AppColor.textMuted,
            fontSize = 13.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
        )
        Spacer(Modifier.height(6.dp))
        HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
        CommentSheetOption(
            icon = Icons.Rounded.ContentCopy,
            label = "复制",
            tint = AppColor.textPrimary,
            onClick = onCopy
        )
        HorizontalDivider(thickness = 0.5.dp, color = dividerColor, modifier = Modifier.padding(horizontal = 20.dp))
        CommentSheetOption(
            icon = Icons.Outlined.ChatBubbleOutline,
            label = "回复",
            tint = AppColor.textPrimary,
            onClick = onReply
        )
        HorizontalDivider(thickness = 0.5.dp, color = dividerColor, modifier = Modifier.padding(horizontal = 20.dp))
        CommentSheetOption(
            icon = Icons.Rounded.Flag,
            label = if (alreadyReported) "已举报" else "举报",
            tint = if (alreadyReported) AppColor.textMuted else AppColor.danger,
            onClick = onReport
        )
    }
}

@Composable
private fun CommentSheetOption(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(14.dp))
        Text(text = label, color = tint, fontSize = 15.5.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun CommentReportSheetContent(
    dividerColor: Color,
    onPickReason: (String) -> Unit
) {
    val reasons = listOf(
        "垃圾广告或营销",
        "人身攻击或恶意引战",
        "色情低俗或违法违规",
        "虚假或不实信息",
        "其他不当内容"
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(bottom = 16.dp)
    ) {
        Text(
            text = "选择举报原因",
            color = AppColor.textPrimary,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
        )
        HorizontalDivider(thickness = 0.5.dp, color = dividerColor)
        reasons.forEachIndexed { idx, reason ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onPickReason(reason) }
                    .padding(horizontal = 20.dp, vertical = 15.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = reason, color = AppColor.textPrimary, fontSize = 15.sp, modifier = Modifier.weight(1f))
                Icon(Icons.Rounded.ChevronRight, null, tint = AppColor.textMuted, modifier = Modifier.size(18.dp))
            }
            if (idx != reasons.lastIndex) {
                HorizontalDivider(thickness = 0.5.dp, color = dividerColor, modifier = Modifier.padding(horizontal = 20.dp))
            }
        }
    }
}

// ============================================================
// 审核横幅 / 通用头像 / 骨架屏 / 错误态
// ============================================================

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
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(Radius.m))
            .background(container.copy(alpha = 0.55f))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(
            imageVector = if (rejected) Icons.Rounded.Info else Icons.Rounded.Schedule,
            contentDescription = null,
            tint = content,
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(8.dp))
        Column {
            Text(title, color = content, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(hint, color = content.copy(alpha = 0.85f), fontSize = 12.sp)
        }
    }
}

@Composable
private fun UserAvatar(
    name: String,
    avatarUrl: String,
    size: Dp,
    onClick: (() -> Unit)? = null
) {
    val scheme = MaterialTheme.colorScheme
    val fallbackBg = remember(name, scheme) { avatarColorOf(name, scheme) }
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(fallbackBg)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = avatarInitialOf(name),
            color = PostTone.readableOn(fallbackBg),
            fontWeight = FontWeight.SemiBold,
            fontSize = (size.value * 0.4f).sp
        )
        if (avatarUrl.isNotBlank()) {
            AsyncImage(
                model = ApiClient.resolveImageUrl(avatarUrl),
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
private fun DetailSkeleton(
    canvasColor: Color,
    pillColor: Color,
    modifier: Modifier = Modifier
) {
    val pulse = remember { Animatable(0.45f) }
    LaunchedEffect(Unit) {
        pulse.animateTo(0.85f, tween(700, easing = Ease.standard))
    }
    Column(modifier.background(canvasColor).padding(horizontal = 16.dp, vertical = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(38.dp).clip(CircleShape).background(pillColor.copy(alpha = pulse.value)))
            Spacer(Modifier.width(10.dp))
            Box(Modifier.width(110.dp).height(14.dp).clip(RoundedCornerShape(6.dp)).background(pillColor.copy(alpha = pulse.value)))
        }
        Spacer(Modifier.height(14.dp))
        Box(Modifier.fillMaxWidth(0.75f).height(16.dp).clip(RoundedCornerShape(6.dp)).background(pillColor.copy(alpha = pulse.value)))
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1.3f).height(260.dp).clip(RoundedCornerShape(12.dp)).background(pillColor.copy(alpha = pulse.value)))
            Box(Modifier.weight(0.7f).height(260.dp).clip(RoundedCornerShape(12.dp)).background(pillColor.copy(alpha = pulse.value)))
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
            text = "这篇帖子暂时看不到",
            color = AppColor.textPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(Space.s))
        Text(
            text = message,
            color = AppColor.textMuted,
            fontSize = 14.sp
        )
        Spacer(Modifier.height(Space.xl))
        Row(horizontalArrangement = Arrangement.spacedBy(Space.m)) {
            Surface(
                onClick = onRetry,
                shape = RoundedCornerShape(20.dp),
                color = AppColor.accent
            ) {
                Text(
                    "重试",
                    color = AppColor.accentOn,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 9.dp)
                )
            }
            Surface(
                onClick = onBack,
                shape = RoundedCornerShape(20.dp),
                color = Color.Transparent,
                border = BorderStroke(1.dp, AppColor.divider)
            ) {
                Text(
                    "返回",
                    color = AppColor.textPrimary,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 9.dp)
                )
            }
        }
    }
}

// ============================================================
// 窗口与手势工具
// ============================================================

@Composable
private fun navigationBarGap(): Dp {
    val density = LocalDensity.current
    val imeBottom = WindowInsets.ime.getBottom(density)
    if (imeBottom > 0) return 0.dp
    return WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
}

@Composable
private fun rememberImeExtraPadding(rootHeightPx: Int): Dp {
    val density = LocalDensity.current
    val imeBottom = WindowInsets.ime.getBottom(density)
    var tallest by remember { mutableIntStateOf(rootHeightPx) }
    if (imeBottom == 0 && rootHeightPx > tallest) tallest = rootHeightPx
    val lostByResize = (tallest - rootHeightPx).coerceAtLeast(0)
    val extraPx = (imeBottom - lostByResize).coerceAtLeast(0)
    return with(density) { extraPx.toDp() }
}

private fun Modifier.clickableNoIndication(onClick: () -> Unit): Modifier =
    this.clickable(
        interactionSource = MutableInteractionSource(),
        indication = null,
        onClick = onClick
    )
