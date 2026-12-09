package com.example.mpfor200.screens.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.background
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.Image
import com.example.mpfor200.imaging.EditParams
import com.example.mpfor200.imaging.EditPreset
import com.example.mpfor200.imaging.EditPresetStore
import com.example.mpfor200.imaging.HslBand
import com.example.mpfor200.imaging.HslParams
import com.example.mpfor200.imaging.PhotoEditor
import com.example.mpfor200.imaging.PhotoStyle
import com.example.mpfor200.imaging.FilterProcessor
import android.graphics.Bitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * iPhone 相册风格的编辑器。
 *
 * 交互骨架照抄 iOS 相册编辑：
 *   顶部 取消 / 完成，中间一排撤销重做与自动，图片下方是参数图标行 + 刻度滑杆，
 *   底部四个标签（调整 / 滤镜 / 裁剪 / 预设）。
 *
 * 为什么不用 Material 的 Slider：
 *   iOS 的刻度尺滑杆反馈更细（能看到 0 点在哪、拖了多远），而且点击空白可微调。
 *   这里用 Canvas 自绘刻度 + 拖动，视觉上与参考图一致。
 */
/** 一次预览渲染请求：参数 + 当前页签（裁剪页要特殊处理）。 */
private data class RenderRequest(val params: EditParams, val tab: EditorTab)
private val Ink = Color(0xFF111111)
private val InkSoft = Color(0xFF8A8A8E)
private val Paper = Color(0xFFFFFFFF)
private val Hair = Color(0xFFE5E5EA)
private val Accent = Color(0xFFF2C200)      // iOS 的完成按钮黄
private val TrackBg = Color(0xFFF2F2F7)

enum class EditorTab(val label: String) {
    ADJUST("调整"), FILTER("滤镜"), CROP("裁剪"), PRESET("预设")
}

/** 一个可调参数的定义。 */
private class AdjustItem(
    val label: String,
    val glyph: String,
    val get: (EditParams) -> Float,
    val set: (EditParams, Float) -> EditParams
)

private val ADJUST_ITEMS: List<AdjustItem> = listOf(
    AdjustItem("曝光", "曝", { it.exposure }, { p, v -> p.copy(exposure = v) }),
    AdjustItem("鲜明度", "鲜", { it.brilliance }, { p, v -> p.copy(brilliance = v) }),
    AdjustItem("高光", "高", { it.highlights }, { p, v -> p.copy(highlights = v) }),
    AdjustItem("阴影", "阴", { it.shadows }, { p, v -> p.copy(shadows = v) }),
    AdjustItem("亮度", "亮", { it.brightness }, { p, v -> p.copy(brightness = v) }),
    AdjustItem("对比度", "对", { it.contrast }, { p, v -> p.copy(contrast = v) }),
    AdjustItem("黑点", "黑", { it.blackPoint }, { p, v -> p.copy(blackPoint = v) }),
    AdjustItem("饱和度", "饱", { it.saturation }, { p, v -> p.copy(saturation = v) }),
    AdjustItem("自然饱和度", "自", { it.vibrance }, { p, v -> p.copy(vibrance = v) }),
    AdjustItem("色温", "温", { it.warmth }, { p, v -> p.copy(warmth = v) }),
    AdjustItem("色调", "调", { it.tint }, { p, v -> p.copy(tint = v) }),
    AdjustItem("清晰度", "清", { it.definition }, { p, v -> p.copy(definition = v) }),
    AdjustItem("锐度", "锐", { it.sharpness }, { p, v -> p.copy(sharpness = v) }),
    AdjustItem("降噪", "降", { it.noiseReduction }, { p, v -> p.copy(noiseReduction = v) }),
    AdjustItem("晕影", "晕", { it.vignette }, { p, v -> p.copy(vignette = v) })
)

private val ASPECTS = listOf(
    0f to "原始",
    1f to "1:1",
    9f / 16f to "9:16",
    4f / 5f to "4:5",
    4f / 3f to "4:3",
    3f / 2f to "3:2",
    16f / 9f to "16:9"
)

