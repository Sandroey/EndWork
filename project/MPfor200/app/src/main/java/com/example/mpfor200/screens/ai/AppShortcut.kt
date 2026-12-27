package com.example.mpfor200.screens.ai

import com.example.mpfor200.ui.theme.ThemeRuntime
import com.example.mpfor200.agent.appintent.ThemeDecision
import com.example.mpfor200.agent.appintent.ThemeIssue

/** 自动执行只接受本机识别出的单个明确请求，服务端卡片和历史消息均不能启动倒计时。 */
internal enum class AppShortcut(val title: String, val path: String, val theme: String? = null, val watermark: Boolean? = null) {
    Dark("切换到深色模式", "设置 · 外观", theme = ThemeRuntime.DARK),
    Light("切换到浅色模式", "设置 · 外观", theme = ThemeRuntime.LIGHT),
    System("主题跟随系统", "设置 · 外观", theme = ThemeRuntime.SYSTEM),
    MarkOn("开启署名水印", "设置 · 署名水印", watermark = true),
    MarkOff("关闭署名水印", "设置 · 署名水印", watermark = false),
    MarkMenu("查看水印设置", "设置 · 署名水印"),
    ThemeMenu("查看主题设置", "设置 · 外观"),
    Map("打开地图", "首页 · 本地地图"),
    Settings("打开设置", "我的 · 设置")
}

private val polite = Regex("^(请问|请|想问一下|麻烦|帮我|给我|我想要|我想|我要|能不能|能否|可以|如何|怎样|怎么|在哪里|在哪|本软件|这个软件|本应用|留白|把|将|的|在|里|拍摄时|拍照时|主题(?=调|切|换|改|设置为))+")
private val ending = Regex("(一下|可以吗|好吗|吗|吧|呢|谢谢|在哪里|在哪|从哪里打开|怎么开|怎么打开|如何打开|怎么设置|怎么调节|怎么切换|怎么调)$")
private val switchOn = Regex("^(打开|开启|启用|开一下|使用|切换到|切换成|切换为|切换|换成|改成|改为|设置为|设为|设置成|设置|调整为|调成|调节成|调节|调到|进入|前往|跳转到|转到|去|查看|显示|开)(一下)?(本软件|应用|相机|照片|拍摄|设置里|设置中)?(里|中)?的?")
private val switchOff = Regex("^(关闭|取消|关掉|关|停用|禁用|退出)")
private val suffix = Regex("(打开|开启|关闭|关掉|取消|启用|停用|切换到|改成|调成|设置为)$")

internal fun appShortcutFor(message: String): AppShortcut? {
    var text = message.replace(Regex("[\\s，,。？！?!]"), "").lowercase()
    if (text.length !in 2..64 || listOf("不要", "别", "不想", "不用", "不能", "无法", "禁止").any(text::contains)) return null
    val locateOnly = text.contains("在哪") || text.contains("哪里")
    val explicitChange = Regex("我想要?|我要|打开|开启|启用|切换|换成|改成|设置|跟随|调|怎么开|怎么关|关闭|关掉|关水印|取消|停用|禁用|退出|使用|开水印|帮我开").containsMatchIn(text)
    text = text.replace(Regex("^(请问|请|麻烦|我想|帮我|在|把|将)*(这个|本|该)?(软件|应用|app)(中|里|内)?的?"), "")
        .replace(polite, "").replace(ending, "").replace(ending, "")
        .replace(Regex("(怎么|如何)(关闭|取消|关掉)$"), "$2")
    if (text in listOf("设置", "设置页", "软件设置")) return AppShortcut.Settings
    val trailing = suffix.find(text)?.value.orEmpty()
    if (trailing.isNotEmpty()) text = trailing + text.dropLast(trailing.length)
    val off = switchOff.containsMatchIn(text)
    val target = text.replace(if (off) switchOff else switchOn, "")
        .removePrefix("本软件的").removePrefix("主题为").removePrefix("界面")
    val command = when (target) {
        "深色", "暗色", "深色模式", "暗色模式", "深色主题", "黑夜模式", "夜间模式", "暗黑模式", "深色外观", "darkmode" ->
            if (off) AppShortcut.Light else AppShortcut.Dark
        "浅色", "浅色模式", "浅色主题", "明亮模式", "浅色外观", "lightmode" ->
            if (off) AppShortcut.Dark else AppShortcut.Light
        "跟随系统", "主题跟随系统", "系统主题", "自动主题" -> if (off) null else AppShortcut.System
        "水印", "署名水印", "拍摄水印", "照片水印", "相机水印" ->
            if (off) AppShortcut.MarkOff else AppShortcut.MarkOn
        "地图", "本地地图", "摄影地图", "作品地图", "地图页面", "地图页" -> if (off) null else AppShortcut.Map
        "设置", "设置页", "设置页面", "软件设置", "应用设置" -> if (off) null else AppShortcut.Settings
        "主题", "主题设置", "外观" -> if (off) null else AppShortcut.ThemeMenu
        "水印设置" -> if (off) null else AppShortcut.MarkMenu
        else -> null
    }
    if (locateOnly || !explicitChange) {
        if (command?.watermark != null) return AppShortcut.MarkMenu
        if (command?.theme != null) return AppShortcut.ThemeMenu
    }
    return command
}

// Theme actions now have their own contextual, trusted local dispatch. This helper
// preserves all other legacy shortcuts and cannot restart the old automatic theme Guide.
internal fun ordinaryNonThemeShortcutFor(message:String):AppShortcut? =
    appShortcutFor(message)?.takeUnless { it.theme!=null || it==AppShortcut.ThemeMenu }

private fun AppShortcut?.isLegacyTheme()=this?.let { it.theme!=null || it==AppShortcut.ThemeMenu }==true

/**
 * Do not convert an ordinary image-color edit into an app theme. In an image workspace
 * an explicit app-theme noun (or a phrase the old theme shortcut would intercept)
 * is handled locally as clarification, not forwarded to a new cloud route. The
 * selected image's actual processing/consent decision remains its existing route.
 */
internal fun handleThemeLocally(message:String,decision:ThemeDecision,selectedImagePresent:Boolean):Boolean {
    val oldTheme=appShortcutFor(message).isLegacyTheme()
    if(decision==ThemeDecision.NotApplicable) return oldTheme
    if(decision==ThemeDecision.Unsupported(ThemeIssue.SYSTEM_SETTING_UNSUPPORTED) ||
        selectedImagePresent && decision==ThemeDecision.Clarify(ThemeIssue.SELECTED_OR_PHOTO_CONTEXT)) {
        val compact=message.filterNot(Char::isWhitespace).lowercase(java.util.Locale.ROOT)
        val appThemeNoun=listOf("主题","界面","外观","浅色模式","深色模式","暗色模式","明亮模式","暗黑模式",
            "跟随系统","lightmode","darkmode","lighttheme","darktheme","androidtheme","iostheme").any(compact::contains)
        // General OS settings / camera permission questions retain their original route.
        return oldTheme || appThemeNoun
    }
    return true
}

/** Only these explicit user navigation requests directly open the fixed settings page. */
internal fun explicitlyOpenThemeSettings(message:String):Boolean =
    message.replace(Regex("[\\s，,。！!？?]+"),"") in
        setOf("打开主题设置","打开外观","查看主题设置","进入主题设置")
