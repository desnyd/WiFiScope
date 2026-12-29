package com.wifiscope.app.data.model

/** Column the AP list can be sorted by. */
enum class SortKey {
    RSSI,
    SSID,
    CHANNEL,
    BAND,
    SECURITY,
    VENDOR,
    DISTANCE,
    SCORE,
    SEEN,
}

/**
 * Derived list filter state (kept separate from persisted settings so the UI can hold a draft).
 */
data class FilterState(
    val query: String = "",
    val bands: Set<Band> = Band.SCAN_ORDER.toSet(),
    val minRssi: Int = -100,
    val kinds: Set<SecurityKind> = emptySet(),
    val hideHidden: Boolean = false,
    val onlyStrongestPerSsid: Boolean = false,
    val hideDuplicatesOfConnected: Boolean = false,
    val sortKey: SortKey = SortKey.RSSI,
    val ascending: Boolean = false,
) {
    val hasActiveFilter: Boolean
        get() = query.isNotBlank() ||
            bands.size != Band.SCAN_ORDER.size ||
            minRssi > -100 ||
            kinds.isNotEmpty() ||
            hideHidden ||
            onlyStrongestPerSsid

    val bandFilterKeys: List<String> get() = bands.map { it.key }
}
