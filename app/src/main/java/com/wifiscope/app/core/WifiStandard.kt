package com.wifiscope.app.core

/**
 * 802.11 amendment reported by [android.net.wifi.ScanResult.wifiStandard] (API 30+).
 *
 * The integer values mirror `android.net.wifi.WifiEntry.WIFI_STANDARD_*` so the mapping stays
 * correct even when the platform adds a new amendment (unknown values fall back to [UNKNOWN]).
 */
enum class WifiStandard(val platformValue: Int, val label: String, val generation: String) {
    UNKNOWN(0, "", ""),
    /** `WIFI_STANDARD_LEGACY`: the platform does not tell 802.11a, b and g apart. */
    A(1, "802.11a/b/g", ""),
    B(2, "802.11b", "WiFi 1"),
    G(3, "802.11g", "WiFi 3"),
    N(4, "802.11n", "WiFi 4"),
    AC(5, "802.11ac", "WiFi 5"),
    AX(6, "802.11ax", "WiFi 6/6E"),
    AD(7, "802.11ad", "WiGig (60 GHz)"),
    BE(8, "802.11be", "WiFi 7");

    companion object {
        private val BY_VALUE: Map<Int, WifiStandard> = entries.associateBy { it.platformValue }

        fun fromPlatformValue(value: Int): WifiStandard = BY_VALUE[value] ?: UNKNOWN

        /** Short label used in the list badge ("ax", "ac", ...). */
        fun badge(value: Int): String = when (fromPlatformValue(value)) {
            UNKNOWN -> ""
            N -> "n"
            AC -> "ac"
            AX -> "ax"
            BE -> "be"
            AD -> "ad"
            A -> "a/b/g"
            B -> "b"
            G -> "g"
        }
    }
}
