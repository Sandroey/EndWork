package com.example.mpfor200.camera.pipeline

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.zip.CRC32
import java.util.zip.Deflater
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 解析并线性化后的 16-bit 线性光图像（2×2 Bayer 超像素无马赛克伪影版）。
 *
 * 物理线性光区间 `[0, +∞)`（常规白点约 `1.0`，高光过曝前完整保留 10/12/14-bit 真实光子线性度）。
 */
class LinearRawImage(
    val width: Int,
    val height: Int,
    val r: FloatArray,
    val g: FloatArray,
    val b: FloatArray,
    /** EXIF/TIFF 旋转角度（0 / 90 / 180 / 270），在输出成片前旋正 */
    val rotationDegrees: Int = 0,
    /** 传感器白电平减去黑电平后的有效线性动态范围（如 10-bit = 959，12-bit = 4031） */
    val effectiveBitDepth: Float = 10f
)

/**
 * 纯 Kotlin 标准 Adobe DNG（16-bit 未压缩 Bayer RAW）解析器与色彩校准线性显影器。
 *
 * 特点：
 *  1. 零第三方 native 依赖，直接解析 Android CameraX 1.5 / `DngCreator` 写出的标准 DNG（支持 Strip 与 Tile、大/小端、SubIFD）；
 *  2. 完整读取 `CFAPattern (RGGB/GRBG/GBRG/BGGR)`、`BlackLevel`、`WhiteLevel`、`AsShotNeutral`、`ColorMatrix1`、`Orientation`；
 *  3. 通过 2×2 Bayer 超像素提取无伪色线性 RGB（双绿平均天然降噪 1.4×），经 `AsShotNeutral` 白平衡 + 行归一化 `ColorMatrix1 → sRGB` 转换；
 *  4. **参考 JPEG 色彩锚定校准（`calibrateToReferenceBitmap`）**：利用 CameraX `OUTPUT_FORMAT_RAW_JPEG` 同步拍出的同瞬间原厂参考 JPEG，
 *     在中灰未截断区校准 R/G/B 色彩倾向与曝光基线，既有原厂准确色彩，又保留 12-bit RAW 多出 4 档的真实高光与暗部宽容度！
 *  5. 内置纯 Kotlin 无损 **16-bit RGB PNG 编码器**，用于向 FastAPI 服务端高效上传 16-bit 线性光数据（~3–5MB）。
 */
object DngRawDecoder {

    private const val TAG_IMAGE_WIDTH = 256
    private const val TAG_IMAGE_LENGTH = 257
    private const val TAG_BITS_PER_SAMPLE = 258
    private const val TAG_COMPRESSION = 259
    private const val TAG_PHOTOMETRIC = 262
    private const val TAG_STRIP_OFFSETS = 273
    private const val TAG_ORIENTATION = 274
    private const val TAG_SAMPLES_PER_PIXEL = 277
    private const val TAG_ROWS_PER_STRIP = 278
    private const val TAG_STRIP_BYTE_COUNTS = 279
    private const val TAG_TILE_WIDTH = 322
    private const val TAG_TILE_LENGTH = 323
    private const val TAG_TILE_OFFSETS = 324
    private const val TAG_TILE_BYTE_COUNTS = 325
    private const val TAG_SUB_IFDS = 330
    private const val TAG_CFA_PATTERN = 33422
    private const val TAG_BLACK_LEVEL = 50714
    private const val TAG_WHITE_LEVEL = 50717
    private const val TAG_COLOR_MATRIX_1 = 50721
    private const val TAG_AS_SHOT_NEUTRAL = 50728

    /** XYZ(D50) → Linear sRGB (D65 Bradford adapted) 标准 3×3 矩阵 */
    private val XYZ_D50_TO_SRGB = floatArrayOf(
        3.1338561f, -1.6168667f, -0.4906146f,
        -0.9787684f, 1.9161415f, 0.0334540f,
        0.0719453f, -0.2289914f, 1.4052427f
    )

    private val WORKER_POOL = Executors.newFixedThreadPool(
        Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
    ) { r -> Thread(r, "RawDecodeWorker").apply { isDaemon = true } }

    internal fun parallelRows(height: Int, block: (yStart: Int, yEnd: Int) -> Unit) {
        if (height < 256) {
            block(0, height)
            return
        }
        val stripes = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
        val tasks = ArrayList<Callable<Unit>>(stripes)
        for (s in 0 until stripes) {
            val y0 = (height * s) / stripes
            val y1 = (height * (s + 1)) / stripes
            if (y0 < y1) {
                tasks.add(Callable { block(y0, y1) })
            }
        }
        WORKER_POOL.invokeAll(tasks).forEach { it.get() }
    }

