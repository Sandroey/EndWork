package com.example.mpfor200.tools

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.LocationManager
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

/**
 * 定位与逆地理编码。
 *
 * 改造前这段逻辑写在 `CameraScreen.kt` 里，是 `private` 的文件级函数，
 * 结果"发布作品"页面想复用只能复制一份。这里抽成公共工具，
 * 并顺手修掉两个问题：
 *   1. 旧实现用 `CountDownLatch.await()` 阻塞线程，必须放在 IO 线程调用，
 *      忘记包 `withContext` 就会卡住主线程；
 *   2. 旧实现没有超时保护之外的取消语义，用户退出页面后回调仍会跑。
 * 新实现改成 `suspendCancellableCoroutine`，天然支持协程取消。
 */
object LocationHelper {

    private const val TAG = "LocationHelper"

    /** 一次性取当前坐标（库里有 lastKnown 就直接用，没有才等一次定位） */
    suspend fun locateOnce(ctx: Context, timeoutMs: Long = 3500L): Pair<Double, Double>? {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return null
        }
        return withContext(Dispatchers.IO) {
            try {
                val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
                val providers = listOf(
                    LocationManager.GPS_PROVIDER,
                    LocationManager.NETWORK_PROVIDER
                )

                // 先用缓存，零延迟
                for (p in providers) {
                    val last = runCatching { lm.getLastKnownLocation(p) }.getOrNull()
                    if (last != null) return@withContext last.latitude to last.longitude
                }

                // 没有缓存再等一次
                withTimeoutOrNull(timeoutMs) {
                    suspendCancellableCoroutine<Pair<Double, Double>?> { cont ->
                        val listener = object : android.location.LocationListener {
                            override fun onLocationChanged(location: android.location.Location) {
                                runCatching { lm.removeUpdates(this) }
                                if (cont.isActive) {
                                    cont.resume(location.latitude to location.longitude)
                                }
                            }

                            @Deprecated("Deprecated in Java")
                            override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}

                            override fun onProviderEnabled(provider: String) {}
                            override fun onProviderDisabled(provider: String) {}
                        }
                        for (p in providers) {
                            runCatching {
                                lm.requestSingleUpdate(p, listener, ctx.mainLooper)
                            }
                        }
                        cont.invokeOnCancellation {
                            runCatching { lm.removeUpdates(listener) }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "定位失败", e)
                null
            }
        }
    }

    /** 逆地理编码：把坐标变成"南京市玄武区"这样的地名，失败返回空串 */
    suspend fun reverseGeocode(ctx: Context, lat: Double, lon: Double): String {
        if (lat == 0.0 && lon == 0.0) return ""
        return withContext(Dispatchers.IO) {
            try {
                @Suppress("DEPRECATION")
                val list = Geocoder(ctx, Locale.CHINA)
                    .getFromLocation(lat, lon, 1)
                    .orEmpty()
                if (list.isEmpty()) {
                    ""
                } else {
                    val addr = list[0]
                    listOfNotNull(
                        addr.locality,
                        addr.subLocality,
                        addr.featureName
                    ).filter { it.isNotBlank() }.distinct().joinToString("")
                }
            } catch (e: Exception) {
                Log.w(TAG, "逆地理编码失败", e)
                ""
            }
        }
    }

    /** 定位 + 反查，一步到位 */
    suspend fun locateWithName(ctx: Context): Triple<Double, Double, String>? {
        val coords = locateOnce(ctx) ?: return null
        val name = reverseGeocode(ctx, coords.first, coords.second)
        return Triple(coords.first, coords.second, name)
    }
}