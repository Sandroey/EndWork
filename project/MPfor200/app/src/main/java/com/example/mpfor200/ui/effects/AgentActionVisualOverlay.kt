package com.example.mpfor200.ui.effects

import android.animation.ValueAnimator
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import android.content.Context
import android.view.accessibility.AccessibilityManager
import android.os.Looper
import android.os.SystemClock
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.mpfor200.agent.session.AgentTimelineStage
import com.example.mpfor200.agent.session.AgentTimelineEvent
import com.example.mpfor200.agent.session.AgentTimelineKind
import com.example.mpfor200.agent.session.AgentToolObservation
import com.example.mpfor200.agent.session.AgentVisibleTimelineEntry
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.FontSize
import com.example.mpfor200.ui.theme.StatusBadgeTone
import kotlinx.coroutines.isActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

@Composable
internal fun visualEffectsForeground(): Boolean {
    val owner = LocalLifecycleOwner.current
    var resumed by remember(owner) {
        mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, _ ->
            resumed = owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        owner.lifecycle.addObserver(observer)
        resumed = owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return resumed
}

internal fun visualMotionAllowed(context: Context, reducedMotion: Boolean): Boolean =
    !reducedMotion && runCatching {
        ValueAnimator.areAnimatorsEnabled() &&
            context.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled != true
    }.getOrDefault(false)


/** Main-thread, per actual page. A lifecycle/window check is independent of the caller's real lease. */
internal class AgentStagedVisualHost internal constructor(
    private val owner: Any,
    private val view: View,
    private val lifecycle: Lifecycle
) {
    private val gate = AgentStagedVisualGate(owner, SystemClock::elapsedRealtime)
    var activeTicket by mutableStateOf<AgentStagedVisualTicket?>(null)
        private set
    var geometrySignal by mutableStateOf(Any())
        private set

    private fun foreground(): Boolean = Looper.myLooper() === Looper.getMainLooper() &&
        lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
        view.isAttachedToWindow && view.isShown && view.windowVisibility == View.VISIBLE

    fun begin(owner: Any, runRef: Any, target: AgentVisualTarget?, step: AgentVisualStep): AgentStagedVisualTicket? {
        if (!foreground()) return null
        return gate.begin(owner,runRef,target,step)?.also { activeTicket = it }
    }

    /**
     * A real draw acknowledgment, not a delay, proves this visual was actually drawn.
     * Allow a short readable preparation only before invocation; a stale or invisible
     * current root times out without starting an operation. Callers still check their
     * own real action/identity/permission tickets before the actual effect.
     */
    suspend fun awaitVisible(ticket: AgentStagedVisualTicket, reducedMotion: Boolean,
        stillCurrent: () -> Boolean): Boolean {
        val result = withTimeoutOrNull(650L) {
            while (foreground() && activeTicket === ticket && gate.current(ticket) && stillCurrent()) {
                val dwell = if (visualMotionAllowed(view.context,reducedMotion)) 320L else 0L
                if (gate.ready(ticket,dwell)) return@withTimeoutOrNull foreground() && stillCurrent()
                delay(12L)
            }
            false
        } == true
        if (!result) cancel(ticket)
        return result
    }

    fun invoked(ticket: AgentStagedVisualTicket): Boolean =
        foreground() && activeTicket === ticket && gate.invoked(ticket)

    fun isInvokedCurrent(ticket: AgentStagedVisualTicket): Boolean =
        foreground() && activeTicket === ticket && gate.isInvokedCurrent(ticket)

    fun complete(ticket: AgentStagedVisualTicket, outcome: AgentVisualStepOutcome): Boolean =
        gate.complete(ticket,outcome).also { accepted ->
            if (accepted && activeTicket === ticket) activeTicket = null
        }

    fun cancel(ticket: AgentStagedVisualTicket): Boolean =
        gate.cancel(ticket).also { accepted ->
            if (accepted && activeTicket === ticket) activeTicket = null
        }

    fun clear(owner: Any): Boolean = gate.clear(owner).also { accepted ->
        if (accepted && this.owner === owner) activeTicket = null
    }

    internal fun matches(state: AgentActionVisualState): Boolean = gate.matches(state)
    internal fun hasRoot(): Boolean = foreground() && gate.hasRoot()
    internal fun hasAnchor(target: AgentVisualTarget, instance: Any): Boolean =
        foreground() && gate.hasAnchor(target,instance)
    internal fun attachRoot(id: Any) { if (gate.attachRoot(id)) geometrySignal = Any() }
    internal fun positionRoot(id: Any, rect: AgentVisualRect?) {
        if (gate.positionRoot(id,rect)) geometrySignal = Any()
    }
    internal fun detachRoot(id: Any) { if (gate.detachRoot(id)) geometrySignal = Any() }

    internal fun attachAnchor(target: AgentVisualTarget, instance: Any, id: Any) {
        if (gate.attachAnchor(target,instance,id)) geometrySignal = Any()
    }
    internal fun positionAnchor(target: AgentVisualTarget, instance: Any, id: Any, rect: AgentVisualRect?) {
        if (gate.positionAnchor(target,instance,id,rect)) geometrySignal = Any()
    }
    internal fun detachAnchor(target: AgentVisualTarget, instance: Any, id: Any) {
        if (gate.detachAnchor(target,instance,id)) geometrySignal = Any()
    }

    internal fun drawFrame(id: Any, state: AgentActionVisualState): AgentStagedVisualFrame? =
        if (foreground()) gate.frame(id,state) else null

    /** Called at the end of an actual draw pass. Post on the UI queue; no work is dispatched here. */
    internal fun finishedDraw(frame: AgentStagedVisualFrame) {
        if (!foreground() || !gate.schedule(frame)) return
        if (!view.post { gate.acknowledge(frame,foreground()) }) gate.acknowledge(frame,false)
    }
}

@Composable
internal fun rememberAgentStagedVisualHost(owner: Any): AgentStagedVisualHost {
    val view = LocalView.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val host = remember(owner,view,lifecycle) { AgentStagedVisualHost(owner,view,lifecycle) }
    DisposableEffect(host,lifecycle,owner) {
        val observer = LifecycleEventObserver { _, _ ->
            if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) host.clear(owner)
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            host.clear(owner)
        }
    }
    return host
}

