package com.example.mpfor200

import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.PixelCopy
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
import com.example.mpfor200.ui.glass.GlassRefractionView
import com.example.mpfor200.ui.glass.GlassRegistry
import com.example.mpfor200.ui.theme.GlassRole
import com.example.mpfor200.ui.theme.NegativeSpaceTheme
import com.qmdeve.liquidglass.widget.LiquidGlassView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 主容器。三层结构（自下而上）：
 *
 * ```
 * FrameLayout root
 *   ├─ contentView  ComposeView   屏幕内容        ← 玻璃采样这一层
 *   ├─ 玻璃层                    折射 / 色散
 *   └─ overlayView  ComposeView   底部导航        ← 画在玻璃之上，不被折射
 * ```
 *
 * 玻璃有两种实现：
 *   · API 33+  GlassRefractionView —— 自写 AGSL，按到边缘距离平方衰减的透镜位移 + RGB 色散
 *   · API <33  LiquidGlassView      —— 第三方库，能力有限但可降级
 */
class MainActivity : ComponentActivity() {

    private lateinit var rootContainer: FrameLayout
    private lateinit var contentView: ComposeView
    private lateinit var overlayView: ComposeView

    private val navState = AppNavState()
    private val glassViews = mutableMapOf<String, View>()
    private val sampler = Handler(Looper.getMainLooper())
    private var captureTask: Runnable? = null

    private var needRefresh = false

