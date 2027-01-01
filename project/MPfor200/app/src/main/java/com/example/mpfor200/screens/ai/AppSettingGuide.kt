package com.example.mpfor200.screens.ai

import com.example.mpfor200.tools.SettingsManager

/**
 * Declarative registry of all navigable/operable items inside SettingsContent
 * (excluding Theme which uses its dedicated 3-mode ThemeIntentPlanner + GuidedThemeTarget).
 *
 * Adding a new setting here automatically enables:
 *  - Natural-language explicit ON/OFF recognition -> chat-to-work handoff -> animated
 *    step-by-step locate, focus ripple, toggle, verify & return to AI chat.
 *  - Ambiguous / inquiry recognition -> numbered manual steps in chat + chat-to-work
 *    handoff -> animated step-by-step locate + target-shrinking rainbow marquee (no mutation).
 *  - Server-returned `settings` card upgrading into in-app locate-only guidance.
 */
internal enum class AppSettingKind { TOGGLE, ACTION_ROW }

internal enum class AppSettingTarget(
    val title: String,
    val section: String,
    val kind: AppSettingKind,
    val impactNoteOn: String? = null,
    val aliases: List<String>,
    val manualSteps: String,
    val locateHint: String
) {
    WATERMARK(
        title = "署名水印",
        section = "拍摄与出片",
        kind = AppSettingKind.TOGGLE,
        aliases = listOf(
            "署名水印", "拍摄水印", "照片水印", "相机水印", "出片水印",
            "留白水印", "右下角水印", "右下角署名", "右下角留白", "水印", "署名"
        ),
        manualSteps = "可以在留白里这样设置「署名水印」：\n" +
            "1. 打开底部「我的」→ 右上角「设置」\n" +
            "2. 在「拍摄与出片」栏找到「署名水印」\n" +
            "3. 按需要点击右侧开关开启或关闭\n\n" +
            "也可以点击下方选项卡切到「工作」，让我一步步带你定位到该开关。",
        locateHint = "已定位「署名水印」，开关由你决定"
    ),
    AUTO_PUBLISH(
        title = "自动发布作品",
        section = "拍摄与出片",
        kind = AppSettingKind.TOGGLE,
        impactNoteOn = "开启后 AI 拍摄处理完成会自动发布到社区",
        aliases = listOf(
            "自动发布作品", "自动发布", "自动发作品", "自动发帖",
            "自动发到社区", "拍完自动发布", "拍完自动发", "处理完自动发布"
        ),
        manualSteps = "可以在留白里这样设置「自动发布作品」：\n" +
            "1. 打开底部「我的」→ 右上角「设置」\n" +
            "2. 在「拍摄与出片」栏找到「自动发布作品」\n" +
            "3. 按需要点击右侧开关开启或关闭\n\n" +
            "也可以点击下方选项卡切到「工作」，让我一步步带你定位到该开关。",
        locateHint = "已定位「自动发布作品」，开关由你决定"
    ),
    AUTO_LOCATION(
        title = "自动记录拍摄地点",
        section = "拍摄与出片",
        kind = AppSettingKind.TOGGLE,
        impactNoteOn = "开启后拍照时会自动写入 GPS 位置信息用于地图标记",
        aliases = listOf(
            "自动记录拍摄地点", "记录拍摄地点", "自动记录地点", "自动记地点",
            "拍照记录地点", "自动标记地点", "拍照定位", "拍摄定位", "照片定位",
            "gps位置", "gps信息", "记录gps", "自动写入位置", "自动定位开关", "地点记录"
        ),
        manualSteps = "可以在留白里这样设置「自动记录拍摄地点」：\n" +
            "1. 打开底部「我的」→ 右上角「设置」\n" +
            "2. 在「拍摄与出片」栏找到「自动记录拍摄地点」\n" +
            "3. 按需要点击右侧开关开启或关闭\n\n" +
            "也可以点击下方选项卡切到「工作」，让我一步步带你定位到该开关。",
        locateHint = "已定位「自动记录拍摄地点」，开关由你决定"
    ),
    CLOUD_FILTERS(
        title = "拍摄滤镜 · 云端处理",
        section = "拍摄与出片",
        kind = AppSettingKind.TOGGLE,
        impactNoteOn = "开启后拍摄滤镜会上传照片与提示词至即梦云端处理",
        aliases = listOf(
            "拍摄滤镜云端处理", "云端滤镜", "即梦滤镜", "滤镜云端处理",
            "相机云端滤镜", "云端相机滤镜", "云端处理滤镜", "拍摄滤镜本地处理",
            "本地滤镜", "滤镜本地处理", "本地处理滤镜", "拍摄滤镜开关", "拍摄滤镜设置"
        ),
        manualSteps = "可以在留白里这样切换「拍摄滤镜（本地/云端处理）」：\n" +
            "1. 打开底部「我的」→ 右上角「设置」\n" +
            "2. 在「拍摄与出片」栏找到「拍摄滤镜」\n" +
            "3. 开启为云端即梦处理，关闭则仅在本机套用滤镜\n\n" +
            "也可以点击下方选项卡切到「工作」，让我一步步带你定位到该开关。",
        locateHint = "已定位「拍摄滤镜」，本地或云端由你决定"
    ),
    CLEAR_CACHE(
        title = "清除图片缓存",
        section = "通用",
        kind = AppSettingKind.ACTION_ROW,
        aliases = listOf(
            "清除图片缓存", "清理图片缓存", "清空图片缓存", "清除缓存",
            "清理缓存", "清空缓存", "清缓存", "图片缓存", "释放缓存", "缓存"
        ),
        manualSteps = "可以在留白里这样清理图片缓存：\n" +
            "1. 打开底部「我的」→ 右上角「设置」\n" +
            "2. 在「通用」栏点击「清除图片缓存」\n" +
            "3. 在弹出窗口中滑动滑块确认清理\n\n" +
            "也可以点击下方选项卡切到「工作」，让我一步步带你定位到清理入口。",
        locateHint = "已定位「清除图片缓存」，点击后滑动确认清理"
    ),
    ABOUT(
        title = "关于",
        section = "通用",
        kind = AppSettingKind.ACTION_ROW,
        aliases = listOf(
            "关于留白", "关于软件", "关于应用", "关于页面", "关于页", "打开关于", "查看关于",
            "版本号", "软件版本", "应用版本", "当前版本", "版本信息", "检查版本"
        ),
        manualSteps = "可以在留白里这样查看版本与关于信息：\n" +
            "1. 打开底部「我的」→ 右上角「设置」\n" +
            "2. 滚动到「通用」栏点击「关于」即可查看\n\n" +
            "也可以点击下方选项卡切到「工作」，让我一步步带你定位到「关于」。",
        locateHint = "已定位「关于」，点击即可查看版本信息"
    );

    fun readToggle(): Boolean? = runCatching {
        when (this) {
            WATERMARK -> SettingsManager.watermarkEnabled
            AUTO_PUBLISH -> SettingsManager.autoPublish
            AUTO_LOCATION -> SettingsManager.autoTagLocation
            CLOUD_FILTERS -> SettingsManager.cloudCameraFilters
            CLEAR_CACHE, ABOUT -> null
        }
    }.getOrNull()

    fun writeToggle(enabled: Boolean): Boolean = when (this) {
        WATERMARK -> { SettingsManager.watermarkEnabled = enabled; true }
        AUTO_PUBLISH -> { SettingsManager.autoPublish = enabled; true }
        AUTO_LOCATION -> { SettingsManager.autoTagLocation = enabled; true }
        CLOUD_FILTERS -> { SettingsManager.cloudCameraFilters = enabled; true }
        CLEAR_CACHE, ABOUT -> false
    }
}

