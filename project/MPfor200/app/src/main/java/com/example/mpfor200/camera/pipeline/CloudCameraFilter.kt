package com.example.mpfor200.camera.pipeline

import com.example.mpfor200.screens.vision.PhotoLabels
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.exifinterface.media.ExifInterface
import com.example.mpfor200.imaging.CameraFilter
import com.example.mpfor200.imaging.CameraLook
import com.example.mpfor200.imaging.CameraPrompts
import com.example.mpfor200.imaging.CameraTone
import com.example.mpfor200.imaging.CameraTonePalette
import com.example.mpfor200.server.ApiClient
import com.example.mpfor200.server.CameraEditRequest
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody

/** 后台按快门时确定的滤镜处理已发布照片，不依赖 Activity 或“相册最新一张”。 */
internal object CloudCameraFilter {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val slots = Semaphore(1)
    val revision = MutableStateFlow(0L)
    val pending = MutableStateFlow(0)

    fun enqueueNight(ctx: Context, uri: String, expectedSource: ByteArray) =
        enqueue(ctx, uri, NightPolish.prompt, null, sourceHash = expectedSource)

    fun enqueuePortrait(
        ctx: Context, uri: String, matte: PortraitMatte, expectedSource: ByteArray,
        token: String, focalLength: PortraitFocalLength, aperture: PortraitAperture, focusedPlane: PortraitPlane?
    ) = enqueue(ctx, uri, PortraitRetouch.prompt(focalLength, aperture, focusedPlane), null,
        sourceHash = expectedSource, portrait = matte, token = token)

    fun enqueueLook(
        ctx: Context,
        uri: String,
        look: CameraLook,
        motion: Motion?,
        palette: CameraTonePalette = CameraTonePalette.Neutral
    ) = enqueue(ctx, uri, CameraPrompts.forLook(look), motion, look = look, palette = palette)

    private fun enqueue(
        ctx: Context,
        uriString: String,
        prompt: String,
        motion: Motion?,
        sourceHash: ByteArray? = null,
        look: CameraLook? = null,
        portrait: PortraitMatte? = null,
        palette: CameraTonePalette = CameraTonePalette.Neutral,
        token: String? = ApiClient.tokenProvider()
    ) {
        val app = ctx.applicationContext
        val night = sourceHash != null && portrait == null
        pending.update { it + 1 }
        scope.launch {
            val message = try {
                check(!token.isNullOrBlank()) { "not logged in" }
                process(app, Uri.parse(uriString), motion, { token == ApiClient.tokenProvider() }, sourceHash, look, portrait, palette) {
                    edit(it, prompt, token)
                }
                revision.update { it + 1 }
                when {
                    portrait != null -> "即梦人像精修完成，已替换本地成片"
                    night -> "10 秒夜景 · 即梦夜景精修已替换本地成片"
                    else -> "即梦处理完成，已替换原片"
                }
            } catch (e: Exception) {
                Log.w("CloudFilter", "处理未完成：${e.javaClass.simpleName}: ${e.message}")
                when {
                    portrait != null && token.isNullOrBlank() -> "云端人像精修需要登录，已保留本地成片"
                    token.isNullOrBlank() -> "云端滤镜需要登录，已保留原片"
                    e is FlatExposure -> "这张照片曝光正常，已保留原片"
                    e is OversizedPhoto -> "当前尺寸无法安全保留原像素，已保留原片"
                    e is PhotoRecoveryRequired -> "写入失败，原片备份在 ${e.backup.absolutePath}"
                    portrait != null -> "即梦人像精修未替换，已保留本地成片"
                    night -> "即梦夜景未替换，已保留端云成片"
                    else -> "云端滤镜未完成，未替换原片"
                }
            } finally {
                pending.update { it - 1 }
            }
            withContext(Dispatchers.Main) { Toast.makeText(app, message, Toast.LENGTH_LONG).show() }
        }
    }

    data class Motion(val length: Int, val timestampUs: Long)
    private class FlatExposure : IllegalStateException()
    private class OversizedPhoto : IllegalStateException()

    private suspend fun edit(reference: File, prompt: String, token: String): ByteArray {
        val part = MultipartBody.Part.createFormData("file", "camera.jpg",
            reference.asRequestBody("image/jpeg".toMediaType()))
        check(token == ApiClient.tokenProvider())
        val uploaded = ApiClient.api.uploadImage(file = part)
        check(uploaded.url.isNotBlank() && token == ApiClient.tokenProvider())
        val edit = ApiClient.api.editCameraPhoto(CameraEditRequest(uploaded.url, prompt))
        check(edit.output_url.isNotBlank())
        return checkNotNull(ApiClient.downloadBytes(ApiClient.resolveImageUrl(edit.output_url)))
    }

    internal suspend fun process(
        ctx: Context,
        uri: Uri,
        motion: Motion?,
        stillAuthorized: () -> Boolean,
        nightSourceHash: ByteArray? = null,
        look: CameraLook? = null,
        portrait: PortraitMatte? = null,
        palette: CameraTonePalette = CameraTonePalette.Neutral,
        request: suspend (File) -> ByteArray
    ) {
        val resolver = ctx.contentResolver
        val dir = kotlin.io.path.createTempDirectory(ctx.cacheDir.toPath(), "camera_grade_").toFile()
        val original = File(dir, "source.jpg")
        val reference = File(dir, "reference.jpg")
        val result = File(dir, "result.jpg")
        var retain = false
        try {
            // 等待前记录原片，避免队列中前一张照片处理期间用户修改了这一张。
            checkNotNull(resolver.openInputStream(uri)).use { input ->
                original.outputStream().use { input.copyTo(it) }
            }
            slots.withPermit {
                check(stillAuthorized())
                check(nightSourceHash == null || nightSourceHash.contentEquals(photoDigest(original.inputStream())))
                render(original, reference, result, motion, nightSourceHash != null && portrait == null, look, portrait, palette, request)
            }

            check(stillAuthorized())
            try {
                replaceSavedPhoto(ctx, uri, original, result)
                PhotoLabels.enqueue(ctx, uri)
            } catch (e: PhotoRecoveryRequired) {
                retain = true
                throw e
            }
        } finally {
            reference.delete()
            result.delete()
            if (!retain) { original.delete(); dir.delete() }
        }
    }

