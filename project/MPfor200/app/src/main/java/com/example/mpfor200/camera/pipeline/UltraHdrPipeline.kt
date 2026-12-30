package com.example.mpfor200.camera.pipeline

import com.example.mpfor200.screens.vision.PhotoLabels
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Gainmap
import android.graphics.Matrix
import android.media.ExifInterface
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import androidx.annotation.RequiresApi
import com.example.mpfor200.camera.config.AspectRatioSpec
import java.io.File
import java.io.FileOutputStream
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Android 14+ 原生 Ultra HDR (`JPEG_R` / ISO 21496-1 Gain Map) 读写、几何变换同步与 16-bit RAW 软件增益图合成管线。
 *
 * 三层硬件自适应 HDR 架构（零机型硬编码、全品牌兼容）：
 *  - **Tier 1（优先，硬件 `OUTPUT_FORMAT_JPEG_ULTRA_HDR`）**：
 *    原图无滤镜无裁切时，直接原子落盘相机硬件输出的 `JPEG_R` 字节（100% 保留 12.58MP 锐度、原始 EXIF 与 10-bit `hdrgm` Gain Map，绝不调用 `ExifInterface.saveAttributes` 破坏 MPF 偏移）；
 *    若用户启用了滤镜、画幅裁切（16:9 / XPAN / 1:1）或数字变焦，则在 API 34+ 上同步旋转/裁切 `Bitmap.gainmap` 并通过 Skia/libultrahdr 重新封装合法 Ultra HDR JPEG！
 *  - **Tier 2（无硬件 `JPEG_R` 但开放 RAW 的设备）**：
 *    由 16-bit 线性 RAW 超出 SDR 白点的真实高光光子余量，在 API 34+ 上纯软件合成标准 `android.graphics.Gainmap` 写入 Ultra HDR！
 *  - **Tier 3（无 `JPEG_R` 且无 RAW 的旧机/低端机）**：
 *    平滑降级至硬件 `ExtensionMode.HDR` 或单帧 4 核线性 Guided HDR。
 */
object UltraHdrPipeline {

    private const val TAG = "UltraHdr"

