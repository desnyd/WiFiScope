package com.wifiscope.app.data.model

/**
 * One access point as seen by a single scan cycle.
 *
 * Built from [android.net.wifi.ScanResult]; keeps the raw platform fields so the detail view can
 * show exactly what the driver reported, and the derived fields so every screen can sort/filter
 * without re-parsing.
 */
data class AccessPoint(
    val bssid: String,
    val ssid: String,
    val isHidden: Boolean,
    val frequencyMHz: Int,
    val channel: Int,
    val band: Band,
    val rssi: Int,
    val noiseDbm: Int?,
    val centerFreq0: Int,
    val centerFreq1: Int,
    val width: ChannelWidth,
    val security: SecurityInfo,
    val vendor: String?,
    /** Raw TSF / boot-time timestamp reported by the driver (microseconds). */
    val timestampUs: Long,
    /** Wall clock time at which this scan result was read by the app. */
    val seenAtEpochMs: Long,
    val isCurrentNetwork: Boolean,
    /** 802.11 amendment from `ScanResult.wifiStandard`; [com.wifiscope.app.core.WifiStandard.UNKNOWN] below API 30. */
    val standard: com.wifiscope.app.core.WifiStandard = com.wifiscope.app.core.WifiStandard.UNKNOWN,
    /** `ScanResult.is80211mcResponder()` - fine timing FTM ranging capable. */
    val ftmResponder: Boolean = false,
    /** `ScanResult.isPasspointNetwork()` - Hotspot 2.0 / OSU. */
    val passpoint: Boolean = false,
) {

    /** Signal to noise ratio, only available on drivers that report background noise. */
    val snrDbm: Int? get() = noiseDbm?.let { rssi - it }

    /** Identity used to group the BSSIDs of a single (roaming) network. */
    val networkGroupKey: String get() = if (isHidden) bssid else "$ssid|${band.key}"

    /** Centre frequency of the whole (possibly wide) BSS - what the channel graph draws. */
    val centerFrequencyMHz: Int
        get() = com.wifiscope.app.core.WifiChannels.centerFrequency(frequencyMHz, centerFreq0, centerFreq1, width)

    /** True for the discontinuous 80+80 MHz mode. */
    val isDiscontinuous: Boolean get() = com.wifiscope.app.core.WifiChannels.isDiscontinuous(centerFreq0, centerFreq1, width)

    /** Contiguous blocks this BSS transmits on as centre/width pairs; two for 80+80 MHz. */
    val spectrumSegments: List<Pair<Int, ChannelWidth>>
        get() = if (isDiscontinuous) {
            listOf(centerFreq0 to ChannelWidth.W80, centerFreq1 to ChannelWidth.W80)
        } else {
            listOf(centerFrequencyMHz to width)
        }

    private val contiguousWidthMHz: Int get() = if (isDiscontinuous) ChannelWidth.W80.mhz else width.mhz

    /** Lowest / highest occupied frequency of this BSS (of the primary segment for 80+80 MHz). */
    val occupiedLowMHz: Int get() = centerFrequencyMHz - contiguousWidthMHz / 2
    val occupiedHighMHz: Int get() = centerFrequencyMHz + contiguousWidthMHz / 2

    /** Channel(s) this BSS occupies, e.g. `[36, 40, 44, 48]` for an 80 MHz BSS. */
    val occupiedChannels: List<Int>
        get() = spectrumSegments.flatMap { (center, segmentWidth) ->
            com.wifiscope.app.core.WifiChannels.coveredChannels(center, segmentWidth)
        }.distinct()

    /** e.g. `CH36 · 5180 MHz · 80 MHz`. */
    val radioLabel: String get() = "CH$channel · $frequencyMHz MHz · ${width.mhz} MHz"

    /** WiFi Analyzer style channel label: `36(42)` when the centre channel differs from the primary. */
    val channelDisplay: String
        get() {
            val centerChannel = com.wifiscope.app.core.WifiChannels.channelOf(centerFrequencyMHz)
            return if (centerChannel != 0 && centerChannel != channel) "$channel($centerChannel)" else "$channel"
        }

    /** Regulatory block label for the detail sheet. */
    val regulatoryLabel: String
        get() = com.wifiscope.app.core.WifiChannels.regulatoryLabel(channel, band)

    val isDfs: Boolean get() = com.wifiscope.app.core.WifiChannels.isDfsChannel(channel, band)

    companion object {
        const val UNKNOWN_BSSID = "00:00:00:00:00:00"
    }
}

/** A network (SSID) that is served by more than one BSSID - used by the analyzer. */
data class NetworkGroup(
    val key: String,
    val ssid: String,
    val bssids: List<String>,
    val bestRssi: Int,
    val worstRssi: Int,
    val channels: Set<Int>,
    val bands: Set<Band>,
) {
    val isRoamingSet: Boolean get() = bssids.size > 1
}