@Composable
fun PhotoEditorScreen(
    previewSource: Bitmap,
    initial: EditParams,
    onCancel: () -> Unit,
    onDone: (EditParams) -> Unit
) {
    val ctx = LocalContext.current

    var params by remember { mutableStateOf(initial) }
    var tab by remember { mutableStateOf(EditorTab.ADJUST) }
    var activeAdjust by remember { mutableStateOf(0) }
    var hslMode by remember { mutableStateOf(false) }
    var hslBand by remember { mutableStateOf(0) }

    // 拖拽裁剪框时不能每帧都压栈，否则撤销要点几十次。
    // 拖动开始时记下基准，抬手时才入历史。
    var cropUndoBase by remember { mutableStateOf<EditParams?>(null) }

    val undoStack = remember { mutableStateListOf<EditParams>() }
    val redoStack = remember { mutableStateListOf<EditParams>() }

    fun commit(next: EditParams, record: Boolean = true) {
        if (next == params) return
        if (record) {
            undoStack.add(params)
            if (undoStack.size > 30) undoStack.removeAt(0)
            redoStack.clear()
        }
        params = next
    }

    // ---- 预览渲染：防抖 + 后台线程 ----
    var previewBmp by remember { mutableStateOf(previewSource) }

    // ---- 预览渲染：合并请求 + 只取最新 ----
    //
    // 之前用 `LaunchedEffect(params) { delay(45); render() }`，问题是：
    // 拖动时事件间隔远小于 45ms，每次 params 变化都会把上一个协程【取消】掉，
    // 于是整个拖动过程中一次渲染都跑不完，画面要等松手（或下一次重组）才跳变。
    //
    // 改成 StateFlow + conflate：渲染不会被取消，新值到来时把队列里积压的
    // 中间值丢掉，只保留最后一个。效果是「一边拖一边刷新」。
    val renderReq = remember { MutableStateFlow(RenderRequest(params, tab)) }
    LaunchedEffect(Unit) {
        snapshotFlow { RenderRequest(params, tab) }.collect { renderReq.value = it }
    }
    LaunchedEffect(Unit) {
        // StateFlow 天生合并：渲染忙的时候，中间值自动被丢掉，只保留最后一个，
        // 而且不会取消正在跑的那次渲染（这正是我们要的「边拖边刷新」）。
        renderReq.collect { req ->
            // 裁剪页要看到【整张】图才能拖框，所以这里临时把裁剪矩形还原成全图
            val rp = if (req.tab == EditorTab.CROP) {
                req.params.copy(cropL = 0f, cropT = 0f, cropR = 1f, cropB = 1f)
            } else req.params

            previewBmp = if (rp.isNeutral()) {
                previewSource
            } else {
                withContext(Dispatchers.Default) { PhotoEditor.renderPreview(previewSource, rp) }
            }
        }
    }

    // ---- 滤镜缩略图：只算一次 ----
    val filterThumbs = remember(previewSource) {
        val small = Bitmap.createScaledBitmap(
            previewSource,
            (previewSource.width * 120f / maxOf(previewSource.width, previewSource.height)).toInt().coerceAtLeast(1),
            (previewSource.height * 120f / maxOf(previewSource.width, previewSource.height)).toInt().coerceAtLeast(1),
            true
        )
        PhotoStyle.ALL.map { style ->
            runCatching { FilterProcessor.apply(small, style, style.defaultStrength) }.getOrNull()
        }
    }

    // 预设列表要跟着「增删」刷新，只依赖 params 不够（保存时 params 没变）
    var presetVersion by remember { mutableStateOf(0) }
    val userPresets = remember(presetVersion) { EditPresetStore.userPresets(ctx) }

    // enableEdgeToEdge 之后内容会画到状态栏/导航栏底下，必须自己让出系统栏，
    // 否则「取消」「完成」会和状态栏时间重叠
    Column(Modifier.fillMaxSize().background(Paper).systemBarsPadding()) {

        // ==================== 顶部栏 ====================
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "取消", color = Ink, fontSize = 16.sp,
                modifier = Modifier.clickable { onCancel() }.padding(4.dp)
            )
            Spacer(Modifier.weight(1f))
            Text(
                when (tab) {
                    EditorTab.ADJUST -> if (hslMode) "HSL · ${HslParams.HUES[hslBand].second}" else "调整"
                    EditorTab.FILTER -> "滤镜"
                    EditorTab.CROP -> "裁剪"
                    EditorTab.PRESET -> "预设"
                },
                color = InkSoft, fontSize = 13.sp, fontWeight = FontWeight.Medium
            )
            Spacer(Modifier.weight(1f))
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Accent)
                    .clickable { onDone(params) }
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                Text("完成", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        // ==================== 第二行：按页签切换 ====================
        // 裁剪页放旋转/翻转/还原（参考 iOS 的位置），其他页放撤销/自动/重置。
        // 两套控件不能同时堆在一行：9 个按钮在 360dp 宽下会被挤出屏幕。
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (tab == EditorTab.CROP) {
                IconPill("↺", enabled = true) {
                    commit(params.copy(rotation = (params.rotation + 270) % 360))
                }
                Spacer(Modifier.width(6.dp))
                IconPill("⇋", enabled = true) {
                    commit(params.copy(flipH = !params.flipH))
                }
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(TrackBg)
                        .clickable {
                            commit(
                                params.copy(
                                    rotation = 0, flipH = false, flipV = false,
                                    cropL = 0f, cropT = 0f, cropR = 1f, cropB = 1f
                                )
                            )
                        }
                        .padding(horizontal = 16.dp, vertical = 7.dp)
                ) {
                    Text("还原", color = Ink, fontSize = 13.sp)
                }
                Spacer(Modifier.weight(1f))
                IconPill("⇅", enabled = true) {
                    commit(params.copy(flipV = !params.flipV))
                }
                Spacer(Modifier.width(6.dp))
                IconPill("↷", enabled = true) {
                    commit(params.copy(rotation = (params.rotation + 90) % 360))
                }
            } else {
                IconPill("↶", enabled = undoStack.isNotEmpty()) {
                    val prev = undoStack.removeAt(undoStack.lastIndex)
                    redoStack.add(params)
                    params = prev
                }
                Spacer(Modifier.width(8.dp))
                IconPill("↷", enabled = redoStack.isNotEmpty()) {
                    val next = redoStack.removeAt(redoStack.lastIndex)
                    undoStack.add(params)
                    params = next
                }
                Spacer(Modifier.weight(1f))
                IconPill("ⓐ", enabled = true) {
                    commit(autoParams(previewSource, params))
                }
                Spacer(Modifier.width(8.dp))
                IconPill("↺", enabled = !params.isNeutral()) {
                    commit(params.resetColor())
                }
            }
        }

        // ==================== 预览 ====================
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            if (tab == EditorTab.CROP) {
                CropEditor(
                    bitmap = previewBmp,
                    rect = floatArrayOf(params.cropL, params.cropT, params.cropR, params.cropB),
                    onRectChange = { r ->
                        if (cropUndoBase == null) cropUndoBase = params
                        params = params.copy(cropL = r[0], cropT = r[1], cropR = r[2], cropB = r[3])
                    },
                    onDragEnd = {
                        cropUndoBase?.let {
                            undoStack.add(it)
                            if (undoStack.size > 30) undoStack.removeAt(0)
                            redoStack.clear()
                        }
                        cropUndoBase = null
                    },
                    // 四周留出足够的手势空间：图片贴边时四角几乎没法按到，
                    // 也被系统边缘手势抢。缩一点、往中间靠，拖拽才顺手。
                    //
                    // systemGestureExclusion 必须加在【整块预览区】上，而不只是图片框：
                    // 图片缩小后四周留白不再被图片覆盖，手指起手落在留白里
                    // 仍然会被系统当成边缘返回手势（上一版就是这么被退出去的）。
                    modifier = Modifier
                        .fillMaxSize()
                        .systemGestureExclusion()
                        .padding(horizontal = 30.dp, vertical = 24.dp)
                )
            } else {
                Image(
                    bitmap = previewBmp.asImageBitmap(),
                    contentDescription = "编辑预览",
                    modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                    contentScale = ContentScale.Fit
                )
            }
            // 数值徽标：只在调整页显示，和 iOS 一样浮在图片底部
            if (tab == EditorTab.ADJUST && !hslMode) {
                val item = ADJUST_ITEMS[activeAdjust]
                ValueBadge(item.get(params).toInt().toString())
            }
        }

        // ==================== 面板 ====================
        when (tab) {
            EditorTab.ADJUST -> {
                if (hslMode) {
                    HslPanel(
                        hsl = params.hsl,
                        band = hslBand,
                        onBand = { hslBand = it },
                        onChange = { commit(params.copy(hsl = it)) }
                    )
                } else {
                    AdjustPanel(
                        params = params,
                        active = activeAdjust,
                        onSelect = { activeAdjust = it },
                        onHsl = { hslMode = true },
                        onChange = { commit(it(params)) }
                    )
                }
            }

            EditorTab.FILTER -> FilterPanel(
                thumbs = filterThumbs,
                params = params,
                onChange = { committed -> commit(committed) }
            )

            EditorTab.CROP -> CropPanel(
                params = params,
                imageW = PhotoEditor.rotatedSize(previewSource.width, previewSource.height, params.rotation).first,
                imageH = PhotoEditor.rotatedSize(previewSource.width, previewSource.height, params.rotation).second,
                onChange = { commit(it) }
            )

            EditorTab.PRESET -> PresetPanel(
                presets = EditPresetStore.BUILTIN + userPresets,
                userNames = userPresets.map { it.name }.toSet(),
                current = params,
                onApply = { commit(it) },
                onSave = { name ->
                    EditPresetStore.save(ctx, name, params)
                    presetVersion++
                },
                onDelete = { name ->
                    EditPresetStore.delete(ctx, name)
                    presetVersion++
                }
            )
        }

        // ==================== 底部标签 ====================
        Row(
            Modifier.fillMaxWidth().padding(vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            EditorTab.entries.forEach { t ->
                BottomTab(
                    label = t.label,
                    selected = tab == t,
                    onClick = {
                        tab = t
                        hslMode = false
                    }
                )
            }
        }
    }
}

