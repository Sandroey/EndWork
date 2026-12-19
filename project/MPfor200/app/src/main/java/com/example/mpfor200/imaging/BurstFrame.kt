package com.example.mpfor200.imaging

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Rect
import com.example.mpfor200.camera.config.AspectRatioSpec
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlin.math.roundToInt

/**
 * CameraX 的 JPEG 已含硬件变焦，只有取景框上额外放大的部分需要在上传前裁切。
 * 每次只解码一帧，恢复到原生帧尺寸供服务端按固定倍率融合，避免解码 50/200MP 成片。
 */
internal fun burstFrameBytes(
    file: File,
    remainingZoom: Float,
    aspect: AspectRatioSpec = AspectRatioSpec.FULL,
    style: PhotoStyle = PhotoStyle.ORIGINAL,
    filter: CameraFilter? = null
): ByteArray {
    require(remainingZoom.isFinite() && remainingZoom >= 1f)
    if (remainingZoom <= 1.001f && style == PhotoStyle.ORIGINAL && (filter == null || filter.isOriginal || filter.cloud) &&
        (aspect == AspectRatioSpec.FULL || aspect == AspectRatioSpec.RATIO_4_3)) return file.readBytes()

    try {
        var w = 0
        var h = 0
        val region = ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val source = info.size
            val output = aspect.computeCropBounds(source.width, source.height)
            w = output[2]
            h = output[3]
            val width = (w / remainingZoom).roundToInt().coerceIn(1, w)
            val height = (h / remainingZoom).roundToInt().coerceIn(1, h)
            val x = (source.width - width) / 2
            val y = (source.height - height) / 2
            decoder.crop = Rect(x, y, x + width, y + height)
        }
        val frame = try {
            Bitmap.createScaledBitmap(region, w, h, true)
        } catch (error: Throwable) {
            region.recycle()
            throw error
        }
        if (frame !== region) region.recycle()
        try {
            val output = ByteArrayOutputStream()
            val styled = filter?.applyLocal(frame) ?: if (style == PhotoStyle.ORIGINAL) frame else FilterProcessor.apply(frame, style)
            try {
                if (!styled.compress(Bitmap.CompressFormat.JPEG, 97, output)) throw IOException("连拍帧编码失败")
                return output.toByteArray()
            } finally {
                if (styled !== frame) styled.recycle()
            }
        } finally {
            frame.recycle()
        }
    } catch (error: OutOfMemoryError) {
        // 不得以未裁切的原图代替用户选择的取景范围。
        throw IOException("内存不足，无法处理数字变焦连拍", error)
    }
}
