package com.example.mpfor200.agent.appintent

import java.util.Collections
import java.util.Locale
import java.util.UUID

/** F0b only: typed suggestions and synthetic readback, never an Android setter or navigator. */
internal const val THEME_TOOL_ID = "settings.set_theme"
internal const val THEME_TOOL_VERSION = 1
internal enum class ThemeMode(val id:String) {
    LIGHT("light"), DARK("dark"), SYSTEM("system");
    companion object { fun exact(id:String)=entries.firstOrNull { it.id==id } }
}
internal enum class ThemeEffect { LOCAL_REVERSIBLE_SETTING, MANUAL_HANDOFF }
internal enum class ThemeSpeech { EXPLICIT_ACTION, ELLIPTIC_ACTION, EXPLANATION, PREFERENCE, NEGATION, AMBIGUOUS, OTHER }
internal enum class ThemeDomain { APP_ACTION, THEME_CONTEXT, GENERAL, PHOTO_EDIT }
internal enum class ThemeExplanation { WHAT, HOW, WHERE, COMPARE, CURRENT }
internal enum class ThemeIssue { INVALID_INPUT, INVALID_CONTEXT, SELECTED_OR_PHOTO_CONTEXT, LOCAL_TASK_ACTIVE,
    NOT_FOREGROUND, SYSTEM_SETTING_UNSUPPORTED, MULTIPLE_TARGETS, MULTIPLE_ACTIONS, NO_TARGET,
    AMBIGUOUS_COLOR, OFF_NEEDS_TARGET, CONDITIONAL_REQUEST, STATE_UNVERIFIED, CAPABILITY_UNAVAILABLE }
internal enum class ThemeCandidateAssessment { ABSENT, VALIDATED, REJECTED }

private val themeOpaqueId=Regex("[A-Za-z0-9_-]{1,128}")
private fun validThemeId(id:String)=themeOpaqueId.matches(id)
internal data class ThemePageScope(val sessionId:String,val generation:Long) {
    fun valid()=validThemeId(sessionId) && generation>0
    override fun toString()="ThemePageScope(generation=$generation)"
}

/**
 * Only a trusted local composition can supply the currently installed adapter/routes and
 * observed state. A model cannot construct this evidence from its candidate parameters.
 * An optional monotonically changing setting generation is required for reversal, not
 * invented by the planner when an existing setter cannot provide one.
 */
internal class ThemeCapabilityEvidence(
    val scope:ThemePageScope,val evidenceId:String,modes:Set<ThemeMode>,
    val runtimeMode:ThemeMode?,val preferenceMode:ThemeMode?,val settingGeneration:Long?,
    val directApplyInstalled:Boolean,val settingsHandoffInstalled:Boolean
) {
    val modes:Set<ThemeMode> = Collections.unmodifiableSet(LinkedHashSet(modes))
    fun validFor(current:ThemePageScope)=scope==current && current.valid() &&
        validThemeId(evidenceId) && modes.isNotEmpty() &&
        (settingGeneration==null || settingGeneration>=0) &&
        (runtimeMode==null || runtimeMode in modes) && (preferenceMode==null || preferenceMode in modes)
    fun verifiedMode():ThemeMode? = runtimeMode?.takeIf { it==preferenceMode }
    override fun toString()="ThemeCapabilityEvidence(redacted)"
}
internal class ThemeIntentContext(
    val scope:ThemePageScope,val domain:ThemeDomain,
    val selectedImagePresent:Boolean=false,val localTaskActive:Boolean=false,
    val foreground:Boolean=true,val capability:ThemeCapabilityEvidence?=null
) {
    fun eligible()=scope.valid() && foreground && !selectedImagePresent && !localTaskActive &&
        domain in setOf(ThemeDomain.APP_ACTION,ThemeDomain.THEME_CONTEXT)
    override fun toString()="ThemeIntentContext(domain=$domain)"
}

/** Narrow model proposal; no context, URL, preference key, permission, approval or receipt. */
internal data class ModelThemeCandidate(val schemaVersion:Int,val toolId:String,val target:String)

private object ThemePlannerMint
private object ThemeReceiptMint

