package com.example.mpfor200.camera.pipeline

import android.util.Log
import java.util.Locale
import kotlin.math.ceil

/**
 * 拍摄全链路时延与质量埋点（按真实组合分组统计 P50 / P95 / P99 与 >1000ms 占比）。
 *
 * 严格遵循四个时间点：
 *  1. [shutterMs]：快门事件触发时刻；
 *  2. [firstFrameMs]：首帧采集完成时刻；
 *  3. [openableMs]：真实照片本地落盘并可打开时刻（1s 达标判定终点）；
 *  4. [finalPublishMs]：最终成片发布时刻（含慢任务 / 10s 云端增强 / 实况封装 / 超分）。
 *
 * 切镜头未就绪、硬件长曝光、写盘异常等单列 [anomaly]，不混入常规出片时延分位。
 */
enum class CaptureAnomaly(val code: String) {
    NONE("none"),
    LENS_NOT_READY("lens_not_ready"),
    HARDWARE_LONG_EXP("hw_long_exp"),
    DISK_ERROR("disk_error"),
    CAMERA_ERROR("camera_error"),
    LOW_STORAGE("low_storage"),
    CANCELLED("cancelled")
}

data class NightCloudStageTimings(
    val encodeMs: Long = 0L,
    val uploadMs: Long = 0L,
    val queueAndServerMs: Long = 0L,
    val downloadMs: Long = 0L,
    val qualityCheckMs: Long = 0L,
    val publishMs: Long = 0L,
    val adoptedCloud: Boolean = false,
    val fallbackReason: String = ""
)

data class Burst30Metrics(
    val groupId: String,
    val lensId: String,
    val capturedCount: Int,
    val savedCount: Int,
    val firstShotMs: Long,
    val avgIntervalMs: Double,
    val allCapturedMs: Long,
    val allSavedMs: Long,
    val stoppedEarly: Boolean,
    val stopReason: String = ""
)

data class CaptureTimingRecord(
    val jobId: String,
    val groupKey: String,
    val lensId: String,
    val engineId: String,
    val actualPath: String,
    val hdrEffective: Boolean,
    val requestedTier: Int,
    val actualWidth: Int,
    val actualHeight: Int,
    val shutterMs: Long,
    val firstFrameMs: Long,
    val openableMs: Long,
    val finalPublishMs: Long,
    val anomaly: CaptureAnomaly = CaptureAnomaly.NONE,
    val nightStages: NightCloudStageTimings? = null
) {
    val firstFrameLatencyMs: Long
        get() = if (firstFrameMs >= shutterMs) firstFrameMs - shutterMs else -1L

    val openableLatencyMs: Long
        get() = if (openableMs >= shutterMs) openableMs - shutterMs else -1L

    val finalPublishLatencyMs: Long
        get() = if (finalPublishMs >= shutterMs) finalPublishMs - shutterMs else -1L
}

data class LatencyGroupSummary(
    val groupKey: String,
    val count: Int,
    val anomalyCount: Int,
    val p50OpenableMs: Double,
    val p95OpenableMs: Double,
    val p99OpenableMs: Double,
    val over1000MsRatio: Double,
    val p50FinalMs: Double
)

/**
 * 纯 Kotlin 拍摄埋点聚合器（可在 JVM 单测与真机运行时共用）。
 */
object CaptureTelemetry {

    private const val TAG = "CaptureMetrics"
    private const val MAX_RECORDS = 240
    private val lock = Any()
    private val records = ArrayDeque<CaptureTimingRecord>(MAX_RECORDS)
    private val burstRecords = ArrayDeque<Burst30Metrics>(32)

    class Tracker(
        val jobId: String,
        val lensId: String,
        val engineId: String,
        var actualPath: String,
        var hdrEffective: Boolean,
        val requestedTier: Int,
        val shutterMs: Long
    ) {
        @Volatile var firstFrameMs: Long = -1L
            private set
        @Volatile var openableMs: Long = -1L
            private set
        @Volatile var finalPublishMs: Long = -1L
            private set
        @Volatile var actualWidth: Int = 0
            private set
        @Volatile var actualHeight: Int = 0
            private set
        @Volatile var anomaly: CaptureAnomaly = CaptureAnomaly.NONE
            private set
        @Volatile var nightStages: NightCloudStageTimings? = null
            private set
        @Volatile private var committed = false

        fun markFirstFrame(nowMs: Long) {
            if (firstFrameMs < 0L) firstFrameMs = nowMs
        }

        fun markOpenable(nowMs: Long, width: Int = actualWidth, height: Int = actualHeight) {
            if (openableMs < 0L) openableMs = nowMs
            if (width > 0) actualWidth = width
            if (height > 0) actualHeight = height
        }

        fun markFinalPublish(nowMs: Long, width: Int = actualWidth, height: Int = actualHeight) {
            finalPublishMs = nowMs
            if (openableMs < 0L) openableMs = nowMs
            if (width > 0) actualWidth = width
            if (height > 0) actualHeight = height
        }

        fun markAnomaly(kind: CaptureAnomaly) {
            anomaly = kind
        }

        fun attachNightStages(stages: NightCloudStageTimings) {
            nightStages = stages
        }

        fun commit(nowMs: Long): CaptureTimingRecord? {
            if (committed) return null
            committed = true
            val finalTs = if (finalPublishMs >= 0L) finalPublishMs else nowMs
            val groupKey = buildString {
                append(engineId)
                append(':')
                append(actualPath)
                if (hdrEffective) append(":hdr")
                if (requestedTier > 0) append(":${requestedTier}mp")
                append(":lens").append(lensId)
            }
            val rec = CaptureTimingRecord(
                jobId = jobId,
                groupKey = groupKey,
                lensId = lensId,
                engineId = engineId,
                actualPath = actualPath,
                hdrEffective = hdrEffective,
                requestedTier = requestedTier,
                actualWidth = actualWidth,
                actualHeight = actualHeight,
                shutterMs = shutterMs,
                firstFrameMs = firstFrameMs,
                openableMs = openableMs,
                finalPublishMs = finalTs,
                anomaly = anomaly,
                nightStages = nightStages
            )
            record(rec)
            return rec
        }
    }

