package com.example.mpfor200.screens

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.zIndex
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.example.mpfor200.ui.effects.MosaicImage
import coil.compose.AsyncImage
import com.example.mpfor200.ui.effects.AuthCelebrationHost
import com.example.mpfor200.ui.effects.LocalAuthCelebrationLauncher
import com.example.mpfor200.ui.effects.launchLoginWithCelebration
import com.example.mpfor200.screens.gallery.ZoomablePhoto
import com.example.mpfor200.server.ApiClient
import com.example.mpfor200.server.CommentRequest
import com.example.mpfor200.server.PostItem
import com.example.mpfor200.tools.FavoriteManager
import com.example.mpfor200.tools.FollowManager
import com.example.mpfor200.tools.PhotoProvenance
import com.example.mpfor200.tools.PhotoProvenanceStore
import com.example.mpfor200.tools.PostInteractions
import com.example.mpfor200.tools.UserManager
import com.example.mpfor200.ui.components.formatCount
import com.example.mpfor200.ui.glass.LiquidButtonVariant
import com.example.mpfor200.ui.glass.LiquidGlassButton
import com.example.mpfor200.ui.glass.LiquidGlassMenuPopup
import com.example.mpfor200.ui.haptics.AppHaptics
import com.example.mpfor200.ui.glass.LiquidMenuAction
import com.example.mpfor200.ui.glass.LiquidRollingNumber
import com.example.mpfor200.screens.postdetail.avatarColorOf
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.AppTheme
import com.example.mpfor200.ui.theme.NegativeSpaceTheme
import com.example.mpfor200.ui.theme.PostTone
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

/** 传给看图页的帖子上下文（全部可选，AI 预览图等无帖场景自动降级为纯看图模式） */
private data class ViewerPostMeta(
    val postId: Long,
    val userId: Long,
    val username: String,
    val avatarUrl: String,
    val caption: String,
    val locationName: String,
    val likeCount: Int,
    val commentCount: Int,
    val favoriteCount: Int,
    val liked: Boolean,
    val favorited: Boolean,
    val followed: Boolean
)

/**
 * 信息流里点图片进的全屏看图页。
 *
 * 布局参考 X 媒体看图页：
 *   · 顶部：左返回圆按钮 / 右更多圆按钮（保存原图、查看详情、分享）
 *   · 中间：全屏纯黑画布 + [ZoomablePhoto]（双指缩放、平移、横滑切图、下滑退出、单击显隐 UI）
 *   · 底部浮层（深色渐变托底）：
 *       1. 多图底部缩略图条（当前张白框高亮、其余半透明，点击直达）
 *       2. 作者头像 + 昵称/@标识 + 关注胶囊
 *       3. 帖子配文预览（点击进详情）
 *       4. 暗色药丸/圆形交互栏（回复 / 收藏 / 点赞 / 保存原图 / 分享）
 *       5. 底部暗色回复胶囊（当前用户头像 + 「发布你的回复」 + 展开详情按钮）
 */
class FeedPhotoViewerActivity : com.example.mpfor200.ui.transition.TransitionActivity() {

