package com.wifiscope.app.ui.components

import com.wifiscope.app.data.model.WifiState
import androidx.compose.ui.res.stringResource
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import com.wifiscope.app.R
import com.wifiscope.app.data.model.AdviceItem
import com.wifiscope.app.data.model.AdviceKind
import com.wifiscope.app.data.model.AdviceSeverity
import com.wifiscope.app.data.model.Band
import com.wifiscope.app.data.model.DeviceCategory
import com.wifiscope.app.data.model.ScoreGrade
import com.wifiscope.app.data.model.ScanPhase
import com.wifiscope.app.data.model.SecurityKind
import com.wifiscope.app.data.model.SortKey
import androidx.annotation.StringRes

/** Localized labels for the model enums. Centralised so translations stay consistent. */

@Composable
fun bandLabel(band: Band): String = when (band) {
    Band.TWO_GHZ -> androidx.compose.ui.res.stringResource(R.string.band_2g)
    Band.FIVE_GHZ -> androidx.compose.ui.res.stringResource(R.string.band_5g)
    Band.SIX_GHZ -> androidx.compose.ui.res.stringResource(R.string.band_6g)
    Band.UNKNOWN -> androidx.compose.ui.res.stringResource(R.string.band_unknown)
}

@Composable
fun securityKindLabel(kind: SecurityKind): String {
    val resId = when (kind) {
        SecurityKind.OPEN -> R.string.security_open
        SecurityKind.WEP -> R.string.security_wep
        SecurityKind.WPA_PERSONAL -> R.string.security_wpa_personal
        SecurityKind.WPA_ENTERPRISE -> R.string.security_wpa_enterprise
        SecurityKind.WPA2_PERSONAL -> R.string.security_wpa2_personal
        SecurityKind.WPA2_ENTERPRISE -> R.string.security_wpa2_enterprise
        SecurityKind.WPA3_PERSONAL -> R.string.security_wpa3_personal
        SecurityKind.WPA3_ENTERPRISE -> R.string.security_wpa3_enterprise
        SecurityKind.WPA3_TRANSITION -> R.string.security_wpa3_transition
        SecurityKind.OWE -> R.string.security_owe
        SecurityKind.WAPI -> R.string.security_wapi
        SecurityKind.UNKNOWN -> R.string.security_unknown
    }
    return androidx.compose.ui.res.stringResource(resId)
}

@Composable
fun gradeLabel(grade: ScoreGrade): String = grade.name

@Composable
fun sortKeyLabel(key: SortKey): String {
    val resId = when (key) {
        SortKey.RSSI -> R.string.sort_rssi
        SortKey.SSID -> R.string.sort_ssid
        SortKey.CHANNEL -> R.string.sort_channel
        SortKey.BAND -> R.string.sort_band
        SortKey.SECURITY -> R.string.sort_security
        SortKey.VENDOR -> R.string.sort_vendor
        SortKey.DISTANCE -> R.string.sort_distance
        SortKey.SCORE -> R.string.sort_score
        SortKey.SEEN -> R.string.sort_seen
    }
    return androidx.compose.ui.res.stringResource(resId)
}

@Composable
fun deviceCategoryLabel(category: DeviceCategory): String {
    val resId = when (category) {
        DeviceCategory.GATEWAY -> R.string.category_gateway
        DeviceCategory.PHONE -> R.string.category_phone
        DeviceCategory.TABLET -> R.string.category_tablet
        DeviceCategory.LAPTOP -> R.string.category_laptop
        DeviceCategory.DESKTOP -> R.string.category_desktop
        DeviceCategory.TV -> R.string.category_tv
        DeviceCategory.CONSOLE -> R.string.category_console
        DeviceCategory.PRINTER -> R.string.category_printer
        DeviceCategory.CAMERA -> R.string.category_camera
        DeviceCategory.SPEAKER -> R.string.category_speaker
        DeviceCategory.STORAGE -> R.string.category_storage
        DeviceCategory.SERVER -> R.string.category_server
        DeviceCategory.ACCESS_POINT -> R.string.category_access_point
        DeviceCategory.IOT -> R.string.category_iot
        DeviceCategory.VEHICLE -> R.string.category_vehicle
        DeviceCategory.UNKNOWN -> R.string.category_unknown
    }
    return androidx.compose.ui.res.stringResource(resId)
}

