package com.example.mpfor200.screens

import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BrandingWatermark
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Exposure
import androidx.compose.material.icons.rounded.FlashAuto
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.GridOff
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.ShutterSpeed
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.mpfor200.camera.config.AspectRatioSpec
import com.example.mpfor200.camera.config.CaptureEngineMode
import com.example.mpfor200.ui.glass.LiquidGlassSurface
import com.example.mpfor200.ui.haptics.AppHaptics
import com.example.mpfor200.ui.theme.AppColor
import com.kyant.backdrop.backdrops.LayerBackdrop
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

// ==================== iOS 风格相机 UI 配色与状态模型 ====================

/** iPhone 相机经典琥珀金强调色，用于激活态倍率/选中项/刻度指针 */
private val CamGold = Color(0xFFFFD60A)
private val CamGlassDark = Color(0xCC16181C)
private val CamGlassSheet = Color(0xE817191E)
private val CamGlassStroke = Color.White.copy(alpha = 0.16f)

/** 闪光灯四档模式（彻底修复 Camera2Interop 覆盖 AE 导致闪光失效，并支持常亮补光） */
internal enum class CameraFlashMode(
    val id: String,
    val label: String,
    val shortLabel: String,
    val desc: String
) {
    OFF("off", "关闭闪光灯", "关", "关闭闪光灯与补光灯。"),
    AUTO("auto", "自动闪光", "自动", "暗光环境下拍照时由测光系统自动触发闪光灯。"),
    ON("on", "强制闪光", "闪光", "每次拍摄均强制触发硬件闪光灯（手动曝光时自动瞬时补光）。"),
    TORCH("torch", "常亮补光灯", "常亮", "持续开启 LED 补光灯，预览、夜景与多帧连拍全程稳定补光。");

    fun next(): CameraFlashMode = when (this) {
        OFF -> AUTO
        AUTO -> ON
        ON -> TORCH
        TORCH -> OFF
    }

    fun icon(): ImageVector = when (this) {
        OFF -> Icons.Rounded.FlashOff
        AUTO -> Icons.Rounded.FlashAuto
        ON -> Icons.Rounded.FlashOn
        TORCH -> Icons.Rounded.FlashlightOn
    }

    companion object {
        fun fromId(id: String?): CameraFlashMode =
            entries.firstOrNull { it.id == id } ?: OFF
    }
}

/** 对焦状态模型（支持默认连续自动对焦 + 单击手动对焦 + 长按 AE/AF 锁定） */
internal enum class FocusStatus { FOCUSING, FOCUSED, FAILED }

internal data class CameraFocusUiState(
    val point: Offset,
    val locked: Boolean,
    val status: FocusStatus,
    val token: Int
)

/** 图 4 底部选项选择框支持的参数类型 */
internal enum class CameraOptionKind(val title: String) {
    FLASH("闪光灯"),
    RESOLUTION("分辨率"),
    FILTER("滤镜风格"),
    ASPECT("画幅比例"),
    ENGINE("拍摄引擎"),
    EV("曝光补偿"),
    SHUTTER("快门速度"),
    ISO("感光度 ISO"),
    GRID("构图辅助线（可多选叠加）")
}

/** 图 4 单条选项数据结构 */
internal data class CameraOptionItem(
    val shortLabel: String,
    val displayValue: String,
    val description: String
)

/** 顶部可变显示徽章项 */
private data class TopDynamicBadge(
    val kind: CameraOptionKind,
    val primary: String,
    val secondary: String = "",
    val active: Boolean = false
)

// ==================== 1. 顶部栏（图 1 顶栏：闪光 | 可变选项胶囊 | AI） ====================

