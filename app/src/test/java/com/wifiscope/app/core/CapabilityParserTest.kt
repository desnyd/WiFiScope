package com.wifiscope.app.core

import com.wifiscope.app.data.model.Cipher
import com.wifiscope.app.data.model.KeyManagement
import com.wifiscope.app.data.model.SecurityGrade
import com.wifiscope.app.data.model.SecurityKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CapabilityParserTest {

    @Test
    fun tokeniserSplitsEverySeparator() {
        val tokens = CapabilityParser.tokenize("[ESS-WPA2-PSK-CCMP+TKIP-VHT80-MU-MIMO-80MHz]")
        assertTrue(tokens.contains("ESS"))
        assertTrue(tokens.contains("WPA2"))
        assertTrue(tokens.contains("PSK"))
        assertTrue(tokens.contains("CCMP"))
        assertTrue(tokens.contains("TKIP"))
        assertTrue(tokens.contains("VHT80"))
        assertTrue(tokens.contains("80MHZ"))
        assertEquals(emptySet<String>(), CapabilityParser.tokenize(null))
    }

    @Test
    fun openNetworks() {
        val open = CapabilityParser.parse("[ESS]")
        assertEquals(SecurityKind.OPEN, open.kind)
        assertTrue(open.isOpen)
        assertTrue(open.isOpenOrWep)
        assertEquals(SecurityGrade.CRITICAL, open.grade)

        // Completely empty capabilities are "unknown", not "open": older stacks hide the IE.
        assertEquals(SecurityKind.UNKNOWN, CapabilityParser.parse("").kind)
        assertEquals(SecurityKind.UNKNOWN, CapabilityParser.parse(null).kind)
    }

    @Test
    fun wepIsCritical() {
        val wep = CapabilityParser.parse("[WEP-ESS]")
        assertEquals(SecurityKind.WEP, wep.kind)
        assertEquals(SecurityGrade.CRITICAL, wep.grade)
        assertTrue(wep.ciphers.contains(Cipher.WEP39))
    }

    @Test
    fun wpa2Personal() {
        val info = CapabilityParser.parse("[ESS-WPA2-PSK-CCMP]")
        assertEquals(SecurityKind.WPA2_PERSONAL, info.kind)
        assertEquals(SecurityGrade.GOOD, info.grade)
        assertTrue(info.keyManagement.contains(KeyManagement.PSK))
        assertTrue(info.ciphers.contains(Cipher.CCMP))
        assertFalse(info.hasLegacyCipher)
        assertTrue(info.isEss)
    }

    @Test
    fun wpa2WithTkipIsDowngraded() {
        val info = CapabilityParser.parse("[ESS-WPA2-PSK-CCMP+TKIP]")
        assertEquals(SecurityKind.WPA2_PERSONAL, info.kind)
        assertTrue(info.hasLegacyCipher)
        assertEquals(SecurityGrade.FAIR, info.grade)
    }

    @Test
    fun wpa2Enterprise() {
        val info = CapabilityParser.parse("[ESS-WPA2-EAP-CCMP]")
        assertEquals(SecurityKind.WPA2_ENTERPRISE, info.kind)
        assertTrue(info.keyManagement.contains(KeyManagement.EAP))
    }

    @Test
    fun wpa3Personal() {
        val info = CapabilityParser.parse("[ESS-WPA3-PERSONAL-CCMP-SAE]")
        assertEquals(SecurityKind.WPA3_PERSONAL, info.kind)
        assertEquals(SecurityGrade.EXCELLENT, info.grade)
        assertTrue(info.keyManagement.contains(KeyManagement.SAE))
    }

    @Test
    fun transitionNetworksAreDetected() {
        val info = CapabilityParser.parse("[ESS-WPA2/WPA3-PERSONAL-CCMP-SAE]")
        assertEquals(SecurityKind.WPA3_TRANSITION, info.kind)
        assertTrue(info.isTransitionNetwork)
        assertEquals(SecurityGrade.GOOD, info.grade)
    }

    @Test
    fun wpsAndAdhocFlags() {
        val info = CapabilityParser.parse("[WPS-IBSS-ADHOC-WPA2-PSK-CCMP]")
        assertTrue(info.isWps)
        assertTrue(info.isIbss)
        assertTrue(info.wpsRisk)
        // WPS next to WPA3 is not the classic PIN risk
        val wpa3 = CapabilityParser.parse("[ESS-WPA3-PERSONAL-SAE-CCMP-WPS]")
        assertFalse(wpa3.wpsRisk)
    }

    @Test
    fun oweAndWapi() {
        assertEquals(SecurityKind.OWE, CapabilityParser.parse("[ESS-OWE-CCMP]").kind)
        assertEquals(SecurityKind.WAPI, CapabilityParser.parse("[ESS-WAPI-PSK]").kind)
    }

    @Test
    fun fastRoamingMarker() {
        assertTrue(CapabilityParser.parse("[ESS-WPA2-FT-PSK-CCMP]").isManaged)
        assertFalse(CapabilityParser.parse("[ESS-WPA2-PSK-CCMP]").isManaged)
    }

    @Test
    fun suiteB192() {
        val info = CapabilityParser.parse("[ESS-WPA3-EAP-EAP-SUITE-B-192-GCMP256]")
        assertTrue(info.supportsSuiteB192)
        assertEquals(SecurityKind.WPA3_ENTERPRISE, info.kind)
    }

    @Test
    fun ccmp256IsRecorded() {
        val info = CapabilityParser.parse("[ESS-WPA3-PERSONAL-CCMP-256-SAE]")
        assertTrue(info.ciphers.contains(Cipher.CCMP256))
    }

    @Test
    fun meshNetworks() {
        val info = CapabilityParser.parse("[MESH-WPA3-SAE-CCMP]")
        assertTrue(info.isMesh)
        assertEquals(SecurityKind.WPA3_PERSONAL, info.kind)
    }
}
