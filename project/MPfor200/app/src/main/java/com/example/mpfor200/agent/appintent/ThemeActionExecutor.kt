package com.example.mpfor200.agent.appintent

/**
 * Fresh ordinary page fence provided by the trusted caller, never by a model.
 * Each image reference independently disables automatic theme changes.
 */
internal data class ThemeExecutionFence(
    val scope:ThemePageScope,val ordinaryReady:Boolean,val foreground:Boolean,
    val currentPageAdmission:Boolean,val pickedUriPresent:Boolean,
    val currentUrlPresent:Boolean,val uploadedUrlPresent:Boolean
) {
    fun admits(expected:ThemePageScope)=scope==expected && scope.valid() && ordinaryReady &&
        foreground && currentPageAdmission && !pickedUriPresent &&
        !currentUrlPresent && !uploadedUrlPresent
}

/** A pause/dispose or observed account replacement permanently invalidates prior launches. */
internal class ThemeForegroundEpoch {
    @Volatile private var mark=Any()
    fun capture():Any=mark
    fun isCurrent(expected:Any)=mark===expected
    fun invalidate() { mark=Any() }
}

internal data class ThemePortReadback(
    val runtimeMode:ThemeMode?,val preferenceMode:ThemeMode?,val settingGeneration:Long?=null
) {
    fun verifiedMode()=runtimeMode?.takeIf { it==preferenceMode }
}

/** Actual composition uses ThemeRuntime plus SettingsManager on the main thread. */
internal interface LocalThemeSettingsPort {
    fun read():ThemePortReadback
    fun set(mode:ThemeMode)
}

internal enum class ThemeExecutionBlock { STALE_ROUTE, DUPLICATE, INVALID_ACTION, READ_FAILED, STATE_CHANGED }
internal sealed interface ThemeExecutionResult {
    data class Applied(val receipt:ThemeAppliedReceipt):ThemeExecutionResult
    data class AlreadySet(val mode:ThemeMode):ThemeExecutionResult
    data class NotApplied(val reason:ThemeExecutionBlock):ThemeExecutionResult
    /** The setter may have started. Do not replay or tell the user the setting is unchanged. */
    data object Unknown:ThemeExecutionResult
}

/**
 * One instance per ordinary workspace/session. A generation may dispatch exactly once.
 * The short high-water-mark lock never performs a port read, write, UI or network call.
 * A real caller serializes this synchronous local operation on the main thread, rechecks
 * its current route/lease before calling and with the live fence at the write boundary,
 * and suppresses feedback if the page changes. This is not authority for other settings.
 */
internal class ThemeActionExecutor(private val sessionId:String) {
    private val lock=Any()
    private var lastClaimedGeneration=0L

    private fun live(expected:ThemePageScope,current:()->ThemeExecutionFence?) =
        expected.sessionId==sessionId && try { current()?.admits(expected)==true } catch (_:Exception) { false }

    private fun claim(scope:ThemePageScope)=synchronized(lock) {
        if(scope.sessionId!=sessionId || !scope.valid() || scope.generation<=lastClaimedGeneration) false
        else { lastClaimedGeneration=scope.generation; true }
    }

    fun execute(action:SetThemeAction,expected:ThemeIntentContext,
        current:()->ThemeExecutionFence?,port:LocalThemeSettingsPort):ThemeExecutionResult {
        if(!action.currentFor(expected) || action.scope.sessionId!=sessionId)
            return ThemeExecutionResult.NotApplied(ThemeExecutionBlock.INVALID_ACTION)
        if(!live(action.scope,current)) return ThemeExecutionResult.NotApplied(ThemeExecutionBlock.STALE_ROUTE)
        if(!claim(action.scope)) return ThemeExecutionResult.NotApplied(ThemeExecutionBlock.DUPLICATE)
        return executeClaimed(action,expected,{ live(action.scope,current) },port)
    }

