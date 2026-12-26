package com.example.mpfor200.screens.vision

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import kotlin.math.roundToInt

internal fun Context.visionPrefs() = getSharedPreferences("camera_vision", Context.MODE_PRIVATE)

internal fun Context.enabledVisionTools(): Set<VisionTool> = VisionTool.entries.filterTo(mutableSetOf()) {
    visionPrefs().getBoolean(it.name, true)
}

/**
 * 相册标签以成片 URI 为键，仅在本地保存中文标签及置信度。
 * 不重写 EXIF，以免破坏 Ultra HDR 增益图、实况照片尾部的视频或云端修图的原片校验。
 */
internal object PhotoLabels {
    private class Index(ctx: Context) : SQLiteOpenHelper(ctx, ctx.noBackupFilesDir.resolve("capture_labels.db").path, null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE labels (uri TEXT PRIMARY KEY, tags TEXT NOT NULL)")
        }
        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queue = Channel<Uri>(Channel.UNLIMITED)
    @Volatile private var index: Index? = null

    @Synchronized
    private fun init(ctx: Context): Index {
        index?.let { return it }
        val app = ctx.applicationContext
        val db = Index(app)
        index = db
        scope.launch {
            // 连拍只排队 URI，复用同一个模型。空闲后释放模型，永远不持有相机原帧。
            while (true) {
                var uri = queue.receive()
                try {
                    VisionDetector(VisionTool.Labels).use { detector ->
                        while (true) {
                            try {
                                if (app.visionPrefs().getBoolean(VisionTool.Labels.name, true)) {
                                    val tags = extract(app, uri, detector)
                                    db.writableDatabase.replaceOrThrow("labels", null, ContentValues().apply {
                                        put("uri", uri.toString())
                                        put("tags", JSONObject(tags).toString())
                                    })
                                }
                            } catch (e: Exception) {
                                Log.w("PhotoLabels", "跳过不可用的成片", e)
                            }
                            uri = withTimeoutOrNull(4000L) { queue.receive() } ?: break
                        }
                    }
                } catch (e: Exception) {
                    Log.w("PhotoLabels", "图像标签暂不可用", e)
                } catch (e: LinkageError) {
                    Log.w("PhotoLabels", "设备不支持图像标签", e)
                }
            }
        }
        return db
    }

    fun enqueue(ctx: Context, uri: Uri) {
        // 标签失败不能让照片写入流程误判失败或回滚已成功保存的成片。
        try {
            if (!ctx.visionPrefs().getBoolean(VisionTool.Labels.name, true)) return
            init(ctx)
            queue.trySend(uri)
        } catch (e: Exception) {
            Log.w("PhotoLabels", "无法添加照片标签任务", e)
        }
    }

    private fun extract(ctx: Context, uri: Uri, detector: VisionDetector): Map<String, Int> {
        val source = ImageDecoder.createSource(ctx.contentResolver, uri)
        val input = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val w = info.size.width
            val h = info.size.height
            val scale = minOf(1f, VisionTool.Labels.maxEdge.toFloat() / maxOf(w, h))
            decoder.setTargetSize((w * scale).roundToInt().coerceAtLeast(1), (h * scale).roundToInt().coerceAtLeast(1))
        }
        return try { detector.process(input)?.labels.orEmpty() } finally { input.recycle() }
    }

    fun remove(ctx: Context, uri: Uri) {
        init(ctx).writableDatabase.delete("labels", "uri = ?", arrayOf(uri.toString()))
    }

    /** 从后台线程读取，空集合表示未命中或尚未完成。 */
    fun read(ctx: Context, uri: Uri): Map<String, Int> =
        init(ctx).readableDatabase.query("labels", arrayOf("tags"), "uri = ?", arrayOf(uri.toString()),
            null, null, null).use { rows ->
            if (!rows.moveToFirst()) return emptyMap()
            val tags = JSONObject(rows.getString(0))
            tags.keys().asSequence().associateWith { tags.getInt(it) }
        }
}