// ==================== 调整面板 ====================

@Composable
private fun AdjustPanel(
    params: EditParams,
    active: Int,
    onSelect: (Int) -> Unit,
    onHsl: () -> Unit,
    onChange: ((EditParams) -> EditParams) -> Unit
) {
    val item = ADJUST_ITEMS[active.coerceIn(ADJUST_ITEMS.indices)]
    Column {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            itemsIndexed(ADJUST_ITEMS) { index, it ->
                ParamIcon(
                    glyph = it.glyph,
                    label = it.label,
                    selected = index == active,
                    touched = it.get(params) != 0f,
                    onClick = { onSelect(index) }
                )
            }
            item {
                ParamIcon(
                    glyph = "H",
                    label = "HSL",
                    selected = false,
                    touched = !params.hsl.isNeutral(),
                    onClick = onHsl
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        RulerSlider(
            value = item.get(params),
            onChange = { v -> onChange { p -> item.set(p, v) } }
        )
    }
}

@Composable
private fun HslPanel(
    hsl: HslParams,
    band: Int,
    onBand: (Int) -> Unit,
    onChange: (HslParams) -> Unit
) {
    val current = hsl.band(band)
    var sub by remember { mutableStateOf(0) }   // 0 色相 1 饱和度 2 明度

    Column {
        // 色相带选择
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            itemsIndexed(HslParams.HUES) { i, (hue, name) ->
                val selected = i == band
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.clickable { onBand(i) }
                ) {
                    Box(
                        Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(hsvColor(hue.toFloat()))
                            .border(
                                width = if (selected) 2.dp else 0.dp,
                                color = if (selected) Ink else Color.Transparent,
                                shape = CircleShape
                            )
                    )
                    Text(name, fontSize = 10.sp, color = if (selected) Ink else InkSoft)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        // 三个子参数
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("色相", "饱和度", "明度").forEachIndexed { i, label ->
                SubChip(label, i == sub) { sub = i }
            }
        }
        Spacer(Modifier.height(4.dp))
        val value = when (sub) {
            0 -> current.hue
            1 -> current.saturation
            else -> current.luminance
        }
        RulerSlider(
            value = value,
            onChange = { v ->
                val nb = when (sub) {
                    0 -> current.copy(hue = v)
                    1 -> current.copy(saturation = v)
                    else -> current.copy(luminance = v)
                }
                onChange(hsl.withBand(band, nb))
            }
        )
    }
}

// ==================== 裁剪框（可自由拖拽） ====================

/** 拖拽命中的部位。 */
private enum class CropHandle { NONE, MOVE, TL, TR, BL, BR, TOP, BOTTOM, LEFT, RIGHT }

/**
 * 可自由拖拽的裁剪框。
 *
 * 交互照 iOS：四角可拉、四边可推、框内可整体移动，框外压暗并画三分线。
 * 画面按原始比例居中显示，框的坐标全部用归一化值保存，
 * 因此换屏幕尺寸、换图片分辨率都不会错位。
 */
@Composable
private fun CropEditor(
    bitmap: Bitmap,
    rect: FloatArray,
    onRectChange: (FloatArray) -> Unit,
    onDragEnd: () -> Unit,
    modifier: Modifier = Modifier
) {
    val latestRect by rememberUpdatedState(rect)
    val latestOnChange by rememberUpdatedState(onRectChange)
    val latestOnEnd by rememberUpdatedState(onDragEnd)

    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    val handle = remember { mutableStateOf(CropHandle.NONE) }

    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val imgW = bitmap.width.coerceAtLeast(1)
        val imgH = bitmap.height.coerceAtLeast(1)
        val scale = minOf(maxWidth.value / imgW, maxHeight.value / imgH)
        val dw = (imgW * scale).dp
        val dh = (imgH * scale).dp

        Box(
            Modifier
                .size(dw, dh)
                // 裁剪框贴着画面边缘，拖角落时会被系统的「边缘返回手势」抢走
                // （真机表现：一拖就退回上一页）。这里把这块区域从系统手势里排除。
                .systemGestureExclusion()
                .onSizeChanged { boxSize = it }
        ) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "裁剪预览",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit
            )

            Canvas(
                Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { offset ->
                                handle.value = hitTest(offset, latestRect, size.width.toFloat(), size.height.toFloat())
                            },
                            onDragEnd = {
                                handle.value = CropHandle.NONE
                                latestOnEnd()
                            },
                            onDragCancel = {
                                handle.value = CropHandle.NONE
                                latestOnEnd()
                            },
                            onDrag = { change, drag ->
                                change.consume()
                                val w = size.width.toFloat()
                                val h = size.height.toFloat()
                                if (w <= 0f || h <= 0f) return@detectDragGestures
                                if (handle.value == CropHandle.NONE) return@detectDragGestures
                                latestOnChange(
                                    applyDrag(latestRect, handle.value, drag.x / w, drag.y / h)
                                )
                            }
                        )
                    }
            ) {
                val w = size.width
                val h = size.height
                val l = latestRect[0].coerceIn(0f, 1f) * w
                val t = latestRect[1].coerceIn(0f, 1f) * h
                val r = latestRect[2].coerceIn(0f, 1f) * w
                val b = latestRect[3].coerceIn(0f, 1f) * h

                // 框外压暗（画四块，避免用 blend mode）
                val mask = Color.Black.copy(alpha = 0.55f)
                drawRect(mask, Offset(0f, 0f), Size(w, t))
                drawRect(mask, Offset(0f, b), Size(w, h - b))
                drawRect(mask, Offset(0f, t), Size(l, b - t))
                drawRect(mask, Offset(r, t), Size(w - r, b - t))

                // 三分线
                val grid = Color.White.copy(alpha = 0.35f)
                for (i in 1..2) {
                    val gx = l + (r - l) * i / 3f
                    val gy = t + (b - t) * i / 3f
                    drawLine(grid, Offset(gx, t), Offset(gx, b), strokeWidth = 1f)
                    drawLine(grid, Offset(l, gy), Offset(r, gy), strokeWidth = 1f)
                }

                // 边框
                drawRect(
                    color = Color.White,
                    topLeft = Offset(l, t),
                    size = Size(r - l, b - t),
                    style = Stroke(width = 1.5f)
                )

                // 四角 L 形把手
                val arm = 30f
                val sw = 5f
                val white = Color.White
                // 左上
                drawLine(white, Offset(l, t), Offset(l + arm, t), sw)
                drawLine(white, Offset(l, t), Offset(l, t + arm), sw)
                // 右上
                drawLine(white, Offset(r, t), Offset(r - arm, t), sw)
                drawLine(white, Offset(r, t), Offset(r, t + arm), sw)
                // 左下
                drawLine(white, Offset(l, b), Offset(l + arm, b), sw)
                drawLine(white, Offset(l, b), Offset(l, b - arm), sw)
                // 右下
                drawLine(white, Offset(r, b), Offset(r - arm, b), sw)
                drawLine(white, Offset(r, b), Offset(r, b - arm), sw)

                // 四边中点短条（暗示可推）
                val bar = 34f
                drawLine(white, Offset((l + r) / 2 - bar / 2, t), Offset((l + r) / 2 + bar / 2, t), sw)
                drawLine(white, Offset((l + r) / 2 - bar / 2, b), Offset((l + r) / 2 + bar / 2, b), sw)
                drawLine(white, Offset(l, (t + b) / 2 - bar / 2), Offset(l, (t + b) / 2 + bar / 2), sw)
                drawLine(white, Offset(r, (t + b) / 2 - bar / 2), Offset(r, (t + b) / 2 + bar / 2), sw)
            }
        }
    }
}

