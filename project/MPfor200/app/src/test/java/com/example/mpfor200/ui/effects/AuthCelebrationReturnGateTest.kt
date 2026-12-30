package com.example.mpfor200.ui.effects

import com.example.mpfor200.agent.consent.ConsentAuthUiNotice
import org.junit.Assert.*
import org.junit.Test

class AuthCelebrationReturnGateTest {
    private class Fixture {
        val owner = Any()
        val route = Any()
        val source = Any()
        val guest = ConsentAuthUiNotice(1L,false,false)
        val auth = ConsentAuthUiNotice(2L,true,false)
        val registry = SuccessCelebrationBoundary { 100L }
        val gate = AuthCelebrationReturnGate(owner,registry)
        init { assertTrue(gate.activateRoute(owner,route)) }
        fun begin(route: Any = this.route): SuccessCelebrationTicket {
            val launch = gate.begin(owner,route,guest,true,true,false)
            assertTrue(launch is AuthCelebrationLaunchDecision.Decorated)
            return (launch as AuthCelebrationLaunchDecision.Decorated).ticket
        }
        fun verify(ticket: SuccessCelebrationTicket,kind: SuccessCelebrationKind = SuccessCelebrationKind.LOGIN) {
            val attached = requireNotNull(registry.attachSource(ticket.nonce,source,kind,guest))
            val fact = if (kind == SuccessCelebrationKind.LOGIN) SuccessCelebrationFact.AUTH_LOGIN_VERIFIED
                else SuccessCelebrationFact.AUTH_REGISTRATION_VERIFIED
            assertTrue(registry.publishVerified(attached,source,fact,auth,true))
        }
        fun claim(route: Any = this.route,notice: ConsentAuthUiNotice? = auth,
            foreground: Boolean = true,mounted: Boolean = true,logged: Boolean = true) =
            gate.claim(owner,route,notice,foreground,mounted,logged)
    }

    @Test fun sameOriginRealLoginIsClaimedOnceOnlyAfterActualMount() {
        val f = Fixture()
        val ticket = f.begin()
        f.verify(ticket)
        assertTrue(f.gate.onResult(f.owner,ticket,true,ticket.nonce))
        assertNull(f.claim(foreground = false))
        assertNull(f.claim(mounted = false))
        assertTrue(f.gate.hasReturned(f.owner,f.route))
        assertEquals(SuccessCelebrationKind.LOGIN,f.claim()?.kind)
        assertNull(f.claim())
        assertFalse(f.gate.onResult(f.owner,ticket,true,ticket.nonce))
    }

    @Test fun registrationUsesSameVerifiedSourceButDistinctRealKind() {
        val f = Fixture()
        val ticket = f.begin()
        f.verify(ticket,SuccessCelebrationKind.REGISTRATION)
        assertTrue(f.gate.onResult(f.owner,ticket,true,ticket.nonce))
        assertEquals(SuccessCelebrationKind.REGISTRATION,f.claim()?.kind)
    }

    @Test fun nonceAloneOrAnOldRestoredLoggedInStateCannotInventReceipt() {
        val f = Fixture()
        val ticket = f.begin()
        assertTrue(f.gate.onResult(f.owner,ticket,true,ticket.nonce))
        assertNull(f.claim())
        assertNull(f.claim())
    }

    @Test fun guestCancelAndWrongNonceNeverFireworks() {
        for ((ok,nonce) in listOf(false to null,true to null,true to "foreign")) {
            val f = Fixture()
            val ticket = f.begin()
            f.verify(ticket)
            assertFalse(f.gate.onResult(f.owner,ticket,ok,nonce))
            assertNull(f.claim())
        }
    }

    @Test fun invalidGuestOrUnmeasuredCallerPreservesPlainBusinessAction() {
        val f = Fixture()
        for (notice in listOf<ConsentAuthUiNotice?>(null,f.auth,ConsentAuthUiNotice(3L,false,true))) {
            assertSame(AuthCelebrationLaunchDecision.Plain,
                f.gate.begin(f.owner,f.route,notice,true,true,false))
        }
        assertSame(AuthCelebrationLaunchDecision.Plain,f.gate.begin(f.owner,f.route,f.guest,false,true,false))
        assertSame(AuthCelebrationLaunchDecision.Plain,f.gate.begin(f.owner,f.route,f.guest,true,false,false))
        assertSame(AuthCelebrationLaunchDecision.Plain,f.gate.begin(f.owner,f.route,f.guest,true,true,true))
    }

