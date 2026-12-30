package com.example.mpfor200.screens.editor

import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.Lifecycle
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
import com.example.mpfor200.screens.gallery.PhotoPickerActivity
import com.example.mpfor200.tools.UserManager
import com.example.mpfor200.ui.effects.EditorSuccessCelebrations
import com.example.mpfor200.ui.effects.EditorSuccessSource
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.NegativeSpaceTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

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
    private val editorSuccessOwner = Any()
    private var activeExport: ExportAttempt? = null
    private var resultCommitted = false
    private var departing = false

    private class ExportAttempt {
        private val live = AtomicBoolean(true)
        val handedOff = AtomicBoolean(false)
        @Volatile var ownedFile: File? = null
        var source: EditorSuccessSource? = null
        fun current(): Boolean = live.get()
        fun stop() { live.set(false) }
    }
    private class VerifiedExport(val file: File,val proof: EditorExportProof)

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
        // Optional decoration is independent from the existing selection/admission
        // nonce. A restored or bare editor never publishes a celebration receipt.
        val celebrationNonce = if (savedInstanceState == null) runCatching {
            intent.getStringExtra(EditorSuccessCelebrations.EXTRA_NONCE)
        }.getOrNull() else null
        val selectionNonce = if (celebrationNonce != null) runCatching {
            intent.getStringExtra(PhotoPickerActivity.EXTRA_CONSENT_SELECTION_REQUEST)
        }.getOrNull() else null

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
                            if (!loading && !departing && activeExport == null && !isFinishing && !isDestroyed &&
                                lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                                val src = full
                                if (src == null) finish()
                                else {
                                    val attempt = ExportAttempt()
                                    activeExport = attempt
                                    loading = true
                                    val sourceNotice = if (celebrationNonce != null && selectionNonce != null)
                                        runCatching { UserManager.consentAuthNoticeNow().takeIf { !it.terminal } }.getOrNull()
                                        else null
                                    val source = if (celebrationNonce != null && selectionNonce != null &&
                                        sourceNotice != null) runCatching {
                                            if (UserManager.consentAuthNoticeNow() !== sourceNotice) null
                                            else EditorSuccessCelebrations.returns.attachSource(celebrationNonce,selectionNonce,
                                                editorSuccessOwner,sourceNotice)
                                        }.getOrNull() else null
                                    attempt.source = source
                                    scope.launch {
                                        try {
                                            val exported = withContext(Dispatchers.Default) {
                                                exportVerified(src,params,uri,attempt)
                                            }
                                            currentCoroutineContext().ensureActive()
                                            if (activeExport !== attempt || !attempt.current() ||
                                                departing || isFinishing || isDestroyed) return@launch
                                            // This is proof of local editor export only, never album save,
                                            // publishing, or online processing. Decoration cannot change RESULT_OK.
                                            val returnedNonce = if (source != null && sourceNotice != null &&
                                                celebrationNonce != null) runCatching {
                                                val foreground = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                                                celebrationNonce.takeIf { foreground &&
                                                    UserManager.consentAuthNoticeNow() === sourceNotice &&
                                                    !sourceNotice.terminal &&
                                                    EditorSuccessCelebrations.returns.publishVerified(source,editorSuccessOwner,
                                                        sourceNotice,exported.proof,foreground) }
                                            }.getOrNull() else null
                                            val resultIntent = intent.apply {
                                                putExtra(EXTRA_RESULT_URI,Uri.fromFile(exported.file).toString())
                                                // Never accidentally echo the incoming optional challenge.
                                                // Existing editor selection request and ordinary extras survive unchanged.
                                                removeExtra(EditorSuccessCelebrations.EXTRA_NONCE)
                                                if (returnedNonce != null) putExtra(EditorSuccessCelebrations.EXTRA_NONCE,returnedNonce)
                                            }
                                            setResult(RESULT_OK,resultIntent)
                                            attempt.handedOff.set(true)
                                            resultCommitted = true
                                            activeExport = null
                                            finish()
                                        } catch (cancel: CancellationException) {
                                            throw cancel
                                        } catch (_: Exception) {
                                            if (activeExport === attempt && attempt.current() && !isFinishing && !isDestroyed)
                                                error = "图片导出失败，请重新编辑"
                                        } catch (_: OutOfMemoryError) {
                                            if (activeExport === attempt && attempt.current() && !isFinishing && !isDestroyed)
                                                error = "图片导出失败，当前设备内存不足"
                                        } finally {
                                            if (!attempt.handedOff.get()) {
                                                attempt.stop()
                                                if (source != null) runCatching {
                                                    EditorSuccessCelebrations.returns.releaseSource(source,editorSuccessOwner)
                                                }
                                                // Own only the exact file allocated for this attempt, including
                                                // cancellation at the withContext return boundary.
                                                withContext(NonCancellable + Dispatchers.IO) {
                                                    attempt.ownedFile?.let { EditorExportVerification.removeOwned(cacheDir,it) }
                                                }
                                            }
                                            if (activeExport === attempt) activeExport = null
                                        }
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

            currentCoroutineContext().ensureActive()
            if (isFinishing || isDestroyed) return@launch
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
            currentCoroutineContext().ensureActive()
            if (isFinishing || isDestroyed) return@launch
            full = loaded
            preview = prev
            loading = false
        }
    }

    private suspend fun exportVerified(src: Bitmap,params: EditParams,uri: Uri,
                                       attempt: ExportAttempt): VerifiedExport {
        fun current() = attempt.current()
        currentCoroutineContext().ensureActive()
        if (!current()) throw CancellationException("Editor export stopped")
        var edited: Bitmap? = null
        var scaled: Bitmap? = null
        val encoded = try {
            val rendered = PhotoEditor.render(src,params,geometry = true)
            edited = rendered
            val actual = if (maxOf(rendered.width,rendered.height) > EXPORT_EDGE) {
                val ratio = EXPORT_EDGE.toFloat() / maxOf(rendered.width,rendered.height)
                Bitmap.createScaledBitmap(rendered,
                    (rendered.width * ratio).toInt().coerceAtLeast(1),
                    (rendered.height * ratio).toInt().coerceAtLeast(1),true)
            } else rendered
            scaled = actual
            if (actual !== rendered && rendered !== src && !rendered.isRecycled) rendered.recycle()
            val width = actual.width
            val height = actual.height
            if (width !in 1..EXPORT_EDGE || height !in 1..EXPORT_EDGE || !current())
                throw IOException("Invalid editor output")
            currentCoroutineContext().ensureActive()
            val file = EditorExportVerification.allocateOwned(cacheDir) ?: throw IOException("Editor output unavailable")
            attempt.ownedFile = file
            EditorCappedOutput(EditorExportVerification.openOwnedOutput(cacheDir,file),current = ::current).use { sink ->
                val compressed = actual.compress(Bitmap.CompressFormat.JPEG,92,sink)
                if (!sink.accepted(compressed)) throw IOException("Editor compression failed")
                sink.flush()
            }
            Triple(file,width,height)
        } finally {
            // Never recycle the source bitmap still owned by Compose.
            scaled?.takeIf { it !== src && it !== edited && !it.isRecycled }?.recycle()
            edited?.takeIf { it !== src && !it.isRecycled }?.recycle()
        }
        val (file,width,height) = encoded
        currentCoroutineContext().ensureActive()
        if (!current()) throw CancellationException("Editor export stopped")
        // Existing ordinary editor metadata preservation semantics, unchanged.
        // No new metadata or GPS request is introduced.
        ImageIo.copyExifMetadata(this@PhotoEditorActivity,uri,file)
        currentCoroutineContext().ensureActive()
        if (!current()) throw CancellationException("Editor export stopped")
        val proof = EditorExportVerification.inspect(cacheDir,Uri.fromFile(file).toString(),::current,width,height)
            ?: throw IOException("Editor readback failed")
        return VerifiedExport(file,proof)
    }

    private fun stopUncommittedExport() {
        activeExport?.let { attempt ->
            attempt.stop()
            if (!attempt.handedOff.get()) attempt.source?.let { source ->
                runCatching { EditorSuccessCelebrations.returns.releaseSource(source,editorSuccessOwner) }
            }
        }
        scope.cancel()
    }

    override fun finish() {
        // TransitionActivity may finish asynchronously; no second export may start.
        departing = true
        if (!resultCommitted) stopUncommittedExport()
        super.finish()
    }

    override fun onDestroy() {
        departing = true
        stopUncommittedExport()
        super.onDestroy()
        // full/preview are owned by Compose; no forced recycle of live drawing bitmaps.
    }
}
