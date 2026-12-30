package com.example.mpfor200.ui.effects

import android.animation.ValueAnimator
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
                val dwell = if (visualMotionAllowed(view.context,reducedMotion)) 280L else 0L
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

    Spacer(modifier.onGloballyPositioned { coords ->
        stagedHost?.positionRoot(rootRegistration,coords.visibleVisualRect())
    }.drawWithCache {
        val inset = 3.dp.toPx() // focus ornament inset, not the screen-edge rim
        val hue = perimeterHue(accent)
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
            drawAgentPerimeter(accent,hue,phase.floatValue,moving.value)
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
                    }
                }
                stagedHost?.finishedDraw(frame)
            }
        }
    })
}

/** The original Guide visual language: full rounded screen perimeter, a continuous
 * hue sweep with a soft white crest and wide luminous falloff, not a small progress arc.
 * This is rendering only; no shutter/coordinate simulation or execution grant. */
private fun perimeterHue(accent: Color): Float {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(accent.toArgb(),hsv)
    return hsv[0]
}

private fun DrawScope.drawAgentPerimeter(accent: Color, hue: Float, phase: Float, moving: Boolean) {
    if (!size.width.isFinite() || !size.height.isFinite() || size.minDimension <= 0f) return
    val colors = if (moving) List(24) { i ->
        val t = (i / 24f - phase + 1f) % 1f
        val tint = Color.hsv((hue + t * 360f) % 360f,.86f,1f)
        val crest = (1f-kotlin.math.abs(t-.5f)*12f).coerceAtLeast(0f)
        lerp(lerp(accent,tint,.62f),Color.White,crest*.82f)
    } else List(24) { accent }
    val rim = Brush.sweepGradient(colors + colors.first(),center = center)
    val corner = minOf(30.dp.toPx(),size.width/2f,size.height/2f)
    // Soft wider strokes are painted behind the bright thin outer rim.
    for (i in (if (moving) 11 else 3) downTo 0) {
        val stroke = (2.5f+i*i*.36f).dp.toPx()
        if (stroke >= size.minDimension) continue
        val half = stroke/2f
        val width = size.width-stroke
        val height = size.height-stroke
        val radius = (corner-half).coerceAtLeast(0f)
        drawRoundRect(brush = rim,topLeft = Offset(half,half),size = Size(width,height),
            cornerRadius = CornerRadius(radius,radius),style = Stroke(stroke),
            alpha = if (i==0) (if (moving) 1f else .75f) else (if (moving) .106f else .10f))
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
        val hue = perimeterHue(accent)
        onDrawBehind { drawAgentPerimeter(accent,hue,phase.floatValue,moving.value) }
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
