package com.example.mpfor200.screens.ai

/** Routing facts only: a local clarification is NOT a local task, and no route grants transport. */
internal sealed interface AgentRequestRoute {
    data object NotReady : AgentRequestRoute
    data object PrivateNotice : AgentRequestRoute
    data class Legacy(val chat: Boolean) : AgentRequestRoute
    data class LegacyPreset(val preset: CapturePreset) : AgentRequestRoute
}

/** Bounded preflight based on previously verified finite privacy predicates. No task/storage/model. */
internal object AgentRequestPreflight {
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
    private val transferRecipient = "(?:其他用户|陌生人|外人|人家|其他人|任何人|他人|别人|朋友|同学|同事|亲友|他们|她们|他|她|群里|群聊|群组|群|朋友圈|微信|微博|社区|网上|网络|互联网|外网|外部服务|服务器|云端|云|社交平台|外面|外)"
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

    fun route(raw: String, selectedImagePresent: Boolean, chatMode: Boolean,
        exactPreset: () -> CapturePreset? = { null },
        ordinaryShortcut: () -> Boolean = { false }): AgentRequestRoute {
        if (raw.isBlank() || raw.length > 8000 || '\u0000' in raw) return AgentRequestRoute.NotReady
        var i = 0
        while (i < raw.length) {
            val c = raw[i++]
            if (c.isHighSurrogate()) {
                if (i == raw.length || !raw[i++].isLowSurrogate()) return AgentRequestRoute.NotReady
            } else if (c.isLowSurrogate()) return AgentRequestRoute.NotReady
        }
        val text = raw.filterNot(Char::isWhitespace)
        val explicitDeny = denyWords.any { it in text }
        val localDestination = localWords.any { it in text }
        val englishPrivateRequest = englishPrivacy.containsMatchIn(raw)
        val photoContent = listOf("照片","图片","原图","成片","拍照","拍摄","摄影","人脸","图像").any { it in text }
        val photoLike = photoContent || listOf("这张图","这幅图","这个图").any { it in text }
        val explicitPhotoContext = selectedImagePresent || photoLike
        val shortTransferRisk = (shortTransfer.containsMatchIn(text) &&
            (explicitPhotoContext || text.length <= 12 || networkSignals.any { it in text })) ||
            (explicitPhotoContext && referentialTransfer.containsMatchIn(text))
        val disclosureRisk = explicitPhotoContext && privateDisclosure.containsMatchIn(text)
        // Explicit refusal to expose a photo through social posting, not ordinary sun/light language.
        val noSocialPost = (explicitPhotoContext || text.length <= 12) &&
            Regex("$transferNegation$transferModifier(?:晒出去|晒到朋友圈)").containsMatchIn(text)
        val selectedPrivacy = selectedImagePresent && listOf("隐私","保密","私密","不公开","仅本机","只留本机","本机内","本地调色","离线").any { it in text }
        val hardConstraint = (signWords + faceWords + backgroundWords + geometryWords).any { it in text }
        val selectedProtection = selectedImagePresent && (hardConstraint ||
            (listOf("招牌","牌匾","灯牌","文字","字","人脸","脸","背景","构图","原始几何").any { it in text } &&
                listOf("保留","保持","保护","别变","不变","不要变","不能变","不许变","别改","不改","不要改","不能改","不许改","别动","不要动","不能动").any { it in text }))
        val withoutColorAppearance = negativeColorAppearance.replace(text,"")
        val privacy = explicitDeny || localDestination || englishPrivateRequest || shortTransferRisk || disclosureRisk || noSocialPost || selectedPrivacy || selectedProtection ||
            (privacySignals.any { it in withoutColorAppearance } && (networkSignals.any { it in text } || photoContent)) ||
            listOf("离线","设备内处理","本机处理","本地处理","不出手机","不出设备","不外传").any { it in text }
        val englishPhotoRequest = englishPhoto.containsMatchIn(raw)
        val uncertainPhrase = listOf("不是不要","不是不","并非","不禁止","不限制","不要不","尽量不","最好不","除非","如果允许").any { it in text }
        // Recognized privacy and unresolved hard protection always win. No matched phrase
        // is permission to upload a photo: the selected-image path separately requires consent.
        if (privacy || (hardConstraint && photoLike)) return AgentRequestRoute.PrivateNotice
        if (!selectedImagePresent && !uncertainPhrase && !englishPhotoRequest && !hardConstraint &&
            cloudSignals.none { it in text } && text.length in 2..48) {
            val preset = try { exactPreset() } catch (_: Exception) { return AgentRequestRoute.NotReady }
            if (preset != null) return AgentRequestRoute.LegacyPreset(preset)
        }
        val shortcut = if (!selectedImagePresent && !chatMode) try { ordinaryShortcut() }
            catch (_: Exception) { return AgentRequestRoute.NotReady } else false
        return AgentRequestRoute.Legacy(chatMode || shortcut)
    }
}
