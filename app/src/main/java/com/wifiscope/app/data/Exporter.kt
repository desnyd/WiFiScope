package com.wifiscope.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.core.content.FileProvider
import com.wifiscope.app.core.DistanceEstimator
import com.wifiscope.app.core.SignalStrength
import com.wifiscope.app.data.model.AccessPoint
import com.wifiscope.app.data.model.AnalysisReport
import com.wifiscope.app.data.model.ApScore
import com.wifiscope.app.data.model.DiscoveredDevice
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ExportResult(
    val file: File?,
    val rowCount: Int,
    val format: String,
    val error: String? = null,
) {
    val ok: Boolean get() = file != null && error == null
}

/**
 * CSV / JSON export of the current scan plus a `ACTION_SEND` share intent (FileProvider based, so
 * no storage permission is required - same approach WiFi Analyzer uses).
 */
class Exporter(context: Context, private val settings: SettingsRepository) {

    private val appContext = context.applicationContext

    data class RowContext(
        val scores: Map<String, ApScore> = emptyMap(),
        val distanceByBssid: Map<String, Double> = emptyMap(),
        val report: AnalysisReport? = null,
    )

    // region access points

    fun accessPointsCsv(accessPoints: List<AccessPoint>, context: RowContext = RowContext()): ExportResult =
        write("wifiscope-aps", "csv") { writer ->
            writer.appendLine(CSV_HEADER)
            accessPoints.forEach { ap ->
                val score = context.scores[ap.bssid]
                val distance = context.distanceByBssid[ap.bssid]
                writer.appendLine(
                    listOf(
                        TIME_FORMAT.format(Date(ap.seenAtEpochMs)),
                        if (ap.isHidden) HIDDEN else ap.ssid,
                        ap.bssid,
                        ap.rssi.toString(),
                        SignalStrength.percent(ap.rssi).toString(),
                        SignalStrength.bars(ap.rssi).toString(),
                        ap.channel.toString(),
                        ap.channelDisplay,
                        ap.frequencyMHz.toString(),
                        ap.centerFrequencyMHz.toString(),
                        "${ap.width.mhz}",
                        ap.band.label,
                        ap.security.kind.name,
                        ap.security.ciphers.joinToString("+") { it.token },
                        if (ap.security.isWps) "yes" else "no",
                        ap.standard.label,
                        ap.standard.generation,
                        distance?.let { String.format(Locale.US, "%.1f", it) } ?: "",
                        ap.vendor ?: "",
                        ap.snrDbm?.toString() ?: "",
                        if (ap.ftmResponder) "yes" else "no",
                        if (ap.passpoint) "yes" else "no",
                        if (ap.security.isManaged) "yes" else "no",
                        score?.total?.toString() ?: "",
                        score?.grade?.name ?: "",
                        score?.let { String.format(Locale.US, "%.2f", it.interferenceLoad) } ?: "",
                        ap.security.raw,
                    ).joinToString(",") { csvEscape(it) },
                )
            }
        }

    fun accessPointsJson(accessPoints: List<AccessPoint>, context: RowContext = RowContext()): ExportResult =
        write("wifiscope-aps", "json") { writer ->
            val root = JSONObject()
            root.put("meta", meta())
            root.put("accessPoints", JSONArray().apply {
                accessPoints.forEach { ap ->
                    val score = context.scores[ap.bssid]
                    put(
                        JSONObject()
                            .put("seenAt", TIME_FORMAT.format(Date(ap.seenAtEpochMs)))
                            .put("ssid", if (ap.isHidden) JSONObject.NULL else ap.ssid)
                            .put("hidden", ap.isHidden)
                            .put("bssid", ap.bssid)
                            .put("vendor", ap.vendor ?: JSONObject.NULL)
                            .put("rssi", ap.rssi)
                            .put("qualityPercent", SignalStrength.percent(ap.rssi))
                            .put("bars", SignalStrength.bars(ap.rssi))
                            .put("channel", ap.channel)
                            .put("centerChannel", ap.channelDisplay)
                            .put("frequency", ap.frequencyMHz)
                            .put("centerFrequency", ap.centerFrequencyMHz)
                            .put("widthMHz", ap.width.mhz)
                            .put("discontinuous", ap.isDiscontinuous)
                            .put("band", ap.band.label)
                            .put("dfs", ap.isDfs)
                            .put("regulatory", ap.regulatoryLabel)
                            .put("security", ap.security.kind.name)
                            .put("securityGrade", ap.security.grade.name)
                            .put("ciphers", JSONArray(ap.security.ciphers.map { it.token }))
                            .put("keyManagement", JSONArray(ap.security.keyManagement.map { it.name }))
                            .put("wps", ap.security.isWps)
                            .put("fastRoaming", ap.security.isManaged)
                            .put("standard", ap.standard.label)
                            .put("generation", ap.standard.generation)
                            .put("distanceMeters", context.distanceByBssid[ap.bssid] ?: JSONObject.NULL)
                            .put("ftmResponder", ap.ftmResponder)
                            .put("passpoint", ap.passpoint)
                            .put("connected", ap.isCurrentNetwork)
                            .put("capabilities", ap.security.raw)
                            .put(
                                "score",
                                score?.let {
                                    JSONObject()
                                        .put("total", it.total)
                                        .put("grade", it.grade.name)
                                        .put("security", it.securityPoints)
                                        .put("channel", it.channelPoints)
                                        .put("signal", it.signalPoints)
                                        .put("stability", it.stabilityPoints)
                                        .put("interference", it.interferenceLoad)
                                } ?: JSONObject.NULL,
                            ),
                    )
                }
            })
            writer.append(root.toString(2))
        }

