package com.wifiscope.app.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.wifiscope.app.R
import com.wifiscope.app.WiFiScopeApp
import com.wifiscope.app.core.AnalysisConfig
import com.wifiscope.app.core.OuiStatus
import com.wifiscope.app.core.Permissions
import com.wifiscope.app.core.ScanThrottler
import com.wifiscope.app.core.ScoringEngine
import com.wifiscope.app.data.Exporter
import com.wifiscope.app.data.ExportResult
import com.wifiscope.app.data.NetworkContext
import com.wifiscope.app.data.UiText
import com.wifiscope.app.data.Settings
import com.wifiscope.app.data.permissionStatus
import com.wifiscope.app.data.model.AccessPoint
import com.wifiscope.app.data.model.AnalysisReport
import com.wifiscope.app.data.model.ConnectionInfo
import com.wifiscope.app.data.model.DeviceScanProgress
import com.wifiscope.app.data.model.DiscoveredDevice
import com.wifiscope.app.data.model.ScanPhase
import com.wifiscope.app.data.model.ScanStats
import com.wifiscope.app.data.model.SignalSample
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max

/** Most networks the signal chart plots at once. */
const val MAX_PLOTTED_SERIES = 6

/** One-shot UI events (toasts and share sheets) that do not belong in the state. */
sealed interface AppEvent {
    data class Toast(@StringRes val resId: Int, val args: List<String> = emptyList()) : AppEvent
    data class Share(val intent: Intent, @StringRes val titleRes: Int) : AppEvent
}

/** Everything the screens render; produced by [MainViewModel]. */
data class UiState(
    val settings: Settings = Settings(),
    val phase: ScanPhase = ScanPhase.IDLE,
    val scanning: Boolean = false,
    val accessPoints: List<AccessPoint> = emptyList(),
    val report: AnalysisReport = AnalysisReport.EMPTY,
    val connection: ConnectionInfo = ConnectionInfo.disconnected(),
    val connectedBssid: String? = null,
    val capabilities: com.wifiscope.app.data.WifiRepository.DeviceCapabilities? = null,
    val permissions: Permissions.Status = Permissions.Status(),
    val stats: ScanStats? = null,
    val lastScanEpochMs: Long? = null,
    val throttledUntilEpochMs: Long? = null,
    val selectedBssids: Set<String> = emptySet(),
    val trackedBssidCount: Int = 0,
    /** Rolling RSSI history for the time graph (last window only, refreshed with each scan). */
    val history: Map<String, List<SignalSample>> = emptyMap(),
    val devices: List<DiscoveredDevice> = emptyList(),
    val deviceProgress: DeviceScanProgress? = null,
    val networkContext: NetworkContext? = null,
    val deviceWarnings: List<UiText> = emptyList(),
    val ouiStatus: OuiStatus? = null,
    val permissionPromptNonce: Int = 0,
) {
    val hasResults: Boolean get() = accessPoints.isNotEmpty()
    val scanBlocked: Boolean
        get() = !permissions.canScan || permissions.locationBlocking ||
            phase == ScanPhase.WIFI_DISABLED
}

/**
 * Drives the scan loop, keeps history/analysis in sync and exposes commands for the UI.
 *
 * The loop honours the platform quota: the effective period is `max(userInterval, 30s)` while
 * throttle protection is on, and a throttled scan makes the loop wait for the reported quota window
 * instead of busy-retrying.
 */