/** A proposal, not permission, a dispatch ticket, or proof a setting has been changed. */
internal class SetThemeAction internal constructor(
    val actionId:String,val scope:ThemePageScope,val target:ThemeMode,val previous:ThemeMode,
    val speech:ThemeSpeech,internal val context:ThemeIntentContext,
    internal val evidence:ThemeCapabilityEvidence,private val mint:Any?=null
) {
    val toolId=THEME_TOOL_ID
    val schemaVersion=THEME_TOOL_VERSION
    val effect=ThemeEffect.LOCAL_REVERSIBLE_SETTING
    internal fun currentFor(actual:ThemeIntentContext)=mint===ThemePlannerMint && validThemeId(actionId) &&
        scope==actual.scope && context===actual && actual.eligible() &&
        actual.capability===evidence && evidence.validFor(actual.scope) &&
        evidence.directApplyInstalled && evidence.verifiedMode()==previous &&
        previous!=target && target in evidence.modes &&
        (evidence.settingGeneration==null || evidence.settingGeneration<Long.MAX_VALUE) &&
        speech in setOf(ThemeSpeech.EXPLICIT_ACTION,ThemeSpeech.ELLIPTIC_ACTION)
    override fun toString()="SetThemeAction(target=$target,speech=$speech)"
}

/** Fixed internal destination; does not change a theme or send the user back automatically. */
internal enum class ThemeHandoffDestination { THEME_SETTINGS }
internal data class ThemeManualHandoff internal constructor(
    val destination:ThemeHandoffDestination,val suggestedMode:ThemeMode?,val scope:ThemePageScope
) {
    val effect=ThemeEffect.MANUAL_HANDOFF
    val returnAutomatically=false
}
internal sealed interface ThemeDecision {
    data class DirectApply(val action:SetThemeAction):ThemeDecision
    data class AlreadySet(val mode:ThemeMode):ThemeDecision
    data class ManualHandoff(val route:ThemeManualHandoff):ThemeDecision
    data class Explain(val kind:ThemeExplanation,val topic:ThemeMode?,val currentMode:ThemeMode?,
        val manualRoute:ThemeManualHandoff?):ThemeDecision
    data class Preference(val mode:ThemeMode?):ThemeDecision
    data object Negated:ThemeDecision
    data class Clarify(val reason:ThemeIssue):ThemeDecision
    data class Unsupported(val reason:ThemeIssue):ThemeDecision
    data object NotApplicable:ThemeDecision
}
internal data class ThemeIntentResult(val decision:ThemeDecision,val candidate:ThemeCandidateAssessment)

private fun validThemeText(text:String):Boolean {
    if (text.isBlank() || text.length>2000 || '\u0000' in text) return false
    var index=0
    while (index<text.length) {
        val char=text[index]
        if (Character.isHighSurrogate(char)) {
            if (index+1>=text.length || !Character.isLowSurrogate(text[index+1])) return false
            index+=2
        } else {
            if (Character.isLowSurrogate(char)) return false
            index++
        }
    }
    return true
}

/**
 * Finite compositional fallback plus a validated typed model candidate seam. This is
 * not arbitrary language understanding. Speech/context is evaluated before action;
 * model output never creates an action from a question, preference, negation,
 * other domain, ambiguous target or missing current capability.
 */
