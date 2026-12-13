package com.example.mpfor200.screens

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.Image
import com.example.mpfor200.imaging.ColorGrader
import com.example.mpfor200.imaging.CompositionAnalyzer
import com.example.mpfor200.imaging.CompositionOps
import com.example.mpfor200.imaging.CompositionReport
import com.example.mpfor200.imaging.GradeParams
import com.example.mpfor200.imaging.ImageIo
import com.example.mpfor200.imaging.PaletteSwatch
import com.example.mpfor200.ui.glass.GlassButton
import com.example.mpfor200.ui.glass.LiquidGlassSegmentedTabs
import com.example.mpfor200.ui.glass.LiquidGlassSlider
import com.example.mpfor200.ui.glass.LiquidRollingNumber
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.NegativeSpaceTheme
import com.example.mpfor200.ui.theme.Radius
import com.example.mpfor200.ui.theme.Space
import com.example.mpfor200.ui.theme.rememberPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 调色盘 · 智能构图（一个页面两个工具）。
 *
 * 为什么合成一个页面：这两件事在真实工作流里是连着的——先看构图要不要裁/回正，
 * 再决定调色往哪个方向走。分成两个 Activity 会让用户来回跳。
 *
 * 入口：发布页"调色盘 / 构图"。返回时把处理后的图交回发布页，后续照常上传发布。
 */
class StudioActivity : ComponentActivity() {

    companion object {
        const val EXTRA_URI = "extra_uri"
        const val EXTRA_RESULT_PATH = "extra_result_path"

        fun intent(context: Context, uri: Uri): Intent =
            Intent(context, StudioActivity::class.java).putExtra(EXTRA_URI, uri.toString())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val ctx = this
        val uriString = intent.getStringExtra(EXTRA_URI).orEmpty()
        if (uriString.isBlank()) {
            finish()
            return
        }

        setContent {
            NegativeSpaceTheme {
                var source by remember { mutableStateOf<Bitmap?>(null) }
                var error by remember { mutableStateOf<String?>(null) }

                LaunchedEffect(uriString) {
                    val bmp = withContext(Dispatchers.IO) {
                        runCatching {
                            val uri = Uri.parse(uriString)
                            val decoded = ImageIo.decodeSampledFromUri(ctx, uri, maxEdge = 2048)
                            decoded?.let { ImageIo.applyExifFromUri(ctx, it, uri) }
                        }.getOrNull()
                    }
                    if (bmp == null) error = "这张图读取失败，回上一步换一张" else source = bmp
                }

                val bitmap = source
                when {
                    error != null -> Box(Modifier.fillMaxSize().background(AppColor.background), contentAlignment = Alignment.Center) {
                        Text(error!!, color = AppColor.textSecondary)
                    }

                    bitmap == null -> Box(Modifier.fillMaxSize().background(AppColor.background), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = AppColor.accent)
                    }

                    else -> StudioScreen(
                        source = bitmap,
                        onCancel = { finish() },
                        onDone = { result ->
                            val file = withContext(Dispatchers.IO) {
                                ImageIo.saveToCache(ctx, result, "studio_${System.currentTimeMillis()}.jpg", 95)
                            }
                            setResult(
                                RESULT_OK,
                                Intent().putExtra(EXTRA_RESULT_PATH, file.absolutePath)
                            )
                            finish()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun StudioScreen(
    source: Bitmap,
    onCancel: () -> Unit,
    onDone: suspend (Bitmap) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    var tab by remember { mutableIntStateOf(0) }
    var params by remember { mutableStateOf(GradeParams()) }
    var gradeTarget by remember { mutableIntStateOf(0) } // 0 阴影 1 高光
    var straighten by remember { mutableStateOf(false) }
    var crop by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    // 预览用的底图（长边 900），所有交互都在这张上实时算
    val previewBase = remember(source) {
        val ratio = 900f / maxOf(source.width, source.height)
        if (ratio >= 1f) source else Bitmap.createScaledBitmap(
            source,
            (source.width * ratio).toInt().coerceAtLeast(1),
            (source.height * ratio).toInt().coerceAtLeast(1),
            true
        )
    }

    val report: CompositionReport = remember(source) {
        val w = previewBase.width
        val h = previewBase.height
        val pixels = IntArray(w * h)
        previewBase.getPixels(pixels, 0, w, 0, 0, w, h)
        CompositionAnalyzer.analyze(pixels, w, h)
    }

    val palette: List<PaletteSwatch> = remember(source) {
        val w = previewBase.width
        val h = previewBase.height
        val pixels = IntArray(w * h)
        previewBase.getPixels(pixels, 0, w, 0, 0, w, h)
        ColorGrader.extractPalette(pixels, 6)
    }

    var preview by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(previewBase, params, straighten, crop) {
        preview = withContext(Dispatchers.Default) {
            val composed = CompositionOps.apply(previewBase, report, straighten, crop)
            ColorGrader.apply(composed, params, maxEdge = 900)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(scheme.background)
    ) {
        // ---------- 顶栏 ----------
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = Space.m, vertical = Space.s),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .clickable { onCancel() },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.ArrowBack, contentDescription = "返回", tint = scheme.onSurface)
            }
            Spacer(Modifier.width(Space.s))
            Column(Modifier.weight(1f)) {
                Text(
                    text = "调色盘 · 构图",
                    style = MaterialTheme.typography.titleMedium,
                    color = scheme.onSurface
                )
                Text(
                    text = "先看构图，再定颜色",
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant
                )
            }
            if (saving) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.dp,
                    color = scheme.primary
                )
            } else {
                GlassButton(
                    backdrop = null,
                    text = "完成",
                    onClick = {
                        saving = true
                        scope.launch {
                            val out = withContext(Dispatchers.Default) {
                                val composed = CompositionOps.apply(source, report, straighten, crop)
                                ColorGrader.apply(composed, params, maxEdge = 2560)
                            }
                            onDone(out)
                        }
                    },
                    accent = true,
                    leadingIcon = Icons.Rounded.Done
                )
            }
        }

        // ---------- 分段 ----------
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = Space.l),
            horizontalArrangement = Arrangement.spacedBy(Space.s)
        ) {
            StudioTab("调色盘", tab == 0, Modifier.weight(1f)) { tab = 0 }
            StudioTab("智能构图", tab == 1, Modifier.weight(1f)) { tab = 1 }
        }

