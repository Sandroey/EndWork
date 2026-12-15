package com.example.mpfor200.imaging

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/** 双眼中点、眼距（相对于画面宽度）。不保存人脸图像或身份信息。 */
internal data class EyePair(val x: Float, val y: Float, val spacing: Float, val confidence: Float)

/** 用眼距估计头部范围，供人像推荐和背景跟踪遮罩使用。 */
data class PortraitTarget(
    val count: Int,
    val eyesX: Float,
    val eyesY: Float,
    val heads: CropRect,
    /** 已可靠检测的四肢与头部的并集，归一化到预览。 */
    val body: CropRect? = null
) {

    fun consistentWith(other: PortraitTarget, maxMove: Float): Boolean =
        count == other.count && hypot(eyesX - other.eyesX, eyesY - other.eyesY) <= maxMove &&
            abs(heads.width - other.heads.width) <= max(0.035f, heads.width * 0.25f) &&
            abs(heads.height - other.heads.height) <= max(0.035f, heads.height * 0.25f)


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
