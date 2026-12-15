package com.example.mpfor200.imaging

import com.example.mpfor200.server.AgentComposeResponse
import kotlin.math.abs
import kotlin.math.hypot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/** 同一份几何数据驱动提示、跟踪和变焦。相机倍率为绝对值，模型给的是相对于锁定帧的倍率。 */
internal data class FramingPlan(
    val crop: FramingSuggestion?,
    val targetZoom: Float,
    val tip: String,
    val cloud: Boolean = false,
    val style: String = ""
) {
    companion object {
        fun choose(
            report: CompositionReport,
            baseZoom: Float,
            maxZoom: Float,
            portrait: Boolean,
            response: AgentComposeResponse? = null
        ): FramingPlan {
            val people = report.portrait
            if (portrait && people == null) {
                return FramingPlan(null, baseZoom, "暂未识别到清晰正脸，保持当前视野")
            }
            val local = report.framing?.takeIf { it.validFor(report) }
            val remote = response?.framing
            // provider 可能来自风格 Agent。只有取景 Agent 的结果能改变取景框。
            val cloud = if (remote?.source == "cloud" || remote?.source == "merged") {
                val values = remote.crop
                if (values.size !in 3..4 || values.any { !it.isFinite() } ||
                    (values.size == 4 && abs(values[2] - values[3]) > 0.002f)) null
                else {
                    val (x, y, side) = values
                    FramingSuggestion(x, y, x + side, y + side, 1f / side, 0, remote.reason.trim())
                        .takeIf { it.validFor(report) && it.agreesWith(local) }
                }
            } else null
            val chosen = cloud ?: local
            val style = response?.style.orEmpty().trim().take(12)
            val reason = cloud?.reason?.ifBlank { response?.tips?.firstOrNull().orEmpty().trim() }.orEmpty()
            val tip = when {
                reason.isNotBlank() -> reason.take(48)
                people != null && chosen != null && chosen.width < 0.92f -> "让双眼靠近上方三分线，保留头顶空间"
                people != null -> people.tip
                report.needsStraighten -> CoachDispatcher.localFallback(report, "compose").tips.first()
                chosen != null && chosen.width < 0.92f -> chosen.reason.ifBlank { "适当收紧取景，突出主体" }
                report.edgeCutRatio > 0.18f -> "注意边缘，给主体留一点空间"
                report.isGood -> "保持当前取景，可以拍摄"
                else -> "保留当前视野，检查主体和背景"
            }
            if (chosen == null || chosen.width >= 0.92f) {
                return FramingPlan(null, baseZoom, tip, cloud != null, style)
            }

            val target = minOf(baseZoom / chosen.width, maxZoom)
            if (target < baseZoom * 1.08f) {
                return FramingPlan(null, baseZoom, "已接近镜头倍率上限，保持当前视野", cloud != null, style)
            }
            val side = baseZoom / target
            val left = (chosen.centerX - side / 2).coerceIn(0f, 1f - side)
            val top = (chosen.centerY - side / 2).coerceIn(0f, 1f - side)
            val crop = chosen.copy(left = left, top = top, right = left + side, bottom = top + side, zoom = 1f / side)
            return FramingPlan(crop, target, tip, cloud != null, style)
        }

        private fun FramingSuggestion.validFor(report: CompositionReport): Boolean {
            if (!report.hasDetail || !left.isFinite() || !right.isFinite() || !top.isFinite() || !bottom.isFinite() ||
                right - left !in 0.3399f..1.0001f || abs((right - left) - (bottom - top)) > 0.002f ||
                left < -0.0001f || top < -0.0001f || right > 1.0001f || bottom > 1.0001f) return false
            report.portrait?.let { people ->
                return width >= 0.92f || (people.count == 1 && report.framing != null && people.containsAll(this))
            }
            val box = report.subjectBox ?: return true
            // 纹理覆盖整幅时，外接框对具体主体没有定位能力。
            if (width >= 0.92f || maxOf(box.width, box.height) > 0.78f) return true
            return box.left >= left && box.top >= top && box.right <= right && box.bottom <= bottom
        }

        private fun FramingSuggestion.agreesWith(local: FramingSuggestion?): Boolean {
            if (local == null || width >= 0.92f) return true
            return hypot(centerX - local.centerX, centerY - local.centerY) <= 0.14f &&
                abs(width - local.width) <= 0.22f
        }
    }
}

/** 生命周期只覆盖这张锁定帧。旧请求即使晚到也只能写回原对象。 */
internal class FramingReview(
    val report: CompositionReport,
    val pixels: IntArray,
    val baseZoom: Float,
    val maxZoom: Float,
    val portrait: Boolean
) {
    @Volatile var result: FramingPlan? = null
        private set

    fun local() = FramingPlan.choose(report, baseZoom, maxZoom, portrait)

    suspend fun resolve(
        timeoutMs: Long = 3500L,
        request: suspend () -> AgentComposeResponse
    ) {
        result = try {
            withTimeoutOrNull(timeoutMs) {
                FramingPlan.choose(report, baseZoom, maxZoom, portrait, request())
            } ?: local()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            // 包括断网、鉴权过期、JSON 字段缺失。此处绝不发起第二次请求。
            local()
        }
    }
}
