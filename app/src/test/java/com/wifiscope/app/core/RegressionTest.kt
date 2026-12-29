package com.wifiscope.app.core

import com.wifiscope.app.TestFixtures
import com.wifiscope.app.data.Exporter
import com.wifiscope.app.data.model.Band
import com.wifiscope.app.data.model.ChannelWidth
import com.wifiscope.app.data.model.Cipher
import com.wifiscope.app.data.model.SecurityKind
import com.wifiscope.app.data.tools.PingParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RegressionTest {

    @Test
    fun disabledDistanceModelProducesNoNaN() {
        val params = DistanceEstimator.Params(model = DistanceEstimator.Model.DISABLED)
        assertTrue(Exporter.distances(listOf(TestFixtures.ap()), params).isEmpty())
        assertEquals("", DistanceEstimator.format(Double.NaN))
        assertEquals("", DistanceEstimator.format(null))
    }

    @Test
    fun sixGhzChannelsAreNeverDfs() {
        // 6 GHz channel 53 shares its number with a 5 GHz DFS channel.
        assertFalse(TestFixtures.ap(frequency = 6215).isDfs)
        assertTrue(TestFixtures.ap(frequency = 5260).isDfs)
        val advice = ChannelAdvisor.advise(Band.SIX_GHZ, emptyList(), null)
        assertTrue(advice.ranked.none { it.isDfs })
        assertTrue(advice.ranked.all { it.candidate })
    }

    @Test
    fun aospCapabilityStrings() {
        fun kind(capabilities: String) = CapabilityParser.parse(capabilities).kind
        assertEquals(SecurityKind.WPA3_PERSONAL, kind("[RSN-SAE-CCMP-128][ESS][MFPR][MFPC]"))
        assertEquals(SecurityKind.WPA3_TRANSITION, kind("[WPA2-PSK-CCMP-128][RSN-PSK+SAE-CCMP-128][ESS][MFPC]"))
        assertEquals(SecurityKind.WPA2_PERSONAL, kind("[WPA2-PSK-CCMP][RSN-PSK-CCMP][ESS][WPS]"))
        assertEquals(SecurityKind.WPA3_ENTERPRISE, kind("[RSN-EAP_SUITE_B_192-GCMP-256][ESS][MFPR][MFPC]"))
        assertEquals(SecurityKind.WPA3_ENTERPRISE, kind("[RSN-EAP/SHA256-CCMP-128][ESS][MFPR][MFPC]"))
        assertEquals(SecurityKind.WPA2_ENTERPRISE, kind("[RSN-EAP/SHA1+EAP/SHA256-CCMP-128][ESS][MFPC]"))
        assertEquals(SecurityKind.OWE, kind("[RSN-OWE-CCMP-128][ESS][MFPR][MFPC]"))
        assertEquals(SecurityKind.OPEN, kind("[RSN-OWE_TRANSITION-CCMP][ESS]"))

        val gcmp = CapabilityParser.parse("[RSN-SAE-CCMP+GCMP-256][ESS]").ciphers
        assertTrue(Cipher.GCMP256 in gcmp)
        assertFalse(Cipher.CCMP256 in gcmp)
    }

    @Test
    fun bondedCentresAndOddSixGhzChannel() {
        assertEquals(42, WifiChannels.channelOf(5210))
        assertEquals("36(42)", TestFixtures.wide5g().channelDisplay)
        assertEquals(2, WifiChannels.channelOf(5935))
        assertEquals(5935, WifiChannels.frequencyOf(2, Band.SIX_GHZ))
    }

    @Test
    fun splitSegmentsDoNotOccupyTheGap() {
        val split = TestFixtures.ap(frequency = 5180, width = ChannelWidth.W160, centerFreq0 = 5210, centerFreq1 = 5775)
        assertTrue(split.isDiscontinuous)
        assertEquals(listOf(36, 40, 44, 48, 149, 153, 157, 161), split.occupiedChannels)
        assertEquals(0.0, ChannelAdvisor.loadOf(100, Band.FIVE_GHZ, listOf(split)), 0.0)
        assertTrue(ChannelAdvisor.loadOf(149, Band.FIVE_GHZ, listOf(split)) > 0.0)

        val contiguous = TestFixtures.ap(frequency = 5180, width = ChannelWidth.W160, centerFreq0 = 5210, centerFreq1 = 5250)
        assertFalse(contiguous.isDiscontinuous)
        assertEquals(listOf(36, 40, 44, 48, 52, 56, 60, 64), contiguous.occupiedChannels)
    }

    @Test
    fun bondedBlocksFollowTheBandPlan() {
        assertEquals(listOf(149, 153), WifiChannels.bondedChannels(153, Band.FIVE_GHZ, ChannelWidth.W40))
        assertEquals(listOf(132, 136, 140, 144), WifiChannels.bondedChannels(140, Band.FIVE_GHZ, ChannelWidth.W80))
        assertTrue(WifiChannels.bondedChannels(132, Band.FIVE_GHZ, ChannelWidth.W160).isEmpty())
        assertTrue(WifiChannels.bondedChannels(233, Band.SIX_GHZ, ChannelWidth.W40).isEmpty())
    }

    @Test
    fun adviceStaysOnUsableChannelsAndWidths() {
        val quiet = ChannelAdvisor.advise(Band.FIVE_GHZ, emptyList(), null)
        assertEquals(36, quiet.bestChannel) // not channel 16, which exists in Japan only
        assertEquals(ChannelWidth.W80, quiet.suggestedWidth) // 160 MHz would need DFS channels
        val withDfs = ChannelAdvisor.advise(Band.FIVE_GHZ, emptyList(), null, AdvisorConfig(includeDfs = true))
        assertEquals(ChannelWidth.W160, withDfs.suggestedWidth)

        val six = ChannelAdvisor.advise(Band.SIX_GHZ, emptyList(), null)
        assertEquals(5, six.bestChannel)
        assertEquals(listOf(21, 37), six.alternativeChannels)
        // Channels 2 and 3 overlap channel 1 and are no real alternative to it.
        assertEquals(listOf(6, 11), ChannelAdvisor.advise(Band.TWO_GHZ, emptyList(), null).alternativeChannels)
    }

    @Test
    fun ssidsAreCaseSensitiveAndBandsAreNotMixed() {
        val aps = listOf(
            TestFixtures.ap(bssid = "AA:BB:CC:00:00:01", ssid = "Cafe"),
            TestFixtures.ap(bssid = "AA:BB:CC:00:00:02", ssid = "CAFE", capabilities = "[ESS]"),
        )
        assertEquals(2, ScoringEngine.networkGroups(aps).size)
        val unknownBand = ScoringEngine.analyze(listOf(TestFixtures.ap(frequency = 58320)), emptyMap(), null)
        assertTrue(unknownBand.channelAdvice.isEmpty())
    }

    @Test
    fun smootherConvergesToASteadySignal() {
        val smoother = RssiSmoother(4)
        smoother.apply(listOf(TestFixtures.ap(rssi = -52)))
        var last = 0
        repeat(20) { last = smoother.apply(listOf(TestFixtures.ap(rssi = -50))).first().rssi }
        assertEquals(-50, last)
    }

    @Test
    fun throttlerSurvivesTheClockBeingSetBack() {
        var now = 10_000_000L
        val throttler = ScanThrottler(clock = { now })
        repeat(4) { throttler.tryAcquire() }
        now = 1_000_000L
        assertEquals(120_000L, throttler.retryAfterMillis())
        now += 120_000L
        assertTrue(throttler.canRequest())
    }

    @Test
    fun ouiLinesWithLongPrefixes() {
        assertEquals("70B3D5123" to "Acme Ltd", OuiRepository.parseLine("70:B3:D5:12:30:00/36\tAcme\tAcme Ltd"))
        assertEquals("8C1F641" to "Acme", OuiRepository.parseLine("8C:1F:64:10:00:00/28\tAcme"))
        assertEquals("70B3D5123" to "Acme", OuiRepository.parseLine("70B3D5123 Acme"))
        assertEquals("001A11" to "Google", OuiRepository.parseLine("001A11     (base 16)\t\tGoogle"))
        assertEquals("001A11" to "Google", OuiRepository.parseLine("00:1A:11/24,Google"))
    }

    @Test
    fun csvNeutralisesFormulas() {
        assertEquals("'=1+1", Exporter.csvEscape("=1+1"))
        assertEquals("\"'@SUM(A1,A2)\"", Exporter.csvEscape("@SUM(A1,A2)"))
        assertEquals("-67", Exporter.csvEscape("-67"))
        assertEquals("Home", Exporter.csvEscape("Home"))
    }

    @Test
    fun legacyStandardAndDuplicatePingReplies() {
        assertEquals("802.11a/b/g", WifiStandard.fromPlatformValue(1).label)
        assertEquals(null, PingParser.replyTimeMs("64 bytes from 10.0.0.1: icmp_seq=1 ttl=64 time=3.1 ms (DUP!)"))
    }
}
