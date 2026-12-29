package com.wifiscope.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanThrottlerTest {

    @Test
    fun foregroundQuotaIsFourPerTwoMinutes() {
        var now = 0L
        val throttler = ScanThrottler(clock = { now })
        assertEquals(4, throttler.quotaPerWindow)
        assertEquals(120_000L, throttler.windowMillis)

        repeat(4) { assertTrue("acquire $it", throttler.tryAcquire()) }
        assertFalse(throttler.tryAcquire())
        assertEquals(0, throttler.remaining())
        assertEquals(120_000L, throttler.retryAfterMillis())
    }

    @Test
    fun slotsReturnAfterTheWindowSlides() {
        var now = 0L
        val throttler = ScanThrottler(clock = { now })
        repeat(4) { throttler.tryAcquire() }

        now = 60_000L
        assertFalse(throttler.canRequest())

        now = 120_001L
        assertTrue(throttler.canRequest())
        assertEquals(4, throttler.remaining())
        assertEquals(0L, throttler.retryAfterMillis())
    }

    @Test
    fun retryAfterShrinksAsTheOldestRequestAges() {
        var now = 0L
        val throttler = ScanThrottler(clock = { now })
        throttler.tryAcquire(now = 0L)
        throttler.tryAcquire(now = 1_000L)
        throttler.tryAcquire(now = 2_000L)
        throttler.tryAcquire(now = 3_000L)
        now = 63_000L
        // oldest request at t=0 frees up at t=120000
        assertEquals(57_000L, throttler.retryAfterMillis())
    }

    @Test
    fun resetClearsHistory() {
        val throttler = ScanThrottler()
        repeat(4) { throttler.tryAcquire() }
        throttler.reset()
        assertEquals(4, throttler.remaining())
    }

    @Test
    fun minimumAutoIntervalRespectsTheQuota() {
        assertEquals(30_000L, ScanThrottler.MIN_AUTO_INTERVAL_MILLIS)
        assertEquals(7, ScanThrottler.allowedIntervalsMillis().size)
        assertTrue(ScanThrottler.allowedIntervalsMillis().contains(30_000L))
    }
}

class RssiSmootherTest {

    private fun sample(rssi: Int, bssid: String = "AA:BB:CC:00:00:01") =
        com.wifiscope.app.TestFixtures.ap(bssid = bssid, rssi = rssi)

    @Test
    fun windowOfOneIsPassThrough() {
        val smoother = RssiSmoother(1)
        assertEquals(-50, smoother.apply(listOf(sample(-50))).first().rssi)
        assertEquals(-70, smoother.apply(listOf(sample(-70))).first().rssi)
    }

    @Test
    fun windowOfTwoAveragesConsecutiveScans() {
        val smoother = RssiSmoother(2)
        assertEquals(-50, smoother.apply(listOf(sample(-50))).first().rssi)
        // (1 * -50 + -60) / 2 = -55
        assertEquals(-55, smoother.apply(listOf(sample(-60))).first().rssi)
        // (1 * -55 + -65) / 2 = -60
        assertEquals(-60, smoother.apply(listOf(sample(-65))).first().rssi)
    }

    @Test
    fun disappearingAccessPointsAreDropped() {
        val smoother = RssiSmoother(2)
        smoother.apply(listOf(sample(-50)))
        smoother.apply(emptyList())
        assertNotNull(smoother.smoothedOf("AA:BB:CC:00:00:01"))
        smoother.apply(emptyList())
        smoother.apply(emptyList())
        assertNull(smoother.smoothedOf("AA:BB:CC:00:00:01"))
    }

    @Test
    fun windowFollowsScanSpeed() {
        assertEquals(4, RssiSmoother.windowForInterval(1_000L))
        assertEquals(3, RssiSmoother.windowForInterval(3_000L))
        assertEquals(2, RssiSmoother.windowForInterval(7_000L))
        assertEquals(1, RssiSmoother.windowForInterval(30_000L))
    }
}
