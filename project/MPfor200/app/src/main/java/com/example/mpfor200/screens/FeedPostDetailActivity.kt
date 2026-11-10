package com.example.mpfor200.screens

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.mpfor200.server.ApiClient
import com.example.mpfor200.server.CommentItem
import com.example.mpfor200.server.CommentRequest
import com.example.mpfor200.server.PostCreateRequest
import com.example.mpfor200.server.PostItem
import com.example.mpfor200.tools.UserManager
import com.example.mpfor200.ui.theme.NegativeSpaceTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class FeedPostDetailActivity : ComponentActivity() {
    companion object {
        const val EXTRA_POST_ID = "extra_post_id"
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
                FeedPostDetail(
                    postId = postId.toLong(),
                    onBack = { finish() }
                )
            }
        }
    }
}

@Composable
internal fun FeedPostDetail(postId: Long, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var post by remember { mutableStateOf<PostItem?>(null) }
    var loading by remember { mutableStateOf(true) }
    var opening by remember { mutableStateOf(true) }
    val detailScale by animateFloatAsState(
        targetValue = if (opening) 1f else 0.96f,
        animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
        label = "detail_scale"
    )
    LaunchedEffect(Unit) { opening = true }
    val scrollState = rememberLazyListState()
    // item索引：0=图片轮播，1=标题正文，2=分割线，3=评论区
    val commentsStartIndex = 3
    val topBarBgAlpha = if (scrollState.firstVisibleItemIndex >= commentsStartIndex) 1f else 0f
    val animatedTopAlpha by animateFloatAsState(
        targetValue = topBarBgAlpha,
        animationSpec = tween(220),
        label = "top_bar_bg"
    )
    // ========== 点赞、收藏、关注状态 ==========
    var isLiked by remember { mutableStateOf(false) }
    var isBookmarked by remember { mutableStateOf(false) }
    var isFollowed by remember { mutableStateOf(false) }
    var showEditDialog by remember { mutableStateOf(false) }
    var likeCount by remember { mutableStateOf(0) }

    // ✅【关键修复】输入状态提升到上层Composable，不会因为底部栏重组丢失文字
    var commentText by remember { mutableStateOf("") }

    // 真实评论列表
    var commentList by remember { mutableStateOf(listOf<CommentItem>()) }

    // 加载帖子与评论
    LaunchedEffect(postId) {
        loading = true
        try {
            val loadedPost = withContext(Dispatchers.IO) { ApiClient.api.getPost(postId) }
            post = loadedPost
            isLiked = loadedPost.liked
            isBookmarked = loadedPost.favorited
            // 旧实现没有这一行：isFollowed 恒为 false，
            // 已关注的作者再点进来按钮还显示「关注」，点一下反而是取消关注。
            isFollowed = loadedPost.followed
            likeCount = loadedPost.like_count
            commentList = withContext(Dispatchers.IO) { ApiClient.api.getComments(postId) }
        } catch (e: Exception) {
            Toast.makeText(context, "加载失败：${e.message}", Toast.LENGTH_SHORT).show()
            onBack()
        } finally {
            loading = false
        }
    }

    val currentPost = post
    if (loading || currentPost == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF050505)),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(color = Color.White.copy(alpha = 0.6f))
        }
        return
    }

    val titleText = currentPost.description.ifBlank { currentPost.ai_caption }
    val contentText = if (currentPost.description.isBlank()) "" else currentPost.ai_caption

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF050505))
            .graphicsLayer {
                scaleX = detailScale
                scaleY = detailScale
            }
    ) {
        LazyColumn(
            state = scrollState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 102.dp, bottom = 96.dp)
        ) {
            item { PhotoCarousel(post = currentPost) }
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 20.dp)
                ) {
                    Text(
                        text = titleText,
                        color = Color.White,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Medium,
                        lineHeight = 32.sp
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = contentText,
                        color = Color.White.copy(alpha = 0.68f),
                        fontSize = 15.sp,
                        lineHeight = 25.sp
                    )
                    Spacer(modifier = Modifier.height(18.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text(text = currentPost.created_at, color = Color.White.copy(alpha = 0.38f), fontSize = 11.sp)
                        Text(text = "${currentPost.view_count} 浏览", color = Color.White.copy(alpha = 0.38f), fontSize = 11.sp)
                    }
                }
            }
            item { DetailDivider() }
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 16.dp)
                ) {
                    Text(text = "评论", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Medium)
                    Spacer(modifier = Modifier.height(18.dp))
                }
            }
            // 动态渲染评论列表
            items(commentList) { comment ->
                DetailComment(username = comment.username, text = comment.content)
            }
            item {
                Spacer(modifier = Modifier.height(24.dp))
            }
        }

        // 顶部用户信息栏：下滑到评论区自动变黑
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = animatedTopAlpha))
                .padding(horizontal = 28.dp, vertical = 52.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(42.dp)) {
                Icon(
                    Icons.Rounded.ArrowBack,
                    contentDescription = "返回",
                    tint = Color.White,
                    modifier = Modifier.size(24.dp)
                )
            }
            Spacer(modifier = Modifier.width(2.dp))
            // 点头像 / 昵称进入作者主页 —— 之前这里没有任何跳转，
            // "关注"了也看不到这个人还拍过什么。
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(24.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        context.startActivity(
                            UserProfileActivity.intent(
                                context,
                                currentPost.user_id,
                                currentPost.username
                            )
                        )
                    }
                    .padding(end = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AsyncImage(
                    model = ApiClient.resolveImageUrl(currentPost.avatar_url),
                    contentDescription = currentPost.username,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(42.dp).clip(CircleShape)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = currentPost.username,
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "查看主页",
                        color = Color.White.copy(alpha = 0.4f),
                        fontSize = 11.sp
                    )
                }
            }
            // 关注按钮：不显示自己（不能关注自己）
            if (UserManager.userId != currentPost.user_id) {
                Text(
                    text = if (isFollowed) "已关注" else "关注",
                    color = if (isFollowed) Color(0xFFAAAAAA) else Color.White,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(
                            if (isFollowed) Color.White.copy(alpha = 0.08f)
                            else Color.White.copy(alpha = 0.12f)
                        )
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            if (!UserManager.isLoggedIn) {
                                Toast.makeText(context, "请先登录后关注", Toast.LENGTH_SHORT).show()
                            } else {
                                scope.launch {
                                    try {
                                        val res = withContext(Dispatchers.IO) {
                                            ApiClient.api.toggleFollow("Bearer ${UserManager.token}", currentPost.user_id)
                                        }
                                        isFollowed = res.followed
                                    } catch (e: retrofit2.HttpException) {
                                        if (e.code() == 401) {
                                            UserManager.logout(context)
                                            Toast.makeText(context, "登录已过期，请重新登录", Toast.LENGTH_SHORT).show()
                                        } else {
                                            Toast.makeText(context, "操作失败：HTTP ${e.code()}", Toast.LENGTH_SHORT).show()
                                        }
                                    } catch (e: Exception) {
                                        Toast.makeText(context, "网络错误，请检查网络连接", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                    }
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
            // 编辑按钮：仅自己的作品显示
            if (UserManager.isLoggedIn && UserManager.userId == currentPost.user_id) {
                IconButton(
                    onClick = { showEditDialog = true },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        Icons.Rounded.Edit,
                        contentDescription = "编辑",
                        tint = Color.White.copy(alpha = 0.7f),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        // 底部输入栏 + 点赞收藏
        DetailBottomBar(
            inputText = commentText,
            onInputTextChange = { commentText = it },
            isLiked = isLiked,
            isBookmarked = isBookmarked,
            likeCount = likeCount,
            onLikeClick = {
                if (!UserManager.isLoggedIn) {
                    Toast.makeText(context, "请先登录后点赞", Toast.LENGTH_SHORT).show()
                } else {
                    scope.launch {
                        try {
                            val res = withContext(Dispatchers.IO) {
                                ApiClient.api.toggleLike("Bearer ${UserManager.token}", postId)
                            }
                            isLiked = res.liked
                            likeCount = res.like_count
                        } catch (e: retrofit2.HttpException) {
                            if (e.code() == 401) {
                                UserManager.logout(context)
                                Toast.makeText(context, "登录已过期，请重新登录", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(context, "操作失败：HTTP ${e.code()}", Toast.LENGTH_SHORT).show()
                            }
                        } catch (e: Exception) {
                            Toast.makeText(context, "网络错误，请检查网络连接", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            },
            onBookmarkClick = {
                if (!UserManager.isLoggedIn) {
                    Toast.makeText(context, "请先登录后收藏", Toast.LENGTH_SHORT).show()
                } else {
                    scope.launch {
                        try {
                            val res = withContext(Dispatchers.IO) {
                                ApiClient.api.toggleFavorite("Bearer ${UserManager.token}", postId)
                            }
                            isBookmarked = res.favorited
                        } catch (e: retrofit2.HttpException) {
                            if (e.code() == 401) {
                                UserManager.logout(context)
                                Toast.makeText(context, "登录已过期，请重新登录", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(context, "操作失败：HTTP ${e.code()}", Toast.LENGTH_SHORT).show()
                            }
                        } catch (e: Exception) {
                            Toast.makeText(context, "网络错误，请检查网络连接", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            },
            onSendComment = { inputText ->
                if (!UserManager.isLoggedIn) {
                    Toast.makeText(context, "请先登录后评论", Toast.LENGTH_SHORT).show()
                    commentText = ""
                } else {
                    scope.launch {
                        try {
                            val newComment = withContext(Dispatchers.IO) {
                                ApiClient.api.postComment(
                                    "Bearer ${UserManager.token}",
                                    postId,
                                    CommentRequest(content = inputText)
                                )
                            }
                            // 发送评论，追加到列表头部
                            commentList = listOf(newComment) + commentList
                            // 发送后清空上层状态
                            commentText = ""
                        } catch (e: retrofit2.HttpException) {
                            if (e.code() == 401) {
                                UserManager.logout(context)
                                Toast.makeText(context, "登录已过期，请重新登录", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(context, "评论发送失败：HTTP ${e.code()}", Toast.LENGTH_SHORT).show()
                            }
                        } catch (e: Exception) {
                            Toast.makeText(context, "网络错误，请检查网络连接", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            },
            modifier = Modifier.align(Alignment.BottomCenter)
        )

        // 编辑作品弹窗
        if (showEditDialog) {
            EditPostDialog(
                initDesc = currentPost.description,
                initLocation = currentPost.location_name,
                initStyle = currentPost.style,
                onConfirm = { desc, loc, style ->
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) {
                                ApiClient.api.updatePost(
                                    "Bearer ${UserManager.token}",
                                    postId,
                                    PostCreateRequest(
                                        image_url = currentPost.image_url,
                                        location_name = loc,
                                        description = desc,
                                        latitude = currentPost.latitude,
                                        longitude = currentPost.longitude,
                                        aperture = currentPost.aperture,
                                        shutter_speed = currentPost.shutter_speed,
                                        iso = currentPost.iso,
                                        focal_length = currentPost.focal_length,
                                        style = style
                                    )
                                )
                            }
                            Toast.makeText(context, "作品已更新", Toast.LENGTH_SHORT).show()
                            showEditDialog = false
                            // 刷新详情
                            onBack()
                        } catch (e: Exception) {
                            Toast.makeText(context, "编辑失败：${e.message}", Toast.LENGTH_SHORT).show()
                        }
                    }
                },
                onDismiss = { showEditDialog = false }
            )
        }
    }
}

@Composable
private fun DetailBottomBar(
    inputText: String,
    onInputTextChange: (String) -> Unit,
    isLiked: Boolean,
    isBookmarked: Boolean,
    likeCount: Int,
    onLikeClick: () -> Unit,
    onBookmarkClick: () -> Unit,
    onSendComment: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(Color(0xFF050505))
            .navigationBarsPadding()
            .height(72.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 左侧：评论输入框
        TextField(
            value = inputText,
            onValueChange = onInputTextChange,
            modifier = Modifier
                .weight(1f)
                .wrapContentHeight(), // ✅移除固定height，解决文字被裁剪看不见
            placeholder = {
                Text(
                    text = "输入评论",
                    color = Color.White.copy(alpha = 0.4f),
                    fontSize = 13.sp
                )
            },
            textStyle = TextStyle(
                color = Color.White,
                fontSize = 14.sp
            ),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.White.copy(alpha = 0.08f),
                unfocusedContainerColor = Color.White.copy(alpha = 0.06f),
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                cursorColor = Color.White
            ),
            shape = RoundedCornerShape(22.dp),
            singleLine = true
        )

        // 发送按钮
        IconButton(
            onClick = {
                val trimText = inputText.trim()
                if (trimText.isNotEmpty()) {
                    onSendComment(trimText)
                }
            },
            enabled = inputText.trim().isNotEmpty(),
            modifier = Modifier.size(40.dp)
        ) {
            Icon(
                Icons.Rounded.Send,
                contentDescription = "发送",
                tint = if (inputText.trim().isNotEmpty()) Color.White else Color.White.copy(alpha = 0.25f),
                modifier = Modifier.size(20.dp)
            )
        }

        // 点赞
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            IconButton(
                onClick = onLikeClick,
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    imageVector = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = "点赞",
                    tint = if (isLiked) Color(0xFFFF4D6D) else Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }
            Text(
                text = "$likeCount",
                color = Color.White.copy(alpha = 0.5f),
                fontSize = 10.sp
            )
        }

        // 收藏
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            IconButton(
                onClick = onBookmarkClick,
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    imageVector = if (isBookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                    contentDescription = "收藏",
                    tint = if (isBookmarked) Color(0xFFFFD048) else Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
private fun PhotoCarousel(post: PostItem) {
    val photos = listOf(post.image_url, post.processed_url, post.thumbnail_url)
        .filter { it.isNotBlank() }
        .ifEmpty { listOf(post.image_url) }
    var currentPage by remember { mutableIntStateOf(0) }
    Box(modifier = Modifier.fillMaxWidth().height(430.dp)) {
        AsyncImage(
            model = ApiClient.resolveImageUrl(photos[currentPage]),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        Row(
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            photos.forEachIndexed { index, _ ->
                Box(
                    modifier = Modifier
                        .size(width = if (index == currentPage) 18.dp else 5.dp, height = 5.dp)
                        .clip(CircleShape)
                        .background(if (index == currentPage) Color.White else Color.White.copy(alpha = 0.35f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { currentPage = index }
                )
            }
        }
    }
}

@Composable
private fun DetailComment(username: String, text: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 9.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(modifier = Modifier.size(30.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f)))
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = username, color = Color.White.copy(alpha = 0.72f), fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Spacer(modifier = Modifier.height(3.dp))
            Text(text = text, color = Color.White.copy(alpha = 0.58f), fontSize = 13.sp, lineHeight = 19.sp)
        }
    }
}

@Composable
private fun DetailDivider() {
    Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.07f)))
}

@Composable
private fun EditPostDialog(
    initDesc: String,
    initLocation: String,
    initStyle: String,
    onConfirm: (String, String, String) -> Unit,
    onDismiss: () -> Unit
) {
    var desc by remember { mutableStateOf(initDesc) }
    var location by remember { mutableStateOf(initLocation) }
    var style by remember { mutableStateOf(initStyle) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF1A1A1A),
        title = { Text("编辑作品", color = Color.White, fontSize = 17.sp) },
        text = {
            Column {
                Text("描述 / 文案", color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = desc, onValueChange = { desc = it },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                        focusedBorderColor = Color(0xFF00D2FC), unfocusedBorderColor = Color.White.copy(alpha = 0.2f),
                        cursorColor = Color(0xFF00D2FC)
                    ), modifier = Modifier.fillMaxWidth(), minLines = 2
                )
                Spacer(Modifier.height(12.dp))
                Text("拍摄地点", color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = location, onValueChange = { location = it },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                        focusedBorderColor = Color(0xFF00D2FC), unfocusedBorderColor = Color.White.copy(alpha = 0.2f),
                        cursorColor = Color(0xFF00D2FC)
                    ), modifier = Modifier.fillMaxWidth(), singleLine = true
                )
                Spacer(Modifier.height(12.dp))
                Text("风格", color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = style, onValueChange = { style = it },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                        focusedBorderColor = Color(0xFF00D2FC), unfocusedBorderColor = Color.White.copy(alpha = 0.2f),
                        cursorColor = Color(0xFF00D2FC)
                    ), modifier = Modifier.fillMaxWidth(), singleLine = true
                )
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(desc, location, style) }) { Text("保存", color = Color(0xFF00D2FC)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消", color = Color.White.copy(alpha = 0.6f)) } }
    )
}
