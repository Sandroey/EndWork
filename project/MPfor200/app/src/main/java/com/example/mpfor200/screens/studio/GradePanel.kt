/**
 * 调色盘面板（从 StudioActivity 拆出来）。
 *
 * 为什么要拆：StudioActivity 已经 1200+ 行，而"调色盘"这一块自己就包含
 * 预设条 / 画面色板 / 分离色调 / 影调恢复 / 八色 HSL / 基础参数，
 * 继续塞在同一个文件里会没法读。
 *
 * 参数顺序按 Lightroom 的工作流排：**影调（高光/阴影）→ 基础参数 → HSL → 分离色调**。
 * 用户的实际操作顺序就是先看明暗要不要救，再调色，最后才玩氛围。
 */
package com.example.mpfor200.screens.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.mpfor200.imaging.ColorGrader
import com.example.mpfor200.imaging.GradeParams
import com.example.mpfor200.imaging.HslBand
import com.example.mpfor200.imaging.HslChannels
import com.example.mpfor200.imaging.PaletteSwatch
import com.example.mpfor200.ui.theme.FontSize
import com.example.mpfor200.ui.theme.Radius
import com.example.mpfor200.ui.theme.Space

/** 各通道在 UI 上的代表色（用于色点） */
private val BAND_SWATCH = listOf(
    0xFFE53935, // 红
    0xFFFB8C00, // 橙
    0xFFFDD835, // 黄
    0xFF43A047, // 绿
    0xFF00ACC1, // 青
    0xFF1E88E5, // 蓝
    0xFF8E24AA, // 紫
    0xFFD81B60  // 洋红
).map { Color(it) }

@Composable
fun GradePanel(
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
        // ---------- 预设 ----------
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

        Spacer(Modifier.height(Space.l))

        // ---------- 影调恢复：高光 / 阴影 ----------
        SectionLabel("影调恢复")
        ParamSlider(
            label = "高光",
            value = params.highlights,
            range = -1f..1f,
            hint = "正=压高光救细节",
            onChange = { onChange(params.copy(highlights = it)) }
        )
        ParamSlider(
            label = "阴影",
            value = params.shadows,
            range = -1f..1f,
            hint = "正=提亮暗部",
            onChange = { onChange(params.copy(shadows = it)) }
        )

        Spacer(Modifier.height(Space.l))

        // ---------- 八色 HSL ----------
        HslSection(
            hsl = params.hsl,
            onChange = { onChange(params.copy(hsl = it)) }
        )

        Spacer(Modifier.height(Space.l))

        // ---------- 基础参数 ----------
        SectionLabel("基础")
        ParamSlider("曝光", params.exposure, -1f..1f) { onChange(params.copy(exposure = it)) }
        ParamSlider("对比", params.contrast, -1f..1f) { onChange(params.copy(contrast = it)) }
        ParamSlider("色温", params.temperature, -1f..1f) { onChange(params.copy(temperature = it)) }
        ParamSlider("色调", params.tint, -1f..1f) { onChange(params.copy(tint = it)) }
        ParamSlider("自然饱和度", params.vibrance, -1f..1f) { onChange(params.copy(vibrance = it)) }
        ParamSlider("饱和度", params.saturation, -1f..1f) { onChange(params.copy(saturation = it)) }
        ParamSlider("褪色", params.fade, 0f..1f) { onChange(params.copy(fade = it)) }

        Spacer(Modifier.height(Space.l))

        // ---------- 分离色调 ----------
        SectionLabel("分离色调")
        if (palette.isNotEmpty()) {
            Spacer(Modifier.height(Space.s))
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
        }
        Spacer(Modifier.height(Space.s))
        Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
            TargetChip("染阴影", target == 0, Modifier.weight(1f)) { onTargetChange(0) }
            TargetChip("染高光", target == 1, Modifier.weight(1f)) { onTargetChange(1) }
        }
        Spacer(Modifier.height(Space.s))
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

        Spacer(Modifier.height(Space.m))
        Text(
            text = "当前：${params.summary()}",
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant
        )
    }
}

