package com.example.mpfor200.ui.effects

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import android.view.Choreographer
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import com.example.mpfor200.GalleryActivity
import com.example.mpfor200.MainActivity
import com.example.mpfor200.MyFavoritesActivity
import com.example.mpfor200.MyPhotosActivity
import com.example.mpfor200.PhotoDetailActivity
import com.example.mpfor200.SettingsActivity
import com.example.mpfor200.agent.consent.ConsentAuthUiNotice
import com.example.mpfor200.screens.CameraActivity
import com.example.mpfor200.screens.FeedAiActivity
import com.example.mpfor200.screens.FeedPhotoViewerActivity
import com.example.mpfor200.screens.FeedPostDetailActivity
import com.example.mpfor200.screens.FeedSearchActivity
import com.example.mpfor200.screens.UserProfileActivity
import com.example.mpfor200.tools.UserManager
import com.example.mpfor200.ui.theme.AppColor
import java.util.Collections
import java.util.IdentityHashMap

private fun actualCelebrationNotice(): ConsentAuthUiNotice? =
    runCatching { UserManager.consentAuthNoticeNow() }.getOrNull()

private fun activityOf(view: View): Activity? {
    var context: Context = view.context
    repeat(12) {
        if (context is Activity) return context as Activity
        val wrapper = context as? ContextWrapper ?: return null
        val next = wrapper.baseContext
        if (next === context) return null
        context = next
    }
    return null
}

private fun secure(window: Window): Boolean =
    window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0

/** Root draw only. No View touch surface, pointer input, system overlay, photo or payload. */
private class FallingCelebrationDrawable(
    private val density: Float,
    private val colors: IntArray,
    private val accent: Int,
    private val stillCurrent: () -> Boolean
) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var fraction = 0f
    private var static = false
    private var opacity = 255

    fun frame(progress: Float,reducedMotion: Boolean) {
        fraction = progress
        static = static || reducedMotion
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        if (!stillCurrent() || bounds.isEmpty) return
        val width = bounds.width().toFloat()
        val height = bounds.height().toFloat()
        val left = bounds.left.toFloat()
        val top = bounds.top.toFloat()
        val save = canvas.save()
        try {
            canvas.clipRect(bounds)
            if (static) {
                // Reduced motion: a visible still check, not a falling animation.
                val x = left + width / 2f
                val y = top + minOf(height * 0.18f,108f*density)
                val radius = 17f*density
                paint.style = Paint.Style.FILL
                paint.color = accent
                paint.alpha = (opacity * 0.19f).toInt()
                canvas.drawCircle(x,y,radius,paint)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 2.2f*density
                paint.strokeCap = Paint.Cap.ROUND
                paint.alpha = (opacity * 0.87f).toInt()
                canvas.drawCircle(x,y,radius,paint)
                canvas.drawLine(x-radius*0.40f,y,x-radius*0.08f,y+radius*0.29f,paint)
                canvas.drawLine(x-radius*0.08f,y+radius*0.29f,x+radius*0.46f,y-radius*0.32f,paint)
                paint.style = Paint.Style.FILL
                return
            }
            paint.style = Paint.Style.FILL
            for (i in 0 until CELEBRATION_PARTICLE_COUNT) {
                val p = celebrationParticle(i,fraction) ?: continue
                if (p.alpha <= 0f || p.y < -0.06f || p.y > 1.06f) continue
                val x = left + width*p.x
                val y = top + height*p.y
                paint.color = colors[i % colors.size]
                paint.alpha = (opacity * 0.91f * p.alpha).toInt().coerceIn(0,255)
                if (i % 4 == 0) {
                    canvas.drawCircle(x,y,(2.9f+(i%3)*0.65f)*density,paint)
                } else {
                    val w = (4.2f+(i%3)*0.8f)*density
                    val h = (8.5f+(i%5)*1.05f)*density
                    val rotated = canvas.save()
                    canvas.rotate(p.angle,x,y)
                    canvas.drawRoundRect(x-w/2,y-h/2,x+w/2,y+h/2,1.3f*density,1.3f*density,paint)
                    canvas.restoreToCount(rotated)
                }
            }
        } finally {
            canvas.restoreToCount(save)
        }
    }

    override fun setAlpha(alpha: Int) { opacity = alpha.coerceIn(0,255); invalidateSelf() }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter; invalidateSelf() }
    @Deprecated("Android Drawable opacity")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/**
 * Actual application-window display-only host. Initial display is admitted only
 * from a genuine already-mounted destination's one-shot pulse. Afterwards the
 * finite decorative session keeps its original monotonic deadline, independent
 * of the source composable, route or 900ms receipt-reference cleanup.
 *
 * All owner/window bookkeeping and drawing happen on Main. Background, identity
 * change, ambiguous/multiple resumed owners and disallowed/secure windows stop
 * playback; nothing can create tool authority or replay a receipt.
 */