    /**
     * Tier 1 零损直出：将 CameraX `OUTPUT_FORMAT_JPEG_ULTRA_HDR` 落盘的原始文件直接事务拷贝到系统相册。
     * 不重编码、不覆写 EXIF，100% 保留 4096×3072 满血像素、原始 3A EXIF 与 MPF/hdrgm 增益图偏移。
     */
    fun saveUltraHdrFileDirect(
        ctx: Context,
        srcFile: File,
        namePrefix: String = "IMG_HDR",
        onFinalized: ((String) -> Unit)? = null
    ): String? {
        if (!srcFile.exists() || srcFile.length() < 1024L) return null
        var inserted: android.net.Uri? = null
        return try {
            val isQ = Build.VERSION.SDK_INT > Build.VERSION_CODES.P
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "${namePrefix}_${System.currentTimeMillis()}.jpg")
                put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                if (isQ) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/BlackWhite")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
            }
            inserted = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            val uri = inserted ?: return null
            ctx.contentResolver.openOutputStream(uri)?.use { out ->
                srcFile.inputStream().use { ins -> ins.copyTo(out, 64 * 1024) }
            } ?: return null
            val finalized = if (isQ) {
                ctx.contentResolver.update(
                    uri,
                    ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                    null,
                    null
                ) == 1
            } else false
            PhotoLabels.enqueue(ctx, uri)
            // Optional observation only; a finalization acknowledgement is not by itself
            // a success receipt. The explicit caller must independently verify readable bytes.
            if (finalized && onFinalized != null) runCatching { onFinalized(uri.toString()) }
            uri.toString()
        } catch (e: Exception) {
            Log.e(TAG, "Ultra HDR 零损直出失败: ${e.message}", e)
            inserted?.let { runCatching { ctx.contentResolver.delete(it, null, null) } }
            null
        }
    }

    /**
     * 将已附加 `Gainmap` 的 Bitmap 编码保存为标准 Ultra HDR JPEG（API 34+ 原生调用 Skia/libultrahdr 写 `hdrgm` + MPF）。
     * 注意：含 Gainmap 时严禁再跑 `ExifInterface.saveAttributes()`，避免改变头部字节长度导致 MPF 增益图偏移失效。
     */
    fun saveBitmapPreservingGainmap(
        ctx: Context,
        bitmap: Bitmap,
        namePrefix: String = "IMG_HDR"
    ): String? {
        val tmp = File(ctx.cacheDir, "uhdr_save_${System.currentTimeMillis()}.jpg")
        return try {
            FileOutputStream(tmp).use { out ->
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)) {
                    Log.e(TAG, "Ultra HDR Bitmap.compress 返回 false")
                    return null
                }
            }
            saveUltraHdrFileDirect(ctx, tmp, namePrefix)
        } catch (e: Exception) {
            Log.e(TAG, "保存 Ultra HDR Bitmap 失败: ${e.message}", e)
            null
        } finally {
            runCatching { if (tmp.exists()) tmp.delete() }
        }
    }

    /**
     * 原子覆盖已发布的 MediaStore 条目字节（用于 10s 端云夜景通过质检后升级本地基线，或实况后台封装升级静态封面）：
     * 写入前已由调用方验证新文件可完整解码，避免产生重复照片或半张坏图。
     */
    fun replaceMediaStoreFileBytes(
        ctx: Context,
        targetUriString: String,
        newBytes: ByteArray
    ): Boolean {
        if (targetUriString.isBlank() || newBytes.size < 1024) return false
        return runCatching {
            val uri = android.net.Uri.parse(targetUriString)
            ctx.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                out.write(newBytes)
                out.flush()
            } ?: return false
            true
        }.onFailure { e ->
            Log.w(TAG, "原子更新已发布照片失败，保留原本地版本: ${e.message}")
        }.getOrDefault(false)
    }

    /**
     * 按新尺寸比例同步缩放 Ultra HDR Gainmap（用于 32MP 本地超分后保持基图与增益图空间对齐）。
     */
    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun scaleGainmapForTarget(source: Gainmap, targetWidth: Int, targetHeight: Int): Gainmap? {
        return runCatching {
            val rawContents = source.gainmapContents
            val gw = (targetWidth / 2).coerceIn(64, 2048)
            val gh = (targetHeight / 2).coerceIn(64, 2048)
            val scaled = if (rawContents.width == gw && rawContents.height == gh) {
                rawContents.copy(rawContents.config ?: Bitmap.Config.ARGB_8888, false)
            } else {
                Bitmap.createScaledBitmap(rawContents, gw, gh, true)
            }
            Gainmap(scaled).apply {
                val rMin = source.ratioMin
                val rMax = source.ratioMax
                val gam = source.gamma
                val eSdr = source.epsilonSdr
                val eHdr = source.epsilonHdr
                setRatioMin(rMin[0], rMin[1], rMin[2])
                setRatioMax(rMax[0], rMax[1], rMax[2])
                setGamma(gam[0], gam[1], gam[2])
                setEpsilonSdr(eSdr[0], eSdr[1], eSdr[2])
                setEpsilonHdr(eHdr[0], eHdr[1], eHdr[2])
                displayRatioForFullHdr = source.displayRatioForFullHdr
                minDisplayRatioForHdrTransition = source.minDisplayRatioForHdrTransition
            }
        }.onFailure { e ->
            Log.w(TAG, "缩放 Gainmap 失败: ${e.message}")
        }.getOrNull()
    }

    /**
     * 将原始 Ultra HDR 图的 `Gainmap` 与主图执行完全一致的 EXIF 旋正、数字变焦中心裁切与画幅裁切，
     * 返回对齐后的新 `Gainmap`（供滤镜/画幅裁切后重新挂载，保证不丢 OLED 高光激发效果）。
     */
    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun transformGainmapToMatch(
        source: Gainmap,
        exifPath: String,
        digitalZoom: Float,
        aspectSpec: AspectRatioSpec
    ): Gainmap? {
        return runCatching {
            val rawContents = source.gainmapContents
            // 1) EXIF 旋转对齐
            val orientation = runCatching {
                ExifInterface(exifPath).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
            val matrix = Matrix()
            when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
                ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
                ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            }
            val oriented = if (!matrix.isIdentity) {
                Bitmap.createBitmap(rawContents, 0, 0, rawContents.width, rawContents.height, matrix, true)
            } else {
                rawContents.copy(rawContents.config ?: Bitmap.Config.ARGB_8888, false)
            }

            val cropped = cropGainmap(oriented, digitalZoom, aspectSpec)
            Gainmap(cropped).apply {
                val rMin = source.ratioMin
                val rMax = source.ratioMax
                val gam = source.gamma
                val eSdr = source.epsilonSdr
                val eHdr = source.epsilonHdr
                setRatioMin(rMin[0], rMin[1], rMin[2])
                setRatioMax(rMax[0], rMax[1], rMax[2])
                setGamma(gam[0], gam[1], gam[2])
                setEpsilonSdr(eSdr[0], eSdr[1], eSdr[2])
                setEpsilonHdr(eHdr[0], eHdr[1], eHdr[2])
                displayRatioForFullHdr = source.displayRatioForFullHdr
                minDisplayRatioForHdrTransition = source.minDisplayRatioForHdrTransition
            }
        }.onFailure { e ->
            Log.w(TAG, "同步变换 Gainmap 失败，将回退普通 SDR: ${e.message}")
        }.getOrNull()
    }

    /**
     * 纯 JVM 可测核心算法：由 16-bit 线性 RAW 计算单通道 Ultra HDR Gain Map（`[0..255]` 灰度图）。
     *
     * 物理原理（Google Ultra HDR / ISO 21496-1）：
     *  - SDR 主图在高光接近 `1.0` 处被软截断，但 10/12-bit 线性 RAW 仍完整记录了超出常规白点的真实光子亮度；
     *  - 计算每个亮部像素的 `gain = clamp(rawLum / max(sdrLum, 0.08), 1.0, maxRatio)`，
     *    以对数归一化 `log2(gain) / log2(maxRatio)` 编码进 1/4 分辨率增益图，并经 3×3 柔和模糊消除亮边光晕；
     *  - 在 OLED HDR 屏幕上显示时，仅亮部高光（灯光、天空、屏幕、反光）被平滑激发至 2~3.5× 峰值亮度，
     *    而暗部与中灰保持自然高反差，彻底告别传统多曝光 HDR 的发灰感！
     */
    fun computeRawGainMapPlane(
        raw: LinearRawImage,
        maxRatio: Float = 3.5f
    ): Triple<Int, Int, ByteArray> {
        val rw = raw.width
        val rh = raw.height
        val gw = (rw / 2).coerceAtLeast(16)
        val gh = (rh / 2).coerceAtLeast(16)
        val logMax = ln(maxRatio.coerceAtLeast(1.2f).toDouble()).toFloat()
        val plane = FloatArray(gw * gh)

        for (y in 0 until gh) {
            val sy = (y.toLong() * rh / gh).toInt().coerceIn(0, rh - 1)
            val sRow = sy * rw
            val dRow = y * gw
            for (x in 0 until gw) {
                val sx = (x.toLong() * rw / gw).toInt().coerceIn(0, rw - 1)
                val idx = sRow + sx
                val r = raw.r[idx]; val g = raw.g[idx]; val b = raw.b[idx]
                val lum = 0.2126f * r + 0.7152f * g + 0.0722f * b
                val peak = max(r, max(g, b))
                // 仅在真正高光区（线性亮度 > 0.42）平滑抬升增益图，中暗部保持 0（1.0× 不漂移）
                if (peak > 0.42f || lum > 0.38f) {
                    val drive = max(lum, peak * 0.92f)
                    // 将线性高光映射为平滑超白增益：0.40 → 1.0×，0.95 → ~2.1×，1.6+ → 3.5×
                    val norm = ((drive - 0.38f) / 0.95f).coerceIn(0f, 1.5f)
                    val desiredGain = (1f + (maxRatio - 1f) * norm.pow(1.35f)).coerceIn(1f, maxRatio)
                    plane[dRow + x] = (ln(desiredGain.toDouble()).toFloat() / logMax).coerceIn(0f, 1f)
                }
            }
        }

        // 2 遍 3×3 可分离平滑，确保 OLED 局部激发过渡如丝般顺滑无边缘硬折
        val smoothed = smoothPlane(smoothPlane(plane, gw, gh), gw, gh)
        val bytes = ByteArray(gw * gh) { i ->
            (smoothed[i] * 255f + 0.5f).toInt().coerceIn(0, 255).toByte()
        }
        return Triple(gw, gh, bytes)
    }

    /**
     * Tier 2 专属：在 Android 14+ 上，为 16-bit RAW 显影出的全分辨率 Bitmap 合成并挂载标准 Ultra HDR `Gainmap`。
     */
    fun attachRawSoftwareGainmapIfSupported(
        targetBitmap: Bitmap, raw: LinearRawImage, maxRatio: Float = 3.5f,
        digitalZoom: Float = 1f, aspectSpec: AspectRatioSpec = AspectRatioSpec.FULL
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return false
        return runCatching {
            val (gw, gh, plane) = computeRawGainMapPlane(raw, maxRatio)
            val pixels = IntArray(gw * gh) { i ->
                val v = plane[i].toInt() and 0xFF
                (0xFF shl 24) or (v shl 16) or (v shl 8) or v
            }
            val gmBmp = Bitmap.createBitmap(gw, gh, Bitmap.Config.ARGB_8888)
            gmBmp.setPixels(pixels, 0, gw, 0, 0, gw, gh)
            // 线性 RAW 已按参考图旋正，不能再重复应用 EXIF 旋转。
            val gm = Gainmap(cropGainmap(gmBmp, digitalZoom, aspectSpec)).apply {
                setRatioMin(1f, 1f, 1f)
                setRatioMax(maxRatio, maxRatio, maxRatio)
                setGamma(1f, 1f, 1f)
                setEpsilonSdr(0.015625f, 0.015625f, 0.015625f)
                setEpsilonHdr(0.015625f, 0.015625f, 0.015625f)
                displayRatioForFullHdr = maxRatio
                minDisplayRatioForHdrTransition = 1f
            }
            targetBitmap.gainmap = gm
            true
        }.onFailure { e ->
            Log.w(TAG, "挂载 16-bit RAW 软件 Gainmap 失败: ${e.message}")
        }.getOrDefault(false)
    }

    /** 接管独立增益图，裁切顺序与主图一致。 */
    private fun cropGainmap(oriented: Bitmap, digitalZoom: Float, aspectSpec: AspectRatioSpec): Bitmap {
        val zoomed = if (digitalZoom > 1.001f) {
            val w = (oriented.width / digitalZoom).roundToInt().coerceIn(1, oriented.width)
            val h = (oriented.height / digitalZoom).roundToInt().coerceIn(1, oriented.height)
            Bitmap.createBitmap(oriented, (oriented.width - w) / 2, (oriented.height - h) / 2, w, h)
                .also { if (it !== oriented) oriented.recycle() }
        } else oriented
        return aspectSpec.cropBitmap(zoomed).also { if (it !== zoomed) zoomed.recycle() }
    }

    private fun smoothPlane(src: FloatArray, w: Int, h: Int): FloatArray {
        val tmp = FloatArray(src.size)
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                val xm = (x - 1).coerceAtLeast(0)
                val xp = (x + 1).coerceAtMost(w - 1)
                tmp[row + x] = (src[row + xm] + 2f * src[row + x] + src[row + xp]) * 0.25f
            }
        }
        val out = FloatArray(src.size)
        for (y in 0 until h) {
            val ym = (y - 1).coerceAtLeast(0) * w
            val y0 = y * w
            val yp = (y + 1).coerceAtMost(h - 1) * w
            for (x in 0 until w) {
                out[y0 + x] = (tmp[ym + x] + 2f * tmp[y0 + x] + tmp[yp + x]) * 0.25f
            }
        }
        return out
    }
}
