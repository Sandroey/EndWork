package com.example.mpfor200.camera.config

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect

/**
 * 拍摄画幅规格（Clean-Room 重构：覆盖 XPAN 65:24 宽画幅、X2D 4:3 中画幅及常用比例）。
 *
 * 与取景框裁切遮罩、构图辅助线、以及成片中心裁切共享同一份比例定义，
 * 保证“所见即所得”且绝不拉伸像素。
 */
enum class AspectRatioSpec(
    val id: String,
    val label: String,
    val shortLabel: String,
    val ratioW: Int,
    val ratioH: Int,
    val isWideCinema: Boolean = false,
    val desc: String
) {
    RATIO_4_3("4_3", "4:3 中画幅", "4:3", 4, 3, false, "经典 4:3 中画幅比例，充分利用传感器有效像素。"),
    XPAN_65_24("65_24", "65:24 XPAN", "65:24", 65, 24, true, "哈苏 XPAN 超宽画幅（2.71:1），横屏电影叙事感拉满。"),
    RATIO_3_2("3_2", "3:2 胶片", "3:2", 3, 2, false, "135 全画幅胶片经典比例，平衡横竖视野。"),
    RATIO_1_1("1_1", "1:1 方形", "1:1", 1, 1, false, "经典方画幅构图，聚焦中心秩序与留白。"),
    RATIO_16_9("16_9", "16:9 宽屏", "16:9", 16, 9, true, "电影宽屏比例，适合大场景风光与街拍。"),
    FULL("full", "全画幅", "FULL", 0, 0, false, "保持相机传感器完整输出，不做额外比例裁切。");

    /** 竖屏预览框内对应的宽高比（width / height） */
    fun previewAspect(): Float = when (this) {
        RATIO_4_3 -> 3f / 4f
        XPAN_65_24 -> 65f / 24f     // XPAN 在预览中以宽画幅遮罩居中呈现
        RATIO_3_2 -> 2f / 3f
        RATIO_1_1 -> 1f
        RATIO_16_9 -> 16f / 9f
        FULL -> 3f / 4f
    }

    /**
     * 计算目标画幅在 [srcW]×[srcH] 像素图上的居中裁切矩形（无拉伸）。
     * 宽画幅（XPAN 65:24 / 16:9）始终按横向宽幅裁切；常规比例自动跟随照片当前朝向。
     */
    fun computeCropRect(srcW: Int, srcH: Int): Rect {
        if (srcW <= 0 || srcH <= 0 || ratioW == 0 || ratioH == 0) {
            return Rect(0, 0, srcW.coerceAtLeast(0), srcH.coerceAtLeast(0))
        }
        val target = if (isWideCinema || srcW >= srcH) {
            ratioW.toFloat() / ratioH.toFloat()
        } else {
            ratioH.toFloat() / ratioW.toFloat()
        }
        val current = srcW.toFloat() / srcH.toFloat()
        return if (current > target) {
            val newW = (srcH * target).toInt().coerceIn(1, srcW)
            val left = ((srcW - newW) / 2).coerceAtLeast(0)
            Rect(left, 0, left + newW, srcH)
        } else {
            val newH = (srcW / target).toInt().coerceIn(1, srcH)
            val top = ((srcH - newH) / 2).coerceAtLeast(0)
            Rect(0, top, srcW, top + newH)
        }
    }

    /** 纯 Kotlin 几何版裁切框（返回 left, top, width, height），供 JVM 单测调用 */
    fun computeCropBounds(srcW: Int, srcH: Int): IntArray {
        if (srcW <= 0 || srcH <= 0 || ratioW == 0 || ratioH == 0) {
            return intArrayOf(0, 0, srcW.coerceAtLeast(0), srcH.coerceAtLeast(0))
        }
        val target = if (isWideCinema || srcW >= srcH) {
            ratioW.toFloat() / ratioH.toFloat()
        } else {
            ratioH.toFloat() / ratioW.toFloat()
        }
        val current = srcW.toFloat() / srcH.toFloat()
        return if (current > target) {
            val newW = (srcH * target).toInt().coerceIn(1, srcW)
            val left = ((srcW - newW) / 2).coerceAtLeast(0)
            intArrayOf(left, 0, newW, srcH)
        } else {
            val newH = (srcW / target).toInt().coerceIn(1, srcH)
            val top = ((srcH - newH) / 2).coerceAtLeast(0)
            intArrayOf(0, top, srcW, newH)
        }
    }

    fun cropBitmap(source: Bitmap): Bitmap {
        if (this == FULL) return source
        val b = computeCropBounds(source.width, source.height)
        if (b[0] == 0 && b[1] == 0 && b[2] == source.width && b[3] == source.height) return source
        return Bitmap.createBitmap(source, b[0], b[1], b[2], b[3])
    }

    companion object {
        fun fromId(id: String?): AspectRatioSpec =
            entries.firstOrNull { it.id == id } ?: RATIO_4_3
    }
}

/**
 * 拍摄计算管线引擎模式（对应 Hassle-Kam 五大拍摄管线 + 标准直出）。
 */