internal class ThemeIntentPlanner {
    private val aliases=mapOf(
        ThemeMode.LIGHT to listOf("浅色模式","浅色主题","浅色外观","明亮模式","白色主题","lightmode","lighttheme","浅色"),
        ThemeMode.DARK to listOf("深色模式","暗色模式","深色主题","暗色主题","深色外观","暗黑模式","黑夜模式",
            "darkmode","darktheme","深色","暗色"),
        ThemeMode.SYSTEM to listOf("主题跟随系统","跟随系统","跟随系统模式","系统主题","自动主题","systemtheme","followsystem")
    )
    private val exactNamed=aliases.mapValues { (_,names)->names.filter { it !in setOf("浅色","深色","暗色","系统主题") } }
    private val themeWord=listOf("主题","外观","浅色模式","深色模式","暗色模式","明亮模式","暗黑模式","黑夜模式",
        "跟随系统","lightmode","darkmode","lighttheme","darktheme","systemtheme","followsystem")
    private val appWord=listOf("留白","应用","软件","app","界面","外观","主题")
    private val photoWord=listOf("照片","图片","原图","光影","滤镜","色调","拍照","拍摄","修图","夜景","曝光","相机","p图","亮度","调色")
    private val otherAction=listOf("地图","相册","水印","定位","自动发布","发布","删除","清空","退出登录","登出","支付")
    private val explicitVerb=Regex("(切换到|切换为|切换成|切换|切到|换成|换为|改成|改为|调成|调为|调到|设置为|设为|设置成|打开|开启|使用|我要|我想要|我想|我希望|帮我|给我|switchto|setto|changeto|turnon)")
    private val changeDestination=Regex("(切换到|切换为|切换成|切到|切成|换成|换为|改成|改为|调成|调为|调到|设置为|设为|设置成|switchto|changeto|setto)")
    private val requestPrefix=Regex("^(?:(?:请问|请|麻烦|能不能|可不可以|可以|能帮我|能否|可否|帮我|给我|我想要|我想|我要|我希望|现在|直接|please)){1,5}")
    private val appObject=Regex("^(?:(?:(?:把|将|让|在)?(?:留白|这个应用|本应用|本软件|应用|软件|app|界面|主题|外观)(?:里的|中的|的|里|中)?(?:主题|外观|界面|模式)?(?:的)?)){1,2}")
    private val leadingCommand=Regex("^(?:切换到|切换为|切换成|切换|切到|切成|换成|换为|换|改成|改为|调成|调为|调到|调节|调|设置主题为|设置为|设为|设置成|打开|开启|使用|用|switchto|setto|changeto|turnon)")
    private val completedOrConditional=listOf("已经","已完成","已切换","已打开","切换成功","打开成功","上次","之前","以前","刚刚","如果","假如","当用户","当我","假设")
    private val negative=Regex("(不要|不想|别|不准|不许|不能|不用|不需要|不切换|不打开|不改|不设置|取消|拒绝|禁止|不太喜欢|notwant|don't|donot|never)")
    private val preference=Regex("(喜欢|偏爱|习惯|好看|舒服|更合适|prefer|like)")
    private val lightDirection=listOf("亮一点","亮一些","亮点的","浅一点","浅一些","白一点","更亮","明亮些")
    private val darkDirection=listOf("暗一点","暗一些","暗点的","深一点","深一些","黑一点","更暗")
    private val osWord=listOf("系统设置","手机设置","手机主题","系统深色模式","系统浅色模式","手机深色模式",
        "手机浅色模式","安卓主题","androidtheme","iostheme","系统级","手机的深色","手机的浅色")
    private fun containsAny(text:String,terms:List<String>)=terms.any(text::contains)
    private fun targets(text:String):Set<ThemeMode> = aliases.filterValues { containsAny(text,it) }.keys
    private fun compact(raw:String)=raw.lowercase(Locale.ROOT).replace(Regex("[\\s，,。！!？?；;]+"),"")
    private fun trimPoliteEnd(text:String)=text.replace(Regex("(?:一下|好吗|可以吗|吗|吧|呢|谢谢|啦|啊|哦)$"),"")
        .replace(Regex("(?:一下|好吗|可以吗|吗|吧|呢|谢谢|啦|啊|哦)$"),"")
    private fun exactMode(text:String)=aliases.filterValues { text in it }.keys.singleOrNull()
    private fun exactNamedMode(text:String)=exactNamed.filterValues { text in it }.keys.singleOrNull()
    private fun directionMode(text:String):ThemeMode? = when(text) {
        in lightDirection -> ThemeMode.LIGHT
        in darkDirection -> ThemeMode.DARK
        else -> null
    }

    /**
     * A command must have a bounded affirmative clause shape, not simply contain a verb.
     * It can be incomplete but grounded: a request prefix + target, an initial command
     * plus target, an exact source-to-destination transition, or a target followed by
     * an imperative open/enable. Completed/conditional declarations are not commands.
     */
    private fun explicitTarget(clause:String,topical:Boolean):ThemeMode? {
        val text=trimPoliteEnd(compact(clause))
        if(text.isEmpty() || text.endsWith("了") || containsAny(text,completedOrConditional)) return null
        val prefix=requestPrefix.find(text)
        val body=text.substring(prefix?.value?.length ?: 0)
        // "从深色模式切到浅色模式" or "深色主题切到浅色主题", not a descriptive
        // sentence that happens to contain two mode words and a change verb.
        val transition=changeDestination.findAll(body).toList()
        if(transition.size==1) {
            val marker=transition.single()
            val prior=body.substring(0,marker.range.first).removePrefix("从")
            val target=body.substring(marker.range.last+1)
            if(exactMode(prior)!=null && exactMode(target)!=null) return exactMode(target)
        }
        val objectPrefix=appObject.find(body)
        val afterObject=body.substring(objectPrefix?.value?.length ?: 0)
        val command=leadingCommand.find(afterObject)
        if(command!=null) {
            val tail=afterObject.substring(command.value.length)
            val target=tail.replace(appObject,"")
            return exactMode(target) ?: (if(topical) directionMode(target) else null)
        }
        // Exact "浅色模式打开" / "把浅色模式打开" is also an imperative.
        val suffix=Regex("(?:打开|开启|启用|切换)$").find(afterObject)
        if(suffix!=null) return exactMode(afterObject.substring(0,suffix.range.first).removePrefix("把").removePrefix("将"))
        // 请问 alone is a question preamble, not a request to set the named mode.
        // An actual imperative above still works after a polite question preamble.
        return if(prefix!=null && !prefix.value.contains("请问"))
            exactMode(afterObject) ?: (if(topical) directionMode(afterObject) else null)
            else null
    }

