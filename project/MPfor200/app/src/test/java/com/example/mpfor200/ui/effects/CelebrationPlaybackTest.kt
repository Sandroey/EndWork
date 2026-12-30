package com.example.mpfor200.ui.effects

import com.example.mpfor200.agent.consent.ConsentAuthUiNotice
import org.junit.Assert.*
import org.junit.Test

class CelebrationPlaybackTest {
    private val actual = ConsentAuthUiNotice(7L,true,false)
    private val a = Any()
    private val b = Any()
    private var pulseClock = 100L
    private fun pulse(stamp: ConsentAuthUiNotice? = actual) =
        SuccessCelebrationPulse(SuccessCelebrationKind.ALBUM_SAVE,pulseClock,{pulseClock},stamp)
    private fun start(p: CelebrationPlayback,at:Long = 1000L,reduced: Boolean = false,
                      owner: Any = a): SuccessCelebrationPulse =
        pulse().also { assertTrue(p.start(it,actual,owner,at,reduced)) }
    private fun frame(p: CelebrationPlayback,at:Long,owner:Any = a,
                      stamp:ConsentAuthUiNotice? = actual) =
        p.reconcile(at,stamp,1,1,owner)

    @Test fun exactThreeAndHalfSecondMonotonicLifetime() {
        val p = CelebrationPlayback()
        val issued = start(p)
        assertTrue(p.hasActive())
        val initial = requireNotNull(frame(p,1000L))
        assertSame(a,initial.owner)
        assertEquals(0L,initial.elapsedMs)
        assertEquals(0f,initial.progress,0f)
        val last = requireNotNull(frame(p,4499L))
        assertEquals(3499L,last.elapsedMs)
        assertTrue(last.progress < 1f && last.progress > 0.99f)
        assertNull(frame(p,4500L))
        assertFalse(p.hasActive())
        assertNull(frame(p,4501L))
        assertFalse(p.start(issued,actual,a,4501L,false))
    }

    @Test fun duplicateAndOverlappingCompletionNeverInterruptCurrentPlayback() {
        val p = CelebrationPlayback()
        val prior = start(p)
        assertFalse(p.start(prior,actual,a,1100L,false))
        val another = pulse()
        assertFalse(p.start(another,actual,a,1200L,true))
        assertEquals(200L,frame(p,1200L)?.elapsedMs)
        assertFalse(requireNotNull(frame(p,1300L)).reducedMotion)
        assertNull(frame(p,4500L))
        assertFalse(p.start(another,actual,a,4501L,false))
        assertTrue(p.start(pulse(),actual,a,4502L,false))
    }

    @Test fun actualShortDistinctOwnerHandoffRetainsExactElapsedAndMotionSetting() {
        val p = CelebrationPlayback()
        start(p,reduced = true)
        assertEquals(450L,frame(p,1450L)?.elapsedMs)
        assertNull(p.reconcile(1500L,actual,2,0,null))
        assertTrue(p.hasActive())
        val next = requireNotNull(p.reconcile(1800L,actual,2,1,b))
        assertSame(b,next.owner)
        assertEquals(800L,next.elapsedMs)
        assertTrue(next.reducedMotion)
        assertEquals(800f/3500f,next.progress,0.00001f)
        assertEquals(1200L,p.reconcile(2200L,actual,1,1,b)?.elapsedMs)
        assertNull(p.reconcile(4500L,actual,1,1,b))
    }

    @Test fun multipleRealDistinctTransfersKeepOriginalDeadline() {
        val p = CelebrationPlayback()
        start(p)
        assertNull(p.reconcile(1300L,actual,1,0,null))
        assertSame(b,p.reconcile(1600L,actual,2,1,b)?.owner)
        assertNull(p.reconcile(2000L,actual,1,0,null))
        val c = Any()
        val later = requireNotNull(p.reconcile(2500L,actual,2,1,c))
        assertSame(c,later.owner)
        assertEquals(1500L,later.elapsedMs)
        assertNull(p.reconcile(4500L,actual,1,1,c))
    }

    @Test fun genuineBackgroundCancelsEvenIfAnotherOwnerLaterResumes() {
        val p = CelebrationPlayback()
        val issued = start(p)
        assertNull(p.reconcile(1200L,actual,0,0,null))
        assertFalse(p.hasActive())
        assertNull(p.reconcile(1500L,actual,1,1,b))
        assertFalse(p.start(issued,actual,b,1500L,false))
    }

    @Test fun sameOwnerResumeAfterPauseAndUnobservedReplacementCancel() {
        val p = CelebrationPlayback()
        start(p)
        assertNull(p.reconcile(1200L,actual,1,0,null))
        assertTrue(p.hasActive())
        assertNull(p.reconcile(1500L,actual,1,1,a))
        assertFalse(p.hasActive())
        start(p,1600L)
        assertNull(p.reconcile(1650L,actual,2,1,b))
        assertFalse(p.hasActive())
    }

    @Test fun distinctHandoffExactlyAtGraceLimitAcceptedLaterRejected() {
        val p = CelebrationPlayback()
        start(p)
        assertNull(p.reconcile(1100L,actual,2,0,null))
        assertEquals(1100L,p.reconcile(2100L,actual,2,1,b)?.elapsedMs)
        p.clear()
        start(p,2200L)
        assertNull(p.reconcile(2300L,actual,2,0,null))
        assertNull(p.reconcile(3301L,actual,2,1,b))
        assertFalse(p.hasActive())
    }

    @Test fun pendingGapExpiresEvenWithoutAResumeAndNoReplay() {
        val p = CelebrationPlayback()
        val issued = start(p)
        assertNull(p.reconcile(1300L,actual,1,0,null))
        assertNull(p.reconcile(2301L,actual,1,0,null))
        assertFalse(p.hasActive())
        assertFalse(p.start(issued,actual,b,2400L,false))
    }

