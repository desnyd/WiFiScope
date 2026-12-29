package com.wifiscope.app.data.tools

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

/** Wake-on-LAN magic packets. */
object WakeOnLan {
    private const val PORT = 9
    private val formats = listOf(
        Regex("^[0-9A-Fa-f]{2}([:-])(?:[0-9A-Fa-f]{2}\\1){4}[0-9A-Fa-f]{2}$"),
        Regex("^[0-9A-Fa-f]{4}\\.[0-9A-Fa-f]{4}\\.[0-9A-Fa-f]{4}$"),
        Regex("^[0-9A-Fa-f]{12}$"),
    )

    /** Six MAC bytes, or null when [text] is not a unicast MAC address. */
    fun parseMac(text: String): ByteArray? {
        val value = text.trim()
        if (formats.none { it.matches(value) }) return null
        val hex = value.filter { it != ':' && it != '-' && it != '.' }
        val bytes = ByteArray(6) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        // Reject all-zero and group (multicast/broadcast) addresses.
        if (bytes.all { it == 0.toByte() } || bytes[0].toInt() and 1 == 1) return null
        return bytes
    }

    /** 6 x 0xFF followed by the MAC repeated 16 times. */
    fun magicPacket(mac: ByteArray): ByteArray {
        require(mac.size == 6)
        return ByteArray(6 + 16 * 6) { index ->
            if (index < 6) 0xFF.toByte() else mac[(index - 6) % 6]
        }
    }

    /** Broadcasts the packet to every address in [targets]; succeeds if at least one send works. */
    suspend fun send(mac: ByteArray, targets: List<String>) {
        withContext(Dispatchers.IO) {
            val payload = magicPacket(mac)
            DatagramSocket().use { socket ->
                socket.broadcast = true
                val results = targets.distinct().map { target ->
                    runCatching {
                        socket.send(DatagramPacket(payload, payload.size, InetAddress.getByName(target), PORT))
                    }
                }
                if (results.none { it.isSuccess }) {
                    throw results.firstNotNullOfOrNull { it.exceptionOrNull() } ?: IOException()
                }
            }
        }
    }
}
