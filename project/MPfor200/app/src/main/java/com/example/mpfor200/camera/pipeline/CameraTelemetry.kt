package com.example.mpfor200.camera.pipeline

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 机身稳定度四档分级（由陀螺仪角速度 + 加速度计线性抖动联合判定）。
 *
 * 对应 Google Night Sight / Apple Night Mode 的动态曝光决策依据：
 *  - [TRIPOD]：三脚架/桌面静置（持续 ≥ 1.2s 几乎无角速度与振动），允许 0.5s~1.0s 超长单帧曝光；
 *  - [STEADY]：手持极稳，允许 1/5s~1/3s 长单帧曝光；
 *  - [HANDHELD]：普通手持，控制单帧在 1/12s~1/6s 区间；
 *  - [SHAKY]：明显抖动，动态缩短单帧快门至 ≤ 1/15s 防止拖影。
 */
enum class StabilityLevel(val label: String, val shortLabel: String) {
    TRIPOD("三脚架静置", "三脚架"),
    STEADY("手持很稳", "稳定"),
    HANDHELD("普通手持", "手持"),
    SHAKY("检测到抖动", "抖动")
}

/**
 * 陀螺仪 + 加速度计稳定度快照（同时驱动 Apple 风格稳定辅助十字线）。
 *
 * @param driftX 十字线水平漂移归一化偏移 ∈ [-1, 1]（0 表示与起始姿态完全对齐）
 * @param driftY 十字线垂直漂移归一化偏移 ∈ [-1, 1]
 */
data class StabilitySnapshot(
    val level: StabilityLevel = StabilityLevel.HANDHELD,
    val angularSpeedRadSec: Float = 0f,
    val linearJitterMs2: Float = 0f,
    val driftX: Float = 0f,
    val driftY: Float = 0f,
    val isSteadyForLongExp: Boolean = true
)

/**
 * 相机实时曝光遥测（由 Camera2 预览 `TotalCaptureResult` 与 `CameraCharacteristics` 持续更新）。
 *
 * 纯数值结构、零 Android 强依赖，方便在 JVM 单测中直接构造验证夜景/HDR 规划器。
 */
data class CameraExposureTelemetry(
    val exposureNs: Long = 33_333_333L,
    val iso: Int = 800,
    val aperture: Float = 1.8f,
    val ev100: Float = 2.5f,
    val sceneTier: SceneTier = SceneTier.DIM,
    val hasLiveMetering: Boolean = false,
    val aeConverged: Boolean = false,
    val lastMeteringMs: Long = 0L,
    val supportsManualSensor: Boolean = false,
    val minExposureNs: Long = 100_000L,
    val maxExposureNs: Long = 1_000_000_000L,
    val minIso: Int = 50,
    val maxIso: Int = 6400,
    val aeCompMin: Int = -12,
    val aeCompMax: Int = 12,
    val aeCompStep: Float = 1f / 6f
) {
    /** 当前测光是否新鲜（默认 1.5 秒内有效，避免过期遥测误触发自动融合） */
    fun isMeteringFresh(nowMs: Long, maxAgeMs: Long = 1500L): Boolean =
        hasLiveMetering && lastMeteringMs > 0L && (nowMs - lastMeteringMs) <= maxAgeMs
    /** 当前测光总曝光量乘积（秒 × ISO），用于物理包围曝光换算 */
    val baseExposureProduct: Double
        get() = (exposureNs.coerceAtLeast(100_000L) / 1_000_000_000.0) * iso.coerceAtLeast(25)

    fun clampExposureNs(ns: Long): Long = ns.coerceIn(minExposureNs, maxExposureNs)

    fun clampIso(targetIso: Int): Int = targetIso.coerceIn(minIso, maxIso)

    fun evOffsetToAeCompIndex(evOffset: Float): Int {
        if (aeCompStep <= 1e-4f) return 0
        return (evOffset / aeCompStep).roundToInt().coerceIn(aeCompMin, aeCompMax)
    }

    companion object {
        fun fromLiveResult(
            previous: CameraExposureTelemetry,
            exposureNs: Long,
            iso: Int,
            aperture: Float,
            aeConverged: Boolean = true,
            nowMs: Long = 0L
        ): CameraExposureTelemetry {
            val safeExp = exposureNs.coerceAtLeast(10_000L)
            val safeIso = iso.coerceIn(25, 102400)
            val safeAp = aperture.coerceIn(0.95f, 22f)
            val ev = SceneAnalyzer.computeEv100(safeExp, safeIso, safeAp)
            val tier = SceneAnalyzer.classifyTier(ev, if (previous.hasLiveMetering) previous.sceneTier else null)
            return previous.copy(
                exposureNs = safeExp,
                iso = safeIso,
                aperture = safeAp,
                ev100 = ev,
                sceneTier = tier,
                hasLiveMetering = true,
                aeConverged = aeConverged,
                lastMeteringMs = nowMs
            )
        }
    }
}