    private fun contextualTarget(raw:String):ThemeMode? {
        val text=trimPoliteEnd(compact(raw))
        if(text.endsWith("了") || containsAny(text,completedOrConditional)) return null
        val body=text.removePrefix("还是").removePrefix("就").replace(appObject,"")
        return exactMode(body) ?: directionMode(body)
    }

    fun plan(raw:String,context:ThemeIntentContext,model:ModelThemeCandidate?=null):ThemeIntentResult {
        fun result(d:ThemeDecision,assessment:ThemeCandidateAssessment=
            if(model==null) ThemeCandidateAssessment.ABSENT else ThemeCandidateAssessment.REJECTED)=ThemeIntentResult(d,assessment)
        if(!validThemeText(raw)) return result(ThemeDecision.Clarify(ThemeIssue.INVALID_INPUT))
        if(!context.scope.valid()) return result(ThemeDecision.Clarify(ThemeIssue.INVALID_CONTEXT))
        val text=compact(raw)
        val mentioned=targets(text)
        val topical=context.domain==ThemeDomain.THEME_CONTEXT
        val appCue=containsAny(text,appWord)
        val named=containsAny(text,themeWord)
        val directionMention=containsAny(text,lightDirection) || containsAny(text,darkDirection)
        val directional=topical && directionMention
        val themeRelevant=named || mentioned.isNotEmpty() || directional || (appCue && directionMention) ||
            (topical && (explicitVerb.containsMatchIn(text) || text in setOf("现在是什么模式","现在什么模式","怎么调","哪个好","换一种","换一下","换一个","换个主题")))
        if(containsAny(text,osWord)) return result(ThemeDecision.Unsupported(ThemeIssue.SYSTEM_SETTING_UNSUPPORTED))
        if(!themeRelevant) return result(ThemeDecision.NotApplicable)
        // Preserve photo color/edit and night-capture interpretation. Even a named mode in a
        // selected image/local task cannot trigger an automatic app setting in this package.
        if(context.localTaskActive) return result(ThemeDecision.Clarify(ThemeIssue.LOCAL_TASK_ACTIVE))
        if(context.selectedImagePresent || context.domain==ThemeDomain.PHOTO_EDIT)
            return result(ThemeDecision.Clarify(ThemeIssue.SELECTED_OR_PHOTO_CONTEXT))
        if(containsAny(text,photoWord))
            return result(if(named || appCue) ThemeDecision.Clarify(ThemeIssue.SELECTED_OR_PHOTO_CONTEXT) else ThemeDecision.NotApplicable)
        if(!context.foreground) return result(ThemeDecision.Clarify(ThemeIssue.NOT_FOREGROUND))

        val evidence=context.capability?.takeIf { it.validFor(context.scope) }
        val topic=mentioned.singleOrNull()
        fun handoff(target:ThemeMode?)=if(evidence?.settingsHandoffInstalled==true && context.eligible())
            ThemeManualHandoff(ThemeHandoffDestination.THEME_SETTINGS,target,context.scope) else null
        val explanation=when {
            containsAny(text,listOf("哪个","哪个好","区别","比较","对比","省电","为什么","区别是","which","difference")) -> ThemeExplanation.COMPARE
            containsAny(text,listOf("在哪里","在哪","哪里","where")) -> ThemeExplanation.WHERE
            containsAny(text,listOf("是什么","什么是","什么意思","是啥","有什么用","有啥用","想知道","了解","介绍","看看","看一下","what")) -> if(topical && text.contains("现在")) ThemeExplanation.CURRENT else ThemeExplanation.WHAT
            containsAny(text,listOf("怎么","如何","怎样","教程","如何使用","howto")) -> ThemeExplanation.HOW
            topical && text in setOf("现在什么模式","当前什么模式") -> ThemeExplanation.CURRENT
            else -> null
        }
        if(explanation!=null)
            return result(ThemeDecision.Explain(explanation,topic,evidence?.verifiedMode(),handoff(topic)))

        val affirmativeWords=text.replace("能不能","").replace("可不可以","").replace("可否","")
        if(negative.containsMatchIn(affirmativeWords))
            return result(ThemeDecision.Negated)
        if(containsAny(text,otherAction) &&
            (explicitVerb.containsMatchIn(text) || containsAny(text,listOf("和","以及","同时","再","并","还"))))
            return result(ThemeDecision.Clarify(ThemeIssue.MULTIPLE_ACTIONS))
        if(text in setOf("主题","主题设置","外观","打开主题设置","打开外观","查看主题设置","进入主题设置")) {
            return result(handoff(null)?.let { ThemeDecision.ManualHandoff(it) }
                ?: ThemeDecision.Unsupported(ThemeIssue.CAPABILITY_UNAVAILABLE))
        }
        if(text.contains("关闭") || text.contains("关掉") || text.contains("退出"))
            return result(ThemeDecision.Clarify(ThemeIssue.OFF_NEEDS_TARGET))
        val clauses=raw.split(Regex("[，,。！!；;]")).filter(String::isNotBlank)
        // Don't discard an unmet condition when splitting clauses for command extraction.
        // A previous-state statement ("之前是深色") or a preference is not a condition.
        val conditionalPrefix=Regex("^(?:如果|假如|假设|倘若|要是|前提是|只有|只要|当(?!前)|等到|等我|等用户|待)")
        if(clauses.any { conditionalPrefix.containsMatchIn(compact(it)) })
            return result(ThemeDecision.Clarify(ThemeIssue.CONDITIONAL_REQUEST))
        val explicitTargets=clauses.mapNotNull { explicitTarget(it,topical) }.distinct()
        // A preference with no separate affirmative command remains a preference.
        val afterPreferenceRequest=clauses.drop(1).any { explicitTarget(it,topical)!=null }
        if(preference.containsMatchIn(text) && !afterPreferenceRequest)
            return result(ThemeDecision.Preference(topic))
        if(!context.eligible()) return result(ThemeDecision.Clarify(ThemeIssue.NO_TARGET))
        if(explicitTargets.size>1 || mentioned.size>1 && containsAny(text,listOf("或者","还是","或是","要么")))
            return result(ThemeDecision.Clarify(ThemeIssue.MULTIPLE_TARGETS))

        val cleaned=trimPoliteEnd(text)
        val explicitMode=explicitTargets.singleOrNull()
        if(explicitMode==null && text.startsWith("请问"))
            return result(ThemeDecision.Explain(ThemeExplanation.WHAT,topic,evidence?.verifiedMode(),handoff(topic)))
        val precise=exactNamedMode(cleaned)
        val contextual=if(topical) contextualTarget(raw) else null
        if(mentioned.size>1 && explicitMode==null)
            return result(ThemeDecision.Clarify(ThemeIssue.MULTIPLE_TARGETS))
        if(cleaned in setOf("浅色","深色","暗色","系统主题") && !topical && explicitMode==null)
            return result(ThemeDecision.Clarify(ThemeIssue.AMBIGUOUS_COLOR))
        val target=explicitMode ?: precise ?: contextual ?: return result(ThemeDecision.Clarify(ThemeIssue.NO_TARGET))
        // Punctuation alone is not an affirmative command, even in theme context.
        if(explicitMode==null && raw.trim().endsWithAnyQuestionMark())
            return result(ThemeDecision.Explain(ThemeExplanation.WHAT,target,evidence?.verifiedMode(),handoff(target)))

        val speech=if(explicitMode!=null) ThemeSpeech.EXPLICIT_ACTION else ThemeSpeech.ELLIPTIC_ACTION
        // A model may corroborate an already grounded target; it is never the authority
        // to supply a missing target, edit another setting or bypass the current context.
        val assessment=when {
            model==null->ThemeCandidateAssessment.ABSENT
            model.schemaVersion==THEME_TOOL_VERSION && model.toolId==THEME_TOOL_ID && ThemeMode.exact(model.target)==target ->
                ThemeCandidateAssessment.VALIDATED
            else->ThemeCandidateAssessment.REJECTED
        }
        if(evidence==null || target !in evidence.modes)
            return result(ThemeDecision.Unsupported(ThemeIssue.CAPABILITY_UNAVAILABLE),assessment)
        val previous=evidence.verifiedMode()
        if(previous==target) return result(ThemeDecision.AlreadySet(target),assessment)
        if(!evidence.directApplyInstalled)
            return result(handoff(target)?.let { ThemeDecision.ManualHandoff(it) }
                ?: ThemeDecision.Unsupported(ThemeIssue.CAPABILITY_UNAVAILABLE),assessment)
        if(previous==null || evidence.settingGeneration==Long.MAX_VALUE)
            return result(ThemeDecision.Clarify(ThemeIssue.STATE_UNVERIFIED),assessment)
        return result(ThemeDecision.DirectApply(SetThemeAction("theme_"+UUID.randomUUID(),context.scope,target,
            previous,speech,context,evidence,ThemePlannerMint)),assessment)
    }
    private fun String.endsWithAnyQuestionMark()=endsWith("?") || endsWith("？")
}

