package com.example.mpfor200.agent.consent

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Pure lifecycle/selection fixtures. No Android, account, stored task, URL or transport. */
class AgentPageAdmissionTest {
    private class Fixture {
        val page = Any()
        val notice = AgentPageNotice(Any(),1L)
        val admission = AgentPageAdmission(page)
        fun resume(): AgentPageAdmissionLease {
            assertTrue(admission.resume(page,notice))
            return requireNotNull(admission.acquire(page,notice))
        }
        fun picker(lease: AgentPageAdmissionLease, route: AgentPagePickerRoute = AgentPagePickerRoute.PICKER) =
            requireNotNull(admission.beginPicker(page,notice,lease,route))
    }

    @Test fun noAdmissionBeforeActualForegroundAndUnknownNoticeCannotGrant() {
        val f = Fixture()
        assertNull(f.admission.acquire(f.page,f.notice))
        assertFalse(f.admission.resume(f.page,null))
        assertNull(f.admission.acquire(f.page,f.notice))
        assertTrue(f.admission.observeNotice(f.page,f.notice)) // actual later notice while foreground
        val live = requireNotNull(f.admission.acquire(f.page,f.notice))
        assertTrue(f.admission.isCurrent(live))
        assertTrue(f.admission.verify(live,f.page,f.notice))
        assertSame(live,f.admission.acquire(f.page,f.notice))
    }

    @Test fun sameActualNoticeWrapperIsNotANewEpochButNewPublicationIs() {
        val f = Fixture()
        val first = f.resume()
        val same = AgentPageNotice(f.notice.reference,f.notice.sequence)
        assertTrue(f.admission.observeNotice(f.page,same))
        assertSame(first,f.admission.acquire(f.page,same))
        assertTrue(f.admission.resume(f.page,same))
        val actualReplacement = AgentPageNotice(Any(),2L)
        assertTrue(f.admission.observeNotice(f.page,actualReplacement))
        val next = requireNotNull(f.admission.acquire(f.page,actualReplacement))
        assertNotSame(first,next)
        assertTrue(first.isRevoked())
        assertFalse(f.admission.verify(first,f.page,actualReplacement))
        assertFalse(f.admission.verify(next,f.page,f.notice))
        assertFalse(f.admission.resume(f.page,f.notice))
        assertFalse(f.admission.observeNotice(f.page,f.notice))
        assertTrue(f.admission.isCurrent(next))
    }

    @Test fun equalSequenceConflictingReferenceFailsClosedUntilStrictlyNewerNotice() {
        val f = Fixture()
        val before = f.resume()
        val conflicting = AgentPageNotice(Any(),f.notice.sequence)
        assertFalse(f.admission.observeNotice(f.page,conflicting))
        assertTrue(before.isRevoked())
        assertFalse(f.admission.resume(f.page,f.notice))
        assertFalse(f.admission.observeNotice(f.page,f.notice))
        assertNull(f.admission.acquire(f.page,conflicting))
        val new = AgentPageNotice(Any(),2L)
        assertTrue(f.admission.observeNotice(f.page,new))
        val next = requireNotNull(f.admission.acquire(f.page,new))
        assertFalse(f.admission.observeNotice(f.page,conflicting))
        assertTrue(f.admission.isCurrent(next))
    }

    @Test fun uncertainActualNoticeRevokesWithoutErasingHighWaterOrRevivingOldLease() {
        val f = Fixture()
        val first = f.resume()
        val high = AgentPageNotice(Any(),5L)
        assertTrue(f.admission.observeNotice(f.page,high))
        val highLease = requireNotNull(f.admission.acquire(f.page,high))
        assertFalse(f.admission.observeNotice(f.page,null))
        assertTrue(highLease.isRevoked())
        assertTrue(first.isRevoked())
        assertFalse(f.admission.resume(f.page,f.notice))
        assertNull(f.admission.acquire(f.page,f.notice))
        assertTrue(f.admission.observeNotice(f.page,AgentPageNotice(high.reference,5L)))
        val restored = requireNotNull(f.admission.acquire(f.page,high))
        assertNotSame(highLease,restored)
        assertTrue(f.admission.isCurrent(restored))
        val invalid = AgentPageNotice(Any(),-1L)
        assertFalse(f.admission.observeNotice(f.page,invalid))
        assertTrue(restored.isRevoked())
        assertNull(f.admission.acquire(f.page,high))
    }

