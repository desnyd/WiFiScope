package com.wifiscope.app.data

import android.content.Context
import android.net.nsd.NsdManager
import android.net.wifi.WifiManager
import android.util.Log
import com.wifiscope.app.R
import com.wifiscope.app.core.OuiRepository
import com.wifiscope.app.data.model.DeviceScanProgress
import com.wifiscope.app.data.model.DiscoverySource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.net.InetAddress
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

/**
 * LAN device discovery without root:
 *
 *  1. `/proc/net/arp` (best effort: hidden by SELinux on many Android 10+ builds)
 *  2. SSDP `M-SEARCH` multicast and mDNS service browse
 *  3. host sweep of the local subnet (at most a /22): system ping, `isReachable` and TCP connects
 *  4. TCP port scan + reverse DNS for every responder
 */
class DeviceRepository(
    context: Context,
    private val settings: SettingsRepository,
    private val ouiRepository: OuiRepository,
) {

    private val appContext = context.applicationContext
    private val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val nsdManager = appContext.getSystemService(Context.NSD_SERVICE) as? NsdManager

    fun networkContext(): NetworkContext = readNetworkContext(appContext)

    suspend fun discover(onProgress: (DeviceScanProgress) -> Unit = {}): DiscoveryOutcome = coroutineScope {
        val started = System.currentTimeMillis()
        val config = settings.current
        val network = networkContext()
        val warnings = Collections.synchronizedList(mutableListOf<UiText>())
        val accumulator = DeviceAccumulator(network)

        if (!network.onWifi) warnings += UiText(R.string.warn_not_on_wifi)

        val multicastLock = runCatching {
            wifiManager?.createMulticastLock("wifiscope-discovery")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }.onFailure {
            warnings += UiText(R.string.warn_multicast_unavailable, listOf(it.message.orEmpty()))
        }.getOrNull()

        val totalSteps = AtomicInteger(0)
        val doneSteps = AtomicInteger(0)
        fun publish(message: Int) {
            onProgress(
                DeviceScanProgress(
                    running = true,
                    totalProbes = totalSteps.get().coerceAtLeast(1),
                    completedProbes = doneSteps.get(),
                    deviceCount = accumulator.size(),
                    message = UiText(message),
                ),
            )
        }

        try {
            network.localIp?.let { ip -> accumulator.update(ip) { it.copy(reachable = true) } }

            publish(R.string.progress_arp)
            mergeArpTable(accumulator)

            publish(R.string.progress_multicast)
            val ssdpJob = if (config.deviceSsdp) {
                launch {
                    // USN and SERVER identify a service and its software, not the host by name.
                    SsdpScanner.scan(SSDP_DURATION_MS, network.wifiNetwork) { ip, headers ->
                        accumulator.update(ip) { current ->
                            current.copy(
                                reachable = true,
                                banner = current.banner ?: headers["server"],
                                services = current.services + listOfNotNull(headers["st"]),
                            ).addSource(DiscoverySource.SSDP)
                        }
                    }
                }
            } else {
                null
            }
            val mdnsJob = if (config.deviceMdns && nsdManager != null) {
                launch {
                    MdnsScanner.browse(nsdManager) { event ->
                        accumulator.update(event.ip) { current ->
                            current.copy(
                                reachable = true,
                                hostNames = current.hostNames + event.instanceName,
                                services = current.services + event.serviceType,
                            ).addSource(DiscoverySource.MDNS)
                        }
                    }
                }
            } else {
                null
            }

            // The sweep runs while the multicast browse is still listening.
            if (config.deviceSweep) {
                val range = network.hostRange
                if (range == null) {
                    warnings += UiText(R.string.warn_no_subnet)
                } else {
                    if (range.capped) warnings += UiText(R.string.warn_subnet_capped, listOf(range.cidr))
                    totalSteps.addAndGet(range.hosts.size)
                    val semaphore = Semaphore(config.deviceParallelism.coerceIn(1, 128))
                    range.hosts.map { ip ->
                        launch(Dispatchers.Default) {
                            semaphore.withPermit {
                                val probe = HostProber.probe(ip, config.deviceProbeTimeoutMs, network.wifiNetwork)
                                if (probe.alive) {
                                    accumulator.update(ip) { current ->
                                        current.copy(
                                            reachable = true,
                                            openPorts = (current.openPorts + probe.openPorts).distinct().sorted(),
                                        ).addSource(DiscoverySource.REACHABLE)
                                    }
                                }
                                doneSteps.incrementAndGet()
                                publish(R.string.progress_sweep)
                            }
                        }
                    }.joinAll()
                }
            }
            ssdpJob?.join()
            mdnsJob?.join()
            // Probing fills the neighbour table, so read it again for MAC addresses.
            mergeArpTable(accumulator)

            if (config.devicePortScan) {
                val responders = accumulator.snapshot().filter { it.reachable }
                val ports = config.portList()
                val semaphore = Semaphore(config.deviceParallelism.coerceIn(1, 16))
                totalSteps.addAndGet(responders.size)
                publish(R.string.progress_ports)
                responders.map { device ->
                    launch(Dispatchers.IO) {
                        semaphore.withPermit {
                            val remaining = ports.filterNot { it in device.openPorts }
                            val found = HostProber.openPorts(
                                device.ipAddress, remaining, config.deviceProbeTimeoutMs, network.wifiNetwork,
                            )
                            val hostname = reverseDns(device.ipAddress)
                            accumulator.update(device.ipAddress) { current ->
                                current.copy(
                                    openPorts = (current.openPorts + found).distinct().sorted(),
                                    hostNames = current.hostNames + listOfNotNull(hostname),
                                ).addSource(DiscoverySource.PORT_SCAN)
                            }
                            doneSteps.incrementAndGet()
                            publish(R.string.progress_ports)
                        }
                    }
                }.joinAll()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "device discovery failed", e)
            warnings += UiText(R.string.warn_discovery_error, listOf(e.message.orEmpty()))
        } finally {
            runCatching { multicastLock?.release() }
        }

        val devices = accumulator.build(ouiRepository, settings.current.deviceCustomNames)
        onProgress(
            DeviceScanProgress(
                running = false,
                totalProbes = doneSteps.get(),
                completedProbes = doneSteps.get(),
                deviceCount = devices.size,
            ),
        )
        DiscoveryOutcome(
            devices = devices,
            network = network,
            warnings = warnings.toList(),
            elapsedMs = System.currentTimeMillis() - started,
        )
    }

    private fun mergeArpTable(accumulator: DeviceAccumulator) {
        readArpTable().forEach { (ip, mac) ->
            accumulator.update(ip) { current ->
                current.copy(macAddress = current.macAddress ?: mac, reachable = true)
                    .addSource(DiscoverySource.ARP)
            }
        }
    }

    private fun reverseDns(ip: String): String? = runCatching {
        val name = InetAddress.getByName(ip).canonicalHostName
        name?.takeIf { it.isNotBlank() && it != ip }?.trimEnd('.')
    }.getOrNull()

    /**
     * Reads `/proc/net/arp`. Android 10+ hides this file from untrusted apps on many builds, which
     * is why MAC addresses are "best effort" in the device list.
     */
    private fun readArpTable(): Map<String, String> = runCatching {
        val result = LinkedHashMap<String, String>()
        File("/proc/net/arp").useLines { lines ->
            lines.drop(1).forEach { line ->
                val columns = line.trim().split(Regex("\\s+"))
                if (columns.size >= 4) {
                    val ip = columns[0]
                    val mac = columns[3]
                    if (ip.contains('.') && mac.count { it == ':' } == 5 && mac != "00:00:00:00:00:00") {
                        result[ip] = mac.uppercase()
                    }
                }
            }
        }
        result
    }.getOrElse {
        Log.d(TAG, "arp table unavailable: ${it.message}")
        emptyMap()
    }

    companion object {
        private const val TAG = "DeviceRepository"
        private const val SSDP_DURATION_MS = 2_500L

        fun sourceSummary(sources: Set<DiscoverySource>): String = sources.joinToString("+") { it.name.lowercase() }
    }
}
