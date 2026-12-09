package com.example.mpfor200.imaging

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * 图像质量客观评价。
 *
 * 这是论文"实验与分析"章节的数据来源：每张图处理前后都记录
 * PSNR / SSIM / 清晰度 / 噪声，Agent 时间线也能直接展示。
 *
 * ⚠️ 注意口径：
 *   PSNR / SSIM 需要**同一场景的参考图**才有意义（例如原图 vs 压缩后的图）。
 *   对"调色类"处理，PSNR 会很低 —— 那是正常的，不代表画质差。
 *   真正适合调色评估的是 sharpness / noise / qualityScore 的变化。
 */
object ImageQuality {

    /** 峰值信噪比，单位 dB；两图完全相同时返回 100（避免 log(0) = ∞） */
    fun psnr(a: Bitmap, b: Bitmap): Double {
        require(a.width == b.width && a.height == b.height) { "PSNR 要求两张图尺寸一致" }
        val pa = IntArray(a.width * a.height)
        val pb = IntArray(b.width * b.height)
        a.getPixels(pa, 0, a.width, 0, 0, a.width, a.height)
        b.getPixels(pb, 0, b.width, 0, 0, b.width, b.height)
        return psnr(pa, pb)
    }

    fun psnr(a: IntArray, b: IntArray): Double {
        require(a.size == b.size) { "PSNR 要求像素数一致" }
        var mse = 0.0
        for (i in a.indices) {
            val pa = a[i]
            val pb = b[i]
            val dr = ((pa shr 16) and 0xFF) - ((pb shr 16) and 0xFF)
            val dg = ((pa shr 8) and 0xFF) - ((pb shr 8) and 0xFF)
            val db = (pa and 0xFF) - (pb and 0xFF)
            mse += (dr * dr + dg * dg + db * db).toDouble() / 3.0
        }
        mse /= a.size
        if (mse <= 1e-10) return 100.0
        return 10.0 * log10(255.0 * 255.0 / mse)
    }

    /**
     * SSIM（8×8 分块平均）。
     * 标准 SSIM 使用 11×11 高斯窗；这里用 8×8 非重叠块近似，
     * 计算量小一个数量级，趋势与标准实现一致，论文中需注明口径。
     */
    fun ssim(a: Bitmap, b: Bitmap, blockSize: Int = 8): Double {
        require(a.width == b.width && a.height == b.height) { "SSIM 要求两张图尺寸一致" }
        val w = a.width
        val h = a.height
        val la = lumaArray(a)
        val lb = lumaArray(b)
        return ssim(la, lb, w, h, blockSize)
    }

    fun ssim(la: FloatArray, lb: FloatArray, w: Int, h: Int, blockSize: Int = 8): Double {
        val c1 = (0.01 * 255).let { it * it }
        val c2 = (0.03 * 255).let { it * it }
        var total = 0.0
        var blocks = 0
        var by = 0
        while (by < h) {
            var bx = 0
            while (bx < w) {
                val x1 = (bx + blockSize).coerceAtMost(w)
                val y1 = (by + blockSize).coerceAtMost(h)
                var sa = 0.0
                var sb = 0.0
                var saa = 0.0
                var sbb = 0.0
                var sab = 0.0
                var n = 0
                for (y in by until y1) {
                    val row = y * w
                    for (x in bx until x1) {
                        val va = la[row + x].toDouble()
                        val vb = lb[row + x].toDouble()
                        sa += va
                        sb += vb
                        saa += va * va
                        sbb += vb * vb
                        sab += va * vb
                        n++
                    }
                }
                if (n > 0) {
                    val ma = sa / n
                    val mb = sb / n
                    val va = saa / n - ma * ma
                    val vb = sbb / n - mb * mb
                    val cov = sab / n - ma * mb
                    val numerator = (2 * ma * mb + c1) * (2 * cov + c2)
                    val denominator = (ma * ma + mb * mb + c1) * (va + vb + c2)
                    total += if (abs(denominator) < 1e-12) 1.0 else numerator / denominator
                    blocks++
                }
                bx += blockSize
            }
            by += blockSize
        }
        return if (blocks == 0) 1.0 else (total / blocks).coerceIn(0.0, 1.0)
    }

    /** 提取亮度平面，供 SSIM / 分析复用 */
    fun lumaArray(bitmap: Bitmap): FloatArray {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val luma = FloatArray(w * h)
        for (i in pixels.indices) luma[i] = ToneOps.lumaOf(pixels[i])
        return luma
    }