internal object AppSuccessCelebrationVisuals : Application.ActivityLifecycleCallbacks {
    private val playback = CelebrationPlayback()
    private val identities = IdentityHashMap<Activity,Any>()
    private val started = Collections.newSetFromMap(IdentityHashMap<Activity,Boolean>())
    private val resumed = Collections.newSetFromMap(IdentityHashMap<Activity,Boolean>())
    private var installed = false
    private var activeOwner: Any? = null
    private class Style(val notice: ConsentAuthUiNotice,val colors: IntArray,val accent: Int,
                        var reduced: Boolean)
    private var style: Style? = null
    private class Layer(val owner: Activity,val root: ViewGroup,val stamp: Any,
                        val drawable: FallingCelebrationDrawable)
    private var layer: Layer? = null
    // Window snapshot guards for a separately reviewed capture caller. A render
    // may still be present in a compositor buffer after overlay.remove.
    private class CaptureFence(var generation: Any = Any(),var dirty: Boolean = false,
                               var cleanToken: Any? = null)
    private class CaptureStamp(val owner: Any,val root: View,val generation: Any)
    private val captureFences = IdentityHashMap<Activity,CaptureFence>()
    private var framePosted = false
    private class DialogLayer(val key: Any,val window: Window,val view: View)
    private val dialogs = IdentityHashMap<Activity,DialogLayer>()
    private val frameCallback = Choreographer.FrameCallback {
        framePosted = false
        refresh()
    }

    fun install(application: Application) {
        if (installed || Looper.myLooper() !== Looper.getMainLooper()) return
        installed = true
        application.registerActivityLifecycleCallbacks(this)
    }

    private fun dirtyCapture(activity: Activity) {
        val fence = captureFences.getOrPut(activity) { CaptureFence() }
        fence.generation = Any()
        fence.dirty = true
        fence.cleanToken = null
    }