    private val useOwnShader: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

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
            setContent { NegativeSpaceTheme { AppContent(navState) } }
        }
        overlayView = ComposeView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            setContent { NegativeSpaceTheme { NavOverlay(navState) } }
        }

        rootContainer.addView(contentView)
        rootContainer.addView(overlayView)
        setContentView(rootContainer)

        GlassRegistry.nativeEnabled = true
        GlassRegistry.nativeRoles.add(GlassRole.Navigation)

        GlassRegistry.attachListener { entries ->
            rootContainer.post { syncGlassSurfaces(entries) }
        }

        // 手势驱动的挤压拉伸：作用在 View 的 scaleX/scaleY 上（不触发折射实现重建）
        lifecycleScope.launch {
            androidx.compose.runtime.snapshotFlow { navState.glassScaleX }.collect { sx ->
                val sy = navState.glassScaleY
                val releasing = sx == 1f && sy == 1f
                glassViews.values.forEach { v ->
                    if (!v.isAttachedToWindow) return@forEach
                    v.animate()
                        .scaleX(sx).scaleY(sy)
                        .setDuration(if (releasing) 320L else 60L)
                        .setInterpolator(
                            if (releasing) android.view.animation.OvershootInterpolator(2.2f)
                            else android.view.animation.LinearInterpolator()
                        )
                        .start()
                    // 折射强度跟着挤压变化：拉得越长，透镜越"薄"
                    (v as? GlassRefractionView)?.let { g ->
                        g.refractionPx = 22f + 16f * (sx - 1f)
                        g.dispersion = 0.55f + 0.5f * (sx - 1f)
                    }
                }
            }
        }

        // 透镜方案不依赖背景采样（放大的是导航条自身图标），关闭轮询避免 OOM`r`n        // startBackdropSampler()
    }

    override fun onDestroy() {
        captureTask?.let { sampler.removeCallbacks(it) }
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
    // 背景采样：把导航条区域的真实像素喂给着色器
    // ============================================================

    private fun startBackdropSampler() {
        val task = object : Runnable {
            override fun run() {
                captureBackdrop()
                sampler.postDelayed(this, 120L)
            }
        }
        captureTask = task
        sampler.postDelayed(task, 400L)
    }

    private fun captureBackdrop() {
        if (!useOwnShader) return
        val target = glassViews.values.firstOrNull { it is GlassRefractionView && it.isAttachedToWindow }
            as? GlassRefractionView ?: return
        if (target.width <= 0 || target.height <= 0) return

        val loc = IntArray(2).also { target.getLocationInWindow(it) }
        val rect = android.graphics.Rect(loc[0], loc[1], loc[0] + target.width, loc[1] + target.height)
        val bmp = Bitmap.createBitmap(target.width, target.height, Bitmap.Config.ARGB_8888)
        // 抓帧前把玻璃自己隐藏一帧：PixelCopy 读的是合成后的窗口，
        // 不隐藏就会把玻璃的上一帧也采进去，形成"折射自己"的白雾。
        target.alpha = 0f
        runCatching {
            PixelCopy.request(window, rect, bmp, { result ->
                target.alpha = 1f
                if (result == PixelCopy.SUCCESS) {
                    target.submitBackdrop(bmp)
                } else {
                    bmp.recycle()
                }
            }, Handler(Looper.getMainLooper()))
        }.onFailure {
            target.alpha = 1f
            bmp.recycle()
        }
    }

    // ============================================================
    // 玻璃层同步
    // ============================================================

    private fun syncGlassSurfaces(entries: List<GlassEntry>) {
        val targets = entries
            .filter { it.role == GlassRole.Navigation && it.visible && it.width > 0 && it.height > 0 }
            .associateBy { it.id }

        val stale = glassViews.keys - targets.keys
        stale.forEach { id -> glassViews.remove(id)?.let { rootContainer.removeView(it) } }

        val rootLoc = IntArray(2).also { rootContainer.getLocationInWindow(it) }

        targets.values.forEach { entry ->
            val view = glassViews[entry.id] ?: createGlassView().also { created ->
                val index = rootContainer.indexOfChild(overlayView).coerceAtLeast(0)
                rootContainer.addView(created, index)
                glassViews[entry.id] = created
            }
            view.visibility = View.VISIBLE
            applyLayout(view, entry, rootLoc)
            applyParameters(view)
        }
    }

    private fun createGlassView(): View =
        if (useOwnShader) {
            GlassRefractionView(this).apply { bindSource(contentView) }
        } else {
            object : LiquidGlassView(this) {
                override fun onTouchEvent(event: android.view.MotionEvent): Boolean = false
                override fun performClick(): Boolean = super.performClick()
            }.apply {
                clipChildren = true
                clipToOutline = true
                isClickable = false
                bind(contentView)
            }
        }

    private fun applyLayout(view: View, entry: GlassEntry, rootLoc: IntArray) {
        val params = (view.layoutParams as? FrameLayout.LayoutParams)
            ?: FrameLayout.LayoutParams(0, 0)
        val left = entry.left - rootLoc[0]
        val top = entry.top - rootLoc[1]
        if (params.leftMargin == left && params.topMargin == top &&
            params.width == entry.width && params.height == entry.height
        ) return
        params.leftMargin = left
        params.topMargin = top
        params.width = entry.width
        params.height = entry.height
        view.layoutParams = params
    }

    private fun applyParameters(view: View) {
        if (!view.isAttachedToWindow) return
        val p = com.example.mpfor200.ui.theme.Glass.of(GlassRole.Navigation)
        val d = resources.displayMetrics.density
        when (view) {
            is GlassRefractionView -> {
                view.cornerRadiusPx = p.cornerRadius * d
                view.lensHeightPx = 46f * d
                view.refractionPx = 24f * d
                view.dispersion = p.dispersion
                view.rimLight = 0.42f
                view.tintColor = android.graphics.Color.argb(
                    (p.tintAlpha * 255 * 0.6f).toInt().coerceIn(0, 255), 255, 255, 255
                )
            }
            is LiquidGlassView -> {
                runCatching {
                    if (!view.isLaidOut) return
                    view.setCornerRadius(p.cornerRadius * d)
                    view.setRefractionHeight(p.refractionHeight * d)
                    view.setRefractionOffset(p.refractionOffset * d)
                    view.setDispersion(p.dispersion)
                    view.setBlurRadius(p.blurRadius)
                    view.setTintAlpha(p.tintAlpha)
                }
            }
        }
    }
}