/** 判断按下点落在哪个把手上；都不在则视为移动整框。 */
private fun hitTest(offset: Offset, rect: FloatArray, w: Float, h: Float): CropHandle {
    // 命中阈值（px）：原来 40 太抠，手指很难正好落在把手上。
    // 放大到 68（约 24dp）后，稍微靠近一点就能抓住。
    val th = 68f
    val x = offset.x
    val y = offset.y
    val l = rect[0] * w; val t = rect[1] * h
    val r = rect[2] * w; val b = rect[3] * h

    val nearL = kotlin.math.abs(x - l) < th
    val nearR = kotlin.math.abs(x - r) < th
    val nearT = kotlin.math.abs(y - t) < th
    val nearB = kotlin.math.abs(y - b) < th
    val inX = x > l - th && x < r + th
    val inY = y > t - th && y < b + th

    return when {
        nearL && nearT -> CropHandle.TL
        nearR && nearT -> CropHandle.TR
        nearL && nearB -> CropHandle.BL
        nearR && nearB -> CropHandle.BR
        nearT && inX -> CropHandle.TOP
        nearB && inX -> CropHandle.BOTTOM
        nearL && inY -> CropHandle.LEFT
        nearR && inY -> CropHandle.RIGHT
        x in l..r && y in t..b -> CropHandle.MOVE
        else -> CropHandle.NONE
    }
}

