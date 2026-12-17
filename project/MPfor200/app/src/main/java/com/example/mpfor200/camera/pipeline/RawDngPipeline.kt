package com.example.mpfor200.camera.pipeline

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.DngCreator
import android.media.Image
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import com.example.mpfor200.imaging.ToneOps
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * HQ RAW (16-bit DNG) 能力探测、标准 DNG 落盘与线性域局部 HDR 显影（Clean-Room 实现）。
 *
 * 两档能力：
 *  - P0：运行时检测 `REQUEST_AVAILABLE_CAPABILITIES_RAW`，通过 Android 官方 `DngCreator`
 *        落盘标准 16-bit `.dng` 文件至系统相册（严格 `rawImage.use` 防止阻塞相机预览流）；
 *  - P1：纯 Kotlin 线性域局部 HDR 与高光防青色断层滚降（`RawLocalHdr`），行归一化 CCM +
 *        导向滤波局部宽容度映射，兼容无 RAW 权限机型的线性宽容度增强降级路径。
 */
object RawDngPipeline {

    private const val TAG = "RawDngPipeline"

    /** 运行时检测指定摄像头是否向第三方开放 RAW_SENSOR 采集能力 */
    fun hasRawCapability(ctx: Context, cameraId: String): Boolean {
        return runCatching {
            val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return false
            val caps = cm.getCameraCharacteristics(cameraId)
                .get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: return false
            CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW in caps
        }.getOrDefault(false)
    }

    /** 将 Camera2 RAW_SENSOR 帧与 TotalCaptureResult 写出为标准 `.dng` 文件，自动安全关闭 Image */
    fun saveDngToMediaStore(
        ctx: Context,
        characteristics: CameraCharacteristics,
        captureResult: CaptureResult,
        rawImage: Image
    ): Uri? {
        return rawImage.use { img ->
            runCatching {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, "RAW_${System.currentTimeMillis()}.dng")
                    put(MediaStore.MediaColumns.MIME_TYPE, "image/x-adobe-dng")
                    if (Build.VERSION.SDK_INT > Build.VERSION_CODES.P) {
                        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/BlackWhite/RAW")
                    }
                }
                val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return null
                ctx.contentResolver.openOutputStream(uri)?.use { os ->
                    DngCreator(characteristics, captureResult).use { dng ->
                        dng.writeImage(os, img)
                    }
                } ?: return null
                uri
            }.onFailure { e ->
                Log.w(TAG, "DNG 落盘失败: ${e.message}")
            }.getOrNull()
        }
    }

    /** 将 CameraX `OUTPUT_FORMAT_RAW_JPEG` 拍出的 `.dng` 缓存文件拷贝至系统相册 `Pictures/BlackWhite/RAW` */
    fun saveDngFileToMediaStore(ctx: Context, dngFile: java.io.File): Uri? {
        if (!dngFile.exists() || dngFile.length() < 1024L) return null
        return runCatching {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "RAW_${System.currentTimeMillis()}.dng")
                put(MediaStore.MediaColumns.MIME_TYPE, "image/x-adobe-dng")
                if (Build.VERSION.SDK_INT > Build.VERSION_CODES.P) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/BlackWhite/RAW")
                }
            }
            val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return null
            ctx.contentResolver.openOutputStream(uri)?.use { os ->
                dngFile.inputStream().use { ins -> ins.copyTo(os) }
            } ?: return null
            uri
        }.onFailure { e ->
            Log.w(TAG, "DNG 拷贝至相册失败: ${e.message}")
        }.getOrNull()
    }
}

/**
 * 纯 Kotlin 线性域局部 HDR 与高光防断层算子（对应 Hassle-Kam RawHq P1 进阶算法）。
 */
object RawLocalHdr {