/**
 * 八色 HSL 区块：先选通道（8 个色点），再调该通道的 色相/饱和度/明度。
 *
 * 为什么不一次摆 24 个滑杆：那样屏幕上全是滑杆，没人知道从哪下手。
 * 「先选色、再调三项」是 Lightroom 的经典交互，用户不用学。
 *
 * 选中通道用 rememberSaveable 记，不随参数变化跳：调红色时
 * 参数一变就重新推断"哪个通道不是恒等"，选中会乱跑。
 */
@Composable
private fun HslSection(
    hsl: HslChannels,
    onChange: (HslChannels) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    var bandIndex by rememberSaveable { mutableIntStateOf(0) }
    val band = hsl.bandAt(bandIndex)

    SectionLabel("HSL 分色")
    Spacer(Modifier.height(Space.s))

    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(Space.s)
    ) {
        HslChannels.NAMES.forEachIndexed { i, name ->
            val touched = !hsl.bandAt(i).isIdentity
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(BAND_SWATCH[i].copy(alpha = if (i == bandIndex) 1f else 0.55f))
                    .border(
                        width = if (i == bandIndex) 2.dp else if (touched) 1.6.dp else 0.dp,
                        color = if (i == bandIndex) scheme.onSurface
                        else if (touched) scheme.onSurface.copy(alpha = 0.5f)
                        else Color.Transparent,
                        shape = CircleShape
                    )
                    .clickable { bandIndex = i },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = name,
                    fontSize = FontSize.caption,
                    fontWeight = if (i == bandIndex) FontWeight.Bold else FontWeight.Normal,
                    // 黄/青这几个底色浅，白字看不清
                    color = if (i == 2 || i == 4) Color.Black.copy(alpha = 0.75f) else Color.White
                )
            }
        }
    }
    Spacer(Modifier.height(Space.s))
    ParamSlider(
        label = "色相",
        value = band.hue,
        range = -1f..1f,
        hint = "±30°，正=往后一个色相推",
        onChange = { onChange(hsl.withBand(bandIndex, band.copy(hue = it))) }
    )
    ParamSlider(
        label = "饱和度",
        value = band.saturation,
        range = -1f..1f,
        onChange = { onChange(hsl.withBand(bandIndex, band.copy(saturation = it))) }
    )
    ParamSlider(
        label = "明度",
        value = band.luminance,
        range = -1f..1f,
        onChange = { onChange(hsl.withBand(bandIndex, band.copy(luminance = it))) }
    )
    Spacer(Modifier.height(Space.xs))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = if (hsl.isIdentity) {
                "选一个颜色，然后调它的色相 / 饱和度 / 明度"
            } else {
                "「${HslChannels.NAMES[bandIndex]}」通道 · 已调 ${
                    hsl.touchedNames().joinToString("、")
                }"
            },
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        if (!hsl.isIdentity) {
            Text(
                text = "清零",
                style = MaterialTheme.typography.labelSmall,
                color = scheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(Radius.xs))
                    .clickable { onChange(HslChannels()) }
                    .padding(horizontal = Space.s, vertical = Space.xxs)
            )
        }
    }
    Spacer(Modifier.height(Space.l))
}

@Composable
private fun SectionLabel(text: String) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = scheme.onSurface
        )
        Spacer(Modifier.width(Space.s))
        Box(
            Modifier
                .weight(1f)
                .height(0.6.dp)
                .background(scheme.outlineVariant)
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
private fun TargetChip(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier
            .height(36.dp)
            .clip(RoundedCornerShape(percent = 50))
            .background(if (selected) scheme.primary.copy(alpha = 0.2f) else scheme.surfaceContainerHigh)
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
    hint: String? = null,
    onChange: (Float) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.width(72.dp)
            )
            Slider(
                value = value.coerceIn(range.start, range.endInclusive),
                onValueChange = onChange,
                valueRange = range,
                modifier = Modifier.weight(1f),
                colors = SliderDefaults.colors(
                    thumbColor = scheme.primary,
                    activeTrackColor = scheme.primary,
                    inactiveTrackColor = scheme.outlineVariant
                )
            )
            Text(
                text = (value * 100).toInt().toString(),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.width(34.dp)
            )
        }
        if (hint != null) {
            Text(
                text = hint,
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.padding(start = 72.dp, bottom = Space.xxs)
            )
        }
    }
}