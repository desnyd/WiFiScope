package com.wifiscope.app.core

import com.wifiscope.app.data.model.Band
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

/** Quality bands used for colours, badges and the "signal" column. */
enum class SignalQuality(val minRssi: Int) {
    EXCELLENT(-50),
    GOOD(-60),
    FAIR(-70),
    POOR(-80),
    UNUSABLE(Int.MIN_VALUE);

    companion object {
        fun of(rssi: Int): SignalQuality = entries.firstOrNull { rssi >= it.minRssi } ?: UNUSABLE
    }
}

/**
 * Signal-strength maths.
 *
 * [calculateSignalLevel] reproduces `WifiManager.calculateSignalLevel(rssi, 5)` (AOSP:
 * `MIN_RSSI = -100`, `MAX_RSSI = -55`, linear, truncating) so the bars match what the system UI
 * shows, while the quality bands and colours are ours and tuned for Wi-Fi site surveys.
 */
object SignalStrength {

    const val MIN_RSSI = -100
    const val MAX_RSSI = -55
    const val BEST_RSSI = -30
    const val LEVELS = 5

    /** 0..[levels]-1, matching the platform formula so the UI agrees with the status bar. */
    fun calculateSignalLevel(rssi: Int, levels: Int = LEVELS): Int {
        require(levels > 0) { "levels must be positive" }
        if (levels == 1) return 0
        if (rssi <= MIN_RSSI) return 0
        if (rssi >= MAX_RSSI) return levels - 1
        val inputRange = MAX_RSSI - MIN_RSSI
        val outputRange = levels - 1
        return (rssi - MIN_RSSI) * outputRange / inputRange
    }

    /** Number of filled bars (0..4). */
    fun bars(rssi: Int): Int = calculateSignalLevel(rssi, LEVELS)

    fun quality(rssi: Int): SignalQuality = SignalQuality.of(rssi)

    /**
     * 0..100 % mapped linearly over [-100, -30] dBm, the range most Wi-Fi tools use for a
     * "signal percentage".
     */
    fun percent(rssi: Int): Int =
        ((rssi - MIN_RSSI).toFloat() / (BEST_RSSI - MIN_RSSI) * 100f).roundToInt().coerceIn(0, 100)

    /** Key into the chart/badge colour palette: `strong` / `medium` / `weak` / `dead`. */
    fun colorKey(rssi: Int): String = when {
        rssi >= -60 -> "strong"
        rssi >= -70 -> "medium"
        rssi >= -80 -> "weak"
        else -> "dead"
    }

    /** Human readable dBm with an explicit sign, e.g. `-67 dBm`. */
    fun formatDbm(rssi: Int): String = if (rssi >= 0) "$rssi dBm" else "$rssi dBm"

    /**
     * Weight used by the interference / channel-load model: a strong neighbour counts far more
     * than a barely audible one. Returns 0..1.
     */
    fun interferenceWeight(rssi: Int): Double {
        val clamped = rssi.coerceIn(MIN_RSSI, BEST_RSSI)
        return ((clamped - MIN_RSSI).toDouble() / (BEST_RSSI - MIN_RSSI)).coerceIn(0.0, 1.0)
    }

    /** Noise floor sanity check: many drivers report 0 or a positive value when unknown. */
    fun validNoise(noiseDbm: Int?): Int? =
        noiseDbm?.takeIf { it in -110..-70 }

    /** Standard deviation of a series, used for the stability score. */
    fun standardDeviation(values: List<Int>): Double {
        if (values.size < 2) return 0.0
        val mean = values.average()
        val variance = values.sumOf { (it - mean) * (it - mean) } / (values.size - 1)
        return kotlin.math.sqrt(variance)
    }
}

/**
 * Distance estimate from RSSI.
 *
 * Two models are supported because both are used in the wild:
 *  * [Model.EMPIRICAL] - log-distance path loss `d = 10^((rssi1m - rssi) / (10n))`, the classic
 *    Wi-Fi planner model (what most "estimated distance" columns use).
 *  * [Model.FREE_SPACE] - FSPL from the frequency and an assumed transmit EIRP, which gives an
 *    optimistic lower bound on distance (real indoor paths are shorter).
 * Both are physically rough: walls, antenna orientation and TX power are unknown.
 */