    /** 处理前后的指标对比，直接喂给 Agent 时间线 / 论文表格 */
    data class Delta(
        val qualityBefore: Int,
        val qualityAfter: Int,
        val sharpnessBefore: Float,
        val sharpnessAfter: Float,
        val noiseBefore: Float,
        val noiseAfter: Float,
        val meanLumaBefore: Float,
        val meanLumaAfter: Float,
        val psnr: Double,
        val ssim: Double,
        /**
         * 两张图尺寸是否一致 —— 只有一致才谈得上保真类指标。
         * 超分/放大类步骤会改变尺寸，此时 PSNR/SSIM 在定义上就不适用，
         * 不能把"没有可比像素"当成"保真不合格"。
         * 不可比时 [psnr] / [ssim] 为 NaN。
         */
        val fidelityComparable: Boolean = true
    ) {
        val qualityGain: Int get() = qualityAfter - qualityBefore

        fun summary(): String {
            val sign = if (qualityGain >= 0) "+" else ""
            return "质量 $qualityBefore → $qualityAfter ($sign$qualityGain) · " +
                    "清晰度 ${sharpnessBefore.toInt()} → ${sharpnessAfter.toInt()} · " +
                    "噪声 ${"%.3f".format(noiseBefore)} → ${"%.3f".format(noiseAfter)}"
        }
    }

    fun compare(before: Bitmap, after: Bitmap, statsBefore: ImageStats, statsAfter: ImageStats): Delta {
        // 尺寸一致才做逐像素比较。超分/放大之后尺寸变了，
        // 这里给 NaN（"不适用"），而不是 0.0（"零分"）——后者会让保真口径必然判失败。
        val sameSize = before.width == after.width && before.height == after.height
        return Delta(
            qualityBefore = statsBefore.qualityScore,
            qualityAfter = statsAfter.qualityScore,
            sharpnessBefore = statsBefore.sharpness,
            sharpnessAfter = statsAfter.sharpness,
            noiseBefore = statsBefore.noise,
            noiseAfter = statsAfter.noise,
            meanLumaBefore = statsBefore.meanLuma,
            meanLumaAfter = statsAfter.meanLuma,
            psnr = if (sameSize) psnr(before, after) else Double.NaN,
            ssim = if (sameSize) ssim(before, after) else Double.NaN,
            fidelityComparable = sameSize
        )
    }

    /** 双线性缩放，作为超分对比实验的基线方法 */
    fun bilinear(src: Bitmap, dstW: Int, dstH: Int): Bitmap {
        val out = Bitmap.createScaledBitmap(src, dstW, dstH, true)
        return out
    }

    /** 双三次缩放，第二个基线 */
    fun bicubic(src: Bitmap, dstW: Int, dstH: Int): Bitmap {
        val w = src.width
        val h = src.height
        val srcPixels = IntArray(w * h)
        src.getPixels(srcPixels, 0, w, 0, 0, w, h)
        val dst = IntArray(dstW * dstH)
        val sx = w.toFloat() / dstW
        val sy = h.toFloat() / dstH

        for (y in 0 until dstH) {
            val fy = (y + 0.5f) * sy - 0.5f
            val y0 = kotlin.math.floor(fy).toInt()
            for (x in 0 until dstW) {
                val fx = (x + 0.5f) * sx - 0.5f
                val x0 = kotlin.math.floor(fx).toInt()
                var a = 0f; var r = 0f; var g = 0f; var b = 0f
                for (ky in 0..3) {
                    val wy = cubicWeight(fy - (y0 + ky), 1f)
                    val syi = (y0 + ky).coerceIn(0, h - 1)
                    for (kx in 0..3) {
                        val wx = cubicWeight(fx - (x0 + kx), 1f)
                        val sxi = (x0 + kx).coerceIn(0, w - 1)
                        val sp = srcPixels[syi * w + sxi]
                        val wt = wx * wy
                        a += ((sp ushr 24) and 0xFF) * wt
                        r += ((sp shr 16) and 0xFF) * wt
                        g += ((sp shr 8) and 0xFF) * wt
                        b += (sp and 0xFF) * wt
                    }
                }
                dst[y * dstW + x] = packBounded(a, r, g, b)
            }
        }
        val out = Bitmap.createBitmap(dstW, dstH, Bitmap.Config.ARGB_8888)
        out.setPixels(dst, 0, dstW, 0, 0, dstW, dstH)
        return out
    }

    private fun cubicWeight(t: Float, a: Float): Float {
        val x = if (t < 0) -t else t
        return when {
            x <= 1f -> (a + 2f) * x * x * x - (a + 3f) * x * x + 1f
            x < 2f -> a * x * x * x - 5f * a * x * x + 8f * a * x - 4f * a
            else -> 0f
        }
    }

    private fun packBounded(a: Float, r: Float, g: Float, b: Float): Int {
        fun clamp(v: Float) = v.toInt().coerceIn(0, 255)
        return (clamp(a) shl 24) or (clamp(r) shl 16) or (clamp(g) shl 8) or clamp(b)
    }

    /** 直方图与另一条分布之间的距离（0..1），用于"风格匹配到位了吗" */
    fun cdfDistance(pixelsA: IntArray, pixelsB: IntArray): Float {
        val ca = cdf(pixelsA)
        val cb = cdf(pixelsB)
        var sum = 0f
        for (i in 0 until 256) sum += abs(ca[i] - cb[i])
        return (sum / 256f).coerceIn(0f, 1f)
    }

