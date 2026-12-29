package com.wifiscope.app.core

import com.wifiscope.app.data.model.AccessPoint
import kotlin.math.roundToInt

/**
 * RSSI smoothing / missing-AP handling, modelled on WiFi Analyzer's scan cache
 * (`scanner/Cache.kt`): consecutive scans are averaged so the bars do not jump around, and an AP
 * that disappears from a few scans is dropped so it does not linger at a stale strength.
 *
 * The window shrinks as the refresh gets slower (fast refresh needs more averaging):
 * `<2s -> 4`, `<5s -> 3`, `<10s -> 2`, otherwise 1 (raw values).
 */
class RssiSmoother(initialWindowSize: Int = 2) {

    private class Entry(var smoothed: Double, var missedScans: Int)

    private val entries = HashMap<String, Entry>()
    private var windowSize: Int = initialWindowSize.coerceAtLeast(1)

    fun setWindow(size: Int) {
        windowSize = size.coerceAtLeast(1)
    }

    fun currentWindow(): Int = windowSize

    /**
     * Returns a copy of [accessPoints] with smoothed RSSI. Must only be called once per fresh
     * scan result, otherwise the same sample is averaged twice.
     */
    fun apply(accessPoints: List<AccessPoint>): List<AccessPoint> {
        if (windowSize <= 1) {
            entries.clear()
            return accessPoints
        }
        val seen = HashSet<String>(accessPoints.size)
        val result = accessPoints.map { ap ->
            val key = ap.bssid
            seen += key
            val previous = entries[key]
            // The unrounded value is kept, otherwise small steps are rounded away forever.
            val exact =
                if (previous == null) {
                    ap.rssi.toDouble()
                } else {
                    ((windowSize - 1) * previous.smoothed + ap.rssi) / windowSize
                }
            val smoothed = exact.roundToInt()
            entries[key] = Entry(exact, 0)
            if (smoothed == ap.rssi) ap else ap.copy(rssi = smoothed)
        }

        val iterator = entries.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.key in seen) continue
            entry.value.missedScans += 1
            if (entry.value.missedScans > windowSize) iterator.remove()
        }
        return result
    }

    fun smoothedOf(bssid: String): Int? = entries[bssid]?.smoothed?.roundToInt()

    fun reset() = entries.clear()

    companion object {
        fun windowForInterval(intervalMillis: Long): Int = when {
            intervalMillis < 2_000L -> 4
            intervalMillis < 5_000L -> 3
            intervalMillis < 10_000L -> 2
            else -> 1
        }
    }
}
