package com.wifiscope.app.core

import com.wifiscope.app.data.model.AccessPoint
import com.wifiscope.app.data.model.Band
import com.wifiscope.app.data.model.ChannelAdvice
import com.wifiscope.app.data.model.ChannelLoad
import com.wifiscope.app.data.model.ChannelWidth
import kotlin.math.min

data class AdvisorConfig(
    /** Offer DFS channels as recommendation targets (needs radar-capable APs; they can vacate). */
    val includeDfs: Boolean = false,
    /** Japan only channel 14 in the 2.4 GHz candidate set. */
    val includeChannel14: Boolean = false,
    /** Load above which a channel counts as crowded. */
    val crowdedLoad: Double = 1.0,
    /** Load below which a channel counts as clear. */
    val clearLoad: Double = 0.25,
    /** Extra cost added to DFS channels when picking a recommendation. */
    val dfsPenalty: Double = 0.25,
    /** How much worse a preferred 2.4 GHz channel (1/6/11) may be and still be recommended. */
    val preferredTolerance: Double = 0.15,
) {
    companion object {
        val DEFAULT = AdvisorConfig()
    }
}

/**
 * Channel recommendation, modelled on WiFi Analyzer's `ChannelRating` but with a continuous load
 * metric instead of star buckets only:
 *
 *  * every BSS contributes `overlap(its spectrum, this 20 MHz slot) / 20 MHz * weight(rssi)`
 *  * weight is linear in RSSI over [-100, -30] dBm, so a strong neighbour dominates
 *  * the connected BSS is excluded - the question being answered is "where should *my* AP move?"
 *  * a channel is a good candidate when the strongest overlapping signal is weak (few bars), and
 *    ties are broken by the number of overlapping BSSs, then by channel number
 */
object ChannelAdvisor {

    private val SLOT = ChannelWidth.W20

    private fun overlapWith(ap: AccessPoint, centerMHz: Int, width: ChannelWidth): Int =
        ap.spectrumSegments.sumOf { (center, apWidth) -> WifiChannels.overlapMHz(centerMHz, width, center, apWidth) }

    fun loadOf(
        channel: Int,
        band: Band,
        accessPoints: List<AccessPoint>,
        excludeBssid: String? = null,
    ): Double {
        val frequency = WifiChannels.frequencyOf(channel, band)
        if (frequency == 0) return 0.0
        return loadAt(frequency, accessPoints, excludeBssid)
    }

    private fun loadAt(
        frequencyMHz: Int,
        accessPoints: List<AccessPoint>,
        excludeBssid: String?,
    ): Double {
        var load = 0.0
        for (ap in accessPoints) {
            if (excludeBssid != null && ap.bssid == excludeBssid) continue
            val overlap = overlapWith(ap, frequencyMHz, SLOT)
            if (overlap == 0) continue
            load += overlap.toDouble() / SLOT.mhz * SignalStrength.interferenceWeight(ap.rssi)
        }
        return load
    }