    private suspend fun render(
        original: File,
        reference: File,
        result: File,
        motion: Motion?,
        mergeNightTone: Boolean,
        look: CameraLook?,
        portrait: PortraitMatte?,
        palette: CameraTonePalette,
        request: suspend (File) -> ByteArray
    ) {
        // 只上传静态画面，不发送定位、其他 EXIF 或实况视频。旋正后限制参考图大小。
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(original)) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val w = info.size.width
            val h = info.size.height
            if ((mergeNightTone || look != null || portrait != null) && w.toLong() * h > CloudToneMerge.MAX_SOURCE_PIXELS) {
                throw OversizedPhoto()
            }
            val edge = maxOf(w, h)
            if (edge > 3072) d.setTargetSize(maxOf(1, w * 3072 / edge), maxOf(1, h * 3072 / edge))
        }
        val ratio = bitmap.width.toFloat() / bitmap.height
        try {
            if (look?.backlightOnly == true && !CameraTone.needsBacklightRecovery(bitmap)) throw FlatExposure()
            reference.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 96, it)) }
        } finally {
            bitmap.recycle()
        }
        val bytes = withTimeout(180_000L) { request(reference) }
        check(bytes.size >= 1024 && bytes[0] == 0xff.toByte() && bytes[1] == 0xd8.toByte())
        result.writeBytes(bytes)
        if (mergeNightTone || look != null || portrait != null) {
            try {
                CloudToneMerge.merge(original, reference, result, cameraLookId = look?.id, portrait = portrait)
            } catch (oom: OutOfMemoryError) {
                throw java.io.IOException("内存不足，无法保留原照片尺寸", oom)
            }
        } else {
            // ImageDecoder 默认拒绝不完整图片。拒绝错方向或明显变幅的结果。
            val verified = ImageDecoder.decodeBitmap(ImageDecoder.createSource(result)) { d, info, _ ->
                val size = info.size
                check(size.width.toLong() * size.height in 100_000L..32_000_000L)
                check(kotlin.math.abs(size.width.toFloat() / size.height / ratio - 1f) < .06f)
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
            verified.recycle()
        }
        if (!palette.isNeutral) {
            val graded = ImageDecoder.decodeBitmap(ImageDecoder.createSource(result)) { d, _, _ ->
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
            val tinted = try {
                palette.applyToBitmap(graded)
            } finally {
                graded.recycle()
            }
            try {
                result.outputStream().use { check(tinted.compress(Bitmap.CompressFormat.JPEG, 96, it)) }
            } finally {
                tinted.recycle()
            }
        }
        val exif = ExifInterface(original.absolutePath)
        val output = ExifInterface(result.absolutePath)
        for (tag in listOf(ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_MAKE,
            ExifInterface.TAG_MODEL, ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_F_NUMBER,
            ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, ExifInterface.TAG_FOCAL_LENGTH)) {
            exif.getAttribute(tag)?.let { output.setAttribute(tag, it) }
        }
        output.saveAttributes()
        if (motion != null) {
            val mp4 = ByteArray(motion.length)
            java.io.RandomAccessFile(original, "r").use {
                it.seek(it.length() - mp4.size)
                it.readFully(mp4)
            }
            result.writeBytes(MotionPhotoMuxer.buildMotionPhotoBytes(result.readBytes(), mp4, motion.timestampUs))
        }
    }
}

internal fun CameraFilter.onSaved(ctx: Context, uri: String?, motion: CloudCameraFilter.Motion? = null) {
    if (cloud && uri != null) CloudCameraFilter.enqueueLook(ctx, uri, look, motion, palette)
}


internal class PhotoRecoveryRequired(val backup: File) : Exception()

internal fun photoDigest(stream: java.io.InputStream): ByteArray = stream.use {
    val md = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val size = it.read(buffer)
        if (size < 0) break
        md.update(buffer, 0, size)
    }
    md.digest()
}

/** 写回前核对原条目，写回后核对完整性；异常时尝试恢复原始字节。 */
internal fun replaceSavedPhoto(ctx: Context, uri: Uri, original: File, result: File) {
    val resolver = ctx.contentResolver
    fun matches(file: File): Boolean =
        photoDigest(checkNotNull(resolver.openInputStream(uri))).contentEquals(photoDigest(file.inputStream()))
    fun publish(file: File) {
        checkNotNull(resolver.openOutputStream(uri, "wt")).use { target ->
            file.inputStream().use { it.copyTo(target) }
        }
        check(matches(file))
    }

    check(matches(original)) { "saved photo changed" }
    try {
        publish(result)
    } catch (e: Exception) {
        val intact = runCatching { matches(original) }.getOrDefault(false)
        if (!intact && runCatching { publish(original) }.isFailure) throw PhotoRecoveryRequired(original)
        throw e
    }
    runCatching { resolver.notifyChange(uri, null) }
}
