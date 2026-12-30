package com.example.mpfor200.screens.ai

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mpfor200.SettingsContent
import com.example.mpfor200.agent.appintent.GuidedThemeTarget
import com.example.mpfor200.agent.appintent.GuidedThemeTargetFence
import com.example.mpfor200.agent.appintent.ThemeActionExecutor
import com.example.mpfor200.agent.appintent.ThemeExecutionResult
import com.example.mpfor200.agent.appintent.ThemeMode
import com.example.mpfor200.agent.session.AgentConversationToken
import com.example.mpfor200.agent.session.AgentTimelineEvent
import com.example.mpfor200.agent.session.AgentToolObservation
import com.example.mpfor200.agent.session.AgentVisibleTimelineEntry
import com.example.mpfor200.agent.session.MainAgentRuntimeBridge
import com.example.mpfor200.screens.LocalFeed
import com.example.mpfor200.ui.effects.AgentNavigationRim
import com.example.mpfor200.ui.theme.AppColor
import com.kyant.backdrop.backdrops.rememberLayerBackdrop

/** Only an explicit current locally planned theme may carry this independent
 * one-shot target bridge. No model, historical card, photo or old source lease can
 * invoke it; ordinary Guide visits remain manual. */
internal class GuidedThemeVisitUi(
    val permit: GuidedThemeTarget,
    val observation: AgentToolObservation,
    val surface: MainAgentRuntimeBridge.ForegroundSurface,
    val token: AgentConversationToken,
    val executor: ThemeActionExecutor,
    val reducedMotion: () -> Boolean,
    val mount: (GuidedVisit, () -> Boolean) -> Boolean,
    val fence: () -> GuidedThemeTargetFence?,
    val record: (AgentTimelineEvent) -> Boolean,
    val liveEntry: () -> AgentVisibleTimelineEntry?,
    val finish: (ThemeExecutionResult) -> Boolean,
    val canReturn: () -> Boolean,
    val cancel: () -> Unit
) {
    val owner: Any get() = permit.targetOwner
    override fun toString() = "GuidedThemeVisitUi(redacted)"
}

internal fun themeReturnVerified(event: AgentTimelineEvent, target: ThemeMode): Boolean = when (target) {
    ThemeMode.DARK -> event == AgentTimelineEvent.THEME_DARK_APPLIED || event == AgentTimelineEvent.THEME_DARK_ALREADY_SET
    ThemeMode.LIGHT -> event == AgentTimelineEvent.THEME_LIGHT_APPLIED || event == AgentTimelineEvent.THEME_LIGHT_ALREADY_SET
    ThemeMode.SYSTEM -> event == AgentTimelineEvent.THEME_SYSTEM_APPLIED || event == AgentTimelineEvent.THEME_SYSTEM_ALREADY_SET
}

internal class GuidedVisit(
    val command: AppShortcut,
    val themeTarget: GuidedThemeVisitUi? = null,
    val settingTarget: AppSettingTarget? = null,
    val settingAction: GuidedSettingVisitUi? = null
) {
    var stopped by mutableStateOf(false)
    var returning by mutableStateOf(false)
    var interrupted by mutableStateOf(false)
    fun interrupt() {
        interrupted = true
        returning = false
        themeTarget?.cancel?.invoke()
        settingAction?.onCancelled?.invoke()
    }
    var navigationSettled by mutableStateOf(false)
        internal set
}
internal class GuideSession {
    var visit by mutableStateOf<GuidedVisit?>(null)
        private set
    fun open(command: AppShortcut) { stop(); visit = GuidedVisit(command) }

    /** Open Settings focused on a specific AppSettingTarget (locate-only if [action] is null,
     * or explicitly confirmed step-by-step toggle + auto-return when [action] is provided). */
    fun openSetting(target: AppSettingTarget, action: GuidedSettingVisitUi? = null) {
        stop()
        visit = GuidedVisit(AppShortcut.Settings, settingTarget = target, settingAction = action)
    }

    /** Explicit source action already passed its actual frame and fresh local guard.
     * Bind the new actual visit only; the theme target still needs a real mount. */
    fun openTheme(command: AppShortcut, target: GuidedThemeVisitUi): Boolean {
        if (command.theme != target.permit.action.target.id) return false
        stop()
        val next = GuidedVisit(command,target)
        if (!target.permit.bindVisit(next)) return false
        visit = next
        return true
    }

    /** Manual target control or real lifecycle loss cancels work without navigating back. */
    fun cancelThemeTarget() { visit?.interrupt() }