enum class CaptureEngineMode(
    val id: String,
    val label: String,
    val shortLabel: String,
    val desc: String
) {
    STANDARD("std", "拍照", "拍照", "自动在原生单拍、快速 HQ 与快速夜景间切换，兼顾 1 秒内出片与暗光画质。"),
    FAST("fast", "一瞬闪拍", "一瞬闪拍", "主摄原生 12.6MP，禁用滤镜。长按快门高速连拍，最多 30 张。"),
    ULTRA_200MP("ultra200", "两亿超清", "两亿超清", "最高优先级 50MP / 200MP 多帧超清模式，不受自动 HQ、夜景或智能处理打断。"),
    HDR("hdr", "Ultra HDR", "HDR", "优先 12.6MP 硬件 10-bit Ultra HDR 增益图直出，不支持时无缝降级 16-bit RAW 与线性 HDR。"),
    HQ("hq", "高质量多帧", "HQ", "主动尝试本地多帧配准融合（最多 4 帧），按清晰度、光照与运动动态取舍。"),
    NIGHT_ART("night", "夜景", "夜景", "3s 全程本地采集融合显影；10s 端侧融合后云端精细降噪，过质检才采用。"),
    LIVE("live", "实况照片", "实况", "静态封面走照片流，动态片段使用真实相机视频流环形预录并封装 Motion Photo。"),
    HQ_RAW("raw", "HQ RAW", "RAW", "双流保存 16-bit DNG + 线性域局部 HDR 高光防断层显影（不支持 RAW 时自动降级）。");

    /** 像素档与拍摄方式解耦：两亿超清独占 50/200MP，其余模式按兼容能力使用 12/32MP。 */
    fun effectiveTier(requested: Int): Int = when {
        this == ULTRA_200MP -> if (requested == 50) 50 else 200
        requested == 0 -> 0
        this == FAST -> 0
        this == LIVE -> if (requested == 32) 32 else 0
        this == HQ_RAW -> if (requested == 32) 32 else 0
        else -> requested
    }

    val managesExposure: Boolean get() = this == HDR || this == NIGHT_ART

    fun supportsFlashPulse(tier: Int): Boolean =
        (this == STANDARD && tier != 50 && tier != 200) || this == FAST

    fun supportsAgent(tier: Int, hardwareNight: Boolean, localNightOnly: Boolean = false): Boolean = when (this) {
        STANDARD -> tier != 50 && tier != 200 && !localNightOnly
        HQ, HDR -> tier != 50 && tier != 200
        NIGHT_ART -> !hardwareNight && !localNightOnly && tier != 50 && tier != 200
        else -> false
    }

    companion object {
        fun fromId(id: String?): CaptureEngineMode =
            entries.firstOrNull { it.id == id } ?: STANDARD
    }
}

/**
 * 底部统一滑动模式条枚举（合并原拍摄引擎与拍照/智能构图/人像，移除底部 HDR 项并新增最高优先级「两亿超清」）：
 *  - 默认居中停在 [PHOTO]（拍照），左右可见相邻模式，边缘渐变淡出；
 *  - 只有 [PHOTO] 启用自动 HQ / 快速夜景判断，其余所有模式均保持独立执行、不被自动判断打断。
 */
enum class CameraUnifiedMode(
    val id: String,
    val label: String,
    val engineMode: CaptureEngineMode,
    val isUltra200Mp: Boolean = false,
    val isAutoCapable: Boolean = false
) {
    RAW("raw", "RAW", CaptureEngineMode.HQ_RAW),
    HQ("hq", "HQ", CaptureEngineMode.HQ),
    ULTRA_200MP("ultra200", "两亿超清", CaptureEngineMode.ULTRA_200MP, isUltra200Mp = true),
    NIGHT("night", "夜景", CaptureEngineMode.NIGHT_ART),
    FAST("fast", "一瞬闪拍", CaptureEngineMode.FAST),
    PHOTO("photo", "拍照", CaptureEngineMode.STANDARD, isAutoCapable = true),
    FRAME("frame", "智能构图", CaptureEngineMode.STANDARD),
    PORTRAIT("portrait", "人像", CaptureEngineMode.STANDARD),
    LIVE("live", "实况", CaptureEngineMode.LIVE);

    val supportsBurst: Boolean get() = this == FAST
    val allowsFilter: Boolean get() = this != FAST && this != PORTRAIT

    companion object {
        fun fromId(id: String?): CameraUnifiedMode =
            entries.firstOrNull { it.id == id } ?: PHOTO
    }
}

/**
 * HAL 硬件兼容黑名单持久化：
 * 某颗镜头在调用 Extensions / RAW / ANR-off 失败后立即记录，下次自动平滑降级不再试错卡顿。
 */
object DeviceBlacklistStore {
    private const val PREF = "camera_hal_blacklist_v1"

    fun isBroken(ctx: Context, feature: String, lensId: String): Boolean {
        return ctx.applicationContext
            .getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .getBoolean("${feature}_$lensId", false)
    }

    fun markBroken(ctx: Context, feature: String, lensId: String) {
        ctx.applicationContext
            .getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit()
            .putBoolean("${feature}_$lensId", true)
            .apply()
    }

    fun clearAll(ctx: Context) {
        ctx.applicationContext
            .getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .apply()
    }
}
