package com.example.mpfor200

import android.content.Context
import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mpfor200.tools.SettingsManager
import com.example.mpfor200.screens.ai.GuidedVisit
import com.example.mpfor200.screens.ai.AppShortcut
import com.example.mpfor200.screens.ai.AppSettingKind
import com.example.mpfor200.screens.ai.AppSettingTarget
import com.example.mpfor200.agent.appintent.LocalThemeSettingsPort
import com.example.mpfor200.agent.appintent.ThemeExecutionResult
import com.example.mpfor200.agent.appintent.ThemeMode
import com.example.mpfor200.agent.appintent.ThemePortReadback
import com.example.mpfor200.agent.session.AgentTimelineEvent
import com.example.mpfor200.ui.effects.AgentActionVisualBoundary
import com.example.mpfor200.ui.effects.AgentFocusTapOverlay
import com.example.mpfor200.ui.effects.AgentRimNotice
import com.example.mpfor200.ui.effects.AgentNavigationRim
import com.example.mpfor200.ui.effects.AgentTopStatusPill
import com.example.mpfor200.ui.effects.visualEffectsForeground
import com.example.mpfor200.ui.effects.visualMotionAllowed
import kotlinx.coroutines.delay
import com.example.mpfor200.ui.effects.AgentActionVisualOverlay
import com.example.mpfor200.ui.effects.AgentActionVisualRun
import com.example.mpfor200.ui.effects.AgentStagedVisualTicket
import com.example.mpfor200.ui.effects.AgentVisualStep
import com.example.mpfor200.ui.effects.AgentVisualStepOutcome
import com.example.mpfor200.ui.effects.AgentVisualTarget
import com.example.mpfor200.ui.effects.agentVisualAnchor
import com.example.mpfor200.ui.effects.rememberAgentStagedVisualHost
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import kotlinx.coroutines.withTimeoutOrNull
import com.example.mpfor200.ui.glass.AmbientStyle
import com.example.mpfor200.ui.glass.DynamicAmbientBackground
import com.example.mpfor200.ui.glass.LiquidGlassSelectPopup
import com.example.mpfor200.ui.glass.LiquidGlassSelectTrigger
import com.example.mpfor200.ui.glass.LiquidGlassSwitch
import com.example.mpfor200.ui.glass.LiquidSelectOption
import com.example.mpfor200.ui.glass.LiquidSlideConfirmDialog
import com.example.mpfor200.ui.haptics.AppHaptics
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.NegativeSpaceTheme
import com.example.mpfor200.ui.theme.ThemeRuntime
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

private val SBg: Color @Composable get() = AppColor.background
private val SSurface: Color @Composable get() = AppColor.backgroundElevated
private val SBorder: Color @Composable get() = AppColor.stroke
private val SMuted: Color @Composable get() = AppColor.textMuted
private val SLight: Color @Composable get() = AppColor.textSecondary
private val SWhite: Color @Composable get() = AppColor.textPrimary
private val SAccent: Color @Composable get() = AppColor.accent

class SettingsActivity : com.example.mpfor200.ui.transition.TransitionActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SettingsManager.init(this)
        enableEdgeToEdge()
        setContent {
            NegativeSpaceTheme {
                SettingsContent(onBack = { finish() })
            }
        }
    }
}

