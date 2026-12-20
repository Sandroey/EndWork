package com.example.mpfor200.imaging

import com.example.mpfor200.imaging.pose.PoseCandidates
import com.example.mpfor200.server.AgentComposeResponse
import kotlin.math.abs
import kotlin.math.hypot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/** 同一份几何数据驱动提示、跟踪和变焦。相机倍率为绝对值，模型给的是相对于锁定帧的倍率。 */
internal data class FramingPlan(
    val crop: FramingSuggestion,
    val targetZoom: Float,
    val tip: String,
    val cloud: Boolean = false,
    val style: String = ""
) {
    companion object {
        const val MIN_ZOOM = 1.1f
        private const val MAX_SIDE = 1f / MIN_ZOOM

        fun choose(
            report: CompositionReport,
            baseZoom: Float,
            maxZoom: Float,
            response: AgentComposeResponse? = null
        ): FramingPlan {
            val local = report.framing?.takeIf { it.validFor(report) }
            val remote = response?.framing
            // provider 可能来自风格 Agent。只有取景 Agent 的结果能改变取景框。
            val remoteSource = remote?.source
            val cloud = if (remoteSource == "cloud" || remoteSource == "merged") {
                val values = remote.crop
                if (values.size !in 3..4 || values.any { !it.isFinite() } ||
                    (values.size == 4 && abs(values[2] - values[3]) > 0.002f)) null
                else {
                    val (x, y, side) = values
                    FramingSuggestion(x, y, x + side, y + side, 1f / side, 0, remote.reason.trim())
                        .takeIf { suggestion ->
                            if (remoteSource == "cloud") {
                                // 云端主导：模型直接看图识别语义主体，只要框几何合法且非敷衍全幅即优先采纳
                                suggestion.validCloudGeometry(report) &&
                                    !(suggestion.width >= 0.96f && local != null && local.width <= 0.72f)
                            } else {
                                // 合并结果：仅做合法性与主体重叠检查，不再用端上粗框 100% 包裹误杀云端拉近裁切
                                suggestion.validCloudGeometry(report) &&
                                    suggestion.overlapsSubject(report) &&
                                    !(suggestion.width >= 0.81f && local != null && local.width <= 0.72f)
                            }
                        }
                }
            } else null
            val chosen = cloud ?: local
            val style = response?.style.orEmpty().trim().take(12)
            val requested = minOf(chosen?.width ?: MAX_SIDE, MAX_SIDE)
            val target = minOf(baseZoom / requested, maxZoom).coerceAtLeast(baseZoom * MIN_ZOOM)
            val side = baseZoom / target
            val tip = when {
                chosen == null || chosen.width > MAX_SIDE -> "轻微收紧画面，保留主体周围的空间"
                chosen.reason.isNotBlank() -> chosen.reason.take(48)
                report.needsStraighten -> CoachDispatcher.localFallback(report, "compose").tips.first()
                else -> "拉近主体，减少边缘干扰"
            }
            fun edge(center: Float) = (center - side / 2).coerceIn(0f, 1f - side)
            // 缺少可跟踪的具体目标时，不能用整条地平线的质心引导横移。
            val left = edge(chosen?.centerX ?: 0.5f)
            val top = edge(chosen?.centerY ?: 0.5f)
            val crop = FramingSuggestion(left, top, left + side, top + side, target / baseZoom,
                chosen?.gain ?: 0, tip)
            return FramingPlan(crop, target, tip, cloud != null, style)
        }


        private fun FramingSuggestion.validCloudGeometry(report: CompositionReport): Boolean {
            return report.hasDetail && left.isFinite() && right.isFinite() && top.isFinite() && bottom.isFinite() &&
                right - left in 0.3399f..1.0001f && abs((right - left) - (bottom - top)) <= 0.002f &&
                left >= -0.0001f && top >= -0.0001f && right <= 1.0001f && bottom <= 1.0001f
        }

        private fun FramingSuggestion.overlapsSubject(report: CompositionReport): Boolean {
            val box = report.subjectBox ?: return true
            if (width >= MAX_SIDE || maxOf(box.width, box.height) > 0.78f) return true
            val overlapW = minOf(right, box.right) - maxOf(left, box.left)
            val overlapH = minOf(bottom, box.bottom) - maxOf(top, box.top)
            return overlapW > 0f && overlapH > 0f
        }

        private fun FramingSuggestion.validFor(report: CompositionReport): Boolean {
            if (!validCloudGeometry(report)) return false
            val box = report.subjectBox ?: return true
            // 纹理覆盖整幅时，外接框对具体主体没有定位能力。
            if (width >= MAX_SIDE || maxOf(box.width, box.height) > 0.78f) return true
            return box.left >= left && box.top >= top && box.right <= right && box.bottom <= bottom
        }
    }
}

/** 生命周期只覆盖这张锁定帧。旧请求即使晚到也只能写回原对象。 */
internal class PreviewReview(
    val report: CompositionReport,
    val pixels: IntArray,
    val candidates: PoseCandidates? = null
) {
    val portrait get() = candidates != null
    @Volatile var result: AgentComposeResponse? = null
        private set

    suspend fun resolve(
        timeoutMs: Long = 5500L,
        request: suspend () -> AgentComposeResponse
    ) {
        result = try {
            withTimeoutOrNull(timeoutMs) { request() } ?: AgentComposeResponse()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            // 包括断网、鉴权过期、JSON 字段缺失。此处绝不发起第二次请求。
            AgentComposeResponse()
        }
    }
}
