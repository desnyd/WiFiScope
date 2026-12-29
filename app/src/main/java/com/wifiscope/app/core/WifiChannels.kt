package com.wifiscope.app.core

import com.wifiscope.app.data.model.Band
import com.wifiscope.app.data.model.ChannelWidth
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Frequency <-> channel tables, DFS/regulatory hints and channel-width geometry.
 *
 * The platform only gives us a frequency plus (on API 23+) a channel-width constant and the two
 * VHT centre frequencies, so all channel arithmetic lives here. The object is pure Kotlin so it
 * can be unit tested on the JVM (see `WifiChannelsTest`).
 */
object WifiChannels {

    /** 2.4 GHz ISM band: 2412 MHz (ch1) .. 2472 MHz (ch13), ch14 = 2484 MHz (Japan, 802.11b only). */
    val CHANNELS_2GHZ: List<Int> = (1..14).toList()

    /**
     * 5 GHz band. Includes the Japanese 5.2 GHz low block (16-32), the U-NII-2 extension
     * channels (96, 128, 132, 144, 165) and U-NII-3 (149-177).
     */
    val CHANNELS_5GHZ: List<Int> = listOf(
        16, 20, 24, 28, 32,
        36, 40, 44, 48, 52, 56, 60, 64, 68,
        96, 100, 104, 108, 112, 116, 120, 124, 128, 132, 136, 140, 144,
        149, 153, 157, 161, 165, 169, 173, 177,
    )

    /**
     * 6 GHz band (Wi-Fi 6E / 7): channel n -> 5950 + 5n MHz, n = 1..233.
     * Only the 20 MHz aligned primaries (1, 5, 9 ... 233) are used as BSS centres, which is the
     * 45-entry list the charts iterate over.
     */
    val CHANNELS_6GHZ: List<Int> = generateSequence(1) { it + 4 }.takeWhile { it <= 233 }.toList()

    /** 5 GHz channels routers and phones commonly support; the others are only shown, never advised. */
    val CHANNELS_5GHZ_COMMON: List<Int> = ((36..64 step 4) + (100..144 step 4) + (149..165 step 4)).toList()

    /** 6 GHz preferred scanning channels: clients do not probe the other primaries in-band. */
    val CHANNELS_6GHZ_PSC: List<Int> = (5..229 step 16).toList()

    /** Channels a 2.4 GHz router should normally consider. */
    val CHANNELS_2GHZ_PREFERRED: List<Int> = listOf(1, 6, 11)

    private const val BAND_2G_LOW = 2400
    private const val BAND_2G_HIGH = 2490
    private const val BAND_5G_LOW = 4900
    private const val BAND_5G_HIGH = 5924
    private const val BAND_6G_LOW = 5925
    private const val BAND_6G_HIGH = 7200

    fun bandOf(frequencyMHz: Int): Band = when {
        frequencyMHz in BAND_2G_LOW..BAND_2G_HIGH -> Band.TWO_GHZ
        frequencyMHz in BAND_5G_LOW..BAND_5G_HIGH -> Band.FIVE_GHZ
        frequencyMHz in BAND_6G_LOW..BAND_6G_HIGH -> Band.SIX_GHZ
        else -> Band.UNKNOWN
    }

    /** Channel number for a frequency, or 0 when the frequency is not a known BSS centre. */
    fun channelOf(frequencyMHz: Int): Int = when (bandOf(frequencyMHz)) {
        Band.TWO_GHZ -> when {
            frequencyMHz == 2484 -> 14
            else -> {
                val ch = ((frequencyMHz - 2407f) / 5f).roundToInt()
                if (ch in 1..13 && frequencyOf(ch, Band.TWO_GHZ) == frequencyMHz) ch else nearestOf(CHANNELS_2GHZ, frequencyMHz)
            }
        }

        Band.FIVE_GHZ -> {
            val ch = ((frequencyMHz - 5000f) / 5f).roundToInt()
            // Includes the centres of bonded channels (38, 42, 50 ...), which are no primaries.
            if (ch in 16..177 && ch * 5 + 5000 == frequencyMHz) ch else nearestOf(CHANNELS_5GHZ, frequencyMHz)
        }

        Band.SIX_GHZ -> {
            val ch = ((frequencyMHz - 5950f) / 5f).roundToInt()
            when {
                frequencyMHz == 5935 -> 2 // operating class 136, outside the regular grid
                ch in 1..233 -> ch
                else -> nearestOf(CHANNELS_6GHZ, frequencyMHz)
            }
        }

        Band.UNKNOWN -> 0
    }

