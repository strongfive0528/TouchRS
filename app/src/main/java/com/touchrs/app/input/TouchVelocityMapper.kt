package com.touchrs.app.input

import com.touchrs.app.model.InputParams
import kotlin.math.hypot

/**
 * Maps 2D finger movement velocity (first derivative of touch position) to right-stick deflection.
 *
 * Pure Kotlin (no Android framework dependency) so it is deterministic and fully JVM-testable.
 */
class TouchVelocityMapper {

    private var touching = false
    private var lastXPx = 0f
    private var lastYPx = 0f
    private var lastSampleTimeMs = 0L
    private var lastMoveTimeMs = 0L

    private var hasVelocity = false
    private var emaVxDpPerSec = 0f
    private var emaVyDpPerSec = 0f

    var currentOutput: StickOutput = StickOutput.ZERO
        private set

    fun onTouchDown(xPx: Float, yPx: Float, timeMs: Long): StickOutput {
        touching = true
        lastXPx = xPx
        lastYPx = yPx
        lastSampleTimeMs = timeMs
        lastMoveTimeMs = timeMs
        hasVelocity = false
        emaVxDpPerSec = 0f
        emaVyDpPerSec = 0f
        currentOutput = StickOutput.ZERO
        return currentOutput
    }

    /**
     * Ingests a single touch sample (historical or current) and returns the updated right-stick output.
     */
    fun onTouchSample(
        xPx: Float,
        yPx: Float,
        timeMs: Long,
        density: Float,
        params: InputParams,
    ): StickOutput {
        if (!touching) {
            return onTouchDown(xPx, yPx, timeMs)
        }
        val dtMs = timeMs - lastSampleTimeMs
        if (dtMs <= 0L) {
            return currentOutput
        }

        val safeDensity = density.coerceAtLeast(0.5f)
        val dxDp = (xPx - lastXPx) / safeDensity
        val dyDp = (yPx - lastYPx) / safeDensity
        val dtSec = dtMs / 1000f

        lastXPx = xPx
        lastYPx = yPx
        lastSampleTimeMs = timeMs

        // Ignore sub-pixel noise while still updating sample timestamp
        if (dxDp == 0f && dyDp == 0f) {
            return checkIdle(timeMs, params)
        }

        lastMoveTimeMs = timeMs
        val instVx = dxDp / dtSec
        val instVy = dyDp / dtSec

        val alpha = params.smoothingAlpha.coerceIn(0.1f, 1.0f)
        if (!hasVelocity || dtMs > RESEED_GAP_MS) {
            emaVxDpPerSec = instVx
            emaVyDpPerSec = instVy
            hasVelocity = true
        } else {
            emaVxDpPerSec += (instVx - emaVxDpPerSec) * alpha
            emaVyDpPerSec += (instVy - emaVyDpPerSec) * alpha
        }

        currentOutput = mapVelocityToStick(emaVxDpPerSec, emaVyDpPerSec, params)
        return currentOutput
    }

    /**
     * Called periodically (e.g. every 16ms) while finger is down to guarantee zeroing when movement stops.
     */
    fun checkIdle(nowMs: Long, params: InputParams): StickOutput {
        if (!touching) {
            currentOutput = StickOutput.ZERO
            return currentOutput
        }
        val idleMs = nowMs - lastMoveTimeMs
        val timeout = params.idleZeroTimeoutMs.coerceAtLeast(16L)
        if (idleMs >= timeout) {
            hasVelocity = false
            emaVxDpPerSec = 0f
            emaVyDpPerSec = 0f
            currentOutput = StickOutput.ZERO
        }
        return currentOutput
    }

    fun onTouchUp(): StickOutput = reset()

    fun reset(): StickOutput {
        touching = false
        hasVelocity = false
        emaVxDpPerSec = 0f
        emaVyDpPerSec = 0f
        lastSampleTimeMs = 0L
        lastMoveTimeMs = 0L
        currentOutput = StickOutput.ZERO
        return currentOutput
    }

    private fun mapVelocityToStick(vx: Float, vy: Float, params: InputParams): StickOutput {
        val speed = hypot(vx, vy)
        val minVel = params.minVelocityDpPerSec.coerceAtLeast(0f)
        val maxVel = params.maxVelocityDpPerSec.coerceAtLeast(minVel + 20f)

        if (speed <= minVel || speed <= 1e-4f) {
            return StickOutput(0f, 0f, speed)
        }

        val normalizedSpeed = ((speed - minVel) / (maxVel - minVel)).coerceIn(0f, 1f)
        val curved = params.responseCurve.evaluate(normalizedSpeed, params.curveExponent)
        val deflection = (curved * params.sensitivity.coerceIn(0.1f, 4.0f)).coerceIn(0f, 1f)

        val dirX = vx / speed
        val dirY = vy / speed
        val signX = if (params.invertX) -1f else 1f
        val signY = if (params.invertY) -1f else 1f

        val rx = (dirX * deflection * signX).coerceIn(-1f, 1f)
        val ry = (dirY * deflection * signY).coerceIn(-1f, 1f)
        return StickOutput(rx, ry, speed)
    }

    companion object {
        private const val RESEED_GAP_MS = 60L
    }
}
