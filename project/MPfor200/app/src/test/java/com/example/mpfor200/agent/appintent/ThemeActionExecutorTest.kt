package com.example.mpfor200.agent.appintent

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

class ThemeActionExecutorTest {
    private val scope=ThemePageScope("theme_session",12)
    private class FakePort(var actual:ThemePortReadback=ThemePortReadback(ThemeMode.DARK,ThemeMode.DARK)) : LocalThemeSettingsPort {
        val reads=AtomicInteger()
        val writes=AtomicInteger()
        var onRead:((Int)->Unit)?=null
        var onSet:((ThemeMode)->Unit)?=null
        override fun read():ThemePortReadback {
            val n=reads.incrementAndGet()
            onRead?.invoke(n)
            return actual
        }
        override fun set(mode:ThemeMode) {
            writes.incrementAndGet()
            val handler=onSet
            if(handler!=null) handler(mode) else actual=ThemePortReadback(mode,mode,actual.settingGeneration?.plus(1))
        }
    }
    private fun context(s:ThemePageScope=scope,before:ThemeMode=ThemeMode.DARK,generation:Long?=null)=
        ThemeIntentContext(s,ThemeDomain.APP_ACTION,capability=ThemeCapabilityEvidence(s,"cap_actual_fake",
            ThemeMode.entries.toSet(),before,before,generation,true,true))
    private fun action(ctx:ThemeIntentContext=context(),text:String="浅色模式"):
        SetThemeAction=(ThemeIntentPlanner().plan(text,ctx).decision as ThemeDecision.DirectApply).action
    private fun fence(s:ThemePageScope=scope,ordinary:Boolean=true,foreground:Boolean=true,
        admission:Boolean=true,picked:Boolean=false,current:Boolean=false,uploaded:Boolean=false)=
        ThemeExecutionFence(s,ordinary,foreground,admission,picked,current,uploaded)
    private fun exec(scope:ThemePageScope=this.scope)=ThemeActionExecutor(scope.sessionId)

    @Test fun verifiedCurrentThemeActionSetsExactlyOnceAndReadsBeforeAfter() {
        val ctx=context()
        val a=action(ctx)
        val p=FakePort()
        val e=exec()
        val result=e.execute(a,ctx,{ fence() },p) as ThemeExecutionResult.Applied
        assertEquals(ThemeMode.LIGHT,result.receipt.actual)
        assertEquals(ThemeMode.DARK,result.receipt.previous)
        assertNull(result.receipt.settingGeneration)
        assertEquals(1,p.writes.get());assertEquals(2,p.reads.get())
        assertEquals(ThemeExecutionResult.NotApplied(ThemeExecutionBlock.DUPLICATE),e.execute(a,ctx,{fence()},p))
        assertEquals(1,p.writes.get());assertEquals(2,p.reads.get())
    }

    @Test fun differentThemeProposalSameCommandGenerationCannotBeConsumedTwice() {
        val ctx=context()
        val p=FakePort()
        val e=exec()
        assertTrue(e.execute(action(ctx),ctx,{fence()},p) is ThemeExecutionResult.Applied)
        val second=action(ctx,"跟随系统")
        assertEquals(ThemeExecutionResult.NotApplied(ThemeExecutionBlock.DUPLICATE),e.execute(second,ctx,{fence()},p))
        assertEquals(1,p.writes.get())
    }

    @Test fun newerGenerationCanActButOlderActionCannotReviveAfterManualAba() {
        val p=FakePort()
        val e=exec()
        val first=context()
        assertTrue(e.execute(action(first),first,{fence()},p) is ThemeExecutionResult.Applied)
        val newer=scope.copy(generation=13)
        val next=context(newer,ThemeMode.LIGHT)
        assertTrue(e.execute(action(next,"深色模式"),next,{fence(newer)},p) is ThemeExecutionResult.Applied)
        // The mode is back to DARK, but an old action never becomes an unused approval.
        assertEquals(ThemeExecutionResult.NotApplied(ThemeExecutionBlock.DUPLICATE),
            e.execute(action(first),first,{fence()},p))
        assertEquals(2,p.writes.get())
    }

