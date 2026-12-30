package com.example.mpfor200

import android.content.Intent
import com.example.mpfor200.ui.effects.AuthCelebrationHost
import com.example.mpfor200.ui.effects.LocalAuthCelebrationLauncher
import com.example.mpfor200.ui.effects.launchLoginWithCelebration
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.mpfor200.screens.FeedPostDetailActivity
import com.example.mpfor200.server.ApiClient
import com.example.mpfor200.server.PostItem
import com.example.mpfor200.tools.FavoriteManager
import com.example.mpfor200.tools.PostInteractions
import com.example.mpfor200.tools.UserManager
import com.example.mpfor200.ui.components.AppTopBar
import com.example.mpfor200.ui.components.ConnectingState
import com.example.mpfor200.ui.components.EmptyState
import com.example.mpfor200.ui.components.ErrorState
import com.example.mpfor200.ui.components.PostActionIcon
import com.example.mpfor200.ui.components.PostCard
import com.example.mpfor200.ui.glass.AmbientStyle
import com.example.mpfor200.ui.glass.DynamicAmbientBackground
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.FontSize
import com.example.mpfor200.ui.theme.NegativeSpaceTheme
import com.example.mpfor200.ui.theme.Radius
import com.example.mpfor200.ui.theme.Space
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 一次拉多少条：和后端 /api/user/favorites 的默认页大小一致 */
private const val FAVORITE_PAGE_SIZE = 20

/**
 * 「我的收藏」。
 *
 * 和「我的作品」是一套逻辑：同一个 [AppTopBar] 报真实总数（/api/user/stats 的 favorites），
 * 同一个 [PostCard] 渲染卡片，同样的分页 / 空态 / 失败重试 / 返回本页自动刷新。
 *
 * 区别只在卡片右下角的动作：
 *   · 我的作品 → 删除（不可恢复，要二次确认）
 *   · 我的收藏 → 取消收藏（可恢复，点了直接生效，弹 toast 说明）
 * 取消后本地立即摘除，并广播 [PostInteractions] / [FavoriteManager]，
 * 首页卡片和详情页的书签状态会同步，不会出现"收藏页没了、首页还亮着"。
 */
class MyFavoritesActivity : com.example.mpfor200.ui.transition.TransitionActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            NegativeSpaceTheme {
                AuthCelebrationHost(ownerActivity = this@MyFavoritesActivity) {
                    FavoritesScreen(onBack = { finish() })
                }
            }
        }
    }
}

