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
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.example.mpfor200.ui.glass.LiquidSlideConfirmDialog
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
import com.example.mpfor200.screens.CreatePostActivity
import com.example.mpfor200.screens.FeedPostDetailActivity
import com.example.mpfor200.server.ApiClient
import com.example.mpfor200.server.PostItem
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

/** 一次拉多少条：和后端 /api/user/posts 的默认页大小一致 */
private const val PERSONAL_PAGE_SIZE = 20

/**
 * 「我的作品」。
 *
 * 改造前这一页是自己画的一套渐变占位块：标题写成「我 的 照 片」（和入口名对不上），
 * 卡片里既没有缩略图也没有作者/时间，和首页信息流完全是两种长相，而且只能看不能删。
 *
 * 现在：
 *   · 顶部换成全站统一的 [AppTopBar]，标题就是「我的作品」，副标题报真实总数（/api/user/stats）；
 *   · 列表直接用首页同一张 [PostCard]，缩略图、圆角、间距、操作行全部一致；
 *   · 滑到底自动翻页，作品多的账号不会只看得到前 20 条；
 *   · 每条多一个删除按钮，二次确认后调 DELETE /api/posts/{id}，成功后本地摘掉。
 */
class MyPhotosActivity : com.example.mpfor200.ui.transition.TransitionActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            NegativeSpaceTheme {
                AuthCelebrationHost(ownerActivity = this@MyPhotosActivity) {
                    MyWorksScreen(onBack = { finish() })
                }
            }
        }
    }
}

