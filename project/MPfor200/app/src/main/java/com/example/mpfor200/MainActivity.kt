package com.example.mpfor200

import android.content.Intent
import android.os.Bundle
import android.util.Log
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
import com.example.mpfor200.ui.theme.NegativeSpaceTheme
import com.qmdeve.liquidglass.widget.LiquidGlassView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private data class GlassBounds(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val dragging: Boolean
)

class MainActivity : ComponentActivity() {
    private lateinit var rootContainer: FrameLayout
    private lateinit var composeView: ComposeView
    private lateinit var bottomNavGlassView: LiquidGlassView
    private lateinit var topFeedGlassView: LiquidGlassView

    private var isGlassReady = false
    private var lastBottomBounds: GlassBounds? = null
    private var lastFeedBounds: GlassBounds? = null
    private var lastBottomDraggingState: Boolean? = null
    private var lastFeedDraggingState: Boolean? = null

    private var feedEffectInited = false
    private var bottomNavEffectInited = false

    // ========== Tab 选中状态 ==========
    private var mSelectedTab = -1
    // ========== 新增：返回刷新标记 ==========
    private var needRefresh = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        com.amap.api.maps.MapsInitializer.updatePrivacyShow(this, true, true)
        com.amap.api.maps.MapsInitializer.updatePrivacyAgree(this, true)
        Log.i("authErrLog", "PackageName:"+getPackageName());

        UserManager.init(this)
        com.example.mpfor200.tools.SettingsManager.init(this)
        if (UserManager.isLoggedIn) {
            lifecycleScope.launch(Dispatchers.IO) {
                UserManager.fetchProfile()
                FollowManager.load()
                FavoriteManager.load()
            }
        }

        rootContainer = FrameLayout(this)
        composeView = ComposeView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        bottomNavGlassView = object : LiquidGlassView(this) {
            override fun onTouchEvent(event: android.view.MotionEvent): Boolean = false
            override fun performClick(): Boolean = super.performClick()
        }
        bottomNavGlassView.apply {
            clipChildren = false
            clipToPadding = false
            setBlurRadius(0.025f)
            setTintAlpha(0.04f)
            setRefractionHeight(dp(10f))
            setRefractionOffset(dp(65f))
            setDispersion(0.40f)
            setDraggableEnabled(false)
            setElasticEnabled(false)
            setTouchEffectEnabled(false)
            visibility = View.INVISIBLE
        }

        topFeedGlassView = object : LiquidGlassView(this) {
            override fun onTouchEvent(event: android.view.MotionEvent): Boolean = false
            override fun performClick(): Boolean = super.performClick()
        }
        topFeedGlassView.apply {
            clipChildren = false
            clipToPadding = false
            setBlurRadius(0.02f)
            setTintColorRed(1.0f)
            setTintColorGreen(1.0f)
            setTintColorBlue(1.0f)
            setTintAlpha(0.04f)
            setDraggableEnabled(false)
            setElasticEnabled(false)
            setTouchEffectEnabled(false)
            visibility = View.INVISIBLE
        }

        rootContainer.addView(composeView)
        rootContainer.addView(bottomNavGlassView, FrameLayout.LayoutParams(1, 1))
        rootContainer.addView(topFeedGlassView, FrameLayout.LayoutParams(1, 1))

        composeView.setContent {
            NegativeSpaceTheme {
                AppNavigation(
                    onLiquidGlassBoundsChanged = { x, y, w, h, dragging ->
                        lastBottomBounds = GlassBounds(x, y, w, h, dragging)
                        updateLiquidGlassPosition(
                            targetView = bottomNavGlassView,
                            x = x, y = y, width = w, height = h, dragging = dragging,
                            lastDraggingStateRef = ::lastBottomDraggingState,
                            cornerDp = 28f
                        )
                    },
                    onFeedGlassBoundsChanged = { x, y, w, h, dragging ->
                        lastFeedBounds = GlassBounds(x, y, w, h, dragging)
                        updateLiquidGlassPosition(
                            targetView = topFeedGlassView,
                            x = x, y = y, width = w, height = h, dragging = dragging,
                            lastDraggingStateRef = ::lastFeedDraggingState,
                            cornerDp = 28f
                        )
                    },
                    onTabIndexChanged = { tabIndex ->
                        mSelectedTab = tabIndex
                        rootContainer.post { updateFeedCapsuleVis() }
                    },
                    onPostClick = { postId ->
                        val intent = Intent(this@MainActivity, FeedPostDetailActivity::class.java)
                        intent.putExtra(FeedPostDetailActivity.EXTRA_POST_ID, postId)
                        startActivity(intent)
                    }
                )
            }
        }

