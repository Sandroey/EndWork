package com.example.mpfor200

import android.app.Application
import com.example.mpfor200.tools.SettingsManager
import com.example.mpfor200.ui.theme.ThemeRuntime

class NegativeSpaceApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // 系统可能直接恢复相册、AI 或详情页，先统一加载外观设置。
        SettingsManager.init(this)
        ThemeRuntime.sync()
    }
}
