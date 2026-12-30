package com.example.mpfor200.ui.effects

import android.animation.ValueAnimator
import android.content.Context
import android.view.accessibility.AccessibilityManager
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.mpfor200.agent.session.AgentTimelineStage
import com.example.mpfor200.agent.session.AgentVisibleTimelineEntry
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.FontSize
import com.example.mpfor200.ui.theme.StatusBadgeTone
import kotlinx.coroutines.isActive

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

/**
 * Non-intercepting, decorative sibling of the current page content. Only a current
 * admitted timeline run can create [state]. The traveling light communicates activity,
 * never a percentage, a click, a swipe or a promise that a remote request succeeded.
 */
@Composable
internal fun AgentActionVisualOverlay(
    state: AgentActionVisualState?,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier
) {
    if (state == null) return
    val resumed = visualEffectsForeground()
    if (!resumed) return
    val context = LocalContext.current
    val accent = AppColor.accent
    val motion = visualMotionAllowed(context, reducedMotion)
    val phase = remember(state.run) { mutableFloatStateOf(0f) }
    val moving = remember(state.run, motion) { mutableStateOf(motion) }
    LaunchedEffect(state.run, motion, resumed) {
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
            phase.floatValue = ((now - started).coerceAtLeast(0L) % 3_200_000_000L) /
                3_200_000_000f
        }
    }

    Spacer(modifier.drawWithCache {
        val inset = 7.dp.toPx()
        val width = (size.width - 2f * inset).coerceAtLeast(0f)
        val height = (size.height - 2f * inset).coerceAtLeast(0f)
        val corner = minOf(24.dp.toPx(), width / 2f, height / 2f)
        val outline = Path().apply {
            if (width > 0f && height > 0f) addRoundRect(
                RoundRect(Rect(inset, inset, inset + width, inset + height),
                    CornerRadius(corner, corner))
            )
        }
        val measure = PathMeasure().apply { setPath(outline, true) }
        val trace = Path()
        val length = measure.length
        val line = 1.2.dp.toPx()
        val glow = 8.dp.toPx()
        val soft = 4.dp.toPx()

        onDrawBehind {
            if (width <= 0f || height <= 0f || !length.isFinite() || length <= 0f)
                return@onDrawBehind

            drawRoundRect(
                color = accent.copy(alpha = if (moving.value) 0.15f else 0.50f),
                topLeft = Offset(inset, inset),
                size = Size(width, height),
                cornerRadius = CornerRadius(corner, corner),
                style = Stroke(width = line)
            )
            if (!moving.value) return@onDrawBehind

            // Geometry is cached; each frame updates only the highlighted arc.
            trace.reset()
            val start = phase.floatValue.coerceIn(0f, 0.999999f) * length
            val end = start + 0.19f * length
            measure.getSegment(start, minOf(end, length), trace, true)
            if (end > length) measure.getSegment(0f, end - length, trace, true)
            drawPath(trace, accent.copy(alpha = 0.09f), style = Stroke(glow, cap = StrokeCap.Round))
            drawPath(trace, accent.copy(alpha = 0.22f), style = Stroke(soft, cap = StrokeCap.Round))
            drawPath(trace, accent.copy(alpha = 0.86f), style = Stroke(line * 1.8f, cap = StrokeCap.Round))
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
