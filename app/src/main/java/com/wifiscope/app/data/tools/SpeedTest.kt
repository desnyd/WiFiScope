package com.wifiscope.app.data.tools

import com.wifiscope.app.data.cancellableBlocking
import kotlinx.coroutines.ensureActive
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.coroutineContext

/** HTTP latency / download / upload measurement against Cloudflare's public speed endpoints. */
object SpeedTest {
    private const val BASE = "https://speed.cloudflare.com"
    private const val DOWNLOAD_BYTES = 25_000_000L
    private const val UPLOAD_BYTES = 5_000_000
    private const val MAX_DOWNLOAD_NANOS = 10_000_000_000L
    private const val LATENCY_SAMPLES = 5
    private const val TIMEOUT_MS = 10_000

    fun megabitsPerSecond(bytes: Long, nanos: Long): Double =
        if (nanos <= 0L) 0.0 else bytes * 8.0 * 1_000.0 / nanos

    fun median(values: List<Double>): Double? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[middle] else (sorted[middle - 1] + sorted[middle]) / 2
    }

    private fun open(path: String): HttpURLConnection =
        (URL(BASE + path).openConnection() as HttpURLConnection).apply {
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            useCaches = false
            setRequestProperty("Accept-Encoding", "identity")
        }

    private fun HttpURLConnection.requireOk() {
        val code = responseCode
        if (code !in 200..299) throw IOException("HTTP $code")
    }

    /** Median time of small requests in milliseconds. */
    suspend fun latencyMs(): Double {
        val samples = mutableListOf<Double>()
        // The first request includes DNS and TLS setup and is discarded.
        repeat(LATENCY_SAMPLES + 1) { index ->
            coroutineContext.ensureActive()
            val connection = open("/__down?bytes=0")
            var elapsed = 0.0
            // No disconnect after success, so the TLS connection is reused.
            val finished = AtomicBoolean(false)
            cancellableBlocking({ if (!finished.get()) connection.disconnect() }) {
                val started = System.nanoTime()
                connection.requireOk()
                connection.inputStream.use { it.readBytes() }
                elapsed = (System.nanoTime() - started) / 1_000_000.0
                finished.set(true)
            }
            if (index > 0) samples += elapsed
        }
        return median(samples) ?: throw IOException("no samples")
    }

    /** Downloads for at most ten seconds and returns Mbit/s. */
    suspend fun downloadMbps(): Double {
        val connection = open("/__down?bytes=$DOWNLOAD_BYTES")
        return cancellableBlocking({ connection.disconnect() }) {
            connection.requireOk()
            val buffer = ByteArray(64 * 1024)
            var total = 0L
            val started = System.nanoTime()
            connection.inputStream.use { input ->
                while (System.nanoTime() - started < MAX_DOWNLOAD_NANOS) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                }
            }
            megabitsPerSecond(total, System.nanoTime() - started)
        }
    }

    /** Uploads a fixed payload and returns Mbit/s, measured until the server has answered. */
    suspend fun uploadMbps(): Double {
        val connection = open("/__up")
        return cancellableBlocking({ connection.disconnect() }) {
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/octet-stream")
            connection.setFixedLengthStreamingMode(UPLOAD_BYTES)
            val chunk = ByteArray(64 * 1024)
            connection.connect() // DNS and TLS setup must not count as upload time
            val started = System.nanoTime()
            connection.outputStream.use { output ->
                var remaining = UPLOAD_BYTES
                while (remaining > 0) {
                    val size = minOf(remaining, chunk.size)
                    output.write(chunk, 0, size)
                    remaining -= size
                }
            }
            connection.requireOk()
            megabitsPerSecond(UPLOAD_BYTES.toLong(), System.nanoTime() - started)
        }
    }
}