/**
 * Planned setting action:
 *  - [desiredToggle] != null: explicit user command to toggle a boolean setting ON or OFF.
 *  - [desiredToggle] == null: ambiguous / inquiry / destructive-row request -> locate only + shrink rim.
 */
internal data class AppSettingPlan(
    val target: AppSettingTarget,
    val desiredToggle: Boolean? = null
) {
    val isLocateOnly: Boolean get() = desiredToggle == null || target.kind != AppSettingKind.TOGGLE

    fun actionVerb(): String = when (desiredToggle) {
        true -> "开启"
        false -> "关闭"
        null -> "查看"
    }

    fun appliedReceipt(): String = when (desiredToggle) {
        true -> "已开启「${target.title}」。"
        false -> "已关闭「${target.title}」。"
        null -> "已前往查看「${target.title}」。"
    }

    fun alreadySetReply(): String = when (desiredToggle) {
        true -> "当前「${target.title}」已经是开启状态，无需重复设置。"
        false -> "当前「${target.title}」已经是关闭状态，无需重复设置。"
        null -> target.manualSteps
    }
}

/**
 * Natural-language planner covering all Settings items (non-theme).
 * Carefully avoids photo-editing prompts, negations, OS settings, and compound multi-actions.
 */
internal object AppSettingPlanner {
    private val negationCues = listOf(
        "不要打开", "不要开启", "不要关闭", "不要关掉", "别打开", "别开启", "别关闭", "别关掉",
        "不想打开", "不想开启", "不想关闭", "不用打开", "不用开启", "不用关闭", "禁止", "打不开"
    )
    private val photoEditCues = listOf(
        "去除照片", "去掉照片", "去照片", "照片上的水印", "图片上的水印", "图上的水印",
        "给照片加", "给图片加", "给这张", "这张照片", "这张图", "这幅图", "修图", "p图", "调色", "滤镜风格"
    )
    private val osSettingCues = listOf("系统设置", "手机设置", "手机权限", "安卓设置", "系统权限")
    private val multiActionSeparators = listOf("并打开", "并关闭", "并切换", "同时打开", "同时关闭", "顺便打开", "顺便关闭")

