package com.example.mpfor200.navigation

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.mpfor200.LoginActivity
import com.example.mpfor200.screens.CameraScreen
import com.example.mpfor200.screens.CreatePostActivity
import com.example.mpfor200.screens.FeedAiActivity
import com.example.mpfor200.screens.FeedPostDetailActivity
import com.example.mpfor200.screens.FeedScreen
import com.example.mpfor200.screens.ProfileScreen
import com.example.mpfor200.tools.UserManager
import com.example.mpfor200.ui.glass.LiquidGlassSurface
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.catalog.components.LiquidBottomTab
import com.kyant.backdrop.catalog.components.LiquidBottomTabs
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.Motion
import com.example.mpfor200.ui.theme.Space

private data class NavTab(
    val label: String,
    val iconSelected: ImageVector,
    val iconIdle: ImageVector,
    val pageIndex: Int
)

/**
 * 底部导航条的视觉高度。
 *
 * 取原来「第二阶段」的尺寸（展开态 62dp × 0.93 ≈ 58dp）作为**常态**：
 * 不再随滚动在下沉/收起之间变档，所以这里直接把缩小后的尺寸定死。
 */
val NavBarHeight = 54.dp

/** 底部导航占用的总高度（含上下留白与系统手势区），内容需要预留这么多 */
val NavReservedSpace = NavBarHeight + Space.s * 2

/** 有独立页面的 Tab 索引（中间胶囊里的三项） */
private const val TAB_INDEX_FEED = 0
private const val TAB_INDEX_CAMERA = 1
private const val TAB_INDEX_PROFILE = 3

/**
 * 中间胶囊里的三个页面：首页、相机、我的。两侧分别是 AI 和添加作品。
 */
private val CENTER_TABS = listOf(
    NavTab("首页", Icons.Rounded.Home, Icons.Rounded.Home, TAB_INDEX_FEED),
    NavTab("相机", Icons.Rounded.CameraAlt, Icons.Rounded.CameraAlt, TAB_INDEX_CAMERA),
    NavTab("我的", Icons.Rounded.Person, Icons.Rounded.Person, TAB_INDEX_PROFILE)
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
    onLocalModeChanged: (Boolean) -> Unit = {},
    onCreatePost: () -> Unit = {}
) {
    val context = LocalContext.current
    val tabStateHolder = rememberSaveableStateHolder()
    // 「拍同款」请求：下标 + 序号（同一款连点两次也要能重新应用）
    var cameraStyleRequest by remember { mutableStateOf(-1) }
    var cameraStyleToken by remember { mutableStateOf(0) }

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
                    TAB_INDEX_FEED -> FeedScreen(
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
                        onCreatePost = onCreatePost,
                        onOverlayVisibilityChanged = { state.overlayOpen = it },
                        onLocalModeChanged = onLocalModeChanged,
                        onOpenCameraWithStyle = { styleIndex ->
                            // 拍同款：带上滤镜下标切到相机页
                            cameraStyleRequest = styleIndex
                            cameraStyleToken += 1
                            state.selectedTab = TAB_INDEX_CAMERA
                        }
                    )

                    TAB_INDEX_CAMERA -> CameraScreen(
                        innerPadding = contentPadding,
                        initialStyleIndex = cameraStyleRequest,
                        styleRequestToken = cameraStyleToken
                    )

                    TAB_INDEX_PROFILE -> ProfileScreen(
                        innerPadding = contentPadding,
                        onCreatePost = onCreatePost,
                        onPostClick = { state.onPostClick(it) }
                    )

                    else -> Unit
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
    val context = LocalContext.current
    var localMode by remember { mutableStateOf(false) }

    // 发布入口提到根组合：底栏里的发布按钮和页面内入口共用同一套逻辑
    val createPostLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            state.refreshToken++
            state.selectedTab = TAB_INDEX_FEED
        }
    }

    fun openCreatePost() {
        if (!UserManager.isLoggedIn) {
            context.startActivity(Intent(context, LoginActivity::class.java))
            return
        }
        createPostLauncher.launch(Intent(context, CreatePostActivity::class.java))
    }

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .layerBackdrop(pageBackdrop)
        ) {
            AppContent(
                state = state,
                navCompact = false,
                onLocalModeChanged = { localMode = it },
                onCreatePost = { openCreatePost() }
            )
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
                NavOverlay(
                    state = state,
                    backdrop = pageBackdrop,
                    onCreatePost = { openCreatePost() },
                    onOpenAi = {
                        context.startActivity(Intent(context, FeedAiActivity::class.java))
                    }
                )
            }
        }
    }
}

