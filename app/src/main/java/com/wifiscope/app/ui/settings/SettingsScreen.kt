@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.wifiscope.app.ui.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.wifiscope.app.R
import com.wifiscope.app.core.OuiStatus
import com.wifiscope.app.core.Permissions
import com.wifiscope.app.core.ScanThrottler
import com.wifiscope.app.data.Settings
import com.wifiscope.app.data.WifiRepository
import com.wifiscope.app.ui.SUPPORTED_LANGUAGES
import com.wifiscope.app.ui.UiState
import com.wifiscope.app.ui.components.ChoiceRow
import com.wifiscope.app.ui.components.HintText
import com.wifiscope.app.ui.components.InfoRow
import com.wifiscope.app.ui.components.wifiStateText
import com.wifiscope.app.ui.components.yesNoText
import com.wifiscope.app.ui.components.LabeledSwitch
import com.wifiscope.app.ui.components.SectionCard
import com.wifiscope.app.ui.components.SliderRow
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Shown in the about section; kept in code so a version bump never breaks translations. */
private const val APP_VERSION = "1.0.0"

/**
 * Settings tab. Every preference writes through [onUpdateSettings] so the ViewModel stays the only
 * owner of persistence; destructive actions (clear history, reset) confirm first.
 */
@Composable
fun SettingsScreen(
    state: UiState,
    onUpdateSettings: ((Settings) -> Settings) -> Unit,
    onImportOui: (Uri) -> Unit,
    onClearOui: () -> Unit,
    onClearHistory: () -> Unit,
    onResetSettings: () -> Unit,
    onOpenConnection: () -> Unit,
    onRequestPermissions: () -> Unit,
    onScanNow: () -> Unit,
) {
    var confirmClearHistory by rememberSaveable { mutableStateOf(false) }
    var confirmReset by rememberSaveable { mutableStateOf(false) }
    val ouiPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onImportOui(uri)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, top = 12.dp, end = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { PermissionsSection(state = state, onRequestPermissions = onRequestPermissions) }
        item { AppearanceSection(settings = state.settings, onUpdate = onUpdateSettings) }
        item { ScanSection(settings = state.settings, onUpdate = onUpdateSettings) }
        item { DistanceSection(settings = state.settings, onUpdate = onUpdateSettings) }
        item { HistorySection(state.settings, state.trackedBssidCount, onUpdateSettings) { confirmClearHistory = true } }
        item { OuiSection(state.ouiStatus, onImport = { runCatching { ouiPicker.launch(arrayOf("*/*")) } }, onClear = onClearOui) }
        item { AboutSection(onOpenConnection = onOpenConnection, onScanNow = onScanNow, onReset = { confirmReset = true }) }
    }

    if (confirmClearHistory) {
        ConfirmDialog(
            title = stringResource(R.string.dialog_clear_history_title),
            message = stringResource(R.string.dialog_clear_history_message),
            confirmLabel = stringResource(R.string.action_clear),
            onConfirm = { confirmClearHistory = false; onClearHistory() },
            onDismiss = { confirmClearHistory = false },
        )
    }
    if (confirmReset) {
        ConfirmDialog(
            title = stringResource(R.string.dialog_reset_title),
            message = stringResource(R.string.dialog_reset_message),
            confirmLabel = stringResource(R.string.action_reset),
            onConfirm = { confirmReset = false; onResetSettings() },
            onDismiss = { confirmReset = false },
        )
    }
}

// region sections

