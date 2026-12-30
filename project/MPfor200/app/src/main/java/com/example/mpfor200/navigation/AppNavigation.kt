package com.example.mpfor200.navigation

import android.app.Activity
import android.app.ActivityOptions
import android.content.Intent
import android.os.Build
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
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.mpfor200.ui.effects.AuthCelebrationHost
import com.example.mpfor200.ui.effects.LocalAuthCelebrationLauncher
import com.example.mpfor200.ui.effects.launchLoginWithCelebration
import com.example.mpfor200.screens.CameraScreen
import com.example.mpfor200.screens.CreatePostActivity
import com.example.mpfor200.screens.FeedAiActivity
import com.example.mpfor200.screens.FeedPostDetailActivity
import com.example.mpfor200.screens.FeedSearchActivity
import com.example.mpfor200.screens.FeedScreen
import com.example.mpfor200.screens.ProfileScreen
import com.example.mpfor200.screens.map.MapFeedNavOwnerGate
import com.example.mpfor200.screens.map.mapRootNavVisible
import com.example.mpfor200.tools.UserManager
import com.example.mpfor200.ui.glass.sweep.SweepCapture
import com.example.mpfor200.ui.glass.sweep.SweepHandoff
import com.example.mpfor200.ui.glass.sweep.SweepLaunch
import com.example.mpfor200.ui.glass.sweep.findActivity
import com.example.mpfor200.ui.glass.LiquidGlassSurface
import com.example.mpfor200.ui.haptics.AppHaptics
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.catalog.components.LiquidBottomTab
import com.kyant.backdrop.catalog.components.LiquidBottomTabs
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.Motion
import com.example.mpfor200.ui.theme.Space
import kotlin.math.min
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
    val rootAuthLauncher = LocalAuthCelebrationLauncher.current
    val tabStateHolder = rememberSaveableStateHolder()
    val feedNavOwner = remember { MapFeedNavOwnerGate() }
    val latestLocalModeChanged by rememberUpdatedState(onLocalModeChanged)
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
                CompositionLocalProvider(LocalAuthCelebrationLauncher provides
                    rootAuthLauncher.takeIf { state.selectedTab == tab }) {
                when (tab) {
                    TAB_INDEX_FEED -> {
                        val owner = remember { Any() }
                        DisposableEffect(owner) {
                            feedNavOwner.claim(owner)
                            latestLocalModeChanged(false)
                            onDispose {
                                if (feedNavOwner.release(owner)) latestLocalModeChanged(false)
                            }
                        }
                        FeedScreen(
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
                            // 顶栏搜索入口：以前这个回调没人传，按钮是死的（页面存在但进不去）
                            onOpenSearch = {
                                context.startActivity(Intent(context, FeedSearchActivity::class.java))
                            },
                            onOverlayVisibilityChanged = { state.overlayOpen = it },
                            onLocalModeChanged = { hidden ->
                                if (feedNavOwner.accepts(owner, state.selectedTab == TAB_INDEX_FEED))
                                    latestLocalModeChanged(hidden)
                            },
                            onOpenCameraWithStyle = { styleIndex ->
                                // 拍同款：带上滤镜下标切到相机页
                                cameraStyleRequest = styleIndex
                                cameraStyleToken += 1
                                state.selectedTab = TAB_INDEX_CAMERA
                            }
                        )
                    }

                    TAB_INDEX_CAMERA -> CameraScreen(
                        innerPadding = contentPadding,
                        initialStyleIndex = cameraStyleRequest,
                        styleRequestToken = cameraStyleToken,
                        isCurrentSurface = { state.selectedTab == TAB_INDEX_CAMERA }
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
}

/**
 * 根组合。页面内容先录进 [rememberLayerBackdrop]，底栏再用 [drawBackdrop] 去"看"它 ——
 * 这样玻璃折射的是真实内容，而不是一张截图或复制出来的图标。
 *
 * 整个界面只有一个 ComposeView：不再需要 contentView / native glass / overlayView 三层。
 */
@Composable
fun AppRoot(state: AppNavState) = AuthCelebrationHost(
    routeKey = state.selectedTab,currentRoute = { state.selectedTab }
) { AppRootContent(state) }

@Composable
private fun AppRootContent(state: AppNavState) {
    val pageBackdrop = rememberLayerBackdrop()
    val context = LocalContext.current
    val loginLauncher = LocalAuthCelebrationLauncher.current
    // 转场用：等截图落地再起 Activity
    val scope = rememberCoroutineScope()
    val dark = AppColor.isDark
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
            launchLoginWithCelebration(context,loginLauncher)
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
                visible = mapRootNavVisible(state.selectedTab == TAB_INDEX_FEED, localMode),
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
                    onOpenAi = { at, shortSide ->
                        // 防连点：一波没走完，第二次按不生效
                        if (SweepLaunch.tryStart()) {
                            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                                // 没有 RuntimeShader：不播波，直接进（和网页无 WebGL2 时一致）
                                SweepLaunch.release()
                                context.startActivity(Intent(context, FeedAiActivity::class.java))
                            } else {
                                // 极端情况：按下时没抓（比如代码触发），这里补一次
                                if (!SweepHandoff.hasFresh() && !SweepCapture.busy) {
                                    val activity = context.findActivity()
                                    if (activity != null) {
                                        SweepCapture.capture(activity, at, shortSide / 2f, dark) { frame ->
                                            if (frame != null) SweepHandoff.put(frame)
                                        }
                                    }
                                }
                                // **等截图落地再切页面**。快点点时抬手离按下只有几毫秒，
                                // 抢在截图之前 startActivity，新窗口第一帧就没有截图垫底 —— 会闪一下。
                                // 长按时截图早好了，这里立即返回，不额外等。
                                scope.launch {
                                    var waited = 0
                                    while (!SweepHandoff.hasFresh() && SweepCapture.busy && waited < 600) {
                                        delay(8)
                                        waited += 8
                                    }
                                    // 关掉系统默认的 Activity 转场：这一波本身就是转场
                                    val options = ActivityOptions.makeCustomAnimation(context, 0, 0).toBundle()
                                    runCatching {
                                        context.startActivity(Intent(context, FeedAiActivity::class.java), options)
                                    }.onFailure { SweepLaunch.release() }
                                }
                            }
                        }
                    },
                    onAiPressed = { at, shortSide ->
                        // **按下就抓图**。等抬手（onClick）再抓，截图往往赶不上新窗口的第一帧，
                        // 那一帧里 AI 页是露着的 —— 用户看到的就是"闪一下"。
                        val activity = context.findActivity()
                        if (activity != null &&
                            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            !SweepLaunch.isBusy() &&
                            !SweepHandoff.hasFresh()
                        ) {
                            SweepCapture.capture(activity, at, shortSide / 2f, dark) { frame ->
                                if (frame != null) SweepHandoff.put(frame)
                            }
                        }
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
    /** (按钮中心在窗口里的坐标, 按钮短边 px)：环形波的波源要用 */
    onOpenAi: (Offset, Float) -> Unit,
    /** 手指按下（还没抬手）：在这里先把图抓了 */
    onAiPressed: (Offset, Float) -> Unit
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
                onClick = onOpenAi,
                onPressed = onAiPressed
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
                onClick = { _, _ -> onCreatePost() }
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
    /** 把按钮中心（窗口坐标）和短边一起交出去，AI 转场要用它们当波源 */
    onClick: (Offset, Float) -> Unit,
    /** 手指按下时先回调一次（抢在抬手之前抓图），不消费手势，点击照常 */
    onPressed: (Offset, Float) -> Unit = { _, _ -> }
) {
    val dark = AppColor.isDark
    val view = LocalView.current
    // 窗口坐标：PixelCopy 抓到的是整窗，两者必须同一个坐标系
    var center by remember { mutableStateOf(Offset.Zero) }
    var shortSide by remember { mutableStateOf(0f) }
    LiquidGlassSurface(
        backdrop = backdrop,
        shape = CircleShape,
        tint = AppColor.navigationGlass,
        pressScale = 1.04f,
        lensRefraction = 11.dp,
        lensAmount = 25.dp,
        blurRadius = 2.dp,
        shadowElevation = 5.dp,
        isDark = dark,
        haptic = false,
        onClick = {
            if (accented) AppHaptics.aiRipple(view) else AppHaptics.tap(view)
            onClick(center, shortSide)
        },
        onClickLabel = label,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .size(NavBarHeight)
            .onGloballyPositioned { coords ->
                val bounds = coords.boundsInWindow()
                center = bounds.center
                shortSide = min(bounds.width, bounds.height)
            }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitFirstDown(requireUnconsumed = false)
                        onPressed(center, shortSide)
                        // 抬起 / 取消之前不再触发
                        while (awaitPointerEvent().changes.any { it.pressed }) Unit
                    }
                }
            }
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (accented) {
                com.example.mpfor200.ui.effects.Ghost(Modifier.size(37.dp), label = label)
            } else {
                Icon(icon, contentDescription = label, tint = AppColor.textPrimary, modifier = Modifier.size(23.dp))
            }
        }
    }
}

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
        containerColor = AppColor.navigationGlass,
        barHeight = NavBarHeight,
        contentPadding = 6.dp,
        edgeInset = 6.dp,
        lensDepth = 12.dp,
        lensAmount = 27.dp,
        blurRadius = 2.dp,
        pillColor = AppColor.accentSoft,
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
                    tint = if (isSelected) AppColor.accent
                    else AppColor.textPrimary.copy(alpha = 0.78f)
                )
            }
        }
    }
}
