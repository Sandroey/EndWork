package com.example.mpfor200.screens.auth

import kotlin.math.abs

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
internal fun loginDragProgress(stage: LoginStage, deltaY: Float, travel: Float): Float {
    if (stage == LoginStage.Form || !deltaY.isFinite() || !travel.isFinite() || travel <= 0f)
        return stage.ordinal.toFloat()
    val raw = stage.ordinal + (-deltaY / travel).coerceIn(-1f, 1f)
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