    private fun nearestOf(channels: List<Int>, frequencyMHz: Int): Int {
        var best = 0
        var bestDelta = Int.MAX_VALUE
        for (ch in channels) {
            val delta = abs(frequencyOf(ch, channelsBand(channels)) - frequencyMHz)
            if (delta < bestDelta) {
                bestDelta = delta
                best = ch
            }
        }
        // Only snap to a channel when the frequency is within half a 20 MHz slot.
        return if (bestDelta <= 10) best else 0
    }

    private fun channelsBand(channels: List<Int>): Band = when {
        channels === CHANNELS_2GHZ -> Band.TWO_GHZ
        channels === CHANNELS_5GHZ -> Band.FIVE_GHZ
        else -> Band.SIX_GHZ
    }

    /** Frequency of a channel centre; returns 0 for an out-of-range channel. */
    fun frequencyOf(channel: Int, band: Band): Int = when (band) {
        Band.TWO_GHZ -> when {
            channel == 14 -> 2484
            channel in 1..13 -> 2407 + channel * 5
            else -> 0
        }

        Band.FIVE_GHZ -> if (channel >= 16 && channel <= 177) 5000 + channel * 5 else 0
        Band.SIX_GHZ -> if (channel == 2) 5935 else if (channel in 1..233) 5950 + channel * 5 else 0
        Band.UNKNOWN -> 0
    }

    /**
     * Convenience overload for a bare channel number. Ambiguous numbers (1..14 exist in both the
     * 2.4 GHz band and the 6 GHz band) resolve to 2.4 GHz; callers that know the band must use
     * [frequencyOf] with an explicit [Band].
     */
    fun frequencyOf(channel: Int): Int = when {
        channel in 1..14 -> frequencyOf(channel, Band.TWO_GHZ)
        channel in 16..177 -> frequencyOf(channel, Band.FIVE_GHZ)
        channel in 1..233 -> frequencyOf(channel, Band.SIX_GHZ)
        else -> 0
    }

    fun channelsIn(band: Band): List<Int> = when (band) {
        Band.TWO_GHZ -> CHANNELS_2GHZ
        Band.FIVE_GHZ -> CHANNELS_5GHZ
        Band.SIX_GHZ -> CHANNELS_6GHZ
        Band.UNKNOWN -> emptyList()
    }

    /**
     * Channels with Dynamic Frequency Selection (radar detection) obligations.
     * A radar detection forces the AP off the channel, which shows up as "the AP vanished".
     */
    fun isDfsChannel(channel: Int): Boolean =
        channel in 52..64 || channel == 96 || channel in 100..144

    /** DFS is a 5 GHz obligation; 6 GHz reuses the same channel numbers without it. */
    fun isDfsChannel(channel: Int, band: Band): Boolean = band == Band.FIVE_GHZ && isDfsChannel(channel)

    /** Regulatory block label, for the detail sheet. */
    fun regulatoryLabel(channel: Int, band: Band): String = when (band) {
        Band.TWO_GHZ -> if (channel == 14) "ISM 2483.5 (JP only)" else "ISM 2.4"
        Band.FIVE_GHZ -> when (channel) {
            in 16..32 -> "U-NII-1 low (JP)"
            in 36..48 -> "U-NII-1"
            in 52..64 -> "U-NII-2A"
            in 96..144 -> "U-NII-2C"
            in 149..165 -> "U-NII-3"
            in 169..177 -> "U-NII-4"
            else -> "5 GHz"
        }

        Band.SIX_GHZ -> when (channel) {
            in 1..93 -> "6 GHz (U-NII-5)"
            in 94..115 -> "6 GHz (U-NII-6)"
            in 116..187 -> "6 GHz (U-NII-7)"
            else -> "6 GHz (U-NII-8)"
        }

        Band.UNKNOWN -> ""
    }

