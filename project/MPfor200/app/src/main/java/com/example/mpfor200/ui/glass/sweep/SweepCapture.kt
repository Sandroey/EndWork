package com.example.mpfor200.ui.glass.sweep

import android.app.Activity
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import com.example.mpfor200.ui.effects.AppSuccessCelebrationVisuals
import kotlin.math.max
import kotlin.math.min

/**
 * 抓一帧整窗，顺手做两级预模糊。
 *
 * 为什么不用 Compose 的 `GraphicsLayer.toImageBitmap()`：AI 按钮在 NavOverlay 里、
 * 和页面内容不在同一个 GraphicsLayer 上，抓那个层会丢掉导航条；而 PixelCopy 拿到的
 * 就是屏幕上真有的一帧，和新页面「边到边」对齐。
 *
 * 预模糊必须在 AGSL 之外做：RuntimeShader 没有 mipmap / textureLod，
 * 渐进模糊只能靠几张已经糊好的位图当输入。
 */
object SweepCapture {

    /** 模糊版相对原图的缩比：4 倍降采样正好够，再大画质掉得明显 */
    private const val DOWNSCALE = 4

    /** 降采样后每级模糊的盒半径（3 遍盒模糊 ≈ 高斯） */
    private const val NEAR_RADIUS = 4
    private const val FAR_RADIUS = 8

    /**
     * 手上有没有一次抓图还没落地。
     *
     * 快点点的时候，抬手（onClick）离按下只有几毫秒，抓图肯定还没回来；
     * 这时候如果直接 startActivity，新窗口第一帧就没有截图垫底 —— 会闪。
     * 所以调用方要等这个标志落下再切页面（长按则天然已经落下，不额外等）。
     */
    @Volatile
    var busy: Boolean = false
        private set

    fun capture(
        activity: Activity,
        origin: Offset,
        startRadius: Float,
        dark: Boolean,
        onDone: (SweepFrame?) -> Unit
    ) {
        busy = true
        fun done(frame: SweepFrame?) {
            // 先交出去再落标志：等的人一看到 busy=false 就会去 take()
            onDone(frame)
            busy = false
        }

        val decor = activity.window?.decorView ?: return done(null)
        val w = decor.width
        val h = decor.height
        if (w <= 0 || h <= 0) return done(null)
        // The live top-level decoration owns its own elapsed time; do not
        // capture it into a frozen navigation frame or delay navigation for it.
        val captureStamp = AppSuccessCelebrationVisuals.captureStamp(activity) ?: return done(null)

        val shot = runCatching {
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        }.getOrNull() ?: return done(null)
        val main = Handler(Looper.getMainLooper())

        runCatching {
            PixelCopy.request(activity.window, shot, { result ->
                if (result != PixelCopy.SUCCESS ||
                    !AppSuccessCelebrationVisuals.captureStillSafe(activity,captureStamp)) {
                    shot.recycle()
                    done(null)
                    return@request
                }
                // 模糊放后台：3 遍盒模糊在 305×678 上约 10–20ms，别占主线程
                Thread {
                    val frame = runCatching { build(shot, origin, startRadius, dark) }.getOrNull()
                    shot.recycle()
                    main.post {
                        if (AppSuccessCelebrationVisuals.captureStillSafe(activity,captureStamp)) {
                            done(frame)
                        } else {
                            frame?.recycle()
                            done(null)
                        }
                    }
                }.apply { priority = Thread.NORM_PRIORITY - 1 }.start()
            }, main)
        }.onFailure {
            shot.recycle()
            done(null)
        }
    }

    private fun build(
        shot: Bitmap,
        origin: Offset,
        startRadius: Float,
        dark: Boolean
    ): SweepFrame {
        val sw = max(shot.width / DOWNSCALE, 1)
        val sh = max(shot.height / DOWNSCALE, 1)
        val small = Bitmap.createScaledBitmap(shot, sw, sh, true)

        // 原图要留着：波前的透镜位移在 1:1 下才不糊。
        // 必须 copy —— 调用方随后会 recycle shot。
        val sharp = shot.copy(Bitmap.Config.ARGB_8888, false)

        val near = blur(small, NEAR_RADIUS)
        val far = blur(small, FAR_RADIUS)
        small.recycle()

        return SweepFrame(
            sharp = sharp,
            near = near,
            far = far,
            downscale = DOWNSCALE,
            origin = origin,
            startRadius = startRadius,
            windowSize = IntSize(shot.width, shot.height),
            dark = dark
        )
    }

    private fun blur(src: Bitmap, radius: Int): Bitmap {
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        repeat(3) {
            boxPass(px, w, h, radius)
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    /** 横一遍、竖一遍的滑动窗口；半径小（4–8），直接算比查表快 */
    private fun boxPass(px: IntArray, w: Int, h: Int, r: Int) {
        if (r <= 0) return
        val tmp = IntArray(px.size)
        val span = 2 * r + 1
        val lastX = w - 1
        val lastY = h - 1

        // 横向
        for (y in 0 until h) {
            val row = y * w
            var sr = 0
            var sg = 0
            var sb = 0
            for (i in -r..r) {
                val c = px[row + i.coerceIn(0, lastX)]
                sr += (c shr 16) and 0xFF
                sg += (c shr 8) and 0xFF
                sb += c and 0xFF
            }
            for (x in 0 until w) {
                tmp[row + x] = (0xFF shl 24) or
                    ((sr / span) shl 16) or
                    ((sg / span) shl 8) or
                    (sb / span)
                val out = px[row + (x - r).coerceIn(0, lastX)]
                val into = px[row + (x + r + 1).coerceIn(0, lastX)]
                sr += ((into shr 16) and 0xFF) - ((out shr 16) and 0xFF)
                sg += ((into shr 8) and 0xFF) - ((out shr 8) and 0xFF)
                sb += (into and 0xFF) - (out and 0xFF)
            }
        }

        // 纵向
        for (x in 0 until w) {
            var sr = 0
            var sg = 0
            var sb = 0
            for (i in -r..r) {
                val c = tmp[i.coerceIn(0, lastY) * w + x]
                sr += (c shr 16) and 0xFF
                sg += (c shr 8) and 0xFF
                sb += c and 0xFF
            }
            for (y in 0 until h) {
                px[y * w + x] = (0xFF shl 24) or
                    ((sr / span) shl 16) or
                    ((sg / span) shl 8) or
                    (sb / span)
                val out = tmp[(y - r).coerceIn(0, lastY) * w + x]
                val into = tmp[(y + r + 1).coerceIn(0, lastY) * w + x]
                sr += ((into shr 16) and 0xFF) - ((out shr 16) and 0xFF)
                sg += ((into shr 8) and 0xFF) - ((out shr 8) and 0xFF)
                sb += (into and 0xFF) - (out and 0xFF)
            }
        }
    }
}