@Composable
internal fun SettingsContent(onBack: () -> Unit, visit: GuidedVisit? = null) {
    var loaded by remember(visit) { mutableStateOf(visit != null) }
    val ctx = LocalContext.current
    val view = LocalView.current
    val guideUi = visit?.themeTarget
    val guidedHost = if (guideUi != null) rememberAgentStagedVisualHost(guideUi.owner) else null
    var guidedCancelled by remember(visit) { mutableStateOf(false) }
    var guidedFinished by remember(visit) { mutableStateOf(false) }
    var guidedVisualTick by remember(visit) { mutableStateOf(Any()) }
    var guidedStatusText by remember(visit) { mutableStateOf("") }
    var locatedSetting by remember(visit) { mutableStateOf<AppSettingTarget?>(null) }
    var locatingSetting by remember(visit) { mutableStateOf(false) }
    var settingActionFocused by remember(visit) { mutableStateOf<AppSettingTarget?>(null) }
    var settingActionDone by remember(visit) { mutableStateOf(false) }
    var locatedThemeMenu by remember(visit) { mutableStateOf(false) }
    var locatingThemeMenu by remember(visit) { mutableStateOf(false) }
    var themeMenuSettled by remember(visit) { mutableStateOf(false) }
    val settingRowCoords = remember(visit) { mutableStateMapOf<AppSettingTarget, LayoutCoordinates>() }
    val settingControlCoords = remember(visit) { mutableStateMapOf<AppSettingTarget, LayoutCoordinates>() }
    var themeRowCoords by remember(visit) { mutableStateOf<LayoutCoordinates?>(null) }
    var themeTriggerCoords by remember(visit) { mutableStateOf<LayoutCoordinates?>(null) }
    var guidedMenuCoords by remember(visit) { mutableStateOf<LayoutCoordinates?>(null) }
    var guidedOptionCoords by remember(visit) { mutableStateOf<LayoutCoordinates?>(null) }
    var guidedOptionReady by remember(visit) { mutableStateOf(false) }
    fun stopGuided() {
        visit?.interrupt()
        if (guideUi != null && !guidedCancelled && !guidedFinished) {
            guidedCancelled = true
            guideUi.cancel()
            guidedHost?.clear(guideUi.owner)
        }
    }
    if (guideUi != null) DisposableEffect(guideUi) {
        onDispose { guideUi.cancel(); guidedHost?.clear(guideUi.owner) }
    }

    // 拍摄与出片核心偏好
    var cloudFilters by remember { mutableStateOf(SettingsManager.cloudCameraFilters) }
    var watermarkEnabled by remember { mutableStateOf(SettingsManager.watermarkEnabled) }
    var autoTagLocation by remember { mutableStateOf(SettingsManager.autoTagLocation) }
    var autoPublish by remember { mutableStateOf(SettingsManager.autoPublish) }

    // 弹窗状态
    var showThemePicker by remember { mutableStateOf(false) }
    var showClearCacheConfirm by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var rootCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var themeTriggerBounds by remember { mutableStateOf<Rect?>(null) }
    var themeSnapJolt by remember { mutableFloatStateOf(0f) }
    var themeMorphActive by remember { mutableStateOf(false) }
    val settingsBackdrop = rememberLayerBackdrop()
    val settingRequesters = remember { AppSettingTarget.entries.associateWith { BringIntoViewRequester() } }
    val themeTarget = remember { BringIntoViewRequester() }
    val settingActionUi = visit?.settingAction
    val activeSettingTarget: AppSettingTarget? = visit?.settingTarget
        ?: if (visit?.command?.watermark != null || visit?.command == AppShortcut.MarkMenu) AppSettingTarget.WATERMARK else null
    val targetingTheme = visit?.command?.theme != null || visit?.command == AppShortcut.ThemeMenu
    fun applySettingToggle(target: AppSettingTarget, value: Boolean) {
        when (target) {
            AppSettingTarget.CLOUD_FILTERS -> {
                cloudFilters = value
                SettingsManager.cloudCameraFilters = value
            }
            AppSettingTarget.WATERMARK -> {
                watermarkEnabled = value
                SettingsManager.watermarkEnabled = value
            }
            AppSettingTarget.AUTO_LOCATION -> {
                autoTagLocation = value
                SettingsManager.autoTagLocation = value
            }
            AppSettingTarget.AUTO_PUBLISH -> {
                autoPublish = value
                SettingsManager.autoPublish = value
            }
            else -> Unit
        }
    }
    fun setWatermark(value: Boolean) {
        stopGuided()
        applySettingToggle(AppSettingTarget.WATERMARK, value)
    }
    fun setTheme(value: String) {
        ThemeRuntime.set(value)
        showThemePicker = false
    }
    fun toggleThemePicker() {
        AppHaptics.lightTap(view)
        showThemePicker = !showThemePicker
    }
    val resumed = visualEffectsForeground()
    LaunchedEffect(visit,loaded,visit?.navigationSettled,visit?.interrupted,resumed) {
        if (visit == null || visit.stopped || guideUi != null || visit.interrupted ||
            !loaded || !resumed || !visit.navigationSettled) return@LaunchedEffect
        val motion = visualMotionAllowed(ctx, false)
        if (targetingTheme && !locatedThemeMenu) {
            // Ambiguous theme inquiry: step-by-step scroll and expand options, never modify value.
            locatingThemeMenu = true
            guidedStatusText = "正在定位「主题」入口…"
            try {
                val expandedReady = withTimeoutOrNull(3500) {
                    while (themeRowCoords?.isAttached != true) withFrameNanos { }
                    themeTarget.bringIntoView()
                    while (!guidedNodeVisible(rootCoords, themeRowCoords)) withFrameNanos { }
                    if (motion) delay(320L)
                    if (visit.stopped || visit.interrupted || !visit.navigationSettled) return@withTimeoutOrNull false
                    guidedStatusText = "正在展开主题选项卡…"
                    showThemePicker = true
                    while (!themeMenuSettled || guidedMenuCoords?.isAttached != true) withFrameNanos { }
                    !visit.stopped && !visit.interrupted && visit.navigationSettled
                } == true
                locatedThemeMenu = expandedReady
            } finally {
                locatingThemeMenu = false
                if (!locatedThemeMenu) guidedStatusText = ""
            }
            return@LaunchedEffect
        }
        val target = activeSettingTarget ?: return@LaunchedEffect
        val requester = settingRequesters.getValue(target)
        val explicitAction = settingActionUi?.takeIf {
            it.plan.target == target && it.plan.desiredToggle != null && target.kind == AppSettingKind.TOGGLE
        }
        if (explicitAction != null) {
            if (settingActionDone) return@LaunchedEffect
            val desired = requireNotNull(explicitAction.plan.desiredToggle)
            val verb = explicitAction.plan.actionVerb()
            locatingSetting = true
            guidedStatusText = "正在定位「${target.title}」…"
            var applied = false
            try {
                val located = withTimeoutOrNull(3500) {
                    while (settingRowCoords[target]?.isAttached != true) withFrameNanos { }
                    requester.bringIntoView()
                    while (!guidedNodeVisible(rootCoords, settingRowCoords[target])) withFrameNanos { }
                    !visit.stopped && !visit.interrupted && visit.navigationSettled
                } == true
                if (!located || visit.stopped || visit.interrupted) return@LaunchedEffect
                // Focus + ripple directly on the switch so user watches the agent operate it
                settingActionFocused = target
                guidedStatusText = "正在$verb「${target.title}」…"
                if (motion) delay(440L)
                if (visit.stopped || visit.interrupted || !visit.navigationSettled) return@LaunchedEffect
                applySettingToggle(target, desired)
                AppHaptics.confirm(view)
                val verified = target.readToggle() == desired
                settingActionFocused = null
                settingActionDone = true
                applied = true
                explicitAction.onApplied(verified)
                if (verified) {
                    guidedStatusText = "已$verb「${target.title}」，正在返回对话"
                    if (motion) delay(660L)
                    if (!visit.stopped && !visit.interrupted && explicitAction.canReturn() &&
                        guidedRootVisible(rootCoords) && view.isShown) {
                        visit.returning = true
                    }
                }
            } finally {
                settingActionFocused = null
                locatingSetting = false
                if (!applied) {
                    explicitAction.onCancelled()
                    guidedStatusText = ""
                }
            }
            return@LaunchedEffect
        }
        if (locatedSetting == target) return@LaunchedEffect
        // Location-only request: scroll & locate, never toggle or return to chat.
        locatingSetting = true
        guidedStatusText = "正在定位「${target.title}」…"
        try {
            val found = withTimeoutOrNull(3000) {
                while (settingRowCoords[target]?.isAttached != true) withFrameNanos { }
                requester.bringIntoView()
                while (!guidedNodeVisible(rootCoords, settingRowCoords[target])) withFrameNanos { }
                if (motion) delay(340L)
                !visit.stopped && !visit.interrupted && visit.navigationSettled
            } == true
            if (found) locatedSetting = target
        } finally {
            locatingSetting = false
            if (locatedSetting == null) guidedStatusText = ""
        }
    }

    val themeOptions = remember {
        listOf(
            LiquidSelectOption(ThemeRuntime.LIGHT, "浅色", Icons.Rounded.LightMode),
            LiquidSelectOption(ThemeRuntime.DARK, "深色", Icons.Rounded.DarkMode),
            LiquidSelectOption(ThemeRuntime.SYSTEM, "跟随系统", Icons.Rounded.BrightnessAuto)
        )
    }
    val currentThemeIcon = when (ThemeRuntime.mode) {
        ThemeRuntime.DARK -> Icons.Rounded.DarkMode
        ThemeRuntime.SYSTEM -> Icons.Rounded.BrightnessAuto
        else -> Icons.Rounded.LightMode
    }

    var cacheBytes by remember { mutableLongStateOf(0L) }
    var cacheClearing by remember { mutableStateOf(false) }
    val versionName = BuildConfig.VERSION_NAME

    LaunchedEffect(Unit) {
        loaded = true
        cacheBytes = withContext(Dispatchers.IO) { computeCacheSize(ctx) }
    }

    LaunchedEffect(cacheClearing) {
        if (cacheClearing) {
            val freed = withContext(Dispatchers.IO) { clearAppCache(ctx) }
            cacheBytes = withContext(Dispatchers.IO) { computeCacheSize(ctx) }
            cacheClearing = false
            Toast.makeText(
                ctx,
                "已清理 ${formatBytes(freed)}",
                Toast.LENGTH_SHORT
            ).show()
        }
    }


    // Only an explicitly minted theme visit can use these actual Settings controls.
    // The visible target admission is distinct from the departed assistant page.
    fun actualGuidedMount(): Boolean = loaded && visit?.navigationSettled == true &&
        visit?.stopped == false && !guidedCancelled && !guidedFinished &&
        view.isAttachedToWindow && view.isShown && view.windowVisibility == android.view.View.VISIBLE &&
        guidedRootVisible(rootCoords)
    fun actualGuidedCurrent(): Boolean = actualGuidedMount() && guideUi?.fence() != null
    fun rowVisible(): Boolean = guidedNodeVisible(rootCoords,themeRowCoords) &&
        guidedNodeVisible(rootCoords,themeTriggerCoords) && !themeMorphActive
    fun optionVisible(): Boolean = showThemePicker && guidedOptionReady &&
        guidedNodeVisible(rootCoords,guidedMenuCoords) && guidedNodeVisible(rootCoords,guidedOptionCoords)
    fun observeGuide(event: AgentTimelineEvent): Boolean =
        (guideUi?.record(event) == true).also { if (it) guidedVisualTick = Any() }

    LaunchedEffect(visit,loaded,guidedCancelled) {
        val ui = guideUi ?: return@LaunchedEffect
        val host = guidedHost ?: return@LaunchedEffect
        val exactVisit = visit ?: return@LaunchedEffect
        if (!loaded || guidedCancelled || guidedFinished || exactVisit.stopped) return@LaunchedEffect
        var finished = false
        var active: AgentStagedVisualTicket? = null
        suspend fun awaitActual(condition: () -> Boolean, admitted: Boolean): Boolean =
            withTimeoutOrNull(3000L) {
                while (!guidedCancelled && !exactVisit.stopped &&
                    (!admitted || actualGuidedCurrent())) {
                    if (condition()) return@withTimeoutOrNull true
                    withFrameNanos { }
                }
                false
            } == true
        suspend fun beginActual(step: AgentVisualStep,target: AgentVisualTarget?,
                                ready: () -> Boolean): AgentStagedVisualTicket? {
            if (!actualGuidedCurrent() || !ready()) return null
            val ticket = host.begin(ui.owner,ui.observation,target,step) ?: return null
            active = ticket
            if (!host.awaitVisible(ticket,ui.reducedMotion()) { actualGuidedCurrent() && ready() } ||
                !actualGuidedCurrent() || !ready() || !host.invoked(ticket) ||
                !host.isInvokedCurrent(ticket) || !actualGuidedCurrent() || !ready()) return null
            return ticket
        }
        fun completeActual(ticket:AgentStagedVisualTicket,outcome:AgentVisualStepOutcome) {
            host.complete(ticket,outcome)
            if (active === ticket) active = null
        }
        val targetModeLabel = when (ui.permit.action.target) {
            ThemeMode.DARK -> "深色模式"
            ThemeMode.LIGHT -> "浅色模式"
            ThemeMode.SYSTEM -> "跟随系统"
        }
        try {
            guidedStatusText = "正在打开外观设置…"
            // No synthetic delay or simulated input. Wait for the actual destination
            // transition/attachment and its measured settings row before real scrolling.
            if (!awaitActual({ actualGuidedMount() && themeRowCoords?.isAttached == true },false)) {
                android.util.Log.w("GuidedTheme", "mount wait timed out")
                return@LaunchedEffect
            }
            if (!ui.mount(exactVisit,::actualGuidedMount)) {
                android.util.Log.w("GuidedTheme", "ui.mount rejected")
                return@LaunchedEffect
            }
            guidedVisualTick = Any()
            // Wait until the overlay root is genuinely mounted & measured before starting the 650ms gate clock.
            if (!awaitActual({ host.hasRoot() },true)) {
                android.util.Log.w("GuidedTheme", "overlay root not ready")
                return@LaunchedEffect
            }
            guidedStatusText = "正在定位「主题」入口…"
            val scroll = beginActual(AgentVisualStep.THEME_SETTINGS_SCROLL,null) {
                themeRowCoords?.isAttached == true
            } ?: run {
                android.util.Log.w("GuidedTheme", "scroll stage failed")
                return@LaunchedEffect
            }
            if (!host.isInvokedCurrent(scroll) || !actualGuidedCurrent()) return@LaunchedEffect
            if (withTimeoutOrNull(3000L) { themeTarget.bringIntoView(); true } != true ||
                !awaitActual(::rowVisible,true) || !host.isInvokedCurrent(scroll))
                return@LaunchedEffect
            completeActual(scroll,AgentVisualStepOutcome.VERIFIED)
            if (!observeGuide(AgentTimelineEvent.THEME_ROW_LOCATED)) return@LaunchedEffect

            if (!awaitActual({ rowVisible() && host.hasAnchor(AgentVisualTarget.THEME_CONTROL, ui.observation) }, true)) {
                android.util.Log.w("GuidedTheme", "theme control anchor not ready")
                return@LaunchedEffect
            }
            guidedStatusText = "正在展开主题选项卡…"
            val control = beginActual(AgentVisualStep.THEME_CONTROL_OPEN,AgentVisualTarget.THEME_CONTROL) {
                rowVisible() && !showThemePicker
            } ?: run {
                android.util.Log.w("GuidedTheme", "control open stage failed")
                return@LaunchedEffect
            }
            if (!host.isInvokedCurrent(control) || !actualGuidedCurrent() || !rowVisible() ||
                showThemePicker) return@LaunchedEffect
            // Same actual handler as the visible trigger; never synthesize a touch event.
            toggleThemePicker()
            completeActual(control,AgentVisualStepOutcome.HANDOFF_REQUESTED)
            if (!awaitActual({ showThemePicker && guidedNodeVisible(rootCoords,guidedMenuCoords) },true) ||
                !observeGuide(AgentTimelineEvent.THEME_MENU_OPENED)) return@LaunchedEffect
            if (!awaitActual({ optionVisible() && host.hasAnchor(AgentVisualTarget.THEME_MODE_OPTION, ui.observation) },true) ||
                !observeGuide(AgentTimelineEvent.THEME_OPTION_READY)) return@LaunchedEffect

            guidedStatusText = "正在选择「$targetModeLabel」…"
            val option = beginActual(AgentVisualStep.THEME_MODE_SELECT,AgentVisualTarget.THEME_MODE_OPTION,::optionVisible)
                ?: run {
                    android.util.Log.w("GuidedTheme", "option select stage failed")
                    return@LaunchedEffect
                }
            // This exact drawn option may dismiss as a result of the actual setter.
            // Before physical change require the visible option; afterwards only the
            // fresh visit/authority and actual preference/runtime readback settle it.
            val port = object: LocalThemeSettingsPort {
                override fun read() = ThemePortReadback(ThemeMode.exact(ThemeRuntime.mode),
                    ThemeMode.exact(SettingsManager.themeMode))
                override fun set(mode:ThemeMode) {
                    check(android.os.Looper.myLooper() == android.os.Looper.getMainLooper())
                    setTheme(mode.id)
                }
            }
            val result = ui.executor.executeGuided(ui.permit,{
                if (actualGuidedCurrent() && (ui.permit.setterStarted ||
                        (optionVisible() && host.isInvokedCurrent(option)))) ui.fence() else null
            },port) {
                if (!actualGuidedCurrent() || !optionVisible() || !host.isInvokedCurrent(option)) false
                else observeGuide(AgentTimelineEvent.LOCAL_ACTION_STARTED) &&
                    actualGuidedCurrent() && optionVisible() && host.isInvokedCurrent(option)
            }
            val outcome = when(result) {
                is ThemeExecutionResult.Applied -> AgentVisualStepOutcome.VERIFIED
                is ThemeExecutionResult.AlreadySet -> AgentVisualStepOutcome.ALREADY_SET
                is ThemeExecutionResult.NotApplied -> AgentVisualStepOutcome.NOT_APPLIED
                ThemeExecutionResult.Unknown -> AgentVisualStepOutcome.UNKNOWN
            }
            completeActual(option,outcome)
            val verified = ui.finish(result)
            finished = true
            guidedFinished = true
            if (verified) {
                showThemePicker = false
                guidedStatusText = "已切换到$targetModeLabel，正在返回对话"
                // Leave the applied appearance visible while the real selector folds.
                // Taking over, leaving the app or changing identity cancels only the return.
                if (!ui.reducedMotion()) delay(640L)
                if (!exactVisit.stopped && !exactVisit.interrupted && ui.canReturn() &&
                    guidedRootVisible(rootCoords) && view.isShown) exactVisit.returning = true
            }
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (e: Exception) {
            android.util.Log.w("GuidedTheme", "guided theme exception", e)
            // A real failure stays in the visible Settings page for manual control.
        } finally {
            active?.let(host::cancel)
            if (!finished) {
                ui.cancel()
                guidedCancelled = true
                guidedStatusText = ""
            }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .then(if (visit != null && visit.navigationSettled && !visit.interrupted &&
                (guideUi != null || activeSettingTarget != null || targetingTheme)) Modifier.pointerInput(visit) {
                // Observe real manual contact without consuming it. The normal controls
                // still receive their original gesture/selection.
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false,pass = PointerEventPass.Initial)
                    stopGuided()
                }
            } else Modifier)
            .onGloballyPositioned { rootCoords = it }
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .layerBackdrop(settingsBackdrop)
        ) {
            DynamicAmbientBackground(
                style = AmbientStyle.Page,
                modifier = Modifier.fillMaxSize()
            )
            AnimatedVisibility(visible = loaded, enter = fadeIn(), exit = fadeOut()) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp)
                        .padding(bottom = 32.dp)
                ) {
                // 顶部栏
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            stopGuided()
                            AppHaptics.lightTap(view)
                            onBack()
                        },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "返回",
                            tint = SWhite,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "设置",
                        fontSize = 20.sp,
                        color = SWhite,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Spacer(Modifier.height(16.dp))

                // ===================== 外观 =====================
                SectionTitle("外观", Icons.Rounded.Palette)
                SectionCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (guideUi != null || targetingTheme) Modifier.bringIntoViewRequester(themeTarget)
                                .onGloballyPositioned { themeRowCoords = it } else Modifier)
                            .background(if (targetingTheme) AppColor.accentSoft else Color.Transparent)
                            .clickable(remember { MutableInteractionSource() }, null) {
                                stopGuided()
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                showThemePicker = !showThemePicker
                            }
                            .padding(horizontal = 18.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("主题", fontSize = 15.sp, color = SWhite, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.height(2.dp))
                            Text("切换界面浅色、深色或跟随系统", fontSize = 12.sp, color = SMuted)
                        }
                        LiquidGlassSelectTrigger(
                            label = ThemeRuntime.label(),
                            leadingIcon = currentThemeIcon,
                            expanded = showThemePicker,
                            snapJolt = themeSnapJolt,
                            morphActive = themeMorphActive,
                            onClick = {
                                stopGuided()
                                toggleThemePicker()
                            },
                            modifier = if (guideUi != null && guidedHost != null &&
                                !guidedCancelled && !guidedFinished) Modifier.agentVisualAnchor(
                                guidedHost,AgentVisualTarget.THEME_CONTROL,guideUi.observation) else Modifier,
                            onPositioned = { coords ->
                                if (guideUi != null || targetingTheme) themeTriggerCoords = coords
                                val root = rootCoords
                                if (root != null && root.isAttached && coords.isAttached) {
                                    themeTriggerBounds = root.localBoundingBoxOf(coords, clipBounds = false)
                                }
                            }
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))

                // ===================== 拍摄与出片 =====================
                SectionTitle("拍摄与出片", Icons.Rounded.CameraAlt)
                SectionCard {
                    ToggleRow(
                        title = if (cloudFilters) "拍摄滤镜 · 云端处理" else "拍摄滤镜 · 本地处理",
                        subtitle = if (cloudFilters) "上传照片与提示词至即梦。成功后替换原片，分辨率可能降低，失败保留原片"
                            else "在手机上套用滤镜。开启后上传至即梦，成功后替换原片",
                        checked = cloudFilters,
                        modifier = Modifier.bringIntoViewRequester(settingRequesters.getValue(AppSettingTarget.CLOUD_FILTERS))
                            .onGloballyPositioned { if (activeSettingTarget == AppSettingTarget.CLOUD_FILTERS) settingRowCoords[AppSettingTarget.CLOUD_FILTERS] = it }
                            .background(if (activeSettingTarget == AppSettingTarget.CLOUD_FILTERS && visit?.interrupted == false) AppColor.accentSoft else Color.Transparent),
                        switchModifier = if (activeSettingTarget == AppSettingTarget.CLOUD_FILTERS) Modifier.onGloballyPositioned { settingControlCoords[AppSettingTarget.CLOUD_FILTERS] = it } else Modifier
                    ) {
                        stopGuided()
                        applySettingToggle(AppSettingTarget.CLOUD_FILTERS, it)
                    }
                    Divider()
                    ToggleRow(
                        title = "署名水印",
                        subtitle = "出片时在右下角压上「留白」与账号名，随图幅等比",
                        checked = watermarkEnabled,
                        modifier = Modifier.bringIntoViewRequester(settingRequesters.getValue(AppSettingTarget.WATERMARK))
                            .onGloballyPositioned { if (activeSettingTarget == AppSettingTarget.WATERMARK) settingRowCoords[AppSettingTarget.WATERMARK] = it }
                            .background(if (activeSettingTarget == AppSettingTarget.WATERMARK && visit?.interrupted == false) AppColor.accentSoft else Color.Transparent),
                        switchModifier = if (activeSettingTarget == AppSettingTarget.WATERMARK) Modifier.onGloballyPositioned { settingControlCoords[AppSettingTarget.WATERMARK] = it } else Modifier,
                        onChange = ::setWatermark
                    )
                    Divider()
                    ToggleRow(
                        title = "自动记录拍摄地点",
                        subtitle = "拍照时自动写入 GPS 位置信息，用于本地地图标记",
                        checked = autoTagLocation,
                        modifier = Modifier.bringIntoViewRequester(settingRequesters.getValue(AppSettingTarget.AUTO_LOCATION))
                            .onGloballyPositioned { if (activeSettingTarget == AppSettingTarget.AUTO_LOCATION) settingRowCoords[AppSettingTarget.AUTO_LOCATION] = it }
                            .background(if (activeSettingTarget == AppSettingTarget.AUTO_LOCATION && visit?.interrupted == false) AppColor.accentSoft else Color.Transparent),
                        switchModifier = if (activeSettingTarget == AppSettingTarget.AUTO_LOCATION) Modifier.onGloballyPositioned { settingControlCoords[AppSettingTarget.AUTO_LOCATION] = it } else Modifier
                    ) {
                        stopGuided()
                        applySettingToggle(AppSettingTarget.AUTO_LOCATION, it)
                    }
                    Divider()
                    ToggleRow(
                        title = "自动发布作品",
                        subtitle = "AI 拍摄处理完成后自动发布到社区",
                        checked = autoPublish,
                        modifier = Modifier.bringIntoViewRequester(settingRequesters.getValue(AppSettingTarget.AUTO_PUBLISH))
                            .onGloballyPositioned { if (activeSettingTarget == AppSettingTarget.AUTO_PUBLISH) settingRowCoords[AppSettingTarget.AUTO_PUBLISH] = it }
                            .background(if (activeSettingTarget == AppSettingTarget.AUTO_PUBLISH && visit?.interrupted == false) AppColor.accentSoft else Color.Transparent),
                        switchModifier = if (activeSettingTarget == AppSettingTarget.AUTO_PUBLISH) Modifier.onGloballyPositioned { settingControlCoords[AppSettingTarget.AUTO_PUBLISH] = it } else Modifier
                    ) {
                        stopGuided()
                        applySettingToggle(AppSettingTarget.AUTO_PUBLISH, it)
                    }
                }
                Spacer(Modifier.height(10.dp))

                // ===================== 通用 =====================
                SectionTitle("通用", Icons.Rounded.Settings)
                SectionCard {
                    ActionRow(
                        title = "清除图片缓存",
                        subtitle = if (cacheClearing) "正在清理…" else "当前占用 ${formatBytes(cacheBytes)}",
                        modifier = Modifier.bringIntoViewRequester(settingRequesters.getValue(AppSettingTarget.CLEAR_CACHE))
                            .onGloballyPositioned { if (activeSettingTarget == AppSettingTarget.CLEAR_CACHE) settingRowCoords[AppSettingTarget.CLEAR_CACHE] = it }
                            .background(if (activeSettingTarget == AppSettingTarget.CLEAR_CACHE && visit?.interrupted == false) AppColor.accentSoft else Color.Transparent)
                    ) {
                        stopGuided()
                        if (!cacheClearing) {
                            if (cacheBytes <= 0L) {
                                Toast.makeText(ctx, "当前没有可清理的缓存", Toast.LENGTH_SHORT).show()
                            } else {
                                showClearCacheConfirm = true
                            }
                        }
                    }
                    Divider()
                    ActionRow(
                        title = "关于",
                        subtitle = if (com.example.mpfor200.tools.PerfTelemetry.simulateOffline) {
                            "版本 $versionName · 离线降级模拟已开启"
                        } else {
                            "版本 $versionName · 毕业设计"
                        },
                        modifier = Modifier.bringIntoViewRequester(settingRequesters.getValue(AppSettingTarget.ABOUT))
                            .onGloballyPositioned { if (activeSettingTarget == AppSettingTarget.ABOUT) settingRowCoords[AppSettingTarget.ABOUT] = it }
                            .background(if (activeSettingTarget == AppSettingTarget.ABOUT && visit?.interrupted == false) AppColor.accentSoft else Color.Transparent)
                    ) {
                        stopGuided()
                        showAboutDialog = true
                    }
                }
            }
            }
        }

        LiquidGlassSelectPopup(
            expanded = showThemePicker,
            anchorBounds = themeTriggerBounds,
            backdrop = settingsBackdrop,
            options = themeOptions,
            selectedValue = ThemeRuntime.mode,
            selectedLabel = ThemeRuntime.label(),
            selectedIcon = currentThemeIcon,
            onSelect = { value -> stopGuided(); setTheme(value) },
            onToggleTrigger = {
                stopGuided()
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                showThemePicker = !showThemePicker
            },
            onDismiss = { stopGuided(); showThemePicker = false },
            onMorphActiveChange = { themeMorphActive = it },
            onSnapJoltChange = { themeSnapJolt = it },
            guidedOptionValue = guideUi?.permit?.action?.target?.id,
            guidedOptionModifier = if (guideUi != null && guidedHost != null &&
                !guidedCancelled && !guidedFinished) Modifier.agentVisualAnchor(
                guidedHost,AgentVisualTarget.THEME_MODE_OPTION,guideUi.observation) else Modifier,
            onGuidedMenuPositioned = if ((guideUi != null || targetingTheme) && !guidedCancelled && !guidedFinished) ({ coords ->
                guidedMenuCoords = coords
            }) else null,
            onGuidedOptionPositioned = if (guideUi != null && !guidedCancelled && !guidedFinished) ({ coords,ready ->
                guidedOptionCoords = coords
                guidedOptionReady = ready
            }) else null,
            onMenuSettledChange = if (targetingTheme && guideUi == null) ({ settled ->
                themeMenuSettled = settled
            }) else null
        )

        if (showClearCacheConfirm) {
            LiquidSlideConfirmDialog(
                title = "清除图片缓存",
                message = "将清理本机约 ${formatBytes(cacheBytes)} 的图片与临时缓存，不会影响已发布作品。",
                slideLabel = "滑动清理缓存",
                icon = Icons.Rounded.CleaningServices,
                accentColor = AppColor.accent,
                onConfirm = {
                    showClearCacheConfirm = false
                    if (!cacheClearing) cacheClearing = true
                },
                onDismiss = { showClearCacheConfirm = false }
            )
        }

        var showDiagnosticsDialog by remember { mutableStateOf(false) }

        if (showAboutDialog) {
            AboutDialog(
                versionName = versionName,
                onDismiss = { showAboutDialog = false },
                onOpenDiagnostics = {
                    showAboutDialog = false
                    showDiagnosticsDialog = true
                }
            )
        }

        if (showDiagnosticsDialog) {
            DiagnosticsDialog(onDismiss = { showDiagnosticsDialog = false })
        }
        if (visit != null && !visit.stopped && !visit.interrupted && resumed) {
            val activeLocating = locatingSetting || locatingThemeMenu ||
                (guidedFinished && guideUi?.canReturn() == true) ||
                (settingActionDone && settingActionUi?.canReturn() == true)
            AgentNavigationRim(activeLocating, Modifier.matchParentSize())
            if (settingActionFocused != null) {
                val focusTarget = settingActionFocused!!
                val focusRect = guidedTargetRect(rootCoords, settingControlCoords[focusTarget] ?: settingRowCoords[focusTarget])
                AgentFocusTapOverlay(
                    targetRect = focusRect,
                    cornerRadius = if (settingControlCoords[focusTarget] != null) 20.dp else 16.dp,
                    modifier = Modifier.matchParentSize()
                )
            }
            if (activeLocating && guidedStatusText.isNotBlank()) {
                AgentTopStatusPill(
                    message = guidedStatusText,
                    ready = guidedFinished || settingActionDone,
                    modifier = Modifier.align(Alignment.TopCenter)
                )
            }
            val foundSetting = locatedSetting
            if (foundSetting != null && settingActionUi == null) {
                val controlCoords = settingControlCoords[foundSetting]
                val targetRect = guidedTargetRect(rootCoords, controlCoords ?: settingRowCoords[foundSetting])
                AgentRimNotice(
                    owner = visit,
                    message = foundSetting.locateHint,
                    bottom = 28.dp,
                    modifier = Modifier.matchParentSize(),
                    targetRect = targetRect,
                    targetCornerRadius = if (controlCoords != null) 20.dp else 16.dp,
                    persistUntilDismissed = true
                )
            } else if (locatedThemeMenu && targetingTheme && guideUi == null) {
                val targetRect = guidedTargetRect(rootCoords, guidedMenuCoords ?: themeTriggerCoords)
                AgentRimNotice(
                    owner = visit,
                    message = "已展开「主题」选项，请选择你想要的外观",
                    bottom = 28.dp,
                    modifier = Modifier.matchParentSize(),
                    targetRect = targetRect,
                    targetCornerRadius = 20.dp,
                    persistUntilDismissed = true
                )
            }
        }
        if (guideUi != null && guidedHost != null && !guidedCancelled && !guidedFinished) {
            // Stage receipts wake the actual mounted target visual, not a historical
            // or source-page approximation of the operation.
            @Suppress("UNUSED_VARIABLE") val revision = guidedVisualTick
            val run = remember(guideUi) { AgentActionVisualRun.guidedTheme(
                guideUi.surface,guideUi.token,guideUi.observation) }
            val current = actualGuidedCurrent()
            val live = if (current) guideUi.liveEntry() else null
            val visual = AgentActionVisualBoundary.current(run,guideUi.surface,guideUi.token,current,live)
            // Only the same actual guided operation keeps the decorative rim between
            // true step tickets; no missing-ticket path can acknowledge an action.
            AgentActionVisualOverlay(visual,reducedMotion=guideUi.reducedMotion(),
                modifier=Modifier.matchParentSize(),stagedHost=guidedHost,
                continuityRef=guideUi.observation,
                continuityVisible=visual != null && actualGuidedCurrent())
            if (visual != null && guidedStatusText.isNotBlank()) {
                AgentTopStatusPill(
                    message = guidedStatusText,
                    ready = false,
                    modifier = Modifier.align(Alignment.TopCenter)
                )
            }
        }
    }
}

