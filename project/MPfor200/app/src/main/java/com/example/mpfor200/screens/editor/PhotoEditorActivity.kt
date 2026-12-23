package com.example.mpfor200.screens.editor

import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.example.mpfor200.imaging.EditParams
import com.example.mpfor200.imaging.ImageIo
import com.example.mpfor200.imaging.PhotoEditor
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.NegativeSpaceTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 编辑器宿主。
 *
 * 入参：
 *   EXTRA_IMAGE_URI —— 待编辑图片（content:// 或 file://）
 *   EXTRA_INITIAL   —— 可选的初始参数（再次进入编辑时保留上次的效果）
 *
 * 出参（RESULT_OK）：
 *   EXTRA_RESULT_URI —— 编辑后的图片，写在 cacheDir，调用方负责拷贝或上传
 *
 * 为什么结果写成临时文件而不是回传 Bitmap：
 *   一张 4096px 的图接近 64MB，走 Intent 会触发 TransactionTooLargeException。
 */
class PhotoEditorActivity : com.example.mpfor200.ui.transition.TransitionActivity() {

    companion object {
        const val EXTRA_IMAGE_URI = "image_uri"
        const val EXTRA_RESULT_URI = "result_uri"
        const val EXTRA_INITIAL = "initial_params"

        /** 预览处理的长边：超过这个尺寸先缩小，保证滑杆跟手。 */
        private const val PREVIEW_EDGE = 1080

        /** 最终导出的长边：和发布链路的 2560 对齐，避免无谓的超大图。 */
        private const val EXPORT_EDGE = 2560
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val uriStr = intent.getStringExtra(EXTRA_IMAGE_URI)
        if (uriStr.isNullOrBlank()) {
            finish()
            return
        }
        val uri = Uri.parse(uriStr)
        // 参数结构不是 Parcelable：先按默认值进入，重进编辑不复原上次效果（后续可加序列化）
        val initial = EditParams()

        var loading by mutableStateOf(true)
        var error by mutableStateOf<String?>(null)
        var full: Bitmap? by mutableStateOf(null)
        var preview: Bitmap? by mutableStateOf(null)

        setContent {
            NegativeSpaceTheme {
                if (loading || error != null || full == null || preview == null) {
                    Box(Modifier.fillMaxSize().background(AppColor.background), contentAlignment = Alignment.Center) {
                        if (error != null) {
                            Text("图片读取失败：$error", color = AppColor.textSecondary)
                        } else {
                            CircularProgressIndicator(color = AppColor.accent)
                        }
                    }
                } else {
                    PhotoEditorScreen(
                        previewSource = preview!!,
                        initial = initial,
                        onCancel = { finish() },
                        onDone = { params ->
                            val src = full
                            if (src == null) {
                                finish()
                            } else {
                                loading = true
                                scope.launch {
                                    val out = withContext(Dispatchers.Default) {
                                        runCatching {
                                            val edited = PhotoEditor.render(src, params, geometry = true)
                                            val scaled = if (maxOf(edited.width, edited.height) > EXPORT_EDGE) {
                                                val s = EXPORT_EDGE.toFloat() / maxOf(edited.width, edited.height)
                                                Bitmap.createScaledBitmap(
                                                    edited,
                                                    (edited.width * s).toInt().coerceAtLeast(1),
                                                    (edited.height * s).toInt().coerceAtLeast(1),
                                                    true
                                                ).also { if (it !== edited) edited.recycle() }
                                            } else edited

                                            val file = File(
                                                cacheDir,
                                                "edit_${System.currentTimeMillis()}.jpg"
                                            )
                                            file.outputStream().use { os ->
                                                scaled.compress(Bitmap.CompressFormat.JPEG, 92, os)
                                            }
                                            scaled.recycle()
                                            // 回写原图 EXIF（镜头/EV/光圈/快门/ISO/GPS），避免二次编辑丢失拍摄参数
                                            ImageIo.copyExifMetadata(this@PhotoEditorActivity, uri, file)
                                            file
                                        }
                                    }
                                    out.onSuccess { file ->
                                        setResult(RESULT_OK, intent.apply {
                                            putExtra(EXTRA_RESULT_URI, Uri.fromFile(file).toString())
                                        })
                                        finish()
                                    }.onFailure { e ->
                                        error = e.message ?: e.javaClass.simpleName
                                    }
                                }
                            }
                        }
                    )
                }
            }
        }

        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    val bmp = ImageIo.decodeSampledFromUri(this@PhotoEditorActivity, uri, maxEdge = 4096)
                    if (bmp == null) null else ImageIo.applyExifFromUri(this@PhotoEditorActivity, bmp, uri)
                }.getOrNull()
            }

            if (loaded == null) {
                error = "无法解码"
                loading = false
                return@launch
            }

            val prev = withContext(Dispatchers.Default) {
                val longest = maxOf(loaded.width, loaded.height)
                if (longest <= PREVIEW_EDGE) loaded.copy(Bitmap.Config.ARGB_8888, true)
                else {
                    val s = PREVIEW_EDGE.toFloat() / longest
                    Bitmap.createScaledBitmap(
                        loaded,
                        (loaded.width * s).toInt().coerceAtLeast(1),
                        (loaded.height * s).toInt().coerceAtLeast(1),
                        true
                    )
                }
            }
            full = loaded
            preview = prev
            loading = false
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        // full/preview 由 Compose 持有，这里不强回收，交给 GC（避免误回收正在绘制的图）
    }
}