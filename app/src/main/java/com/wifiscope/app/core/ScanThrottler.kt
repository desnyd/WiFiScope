package com.wifiscope.app.core

/**
 * Client-side guard for the Android Wi-Fi scan quota.
 *
 * Platform behaviour (Android 8.1+): the foreground quota is **4 `startScan()` requests per
 * 2 minutes**, and *all* background apps share **1 scan per 30 minutes** (Android 9+).
 * `startScan()` returns `false` when it is refused, and `getScanResults()` then still returns the
 * previous (possibly stale) cache - which is why the app must not present results as fresh unless
 * `EXTRA_RESULTS_UPDATED` was true.
 *
 * Users can disable the throttle in *Settings ▸ Location ▸ Wi-Fi scanning* on Android 11+
 * ([android.net.wifi.WifiManager.isScanThrottleEnabled]); the app keeps the guard anyway so the
 * radio is not hammered, but shows the remaining budget.
 */
class ScanThrottler(
    val quotaPerWindow: Int = DEFAULT_QUOTA,
    val windowMillis: Long = DEFAULT_WINDOW_MILLIS,
    private val clock: () -> Long = System::currentTimeMillis,
) {

    private val requests = ArrayDeque<Long>()

    /** Drops timestamps that fell out of the sliding window. */
    private fun prune(now: Long = clock()) {
        // Wall clock set back: without this the guard would stay shut until the old time returns.
        if (requests.isNotEmpty() && requests.last() > now) {
            val clamped = requests.map { minOf(it, now) }
            requests.clear()
            requests.addAll(clamped)
        }
        while (requests.isNotEmpty() && now - requests.first() >= windowMillis) {
            requests.removeFirst()
        }
    }

    fun used(): Int {
        prune()
        return requests.size
    }

    fun remaining(): Int = (quotaPerWindow - used()).coerceAtLeast(0)

    fun canRequest(now: Long = clock()): Boolean {
        prune(now)
        return requests.size < quotaPerWindow
    }

    /** Registers a request; returns false when it was over budget (the request is not recorded). */
    fun tryAcquire(now: Long = clock()): Boolean {
        prune(now)
        if (requests.size >= quotaPerWindow) return false
        requests.addLast(now)
        return true
    }

    /** Milliseconds until a slot frees up, 0 when a scan may start immediately. */
    fun retryAfterMillis(now: Long = clock()): Long {
        prune(now)
        if (requests.size < quotaPerWindow) return 0L
        val oldest = requests.first()
        return (windowMillis - (now - oldest)).coerceAtLeast(0L)
    }

    fun reset() = requests.clear()

    /** Human hint for the banner, e.g. `2 / 4 · 43s`. */
    fun summary(): String = "${remaining()} / $quotaPerWindow · ${(retryAfterMillis() / 1000L)}s"

    companion object {
        const val DEFAULT_QUOTA = 4
        const val DEFAULT_WINDOW_MILLIS = 120_000L

        /** Background budget, used only to explain why a background refresh did nothing. */
        const val BACKGROUND_QUOTA = 1
        const val BACKGROUND_WINDOW_MILLIS = 30 * 60_000L

        /** Shortest sane auto-refresh period given the foreground quota. */
        const val MIN_AUTO_INTERVAL_MILLIS = 30_000L

        fun allowedIntervalsMillis(): List<Long> =
            listOf(5_000L, 10_000L, 15_000L, 30_000L, 60_000L, 120_000L, 300_000L)
    }
}
