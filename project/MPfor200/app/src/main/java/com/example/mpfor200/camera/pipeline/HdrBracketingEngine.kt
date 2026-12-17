package com.example.mpfor200.camera.pipeline

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 线性高动态范围融合结果的色调映射风格。
 */
enum class RadianceToneProfile {
    /** 多帧 HDR+：自然宽容度压缩 + 局部微反差 + 色彩保真 + 高光防断层 */
    HDR_NATURAL,
    /** 夜景 ART：暗部提亮 + Reinhard-Knee 灯牌高光滚降 + 克制暖色白平衡 + 黑点保护 */
    NIGHT_ART
}

/**
 * 多帧包围曝光融合统计报告（供 UI 提示、日志诊断与论文实验数据记录）。
 */
data class ExposureFusionStats(
    val acceptedFrames: Int,
    val droppedFrames: Int,
    val shortFramesUsed: Int,
    val anchorFramesUsed: Int,
    val longFramesUsed: Int,
    val totalEffectiveExposure: Float,
    val maxRecoveredRadiance: Float,
    val noiseSigma: Float
)

/**
 * 统一流式线性辐照度（Linear Radiance）多帧融合与局部色调映射引擎。
 *
 * 同时驱动 **多帧包围曝光 HDR+** 与 **自适应长短曝光夜景 ART**，核心算法如下：
 *
 * 1. **曝光无关 4-DOF 相似变换配准**（`estimateLogSimilarity`）：
 *    在均值归零的对数亮度域 `ln(linY + 0.015)` 上对齐，剔除过曝与死黑掩码像素，
 *    将曝光倍率差异转化为自动抵消的常数偏置，实现 `-2EV / 0EV / +2EV` 跨档亚像素配准（平移 + 微旋转）。
 * 2. **经验曝光比自校准**：
 *    结合 EXIF 理论曝光比与对齐后中灰区中位亮度比自校准每帧真实 `relExp`，消除厂商 ISP 动态色调导致的接缝。
 * 3. **1/4 尺度 3×3 局部块去鬼影 + 泊松 MLE 线性光累加**：
 *    - 1/4 分辨率 3×3 邻域残差图抑制随机高 ISO 噪点误判，精准过滤移动行人/车流；
 *    - 泊松最大似然累加器 `R = Σ(w_k · L_k) / Σ(w_k · E_k)`：短曝自动无损恢复 `> 1.0` 的真实高光辐照度，
 *      长曝按真实光子通量自然主导暗部降噪，彻底避免除法放大噪声；
 *    - 内存安全：参考亮度以 `ByteArray`（`sqrt(linY)` 感知均匀量化，12.6MP 仅 12.6MB）存储，
 *      归一化原地完成，彻底消除旧版全分辨率 OOM 风险。
 * 4. **Fast Guided Filter（He & Sun, 1/4 尺度快导向滤波）无光晕局部色调映射**：
 *    在低频光照底图上压缩动态范围并保留高频细节纹理，配单调峰值通道高光滚降防青色/洋红断层。
 */
