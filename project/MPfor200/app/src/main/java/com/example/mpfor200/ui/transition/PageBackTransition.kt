package com.example.mpfor200.ui.transition

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Activity
import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.annotation.RequiresApi
import com.example.mpfor200.ui.effects.AppSuccessCelebrationVisuals
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * 跨 Activity 统一返回转场数学规格（左右侧镜像 + 前景内容直接覆盖模糊 + 零切窗刷新感）：
 *
 *  - **整页模糊 + 触发侧更深**：
 *    `b(u, p) = clamp(rightBaseBlur(p) + edgeWeight(u, fromRight) * leftExtraBlur(p), 0, 1)`；
 *  - **内容覆盖在模糊上（与模糊同步发生）**：
 *    - 目标页前景内容（文字/图标/图片/按钮）：`contentAlpha(b) = smoothstep(0.14, 0.68, b)`，
 *      随滑动率先清晰浮现并覆盖在模糊旧页之上；
 *    - 目标页空白底色：`bgAlpha(b) = b^1.75`，更柔和地压实，使右侧模糊旧页残影自然透出；
 *    - 目标页水平偏移自触发侧滑入（`±14% * (1 - p)^1.45 → 0`），跟手期与松手期由同一着色器无缝连续驱动，
 *      彻底消除切窗「刷新感」。
 */
internal object PageBackSpec {
    const val DURATION_MS = 460L
    const val GESTURE_MAX_PROGRESS = 0.68f
    const val GESTURE_FULL_SPAN_FRACTION = 0.44f
    const val COVER_GAMMA = 1.35f
    const val BG_COVER_GAMMA = 1.75f
    const val INCOMING_SHIFT_FRACTION = 0.14f
    const val INCOMING_SCALE_START = 0.98f
    const val OUTGOING_RECEDE_DROP = 0.012f
    const val CAPTURE_TIMEOUT_MS = 260L
    const val HANDOFF_TTL_MS = 3_000L

    fun smoothStep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0).coerceAtLeast(1e-5f)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /** 对侧边缘的基础整页模糊深度 [0, 1]（柔和起手、逐步加深） */
    fun rightBaseBlur(p: Float): Float {
        val c = p.coerceIn(0f, 1f)
        if (c <= 0f) return 0f
        return (0.16f * c.pow(0.65f) + 0.84f * c).coerceIn(0f, 1f)
    }

    /** 触发侧边缘相对对侧的额外模糊加深量 [0, 0.66] */
    fun leftExtraBlur(p: Float): Float {
        val c = p.coerceIn(0f, 1f)
        return if (c <= 0f) 0f else (0.66f * c.pow(0.62f))
    }

    /** 任意水平位置 u ∈ [0, 1] 在进度 p ∈ [0, 1] 下的模糊深度 b ∈ [0, 1]（触发侧更深、对侧更浅） */
    fun spatialBlurAt(u: Float, p: Float, fromRightEdge: Boolean = false): Float {
        val c = p.coerceIn(0f, 1f)
        if (c <= 0f) return 0f
        val x = u.coerceIn(0f, 1f)
        val edgeWeight = if (fromRightEdge) x else (1f - x)
        return (rightBaseBlur(c) + edgeWeight * leftExtraBlur(c)).coerceIn(0f, 1f)
    }

    /** 根据系统侧滑触点实时计算双向手势比例 [0, 1]（往前滑加深，往回滑减弱归零） */
    fun computeGestureRatio(
        touchX: Float,
        startTouchX: Float,
        screenWidth: Float,
        fromRightEdge: Boolean,
        fallbackProgress: Float
    ): Float {
        if (screenWidth <= 1f || touchX < 0f) return fallbackProgress.coerceIn(0f, 1f)
        val dist = if (fromRightEdge) (screenWidth - touchX).coerceAtLeast(0f) else touchX.coerceAtLeast(0f)
        val startDist = if (fromRightEdge) (screenWidth - startTouchX).coerceAtLeast(0f) else startTouchX.coerceAtLeast(0f)
        val slop = (startDist * 0.5f).coerceIn(0f, screenWidth * 0.045f)
        val span = (screenWidth * GESTURE_FULL_SPAN_FRACTION).coerceAtLeast(1f)
        return ((dist - slop) / span).coerceIn(0f, 1f)
    }

    /** 侧滑手势比例 g ∈ [0, 1] 映射为跟手模糊与内容覆盖进度 p ∈ [0, 0.68] */
    fun gestureToProgress(gestureRatio: Float): Float {
        val g = gestureRatio.coerceIn(0f, 1f)
        if (g <= 0f) return 0f
        return (g.pow(0.82f) * GESTURE_MAX_PROGRESS).coerceIn(0f, GESTURE_MAX_PROGRESS)
    }

    /** 新页控件显现的空间范围 [0, 1]：起手仅在触发侧窄边出现，随进度向对侧展开 */
    fun controlSpatialRevealAt(u: Float, p: Float, fromRightEdge: Boolean = false): Float {
        val prog = p.coerceIn(0f, 1f)
        if (prog <= 0f) return 0f
        val edgeDist = if (fromRightEdge) (1f - u.coerceIn(0f, 1f)) else u.coerceIn(0f, 1f)
        val front = prog * 1.45f
        return (1f - smoothStep(front - 0.36f, front + 0.06f, edgeDist)).coerceIn(0f, 1f)
    }

    /** 新页控件覆盖不透明度：起手淡、范围窄，随背景模糊加深显现更多且更清晰 */
    fun contentCoverAlphaAt(u: Float, p: Float, fromRightEdge: Boolean = false): Float {
        val prog = p.coerceIn(0f, 1f)
        if (prog <= 0f) return 0f
        val b = spatialBlurAt(u, prog, fromRightEdge)
        val spatial = controlSpatialRevealAt(u, prog, fromRightEdge)
        val blurDrive = smoothStep(0.18f, 0.88f, b)
        val progDrive = smoothStep(0.06f, 0.62f, prog)
        return (spatial * blurDrive * progDrive).coerceIn(0f, 1f)
    }

    /**
     * 新页空白底色覆盖不透明度：
     *  - 跟手期（committing = false）及过渡主体段（p ≤ 0.70）严格为 0，页面背景不出现、只出现控件；
     *  - 仅在松手落定收尾段（0.70 → 0.96）柔和压实底色，保证无刷新感交回实时页面。
     */
    fun backgroundCoverAlphaAt(p: Float, committing: Boolean): Float {
        if (!committing) return 0f
        return smoothStep(0.70f, 0.96f, p.coerceIn(0f, 1f))
    }

    /** 兼容降级路径（无缓存父页快照或 API < 33）下的总体覆盖比例 */
    fun coverAmountAt(u: Float, p: Float, coverRamp: Float = 1f, fromRightEdge: Boolean = false): Float {
        val b = spatialBlurAt(u, p, fromRightEdge)
        if (b <= 0f || coverRamp <= 0f) return 0f
        return (b.pow(COVER_GAMMA) * coverRamp.coerceIn(0f, 1f)).coerceIn(0f, 1f)
    }

    fun outgoingAlphaAt(u: Float, p: Float, coverRamp: Float = 1f, fromRightEdge: Boolean = false): Float =
        (1f - coverAmountAt(u, p, coverRamp, fromRightEdge)).coerceIn(0f, 1f)

    /** 目标新页同步滑入水平偏移（左侧返回负→0、右侧返回正→0）与微幅抬升 */
    fun incomingTransform(widthPx: Float, progress: Float, fromRightEdge: Boolean = false): Pair<Float, Float> {
        val p = progress.coerceIn(0f, 1f)
        val remain = (1f - p).pow(1.45f)
        val dir = if (fromRightEdge) 1f else -1f
        val tx = dir * widthPx * INCOMING_SHIFT_FRACTION * remain
        val scale = INCOMING_SCALE_START + (1f - INCOMING_SCALE_START) * p
        return tx to scale
    }

    /** 目标页落定后末段（0.88..1.00）将覆盖层平滑淡出至实时界面，避免任何切换硬跳 */
    fun finalOverlayFade(progress: Float): Float =
        (1f - smoothStep(0.88f, 1.0f, progress.coerceIn(0f, 1f))).coerceIn(0f, 1f)
}

