package com.example.mpfor200

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.doOnLayout
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.lifecycleScope
import com.example.mpfor200.navigation.AppContent
import com.example.mpfor200.navigation.AppNavState
import com.example.mpfor200.navigation.NavOverlay
import com.example.mpfor200.screens.FeedPostDetailActivity
import com.example.mpfor200.tools.FavoriteManager
import com.example.mpfor200.tools.FollowManager
import com.example.mpfor200.tools.UserManager
import com.example.mpfor200.ui.glass.GlassEntry
import com.example.mpfor200.ui.glass.GlassRegistry
import com.example.mpfor200.ui.theme.GlassRole
import com.example.mpfor200.ui.theme.NegativeSpaceTheme
import com.qmdeve.liquidglass.widget.LiquidGlassView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 原生折射层开关。
 *
 * 打开的前提是「内容层 / 覆盖层」已经拆成两个 ComposeView（见下）：
 * 原生玻璃只采样 contentView，因此不会把自己的图标文字再折射一遍。
 */
private const val NATIVE_GLASS_ENABLED = true

/**
 * 主容器。三层结构（自下而上）：
 *
 * ```
 * FrameLayout root
 *   ├─ contentView  ComposeView   屏幕内容        ← 原生玻璃采样这一层
 *   ├─ LiquidGlassView × N        真实折射 / 色散
 *   └─ overlayView  ComposeView   底部导航        ← 画在玻璃之上，不会被折射
 * ```
 *
 * 这样底部导航能看到「透过玻璃被折射的照片」，同时导航自己的文字保持锐利。
 * 改造前玻璃层与导航文字同处一个 ComposeView，采样会把文字也折进去，产生重影。
 */
class MainActivity : ComponentActivity() {

    private lateinit var rootContainer: FrameLayout
    private lateinit var contentView: ComposeView
    private lateinit var overlayView: ComposeView

    private val navState = AppNavState()
    private val glassViews = mutableMapOf<String, LiquidGlassView>()

    private var needRefresh = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        com.amap.api.maps.MapsInitializer.updatePrivacyShow(this, true, true)
        com.amap.api.maps.MapsInitializer.updatePrivacyAgree(this, true)

        UserManager.init(this)
        com.example.mpfor200.tools.SettingsManager.init(this)
        if (UserManager.isLoggedIn) {
            lifecycleScope.launch(Dispatchers.IO) {
                UserManager.fetchProfile()
                FollowManager.load()
                FavoriteManager.load()
            }
        }

        navState.onPostClick = { postId ->
            startActivity(
                Intent(this, FeedPostDetailActivity::class.java).apply {
                    putExtra(FeedPostDetailActivity.EXTRA_POST_ID, postId)
                }
            )
        }