@Composable
fun scanPhaseLabel(phase: ScanPhase): String {
    val resId = when (phase) {
        ScanPhase.IDLE -> R.string.phase_idle
        ScanPhase.REQUESTED -> R.string.phase_requested
        ScanPhase.RUNNING -> R.string.phase_running
        ScanPhase.SUCCESS -> R.string.phase_success
        ScanPhase.THROTTLED -> R.string.phase_throttled
        ScanPhase.SKIPPED -> R.string.phase_skipped
        ScanPhase.PERMISSION_MISSING -> R.string.phase_permission_missing
        ScanPhase.WIFI_DISABLED -> R.string.phase_wifi_disabled
        ScanPhase.LOCATION_DISABLED -> R.string.phase_location_disabled
        ScanPhase.EMPTY_RESULT -> R.string.phase_empty
        ScanPhase.ERROR -> R.string.phase_error
    }
    return androidx.compose.ui.res.stringResource(resId)
}

@Composable
fun adviceSeverityLabel(severity: AdviceSeverity): String {
    val resId = when (severity) {
        AdviceSeverity.CRITICAL -> R.string.severity_critical
        AdviceSeverity.WARNING -> R.string.severity_warning
        AdviceSeverity.INFO -> R.string.severity_info
        AdviceSeverity.POSITIVE -> R.string.severity_good
    }
    return androidx.compose.ui.res.stringResource(resId)
}

/**
 * Renders one analyzer finding. Parameter keys come from
 * [com.wifiscope.app.core.ScoringEngine] (`ssid`, `channel`, `band`, `count`, ...).
 */
