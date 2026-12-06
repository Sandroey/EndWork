package com.example.mpfor200.tools

import android.content.ContentValues
import android.content.Context
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.example.mpfor200.BuildConfig
import com.example.mpfor200.server.PostItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/**
 * 作品溯源信息：一张下载到本地的图，走了哪条作品、什么风格、什么拍摄参数。
 *
 * 【存在哪】
 * 全部写进 JPEG 的 EXIF：
 *   · 标准字段：光圈 / 快门 / ISO / 焦距 / GPS / 作者(Artist) / 文案(ImageDescription) / 软件
 *   · 结构化字段：UserComment 里放一份 JSON（[toJson]），包含作品 id、作者、风格、
 *     发布时坐标、发布时间、App 版本 —— 只靠标准字段推不回"哪条作品"。
 * 这样图离开 App 之后仍然自解释：任何看图软件能看到拍摄参数，
 * 图片再被选回 App 时（[readFrom]）能还原出完整的出处。
 *
 * 没有账号也能用：非作品图（AI 生成等）只写软件与时间，UserComment 留空。
 */
data class PhotoProvenance(
    val postId: Long = 0,
    val userId: Long = 0,
    val username: String = "",
    val style: String = "",
    val aperture: String = "",
    val shutter: String = "",
    val iso: Int = 0,
    val focal: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val locationName: String = "",
    val description: String = "",
    val createdAt: String = "",
    val imageIndex: Int = 0,
    val appVersion: String = BuildConfig.VERSION_NAME
) {

    /** 一行人类可读的出处，给发布页/看图页显示用 */
    fun summary(): String = buildString {
        if (username.isNotBlank()) append("@").append(username)
        if (postId > 0) {
            if (isNotEmpty()) append(" · ")
            append("#").append(postId)
        }
        if (style.isNotBlank()) {
            if (isNotEmpty()) append(" · ")
            append(style)
        }
        if (isNotEmpty()) {
            append(" · ")
            append("留白 ").append(appVersion)
        }
    }

    /**
     * 写进 EXIF 的形态：Base64 包一层。
     *
     * EXIF 的文本字段（含 UserComment）实际只保证 ASCII，中文会被写成 "?"，
     * 直接把 JSON 塞进去，读回来时 "app":"留白…" 已经变成 "??…"，校验必然失败。
     * Base64 之后全是 ASCII，任何机型、任何看图软件都能原样保存。
     */
    fun encodeForExif(): String =
        "LIUBAI1:" + android.util.Base64.encodeToString(
            toJson().toByteArray(Charsets.UTF_8),
            android.util.Base64.NO_WRAP
        )

    fun toJson(): String = JSONObject().apply {
        put("app", "留白 MPfor200")
        put("ver", appVersion)
        put("postId", postId)
        put("userId", userId)
        put("user", username)
        put("style", style)
        put("aperture", aperture)
        put("shutter", shutter)
        put("iso", iso)
        put("focal", focal)
        put("lat", latitude)
        put("lng", longitude)
        put("place", locationName)
        put("caption", description)
        put("createdAt", createdAt)
        put("index", imageIndex)
    }.toString()

    companion object {

        /** 从作品构造；[imageIndex] 是这张图在该作品的九宫格里的位置 */
        fun fromPost(post: PostItem, imageIndex: Int = 0): PhotoProvenance = PhotoProvenance(
            postId = post.id,
            userId = post.user_id,
            username = post.username,
            style = post.style,
            aperture = post.aperture,
            shutter = post.shutter_speed,
            iso = post.iso,
            focal = post.focal_length,
            latitude = post.latitude,
            longitude = post.longitude,
            locationName = post.location_name,
            description = post.description,
            createdAt = post.created_at,
            imageIndex = imageIndex
        )

        /** 解析 EXIF UserComment（新格式 Base64，兼容旧的裸 JSON） */
        fun fromExifComment(raw: String?): PhotoProvenance? {
            val text = raw?.trim().orEmpty()
            if (text.startsWith("LIUBAI1:")) {
                val decoded = runCatching {
                    String(
                        android.util.Base64.decode(text.removePrefix("LIUBAI1:"), android.util.Base64.DEFAULT),
                        Charsets.UTF_8
                    )
                }.getOrNull()
                return fromJson(decoded)
            }
            return fromJson(text)
        }

        /** 解析 JSON；不是本 App 写的就返回 null */
        fun fromJson(raw: String?): PhotoProvenance? {
            val text = raw?.trim().orEmpty()
            if (!text.startsWith("{")) return null
            return runCatching {
                val o = JSONObject(text)
                if (o.optString("app") != "留白 MPfor200") return null
                PhotoProvenance(
                    postId = o.optLong("postId"),
                    userId = o.optLong("userId"),
                    username = o.optString("user"),
                    style = o.optString("style"),
                    aperture = o.optString("aperture"),
                    shutter = o.optString("shutter"),
                    iso = o.optInt("iso"),
                    focal = o.optString("focal"),
                    latitude = o.optDouble("lat", 0.0),
                    longitude = o.optDouble("lng", 0.0),
                    locationName = o.optString("place"),
                    description = o.optString("caption"),
                    createdAt = o.optString("createdAt"),
                    imageIndex = o.optInt("index"),
                    appVersion = o.optString("ver")
                )
            }.getOrNull()
        }
    }
}

