package com.touchrs.app.input

import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Normalized right-stick output in [-1f..1f] along with speed telemetry.
 */
data class StickOutput(
    val rx: Float,
    val ry: Float,
    val velocityDpPerSec: Float = 0f,
) {
    val magnitude: Float get() = hypot(rx, ry).coerceIn(0f, 1f)
    val isZero: Boolean get() = rx == 0f && ry == 0f

    fun toShortX(): Int = (rx.coerceIn(-1f, 1f) * 32767f).roundToInt().coerceIn(-32768, 32767)
    fun toShortY(): Int = (ry.coerceIn(-1f, 1f) * 32767f).roundToInt().coerceIn(-32768, 32767)

    companion object {
        val ZERO = StickOutput(0f, 0f, 0f)
    }
}
