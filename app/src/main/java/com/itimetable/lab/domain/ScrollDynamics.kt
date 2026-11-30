package com.itimetable.lab.domain

import kotlin.math.abs
import kotlin.math.exp

/** Time based motion, independent of display refresh rate. Units are pixels and seconds. */
object ScrollDynamics {
    private const val drag = 4.2

    fun velocity(initial: Float, seconds: Float): Float =
        (initial * exp(-drag * seconds.coerceAtLeast(0f))).toFloat()

    fun distance(initial: Float, seconds: Float): Float =
        (initial / drag * (1 - exp(-drag * seconds.coerceAtLeast(0f)))).toFloat()

    fun rubber(distance: Float, viewport: Float): Float {
        val size = viewport.coerceAtLeast(1f)
        val result = size * .55f * abs(distance) / (size + .55f * abs(distance))
        return if (distance < 0) -result else result
    }

    fun pullForOffset(offset: Float, viewport: Float): Float {
        val size = viewport.coerceAtLeast(1f)
        val visible = abs(offset).coerceAtMost(size * .95f)
        val distance = visible * size / (.55f * (size - visible))
        return if (offset < 0) -distance else distance
    }

    fun spring(initial: Float, seconds: Float): Float {
        val t = seconds.coerceAtLeast(0f)
        return (initial * (1 + 18 * t) * exp(-18.0 * t)).toFloat()
    }
}
