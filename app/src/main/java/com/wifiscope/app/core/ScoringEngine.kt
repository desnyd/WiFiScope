package com.wifiscope.app.core

import com.wifiscope.app.data.model.AccessPoint
import com.wifiscope.app.data.model.AdviceItem
import com.wifiscope.app.data.model.AdviceKind
import com.wifiscope.app.data.model.AdviceSeverity
import com.wifiscope.app.data.model.AnalysisReport
import com.wifiscope.app.data.model.ApScore
import com.wifiscope.app.data.model.Band
import com.wifiscope.app.data.model.ChannelWidth
import com.wifiscope.app.data.model.Cipher
import com.wifiscope.app.data.model.EnvironmentSummary
import com.wifiscope.app.data.model.NetworkGroup
import com.wifiscope.app.data.model.ScoreGrade
import com.wifiscope.app.data.model.SecurityKind
import com.wifiscope.app.data.model.SignalSample
import java.util.Locale

data class AnalysisConfig(
    val advisor: AdvisorConfig = AdvisorConfig.DEFAULT,
    /** How many RSSI samples take part in the stability score. */
    val stabilityWindow: Int = 12,
    /** Keeps the advisory list bounded in dense environments. */
    val maxItemsPerKind: Int = 5,
) {
    companion object {
        val DEFAULT = AnalysisConfig()

        const val MAX_SECURITY_POINTS = 40
        const val MAX_CHANNEL_POINTS = 30
        const val MAX_SIGNAL_POINTS = 20
        const val MAX_STABILITY_POINTS = 10
    }
}

/**
 * Turns a scan into a score per BSS, a channel recommendation per band and a list of human
 * readable findings.
 *
 * Score budget (100 points):
 *  * security 0..40 - from [com.wifiscope.app.data.model.SecurityGrade], minus a WPS penalty
 *  * channel 0..30 - how much foreign energy overlaps this BSS (co/adjacent channel interference)
 *  * signal 0..20 - the received level itself
 *  * stability 0..10 - stddev of the recent RSSI history (jitter / flapping detection)
 *
 * Everything is deterministic and pure Kotlin, so the same scan always yields the same report and
 * the rules are unit testable (`ScoringEngineTest`).
 */
object ScoringEngine {

    fun analyze(
        accessPoints: List<AccessPoint>,
        history: Map<String, List<SignalSample>>,
        currentBssid: String?,
        config: AnalysisConfig = AnalysisConfig.DEFAULT,
    ): AnalysisReport {
        val bands = Band.SCAN_ORDER.filter { band -> band != Band.UNKNOWN && accessPoints.any { it.band == band } }
        val advice = bands.map { band ->
            ChannelAdvisor.advise(band, accessPoints, currentBssid, config.advisor)
        }

        val scores = accessPoints.associate { ap ->
            ap.bssid to scoreOf(ap, accessPoints, history[ap.bssid], config)
        }

        val advisories = buildList {
            addAll(securityAdvisories(accessPoints, config))
            addAll(radioAdvisories(accessPoints, advice, config))
            addAll(networkGroupAdvisories(accessPoints, config))
            addAll(currentConnectionAdvisories(accessPoints, history, currentBssid, config))
            if (isEmpty() || all { it.severity == AdviceSeverity.POSITIVE || it.severity == AdviceSeverity.INFO }) {
                add(AdviceItem(AdviceKind.ALL_GOOD, AdviceSeverity.POSITIVE))
            }
        }

        return AnalysisReport(
            epochMs = System.currentTimeMillis(),
            channelAdvice = advice,
            scores = scores,
            advisories = advisories,
            environment = summarize(accessPoints, advice),
            currentBssid = currentBssid,
        )
    }

    // region scoring

    fun scoreOf(
        ap: AccessPoint,
        accessPoints: List<AccessPoint>,
        samples: List<SignalSample>?,
        config: AnalysisConfig = AnalysisConfig.DEFAULT,
    ): ApScore {
        val security = securityPoints(ap)
        val interference = ChannelAdvisor.interferenceSuffered(ap, accessPoints)
        val channel = channelPoints(interference)
        val signal = signalPoints(ap.rssi)
        val stability = stabilityPoints(samples, config.stabilityWindow)

        val issues = buildList {
            when (ap.security.kind) {
                SecurityKind.OPEN -> add(AdviceKind.OPEN_NETWORK)
                SecurityKind.WEP -> add(AdviceKind.WEP_NETWORK)
                else -> Unit
            }
            if (ap.security.hasLegacyCipher) add(AdviceKind.WEAK_CIPHER)
            if (ap.security.wpsRisk) add(AdviceKind.WPS_ENABLED)
            if (interference >= 0.75) add(AdviceKind.CO_CHANNEL_CONFLICT)
            if (ap.band == Band.TWO_GHZ && ap.width.mhz > 20) add(AdviceKind.BAND_40MHZ_IN_2G)
            if (ap.standard.isPreN) add(AdviceKind.LEGACY_DEVICE_PRESENT)
        }

        return ApScore(
            bssid = ap.bssid,
            total = (security + channel + signal + stability).coerceIn(0, 100),
            securityPoints = security,
            channelPoints = channel,
            signalPoints = signal,
            stabilityPoints = stability,
            interferenceLoad = interference,
            issues = issues,
        )
    }