    private fun cdf(pixels: IntArray): FloatArray {
        val hist = IntArray(256)
        for (p in pixels) hist[ToneOps.lumaOf(p).toInt().coerceIn(0, 255)]++
        val n = pixels.size.coerceAtLeast(1)
        val out = FloatArray(256)
        var acc = 0
        for (v in 0 until 256) {
            acc += hist[v]
            out[v] = acc.toFloat() / n
        }
        return out
    }

    /** 结构相似度的开方，方便某些论文表格用 */
    fun ssimPercent(a: Bitmap, b: Bitmap): Double = ssim(a, b) * 100.0

    // ==================== 评价口径：保真类 / 调色类 ====================

    /**
     * 处理目的不同，评价口径就不能一样。
     *
     * · [FIDELITY] 保真类：降噪、曝光校正、白平衡这类"尽量别改内容"的处理，
     *   要求结果与输入高度一致，所以看 PSNR / SSIM。
     * · [GRADING] 调色类：套滤镜、风格匹配这类"就是要把颜色改掉"的处理，
     *   PSNR 天然会掉，用它判优是在惩罚正确行为；这类要看综合质量分、
     *   清晰度/噪声的走向与影调是否到位。
     *
     * 论文里这一段必须写清楚，否则"处理后 PSNR 下降"会被误读成效果变差。
     */
    enum class EvalMode(val label: String) {
        FIDELITY("保真类"),
        GRADING("调色类")
    }

    /** 一次评价的结论：给 TimeLine / 论文表格直接用 */
    data class Verdict(
        val mode: EvalMode,
        val passed: Boolean,
        val title: String,
        val detail: String
    )

    /** 计划里只要出现"改颜色"的步骤，就按调色类口径评价 */
    fun modeOf(hasGradingStep: Boolean): EvalMode =
        if (hasGradingStep) EvalMode.GRADING else EvalMode.FIDELITY

    /**
     * 按口径给出结论。
     *
     * 保真类阈值取工程上常用的"视觉无损"档：PSNR ≥ 32dB、SSIM ≥ 0.92，
     * 且综合质量分不掉超过 2 分。
     * 调色类不看 PSNR，只看有没有实际收益：质量分提升、噪声下降或细节增强三者之一。
     */
    fun evaluate(delta: Delta, mode: EvalMode): Verdict {
        val gain = delta.qualityGain
        val sharpGain = delta.sharpnessAfter - delta.sharpnessBefore
        val noiseDrop = delta.noiseBefore - delta.noiseAfter
        return when (mode) {
            EvalMode.FIDELITY -> {
                val qualityOk = gain >= -2
                if (!delta.fidelityComparable) {
                    // 尺寸变了（超分 / 放大）：逐像素指标在定义上就不适用。
                    // 此时只按综合质量分判，绝不能把"没有可比像素"记成"保真不合格"。
                    Verdict(
                        mode = mode,
                        passed = qualityOk,
                        title = if (qualityOk) "保真通过（分辨率已变化）" else "保真指标不达标",
                        detail = if (qualityOk) {
                            "分辨率已变化，PSNR/SSIM 不适用；质量分 ${if (gain >= 0) "+" else ""}$gain"
                        } else {
                            "分辨率已变化，PSNR/SSIM 不适用；质量分下降 ${-gain}（阈值 2 分）"
                        }
                    )
                } else {
                    val psnrOk = delta.psnr >= 32.0
                    val ssimOk = delta.ssim >= 0.92
                    val passed = psnrOk && ssimOk && qualityOk
                    val misses = buildList {
                        if (!psnrOk) add("PSNR ${psnrText(delta.psnr)}dB < 32dB")
                        if (!ssimOk) add("SSIM ${"%.3f".format(delta.ssim)} < 0.92")
                        if (!qualityOk) add("质量分下降 ${-gain}")
                    }
                    Verdict(
                        mode = mode,
                        passed = passed,
                        title = if (passed) "保真通过" else "保真指标不达标",
                        detail = if (passed) {
                            "PSNR ${psnrText(delta.psnr)}dB · SSIM ${"%.3f".format(delta.ssim)} · " +
                                    "质量分 ${if (gain >= 0) "+" else ""}$gain"
                        } else {
                            misses.joinToString("；") + "。若处理本身包含风格化，请改用调色类口径评价。"
                        }
                    )
                }
            }

            EvalMode.GRADING -> {
                val passed = gain >= 2 || noiseDrop > 0.004f || sharpGain > 4f
                Verdict(
                    mode = mode,
                    passed = passed,
                    title = if (passed) "调色有效" else "调色收益不明显",
                    detail = "调色类不以 PSNR 判优（本次 ${psnrText(delta.psnr)}dB 仅作记录）：" +
                            "质量分 ${if (gain >= 0) "+" else ""}$gain · " +
                            "清晰度 ${sharpGain.toInt()} · " +
                            "噪声 ${"%.4f".format(noiseDrop)}↓"
                )
            }
        }
    }

    /** PSNR 不可比（NaN）时显示 "—"，避免界面出现 "NaN dB" */
    private fun psnrText(v: Double): String = if (v.isNaN()) "—" else "%.1f".format(v)

    @Suppress("unused")
    private fun sqrtSafe(v: Double): Double = if (v <= 0) 0.0 else sqrt(v)
}