@Composable
private fun PermissionsSection(state: UiState, onRequestPermissions: () -> Unit) {
    val context = LocalContext.current
    val permissions: Permissions.Status = state.permissions
    val caps = state.capabilities
    SectionCard(
        title = stringResource(R.string.section_permissions),
        subtitle = stringResource(R.string.section_permissions_subtitle),
    ) {
        InfoRow(stringResource(R.string.perm_can_scan), grantedText(permissions.canScan))
        InfoRow(stringResource(R.string.perm_fine_location), grantedText(permissions.hasFineLocation))
        InfoRow(stringResource(R.string.perm_coarse_location), grantedText(permissions.hasCoarseLocation))
        InfoRow(stringResource(R.string.perm_nearby_wifi), optionalGrantText(permissions.hasNearbyWifi))
        InfoRow(stringResource(R.string.perm_local_network), optionalGrantText(permissions.hasLocalNetwork))
        InfoRow(stringResource(R.string.perm_location_service), grantedText(permissions.locationServiceEnabled))
        InfoRow(stringResource(R.string.perm_location_required), yesNoText(permissions.locationServiceRequired))
        InfoRow(stringResource(R.string.cap_wifi_state), wifiStateText(caps?.wifiState))
        InfoRow(stringResource(R.string.cap_5ghz), yesNoText(caps?.is5GHzSupported))
        InfoRow(stringResource(R.string.cap_6ghz), yesNoText(caps?.is6GHzSupported))
        InfoRow(stringResource(R.string.cap_scan_always_available), yesNoText(caps?.scanAlwaysAvailable))
        InfoRow(stringResource(R.string.cap_scan_throttle), yesNoText(caps?.scanThrottleEnabled))
        Spacer(Modifier.height(10.dp))
        Button(onClick = onRequestPermissions, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.action_request_permissions))
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { runCatching { context.startActivity(WifiRepository.wifiSettingsIntent()) } },
                modifier = Modifier.weight(1f),
            ) { Text(stringResource(R.string.action_open_wifi_settings), style = MaterialTheme.typography.labelMedium) }
            OutlinedButton(
                onClick = { runCatching { context.startActivity(WifiRepository.locationSettingsIntent()) } },
                modifier = Modifier.weight(1f),
            ) { Text(stringResource(R.string.action_open_location_settings), style = MaterialTheme.typography.labelMedium) }
        }
    }
}

@Composable
private fun AppearanceSection(settings: Settings, onUpdate: ((Settings) -> Settings) -> Unit) {
    val themeSystem = stringResource(R.string.theme_system)
    val themeLight = stringResource(R.string.theme_light)
    val themeDark = stringResource(R.string.theme_dark)
    val languageSystem = stringResource(R.string.language_system)
    SectionCard(title = stringResource(R.string.section_appearance)) {
        ChoiceRow(
            title = stringResource(R.string.setting_theme),
            options = listOf("system", "light", "dark"),
            selected = settings.themeMode,
            labelFor = { key -> when (key) { "light" -> themeLight; "dark" -> themeDark; else -> themeSystem } },
            onSelect = { value -> onUpdate { it.copy(themeMode = value) } },
        )
        ChoiceRow(
            title = stringResource(R.string.setting_language),
            options = SUPPORTED_LANGUAGES,
            selected = settings.languageTag,
            labelFor = { tag ->
                when (tag) { "zh" -> "简体中文"; "zh-TW" -> "繁體中文"; "en" -> "English"; else -> languageSystem }
            },
            onSelect = { value -> onUpdate { it.copy(languageTag = value) } },
        )
        PrefSwitch(stringResource(R.string.setting_dynamic_color), settings.dynamicColor,
            stringResource(R.string.setting_dynamic_color_subtitle)) { v -> onUpdate { it.copy(dynamicColor = v) } }
        PrefSwitch(stringResource(R.string.setting_compact_list), settings.compactList) { v -> onUpdate { it.copy(compactList = v) } }
        PrefSwitch(stringResource(R.string.setting_show_bssid), settings.showBssid) { v -> onUpdate { it.copy(showBssid = v) } }
        PrefSwitch(stringResource(R.string.setting_show_vendor), settings.showVendor) { v -> onUpdate { it.copy(showVendor = v) } }
        PrefSwitch(stringResource(R.string.setting_show_distance), settings.showDistance,
            stringResource(R.string.setting_show_distance_subtitle)) { v -> onUpdate { it.copy(showDistance = v) } }
        PrefSwitch(stringResource(R.string.setting_keep_screen_on), settings.keepScreenOn) { v -> onUpdate { it.copy(keepScreenOn = v) } }
    }
}

