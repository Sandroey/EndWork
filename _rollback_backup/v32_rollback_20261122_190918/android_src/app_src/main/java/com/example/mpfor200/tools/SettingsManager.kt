package com.example.mpfor200.tools

import android.content.Context
import android.content.SharedPreferences

/**
 * 设置持久化：所有设置项通过 SharedPreferences 保存/读取。
 * 使用前需调用 init(ctx)（MainActivity / SettingsActivity / CameraActivity 均已接入）。
 */
object SettingsManager {

    private const val PREF = "bw_settings"

    @Volatile
    private var prefs: SharedPreferences? = null

    fun init(ctx: Context) {
        if (prefs == null) {
            synchronized(this) {
                if (prefs == null) {
                    prefs = ctx.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                }
            }
        }
    }

    private fun sp(): SharedPreferences =
        prefs ?: throw IllegalStateException("SettingsManager.init(ctx) must be called before use")

    // ==================== 智能图像处理 ====================

    var autoEnhance: Boolean
        get() = sp().getBoolean("autoEnhance", true)
        set(value) = sp().edit().putBoolean("autoEnhance", value).apply()

    var clarityOptimize: Boolean
        get() = sp().getBoolean("clarityOptimize", true)
        set(value) = sp().edit().putBoolean("clarityOptimize", value).apply()

    var resolutionUpscale: Boolean
        get() = sp().getBoolean("resolutionUpscale", false)
        set(value) = sp().edit().putBoolean("resolutionUpscale", value).apply()

    var defaultFilter: String
        get() = sp().getString("defaultFilter", "通透自然") ?: "通透自然"
        set(value) = sp().edit().putString("defaultFilter", value).apply()

    var processingMode: String
        get() = sp().getString("processingMode", "混合模式") ?: "混合模式"
        set(value) = sp().edit().putString("processingMode", value).apply()

    // ==================== AI 智能助手 ====================

    var autoCaption: Boolean
        get() = sp().getBoolean("autoCaption", true)
        set(value) = sp().edit().putBoolean("autoCaption", value).apply()

    var autoBeautify: Boolean
        get() = sp().getBoolean("autoBeautify", true)
        set(value) = sp().edit().putBoolean("autoBeautify", value).apply()

    var autoPublish: Boolean
        get() = sp().getBoolean("autoPublish", false)
        set(value) = sp().edit().putBoolean("autoPublish", value).apply()

    /** 出片是否压署名水印（发布链路开关） */
    /** 相机内实时构图教练（AI 构图） */
    var aiCoachEnabled: Boolean
        get() = sp().getBoolean("aiCoachEnabled", true)
        set(value) = sp().edit().putBoolean("aiCoachEnabled", value).apply()

    /** AI 建议取景框时是否自动调整倍率（默认开） */
    /** 教练是否语音播报（默认关，避免公共场合尴尬） */
    var aiCoachVoice: Boolean
        get() = sp().getBoolean("aiCoachVoice", false)
        set(value) = sp().edit().putBoolean("aiCoachVoice", value).apply()

    var watermarkEnabled: Boolean
        get() = sp().getBoolean("watermarkEnabled", false)
        set(value) = sp().edit().putBoolean("watermarkEnabled", value).apply()

    var jimengApiKey: String
        get() = sp().getString("jimengApiKey", "") ?: ""
        set(value) = sp().edit().putString("jimengApiKey", value).apply()

    // ==================== 构图辅助 ====================

    var compositionEnabled: Boolean
        get() = sp().getBoolean("compositionEnabled", false)
        set(value) = sp().edit().putBoolean("compositionEnabled", value).apply()

    var compositionMode: String
        get() = sp().getString("compositionMode", "thirds") ?: "thirds"
        set(value) = sp().edit().putString("compositionMode", value).apply()

    // ==================== 外观 ====================

    /** 主题模式：light / dark / system。默认浅色（"留白" 本身就是浅色设计）。 */
    var themeMode: String
        get() = sp().getString("themeMode", "light") ?: "light"
        set(value) = sp().edit().putString("themeMode", value).apply()

    // ==================== 地图标记 ====================

    var showOtherMarkers: Boolean
        get() = sp().getBoolean("showOtherMarkers", true)
        set(value) = sp().edit().putBoolean("showOtherMarkers", value).apply()

    var autoTagLocation: Boolean
        get() = sp().getBoolean("autoTagLocation", true)
        set(value) = sp().edit().putBoolean("autoTagLocation", value).apply()
}
