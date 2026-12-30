package com.example.mpfor200.agent.photography

import com.example.mpfor200.imaging.CameraLook
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

internal enum class RecipeLighting { UNKNOWN, DAYLIGHT, INDOOR, NIGHT, SUNSET }
internal enum class RecipeSubject { GENERAL, STREET, LANDSCAPE, PORTRAIT, FOREST }
internal enum class RecipeBrand { NONE, NIKON_INSPIRED, RX100_INSPIRED }
internal enum class RecipeTone { DEFAULT, ORIGINAL, CLEAN, SOFT, WARM, COOL, FILM, MONOCHROME, HONG_KONG }
internal enum class RecipeContrast { DEFAULT, LOW, HIGH }

/** Only current, user-grounded preferences; never infer device capability from a model. */
internal data class AgentCameraPreferences(
    val lighting: RecipeLighting = RecipeLighting.UNKNOWN,
    val subject: RecipeSubject = RecipeSubject.GENERAL,
    val brand: RecipeBrand = RecipeBrand.NONE,
    val tone: RecipeTone = RecipeTone.DEFAULT,
    val contrast: RecipeContrast = RecipeContrast.DEFAULT,
    val requestedEvTenths: Int? = null,
    val requestedStrengthPercent: Int? = null
)

/**
 * A caller may pass a preceding user capture preference from the same live ordinary page.
 * Not saved history, model output, ownership proof or permission to perform an action.
 */
internal data class AgentCameraContext(
    val ordinaryNoImage: Boolean,
    val previousUserCapture: AgentCameraPreferences? = null
)

/** Optional structured suggestion, never authority; checked against grounded user input. */
internal data class AgentCameraHint(val capture: Boolean, val preferences: AgentCameraPreferences)

internal enum class RecipeClarification {
    CAPTURE_CONTEXT_MISSING, CONFLICTING_PREFERENCES, UNSUPPORTED_CONTROL,
    UNSUPPORTED_EV, UNSUPPORTED_STRENGTH, ORIGINAL_CONFLICT, LOOK_UNAVAILABLE, MODEL_HINT_CONFLICT
}

internal sealed interface AgentCameraProposal {
    data object NotApplicable : AgentCameraProposal
    data class Clarify(val reason: RecipeClarification) : AgentCameraProposal
    data class Proposed(val recipe: AgentCameraRecipe) : AgentCameraProposal
}

/** Local catalog IDs, not legacy ordinal mapping, official camera profiles or physical lenses. */
internal enum class AgentRecipeLook(val id: String) {
    ORIGINAL("S01"), COOL_SOFT("S04"), WARM_SOFT("S05"), RETRO_FILM("S07"),
    HONG_KONG_LIGHTS("S09"), CLEAN_DAYLIGHT("S14"), FOREST("S15"),
    GOLDEN_LIGHT("S16"), CLASSIC_MONO("S17")
}

/** Fixed execution requirements for this one proposed standard-photo session, not grants. */
internal enum class RecipeEffect {
    CONFIGURE_LOCAL, PREVIEW_LOCAL, USER_SHUTTER, SAVE_CAPTURE_LOCAL,
    AUTO_SHUTTER, CLOUD_FILTER, CLOUD_COACH, AUTO_AGENT, GPS, PUBLISH, HIGH_RESOLUTION
}

internal object AgentRecipeEffects {
    fun permits(effect: RecipeEffect, actualManualShutter: Boolean = false): Boolean = when (effect) {
        RecipeEffect.CONFIGURE_LOCAL, RecipeEffect.PREVIEW_LOCAL -> true
        RecipeEffect.USER_SHUTTER, RecipeEffect.SAVE_CAPTURE_LOCAL -> actualManualShutter
        else -> false
    }
}

/**
 * An immutable proposed recipe. There is deliberately no camera/session authority, source URI,
 * token, raw prompt, location, persisted task, or applied/completed flag here.
 */