    /** A capture may resume only after a fresh real clean draw; callback generation
     * invalidates both older requests and older clean observations. */
    private fun scheduleCleanCapture(activity: Activity) {
        val fence = captureFences[activity] ?: return
        if (!fence.dirty || fence.cleanToken != null || layer?.owner === activity ||
            !resumed.contains(activity) || activity.isDestroyed) return
        val root = activity.window.decorView
        if (!root.isAttachedToWindow || !root.viewTreeObserver.isAlive ||
            root.windowVisibility != View.VISIBLE) return
        val token = Any()
        fence.cleanToken = token
        val generation = fence.generation
        fun clean() {
            if (captureFences[activity] === fence && fence.cleanToken === token &&
                fence.generation === generation && layer?.owner !== activity &&
                resumed.contains(activity) && !activity.isDestroyed &&
                activity.window.decorView === root && root.isAttachedToWindow) {
                fence.cleanToken = null
                fence.generation = Any()
                fence.dirty = false
            } else if (fence.cleanToken === token) fence.cleanToken = null
        }
        // Commit callbacks are stronger on supported hardware. Keep pre-Q or
        // software roots fail-closed for snapshots after a decoration rather than
        // asserting that a mere invalidate/post proved clean compositor pixels.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && root.isHardwareAccelerated) {
            root.viewTreeObserver.registerFrameCommitCallback { root.post { clean() } }
            root.invalidate()
        } else {
            fence.cleanToken = null
        }
    }

    fun captureStamp(activity: Activity): Any? {
        if (Looper.myLooper() !== Looper.getMainLooper() || activity.isDestroyed) return null
        val owner = identities[activity] ?: return null
        val fence = captureFences[activity] ?: return null
        if (fence.dirty || layer?.owner === activity || (playback.hasActive() && activeOwner === owner)) {
            scheduleCleanCapture(activity)
            return null
        }
        return CaptureStamp(owner,activity.window.decorView,fence.generation)
    }

    fun captureStillSafe(activity: Activity,stamp: Any): Boolean {
        if (Looper.myLooper() !== Looper.getMainLooper()) return false
        val expected = stamp as? CaptureStamp ?: return false
        val now = captureStamp(activity) as? CaptureStamp ?: return false
        return expected.owner === now.owner && expected.root === now.root &&
            expected.generation === now.generation
    }

    private fun removeLayer() {
        val previous = layer
        layer = null
        if (previous != null) {
            dirtyCapture(previous.owner)
            runCatching { previous.root.overlay.remove(previous.drawable) }
            scheduleCleanCapture(previous.owner)
        }
    }

    private fun clear() {
        playback.clear()
        removeLayer()
        style = null
        activeOwner = null
        if (framePosted) {
            Choreographer.getInstance().removeFrameCallback(frameCallback)
            framePosted = false
        }
    }

    private fun schedule() {
        if (!framePosted && playback.hasActive()) {
            framePosted = true
            Choreographer.getInstance().postFrameCallback(frameCallback)
        }
    }

    private fun allowedTransfer(activity: Activity): Boolean = when (activity) {
        is MainActivity, is SettingsActivity, is FeedSearchActivity, is FeedPostDetailActivity,
        is FeedPhotoViewerActivity, is UserProfileActivity, is MyFavoritesActivity,
        is GalleryActivity, is MyPhotosActivity, is PhotoDetailActivity,
        is FeedAiActivity, is CameraActivity -> true
        else -> false
    }

    private fun rootFor(activity: Activity): ViewGroup? {
        val dialog = dialogs[activity]
        val window = if (dialog != null && dialog.view.isAttachedToWindow &&
            dialog.view.rootView === dialog.window.decorView) dialog.window else activity.window
        if (secure(window)) return null
        val decor = window.decorView as? ViewGroup ?: return null
        return decor.takeIf { it.isAttachedToWindow && it.windowToken != null &&
            it.width > 0 && it.height > 0 && it.windowVisibility == View.VISIBLE }
    }

    private fun refresh() {
        if (!playback.hasActive()) { clear(); return }
        val current = resumed.singleOrNull()
        val currentToken = current?.let(identities::get)
        if (current != null && (current.isDestroyed || secure(current.window) ||
            (dialogs[current]?.let { secure(it.window) } == true) ||
            (activeOwner !== currentToken && !allowedTransfer(current)))) {
            clear()
            return
        }
        val notice = actualCelebrationNotice()
        val frame = playback.reconcile(SystemClock.elapsedRealtime(),notice,started.size,resumed.size,currentToken)
        if (frame == null) {
            removeLayer()
            if (!playback.hasActive()) clear() else schedule()
            return
        }
        if (current == null || frame.owner !== currentToken) { clear(); return }
        activeOwner = frame.owner
        val visualStyle = style
        if (visualStyle == null || visualStyle.notice !== notice) { clear(); return }
        val root = rootFor(current)
        if (root == null || current.isFinishing) {
            // Actual next app Activity may not have attached its root yet. Only the
            // remaining original deadline can display once it actually mounts.
            removeLayer()
            schedule()
            return
        }
        val attached = layer?.takeIf { it.root === root } ?: run {
            removeLayer()
            val stamp = Any()
            val newDrawable = FallingCelebrationDrawable(root.resources.displayMetrics.density,
                visualStyle.colors,visualStyle.accent) {
                actualCelebrationNotice() === visualStyle.notice &&
                    layer?.stamp === stamp && resumed.size == 1 && resumed.contains(current) &&
                    !current.isFinishing && !current.isDestroyed && !secure(current.window) &&
                    dialogs[current]?.let { secure(it.window) } != true && root.isAttachedToWindow
            }
            val next = Layer(current,root,stamp,newDrawable)
            layer = next
            dirtyCapture(current)
            newDrawable.setBounds(0,0,root.width,root.height)
            if (!runCatching { root.overlay.add(newDrawable) }.isSuccess) {
                clear()
                return
            }
            next
        }
        val bounds = attached.drawable.bounds
        if (bounds.width() != root.width || bounds.height() != root.height)
            attached.drawable.setBounds(0,0,root.width,root.height)
        visualStyle.reduced = visualStyle.reduced || frame.reducedMotion ||
            !visualMotionAllowed(root.context,false)
        attached.drawable.frame(frame.progress,visualStyle.reduced)
        schedule()
    }

    /** Called only by the actual original Compose receipt mount. The pure playback
     * consumes the stamped pulse itself; an old/duplicate/new-overlapping pulse cannot restart it. */
    fun start(view: View,pulse: SuccessCelebrationPulse,reducedMotion: Boolean,
              accent: Int,success: Int) {
        if (Looper.myLooper() !== Looper.getMainLooper()) return
        // Pre-admission failures are terminal for this decorative pulse only;
        // an obsolete source must not mount it later on an unrelated visit.
        fun discard() { pulse.consumeDisplay() }
        if (!installed || !view.isAttachedToWindow) { discard(); return }
        val owner = activityOf(view) ?: run { discard(); return }
        val token = identities[owner] ?: run { discard(); return }
        if (owner.isFinishing || owner.isDestroyed || secure(owner.window) ||
            resumed.size != 1 || !resumed.contains(owner) || !started.contains(owner) ||
            view.rootView !== owner.window.decorView || rootFor(owner) == null) { discard(); return }
        val notice = actualCelebrationNotice()
        val reduced = reducedMotion || !visualMotionAllowed(owner,false)
        if (playback.start(pulse,notice,token,SystemClock.elapsedRealtime(),reduced)) {
            val verifiedNotice = notice ?: run { clear(); return }
            activeOwner = token
            style = Style(verifiedNotice,intArrayOf(accent,success,0xFFE9AA43.toInt(),
                0xFFDF6889.toInt(),0xFF5B93E6.toInt(),0xFF48BFA4.toInt()),accent,reduced)
        }
        refresh()
    }

    /** The only separately owned Dialog window hooked by this package is the
     * real recipe-result dialog. No other app/OS Dialog windows are assumed. */
    fun attachRecipeDialog(ownerView: View,dialogView: View,key: Any) {
        val owner = activityOf(ownerView) as? CameraActivity ?: return
        if (!identities.containsKey(owner) || !ownerView.isAttachedToWindow || !dialogView.isAttachedToWindow ||
            ownerView.rootView !== owner.window.decorView || owner.isFinishing || owner.isDestroyed) return
        var parent = dialogView.parent
        var provider: DialogWindowProvider? = null
        repeat(12) {
            val p = parent ?: return@repeat
            if (p is DialogWindowProvider) { provider = p; parent = null }
            else parent = p.parent
        }
        val window = provider?.window ?: return
        if (window === owner.window || dialogView.rootView !== window.decorView) return
        dialogs[owner] = DialogLayer(key,window,dialogView)
        refresh()
    }

    fun detachRecipeDialog(ownerView: View,key: Any) {
        val owner = activityOf(ownerView) as? CameraActivity ?: return
        if (dialogs[owner]?.key === key) {
            dialogs.remove(owner)
            refresh()
        }
    }

    override fun onActivityCreated(activity: Activity,savedInstanceState: Bundle?) {
        if (!identities.containsKey(activity)) identities[activity] = Any()
        captureFences.getOrPut(activity) { CaptureFence() }
    }
    override fun onActivityStarted(activity: Activity) {
        if (!identities.containsKey(activity)) identities[activity] = Any()
        captureFences.getOrPut(activity) { CaptureFence() }
        started.add(activity)
        refresh()
    }
    override fun onActivityResumed(activity: Activity) {
        resumed.add(activity)
        if (!started.contains(activity)) clear() else {
            refresh()
            scheduleCleanCapture(activity)
        }
    }
    override fun onActivityPaused(activity: Activity) {
        resumed.remove(activity)
        captureFences[activity]?.cleanToken = null
        // Detach synchronously before the existing PageBack pause callback.
        refresh()
    }
    override fun onActivityStopped(activity: Activity) {
        resumed.remove(activity)
        started.remove(activity)
        refresh()
    }
    override fun onActivitySaveInstanceState(activity: Activity,outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) {
        val token = identities.remove(activity)
        resumed.remove(activity)
        started.remove(activity)
        dialogs.remove(activity)
        if (activeOwner != null && activeOwner === token) clear() else refresh()
        captureFences.remove(activity)
    }
}