private fun LayoutCoordinates.visibleVisualRect(): AgentVisualRect? {
    if (!isAttached || size.width <= 0 || size.height <= 0) return null
    val bounds = runCatching { boundsInWindow() }.getOrNull() ?: return null
    return AgentVisualRect(bounds.left,bounds.top,bounds.right,bounds.bottom).takeIf { it.valid }
}

/** Register an actual visible product node. No touch interceptor or action coordinates. */
internal fun Modifier.agentVisualAnchor(host: AgentStagedVisualHost, target: AgentVisualTarget,
    instance: Any): Modifier = composed {
    val registration = remember(host,target,instance) { Any() }
    DisposableEffect(host,target,instance,registration) {
        host.attachAnchor(target,instance,registration)
        onDispose { host.detachAnchor(target,instance,registration) }
    }
    Modifier.onGloballyPositioned { coords ->
        host.positionAnchor(target,instance,registration,coords.visibleVisualRect())
    }
}

/**
 * Non-intercepting, decorative sibling of the current page content. Only a current
 * admitted timeline run can create [state]. The traveling light communicates activity,
 * never a percentage, a click, a swipe or a promise that a remote request succeeded.
 */
@Composable
internal fun AgentActionVisualOverlay(
    state: AgentActionVisualState?,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
    stagedHost: AgentStagedVisualHost? = null,
    continuityRef: Any? = null,
    continuityVisible: Boolean = false
) {
    val resumed = visualEffectsForeground()
    if (state == null || !resumed) return
    // Only the current actual guided Settings target may opt into a continuous
    // decorative perimeter between real stages (e.g. the visible menu morph).
    // No historical/source proposal, other tool kind, or naked Boolean can use it.
    val continuous = continuityVisible && continuityRef is AgentToolObservation &&
        state.run.observationRef === continuityRef && state.run.kind == AgentTimelineKind.THEME &&
        state.run.stagedOnly && state.event in setOf(AgentTimelineEvent.THEME_TARGET_MOUNTED,
            AgentTimelineEvent.THEME_ROW_LOCATED,AgentTimelineEvent.THEME_MENU_OPENED,
            AgentTimelineEvent.THEME_OPTION_READY,AgentTimelineEvent.LOCAL_ACTION_STARTED)
    if (continuityRef != null && !continuous) return
    // Actual staged proof still requires the exact current ticket. In a gap the
    // root and painter stay attached across the same live observation, but there
    // is no draw-frame request, focus mark, acknowledgment or execution effect.
    val stagedTicket = stagedHost?.activeTicket
    val stageState = state.takeIf { !it.run.stagedOnly ||
        (stagedTicket != null && stagedHost?.matches(it) == true) }
    if (stageState == null && !continuous) return
    val visualIdentity = if (continuous) continuityRef else state.run
    val rootRegistration = remember(stagedHost) { Any() }
    DisposableEffect(stagedHost,rootRegistration) {
        stagedHost?.attachRoot(rootRegistration)
        onDispose { stagedHost?.detachRoot(rootRegistration) }
    }
    val context = LocalContext.current
    val accent = AppColor.accent
    val motion = visualMotionAllowed(context, reducedMotion)
    // A brief contact mark follows only the actual measured control. It never
    // generates a MotionEvent or acknowledges a stage on behalf of the renderer.
    val tap = remember(stagedTicket) { Animatable(0f) }
    LaunchedEffect(stagedTicket,motion) {
        if (motion && stagedTicket != null && stagedTicket.target != AgentVisualTarget.CAMERA_PREVIEW)
            tap.animateTo(1f,tween(305))
    }
    val phase = remember(visualIdentity) { mutableFloatStateOf(0f) }
    val moving = remember(visualIdentity, motion) { mutableStateOf(motion) }
    LaunchedEffect(visualIdentity, motion, resumed) {
        if (!motion) {
            moving.value = false
            return@LaunchedEffect
        }
        moving.value = true
        val started = withFrameNanos { it }
        while (isActive) {
            val now = withFrameNanos { it }
            // Honor changes to animation/accessibility settings during a real run.
            if (!visualMotionAllowed(context, reducedMotion)) {
                moving.value = false
                break
            }
            phase.floatValue = ((now - started).coerceAtLeast(0L) % 5_100_000_000L) /
                5_100_000_000f
        }
    }

    val view = LocalView.current
    val hardware = view.isHardwareAccelerated
    val rimPainter = remember(hardware, accent) { createAgentRimPainter(hardware, accent) }

    Spacer(modifier.onGloballyPositioned { coords ->
        stagedHost?.positionRoot(rootRegistration,coords.visibleVisualRect())
    }.drawWithCache {
        val inset = 3.dp.toPx() // focus ornament inset, not the screen-edge rim
        onDrawBehind {
            if (!size.width.isFinite() || !size.height.isFinite() || size.minDimension <= 0f)
                return@onDrawBehind

            // The old-like perimeter is only a painter. Keep the actual matching
            // typed draw + posted acknowledgment before any executor can proceed.
            val frame = stageState?.let { exact ->
                stagedHost?.let { host ->
                    host.geometrySignal
                    // Composition may still describe a stage whose ticket ended
                    // before this draw. A continuity-only rim must not request proof.
                    if (host.activeTicket != null && host.matches(exact))
                        host.drawFrame(rootRegistration,exact)
                    else null
                }
            }
            if (!continuous && state.run.stagedOnly && frame == null) return@onDrawBehind
            rimPainter(phase.floatValue, 1f, moving.value, null, 0f, 0f)
            if (frame != null) {
                // Window rect is clipped to this actual measured root; transform only for drawing.
                frame.focus?.let { focus ->
                    val root = frame.root
                    val sx = size.width / (root.right - root.left)
                    val sy = size.height / (root.bottom - root.top)
                    val margin = 3.dp.toPx()
                    val left = ((focus.left-root.left)*sx-margin).coerceAtLeast(inset)
                    val top = ((focus.top-root.top)*sy-margin).coerceAtLeast(inset)
                    val right = ((focus.right-root.left)*sx+margin).coerceAtMost(size.width-inset)
                    val bottom = ((focus.bottom-root.top)*sy+margin).coerceAtMost(size.height-inset)
                    if (right > left && bottom > top) {
                        val radius = minOf(14.dp.toPx(),(right-left)/2f,(bottom-top)/2f)
                        drawRoundRect(accent.copy(alpha = 0.13f),Offset(left,top),Size(right-left,bottom-top),
                            CornerRadius(radius,radius),style = Stroke(5.dp.toPx()))
                        drawRoundRect(accent.copy(alpha = 0.80f),Offset(left,top),Size(right-left,bottom-top),
                            CornerRadius(radius,radius),style = Stroke(1.4.dp.toPx()))
                        val progress = tap.value
                        if (moving.value && progress > 0f && progress < 1f) {
                            val touch = Offset((left+right)/2f,(top+bottom)/2f)
                            drawCircle(accent.copy(alpha = .46f*(1f-progress)),
                                (5f + 20f*progress).dp.toPx(),touch)
                            drawCircle(accent.copy(alpha = .75f*(1f-progress)),
                                (7f + 22f*progress).dp.toPx(),touch,style = Stroke(1.6.dp.toPx()))
                        }
                    }
                }
                stagedHost?.finishedDraw(frame)
            }
        }
    })
}

