package com.wifiscope.app.data

import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.net.Inet4Address
import kotlin.coroutines.resume

internal data class MdnsEvent(val instanceName: String, val serviceType: String, val ip: String)

/** mDNS / DNS-SD browse through [NsdManager]. */
internal object MdnsScanner {
    private const val TAG = "MdnsScanner"

    /** NsdManager limits the number of outstanding requests per app, so types are browsed in batches. */
    private const val BATCH_SIZE = 7
    private const val BATCH_DURATION_MS = 2_000L
    private const val RESOLVE_TIMEOUT_MS = 2_000L
    private const val DRAIN_TIMEOUT_MS = 5_000L

    /** NsdManager rejects the `.local.` suffix; types are `_name._proto.`. */
    val TYPES = listOf(
        "_airplay._tcp.",
        "_raop._tcp.",
        "_googlecast._tcp.",
        "_hap._tcp.",
        "_http._tcp.",
        "_smb._tcp.",
        "_afpovertcp._tcp.",
        "_printer._tcp.",
        "_ipp._tcp.",
        "_spotify-connect._tcp.",
        "_workstation._tcp.",
        "_androidtvremote2._tcp.",
        "_nvstream._tcp.",
        "_homekit._tcp.",
    )

    suspend fun browse(manager: NsdManager, onEvent: (MdnsEvent) -> Unit) {
        coroutineScope {
            val found = Channel<Pair<String, NsdServiceInfo>>(Channel.UNLIMITED)
            // A single consumer keeps resolves serialized (older Android allows only one at a time).
            val consumer = launch(Dispatchers.IO) {
                for ((type, info) in found) {
                    val name = info.serviceName ?: continue
                    val ip = resolve(manager, info) ?: continue
                    onEvent(MdnsEvent(name, type, ip))
                }
            }

            TYPES.chunked(BATCH_SIZE).forEach { batch ->
                val listeners = mutableListOf<NsdManager.DiscoveryListener>()
                try {
                    batch.forEach { type ->
                        val listener = listener(type, found)
                        runCatching {
                            manager.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, listener)
                            listeners += listener
                        }.onFailure { Log.d(TAG, "browse $type failed: ${it.message}") }
                    }
                    delay(BATCH_DURATION_MS)
                } finally {
                    listeners.forEach { runCatching { manager.stopServiceDiscovery(it) } }
                }
            }
            found.close()
            withTimeoutOrNull(DRAIN_TIMEOUT_MS) { consumer.join() }
            consumer.cancel()
        }
    }

    private fun listener(type: String, found: Channel<Pair<String, NsdServiceInfo>>) =
        object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String?) = Unit
            override fun onServiceFound(serviceInfo: NsdServiceInfo?) {
                serviceInfo?.let { found.trySend(type to it) }
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo?) = Unit
            override fun onDiscoveryStopped(serviceType: String?) = Unit
            override fun onStartDiscoveryFailed(serviceType: String?, errorCode: Int) = Unit
            override fun onStopDiscoveryFailed(serviceType: String?, errorCode: Int) = Unit
        }

    private suspend fun resolve(manager: NsdManager, info: NsdServiceInfo): String? {
        repeat(3) {
            var listener: NsdManager.ResolveListener? = null
            var busy = false
            val address = try {
                withTimeoutOrNull(RESOLVE_TIMEOUT_MS) {
                    suspendCancellableCoroutine<String?> { continuation ->
                        val current = object : NsdManager.ResolveListener {
                            override fun onResolveFailed(serviceInfo: NsdServiceInfo?, errorCode: Int) {
                                busy = errorCode == NsdManager.FAILURE_ALREADY_ACTIVE
                                if (continuation.isActive) continuation.resume(null)
                            }

                            override fun onServiceResolved(serviceInfo: NsdServiceInfo?) {
                                // `host` may be the IPv6 address of a dual-stack device.
                                @Suppress("DEPRECATION")
                                val host = serviceInfo?.host as? Inet4Address
                                    ?: if (Build.VERSION.SDK_INT >= 34) {
                                        serviceInfo?.hostAddresses?.filterIsInstance<Inet4Address>()?.firstOrNull()
                                    } else {
                                        null
                                    }
                                if (continuation.isActive) continuation.resume(host?.hostAddress)
                            }
                        }
                        listener = current
                        runCatching {
                            @Suppress("DEPRECATION")
                            manager.resolveService(info, current)
                        }.onFailure { if (continuation.isActive) continuation.resume(null) }
                    }
                }
            } finally {
                if (Build.VERSION.SDK_INT >= 34) {
                    listener?.let { runCatching { manager.stopServiceResolution(it) } }
                }
            }
            if (!busy) return address
            delay(300)
        }
        return null
    }
}
