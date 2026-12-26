package com.example.mpfor200.screens.vision

import android.Manifest
import android.app.Activity
import android.content.ContentResolver
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import com.example.mpfor200.screens.saveJpegBytesReturningUri
import com.example.mpfor200.ui.glass.sweep.findActivity
import com.example.mpfor200.ui.theme.AppColor
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.TimeUnit

internal fun documentScannerOptions() = GmsDocumentScannerOptions.Builder()
    .setGalleryImportAllowed(true)
    .setPageLimit(20)
    .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG, GmsDocumentScannerOptions.RESULT_FORMAT_PDF)
    .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
    .build()

internal class DocumentCommand(val busy: Boolean, val launch: () -> Unit)

internal fun copyScanPdf(resolver: ContentResolver, from: Uri, to: Uri) {
    val input = resolver.openInputStream(from) ?: throw IOException()
    input.use { source ->
        val output = resolver.openOutputStream(to, "wt") ?: throw IOException()
        output.use { check(source.copyTo(it) > 0) }
    }
}

@Composable
internal fun rememberDocumentScan(onImagesSaved: () -> Unit): DocumentCommand {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val refresh by rememberUpdatedState(onImagesSaved)
    var loading by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var pages by rememberSaveable { mutableStateOf(arrayListOf<Uri>()) }
    var pdf by rememberSaveable { mutableStateOf<Uri?>(null) }
    var saved by rememberSaveable { mutableStateOf(arrayListOf<Uri>()) }
    var pdfDone by rememberSaveable { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }

    fun notice(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    fun clear() {
        if (saving) return
        pages = arrayListOf()
        pdf = null
        saved = arrayListOf()
        pdfDone = false
    }

    val scan = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { response ->
        loading = false
        if (response.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val result = GmsDocumentScanningResult.fromActivityResultIntent(response.data)
        pages = ArrayList(result?.pages.orEmpty().map { it.imageUri })
        pdf = result?.pdf?.uri
        if (pages.isEmpty() && pdf == null) notice("没有收到扫描页面，请重试")
    }

    fun open() {
        if (loading || saving) return
        loading = true
        failed = false
    }

    if (loading) {
        LaunchedEffect(Unit) {
            try {
                val activity = checkNotNull(context.findActivity())
                val task = GmsDocumentScanning.getClient(documentScannerOptions()).getStartScanIntent(activity)
                val sender = runInterruptible(Dispatchers.IO) { Tasks.await(task, 60, TimeUnit.SECONDS) }
                if (loading && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    scan.launch(IntentSenderRequest.Builder(sender).build())
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed = true
            }
            loading = false
        }
        AlertDialog(onDismissRequest = { loading = false }, title = { Text("正在准备文档扫描") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text("首次使用可能需要联网下载扫描组件。")
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            },
            confirmButton = { TextButton({ loading = false }) { Text("取消") } })
    }

    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { to ->
        val from = pdf ?: return@rememberLauncherForActivityResult
        if (to == null) return@rememberLauncherForActivityResult
        saving = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) { copyScanPdf(context.contentResolver, from, to) }
                pdfDone = true
                notice("PDF 已保存")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                notice("无法导出 PDF，请检查存储空间后重试")
            } finally {
                saving = false
            }
        }
    }

    fun saveImages() {
        if (saving) return
        saving = true
        scope.launch {
            val timestamp = System.currentTimeMillis()
            try {
                for ((index, page) in pages.withIndex()) {
                    if (page in saved) continue
                    val uri = withContext(Dispatchers.IO) {
                        try {
                            val bytes = context.contentResolver.openInputStream(page)?.use { it.readBytes() }
                            if (bytes == null || bytes.isEmpty()) null
                            else saveJpegBytesReturningUri(context, bytes, "SCAN_${index + 1}", timestamp + index)
                        } catch (_: IOException) {
                            null
                        } catch (_: SecurityException) {
                            null
                        }
                    }
                    if (uri != null) saved = ArrayList(saved + page)
                }
                if (saved.isNotEmpty()) refresh()
                if (saved.size == pages.size) notice("已保存 ${saved.size} 页到相册")
                else notice("已保存 ${saved.size} / ${pages.size} 页，可重试其余页面")
            } finally {
                saving = false
            }
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) saveImages() else notice("未授权写入相册，仍可导出 PDF")
    }

    if (failed) {
        AlertDialog(onDismissRequest = { failed = false }, title = { Text("文档扫描暂不可用") },
            text = { Text("请检查 Google Play 服务是否可用。首次使用需要联网获取扫描组件。") },
            confirmButton = { TextButton(onClick = ::open) { Text("重试") } },
            dismissButton = { TextButton({ failed = false }) { Text("返回取景") } })
    }

    if (pages.isNotEmpty() || pdf != null) {
        VisionSheet("扫描结果", if (pages.isEmpty()) "文档已就绪" else "共 ${pages.size} 页，可滑动查看。",
            ::clear, canDismiss = !saving) {
            if (pages.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(pages) { index, page ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            AsyncImage(page, "扫描第 ${index + 1} 页",
                                Modifier.size(170.dp, 222.dp).clip(RoundedCornerShape(12.dp))
                                    .background(AppColor.backgroundElevated), contentScale = ContentScale.Fit)
                            Text("第 ${index + 1} 页", color = AppColor.textSecondary, fontSize = 12.sp,
                                modifier = Modifier.padding(vertical = 8.dp))
                        }
                    }
                }
            }
            if (saving) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (pages.isNotEmpty()) OutlinedButton(onClick = {
                    if (Build.VERSION.SDK_INT < 29 &&
                        context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
                    ) permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) else saveImages()
                }, modifier = Modifier.weight(1f), enabled = !saving && saved.size != pages.size) {
                    Text(when (saved.size) {
                        0 -> "存入相册"
                        pages.size -> "已存入相册"
                        else -> "重试剩余页面"
                    })
                }
                if (pdf != null) Button(onClick = {
                    runCatching { export.launch("留白扫描_${System.currentTimeMillis()}.pdf") }
                        .onFailure { notice("没有可用的文件保存器") }
                }, enabled = !saving && !pdfDone, modifier = Modifier.weight(1f)) {
                    Text(if (pdfDone) "已导出 PDF" else "导出 PDF")
                }
            }
        }
    }
    return DocumentCommand(loading || saving, ::open)
}
