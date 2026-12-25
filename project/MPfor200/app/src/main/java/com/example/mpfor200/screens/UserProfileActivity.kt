package com.example.mpfor200.screens

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.mpfor200.ui.effects.MosaicImage
import coil.compose.AsyncImage
import com.example.mpfor200.server.ApiClient
import com.example.mpfor200.server.PostItem
import com.example.mpfor200.server.PublicUserOverview
import com.example.mpfor200.tools.UserManager
import com.example.mpfor200.ui.components.AppTopBar
import com.example.mpfor200.ui.components.EmptyState
import com.example.mpfor200.ui.components.ErrorState
import com.example.mpfor200.ui.components.FeedSkeleton
import com.example.mpfor200.ui.components.TopBarTextButton
import com.example.mpfor200.ui.glass.AmbientStyle
import com.example.mpfor200.ui.glass.DynamicAmbientBackground
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.FontSize
import com.example.mpfor200.ui.theme.LineHeight
import com.example.mpfor200.ui.theme.NegativeSpaceTheme
import com.example.mpfor200.ui.theme.Radius
import com.example.mpfor200.ui.theme.Space
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 他人主页。
 *
 * 【为什么必须补】
 * 改造前，点作者头像没有任何跳转 —— 看到喜欢的人只能关注，
 * 看不到他/她还拍过什么。社交产品的核心是"顺着人找到内容"，
 * 这条路径断了，"关注"这个动作也就没什么价值。
 */
class UserProfileActivity : com.example.mpfor200.ui.transition.TransitionActivity() {

    companion object {
        const val EXTRA_USER_ID = "extra_user_id"
        const val EXTRA_USER_NAME = "extra_user_name"

        fun intent(context: android.content.Context, userId: Long, username: String = ""): Intent =
            Intent(context, UserProfileActivity::class.java).apply {
                putExtra(EXTRA_USER_ID, userId)
                putExtra(EXTRA_USER_NAME, username)
            }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val userId = intent.getLongExtra(EXTRA_USER_ID, 0L)
        val username = intent.getStringExtra(EXTRA_USER_NAME).orEmpty()
        if (userId <= 0L) {
            finish()
            return
        }
        setContent {
            NegativeSpaceTheme {
                UserProfileScreen(
                    userId = userId,
                    initialName = username,
                    onBack = { finish() },
                    onOpenPost = { postId ->
                        startActivity(
                            Intent(this, FeedPostDetailActivity::class.java).apply {
                                putExtra(FeedPostDetailActivity.EXTRA_POST_ID, postId.toInt())
                            }
                        )
                    }
                )
            }
        }
    }
}

