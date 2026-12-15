package com.example.mpfor200.imaging

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * 像素级色调算子集合。
 *
 * 全部是纯函数 / 原地操作 IntArray，不依赖 Bitmap，方便单元测试。
 * 这是"真锐化 / 真暗角 / 真局部对比度"的实现，替代原来的
 * "拿一个看起来像锐化的 ColorMatrix 冒充 USM"。
 */
object ToneOps {

    // ==================== 曝光 / 色阶 ====================

    /**
     * 自动色阶：把 [p2, p98] 拉伸到 [0, 1]，并叠加确定性三角概率分布（TPDF）微抖动。
     *
     * 为什么加三角抖动：8-bit 图像做较大幅度色阶拉伸时，平滑天空/渐变区容易出现
     * 肉眼可见的色阶断层（banding）；±0.5 LSB 确定性三角抖动可平滑量化阶梯，且可完全复现。
     */
    fun autoLevels(pixels: IntArray, p2: Float, p98: Float, strength: Float = 1f) {
        val lo = (p2 * 255f).coerceIn(0f, 254f)
        val hi = (p98 * 255f).coerceIn(lo + 1f, 255f)
        val range = hi - lo
        if (range < 8f || strength <= 0f) return
        val s = strength.coerceIn(0f, 1f)
        val lut = FloatArray(256)
        for (v in 0 until 256) {
            val stretched = ((v - lo) / range * 255f).coerceIn(0f, 255f)
            lut[v] = (v + (stretched - v) * s).coerceIn(0f, 255f)
        }
        applyLutDithered(pixels, lut)
    }

