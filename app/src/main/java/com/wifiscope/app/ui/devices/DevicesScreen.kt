@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.wifiscope.app.ui.devices

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.DevicesOther
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Laptop
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.TabletAndroid
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.VideogameAsset
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wifiscope.app.R
import com.wifiscope.app.core.OuiRepository
import com.wifiscope.app.data.DeviceRepository
import com.wifiscope.app.data.NetworkContext
import com.wifiscope.app.data.PortList
import com.wifiscope.app.data.UiText
import com.wifiscope.app.data.Settings
import com.wifiscope.app.data.model.DeviceCategory
import com.wifiscope.app.data.model.DeviceScanProgress
import com.wifiscope.app.data.model.DiscoveredDevice
import com.wifiscope.app.ui.UiState
import com.wifiscope.app.ui.components.CopyIconButton
import com.wifiscope.app.ui.components.EmptyState
import com.wifiscope.app.ui.components.InfoRow
import com.wifiscope.app.ui.components.LabelChip
import com.wifiscope.app.ui.components.LabeledSwitch
import com.wifiscope.app.ui.components.NoticeCard
import com.wifiscope.app.ui.components.ProgressBar
import com.wifiscope.app.ui.components.SectionCard
import com.wifiscope.app.ui.components.SliderRow
import com.wifiscope.app.ui.components.Tone
import com.wifiscope.app.ui.components.deviceCategoryLabel
import kotlin.math.roundToInt

/**
 * LAN devices tab: the subnet the sweep runs on, sweep controls, one card per discovered host
 * with an editable friendly name, and the discovery settings.
 */
@Composable
fun DevicesScreen(
    state: UiState,
    onScan: () -> Unit,
    onCancel: () -> Unit,
    onExport: (Boolean) -> Unit,
    onRename: (String, String) -> Unit,
    onUpdateSettings: ((Settings) -> Settings) -> Unit,
) {
    var renaming by remember { mutableStateOf<DiscoveredDevice?>(null) }
    var toolRequest by remember { mutableStateOf<ToolRequest?>(null) }
    val progress = state.deviceProgress
    val running = progress?.running == true
    val cidr = state.networkContext?.hostRange?.cidr ?: "—"

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 12.dp, top = 12.dp, end = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                LanStatusCard(state.networkContext, cidr, running, progress, state.devices.size, onScan, onCancel, onExport)
            }
            item {
                OutlinedButton(
                    onClick = { toolRequest = ToolRequest(NetworkTool.PING) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.tools_title))
                }
            }
            if (state.deviceWarnings.isNotEmpty()) {
                item { WarningsCard(state.deviceWarnings) }
            }
            if (state.permissions.hasLocalNetwork == false) {
                item { NoticeCard(text = stringResource(R.string.notice_local_network_permission), tone = Tone.WARNING) }
            }
            if (state.devices.isEmpty()) {
                item {
                    if (running) {
                        SweepingCard(cidr, progress)
                    } else {
                        EmptyState(
                            title = stringResource(R.string.empty_devices_title),
                            message = stringResource(R.string.empty_devices_message),
                            icon = Icons.Filled.Devices,
                            actionLabel = stringResource(R.string.action_start_scan),
                            onAction = onScan,
                        )
                    }
                }
            }
            items(state.devices, key = { it.ipAddress }) { device ->
                DeviceCard(
                    device = device,
                    onRename = { renaming = device },
                    onPing = { toolRequest = ToolRequest(NetworkTool.PING, host = device.ipAddress) },
                    onWake = {
                        toolRequest = ToolRequest(NetworkTool.WAKE_ON_LAN, mac = device.macAddress.orEmpty())
                    },
                )
            }
            item { DeviceSettingsCard(state.settings, onUpdateSettings) }
        }

        toolRequest?.let { request ->
            ToolsSheet(request, state.networkContext, onDismiss = { toolRequest = null })
        }

        renaming?.let { device ->
            RenameDialog(
                device = device,
                onDismiss = { renaming = null },
                onConfirm = { name ->
                    onRename(device.macAddress ?: device.ipAddress, name)
                    renaming = null
                },
            )
        }
    }
}

