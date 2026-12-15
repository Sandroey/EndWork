package com.example.mpfor200.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mpfor200.tools.CameraHardware
import com.example.mpfor200.ui.glass.LiquidGlassSurface
import com.example.mpfor200.ui.haptics.AppHaptics
import com.example.mpfor200.ui.theme.AppColor
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop

internal enum class CameraMode(val title: String) { PHOTO("拍照"), FRAME("构图"), PORTRAIT("人像") }
internal enum class CameraPanel(val title: String) {
    ZOOM("倍率"), FILTER("滤镜"), RESOLUTION("像素"), SHUTTER("快门"), ISO("ISO"), EV("曝光")
}

// 单独录制玻璃下的主题背景。连续刷新的 PreviewView 和构图层都不进入这张纹理。
@Composable
internal fun CameraLight(backdrop: LayerBackdrop) {
    val palette = AppColor
    Canvas(Modifier.fillMaxSize().layerBackdrop(backdrop)) {
        drawRect(palette.background)
        val wash = listOf(palette.accent.copy(alpha = if (palette.isDark) 0.16f else 0.115f), Color.Transparent)
        drawRect(Brush.radialGradient(wash, Offset(size.width * 0.14f, 0f), size.width * 0.92f))
        drawRect(Brush.radialGradient(wash, Offset(size.width * 0.88f, size.height * 0.9f), size.width * 0.95f))
    }
}

@Composable
private fun CameraGlass(
    backdrop: LayerBackdrop,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val palette = AppColor
    val tint by animateColorAsState(if (active) palette.accent.copy(alpha = 0.20f) else palette.navigationGlass,
        label = "cameraGlass")
    LiquidGlassSurface(
        backdrop = backdrop, modifier = modifier.shadow(5.dp, CircleShape, clip = false,
            ambientColor = Color.Black.copy(alpha = 0.15f), spotColor = Color.Black.copy(alpha = 0.16f)),
        shape = CircleShape, tint = tint, isDark = palette.isDark, onClick = onClick,
        blurRadius = 6.dp, lensRefraction = 5.dp, lensAmount = 10.dp, shadowElevation = 0.dp,
        content = content
    )
}

@Composable
internal fun CameraRoundButton(
    backdrop: LayerBackdrop, icon: ImageVector, label: String,
    modifier: Modifier = Modifier, active: Boolean = false, onClick: () -> Unit
) {
    CameraGlass(backdrop, modifier.size(50.dp), active, onClick) {
        Icon(icon, label, Modifier.align(Alignment.Center).size(23.dp),
            tint = if (active) AppColor.accent else AppColor.textPrimary)
    }
}

