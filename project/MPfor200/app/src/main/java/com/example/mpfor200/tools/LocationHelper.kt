package com.example.mpfor200.tools

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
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
 * 改造要点（v3.5）：
 *   1. **权限分层**：精确定位被拒但粗略定位已授权时，仍然能拿到大致位置，
 *      而不是像旧实现那样一律返回 null；
 *   2. **多 provider**：把 FUSED / GPS / NETWORK / PASSIVE 都纳入候选，
 *      优先用「最新 + 最准」的缓存，避免只认 GPS 时室内永远拿不到点；
 *   3. **返回精度**：调用方需要知道这个点可不可信（比如 2000m 的基站定位
 *      不该被当成拍摄地），所以带上 accuracy 和 provider；
 *   4. **地名更完整**：省/市/区/街道逐级拼接，而不是只取一个 locality。
 */
object LocationHelper {

    private const val TAG = "LocationHelper"

    /** 一次定位结果。accuracy 单位为米，越小越准。 */
    data class Fix(
        val latitude: Double,
        val longitude: Double,
        val accuracyM: Float,
        val provider: String,
        val timeMs: Long
    ) {
        /** 粗到没参考价值的点（基站/网络定位超过 3km） */
        val isCoarse: Boolean get() = accuracyM > 3000f || (latitude == 0.0 && longitude == 0.0)
    }

    fun hasFinePermission(ctx: Context): Boolean =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    fun hasCoarsePermission(ctx: Context): Boolean =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    /** 任一精度的定位权限即可工作 */
    fun hasPermission(ctx: Context): Boolean =
        hasFinePermission(ctx) || hasCoarsePermission(ctx)