private fun guidedTargetRect(root: LayoutCoordinates?, target: LayoutCoordinates?): Rect? = try {
    if (root == null || target == null || !root.isAttached || !target.isAttached ||
        target.size.width <= 0 || target.size.height <= 0) null
    else root.localBoundingBoxOf(target, clipBounds = false).takeIf { r ->
        r.left.isFinite() && r.top.isFinite() && r.right.isFinite() && r.bottom.isFinite() &&
            r.width > 0f && r.height > 0f
    }
} catch (_: Exception) { null }

/** Real measured destination and exact child clipping. No visual rectangle is input authority. */
private fun guidedRootVisible(root: LayoutCoordinates?): Boolean = try {
    if (root == null || !root.isAttached || root.size.width <= 0 || root.size.height <= 0) false
    else root.boundsInWindow().let { r ->
        r.width.isFinite() && r.height.isFinite() &&
            r.width >= root.size.width * 0.5f && r.height >= root.size.height * 0.5f
    }
} catch (_:Exception) { false }

private fun guidedNodeVisible(root: LayoutCoordinates?,node: LayoutCoordinates?): Boolean = try {
    if (!guidedRootVisible(root) || root == null || node == null || !node.isAttached ||
        node.size.width <= 0 || node.size.height <= 0) false
    else {
        val full=root.localBoundingBoxOf(node,clipBounds=false)
        val clip=root.localBoundingBoxOf(node,clipBounds=true)
        val window=node.boundsInWindow()
        full.left.isFinite() && full.top.isFinite() && full.right.isFinite() && full.bottom.isFinite() &&
            full.width > 0f && full.height > 0f &&
            full.left >= -4f && full.top >= -4f &&
            full.right <= root.size.width + 4f && full.bottom <= root.size.height + 4f &&
            clip.width + 2f >= full.width * 0.85f && clip.height + 2f >= full.height * 0.85f &&
            window.width > 0f && window.height > 0f
    }
} catch (_:Exception) { false }