/** The unified AI marquee language (matching CameraAiMotion's AGSL prism perimeter &
 * smooth shrink-to-target halo): full rounded screen perimeter with continuous hue
 * sweep, luminous exponential bloom and soft white crest, smoothly morphing onto any
 * rounded-rectangle target control when focus transitions 0 -> 1. */
private fun perimeterHue(accent: Color): Float {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(accent.toArgb(),hsv)
    return hsv[0]
}

private typealias AgentRimPainter = DrawScope.(
    phase: Float,
    opacity: Float,
    moving: Boolean,
    targetRect: Rect?,
    targetCornerPx: Float,
    focus: Float
) -> Unit

private fun createAgentRimPainter(hardware: Boolean, accent: Color): AgentRimPainter {
    val hue = perimeterHue(accent)
    if (hardware && Build.VERSION.SDK_INT >= 33) {
        createAgslAgentRim(accent, hue)?.let { return it }
    }
    return createCanvasAgentRim(accent, hue)
}

@RequiresApi(33)
private fun createAgslAgentRim(seed: Color, hue: Float): AgentRimPainter? {
    val shader = try {
        RuntimeShader(AGENT_RIM_SHADER).apply {
            setColorUniform("seed", seed.toArgb())
            setFloatUniform("hue", hue / 360f)
        }
    } catch (_: IllegalArgumentException) {
        return null
    }
    val brush = ShaderBrush(shader)
    return { phase, opacity, moving, targetRect, targetCornerPx, focus ->
        if (size.width.isFinite() && size.height.isFinite() && size.minDimension > 0f && opacity > 0.001f) {
            val f = if (targetRect != null) focus.coerceIn(0f, 1f) else 0f
            val cx = targetRect?.center?.x ?: (size.width * 0.5f)
            val cy = targetRect?.center?.y ?: (size.height * 0.5f)
            val halfW = (targetRect?.width?.times(0.5f) ?: (size.width * 0.5f)).coerceAtLeast(8f)
            val halfH = (targetRect?.height?.times(0.5f) ?: (size.height * 0.5f)).coerceAtLeast(8f)
            val corner = targetCornerPx.coerceIn(0f, minOf(halfW, halfH))
            shader.setFloatUniform("extent", size.width, size.height)
            shader.setFloatUniform("flow", density, phase, opacity, if (moving) 1f else 0f)
            shader.setFloatUniform("targetBox", cx, cy, halfW, halfH)
            shader.setFloatUniform("targetStyle", f, corner)
            when {
                f < 0.005f -> {
                    val holeInset = minOf(76.dp.toPx(), size.minDimension * 0.49f)
                    clipRect(holeInset, holeInset, size.width - holeInset, size.height - holeInset, ClipOp.Difference) {
                        drawRect(brush)
                    }
                }
                f > 0.995f && targetRect != null -> {
                    val pad = 42.dp.toPx()
                    clipRect(
                        left = (targetRect.left - pad).coerceAtLeast(0f),
                        top = (targetRect.top - pad).coerceAtLeast(0f),
                        right = (targetRect.right + pad).coerceAtMost(size.width),
                        bottom = (targetRect.bottom + pad).coerceAtMost(size.height)
                    ) {
                        drawRect(brush)
                    }
                }
                else -> drawRect(brush)
            }
        }
    }
}

