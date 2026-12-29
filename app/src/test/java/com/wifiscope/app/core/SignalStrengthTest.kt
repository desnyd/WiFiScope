package com.wifiscope.app.core

import com.wifiscope.app.data.model.Band
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SignalStrengthTest {

    @Test
    fun levelFormulaMatchesAosp() {
        // WifiManager.calculateSignalLevel: MIN_RSSI = -100, MAX_RSSI = -55, linear, truncated.
        assertEquals(0, SignalStrength.calculateSignalLevel(-100, 5))
        assertEquals(0, SignalStrength.calculateSignalLevel(-120, 5))
        assertEquals(4, SignalStrength.calculateSignalLevel(-55, 5))
        assertEquals(4, SignalStrength.calculateSignalLevel(-20, 5))
        assertEquals(3, SignalStrength.calculateSignalLevel(-60, 5))
        assertEquals(2, SignalStrength.calculateSignalLevel(-75, 5))
        assertEquals(1, SignalStrength.calculateSignalLevel(-88, 5))
        assertEquals(0, SignalStrength.calculateSignalLevel(-99, 5))
    }

    @Test
    fun barsAreCappedAndNeverNegative() {
        assertEquals(4, SignalStrength.bars(-30))
        assertEquals(0, SignalStrength.bars(-100))
        assertTrue(SignalStrength.bars(-70) in 0..4)
    }

    @Test
    fun percentMapping() {
        assertEquals(0, SignalStrength.percent(-100))
        assertEquals(100, SignalStrength.percent(-30))
        assertEquals(100, SignalStrength.percent(-10))
        assertEquals(50, SignalStrength.percent(-65))
    }

    @Test
    fun qualityBands() {
        assertEquals(SignalQuality.EXCELLENT, SignalQuality.of(-45))
        assertEquals(SignalQuality.GOOD, SignalQuality.of(-55))
        assertEquals(SignalQuality.FAIR, SignalQuality.of(-65))
        assertEquals(SignalQuality.POOR, SignalQuality.of(-75))
        assertEquals(SignalQuality.UNUSABLE, SignalQuality.of(-95))
    }

    @Test
    fun colorKeysAreMonotonic() {
        assertEquals("strong", SignalStrength.colorKey(-40))
        assertEquals("medium", SignalStrength.colorKey(-65))
        assertEquals("weak", SignalStrength.colorKey(-75))
        assertEquals("dead", SignalStrength.colorKey(-95))
    }

    @Test
    fun interferenceWeightIsNormalised() {
        assertEquals(0.0, SignalStrength.interferenceWeight(-100), 0.0001)
        assertEquals(1.0, SignalStrength.interferenceWeight(-30), 0.0001)
        assertEquals(0.5, SignalStrength.interferenceWeight(-65), 0.0001)
    }

    @Test
    fun noiseSanity() {
        assertEquals(-95, SignalStrength.validNoise(-95))
        assertNull(SignalStrength.validNoise(0))
        assertNull(SignalStrength.validNoise(null))
        assertNull(SignalStrength.validNoise(-40))
    }

    @Test
    fun standardDeviation() {
        assertEquals(0.0, SignalStrength.standardDeviation(emptyList()), 0.0001)
        assertEquals(0.0, SignalStrength.standardDeviation(listOf(-50)), 0.0001)
        assertEquals(0.0, SignalStrength.standardDeviation(listOf(-50, -50, -50)), 0.0001)
        assertEquals(1.0, SignalStrength.standardDeviation(listOf(-50, -51, -52)), 0.0001)
    }
}

class DistanceEstimatorTest {

    private val params = DistanceEstimator.Params()

    @Test
    fun empiricalModelGivesOneMetreAtReferenceRssi() {
        val distance = DistanceEstimator.estimate(-41, 2437, Band.TWO_GHZ, params)
        assertEquals(1.0, distance!!, 0.0001)
    }

    @Test
    fun distanceGrowsAsSignalDrops() {
        val near = DistanceEstimator.estimate(-50, 2437, Band.TWO_GHZ, params)!!
        val far = DistanceEstimator.estimate(-80, 2437, Band.TWO_GHZ, params)!!
        assertTrue("near=$near far=$far", far > near)
        // 30 dB difference with n = 2.9 -> 10^(30/29) ~ 10.8x
        val ratio = DistanceEstimator.estimate(-71, 2437, Band.TWO_GHZ, params)!! /
            DistanceEstimator.estimate(-41, 2437, Band.TWO_GHZ, params)!!
        assertEquals(10.83, ratio, 0.05)
    }

    @Test
    fun higherBandExponentShortensRangeForSameRssi() {
        val at2g = DistanceEstimator.estimate(-70, 2437, Band.TWO_GHZ, params)!!
        val at6g = DistanceEstimator.estimate(-70, 5955, Band.SIX_GHZ, params)!!
        assertTrue("2G=$at2g 6G=$at6g", at6g < at2g)
    }

    @Test
    fun freeSpaceModelIsMonotonicAndBounded() {
        val near = DistanceEstimator.estimate(-40, 2437, Band.TWO_GHZ, params.copy(model = DistanceEstimator.Model.FREE_SPACE))!!
        val far = DistanceEstimator.estimate(-80, 2437, Band.TWO_GHZ, params.copy(model = DistanceEstimator.Model.FREE_SPACE))!!
        assertTrue(far > near)
        assertTrue(far <= params.maxMeters)
    }

    @Test
    fun disabledModelReturnsNull() {
        assertNull(DistanceEstimator.estimate(-50, 2437, Band.TWO_GHZ, params.copy(model = DistanceEstimator.Model.DISABLED)))
    }

    @Test
    fun formatting() {
        assertEquals("", DistanceEstimator.format(null))
        assertEquals("~1.0 m", DistanceEstimator.format(1.0))
        assertEquals("~42 m", DistanceEstimator.format(42.2))
        assertEquals("> 500 m", DistanceEstimator.format(900.0))
    }

    @Test
    fun expectedRssiIsInverseOfDistance() {
        // 10 m with n = 2.9 -> -41 - 29 = -70 dBm
        assertEquals(-70, DistanceEstimator.expectedRssi(10.0, Band.TWO_GHZ, params))
        assertEquals(-41, DistanceEstimator.expectedRssi(1.0, Band.TWO_GHZ, params))
    }

    @Test
    fun freeSpacePathLossReference() {
        // 100 m at 2437 MHz: 20log10(0.1) + 20log10(2437) + 32.44 ~ 80.2 dB
        assertEquals(80.2, DistanceEstimator.freeSpacePathLossDb(100.0, 2437), 0.2)
        assertEquals(0.0, DistanceEstimator.freeSpacePathLossDb(0.0, 2437), 0.0001)
    }
}
