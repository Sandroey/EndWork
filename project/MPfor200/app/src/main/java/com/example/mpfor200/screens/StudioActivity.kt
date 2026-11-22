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
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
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
import com.example.mpfor200.imaging.CropOps
import com.example.mpfor200.imaging.GradeParams
import com.example.mpfor200.screens.studio.GradePanel
import com.example.mpfor200.imaging.ImageIo
import com.example.mpfor200.imaging.PaletteSwatch
import com.example.mpfor200.ui.glass.GlassButton
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.NegativeSpaceTheme
import com.example.mpfor200.ui.theme.Radius
import com.example.mpfor200.ui.theme.Space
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
                    error != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(error!!, color = AppColor.textSecondary)
                    }

                    bitmap == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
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

    // ---- P0-2 手动裁剪 / 旋转状态 ----
    // 旋转 = 快转（整 90° 档）+ 微调（-45..45°）；裁剪框定义在旋转后的图像上，
    // 所以任何旋转变化都会把裁剪框重置为整幅（见 CropOps 模块注释）。
    var quarterTurns by remember { mutableIntStateOf(0) }
    var fineDeg by remember { mutableFloatStateOf(0f) }
    var cropRect by remember { mutableStateOf(CropOps.RECT_FULL) }
    var cropAspect by remember { mutableStateOf<Float?>(null) }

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
    // 裁剪旋转 Tab 上显示"未裁剪"的画面（框叠在完整图上）；
    // 因此 tab==2 时裁剪框不参与预览重算（cropRect 放入 key 会随拖拽高频重算）。
    LaunchedEffect(
        previewBase, params, straighten, crop, quarterTurns, fineDeg, tab,
        if (tab == 2) null else cropRect
    ) {
        val deg = quarterTurns * 90f + fineDeg
        preview = withContext(Dispatchers.Default) {
            val composed = CompositionOps.apply(previewBase, report, straighten, crop)
            val graded = ColorGrader.apply(composed, params, maxEdge = 900)
            CropOps.apply(graded, deg, if (tab == 2) CropOps.RECT_FULL else cropRect)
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
                                val graded = ColorGrader.apply(composed, params, maxEdge = 2560)
                                CropOps.apply(graded, quarterTurns * 90f + fineDeg, cropRect)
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
            StudioTab("裁剪旋转", tab == 2, Modifier.weight(1f)) { tab = 2 }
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
                when (tab) {
                    1 -> CompositionOverlay(
                        report = report,
                        corrected = straighten || crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    2 -> CropOverlay(
                        imageW = shown.width,
                        imageH = shown.height,
                        rect = cropRect,
                        aspect = cropAspect,
                        onChange = { cropRect = it },
                        modifier = Modifier.fillMaxSize()
                    )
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
            } else if (tab == 1) {
                ComposePanel(
                    report = report,
                    straighten = straighten,
                    crop = crop,
                    onStraighten = { straighten = it },
                    onCrop = { crop = it },
                    onReset = { straighten = false; crop = false }
                )
            } else {
                CropPanel(
                    quarterTurns = quarterTurns,
                    fineDeg = fineDeg,
                    aspect = cropAspect,
                    rect = cropRect,
                    onQuarter = { q ->
                        quarterTurns = ((q % 4) + 4) % 4
                        cropRect = CropOps.RECT_FULL
                    },
                    onFine = { v ->
                        fineDeg = v
                        cropRect = CropOps.RECT_FULL
                    },
                    onAspect = { a ->
                        cropAspect = a
                        if (a != null) {
                            cropRect = CropOps.fitAspect(cropRect, a)
                        }
                    },
                    onResetCrop = { cropRect = CropOps.RECT_FULL },
                    onResetRotate = {
                        quarterTurns = 0
                        fineDeg = 0f
                        cropRect = CropOps.RECT_FULL
                    }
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

// ============================================================
// 手动裁剪 / 旋转（P0-2）
// ============================================================

/** 拖拽命中目标：-1 无；0..3 四角；4..7 四边中点（0左 1上 2右 3下）；8 框体 */
private const val HIT_NONE = -1
private const val HIT_MOVE = 8

/** 图片在预览框内按 Fit 缩放后的实际绘制区域 */
private data class FitArea(val left: Float, val top: Float, val drawW: Float, val drawH: Float)

private fun fitArea(boxSize: Size, imageW: Int, imageH: Int): FitArea {
    val w = boxSize.width
    val h = boxSize.height
    val imgAspect = imageW.toFloat() / imageH.coerceAtLeast(1)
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
    return FitArea((w - drawW) / 2f, (h - drawH) / 2f, drawW, drawH)
}

private fun hitTest(
    pos: Offset,
    f: FitArea,
    rect: CropOps.Rect,
    aspect: Float?,
    cornerHit: Float,
    edgeHit: Float
): Int {
    val r = rect.normalized()
    val lineL = f.left + f.drawW * r.left
    val lineT = f.top + f.drawH * r.top
    val lineR = f.left + f.drawW * r.right
    val lineB = f.top + f.drawH * r.bottom
    // 角点优先
    val corners = listOf(
        Offset(lineL, lineT), Offset(lineR, lineT), Offset(lineR, lineB), Offset(lineL, lineB)
    )
    corners.forEachIndexed { i, c ->
        if ((pos - c).getDistance() <= cornerHit) return i
    }
    // 自由比例时才提供边中点手柄
    if (aspect == null) {
        val edges = listOf(
            Offset((lineL + lineR) / 2f, lineT),
            Offset(lineR, (lineT + lineB) / 2f),
            Offset((lineL + lineR) / 2f, lineB),
            Offset(lineL, (lineT + lineB) / 2f)
        )
        edges.forEachIndexed { i, c ->
            if ((pos - c).getDistance() <= edgeHit) return 4 + i
        }
    }
    if (pos.x in lineL..lineR && pos.y in lineT..lineB) return HIT_MOVE
    return HIT_NONE
}

/** 裁剪框交互层：框外压暗 + 三分线 + 边框 + 四角（自由比例再加四边中点）手柄 */
@Composable
private fun CropOverlay(
    imageW: Int,
    imageH: Int,
    rect: CropOps.Rect,
    aspect: Float?,
    onChange: (CropOps.Rect) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val cornerHit = with(density) { 26.dp.toPx() }
    val cornerR = with(density) { 11.dp.toPx() }
    val edgeHit = with(density) { 22.dp.toPx() }
    val stroke = with(density) { 1.4.dp.toPx() }

    // 拖拽过程中的最新值用 State 读取，pointerInput 只以画幅为 key，
    // 否则 rect 每次变化都会重启指针协程，手势会被自己打断。
    val currentRect = rememberUpdatedState(rect)
    val currentAspect = rememberUpdatedState(aspect)
    var dragMode by remember { mutableStateOf(HIT_NONE) }

    Canvas(
        modifier.pointerInput(imageW, imageH) {
            detectDragGestures(
                onDragStart = { pos ->
                    val f = fitArea(Size(size.width.toFloat(), size.height.toFloat()), imageW, imageH)
                    dragMode = hitTest(pos, f, currentRect.value, currentAspect.value, cornerHit, edgeHit)
                },
                onDrag = { change, amount ->
                    if (dragMode == HIT_NONE) return@detectDragGestures
                    val f = fitArea(Size(size.width.toFloat(), size.height.toFloat()), imageW, imageH)
                    val nx = (change.position.x - f.left) / f.drawW
                    val ny = (change.position.y - f.top) / f.drawH
                    val r = currentRect.value
                    val cand = when {
                        dragMode in 0..3 ->
                            CropOps.resizeCorner(r, dragMode, nx, ny, currentAspect.value)
                        dragMode == HIT_MOVE ->
                            CropOps.moveBy(r, amount.x / f.drawW, amount.y / f.drawH)
                        dragMode in 4..7 ->
                            CropOps.resizeEdge(
                                r, dragMode - 4,
                                if (dragMode == 5 || dragMode == 7) ny else nx
                            )
                        else -> r
                    }
                    if (cand !== r && CropOps.isUsable(cand)) onChange(cand)
                },
                onDragEnd = { dragMode = HIT_NONE },
                onDragCancel = { dragMode = HIT_NONE }
            )
        }
    ) {
        val f = fitArea(size, imageW, imageH)
        val r = rect.normalized()
        val bL = Offset(f.left + f.drawW * r.left, f.top + f.drawH * r.top)
        val bR = Offset(f.left + f.drawW * r.right, f.top + f.drawH * r.bottom)

        // 框外压暗（上下各一横条 + 左右各一竖条）
        val dim = Color.Black.copy(alpha = 0.58f)
        drawRect(dim, Offset(0f, 0f), Size(size.width, bL.y))
        drawRect(dim, Offset(0f, bR.y), Size(size.width, size.height - bR.y))
        drawRect(dim, Offset(0f, bL.y), Size(bL.x, bR.y - bL.y))
        drawRect(dim, Offset(bR.x, bL.y), Size(size.width - bR.x, bR.y - bL.y))

        // 框内三分线
        val grid = Color.White.copy(alpha = 0.22f)
        for (i in 1..2) {
            val gx = bL.x + (bR.x - bL.x) * i / 3f
            val gy = bL.y + (bR.y - bL.y) * i / 3f
            drawLine(grid, Offset(gx, bL.y), Offset(gx, bR.y), stroke)
            drawLine(grid, Offset(bL.x, gy), Offset(bR.x, gy), stroke)
        }

        // 边框与四角手柄
        drawRect(Color.White, bL, Size(bR.x - bL.x, bR.y - bL.y), style = Stroke(stroke * 2f))
        listOf(bL, Offset(bR.x, bL.y), bR, Offset(bL.x, bR.y)).forEach { c ->
            drawCircle(Color.White, cornerR, c)
            drawCircle(Color.Black.copy(alpha = 0.4f), cornerR, c, style = Stroke(stroke))
        }
        // 边中点手柄：仅自由比例
        if (aspect == null) {
            listOf(
                Offset((bL.x + bR.x) / 2f, bL.y),
                Offset(bR.x, (bL.y + bR.y) / 2f),
                Offset((bL.x + bR.x) / 2f, bR.y),
                Offset(bL.x, (bL.y + bR.y) / 2f)
            ).forEach { c ->
                drawCircle(Color.White.copy(alpha = 0.92f), cornerR * 0.82f, c)
            }
        }
    }
}

/** 裁剪旋转面板：快转 ±90°、微调滑杆、比例芯片、重置 */
@Composable
private fun CropPanel(
    quarterTurns: Int,
    fineDeg: Float,
    aspect: Float?,
    rect: CropOps.Rect,
    onQuarter: (Int) -> Unit,
    onFine: (Float) -> Unit,
    onAspect: (Float?) -> Unit,
    onResetCrop: () -> Unit,
    onResetRotate: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val totalDeg = quarterTurns * 90f + fineDeg
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Space.l, vertical = Space.m)
    ) {
        // ---- 旋转 ----
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "旋转",
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.width(48.dp)
            )
            Text(
                text = "${"%.1f".format(totalDeg)}°",
                style = MaterialTheme.typography.titleMedium,
                color = scheme.primary,
                modifier = Modifier.width(72.dp)
            )
            GlassButton(
                backdrop = null, text = "−90°", height = 36.dp,
                onClick = { onQuarter(quarterTurns + 3) },
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(Space.s))
            GlassButton(
                backdrop = null, text = "+90°", height = 36.dp,
                onClick = { onQuarter(quarterTurns + 1) },
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(Space.s))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "微调",
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.width(48.dp)
            )
            Slider(
                value = fineDeg.coerceIn(-45f, 45f),
                onValueChange = onFine,
                valueRange = -45f..45f,
                modifier = Modifier.weight(1f),
                colors = SliderDefaults.colors(
                    thumbColor = scheme.primary,
                    activeTrackColor = scheme.primary,
                    inactiveTrackColor = scheme.outlineVariant
                )
            )
            Text(
                text = "${fineDeg.toInt()}°",
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.width(34.dp)
            )
        }

        Spacer(Modifier.height(Space.m))

        // ---- 裁剪比例 ----
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "裁剪比例",
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "${(rect.width * 100).toInt()}% × ${(rect.height * 100).toInt()}%",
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
            AspectChip("自由", aspect == null) { onAspect(null) }
            AspectChip("1:1", aspect == 1f) { onAspect(1f) }
            AspectChip("4:3", aspect == 4f / 3f) { onAspect(4f / 3f) }
            AspectChip("3:4", aspect == 3f / 4f) { onAspect(3f / 4f) }
            AspectChip("16:9", aspect == 16f / 9f) { onAspect(16f / 9f) }
        }
        Spacer(Modifier.height(Space.s))
        Text(
            text = "拖四角改大小，框内拖动整框；固定比例时四角保持宽高比。旋转会重置裁剪框。",
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant
        )
        Spacer(Modifier.height(Space.s))
        Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
            GlassButton(
                backdrop = null, text = "裁剪归整", height = 36.dp,
                onClick = onResetCrop,
                modifier = Modifier.weight(1f)
            )
            GlassButton(
                backdrop = null, text = "旋转归零", height = 36.dp,
                onClick = onResetRotate,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun AspectChip(title: String, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(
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
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) scheme.primary else scheme.onSurface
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
                Color(0xFFFFC857).copy(alpha = 0.9f),
                Offset(cx - dx, cy - dy),
                Offset(cx + dx, cy + dy),
                stroke * 1.6f
            )
        }

        // 主体
        if (corrected) return@Canvas
        val sx = left + drawW * report.subjectX.coerceIn(0f, 1f)
        val sy = top + drawH * report.subjectY.coerceIn(0f, 1f)
        drawCircle(Color(0xFF00D2FC), radius = with(density) { 6.dp.toPx() }, center = Offset(sx, sy))
        drawCircle(
            Color.White.copy(alpha = 0.8f),
            radius = with(density) { 9.dp.toPx() },
            center = Offset(sx, sy),
            style = Stroke(stroke * 1.4f)
        )

        // 建议裁剪框（校正过之后框已经落地，不再重复画）
        if (!corrected) report.suggestedCrop?.let { rect ->
            drawRect(
                color = Color(0xFF00D2FC).copy(alpha = 0.55f),
                topLeft = Offset(left + drawW * rect.left, top + drawH * rect.top),
                size = androidx.compose.ui.geometry.Size(drawW * rect.width, drawH * rect.height),
                style = Stroke(stroke * 2f)
            )
        }
    }
}