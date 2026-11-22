package com.example.mpfor200

import com.example.mpfor200.ui.theme.AppColor

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mpfor200.tools.SettingsManager
import com.example.mpfor200.ui.theme.NegativeSpaceTheme
import com.example.mpfor200.ui.theme.ThemeRuntime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.widget.Toast
import kotlin.random.Random

// 配色
private val SBg: Color get() = AppColor.background
private val SSurface: Color get() = AppColor.backgroundElevated
private val SBorder: Color get() = AppColor.stroke
private val SMuted: Color get() = AppColor.textMuted
private val SLight: Color get() = AppColor.textSecondary
private val SWhite: Color get() = AppColor.textPrimary
private val SAccent: Color get() = AppColor.accent
class SettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SettingsManager.init(this)
        enableEdgeToEdge()
        setContent {
            NegativeSpaceTheme {
                SettingsContent { finish() }
            }
        }
    }
}

@Composable
private fun SettingsContent(onBack: () -> Unit) {
    var loaded by remember { mutableStateOf(false) }

    // 智能图像处理
    var autoEnhance by remember { mutableStateOf(SettingsManager.autoEnhance) }
    var clarityOptimize by remember { mutableStateOf(SettingsManager.clarityOptimize) }
    var resolutionUpscale by remember { mutableStateOf(SettingsManager.resolutionUpscale) }
    var defaultFilter by remember { mutableStateOf(SettingsManager.defaultFilter) }
    var processingMode by remember { mutableStateOf(SettingsManager.processingMode) }

    // AI 智能助手
    var jimengConnected by remember { mutableStateOf(SettingsManager.jimengApiKey.isNotEmpty()) }
    var autoCaption by remember { mutableStateOf(SettingsManager.autoCaption) }
    var autoBeautify by remember { mutableStateOf(SettingsManager.autoBeautify) }
    var autoPublish by remember { mutableStateOf(SettingsManager.autoPublish) }
    var watermarkEnabled by remember { mutableStateOf(SettingsManager.watermarkEnabled) }
    var aiCoach by remember { mutableStateOf(SettingsManager.aiCoachEnabled) }
    var aiCoachVoice by remember { mutableStateOf(SettingsManager.aiCoachVoice) }

    // 构图辅助
    var compositionEnabled by remember { mutableStateOf(SettingsManager.compositionEnabled) }
    var compositionMode by remember { mutableStateOf(SettingsManager.compositionMode) }
    var showCompositionPicker by remember { mutableStateOf(false) }

    // 地图标记
    var showOtherMarkers by remember { mutableStateOf(SettingsManager.showOtherMarkers) }
    var autoTagLocation by remember { mutableStateOf(SettingsManager.autoTagLocation) }

    // 选择弹窗
    var showFilterPicker by remember { mutableStateOf(false) }
    var showModePicker by remember { mutableStateOf(false) }
    var showJimengDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var showThemePicker by remember { mutableStateOf(false) }

    val ctx = LocalContext.current
    // 真实缓存体积（之前这里写死成"约 128 MB"，纯装饰）
    var cacheBytes by remember { mutableStateOf(0L) }
    var cacheClearing by remember { mutableStateOf(false) }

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

    Box(Modifier.fillMaxSize().background(SBg)) {
        AnimatedVisibility(visible = loaded, enter = fadeIn(), exit = fadeOut()) {
            Column(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 40.dp)
            ) {
                // 顶部
                Spacer(Modifier.height(16.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.ArrowBack, "返回",
                        tint = SLight,
                        modifier = Modifier
                            .size(22.dp)
                            .clickable(remember { MutableInteractionSource() }, null) { onBack() }
                    )
                    Spacer(Modifier.width(16.dp))
                    Text("设 置", fontSize = 20.sp, color = SWhite, fontWeight = FontWeight.Medium, letterSpacing = 5.sp)
                }
                Spacer(Modifier.height(24.dp))

                // ===================== 外观 =====================
                SectionTitle("外观", Icons.Default.Palette)
                SectionCard {
                    SelectRow("主题", ThemeRuntime.label()) { showThemePicker = true }
                }
                Spacer(Modifier.height(8.dp))

                // ===================== 智能图像处理 =====================
                SectionTitle("智能图像处理", Icons.Default.AutoFixHigh)
                SectionCard {
                    ToggleRow("自动增强", "拍摄后自动优化亮度、对比度、色彩", autoEnhance) { autoEnhance = it; SettingsManager.autoEnhance = it }
                    Divider()
                    ToggleRow("清晰度优化", "智能锐化，提升图像边缘细节", clarityOptimize) { clarityOptimize = it; SettingsManager.clarityOptimize = it }
                    Divider()
                    ToggleRow("分辨率增强", "AI 超分辨率，提升图片清晰度", resolutionUpscale) { resolutionUpscale = it; SettingsManager.resolutionUpscale = it }
                    Divider()
                    SelectRow("默认滤镜风格", defaultFilter) { showFilterPicker = true }
                    Divider()
                    SelectRow("处理模式", processingMode) { showModePicker = true }
                }
                Spacer(Modifier.height(8.dp))

                // ===================== AI 智能助手 =====================
                SectionTitle("AI 智能助手", Icons.Default.SmartToy)
                SectionCard {
                    StatusRow(
                        "即梦 API",
                        if (jimengConnected) "已连接" else "未配置",
                        if (jimengConnected) Color(0xFF4CAF50) else Color(0xFFFF9800)
                    ) { showJimengDialog = true }
                    Divider()
                    ToggleRow("自动文案生成", "根据图像内容智能匹配拍摄文案", autoCaption) { autoCaption = it; SettingsManager.autoCaption = it }
                    Divider()
                    ToggleRow("拍摄后自动美化", "自动应用智能滤镜和色彩优化", autoBeautify) { autoBeautify = it; SettingsManager.autoBeautify = it }
                    Divider()
                    ToggleRow("自动发布作品", "美化完成后直接发布到我的作品", autoPublish) { autoPublish = it; SettingsManager.autoPublish = it }
                    Divider()
                    ToggleRow(
                        "署名水印",
                        "出片时在右下角压上「留白」与账号名，随图幅等比",
                        watermarkEnabled
                    ) { watermarkEnabled = it; SettingsManager.watermarkEnabled = it }
                }
                Spacer(Modifier.height(8.dp))

                // ===================== 构图辅助 =====================
                SectionTitle("构图辅助", Icons.Default.GridOn)
                SectionCard {
                    ToggleRow("启用构图辅助", "相机预览框显示构图引导线", compositionEnabled) {
                        compositionEnabled = it; SettingsManager.compositionEnabled = it
                    }
                    Divider()
                    SelectRow("构图模式", compositionModeLabel(compositionMode)) { showCompositionPicker = true }
                    Divider()
                    ToggleRow(
                        "AI 构图教练", "实时给构图分与“往右半步”这类建议（需登录）", aiCoach
                    ) { aiCoach = it; SettingsManager.aiCoachEnabled = it }
                    Divider()
                    ToggleRow(
                        "语音播报", "把建议读出来；公共场合建议关闭", aiCoachVoice
                    ) { aiCoachVoice = it; SettingsManager.aiCoachVoice = it }
                    Divider()
                }
                Spacer(Modifier.height(8.dp))

                // ===================== 地图标记 =====================
                SectionTitle("地图标记", Icons.Default.Map)
                SectionCard {
                    ToggleRow("显示其他用户标记", "在地图上查看他人拍摄地点和文案", showOtherMarkers) { showOtherMarkers = it; SettingsManager.showOtherMarkers = it }
                    Divider()
                    ToggleRow("自动标记拍摄地点", "拍照时自动记录 GPS 位置信息", autoTagLocation) { autoTagLocation = it; SettingsManager.autoTagLocation = it }
                }
                Spacer(Modifier.height(8.dp))

                // ===================== 通用 =====================
                SectionTitle("通用", Icons.Default.Settings)
                SectionCard {
                    ActionRow(
                        "清除图片缓存",
                        if (cacheClearing) "正在清理…" else "当前占用 ${formatBytes(cacheBytes)}"
                    ) {
                        if (!cacheClearing) cacheClearing = true
                    }
                    Divider()
                    ActionRow("关于", "版本 1.0.0 · 毕业设计") {
                        showAboutDialog = true
                    }
                }

                Spacer(Modifier.height(20.dp))
            }
        }

        // ========== 选择弹窗 ==========
        if (showThemePicker) {
            PickerDialog(
                title = "主题",
                options = listOf("浅色", "深色", "跟随系统"),
                selected = ThemeRuntime.label(),
                onSelect = { label ->
                    ThemeRuntime.set(
                        when (label) {
                            "深色" -> ThemeRuntime.DARK
                            "跟随系统" -> ThemeRuntime.SYSTEM
                            else -> ThemeRuntime.LIGHT
                        }
                    )
                    showThemePicker = false
                },
                onDismiss = { showThemePicker = false }
            )
        }
        if (showFilterPicker) {
            PickerDialog(
                title = "默认滤镜风格",
                options = listOf("通透自然", "冷调胶片", "暖调复古", "清新绿调", "黑白极简"),
                selected = defaultFilter,
                onSelect = { defaultFilter = it; SettingsManager.defaultFilter = it; showFilterPicker = false },
                onDismiss = { showFilterPicker = false }
            )
        }
        if (showModePicker) {
            PickerDialog(
                title = "处理模式",
                options = listOf("本地算法", "云端 API", "混合模式"),
                selected = processingMode,
                onSelect = { processingMode = it; SettingsManager.processingMode = it; showModePicker = false },
                onDismiss = { showModePicker = false }
            )
        }
        if (showCompositionPicker) {
            PickerDialog(
                title = "构图模式",
                options = listOf("三分法网格", "黄金比例", "对角线", "中心对称", "水平仪"),
                selected = compositionModeLabel(compositionMode),
                onSelect = { label ->
                    compositionMode = compositionModeFromLabel(label)
                    SettingsManager.compositionMode = compositionMode
                    showCompositionPicker = false
                },
                onDismiss = { showCompositionPicker = false }
            )
        }
        if (showJimengDialog) {
            JimengApiDialog(
                connected = jimengConnected,
                onConnect = { key ->
                    SettingsManager.jimengApiKey = key
                    jimengConnected = true
                    showJimengDialog = false
                },
                onDisconnect = {
                    SettingsManager.jimengApiKey = ""
                    jimengConnected = false
                    showJimengDialog = false
                },
                onDismiss = { showJimengDialog = false }
            )
        }
        if (showAboutDialog) {
            AboutDialog(onDismiss = { showAboutDialog = false })
        }
    }
}

