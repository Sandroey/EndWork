package com.example.mpfor200.navigation

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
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
import com.example.mpfor200.ui.theme.Alpha
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.FontSize
import com.example.mpfor200.ui.theme.GlassRole
import com.example.mpfor200.ui.theme.Motion
import com.example.mpfor200.ui.theme.Radius
import com.example.mpfor200.ui.theme.Space
import kotlin.math.roundToInt

/** 导航项的行为：切页面 / 打开 AI / 新建作品 */
private sealed interface TabTarget {
    data class Page(val index: Int) : TabTarget
    data object Ai : TabTarget
    data object Create : TabTarget
}

private data class NavTab(
    val label: String,
    val iconSelected: ImageVector,
    val iconIdle: ImageVector,
    val target: TabTarget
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
 * 中间胶囊里的三项：首页 / AI / 我的。
 * 相机与添加不在这里 —— 它们是左右两个独立的圆形按钮。
 */
private val CENTER_TABS = listOf(
    NavTab("首页", Icons.Rounded.Home, Icons.Outlined.Home, TabTarget.Page(TAB_INDEX_FEED)),
    NavTab("AI", Icons.Rounded.AutoAwesome, Icons.Outlined.AutoAwesome, TabTarget.Ai),
    NavTab("我的", Icons.Rounded.Person, Icons.Outlined.Person, TabTarget.Page(TAB_INDEX_PROFILE))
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

                    1 -> CameraScreen(
                        innerPadding = contentPadding,
                        initialStyleIndex = cameraStyleRequest,
                        styleRequestToken = cameraStyleToken
                    )

                    else -> ProfileScreen(
                        innerPadding = contentPadding,
                        onCreatePost = onCreatePost,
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
    val context = LocalContext.current
    var localMode by remember { mutableStateOf(false) }

    // 发布入口提到根组合：底栏里的发布按钮和页面内入口共用同一套逻辑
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
                    },
                    onTabSelected = {}
                )
            }
        }
    }
}

/**
 * 覆盖层：只画底部导航。它不在 layerBackdrop 里，因此不会被自己采样。
 *
 * 从左到右三块，都是常驻的液态玻璃：
 *   · 左：独立圆形按钮「拍照」
 *   · 中：胶囊「首页 / AI / 我的」，选中块会滑过去
 *   · 右：独立圆形按钮「添加」
 * 尺寸固定（取原来第二阶段缩小后的高度），不随滚动变档。
 */
@Composable
fun NavOverlay(
    state: AppNavState,
    backdrop: LayerBackdrop,
    onCreatePost: () -> Unit = {},
    onOpenAi: () -> Unit = {},
    onTabSelected: (Int) -> Unit = {}
) {
    Box(
        Modifier
            .fillMaxWidth()
            .alpha(if (state.overlayOpen) 0f else 1f)
            // 只吃"底部"系统栏留白：横屏时左右各有导航栏 inset，
            // 用 navigationBarsPadding() 会把整条往一侧推，看起来就不居中了
            .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
            .padding(horizontal = 18.dp, vertical = 10.dp)
    ) {
        // 左右两个圆贴在两侧（保持原来的位置），只把中间胶囊拉长
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            GlassRoundButton(
                backdrop = backdrop,
                icon = Icons.Rounded.CameraAlt,
                label = "拍照",
                onClick = {
                    onTabSelected(TAB_INDEX_CAMERA)
                    state.select(TAB_INDEX_CAMERA)
                }
            )
            GlassTabCapsule(
                state = state,
                backdrop = backdrop,
                onOpenAi = onOpenAi,
                onTabSelected = onTabSelected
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
 * 左右两个独立的圆形按钮（拍照 / 添加）。
 *
 * 直径与导航条同高，正圆；玻璃边缘带一点彩色折射，和中间胶囊同一套材质。
 */
@Composable
private fun GlassRoundButton(
    backdrop: LayerBackdrop,
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    val dark = AppColor.isDark
    LiquidGlassSurface(
        backdrop = backdrop,
        shape = CircleShape,
        // 圆面积小、采样到的背景更杂，白底给得比胶囊实一点才不会发灰
        tint = if (dark) Color(0xFF1C1C1E).copy(alpha = 0.60f) else Color.White.copy(alpha = 0.62f),
        pressScale = 1.05f,
        lensRefraction = 10.dp,
        lensAmount = 22.dp,
        blurRadius = 4.dp,
        chromaticAberration = true,
        shadowElevation = 8.dp,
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
                    dark -> Color.White
                    icon == Icons.Rounded.CameraAlt -> AppColor.accent
                    else -> Color(0xFF1C1C1E)
                },
                modifier = Modifier.size(23.dp)
            )
        }
    }
}