    /**
     * 行归一化 3×3 色彩校正矩阵（保证白点 [1,1,1] 映射后仍为 [1,1,1]，防止偏色与高光染色）。
     */
    fun normalizeCcmRows(ccm: FloatArray): FloatArray {
        require(ccm.size == 9) { "CCM 必须为 3×3（9 个元素）" }
        val out = ccm.copyOf()
        for (row in 0 until 3) {
            val base = row * 3
            val sum = out[base] + out[base + 1] + out[base + 2]
            if (kotlin.math.abs(sum) > 1e-4f) {
                out[base] /= sum
                out[base + 1] /= sum
                out[base + 2] /= sum
            }
        }
        return out
    }

    /**
     * 线性域局部 HDR + 单调高光防青色/洋红断层滚降：
     *  1. 将像素转至物理线性光；
     *  2. 使用 O(N) 自导向滤波提取平滑局部亮度图（`illum`），在不晕边的前提下压高光、提暗部；
     *  3. 对超过 `shoulder`（0.78）的高光通道按最大通道做等比柔和滚降 + 温和去饱和，
     *     防止单通道饱和截断导致过曝边缘出现青色/洋红伪色。
     */
    fun applyLocalHdr(
        pixels: IntArray,
        width: Int,
        height: Int,
        shadowBoost: Float = 0.42f,
        highlightCompress: Float = 0.35f
    ) {
        if (pixels.size < width * height || width < 8 || height < 8) return
        val n = width * height
        val linR = FloatArray(n)
        val linG = FloatArray(n)
        val linB = FloatArray(n)
        val linY = FloatArray(n)

        for (i in 0 until n) {
            val p = pixels[i]
            val r = NightStreamSession.srgbToLinear((p shr 16) and 0xFF)
            val g = NightStreamSession.srgbToLinear((p shr 8) and 0xFF)
            val b = NightStreamSession.srgbToLinear(p and 0xFF)
            linR[i] = r
            linG[i] = g
            linB[i] = b
            linY[i] = (0.2126f * r + 0.7152f * g + 0.0722f * b).coerceIn(0f, 1f)
        }

        // 导向滤波计算保边局部光照底图（半径随图幅自适应，保边无光晕）
        val radius = (minOf(width, height) / 48).coerceIn(4, 18)
        val illum = ToneOps.guidedFilter(linY, width, height, radius, eps = 0.025f)

        val shoulder = 0.78f
        for (i in 0 until n) {
            val base = illum[i].coerceIn(0.002f, 1f)
            // 暗部平滑提亮、高光局部回压
            val lift = (1f + shadowBoost * (1f - base).pow(2.2f))
            val compress = 1f - highlightCompress * max(0f, base - 0.65f) / 0.35f
            val localGain = (lift * compress).coerceIn(0.65f, 1.85f)

            var r = linR[i] * localGain
            var g = linG[i] * localGain
            var b = linB[i] * localGain

            // 单调高光滚降防青色/洋红断层：按峰值通道统一压缩，保持色相恒定并平滑退向中性白
            val peak = max(r, max(g, b))
            if (peak > shoulder) {
                val excess = peak - shoulder
                val span = 1f - shoulder
                val newPeak = shoulder + span * (excess / (excess + span))
                val k = newPeak / peak
                r *= k
                g *= k
                b *= k
                val desat = ((newPeak - shoulder) / span).coerceIn(0f, 1f) * 0.35f
                val l = 0.2126f * r + 0.7152f * g + 0.0722f * b
                r += (l - r) * desat
                g += (l - g) * desat
                b += (l - b) * desat
            }

            val a = pixels[i] ushr 24
            pixels[i] = (a shl 24) or
                (NightStreamSession.linearToSrgb(r) shl 16) or
                (NightStreamSession.linearToSrgb(g) shl 8) or
                NightStreamSession.linearToSrgb(b)
        }
    }

    fun applyLocalHdrBitmap(source: Bitmap): Bitmap {
        val out = source.copy(Bitmap.Config.ARGB_8888, true)
        val w = out.width
        val h = out.height
        val px = IntArray(w * h)
        out.getPixels(px, 0, w, 0, 0, w, h)
        applyLocalHdr(px, w, h)
        out.setPixels(px, 0, w, 0, 0, w, h)
        return out
    }
}