    fun advise(
        band: Band,
        accessPoints: List<AccessPoint>,
        currentBssid: String?,
        config: AdvisorConfig = AdvisorConfig.DEFAULT,
    ): ChannelAdvice {
        val bandAps = accessPoints.filter { it.band == band }
        val channels = WifiChannels.channelsIn(band).filter { channel ->
            if (band == Band.TWO_GHZ && channel == 14) config.includeChannel14 else true
        }

        val loads = channels.mapNotNull { channel ->
            val frequency = WifiChannels.frequencyOf(channel, band)
            if (frequency == 0) return@mapNotNull null

            var load = 0.0
            var coChannel = 0
            var adjacent = 0
            var maxRssi = Int.MIN_VALUE

            for (ap in bandAps) {
                if (currentBssid != null && ap.bssid == currentBssid) continue
                val overlap = overlapWith(ap, frequency, SLOT)
                if (overlap == 0) continue
                load += overlap.toDouble() / SLOT.mhz * SignalStrength.interferenceWeight(ap.rssi)
                if (overlap >= SLOT.mhz) coChannel += 1 else adjacent += 1
                if (ap.rssi > maxRssi) maxRssi = ap.rssi
            }

            val isDfs = WifiChannels.isDfsChannel(channel, band)
            val candidate = when (band) {
                Band.FIVE_GHZ -> channel in WifiChannels.CHANNELS_5GHZ_COMMON && (!isDfs || config.includeDfs)
                else -> true
            }
            val stars = if (maxRssi == Int.MIN_VALUE) {
                SignalStrength.LEVELS - 1
            } else {
                (SignalStrength.LEVELS - 1 - SignalStrength.calculateSignalLevel(maxRssi)).coerceIn(0, SignalStrength.LEVELS - 1)
            }

            ChannelLoad(
                band = band,
                channel = channel,
                frequencyMHz = frequency,
                load = load,
                coChannelCount = coChannel,
                adjacentCount = adjacent,
                maxRssi = if (maxRssi == Int.MIN_VALUE) 0 else maxRssi,
                isDfs = isDfs,
                candidate = candidate,
                stars = stars,
            )
        }

        val effectiveScore: (ChannelLoad) -> Double = { entry ->
            entry.load + if (entry.isDfs && !config.includeDfs) config.dfsPenalty else 0.0
        }
        val ranked = loads.sortedWith(
            compareByDescending<ChannelLoad> { it.candidate }
                .thenBy { effectiveScore(it) }
                .thenBy { it.coChannelCount + it.adjacentCount }
                .thenBy { it.channel },
        )

        val globalBest = ranked.firstOrNull { it.candidate } ?: ranked.minByOrNull { it.load }
        // In 2.4 GHz the three non-overlapping primaries (1/6/11) are what clients roam best to, and
        // in 6 GHz clients only scan the PSCs, so one of them wins whenever it is essentially as
        // clean as the globally quietest channel.
        val preferredChannels = when (band) {
            Band.TWO_GHZ -> WifiChannels.CHANNELS_2GHZ_PREFERRED
            Band.SIX_GHZ -> WifiChannels.CHANNELS_6GHZ_PSC
            else -> emptyList()
        }
        val best = if (preferredChannels.isNotEmpty() && globalBest != null) {
            val preferred = loads
                .filter { it.candidate && it.channel in preferredChannels }
                .minByOrNull { effectiveScore(it) }
            when {
                preferred == null -> globalBest
                preferred.channel == globalBest.channel -> preferred
                effectiveScore(preferred) <= effectiveScore(globalBest) + config.preferredTolerance -> preferred
                else -> globalBest
            }
        } else {
            globalBest
        }

        val alternatives = ranked.filter { it.candidate && it.channel != best?.channel }
            .sortedByDescending { entry ->
                globalBest != null && entry.channel in preferredChannels &&
                    effectiveScore(entry) <= effectiveScore(globalBest) + config.preferredTolerance
            }
            .take(2)
            .map { it.channel }

        val bestLoad = best?.load ?: 0.0
        return ChannelAdvice(
            band = band,
            bestChannel = best?.channel ?: 0,
            alternativeChannels = alternatives,
            suggestedWidth = usableWidth(band, best?.channel ?: 0, bestLoad, loads, config),
            ranked = ranked,
            crowdedChannels = loads.filter { it.load >= config.crowdedLoad }.map { it.channel },
            visibleBssCount = bandAps.size,
            noClearChannel = loads.none { it.candidate && it.load <= config.clearLoad },
        )
    }