// ===================== 组件 =====================

@Composable
private fun SectionTitle(title: String, icon: ImageVector) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(vertical = 12.dp)
    ) {
        Icon(icon, null, tint = SAccent.copy(alpha = 0.7f), modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(
            title,
            fontSize = 13.sp,
            color = SLight,
            fontWeight = FontWeight.Medium,
            letterSpacing = 2.sp
        )
    }
}

@Composable
private fun SectionCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(SSurface)
            .border(0.5.dp, SBorder, RoundedCornerShape(16.dp))
    ) {
        content()
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, color = SWhite)
            Spacer(Modifier.height(3.dp))
            Text(subtitle, fontSize = 11.sp, color = SMuted)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = SAccent,
                checkedTrackColor = SAccent.copy(alpha = 0.3f),
                uncheckedThumbColor = Color(0xFF666666),
                uncheckedTrackColor = Color(0xFF222222)
            )
        )
    }
}

@Composable
private fun SelectRow(title: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(remember { MutableInteractionSource() }, null) { onClick() }
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, fontSize = 15.sp, color = SWhite, modifier = Modifier.weight(1f))
        Text(value, fontSize = 13.sp, color = SAccent.copy(alpha = 0.8f))
        Spacer(Modifier.width(6.dp))
        Icon(Icons.Default.ChevronRight, null, tint = SMuted, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun StatusRow(title: String, status: String, statusColor: Color, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(remember { MutableInteractionSource() }, null) { onClick() }
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, fontSize = 15.sp, color = SWhite, modifier = Modifier.weight(1f))
        Box(
            Modifier
                .size(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(statusColor)
        )
        Spacer(Modifier.width(8.dp))
        Text(status, fontSize = 13.sp, color = statusColor)
        Spacer(Modifier.width(6.dp))
        Icon(Icons.Default.ChevronRight, null, tint = SMuted, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun ActionRow(title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(remember { MutableInteractionSource() }, null) { onClick() }
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, color = SWhite)
            Spacer(Modifier.height(3.dp))
            Text(subtitle, fontSize = 11.sp, color = SMuted)
        }
        Icon(Icons.Default.ChevronRight, null, tint = SMuted, modifier = Modifier.size(18.dp))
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
private fun PickerDialog(
    title: String,
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF1A1A1A),
        title = { Text(title, color = SWhite, fontSize = 17.sp) },
        text = {
            Column {
                options.forEach { option ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable(remember { MutableInteractionSource() }, null) { onSelect(option) }
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            option,
                            fontSize = 15.sp,
                            color = if (option == selected) SAccent else SLight,
                            modifier = Modifier.weight(1f)
                        )
                        if (option == selected) {
                            Icon(Icons.Default.Check, null, tint = SAccent, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("取消", color = SMuted) }
        }
    )
}

@Composable
private fun JimengApiDialog(
    connected: Boolean,
    onConnect: (String) -> Unit,
    onDisconnect: () -> Unit,
    onDismiss: () -> Unit
) {
    var apiKey by remember { mutableStateOf(SettingsManager.jimengApiKey) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF1A1A1A),
        title = { Text("即梦 API 配置", color = SWhite, fontSize = 17.sp) },
        text = {
            Column {
                Text(
                    "配置即梦 API 后，可使用云端智能图像处理能力：超分辨率、风格迁移、智能抠图等。",
                    fontSize = 13.sp,
                    color = SLight.copy(alpha = 0.7f),
                    lineHeight = 20.sp
                )
                Spacer(Modifier.height(16.dp))
                if (connected) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xFF4CAF50)))
                        Spacer(Modifier.width(8.dp))
                        Text("API 已连接", fontSize = 14.sp, color = Color(0xFF4CAF50))
                    }
                } else {
                    OutlinedTextField(
                        value = apiKey,
                        onValueChange = { apiKey = it },
                        placeholder = { Text("输入 API Key", color = SMuted, fontSize = 13.sp) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = SWhite,
                            unfocusedTextColor = SWhite,
                            focusedBorderColor = SAccent,
                            unfocusedBorderColor = SBorder,
                            cursorColor = SAccent
                        ),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                }
            }
        },
        confirmButton = {
            if (connected) {
                TextButton(onClick = onDisconnect) { Text("断开连接", color = Color(0xFFFF6B6B)) }
            } else {
                TextButton(onClick = { onConnect(apiKey) }) { Text("连接", color = SAccent) }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消", color = SMuted) }
        }
    )
}