    @Test fun ordinaryPauseResumeAndRouteDepartureAlwaysRequireFreshLease() {
        val f = Fixture()
        val first = f.resume()
        assertTrue(f.admission.pause(f.page))
        assertTrue(first.isRevoked())
        assertNull(f.admission.acquire(f.page,f.notice))
        val next = f.resume()
        assertNotSame(first,next)
        assertTrue(f.admission.leaveRoute(f.page))
        assertTrue(next.isRevoked())
        assertFalse(f.admission.isCurrent(next))
        assertNull(f.admission.acquire(f.page,f.notice))
        val third = f.resume()
        assertNotSame(next,third)
        assertFalse(f.admission.isCurrent(first))
        assertTrue(f.admission.isCurrent(third))
    }

    @Test fun expectedPickerRetainsOnlySelectionTicketAndExactForegroundCallbackIssuesNewLease() {
        val f = Fixture()
        val before = f.resume()
        val ticket = f.picker(before)
        assertTrue(before.isRevoked())
        assertTrue(f.admission.isPickerCurrent(ticket))
        assertNull(f.admission.acquire(f.page,f.notice))
        assertFalse(f.admission.verify(before,f.page,f.notice))
        assertTrue(f.admission.pause(f.page,ticket))
        assertTrue(f.admission.pause(f.page,ticket)) // expected ON_STOP repeats the same launch
        assertNull(f.admission.acquire(f.page,f.notice))
        assertSame(AgentPagePickerAdmission.DeferUntilResumed,
            f.admission.acceptPicker(f.page,f.notice,ticket,ticket.route,ticket.nonce))
        assertTrue(f.admission.resume(f.page,f.notice,ticket))
        assertNull(f.admission.acquire(f.page,f.notice))
        val accepted = f.admission.acceptPicker(f.page,f.notice,ticket,ticket.route,ticket.nonce) as AgentPagePickerAdmission.Accepted
        assertTrue(ticket.isRevoked())
        assertFalse(f.admission.isPickerCurrent(ticket))
        assertNotSame(before,accepted.lease)
        assertTrue(f.admission.isCurrent(accepted.lease))
        assertSame(AgentPagePickerAdmission.Drop,f.admission.acceptPicker(f.page,f.notice,ticket,ticket.route,ticket.nonce))
        assertSame(accepted.lease,f.admission.acquire(f.page,f.notice))
        assertTrue(f.admission.isCurrent(accepted.lease))
    }

    @Test fun duplicateResumeBeforeExpectedPauseDoesNotBreakFirstRoundTrip() {
        val f = Fixture()
        val ticket = f.picker(f.resume())
        assertTrue(f.admission.resume(f.page,f.notice,ticket)) // still awaiting actual pause
        assertTrue(f.admission.pause(f.page,ticket))
        assertTrue(f.admission.isPickerCurrent(ticket))
        assertTrue(f.admission.resume(f.page,f.notice,ticket))
        assertTrue(f.admission.acceptPicker(f.page,f.notice,ticket,ticket.route,ticket.nonce) is AgentPagePickerAdmission.Accepted)
    }

    @Test fun oldOrForeignExpectedResumeCannotPoisonNewPendingOrPausedPicker() {
        val f = Fixture()
        val stale = f.picker(f.resume())
        val first = f.admission.acceptPicker(f.page,f.notice,stale,stale.route,stale.nonce) as AgentPagePickerAdmission.Accepted
        val current = f.picker(first.lease,AgentPagePickerRoute.EDITOR)
        val other = Fixture()
        val foreign = other.picker(other.resume())
        for (paused in listOf(false,true)) {
            if (paused) assertTrue(f.admission.pause(f.page,current))
            assertFalse(f.admission.resume(f.page,f.notice,stale))
            assertFalse(f.admission.resume(f.page,f.notice,foreign))
            assertTrue(f.admission.isPickerCurrent(current))
            assertFalse(current.isRevoked())
            assertNull(f.admission.acquire(f.page,f.notice))
        }
        assertSame(AgentPagePickerAdmission.DeferUntilResumed,
            f.admission.acceptPicker(f.page,f.notice,current,current.route,current.nonce))
        assertTrue(f.admission.resume(f.page,f.notice,current))
        assertNull(f.admission.acquire(f.page,f.notice))
        val accepted = f.admission.acceptPicker(f.page,f.notice,current,current.route,current.nonce) as AgentPagePickerAdmission.Accepted
        assertTrue(f.admission.isCurrent(accepted.lease))
        assertFalse(f.admission.resume(f.page,f.notice,stale))
        assertTrue(f.admission.isCurrent(accepted.lease))
        assertTrue(other.admission.isPickerCurrent(foreign))
    }