internal class AgentCameraRecipe internal constructor(
    val preferences: AgentCameraPreferences,
    val look: AgentRecipeLook,
    val localLookLabel: String,
    val strengthPercent: Int,
    val desiredEvTenths: Int
) {
    init {
        val actual = CameraLook.options(false).singleOrNull {
            it.id == look.id && !it.cloudOnly && !it.backlightOnly
        }
        require(actual != null && actual.label == localLookLabel)
        require(strengthPercent in 0..100)
        require((look == AgentRecipeLook.ORIGINAL) == (strengthPercent == 0))
        require(preferences.requestedStrengthPercent == null || preferences.requestedStrengthPercent == strengthPercent)
        require(AgentCameraRecipePlanner.evUiIndex(desiredEvTenths) != null)
        require(preferences.requestedEvTenths == null || preferences.requestedEvTenths == desiredEvTenths)
        require(preferences.tone != RecipeTone.ORIGINAL ||
            (look == AgentRecipeLook.ORIGINAL && preferences.brand == RecipeBrand.NONE &&
                preferences.contrast == RecipeContrast.DEFAULT))
    }
    val approximateBrandLook: Boolean get() = preferences.brand != RecipeBrand.NONE
    val explicitEv: Boolean get() = preferences.requestedEvTenths != null
    val modeId: String get() = "photo"
    val aspectId: String get() = "4_3"
    val rear: Boolean get() = true
    val zoom: Float get() = 1f
    val autoExposure: Boolean get() = true
    val autoWhiteBalance: Boolean get() = true
    val aeAwbUnlocked: Boolean get() = true
    val flashOff: Boolean get() = true
    val hdrOff: Boolean get() = true
    val nativeSingleCapture: Boolean get() = true
    val resolutionTier: Int get() = 0
    val neutralPalette: Boolean get() = true
    val cloudOff: Boolean get() = true
    val coachOff: Boolean get() = true
    val automaticAgentOff: Boolean get() = true
    val gpsOff: Boolean get() = true
    val publicationOff: Boolean get() = true
    val autoShutterOff: Boolean get() = true
}

/**
 * A conservative offline fallback and validation of typed suggestions. A brand by itself is
 * not a camera instruction. Any emitted card is a suggestion, never an automatic navigation.
 */
internal object AgentCameraRecipePlanner {
    // Existing CameraScreen EV_OPTIONS, as integer tenths, preserving the exact UI slots.
    private val evSlots = listOf(-20, -17, -13, -10, -7, -3, 0, 3, 7, 10, 13, 17, 20)
    internal fun evUiIndex(valueTenths: Int): Int? = evSlots.indexOf(valueTenths).takeIf { it >= 0 }

    private val evPrefix = Regex("""(?:曝光补偿|(?<![a-z0-9])ev\b)\s*(?:[:=为设到]\s*)?([+-]?\d{1,2}(?:\.\d{1,3})?)(?![\d.])""")
    private val evSuffix = Regex("""(?<![\d.])([+-]?\d{1,2}(?:\.\d{1,3})?)\s*ev\b""")
    private val evMention = Regex("""曝光补偿|(?<![a-z])ev\b""")
    private val strength = Regex("""(?:滤镜强度|强度|filter strength)\s*(?:[:=为设到]\s*)?(\d{1,3})\s*%""")
    private val zoomNumber = Regex("""(?<![a-z0-9.])(\d{1,3}(?:\.\d{1,3})?)\s*(?:x\b|×|倍)""")
    private val ratioNumber = Regex("""(?<!\d)(\d{1,2})\s*[:/]\s*(\d{1,2})(?!\d)""")
    private val ambiguousNumberRange = Regex("""\d(?:\.\d+)?\s*(?:或者|还是|或|~|～|至|到|/|\bto\b)\s*[+-]?\d""")
    private val ambiguousStrengthRange = Regex("""\d{1,3}\s*%?\s*(?:或者|还是|或|~|～|至|到|/|\bto\b)\s*\d{1,3}\s*%""")
    private val negativePreference = Regex("""(?:不要|别|不许|不想|不用|不需要|不设|不调|no\s+|avoid\s+)(?:\s*)(?:尼康|nikon|索尼黑卡|rx100|黑白|单色|胶片|复古|暖色|暖调|冷调|冷色|清透|通透|柔和|高对比|低对比|高反差|低反差|曝光补偿|ev\b|滤镜强度)""")