@Composable
fun UserProfileScreen(
    userId: Long,
    initialName: String,
    onBack: () -> Unit,
    onOpenPost: (Long) -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var overview by remember { mutableStateOf<PublicUserOverview?>(null) }
    var posts by remember { mutableStateOf<List<PostItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var followBusy by remember { mutableStateOf(false) }

    suspend fun load() {
        loading = true
        loadError = null
        try {
            val data = withContext(Dispatchers.IO) {
                val ov = ApiClient.api.getUserOverview(userId)
                val list = ApiClient.api.getUserPostsById(userId)
                ov to list
            }
            overview = data.first
            posts = data.second
        } catch (e: Exception) {
            loadError = e.message ?: "网络异常"
        } finally {
            loading = false
        }
    }

    LaunchedEffect(userId) { load() }

    Box(Modifier.fillMaxSize()) {
        DynamicAmbientBackground(
            style = AmbientStyle.Page,
            modifier = Modifier.fillMaxSize()
        )
        Column(Modifier.fillMaxSize()) {
        AppTopBar(
            title = overview?.user?.username ?: initialName.ifBlank { "主页" },
            subtitle = overview?.user?.account_id.orEmpty(),
            onBack = onBack,
            actions = {
                val ov = overview
                if (ov != null && !ov.isSelf) {
                    TopBarTextButton(
                        text = when {
                            followBusy -> "…"
                            ov.followed -> "已关注"
                            else -> "关注"
                        },
                        highlight = !ov.followed,
                        enabled = !followBusy && UserManager.isLoggedIn,
                        onClick = {
                            if (!UserManager.isLoggedIn) return@TopBarTextButton
                            followBusy = true
                            scope.launch {
                                try {
                                    val res = withContext(Dispatchers.IO) {
                                        ApiClient.api.toggleFollow(userId = userId)
                                    }
                                    overview = ov.copy(
                                        followed = res.followed,
                                        stats = ov.stats.copy(
                                            followers = (ov.stats.followers +
                                                    if (res.followed) 1 else -1).coerceAtLeast(0)
                                        )
                                    )
                                } catch (_: Exception) {
                                } finally {
                                    followBusy = false
                                }
                            }
                        }
                    )
                }
            }
        )

        when {
            loading -> FeedSkeleton(rows = 2)
            loadError != null -> ErrorState(
                message = loadError.orEmpty(),
                onRetry = { scope.launch { load() } }
            )

            else -> {
                val ov = overview
                if (ov != null) {
                    HeaderBlock(ov)
                }
                if (posts.isEmpty()) {
                    EmptyState(
                        title = "还没有作品",
                        subtitle = "关注一下，等他/她发第一张照片",
                        icon = Icons.Rounded.PhotoLibrary
                    )
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(
                            start = Space.xs,
                            end = Space.xs,
                            top = Space.s,
                            bottom = Space.bottomSafe
                        ),
                        horizontalArrangement = Arrangement.spacedBy(Space.xs),
                        verticalArrangement = Arrangement.spacedBy(Space.xs)
                    ) {
                        items(items = posts, key = { it.id }) { post ->
                            Box(
                                Modifier
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(Radius.s))
                                    .background(AppColor.placeholder)
                                    .clickable { onOpenPost(post.id) }
                            ) {
                                MosaicImage(
                                    model = ApiClient.resolveImageUrl(
                                        post.thumbnail_url.ifBlank { post.image_url }
                                    ),
                                    contentDescription = post.description.ifBlank { "作品" },
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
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
private fun HeaderBlock(ov: PublicUserOverview) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.l, vertical = Space.m)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(58.dp)
                    .clip(CircleShape)
                    .background(AppColor.surface)
                    .border(0.8.dp, AppColor.stroke, CircleShape)
            ) {
                AsyncImage(
                    model = ApiClient.resolveImageUrl(ov.user.avatar_url),
                    contentDescription = ov.user.username,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().clip(CircleShape)
                )
            }
            Spacer(Modifier.width(Space.l))
            Column(Modifier.weight(1f)) {
                Text(
                    text = ov.user.username,
                    color = AppColor.textPrimary,
                    fontSize = FontSize.title,
                    fontWeight = FontWeight.SemiBold
                )
                if (ov.user.bio.isNotBlank()) {
                    Spacer(Modifier.height(Space.xxs))
                    Text(
                        text = ov.user.bio,
                        color = AppColor.textMuted,
                        fontSize = FontSize.body,
                        lineHeight = LineHeight.body,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (ov.user.location.isNotBlank()) {
                    Spacer(Modifier.height(Space.xxs))
                    Text(
                        text = ov.user.location,
                        color = AppColor.textDisabled,
                        fontSize = FontSize.caption
                    )
                }
            }
        }

        Spacer(Modifier.height(Space.l))

        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(Radius.m))
                .background(AppColor.surface)
                .padding(vertical = Space.m),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StatCell("作品", ov.stats.posts, Modifier.weight(1f))
            StatCell("获赞", ov.stats.totalLikes, Modifier.weight(1f))
            StatCell("关注", ov.stats.following, Modifier.weight(1f))
            StatCell("粉丝", ov.stats.followers, Modifier.weight(1f))
        }
    }
}

@Composable
private fun StatCell(label: String, value: Int, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = if (value >= 10000) "${value / 10000}w" else value.toString(),
            color = AppColor.textPrimary,
            fontSize = FontSize.bodyLarge,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(Space.xxs))
        Text(text = label, color = AppColor.textDisabled, fontSize = FontSize.caption)
    }
}