private const val AGENT_RIM_SHADER = """
uniform float2 extent;
uniform float4 flow;        // x=density, y=phase, z=opacity, w=moving(0/1)
uniform float4 targetBox;   // x=cx, y=cy, z=halfW, w=halfH
uniform float2 targetStyle; // x=focus(0=screen,1=target), y=targetCornerPx
uniform float hue;
layout(color) uniform half4 seed;

half4 main(float2 p) {
    float d = max(flow.x, 1.0);
    float f = clamp(targetStyle.x, 0.0, 1.0);
    float2 screenHalf = max(extent * 0.5 - 1.5 * d, float2(1.0));
    float2 targetHalf = max(targetBox.zw, float2(1.0));
    float2 center = mix(extent * 0.5, targetBox.xy, f);
    float2 halfBox = mix(screenHalf, targetHalf, f);
    float screenRad = min(32.5 * d, min(screenHalf.x, screenHalf.y));
    float targetRad = min(targetStyle.y, min(targetHalf.x, targetHalf.y));
    float rad = mix(screenRad, targetRad, f);

    float2 rel = p - center;
    float2 q = abs(rel) - (halfBox - rad);
    float sd = length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - rad;
    float distance = abs(sd) / d;

    float maxDist = mix(75.0, 34.0, f);
    if (distance > maxDist) return half4(0.0);

    float moving = flow.w;
    float angle = atan(rel.y, rel.x) * 0.159154943;
    float t = angle - flow.y;
    float beam = moving > 0.5 ? (0.5 + 0.5 * cos(12.56637 * t + sin(6.283185 * angle))) : 0.45;
    float glint = moving > 0.5 ? pow(beam, 12.0) : 0.0;
    float band = hue - t + 0.06 * sin(18.84956 * t);
    float3 prism = clamp(abs(fract(band + float3(0.0, 0.66667, 0.33333)) * 6.0 - 3.0) - 1.0, 0.0, 1.0);
    float core = 1.0 - smoothstep(0.4, mix(2.6, 2.2, f) + glint, distance);
    float width = (9.0 + 15.0 * beam + 9.0 * glint) * (1.55 - 0.55 * flow.z) * mix(1.0, 0.38, f);
    float bloom = exp(-distance / width) * (1.0 - smoothstep(maxDist * 0.52, maxDist, distance));
    float3 prismMix = moving > 0.5 ? mix(seed.rgb, 0.1 + prism * 0.9, 0.32 + 0.43 * bloom + 0.2 * core) : seed.rgb;
    float3 tint = mix(prismMix, float3(1.0), glint * (0.24 + 0.55 * core));
    float a = min(1.0, (0.65 + 0.27 * beam) * bloom + core * mix(0.7, 0.88, f)) * flow.z;
    return half4(tint * a, a);
}
"""

