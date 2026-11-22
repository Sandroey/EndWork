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
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.rounded.Add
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
    onLocalModeChanged: (Boolean) -> Unit = {},
    onCreatePost: () -> Unit = {}
) {
    val context = LocalContext.current
    val tabStateHolder = rememberSaveableStateHolder()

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
                        onLocalModeChanged = onLocalModeChanged
                    )

                    1 -> CameraScreen(innerPadding = contentPadding)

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
    // 下滑（内容向上滚）时收起底栏，上滑（内容向下滚）时恢复
    var compact by remember { mutableStateOf(false) }
    // 发布按钮：下滑展开成圆角矩形，上划收回成圆形（默认圆形）
    var postExpanded by remember { mutableStateOf(false) }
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
            compact = false
            postExpanded = false
        }
    }

    // 切换任意页面（点 Tab、拖指示器、发布成功回到首页……）都把发布按钮收回圆形，
    // 否则展开的圆角矩形会一直挂在新页面上
    LaunchedEffect(state.selectedTab) {
        compact = false
        postExpanded = false
    }
    val nestedScroll = remember {
        object : NestedScrollConnection {
            private var down = 0f
            private var up = 0f

            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val y = available.y
                if (y < -0.5f) {
                    down += -y
                    up = 0f
                    // 上划阅读：底栏变小，发布按钮收回成圆形
                    if (down > 24f) {
                        compact = true
                        postExpanded = false
                    }
                } else if (y > 0.5f) {
                    up += y
                    down = 0f
                    // 下滑：底栏展开到常规尺寸，发布按钮展开成圆角矩形
                    if (up > 18f) {
                        compact = false
                        postExpanded = true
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
                navCompact = compact,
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
                    compact = compact,
                    postExpanded = postExpanded,
                    onCreatePost = {
                        // 点击发布：按钮先收回圆形，再开页面
                        postExpanded = false
                        openCreatePost()
                    },
                    onTabSelected = { postExpanded = false }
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
    compact: Boolean = false,
    postExpanded: Boolean = false,
    onCreatePost: () -> Unit = {},
    onTabSelected: (Int) -> Unit = {}
) {
    val navScale by animateFloatAsState(
        targetValue = if (compact) 0.85f else 1f,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 380f),
        label = "nav_compact"
    )
    // 收起态给右侧圆形按钮让出位置：直接把导航条的可用宽度收窄，
    // 不能用平移 —— 平移会把左边（首页）推出屏幕。
    // 注意夹到 >= 0：弹簧回弹会冲过 0，padding 收到负数会抛
    // IllegalArgumentException("Padding must be non-negative") 直接崩。
    val gapState by animateDpAsState(
        targetValue = if (postExpanded) 0.dp else PostButtonSize + Space.m,
        animationSpec = spring(dampingRatio = 0.92f, stiffness = 380f),
        label = "nav_gap"
    )
    val gap = gapState.coerceAtLeast(0.dp)

    Box(
        Modifier
            .fillMaxWidth()
            .alpha(if (state.overlayOpen) 0f else 1f)
            // 只吃"底部"系统栏留白：横屏时左右各有导航栏 inset，
            // 用 navigationBarsPadding() 会把整条往一侧推，看起来就不居中了
            .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
            .padding(horizontal = 18.dp, vertical = 10.dp)
    ) {
        // 缩放作用在"导航条 + 按钮"这一整行上：两者同高、同心，一起缩放才不会一大一小、
        // 上下错位。锚点必须取水平中点 —— 取右端的话缩小后整条会往右边挤，
        // 左边空出一大块，看起来像没对齐的 bug。
        Box(
            Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    scaleX = navScale
                    scaleY = navScale
                    transformOrigin = TransformOrigin(0.5f, 1f)
                }
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(end = gap)
            ) {
                GlassNavigationBar(
                    state = state,
                    backdrop = backdrop,
                    frosted = compact,
                    onTabSelected = onTabSelected
                )
            }

            PostEntryButton(
                backdrop = backdrop,
                expanded = postExpanded,
                onClick = onCreatePost,
                modifier = Modifier.align(Alignment.CenterEnd)
            )
        }
    }
}

/** 发布按钮的圆形直径：与导航条同高，收起时两者边缘和中心都对得上 */
private val PostButtonSize = NavBarHeight

/** 展开后圆角矩形的宽度 */
private val PostButtonExpandedWidth = 140.dp

/**
 * 发布入口：圆形（+）↔ 圆角矩形（文字）。
 *
 * 位置固定贴在导航条最右侧，展开靠两层动画叠加：
 *   · 宽度/圆角：48dp 圆 → 116dp、圆角 24dp → 16dp 的圆角矩形
 *   · 纵向位移：向上抬起一个导航条高度，落到原来悬浮按钮的位置
 */