    /**
     * Maps the hidden [android.net.wifi.ScanResult.channelWidth] constants to [ChannelWidth].
     * Values (stable since API 23): 0=20, 1=40, 2=80, 3=160, 4=80+80, 5=320 (API 33).
     */
    fun widthFromPlatformConstant(constant: Int): ChannelWidth = when (constant) {
        0 -> ChannelWidth.W20
        1 -> ChannelWidth.W40
        2 -> ChannelWidth.W80
        3 -> ChannelWidth.W160
        4 -> ChannelWidth.W160 // 80+80 discontinuous, drawn as a 160 span
        5 -> ChannelWidth.W320
        else -> ChannelWidth.W20
    }

    /**
     * Fallback width inference for drivers that always report `CHANNEL_WIDTH_20MHZ`:
     * uses the capability tokens first, then the geometry of primary vs centre frequency
     * (`|primary - center0|` equals `width/2 - 10`).
     */
    fun widthFromGeometry(
        tokens: Set<String>,
        frequencyMHz: Int,
        centerFreq0: Int,
        centerFreq1: Int,
    ): ChannelWidth {
        // Capability tokens seen in the wild: HT40, VHT80, VHT160, HE160, EHT320, 160MHz ...
        if (tokens.any { it.contains("320") }) return ChannelWidth.W320
        if (tokens.any { it.contains("160") }) return ChannelWidth.W160
        if (tokens.any { it.contains("80") }) return ChannelWidth.W80
        if (centerFreq1 != 0) return ChannelWidth.W160
        if (centerFreq0 == 0 || frequencyMHz == 0) return ChannelWidth.W20
        val delta = abs(frequencyMHz - centerFreq0)
        return when {
            delta <= 5 -> ChannelWidth.W20
            delta <= 20 -> ChannelWidth.W40
            delta <= 50 -> ChannelWidth.W80
            delta <= 90 -> ChannelWidth.W160
            else -> ChannelWidth.W320
        }
    }

    /**
     * Centre frequency of the BSS, mirroring the way the 802.11 spec fills the operation element:
     *  * 20 MHz  -> the primary frequency
     *  * 40 MHz  -> the reported centre; some drivers report the segment centre 20 MHz away, in
     *    which case the real centre is the midpoint of primary and segment centre
     *  * 80 MHz -> `centerFreq0`
     *  * 160/320 MHz -> `centerFreq1` when `centerFreq0` only describes the primary half (they are
     *    then a quarter of the width apart), otherwise `centerFreq0`
     *  * 80+80 MHz -> centre of the segment that holds the primary channel
     */
    fun centerFrequency(
        primaryFrequencyMHz: Int,
        centerFreq0: Int,
        centerFreq1: Int,
        width: ChannelWidth,
    ): Int = when (width) {
        ChannelWidth.W20 -> primaryFrequencyMHz
        ChannelWidth.W40 -> when {
            centerFreq0 == 0 -> primaryFrequencyMHz
            abs(primaryFrequencyMHz - centerFreq0) >= 20 -> (primaryFrequencyMHz + centerFreq0) / 2
            else -> centerFreq0
        }

        ChannelWidth.W80 -> if (centerFreq0 != 0) centerFreq0 else primaryFrequencyMHz
        ChannelWidth.W160, ChannelWidth.W320 -> when {
            centerFreq0 != 0 && centerFreq1 != 0 -> when {
                abs(centerFreq1 - centerFreq0) <= width.mhz / 4 -> centerFreq1
                isDiscontinuous(centerFreq0, centerFreq1, width) ->
                    if (abs(primaryFrequencyMHz - centerFreq1) < abs(primaryFrequencyMHz - centerFreq0)) centerFreq1 else centerFreq0
                else -> (centerFreq0 + centerFreq1) / 2
            }
            centerFreq1 != 0 -> centerFreq1
            centerFreq0 != 0 -> centerFreq0
            else -> primaryFrequencyMHz
        }
    }