    @Test fun eachOfThreeImageSourcesIndependentlyBlocksWithoutReadOrWrite() {
        val ctx=context()
        val a=action(ctx)
        for (blocked in listOf(fence(picked=true),fence(current=true),fence(uploaded=true),
                fence(picked=true,current=true,uploaded=true))) {
            val p=FakePort()
            assertEquals(ThemeExecutionResult.NotApplied(ThemeExecutionBlock.STALE_ROUTE),
                exec().execute(a,ctx,{blocked},p))
            assertEquals(0,p.reads.get());assertEquals(0,p.writes.get())
        }
    }

    @Test fun wrongPageGenerationForegroundRouteOrPageAdmissionAreDeniedBeforePort() {
        val ctx=context(); val a=action(ctx)
        for (blocked in listOf(fence(scope.copy(generation=13)),fence(scope.copy(sessionId="elsewhere")),
                fence(ordinary=false),fence(foreground=false),fence(admission=false))) {
            val p=FakePort()
            assertEquals(ThemeExecutionResult.NotApplied(ThemeExecutionBlock.STALE_ROUTE),
                exec().execute(a,ctx,{blocked},p))
            assertEquals(0,p.reads.get());assertEquals(0,p.writes.get())
        }
    }

    @Test fun mintedActionRequiresExactContextAndOwnWorkspace() {
        val ctx=context();val a=action(ctx);val p=FakePort()
        assertEquals(ThemeExecutionResult.NotApplied(ThemeExecutionBlock.INVALID_ACTION),
            exec().execute(a,context(),{fence()},p))
        assertEquals(ThemeExecutionResult.NotApplied(ThemeExecutionBlock.INVALID_ACTION),
            ThemeActionExecutor("different_session").execute(a,ctx,{fence()},p))
        val forged=SetThemeAction("fake",scope,ThemeMode.LIGHT,ThemeMode.DARK,
            ThemeSpeech.EXPLICIT_ACTION,ctx,requireNotNull(ctx.capability))
        assertEquals(ThemeExecutionResult.NotApplied(ThemeExecutionBlock.INVALID_ACTION),
            exec().execute(forged,ctx,{fence()},p))
        assertEquals(0,p.reads.get());assertEquals(0,p.writes.get())
    }

    @Test fun pageAdmissionRevokedDuringBeforeReadDoesNotCallSetterOrAutoRetry() {
        val ctx=context();val a=action(ctx);val p=FakePort();val e=exec()
        var alive=true
        p.onRead={ alive=false }
        assertEquals(ThemeExecutionResult.NotApplied(ThemeExecutionBlock.STALE_ROUTE),
            e.execute(a,ctx,{fence(admission=alive)},p))
        alive=true
        assertEquals(ThemeExecutionResult.NotApplied(ThemeExecutionBlock.DUPLICATE),
            e.execute(a,ctx,{fence()},p))
        assertEquals(0,p.writes.get())
    }

    @Test fun selectionOrPageChangeAtLastWriteFenceStopsActualSetter() {
        val ctx=context();val a=action(ctx);val p=FakePort();var checks=0
        val result=exec().execute(a,ctx,{checks++;fence(uploaded=checks>=3)},p)
        assertEquals(ThemeExecutionResult.NotApplied(ThemeExecutionBlock.STALE_ROUTE),result)
        assertEquals(1,p.reads.get());assertEquals(0,p.writes.get())
    }

    @Test fun stateAlreadyTargetAtApplyTimeIsVerifiedNoChangeAndNeverWritten() {
        val ctx=context();val a=action(ctx);val p=FakePort(ThemePortReadback(ThemeMode.LIGHT,ThemeMode.LIGHT))
        val e=exec()
        assertEquals(ThemeExecutionResult.AlreadySet(ThemeMode.LIGHT),e.execute(a,ctx,{fence()},p))
        assertEquals(1,p.reads.get());assertEquals(0,p.writes.get())
        assertEquals(ThemeExecutionResult.NotApplied(ThemeExecutionBlock.DUPLICATE),e.execute(a,ctx,{fence()},p))
    }