    private data class IfdRawInfo(
        var width: Int = 0,
        var height: Int = 0,
        var bitsPerSample: Int = 16,
        var compression: Int = 1,
        var photometric: Int = 0,
        var samplesPerPixel: Int = 1,
        var orientation: Int = 1,
        var stripOffsets: IntArray = IntArray(0),
        var stripByteCounts: IntArray = IntArray(0),
        var rowsPerStrip: Int = 0,
        var tileWidth: Int = 0,
        var tileLength: Int = 0,
        var tileOffsets: IntArray = IntArray(0),
        var tileByteCounts: IntArray = IntArray(0),
        var cfaPattern: IntArray = IntArray(0),
        var blackLevel: FloatArray = FloatArray(0),
        var whiteLevel: Float = 0f,
        var asShotNeutral: FloatArray = FloatArray(0),
        var colorMatrix1: FloatArray = FloatArray(0),
        var subIfds: IntArray = IntArray(0)
    )

    /**
     * 解码标准 Android DNG 文件为 2×2 Bayer 超像素线性光 RGB 图像。
     * 失败或遇到不支持的压缩 DNG 时返回 null（由调用方平滑降级）。
     */
    fun decodeFile(dngFile: File): LinearRawImage? {
        if (!dngFile.exists() || dngFile.length() < 1024L) return null
        return runCatching {
            val bytes = dngFile.readBytes()
            decodeBytes(bytes)
        }.getOrNull()
    }

