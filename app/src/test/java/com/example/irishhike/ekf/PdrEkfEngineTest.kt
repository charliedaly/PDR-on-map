package com.example.irishhike.ekf

import com.example.irishhike.data.EkfState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PdrEkfEngineTest {

    @Test
    fun `testStrideLengthAdaptsCorrectlyFromAlongTrackGpsInnovation`() {
        val ekf = PdrEkfEngine()

        val initialLat = 53.349805
        val initialLon = -6.260310
        ekf.onGpsFix(initialLat, initialLon, 3.0f, 1000L, 1000L)
        assertEquals(0.75, ekf.strideLength, 0.001)

        var t = 1000L
        repeat(12) {
            t += 600L
            ekf.onStepDetected(0.0, t)
        }

        val startY = ekf.stateY - 9.0
        val actualGpsY = startY + 7.5
        val latOffset = (actualGpsY - startY) / 111139.0
        ekf.onGpsFix(initialLat + latOffset, initialLon, 3.0f, 1000L, t + 100L)

        assertTrue("Stride length should decrease towards true 0.62m (was ${ekf.strideLength}m)", ekf.strideLength < 0.75)
        assertTrue("Stride length must stay above minimum limit", ekf.strideLength >= 0.45)
    }

    @Test
    fun `testCompassBiasAdaptsFromCrossTrackGpsDisplacement`() {
        val ekf = PdrEkfEngine()

        val initialLat = 53.349805
        val initialLon = -6.260310
        ekf.onGpsFix(initialLat, initialLon, 3.0f, 1000L, 1000L)
        assertEquals(0.0, ekf.compassBias, 0.001)

        val tiltedHeadingRad = Math.toRadians(345.0)
        var t = 1000L
        repeat(14) {
            t += 600L
            ekf.onStepDetected(tiltedHeadingRad, t)
        }

        val actualGpsDistM = 14 * 0.75
        val latOffset = actualGpsDistM / 111139.0
        ekf.onGpsFix(initialLat + latOffset, initialLon, 3.0f, 1000L, t + 100L)

        assertTrue("Compass bias should adjust to compensate tilt (was ${Math.toDegrees(ekf.compassBias)}°)", Math.toDegrees(ekf.compassBias) < 0.0)
    }

    @Test
    fun `testPredictAcceptsBothSingleAndDoubleArguments`() {
        val ekf = PdrEkfEngine()
        ekf.onGpsFix(53.349805, -6.260310, 3.0f, 1000L, 1000L)

        // Verifies both 1-arg and 2-arg predict calls link without NoSuchMethodError
        val state1 = ekf.predict(1.0)
        val state2 = ekf.predict(1.0, 2000L)

        assertTrue(state1.isInitializedWithGps)
        assertTrue(state2.isInitializedWithGps)
    }

    @Test
    fun `testStationaryPausesDoNotCorruptStrideOrBias`() {
        val ekf = PdrEkfEngine()
        ekf.onGpsFix(53.349805, -6.260310, 3.0f, 1000L, 1000L)

        val initialStride = ekf.strideLength
        val initialBias = ekf.compassBias

        var t = 1000L
        repeat(10) {
            t += 3000L
            val jitterLat = 53.349805 + ((it % 2) * 0.00002)
            ekf.onGpsFix(jitterLat, -6.260310, 4.0f, 3000L, t)
        }

        assertEquals("Stride length must not be corrupted during pauses", initialStride, ekf.strideLength, 0.0001)
        assertEquals("Compass bias must not be corrupted during pauses", initialBias, ekf.compassBias, 0.0001)
    }
}