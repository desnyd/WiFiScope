@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.wifiscope.app.ui.ap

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wifiscope.app.R
import com.wifiscope.app.core.DistanceEstimator
import com.wifiscope.app.data.Exporter
import com.wifiscope.app.data.Settings
import com.wifiscope.app.data.WifiRepository
import com.wifiscope.app.data.model.AccessPoint
import com.wifiscope.app.data.model.ApScore
import com.wifiscope.app.data.model.Band
import com.wifiscope.app.data.model.ConnectionInfo
import com.wifiscope.app.data.model.ScanPhase
import com.wifiscope.app.data.model.SortKey
import com.wifiscope.app.ui.ApFiltering
import com.wifiscope.app.ui.ScanBlockedBanner
import com.wifiscope.app.ui.UiState
import com.wifiscope.app.ui.components.BandChip
import com.wifiscope.app.ui.components.ChannelChip
import com.wifiscope.app.ui.components.CopyIconButton
import com.wifiscope.app.ui.components.EmptyState
import com.wifiscope.app.ui.components.GradeChip
import com.wifiscope.app.ui.components.InfoRow
import com.wifiscope.app.ui.components.LabelChip
import com.wifiscope.app.ui.components.LabeledSwitch
import com.wifiscope.app.ui.components.NoticeCard
import com.wifiscope.app.ui.components.SearchField
import com.wifiscope.app.ui.components.SectionCard
import com.wifiscope.app.ui.components.SignalBars
import com.wifiscope.app.ui.components.SignalText
import com.wifiscope.app.ui.components.SliderRow
import com.wifiscope.app.ui.components.Tone
import com.wifiscope.app.ui.components.bandLabel
import com.wifiscope.app.ui.components.securityKindLabel
import com.wifiscope.app.ui.components.sortKeyLabel
import com.wifiscope.app.ui.components.toTone
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * The "Access points" tab: filters, sorting, band summary chips and the per-BSSID result list.
 * The outer scaffold (top bar, bottom navigation) is provided by `WiFiScopeRoot`.
 */
