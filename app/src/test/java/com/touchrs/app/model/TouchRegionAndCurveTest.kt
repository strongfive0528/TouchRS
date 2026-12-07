package com.touchrs.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TouchRegionAndCurveTest {

    @Test
    fun `response curves are monotonic and bounded`() {
        ResponseCurve.entries.forEach { curve ->
            assertEquals(0f, curve.evaluate(0f, 1.5f), 0.0001f)
            assertEquals(1f, curve.evaluate(1f, 1.5f), 0.0001f)
            var prev = 0f
            for (i in 1..20) {
                val x = i / 20f
                val y = curve.evaluate(x, 1.6f)
                assertTrue("Curve $curve not monotonic at $x: $y < $prev", y >= prev - 1e-5f)
                assertTrue(y in 0f..1f)
                prev = y
            }
        }
    }

    @Test
    fun `touch region normalizes inverted coordinates and enforces minimum size`() {
        val inverted = TouchRegion(left = 0.8f, top = 0.9f, right = 0.2f, bottom = 0.1f).normalized()
        assertEquals(0.2f, inverted.left, 0.0001f)
        assertEquals(0.1f, inverted.top, 0.0001f)
        assertEquals(0.8f, inverted.right, 0.0001f)
        assertEquals(0.9f, inverted.bottom, 0.0001f)

        val tiny = TouchRegion(left = 0.5f, top = 0.5f, right = 0.501f, bottom = 0.501f).normalized()
        assertTrue(tiny.width >= TouchRegion.MIN_SIZE - 1e-4f)
        assertTrue(tiny.height >= TouchRegion.MIN_SIZE - 1e-4f)
    }
}