/** Synthetic trusted-adapter observation only; a model candidate cannot supply readback. */
internal data class ThemeApplyObservation(
    val scope:ThemePageScope,val actionId:String,val evidenceId:String,val attempted:Boolean,
    val beforeMode:ThemeMode?,val runtimeMode:ThemeMode?,val preferenceMode:ThemeMode?,
    val beforeSettingGeneration:Long?,val afterSettingGeneration:Long?
)
internal class ThemeAppliedReceipt internal constructor(
    val actionId:String,val scope:ThemePageScope,val previous:ThemeMode,val actual:ThemeMode,
    val settingGeneration:Long?,private val mint:Any?=null
) {
    internal fun isVerified()=mint===ThemeReceiptMint && validThemeId(actionId)
    override fun toString()="ThemeAppliedReceipt(actual=$actual)"
}
internal sealed interface ThemeApplyVerification {
    data class Verified(val receipt:ThemeAppliedReceipt):ThemeApplyVerification
    data object NotApplied:ThemeApplyVerification
    data object Unknown:ThemeApplyVerification
    data object Ignore:ThemeApplyVerification
}

/**
 * No dispatch or mutation. Real adapter must still recheck current scope/evidence,
 * serialize an attempt, read actual runtime/prefs, and never auto-replay Unknown.
 * Preference readback proves observed state, not asynchronous disk durability.
 */