    // A self-contained style preference offers a preview. It cannot navigate or
    // authorize a shutter. Questions and references to an existing photo stay in chat.
    private val stylePreference = Regex(
        """(?:我)?(?:比较|特别|更|很)?(?:喜欢|偏爱|偏好|想试试|想要)(?:一点|这种|那种)?(?:复古胶片|胶片感?|复古胶卷|黑白|单色|清透|自然色|暖调|冷调|柔和)(?:的)?(?:风格|色调|滤镜|质感|效果|感)?[。！!~～]*"""
    )
    fun inferLocal(raw: String, context: AgentCameraContext, hint: AgentCameraHint? = null): AgentCameraProposal {
        if (!context.ordinaryNoImage || raw.isBlank()) return AgentCameraProposal.NotApplicable
        val text = normalize(raw) ?: return AgentCameraProposal.NotApplicable
        // Explanations, purchasing/comparing camera models, negative requests and editing a
        // selected or existing photo stay in ordinary Q&A/privacy-aware routes.
        if (has(text, "不要拍", "别拍", "不想拍", "无需拍", "不用拍", "don't take", "do not shoot",
                "是什么", "区别", "区别在哪", "参数介绍", "参数对比", "相机评测", "值得买吗", "买哪款",
                "拍照怎么样", "拍摄怎么样", "拍照效果如何", "拍摄效果如何", "拍照效果怎么样",
                "拍摄效果怎么样", "成像怎么样", "画质怎么样", "拍照好不好", "拍摄好不好",
                "拍人像怎么样", "拍人像效果如何", "拍人像效果怎么样", "拍人像好不好",
                "compare camera", "camera specs", "what is", "photo quality", "这张图", "这张照片", "已有照片",
                "修图", "p图", "edit this photo", "retouch")) return AgentCameraProposal.NotApplicable

        val wantsCapture = stylePreference.matches(text.filterNot(Char::isWhitespace)) ||
            has(text, "想拍", "拍照", "拍摄", "拍一张", "拍出", "拍人像", "打开相机", "帮我拍",
            "给我拍", "相机预设", "调相机", "take a photo", "take photos", "shoot a photo", "photograph")
        // An explicit future capture plus paid editing is a mixed request, not authorization
        // for either action. Existing-image or standalone editing stays in its own route.
        if (has(text, "精修")) return if (wantsCapture && has(text, "即梦精修"))
            AgentCameraProposal.Clarify(RecipeClarification.UNSUPPORTED_CONTROL)
        else AgentCameraProposal.NotApplicable
        val brands = buildSet {
            if (has(text, "尼康", "nikon")) add(RecipeBrand.NIKON_INSPIRED)
            if (has(text, "索尼黑卡", "rx100", "rx-100", "sony black card")) add(RecipeBrand.RX100_INSPIRED)
        }
        val otherBrand = has(text, "富士", "佳能", "徕卡", "莱卡", "哈苏", "柯达", "canon", "fuji",
            "leica", "hasselblad", "kodak", "ccd") ||
            (has(text, "索尼", "sony") && RecipeBrand.RX100_INSPIRED !in brands)
        val lighting = buildSet {
            if (has(text, "白天", "日光", "晴天", "daylight")) add(RecipeLighting.DAYLIGHT)
            if (has(text, "室内", "indoor")) add(RecipeLighting.INDOOR)
            if (has(text, "夜景", "夜晚", "晚上", "night", "低光")) add(RecipeLighting.NIGHT)
            if (has(text, "日落", "夕阳", "黄昏", "sunset", "golden hour")) add(RecipeLighting.SUNSET)
        }
        // "黄昏暖金" is a coherent sunset, not an extra artificial camera mode.
        val subjects = buildSet {
            if (has(text, "街拍", "街景", "街巷", "street photography")) add(RecipeSubject.STREET)
            if (has(text, "风景", "建筑", "景色", "landscape")) add(RecipeSubject.LANDSCAPE)
            if (has(text, "人像", "人物", "portrait")) add(RecipeSubject.PORTRAIT)
            if (has(text, "森林", "树林", "森系", "forest")) add(RecipeSubject.FOREST)
        }
        val tones = buildSet {
            if (has(text, "原图", "原色", "原始色彩", "不加滤镜", "不要加滤镜", "别加滤镜",
                    "别用滤镜", "不要滤镜", "不允许滤镜", "不调色", "别调色", "保持原色", "保留原色",
                    "no filter", "original colors"))
                add(RecipeTone.ORIGINAL)
            if (has(text, "清透", "通透", "自然色", "自然风格", "clean look", "natural colors"))
                add(RecipeTone.CLEAN)
            if (has(text, "柔和", "柔软", "柔光", "soft tone")) add(RecipeTone.SOFT)
            if (has(text, "暖调", "暖色", "暖金", "暖阳", "warm tone")) add(RecipeTone.WARM)
            if (has(text, "冷调", "冷色", "青绿", "偏冷", "cool tone")) add(RecipeTone.COOL)
            if (has(text, "胶片", "复古胶卷", "film look", "retro film")) add(RecipeTone.FILM)
            if (has(text, "黑白", "单色", "black and white", "monochrome")) add(RecipeTone.MONOCHROME)
            if (has(text, "港风", "hong kong style")) add(RecipeTone.HONG_KONG)
        }
        val contrasts = buildSet {
            if (has(text, "低对比", "低反差", "low contrast")) add(RecipeContrast.LOW)
            if (has(text, "高对比", "高反差", "high contrast")) add(RecipeContrast.HIGH)
        }
        val evTerms = (evPrefix.findAll(text) + evSuffix.findAll(text)).toList()
        val evMatches = evTerms.map { it.groupValues[1] }
        val evMentions = evMention.findAll(text).toList()
        val hasEv = evMentions.isNotEmpty()
        val strengths = strength.findAll(text).map { it.groupValues[1].toIntOrNull() }.toList()
        val hasStrength = has(text, "强度", "filter strength")
        val styleContext = brands.isNotEmpty() || otherBrand || lighting.isNotEmpty() || subjects.isNotEmpty() ||
            tones.isNotEmpty() || contrasts.isNotEmpty() || hasEv || hasStrength
        if (!wantsCapture && tones.isNotEmpty() && (negativePreference.containsMatchIn(text) ||
                has(text,"不喜欢","不爱","不想","不希望","讨厌","为什么","怎么样","如何","怎么","吗","?","？")))
            return AgentCameraProposal.NotApplicable
        val previous = context.previousUserCapture
        if (!wantsCapture && (previous == null || !styleContext)) {
            return if (brands.isNotEmpty() || otherBrand || hint?.capture == true)
                AgentCameraProposal.Clarify(RecipeClarification.CAPTURE_CONTEXT_MISSING)
            else AgentCameraProposal.NotApplicable
        }
        if (hint?.capture == false) return AgentCameraProposal.Clarify(RecipeClarification.MODEL_HINT_CONFLICT)
        if (otherBrand) return AgentCameraProposal.Clarify(RecipeClarification.UNSUPPORTED_CONTROL)
        // A specific forest is a kind of landscape; a street portrait still has a human subject.
        val resolvedSubjects = when (subjects) {
            setOf(RecipeSubject.FOREST, RecipeSubject.LANDSCAPE) -> setOf(RecipeSubject.FOREST)
            setOf(RecipeSubject.PORTRAIT, RecipeSubject.STREET) -> setOf(RecipeSubject.PORTRAIT)
            else -> subjects
        }
        // Known coherent tone combinations can refine a suggestion without discarding either wish.
        val resolvedTones = when (tones) {
            setOf(RecipeTone.CLEAN, RecipeTone.SOFT) -> setOf(RecipeTone.SOFT)
            setOf(RecipeTone.WARM, RecipeTone.SOFT) -> setOf(RecipeTone.WARM)
            setOf(RecipeTone.COOL, RecipeTone.SOFT) -> setOf(RecipeTone.COOL)
            else -> tones
        }
        val impliedLow = tones.size == 2 && RecipeTone.SOFT in tones && resolvedTones.size == 1
        if (negativePreference.containsMatchIn(text) || impliedLow && RecipeContrast.HIGH in contrasts ||
            listOf(brands, lighting, resolvedSubjects, resolvedTones, contrasts).any { it.size > 1 })
            return AgentCameraProposal.Clarify(RecipeClarification.CONFLICTING_PREFERENCES)

        val unsupported = listOf("自动iso", "iso自动", "auto iso", "iso auto", "自动白平衡",
            "awb自动", "auto awb", "自动曝光", "自动快门", "auto shutter",
            "关闭hdr", "hdr关闭", "hdr off", "不启用hdr", "不开hdr")
            .fold(text) { value, supported -> value.replace(supported, "") }
        if (has(unsupported, "raw", "dng", "手动曝光", "手动iso", "iso", "白平衡", "awb",
                "色温", "快门速度", "手动快门", "快门设", "焦距", "focal length",
                "长焦", "广角", "夜景模式", "人像模式", "连拍",
                "高像素", "开启hdr", "开闪光灯", "自动拍摄", "自动发布", "自动上传",
                "云端滤镜", "即梦精修") ||
            Regex("""(?<!\d)1/\d{1,5}\b|\d{2,4}\s*(?:mm\b|毫米)|\d{3,5}\s*k\b|\d{1,3}\s*mp\b|(?<![a-z0-9])hdr\b""").containsMatchIn(unsupported) ||
            zoomNumber.findAll(text).any { it.groupValues[1].toDoubleOrNull() != 1.0 } ||
            ratioNumber.findAll(text).any { it.groupValues[1] != "4" || it.groupValues[2] != "3" })
            return AgentCameraProposal.Clarify(RecipeClarification.UNSUPPORTED_CONTROL)

        val evValues = evMatches.map { toTenths(it) }
        if (hasEv && (evValues.isEmpty() || evValues.any { it == null || evUiIndex(it) == null } ||
                evMentions.any { mention -> evTerms.none { term ->
                    mention.range.first >= term.range.first && mention.range.last <= term.range.last
                } } || ambiguousNumberRange.containsMatchIn(text)))
            return AgentCameraProposal.Clarify(RecipeClarification.UNSUPPORTED_EV)
        if (evValues.distinct().size > 1)
            return AgentCameraProposal.Clarify(RecipeClarification.CONFLICTING_PREFERENCES)
        if (hasStrength && ambiguousStrengthRange.containsMatchIn(text))
            return AgentCameraProposal.Clarify(RecipeClarification.CONFLICTING_PREFERENCES)
        if (hasStrength && strengths.isEmpty() || strengths.any { it == null || it !in 0..100 })
            return AgentCameraProposal.Clarify(RecipeClarification.UNSUPPORTED_STRENGTH)
        if (strengths.distinct().size > 1)
            return AgentCameraProposal.Clarify(RecipeClarification.CONFLICTING_PREFERENCES)

        val prior = previous ?: AgentCameraPreferences()
        val grounded = AgentCameraPreferences(
            lighting.singleOrNull() ?: prior.lighting, resolvedSubjects.singleOrNull() ?: prior.subject,
            brands.singleOrNull() ?: prior.brand, resolvedTones.singleOrNull() ?: prior.tone,
            contrasts.singleOrNull() ?: if (impliedLow) RecipeContrast.LOW else prior.contrast,
            evValues.firstOrNull() ?: prior.requestedEvTenths,
            strengths.firstOrNull() ?: prior.requestedStrengthPercent
        )
        if (hint != null && hint.preferences != grounded)
            return AgentCameraProposal.Clarify(RecipeClarification.MODEL_HINT_CONFLICT)
        return proposeGrounded(grounded)
    }