/** 轻量引用计数位图包装：父页快照可在缓存与转场帧间零拷贝共享，归零自动安全回收。 */
internal class RefBitmap(val bitmap: Bitmap, val bgRgb: FloatArray) {
    private val refCount = AtomicInteger(1)

    fun retain(): RefBitmap? {
        while (true) {
            val cur = refCount.get()
            if (cur <= 0 || bitmap.isRecycled) return null
            if (refCount.compareAndSet(cur, cur + 1)) return this
        }
    }

    fun release() {
        if (refCount.decrementAndGet() == 0) {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }
}

/**
 * 父页面快照缓存（最多保留 3 级返回栈）：
 *  - 当任意页面 `A` 进入 `onPause`（即将打开子页 `B`）时异步 PixelCopy 抓取 `A` 的当前真实画面；
 *  - 子页 `B` 侧滑或点击返回时直接借用 `A` 的快照，在跟手阶段即可把 `A` 的清晰内容直接覆盖到模糊 `B` 上，
 *    松手切窗后零跳变续播，彻底消除「刷新感」。
 */
internal object PageBackParentCache {
    private const val MAX_ENTRIES = 3

    private data class Entry(val activityId: Int, val ref: RefBitmap)

    private val lock = Any()
    private val entries = ArrayList<Entry>()

    fun put(activityId: Int, bitmap: Bitmap) {
        val bgRgb = sampleDominantBgRgb(bitmap)
        val ref = RefBitmap(bitmap, bgRgb)
        synchronized(lock) {
            val idx = entries.indexOfFirst { it.activityId == activityId }
            if (idx >= 0) {
                entries.removeAt(idx).ref.release()
            }
            entries.add(Entry(activityId, ref))
            while (entries.size > MAX_ENTRIES) {
                entries.removeAt(0).ref.release()
            }
        }
    }

    /** 获取当前子页 `excludeActivityId` 之下的最近一层父页快照（带引用计数 +1）。 */
    fun retainParentFor(excludeActivityId: Int): RefBitmap? = synchronized(lock) {
        for (i in entries.lastIndex downTo 0) {
            val e = entries[i]
            if (e.activityId != excludeActivityId) {
                val retained = e.ref.retain()
                if (retained != null) return retained
            }
        }
        null
    }

    fun remove(activityId: Int) = synchronized(lock) {
        val idx = entries.indexOfFirst { it.activityId == activityId }
        if (idx >= 0) {
            entries.removeAt(idx).ref.release()
        }
    }

