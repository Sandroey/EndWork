package com.example.mpfor200.ui.glass.sweep

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 一次「转场」的交接物：按下那一刻的整窗截图，以及波源。
 *
 * 为什么要跨进程内 object：波播在新页面（FeedAiActivity）上，但截图只能从旧窗口拿。
 * 不用 Intent 传 Bitmap —— 13MB 会直接撞 Binder 的 1MB 上限。
 *
 * 生命周期：8 秒没被消费就作废（用户按了返回、或新 Activity 根本没起来）。
 */
class SweepFrame(
    /** 整窗原图，1:1，给波前用 */
    val sharp: Bitmap,
    /** 1/[downscale] 的模糊版（近、远两级），给渐进模糊用 */
    val near: Bitmap,
    val far: Bitmap,
    val downscale: Int,
    /** 波源：按钮中心，窗口坐标（px） */
    val origin: Offset,
    /** 按钮的短边（px）÷2，波从按钮自己身上长出来 */
    val startRadius: Float,
    val windowSize: IntSize,
    val dark: Boolean
) {
    private val bornAt = SystemClock.uptimeMillis()

    fun isExpired(): Boolean = SystemClock.uptimeMillis() - bornAt > 8_000L

    fun recycle() {
        if (!sharp.isRecycled) sharp.recycle()
        if (!near.isRecycled) near.recycle()
        if (!far.isRecycled) far.recycle()
    }
}

object SweepHandoff {

    @Volatile
    private var pending: SweepFrame? = null

    @Volatile
    private var pendingReturn: SweepFrame? = null

    /** 记录最近一次进 AI 页时的波源坐标与起始半径，返回时对称地从同一点起波 */
    @Volatile
    var lastOrigin: Offset? = null
        private set

    @Volatile
    var lastStartRadius: Float = 0f
        private set

    fun put(frame: SweepFrame) {
        pending?.recycle()
        pending = frame
        lastOrigin = frame.origin
        lastStartRadius = frame.startRadius
    }

    /** AI 页返回时存入离场帧，由宿主 MainActivity 恢复首帧接管播放水波纹 */
    fun putReturn(frame: SweepFrame) {
        pendingReturn?.recycle()
        pendingReturn = frame
    }

    fun takeReturn(): SweepFrame? {
        val frame = pendingReturn ?: return null
        pendingReturn = null
        return if (frame.isExpired()) {
            frame.recycle()
            null
        } else frame
    }

    /** 取走并清空；过期或不存在都返回 null */
    fun take(): SweepFrame? {
        val frame = pending ?: return null
        pending = null
        return if (frame.isExpired()) {
            frame.recycle()
            null
        } else frame
    }

    /** 手上有没有一张还能用的（没被取走、没过期） */
    fun hasFresh(): Boolean {
        val frame = pending ?: return false
        if (frame.isExpired()) {
            frame.recycle()
            pending = null
            return false
        }
        return true
    }

    /**
     * 等一帧。抓图和 Activity 启动是并行的：新页面往往比截图先到，
     * 这里最多等一下，等不到就当没有波（页面照常开）。
     */
    suspend fun await(timeoutMs: Long): SweepFrame? {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (true) {
            take()?.let { return it }
            if (SystemClock.uptimeMillis() >= deadline) return null
            kotlinx.coroutines.delay(16)
        }
    }

    fun clear() {
        pending?.recycle()
        pending = null
    }
}

/**
 * 防连点：一波没走完，不许再起一波。
 *
 * 不用 remember 里的 Boolean —— 新 Activity 起来后 MainActivity 会被 pause，
 * 回到前台时用 [release] 复位才是对的时机。
 */
object SweepLaunch {

    private val busy = AtomicBoolean(false)

    fun tryStart(): Boolean = busy.compareAndSet(false, true)

    /** 这一次进 AI 页是不是从 AI 按钮发起的一次转场 */
    fun isBusy(): Boolean = busy.get()

    fun release() {
        busy.set(false)
    }
}

/**
 * 找到宿主 Activity。Compose 的 LocalContext 有时是 ContextWrapper 而不是 Activity 本身，
 * 而 PixelCopy 必须要一个真窗口。
 */
tailrec fun android.content.Context.findActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}