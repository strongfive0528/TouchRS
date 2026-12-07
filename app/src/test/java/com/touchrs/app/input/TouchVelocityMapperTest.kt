package com.touchrs.app.input

import com.touchrs.app.model.InputParams
import com.touchrs.app.model.ResponseCurve
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TouchVelocityMapperTest {

    private val linearParams = InputParams(
        sensitivity = 1.0f,
        minVelocityDpPerSec = 50f,
        maxVelocityDpPerSec = 1050f,
        responseCurve = ResponseCurve.LINEAR,
        curveExponent = 1.0f,
        smoothingAlpha = 1.0f,
        idleZeroTimeoutMs = 40L,
    )

    @Test
    fun `direction matches drag direction and full speed saturates`() {
        val mapper = TouchVelocityMapper()
        mapper.onTouchDown(0f, 0f, 1000L)

        // Move right by 105 dp in 0.1 s -> 1050 dp/s => rx = +1.0, ry = 0.0
        val outRight = mapper.onTouchSample(
            xPx = 210f,
            yPx = 0f,
            timeMs = 1100L,
            density = 2.0f,
            params = linearParams,
        )
        assertEquals(1.0f, outRight.rx, 0.02f)
        assertEquals(0.0f, outRight.ry, 0.02f)
        assertEquals(32767, outRight.toShortX())

        // Move down-left diagonally at ~550 dp/s => negative rx, positive ry
        mapper.onTouchDown(500f, 500f, 2000L)
        val outDiag = mapper.onTouchSample(
            xPx = 420f, // -40 dp
            yPx = 580f, // +40 dp -> hypot = 56.57 dp in 0.1s -> 565.7 dp/s
            timeMs = 2100L,
            density = 2.0f,
            params = linearParams,
        )
        assertTrue("Expected negative rx, got ${outDiag.rx}", outDiag.rx < -0.2f)
        assertTrue("Expected positive ry, got ${outDiag.ry}", outDiag.ry > 0.2f)
        assertEquals(-outDiag.rx, outDiag.ry, 0.02f)
    }

    @Test
    fun `below deadzone velocity produces zero`() {
        val mapper = TouchVelocityMapper()
        mapper.onTouchDown(0f, 0f, 1000L)
        // 2 dp in 0.1s = 20 dp/s < 50 dp/s deadzone
        val out = mapper.onTouchSample(
            xPx = 4f,
            yPx = 0f,
            timeMs = 1100L,
            density = 2.0f,
            params = linearParams,
        )
        assertEquals(0f, out.rx, 0.0001f)
        assertEquals(0f, out.ry, 0.0001f)
    }

    @Test
    fun `idle timeout and touch up reliably zero stick`() {
        val mapper = TouchVelocityMapper()
        mapper.onTouchDown(0f, 0f, 1000L)
        val moving = mapper.onTouchSample(
            xPx = 150f,
            yPx = 0f,
            timeMs = 1050L,
            density = 2.0f,
            params = linearParams,
        )
        assertTrue(moving.rx > 0.5f)

        // Before idle timeout -> still non-zero
        val stillActive = mapper.checkIdle(1070L, linearParams)
        assertTrue(stillActive.rx > 0.5f)

        // At/after idle timeout -> reliably zeroed
        val zeroedIdle = mapper.checkIdle(1095L, linearParams)
        assertTrue(zeroedIdle.isZero)

        // Move again then lift finger -> immediately zeroed
        val movingAgain = mapper.onTouchSample(
            xPx = 300f,
            yPx = 0f,
            timeMs = 1120L,
            density = 2.0f,
            params = linearParams,
        )
        assertTrue(movingAgain.rx > 0.5f)
        assertTrue(mapper.onTouchUp().isZero)
    }

    @Test
    fun `invert flags flip output signs`() {
        val mapper = TouchVelocityMapper()
        val inverted = linearParams.copy(invertX = true, invertY = true)
        mapper.onTouchDown(0f, 0f, 1000L)
        val out = mapper.onTouchSample(
            xPx = 100f,
            yPx = 100f,
            timeMs = 1050L,
            density = 2.0f,
            params = inverted,
        )
        assertTrue(out.rx < 0f)
        assertTrue(out.ry < 0f)
    }
}