    companion object {
        private const val EXTRA_URLS = "extra_urls"
        private const val EXTRA_ORIGINALS = "extra_originals"
        private const val EXTRA_THUMBS = "extra_thumbs"
        private const val EXTRA_PROVENANCE = "extra_provenance"
        private const val EXTRA_INDEX = "extra_index"

        private const val EXTRA_POST_ID = "extra_post_id"
        private const val EXTRA_USER_ID = "extra_user_id"
        private const val EXTRA_USERNAME = "extra_username"
        private const val EXTRA_AVATAR_URL = "extra_avatar_url"
        private const val EXTRA_CAPTION = "extra_caption"
        private const val EXTRA_LOCATION = "extra_location"
        private const val EXTRA_LIKE_COUNT = "extra_like_count"
        private const val EXTRA_COMMENT_COUNT = "extra_comment_count"
        private const val EXTRA_FAVORITE_COUNT = "extra_favorite_count"
        private const val EXTRA_LIKED = "extra_liked"
        private const val EXTRA_FAVORITED = "extra_favorited"
        private const val EXTRA_FOLLOWED = "extra_followed"

        /**
         * @param urls 屏幕上要显示的地址（可能是 4096 的看图版本）
         * @param originalUrls 下载时用的原图地址，缺省则退回 [urls]
         * @param provenance 作品溯源信息（JSON），下载时写进 EXIF
         * @param post 关联帖子（传入后底部展示缩略图条、作者/关注、配文、互动栏与快捷回复）
         */
        fun intent(
            context: Context,
            urls: List<String>,
            index: Int,
            originalUrls: List<String>? = null,
            provenance: String? = null,
            post: PostItem? = null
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
                if (post != null && post.id > 0) {
                    val rawImages = post.images.filter { it.isNotBlank() }
                        .ifEmpty { listOf(post.image_url.ifBlank { post.thumbnail_url }) }
                    intent.putStringArrayListExtra(
                        EXTRA_THUMBS,
                        ArrayList(rawImages.map { ApiClient.thumbnailOf(it) })
                    )
                    intent.putExtra(EXTRA_POST_ID, post.id)
                    intent.putExtra(EXTRA_USER_ID, post.user_id)
                    intent.putExtra(EXTRA_USERNAME, post.username)
                    intent.putExtra(EXTRA_AVATAR_URL, post.avatar_url)
                    intent.putExtra(EXTRA_CAPTION, post.description.ifBlank { post.ai_caption })
                    intent.putExtra(EXTRA_LOCATION, post.location_name)
                    intent.putExtra(EXTRA_LIKE_COUNT, post.like_count)
                    intent.putExtra(EXTRA_COMMENT_COUNT, post.comment_count)
                    intent.putExtra(EXTRA_FAVORITE_COUNT, post.favorite_count)
                    intent.putExtra(EXTRA_LIKED, post.liked)
                    intent.putExtra(EXTRA_FAVORITED, post.favorited)
                    intent.putExtra(EXTRA_FOLLOWED, post.followed)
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
        // 全屏黑底，状态栏与导航栏图标均为白色
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }

        val index = intent.getIntExtra(EXTRA_INDEX, 0)
        val originals = intent.getStringArrayListExtra(EXTRA_ORIGINALS).orEmpty()
        val thumbs = intent.getStringArrayListExtra(EXTRA_THUMBS).orEmpty()
        val provenance = intent.getStringExtra(EXTRA_PROVENANCE)

        val postId = intent.getLongExtra(EXTRA_POST_ID, 0L)
        val postMeta = if (postId > 0L) {
            ViewerPostMeta(
                postId = postId,
                userId = intent.getLongExtra(EXTRA_USER_ID, 0L),
                username = intent.getStringExtra(EXTRA_USERNAME).orEmpty(),
                avatarUrl = intent.getStringExtra(EXTRA_AVATAR_URL).orEmpty(),
                caption = intent.getStringExtra(EXTRA_CAPTION).orEmpty(),
                locationName = intent.getStringExtra(EXTRA_LOCATION).orEmpty(),
                likeCount = intent.getIntExtra(EXTRA_LIKE_COUNT, 0),
                commentCount = intent.getIntExtra(EXTRA_COMMENT_COUNT, 0),
                favoriteCount = intent.getIntExtra(EXTRA_FAVORITE_COUNT, 0),
                liked = intent.getBooleanExtra(EXTRA_LIKED, false),
                favorited = intent.getBooleanExtra(EXTRA_FAVORITED, false),
                followed = intent.getBooleanExtra(EXTRA_FOLLOWED, false)
            )
        } else {
            null
        }

        setContent {
            NegativeSpaceTheme(theme = AppTheme.BLACK) {
                AuthCelebrationHost(ownerActivity = this@FeedPhotoViewerActivity) {
                    FeedPhotoViewer(
                        urls = urls,
                        initialIndex = index,
                        originalUrls = originals,
                        thumbUrls = thumbs,
                        provenanceJson = provenance,
                        postMeta = postMeta,
                        onClose = { finish() }
                    )
                }
            }
        }
    }
}

private val ViewerControlBg: Color @Composable get() = AppColor.backgroundElevated.copy(alpha = 0.88f)
private val ViewerControlBorder = Color.White.copy(alpha = 0.08f)

@Composable
private fun FeedPhotoViewer(
    urls: List<String>,
    initialIndex: Int,
    originalUrls: List<String> = emptyList(),
    thumbUrls: List<String> = emptyList(),
    provenanceJson: String? = null,
    postMeta: ViewerPostMeta? = null,
    onClose: () -> Unit
) {
    val loginLauncher = LocalAuthCelebrationLauncher.current
    val ctx = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()

    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    var saving by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }

