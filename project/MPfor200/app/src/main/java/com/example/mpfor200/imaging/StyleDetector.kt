package com.example.mpfor200.imaging

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.sqrt

/**
 * 滤镜识别：把一张图粗略归到 [PhotoStyle] 的 8 个预设里。
 *
 * 【为什么要它】
 * 「拍同款」要知道对方用了什么滤镜。新作品在发布时会把滤镜标签写进库，直接读即可；
 * 但历史作品很多没有这个字段，这时就按画面特征反推一个最接近的预设，
 * 而不是一律退回「通透」——那等于没识别。
 *
 * 【怎么判断】
 * 只取 64×64 缩略后统计四个量：
 *   · 亮度均值 → 区分暗调 / 亮调；
 *   · 亮度标准差 → 对比度，电影、徕卡这类靠高对比；
 *   · HSV 的 S 均值 → 饱和度，富士偏高、哈苏偏淡；
 *   · R 与 B 的均值差 → 冷暖，胶片偏暖、通透偏冷。
 * 是一组经验阈值，不是模型；命不中就落到最中性的通透。
 */
object StyleDetector {

    /** 从网络图（缩略图即可）识别；下载/解码失败返回 null，由调用方兜底 */
    suspend fun detectFromUrl(ctx: Context, url: String): PhotoStyle? {
        if (url.isBlank()) return null
        val bitmap = runCatching {
            val request = ImageRequest.Builder(ctx)
                .data(url)
                .size(96)
                // 硬件位图不能 getPixel，这里必须关掉
                .allowHardware(false)
                .build()
            val drawable = ctx.imageLoader.execute(request).drawable
            when (drawable) {
                is BitmapDrawable -> drawable.bitmap
                null -> null
                else -> Bitmap.createBitmap(
                    max(1, drawable.intrinsicWidth),
                    max(1, drawable.intrinsicHeight),
                    Bitmap.Config.ARGB_8888
                ).also { canvasBitmap ->
                    val canvas = android.graphics.Canvas(canvasBitmap)
                    drawable.setBounds(0, 0, canvasBitmap.width, canvasBitmap.height)
                    drawable.draw(canvas)
                }
            }
        }.getOrNull() ?: return null

        return withContext(Dispatchers.Default) {
            runCatching { detect(bitmap) }.getOrNull()
        }
    }

    /** 纯统计分类，不依赖任何网络 */
    fun detect(source: Bitmap): PhotoStyle {
        val size = 64
        val small = Bitmap.createScaledBitmap(source, size, size, true)
        val hsv = FloatArray(3)
        var sumS = 0f
        var sumV = 0f
        var sumR = 0f
        var sumG = 0f
        var sumB = 0f
        var sumL = 0f
        var sumL2 = 0f

        for (y in 0 until size) {
            for (x in 0 until size) {
                val color = small.getPixel(x, y)
                val r = (color shr 16 and 0xFF) / 255f
                val g = (color shr 8 and 0xFF) / 255f
                val b = (color and 0xFF) / 255f
                sumR += r
                sumG += g
                sumB += b
                val luma = 0.299f * r + 0.587f * g + 0.114f * b
                sumL += luma
                sumL2 += luma * luma
                android.graphics.Color.RGBToHSV(
                    (r * 255).toInt(), (g * 255).toInt(), (b * 255).toInt(), hsv
                )
                sumS += hsv[1]
                sumV += hsv[2]
            }
        }
        if (small !== source) small.recycle()

        val total = (size * size).toFloat()
        val meanLuma = sumL / total
        val contrast = sqrt(max(0f, sumL2 / total - meanLuma * meanLuma))
        val saturation = sumS / total
        val brightness = sumV / total
        val warmth = (sumR - sumB) / total

        // 每个预设给一组「代表特征」，取最近的一类。
        // 之前用 if-else 逐条判断，只要有一个阈值没命中就直接落到通透，
        // 相当于没识别；改成距离比较后一定会给出一组里最接近的结果。
        // 四个维度：亮度 / 对比 / 饱和度 / 冷暖（-1 偏青 .. 1 偏黄）
        val centroids = listOf(
            PhotoStyle.JAPANESE to floatArrayOf(0.62f, 0.16f, 0.16f, -0.010f),
            PhotoStyle.FILM to floatArrayOf(0.50f, 0.18f, 0.22f, 0.070f),
            PhotoStyle.CLEAR to floatArrayOf(0.58f, 0.26f, 0.30f, -0.040f),
            PhotoStyle.CINEMA to floatArrayOf(0.42f, 0.30f, 0.38f, 0.010f),
            PhotoStyle.DARK to floatArrayOf(0.20f, 0.22f, 0.20f, 0.000f),
            PhotoStyle.LEICA to floatArrayOf(0.46f, 0.28f, 0.24f, 0.030f),
            PhotoStyle.FUJI to floatArrayOf(0.52f, 0.20f, 0.40f, -0.020f),
            PhotoStyle.HASSEL to floatArrayOf(0.66f, 0.16f, 0.14f, 0.020f)
        )
        val sample = floatArrayOf(
            brightness.coerceIn(0f, 1f),
            contrast.coerceIn(0f, 0.5f) * 2f,
            saturation.coerceIn(0f, 1f),
            warmth.coerceIn(-0.5f, 0.5f) * 2f
        )

        var best: PhotoStyle = PhotoStyle.CLEAR
        var bestDistance = Float.MAX_VALUE
        for ((style, centroid) in centroids) {
            var distance = 0f
            for (i in sample.indices) {
                val d = sample[i] - centroid[i]
                // 亮度/饱和度/冷暖更直观，权重给高一点；对比度权重低一些
                val weight = if (i == 1) 0.6f else 1.0f
                distance += weight * d * d
            }
            if (distance < bestDistance) {
                bestDistance = distance
                best = style
            }
        }
        android.util.Log.i(
            "StyleDetector",
            "detect b=%.3f c=%.3f s=%.3f w=%.3f -> %s".format(
                brightness, contrast, saturation, warmth, best.label
            )
        )
        return best
    }
}