/** 按把手方向更新矩形；带最小尺寸与边界约束。 */
private fun applyDrag(rect: FloatArray, handle: CropHandle, dx: Float, dy: Float): FloatArray {
    val minSize = 0.08f
    var l = rect[0]; var t = rect[1]; var r = rect[2]; var b = rect[3]

    fun moveLeft(d: Float) { l = (l + d).coerceIn(0f, r - minSize) }
    fun moveRight(d: Float) { r = (r + d).coerceIn(l + minSize, 1f) }
    fun moveTop(d: Float) { t = (t + d).coerceIn(0f, b - minSize) }
    fun moveBottom(d: Float) { b = (b + d).coerceIn(t + minSize, 1f) }

    when (handle) {
        CropHandle.TL -> { moveLeft(dx); moveTop(dy) }
        CropHandle.TR -> { moveRight(dx); moveTop(dy) }
        CropHandle.BL -> { moveLeft(dx); moveBottom(dy) }
        CropHandle.BR -> { moveRight(dx); moveBottom(dy) }
        CropHandle.TOP -> moveTop(dy)
        CropHandle.BOTTOM -> moveBottom(dy)
        CropHandle.LEFT -> moveLeft(dx)
        CropHandle.RIGHT -> moveRight(dx)
        CropHandle.MOVE -> {
            val ww = r - l
            val hh = b - t
            // 整体平移：夹到画面内，保持框大小不变
            val nl = (l + dx).coerceIn(0f, 1f - ww)
            val nt = (t + dy).coerceIn(0f, 1f - hh)
            l = nl; t = nt; r = nl + ww; b = nt + hh
        }
        CropHandle.NONE -> {}
    }
    return floatArrayOf(l, t, r, b)
}