    // 帖子互动实时状态（与首页/详情页通过 PostInteractions 保持同步）
    var liked by remember(postMeta?.postId) { mutableStateOf(postMeta?.liked ?: false) }
    var likeCount by remember(postMeta?.postId) { mutableIntStateOf(postMeta?.likeCount ?: 0) }
    var favorited by remember(postMeta?.postId) { mutableStateOf(postMeta?.favorited ?: false) }
    var favoriteCount by remember(postMeta?.postId) { mutableIntStateOf(postMeta?.favoriteCount ?: 0) }
    var commentCount by remember(postMeta?.postId) { mutableIntStateOf(postMeta?.commentCount ?: 0) }
    var followed by remember(postMeta?.postId) {
        mutableStateOf(
            (postMeta?.followed ?: false) ||
                (postMeta != null && postMeta.userId > 0 && FollowManager.isFollowed(postMeta.userId))
        )
    }
    var likeBusy by remember { mutableStateOf(false) }
    var favBusy by remember { mutableStateOf(false) }
    var followBusy by remember { mutableStateOf(false) }
    var replyDraft by remember { mutableStateOf("") }
    var sendingReply by remember { mutableStateOf(false) }

    LaunchedEffect(postMeta?.postId) {
        val pid = postMeta?.postId ?: return@LaunchedEffect
        PostInteractions.events.collect { delta ->
            if (delta.postId == pid) {
                delta.liked?.let { liked = it }
                delta.likeCount?.let { likeCount = it }
                delta.favorited?.let { favorited = it }
                delta.favoriteCount?.let { favoriteCount = it }
                delta.commentCount?.let { commentCount = it }
            }
        }
    }

    val safeIndex = initialIndex.coerceIn(0, urls.lastIndex)
    val pagerState = rememberPagerState(initialPage = safeIndex, pageCount = { urls.size })
    val thumbListState = rememberLazyListState(initialFirstVisibleItemIndex = safeIndex)
    val thumbSnapFling = rememberSnapFlingBehavior(lazyListState = thumbListState)
    val thumbDragged by thumbListState.interactionSource.collectIsDraggedAsState()
    var thumbDrivingPager by remember { mutableStateOf(false) }
    var lastHapticPage by remember { mutableIntStateOf(safeIndex) }