    /** 采样页面边缘若干像素取中位亮度对应的底色 RGB（用于分离前景内容与空白底色）。 */
    private fun sampleDominantBgRgb(bmp: Bitmap): FloatArray {
        val w = bmp.width
        val h = bmp.height
        if (w < 8 || h < 8) return floatArrayOf(0.96f, 0.96f, 0.97f)
        val xs = intArrayOf(4, w - 5, w / 2, w / 4, (w * 3) / 4)
        val ys = intArrayOf((h * 0.16f).toInt(), (h * 0.38f).toInt(), (h * 0.62f).toInt(), (h * 0.82f).toInt())
        val samples = ArrayList<Int>(xs.size * ys.size)
        for (y in ys) {
            val cy = y.coerceIn(0, h - 1)
            for (x in xs) {
                samples.add(bmp.getPixel(x.coerceIn(0, w - 1), cy))
            }
        }
        samples.sortBy { c ->
            ((c shr 16) and 0xFF) * 299 + ((c shr 8) and 0xFF) * 587 + (c and 0xFF) * 114
        }
        val med = samples[samples.size / 2]
        return floatArrayOf(
            ((med shr 16) and 0xFF) / 255f,
            ((med shr 8) and 0xFF) / 255f,
            (med and 0xFF) / 255f
        )
    }
}

/** 一次返回交接的 4 级模糊金字塔帧 + 可选父页快照（供跟手与松手无缝同帧合成）。 */
internal class PageBackFrame(
    val sharp: Bitmap,
    val blurLow: Bitmap,
    val blurMid: Bitmap,
    val blurHigh: Bitmap,
    val parentRef: RefBitmap?,
    val isDark: Boolean,
    val sourceActivityId: Int,
    /** 是否由屏幕右侧边缘侧滑返回触发（true 时模糊与覆盖整体镜像为右→左） */
    @Volatile var fromRightEdge: Boolean = false,
    /** 若由侧滑手势松手交接，记录松手瞬间已达到的进度，实现零跳变续播 */
    @Volatile var initialProgress: Float = 0f
) {
    private val bornAt = SystemClock.uptimeMillis()
    private val recycled = AtomicBoolean(false)

    fun isExpired(): Boolean = SystemClock.uptimeMillis() - bornAt > PageBackSpec.HANDOFF_TTL_MS

    fun isUsable(): Boolean =
        !recycled.get() && !sharp.isRecycled && !blurLow.isRecycled && !blurMid.isRecycled && !blurHigh.isRecycled

    fun recycle() {
        if (!recycled.compareAndSet(false, true)) return
        if (!sharp.isRecycled) sharp.recycle()
        if (!blurLow.isRecycled) blurLow.recycle()
        if (!blurMid.isRecycled) blurMid.recycle()
        if (!blurHigh.isRecycled) blurHigh.recycle()
        parentRef?.release()
    }
}

/** 进程内返回快照交接槽（单槽，自动清理过期帧）。 */
internal object PageBackHandoff {
    @Volatile
    private var pending: PageBackFrame? = null

    fun put(frame: PageBackFrame) {
        val old = pending
        pending = frame
        if (old != null && old !== frame) old.recycle()
    }

    fun takeForDestination(destActivityId: Int): PageBackFrame? {
        val f = pending ?: return null
        if (f.isExpired()) {
            pending = null
            f.recycle()
            return null
        }
        if (f.sourceActivityId == destActivityId) return null
        pending = null
        return f
    }

    fun clear() {
        val old = pending
        pending = null
        old?.recycle()
    }
}

/**
 * 极速抓帧 + 4 级模糊金字塔构建，同时附带父页快照引用。
 */
internal object PageBackCapture {

    /** 非阻塞异步抓取父页面快照（在父页 onPause 时调用，约 5ms）。 */
    fun captureParentSnapshot(activity: Activity) {
        val window = activity.window ?: return
        val decor = window.decorView ?: return
        val w = decor.width
        val h = decor.height
        if (w <= 0 || h <= 0) return
        // A still-composited celebration must not become a cached, frozen replay.
        val captureStamp = AppSuccessCelebrationVisuals.captureStamp(activity) ?: return
        val shot = runCatching { Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888) }.getOrNull() ?: return
        val activityId = System.identityHashCode(activity)
        val main = Handler(Looper.getMainLooper())
        runCatching {
            PixelCopy.request(window, shot, { result ->
                if (result == PixelCopy.SUCCESS &&
                    AppSuccessCelebrationVisuals.captureStillSafe(activity,captureStamp)) {
                    PageBackParentCache.put(activityId, shot)
                } else {
                    if (!shot.isRecycled) shot.recycle()
                }
            }, main)
        }.onFailure {
            if (!shot.isRecycled) shot.recycle()
        }
    }

    fun capture(
        activity: Activity,
        isDark: Boolean,
        fromRightEdge: Boolean = false,
        onDone: (PageBackFrame?) -> Unit
    ) {
        val window = activity.window
        val decor = window?.decorView
        if (window == null || decor == null || decor.width <= 0 || decor.height <= 0) {
            onDone(null)
            return
        }
        // Keep the existing no-frame return path. Never wait for a decoration,
        // capture its old compositor buffer, or restart the live animation.
        val captureStamp = AppSuccessCelebrationVisuals.captureStamp(activity)
        if (captureStamp == null) {
            onDone(null)
            return
        }
        val w = decor.width
        val h = decor.height
        val shot = runCatching { Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888) }.getOrNull()
        if (shot == null) {
            onDone(null)
            return
        }

        val main = Handler(Looper.getMainLooper())
        val finished = AtomicBoolean(false)
        val sourceId = System.identityHashCode(activity)

        fun deliver(frame: PageBackFrame?) {
            if (finished.compareAndSet(false, true)) {
                onDone(frame)
            } else {
                frame?.recycle()
            }
        }