// ==================== 滤镜面板 ====================

@Composable
private fun FilterPanel(
    thumbs: List<Bitmap?>,
    params: EditParams,
    onChange: (EditParams) -> Unit
) {
    val listState = rememberLazyListState()
    Column {
        LazyRow(
            state = listState,
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 第 0 个是「原图」
            item {
                FilterThumb(
                    bitmap = thumbs.firstOrNull(),
                    label = "原图",
                    selected = params.styleIndex < 0,
                    plain = true
                ) {
                    onChange(params.copy(styleIndex = -1, styleStrength = 1f))
                }
            }
            itemsIndexed(thumbs) { i, bmp ->
                FilterThumb(
                    bitmap = bmp,
                    label = PhotoStyle.fromIndex(i).label,
                    selected = params.styleIndex == i
                ) {
                    onChange(params.copy(styleIndex = i, styleStrength = PhotoStyle.fromIndex(i).defaultStrength))
                }
            }
        }
        if (params.styleIndex >= 0) {
            Spacer(Modifier.height(4.dp))
            RulerSlider(
                value = params.styleStrength * 100f,
                onChange = { onChange(params.copy(styleStrength = (it / 100f).coerceIn(0f, 1f))) }
            )
        }
    }
}

// ==================== 裁剪面板 ====================

@Composable
private fun CropPanel(
    params: EditParams,
    imageW: Int,
    imageH: Int,
    onChange: (EditParams) -> Unit
) {
    // 当前框在「像素」意义上的比例，用来高亮对应的比例按钮
    val curRatio = (params.cropWidthRatio() * imageW) / (params.cropHeightRatio() * imageH)

    Column(Modifier.padding(horizontal = 16.dp)) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(ASPECTS) { _, (ratio, label) ->
                // 没有裁剪时只高亮「原始」，否则图片本身是 4:3 时
                // 「原始」和「4:3」会同时亮，看起来像两个都选中了
                val selected = if (ratio <= 0f) {
                    !params.hasCrop()
                } else {
                    params.hasCrop() && kotlin.math.abs(curRatio - ratio) < 0.02f
                }
                SubChip(label, selected) {
                    val r = PhotoEditor.cropRectForAspect(imageW, imageH, ratio)
                    onChange(params.copy(cropL = r[0], cropT = r[1], cropR = r[2], cropB = r[3]))
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "拖动四角或四边调整范围，框内可整体移动",
            color = InkSoft,
            fontSize = 11.sp
        )
    }
}