/**
 * 纯 Kotlin 陀螺仪 + 加速度计联合稳定度跟踪器。
 *
 * 功能：
 *  1. 对角速度（rad/s）与加速度变化量做指数平滑（EMA），四档分级含三脚架静置计时；
 *  2. 拍摄期间积分相对角位移（带轻阻尼回中），驱动取景器中央的「稳定辅助双十字线」，
 *     直观提示用户保持两十字重合（类似 Apple Night Mode 稳定十字线）。
 */
class StabilityTracker {

    private var emaOmega = 0f
    private var emaJitter = 0f
    private var lastAccelMag = 9.81f
    private var hasAccelSample = false

    private var stillStartMs = 0L
    private var lastGyroTsNs = 0L
    private var driftRadX = 0f
    private var driftRadY = 0f
    private var trackingCrosshair = false

    var snapshot: StabilitySnapshot = StabilitySnapshot()
        private set

    /** 进入/退出拍摄阶段：进入时将当前姿态设为十字线零点 */
    fun setCaptureTracking(active: Boolean) {
        trackingCrosshair = active
        driftRadX = 0f
        driftRadY = 0f
        lastGyroTsNs = 0L
        snapshot = snapshot.copy(driftX = 0f, driftY = 0f)
    }

    fun reset() {
        emaOmega = 0f
        emaJitter = 0f
        hasAccelSample = false
        stillStartMs = 0L
        lastGyroTsNs = 0L
        driftRadX = 0f
        driftRadY = 0f
        trackingCrosshair = false
        snapshot = StabilitySnapshot()
    }

    /** 喂入陀螺仪原始角速度（rad/s）与传感器时间戳（ns） */
    fun onGyroscope(wx: Float, wy: Float, wz: Float, timestampNs: Long, nowMs: Long): StabilitySnapshot {
        val omega = sqrt(wx * wx + wy * wy + wz * wz)
        emaOmega = emaOmega * 0.78f + omega * 0.22f

        if (trackingCrosshair && lastGyroTsNs > 0L) {
            val dt = ((timestampNs - lastGyroTsNs) / 1_000_000_000.0).toFloat().coerceIn(0f, 0.12f)
            // 竖屏持机：wy（偏航）对应画面水平漂移，wx（俯仰）对应画面垂直漂移
            driftRadX = (driftRadX + wy * dt).coerceIn(-0.14f, 0.14f) * 0.992f
            driftRadY = (driftRadY + wx * dt).coerceIn(-0.14f, 0.14f) * 0.992f
        } else if (!trackingCrosshair) {
            // 预览态也给轻度瞬时偏移响应，方便拍前稳手
            driftRadX = (driftRadX * 0.86f + wy * 0.08f).coerceIn(-0.12f, 0.12f)
            driftRadY = (driftRadY * 0.86f + wx * 0.08f).coerceIn(-0.12f, 0.12f)
        }
        lastGyroTsNs = timestampNs
        return recompute(nowMs)
    }

    /** 喂入加速度计数据（m/s²），辅助识别三脚架静置与手部高频微颤 */
    fun onAccelerometer(ax: Float, ay: Float, az: Float, nowMs: Long): StabilitySnapshot {
        val mag = sqrt(ax * ax + ay * ay + az * az)
        if (hasAccelSample) {
            val delta = abs(mag - lastAccelMag)
            emaJitter = emaJitter * 0.82f + delta * 0.18f
        } else {
            hasAccelSample = true
        }
        lastAccelMag = mag
        return recompute(nowMs)
    }

    private fun recompute(nowMs: Long): StabilitySnapshot {
        val isTripodCandidate = emaOmega < 0.025f && (!hasAccelSample || emaJitter < 0.09f)
        if (isTripodCandidate) {
            if (stillStartMs == 0L) stillStartMs = nowMs
        } else {
            stillStartMs = 0L
        }

        val level = when {
            isTripodCandidate && stillStartMs > 0L && (nowMs - stillStartMs) >= 1200L ->
                StabilityLevel.TRIPOD
            emaOmega < 0.095f && (!hasAccelSample || emaJitter < 0.28f) ->
                StabilityLevel.STEADY
            emaOmega < 0.25f ->
                StabilityLevel.HANDHELD
            else ->
                StabilityLevel.SHAKY
        }

        // 将 ±0.08 rad（约 ±4.5°）映射到 [-1, 1] 归一化十字线偏移
        val normX = (driftRadX / 0.08f).coerceIn(-1f, 1f)
        val normY = (driftRadY / 0.08f).coerceIn(-1f, 1f)
        val driftMag = hypot(normX, normY)

        snapshot = StabilitySnapshot(
            level = level,
            angularSpeedRadSec = emaOmega,
            linearJitterMs2 = emaJitter,
            driftX = normX,
            driftY = normY,
            isSteadyForLongExp = level != StabilityLevel.SHAKY && driftMag < 0.75f
        )
        return snapshot
    }
}
