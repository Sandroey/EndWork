package com.example.mpfor200.ui.effects

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.example.mpfor200.LoginActivity
import com.example.mpfor200.agent.consent.ConsentAuthUiNotice
import com.example.mpfor200.tools.UserManager
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.delay

/** A one-use actual business launch; prepare itself never starts login or grants authority. */
internal class AuthCelebrationLaunch internal constructor(private val perform: () -> Boolean) {
    private val used = AtomicBoolean(false)
    fun launch(): Boolean = if (used.compareAndSet(false,true)) perform() else false
    fun cancel() { used.compareAndSet(false,true) }
}

internal fun interface AuthCelebrationLauncher {
    fun prepare(intent: Intent): AuthCelebrationLaunch
}

internal val LocalAuthCelebrationLauncher = staticCompositionLocalOf<AuthCelebrationLauncher?> { null }

/** For existing visible login buttons. An unhosted context keeps its original launch. */
internal fun launchLoginWithCelebration(context: Context, launcher: AuthCelebrationLauncher?) {
    val intent = Intent(context,LoginActivity::class.java)
    if (launcher != null) launcher.prepare(intent).launch()
    else context.startActivity(intent)
}

private fun Context.authCelebrationActivity(): Activity? {
    var context: Context? = this
    repeat(16) {
        val current = context ?: return null
        if (current is Activity) return current
        val next = (current as? ContextWrapper)?.baseContext ?: return null
        if (current === next) return null
        context = next
    }
    return null
}

private class AuthResultRegistration {
    private var ticket: SuccessCelebrationTicket? = null
    private var launcher: ActivityResultLauncher<Intent>? = null

    fun install(expected: SuccessCelebrationTicket,actual: ActivityResultLauncher<Intent>) {
        close()
        ticket = expected
        launcher = actual
    }

    fun close(expected: SuccessCelebrationTicket? = null) {
        if (expected != null && ticket !== expected) return
        val issued = launcher
        ticket = null
        launcher = null
        runCatching { issued?.unregister() }
    }
}

/**
 * Decorative host for the actual Activity that explicitly opened LoginActivity.
 * The authenticated/guest content may recompose without losing this origin. No global
 * resume observer guesses where to celebrate; each launch has its own ActivityResult
 * registration, exact nonce and current route. No prior user action is retried after login.
 */