// ==================== 预设面板 ====================

@Composable
private fun PresetPanel(
    presets: List<EditPreset>,
    userNames: Set<String>,
    current: EditParams,
    onApply: (EditParams) -> Unit,
    onSave: (String) -> Unit,
    onDelete: (String) -> Unit
) {
    var naming by remember { mutableStateOf(false) }
    var draftName by remember { mutableStateOf("") }

    Column(Modifier.padding(horizontal = 16.dp)) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(presets) { _, p ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier
                            .width(78.dp)
                            .height(44.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(TrackBg)
                            .border(1.dp, Hair, RoundedCornerShape(10.dp))
                            .clickable { onApply(p.params) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(p.name, fontSize = 12.sp, color = Ink, maxLines = 1, textAlign = TextAlign.Center)
                    }
                    if (p.name in userNames) {
                        Text(
                            "删除", fontSize = 10.sp, color = InkSoft,
                            modifier = Modifier.clickable { onDelete(p.name) }.padding(top = 2.dp)
                        )
                    } else {
                        Spacer(Modifier.height(12.dp))
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        if (naming) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.foundation.text.BasicTextField(
                    value = draftName,
                    onValueChange = { draftName = it.take(12) },
                    modifier = Modifier
                        .weight(1f)
                        .height(36.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(TrackBg)
                        .padding(horizontal = 10.dp),
                    textStyle = androidx.compose.ui.text.TextStyle(fontSize = 14.sp, color = Ink),
                    singleLine = true
                )
                Spacer(Modifier.width(8.dp))
                ActionChip("保存") {
                    if (draftName.isNotBlank()) {
                        onSave(draftName)
                        naming = false
                        draftName = ""
                    }
                }
            }
        } else {
            ActionChip("保存当前调色为预设") { naming = true }
        }
    }
}

// ==================== 复用小组件 ====================

@Composable
private fun RulerSlider(value: Float, onChange: (Float) -> Unit) {
    val stepPx = 6f
    val range = 100f  // -100..100
    // pointerInput(Unit) 的闭包只在首次组合时创建，捕获到的是首帧的 value 和 onChange。
    //
    // 两个后果，都是真机上暴露过的：
    //   · value 旧 → 一拖就跳回原点
    //   · onChange 旧 → 换了参数再拖，改的还是【第一个】参数，
    //     当前参数的数值纹丝不动，看起来就是「拖了没反应」
    // 所以两者都必须走 rememberUpdatedState。
    val latest by rememberUpdatedState(value)
    val latestOnChange by rememberUpdatedState(onChange)

    Box(
        Modifier
            .fillMaxWidth()
            .height(52.dp)
            .padding(horizontal = 16.dp)
            .pointerInput(Unit) {
                detectDragGestures { change, drag ->
                    change.consume()
                    val delta = drag.x / (size.width / (range * 2f))
                    latestOnChange((latest + delta).coerceIn(-range, range))
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { latestOnChange(0f) })
            }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val cx = size.width / 2f
            val baseY = size.height / 2f
            val totalTicks = (size.width / stepPx).toInt()
            val pxPerUnit = size.width / (range * 2f)

            // 背景条
            drawRoundRect(
                color = TrackBg,
                topLeft = Offset(0f, baseY - 1.5f),
                size = androidx.compose.ui.geometry.Size(size.width, 3f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(2f)
            )

            // 刻度
            for (i in 0..totalTicks) {
                val x = i * stepPx
                val distFromCenter = kotlin.math.abs(x - cx)
                val tall = ((distFromCenter / pxPerUnit).toInt() % 10 == 0)
                val h = if (tall) 12f else 6f
                drawLine(
                    color = if (tall) InkSoft.copy(alpha = 0.55f) else InkSoft.copy(alpha = 0.25f),
                    start = Offset(x, baseY - h),
                    end = Offset(x, baseY + h),
                    strokeWidth = 1f
                )
            }

            // 当前值指针
            val vx = cx + value * pxPerUnit
            drawLine(
                color = Accent,
                start = Offset(vx, baseY - 20f),
                end = Offset(vx, baseY + 20f),
                strokeWidth = 2.5f
            )
            // 零点标记
            drawLine(
                color = Ink.copy(alpha = 0.35f),
                start = Offset(cx, baseY - 24f),
                end = Offset(cx, baseY + 24f),
                strokeWidth = 1.2f
            )
        }
        Text(
            kotlin.math.round(value).toInt().toString(),
            fontSize = 11.sp,
            color = InkSoft,
            modifier = Modifier.align(Alignment.TopStart)
        )
    }
}

@Composable
private fun ParamIcon(
    glyph: String,
    label: String,
    selected: Boolean,
    touched: Boolean,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.width(46.dp).clickable { onClick() }
    ) {
        Box(
            Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(if (selected) Ink else if (touched) Accent.copy(alpha = 0.18f) else TrackBg),
            contentAlignment = Alignment.Center
        ) {
            Text(
                glyph,
                fontSize = 14.sp,
                color = if (selected) Paper else Ink,
                fontWeight = FontWeight.Medium
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            label,
            fontSize = 9.sp,
            color = if (selected) Ink else InkSoft,
            maxLines = 1
        )
    }
}

@Composable
private fun FilterThumb(
    bitmap: Bitmap?,
    label: String,
    selected: Boolean,
    plain: Boolean = false,
    onClick: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable { onClick() }) {
        Box(
            Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(TrackBg)
                .border(
                    width = if (selected) 2.dp else 0.dp,
                    color = if (selected) Ink else Color.Transparent,
                    shape = RoundedCornerShape(8.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = label,
                    modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)),
                    contentScale = ContentScale.Crop
                )
            } else if (plain) {
                Text("⊘", fontSize = 18.sp, color = InkSoft)
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(label, fontSize = 10.sp, color = if (selected) Ink else InkSoft, maxLines = 1)
    }
}

