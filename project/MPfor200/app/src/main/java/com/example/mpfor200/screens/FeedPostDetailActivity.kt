package com.example.mpfor200.screens

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import com.example.mpfor200.screens.postdetail.DetailPhase
import com.example.mpfor200.screens.postdetail.PostDetailActions
import com.example.mpfor200.screens.postdetail.PostDetailScreen
import com.example.mpfor200.screens.postdetail.PostDetailState
import com.example.mpfor200.screens.postdetail.PostEditSheet
import com.example.mpfor200.server.ApiClient
import com.example.mpfor200.server.CommentItem
import com.example.mpfor200.server.CommentRequest
import com.example.mpfor200.server.PostCreateRequest
import com.example.mpfor200.server.PostItem
import com.example.mpfor200.tools.UserManager
import com.example.mpfor200.ui.theme.Ease
import com.example.mpfor200.ui.theme.NegativeSpaceTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import retrofit2.HttpException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * 帖子详情。
 *
 * 这一层只做三件事：拿数据、改状态、把状态交给 [PostDetailScreen]。
 * 版面、配色、玻璃全在 UI 层，所以详情页可以按帖子"一帖一版"，
 * 而网络逻辑仍然只有一份。
 */
class FeedPostDetailActivity : com.example.mpfor200.ui.transition.TransitionActivity() {

    companion object {
        const val EXTRA_POST_ID = "extra_post_id"

        /** 统一入口：任何页面跳详情都走这里，避免各写一份 putExtra */
        fun intent(context: android.content.Context, postId: Int): android.content.Intent =
            android.content.Intent(context, FeedPostDetailActivity::class.java)
                .putExtra(EXTRA_POST_ID, postId)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val postId = intent.getIntExtra(EXTRA_POST_ID, -1)
        if (postId <= 0) {
            finish()
            return
        }
        setContent {
            NegativeSpaceTheme {
                PostDetailHost(postId = postId.toLong(), onBack = { finish() })
            }
        }
    }
}

