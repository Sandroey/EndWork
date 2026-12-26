package com.example.mpfor200.agent

import com.example.mpfor200.imaging.ImageStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StepQualityGateTest {
    private val before = StepQuality(80, 0.03f)
    private val first = before.copy(score = 60)

    @Test fun v07PartialRecoveryStillLosesToOriginal() {
        assertEquals(StepDecision.RETRY, decideImageStep(before, first, false))
        assertEquals(StepDecision.SCORE_DROP, decideImageStep(before, first.copy(score = 65), true))
    }

    @Test fun fullRecoveryWithoutDamageIsAccepted() {
        assertEquals(StepDecision.RETRY, decideImageStep(before, first, false))
        assertEquals(StepDecision.ACCEPT, decideImageStep(before, first.copy(score = 81), true))
    }

    @Test fun higherScoreCannotHideMoreNoise() {
        val noisy = StepQuality(81, before.noise + 0.016f)
        assertEquals(StepDecision.RETRY, decideImageStep(before, noisy, false))
        assertEquals(StepDecision.NOISE_RISE, decideImageStep(before, noisy, true))
        assertEquals(StepDecision.ACCEPT, decideImageStep(before, noisy.copy(noise = before.noise + 0.015f), true))
    }

    @Test fun firstPassToleranceDoesNotAuthorizeRetryLosses() {
        assertEquals(StepDecision.ACCEPT, decideImageStep(before, before.copy(score = 76), false))
        assertEquals(StepDecision.RETRY, decideImageStep(before, before.copy(score = 75), false))
        assertEquals(StepDecision.SCORE_DROP, decideImageStep(before, before.copy(score = 79), true))
        assertEquals(StepDecision.ACCEPT, decideImageStep(before, before, true))
    }

    @Test fun missingAssessmentNeverAuthorizesReplacement() {
        for (retry in listOf(false, true)) {
            assertEquals(StepDecision.UNAVAILABLE, decideImageStep(null, first, retry))
            assertEquals(StepDecision.UNAVAILABLE, decideImageStep(before, null, retry))
            assertEquals(StepDecision.UNAVAILABLE, decideImageStep(before, StepQuality(81, Float.NaN), retry))
        }
    }

    @Test fun unknownAndInvalidMeasurementsAreNotRealScores() {
        val measured = ImageStats.UNKNOWN.copy(width = 64, height = 64)
        assertEquals(StepQuality(measured.qualityScore, measured.noise), StepQuality.from(measured))
        assertNull(StepQuality.from(null))
        assertNull(StepQuality.from(ImageStats.UNKNOWN))
        assertNull(StepQuality.from(measured.copy(noise = Float.NaN)))
        assertNull(StepQuality.from(measured.copy(sharpness = Float.POSITIVE_INFINITY)))
        assertNull(StepQuality.from(measured.copy(meanLuma = Float.NaN)))
    }
}