    /**
     * The original proposal is immutable, while the actual settings visit is a new
     * independent admission. Do not reuse the departed assistant page's live fence.
     * The permit owns the once-only visit claim; our original high-water mark also
     * prevents the same proposal generation from dispatching through either route.
     */
    fun executeGuided(target:GuidedThemeTarget,current:()->GuidedThemeTargetFence?,
        port:LocalThemeSettingsPort,beforeSetter:()->Boolean={true}):ThemeExecutionResult {
        val action=target.action
        val expected=target.context
        if(!action.currentFor(expected) || action.scope.sessionId!=sessionId)
            return ThemeExecutionResult.NotApplied(ThemeExecutionBlock.INVALID_ACTION)
        fun actualFence()=try { current() } catch (_:Exception) { null }
        fun targetLive()=actualFence()?.let { target.current(it) }==true
        val first=actualFence() ?: return ThemeExecutionResult.NotApplied(ThemeExecutionBlock.STALE_ROUTE)
        if(!target.current(first)) return ThemeExecutionResult.NotApplied(ThemeExecutionBlock.STALE_ROUTE)
        if(!target.claimExecution(first)) return ThemeExecutionResult.NotApplied(ThemeExecutionBlock.DUPLICATE)
        if(!claim(action.scope)) return ThemeExecutionResult.NotApplied(ThemeExecutionBlock.DUPLICATE)
        return executeClaimed(action,expected,::targetLive,port) {
            // The actual drawn option and timeline START are acknowledged before the
            // last fresh permit check. A false/throw here has not invoked the setter.
            if(!(try { beforeSetter() } catch (_:Exception) { false })) false
            else actualFence()?.let { target.current(it) && target.markSetterStarted(it) }==true
        }
    }

    private fun executeClaimed(action:SetThemeAction,expected:ThemeIntentContext,current:()->Boolean,
        port:LocalThemeSettingsPort,beforeSet:(()->Boolean)?=null):ThemeExecutionResult {
        val before=try { port.read() } catch (_:Exception) {
            return ThemeExecutionResult.NotApplied(ThemeExecutionBlock.READ_FAILED)
        }
        if(!current()) return ThemeExecutionResult.NotApplied(ThemeExecutionBlock.STALE_ROUTE)
        // Another genuine user operation may already have selected the requested mode.
        // Observe that state without writing or pretending this action set it.
        if(before.verifiedMode()==action.target) return ThemeExecutionResult.AlreadySet(action.target)
        if(before.verifiedMode()!=action.previous || before.settingGeneration!=action.evidence.settingGeneration)
            return ThemeExecutionResult.NotApplied(ThemeExecutionBlock.STATE_CHANGED)

        // Last live fence immediately before the one synchronous local setter. The caller
        // owns main-thread serialization; never hold our claim lock across this operation.
        if(!current()) return ThemeExecutionResult.NotApplied(ThemeExecutionBlock.STALE_ROUTE)
        if(beforeSet!=null && !beforeSet())
            return ThemeExecutionResult.NotApplied(ThemeExecutionBlock.STALE_ROUTE)
        try { port.set(action.target) } catch (_:Exception) {
            // The actual setter may have changed runtime state before throwing. Only
            // verified readback can settle this attempt, never a second setter call.
        }
        val after=try { port.read() } catch (_:Exception) { return ThemeExecutionResult.Unknown }
        if(!current()) return ThemeExecutionResult.Unknown
        val observation=ThemeApplyObservation(action.scope,action.actionId,action.evidence.evidenceId,true,
            before.verifiedMode(),after.runtimeMode,after.preferenceMode,before.settingGeneration,after.settingGeneration)
        return when(val verified=ThemeReceiptContract.verify(action,expected,action.scope,observation)) {
            is ThemeApplyVerification.Verified->ThemeExecutionResult.Applied(verified.receipt)
            else->ThemeExecutionResult.Unknown
        }
    }

    /** Planner's AlreadySet is only a proposal until a fresh actual readback on the page. */
    fun confirmAlreadySet(target:ThemeMode,expected:ThemeIntentContext,
        current:()->ThemeExecutionFence?,port:LocalThemeSettingsPort):ThemeExecutionResult {
        if(!expected.eligible() || expected.scope.sessionId!=sessionId ||
            expected.capability?.takeIf { it.validFor(expected.scope) }?.verifiedMode()!=target)
            return ThemeExecutionResult.NotApplied(ThemeExecutionBlock.INVALID_ACTION)
        if(!live(expected.scope,current)) return ThemeExecutionResult.NotApplied(ThemeExecutionBlock.STALE_ROUTE)
        val read=try { port.read() } catch (_:Exception) {
            return ThemeExecutionResult.NotApplied(ThemeExecutionBlock.READ_FAILED)
        }
        if(!live(expected.scope,current)) return ThemeExecutionResult.NotApplied(ThemeExecutionBlock.STALE_ROUTE)
        return if(read.verifiedMode()==target) ThemeExecutionResult.AlreadySet(target)
            else ThemeExecutionResult.NotApplied(ThemeExecutionBlock.STATE_CHANGED)
    }
}