@Composable
private fun FavoritesScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val loginLauncher = LocalAuthCelebrationLauncher.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val listState = rememberLazyListState()

    val loggedIn = UserManager.isLoggedIn
    var favorites by remember { mutableStateOf(listOf<PostItem>()) }
    /** 服务端统计的收藏总数：列表分页，用 size 当数量会一直停在一页 */
    var totalCount by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var loadFailed by remember { mutableStateOf(false) }
    var endReached by remember { mutableStateOf(false) }
    var nextPage by remember { mutableIntStateOf(2) }
    /** 每次自增就重新拉第一页（重试、返回本页都会加） */
    var refreshTick by remember { mutableIntStateOf(0) }
    /** 正在等接口返回的取消收藏：按钮变灰，避免连点 */
    var cancelingIds by remember { mutableStateOf(emptySet<Long>()) }

    suspend fun loadFirstPage() {
        if (!UserManager.isLoggedIn) {
            loading = false
            return
        }
        loading = true
        loadFailed = false
        val result = runCatching {
            withContext(Dispatchers.IO) {
                val firstPage = ApiClient.api.getFavorites(
                    "Bearer ${UserManager.token}",
                    page = 1,
                    limit = FAVORITE_PAGE_SIZE
                )
                // 统计接口挂了不该影响列表，取不到就用本页条数兜底
                val stats = runCatching {
                    ApiClient.api.getUserStats("Bearer ${UserManager.token}")
                }.getOrNull()
                firstPage to stats?.favorites
            }
        }
        result.onSuccess { (firstPage, statCount) ->
            favorites = firstPage
            totalCount = statCount ?: firstPage.size
            nextPage = 2
            endReached = firstPage.size < FAVORITE_PAGE_SIZE
            // 把这一页的 id 并进全局收藏标记，首页/详情页的书签状态跟着一致
            firstPage.forEach { FavoriteManager.update(it.id, true) }
        }
        result.onFailure { loadFailed = true }
        loading = false
    }

    suspend fun loadMore() {
        if (loadingMore || endReached || loading || favorites.isEmpty()) return
        loadingMore = true
        try {
            val more = withContext(Dispatchers.IO) {
                ApiClient.api.getFavorites(
                    "Bearer ${UserManager.token}",
                    page = nextPage,
                    limit = FAVORITE_PAGE_SIZE
                )
            }
            if (more.isEmpty()) {
                endReached = true
            } else {
                // 去重：取消收藏/新收藏期间页边界可能重叠
                val existing = favorites.map { it.id }.toSet()
                favorites = favorites + more.filterNot { it.id in existing }
                nextPage += 1
                if (more.size < FAVORITE_PAGE_SIZE) endReached = true
            }
        } catch (_: Exception) {
            // 失败不清空已有内容，下次滑到底再试
        } finally {
            loadingMore = false
        }
    }

    suspend fun cancelFavorite(post: PostItem) {
        if (post.id in cancelingIds) return
        cancelingIds = cancelingIds + post.id
        val result = runCatching {
            withContext(Dispatchers.IO) {
                ApiClient.api.toggleFavorite("Bearer ${UserManager.token}", post.id)
            }
        }
        cancelingIds = cancelingIds - post.id
        result.onSuccess { res ->
            // 服务端可能因为并发把它又翻回"已收藏"，以接口返回为准
            if (!res.favorited) {
                PostInteractions.favoriteChanged(post.id, false, res.favorite_count)
                FavoriteManager.update(post.id, false)
                favorites = favorites.filterNot { it.id == post.id }
                totalCount = (totalCount - 1).coerceAtLeast(0)
                Toast.makeText(ctx, "已取消收藏", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(ctx, "取消失败，稍后再试", Toast.LENGTH_SHORT).show()
            }
        }
        result.onFailure {
            Toast.makeText(ctx, "取消失败，稍后再试", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(refreshTick) { loadFirstPage() }

    // 从详情页取消/恢复收藏后回到本页，列表要跟着变
    DisposableEffect(lifecycleOwner) {
        var firstResume = true
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (firstResume) firstResume = false else refreshTick += 1
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 滑到接近底部自动续拉
    val shouldLoadMore by remember {
        derivedStateOf {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            favorites.isNotEmpty() && last >= favorites.size - 2
        }
    }
    LaunchedEffect(shouldLoadMore, favorites.size) {
        if (shouldLoadMore) loadMore()
    }

    Box(Modifier.fillMaxSize()) {
        DynamicAmbientBackground(
            style = AmbientStyle.Page,
            modifier = Modifier.fillMaxSize()
        )
        Column(Modifier.fillMaxSize()) {
        AppTopBar(
            title = "我的收藏",
            subtitle = when {
                !loggedIn -> ""
                loading && favorites.isEmpty() -> "正在加载…"
                totalCount > 0 -> "共 $totalCount 件收藏"
                else -> "${favorites.size} 件收藏"
            },
            onBack = onBack
        )

        when {
            !loggedIn -> EmptyState(
                title = "登录后查看收藏",
                subtitle = "在社区里收藏的作品会按时间倒序排在这里",
                icon = Icons.Rounded.Bookmark,
                actionLabel = "去登录",
                onAction = { launchLoginWithCelebration(ctx,loginLauncher) },
                modifier = Modifier.fillMaxSize()
            )

            loading && favorites.isEmpty() -> ConnectingState(modifier = Modifier.fillMaxSize())

            loadFailed && favorites.isEmpty() -> ErrorState(
                message = "没能拿到你的收藏，检查一下网络再试",
                onRetry = { refreshTick += 1 },
                modifier = Modifier.fillMaxSize()
            )

            favorites.isEmpty() -> EmptyState(
                title = "还没有收藏",
                subtitle = "在社区看到喜欢的作品，点右下角书签就会收在这里",
                icon = Icons.Rounded.Bookmark,
                actionLabel = "去逛逛",
                onAction = {
                    ctx.startActivity(
                        Intent(ctx, MainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    )
                },
                modifier = Modifier.fillMaxSize()
            )

            else -> LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 0.dp,
                    end = 0.dp,
                    top = Space.s,
                    // 底部留出手势区的余量
                    bottom = Space.xxxl
                ),
            ) {
                itemsIndexed(favorites, key = { _, post -> post.id }) { index, post ->
                    Column {
                        FavoriteCard(
                            post = post,
                            canceling = post.id in cancelingIds,
                            onCancel = { scope.launch { cancelFavorite(post) } }
                        )
                        if (index != favorites.lastIndex) {
                            HorizontalDivider(
                                thickness = 0.6.dp,
                                color = AppColor.divider,
                                modifier = Modifier.padding(vertical = Space.m)
                            )
                        }
                    }
                }
                if (loadingMore) {
                    item(key = "loading_more") {
                        Box(
                            Modifier.fillMaxWidth().padding(vertical = Space.l),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                color = AppColor.textMuted,
                                strokeWidth = 2.dp
                            )
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun FavoriteCard(post: PostItem, canceling: Boolean, onCancel: () -> Unit) {
    val ctx = LocalContext.current
    val openDetail = {
        ctx.startActivity(FeedPostDetailActivity.intent(ctx, post.id.toInt()))
    }

    PostCard(
        post = post,
        onClick = openDetail,
        flat = true,
        // 取消收藏时在图片上盖一层进度，避免"点了没反应"的错觉
        mediaOverlay = {
            if (canceling) {
                Box(
                    Modifier
                        .matchParentSize()
                        .clip(RoundedCornerShape(Radius.m))
                        .background(Color.Black.copy(0.35f)),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(26.dp),
                        color = Color.White,
                        strokeWidth = 2.dp
                    )
                }
            }
        },
        actions = {
            // 收藏页里的点赞/评论同样只做展示，点计数进详情
            PostActionIcon(
                icon = Icons.Filled.FavoriteBorder,
                tint = AppColor.textSecondary,
                count = post.like_count,
                description = "点赞",
                onClick = openDetail
            )
            PostActionIcon(
                icon = Icons.Rounded.ChatBubbleOutline,
                tint = AppColor.textSecondary,
                count = post.comment_count,
                description = "评论",
                onClick = openDetail
            )
            Spacer(Modifier.weight(1f))
            CancelFavoriteAction(enabled = !canceling, onClick = onCancel)
        }
    )
}

/** 操作行最右侧的"取消收藏"：与「我的作品」的删除键同尺寸、同位置，只换颜色和文案 */
@Composable
private fun CancelFavoriteAction(enabled: Boolean, onClick: () -> Unit) {
    val tint = if (enabled) AppColor.accent else AppColor.accent.copy(alpha = 0.4f)
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = Space.xxs, horizontal = Space.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Rounded.Bookmark,
            contentDescription = "取消收藏",
            tint = tint,
            modifier = Modifier.size(19.dp)
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = if (enabled) "取消收藏" else "取消中",
            color = tint,
            fontSize = FontSize.caption,
            fontWeight = FontWeight.Medium
        )
    }
}