        // ---------- 预览 ----------
        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = Space.m, vertical = Space.s)
                .clip(RoundedCornerShape(Radius.l))
                .background(Color(0xFF0B0C0E)),
            contentAlignment = Alignment.Center
        ) {
            val shown = preview
            if (shown != null) {
                Image(
                    bitmap = shown.asImageBitmap(),
                    contentDescription = "预览",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
                if (tab == 1) {
                    CompositionOverlay(report = report, corrected = straighten || crop, modifier = Modifier.fillMaxSize())
                }
            } else {
                CircularProgressIndicator(color = scheme.primary, strokeWidth = 2.dp)
            }
        }

        // ---------- 面板 ----------
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 360.dp)
                .clip(RoundedCornerShape(topStart = Radius.hero, topEnd = Radius.hero))
                .background(scheme.surfaceContainerLow)
                .navigationBarsPadding()
        ) {
            if (tab == 0) {
                GradePanel(
                    params = params,
                    onChange = { params = it },
                    palette = palette,
                    target = gradeTarget,
                    onTargetChange = { gradeTarget = it }
                )
            } else {
                ComposePanel(
                    report = report,
                    straighten = straighten,
                    crop = crop,
                    onStraighten = { straighten = it },
                    onCrop = { crop = it },
                    onReset = { straighten = false; crop = false }
                )
            }
        }
    }
}

@Composable
private fun StudioTab(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier
            .height(38.dp)
            .clip(RoundedCornerShape(percent = 50))
            .background(if (selected) scheme.primary.copy(alpha = 0.18f) else scheme.surfaceContainerHigh)
            .border(
                0.8.dp,
                if (selected) scheme.primary.copy(alpha = 0.5f) else scheme.outlineVariant,
                RoundedCornerShape(percent = 50)
            )
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) scheme.primary else scheme.onSurfaceVariant
        )
    }
}

// ============================================================
// 调色盘
// ============================================================

