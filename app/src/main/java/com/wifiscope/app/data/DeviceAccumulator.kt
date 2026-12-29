package com.wifiscope.app.data

import com.wifiscope.app.core.OuiRepository
import com.wifiscope.app.data.model.DiscoveredDevice
import com.wifiscope.app.data.model.DiscoverySource

internal data class DeviceDraft(
    val ipAddress: String,
    val macAddress: String? = null,
    val hostNames: Set<String> = emptySet(),
    val services: Set<String> = emptySet(),
    val openPorts: List<Int> = emptyList(),
    val banner: String? = null,
    val sources: Set<DiscoverySource> = emptySet(),
    val reachable: Boolean = false,
    val firstSeenEpochMs: Long = System.currentTimeMillis(),
    val lastSeenEpochMs: Long = System.currentTimeMillis(),
) {
    fun addSource(source: DiscoverySource) = copy(sources = sources + source)
}

/** Thread-safe merge of what the individual discovery methods learn about each address. */
internal class DeviceAccumulator(private val network: NetworkContext) {
    private val devices = LinkedHashMap<String, DeviceDraft>()

    @Synchronized
    fun update(ip: String, transform: (DeviceDraft) -> DeviceDraft) {
        devices[ip] = transform(devices[ip] ?: DeviceDraft(ip)).copy(lastSeenEpochMs = System.currentTimeMillis())
    }

    @Synchronized
    fun size(): Int = devices.size

    @Synchronized
    fun snapshot(): List<DeviceDraft> = devices.values.toList()

    fun build(oui: OuiRepository, customNames: Map<String, String>): List<DiscoveredDevice> =
        snapshot().map { device ->
            val vendor = oui.lookup(device.macAddress)
            val isGateway = device.ipAddress == network.gateway
            val isLocal = device.ipAddress == network.localIp
            val names = device.hostNames.filter { it.isNotBlank() && it != device.ipAddress }
            val customName = customNames[device.macAddress] ?: customNames[device.ipAddress]
            DiscoveredDevice(
                ipAddress = device.ipAddress,
                macAddress = device.macAddress,
                vendor = vendor,
                hostNames = (listOfNotNull(customName) + names).toSet(),
                services = device.services,
                openPorts = device.openPorts,
                banner = device.banner,
                sources = if (isLocal) device.sources + DiscoverySource.CURRENT_DEVICE else device.sources,
                category = DeviceClassifier.classify(
                    device.services, device.openPorts, device.banner, isGateway, isLocal, vendor,
                ),
                firstSeenEpochMs = device.firstSeenEpochMs,
                lastSeenEpochMs = device.lastSeenEpochMs,
                reachable = device.reachable || isLocal || isGateway,
                isGateway = isGateway,
                isLocalDevice = isLocal,
            )
        }.sortedWith(
            compareByDescending<DiscoveredDevice> { it.isLocalDevice }
                .thenByDescending { it.isGateway }
                .thenByDescending { it.hasExtraInfo }
                .thenBy { it.label.lowercase() },
        )
}
