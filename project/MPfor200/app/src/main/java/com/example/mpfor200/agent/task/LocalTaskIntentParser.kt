package com.example.mpfor200.agent.task

internal sealed interface LocalTaskPreflight {
    data object NormalChat : LocalTaskPreflight
    /** Only the existing exact short photography preset, not generic chat or a cloud task. */
    data object LegacyPreset : LocalTaskPreflight
    data class Clarify(val reason: String) : LocalTaskPreflight
    data class Draft(val task: PhotoTask, val explicitNetworkDeny: Boolean,
        val explicitLocalDestination: Boolean) : LocalTaskPreflight
}

/** Narrow deterministic preflight. Do not send Draft/Clarify to ordinary chat or model. */
internal object LocalTaskIntentParser {
    private val denyWords = listOf(
        "禁止联网","不要联网","不联网","不连网","别连网","不要连网","禁止连网","不许连网","不连接网络","不要连接网络","禁止上传","不要上传","不上传","不准上传","不许上传",
        "不允许上传","不能上传","不得上传","请勿上传","严禁上传","别上传",
        "禁止外传","不许外传","不允许外传","不要外传","不要外发","不外发","别外发","不准外发",
        "别发到网上","不要发到网上","不许发到网上","不要传到服务器","不允许发送到服务器",
        "禁止发送到服务器","仅本机处理","只在本机处理","仅在设备内处理","只在设备内处理",
        "只在本地处理","离线处理","完全离线","不要发到云端","不用云端","拒绝联网"
    )
    private val localWords = listOf("只存手机","只保存到手机","仅存本机","只保存本地","仅本地保存","只保存在本地",
        "仅保存在设备上","只保存到相册","仅存本地相册","只留在手机","只留在本机","仅留在手机","只保存","不要发布","不发布","别发帖","不发到社区")
    private val privacySignals = listOf("禁止","不要","不准","不许","不能","不允许","不得","严禁","请勿","勿",
        "别","不想","拒绝","只","仅","保密","私密","隐私")
    private val networkSignals = listOf("联网","上传","云端","离线","发布","发帖","网络","互联网","服务器",
        "网上","外传","外发","外泄","发出去","传出去","发给","传给","发送","发到","传到","分享","共享","公开","泄露","传输","外部服务","离开设备","离开手机","设备内","设备上","本机处理","本地处理")
    private val photoSignals = listOf("帮我拍","我要拍","我想拍","拍夜市","拍人像","拍出","摄影任务","拍照任务","拍一张","按快门")
    private val cloudSignals = listOf("上传","联网","云端","即梦","在线处理","发帖","发布","生成式","云修","服务器",
        "网上","外传","外发","外泄","发送","分享","网络","公开")
    private val englishPrivacy = Regex("""(?i)\b(?:do\s*not|don't|don’t|never|must\s*not|cannot|can't|no|without|forbid|avoid|not\s+allowed)\b.{0,100}\b(?:upload|send|share|publish|post|transfer|network|internet|online|cloud|server)\b|\b(?:offline|local\s+only|on[- ]device\s+only|device[- ]only|stay\s+on\s+(?:the\s+)?device|keep\s+.{0,40}\s+(?:private|local|on\s+device|on\s+(?:the|my|this)\s+phone))\b""")
    private val englishPhoto = Regex("""(?i)\b(?:take|shoot|capture)\s+(?:me\s+)?(?:a\s+|the\s+|this\s+)?(?:photo|picture|portrait)\b""")
    // Finite negated transfer grammar. Bare 发/传 needs a real boundary, object or direction.
    // In particular, ordinary "别发黄/白/紫" must not be treated as a transfer prohibition.
    private val transferNegation = "(?:不允许|不可以|不准|不许|不要|不能|不得|请勿|严禁|禁止|拒绝|别|勿|不)"
    private val transferModifier = "(?:(?:再|先|自动|直接|擅自|继续|随便)){0,2}"
    private val transferObject = "(?:这张(?:照片|图片|原图|图像|图)?|这幅(?:照片|图片|图像|图)?|那张(?:照片|图片|原图|图像|图)|那幅(?:照片|图片|图像|图)|这个图|照片|图片|原图|图像|文件|图|它)"
    // An otherwise unspecified object only refers to the photo with selected/explicit photo context.
    private val referentialObject = "(?:$transferObject|这个|那个|这些|那些|那张|那幅)"
    private val transferRecipient = "(?:其他人|任何人|他人|别人|朋友|同学|同事|亲友|他们|她们|他|她|群里|群聊|群组|群|朋友圈|微信|微博|社区|网上|网络|互联网|外网|外部服务|服务器|云端|云|社交平台|外面|外)"
    private fun negatedTransfer(objectCue: String): Regex {
        val tail = """(?:$|[，。！？、,.;!?:；：]|[吧呢啦哈哦啊呀嘛呗了]|$objectCue|[黄白紫红蓝绿灰黑](?:色)?(?:照片|图片|图)|到|给|出去|外|上网|网上|服务器|别人|他人|社区|云|朋友圈|群里|群|微信|微博|社交平台)"""
        // Bounded object and recipient/direction prefixes, in either order, e.g. 把图给别人发 / 往群里发.
        val prefix = "(?:(?:(?:把|将)?$objectCue|(?:给|向|往|到|对|在|让)$transferRecipient)$transferModifier){0,2}"
        return Regex("$transferNegation$transferModifier$prefix(?:上传|发送|外传|转发|外发|传输|(?:传|发)$tail)")
    }
    private val shortTransfer = negatedTransfer(transferObject)
    private val referentialTransfer = negatedTransfer(referentialObject)
    // In a photo context, an explicit request not to show others the photo needs local clarification.
    // Bare 看 is not a transfer signal; the receiver and disclosure verb are both required.
    private val privateDisclosure = Regex("$transferNegation$transferModifier(?:(?:把|将)?$referentialObject$transferModifier)?(?:给|让|交给|展示给)$transferRecipient(?:看|看到|查看|观看|浏览|知道)")
    // Remove only a complete ordinary color-appearance cue from the generic privacy-word heuristic.
    // The original text is still used for every explicit transfer/permission and hard-protection gate.
    private val colorAppearanceCue = "(?:不允许|不准|不许|不要|不能|别|勿|不)(?:再|太)?发[黄白紫红蓝绿灰暗黑]"
    private val negativeColorAppearance = Regex("""$colorAppearanceCue(?=$|[，。！？、,.;!?:；：]|[吧呢啦哈哦啊呀嘛呗](?:$|[，。！？、,.;!?:；：])|(?:也|且|并且|并|和|但)$colorAppearanceCue)""")
    private val signWords = listOf("招牌上的字别变","招牌保持清楚","招牌清楚","招牌不变","保护文字","文字别变","文字不变","灯牌文字")
    private val faceWords = listOf("保留人脸","保护人脸","人脸不变","人脸别变")
    private val backgroundWords = listOf("背景不变","保护背景","保持背景")
    private val geometryWords = listOf("保护原始几何","保持原始几何","构图不变")