    /** This is recipe construction, not model dispatch or proof of a user's click. */
    private fun proposeGrounded(p: AgentCameraPreferences): AgentCameraProposal {
        if (p.requestedEvTenths != null && evUiIndex(p.requestedEvTenths) == null)
            return AgentCameraProposal.Clarify(RecipeClarification.UNSUPPORTED_EV)
        if (p.requestedStrengthPercent != null && p.requestedStrengthPercent !in 0..100)
            return AgentCameraProposal.Clarify(RecipeClarification.UNSUPPORTED_STRENGTH)
        if (p.tone == RecipeTone.ORIGINAL && (p.brand != RecipeBrand.NONE ||
                p.contrast != RecipeContrast.DEFAULT || (p.requestedStrengthPercent ?: 0) != 0))
            return AgentCameraProposal.Clarify(RecipeClarification.ORIGINAL_CONFLICT)

        val look = selectLook(p) ?: return AgentCameraProposal.Clarify(RecipeClarification.CONFLICTING_PREFERENCES)
        val actual = CameraLook.options(false).singleOrNull { it.id == look.id && !it.cloudOnly && !it.backlightOnly }
            ?: return AgentCameraProposal.Clarify(RecipeClarification.LOOK_UNAVAILABLE)
        val suggestedStrength = when (look) {
            AgentRecipeLook.ORIGINAL -> 0
            AgentRecipeLook.RETRO_FILM -> when {
                p.lighting == RecipeLighting.NIGHT -> 40
                p.subject == RecipeSubject.PORTRAIT -> 45
                p.lighting == RecipeLighting.INDOOR -> 50
                else -> 60
            }
            AgentRecipeLook.CLASSIC_MONO -> 85
            AgentRecipeLook.HONG_KONG_LIGHTS -> 65
            AgentRecipeLook.CLEAN_DAYLIGHT -> when {
                p.lighting == RecipeLighting.NIGHT -> 35
                p.subject == RecipeSubject.PORTRAIT -> 45
                p.brand == RecipeBrand.NIKON_INSPIRED -> 65
                p.brand == RecipeBrand.RX100_INSPIRED -> 45
                else -> 55
            }
            AgentRecipeLook.COOL_SOFT, AgentRecipeLook.WARM_SOFT -> 50
            else -> 60
        }
        val requestedStrength = p.requestedStrengthPercent ?: suggestedStrength
        if (look == AgentRecipeLook.ORIGINAL && requestedStrength != 0 ||
            look != AgentRecipeLook.ORIGINAL && requestedStrength == 0)
            return AgentCameraProposal.Clarify(RecipeClarification.ORIGINAL_CONFLICT)
        // Recommendations depend on scene, not inferred manufacturer characteristics.
        val recommendedEv = when {
            p.tone == RecipeTone.ORIGINAL || p.subject == RecipeSubject.PORTRAIT -> 0
            p.lighting == RecipeLighting.DAYLIGHT || p.lighting == RecipeLighting.SUNSET -> -3
            look == AgentRecipeLook.RETRO_FILM && p.lighting == RecipeLighting.UNKNOWN -> -3
            else -> 0
        }
        return AgentCameraProposal.Proposed(AgentCameraRecipe(p, look, actual.label,
            requestedStrength, p.requestedEvTenths ?: recommendedEv))
    }

