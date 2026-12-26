package com.example.mpfor200.screens.auth

import kotlin.math.abs
import kotlin.math.PI
import kotlin.math.sin

/** Three artwork anchors; authentication form is a separate explicit choice. */
internal enum class LoginStage { Welcome, Choice, Expanded, Form }
internal enum class LoginMode { Login, Register }

internal fun LoginStage.previous(): LoginStage = when (this) {
    LoginStage.Welcome -> LoginStage.Welcome
    LoginStage.Choice -> LoginStage.Welcome
    LoginStage.Expanded -> LoginStage.Choice
    LoginStage.Form -> LoginStage.Expanded
}

internal fun LoginStage.next(): LoginStage = when (this) {
    LoginStage.Welcome -> LoginStage.Choice
    LoginStage.Choice -> LoginStage.Expanded
    LoginStage.Expanded -> LoginStage.Expanded
    LoginStage.Form -> LoginStage.Form
}

internal data class LoginGestureMetrics(val travelDp: Float, val thresholdDp: Float, val flingDistanceDp: Float)

/** Adjacent anchors use their real travel, not a single percentage of the whole screen. */
internal fun loginGestureMetrics(
    stage: LoginStage, deltaY: Float, viewportDp: Float, compact: Boolean
): LoginGestureMetrics {
    val second = stage == LoginStage.Expanded || (stage == LoginStage.Choice && deltaY < 0f)
    val height = viewportDp.takeIf { it.isFinite() && it > 0f } ?: 520f
    val travel = if (compact) {
        if (second) 45f else 160f // existing 470 / 310 / 265 dp compact anchors
    } else height * if (second) 0.20f else 0.35f
    val threshold = (travel * if (second) 0.34f else 0.30f)
        .coerceIn(if (compact) 18f else 24f, 88f)
    return LoginGestureMetrics(travel.coerceAtLeast(1f), threshold, minOf(24f, threshold))
}

/** One gesture gets at most one detent attempt, even after moving back across its threshold. */
internal class LoginDetentGate(private val intervalMs: Long = 120L) {
    private var lastDetentMs: Long? = null
    private var gestureConsumed = false

    val attemptedGestureDetent: Boolean get() = gestureConsumed
    fun beginGesture() { gestureConsumed = false }

    fun gestureDetent(targetChanged: Boolean, enabled: Boolean, nowMs: Long): Boolean {
        if (!targetChanged || gestureConsumed) return false
        gestureConsumed = true
        return discreteDetent(enabled, nowMs)
    }

    fun discreteDetent(enabled: Boolean, nowMs: Long): Boolean {
        if (!enabled || nowMs < 0L) return false
        val last = lastDetentMs
        if (last != null && (nowMs < last || nowMs - last < intervalMs)) return false
        lastDetentMs = nowMs
        return true
    }
}

/** One completed vertical gesture can move one reveal anchor, never choose authentication. */
internal fun resolveLoginSwipe(
    stage: LoginStage,
    deltaY: Float,
    velocityY: Float,
    distanceThreshold: Float,
    flingDistance: Float,
    flingVelocity: Float
): LoginStage {
    if (stage == LoginStage.Form || !deltaY.isFinite() || !velocityY.isFinite() ||
        !distanceThreshold.isFinite() || distanceThreshold <= 0f ||
        !flingDistance.isFinite() || flingDistance <= 0f ||
        !flingVelocity.isFinite() || flingVelocity <= 0f
    ) return stage
    val distancePassed = abs(deltaY) >= distanceThreshold
    val sameDirectionFling = abs(deltaY) >= flingDistance &&
        abs(velocityY) >= flingVelocity && deltaY * velocityY > 0f
    if (!distancePassed && !sameDirectionFling) return stage
    return if (deltaY < 0f) stage.next() else stage.previous()
}

/** Finger-following progress with resistance at the two ends, not a form or login action. */
internal fun loginDragProgress(
    stage: LoginStage, deltaY: Float, travel: Float, startProgress: Float = stage.ordinal.toFloat()
): Float {
    if (stage == LoginStage.Form || !deltaY.isFinite() || !travel.isFinite() || travel <= 0f)
        return stage.ordinal.toFloat()
    val fraction = (-deltaY / travel).coerceIn(-1f, 1f)
    val anchor = stage.ordinal.toFloat()
    // A following gesture may start while the preceding spring is settling. Preserve the
    // visible position at touch-down, then converge to the existing adjacent anchor.
    val start = startProgress.takeIf { it.isFinite() }?.coerceIn(
        maxOf(0f, anchor - 1f), minOf(2f, anchor + 1f)
    ) ?: anchor
    val raw = anchor + fraction + (start - anchor) * (1f - abs(fraction))
    return when {
        raw < 0f -> raw * 0.08f
        raw > 2f -> 2f + (raw - 2f) * 0.08f
        else -> raw
    }
}

/** Hero bottom follows the original 100%, 65%, 45% reference anchors. */
internal fun loginHeroFraction(progress: Float): Float {
    val p = progress.takeIf { it.isFinite() }?.coerceIn(-0.08f, 2.08f) ?: 0f
    return if (p <= 1f) (1f - 0.35f * p).coerceAtMost(1f) else 0.65f - 0.20f * (p - 1f)
}

/** Transient parallax only: all existing artwork anchor translations are exactly preserved. */
internal fun loginArtworkTravel(progress: Float): Float {
    val p = progress.takeIf { it.isFinite() }?.coerceIn(0f, 2f) ?: 0f
    val u = if (p <= 1f) p else p - 1f
    val lagged = u - 0.10f * sin(PI.toFloat() * u)
    return if (p <= 1f) 0.23f * lagged else 0.23f + 0.18f * lagged
}

/** The whole collage drifts together, preserving all relative card positions and sizes. */
internal fun loginArtworkDriftDp(phase: Float, reducedMotion: Boolean): Float {
    if (reducedMotion || !phase.isFinite()) return 0f
    return 12f * sin(2f * PI.toFloat() * phase)
}