@Composable
private fun GradePanel(
    params: GradeParams,
    onChange: (GradeParams) -> Unit,
    palette: List<PaletteSwatch>,
    target: Int,
    onTargetChange: (Int) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Space.l, vertical = Space.m)
    ) {
        // 预设
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(Space.s)
        ) {
            PresetChip(
                title = "原片",
                selected = params.isIdentity(),
                tintColor = scheme.onSurfaceVariant,
                onClick = { onChange(GradeParams()) }
            )
            ColorGrader.PRESETS.forEach { preset ->
                PresetChip(
                    title = preset.name,
                    selected = false,
                    tintColor = Color(
                    preset.params.shadowTint.takeIf { preset.params.shadowStrength > 0f }
                        ?: preset.params.highlightTint
                ),
                    onClick = { onChange(preset.params) }
                )
            }
        }

        Spacer(Modifier.height(Space.m))

        // 从照片提取的色板
        if (palette.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "画面色板",
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurfaceVariant
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = "点色块染${if (target == 0) "阴影" else "高光"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(Space.s))
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(Space.s)
            ) {
                palette.forEach { swatch ->
                    Box(
                        Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(Color(swatch.argb))
                            .border(1.dp, scheme.outlineVariant, CircleShape)
                            .clickable {
                                val tone = ColorGrader.toneable(swatch.argb)
                                onChange(
                                    if (target == 0) {
                                        params.copy(shadowTint = tone, shadowStrength = 0.28f)
                                    } else {
                                        params.copy(highlightTint = tone, highlightStrength = 0.24f)
                                    }
                                )
                            }
                    )
                }
            }
            Spacer(Modifier.height(Space.m))
        }

        // 阴影 / 高光 目标（液态玻璃分段标签）
        LiquidGlassSegmentedTabs(
            tabs = listOf("染阴影", "染高光"),
            selectedIndex = target,
            onSelect = onTargetChange,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(Space.s))

        // 色环
        Row(verticalAlignment = Alignment.CenterVertically) {
            HueRing(
                current = if (target == 0) params.shadowTint else params.highlightTint,
                onPick = { argb ->
                    onChange(
                        if (target == 0) params.copy(shadowTint = argb, shadowStrength = maxOf(params.shadowStrength, 0.22f))
                        else params.copy(highlightTint = argb, highlightStrength = maxOf(params.highlightStrength, 0.20f))
                    )
                }
            )
            Spacer(Modifier.width(Space.l))
            Column(Modifier.weight(1f)) {
                ParamSlider(
                    label = if (target == 0) "阴影强度" else "高光强度",
                    value = if (target == 0) params.shadowStrength else params.highlightStrength,
                    range = 0f..0.8f,
                    onChange = {
                        onChange(
                            if (target == 0) params.copy(shadowStrength = it)
                            else params.copy(highlightStrength = it)
                        )
                    }
                )
            }
        }

        Spacer(Modifier.height(Space.s))
        ParamSlider("曝光", params.exposure, -1f..1f) { onChange(params.copy(exposure = it)) }
        ParamSlider("对比", params.contrast, -1f..1f) { onChange(params.copy(contrast = it)) }
        ParamSlider("色温", params.temperature, -1f..1f) { onChange(params.copy(temperature = it)) }
        ParamSlider("色调", params.tint, -1f..1f) { onChange(params.copy(tint = it)) }
        ParamSlider("自然饱和度", params.vibrance, -1f..1f) { onChange(params.copy(vibrance = it)) }
        ParamSlider("饱和度", params.saturation, -1f..1f) { onChange(params.copy(saturation = it)) }
        ParamSlider("褪色", params.fade, 0f..1f) { onChange(params.copy(fade = it)) }

        Spacer(Modifier.height(Space.s))
        Text(
            text = "当前：${params.summary()}",
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant
        )
    }
}

@Composable
private fun PresetChip(title: String, selected: Boolean, tintColor: Color, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .height(32.dp)
            .clip(RoundedCornerShape(percent = 50))
            .background(if (selected) scheme.primary.copy(alpha = 0.2f) else scheme.surfaceContainerHigh)
            .border(
                0.8.dp,
                if (selected) scheme.primary.copy(alpha = 0.5f) else scheme.outlineVariant,
                RoundedCornerShape(percent = 50)
            )
            .clickable { onClick() }
            .padding(horizontal = Space.m),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(12.dp)
                .clip(CircleShape)
                .background(tintColor)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) scheme.primary else scheme.onSurface
        )
    }
}

