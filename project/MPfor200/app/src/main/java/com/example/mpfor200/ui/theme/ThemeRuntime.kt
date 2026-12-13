package com.example.mpfor200.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.mpfor200.tools.SettingsManager

/** 所有 Activity 共享主题模式和色相，各窗口按自己的明暗模式生成色板。 */
object ThemeRuntime {

    const val LIGHT = "light"
    const val DARK = "dark"
    const val SYSTEM = "system"

    /** 默认浅色 —— 这是「留白」的主视觉。 */
    var mode by mutableStateOf(LIGHT)
        private set

    var hue by mutableStateOf<Int?>(null)
        private set

    /** 从 SharedPreferences 读一次（SettingsManager.init 之后调用）。 */
    fun sync() {
        mode = SettingsManager.themeMode
        hue = SettingsManager.themeHue
    }

    fun selectNextHue() {
        val next = AiPalettes.nextHue(hue)
        hue = next
        SettingsManager.themeHue = next
    }

    fun set(newMode: String) {
        val normalized = when (newMode) {
            DARK, SYSTEM -> newMode
            else -> LIGHT
        }
        mode = normalized
        SettingsManager.themeMode = normalized
    }

    fun label(): String = when (mode) {
        DARK -> "深色"
        SYSTEM -> "跟随系统"
        else -> "浅色"
    }
}