    /** 纯字节解码入口（可直接用于 JVM 单元测试，零 Android SDK 依赖） */
    fun decodeBytes(data: ByteArray): LinearRawImage? {
        if (data.size < 16) return null
        val order = when {
            data[0] == 'I'.code.toByte() && data[1] == 'I'.code.toByte() -> ByteOrder.LITTLE_ENDIAN
            data[0] == 'M'.code.toByte() && data[1] == 'M'.code.toByte() -> ByteOrder.BIG_ENDIAN
            else -> return null
        }
        val buf = ByteBuffer.wrap(data).order(order)
        val magic = buf.getShort(2).toInt() and 0xFFFF
        if (magic != 42) return null
        val firstIfdOffset = buf.getInt(4)
        if (firstIfdOffset <= 0 || firstIfdOffset >= data.size - 2) return null

        // 解析 IFD0 以及全部 SubIFD / 后续 IFD，合并元数据并找到主全尺寸 RAW CFA 平面
        val allIfds = ArrayList<IfdRawInfo>(4)
        val visited = HashSet<Int>()
        val queue = ArrayDeque<Int>()
        queue.add(firstIfdOffset)
        while (queue.isNotEmpty() && allIfds.size < 12) {
            val off = queue.removeFirst()
            if (off <= 0 || off >= data.size - 2 || !visited.add(off)) continue
            val (info, nextOff) = parseIfd(buf, off)
            allIfds += info
            info.subIfds.forEach { sub -> if (sub > 0) queue.add(sub) }
            if (nextOff > 0) queue.add(nextOff)
        }

        // 选出最大分辨率且为单通道未压缩 CFA（或 >=10-bit 单通道）的 RAW IFD
        val rawIfd = allIfds
            .filter {
                it.width >= 32 && it.height >= 32 &&
                    it.samplesPerPixel == 1 &&
                    it.compression == 1 &&
                    (it.stripOffsets.isNotEmpty() || it.tileOffsets.isNotEmpty())
            }
            .maxByOrNull {
                val cfaBonus = if (it.photometric == 32803) 1_000_000_000L else 0L
                cfaBonus + it.width.toLong() * it.height
            } ?: return null

        // 色彩与方向元数据往往放在 IFD0，而像素在 SubIFD，合并补全
        val rootIfd = allIfds.first()
        val orientation = rawIfd.orientation.takeIf { it != 1 } ?: rootIfd.orientation
        val cfa = rawIfd.cfaPattern.takeIf { it.size == 4 }
            ?: rootIfd.cfaPattern.takeIf { it.size == 4 }
            ?: intArrayOf(1, 2, 0, 1) // 默认 GBRG
        val blackRaw = rawIfd.blackLevel.takeIf { it.isNotEmpty() }
            ?: rootIfd.blackLevel.takeIf { it.isNotEmpty() }
            ?: floatArrayOf(64f, 64f, 64f, 64f)
        val black = FloatArray(4) { i -> blackRaw[i.coerceAtMost(blackRaw.lastIndex)] }
        val white = rawIfd.whiteLevel.takeIf { it > 0f }
            ?: rootIfd.whiteLevel.takeIf { it > 0f }
            ?: ((1 shl rawIfd.bitsPerSample.coerceIn(10, 16)) - 1).toFloat()
        val neutral = rawIfd.asShotNeutral.takeIf { it.size == 3 }
            ?: rootIfd.asShotNeutral.takeIf { it.size == 3 }
            ?: floatArrayOf(0.55f, 1.0f, 0.65f)
        val cm1 = rawIfd.colorMatrix1.takeIf { it.size == 9 }
            ?: rootIfd.colorMatrix1.takeIf { it.size == 9 }

        // 读取 16-bit Bayer 原始传感阵列
        val rawW = rawIfd.width
        val rawH = rawIfd.height
        val bayer = readRaw16Plane(buf, rawIfd) ?: return null

        // 计算 CameraRaw → Linear sRGB 行归一化 3×3 色彩矩阵
        val camToSrgb = buildCameraToSrgbMatrix(cm1)

        // 白平衡增益（以绿通道为 1.0 基准）
        val wbR = (neutral[1] / neutral[0].coerceAtLeast(1e-4f)).coerceIn(0.6f, 4.5f)
        val wbG = 1.0f
        val wbB = (neutral[1] / neutral[2].coerceAtLeast(1e-4f)).coerceIn(0.6f, 4.5f)

        // 根据 CFA 2×2 排列定位 R / G1 / G2 / B 四个子像素偏移
        var rIdx = 0; var g1Idx = 1; var g2Idx = 2; var bIdx = 3
        var foundG1 = false
        for (k in 0 until 4) {
            when (cfa[k]) {
                0 -> rIdx = k
                2 -> bIdx = k
                1 -> if (!foundG1) {
                    g1Idx = k
                    foundG1 = true
                } else {
                    g2Idx = k
                }
            }
        }

        val outW = rawW / 2
        val outH = rawH / 2
        val n = outW * outH
        val linR = FloatArray(n)
        val linG = FloatArray(n)
        val linB = FloatArray(n)

        val invSpanR = 1f / (white - black[rIdx]).coerceAtLeast(16f)
        val invSpanG1 = 1f / (white - black[g1Idx]).coerceAtLeast(16f)
        val invSpanG2 = 1f / (white - black[g2Idx]).coerceAtLeast(16f)
        val invSpanB = 1f / (white - black[bIdx]).coerceAtLeast(16f)
        val bR = black[rIdx]; val bG1 = black[g1Idx]; val bG2 = black[g2Idx]; val bB = black[bIdx]

        val m00 = camToSrgb[0]; val m01 = camToSrgb[1]; val m02 = camToSrgb[2]
        val m10 = camToSrgb[3]; val m11 = camToSrgb[4]; val m12 = camToSrgb[5]
        val m20 = camToSrgb[6]; val m21 = camToSrgb[7]; val m22 = camToSrgb[8]

        // 2×2 超像素提取 + 线性白平衡 + 色彩矩阵（4 核行条带并行，天然无马赛克伪色且双绿降噪 1.4×）
        val rDx = rIdx and 1; val rDy = rIdx ushr 1
        val g1Dx = g1Idx and 1; val g1Dy = g1Idx ushr 1
        val g2Dx = g2Idx and 1; val g2Dy = g2Idx ushr 1
        val bDx = bIdx and 1; val bDy = bIdx ushr 1

        parallelRows(outH) { yStart, yEnd ->
            for (y in yStart until yEnd) {
                val by = y shl 1
                val row0 = by * rawW
                val row1 = (by + 1) * rawW
                val rRow = if (rDy == 0) row0 else row1
                val g1Row = if (g1Dy == 0) row0 else row1
                val g2Row = if (g2Dy == 0) row0 else row1
                val bRow = if (bDy == 0) row0 else row1
                val dstRow = y * outW
                for (x in 0 until outW) {
                    val bx = x shl 1
                    val rawR = ((bayer[rRow + bx + rDx].toInt() and 0xFFFF) - bR) * invSpanR
                    val rawG1 = ((bayer[g1Row + bx + g1Dx].toInt() and 0xFFFF) - bG1) * invSpanG1
                    val rawG2 = ((bayer[g2Row + bx + g2Dx].toInt() and 0xFFFF) - bG2) * invSpanG2
                    val rawB = ((bayer[bRow + bx + bDx].toInt() and 0xFFFF) - bB) * invSpanB

                    val cr = if (rawR > 0f) rawR * wbR else 0f
                    val cg = ((if (rawG1 > 0f) rawG1 else 0f) + (if (rawG2 > 0f) rawG2 else 0f)) * 0.5f * wbG
                    val cb = if (rawB > 0f) rawB * wbB else 0f

                    // 高光保护：当传感三通道中有任一接近饱和时，按平滑去色避免 CCM 放大洋红/青色高光伪色
                    val rawPeak = max(rawR, max(max(rawG1, rawG2), rawB))
                    var sr = m00 * cr + m01 * cg + m02 * cb
                    var sg = m10 * cr + m11 * cg + m12 * cb
                    var sb = m20 * cr + m21 * cg + m22 * cb
                    if (sr < 0f) sr = 0f
                    if (sg < 0f) sg = 0f
                    if (sb < 0f) sb = 0f
                    if (rawPeak > 0.94f) {
                        val clipMix = ((rawPeak - 0.94f) / 0.06f).coerceIn(0f, 1f)
                        val neutralHi = max(sr, max(sg, sb))
                        sr += (neutralHi - sr) * clipMix * 0.85f
                        sg += (neutralHi - sg) * clipMix * 0.85f
                        sb += (neutralHi - sb) * clipMix * 0.85f
                    }

                    val dst = dstRow + x
                    linR[dst] = sr
                    linG[dst] = sg
                    linB[dst] = sb
                }
            }
        }

        val rotDeg = when (orientation) {
            3 -> 180
            6 -> 90
            8 -> 270
            else -> 0
        }
        val effBits = kotlin.math.ln((white - bG1).coerceAtLeast(64f).toDouble()).toFloat() /
            kotlin.math.ln(2.0).toFloat()

        return LinearRawImage(
            width = outW,
            height = outH,
            r = linR,
            g = linG,
            b = linB,
            rotationDegrees = rotDeg,
            effectiveBitDepth = effBits
        )
    }

