package com.example.mpfor200.screens.map

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import com.example.mpfor200.server.ApiClient
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dispatcher
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.roundToInt

private const val MAP_THUMB_MAX_RESPONSE_BYTES = 512 * 1024

private class MapThumbnailOfflineException : IOException("Map thumbnail network disabled")

private fun mapThumbnailOffline(check: () -> Boolean): Boolean =
    try { check() } catch (_: Exception) { true }

/** The same live gate is installed at both application and network exchange boundaries. */
internal fun mapThumbnailOfflineInterceptor(check: () -> Boolean): Interceptor = Interceptor { chain ->
    if (mapThumbnailOffline(check)) throw MapThumbnailOfflineException()
    chain.proceed(chain.request())
}

private data class ThumbnailFetch(val bitmap: Bitmap? = null, val recordFailure: Boolean = false)

/**
 * Only an actual verified public static thumbnail GET, never an auth-header transport.
 * No cache on disk, request body, redirect, retry, arbitrary original or personal URI.
 * The calling viewport supplies at most 24 uncached keys and cancels its coroutine on replacement.
 */
internal class MapThumbnailMarkerLoader(private val configuredOrigin: String) {
    private val cache = MapThumbLru<MapThumbKey, Bitmap> { it.allocationByteCount }
    private val permits = Semaphore(3)
    private val mirrorBudget = MapThumbMirrorBudget()
    private val budgetLock = Any()
    @Volatile private var closed = false
    private val failed = linkedSetOf<MapThumbKey>()
    private val _cacheVersion = MutableStateFlow(0L)
    val cacheVersion: StateFlow<Long> = _cacheVersion.asStateFlow()

    fun beginMirror(next: Long) = synchronized(budgetLock) {
        if (!closed) mirrorBudget.begin(next)
    }
    private fun isCurrent(expected: Long) = !closed && mirrorBudget.isCurrent(expected)
    private fun reserve(expected: Long, key: MapThumbKey): Boolean = synchronized(budgetLock) {
        !closed && key !in failed && mirrorBudget.reserve(expected, key)
    }
    private val offline = { ApiClient.offlineCheck() }
    private val dispatcher = Dispatcher().apply { maxRequests = 3; maxRequestsPerHost = 3 }
    private val client = OkHttpClient.Builder()
        .dispatcher(dispatcher)
        .addInterceptor(mapThumbnailOfflineInterceptor(offline))
        .addNetworkInterceptor(mapThumbnailOfflineInterceptor(offline))
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
        .connectTimeout(3, TimeUnit.SECONDS).readTimeout(3, TimeUnit.SECONDS)
        .callTimeout(4, TimeUnit.SECONDS).build()

    fun cachedKeys() = cache.keys() + synchronized(budgetLock) { failed.toSet() }
    fun cached(key: MapThumbKey?): Bitmap? = key?.let(cache::get)

    suspend fun load(expectedGeneration: Long, key: MapThumbKey): Bitmap? {
        if (!isCurrent(expectedGeneration)) return null
        cache.get(key)?.let { return it }
        if (publicMapThumbnailUrl(key.url, configuredOrigin) != key.url || mapThumbnailOffline(offline) ||
            !reserve(expectedGeneration, key)) return null
        return permits.withPermit {
            if (!isCurrent(expectedGeneration) || mapThumbnailOffline(offline)) return@withPermit null
            cache.get(key)?.let { return@withPermit it }
            val result = suspendCancellableCoroutine<ThumbnailFetch> { continuation ->
                val call = client.newCall(Request.Builder().url(key.url).get().build())
                continuation.invokeOnCancellation { call.cancel() }
                try {
                    synchronized(budgetLock) {
                        if (!continuation.isActive || !isCurrent(expectedGeneration) ||
                            mapThumbnailOffline(offline)) {
                            // A reserved slot is not a dispatched request; never auto-replay it.
                            if (continuation.isActive) continuation.resume(ThumbnailFetch())
                        } else call.enqueue(object : Callback {
                            override fun onFailure(call: Call, e: IOException) {
                                if (continuation.isActive) continuation.resume(
                                    ThumbnailFetch(recordFailure = e !is MapThumbnailOfflineException))
                            }
                            override fun onResponse(call: Call, response: Response) {
                                val bitmap = try {
                                    response.use { if (continuation.isActive) decodeBoundedThumbnail(it, key.edgePx) else null }
                                } catch (_: Exception) { null }
                                if (continuation.isActive) continuation.resume(
                                    ThumbnailFetch(bitmap, recordFailure = bitmap == null))
                            }
                        })
                    }
                } catch (_: IllegalStateException) {
                    // A concurrent disposal must not turn a thumbnail into a screen failure.
                    if (continuation.isActive) continuation.resume(ThumbnailFetch())
                }
            }
            currentCoroutineContext().ensureActive()
            synchronized(budgetLock) {
                if (!isCurrent(expectedGeneration)) return@synchronized null
                if (result.bitmap != null) {
                    cache.put(key, result.bitmap)
                    _cacheVersion.update { it + 1 }
                } else if (result.recordFailure && !mapThumbnailOffline(offline)) {
                    failed.add(key)
                    while (failed.size > MAP_THUMB_MAX_CACHE_ENTRIES) failed.remove(failed.first())
                }
                result.bitmap
            }
        }
    }

    fun close() {
        synchronized(budgetLock) {
            closed = true
            cache.clear()
            failed.clear()
        }
        client.dispatcher.cancelAll()
        client.connectionPool.evictAll()
        client.dispatcher.executorService.shutdown()
    }
}