@Composable
private fun LanStatusCard(
    context: NetworkContext?,
    cidr: String,
    running: Boolean,
    progress: DeviceScanProgress?,
    deviceCount: Int,
    onScan: () -> Unit,
    onCancel: () -> Unit,
    onExport: (Boolean) -> Unit,
) {
    val wifiValue = context?.let { stringResource(if (it.onWifi) R.string.value_yes else R.string.value_no) }
    val dnsCount = context?.dnsServers?.size?.takeIf { it > 0 }?.toString()
    SectionCard(
        title = stringResource(R.string.section_lan_status),
        subtitle = stringResource(R.string.section_lan_status_subtitle, cidr),
    ) {
        InfoRow(stringResource(R.string.field_local_ip), context?.localIp, mono = true)
        InfoRow(stringResource(R.string.field_gateway), context?.gateway, mono = true)
        InfoRow(stringResource(R.string.field_dns_servers), dnsCount)
        InfoRow(stringResource(R.string.field_subnet), cidr)
        InfoRow(stringResource(R.string.field_on_wifi), wifiValue)
        InfoRow(stringResource(R.string.field_devices_found), deviceCount.toString())
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton(onClick = onScan, enabled = !running) {
                Icon(Icons.Filled.PlayArrow, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(if (running) R.string.action_scan_running else R.string.action_scan_devices))
            }
            if (running) {
                OutlinedButton(onClick = onCancel) {
                    Icon(Icons.Filled.Stop, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_cancel_scan))
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { onExport(false) }, enabled = deviceCount > 0) {
                Text(stringResource(R.string.export_csv))
            }
            OutlinedButton(onClick = { onExport(true) }, enabled = deviceCount > 0) {
                Text(stringResource(R.string.export_json))
            }
        }
        if (progress != null && progress.running) {
            Spacer(Modifier.height(8.dp))
            ProgressBar(fraction = progress.fraction, label = progress.message?.let { resolve(it) })
        }
    }
}

@Composable
private fun WarningsCard(warnings: List<UiText>) {
    val texts = warnings.map { resolve(it) }
    NoticeCard(text = texts.joinToString(" · "), tone = Tone.INFO)
}

@Composable
private fun SweepingCard(cidr: String, progress: DeviceScanProgress?) {
    SectionCard(title = stringResource(R.string.section_sweeping)) {
        Text(stringResource(R.string.devices_scanning_subnet, cidr), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(6.dp))
        ProgressBar(
            progress?.fraction ?: 0f,
            label = progress?.message?.let { resolve(it) } ?: stringResource(R.string.devices_scanning_default),
        )
    }
}

@Composable
private fun DeviceCard(device: DiscoveredDevice, onRename: () -> Unit, onPing: () -> Unit, onWake: () -> Unit) {
    val mac = device.macAddress
    val vendor = device.vendor
    val banner = device.banner
    val ports = device.openPorts
    val mono = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = categoryIcon(device.category),
                    contentDescription = deviceCategoryLabel(device.category),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = device.label,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (device.isGateway) {
                    Spacer(Modifier.width(6.dp))
                    LabelChip(text = stringResource(R.string.badge_gateway), tone = Tone.WARNING)
                }
                if (device.isLocalDevice) {
                    Spacer(Modifier.width(6.dp))
                    LabelChip(text = stringResource(R.string.badge_local), tone = Tone.INFO)
                }
                if (!device.reachable) {
                    Spacer(Modifier.width(6.dp))
                    LabelChip(text = stringResource(R.string.badge_offline), tone = Tone.NEUTRAL)
                }
                IconButton(onClick = onRename, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Filled.Edit, stringResource(R.string.action_rename), Modifier.size(16.dp))
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                FieldCaption(stringResource(R.string.field_ip))
                Spacer(Modifier.width(6.dp))
                Text(device.ipAddress, style = mono, color = MaterialTheme.colorScheme.onSurface)
                CopyIconButton(device.ipAddress)
            }
            if (mac != null) {
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FieldCaption(stringResource(R.string.field_mac))
                    Spacer(Modifier.width(6.dp))
                    Text(mac, style = mono, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    CopyIconButton(mac)
                    if (OuiRepository.isLocallyAdministered(mac)) {
                        Spacer(Modifier.width(6.dp))
                        LabelChip(text = stringResource(R.string.badge_randomized_mac), tone = Tone.INFO)
                    }
                }
            }
            if (!vendor.isNullOrBlank() || device.services.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (!vendor.isNullOrBlank()) LabelChip(vendor)
                    device.services.toList().sorted().take(4).forEach { service ->
                        LabelChip(serviceLabel(service), tone = Tone.INFO)
                    }
                }
            }
            if (ports.isNotEmpty()) {
                val shown = ports.take(12).joinToString(", ")
                InfoRow(
                    label = stringResource(R.string.field_open_ports),
                    value = if (ports.size > 12) "$shown +${ports.size - 12}" else shown,
                    mono = true,
                )
            }
            if (banner != null) {
                Text(
                    text = banner,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.field_sources, DeviceRepository.sourceSummary(device.sources)),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!device.isLocalDevice) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onPing) { Text(stringResource(R.string.tools_tab_ping)) }
                    TextButton(onClick = onWake) { Text(stringResource(R.string.tools_tab_wol)) }
                }
            }
        }
    }
}

