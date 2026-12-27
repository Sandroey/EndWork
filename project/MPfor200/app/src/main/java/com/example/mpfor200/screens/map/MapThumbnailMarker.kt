package com.example.mpfor200.screens.map

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import com.example.mpfor200.server.ApiClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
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

/** A process-local tag (never a wire header) rejects a cancelled or superseded thumbnail call. */
internal class MapThumbnailRequestGate(val isCurrent: () -> Boolean)

/** The same live gate is installed at both application and network exchange boundaries. */
internal fun mapThumbnailOfflineInterceptor(check: () -> Boolean): Interceptor = Interceptor { chain ->
    val request = chain.request()
    val gate = request.tag(MapThumbnailRequestGate::class.java)
    if (mapThumbnailOffline(check) || (gate != null && mapThumbnailOffline { !gate.isCurrent() }))
        throw MapThumbnailOfflineException()
    chain.proceed(request)
}

// OkHttp cancellation and idle TLS eviction may synchronously close sockets. Never perform
// either on Compose's disposal/cancellation thread. Shared IO workers outlive a disposed page.
private val mapThumbnailCleanupScope =
    CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(3))

internal fun scheduleMapThumbnailSocketCleanup(vararg actions: () -> Unit) =
    mapThumbnailCleanupScope.launch {
        // Cleanup is best effort; one transport failure must not skip later resource release.
        // A cancelled/disposed UI coroutine cannot cancel these independent cleanup operations.
        actions.forEach { action -> try { action() } catch (_: Exception) { } }
    }

/** Terminal lifetime and the same mirror/admission lock used by the loader. */
internal class MapThumbnailLifetime {
    val budgetLock = Any()
    @Volatile var closed = false
        private set

    fun closeOnce(clearLocal: () -> Unit, vararg transportCleanup: () -> Unit): Boolean {
        val revoked = synchronized(budgetLock) {
            if (closed) false else {
                closed = true
                clearLocal()
                true
            }
        }
        if (revoked) scheduleMapThumbnailSocketCleanup(*transportCleanup)
        return revoked
    }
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
    private val lifetime = MapThumbnailLifetime()
    private val budgetLock = lifetime.budgetLock
    private val failed = linkedSetOf<MapThumbKey>()
    private val _cacheVersion = MutableStateFlow(0L)
    val cacheVersion: StateFlow<Long> = _cacheVersion.asStateFlow()

    fun beginMirror(next: Long) = synchronized(budgetLock) {
        if (!lifetime.closed) mirrorBudget.begin(next)
    }
    private fun isCurrent(expected: Long) = !lifetime.closed && mirrorBudget.isCurrent(expected)
    private fun reserve(expected: Long, key: MapThumbKey): Boolean = synchronized(budgetLock) {
        !lifetime.closed && key !in failed && mirrorBudget.reserve(expected, key)
    }
    private val offline = { ApiClient.offlineCheck() }
    private val wireDenied = { lifetime.closed || offline() }
    private val dispatcher = Dispatcher().apply { maxRequests = 3; maxRequestsPerHost = 3 }
    private val client = OkHttpClient.Builder()
        .dispatcher(dispatcher)
        .addInterceptor(mapThumbnailOfflineInterceptor(wireDenied))
        .addNetworkInterceptor(mapThumbnailOfflineInterceptor(wireDenied))
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
        .connectTimeout(3, TimeUnit.SECONDS).readTimeout(3, TimeUnit.SECONDS)
        .callTimeout(4, TimeUnit.SECONDS).build()

    fun cachedKeys(): Set<MapThumbKey> = synchronized(budgetLock) {
        if (lifetime.closed) emptySet() else cache.keys() + failed
    }
    fun cached(key: MapThumbKey?): Bitmap? = synchronized(budgetLock) {
        if (lifetime.closed) null else key?.let(cache::get)
    }
    private fun cachedFor(expected: Long, key: MapThumbKey): Bitmap? = synchronized(budgetLock) {
        if (isCurrent(expected)) cache.get(key) else null
    }

    suspend fun load(expectedGeneration: Long, key: MapThumbKey): Bitmap? {
        if (!isCurrent(expectedGeneration)) return null
        cachedFor(expectedGeneration, key)?.let { return it }
        if (publicMapThumbnailUrl(key.url, configuredOrigin) != key.url || mapThumbnailOffline(offline) ||
            !reserve(expectedGeneration, key)) return null
        return permits.withPermit {
            if (!isCurrent(expectedGeneration) || mapThumbnailOffline(offline)) return@withPermit null
            cachedFor(expectedGeneration, key)?.let { return@withPermit it }
            val result = suspendCancellableCoroutine<ThumbnailFetch> { continuation ->
                val requestGate = MapThumbnailRequestGate {
                    continuation.isActive && isCurrent(expectedGeneration)
                }
                val call = client.newCall(Request.Builder().url(key.url).get()
                    .tag(MapThumbnailRequestGate::class.java, requestGate).build())
                continuation.invokeOnCancellation {
                    // Even a single RealCall.cancel may close an active TLS socket.
                    scheduleMapThumbnailSocketCleanup({ call.cancel() })
                }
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
                                    response.use {
                                        if (requestGate.isCurrent()) decodeBoundedThumbnail(it, key.edgePx) else null
                                    }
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
        // Reject new/late work immediately on the caller; no socket operation holds this lock.
        lifetime.closeOnce(
            { cache.clear(); failed.clear() },
            { client.dispatcher.cancelAll() },
            { client.connectionPool.evictAll() },
            { client.dispatcher.executorService.shutdown() }
        )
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
