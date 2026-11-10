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
            applyLayout(view, entry, rootLoc)
            applyParameters(view, entry)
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

    private fun applyLayout(view: LiquidGlassView, entry: GlassEntry, rootLoc: IntArray) {
        val params = (view.layoutParams as? FrameLayout.LayoutParams)
            ?: FrameLayout.LayoutParams(0, 0)
        val left = entry.left - rootLoc[0]
        val top = entry.top - rootLoc[1]
        val w = entry.width
        val h = entry.height
        if (params.leftMargin == left && params.topMargin == top &&
            params.width == w && params.height == h
        ) {
            return
        }
        params.leftMargin = left
        params.topMargin = top
        params.width = w
        params.height = h
        view.layoutParams = params
    }

    private fun applyParameters(view: LiquidGlassView, entry: GlassEntry) {
        val p = com.example.mpfor200.ui.theme.Glass.of(entry.role)
        view.setCornerRadius(dp(entry.cornerDp))
        view.setRefractionHeight(dp(p.refractionHeight))
        view.setRefractionOffset(dp(p.refractionOffset))
        view.setDispersion(p.dispersion)
        view.setBlurRadius(p.blurRadius)
        view.setTintAlpha(p.tintAlpha)
        view.setTintColorRed(1f)
        view.setTintColorGreen(1f)
        view.setTintColorBlue(1f)
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}