class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val container = WiFiScopeApp.from(application).container
    private val settingsRepository = container.settings
    private val wifiRepository = container.wifi
    private val historyStore = container.history
    private val deviceRepository = container.devices
    private val exporter = container.exporter

    private val _state = MutableStateFlow(
        UiState(
            settings = settingsRepository.current,
            selectedBssids = settingsRepository.current.selectedBssids.take(MAX_PLOTTED_SERIES).toSet(),
        ),
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val _events = Channel<AppEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    private var scanLoop: Job? = null
    private var deviceJob: Job? = null
    private var inForeground = true
    private var scansSincePersist = 0

    init {
        viewModelScope.launch {
            settingsRepository.settings.collect { settings ->
                val previous = _state.value.settings
                _state.update { it.copy(settings = settings) }
                if (previous.autoScan != settings.autoScan || previous.intervalMillis != settings.intervalMillis) {
                    restartAutoScan()
                }
                if (previous.advisorConfig() != settings.advisorConfig()) reanalyze()
            }
        }
        refreshStatus()
        restartAutoScan()
        // The vendor table loads in the background; publish its real status once it is ready.
        viewModelScope.launch(Dispatchers.IO) {
            val status = runCatching {
                container.oui.ensureLoaded()
                container.oui.status()
            }.getOrNull() ?: return@launch
            _state.update { it.copy(ouiStatus = status) }
        }
    }

    // region status

    fun refreshStatus() {
        _state.update {
            it.copy(
                capabilities = wifiRepository.capabilities(),
                permissions = permissionStatus(getApplication()),
                connection = withScanDetails(wifiRepository.connectionInfo(), it.accessPoints),
                ouiStatus = runCatching { container.oui.status() }.getOrNull(),
                trackedBssidCount = historyStore.trackedCount(),
            )
        }
    }

    fun onPermissionsResult() {
        refreshStatus()
        if (_state.value.permissions.canScan) scanNow()
    }

    fun requestPermissions() = _state.update { it.copy(permissionPromptNonce = it.permissionPromptNonce + 1) }

    // endregion

    // region scanning

    private fun restartAutoScan() {
        val previous = scanLoop
        previous?.cancel()
        if (!settingsRepository.current.autoScan) return // paused: manual scans only
        scanLoop = viewModelScope.launch {
            previous?.join() // let a cancelled scan release the scanning flag first
            while (isActive) {
                val settings = settingsRepository.current
                val shouldScan = inForeground || !settings.pauseWhenBackgrounded
                if (shouldScan) {
                    runScan()
                }
                delay(nextDelayMillis())
            }
        }
    }

    private fun nextDelayMillis(): Long {
        val settings = settingsRepository.current
        val configured = settings.intervalMillis.coerceAtLeast(1_000L)
        val floor = if (settings.respectThrottle) ScanThrottler.MIN_AUTO_INTERVAL_MILLIS else 3_000L
        var delayMs = max(configured, floor)
        if (settings.respectThrottle && _state.value.phase == ScanPhase.THROTTLED) {
            val retry = _state.value.stats?.retryAfterMs ?: 0L
            delayMs = max(delayMs, retry + 1_500L)
        }
        return delayMs
    }

    fun scanNow() {
        viewModelScope.launch { runScan() }
    }

    private suspend fun runScan() {
        if (_state.value.scanning) return
        _state.update { it.copy(scanning = true, phase = ScanPhase.REQUESTED) }

        val result = try {
            wifiRepository.scan()
        } catch (cancelled: CancellationException) {
            // Restarting or pausing the loop cancels mid-scan; do not leave the flag stuck.
            _state.update { it.copy(scanning = false, phase = ScanPhase.IDLE) }
            throw cancelled
        } catch (error: Exception) {
            android.util.Log.w("MainViewModel", "scan threw", error)
            _state.update { it.copy(scanning = false, phase = ScanPhase.ERROR) }
            _events.send(AppEvent.Toast(R.string.toast_scan_failed, listOf(error.message ?: "error")))
            return
        }

        val now = System.currentTimeMillis()
        val snapshot = result.snapshot
        val accessPoints = snapshot?.accessPoints ?: emptyList()
        val rawConnection = wifiRepository.connectionInfo()
        val connectedBssid = accessPoints.firstOrNull { it.isCurrentNetwork }?.bssid
            ?: rawConnection.bssid?.uppercase()
        val connection = withScanDetails(rawConnection, accessPoints)

        // Throttled or cached results are old samples and must not be recorded again.
        if (result.fresh && snapshot != null && accessPoints.isNotEmpty()) {
            historyStore.record(snapshot)
        }

        val historyWindow: Map<String, List<SignalSample>>
        val report: AnalysisReport
        try {
            historyWindow = withContext(Dispatchers.Default) { historyStore.all(chartWindowMillis()) }
            report = analyze(accessPoints, historyWindow, connectedBssid)
        } catch (cancelled: CancellationException) {
            _state.update { it.copy(scanning = false, phase = ScanPhase.IDLE) }
            throw cancelled
        }
        // A fresh but empty result means nothing is in range; keep old rows only for failed scans.
        val replaceResults = accessPoints.isNotEmpty() || result.fresh

        _state.update { current ->
            current.copy(
                scanning = false,
                phase = result.phase,
                accessPoints = if (replaceResults) accessPoints else current.accessPoints,
                report = if (replaceResults) report else current.report,
                connection = connection,
                connectedBssid = connectedBssid,
                capabilities = wifiRepository.capabilities(),
                permissions = permissionStatus(getApplication()),
                stats = snapshot?.stats ?: current.stats,
                lastScanEpochMs = if (snapshot != null) now else current.lastScanEpochMs,
                throttledUntilEpochMs = if (result.phase == ScanPhase.THROTTLED) {
                    now + (snapshot?.stats?.retryAfterMs ?: 0L)
                } else {
                    null
                },
                selectedBssids = pruneSelection(current.selectedBssids, accessPoints, historyWindow),
                trackedBssidCount = historyStore.trackedCount(),
                history = historyWindow,
            )
        }

        persistHistoryIfNeeded()
        result.detail?.let { detail -> android.util.Log.d("MainViewModel", "scan detail: $detail") }
    }

    private fun chartWindowMillis(): Long = max(
        HISTORY_ANALYSIS_WINDOW_MS,
        settingsRepository.current.timeWindowMinutes * 60_000L,
    )

    private suspend fun analyze(
        accessPoints: List<AccessPoint>,
        history: Map<String, List<SignalSample>>,
        connectedBssid: String?,
    ): AnalysisReport {
        if (accessPoints.isEmpty()) return AnalysisReport.EMPTY
        val config = AnalysisConfig(advisor = settingsRepository.current.advisorConfig())
        return withContext(Dispatchers.Default) {
            runCatching {
                ScoringEngine.analyze(
                    accessPoints = accessPoints,
                    history = history,
                    currentBssid = connectedBssid,
                    config = config,
                )
            }.getOrElse {
                android.util.Log.w("MainViewModel", "analysis failed", it)
                AnalysisReport.EMPTY
            }
        }
    }

    /** Applies changed advisor settings to the networks already on screen. */
    private fun reanalyze() {
        viewModelScope.launch {
            val snapshot = _state.value
            if (snapshot.accessPoints.isEmpty()) return@launch
            val report = analyze(snapshot.accessPoints, snapshot.history, snapshot.connectedBssid)
            _state.update { if (it.accessPoints === snapshot.accessPoints) it.copy(report = report) else it }
        }
    }

    /**
     * WifiInfo carries no RSN/WPA information elements, so the security block (and the standard on
     * platforms below API 30) is taken from the BSS entry that matches the connection.
     */
    private fun withScanDetails(connection: ConnectionInfo, accessPoints: List<AccessPoint>): ConnectionInfo {
        val bssid = connection.bssid?.uppercase() ?: return connection
        val ap = accessPoints.firstOrNull { it.bssid == bssid } ?: return connection
        return connection.copy(
            security = connection.security ?: ap.security,
            standard = connection.standard ?: ap.standard.label.takeIf { it.isNotEmpty() },
            generation = connection.generation ?: ap.standard.generation.takeIf { it.isNotEmpty() },
        )
    }

    /**
     * Drops selected networks that are neither visible nor in the chart window. One missed scan must
     * not lose a selection, and an empty selection stays empty (the chart has its own fallback).
     */
    private fun pruneSelection(
        selected: Set<String>,
        accessPoints: List<AccessPoint>,
        history: Map<String, List<SignalSample>>,
    ): Set<String> {
        if (accessPoints.isEmpty()) return selected
        val visible = accessPoints.map { it.bssid }.toSet()
        return selected.filter { it in visible || it in history }.toSet()
    }

    private fun persistHistoryIfNeeded() {
        scansSincePersist += 1
        if (scansSincePersist >= PERSIST_EVERY_SCANS) {
            scansSincePersist = 0
            viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) { historyStore.persist() }
        }
    }

    fun onForeground() {
        if (inForeground) return
        inForeground = true
        refreshStatus()
        restartAutoScan()
    }

    fun onBackground() {
        if (!inForeground) return
        inForeground = false
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) { historyStore.persist() }
    }

    override fun onCleared() {
        super.onCleared()
        scanLoop?.cancel()
        deviceJob?.cancel()
        runCatching { historyStore.persist() }
    }

    // endregion

    // region history & selection

    fun historyOf(bssid: String, windowMillis: Long? = null): List<SignalSample> =
        historyStore.samplesOf(bssid, windowMillis)

    fun toggleSelectedBssid(bssid: String) {
        val selected = _state.value.selectedBssids
        if (bssid !in selected && selected.size >= MAX_PLOTTED_SERIES) return
        _state.update { current ->
            val next = if (bssid in current.selectedBssids) {
                current.selectedBssids - bssid
            } else {
                (current.selectedBssids + bssid)
            }
            current.copy(selectedBssids = next)
        }
        settingsRepository.update { it.copy(selectedBssids = _state.value.selectedBssids) }
    }

    fun selectOnly(bssid: String) {
        _state.update { it.copy(selectedBssids = setOf(bssid)) }
        settingsRepository.update { it.copy(selectedBssids = setOf(bssid)) }
    }

    fun clearSelection() {
        _state.update { it.copy(selectedBssids = emptySet()) }
        settingsRepository.update { it.copy(selectedBssids = emptySet()) }
    }

    fun clearHistory() {
        historyStore.clear()
        _state.update { it.copy(trackedBssidCount = 0, history = emptyMap()) }
        viewModelScope.launch { _events.send(AppEvent.Toast(R.string.toast_history_cleared)) }
    }

    // endregion

    // region devices

    fun startDeviceScan() {
        if (deviceJob?.isActive == true) return
        _state.update { it.copy(deviceProgress = DeviceScanProgress(running = true, totalProbes = 1, completedProbes = 0, deviceCount = 0)) }
        val previous = deviceJob
        deviceJob = viewModelScope.launch {
            previous?.join() // a cancelled sweep may still be unwinding
            val job = coroutineContext[Job]
            val outcome = try {
                withContext(Dispatchers.Default) {
                    deviceRepository.discover { progress ->
                        if (job?.isActive == true) _state.update { it.copy(deviceProgress = progress) }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _state.update { it.copy(deviceProgress = null) }
                _events.send(AppEvent.Toast(R.string.toast_devices_failed, listOf(error.message ?: "error")))
                return@launch
            }
            _state.update {
                it.copy(
                    devices = outcome.devices,
                    networkContext = outcome.network,
                    deviceWarnings = outcome.warnings,
                    deviceProgress = null,
                )
            }
            _events.send(AppEvent.Toast(R.string.toast_devices_done, listOf(outcome.devices.size.toString())))
        }
    }

    fun cancelDeviceScan() {
        deviceJob?.cancel()
        _state.update { it.copy(deviceProgress = null) }
    }

    fun renameDevice(key: String, rawName: String) {
        val name = rawName.replace(Regex("\\s+"), " ").trim() // names are stored one per line
        val oldName = settingsRepository.current.deviceCustomNames[key]
        settingsRepository.update { current ->
            val names = current.deviceCustomNames.toMutableMap()
            if (name.isBlank()) names.remove(key) else names[key] = name
            current.copy(deviceCustomNames = names)
        }
        _state.update { current ->
            current.copy(devices = current.devices.map { device ->
                if (device.ipAddress != key && device.macAddress != key) device
                else device.copy(hostNames = setOfNotNull(name.ifBlank { null }) + (device.hostNames - setOfNotNull(oldName)))
            })
        }
    }

    // endregion

    // region export

    fun exportAccessPoints(asJson: Boolean) {
        val accessPoints = _state.value.accessPoints
        if (accessPoints.isEmpty()) {
            viewModelScope.launch { _events.send(AppEvent.Toast(R.string.toast_nothing_to_export)) }
            return
        }
        val context = Exporter.rowContext(
            accessPoints = accessPoints,
            scores = _state.value.report.scores,
            distanceParams = settingsRepository.current.distanceParams(),
        )
        val result = if (asJson) {
            exporter.accessPointsJson(accessPoints, context)
        } else {
            exporter.accessPointsCsv(accessPoints, context)
        }
        shareExport(result, R.string.share_aps_title)
    }

    fun exportDevices(asJson: Boolean) {
        val devices = _state.value.devices
        if (devices.isEmpty()) {
            viewModelScope.launch { _events.send(AppEvent.Toast(R.string.toast_nothing_to_export)) }
            return
        }
        val result = if (asJson) exporter.devicesJson(devices) else exporter.devicesCsv(devices)
        shareExport(result, R.string.share_devices_title)
    }

    fun exportAnalysis(asJson: Boolean) {
        val report = _state.value.report
        if (report.environment.apCount == 0) {
            viewModelScope.launch { _events.send(AppEvent.Toast(R.string.toast_nothing_to_export)) }
            return
        }
        val result = exporter.analysisJson(report, _state.value.accessPoints)
        shareExport(result, R.string.share_analysis_title)
    }

    private fun shareExport(result: ExportResult, @StringRes titleRes: Int) {
        if (!result.ok) {
            viewModelScope.launch {
                _events.send(AppEvent.Toast(R.string.toast_export_failed, listOf(result.error ?: "error")))
            }
            return
        }
        val intent = exporter.shareIntent(result)
        if (intent == null) {
            viewModelScope.launch { _events.send(AppEvent.Toast(R.string.toast_export_failed, listOf("provider"))) }
            return
        }
        viewModelScope.launch { _events.send(AppEvent.Share(intent, titleRes)) }
    }

    // endregion

    // region settings / OUI

    fun updateSettings(transform: (Settings) -> Settings) = settingsRepository.update(transform)

    fun importOui(uri: Uri) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val result = container.oui.importFrom(uri)
            _state.update { it.copy(ouiStatus = runCatching { container.oui.status() }.getOrNull()) }
            _events.send(
                if (result.error == null && result.imported > 0) {
                    AppEvent.Toast(R.string.toast_oui_imported, listOf(result.imported.toString(), result.fileName ?: ""))
                } else {
                    AppEvent.Toast(R.string.toast_oui_import_failed, listOf(result.error ?: "no data"))
                },
            )
        }
    }

    fun clearImportedOui() {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            container.oui.clearImported()
            _state.update { it.copy(ouiStatus = runCatching { container.oui.status() }.getOrNull()) }
            _events.send(AppEvent.Toast(R.string.toast_oui_cleared))
        }
    }

    fun resetSettings() {
        settingsRepository.reset()
        // The settings collector restarts the loop and refreshes the analysis where needed.
        _state.update { it.copy(selectedBssids = emptySet()) }
    }

    // endregion

    companion object {
        private const val PERSIST_EVERY_SCANS = 10
        private const val HISTORY_ANALYSIS_WINDOW_MS = 5L * 60_000L
    }
}
