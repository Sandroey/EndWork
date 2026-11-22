package com.example.mpfor200.imaging

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * 图像 IO —— 解码 / 方向纠正 / 压缩 / 落盘。
 *
 * 抽出这一层的目的：原实现里 `BitmapFactory.decodeFile` 是**全尺寸解码**，
 * 一张 4000×3000 的照片直接吃掉 48MB，再 copy 一次滤镜就 96MB，
 * 低端机必 OOM。这里统一走 inSampleSize 降采样。
 */
object ImageIo {

    private const val TAG = "ImageIo"

    /**
     * 按目标长边解码，自动算 inSampleSize。
     * @return 解码结果；失败返回 null
     */
    fun decodeSampled(path: String, maxEdge: Int = 4096): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            var sample = 1
            val longest = maxOf(bounds.outWidth, bounds.outHeight)
            while (longest / sample > maxEdge) sample *= 2

            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeFile(path, opts)
        } catch (e: Exception) {
            Log.e(TAG, "解码失败: $path", e)
            null
        } catch (e: OutOfMemoryError) {
            Log.e(TAG, "解码 OOM: $path", e)
            null
        }
    }

    /** 从相册 Uri 解码（自动算 inSampleSize），用于"发布作品"选图 */
    fun decodeSampledFromUri(ctx: Context, uri: Uri, maxEdge: Int = 4096): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            ctx.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            var sample = 1
            val longest = maxOf(bounds.outWidth, bounds.outHeight)
            while (longest / sample > maxEdge) sample *= 2

            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val bitmap = ctx.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            }
            bitmap?.let { applyExifFromUri(ctx, it, uri) }
        } catch (e: Exception) {
            Log.e(TAG, "从 Uri 解码失败: $uri", e)
            null
        } catch (e: OutOfMemoryError) {
            Log.e(TAG, "从 Uri 解码 OOM: $uri", e)
            null
        }
    }

    /** 从 Uri 读 EXIF 方向并烘进像素 */
    fun applyExifFromUri(ctx: Context, bitmap: Bitmap, uri: Uri): Bitmap {
        val orientation = try {
            ctx.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (e: Exception) {
            return bitmap
        }
        return rotateBy(bitmap, orientation)
    }

    /** 读取 EXIF 方向并烘进像素 —— 否则竖拍的照片会躺着 */
    fun fixOrientation(bitmap: Bitmap, path: String): Bitmap {
        val orientation = try {
            ExifInterface(path).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } catch (e: Exception) {
            Log.w(TAG, "读取 EXIF 失败", e)
            return bitmap
        }
        return rotateBy(bitmap, orientation)
    }

    private fun rotateBy(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            else -> return bitmap
        }
        return try {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        } catch (e: Exception) {
            Log.e(TAG, "旋转失败", e)
            bitmap
        }
    }

    /** 中心裁切实现数字变焦 */
    fun centerCrop(bitmap: Bitmap, zoom: Float): Bitmap {
        if (zoom <= 1.001f) return bitmap
        val safe = zoom.coerceAtLeast(1f)
        val w = bitmap.width
        val h = bitmap.height
        val cropW = (w / safe).toInt().coerceIn(1, w)
        val cropH = (h / safe).toInt().coerceIn(1, h)
        val left = ((w - cropW) / 2).coerceAtLeast(0)
        val top = ((h - cropH) / 2).coerceAtLeast(0)
        return Bitmap.createBitmap(bitmap, left, top, cropW, cropH)
    }

    /** 等比缩放到长边不超过 maxEdge；用于预览、上传前压缩 */
    fun downscale(bitmap: Bitmap, maxEdge: Int): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= maxEdge) return bitmap
        val scale = maxEdge.toFloat() / longest
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * scale).toInt().coerceAtLeast(1),
            (bitmap.height * scale).toInt().coerceAtLeast(1),
            true
        )
    }

    /** 压缩成上传用的 JPEG 字节 */
    fun compressToJpeg(bitmap: Bitmap, maxEdge: Int = 2560, quality: Int = 90): ByteArray {
        val scaled = downscale(bitmap, maxEdge)
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(40, 100), out)
        if (scaled !== bitmap) scaled.recycle()
        return out.toByteArray()
    }

    /** 写入系统相册，返回 content:// URI */
    fun saveToMediaStore(
        ctx: Context,
        bitmap: Bitmap,
        relativePath: String = "Pictures/BlackWhite",
        quality: Int = 95
    ): String? {
        return try {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "IMG_${System.currentTimeMillis()}")
                put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT > Build.VERSION_CODES.P) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, relativePath)
                }
            }
            val uri: Uri = ctx.contentResolver.insert(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                values
            ) ?: return null
            ctx.contentResolver.openOutputStream(uri)?.use { stream ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, quality, stream)
            } ?: return null
            uri.toString()
        } catch (e: Exception) {
            Log.e(TAG, "保存到相册失败", e)
            null
        }
    }

    /**
     * 把原始图片字节写入系统相册（作品导出用）。
     *
     * 和 [saveToMediaStore] 的区别：不经过 Bitmap 解码重压缩，
     * 保存的就是后端给的 JPEG 原字节——零画质损失、内存占用恒定。
     * Android 10+ 走 IS_PENDING，避免相册扫到写了一半的文件。
     */
    fun saveBytesToMediaStore(
        ctx: Context,
        bytes: ByteArray,
        fileName: String,
        relativePath: String = "Pictures/NegativeSpace"
    ): String? {
        return try {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, relativePath)
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }
            val uri: Uri = ctx.contentResolver.insert(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                values
            ) ?: return null
            try {
                ctx.contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(bytes)
                } ?: return null
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val done = ContentValues().apply {
                        put(MediaStore.Images.Media.IS_PENDING, 0)
                    }
                    ctx.contentResolver.update(uri, done, null, null)
                }
                uri.toString()
            } catch (e: Exception) {
                // 写失败把半成品条目一起清掉，别在相册里留坏文件
                runCatching { ctx.contentResolver.delete(uri, null, null) }
                throw e
            }
        } catch (e: Exception) {
            Log.e(TAG, "保存字节到相册失败", e)
            null
        }
    }

    /** 存到 App 内部目录（不污染相册），返回 File */
    fun saveToCache(ctx: Context, bitmap: Bitmap, name: String, quality: Int = 95): File {
        val file = File(ctx.cacheDir, name)
        file.outputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
        }
        return file
    }

    /** 从 URI 读取字节（上传用） */
    fun readBytes(ctx: Context, uri: Uri, limitBytes: Int = 25 * 1024 * 1024): ByteArray? {
        return try {
            ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().take(limitBytes).toByteArray() }
        } catch (e: Exception) {
            Log.e(TAG, "读取 Uri 失败: $uri", e)
            null
        }
    }

    fun deleteQuietly(path: String?) {
        if (path.isNullOrBlank()) return
        try {
            val f = File(path)
            if (f.exists()) f.delete()
        } catch (_: Exception) {
        }
    }
}