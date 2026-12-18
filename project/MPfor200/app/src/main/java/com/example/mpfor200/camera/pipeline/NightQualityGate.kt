package com.example.mpfor200.camera.pipeline

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * 10s 端云协同夜景成片质量门槛评估结果。
 *
 * 在相同像素坐标下比较「云端成片」与「同一线性素材生成的本地基线」，
 * 只有云端在可比亮度下确实降低暗部彩噪/低频色斑，且未引入偏色、高光截断、细节塌陷或鬼影时才采用云端版本。
 */
data class NightQualityVerdict(
    val adoptCloud: Boolean,
    val reason: String,
    val lumaRatio: Float = 1f,
    val localChromaNoise: Float = 0f,
    val cloudChromaNoise: Float = 0f,
    val localBlotchNoise: Float = 0f,
    val cloudBlotchNoise: Float = 0f,
    val chromaReductionRatio: Float = 0f,
    val detailRatio: Float = 1f,
    val neutralCastDelta: Float = 0f,
    val highlightClipDelta: Float = 0f
)

object NightQualityGate {

    /**
     * 纯 Kotlin 质量评估（传入相同尺寸 `w × h` 的 ARGB 缩略像素，建议长边 240~360px，耗时 < 15ms）。
     */
    fun evaluate(
        localPixels: IntArray,
        cloudPixels: IntArray,
        width: Int,
        height: Int
    ): NightQualityVerdict {
        val n = width * height
        if (width < 32 || height < 32 || localPixels.size < n || cloudPixels.size < n) {
            return NightQualityVerdict(false, "invalid_dimensions")
        }

        val locY = FloatArray(n)
        val cldY = FloatArray(n)
        val locCb = FloatArray(n)
        val locCr = FloatArray(n)
        val cldCb = FloatArray(n)
        val cldCr = FloatArray(n)

        var sumLocY = 0.0
        var sumCldY = 0.0
        var locClip = 0
        var cldClip = 0
        var neutralCount = 0
        var locCastSum = 0.0
        var cldCastSum = 0.0
        var structDiffSum = 0.0
        var structCount = 0

        for (i in 0 until n) {
            val lp = localPixels[i]
            val lr = ((lp shr 16) and 0xFF).toFloat()
            val lg = ((lp shr 8) and 0xFF).toFloat()
            val lb = (lp and 0xFF).toFloat()

            val cp = cloudPixels[i]
            val cr = ((cp shr 16) and 0xFF).toFloat()
            val cg = ((cp shr 8) and 0xFF).toFloat()
            val cb = (cp and 0xFF).toFloat()

            val ly = 0.299f * lr + 0.587f * lg + 0.114f * lb
            val cy = 0.299f * cr + 0.587f * cg + 0.114f * cb
            locY[i] = ly
            cldY[i] = cy
            locCb[i] = -0.168736f * lr - 0.331264f * lg + 0.5f * lb
            locCr[i] = 0.5f * lr - 0.418688f * lg - 0.081312f * lb
            cldCb[i] = -0.168736f * cr - 0.331264f * cg + 0.5f * cb
            cldCr[i] = 0.5f * cr - 0.418688f * cg - 0.081312f * cb

            sumLocY += ly
            sumCldY += cy
            if (ly >= 250f) locClip++
            if (cy >= 250f) cldClip++

            // 中性区域（本地饱和度低且非死黑/死白）检查色偏
            val lSat = max(lr, max(lg, lb)) - minOf(lr, minOf(lg, lb))
            if (ly in 28f..215f && lSat < 14f) {
                locCastSum += max(abs(lr - lg), max(abs(lg - lb), abs(lr - lb)))
                cldCastSum += max(abs(cr - cg), max(abs(cg - cb), abs(cr - cb)))
                neutralCount++
            }
            if (ly in 24f..225f) {
                structCount++
            }
        }

        val meanLocY = (sumLocY / n).toFloat().coerceAtLeast(1f)
        val meanCldY = (sumCldY / n).toFloat().coerceAtLeast(1f)
        val lumaRatio = meanCldY / meanLocY

        // 1) 可比亮度检查：云图不能靠把暗部压黑来"减少噪点"，也不能过曝漂白
        if (lumaRatio < 0.78f) {
            return NightQualityVerdict(false, "cloud_too_dark", lumaRatio = lumaRatio)
        }
        if (lumaRatio > 1.42f) {
            return NightQualityVerdict(false, "cloud_overbright", lumaRatio = lumaRatio)
        }

        // 2) 高光截断检查
        val highlightClipDelta = (cldClip - locClip).toFloat() / n.toFloat()
        if (highlightClipDelta > 0.035f) {
            return NightQualityVerdict(
                false, "highlight_clip_regression",
                lumaRatio = lumaRatio, highlightClipDelta = highlightClipDelta
            )
        }

        // 3) 中性灰区色偏检查
        val neutralCastDelta = if (neutralCount >= 32) {
            ((cldCastSum - locCastSum) / neutralCount).toFloat()
        } else 0f
        if (neutralCastDelta > 12f) {
            return NightQualityVerdict(
                false, "neutral_color_cast",
                lumaRatio = lumaRatio, neutralCastDelta = neutralCastDelta
            )
        }

        // 4) 平坦暗区高频色度噪声 + 中亮区纹理细节 + 归一化结构一致性（防鬼影/错位）
        var darkFlatCount = 0
        var locCbSum = 0.0; var locCbSq = 0.0
        var locCrSum = 0.0; var locCrSq = 0.0
        var cldCbSum = 0.0; var cldCbSq = 0.0
        var cldCrSum = 0.0; var cldCrSq = 0.0

        var locDetailSum = 0.0
        var cldDetailSum = 0.0
        var detailCount = 0

        for (y in 1 until height - 1) {
            val row = y * width
            for (x in 1 until width - 1) {
                val i = row + x
                val ly = locY[i]
                val grad = abs(locY[i + 1] - locY[i - 1]) + abs(locY[i + width] - locY[i - width])

                // 归一化结构差异（检测大面积错位/重影）
                if (ly in 24f..225f) {
                    val normDiff = abs((cldY[i] / meanCldY) - (ly / meanLocY))
                    structDiffSum += normDiff
                }

                // 中亮区/真实结构边缘细节锐度（排除平坦暗区噪声，避免把去噪误判为细节丢失）
                if ((ly in 92f..235f) || (ly in 55f..235f && grad >= 28f)) {
                    val lapL = abs(4f * ly - locY[i - 1] - locY[i + 1] - locY[i - width] - locY[i + width])
                    val lapC = abs(4f * cldY[i] - cldY[i - 1] - cldY[i + 1] - cldY[i - width] - cldY[i + width])
                    locDetailSum += lapL
                    cldDetailSum += lapC
                    detailCount++
                }

                // 平坦暗区（亮度 < 92 且局部梯度低）统计色度波动
                if (ly < 92f && grad < 22f) {
                    val lcb = locCb[i]; val lcr = locCr[i]
                    val ccb = cldCb[i]; val ccr = cldCr[i]
                    locCbSum += lcb; locCbSq += lcb * lcb
                    locCrSum += lcr; locCrSq += lcr * lcr
                    cldCbSum += ccb; cldCbSq += ccb * ccb
                    cldCrSum += ccr; cldCrSq += ccr * ccr
                    darkFlatCount++
                }
            }
        }

        val meanStructDiff = if (structCount > 0) (structDiffSum / structCount).toFloat() else 0f
        if (meanStructDiff > 0.35f) {
            return NightQualityVerdict(false, "structural_mismatch", lumaRatio = lumaRatio)
        }

        val detailRatio = if (detailCount >= 64 && locDetailSum > 1e-3) {
            (cldDetailSum / locDetailSum).toFloat()
        } else 1f
        if (detailRatio < 0.72f) {
            return NightQualityVerdict(
                false, "detail_loss",
                lumaRatio = lumaRatio, detailRatio = detailRatio
            )
        }

        // 5) 4× 下采样平坦暗区低频色斑统计
        val bw = (width / 4).coerceAtLeast(4)
        val bh = (height / 4).coerceAtLeast(4)
        var lfDarkCount = 0
        var lLfCbSum = 0.0; var lLfCbSq = 0.0; var lLfCrSum = 0.0; var lLfCrSq = 0.0
        var cLfCbSum = 0.0; var cLfCbSq = 0.0; var cLfCrSum = 0.0; var cLfCrSq = 0.0
        for (by in 0 until bh) {
            for (bx in 0 until bw) {
                var sy = 0f; var lcb = 0f; var lcr = 0f; var ccb = 0f; var ccr = 0f
                var cnt = 0
                for (dy in 0 until 4) {
                    val py = by * 4 + dy
                    if (py >= height) break
                    val row = py * width
                    for (dx in 0 until 4) {
                        val px = bx * 4 + dx
                        if (px >= width) break
                        val idx = row + px
                        sy += locY[idx]
                        lcb += locCb[idx]; lcr += locCr[idx]
                        ccb += cldCb[idx]; ccr += cldCr[idx]
                        cnt++
                    }
                }
                if (cnt > 0 && (sy / cnt) < 92f) {
                    val mlcb = lcb / cnt; val mlcr = lcr / cnt
                    val mccb = ccb / cnt; val mccr = ccr / cnt
                    lLfCbSum += mlcb; lLfCbSq += mlcb * mlcb
                    lLfCrSum += mlcr; lLfCrSq += mlcr * mlcr
                    cLfCbSum += mccb; cLfCbSq += mccb * mccb
                    cLfCrSum += mccr; cLfCrSq += mccr * mccr
                    lfDarkCount++
                }
            }
        }

        val locHfChroma = if (darkFlatCount >= 32) {
            combinedStd(locCbSum, locCbSq, locCrSum, locCrSq, darkFlatCount)
        } else 0f
        val cldHfChroma = if (darkFlatCount >= 32) {
            combinedStd(cldCbSum, cldCbSq, cldCrSum, cldCrSq, darkFlatCount)
        } else 0f

        val locLfBlotch = if (lfDarkCount >= 8) {
            combinedStd(lLfCbSum, lLfCbSq, lLfCrSum, lLfCrSq, lfDarkCount)
        } else locHfChroma
        val cldLfBlotch = if (lfDarkCount >= 8) {
            combinedStd(cLfCbSum, cLfCbSq, cLfCrSum, cLfCrSq, lfDarkCount)
        } else cldHfChroma

        // 亮度归一化后的色度噪声比，避免略微不同的亮度缩放扭曲评价
        val normCldHf = cldHfChroma / lumaRatio.coerceIn(0.85f, 1.20f)
        val normCldLf = cldLfBlotch / lumaRatio.coerceIn(0.85f, 1.20f)

        val hfRed = if (locHfChroma > 1.2f) (locHfChroma - normCldHf) / locHfChroma else 0f
        val lfRed = if (locLfBlotch > 0.8f) (locLfBlotch - normCldLf) / locLfBlotch else 0f
        val combinedRed = 0.6f * hfRed + 0.4f * lfRed

        // 若本地暗部本来几乎无噪（< 1.5），只要云端没有劣化即可采用；否则要求云端确实带来 >= 10% 的色度降噪收益（首轮目标 ~15%）
        val adopt = when {
            darkFlatCount < 32 -> detailRatio >= 0.85f && neutralCastDelta <= 8f
            locHfChroma < 1.5f -> normCldHf <= locHfChroma + 0.6f && detailRatio >= 0.85f
            else -> combinedRed >= 0.10f && normCldHf <= locHfChroma * 0.94f && normCldLf <= locLfBlotch * 1.02f
        }

        val reason = if (adopt) "passed" else "insufficient_chroma_gain"
        return NightQualityVerdict(
            adoptCloud = adopt,
            reason = reason,
            lumaRatio = lumaRatio,
            localChromaNoise = locHfChroma,
            cloudChromaNoise = cldHfChroma,
            localBlotchNoise = locLfBlotch,
            cloudBlotchNoise = cldLfBlotch,
            chromaReductionRatio = combinedRed,
            detailRatio = detailRatio,
            neutralCastDelta = neutralCastDelta,
            highlightClipDelta = highlightClipDelta
        )
    }

    private fun combinedStd(s1: Double, sq1: Double, s2: Double, sq2: Double, count: Int): Float {
        val m1 = s1 / count
        val m2 = s2 / count
        val v1 = (sq1 / count - m1 * m1).coerceAtLeast(0.0)
        val v2 = (sq2 / count - m2 * m2).coerceAtLeast(0.0)
        return sqrt(v1 + v2).toFloat()
    }
}
