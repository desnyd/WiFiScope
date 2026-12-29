package com.wifiscope.app.data.model

/** Lifecycle of a scan request, surfaced in the toolbar and the "why is nothing updating" banner. */
enum class ScanPhase {
    IDLE,
    REQUESTED,
    RUNNING,
    SUCCESS,
    THROTTLED,
    SKIPPED,
    PERMISSION_MISSING,
    WIFI_DISABLED,
    LOCATION_DISABLED,
    EMPTY_RESULT,
    ERROR,
}

data class ScanStats(
    val startedAtEpochMs: Long,
    val finishedAtEpochMs: Long,
    val phase: ScanPhase,
    val apCount: Int,
    val scansInWindow: Int,
    val quotaPerWindow: Int,
    val retryAfterMs: Long,
    val requestAccepted: Boolean?,
) {
    val durationMs: Long get() = (finishedAtEpochMs - startedAtEpochMs).coerceAtLeast(0L)
}

/** One RSSI observation of a single BSSID, kept for the signal-over-time chart. */
data class SignalSample(
    val epochMs: Long,
    val rssi: Int,
)

/** Rolling history of the whole scan environment, one entry per scan cycle. */
data class HistoryRecord(
    val epochMs: Long,
    val rssiByBssid: Map<String, Int>,
)

data class ScanSnapshot(
    val epochMs: Long,
    val accessPoints: List<AccessPoint>,
    val stats: ScanStats,
) {
    val isEmpty: Boolean get() = accessPoints.isEmpty()
    val byBand: Map<Band, List<AccessPoint>>
        get() = accessPoints.groupBy { it.band }
}
