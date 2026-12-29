package com.wifiscope.app.ui

import com.wifiscope.app.core.Permissions
import com.wifiscope.app.data.model.AccessPoint
import com.wifiscope.app.data.model.ApScore
import com.wifiscope.app.data.model.Band
import com.wifiscope.app.data.model.FilterState
import com.wifiscope.app.data.model.SecurityKind

/**
 * Pure filtering / sorting for the access point list. Kept free of Compose so it can be unit
 * tested (`ApFilteringTest`) and reused by the exporter.
 */
object ApFiltering {

    fun matches(ap: AccessPoint, filter: FilterState): Boolean {
        if (ap.isHidden && filter.hideHidden) return false
        if (ap.band !in filter.bands && filter.bands.isNotEmpty()) return false
        if (ap.rssi < filter.minRssi) return false
        if (filter.kinds.isNotEmpty() && ap.security.kind !in filter.kinds) return false
        val query = filter.query.trim()
        if (query.isNotEmpty()) {
            val haystack = listOfNotNull(
                ap.ssid,
                ap.bssid,
                ap.vendor,
                ap.channel.toString(),
                ap.frequencyMHz.toString(),
                ap.security.kind.name,
                ap.standard.label,
                ap.standard.generation,
            ).joinToString(" ").lowercase()
            if (!haystack.contains(query.lowercase())) return false
        }
        return true
    }

    fun apply(
        accessPoints: List<AccessPoint>,
        filter: FilterState,
        distances: Map<String, Double> = emptyMap(),
        scores: Map<String, ApScore> = emptyMap(),
    ): List<AccessPoint> {
        val filtered = accessPoints.filter { matches(it, filter) }
        val deduped = if (filter.onlyStrongestPerSsid) strongestPerSsid(filtered) else filtered
        return sort(deduped, filter, distances, scores)
    }

    /** Keeps only the strongest BSS per SSID (hidden networks keep their own entry). */
    fun strongestPerSsid(accessPoints: List<AccessPoint>): List<AccessPoint> =
        accessPoints
            .groupBy { if (it.isHidden) "hidden:${it.bssid}" else "${it.ssid.lowercase()}|${it.band.key}" }
            .map { (_, group) -> group.maxByOrNull { it.rssi } ?: group.first() }

    fun sort(
        accessPoints: List<AccessPoint>,
        filter: FilterState,
        distances: Map<String, Double> = emptyMap(),
        scores: Map<String, ApScore> = emptyMap(),
    ): List<AccessPoint> {
        // The connected network always floats to the top, matching WiFi Analyzer / Network Analyzer.
        val comparator: Comparator<AccessPoint> = when (filter.sortKey) {
            com.wifiscope.app.data.model.SortKey.RSSI -> compareBy { -it.rssi }
            com.wifiscope.app.data.model.SortKey.SSID -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.ssid }
            com.wifiscope.app.data.model.SortKey.CHANNEL -> compareBy({ it.band.ordinal }, { it.channel })
            com.wifiscope.app.data.model.SortKey.BAND -> compareBy({ it.band.ordinal }, { -it.rssi })
            com.wifiscope.app.data.model.SortKey.SECURITY -> compareBy({ it.security.grade.ordinal }, { -it.rssi })
            com.wifiscope.app.data.model.SortKey.VENDOR -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.vendor ?: "" }
            com.wifiscope.app.data.model.SortKey.DISTANCE -> compareBy { distanceValue(distances, it) }
            com.wifiscope.app.data.model.SortKey.SCORE -> compareBy { -(scores[it.bssid]?.total ?: -1) }
            com.wifiscope.app.data.model.SortKey.SEEN -> compareBy { -it.seenAtEpochMs }
        }

        val sorted = accessPoints.sortedWith(
            compareByDescending<AccessPoint> { it.isCurrentNetwork }
                .thenComparator { a, b -> if (filter.ascending) comparator.compare(b, a) else comparator.compare(a, b) }
                .thenBy { it.bssid },
        )
        return sorted
    }

    private fun distanceValue(distances: Map<String, Double>, ap: AccessPoint): Double {
        val value = distances[ap.bssid] ?: return Double.MAX_VALUE
        return if (value.isNaN()) Double.MAX_VALUE else value
    }

    /** Band summary shown above the list and in the filter bar. */
    data class BandSummary(val band: Band, val count: Int, val bestRssi: Int?)

    fun bandSummary(accessPoints: List<AccessPoint>): List<BandSummary> =
        Band.SCAN_ORDER.mapNotNull { band ->
            val group = accessPoints.filter { it.band == band }
            if (group.isEmpty()) null else BandSummary(band, group.size, group.maxOfOrNull { it.rssi })
        }

    /** Distinct security kinds present in the current scan, for the filter chips. */
    fun availableKinds(accessPoints: List<AccessPoint>): List<SecurityKind> =
        accessPoints.map { it.security.kind }.distinct().sortedBy { it.ordinal }

    /** Quick "how blocked am I" hint used by the banner. */
    fun blockedReason(permissions: Permissions.Status, wifiEnabled: Boolean): BlockedReason? = when {
        !wifiEnabled -> BlockedReason.WIFI_OFF
        !permissions.canScan -> BlockedReason.PERMISSION
        permissions.locationBlocking -> BlockedReason.LOCATION_SERVICE
        else -> null
    }

    enum class BlockedReason { WIFI_OFF, PERMISSION, LOCATION_SERVICE }
}