    private fun selectLook(p: AgentCameraPreferences): AgentRecipeLook? {
        val contrast = p.contrast
        return when (p.tone) {
            RecipeTone.ORIGINAL -> AgentRecipeLook.ORIGINAL
            RecipeTone.CLEAN -> when (contrast) {
                RecipeContrast.HIGH -> null
                RecipeContrast.LOW -> AgentRecipeLook.COOL_SOFT
                else -> AgentRecipeLook.CLEAN_DAYLIGHT
            }
            RecipeTone.SOFT -> if (contrast == RecipeContrast.HIGH) null else
                if (p.subject == RecipeSubject.PORTRAIT || p.lighting == RecipeLighting.INDOOR)
                    AgentRecipeLook.WARM_SOFT else AgentRecipeLook.COOL_SOFT
            RecipeTone.WARM -> when {
                contrast == RecipeContrast.HIGH -> null
                contrast == RecipeContrast.LOW || p.subject == RecipeSubject.PORTRAIT -> AgentRecipeLook.WARM_SOFT
                p.lighting == RecipeLighting.SUNSET || p.lighting == RecipeLighting.DAYLIGHT -> AgentRecipeLook.GOLDEN_LIGHT
                else -> AgentRecipeLook.WARM_SOFT
            }
            RecipeTone.COOL -> when {
                contrast == RecipeContrast.HIGH -> null
                contrast == RecipeContrast.LOW -> AgentRecipeLook.COOL_SOFT
                p.subject == RecipeSubject.FOREST -> AgentRecipeLook.FOREST
                else -> AgentRecipeLook.COOL_SOFT
            }
            RecipeTone.FILM -> if (contrast != RecipeContrast.DEFAULT) null else AgentRecipeLook.RETRO_FILM
            RecipeTone.MONOCHROME -> if (contrast == RecipeContrast.LOW) null else AgentRecipeLook.CLASSIC_MONO
            RecipeTone.HONG_KONG -> if (contrast == RecipeContrast.LOW || p.lighting != RecipeLighting.NIGHT)
                null else AgentRecipeLook.HONG_KONG_LIGHTS
            RecipeTone.DEFAULT -> when {
                contrast == RecipeContrast.HIGH -> null // No generic high-contrast brand preset is implied.
                contrast == RecipeContrast.LOW -> if (p.subject == RecipeSubject.PORTRAIT)
                    AgentRecipeLook.WARM_SOFT else AgentRecipeLook.COOL_SOFT
                p.brand != RecipeBrand.NONE -> AgentRecipeLook.CLEAN_DAYLIGHT
                p.subject == RecipeSubject.PORTRAIT -> AgentRecipeLook.WARM_SOFT
                p.subject == RecipeSubject.FOREST -> AgentRecipeLook.FOREST
                p.lighting == RecipeLighting.NIGHT || p.lighting == RecipeLighting.INDOOR -> AgentRecipeLook.ORIGINAL
                else -> AgentRecipeLook.CLEAN_DAYLIGHT
            }
        }
    }

