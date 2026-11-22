package com.example.mpfor200.navigation

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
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
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.catalog.components.LiquidBottomTab
import com.kyant.backdrop.catalog.components.LiquidBottomTabs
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
fun AppContent(
    state: AppNavState,
    navCompact: Boolean = false,
    onLocalModeChanged: (Boolean) -> Unit = {}
) {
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
                        navCompact = navCompact,
                        externalRefreshToken = state.refreshToken,
                        onOpenPost = { postId ->
                            context.startActivity(
                                Intent(context, FeedPostDetailActivity::class.java).apply {
                                    putExtra(FeedPostDetailActivity.EXTRA_POST_ID, postId)
                                }
                            )
                        },
                        onCreatePost = { openCreatePost() },
                        onOverlayVisibilityChanged = { state.overlayOpen = it },
                        onLocalModeChanged = onLocalModeChanged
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
 * 根组合。页面内容先录进 [rememberLayerBackdrop]，底栏再用 [drawBackdrop] 去"看"它 ——
 * 这样玻璃折射的是真实内容，而不是一张截图或复制出来的图标。
 *
 * 整个界面只有一个 ComposeView：不再需要 contentView / native glass / overlayView 三层。
 */
@Composable
fun AppRoot(state: AppNavState) {
    val pageBackdrop = rememberLayerBackdrop()
    // 下滑（内容向上滚）时收起底栏，上滑（内容向下滚）时恢复
    var compact by remember { mutableStateOf(false) }
    var localMode by remember { mutableStateOf(false) }
    val nestedScroll = remember {
        object : NestedScrollConnection {
            private var down = 0f
            private var up = 0f

            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val y = available.y
                if (y < -0.5f) {
                    down += -y
                    up = 0f
                    if (down > 24f) compact = true
                } else if (y > 0.5f) {
                    up += y
                    down = 0f
                    if (up > 18f) compact = false
                }
                return Offset.Zero
            }
        }
    }
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .layerBackdrop(pageBackdrop)
                .nestedScroll(nestedScroll)
        ) {
            AppContent(state, compact, onLocalModeChanged = { localMode = it })
        }
        Box(
            Modifier.fillMaxSize(),
            contentAlignment = Alignment.BottomCenter
        ) {
            AnimatedVisibility(
                visible = !localMode,
                enter = slideInVertically(
                    animationSpec = spring(dampingRatio = 0.82f, stiffness = 380f),
                    initialOffsetY = { it }
                ) + fadeIn(tween(180)),
                exit = slideOutVertically(
                    animationSpec = spring(dampingRatio = 0.9f, stiffness = 420f),
                    targetOffsetY = { it }
                ) + fadeOut(tween(140)),
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                NavOverlay(state, pageBackdrop, compact)
            }
        }
    }
}

/**
 * 覆盖层：只画底部导航。它不在 layerBackdrop 里，因此不会被自己采样。
 */
@Composable
fun NavOverlay(state: AppNavState, backdrop: LayerBackdrop, compact: Boolean = false) {
    val navScale by animateFloatAsState(
        targetValue = if (compact) 0.85f else 1f,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 380f),
        label = "nav_compact"
    )
    Box(
        Modifier
            .fillMaxWidth()
            .alpha(if (state.overlayOpen) 0f else 1f)
            .navigationBarsPadding()
            .padding(horizontal = 18.dp, vertical = 10.dp)
            .graphicsLayer {
                scaleX = navScale
                scaleY = navScale
                transformOrigin = TransformOrigin(0.5f, 1f)
            }
    ) {
        GlassNavigationBar(state = state, backdrop = backdrop)
    }
}

/**
 * 液态玻璃导航栏。
 *
 * 一个关键取舍：不再自己画"选中色块"。选中的颜色来自那块隐藏的 accent 副本，
 * 由指示器玻璃采样出来——所以颜色只出现在玻璃里，边缘、模糊、折射都是真的。
 */
@Composable
private fun GlassNavigationBar(state: AppNavState, backdrop: LayerBackdrop) {
    val dark = AppColor.isDark
    LiquidBottomTabs(
        selectedTabIndex = { state.selectedTab },
        onTabSelected = { state.select(it) },
        backdrop = backdrop,
        tabsCount = TABS.size,
        modifier = Modifier.fillMaxWidth(),
        isDark = dark,
        accentColor = AppColor.accent,
        containerColor = if (dark) Color(0xFF121214).copy(alpha = 0.46f)
        else Color.White.copy(alpha = 0.42f)
    ) {
        // 浅色：所有文字保持黑色，只有透镜里的副本是蓝色；
        // 深色：文字全白，透镜里是亮的品牌蓝。
        val textBase = if (dark) Color.White else AppColor.textPrimary
        val unselectedText = textBase.copy(alpha = if (dark) 0.86f else 0.84f)
        val unselectedIcon = if (dark) Color.White.copy(alpha = 0.78f) else AppColor.textSecondary
        // 深色下不要给黑字加黑阴影，否则白字会被压成灰色
        val labelShadow: Shadow? = if (dark) null else {
            Shadow(color = Color.White.copy(alpha = 0.55f), offset = Offset.Zero, blurRadius = 5f)
        }

        TABS.forEachIndexed { index, tab ->
            LiquidBottomTab(onClick = { state.select(index) }) {
                val selected = index == state.selectedTab
                Icon(
                    imageVector = if (selected) tab.iconSelected else tab.iconIdle,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    tint = if (selected) AppColor.accent else unselectedIcon
                )
                Text(
                    text = tab.label,
                    style = MaterialTheme.typography.labelSmall.copy(shadow = labelShadow),
                    fontSize = FontSize.caption,
                    lineHeight = 12.sp,
                    letterSpacing = 0.6.sp,
                    color = if (selected) textBase else unselectedText
                )
            }
        }
    }
}
