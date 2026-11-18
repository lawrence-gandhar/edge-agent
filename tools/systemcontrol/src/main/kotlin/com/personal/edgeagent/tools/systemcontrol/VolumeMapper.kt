package com.personal.edgeagent.tools.systemcontrol

import com.personal.edgeagent.domain.tools.VolumeRange
import kotlin.math.roundToInt

private const val PERCENT_MAX = 100

/** Percent to device volume index and back. Pure, so every edge case is unit-tested. */
object VolumeMapper {
    /** 0 % maps to the stream's minimum index, 100 % to its maximum; values outside 0-100 are clamped. */
    fun toIndex(percent: Int, range: VolumeRange): Int {
        val clamped = percent.coerceIn(0, PERCENT_MAX)
        return range.min + (clamped / PERCENT_MAX.toDouble() * (range.max - range.min)).roundToInt()
    }

    fun toPercent(index: Int, range: VolumeRange): Int {
        val span = range.max - range.min
        if (span <= 0) return 0
        return ((index - range.min).coerceIn(0, span) * PERCENT_MAX / span.toDouble()).roundToInt()
    }
}