    fun securityPoints(ap: AccessPoint): Int {
        var points = ap.security.grade.score
        if (ap.security.wpsRisk) points -= 5
        if (ap.security.kind == SecurityKind.WPA3_TRANSITION && ap.security.hasLegacyCipher) points -= 3
        return points.coerceIn(0, AnalysisConfig.MAX_SECURITY_POINTS)
    }

    fun channelPoints(interference: Double): Int {
        val normalized = (interference / 1.5).coerceIn(0.0, 1.0)
        return ((1.0 - normalized) * AnalysisConfig.MAX_CHANNEL_POINTS).toInt()
    }

    fun signalPoints(rssi: Int): Int = when {
        rssi >= -50 -> 20
        rssi >= -55 -> 18
        rssi >= -60 -> 15
        rssi >= -65 -> 12
        rssi >= -70 -> 9
        rssi >= -75 -> 6
        rssi >= -80 -> 4
        rssi >= -85 -> 2
        else -> 0
    }

    fun stabilityPoints(samples: List<SignalSample>?, window: Int): Int {
        val values = samples?.takeLast(window.coerceAtLeast(2))?.map { it.rssi } ?: emptyList()
        if (values.size < 3) return (AnalysisConfig.MAX_STABILITY_POINTS * 0.6).toInt()
        val deviation = SignalStrength.standardDeviation(values)
        return when {
            deviation < 1.5 -> 10
            deviation < 3.0 -> 8
            deviation < 5.0 -> 6
            deviation < 8.0 -> 4
            deviation < 12.0 -> 2
            else -> 0
        }
    }

    // endregion

    // region advisories

    private fun securityAdvisories(
        accessPoints: List<AccessPoint>,
        config: AnalysisConfig,
    ): List<AdviceItem> = buildList {
        accessPoints.filter { it.security.kind == SecurityKind.OPEN }
            .sortedByDescending { it.rssi }
            .take(config.maxItemsPerKind)
            .forEach { add(AdviceItem(AdviceKind.OPEN_NETWORK, AdviceSeverity.WARNING, it.bssid, ssidParams(it))) }

        accessPoints.filter { it.security.kind == SecurityKind.WEP }
            .take(config.maxItemsPerKind)
            .forEach { add(AdviceItem(AdviceKind.WEP_NETWORK, AdviceSeverity.CRITICAL, it.bssid, ssidParams(it))) }

        accessPoints.filter { it.security.hasLegacyCipher && it.security.kind != SecurityKind.WEP }
            .take(config.maxItemsPerKind)
            .forEach { add(AdviceItem(AdviceKind.WEAK_CIPHER, AdviceSeverity.WARNING, it.bssid, ssidParams(it))) }

        accessPoints.filter { it.security.wpsRisk }
            .take(config.maxItemsPerKind)
            .forEach { add(AdviceItem(AdviceKind.WPS_ENABLED, AdviceSeverity.INFO, it.bssid, ssidParams(it))) }
    }

