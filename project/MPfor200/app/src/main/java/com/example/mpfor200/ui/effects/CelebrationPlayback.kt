package com.example.mpfor200.ui.effects

import com.example.mpfor200.agent.consent.ConsentAuthUiNotice
import kotlin.math.PI
import kotlin.math.sin

internal const val CELEBRATION_PLAYBACK_DURATION_MS = 3500L
internal const val CELEBRATION_PARTICLE_COUNT = 56
private const val CELEBRATION_HANDOFF_GAP_MS = 1000L

/** The current overlay owner is an opaque process-local identity, never an Activity or view. */
internal data class CelebrationPlaybackFrame(
    val owner: Any,
    val elapsedMs: Long,
    val progress: Float,
    val reducedMotion: Boolean
) {
    override fun toString() = "CelebrationPlaybackFrame(redacted)"
}

/**
 * Display-only process-local playback. The Android host supplies real, current lifecycle
 * bookkeeping, an opaque sole resumed owner, the actual redacted auth notice, and monotonic time.
 * It alone decides which destination may receive a transfer. Neither a frame nor an owner
 * is an action receipt, permission or a way to replay a completed business operation.
 */
internal class CelebrationPlayback {
    private val lock = Any()
    private class Active(
        val notice: ConsentAuthUiNotice,
        var owner: Any,
        val startedAtMs: Long,
        val reducedMotion: Boolean,
        var detachedAtMs: Long? = null
    )
    private var active: Active? = null
    private var lastNowMs = -1L

    private fun observeClock(nowMs: Long): Boolean {
        if (nowMs < 0L || nowMs < lastNowMs) {
            active = null
            return false
        }
        lastNowMs = nowMs
        return true
    }

    /**
     * The real mounted source host must be the actual sole resumed owner. Consume even
     * a late/mismatched/overlapping pulse: it must never restart on a later route.
     * A second real completion cannot cut off an already playing current celebration.
     */
    fun start(pulse: SuccessCelebrationPulse,actualNotice: ConsentAuthUiNotice?,owner: Any,
              nowMs: Long,reducedMotion: Boolean): Boolean = synchronized(lock) {
        val unused = pulse.consumeDisplay()
        if (!observeClock(nowMs)) return@synchronized false
        val prior = active
        if (prior != null && (actualNotice !== prior.notice || actualNotice?.terminal != false ||
            nowMs - prior.startedAtMs >= CELEBRATION_PLAYBACK_DURATION_MS ||
            prior.detachedAtMs?.let { nowMs - it > CELEBRATION_HANDOFF_GAP_MS } == true)) active = null
        if (!unused || actualNotice == null || actualNotice.terminal ||
            pulse.displayNotice !== actualNotice || active != null) return@synchronized false
        active = Active(actualNotice,owner,nowMs,reducedMotion)
        true
    }

    /**
     * The same animation may cross a real short pause/resume to another allowed in-app
     * Activity. No owner is displayed during this gap; elapsed time is not reset.
     * True background, ambiguity, notice changes, same-owner resume or an unobserved
     * owner replacement permanently discard the old display. The host clears on any
     * disallowed route, secure window or destroyed current owner.
     */
    fun reconcile(nowMs: Long,currentNotice: ConsentAuthUiNotice?,startedCount: Int,
                  resumedCount: Int,soleResumedOwner: Any?): CelebrationPlaybackFrame? = synchronized(lock) {
        if (!observeClock(nowMs)) return@synchronized null
        val run = active ?: return@synchronized null
        fun drop(): CelebrationPlaybackFrame? { active = null; return null }
        val elapsed = nowMs - run.startedAtMs
        if (elapsed < 0L || elapsed >= CELEBRATION_PLAYBACK_DURATION_MS ||
            currentNotice !== run.notice || currentNotice?.terminal != false ||
            startedCount < 1 || resumedCount !in 0..1 || resumedCount > startedCount ||
            (resumedCount == 0 && soleResumedOwner != null) ||
            (resumedCount == 1 && soleResumedOwner == null)) return@synchronized drop()
        if (resumedCount == 0) {
            val gap = run.detachedAtMs
            if (gap == null) run.detachedAtMs = nowMs
            else if (nowMs - gap > CELEBRATION_HANDOFF_GAP_MS) return@synchronized drop()
            return@synchronized null
        }
        val owner = soleResumedOwner ?: return@synchronized drop()
        val gap = run.detachedAtMs
        if (gap != null) {
            if (owner === run.owner || nowMs - gap > CELEBRATION_HANDOFF_GAP_MS)
                return@synchronized drop()
            run.owner = owner
            run.detachedAtMs = null
        } else if (owner !== run.owner) {
            // A mere equal-looking or substituted owner is not evidence of a real handoff.
            return@synchronized drop()
        }
        CelebrationPlaybackFrame(run.owner,elapsed,elapsed.toFloat()/CELEBRATION_PLAYBACK_DURATION_MS,
            run.reducedMotion)
    }

    fun hasActive(): Boolean = synchronized(lock) { active != null }

    fun clear() = synchronized(lock) { active = null }
}

/** Deterministic screen-normalized falling confetti; no randomness, business state or fake progress. */
internal data class CelebrationParticle(val x: Float,val y: Float,val angle: Float,val alpha: Float)

/** Particles start above the root and descend monotonically, with independently delayed lanes. */
internal fun celebrationParticle(index: Int,progress: Float): CelebrationParticle? {
    if (index !in 0 until CELEBRATION_PARTICLE_COUNT || !progress.isFinite() || progress !in 0f..1f)
        return null
    val delay = ((index * 83) % 681).toFloat() / CELEBRATION_PLAYBACK_DURATION_MS
    if (progress < delay) return null
    val t = ((progress - delay) / (1f - delay)).coerceIn(0f,1f)
    val lane = ((index * 37) % CELEBRATION_PARTICLE_COUNT + 0.5f) / CELEBRATION_PARTICLE_COUNT
    val sway = sin((index * 0.79 + t * (1.3 + index % 3) * PI)).toFloat() *
        (0.022f + 0.008f * (index % 4)) * t
    val x = (lane + sway).coerceIn(0.015f,0.985f)
    val y = -0.035f + 1.14f * (0.65f*t + 0.35f*t*t)
    val angle = (index * 47f + (if (index % 2 == 0) 1f else -1f) * (250f + 35f*(index % 5))*t) % 360f
    val alpha = minOf(1f,t/0.07f,(1f-t)/0.18f).coerceIn(0f,1f)
    return CelebrationParticle(x,y,angle,alpha)
}
