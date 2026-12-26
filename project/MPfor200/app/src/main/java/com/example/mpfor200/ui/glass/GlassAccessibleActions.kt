package com.example.mpfor200.ui.glass

/** Pure decision shared by semantic and keyboard actions; the pointer path remains separate. */
internal fun glassSwitchAction(
    checked: Boolean,
    enabled: Boolean,
    pointerActive: Boolean
): Boolean? = if (enabled && !pointerActive) !checked else null

internal fun glassSliderAction(
    current: Float,
    requested: Float,
    range: ClosedFloatingPointRange<Float>,
    enabled: Boolean,
    pointerActive: Boolean
): Float? {
    if (!enabled || pointerActive || !current.isFinite() || !requested.isFinite() ||
        !range.start.isFinite() || !range.endInclusive.isFinite() || range.start > range.endInclusive
    ) return null
    val target = requested.coerceIn(range.start, range.endInclusive)
    return target.takeIf { it != current }
}
