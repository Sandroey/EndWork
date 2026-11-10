package com.example.mpfor200

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.doOnLayout
import androidx.lifecycle.lifecycleScope
import com.example.mpfor200.navigation.AppNavigation
import com.example.mpfor200.screens.FeedPostDetailActivity
import com.example.mpfor200.tools.FavoriteManager
import com.example.mpfor200.tools.FollowManager
import com.example.mpfor200.tools.UserManager
import com.example.mpfor200.ui.glass.GlassEntry
import com.example.mpfor200.ui.glass.GlassRegistry
import com.example.mpfor200.ui.theme.NegativeSpaceTheme
import com.qmdeve.liquidglass.widget.LiquidGlassView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * 主容器。
 *
 * 结构（自下而上）：
 *   FrameLayout(root)
 *     ├─ ComposeView        业务 UI
 *     └─ LiquidGlassView ×N 玻璃层：由 [GlassRegistry] 驱动，位置/尺寸/参数全部来自
 *                            Compose 侧声明式上报，数量不限
 *
 * 为什么玻璃层必须放在 ComposeView 的兄弟节点而不是子节点：
 * LiquidGlassView 会抓取"采样源 ViewGroup"（这里是 ComposeView）的渲染结果做折射，
 * 若它自己也在这棵树里，采样就会把自己的输出再折射一次 —— 画面会自激。
 */
/**
 * 原生折射层开关。
 *
 * LiquidGlassView 采样的是整个 ComposeView，而胶囊里的图标/文字同样画在这个 ComposeView 上，
 * 于是它把"自己"又折射了一遍，在胶囊外沿产生一排被切断的重影。
 *
 * 彻底解决需要把「内容层」与「覆盖层」拆成两个 ComposeView，原生玻璃夹在两者之间
 * （玻璃只折射内容层，标签画在上层），属于架构级改动。
 * 本次 UI 改造先用 Compose 层实现玻璃视觉（染色 + 发丝描边 + 镜面高光 + 按压回弹），
 * 把原path留在此开关后面，后续拆分完成后置 true 即可启用真实折射。
 */
private const val NATIVE_GLASS_ENABLED = false

class MainActivity : ComponentActivity() {

    private lateinit var rootContainer: FrameLayout
    private lateinit var composeView: ComposeView

    /** 每个玻璃表面 id 对应一个原生视图 */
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

        rootContainer = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        composeView = ComposeView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        rootContainer.addView(composeView)

        composeView.setContent {
            NegativeSpaceTheme {
                AppNavigation(
                    onPostClick = { postId ->
                        startActivity(
                            Intent(this@MainActivity, FeedPostDetailActivity::class.java).apply {
                                putExtra(FeedPostDetailActivity.EXTRA_POST_ID, postId)
                            }
                        )
                    }
                )
            }
        }

        setContentView(rootContainer)

        // 玻璃表面注册表 → 原生视图同步
        GlassRegistry.attachListener { entries ->
            rootContainer.post { syncGlassSurfaces(entries) }
        }

        rootContainer.doOnLayout {
            // 采样源固定为 ComposeView：只折射业务内容，不含玻璃层自身
            glassViews.values.forEach { it.bind(composeView) }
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
        if (!NATIVE_GLASS_ENABLED || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            // 见 NATIVE_GLASS_ENABLED 的说明：原生层会把自己的 Compose 内容一起采样，
            // 导致文字被折射复制到胶囊外形成重影。默认关闭，玻璃外观由 Compose 层完成。
            return
        }
        val alive = entries.filter { it.visible && it.width > 0 && it.height > 0 }.associateBy { it.id }

        // 回收
        val stale = glassViews.keys - alive.keys
        stale.forEach { id ->
            glassViews.remove(id)?.let { rootContainer.removeView(it) }
        }

        val rootLoc = IntArray(2).also { rootContainer.getLocationInWindow(it) }

        alive.values.forEach { entry ->
            val view = glassViews.getOrPut(entry.id) {
                createGlassView().also { rootContainer.addView(it) }
            }
            if (view.parent == null) rootContainer.addView(view)

            view.visibility = View.VISIBLE
            applyLayout(view, entry, rootLoc)
            applyParameters(view, entry)
        }
    }

    private fun createGlassView(): LiquidGlassView =
        object : LiquidGlassView(this) {
            // 玻璃层只负责绘制，事件全部交给下面的 Compose
            override fun onTouchEvent(event: android.view.MotionEvent): Boolean = false
            override fun performClick(): Boolean = super.performClick()
        }.apply {
            // 必须裁到自身轮廓：否则折射采样会把内容溢到胶囊外面，
            // 出现"底下多出一排被切断的文字"这种鬼影。
            clipChildren = true
            clipToPadding = true
            clipToOutline = true
            isClickable = false
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            bind(composeView)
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

    /** 供调试：把窗口坐标打印成 dp，核对玻璃层与 Compose 是否对齐 */
    @Suppress("unused")
    private fun dumpGlass() {
        GlassRegistry.snapshot().forEach {
            val d = resources.displayMetrics.density
            android.util.Log.d(
                "LiquidGlass",
                "${it.id} role=${it.role} rect=(${it.left / d},${it.top / d}," +
                    "${it.width / d},${it.height / d})dp r=${it.cornerDp}"
            )
        }
    }

    private fun roundToIntSafely(v: Float): Int = v.roundToInt()
}