@Composable
private fun ParamSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val displayInt = kotlin.math.round(value * 100f).toInt()
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.width(72.dp)
            )
            LiquidGlassSlider(
                value = value.coerceIn(range.start, range.endInclusive),
                onValueChange = onChange,
                valueRange = range,
                activeColor = scheme.primary,
                surfaceColor = AppColor.backgroundElevated,
                lensScale = 0.92f,
                height = 40.dp,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(6.dp))
            Box(Modifier.width(38.dp), contentAlignment = Alignment.CenterEnd) {
                LiquidRollingNumber(
                    count = displayInt,
                    formatter = { if (range.start < 0f && it > 0) "+$it" else it.toString() },
                    color = scheme.onSurfaceVariant,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

/** 色环：拖动取色（色相由角度决定，饱和度随半径） */
@Composable
private fun HueRing(current: Int, onPick: (Int) -> Unit) {
    val size = 108.dp
    val density = LocalDensity.current
    val sizePx = with(density) { size.toPx() }
    val inner = sizePx * 0.62f
    var drag by remember { mutableStateOf<Offset?>(null) }

    fun update(pos: Offset) {
        val center = Offset(sizePx / 2f, sizePx / 2f)
        val dx = pos.x - center.x
        val dy = pos.y - center.y
        val r = hypot(dx, dy)
        if (r < inner * 0.35f) return
        var deg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
        if (deg < 0) deg += 360f
        val sat = ((r - inner * 0.35f) / (sizePx / 2f - inner * 0.35f)).coerceIn(0.25f, 1f)
        val hsv = floatArrayOf(deg, sat * 0.85f, 0.92f)
        val argb = android.graphics.Color.HSVToColor(hsv)
        onPick(0xFF000000.toInt() or (argb and 0xFFFFFF))
    }

    Box(
        Modifier
            .size(size)
            .pointerInput(Unit) {
                detectTapGestures { pos -> drag = pos; update(pos) }
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { pos -> drag = pos; update(pos) },
                    onDrag = { change, _ -> drag = change.position; update(change.position) }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val colors = buildList {
                for (i in 0..12) {
                    val h = i * 30f
                    add(Color(android.graphics.Color.HSVToColor(floatArrayOf(h % 360f, 0.85f, 0.98f))))
                }
            }
            val ringWidth = sizePx * 0.16f
            // 外圈：色相环（描边，中间自然留空）
            drawCircle(
                brush = Brush.sweepGradient(colors),
                radius = sizePx / 2f - ringWidth / 2f,
                style = Stroke(ringWidth)
            )
            // 内圈底：中性深色，衬托当前色
            drawCircle(color = Color(0xFF14161A), radius = sizePx / 2f - ringWidth * 1.15f)
            // 当前颜色
            val c = Color(current)
            val innerRadius = sizePx / 2f - ringWidth * 2.6f
            if ((current ushr 24) == 0) {
                drawCircle(
                    color = Color.White.copy(alpha = 0.10f),
                    radius = innerRadius,
                    style = Stroke(1.4f)
                )
                drawLine(
                    Color.White.copy(alpha = 0.22f),
                    Offset(sizePx / 2f - innerRadius * 0.6f, sizePx / 2f),
                    Offset(sizePx / 2f + innerRadius * 0.6f, sizePx / 2f),
                    strokeWidth = 1.4f
                )
            } else {
                drawCircle(color = c, radius = innerRadius)
                drawCircle(
                    color = Color.White.copy(alpha = 0.55f),
                    radius = innerRadius,
                    style = Stroke(1.2f)
                )
            }
        }
    }
}

// ============================================================
// 智能构图
// ============================================================

@Composable
private fun ComposePanel(
    report: CompositionReport,
    straighten: Boolean,
    crop: Boolean,
    onStraighten: (Boolean) -> Unit,
    onCrop: (Boolean) -> Unit,
    onReset: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Space.l, vertical = Space.m)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ScoreBadge(report.score)
            Spacer(Modifier.width(Space.m))
            Text(
                text = report.diagnosis,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurface,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(Space.m))
        report.rules.forEach { rule ->
            RuleRow(rule.label, rule.score, rule.detail)
        }
        if (straighten || crop) {
            Spacer(Modifier.height(Space.xs))
            Text(
                text = "已校正：" + buildList {
                    if (straighten) add("回正 ${"%.1f".format(report.tiltDegrees)}°")
                    if (crop) add("三分裁剪")
                }.joinToString(" + "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Spacer(Modifier.height(Space.s))
        Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
            TogglePill(
                text = if (report.needsStraighten) "回正 ${"%.1f".format(report.tiltDegrees)}°" else "无需回正",
                selected = straighten,
                enabled = report.needsStraighten,
                modifier = Modifier.weight(1f)
            ) { onStraighten(!straighten) }
            TogglePill(
                text = if (report.suggestedCrop != null) "三分裁剪" else "无需裁剪",
                selected = crop,
                enabled = report.suggestedCrop != null,
                modifier = Modifier.weight(1f)
            ) { onCrop(!crop) }
        }
        Spacer(Modifier.height(Space.s))
        Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
            GlassButton(
                backdrop = null,
                text = "一键校正",
                onClick = {
                    onStraighten(report.needsStraighten)
                    onCrop(report.suggestedCrop != null)
                },
                accent = true,
                modifier = Modifier.weight(1f)
            )
            GlassButton(
                backdrop = null,
                text = "重置",
                onClick = onReset,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun ScoreBadge(score: Int) {
    val scheme = MaterialTheme.colorScheme
    val tone = when {
        score >= 85 -> scheme.primary
        score >= 70 -> scheme.tertiary
        else -> scheme.error
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = "$score",
            style = MaterialTheme.typography.headlineMedium,
            color = tone,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = "构图分",
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant
        )
    }
}

@Composable
private fun RuleRow(label: String, score: Int, detail: String) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = scheme.onSurface,
            modifier = Modifier.width(64.dp)
        )
        Box(
            Modifier
                .weight(1f)
                .height(4.dp)
                .clip(CircleShape)
                .background(scheme.outlineVariant)
        ) {
            Box(
                Modifier
                    .fillMaxWidth(score / 100f)
                    .height(4.dp)
                    .background(if (score >= 70) scheme.primary else scheme.tertiary)
            )
        }
        Spacer(Modifier.width(Space.s))
        Text(
            text = detail,
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.width(140.dp)
        )
    }
}

@Composable
private fun TogglePill(
    text: String,
    selected: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier
            .height(36.dp)
            .clip(RoundedCornerShape(percent = 50))
            .background(
                when {
                    !enabled -> scheme.surfaceContainerHigh.copy(alpha = 0.5f)
                    selected -> scheme.primary.copy(alpha = 0.2f)
                    else -> scheme.surfaceContainerHigh
                }
            )
            .border(
                0.8.dp,
                if (selected && enabled) scheme.primary.copy(alpha = 0.5f) else scheme.outlineVariant,
                RoundedCornerShape(percent = 50)
            )
            .clickable(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = when {
                !enabled -> scheme.onSurfaceVariant.copy(alpha = 0.45f)
                selected -> scheme.primary
                else -> scheme.onSurface
            }
        )
    }
}