    var uiVisible by remember { mutableStateOf(true) }
    var currentScale by remember { mutableFloatStateOf(1f) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    val dismissThreshold = with(density) { 130.dp.toPx() }
    val thumbSize = 46.dp
    val thumbSpacing = 8.dp
    val thumbPitchPx = with(density) { (thumbSize + thumbSpacing).toPx() }
    val offset by animateFloatAsState(
        targetValue = dragOffset,
        animationSpec = spring(dampingRatio = 0.9f, stiffness = 1400f),
        label = "viewer_drag"
    )
    val dismissRatio = (offset / (dismissThreshold * 2.4f)).coerceIn(0f, 1f)

    // 每次切换图片时触发一次轻快震动（大图横滑、小图滑动、点击小图均生效）
    LaunchedEffect(pagerState.currentPage) {
        currentScale = 1f
        dragOffset = 0f
        if (pagerState.currentPage != lastHapticPage) {
            lastHapticPage = pagerState.currentPage
            AppHaptics.microTick(view, intensity = 0.30f)
        }
    }

    // 追踪当前处于小图条正中间的索引
    val centeredThumbIndex by remember {
        derivedStateOf {
            val info = thumbListState.layoutInfo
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
    LaunchedEffect(thumbListState.isScrollInProgress) {
        if (!thumbListState.isScrollInProgress && thumbDrivingPager) {
            thumbDrivingPager = false
            // 松手吸附完成后再确保大图和正中小图完全一致
            if (centeredThumbIndex != pagerState.currentPage) {
                pagerState.scrollToPage(centeredThumbIndex)
            }
        }
    }
    LaunchedEffect(urls.size) {
        if (urls.size <= 1) return@LaunchedEffect
        snapshotFlow { centeredThumbIndex }
            .distinctUntilChanged()
            .collect { target ->
                if (thumbDrivingPager && target != pagerState.currentPage) {
                    pagerState.scrollToPage(target)
                }
            }
    }

    // 2) 用户滑动上方大图（或点按小图）→ 下方小图条连续跟手，选中项始终居中
    LaunchedEffect(urls.size, thumbPitchPx) {
        if (urls.size <= 1) return@LaunchedEffect
        snapshotFlow { pagerState.currentPage to pagerState.currentPageOffsetFraction }
            .collect { (page, fraction) ->
                if (!thumbDrivingPager && !thumbListState.isScrollInProgress) {
                    val exactPos = (page + fraction).coerceIn(0f, (urls.size - 1).toFloat())
                    val baseIndex = exactPos.toInt()
                    val baseOffsetPx = ((exactPos - baseIndex) * thumbPitchPx).roundToInt()
                    thumbListState.scrollToItem(baseIndex, baseOffsetPx)
                }
            }
    }

    fun requireLogin(action: String): Boolean {
        if (UserManager.isLoggedIn) return true
        Toast.makeText(ctx, "请先登录后$action", Toast.LENGTH_SHORT).show()
        launchLoginWithCelebration(ctx,loginLauncher)
        return false
    }

    fun openDetail() {
        val pid = postMeta?.postId ?: return
        if (pid > 0) {
            ctx.startActivity(FeedPostDetailActivity.intent(ctx, pid.toInt()))
        }
    }

    fun openAuthor() {
        val meta = postMeta ?: return
        if (meta.userId > 0) {
            ctx.startActivity(UserProfileActivity.intent(ctx, meta.userId, meta.username))
        }
    }

    fun shareCurrent() {
        val page = pagerState.currentPage
        val url = originalUrls.getOrNull(page) ?: urls.getOrNull(page).orEmpty()
        val text = buildString {
            val cap = postMeta?.caption.orEmpty()
            if (cap.isNotBlank()) append(cap)
            val loc = postMeta?.locationName.orEmpty()
            if (loc.isNotBlank()) {
                if (isNotEmpty()) append(" · ")
                append(loc)
            }
            if (isNotEmpty()) append("\n")
            append("来自「留白」")
            if (url.isNotBlank()) append("\n$url")
        }
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        ctx.startActivity(Intent.createChooser(shareIntent, "分享作品"))
    }

    fun downloadCurrent() {
        if (saving) return
        saving = true
        scope.launch {
            try {
                val page = pagerState.currentPage
                val original = originalUrls.getOrNull(page) ?: urls.getOrNull(page).orEmpty()
                val bytes = withContext(Dispatchers.IO) { ApiClient.downloadBytes(original) }
                if (bytes == null) {
                    Toast.makeText(ctx, "下载失败，检查网络后重试", Toast.LENGTH_SHORT).show()
                    return@launch
                }
                val provenance = PhotoProvenance.fromJson(provenanceJson)?.copy(imageIndex = page)
                val stamp = System.currentTimeMillis()
                val fileName = "liubai_" +
                    (provenance?.postId?.takeIf { it > 0 } ?: stamp) +
                    "_${page + 1}_$stamp.jpg"
                val saved = PhotoProvenanceStore.saveToGallery(ctx, bytes, fileName, provenance)
                Toast.makeText(
                    ctx,
                    if (saved != null) "已保存到相册 · 留白（含拍摄参数与出处）" else "保存失败，请检查相册权限",
                    Toast.LENGTH_SHORT
                ).show()
            } finally {
                saving = false
            }
        }
    }

    fun toggleLike() {
        val pid = postMeta?.postId ?: return
        if (likeBusy || !requireLogin("点赞")) return
        likeBusy = true
        val prevLiked = liked
        val prevCount = likeCount
        val nextLiked = !prevLiked
        liked = nextLiked
        likeCount = (prevCount + if (nextLiked) 1 else -1).coerceAtLeast(0)
        scope.launch {
            try {
                val res = withContext(Dispatchers.IO) {
                    ApiClient.api.toggleLike("Bearer ${UserManager.token}", pid)
                }
                liked = res.liked
                likeCount = res.like_count
                PostInteractions.likeChanged(pid, res.liked, res.like_count)
            } catch (_: Exception) {
                liked = prevLiked
                likeCount = prevCount
                Toast.makeText(ctx, "点赞失败，请稍后重试", Toast.LENGTH_SHORT).show()
            } finally {
                likeBusy = false
            }
        }
    }

    fun toggleFavorite() {
        val pid = postMeta?.postId ?: return
        if (favBusy || !requireLogin("收藏")) return
        favBusy = true
        val prevFav = favorited
        val prevCount = favoriteCount
        val nextFav = !prevFav
        favorited = nextFav
        favoriteCount = (prevCount + if (nextFav) 1 else -1).coerceAtLeast(0)
        scope.launch {
            try {
                val res = withContext(Dispatchers.IO) {
                    ApiClient.api.toggleFavorite("Bearer ${UserManager.token}", pid)
                }
                favorited = res.favorited
                favoriteCount = res.favorite_count
                PostInteractions.favoriteChanged(pid, res.favorited, res.favorite_count)
                FavoriteManager.update(pid, res.favorited)
            } catch (_: Exception) {
                favorited = prevFav
                favoriteCount = prevCount
                Toast.makeText(ctx, "收藏失败，请稍后重试", Toast.LENGTH_SHORT).show()
            } finally {
                favBusy = false
            }
        }
    }

    fun toggleFollow() {
        val uid = postMeta?.userId ?: return
        if (uid <= 0L || followBusy || !requireLogin("关注")) return
        followBusy = true
        scope.launch {
            try {
                followed = FollowManager.toggle(uid)
            } finally {
                followBusy = false
            }
        }
    }

    fun sendReply() {
        val pid = postMeta?.postId ?: return
        val content = replyDraft.trim()
        if (content.isEmpty() || sendingReply || !requireLogin("回复")) return
        sendingReply = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    ApiClient.api.postComment(
                        "Bearer ${UserManager.token}",
                        pid,
                        CommentRequest(content = content)
                    )
                }
                val newCount = commentCount + 1
                commentCount = newCount
                replyDraft = ""
                PostInteractions.commentAdded(pid, newCount)
                focusManager.clearFocus()
                keyboardController?.hide()
                Toast.makeText(ctx, "回复已发布", Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
                Toast.makeText(ctx, "发送失败，请稍后重试", Toast.LENGTH_SHORT).show()
            } finally {
                sendingReply = false
            }
        }
    }

    val viewerBackdrop = rememberLayerBackdrop()
    var viewerRootCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var moreTriggerBounds by remember { mutableStateOf<Rect?>(null) }
    var moreMorphActive by remember { mutableStateOf(false) }

    val viewerMenuItems = remember(postMeta?.postId) {
        buildList {
            add(LiquidMenuAction("保存原图", Icons.Rounded.Download, Color.White) {
                showMoreMenu = false
                downloadCurrent()
            })
            if (postMeta != null) {
                add(LiquidMenuAction("查看帖子详情", Icons.Rounded.OpenInFull, Color.White) {
                    showMoreMenu = false
                    openDetail()
                })
            }
            add(LiquidMenuAction("分享作品", Icons.Rounded.Share, Color.White) {
                showMoreMenu = false
                shareCurrent()
            })
        }
    }

    LaunchedEffect(uiVisible) {
        if (!uiVisible && showMoreMenu) showMoreMenu = false
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onGloballyPositioned { viewerRootCoords = it }
    ) {
        val imeExtra = viewerImeExtraPadding(constraints.maxHeight)
        val navGap = viewerNavBarGap()
        val overlayAlpha = (1f - dismissRatio * 2.2f).coerceIn(0f, 1f)

        // ---------- 底层：全屏可缩放翻页看图（录进 viewerBackdrop 供右上角液态玻璃菜单实时折射照片） ----------
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = currentScale <= 1.02f,
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(viewerBackdrop)
                .background(Color.Black)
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
                onTap = {
                    focusManager.clearFocus()
                    keyboardController?.hide()
                    uiVisible = !uiVisible
                },
                imageModifier = Modifier.graphicsLayer {
                    translationY = offset
                    val sizeRatio = 1f - dismissRatio * 0.12f
                    scaleX = sizeRatio
                    scaleY = sizeRatio
                    alpha = 1f - dismissRatio * 0.55f
                }
            )
        }

