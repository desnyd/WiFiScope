@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.wifiscope.app.ui.connection

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wifiscope.app.R
import com.wifiscope.app.core.SignalStrength
import com.wifiscope.app.core.WifiChannels
import com.wifiscope.app.data.WifiRepository
import com.wifiscope.app.data.model.ConnectionInfo
import com.wifiscope.app.data.model.SecurityKind
import com.wifiscope.app.ui.UiState
import com.wifiscope.app.ui.components.BandChip
import com.wifiscope.app.ui.components.CopyIconButton
import com.wifiscope.app.ui.components.HintText
import com.wifiscope.app.ui.components.InfoRow
import com.wifiscope.app.ui.components.wifiStateText
import com.wifiscope.app.ui.components.yesNoText
import com.wifiscope.app.ui.components.LabelChip
import com.wifiscope.app.ui.components.NoticeCard
import com.wifiscope.app.ui.components.SectionCard
import com.wifiscope.app.ui.components.SecurityIcon
import com.wifiscope.app.ui.components.SignalCell
import com.wifiscope.app.ui.components.Tone
import com.wifiscope.app.ui.components.bandLabel
import com.wifiscope.app.ui.components.securityKindLabel
import com.wifiscope.app.ui.theme.signalColorFor
import java.util.Locale

/**
 * Everything known about the live Wi-Fi association, grouped the way a field engineer reads it:
 * radio first, then IP configuration, security, device capabilities and feature flags.
 *
 * Every field is optional because the platform hides most of it behind API levels and permissions;
 * unknown values render as an em dash instead of a guess.
 */
@Composable
fun ConnectionSheet(state: UiState, onDismiss: () -> Unit) {
    val connection = state.connection
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .padding(bottom = 24.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SheetHeader(connection)
            if (!connection.connected) {
                NoticeCard(text = stringResource(R.string.notice_not_connected), tone = Tone.WARNING)
            }
            BasicInfoSection(connection)
            NetworkSection(connection)
            SecuritySection(connection)
            CapabilitySection(state.capabilities)
            FeatureSection(connection)
            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.action_close))
            }
        }
    }
}

// region sections

@Composable
private fun SheetHeader(connection: ConnectionInfo) {
    val kind = connection.security?.kind ?: SecurityKind.UNKNOWN
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = connection.ssid ?: stringResource(R.string.unknown_ssid),
                style = MaterialTheme.typography.titleLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            LabelChip(
                text = stringResource(if (connection.connected) R.string.badge_connected else R.string.badge_disconnected),
                tone = if (connection.connected) Tone.GOOD else Tone.WARNING,
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            BandChip(connection.band)
            SecurityIcon(kind)
            LabelChip(securityKindLabel(kind))
        }
    }
}

@Composable
private fun BasicInfoSection(connection: ConnectionInfo) {
    val bssid = connection.bssid
    val channel = connection.channel
    val rssi = connection.rssi
    SectionCard(title = stringResource(R.string.section_connection_basic)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            InfoRow(stringResource(R.string.label_bssid), bssid, modifier = Modifier.weight(1f), mono = true)
            if (!bssid.isNullOrBlank()) CopyIconButton(bssid)
        }
        InfoRow(stringResource(R.string.label_band), bandLabel(connection.band))
        Row(verticalAlignment = Alignment.CenterVertically) {
            InfoRow(stringResource(R.string.label_channel), channel?.toString(), modifier = Modifier.weight(1f))
            if (channel != null && WifiChannels.isDfsChannel(channel, connection.band)) {
                Spacer(Modifier.width(6.dp))
                LabelChip(stringResource(R.string.badge_dfs), tone = Tone.WARNING)
            }
        }
        InfoRow(stringResource(R.string.label_frequency), connection.frequencyMHz?.let { "$it MHz" })
        InfoRow(stringResource(R.string.label_channel_width), connection.width?.let { "${it.mhz} MHz" })
        InfoRow(stringResource(R.string.label_standard), connection.standard)
        InfoRow(stringResource(R.string.label_generation), connection.generation)
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
            Text(
                text = stringResource(R.string.label_rssi),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(0.42f),
            )
            if (rssi == null) {
                Text(
                    text = "—",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(0.58f),
                    textAlign = TextAlign.End,
                )
            } else {
                Row(
                    modifier = Modifier.weight(0.58f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.End,
                ) {
                    SignalCell(rssi = rssi)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "${SignalStrength.percent(rssi)}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = signalColorFor(rssi),
                    )
                }
            }
        }
        InfoRow(stringResource(R.string.label_link_speed), linkSpeedText(connection.rxLinkSpeedMbps, connection.txLinkSpeedMbps))
        InfoRow(
            stringResource(R.string.label_max_link_speed),
            linkSpeedText(connection.maxSupportedRxLinkSpeedMbps, connection.maxSupportedTxLinkSpeedMbps),
        )
        InfoRow(stringResource(R.string.label_network_id), connection.networkId?.toString())
        InfoRow(stringResource(R.string.label_country_code), connection.driverCountryCode ?: stringResource(R.string.value_no_public_api))
    }
}