@Composable
private fun ValueBadge(text: String) {
    Box(
        Modifier
            .fillMaxSize()
            .padding(bottom = 16.dp),
        contentAlignment = Alignment.BottomCenter
    ) {
        Box(
            Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(Color(0x33000000))
                .padding(horizontal = 12.dp, vertical = 4.dp)
        ) {
            Text(text, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun SubChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) Ink else TrackBg)
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 7.dp)
    ) {
        Text(label, fontSize = 12.sp, color = if (selected) Paper else Ink)
    }
}

@Composable
private fun ActionChip(label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(TrackBg)
            .border(1.dp, Hair, RoundedCornerShape(50))
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 7.dp)
    ) {
        Text(label, fontSize = 12.sp, color = Ink)
    }
}

@Composable
private fun IconPill(glyph: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(if (enabled) TrackBg else Color.Transparent)
            .clickable(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(
            glyph,
            fontSize = 15.sp,
            color = if (enabled) Ink else Ink.copy(alpha = 0.25f)
        )
    }
}

@Composable
private fun BottomTab(label: String, selected: Boolean, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clickable { onClick() }.padding(horizontal = 10.dp)
    ) {
        Text(
            label,
            fontSize = 13.sp,
            color = if (selected) Ink else InkSoft,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
        )
        Spacer(Modifier.height(3.dp))
        Box(
            Modifier
                .size(width = if (selected) 18.dp else 0.dp, height = 2.dp)
                .clip(RoundedCornerShape(1.dp))
                .background(if (selected) Ink else Color.Transparent)
        )
    }
}

// ==================== 工具函数 ====================

/** 用图像分析结果生成一组「自动」参数（对应 iOS 的 ⓐ 按钮）。 */
private fun autoParams(bitmap: Bitmap, current: EditParams): EditParams {
    val stats = runCatching {
        com.example.mpfor200.imaging.ImageAnalyzer.analyze(bitmap)
    }.getOrNull() ?: return current

    // 亮度偏暗就加曝光，偏亮就减；对比度低就加；色偏明显就往反方向拉色温
    val meanL = stats.meanLuma
    val exposure = ((0.45f - meanL) * 120f).coerceIn(-40f, 40f)
    val contrast = ((0.22f - stats.contrast) * 180f).coerceIn(-20f, 30f)
    val warmth = ((0.12f - (stats.meanR - stats.meanB)) * 220f).coerceIn(-30f, 30f)

    return current.copy(
        exposure = exposure,
        contrast = contrast,
        warmth = warmth,
        brilliance = if (meanL < 0.35f) 12f else 0f,
        shadows = if (meanL < 0.35f) 14f else 0f,
        vibrance = 8f
    )
}

/** 由色相角度生成饱和色，用于 HSL 色带圆点。 */
private fun hsvColor(hue: Float): Color {
    val f = android.graphics.Color.HSVToColor(floatArrayOf(hue, 0.75f, 0.95f))
    return Color(f)
}