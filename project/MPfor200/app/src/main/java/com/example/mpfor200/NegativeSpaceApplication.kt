package com.example.mpfor200

import android.app.Application
import com.example.mpfor200.agent.session.AndroidMainAgentRuntime
import com.example.mpfor200.tools.SettingsManager
import com.example.mpfor200.ui.effects.AppSuccessCelebrationVisuals
import com.example.mpfor200.ui.theme.ThemeRuntime
import com.example.mpfor200.ui.transition.PageBackTransitionLifecycle

class NegativeSpaceApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // 系统可能直接恢复相册、AI 或详情页，先统一加载外观设置。
        SettingsManager.init(this)
        ThemeRuntime.sync()
        // Remove the actual window decoration before the existing pause capture.
        AppSuccessCelebrationVisuals.install(this)
        // 统一监听跨 Activity 返回交接，目标页自动承载高斯模糊 + 羽化覆盖动效
        registerActivityLifecycleCallbacks(PageBackTransitionLifecycle)
        AndroidMainAgentRuntime.install(this)
    }
}
