package com.example.mpfor200.tools

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 相册照片（供选图页与大图浏览页共用）。
 *
 * 相比旧的 [PhotoItem]，这里补齐了大图页要展示的元数据：
 * 拍摄时间、地点（MediaStore 的经纬度，API 29+ 才有）、分辨率、体积。
 * 这些字段拿不到时一律降级成 null / 0，UI 侧按「有则显示」渲染，
 * 不能让某张图缺 EXIF 就整页崩。
 */
data class GalleryPhoto(
    val uri: Uri,
    val id: Long,
    val name: String,
    /** 拍摄时间（毫秒）；拿不到退回 DATE_ADDED */
    val takenAt: Long,
    val width: Int = 0,
    val height: Int = 0,
    val sizeBytes: Long = 0L,
    val latitude: Double? = null,
    val longitude: Double? = null,
    /** 所在相册（bucket），用于将来按相册筛选 */
    val bucket: String = "",
    val rotation: Int = 0
) {
    val hasSize: Boolean get() = width > 0 && height > 0
    val megapixels: String
        get() = if (!hasSize) "" else String.format(Locale.US, "%.1f MP", width * height / 1_000_000.0)

    /** 2026年11月21日 14:37 */
    fun takenAtText(): String =
        SimpleDateFormat("yyyy年M月d日 HH:mm", Locale.CHINA).format(Date(takenAt))

    /** 1.2 MB */
    fun sizeText(): String = when {
        sizeBytes <= 0L -> ""
        sizeBytes < 1024 * 1024 -> String.format(Locale.US, "%.0f KB", sizeBytes / 1024.0)
        else -> String.format(Locale.US, "%.1f MB", sizeBytes / 1024.0 / 1024.0)
    }

    /** 有没有可展示的地点 */
    val hasLocation: Boolean
        get() = latitude != null && longitude != null &&
            (latitude != 0.0 || longitude != 0.0)
}

/** 按天分组：[title] 是「今天 / 昨天 / 2026年11月20日」 */
data class PhotoDayGroup(
    val title: String,
    val photos: List<GalleryPhoto>
)

object PhotoLibrary {

    /**
     * 读取相册。
     *
     * @param onlyAppFolder 为 true 时只读 `Pictures/BlackWhite`（App 自己拍的照片），
     *        沿用旧行为；选图页用 false 读全相册。
     */
    suspend fun load(
        ctx: Context,
        onlyAppFolder: Boolean = false,
        limit: Int = 2000
    ): List<GalleryPhoto> = withContext(Dispatchers.IO) {
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }

