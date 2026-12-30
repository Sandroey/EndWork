package com.example.mpfor200.screens

import com.example.mpfor200.ui.theme.AppColor

import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowForwardIos
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.border
import com.example.mpfor200.ui.glass.AmbientStyle
import com.example.mpfor200.ui.glass.DynamicAmbientBackground
import com.example.mpfor200.ui.glass.LiquidButtonVariant
import com.example.mpfor200.ui.glass.LiquidGlassButton
import com.example.mpfor200.ui.glass.LiquidRollingNumber
import com.example.mpfor200.ui.glass.LiquidSlideConfirmDialog
import com.example.mpfor200.ui.haptics.AppHaptics
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mpfor200.ui.effects.MosaicImage
import coil.compose.AsyncImage
import com.example.mpfor200.GalleryActivity
import com.example.mpfor200.ui.effects.LocalAuthCelebrationLauncher
import com.example.mpfor200.ui.effects.launchLoginWithCelebration
import com.example.mpfor200.MyFavoritesActivity
import com.example.mpfor200.MyPhotosActivity
import com.example.mpfor200.SettingsActivity
import com.example.mpfor200.UserInfoActivity
import com.example.mpfor200.server.ApiClient
import com.example.mpfor200.server.PostCreateRequest
import com.example.mpfor200.server.PostItem
import com.example.mpfor200.server.UserStats
import com.example.mpfor200.tools.UserManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ProfileScreen(
    innerPadding: PaddingValues,
    onCreatePost: () -> Unit = {},
    onPostClick: (Int) -> Unit = {}
) {
    val loginLauncher = LocalAuthCelebrationLauncher.current
    val ctx = LocalContext.current
    var loaded by remember { mutableStateOf(false) }
    var stats by remember { mutableStateOf(UserStats()) }
    var isFetching by remember { mutableStateOf(false) }
    var myPosts by remember { mutableStateOf(listOf<PostItem>()) }

    LaunchedEffect(UserManager.isLoggedIn) {
        delay(180)
        loaded = true
        if (UserManager.isLoggedIn) {
            isFetching = true
            withContext(Dispatchers.IO) {
                try {
                    stats = ApiClient.api.getUserStats("Bearer ${UserManager.token}")
                } catch (_: Exception) {
                }
                try {
                    myPosts = ApiClient.api.getUserPosts("Bearer ${UserManager.token}")
                } catch (_: Exception) {
                }
            }
            isFetching = false
        }
    }

    Box(
        modifier = Modifier.fillMaxSize()
    ) {
        DynamicAmbientBackground(
            style = AmbientStyle.Page,
            modifier = Modifier.fillMaxSize()
        )
        AnimatedVisibility(
            visible = loaded,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding())
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 96.dp),
            ) {
                Spacer(modifier = Modifier.height(28.dp))

                // 头部 — 点击进入个人资料 / 登录
                ProfileHeader(
                    onAvatarClick = {
                        if (UserManager.isLoggedIn) {
                            ctx.startActivity(Intent(ctx, UserInfoActivity::class.java))
                        } else {
                            launchLoginWithCelebration(ctx,loginLauncher)
                        }
                    }
                )
                Spacer(modifier = Modifier.height(22.dp))

                if (UserManager.isLoggedIn) {
                    ProfileStatistics(stats = stats, loading = isFetching)
                    Spacer(modifier = Modifier.height(18.dp))

                    // 发布入口：之前除了 Agent 自动发布之外，这个 App 没有任何发帖路径
                    PublishEntry(onClick = onCreatePost)

                    Spacer(modifier = Modifier.height(18.dp))

                    ProfileItem(
                        title = "我的作品",
                        icon = { Icon(Icons.Default.PhotoLibrary, null) }
                    ) {
                        ctx.startActivity(Intent(ctx, MyPhotosActivity::class.java))
                    }
                    ProfileItem(
                        title = "我的收藏",
                        icon = { Icon(Icons.Default.FavoriteBorder, null) }
                    ) {
                        ctx.startActivity(Intent(ctx, MyFavoritesActivity::class.java))
                    }
                    ProfileItem(
                        title = "个人资料",
                        icon = { Icon(Icons.Default.Person, null) }
                    ) {
                        ctx.startActivity(Intent(ctx, UserInfoActivity::class.java))
                    }
                    ProfileItem(
                        title = "设置",
                        icon = { Icon(Icons.Default.Settings, null) }
                    ) {
                        ctx.startActivity(Intent(ctx, SettingsActivity::class.java))
                    }
                    ProfileItem(
                        title = "相册",
                        icon = { Icon(Icons.Default.PhotoLibrary, null) }
                    ) {
                        ctx.startActivity(Intent(ctx, GalleryActivity::class.java))
                    }

                    Spacer(modifier = Modifier.height(20.dp))

                    // 我的作品列表（最近三条，完整列表走"我的作品"页）
                    if (myPosts.isNotEmpty()) {
                        Text(
                            text = "最近发布",
                            color = AppColor.textSecondary,
                            fontSize = 13.sp,
                            letterSpacing = 2.sp,
                            modifier = Modifier.padding(start = 4.dp, bottom = 10.dp)
                        )
                        myPosts.take(3).forEach { post ->
                            MyPostRow(post = post) {
                                ctx.startActivity(
                                    Intent(ctx, com.example.mpfor200.screens.FeedPostDetailActivity::class.java).apply {
                                        putExtra(com.example.mpfor200.screens.FeedPostDetailActivity.EXTRA_POST_ID, post.id.toInt())
                                    }
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                    }
                } else {
                    // 未登录状态
                    LoginPromptCard {
                        launchLoginWithCelebration(ctx,loginLauncher)
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    ProfileItem(
                        title = "相册",
                        icon = { Icon(Icons.Default.PhotoLibrary, null) }
                    ) {
                        ctx.startActivity(Intent(ctx, GalleryActivity::class.java))
                    }
                }

                Spacer(modifier = Modifier.height(40.dp))
            }
        }
    }
}

@Composable
private fun ProfileHeader(onAvatarClick: () -> Unit = {}) {
    val view = LocalView.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {
                    AppHaptics.lightTap(view)
                    onAvatarClick()
                }
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(84.dp)
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        listOf(AppColor.accentSoft, AppColor.backgroundElevated)
                    )
                )
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                AppColor.accent,
                                AppColor.accentGlow,
                                AppColor.surfaceRaised
                            )
                        )
                    )
            )
        }
        Spacer(modifier = Modifier.width(20.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = if (UserManager.isLoggedIn) UserManager.username else "点击登录",
                color = AppColor.textPrimary,
                fontSize = 25.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.3.sp
            )
            Spacer(modifier = Modifier.height(5.dp))
            Text(
                text = if (UserManager.isLoggedIn) UserManager.accountId else "登录后同步你的作品与数据",
                color = AppColor.textSecondary,
                fontSize = 14.sp,
                letterSpacing = 0.2.sp
            )
        }
        if (UserManager.isLoggedIn) {
            Icon(
                imageVector = Icons.Default.ArrowForwardIos,
                contentDescription = "进入个人资料",
                tint = AppColor.textDisabled,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun LoginPromptCard(onLogin: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(
                Brush.horizontalGradient(
                    listOf(AppColor.backgroundElevated, AppColor.surfaceRaised)
                )
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onLogin
            )
            .padding(24.dp)
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "欢迎来到「留白」",
                color = AppColor.textPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "登录后即可发布作品、点赞收藏、关注好友",
                color = AppColor.textMuted,
                fontSize = 13.sp
            )
            Spacer(modifier = Modifier.height(20.dp))
            LiquidGlassButton(
                text = "立即登录 / 注册",
                variant = LiquidButtonVariant.Accent,
                onClick = onLogin,
                height = 42.dp,
                fontSize = 14.sp,
                modifier = Modifier.width(168.dp)
            )
        }
    }
}

