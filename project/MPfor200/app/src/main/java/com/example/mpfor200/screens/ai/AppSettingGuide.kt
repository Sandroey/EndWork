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

    // Question / locate-only cues (never auto-mutate when user is asking where/how/what)
    private val questionOnlyCues = listOf(
        "在哪", "哪里", "怎么开", "怎么关", "怎么打开", "怎么关闭", "怎么设置", "怎么用",
        "如何开", "如何关", "如何打开", "如何关闭", "如何设置", "怎样", "是什么", "什么意思",
        "有什么用", "有啥用", "介绍", "说明", "解释", "对比", "区别", "哪个好", "好不好", "吗？"
    )
    // Polite imperative request ("可以帮我打开水印吗？" IS an explicit request, not a how-to question)
    private val politeRequestCues = listOf("帮我", "给我", "替我", "请你", "请帮")

    private val enableVerbs = Regex(
        "(?:打开|开启|启用|开一下|打开一下|帮我开|给我开|替我开|打开这个|设为开|设为开启|调成开|调为开|切到云端|切换为云端|切换成云端|使用云端|改用云端|加上|开$|开了$|打开吧|开启吧)"
    )
    private val disableVerbs = Regex(
        "(?:关闭|关掉|取消|停用|禁用|关闭一下|关一下|帮我关|给我关|替我关|设为关|设为关闭|调成关|切回本地|切到本地|切换为本地|切换成本地|改用本地|只用本地|使用本地|关$|关了$|关掉吧|关闭吧)"
    )
    // Words indicating user explicitly wants LOCAL camera filter (i.e. cloudCameraFilters = false)
    private val localFilterDirect = listOf("本地滤镜", "本地处理", "本机滤镜", "本机处理")

    fun plan(raw: String): AppSettingPlan? {
        val compact = raw.replace(Regex("[\\s，,。！!；;]+"), "").lowercase()
        if (compact.length !in 2..80) return null
        if (negationCues.any(compact::contains)) return null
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

        // Determine if user is asking where/how/what vs explicitly requesting ON/OFF
        val isPoliteImperative = politeRequestCues.any(compact::contains)
        val hasQuestionCue = questionOnlyCues.any { cue ->
            if (cue == "吗？") compact.endsWith("吗？") || compact.endsWith("吗?")
            else compact.contains(cue)
        }
        val cleanForVerbs = compact.trimEnd('?', '？', '吗', '呢', '吧', '呀', '啊', '啦')
        val hasDisable = disableVerbs.containsMatchIn(cleanForVerbs)
        val hasEnable = enableVerbs.containsMatchIn(cleanForVerbs)

        // If user says "切回本地滤镜" / "用本地滤镜" / "开启本地滤镜" -> cloudCameraFilters = false
        val wantsLocalFilter = target == AppSettingTarget.CLOUD_FILTERS &&
            localFilterDirect.any(cleanForVerbs::contains) && !cleanForVerbs.contains("云端")

        if (hasQuestionCue && !isPoliteImperative) {
            return AppSettingPlan(target, desiredToggle = null)
        }
        if (hasDisable && hasEnable) {
            return AppSettingPlan(target, desiredToggle = null)
        }
        if (wantsLocalFilter && (hasEnable || hasDisable || cleanForVerbs.contains("切") || cleanForVerbs.contains("用"))) {
            return AppSettingPlan(target, desiredToggle = false)
        }
        if (hasDisable) {
            return AppSettingPlan(target, desiredToggle = false)
        }
        if (hasEnable) {
            return AppSettingPlan(target, desiredToggle = true)
        }
        // Bare mention (e.g. "水印", "自动发布作品", "云端滤镜") -> locate only + shrink rim!
        return AppSettingPlan(target, desiredToggle = null)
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