        // 先按「基础列」查；个别 ROM 缺少 LATITUDE/SIZE 时会抛异常，
        // 所以查询本身包一层降级：拿不到元数据也要能列出照片。
        val baseColumns = mutableListOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.DATE_ADDED,
            MediaStore.Images.Media.DATE_TAKEN,
            MediaStore.Images.Media.WIDTH,
            MediaStore.Images.Media.ORIENTATION,
            MediaStore.Images.Media.HEIGHT
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            baseColumns += MediaStore.Images.Media.SIZE
            baseColumns += MediaStore.Images.Media.BUCKET_DISPLAY_NAME
        }
        val extraGeo = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

        val (selection, args) = if (onlyAppFolder) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?" to arrayOf("Pictures/BlackWhite%")
            } else {
                "${MediaStore.Images.Media.DATA} LIKE ?" to arrayOf("%Pictures/BlackWhite%")
            }
        } else {
            null to null
        }

        val out = ArrayList<GalleryPhoto>(256)
        try {
            ctx.contentResolver.query(
                collection,
                baseColumns.toTypedArray(),
                selection,
                args,
                "${MediaStore.Images.Media.DATE_ADDED} DESC"
            )?.use { c ->
                val idC = c.getColumnIndex(MediaStore.Images.Media._ID)
                val nameC = c.getColumnIndex(MediaStore.Images.Media.DISPLAY_NAME)
                val addedC = c.getColumnIndex(MediaStore.Images.Media.DATE_ADDED)
                val takenC = c.getColumnIndex(MediaStore.Images.Media.DATE_TAKEN)
                val wC = c.getColumnIndex(MediaStore.Images.Media.WIDTH)
                val rotationC = c.getColumnIndex(MediaStore.Images.Media.ORIENTATION)
                val hC = c.getColumnIndex(MediaStore.Images.Media.HEIGHT)
                val sizeC = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    c.getColumnIndex(MediaStore.Images.Media.SIZE)
                } else -1
                val bucketC = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    c.getColumnIndex(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
                } else -1
                val latC = if (extraGeo) c.getColumnIndex(MediaStore.Images.Media.LATITUDE) else -1
                val lngC = if (extraGeo) c.getColumnIndex(MediaStore.Images.Media.LONGITUDE) else -1

                while (c.moveToNext() && out.size < limit) {
                    val id = if (idC >= 0) c.getLong(idC) else -1L
                    if (id < 0) continue
                    val added = if (addedC >= 0) c.getLong(addedC) * 1000L else 0L
                    val taken = if (takenC >= 0) c.getLong(takenC) else 0L
                    out += GalleryPhoto(
                        uri = ContentUris.withAppendedId(collection, id),
                        id = id,
                        name = if (nameC >= 0) c.getString(nameC) ?: "IMG" else "IMG",
                        takenAt = if (taken > 0) taken else added,
                        width = if (wC >= 0) c.getInt(wC) else 0,
                        rotation = if (rotationC >= 0) c.getInt(rotationC) else 0,
                        height = if (hC >= 0) c.getInt(hC) else 0,
                        sizeBytes = if (sizeC >= 0) c.getLong(sizeC) else 0L,
                        latitude = if (latC >= 0) c.getDouble(latC).takeIf { !it.isNaN() } else null,
                        longitude = if (lngC >= 0) c.getDouble(lngC).takeIf { !it.isNaN() } else null,
                        bucket = if (bucketC >= 0) c.getString(bucketC).orEmpty() else ""
                    )
                }
            }
        } catch (e: Exception) {
            // 权限被拒 / ROM 字段不兼容：返回已读到的部分，让上层显示空态
            android.util.Log.w("PhotoLibrary", "读取相册失败", e)
        }
        out
    }

    /**
     * 按天分组。组标题用「今天 / 昨天 / M月d日（跨年补年份）」，与系统相册一致。
     */
    fun groupByDay(photos: List<GalleryPhoto>, now: Long = System.currentTimeMillis()): List<PhotoDayGroup> {
        if (photos.isEmpty()) return emptyList()
        val dayFmt = SimpleDateFormat("M月d日", Locale.CHINA)
        val dayYearFmt = SimpleDateFormat("yyyy年M月d日", Locale.CHINA)

        val today = startOfDay(now)
        val yesterday = today - 24 * 60 * 60 * 1000L

        val map = LinkedHashMap<String, MutableList<GalleryPhoto>>()
        photos.forEach { p ->
            val day = startOfDay(p.takenAt)
            val title = when (day) {
                today -> "今天"
                yesterday -> "昨天"
                else -> {
                    val cal = Calendar.getInstance().apply { timeInMillis = day }
                    val thisYear = Calendar.getInstance().get(Calendar.YEAR)
                    if (cal.get(Calendar.YEAR) == thisYear) dayFmt.format(Date(day))
                    else dayYearFmt.format(Date(day))
                }
            }
            map.getOrPut(title) { mutableListOf() }.add(p)
        }
        return map.map { (title, list) -> PhotoDayGroup(title, list) }
    }

    private fun startOfDay(ms: Long): Long {
        if (ms <= 0L) return 0L
        return Calendar.getInstance().apply {
            timeInMillis = ms
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }
}
