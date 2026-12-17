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
    STANDARD("std", "标准显影", "标准", "常规单张拍摄 + 暗房负片显影动效，兼顾画质与速度。"),
    FAST("fast", "极速抓拍", "FAST", "零等待 ZSL 直出 + 异步队列落盘 + 非阻塞快门帘，支持高速连拍。"),
    HDR("hdr", "Ultra HDR", "HDR", "三层自适应：优先 12.6MP 硬件 10-bit Ultra HDR 增益图直出，不支持时无缝降级 16-bit RAW 与线性 HDR。"),
    HQ("hq", "高质量多帧", "HQ", "关闭硬件涂抹连拍 4 帧 → 锐度优选基准 → 相似变换融合 + Starlet 空洞小波精修。"),
    NIGHT_ART("night", "夜景 ART", "夜景", "自适应长短曝光包围（短曝保灯光 + 长曝积光子）+ 陀螺仪稳手十字线 + 流式线性光去鬼影融合。"),
    LIVE("live", "动态照片", "实况", "环形缓冲录制快门前后 3 秒 + CDF 影调同步 + Google Motion Photo XMP 封装。"),
    HQ_RAW("raw", "HQ RAW", "RAW", "双流保存 16-bit DNG + 线性域局部 HDR 高光防断层显影（不支持 RAW 时自动降级）。");

    companion object {
        fun fromId(id: String?): CaptureEngineMode =
            entries.firstOrNull { it.id == id } ?: STANDARD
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
