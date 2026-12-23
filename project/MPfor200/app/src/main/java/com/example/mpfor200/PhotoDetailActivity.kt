package com.example.mpfor200

import com.example.mpfor200.ui.theme.AppColor

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mpfor200.server.ApiClient
import com.example.mpfor200.server.CommentItem
import com.example.mpfor200.server.CommentRequest
import com.example.mpfor200.tools.FavoriteManager
import com.example.mpfor200.tools.FollowManager
import com.example.mpfor200.tools.LikeManager
import com.example.mpfor200.tools.UserManager
import com.example.mpfor200.ui.theme.NegativeSpaceTheme

import kotlin.random.Random
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val DBg: Color @Composable get() = AppColor.background
private val DSurface: Color @Composable get() = AppColor.backgroundElevated
private val DSurface2: Color @Composable get() = AppColor.surfaceRaised
private val DBorder: Color @Composable get() = AppColor.stroke
private val DMuted: Color @Composable get() = AppColor.textMuted
private val DLight: Color @Composable get() = AppColor.textSecondary
private val DBright: Color @Composable get() = AppColor.textPrimary
private val DWhite: Color @Composable get() = AppColor.textPrimary
class PhotoDetailActivity : com.example.mpfor200.ui.transition.TransitionActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val postId   = intent.getLongExtra("postId", 0)
        val userId   = intent.getLongExtra("userId", 0)
        val num      = intent.getIntExtra("num", 1)
        val user     = intent.getStringExtra("user") ?: "匿名"
        val location = intent.getStringExtra("location") ?: "未知"
        val desc     = intent.getStringExtra("desc") ?: ""
        val aperture = intent.getStringExtra("aperture") ?: "ƒ/2.0"
        val shutter  = intent.getStringExtra("shutter") ?: "1/500"
        val iso      = intent.getIntExtra("iso", 200)
        val focal    = intent.getStringExtra("focal") ?: "50mm"
        val style    = intent.getStringExtra("style") ?: "通透自然"
        val likes    = intent.getIntExtra("likes", 0)
        val comments = intent.getIntExtra("comments", 0)
        val time     = intent.getStringExtra("time") ?: "刚刚"
        val gradR    = intent.getIntExtra("gradR", 0x3A)
        val gradG    = intent.getIntExtra("gradG", 0x3A)
        val gradB    = intent.getIntExtra("gradB", 0x3A)

        setContent {
            NegativeSpaceTheme {
                DetailContent(
                    postId, userId, num, user, location, desc,
                    aperture, shutter, iso, focal,
                    style, likes, comments, time,
                    gradR, gradG, gradB
                ) { finish() }
            }
        }
    }
}