    fun preflight(raw: String, activeTask: Boolean = false, forcePhotoTask: Boolean = false,
        selectedImagePresent: Boolean = false, exactLegacyPreset: () -> Boolean = { false },
        idFactory: () -> String = { newTaskId("task") }): LocalTaskPreflight {
        val text = raw.filterNot(Char::isWhitespace)
        val explicitDeny = denyWords.any { it in text }
        val localDestination = localWords.any { it in text }
        val englishPrivateRequest = englishPrivacy.containsMatchIn(raw)
        val photoContent = listOf("照片","图片","原图","成片","拍照","拍摄","摄影","人脸","图像").any { it in text }
        val photoLike = photoContent || listOf("这张图","这幅图","这个图").any { it in text }
        val explicitPhotoContext = selectedImagePresent || photoLike || activeTask || forcePhotoTask
        val shortTransferRisk = (shortTransfer.containsMatchIn(text) &&
            (explicitPhotoContext || text.length <= 12 || networkSignals.any { it in text })) ||
            (explicitPhotoContext && referentialTransfer.containsMatchIn(text))
        val disclosureRisk = explicitPhotoContext && privateDisclosure.containsMatchIn(text)
        val selectedPrivacy = selectedImagePresent && listOf("隐私","保密","私密","不公开","仅本机","只留本机","本机内","本地调色","离线").any { it in text }
        val hardConstraint = (signWords + faceWords + backgroundWords + geometryWords).any { it in text }
        val selectedProtection = selectedImagePresent && (hardConstraint ||
            (listOf("招牌","牌匾","灯牌","文字","字","人脸","脸","背景","构图","原始几何").any { it in text } &&
                listOf("保留","保持","保护","别变","不变","不要变","不能变","不许变","别改","不改","不要改","不能改","不许改","别动","不要动","不能动").any { it in text }))
        val withoutColorAppearance = negativeColorAppearance.replace(text,"")
        val privacy = explicitDeny || localDestination || englishPrivateRequest || shortTransferRisk || disclosureRisk || selectedPrivacy || selectedProtection ||
            (privacySignals.any { it in withoutColorAppearance } && (networkSignals.any { it in text } || photoContent)) ||
            listOf("离线","设备内处理","本机处理","本地处理","不出手机","不出设备","不外传").any { it in text }
        val englishPhotoRequest = englishPhoto.containsMatchIn(raw)
        val uncertainPhrase = listOf("不是不要","不是不","并非","不禁止","不限制","不要不","尽量不","最好不","除非","如果允许").any { it in text }
        val photo = photoSignals.any { it in text } || text in setOf("拍照","拍摄","摄影") ||
            (privacy && listOf("拍照","拍摄","摄影","照片").any { it in text }) || englishPhotoRequest
        // A trusted, pure existing whole-phrase matcher may preserve the old short camera card.
        // Never consult it when privacy, unresolved policy, selected-image context or a local task wins.
        if (!activeTask && !forcePhotoTask && !selectedImagePresent && !privacy && !uncertainPhrase &&
            !englishPhotoRequest && !hardConstraint && cloudSignals.none { it in text } && text.length in 2..48) {
            val matched = try { exactLegacyPreset() } catch (_: Exception) {
                return LocalTaskPreflight.Clarify("无法可靠匹配旧拍摄预设；本轮不会联网。")
            }
            if (matched) return LocalTaskPreflight.LegacyPreset
        }
        if (!activeTask && !forcePhotoTask && !privacy && !photo) return LocalTaskPreflight.NormalChat
        if (text.isBlank() || text.length > 2000 || englishPrivateRequest || englishPhotoRequest ||
            (privacy && !explicitDeny && !localDestination) || uncertainPhrase)
            return LocalTaskPreflight.Clarify("请明确本机处理限制；本轮不会联网。")
        var remaining = text
        for (word in (denyWords + localWords).sortedByDescending(String::length)) remaining = remaining.replace(word, "")
        if (cloudSignals.any { it in remaining })
            return LocalTaskPreflight.Clarify("M1只支持本机处理；联网、云精修和发布尚未启用。")
        if (activeTask && !photo) return LocalTaskPreflight.Clarify("请在当前任务卡修改目标和限制，保留原任务直到重新确认。")

        val night = listOf("夜景","夜市","夜晚","晚上","低光","低照","暗光").any { it in text }
        val person = listOf("人像","人物","摊主","人脸","行人","人清楚").any { it in text }
        val trails = listOf("拖影","光轨","轨迹","动感").any { it in text }
        val backlit = listOf("逆光","背光").any { it in text }
        val warm = listOf("暖色","暖光","暖一点","暖调").any { it in text }
        val sharp = listOf("人脸要清楚","人脸清楚","人清楚","人物清楚","人物清晰","人脸清晰","清晰人像").any { it in text }
        val sign = listOf("招牌","文字","灯牌","标牌").any { it in text }
        val preserveSign = signWords.any { it in text }
        if ((!photo && !night && !person && !trails && !(forcePhotoTask && "拍照" in text)) || (trails && sharp))
            return LocalTaskPreflight.Clarify("请明确想拍的主体和目标；不自动提交云端。")
        if (sign && !preserveSign) return LocalTaskPreflight.Clarify("请确认是否保护招牌文字。")
        val knownConstraints = signWords + faceWords + backgroundWords + geometryWords + listOf("保留暖色","保持暖色","保留暖光","保留拖影","保留原色")
        for (phrase in knownConstraints) remaining = remaining.replace(phrase, "")
        if (listOf("保护","别变","不能改","不要改","不许","不要动","不变","保留","禁止","不要","不准","只允许").any { it in remaining })
            return LocalTaskPreflight.Clarify("还有无法可靠识别的保护条件，请在本机任务卡明确。")

        val goal = when {
            trails -> "motion_trails_at_night"
            backlit && person -> "backlit_portrait"
            night && person -> "portrait_at_night"
            night -> "static_low_light"
            else -> "general_photo"
        }
        val priorities = buildList {
            if (trails) add("preserve_motion_trails")
            if (sharp || (person && !trails)) add("face_sharpness")
            if (warm) add("preserve_warmth")
            if (night) add("reduce_noise")
            if (backlit) add("protect_highlights")
            if (isEmpty()) add("preserve_colors")
        }
        val protection = buildList {
            if (preserveSign) add("sign_text")
            if (faceWords.any { it in text }) add("person_face")
            if (backgroundWords.any { it in text }) add("static_background")
            if (geometryWords.any { it in text }) add("original_geometry")
        }
        val tools = buildList {
            add("analyze")
            if (night && !trails) add("denoise")
            if (sharp || (person && !trails)) add("sharpen")
            if (warm) { add("apply_filter"); add("auto_filter_local") }
            add("save_gallery")
        }
        return LocalTaskPreflight.Draft(PhotoTask(idFactory(), 1, goal, priorities, protection,
            TaskPolicy.local(), tools, TaskCapture("photo", false)), explicitDeny, localDestination)
    }
}
