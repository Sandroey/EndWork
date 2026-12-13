package com.example.mpfor200.screens

import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.graphics.toArgb
import com.example.mpfor200.screens.ai.AiEditScreen
import com.example.mpfor200.ui.glass.sweep.SweepHandoff
import com.example.mpfor200.ui.glass.sweep.SweepHost
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.NegativeSpaceTheme
import com.example.mpfor200.ui.theme.ThemeRuntime

/** AI Tab 的宿主：内容在 [AiEditScreen]（Material 3 / Gemini 风格的"一句话修图"页） */
class FeedAiActivity : ComponentActivity() {

    companion object {
        const val EXTRA_IMAGE_URI = "image_uri"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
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
}