@Composable
private fun ScanSection(settings: Settings, onUpdate: ((Settings) -> Settings) -> Unit) {
    SectionCard(title = stringResource(R.string.section_scanning)) {
        PrefSwitch(stringResource(R.string.setting_auto_scan), settings.autoScan) { v -> onUpdate { it.copy(autoScan = v) } }
        PrefSwitch(stringResource(R.string.setting_respect_throttle), settings.respectThrottle,
            stringResource(R.string.setting_respect_throttle_subtitle)) { v -> onUpdate { it.copy(respectThrottle = v) } }
        PrefSwitch(stringResource(R.string.setting_smoothing), settings.smoothing,
            stringResource(R.string.setting_smoothing_subtitle)) { v -> onUpdate { it.copy(smoothing = v) } }
        PrefSwitch(stringResource(R.string.setting_pause_background), settings.pauseWhenBackgrounded) { v ->
            onUpdate { it.copy(pauseWhenBackgrounded = v) }
        }
        ChoiceRow(
            title = stringResource(R.string.setting_interval),
            options = ScanThrottler.allowedIntervalsMillis(),
            selected = settings.intervalMillis,
            labelFor = ::intervalLabel,
            onSelect = { value -> onUpdate { it.copy(intervalMillis = value) } },
        )
        HintText(stringResource(R.string.setting_interval_floor))
        SliderRow(
            title = stringResource(R.string.setting_scan_timeout),
            value = settings.scanTimeoutMillis.toFloat(),
            onValueChange = { v -> onUpdate { it.copy(scanTimeoutMillis = v.roundToLong()) } },
            valueRange = 2_000f..20_000f,
            valueLabel = "${settings.scanTimeoutMillis} ms",
            steps = 17,
        )
    }
}

@Composable
private fun DistanceSection(settings: Settings, onUpdate: ((Settings) -> Settings) -> Unit) {
    val empirical = stringResource(R.string.distance_model_empirical)
    val freeSpace = stringResource(R.string.distance_model_free_space)
    val disabled = stringResource(R.string.distance_model_disabled)
    SectionCard(
        title = stringResource(R.string.section_distance),
        subtitle = stringResource(R.string.section_distance_subtitle),
    ) {
        ChoiceRow(
            title = stringResource(R.string.setting_distance_model),
            options = listOf("EMPIRICAL", "FREE_SPACE", "DISABLED"),
            selected = settings.distanceModel,
            labelFor = { key -> when (key) { "FREE_SPACE" -> freeSpace; "DISABLED" -> disabled; else -> empirical } },
            onSelect = { value -> onUpdate { it.copy(distanceModel = value) } },
        )
        HintText(stringResource(R.string.distance_model_hint))
        Spacer(Modifier.height(4.dp))
        IntSliderRow(stringResource(R.string.setting_rssi_1m_2g), settings.rssiAtOneMeter2G, -60f..-20f,
            "${settings.rssiAtOneMeter2G} dBm") { v -> onUpdate { it.copy(rssiAtOneMeter2G = v) } }
        IntSliderRow(stringResource(R.string.setting_rssi_1m_5g), settings.rssiAtOneMeter5G, -60f..-20f,
            "${settings.rssiAtOneMeter5G} dBm") { v -> onUpdate { it.copy(rssiAtOneMeter5G = v) } }
        IntSliderRow(stringResource(R.string.setting_rssi_1m_6g), settings.rssiAtOneMeter6G, -60f..-20f,
            "${settings.rssiAtOneMeter6G} dBm") { v -> onUpdate { it.copy(rssiAtOneMeter6G = v) } }
        DoubleSliderRow(stringResource(R.string.setting_exponent_2g), settings.exponent2G) { v -> onUpdate { it.copy(exponent2G = v) } }
        DoubleSliderRow(stringResource(R.string.setting_exponent_5g), settings.exponent5G) { v -> onUpdate { it.copy(exponent5G = v) } }
        DoubleSliderRow(stringResource(R.string.setting_exponent_6g), settings.exponent6G) { v -> onUpdate { it.copy(exponent6G = v) } }
        IntSliderRow(stringResource(R.string.setting_tx_power), settings.transmitPowerDbm, 0f..30f,
            "${settings.transmitPowerDbm} dBm") { v -> onUpdate { it.copy(transmitPowerDbm = v) } }
    }
}

@Composable
private fun HistorySection(
    settings: Settings,
    trackedBssidCount: Int,
    onUpdate: ((Settings) -> Settings) -> Unit,
    onClearHistory: () -> Unit,
) {
    SectionCard(
        title = stringResource(R.string.section_history),
        subtitle = stringResource(R.string.section_history_subtitle),
    ) {
        InfoRow(stringResource(R.string.setting_tracked_bssids), trackedBssidCount.toString())
        PrefSwitch(stringResource(R.string.setting_persist_history), settings.persistHistory,
            stringResource(R.string.setting_persist_history_subtitle)) { v -> onUpdate { it.copy(persistHistory = v) } }
        IntSliderRow(stringResource(R.string.setting_max_samples), settings.maxSamplesPerBssid, 100f..2_000f,
            settings.maxSamplesPerBssid.toString(), steps = 18) { v -> onUpdate { it.copy(maxSamplesPerBssid = v) } }
        IntSliderRow(stringResource(R.string.setting_max_tracked), settings.maxTrackedBssids, 10f..200f,
            settings.maxTrackedBssids.toString(), steps = 18) { v -> onUpdate { it.copy(maxTrackedBssids = v) } }
        IntSliderRow(stringResource(R.string.setting_retention), settings.retentionMinutes, 30f..1_440f,
            retentionLabel(settings.retentionMinutes), steps = 46) { v -> onUpdate { it.copy(retentionMinutes = v) } }
        Spacer(Modifier.height(6.dp))
        OutlinedButton(onClick = onClearHistory, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.action_clear_history))
        }
    }
}

