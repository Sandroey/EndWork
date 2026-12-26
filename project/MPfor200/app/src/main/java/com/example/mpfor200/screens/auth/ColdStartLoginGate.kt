package com.example.mpfor200.screens.auth

/**
 * One decision per root process lifetime, before any welcome Activity is launched.
 * A recreated/non-launcher/already authenticated root consumes the decision as well:
 * returning from guest, login, Back, or resume must never replay the prompt.
 */
internal class ColdStartLoginGate {
    private var consumed = false

    @Synchronized
    fun shouldPrompt(freshCreation: Boolean, launcherEntry: Boolean, loggedIn: Boolean): Boolean {
        if (consumed) return false
        consumed = true
        return freshCreation && launcherEntry && !loggedIn
    }
}

internal val processColdStartLoginGate = ColdStartLoginGate()