/**
 * 胶囊和圆形按钮共用的玻璃底色。
 *
 * 取原来「展开态」的浓度（0.5 左右）：下沉态那档（0.24）在浅色照片上几乎看不见边界，
 * 图标会"浮"在内容里；常驻底栏需要始终能分辨出边界，所以不跟着尺寸一起缩小。
 */
private fun glassFill(dark: Boolean): Color =
    if (dark) Color(0xFF1C1C1E).copy(alpha = 0.55f) else Color.White.copy(alpha = 0.44f)

/** 药丸（选中块）：参考图里就是一块浅灰实心 */
private fun pillFill(dark: Boolean): Color =
    if (dark) Color.White.copy(alpha = 0.16f) else Color(0xFFE6E6E8)

/**
 * 中间的胶囊导航：首页 / AI / 我的。
 *
 * 药丸用浅灰实心块（对齐参考图），按住可以横向拖动在两个 Tab 之间滑。
 */
@Composable
private fun GlassTabCapsule(
    state: AppNavState,
    backdrop: LayerBackdrop,
    onOpenAi: () -> Unit,
    onTabSelected: (Int) -> Unit
) {
    val dark = AppColor.isDark
    val capsuleWidth = 224.dp

    fun handleTab(index: Int) {
        onTabSelected(index)
        when (val target = CENTER_TABS[index].target) {
            is TabTarget.Page -> state.select(target.index)
            TabTarget.Ai -> onOpenAi()
            else -> Unit
        }
    }

    // 用仓库里那套 Kyant 组件：药丸是真实玻璃透镜，可以按住横向拖动；
    // 这里只把外形换成苹果式连续圆角、药丸换成参考图的浅灰实心。
    LiquidBottomTabs(
        selectedTabIndex = {
            CENTER_TABS.indexOfFirst { tab ->
                (tab.target as? TabTarget.Page)?.index == state.selectedTab
            }.coerceAtLeast(0)
        },
        onTabSelected = { handleTab(it) },
        backdrop = backdrop,
        tabsCount = CENTER_TABS.size,
        isDark = dark,
        accentColor = AppColor.accent,
        containerColor = glassFill(dark),
        barHeight = NavBarHeight,
        contentPadding = 8.dp,
        edgeInset = 8.dp,
        // 液态折射：几乎不磨砂，靠边缘折射把背景"弯"进去，带色散
        lensDepth = 14.dp,
        lensAmount = 32.dp,
        // 只留一点点磨砂：太多就变"毛玻璃"，完全没有又看不清图标
        blurRadius = 3.dp,
        containerShape = RoundedCornerShape(percent = 50),
        indicatorShapeOverride = RoundedCornerShape(percent = 50),
        pillColor = pillFill(dark),
        modifier = Modifier
            .width(capsuleWidth)
            .height(NavBarHeight)
    ) {
        CENTER_TABS.forEachIndexed { index, tab ->
            val pageIndex = (tab.target as? TabTarget.Page)?.index
            val selected = pageIndex != null && pageIndex == state.selectedTab
            LiquidBottomTab(onClick = { handleTab(index) }) {
                Icon(
                    imageVector = if (selected) tab.iconSelected else tab.iconIdle,
                    contentDescription = tab.label,
                    modifier = Modifier.size(21.dp),
                    tint = if (dark) Color.White else Color(0xFF1C1C1E)
                )
            }
        }
    }
}
