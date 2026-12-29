package com.wifiscope.app.core

import com.wifiscope.app.TestFixtures
import com.wifiscope.app.data.model.AdviceKind
import com.wifiscope.app.data.model.AdviceSeverity
import com.wifiscope.app.data.model.Band
import com.wifiscope.app.data.model.ChannelWidth
import com.wifiscope.app.data.model.ScoreGrade
import com.wifiscope.app.data.model.SignalSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnalysisTest {

    private fun twoG(channel: Int, rssi: Int, bssid: String, width: ChannelWidth = ChannelWidth.W20) =
        TestFixtures.ap(
            bssid = bssid,
            ssid = "net-$channel",
            frequency = WifiChannels.frequencyOf(channel, Band.TWO_GHZ),
            rssi = rssi,
            width = width,
        )

    @Test
    fun recommendsANonOverlappingChannelWhenOneIsBusy() {
        val busy = twoG(channel = 1, rssi = -30, bssid = "AA:BB:CC:00:00:01")
        val advice = ChannelAdvisor.advise(Band.TWO_GHZ, listOf(busy), currentBssid = null)

        assertTrue("best=${advice.bestChannel}", advice.bestChannel in listOf(6, 11))
        // ch1 is fully saturated (weight of a -30 dBm network is 1.0)
        assertTrue(advice.crowdedChannels.contains(1))
        // the recommendation must be clean
        val best = advice.ranked.first { it.channel == advice.bestChannel }
        assertEquals(0.0, best.load, 0.0001)
        assertEquals(ChannelWidth.W20, advice.suggestedWidth)
    }

    @Test
    fun wideBssLoadSpreadsAcrossItsChannels() {
        val wide = TestFixtures.wide5g(rssi = -40, primary = 5180, centerFreq0 = 5210)
        val advice = ChannelAdvisor.advise(Band.FIVE_GHZ, listOf(wide), currentBssid = null)

        // An 80 MHz BSS centred on 5210 covers 5170-5250, i.e. channels 36/40/44/48, and every one
        // of those 20 MHz slots therefore carries exactly the same share of its energy.
        val weight = SignalStrength.interferenceWeight(-40)
        val occupied = listOf(36, 40, 44, 48).map { channel -> advice.ranked.first { it.channel == channel } }
        occupied.forEach { entry ->
            assertEquals(1, entry.coChannelCount)
            assertEquals("load on ch${entry.channel}", weight, entry.load, 0.0001)
        }

        val ch52 = advice.ranked.first { it.channel == 52 }
        val ch149 = advice.ranked.first { it.channel == 149 }
        // 52 and 149 sit outside the 36-48 block, so they must be quiet
        assertEquals(0, ch52.coChannelCount)
        assertEquals(0.0, ch52.load, 0.0001)
        assertEquals(0.0, ch149.load, 0.0001)
        // best channel should not be inside the occupied block
        assertTrue(advice.bestChannel !in listOf(36, 40, 44, 48))
    }

    @Test
    fun dfsChannelsAreSkippedUnlessAllowed() {
        val advice = ChannelAdvisor.advise(Band.FIVE_GHZ, emptyList(), null, AdvisorConfig(includeDfs = false))
        assertTrue(advice.ranked.filter { it.channel in 52..64 }.all { !it.candidate })
        assertTrue(advice.bestChannel !in 52..64)
        assertTrue(advice.bestChannel !in 100..144)

        val withDfs = ChannelAdvisor.advise(Band.FIVE_GHZ, emptyList(), null, AdvisorConfig(includeDfs = true))
        assertTrue(withDfs.ranked.filter { it.channel in 52..64 }.all { it.candidate })
    }

    @Test
    fun emptyEnvironmentHasNoClearChannelFlagSet() {
        val advice = ChannelAdvisor.advise(Band.TWO_GHZ, emptyList(), null)
        assertEquals(0, advice.visibleBssCount)
        assertTrue(advice.ranked.isNotEmpty())
        // Nothing visible -> every channel is clear
        assertTrue(!advice.noClearChannel)
    }

    @Test
    fun scoreBreakdownSumsToTotal() {
        val ap = TestFixtures.ap(bssid = "AA:BB:CC:11:11:11", rssi = -45)
        val score = ScoringEngine.scoreOf(ap, listOf(ap), samples = null)
        assertEquals(
            score.securityPoints + score.channelPoints + score.signalPoints + score.stabilityPoints,
            score.total,
        )
        assertEquals(ScoreGrade.of(score.total), score.grade)
        assertEquals(20, score.signalPoints)
        assertEquals(30, score.channelPoints)
        // WPA2-PSK/AES is graded GOOD (32 of 40)
        assertEquals(32, score.securityPoints)
        assertEquals(6, score.stabilityPoints)
    }

    @Test
    fun openNetworkScoresLowerThanWpa3() {
        val open = ScoringEngine.scoreOf(TestFixtures.openAp, listOf(TestFixtures.openAp), null)
        val wpa3 = ScoringEngine.scoreOf(TestFixtures.wpa3Ap, listOf(TestFixtures.wpa3Ap), null)
        assertEquals(0, open.securityPoints)
        assertEquals(40, wpa3.securityPoints)
        assertTrue(wpa3.total > open.total)
    }

    @Test
    fun coChannelInterferenceReducesChannelPoints() {
        val target = twoG(1, -50, "AA:BB:CC:22:00:01")
        val neighbour = twoG(1, -50, "AA:BB:CC:22:00:02")
        val clean = ScoringEngine.scoreOf(target, listOf(target), null)
        val interfered = ScoringEngine.scoreOf(target, listOf(target, neighbour), null)
        assertEquals(30, clean.channelPoints)
        assertTrue("clean=${clean.channelPoints} interfered=${interfered.channelPoints}",
            interfered.channelPoints < clean.channelPoints)
        assertTrue(interfered.issues.contains(AdviceKind.CO_CHANNEL_CONFLICT).not() || interfered.interferenceLoad > 0.7)
    }

    @Test
    fun stabilityRewardsSteadySignals() {
        val ap = TestFixtures.ap(bssid = "AA:BB:CC:33:00:01")
        val steady = List(10) { SignalSample(1_700_000_000_000L + it * 30_000L, -50) }
        val flapping = List(10) { SignalSample(1_700_000_000_000L + it * 30_000L, if (it % 2 == 0) -40 else -85) }
        val steadyScore = ScoringEngine.scoreOf(ap, listOf(ap), steady)
        val flappingScore = ScoringEngine.scoreOf(ap, listOf(ap), flapping)
        assertEquals(10, steadyScore.stabilityPoints)
        assertEquals(0, flappingScore.stabilityPoints)
        assertTrue(steadyScore.total > flappingScore.total)
    }

    @Test
    fun reportCollectsSecurityAdvisories() {
        val aps = listOf(
            TestFixtures.openAp,
            TestFixtures.wepAp,
            TestFixtures.wpa3Ap,
            TestFixtures.ap(bssid = "AA:BB:CC:44:00:01", ssid = "TKIPLan", capabilities = "[ESS-WPA2-PSK-CCMP+TKIP]"),
        )
        val report = ScoringEngine.analyze(aps, emptyMap(), currentBssid = null)

        assertEquals(4, report.scores.size)
        assertTrue(report.advisories.any { it.kind == AdviceKind.WEP_NETWORK && it.severity == AdviceSeverity.CRITICAL })
        assertTrue(report.advisories.any { it.kind == AdviceKind.OPEN_NETWORK })
        assertTrue(report.advisories.any { it.kind == AdviceKind.WEAK_CIPHER })
        assertEquals(1, report.environment.openCount)
        assertEquals(1, report.environment.wepCount)
        assertEquals(1, report.environment.wpa3Count)
        assertEquals(4, report.environment.bandCounts[Band.TWO_GHZ] ?: 0)
        assertTrue(report.criticalCount >= 1)
    }

    @Test
    fun currentConnectionAdvisories() {
        val current = TestFixtures.ap(bssid = "AA:BB:CC:55:00:01", ssid = "Home", rssi = -85)
        val report = ScoringEngine.analyze(listOf(current), emptyMap(), currentBssid = current.bssid)
        assertNotNull(report.currentScore)
        assertTrue(report.advisories.any { it.kind == AdviceKind.CURRENT_WEAK_SIGNAL })
    }

    @Test
    fun currentNetworkMissingFromScanIsReported() {
        val report = ScoringEngine.analyze(
            accessPoints = listOf(TestFixtures.ap()),
            history = emptyMap(),
            currentBssid = "11:22:33:44:55:66",
        )
        assertTrue(report.advisories.any { it.kind == AdviceKind.CURRENT_NOT_VISIBLE })
    }

    @Test
    fun duplicateSsidWithDifferentSecurityIsFlagged() {
        val aps = listOf(
            TestFixtures.ap(bssid = "AA:BB:CC:66:00:01", ssid = "Cafe", capabilities = "[ESS]"),
            TestFixtures.ap(bssid = "AA:BB:CC:66:00:02", ssid = "Cafe", capabilities = "[ESS-WPA2-PSK-CCMP]"),
        )
        val report = ScoringEngine.analyze(aps, emptyMap(), null)
        assertTrue(report.advisories.any { it.kind == AdviceKind.DUPLICATE_SSID_CONFLICT })
        assertEquals(1, report.environment.roamingGroupCount)
    }

    @Test
    fun networkGroupsMergeRoamingBssids() {
        val groups = ScoringEngine.networkGroups(
            listOf(
                TestFixtures.ap(bssid = "AA:BB:CC:77:00:01", ssid = "Home", frequency = 2412, rssi = -40),
                TestFixtures.ap(bssid = "AA:BB:CC:77:00:02", ssid = "Home", frequency = 5180, rssi = -62),
                TestFixtures.ap(bssid = "AA:BB:CC:77:00:03", ssid = "Other", frequency = 2437, rssi = -70),
            ),
        )
        assertEquals(2, groups.size)
        val home = groups.first { it.ssid == "Home" }
        assertEquals(2, home.bssids.size)
        assertTrue(home.isRoamingSet)
        assertEquals(setOf(1, 36), home.channels)
        assertEquals(-40, home.bestRssi)
    }

    @Test
    fun hiddenNetworksAreCountedButNotGrouped() {
        val aps = listOf(
            TestFixtures.ap(bssid = "AA:BB:CC:88:00:01", hidden = true),
            TestFixtures.ap(bssid = "AA:BB:CC:88:00:02", hidden = true),
        )
        val report = ScoringEngine.analyze(aps, emptyMap(), null)
        assertEquals(2, report.environment.hiddenCount)
        assertEquals(0, report.environment.uniqueSsidCount)
    }
}