@Composable
private fun AboutDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF1A1A1A),
        title = { Text("关于", color = SWhite, fontSize = 17.sp) },
        text = {
            Column {
                Text("留白 NEGATIVE SPACE", fontSize = 20.sp, color = SWhite, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(6.dp))
                Text("版本 1.0.0", fontSize = 13.sp, color = SMuted)
                Spacer(Modifier.height(16.dp))
                Text(
                    "基于数字图像智能处理与智能Agent的移动端应用设计与实现",
                    fontSize = 13.sp,
                    color = SLight.copy(alpha = 0.7f),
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

private fun compositionModeLabel(mode: String): String = when (mode) {
    "thirds" -> "三分法网格"
    "golden" -> "黄金比例"
    "diagonal" -> "对角线"
    "center" -> "中心对称"
    "level" -> "水平仪"
    else -> "三分法网格"
}

private fun compositionModeFromLabel(label: String): String = when (label) {
    "三分法网格" -> "thirds"
    "黄金比例" -> "golden"
    "对角线" -> "diagonal"
    "中心对称" -> "center"
    "水平仪" -> "level"
    else -> "thirds"
}

// ==================== 缓存统计与清理 ====================

/** 统计 cacheDir 的真实占用 —— 之前这里写死 "约 128 MB"，是个假数字 */
private fun computeCacheSize(ctx: android.content.Context): Long {
    return try {
        ctx.cacheDir.walkTopDown()
            .filter { it.isFile }
            .sumOf { it.length() }
    } catch (e: Exception) {
        0L
    }
}

/** 清空 cacheDir（Coil 的磁盘缓存、Agent 中间产物都在这里） */
private fun clearAppCache(ctx: android.content.Context): Long {
    val before = computeCacheSize(ctx)
    return try {
        ctx.cacheDir.listFiles()?.forEach { file ->
            runCatching { file.deleteRecursively() }
        }
        before
    } catch (e: Exception) {
        0L
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes <= 0 -> "0 B"
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    bytes < 1024L * 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f MB", bytes / 1024.0 / 1024.0)
    else -> String.format(java.util.Locale.US, "%.2f GB", bytes / 1024.0 / 1024.0 / 1024.0)
}
