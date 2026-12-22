package com.example.mpfor200.imaging

import android.graphics.Bitmap
import android.util.Log
import com.example.mpfor200.camera.config.CameraUnifiedMode

/** 一次快门冻结风格、调色盘和处理方式，后续切换不影响已经拍下的照片。 */
internal class CameraFilter private constructor(
    val look: CameraLook,
    val cloud: Boolean,
    val strength: Float,
    val palette: CameraTonePalette = CameraTonePalette.Neutral
) {
    val label get() = look.label
    val isOriginal get() = look.id == CameraLook.original.id && palette.isNeutral

    fun applyLocal(source: Bitmap): Bitmap {
        if (cloud || isOriginal) return source
        return try {
            CameraTone.render(source, look, strength, palette)
        } catch (error: OutOfMemoryError) {
            Log.w("CameraTone", "内存不足，保留滤镜处理前的照片")
            source
        }
    }

    companion object {
        fun select(
            mode: CameraUnifiedMode,
            id: String?,
            cloudEnabled: Boolean,
            strength: Float = 1f,
            palette: CameraTonePalette = CameraTonePalette.Neutral
        ): CameraFilter {
            val selected = CameraLook.at(id)
            val available = mode.allowsFilter && (cloudEnabled || !selected.cloudOnly)
            val look = if (available) selected else CameraLook.original
            val activePalette = if (mode.allowsFilter) palette else CameraTonePalette.Neutral
            return CameraFilter(look, cloudEnabled && look != CameraLook.original, strength, activePalette)
        }
    }
}
