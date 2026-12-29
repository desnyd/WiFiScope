package com.wifiscope.app.core

import com.wifiscope.app.data.model.Band
import com.wifiscope.app.data.model.ChannelWidth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WifiChannelsTest {

    @Test
    fun twoGHzTableRoundTrips() {
        for (channel in 1..13) {
            val frequency = WifiChannels.frequencyOf(channel, Band.TWO_GHZ)
            assertTrue("$channel -> $frequency", frequency in 2412..2472)
            assertEquals("round trip $channel", channel, WifiChannels.channelOf(frequency))
        }
        assertEquals(2412, WifiChannels.frequencyOf(1, Band.TWO_GHZ))
        assertEquals(2472, WifiChannels.frequencyOf(13, Band.TWO_GHZ))
        assertEquals(2484, WifiChannels.frequencyOf(14, Band.TWO_GHZ))
        assertEquals(14, WifiChannels.channelOf(2484))
    }

    @Test
    fun fiveGHzTableRoundTrips() {
        for (channel in WifiChannels.CHANNELS_5GHZ) {
            val frequency = WifiChannels.frequencyOf(channel, Band.FIVE_GHZ)
            assertTrue("$channel -> $frequency", frequency in 5080..5890)
            assertEquals("round trip $channel", channel, WifiChannels.channelOf(frequency))
        }
        assertEquals(5180, WifiChannels.frequencyOf(36, Band.FIVE_GHZ))
        assertEquals(5720, WifiChannels.frequencyOf(144, Band.FIVE_GHZ))
    }

    @Test
    fun sixGhzTableRoundTrips() {
        assertEquals(1, WifiChannels.CHANNELS_6GHZ.first())
        assertEquals(233, WifiChannels.CHANNELS_6GHZ.last())
        // 6 GHz numbers channels 1, 5, 9 ... 233 in 4-step numbering -> (233-1)/4 + 1 slots.
        assertEquals(59, WifiChannels.CHANNELS_6GHZ.size)
        for (channel in WifiChannels.CHANNELS_6GHZ) {
            val frequency = WifiChannels.frequencyOf(channel, Band.SIX_GHZ)
            assertEquals("round trip $channel", channel, WifiChannels.channelOf(frequency))
            assertEquals(Band.SIX_GHZ, WifiChannels.bandOf(frequency))
        }
        assertEquals(5955, WifiChannels.frequencyOf(1, Band.SIX_GHZ))
        assertEquals(7115, WifiChannels.frequencyOf(233, Band.SIX_GHZ))
    }

    @Test
    fun bandDetection() {
        assertEquals(Band.TWO_GHZ, WifiChannels.bandOf(2412))
        assertEquals(Band.TWO_GHZ, WifiChannels.bandOf(2484))
        assertEquals(Band.FIVE_GHZ, WifiChannels.bandOf(5180))
        assertEquals(Band.FIVE_GHZ, WifiChannels.bandOf(5924))
        assertEquals(Band.SIX_GHZ, WifiChannels.bandOf(5925))
        assertEquals(Band.SIX_GHZ, WifiChannels.bandOf(7115))
        assertEquals(Band.UNKNOWN, WifiChannels.bandOf(0))
        assertEquals(0, WifiChannels.channelOf(0))
    }

    @Test
    fun centreFrequencyForEveryWidth() {
        assertEquals(2437, WifiChannels.centerFrequency(2437, 0, 0, ChannelWidth.W20))
        // 40 MHz: the driver may report either the true centre or the extension segment.
        assertEquals(2422, WifiChannels.centerFrequency(2412, 2422, 0, ChannelWidth.W40))
        assertEquals(2422, WifiChannels.centerFrequency(2412, 2432, 0, ChannelWidth.W40))
        assertEquals(5210, WifiChannels.centerFrequency(5180, 5210, 0, ChannelWidth.W80))
        assertEquals(5250, WifiChannels.centerFrequency(5180, 5250, 0, ChannelWidth.W160))
        // Contiguous 160/320 MHz: centerFreq0 may only describe the primary half
        assertEquals(5250, WifiChannels.centerFrequency(5180, 5210, 5250, ChannelWidth.W160))
        assertEquals(6105, WifiChannels.centerFrequency(5955, 6025, 6105, ChannelWidth.W320))
        // 80+80 MHz: the segment with the primary channel, never the unused gap in between
        assertEquals(5210, WifiChannels.centerFrequency(5180, 5210, 5530, ChannelWidth.W160))
        assertEquals(5530, WifiChannels.centerFrequency(5500, 5210, 5530, ChannelWidth.W160))
    }

    @Test
    fun coveredChannelsMatchSpectrum() {
        assertEquals(listOf(1, 5), WifiChannels.coveredChannels(2422, ChannelWidth.W40))
        assertEquals(listOf(36, 40, 44, 48), WifiChannels.coveredChannels(5210, ChannelWidth.W80))
        assertEquals(listOf(36), WifiChannels.coveredChannels(5180, ChannelWidth.W20))
        assertEquals(8, WifiChannels.coveredChannels(5250, ChannelWidth.W160).size)
    }

    @Test
    fun overlapMath() {
        assertEquals(20, WifiChannels.overlapMHz(5210, ChannelWidth.W80, 5180, ChannelWidth.W20))
        assertEquals(0, WifiChannels.overlapMHz(5770, ChannelWidth.W20, 5180, ChannelWidth.W20))
        assertEquals(60, WifiChannels.overlapMHz(5210, ChannelWidth.W80, 5230, ChannelWidth.W80))
        assertEquals(1.0, WifiChannels.overlapFraction(5180, ChannelWidth.W20, 5210, ChannelWidth.W80), 0.0001)
        assertTrue(WifiChannels.overlaps(2412, ChannelWidth.W20, 2417, ChannelWidth.W20))
        assertFalse(WifiChannels.overlaps(2412, ChannelWidth.W20, 2437, ChannelWidth.W20))
    }

    @Test
    fun widthFromPlatformConstants() {
        assertEquals(ChannelWidth.W20, WifiChannels.widthFromPlatformConstant(0))
        assertEquals(ChannelWidth.W40, WifiChannels.widthFromPlatformConstant(1))
        assertEquals(ChannelWidth.W80, WifiChannels.widthFromPlatformConstant(2))
        assertEquals(ChannelWidth.W160, WifiChannels.widthFromPlatformConstant(3))
        assertEquals(ChannelWidth.W160, WifiChannels.widthFromPlatformConstant(4))
        assertEquals(ChannelWidth.W320, WifiChannels.widthFromPlatformConstant(5))
    }

    @Test
    fun widthFallbackFromTokensAndGeometry() {
        assertEquals(
            ChannelWidth.W160,
            WifiChannels.widthFromGeometry(setOf("ESS", "VHT160", "160MHZ"), 5180, 5250, 0),
        )
        assertEquals(
            ChannelWidth.W80,
            WifiChannels.widthFromGeometry(setOf("ESS", "VHT80", "80MHZ"), 5180, 5210, 0),
        )
        assertEquals(
            ChannelWidth.W320,
            WifiChannels.widthFromGeometry(setOf("EHT320"), 5955, 6025, 0),
        )
        assertEquals(
            ChannelWidth.W160,
            WifiChannels.widthFromGeometry(emptySet(), 5180, 5250, 5570),
        )
        // No centre frequency information at all -> 20 MHz
        assertEquals(ChannelWidth.W20, WifiChannels.widthFromGeometry(emptySet(), 2412, 0, 0))
        // Geometry only: |primary - centre| == 10 for 40 MHz, 30 for 80 MHz
        assertEquals(ChannelWidth.W40, WifiChannels.widthFromGeometry(emptySet(), 2412, 2422, 0))
        assertEquals(ChannelWidth.W80, WifiChannels.widthFromGeometry(emptySet(), 5180, 5210, 0))
    }

    @Test
    fun dfsClassification() {
        assertFalse(WifiChannels.isDfsChannel(36))
        assertFalse(WifiChannels.isDfsChannel(149))
        assertTrue(WifiChannels.isDfsChannel(52))
        assertTrue(WifiChannels.isDfsChannel(64))
        assertTrue(WifiChannels.isDfsChannel(100))
        assertTrue(WifiChannels.isDfsChannel(144))
        assertFalse(WifiChannels.isDfsChannel(1))
    }

    @Test
    fun regulatoryLabelsArePresent() {
        assertTrue(WifiChannels.regulatoryLabel(36, Band.FIVE_GHZ).contains("U-NII"))
        assertTrue(WifiChannels.regulatoryLabel(1, Band.TWO_GHZ).contains("ISM"))
        assertTrue(WifiChannels.regulatoryLabel(14, Band.TWO_GHZ).contains("JP"))
        assertTrue(WifiChannels.regulatoryLabel(5, Band.SIX_GHZ).isNotEmpty())
    }

    @Test
    fun unknownFrequenciesDoNotCrash() {
        assertEquals(0, WifiChannels.channelOf(1234))
        assertEquals(0, WifiChannels.frequencyOf(99, Band.UNKNOWN))
        assertEquals(emptyList<Int>(), WifiChannels.channelsIn(Band.UNKNOWN))
    }

    @Test
    fun wifiStandardMapping() {
        assertEquals(WifiStandard.AX, WifiStandard.fromPlatformValue(6))
        assertEquals(WifiStandard.BE, WifiStandard.fromPlatformValue(8))
        assertEquals(WifiStandard.UNKNOWN, WifiStandard.fromPlatformValue(0))
        assertEquals(WifiStandard.UNKNOWN, WifiStandard.fromPlatformValue(42))
        assertEquals("ax", WifiStandard.badge(6))
        assertEquals("802.11ax", WifiStandard.AX.label)
    }
}
