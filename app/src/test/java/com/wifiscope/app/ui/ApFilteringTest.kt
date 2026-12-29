package com.wifiscope.app

import com.wifiscope.app.TestFixtures.ap
import com.wifiscope.app.data.model.Band
import com.wifiscope.app.data.model.FilterState
import com.wifiscope.app.data.model.SecurityKind
import com.wifiscope.app.data.model.SortKey
import com.wifiscope.app.ui.ApFiltering
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApFilteringTest {

    private val alpha = ap(bssid = "AA:00:00:00:00:01", ssid = "AlphaHome", frequency = 2412, rssi = -45)
    private val beta = ap(bssid = "AA:00:00:00:00:02", ssid = "BetaCafe", frequency = 5180, rssi = -62)
    private val gamma = ap(bssid = "AA:00:00:00:00:03", ssid = "GammaLab", frequency = 5955, rssi = -78)
    private val hidden = ap(bssid = "AA:00:00:00:00:04", hidden = true, frequency = 2437, rssi = -55)
    private val all = listOf(alpha, beta, gamma, hidden)

    @Test
    fun noFilterKeepsEverything() {
        val result = ApFiltering.apply(all, FilterState())
        assertEquals(4, result.size)
        // the strongest first by default
        assertEquals("AA:00:00:00:00:01", result.first().bssid)
    }

    @Test
    fun queryMatchesSsidBssidChannelAndVendor() {
        assertEquals(1, ApFiltering.apply(all, FilterState(query = "cafe")).size)
        assertEquals(1, ApFiltering.apply(all, FilterState(query = "AA:00:00:00:00:03")).size)
        assertEquals(1, ApFiltering.apply(all, FilterState(query = "5955")).size)
        assertEquals(0, ApFiltering.apply(all, FilterState(query = "nothing-here")).size)
    }

    @Test
    fun bandAndRssiFilters() {
        val twoGigOnly = ApFiltering.apply(all, FilterState(bands = setOf(Band.TWO_GHZ)))
        assertEquals(listOf(alpha.bssid, hidden.bssid), twoGigOnly.map { it.bssid })

        val strong = ApFiltering.apply(all, FilterState(minRssi = -60))
        assertEquals(2, strong.size)
        assertTrue(strong.none { it.bssid == gamma.bssid })
    }

    @Test
    fun securityKindAndHiddenFilters() {
        val wpa2 = ApFiltering.apply(all, FilterState(kinds = setOf(SecurityKind.WPA2_PERSONAL)))
        assertEquals(4, wpa2.size) // fixture defaults are WPA2-PSK

        val noHidden = ApFiltering.apply(all, FilterState(hideHidden = true))
        assertEquals(3, noHidden.size)
        assertFalse(noHidden.any { it.isHidden })
    }

    @Test
    fun strongestPerSsidDeduplicatesRoamingBssids() {
        val near = ap(bssid = "BB:00:00:00:00:01", ssid = "Home", frequency = 2412, rssi = -40)
        val far = ap(bssid = "BB:00:00:00:00:02", ssid = "Home", frequency = 2412, rssi = -75)
        val other = ap(bssid = "BB:00:00:00:00:03", ssid = "Neighbour", frequency = 2412, rssi = -60)

        val deduped = ApFiltering.apply(listOf(near, far, other), FilterState(onlyStrongestPerSsid = true))
        assertEquals(2, deduped.size)
        assertTrue(deduped.any { it.bssid == near.bssid })
        assertFalse(deduped.any { it.bssid == far.bssid })
    }

    @Test
    fun connectedNetworkAlwaysSortsFirst() {
        val connected = ap(bssid = "CC:00:00:00:00:01", ssid = "WeakButMine", frequency = 2412, rssi = -90, connected = true)
        val sorted = ApFiltering.sort(listOf(connected, alpha), FilterState())
        assertEquals(connected.bssid, sorted.first().bssid)
    }

    @Test
    fun sortKeysAndDirection() {
        val bySsid = ApFiltering.sort(all, FilterState(sortKey = SortKey.SSID))
        assertEquals("GammaLab", bySsid.last().ssid) // hidden ("" ssid) sorts first, GammaLab last

        val ascending = ApFiltering.sort(all, FilterState(sortKey = SortKey.RSSI, ascending = true))
        assertEquals(gamma.bssid, ascending.first().bssid)

        val byChannel = ApFiltering.sort(listOf(gamma, beta, alpha), FilterState(sortKey = SortKey.CHANNEL))
        assertEquals(1, byChannel.first().channel)
    }

    @Test
    fun distanceSortPutsUnknownLast() {
        val distances = mapOf(alpha.bssid to 3.0, beta.bssid to 12.0)
        val sorted = ApFiltering.sort(all, FilterState(sortKey = SortKey.DISTANCE), distances)
        assertEquals(alpha.bssid, sorted.first().bssid)
        // gamma and the hidden network have no estimate at all; both must trail every measured
        // one (they tie, and the stable BSSID tie-break decides their relative order).
        val known = listOf(alpha.bssid, beta.bssid)
        assertEquals(known, sorted.take(2).map { it.bssid })
        assertEquals(setOf(gamma.bssid, hidden.bssid), sorted.takeLast(2).map { it.bssid }.toSet())
    }

    @Test
    fun bandSummaryCountsVisibleNetworks() {
        val summary = ApFiltering.bandSummary(all)
        assertEquals(3, summary.size)
        val two = summary.first { it.band == Band.TWO_GHZ }
        assertEquals(2, two.count)
        assertEquals(-45, two.bestRssi)
    }

    @Test
    fun availableKindsIsDeduplicated() {
        val mixed = listOf(
            ap(bssid = "DD:00:00:00:00:01", capabilities = "[ESS]"),
            ap(bssid = "DD:00:00:00:00:02", capabilities = "[ESS-WPA2-PSK-CCMP]"),
            ap(bssid = "DD:00:00:00:00:03", capabilities = "[ESS-WPA3-PERSONAL-SAE-CCMP]"),
            ap(bssid = "DD:00:00:00:00:04", capabilities = "[ESS-WPA2-PSK-CCMP]"),
        )
        val kinds = ApFiltering.availableKinds(mixed)
        assertEquals(listOf(SecurityKind.OPEN, SecurityKind.WPA2_PERSONAL, SecurityKind.WPA3_PERSONAL), kinds)
    }

    @Test
    fun hasActiveFilterDetectsDefaults() {
        assertFalse(FilterState().hasActiveFilter)
        assertTrue(FilterState(query = "x").hasActiveFilter)
        assertTrue(FilterState(bands = setOf(Band.TWO_GHZ)).hasActiveFilter)
        assertTrue(FilterState(minRssi = -70).hasActiveFilter)
    }
}
