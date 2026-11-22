package com.example.mpfor200.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.mpfor200.tools.SettingsManager

/**
 * 运行期主题模式。
 *
 * 为什么需要它：主题原来由 `isSystemInDarkTheme()` 直接决定，系统进入夜间模式后
 * 整套「留白」会被切成深色，浅色的液态玻璃也就不存在了。这里把模式放进 Compose
 * 状态：设置页切一下，当前界面立即重组换肤，冷启动时再 [sync] 一次持久化值。
 */
object ThemeRuntime {

    const val LIGHT = "light"
    const val DARK = "dark"
    const val SYSTEM = "system"

    /** 默认浅色 —— 这是「留白」的主视觉。 */
    var mode by mutableStateOf(LIGHT)
        private set

    /** 从 SharedPreferences 读一次（SettingsManager.init 之后调用）。 */
    fun sync() {
        mode = runCatching { SettingsManager.themeMode }.getOrDefault(LIGHT)
    }

    fun set(newMode: String) {
        val normalized = when (newMode) {
            DARK, SYSTEM -> newMode
            else -> LIGHT
        }
        mode = normalized
        runCatching { SettingsManager.themeMode = normalized }
    }

    fun label(): String = when (mode) {
        DARK -> "深色"
        SYSTEM -> "跟随系统"
        else -> "浅色"
    }
}