@Composable
private fun DetailContent(
    postId: Long, userId: Long, num: Int, user: String, location: String, desc: String,
    aperture: String, shutter: String, iso: Int, focal: String,
    style: String, likes: Int, comments: Int, time: String,
    gradR: Int, gradG: Int, gradB: Int,
    onBack: () -> Unit
) {
    val coroutineScope = rememberCoroutineScope()
    val loaded = remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(50); loaded.value = true }

    // ---- 全部用 .value ----
    LikeManager.init(postId, likes, false)
    val liked = remember { mutableStateOf(LikeManager.isLiked(postId)) }
    val likeCount = remember { mutableStateOf(LikeManager.getLikeCount(postId)) }
    val followed = remember { mutableStateOf(FollowManager.isFollowed(userId)) }
    val saved = remember { mutableStateOf(FavoriteManager.isFavorited(postId)) }

    // ---- 评论也用 .value ----
    val commentList = remember { mutableStateOf(listOf<CommentItem>()) }
    val commentText = remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        try {
            commentList.value = ApiClient.api.getComments(postId)
        } catch (_: Exception) {}
    }

    // 入场动画
    val alpha by animateFloatAsState(if (loaded.value) 1f else 0f, tween(400, easing = EaseOutCubic))
    val scaleY by animateFloatAsState(
        if (loaded.value) 1f else 0.85f,
        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)
    )
    val scaleX by animateFloatAsState(
        if (loaded.value) 1f else 0.92f,
        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)
    )
    val heartScale by animateFloatAsState(
        if (liked.value) 1f else 0f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessLow)
    )

    Box(
        Modifier.fillMaxSize().background(DBg).statusBarsPadding()
    ) {
        LazyColumn(
            Modifier.fillMaxSize().alpha(alpha).graphicsLayer {
                this.scaleX = scaleX; this.scaleY = scaleY
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)
            }
        ) {
            // ---- 顶部栏 ----
            item {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("←", fontFamily = FontFamily.Serif, fontSize = 22.sp, color = DLight,
                        modifier = Modifier.clickable(remember { MutableInteractionSource() }, null) { onBack() }.padding(end = 16.dp))

                    Box(Modifier.size(36.dp).background(DSurface2, CircleShape), contentAlignment = Alignment.Center) {
                        Text(user.first().toString(), fontFamily = FontFamily.Serif,
                            fontSize = 16.sp, color = DLight, fontWeight = FontWeight.Medium)
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(user, fontFamily = FontFamily.SansSerif, fontSize = 14.sp,
                            color = DWhite, fontWeight = FontWeight.Medium)
                    }

                    // 关注
                    Box(
                        Modifier
                            .background(if (followed.value) DSurface2 else AppColor.accent, RoundedCornerShape(4.dp))
                            .clickable(remember { MutableInteractionSource() }, null) {
                                coroutineScope.launch {
                                    followed.value = FollowManager.toggle(userId)
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            if (followed.value) "已关注" else "关注",
                            fontFamily = FontFamily.Serif, fontSize = 12.sp,
                            color = if (followed.value) DMuted else AppColor.accentOn, letterSpacing = 2.sp
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Text("↗", fontFamily = FontFamily.Serif, fontSize = 18.sp, color = DLight)
                }
            }

            // ---- 照片区 ----
            item {
                val baseColor = Color(0xFF010101 or (gradR.toLong() shl 16) or (gradG.toLong() shl 8) or gradB.toLong())
                Box(Modifier.fillMaxWidth().height(360.dp)) {
                    Canvas(Modifier.fillMaxSize()) {
                        drawRect(Brush.verticalGradient(listOf(baseColor, baseColor.copy(0.5f), Color(0xFF0A0A0A))))
                        drawCircle(Brush.radialGradient(listOf(Color.White.copy(0.06f), Color.Transparent),
                            Offset(size.width * 0.7f, size.height * 0.25f), 200f),
                            radius = 200f, center = Offset(size.width * 0.7f, size.height * 0.25f))
                        drawRect(Color.White.copy(0.01f), Offset(0f, size.height * 0.58f), Size(size.width, 1f))
                    }
                    Canvas(Modifier.fillMaxSize()) {
                        drawRect(Brush.radialGradient(listOf(Color.Transparent, Color.Black.copy(0.6f)),
                            Offset(size.width * 0.5f, size.height * 0.45f), size.width * 0.9f))
                    }
                    Text("No.${String.format("%02d", num)}", fontFamily = FontFamily.Monospace, fontSize = 10.sp,
                        color = DLight.copy(0.3f), modifier = Modifier.align(Alignment.TopStart).padding(14.dp))
                    Text(location, fontFamily = FontFamily.Monospace, fontSize = 10.sp,
                        color = DLight.copy(0.3f), modifier = Modifier.align(Alignment.BottomStart).padding(14.dp))
                }
            }

            // ---- 操作栏 ----
            item {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            if (liked.value) "♥" else "♡",
                            fontSize = 20.sp,
                            color = if (liked.value) AppColor.danger else DMuted,
                            modifier = Modifier
                                .clickable(remember { MutableInteractionSource() }, null) {
                                    coroutineScope.launch {
                                        liked.value = LikeManager.toggle(postId)
                                        likeCount.value = LikeManager.getLikeCount(postId)
                                    }
                                }
                                .graphicsLayer { this.scaleX = 1f + heartScale * 0.3f; this.scaleY = 1f + heartScale * 0.3f }
                        )
                        Text("${likeCount.value}", fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = DMuted)
                    }

                    Spacer(Modifier.width(24.dp))

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("◎", fontSize = 18.sp, color = DMuted)
                        Text("${commentList.value.size}", fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = DMuted)
                    }

                    Spacer(Modifier.width(24.dp))

                    Text(
                        if (saved.value) "★" else "☆",
                        fontSize = 20.sp,
                        color = if (saved.value) AppColor.accent else DMuted,
                        modifier = Modifier.clickable(remember { MutableInteractionSource() }, null) {
                            coroutineScope.launch {
                                saved.value = FavoriteManager.toggle(postId)
                            }
                        }
                    )
                }
            }

            // ---- 配文 ----
            item {
                Column(Modifier.padding(horizontal = 20.dp)) {
                    Text(desc, fontFamily = FontFamily.Serif, fontSize = 16.sp,
                        color = DWhite, letterSpacing = 1.sp, lineHeight = 24.sp)
                    Spacer(Modifier.height(8.dp))
                    Text(time, fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = DMuted)
                    Spacer(Modifier.height(16.dp))
                    Box(Modifier.fillMaxWidth(0.15f).height(0.5.dp).background(DBorder))
                    Spacer(Modifier.height(16.dp))

                    Row(Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            DetailParam("EXPOSURE", aperture)
                            Spacer(Modifier.height(12.dp))
                            DetailParam("ISO", "$iso")
                        }
                        Column(Modifier.weight(1f)) {
                            DetailParam("SHUTTER", shutter)
                            Spacer(Modifier.height(12.dp))
                            DetailParam("FOCAL", focal)
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(5.dp).background(DLight, CircleShape))
                        Spacer(Modifier.width(8.dp))
                        Text(style, fontFamily = FontFamily.SansSerif, fontSize = 12.sp,
                            color = DLight, letterSpacing = 2.sp)
                    }
                }
            }

            // ---- 评论输入框 ----
            item {
                Spacer(Modifier.height(16.dp))
                Box(Modifier.fillMaxWidth().height(0.5.dp).background(DBorder.copy(0.5f)))
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier.size(32.dp).background(DSurface2, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            if (UserManager.username.isNotEmpty()) UserManager.username.first().toString() else "?",
                            fontFamily = FontFamily.Serif, fontSize = 13.sp, color = DLight
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    TextField(
                        value = commentText.value,
                        onValueChange = { commentText.value = it },
                        placeholder = { Text("说点什么...", fontSize = 13.sp, color = DMuted) },
                        modifier = Modifier.weight(1f),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = DSurface2,
                            unfocusedContainerColor = DSurface2,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                            cursorColor = DLight,
                            focusedTextColor = DWhite,
                            unfocusedTextColor = DLight
                        ),
                        singleLine = true,
                        textStyle = androidx.compose.ui.text.TextStyle(
                            fontFamily = FontFamily.SansSerif, fontSize = 13.sp
                        )
                    )
                    Spacer(Modifier.width(8.dp))
                    Box(
                        Modifier
                            .background(if (commentText.value.isNotBlank()) AppColor.accent else DSurface2, RoundedCornerShape(4.dp))
                            .clickable(remember { MutableInteractionSource() }, null) {
                                if (commentText.value.isNotBlank() && UserManager.token.isNotEmpty()) {
                                    coroutineScope.launch {
                                        try {
                                            val newComment = ApiClient.api.postComment(
                                                "Bearer ${UserManager.token}",
                                                postId,
                                                CommentRequest(commentText.value)
                                            )
                                            commentList.value = listOf(newComment) + commentList.value
                                            commentText.value = ""
                                        } catch (_: Exception) {}
                                    }
                                }
                            }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("发送", fontFamily = FontFamily.Serif, fontSize = 12.sp,
                            color = if (commentText.value.isNotBlank()) AppColor.accentOn else DMuted, letterSpacing = 1.sp)
                    }
                }
                Box(Modifier.fillMaxWidth().height(0.5.dp).background(DBorder.copy(0.3f)))
            }

            // ---- 评论标题 ----
            item {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("评 论", fontFamily = FontFamily.Serif, fontSize = 14.sp,
                        color = DWhite, letterSpacing = 3.sp)
                    Text("${commentList.value.size}", fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = DMuted)
                }
                Box(Modifier.fillMaxWidth().height(0.5.dp).background(DBorder.copy(0.3f)))
            }

            // ---- 评论列表 ----
            items(commentList.value) { comment ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                    Box(Modifier.size(32.dp).background(DSurface2, CircleShape), contentAlignment = Alignment.Center) {
                        Text(
                            if (comment.username.isNotEmpty()) comment.username.first().toString() else "?",
                            fontFamily = FontFamily.Serif, fontSize = 13.sp, color = DLight
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(comment.username, fontFamily = FontFamily.SansSerif, fontSize = 12.sp,
                                color = DBright, fontWeight = FontWeight.Medium)
                            Text(comment.created_at.take(16), fontFamily = FontFamily.Monospace, fontSize = 9.sp, color = DMuted)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(comment.content, fontFamily = FontFamily.SansSerif, fontSize = 13.sp,
                            color = DLight, lineHeight = 20.sp)
                    }
                }
                Box(Modifier.fillMaxWidth().height(0.5.dp).background(DBorder.copy(0.15f)))
            }

            // 底部留白
            item { Spacer(Modifier.height(120.dp)) }
        }
        DetailGrain()
    }
}

@Composable
private fun DetailParam(label: String, value: String) {
    Column {
        Text(label, fontFamily = FontFamily.Monospace, fontSize = 9.sp, color = DMuted, letterSpacing = 1.5.sp)
        Spacer(Modifier.height(3.dp))
        Text(value, fontFamily = FontFamily.Monospace, fontSize = 15.sp, color = DBright, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun DetailGrain() {
    val d = remember { List(500) { Triple(Random.nextFloat(), Random.nextFloat(), Random.nextFloat() * 1.2f + 0.3f) } }
    Canvas(Modifier.fillMaxSize()) {
        d.forEach { (x, y, r) -> drawCircle(Color.White.copy(0.012f), r, Offset(x * size.width, y * size.height)) }
    }
}