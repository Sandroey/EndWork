package com.example.mpfor200

import com.example.mpfor200.ui.theme.AppColor

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mpfor200.screens.CreatePostActivity
import com.example.mpfor200.server.ApiClient
import com.example.mpfor200.server.PostItem
import com.example.mpfor200.tools.UserManager
import com.example.mpfor200.ui.theme.NegativeSpaceTheme
import kotlin.random.Random
import kotlinx.coroutines.delay

private val MBg: Color get() = AppColor.background
private val MSurface: Color get() = AppColor.backgroundElevated
private val MSurface2: Color get() = AppColor.surfaceRaised
private val MBorder: Color get() = AppColor.stroke
private val MMuted: Color get() = AppColor.textMuted
private val MLight: Color get() = AppColor.textSecondary
private val MBright: Color get() = AppColor.textPrimary
private val MWhite: Color get() = AppColor.textPrimary
class MyPhotosActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            NegativeSpaceTheme {
                MyPhotosContent { finish() }
            }
        }
    }
}

@Composable
private fun MyPhotosContent(onBack: () -> Unit) {
    val ctx = LocalContext.current
    var myPosts by remember { mutableStateOf(listOf<PostItem>()) }
    var loaded by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        try {
            myPosts = ApiClient.api.getUserPosts("Bearer ${UserManager.token}")
        } catch (_: Exception) {}
        loaded = true
    }

    Box(Modifier.fillMaxSize().background(MBg)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            // 页头
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("←", fontFamily = FontFamily.Serif, fontSize = 22.sp, color = MLight,
                    modifier = Modifier.clickable(remember { MutableInteractionSource() }, null) { onBack() }
                        .padding(end = 20.dp))
                Column {
                    Box(Modifier.width(24.dp).height(1.dp).background(MWhite))
                    Spacer(Modifier.height(10.dp))
                    Text("我 的 照 片", fontFamily = FontFamily.Serif, fontSize = 20.sp,
                        color = MWhite, letterSpacing = 5.sp)
                    Text("${myPosts.size} photos", fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp, color = MMuted)
                }
            }
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(MBorder))

            if (!loaded) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("加载中...", fontFamily = FontFamily.Serif, fontSize = 14.sp, color = MMuted)
                }
            } else if (myPosts.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("还没有发布照片", fontFamily = FontFamily.Serif, fontSize = 18.sp, color = MLight)
                        Spacer(Modifier.height(10.dp))
                        Text("用拍摄功能记录第一张照片", fontFamily = FontFamily.SansSerif,
                            fontSize = 12.sp, color = MMuted)
                        Spacer(Modifier.height(18.dp))
                        // 空态给一条明确的出路，而不是让用户自己找
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFF00D2FC).copy(alpha = 0.16f))
                                .clickable {
                                    ctx.startActivity(
                                        android.content.Intent(ctx, CreatePostActivity::class.java)
                                    )
                                }
                                .padding(horizontal = 22.dp, vertical = 10.dp)
                        ) {
                            Text(
                                "去发布",
                                color = Color(0xFF00D2FC),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    itemsIndexed(myPosts, key = { _, p -> p.id }) { i, post ->
                        MyPhotoCard(post, i, loaded)
                    }
                }
            }
        }
        MyGrain()
    }
}

@Composable
private fun MyPhotoCard(post: PostItem, index: Int, loaded: Boolean) {
    val ctx = LocalContext.current
    var show by remember { mutableStateOf(false) }
    LaunchedEffect(loaded) { if (loaded) { delay(index * 80L); show = true } }
    val a by animateFloatAsState(if (show) 1f else 0f, tween(500, easing = EaseOutCubic))
    val y by animateFloatAsState(if (show) 0f else 30f, tween(500, easing = EaseOutCubic))

    val baseColor = Color(0xFF010101 or (post.grad_r.toLong() shl 16) or (post.grad_g.toLong() shl 8) or post.grad_b.toLong())

    Column(
        Modifier.alpha(a).offset(y = y.dp).clickable(remember { MutableInteractionSource() }, null) {
            ctx.startActivity(android.content.Intent(ctx, PhotoDetailActivity::class.java).apply {
                putExtra("postId", post.id)
                putExtra("userId", post.user_id)
                putExtra("num", post.num)
                putExtra("user", post.username)
                putExtra("location", post.location_name)
                putExtra("desc", post.description)
                putExtra("aperture", post.aperture)
                putExtra("shutter", post.shutter_speed)
                putExtra("iso", post.iso)
                putExtra("focal", post.focal_length)
                putExtra("style", post.style)
                putExtra("likes", post.like_count)
                putExtra("comments", post.comment_count)
                putExtra("time", post.created_at.take(10))
                putExtra("gradR", post.grad_r)
                putExtra("gradG", post.grad_g)
                putExtra("gradB", post.grad_b)
            })
        }
    ) {
        // 照片区
        Box(Modifier.fillMaxWidth().height(220.dp)) {
            Canvas(Modifier.fillMaxSize()) {
                drawRect(Brush.verticalGradient(listOf(baseColor, baseColor.copy(0.5f), Color(0xFF0A0A0A))))
                drawCircle(Brush.radialGradient(listOf(Color.White.copy(0.05f), Color.Transparent),
                    Offset(size.width * 0.7f, size.height * 0.3f), 150f),
                    radius = 150f, center = Offset(size.width * 0.7f, size.height * 0.3f))
            }
            Canvas(Modifier.fillMaxSize()) {
                drawRect(Brush.radialGradient(listOf(Color.Transparent, Color.Black.copy(0.5f)),
                    Offset(size.width * 0.5f, size.height * 0.45f), size.width * 0.9f))
            }
            Text("No.${String.format("%02d", post.num)}", fontFamily = FontFamily.Monospace,
                fontSize = 9.sp, color = MLight.copy(0.25f),
                modifier = Modifier.align(Alignment.TopStart).padding(12.dp))
        }

        // 信息区
        Column(
            Modifier.fillMaxWidth()
                .background(MSurface, RoundedCornerShape(bottomStart = 2.dp, bottomEnd = 2.dp))
                .border(0.5.dp, MBorder.copy(0.5f), RoundedCornerShape(bottomStart = 2.dp, bottomEnd = 2.dp))
                .padding(16.dp)
        ) {
            Text(post.location_name, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Medium,
                fontSize = 16.sp, color = MWhite, letterSpacing = 1.sp)
            Spacer(Modifier.height(2.dp))
            Text(post.description, fontFamily = FontFamily.SansSerif, fontSize = 12.sp, color = MMuted)
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(3.dp).background(MLight, CircleShape))
                Spacer(Modifier.width(8.dp))
                Text(post.style, fontFamily = FontFamily.SansSerif, fontSize = 11.sp,
                    color = MLight, letterSpacing = 2.sp)
                Spacer(Modifier.weight(1f))
                Text("♥ ${post.like_count}  ◎ ${post.comment_count}", fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp, color = MMuted)
            }
        }
    }
}

@Composable
private fun MyGrain() {
    val d = remember { List(400) { Triple(Random.nextFloat(), Random.nextFloat(), Random.nextFloat() * 1.2f + 0.3f) } }
    Canvas(Modifier.fillMaxSize()) {
        d.forEach { (x, y, r) -> drawCircle(Color.White.copy(0.012f), r, Offset(x * size.width, y * size.height)) }
    }
}
