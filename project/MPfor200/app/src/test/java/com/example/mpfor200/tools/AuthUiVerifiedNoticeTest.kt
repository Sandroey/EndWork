package com.example.mpfor200.tools

import com.example.mpfor200.agent.consent.ConsentAuthEpochPublisher
import com.example.mpfor200.agent.consent.ConsentAuthSnapshot
import com.example.mpfor200.agent.consent.ConsentAuthTransitionKind
import com.example.mpfor200.agent.consent.ConsentAuthUiNotice
import com.example.mpfor200.agent.consent.ConsentLegacyIdentity
import org.junit.Assert.*
import org.junit.Test

/** Pure receipt tests: never instantiate the UserManager object or call real auth. */
class AuthUiVerifiedNoticeTest {
    private fun snapshot(owner: Long = 8L,epoch: Long = 3L) =
        requireNotNull(ConsentAuthSnapshot.fromAuthority(owner,epoch,"syntheticToken"))
    private fun notice(sequence: Long = 5L,available: Boolean = true,terminal: Boolean = false) =
        ConsentAuthUiNotice(sequence,available,terminal)

    @Test fun unpublishedOrInvalidExpectedIdentityNeverReadsActualAuthority() {
        var reads = 0
        for ((published,epoch,owner) in listOf(Triple(false,3L,8L),Triple(true,0L,8L),Triple(true,3L,0L))) {
            assertNull(verifiedAuthUiNotice(published,epoch,owner,
                { reads++; snapshot() },{ reads++; notice() }))
        }
        assertEquals(0,reads)
    }

    @Test fun exactCurrentOwnerEpochAndStableReferencesReturnOnlySameNotice() {
        val actual = snapshot()
        val redacted = notice()
        var snapshotReads = 0
        var noticeReads = 0
        val verified = verifiedAuthUiNotice(true,3L,8L,
            { snapshotReads++; actual },{ noticeReads++; redacted })
        assertSame(redacted,verified)
        assertEquals(2,snapshotReads)
        assertEquals(3,noticeReads)
        assertFalse(verified.toString().contains("syntheticToken"))
    }

    @Test fun wrongOwnerOrEpochCannotConfirmEvenWhenNoticeIsAvailable() {
        val redacted = notice()
        for (actual in listOf(snapshot(owner = 9L),snapshot(epoch = 4L))) {
            assertNull(verifiedAuthUiNotice(true,3L,8L,{ actual },{ redacted }))
        }
    }

    @Test fun guestUnavailableAndTerminalNoticesRejectWithoutSnapshotRead() {
        var reads = 0
        for (redacted in listOf(notice(available = false),notice(6L,false,true))) {
            assertNull(verifiedAuthUiNotice(true,3L,8L,{ reads++; snapshot() },{ redacted }))
        }
        assertEquals(0,reads)
    }

    @Test fun changedNoticeEvenWithSameSyntheticSnapshotIsRejected() {
        val actual = snapshot()
        val before = notice()
        val after = notice(6L)
        var n = 0
        assertNull(verifiedAuthUiNotice(true,3L,8L,{ actual },{ if (n++ == 0) before else after }))
    }

    @Test fun reconstructedSnapshotWithSameFieldsCannotReplaceExactPublishedInstance() {
        val before = snapshot()
        val after = snapshot()
        assertNotSame(before,after)
        val redacted = notice()
        var n = 0
        assertNull(verifiedAuthUiNotice(true,3L,8L,{ if (n++ == 0) before else after },{ redacted }))
    }

    @Test fun missingOrRevokedActualSnapshotCannotConfirm() {
        val actual = snapshot()
        val redacted = notice()
        assertNull(verifiedAuthUiNotice(true,3L,8L,{ null },{ redacted }))
        var n = 0
        assertNull(verifiedAuthUiNotice(true,3L,8L,{ if (n++ == 0) actual else null },{ redacted }))
    }

    @Test fun finalNoticeReadRejectsTransitionAfterSecondSnapshotRead() {
        val actual = snapshot()
        val before = notice()
        val terminal = notice(6L,false,true)
        var n = 0
        assertNull(verifiedAuthUiNotice(true,3L,8L,{ actual },{ if (n++ < 2) before else terminal }))
        assertEquals(3,n)
    }

    @Test fun optionalObservationFailureLeavesBusinessResultIndependentAndRedacted() {
        val success = Result.success("business ok")
        val redacted = notice()
        val witness = verifiedAuthUiNotice(true,3L,8L,{ throw IllegalStateException("synthetic failure") },{ redacted })
        val outcome = AuthUiResult(success,witness)
        assertEquals("business ok",outcome.result.getOrNull())
        assertNull(outcome.verifiedNotice)
        assertNull(verifiedAuthUiNotice(true,3L,8L,{ snapshot() },{ throw OutOfMemoryError("synthetic") }))
        val originalFailure = IllegalArgumentException("synthetic private error")
        assertSame(originalFailure,AuthUiResult(Result.failure(originalFailure),null).result.exceptionOrNull())
        assertEquals("AuthUiResult(redacted)",AuthUiResult(Result.failure(originalFailure),null).toString())
    }

    @Test fun realPurePublisherSameTokenReloginProducesDifferentNoticeAndEpoch() {
        val publisher = ConsentAuthEpochPublisher()
        var actual = ConsentLegacyIdentity(0L,"",false)
        val expected = ConsentLegacyIdentity(8L,"syntheticToken",true)
        fun complete(): Pair<Long,ConsentAuthUiNotice> {
            val event = publisher.begin(ConsentAuthTransitionKind.LOGIN) { actual }
            val receipt = publisher.observeLegacyMutation(event,{ actual }) { actual = expected }
            assertTrue(publisher.finishServer(event,receipt,expected) { actual })
            val verified = verifiedAuthUiNotice(true,event.epoch,expected.ownerId,
                { publisher.current { actual } },publisher::noticeNow)
            return event.epoch to requireNotNull(verified)
        }
        val first = complete()
        val next = complete()
        assertNotEquals(first.first,next.first)
        assertNotSame(first.second,next.second)
        assertNull(verifiedAuthUiNotice(true,first.first,expected.ownerId,
            { publisher.current { actual } },publisher::noticeNow))
        assertSame(next.second,verifiedAuthUiNotice(true,next.first,expected.ownerId,
            { publisher.current { actual } },publisher::noticeNow))
    }
}
