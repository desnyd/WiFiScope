package com.wifiscope.app.data

import android.net.Network
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.SocketTimeoutException

/** SSDP `M-SEARCH` discovery (UPnP / DLNA devices, routers). */
internal object SsdpScanner {
    private const val TAG = "SsdpScanner"
    private const val ADDRESS = "239.255.255.250"
    private const val PORT = 1900

    suspend fun scan(durationMs: Long, network: Network? = null, onResponse: (String, Map<String, String>) -> Unit) {
        withContext(Dispatchers.IO) {
            val socket = runCatching {
                DatagramSocket().apply {
                    broadcast = true
                    soTimeout = 400
                }
            }.getOrNull() ?: return@withContext
            network?.let { runCatching { it.bindSocket(socket) } }

            val deadline = System.currentTimeMillis() + durationMs
            try {
                val group = InetAddress.getByName(ADDRESS)
                listOf("ssdp:all", "upnp:rootdevice").forEach { st ->
                    val request = "M-SEARCH * HTTP/1.1\r\n" +
                        "HOST: $ADDRESS:$PORT\r\n" +
                        "MAN: \"ssdp:discover\"\r\n" +
                        "MX: 1\r\n" +
                        "ST: $st\r\n" +
                        "\r\n"
                    val bytes = request.toByteArray(Charsets.ISO_8859_1)
                    runCatching { socket.send(DatagramPacket(bytes, bytes.size, group, PORT)) }
                    delay(60)
                }

                val buffer = ByteArray(2048)
                while (System.currentTimeMillis() < deadline) {
                    ensureActive()
                    val packet = DatagramPacket(buffer, buffer.size)
                    try {
                        socket.receive(packet)
                    } catch (e: SocketTimeoutException) {
                        continue
                    } catch (e: java.io.IOException) {
                        break
                    }
                    val text = String(packet.data, 0, packet.length, Charsets.ISO_8859_1)
                    if (!text.startsWith("HTTP/1.1 200", ignoreCase = true)) continue
                    val ip = (packet.address as? Inet4Address)?.hostAddress ?: continue
                    onResponse(ip, parseHttpHeaders(text))
                }
            } catch (e: java.io.IOException) {
                Log.w(TAG, "ssdp failed", e)
            } finally {
                runCatching { socket.close() }
            }
        }
    }

    /** Parses the header block of an SSDP/HTTP response into a lowercase-keyed map. */
    fun parseHttpHeaders(text: String): Map<String, String> =
        text.lineSequence()
            .drop(1)
            .mapNotNull { line ->
                val index = line.indexOf(':')
                if (index <= 0) null else line.substring(0, index).trim().lowercase() to line.substring(index + 1).trim()
            }
            .toMap()
}
