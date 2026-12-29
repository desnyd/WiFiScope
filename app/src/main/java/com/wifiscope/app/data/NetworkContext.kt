package com.wifiscope.app.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.wifi.WifiManager
import com.wifiscope.app.data.model.DiscoveredDevice

data class NetworkContext(
    val localIp: String?,
    val gateway: String?,
    val prefixLength: Int?,
    val dnsServers: List<String>,
    val onWifi: Boolean,
    /** LAN sockets are bound to it: the default network may be mobile data or a VPN. */
    val wifiNetwork: Network? = null,
) {
    /** Addresses the sweep will cover; null when there is no usable IPv4 subnet. */
    val hostRange: HostRange? by lazy { localIp?.let { Subnet.hostRange(it, prefixLength ?: 24) } }
}

data class DiscoveryOutcome(
    val devices: List<DiscoveredDevice>,
    val network: NetworkContext,
    val warnings: List<UiText>,
    val elapsedMs: Long,
)

/** Reads the current Wi-Fi link's IPv4 configuration. */
internal fun readNetworkContext(appContext: Context): NetworkContext {
    val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    val manager = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    val wifiNetwork = manager?.findWifiNetwork()

    val props = wifiNetwork?.let { runCatching { manager?.getLinkProperties(it) }.getOrNull() }
    val ipv4 = props?.linkAddresses?.firstOrNull { it.address.hostAddress?.contains(':') == false }
    val gateway = props?.routes
        ?.firstOrNull { it.destination?.prefixLength == 0 && it.gateway?.hostAddress?.contains(':') == false }
        ?.gateway?.hostAddress

    val fallbackGateway = runCatching {
        @Suppress("DEPRECATION")
        wifiManager?.dhcpInfo?.gateway?.takeIf { it != 0 }?.let { WifiRepository.formatIpv4Int(it) }
    }.getOrNull()

    return NetworkContext(
        localIp = ipv4?.address?.hostAddress,
        gateway = gateway ?: fallbackGateway,
        prefixLength = ipv4?.prefixLength,
        dnsServers = props?.dnsServers?.mapNotNull { it.hostAddress }.orEmpty(),
        onWifi = wifiNetwork != null,
        wifiNetwork = wifiNetwork,
    )
}
