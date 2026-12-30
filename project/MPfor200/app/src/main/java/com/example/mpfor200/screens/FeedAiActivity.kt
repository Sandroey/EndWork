package com.example.mpfor200.screens

import android.app.Activity
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import com.example.mpfor200.R
import com.example.mpfor200.screens.ai.AiEditScreen
import com.example.mpfor200.screens.ai.ConsentUiExitGate
import com.example.mpfor200.ui.glass.sweep.SweepCapture
import com.example.mpfor200.ui.glass.sweep.SweepHandoff
import com.example.mpfor200.ui.glass.sweep.SweepHost
import com.example.mpfor200.ui.glass.sweep.SweepReturnOrigin
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.NegativeSpaceTheme
import com.example.mpfor200.ui.theme.ThemeRuntime

/** AI Tab 的宿主：内容在 [AiEditScreen]（Material 3 / Gemini 风格的"一句话修图"页），进出均保留水波纹转场 */
class FeedAiActivity : ComponentActivity() {

    companion object {
        const val EXTRA_IMAGE_URI = "image_uri"
    }

    private val consentExitGate = ConsentUiExitGate()
    private var rippleFinishStarted = false
    private var edgeGestureActive = false
    private var edgeSwipeEdge = BackEventCompat.EDGE_LEFT
    private var edgeTouchY = -1f

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(
                Activity.OVERRIDE_TRANSITION_CLOSE,
                R.anim.transition_none,
                R.anim.transition_none
            )
        }
        // 系统侧滑返回：记录侧滑边缘与纵坐标，松手时从对应侧边位置扩散水波纹；
        // 非侧滑系统返回则走默认起波点，不走普通页面的模糊覆盖转场。
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackStarted(backEvent: BackEventCompat) {
                edgeGestureActive = true
                edgeSwipeEdge = backEvent.swipeEdge
                edgeTouchY = backEvent.touchY
            }

            override fun handleOnBackProgressed(backEvent: BackEventCompat) {
                edgeGestureActive = true
                edgeSwipeEdge = backEvent.swipeEdge
                edgeTouchY = backEvent.touchY
            }

            override fun handleOnBackCancelled() {
                edgeGestureActive = false
                edgeTouchY = -1f
            }

            override fun handleOnBackPressed() {
                if (edgeGestureActive) {
                    val decor = window?.decorView
                    val w = decor?.width?.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
                    val h = decor?.height?.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
                    val (origin, radius) = SweepReturnOrigin.forEdgeGesture(
                        swipeEdge = edgeSwipeEdge,
                        touchY = edgeTouchY,
                        windowWidth = w,
                        windowHeight = h,
                        density = resources.displayMetrics.density
                    )
                    edgeGestureActive = false
                    edgeTouchY = -1f
                    finishWithRipple(origin, radius)
                } else {
                    finish()
                }
            }
        })
        // 仅新进入 AI 时换色。旋转屏幕或系统恢复任务时沿用当前色相。
        if (savedInstanceState == null) ThemeRuntime.selectNextHue()

        // 首页按下 AI 按钮那一刻抓下的整屏。在 setContent **之前**取，是为了两件事：
        //  1. 设成窗口背景 —— 新窗口从出现的第一帧起就是旧页面，不会先白一下；
        //  2. 直接交给 SweepHost —— 波层跟着第一帧一起画出来，晚一帧都会闪。
        val frame = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) SweepHandoff.take() else null
        if (frame != null) {
            window.setBackgroundDrawable(
                BitmapDrawable(resources, frame.sharp).apply { gravity = Gravity.FILL }
            )
        }

        setContent {
            NegativeSpaceTheme {
                val background = AppColor.background
                SweepHost(
                    initialFrame = frame,
                    // 波放完把背景换回页面色：AI 页如果有透明区域，不能一直透出旧截图
                    onFinished = {
                        window.setBackgroundDrawable(ColorDrawable(background.toArgb()))
                    }
                ) {
                    AiEditScreen(
                        ownerActivity = this@FeedAiActivity,
                        exitGate = consentExitGate,
                        initialUri = intent.getStringExtra(EXTRA_IMAGE_URI)
                            ?.let { runCatching { android.net.Uri.parse(it) }.getOrNull() },
                        onBack = { buttonCenter, buttonRadius ->
                            edgeGestureActive = false
                            edgeTouchY = -1f
                            val decor = window?.decorView
                            val w = decor?.width?.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
                            val h = decor?.height?.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
                            val (origin, radius) = SweepReturnOrigin.forBackButton(
                                buttonCenter = buttonCenter,
                                buttonRadius = buttonRadius,
                                windowWidth = w,
                                windowHeight = h,
                                density = resources.displayMetrics.density
                            )
                            finishWithRipple(origin, radius)
                        }
                    )
                }
            }
        }
    }

    override fun finish() {
        finishWithRipple(origin = null, startRadius = 0f)
    }

    private fun finishWithRipple(origin: Offset?, startRadius: Float) {
        // Actual committed exit only. Synchronously seal the page before any screenshot or early return.
        if (consentExitGate.commit()) {
            super.finish()
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                @Suppress("DEPRECATION")
                overridePendingTransition(R.anim.transition_none, R.anim.transition_none)
            }
            return
        }
        if (rippleFinishStarted || isFinishing || isDestroyed || isTaskRoot || isChangingConfigurations ||
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
        ) {
            super.finish()
            return
        }
        val decor = window?.decorView
        if (decor == null || decor.width <= 0 || decor.height <= 0 || !decor.isAttachedToWindow) {
            super.finish()
            return
        }

        rippleFinishStarted = true
        val density = resources.displayMetrics.density
        val (resolvedOrigin, resolvedRadius) = if (origin != null && startRadius > 0f) {
            origin to startRadius
        } else {
            SweepReturnOrigin.forFallback(
                lastEntryOrigin = SweepHandoff.lastOrigin,
                lastEntryRadius = SweepHandoff.lastStartRadius,
                windowHeight = decor.height,
                density = density
            )
        }
        val isDark = when (ThemeRuntime.mode) {
            ThemeRuntime.DARK -> true
            ThemeRuntime.LIGHT -> false
            else -> (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES
        }

        SweepCapture.capture(this, resolvedOrigin, resolvedRadius, isDark) { frame ->
            if (frame != null) {
                SweepHandoff.putReturn(frame)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                overrideActivityTransition(
                    Activity.OVERRIDE_TRANSITION_CLOSE,
                    R.anim.transition_none,
                    R.anim.transition_none
                )
            }
            super.finish()
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                @Suppress("DEPRECATION")
                overridePendingTransition(R.anim.transition_none, R.anim.transition_none)
            }
        }
    }
}
