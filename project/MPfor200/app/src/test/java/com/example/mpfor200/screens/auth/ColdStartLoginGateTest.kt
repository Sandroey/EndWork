package com.example.mpfor200.screens.auth

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ColdStartLoginGateTest {
    @Test fun freshUnauthenticatedLauncherOffersExistingWelcomeOnce() {
        val gate = ColdStartLoginGate()
        assertTrue(gate.shouldPrompt(freshCreation = true, launcherEntry = true, loggedIn = false))
        assertFalse(gate.shouldPrompt(freshCreation = true, launcherEntry = true, loggedIn = false))
        assertFalse(gate.shouldPrompt(freshCreation = false, launcherEntry = true, loggedIn = false))
    }

    @Test fun authenticatedColdLaunchNeverPromptsLaterInTheSameProcess() {
        val gate = ColdStartLoginGate()
        assertFalse(gate.shouldPrompt(true, true, true))
        assertFalse(gate.shouldPrompt(true, true, false))
    }

    @Test fun restoredRootDoesNotAutoLaunchAnotherWelcome() {
        val gate = ColdStartLoginGate()
        assertFalse(gate.shouldPrompt(false, true, false))
        assertFalse(gate.shouldPrompt(true, true, false))
    }

    @Test fun nonLauncherRouteDoesNotReplayWelcomeOnLaterNavigation() {
        val gate = ColdStartLoginGate()
        assertFalse(gate.shouldPrompt(true, false, false))
        assertFalse(gate.shouldPrompt(true, true, false))
    }

    @Test fun onlyAnotherFreshRootProcessGetsANewDecision() {
        val previous = ColdStartLoginGate()
        assertTrue(previous.shouldPrompt(true, true, false))
        // Guest/Back does not reset the process-local gate.
        assertFalse(previous.shouldPrompt(true, true, false))
        assertTrue(ColdStartLoginGate().shouldPrompt(true, true, false))
    }
}