/** Observe a genuinely mounted Compose result, then transfer decorative playback
 * ownership to the actual application window. No layout or touch interception. */
@Suppress("UNUSED_PARAMETER")
@Composable
internal fun SuccessCelebrationOverlay(
    pulse: SuccessCelebrationPulse?,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier
) {
    if (pulse == null) return
    val view = LocalView.current
    val accent = AppColor.accent.toArgb()
    val success = AppColor.success.toArgb()
    LaunchedEffect(pulse,view) {
        AppSuccessCelebrationVisuals.start(view,pulse,reducedMotion,accent,success)
    }
}

/** Actual recipe Dialog decor hook; the Activity and Dialog never both own a
 * drawable, and dismissal continues only the same remaining playback. */
@Composable
internal fun SuccessCelebrationRecipeDialogLayer(ownerView: View) {
    val dialogView = LocalView.current
    val key = remember(ownerView,dialogView) { Any() }
    DisposableEffect(ownerView,dialogView,key) {
        val listener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                AppSuccessCelebrationVisuals.attachRecipeDialog(ownerView,v,key)
            }
            override fun onViewDetachedFromWindow(v: View) {
                AppSuccessCelebrationVisuals.detachRecipeDialog(ownerView,key)
            }
        }
        dialogView.addOnAttachStateChangeListener(listener)
        if (dialogView.isAttachedToWindow)
            AppSuccessCelebrationVisuals.attachRecipeDialog(ownerView,dialogView,key)
        onDispose {
            dialogView.removeOnAttachStateChangeListener(listener)
            AppSuccessCelebrationVisuals.detachRecipeDialog(ownerView,key)
        }
    }
}
