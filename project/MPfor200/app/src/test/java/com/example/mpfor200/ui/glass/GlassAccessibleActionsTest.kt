package com.example.mpfor200.ui.glass

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GlassAccessibleActionsTest {
    @Test fun switchTogglesOnlyWhenAvailable() {
        assertEquals(true, glassSwitchAction(false, enabled = true, pointerActive = false))
        assertEquals(false, glassSwitchAction(true, enabled = true, pointerActive = false))
        assertNull(glassSwitchAction(false, enabled = false, pointerActive = false))
        assertNull(glassSwitchAction(true, enabled = true, pointerActive = true))
    }

    @Test fun sliderClampsRequestedProgressForBipolarAndPositiveRanges() {
        assertEquals(-100f, glassSliderAction(0f, -200f, -100f..100f, true, false))
        assertEquals(100f, glassSliderAction(0f, 200f, -100f..100f, true, false))
        assertEquals(0.2f, glassSliderAction(0.5f, 0.2f, 0f..1f, true, false))
        assertEquals(1f, glassSliderAction(0.5f, 10f, 0f..1f, true, false))
    }

    @Test fun sliderNoChangeWhileDisabledDraggingOrAlreadyAtTarget() {
        assertNull(glassSliderAction(0f, 1f, 0f..1f, false, false))
        assertNull(glassSliderAction(0f, 1f, 0f..1f, true, true))
        assertNull(glassSliderAction(1f, 5f, 0f..1f, true, false))
        assertNull(glassSliderAction(0f, 0f, -1f..1f, true, false))
    }

    @Test fun sliderRejectsInvalidNumericInputs() {
        assertNull(glassSliderAction(0f, Float.NaN, 0f..1f, true, false))
        assertNull(glassSliderAction(0f, Float.POSITIVE_INFINITY, 0f..1f, true, false))
        assertNull(glassSliderAction(Float.NaN, 0f, 0f..1f, true, false))
        assertNull(glassSliderAction(0f, 1f, 2f..1f, true, false))
    }
}
