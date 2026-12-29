package com.wifiscope.app.data.tools

import com.wifiscope.app.data.cancellableBlocking
import kotlinx.coroutines.ensureActive
import java.io.IOException
import kotlin.coroutines.coroutineContext

data class PingSummary(val sent: Int, val received: Int, val minMs: Double?, val avgMs: Double?, val maxMs: Double?) {
    val lossPercent: Int get() = if (sent <= 0) 0 else ((sent - received).coerceAtLeast(0) * 100) / sent
}

data class TraceHop(val ttl: Int, val address: String?, val timeMs: Double?, val reached: Boolean)

/** Pure parsing of the Android/iputils `ping` output. */
object PingParser {
    private val time = Regex("time[=<]\\s*([0-9.]+)\\s*ms")
    private val transmitted = Regex("(\\d+) packets transmitted")
    private val from = Regex("^From (.+?)(?::\\s|\\s)icmp_seq")
    private val replyFrom = Regex("bytes from (.+?):\\s")
    private val host = Regex("^[A-Za-z0-9_][A-Za-z0-9._:%-]*$")

    /** Rejects anything that could be read as a `ping` option. */
    fun isValidHost(value: String): Boolean = value.length <= 253 && host.matches(value)

    fun replyTimeMs(line: String): Double? =
        if (!line.contains("bytes from") || line.contains("(DUP!)")) null else time.find(line)?.groupValues?.get(1)?.toDoubleOrNull()

    fun transmittedCount(line: String): Int? = transmitted.find(line)?.groupValues?.get(1)?.toIntOrNull()

    /** `name (1.2.3.4)` or a bare address. */
    private fun address(raw: String): String = raw.substringAfter('(').substringBefore(')').trim()

    fun timeExceededFrom(line: String): String? {
        if (!line.contains("exceeded", ignoreCase = true)) return null
        return from.find(line)?.groupValues?.get(1)?.let { address(it) }
    }

    fun replyAddress(line: String): String? = replyFrom.find(line)?.groupValues?.get(1)?.let { address(it) }

    fun summarize(sent: Int, times: List<Double>): PingSummary = PingSummary(
        sent = sent,
        received = times.size,
        minMs = times.minOrNull(),
        avgMs = if (times.isEmpty()) null else times.sum() / times.size,
        maxMs = times.maxOrNull(),
    )
}

/** Wrapper around the system `ping` binary (no raw sockets or root needed). */
object SystemPing {

    private fun start(args: List<String>): Process =
        ProcessBuilder(listOf("ping") + args).redirectErrorStream(true).start()

    /** One echo request with a one second timeout. Blocking. */
    fun isAlive(ip: String): Boolean {
        if (!PingParser.isValidHost(ip)) return false
        var process: Process? = null
        return try {
            val started = start(listOf("-n", "-c", "1", "-W", "1", "-w", "2", ip))
            process = started
            started.inputStream.bufferedReader().use { it.readText() }
            started.waitFor() == 0
        } catch (e: Exception) {
            false
        } finally {
            process?.destroy()
        }
    }

    /** Runs `ping` and hands each output line to [onLine]; destroyed on cancellation. */
    private suspend fun run(args: List<String>, onLine: (String) -> Unit) {
        val process = start(args)
        cancellableBlocking({ process.destroy() }) {
            process.inputStream.bufferedReader().useLines { lines -> lines.forEach(onLine) }
            process.waitFor()
        }
    }

    /**
     * Pings [host] [count] times, reporting each reply time. Throws [IOException] with the
     * tool's message when nothing could be sent (unknown host, unreachable network, ...).
     */
    suspend fun ping(host: String, count: Int, onReply: (Double) -> Unit): PingSummary {
        require(PingParser.isValidHost(host))
        val times = mutableListOf<Double>()
        var sent: Int? = null
        var lastLine = ""
        run(listOf("-n", "-c", count.toString(), "-W", "2", host)) { line ->
            PingParser.replyTimeMs(line)?.let {
                times += it
                onReply(it)
            }
            PingParser.transmittedCount(line)?.let { sent = it }
            if (line.isNotBlank()) lastLine = line
        }
        coroutineContext.ensureActive()
        val transmitted = sent ?: throw IOException(lastLine)
        return PingParser.summarize(transmitted, times)
    }

    /**
     * One probe per TTL. `ping` prints no round trip time for "time exceeded" answers, so the time
     * of intermediate hops is the measured process duration and therefore approximate.
     */
    suspend fun traceroute(host: String, maxHops: Int = 30, onHop: (TraceHop) -> Unit) {
        require(PingParser.isValidHost(host))
        var silent = 0
        for (ttl in 1..maxHops) {
            coroutineContext.ensureActive()
            var exceeded: String? = null
            var reply: String? = null
            var replyTime: Double? = null
            var elapsed: Double? = null
            var error: String? = null
            val started = System.nanoTime()
            run(listOf("-n", "-c", "1", "-W", "2", "-t", ttl.toString(), host)) { line ->
                PingParser.timeExceededFrom(line)?.let {
                    exceeded = it
                    elapsed = (System.nanoTime() - started) / 1_000_000.0
                }
                PingParser.replyTimeMs(line)?.let {
                    replyTime = it
                    reply = PingParser.replyAddress(line)
                }
                if (line.startsWith("ping:") || line.startsWith("connect:")) error = line
            }
            coroutineContext.ensureActive()
            error?.let { throw IOException(it) }
            val address = reply ?: exceeded
            val reached = replyTime != null
            onHop(TraceHop(ttl, address, replyTime ?: elapsed, reached))
            silent = if (address == null) silent + 1 else 0
            if (reached || silent >= 8) return
        }
    }
}
