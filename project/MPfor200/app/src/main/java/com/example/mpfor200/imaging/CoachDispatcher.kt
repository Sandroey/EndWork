package com.example.mpfor200.imaging

import com.example.mpfor200.server.AestheticRequest
import com.example.mpfor200.server.CoachFeatures
import com.example.mpfor200.server.CoachRequest
import com.example.mpfor200.server.CoachResponse
import android.util.Log
import com.example.mpfor200.server.ApiClient

/**
 * 现场教练的客户端调度器。
 *
 * 相机里每帧都算出了特征，但**不能每帧都问云端**：
 *   · 12fps × 一次 1.1s 的请求 = 每秒钟十几块钱和一堆排队；
 *   · 画面几乎没变时，答案也不会变。
 *
 * 这里做三件事，全部是纯逻辑（JVM 可测）：
 *   1. 特征量化去重：主体位置取 5%、倾角取 0.5°、分数取 5 分，变了才问；
 *   2. 节流：两次请求至少隔 [minIntervalMs]，期间直接返回上一条；
 *   3. 失败兜底：请求异常/超时用本地模板，保证相机永远有话可说。
 *
 * 真正的网络调用通过 [caller] 注入，测试里可以换成假的。
 */
class CoachDispatcher(
    /** 画面没变时的最小间隔：省 token */
    private val minIntervalMs: Long = 2500L,
    /** 画面变了时的最小间隔：跟手，但不至于每帧都发请求 */
    private val minChangedIntervalMs: Long = 2200L,
    /** 每分钟硬上限：手一直在动也不会失控烧钱 */
    private val maxPerMinute: Int = 15,
    // token 由 ApiClient 的拦截器统一附加，这里不手动传
    private val caller: suspend (CoachRequest) -> CoachResponse = { req ->
        ApiClient.api.aiCoach(body = req)
    }
) {

    /** 上一次真正发出的请求所对应的量化特征 */
    private var lastKey: String = ""
    private var lastAt: Long = 0L
    private var lastResult: CoachResponse? = null
    /** 最近一分钟真正发出的请求时间戳，用于硬限流 */
    private val recentSends = ArrayDeque<Long>()

    /** 统计：真实请求数 / 直接复用次数，调试与论文都可用 */
    var requestCount: Int = 0
        private set
    var reuseCount: Int = 0
        private set

    /**
     * 请求一次指导。
     *
     * @param report   端上构图分析结果
     * @param mode     compose / pose
     * @param scene    场景标签（可空）
     * @param poseDeltas 姿势模式下的关节角度差
     * @param now      当前时间戳（注入以便测试）
     */
    suspend fun request(
        report: CompositionReport,
        mode: String = "compose",
        scene: String = "",
        poseDeltas: Map<String, Float> = emptyMap(),
        now: Long = System.currentTimeMillis()
    ): CoachResponse {
        val key = keyOf(report, mode, poseDeltas)
        val cached = lastResult
        val changed = key != lastKey
        // 两档节流：画面没变 → 2.5s 才问一次；画面变了 → 0.6s 就可以问，
        // 这样手在动的时候提示能跟上，手停下来之后不再烧钱。
        val limit = if (changed) minChangedIntervalMs else minIntervalMs
        if (cached != null && now - lastAt < limit) {
            reuseCount++
            return cached
        }
        // 硬限流：即便画面一直在变，一分钟也不会超过 maxPerMinute 次
        while (recentSends.isNotEmpty() && now - recentSends.first() > 60_000L) recentSends.removeFirst()
        if (cached != null && recentSends.size >= maxPerMinute) {
            reuseCount++
            return cached
        }
        recentSends.addLast(now)

        lastKey = key
        lastAt = now
        requestCount++

        val body = CoachRequest(
            features = featuresOf(report),
            mode = mode,
            scene = scene,
            pose_deltas = poseDeltas
        )
        val result = try {
            caller(body).also {
                Log.d("CoachDispatcher", "云端返回 provider=${it.provider} tips=${it.tips}")
            }
        } catch (ce: kotlinx.coroutines.CancellationException) {
            // 组合被销毁导致的取消不是"失败"，往上抛，别污染兜底逻辑
            throw ce
        } catch (e: Exception) {
            // 相机里不能因为一次网络失败就黑屏，但日志要留，方便定位是没登录还是网络
            Log.w("CoachDispatcher", "请求失败，走本地兜底", e)
            localFallback(report, mode, poseDeltas)
        }
        lastResult = result
        return result
    }

    /** 相机切后台/退出时清掉，避免下次进来直接吃旧结论 */
    fun reset() {
        lastKey = ""
        lastAt = 0L
        lastResult = null
        recentSends.clear()
        requestCount = 0
        reuseCount = 0
    }

    companion object {

        /** 特征量化：人眼分辨不出的差别不该触发新请求 */
        fun keyOf(
            report: CompositionReport,
            mode: String,
            poseDeltas: Map<String, Float>
        ): String {
            val x = (report.subjectX * 10f).toInt()
            val y = (report.subjectY * 10f).toInt()
            val tilt = report.tiltDegrees.toInt()
            val score = report.score / 10
            val pose = poseDeltas.entries
                .sortedBy { it.key }
                .joinToString(",") { "${it.key}:${(it.value / 10f).toInt()}" }
            return "$mode|$x|$y|$tilt|$score|$pose"
        }

        fun featuresOf(report: CompositionReport): CoachFeatures = CoachFeatures(
            subject_x = report.subjectX,
            subject_y = report.subjectY,
            tilt_degrees = report.tiltDegrees,
            score = report.score,
            coverage = report.subjectCoverage,
            edge_cut = report.edgeCutRatio,
            balance = report.balanceDelta,
            rules = report.rules.associate { it.key to it.score }
        )

        /**
         * 断网/超时的兜底：和端上分析同一套阈值，保证提示与分数一致。
         * 刻意只给最要紧的一条，避免画面上同时飘三行字。
         */
        fun localFallback(
            report: CompositionReport,
            mode: String,
            poseDeltas: Map<String, Float> = emptyMap()
        ): CoachResponse {
            val tips = mutableListOf<String>()
            if (mode == "pose") {
                poseDeltas.entries
                    .sortedByDescending { kotlin.math.abs(it.value) }
                    .firstOrNull { kotlin.math.abs(it.value) >= 12f }
                    ?.let { (joint, delta) ->
                        val name = when (joint) {
                            "left_arm" -> "左臂"
                            "right_arm" -> "右臂"
                            "left_elbow" -> "左肘"
                            "right_elbow" -> "右肘"
                            "left_leg" -> "左腿"
                            "right_leg" -> "右腿"
                            "head" -> "头部"
                            "torso" -> "身体"
                            else -> joint
                        }
                        val direction = if (delta > 0) "抬高" else "放低"
                        tips += "${name}再${direction}约 ${kotlin.math.abs(delta).toInt()}°"
                    }
            }
            if (kotlin.math.abs(report.tiltDegrees) >= 0.8f) {
                val side = if (report.tiltDegrees > 0) "右" else "左"
                tips += "地平线${side}低 ${"%.1f".format(kotlin.math.abs(report.tiltDegrees))}°，" +
                        if (report.tiltDegrees > 0) "逆时针回正" else "顺时针回正"
            }
            if (tips.size < 2) {
                val weakest = report.rules.minByOrNull { it.score }
                if (weakest != null && weakest.score < 70) tips += weakest.detail
            }
            if (tips.isEmpty()) tips += "构图稳，可以按快门了"
            return CoachResponse(
                tips = tips.take(2),
                style = "",
                confidence = 0.5f,
                provider = "local"
            )
        }
    }
}