    // endregion

    // region devices / analysis

    fun devicesCsv(devices: List<DiscoveredDevice>): ExportResult = write("wifiscope-devices", "csv") { writer ->
        writer.appendLine(
            listOf(
                "First Seen", "Last Seen", "IP Address", "MAC Address", "Vendor", "Names",
                "Category", "Ports", "Services", "Banner", "Sources", "Gateway", "Local",
            ).joinToString(",")
        )
        devices.forEach { device ->
            writer.appendLine(
                listOf(
                    TIME_FORMAT.format(Date(device.firstSeenEpochMs)),
                    TIME_FORMAT.format(Date(device.lastSeenEpochMs)),
                    device.ipAddress,
                    device.macAddress ?: "",
                    device.vendor ?: "",
                    device.hostNames.joinToString(" "),
                    device.category.name,
                    device.openPorts.joinToString(" "),
                    device.services.joinToString(" "),
                    device.banner ?: "",
                    device.sources.joinToString(" "),
                    if (device.isGateway) "yes" else "no",
                    if (device.isLocalDevice) "yes" else "no",
                ).joinToString(",") { csvEscape(it) },
            )
        }
    }

    fun devicesJson(devices: List<DiscoveredDevice>): ExportResult = write("wifiscope-devices", "json") { writer ->
        val root = JSONObject().put("meta", meta())
        root.put(
            "devices",
            JSONArray().apply {
                devices.forEach { device ->
                    put(
                        JSONObject()
                            .put("ip", device.ipAddress)
                            .put("mac", device.macAddress ?: JSONObject.NULL)
                            .put("vendor", device.vendor ?: JSONObject.NULL)
                            .put("names", JSONArray(device.hostNames))
                            .put("category", device.category.name)
                            .put("ports", JSONArray(device.openPorts))
                            .put("services", JSONArray(device.services))
                            .put("banner", device.banner ?: JSONObject.NULL)
                            .put("sources", JSONArray(device.sources.map { it.name }))
                            .put("gateway", device.isGateway)
                            .put("local", device.isLocalDevice)
                            .put("firstSeen", TIME_FORMAT.format(Date(device.firstSeenEpochMs)))
                            .put("lastSeen", TIME_FORMAT.format(Date(device.lastSeenEpochMs))),
                    )
                }
            },
        )
        writer.append(root.toString(2))
    }

    fun analysisJson(report: AnalysisReport, accessPoints: List<AccessPoint>): ExportResult =
        write("wifiscope-analysis", "json") { writer ->
            val root = JSONObject().put("meta", meta())
            root.put(
                "channelAdvice",
                JSONArray().apply {
                    report.channelAdvice.forEach { advice ->
                        put(
                            JSONObject()
                                .put("band", advice.band.label)
                                .put("bestChannel", advice.bestChannel)
                                .put("alternatives", JSONArray(advice.alternativeChannels))
                                .put("suggestedWidthMHz", advice.suggestedWidth.mhz)
                                .put("visibleBssCount", advice.visibleBssCount)
                                .put("noClearChannel", advice.noClearChannel)
                                .put(
                                    "channels",
                                    JSONArray().apply {
                                        advice.ranked.forEach { entry ->
                                            put(
                                                JSONObject()
                                                    .put("channel", entry.channel)
                                                    .put("frequency", entry.frequencyMHz)
                                                    .put("load", entry.load)
                                                    .put("coChannel", entry.coChannelCount)
                                                    .put("adjacent", entry.adjacentCount)
                                                    .put("maxRssi", entry.maxRssi)
                                                    .put("dfs", entry.isDfs)
                                                    .put("stars", entry.stars),
                                            )
                                        }
                                    },
                                ),
                        )
                    }
                },
            )
            root.put(
                "advisories",
                JSONArray().apply {
                    report.advisories.forEach { item ->
                        put(
                            JSONObject()
                                .put("kind", item.kind.name)
                                .put("severity", item.severity.name)
                                .put("bssid", item.bssid ?: JSONObject.NULL)
                                .put("params", JSONObject(item.params as Map<String, *>)),
                        )
                    }
                },
            )
            val environment = report.environment
            root.put(
                "environment",
                JSONObject()
                    .put("accessPoints", environment.apCount)
                    .put("uniqueSsids", environment.uniqueSsidCount)
                    .put("bandCounts", JSONObject(environment.bandCounts.mapKeys { it.key.label } as Map<String, *>))
                    .put("openNetworks", environment.openCount)
                    .put("wepNetworks", environment.wepCount)
                    .put("legacyCipherNetworks", environment.weakCipherCount)
                    .put("wpa3Networks", environment.wpa3Count)
                    .put("wpsEnabled", environment.wpsCount)
                    .put("hiddenNetworks", environment.hiddenCount)
                    .put("roamingGroups", environment.roamingGroupCount)
                    .put("coChannelConflicts", environment.coChannelConflictCount)
                    .put("duplicateSsidConflicts", environment.duplicateSsidConflictCount)
                    .put("averageRssi", environment.averageRssi ?: JSONObject.NULL)
                    .put("maxLoad", JSONObject(environment.maxLoad.mapKeys { it.key.label } as Map<String, *>))
                    .put("standards", JSONObject(environment.standardCounts as Map<String, *>)),
            )
            writer.append(root.toString(2))
        }

