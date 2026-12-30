package com.example.mpfor200.camera.recipe

import java.util.Locale
import kotlin.math.roundToLong

/** A sensor reading from the current auto-exposure preview, never a shutter request. */
internal data class RecipeMetering private constructor(val iso: Int?, val exposureNs: Long?) {
    fun label(): String {
        val shutter = when {
            exposureNs == null -> "自动"
            exposureNs >= 100_000_000L -> String.format(Locale.ROOT,"%.2f s",exposureNs / 1e9)
            else -> "1/" + (1e9 / exposureNs).roundToLong() + " s"
        }
        return "快门 $shutter  ·  ISO " + (iso?.toString() ?: "自动")
    }

    companion object {
        fun fresh(frame: Long, appliedFrame: Long, ageMs: Long, iso: Int?, ns: Long?): RecipeMetering? {
            if (frame <= appliedFrame || ageMs !in 0L..2000L) return null
            val sensitivity = iso?.takeIf { it > 0 }
            val exposure = ns?.takeIf { it > 0L }
            if (sensitivity == null && exposure == null) return null
            return RecipeMetering(sensitivity,exposure)
        }
    }
}
