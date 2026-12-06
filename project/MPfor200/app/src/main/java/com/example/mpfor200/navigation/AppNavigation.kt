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
 * 底部导航条的视觉高度（不含系统手势区）。
 * 第一阶段要"高一点大一点"，所以给到 62dp；药丸高度靠 contentPadding 单独压，
 * 免得条变高以后药丸又被顶成 1:1 的正圆（62dp 高、contentPadding 7dp → 药丸 48dp 高、
 * 约 65dp 宽，仍是参考图那种横向椭圆）。
 */
val NavBarHeight = 62.dp

/** 底部导航占用的总高度（含上下留白与系统手势区），内容需要预留这么多 */
val NavReservedSpace = NavBarHeight + Space.s * 2

/** 有独立页面的 Tab 索引（其余是动作型 Tab） */
private const val TAB_INDEX_FEED = 0
private const val TAB_INDEX_CAMERA = 1
private const val TAB_INDEX_PROFILE = 3

private val TABS = listOf(
    NavTab("首页", Icons.Rounded.Home, Icons.Outlined.Home, TabTarget.Page(TAB_INDEX_FEED)),
    NavTab("相机", Icons.Rounded.CameraAlt, Icons.Outlined.CameraAlt, TabTarget.Page(TAB_INDEX_CAMERA)),
    NavTab("AI", Icons.Rounded.AutoAwesome, Icons.Outlined.AutoAwesome, TabTarget.Ai),
    NavTab("我的", Icons.Rounded.Person, Icons.Outlined.Person, TabTarget.Page(TAB_INDEX_PROFILE)),
    NavTab("添加", Icons.Rounded.Add, Icons.Rounded.Add, TabTarget.Create)
)

/** 底部导航的三个阶段，由滚动方向与距离驱动 */
enum class NavStage {
    /** 第一阶段：完整展开（静止 / 刚下滑） */
    EXPANDED,

    /** 第二阶段：略微下沉缩小，磨砂很淡、液态玻璃为主 */
    SUNK,

    /** 第三阶段：整条收起，只剩右下角的新增按钮 */
    COLLAPSED
}

/** 上滑累计多少 dp 后进入「下沉」阶段（onPreScroll 给的是像素，用前要乘 density） */
private const val SINK_START_DP = 12f

/**
 * 上滑累计多少 dp 后完全收起。
 * 这个值决定「第二阶段」能撑多久：给大一些，用户要连续滑很久才会收到只剩按钮。
 */