object DistanceEstimator {

    enum class Model { DISABLED, EMPIRICAL, FREE_SPACE }

    data class Params(
        val model: Model = Model.EMPIRICAL,
        /** Assumed RSSI at 1 m, per band, dBm. */
        val rssiAtOneMeter2G: Int = -41,
        val rssiAtOneMeter5G: Int = -46,
        val rssiAtOneMeter6G: Int = -50,
        /** Path-loss exponent: 2.0 free space, ~2.9 indoor 2.4 GHz, ~3.3 indoor 5 GHz. */
        val exponent2G: Double = 2.9,
        val exponent5G: Double = 3.3,
        val exponent6G: Double = 3.6,
        /** Assumed AP EIRP for the free-space model, dBm. */
        val transmitPowerDbm: Int = 15,
        val maxMeters: Double = 500.0,
    )

    private fun Params.rssiAtOneMeter(band: Band): Int = when (band) {
        Band.TWO_GHZ, Band.UNKNOWN -> rssiAtOneMeter2G
        Band.FIVE_GHZ -> rssiAtOneMeter5G
        Band.SIX_GHZ -> rssiAtOneMeter6G
    }

    private fun Params.exponent(band: Band): Double = when (band) {
        Band.TWO_GHZ, Band.UNKNOWN -> exponent2G
        Band.FIVE_GHZ -> exponent5G
        Band.SIX_GHZ -> exponent6G
    }

    fun estimate(rssi: Int, frequencyMHz: Int, band: Band, params: Params): Double? = when (params.model) {
        Model.DISABLED -> null
        Model.EMPIRICAL -> {
            val rssi1m = params.rssiAtOneMeter(band)
            val n = params.exponent(band)
            (10.0.pow((rssi1m - rssi) / (10.0 * n))).coerceIn(0.1, params.maxMeters)
        }

        Model.FREE_SPACE -> {
            if (frequencyMHz <= 0) {
                null
            } else {
                // FSPL(dB) = 20log10(d_km) + 20log10(f_MHz) + 32.44
                val pathLoss = params.transmitPowerDbm - rssi - 20 * log10(frequencyMHz.toDouble()) - 32.44
                (10.0.pow(pathLoss / 20.0) * 1000.0).coerceIn(0.1, params.maxMeters)
            }
        }
    }

    /** `~12.3 m` / `> 500 m`, matching how site-survey tools present the estimate. */
    fun format(distanceMeters: Double?, maxMeters: Double = 500.0): String = when {
        distanceMeters == null || distanceMeters.isNaN() -> ""
        distanceMeters >= maxMeters -> "> ${maxMeters.toInt()} m"
        distanceMeters < 10 -> "~%.1f m".format(distanceMeters)
        else -> "~${distanceMeters.roundToInt()} m"
    }

    /** Convenience for the settings screen: dBm that a given distance should produce. */
    fun expectedRssi(distanceMeters: Double, band: Band, params: Params): Int {
        val rssi1m = params.rssiAtOneMeter(band)
        val n = params.exponent(band)
        val d = if (distanceMeters.isNaN()) 0.1 else distanceMeters.coerceAtLeast(0.1)
        return (rssi1m - 10.0 * n * log10(d)).roundToInt()
    }

    /** Free-space path loss in dB for a distance/frequency pair (reference info in settings). */
    fun freeSpacePathLossDb(distanceMeters: Double, frequencyMHz: Int): Double {
        if (distanceMeters <= 0 || frequencyMHz <= 0) return 0.0
        val km = distanceMeters / 1000.0
        return 20 * log10(km) + 20 * log10(frequencyMHz.toDouble()) + 32.44
    }

    /** Absolute difference helper kept here because charts use it constantly. */
    fun delta(a: Int, b: Int): Int = abs(a - b)
}
