package com.example.mpfor200.imaging

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO

/**
 * 滤镜接触印相（开发期目视检查用）。
 *
 * 用一张合成的"准照片"（天空渐变 + 绿色植被 + 肤色 + 镜面高光 + 深色阴影）
 * 跑完「原图 + 8 个预设」，拼成一张 3×3 的对照图写到 build/filter-sheet/sheet.png。
 *
 * 这不是精度测试（精度在 FilterProcessorTest 里），而是每次调参数后
 * 快速看一眼九个影调是否都还在"照片"的范围内、有没有哪个偏色过头。
 */
class FilterProcessorSheetTest {

    private fun argb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    /** 320×240 的合成场景：上 45% 天空、中间植被、右下肤色块、左侧深阴影、右上高光 */
    private fun scene(w: Int = 320, h: Int = 240): IntArray {
        val px = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val fx = x.toFloat() / w
                val fy = y.toFloat() / h
                val i = y * w + x
                px[i] = when {
                    // 镜面高光（右上）
                    (fx - 0.82f) * (fx - 0.82f) + (fy - 0.18f) * (fy - 0.18f) < 0.006f ->
                        argb(248, 244, 236)
                    // 肤色块（右下）
                    fx in 0.62f..0.86f && fy in 0.62f..0.92f ->
                        argb(224, 176, 146)
                    // 天空（上部）
                    fy < 0.45f -> {
                        val t = fy / 0.45f
                        argb((86 + 60 * t).toInt(), (140 + 50 * t).toInt(), (205 + 30 * t).toInt())
                    }
                    // 植被（中下部）
                    else -> {
                        val t = (fy - 0.45f) / 0.55f
                        argb((54 + 34 * t).toInt(), (86 + 58 * t).toInt(), (52 + 26 * t).toInt())
                    }
                }
            }
        }
        // 左侧深阴影：检验黑场抬升/压缩
        for (y in 0 until h) {
            for (x in 0 until w / 6) {
                px[y * w + x] = argb(12, 13, 16)
            }
        }
        return px
    }

    @Test
    fun generateContactSheet() {
        val w = 320
        val h = 240
        val base = scene(w, h)
        val tiles = PhotoStyle.CHOICES.map { style ->
            base.copyOf().also {
                FilterProcessor.apply(it, w, h, style, style.defaultStrength, adaptive = true)
            }
        }

        // 3×3 拼图
        val cols = 3
        val rows = 3
        val sheetW = w * cols
        val sheetH = h * rows
        val sheet = IntArray(sheetW * sheetH)
        tiles.forEachIndexed { index, tile ->
            val ox = (index % cols) * w
            val oy = (index / cols) * h
            for (y in 0 until h) {
                System.arraycopy(tile, y * w, sheet, (oy + y) * sheetW + ox, w)
            }
        }

        val outDir = File("build/filter-sheet").apply { mkdirs() }
        val img = java.awt.image.BufferedImage(sheetW, sheetH, java.awt.image.BufferedImage.TYPE_INT_RGB)
        img.setRGB(0, 0, sheetW, sheetH, sheet, 0, sheetW)
        ImageIO.write(img, "png", File(outDir, "sheet.png"))

        assertTrue("接触印相应生成", File(outDir, "sheet.png").length() > 0)
        // 每档都必须与原图不同（原图除外）
        PhotoStyle.ALL.forEachIndexed { i, style ->
            val idx = PhotoStyle.CHOICES.indexOf(style)
            val same = tiles[idx].contentEquals(base)
            assertTrue("「${style.label}」应产生可见变化", !same)
        }
    }

    /**
     * 粗略测逐像素管线的成本（只打印，不做断言，避免 CI 抖动）。
     * 编辑器预览是 1080 长边，这里按 1080×1350 跑 10 次取均值。
     */
    @Test
    fun benchmarkRough() {
        val px = scene(1080, 1350)
        repeat(3) { FilterProcessor.apply(px.copyOf(), 1080, 1350, PhotoStyle.FILM, 0.9f) }
        val started = System.nanoTime()
        repeat(10) { FilterProcessor.apply(px.copyOf(), 1080, 1350, PhotoStyle.FILM, 0.9f) }
        val ms = (System.nanoTime() - started) / 1e6 / 10
        println("FilterProcessor(adaptive) 1080x1350 avg = ${"%.1f".format(ms)} ms (desktop JVM)")
    }
}