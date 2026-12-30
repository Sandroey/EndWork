package com.example.mpfor200

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.example.mpfor200.agent.consent.ConsentAuthUiNotice
import com.example.mpfor200.navigation.AppNavState
import com.example.mpfor200.navigation.AppRoot
import com.example.mpfor200.screens.FeedPostDetailActivity
import com.example.mpfor200.screens.auth.processColdStartLoginGate
import com.example.mpfor200.tools.FavoriteManager
import com.example.mpfor200.tools.FollowManager
import com.example.mpfor200.tools.UserManager
import com.example.mpfor200.ui.effects.ColdAuthCelebrations
import com.example.mpfor200.ui.effects.SuccessCelebrationKind
import com.example.mpfor200.ui.effects.SuccessCelebrationOverlay
import com.example.mpfor200.ui.effects.SuccessCelebrationPulse
import com.example.mpfor200.ui.effects.SuccessCelebrationTicket
import com.example.mpfor200.ui.effects.visualEffectsForeground
import com.example.mpfor200.ui.glass.sweep.SweepFrame
import com.example.mpfor200.ui.glass.sweep.SweepHost
import com.example.mpfor200.ui.theme.NegativeSpaceTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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

    // Process-local decorative receipt for this exact cold-launch caller only.
    private val coldAuthTargetOwner = Any()
    private var coldAuthTicket: SuccessCelebrationTicket? = null
    private var coldAuthReturned by mutableStateOf<SuccessCelebrationTicket?>(null)
    private val coldWelcomeLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val expected = coldAuthTicket
        coldAuthTicket = null
        val returnedNonce = runCatching {
            result.data?.getStringExtra(ColdAuthCelebrations.EXTRA_NONCE)
        }.getOrNull()
        if (ColdAuthCelebrations.matchesReturn(expected, result.resultCode == RESULT_OK, returnedNonce)) {
            coldAuthReturned = expected
        } else if (expected != null) {
            ColdAuthCelebrations.returns.cancel(expected, coldAuthTargetOwner)
        }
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
                        com.example.mpfor200.ui.effects.GazeHost {
                            val foreground = visualEffectsForeground()
                            var rootMounted by remember { mutableStateOf(false) }
                            var pulse by remember { mutableStateOf<SuccessCelebrationPulse?>(null) }
                            var pulseNotice by remember { mutableStateOf<ConsentAuthUiNotice?>(null) }
                            val returned = coldAuthReturned
                            // Observe identity only while this cold-return effect is pending or visible.
                            val noticeSignal = if (returned != null || pulse != null)
                                UserManager.consentAuthNotices.collectAsState().value else null
                            val loggedInSignal = if (returned != null || pulse != null)
                                UserManager.isLoggedIn else false
                            LaunchedEffect(returned, foreground, rootMounted, noticeSignal, loggedInSignal) {
                                if (returned == null && pulse == null) return@LaunchedEffect
                                val actualNotice = UserManager.consentAuthNoticeNow()
                                if (pulse != null && (!foreground || !UserManager.isLoggedIn || pulseNotice !== actualNotice)) {
                                    pulse = null
                                    pulseNotice = null
                                }
                                if (returned == null || !foreground || !rootMounted || isFinishing || isDestroyed)
                                    return@LaunchedEffect
                                val claimed = runCatching {
                                    if (UserManager.isLoggedIn && actualNotice.available && !actualNotice.terminal &&
                                        UserManager.consentAuthSnapshot() != null &&
                                        UserManager.consentAuthNoticeNow() === actualNotice) {
                                        ColdAuthCelebrations.returns.claimMounted(
                                            returned, coldAuthTargetOwner, actualNotice, foreground, mounted = true
                                        )
                                    } else {
                                        ColdAuthCelebrations.returns.cancel(returned, coldAuthTargetOwner)
                                        null
                                    }
                                }.getOrNull()
                                if (claimed == null) ColdAuthCelebrations.returns.cancel(returned, coldAuthTargetOwner)
                                // A consumed, absent or no-longer-current receipt never retries.
                                if (coldAuthReturned === returned) coldAuthReturned = null
                                val currentClaim = claimed?.takeIf {
                                    UserManager.isLoggedIn && UserManager.consentAuthNoticeNow() === actualNotice &&
                                        lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                                        !isFinishing && !isDestroyed
                                }
                                pulse = currentClaim
                                pulseNotice = actualNotice.takeIf { currentClaim != null }
                            }
                            LaunchedEffect(pulse) {
                                val shown = pulse ?: return@LaunchedEffect
                                // Only the decorative reference is cleaned; business flow is immediate.
                                delay(900L)
                                if (pulse === shown) {
                                    pulse = null
                                    pulseNotice = null
                                }
                            }
                            Box(Modifier.fillMaxSize().onGloballyPositioned {
                                rootMounted = it.isAttached && it.size.width > 0 && it.size.height > 0
                            }) {
                                AppRoot(navState)
                                SuccessCelebrationOverlay(
                                    pulse?.takeIf {
                                        foreground && UserManager.isLoggedIn &&
                                            pulseNotice === UserManager.consentAuthNoticeNow() &&
                                            lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                                            !isFinishing && !isDestroyed
                                    },
                                    reducedMotion = false,
                                    modifier = Modifier.matchParentSize()
                                )
                            }
                        }
                    }
                }
            }
        }
        if (coldWelcomePending) {
            // Reuse the existing welcome/login screen, not a new layout or an account gate.
            try {
                val request = Intent(this, LoginActivity::class.java)
                coldAuthTicket = runCatching {
                    val notice = UserManager.consentAuthNoticeNow()
                    if (!UserManager.isLoggedIn && !notice.available && !notice.terminal &&
                        UserManager.consentAuthNoticeNow() === notice) {
                        ColdAuthCelebrations.returns.prepare(coldAuthTargetOwner, notice,
                            setOf(SuccessCelebrationKind.LOGIN, SuccessCelebrationKind.REGISTRATION))
                    } else null
                }.getOrNull()
                coldAuthTicket?.let { request.putExtra(ColdAuthCelebrations.EXTRA_NONCE, it.nonce) }
                coldWelcomeLauncher.launch(request)
            } catch (_: Exception) {
                coldAuthTicket?.let { ColdAuthCelebrations.returns.cancel(it, coldAuthTargetOwner) }
                coldAuthTicket = null
                coldWelcomePending = false
            }
        }
    }

    override fun onPause() {
        super.onPause()
        needRefresh = true
        // If an already returned result left this target before mounting, do not replay it later.
        coldAuthReturned?.let { ColdAuthCelebrations.returns.cancel(it, coldAuthTargetOwner) }
        coldAuthReturned = null
    }

    override fun onDestroy() {
        coldAuthTicket?.let { ColdAuthCelebrations.returns.cancel(it, coldAuthTargetOwner) }
        coldAuthReturned?.let { ColdAuthCelebrations.returns.cancel(it, coldAuthTargetOwner) }
        coldAuthTicket = null
        coldAuthReturned = null
        super.onDestroy()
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