    @Test fun plannedAlreadySetStillRequiresFreshActualReadbackAndNeverWrites() {
        val ctx=context(before=ThemeMode.LIGHT)
        assertEquals(ThemeDecision.AlreadySet(ThemeMode.LIGHT),ThemeIntentPlanner().plan("浅色模式",ctx).decision)
        val p=FakePort(ThemePortReadback(ThemeMode.LIGHT,ThemeMode.LIGHT))
        assertEquals(ThemeExecutionResult.AlreadySet(ThemeMode.LIGHT),exec().confirmAlreadySet(ThemeMode.LIGHT,ctx,{fence()},p))
        p.actual=ThemePortReadback(ThemeMode.DARK,ThemeMode.DARK)
        assertEquals(ThemeExecutionResult.NotApplied(ThemeExecutionBlock.STATE_CHANGED),
            exec().confirmAlreadySet(ThemeMode.LIGHT,ctx,{fence()},p))
        assertEquals(0,p.writes.get())
    }

    @Test fun previousSettingChangedOrRuntimePreferenceDisagreeBeforeAttemptNoWrite() {
        val ctx=context();val a=action(ctx)
        for (before in listOf(ThemePortReadback(ThemeMode.SYSTEM,ThemeMode.SYSTEM),
                ThemePortReadback(ThemeMode.LIGHT,ThemeMode.DARK),ThemePortReadback(null,ThemeMode.DARK),
                ThemePortReadback(ThemeMode.DARK,ThemeMode.DARK,5))) {
            val p=FakePort(before)
            assertEquals(ThemeExecutionResult.NotApplied(ThemeExecutionBlock.STATE_CHANGED),exec().execute(a,ctx,{fence()},p))
            assertEquals(0,p.writes.get())
        }
    }

    @Test fun readFailureBeforeWriteDoesNotAttemptOrAutomaticallyRepeat() {
        val ctx=context();val a=action(ctx);val p=FakePort();val e=exec()
        p.onRead={throw IllegalStateException("synthetic")}
        assertEquals(ThemeExecutionResult.NotApplied(ThemeExecutionBlock.READ_FAILED),e.execute(a,ctx,{fence()},p))
        p.onRead=null
        assertEquals(ThemeExecutionResult.NotApplied(ThemeExecutionBlock.DUPLICATE),e.execute(a,ctx,{fence()},p))
        assertEquals(0,p.writes.get())
    }

    @Test fun setterNoEffectOrHalfWriteIsUnknownNeverSuccessOrAutomaticRepeat() {
        val ctx=context();val a=action(ctx)
        for (after in listOf(ThemePortReadback(ThemeMode.DARK,ThemeMode.DARK),
                ThemePortReadback(ThemeMode.LIGHT,ThemeMode.DARK),ThemePortReadback(null,ThemeMode.LIGHT))) {
            val p=FakePort();val e=exec()
            p.onSet={p.actual=after}
            assertEquals(ThemeExecutionResult.Unknown,e.execute(a,ctx,{fence()},p))
            assertEquals(ThemeExecutionResult.NotApplied(ThemeExecutionBlock.DUPLICATE),e.execute(a,ctx,{fence()},p))
            assertEquals(1,p.writes.get());assertEquals(2,p.reads.get())
        }
    }

    @Test fun throwingSetterUsesActualReadbackNotReturnValueOrSecondWrite() {
        val ctx=context();val a=action(ctx)
        val failed=FakePort()
        failed.onSet={ throw IllegalStateException("synthetic") }
        assertEquals(ThemeExecutionResult.Unknown,exec().execute(a,ctx,{fence()},failed))
        val committed=FakePort()
        committed.onSet={target->
            committed.actual=ThemePortReadback(target,target)
            throw IllegalStateException("synthetic after change")
        }
        assertTrue(exec().execute(a,ctx,{fence()},committed) is ThemeExecutionResult.Applied)
        assertEquals(1,failed.writes.get());assertEquals(1,committed.writes.get())
    }

