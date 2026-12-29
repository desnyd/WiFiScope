package com.wifiscope.app

import com.wifiscope.app.core.CapabilityParser
import com.wifiscope.app.core.WifiChannels
import com.wifiscope.app.core.WifiStandard
import com.wifiscope.app.data.model.AccessPoint
import com.wifiscope.app.data.model.Band
import com.wifiscope.app.data.model.ChannelWidth
import com.wifiscope.app.data.model.SecurityInfo
import com.wifiscope.app.data.model.SecurityKind

/** Shared builders so the tests stay readable. */
object TestFixtures {

    fun security(capabilities: String = "[ESS-WPA2-PSK-CCMP]"): SecurityInfo = CapabilityParser.parse(capabilities)

    fun ap(
        bssid: String = "AA:BB:CC:DD:EE:01",
        ssid: String = "Network",
        frequency: Int = 2412,
        rssi: Int = -50,
        width: ChannelWidth = ChannelWidth.W20,
        capabilities: String = "[ESS-WPA2-PSK-CCMP]",
        centerFreq0: Int = 0,
        centerFreq1: Int = 0,
        vendor: String? = null,
        standard: WifiStandard = WifiStandard.UNKNOWN,
        connected: Boolean = false,
        seenAtEpochMs: Long = 1_700_000_000_000L,
        hidden: Boolean = false,
    ): AccessPoint {
        val band = WifiChannels.bandOf(frequency)
        return AccessPoint(
            bssid = bssid,
            ssid = if (hidden) "" else ssid,
            isHidden = hidden,
            frequencyMHz = frequency,
            channel = WifiChannels.channelOf(frequency),
            band = band,
            rssi = rssi,
            noiseDbm = null,
            centerFreq0 = centerFreq0,
            centerFreq1 = centerFreq1,
            width = width,
            security = security(capabilities),
            vendor = vendor,
            timestampUs = 0L,
            seenAtEpochMs = seenAtEpochMs,
            isCurrentNetwork = connected,
            standard = standard,
            ftmResponder = false,
            passpoint = false,
        )
    }

    /** A typical 80 MHz access point on 5 GHz channel 36. */
    fun wide5g(
        bssid: String = "AA:BB:CC:DD:EE:02",
        ssid: String = "FastNet",
        rssi: Int = -55,
        primary: Int = 5180,
        centerFreq0: Int = 5210,
    ): AccessPoint = ap(
        bssid = bssid,
        ssid = ssid,
        frequency = primary,
        rssi = rssi,
        width = ChannelWidth.W80,
        centerFreq0 = centerFreq0,
        capabilities = "[ESS-WPA2-PSK-CCMP-VHT80-80MHz]",
    )

    val openAp: AccessPoint get() = ap(bssid = "AA:BB:CC:DD:EE:10", ssid = "Cafe", capabilities = "[ESS]")
    val wepAp: AccessPoint get() = ap(bssid = "AA:BB:CC:DD:EE:11", ssid = "Legacy", capabilities = "[WEP-ESS]")
    val wpa3Ap: AccessPoint
        get() = ap(bssid = "AA:BB:CC:DD:EE:12", ssid = "Modern", capabilities = "[ESS-WPA3-PERSONAL-CCMP-SAE]")
    val transitionAp: AccessPoint
        get() = ap(
            bssid = "AA:BB:CC:DD:EE:13",
            ssid = "Modern",
            capabilities = "[ESS-WPA2/WPA3-PERSONAL-CCMP-SAE]",
        )
}

/** Assertion helpers (JUnit 4 keeps the dependency surface minimal). */
object Assert {
    fun assertEquals(expected: Any?, actual: Any?, message: String = "") {
        if (expected != actual) {
            throw AssertionError("$message expected=<$expected> actual=<$actual>")
        }
    }

    fun assertTrue(condition: Boolean, message: String = "") {
        if (!condition) throw AssertionError(message.ifEmpty { "expected true" })
    }

    fun assertNull(value: Any?, message: String = "") {
        if (value != null) throw AssertionError("$message expected null actual=<$value>")
    }

    fun assertEqualsDelta(expected: Double, actual: Double, delta: Double, message: String = "") {
        if (kotlin.math.abs(expected - actual) > delta) {
            throw AssertionError("$message expected=<$expected> +/-$delta actual=<$actual>")
        }
    }

    fun securityKindOf(ap: AccessPoint): SecurityKind = ap.security.kind
}
