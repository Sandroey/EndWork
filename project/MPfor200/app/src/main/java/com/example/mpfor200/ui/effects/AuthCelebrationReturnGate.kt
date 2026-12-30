package com.example.mpfor200.ui.effects

import com.example.mpfor200.agent.consent.ConsentAuthUiNotice

/** This gate decides decoration only. A plain action preserves the caller's original login. */
internal sealed interface AuthCelebrationLaunchDecision {
    data object Plain : AuthCelebrationLaunchDecision
    data object Duplicate : AuthCelebrationLaunchDecision
    class Decorated(val ticket: SuccessCelebrationTicket) : AuthCelebrationLaunchDecision
}

/** Exact mounted origin/route and one dedicated ActivityResult registration per launch. */
internal class AuthCelebrationReturnGate(
    private val owner: Any,
    private val returns: SuccessCelebrationBoundary
) {
    private val lock = Any()
    private class Request(val route: Any,val ticket: SuccessCelebrationTicket)
    private var route: Any? = null
    private var launched: Request? = null
    private var returned: Request? = null

    private fun cancel(request: Request?) {
        request?.let { returns.cancel(it.ticket,owner) }
    }

    fun activateRoute(owner: Any,newRoute: Any): Boolean = synchronized(lock) {
        if (this.owner !== owner || route === newRoute) return@synchronized false
        cancel(launched)
        cancel(returned)
        launched = null
        returned = null
        route = newRoute
        true
    }

    fun leaveRoute(owner: Any, expectedRoute: Any): Boolean = synchronized(lock) {
        if (this.owner !== owner || route !== expectedRoute) return@synchronized false
        cancel(launched)
        cancel(returned)
        launched = null
        returned = null
        route = null
        true
    }

    fun begin(
        owner: Any, expectedRoute: Any, guest: ConsentAuthUiNotice?,
        foreground: Boolean, mounted: Boolean, actualLoggedIn: Boolean
    ): AuthCelebrationLaunchDecision = synchronized(lock) {
        if (this.owner !== owner || route !== expectedRoute || !foreground || !mounted)
            return@synchronized AuthCelebrationLaunchDecision.Plain
        if (launched?.route === expectedRoute) return@synchronized AuthCelebrationLaunchDecision.Duplicate
        // Unknown or already-authenticated scope is not proof. Do not prevent ordinary login.
        if (guest == null || guest.available || guest.terminal || actualLoggedIn)
            return@synchronized AuthCelebrationLaunchDecision.Plain
        cancel(returned)
        returned = null
        val ticket = returns.prepare(owner,guest,setOf(SuccessCelebrationKind.LOGIN,SuccessCelebrationKind.REGISTRATION))
            ?: return@synchronized AuthCelebrationLaunchDecision.Plain
        launched = Request(expectedRoute,ticket)
        AuthCelebrationLaunchDecision.Decorated(ticket)
    }

    fun isLaunched(owner: Any,ticket: SuccessCelebrationTicket): Boolean = synchronized(lock) {
        this.owner === owner && launched?.ticket === ticket && launched?.route === route
    }

    /** Registration failed before dispatch, or a real launch threw. Never itself dispatches/retries. */
    fun launchAbandoned(owner: Any,ticket: SuccessCelebrationTicket): Boolean = synchronized(lock) {
        if (this.owner !== owner || launched?.ticket !== ticket) return@synchronized false
        cancel(launched)
        launched = null
        true
    }

    /** Ticket comes from the unique actual ActivityResult callback, not an arbitrary returned extra. */
    fun onResult(
        owner: Any, callbackTicket: SuccessCelebrationTicket, resultOk: Boolean, returnedNonce: String?
    ): Boolean = synchronized(lock) {
        if (this.owner !== owner) return@synchronized false
        val request = launched?.takeIf { it.ticket === callbackTicket } ?: return@synchronized false
        launched = null
        if (request.route !== route || !ColdAuthCelebrations.matchesReturn(request.ticket,resultOk,returnedNonce)) {
            cancel(request)
            return@synchronized false
        }
        cancel(returned)
        returned = request
        true
    }

    fun hasReturned(owner: Any, expectedRoute: Any): Boolean = synchronized(lock) {
        this.owner === owner && route === expectedRoute && returned?.route === expectedRoute
    }

    /** If actual destination already returned and leaves before mounting, never replay later. */
    fun dropReturned(owner: Any): Boolean = synchronized(lock) {
        if (this.owner !== owner || returned == null) return@synchronized false
        cancel(returned)
        returned = null
        true
    }

    fun claim(
        owner: Any, expectedRoute: Any, actualNotice: ConsentAuthUiNotice?,
        foreground: Boolean, mounted: Boolean, verifiedLoggedIn: Boolean
    ): SuccessCelebrationPulse? = synchronized(lock) {
        if (this.owner !== owner || route !== expectedRoute || !foreground || !mounted) return@synchronized null
        val request = returned?.takeIf { it.route === expectedRoute } ?: return@synchronized null
        returned = null
        if (!verifiedLoggedIn || actualNotice == null || !actualNotice.available || actualNotice.terminal) {
            cancel(request)
            return@synchronized null
        }
        val pulse = returns.claimMounted(request.ticket,owner,actualNotice,foreground,mounted)
        if (pulse == null) cancel(request)
        pulse
    }

    fun close(owner: Any): Boolean = synchronized(lock) {
        if (this.owner !== owner) return@synchronized false
        cancel(launched)
        cancel(returned)
        launched = null
        returned = null
        route = null
        true
    }
}
