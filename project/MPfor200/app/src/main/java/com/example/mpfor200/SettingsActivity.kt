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
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mpfor200.tools.SettingsManager
import com.example.mpfor200.ui.glass.LiquidGlassSelectPopup
import com.example.mpfor200.ui.glass.LiquidGlassSelectTrigger
import com.example.mpfor200.ui.glass.LiquidGlassSwitch
import com.example.mpfor200.ui.glass.LiquidSelectOption
import com.example.mpfor200.ui.glass.LiquidSlideConfirmDialog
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

class SettingsActivity : ComponentActivity() {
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
private fun SettingsContent(onBack: () -> Unit) {
    var loaded by remember { mutableStateOf(false) }

    // 拍摄与出片核心偏好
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

    val ctx = LocalContext.current
    val view = LocalView.current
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

    Box(
        Modifier
            .fillMaxSize()
            .background(SBg)
            .onGloballyPositioned { rootCoords = it }
    ) {
        AnimatedVisibility(visible = loaded, enter = fadeIn(), exit = fadeOut()) {
            Column(
                Modifier
                    .fillMaxSize()
                    .layerBackdrop(settingsBackdrop)
                    .background(SBg)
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
                        onClick = onBack,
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
                            .clickable(remember { MutableInteractionSource() }, null) {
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
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                showThemePicker = !showThemePicker
                            },
                            onPositioned = { coords ->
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
                        title = "署名水印",
                        subtitle = "出片时在右下角压上「留白」与账号名，随图幅等比",
                        checked = watermarkEnabled
                    ) {
                        watermarkEnabled = it
                        SettingsManager.watermarkEnabled = it
                    }
                    Divider()
                    ToggleRow(
                        title = "自动记录拍摄地点",
                        subtitle = "拍照时自动写入 GPS 位置信息，用于本地地图标记",
                        checked = autoTagLocation
                    ) {
                        autoTagLocation = it
                        SettingsManager.autoTagLocation = it
                    }
                    Divider()
                    ToggleRow(
                        title = "自动发布作品",
                        subtitle = "AI 拍摄处理完成后自动发布到社区",
                        checked = autoPublish
                    ) {
                        autoPublish = it
                        SettingsManager.autoPublish = it
                    }
                }
                Spacer(Modifier.height(10.dp))

                // ===================== 通用 =====================
                SectionTitle("通用", Icons.Rounded.Settings)
                SectionCard {
                    ActionRow(
                        title = "清除图片缓存",
                        subtitle = if (cacheClearing) "正在清理…" else "当前占用 ${formatBytes(cacheBytes)}"
                    ) {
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
                        subtitle = "版本 $versionName · 毕业设计"
                    ) {
                        showAboutDialog = true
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
            onSelect = { mode ->
                ThemeRuntime.set(mode)
                showThemePicker = false
            },
            onToggleTrigger = {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                showThemePicker = !showThemePicker
            },
            onDismiss = { showThemePicker = false },
            onMorphActiveChange = { themeMorphActive = it },
            onSnapJoltChange = { themeSnapJolt = it }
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

        if (showAboutDialog) {
            AboutDialog(versionName = versionName, onDismiss = { showAboutDialog = false })
        }
    }
}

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
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, fontSize = 15.sp, color = SWhite, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(3.dp))
            Text(subtitle, fontSize = 12.sp, color = SMuted, lineHeight = 16.sp)
        }
        LiquidGlassSwitch(
            checked = checked,
            onCheckedChange = onChange,
            surfaceColor = SSurface
        )
    }
}

@Composable
private fun ActionRow(title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(remember { MutableInteractionSource() }, null) { onClick() }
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
private fun AboutDialog(versionName: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AppColor.backgroundElevated,
        title = { Text("关于", color = SWhite, fontSize = 17.sp) },
        text = {
            Column {
                Text("留白 NEGATIVE SPACE", fontSize = 20.sp, color = SWhite, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(6.dp))
                Text("版本 $versionName", fontSize = 13.sp, color = SMuted)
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