    @Test fun afterStartReadFailureOrPageRevocationIsUnknownNotUnchanged() {
        val ctx=context(); val a=action(ctx)
        val readFailure=FakePort()
        readFailure.onRead={n->if(n==2) throw IllegalStateException("synthetic")}
        assertEquals(ThemeExecutionResult.Unknown,exec().execute(a,ctx,{fence()},readFailure))
        val stale=FakePort();var alive=true
        stale.onSet={target->stale.actual=ThemePortReadback(target,target);alive=false}
        assertEquals(ThemeExecutionResult.Unknown,exec().execute(a,ctx,{fence(admission=alive)},stale))
        assertEquals(1,stale.writes.get());assertEquals(1,readFailure.writes.get())
    }

    @Test fun optionalKnownGenerationRequiresExactAdvanceWhileRealNullGenerationCantClaimUndo() {
        val ctx=context(generation=7);val a=action(ctx)
        val precise=FakePort(ThemePortReadback(ThemeMode.DARK,ThemeMode.DARK,7))
        val r=exec().execute(a,ctx,{fence()},precise) as ThemeExecutionResult.Applied
        assertEquals(8L,r.receipt.settingGeneration)
        val mismatch=FakePort(ThemePortReadback(ThemeMode.DARK,ThemeMode.DARK,7))
        mismatch.onSet={target->mismatch.actual=ThemePortReadback(target,target,9)}
        assertEquals(ThemeExecutionResult.Unknown,exec().execute(a,ctx,{fence()},mismatch))
    }

    @Test fun sameGenerationConcurrentAttemptsCannotBothCallSetter() {
        val ctx=context();val a=action(ctx);val p=FakePort();val e=exec()
        val entered=CountDownLatch(1);val release=CountDownLatch(1)
        p.onRead={n->if(n==1){entered.countDown();release.await()}}
        val results=java.util.Collections.synchronizedList(mutableListOf<ThemeExecutionResult>())
        val first=Thread { results+=e.execute(a,ctx,{fence()},p) }
        first.start()
        try {
            assertTrue(entered.await(3,java.util.concurrent.TimeUnit.SECONDS))
            results+=e.execute(a,ctx,{fence()},p)
        } finally { release.countDown();first.join(3000) }
        assertFalse(first.isAlive)
        assertEquals(2,results.size)
        assertEquals(1,results.count{it is ThemeExecutionResult.Applied})
        assertEquals(1,results.count{it==ThemeExecutionResult.NotApplied(ThemeExecutionBlock.DUPLICATE)})
        assertEquals(1,p.writes.get())
    }

    @Test fun suspendedLaunchCannotRebindAcrossPauseResumeOrObservedAccountReplacement() {
        val epoch=ThemeForegroundEpoch()
        val old=epoch.capture()
        val ctx=context();val a=action(ctx);val p=FakePort()
        epoch.invalidate() // pause, then foreground could become true again
        val resumed=epoch.capture()
        assertFalse(epoch.isCurrent(old));assertTrue(epoch.isCurrent(resumed))
        assertEquals(ThemeExecutionResult.NotApplied(ThemeExecutionBlock.STALE_ROUTE),
            exec().execute(a,ctx,{fence(ordinary=epoch.isCurrent(old),foreground=true)},p))
        assertEquals(0,p.reads.get());assertEquals(0,p.writes.get())
        // A replacement during the pre-write read similarly cannot revive the prior launch.
        val e=exec()
        p.onRead={epoch.invalidate()}
        assertEquals(ThemeExecutionResult.NotApplied(ThemeExecutionBlock.STALE_ROUTE),
            e.execute(a,ctx,{fence(ordinary=epoch.isCurrent(resumed))},p))
        assertEquals(0,p.writes.get())
    }
}
