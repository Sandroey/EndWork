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

    // 只影响主动选择的拍摄滤镜。默认不上传照片。
    var cloudCameraFilters: Boolean
        get() = sp().getBoolean("cloudCameraFilters", false)
        set(value) = sp().edit().putBoolean("cloudCameraFilters", value).apply()

    var autoEnhance: Boolean
        get() = sp().getBoolean("autoEnhance", true)
        set(value) = sp().edit().putBoolean("autoEnhance", value).apply()

    var clarityOptimize: Boolean
        get() = sp().getBoolean("clarityOptimize", true)
        set(value) = sp().edit().putBoolean("clarityOptimize", value).apply()

    var resolutionUpscale: Boolean
        get() = sp().getBoolean("resolutionUpscale", false)
        set(value) = sp().edit().putBoolean("resolutionUpscale", value).apply()

    /**
     * 拍摄后是否做 32MP 超分（Lanczos3 + 降噪 + USM）。
     *
     * 背景：本机主摄的 JPEG 上限被厂商锁在 4096x3072（12.6MP），50MP 通道
     * 要特权权限才能拿到。所以「高像素」用经典超分补：12.6MP → 约 32MP。
     * 这是放大算法，不新增真实细节，论文里要与深度超分分开表述。
     */
    var superResolution32: Boolean
        get() = sp().getBoolean("superResolution32", false)
        set(value) = sp().edit().putBoolean("superResolution32", value).apply()

    /**
     * 是否启用「50MP 模式」：连拍 6 帧上传服务端做多帧融合 + 学习型放大。
     *
     * 为什么不是端侧做：50MP 的 float32 累加器要 576MB，手机必 OOM；
     * 端侧只负责连拍和上传，重计算在服务端（见 backend/app/services/multiframe.py）。
     */
    var multiFrameSuperRes: Boolean
        get() = sp().getBoolean("multiFrameSuperRes", false)
        set(value) = sp().edit().putBoolean("multiFrameSuperRes", value).apply()
    /** 超分目标像素数（百万），默认 32 */
    /**
     * 多帧超分的目标像素数（百万）：50 或 200。
     *
     * 50  = 融合结果(12.6MP) → ESPCN×2 → 50.3MP，一次网络放大
     * 200 = 融合结果 → Lanczos×2(50MP) → ESPCN×2 → 201MP，仍只有一次网络放大
     *
     * 不走「网络连放两次」：第二遍是在第一遍编出来的细节上再编，误差累积成塑料感。
     */
    var superResolutionTargetMp: Int
        get() = sp().getInt("superResolutionTargetMp", 50)
        set(value) = sp().edit().putInt("superResolutionTargetMp", value).apply()
    var superResolutionMegapixels: Float
        get() = sp().getFloat("superResolutionMegapixels", 32f)
        set(value) = sp().edit().putFloat("superResolutionMegapixels", value).apply()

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

    /** 支持多选叠加的构图辅助线集合（逗号分隔存储，完全兼容旧版单选字符串） */
    var compositionModes: Set<String>
        get() {
            if (!compositionEnabled) return emptySet()
            val raw = sp().getString("compositionModes", null)
            val parsed = (raw ?: compositionMode)
                .split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toSet()
            return parsed
        }
        set(value) {
            val clean = value.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
            sp().edit()
                .putBoolean("compositionEnabled", clean.isNotEmpty())
                .putString("compositionModes", clean.joinToString(","))
                .apply {
                    if (clean.isNotEmpty()) putString("compositionMode", clean.first())
                }
                .apply()
        }

    // ==================== 外观 ====================

    /** 主题模式：light / dark / system。默认浅色（"留白" 本身就是浅色设计）。 */
    var themeMode: String
        get() = sp().getString("themeMode", "light") ?: "light"
        set(value) = sp().edit().putString("themeMode", value).apply()

    /** 只保存色相，切换深浅色时从同一色相重新生成色板。 */
    var themeHue: Int?
        get() = sp().getInt("themeHue", -1).takeIf { it in 0..359 }
        set(value) = sp().edit().putInt("themeHue", value ?: -1).apply()

    // ==================== 地图标记 ====================

    var showOtherMarkers: Boolean
        get() = sp().getBoolean("showOtherMarkers", true)
        set(value) = sp().edit().putBoolean("showOtherMarkers", value).apply()

    var autoTagLocation: Boolean
        get() = sp().getBoolean("autoTagLocation", true)
        set(value) = sp().edit().putBoolean("autoTagLocation", value).apply()

    // ==================== 拍摄偏好（HDR 开关与夜景档位） ====================

    /** 顶部手动 HDR 开关用户偏好（默认开启，冲突时暂挂并在退出冲突后自动恢复） */
    var hdrPreference: Boolean
        get() = sp().getBoolean("hdrPreference", true)
        set(value) = sp().edit().putBoolean("hdrPreference", value).apply()

    /** 夜景档位持久化（3s 本地 / 10s 端云；旧版 AUTO/MAX 统一迁移为 3s） */
    var nightTierId: String
        get() = when (sp().getString("nightTierId", "3s")?.trim()?.lowercase()) {
            "10s", "cloud_10s" -> "10s"
            else -> "3s"
        }
        set(value) = sp().edit().putString("nightTierId", if (value == "10s") "10s" else "3s").apply()
}