    private fun has(text: String, vararg values: String): Boolean = values.any(text::contains)

    private fun normalize(text: String): String? {
        if (text.length > 1000 || text.any { it == '\u0000' || it.isISOControl() && it != '\n' && it != '\t' })
            return null
        var i = 0
        while (i < text.length) {
            val char = text[i++]
            if (char.isLowSurrogate()) return null
            if (char.isHighSurrogate() && (i == text.length || !text[i++].isLowSurrogate())) return null
        }
        return Normalizer.normalize(text, Normalizer.Form.NFKC).trim().lowercase(Locale.ROOT)
            .takeIf { it.length <= 2000 }
    }

    private fun toTenths(value: String): Int? = runCatching {
        value.toBigDecimal().movePointRight(1).intValueExact()
    }.getOrNull()
}

/** Actual CameraX/Camera2 adapter must supply capabilities from its current rear binding. */
internal data class RecipeDeviceCaps(
    val rearAvailable: Boolean,
    val nativeZoomMin: Float,
    val nativeZoomMax: Float,
    val autoExposureAvailable: Boolean,
    val autoWhiteBalanceAvailable: Boolean,
    val ratio4To3Available: Boolean,
    val localPreviewAvailable: Boolean,
    val exposureCompensationSupported: Boolean,
    val evStepNumerator: Int,
    val evStepDenominator: Int,
    val evMinIndex: Int,
    val evMaxIndex: Int,
    /** Ephemeral exact identity of the actual camera binding supplying these capabilities. */
    val boundCameraIdentity: Any
)