    /** 灰度世界白平衡：按通道均值把偏色的图拉回来 */
    fun whiteBalance(
        pixels: IntArray,
        gainR: Float,
        gainG: Float,
        gainB: Float,
        strength: Float = 1f
    ) {
        if (strength <= 0f) return
        val s = strength.coerceIn(0f, 1f)
        val lr = IntArray(256)
        val lg = IntArray(256)
        val lb = IntArray(256)
        for (v in 0 until 256) {
            lr[v] = (v * (1f + (gainR - 1f) * s)).toInt().coerceIn(0, 255)
            lg[v] = (v * (1f + (gainG - 1f) * s)).toInt().coerceIn(0, 255)
            lb[v] = (v * (1f + (gainB - 1f) * s)).toInt().coerceIn(0, 255)
        }
        for (i in pixels.indices) {
            val p = pixels[i]
            val a = p ushr 24
            val r = lr[(p shr 16) and 0xFF]
            val g = lg[(p shr 8) and 0xFF]
            val b = lb[p and 0xFF]
            pixels[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
        }
    }

    /** 亮度增益 + gamma。gamma < 1 提亮暗部，> 1 压暗 */
    fun adjustExposure(pixels: IntArray, gamma: Float, brightness: Float = 1f) {
        val g = gamma.coerceIn(0.35f, 2.6f)
        val b = brightness.coerceIn(0.5f, 1.8f)
        val lut = IntArray(256)
        for (v in 0 until 256) {
            val norm = v / 255f
            val out = (norm.pow(g) * b * 255f).coerceIn(0f, 255f)
            lut[v] = out.toInt()
        }
        applyLut(pixels, lut)
    }

    /** S 形对比度曲线（比线性乘系数更自然，高光/暗部不会被削爆） */
    fun contrastCurve(pixels: IntArray, amount: Float, strength: Float = 1f) {
        val a = amount.coerceIn(-1f, 1.5f) * strength.coerceIn(0f, 1f)
        if (abs(a) < 0.001f) return
        val lut = IntArray(256)
        for (v in 0 until 256) {
            val x = v / 255f
            // 以 0.5 为中心的 S 曲线：sigmoid 近似
            val y = if (a >= 0f) {
                val k = 1f + a * 3f
                (1f / (1f + exp(-k * (x - 0.5f) * 4f)) - 0.5f) /
                        (1f / (1f + exp(-k * 2f)) - 0.5f) * 0.5f + 0.5f
            } else {
                0.5f + (x - 0.5f) * (1f + a)
            }
            lut[v] = (y * 255f).toInt().coerceIn(0, 255)
        }
        applyLut(pixels, lut)
    }

    /** 饱和度，0 = 灰度，1 = 原样，>1 增强 */
    fun saturation(pixels: IntArray, factor: Float) {
        val f = factor.coerceIn(0f, 2.5f)
        for (i in pixels.indices) {
            val p = pixels[i]
            val a = p ushr 24
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            val gray = (0.299f * r + 0.587f * g + 0.114f * b)
            val nr = (gray + (r - gray) * f).toInt().coerceIn(0, 255)
            val ng = (gray + (g - gray) * f).toInt().coerceIn(0, 255)
            val nb = (gray + (b - gray) * f).toInt().coerceIn(0, 255)
            pixels[i] = (a shl 24) or (nr shl 16) or (ng shl 8) or nb
        }
    }

    // ==================== 局部对比度 CLAHE ====================

    /**
     * CLAHE（限制对比度的自适应直方图均衡），作用在亮度通道上。
     *
     * 分块统计直方图 → 按 clipLimit 裁剪并重新分配 → 每块算 CDF → 双线性插值。
     * 效果：逆光、室内外同框这类大光比场景，暗部细节被拉出来的同时不会产生
     * 全局均衡那种"发灰"的问题。
     */
    fun clahe(
        pixels: IntArray,
        width: Int,
        height: Int,
        tiles: Int = 8,
        clipLimit: Float = 2.2f,
        strength: Float = 0.6f
    ) {
        val s = strength.coerceIn(0f, 1f)
        if (s <= 0f || width < 16 || height < 16) return

        val tileW = (width + tiles - 1) / tiles
        val tileH = (height + tiles - 1) / tiles
        val histSize = 256
        val hists = IntArray(tiles * tiles * histSize)

        // 1) 分块直方图
        for (i in pixels.indices) {
            val x = i % width
            val y = i / width
            val tx = (x / tileW).coerceAtMost(tiles - 1)
            val ty = (y / tileH).coerceAtMost(tiles - 1)
            val luma = lumaOf(pixels[i]).toInt().coerceIn(0, 255)
            hists[(ty * tiles + tx) * histSize + luma]++
        }

        // 2) 裁剪 + 再分配
        val tilePixels = tileW * tileH
        val clip = max(1, (clipLimit * tilePixels / histSize).toInt())
        val luts = ByteArray(tiles * tiles * histSize)
        for (t in 0 until tiles * tiles) {
            val base = t * histSize
            var excess = 0
            for (v in 0 until histSize) {
                val c = hists[base + v]
                if (c > clip) {
                    excess += c - clip
                    hists[base + v] = clip
                }
            }
            val perBin = excess / histSize
            val remainder = excess - perBin * histSize
            for (v in 0 until histSize) {
                hists[base + v] += perBin + if (v < remainder) 1 else 0
            }
            // 3) CDF -> LUT
            var acc = 0
            for (v in 0 until histSize) {
                acc += hists[base + v]
                val normalized = (acc.toFloat() / tilePixels * 255f).coerceIn(0f, 255f)
                luts[base + v] = normalized.toInt().toByte()
            }
        }

        // 4) 双线性插值应用
        for (i in pixels.indices) {
            val x = i % width
            val y = i / width
            val p = pixels[i]
            val luma = lumaOf(p)
            val lv = luma.toInt().coerceIn(0, 255)

            val fx = x.toFloat() / tileW - 0.5f
            val fy = y.toFloat() / tileH - 0.5f
            val x0 = floorToInt(fx)
            val y0 = floorToInt(fy)
            val wx = fx - x0
            val wy = fy - y0

            val tx0 = x0.coerceIn(0, tiles - 1)
            val tx1 = (x0 + 1).coerceIn(0, tiles - 1)
            val ty0 = y0.coerceIn(0, tiles - 1)
            val ty1 = (y0 + 1).coerceIn(0, tiles - 1)

            val l00 = luts[(ty0 * tiles + tx0) * histSize + lv].toInt() and 0xFF
            val l10 = luts[(ty0 * tiles + tx1) * histSize + lv].toInt() and 0xFF
            val l01 = luts[(ty1 * tiles + tx0) * histSize + lv].toInt() and 0xFF
            val l11 = luts[(ty1 * tiles + tx1) * histSize + lv].toInt() and 0xFF

            val top = l00 + (l10 - l00) * wx
            val bottom = l01 + (l11 - l01) * wx
            val target = top + (bottom - top) * wy

            val blended = luma + (target - luma) * s
            val ratio = if (luma < 1f) 1f else blended / luma
            pixels[i] = scaleRgb(p, ratio)
        }
    }

    // ==================== 锐化 / 降噪 ====================

    /**
     * USM（Unsharp Mask）：原图 - 高斯模糊，把差值按 amount 加回去。
     * 这才是真正的锐化，而不是"乘一个 1.05 的矩阵"。
     */
    fun unsharpMask(
        pixels: IntArray,
        width: Int,
        height: Int,
        radius: Int = 2,
        amount: Float = 0.8f,
        threshold: Float = 0.01f
    ) {
        if (width < 3 || height < 3 || amount <= 0f) return
        val r = radius.coerceIn(1, 8)

        // 先取亮度平面，模糊它，再按比例回写到 RGB —— 比三通道各模糊一次快 3 倍
        val luma = FloatArray(pixels.size)
        for (i in pixels.indices) luma[i] = lumaOf(pixels[i])
        val blurred = boxBlur(boxBlur(luma, width, height, r), width, height, r)

        val thr = threshold * 255f
        for (i in pixels.indices) {
            val diff = luma[i] - blurred[i]
            if (abs(diff) < thr) continue
            val base = luma[i]
            if (base < 1f) continue
            val target = base + diff * amount
            pixels[i] = scaleRgb(pixels[i], target / base)
        }
    }

    /**
     * 真·自导向滤波（Guided Image Filter, He et al., ECCV 2010 / TPAMI 2013）。
     *
     * 对输入归一化平面 I ∈ [0, 1]，在半径 r 的局部窗口内拟合线性模型 q = a·I + b：
     *   a = var(I) / (var(I) + eps)
     *   b = (1 - a) · mean(I)
     *   q = mean(a) · I + mean(b)
     *
     * 平坦噪点区 var(I) ≪ eps → a ≈ 0，输出平滑均值；强边缘区 var(I) ≫ eps → a ≈ 1，边缘无光晕保持。
     * 借助可分离滑动窗口均值，时间复杂度 O(w·h) 与滤波半径无关。
     */
    fun guidedFilter(
        src: FloatArray,
        width: Int,
        height: Int,
        radius: Int,
        eps: Float
    ): FloatArray {
        if (src.isEmpty() || width < 3 || height < 3 || radius <= 0) return src.copyOf()
        val n = src.size
        val meanI = boxBlur(src, width, height, radius)
        val ii = FloatArray(n) { i -> src[i] * src[i] }
        val meanII = boxBlur(ii, width, height, radius)

        val a = FloatArray(n)
        val b = FloatArray(n)
        val safeEps = eps.coerceAtLeast(1e-6f)
        for (i in 0 until n) {
            val varI = (meanII[i] - meanI[i] * meanI[i]).coerceAtLeast(0f)
            val ai = varI / (varI + safeEps)
            a[i] = ai
            b[i] = meanI[i] - ai * meanI[i]
        }

        val meanA = boxBlur(a, width, height, radius)
        val meanB = boxBlur(b, width, height, radius)
        return FloatArray(n) { i -> (meanA[i] * src[i] + meanB[i]).coerceIn(0f, 1f) }
    }

    /**
     * 基于 O(N) 自导向滤波的保边降噪（作用在亮度平面并等比回写 RGB）。
     * level: 1 轻（r=2, ε=0.0025）/ 2 中（r=3, ε=0.0075）/ 3 强（r=4, ε=0.018）
     */
    fun denoise(pixels: IntArray, width: Int, height: Int, level: Int) {
        val (radius, eps) = when (level.coerceIn(0, 3)) {
            0 -> return
            1 -> 2 to 0.0025f
            2 -> 3 to 0.0075f
            else -> 4 to 0.0180f
        }
        val lumaNorm = FloatArray(pixels.size) { i -> (lumaOf(pixels[i]) / 255f).coerceIn(0f, 1f) }
        val filtered = guidedFilter(lumaNorm, width, height, radius, eps)

        for (i in pixels.indices) {
            val base = lumaNorm[i]
            val target = filtered[i]
            if (base < 0.004f) {
                // 极暗区直接按亮度增量微调，避免除零放大底噪
                val delta = ((target - base) * 255f).toInt()
                if (delta != 0) {
                    val p = pixels[i]
                    val a = p ushr 24
                    val r = (((p shr 16) and 0xFF) + delta).coerceIn(0, 255)
                    val g = (((p shr 8) and 0xFF) + delta).coerceIn(0, 255)
                    val b = ((p and 0xFF) + delta).coerceIn(0, 255)
                    pixels[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
                }
            } else {
                val ratio = (target / base).coerceIn(0.4f, 1.8f)
                pixels[i] = scaleRgb(pixels[i], ratio)
            }
        }
    }

    // ==================== 氛围 ====================

    /** 真暗角：径向衰减，而不是"整体乘 0.9" */
    fun vignette(
        pixels: IntArray,
        width: Int,
        height: Int,
        strength: Float = 0.35f,
        innerRatio: Float = 0.55f
    ) {
        val s = strength.coerceIn(0f, 1f)
        if (s <= 0f) return
        val cx = width / 2f
        val cy = height / 2f
        val maxR = sqrt(cx * cx + cy * cy)
        val inner = maxR * innerRatio.coerceIn(0.2f, 0.95f)

        for (y in 0 until height) {
            for (x in 0 until width) {
                val dx = x - cx
                val dy = y - cy
                val d = sqrt(dx * dx + dy * dy)
                if (d <= inner) continue
                val t = ((d - inner) / (maxR - inner)).coerceIn(0f, 1f)
                // 平滑衰减
                val factor = 1f - s * (t * t)
                val i = y * width + x
                pixels[i] = scaleRgb(pixels[i], factor)
            }
        }
    }

    /** 确定性胶片颗粒：固定种子 → 同一张图两次导出结果一致（可复现） */
    fun grain(pixels: IntArray, amount: Int, seed: Long = 20261101L) {
        if (amount <= 0) return
        var state = seed
        for (i in pixels.indices) {
            state = state * 6364136223846793005L + 1442695040888963407L
            val rnd = ((state ushr 33).toInt() and 0xFFFF) - 32768
            val noise = (rnd / 32768f * amount).toInt()
            if (noise == 0) continue
            val p = pixels[i]
            val a = p ushr 24
            val r = (((p shr 16) and 0xFF) + noise).coerceIn(0, 255)
            val g = (((p shr 8) and 0xFF) + noise).coerceIn(0, 255)
            val b = ((p and 0xFF) + noise).coerceIn(0, 255)
            pixels[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
        }
    }

    /** 亮度直方图（0..255 计数），用于 UI 上画直方图对比 */
    fun histogram(pixels: IntArray): IntArray {
        val hist = IntArray(256)
        for (p in pixels) hist[lumaOf(p).toInt().coerceIn(0, 255)]++
        return hist
    }

    // ==================== 内部工具 ====================

    fun lumaOf(pixel: Int): Float {
        val r = (pixel shr 16) and 0xFF
        val g = (pixel shr 8) and 0xFF
        val b = pixel and 0xFF
        return 0.299f * r + 0.587f * g + 0.114f * b
    }

    private fun applyLut(pixels: IntArray, lut: IntArray) {
        for (i in pixels.indices) {
            val p = pixels[i]
            val a = p ushr 24
            val r = lut[(p shr 16) and 0xFF]
            val g = lut[(p shr 8) and 0xFF]
            val b = lut[p and 0xFF]
            pixels[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
        }
    }

    /** 确定性三角分布抖动 LUT 映射（±0.5 LSB），消除大拉伸下的 8-bit 渐变色带。 */
    private fun applyLutDithered(pixels: IntArray, lut: FloatArray) {
        for (i in pixels.indices) {
            val p = pixels[i]
            val a = p ushr 24
            var h = (i + 1) * 0x9E3779B9.toInt()
            h = (h xor (h ushr 16)) * 0x85EBCA6B.toInt()
            val u1 = ((h and 0xFF) / 255f)
            val u2 = (((h ushr 8) and 0xFF) / 255f)
            val dither = (u1 - u2) * 0.5f // TPDF ∈ [-0.5, +0.5]
            val r = (lut[(p shr 16) and 0xFF] + dither + 0.5f).toInt().coerceIn(0, 255)
            val g = (lut[(p shr 8) and 0xFF] + dither + 0.5f).toInt().coerceIn(0, 255)
            val b = (lut[p and 0xFF] + dither + 0.5f).toInt().coerceIn(0, 255)
            pixels[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
        }
    }

    private fun scaleRgb(pixel: Int, ratio: Float): Int {
        val a = pixel ushr 24
        val r = (((pixel shr 16) and 0xFF) * ratio).toInt().coerceIn(0, 255)
        val g = (((pixel shr 8) and 0xFF) * ratio).toInt().coerceIn(0, 255)
        val b = ((pixel and 0xFF) * ratio).toInt().coerceIn(0, 255)
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    /**
     * 可分离方框模糊（滑动窗口，O(w·h) 与半径无关），两遍近似高斯。
     * 用滑动窗口而不是逐个邻居累加，是为了让 2K 图上的 USM 从 1~2 秒降到几十毫秒。
     */
    private fun boxBlur(src: FloatArray, w: Int, h: Int, radius: Int): FloatArray {
        if (radius <= 0) return src.copyOf()
        val r = radius.coerceAtMost(max(1, min(w, h) / 2))
        val win = 2 * r + 1
        val inv = 1f / win
        val tmp = FloatArray(src.size)
        val out = FloatArray(src.size)

        // 水平
        for (y in 0 until h) {
            val row = y * w
            var sum = 0f
            for (k in -r..r) sum += src[row + k.coerceIn(0, w - 1)]
            for (x in 0 until w) {
                tmp[row + x] = sum * inv
                val add = (x + r + 1).coerceIn(0, w - 1)
                val sub = (x - r).coerceIn(0, w - 1)
                sum += src[row + add] - src[row + sub]
            }
        }
        // 垂直
        for (x in 0 until w) {
            var sum = 0f
            for (k in -r..r) sum += tmp[k.coerceIn(0, h - 1) * w + x]
            for (y in 0 until h) {
                out[y * w + x] = sum * inv
                val add = (y + r + 1).coerceIn(0, h - 1)
                val sub = (y - r).coerceIn(0, h - 1)
                sum += tmp[add * w + x] - tmp[sub * w + x]
            }
        }
        return out
    }

    private fun floorToInt(v: Float): Int {
        val i = v.toInt()
        return if (v < 0 && i.toFloat() != v) i - 1 else i
    }
}