package com.example.mpfor200.agent.consent

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class ConsentAuthEpochPublisherTest {
    private val empty = ConsentLegacyIdentity(0,"",false)
    private val first = ConsentLegacyIdentity(7,"synthetic-token-a",true)
    private val second = ConsentLegacyIdentity(9,"synthetic-token-b",true)

    /** Pure synthetic fixture: no Android prefs, account, login, transport or network. */
    private inner class Fixture(initialEpoch: Long = 0, initial: ConsentLegacyIdentity = ConsentLegacyIdentity(0,"",false),
        initialNoticeSequence: Long = 0L) {
        val publisher = ConsentAuthEpochPublisher(initialEpoch,initialNoticeSequence)
        var actual = initial
        val read: () -> ConsentLegacyIdentity = { actual }
        fun begin(kind: ConsentAuthTransitionKind) = publisher.begin(kind,read)
        fun write(origin: ConsentAuthTransition?, value: ConsentLegacyIdentity): ConsentAuthMutationReceipt? =
            publisher.observeLegacyMutation(origin,read) { actual = value }
        fun current() = publisher.current(read)
        fun login(value: ConsentLegacyIdentity, kind: ConsentAuthTransitionKind = ConsentAuthTransitionKind.LOGIN):
            ConsentAuthSnapshot {
            val t=begin(kind)
            val receipt=write(t,value)
            assertTrue(publisher.finishServer(t,receipt,value,read))
            return requireNotNull(current())
        }
        fun restore(value: ConsentLegacyIdentity, consistent: Boolean = true): ConsentRestoreOutcome {
            val t=begin(ConsentAuthTransitionKind.INIT)
            val receipt=write(t,value)
            return publisher.finishInit(t,receipt,value,consistent,read)
        }
        fun capture(requestToken: String) = publisher.captureRestoreProfile(requestToken,read)
        fun profile(anchor: ConsentRestoreProfileAnchor?, token: String, owner: Long): Boolean {
            // Same pure sequence as existing userId write: never manufacture a token.
            publisher.observeLegacyMutation(null,read) { actual=actual.copy(ownerId=owner) }
            return publisher.finishRestoreProfile(anchor,token,owner,read)
        }
        fun bind(snapshot: ConsentAuthSnapshot) = publisher.bindInvalidation(snapshot,read)
    }

    @Test fun coldCompletePrefsIsNotProofUntilTheExactExistingProfileResponse() {
        val f=Fixture()
        assertEquals(ConsentRestoreOutcome.PENDING_PROFILE,f.restore(first))
        assertEquals(first,f.actual) // existing ordinary restore remains intact
        assertNull(f.current())
        assertNull(f.capture("unrelated-token"))
        val anchor=requireNotNull(f.capture(first.token)) // existing already initiated profile call only
        assertNull(f.current())
        assertTrue(f.profile(anchor,first.token,first.ownerId))
        val proof=requireNotNull(f.current())
        assertEquals(first.ownerId,proof.ownerId)
        assertEquals("Bearer "+first.token,proof.explicitHeader())
        assertEquals(RemoteConsentPayload.digestText(first.token),proof.fingerprint)
        assertSame(proof,f.current())
        val lease=requireNotNull(f.bind(proof))
        assertFalse(lease.isRevoked())
        assertSame(lease,f.bind(proof))
        assertFalse(f.profile(anchor,first.token,first.ownerId))
        assertSame(proof,f.current()) // duplicate existing reply cannot replace proof
        assertFalse(lease.isRevoked())
    }

    @Test fun emptyInvalidInconsistentRestoreCannotCreatePendingAuthority() {
        val variants=listOf(empty, first.copy(ownerId=0),first.copy(token=""),
            first.copy(token="bad token"),first.copy(loggedIn=false))
        for (value in variants) {
            val f=Fixture()
            assertEquals(ConsentRestoreOutcome.UNAVAILABLE,f.restore(value))
            assertEquals(value,f.actual)
            assertNull(f.current())
            assertNull(f.capture(value.token))
        }
        val f=Fixture()
        assertEquals(ConsentRestoreOutcome.UNAVAILABLE,f.restore(first,consistent=false))
        assertNull(f.current())
        assertNull(f.capture(first.token))
        // A normal profile with no restore anchor is still allowed to write its legacy value.
        assertFalse(f.profile(null,first.token,first.ownerId))
        assertEquals(first,f.actual)
        assertNull(f.current())
    }

    @Test fun aNewServerTransitionUsesExactResponseAndSameTokenReloginReplacesEpochAndLease() {
        val f=Fixture()
        val old=f.login(first)
        val lease=requireNotNull(f.bind(old))
        val r=f.begin(ConsentAuthTransitionKind.LOGIN)
        assertTrue(lease.isRevoked())
        assertNull(f.current()) // before legacy fields or requests change
        assertEquals(first,f.actual)
        assertNull(f.bind(old))
        val receipt=f.write(r,first)
        assertTrue(f.publisher.finishServer(r,receipt,first,f.read))
        val new=requireNotNull(f.current())
        assertNotSame(old,new)
        assertTrue(new.authEpoch>old.authEpoch)
        assertEquals(old.fingerprint,new.fingerprint)
        assertFalse(f.publisher.finishServer(r,receipt,first,f.read))
        assertSame(new,f.current())
        assertFalse(requireNotNull(f.bind(new)).isRevoked())

        val failed=f.begin(ConsentAuthTransitionKind.REGISTER)
        assertNull(f.current())
        f.publisher.abandon(failed)
        assertEquals(first,f.actual) // ordinary failure did not logout
        assertNull(f.current())
        val registered=f.login(second,ConsentAuthTransitionKind.REGISTER)
        assertEquals(second.ownerId,registered.ownerId)
    }

    @Test fun actualTupleMustMatchTheServerResponseNotTheMixedLegacyFields() {
        val f=Fixture()
        val t=f.begin(ConsentAuthTransitionKind.LOGIN)
        val receipt=f.write(t,second)
        assertFalse(f.publisher.finishServer(t,receipt,first,f.read))
        assertEquals(second,f.actual)
        assertNull(f.current())
        assertFalse(f.publisher.finishServer(t,receipt,second,f.read)) // no recovery by guessing
    }

    @Test fun repeatedInitCanReuseOnlyVerifiedSameProcessIdentityAtANewEpoch() {
        val f=Fixture()
        val verified=f.login(first)
        val previousLease=requireNotNull(f.bind(verified))
        val t=f.begin(ConsentAuthTransitionKind.INIT)
        assertTrue(previousLease.isRevoked())
        assertNull(f.current())
        val receipt=f.write(t,first)
        assertEquals(ConsentRestoreOutcome.REUSED_VERIFIED,
            f.publisher.finishInit(t,receipt,first,true,f.read))
        val reused=requireNotNull(f.current())
        assertTrue(reused.authEpoch>verified.authEpoch)
        assertNotSame(verified,reused)
        assertEquals(verified.fingerprint,reused.fingerprint)
        assertNull(f.capture(first.token))
        assertEquals(ConsentRestoreOutcome.IGNORED,f.publisher.finishInit(t,receipt,first,true,f.read))
        val newLease=requireNotNull(f.bind(reused))
        assertFalse(newLease.isRevoked())
        assertTrue(previousLease.isRevoked())
        // Delayed old lookup cannot affect the new current lease/authority.
        assertNull(f.bind(verified))
        assertSame(reused,f.current())
    }

    @Test fun concurrentSameValueLegacyObservationDuringInitDisablesReuseButNotPendingRestore() {
        val f=Fixture()
        f.login(first)
        val t=f.begin(ConsentAuthTransitionKind.INIT)
        f.write(null,first) // unrelated old profile wrote same identity; no reuse fence
        val receipt=f.write(t,first)
        assertEquals(ConsentRestoreOutcome.PENDING_PROFILE,f.publisher.finishInit(t,receipt,first,true,f.read))
        assertNull(f.current())
        val anchor=requireNotNull(f.capture(first.token))
        assertTrue(f.profile(anchor,first.token,first.ownerId))
        assertNotNull(f.current())
    }

    @Test fun initIntermediateChangeAndBackCannotReuseThePriorProofEvenWhenFinalTupleMatches() {
        val f=Fixture()
        val old=f.login(first)
        val lease=requireNotNull(f.bind(old))
        val t=f.begin(ConsentAuthTransitionKind.INIT)
        f.write(t,second)
        val receipt=f.write(t,first)
        assertEquals(ConsentRestoreOutcome.PENDING_PROFILE,f.publisher.finishInit(t,receipt,first,true,f.read))
        assertTrue(lease.isRevoked())
        assertNull(f.current())
        assertNotNull(f.capture(first.token))
    }

    @Test fun currentRestoreAnchorIsInvalidatedByNewTransitionEvenWithEqualToken() {
        val f=Fixture()
        assertEquals(ConsentRestoreOutcome.PENDING_PROFILE,f.restore(first))
        val old=requireNotNull(f.capture(first.token))
        assertEquals(ConsentRestoreOutcome.PENDING_PROFILE,f.restore(first))
        val fresh=requireNotNull(f.capture(first.token))
        assertNotSame(old,fresh)
        assertFalse(f.profile(old,first.token,first.ownerId))
        assertNull(f.current())
        assertSame(fresh,f.capture(first.token))
        assertTrue(f.profile(fresh,first.token,first.ownerId))
        assertNotNull(f.current())
    }

    @Test fun restoreMismatchedProfileAndAbaDoNotPublishOrRestoreARevokedCandidate() {
        val f=Fixture()
        f.restore(first)
        val anchor=requireNotNull(f.capture(first.token))
        assertFalse(f.profile(anchor,first.token,second.ownerId))
        assertNull(f.current())
        assertEquals(second.ownerId,f.actual.ownerId) // old ordinary assignment untouched
        f.write(null,first)
        assertFalse(f.profile(anchor,first.token,first.ownerId))
        assertNull(f.capture(first.token))
        assertNull(f.current())

        val v=Fixture()
        v.restore(first)
        val prior=requireNotNull(v.capture(first.token))
        v.write(null,first.copy(ownerId=0))
        v.write(null,first)
        assertFalse(v.profile(prior,first.token,first.ownerId))
        assertNull(v.current())
    }

    @Test fun staleIdenticalLoginOrProfileKeepsNewPublishedIdentityButConflictClearsIt() {
        val f=Fixture()
        val obsolete=f.begin(ConsentAuthTransitionKind.LOGIN)
        val fresh=f.login(second)
        val freshLease=requireNotNull(f.bind(fresh))
        val sameReceipt=f.write(obsolete,second)
        assertFalse(f.publisher.finishServer(obsolete,sameReceipt,second,f.read))
        assertSame(fresh,f.current())
        assertFalse(freshLease.isRevoked())
        assertFalse(f.profile(null,first.token,second.ownerId))
        assertSame(fresh,f.current())
        assertFalse(freshLease.isRevoked())
        val different=f.write(obsolete,first) // legacy still writes, no stale authority
        assertFalse(f.publisher.finishServer(obsolete,different,first,f.read))
        assertEquals(first,f.actual)
        assertTrue(freshLease.isRevoked())
        assertNull(f.current())
    }

    @Test fun staleInitFinishCannotReplaceANewerVerifiedLogin() {
        val f=Fixture()
        val initial=f.login(first)
        val init=f.begin(ConsentAuthTransitionKind.INIT)
        val receipt=f.write(init,first)
        val verified=f.login(second,ConsentAuthTransitionKind.REGISTER)
        val lease=requireNotNull(f.bind(verified))
        assertEquals(ConsentRestoreOutcome.IGNORED,f.publisher.finishInit(init,receipt,first,true,f.read))
        assertSame(verified,f.current())
        assertFalse(lease.isRevoked())
        assertNull(f.bind(initial))
    }

    @Test fun logoutClearsBeforeLegacyWriteAndLateRestoreResponseCannotPublish() {
        val f=Fixture()
        f.restore(first)
        val priorAnchor=requireNotNull(f.capture(first.token))
        val current=f.login(first)
        val lease=requireNotNull(f.bind(current))
        val t=f.begin(ConsentAuthTransitionKind.LOGOUT)
        assertTrue(lease.isRevoked())
        assertNull(f.current())
        assertEquals(first,f.actual)
        f.write(t,empty)
        f.publisher.abandon(t)
        assertFalse(f.profile(priorAnchor,first.token,first.ownerId))
        assertFalse(f.actual.loggedIn)
        assertNull(f.current())
    }

    @Test fun publicSetterMismatchDetectedByFreshAuthorityReadAndOldLeaseNeverResurrects() {
        val f=Fixture()
        val prior=f.login(first)
        val lease=requireNotNull(f.bind(prior))
        f.actual=second // simulate a direct legacy setter, outside sidecar wrapper
        assertNull(f.current())
        assertTrue(lease.isRevoked())
        f.actual=first
        assertNull(f.current())
        assertNull(f.bind(prior))
        assertTrue(lease.isRevoked())
    }

    @Test fun oneUseReceiptRejectsObsoleteForgedOrChangedAfterAssignment() {
        val f=Fixture()
        val t=f.begin(ConsentAuthTransitionKind.LOGIN)
        val firstReceipt=f.write(t,first)
        val latest=f.write(t,first)
        assertNotSame(firstReceipt,latest)
        assertFalse(f.publisher.finishServer(t,firstReceipt,first,f.read))
        assertFalse(f.publisher.finishServer(t,latest,first,f.read))
        assertNull(f.current())

        val g=Fixture()
        val s=g.begin(ConsentAuthTransitionKind.REGISTER)
        g.write(s,second)
        assertFalse(g.publisher.finishServer(s,ConsentAuthMutationReceipt(),second,g.read))
        assertNull(g.current())

        val v=Fixture()
        val u=v.begin(ConsentAuthTransitionKind.LOGIN)
        val receipt=v.write(u,first)
        v.write(null,second)
        v.write(null,first)
        assertFalse(v.publisher.finishServer(u,receipt,first,v.read))
        assertNull(v.current())
    }


    @Test fun conflictingOldOrdinaryResponseBeforeLatestIdentityWriteDoesNotSwallowNewSuccess() {
        val f=Fixture()
        val stale=f.begin(ConsentAuthTransitionKind.LOGIN)
        val latest=f.begin(ConsentAuthTransitionKind.REGISTER)
        val oldReceipt=f.write(stale,first)
        assertNull(f.current())
        assertFalse(f.publisher.finishServer(stale,oldReceipt,first,f.read))
        val newReceipt=f.write(latest,second)
        assertTrue(f.publisher.finishServer(latest,newReceipt,second,f.read))
        assertEquals(second.ownerId,requireNotNull(f.current()).ownerId)
    }

    @Test fun writeFailurePropagatesOriginalErrorAndFaultedTransitionCannotPublish() {
        val f=Fixture()
        val old=f.login(first)
        val lease=requireNotNull(f.bind(old))
        val t=f.begin(ConsentAuthTransitionKind.LOGIN)
        val original=IllegalStateException("synthetic legacy assignment failure")
        var count=0
        try {
            f.publisher.observeLegacyMutation(t,f.read) {
                count++
                f.actual=first.copy(token=second.token) // simulated partial write
                throw original
            }
            fail("legacy exception lost")
        } catch (failure: IllegalStateException) {
            assertSame(original,failure)
        }
        assertEquals(1,count)
        assertTrue(lease.isRevoked())
        assertNull(f.current())
        val receipt=f.write(t,second)
        assertFalse(f.publisher.finishServer(t,receipt,second,f.read))
        assertNull(f.current())
        assertNotNull(f.login(second))
    }

    @Test fun failedActualReadFailsClosedAndDoesNotRecoverWithTheOldSnapshotOrTransition() {
        val f=Fixture()
        val old=f.login(first)
        val lease=requireNotNull(f.bind(old))
        assertNull(f.publisher.current { throw IllegalStateException("synthetic unavailable read") })
        assertTrue(lease.isRevoked())
        assertNull(f.current())
        val t=f.publisher.begin(ConsentAuthTransitionKind.LOGIN) { throw IllegalStateException("read unavailable") }
        val receipt=f.write(t,second)
        assertFalse(f.publisher.finishServer(t,receipt,second,f.read))
        assertNull(f.current())
    }

    @Test fun mutationBlocksConcurrentReadsAndReentrantReadCannotExposeHalfIdentity() {
        val f=Fixture()
        val old=f.login(first)
        val lease=requireNotNull(f.bind(old))
        val half=CountDownLatch(1)
        val readerAttempt=CountDownLatch(1)
        val release=CountDownLatch(1)
        val executor=Executors.newFixedThreadPool(2)
        try {
            val writer=executor.submit(Callable {
                // Simulate a legacy account write currently underway; actual production
                // code only wraps short non-IO identity assignments.
                f.publisher.observeLegacyMutation(null,f.read) {
                    f.actual=first.copy(token=second.token)
                    assertNull(f.current()) // same-thread reentry: must not expose old authority
                    half.countDown()
                    assertTrue(release.await(3,TimeUnit.SECONDS))
                    f.actual=second
                }
            })
            assertTrue(half.await(3,TimeUnit.SECONDS))
            val reader=executor.submit(Callable {
                readerAttempt.countDown()
                f.current()
            })
            assertTrue(readerAttempt.await(3,TimeUnit.SECONDS))
            assertFalse(reader.isDone)
            release.countDown()
            writer.get(3,TimeUnit.SECONDS)
            assertNull(reader.get(3,TimeUnit.SECONDS))
            assertTrue(lease.isRevoked())
            assertNull(f.current())
            assertEquals(second,f.actual)
        } finally {
            release.countDown()
            executor.shutdownNow()
        }
    }

    @Test fun pendingRestoreFailedOrUninitiatedProfileNeverCreatesAuthority() {
        val f=Fixture()
        assertEquals(ConsentRestoreOutcome.PENDING_PROFILE,f.restore(first))
        val captured=requireNotNull(f.capture(first.token))
        // A captured anchor is not a completed request/result.
        assertNull(f.current())
        // An unrelated normal callback may write the same legacy owner but not prove it.
        assertFalse(f.profile(null,first.token,first.ownerId))
        assertNull(f.current())
        assertSame(captured,f.capture(first.token))
        assertFalse(f.publisher.finishRestoreProfile(captured,second.token,first.ownerId,f.read))
        assertNull(f.current())
        assertNull(f.capture(first.token))
    }

    @Test fun epochExhaustionCannotWrapOrResurrectAnAuthorityLease() {
        val f=Fixture(Long.MAX_VALUE-1)
        val max=f.login(first)
        assertEquals(Long.MAX_VALUE,max.authEpoch)
        val lease=requireNotNull(f.bind(max))
        var terminalNotice: ConsentAuthUiNotice? = null
        repeat(2) {
            val next=f.begin(ConsentAuthTransitionKind.LOGIN)
            val notice=f.publisher.noticeNow()
            assertTrue(notice.terminal)
            assertFalse(notice.available)
            assertSame(notice,f.publisher.notices.value)
            if (terminalNotice == null) terminalNotice=notice else assertSame(terminalNotice,notice)
            val receipt=f.write(next,first)
            assertEquals(0L,next.epoch)
            assertFalse(f.publisher.finishServer(next,receipt,first,f.read))
            assertNull(f.current())
            assertTrue(lease.isRevoked())
        }
    }

    @Test fun pureEpochLeaseLetsTheFutureOwnerRevokeOnlyItsOldGateAndPreserveUncertainty() {
        for (started in listOf(false,true)) {
            val f=Fixture()
            val auth=f.login(first)
            val oldLease=requireNotNull(f.bind(auth))
            val scope=RemoteConsentScope(auth.ownerId,"synthetic_session",auth.authEpoch,auth.fingerprint,
                "synthetic_source",1,true,true)
            val action=RemoteConsentAction.TextOnlySelected(requireNotNull(
                RemoteConsentPayload.approvedTextDigest("synthetic text",RemoteConsentPhase.TEXT_ONLY)))
            val gate=RemoteImageConsentGate(RemoteImageUrlPolicy("https://synthetic.example.test"))
            val pending=requireNotNull(gate.propose(scope,action))
            val grant=requireNotNull(gate.approve(pending,scope,action))
            val ticket=requireNotNull(gate.claim(grant,RemoteConsentPhase.TEXT_ONLY,scope,action))
            if (started) assertTrue(gate.beginDispatch(ticket,scope,action))
            val transition=f.begin(ConsentAuthTransitionKind.LOGIN)
            assertTrue(oldLease.isRevoked())
            assertNull(f.current())
            val receipt=f.write(transition,first)
            assertTrue(f.publisher.finishServer(transition,receipt,first,f.read))
            val next=requireNotNull(f.current())
            val nextLease=requireNotNull(f.bind(next))
            assertNotSame(oldLease,nextLease)
            assertFalse(nextLease.isRevoked())
            // This is a fake old-gate owner only. The publisher never calls the gate,
            // and production UI must not invalidate a new epoch's gate with this lease.
            val ended=if (oldLease.isRevoked()) gate.invalidate() else error("lease not revoked")
            assertEquals(RemoteConsentState.REVOKED,ended.state)
            assertEquals(started,ended.mayHaveDispatched)
            assertFalse(gate.beginDispatch(ticket,scope,action))
            assertEquals(RemoteConsentSettlement.Ignored,gate.settleText(ticket,scope,action))
            assertSame(next,f.current())
            assertFalse(nextLease.isRevoked())
        }
    }

    @Test fun opaqueNoticeAndFlowGettersArePureMemoryAndDoNotExposeTuple() {
        val p=ConsentAuthEpochPublisher()
        var reads=0
        val initial=p.noticeNow()
        assertSame(initial,p.notices.value)
        assertFalse(initial.available)
        assertFalse(initial.terminal)
        val t=p.begin(ConsentAuthTransitionKind.LOGIN) { reads++; first }
        val began=p.noticeNow()
        assertNotSame(initial,began)
        val receipt=p.observeLegacyMutation(t,{ reads++; first }) { /* same synthetic tuple */ }
        assertTrue(p.finishServer(t,receipt,first) { reads++; first })
        val ready=p.noticeNow()
        assertTrue(ready.available)
        assertFalse(ready.terminal)
        assertSame(ready,p.notices.value)
        val after=reads
        repeat(25) {
            assertSame(ready,p.noticeNow())
            assertSame(ready,p.notices.value)
        }
        assertEquals(after,reads)
        assertFalse(ready.toString().contains(first.token))
        assertFalse(ready.toString().contains("owner"))
    }

    @Test fun everyTrueGuestBeginIsFreshButAbandonAndStableReadsDoNotChurn() {
        val f=Fixture()
        val initial=f.publisher.noticeNow()
        val a=f.begin(ConsentAuthTransitionKind.LOGOUT)
        val one=f.publisher.noticeNow()
        assertNotSame(initial,one)
        assertEquals(initial.sequence+1,one.sequence)
        assertFalse(one.available)
        assertSame(one,f.publisher.notices.value)
        f.publisher.abandon(a)
        repeat(3) { assertNull(f.current()) }
        assertSame(one,f.publisher.noticeNow())
        val b=f.begin(ConsentAuthTransitionKind.LOGOUT)
        val two=f.publisher.noticeNow()
        assertEquals(one.sequence+1,two.sequence)
        assertNotSame(one,two)
        f.publisher.abandon(a) // stale must not overwrite or notify
        assertSame(two,f.publisher.noticeNow())
        f.publisher.abandon(b)
        assertSame(two,f.publisher.notices.value)
    }

    @Test fun coldRestoreRemainsUnavailableUntilMatchingProfilePublishesNewNotice() {
        val f=Fixture()
        assertEquals(ConsentRestoreOutcome.PENDING_PROFILE,f.restore(first))
        val pending=f.publisher.noticeNow()
        assertFalse(pending.available)
        assertFalse(pending.terminal)
        val anchor=requireNotNull(f.capture(first.token))
        assertSame(pending,f.publisher.noticeNow())
        assertNull(f.current())
        assertTrue(f.profile(anchor,first.token,first.ownerId))
        val ready=f.publisher.noticeNow()
        assertNotSame(pending,ready)
        assertTrue(ready.available)
        assertTrue(ready.sequence>pending.sequence)
        assertSame(ready,f.publisher.notices.value)
        assertNotNull(f.current())
    }

    @Test fun sameTokenReloginImmediatelyInvalidatesOldUiNoticeAndPublishesFreshRef() {
        val f=Fixture()
        val before=f.login(first)
        val lease=requireNotNull(f.bind(before))
        val ready=f.publisher.noticeNow()
        assertTrue(ready.available)
        val transition=f.begin(ConsentAuthTransitionKind.LOGIN)
        val invalidated=f.publisher.noticeNow()
        assertTrue(lease.isRevoked())
        assertFalse(invalidated.available)
        assertSame(invalidated,f.publisher.notices.value)
        assertNotSame(ready,invalidated)
        assertEquals(first,f.actual)
        val receipt=f.write(transition,first)
        assertSame(invalidated,f.publisher.noticeNow()) // same-value assignment is not a conflict
        assertTrue(f.publisher.finishServer(transition,receipt,first,f.read))
        val next=f.publisher.noticeNow()
        assertTrue(next.available)
        assertNotSame(ready,next)
        assertNotSame(invalidated,next)
        assertTrue(next.sequence>invalidated.sequence)
        assertSame(next,f.publisher.notices.value)
        assertNotSame(before,f.current())
    }

    @Test fun stableIdentityReadsAndStaleSameValueOperationsKeepExactAvailableNotice() {
        val f=Fixture()
        val stale=f.begin(ConsentAuthTransitionKind.LOGIN)
        assertTrue(f.publisher.finishServer(stale,f.write(stale,first),first,f.read))
        val proof=f.login(first)
        val lease=requireNotNull(f.bind(proof))
        val notice=f.publisher.noticeNow()
        repeat(8) {
            assertSame(proof,f.current())
            assertSame(lease,f.bind(proof))
            assertSame(notice,f.publisher.noticeNow())
            assertSame(notice,f.publisher.notices.value)
        }
        f.write(stale,first)
        f.publisher.abandon(stale)
        assertFalse(f.profile(null,first.token,first.ownerId))
        assertSame(notice,f.publisher.noticeNow())
        assertSame(notice,f.publisher.notices.value)
        assertFalse(lease.isRevoked())
        assertSame(proof,f.current())
    }

    @Test fun freshActualMismatchAndObservedAbaNotifyButMemoryGetterDoesNotProveIdentity() {
        val f=Fixture()
        val proof=f.login(first)
        val lease=requireNotNull(f.bind(proof))
        val firstNotice=f.publisher.noticeNow()
        f.actual=second // fake external legacy setter; notice getter deliberately does not read it
        assertSame(firstNotice,f.publisher.noticeNow())
        assertSame(firstNotice,f.publisher.notices.value)
        assertNull(f.current())
        val conflict=f.publisher.noticeNow()
        assertTrue(lease.isRevoked())
        assertFalse(conflict.available)
        assertTrue(conflict.sequence>firstNotice.sequence)
        assertSame(conflict,f.publisher.notices.value)
        assertNull(f.current())
        assertSame(conflict,f.publisher.noticeNow())
        f.actual=first
        assertNull(f.current())
        val aba=f.publisher.noticeNow()
        assertTrue(aba.sequence>conflict.sequence)
        assertFalse(aba.available)
        assertSame(aba,f.publisher.notices.value)
        assertTrue(lease.isRevoked())
    }

    @Test fun repeatedObservationFaultsDoNotChurnAnUnavailableNotice() {
        val f=Fixture()
        val old=f.login(first)
        val lease=requireNotNull(f.bind(old))
        val before=f.publisher.noticeNow()
        assertNull(f.publisher.current { error("synthetic fault") })
        val fault=f.publisher.noticeNow()
        assertTrue(lease.isRevoked())
        assertFalse(fault.available)
        assertTrue(fault.sequence>before.sequence)
        repeat(4) {
            assertNull(f.publisher.current { error("synthetic fault") })
            assertSame(fault,f.publisher.noticeNow())
            assertSame(fault,f.publisher.notices.value)
        }
        assertNull(f.current()) // a healthy observation alone does not republish
        assertSame(fault,f.publisher.noticeNow())
        assertNull(f.publisher.current { error("new synthetic fault episode") })
        assertTrue(f.publisher.noticeNow().sequence>fault.sequence)
        assertFalse(f.publisher.noticeNow().available)
    }

    @Test fun partialOrdinaryWriteStillPropagatesOriginalExceptionAndFailsClosed() {
        val f=Fixture()
        val old=f.login(first)
        val lease=requireNotNull(f.bind(old))
        val before=f.publisher.noticeNow()
        val original=IllegalStateException("synthetic partial write")
        var writes=0
        try {
            f.publisher.observeLegacyMutation(null,f.read) {
                writes++
                f.actual=first.copy(token=second.token)
                throw original
            }
            fail("Legacy exception must propagate")
        } catch (actual: IllegalStateException) { assertSame(original,actual) }
        assertEquals(1,writes)
        assertEquals(first.copy(token=second.token),f.actual)
        assertTrue(lease.isRevoked())
        assertNull(f.current())
        val failed=f.publisher.noticeNow()
        assertFalse(failed.available)
        assertTrue(failed.sequence>before.sequence)
        assertSame(failed,f.publisher.notices.value)
    }

    @Test fun reentrantPublisherCallUpdatesLatestButCannotFlushFlowUnderOuterMutationLock() {
        val f=Fixture()
        val proof=f.login(first)
        val lease=requireNotNull(f.bind(proof))
        val old=f.publisher.noticeNow()
        assertSame(old,f.publisher.notices.value)
        f.publisher.observeLegacyMutation(null,f.read) {
            val t=f.begin(ConsentAuthTransitionKind.LOGIN) // nested same-thread publisher lock
            assertTrue(lease.isRevoked())
            val latest=f.publisher.noticeNow()
            assertNotSame(old,latest)
            assertFalse(latest.available)
            assertSame(old,f.publisher.notices.value) // inner finally must NOT flush
            assertNull(f.current())
            assertSame(old,f.publisher.notices.value) // nested read must not flush either
            f.publisher.abandon(t)
            assertSame(old,f.publisher.notices.value)
        }
        val final=f.publisher.noticeNow()
        assertNotSame(old,final)
        assertSame(final,f.publisher.notices.value)
        assertFalse(final.available)
    }

    @Test fun monotonicRelayRejectsOldEqualAndAnyOfferAfterTerminal() {
        val initial=ConsentAuthUiNotice(0,false,false)
        val relay=ConsentAuthNoticeRelay(initial)
        val newest=ConsentAuthUiNotice(5,true,false)
        relay.offer(newest)
        relay.offer(ConsentAuthUiNotice(2,false,false))
        relay.offer(ConsentAuthUiNotice(5,false,false))
        assertSame(newest,relay.notices.value)
        val terminal=ConsentAuthUiNotice(6,false,true)
        relay.offer(terminal)
        relay.offer(ConsentAuthUiNotice(7,true,false))
        assertSame(terminal,relay.notices.value)
    }

    @Test fun delayedConcurrentOlderRelayCannotReplaceNewerReference() {
        val relay=ConsentAuthNoticeRelay(ConsentAuthUiNotice(0,false,false))
        val older=ConsentAuthUiNotice(1,false,false)
        val newer=ConsentAuthUiNotice(2,true,false)
        val entered=CountDownLatch(1)
        val release=CountDownLatch(1)
        val executor=Executors.newSingleThreadExecutor()
        try {
            val old=executor.submit(Callable {
                entered.countDown()
                assertTrue(release.await(3,TimeUnit.SECONDS))
                relay.offer(older)
            })
            assertTrue(entered.await(3,TimeUnit.SECONDS))
            relay.offer(newer)
            release.countDown()
            old.get(3,TimeUnit.SECONDS)
            assertSame(newer,relay.notices.value)
        } finally {
            release.countDown()
            executor.shutdownNow()
        }
    }

    @Test fun parallelTrueBeginsConvergeToLatestMonotonicNoticeWithoutPublishingAuthority() {
        val f=Fixture(initial=first)
        val start=CountDownLatch(1)
        val executor=Executors.newFixedThreadPool(4)
        try {
            val count=64
            val futures=(1..count).map {
                executor.submit(Callable {
                    assertTrue(start.await(3,TimeUnit.SECONDS))
                    f.begin(ConsentAuthTransitionKind.LOGOUT)
                })
            }
            start.countDown()
            futures.forEach { it.get(5,TimeUnit.SECONDS) }
            val latest=f.publisher.noticeNow()
            assertEquals(count.toLong(),latest.sequence)
            assertFalse(latest.available)
            assertSame(latest,f.publisher.notices.value)
            assertNull(f.current())
        } finally {
            start.countDown()
            executor.shutdownNow()
        }
    }

    @Test fun unconfinedSyntheticCollectorCanReadAuthorityThroughAnotherThreadWithoutLock() = runBlocking {
        val f=Fixture()
        val executor=Executors.newSingleThreadExecutor()
        val seenAvailable=CompletableDeferred<Unit>()
        val job=launch(Dispatchers.Unconfined,start=CoroutineStart.UNDISPATCHED) {
            f.publisher.notices.collect { notice ->
                if (notice.sequence>0) {
                    // If flow is offered while the emitting thread holds the publisher
                    // lock, this independent reader cannot finish while we wait here.
                    executor.submit(Callable { f.current() }).get(3,TimeUnit.SECONDS)
                    if (notice.available) seenAvailable.complete(Unit)
                }
            }
        }
        try {
            f.login(first)
            withTimeout(3000) { seenAvailable.await() }
            assertSame(f.publisher.noticeNow(),f.publisher.notices.value)
            assertTrue(f.publisher.noticeNow().available)
        } finally {
            job.cancelAndJoin()
            executor.shutdownNow()
        }
    }

    @Test fun noticeCapacityExhaustionAtBeginRevokesOldLeaseWithoutChangingLegacyWrite() {
        val f=Fixture(initial=first, initialNoticeSequence=Long.MAX_VALUE-3)
        val proof=f.login(first)
        val oldLease=requireNotNull(f.bind(proof))
        val ready=f.publisher.noticeNow()
        assertEquals(Long.MAX_VALUE-1,ready.sequence)
        assertTrue(ready.available)
        val t=f.begin(ConsentAuthTransitionKind.LOGIN)
        val terminal=f.publisher.noticeNow()
        assertEquals(Long.MAX_VALUE,terminal.sequence)
        assertTrue(terminal.terminal)
        assertFalse(terminal.available)
        assertTrue(oldLease.isRevoked())
        assertEquals(0L,t.epoch)
        var writes=0
        val receipt=f.publisher.observeLegacyMutation(t,f.read) {
            writes++
            f.actual=second
        }
        assertEquals(1,writes)
        assertEquals(second,f.actual)
        assertFalse(f.publisher.finishServer(t,receipt,second,f.read))
        assertNull(f.current())
        assertNull(f.bind(proof))
        repeat(2) {
            assertEquals(0L,f.begin(ConsentAuthTransitionKind.LOGIN).epoch)
            assertSame(terminal,f.publisher.noticeNow())
            assertSame(terminal,f.publisher.notices.value)
        }
    }

    @Test fun noticeCapacityExhaustionAtValidPublishFailsClosedButOrdinaryTuplePersists() {
        val f=Fixture(initial=first, initialNoticeSequence=Long.MAX_VALUE-2)
        val t=f.begin(ConsentAuthTransitionKind.LOGIN)
        assertEquals(Long.MAX_VALUE-1,f.publisher.noticeNow().sequence)
        val receipt=f.write(t,first)
        assertFalse(f.publisher.finishServer(t,receipt,first,f.read))
        val terminal=f.publisher.noticeNow()
        assertEquals(Long.MAX_VALUE,terminal.sequence)
        assertTrue(terminal.terminal)
        assertFalse(terminal.available)
        assertEquals(first,f.actual)
        assertNull(f.current())
        assertSame(terminal,f.publisher.notices.value)
    }

    @Test fun newPartialWriteFailureNotifiesEvenWhenReadFaultEpisodeWasAlreadyUnavailable() {
        val f=Fixture()
        assertNull(f.publisher.current { error("synthetic existing read fault") })
        val before=f.publisher.noticeNow()
        val original=IllegalStateException("synthetic distinct partial write")
        var writes=0
        try {
            f.publisher.observeLegacyMutation(null,{ error("same synthetic read fault") }) {
                writes++
                throw original
            }
            fail("Legacy error must escape")
        } catch (actual: IllegalStateException) { assertSame(original,actual) }
        assertEquals(1,writes)
        val after=f.publisher.noticeNow()
        assertTrue(after.sequence>before.sequence)
        assertFalse(after.available)
        assertSame(after,f.publisher.notices.value)
        assertNull(f.publisher.current { error("continued read fault") })
        assertSame(after,f.publisher.noticeNow())
    }

    @Test fun noticeCapacityExhaustionOnRealTupleConflictPreservesLegacyAssignment() {
        val f=Fixture(initialNoticeSequence=Long.MAX_VALUE-2)
        val t=f.begin(ConsentAuthTransitionKind.LOGIN)
        assertEquals(Long.MAX_VALUE-1,f.publisher.noticeNow().sequence)
        val receipt=f.write(t,first) // actual tuple changes at the last sequence
        assertEquals(first,f.actual)
        val terminal=f.publisher.noticeNow()
        assertEquals(Long.MAX_VALUE,terminal.sequence)
        assertTrue(terminal.terminal)
        assertFalse(terminal.available)
        assertFalse(f.publisher.finishServer(t,receipt,first,f.read))
        assertNull(f.current())
        assertSame(terminal,f.publisher.notices.value)
    }

    @Test fun alreadyTerminalNoticeCannotWrapOrIssueAnyFreshConsentAuthority() {
        val f=Fixture(initialNoticeSequence=Long.MAX_VALUE)
        val terminal=f.publisher.noticeNow()
        assertTrue(terminal.terminal)
        assertFalse(terminal.available)
        var reads=0
        assertNull(f.publisher.current { reads++; first })
        assertEquals(0,reads)
        val transition=f.begin(ConsentAuthTransitionKind.LOGIN)
        assertEquals(0L,transition.epoch)
        val receipt=f.write(transition,first)
        assertFalse(f.publisher.finishServer(transition,receipt,first,f.read))
        assertEquals(first,f.actual)
        assertNull(f.current())
        assertSame(terminal,f.publisher.noticeNow())
        assertSame(terminal,f.publisher.notices.value)
    }

}