private fun createCanvasAgentRim(accent: Color, hue: Float): AgentRimPainter =
    { phase, opacity, moving, targetRect, targetCornerPx, focus ->
        if (size.width.isFinite() && size.height.isFinite() && size.minDimension > 0f && opacity > 0.001f) {
            val f = if (targetRect != null) focus.coerceIn(0f, 1f) else 0f
            val screenCx = size.width * 0.5f
            val screenCy = size.height * 0.5f
            val cx = screenCx + ((targetRect?.center?.x ?: screenCx) - screenCx) * f
            val cy = screenCy + ((targetRect?.center?.y ?: screenCy) - screenCy) * f
            val halfW = screenCx + (((targetRect?.width?.times(0.5f)) ?: screenCx) - screenCx) * f
            val halfH = screenCy + (((targetRect?.height?.times(0.5f)) ?: screenCy) - screenCy) * f
            val screenCorner = minOf(30.dp.toPx(), screenCx, screenCy)
            val corner = screenCorner + (targetCornerPx.coerceIn(0f, minOf(halfW, halfH)) - screenCorner) * f
            val colors = if (moving) List(24) { i ->
                val t = (i / 24f - phase + 1f) % 1f
                val tint = Color.hsv((hue + t * 360f) % 360f, .86f, 1f)
                val crest = (1f - kotlin.math.abs(t - .5f) * 12f).coerceAtLeast(0f)
                lerp(lerp(accent, tint, .62f), Color.White, crest * .82f)
            } else List(24) { accent }
            val rim = Brush.sweepGradient(colors + colors.first(), center = Offset(cx, cy))
            val layers = if (!moving) 3 else if (f > 0.5f) 6 else 11
            for (i in layers downTo 0) {
                val stroke = ((2.5f + i * i * .36f) * (1f - 0.52f * f)).dp.toPx()
                if (stroke >= minOf(halfW, halfH) * 2f) continue
                val half = stroke / 2f
                val w = (halfW * 2f - stroke).coerceAtLeast(1f)
                val h = (halfH * 2f - stroke).coerceAtLeast(1f)
                val radius = (corner - half).coerceAtLeast(0f)
                drawRoundRect(
                    brush = rim,
                    topLeft = Offset(cx - w * 0.5f, cy - h * 0.5f),
                    size = Size(w, h),
                    cornerRadius = CornerRadius(radius, radius),
                    style = Stroke(stroke),
                    alpha = opacity * if (i == 0) (if (moving) 1f else .75f) else (if (moving) .106f else .10f)
                )
            }
        }
    }