/**
 * 把原图写进相册，并补上 EXIF。
 *
 * 为什么不用「先存文件再改 EXIF」：Android 10 之后公共目录要走 MediaStore，
 * 直接写 File 需要全盘权限；这里走 MediaStore 的 IS_PENDING 事务，
 * 先占位、写字节、写 EXIF，最后再置为可见，中途失败不会在相册里留下半张图。
 */
object PhotoProvenanceStore {

    /** 相册里的子目录名 */
    private const val ALBUM = "留白"

    /**
     * 保存到相册。返回写入的 MediaStore Uri，失败返回 null。
     * 调用方负责提示结果，这里不弹 Toast（避免在协程里依赖 Activity 上下文）。
     */
    suspend fun saveToGallery(
        ctx: Context,
        bytes: ByteArray,
        displayName: String,
        provenance: PhotoProvenance?
    ): Uri? = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = ctx.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(
                        MediaStore.Images.Media.RELATIVE_PATH,
                        "${Environment.DIRECTORY_PICTURES}/$ALBUM"
                    )
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                } else {
                    // Android 9：只能写 DATA，需要 WRITE_EXTERNAL_STORAGE（清单里已声明 maxSdk=29）
                    val dir = File(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                        ALBUM
                    ).apply { mkdirs() }
                    put(MediaStore.Images.Media.DATA, File(dir, displayName).absolutePath)
                }
            }
            val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }
            val uri = resolver.insert(collection, values) ?: return@runCatching null

            resolver.openOutputStream(uri)?.use { it.write(bytes) }
                ?: return@runCatching null

            if (provenance != null) writeExif(ctx, uri, provenance)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                resolver.update(
                    uri,
                    ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) },
                    null,
                    null
                )
            }
            uri
        }.getOrNull()
    }

    /** 把溯源信息写进刚保存的 JPEG */
    private fun writeExif(ctx: Context, uri: Uri, p: PhotoProvenance) {
        runCatching {
            ctx.contentResolver.openFileDescriptor(uri, "rw")?.use { pfd ->
                val exif = ExifInterface(pfd.fileDescriptor)

                exif.setAttribute(ExifInterface.TAG_MAKE, "留白")
                exif.setAttribute(ExifInterface.TAG_MODEL, "MPfor200")
                exif.setAttribute(ExifInterface.TAG_SOFTWARE, "留白 MPfor200 ${BuildConfig.VERSION_NAME}")
                if (p.username.isNotBlank()) {
                    exif.setAttribute(ExifInterface.TAG_ARTIST, p.username)
                }
                if (p.description.isNotBlank()) {
                    exif.setAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION, p.description)
                }
                exif.setAttribute(
                    ExifInterface.TAG_DATETIME_ORIGINAL,
                    p.createdAt.takeIf { it.length >= 19 }?.replace('-', ':') ?: nowExifTime()
                )

                // 拍摄参数：发布时后端存的是成品图 exif，这里原样搬回去
                p.aperture.removePrefix("f/").toDoubleOrNull()?.let {
                    exif.setAttribute(ExifInterface.TAG_F_NUMBER, it.toString())
                }
                shutterToSeconds(p.shutter)?.let {
                    exif.setAttribute(ExifInterface.TAG_EXPOSURE_TIME, it.toString())
                }
                if (p.iso > 0) {
                    exif.setAttribute("PhotographicSensitivity", p.iso.toString())
                }
                focalToMm(p.focal)?.let {
                    exif.setAttribute(ExifInterface.TAG_FOCAL_LENGTH, "${it.toInt()}/1")
                }

                if (p.latitude != 0.0 || p.longitude != 0.0) {
                    exif.setAttribute(ExifInterface.TAG_GPS_LATITUDE, decimalToDms(p.latitude))
                    exif.setAttribute(
                        ExifInterface.TAG_GPS_LATITUDE_REF,
                        if (p.latitude >= 0) "N" else "S"
                    )
                    exif.setAttribute(ExifInterface.TAG_GPS_LONGITUDE, decimalToDms(p.longitude))
                    exif.setAttribute(
                        ExifInterface.TAG_GPS_LONGITUDE_REF,
                        if (p.longitude >= 0) "E" else "W"
                    )
                }

                // 结构化溯源：作品 id、作者、风格、坐标、时间、版本
                exif.setAttribute(ExifInterface.TAG_USER_COMMENT, p.encodeForExif())
                exif.saveAttributes()
            }
        }
    }

    /**
     * 从任意可读 Uri 里读回溯源信息。
     * 优先解析 UserComment；没有结构化数据时退化成「Artist + 描述」的粗略出处。
     */
    fun readFrom(ctx: Context, uri: Uri): PhotoProvenance? = runCatching {
        ctx.contentResolver.openInputStream(uri)?.use { stream ->
            val exif = ExifInterface(stream)
            PhotoProvenance.fromExifComment(exif.getAttribute(ExifInterface.TAG_USER_COMMENT))
                ?: run {
                    val artist = exif.getAttribute(ExifInterface.TAG_ARTIST)?.trim().orEmpty()
                    val desc = exif.getAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION)?.trim().orEmpty()
                    val software = exif.getAttribute(ExifInterface.TAG_SOFTWARE)?.trim().orEmpty()
                    if (artist.isEmpty() && desc.isEmpty() && !software.contains("留白")) {
                        null
                    } else {
                        PhotoProvenance(
                            username = artist,
                            description = desc,
                            aperture = exif.getAttribute(ExifInterface.TAG_F_NUMBER)?.let { "f/$it" }
                                .orEmpty(),
                            createdAt = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                                .orEmpty()
                        )
                    }
                }
        }
    }.getOrNull()

    private fun nowExifTime(): String =
        java.text.SimpleDateFormat("yyyy:MM:dd HH:mm:ss", java.util.Locale.US)
            .format(java.util.Date())

    /** "1/125" / "0.008" / "2s" → 秒数 */
    private fun shutterToSeconds(raw: String): Double? {
        val text = raw.trim().removeSuffix("s")
        if (text.isBlank()) return null
        return if (text.contains("/")) {
            val parts = text.split("/")
            val a = parts.getOrNull(0)?.toDoubleOrNull() ?: return null
            val b = parts.getOrNull(1)?.toDoubleOrNull() ?: return null
            if (b == 0.0) null else a / b
        } else {
            text.toDoubleOrNull()
        }
    }

    /** "5.56mm" / "5.56" → 毫米 */
    private fun focalToMm(raw: String): Double? =
        raw.removeSuffix("mm").trim().toDoubleOrNull()

    /** 十进制度数 → EXIF 的 度/分/秒 */
    private fun decimalToDms(value: Double): String {
        val abs = kotlin.math.abs(value)
        val deg = abs.toInt()
        val minFloat = (abs - deg) * 60
        val min = minFloat.toInt()
        val sec = (minFloat - min) * 60
        return "$deg/1,$min/1,${String.format(java.util.Locale.US, "%.4f", sec)}/1"
    }
}