package com.example.mpfor200.ui.transition

import android.app.Activity
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.view.ViewGroup
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import com.example.mpfor200.R
import com.example.mpfor200.ui.theme.ThemeRuntime

/**
 * 统一返回转场基类：
 *  - **系统侧滑返回拖拽期**：手指刚触边即抓帧挂载 [PageBackGestureView]，随侧滑进度实时渲染
 *    「整页加深 + 左侧更深于右侧」的 120fps AGSL 渐进模糊；取消侧滑平滑回弹至清晰；
 *    松手确认返回时直接零跳变、零二次抓帧移交给目标页，顺势完成新页覆盖；
 *  - **系统返回键 / 页内返回按钮 (`finish()`)**：走同一套左深右浅渐进模糊 + 同步新页覆盖转场；
 *  - 子页面内 Compose `BackHandler` 仍优先于此基类回调，弹窗与面板拦截不受影响。
 */
open class TransitionActivity : ComponentActivity() {

    private var blurFinishStarted = false
    private var bypassBlurFinish = false

    private var gestureView: PageBackGestureView? = null
    private var gestureCapturing = false
    private var gestureActive = false
    private var gestureStartTouchX = -1f
    private var gestureFromRight = false
    private var lastGestureRatio = 0f
    private var pendingFinishAfterGestureCapture = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(
                Activity.OVERRIDE_TRANSITION_CLOSE,
                R.anim.transition_none,
                R.anim.transition_none
            )
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackStarted(backEvent: BackEventCompat) {
                gestureStartTouchX = backEvent.touchX
                gestureFromRight = backEvent.swipeEdge == BackEventCompat.EDGE_RIGHT
                val w = (window?.decorView?.width?.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels).toFloat()
                lastGestureRatio = PageBackSpec.computeGestureRatio(
                    touchX = backEvent.touchX,
                    startTouchX = gestureStartTouchX,
                    screenWidth = w,
                    fromRightEdge = gestureFromRight,
                    fallbackProgress = backEvent.progress
                )
                startGestureBlurSession()
            }

            override fun handleOnBackProgressed(backEvent: BackEventCompat) {
                val w = (window?.decorView?.width?.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels).toFloat()
                lastGestureRatio = PageBackSpec.computeGestureRatio(
                    touchX = backEvent.touchX,
                    startTouchX = gestureStartTouchX,
                    screenWidth = w,
                    fromRightEdge = gestureFromRight,
                    fallbackProgress = backEvent.progress
                )
                gestureView?.setGestureProgress(lastGestureRatio)
            }

            override fun handleOnBackCancelled() {
                cancelGestureBlurSession()
            }

            override fun handleOnBackPressed() {
                finish()
            }
        })
    }

    private fun currentIsDark(): Boolean = when (ThemeRuntime.mode) {
        ThemeRuntime.DARK -> true
        ThemeRuntime.LIGHT -> false
        else -> (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
    }

    private fun startGestureBlurSession() {
        if (blurFinishStarted || isFinishing || isDestroyed || isTaskRoot) return
        gestureActive = true
        pendingFinishAfterGestureCapture = false
        gestureView?.removeAndDispose()
        gestureView = null

        if (gestureCapturing) return
        gestureCapturing = true
        val fromRight = gestureFromRight
        PageBackCapture.capture(this, currentIsDark(), fromRightEdge = fromRight) { frame ->
            gestureCapturing = false
            if (frame == null) {
                if (pendingFinishAfterGestureCapture) {
                    pendingFinishAfterGestureCapture = false
                    commitClose(null)
                }
                return@capture
            }
            frame.fromRightEdge = gestureFromRight
            if (pendingFinishAfterGestureCapture) {
                pendingFinishAfterGestureCapture = false
                frame.initialProgress = PageBackSpec.gestureToProgress(lastGestureRatio)
                commitClose(frame)
                return@capture
            }
            if (!gestureActive || isFinishing || isDestroyed) {
                frame.recycle()
                return@capture
            }
            val decor = window?.decorView as? ViewGroup
            if (decor == null) {
                frame.recycle()
                return@capture
            }
            val view = PageBackGestureView(this, frame).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
            decor.addView(view)
            gestureView = view
            view.setGestureProgress(lastGestureRatio)
        }
    }

    private fun cancelGestureBlurSession() {
        gestureActive = false
        pendingFinishAfterGestureCapture = false
        lastGestureRatio = 0f
        gestureStartTouchX = -1f
        val view = gestureView
        gestureView = null
        view?.animateCancelAndRemove { }
    }

    private fun commitClose(frame: PageBackFrame?) {
        android.util.Log.d(
            "PageBack",
            "finish on ${javaClass.simpleName} ok=${frame != null} startP=${frame?.initialProgress ?: 0f}"
        )
        if (frame != null) {
            PageBackHandoff.put(frame)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(
                Activity.OVERRIDE_TRANSITION_CLOSE,
                R.anim.transition_none,
                R.anim.transition_none
            )
        }
        super.finish()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            @Suppress("DEPRECATION")
            overridePendingTransition(R.anim.transition_none, R.anim.transition_none)
        }
    }

    /** 跳过自定义转场直接关闭（例如 onCreate 参数校验失败的早退）。 */
    protected fun finishImmediately() {
        bypassBlurFinish = true
        gestureView?.removeAndDispose()
        gestureView = null
        super.finish()
    }

    override fun finish() {
        if (bypassBlurFinish || blurFinishStarted || isFinishing || isDestroyed || isTaskRoot || isChangingConfigurations) {
            super.finish()
            return
        }
        val decor = window?.decorView
        if (decor == null || decor.width <= 0 || decor.height <= 0 || !decor.isAttachedToWindow) {
            super.finish()
            return
        }

        blurFinishStarted = true
        gestureActive = false

        // 1. 若侧滑跟手视图已就绪，零二次抓帧移交金字塔与进度；保留跟手视图盖住旧窗口直至退出，彻底消除 1 帧闪清
        val activeGesture = gestureView
        if (activeGesture != null) {
            val frame = activeGesture.handoffFrame()
            commitClose(frame)
            return
        }

        // 2. 若侧滑抓帧仍在途（极快轻扫），等这一帧回包即刻交接，不重复抓第二帧
        if (gestureCapturing) {
            pendingFinishAfterGestureCapture = true
            return
        }

        // 3. 页内返回按钮或物理返回键：默认走左→右渐进模糊覆盖
        PageBackCapture.capture(this, currentIsDark(), fromRightEdge = false) { frame ->
            commitClose(frame)
        }
    }

    override fun onDestroy() {
        gestureView?.removeAndDispose()
        gestureView = null
        super.onDestroy()
    }
}
