package com.wifiscope.app.data.model

/**
 * Radio band a scan result belongs to.
 *
 * Boundaries follow the IEEE allocations used by Android's [android.net.wifi.ScanResult.frequency]:
 *  * 2.4 GHz: 2400 - 2500 MHz (channels 1 - 14, 14 is Japan only)
 *  * 5 GHz:   4900 - 5900 MHz (includes the "5.9 GHz" U-NII-4 block up to channel 177)
 *  * 6 GHz:   5925 - 7125 MHz (channels 1 - 233, Wi-Fi 6E / 7)
 */
enum class Band(val key: String, val label: String) {
    TWO_GHZ("2g", "2.4 GHz"),
    FIVE_GHZ("5g", "5 GHz"),
    SIX_GHZ("6g", "6 GHz"),
    UNKNOWN("unknown", "?");

    companion object {
        val SCAN_ORDER: List<Band> = listOf(TWO_GHZ, FIVE_GHZ, SIX_GHZ, UNKNOWN)

        fun fromKey(key: String?): Band = entries.firstOrNull { it.key == key } ?: UNKNOWN
    }
}

/**
 * Channel width of a BSS.
 *
 * Android only exposes the centre frequencies ([android.net.wifi.ScanResult.centerFreq0] /
 * [android.net.wifi.ScanResult.centerFreq1]) plus capability strings, so the width is inferred
 * (see `core/ChannelWidthResolver`).
 */
enum class ChannelWidth(val mhz: Int) {
    W20(20),
    W40(40),
    W80(80),
    W160(160),
    W320(320);

    /** Number of 20 MHz slots the BSS occupies. */
    val slots: Int get() = mhz / 20

    companion object {
        fun fromMhz(mhz: Int): ChannelWidth = entries.minByOrNull { kotlin.math.abs(it.mhz - mhz) } ?: W20
    }
}