    // Only a complete, affirmative command can propose changing a setting.
    // A mention, quoted command, conditional clause, or question about a setting
    // is not permission to infer an ON/OFF value.
    private val negatedToggle = Regex(
        "(?:不要|别|不想|不用|不许|不准|请勿|不得|不允许|不必|不需要|不能|不)(?:再|先|直接)?(?:打开|开启|启用|开|关闭|关掉|关|停用|禁用|取消|切回|切到|切换|改用|使用|用|加上)"
    )
    private val delegatedPrefixes = setOf(
        "帮我", "给我", "替我", "请帮我", "请你帮我", "麻烦帮我", "麻烦你帮我", "麻烦你给我",
        "可以帮我", "能帮我", "能不能帮我", "可不可以帮我", "能否帮我", "可否帮我",
        "可以给我", "能否给我", "能否替我"
    )
    private val commandPrefixes = (delegatedPrefixes +
        listOf("请", "请你", "麻烦", "麻烦你", "我想", "我想要", "我要"))
        .sortedByDescending(String::length)
    private val onVerbs = listOf(
        "打开", "开启", "启用", "开", "开一下", "打开一下", "开启一下", "启用一下",
        "设为开", "设为开启", "调成开", "调为开", "加上"
    )
    private val offVerbs = listOf(
        "关闭", "关掉", "取消", "停用", "禁用", "关", "关一下", "关闭一下",
        "设为关", "设为关闭", "调成关", "调为关"
    )
    private val filterSelectionVerbs = listOf(
        "切回", "切到", "切换到", "切换为", "切换成", "改用", "使用", "用", "只用"
    )

    private fun explicitToggle(sentence: String, target: AppSettingTarget): Boolean? {
        var command = sentence.trimEnd('。', '！', '!', '？', '?')
        // A separate trailing courtesy is not an extra action; only strip this
        // complete, final form, never merge arbitrary clauses.
        command = command.removeSuffix("，谢谢").removeSuffix(",谢谢")
        val questionSuffix = listOf("可以吗", "行吗", "好吗", "吗", "么", "呢")
            .firstOrNull { command.endsWith(it) }
        val isQuestion = sentence.any { it == '？' || it == '?' } || questionSuffix != null
        if (questionSuffix != null) command = command.removeSuffix(questionSuffix).removeSuffix("，").removeSuffix(",")

        // "请问，能帮我打开水印吗？" is a real delegated command. Merely
        // asking "请问水印要打开吗" or "打开水印？" is still locate-only.
        val inquiryPrefix = command.startsWith("请问")
        if (inquiryPrefix) command = command.removePrefix("请问").removePrefix("，").removePrefix(",")
        val prefix = commandPrefixes.firstOrNull { command.startsWith(it) }
        if ((isQuestion || inquiryPrefix) && (prefix == null || prefix !in delegatedPrefixes)) return null
        if (prefix != null) command = command.removePrefix(prefix).removePrefix("，").removePrefix(",")
        val objectMarked = command.startsWith("把") || command.startsWith("将")
        if (objectMarked) command = command.drop(1)
        val ending = command.lastOrNull()?.takeIf { it in setOf('吧', '啊', '哈', '呗') }
        if (ending != null) command = command.dropLast(1)
        command = command.removeSuffix("一下")

        // The two names are the same setting's modes. Only this exact direction
        // is established; an ambiguous local-filter cancellation must not enable cloud.
        if (target == AppSettingTarget.CLOUD_FILTERS &&
            command in setOf("从云端滤镜切回本地", "从云端滤镜切回本地滤镜")) return false

        for (alias in target.aliases) {
            // Opening a settings entry is not the same as enabling its switch.
            if (alias.endsWith("设置")) continue
            val inlinePolite = prefix == null && !objectMarked && command.startsWith(alias + "麻烦")
            fun matches(verbs: List<String>) = verbs.any {
                command == it + alias || command == alias + it ||
                    (objectMarked && command == alias + "给" + it) ||
                    (inlinePolite && command == alias + "麻烦" + it)
            }
            // Bare "水印关了" is a report, not an instruction. These colloquial
            // forms need an actual request frame, an object-marker or the imperative 吧.
            val requestFramed = objectMarked || inlinePolite || ending == '吧' ||
                (prefix != null && prefix !in setOf("我想", "我想要", "我要"))
            val on = matches(onVerbs) || (requestFramed && matches(listOf("开起来")))
            val off = matches(offVerbs) || (requestFramed && matches(listOf("关了")))
            if (target == AppSettingTarget.CLOUD_FILTERS) {
                val choose = matches(filterSelectionVerbs)
                val local = alias.contains("本地") || alias.contains("本机")
                // Disabling a local filter is not a request to enable cloud processing.
                if (local) {
                    if (on || choose) return false
                    if (off) return null
                } else if (choose) return true
            }
            if (on) return true
            if (off) return false
        }
        return null
    }