@Composable
private fun ProfileStatistics(
    stats: UserStats,
    loading: Boolean
) {
    FrostedCard(
        modifier = Modifier
            .fillMaxWidth()
            .height(112.dp),
        radius = 26.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            ProfileNumber(
                title = "作品",
                count = stats.posts,
                loading = loading
            )
            StatisticDivider()
            ProfileNumber(
                title = "点赞",
                count = stats.totalLikes,
                loading = loading
            )
            StatisticDivider()
            ProfileNumber(
                title = "收藏",
                count = stats.favorites,
                loading = loading
            )
        }
    }
}

@Composable
private fun StatisticDivider() {
    Box(
        modifier = Modifier
            .width(1.dp)
            .height(42.dp)
            .background(AppColor.surfaceRaised)
    )
}

@Composable
private fun ProfileNumber(
    title: String,
    count: Int,
    loading: Boolean
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        if (loading) {
            Text(
                text = "…",
                color = AppColor.textMuted,
                fontSize = 20.sp,
                fontWeight = FontWeight.Medium
            )
        } else {
            LiquidRollingNumber(
                count = count,
                color = AppColor.textPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        Spacer(modifier = Modifier.height(5.dp))
        Text(
            text = title,
            color = AppColor.textMuted,
            fontSize = 12.sp
        )
    }
}

@Composable
private fun ProfileItem(
    title: String,
    icon: @Composable () -> Unit,
    click: () -> Unit
) {
    val view = LocalView.current
    FrostedCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp)
            .semantics { role = Role.Button }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {
                    AppHaptics.lightTap(view)
                    click()
                }
            ),
        radius = 21.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(68.dp)
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(30.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CompositionLocalProvider(
                        androidx.compose.material3.LocalContentColor provides AppColor.accent
                    ) {
                        icon()
                    }
                }
                Spacer(modifier = Modifier.width(18.dp))
                Text(
                    text = title,
                    color = AppColor.textPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Normal
                )
            }
            Icon(
                imageVector = Icons.Default.ArrowForwardIos,
                contentDescription = null,
                tint = AppColor.textMuted,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun ProfilePost(
    post: PostItem,
    onClick: () -> Unit
) {
    FrostedCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        radius = 27.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp)
        ) {
            // 顶部用户信息栏
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AsyncImage(
                    model = ApiClient.resolveImageUrl(post.avatar_url),
                    contentDescription = post.username,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(50.dp)
                        .clip(CircleShape)
                )
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = post.username,
                        color = AppColor.textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = "作品 · 照片",
                        color = AppColor.textMuted,
                        fontSize = 12.sp
                    )
                }
                Text(
                    text = post.created_at,
                    color = AppColor.textMuted,
                    fontSize = 12.sp
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            // 帖子文字内容
            Text(
                text = post.description.ifBlank { post.ai_caption },
                color = AppColor.textPrimary,
                fontSize = 15.sp,
                lineHeight = 24.sp,
                maxLines = 2
            )
            Spacer(modifier = Modifier.height(5.dp))
            Text(
                text = if (post.description.isBlank()) "" else post.ai_caption,
                color = AppColor.textSecondary,
                fontSize = 14.sp,
                lineHeight = 22.sp,
                maxLines = 2
            )

            Spacer(modifier = Modifier.height(16.dp))

            // 帖子主图
            MosaicImage(
                model = ApiClient.resolveImageUrl(post.image_url),
                contentDescription = post.description,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(190.dp)
                    .clip(RoundedCornerShape(20.dp))
            )
        }
    }
}