/** 构图辅助线：三分线 + 主体标记 + 地平线 + 建议裁剪框 */
@Composable
private fun CompositionOverlay(
    report: CompositionReport,
    corrected: Boolean,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val overlay = rememberPalette(dark = true)
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        // 用 Fit 显示，实际图像区域需要按比例内缩
        val imgAspect = report.width.toFloat() / report.height.coerceAtLeast(1)
        val boxAspect = w / h
        val drawW: Float
        val drawH: Float
        if (imgAspect >= boxAspect) {
            drawW = w
            drawH = w / imgAspect
        } else {
            drawH = h
            drawW = h * imgAspect
        }
        val left = (w - drawW) / 2f
        val top = (h - drawH) / 2f
        val stroke = with(density) { 1.dp.toPx() }

        // 三分线
        val gridColor = Color.White.copy(alpha = 0.28f)
        for (i in 1..2) {
            drawLine(
                gridColor,
                Offset(left + drawW * i / 3f, top),
                Offset(left + drawW * i / 3f, top + drawH),
                stroke
            )
            drawLine(
                gridColor,
                Offset(left, top + drawH * i / 3f),
                Offset(left + drawW, top + drawH * i / 3f),
                stroke
            )
        }

        // 地平线：位置用检测到的 horizonY，方向用倾角
        if (!corrected && abs(report.tiltDegrees) > 0.25f) {
            val rad = Math.toRadians(report.tiltDegrees.toDouble())
            val cx = left + drawW / 2f
            val cy = top + drawH * report.horizonY.coerceIn(0f, 1f)
            val dx = drawW / 2f
            val dy = sin(rad).toFloat() * dx
            drawLine(
                overlay.warning.copy(alpha = 0.9f),
                Offset(cx - dx, cy - dy),
                Offset(cx + dx, cy + dy),
                stroke * 1.6f
            )
        }

        // 主体
        if (corrected) return@Canvas
        val sx = left + drawW * report.subjectX.coerceIn(0f, 1f)
        val sy = top + drawH * report.subjectY.coerceIn(0f, 1f)
        drawCircle(overlay.accent, radius = with(density) { 6.dp.toPx() }, center = Offset(sx, sy))
        drawCircle(
            Color.White.copy(alpha = 0.8f),
            radius = with(density) { 9.dp.toPx() },
            center = Offset(sx, sy),
            style = Stroke(stroke * 1.4f)
        )

        // 建议裁剪框（校正过之后框已经落地，不再重复画）
        if (!corrected) report.suggestedCrop?.let { rect ->
            drawRect(
                color = overlay.accent.copy(alpha = 0.55f),
                topLeft = Offset(left + drawW * rect.left, top + drawH * rect.top),
                size = androidx.compose.ui.geometry.Size(drawW * rect.width, drawH * rect.height),
                style = Stroke(stroke * 2f)
            )
        }
    }
}