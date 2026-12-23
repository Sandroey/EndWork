package com.example.mpfor200.screens

import android.app.Activity
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import com.example.mpfor200.R
import com.example.mpfor200.screens.ai.AiEditScreen
import com.example.mpfor200.ui.glass.sweep.SweepCapture
import com.example.mpfor200.ui.glass.sweep.SweepHandoff
import com.example.mpfor200.ui.glass.sweep.SweepHost
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.NegativeSpaceTheme
import com.example.mpfor200.ui.theme.ThemeRuntime

/** AI Tab 的宿主：内容在 [AiEditScreen]（Material 3 / Gemini 风格的"一句话修图"页），进出均保留水波纹转场 */
class FeedAiActivity : ComponentActivity() {

    companion object {
        const val EXTRA_IMAGE_URI = "image_uri"
    }

    private var rippleFinishStarted = false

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
        // 系统返回与左上角返回按钮统一触发水波纹退场，不走普通页面的模糊覆盖转场
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                finish()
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
                        initialUri = intent.getStringExtra(EXTRA_IMAGE_URI)
                            ?.let { runCatching { android.net.Uri.parse(it) }.getOrNull() },
                        onBack = { finish() }
                    )
                }
            }
        }
    }

    override fun finish() {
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
        val origin = SweepHandoff.lastOrigin ?: Offset(48f * density, decor.height - 56f * density)
        val radius = SweepHandoff.lastStartRadius.takeIf { it > 0f } ?: (26f * density)
        val isDark = when (ThemeRuntime.mode) {
            ThemeRuntime.DARK -> true
            ThemeRuntime.LIGHT -> false
            else -> (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES
        }

        SweepCapture.capture(this, origin, radius, isDark) { frame ->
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
