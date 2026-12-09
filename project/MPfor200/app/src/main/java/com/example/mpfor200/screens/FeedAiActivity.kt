package com.example.mpfor200.screens

import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.toArgb
import com.example.mpfor200.screens.ai.AiEditScreen
import com.example.mpfor200.ui.glass.sweep.SweepHandoff
import com.example.mpfor200.ui.glass.sweep.SweepHost
import com.example.mpfor200.ui.theme.AiPalettes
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
            // 每次进 AI 页换一套随机配色（单种子色调阶）。
            // 页面用 AppColor 读、波浪用 MaterialTheme 读，读的是同一套 —— 所以波的颜色就是这一页的颜色。
            val dark = when (ThemeRuntime.mode) {
                ThemeRuntime.DARK -> true
                ThemeRuntime.LIGHT -> false
                else -> isSystemInDarkTheme()
            }
            val aiPalette = remember { AiPalettes.random(dark) }

            NegativeSpaceTheme(palette = aiPalette) {
                SweepHost(
                    initialFrame = frame,
                    // 波放完把背景换回页面色：AI 页如果有透明区域，不能一直透出旧截图
                    onFinished = {
                        window.setBackgroundDrawable(ColorDrawable(AppColor.background.toArgb()))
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