// ===================== 组件 =====================

@Composable
private fun SectionTitle(title: String, icon: ImageVector) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(vertical = 10.dp, horizontal = 4.dp)
    ) {
        Icon(icon, null, tint = SAccent.copy(alpha = 0.8f), modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            text = title,
            fontSize = 13.sp,
            color = SLight,
            fontWeight = FontWeight.Medium,
            letterSpacing = 1.sp
        )
    }
}

@Composable
private fun SectionCard(content: @Composable ColumnScope.() -> Unit) {
    val cardBg = SSurface.copy(alpha = if (AppColor.isDark) 0.70f else 0.76f)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(cardBg)
            .border(0.6.dp, SBorder, RoundedCornerShape(16.dp))
    ) {
        content()
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    modifier: Modifier = Modifier,
    switchModifier: Modifier = Modifier,
    onChange: (Boolean) -> Unit
) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, fontSize = 15.sp, color = SWhite, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(3.dp))
            Text(subtitle, fontSize = 12.sp, color = SMuted, lineHeight = 16.sp)
        }
        Box(switchModifier) {
            LiquidGlassSwitch(
                checked = checked,
                onCheckedChange = onChange,
                surfaceColor = SSurface,
                accessibilityLabel = title
            )
        }
    }
}

@Composable
private fun ActionRow(title: String, subtitle: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val view = LocalView.current
    Row(
        modifier
            .fillMaxWidth()
            .clickable(remember { MutableInteractionSource() }, null) {
                AppHaptics.tap(view)
                onClick()
            }
            .padding(horizontal = 18.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, color = SWhite, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(3.dp))
            Text(subtitle, fontSize = 12.sp, color = SMuted)
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = SMuted, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun Divider() {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp)
            .height(0.5.dp)
            .background(SBorder)
    )
}