@Composable
internal fun PostDetailHost(postId: Long, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var post by remember { mutableStateOf<PostItem?>(null) }
    var comments by remember { mutableStateOf(listOf<CommentItem>()) }
    var phase by remember { mutableStateOf(DetailPhase.LOADING) }
    var error by remember { mutableStateOf<String?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    var loadingComments by remember { mutableStateOf(false) }
    var sendingComment by remember { mutableStateOf(false) }
    var savingEdit by remember { mutableStateOf(false) }
    var ascending by rememberSaveable { mutableStateOf(false) }
    var draft by rememberSaveable { mutableStateOf("") }
    var showEdit by remember { mutableStateOf(false) }

    fun messageOf(e: Throwable): String = when (e) {
        is HttpException -> if (e.code() == 401) {
            UserManager.logout(context)
            "登录已过期，请重新登录"
        } else {
            "服务返回 HTTP ${e.code()}"
        }

        is UnknownHostException, is ConnectException, is SocketTimeoutException ->
            "网络连不上，请检查网络或后端服务"

        else -> e.message ?: "未知错误"
    }

    fun toast(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    /** 拉帖子 + 评论。评论失败不影响正文——正文先看到比什么都重要。 */
    fun reload(refresh: Boolean = false) {
        scope.launch {
            if (refresh) refreshing = true else if (post == null) phase = DetailPhase.LOADING
            try {
                val loaded = withContext(Dispatchers.IO) { ApiClient.api.getPost(postId) }
                post = loaded
                error = null
                phase = DetailPhase.READY
                loadingComments = true
                comments = runCatching {
                    withContext(Dispatchers.IO) { ApiClient.api.getComments(postId) }
                }.getOrDefault(comments)
            } catch (e: Exception) {
                if (post == null) {
                    phase = DetailPhase.ERROR
                    error = messageOf(e)
                } else {
                    toast(messageOf(e))
                }
            } finally {
                loadingComments = false
                refreshing = false
            }
        }
    }

    LaunchedEffect(postId) { reload() }

    fun requireLogin(action: String): Boolean {
        if (!UserManager.isLoggedIn) {
            toast("请先登录后$action")
            return false
        }
        return true
    }

    val actions = PostDetailActions(
        onBack = onBack,
        onRefresh = { reload(refresh = true) },
        onRetry = {
            post = null
            phase = DetailPhase.LOADING
            reload()
        },
        onLike = {
            val current = post
            if (current != null && requireLogin("点赞")) {
                // 先本地翻转，再等服务端确认；失败回滚，点一下不会没反应
                val target = !current.liked
                post = current.copy(
                    liked = target,
                    like_count = (current.like_count + if (target) 1 else -1).coerceAtLeast(0)
                )
                scope.launch {
                    try {
                        val res = withContext(Dispatchers.IO) {
                            ApiClient.api.toggleLike("Bearer ${UserManager.token}", postId)
                        }
                        post = post?.copy(liked = res.liked, like_count = res.like_count)
                        // 广播给列表卡片，避免出现「详情是 1、列表还是 0」
                        com.example.mpfor200.tools.PostInteractions.likeChanged(
                            postId, res.liked, res.like_count
                        )
                    } catch (e: Exception) {
                        post = current
                        toast(messageOf(e))
                    }
                }
            }
        },
        onBookmark = {
            val current = post
            if (current != null && requireLogin("收藏")) {
                val target = !current.favorited
                post = current.copy(
                    favorited = target,
                    favorite_count = (current.favorite_count + if (target) 1 else -1).coerceAtLeast(0)
                )
                scope.launch {
                    try {
                        val res = withContext(Dispatchers.IO) {
                            ApiClient.api.toggleFavorite("Bearer ${UserManager.token}", postId)
                        }
                        post = post?.copy(favorited = res.favorited, favorite_count = res.favorite_count)
                        com.example.mpfor200.tools.PostInteractions.favoriteChanged(
                            postId, res.favorited, res.favorite_count
                        )
                    } catch (e: Exception) {
                        post = current
                        toast(messageOf(e))
                    }
                }
            }
        },
        onFollow = {
            val current = post
            if (current != null && requireLogin("关注")) {
                val target = !current.followed
                post = current.copy(followed = target)
                scope.launch {
                    try {
                        val res = withContext(Dispatchers.IO) {
                            ApiClient.api.toggleFollow("Bearer ${UserManager.token}", current.user_id)
                        }
                        post = post?.copy(followed = res.followed)
                    } catch (e: Exception) {
                        post = current
                        toast(messageOf(e))
                    }
                }
            }
        },
        onSendComment = { text ->
            if (text.isNotBlank() && !sendingComment && requireLogin("评论")) {
                sendingComment = true
                scope.launch {
                    try {
                        val created = withContext(Dispatchers.IO) {
                            ApiClient.api.postComment(
                                "Bearer ${UserManager.token}",
                                postId,
                                CommentRequest(content = text)
                            )
                        }
                        comments = listOf(created) + comments
                        val newCount = (post?.comment_count ?: 0) + 1
                        post = post?.copy(comment_count = newCount)
                        draft = ""
                        // 列表卡片的评论数同步刷新
                        com.example.mpfor200.tools.PostInteractions.commentAdded(postId, newCount)
                    } catch (e: Exception) {
                        toast("评论发送失败：${messageOf(e)}")
                    } finally {
                        sendingComment = false
                    }
                }
            }
        },
        onOpenAuthor = {
            post?.let { current ->
                context.startActivity(
                    UserProfileActivity.intent(context, current.user_id, current.username)
                )
            }
        },
        onEdit = { showEdit = true },
        onToggleCommentOrder = { ascending = !ascending }
    )

    // 进场：M3 emphasized 曲线，从 0.97 放大到 1，比旧实现那个从未生效的缩放更"落地"
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    val enterScale by animateFloatAsState(
        targetValue = if (entered) 1f else 0.972f,
        animationSpec = tween(durationMillis = 380, easing = Ease.emphasized),
        label = "detail_enter"
    )

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .graphicsLayer {
                scaleX = enterScale
                scaleY = enterScale
            }
    ) {
        PostDetailScreen(
            post = post,
            comments = comments,
            state = PostDetailState(
                phase = phase,
                error = error,
                refreshing = refreshing,
                sendingComment = sendingComment,
                savingEdit = savingEdit,
                commentsAscending = ascending,
                loadingComments = loadingComments
            ),
            commentDraft = draft,
            onCommentDraftChange = { draft = it },
            actions = actions
        )
    }

    val editing = post
    if (showEdit && editing != null) {
        PostEditSheet(
            initialDescription = editing.description,
            initialLocation = editing.location_name,
            initialStyle = editing.style,
            saving = savingEdit,
            onDismiss = { if (!savingEdit) showEdit = false },
            onSave = { description, location, style ->
                if (!savingEdit) {
                    savingEdit = true
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) {
                                ApiClient.api.updatePost(
                                    "Bearer ${UserManager.token}",
                                    postId,
                                    PostCreateRequest(
                                        image_url = editing.image_url,
                                        location_name = location,
                                        description = description,
                                        latitude = editing.latitude,
                                        longitude = editing.longitude,
                                        aperture = editing.aperture,
                                        shutter_speed = editing.shutter_speed,
                                        iso = editing.iso,
                                        focal_length = editing.focal_length,
                                        style = style
                                    )
                                )
                            }
                            showEdit = false
                            toast("作品已更新")
                            reload()
                        } catch (e: Exception) {
                            toast("编辑失败：${messageOf(e)}")
                        } finally {
                            savingEdit = false
                        }
                    }
                }
            }
        )
    }
}