/**
 * 覆盖层：只画底部导航。它不在 layerBackdrop 里，因此不会被自己采样。
 *
 * 从左到右三块，都是常驻的液态玻璃：
 *   · 左：独立圆形按钮「AI 修图」
 *   · 中：胶囊「首页 / 相机 / 我的」，选中块会滑过去
 *   · 右：独立圆形按钮「添加」
 * 尺寸固定（取原来第二阶段缩小后的高度），不随滚动变档。
 */
@Composable
private fun NavOverlay(
    state: AppNavState,
    backdrop: LayerBackdrop,
    onCreatePost: () -> Unit,
    onOpenAi: () -> Unit
) {
    Box(
        Modifier
            .widthIn(max = 440.dp)
            .fillMaxWidth()
            .alpha(if (state.overlayOpen) 0f else 1f)
            // 只吃"底部"系统栏留白：横屏时左右各有导航栏 inset，
            // 用 navigationBarsPadding() 会把整条往一侧推，看起来就不居中了
            .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
            .padding(horizontal = 18.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GlassRoundButton(
                backdrop = backdrop,
                icon = Icons.Rounded.AutoAwesome,
                label = "AI 修图",
                accented = true,
                onClick = onOpenAi
            )
            GlassTabCapsule(
                state = state,
                backdrop = backdrop,
                modifier = Modifier.weight(1f)
            )
            GlassRoundButton(
                backdrop = backdrop,
                icon = Icons.Rounded.Add,
                label = "添加作品",
                onClick = onCreatePost
            )
        }
    }
}

/**
 * 左右两个独立的圆形按钮（AI 修图、添加作品）。
 *
 * 直径与导航条同高，正圆；玻璃边缘带一点彩色折射，和中间胶囊同一套材质。
 */
@Composable
private fun GlassRoundButton(
    backdrop: LayerBackdrop,
    icon: ImageVector,
    label: String,
    accented: Boolean = false,
    onClick: () -> Unit
) {
    val dark = AppColor.isDark
    LiquidGlassSurface(
        backdrop = backdrop,
        shape = CircleShape,
        tint = glassFill(dark),
        pressScale = 1.04f,
        lensRefraction = 11.dp,
        lensAmount = 25.dp,
        blurRadius = 2.dp,
        shadowElevation = 5.dp,
        isDark = dark,
        onClick = onClick,
        onClickLabel = label,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .size(NavBarHeight)
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = when {
                    accented && !dark -> AppColor.accent
                    else -> AppColor.textPrimary
                },
                modifier = Modifier.size(23.dp)
            )
        }
    }
}

/**
 * 三块玻璃共用一层轻染色，亮暗背景下都保留可辨认的图标。
 */
private fun glassFill(dark: Boolean): Color =
    if (dark) Color(0xFF16191E).copy(alpha = 0.50f) else Color(0xFFFFFCF9).copy(alpha = 0.43f)

/** 选中透镜用中性色区分，仍能透过它看到背景。 */
private fun pillFill(dark: Boolean): Color =
    if (dark) Color.White.copy(alpha = 0.14f) else Color(0xFF777D86).copy(alpha = 0.16f)

/**
 * 中间的胶囊导航，支持点击和横向拖动。
 */
@Composable
private fun GlassTabCapsule(
    state: AppNavState,
    backdrop: LayerBackdrop,
    modifier: Modifier = Modifier
) {
    val dark = AppColor.isDark
    fun handleTab(index: Int) {
        state.select(CENTER_TABS[index].pageIndex)
    }

    LiquidBottomTabs(
        selectedTabIndex = {
            CENTER_TABS.indexOfFirst { it.pageIndex == state.selectedTab }.coerceAtLeast(0)
        },
        onTabSelected = { handleTab(it) },
        backdrop = backdrop,
        tabsCount = CENTER_TABS.size,
        isDark = dark,
        accentColor = AppColor.accent,
        containerColor = glassFill(dark),
        barHeight = NavBarHeight,
        contentPadding = 6.dp,
        edgeInset = 6.dp,
        lensDepth = 12.dp,
        lensAmount = 27.dp,
        blurRadius = 2.dp,
        pillColor = pillFill(dark),
        modifier = modifier
    ) {
        CENTER_TABS.forEachIndexed { index, tab ->
            val isSelected = tab.pageIndex == state.selectedTab
            LiquidBottomTab(
                onClick = { handleTab(index) },
                modifier = Modifier.semantics { selected = isSelected }
            ) {
                Icon(
                    imageVector = if (isSelected) tab.iconSelected else tab.iconIdle,
                    contentDescription = tab.label,
                    // 图标加大加粗：24dp 实心，未选中只降一点透明度
                    modifier = Modifier.size(24.dp),
                    tint = if (isSelected) AppColor.textPrimary
                    else AppColor.textPrimary.copy(alpha = 0.78f)
                )
            }
        }
    }
}
