package com.wifiscope.app.data

import android.net.Network
import com.wifiscope.app.data.tools.SystemPing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.net.ConnectException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

internal enum class ConnectResult { OPEN, REFUSED, NONE }

internal data class ProbeResult(val alive: Boolean, val openPorts: List<Int>)

/** Liveness and TCP port probes. All blocking work shares one bounded dispatcher. */
@OptIn(ExperimentalCoroutinesApi::class)
internal object HostProber {

    private val dispatcher = Dispatchers.IO.limitedParallelism(128)

    /** Probed on every address; a refused connection also proves that a host is there. */
    val PRESENCE_PORTS = listOf(
        22, 23, 53, 80, 135, 139, 443, 445, 515, 554, 631, 1883,
        3389, 5000, 7000, 8008, 8009, 8080, 8443, 9100, 62078,
    )

    fun connect(ip: String, port: Int, timeoutMs: Int, network: Network? = null): ConnectResult = try {
        Socket().use { socket ->
            network?.let { runCatching { it.bindSocket(socket) } }
            socket.connect(InetSocketAddress(ip, port), timeoutMs.coerceIn(50, 5_000))
            ConnectResult.OPEN
        }
    } catch (e: ConnectException) {
        if (e.message?.contains("refused", ignoreCase = true) == true) ConnectResult.REFUSED else ConnectResult.NONE
    } catch (e: Exception) {
        ConnectResult.NONE
    }

    private suspend fun connectAll(
        ip: String,
        ports: List<Int>,
        timeoutMs: Int,
        network: Network?,
    ): List<Pair<Int, ConnectResult>> =
        coroutineScope {
            ports.map { port -> async(dispatcher) { port to connect(ip, port, timeoutMs, network) } }.awaitAll()
        }

    suspend fun openPorts(ip: String, ports: List<Int>, timeoutMs: Int, network: Network? = null): List<Int> =
        connectAll(ip, ports, timeoutMs, network).filter { it.second == ConnectResult.OPEN }.map { it.first }.sorted()

    /** ICMP (system `ping`, then `isReachable`) in parallel with the presence-port connects. */
    suspend fun probe(ip: String, timeoutMs: Int, network: Network? = null): ProbeResult = coroutineScope {
        val icmp = async(dispatcher) {
            SystemPing.isAlive(ip) || runCatching {
                InetAddress.getByName(ip).isReachable(timeoutMs.coerceIn(100, 2_000))
            }.getOrDefault(false)
        }
        val results = connectAll(ip, PRESENCE_PORTS, timeoutMs, network)
        val answered = results.any { it.second != ConnectResult.NONE }
        ProbeResult(
            alive = icmp.await() || answered,
            openPorts = results.filter { it.second == ConnectResult.OPEN }.map { it.first },
        )
    }
}