    private fun radioAdvisories(
        accessPoints: List<AccessPoint>,
        advice: List<com.wifiscope.app.data.model.ChannelAdvice>,
        config: AnalysisConfig,
    ): List<AdviceItem> = buildList {
        val advisor = config.advisor
        advice.forEach { bandAdvice ->
            val best = bandAdvice.ranked.firstOrNull { it.channel == bandAdvice.bestChannel }
            val bandLabel = bandAdvice.band.label
            if (bandAdvice.noClearChannel) {
                add(
                    AdviceItem(
                        AdviceKind.NO_CLEAR_CHANNEL,
                        AdviceSeverity.WARNING,
                        params = mapOf(KEY_BAND to bandLabel),
                    ),
                )
            }
            if (bandAdvice.band == Band.FIVE_GHZ && best != null && best.isDfs && !advisor.includeDfs) {
                add(
                    AdviceItem(
                        AdviceKind.DFS_ONLY_CANDIDATES,
                        AdviceSeverity.INFO,
                        params = mapOf(KEY_BAND to bandLabel, KEY_CHANNEL to best.channel.toString()),
                    ),
                )
            }
            val bestLoad = best?.load ?: 0.0
            if (bestLoad >= advisor.crowdedLoad) {
                add(
                    AdviceItem(
                        AdviceKind.CONGESTED_BAND,
                        AdviceSeverity.WARNING,
                        params = mapOf(
                            KEY_BAND to bandLabel,
                            KEY_CHANNEL to bandAdvice.bestChannel.toString(),
                            KEY_LOAD to String.format(Locale.US, "%.2f", bestLoad),
                        ),
                    ),
                )
            }
        }

        accessPoints.filter { it.band == Band.TWO_GHZ && it.width.mhz > 20 }
            .distinctBy { it.bssid }
            .take(config.maxItemsPerKind)
            .forEach {
                add(
                    AdviceItem(
                        AdviceKind.BAND_40MHZ_IN_2G,
                        AdviceSeverity.WARNING,
                        it.bssid,
                        ssidParams(it) + (KEY_WIDTH to "${it.width.mhz}"),
                    ),
                )
            }

        val congested = accessPoints
            .filter { it.width.mhz >= 160 }
            .groupBy { it.band }
            .filter { (_, aps) ->
                val load = aps.sumOf { ChannelAdvisor.interferenceSuffered(it, accessPoints) } / aps.size
                load > advisor.crowdedLoad / 2
            }
        congested.forEach { (band, aps) ->
            add(
                AdviceItem(
                    AdviceKind.WIDE_CHANNEL_IN_CONGESTION,
                    AdviceSeverity.WARNING,
                    params = mapOf(
                        KEY_BAND to band.label,
                        KEY_COUNT to aps.size.toString(),
                    ),
                ),
            )
        }

        val hidden = accessPoints.count { it.isHidden }
        if (hidden > 0) {
            add(AdviceItem(AdviceKind.HIDDEN_NETWORKS, AdviceSeverity.INFO, params = mapOf(KEY_COUNT to hidden.toString())))
        }
    }

    private fun networkGroupAdvisories(
        accessPoints: List<AccessPoint>,
        config: AnalysisConfig,
    ): List<AdviceItem> {
        val groups = groupNetworks(accessPoints)
        val advisories = mutableListOf<AdviceItem>()

        groups.filter { it.value.size > 1 }.forEach { (_, aps) ->
            val kinds = aps.map { it.security.kind }.distinct()
            if (kinds.size > 1) {
                advisories += AdviceItem(
                    AdviceKind.DUPLICATE_SSID_CONFLICT,
                    AdviceSeverity.WARNING,
                    bssid = aps.maxByOrNull { it.rssi }?.bssid,
                    params = mapOf(
                        KEY_SSID to aps.first().ssid,
                        KEY_COUNT to aps.size.toString(),
                        KEY_SECURITY to kinds.joinToString("/") { it.name },
                    ),
                )
            }

            if (aps.size > 1 && aps.none { it.security.isManaged }) {
                val strongPeers = aps.filter { it.rssi >= -65 }
                val sameChannelPeers = strongPeers.groupBy { it.band to it.channel }.values.firstOrNull { it.size > 1 }
                if (sameChannelPeers != null) {
                    advisories += AdviceItem(
                        AdviceKind.CHANNEL_SPREAD_SUGGESTION,
                        AdviceSeverity.WARNING,
                        bssid = sameChannelPeers.first().bssid,
                        params = ssidParams(sameChannelPeers.first()) + (KEY_CHANNEL to sameChannelPeers.first().channel.toString()),
                    )
                } else if (strongPeers.map { it.band to it.channel }.distinct().size > 1) {
                    advisories += AdviceItem(
                        AdviceKind.ROAMING_WITHOUT_FAST_BSS,
                        AdviceSeverity.INFO,
                        bssid = strongPeers.first().bssid,
                        params = mapOf(KEY_SSID to aps.first().ssid, KEY_COUNT to strongPeers.size.toString()),
                    )
                }
            }
        }
        return advisories.take(config.maxItemsPerKind * 2)
    }

    private fun currentConnectionAdvisories(
        accessPoints: List<AccessPoint>,
        history: Map<String, List<SignalSample>>,
        currentBssid: String?,
        config: AnalysisConfig,
    ): List<AdviceItem> {
        if (currentBssid == null) return emptyList()
        val current = accessPoints.firstOrNull { it.bssid == currentBssid } ?: return listOf(
            AdviceItem(AdviceKind.CURRENT_NOT_VISIBLE, AdviceSeverity.INFO),
        )

        val advisories = mutableListOf<AdviceItem>()
        if (current.rssi < -72) {
            advisories += AdviceItem(
                AdviceKind.CURRENT_WEAK_SIGNAL,
                AdviceSeverity.WARNING,
                currentBssid,
                ssidParams(current) + (KEY_RSSI to "${current.rssi}"),
            )
        }
        val samples = history[currentBssid].orEmpty().takeLast(config.stabilityWindow).map { it.rssi }
        if (samples.size >= 4 && SignalStrength.standardDeviation(samples) >= 8.0) {
            advisories += AdviceItem(
                AdviceKind.CURRENT_NOISY,
                AdviceSeverity.WARNING,
                currentBssid,
                ssidParams(current),
            )
        }
        if (current.standard.isPreN || current.standard == WifiStandard.N) {
            advisories += AdviceItem(
                AdviceKind.CURRENT_LEGACY_STANDARD,
                AdviceSeverity.INFO,
                currentBssid,
                ssidParams(current) + (KEY_STANDARD to current.standard.label),
            )
        }
        if (current.security.isOpenOrWep) {
            advisories += AdviceItem(AdviceKind.CURRENT_OPEN, AdviceSeverity.CRITICAL, currentBssid, ssidParams(current))
        }
        return advisories
    }