@Composable
internal fun CameraTopBarV2(
    backdrop: LayerBackdrop,
    flashMode: CameraFlashMode,
    aiEnabled: Boolean,
    resolutionTier: Int,        // 0 = 12MP, 32, 50, 200
    filterLabel: String?,       // null = 原图
    aspectSpec: AspectRatioSpec,
    engineMode: CaptureEngineMode,
    evText: String,             // "0.0" 为默认
    isoValue: String,           // "AUTO" 为默认
    shutterValue: String,       // "AUTO" 为默认
    gridEnabled: Boolean,
    gridShortLabel: String,     // "三分" / "三分+水平" / "构图×3"
    activeOption: CameraOptionKind?,
    onCycleFlash: () -> Unit,
    onToggleAi: () -> Unit,
    onOpenOption: (CameraOptionKind) -> Unit,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current
    val palette = AppColor
    val flashActive = flashMode != CameraFlashMode.OFF

    // 汇总「非默认参数」动态徽章：凡是用户改过非默认的参数，自动浮现在顶部栏供一键查看与回改
    val extraBadges = buildList {
        if (engineMode != CaptureEngineMode.STANDARD) {
            add(TopDynamicBadge(CameraOptionKind.ENGINE, engineMode.shortLabel, "", active = true))
        }
        if (aspectSpec != AspectRatioSpec.RATIO_4_3) {
            add(TopDynamicBadge(CameraOptionKind.ASPECT, aspectSpec.shortLabel, "", active = true))
        }
        if (evText != "0.0" && evText != "+0.0" && evText != "0") {
            add(TopDynamicBadge(CameraOptionKind.EV, "EV", evText, active = true))
        }
        if (shutterValue != "AUTO") {
            add(TopDynamicBadge(CameraOptionKind.SHUTTER, shutterValue, "S", active = true))
        }
        if (isoValue != "AUTO") {
            add(TopDynamicBadge(CameraOptionKind.ISO, "ISO", isoValue, active = true))
        }
        if (gridEnabled) {
            add(TopDynamicBadge(CameraOptionKind.GRID, gridShortLabel.ifBlank { "网格" }, "", active = true))
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(54.dp)
            .padding(horizontal = 14.dp)
            .testTag("cameraTop"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        // 左侧：闪光灯模式循环按钮（关闭 → 自动 → 闪光 → 常亮）
        CameraCircleGlassBtn(
            backdrop = backdrop,
            active = flashActive,
            activeColor = CamGold,
            size = 44.dp,
            contentDescription = flashMode.label,
            stateDesc = flashMode.shortLabel,
            onClick = {
                AppHaptics.detent(view)
                onCycleFlash()
            }
        ) {
            Icon(
                imageVector = flashMode.icon(),
                contentDescription = null,
                tint = if (flashActive) CamGold else palette.textPrimary,
                modifier = Modifier.size(20.dp)
            )
        }

        // 中间：选项胶囊（像素 + 滤镜 + 所有非默认参数可变显示）
        LiquidGlassSurface(
            backdrop = backdrop,
            modifier = Modifier
                .padding(horizontal = 8.dp)
                .weight(1f, fill = false),
            shape = CircleShape,
            tint = palette.navigationGlass,
            isDark = palette.isDark,
            blurRadius = 8.dp,
            lensRefraction = 4.dp,
            lensAmount = 8.dp,
            shadowElevation = 0.dp
        ) {
            Row(
                modifier = Modifier
                    .height(44.dp)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                // 像素档位（参考图 1 HEIF / 24 叠排）
                val mpNum = if (resolutionTier == 0) "12" else resolutionTier.toString()
                val resSelected = activeOption == CameraOptionKind.RESOLUTION
                val resChanged = resolutionTier != 0
                TopOptionChip(
                    selected = resSelected,
                    highlighted = resChanged,
                    contentDesc = "分辨率",
                    onClick = {
                        AppHaptics.lightTap(view)
                        onOpenOption(CameraOptionKind.RESOLUTION)
                    }
                ) { fg ->
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = "MP",
                            color = fg.copy(alpha = 0.78f),
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 10.sp
                        )
                        Text(
                            text = mpNum,
                            color = fg,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 13.sp
                        )
                    }
                }

                // 滤镜选择
                val filterSelected = activeOption == CameraOptionKind.FILTER
                val filterChanged = filterLabel != null
                TopOptionChip(
                    selected = filterSelected,
                    highlighted = filterChanged,
                    contentDesc = "滤镜",
                    onClick = {
                        AppHaptics.lightTap(view)
                        onOpenOption(CameraOptionKind.FILTER)
                    }
                ) { fg ->
                    if (filterLabel == null) {
                        TriFilterIcon(tint = fg, size = 19.dp)
                    } else {
                        Text(
                            text = filterLabel,
                            color = fg,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }

                // 可变显示：下方调节后的非默认参数自动出现
                extraBadges.forEach { badge ->
                    val isSel = activeOption == badge.kind
                    TopOptionChip(
                        selected = isSel,
                        highlighted = badge.active,
                        contentDesc = badge.kind.title,
                        onClick = {
                            AppHaptics.lightTap(view)
                            onOpenOption(badge.kind)
                        }
                    ) { fg ->
                        if (badge.secondary.isNotEmpty()) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Text(
                                    text = badge.primary,
                                    color = fg.copy(alpha = 0.8f),
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    lineHeight = 10.sp,
                                    maxLines = 1
                                )
                                Text(
                                    text = badge.secondary,
                                    color = fg,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    lineHeight = 12.sp,
                                    maxLines = 1
                                )
                            }
                        } else {
                            Text(
                                text = badge.primary,
                                color = fg,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        // 右侧：AI 一键处理开关
        CameraCircleGlassBtn(
            backdrop = backdrop,
            active = aiEnabled,
            activeColor = palette.accent,
            size = 44.dp,
            contentDescription = "AI 一键处理",
            stateDesc = if (aiEnabled) "已开启" else "已关闭",
            onClick = {
                AppHaptics.detent(view)
                onToggleAi()
            }
        ) {
            Text(
                text = "AI",
                color = if (aiEnabled) palette.accent else palette.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.ExtraBold
            )
        }
    }
}

@Composable
private fun TopOptionChip(
    selected: Boolean,
    highlighted: Boolean,
    contentDesc: String,
    onClick: () -> Unit,
    content: @Composable (Color) -> Unit
) {
    val palette = AppColor
    val fg = when {
        selected -> if (palette.isDark) CamGold else palette.accent
        highlighted -> if (palette.isDark) CamGold else palette.accent
        else -> palette.textPrimary
    }
    val bg by animateColorAsState(
        targetValue = if (selected) fg.copy(alpha = 0.18f) else Color.Transparent,
        label = "topChipBg"
    )
    Box(
        modifier = Modifier
            .height(36.dp)
            .widthIn(min = 38.dp)
            .clip(CircleShape)
            .background(bg)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = contentDesc
                stateDescription = if (selected) "已展开" else "已收起"
            }
            .padding(horizontal = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        content(fg)
    }
}

@Composable
private fun CameraCircleGlassBtn(
    backdrop: LayerBackdrop,
    active: Boolean,
    activeColor: Color,
    size: Dp,
    contentDescription: String,
    stateDesc: String? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    content: @Composable BoxScope.() -> Unit
) {
    val palette = AppColor
    val tint by animateColorAsState(
        targetValue = if (active) activeColor.copy(alpha = 0.22f) else palette.navigationGlass,
        label = "circleGlassTint"
    )
    LiquidGlassSurface(
        backdrop = backdrop,
        modifier = modifier
            .size(size)
            .shadow(
                4.dp,
                CircleShape,
                clip = false,
                ambientColor = Color.Black.copy(alpha = 0.14f),
                spotColor = Color.Black.copy(alpha = 0.16f)
            )
            .semantics {
                this.contentDescription = contentDescription
                if (stateDesc != null) this.stateDescription = stateDesc
            },
        shape = CircleShape,
        tint = tint,
        isDark = palette.isDark,
        onClick = onClick,
        blurRadius = 6.dp,
        lensRefraction = 4.dp,
        lensAmount = 9.dp,
        shadowElevation = 0.dp
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
            content = content
        )
    }
}

/** 经典三圆重叠滤镜图标（与 iPhone 风格一致） */
@Composable
private fun TriFilterIcon(tint: Color, size: Dp) {
    Canvas(Modifier.size(size)) {
        val r = this.size.minDimension * 0.255f
        val stroke = Stroke(width = 1.55.dp.toPx())
        drawCircle(tint, r, Offset(this.size.width * 0.50f, this.size.height * 0.30f), style = stroke)
        drawCircle(tint, r, Offset(this.size.width * 0.30f, this.size.height * 0.66f), style = stroke)
        drawCircle(tint, r, Offset(this.size.width * 0.70f, this.size.height * 0.66f), style = stroke)
    }
}

// ==================== 2. 悬浮变焦药丸 + 半圆弧刻度盘（图 1 & 图 2） ====================

/**
 * 悬浮在取景预览框底部的变焦控件：
 *  - 常态（图 1）：悬浮圆角药丸 `.5  1×  2  5`，轻点切换倍率（`.5` 切超广角镜头）；
 *  - 展开态（图 2）：在药丸上左右拖动或再次点击已选倍率，展开 iPhone 同款半圆弧刻度盘，
 *    支持连续对数刻度滑动调节（0.5× ~ 10× / 13MM ~ 260MM），带密集棘轮微震与主焦段磁吸卡点。
 */
@Composable
internal fun CameraZoomControlV2(
    effectiveZoom: Float,
    hasUltraWide: Boolean,
    dialExpanded: Boolean,
    onDialExpandedChange: (Boolean) -> Unit,
    onZoomChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current
    val minZoom = if (hasUltraWide) 0.5f else 1f
    val maxZoom = 120f
    val quickStops = remember(hasUltraWide) {
        if (hasUltraWide) listOf(0.5f, 1f, 2f, 5f, 10f) else listOf(1f, 2f, 5f, 10f)
    }

    // 交互时间戳：松手 1.8 秒无操作自动收起半圆弧回到简洁悬浮药丸
    var interactVersion by remember { mutableIntStateOf(0) }
    var dragging by remember { mutableStateOf(false) }

    LaunchedEffect(dialExpanded, interactVersion, dragging) {
        if (dialExpanded && !dragging) {
            kotlinx.coroutines.delay(1800L)
            onDialExpandedChange(false)
        }
    }

    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.BottomCenter
    ) {
        AnimatedContent(
            targetState = dialExpanded,
            transitionSpec = {
                (fadeIn(tween(180)) + scaleIn(tween(200, easing = FastOutSlowInEasing), initialScale = 0.88f))
                    .togetherWith(fadeOut(tween(140)) + scaleOut(tween(140), targetScale = 0.92f))
            },
            label = "zoomDialSwitch"
        ) { expanded ->
            if (!expanded) {
                // -------- 图 1：悬浮胶囊按钮（支持点击切档 & 直接左右滑呼出弧形刻度盘） --------
                var dragAccum by remember { mutableFloatStateOf(0f) }
                val latestZoom by rememberUpdatedState(effectiveZoom)

                Row(
                    modifier = Modifier
                        .padding(bottom = 12.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.44f))
                        .border(0.7.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                        .pointerInput(hasUltraWide) {
                            detectHorizontalDragGestures(
                                onDragStart = {
                                    dragAccum = 0f
                                    dragging = true
                                    onDialExpandedChange(true)
                                    AppHaptics.detent(view)
                                },
                                onDragEnd = {
                                    dragging = false
                                    interactVersion++
                                },
                                onDragCancel = {
                                    dragging = false
                                    interactVersion++
                                },
                                onHorizontalDrag = { change, dragAmount ->
                                    change.consume()
                                    dragAccum += dragAmount
                                    val next = applyLogZoomDrag(latestZoom, dragAmount, minZoom, maxZoom)
                                    onZoomChange(next)
                                }
                            )
                        }
                        .padding(horizontal = 5.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val closestStop = if (effectiveZoom > 10.5f) {
                        10f
                    } else {
                        quickStops.minByOrNull { abs(it - effectiveZoom) } ?: 1f
                    }
                    quickStops.forEach { stop ->
                        val isActive = stop == closestStop
                        val label = when {
                            isActive -> formatCameraZoomLabel(effectiveZoom, withX = true)
                            stop == 0.5f -> ".5"
                            else -> stop.toInt().toString()
                        }
                        Box(
                            modifier = Modifier
                                .height(if (isActive) 36.dp else 32.dp)
                                .widthIn(min = if (isActive) 40.dp else 32.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isActive) Color.Black.copy(alpha = 0.52f) else Color.Transparent
                                )
                                .border(
                                    width = if (isActive) 0.8.dp else 0.dp,
                                    color = if (isActive) Color.White.copy(alpha = 0.22f) else Color.Transparent,
                                    shape = CircleShape
                                )
                                .clickable {
                                    if (isActive) {
                                        // 再次点击当前已选倍率，展开图 2 半圆弧刻度盘精细调节（最高 120×）
                                        AppHaptics.detent(view)
                                        interactVersion++
                                        onDialExpandedChange(true)
                                    } else {
                                        AppHaptics.detent(view)
                                        onZoomChange(stop)
                                    }
                                }
                                .padding(horizontal = if (isActive) 7.dp else 0.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                color = if (isActive) CamGold else Color.White.copy(alpha = 0.92f),
                                fontSize = if (isActive && label.length >= 4) 11.sp else if (isActive) 12.sp else 11.5.sp,
                                fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                }
            } else {
                // -------- 图 2：半圆弧度滑动变焦刻度盘 --------
                CameraArcZoomDial(
                    zoom = effectiveZoom.coerceIn(minZoom, maxZoom),
                    minZoom = minZoom,
                    maxZoom = maxZoom,
                    hasUltraWide = hasUltraWide,
                    onDragStateChange = { active ->
                        dragging = active
                        if (!active) interactVersion++
                    },
                    onZoomChange = { next ->
                        interactVersion++
                        onZoomChange(next)
                    }
                )
            }
        }
    }
}

/**
 * 图 2 复刻：半圆弧度变焦转盘。
 *
 * 几何与手感细节：
 *  - 采用对数焦段映射 `u = ln(zoom / minZoom) / ln(maxZoom / minZoom)`，让 0.5×→1×、1×→2×、2×→5×、5×→10×
 *    每倍焦距在圆弧上占据均匀且舒适的弧长；
 *  - 顶部居中金色倒三角指示指针，正下方大字展示当前倍率（如 `2×`）与等效焦距（如 `52MM`）；
 *  - 滑动每跨 1 小格触发 `AppHaptics.microTick` 细腻棘轮震动，靠近主焦段（0.5 / 1 / 2 / 5 / 10）轻度磁吸并触发 `detent`。
 */
@Composable
private fun CameraArcZoomDial(
    zoom: Float,
    minZoom: Float,
    maxZoom: Float,
    hasUltraWide: Boolean,
    onDragStateChange: (Boolean) -> Unit,
    onZoomChange: (Float) -> Unit
) {
    val view = LocalView.current
    val latestZoom by rememberUpdatedState(zoom)
    var lastTickIndex by remember { mutableIntStateOf(-1) }
    val majorStops = remember(hasUltraWide) {
        if (hasUltraWide) listOf(0.5f, 1f, 2f, 5f, 10f, 30f, 120f) else listOf(1f, 2f, 5f, 10f, 30f, 120f)
    }

    val focalMm = (zoom * 26f).roundToInt()

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(148.dp)
            .pointerInput(minZoom, maxZoom) {
                detectHorizontalDragGestures(
                    onDragStart = {
                        onDragStateChange(true)
                        lastTickIndex = zoomToTick(latestZoom, minZoom, maxZoom)
                    },
                    onDragEnd = {
                        // 抬手时若极接近主要焦段（±3%），自动温柔磁吸到整数焦段
                        val snapped = majorStops.firstOrNull { abs(latestZoom - it) / it < 0.04f }
                        if (snapped != null && abs(snapped - latestZoom) > 0.005f) {
                            AppHaptics.detent(view)
                            onZoomChange(snapped)
                        }
                        onDragStateChange(false)
                    },
                    onDragCancel = { onDragStateChange(false) },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        val next = applyLogZoomDrag(latestZoom, dragAmount, minZoom, maxZoom)
                        val tick = zoomToTick(next, minZoom, maxZoom)
                        if (tick != lastTickIndex) {
                            val hitMajor = majorStops.any { abs(next - it) / it < 0.035f }
                            if (hitMajor) AppHaptics.detent(view) else AppHaptics.microTick(view, intensity = 0.24f)
                            lastTickIndex = tick
                        }
                        onZoomChange(next)
                    }
                )
            },
        contentAlignment = Alignment.BottomCenter
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            // 圆心在画布底部下方，弧形自然延展到取景框底角（参考图 2）
            val outerR = w * 0.62f
            val cy = outerR + 12.dp.toPx()
            val cx = w * 0.5f

            // 1. 半透明深灰磨砂扇形底盘
            val arcRect = Rect(cx - outerR, cy - outerR, cx + outerR, cy + outerR)
            drawArc(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color(0xBC20232A),
                        Color(0xDF111317)
                    ),
                    startY = cy - outerR,
                    endY = h
                ),
                startAngle = 204f,
                sweepAngle = 132f,
                useCenter = true,
                topLeft = arcRect.topLeft,
                size = arcRect.size
            )

            // 顶部细微玻璃反光弧线
            drawArc(
                color = Color.White.copy(alpha = 0.26f),
                startAngle = 206f,
                sweepAngle = 128f,
                useCenter = false,
                topLeft = arcRect.topLeft,
                size = arcRect.size,
                style = Stroke(width = 1.dp.toPx())
            )

            // 2. 沿圆弧绘制刻度与主焦段数字（当前 zoom 永远对齐正上方 -90°）
            val currentU = zoomToNorm(zoom, minZoom, maxZoom)
            // 整段 0.5×..120× 对应 168° 弧度跨度，高倍率下每格依然从容清晰
            val totalAngleSpan = 168f
            val tickCount = 96

            val labelPaint = android.graphics.Paint().apply {
                isAntiAlias = true
                textAlign = android.graphics.Paint.Align.CENTER
                textSize = 11.sp.toPx()
                color = android.graphics.Color.argb(235, 255, 255, 255)
                isFakeBoldText = true
            }
            val subPaint = android.graphics.Paint().apply {
                isAntiAlias = true
                textAlign = android.graphics.Paint.Align.CENTER
                textSize = 8.5.sp.toPx()
                color = android.graphics.Color.argb(150, 255, 255, 255)
            }

            for (i in 0..tickCount) {
                val u = i.toFloat() / tickCount
                val angleDeg = -90f + (u - currentU) * totalAngleSpan
                if (angleDeg < -148f || angleDeg > -32f) continue
                // 让出正上方金色倒三角指针位置，避免刻度与指针重影
                if (abs(angleDeg + 90f) < 2.2f) continue
                val rad = angleDeg * (PI / 180.0)
                val edgeFade = (1f - (abs(angleDeg + 90f) / 60f).coerceIn(0f, 1f)).coerceIn(0.12f, 1f)
                val isMid = i % 5 == 0
                val tickLen = if (isMid) 13.dp.toPx() else 7.dp.toPx()
                val r1 = outerR - 5.dp.toPx()
                val r2 = r1 - tickLen
                val cosA = cos(rad).toFloat()
                val sinA = sin(rad).toFloat()
                drawLine(
                    color = Color.White.copy(alpha = (if (isMid) 0.72f else 0.38f) * edgeFade),
                    start = Offset(cx + r1 * cosA, cy + r1 * sinA),
                    end = Offset(cx + r2 * cosA, cy + r2 * sinA),
                    strokeWidth = (if (isMid) 1.5.dp else 1.dp).toPx(),
                    cap = StrokeCap.Round
                )
            }

            // 主焦段长刻度 + 焦段 & 等效毫米标注
            majorStops.forEach { stop ->
                val u = zoomToNorm(stop, minZoom, maxZoom)
                val angleDeg = -90f + (u - currentU) * totalAngleSpan
                if (angleDeg < -146f || angleDeg > -34f) return@forEach
                val rad = angleDeg * (PI / 180.0)
                val cosA = cos(rad).toFloat()
                val sinA = sin(rad).toFloat()
                val r1 = outerR - 4.dp.toPx()
                val r2 = r1 - 18.dp.toPx()
                if (abs(angleDeg + 90f) >= 2.5f) {
                    drawLine(
                        color = Color.White.copy(alpha = 0.92f),
                        start = Offset(cx + r1 * cosA, cy + r1 * sinA),
                        end = Offset(cx + r2 * cosA, cy + r2 * sinA),
                        strokeWidth = 2.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }

                // 避开中心读数区，侧边显示主焦段数字与等效毫米
                if (abs(angleDeg + 90f) > 13f) {
                    val labelR = r2 - 14.dp.toPx()
                    val lx = cx + labelR * cosA
                    val ly = cy + labelR * sinA
                    val stopText = if (stop < 1f) "0.5" else stop.toInt().toString()
                    val mmText = "${(stop * 26f).roundToInt()}MM"
                    drawContext.canvas.nativeCanvas.apply {
                        save()
                        rotate(angleDeg + 90f, lx, ly)
                        drawText(stopText, lx, ly, labelPaint)
                        drawText(mmText, lx, ly + 11.dp.toPx(), subPaint)
                        restore()
                    }
                }
            }

            // 3. 顶部正中琥珀金倒三角指针
            val ptrY = cy - outerR + 5.dp.toPx()
            val ptrH = 9.dp.toPx()
            val ptrHalfW = 4.2.dp.toPx()
            val triangle = Path().apply {
                moveTo(cx, ptrY + ptrH)
                lineTo(cx - ptrHalfW, ptrY)
                lineTo(cx + ptrHalfW, ptrY)
                close()
            }
            drawPath(triangle, color = CamGold)
        }

        // 正中当前倍率 & 等效焦距读数（与图 2 完全一致的金色双行居中读数）
        Column(
            modifier = Modifier.padding(bottom = 52.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = formatCameraZoomLabel(zoom, withX = true),
                color = CamGold,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 20.sp
            )
            Text(
                text = "${focalMm}MM",
                color = CamGold.copy(alpha = 0.85f),
                fontSize = 10.5.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.6.sp
            )
        }
    }
}

private fun zoomToNorm(zoom: Float, minZoom: Float, maxZoom: Float): Float {
    val safeMin = minZoom.coerceAtLeast(0.1f)
    val safeMax = maxZoom.coerceAtLeast(safeMin + 0.1f)
    val clamped = zoom.coerceIn(safeMin, safeMax)
    return (ln(clamped / safeMin) / ln(safeMax / safeMin)).coerceIn(0f, 1f)
}

private fun normToZoom(u: Float, minZoom: Float, maxZoom: Float): Float {
    val safeMin = minZoom.coerceAtLeast(0.1f)
    val safeMax = maxZoom.coerceAtLeast(safeMin + 0.1f)
    return (safeMin * exp(u.coerceIn(0f, 1f) * ln(safeMax / safeMin))).coerceIn(safeMin, safeMax)
}

private fun applyLogZoomDrag(current: Float, dragPx: Float, minZoom: Float, maxZoom: Float): Float {
    // 向左滑放大（顺着刻度走），向右滑缩小，与 iPhone 相机转盘手感一致；覆盖 0.5×~120× 对数跨度
    val u = zoomToNorm(current, minZoom, maxZoom)
    val nextU = (u - dragPx / 460f).coerceIn(0f, 1f)
    return normToZoom(nextU, minZoom, maxZoom)
}

private fun zoomToTick(zoom: Float, minZoom: Float, maxZoom: Float): Int =
    (zoomToNorm(zoom, minZoom, maxZoom) * 96f).roundToInt()

internal fun formatCameraZoomLabel(zoom: Float, withX: Boolean = true): String {
    val num = when {
        zoom >= 10f -> zoom.roundToInt().toString()
        else -> {
            val rounded = (zoom * 10f).roundToInt() / 10f
            when {
                abs(rounded - 0.5f) < 0.05f -> "0.5"
                rounded % 1f == 0f -> rounded.toInt().toString()
                else -> String.format(java.util.Locale.US, "%.1f", rounded)
            }
        }
    }
    return if (withX) "${num}×" else num
}

// ==================== 2.5 超长焦画中画取景雷达（>= 10× 激活）与画幅遮罩 ====================

/**
 * 超长焦画中画定位雷达（10× ~ 120× 放大时浮现于取景框右上角）：
 * 外框表示 1× 原始视野，内部金色取景框随倍率实时缩放并标注等效焦距（最高 3120MM）。
 */
@Composable
internal fun ZoomPipRadarOverlay(
    effectiveZoom: Float,
    maxHardwareZoom: Float,
    modifier: Modifier = Modifier
) {
    val visible = effectiveZoom >= 9.8f
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(180)) + scaleIn(tween(180), initialScale = 0.88f),
        exit = fadeOut(tween(150)) + scaleOut(tween(150), targetScale = 0.90f),
        modifier = modifier
    ) {
        val focalMm = (effectiveZoom * 26f).roundToInt()
        val isDigital = effectiveZoom > maxHardwareZoom + 0.05f
        Column(
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(Color.Black.copy(alpha = 0.62f))
                .border(0.8.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(12.dp))
                .padding(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Canvas(modifier = Modifier.size(width = 58.dp, height = 74.dp)) {
                val w = size.width
                val h = size.height
                // 1× 视野参考底框与十字辅助线
                drawRect(
                    color = Color.White.copy(alpha = 0.08f),
                    size = Size(w, h)
                )
                drawRect(
                    color = Color.White.copy(alpha = 0.32f),
                    size = Size(w, h),
                    style = Stroke(width = 1.dp.toPx())
                )
                drawLine(
                    color = Color.White.copy(alpha = 0.16f),
                    start = Offset(w * 0.5f, 0f),
                    end = Offset(w * 0.5f, h),
                    strokeWidth = 0.7.dp.toPx()
                )
                drawLine(
                    color = Color.White.copy(alpha = 0.16f),
                    start = Offset(0f, h * 0.5f),
                    end = Offset(w, h * 0.5f),
                    strokeWidth = 0.7.dp.toPx()
                )
                // 当前倍率对应的裁切框（反比于 effectiveZoom，保证最小可见尺寸）
                val frac = (1f / effectiveZoom.coerceAtLeast(1f)).coerceIn(0.08f, 1f)
                val bw = (w * frac).coerceAtLeast(5.dp.toPx())
                val bh = (h * frac).coerceAtLeast(6.dp.toPx())
                val left = (w - bw) * 0.5f
                val top = (h - bh) * 0.5f
                drawRect(
                    color = CamGold.copy(alpha = 0.24f),
                    topLeft = Offset(left, top),
                    size = Size(bw, bh)
                )
                drawRect(
                    color = CamGold,
                    topLeft = Offset(left, top),
                    size = Size(bw, bh),
                    style = Stroke(width = 1.4.dp.toPx())
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = formatCameraZoomLabel(effectiveZoom, withX = true),
                color = CamGold,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 11.sp
            )
            Text(
                text = if (isDigital) "${focalMm}MM · 裁切" else "${focalMm}MM",
                color = Color.White.copy(alpha = 0.72f),
                fontSize = 8.5.sp,
                lineHeight = 10.sp
            )
        }
    }
}

/**
 * 实时画幅遮罩层（覆盖在 3:4 取景预览之上）：
 * 当选择 XPAN 65:24 / 1:1 / 16:9 / 3:2 时，用电影暗幕平滑遮蔽裁切区外沿并绘出精细取景框线。
 */
@Composable
internal fun AspectRatioMaskOverlay(
    aspectSpec: AspectRatioSpec,
    modifier: Modifier = Modifier
) {
    if (aspectSpec == AspectRatioSpec.RATIO_4_3 || aspectSpec == AspectRatioSpec.FULL) return

    val targetAspect = aspectSpec.previewAspect()
    val animatedAspect by animateFloatAsState(
        targetValue = targetAspect,
        animationSpec = spring(dampingRatio = 0.86f, stiffness = 420f),
        label = "aspectMaskRatio"
    )

    Box(modifier = modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas
            val viewAspect = w / h
            val maskColor = Color.Black.copy(alpha = 0.84f)
            val borderColor = Color.White.copy(alpha = 0.52f)
            val goldAccent = CamGold.copy(alpha = 0.85f)

            val frameLeft: Float
            val frameTop: Float
            val frameW: Float
            val frameH: Float
            if (animatedAspect > viewAspect) {
                // 宽画幅（XPAN 65:24 / 1:1 / 16:9）：上下黑边遮罩
                frameW = w
                frameH = (w / animatedAspect).coerceIn(1f, h)
                frameLeft = 0f
                frameTop = (h - frameH) * 0.5f
                drawRect(maskColor, topLeft = Offset.Zero, size = Size(w, frameTop))
                drawRect(maskColor, topLeft = Offset(0f, frameTop + frameH), size = Size(w, h - frameTop - frameH))
            } else {
                // 更窄画幅（3:2 竖幅）：左右黑边遮罩
                frameH = h
                frameW = (h * animatedAspect).coerceIn(1f, w)
                frameLeft = (w - frameW) * 0.5f
                frameTop = 0f
                drawRect(maskColor, topLeft = Offset.Zero, size = Size(frameLeft, h))
                drawRect(maskColor, topLeft = Offset(frameLeft + frameW, 0f), size = Size(w - frameLeft - frameW, h))
            }

            // 细框线 + 四角金色小拐角
            drawRect(
                color = borderColor,
                topLeft = Offset(frameLeft, frameTop),
                size = Size(frameW, frameH),
                style = Stroke(width = 0.9.dp.toPx())
            )
            val tick = 10.dp.toPx()
            val sw = 1.8.dp.toPx()
            val right = frameLeft + frameW
            val bottom = frameTop + frameH
            // 左上
            drawLine(goldAccent, Offset(frameLeft, frameTop), Offset(frameLeft + tick, frameTop), sw)
            drawLine(goldAccent, Offset(frameLeft, frameTop), Offset(frameLeft, frameTop + tick), sw)
            // 右上
            drawLine(goldAccent, Offset(right, frameTop), Offset(right - tick, frameTop), sw)
            drawLine(goldAccent, Offset(right, frameTop), Offset(right, frameTop + tick), sw)
            // 左下
            drawLine(goldAccent, Offset(frameLeft, bottom), Offset(frameLeft + tick, bottom), sw)
            drawLine(goldAccent, Offset(frameLeft, bottom), Offset(frameLeft, bottom - tick), sw)
            // 右下
            drawLine(goldAccent, Offset(right, bottom), Offset(right - tick, bottom), sw)
            drawLine(goldAccent, Offset(right, bottom), Offset(right, bottom - tick), sw)
        }

        // 左上角低调画幅铭牌
        Text(
            text = aspectSpec.label,
            color = CamGold.copy(alpha = 0.92f),
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.5.sp,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(10.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.56f))
                .border(0.7.dp, CamGold.copy(alpha = 0.40f), CircleShape)
                .padding(horizontal = 9.dp, vertical = 3.dp)
        )
    }
}

// ==================== 3. 功能快速切换条（拍照 / 智能构图 / 人像） ====================

@Composable
internal fun CameraModeStripV2(
    backdrop: LayerBackdrop,
    mode: CameraMode,
    onModeChange: (CameraMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current
    val palette = AppColor
    val labels = remember {
        mapOf(
            CameraMode.PHOTO to "拍照",
            CameraMode.FRAME to "智能构图",
            CameraMode.PORTRAIT to "人像"
        )
    }
    val select by rememberUpdatedState { next: CameraMode ->
        if (mode != next) {
            AppHaptics.detent(view)
            onModeChange(next)
        }
    }

    LiquidGlassSurface(
        backdrop = backdrop,
        modifier = modifier
            .widthIn(max = 310.dp)
            .fillMaxWidth()
            .height(42.dp)
            .testTag("cameraModes"),
        shape = CircleShape,
        tint = palette.navigationGlass,
        isDark = palette.isDark,
        blurRadius = 8.dp,
        lensRefraction = 4.dp,
        lensAmount = 8.dp,
        shadowElevation = 0.dp
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .selectableGroup()
                .pointerInput(mode) {
                    var drag = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { drag = 0f },
                        onDragEnd = {
                            val delta = when {
                                drag < -28.dp.toPx() -> 1
                                drag > 28.dp.toPx() -> -1
                                else -> 0
                            }
                            CameraMode.entries.getOrNull(mode.ordinal + delta)?.let { select(it) }
                        }
                    ) { change, d ->
                        change.consume()
                        drag += d
                    }
                }
                .padding(3.dp)
        ) {
            val slotW = maxWidth / CameraMode.entries.size
            val offset by animateDpAsState(
                targetValue = slotW * mode.ordinal,
                animationSpec = spring(dampingRatio = 0.82f, stiffness = 500f),
                label = "modePillOffset"
            )
            val pillColor = if (palette.isDark) Color.White.copy(alpha = 0.14f) else palette.accentSoft
            val activeTextColor = if (palette.isDark) CamGold else palette.accent

            Box(
                modifier = Modifier
                    .offset(x = offset)
                    .width(slotW)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(pillColor)
                    .border(
                        0.7.dp,
                        if (palette.isDark) Color.White.copy(alpha = 0.22f) else palette.accent.copy(alpha = 0.24f),
                        CircleShape
                    )
            )
            Row(Modifier.fillMaxSize()) {
                CameraMode.entries.forEach { item ->
                    val selected = item == mode
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .selectable(selected, role = Role.Tab) { select(item) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = labels[item] ?: item.title,
                            color = if (selected) activeTextColor else palette.textPrimary.copy(alpha = 0.85f),
                            fontSize = 13.5.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

// ==================== 4. 主操作行（相册 | 拍照快门 | 参数展开按钮） ====================

@Composable
internal fun CameraShutterRowV2(
    backdrop: LayerBackdrop,
    latestPhotoUri: Uri?,
    capturing: Boolean,
    paramsExpanded: Boolean,
    hasActiveParams: Boolean,
    countdownProgress: Float? = null,
    canStopEarly: Boolean = false,
    onThumbBoundsChanged: (Rect) -> Unit = {},
    onOpenGallery: () -> Unit,
    onShutter: () -> Unit,
    onToggleParams: () -> Unit,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current
    val palette = AppColor
    val isLiveBracket = countdownProgress != null
    val shutterInnerSize by animateDpAsState(
        targetValue = when {
            isLiveBracket && canStopEarly -> 30.dp
            capturing -> 46.dp
            else -> 62.dp
        },
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 520f),
        label = "shutterInner"
    )
    val shutterCorner by animateDpAsState(
        targetValue = if (isLiveBracket && canStopEarly) 8.dp else 31.dp,
        animationSpec = tween(180),
        label = "shutterCorner"
    )
    val smoothProgress by animateFloatAsState(
        targetValue = countdownProgress?.coerceIn(0f, 1f) ?: 0f,
        animationSpec = tween(120),
        label = "shutterRingProgress"
    )

    Box(
        modifier = modifier
            .widthIn(max = 420.dp)
            .fillMaxWidth()
            .height(86.dp)
            .padding(horizontal = 30.dp),
        contentAlignment = Alignment.Center
    ) {
        // 左侧：相册圆形缩略图按钮（无图时回退相册图标）
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .size(50.dp)
                .onGloballyPositioned { coords ->
                    onThumbBoundsChanged(coords.boundsInRoot())
                }
                .clip(CircleShape)
                .background(palette.surfaceRaised)
                .border(1.2.dp, palette.strokeStrong, CircleShape)
                .clickable(role = Role.Button) {
                    AppHaptics.lightTap(view)
                    onOpenGallery()
                }
                .semantics { contentDescription = "相册" },
            contentAlignment = Alignment.Center
        ) {
            if (latestPhotoUri != null) {
                AsyncImage(
                    model = latestPhotoUri,
                    contentDescription = "最新照片",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.PhotoLibrary,
                    contentDescription = null,
                    tint = palette.textPrimary,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        // 中间：iPhone 风格双环大快门按钮（夜景/HDR 采集中自动变身环形倒计时 + 提前结束方块）
        val ringColor = if (isLiveBracket) Color.White.copy(alpha = 0.25f)
            else if (palette.isDark) Color.White else palette.textPrimary
        val coreColor = when {
            isLiveBracket -> CamGold
            capturing -> palette.accent
            palette.isDark -> Color.White
            else -> palette.textPrimary
        }
        Box(
            modifier = Modifier
                .size(76.dp)
                .semantics { contentDescription = if (isLiveBracket && canStopEarly) "提前结束夜景拍摄" else "拍摄" }
                .clip(CircleShape)
                .border(3.dp, ringColor, CircleShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onShutter
                ),
            contentAlignment = Alignment.Center
        ) {
            if (isLiveBracket) {
                Canvas(Modifier.fillMaxSize().padding(1.5.dp)) {
                    drawArc(
                        brush = Brush.sweepGradient(listOf(CamGold, Color(0xFF64D2FF), CamGold)),
                        startAngle = -90f,
                        sweepAngle = (smoothProgress * 360f).coerceAtLeast(14f),
                        useCenter = false,
                        style = Stroke(width = 3.2.dp.toPx(), cap = StrokeCap.Round)
                    )
                }
            }
            Box(
                modifier = Modifier
                    .size(shutterInnerSize)
                    .clip(RoundedCornerShape(shutterCorner))
                    .background(coreColor)
            )
        }

        // 右侧：参数展开按钮（复刻图 1 / 图 3 右侧圆点阵图标）
        CameraCircleGlassBtn(
            backdrop = backdrop,
            active = paramsExpanded || hasActiveParams,
            activeColor = if (palette.isDark) CamGold else palette.accent,
            size = 50.dp,
            contentDescription = if (paramsExpanded) "收起拍摄参数" else "展开拍摄参数",
            modifier = Modifier.align(Alignment.CenterEnd),
            onClick = {
                AppHaptics.detent(view)
                onToggleParams()
            }
        ) {
            val fg = if (paramsExpanded || hasActiveParams) {
                if (palette.isDark) CamGold else palette.accent
            } else {
                palette.textPrimary
            }
            if (paramsExpanded) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = null,
                    tint = fg,
                    modifier = Modifier.size(22.dp)
                )
            } else {
                DotsGridIcon(tint = fg, size = 20.dp)
            }
        }
    }
}

/** 图 1 右侧经典圆点矩阵图标（3×2 精致圆点，与参考图一致） */
@Composable
private fun DotsGridIcon(tint: Color, size: Dp) {
    Canvas(Modifier.size(size)) {
        val r = this.size.minDimension * 0.115f
        val cols = listOf(0.20f, 0.50f, 0.80f)
        val rows = listOf(0.32f, 0.68f)
        rows.forEach { ry ->
            cols.forEach { rx ->
                drawCircle(
                    color = tint,
                    radius = r,
                    center = Offset(this.size.width * rx, this.size.height * ry)
                )
            }
        }
    }
}

// ==================== 5. 参数展开面板（图 3：3×3 液态磨砂卡片） ====================

private data class GridParamTile(
    val title: String,
    val badge: String = "",
    val active: Boolean = false,
    val icon: ImageVector? = null,
    val customGlyph: String = "",
    val isFilterIcon: Boolean = false,
    val onClick: () -> Unit
)

@Composable
internal fun CameraParamsGridSheet(
    visible: Boolean,
    flashMode: CameraFlashMode,
    aiEnabled: Boolean,
    resolutionTier: Int,
    filterLabel: String?,
    aspectSpec: AspectRatioSpec,
    engineMode: CaptureEngineMode,
    keepOriginal: Boolean,
    evText: String,
    shutterValue: String,
    isoValue: String,
    gridEnabled: Boolean,
    gridShortLabel: String,
    watermarkEnabled: Boolean,
    onToggleAi: () -> Unit,
    onToggleWatermark: () -> Unit,
    onToggleKeepOriginal: () -> Unit,
    onOpenOption: (CameraOptionKind) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(180)) + slideInVertically(tween(240, easing = FastOutSlowInEasing)) { it / 2 },
        exit = fadeOut(tween(150)) + slideOutVertically(tween(180)) { it / 2 },
        modifier = modifier
    ) {
        val mpLabel = if (resolutionTier == 0) "12" else resolutionTier.toString()
        val evChanged = evText != "0.0" && evText != "+0.0" && evText != "0"

        val tiles = listOf(
            GridParamTile(
                title = "闪光灯",
                badge = flashMode.shortLabel,
                active = flashMode != CameraFlashMode.OFF,
                icon = flashMode.icon(),
                onClick = { AppHaptics.lightTap(view); onOpenOption(CameraOptionKind.FLASH) }
            ),
            GridParamTile(
                title = "AI 处理",
                badge = if (aiEnabled) "开" else "关",
                active = aiEnabled,
                icon = Icons.Rounded.AutoAwesome,
                onClick = { AppHaptics.detent(view); onToggleAi() }
            ),
            GridParamTile(
                title = "分辨率",
                badge = "${mpLabel}MP",
                active = resolutionTier != 0,
                customGlyph = "MP\n$mpLabel",
                onClick = { AppHaptics.lightTap(view); onOpenOption(CameraOptionKind.RESOLUTION) }
            ),
            GridParamTile(
                title = "滤镜",
                badge = filterLabel ?: "原图",
                active = filterLabel != null,
                isFilterIcon = true,
                onClick = { AppHaptics.lightTap(view); onOpenOption(CameraOptionKind.FILTER) }
            ),
            GridParamTile(
                title = "曝光",
                badge = if (evChanged) evText else "±0",
                active = evChanged,
                icon = Icons.Rounded.Exposure,
                onClick = { AppHaptics.lightTap(view); onOpenOption(CameraOptionKind.EV) }
            ),
            GridParamTile(
                title = "快门",
                badge = shutterValue,
                active = shutterValue != "AUTO",
                icon = Icons.Rounded.ShutterSpeed,
                onClick = { AppHaptics.lightTap(view); onOpenOption(CameraOptionKind.SHUTTER) }
            ),
            GridParamTile(
                title = "ISO",
                badge = isoValue,
                active = isoValue != "AUTO",
                customGlyph = "ISO",
                onClick = { AppHaptics.lightTap(view); onOpenOption(CameraOptionKind.ISO) }
            ),
            GridParamTile(
                title = "构图线",
                badge = if (gridEnabled) gridShortLabel else "关",
                active = gridEnabled,
                icon = if (gridEnabled) Icons.Rounded.GridOn else Icons.Rounded.GridOff,
                onClick = { AppHaptics.lightTap(view); onOpenOption(CameraOptionKind.GRID) }
            ),
            GridParamTile(
                title = "水印",
                badge = if (watermarkEnabled) "开" else "关",
                active = watermarkEnabled,
                icon = Icons.Rounded.BrandingWatermark,
                onClick = { AppHaptics.detent(view); onToggleWatermark() }
            )
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp)
                .clip(RoundedCornerShape(32.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color(0xD8252830),
                            Color(0xEE14161B)
                        )
                    )
                )
                .border(1.dp, Color.White.copy(alpha = 0.20f), RoundedCornerShape(32.dp))
                .pointerInput(Unit) {
                    var dragY = 0f
                    detectVerticalDragGestures(
                        onDragStart = { dragY = 0f },
                        onDragEnd = { if (dragY > 45.dp.toPx()) onDismiss() },
                        onVerticalDrag = { change, amount ->
                            change.consume()
                            if (amount > 0) dragY += amount
                        }
                    )
                }
                .padding(horizontal = 18.dp, vertical = 14.dp)
                .testTag("cameraParameters"),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // 顶部拖把条（参考图 3）
            Box(
                modifier = Modifier
                    .width(38.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.42f))
                    .clickable(onClick = onDismiss)
            )
            Spacer(Modifier.height(12.dp))

            // 顶部双胶囊快捷行：画幅比例（含 XPAN 65:24）+ 拍摄引擎（FAST / HQ / 夜景 / 实况 / RAW）
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val aspectActive = aspectSpec != AspectRatioSpec.RATIO_4_3
                val engineActive = engineMode != CaptureEngineMode.STANDARD
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .clip(CircleShape)
                        .background(if (aspectActive) CamGold.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.08f))
                        .border(
                            0.8.dp,
                            if (aspectActive) CamGold.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.14f),
                            CircleShape
                        )
                        .clickable(role = Role.Button) {
                            AppHaptics.lightTap(view)
                            onOpenOption(CameraOptionKind.ASPECT)
                        }
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("画幅", color = Color.White.copy(alpha = 0.72f), fontSize = 11.5.sp)
                    Text(
                        text = aspectSpec.shortLabel,
                        color = if (aspectActive) CamGold else Color.White,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .clip(CircleShape)
                        .background(if (engineActive) CamGold.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.08f))
                        .border(
                            0.8.dp,
                            if (engineActive) CamGold.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.14f),
                            CircleShape
                        )
                        .clickable(role = Role.Button) {
                            AppHaptics.lightTap(view)
                            onOpenOption(CameraOptionKind.ENGINE)
                        }
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("模式", color = Color.White.copy(alpha = 0.72f), fontSize = 11.5.sp)
                    Text(
                        text = engineMode.shortLabel,
                        color = if (engineActive) CamGold else Color.White,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            if (aspectSpec != AspectRatioSpec.RATIO_4_3 && aspectSpec != AspectRatioSpec.FULL) {
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(CircleShape)
                        .background(if (keepOriginal) CamGold.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.05f))
                        .border(
                            0.7.dp,
                            if (keepOriginal) CamGold.copy(alpha = 0.50f) else Color.White.copy(alpha = 0.10f),
                            CircleShape
                        )
                        .clickable(role = Role.Button) {
                            AppHaptics.detent(view)
                            onToggleKeepOriginal()
                        }
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "裁切画幅同时保留未裁切原图",
                        color = Color.White.copy(alpha = 0.78f),
                        fontSize = 11.sp
                    )
                    Text(
                        text = if (keepOriginal) "已开启" else "关闭",
                        color = if (keepOriginal) CamGold else Color.White.copy(alpha = 0.45f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            Spacer(Modifier.height(12.dp))

            // 3×3 宫格
            tiles.chunked(3).forEachIndexed { rowIdx, rowTiles ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    rowTiles.forEach { tile ->
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(16.dp))
                                .clickable(role = Role.Button, onClick = tile.onClick)
                                .padding(vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (tile.active) CamGold.copy(alpha = 0.22f)
                                        else Color.White.copy(alpha = 0.08f)
                                    )
                                    .border(
                                        width = if (tile.active) 1.dp else 0.6.dp,
                                        color = if (tile.active) CamGold.copy(alpha = 0.72f)
                                        else Color.White.copy(alpha = 0.14f),
                                        shape = CircleShape
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                val fg = if (tile.active) CamGold else Color.White
                                when {
                                    tile.isFilterIcon -> TriFilterIcon(tint = fg, size = 24.dp)
                                    tile.customGlyph.isNotEmpty() -> Text(
                                        text = tile.customGlyph,
                                        color = fg,
                                        fontSize = if ('\n' in tile.customGlyph) 11.5.sp else 13.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        textAlign = TextAlign.Center,
                                        lineHeight = 13.sp
                                    )
                                    tile.icon != null -> Icon(
                                        imageVector = tile.icon,
                                        contentDescription = tile.title,
                                        tint = fg,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = tile.title,
                                color = if (tile.active) CamGold else Color.White.copy(alpha = 0.92f),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1
                            )
                            if (tile.badge.isNotEmpty()) {
                                Text(
                                    text = tile.badge,
                                    color = if (tile.active) CamGold.copy(alpha = 0.85f)
                                    else Color.White.copy(alpha = 0.50f),
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
                if (rowIdx < 2) Spacer(Modifier.height(8.dp))
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

// ==================== 6. 底部选项选择显示框（图 4 复刻） ====================

@Composable
internal fun CameraOptionBottomSheet(
    kind: CameraOptionKind?,
    items: List<CameraOptionItem>,
    selectedIndex: Int,
    multiSelectedIndices: Set<Int>? = null,
    multiDisplayTitle: String? = null,
    onSelect: (Int) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current

    AnimatedVisibility(
        visible = kind != null && items.isNotEmpty(),
        enter = fadeIn(tween(160)) + slideInVertically(tween(220, easing = FastOutSlowInEasing)) { it / 2 },
        exit = fadeOut(tween(140)) + slideOutVertically(tween(160)) { it / 2 },
        modifier = modifier
    ) {
        val currentKind = kind ?: return@AnimatedVisibility
        val safeIdx = selectedIndex.coerceIn(0, items.lastIndex.coerceAtLeast(0))
        val activeItem = items.getOrNull(safeIdx) ?: return@AnimatedVisibility
        val isMulti = multiSelectedIndices != null

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color(0xEB22242A),
                            Color(0xF5141519)
                        )
                    )
                )
                .border(0.9.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(28.dp))
                .padding(horizontal = 16.dp, vertical = 14.dp)
                .testTag("cameraOptions"),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // 顶行：左上角圆形 × 关闭按钮 + 居中标题（与图 4 一致）
            Box(Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.12f))
                        .clickable {
                            AppHaptics.lightTap(view)
                            onClose()
                        }
                        .semantics { contentDescription = "关闭选项框" },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }

                Text(
                    text = currentKind.title,
                    color = Color.White.copy(alpha = 0.82f),
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.align(Alignment.Center)
                )
            }

            Spacer(Modifier.height(6.dp))

            // 居中大号当前值（多选构图线时展示叠加组合名称）
            Text(
                text = multiDisplayTitle ?: activeItem.displayValue,
                color = Color.White,
                fontSize = if ((multiDisplayTitle ?: activeItem.displayValue).length > 8) 20.sp else 26.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(Modifier.height(14.dp))

            // 横向选项列表（自动居中滚动到当前选中项）
            val scrollState = rememberScrollState()
            val density = LocalDensity.current
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val cellWidth = if (items.size <= 4) maxWidth / items.size else 74.dp
                val focusPx = with(density) {
                    (cellWidth * (safeIdx + 0.5f) - maxWidth / 2f).roundToPx().coerceAtLeast(0)
                }
                LaunchedEffect(currentKind, safeIdx) {
                    if (!isMulti) scrollState.animateScrollTo(focusPx)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(scrollState)
                        .selectableGroup(),
                    horizontalArrangement = if (items.size <= 4) Arrangement.SpaceEvenly else Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items.forEachIndexed { idx, opt ->
                        val isSel = if (isMulti) idx in multiSelectedIndices!! else idx == safeIdx
                        Box(
                            modifier = Modifier
                                .widthIn(min = if (items.size <= 4) 72.dp else 66.dp)
                                .height(36.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isSel) CamGold.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.05f)
                                )
                                .border(
                                    width = if (isSel) 0.9.dp else 0.dp,
                                    color = if (isSel) CamGold.copy(alpha = 0.72f) else Color.Transparent,
                                    shape = CircleShape
                                )
                                .selectable(isSel, role = if (isMulti) Role.Checkbox else Role.RadioButton) {
                                    AppHaptics.detent(view)
                                    onSelect(idx)
                                }
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = opt.shortLabel,
                                color = if (isSel) CamGold else Color.White.copy(alpha = 0.80f),
                                fontSize = 14.sp,
                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            if (activeItem.description.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = activeItem.description,
                    color = Color.White.copy(alpha = 0.52f),
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 2
                )
            }
        }
    }
}

// ==================== 7. 对焦框与 AE/AF 锁定指示器 ====================

/**
 * 专业相机对焦框与状态指示：
 *  - 单击取景器：弹性缩放对焦框 + 四边刻度 + 合焦轻震，5 秒后平滑恢复连续自动对焦；
 *  - 长按取景器：进入 AE/AF 锁定，顶部显示可点击金色「AE/AF 锁定 · 点此恢复自动」胶囊；
 *  - 手动对焦期间也可随时轻点顶部胶囊一键恢复连续自动对焦（CAF）。
 */
@Composable
internal fun FocusReticleOverlay(
    focusState: CameraFocusUiState?,
    onResetAutoFocus: () -> Unit,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current

    Box(modifier = modifier.fillMaxSize()) {
        if (focusState != null) {
            val scaleAnim = remember(focusState.token) { Animatable(1.34f) }
            val alphaAnim = remember(focusState.token) { Animatable(1f) }

            LaunchedEffect(focusState.token) {
                scaleAnim.snapTo(1.34f)
                alphaAnim.snapTo(1f)
                scaleAnim.animateTo(1.0f, spring(dampingRatio = 0.65f, stiffness = 520f))
            }

            // 未锁定时合焦 2 秒后渐隐；锁定时保持半透常亮提示焦点位置
            LaunchedEffect(focusState.token, focusState.status, focusState.locked) {
                if (focusState.status != FocusStatus.FOCUSING) {
                    kotlinx.coroutines.delay(if (focusState.locked) 1400L else 2000L)
                    alphaAnim.animateTo(
                        targetValue = if (focusState.locked) 0.58f else 0f,
                        animationSpec = tween(320)
                    )
                }
            }

            val boxColor = when (focusState.status) {
                FocusStatus.FAILED -> Color(0xFFFF6B6B)
                FocusStatus.FOCUSED -> CamGold
                FocusStatus.FOCUSING -> CamGold.copy(alpha = 0.92f)
            }

            if (alphaAnim.value > 0.01f) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = alphaAnim.value }
                ) {
                    val half = 34.dp.toPx() * scaleAnim.value
                    val cx = focusState.point.x.coerceIn(half + 6f, (size.width - half - 6f).coerceAtLeast(half))
                    val cy = focusState.point.y.coerceIn(half + 6f, (size.height - half - 6f).coerceAtLeast(half))
                    val left = cx - half
                    val top = cy - half
                    val side = half * 2f
                    val strokeW = (if (focusState.locked) 1.9.dp else 1.5.dp).toPx()

                    // 外框
                    drawRect(
                        color = boxColor,
                        topLeft = Offset(left, top),
                        size = Size(side, side),
                        style = Stroke(width = strokeW)
                    )
                    // 四边居中短刻度（iPhone/莱卡经典对焦框）
                    val tick = 6.dp.toPx()
                    drawLine(boxColor, Offset(cx, top), Offset(cx, top + tick), strokeW)
                    drawLine(boxColor, Offset(cx, top + side), Offset(cx, top + side - tick), strokeW)
                    drawLine(boxColor, Offset(left, cy), Offset(left + tick, cy), strokeW)
                    drawLine(boxColor, Offset(left + side, cy), Offset(left + side - tick, cy), strokeW)
                    // 锁定态补中心微点
                    if (focusState.locked) {
                        drawCircle(boxColor, radius = 2.5.dp.toPx(), center = Offset(cx, cy))
                    }
                }
            }

            // 顶部对焦状态胶囊（手动对焦 / AE·AF 锁定时浮现，点击立刻恢复连续自动对焦）
            val pillLabel = when {
                focusState.locked -> "AE/AF 锁定 · 点此恢复自动"
                focusState.status == FocusStatus.FOCUSING -> "手动对焦中…"
                focusState.status == FocusStatus.FAILED -> "对焦未合焦 · 点此恢复自动"
                else -> "手动对焦 · 点此恢复自动"
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 12.dp)
                    .clip(CircleShape)
                    .background(
                        if (focusState.locked) CamGold.copy(alpha = 0.90f)
                        else Color.Black.copy(alpha = 0.60f)
                    )
                    .border(
                        0.8.dp,
                        if (focusState.locked) CamGold else CamGold.copy(alpha = 0.55f),
                        CircleShape
                    )
                    .clickable(role = Role.Button) {
                        AppHaptics.lightTap(view)
                        onResetAutoFocus()
                    }
                    .padding(horizontal = 12.dp, vertical = 5.dp)
            ) {
                Text(
                    text = pillLabel,
                    color = if (focusState.locked) Color.Black else CamGold,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
        }
    }
}