    fun start(
        jobId: String,
        lensId: String,
        engineId: String,
        actualPath: String,
        hdrEffective: Boolean,
        requestedTier: Int,
        nowMs: Long
    ): Tracker = Tracker(jobId, lensId, engineId, actualPath, hdrEffective, requestedTier, nowMs)

    fun record(rec: CaptureTimingRecord) {
        synchronized(lock) {
            if (records.size >= MAX_RECORDS) records.removeFirst()
            records.addLast(rec)
        }
        val nightExtra = rec.nightStages?.let { ns ->
            " night[enc=${ns.encodeMs}ms up=${ns.uploadMs}ms srv=${ns.queueAndServerMs}ms " +
                "dl=${ns.downloadMs}ms qc=${ns.qualityCheckMs}ms pub=${ns.publishMs}ms " +
                "cloud=${ns.adoptedCloud} reason=${ns.fallbackReason}]"
        }.orEmpty()
        runCatching {
            Log.i(
                TAG,
                "SHOT job=${rec.jobId} group=${rec.groupKey} " +
                    "first=${rec.firstFrameLatencyMs}ms openable=${rec.openableLatencyMs}ms " +
                    "final=${rec.finalPublishLatencyMs}ms size=${rec.actualWidth}x${rec.actualHeight} " +
                    "anomaly=${rec.anomaly.code}$nightExtra"
            )
        }
    }

    fun recordBurst30(metrics: Burst30Metrics) {
        synchronized(lock) {
            if (burstRecords.size >= 32) burstRecords.removeFirst()
            burstRecords.addLast(metrics)
        }
        runCatching {
            Log.i(
                TAG,
                String.format(
                    Locale.US,
                    "BURST30 group=%s lens=%s captured=%d saved=%d first=%dms avgGap=%.1fms " +
                        "allCaptured=%dms allSaved=%dms early=%b reason=%s",
                    metrics.groupId,
                    metrics.lensId,
                    metrics.capturedCount,
                    metrics.savedCount,
                    metrics.firstShotMs,
                    metrics.avgIntervalMs,
                    metrics.allCapturedMs,
                    metrics.allSavedMs,
                    metrics.stoppedEarly,
                    metrics.stopReason
                )
            )
        }
    }

    fun snapshotRecords(): List<CaptureTimingRecord> = synchronized(lock) { records.toList() }

    fun snapshotBurst30(): List<Burst30Metrics> = synchronized(lock) { burstRecords.toList() }

    fun clear() {
        synchronized(lock) {
            records.clear()
            burstRecords.clear()
        }
    }

    /** 按组合分组汇总，外加最后一条 "ALL" 全局汇总 */
    fun summarizeByGroup(): List<LatencyGroupSummary> {
        val snap = snapshotRecords()
        if (snap.isEmpty()) return emptyList()
        val grouped = snap.groupBy { it.groupKey }
        val result = grouped.entries.map { (key, list) -> computeSummary(key, list) }.toMutableList()
        result += computeSummary("ALL", snap)
        return result
    }

    private fun computeSummary(key: String, list: List<CaptureTimingRecord>): LatencyGroupSummary {
        val anomalies = list.count { it.anomaly != CaptureAnomaly.NONE }
        val normalOpenable = list
            .filter { it.anomaly == CaptureAnomaly.NONE && it.openableLatencyMs >= 0L }
            .map { it.openableLatencyMs.toDouble() }
            .sorted()
        val normalFinal = list
            .filter { it.anomaly == CaptureAnomaly.NONE && it.finalPublishLatencyMs >= 0L }
            .map { it.finalPublishLatencyMs.toDouble() }
            .sorted()
        val over1000 = if (normalOpenable.isEmpty()) 0.0
        else normalOpenable.count { it > 1000.0 }.toDouble() / normalOpenable.size.toDouble()
        return LatencyGroupSummary(
            groupKey = key,
            count = normalOpenable.size,
            anomalyCount = anomalies,
            p50OpenableMs = percentile(normalOpenable, 0.50),
            p95OpenableMs = percentile(normalOpenable, 0.95),
            p99OpenableMs = percentile(normalOpenable, 0.99),
            over1000MsRatio = over1000,
            p50FinalMs = percentile(normalFinal, 0.50)
        )
    }

    private fun percentile(sorted: List<Double>, p: Double): Double {
        if (sorted.isEmpty()) return 0.0
        val idx = (ceil(p * sorted.size).toInt() - 1).coerceIn(0, sorted.lastIndex)
        return sorted[idx]
    }
}