    // endregion

    // region share helpers

    fun shareIntent(result: ExportResult): Intent? {
        val file = result.file ?: return null
        val uri: Uri = try {
            FileProvider.getUriForFile(appContext, "${appContext.packageName}.fileprovider", file)
        } catch (e: Exception) {
            Log.e(TAG, "FileProvider lookup failed", e)
            return null
        }
        val mime = when (result.format) {
            "csv" -> "text/csv"
            else -> "application/json"
        }
        return Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "WiFiScope ${result.format.uppercase()} export")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun purgeOldExports(keep: Int = 10) {
        val files = exportDir().listFiles()?.sortedByDescending { it.lastModified() } ?: return
        files.drop(keep).forEach { runCatching { it.delete() } }
    }

    private fun exportDir(): File = File(appContext.cacheDir, "exports").apply { mkdirs() }

    private inline fun write(prefix: String, format: String, block: (StringBuilder) -> Unit): ExportResult {
        val builder = StringBuilder()
        return try {
            block(builder)
            val name = "$prefix-${TIMESTAMP_FORMAT.format(Date())}.$format"
            val file = File(exportDir(), name)
            file.writeText(if (format == "csv") UTF8_BOM + builder.toString() else builder.toString())
            val rows = if (format == "csv") builder.count { it == '\n' } - 1 else builder.count { it == '\n' }
            ExportResult(file, rows.coerceAtLeast(0), format)
        } catch (e: Exception) {
            Log.e(TAG, "export failed", e)
            ExportResult(null, 0, format, e.message ?: "export failed")
        }
    }

    private fun meta(): JSONObject = JSONObject()
        .put("app", "WiFiScope")
        .put("exportedAt", TIME_FORMAT.format(Date()))
        .put("device", android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL)
        .put("androidSdk", android.os.Build.VERSION.SDK_INT)
        .put("distanceModel", settings.current.distanceModel)

    companion object {
        private const val TAG = "Exporter"
        private const val HIDDEN = "<hidden>"
        private const val UTF8_BOM = "\uFEFF"

        // SimpleDateFormat is not thread safe, so every use gets its own instance.
        private val TIME_FORMAT get() = SimpleDateFormat("yyyy/MM/dd-HH:mm:ss", Locale.US)
        private val TIMESTAMP_FORMAT get() = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)

        const val CSV_HEADER = "TimeStamp,SSID,BSSID,Strength (dBm),Quality %,Bars,Primary Channel," +
            "Channel Display,Frequency (MHz),Center Frequency (MHz),Width (MHz),Band,Security,Cipher,WPS," +
            "Standard,Generation,Distance (m),Vendor,SNR (dB),802.11mc,Passpoint,FastRoaming," +
            "Score,Grade,Interference,Capabilities"

        /**
         * RFC 4180 quoting so SSIDs with commas survive Excel / Numbers. Names come from strangers'
         * devices, so text a spreadsheet would run as a formula is prefixed with an apostrophe.
         */
        fun csvEscape(value: String): String {
            val isFormula = value.isNotEmpty() && value[0] in "=+-@\t\r" && value.toDoubleOrNull() == null
            val safe = if (isFormula) "'$value" else value
            val needsQuotes = safe.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
            val escaped = safe.replace("\"", "\"\"")
            return if (needsQuotes) "\"$escaped\"" else escaped
        }

        /** Distance map for export, reusing the configured model. */
        fun distances(
            accessPoints: List<AccessPoint>,
            params: com.wifiscope.app.core.DistanceEstimator.Params,
        ): Map<String, Double> = accessPoints.mapNotNull { ap ->
            DistanceEstimator.estimate(ap.rssi, ap.frequencyMHz, ap.band, params)?.let { ap.bssid to it }
        }.toMap()

        /** Convenience builder used by the view model. */
        fun rowContext(
            accessPoints: List<AccessPoint>,
            scores: Map<String, ApScore>,
            distanceParams: com.wifiscope.app.core.DistanceEstimator.Params,
        ): RowContext = RowContext(
            scores = scores,
            distanceByBssid = distances(accessPoints, distanceParams),
        )
    }
}