@Composable
private fun AboutDialog(
    versionName: String,
    onDismiss: () -> Unit,
    onOpenDiagnostics: () -> Unit
) {
    val ctx = LocalContext.current
    val view = LocalView.current
    var tapCount by remember { mutableIntStateOf(0) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AppColor.backgroundElevated,
        title = { Text("关于", color = SWhite, fontSize = 17.sp) },
        text = {
            Column {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            tapCount++
                            if (tapCount >= 5) {
                                tapCount = 0
                                AppHaptics.confirm(view)
                                onOpenDiagnostics()
                            } else if (tapCount >= 3) {
                                AppHaptics.lightTap(view)
                                Toast.makeText(
                                    ctx,
                                    "再点击 ${5 - tapCount} 次打开实验评测诊断面板",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                ) {
                    Text("留白 NEGATIVE SPACE", fontSize = 20.sp, color = SWhite, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(6.dp))
                    Text("版本 $versionName", fontSize = 13.sp, color = SMuted)
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    "基于数字图像智能处理与智能Agent的移动端应用设计与实现",
                    fontSize = 13.sp,
                    color = SLight.copy(alpha = 0.78f),
                    lineHeight = 20.sp
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    "核心能力：智能图像增强 · 构图优化 · AI 文案匹配 · 地图标记",
                    fontSize = 12.sp,
                    color = SMuted,
                    lineHeight = 18.sp
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("确定", color = SAccent) }
        }
    )
}

@Composable
private fun DiagnosticsDialog(onDismiss: () -> Unit) {
    val view = LocalView.current
    var refreshTick by remember { mutableIntStateOf(0) }
    val editorStats = remember(refreshTick) { com.example.mpfor200.tools.PerfTelemetry.editorStats() }
    val agentTrace = remember(refreshTick) { com.example.mpfor200.tools.PerfTelemetry.lastAgentRun() }
    val offline = com.example.mpfor200.tools.PerfTelemetry.simulateOffline

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AppColor.backgroundElevated,
        title = {
            Text(
                "实验评测与离线降级诊断",
                color = SWhite,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 1. 离线降级模拟开关
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("模拟断网 / 离线降级", color = SWhite, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text(
                            if (offline) "已拦截所有云端请求，当前走端侧规则兜底" else "关闭状态，正常请求云端模型与后端",
                            color = if (offline) SAccent else SMuted,
                            fontSize = 11.5.sp
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    LiquidGlassSwitch(
                        checked = offline,
                        onCheckedChange = { enabled ->
                            com.example.mpfor200.tools.PerfTelemetry.simulateOffline = enabled
                            AppHaptics.detent(view)
                        },
                        accessibilityLabel = "模拟断网 / 离线降级"
                    )
                }

                Divider()

                // 2. 编辑器实时渲染耗时
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "编辑器预览耗时（近 ${editorStats.count} 帧）",
                        color = SWhite,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f)
                    )
                    if (editorStats.count > 0) {
                        Text(
                            "清空",
                            color = SAccent,
                            fontSize = 12.sp,
                            modifier = Modifier.clickable {
                                com.example.mpfor200.tools.PerfTelemetry.clearEditorStats()
                                refreshTick++
                            }
                        )
                    }
                }
                if (editorStats.count == 0) {
                    Text(
                        "暂无采样：在「专业精修」中拖动任意参数滑杆即可记录实测帧延迟。",
                        color = SMuted,
                        fontSize = 12.sp
                    )
                } else {
                    Text(
                        text = String.format(
                            Locale.US,
                            "最近 %.1f ms · 均值 %.1f ms\np50 %.1f ms · p95 %.1f ms · p99 %.1f ms",
                            editorStats.lastMs,
                            editorStats.avgMs,
                            editorStats.p50Ms,
                            editorStats.p95Ms,
                            editorStats.p99Ms
                        ),
                        color = SLight,
                        fontSize = 12.5.sp,
                        lineHeight = 19.sp
                    )
                }

                Divider()

                // 3. 最近一次 Agent 轨迹
                Text(
                    "最近一次 Agent 流水线轨迹",
                    color = SWhite,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium
                )
                if (agentTrace == null) {
                    Text(
                        "本次启动尚未运行端侧 Agent 流水线（可在相机开启「AI」拍照触发）。",
                        color = SMuted,
                        fontSize = 12.sp
                    )
                } else {
                    Text(
                        text = "规划器：${agentTrace.plannerSource} · 总耗时 ${agentTrace.totalMs} ms · " +
                            "质量分 ${agentTrace.qualityBefore} → ${agentTrace.qualityAfter}" +
                            if (agentTrace.reflected) " · 已触发反思自修正" else "",
                        color = SAccent,
                        fontSize = 12.sp,
                        lineHeight = 18.sp
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        agentTrace.steps.forEach { step ->
                            Row(Modifier.fillMaxWidth()) {
                                Text(
                                    text = "${step.title} (${step.status})",
                                    color = SLight,
                                    fontSize = 11.5.sp,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "${step.durationMs} ms",
                                    color = SMuted,
                                    fontSize = 11.5.sp
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭", color = SAccent) }
        }
    )
}

// ==================== 缓存统计与清理 ====================

private fun computeCacheSize(ctx: Context): Long {
    return try {
        ctx.cacheDir.walkTopDown()
            .filter { it.isFile }
            .sumOf { it.length() }
    } catch (_: Exception) {
        0L
    }
}

private fun clearAppCache(ctx: Context): Long {
    val before = computeCacheSize(ctx)
    return try {
        ctx.cacheDir.listFiles()?.forEach { file ->
            runCatching { file.deleteRecursively() }
        }
        before
    } catch (_: Exception) {
        0L
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes <= 0 -> "0 B"
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    bytes < 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f MB", bytes / 1024.0 / 1024.0)
    else -> String.format(Locale.US, "%.2f GB", bytes / 1024.0 / 1024.0 / 1024.0)
}