    @Test fun exactSameRoutePendingDedupesButDoesNotCancelOwnCallback() {
        val f = Fixture()
        val ticket = f.begin()
        assertSame(AuthCelebrationLaunchDecision.Duplicate,f.gate.begin(f.owner,f.route,f.guest,true,true,false))
        assertTrue(f.gate.isLaunched(f.owner,ticket))
        f.verify(ticket)
        assertTrue(f.gate.onResult(f.owner,ticket,true,ticket.nonce))
        assertNotNull(f.claim())
    }

    @Test fun oldDedicatedCancellationCannotConsumeAnotherLaunchEvenWithoutNonce() {
        val f = Fixture()
        val old = f.begin()
        assertTrue(f.gate.launchAbandoned(f.owner,old))
        val fresh = f.begin()
        assertNotSame(old,fresh)
        assertFalse(f.gate.onResult(f.owner,old,false,null))
        assertTrue(f.gate.isLaunched(f.owner,fresh))
        f.verify(fresh)
        assertTrue(f.gate.onResult(f.owner,fresh,true,fresh.nonce))
        assertNotNull(f.claim())
    }

    @Test fun routeReplacedAndOldSuccessCannotClearOrBorrowNewTicket() {
        val f = Fixture()
        val old = f.begin()
        val route = Any()
        assertTrue(f.gate.activateRoute(f.owner,route))
        val fresh = f.begin(route)
        assertFalse(f.gate.onResult(f.owner,old,true,old.nonce))
        assertFalse(f.gate.leaveRoute(f.owner,f.route))
        assertTrue(f.gate.isLaunched(f.owner,fresh))
        f.verify(fresh)
        assertTrue(f.gate.onResult(f.owner,fresh,true,fresh.nonce))
        assertNull(f.claim())
        assertNotNull(f.claim(route))
    }

    @Test fun oldReturnedBeforeLeavingRouteDoesNotReplayIfRouteComesBack() {
        val f = Fixture()
        val ticket = f.begin()
        f.verify(ticket)
        assertTrue(f.gate.onResult(f.owner,ticket,true,ticket.nonce))
        assertTrue(f.gate.leaveRoute(f.owner,f.route))
        assertTrue(f.gate.activateRoute(f.owner,Any()))
        assertTrue(f.gate.activateRoute(f.owner,f.route))
        assertNull(f.claim())
    }

    @Test fun actualPauseAfterReturnDropsOnlyThatReceiptNotPendingLogin() {
        val f = Fixture()
        val ticket = f.begin()
        assertFalse(f.gate.dropReturned(f.owner))
        assertTrue(f.gate.isLaunched(f.owner,ticket))
        f.verify(ticket)
        assertTrue(f.gate.onResult(f.owner,ticket,true,ticket.nonce))
        assertTrue(f.gate.dropReturned(f.owner))
        assertNull(f.claim())
    }

    @Test fun verifiedCurrentNoticeMustBeTheExactNewIdentityAndRealLoggedInSnapshot() {
        for (notice in listOf(ConsentAuthUiNotice(2L,true,false),ConsentAuthUiNotice(3L,false,false),
            ConsentAuthUiNotice(4L,false,true),null)) {
            val f = Fixture()
            val ticket = f.begin()
            f.verify(ticket)
            assertTrue(f.gate.onResult(f.owner,ticket,true,ticket.nonce))
            assertNull(f.claim(notice = notice))
            assertNull(f.claim())
        }
        val f = Fixture()
        val t = f.begin()
        f.verify(t)
        assertTrue(f.gate.onResult(f.owner,t,true,t.nonce))
        assertNull(f.claim(logged = false))
    }

    @Test fun foreignOriginOrDestroyedOriginNeverClaimOrPoisonCurrentReturn() {
        val f = Fixture()
        val ticket = f.begin()
        val foreign = Any()
        assertFalse(f.gate.close(foreign))
        assertFalse(f.gate.onResult(foreign,ticket,true,ticket.nonce))
        f.verify(ticket)
        assertTrue(f.gate.onResult(f.owner,ticket,true,ticket.nonce))
        assertNull(f.gate.claim(foreign,f.route,f.auth,true,true,true))
        assertTrue(f.gate.close(f.owner))
        assertNull(f.claim())
    }
}
