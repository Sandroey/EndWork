package com.example.mpfor200.screens.auth

import kotlin.math.abs
import kotlin.math.PI
import kotlin.math.sin

/** Three artwork anchors; authentication form is a separate explicit choice. */
internal enum class LoginStage { Welcome, Choice, Expanded, Form }
internal enum class LoginMode { Login, Register }

/** Expanded survives only as a legacy saved enum and a transient visual geometry, not a page. */
internal fun LoginStage.committed(): LoginStage = if (this == LoginStage.Expanded) LoginStage.Choice else this

internal fun LoginStage.previous(): LoginStage = when (this.committed()) {
    LoginStage.Welcome -> LoginStage.Welcome
    LoginStage.Choice -> LoginStage.Welcome
    LoginStage.Form -> LoginStage.Choice
    LoginStage.Expanded -> LoginStage.Choice
}

internal fun LoginStage.next(): LoginStage = when (this.committed()) {
    LoginStage.Welcome -> LoginStage.Choice
    LoginStage.Choice, LoginStage.Expanded -> LoginStage.Choice
    LoginStage.Form -> LoginStage.Form
}

internal data class LoginGestureMetrics(val travelDp: Float, val thresholdDp: Float, val flingDistanceDp: Float)

/** Adjacent anchors use their real travel, not a single percentage of the whole screen. */
internal fun loginGestureMetrics(
    stage: LoginStage, deltaY: Float, viewportDp: Float, compact: Boolean
): LoginGestureMetrics {
    val second = stage.committed() == LoginStage.Choice && deltaY < 0f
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
    val origin = stage.committed()
    if (origin == LoginStage.Form || !deltaY.isFinite() || !velocityY.isFinite() ||
        !distanceThreshold.isFinite() || distanceThreshold <= 0f ||
        !flingDistance.isFinite() || flingDistance <= 0f ||
        !flingVelocity.isFinite() || flingVelocity <= 0f
    ) return origin
    val distancePassed = abs(deltaY) >= distanceThreshold
    val sameDirectionFling = abs(deltaY) >= flingDistance &&
        abs(velocityY) >= flingVelocity && deltaY * velocityY > 0f
    if (!distancePassed && !sameDirectionFling) return origin
    return if (deltaY < 0f) origin.next() else origin.previous()
}

/** Finger-following progress with resistance at the two ends, not a form or login action. */
internal fun loginDragProgress(
    stage: LoginStage, deltaY: Float, travel: Float, startProgress: Float = stage.committed().ordinal.toFloat()
): Float {
    val origin = stage.committed()
    if (origin == LoginStage.Form || !deltaY.isFinite() || !travel.isFinite() || travel <= 0f)
        return origin.ordinal.toFloat()
    val fraction = (-deltaY / travel).coerceIn(-1f, 1f)
    val anchor = origin.ordinal.toFloat()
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
    val lagged = u - (if (p <= 1f) 0.18f else 0.12f) * sin(PI.toFloat() * u)
    return if (p <= 1f) 0.23f * lagged else 0.23f + 0.18f * lagged
}

/** The whole collage drifts together, preserving all relative card positions and sizes. */
internal fun loginArtworkDriftDp(phase: Float, reducedMotion: Boolean): Float {
    if (reducedMotion || !phase.isFinite()) return 0f
    return 5f * sin(2f * PI.toFloat() * phase)
}

internal fun loginPreviewFraction(progress: Float): Float =
    if (!progress.isFinite()) 0f else (progress - 1f).coerceIn(0f, 1f)

internal fun loginBrandParallaxDp(progress: Float, viewportDp: Float): Float {
    if (!viewportDp.isFinite() || !progress.isFinite() || progress !in 0f..1f) return 0f
    return minOf(24f, viewportDp * 0.045f) * sin(PI.toFloat() * progress)
}

internal const val LOGIN_ART_ENTRY_TOTAL_MS = 1100
internal const val LOGIN_ART_LOOP_MS = 42_000
internal const val LOGIN_ART_LOOP_WIDTH = 1.55f
internal const val LOGIN_ART_WRAP_GUARD = 0.045f
internal data class LoginCardOffset(val x: Float, val y: Float)

private val loginEntryDirections = listOf(
    LoginCardOffset(.88f, -.92f), LoginCardOffset(1.15f, .05f),
    LoginCardOffset(-1.20f, .10f), LoginCardOffset(-.90f, -.75f),
    LoginCardOffset(.20f, .90f), LoginCardOffset(1.0f, .65f),
    LoginCardOffset(-1.20f, .70f)
)

/** Different offscreen directions, ending at the unchanged card coordinates. */
internal fun loginCardEntryOffset(index: Int, elapsedMs: Float): LoginCardOffset {
    val direction = loginEntryDirections.getOrNull(index) ?: return LoginCardOffset(0f, 0f)
    val elapsed = elapsedMs.takeIf { it.isFinite() } ?: LOGIN_ART_ENTRY_TOTAL_MS.toFloat()
    val t = ((elapsed - index * 75f) / 650f).coerceIn(0f, 1f)
    val remaining = (1f - t) * (1f - t) * (1f - t)
    return LoginCardOffset(direction.x * remaining, direction.y * remaining)
}

/** Entire card is offscreen before wrapping; period exceeds viewport + widest card + guard. */
internal fun loginCardLoopOffset(baseX: Float, cardWidth: Float, phase: Float): Float {
    if (!baseX.isFinite() || !cardWidth.isFinite() || !phase.isFinite()) return 0f
    val p = phase.coerceIn(0f, 1f)
    val left = baseX - LOGIN_ART_LOOP_WIDTH * p
    val wrapped = if (left + cardWidth + LOGIN_ART_WRAP_GUARD < 0f) left + LOGIN_ART_LOOP_WIDTH else left
    return wrapped - baseX
}

internal val loginPhotographyTaglines = listOf(
    "记录现场，专注每一帧。",
    "把光影留在这一刻",
    "让每张照片都有故事",
    "慢一点，发现生活的光"
)

/** Code points, not UTF-16 halves. Text content remains on a fixed single-line box. */
internal fun loginTaglinePrefix(text: String, count: Int): String {
    val points = text.codePointCount(0, text.length)
    return text.substring(0, text.offsetByCodePoints(0, count.coerceIn(0, points)))
}

/** Preview ticks originate only from real upward move events, not an animation/timer. */
internal class LoginPreviewTickGate(
    private val minDistanceDp: Float = 8f, private val minIntervalMs: Long = 55L
) {
    private var active = false
    private var highWaterDp = 0f
    private var lastAtMs: Long? = null
    fun begin() { active = true; highWaterDp = 0f; lastAtMs = null }
    fun stop() { active = false }
    fun move(upwardDp: Float, nowMs: Long, enabled: () -> Boolean): Boolean {
        if (!active || !upwardDp.isFinite() || nowMs < 0 || upwardDp - highWaterDp < minDistanceDp) return false
        val last = lastAtMs
        if (last != null && (nowMs < last || nowMs - last < minIntervalMs)) return false
        highWaterDp = upwardDp
        lastAtMs = nowMs
        return enabled()
    }
}