        val timeoutRunnable = Runnable {
            if (finished.compareAndSet(false, true)) {
                runCatching { if (!shot.isRecycled) shot.recycle() }
                onDone(null)
            }
        }
        main.postDelayed(timeoutRunnable, PageBackSpec.CAPTURE_TIMEOUT_MS)

        runCatching {
            PixelCopy.request(window, shot, { result ->
                main.removeCallbacks(timeoutRunnable)
                if (finished.get()) {
                    if (!shot.isRecycled) shot.recycle()
                    return@request
                }
                if (result != PixelCopy.SUCCESS ||
                    !AppSuccessCelebrationVisuals.captureStillSafe(activity,captureStamp)) {
                    shot.recycle()
                    deliver(null)
                    return@request
                }
                val parentRef = PageBackParentCache.retainParentFor(sourceId)
                Thread {
                    val frame = runCatching {
                        buildPyramid(shot, parentRef, isDark, sourceId, fromRightEdge)
                    }.getOrNull()
                    if (frame == null) {
                        if (!shot.isRecycled) shot.recycle()
                        parentRef?.release()
                    }
                    main.post {
                        if (finished.get()) {
                            frame?.recycle()
                        } else if (!AppSuccessCelebrationVisuals.captureStillSafe(activity,captureStamp)) {
                            frame?.recycle()
                            deliver(null)
                        } else {
                            deliver(frame)
                        }
                    }
                }.apply { priority = Thread.MAX_PRIORITY - 1 }.start()
            }, main)
        }.onFailure {
            main.removeCallbacks(timeoutRunnable)
            if (!shot.isRecycled) shot.recycle()
            deliver(null)
        }
    }

    private fun buildPyramid(
        shot: Bitmap,
        parentRef: RefBitmap?,
        isDark: Boolean,
        sourceId: Int,
        fromRightEdge: Boolean
    ): PageBackFrame {
        val w4 = max(shot.width / 4, 1)
        val h4 = max(shot.height / 4, 1)
        val small4 = Bitmap.createScaledBitmap(shot, w4, h4, true)
        val px4 = IntArray(w4 * h4)
        small4.getPixels(px4, 0, w4, 0, 0, w4, h4)
        small4.recycle()

        // 轻度模糊（~9dp）
        repeat(3) { boxPass(px4, w4, h4, 3) }
        val blurLow = Bitmap.createBitmap(px4, w4, h4, Bitmap.Config.ARGB_8888)

        // 中度柔焦（~21dp）
        repeat(3) { boxPass(px4, w4, h4, 6) }
        val blurMid = Bitmap.createBitmap(px4, w4, h4, Bitmap.Config.ARGB_8888)

        // 重度奶油柔焦（~38dp）
        val w8 = max(w4 / 2, 1)
        val h8 = max(h4 / 2, 1)
        val small8 = Bitmap.createScaledBitmap(blurMid, w8, h8, true)
        val px8 = IntArray(w8 * h8)
        small8.getPixels(px8, 0, w8, 0, 0, w8, h8)
        small8.recycle()
        repeat(3) { boxPass(px8, w8, h8, 7) }
        val blurHigh = Bitmap.createBitmap(px8, w8, h8, Bitmap.Config.ARGB_8888)

        return PageBackFrame(
            sharp = shot,
            blurLow = blurLow,
            blurMid = blurMid,
            blurHigh = blurHigh,
            parentRef = parentRef,
            isDark = isDark,
            sourceActivityId = sourceId,
            fromRightEdge = fromRightEdge
        )
    }

    private fun boxPass(px: IntArray, w: Int, h: Int, r: Int) {
        if (r <= 0) return
        val tmp = IntArray(px.size)
        val span = 2 * r + 1
        val lastX = w - 1
        val lastY = h - 1
        for (y in 0 until h) {
            val row = y * w
            var sr = 0; var sg = 0; var sb = 0
            for (i in -r..r) {
                val c = px[row + i.coerceIn(0, lastX)]
                sr += (c shr 16) and 0xFF; sg += (c shr 8) and 0xFF; sb += c and 0xFF
            }
            for (x in 0 until w) {
                tmp[row + x] = (0xFF shl 24) or ((sr / span) shl 16) or ((sg / span) shl 8) or (sb / span)
                val out = px[row + (x - r).coerceIn(0, lastX)]
                val into = px[row + (x + r + 1).coerceIn(0, lastX)]
                sr += ((into shr 16) and 0xFF) - ((out shr 16) and 0xFF)
                sg += ((into shr 8) and 0xFF) - ((out shr 8) and 0xFF)
                sb += (into and 0xFF) - (out and 0xFF)
            }
        }
        for (x in 0 until w) {
            var sr = 0; var sg = 0; var sb = 0
            for (i in -r..r) {
                val c = tmp[i.coerceIn(0, lastY) * w + x]
                sr += (c shr 16) and 0xFF; sg += (c shr 8) and 0xFF; sb += c and 0xFF
            }
            for (y in 0 until h) {
                px[y * w + x] = (0xFF shl 24) or ((sr / span) shl 16) or ((sg / span) shl 8) or (sb / span)
                val out = tmp[(y - r).coerceIn(0, lastY) * w + x]
                val into = tmp[(y + r + 1).coerceIn(0, lastY) * w + x]
                sr += ((into shr 16) and 0xFF) - ((out shr 16) and 0xFF)
                sg += ((into shr 8) and 0xFF) - ((out shr 8) and 0xFF)
                sb += (into and 0xFF) - (out and 0xFF)
            }
        }
    }
}

