package com.wifiscope.app.data.model

/** One candidate channel with its computed interference. */
data class ChannelLoad(
    val band: Band,
    val channel: Int,
    val frequencyMHz: Int,
    /** Sum of neighbour energy landing on this 20 MHz slot; 1.0 == one fully loaded network. */
    val load: Double,
    /** Number of BSSs that cover this whole slot. */
    val coChannelCount: Int,
    /** Number of BSSs that partially overlap this slot. */
    val adjacentCount: Int,
    val maxRssi: Int,
    val isDfs: Boolean,
    /** Eligible as a recommendation target (regulatory + user filters). */
    val candidate: Boolean,
    /** 0..4 stars, 4 = clean (mirrors the "channel rating" view of WiFi Analyzer). */
    val stars: Int,
) {
    val loadLabel: String get() = "%.2f".format(load)
}

/** Recommendation result for one band. */
data class ChannelAdvice(
    val band: Band,
    val bestChannel: Int,
    val alternativeChannels: List<Int>,
    val suggestedWidth: ChannelWidth,
    val ranked: List<ChannelLoad>,
    val crowdedChannels: List<Int>,
    val visibleBssCount: Int,
    val noClearChannel: Boolean,
)

enum class AdviceSeverity { CRITICAL, WARNING, INFO, POSITIVE }

/** Identifies the message template rendered from `strings.xml`. */
enum class AdviceKind {
    OPEN_NETWORK,
    WEP_NETWORK,
    WEAK_CIPHER,
    WPS_ENABLED,
    CONGESTED_BAND,
    CO_CHANNEL_CONFLICT,
    NO_CLEAR_CHANNEL,
    DFS_ONLY_CANDIDATES,
    BAND_40MHZ_IN_2G,
    WIDE_CHANNEL_IN_CONGESTION,
    DUPLICATE_SSID_CONFLICT,
    ROAMING_WITHOUT_FAST_BSS,
    CHANNEL_SPREAD_SUGGESTION,
    HIDDEN_NETWORKS,
    LEGACY_DEVICE_PRESENT,
    CURRENT_NOT_VISIBLE,
    CURRENT_WEAK_SIGNAL,
    CURRENT_NOISY,
    CURRENT_LEGACY_STANDARD,
    CURRENT_OPEN,
    PERMISSIONS_INCOMPLETE,
    LOCATION_SERVICE_OFF,
    WIFI_OFF,
    THROTTLED,
    HISTORY_TOO_SHORT,
    ALL_GOOD,
}

data class AdviceItem(
    val kind: AdviceKind,
    val severity: AdviceSeverity,
    val bssid: String? = null,
    val params: Map<String, String> = emptyMap(),
)

enum class ScoreGrade(val minScore: Int) {
    A(85),
    B(70),
    C(55),
    D(40),
    E(0);

    companion object {
        fun of(score: Int): ScoreGrade = entries.firstOrNull { score >= it.minScore } ?: E
    }
}

/** Per-BSSID breakdown of the 0..100 score. */
data class ApScore(
    val bssid: String,
    val total: Int,
    val securityPoints: Int,
    val channelPoints: Int,
    val signalPoints: Int,
    val stabilityPoints: Int,
    val interferenceLoad: Double,
    val issues: List<AdviceKind>,
) {
    val grade: ScoreGrade get() = ScoreGrade.of(total)
}

data class EnvironmentSummary(
    val apCount: Int,
    val uniqueSsidCount: Int,
    val bandCounts: Map<Band, Int>,
    val openCount: Int,
    val wepCount: Int,
    val weakCipherCount: Int,
    val wpa3Count: Int,
    val wpsCount: Int,
    val hiddenCount: Int,
    val roamingGroupCount: Int,
    val coChannelConflictCount: Int,
    val duplicateSsidConflictCount: Int,
    val averageRssi: Double?,
    val maxLoad: Map<Band, Double>,
    val standardCounts: Map<String, Int>,
)

/** Everything the Analyzer tab shows; recomputed on every accepted scan. */
data class AnalysisReport(
    val epochMs: Long,
    val channelAdvice: List<ChannelAdvice>,
    val scores: Map<String, ApScore>,
    val advisories: List<AdviceItem>,
    val environment: EnvironmentSummary,
    val currentBssid: String?,
) {
    val currentScore: ApScore? get() = currentBssid?.let { scores[it] }

    val criticalCount: Int get() = advisories.count { it.severity == AdviceSeverity.CRITICAL }
    val warningCount: Int get() = advisories.count { it.severity == AdviceSeverity.WARNING }

    fun adviceFor(bssid: String): List<AdviceItem> = advisories.filter { it.bssid == bssid }

    companion object {
        val EMPTY = AnalysisReport(
            epochMs = 0L,
            channelAdvice = emptyList(),
            scores = emptyMap(),
            advisories = emptyList(),
            environment = EnvironmentSummary(
                apCount = 0,
                uniqueSsidCount = 0,
                bandCounts = emptyMap(),
                openCount = 0,
                wepCount = 0,
                weakCipherCount = 0,
                wpa3Count = 0,
                wpsCount = 0,
                hiddenCount = 0,
                roamingGroupCount = 0,
                coChannelConflictCount = 0,
                duplicateSsidConflictCount = 0,
                averageRssi = null,
                maxLoad = emptyMap(),
                standardCounts = emptyMap(),
            ),
            currentBssid = null,
        )
    }
}