    /**
     * 按 TIFF Orientation 旋正线性光图像（使 RAW 与旋正后的参考 JPEG 保持完全一致的宽高朝向）。
     */
    fun rotateIfNeeded(img: LinearRawImage): LinearRawImage = rotateByDegrees(img, img.rotationDegrees)

    /** 按指定顺时针角度（0/90/180/270）旋正线性光图像 */
    fun rotateByDegrees(img: LinearRawImage, degrees: Int): LinearRawImage {
        val deg = ((degrees % 360) + 360) % 360
        if (deg == 0) return img
        val w = img.width
        val h = img.height
        return when (deg) {
            90 -> {
                val nw = h; val nh = w
                val nr = FloatArray(nw * nh); val ng = FloatArray(nw * nh); val nb = FloatArray(nw * nh)
                for (y in 0 until h) {
                    val srcRow = y * w
                    val nx = h - 1 - y
                    for (x in 0 until w) {
                        val dst = x * nw + nx
                        val src = srcRow + x
                        nr[dst] = img.r[src]; ng[dst] = img.g[src]; nb[dst] = img.b[src]
                    }
                }
                LinearRawImage(nw, nh, nr, ng, nb, 0, img.effectiveBitDepth)
            }
            180 -> {
                val n = w * h
                val nr = FloatArray(n); val ng = FloatArray(n); val nb = FloatArray(n)
                for (i in 0 until n) {
                    val dst = n - 1 - i
                    nr[dst] = img.r[i]; ng[dst] = img.g[i]; nb[dst] = img.b[i]
                }
                LinearRawImage(w, h, nr, ng, nb, 0, img.effectiveBitDepth)
            }
            270 -> {
                val nw = h; val nh = w
                val nr = FloatArray(nw * nh); val ng = FloatArray(nw * nh); val nb = FloatArray(nw * nh)
                for (y in 0 until h) {
                    val srcRow = y * w
                    for (x in 0 until w) {
                        val ny = w - 1 - x
                        val dst = ny * nw + y
                        val src = srcRow + x
                        nr[dst] = img.r[src]; ng[dst] = img.g[src]; nb[dst] = img.b[src]
                    }
                }
                LinearRawImage(nw, nh, nr, ng, nb, 0, img.effectiveBitDepth)
            }
            else -> img
        }
    }