@Composable
private fun OuiSection(status: OuiStatus?, onImport: () -> Unit, onClear: () -> Unit) {
    SectionCard(
        title = stringResource(R.string.section_oui),
        subtitle = stringResource(R.string.section_oui_subtitle),
    ) {
        InfoRow(stringResource(R.string.oui_builtin), status?.builtinCount?.toString())
        InfoRow(stringResource(R.string.oui_imported), status?.importedCount?.toString())
        InfoRow(stringResource(R.string.oui_file), status?.importedFileName, mono = true)
        HintText(stringResource(R.string.oui_import_hint))
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onImport, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.action_import_oui), style = MaterialTheme.typography.labelMedium)
            }
            OutlinedButton(onClick = onClear, modifier = Modifier.weight(1f), enabled = (status?.importedCount ?: 0) > 0) {
                Text(stringResource(R.string.action_clear_oui), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun AboutSection(onOpenConnection: () -> Unit, onScanNow: () -> Unit, onReset: () -> Unit) {
    SectionCard(title = stringResource(R.string.section_about)) {
        InfoRow(stringResource(R.string.about_app_label), stringResource(R.string.app_name))
        InfoRow(stringResource(R.string.about_version_label), APP_VERSION)
        HintText(stringResource(R.string.about_privacy))
        Spacer(Modifier.height(4.dp))
        HintText(stringResource(R.string.about_oss))
        Spacer(Modifier.height(10.dp))
        Button(onClick = onOpenConnection, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.action_view_connection))
        }
        Spacer(Modifier.height(6.dp))
        OutlinedButton(onClick = onScanNow, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.action_scan_now))
        }
        TextButton(onClick = onReset, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.action_reset_settings))
        }
    }
}

// endregion

// region helpers

@Composable
private fun ConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun PrefSwitch(
    title: String,
    checked: Boolean,
    subtitle: String? = null,
    onChange: (Boolean) -> Unit,
) = LabeledSwitch(title = title, checked = checked, onCheckedChange = onChange, subtitle = subtitle)

/** Integer slider; [steps] defaults to one-unit increments across [range]. */
@Composable
private fun IntSliderRow(
    title: String,
    value: Int,
    range: ClosedFloatingPointRange<Float>,
    valueLabel: String,
    steps: Int = -1,
    onChange: (Int) -> Unit,
) {
    SliderRow(
        title = title,
        value = value.toFloat(),
        onValueChange = { picked -> onChange(picked.roundToInt()) },
        valueRange = range,
        valueLabel = valueLabel,
        steps = if (steps >= 0) steps else (range.endInclusive - range.start).toInt() - 1,
    )
}

/** Path-loss exponent slider: 1.5 .. 4.5 in 0.1 steps so the label keeps one decimal. */
@Composable
private fun DoubleSliderRow(title: String, value: Double, onChange: (Double) -> Unit) {
    SliderRow(
        title = title,
        value = value.toFloat(),
        onValueChange = { picked -> onChange((picked * 10).roundToInt() / 10.0) },
        valueRange = 1.5f..4.5f,
        valueLabel = oneDecimal(value),
        steps = 29,
    )
}

@Composable
private fun grantedText(granted: Boolean): String =
    stringResource(if (granted) R.string.state_granted else R.string.state_denied)

@Composable
private fun optionalGrantText(granted: Boolean?): String =
    if (granted == null) stringResource(R.string.value_na) else grantedText(granted)

private fun intervalLabel(millis: Long): String =
    if (millis >= 60_000L) "${millis / 60_000L} min" else "${millis / 1_000L} s"

private fun retentionLabel(minutes: Int): String =
    if (minutes >= 60 && minutes % 60 == 0) "${minutes / 60} h" else "$minutes min"

private fun oneDecimal(value: Double): String = String.format(Locale.US, "%.1f", value)