    @Test fun immediateForegroundCallbackRequiresExactRouteNonceAndTicket() {
        val f = Fixture()
        val before = f.resume()
        val ticket = f.picker(before,AgentPagePickerRoute.EDITOR)
        val forged = AgentPagePickerTicket(ticket.issuer,ticket.epoch,ticket.route,ticket.nonce)
        assertSame(AgentPagePickerAdmission.Drop,f.admission.acceptPicker(f.page,f.notice,forged,ticket.route,ticket.nonce))
        assertSame(AgentPagePickerAdmission.Drop,f.admission.acceptPicker(f.page,f.notice,ticket,AgentPagePickerRoute.PICKER,ticket.nonce))
        assertSame(AgentPagePickerAdmission.Drop,f.admission.acceptPicker(f.page,f.notice,ticket,ticket.route,"wrong"))
        assertTrue(f.admission.isPickerCurrent(ticket))
        val result = f.admission.acceptPicker(f.page,f.notice,ticket,ticket.route,ticket.nonce)
        assertTrue(result is AgentPagePickerAdmission.Accepted)
        assertTrue(f.admission.isCurrent((result as AgentPagePickerAdmission.Accepted).lease))
    }

    @Test fun wrongOrUnexpectedPauseAndSecondRealPauseAfterResumeRevokeWholeRoundTrip() {
        val f = Fixture()
        val ticket = f.picker(f.resume())
        assertTrue(f.admission.pause(f.page)) // no matching expected ticket
        assertTrue(ticket.isRevoked())
        assertFalse(f.admission.resume(f.page,f.notice,ticket))
        assertNull(f.admission.acquire(f.page,f.notice))
        assertTrue(f.admission.resume(f.page,f.notice))
        assertSame(AgentPagePickerAdmission.Drop,f.admission.acceptPicker(f.page,f.notice,ticket,ticket.route,ticket.nonce))
        val newer = f.picker(requireNotNull(f.admission.acquire(f.page,f.notice)))
        assertTrue(f.admission.pause(f.page,newer))
        assertTrue(f.admission.resume(f.page,f.notice,newer))
        assertTrue(f.admission.pause(f.page,newer)) // second trip is not expected
        assertTrue(newer.isRevoked())
        assertNull(f.admission.acquire(f.page,f.notice))
        assertSame(AgentPagePickerAdmission.Drop,f.admission.acceptPicker(f.page,f.notice,newer,newer.route,newer.nonce))
    }

    @Test fun sameAccountNewNoticeDuringExpectedPauseCannotAcceptOldCallback() {
        val f = Fixture()
        val ticket = f.picker(f.resume())
        assertTrue(f.admission.pause(f.page,ticket))
        val newer = AgentPageNotice(Any(),2L)
        assertTrue(f.admission.observeNotice(f.page,newer))
        assertFalse(f.admission.isPickerCurrent(ticket))
        assertNull(f.admission.acquire(f.page,newer))
        assertFalse(f.admission.resume(f.page,f.notice,ticket))
        assertFalse(f.admission.resume(f.page,newer,ticket))
        assertNull(f.admission.acquire(f.page,newer))
        assertTrue(f.admission.resume(f.page,newer))
        assertSame(AgentPagePickerAdmission.Drop,f.admission.acceptPicker(f.page,newer,ticket,ticket.route,ticket.nonce))
        val current = requireNotNull(f.admission.acquire(f.page,newer))
        assertTrue(f.admission.isCurrent(current))
        assertTrue(ticket.isRevoked())
    }

    @Test fun cancellingWhilePausedNeverRestoresWireAndCancellingForegroundCreatesNoGrant() {
        val f = Fixture()
        val before = f.resume()
        val ticket = f.picker(before)
        assertTrue(f.admission.pause(f.page,ticket))
        assertTrue(f.admission.cancelPicker(f.page,f.notice,ticket))
        assertNull(f.admission.acquire(f.page,f.notice))
        assertFalse(f.admission.cancelPicker(f.page,f.notice,ticket))
        val newLease = f.resume()
        assertNotSame(before,newLease)
        val next = f.picker(newLease)
        assertTrue(f.admission.cancelPicker(f.page,f.notice,next))
        assertFalse(f.admission.isCurrent(newLease))
        val explicitNew = requireNotNull(f.admission.acquire(f.page,f.notice))
        assertNotSame(newLease,explicitNew)
        assertTrue(f.admission.isCurrent(explicitNew))
        assertTrue(next.isRevoked())
    }