    /** True when the BSS uses the discontinuous 80+80 MHz mode. */
    fun isDiscontinuous(centerFreq1: Int): Boolean = centerFreq1 != 0

    /** As above, but a contiguous 160/320 MHz BSS that also fills `centerFreq1` is not 80+80. */
    fun isDiscontinuous(centerFreq0: Int, centerFreq1: Int, width: ChannelWidth): Boolean =
        width == ChannelWidth.W160 && centerFreq0 != 0 && centerFreq1 != 0 && abs(centerFreq1 - centerFreq0) > 80

    /**
     * 20 MHz channels bonded into the [width] block that contains [channel]; empty when the band
     * plan has no such block (e.g. 160 MHz at channel 149 or anything wide at channel 14).
     */
    fun bondedChannels(channel: Int, band: Band, width: ChannelWidth): List<Int> {
        val block = when (band) {
            Band.FIVE_GHZ -> listOf(36..64, 100..144, 149..177).firstOrNull { channel in it }
            Band.SIX_GHZ -> 1..233
            else -> null
        } ?: return emptyList()
        if (channel !in block || (channel - block.first) % 4 != 0) return emptyList()
        val index = (channel - block.first) / 4
        val start = block.first + index / width.slots * width.slots * 4
        val channels = List(width.slots) { start + it * 4 }
        return if (channels.last() in block) channels else emptyList()
    }

    /** 20 MHz centre frequencies covered by a BSS of [width] centred on [centerFrequencyMHz]. */
    fun coveredSlotFrequencies(centerFrequencyMHz: Int, width: ChannelWidth): List<Int> {
        val low = centerFrequencyMHz - width.mhz / 2 + 10
        val high = centerFrequencyMHz + width.mhz / 2 - 10
        val result = ArrayList<Int>(width.slots)
        var f = low
        while (f <= high) {
            result += f
            f += 20
        }
        return result
    }

    /** Channel numbers whose 20 MHz slot is (at least partly) occupied by the BSS. */
    fun coveredChannels(centerFrequencyMHz: Int, width: ChannelWidth): List<Int> =
        coveredSlotFrequencies(centerFrequencyMHz, width)
            .mapNotNull { frequency -> channelOf(frequency).takeIf { it != 0 } }
            .distinct()
            .ifEmpty { listOf(channelOf(centerFrequencyMHz)) }

    /** Frequency overlap test between two BSSs. */
    fun overlaps(
        centerA: Int,
        widthA: ChannelWidth,
        centerB: Int,
        widthB: ChannelWidth,
    ): Boolean = overlapMHz(centerA, widthA, centerB, widthB) > 0

    /** Width of the frequency intersection of two BSSs, in MHz. */
    fun overlapMHz(
        centerA: Int,
        widthA: ChannelWidth,
        centerB: Int,
        widthB: ChannelWidth,
    ): Int {
        val intersection = minOf(centerA + widthA.mhz / 2, centerB + widthB.mhz / 2) -
            maxOf(centerA - widthA.mhz / 2, centerB - widthB.mhz / 2)
        return intersection.coerceAtLeast(0)
    }

    /**
     * Fraction (0.0 - 1.0) of [other]'s energy that lands on [reference]'s occupied spectrum.
     * Used by the channel load model.
     */
    fun overlapFraction(
        referenceCenter: Int,
        referenceWidth: ChannelWidth,
        otherCenter: Int,
        otherWidth: ChannelWidth,
    ): Double = overlapMHz(referenceCenter, referenceWidth, otherCenter, otherWidth).toDouble() /
        referenceWidth.mhz

    /** Lowest/highest occupied frequency of a BSS, used as chart X-axis bounds. */
    fun occupiedRange(centerFrequencyMHz: Int, width: ChannelWidth): IntRange =
        (centerFrequencyMHz - width.mhz / 2) until (centerFrequencyMHz + width.mhz / 2)
}