    fun plan(raw: String): AppSettingPlan? {
        val sentence = raw.filterNot(Char::isWhitespace).lowercase()
        val compact = sentence.replace(Regex("[，,。！!；;]+"), "")
        if (compact.length !in 2..80) return null
        // Interrogative pairs are not negations of a command ("能不能帮我…").
        val negationText = compact.replace("能不能", "能否").replace("可不可以", "能否")
            .replace("要不要", "是否").replace("该不该", "是否").replace("应不应该", "是否")
        if (negationCues.any(negationText::contains) || negatedToggle.containsMatchIn(negationText)) return null
        if (photoEditCues.any(compact::contains)) return null
        if (osSettingCues.any(compact::contains)) return null
        if (multiActionSeparators.any(compact::contains)) return null
        // Avoid hijacking ordinary photography / camera-shooting sentences like "我想去拍夜景"
        if (compact.contains("水印") && (compact.contains("去除") || compact.contains("去掉") || compact.contains("消除"))) {
            return null
        }

        // Find all distinct setting targets mentioned by alias
        val matched = AppSettingTarget.entries.filter { target ->
            target.aliases.any { alias -> compact.contains(alias) } ||
                (target == AppSettingTarget.CLOUD_FILTERS && compact in setOf("拍摄滤镜", "拍摄滤镜？", "拍摄滤镜?")) ||
                (target == AppSettingTarget.ABOUT && compact in setOf("关于", "关于？", "关于?", "关于在哪", "关于在哪里"))
        }
        // Ambiguous if more than one distinct setting is referenced in the same prompt
        if (matched.size != 1) return null
        val target = matched.single()

        // Also avoid hijacking if another unrelated destination (map/theme) is requested alongside
        if (compact.contains("地图") || compact.contains("深色模式") || compact.contains("浅色模式")) {
            return null
        }

        // Action rows (Clear Cache / About) are always locate-only for safety
        if (target.kind != AppSettingKind.TOGGLE) {
            return AppSettingPlan(target, desiredToggle = null)
        }

        // Preserve punctuation within the sentence. Joining clauses before matching
        // would turn a conditional or quotation into a mutation proposal.
        return AppSettingPlan(target, desiredToggle = explicitToggle(sentence,target))
    }

    /**
     * Best-effort target inference for upgrading a server-returned `settings` action card
     * into an in-app locate-only Settings guide (never auto-mutates from server text).
     */
    fun inferTargetForLocate(text: String): AppSettingTarget? {
        val compact = text.replace(Regex("[\\s，,。！!？?；;：:]+"), "").lowercase()
        if (compact.isBlank()) return null
        val matched = AppSettingTarget.entries.filter { target ->
            target.aliases.any { alias -> compact.contains(alias) }
        }
        return matched.singleOrNull()
    }
}

/**
 * Live one-shot bridge for executing a user-confirmed boolean toggle inside the mounted
 * SettingsContent overlay, then verifying readback and returning to AI chat.
 */
internal class GuidedSettingVisitUi(
    val plan: AppSettingPlan,
    val reducedMotion: () -> Boolean,
    val onApplied: (Boolean) -> Unit,
    val onCancelled: () -> Unit,
    val canReturn: () -> Boolean
) {
    override fun toString() = "GuidedSettingVisitUi(${plan.target}, ${plan.desiredToggle})"
}
