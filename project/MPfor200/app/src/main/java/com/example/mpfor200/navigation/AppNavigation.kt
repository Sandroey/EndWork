package com.example.mpfor200.navigation

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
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
import com.example.mpfor200.ui.glass.NavDroplet
import com.example.mpfor200.ui.glass.NavLensHost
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

/** 底部导航条的视觉高度（不含系统手势区） */
val NavBarHeight = 64.dp

/** 底部导航占用的总高度（含上下留白与系统手势区），内容需要预留这么多 */
val NavReservedSpace = NavBarHeight + Space.s * 2

private val TABS = listOf(
    NavTab("首页", Icons.Rounded.Home, Icons.Outlined.Home),
    NavTab("相机", Icons.Rounded.CameraAlt, Icons.Outlined.CameraAlt),
    NavTab("我的", Icons.Rounded.Person, Icons.Outlined.Person)
)

/**
 * 内容层。
 *
 * 注意：这里**不再包含底部导航**。导航画在 overlayView（另一个 ComposeView）里，
 * 原生玻璃层夹在两者之间，才能折射到真实的内容而不是折射到导航自己的图标。
 */
@Composable
fun AppContent(state: AppNavState) {
    val context = LocalContext.current
    val tabStateHolder = rememberSaveableStateHolder()

    // 发布入口的 ActivityResult 也归内容层：发布成功要回到首页并刷新
    val createPostLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            state.refreshToken++
            state.selectedTab = 0
        }
    }

    fun openCreatePost() {
        if (!UserManager.isLoggedIn) {
            context.startActivity(Intent(context, LoginActivity::class.java))
            return
        }
        createPostLauncher.launch(Intent(context, CreatePostActivity::class.java))
    }

    Scaffold(
        containerColor = AppColor.background
    ) { padding ->
        // 内容要给悬浮导航让出空间（导航不在 Scaffold 的 bottomBar 里了）
        val navInset = WindowInsets.navigationBars
            .asPaddingValues()
            .calculateBottomPadding()
        val bottomSpace = NavReservedSpace + navInset
        val contentPadding = PaddingValues(
            top = padding.calculateTopPadding(),
            bottom = bottomSpace
        )

        tabStateHolder.SaveableStateProvider(key = "tab_${state.selectedTab}") {
            AnimatedContent(
                targetState = state.selectedTab,
                transitionSpec = {
                    val forward = targetState > initialState
                    val dir = if (forward) 1 else -1
                    (slideInHorizontally(
                        animationSpec = tween(Motion.page, easing = com.example.mpfor200.ui.theme.Ease.emphasized),
                        initialOffsetX = { it / 6 * dir }
                    ) + fadeIn(tween(Motion.normal))) togetherWith
                        (slideOutHorizontally(
                            animationSpec = tween(Motion.fast),
                            targetOffsetX = { -it / 8 * dir }
                        ) + fadeOut(tween(Motion.fast)))
                },
                label = "tab_content"
            ) { tab ->
                when (tab) {
                    0 -> FeedScreen(
                        innerPadding = contentPadding,
                        externalRefreshToken = state.refreshToken,
                        onOpenPost = { postId ->
                            context.startActivity(
                                Intent(context, FeedPostDetailActivity::class.java).apply {
                                    putExtra(FeedPostDetailActivity.EXTRA_POST_ID, postId)
                                }
                            )
                        },
                        onCreatePost = { openCreatePost() },
                        onOverlayVisibilityChanged = { state.overlayOpen = it }
                    )

                    1 -> CameraScreen(innerPadding = contentPadding)

                    else -> ProfileScreen(
                        innerPadding = contentPadding,
                        onCreatePost = { openCreatePost() },
                        onPostClick = { state.onPostClick(it) }
                    )
                }
            }
        }
    }
}

/**
 * 覆盖层：只画底部导航。
 *
 * 这一层是独立 ComposeView，位置贴在屏幕底部，高度刚好包住导航条 ——
 * 因此它不会挡住内容区的触摸，同时让导航的文字/图标画在原生玻璃之上。
 */
@Composable
fun NavOverlay(state: AppNavState) {
    Box(
        Modifier
            .fillMaxWidth()
            .alpha(if (state.overlayOpen) 0f else 1f)
            // 底部渐变收边：玻璃浮条下方不直接露出列表内容
            .background(
                Brush.verticalGradient(
                    listOf(
                        AppColor.background.copy(alpha = 0f),
                        AppColor.background.copy(alpha = 0.86f),
                        AppColor.background
                    )
                )
            )
            .navigationBarsPadding()
            .padding(horizontal = Space.xxl, vertical = Space.s)
    ) {
        GlassNavigationBar(
            selectedTab = state.selectedTab,
            onTabSelected = { state.select(it) },
            onDraggingChanged = { state.navDragging = it },
            onSquash = { sx, sy -> state.glassScaleX = sx; state.glassScaleY = sy }
        )
    }
}

