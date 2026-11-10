package com.example.mpfor200.navigation

import android.app.Activity
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mpfor200.LoginActivity
import com.example.mpfor200.screens.CameraScreen
import com.example.mpfor200.screens.CreatePostActivity
import com.example.mpfor200.screens.FeedAiActivity
import com.example.mpfor200.screens.FeedPostDetailActivity
import com.example.mpfor200.screens.FeedScreen
import com.example.mpfor200.screens.FeedSearchActivity
import com.example.mpfor200.screens.ProfileScreen
import com.example.mpfor200.tools.UserManager
import kotlin.math.roundToInt

private data class NavTab(
    val label: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector
)

@Composable
fun AppNavigation(
    onLiquidGlassBoundsChanged: (Float, Float, Float, Float, Boolean) -> Unit = { _, _, _, _, _ -> },
    onFeedGlassBoundsChanged: (Float, Float, Float, Float, Boolean) -> Unit = { _, _, _, _, _ -> },
    onTabIndexChanged: (Int) -> Unit = {},
    onPostClick: (Int) -> Unit = {}
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    // 发布成功后让首页刷新一次
    var feedRefreshToken by rememberSaveable { mutableIntStateOf(0) }
    /** 首页的悬浮面板（AI 助手）是否打开 —— 打开时把底部导航栏淡出 */
    var overlayOpen by remember { mutableStateOf(false) }

    // 用 SaveableStateHolder 保住每个 Tab 的 rememberSaveable 状态：
    // 之前直接 when(selectedTab) 切换会把 CameraScreen 整个销毁，
    // 切到首页再切回来，快门/ISO/EV/滤镜/倍率全部回到 AUTO。
    val tabStateHolder = rememberSaveableStateHolder()

    LaunchedEffect(selectedTab) {
        onTabIndexChanged(selectedTab)
    }

    val context = LocalContext.current

    val createPostLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            feedRefreshToken++
            selectedTab = 0
        }
    }

    fun openCreatePost() {
        if (!UserManager.isLoggedIn) {
            Toast.makeText(context, "请先登录后再发布", Toast.LENGTH_SHORT).show()
            context.startActivity(Intent(context, LoginActivity::class.java))
            return
        }
        createPostLauncher.launch(Intent(context, CreatePostActivity::class.java))
    }

    val tabs = remember {
        listOf(
            NavTab("首页", Icons.Rounded.Home),
            NavTab("相机", Icons.Rounded.CameraAlt),
            NavTab("我的", Icons.Rounded.Person)
        )
    }

    Scaffold(
        containerColor = Color(0xFF050505),
        bottomBar = {
            // 首页悬浮面板打开时把导航栏淡出：
            // 面板是页面内的一层，底栏由 Scaffold 画在它上面，不处理会"压"在遮罩上。
            // 用 alpha 而不是移除 —— 移除会改变 Scaffold 的 padding，内容会跳一下。
            Box(
                Modifier
                    .alpha(if (overlayOpen) 0f else 1f)
                    .then(
                        if (overlayOpen) {
                            Modifier.clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { /* 吞掉点击，别让隐藏的导航栏还能切 Tab */ }
                        } else {
                            Modifier
                        }
                    )
            ) {
                LiquidNavBar(
                    selectedTab = selectedTab,
                    tabs = tabs,
                    onTabSelected = { selectedTab = it },
                    onLiquidGlassBoundsChanged = onLiquidGlassBoundsChanged
                )
            }
        }
    ) { padding ->
        tabStateHolder.SaveableStateProvider(key = "tab_$selectedTab") {
            when (selectedTab) {
                0 -> FeedScreen(
                    innerPadding = padding,
                    externalRefreshToken = feedRefreshToken,
                    onOpenPost = { postId ->
                        context.startActivity(
                            Intent(context, FeedPostDetailActivity::class.java).apply {
                                putExtra(FeedPostDetailActivity.EXTRA_POST_ID, postId)
                            }
                        )
                    },
                    onOpenAi = {
                        context.startActivity(Intent(context, FeedAiActivity::class.java))
                    },
                    onOpenSearch = {
                        context.startActivity(Intent(context, FeedSearchActivity::class.java))
                    },
                    onCreatePost = { openCreatePost() },
                    onOverlayVisibilityChanged = { overlayOpen = it },
                    onFeedGlassBoundsChanged = onFeedGlassBoundsChanged
                )

                1 -> CameraScreen(innerPadding = padding)

                else -> ProfileScreen(
                    innerPadding = padding,
                    onCreatePost = { openCreatePost() },
                    onPostClick = onPostClick
                )
            }
        }
    }
}

