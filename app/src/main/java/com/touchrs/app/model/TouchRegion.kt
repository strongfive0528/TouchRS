package com.touchrs.app.model

import android.graphics.Rect
import kotlinx.serialization.Serializable
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Normalized rectangular touch region in [0f..1f] screen coordinates.
 * Adapts automatically across resolutions and portrait/landscape orientations.
 */
@Serializable
data class TouchRegion(
    val left: Float = 0.50f,
    val top: Float = 0.12f,
    val right: Float = 0.96f,
    val bottom: Float = 0.88f,
) {
    val width: Float get() = (right - left).coerceAtLeast(MIN_SIZE)
    val height: Float get() = (bottom - top).coerceAtLeast(MIN_SIZE)

    fun normalized(): TouchRegion {
        val l = min(left, right).coerceIn(0f, 1f - MIN_SIZE)
        val t = min(top, bottom).coerceIn(0f, 1f - MIN_SIZE)
        val r = max(left, right).coerceIn(l + MIN_SIZE, 1f)
        val b = max(top, bottom).coerceIn(t + MIN_SIZE, 1f)
        return TouchRegion(l, t, r, b)
    }

    fun toPixelRect(screenWidth: Int, screenHeight: Int): Rect {
        val n = normalized()
        val l = (n.left * screenWidth).roundToInt().coerceIn(0, (screenWidth - 1).coerceAtLeast(0))
        val t = (n.top * screenHeight).roundToInt().coerceIn(0, (screenHeight - 1).coerceAtLeast(0))
        val r = (n.right * screenWidth).roundToInt().coerceIn(l + 1, screenWidth.coerceAtLeast(l + 1))
        val b = (n.bottom * screenHeight).roundToInt().coerceIn(t + 1, screenHeight.coerceAtLeast(t + 1))
        return Rect(l, t, r, b)
    }

    companion object {
        const val MIN_SIZE = 0.08f

        val RIGHT_HALF = TouchRegion(0.50f, 0.12f, 0.96f, 0.88f)
        val BOTTOM_RIGHT = TouchRegion(0.52f, 0.38f, 0.96f, 0.92f)
        val RIGHT_STRIP = TouchRegion(0.65f, 0.10f, 0.98f, 0.90f)
    }
}