@Composable
fun adviceText(item: AdviceItem): String {
    val params = item.params
    fun param(key: String, fallback: String = "") = params[key] ?: fallback
    val ssid = param(ScoringKeys.SSID, param(ScoringKeys.BSSID, "?"))
    return when (item.kind) {
        AdviceKind.OPEN_NETWORK -> androidx.compose.ui.res.stringResource(R.string.advice_open_network, ssid)
        AdviceKind.WEP_NETWORK -> androidx.compose.ui.res.stringResource(R.string.advice_wep_network, ssid)
        AdviceKind.WEAK_CIPHER -> androidx.compose.ui.res.stringResource(R.string.advice_weak_cipher, ssid)
        AdviceKind.WPS_ENABLED -> androidx.compose.ui.res.stringResource(R.string.advice_wps, ssid)
        AdviceKind.CONGESTED_BAND -> androidx.compose.ui.res.stringResource(
            R.string.advice_congested_band,
            param(ScoringKeys.BAND),
            param(ScoringKeys.CHANNEL),
            param(ScoringKeys.LOAD),
        )

        AdviceKind.CO_CHANNEL_CONFLICT -> androidx.compose.ui.res.stringResource(R.string.advice_co_channel, ssid)
        AdviceKind.NO_CLEAR_CHANNEL -> androidx.compose.ui.res.stringResource(R.string.advice_no_clear_channel, param(ScoringKeys.BAND))
        AdviceKind.DFS_ONLY_CANDIDATES -> androidx.compose.ui.res.stringResource(
            R.string.advice_dfs_only,
            param(ScoringKeys.BAND),
            param(ScoringKeys.CHANNEL),
        )

        AdviceKind.BAND_40MHZ_IN_2G -> androidx.compose.ui.res.stringResource(
            R.string.advice_40mhz_2g,
            ssid,
            param(ScoringKeys.WIDTH),
        )

        AdviceKind.WIDE_CHANNEL_IN_CONGESTION -> androidx.compose.ui.res.stringResource(
            R.string.advice_wide_channel,
            param(ScoringKeys.BAND),
            param(ScoringKeys.COUNT),
        )

        AdviceKind.DUPLICATE_SSID_CONFLICT -> androidx.compose.ui.res.stringResource(
            R.string.advice_duplicate_ssid,
            ssid,
            param(ScoringKeys.SECURITY),
        )

        AdviceKind.ROAMING_WITHOUT_FAST_BSS -> androidx.compose.ui.res.stringResource(R.string.advice_no_fast_bss, ssid)
        AdviceKind.CHANNEL_SPREAD_SUGGESTION -> androidx.compose.ui.res.stringResource(
            R.string.advice_spread_channels,
            ssid,
            param(ScoringKeys.CHANNEL),
        )

        AdviceKind.HIDDEN_NETWORKS -> androidx.compose.ui.res.stringResource(R.string.advice_hidden, param(ScoringKeys.COUNT))
        AdviceKind.LEGACY_DEVICE_PRESENT -> androidx.compose.ui.res.stringResource(R.string.advice_legacy, ssid)
        AdviceKind.CURRENT_NOT_VISIBLE -> androidx.compose.ui.res.stringResource(R.string.advice_current_invisible)
        AdviceKind.CURRENT_WEAK_SIGNAL -> androidx.compose.ui.res.stringResource(
            R.string.advice_current_weak,
            ssid,
            param(ScoringKeys.RSSI),
        )

        AdviceKind.CURRENT_NOISY -> androidx.compose.ui.res.stringResource(R.string.advice_current_noisy, ssid)
        AdviceKind.CURRENT_LEGACY_STANDARD -> androidx.compose.ui.res.stringResource(
            R.string.advice_current_legacy,
            ssid,
            param(ScoringKeys.STANDARD),
        )

        AdviceKind.CURRENT_OPEN -> androidx.compose.ui.res.stringResource(R.string.advice_current_open, ssid)
        AdviceKind.PERMISSIONS_INCOMPLETE -> androidx.compose.ui.res.stringResource(R.string.advice_permissions)
        AdviceKind.LOCATION_SERVICE_OFF -> androidx.compose.ui.res.stringResource(R.string.advice_location_off)
        AdviceKind.WIFI_OFF -> androidx.compose.ui.res.stringResource(R.string.advice_wifi_off)
        AdviceKind.THROTTLED -> androidx.compose.ui.res.stringResource(R.string.advice_throttled)
        AdviceKind.HISTORY_TOO_SHORT -> androidx.compose.ui.res.stringResource(R.string.advice_history_short)
        AdviceKind.ALL_GOOD -> androidx.compose.ui.res.stringResource(R.string.advice_all_good)
    }
}

/** Mirrors the parameter-key constants of the scoring engine for the string templates. */
object ScoringKeys {
    const val SSID = "ssid"
    const val BSSID = "bssid"
    const val BAND = "band"
    const val CHANNEL = "channel"
    const val COUNT = "count"
    const val LOAD = "load"
    const val RSSI = "rssi"
    const val WIDTH = "width"
    const val SECURITY = "security"
    const val STANDARD = "standard"
}

/** Localized yes / no, or "N/A" when the platform does not say. */
@Composable
fun yesNoText(value: Boolean?): String = stringResource(
    when (value) {
        null -> R.string.value_na
        true -> R.string.state_yes
        false -> R.string.state_no
    },
)

/** Secondary explanatory text. */
@Composable
fun HintText(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun wifiStateText(state: WifiState?): String? = state?.let {
    stringResource(
        when (it) {
            WifiState.DISABLED -> R.string.wifi_state_disabled
            WifiState.DISABLING -> R.string.wifi_state_disabling
            WifiState.ENABLED -> R.string.wifi_state_enabled
            WifiState.ENABLING -> R.string.wifi_state_enabling
            WifiState.UNKNOWN -> R.string.wifi_state_unknown
        },
    )
}