@Composable
private fun MyWorksScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val loginLauncher = LocalAuthCelebrationLauncher.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val listState = rememberLazyListState()

    val loggedIn = UserManager.isLoggedIn
    var posts by remember { mutableStateOf(listOf<PostItem>()) }
    /** 服务端统计的作品总数：列表是分页的，用 posts.size 当数量会一直显示 20 */
    var totalCount by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var loadFailed by remember { mutableStateOf(false) }
    var endReached by remember { mutableStateOf(false) }
    var nextPage by remember { mutableIntStateOf(2) }
    /** 每次自增就重新拉第一页（重试、返回本页都会加） */
    var refreshTick by remember { mutableIntStateOf(0) }
    /** 正在等待二次确认的那条 */
    var pendingDelete by remember { mutableStateOf<PostItem?>(null) }
    /** 正在删的 id：按钮变成不可点，图片上盖一层进度 */
    var deletingIds by remember { mutableStateOf(emptySet<Long>()) }

    suspend fun loadFirstPage() {
        if (!UserManager.isLoggedIn) {
            loading = false
            return
        }
        loading = true
        loadFailed = false
        val result = runCatching {
            withContext(Dispatchers.IO) {
                val firstPage = ApiClient.api.getUserPosts(
                    "Bearer ${UserManager.token}",
                    page = 1,
                    limit = PERSONAL_PAGE_SIZE
                )
                // 统计接口挂了不该影响列表，取不到就用本页条数兜底
                val stats = runCatching {
                    ApiClient.api.getUserStats("Bearer ${UserManager.token}")
                }.getOrNull()
                firstPage to stats
            }
        }
        result.onSuccess { (firstPage, stats) ->
            posts = firstPage
            totalCount = stats?.posts ?: firstPage.size
            nextPage = 2
            endReached = firstPage.size < PERSONAL_PAGE_SIZE
        }
        result.onFailure { loadFailed = true }
        loading = false
    }

    suspend fun loadMore() {
        if (loadingMore || endReached || loading || posts.isEmpty()) return
        loadingMore = true
        try {
            val more = withContext(Dispatchers.IO) {
                ApiClient.api.getUserPosts(
                    "Bearer ${UserManager.token}",
                    page = nextPage,
                    limit = PERSONAL_PAGE_SIZE
                )
            }
            if (more.isEmpty()) {
                endReached = true
            } else {
                // 去重：删除/新增期间页边界可能重叠
                val existing = posts.map { it.id }.toSet()
                posts = posts + more.filterNot { it.id in existing }
                nextPage += 1
                if (more.size < PERSONAL_PAGE_SIZE) endReached = true
            }
        } catch (_: Exception) {
            // 失败不清空已有内容，下次滑到底再试
        } finally {
            loadingMore = false
        }
    }

    LaunchedEffect(refreshTick) { loadFirstPage() }

    // 发布完回到本页要看到新作品，而不是进去还是旧列表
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
            posts.isNotEmpty() && last >= posts.size - 2
        }
    }
    LaunchedEffect(shouldLoadMore, posts.size) {
        if (shouldLoadMore) loadMore()
    }

    Box(Modifier.fillMaxSize()) {
        DynamicAmbientBackground(
            style = AmbientStyle.Page,
            modifier = Modifier.fillMaxSize()
        )
        Column(Modifier.fillMaxSize()) {
        AppTopBar(
            title = "我的作品",
            subtitle = when {
                !loggedIn -> ""
                loading && posts.isEmpty() -> "正在加载…"
                totalCount > 0 -> "共 $totalCount 件作品"
                else -> "${posts.size} 件作品"
            },
            onBack = onBack
        )

        when {
            !loggedIn -> EmptyState(
                title = "登录后查看作品",
                subtitle = "你发布的作品会按时间倒序排在这里",
                icon = Icons.Rounded.PhotoLibrary,
                actionLabel = "去登录",
                onAction = { launchLoginWithCelebration(ctx,loginLauncher) },
                modifier = Modifier.fillMaxSize()
            )

            loading && posts.isEmpty() -> ConnectingState(modifier = Modifier.fillMaxSize())

            loadFailed && posts.isEmpty() -> ErrorState(
                message = "没能拿到你的作品，检查一下网络再试",
                onRetry = { refreshTick += 1 },
                modifier = Modifier.fillMaxSize()
            )

            posts.isEmpty() -> EmptyState(
                title = "还没有作品",
                subtitle = "拍一张、写段文案发出去，这里就会留下你的作品",
                icon = Icons.Rounded.PhotoLibrary,
                actionLabel = "去发布",
                onAction = { ctx.startActivity(Intent(ctx, CreatePostActivity::class.java)) },
                modifier = Modifier.fillMaxSize()
            )

            else -> LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 0.dp,
                    end = 0.dp,
                    top = Space.s,
                    // 底部留出手势区的余量，最后一张卡片才不会被系统条压住
                    bottom = Space.xxxl
                ),
            ) {
                itemsIndexed(posts, key = { _, post -> post.id }) { index, post ->
                    Column {
                        MyWorkCard(
                            post = post,
                            deleting = post.id in deletingIds,
                            onDelete = { pendingDelete = post }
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

    // 删除确认：作品删掉不可恢复，采用液态玻璃滑动验证防误触
    pendingDelete?.let { target ->
        LiquidSlideConfirmDialog(
            title = "删除这条作品？",
            message = "删除后不可恢复，作品和它的点赞、评论会一起消失。",
            slideLabel = "滑动删除作品",
            icon = Icons.Rounded.DeleteOutline,
            onConfirm = {
                pendingDelete = null
                scope.launch {
                    deletingIds = deletingIds + target.id
                    val result = runCatching {
                        withContext(Dispatchers.IO) {
                            ApiClient.api.deletePost("Bearer ${UserManager.token}", target.id)
                        }
                    }
                    deletingIds = deletingIds - target.id
                    result.onSuccess {
                        posts = posts.filterNot { it.id == target.id }
                        totalCount = (totalCount - 1).coerceAtLeast(0)
                        Toast.makeText(ctx, "已删除", Toast.LENGTH_SHORT).show()
                    }
                    result.onFailure {
                        Toast.makeText(ctx, "删除失败，稍后再试", Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onDismiss = { pendingDelete = null }
        )
    }
}

@Composable
private fun MyWorkCard(post: PostItem, deleting: Boolean, onDelete: () -> Unit) {
    val ctx = LocalContext.current
    val openDetail = {
        ctx.startActivity(FeedPostDetailActivity.intent(ctx, post.id.toInt()))
    }

    PostCard(
        post = post,
        onClick = openDetail,
        flat = true,
        // 首页只看得到已过审的作品，自己这里的待审/被拒必须标注出来，否则会以为没发出去
        mediaOverlay = {
            val status = post.status.lowercase()
            if (status == "pending" || status == "rejected") {
                ReviewBadge(
                    text = if (status == "pending") "审核中" else "未通过",
                    tint = if (status == "pending") AppColor.accent else AppColor.danger,
                    modifier = Modifier.align(Alignment.TopStart).padding(Space.s)
                )
            }
            if (deleting) {
                Box(
                    Modifier
                        .matchParentSize()
                        .clip(RoundedCornerShape(Radius.m))
                        .background(Color.Black.copy(0.45f)),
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
            // 自己的作品点计数进详情（自己给自己点赞没什么意义，就不做成开关了）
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
            DeleteAction(enabled = !deleting, onClick = onDelete)
        }
    )
}

/** 图片左上角的审核状态角标 */
@Composable
private fun ReviewBadge(text: String, tint: Color, modifier: Modifier = Modifier) {
    Box(
        modifier
            .clip(RoundedCornerShape(50))
            .background(Color.Black.copy(0.55f))
            .padding(horizontal = Space.s, vertical = Space.xxs)
    ) {
        Text(
            text = text,
            color = tint,
            fontSize = FontSize.caption,
            fontWeight = FontWeight.Medium
        )
    }
}

/** 操作行最右侧的删除按钮：和点赞/评论同一套尺寸，只是用危险色 */
@Composable
private fun DeleteAction(enabled: Boolean, onClick: () -> Unit) {
    val tint = if (enabled) AppColor.danger else AppColor.danger.copy(alpha = 0.4f)
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = Space.xxs, horizontal = Space.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Rounded.DeleteOutline,
            contentDescription = "删除作品",
            tint = tint,
            modifier = Modifier.size(19.dp)
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = if (enabled) "删除" else "删除中",
            color = tint,
            fontSize = FontSize.caption,
            fontWeight = FontWeight.Medium
        )
    }
}

