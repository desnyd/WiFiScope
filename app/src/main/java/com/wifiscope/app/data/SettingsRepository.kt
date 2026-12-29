package com.wifiscope.app.data

import android.content.Context
import android.content.SharedPreferences
import com.wifiscope.app.core.AdvisorConfig
import com.wifiscope.app.core.DistanceEstimator
import com.wifiscope.app.data.model.Band
import com.wifiscope.app.data.model.FilterState
import com.wifiscope.app.data.model.SecurityKind
import com.wifiscope.app.data.model.SortKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** All user preferences, persisted in one SharedPreferences file. */
data class Settings(
    // Appearance
    val themeMode: String = "system",
    val languageTag: String = "system",
    val dynamicColor: Boolean = true,
    val compactList: Boolean = false,
    val showBssid: Boolean = true,
    val showVendor: Boolean = true,
    val showDistance: Boolean = true,
    val keepScreenOn: Boolean = true,

    // Scanning
    val autoScan: Boolean = true,
    val intervalMillis: Long = 30_000L,
    val respectThrottle: Boolean = true,
    val scanTimeoutMillis: Long = 8_000L,
    val smoothing: Boolean = true,
    val pauseWhenBackgrounded: Boolean = true,

    // Filters
    val query: String = "",
    val bands: Set<String> = Band.SCAN_ORDER.map { it.key }.toSet(),
    val minRssi: Int = -100,
    val kinds: Set<String> = emptySet(),
    val hideHidden: Boolean = false,
    val onlyStrongestPerSsid: Boolean = false,
    val sortKey: String = SortKey.RSSI.name,
    val sortAscending: Boolean = false,

    // Charts
    val graphMinRssi: Int = -95,
    val graphMaxRssi: Int = -30,
    val timeWindowMinutes: Int = 10,
    val showGrid: Boolean = true,
    val showDfsShading: Boolean = true,
    val selectedBssids: Set<String> = emptySet(),

    // Analysis
    val includeDfs: Boolean = false,
    val includeChannel14: Boolean = false,
    val crowdedLoad: Double = 1.0,

    // Distance estimation
    val distanceModel: String = DistanceEstimator.Model.EMPIRICAL.name,
    val rssiAtOneMeter2G: Int = -41,
    val rssiAtOneMeter5G: Int = -46,
    val rssiAtOneMeter6G: Int = -50,
    val exponent2G: Double = 2.9,
    val exponent5G: Double = 3.3,
    val exponent6G: Double = 3.6,
    val transmitPowerDbm: Int = 15,

    // History
    val maxSamplesPerBssid: Int = 600,
    val maxTrackedBssids: Int = 60,
    val retentionMinutes: Int = 240,
    val persistHistory: Boolean = true,

    // LAN device scan
    val deviceSweep: Boolean = true,
    val deviceMdns: Boolean = true,
    val deviceSsdp: Boolean = true,
    val devicePortScan: Boolean = true,
    val devicePorts: String = DEFAULT_PORTS,
    val deviceProbeTimeoutMs: Int = 350,
    val deviceParallelism: Int = 32,
    val deviceCustomNames: Map<String, String> = emptyMap(),

    // Misc
    val seenIntro: Boolean = false,
) {
    fun advisorConfig(): AdvisorConfig = AdvisorConfig(
        includeDfs = includeDfs,
        includeChannel14 = includeChannel14,
        crowdedLoad = crowdedLoad,
    )

    fun distanceParams(): DistanceEstimator.Params = DistanceEstimator.Params(
        model = runCatching { DistanceEstimator.Model.valueOf(distanceModel) }
            .getOrDefault(DistanceEstimator.Model.EMPIRICAL),
        rssiAtOneMeter2G = rssiAtOneMeter2G,
        rssiAtOneMeter5G = rssiAtOneMeter5G,
        rssiAtOneMeter6G = rssiAtOneMeter6G,
        exponent2G = exponent2G,
        exponent5G = exponent5G,
        exponent6G = exponent6G,
        transmitPowerDbm = transmitPowerDbm,
    )

    fun filterState(): FilterState = FilterState(
        query = query,
        bands = bands.mapNotNull { key -> Band.SCAN_ORDER.firstOrNull { it.key == key } }.toSet(),
        minRssi = minRssi,
        kinds = kinds.mapNotNull { name -> runCatching { SecurityKind.valueOf(name) }.getOrNull() }.toSet(),
        hideHidden = hideHidden,
        onlyStrongestPerSsid = onlyStrongestPerSsid,
        sortKey = runCatching { SortKey.valueOf(sortKey) }.getOrDefault(SortKey.RSSI),
        ascending = sortAscending,
    )

    fun portList(): List<Int> = devicePorts.split(',', ' ', ';')
        .mapNotNull { it.trim().toIntOrNull() }
        .filter { it in 1..65535 }
        .distinct()
        .sorted()

    companion object {
        const val DEFAULT_PORTS = "21,22,23,25,53,80,135,139,143,443,445,554,631,993,995,1080,1723,3240,3389,5000,5001,5357,8000,8080,8443,8883,9000,27017,49152"
    }
}

