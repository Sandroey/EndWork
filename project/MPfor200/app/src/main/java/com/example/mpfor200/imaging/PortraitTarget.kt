package com.example.mpfor200.imaging

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/** 双眼中点、眼距（相对于画面宽度）。不保存人脸图像或身份信息。 */
internal data class EyePair(val x: Float, val y: Float, val spacing: Float, val confidence: Float)

/** 人像保护范围是根据眼距保守估计的，允许越界，越界时只提示用户退后。 */
data class PortraitTarget(
    val count: Int,
    val eyesX: Float,
    val eyesY: Float,
    val heads: CropRect
) {
    val tip: String get() = when {
        heads.top < 0.045f -> "头顶空间不足，镜头稍向上移或退后一点"
        heads.left < 0.04f || heads.right > 0.96f -> "人脸靠近边缘，退后一点留出空间"
        heads.bottom > 0.96f -> "下方空间不足，镜头稍向下移或退后一点"
        count > 1 -> "合照保留两侧空间，注意每个人的头顶"
        eyesY > 0.48f -> "镜头稍向下移，让眼睛靠近上方三分线"
        else -> "保持眼睛清晰，头顶留一点空间"
    }

    fun containsAll(crop: FramingSuggestion): Boolean {
        val pad = crop.width * 0.04f
        return crop.width >= 0.71f && heads.left >= crop.left + pad && heads.top >= crop.top + pad &&
            heads.right <= crop.right - pad && heads.bottom <= crop.bottom - pad
    }

    fun consistentWith(other: PortraitTarget, maxMove: Float): Boolean =
        count == other.count && hypot(eyesX - other.eyesX, eyesY - other.eyesY) <= maxMove &&
            abs(heads.width - other.heads.width) <= max(0.035f, heads.width * 0.25f) &&
            abs(heads.height - other.heads.height) <= max(0.035f, heads.height * 0.25f)

    fun suggest(): FramingSuggestion? {
        // 合照和近景保持原视野，只有单人远景才允许轻度推近。
        if (count != 1 || heads.height > 0.35f || heads.width > 0.55f || heads.top < 0.045f) return null
        val zoom = if (heads.height < 0.24f) 1.4f else 1.2f
        val side = 1f / zoom
        val left = (eyesX - side / 2).coerceIn(0f, 1f - side)
        val top = (eyesY - side * 0.36f).coerceIn(0f, 1f - side)
        return FramingSuggestion(left, top, left + side, top + side, zoom, 0, "保留头顶空间，突出人物")
            .takeIf(::containsAll)
    }

    companion object {
        internal fun estimate(faces: List<EyePair>, aspect: Float): PortraitTarget? {
            if (faces.isEmpty() || faces.any {
                    it.confidence !in 0.55f..1f || it.x !in 0f..1f || it.y !in 0f..1f ||
                        it.spacing !in 0.025f..0.60f
                }) return null
            val heads = CropRect(
                faces.minOf { it.x - it.spacing * 1.6f },
                faces.minOf { it.y - it.spacing * aspect * 1.95f },
                faces.maxOf { it.x + it.spacing * 1.6f },
                faces.maxOf { it.y + it.spacing * aspect * 2.25f }
            )
            return PortraitTarget(
                faces.size, (heads.left + heads.right) / 2,
                faces.map { it.y }.average().toFloat(), heads
            )
        }
    }
}
