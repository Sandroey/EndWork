package com.example.mpfor200.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.mpfor200.imaging.CameraLook
import com.example.mpfor200.imaging.CameraTonePalette
import com.example.mpfor200.ui.haptics.AppHaptics
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

private val PaletteOrange = Color(0xFFF47B20)
private val PaletteGold = Color(0xFFFFD60A)
private val PadMutedLeft = Color(0xFF6A6A70)

internal data class FilterStrengthOption(val label: String, val value: Float)

private val FilterStrengthOptions = listOf(
    FilterStrengthOption("极轻", 0.6f),
    FilterStrengthOption("标准", 1.0f),
    FilterStrengthOption("明显", 1.4f)
)

private fun smoothStep01(t: Float): Float {
    val c = t.coerceIn(0f, 1f)
    return c * c * (3f - 2f * c)
}

/**
 * 滤镜强度选项卡（极轻 / 标准 / 明显），交互与视觉完全复刻底部模式栏 `CameraModeCarouselV2`。
 */
@Composable
internal fun FilterStrengthCarousel(
    strength: Float,
    enabled: Boolean = true,
    onStrengthChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val selectedIndex = FilterStrengthOptions.indices.minByOrNull {
        abs(FilterStrengthOptions[it].value - strength)
    } ?: 1

    val listState = rememberLazyListState(initialFirstVisibleItemIndex = selectedIndex)
    val snapFling = rememberSnapFlingBehavior(lazyListState = listState)
    var lastCommittedIndex by remember { mutableIntStateOf(selectedIndex) }
    var lastHapticIndex by remember { mutableIntStateOf(selectedIndex) }
    var isSyncingExternal by remember { mutableStateOf(false) }

    val centeredIndex by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val items = info.visibleItemsInfo
            if (items.isEmpty()) {
                selectedIndex
            } else {
                val viewportCenter = (info.viewportStartOffset + info.viewportEndOffset) / 2
                items.minByOrNull { item ->
                    abs((item.offset + item.size / 2) - viewportCenter)
                }?.index ?: selectedIndex
            }
        }
    }

    LaunchedEffect(Unit) {
        snapshotFlow { centeredIndex }
            .distinctUntilChanged()
            .collect { idx ->
                if (idx != lastHapticIndex) {
                    lastHapticIndex = idx
                    AppHaptics.microTick(view, intensity = 0.28f)
                }
            }
    }

    LaunchedEffect(listState.isScrollInProgress) {
        if (!listState.isScrollInProgress) {
            if (isSyncingExternal) {
                isSyncingExternal = false
            } else if (centeredIndex != selectedIndex && centeredIndex in FilterStrengthOptions.indices) {
                lastCommittedIndex = centeredIndex
                onStrengthChange(FilterStrengthOptions[centeredIndex].value)
            }
        }
    }

    LaunchedEffect(selectedIndex) {
        if (selectedIndex != lastCommittedIndex) {
            lastCommittedIndex = selectedIndex
            isSyncingExternal = true
            listState.animateScrollToItem(selectedIndex)
            isSyncingExternal = false
        }
    }

    val itemWidth = 60.dp
    val itemSpacing = 2.dp
    val activeTextColor = PaletteGold
    val pillFill = Color(0xCC22242A)
    val pillBorder = Color.White.copy(alpha = 0.16f)

    BoxWithConstraints(
        modifier = modifier
            .height(34.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.48f }
            .testTag("filterStrengthCarousel"),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(itemWidth)
                .height(29.dp)
                .clip(CircleShape)
                .background(pillFill)
                .border(0.8.dp, pillBorder, CircleShape)
        )

        val sidePad = ((maxWidth - itemWidth) / 2).coerceAtLeast(8.dp)
        LazyRow(
            state = listState,
            flingBehavior = snapFling,
            userScrollEnabled = enabled,
            contentPadding = PaddingValues(horizontal = sidePad),
            horizontalArrangement = Arrangement.spacedBy(itemSpacing),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .drawWithContent {
                    drawContent()
                    drawRect(
                        brush = Brush.horizontalGradient(
                            0.0f to Color.Transparent,
                            0.18f to Color.Black,
                            0.82f to Color.Black,
                            1.0f to Color.Transparent
                        ),
                        blendMode = BlendMode.DstIn
                    )
                }
        ) {
            items(FilterStrengthOptions.size, key = { FilterStrengthOptions[it].label }) { index ->
                val option = FilterStrengthOptions[index]
                val isCentered = index == centeredIndex
                val scale by animateFloatAsState(
                    targetValue = if (isCentered) 1.04f else 0.92f,
                    animationSpec = spring(dampingRatio = 0.76f, stiffness = 520f),
                    label = "strength_item_scale"
                )
                val textAlpha by animateFloatAsState(
                    targetValue = if (isCentered) 1f else 0.78f,
                    animationSpec = tween(140),
                    label = "strength_item_alpha"
                )
                Box(
                    modifier = Modifier
                        .width(itemWidth)
                        .height(29.dp)
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            alpha = textAlpha
                        }
                        .clip(CircleShape)
                        .selectable(
                            selected = index == selectedIndex,
                            enabled = enabled,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            role = Role.Tab
                        ) {
                            if (index != selectedIndex) {
                                lastCommittedIndex = index
                                lastHapticIndex = index
                                AppHaptics.microTick(view, intensity = 0.28f)
                                onStrengthChange(option.value)
                            }
                            scope.launch {
                                isSyncingExternal = true
                                listState.animateScrollToItem(index)
                                isSyncingExternal = false
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = option.label,
                        color = if (isCentered) activeTextColor else Color.White.copy(alpha = 0.88f),
                        fontSize = 12.5.sp,
                        fontWeight = if (isCentered) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

/**
 * 底部调色盘卡片（无闪烁丝滑变形 5 联正方形轮播）：
 *  - 所有格位使用同一个 `MorphingSquarePalettePad`，按距离视口中心的连续比例无缝变形缩放与交叉淡入淡出，
 *    完全消除滚动停稳时的组件切换闪烁；
 *  - 实时上报连续滚动进度 `onLiveScrollFraction`，驱动上方三联预览框与下方调色盘 1:1 跟手同步滑动。
 */
@Composable
internal fun CameraTonePaletteCard(
    visible: Boolean,
    looks: List<CameraLook>,
    selectedIndex: Int,
    palette: CameraTonePalette,
    strength: Float,
    strengthEnabled: Boolean,
    previewDragFraction: Float,
    onLiveScrollFraction: (Float) -> Unit,
    onSelectLook: (Int) -> Unit,
    onPaletteChange: (CameraTonePalette) -> Unit,
    onStrengthChange: (Float) -> Unit,
    onReset: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val currentOnLiveScroll by rememberUpdatedState(onLiveScrollFraction)
    val currentOnSelectLook by rememberUpdatedState(onSelectLook)

    AnimatedVisibility(
        visible = visible && looks.isNotEmpty(),
        enter = fadeIn(tween(170)) + slideInVertically(tween(240, easing = FastOutSlowInEasing)) { it },
        exit = fadeOut(tween(140)) + slideOutVertically(tween(180)) { it },
        modifier = modifier
    ) {
        val safeIdx = selectedIndex.coerceIn(0, looks.lastIndex.coerceAtLeast(0))
        val hasResettableChange = !palette.isNeutral || abs(strength - 1f) > 0.05f

        val listState = rememberLazyListState(initialFirstVisibleItemIndex = safeIdx)
        val snapFling = rememberSnapFlingBehavior(lazyListState = listState)
        var lastCommittedIndex by remember { mutableIntStateOf(safeIdx) }
        var lastHapticIndex by remember { mutableIntStateOf(safeIdx) }
        var isSyncingExternal by remember { mutableStateOf(false) }

        val density = LocalDensity.current
        val slotWidth = 96.dp
        val slotSpacing = 6.dp
        val centerPadSize = 124.dp
        val pitchPx = with(density) { (slotWidth + slotSpacing).toPx() }

        // 连续居中项与相对居中项的小数偏移（-0.5..+0.5），用于驱动上方预览实时跟手滑动
        val scrollStateSnapshot by remember(pitchPx) {
            derivedStateOf {
                val info = listState.layoutInfo
                val items = info.visibleItemsInfo
                if (items.isEmpty() || pitchPx <= 1f) {
                    safeIdx to 0f
                } else {
                    val viewportCenter = (info.viewportStartOffset + info.viewportEndOffset) / 2f
                    val nearest = items.minByOrNull { item ->
                        abs((item.offset + item.size / 2f) - viewportCenter)
                    }
                    if (nearest == null) safeIdx to 0f
                    else {
                        val frac = ((nearest.offset + nearest.size / 2f) - viewportCenter) / pitchPx
                        nearest.index to frac.coerceIn(-0.6f, 0.6f)
                    }
                }
            }
        }
        val centeredIndex = scrollStateSnapshot.first

        // 下方 LazyRow 滚动时：把连续偏移同步给上方预览框，并实时切换居中滤镜 + 微震
        LaunchedEffect(Unit) {
            snapshotFlow { listState.isScrollInProgress to scrollStateSnapshot }
                .collect { (scrolling, snap) ->
                    val (idx, frac) = snap
                    if (scrolling && !isSyncingExternal) {
                        currentOnLiveScroll(frac)
                        if (idx != lastHapticIndex) {
                            lastHapticIndex = idx
                            AppHaptics.microTick(view, intensity = 0.28f)
                        }
                        if (idx in looks.indices && idx != lastCommittedIndex) {
                            lastCommittedIndex = idx
                            currentOnSelectLook(idx)
                        }
                    } else if (!scrolling) {
                        currentOnLiveScroll(0f)
                    }
                }
        }

        LaunchedEffect(listState.isScrollInProgress) {
            if (!listState.isScrollInProgress) {
                if (isSyncingExternal) {
                    isSyncingExternal = false
                } else if (centeredIndex != safeIdx && centeredIndex in looks.indices) {
                    lastCommittedIndex = centeredIndex
                    currentOnSelectLook(centeredIndex)
                }
            }
        }

        // 外部（上方预览框滑动/点击）切换滤镜时平滑同步居中，绝不打断用户正在进行的下方滑动
        LaunchedEffect(safeIdx) {
            if (!listState.isScrollInProgress && safeIdx != centeredIndex) {
                lastCommittedIndex = safeIdx
                lastHapticIndex = safeIdx
                isSyncingExternal = true
                listState.animateScrollToItem(safeIdx)
                isSyncingExternal = false
            } else {
                lastCommittedIndex = safeIdx
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp)
                .clip(RoundedCornerShape(26.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color(0xF51E1F25),
                            Color(0xFC101115)
                        )
                    )
                )
                .border(0.9.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(26.dp))
                .padding(top = 12.dp, bottom = 14.dp)
                .testTag("cameraTonePalette"),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .height(36.dp)
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.11f))
                        .clickable {
                            AppHaptics.lightTap(view)
                            onClose()
                        }
                        .semantics { contentDescription = "关闭调色盘" },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(17.dp)
                    )
                }

                FilterStrengthCarousel(
                    strength = strength,
                    enabled = strengthEnabled,
                    onStrengthChange = onStrengthChange,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .width(192.dp)
                )

                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .clip(CircleShape)
                        .background(
                            if (hasResettableChange) PaletteOrange.copy(alpha = 0.18f)
                            else Color.White.copy(alpha = 0.08f)
                        )
                        .border(
                            0.8.dp,
                            if (hasResettableChange) PaletteOrange.copy(alpha = 0.65f)
                            else Color.White.copy(alpha = 0.12f),
                            CircleShape
                        )
                        .clickable {
                            AppHaptics.detent(view)
                            onReset()
                        }
                        .padding(horizontal = 11.dp, vertical = 6.dp)
                        .semantics { contentDescription = "重置调色盘" },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "重置",
                        color = if (hasResettableChange) PaletteOrange else Color.White.copy(alpha = 0.56f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            // 正方形调色盘 5 联轮播条：丝滑平滑插值 + 零闪烁单组件变形
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(144.dp)
                    .testTag("tonePaletteCarousel"),
                contentAlignment = Alignment.Center
            ) {
                val sidePad = ((maxWidth - slotWidth) / 2).coerceAtLeast(16.dp)
                val externalShiftPx = if (!listState.isScrollInProgress) previewDragFraction * pitchPx else 0f

                LazyRow(
                    state = listState,
                    flingBehavior = snapFling,
                    contentPadding = PaddingValues(horizontal = sidePad),
                    horizontalArrangement = Arrangement.spacedBy(slotSpacing),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                        .drawWithContent {
                            drawContent()
                            drawRect(
                                brush = Brush.horizontalGradient(
                                    0.0f to Color.Transparent,
                                    0.07f to Color.Black,
                                    0.93f to Color.Black,
                                    1.0f to Color.Transparent
                                ),
                                blendMode = BlendMode.DstIn
                            )
                        }
                ) {
                    items(looks.size, key = { looks[it].id }) { index ->
                        val look = looks[index]
                        val signedDist by remember(index, pitchPx) {
                            derivedStateOf {
                                val info = listState.layoutInfo
                                val viewportCenter = (info.viewportStartOffset + info.viewportEndOffset) / 2f
                                val item = info.visibleItemsInfo.firstOrNull { it.index == index }
                                val baseDist = if (item == null || pitchPx <= 1f) {
                                    (index - safeIdx).toFloat()
                                } else {
                                    ((item.offset + item.size / 2f) - viewportCenter) / pitchPx
                                }
                                if (!listState.isScrollInProgress) baseDist + previewDragFraction else baseDist
                            }
                        }
                        val absDist = abs(signedDist)
                        val centerFocus = (1f - smoothStep01(absDist)).coerceIn(0f, 1f)

                        // 以完整中心尺寸 124dp 原生排版并向下缩放：中心 1.00 (124dp) → 邻近 0.613 (76dp) → 外侧 0.516 (64dp)
                        // 避免外层 slotWidth(96dp) 在 alpha<1 离屏合成时把放大后的中心调色盘左右裁切
                        val itemScale = when {
                            absDist <= 1f -> 1.0f - 0.387f * smoothStep01(absDist)
                            absDist <= 2f -> 0.613f - 0.097f * smoothStep01(absDist - 1f)
                            else -> 0.50f
                        }
                        // 连续平滑间距补偿：消除 dist=1 处折点，让所有卡片滑入滑出毫无顿挫
                        val packShiftDp = when {
                            absDist <= 1f -> 7f * smoothStep01(absDist)
                            absDist <= 2f -> 7f - 24f * smoothStep01(absDist - 1f)
                            else -> -17f - 18f * (absDist - 2f)
                        }
                        val sign = if (signedDist >= 0f) 1f else -1f
                        val packShiftPx = with(density) { packShiftDp.dp.toPx() } * sign
                        val itemAlpha = when {
                            absDist <= 1f -> 1f - 0.14f * smoothStep01(absDist)
                            absDist <= 2f -> 0.86f - 0.24f * smoothStep01(absDist - 1f)
                            else -> 0.52f
                        }
                        val z = when {
                            absDist < 0.5f -> 3f
                            absDist < 1.5f -> 2f
                            else -> 1f
                        }
                        val canDrag2d = centerFocus > 0.86f && !listState.isScrollInProgress

                        Box(
                            modifier = Modifier
                                .zIndex(z)
                                .width(slotWidth)
                                .height(144.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            MorphingSquarePalettePad(
                                look = look,
                                palette = if (index == safeIdx) palette else CameraTonePalette.Neutral,
                                centerFocus = centerFocus,
                                interactive = canDrag2d,
                                onSelectSelf = {
                                    if (index != safeIdx) {
                                        AppHaptics.microTick(view, intensity = 0.28f)
                                    }
                                    scope.launch {
                                        listState.animateScrollToItem(index)
                                    }
                                },
                                onPaletteChange = onPaletteChange,
                                modifier = Modifier
                                    .requiredSize(centerPadSize)
                                    .graphicsLayer {
                                        translationX = packShiftPx + externalShiftPx
                                        scaleX = itemScale
                                        scaleY = itemScale
                                        alpha = itemAlpha
                                    }
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 统一的 1:1 正方形调色盘单元：
 * 居中态（`centerFocus = 1`）与侧边态（`centerFocus = 0`）平滑交叉淡入淡出，无组件销毁重建闪烁。
 */
@Composable
private fun MorphingSquarePalettePad(
    look: CameraLook,
    palette: CameraTonePalette,
    centerFocus: Float,
    interactive: Boolean,
    onSelectSelf: () -> Unit,
    onPaletteChange: (CameraTonePalette) -> Unit,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current
    val density = LocalDensity.current
    val padPx = with(density) { 13.dp.toPx() }
    val moveSlopPx = with(density) { 5.dp.toPx() }

    val currentPalette by rememberUpdatedState(palette)
    val currentOnChange by rememberUpdatedState(onPaletteChange)
    val accent = Color(CameraTonePalette.padAccentArgb(look.id))

    var pressed by remember { mutableStateOf(false) }
    val pressAnim by animateFloatAsState(
        targetValue = if (pressed && interactive) 1f else 0f,
        animationSpec = if (pressed) {
            spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium)
        } else {
            tween(220, easing = FastOutSlowInEasing)
        },
        label = "morphPadPress"
    )
    val smoothColor by animateFloatAsState(
        targetValue = palette.color.toFloat(),
        animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow),
        label = "morphPadX"
    )
    val smoothTone by animateFloatAsState(
        targetValue = palette.tone.toFloat(),
        animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow),
        label = "morphPadY"
    )
    var lastTapTime by remember { mutableLongStateOf(0L) }
    val shape = RoundedCornerShape(13.dp)

    val axisAlpha = ((centerFocus - 0.35f) / 0.65f).coerceIn(0f, 1f)
    val nameAlpha = (1f - centerFocus * 1.55f).coerceIn(0f, 1f)

    val gestureMod = if (interactive) {
        Modifier
            .testTag("tonePalettePad")
            .semantics { contentDescription = "二维调色盘，上下调节明暗，左右调节色彩深浅，双击复位" }
            .pointerInput(padPx, moveSlopPx) {
                fun updateFromOffset(pos: Offset) {
                    val innerW = (size.width - padPx * 2f).coerceAtLeast(1f)
                    val innerH = (size.height - padPx * 2f).coerceAtLeast(1f)
                    val fx = ((pos.x - padPx) / innerW).coerceIn(0f, 1f)
                    val fy = ((pos.y - padPx) / innerH).coerceIn(0f, 1f)
                    val nextColor = CameraTonePalette.snapAxis((fx * 200f).roundToInt() - 100)
                    val nextTone = CameraTonePalette.snapAxis(100 - (fy * 200f).roundToInt())
                    val prev = currentPalette
                    if (nextColor != prev.color || nextTone != prev.tone) {
                        val snappedToAxis = (nextColor == 0 && prev.color != 0) ||
                            (nextTone == 0 && prev.tone != 0)
                        if (snappedToAxis) AppHaptics.detent(view)
                        currentOnChange(CameraTonePalette(tone = nextTone, color = nextColor))
                    }
                }

                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    val startPos = down.position
                    var moved = false
                    pressed = true
                    updateFromOffset(startPos)

                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val change = event.changes.firstOrNull { it.id == down.id }
                            ?: event.changes.firstOrNull()
                            ?: break
                        if (!change.pressed) {
                            change.consume()
                            val upTime = change.uptimeMillis
                            if (!moved && upTime - lastTapTime in 1L..320L) {
                                AppHaptics.confirm(view)
                                if (!currentPalette.isNeutral) {
                                    currentOnChange(CameraTonePalette.Neutral)
                                }
                                lastTapTime = 0L
                            } else {
                                lastTapTime = if (moved) 0L else upTime
                            }
                            break
                        }
                        val pos = change.position
                        if (!moved && (abs(pos.x - startPos.x) > moveSlopPx || abs(pos.y - startPos.y) > moveSlopPx)) {
                            moved = true
                        }
                        change.consume()
                        updateFromOffset(pos)
                    }
                    pressed = false
                }
            }
    } else {
        Modifier
            .clickable(onClick = onSelectSelf)
            .semantics { contentDescription = "切换到滤镜 ${look.label}" }
    }

    Box(
        modifier = modifier
            .clip(shape)
            .border(
                width = (1.0f + 0.3f * centerFocus).dp,
                color = Color.White.copy(alpha = 0.28f + 0.22f * centerFocus),
                shape = shape
            )
            .then(gestureMod)
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            drawRect(brush = Brush.horizontalGradient(listOf(PadMutedLeft, accent)))
            drawRect(
                brush = Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to Color(0x74FFFFFF),
                        0.5f to Color.Transparent,
                        1.0f to Color(0xA6000000)
                    )
                )
            )

            val innerW = (w - padPx * 2f).coerceAtLeast(1f)
            val innerH = (h - padPx * 2f).coerceAtLeast(1f)
            val kx = padPx + innerW * (smoothColor + 100f) / 200f
            val ky = padPx + innerH * (100f - smoothTone) / 200f

            val grid = 7
            val stepX = innerW / (grid - 1)
            val stepY = innerH / (grid - 1)
            val focusRadius = (19.5f + pressAnim * 11.5f).dp.toPx()
            val focusR2 = focusRadius * focusRadius
            val baseDotR = 1.18.dp.toPx()

            for (row in 0 until grid) {
                val dy = padPx + row * stepY
                val distY = dy - ky
                val onRow = abs(distY) < stepY * 0.5f
                for (col in 0 until grid) {
                    val dx = padPx + col * stepX
                    val distX = dx - kx
                    val normD2 = (distX * distX + distY * distY) / focusR2
                    val gauss = if (normD2 > 9f) 0f else exp(-normD2.toDouble()).toFloat()
                    val onCross = onRow || abs(distX) < stepX * 0.5f

                    var dotAlpha = 0.30f + axisAlpha * gauss * 0.65f * (0.40f + pressAnim * 0.60f)
                    if (onCross && axisAlpha > 0.01f) {
                        dotAlpha = maxOf(dotAlpha, 0.30f + 0.34f * axisAlpha)
                    }
                    dotAlpha = dotAlpha.coerceIn(0f, 1f)

                    val dotR = baseDotR *
                        (1f + axisAlpha * 1.55f * gauss * (0.35f + pressAnim * 0.65f)) *
                        (1f + if (onCross) 0.2f * axisAlpha else 0f)

                    drawCircle(
                        color = Color.White.copy(alpha = dotAlpha),
                        radius = dotR,
                        center = Offset(dx, dy)
                    )
                }
            }

            if (axisAlpha > 0.02f) {
                val thumbR = (3.9f + pressAnim * 5.4f).dp.toPx()
                val pClamped = pressAnim.coerceIn(0f, 1f) * axisAlpha
                if (pClamped > 0.01f) {
                    drawCircle(
                        color = Color.White.copy(alpha = (34f / 255f) * pClamped),
                        radius = thumbR * 2.2f,
                        center = Offset(kx, ky)
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = (56f / 255f) * pClamped),
                        radius = thumbR * 1.55f,
                        center = Offset(kx, ky)
                    )
                }
                drawCircle(
                    color = Color.White.copy(alpha = axisAlpha),
                    radius = thumbR,
                    center = Offset(kx, ky)
                )
            }
        }

        // 居中时平滑淡入的方向标签
        if (axisAlpha > 0.02f) {
            val labelColor = Color.White.copy(alpha = 0.76f * axisAlpha)
            Text("明亮", color = labelColor, fontSize = 9.5.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 3.dp))
            Text("暗", color = labelColor, fontSize = 9.5.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 3.dp))
            Text("浅淡", color = labelColor, fontSize = 9.5.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.align(Alignment.CenterStart).padding(start = 4.dp))
            Text("深", color = labelColor, fontSize = 9.5.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 4.dp))
        }

        // 侧边态平滑淡出的滤镜名称标签
        if (nameAlpha > 0.02f) {
            Text(
                text = look.label,
                color = Color.White.copy(alpha = 0.94f * nameAlpha),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 6.dp, vertical = 6.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.42f * nameAlpha))
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            )
        }
    }
}