/**
 * Thin SharedPreferences wrapper exposing a [StateFlow]. Writes are applied synchronously to the
 * in-memory state (so the UI updates immediately) and asynchronously to disk.
 */
class SettingsRepository(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    val current: Settings get() = _settings.value

    fun update(transform: (Settings) -> Settings) {
        val next = transform(_settings.value)
        if (next == _settings.value) return
        persist(next)
        _settings.value = next
    }

    /** Resets everything except the "seen intro" flag and the names given to devices. */
    fun reset() = update {
        Settings(seenIntro = it.seenIntro, deviceCustomNames = it.deviceCustomNames)
    }

    private fun read(): Settings = Settings(
        themeMode = prefs.getString(K_THEME, "system") ?: "system",
        languageTag = prefs.getString(K_LANGUAGE, "system") ?: "system",
        dynamicColor = prefs.getBoolean(K_DYNAMIC, true),
        compactList = prefs.getBoolean(K_COMPACT, false),
        showBssid = prefs.getBoolean(K_SHOW_BSSID, true),
        showVendor = prefs.getBoolean(K_SHOW_VENDOR, true),
        showDistance = prefs.getBoolean(K_SHOW_DISTANCE, true),
        keepScreenOn = prefs.getBoolean(K_KEEP_SCREEN_ON, true),

        autoScan = prefs.getBoolean(K_AUTO_SCAN, true),
        intervalMillis = prefs.getLong(K_INTERVAL, 30_000L),
        respectThrottle = prefs.getBoolean(K_RESPECT_THROTTLE, true),
        scanTimeoutMillis = prefs.getLong(K_SCAN_TIMEOUT, 8_000L),
        smoothing = prefs.getBoolean(K_SMOOTHING, true),
        pauseWhenBackgrounded = prefs.getBoolean(K_PAUSE_BACKGROUND, true),

        query = prefs.getString(K_QUERY, "") ?: "",
        bands = prefs.getStringSet(K_BANDS, null)?.toSet() ?: Band.SCAN_ORDER.map { it.key }.toSet(),
        minRssi = prefs.getInt(K_MIN_RSSI, -100),
        kinds = prefs.getStringSet(K_KINDS, null)?.toSet() ?: emptySet(),
        hideHidden = prefs.getBoolean(K_HIDE_HIDDEN, false),
        onlyStrongestPerSsid = prefs.getBoolean(K_STRONGEST_ONLY, false),
        sortKey = prefs.getString(K_SORT_KEY, SortKey.RSSI.name) ?: SortKey.RSSI.name,
        sortAscending = prefs.getBoolean(K_SORT_ASC, false),

        graphMinRssi = prefs.getInt(K_GRAPH_MIN, -95),
        graphMaxRssi = prefs.getInt(K_GRAPH_MAX, -30),
        timeWindowMinutes = prefs.getInt(K_TIME_WINDOW, 10),
        showGrid = prefs.getBoolean(K_SHOW_GRID, true),
        showDfsShading = prefs.getBoolean(K_SHOW_DFS, true),
        selectedBssids = prefs.getStringSet(K_SELECTED_BSSIDS, null)?.toSet() ?: emptySet(),

        includeDfs = prefs.getBoolean(K_INCLUDE_DFS, false),
        includeChannel14 = prefs.getBoolean(K_INCLUDE_CH14, false),
        crowdedLoad = prefs.getFloat(K_CROWDED_LOAD, 1.0f).toDouble(),

        distanceModel = prefs.getString(K_DISTANCE_MODEL, DistanceEstimator.Model.EMPIRICAL.name)
            ?: DistanceEstimator.Model.EMPIRICAL.name,
        rssiAtOneMeter2G = prefs.getInt(K_RSSI_1M_2G, -41),
        rssiAtOneMeter5G = prefs.getInt(K_RSSI_1M_5G, -46),
        rssiAtOneMeter6G = prefs.getInt(K_RSSI_1M_6G, -50),
        exponent2G = prefs.getFloat(K_EXP_2G, 2.9f).toDouble(),
        exponent5G = prefs.getFloat(K_EXP_5G, 3.3f).toDouble(),
        exponent6G = prefs.getFloat(K_EXP_6G, 3.6f).toDouble(),
        transmitPowerDbm = prefs.getInt(K_TX_POWER, 15),

        maxSamplesPerBssid = prefs.getInt(K_MAX_SAMPLES, 600),
        maxTrackedBssids = prefs.getInt(K_MAX_TRACKED, 60),
        retentionMinutes = prefs.getInt(K_RETENTION, 240),
        persistHistory = prefs.getBoolean(K_PERSIST_HISTORY, true),

        deviceSweep = prefs.getBoolean(K_DEVICE_SWEEP, true),
        deviceMdns = prefs.getBoolean(K_DEVICE_MDNS, true),
        deviceSsdp = prefs.getBoolean(K_DEVICE_SSDP, true),
        devicePortScan = prefs.getBoolean(K_DEVICE_PORT_SCAN, true),
        devicePorts = prefs.getString(K_DEVICE_PORTS, Settings.DEFAULT_PORTS) ?: Settings.DEFAULT_PORTS,
        deviceProbeTimeoutMs = prefs.getInt(K_DEVICE_TIMEOUT, 350),
        deviceParallelism = prefs.getInt(K_DEVICE_PARALLEL, 32),
        deviceCustomNames = prefs.getString(K_DEVICE_NAMES, null)?.let { raw ->
            raw.split('\n').mapNotNull { line ->
                val parts = line.split('=', limit = 2)
                if (parts.size == 2 && parts[0].isNotBlank()) parts[0] to parts[1] else null
            }.toMap()
        } ?: emptyMap(),

        seenIntro = prefs.getBoolean(K_SEEN_INTRO, false),
    )

    private fun persist(s: Settings) {
        prefs.edit().apply {
            putString(K_THEME, s.themeMode)
            putString(K_LANGUAGE, s.languageTag)
            putBoolean(K_DYNAMIC, s.dynamicColor)
            putBoolean(K_COMPACT, s.compactList)
            putBoolean(K_SHOW_BSSID, s.showBssid)
            putBoolean(K_SHOW_VENDOR, s.showVendor)
            putBoolean(K_SHOW_DISTANCE, s.showDistance)
            putBoolean(K_KEEP_SCREEN_ON, s.keepScreenOn)

            putBoolean(K_AUTO_SCAN, s.autoScan)
            putLong(K_INTERVAL, s.intervalMillis)
            putBoolean(K_RESPECT_THROTTLE, s.respectThrottle)
            putLong(K_SCAN_TIMEOUT, s.scanTimeoutMillis)
            putBoolean(K_SMOOTHING, s.smoothing)
            putBoolean(K_PAUSE_BACKGROUND, s.pauseWhenBackgrounded)

            putString(K_QUERY, s.query)
            putStringSet(K_BANDS, s.bands)
            putInt(K_MIN_RSSI, s.minRssi)
            putStringSet(K_KINDS, s.kinds)
            putBoolean(K_HIDE_HIDDEN, s.hideHidden)
            putBoolean(K_STRONGEST_ONLY, s.onlyStrongestPerSsid)
            putString(K_SORT_KEY, s.sortKey)
            putBoolean(K_SORT_ASC, s.sortAscending)

            putInt(K_GRAPH_MIN, s.graphMinRssi)
            putInt(K_GRAPH_MAX, s.graphMaxRssi)
            putInt(K_TIME_WINDOW, s.timeWindowMinutes)
            putBoolean(K_SHOW_GRID, s.showGrid)
            putBoolean(K_SHOW_DFS, s.showDfsShading)
            putStringSet(K_SELECTED_BSSIDS, s.selectedBssids)

            putBoolean(K_INCLUDE_DFS, s.includeDfs)
            putBoolean(K_INCLUDE_CH14, s.includeChannel14)
            putFloat(K_CROWDED_LOAD, s.crowdedLoad.toFloat())

            putString(K_DISTANCE_MODEL, s.distanceModel)
            putInt(K_RSSI_1M_2G, s.rssiAtOneMeter2G)
            putInt(K_RSSI_1M_5G, s.rssiAtOneMeter5G)
            putInt(K_RSSI_1M_6G, s.rssiAtOneMeter6G)
            putFloat(K_EXP_2G, s.exponent2G.toFloat())
            putFloat(K_EXP_5G, s.exponent5G.toFloat())
            putFloat(K_EXP_6G, s.exponent6G.toFloat())
            putInt(K_TX_POWER, s.transmitPowerDbm)

            putInt(K_MAX_SAMPLES, s.maxSamplesPerBssid)
            putInt(K_MAX_TRACKED, s.maxTrackedBssids)
            putInt(K_RETENTION, s.retentionMinutes)
            putBoolean(K_PERSIST_HISTORY, s.persistHistory)

            putBoolean(K_DEVICE_SWEEP, s.deviceSweep)
            putBoolean(K_DEVICE_MDNS, s.deviceMdns)
            putBoolean(K_DEVICE_SSDP, s.deviceSsdp)
            putBoolean(K_DEVICE_PORT_SCAN, s.devicePortScan)
            putString(K_DEVICE_PORTS, s.devicePorts)
            putInt(K_DEVICE_TIMEOUT, s.deviceProbeTimeoutMs)
            putInt(K_DEVICE_PARALLEL, s.deviceParallelism)
            putString(
                K_DEVICE_NAMES,
                s.deviceCustomNames.entries.joinToString("\n") { "${it.key}=${it.value}" },
            )

            putBoolean(K_SEEN_INTRO, s.seenIntro)
        }.apply()
    }

    private companion object {
        const val FILE_NAME = "wifiscope_settings"

        const val K_THEME = "theme_mode"
        const val K_LANGUAGE = "language_tag"
        const val K_DYNAMIC = "dynamic_color"
        const val K_COMPACT = "compact_list"
        const val K_SHOW_BSSID = "show_bssid"
        const val K_SHOW_VENDOR = "show_vendor"
        const val K_SHOW_DISTANCE = "show_distance"
        const val K_KEEP_SCREEN_ON = "keep_screen_on"

        const val K_AUTO_SCAN = "auto_scan"
        const val K_INTERVAL = "scan_interval"
        const val K_RESPECT_THROTTLE = "respect_throttle"
        const val K_SCAN_TIMEOUT = "scan_timeout"
        const val K_SMOOTHING = "rssi_smoothing"
        const val K_PAUSE_BACKGROUND = "pause_background"

        const val K_QUERY = "filter_query"
        const val K_BANDS = "filter_bands"
        const val K_MIN_RSSI = "filter_min_rssi"
        const val K_KINDS = "filter_kinds"
        const val K_HIDE_HIDDEN = "filter_hide_hidden"
        const val K_STRONGEST_ONLY = "filter_strongest_only"
        const val K_SORT_KEY = "sort_key"
        const val K_SORT_ASC = "sort_ascending"

        const val K_GRAPH_MIN = "graph_min_rssi"
        const val K_GRAPH_MAX = "graph_max_rssi"
        const val K_TIME_WINDOW = "time_window_minutes"
        const val K_SHOW_GRID = "show_grid"
        const val K_SHOW_DFS = "show_dfs"
        const val K_SELECTED_BSSIDS = "selected_bssids"

        const val K_INCLUDE_DFS = "include_dfs"
        const val K_INCLUDE_CH14 = "include_channel_14"
        const val K_CROWDED_LOAD = "crowded_load"

        const val K_DISTANCE_MODEL = "distance_model"
        const val K_RSSI_1M_2G = "rssi_1m_2g"
        const val K_RSSI_1M_5G = "rssi_1m_5g"
        const val K_RSSI_1M_6G = "rssi_1m_6g"
        const val K_EXP_2G = "exponent_2g"
        const val K_EXP_5G = "exponent_5g"
        const val K_EXP_6G = "exponent_6g"
        const val K_TX_POWER = "tx_power"

        const val K_MAX_SAMPLES = "max_samples"
        const val K_MAX_TRACKED = "max_tracked"
        const val K_RETENTION = "retention_minutes"
        const val K_PERSIST_HISTORY = "persist_history"

        const val K_DEVICE_SWEEP = "device_sweep"
        const val K_DEVICE_MDNS = "device_mdns"
        const val K_DEVICE_SSDP = "device_ssdp"
        const val K_DEVICE_PORT_SCAN = "device_port_scan"
        const val K_DEVICE_PORTS = "device_ports"
        const val K_DEVICE_TIMEOUT = "device_timeout"
        const val K_DEVICE_PARALLEL = "device_parallel"
        const val K_DEVICE_NAMES = "device_names"

        const val K_SEEN_INTRO = "seen_intro"
    }
}