/**
 * 玻璃胶囊导航。Material 3 的结构（selectableGroup + Tab 语义 + ≥48dp 触控区），
 * 外观是液态玻璃，选中指示器 spring 横移；整条可横向拖动切换。
 */
@Composable
private fun GlassNavigationBar(
    selectedTab: Int,
    onTabSelected: (Int) -> Unit,
    onDraggingChanged: (Boolean) -> Unit = {},
    onSquash: (Float, Float) -> Unit = { _, _ -> }
) {
    var dragPosition by remember { mutableFloatStateOf(selectedTab.toFloat()) }
    var dragging by remember { mutableStateOf(false) }
    var dragStretch by remember { mutableFloatStateOf(0f) }

    // pointerInput 的 lambda 只在 key 变化时重建，直接读 selectedTab 会永久捕获首次组合的值
    val currentTab by rememberUpdatedState(selectedTab)
    val currentOnSelect by rememberUpdatedState(onTabSelected)

    LaunchedEffect(selectedTab) {
        if (!dragging) dragPosition = selectedTab.toFloat()
    }

    val position by animateFloatAsState(
        targetValue = dragPosition,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 300f),
        label = "nav_lens_position"
    )

    LiquidGlassBox(
        role = GlassRole.Navigation,
        modifier = Modifier
            .fillMaxWidth()
            .height(NavBarHeight),
        cornerRadius = NavBarHeight / 2
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val density = LocalDensity.current
            val tabWidthPx = with(density) { maxWidth.toPx() } / TABS.size
            val lensCx = tabWidthPx * position + tabWidthPx / 2f
            val lensRadiusPx = with(density) { (NavBarHeight * 0.62f).toPx() }

            // 同一排图标画两遍：底层正常、上层放大裁圆片。
            // 放大副本 enabled=false，避免出现双份点击热区。
            NavLensHost(
                lensCx = lensCx,
                lensRadius = lensRadiusPx,
                magnification = 1.65f,
                dragging = dragging,
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(tabWidthPx) {
                        detectHorizontalDragGestures(
                            onDragStart = { dragging = true; onDraggingChanged(true) },
                            onHorizontalDrag = { _, amount ->
                                dragPosition = (dragPosition + amount / tabWidthPx)
                                    .coerceIn(0f, (TABS.size - 1).toFloat())
                                dragStretch = kotlin.math.abs(dragPosition - currentTab)
                                    .coerceIn(0f, 1f)
                                onSquash(1f + 0.22f * dragStretch, 1f - 0.11f * dragStretch)
                            },
                            onDragEnd = {
                                val target = dragPosition.roundToInt()
                                    .coerceIn(0, TABS.size - 1)
                                dragPosition = target.toFloat()
                                dragging = false
                                dragStretch = 0f
                                onSquash(1f, 1f)
                                onDraggingChanged(false)
                                if (target != currentTab) currentOnSelect(target)
                            },
                            onDragCancel = {
                                dragPosition = currentTab.toFloat()
                                dragging = false
                                dragStretch = 0f
                                onSquash(1f, 1f)
                                onDraggingChanged(false)
                            }
                        )
                    }
            ) { interactive ->
                Row(
                    Modifier
                        .fillMaxSize()
                        .selectableGroup()
                ) {
                    TABS.forEachIndexed { index, tab ->
                        NavItem(
                            tab = tab,
                            selected = index == selectedTab,
                            enabled = interactive,
                            onClick = { if (interactive) currentOnSelect(index) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.NavItem(
    tab: NavTab,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val labelColor = if (selected) AppColor.textPrimary else AppColor.textMuted
    val iconColor = if (selected) AppColor.accent else AppColor.textMuted
    val labelAlpha = if (selected) 1f else Alpha.secondary
    val iconScale by animateFloatAsState(
        targetValue = if (selected) 1.08f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 700f),
        label = "nav_icon_scale"
    )

    Box(
        modifier = Modifier
            .weight(1f)
            .fillMaxSize()
            .then(
                if (enabled) {
                    Modifier.selectable(
                        selected = selected,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Tab,
                        onClick = onClick
                    )
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Icon(
                imageVector = if (selected) tab.iconSelected else tab.iconIdle,
                contentDescription = null,
                modifier = Modifier
                    .size(22.dp)
                    .scale(iconScale),
                tint = iconColor
            )
            Text(
                text = tab.label,
                style = MaterialTheme.typography.labelSmall,
                fontSize = FontSize.caption,
                lineHeight = 12.sp,
                letterSpacing = 0.6.sp,
                color = labelColor.copy(alpha = labelAlpha)
            )
        }
    }
}