internal enum class RecipeCapabilityFailure { REAR, ZOOM, AUTO_EXPOSURE, AUTO_WHITE_BALANCE, ASPECT, LOCAL_LOOK, EXPOSURE_COMPENSATION, EV_RANGE }

internal sealed interface AgentRecipeResolution {
    data class Candidate(val recipe: AgentCameraRecipe) : AgentRecipeResolution
    data class Unsupported(val reason: RecipeCapabilityFailure) : AgentRecipeResolution
    /** Actual device quantization is still not evidence of application. */
    class Resolved internal constructor(
        val recipe: AgentCameraRecipe, val uiEvIndex: Int, val deviceEvIndex: Int,
        val deviceEv: Double, val evAdjusted: Boolean,
        val boundCameraIdentity: Any, val evStepNumerator: Int, val evStepDenominator: Int
    ) : AgentRecipeResolution {
        val requiresAdjustmentConfirmation: Boolean get() = recipe.explicitEv && evAdjusted
    }
}

internal object AgentCameraDeviceResolver {
    fun resolve(recipe: AgentCameraRecipe, caps: RecipeDeviceCaps?): AgentRecipeResolution {
        if (caps == null) return AgentRecipeResolution.Candidate(recipe)
        fun unsupported(reason: RecipeCapabilityFailure) = AgentRecipeResolution.Unsupported(reason)
        if (!caps.rearAvailable) return unsupported(RecipeCapabilityFailure.REAR)
        if (!caps.nativeZoomMin.isFinite() || !caps.nativeZoomMax.isFinite() ||
            caps.nativeZoomMin <= 0f || caps.nativeZoomMin > recipe.zoom || caps.nativeZoomMax < recipe.zoom)
            return unsupported(RecipeCapabilityFailure.ZOOM)
        if (!caps.autoExposureAvailable) return unsupported(RecipeCapabilityFailure.AUTO_EXPOSURE)
        if (!caps.autoWhiteBalanceAvailable) return unsupported(RecipeCapabilityFailure.AUTO_WHITE_BALANCE)
        if (!caps.ratio4To3Available) return unsupported(RecipeCapabilityFailure.ASPECT)
        if (recipe.look != AgentRecipeLook.ORIGINAL && !caps.localPreviewAvailable)
            return unsupported(RecipeCapabilityFailure.LOCAL_LOOK)
        val ui = AgentCameraRecipePlanner.evUiIndex(recipe.desiredEvTenths)
            ?: return unsupported(RecipeCapabilityFailure.EV_RANGE)
        if (!caps.exposureCompensationSupported || caps.evStepNumerator <= 0 ||
            caps.evStepDenominator <= 0 || caps.evMinIndex > 0 || caps.evMaxIndex < 0)
            return unsupported(RecipeCapabilityFailure.EXPOSURE_COMPENSATION)
        val step = caps.evStepNumerator.toDouble() / caps.evStepDenominator
        val desired = recipe.desiredEvTenths / 10.0
        if (desired < caps.evMinIndex * step || desired > caps.evMaxIndex * step)
            return unsupported(RecipeCapabilityFailure.EV_RANGE)
        val rawIndex = desired / step
        if (!rawIndex.isFinite() || rawIndex < Int.MIN_VALUE || rawIndex > Int.MAX_VALUE)
            return unsupported(RecipeCapabilityFailure.EV_RANGE)
        val index = rawIndex.roundToInt()
        if (index !in caps.evMinIndex..caps.evMaxIndex) return unsupported(RecipeCapabilityFailure.EV_RANGE)
        val actual = index * step
        return AgentRecipeResolution.Resolved(recipe, ui, index, actual, abs(actual - desired) > 0.000001,
            caps.boundCameraIdentity, caps.evStepNumerator, caps.evStepDenominator)
    }
}