    @Test fun wrongPageOtherPublisherAndForgedLeaseCannotPoisonLiveLeaseOrTicket() {
        val f = Fixture()
        val other = Fixture()
        val live = f.resume()
        val foreign = other.resume()
        val forged = AgentPageAdmissionLease(live.issuer,live.epoch)
        assertFalse(f.admission.isCurrent(foreign))
        assertFalse(f.admission.isCurrent(forged))
        assertNull(f.admission.beginPicker(other.page,f.notice,live,AgentPagePickerRoute.PICKER))
        assertFalse(f.admission.pause(other.page))
        assertFalse(f.admission.close(other.page))
        assertFalse(f.admission.observeNotice(other.page,AgentPageNotice(Any(),Long.MAX_VALUE,true)))
        assertTrue(f.admission.isCurrent(live))
        val ticket = f.picker(live)
        assertFalse(other.admission.isPickerCurrent(ticket))
        assertSame(AgentPagePickerAdmission.Drop,f.admission.acceptPicker(other.page,f.notice,ticket,ticket.route,ticket.nonce))
        assertFalse(f.admission.cancelPicker(other.page,f.notice,ticket))
        assertTrue(f.admission.verifyPicker(ticket,f.page,f.notice))
        assertTrue(other.admission.isCurrent(foreign))
        assertFalse(ticket.toString().contains(ticket.nonce))
    }

    @Test fun closeAndTerminalNoticeAreTerminalEvenWithNewerLifecycleEvents() {
        val f = Fixture()
        val ticket = f.picker(f.resume())
        assertTrue(f.admission.close(f.page))
        assertTrue(ticket.isRevoked())
        val newer = AgentPageNotice(Any(),2L)
        assertFalse(f.admission.resume(f.page,newer,ticket))
        assertFalse(f.admission.observeNotice(f.page,newer))
        assertNull(f.admission.acquire(f.page,newer))
        assertFalse(f.admission.leaveRoute(f.page))
        assertSame(AgentPagePickerAdmission.Drop,f.admission.acceptPicker(f.page,newer,ticket,ticket.route,ticket.nonce))
        val other = Fixture()
        val live = other.resume()
        val terminal = AgentPageNotice(Any(),Long.MAX_VALUE,true)
        assertFalse(other.admission.observeNotice(other.page,terminal))
        assertTrue(live.isRevoked())
        assertFalse(other.admission.resume(other.page,other.notice))
        assertNull(other.admission.acquire(other.page,terminal))
    }

    /** Two independent synthetic callers contend at the single short monitor. */
    private fun race(operation: () -> Unit) {
        val ready = CountDownLatch(2)
        val go = CountDownLatch(1)
        val done = CountDownLatch(2)
        val failures = ConcurrentLinkedQueue<Throwable>()
        val workers = List(2) { Thread {
            ready.countDown()
            try { check(go.await(5,TimeUnit.SECONDS)); operation() }
            catch (failure: Throwable) { failures.add(failure) }
            finally { done.countDown() }
        }.also { it.start() } }
        try { assertTrue(ready.await(5,TimeUnit.SECONDS)); go.countDown(); assertTrue(done.await(5,TimeUnit.SECONDS)) }
        finally { go.countDown(); workers.forEach { it.join(5000) } }
        if (failures.isNotEmpty()) throw AssertionError(failures.peek())
    }

    @Test fun oneContendingPickerLaunchAndOneCallbackCanWin() {
        val f = Fixture()
        val before = f.resume()
        val tickets = ConcurrentLinkedQueue<AgentPagePickerTicket>()
        race { f.admission.beginPicker(f.page,f.notice,before,AgentPagePickerRoute.PICKER)?.let(tickets::add) }
        assertEquals(1,tickets.size)
        val ticket = tickets.single()
        assertTrue(before.isRevoked())
        assertTrue(f.admission.pause(f.page,ticket))
        assertTrue(f.admission.resume(f.page,f.notice,ticket))
        val results = ConcurrentLinkedQueue<AgentPagePickerAdmission>()
        race { results.add(f.admission.acceptPicker(f.page,f.notice,ticket,ticket.route,ticket.nonce)) }
        val accepted = results.filterIsInstance<AgentPagePickerAdmission.Accepted>().single()
        assertEquals(1,results.count { it === AgentPagePickerAdmission.Drop })
        assertTrue(f.admission.isCurrent(accepted.lease))
        assertFalse(f.admission.isCurrent(before))
    }

    @Test fun routeLeaveDuringPickerAndDelayedOldNoticeCannotRebindNewEpoch() {
        val f = Fixture()
        val ticket = f.picker(f.resume())
        assertTrue(f.admission.leaveRoute(f.page))
        assertTrue(ticket.isRevoked())
        val newer = AgentPageNotice(Any(),2L)
        assertTrue(f.admission.observeNotice(f.page,newer))
        assertNull(f.admission.acquire(f.page,newer))
        assertFalse(f.admission.resume(f.page,f.notice,ticket))
        assertTrue(f.admission.resume(f.page,newer))
        val current = requireNotNull(f.admission.acquire(f.page,newer))
        assertSame(AgentPagePickerAdmission.Drop,f.admission.acceptPicker(f.page,f.notice,ticket,ticket.route,ticket.nonce))
        assertTrue(f.admission.isCurrent(current))
    }
}