@Composable
private fun FieldCaption(text: String) {
    Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun RenameDialog(device: DiscoveredDevice, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember(device.ipAddress) { mutableStateOf(device.hostNames.firstOrNull { it.isNotBlank() } ?: "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.dialog_rename_device)) },
        text = {
            Column {
                Text(
                    text = stringResource(R.string.dialog_rename_hint, device.ipAddress),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                TextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.field_device_name)) },
                )
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(name.trim()) }) { Text(stringResource(R.string.action_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun DeviceSettingsCard(settings: Settings, onUpdateSettings: ((Settings) -> Settings) -> Unit) {
    SectionCard(
        title = stringResource(R.string.section_device_settings),
        subtitle = stringResource(R.string.section_device_settings_subtitle),
    ) {
        SettingsSwitch(R.string.setting_device_sweep, R.string.setting_device_sweep_summary, settings.deviceSweep) { value ->
            onUpdateSettings { it.copy(deviceSweep = value) }
        }
        SettingsSwitch(R.string.setting_device_mdns, R.string.setting_device_mdns_summary, settings.deviceMdns) { value ->
            onUpdateSettings { it.copy(deviceMdns = value) }
        }
        SettingsSwitch(R.string.setting_device_ssdp, R.string.setting_device_ssdp_summary, settings.deviceSsdp) { value ->
            onUpdateSettings { it.copy(deviceSsdp = value) }
        }
        SettingsSwitch(
            R.string.setting_device_port_scan,
            R.string.setting_device_port_scan_summary,
            settings.devicePortScan,
        ) { value ->
            onUpdateSettings { it.copy(devicePortScan = value) }
        }
        PortEditor(settings.devicePorts) { value -> onUpdateSettings { it.copy(devicePorts = value) } }
        SliderRow(
            title = stringResource(R.string.setting_probe_timeout),
            value = settings.deviceProbeTimeoutMs.toFloat(),
            onValueChange = { value -> onUpdateSettings { it.copy(deviceProbeTimeoutMs = value.roundToInt()) } },
            valueRange = 100f..1500f,
            valueLabel = "${settings.deviceProbeTimeoutMs} ms",
        )
        SliderRow(
            title = stringResource(R.string.setting_parallelism),
            value = settings.deviceParallelism.toFloat(),
            onValueChange = { value -> onUpdateSettings { it.copy(deviceParallelism = value.roundToInt()) } },
            valueRange = 4f..128f,
            valueLabel = settings.deviceParallelism.toString(),
        )
        Spacer(Modifier.height(6.dp))
        NoticeCard(text = stringResource(R.string.notice_arp_limitation), tone = Tone.WARNING)
    }
}

@Composable
private fun PortEditor(saved: String, onSave: (String) -> Unit) {
    var text by remember(saved) { mutableStateOf(saved) }
    val parsed = remember(text) { PortList.parse(text) }
    TextField(
        value = text,
        onValueChange = { text = it },
        label = { Text(stringResource(R.string.setting_device_ports)) },
        isError = !parsed.isValid,
        supportingText = {
            Text(
                when {
                    parsed.invalid.isNotEmpty() ->
                        stringResource(R.string.setting_device_ports_invalid, parsed.invalid.take(3).joinToString(", "))
                    parsed.tooMany -> stringResource(R.string.setting_device_ports_too_many, PortList.MAX_PORTS)
                    parsed.ports.isEmpty() -> stringResource(R.string.setting_device_ports_empty)
                    else -> stringResource(R.string.setting_device_ports_count, parsed.ports.size)
                },
            )
        },
        maxLines = 4,
        modifier = Modifier.fillMaxWidth(),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(
            onClick = {
                text = parsed.normalized()
                onSave(parsed.normalized())
            },
            enabled = parsed.isValid && text != saved,
        ) {
            Text(stringResource(R.string.action_save))
        }
        TextButton(
            onClick = {
                text = Settings.DEFAULT_PORTS
                onSave(Settings.DEFAULT_PORTS)
            },
            enabled = text != Settings.DEFAULT_PORTS,
        ) {
            Text(stringResource(R.string.action_reset))
        }
    }
}

@Composable
private fun SettingsSwitch(titleRes: Int, subtitleRes: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    LabeledSwitch(
        title = stringResource(titleRes),
        checked = checked,
        onCheckedChange = onChange,
        subtitle = stringResource(subtitleRes),
    )
}

private fun serviceLabel(service: String): String = service.removePrefix("_").substringBefore(".")

private fun categoryIcon(category: DeviceCategory): ImageVector = when (category) {
    DeviceCategory.GATEWAY -> Icons.Filled.Router
    DeviceCategory.PHONE -> Icons.Filled.Phone
    DeviceCategory.TABLET -> Icons.Filled.TabletAndroid
    DeviceCategory.LAPTOP -> Icons.Filled.Laptop
    DeviceCategory.DESKTOP -> Icons.Filled.DesktopWindows
    DeviceCategory.TV -> Icons.Filled.Tv
    DeviceCategory.CONSOLE -> Icons.Filled.VideogameAsset
    DeviceCategory.PRINTER -> Icons.Filled.Print
    DeviceCategory.CAMERA -> Icons.Filled.PhotoCamera
    DeviceCategory.SPEAKER -> Icons.Filled.VolumeUp
    DeviceCategory.STORAGE -> Icons.Filled.Storage
    DeviceCategory.SERVER -> Icons.Filled.Dns
    DeviceCategory.ACCESS_POINT -> Icons.Filled.WifiTethering
    DeviceCategory.IOT -> Icons.Filled.DevicesOther
    DeviceCategory.VEHICLE -> Icons.Filled.DirectionsCar
    DeviceCategory.UNKNOWN -> Icons.Filled.Devices
}