    fun stop() {
        val old = visit
        old?.stopped = true
        old?.navigationSettled = false
        visit = null
        old?.themeTarget?.cancel?.invoke()
        old?.settingAction?.onCancelled?.invoke()
    }
}

@Composable
internal fun GuideHost(guide: GuideSession, onBack: () -> Unit) {
    val visit = guide.visit
    // The host stays mounted at null in the chat, so the first real destination
    // is a null -> visit transition instead of a fresh, already-target composition.
    // Keep the same Settings composition while it slides away. Only a verified
    // successful theme visit may return automatically, never a location-only guide.
    val transition = updateTransition(visit?.takeUnless { it.returning },label = "应用内跳转")
    val left = !transition.isRunning && transition.currentState == null
    LaunchedEffect(visit,visit?.returning,left) {
        if (visit != null && visit.returning && guide.visit === visit && left) {
            if (visit.themeTarget?.canReturn() == true || visit.settingAction?.canReturn() == true) onBack()
            else visit.returning = false
        }
    }
    var mountedVisit by remember { mutableStateOf<GuidedVisit?>(null) }
    var mountedCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    BackHandler(visit != null) { if (guide.visit === visit) onBack() }
    Box(Modifier.fillMaxSize()) {
        transition.AnimatedContent(
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                (fadeIn(tween(250)) + slideInHorizontally(tween(330)) { if (targetState == null) 0 else it / 3 })
                    .togetherWith(fadeOut(tween(275)) + slideOutHorizontally(tween(290)) { it / 4 })
            }
        ) { step ->
            // No retained outgoing Settings/Map controls can receive a stale action.
            if (step != null && guide.visit === step && !step.stopped) key(step) {
                DisposableEffect(step) {
                    onDispose {
                        if (mountedVisit === step) {
                            mountedVisit = null
                            mountedCoordinates = null
                        }
                    }
                }
                Box(Modifier.fillMaxSize().onGloballyPositioned { coordinates ->
                    if (guide.visit === step && !step.stopped) {
                        mountedVisit = step
                        mountedCoordinates = coordinates
                    }
                }) {
                    VisitDestination(step, onBack = { if (guide.visit === step && !step.stopped) onBack() })
                }
            }
        }
        val coordinates = mountedCoordinates
        val visible = if (coordinates?.isAttached == true)
            runCatching { coordinates.boundsInWindow() }.getOrNull()?.let { bounds ->
                bounds.width.isFinite() && bounds.height.isFinite() && bounds.width > 0f && bounds.height > 0f
            } == true else false
        val currentMounted = visit != null && mountedVisit === visit && !visit.stopped && visible
        val settled = currentMounted && !transition.isRunning && transition.currentState === visit
        SideEffect {
            if (visit != null && guide.visit === visit && !visit.stopped)
                visit.navigationSettled = settled
        }
        val transitioning = currentMounted && (transition.isRunning || transition.currentState !== transition.targetState)
        AgentNavigationRim(
            visible = transitioning,
            modifier = Modifier.matchParentSize()
        )
        if (transitioning && visit != null && !visit.interrupted) {
            val pillMessage = when {
                visit.returning -> "已切换完成，正在返回对话…"
                visit.command == AppShortcut.Map -> "正在打开本地地图…"
                else -> "正在打开设置…"
            }
            com.example.mpfor200.ui.effects.AgentTopStatusPill(
                message = pillMessage,
                ready = visit.returning,
                modifier = Modifier.align(Alignment.TopCenter)
            )
        }
    }
}

@Composable
private fun VisitDestination(visit: GuidedVisit, onBack: () -> Unit) {
    val colors = AppColor
    val map = visit.command == AppShortcut.Map
    Box(Modifier.fillMaxSize().background(colors.background).testTag("guidedDestination")) {
        if (map) {
            val backdrop = rememberLayerBackdrop()
            val context = LocalContext.current
            LocalFeed(backdrop = backdrop, autoLocate = false,
                onOpenCameraWithStyle = { index ->
                    context.startActivity(android.content.Intent(context,
                        com.example.mpfor200.screens.CameraActivity::class.java).putExtra("cameraStyleIndex", index))
                })
            Row(Modifier.align(Alignment.TopCenter).systemBarsPadding().padding(16.dp)
                .clip(RoundedCornerShape(28.dp)).background(colors.backgroundElevated).padding(start = 18.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("本地地图", color = colors.textPrimary, fontSize = 14.sp, modifier = Modifier.weight(1f, fill = false))
                TextButton(onClick = onBack) { Text("返回", color = colors.accent) }
            }
        } else {
            SettingsContent(onBack = onBack, visit = visit)
        }
    }
}