internal object ThemeReceiptContract {
    fun verify(action:SetThemeAction,expected:ThemeIntentContext,currentScope:ThemePageScope,
        observed:ThemeApplyObservation):ThemeApplyVerification {
        if(!action.currentFor(expected) || currentScope!=action.scope || observed.scope!=action.scope ||
            observed.actionId!=action.actionId || observed.evidenceId!=action.evidence.evidenceId)
            return ThemeApplyVerification.Ignore
        if(!observed.attempted)
            return if(observed.beforeMode==action.previous && observed.runtimeMode==action.previous &&
                observed.preferenceMode==action.previous && observed.beforeSettingGeneration==action.evidence.settingGeneration &&
                observed.afterSettingGeneration==action.evidence.settingGeneration) ThemeApplyVerification.NotApplied else ThemeApplyVerification.Unknown
        val previousGeneration=action.evidence.settingGeneration
        val generationVerified=if(previousGeneration==null)
            observed.beforeSettingGeneration==null && observed.afterSettingGeneration==null
        else observed.beforeSettingGeneration==previousGeneration &&
            previousGeneration<Long.MAX_VALUE && observed.afterSettingGeneration==previousGeneration+1
        if(observed.beforeMode!=action.previous || observed.runtimeMode!=action.target ||
            observed.preferenceMode!=action.target || !generationVerified) return ThemeApplyVerification.Unknown
        return ThemeApplyVerification.Verified(ThemeAppliedReceipt(action.actionId,action.scope,action.previous,
            action.target,observed.afterSettingGeneration,ThemeReceiptMint))
    }

    /** Merely an optional reversal proposal. The user must explicitly choose it later. */
    fun reversalTarget(receipt:ThemeAppliedReceipt,current:ThemeIntentContext):ThemeMode? {
        if(!receipt.isVerified()) return null
        val generation=receipt.settingGeneration ?: return null
        val evidence=current.capability ?: return null
        return receipt.previous.takeIf {
            current.eligible() && current.scope==receipt.scope && evidence.validFor(current.scope) &&
                evidence.directApplyInstalled && evidence.verifiedMode()==receipt.actual &&
                evidence.settingGeneration==generation && generation<Long.MAX_VALUE &&
                it in evidence.modes && it!=receipt.actual
        }
    }
}
