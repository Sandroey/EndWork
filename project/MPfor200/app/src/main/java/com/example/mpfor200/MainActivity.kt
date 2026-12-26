package com.example.mpfor200

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.example.mpfor200.navigation.AppNavState
import com.example.mpfor200.navigation.AppRoot
import com.example.mpfor200.screens.FeedPostDetailActivity
import com.example.mpfor200.screens.auth.processColdStartLoginGate
import com.example.mpfor200.tools.FavoriteManager
import com.example.mpfor200.tools.FollowManager
import com.example.mpfor200.tools.UserManager
import com.example.mpfor200.ui.glass.sweep.SweepFrame
import com.example.mpfor200.ui.glass.sweep.SweepHost
import com.example.mpfor200.ui.theme.NegativeSpaceTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 主容器。
 *
 * 现在只有一个 ComposeView：页面内容 + 底部导航在同一个组合里，
 * 内容通过 `Modifier.layerBackdrop` 录进 GraphicsLayer，导航用 Kyant 的
 * `drawBackdrop` 直接采样它，做真实的模糊 / 折射 / 高光。
 *
 * 之前的 contentView + 原生 LiquidGlassView + overlayView 三层结构已经移除：
 * 那一套要靠 PixelCopy 或重复绘制整个 View 树，既重又不准。
 */
class MainActivity : ComponentActivity() {

    private val navState = AppNavState()
    private var needRefresh = false
    private var returnSweepFrame by mutableStateOf<SweepFrame?>(null)
    private var coldWelcomePending by mutableStateOf(false)
    private val coldWelcomeLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        // Guest, system Back or successful auth all return to the existing app root. No replay.
        coldWelcomePending = false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        com.amap.api.maps.MapsInitializer.updatePrivacyShow(this, true, true)
        com.amap.api.maps.MapsInitializer.updatePrivacyAgree(this, true)
        // 搜索 SDK（逆地理编码）有独立的隐私合规开关，
        // 只设地图那一套的话，GeocodeSearch 会以鉴权失败的形式报错。
        runCatching {
            com.amap.api.services.core.ServiceSettings.updatePrivacyShow(this, true, true)
            com.amap.api.services.core.ServiceSettings.updatePrivacyAgree(this, true)
        }

        UserManager.init(this)
        val launchIntent = intent
        coldWelcomePending = processColdStartLoginGate.shouldPrompt(
            freshCreation = savedInstanceState == null,
            launcherEntry = launchIntent != null && launchIntent.action == Intent.ACTION_MAIN &&
                launchIntent.hasCategory(Intent.CATEGORY_LAUNCHER),
            loggedIn = UserManager.isLoggedIn
        )
        com.example.mpfor200.server.ApiClient.offlineCheck = {
            com.example.mpfor200.tools.PerfTelemetry.simulateOffline
        }
        // 临时诊断：把相机真实能力打到 logcat（adb logcat -s CamCap）
        com.example.mpfor200.tools.CameraHardware.logAll(this)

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

        setContent {
            NegativeSpaceTheme {
                if (!coldWelcomePending) {
                    SweepHost(
                        externalFrame = returnSweepFrame,
                        durationMs = 1150,
                        onFinished = { returnSweepFrame = null }
                    ) {
                        com.example.mpfor200.ui.effects.GazeHost { AppRoot(navState) }
                    }
                }
            }
        }
        if (coldWelcomePending) {
            // Reuse the existing welcome/login screen, not a new layout or an account gate.
            try {
                coldWelcomeLauncher.launch(Intent(this, LoginActivity::class.java))
            } catch (_: Exception) {
                coldWelcomePending = false
            }
        }
    }

    override fun onPause() {
        super.onPause()
        needRefresh = true
    }

    override fun onResume() {
        super.onResume()
        // 从 AI 页回来：放开转场闸门，接管 AI 页返回的对称水波纹，并回收没人消费掉的入场快照
        com.example.mpfor200.ui.glass.sweep.SweepLaunch.release()
        com.example.mpfor200.ui.glass.sweep.SweepHandoff.clear()
        com.example.mpfor200.ui.glass.sweep.SweepHandoff.takeReturn()?.let { frame ->
            returnSweepFrame?.recycle()
            returnSweepFrame = frame
        }
        if (needRefresh && UserManager.isLoggedIn) {
            needRefresh = false
            lifecycleScope.launch(Dispatchers.IO) {
                UserManager.fetchProfile()
                FollowManager.load()
                FavoriteManager.load()
            }
        }
    }
}