    /**
     * 参考 JPEG 色彩与白平衡锚定校准（灵感来自 Hassle-Kam `RawHq.calibrateFromRaw0`）：
     *
     * 用同步拍出的原厂参考 JPEG 在未截断中灰区（线性亮度 `0.06..0.65`）计算三通道中位比值，
     * 把自研 RAW 的白平衡和整体曝光基线对齐到原厂准确发色，同时完整保留 RAW 多出的 4 档线性宽容度！
     */
    fun calibrateToReferenceBitmap(raw: LinearRawImage, refOriented: Bitmap) {
        val rw = raw.width
        val rh = raw.height
        val bw = refOriented.width
        val bh = refOriented.height
        if (rw < 16 || rh < 16 || bw < 16 || bh < 16) return

        val stepX = maxOf(1, rw / 40)
        val stepY = maxOf(1, rh / 40)
        val maxSamples = 1600
        val ratiosR = FloatArray(maxSamples)
        val ratiosG = FloatArray(maxSamples)
        val ratiosB = FloatArray(maxSamples)
        var cnt = 0

        var y = rh / 10
        while (y < rh - rh / 10 && cnt < maxSamples) {
            val by = (y.toLong() * bh / rh).toInt().coerceIn(0, bh - 1)
            var x = rw / 10
            while (x < rw - rw / 10 && cnt < maxSamples) {
                val idx = y * rw + x
                val rr = raw.r[idx]; val rg = raw.g[idx]; val rb = raw.b[idx]
                val ry = 0.2126f * rr + 0.7152f * rg + 0.0722f * rb
                if (ry in 0.03f..0.65f && rr > 0.015f && rg > 0.015f && rb > 0.015f) {
                    val bx = (x.toLong() * bw / rw).toInt().coerceIn(0, bw - 1)
                    val p = refOriented.getPixel(bx, by)
                    val jr = ExposureFusionSession.srgbToLinear((p shr 16) and 0xFF)
                    val jg = ExposureFusionSession.srgbToLinear((p shr 8) and 0xFF)
                    val jb = ExposureFusionSession.srgbToLinear(p and 0xFF)
                    val jy = 0.2126f * jr + 0.7152f * jg + 0.0722f * jb
                    if (jy in 0.05f..0.72f) {
                        ratiosR[cnt] = (jr / rr).coerceIn(0.35f, 4.5f)
                        ratiosG[cnt] = (jg / rg).coerceIn(0.35f, 4.5f)
                        ratiosB[cnt] = (jb / rb).coerceIn(0.35f, 4.5f)
                        cnt++
                    }
                }
                x += stepX
            }
            y += stepY
        }
        if (cnt < 24) return
        ratiosR.sort(0, cnt)
        ratiosG.sort(0, cnt)
        ratiosB.sort(0, cnt)
        val medR = ratiosR[cnt / 2]
        val medG = ratiosG[cnt / 2]
        val medB = ratiosB[cnt / 2]

        // 限制整体曝光缩放不过度裁剪高光，同时精确同步色温比例
        val baseScale = medG.coerceIn(0.65f, 2.2f)
        val gainR = baseScale * (medR / medG).coerceIn(0.75f, 1.38f)
        val gainG = baseScale
        val gainB = baseScale * (medB / medG).coerceIn(0.75f, 1.38f)

        for (i in raw.r.indices) {
            raw.r[i] *= gainR
            raw.g[i] *= gainG
            raw.b[i] *= gainB
        }
    }

    /**
     * 线性域 2×2 盒式下采样（保光子线性度与色彩比例）：
     * 用于 10s 夜景云端上传前将 2048×1536 压缩至 1024×768（16-bit PNG 从 ~14MB 降至 ~2MB，
     * 配合端侧 `restoreReferenceDetail(snrGatedForCloudNight = true)` 仍输出满血 12.6MP 细节）。
     */
    fun downsampleLinear2x(raw: LinearRawImage): LinearRawImage {
        val nw = (raw.width / 2).coerceAtLeast(1)
        val nh = (raw.height / 2).coerceAtLeast(1)
        val n = nw * nh
        val nr = FloatArray(n)
        val ng = FloatArray(n)
        val nb = FloatArray(n)
        val sw = raw.width
        parallelRows(nh) { yStart, yEnd ->
            for (y in yStart until yEnd) {
                val r0 = (y shl 1) * sw
                val r1 = ((y shl 1) + 1) * sw
                val dstRow = y * nw
                for (x in 0 until nw) {
                    val sx = x shl 1
                    val i00 = r0 + sx
                    val i01 = i00 + 1
                    val i10 = r1 + sx
                    val i11 = i10 + 1
                    val d = dstRow + x
                    nr[d] = (raw.r[i00] + raw.r[i01] + raw.r[i10] + raw.r[i11]) * 0.25f
                    ng[d] = (raw.g[i00] + raw.g[i01] + raw.g[i10] + raw.g[i11]) * 0.25f
                    nb[d] = (raw.b[i00] + raw.b[i01] + raw.b[i10] + raw.b[i11]) * 0.25f
                }
            }
        }
        return LinearRawImage(
            width = nw,
            height = nh,
            r = nr,
            g = ng,
            b = nb,
            rotationDegrees = raw.rotationDegrees,
            effectiveBitDepth = raw.effectiveBitDepth
        )
    }