/** Decorative only for the actual current mounted in-page navigation transition.
 * Never schedules a staged frame proof or represents successful target effects. */
@Composable
internal fun AgentNavigationRim(visible: Boolean, modifier: Modifier = Modifier,
    reducedMotion: Boolean = false) {
    val resumed = visualEffectsForeground()
    if (!visible || !resumed) return
    val context = LocalContext.current
    val accent = AppColor.accent
    val hardware = LocalView.current.isHardwareAccelerated
    val rimPainter = remember(hardware, accent) { createAgentRimPainter(hardware, accent) }
    val motion = visualMotionAllowed(context,reducedMotion)
    val phase = remember { mutableFloatStateOf(0f) }
    val moving = remember(motion) { mutableStateOf(motion) }
    LaunchedEffect(motion,resumed) {
        moving.value = motion
        if (!motion) return@LaunchedEffect
        val started = withFrameNanos { it }
        while (isActive) {
            val now = withFrameNanos { it }
            if (!visualMotionAllowed(context,reducedMotion)) {
                moving.value = false
                break
            }
            phase.floatValue = ((now-started).coerceAtLeast(0L) % 5_100_000_000L) / 5_100_000_000f
        }
    }
    Spacer(modifier.drawWithCache {
        onDrawBehind { rimPainter(phase.floatValue, 1f, moving.value, null, 0f, 0f) }
    })
}

/** Clean floating status pill at the top of the screen during guided operations,
 * matching the camera AI composition pill style. Non-intercepting and display-only. */