    @Test fun accountReferenceReplacementAndTerminalNoticeDiscardCurrentPlayback() {
        for (wrong in listOf(null,ConsentAuthUiNotice(7L,true,false),
            ConsentAuthUiNotice(8L,false,false),ConsentAuthUiNotice(8L,false,true))) {
            val p = CelebrationPlayback()
            start(p)
            assertNull(frame(p,1200L,stamp = wrong))
            assertFalse(p.hasActive())
            assertNull(frame(p,1400L))
        }
    }

    @Test fun actualGuestNoticeCanPlayButNoStampOrWrongStampNeverReplays() {
        val guest = ConsentAuthUiNotice(8L,false,false)
        val p = CelebrationPlayback()
        assertTrue(p.start(pulse(guest),guest,a,1000L,false))
        assertNotNull(frame(p,1100L,stamp = guest))
        p.clear()
        for (bad in listOf(null,ConsentAuthUiNotice(7L,true,false),ConsentAuthUiNotice(9L,false,true))) {
            val invalid = pulse(bad)
            assertFalse(p.start(invalid,actual,a,1200L,false))
            assertFalse(invalid.consumeDisplay())
        }
        val terminal = ConsentAuthUiNotice(10L,false,true)
        assertFalse(p.start(pulse(terminal),terminal,a,1200L,false))
        assertFalse(p.hasActive())
    }

    @Test fun stalePulseRetainsOriginalOneShotConsumptionTtl() {
        val p = CelebrationPlayback()
        val old = pulse()
        pulseClock += 1501L
        assertFalse(p.start(old,actual,a,1000L,false))
        assertFalse(p.hasActive())
        assertFalse(old.consumeDisplay())
    }

    @Test fun inconsistentLifecycleOrMultipleResumedOwnersFailClosed() {
        val bad = listOf(Triple(2,2,a),Triple(1,2,a),Triple(1,1,null),
            Triple(1,0,a),Triple(-1,0,null),Triple(1,-1,null))
        for ((started,resumed,owner) in bad) {
            val p = CelebrationPlayback()
            start(p)
            assertNull(p.reconcile(1200L,actual,started,resumed,owner))
            assertFalse(p.hasActive())
        }
    }

    @Test fun clockRegressionAndNegativeTimeCannotReanimate() {
        val p = CelebrationPlayback()
        val issued = start(p)
        assertNotNull(frame(p,1300L))
        assertNull(frame(p,1299L))
        assertFalse(p.hasActive())
        assertFalse(p.start(issued,actual,a,1300L,false))
        val invalid = pulse()
        assertFalse(p.start(invalid,actual,a,-1L,false))
        assertFalse(invalid.consumeDisplay())
        assertTrue(p.start(pulse(),actual,a,1400L,false))
        assertEquals(0L,frame(p,1400L)?.elapsedMs)
    }

    @Test fun largeMonotonicTimeDoesNotOverflowThreeAndHalfSecondDeadline() {
        val p = CelebrationPlayback()
        val at = Long.MAX_VALUE - 3500L
        start(p,at)
        assertEquals(3499L,frame(p,Long.MAX_VALUE - 1L)?.elapsedMs)
        assertNull(frame(p,Long.MAX_VALUE))
        assertFalse(p.hasActive())
    }

    @Test fun clearIsTerminalForThisPulseButFutureRealCompletionCanStart() {
        val p = CelebrationPlayback()
        val prior = start(p)
        p.clear()
        assertFalse(p.hasActive())
        assertNull(frame(p,1100L))
        assertFalse(p.start(prior,actual,a,1200L,false))
        assertTrue(p.start(pulse(),actual,a,1300L,false))
        assertEquals(0L,frame(p,1300L)?.elapsedMs)
    }

    @Test fun ownerReferenceNotValueEqualityDeterminesCurrentPlayback() {
        val key1 = String(charArrayOf('a'))
        val key2 = String(charArrayOf('a'))
        assertEquals(key1,key2)
        assertNotSame(key1,key2)
        val p = CelebrationPlayback()
        start(p,owner = key1)
        assertNull(frame(p,1200L,owner = key2))
        assertFalse(p.hasActive())
    }

    @Test fun deterministicParticlesFallFromAboveRootAndFinishBelowIt() {
        for (i in 0 until CELEBRATION_PARTICLE_COUNT) {
            var previousY = -0.11f
            var firstY: Float? = null
            for (step in 0..1000) {
                val fraction = step/1000f
                val particle = celebrationParticle(i,fraction) ?: continue
                if (firstY == null) firstY = particle.y
                assertEquals(particle,celebrationParticle(i,fraction))
                assertTrue(particle.x in 0f..1f && particle.alpha in 0f..1f)
                assertTrue(particle.angle.isFinite() && particle.y.isFinite())
                assertTrue(particle.y >= previousY - 0.000001f)
                previousY = particle.y
            }
            assertTrue("first $i",requireNotNull(firstY) < 0f)
            val end = requireNotNull(celebrationParticle(i,1f))
            assertTrue(end.y > 1f)
            assertEquals(0f,end.alpha,0f)
        }
    }

    @Test fun invalidParticleInputCannotProduceNonFiniteGeometry() {
        assertNull(celebrationParticle(-1,0.5f))
        assertNull(celebrationParticle(CELEBRATION_PARTICLE_COUNT,0.5f))
        for (progress in listOf(-0.1f,1.1f,Float.NaN,Float.POSITIVE_INFINITY,Float.NEGATIVE_INFINITY))
            assertNull(celebrationParticle(0,progress))
    }
}