/** Pure result interpretation. All keys/observations must later originate from the actual live camera adapter. */
internal class RecipeReadbackExpectation(
    val resolved: AgentRecipeResolution.Resolved,
    val launchIdentity: Any,
    val adjustedEvExplicitlyConfirmed: Boolean = false
) {
    // Cannot re-label an EV resolution from camera binding A as a proof for camera B.
    val boundCameraIdentity: Any get() = resolved.boundCameraIdentity
}
internal enum class RecipeFuture { NOT_OBSERVED, PENDING, SUCCESS, FAILURE }
internal data class RecipeReadback(
    val launchIdentity: Any, val boundCameraIdentity: Any, val stillCurrent: Boolean,
    val zoomFuture: RecipeFuture = RecipeFuture.NOT_OBSERVED,
    val evFuture: RecipeFuture = RecipeFuture.NOT_OBSERVED,
    val exposureOverrideClearFuture: RecipeFuture = RecipeFuture.NOT_OBSERVED,
    val rear: Boolean? = null, val actualZoom: Float? = null, val actualEvIndex: Int? = null,
    val actualEvStepNumerator: Int? = null, val actualEvStepDenominator: Int? = null,
    val aeAuto: Boolean? = null, val awbAuto: Boolean? = null, val aeAwbUnlocked: Boolean? = null,
    val configuredModeId: String? = null, val configuredAspectId: String? = null,
    /** Real bound use-case resolution/crop evidence, separate from selecting a UI ratio. */
    val actualBoundAspect4To3: Boolean? = null,
    val configuredLookId: String? = null, val configuredStrengthPercent: Int? = null,
    val restrictions: RecipeRestrictionReadback? = null
)
internal data class RecipeRestrictionReadback(
    val flashOff: Boolean? = null, val hdrOff: Boolean? = null, val nativeSingle: Boolean? = null,
    val nativeResolution: Boolean? = null, val neutralPalette: Boolean? = null,
    val cloudFilterOff: Boolean? = null, val cloudCoachOff: Boolean? = null,
    val autoAgentOff: Boolean? = null, val gpsOff: Boolean? = null,
    val publishOff: Boolean? = null, val autoShutterOff: Boolean? = null
)
internal enum class RecipeSettingsStatus { NOT_CURRENT, ADJUSTMENT_REQUIRED, PENDING, PARTIAL, MISMATCH, SETTINGS_VERIFIED }

internal object AgentCameraReadback {
    /** Verified settings only: never means a capture was taken, rendered or saved. */
    fun assess(expected: RecipeReadbackExpectation, observed: RecipeReadback): RecipeSettingsStatus {
        if (!observed.stillCurrent || expected.launchIdentity !== observed.launchIdentity ||
            expected.boundCameraIdentity !== observed.boundCameraIdentity) return RecipeSettingsStatus.NOT_CURRENT
        if (expected.resolved.requiresAdjustmentConfirmation && !expected.adjustedEvExplicitlyConfirmed)
            return RecipeSettingsStatus.ADJUSTMENT_REQUIRED
        val recipe = expected.resolved.recipe
        val r = observed.restrictions
        val actualStep = if (observed.actualEvStepNumerator == null || observed.actualEvStepDenominator == null)
            null else observed.actualEvStepNumerator > 0 && observed.actualEvStepDenominator > 0 &&
            observed.actualEvStepNumerator.toLong() * expected.resolved.evStepDenominator ==
            expected.resolved.evStepNumerator.toLong() * observed.actualEvStepDenominator
        val futures = listOf(observed.zoomFuture, observed.evFuture, observed.exposureOverrideClearFuture)
        val fields = listOf(
            observed.rear,
            observed.actualZoom?.let { it.isFinite() && abs(it - recipe.zoom) <= 0.001f },
            observed.actualEvIndex?.let { it == expected.resolved.deviceEvIndex }, actualStep,
            observed.aeAuto, observed.awbAuto, observed.aeAwbUnlocked,
            observed.configuredModeId?.let { it == recipe.modeId },
            observed.configuredAspectId?.let { it == recipe.aspectId }, observed.actualBoundAspect4To3,
            observed.configuredLookId?.let { it == recipe.look.id },
            observed.configuredStrengthPercent?.let { it == recipe.strengthPercent },
            r?.flashOff, r?.hdrOff, r?.nativeSingle, r?.nativeResolution, r?.neutralPalette,
            r?.cloudFilterOff, r?.cloudCoachOff, r?.autoAgentOff, r?.gpsOff, r?.publishOff, r?.autoShutterOff
        )
        if (RecipeFuture.FAILURE in futures || false in fields) return RecipeSettingsStatus.MISMATCH
        if (futures.all { it == RecipeFuture.SUCCESS } && fields.all { it == true })
            return RecipeSettingsStatus.SETTINGS_VERIFIED
        if (RecipeFuture.SUCCESS in futures || true in fields) return RecipeSettingsStatus.PARTIAL
        return RecipeSettingsStatus.PENDING
    }
}