@Composable
private fun LiquidNavBar(
    selectedTab: Int,
    tabs: List<NavTab>,
    onTabSelected: (Int) -> Unit,
    onLiquidGlassBoundsChanged: (Float, Float, Float, Float, Boolean) -> Unit
) {
    var position by remember {
        mutableFloatStateOf(selectedTab.toFloat())
    }

    var dragging by remember {
        mutableStateOf(false)
    }

    LaunchedEffect(selectedTab) {
        if (!dragging) {
            position = selectedTab.toFloat()
        }
    }

    val animatedPosition by animateFloatAsState(
        targetValue = position,
        animationSpec = spring(
            dampingRatio = 0.72f,
            stiffness = 260f
        ),
        label = "nav_position"
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(
                horizontal = 28.dp,
                vertical = 8.dp
            )
    ) {

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .clip(
                    RoundedCornerShape(26.dp)
                )
                .background(
                    Color(0xFF111111).copy(
                        alpha = 0.72f
                    )
                )
                // 外层柔和白光圈
                .border(
                    width = 1.2.dp,
                    color = Color.White.copy(
                        alpha = 0.22f
                    ),
                    shape = RoundedCornerShape(26.dp)
                )
                // 内层细边缘
                .border(
                    width = 0.6.dp,
                    color = Color.White.copy(
                        alpha = 0.08f
                    ),
                    shape = RoundedCornerShape(26.dp)
                )
        ) {

            val density = LocalDensity.current

            val tabWidth =
                with(density) {
                    maxWidth.toPx()
                } / 3f

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(tabWidth) {

                        detectHorizontalDragGestures(

                            onDragStart = {
                                dragging = true
                            },

                            onHorizontalDrag = { _, amount ->

                                position = (
                                        position +
                                                amount / tabWidth
                                        ).coerceIn(
                                        0f,
                                        2f
                                    )
                            },

                            onDragEnd = {

                                val target =
                                    position
                                        .roundToInt()
                                        .coerceIn(
                                            0,
                                            2
                                        )

                                position =
                                    target.toFloat()

                                onTabSelected(target)

                                dragging = false
                            },

                            onDragCancel = {

                                position =
                                    selectedTab.toFloat()

                                dragging = false
                            }
                        )
                    }
            ) {

                LiquidGlassCapsule(
                    position = animatedPosition,
                    dragging = dragging,
                    tabWidth = tabWidth,
                    onBoundsChanged =
                        onLiquidGlassBoundsChanged
                )

                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment =
                        Alignment.CenterVertically
                ) {

                    tabs.forEachIndexed { index, tab ->

                        NavItem(
                            tab = tab,
                            selected =
                                index == selectedTab,
                            onClick = {

                                position =
                                    index.toFloat()

                                onTabSelected(index)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.NavItem(
    tab: NavTab,
    selected: Boolean,
    onClick: () -> Unit
) {

    val targetColor = if (selected) {

        // 选中状态
        Color(0x00D2FC).copy(
            alpha = 0.92f
        )

    } else {

        // 未选中状态
        Color.White.copy(
            alpha = 0.42f
        )
    }

    val animColor by animateColorAsState(
        targetValue = targetColor,
        animationSpec = tween(
            durationMillis = 180
        ),
        label = "nav_item_color"
    )

    Box(
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .padding(top = 4.dp)
            .clickable(
                interactionSource =
                    remember {
                        MutableInteractionSource()
                    },
                indication = null,
                onClick = onClick
            ),
        contentAlignment =
            Alignment.Center
    ) {

        Column(

            horizontalAlignment =
                Alignment.CenterHorizontally,

            verticalArrangement =
                Arrangement.spacedBy(
                    (-5).dp
                )
        ) {

            Icon(
                imageVector = tab.icon,
                contentDescription = tab.label,

                modifier = Modifier.size(
                    if (selected) {
                        20.dp
                    } else {
                        18.dp
                    }
                ),

                tint = animColor
            )

            Text(
                text = tab.label,

                fontSize = 10.sp,

                letterSpacing = 1.sp,

                color = animColor
            )
        }
    }
}