    // endregion

    fun groupNetworks(accessPoints: List<AccessPoint>): Map<String, List<AccessPoint>> =
        accessPoints.filter { !it.isHidden }
            .groupBy { it.ssid } // SSIDs are case sensitive

    fun networkGroups(accessPoints: List<AccessPoint>): List<NetworkGroup> =
        groupNetworks(accessPoints).map { (key, aps) ->
            NetworkGroup(
                key = key,
                ssid = aps.first().ssid,
                bssids = aps.map { it.bssid },
                bestRssi = aps.maxOf { it.rssi },
                worstRssi = aps.minOf { it.rssi },
                channels = aps.map { it.channel }.toSet(),
                bands = aps.map { it.band }.toSet(),
            )
        }.sortedWith(compareByDescending<NetworkGroup> { it.bssids.size }.thenByDescending { it.bestRssi })

    private fun summarize(
        accessPoints: List<AccessPoint>,
        advice: List<com.wifiscope.app.data.model.ChannelAdvice>,
    ): EnvironmentSummary {
        val groups = groupNetworks(accessPoints)
        val coChannel = accessPoints.groupBy { it.band to it.channel }
            .count { (_, aps) -> aps.size > 1 && aps.maxOf { it.rssi } >= -70 }
        val duplicateConflict = groups.count { (_, aps) -> aps.map { it.security.kind }.distinct().size > 1 && aps.size > 1 }

        return EnvironmentSummary(
            apCount = accessPoints.size,
            uniqueSsidCount = groups.keys.size,
            bandCounts = accessPoints.groupingBy { it.band }.eachCount(),
            openCount = accessPoints.count { it.security.isOpen },
            wepCount = accessPoints.count { it.security.kind == SecurityKind.WEP },
            weakCipherCount = accessPoints.count { it.security.hasLegacyCipher },
            wpa3Count = accessPoints.count {
                it.security.kind == SecurityKind.WPA3_PERSONAL ||
                    it.security.kind == SecurityKind.WPA3_ENTERPRISE ||
                    it.security.kind == SecurityKind.WPA3_TRANSITION
            },
            wpsCount = accessPoints.count { it.security.isWps },
            hiddenCount = accessPoints.count { it.isHidden },
            roamingGroupCount = groups.count { it.value.size > 1 },
            coChannelConflictCount = coChannel,
            duplicateSsidConflictCount = duplicateConflict,
            averageRssi = if (accessPoints.isEmpty()) null else accessPoints.map { it.rssi }.average(),
            maxLoad = advice.associate { it.band to (it.ranked.maxOfOrNull { entry -> entry.load } ?: 0.0) },
            standardCounts = accessPoints
                .groupingBy { it.standard.label.ifEmpty { "?" } }
                .eachCount(),
        )
    }

    private val WifiStandard.isPreN: Boolean
        get() = this == WifiStandard.A || this == WifiStandard.B || this == WifiStandard.G

    /** Grade helper reused by the UI when only a total is known. */
    fun gradeOf(total: Int): ScoreGrade = ScoreGrade.of(total)

    /** Width used by the "recommended width" chip when no advice exists yet. */
    val FALLBACK_WIDTH: ChannelWidth = ChannelWidth.W20

    /** Cipher list for the detail sheet, ordered for display. */
    fun cipherLabel(ciphers: Set<Cipher>): String = ciphers.joinToString("+") { it.token }

    const val KEY_SSID = "ssid"
    const val KEY_BSSID = "bssid"
    const val KEY_BAND = "band"
    const val KEY_CHANNEL = "channel"
    const val KEY_COUNT = "count"
    const val KEY_LOAD = "load"
    const val KEY_RSSI = "rssi"
    const val KEY_WIDTH = "width"
    const val KEY_SECURITY = "security"
    const val KEY_STANDARD = "standard"

    private fun ssidParams(ap: AccessPoint): Map<String, String> = mapOf(
        KEY_SSID to (if (ap.isHidden) "<hidden>" else ap.ssid),
        KEY_BSSID to ap.bssid,
        KEY_CHANNEL to ap.channel.toString(),
    )
}