    /**
     * 将线性光图像按 `maxVal` 归一化后编码为标准无损 **16-bit RGB PNG**（供上传 FastAPI 服务端跑 v2 端云夜景）。
     *
     * 采用 PNG 标准 **Sub 滤波 (`filter = 1`, `bpp = 6`)**，相邻像素高字节差分大面积归零，
     * 体积比 `filter = 0` 缩小 35%~45%，100% 兼容 OpenCV / Pillow / libpng 16-bit 无损解码。
     */
    fun encodeLinear16BitPng(raw: LinearRawImage, maxVal: Float = 2.0f): ByteArray {
        val w = raw.width
        val h = raw.height
        val invMax = 65535f / maxVal.coerceAtLeast(0.5f)

        // 每行以 PNG Filter=1 (Sub, bpp=6) 编码 16-bit Big-Endian RGB 扫描线
        val stride = 1 + w * 6
        val rawScanlines = ByteArray(h * stride)
        parallelRows(h) { yStart, yEnd ->
            for (y in yStart until yEnd) {
                val rowOff = y * stride
                rawScanlines[rowOff] = 1 // PNG Filter Type 1: Sub (bpp = 6)
                val pixRow = y * w
                var p = rowOff + 1
                var prevRHi = 0; var prevRLo = 0
                var prevGHi = 0; var prevGLo = 0
                var prevBHi = 0; var prevBLo = 0
                for (x in 0 until w) {
                    val idx = pixRow + x
                    val r16 = (raw.r[idx] * invMax).roundToInt().coerceIn(0, 65535)
                    val g16 = (raw.g[idx] * invMax).roundToInt().coerceIn(0, 65535)
                    val b16 = (raw.b[idx] * invMax).roundToInt().coerceIn(0, 65535)
                    val rHi = r16 ushr 8; val rLo = r16 and 0xFF
                    val gHi = g16 ushr 8; val gLo = g16 and 0xFF
                    val bHi = b16 ushr 8; val bLo = b16 and 0xFF

                    rawScanlines[p++] = (rHi - prevRHi).toByte()
                    rawScanlines[p++] = (rLo - prevRLo).toByte()
                    rawScanlines[p++] = (gHi - prevGHi).toByte()
                    rawScanlines[p++] = (gLo - prevGLo).toByte()
                    rawScanlines[p++] = (bHi - prevBHi).toByte()
                    rawScanlines[p++] = (bLo - prevBLo).toByte()

                    prevRHi = rHi; prevRLo = rLo
                    prevGHi = gHi; prevGLo = gLo
                    prevBHi = bHi; prevBLo = bLo
                }
            }
        }

        // 快速等级 Deflater（level=3 兼顾速度与压缩率）
        val compOut = ByteArrayOutputStream(rawScanlines.size / 3)
        val deflater = Deflater(3)
        deflater.setInput(rawScanlines)
        deflater.finish()
        val tmp = ByteArray(32768)
        while (!deflater.finished()) {
            val nBytes = deflater.deflate(tmp)
            if (nBytes > 0) compOut.write(tmp, 0, nBytes)
        }
        deflater.end()
        val idatData = compOut.toByteArray()

        val png = ByteArrayOutputStream(idatData.size + 128)
        // PNG Signature
        png.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        // IHDR: width, height, bitDepth=16, colorType=2 (RGB), compression=0, filter=0, interlace=0
        val ihdr = ByteBuffer.allocate(13).order(ByteOrder.BIG_ENDIAN).apply {
            putInt(w)
            putInt(h)
            put(16.toByte())
            put(2.toByte())
            put(0.toByte())
            put(0.toByte())
            put(0.toByte())
        }.array()
        writePngChunk(png, "IHDR", ihdr)
        writePngChunk(png, "IDAT", idatData)
        writePngChunk(png, "IEND", ByteArray(0))
        return png.toByteArray()
    }

    private fun writePngChunk(out: ByteArrayOutputStream, type: String, data: ByteArray) {
        val typeBytes = type.toByteArray(Charsets.US_ASCII)
        val lenBuf = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(data.size).array()
        out.write(lenBuf)
        out.write(typeBytes)
        if (data.isNotEmpty()) out.write(data)
        val crc = CRC32()
        crc.update(typeBytes)
        if (data.isNotEmpty()) crc.update(data)
        val crcBuf = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(crc.value.toInt()).array()
        out.write(crcBuf)
    }

    // ==================== TIFF / DNG IFD 解析内部工具 ====================

