package com.example.mpfor200.screens.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppShortcutTest {
    @Test fun understandsSettingsAndMapRequests() {
        mapOf(
            "调节深色模式" to AppShortcut.Dark,
            "深色模式怎么打开？" to AppShortcut.Dark,
            "这个软件里的深色模式怎么调节？" to AppShortcut.Dark,
            "水印怎么关闭" to AppShortcut.MarkOff,
            "水印在哪里" to AppShortcut.MarkMenu,
            "署名水印？" to AppShortcut.MarkMenu,
            "深色模式" to AppShortcut.ThemeMenu,
            "主题设置在哪" to AppShortcut.ThemeMenu,
            "请帮我打开相机里的水印" to AppShortcut.MarkOn,
            "帮我把主题调成深色模式" to AppShortcut.Dark,
            "打开水印" to AppShortcut.MarkOn,
            "拍摄时怎么打开署名水印" to AppShortcut.MarkOn,
            "请帮我把照片水印关掉" to AppShortcut.MarkOff,
            "关闭深色模式" to AppShortcut.Light,
            "切换到浅色模式" to AppShortcut.Light,
            "主题跟随系统" to AppShortcut.System,
            "打开地图" to AppShortcut.Map,
            "本地地图在哪里？" to AppShortcut.Map,
            "可以帮我打开设置吗" to AppShortcut.Settings
        ).forEach { (text, expected) -> assertEquals(text, expected, appShortcutFor(text)) }
    }

    @Test fun noAutomaticActionsForNegationEditingOrMultipleCommands() {
        listOf("不要打开水印", "打不开地图怎么办", "怎么去除照片上的水印", "我不想打开地图",
            "深色模式和浅色模式哪个省电？", "关闭水印并打开地图", "删除照片", "开启自动发布",
            "请打开定位", "附近哪里能拍到好看的地图", "请给图片加上深色水印", "暗色调",
            "把这张照片调成深色", "关闭地图", "帮我打开系统设置").forEach {
            assertNull(it, appShortcutFor(it))
        }
    }
}