/**
 * Android 13+ AGSL 单遍 GPU 着色器：
 *  - 当存在父页快照（`uHasNew = 1`）时，在单遍着色器中直接将目标新页的前景内容（文字/图标/图片/胶囊）
 *    清晰覆盖到渐进模糊的旧页之上，而空白底色柔和渐进压实，跟手期与松手期画面 100% 连续无刷新感；
 *  - 当无父页快照（`uHasNew = 0`）时，优雅降级为直接按模糊深度透出底层实时目标页。
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class ProgressiveBlurCoverPainter(private val frame: PageBackFrame) {

    companion object {
        private const val AGSL = """
            uniform shader uSharp;
            uniform shader uLow;
            uniform shader uMid;
            uniform shader uHigh;
            uniform shader uNew;
            uniform float2 uRes;
            uniform float uProgress;
            uniform float uRightBlur;
            uniform float uLeftExtra;
            uniform float uCoverRamp;
            uniform float uFromRight;
            uniform float uHasNew;
            uniform float3 uNewBg;
            uniform float uCommitting;
            uniform float uFinalFade;

            half4 main(float2 p) {
                float2 uv = p / uRes;
                float prog = clamp(uProgress, 0.0, 1.0);

                // 1. 离场旧页：原地轻微退后 1.2%，产生整页加深 + 触发侧更深的渐进模糊
                float scaleOld = 1.0 - 0.012 * prog;
                float2 spOld = (p - uRes * 0.5) / scaleOld + uRes * 0.5;
                float edgeWeight = mix(1.0 - uv.x, uv.x, uFromRight);
                float b = clamp(uRightBlur + edgeWeight * uLeftExtra, 0.0, 1.0);

                half4 oldCol;
                if (b < 0.001) {
                    oldCol = uSharp.eval(spOld);
                } else if (b < 0.28) {
                    oldCol = mix(uSharp.eval(spOld), uLow.eval(spOld), smoothstep(0.0, 0.28, b));
                } else if (b < 0.62) {
                    oldCol = mix(uLow.eval(spOld), uMid.eval(spOld), smoothstep(0.28, 0.62, b));
                } else {
                    oldCol = mix(uMid.eval(spOld), uHigh.eval(spOld), smoothstep(0.62, 1.0, b));
                }

                // 无父页快照降级路径：透出底层实时目标页
                if (uHasNew < 0.5) {
                    float cover = pow(b, 1.35) * uCoverRamp;
                    float outAlpha = clamp(1.0 - cover, 0.0, 1.0);
                    return half4(oldCol.rgb * outAlpha, outAlpha);
                }

                // 2. 目标新页坐标：自触发侧边缘同步滑入
                float dir = mix(-1.0, 1.0, uFromRight);
                float remain = pow(1.0 - prog, 1.45);
                float txNew = dir * uRes.x * 0.14 * remain;
                float2 spNew = float2(p.x - txNew, p.y);
                float inBounds = step(0.0, spNew.x) * step(spNew.x, uRes.x);
                float2 clampedNew = clamp(spNew, float2(0.0), uRes);

                // 初现时控件略带柔焦，随背景模糊加重逐渐对焦至 100% 锐利清晰
                half4 sharpNew = uNew.eval(clampedNew);
                float softR = (1.0 - smoothstep(0.15, 0.68, prog)) * 2.8;
                half4 newCol = sharpNew;
                if (softR > 0.2) {
                    half4 s1 = uNew.eval(clamp(clampedNew + float2(softR, 0.0), float2(0.0), uRes));
                    half4 s2 = uNew.eval(clamp(clampedNew - float2(softR, 0.0), float2(0.0), uRes));
                    half4 s3 = uNew.eval(clamp(clampedNew + float2(0.0, softR), float2(0.0), uRes));
                    half4 s4 = uNew.eval(clamp(clampedNew - float2(0.0, softR), float2(0.0), uRes));
                    newCol = (sharpNew * 2.0 + s1 + s2 + s3 + s4) / 6.0;
                }

                // 3. 严格分离控件与页面背景：空白底色不出现，只让控件（文字/图标/卡片/按钮/图片）浮现在模糊上
                float colorDiff = length(sharpNew.rgb - half3(uNewBg));
                float controlMask = smoothstep(0.045, 0.15, colorDiff);

                // 空间显现范围：起手只在触发侧窄边淡现，随进度向对侧展开
                float edgeDist = mix(uv.x, 1.0 - uv.x, uFromRight);
                float front = prog * 1.45;
                float spatialReveal = 1.0 - smoothstep(front - 0.36, front + 0.06, edgeDist);

                // 起手淡一点，随背景模糊 b 变重与滑动推进，显现的控件更多且更清晰
                float blurDrive = smoothstep(0.18, 0.88, b);
                float progDrive = smoothstep(0.06, 0.62, prog);
                float controlAlpha = spatialReveal * blurDrive * progDrive * inBounds;

                // 页面背景在跟手期与过渡主体段完全不出现 (0)，仅松手收尾 0.70..0.96 柔和压实交回实时页面
                float bgAlpha = uCommitting * smoothstep(0.70, 0.96, prog) * inBounds;

                float coverA = clamp(max(bgAlpha, controlMask * controlAlpha), 0.0, 1.0);
                // 收尾末段确保完整过渡到目标页，消除切换刷新感
                coverA = mix(coverA, 1.0, uCommitting * smoothstep(0.86, 0.98, prog));

                half3 blended = mix(oldCol.rgb, newCol.rgb, coverA);
                float a = clamp(uFinalFade, 0.0, 1.0);
                return half4(blended * a, a);
            }
        """
    }

    private val hasNew = frame.parentRef != null && !frame.parentRef.bitmap.isRecycled
    private val shader = RuntimeShader(AGSL)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = this@ProgressiveBlurCoverPainter.shader
    }
    private val sharpShader = BitmapShader(frame.sharp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    private val lowShader = BitmapShader(frame.blurLow, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
        setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
    }
    private val midShader = BitmapShader(frame.blurMid, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
        setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
    }
    private val highShader = BitmapShader(frame.blurHigh, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
        setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
    }
    private val newShader = BitmapShader(
        if (hasNew) frame.parentRef!!.bitmap else frame.sharp,
        Shader.TileMode.CLAMP,
        Shader.TileMode.CLAMP
    ).apply {
        setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
    }
    private var boundW = 0f
    private var boundH = 0f

    private fun bindMatrices(w: Float, h: Float) {
        if (w == boundW && h == boundH) return
        boundW = w
        boundH = h
        fun scaled(bmp: Bitmap): Matrix = Matrix().apply {
            setScale(w / bmp.width.coerceAtLeast(1), h / bmp.height.coerceAtLeast(1))
        }
        sharpShader.setLocalMatrix(scaled(frame.sharp))
        lowShader.setLocalMatrix(scaled(frame.blurLow))
        midShader.setLocalMatrix(scaled(frame.blurMid))
        highShader.setLocalMatrix(scaled(frame.blurHigh))
        val newBmp = if (hasNew) frame.parentRef!!.bitmap else frame.sharp
        newShader.setLocalMatrix(scaled(newBmp))

        shader.setInputShader("uSharp", sharpShader)
        shader.setInputShader("uLow", lowShader)
        shader.setInputShader("uMid", midShader)
        shader.setInputShader("uHigh", highShader)
        shader.setInputShader("uNew", newShader)
        shader.setFloatUniform("uRes", w, h)
        shader.setFloatUniform("uHasNew", if (hasNew) 1f else 0f)
        val bg = frame.parentRef?.bgRgb ?: floatArrayOf(0.96f, 0.96f, 0.97f)
        shader.setFloatUniform("uNewBg", bg[0], bg[1], bg[2])
    }

    fun isCompositingParent(): Boolean = hasNew

    fun draw(
        canvas: Canvas,
        w: Float,
        h: Float,
        progress: Float,
        coverRamp: Float,
        fromRightEdge: Boolean,
        committing: Boolean,
        finalFade: Float
    ) {
        bindMatrices(w, h)
        val p = progress.coerceIn(0f, 1f)
        shader.setFloatUniform("uProgress", p)
        shader.setFloatUniform("uRightBlur", PageBackSpec.rightBaseBlur(p))
        shader.setFloatUniform("uLeftExtra", PageBackSpec.leftExtraBlur(p))
        shader.setFloatUniform("uCoverRamp", coverRamp.coerceIn(0f, 1f))
        shader.setFloatUniform("uFromRight", if (fromRightEdge) 1f else 0f)
        shader.setFloatUniform("uCommitting", if (committing) 1f else 0f)
        shader.setFloatUniform("uFinalFade", finalFade.coerceIn(0f, 1f))
        canvas.drawRect(0f, 0f, w, h, paint)
    }
}

/**
 * 侧滑返回跟手期叠加在当前 [TransitionActivity] `decorView` 顶层的实时合成视图：
 *  - 根据手指滑动进度实时渲染「旧页方向渐进模糊 + 父页清晰内容同步覆盖在模糊上」；
 *  - 往回滑时新页内容同步退出、旧页模糊实时减弱；取消侧滑平滑回弹归零；
 *  - 松手确认返回时零跳变、零二次抓帧移交给目标页，画面 100% 连续无刷新感。
 */
