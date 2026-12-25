package com.example.mpfor200.screens.ai

import com.example.mpfor200.server.AiChatAction

internal enum class CapturePreset(val key: String, val title: String, val detail: String, val advice: String) {
    Night("night", "进入夜景拍摄", "本地 3 秒档 · 自动曝光 · 闪光灯关闭",
        "试试本地夜景模式。相机会根据光线和手持稳定度调整曝光。\n\n先用 1× 主摄取景，按下快门后稳住手机，等合成结束再移动。"),
    Portrait("portrait", "进入人像拍摄", "人像模式 · 主摄 · 自动曝光",
        "试试人像模式。让人物离背景远一点，轻点眼睛附近对焦。"),
    Fast("fast", "进入抓拍模式", "抓拍模式 · 自动曝光",
        "试试抓拍模式。让主体前方留一点空间，跟着运动方向取景。");

    fun action() = AiChatAction("prepare", "camera", title, detail, key)
}

// 整句只有一个目标时可在设备上直接准备卡片。带地点、行程、比较和修图的长句交给对话工具。
internal fun capturePresetFor(text: String): CapturePreset? {
    val compact = text.replace(Regex("[\\s，,。！!]+"), "")
    if (compact.length !in 2..48) return null
    val query = compact
        .replace(Regex("^(请|麻烦|我想要|我想|我要|帮我|给我|带我|现在|直接|试试|去|用相机|切换到|切到|打开|开启|进入|调到|拍摄|拍一张|拍一组|拍个|拍|一下)+"), "")
        .removeSuffix("吧")
    return when (query) {
        "夜景", "夜色", "夜拍", "夜景模式", "夜间拍摄", "城市夜景", "夜景照片", "夜景拍摄", "夜景照" -> CapturePreset.Night
        "人像", "人像照", "人像模式", "人像照片", "人像拍摄" -> CapturePreset.Portrait
        "抓拍", "抓拍模式", "运动抓拍" -> CapturePreset.Fast
        else -> null
    }
}

internal fun acceptsDotOffer(text: String, previous: String): Boolean {
    val answer = text.trim().trimEnd('。', '!', '！', '～').lowercase()
    if (answer !in setOf("好", "好的", "可以", "行", "好呀", "好啊", "可以的", "要", "需要", "嗯", "嗯嗯", "ok", "继续", "按你说的来")) return false
    val tail = previous.trimEnd('。', '！', '?', '？', ' ', '\n').split(Regex("[。！？!?\\n]")).last()
    return Regex("要不要|需要我|是否需要|想不想|我可以|帮你|我来|要我|要.*吗").containsMatchIn(tail)
}

internal fun manualShortcut(action: AiChatAction): AppShortcut? = when (action.type) {
    "app_shortcut" -> AppShortcut.entries.firstOrNull { it.name == action.extra }
    "prepare" -> when (action.extra) {
        "dark" -> AppShortcut.Dark
        "light" -> AppShortcut.Light
        "mark_on" -> AppShortcut.MarkOn
        "mark_off" -> AppShortcut.MarkOff
        "map" -> AppShortcut.Map
        else -> null
    }
    else -> null
}

internal fun dotParagraphs(text: String): List<String> =
    text.trim().split(Regex("\\n\\s*\\n+|\\n(?=\\s*(?:[·•●]|\\d{1,2}[、.]))"))
        .map { it.trim().removePrefix("·").removePrefix("•").trim() }
        .filter { it.isNotEmpty() }
