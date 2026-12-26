package com.example.mpfor200.screens.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class LoginWelcomeMotionTest {
    private fun swipe(stage: LoginStage, distance: Float, velocity: Float = 0f) =
        resolveLoginSwipe(stage, distance, velocity, 100f, 24f, 700f)

    @Test fun buttonsAndBackRespectTheSameRevealBounds() {
        assertEquals(LoginStage.Choice, LoginStage.Welcome.next())
        assertEquals(LoginStage.Choice, LoginStage.Choice.next())
        assertEquals(LoginStage.Choice, LoginStage.Expanded.next())
        assertEquals(LoginStage.Welcome, LoginStage.Expanded.previous())
        assertEquals(LoginStage.Welcome, LoginStage.Choice.previous())
        assertEquals(LoginStage.Welcome, LoginStage.Welcome.previous())
    }

    @Test fun shortOrEmptyGestureStaysAtCurrentStage() {
        for (stage in LoginStage.entries) {
            assertEquals(stage.committed(), swipe(stage, 0f))
            assertEquals(stage.committed(), swipe(stage, -60f))
        }
    }

    @Test fun upwardMotionAdvancesOnlyOneRevealAnchor() {
        assertEquals(LoginStage.Choice, swipe(LoginStage.Welcome, -900f))
        assertEquals(LoginStage.Choice, swipe(LoginStage.Choice, -100f))
        assertEquals(LoginStage.Choice, swipe(LoginStage.Expanded, -900f))
        assertEquals(LoginStage.Form, swipe(LoginStage.Form, -900f))
    }

    @Test fun downwardMotionReturnsOnlyOneRevealAnchor() {
        assertEquals(LoginStage.Welcome, swipe(LoginStage.Expanded, 900f))
        assertEquals(LoginStage.Welcome, swipe(LoginStage.Choice, 100f))
        assertEquals(LoginStage.Welcome, swipe(LoginStage.Welcome, 100f))
        assertEquals(LoginStage.Form, swipe(LoginStage.Form, 900f))
    }

    @Test fun swipeVelocityRequiresTravelAndMatchingDirection() {
        assertEquals(LoginStage.Choice, swipe(LoginStage.Welcome, -25f, -750f))
        assertEquals(LoginStage.Welcome, swipe(LoginStage.Welcome, -15f, -900f))
        assertEquals(LoginStage.Choice, swipe(LoginStage.Choice, -30f, 900f))
    }

    @Test fun invalidValuesDoNotAdvance() {
        assertEquals(LoginStage.Choice, swipe(LoginStage.Choice, Float.NaN, 0f))
        assertEquals(LoginStage.Choice, swipe(LoginStage.Choice, -400f, Float.NaN))
        assertEquals(LoginStage.Choice, resolveLoginSwipe(LoginStage.Choice, -400f, -900f, 0f, 24f, 700f))
    }

    @Test fun progressFollowsFingerAndBoundsOverscroll() {
        assertEquals(0.5f, loginDragProgress(LoginStage.Welcome, -50f, 100f), 0.001f)
        assertEquals(1.5f, loginDragProgress(LoginStage.Choice, -50f, 100f), 0.001f)
        assertEquals(-0.08f, loginDragProgress(LoginStage.Welcome, 500f, 100f), 0.001f)
        assertEquals(2f, loginDragProgress(LoginStage.Choice, -500f, 100f), 0.001f)
        assertEquals(1f, loginDragProgress(LoginStage.Choice, 0f, 0f), 0.001f)
    }

    @Test fun heroGeometryMatchesReferenceAnchorsAndInterpolates() {
        assertEquals(1f, loginHeroFraction(0f), 0.001f)
        assertEquals(0.65f, loginHeroFraction(1f), 0.001f)
        assertEquals(0.45f, loginHeroFraction(2f), 0.001f)
        assertEquals(0.825f, loginHeroFraction(0.5f), 0.001f)
        assertEquals(0.55f, loginHeroFraction(1.5f), 0.001f)
        assertEquals(0.434f, loginHeroFraction(2.08f), 0.001f)
    }

    private fun relativeSwipe(stage: LoginStage, viewport: Float, compact: Boolean, delta: Float,
                              velocity: Float = 0f): LoginStage {
        val m = loginGestureMetrics(stage, delta, viewport, compact)
        return resolveLoginSwipe(stage, delta, velocity, m.thresholdDp, m.flingDistanceDp, 650f)
    }

    @Test fun secondRevealShowsPreviewButNeverCommitsThirdPage() {
        for (height in listOf(520f, 700f, 800f, 900f)) {
            val first = loginGestureMetrics(LoginStage.Welcome, -1f, height, false)
            val second = loginGestureMetrics(LoginStage.Choice, -1f, height, false)
            assertEquals(0.35f * height, first.travelDp, 0.001f)
            assertEquals(0.20f * height, second.travelDp, 0.001f)
            assertTrue(second.thresholdDp <= second.travelDp * 0.40f)
            assertEquals(LoginStage.Choice, relativeSwipe(LoginStage.Welcome, height, false, -first.thresholdDp))
            // The arrow can grow with an uninterrupted second gesture, but release returns to Choice.
            val arrowTravel = -0.40f * second.travelDp
            assertEquals(1.40f, loginDragProgress(LoginStage.Choice, arrowTravel, second.travelDp), 0.001f)
            assertEquals(LoginStage.Choice, relativeSwipe(LoginStage.Choice, height, false, arrowTravel))
            assertEquals(LoginStage.Choice, relativeSwipe(LoginStage.Choice, height, false, -(second.thresholdDp - 0.01f)))
            assertEquals(LoginStage.Choice, relativeSwipe(LoginStage.Choice, height, false, 0f))
            assertEquals(LoginStage.Welcome, relativeSwipe(LoginStage.Choice, height, false, first.thresholdDp))
        }
    }

    @Test fun compactUsesExistingAbsoluteAnchorTravelAndExplicitDirection() {
        val first = loginGestureMetrics(LoginStage.Welcome, -1f, 400f, true)
        val second = loginGestureMetrics(LoginStage.Choice, -1f, 400f, true)
        assertEquals(160f, first.travelDp, 0.001f)
        assertEquals(45f, second.travelDp, 0.001f)
        assertEquals(18f, second.thresholdDp, 0.001f)
        assertEquals(LoginStage.Choice, relativeSwipe(LoginStage.Choice, 400f, true, -17f))
        assertEquals(LoginStage.Choice, relativeSwipe(LoginStage.Choice, 400f, true, -18f))
        assertEquals(LoginStage.Welcome, relativeSwipe(LoginStage.Choice, 400f, true, first.thresholdDp))
        assertEquals(LoginStage.Form, relativeSwipe(LoginStage.Form, 400f, true, -400f, -900f))
        assertEquals(LoginStage.Welcome, relativeSwipe(LoginStage.Welcome, 400f, true, 800f, 900f))
    }

    @Test fun velocityQualifiesOnlyMatchingDeliberateMovementAndNeverSkipsAnAnchor() {
        assertEquals(LoginStage.Choice, relativeSwipe(LoginStage.Welcome, 800f, false, -25f, -660f))
        assertEquals(LoginStage.Choice, relativeSwipe(LoginStage.Choice, 800f, false, -25f, 660f))
        assertEquals(LoginStage.Choice, relativeSwipe(LoginStage.Choice, 800f, false, -12f, -1500f))
        assertEquals(LoginStage.Choice, relativeSwipe(LoginStage.Welcome, 800f, false, -1600f, -2000f))
        assertEquals(LoginStage.Choice, relativeSwipe(LoginStage.Choice, 800f, false, -1600f, -2000f))
    }

    @Test fun continuingWhilePriorSpringSettlesDoesNotJumpAtTouchDown() {
        assertEquals(0.76f, loginDragProgress(LoginStage.Choice, 0f, 160f, startProgress = 0.76f), 0.001f)
        assertEquals(2f, loginDragProgress(LoginStage.Choice, -160f, 160f, startProgress = 0.76f), 0.001f)
        assertEquals(0f, loginDragProgress(LoginStage.Choice, 280f, 280f, startProgress = 0.76f), 0.001f)
        assertEquals(1f, loginDragProgress(LoginStage.Choice, 0f, 160f, startProgress = Float.NaN), 0.001f)
    }

    @Test fun detentAttemptsAreOncePerGestureWithThrottleAndSystemOff() {
        val gate = LoginDetentGate()
        gate.beginGesture()
        assertFalse(gate.gestureDetent(false, true, 1000))
        assertFalse(gate.attemptedGestureDetent)
        assertTrue(gate.gestureDetent(true, true, 1000))
        assertTrue(gate.attemptedGestureDetent)
        assertFalse(gate.gestureDetent(true, true, 1100)) // cannot vibrate again on recross/settle
        assertFalse(gate.gestureDetent(true, true, 1300))
        gate.beginGesture()
        assertFalse(gate.gestureDetent(true, true, 1050)) // new fast gesture is rate-limited
        assertFalse(gate.gestureDetent(true, true, 1500)) // no delayed vibration
        gate.beginGesture()
        assertFalse(gate.gestureDetent(true, false, 1500))
        assertFalse(gate.gestureDetent(true, true, 1700)) // disabled at the crossing
        gate.beginGesture()
        assertTrue(gate.gestureDetent(true, true, 1800))
        assertFalse(gate.discreteDetent(true, 1850))
        assertTrue(gate.discreteDetent(true, 1920))
    }

    @Test fun artworkParallaxKeepsAllOriginalAnchorPositionsAndDriftIsContinuous() {
        assertEquals(0f, loginArtworkTravel(0f), 0.0001f)
        assertEquals(0.23f, loginArtworkTravel(1f), 0.0001f)
        assertEquals(0.41f, loginArtworkTravel(2f), 0.0001f)
        assertTrue(loginArtworkTravel(0.5f) < 0.23f * 0.5f)
        assertTrue(loginArtworkTravel(1.5f) < 0.23f + 0.18f * 0.5f)
        var last = 0f
        for (i in 0..200) {
            val offset = loginArtworkTravel(i / 100f)
            assertTrue(offset >= last)
            last = offset
        }
        assertEquals(0f, loginArtworkDriftDp(0f, false), 0.001f)
        assertEquals(0f, loginArtworkDriftDp(1f, false), 0.001f)
        assertEquals(5f, loginArtworkDriftDp(0.25f, false), 0.001f)
        assertEquals(-5f, loginArtworkDriftDp(0.75f, false), 0.001f)
        for (i in 0..100) assertEquals(0f, loginArtworkDriftDp(i / 100f, true), 0.001f)
    }

    @Test fun legacyExpandedRestoreAndAnySecondUpwardReleaseRemainChoice() {
        assertEquals(LoginStage.Choice, LoginStage.Expanded.committed())
        for (distance in listOf(-1f, -30f, -80f, -160f, -10000f)) {
            for (velocity in listOf(0f, -300f, -900f, 2000f)) {
                assertEquals(LoginStage.Choice, relativeSwipe(LoginStage.Choice, 800f, false, distance, velocity))
            }
        }
        assertEquals(0f, loginPreviewFraction(1f), 0.001f)
        assertEquals(.4f, loginPreviewFraction(1.4f), 0.001f)
        assertEquals(1f, loginPreviewFraction(2f), 0.001f)
        assertEquals(1f, loginPreviewFraction(9f), 0.001f)
        assertEquals(0f, loginPreviewFraction(Float.NaN), 0.001f)
        assertEquals(LoginStage.Form, LoginStage.Form.committed())
    }

    @Test fun sevenEntranceOffsetsStaggerThenReachOriginalPositions() {
        val offsets = (0..6).map { loginCardEntryOffset(it, 0f) }
        assertEquals(7, offsets.distinct().size)
        assertTrue(offsets.all { kotlin.math.abs(it.x) > .5f || kotlin.math.abs(it.y) > .7f })
        assertTrue(loginCardEntryOffset(0, 200f) != offsets[0])
        assertEquals(offsets[6], loginCardEntryOffset(6, 200f))
        for (index in 0..6) {
            assertEquals(0f, loginCardEntryOffset(index, LOGIN_ART_ENTRY_TOTAL_MS.toFloat()).x, 0.001f)
            assertEquals(0f, loginCardEntryOffset(index, LOGIN_ART_ENTRY_TOTAL_MS.toFloat()).y, 0.001f)
        }
    }

    @Test fun leftLoopCrossesSeamOnlyWhenTheCardIsOutsideBothEdges() {
        val placements = listOf(.62f to .31f, .86f to .32f, -.11f to .34f, .12f to .31f,
            .49f to .41f, .80f to .32f, -.06f to .32f)
        assertTrue(LOGIN_ART_LOOP_WIDTH > 1f + .41f + 2f * LOGIN_ART_WRAP_GUARD)
        for ((x, width) in placements) {
            var previous = x
            assertEquals(0f, loginCardLoopOffset(x, width, 0f), 0.001f)
            for (i in 1..2000) {
                val position = x + loginCardLoopOffset(x, width, i / 2000f)
                if (position > previous + .5f) {
                    assertTrue(previous + width < 0f)
                    assertTrue(position > 1f)
                } else assertTrue(position <= previous + .001f)
                previous = position
            }
            assertEquals(0f, loginCardLoopOffset(x, width, 1f), 0.001f)
        }
    }

    @Test fun brandLagIsTransientAndTaglinePreservesOriginalAndCompleteCharacters() {
        assertEquals(0f, loginBrandParallaxDp(0f, 800f), .001f)
        assertEquals(24f, loginBrandParallaxDp(.5f, 800f), .001f)
        assertEquals(0f, loginBrandParallaxDp(1f, 800f), .001f)
        assertEquals(0f, loginBrandParallaxDp(1.5f, 800f), .001f)
        assertEquals("记录现场，专注每一帧。", loginPhotographyTaglines.first())
        val text = "光🌅影"
        assertEquals("光🌅", loginTaglinePrefix(text, 2))
        assertEquals("", loginTaglinePrefix(text, -1))
        assertEquals(text, loginTaglinePrefix(text, 8))
    }

    @Test fun previewTicksRequireActualUpwardMovementTimeAndStopImmediately() {
        val gate = LoginPreviewTickGate()
        assertFalse(gate.move(50f, 1000) { true })
        gate.begin()
        assertFalse(gate.move(7f, 1000) { true })
        assertTrue(gate.move(8f, 1001) { true })
        assertFalse(gate.move(40f, 1030) { true })
        assertTrue(gate.move(40f, 1056) { true })
        assertFalse(gate.move(40f, 1200) { true }) // static finger
        assertFalse(gate.move(15f, 1300) { true }) // reverse does not re-arm high-water ticks
        assertFalse(gate.move(47f, 1400) { true })
        assertFalse(gate.move(48f, 1401) { false }) // system disabled consumes threshold
        assertFalse(gate.move(48f, 1500) { true })
        assertTrue(gate.move(56f, 1501) { true })
        gate.stop()
        assertFalse(gate.move(100f, 2000) { true })
        gate.begin()
        assertTrue(gate.move(8f, 2001) { true })
    }
}