        rootContainer = FrameLayout(this)
        contentView = ComposeView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setContent {
                NegativeSpaceTheme {
                    AppContent(navState)
                }
            }
        }
        overlayView = ComposeView(this).apply {
            // 只占底部一条：上方区域不拦截触摸，事件照常落到内容层
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            setContent {
                NegativeSpaceTheme {
                    NavOverlay(navState)
                }
            }
        }

        rootContainer.addView(contentView)
        rootContainer.addView(overlayView)
        setContentView(rootContainer)

        val nativeReady = NATIVE_GLASS_ENABLED && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        GlassRegistry.nativeEnabled = nativeReady
        if (nativeReady) GlassRegistry.nativeRoles.add(GlassRole.Navigation)

        // 手势驱动的挤压拉伸：直接作用在玻璃视图的 scaleX/scaleY 上。
        // 缩放是 View 属性、不改变布局尺寸，因此不会触发库内部的实现重建。
        lifecycleScope.launch {
            snapshotFlow { navState.glassScaleX }.collect { sx ->
                val sy = navState.glassScaleY
                glassViews.values.forEach { v ->
                    if (!v.isAttachedToWindow) return@forEach
                    val releasing = sx == 1f && sy == 1f
                    v.animate()
                        .scaleX(sx).scaleY(sy)
                        .setDuration(if (releasing) 320L else 60L)
                        .setInterpolator(
                            if (releasing) android.view.animation.OvershootInterpolator(2.2f)
                            else android.view.animation.LinearInterpolator()
                        )
                        .start()
                }
            }
        }

        // 说明：不在运行时改玻璃参数。
        // LiquidGlassView 在尺寸变化时会销毁并重建内部实现，此时任何 setter 都会
        // post 出一个引用空对象的回调并崩溃；形变改由 Compose 层承担。

        GlassRegistry.attachListener { entries ->
            rootContainer.post { syncGlassSurfaces(entries) }
        }

        rootContainer.doOnLayout {
            glassViews.values.forEach { it.bind(contentView) }
            rootContainer.post { syncGlassSurfaces(GlassRegistry.snapshot()) }
        }
    }

    override fun onDestroy() {
        GlassRegistry.detachListener()
        glassViews.clear()
        super.onDestroy()
    }

    override fun onPause() {
        super.onPause()
        needRefresh = true
    }

    override fun onResume() {
        super.onResume()
        if (needRefresh && UserManager.isLoggedIn) {
            needRefresh = false
            lifecycleScope.launch(Dispatchers.IO) {
                UserManager.fetchProfile()
                FollowManager.load()
                FavoriteManager.load()
            }
        }
    }

    // ============================================================
    // 玻璃层同步
    // ============================================================

    private fun syncGlassSurfaces(entries: List<GlassEntry>) {
        if (!NATIVE_GLASS_ENABLED || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return

        // 只有底部导航走原生折射：它位于 overlayView，采样的 contentView 里不含它自己。
        // 其余小构件（顶栏按钮、FAB）与内容同层，交给 Compose 侧玻璃外观处理，避免重影。
        val targets = entries
            .filter { it.role == GlassRole.Navigation && it.visible && it.width > 0 && it.height > 0 }
            .associateBy { it.id }

        val stale = glassViews.keys - targets.keys
        stale.forEach { id -> glassViews.remove(id)?.let { rootContainer.removeView(it) } }

        val rootLoc = IntArray(2).also { rootContainer.getLocationInWindow(it) }

        targets.values.forEach { entry ->
            val view = glassViews[entry.id] ?: createGlassView().also { created ->
                // 关键：插到 overlayView 下面，保证导航文字画在玻璃之上
                val index = rootContainer.indexOfChild(overlayView).coerceAtLeast(0)
                rootContainer.addView(created, index)
                glassViews[entry.id] = created
            }
            view.visibility = View.VISIBLE
            val resized = applyLayout(view, entry, rootLoc)
            if (resized || !view.isLaidOut) {
                // 必须等布局完成再下发：库在 glass 创建前收到 setter 会 NPE，
                // 而上一版用 isLaidOut 直接 return 的写法会把参数整个跳过，
                // 玻璃就用默认参数渲染 —— 看起来只是一块白的（"太假"的根因）。
                view.doOnLayout { runCatching { applyParameters(view, entry) } }
            }
        }
    }

    private fun createGlassView(): LiquidGlassView =
        object : LiquidGlassView(this) {
            override fun onTouchEvent(event: android.view.MotionEvent): Boolean = false
            override fun performClick(): Boolean = super.performClick()
        }.apply {
            clipChildren = true
            clipToPadding = true
            clipToOutline = true
            isClickable = false
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            bind(contentView)
        }

    private fun applyLayout(view: LiquidGlassView, entry: GlassEntry, rootLoc: IntArray): Boolean {
        val params = (view.layoutParams as? FrameLayout.LayoutParams)
            ?: FrameLayout.LayoutParams(0, 0)
        val left = entry.left - rootLoc[0]
        val top = entry.top - rootLoc[1]
        val w = entry.width
        val h = entry.height
        if (params.leftMargin == left && params.topMargin == top &&
            params.width == w && params.height == h
        ) {
            return false
        }
        params.leftMargin = left
        params.topMargin = top
        params.width = w
        params.height = h
        view.layoutParams = params
        return true
    }

    private fun applyParameters(view: LiquidGlassView, entry: GlassEntry) {
        applyParameters(view, entry.role, navState.navDragging)
    }

    /**
     * 玻璃参数落地。
     * @param dragging 拖动中：折射高度抬高、采样偏移收近、色散与模糊加强，
     *                 形成"手指把玻璃压起来"的形变；松手后回到静止形态。
     */
    private fun applyParameters(view: LiquidGlassView, role: GlassRole, dragging: Boolean) {
        // 库在 glass 尚未创建（首次布局之前）时会 post 出一个引用空 glass 的回调并 NPE。
        // isLaidOut 为 true 说明 onSizeChanged 已经跑过，glass 必然存在。
        if (!view.isAttachedToWindow || view.parent == null || !view.isLaidOut) return
        val p = com.example.mpfor200.ui.theme.Glass.of(role)
        view.setCornerRadius(dp(if (dragging) 34f else p.cornerRadius))
        view.setRefractionHeight(dp(if (dragging) 30f else p.refractionHeight))
        view.setRefractionOffset(dp(if (dragging) 24f else p.refractionOffset))
        view.setDispersion(if (dragging) 0.82f else p.dispersion)
        view.setBlurRadius(if (dragging) 0.060f else p.blurRadius)
        view.setTintAlpha(if (dragging) p.tintAlpha * 1.6f else p.tintAlpha)
        view.setTintColorRed(1f)
        view.setTintColorGreen(1f)
        view.setTintColorBlue(1f)
    }

    /** 拖动状态变化：把参数下发的动作抛到视图自身的消息队列，避免与增删视图竞争 */
    private fun refreshDragParameters(dragging: Boolean) {
        if (glassViews.isEmpty()) return
        glassViews.values.forEach { v ->
            if (v.isAttachedToWindow && v.isLaidOut) {
                v.post { runCatching { applyParameters(v, GlassRole.Navigation, dragging) } }
            }
        }
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}