@Composable
private fun PostEntryButton(
    backdrop: LayerBackdrop,
    expanded: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val spec = spring<androidx.compose.ui.unit.Dp>(dampingRatio = 0.76f, stiffness = 360f)
    val widthState by animateDpAsState(
        targetValue = if (expanded) PostButtonExpandedWidth else PostButtonSize,
        animationSpec = spec,
        label = "post_width"
    )
    // 弹簧回弹可能冲出边界，夹一下：尺寸为负同样会崩
    val width = widthState.coerceIn(PostButtonSize, PostButtonExpandedWidth)
    val lift by animateDpAsState(
        targetValue = if (expanded) -(NavBarHeight + Space.m) else 0.dp,
        animationSpec = spec,
        label = "post_lift"
    )
    val corner by animateDpAsState(
        targetValue = if (expanded) Radius.xl else PostButtonSize / 2,
        animationSpec = spec,
        label = "post_corner"
    )
    val iconAlpha by animateFloatAsState(
        targetValue = if (expanded) 0f else 1f,
        animationSpec = tween(Motion.fast),
        label = "post_icon_alpha"
    )
    val labelAlpha by animateFloatAsState(
        targetValue = if (expanded) 1f else 0f,
        animationSpec = tween(Motion.normal),
        label = "post_label_alpha"
    )
    val dark = AppColor.isDark

    LiquidGlassSurface(
        backdrop = backdrop,
        shape = RoundedCornerShape(corner),
        // 圆形态压在照片上：白玻璃 + 描边最通透（和原来的悬浮按钮一致）；
        // 展开成文字按钮后经常压在白色卡片上，白玻璃会整块隐形，所以换成品牌色打底。
        tint = when {
            dark -> Color(0xFF121214).copy(alpha = 0.56f)
            expanded -> AppColor.accent.copy(alpha = 0.18f)
            else -> Color.White.copy(alpha = 0.42f)
        },
        pressScale = 1.06f,
        lensRefraction = 8.dp,
        lensAmount = 18.dp,
        shadowElevation = 8.dp,
        onClick = onClick,
        onClickLabel = "新建帖子",
        modifier = modifier
            .graphicsLayer { translationY = lift.toPx() }
            .size(width = width, height = PostButtonSize)
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = null,
                tint = AppColor.accent,
                modifier = Modifier
                    .size(26.dp)
                    .alpha(iconAlpha)
            )
            Text(
                text = "新建帖子",
                style = MaterialTheme.typography.labelMedium,
                fontSize = 15.sp,
                letterSpacing = 0.4.sp,
                color = AppColor.accent,
                maxLines = 1,
                modifier = Modifier.alpha(labelAlpha)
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
    frosted: Boolean = false,
    onTabSelected: (Int) -> Unit = {}
) {
    val dark = AppColor.isDark
    // 缩小态改成"磨砂更浓 + 折射更浅"，并且平滑过渡，避免切换瞬间闪一下
    val containerColor by animateColorAsState(
        targetValue = when {
            dark && frosted -> Color(0xFF121214).copy(alpha = 0.62f)
            dark -> Color(0xFF121214).copy(alpha = 0.46f)
            frosted -> Color.White.copy(alpha = 0.72f)
            else -> Color.White.copy(alpha = 0.42f)
        },
        animationSpec = tween(Motion.normal),
        label = "nav_container_color"
    )
    val lensDepth by animateDpAsState(
        targetValue = if (frosted) 5.dp else 12.dp,
        animationSpec = tween(Motion.normal),
        label = "nav_lens_depth"
    )
    val lensAmount by animateDpAsState(
        targetValue = if (frosted) 12.dp else 40.dp,
        animationSpec = tween(Motion.normal),
        label = "nav_lens_amount"
    )
    val navBlur by animateDpAsState(
        targetValue = if (frosted) 14.dp else 0.dp,
        animationSpec = tween(Motion.normal),
        label = "nav_blur"
    )
    LiquidBottomTabs(
        selectedTabIndex = { state.selectedTab },
        onTabSelected = {
            // 切 Tab（含"相机"）时把发布按钮收回圆形
            onTabSelected(it)
            state.select(it)
        },
        backdrop = backdrop,
        tabsCount = TABS.size,
        modifier = Modifier.fillMaxWidth(),
        isDark = dark,
        accentColor = AppColor.accent,
        containerColor = containerColor,
        lensDepth = lensDepth,
        lensAmount = lensAmount,
        blurRadius = navBlur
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
            LiquidBottomTab(
                onClick = {
                    // 单个 Tab 的点击不走 LiquidBottomTabs.onTabSelected，这里也要通知外层，
                    // 否则展开的发布按钮不会收回圆形
                    onTabSelected(index)
                    state.select(index)
                }
            ) {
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
