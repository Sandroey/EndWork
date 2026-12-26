package com.example.mpfor200.screens.auth

import org.junit.Assert.assertEquals
import org.junit.Test

class LoginWelcomeMotionTest {
    private fun swipe(stage: LoginStage, distance: Float, velocity: Float = 0f) =
        resolveLoginSwipe(stage, distance, velocity, 100f, 24f, 700f)

    @Test fun buttonsAndBackRespectTheSameRevealBounds() {
        assertEquals(LoginStage.Choice, LoginStage.Welcome.next())
        assertEquals(LoginStage.Expanded, LoginStage.Choice.next())
        assertEquals(LoginStage.Expanded, LoginStage.Expanded.next())
        assertEquals(LoginStage.Choice, LoginStage.Expanded.previous())
        assertEquals(LoginStage.Welcome, LoginStage.Choice.previous())
        assertEquals(LoginStage.Welcome, LoginStage.Welcome.previous())
    }

    @Test fun shortOrEmptyGestureStaysAtCurrentStage() {
        for (stage in LoginStage.entries) {
            assertEquals(stage, swipe(stage, 0f))
            assertEquals(stage, swipe(stage, -60f))
        }
    }

    @Test fun upwardMotionAdvancesOnlyOneRevealAnchor() {
        assertEquals(LoginStage.Choice, swipe(LoginStage.Welcome, -900f))
        assertEquals(LoginStage.Expanded, swipe(LoginStage.Choice, -100f))
        assertEquals(LoginStage.Expanded, swipe(LoginStage.Expanded, -900f))
        assertEquals(LoginStage.Form, swipe(LoginStage.Form, -900f))
    }

    @Test fun downwardMotionReturnsOnlyOneRevealAnchor() {
        assertEquals(LoginStage.Choice, swipe(LoginStage.Expanded, 900f))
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
        assertEquals(2.08f, loginDragProgress(LoginStage.Expanded, -500f, 100f), 0.001f)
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
}
