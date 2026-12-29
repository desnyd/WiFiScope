package com.wifiscope.app.data

/** Outcome of parsing the user's port list. */
data class PortListResult(val ports: List<Int>, val invalid: List<String>, val tooMany: Boolean) {
    val isValid: Boolean get() = ports.isNotEmpty() && invalid.isEmpty() && !tooMany

    /** Canonical form stored in settings (understood by `Settings.portList()`). */
    fun normalized(): String = ports.joinToString(",")
}

/** Parses "22, 80 443;8000-8010" style lists. */
object PortList {
    const val MAX_PORTS = 1024

    fun parse(text: String): PortListResult {
        val ports = sortedSetOf<Int>()
        val invalid = mutableListOf<String>()
        var tooMany = false
        text.replace(Regex("\\s*-\\s*"), "-")
            .split(Regex("[,;，；、\\s]+"))
            .filter { it.isNotEmpty() }
            .forEach { token ->
                val bounds = token.split('-')
                val numbers = bounds.mapNotNull { it.toIntOrNull()?.takeIf { port -> port in 1..65535 } }
                if (bounds.size > 2 || numbers.size != bounds.size || numbers.first() > numbers.last()) {
                    invalid += token
                } else if (numbers.last() - numbers.first() >= MAX_PORTS) {
                    tooMany = true
                } else {
                    ports.addAll(numbers.first()..numbers.last())
                    if (ports.size > MAX_PORTS) tooMany = true
                }
            }
        return PortListResult(ports.toList().take(MAX_PORTS), invalid, tooMany)
    }
}