@Composable
private fun NetworkSection(connection: ConnectionInfo) {
    val gateway = connection.gateway
    SectionCard(title = stringResource(R.string.section_network_config)) {
        InfoRow(
            label = stringResource(R.string.label_ip_address),
            value = connection.ipAddress?.let { address ->
                connection.prefixLength?.let { prefix -> "$address/$prefix" } ?: address
            },
            mono = true,
        )
        InfoRow(stringResource(R.string.label_netmask), connection.netmask, mono = true)
        Row(verticalAlignment = Alignment.CenterVertically) {
            InfoRow(stringResource(R.string.label_gateway), gateway, modifier = Modifier.weight(1f), mono = true)
            if (!gateway.isNullOrBlank()) CopyIconButton(gateway)
        }
        MultiLineRow(stringResource(R.string.label_dns_servers), connection.dnsServers)
        MultiLineRow(stringResource(R.string.label_ipv6_addresses), connection.ipv6Addresses)
        InfoRow(stringResource(R.string.label_dhcp_server), connection.dhcpServer, mono = true)
        InfoRow(
            stringResource(R.string.label_lease),
            connection.leaseDurationSeconds?.let { stringResource(R.string.duration_seconds, it) },
        )
        InfoRow(stringResource(R.string.label_metered), yesNoText(connection.meteredHint))
        InfoRow(stringResource(R.string.label_downstream), mbpsText(connection.downstreamBandwidthKbps))
        InfoRow(stringResource(R.string.label_upstream), mbpsText(connection.upStreamBandwidthKbps))
    }
}

@Composable
private fun SecuritySection(connection: ConnectionInfo) {
    val kind = connection.security?.kind ?: SecurityKind.UNKNOWN
    val mac = connection.macAddress
    SectionCard(title = stringResource(R.string.section_security)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SecurityIcon(kind)
            Spacer(Modifier.width(8.dp))
            Text(text = securityKindLabel(kind), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            LabelChip(stringResource(if (kind == SecurityKind.UNKNOWN) R.string.badge_security_unknown else R.string.badge_security_known))
        }
        InfoRow(stringResource(R.string.label_local_mac), mac ?: stringResource(R.string.value_masked_mac), mono = true)
        if (connection.apMacRandomized == true || mac == null) {
            Spacer(Modifier.height(4.dp))
            LabelChip(stringResource(R.string.badge_randomized_mac), tone = Tone.INFO)
            Spacer(Modifier.height(4.dp))
            HintText(stringResource(R.string.hint_randomized_mac))
        }
    }
}

@Composable
private fun CapabilitySection(caps: WifiRepository.DeviceCapabilities?) {
    val context = LocalContext.current
    SectionCard(title = stringResource(R.string.section_device_capabilities)) {
        InfoRow(stringResource(R.string.cap_has_wifi), yesNoText(caps?.hasWifi))
        InfoRow(stringResource(R.string.cap_wifi_state), wifiStateText(caps?.wifiState))
        InfoRow(stringResource(R.string.cap_5ghz), yesNoText(caps?.is5GHzSupported))
        InfoRow(stringResource(R.string.cap_6ghz), yesNoText(caps?.is6GHzSupported))
        InfoRow(stringResource(R.string.cap_scan_always_available), yesNoText(caps?.scanAlwaysAvailable))
        InfoRow(stringResource(R.string.cap_scan_throttle), yesNoText(caps?.scanThrottleEnabled))
        InfoRow(stringResource(R.string.cap_scan_throttle_api), yesNoText(caps?.scanThrottleApiSupported))
        if (caps == null) {
            HintText(stringResource(R.string.hint_capabilities_unknown))
        }
        if (caps?.scanThrottleEnabled == true) {
            Spacer(Modifier.height(6.dp))
            NoticeCard(
                text = stringResource(R.string.hint_disable_throttle),
                tone = Tone.WARNING,
                actionLabel = stringResource(R.string.action_open_developer_settings),
                onAction = { runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) } },
            )
        }
    }
}

@Composable
private fun FeatureSection(connection: ConnectionInfo) {
    SectionCard(title = stringResource(R.string.section_wifi_features)) {
        Text(stringResource(R.string.label_supported_bands), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(4.dp))
        if (connection.supportedBands.isEmpty()) {
            Text(text = "—", style = MaterialTheme.typography.bodySmall)
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                connection.supportedBands.forEach { band -> BandChip(band) }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.label_feature_flags), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(4.dp))
        if (connection.featureFlags.isEmpty()) {
            Text(text = "—", style = MaterialTheme.typography.bodySmall)
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                connection.featureFlags.forEach { flag -> LabelChip(flag) }
            }
        }
    }
}

// endregion

// region helpers

@Composable
private fun MultiLineRow(label: String, values: List<String>) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(2.dp))
        if (values.isEmpty()) {
            Text(text = "—", style = MaterialTheme.typography.bodySmall)
        } else {
            values.forEach { value ->
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                )
            }
        }
    }
}

private fun linkSpeedText(rx: Int?, tx: Int?): String? = when {
    rx != null && tx != null -> "↓ $rx Mbps ↑ $tx Mbps"
    rx != null -> "↓ $rx Mbps"
    tx != null -> "↑ $tx Mbps"
    else -> null
}

private fun mbpsText(kbps: Int?): String? = kbps?.let { String.format(Locale.US, "%.1f Mbps", it / 1000.0) }
