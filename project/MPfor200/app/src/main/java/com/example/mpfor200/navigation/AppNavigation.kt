package com.example.mpfor200.navigation

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mpfor200.LoginActivity
import com.example.mpfor200.screens.CameraScreen
import com.example.mpfor200.screens.CreatePostActivity
import com.example.mpfor200.screens.FeedPostDetailActivity
import com.example.mpfor200.screens.FeedScreen
import com.example.mpfor200.screens.ProfileScreen
import com.example.mpfor200.tools.UserManager
import com.example.mpfor200.ui.glass.LiquidGlassBox
import com.example.mpfor200.ui.theme.Alpha
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.FontSize
import com.example.mpfor200.ui.theme.GlassRole
import com.example.mpfor200.ui.theme.Motion
import com.example.mpfor200.ui.theme.Space
import kotlin.math.roundToInt

private data class NavTab(
    val label: String,
    val iconSelected: ImageVector,
    val iconIdle: ImageVector
)

@Composable
fun AppNavigation(
    onPostClick: (Int) -> Unit = {}
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var feedRefreshToken by rememberSaveable { mutableIntStateOf(0) }
    /** 首页悬浮面板打开时把底部导航淡出，避免压住面板 */
    var overlayOpen by remember { mutableStateOf(false) }

    val tabStateHolder = rememberSaveableStateHolder()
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
            context.startActivity(Intent(context, LoginActivity::class.java))
            return
        }
        createPostLauncher.launch(Intent(context, CreatePostActivity::class.java))
    }

    val tabs = remember {
        listOf(
            NavTab("首页", Icons.Rounded.Home, Icons.Outlined.Home),
            NavTab("相机", Icons.Rounded.CameraAlt, Icons.Outlined.CameraAlt),
            NavTab("我的", Icons.Rounded.Person, Icons.Outlined.Person)
        )
    }

    Scaffold(
        containerColor = AppColor.background,
        bottomBar = {
            Box(
                Modifier
                    .alpha(if (overlayOpen) 0f else 1f)
                    // 底部渐变收边：玻璃浮条下方不直接露出列表内容，
                    // 同时保留"内容从玻璃底下穿过"的空间感
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                AppColor.background.copy(alpha = 0f),
                                AppColor.background.copy(alpha = 0.86f),
                                AppColor.background
                            )
                        )
                    )
                    .then(
                        if (overlayOpen) {
                            // 淡出后仍会命中测试，这里吞掉点击，避免误切 Tab
                            Modifier.pointerInput(Unit) { detectTapGestures { } }
                        } else {
                            Modifier
                        }
                    )
            ) {
                GlassNavigationBar(
                    selectedTab = selectedTab,
                    tabs = tabs,
                    onTabSelected = { selectedTab = it }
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
                    onCreatePost = { openCreatePost() },
                    onOverlayVisibilityChanged = { overlayOpen = it }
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

/**
 * 底部导航：Material 3 的结构（selectableGroup + Tab 语义 + ≥48dp 触控区），
 * 外观交给液态玻璃胶囊，选中指示器用 spring 横移。
 */
@Composable
private fun GlassNavigationBar(
    selectedTab: Int,
    tabs: List<NavTab>,
    onTabSelected: (Int) -> Unit
) {
    var dragPosition by remember { mutableFloatStateOf(selectedTab.toFloat()) }
    var dragging by remember { mutableStateOf(false) }

    LaunchedEffect(selectedTab) {
        if (!dragging) dragPosition = selectedTab.toFloat()
    }

    val position by animateFloatAsState(
        targetValue = dragPosition,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 320f),
        label = "nav_indicator"
    )

    Box(
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = Space.xxl, vertical = Space.s)
    ) {
        LiquidGlassBox(
            role = GlassRole.Navigation,
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp),
            cornerRadius = 32.dp
        ) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val density = LocalDensity.current
                val tabWidthPx = with(density) { maxWidth.toPx() } / tabs.size
                val indicatorWidth = maxWidth / tabs.size

                // 选中指示器
                Box(
                    Modifier
                        .offset { IntOffset((tabWidthPx * position).roundToInt(), 0) }
                        .padding(horizontal = Space.s, vertical = Space.s)
                        .width(indicatorWidth - Space.s * 2)
                        .height(48.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    AppColor.accent.copy(alpha = 0.26f),
                                    AppColor.accent.copy(alpha = 0.10f)
                                )
                            )
                        )
                )

                Row(
                    Modifier
                        .fillMaxSize()
                        .selectableGroup()
                        .pointerInput(tabWidthPx) {
                            detectHorizontalDragGestures(
                                onDragStart = { dragging = true },
                                onHorizontalDrag = { _, amount ->
                                    dragPosition = (dragPosition + amount / tabWidthPx)
                                        .coerceIn(0f, (tabs.size - 1).toFloat())
                                },
                                onDragEnd = {
                                    val target = dragPosition.roundToInt()
                                        .coerceIn(0, tabs.size - 1)
                                    dragPosition = target.toFloat()
                                    dragging = false
                                    if (target != selectedTab) onTabSelected(target)
                                },
                                onDragCancel = {
                                    dragPosition = selectedTab.toFloat()
                                    dragging = false
                                }
                            )
                        }
                ) {
                    tabs.forEachIndexed { index, tab ->
                        NavItem(
                            tab = tab,
                            selected = index == selectedTab,
                            onClick = { onTabSelected(index) }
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
    val contentColor by animateColorAsState(
        // 选中态用主文字色 + 强调色图标：浅色主题下青色文字在白玻璃上对比度不足
        targetValue = if (selected) AppColor.textPrimary else AppColor.textMuted,
        animationSpec = tween(Motion.normal),
        label = "nav_item_color"
    )
    val iconTint by animateColorAsState(
        targetValue = if (selected) AppColor.accent else AppColor.textMuted,
        animationSpec = tween(Motion.normal),
        label = "nav_icon_tint"
    )
    val labelAlpha by animateFloatAsState(
        targetValue = if (selected) 1f else Alpha.secondary,
        animationSpec = tween(Motion.normal),
        label = "nav_label_alpha"
    )
    val iconScale by animateFloatAsState(
        targetValue = if (selected) 1.08f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 700f),
        label = "nav_icon_scale"
    )

    Box(
        modifier = Modifier
            .weight(1f)
            .fillMaxSize()
            .selectable(
                selected = selected,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Tab,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Icon(
                imageVector = if (selected) tab.iconSelected else tab.iconIdle,
                // 文字标签已提供语义，这里不重复播报
                contentDescription = null,
                modifier = Modifier
                    .size(22.dp)
                    .scale(iconScale),
                tint = iconTint
            )
            Text(
                text = tab.label,
                style = MaterialTheme.typography.labelSmall,
                fontSize = FontSize.caption,
                lineHeight = 12.sp,
                letterSpacing = 0.6.sp,
                color = contentColor.copy(alpha = labelAlpha)
            )
        }
    }
}