@Composable
internal fun AuthCelebrationHost(
    ownerActivity: Activity? = null,
    routeKey: Any? = Unit,
    currentRoute: () -> Any? = { routeKey },
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val activity = (ownerActivity ?: context.authCelebrationActivity()) as? ComponentActivity
    if (activity == null) {
        content()
        return
    }
    val view = LocalView.current
    val owner = remember(activity) { Any() }
    val gate = remember(owner) { AuthCelebrationReturnGate(owner,ColdAuthCelebrations.returns) }
    val registered = remember(owner) { AuthResultRegistration() }
    val route = remember(owner,routeKey) { Any() }
    val latestRoute = rememberUpdatedState(route)
    val latestKey = rememberUpdatedState(routeKey)
    val actualRoute = rememberUpdatedState(currentRoute)
    var mounted by remember(owner) { mutableStateOf(false) }
    var signal by remember(owner) { mutableStateOf(Any()) }
    var pulse by remember(owner) { mutableStateOf<SuccessCelebrationPulse?>(null) }
    var pulseNotice by remember(owner) { mutableStateOf<ConsentAuthUiNotice?>(null) }
    var pulseRoute by remember(owner) { mutableStateOf<Any?>(null) }

    fun foregroundNow(): Boolean =
        activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
            !activity.isFinishing && !activity.isDestroyed && view.isAttachedToWindow &&
            view.isShown && view.windowVisibility == View.VISIBLE

    fun routeNow(expected: Any,key: Any?): Boolean =
        latestRoute.value === expected && latestKey.value == key &&
            runCatching { actualRoute.value() == key }.getOrDefault(false)

    fun guestNoticeNow(): ConsentAuthUiNotice? = runCatching {
        val actual = UserManager.consentAuthNoticeNow()
        actual.takeIf {
            !UserManager.isLoggedIn && !it.available && !it.terminal &&
                UserManager.consentAuthNoticeNow() === it
        }
    }.getOrNull()

    fun dropPulse() {
        pulse = null
        pulseNotice = null
        pulseRoute = null
    }

    DisposableEffect(gate,owner,route) {
        if (gate.activateRoute(owner,route)) {
            registered.close()
            dropPulse()
            signal = Any()
        }
        onDispose {
            if (gate.leaveRoute(owner,route)) {
                registered.close()
                dropPulse()
                signal = Any()
            }
        }
    }

    DisposableEffect(gate,activity,owner) {
        val observer = LifecycleEventObserver { _,event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                // Expected login departure retains the exact launched challenge; a returned
                // result that left again before mounting is not replayed.
                if (gate.dropReturned(owner)) signal = Any()
                dropPulse()
            }
            if (event == Lifecycle.Event.ON_DESTROY) {
                gate.close(owner)
                registered.close()
                dropPulse()
            }
        }
        activity.lifecycle.addObserver(observer)
        onDispose {
            activity.lifecycle.removeObserver(observer)
            gate.close(owner)
            registered.close()
        }
    }

    val launcher = remember(activity,view,owner,route) {
        AuthCelebrationLauncher { intent ->
            val exactLogin = intent.component?.className == LoginActivity::class.java.name
            val capturedGuest = if (exactLogin && routeNow(route,routeKey) &&
                foregroundNow() && mounted) guestNoticeNow() else null

            AuthCelebrationLaunch {
                val currentGuest = capturedGuest?.let { guestNoticeNow() }
                val guest = capturedGuest?.takeIf { currentGuest === it }
                val current = exactLogin && routeNow(route,routeKey)
                val decision = gate.begin(owner,route,guest,current && foregroundNow(),mounted,
                    UserManager.isLoggedIn)
                when (decision) {
                    AuthCelebrationLaunchDecision.Duplicate -> false
                    AuthCelebrationLaunchDecision.Plain -> {
                        // This is the original business launch, without a decorative challenge.
                        activity.startActivity(intent)
                        true
                    }
                    is AuthCelebrationLaunchDecision.Decorated -> {
                        val ticket = decision.ticket
                        val request = Intent(intent).putExtra(ColdAuthCelebrations.EXTRA_NONCE,ticket.nonce)
                        // A dedicated callback ticket means even an old RESULT_CANCELED without
                        // an extra cannot consume a newer request.
                        val resultLauncher = try {
                            activity.activityResultRegistry.register(
                                "negative-space-auth-return-" + ticket.nonce,
                                ActivityResultContracts.StartActivityForResult()
                            ) { result ->
                                val returnedNonce = runCatching {
                                    result.data?.getStringExtra(ColdAuthCelebrations.EXTRA_NONCE)
                                }.getOrNull()
                                if (routeNow(route,routeKey))
                                    gate.onResult(owner,ticket,result.resultCode == Activity.RESULT_OK,returnedNonce)
                                else gate.leaveRoute(owner,route)
                                registered.close(ticket)
                                signal = Any()
                            }
                        } catch (_: Exception) {
                            // Registration failed before any actual launch, so the old flow may
                            // still run exactly once without decoration.
                            gate.launchAbandoned(owner,ticket)
                            null
                        }
                        if (resultLauncher == null) {
                            activity.startActivity(intent)
                            true
                        } else if (!gate.isLaunched(owner,ticket) || !routeNow(route,routeKey) ||
                            !foregroundNow() || guestNoticeNow() !== guest) {
                            runCatching { resultLauncher.unregister() }
                            gate.launchAbandoned(owner,ticket)
                            // No call to launch was attempted.
                            activity.startActivity(intent)
                            true
                        } else {
                            registered.install(ticket,resultLauncher)
                            try {
                                resultLauncher.launch(request)
                                true
                            } catch (failure: Exception) {
                                gate.launchAbandoned(owner,ticket)
                                registered.close(ticket)
                                // Actual launch was attempted. Never dispatch intent a second time.
                                throw failure
                            }
                        }
                    }
                }
            }
        }
    }

    val foreground = visualEffectsForeground()
    // These values drive recomposition; the actual state is checked again at every claim/draw.
    val returned = remember(signal,route) { gate.hasReturned(owner,route) }
    val noticeSignal = if (returned || pulse != null) UserManager.consentAuthNotices.collectAsState().value else null
    val loggedSignal = if (returned || pulse != null) UserManager.isLoggedIn else false

    LaunchedEffect(signal,route,foreground,mounted,noticeSignal,loggedSignal) {
        if (!gate.hasReturned(owner,route) && pulse == null) return@LaunchedEffect
        val actualNotice = UserManager.consentAuthNoticeNow()
        if (pulse != null && (pulseRoute !== route || !routeNow(route,routeKey) ||
                !foregroundNow() || !UserManager.isLoggedIn || pulseNotice !== actualNotice)) dropPulse()
        if (!gate.hasReturned(owner,route) || !foregroundNow() || !mounted) return@LaunchedEffect
        if (!routeNow(route,routeKey)) {
            gate.leaveRoute(owner,route)
            signal = Any()
            return@LaunchedEffect
        }
        val verified = runCatching {
            UserManager.isLoggedIn && actualNotice.available && !actualNotice.terminal &&
                UserManager.consentAuthSnapshot() != null && UserManager.consentAuthNoticeNow() === actualNotice
        }.getOrDefault(false)
        val claimed = gate.claim(owner,route,actualNotice,foregroundNow(),mounted,verified)
        signal = Any()
        // Receipt consumed even if identity changes before mounting the decorative effect.
        val current = claimed?.takeIf {
            mounted && foregroundNow() && routeNow(route,routeKey) && UserManager.isLoggedIn &&
                UserManager.consentAuthNoticeNow() === actualNotice
        }
        pulse = current
        pulseNotice = actualNotice.takeIf { current != null }
        pulseRoute = route.takeIf { current != null }
    }

    LaunchedEffect(pulse) {
        val shown = pulse ?: return@LaunchedEffect
        delay(900L)
        if (pulse === shown) dropPulse()
    }

    Box(Modifier.fillMaxSize().onGloballyPositioned {
        mounted = it.isAttached && it.size.width > 0 && it.size.height > 0
    }) {
        CompositionLocalProvider(LocalAuthCelebrationLauncher provides launcher) { content() }
        SuccessCelebrationOverlay(
            pulse?.takeIf {
                mounted && foreground && foregroundNow() && pulseRoute === route && routeNow(route,routeKey) &&
                    UserManager.isLoggedIn && pulseNotice === UserManager.consentAuthNoticeNow()
            },
            reducedMotion = false,
            modifier = Modifier.matchParentSize()
        )
    }
}
