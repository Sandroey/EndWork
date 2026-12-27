package com.example.mpfor200.agent.session

import com.example.mpfor200.agent.consent.ConsentAuthEpochPublisher
import com.example.mpfor200.agent.consent.ConsentAuthTransitionKind
import com.example.mpfor200.agent.consent.ConsentLegacyIdentity
import com.example.mpfor200.agent.consent.ConsentRestoreOutcome
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class ProcessRestoreOnceTest {
    @Test fun successfulGuestRestoreRunsOnlyOnceWithoutCheckingIdentityAgain() {
        val once = ProcessRestoreOnce()
        var checks = 0
        var restores = 0
        fun initialize() = once.restoreIfNeeded({ checks++; false }, { restores++ })
        assertEquals(ProcessRestoreOnce.Outcome.RESTORED, initialize())
        repeat(5) { assertEquals(ProcessRestoreOnce.Outcome.ALREADY_READY, initialize()) }
        assertEquals(1, checks)
        assertEquals(1, restores)
    }

    @Test fun realVerifiedIdentityBeforeFirstRestoreDoesNotOverwriteIt() {
        val once = ProcessRestoreOnce()
        val f = AuthFixture()
        val proof = f.login(f.first)
        val actualNotice = f.publisher.noticeNow()
        var restores = 0
        assertEquals(ProcessRestoreOnce.Outcome.VERIFIED_IDENTITY_PRESENT,
            once.restoreIfNeeded(f::hasVerified) { restores++ })
        assertEquals(ProcessRestoreOnce.Outcome.ALREADY_READY,
            once.restoreIfNeeded({ error("Duplicate must not read auth") }) { restores++ })
        assertEquals(0, restores)
        assertSame(actualNotice, f.publisher.noticeNow())
        assertSame(proof, f.publisher.current(f.read))
    }

    @Test fun unverifiedLegacyTupleDoesNotSkipTheActualInitialRestore() {
        val once = ProcessRestoreOnce()
        val f = AuthFixture()
        f.actual = f.first // a synthetic legacy tuple is NOT proof
        assertFalse(f.hasVerified())
        var restores = 0
        assertEquals(ProcessRestoreOnce.Outcome.RESTORED, once.restoreIfNeeded(f::hasVerified) {
            restores++
            assertEquals(ConsentRestoreOutcome.PENDING_PROFILE, f.restore(f.first))
        })
        assertEquals(1, restores)
        assertNull(f.publisher.current(f.read))
    }

    @Test fun firstRestoreFailurePropagatesAndPermitsExactRetry() {
        val once = ProcessRestoreOnce()
        val failed = IllegalStateException("synthetic preference read")
        var calls = 0
        try {
            once.restoreIfNeeded({ false }) { calls++; throw failed }
            fail("Original failure must propagate")
        } catch (e: IllegalStateException) { assertSame(failed, e) }
        assertEquals(ProcessRestoreOnce.Outcome.RESTORED,
            once.restoreIfNeeded({ false }) { calls++ })
        assertEquals(ProcessRestoreOnce.Outcome.ALREADY_READY,
            once.restoreIfNeeded({ false }) { calls++ })
        assertEquals(2, calls)
    }

    @Test fun unavailableVerificationFallsBackToTheUnchangedRestore() {
        val once = ProcessRestoreOnce()
        var calls = 0
        val result = once.restoreIfNeeded({ throw IllegalStateException("synthetic authority read") }) { calls++ }
        assertEquals(ProcessRestoreOnce.Outcome.RESTORED, result)
        assertEquals(1, calls)
    }

    @Test fun verificationAndRestoreCanReenterWithoutStartingSecondRestore() {
        val once = ProcessRestoreOnce()
        val inner = ArrayList<ProcessRestoreOnce.Outcome>()
        val outer = once.restoreIfNeeded({
            inner += once.restoreIfNeeded({ error("Reentrant verification") }) { fail("Reentrant restore") }
            false
        }) {
            inner += once.restoreIfNeeded({ error("Reentrant verification") }) { fail("Reentrant restore") }
        }
        assertEquals(ProcessRestoreOnce.Outcome.RESTORED, outer)
        assertEquals(listOf(ProcessRestoreOnce.Outcome.IN_PROGRESS, ProcessRestoreOnce.Outcome.IN_PROGRESS), inner)
    }

    @Test fun concurrentInitReturnsWithoutWaitingOnThePreferenceRestore() {
        val once = ProcessRestoreOnce()
        val pool = Executors.newFixedThreadPool(2)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        try {
            val first = pool.submit<ProcessRestoreOnce.Outcome> {
                once.restoreIfNeeded({ false }) {
                    entered.countDown()
                    assertTrue(release.await(5, TimeUnit.SECONDS))
                }
            }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            val duplicate = pool.submit<ProcessRestoreOnce.Outcome> {
                once.restoreIfNeeded({ error("Duplicate checked auth") }) { fail("Duplicate restored") }
            }
            assertEquals(ProcessRestoreOnce.Outcome.IN_PROGRESS, duplicate.get(2, TimeUnit.SECONDS))
            release.countDown()
            assertEquals(ProcessRestoreOnce.Outcome.RESTORED, first.get(5, TimeUnit.SECONDS))
            assertEquals(ProcessRestoreOnce.Outcome.ALREADY_READY,
                once.restoreIfNeeded({ false }) { fail("Completed duplicate restored") })
        } finally { release.countDown(); pool.shutdownNow() }
    }

    @Test fun coldRestoreKeepsTheActualExistingProfileAnchorAcrossCameraInit() {
        val f = AuthFixture()
        val once = ProcessRestoreOnce()
        var calls = 0
        fun initialize() = once.restoreIfNeeded(f::hasVerified) {
            calls++
            assertEquals(ConsentRestoreOutcome.PENDING_PROFILE, f.restore(f.first))
        }
        assertEquals(ProcessRestoreOnce.Outcome.RESTORED, initialize())
        val before = f.publisher.noticeNow()
        val profile = requireNotNull(f.publisher.captureRestoreProfile(f.first.token,f.read))
        assertEquals(ProcessRestoreOnce.Outcome.ALREADY_READY, initialize())
        assertSame(before, f.publisher.noticeNow())
        f.publisher.observeLegacyMutation(null,f.read) { f.actual = f.actual.copy(ownerId = f.first.ownerId) }
        assertTrue(f.publisher.finishRestoreProfile(profile,f.first.token,f.first.ownerId,f.read))
        val proof = requireNotNull(f.publisher.current(f.read))
        val readyNotice = f.publisher.noticeNow()
        val lease = requireNotNull(f.publisher.bindInvalidation(proof,f.read))
        assertEquals(ProcessRestoreOnce.Outcome.ALREADY_READY, initialize())
        assertSame(readyNotice, f.publisher.noticeNow())
        assertSame(proof, f.publisher.current(f.read))
        assertFalse(lease.isRevoked())
        assertEquals(1, calls)
    }

    @Test fun trueLoginRegisterLogoutAndSameTokenReloginStillInvalidateActualAuthority() {
        val f = AuthFixture()
        val once = ProcessRestoreOnce()
        assertEquals(ProcessRestoreOnce.Outcome.RESTORED, once.restoreIfNeeded(f::hasVerified) {
            val init = f.publisher.begin(ConsentAuthTransitionKind.INIT, f.read)
            f.publisher.abandon(init)
        })
        val guestNotice = f.publisher.noticeNow()
        assertEquals(ProcessRestoreOnce.Outcome.ALREADY_READY,
            once.restoreIfNeeded(f::hasVerified) { fail("Camera restored guest again") })
        assertSame(guestNotice,f.publisher.noticeNow())
        val first = f.login(f.first)
        val firstNotice = f.publisher.noticeNow()
        val firstLease = requireNotNull(f.publisher.bindInvalidation(first,f.read))
        val relogged = f.login(f.first)
        assertTrue(firstLease.isRevoked())
        assertNotSame(first, relogged)
        assertNotSame(firstNotice,f.publisher.noticeNow())
        val reloggedLease = requireNotNull(f.publisher.bindInvalidation(relogged,f.read))
        val registered = f.login(f.second,ConsentAuthTransitionKind.REGISTER)
        assertTrue(reloggedLease.isRevoked())
        val lastLease = requireNotNull(f.publisher.bindInvalidation(registered,f.read))
        val logout = f.publisher.begin(ConsentAuthTransitionKind.LOGOUT,f.read)
        f.publisher.observeLegacyMutation(logout,f.read) { f.actual = ConsentLegacyIdentity(0,"",false) }
        f.publisher.abandon(logout)
        val loggedOut = f.publisher.noticeNow()
        assertTrue(lastLease.isRevoked())
        assertNull(f.publisher.current(f.read))
        assertEquals(ProcessRestoreOnce.Outcome.ALREADY_READY,
            once.restoreIfNeeded(f::hasVerified) { fail("Restore must not undo explicit logout") })
        assertSame(loggedOut,f.publisher.noticeNow())
        assertNull(f.publisher.current(f.read))
    }

    @Test fun aNewProcessGateDoesNotInheritPriorCompletion() {
        val first = ProcessRestoreOnce()
        val second = ProcessRestoreOnce()
        var calls = 0
        assertEquals(ProcessRestoreOnce.Outcome.RESTORED, first.restoreIfNeeded({ false }) { calls++ })
        assertEquals(ProcessRestoreOnce.Outcome.RESTORED, second.restoreIfNeeded({ false }) { calls++ })
        assertEquals(2, calls)
    }

    /** Real pure auth publisher with synthetic identities only; no preferences, actual accounts or network. */
    private class AuthFixture {
        val publisher = ConsentAuthEpochPublisher()
        val first = ConsentLegacyIdentity(7,"synthetic-token-a",true)
        val second = ConsentLegacyIdentity(9,"synthetic-token-b",true)
        var actual = ConsentLegacyIdentity(0,"",false)
        val read: () -> ConsentLegacyIdentity = { actual }

        fun hasVerified(): Boolean = publisher.noticeNow().available && publisher.current(read) != null

        fun restore(value: ConsentLegacyIdentity): ConsentRestoreOutcome {
            val transition = publisher.begin(ConsentAuthTransitionKind.INIT,read)
            val receipt = publisher.observeLegacyMutation(transition,read) { actual = value }
            return publisher.finishInit(transition,receipt,value,true,read)
        }

        fun login(value: ConsentLegacyIdentity, kind: ConsentAuthTransitionKind = ConsentAuthTransitionKind.LOGIN) =
            publisher.begin(kind,read).let { transition ->
                val receipt = publisher.observeLegacyMutation(transition,read) { actual = value }
                assertTrue(publisher.finishServer(transition,receipt,value,read))
                publisher.abandon(transition)
                requireNotNull(publisher.current(read))
            }
    }
}