internal class PageBackGestureView(
    context: Context,
    private var frame: PageBackFrame?
) : FrameLayout(context) {

    private var agslPainter: ProgressiveBlurCoverPainter? =
        frame?.takeIf { Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU }?.let {
            runCatching { ProgressiveBlurCoverPainter(it) }.getOrNull()
        }

    private val fallbackSharpView: ImageView?
    private val fallbackBlurView: ImageView?
    private var progress = 0f
    private var cancelAnim: ValueAnimator? = null
    private var handedOff = false

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        setWillNotDraw(agslPainter == null)
        val f = frame
        if (agslPainter == null && f != null) {
            fallbackSharpView = ImageView(context).apply {
                scaleType = ImageView.ScaleType.FIT_XY
                setImageBitmap(f.sharp)
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
            }
            fallbackBlurView = ImageView(context).apply {
                scaleType = ImageView.ScaleType.FIT_XY
                setImageBitmap(f.blurHigh)
                alpha = 0f
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
            }
            addView(fallbackSharpView)
            addView(fallbackBlurView)
        } else {
            fallbackSharpView = null
            fallbackBlurView = null
        }
    }

    fun setGestureProgress(gestureRatio: Float) {
        cancelAnim?.cancel()
        progress = PageBackSpec.gestureToProgress(gestureRatio)
        if (agslPainter == null) {
            fallbackBlurView?.alpha = PageBackSpec.spatialBlurAt(0.35f, progress, frame?.fromRightEdge == true)
        }
        invalidate()
    }

    /** 移交所有权给目标页（保留视图盖住旧窗口直至退出，彻底避免 1 帧闪清）。 */
    fun handoffFrame(): PageBackFrame? {
        cancelAnim?.cancel()
        handedOff = true
        val out = frame
        out?.initialProgress = progress
        return out
    }

    /** 取消侧滑：平滑回弹至 0 清晰态后移除并回收。 */
    fun animateCancelAndRemove(onDone: () -> Unit) {
        cancelAnim?.cancel()
        val start = progress
        if (start <= 0.005f) {
            removeAndDispose()
            onDone()
            return
        }
        cancelAnim = ValueAnimator.ofFloat(start, 0f).apply {
            duration = 180L
            interpolator = PathInterpolator(0.22f, 1f, 0.36f, 1f)
            addUpdateListener { va ->
                progress = va.animatedValue as Float
                if (agslPainter == null) {
                    fallbackBlurView?.alpha = PageBackSpec.spatialBlurAt(0.35f, progress, frame?.fromRightEdge == true)
                }
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    removeAndDispose()
                    onDone()
                }
            })
        }
        cancelAnim?.start()
    }

    fun removeAndDispose() {
        cancelAnim?.cancel()
        cancelAnim = null
        fallbackSharpView?.setImageDrawable(null)
        fallbackBlurView?.setImageDrawable(null)
        (parent as? ViewGroup)?.removeView(this)
        if (!handedOff) {
            frame?.recycle()
        }
        frame = null
        agslPainter = null
    }

    override fun onDraw(canvas: Canvas) {
        val painter = agslPainter ?: return
        val f = frame ?: return
        if (!f.isUsable()) return
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        // 跟手期 committing = false：页面背景完全不出现，仅控件自触发侧由淡变清晰、由窄变广浮现
        painter.draw(
            canvas = canvas,
            w = w,
            h = h,
            progress = progress,
            coverRamp = 0f,
            fromRightEdge = f.fromRightEdge,
            committing = false,
            finalFade = 1f
        )
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        if (!handedOff) {
            frame?.recycle()
            frame = null
        }
    }
}