@Composable
internal fun CameraToolbar(
    backdrop: LayerBackdrop, panel: CameraPanel?, tier: Int, filter: String?, manual: Boolean,
    flash: Boolean, ai: Boolean, onFlash: () -> Unit, onAi: () -> Unit, onExpand: (CameraPanel) -> Unit
) {
    val view = LocalView.current
    Row(
        Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 12.dp).testTag("cameraTop"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween
    ) {
        CameraRoundButton(backdrop, if (flash) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
            if (flash) "关闭闪光灯" else "开启闪光灯", active = flash, onClick = onFlash)
        CameraGlass(backdrop, Modifier.padding(horizontal = 8.dp).weight(1f, fill = false)) {
            Row(Modifier.height(48.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                listOf(CameraPanel.RESOLUTION, CameraPanel.FILTER, CameraPanel.EV).forEach { item ->
                    val selected = item == panel
                    val changed = when (item) {
                        CameraPanel.RESOLUTION -> tier != 0
                        CameraPanel.FILTER -> filter != null
                        else -> manual
                    }
                    val fg = if (selected || changed) AppColor.accent else AppColor.textPrimary
                    Row(
                        Modifier.clip(CircleShape)
                            .background(if (selected) AppColor.accentSoft else Color.Transparent)
                            .clickable(role = Role.Button) { AppHaptics.lightTap(view); onExpand(item) }
                            .semantics {
                                contentDescription = item.title
                                stateDescription = if (selected) "已展开" else "已收起"
                            }
                            .height(42.dp).widthIn(min = 50.dp).padding(horizontal = 7.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center
                    ) {
                        when (item) {
                            CameraPanel.RESOLUTION -> {
                                Text(if (tier == 0) "标准" else "${tier}M", color = fg, fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp, maxLines = 1)
                                Icon(if (selected) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    null, Modifier.size(15.dp), tint = fg)
                            }
                            CameraPanel.FILTER -> if (filter == null) {
                                Canvas(Modifier.size(22.dp)) {
                                    val radius = size.minDimension * 0.255f
                                    val stroke = Stroke(width = 1.65.dp.toPx())
                                    drawCircle(fg, radius, Offset(size.width * 0.5f, size.height * 0.29f), style = stroke)
                                    drawCircle(fg, radius, Offset(size.width * 0.29f, size.height * 0.66f), style = stroke)
                                    drawCircle(fg, radius, Offset(size.width * 0.71f, size.height * 0.66f), style = stroke)
                                }
                            } else Text(filter, color = fg, fontSize = 13.sp, maxLines = 1)
                            else -> Icon(Icons.Rounded.Exposure, null, Modifier.size(22.dp), tint = fg)
                        }
                    }
                }
            }
        }
        CameraGlass(backdrop, Modifier.size(50.dp).semantics {
            contentDescription = "AI 一键处理"
            stateDescription = if (ai) "已开启" else "已关闭"
        }, ai, onAi) {
            Text("AI", Modifier.align(Alignment.Center), fontSize = 16.sp, fontWeight = FontWeight.Bold,
                color = if (ai) AppColor.accent else AppColor.textPrimary)
        }
    }
}

@Composable
private fun StripLabel(text: String, active: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val view = LocalView.current
    val tint by animateColorAsState(if (active) AppColor.accentSoft else Color.Transparent, label = "cameraChoice")
    Box(modifier.height(46.dp).clip(CircleShape)
        .selectable(active, role = Role.RadioButton) { AppHaptics.detent(view); onClick() }
        .padding(vertical = 4.dp).background(tint, CircleShape).padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, maxLines = 1, fontSize = 13.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            color = if (active) AppColor.accent else AppColor.textPrimary)
    }
}

@Composable
internal fun CameraQuickChoices(
    backdrop: LayerBackdrop, lenses: List<CameraHardware.Lens>, lensId: String, zoom: Float,
    mode: CameraMode, poseActive: Boolean, onLens: (String) -> Unit, onZoom: (Float) -> Unit,
    onMoreZoom: () -> Unit, onMode: (CameraMode) -> Unit, onPose: () -> Unit
) {
    Column(Modifier.fillMaxWidth().height(104.dp).padding(horizontal = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceEvenly) {
        CameraGlass(backdrop) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (lenses.size > 1) {
                    lenses.forEach { lens ->
                        StripLabel(lens.label, lensId == lens.id, Modifier.widthIn(min = 46.dp)) { onLens(lens.id) }
                    }
                    Box(Modifier.padding(horizontal = 4.dp).width(1.dp).height(16.dp).background(AppColor.strokeStrong))
                }
                val stops = listOf(1f, 2f, 5f)
                stops.forEach { value ->
                    StripLabel(formatZoom(value), value == zoom, Modifier.width(46.dp)) { onZoom(value) }
                }
                Row(Modifier.height(46.dp).widthIn(min = 42.dp).clip(CircleShape)
                    .clickable(onClick = onMoreZoom).padding(horizontal = 6.dp),
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    if (zoom !in stops) Text(formatZoom(zoom), fontSize = 13.sp, color = AppColor.accent,
                        fontWeight = FontWeight.Bold)
                    Icon(Icons.Rounded.ExpandMore, "更多倍率", Modifier.size(19.dp), tint = AppColor.textSecondary)
                }
            }
        }
        Row(Modifier.widthIn(max = 352.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            CameraGlass(backdrop, Modifier.weight(1f)) {
                CameraModeSelector(mode, onMode)
            }
            Spacer(Modifier.width(10.dp))
            CameraGlass(backdrop, Modifier.height(48.dp), poseActive, onPose) {
                Row(Modifier.align(Alignment.Center).padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    val tint = if (poseActive) AppColor.accent else AppColor.textPrimary
                    Icon(Icons.Rounded.AccessibilityNew, null, Modifier.size(18.dp), tint = tint)
                    Spacer(Modifier.width(4.dp))
                    Text("动作", fontSize = 14.sp, color = tint, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
private fun CameraModeSelector(mode: CameraMode, onMode: (CameraMode) -> Unit) {
    val view = LocalView.current
    val select by rememberUpdatedState { next: CameraMode ->
        if (mode != next) {
            AppHaptics.detent(view)
            onMode(next)
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().height(48.dp).testTag("cameraModes")
        .selectableGroup().pointerInput(mode) {
            var drag = 0f
            detectHorizontalDragGestures(
                onDragStart = { drag = 0f },
                onDragEnd = {
                    val delta = when {
                        drag < -30.dp.toPx() -> 1
                        drag > 30.dp.toPx() -> -1
                        else -> 0
                    }
                    CameraMode.entries.getOrNull(mode.ordinal + delta)?.let { select(it) }
                }
            ) { change, distance -> change.consume(); drag += distance }
        }.padding(4.dp)) {
        val width = maxWidth / CameraMode.entries.size
        val offset by animateDpAsState(width * mode.ordinal, spring(dampingRatio = 0.82f, stiffness = 510f),
            label = "modeIndicator")
        Box(Modifier.offset(x = offset).width(width).fillMaxHeight()
            .background(AppColor.accentSoft, CircleShape).border(0.8.dp, AppColor.accent.copy(0.22f), CircleShape))
        Row {
            CameraMode.entries.forEach { item ->
                Box(Modifier.weight(1f).fillMaxHeight().clip(CircleShape)
                    .selectable(item == mode, role = Role.Tab) { select(item) }, contentAlignment = Alignment.Center) {
                    Text(item.title, color = if (item == mode) AppColor.accent else AppColor.textPrimary,
                        fontWeight = if (item == mode) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 14.sp, maxLines = 1)
                }
            }
        }
    }
}

/** 仅在还可向该侧滑动时淡出半截的文字，玻璃本身保持连续。 */
private fun Modifier.parameterStrip(scroll: ScrollState): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val fade = 17.dp.toPx()
            if (scroll.value > 0) {
                drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), endX = fade),
                    blendMode = BlendMode.DstIn)
            }
            if (scroll.value < scroll.maxValue) {
                drawRect(Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = size.width - fade),
                    blendMode = BlendMode.DstIn)
            }
        }.horizontalScroll(scroll)

/** 定高替换镜头、模式两行。滑动只浏览选项，点选才会改动参数或启用联网连拍。 */
@Composable
internal fun CameraAdjustments(
    backdrop: LayerBackdrop, panel: CameraPanel, labels: List<String>, selected: Int,
    onPanel: (CameraPanel) -> Unit, onOption: (Int) -> Unit
) {
    Column(Modifier.fillMaxWidth().height(104.dp).padding(horizontal = 14.dp).testTag("cameraParameters"),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceEvenly) {
        Row(Modifier.fillMaxWidth().selectableGroup()) {
            CameraPanel.entries.forEach { item ->
                StripLabel(item.title, panel == item, Modifier.weight(1f)) { onPanel(item) }
            }
        }
        CameraGlass(backdrop, Modifier.fillMaxWidth()) {
            key(panel) {
                val scroll = rememberScrollState()
                val density = LocalDensity.current
                BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 5.dp)) {
                    val cell = maxOf(if (panel == CameraPanel.SHUTTER) 80.dp else 66.dp, maxWidth / labels.size)
                    val focus = with(density) { (cell * (selected + 0.5f) - maxWidth / 2).roundToPx() }
                    LaunchedEffect(focus) { scroll.animateScrollTo(focus.coerceAtLeast(0)) }
                    Row(Modifier.fillMaxWidth().testTag("cameraOptions").parameterStrip(scroll).selectableGroup()) {
                        labels.forEachIndexed { index, label ->
                            StripLabel(label, selected == index, Modifier.width(cell)) { onOption(index) }
                        }
                    }
                }
            }
        }
    }
}
