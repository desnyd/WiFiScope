package com.wifiscope.app.data.model

import com.wifiscope.app.data.UiText

/** How a device made itself known during a LAN sweep. */
enum class DiscoverySource {
    ARP,
    REACHABLE,
    SSDP,
    MDNS,
    PORT_SCAN,
    NETBIOS,
    CURRENT_DEVICE,
}

/** Heuristic device classification from service types, open ports, OUI vendor and banner strings. */
enum class DeviceCategory {
    GATEWAY,
    PHONE,
    TABLET,
    LAPTOP,
    DESKTOP,
    TV,
    CONSOLE,
    PRINTER,
    CAMERA,
    SPEAKER,
    STORAGE,
    SERVER,
    ACCESS_POINT,
    IOT,
    VEHICLE,
    UNKNOWN,
}

/**
 * A host discovered on the same L2/L3 segment.
 *
 * Non-root Android cannot read the neighbour/ARP table on most builds (SELinux hides
 * `/proc/net/arp` from API 29+), so MAC addresses are usually only available for hosts that
 * answer with extra information (SSDP/mDNS) or on devices that still expose the file.
 */
data class DiscoveredDevice(
    val ipAddress: String,
    val macAddress: String?,
    val vendor: String?,
    val hostNames: Set<String>,
    val services: Set<String>,
    val openPorts: List<Int>,
    val banner: String?,
    val sources: Set<DiscoverySource>,
    val category: DeviceCategory,
    val firstSeenEpochMs: Long,
    val lastSeenEpochMs: Long,
    val reachable: Boolean,
    val isGateway: Boolean,
    val isLocalDevice: Boolean,
) {
    val label: String
        get() = hostNames.firstOrNull { it.isNotBlank() } ?: vendor ?: ipAddress

    val hasExtraInfo: Boolean
        get() = hostNames.isNotEmpty() || services.isNotEmpty() || banner != null || openPorts.isNotEmpty()
}

/** Progress of a running LAN sweep. */
data class DeviceScanProgress(
    val running: Boolean,
    val totalProbes: Int,
    val completedProbes: Int,
    val deviceCount: Int,
    val message: UiText? = null,
) {
    val fraction: Float
        get() = if (totalProbes <= 0) 0f else (completedProbes.toFloat() / totalProbes).coerceIn(0f, 1f)
}
