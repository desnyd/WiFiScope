package com.wifiscope.app.data.model

/**
 * Everything the app can learn about the *current* Wi-Fi connection.
 *
 * Assembled from [android.net.wifi.WifiManager.connectionInfo] plus the modern
 * [android.net.wifi.WifiInfo] APIs (API 30/31) and [android.net.LinkProperties]; fields stay null
 * when the platform does not expose them on the running Android version.
 */
data class ConnectionInfo(
    val connected: Boolean,
    val wifiState: WifiState,
    val ssid: String?,
    val bssid: String?,
    val security: SecurityInfo?,
    val rssi: Int?,
    val frequencyMHz: Int?,
    val channel: Int?,
    val band: Band,
    val width: ChannelWidth?,
    val rxLinkSpeedMbps: Int?,
    val txLinkSpeedMbps: Int?,
    val maxSupportedRxLinkSpeedMbps: Int?,
    val maxSupportedTxLinkSpeedMbps: Int?,
    /** `11be`, `11ax`, `11ac`, `11n`, `11a`, `11g`, `11b` when the platform reports the standard. */
    val standard: String?,
    val generation: String?,
    val macAddress: String?,
    val apMacRandomized: Boolean?,
    val networkId: Int?,
    val ipAddress: String?,
    val prefixLength: Int?,
    val gateway: String?,
    val netmask: String?,
    val dnsServers: List<String>,
    val ipv6Addresses: List<String>,
    val dhcpServer: String?,
    val leaseDurationSeconds: Long?,
    val meteredHint: Boolean?,
    val downstreamBandwidthKbps: Int?,
    val upStreamBandwidthKbps: Int?,
    val isScanAlwaysAvailable: Boolean?,
    val driverCountryCode: String?,
    val supportedBands: List<Band>,
    val featureFlags: List<String>,
) {
    companion object {
        fun disconnected(wifiState: WifiState = WifiState.UNKNOWN) = ConnectionInfo(
            connected = false,
            wifiState = wifiState,
            ssid = null,
            bssid = null,
            security = null,
            rssi = null,
            frequencyMHz = null,
            channel = null,
            band = Band.UNKNOWN,
            width = null,
            rxLinkSpeedMbps = null,
            txLinkSpeedMbps = null,
            maxSupportedRxLinkSpeedMbps = null,
            maxSupportedTxLinkSpeedMbps = null,
            standard = null,
            generation = null,
            macAddress = null,
            apMacRandomized = null,
            networkId = null,
            ipAddress = null,
            prefixLength = null,
            gateway = null,
            netmask = null,
            dnsServers = emptyList(),
            ipv6Addresses = emptyList(),
            dhcpServer = null,
            leaseDurationSeconds = null,
            meteredHint = null,
            downstreamBandwidthKbps = null,
            upStreamBandwidthKbps = null,
            isScanAlwaysAvailable = null,
            driverCountryCode = null,
            supportedBands = emptyList(),
            featureFlags = emptyList(),
        )
    }
}