        // ---------- 顶栏：左返回圆钮 + 右更多圆钮 ----------
        AnimatedVisibility(
            visible = uiVisible,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(140)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .alpha(overlayAlpha)
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent)
                        )
                    )
                    .statusBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ViewerCircleIconButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    description = "关闭",
                    onClick = onClose
                )

                Spacer(Modifier.weight(1f))

                Box(
                    modifier = Modifier
                        .onGloballyPositioned { coords ->
                            val root = viewerRootCoords
                            if (root != null && root.isAttached && coords.isAttached) {
                                moreTriggerBounds = root.localBoundingBoxOf(coords, clipBounds = false)
                            }
                        }
                        .graphicsLayer { alpha = if (moreMorphActive) 0f else 1f }
                ) {
                    ViewerCircleIconButton(
                        icon = Icons.Rounded.MoreVert,
                        description = "更多操作",
                        busy = saving,
                        onClick = {
                            AppHaptics.lightTap(view)
                            showMoreMenu = !showMoreMenu
                        }
                    )
                }
            }
        }

        // ---------- 右上角「更多」液态玻璃水滴分离菜单（直接折射全屏照片） ----------
        LiquidGlassMenuPopup(
            expanded = showMoreMenu,
            anchorBounds = moreTriggerBounds,
            backdrop = viewerBackdrop,
            items = viewerMenuItems,
            triggerIcon = Icons.Rounded.MoreVert,
            triggerIconSize = 20.dp,
            triggerIconTint = Color.White,
            onToggleTrigger = {
                AppHaptics.lightTap(view)
                showMoreMenu = !showMoreMenu
            },
            onDismiss = { showMoreMenu = false },
            onMorphActiveChange = { moreMorphActive = it },
            dark = true,
            pageBg = Color.Black,
            surfaceBase = Color(0xFF1A222D),
            textColor = Color.White,
            onPhotoBackdrop = true,
            menuWidth = 188.dp,
            modifier = Modifier.zIndex(4f)
        )

        // ---------- 底部浮层：缩略图条 + 作者/关注 + 配文 + 暗色交互栏 + 回复输入框 ----------
        AnimatedVisibility(
            visible = uiVisible && (urls.size > 1 || postMeta != null),
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(140)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .alpha(overlayAlpha)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.25f to Color.Black.copy(alpha = 0.62f),
                            0.65f to Color.Black.copy(alpha = 0.88f),
                            1f to Color.Black.copy(alpha = 0.96f)
                        )
                    )
                    .padding(top = 24.dp, bottom = imeExtra + navGap)
            ) {
                // 1. 多图缩略图条：左右留白精确等于 (屏幕宽 - 缩略图宽)/2，确保任意选中项始终居中，支持滑动吸附切图
                if (urls.size > 1) {
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(thumbSize + 14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        val sidePad = ((maxWidth - thumbSize) / 2).coerceAtLeast(16.dp)
                        val thumbShape = RoundedCornerShape(10.dp)
                        LazyRow(
                            state = thumbListState,
                            flingBehavior = thumbSnapFling,
                            contentPadding = PaddingValues(horizontal = sidePad),
                            horizontalArrangement = Arrangement.spacedBy(thumbSpacing),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxSize()
                        ) {
                            itemsIndexed(urls) { idx, url ->
                                val selected = idx == pagerState.currentPage
                                val scale by animateFloatAsState(
                                    targetValue = if (selected) 1.08f else 0.94f,
                                    animationSpec = spring(dampingRatio = 0.72f, stiffness = 520f),
                                    label = "thumb_scale"
                                )
                                val thumbAlpha by animateFloatAsState(
                                    targetValue = if (selected) 1f else 0.52f,
                                    animationSpec = tween(160),
                                    label = "thumb_alpha"
                                )
                                val thumbBorder = if (selected) AppColor.accent else AppColor.strokeStrong
                                val thumbModel = thumbUrls.getOrNull(idx).takeIf { !it.isNullOrBlank() } ?: url
                                Box(
                                    modifier = Modifier
                                        .size(thumbSize)
                                        .graphicsLayer {
                                            scaleX = scale
                                            scaleY = scale
                                            alpha = thumbAlpha
                                        }
                                        .clip(thumbShape)
                                        .background(AppColor.placeholder)
                                        .clickable {
                                            thumbDrivingPager = false
                                            scope.launch {
                                                pagerState.animateScrollToPage(idx)
                                            }
                                        }
                                ) {
                                    MosaicImage(
                                        model = thumbModel,
                                        contentDescription = "第 ${idx + 1} 张",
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
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }

                if (postMeta != null) {
                    // 2. 作者行 + 关注胶囊
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ViewerAvatar(
                            name = postMeta.username.ifBlank { "用户" },
                            avatarUrl = postMeta.avatarUrl,
                            size = 40.dp,
                            onClick = { openAuthor() }
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = { openAuthor() }
                                )
                        ) {
                            Text(
                                text = postMeta.username.ifBlank { "匿名用户" },
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val sub = buildString {
                                append("@")
                                append(postMeta.username.ifBlank { "user" })
                                if (postMeta.locationName.isNotBlank()) {
                                    append(" · ")
                                    append(postMeta.locationName)
                                }
                            }
                            Text(
                                text = sub,
                                color = Color.White.copy(alpha = 0.72f),
                                fontSize = 12.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (postMeta.userId > 0L && postMeta.userId != UserManager.userId) {
                            Spacer(Modifier.width(10.dp))
                            LiquidGlassButton(
                                text = if (followed) "已关注" else "关注",
                                variant = if (followed) LiquidButtonVariant.Clear else LiquidButtonVariant.Accent,
                                backdrop = viewerBackdrop,
                                enabled = !followBusy,
                                loading = followBusy,
                                dark = true,
                                height = 34.dp,
                                fontSize = 13.sp,
                                contentPadding = PaddingValues(horizontal = 14.dp),
                                onClick = { toggleFollow() },
                                modifier = Modifier.widthIn(min = 72.dp)
                            )
                        }
                    }

                    // 3. 配文预览（点击进帖子详情）
                    if (postMeta.caption.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = postMeta.caption,
                            color = Color.White.copy(alpha = 0.94f),
                            fontSize = 14.5.sp,
                            lineHeight = 20.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = { openDetail() }
                                )
                        )
                    }

                    // 4. 五项暗色胶囊/圆形操作栏：回复 / 收藏 / 点赞 / 下载原图 / 分享
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ViewerActionPill(
                            icon = Icons.Outlined.ChatBubbleOutline,
                            count = commentCount,
                            tint = Color.White,
                            description = "回复",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                runCatching { focusRequester.requestFocus() }
                                keyboardController?.show()
                            }
                        )
                        ViewerActionPill(
                            icon = if (favorited) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                            count = favoriteCount,
                            tint = if (favorited) AppColor.accent else Color.White,
                            description = if (favorited) "取消收藏" else "收藏",
                            modifier = Modifier.weight(1f),
                            onClick = { toggleFavorite() }
                        )
                        ViewerActionPill(
                            icon = if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            count = likeCount,
                            tint = if (liked) AppColor.danger else Color.White,
                            description = if (liked) "取消点赞" else "点赞",
                            modifier = Modifier.weight(1f),
                            onClick = { toggleLike() }
                        )
                        ViewerCircleIconButton(
                            icon = Icons.Rounded.Download,
                            description = "保存原图",
                            size = 38.dp,
                            iconSize = 18.dp,
                            busy = saving,
                            onClick = { downloadCurrent() }
                        )
                        ViewerCircleIconButton(
                            icon = Icons.Rounded.Share,
                            description = "分享",
                            size = 38.dp,
                            iconSize = 18.dp,
                            onClick = { shareCurrent() }
                        )
                    }

                    // 5. 底部暗色回复胶囊（「发布你的回复」）
                    Spacer(Modifier.height(10.dp))
                    val canSend = replyDraft.trim().isNotEmpty() && !sendingReply
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                            .clip(RoundedCornerShape(26.dp))
                            .background(AppColor.backgroundElevated.copy(alpha = 0.96f))
                            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(26.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ViewerAvatar(
                            name = UserManager.username.ifBlank { "我" },
                            avatarUrl = UserManager.avatarUrl,
                            size = 30.dp
                        )
                        Spacer(Modifier.width(10.dp))
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 28.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (replyDraft.isEmpty()) {
                                Text(
                                    text = "发布你的回复",
                                    color = Color.White.copy(alpha = 0.56f),
                                    fontSize = 14.5.sp
                                )
                            }
                            BasicTextField(
                                value = replyDraft,
                                onValueChange = { replyDraft = it },
                                enabled = !sendingReply,
                                maxLines = 3,
                                textStyle = TextStyle(
                                    color = Color.White,
                                    fontSize = 14.5.sp,
                                    lineHeight = 20.sp
                                ),
                                cursorBrush = SolidColor(AppColor.accent),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                keyboardActions = KeyboardActions(onSend = { if (canSend) sendReply() }),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(focusRequester)
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .width(52.dp)
                                .height(28.dp),
                            contentAlignment = Alignment.CenterEnd
                        ) {
                            when {
                                sendingReply -> {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        color = Color.White,
                                        strokeWidth = 2.dp
                                    )
                                }

                                canSend -> {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(AppColor.accent)
                                            .clickable(onClick = { sendReply() })
                                            .padding(horizontal = 12.dp, vertical = 4.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "发送",
                                            color = AppColor.accentOn,
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1
                                        )
                                    }
                                }

                                else -> {
                                    Icon(
                                        imageVector = Icons.Rounded.OpenInFull,
                                        contentDescription = "展开完整帖子详情",
                                        tint = Color.White.copy(alpha = 0.72f),
                                        modifier = Modifier
                                            .size(19.dp)
                                            .clickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null,
                                                onClick = { openDetail() }
                                            )
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ViewerCircleIconButton(
    icon: ImageVector,
    description: String,
    size: Dp = 40.dp,
    iconSize: Dp = 20.dp,
    busy: Boolean = false,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(ViewerControlBg)
            .border(0.6.dp, ViewerControlBorder, CircleShape)
            .clickable(enabled = !busy, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (busy) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                color = Color.White,
                strokeWidth = 2.dp
            )
        } else {
            Icon(
                imageVector = icon,
                contentDescription = description,
                tint = Color.White,
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

@Composable
private fun ViewerActionPill(
    icon: ImageVector,
    count: Int,
    tint: Color,
    description: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        modifier = modifier
            .height(38.dp)
            .clip(RoundedCornerShape(50))
            .background(ViewerControlBg)
            .border(0.6.dp, ViewerControlBorder, RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.size(18.dp), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = description,
                tint = tint,
                modifier = Modifier.size(18.dp)
            )
        }
        if (count > 0) {
            Spacer(Modifier.width(6.dp))
            LiquidRollingNumber(
                count = count,
                formatter = { formatCount(it) },
                color = tint,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
private fun ViewerAvatar(
    name: String,
    avatarUrl: String,
    size: Dp,
    onClick: (() -> Unit)? = null
) {
    val scheme = MaterialTheme.colorScheme
    val bgColor = remember(name, scheme) { avatarColorOf(name, scheme) }
    val initial = name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(bgColor)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initial,
            color = PostTone.readableOn(bgColor),
            fontSize = (size.value * 0.42f).sp,
            fontWeight = FontWeight.SemiBold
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
private fun viewerNavBarGap(): Dp {
    val density = LocalDensity.current
    val imeBottom = WindowInsets.ime.getBottom(density)
    if (imeBottom > 0) return 0.dp
    return WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
}

@Composable
private fun viewerImeExtraPadding(rootHeightPx: Int): Dp {
    val density = LocalDensity.current
    val imeBottom = WindowInsets.ime.getBottom(density)
    var tallest by remember { mutableIntStateOf(rootHeightPx) }
    if (imeBottom == 0 && rootHeightPx > tallest) tallest = rootHeightPx
    val lostByResize = (tallest - rootHeightPx).coerceAtLeast(0)
    val extraPx = (imeBottom - lostByResize).coerceAtLeast(0)
    return with(density) { extraPx.toDp() }
}