private const val SINK_COLLAPSE_DP = 420f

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
    // 滚动驱动导航条三阶段：上滑（内容往下翻）先下沉、再收起；下滑回展开
    var stage by remember { mutableStateOf(NavStage.EXPANDED) }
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

    // 进入本地页时把滚动收缩状态复位，离开后 FAB/顶栏能正常恢复
    LaunchedEffect(localMode) {
        if (localMode) {
            stage = NavStage.EXPANDED
        }
    }

    // 切换任意页面（点 Tab、拖指示器、发布成功回到首页……）都恢复常规导航条
    LaunchedEffect(state.selectedTab) {
        stage = NavStage.EXPANDED
    }
    val navDensity = LocalDensity.current.density
    val nestedScroll = remember {
        // onPreScroll 的 y 是像素，阈值按 dp 定义，这里换算一次
        val sinkStart = SINK_START_DP * navDensity
        val collapseAt = SINK_COLLAPSE_DP * navDensity
        object : NestedScrollConnection {
            /** 向上滑动累计（手指上推、内容往下翻） */
            private var down = 0f

            /** 向下滑动累计（手指下拉） */
            private var up = 0f

            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                // 地图页不参与导航的收起/展开：那里拖地图、滚卡片正文都很频繁，
                // 一旦把顶栏收起来，整块地图会顶到状态栏里，观感很跳
                if (localMode) return Offset.Zero
                val y = available.y
                if (y < -0.5f) {
                    down += -y
                    up = 0f
                    // 三阶段：先下沉，再继续上滑就收起
                    if (down > collapseAt) {
                        stage = NavStage.COLLAPSED
                    } else if (down > sinkStart) {
                        stage = NavStage.SUNK
                    }
                } else if (y > 0.5f) {
                    up += y
                    down = 0f
                    // 只要开始下拉就回到展开
                    if (up > 12f) {
                        stage = NavStage.EXPANDED
                    }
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
            AppContent(
                state = state,
                navCompact = stage != NavStage.EXPANDED,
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
                    stage = stage,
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
 * 发布按钮就画在这里（不是页面里的悬浮 FAB），这样它和导航条同属一层：
 *   · 收起态：导航条右侧独立的圆形按钮（+）
 *   · 展开态：导航条回到常规宽度，按钮向右上"长"成圆角矩形并显示文字
 */
@Composable
fun NavOverlay(
    state: AppNavState,
    backdrop: LayerBackdrop,
    stage: NavStage = NavStage.EXPANDED,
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
        // 第一 / 第二阶段：常规导航条（第二阶段会下沉缩小）
        // 收起动画给足时长：一边缩小、一边向右收、一边淡出，视觉上"并进"右下角那个圆
        AnimatedVisibility(
            visible = stage != NavStage.COLLAPSED,
            enter = fadeIn(tween(240)) + scaleIn(
                animationSpec = spring(dampingRatio = 0.78f, stiffness = 360f),
                initialScale = 0.86f,
                transformOrigin = TransformOrigin(1f, 0.5f)
            ),
            exit = fadeOut(tween(300)) + scaleOut(
                animationSpec = spring(dampingRatio = 0.62f, stiffness = 300f),
                targetScale = 0.55f,
                transformOrigin = TransformOrigin(1f, 0.5f)
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            GlassNavigationBar(
                state = state,
                backdrop = backdrop,
                stage = stage,
                onTabSelected = onTabSelected,
                onOpenAi = onOpenAi,
                onCreatePost = onCreatePost
            )
        }

        // 第三阶段：整条合并成右侧一个圆形「添加作品」
        AnimatedVisibility(
            visible = stage == NavStage.COLLAPSED,
            enter = fadeIn(tween(220)) + scaleIn(
                animationSpec = spring(dampingRatio = 0.6f, stiffness = 300f),
                initialScale = 0.45f,
                transformOrigin = TransformOrigin(1f, 0.5f)
            ),
            exit = fadeOut(tween(160)) + scaleOut(
                animationSpec = spring(dampingRatio = 0.8f, stiffness = 420f),
                targetScale = 0.55f,
                transformOrigin = TransformOrigin(1f, 0.5f)
            ),
            modifier = Modifier.align(Alignment.CenterEnd)
        ) {
            CircleAddButton(backdrop = backdrop, onClick = onCreatePost)
        }
    }
}

/**
 * 收起态的圆形「添加作品」按钮。
 *
 * 上滑浏览时整条导航合并成这一个圆：直径与导航条同高，
 * 贴在右侧（原「添加」Tab 的位置），边缘带彩色折射。
 */
@Composable
private fun CircleAddButton(
    backdrop: LayerBackdrop,
    onClick: () -> Unit
) {
    LiquidGlassSurface(
        backdrop = backdrop,
        shape = RoundedCornerShape(percent = 50),
        tint = if (AppColor.isDark) Color(0xFF121214).copy(alpha = 0.62f)
        else Color.White.copy(alpha = 0.58f),
        pressScale = 1.08f,
        // 圆形面积小，折射给太大会在边缘糊出一圈彩虹色斑，收小一些
        lensRefraction = 7.dp,
        lensAmount = 14.dp,
        chromaticAberration = true,
        shadowElevation = 10.dp,
        onClick = onClick,
        onClickLabel = "添加作品",
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .size(NavBarHeight)
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = "添加作品",
                tint = AppColor.accent,
                modifier = Modifier.size(26.dp)
            )
        }
    }
}

/**
 * 液态玻璃导航栏。
 *
 * 一个关键取舍：不再自己画"选中色块"。选中的颜色来自那块隐藏的 accent 副本，
 * 由指示器玻璃采样出来——所以颜色只出现在玻璃里，边缘、模糊、折射都是真的。
 */
@Composable
private fun GlassNavigationBar(
    state: AppNavState,
    backdrop: LayerBackdrop,
    stage: NavStage = NavStage.EXPANDED,
    onTabSelected: (Int) -> Unit = {},
    onOpenAi: () -> Unit = {},
    onCreatePost: () -> Unit = {}
) {
    val dark = AppColor.isDark
    val sunk = stage == NavStage.SUNK

    /** 点击一个 Tab：页面型切页面，动作型走各自入口 */
    fun handleTab(index: Int) {
        onTabSelected(index)
        when (val target = TABS[index].target) {
            is TabTarget.Page -> state.select(target.index)
            TabTarget.Ai -> onOpenAi()
            TabTarget.Create -> onCreatePost()
        }
    }
    // 缩小态改成"磨砂更浓 + 折射更浅"，并且平滑过渡，避免切换瞬间闪一下
    val containerColor by animateColorAsState(
        // 第二阶段磨砂很淡（几乎只剩液态玻璃），第一阶段磨砂适中
        targetValue = when {
            dark && sunk -> Color(0xFF121214).copy(alpha = 0.30f)
            dark -> Color(0xFF121214).copy(alpha = 0.48f)
            sunk -> Color.White.copy(alpha = 0.24f)
            else -> Color.White.copy(alpha = 0.50f)
        },
        animationSpec = tween(Motion.normal),
        label = "nav_container_color"
    )
    // 边缘折射厚度 / 位移量：整体加大，玻璃边缘和背景扭曲更明显
    val lensDepth by animateDpAsState(
        targetValue = if (sunk) 20.dp else 16.dp,
        animationSpec = tween(Motion.normal),
        label = "nav_lens_depth"
    )
    val lensAmount by animateDpAsState(
        targetValue = if (sunk) 60.dp else 48.dp,
        animationSpec = tween(Motion.normal),
        label = "nav_lens_amount"
    )
    val navBlur by animateDpAsState(
        // 磨砂：展开档适中，下沉档几乎去掉（以液态折射为主）
        targetValue = if (sunk) 2.dp else 9.dp,
        animationSpec = tween(Motion.normal),
        label = "nav_blur"
    )
    // 第二阶段：整条略微下沉 + 缩小
    val navScale by animateFloatAsState(
        targetValue = if (sunk) 0.93f else 1f,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 420f),
        label = "nav_stage_scale"
    )
    val navOffset by animateDpAsState(
        targetValue = if (sunk) 6.dp else 0.dp,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 420f),
        label = "nav_stage_offset"
    )
    LiquidBottomTabs(
        selectedTabIndex = { state.selectedTab },
        onTabSelected = { handleTab(it) },
        backdrop = backdrop,
        tabsCount = TABS.size,
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = navScale
                scaleY = navScale
                translationY = navOffset.toPx()
            },
        isDark = dark,
        accentColor = AppColor.accent,
        containerColor = containerColor,
        lensDepth = lensDepth,
        lensAmount = lensAmount,
        blurRadius = navBlur,
        barHeight = NavBarHeight,
        // 条变高了，药丸高度单独压到 48dp，保持横向椭圆的比例
        contentPadding = 7.dp,
        edgeInset = 6.dp
    ) {
        // 只留图标（底部文字按需求去掉），选中态用品牌色区分
        val unselectedIcon = if (dark) Color.White.copy(alpha = 0.80f) else AppColor.textSecondary

        TABS.forEachIndexed { index, tab ->
            LiquidBottomTab(
                onClick = { handleTab(index) }
            ) {
                // 只有页面型 Tab 会有"选中"态；AI / 添加 是动作入口，恒为未选中
                val pageIndex = (tab.target as? TabTarget.Page)?.index
                val selected = pageIndex != null && pageIndex == state.selectedTab
                Icon(
                    imageVector = if (selected) tab.iconSelected else tab.iconIdle,
                    contentDescription = tab.label,
                    modifier = Modifier.size(23.dp),
                    tint = if (selected) AppColor.accent else unselectedIcon
                )
            }
        }
    }
}