    /**
     * Width suggestion for the recommended channel. 2.4 GHz stays on 20 MHz (the band only has
     * three non-overlapping 20 MHz channels; 40 MHz there is what breaks VoIP calls), wider
     * channels are only suggested when the measured load leaves room.
     */
    fun suggestWidth(band: Band, load: Double, config: AdvisorConfig): ChannelWidth = when (band) {
        Band.TWO_GHZ -> ChannelWidth.W20
        Band.FIVE_GHZ -> when {
            load <= config.clearLoad / 2 -> ChannelWidth.W160
            load <= config.clearLoad -> ChannelWidth.W80
            load <= config.crowdedLoad -> ChannelWidth.W40
            else -> ChannelWidth.W20
        }

        Band.SIX_GHZ -> when {
            load <= config.clearLoad / 2 -> ChannelWidth.W160
            load <= config.crowdedLoad -> ChannelWidth.W80
            else -> ChannelWidth.W40
        }

        Band.UNKNOWN -> ChannelWidth.W20
    }

    /** [suggestWidth] limited to blocks that exist around [channel], are allowed and quiet throughout. */
    private fun usableWidth(
        band: Band,
        channel: Int,
        load: Double,
        loads: List<ChannelLoad>,
        config: AdvisorConfig,
    ): ChannelWidth {
        val wanted = suggestWidth(band, load, config)
        val byChannel = loads.associateBy { it.channel }
        return ChannelWidth.entries.lastOrNull { width ->
            val block = WifiChannels.bondedChannels(channel, band, width)
            width.mhz <= wanted.mhz && block.isNotEmpty() && block.all { member ->
                val entry = byChannel[member]
                entry != null && entry.candidate && suggestWidth(band, entry.load, config).mhz >= width.mhz
            }
        } ?: ChannelWidth.W20
    }

    /** Interference a specific BSS suffers from *other* BSSs, normalised 0.0 - 1.0+. */
    fun interferenceSuffered(ap: AccessPoint, accessPoints: List<AccessPoint>): Double {
        var total = 0.0
        for (other in accessPoints) {
            if (other.bssid == ap.bssid || other.band != ap.band) continue
            val overlap = ap.spectrumSegments.sumOf { (center, width) -> overlapWith(other, center, width) }
            if (overlap == 0) continue
            total += overlap.toDouble() / ap.width.mhz * SignalStrength.interferenceWeight(other.rssi)
        }
        return total
    }

    /** Number of BSSs on exactly the same primary channel as [ap] (excluding itself). */
    fun coChannelPeers(ap: AccessPoint, accessPoints: List<AccessPoint>): List<AccessPoint> =
        accessPoints.filter { it.bssid != ap.bssid && it.band == ap.band && it.channel == ap.channel }

    /** Bounds used by the channel graph: 2.4 GHz shows 2401-2495, others the visible span. */
    fun graphFrequencyRange(band: Band, accessPoints: List<AccessPoint>): IntRange {
        val visible = accessPoints.filter { it.band == band }
        return when (band) {
            Band.TWO_GHZ -> 2400..2495
            Band.FIVE_GHZ -> {
                val low = (visible.minOfOrNull { it.occupiedLowMHz } ?: 5150).coerceAtMost(5170)
                val high = (visible.maxOfOrNull { it.occupiedHighMHz } ?: 5850).coerceAtLeast(5250)
                low..high
            }

            Band.SIX_GHZ -> {
                val low = (visible.minOfOrNull { it.occupiedLowMHz } ?: 5955).coerceAtMost(5965)
                val high = (visible.maxOfOrNull { it.occupiedHighMHz } ?: 7115).coerceAtLeast(6025)
                low..high
            }

            Band.UNKNOWN -> 0..0
        }
    }

    /** How many BSSs a channel change would leave behind, used by the "spread" suggestion. */
    fun strongestPeerRssi(ap: AccessPoint, accessPoints: List<AccessPoint>): Int =
        accessPoints.filter { it.bssid != ap.bssid && it.band == ap.band }
            .maxOfOrNull { it.rssi }
            ?.let { min(it, ap.rssi) }
            ?: 0
}