    /** 该去申请哪些权限 */
    fun requiredPermissions(): Array<String> =
        arrayOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )

    /**
     * 取一次坐标。
     *
     * 顺序：现有 provider 的缓存 → 挑最新最准的一条 → 不够新才等一次实时更新。
     * 等不到就返回缓存（哪怕是旧的），总比没有强。
     */
    suspend fun locateDetailed(ctx: Context, timeoutMs: Long = 5000L): Fix? {
        if (!hasPermission(ctx)) {
            Log.i(TAG, "没有定位权限，跳过")
            return null
        }
        return withContext(Dispatchers.IO) {
            try {
                val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager

                val cached = bestCached(lm)
                // 缓存够新（90 秒内）且不太粗，直接用，省一次等待
                if (cached != null && System.currentTimeMillis() - cached.timeMs < 90_000 &&
                    cached.accuracyM <= 500f
                ) {
                    return@withContext cached
                }

                val fresh = withTimeoutOrNull(timeoutMs) { awaitUpdate(ctx, lm) }
                // 实时结果优先；没有实时结果就退回缓存
                fresh ?: cached
            } catch (e: SecurityException) {
                Log.w(TAG, "定位权限被收回", e)
                null
            } catch (e: Exception) {
                Log.w(TAG, "定位失败", e)
                null
            }
        }
    }

    /** 从所有可用 provider 的缓存里挑一条：先看时间新，再看精度准 */
    private fun bestCached(lm: LocationManager): Fix? {
        val candidates = providers(lm).mapNotNull { p ->
            runCatching { lm.getLastKnownLocation(p) }.getOrNull()
        }
        if (candidates.isEmpty()) return null

        val best = candidates.maxWithOrNull(
            compareBy<Location> { it.time }
                .thenByDescending { if (it.hasAccuracy()) it.accuracy else Float.MAX_VALUE }
        ) ?: return null

        return best.toFix()
    }

    /** 请求一次实时更新，谁先来用谁 */
    private suspend fun awaitUpdate(ctx: Context, lm: LocationManager): Fix? =
        suspendCancellableCoroutine { cont ->
            val done = java.util.concurrent.atomic.AtomicBoolean(false)

            val listener = object : android.location.LocationListener {
                override fun onLocationChanged(location: Location) {
                    if (!done.compareAndSet(false, true)) return
                    runCatching { lm.removeUpdates(this) }
                    if (cont.isActive) cont.resume(location.toFix())
                }

                @Deprecated("Deprecated in Java")
                override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}

                override fun onProviderEnabled(provider: String) {}
                override fun onProviderDisabled(provider: String) {}
            }

            var requested = 0
            for (p in providers(lm)) {
                val ok = runCatching {
                    lm.requestSingleUpdate(p, listener, ctx.mainLooper)
                }.isSuccess
                if (ok) requested++
            }
            if (requested == 0 && cont.isActive) {
                cont.resume(null)
            }

            cont.invokeOnCancellation {
                runCatching { lm.removeUpdates(listener) }
            }
        }

    /** 可用的 provider 列表，按「准 → 粗」排序 */
    private fun providers(lm: LocationManager): List<String> {
        val enabled = runCatching { lm.getProviders(true) }.getOrDefault(emptyList())
        val order = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(LocationManager.FUSED_PROVIDER)
            add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
            add(LocationManager.PASSIVE_PROVIDER)
        }
        return order.filter { it in enabled }
    }

    private fun Location.toFix(): Fix = Fix(
        latitude = latitude,
        longitude = longitude,
        accuracyM = if (hasAccuracy()) accuracy else Float.MAX_VALUE,
        provider = provider ?: "",
        timeMs = time
    )

    /** 兼容旧调用：只要坐标 */
    suspend fun locateOnce(ctx: Context, timeoutMs: Long = 5000L): Pair<Double, Double>? =
        locateDetailed(ctx, timeoutMs)?.let { it.latitude to it.longitude }

    /**
     * 逆地理编码：坐标 → 地名。
     *
     * 逐级拼接「省 · 市 · 区 · 街道」，比旧版只取一个 locality 更像真实地址。
     * 拿不到就返回空串，调用方自己决定提示什么。
     */
    suspend fun reverseGeocode(ctx: Context, lat: Double, lon: Double): String {
        if (lat == 0.0 && lon == 0.0) return ""

        // 先用高德：系统 Geocoder 在国内经常只到区，街道/门牌拿不到
        // （实测：thoroughfare=null，featureName 返回的是 Plus Code "FWJQ+29J"）
        val amap = amapReverseGeocode(ctx, lat, lon)
        if (amap.isNotBlank()) return amap

        return withContext(Dispatchers.IO) {
            try {
                @Suppress("DEPRECATION")
                val list = Geocoder(ctx, Locale.CHINA)
                    .getFromLocation(lat, lon, 1)
                    .orEmpty()
                if (list.isEmpty()) return@withContext ""

                val a = list[0]

                // 逐级拼到「门牌号」甚至「POI」：
                // 省 → 市 → 区 → 街道 → 门牌，最后兜底到 featureName / 完整地址行。
                // 只到区（旧实现）找地方还是太粗，外卖/约拍这种场景没法用。
                val street = listOfNotNull(
                    a.thoroughfare?.takeIf { it.isNotBlank() },
                    a.subThoroughfare?.takeIf { it.isNotBlank() }
                ).joinToString("")

                // 逐段拼接并做「包含去重」：
                // 有些 ROM 的 Geocoder 会把 locality 直接给成「江苏省泰州市海陵区」，
                // 再拼 adminArea 就变成「江苏省江苏省泰州市海陵区」。
                val raw = listOfNotNull(
                    a.adminArea,
                    a.locality,
                    a.subLocality,
                    street.takeIf { it.isNotBlank() },
                    a.premises?.takeIf { it.isNotBlank() && it !in street }
                )

                val sb = StringBuilder()
                for (part in raw) {
                    if (part.isBlank()) continue
                    if (sb.contains(part)) continue        // 这一段已经在里面了
                    if (part.contains(sb) && sb.isNotEmpty()) {
                        // 这一段比已拼的更完整（如区级已含省市），直接替换
                        sb.clear()
                    }
                    sb.append(part)
                }
                val joined = sb.toString()
                if (joined.isNotBlank()) return@withContext joined

                // 有些地区街道为空，但有 POI 名（"XX大学"），这个比"区"更有用。
                // 但要排掉 Plus Code（"FWJQ+29J"），那是给机器看的，人类读不懂。
                a.featureName
                    ?.takeIf { it.isNotBlank() && !it.matches(Regex("^[23456789CFGHJMPQRVWX]{4,8}\\+.*")) }
                    ?.let { return@withContext it }

                @Suppress("DEPRECATION")
                a.getAddressLine(0).orEmpty()
            } catch (e: Exception) {
                Log.w(TAG, "逆地理编码失败", e)
                ""
            }
        }
    }

    /**
     * 高德逆地理编码：坐标 → 详细地址。
     *
     * 高德要的是 GCJ-02，GPS 给的是 WGS-84，先转换再查，
     * 否则会查到几百米外那条街的地址。
     *
     * 失败（无网 / 超配额 / key 缺失）返回空串，由调用方退回系统 Geocoder。
     */
    private suspend fun amapReverseGeocode(ctx: Context, lat: Double, lon: Double): String =
        withContext(Dispatchers.Main) {
            try {
                val (gLat, gLon) = CoordConv.wgs84ToGcj02(lat, lon)
                withTimeoutOrNull(4000L) {
                    suspendCancellableCoroutine { cont ->
                        val search = com.amap.api.services.geocoder.GeocodeSearch(ctx)
                        val query = com.amap.api.services.geocoder.RegeocodeQuery(
                            com.amap.api.services.core.LatLonPoint(gLat, gLon),
                            200f,
                            com.amap.api.services.geocoder.GeocodeSearch.AMAP
                        )
                        search.setOnGeocodeSearchListener(
                            object : com.amap.api.services.geocoder.GeocodeSearch.OnGeocodeSearchListener {
                                override fun onRegeocodeSearched(
                                    result: com.amap.api.services.geocoder.RegeocodeResult?,
                                    code: Int
                                ) {
                                    if (!cont.isActive) return
                                    val addr = result?.regeocodeAddress
                                    val text = buildString {
                                        val base = addr?.formatAddress.orEmpty()
                                        if (base.isNotBlank()) append(base)
                                        // 有 POI 就补一句，比纯街道更好认
                                        val poi = addr?.pois?.firstOrNull()?.title
                                        if (!poi.isNullOrBlank() && base.isNotBlank() && !base.contains(poi)) {
                                            append(" ").append(poi)
                                        }
                                    }
                                    cont.resume(text)
                                }

                                override fun onGeocodeSearched(
                                    result: com.amap.api.services.geocoder.GeocodeResult?,
                                    code: Int
                                ) = Unit
                            }
                        )
                        search.getFromLocationAsyn(query)
                        cont.invokeOnCancellation { runCatching { search.setOnGeocodeSearchListener(null) } }
                    }
                }.orEmpty()
            } catch (e: Exception) {
                Log.w(TAG, "高德逆地理编码失败", e)
                ""
            }
        }
    /** 定位 + 反查，一步到位。返回的 Fix 里带精度，调用方可判断可信度。 */
    suspend fun locateWithName(ctx: Context, timeoutMs: Long = 5000L): Pair<Fix, String>? {
        val fix = locateDetailed(ctx, timeoutMs) ?: return null
        val name = reverseGeocode(ctx, fix.latitude, fix.longitude)
        return fix to name
    }
}