@Composable
private fun FrostedCard(
    modifier: Modifier = Modifier,
    radius: Dp = 24.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(radius))
            .background(AppColor.surface)
            .border(0.6.dp, AppColor.stroke.copy(alpha = 0.65f), RoundedCornerShape(radius))
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            content = content
        )
    }
}

@Composable
private fun MyPostRow(post: PostItem, onClick: () -> Unit) {
    var showMenu by remember { mutableStateOf(false) }
    var showEditDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(AppColor.surface)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onClick() },
                    onLongPress = { showMenu = true }
                )
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MosaicImage(
                model = ApiClient.resolveImageUrl(post.thumbnail_url.ifEmpty { post.image_url }),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(12.dp))
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = post.description.ifEmpty { post.ai_caption.ifEmpty { "No.${String.format("%02d", post.num)}" } },
                    color = AppColor.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = post.location_name.ifEmpty { "未记录地点" },
                    color = AppColor.textMuted,
                    fontSize = 11.sp,
                    letterSpacing = 1.sp,
                    maxLines = 1
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("❤ ${post.like_count}", color = AppColor.textMuted, fontSize = 12.sp)
                    Spacer(modifier = Modifier.width(14.dp))
                    Text("💬 ${post.comment_count}", color = AppColor.textMuted, fontSize = 12.sp)
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = post.created_at.take(10),
                        color = AppColor.textDisabled,
                        fontSize = 10.sp
                    )
                }
            }
        }
    }

    // 长按菜单
    if (showMenu) {
        AlertDialog(
            onDismissRequest = { showMenu = false },
            containerColor = AppColor.backgroundElevated,
            title = { Text("作品操作", color = AppColor.textPrimary, fontSize = 16.sp) },
            text = {
                Column {
                    MenuRow("编辑作品") { showMenu = false; showEditDialog = true }
                    MenuRow("删除作品") { showMenu = false; showDeleteDialog = true }
                }
            },
            confirmButton = { TextButton(onClick = { showMenu = false }) { Text("取消", color = AppColor.textMuted) } }
        )
    }

    // 编辑弹窗
    if (showEditDialog) {
        var desc by remember { mutableStateOf(post.description) }
        var loc by remember { mutableStateOf(post.location_name) }
        AlertDialog(
            onDismissRequest = { showEditDialog = false },
            containerColor = AppColor.backgroundElevated,
            title = { Text("编辑作品", color = AppColor.textPrimary, fontSize = 16.sp) },
            text = {
                Column {
                    OutlinedTextField(
                        value = desc, onValueChange = { desc = it },
                        placeholder = { Text("描述", color = AppColor.textDisabled) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = AppColor.textPrimary, unfocusedTextColor = AppColor.textPrimary,
                            focusedBorderColor = AppColor.accent, unfocusedBorderColor = AppColor.stroke,
                            cursorColor = AppColor.accent
                        ), modifier = Modifier.fillMaxWidth(), minLines = 2
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = loc, onValueChange = { loc = it },
                        placeholder = { Text("地点", color = AppColor.textDisabled) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = AppColor.textPrimary, unfocusedTextColor = AppColor.textPrimary,
                            focusedBorderColor = AppColor.accent, unfocusedBorderColor = AppColor.stroke,
                            cursorColor = AppColor.accent
                        ), modifier = Modifier.fillMaxWidth(), singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) {
                                ApiClient.api.updatePost("Bearer ${UserManager.token}", post.id,
                                    PostCreateRequest(image_url = post.image_url, location_name = loc, description = desc,
                                        latitude = post.latitude, longitude = post.longitude, style = post.style))
                            }
                            Toast.makeText(ctx, "已更新", Toast.LENGTH_SHORT).show()
                        } catch (e: Exception) {
                            Toast.makeText(ctx, "编辑失败", Toast.LENGTH_SHORT).show()
                        }
                    }
                    showEditDialog = false
                }) { Text("保存", color = AppColor.accent) }
            },
            dismissButton = { TextButton(onClick = { showEditDialog = false }) { Text("取消", color = AppColor.textMuted) } }
        )
    }

    // 删除确认弹窗（液态玻璃滑动验证）
    if (showDeleteDialog) {
        LiquidSlideConfirmDialog(
            title = "删除作品",
            message = "确定要删除这条作品吗？删除后不可恢复。",
            slideLabel = "滑动删除作品",
            icon = Icons.Rounded.DeleteOutline,
            onConfirm = {
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) {
                            ApiClient.api.deletePost("Bearer ${UserManager.token}", post.id)
                        }
                        Toast.makeText(ctx, "已删除", Toast.LENGTH_SHORT).show()
                    } catch (e: Exception) {
                        Toast.makeText(ctx, "删除失败", Toast.LENGTH_SHORT).show()
                    }
                }
                showDeleteDialog = false
            },
            onDismiss = { showDeleteDialog = false }
        )
    }
}

@Composable
private fun MenuRow(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(remember { MutableInteractionSource() }, null) { onClick() }
            .padding(vertical = 14.dp)
    ) {
        Text(label, color = AppColor.textPrimary, fontSize = 15.sp)
    }
}

/**
 * 发布入口卡片。
 *
 * 之前"我的"页面只有资料/设置/相册三个入口，加上首页也没有发布按钮，
 * 结果整个 App 没有任何地方能发一张照片（只有 Agent 自动流水线会发）。
 */
@Composable
private fun PublishEntry(onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(
                Brush.horizontalGradient(
                    listOf(
                        AppColor.accent.copy(alpha = 0.20f),
                        AppColor.accent.copy(alpha = 0.05f)
                    )
                )
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(AppColor.accent.copy(alpha = 0.22f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = null,
                tint = AppColor.accent,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = "发布作品",
                color = AppColor.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "从相册挑一张，写段文案就能发",
                color = AppColor.textMuted,
                fontSize = 11.sp
            )
        }
        Icon(
            imageVector = Icons.Default.ArrowForwardIos,
            contentDescription = null,
            tint = AppColor.textDisabled,
            modifier = Modifier.size(14.dp)
        )
    }
}
