package com.example.mpfor200

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import com.example.mpfor200.navigation.AppNavState
import com.example.mpfor200.navigation.AppRoot
import com.example.mpfor200.screens.FeedPostDetailActivity
import com.example.mpfor200.tools.FavoriteManager
import com.example.mpfor200.tools.FollowManager
import com.example.mpfor200.tools.SettingsManager
import com.example.mpfor200.tools.UserManager
import com.example.mpfor200.ui.theme.NegativeSpaceTheme
import com.example.mpfor200.ui.theme.ThemeRuntime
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
        // 临时诊断：把相机真实能力打到 logcat（adb logcat -s CamCap）
        com.example.mpfor200.tools.CameraHardware.logAll(this)
        SettingsManager.init(this)
        ThemeRuntime.sync()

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
                AppRoot(navState)
            }
        }
    }

    override fun onPause() {
        super.onPause()
        needRefresh = true
    }

    override fun onResume() {
        super.onResume()
        // 从 AI 页回来：放开转场闸门，并回收没人消费掉的快照
        com.example.mpfor200.ui.glass.sweep.SweepLaunch.release()
        com.example.mpfor200.ui.glass.sweep.SweepHandoff.clear()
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