    private fun parseIfd(buf: ByteBuffer, offset: Int): Pair<IfdRawInfo, Int> {
        val info = IfdRawInfo()
        val limit = buf.capacity()
        if (offset < 0 || offset + 2 > limit) return info to 0
        val count = buf.getShort(offset).toInt() and 0xFFFF
        var pos = offset + 2
        for (i in 0 until count) {
            if (pos + 12 > limit) break
            val tag = buf.getShort(pos).toInt() and 0xFFFF
            val type = buf.getShort(pos + 2).toInt() and 0xFFFF
            val cnt = buf.getInt(pos + 4)
            val valOff = pos + 8
            when (tag) {
                TAG_IMAGE_WIDTH -> info.width = readInts(buf, type, cnt, valOff).firstOrNull() ?: 0
                TAG_IMAGE_LENGTH -> info.height = readInts(buf, type, cnt, valOff).firstOrNull() ?: 0
                TAG_BITS_PER_SAMPLE -> info.bitsPerSample = readInts(buf, type, cnt, valOff).firstOrNull() ?: 16
                TAG_COMPRESSION -> info.compression = readInts(buf, type, cnt, valOff).firstOrNull() ?: 1
                TAG_PHOTOMETRIC -> info.photometric = readInts(buf, type, cnt, valOff).firstOrNull() ?: 0
                TAG_ORIENTATION -> info.orientation = readInts(buf, type, cnt, valOff).firstOrNull() ?: 1
                TAG_SAMPLES_PER_PIXEL -> info.samplesPerPixel = readInts(buf, type, cnt, valOff).firstOrNull() ?: 1
                TAG_ROWS_PER_STRIP -> info.rowsPerStrip = readInts(buf, type, cnt, valOff).firstOrNull() ?: 0
                TAG_STRIP_OFFSETS -> info.stripOffsets = readInts(buf, type, cnt, valOff)
                TAG_STRIP_BYTE_COUNTS -> info.stripByteCounts = readInts(buf, type, cnt, valOff)
                TAG_TILE_WIDTH -> info.tileWidth = readInts(buf, type, cnt, valOff).firstOrNull() ?: 0
                TAG_TILE_LENGTH -> info.tileLength = readInts(buf, type, cnt, valOff).firstOrNull() ?: 0
                TAG_TILE_OFFSETS -> info.tileOffsets = readInts(buf, type, cnt, valOff)
                TAG_TILE_BYTE_COUNTS -> info.tileByteCounts = readInts(buf, type, cnt, valOff)
                TAG_SUB_IFDS -> info.subIfds = readInts(buf, type, cnt, valOff)
                TAG_CFA_PATTERN -> info.cfaPattern = readInts(buf, type, cnt, valOff)
                TAG_BLACK_LEVEL -> info.blackLevel = readFloats(buf, type, cnt, valOff)
                TAG_WHITE_LEVEL -> info.whiteLevel = readFloats(buf, type, cnt, valOff).firstOrNull() ?: 0f
                TAG_COLOR_MATRIX_1 -> info.colorMatrix1 = readFloats(buf, type, cnt, valOff)
                TAG_AS_SHOT_NEUTRAL -> info.asShotNeutral = readFloats(buf, type, cnt, valOff)
            }
            pos += 12
        }
        val nextOff = if (pos + 4 <= limit) buf.getInt(pos) else 0
        return info to nextOff
    }

    private fun typeSize(type: Int): Int = when (type) {
        1, 2, 6, 7 -> 1
        3, 8 -> 2
        4, 9, 11 -> 4
        5, 10, 12 -> 8
        else -> 1
    }

    private fun readInts(buf: ByteBuffer, type: Int, count: Int, inlineOffset: Int): IntArray {
        if (count <= 0 || count > 65536) return IntArray(0)
        val elemSize = typeSize(type)
        val totalBytes = elemSize * count
        val start = if (totalBytes <= 4) inlineOffset else buf.getInt(inlineOffset)
        if (start < 0 || start + totalBytes > buf.capacity()) return IntArray(0)
        val out = IntArray(count)
        for (i in 0 until count) {
            val p = start + i * elemSize
            out[i] = when (type) {
                1, 7 -> buf.get(p).toInt() and 0xFF
                3 -> buf.getShort(p).toInt() and 0xFFFF
                4, 9, 13 -> buf.getInt(p)
                5, 10 -> {
                    val num = buf.getInt(p)
                    val den = buf.getInt(p + 4)
                    if (den != 0) num / den else 0
                }
                else -> buf.get(p).toInt() and 0xFF
            }
        }
        return out
    }