        rootContainer.doOnLayout {
            bottomNavGlassView.bind(composeView)
            topFeedGlassView.bind(composeView)
            rootContainer.post {
                isGlassReady = true
                updateFeedCapsuleVis()
                lastBottomBounds?.let {
                    updateLiquidGlassPosition(
                        bottomNavGlassView, it.x, it.y, it.width, it.height, it.dragging,
                        ::lastBottomDraggingState, 28f
                    )
                }
                lastFeedBounds?.let {
                    updateLiquidGlassPosition(
                        topFeedGlassView, it.x, it.y, it.width, it.height, it.dragging,
                        ::lastFeedDraggingState, 22f
                    )
                }
            }
        }

        setContentView(rootContainer)
    }

    // ========== 新增：页面生命周期-离开时标记需要刷新 ==========
    override fun onPause() {
        super.onPause()
        needRefresh = true
    }

    // ========== 新增：页面生命周期-返回时按需刷新 ==========
    override fun onResume() {
        super.onResume()
        // 仅标记为需要刷新且已登录时，才执行数据刷新
        if (needRefresh && UserManager.isLoggedIn) {
            needRefresh = false
            lifecycleScope.launch(Dispatchers.IO) {
                UserManager.fetchProfile()
                FollowManager.load()
                FavoriteManager.load()
            }
        }
    }

    // ========== Feed 顶部胶囊可见性控制 ==========
    private fun updateFeedCapsuleVis() {
        if (!isGlassReady) return
        if (mSelectedTab == 0) {
            topFeedGlassView.visibility = View.VISIBLE
        } else {
            topFeedGlassView.visibility = View.GONE
        }
    }

    private fun updateLiquidGlassPosition(
        targetView: LiquidGlassView,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        dragging: Boolean,
        lastDraggingStateRef: () -> Boolean?,
        cornerDp: Float
    ) {
        if (width <= 0f || height <= 0f) return
        rootContainer.post {
            val rootLoc = IntArray(2)
            rootContainer.getLocationInWindow(rootLoc)

            val localX: Int = (x - rootLoc[0]).roundToInt()
            val localY: Int = (y - rootLoc[1]).roundToInt()
            val localW: Int = width.roundToInt()
            val localH: Int = height.roundToInt()

            var params: FrameLayout.LayoutParams? = targetView.layoutParams as? FrameLayout.LayoutParams
            if (params == null) {
                params = FrameLayout.LayoutParams(0, 0)
            }

            val changed = params.leftMargin != localX
                    || params.topMargin != localY
                    || params.width != localW
                    || params.height != localH

            if (changed) {
                params.width = localW
                params.height = localH
                params.leftMargin = localX
                params.topMargin = localY
                targetView.layoutParams = params
            }

            if (isGlassReady && localH > 0) {
                val radius: Float = dp(cornerDp)
                targetView.setCornerRadius(radius)

                val prevDrag = lastDraggingStateRef.invoke()
                if (prevDrag != dragging) {
                    if (targetView === bottomNavGlassView) {
                        lastBottomDraggingState = dragging
                    } else {
                        lastFeedDraggingState = dragging
                    }
                    if (dragging) {
                        targetView.setRefractionHeight(dp(24f))
                        targetView.setRefractionOffset(dp(30f))
                        targetView.setDispersion(0.7f)
                        targetView.setBlurRadius(0.035f)
                        targetView.setTintAlpha(0.05f)
                    } else {
                        targetView.setBlurRadius(0.04f)
                        targetView.setTintAlpha(0.1f)
                        targetView.setRefractionHeight(dp(0f))
                        targetView.setRefractionOffset(dp(0f))
                        targetView.setDispersion(0.2f)
                    }
                }
            }

            if (targetView.visibility != View.VISIBLE) {
                targetView.visibility = View.VISIBLE
            }
        }
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