/**
 * 滤镜模式左右两侧露出的侧边预览框（实时镜像画面 + 对应邻近滤镜色彩矩阵 + 顶部滤镜名）。
 */
@Composable
internal fun SideFilterPreviewCard(
    look: CameraLook,
    snapshot: ImageBitmap?,
    matrixArray: FloatArray?,
    alignRightEdge: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val (topHex, bottomHex) = remember(look.id) { CameraTonePalette.barGradientArgb(look.id) }
    val shape = RoundedCornerShape(20.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Color(topHex).copy(alpha = 0.45f), Color(bottomHex).copy(alpha = 0.72f))))
            .border(0.8.dp, Color.White.copy(alpha = 0.24f), shape)
            .clickable(onClick = onClick)
            .semantics { contentDescription = "切换到滤镜 ${look.label}" }
    ) {
        if (snapshot != null) {
            val filter = remember(matrixArray) {
                matrixArray?.let { ColorFilter.colorMatrix(ColorMatrix(it)) }
            }
            Image(
                bitmap = snapshot,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                colorFilter = filter,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.16f))
            )
        }
        Text(
            text = look.label,
            color = Color.White.copy(alpha = 0.92f),
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(if (alignRightEdge) Alignment.TopEnd else Alignment.TopStart)
                .padding(horizontal = 8.dp, vertical = 10.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.46f))
                .padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

/**
 * 滤镜页专用拍照按钮（置于卡片上方、预览框靠下方居中）。
 */
@Composable
internal fun FilterModeShutterButton(
    capturing: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current
    val innerSize by animateDpAsState(
        targetValue = if (capturing) 34.dp else 46.dp,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 520f),
        label = "filterShutterInner"
    )
    Box(
        modifier = modifier
            .size(60.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.36f }
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.26f))
            .border(2.5.dp, Color.White, CircleShape)
            .clickable(enabled = enabled) {
                AppHaptics.confirm(view)
                onClick()
            }
            .semantics { contentDescription = "拍照" },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(innerSize)
                .clip(CircleShape)
                .background(Color.White)
        )
    }
}