private fun decodeBoundedThumbnail(response: Response, edge: Int): Bitmap? {
    if (!response.isSuccessful || response.isRedirect) return null
    val body = response.body ?: return null
    if (body.contentType()?.toString()?.substringBefore(';')?.trim()?.lowercase() != "image/jpeg" ||
        body.contentLength() > MAP_THUMB_MAX_RESPONSE_BYTES) return null
    val output = ByteArrayOutputStream(minOf(64 * 1024, MAP_THUMB_MAX_RESPONSE_BYTES))
    val buffer = ByteArray(8192)
    val input = body.byteStream()
    while (true) {
        val remaining = MAP_THUMB_MAX_RESPONSE_BYTES - output.size()
        if (remaining == 0) {
            if (input.read() != -1) return null
            break
        }
        val count = input.read(buffer, 0, minOf(buffer.size, remaining))
        if (count < 0) break
        if (count == 0) continue
        output.write(buffer, 0, count)
    }
    val bytes = output.toByteArray()
    if (bytes.size < 3 || (bytes[0].toInt() and 255) != 255 ||
        (bytes[1].toInt() and 255) != 216) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val width = bounds.outWidth
    val height = bounds.outHeight
    if (width !in 1..4096 || height !in 1..4096 || width.toLong() * height > 8_000_000L)
        return null
    var sample = 1
    while (max(width, height) / sample > edge * 2) sample *= 2
    val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }) ?: return null
    val maxEdge = max(decoded.width, decoded.height)
    if (maxEdge <= edge) return decoded
    val factor = edge.toFloat() / maxEdge
    val scaled = Bitmap.createScaledBitmap(decoded, (decoded.width * factor).roundToInt().coerceAtLeast(1),
        (decoded.height * factor).roundToInt().coerceAtLeast(1), true)
    if (scaled !== decoded) decoded.recycle()
    return scaled
}

internal data class MapMarkerColors(val surface: Int, val placeholder: Int, val border: Int,
                                    val accent: Int, val accentOn: Int, val muted: Int)

/** Fixed-size marker art. A neutral placeholder is never represented as an actual photograph. */
internal fun renderMapThumbnailMarker(
    group: MapMarkerGroup, bitmaps: Map<Long, Bitmap>, edgePx: Int,
    colors: MapMarkerColors, selected: Boolean
): Bitmap {
    val edge = edgePx.coerceIn(48, 192)
    val bitmap = Bitmap.createBitmap(edge, edge, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val e = edge.toFloat()
    val radius = e * .12f
    val previews = group.previews
    val clustered = group.sampleCount > 1
    val cardEdge = e * if (clustered) .65f else .78f
    val startX = e * if (clustered) .08f else .11f
    val startY = e * if (clustered) .16f else .06f
    // Stacked cards draw back-to-front from actual IDs only.
    for (index in previews.indices.reversed()) {
        val offset = index * e * .095f
        val outer = RectF(startX + offset, startY - offset * .6f,
            startX + offset + cardEdge, startY - offset * .6f + cardEdge)
        paint.color = android.graphics.Color.BLACK
        paint.alpha = 56
        canvas.drawRoundRect(RectF(outer.left + e * .018f, outer.top + e * .025f,
            outer.right + e * .018f, outer.bottom + e * .025f), radius, radius, paint)
        paint.alpha = 255
        paint.color = if (index == 0 && selected) colors.accent else colors.surface
        canvas.drawRoundRect(outer, radius, radius, paint)
        val inset = e * .047f
        val content = RectF(outer.left + inset, outer.top + inset, outer.right - inset, outer.bottom - inset)
        val innerRadius = radius * .68f
        val photo = bitmaps[previews[index].postId]
        if (photo != null && !photo.isRecycled) {
            val side = minOf(photo.width, photo.height)
            val left = (photo.width - side) / 2
            val top = (photo.height - side) / 2
            canvas.save()
            canvas.clipPath(Path().apply { addRoundRect(content, innerRadius, innerRadius, Path.Direction.CW) })
            canvas.drawBitmap(photo, Rect(left, top, left + side, top + side), content, paint)
            canvas.restore()
        } else {
            paint.color = colors.placeholder
            canvas.drawRoundRect(content, innerRadius, innerRadius, paint)
            paint.color = colors.muted
            paint.strokeWidth = e * .025f
            paint.style = Paint.Style.STROKE
            canvas.drawPath(Path().apply {
                moveTo(content.left + content.width() * .18f, content.bottom - content.height() * .2f)
                lineTo(content.left + content.width() * .40f, content.top + content.height() * .45f)
                lineTo(content.left + content.width() * .59f, content.top + content.height() * .65f)
                lineTo(content.right - content.width() * .15f, content.top + content.height() * .34f)
            }, paint)
            paint.style = Paint.Style.FILL
            canvas.drawCircle(content.left + content.width() * .68f, content.top + content.height() * .27f,
                content.width() * .06f, paint)
        }
        paint.color = if (index == 0 && selected) colors.accent else colors.border
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = e * .018f
        canvas.drawRoundRect(outer, radius, radius, paint)
        paint.style = Paint.Style.FILL
    }
    if (clustered) {
        val count = group.sampleCount.toString()
        paint.textSize = e * .20f
        paint.isFakeBoldText = true
        val badgeWidth = max(e * .27f, paint.measureText(count) + e * .12f)
        val badge = RectF(e - badgeWidth - e * .02f, e * .02f, e * .98f, e * .29f)
        paint.color = colors.accent
        canvas.drawRoundRect(badge, e * .13f, e * .13f, paint)
        paint.color = colors.accentOn
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText(count, badge.centerX(), badge.centerY() - (paint.descent() + paint.ascent()) / 2, paint)
    }
    return bitmap
}