@Composable
fun ApListScreen(
    state: UiState,
    onSelectAp: (AccessPoint) -> Unit,
    onScan: () -> Unit,
    onUpdateSettings: ((Settings) -> Settings) -> Unit,
    onOpenPermissions: () -> Unit,
) {
    val context = LocalContext.current
    val settings = state.settings
    var sortMenuOpen by remember { mutableStateOf(false) }
    var filterSheetOpen by remember { mutableStateOf(false) }
    // The text field needs synchronous state: echoing it through the settings flow breaks IME composition.
    var query by remember { mutableStateOf(settings.query) }

    val distances = remember(state.accessPoints, state.settings) {
        Exporter.distances(state.accessPoints, state.settings.distanceParams())
    }
    val rows = remember(state.accessPoints, state.settings) {
        ApFiltering.apply(state.accessPoints, state.settings.filterState(), distances, state.report.scores)
    }
    val summaries = remember(state.accessPoints) { ApFiltering.bandSummary(state.accessPoints) }
    val clearFilters: () -> Unit = {
        query = ""
        onUpdateSettings {
            it.copy(query = "", bands = Settings().bands, minRssi = -100, kinds = emptySet(), hideHidden = false, onlyStrongestPerSsid = false)
        }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        if (state.scanning) LinearProgressIndicator(Modifier.fillMaxWidth().height(3.dp))
        if (state.scanBlocked) {
            ScanBlockedBanner(
                state = state,
                onGrant = onOpenPermissions,
                onOpenWifi = { runCatching { context.startActivity(WifiRepository.wifiSettingsIntent()) } },
                modifier = Modifier.padding(top = 6.dp),
            )
        }

        // The local flag keeps the indicator visible long enough to animate out when a scan
        // returns immediately (throttled or blocked).
        var pulled by remember { mutableStateOf(false) }
        LaunchedEffect(pulled) {
            if (pulled) {
                delay(600)
                pulled = false
            }
        }
        PullToRefreshBox(
            isRefreshing = pulled || state.scanning,
            onRefresh = {
                pulled = true
                onScan()
            },
            modifier = Modifier.fillMaxWidth().weight(1f),
        ) {
            // Everything scrolls together: with a fixed header the list has no height in landscape.
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                item(key = "connection") { ConnectionCard(state.connection) }
                item(key = "search") {
                    SearchField(
                        value = query,
                        onValueChange = { text ->
                            query = text
                            onUpdateSettings { it.copy(query = text) }
                        },
                        placeholder = stringResource(R.string.search_aps),
                        leadingIcon = Icons.Filled.Search,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                item(key = "filters") {
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Band.SCAN_ORDER.forEach { band ->
                                FilterChip(
                                    selected = band.key in settings.bands,
                                    onClick = { onUpdateSettings { toggleBandSetting(it, band.key) } },
                                    label = { Text(bandLabel(band)) },
                                )
                            }
                        }
                        Box {
                            IconButton(onClick = { sortMenuOpen = true }) {
                                Icon(Icons.Filled.Sort, stringResource(R.string.action_sort))
                            }
                            DropdownMenu(expanded = sortMenuOpen, onDismissRequest = { sortMenuOpen = false }) {
                                SortKey.entries.forEach { key ->
                                    DropdownMenuItem(
                                        text = { Text(sortKeyLabel(key)) },
                                        onClick = {
                                            onUpdateSettings { it.copy(sortKey = key.name) }
                                            sortMenuOpen = false
                                        },
                                        trailingIcon = if (settings.sortKey == key.name) {
                                            { Icon(Icons.Filled.Check, null) }
                                        } else null,
                                    )
                                }
                            }
                        }
                        IconButton(onClick = { onUpdateSettings { it.copy(sortAscending = !it.sortAscending) } }) {
                            val ascending = settings.sortAscending
                            Icon(Icons.Filled.SwapVert, stringResource(if (ascending) R.string.sort_ascending else R.string.sort_descending))
                        }
                        IconButton(onClick = { filterSheetOpen = true }) {
                            Icon(Icons.Filled.FilterList, stringResource(R.string.action_filter))
                        }
                    }
                }
                if (summaries.isNotEmpty()) {
                    item(key = "summary") {
                        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            summaries.forEach { summary -> LabelChip(text = "${bandLabel(summary.band)} ${summary.count}") }
                        }
                    }
                }
                if (rows.isEmpty()) {
                    item(key = "empty") {
                        val hasResults = state.hasResults
                        EmptyState(
                            title = stringResource(if (hasResults) R.string.ap_empty_filter_title else R.string.ap_empty_scan_title),
                            message = stringResource(if (hasResults) R.string.ap_empty_filter_message else R.string.ap_empty_scan_message),
                            modifier = Modifier.fillMaxWidth(),
                            icon = if (hasResults) Icons.Filled.FilterList else Icons.Filled.Router,
                            actionLabel = stringResource(if (hasResults) R.string.filter_clear else R.string.action_scan_now),
                            onAction = if (hasResults) clearFilters else onScan,
                        )
                    }
                }
                items(rows, key = { "${it.bssid}@${it.frequencyMHz}" }) { ap ->
                    ApRow(
                        accessPoint = ap,
                        settings = settings,
                        distance = distances[ap.bssid],
                        score = state.report.scores[ap.bssid],
                        onClick = { onSelectAp(ap) },
                    )
                }
            }
        }

        if (state.phase == ScanPhase.THROTTLED) {
            val until = state.throttledUntilEpochMs ?: 0L
            var now by remember(until) { mutableStateOf(System.currentTimeMillis()) }
            LaunchedEffect(until) {
                while (now < until) {
                    delay(1_000)
                    now = System.currentTimeMillis()
                }
            }
            val retrySeconds = ((until - now + 999L) / 1000L).coerceAtLeast(0L)
            NoticeCard(stringResource(R.string.ap_throttled_notice, retrySeconds), Tone.WARNING, Modifier.padding(bottom = 6.dp))
        }
    }

    if (filterSheetOpen) FilterSheet(state, onUpdateSettings, clearFilters) { filterSheetOpen = false }
}

/** Toggles membership of [key] in a set of string keys. */
private fun toggleIn(set: Set<String>, key: String): Set<String> = if (key in set) set - key else set + key

/** Band filter toggle; at least one band must stay selected. */
private fun toggleBandSetting(settings: Settings, key: String): Settings {
    val next = toggleIn(settings.bands, key)
    return if (next.isEmpty()) settings else settings.copy(bands = next)
}

/** Card with the current Wi-Fi connection, or a hint when nothing is connected. */
@Composable
private fun ConnectionCard(connection: ConnectionInfo) {
    if (!connection.connected) {
        NoticeCard(stringResource(R.string.ap_not_connected), Tone.INFO, Modifier.padding(top = 8.dp))
        return
    }
    val channelValue = connection.channel?.let { ch ->
        val freq = connection.frequencyMHz?.let { "$it MHz" } ?: "-"
        "CH $ch · $freq · ${bandLabel(connection.band)}"
    }
    SectionCard(
        title = stringResource(R.string.ap_connected_title),
        subtitle = connection.generation ?: connection.standard,
        modifier = Modifier.padding(top = 8.dp),
    ) {
        InfoRow(stringResource(R.string.label_ssid), connection.ssid ?: stringResource(R.string.unknown_ssid), emphasize = true)
        connection.bssid?.let { bssid ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { InfoRow(stringResource(R.string.label_bssid), bssid, mono = true) }
                CopyIconButton(bssid)
            }
        }
        InfoRow(stringResource(R.string.label_rssi), connection.rssi?.let { "$it dBm" })
        InfoRow(stringResource(R.string.label_channel), channelValue)
        InfoRow(stringResource(R.string.label_link_speed), linkSpeedText(connection))
        InfoRow(stringResource(R.string.label_ip_address), connection.ipAddress)
    }
}