@Composable
internal fun AgentTopStatusPill(
    message: String,
    ready: Boolean,
    modifier: Modifier = Modifier,
    tag: String? = null
) {
    if (message.isBlank()) return
    val shape = RoundedCornerShape(percent = 50)
    Row(
        modifier = modifier
            .statusBarsPadding()
            .padding(top = 12.dp, start = 20.dp, end = 20.dp)
            .clip(shape)
            .background(AppColor.backgroundElevated.copy(alpha = if (AppColor.isDark) 0.92f else 0.95f))
            .border(0.8.dp, AppColor.stroke.copy(alpha = 0.7f), shape)
            .padding(horizontal = 16.dp, vertical = 9.dp)
            .then(if (tag != null) Modifier.testTag(tag) else Modifier)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (ready) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(AppColor.success))
        } else {
            CircularProgressIndicator(
                modifier = Modifier.size(13.dp),
                strokeWidth = 1.8.dp,
                color = AppColor.accent
            )
        }
        Text(
            text = message,
            color = AppColor.textPrimary,
            fontSize = FontSize.label,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** A one-shot or target-shrinking decoration following an observed location or verified setup.
 * When [targetRect] is provided, the full-screen rainbow marquee smoothly shrinks directly
 * onto the measured control (matching CameraScreen's shrink-to-shutter halo) and keeps
 * flowing around it until dismissed, paired with a top floating status pill.
 * It has no hit targets and cannot acknowledge or advance a tool. */
@Composable
internal fun AgentRimNotice(
    owner: Any,
    message: String,
    bottom: Dp,
    modifier: Modifier = Modifier,
    targetRect: Rect? = null,
    targetCornerRadius: Dp = 20.dp,
    persistUntilDismissed: Boolean = false
) {
    val foreground = visualEffectsForeground()
    val context = LocalContext.current
    val motion = visualMotionAllowed(context, false)
    val accent = AppColor.accent
    val hardware = LocalView.current.isHardwareAccelerated
    val rimPainter = remember(hardware, accent) { createAgentRimPainter(hardware, accent) }
    val shrink = remember(owner) { Animatable(if (motion) 0f else 1f) }
    val opacity = remember(owner) { Animatable(1f) }
    val phase = remember(owner) { mutableFloatStateOf(0f) }
    var done by remember(owner) { mutableStateOf(false) }
    var measured by remember(owner) { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(owner, foreground, motion, persistUntilDismissed) {
        if (!foreground) { done = true; return@LaunchedEffect }
        if (done) return@LaunchedEffect
        if (motion) shrink.animateTo(1f, tween(560, easing = FastOutSlowInEasing))
        else shrink.snapTo(1f)
        if (persistUntilDismissed) return@LaunchedEffect
        delay(if (motion) 2350L else 3500L)
        if (motion) opacity.animateTo(0f, tween(220))
        done = true
    }
    LaunchedEffect(owner, foreground, motion, done) {
        if (!foreground || done || !motion) return@LaunchedEffect
        val started = withFrameNanos { it }
        while (isActive) {
            val now = withFrameNanos { it }
            if (!visualMotionAllowed(context, false)) break
            phase.floatValue = ((now - started).coerceAtLeast(0L) % 5_100_000_000L) / 5_100_000_000f
        }
    }
    if (!foreground || done) return
    val useTargetShrink = targetRect != null && !targetRect.isEmpty
    Box(modifier.alpha(opacity.value)) {
        Spacer(Modifier.fillMaxSize().drawWithCache {
            onDrawBehind {
                val t = shrink.value
                if (useTargetShrink && targetRect != null) {
                    val pad = 4.dp.toPx()
                    val expanded = Rect(
                        left = (targetRect.left - pad).coerceAtLeast(2f),
                        top = (targetRect.top - pad).coerceAtLeast(2f),
                        right = (targetRect.right + pad).coerceAtMost(size.width - 2f),
                        bottom = (targetRect.bottom + pad).coerceAtMost(size.height - 2f)
                    )
                    if (expanded.width > 4f && expanded.height > 4f) {
                        rimPainter(
                            phase.floatValue,
                            1f,
                            motion,
                            expanded,
                            targetCornerRadius.toPx(),
                            t
                        )
                    }
                } else {
                    val w = measured.width.coerceAtMost(size.width.toInt())
                    val h = measured.height.coerceAtMost(size.height.toInt())
                    if (w <= 0 || h <= 0) return@onDrawBehind
                    val navBottom = bottom.toPx().coerceAtMost(size.height - h)
                    val rect = Rect(
                        left = (size.width - w) / 2f,
                        top = (size.height - h - navBottom).coerceAtLeast(0f),
                        right = (size.width + w) / 2f,
                        bottom = (size.height - navBottom).coerceAtMost(size.height)
                    )
                    rimPainter(phase.floatValue, 1f, motion, rect, 26.dp.toPx(), t)
                }
            }
        })
        if (useTargetShrink) {
            AgentTopStatusPill(
                message = message,
                ready = true,
                tag = "agentRimNotice",
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .alpha(((shrink.value - 0.35f) / 0.65f).coerceIn(0f, 1f))
            )
        } else {
            Text(
                message,
                Modifier.navigationBarsPadding().align(Alignment.BottomCenter).padding(bottom = bottom)
                    .padding(horizontal = 12.dp).onSizeChanged { measured = it }
                    .alpha(((shrink.value - .65f) / .35f).coerceIn(0f, 1f))
                    .padding(3.dp).clip(RoundedCornerShape(26.dp)).background(AppColor.backgroundElevated)
                    .padding(horizontal = 16.dp, vertical = 10.dp).testTag("agentRimNotice")
                    .semantics { liveRegion = LiveRegionMode.Polite },
                color = AppColor.textPrimary, fontSize = FontSize.label, fontWeight = FontWeight.Medium
            )
        }
    }
}

/** Non-intercepting focus ring + expanding tap ripple around a measured control
 * during an explicitly confirmed guided toggle step. */
@Composable
internal fun AgentFocusTapOverlay(
    targetRect: Rect?,
    cornerRadius: Dp = 20.dp,
    modifier: Modifier = Modifier
) {
    val foreground = visualEffectsForeground()
    if (!foreground || targetRect == null || targetRect.isEmpty) return
    val accent = AppColor.accent
    val motion = visualMotionAllowed(LocalContext.current, false)
    val tap = remember(targetRect) { Animatable(0f) }
    LaunchedEffect(targetRect, motion) {
        if (motion) tap.animateTo(1f, tween(380))
    }
    Spacer(modifier.drawWithCache {
        onDrawBehind {
            val margin = 4.dp.toPx()
            val left = (targetRect.left - margin).coerceAtLeast(2f)
            val top = (targetRect.top - margin).coerceAtLeast(2f)
            val right = (targetRect.right + margin).coerceAtMost(size.width - 2f)
            val bottom = (targetRect.bottom + margin).coerceAtMost(size.height - 2f)
            if (right <= left || bottom <= top) return@onDrawBehind
            val radius = minOf(cornerRadius.toPx(), (right - left) / 2f, (bottom - top) / 2f)
            drawRoundRect(accent.copy(alpha = 0.16f), Offset(left, top), Size(right - left, bottom - top),
                CornerRadius(radius, radius), style = Stroke(5.dp.toPx()))
            drawRoundRect(accent.copy(alpha = 0.85f), Offset(left, top), Size(right - left, bottom - top),
                CornerRadius(radius, radius), style = Stroke(1.6.dp.toPx()))
            val progress = tap.value
            if (motion && progress > 0f && progress < 1f) {
                val center = Offset((left + right) / 2f, (top + bottom) / 2f)
                drawCircle(accent.copy(alpha = 0.48f * (1f - progress)),
                    (6f + 22f * progress).dp.toPx(), center)
                drawCircle(accent.copy(alpha = 0.78f * (1f - progress)),
                    (8f + 24f * progress).dp.toPx(), center, style = Stroke(1.6.dp.toPx()))
            }
        }
    })
}

/** Existing history stays read-only; every displayed step comes from the typed projection.
 * No historical button, retry or camera card is restored here. */
@Composable
internal fun AgentActionTimelineSteps(
    entry: AgentVisibleTimelineEntry,
    modifier: Modifier = Modifier
) {
    val last = entry.steps.lastOrNull() ?: return
    var expanded by remember(entry.id) { mutableStateOf(false) }
    val expandable = entry.steps.size > 1
    val colors = AppColor
    val tone = when (entry.stage) {
        AgentTimelineStage.FAILED, AgentTimelineStage.NOT_APPLIED -> StatusBadgeTone.Error
        AgentTimelineStage.UNKNOWN, AgentTimelineStage.UNKNOWN_POSSIBLE_SEND -> StatusBadgeTone.Warning
        else -> StatusBadgeTone.Accent
    }
    val status = colors.statusBadge(tone)
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = modifier.fillMaxWidth()
            .clip(shape)
            .background(colors.surface)
            .border(0.8.dp, colors.stroke, shape)
    ) {
        val toggle = if (expandable) Modifier.clickable(
            role = Role.Button,
            onClickLabel = if (expanded) "收起操作过程" else "展开操作过程"
        ) { expanded = !expanded } else Modifier
        Row(
            modifier = Modifier.fillMaxWidth().then(toggle)
                .heightIn(min = if (expandable) 48.dp else 34.dp)
                .padding(horizontal = 12.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(7.dp).background(
                if (entry.stage == AgentTimelineStage.VERIFIED) colors.success
                else status.content, RoundedCornerShape(percent = 50)
            ))
            Text(
                text = last.text,
                color = if (entry.stage == AgentTimelineStage.FAILED ||
                    entry.stage == AgentTimelineStage.UNKNOWN ||
                    entry.stage == AgentTimelineStage.UNKNOWN_POSSIBLE_SEND ||
                    entry.stage == AgentTimelineStage.NOT_APPLIED) colors.textPrimary
                    else colors.textSecondary,
                fontSize = FontSize.label,
                modifier = Modifier.weight(1f)
            )
            if (expandable) Text(
                if (expanded) "收起" else "展开",
                color = colors.activeHintText,
                fontSize = FontSize.caption,
                fontWeight = FontWeight.Medium
            )
        }
        if (expanded && expandable) {
            Column(
                Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                entry.steps.forEach { step ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top) {
                        Box(Modifier.padding(top = 5.dp).size(5.dp)
                            .background(colors.textSecondary, RoundedCornerShape(percent = 50)))
                        Text(step.text, color = colors.textPrimary, fontSize = FontSize.label)
                    }
                }
            }
        }
    }
}
