package com.wifiscope.app.data

/** The addresses a sweep will probe. [capped] is true when the real subnet was larger than allowed. */
data class HostRange(val cidr: String, val hosts: List<String>, val capped: Boolean)

/** Pure IPv4 subnet arithmetic. */
object Subnet {

    /** Largest block that is swept: a /22 (1022 hosts). */
    const val MAX_SWEEP_PREFIX = 22

    fun parseIpv4(address: String): Long? {
        val parts = address.split('.')
        if (parts.size != 4) return null
        var value = 0L
        for (part in parts) {
            if (part.isEmpty() || part.length > 3 || !part.all { it in '0'..'9' }) return null
            val octet = part.toInt()
            if (octet > 255) return null
            value = (value shl 8) or octet.toLong()
        }
        return value
    }

    fun formatIpv4(value: Long): String =
        "${value shr 24 and 0xff}.${value shr 16 and 0xff}.${value shr 8 and 0xff}.${value and 0xff}"

    private fun mask(prefix: Int): Long = if (prefix == 0) 0L else (0xffffffffL shl (32 - prefix)) and 0xffffffffL

    fun broadcastAddress(address: String, prefixLength: Int): String? {
        val ip = parseIpv4(address) ?: return null
        if (prefixLength !in 0..30) return null
        return formatIpv4((ip and mask(prefixLength)) or (mask(prefixLength) xor 0xffffffffL))
    }

    /**
     * Host addresses of the subnet of [address]/[prefixLength]. Subnets wider than /[maxPrefix] are
     * limited to the /[maxPrefix] block containing [address]. Null for non-IPv4 input or /32.
     */
    fun hostRange(address: String, prefixLength: Int, maxPrefix: Int = MAX_SWEEP_PREFIX): HostRange? {
        val ip = parseIpv4(address) ?: return null
        if (prefixLength !in 1..31) return null
        val network = ip and mask(prefixLength)
        val broadcast = network or (mask(prefixLength) xor 0xffffffffL)
        val scanPrefix = maxOf(prefixLength, maxPrefix)
        val first = ip and mask(scanPrefix)
        val last = first or (mask(scanPrefix) xor 0xffffffffL)
        // /31 point-to-point links have no network or broadcast address.
        val hosts = (first..last)
            .filter { prefixLength == 31 || (it != network && it != broadcast) }
            .map { formatIpv4(it) }
        return HostRange("${formatIpv4(first)}/$scanPrefix", hosts, capped = scanPrefix != prefixLength)
    }
}