/**
 * 挂载到目标 Activity `decorView` 顶层的无缝续播覆盖视图：
 *  - 当着色器内建父页快照合成（`compositingParent == true`）时：
 *    不移动底层 `targetContentView`，从 `initialProgress` 丝滑推进至 `1.0` 后于 `0.88..1.0` 平滑淡出至实时页面，
 *    完全消除 Activity 切换的「刷新感」；
 *  - 当无父页快照或 API < 33 时：优雅降级为直接视差滑入 `targetContentView` 并羽化揭开。
 */
internal class PageBackOverlayView(
    context: Context,
    private val frame: PageBackFrame,
    private val targetContentView: View?,
    private val onCleanup: () -> Unit
) : FrameLayout(context) {

    private val agslPainter: ProgressiveBlurCoverPainter? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { ProgressiveBlurCoverPainter(frame) }.getOrNull()
        } else null

    private val compositingParent = agslPainter?.isCompositingParent() == true
    private val interpolator = PathInterpolator(0.20f, 0.85f, 0.30f, 1f)
    private val startProgress = frame.initialProgress.coerceIn(0f, PageBackSpec.GESTURE_MAX_PROGRESS)

    private val fallbackSharpView: ImageView?
    private val fallbackBlurView: ImageView?
    private val fallbackMaskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
    }

    private var animator: ValueAnimator? = null
    private var currentP = startProgress
    private var coverRamp = if (startProgress > 0.01f) 0f else 1f
    private var finalFade = 1f
    private var cleanedUp = false

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        clipChildren = false
        clipToPadding = false
        setWillNotDraw(agslPainter == null)

        if (agslPainter == null) {
            fallbackSharpView = ImageView(context).apply {
                scaleType = ImageView.ScaleType.FIT_XY
                setImageBitmap(frame.sharp)
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
            }
            fallbackBlurView = ImageView(context).apply {
                scaleType = ImageView.ScaleType.FIT_XY
                setImageBitmap(frame.blurHigh)
                alpha = PageBackSpec.spatialBlurAt(0.35f, startProgress, frame.fromRightEdge)
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
            }
            addView(fallbackSharpView)
            addView(fallbackBlurView)
        } else {
            fallbackSharpView = null
            fallbackBlurView = null
        }
    }

    fun start() {
        applyReleaseFraction(0f)
        postOnAnimation {
            if (cleanedUp) return@postOnAnimation
            val remaining = (1f - startProgress).coerceIn(0.35f, 1f)
            val dur = (PageBackSpec.DURATION_MS * (0.62f + 0.38f * remaining)).toLong().coerceAtLeast(300L)
            val anim = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = dur
                interpolator = this@PageBackOverlayView.interpolator
                addUpdateListener { va ->
                    applyReleaseFraction(va.animatedValue as Float)
                }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        finishAndCleanup()
                    }

                    override fun onAnimationCancel(animation: Animator) {
                        finishAndCleanup()
                    }
                })
            }
            animator = anim
            anim.start()
        }
    }

    fun cancelImmediately() {
        animator?.cancel()
        finishAndCleanup()
    }

    private fun applyReleaseFraction(f: Float) {
        if (cleanedUp) return
        val frac = f.coerceIn(0f, 1f)
        currentP = startProgress + (1f - startProgress) * frac

        if (compositingParent) {
            // AGSL 内部直接把父页清晰内容覆盖在模糊旧页上：底层实时页面保持静止就位，末段 0.88..1.0 平滑交接
            finalFade = PageBackSpec.finalOverlayFade(currentP)
        } else {
            finalFade = 1f
            coverRamp = if (startProgress <= 0.01f) {
                1f
            } else {
                val r = (frac / 0.35f).coerceIn(0f, 1f)
                r * r * (3f - 2f * r)
            }
            val w = (width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels).toFloat()
            val h = (height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels).toFloat()
            targetContentView?.let { target ->
                val (inTx, inScale) = PageBackSpec.incomingTransform(w, frac, frame.fromRightEdge)
                target.pivotX = w * 0.5f
                target.pivotY = h * 0.5f
                target.translationX = inTx
                target.scaleX = inScale
                target.scaleY = inScale
            }
            if (agslPainter == null) {
                fallbackBlurView?.alpha = PageBackSpec.spatialBlurAt(0.35f, currentP, frame.fromRightEdge)
            }
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val painter = agslPainter ?: return
        if (cleanedUp || !frame.isUsable()) return
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        painter.draw(
            canvas = canvas,
            w = w,
            h = h,
            progress = currentP,
            coverRamp = coverRamp,
            fromRightEdge = frame.fromRightEdge,
            committing = true,
            finalFade = finalFade
        )
    }

    override fun dispatchDraw(canvas: Canvas) {
        if (agslPainter != null) {
            super.dispatchDraw(canvas)
            return
        }
        if (cleanedUp || !frame.isUsable()) return
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) {
            super.dispatchDraw(canvas)
            return
        }
        val save = canvas.saveLayer(0f, 0f, w, h, null)
        super.dispatchDraw(canvas)
        val aLeft = Color.argb((255f * PageBackSpec.outgoingAlphaAt(0f, currentP, coverRamp, frame.fromRightEdge)).roundToInt(), 0, 0, 0)
        val aMid = Color.argb((255f * PageBackSpec.outgoingAlphaAt(0.5f, currentP, coverRamp, frame.fromRightEdge)).roundToInt(), 0, 0, 0)
        val aRight = Color.argb((255f * PageBackSpec.outgoingAlphaAt(1f, currentP, coverRamp, frame.fromRightEdge)).roundToInt(), 0, 0, 0)
        fallbackMaskPaint.shader = LinearGradient(
            0f, 0f, w, 0f,
            intArrayOf(aLeft, aMid, aRight),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, fallbackMaskPaint)
        canvas.restoreToCount(save)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        finishAndCleanup()
    }

    private fun finishAndCleanup() {
        if (cleanedUp) return
        cleanedUp = true
        animator = null

        if (!compositingParent) {
            targetContentView?.let { target ->
                target.translationX = 0f
                target.scaleX = 1f
                target.scaleY = 1f
            }
        }
        fallbackSharpView?.setImageDrawable(null)
        fallbackBlurView?.setImageDrawable(null)
        (parent as? ViewGroup)?.removeView(this)
        frame.recycle()
        onCleanup()
    }
}