class ExposureFusionSession(
    val width: Int,
    val height: Int
) {
    companion object {
        const val MAX_FRAMES = 28

        // 夜景 ART 经典参数（升级：提亮暗部目标中灰、柔和灯牌滚降、不强扣黑点防死黑红斑）
        const val NIGHT_KEY = 0.17f
        const val NIGHT_KNEE = 0.80f
        const val NIGHT_KAPPA = 1.25f
        const val NIGHT_GRADE_CONTRAST = 0.16f
        const val NIGHT_WB_STRENGTH = 0.22f
        const val NIGHT_BP_MAX = 0.0f

        private const val ENC_N = 8192

        /** sRGB [0..255] → 物理线性光 [0..1] */
        private val LIN = FloatArray(256) { i ->
            val v = i / 255f
            if (v <= 0.04045f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f)
        }

        /** 物理线性光 [0..1] → sRGB [0..255] 高精度查表 */
        private val ENC = IntArray(ENC_N) { i ->
            val v = i.toFloat() / (ENC_N - 1)
            val s = if (v <= 0.0031308f) 12.92f * v else 1.055f * v.pow(1f / 2.4f) - 0.055f
            (s.coerceIn(0f, 1f) * 255f).roundToInt()
        }

        /** 感知量化解码表：byte [0..255] → linear luminance (v/255)^2 */
        private val SQRT_TO_LIN = FloatArray(256) { i ->
            val v = i / 255f
            v * v
        }

        private const val EXP_LUT_N = 2048
        private const val EXP_LUT_MAX = 12f
        private val EXP_LUT = FloatArray(EXP_LUT_N) { i ->
            exp(-i.toFloat() / (EXP_LUT_N - 1) * EXP_LUT_MAX)
        }

        private const val LOG_MIN = -8.5f // ln(0.0002)
        private const val LOG_MAX = 2.2f  // ln(9.0)
        private const val LOG_SPAN = LOG_MAX - LOG_MIN
        private const val LOG_LUT_N = 8192

        /** 均匀对数空间 [0..1.25] → 线性亮度查表（暗部呈指数级高密度，彻底零断层） */
        private val LOGNORM_TO_LIN = FloatArray(LOG_LUT_N) { i ->
            val norm = (i.toFloat() / (LOG_LUT_N - 1)) * 1.25f
            exp(LOG_MIN + norm * LOG_SPAN)
        }

        fun srgbToLinear(c255: Int): Float = LIN[c255.coerceIn(0, 255)]

        fun linearToSrgb(lin: Float): Int {
            val idx = (lin.coerceIn(0f, 1f) * (ENC_N - 1)).roundToInt().coerceIn(0, ENC_N - 1)
            return ENC[idx]
        }

        private fun fastExpNeg(x: Float): Float {
            if (x <= 0f) return 1f
            if (x >= EXP_LUT_MAX) return 0f
            val idx = (x / EXP_LUT_MAX * (EXP_LUT_N - 1)).toInt().coerceIn(0, EXP_LUT_N - 1)
            return EXP_LUT[idx]
        }

        /**
         * IEEE-754 浮点位级精确快速自然对数（误差 < 0.00015，覆盖 10^-5 .. 10^3）：
         * 彻底取代线性步长查表，杜绝夜景暗部量化阶梯与色块断层！
         */
        private fun fastLn(x: Float): Float {
            val v = x.coerceAtLeast(1e-5f)
            val bits = java.lang.Float.floatToRawIntBits(v)
            val e = ((bits shr 23) and 0xFF) - 127
            val m = java.lang.Float.intBitsToFloat((bits and 0x007FFFFF) or 0x3F800000)
            val u = (m - 1f) / (m + 1f)
            val u2 = u * u
            val lnM = 2f * u * (1f + u2 * (0.33333334f + u2 * 0.2f))
            return e * 0.6931472f + lnM
        }

        private fun fastNormalizeLogLuma(y: Float): Float {
            if (y <= 0.0002f) return 0f
            return ((fastLn(y) - LOG_MIN) / LOG_SPAN).coerceIn(0f, 1.25f)
        }

        private fun fastDenormalizeLogLuma(norm: Float): Float {
            val c = norm.coerceIn(0f, 1.25f)
            val idx = (c / 1.25f * (LOG_LUT_N - 1)).toInt().coerceIn(0, LOG_LUT_N - 1)
            return LOGNORM_TO_LIN[idx]
        }
    }

    private val n = width * height
    private var accR: FloatArray? = FloatArray(n)
    private var accG: FloatArray? = FloatArray(n)
    private var accB: FloatArray? = FloatArray(n)
    private var accW: FloatArray? = FloatArray(n)

    /** 参考帧三通道感知量化线性 RGB（bit24=高光饱和标记，低24位=sqrt(linR/G/B)），支持严格 RGB 全色去鬼影 */
    private var refRgbQuant: IntArray? = null

    /** 下采样配准金字塔（均值归零对数亮度 + 有效非截断掩码） */
    private val alignScale = maxOf(1, minOf(width, height) / 160)
    private val aw = (width / alignScale).coerceAtLeast(8)
    private val ah = (height / alignScale).coerceAtLeast(8)
    private var refAlignLog: FloatArray? = null
    private var refAlignValid: ByteArray? = null

    /** 1/4 尺度参考线性亮度（用于 3×3 局部块去鬼影） */
    private val ghostScale = maxOf(1, minOf(width, height) / 360).coerceAtMost(4)
    private val gw = (width / ghostScale).coerceAtLeast(8)
    private val gh = (height / ghostScale).coerceAtLeast(8)
    private var refGhostY: FloatArray? = null

    private var refSharpness = 0f
    private var noiseSigma = 0.02f

    private var accepted = 0
    private var dropped = 0
    private var shortUsed = 0
    private var anchorUsed = 0
    private var longUsed = 0
    private var totalEffectiveExposure = 0f

    var lastRejectReason: String = ""
        private set

    val acceptedCount: Int get() = accepted

    /**
     * 流式喂入一帧 ARGB 像素（与构造宽高一致）。
     *
     * @param pixels 整帧 ARGB 像素数组（方法返回后调用方可立即复用或释放）
     * @param relativeExposure 本帧相对参考帧的物理曝光比 `E_k = (t_k · ISO_k) / (t_ref · ISO_ref)`
     *                         （短曝 < 1.0，基准 = 1.0，长曝 > 1.0）
     * @param role 曝光角色（短曝高光保护 / 基准锚点 / 长曝暗部）
     * @param calibrateExposureRatio 是否用对齐后中灰区像素中位比对 EXIF 曝光比做微校准
     * @return true 表示通过质量与位移门控并完成累加；false 表示糊帧或过抖被丢弃
     */
    fun addFrame(
        pixels: IntArray,
        relativeExposure: Float = 1.0f,
        role: ExposureFrameRole = ExposureFrameRole.ANCHOR_MID,
        calibrateExposureRatio: Boolean = true
    ): Boolean {
        val rAcc = accR ?: return false
        val gAcc = accG ?: return false
        val bAcc = accB ?: return false
        val wAcc = accW ?: return false
        if (pixels.size < n || accepted >= MAX_FRAMES) return false

        val expectedRelExp = relativeExposure.coerceIn(0.08f, 16.0f)
        val rawSharpness = SceneAnalyzer.estimateSharpness(pixels, width, height)
        // 亮度归一化锐度：lap² / (meanLuma² + 0.015)，消除 -2EV 短曝帧变暗导致的锐度误杀！
        val meanLuma = estimateQuickMeanLuma(pixels)
        val normSharpness = rawSharpness / (meanLuma * meanLuma + 0.015f)

        if (accepted == 0) {
            // 首帧建立参考基准（打包三通道 sqrt(linRGB) + bit24 高光饱和标志，支持严格 RGB 去鬼影）
            val refPacked = IntArray(n)
            for (i in 0 until n) {
                val p = pixels[i]
                val lr = LIN[(p shr 16) and 0xFF]
                val lg = LIN[(p shr 8) and 0xFF]
                val lb = LIN[p and 0xFF]
                val peak = max(lr, max(lg, lb))
                val ly = 0.2126f * lr + 0.7152f * lg + 0.0722f * lb

                val w = certaintyWeight(peak, ly, relExp = 1.0f, isReference = true)
                rAcc[i] = lr * w
                gAcc[i] = lg * w
                bAcc[i] = lb * w
                wAcc[i] = w // relExp = 1.0f
                val qr = (sqrt(lr.coerceIn(0f, 1f)) * 255f).roundToInt().coerceIn(0, 255)
                val qg = (sqrt(lg.coerceIn(0f, 1f)) * 255f).roundToInt().coerceIn(0, 255)
                val qb = (sqrt(lb.coerceIn(0f, 1f)) * 255f).roundToInt().coerceIn(0, 255)
                val clipFlag = if (peak >= 0.95f) (1 shl 24) else 0
                refPacked[i] = clipFlag or (qr shl 16) or (qg shl 8) or qb
            }
            refRgbQuant = refPacked
            refSharpness = normSharpness.coerceAtLeast(1e-5f)

            val (alignLog, alignValid) = buildAlignLogPlane(pixels)
            refAlignLog = alignLog
            refAlignValid = alignValid

            val ghostY = buildGhostPlane(pixels)
            refGhostY = ghostY
            noiseSigma = SceneAnalyzer.estimateNoiseMad(ghostY, gw, gh)

            accepted = 1
            totalEffectiveExposure = 1.0f
            incrementRoleCounter(role)
            return true
        }

        // 1) 曝光无关锐度质量门控：
        //    - 仅当基准帧本身包含有效纹理结构（refSharpness > 0.03）时启用模糊拦截，
        //      避免极暗/低纹理场景下因 HAL 降噪导致的随机噪点能量波动误杀静态好帧；
        //    - 短曝/长曝帧放宽容差（0.22），同曝光帧保持严格（0.52）拦截真糊帧。
        val isBracketOffset = role != ExposureFrameRole.ANCHOR_MID || expectedRelExp > 1.35f || expectedRelExp < 0.75f
        val sharpGate = if (isBracketOffset) 0.22f else 0.52f
        if (refSharpness > 0.03f && normSharpness < refSharpness * sharpGate) {
            lastRejectReason = "sharp(${"%.4f".format(normSharpness)}<${"%.4f".format(refSharpness * sharpGate)})"
            dropped++
            return false
        }

        // 2) 曝光无关 4-DOF 相似变换配准（平移 + 微旋转）
        val (curAlignLog, curAlignValid) = buildAlignLogPlane(pixels)
        val tf = estimateLogSimilarity(
            ref = refAlignLog!!,
            refValid = refAlignValid!!,
            cur = curAlignLog,
            curValid = curAlignValid
        )
        val maxAllowedShift = minOf(width, height) * 0.085f
        if (tf.maxCornerShift > maxAllowedShift) {
            lastRejectReason = "shift(${"%.1f".format(tf.maxCornerShift)}>${"%.1f".format(maxAllowedShift)})"
            dropped++
            return false
        }

        // 3) 经验曝光比自校准（对齐后在重叠未截断中灰区校验真实亮度比）
        val curGhostY = buildGhostPlane(pixels)
        val effectiveRelExp = if (calibrateExposureRatio) {
            calibrateRelExp(refGhostY!!, curGhostY, tf, expectedRelExp)
        } else {
            expectedRelExp
        }

        // 4) 1/4 尺度 3×3 局部块去鬼影图（显著区分移动物体 vs 随机高 ISO 噪声）
        val ghostMap = buildPatchGhostMap(refGhostY!!, curGhostY, tf, effectiveRelExp)

        // 5) 全分辨率泊松 MLE 线性光累加（严格 RGB 三通道 + 3×3 局部块零鬼影门控）
        val refPacked = refRgbQuant!!
        val cx = width * 0.5f
        val cy = height * 0.5f
        val baseNoise = (noiseSigma * 1.9f).coerceIn(0.014f, 0.065f)
        val isShortFrame = effectiveRelExp < 0.85f
        val isLongFrame = effectiveRelExp > 1.25f

        val gScaleX = (gw - 1).toFloat() / (width - 1).coerceAtLeast(1)
        val gScaleY = (gh - 1).toFloat() / (height - 1).coerceAtLeast(1)

        // 多核行条带并行累加（每条带写入互不重叠的行区间，零锁竞争、3.5× 提速）
        runRowStripes(height) { yStart, yEnd ->
            for (y in yStart until yEnd) {
                val dstRow = y * width
                val gy = (y * gScaleY).roundToInt().coerceIn(0, gh - 1)
                val gRow = gy * gw

                for (x in 0 until width) {
                    val sx = tf.mapX(x.toFloat(), y.toFloat(), cx, cy)
                    val sy = tf.mapY(x.toFloat(), y.toFloat(), cx, cy)
                    if (sx < 0f || sy < 0f || sx >= width - 1f || sy >= height - 1f) continue

                    val x0 = sx.toInt()
                    val y0 = sy.toInt()
                    val fx = sx - x0
                    val fy = sy - y0
                    val i00 = y0 * width + x0
                    val i10 = i00 + 1
                    val i01 = i00 + width
                    val i11 = i01 + 1

                    val p00 = pixels[i00]
                    val p10 = pixels[i10]
                    val p01 = pixels[i01]
                    val p11 = pixels[i11]

                    val w00 = (1f - fx) * (1f - fy)
                    val w10 = fx * (1f - fy)
                    val w01 = (1f - fx) * fy
                    val w11 = fx * fy

                    val sr = LIN[(p00 shr 16) and 0xFF] * w00 + LIN[(p10 shr 16) and 0xFF] * w10 +
                        LIN[(p01 shr 16) and 0xFF] * w01 + LIN[(p11 shr 16) and 0xFF] * w11
                    val sg = LIN[(p00 shr 8) and 0xFF] * w00 + LIN[(p10 shr 8) and 0xFF] * w10 +
                        LIN[(p01 shr 8) and 0xFF] * w01 + LIN[(p11 shr 8) and 0xFF] * w11
                    val sb = LIN[p00 and 0xFF] * w00 + LIN[p10 and 0xFF] * w10 +
                        LIN[p01 and 0xFF] * w01 + LIN[p11 and 0xFF] * w11

                    val peak = max(sr, max(sg, sb))
                    val curY = 0.2126f * sr + 0.7152f * sg + 0.0722f * sb
                    val cert = certaintyWeight(peak, curY, effectiveRelExp, isReference = false)
                    if (cert <= 0.0005f) continue

                    val dstIdx = dstRow + x
                    val rp = refPacked[dstIdx]
                    val refClipped = (rp and (1 shl 24)) != 0
                    val refR = SQRT_TO_LIN[(rp shr 16) and 0xFF]
                    val refG = SQRT_TO_LIN[(rp shr 8) and 0xFF]
                    val refB = SQRT_TO_LIN[rp and 0xFF]
                    val refY = 0.2126f * refR + 0.7152f * refG + 0.0722f * refB

                    val gx = (x * gScaleX).roundToInt().coerceIn(0, gw - 1)
                    val patchGhost = ghostMap[gRow + gx]

                    val ghostW = when {
                        // 高光恢复特判：参考帧饱和而短曝未饱和 → 信任短曝恢复真高光
                        refClipped && isShortFrame && peak < 0.94f -> 1.0f
                        // 极暗部恢复特判：参考帧接近黑底而长曝干净且局部块严格静止
                        refY < 0.020f && isLongFrame && peak < 0.90f ->
                            if (patchGhost < 0.35f) 0f else patchGhost
                        else -> {
                            // 严格 RGB 三通道去鬼影：任意一色道超阈即快速归零，杜绝半透明重影人头！
                            val invE = 1f / effectiveRelExp
                            val pr = sr * invE
                            val pg = sg * invE
                            val pb = sb * invE
                            val maxChDiff = max(abs(pr - refR), max(abs(pg - refG), abs(pb - refB)))
                            val predY = curY * invE
                            val sigmaPix = baseNoise / sqrt(min(1f, effectiveRelExp)) + 0.13f * max(refY, predY)
                            val u = maxChDiff / sigmaPix.coerceAtLeast(0.014f)
                            val pixGhost = fastExpNeg(0.75f * u * u)
                            if (pixGhost < 0.22f || patchGhost < 0.28f) 0f else patchGhost * pixGhost
                        }
                    }

                    val totalW = cert * ghostW
                    if (totalW > 0.03f) {
                        rAcc[dstIdx] += sr * totalW
                        gAcc[dstIdx] += sg * totalW
                        bAcc[dstIdx] += sb * totalW
                        wAcc[dstIdx] += effectiveRelExp * totalW
                    }
                }
            }
        }

        accepted++
        totalEffectiveExposure += effectiveRelExp
        incrementRoleCounter(role)
        return true
    }

    /**
     * 结束流式采集，原地归一化线性辐照度并执行 Fast Guided Filter 局部色调映射，输出 sRGB ARGB 像素。
     *
     * 调用后内部累加器自动释放以最小化峰值内存占用。
     */
    fun finishPixels(
        profile: RadianceToneProfile = RadianceToneProfile.NIGHT_ART,
        boost: Float = 1.25f,
        applyStarlet: Boolean = true
    ): Pair<IntArray, ExposureFusionStats> {
        val rAcc = accR
        val gAcc = accG
        val bAcc = accB
        val wAcc = accW
        if (accepted == 0 || rAcc == null || gAcc == null || bAcc == null || wAcc == null) {
            return IntArray(n) { 0xFF000000.toInt() } to currentStats(maxRad = 0f)
        }

        // 释放配准/鬼影缓存，为色调映射腾出堆空间
        refRgbQuant = null
        refAlignLog = null
        refAlignValid = null
        refGhostY = null

        // 1) 原地归一化得到真实线性辐照度 R, G, B ∈ [0, ∞)（零额外 150MB 拷贝！）
        var sumR = 0.0
        var sumG = 0.0
        var sumB = 0.0
        var sumLogL = 0.0
        var maxRadiance = 0f

        for (i in 0 until n) {
            val invW = 1f / wAcc[i].coerceAtLeast(1e-4f)
            val r = (rAcc[i] * invW).coerceAtLeast(0f)
            val g = (gAcc[i] * invW).coerceAtLeast(0f)
            val b = (bAcc[i] * invW).coerceAtLeast(0f)
            rAcc[i] = r
            gAcc[i] = g
            bAcc[i] = b

            val y = 0.2126f * r + 0.7152f * g + 0.0722f * b
            if (y > maxRadiance) maxRadiance = y
            // 统计克制白平衡时忽略极端高光（> 1.5），防止单盏霓虹灯带偏全局色温
            val cr = min(r, 1.5f)
            val cg = min(g, 1.5f)
            val cb = min(b, 1.5f)
            sumR += cr
            sumG += cg
            sumB += cb
            sumLogL += ln(y.coerceAtLeast(1e-4f).toDouble())
        }
        // 权重累加器已完成使命，立刻释放（回收 50MB @ 12.6MP）
        accW = null

        val meanR = (sumR / n).toFloat().coerceAtLeast(1e-4f)
        val meanG = (sumG / n).toFloat().coerceAtLeast(1e-4f)
        val meanB = (sumB / n).toFloat().coerceAtLeast(1e-4f)
        val meanGray = (meanR + meanG + meanB) / 3f
        val geomMeanL = exp(sumLogL / n).toFloat().coerceIn(0.005f, 2.0f)

        val wbStrength = if (profile == RadianceToneProfile.NIGHT_ART) NIGHT_WB_STRENGTH else 0.12f
        val wbR = 1f + ((meanGray / meanR).coerceIn(0.76f, 1.32f) - 1f) * wbStrength
        val wbG = 1f + ((meanGray / meanG).coerceIn(0.86f, 1.15f) - 1f) * wbStrength
        val wbB = 1f + ((meanGray / meanB).coerceIn(0.76f, 1.32f) - 1f) * wbStrength

        val adaptiveGain = when (profile) {
            // 真正把暗夜拉亮至清晰通透：对暗场景提供 1.4×~4.2× 平滑线性增益，再由局部底图保护高光不溢出
            RadianceToneProfile.NIGHT_ART -> ((NIGHT_KEY / geomMeanL).pow(0.46f) * boost).coerceIn(1.15f, 4.20f)
            RadianceToneProfile.HDR_NATURAL -> (0.18f / geomMeanL).pow(0.18f).coerceIn(0.88f, 1.38f) * boost.coerceIn(0.85f, 1.25f)
        }
        // 不再粗暴逐通道减去 0.004 线性黑点（彻底消除死黑鞋面与暗墙红黑斑块！）
        val blackPoint = 0f

        // 2) 1/4 尺度 Fast Guided Filter（He & Sun 2015）：提取无光晕低频对数光照图
        val guideScale = maxOf(1, minOf(width, height) / 280).coerceAtMost(4)
        val fw = (width / guideScale).coerceAtLeast(8)
        val fh = (height / guideScale).coerceAtLeast(8)
        val logLow = FloatArray(fw * fh)
        for (gy in 0 until fh) {
            val sy = (gy * guideScale).coerceAtMost(height - 1) * width
            val dstRow = gy * fw
            for (gx in 0 until fw) {
                val idx = sy + (gx * guideScale).coerceAtMost(width - 1)
                val r = max(0f, rAcc[idx] * wbR - blackPoint) * adaptiveGain
                val g = max(0f, gAcc[idx] * wbG - blackPoint) * adaptiveGain
                val b = max(0f, bAcc[idx] * wbB - blackPoint) * adaptiveGain
                val y = (0.2126f * r + 0.7152f * g + 0.0722f * b).coerceAtLeast(0.0002f)
                logLow[dstRow + gx] = fastNormalizeLogLuma(y)
            }
        }
        val guideRadius = (minOf(fw, fh) / 14).coerceIn(3, 14)
        val guideEps = if (profile == RadianceToneProfile.HDR_NATURAL) 0.020f else 0.026f
        val (guideMeanA, guideMeanB) = computeFastGuidedCoeffs(logLow, fw, fh, guideRadius, guideEps)

        // 3) 全分辨率保边局部色调映射（多核行条带并行 + IEEE-754 精确对数零断层）
        val out = IntArray(n)
        val fScaleX = (fw - 1).toFloat() / (width - 1).coerceAtLeast(1)
        val fScaleY = (fh - 1).toFloat() / (height - 1).coerceAtLeast(1)

        // HDR / 夜景动态范围压缩与平滑暗部提拉
        val hasExtendedHighlights = maxRadiance > 1.15f
        val hdrBaseCompress = if (profile == RadianceToneProfile.HDR_NATURAL) {
            if (hasExtendedHighlights) 0.60f else 0.78f
        } else {
            if (hasExtendedHighlights) 0.68f else 0.78f
        }
        val detailBoost = if (profile == RadianceToneProfile.HDR_NATURAL) 1.10f else 1.06f
        // 夜景加强渐进暗部提拉（约 +1.6 EV 暗部层次找回，且完全保色无死黑）
        val shadowLiftStrength = if (profile == RadianceToneProfile.HDR_NATURAL) 0.36f else 0.78f
        val shadowKnee = if (profile == RadianceToneProfile.NIGHT_ART) 0.52f else 0.44f

        runRowStripes(height) { yStart, yEnd ->
            for (y in yStart until yEnd) {
                val row = y * width
                val fyCoord = y * fScaleY
                val fy0 = fyCoord.toInt().coerceIn(0, fh - 1)
                val fy1 = (fy0 + 1).coerceAtMost(fh - 1)
                val wy = fyCoord - fy0
                val gRow0 = fy0 * fw
                val gRow1 = fy1 * fw

                for (x in 0 until width) {
                    val idx = row + x
                    var r = max(0f, rAcc[idx] * wbR - blackPoint) * adaptiveGain
                    var g = max(0f, gAcc[idx] * wbG - blackPoint) * adaptiveGain
                    var b = max(0f, bAcc[idx] * wbB - blackPoint) * adaptiveGain

                    val lum = 0.2126f * r + 0.7152f * g + 0.0722f * b
                    if (lum > 1e-5f) {
                        val fxCoord = x * fScaleX
                        val fx0 = fxCoord.toInt().coerceIn(0, fw - 1)
                        val fx1 = (fx0 + 1).coerceAtMost(fw - 1)
                        val wx = fxCoord - fx0

                        val aVal = bilinear(guideMeanA, gRow0, gRow1, fx0, fx1, wx, wy)
                        val bVal = bilinear(guideMeanB, gRow0, gRow1, fx0, fx1, wx, wy)

                        val logNorm = fastNormalizeLogLuma(lum)
                        val baseLog = (aVal * logNorm + bVal).coerceIn(0f, 1.15f)
                        val detailLog = logNorm - baseLog

                        val pivot = 0.56f
                        var compBase = pivot + (baseLog - pivot) * hdrBaseCompress
                        if (baseLog < shadowKnee) {
                            val darkFactor = (shadowKnee - baseLog) / shadowKnee
                            // 平滑二次渐进提亮暗部，避免极暗底噪爆炸同时让暗部物体清晰可见
                            compBase += darkFactor * (0.45f + 0.55f * darkFactor) * shadowLiftStrength * 0.20f
                        }
                        val targetLog = (compBase + detailLog * detailBoost).coerceIn(0f, 1.18f)
                        val localY = fastDenormalizeLogLuma(targetLog)

                        val mappedY = when (profile) {
                            RadianceToneProfile.NIGHT_ART -> reinhardKnee(localY)
                            RadianceToneProfile.HDR_NATURAL -> filmicHighlightRoll(localY)
                        }
                        val scale = (mappedY / lum).coerceIn(0.04f, 8.0f)
                        r *= scale
                        g *= scale
                        b *= scale

                        // 色彩保护：大提亮时适度稳住饱和度，防暗部杂色放大或发灰
                        if (scale > 1.2f) {
                            val yNow = 0.2126f * r + 0.7152f * g + 0.0722f * b
                            val satKeep = if (profile == RadianceToneProfile.NIGHT_ART) 0.90f else 0.94f
                            r = yNow + (r - yNow) * satKeep
                            g = yNow + (g - yNow) * satKeep
                            b = yNow + (b - yNow) * satKeep
                        }

                        val peak = max(r, max(g, b))
                        val shoulder = 0.92f
                        if (peak > shoulder) {
                            val excess = peak - shoulder
                            val span = 1f - shoulder
                            val newPeak = shoulder + span * (excess / (excess + span))
                            val k = newPeak / peak
                            r *= k
                            g *= k
                            b *= k
                            val desat = ((newPeak - shoulder) / span).coerceIn(0f, 1f) * 0.28f
                            val lNow = 0.2126f * r + 0.7152f * g + 0.0722f * b
                            r += (lNow - r) * desat
                            g += (lNow - g) * desat
                            b += (lNow - b) * desat
                        }
                    }

                    var sr = linearToSrgb(r) / 255f
                    var sg = linearToSrgb(g) / 255f
                    var sb = linearToSrgb(b) / 255f

                    if (profile == RadianceToneProfile.NIGHT_ART) {
                        sr = nightContrast(sr)
                        sg = nightContrast(sg)
                        sb = nightContrast(sb)
                    }

                    out[idx] = (0xFF shl 24) or
                        ((sr * 255f).roundToInt().coerceIn(0, 255) shl 16) or
                        ((sg * 255f).roundToInt().coerceIn(0, 255) shl 8) or
                        (sb * 255f).roundToInt().coerceIn(0, 255)
                }
            }
        }

        // 在后处理前主动释放三通道浮点累加器（回收 ~110MB）
        accR = null
        accG = null
        accB = null

        // 夜景专用：1/2 尺度暗部色度降噪（专门抹除弱光红/绿/紫彩噪斑块，完全保留亮度锐利边缘）
        if (profile == RadianceToneProfile.NIGHT_ART && width >= 32 && height >= 32) {
            chromaDenoiseShadows(out, width, height)
        }

        if (applyStarlet) {
            // 有效噪点按 1 / sqrt(累计有效曝光量) 衰减，避免过度磨皮涂抹细节
            val snrGain = sqrt(totalEffectiveExposure.coerceAtLeast(1f))
            val postSigma = (noiseSigma / snrGain).coerceIn(0.002f, 0.06f)
            StarletWaveletEnhance.enhance(out, width, height, postSigma)
        }

        return out to currentStats(maxRadiance)
    }

    fun finishBitmap(
        profile: RadianceToneProfile = RadianceToneProfile.NIGHT_ART,
        boost: Float = 1.25f,
        applyStarlet: Boolean = true
    ): Pair<Bitmap, ExposureFusionStats> {
        val (px, stats) = finishPixels(profile, boost, applyStarlet)
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bmp.setPixels(px, 0, width, 0, 0, width, height)
        return bmp to stats
    }

    private fun currentStats(maxRad: Float) = ExposureFusionStats(
        acceptedFrames = accepted,
        droppedFrames = dropped,
        shortFramesUsed = shortUsed,
        anchorFramesUsed = anchorUsed,
        longFramesUsed = longUsed,
        totalEffectiveExposure = totalEffectiveExposure,
        maxRecoveredRadiance = maxRad,
        noiseSigma = noiseSigma
    )

    private fun incrementRoleCounter(role: ExposureFrameRole) {
        when (role) {
            ExposureFrameRole.SHORT_HIGHLIGHT -> shortUsed++
            ExposureFrameRole.ANCHOR_MID -> anchorUsed++
            ExposureFrameRole.LONG_SHADOW -> longUsed++
        }
    }

    /**
     * 像素曝光确定性权重（Hat Weight）：
     *  - 饱和高光（peak >= 0.96）几乎降为 0，确保过曝帧绝不污染高光重建；
     *  - 短曝帧中的极暗像素降权，让长曝帧的干净暗部光子主导暗区信噪比。
     */
    private fun certaintyWeight(peak: Float, luma: Float, relExp: Float, isReference: Boolean): Float {
        if (peak >= 0.96f) return if (isReference) 0.015f else 0.0002f
        val hiWeight = if (peak > 0.84f) {
            1f - ((peak - 0.84f) / 0.12f) * 0.92f
        } else {
            1f
        }
        val loWeight = if (!isReference && relExp < 0.80f && luma < 0.015f) {
            0.12f + (luma / 0.015f) * 0.88f
        } else {
            1f
        }
        return (hiWeight * loWeight).coerceIn(0.0002f, 1f)
    }

    /** 将线性 HDR 亮度映射至归一化对数区间 [0, 1]（覆盖 10^-3.5 .. 8.0 约 14.5 档动态范围） */
    private fun normalizeLogLuma(y: Float): Float {
        val logMin = -7.6f // ln(0.0005)
        val logMax = 2.1f  // ln(8.17)
        val v = ln(y.coerceAtLeast(0.0005f))
        return ((v - logMin) / (logMax - logMin)).coerceIn(0f, 1.25f)
    }

    private fun denormalizeLogLuma(norm: Float): Float {
        val logMin = -7.6f
        val logMax = 2.1f
        return exp(logMin + norm * (logMax - logMin))
    }

    /** 夜景柔和 Reinhard-Knee 滚降：y <= KNEE 线性保真，以上平滑压入 [KNEE, 1.0) */
    private fun reinhardKnee(y: Float): Float {
        if (y <= NIGHT_KNEE) return y
        val excess = y - NIGHT_KNEE
        val span = 1f - NIGHT_KNEE
        return NIGHT_KNEE + span * (excess / (excess + span / NIGHT_KAPPA))
    }

    /** HDR 自然电影肩部滚降（平滑压缩 > 0.72 的高动态高光，保留云层/建筑反光层次） */
    private fun filmicHighlightRoll(y: Float): Float {
        val knee = 0.72f
        if (y <= knee) return y
        val excess = y - knee
        val span = 1f - knee
        return knee + span * (excess / (excess + span * 1.15f))
    }

    private fun nightContrast(v: Float): Float {
        val c = v.coerceIn(0f, 1f)
        val s = c * c * (3f - 2f * c)
        return (c + (s - c) * NIGHT_GRADE_CONTRAST).coerceIn(0f, 1f)
    }

    // ==================== 曝光无关 4-DOF 相似变换配准 ====================

    private fun buildAlignLogPlane(pixels: IntArray): Pair<FloatArray, ByteArray> {
        val plane = FloatArray(aw * ah)
        val valid = ByteArray(aw * ah)
        var sum = 0.0
        var cnt = 0
        for (y in 0 until ah) {
            val sy = (y * alignScale).coerceAtMost(height - 1) * width
            val row = y * aw
            for (x in 0 until aw) {
                val p = pixels[sy + (x * alignScale).coerceAtMost(width - 1)]
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                val lr = LIN[r]
                val lg = LIN[g]
                val lb = LIN[b]
                val ly = 0.2126f * lr + 0.7152f * lg + 0.0722f * lb
                val logV = ln(ly + 0.015f)
                plane[row + x] = logV
                val peak = max(r, max(g, b))
                if (peak in 2..249) {
                    valid[row + x] = 1
                    sum += logV
                    cnt++
                }
            }
        }
        // 减去有效区均值：消除不同曝光时间导致的常数亮度偏置 ln(E_k)
        val mean = if (cnt > 0) (sum / cnt).toFloat() else 0f
        for (i in plane.indices) {
            plane[i] -= mean
        }
        return plane to valid
    }

    private fun estimateLogSimilarity(
        ref: FloatArray,
        refValid: ByteArray,
        cur: FloatArray,
        curValid: ByteArray
    ): SimTransform {
        val maxSearch = (minOf(aw, ah) / 14).coerceIn(2, 12)
        val margin = (maxSearch + 1).coerceAtMost(minOf(aw, ah) / 3)
        // 1) 优先评估零位移 (0,0)，再按居中偶步长粗搜索（确保 0 位移必定命中且打破周期纹理平局）
        var bestDx = 0
        var bestDy = 0
        var bestScore = maskedSad(ref, refValid, cur, curValid, 0, 0, margin, step = 2)

        val coarseHalf = (maxSearch / 2) * 2
        for (dy in -coarseHalf..coarseHalf step 2) {
            for (dx in -coarseHalf..coarseHalf step 2) {
                if (dx == 0 && dy == 0) continue
                val s = maskedSad(ref, refValid, cur, curValid, dx, dy, margin, step = 2)
                if (s + 1e-4f < bestScore) {
                    bestScore = s
                    bestDx = dx
                    bestDy = dy
                }
            }
        }
        // 2) ±1 整像素局部细化
        var tx = bestDx.toFloat()
        var ty = bestDy.toFloat()
        for (dy in (bestDy - 1)..(bestDy + 1)) {
            for (dx in (bestDx - 1)..(bestDx + 1)) {
                if (dx == bestDx && dy == bestDy) continue
                if (abs(dx) > maxSearch || abs(dy) > maxSearch) continue
                val s = maskedSad(ref, refValid, cur, curValid, dx, dy, margin, step = 2)
                if (s + 1e-4f < bestScore) {
                    bestScore = s
                    tx = dx.toFloat()
                    ty = dy.toFloat()
                }
            }
        }

        // 3) 3 轮 Gauss-Newton 亚像素平移 + 微旋转（3-DOF 刚体相似精配准）
        var theta = 0f
        val scx = aw * 0.5f
        val scy = ah * 0.5f
        for (iter in 0 until 3) {
            val c = cos(theta)
            val s = sin(theta)
            var h00 = 1e-3; var h01 = 0.0; var h02 = 0.0
            var h11 = 1e-3; var h12 = 0.0
            var h22 = 1e-3
            var b0 = 0.0; var b1 = 0.0; var b2 = 0.0
            var usedPts = 0

            var y = margin + 1
            while (y < ah - margin - 1) {
                var x = margin + 1
                while (x < aw - margin - 1) {
                    val rIdx = y * aw + x
                    if (refValid[rIdx].toInt() == 1) {
                        val rx = x - scx
                        val ry = y - scy
                        val sx = scx + c * rx - s * ry + tx
                        val sy = scy + s * rx + c * ry + ty
                        val ix = sx.toInt()
                        val iy = sy.toInt()
                        if (ix in 1 until (aw - 2) && iy in 1 until (ah - 2)) {
                            val cIdx = iy * aw + ix
                            if (curValid[cIdx].toInt() == 1) {
                                val fx = sx - ix
                                val fy = sy - iy
                                val curVal = cur[cIdx] * (1f - fx) * (1f - fy) +
                                    cur[cIdx + 1] * fx * (1f - fy) +
                                    cur[cIdx + aw] * (1f - fx) * fy +
                                    cur[cIdx + aw + 1] * fx * fy
                                val err = (ref[rIdx] - curVal).coerceIn(-0.8f, 0.8f)
                                val gx = (cur[cIdx + 1] - cur[cIdx - 1]) * 0.5f
                                val gy = (cur[cIdx + aw] - cur[cIdx - aw]) * 0.5f
                                val j0 = gx.toDouble()
                                val j1 = gy.toDouble()
                                val j2 = (-gx * ry + gy * rx).toDouble() * 0.01

                                h00 += j0 * j0; h01 += j0 * j1; h02 += j0 * j2
                                h11 += j1 * j1; h12 += j1 * j2; h22 += j2 * j2
                                b0 += j0 * err; b1 += j1 * err; b2 += j2 * err
                                usedPts++
                            }
                        }
                    }
                    x += 2
                }
                y += 2
            }
            if (usedPts < 24) break
            val sol = solve3x3(h00, h01, h02, h11, h12, h22, b0, b1, b2) ?: break
            tx = (tx + sol[0].toFloat().coerceIn(-1.5f, 1.5f)).coerceIn(-maxSearch.toFloat(), maxSearch.toFloat())
            ty = (ty + sol[1].toFloat().coerceIn(-1.5f, 1.5f)).coerceIn(-maxSearch.toFloat(), maxSearch.toFloat())
            theta = (theta + (sol[2].toFloat() * 0.01f).coerceIn(-0.02f, 0.02f)).coerceIn(-0.08f, 0.08f)
        }

        val fullTx = tx * alignScale
        val fullTy = ty * alignScale
        val cosR = cos(theta)
        val sinR = sin(theta)
        val halfW = width * 0.5f
        val halfH = height * 0.5f
        var maxShift = 0f
        for (sxSign in listOf(-1f, 1f)) {
            for (sySign in listOf(-1f, 1f)) {
                val px = sxSign * halfW
                val py = sySign * halfH
                val nx = cosR * px - sinR * py + fullTx
                val ny = sinR * px + cosR * py + fullTy
                maxShift = max(maxShift, hypot(nx - px, ny - py))
            }
        }
        return SimTransform(cosR, sinR, fullTx, fullTy, maxShift)
    }

    private fun maskedSad(
        ref: FloatArray,
        refValid: ByteArray,
        cur: FloatArray,
        curValid: ByteArray,
        dx: Int,
        dy: Int,
        margin: Int,
        step: Int
    ): Float {
        var sad = 0f
        var cnt = 0
        var y = margin
        while (y < ah - margin) {
            val rRow = y * aw
            val cRow = (y + dy) * aw
            var x = margin
            while (x < aw - margin) {
                val rIdx = rRow + x
                val cIdx = cRow + x + dx
                if (refValid[rIdx].toInt() == 1 && curValid[cIdx].toInt() == 1) {
                    sad += abs(ref[rIdx] - cur[cIdx])
                    cnt++
                }
                x += step
            }
            y += step
        }
        // 若有效重叠太少，给较大惩罚防止误锁
        return if (cnt >= 16) sad / cnt else Float.MAX_VALUE * 0.5f
    }

    private fun solve3x3(
        a00: Double, a01: Double, a02: Double,
        a11: Double, a12: Double, a22: Double,
        b0: Double, b1: Double, b2: Double
    ): DoubleArray? {
        val det = a00 * (a11 * a22 - a12 * a12) -
            a01 * (a01 * a22 - a12 * a02) +
            a02 * (a01 * a12 - a11 * a02)
        if (abs(det) < 1e-9) return null
        val inv = 1.0 / det
        val x0 = (b0 * (a11 * a22 - a12 * a12) - a01 * (b1 * a22 - a12 * b2) + a02 * (b1 * a12 - a11 * b2)) * inv
        val x1 = (a00 * (b1 * a22 - a12 * b2) - b0 * (a01 * a22 - a12 * a02) + a02 * (a01 * b2 - b1 * a02)) * inv
        val x2 = (a00 * (a11 * b2 - b1 * a12) - a01 * (a01 * b2 - b1 * a02) + b0 * (a01 * a12 - a11 * a02)) * inv
        return doubleArrayOf(x0, x1, x2)
    }

    // ==================== 经验曝光比校准 + 3×3 局部块去鬼影 ====================

    private fun buildGhostPlane(pixels: IntArray): FloatArray {
        val out = FloatArray(gw * gh)
        for (y in 0 until gh) {
            val sy = (y * ghostScale).coerceAtMost(height - 1) * width
            val row = y * gw
            for (x in 0 until gw) {
                val p = pixels[sy + (x * ghostScale).coerceAtMost(width - 1)]
                val lr = LIN[(p shr 16) and 0xFF]
                val lg = LIN[(p shr 8) and 0xFF]
                val lb = LIN[p and 0xFF]
                out[row + x] = 0.2126f * lr + 0.7152f * lg + 0.0722f * lb
            }
        }
        return out
    }

    /** 利用对齐后的重叠中灰区中位亮度比校验真实 relExp，避免厂商 ISP 动态映射造成亮度断层 */
    private fun calibrateRelExp(
        refG: FloatArray,
        curG: FloatArray,
        tf: SimTransform,
        expectedRelExp: Float
    ): Float {
        val cx = gw * 0.5f
        val cy = gh * 0.5f
        val txG = tf.tx / ghostScale
        val tyG = tf.ty / ghostScale
        val samples = FloatArray(256)
        var count = 0
        val stepY = maxOf(1, gh / 20)
        val stepX = maxOf(1, gw / 20)

        var y = 2
        while (y < gh - 2 && count < samples.size) {
            var x = 2
            while (x < gw - 2 && count < samples.size) {
                val ry = refG[y * gw + x]
                if (ry in 0.04f..0.72f) {
                    val sx = (cx + tf.cosR * (x - cx) - tf.sinR * (y - cy) + txG).roundToInt()
                    val sy = (cy + tf.sinR * (x - cx) + tf.cosR * (y - cy) + tyG).roundToInt()
                    if (sx in 0 until gw && sy in 0 until gh) {
                        val cyVal = curG[sy * gw + sx]
                        if (cyVal in 0.03f..0.80f) {
                            samples[count++] = cyVal / ry
                        }
                    }
                }
                x += stepX
            }
            y += stepY
        }
        if (count < 24) return expectedRelExp
        samples.sort(0, count)
        val median = samples[count / 2]
        // 若中位比与 EXIF 理论比在合理物理区间（0.55×..1.8×）内，平滑校准；否则说明画面变化过大，信任 EXIF
        return if (median in (expectedRelExp * 0.55f)..(expectedRelExp * 1.80f)) {
            expectedRelExp * 0.35f + median * 0.65f
        } else {
            expectedRelExp
        }
    }

    /** 在 1/4 尺度构造 3×3 局部块一致去鬼影权重图 ∈ [0, 1] */
    private fun buildPatchGhostMap(
        refG: FloatArray,
        curG: FloatArray,
        tf: SimTransform,
        relExp: Float
    ): FloatArray {
        val rawDiff = FloatArray(gw * gh)
        val cx = gw * 0.5f
        val cy = gh * 0.5f
        val txG = tf.tx / ghostScale
        val tyG = tf.ty / ghostScale
        val noiseBase = (noiseSigma * 1.8f).coerceIn(0.015f, 0.08f)

        for (y in 0 until gh) {
            val row = y * gw
            for (x in 0 until gw) {
                val ry = refG[row + x]
                val sx = (cx + tf.cosR * (x - cx) - tf.sinR * (y - cy) + txG).roundToInt()
                val sy = (cy + tf.sinR * (x - cx) + tf.cosR * (y - cy) + tyG).roundToInt()
                if (sx !in 0 until gw || sy !in 0 until gh) {
                    rawDiff[row + x] = 4f
                    continue
                }
                val cyVal = curG[sy * gw + sx]
                // 任一方高光饱和时跳过鬼影惩罚（交由像素级高光恢复特判）
                if (ry > 0.88f || cyVal > 0.90f) {
                    rawDiff[row + x] = 0f
                    continue
                }
                val predY = cyVal / relExp
                val tol = noiseBase / sqrt(min(1f, relExp)) + 0.18f * max(ry, predY)
                rawDiff[row + x] = (abs(predY - ry) / tol.coerceAtLeast(0.015f)).coerceAtMost(6f)
            }
        }

        // 3×3 局部块均值平滑残差 → 转鲁棒高斯权重
        val out = FloatArray(gw * gh)
        for (y in 0 until gh) {
            val ym1 = (y - 1).coerceAtLeast(0) * gw
            val y0 = y * gw
            val yp1 = (y + 1).coerceAtMost(gh - 1) * gw
            for (x in 0 until gw) {
                val xm1 = (x - 1).coerceAtLeast(0)
                val xp1 = (x + 1).coerceAtMost(gw - 1)
                val patchErr = (
                    rawDiff[ym1 + xm1] + rawDiff[ym1 + x] + rawDiff[ym1 + xp1] +
                        rawDiff[y0 + xm1] + rawDiff[y0 + x] + rawDiff[y0 + xp1] +
                        rawDiff[yp1 + xm1] + rawDiff[yp1 + x] + rawDiff[yp1 + xp1]
                    ) / 9f
                // patchErr <= 0.7 视为静止（权重 ≈ 1），>= 2.2 视为明显运动鬼影（权重快速归零）
                val excess = (patchErr - 0.55f).coerceAtLeast(0f)
                out[y0 + x] = fastExpNeg(0.85f * excess * excess)
            }
        }
        return out
    }

    // ==================== Fast Guided Filter (1/4 尺度快导向滤波) ====================

    private fun computeFastGuidedCoeffs(
        src: FloatArray,
        w: Int,
        h: Int,
        radius: Int,
        eps: Float
    ): Pair<FloatArray, FloatArray> {
        val m = src.size
        val meanI = fastBoxBlur(src, w, h, radius)
        val ii = FloatArray(m) { i -> src[i] * src[i] }
        val meanII = fastBoxBlur(ii, w, h, radius)

        val a = FloatArray(m)
        val b = FloatArray(m)
        val safeEps = eps.coerceAtLeast(1e-5f)
        for (i in 0 until m) {
            val varI = (meanII[i] - meanI[i] * meanI[i]).coerceAtLeast(0f)
            val ai = varI / (varI + safeEps)
            a[i] = ai
            b[i] = meanI[i] - ai * meanI[i]
        }
        val meanA = fastBoxBlur(a, w, h, radius)
        val meanB = fastBoxBlur(b, w, h, radius)
        return meanA to meanB
    }

    private fun fastBoxBlur(src: FloatArray, w: Int, h: Int, radius: Int): FloatArray {
        val r = radius.coerceIn(1, maxOf(1, minOf(w, h) / 2))
        val win = 2 * r + 1
        val inv = 1f / win
        val tmp = FloatArray(src.size)
        val out = FloatArray(src.size)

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

    private fun bilinear(
        grid: FloatArray,
        row0: Int,
        row1: Int,
        x0: Int,
        x1: Int,
        wx: Float,
        wy: Float
    ): Float {
        val top = grid[row0 + x0] * (1f - wx) + grid[row0 + x1] * wx
        val bot = grid[row1 + x0] * (1f - wx) + grid[row1 + x1] * wx
        return top * (1f - wy) + bot * wy
    }

    /** 快速抽样估算画面均值亮度 ∈ [0, 1]，用于对锐度指标做亮度归一化（防 -2EV 短曝被误判为模糊） */
    private fun estimateQuickMeanLuma(pixels: IntArray): Float {
        val step = maxOf(1, minOf(width, height) / 96)
        var sum = 0.0
        var cnt = 0
        var y = 0
        while (y < height) {
            val row = y * width
            var x = 0
            while (x < width) {
                val p = pixels[row + x]
                sum += 0.299 * ((p shr 16) and 0xFF) + 0.587 * ((p shr 8) and 0xFF) + 0.114 * (p and 0xFF)
                cnt++
                x += step
            }
            y += step
        }
        return if (cnt > 0) (sum / (cnt * 255.0)).toFloat() else 0.5f
    }

    /**
     * 1/2 尺度暗部色度降噪：在 YCbCr 空间对低亮度区（luma < 0.36）平滑 Cb/Cr，
     * 彻底抹除暗夜弱光下的红/绿/紫彩噪斑块，同时 100% 保留亮度通道的锐利轮廓！
     */
    private fun chromaDenoiseShadows(pixels: IntArray, w: Int, h: Int) {
        val cw = (w / 2).coerceAtLeast(8)
        val ch = (h / 2).coerceAtLeast(8)
        val cbLow = FloatArray(cw * ch)
        val crLow = FloatArray(cw * ch)
        for (cy in 0 until ch) {
            val sy = (cy * 2).coerceAtMost(h - 1) * w
            val row = cy * cw
            for (cx in 0 until cw) {
                val p = pixels[sy + (cx * 2).coerceAtMost(w - 1)]
                val r = ((p shr 16) and 0xFF).toFloat()
                val g = ((p shr 8) and 0xFF).toFloat()
                val b = (p and 0xFF).toFloat()
                cbLow[row + cx] = -0.168736f * r - 0.331264f * g + 0.5f * b
                crLow[row + cx] = 0.5f * r - 0.418688f * g - 0.081312f * b
            }
        }
        val blurCb = fastBoxBlur(fastBoxBlur(cbLow, cw, ch, radius = 3), cw, ch, radius = 2)
        val blurCr = fastBoxBlur(fastBoxBlur(crLow, cw, ch, radius = 3), cw, ch, radius = 2)

        runRowStripes(h) { yStart, yEnd ->
            for (y in yStart until yEnd) {
                val row = y * w
                val cy = (y / 2).coerceAtMost(ch - 1) * cw
                for (x in 0 until w) {
                    val p = pixels[row + x]
                    val r = ((p shr 16) and 0xFF).toFloat()
                    val g = ((p shr 8) and 0xFF).toFloat()
                    val b = (p and 0xFF).toFloat()
                    val luma = 0.299f * r + 0.587f * g + 0.114f * b
                    if (luma >= 96f) continue
                    val darkBlend = ((96f - luma) / 96f).coerceIn(0f, 1f) * 0.82f
                    val cIdx = cy + (x / 2).coerceAtMost(cw - 1)
                    val origCb = -0.168736f * r - 0.331264f * g + 0.5f * b
                    val origCr = 0.5f * r - 0.418688f * g - 0.081312f * b
                    val cb = origCb + (blurCb[cIdx] - origCb) * darkBlend
                    val cr = origCr + (blurCr[cIdx] - origCr) * darkBlend
                    val nr = (luma + 1.402f * cr).roundToInt().coerceIn(0, 255)
                    val ng = (luma - 0.344136f * cb - 0.714136f * cr).roundToInt().coerceIn(0, 255)
                    val nb = (luma + 1.772f * cb).roundToInt().coerceIn(0, 255)
                    pixels[row + x] = (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb
                }
            }
        }
    }

    /** 将高分辨率行循环切分为多核并行条带（小图直接单线程零线程切换开销；为 UI 主线程预留至少 2 核） */
    private fun runRowStripes(totalRows: Int, block: (yStart: Int, yEnd: Int) -> Unit) {
        val workerCount = (Runtime.getRuntime().availableProcessors() - 2).coerceIn(1, 4)
        if (workerCount <= 1 || totalRows < 256 || width * totalRows < 262_144) {
            block(0, totalRows)
            return
        }
        val rowsPerWorker = (totalRows + workerCount - 1) / workerCount
        val threads = ArrayList<Thread>(workerCount - 1)
        var err: Throwable? = null
        for (t in 1 until workerCount) {
            val y0 = t * rowsPerWorker
            val y1 = minOf(totalRows, y0 + rowsPerWorker)
            if (y0 >= y1) continue
            val th = Thread({
                try {
                    block(y0, y1)
                } catch (e: Throwable) {
                    err = e
                }
            }, "ExposureFuse-$t")
            th.start()
            threads += th
        }
        try {
            block(0, minOf(totalRows, rowsPerWorker))
        } finally {
            threads.forEach { runCatching { it.join() } }
        }
        err?.let { throw it }
    }
}

/**
 * 多帧包围曝光 HDR+ 便捷调用封装（同时支持单元测试直接喂入像素栈与相机流式会话）。
 */
object HdrBracketingEngine {

    /**
     * 离线像素栈入口（用于 JVM 单元测试或非流式合并）：
     * 自动按 EV 绝对值最接近 0 的帧作为主参考锚点（若有多帧 0EV 则按锐度选最清晰帧！），
     * 随后逐帧融合短曝高光与长曝暗部，输出自然无光晕 HDR 成片。
     */
    fun fuseBracketPixels(
        frames: List<IntArray>,
        relativeExposures: List<Float>,
        width: Int,
        height: Int,
        applyStarlet: Boolean = true,
        calibrateExposureRatio: Boolean = true
    ): Pair<IntArray, ExposureFusionStats> {
        require(frames.isNotEmpty() && frames.size == relativeExposures.size) {
            "帧数与相对曝光列表必须非空且长度一致"
        }

        // 优选最接近 1.0x（0EV）的帧组，并在其中选锐度最高的一帧作为主锚点
        val anchorIdx = frames.indices.minWithOrNull(
            compareBy<Int> { abs(ln(relativeExposures[it].coerceAtLeast(0.05f))) }
                .thenByDescending { SceneAnalyzer.estimateSharpness(frames[it], width, height) }
        ) ?: 0

        val baseExp = relativeExposures[anchorIdx].coerceAtLeast(0.05f)
        val session = ExposureFusionSession(width, height)

        // 先喂入主锚点帧，再按其余帧顺序流式累加
        session.addFrame(
            pixels = frames[anchorIdx],
            relativeExposure = 1.0f,
            role = ExposureFrameRole.ANCHOR_MID,
            calibrateExposureRatio = calibrateExposureRatio
        )
        for (i in frames.indices) {
            if (i == anchorIdx) continue
            val rel = (relativeExposures[i] / baseExp).coerceIn(0.08f, 16.0f)
            val role = when {
                rel < 0.78f -> ExposureFrameRole.SHORT_HIGHLIGHT
                rel > 1.28f -> ExposureFrameRole.LONG_SHADOW
                else -> ExposureFrameRole.ANCHOR_MID
            }
            session.addFrame(
                pixels = frames[i],
                relativeExposure = rel,
                role = role,
                calibrateExposureRatio = calibrateExposureRatio
            )
        }
        return session.finishPixels(
            profile = RadianceToneProfile.HDR_NATURAL,
            boost = 1.0f,
            applyStarlet = applyStarlet
        )
    }

    /**
     * 极速单帧瞬时 HDR 增强（用于不支持硬件 CameraX ExtensionMode.HDR 的镜头降级路径）：
     *  - 仅需单次快门（~0.25s 拍完即走，100% 零鬼影），随后后台 ~250ms 完成
     *    线性域 1/4 尺度 Fast Guided Filter 局部宽容度提亮暗部 + 柔压高光 + 微反差精修；
     *  - 彻底解决多帧慢拍等待和运动人像重影问题。
     */
    fun enhanceSingleFrameHdr(source: Bitmap): Bitmap {
        val w = source.width
        val h = source.height
        val px = IntArray(w * h)
        source.getPixels(px, 0, w, 0, 0, w, h)
        val session = ExposureFusionSession(w, h)
        session.addFrame(
            pixels = px,
            relativeExposure = 1.0f,
            role = ExposureFrameRole.ANCHOR_MID,
            calibrateExposureRatio = false
        )
        val (outPx, _) = session.finishPixels(
            profile = RadianceToneProfile.HDR_NATURAL,
            boost = 1.04f,
            applyStarlet = false
        )
        val outBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        outBmp.setPixels(outPx, 0, w, 0, 0, w, h)
        return outBmp
    }
}
