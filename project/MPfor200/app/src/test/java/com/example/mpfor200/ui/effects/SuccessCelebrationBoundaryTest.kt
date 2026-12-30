package com.example.mpfor200.ui.effects

import com.example.mpfor200.agent.consent.ConsentAuthUiNotice
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class SuccessCelebrationBoundaryTest {
    private var now = 100L
    private val registry = SuccessCelebrationBoundary { now }
    private val target = Any()
    private val sourceOwner = Any()
    private val scope = Any()
    private val edit = SuccessCelebrationKind.LOCAL_IMAGE_EDIT
    private val editFact = SuccessCelebrationFact.EDIT_OUTPUT_READBACK

    private fun prepare(kind: SuccessCelebrationKind = edit, owner: Any = target,
        initial: Any? = scope) =
        requireNotNull(registry.prepare(owner, initial, setOf(kind)))

    private fun source(ticket: SuccessCelebrationTicket, kind: SuccessCelebrationKind = edit,
        owner: Any = sourceOwner, initial: Any? = scope) =
        requireNotNull(registry.attachSource(ticket.nonce, owner, kind, initial))

    private fun readyEdit(): SuccessCelebrationTicket {
        val ticket = prepare()
        val s = source(ticket)
        assertTrue(registry.publishVerified(s, sourceOwner, editFact, scope, true))
        return ticket
    }

    @Test fun actualEditReadbackAndMountedResultGiveOnePulseAndOneDisplay() {
        val ticket = prepare()
        val attempt = source(ticket)
        assertNull(registry.claimMounted(ticket, target, scope, true, true))
        assertTrue(registry.publishVerified(attempt, sourceOwner, editFact, scope, true))
        val pulse = requireNotNull(registry.claimMounted(ticket, target, scope, true, true))
        assertEquals(edit, pulse.kind)
        assertTrue(pulse.consumeDisplay())
        assertFalse(pulse.consumeDisplay())
        assertNull(registry.claimMounted(ticket, target, scope, true, true))
        assertFalse(registry.publishVerified(attempt, sourceOwner, editFact, scope, true))
    }

    @Test fun verifiedAuthNeedsNewActualScopeAndExactMountedDestination() {
        for ((kind, fact) in listOf(
            SuccessCelebrationKind.LOGIN to SuccessCelebrationFact.AUTH_LOGIN_VERIFIED,
            SuccessCelebrationKind.REGISTRATION to SuccessCelebrationFact.AUTH_REGISTRATION_VERIFIED
        )) {
            val ticket = prepare(kind)
            val s = source(ticket, kind)
            val verifiedScope = Any()
            assertTrue(registry.publishVerified(s, sourceOwner, fact, verifiedScope, true))
            val pulse = requireNotNull(registry.claimMounted(ticket, target, verifiedScope, true, true))
            assertEquals(kind, pulse.kind)
            assertTrue(pulse.consumeDisplay())
        }
    }

    @Test fun successfulAlbumReadbackHasSeparateFactFromEditedOutput() {
        val kind = SuccessCelebrationKind.ALBUM_SAVE
        val ticket = prepare(kind)
        val s = source(ticket, kind)
        assertTrue(registry.publishVerified(s, sourceOwner,
            SuccessCelebrationFact.ALBUM_OUTPUT_READBACK, scope, true))
        assertEquals(kind, registry.claimMounted(ticket, target, scope, true, true)?.kind)
    }

    @Test fun authWithoutANewScopeCannotCelebrateRestoredOrAlreadyLoggedInState() {
        val kind = SuccessCelebrationKind.LOGIN
        val ticket = prepare(kind)
        val s = source(ticket, kind)
        assertFalse(registry.publishVerified(s, sourceOwner,
            SuccessCelebrationFact.AUTH_LOGIN_VERIFIED, scope, true))
        assertNull(registry.claimMounted(ticket, target, scope, true, true))
    }

    @Test fun membershipAllowsLoginOrRegistrationButNotUnrelatedTask() {
        val ticket = requireNotNull(registry.prepare(target, null, setOf(
            SuccessCelebrationKind.LOGIN, SuccessCelebrationKind.REGISTRATION)))
        assertNull(registry.attachSource(ticket.nonce, sourceOwner, edit, null))
        val s = source(ticket, SuccessCelebrationKind.REGISTRATION, initial = null)
        val newScope = Any()
        assertTrue(registry.publishVerified(s, sourceOwner, SuccessCelebrationFact.AUTH_REGISTRATION_VERIFIED, newScope, true))
        assertEquals(SuccessCelebrationKind.REGISTRATION,
            registry.claimMounted(ticket, target, newScope, true, true)?.kind)
    }

    @Test fun emptyMixedAndUnscopedNonAuthRequestsAreRejected() {
        assertNull(registry.prepare(target, scope, emptySet()))
        assertNull(registry.prepare(target, scope, setOf(edit, SuccessCelebrationKind.LOGIN)))
        assertNull(registry.prepare(target, null, setOf(edit)))
    }

    @Test fun wrongSuccessFactCannotMakeAnEditedResultAnAlbumSave() {
        val ticket = prepare()
        val s = source(ticket)
        assertFalse(registry.publishVerified(s, sourceOwner,
            SuccessCelebrationFact.ALBUM_OUTPUT_READBACK, scope, true))
        assertNull(registry.claimMounted(ticket, target, scope, true, true))
        assertFalse(registry.publishVerified(s, sourceOwner, editFact, scope, true))
    }

    @Test fun oldSourceScopeOrForeignNonceCannotAttach() {
        val ticket = prepare()
        assertNull(registry.attachSource("not-a-current-nonce", sourceOwner, edit, scope))
        assertNull(registry.attachSource(ticket.nonce, sourceOwner, edit, Any()))
        assertNotNull(source(ticket))
    }

    @Test fun sourceNoLongerForegroundCannotPublishDelayedSuccess() {
        val ticket = prepare()
        val s = source(ticket)
        assertFalse(registry.publishVerified(s, sourceOwner, editFact, scope, false))
        assertFalse(registry.publishVerified(s, sourceOwner, editFact, scope, true))
        assertNull(registry.claimMounted(ticket, target, scope, true, true))
    }

    @Test fun identityChangeDuringEditInvalidatesProof() {
        val ticket = prepare()
        val s = source(ticket)
        assertFalse(registry.publishVerified(s, sourceOwner, editFact, Any(), true))
        assertNull(registry.claimMounted(ticket, target, scope, true, true))
    }

    @Test fun failedSourceAndLateCallbackCannotBeReinterpretedAsNextRetry() {
        val ticket = prepare()
        val first = source(ticket)
        assertTrue(registry.releaseFailedSource(first, sourceOwner))
        assertNull(registry.claimMounted(ticket, target, scope, true, true))
        val retry = source(ticket)
        assertNotSame(first, retry)
        assertFalse(registry.publishVerified(first, sourceOwner, editFact, scope, true))
        assertTrue(registry.publishVerified(retry, sourceOwner, editFact, scope, true))
        assertNotNull(registry.claimMounted(ticket, target, scope, true, true))
    }

    @Test fun equalValueButDifferentTargetOrSourceReferencesCannotClaimOrPublish() {
        val boundTarget = String(charArrayOf('o', 'w', 'n'))
        val foreignTarget = String(charArrayOf('o', 'w', 'n'))
        val boundSource = String(charArrayOf('s', 'r', 'c'))
        val foreignSource = String(charArrayOf('s', 'r', 'c'))
        val ticket = prepare(owner = boundTarget)
        val attempt = source(ticket, owner = boundSource)
        assertEquals(boundTarget, foreignTarget)
        assertEquals(boundSource, foreignSource)
        assertNotSame(boundTarget, foreignTarget)
        assertNotSame(boundSource, foreignSource)
        assertFalse(registry.publishVerified(attempt, foreignSource, editFact, scope, true))
        assertTrue(registry.publishVerified(attempt, boundSource, editFact, scope, true))
        assertNull(registry.claimMounted(ticket, foreignTarget, scope, true, true))
        assertNotNull(registry.claimMounted(ticket, boundTarget, scope, true, true))
    }

    @Test fun backgroundOrUnmountedTargetDoesNotClaimYet() {
        val ticket = readyEdit()
        assertNull(registry.claimMounted(ticket, target, scope, false, true))
        assertNull(registry.claimMounted(ticket, target, scope, true, false))
        assertNotNull(registry.claimMounted(ticket, target, scope, true, true))
    }

    @Test fun mountedTargetAtNewIdentityConsumesAndDropsTheOldReceipt() {
        val ticket = readyEdit()
        assertNull(registry.claimMounted(ticket, target, Any(), true, true))
        assertNull(registry.claimMounted(ticket, target, scope, true, true))
    }

    @Test fun disablingCelebrationConsumesNoPulseAndDoesNotReplayOnEnable() {
        val ticket = readyEdit()
        assertNull(registry.claimMounted(ticket, target, scope, true, true, enabled = false))
        assertNull(registry.claimMounted(ticket, target, scope, true, true, enabled = true))
    }

    @Test fun sameTargetNewExplicitRequestReplacesItsOldChallenge() {
        val old = readyEdit()
        val next = prepare()
        assertNotEquals(old.nonce, next.nonce)
        assertNull(registry.claimMounted(old, target, scope, true, true))
        assertNull(registry.attachSource(old.nonce, sourceOwner, edit, scope))
        val s = source(next)
        assertTrue(registry.publishVerified(s, sourceOwner, editFact, scope, true))
        assertNotNull(registry.claimMounted(next, target, scope, true, true))
    }

    @Test fun cancelOnlyExactTargetAndTicketInvalidatesLateResult() {
        val ticket = prepare()
        val s = source(ticket)
        assertFalse(registry.cancel(ticket, Any()))
        assertTrue(registry.cancel(ticket, target))
        assertFalse(registry.publishVerified(s, sourceOwner, editFact, scope, true))
        assertNull(registry.claimMounted(ticket, target, scope, true, true))
    }

    @Test fun expiredPendingSourceAndReadyReturnCannotShowSuccess() {
        val pending = prepare()
        now += 20 * 60_000L + 1L
        assertNull(registry.attachSource(pending.nonce, sourceOwner, edit, scope))
        val ticket = readyEdit()
        now += 10_001L
        assertNull(registry.claimMounted(ticket, target, scope, true, true))
    }

    @Test fun abandonedPulseExpiresAndCannotBePlayedLater() {
        val ticket = readyEdit()
        val pulse = requireNotNull(registry.claimMounted(ticket, target, scope, true, true))
        now += 1_501L
        assertFalse(pulse.consumeDisplay())
        assertFalse(pulse.consumeDisplay())
    }

    @Test fun backwardsClockFailsClosedAndDoesNotReplayReadyResult() {
        val ticket = readyEdit()
        now = 99L
        assertNull(registry.claimMounted(ticket, target, scope, true, true))
        now = 120L
        assertNull(registry.claimMounted(ticket, target, scope, true, true))
    }

    @Test fun registryCapacityIsBoundedAndNeverEvictsOtherOwnersForNewRequest() {
        val owners = List(5) { Any() }
        val tickets = owners.take(4).map { prepare(owner = it) }
        assertNull(registry.prepare(owners[4], scope, setOf(edit)))
        assertTrue(registry.cancel(tickets[0], owners[0]))
        assertNotNull(registry.prepare(owners[4], scope, setOf(edit)))
    }

    @Test fun concurrentClaimAndDisplayEachHaveExactlyOneWinner() {
        val ticket = readyEdit()
        val executor = Executors.newFixedThreadPool(8)
        try {
            val start = CountDownLatch(1)
            val claims = List(8) {
                executor.submit<SuccessCelebrationPulse?> {
                    start.await()
                    registry.claimMounted(ticket, target, scope, true, true)
                }
            }
            start.countDown()
            val pulses = claims.mapNotNull { it.get(5L, TimeUnit.SECONDS) }
            assertEquals(1, pulses.size)
            val go = CountDownLatch(1)
            val shows = List(8) {
                executor.submit<Boolean> { go.await(); pulses.single().consumeDisplay() }
            }
            go.countDown()
            assertEquals(1, shows.count { it.get(5L, TimeUnit.SECONDS) })
        } finally {
            executor.shutdownNow()
        }
    }

    @Test fun exactFailedGuestAuthCanRebindOnlySameSourceToFreshCurrentNotice() {
        val guest = ConsentAuthUiNotice(1L, false, false)
        val ticket = requireNotNull(registry.prepare(target, guest,
            setOf(SuccessCelebrationKind.LOGIN, SuccessCelebrationKind.REGISTRATION)))
        val failed = requireNotNull(registry.attachSource(ticket.nonce, sourceOwner,
            SuccessCelebrationKind.LOGIN, guest))
        val nextGuest = ConsentAuthUiNotice(3L, false, false)
        assertTrue(registry.releaseFailedAuthSource(failed, sourceOwner, nextGuest,
            foreground = true, actualLoggedIn = false))
        assertNull(registry.attachSource(ticket.nonce, sourceOwner, SuccessCelebrationKind.LOGIN, guest))
        assertNull(registry.attachSource(ticket.nonce, Any(), SuccessCelebrationKind.REGISTRATION, nextGuest))
        val retry = requireNotNull(registry.attachSource(ticket.nonce, sourceOwner,
            SuccessCelebrationKind.REGISTRATION, nextGuest))
        assertNotSame(failed, retry)
        val verified = ConsentAuthUiNotice(5L, true, false)
        assertFalse(registry.publishVerified(failed, sourceOwner, SuccessCelebrationFact.AUTH_LOGIN_VERIFIED,
            verified, true))
        assertFalse(registry.releaseFailedAuthSource(failed, sourceOwner, nextGuest, true, false))
        assertTrue(registry.publishVerified(retry, sourceOwner, SuccessCelebrationFact.AUTH_REGISTRATION_VERIFIED,
            verified, true))
        assertNull(registry.claimMounted(ticket, Any(), verified, true, true))
        assertEquals(SuccessCelebrationKind.REGISTRATION,
            registry.claimMounted(ticket, target, verified, true, true)?.kind)
        assertNull(registry.claimMounted(ticket, target, verified, true, true))
    }

    @Test fun foreignOwnerCannotRebindOrPoisonActualFailedGuestAttempt() {
        val guest = ConsentAuthUiNotice(1L, false, false)
        val nextGuest = ConsentAuthUiNotice(3L, false, false)
        val ticket = requireNotNull(registry.prepare(target, guest, setOf(SuccessCelebrationKind.LOGIN)))
        val failed = requireNotNull(registry.attachSource(ticket.nonce, sourceOwner,
            SuccessCelebrationKind.LOGIN, guest))
        assertFalse(registry.releaseFailedAuthSource(failed, Any(), nextGuest, true, false))
        assertTrue(registry.releaseFailedAuthSource(failed, sourceOwner, nextGuest, true, false))
        assertNotNull(registry.attachSource(ticket.nonce, sourceOwner, SuccessCelebrationKind.LOGIN, nextGuest))
    }

    @Test fun authRetryRejectsLoggedInAvailableTerminalAndBackgroundClaims() {
        for ((notice, foreground, loggedIn) in listOf(
            Triple(ConsentAuthUiNotice(3L, false, false), true, true),
            Triple(ConsentAuthUiNotice(3L, true, false), true, false),
            Triple(ConsentAuthUiNotice(3L, false, true), true, false),
            Triple(ConsentAuthUiNotice(3L, false, false), false, false)
        )) {
            val guest = ConsentAuthUiNotice(1L, false, false)
            val ticket = requireNotNull(registry.prepare(target, guest, setOf(SuccessCelebrationKind.LOGIN)))
            val s = requireNotNull(registry.attachSource(ticket.nonce, sourceOwner, SuccessCelebrationKind.LOGIN, guest))
            assertFalse(registry.releaseFailedAuthSource(s, sourceOwner, notice, foreground, loggedIn))
            assertNull(registry.attachSource(ticket.nonce, sourceOwner, SuccessCelebrationKind.LOGIN, notice))
            assertNull(registry.claimMounted(ticket, target, notice, true, true))
        }
    }

    @Test fun genericCancellationOfAuthChallengeCannotBeRebound() {
        val guest = ConsentAuthUiNotice(1L, false, false)
        val ticket = requireNotNull(registry.prepare(target, guest, setOf(SuccessCelebrationKind.LOGIN)))
        val s = requireNotNull(registry.attachSource(ticket.nonce, sourceOwner, SuccessCelebrationKind.LOGIN, guest))
        assertTrue(registry.releaseFailedSource(s, sourceOwner))
        assertNull(registry.attachSource(ticket.nonce, sourceOwner, SuccessCelebrationKind.LOGIN, guest))
    }

    @Test fun nonAuthSourceCannotRebindUsingGuestRetryContract() {
        val ticket = prepare()
        val s = source(ticket)
        val guest = ConsentAuthUiNotice(3L, false, false)
        assertFalse(registry.releaseFailedAuthSource(s, sourceOwner, guest, true, false))
        assertTrue(registry.publishVerified(s, sourceOwner, editFact, scope, true))
        assertNotNull(registry.claimMounted(ticket, target, scope, true, true))
    }

    @Test fun coldReturnRequiresActualOkAndMatchingExpectedNonceNotGuestBackOrRestore() {
        val guest = ConsentAuthUiNotice(1L, false, false)
        val ticket = requireNotNull(registry.prepare(target, guest, setOf(SuccessCelebrationKind.LOGIN)))
        assertTrue(ColdAuthCelebrations.matchesReturn(ticket, true, ticket.nonce))
        assertFalse(ColdAuthCelebrations.matchesReturn(ticket, false, ticket.nonce))
        assertFalse(ColdAuthCelebrations.matchesReturn(ticket, true, null))
        assertFalse(ColdAuthCelebrations.matchesReturn(ticket, true, "some-other-launch"))
        assertFalse(ColdAuthCelebrations.matchesReturn(null, true, ticket.nonce))
        // The result nonce merely matches the route, not the proof; no receipt, no pulse.
        assertNull(registry.claimMounted(ticket, target, guest, true, true))
    }


    @Test fun retryCannotRebindAnOlderOrSameSequenceDifferentGuestNotice() {
        for (replacement in listOf(ConsentAuthUiNotice(1L, false, false), ConsentAuthUiNotice(2L, false, false))) {
            val guest = ConsentAuthUiNotice(2L, false, false)
            val ticket = requireNotNull(registry.prepare(target, guest, setOf(SuccessCelebrationKind.LOGIN)))
            val failed = requireNotNull(registry.attachSource(ticket.nonce, sourceOwner, SuccessCelebrationKind.LOGIN, guest))
            assertFalse(registry.releaseFailedAuthSource(failed, sourceOwner, replacement, true, false))
            assertNull(registry.attachSource(ticket.nonce, sourceOwner, SuccessCelebrationKind.LOGIN, replacement))
        }
    }


    @Test fun exactRedactedNoticeIsStampedOnOrdinaryMountedClaim() {
        for (notice in listOf(ConsentAuthUiNotice(7L,false,false), ConsentAuthUiNotice(8L,true,false))) {
            val ticket = prepare(initial = notice)
            val s = source(ticket,initial = notice)
            assertTrue(registry.publishVerified(s,sourceOwner,editFact,notice,true))
            val pulse = requireNotNull(registry.claimMounted(ticket,target,notice,true,true))
            assertSame(notice,pulse.displayNotice)
            assertTrue(pulse.consumeDisplay())
            assertFalse(pulse.consumeDisplay())
        }
    }

    @Test fun noticeOverrideCannotReplaceActualNoticeScopeOrPromoteTerminal() {
        val actual = ConsentAuthUiNotice(10L,true,false)
        for (falseStamp in listOf(null, ConsentAuthUiNotice(10L,true,false),
            ConsentAuthUiNotice(11L,false,true))) {
            val ticket = prepare(initial = actual)
            val s = source(ticket,initial = actual)
            assertTrue(registry.publishVerified(s,sourceOwner,editFact,actual,true))
            assertNull(registry.claimMounted(ticket,target,actual,true,true,displayNotice = falseStamp))
            assertNull(registry.claimMounted(ticket,target,actual,true,true))
        }
        val terminal = ConsentAuthUiNotice(12L,false,true)
        val ticket = prepare(initial = terminal)
        val s = source(ticket,initial = terminal)
        assertTrue(registry.publishVerified(s,sourceOwner,editFact,terminal,true))
        assertNull(registry.claimMounted(ticket,target,terminal,true,true))
    }

    @Test fun genericRecipeScopeMayCarryExplicitActualDisplayNoticeOnlyAfterExactClaim() {
        val stamp = ConsentAuthUiNotice(19L,false,false)
        val ticket = readyEdit()
        assertNull(registry.claimMounted(ticket,Any(),scope,true,true,displayNotice = stamp))
        val pulse = requireNotNull(registry.claimMounted(ticket,target,scope,true,true,displayNotice = stamp))
        assertSame(stamp,pulse.displayNotice)
        assertNull(registry.claimMounted(ticket,target,scope,true,true,displayNotice = stamp))
        val legacy = readyEdit()
        // Existing generic boundary clients remain source-compatible, but an unstamped
        // pulse may not start the new process-local playback.
        assertNull(requireNotNull(registry.claimMounted(legacy,target,scope,true,true)).displayNotice)
    }

    @Test fun authClaimStampsNewVerifiedNoticeRatherThanGuest() {
        val guest = ConsentAuthUiNotice(20L,false,false)
        val verified = ConsentAuthUiNotice(21L,true,false)
        val kind = SuccessCelebrationKind.LOGIN
        val ticket = prepare(kind,initial = guest)
        val s = source(ticket,kind,initial = guest)
        assertTrue(registry.publishVerified(s,sourceOwner,SuccessCelebrationFact.AUTH_LOGIN_VERIFIED,verified,true))
        val pulse = requireNotNull(registry.claimMounted(ticket,target,verified,true,true))
        assertSame(verified,pulse.displayNotice)
        assertNotSame(guest,pulse.displayNotice)
    }
}