private fun linkSpeedText(connection: ConnectionInfo): String? {
    val rx = connection.rxLinkSpeedMbps ?: return null
    val tx = connection.txLinkSpeedMbps
    return if (tx != null && tx != rx) "RX $rx / TX $tx Mbps" else "$rx Mbps"
}

/** Bottom sheet with the remaining filters (RSSI floor, hidden networks, security kinds). */
@Composable
private fun FilterSheet(
    state: UiState,
    onUpdateSettings: ((Settings) -> Settings) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    val settings = state.settings
    val kinds = remember(state.accessPoints) { ApFiltering.availableKinds(state.accessPoints) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Text(stringResource(R.string.filter_title), style = MaterialTheme.typography.titleMedium)

            SliderRow(
                title = stringResource(R.string.filter_min_rssi),
                value = settings.minRssi.toFloat(),
                onValueChange = { v -> onUpdateSettings { it.copy(minRssi = v.roundToInt()) } },
                valueRange = -100f..-40f,
                valueLabel = "${settings.minRssi} dBm",
                steps = 59,
            )

            LabeledSwitch(
                title = stringResource(R.string.filter_hide_hidden),
                checked = settings.hideHidden,
                onCheckedChange = { on -> onUpdateSettings { it.copy(hideHidden = on) } },
            )
            LabeledSwitch(
                title = stringResource(R.string.filter_strongest_only),
                checked = settings.onlyStrongestPerSsid,
                onCheckedChange = { on -> onUpdateSettings { it.copy(onlyStrongestPerSsid = on) } },
            )
            LabeledSwitch(
                title = stringResource(R.string.filter_smoothing),
                checked = settings.smoothing,
                onCheckedChange = { on -> onUpdateSettings { it.copy(smoothing = on) } },
            )

            if (kinds.isNotEmpty()) {
                Text(stringResource(R.string.filter_security_kinds), style = MaterialTheme.typography.bodyMedium)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    kinds.forEach { kind ->
                        FilterChip(
                            selected = kind.name in settings.kinds,
                            onClick = { onUpdateSettings { s -> s.copy(kinds = toggleIn(s.kinds, kind.name)) } },
                            label = { Text(securityKindLabel(kind)) },
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onClear) { Text(stringResource(R.string.filter_clear)) }
            }
        }
    }
}

/** One scan result row; tapping opens the detail sheet, the copy button copies the BSSID. */
@Composable
private fun ApRow(
    accessPoint: AccessPoint,
    settings: Settings,
    distance: Double?,
    score: ApScore?,
    onClick: () -> Unit,
) {
    val security = accessPoint.security
    val ssid = if (accessPoint.isHidden) stringResource(R.string.hidden_network) else accessPoint.ssid
    ElevatedCard(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (accessPoint.isCurrentNetwork) {
                    LabelChip(text = stringResource(R.string.badge_connected), tone = Tone.GOOD)
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    text = ssid,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                SignalBars(rssi = accessPoint.rssi)
                Spacer(Modifier.width(4.dp))
                SignalText(rssi = accessPoint.rssi)
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ChannelChip(accessPoint.channelDisplay, accessPoint.width.mhz, accessPoint.isDfs)
                BandChip(accessPoint.band)
                if (settings.showVendor) accessPoint.vendor?.let { LabelChip(text = it) }
                val distanceText = if (settings.showDistance) DistanceEstimator.format(distance) else ""
                if (distanceText.isNotEmpty()) LabelChip(text = distanceText)
                if (!settings.showBssid) CopyIconButton(accessPoint.bssid)
            }

            if (!settings.compactList) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LabelChip(securityKindLabel(security.kind), tone = security.kind.toTone())
                    if (security.isWps) LabelChip("WPS", tone = Tone.WARNING)
                    if (accessPoint.isHidden) LabelChip(stringResource(R.string.badge_hidden), tone = Tone.INFO)
                    val standardText = accessPoint.standard.generation.ifEmpty { accessPoint.standard.label }
                    if (standardText.isNotEmpty()) LabelChip(text = standardText)
                    if (score != null) {
                        GradeChip(score.grade)
                        Text(
                            "${score.total}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            if (settings.showBssid) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = accessPoint.bssid,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    CopyIconButton(accessPoint.bssid)
                }
            }
        }
    }
}
