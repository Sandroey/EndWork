package com.example.mpfor200.agent.appintent

import com.example.mpfor200.agent.consent.AgentPageAdmission
import com.example.mpfor200.agent.consent.AgentPageNotice
import org.junit.Assert.*
import org.junit.Test

class GuidedThemeTargetTest {
    private class Harness {
        var now = 1_000L
        val sourceOwner = Any()
        val targetOwner = Any()
        val surface = Any()
        val token = Any()
        val visit = Any()
        val notice = AgentPageNotice(Any(),1)
        val source = AgentPageAdmission(sourceOwner)
        val target = AgentPageAdmission(targetOwner)
        val sourceLease = run {
            assertTrue(source.resume(sourceOwner,notice))
            requireNotNull(source.acquire(sourceOwner,notice))
        }
        val scope = ThemePageScope("guided",1L)
        val evidence = ThemeCapabilityEvidence(scope,"actual",ThemeMode.entries.toSet(),
            ThemeMode.LIGHT,ThemeMode.LIGHT,null,true,true)
        val context = ThemeIntentContext(scope,ThemeDomain.APP_ACTION,false,true,evidence)
        val action = (ThemeIntentPlanner().plan("切换到深色模式",context).decision as ThemeDecision.DirectApply).action
        val permit = requireNotNull(GuidedThemeTarget.prepare(action,context,surface,token,notice,sourceLease,targetOwner) { now })
        val targetLease = run {
            assertTrue(target.resume(targetOwner,notice))
            requireNotNull(target.acquire(targetOwner,notice))
        }
        fun fence(lease: com.example.mpfor200.agent.consent.AgentPageAdmissionLease? = targetLease,
            owner:Any=targetOwner, exactVisit:Any=visit, actualSurface:Any=surface, conversation:Any=token,
            actualNotice:AgentPageNotice?=notice, foreground:Boolean=true, visitCurrent:Boolean=true,
            admissionCurrent:Boolean=true) =
            GuidedThemeTargetFence(owner,exactVisit,actualSurface,conversation,actualNotice,lease,
                admissionCurrent,foreground,visitCurrent)
        fun mount() {
            assertTrue(permit.bindVisit(visit))
            assertTrue(source.leaveRoute(sourceOwner))
            assertTrue(permit.mount(fence()))
        }
    }

    @Test fun sourceMustLeaveAndDistinctActualTargetLeaseMustMountBeforeOnceOnlyExecution() {
        val h=Harness()
        assertTrue(h.permit.bindVisit(h.visit))
        assertFalse(h.permit.mount(h.fence())) // source is still live
        assertFalse(h.permit.claimExecution(h.fence()))
        assertTrue(h.source.leaveRoute(h.sourceOwner))
        assertFalse(h.permit.mount(h.fence(lease=h.sourceLease)))
        assertTrue(h.permit.mount(h.fence()))
        assertFalse(h.permit.mount(h.fence()))
        assertFalse(h.permit.markSetterStarted(h.fence()))
        assertTrue(h.permit.claimExecution(h.fence()))
        assertFalse(h.permit.claimExecution(h.fence()))
        assertTrue(h.permit.markSetterStarted(h.fence()))
        assertTrue(h.permit.setterStarted)
        assertFalse(h.permit.markSetterStarted(h.fence()))
        assertTrue(h.permit.finish())
        assertFalse(h.permit.current(h.fence()))
        assertFalse(h.permit.claimExecution(h.fence()))
    }

    @Test fun oldOrForeignOwnerVisitSurfaceTokenDoesNotPoisonActualTarget() {
        val h=Harness()
        h.mount()
        assertFalse(h.permit.current(h.fence(owner=Any())))
        assertFalse(h.permit.current(h.fence(exactVisit=Any())))
        assertFalse(h.permit.current(h.fence(actualSurface=Any())))
        assertFalse(h.permit.current(h.fence(conversation=Any())))
        assertTrue(h.permit.current(h.fence()))
        assertTrue(h.permit.claimExecution(h.fence()))
        assertTrue(h.permit.finish())
        assertFalse(h.permit.setterStarted)
    }

    @Test fun actualPauseOrChangedNoticeCannotBeRevivedBySameValueLater() {
        val a=Harness()
        a.mount()
        assertFalse(a.permit.current(a.fence(foreground=false)))
        assertFalse(a.permit.current(a.fence()))
        assertFalse(a.permit.claimExecution(a.fence()))
        val b=Harness()
        b.mount()
        assertFalse(b.permit.current(b.fence(actualNotice=AgentPageNotice(Any(),2))))
        assertFalse(b.permit.current(b.fence()))
    }

    @Test fun actualTargetLeaseReplacementOrDepartureInvalidatesPreviouslyClaimedOption() {
        val h=Harness()
        h.mount()
        assertTrue(h.permit.claimExecution(h.fence()))
        assertTrue(h.target.leaveRoute(h.targetOwner))
        assertTrue(h.target.resume(h.targetOwner,h.notice))
        val replacement=requireNotNull(h.target.acquire(h.targetOwner,h.notice))
        assertFalse(h.permit.markSetterStarted(h.fence(lease=replacement)))
        assertFalse(h.permit.markSetterStarted(h.fence()))
        assertFalse(h.permit.setterStarted)
    }

    @Test fun timeoutBackAndManualCancelNeverRebindOrStartLateSetter() {
        val h=Harness()
        h.mount()
        h.now += 15001L
        assertFalse(h.permit.claimExecution(h.fence()))
        h.now -= 15001L
        assertFalse(h.permit.current(h.fence()))
        val a=Harness()
        a.mount()
        assertTrue(a.permit.claimExecution(a.fence()))
        assertTrue(a.permit.cancel())
        assertFalse(a.permit.markSetterStarted(a.fence()))
        assertFalse(a.permit.bindVisit(Any()))
        assertFalse(a.permit.setterStarted)
    }

    @Test fun terminalNoticeInvalidActionAndRevokedSourceCannotPrepare() {
        val h=Harness()
        assertNull(GuidedThemeTarget.prepare(h.action,h.context,h.surface,h.token,
            AgentPageNotice(Any(),2,true),h.sourceLease,h.targetOwner))
        val wrongContext=ThemeIntentContext(h.scope,ThemeDomain.APP_ACTION,false,true,h.evidence)
        assertNull(GuidedThemeTarget.prepare(h.action,wrongContext,h.surface,h.token,h.notice,h.sourceLease,h.targetOwner))
        assertTrue(h.source.leaveRoute(h.sourceOwner))
        assertNull(GuidedThemeTarget.prepare(h.action,h.context,h.surface,h.token,h.notice,h.sourceLease,h.targetOwner))
    }

    @Test fun clockRegressionAndActualCurrentVisitLossAreOneWay() {
        val a=Harness()
        a.mount()
        a.now--
        assertFalse(a.permit.current(a.fence()))
        a.now++
        assertFalse(a.permit.current(a.fence()))
        val b=Harness()
        b.mount()
        assertFalse(b.permit.current(b.fence(visitCurrent=false)))
        assertFalse(b.permit.current(b.fence()))
    }
}