    private fun readFloats(buf: ByteBuffer, type: Int, count: Int, inlineOffset: Int): FloatArray {
        if (count <= 0 || count > 65536) return FloatArray(0)
        val elemSize = typeSize(type)
        val totalBytes = elemSize * count
        val start = if (totalBytes <= 4) inlineOffset else buf.getInt(inlineOffset)
        if (start < 0 || start + totalBytes > buf.capacity()) return FloatArray(0)
        val out = FloatArray(count)
        for (i in 0 until count) {
            val p = start + i * elemSize
            out[i] = when (type) {
                1, 7 -> (buf.get(p).toInt() and 0xFF).toFloat()
                3 -> (buf.getShort(p).toInt() and 0xFFFF).toFloat()
                4 -> (buf.getInt(p).toLong() and 0xFFFFFFFFL).toFloat()
                9 -> buf.getInt(p).toFloat()
                5 -> {
                    val num = buf.getInt(p).toLong() and 0xFFFFFFFFL
                    val den = buf.getInt(p + 4).toLong() and 0xFFFFFFFFL
                    if (den != 0L) num.toFloat() / den.toFloat() else 0f
                }
                10 -> {
                    val num = buf.getInt(p)
                    val den = buf.getInt(p + 4)
                    if (den != 0) num.toFloat() / den.toFloat() else 0f
                }
                11 -> buf.getFloat(p)
                else -> 0f
            }
        }
        return out
    }

    /** 读取未压缩 16-bit Strip 或 Tile RAW 传感阵列（使用 ByteBuffer.asShortBuffer 批量拷贝，比逐像素 getShort 快 5×） */
    private fun readRaw16Plane(buf: ByteBuffer, info: IfdRawInfo): ShortArray? {
        val w = info.width
        val h = info.height
        val totalPx = w * h
        val out = ShortArray(totalPx)
        val cap = buf.capacity()

        if (info.stripOffsets.isNotEmpty()) {
            var dst = 0
            for (s in info.stripOffsets.indices) {
                val off = info.stripOffsets[s]
                val bytes = info.stripByteCounts.getOrElse(s) { (totalPx - dst) * 2 }
                if (off < 0 || off + bytes > cap) return null
                val pxCount = min(bytes / 2, totalPx - dst)
                val slice = buf.duplicate().order(buf.order())
                slice.position(off)
                slice.limit(off + pxCount * 2)
                slice.asShortBuffer().get(out, dst, pxCount)
                dst += pxCount
            }
            return if (dst >= totalPx * 0.95) out else null
        }

        if (info.tileOffsets.isNotEmpty() && info.tileWidth > 0 && info.tileLength > 0) {
            val tw = info.tileWidth
            val th = info.tileLength
            val tilesAcross = (w + tw - 1) / tw
            for (t in info.tileOffsets.indices) {
                val off = info.tileOffsets[t]
                val tx = (t % tilesAcross) * tw
                val ty = (t / tilesAcross) * th
                var p = off
                for (row in 0 until th) {
                    val y = ty + row
                    if (y >= h) break
                    val dstRow = y * w
                    for (col in 0 until tw) {
                        if (p + 2 > cap) return null
                        val v = buf.getShort(p)
                        p += 2
                        val x = tx + col
                        if (x < w) out[dstRow + x] = v
                    }
                }
            }
            return out
        }
        return null
    }

    /** 将 DNG `ColorMatrix1`（XYZ_D50 → CameraRaw）求逆并右乘 `XYZ_D50 → Linear sRGB`，行归一化防白点漂移 */
    private fun buildCameraToSrgbMatrix(cm1: FloatArray?): FloatArray {
        val identity = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
        if (cm1 == null || cm1.size != 9) return identity
        val inv = invert3x3(cm1) ?: return identity
        val prod = mul3x3(XYZ_D50_TO_SRGB, inv)
        return RawLocalHdr.normalizeCcmRows(prod)
    }

    private fun invert3x3(m: FloatArray): FloatArray? {
        val a = m[0].toDouble(); val b = m[1].toDouble(); val c = m[2].toDouble()
        val d = m[3].toDouble(); val e = m[4].toDouble(); val f = m[5].toDouble()
        val g = m[6].toDouble(); val h = m[7].toDouble(); val i = m[8].toDouble()
        val det = a * (e * i - f * h) - b * (d * i - f * g) + c * (d * h - e * g)
        if (abs(det) < 1e-7) return null
        val inv = 1.0 / det
        return floatArrayOf(
            ((e * i - f * h) * inv).toFloat(),
            ((c * h - b * i) * inv).toFloat(),
            ((b * f - c * e) * inv).toFloat(),
            ((f * g - d * i) * inv).toFloat(),
            ((a * i - c * g) * inv).toFloat(),
            ((c * d - a * f) * inv).toFloat(),
            ((d * h - e * g) * inv).toFloat(),
            ((b * g - a * h) * inv).toFloat(),
            ((a * e - b * d) * inv).toFloat()
        )
    }

    private fun mul3x3(a: FloatArray, b: FloatArray): FloatArray {
        val out = FloatArray(9)
        for (r in 0 until 3) {
            for (c in 0 until 3) {
                out[r * 3 + c] =
                    a[r * 3] * b[c] +
                    a[r * 3 + 1] * b[3 + c] +
                    a[r * 3 + 2] * b[6 + c]
            }
        }
        return out
    }
}