/**
 * 全局生命周期钩子：
 *  1. 父页面 `onPause`（非关闭态）时异步缓存其当前画面至 [PageBackParentCache]；
 *  2. 子页返回恢复时自动挂载 [PageBackOverlayView] 无缝续播并清理销毁页缓存。
 */
object PageBackTransitionLifecycle : Application.ActivityLifecycleCallbacks {

    private val activeOverlays = HashMap<Int, WeakReference<PageBackOverlayView>>()

    private fun tryAttach(activity: Activity) {
        val destId = System.identityHashCode(activity)
        val frame = PageBackHandoff.takeForDestination(destId) ?: return
        android.util.Log.d(
            "PageBack",
            "attach overlay on ${activity.javaClass.simpleName} startP=${frame.initialProgress} hasParent=${frame.parentRef != null} right=${frame.fromRightEdge}"
        )

        val decor = activity.window?.decorView as? ViewGroup
        if (decor == null) {
            frame.recycle()
            return
        }

        activeOverlays.remove(destId)?.get()?.cancelImmediately()

        val contentRoot = decor.getChildAt(0)
        // 无父页快照降级时临时托底边缘颜色，避免浅色模式短暂露暗边
        val needBackdrop = frame.parentRef == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
        val prevDecorBg = if (needBackdrop) decor.background else null
        val edgeColor = if (needBackdrop) {
            runCatching {
                val sampleX = if (frame.fromRightEdge) 1.coerceAtMost(frame.sharp.width - 1)
                else (frame.sharp.width - 2).coerceAtLeast(0)
                frame.sharp.getPixel(sampleX, frame.sharp.height / 2)
            }.getOrNull()
        } else null
        if (edgeColor != null) {
            decor.setBackgroundColor(edgeColor)
        }

        val overlay = PageBackOverlayView(
            context = activity,
            frame = frame,
            targetContentView = contentRoot,
            onCleanup = {
                if (edgeColor != null) {
                    decor.background = prevDecorBg
                }
                activeOverlays.remove(destId)
            }
        )
        overlay.layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        decor.addView(overlay)
        activeOverlays[destId] = WeakReference(overlay)
        overlay.start()
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

    override fun onActivityStarted(activity: Activity) {
        tryAttach(activity)
    }

    override fun onActivityResumed(activity: Activity) {
        tryAttach(activity)
    }

    override fun onActivityPaused(activity: Activity) {
        val id = System.identityHashCode(activity)
        activeOverlays.remove(id)?.get()?.cancelImmediately()
        // 父页面即将被新子页覆盖（非自身关闭、非 AI 页）时异步抓帧缓存，供返回跟手期直接叠加清晰内容
        if (!activity.isFinishing && !activity.isChangingConfigurations &&
            activity.javaClass.simpleName != "FeedAiActivity"
        ) {
            PageBackCapture.captureParentSnapshot(activity)
        }
    }

    override fun onActivityStopped(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

    override fun onActivityDestroyed(activity: Activity) {
        val id = System.identityHashCode(activity)
        activeOverlays.remove(id)?.get()?.cancelImmediately()
        PageBackParentCache.remove(id)
    }
}
