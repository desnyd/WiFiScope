@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.wifiscope.app.ui.signal

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wifiscope.app.R
import com.wifiscope.app.core.SignalStrength
import com.wifiscope.app.data.Settings
import com.wifiscope.app.data.model.AccessPoint
import com.wifiscope.app.data.model.SignalSample
import com.wifiscope.app.ui.MAX_PLOTTED_SERIES
import com.wifiscope.app.ui.UiState
import com.wifiscope.app.ui.charts.LabeledSeries
import com.wifiscope.app.ui.charts.SignalTimeChart
import com.wifiscope.app.ui.components.ChoiceRow
import com.wifiscope.app.ui.components.EmptyState
import com.wifiscope.app.ui.components.LabelChip
import com.wifiscope.app.ui.components.LabeledSwitch
import com.wifiscope.app.ui.components.NoticeCard
import com.wifiscope.app.ui.components.SectionCard
import com.wifiscope.app.ui.components.SignalCell
import com.wifiscope.app.ui.components.SliderRow
import com.wifiscope.app.ui.components.Tone
import kotlin.math.roundToInt

/** Series colours; a BSSID always maps to the same entry so lines keep their colour across scans. */
private val SERIES_COLORS = listOf(
    Color(0xFF3D5AFE),
    Color(0xFF00BFA5),
    Color(0xFFFFB300),
    Color(0xFFFF6D00),
    Color(0xFF8E24AA),
    Color(0xFF00ACC1),
    Color(0xFF43A047),
    Color(0xFFD81B60),
    Color(0xFF3949AB),
    Color(0xFF7CB342),
)

/** Time-window options offered by the chart settings, in minutes. */
private val TIME_WINDOWS = listOf(1, 5, 10, 30, 60)

/** Candidate networks plotted / selectable. */
private const val MAX_SERIES = 30

/** Below this many samples the min/max/avg/jitter numbers would be meaningless. */
private const val MIN_SAMPLES_FOR_STATS = 2

/** Kept between the two range sliders so the chart always has a usable dBm span. */
private const val MIN_RSSI_GAP = 5

/**
 * Signal tab: RSSI over time for the selected BSSIDs, the series picker and the per-network
 * statistics of the current window.
 *
 * Selection lives in [UiState.selectedBssids]; when nothing is selected the connected network (or
 * the strongest one) is plotted without writing anything back to the settings.
 */
@Composable
fun SignalScreen(
    state: UiState,
    onToggleSeries: (String) -> Unit,
    onSelectOnly: (String) -> Unit,
    onClearSeries: () -> Unit,
    onSelectAp: (AccessPoint) -> Unit,
    onUpdateSettings: ((Settings) -> Settings) -> Unit,
) {
    val settings = state.settings
    val windowMillis = settings.timeWindowMinutes * 60_000L
    val connectedBssid = state.connectedBssid

    // Refreshed with every accepted scan so "the window" moves with the data, not with the clock.
    val nowMs = remember(state.lastScanEpochMs, state.report.epochMs) { System.currentTimeMillis() }

    val candidates = remember(state.accessPoints) {
        state.accessPoints.sortedByDescending { it.rssi }.take(MAX_SERIES)
    }
    val apByBssid = remember(state.accessPoints) { state.accessPoints.associateBy { it.bssid } }

    val fallbackBssid = connectedBssid?.takeIf { it in apByBssid } ?: candidates.firstOrNull()?.bssid
    val displayBssids = state.selectedBssids.toList()
        .ifEmpty { listOfNotNull(fallbackBssid) }
        .distinct()
        .take(MAX_PLOTTED_SERIES)
    val seriesAps = displayBssids.mapNotNull { apByBssid[it] }

    val series = seriesAps.map { ap ->
        LabeledSeries(
            key = ap.bssid,
            label = seriesLabel(ap),
            color = seriesColor(ap.bssid),
            samples = state.history[ap.bssid].orEmpty(),
            connected = ap.bssid == connectedBssid,
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (state.accessPoints.isEmpty()) {
            EmptyState(
                title = stringResource(R.string.signal_empty_title),
                message = stringResource(R.string.signal_empty_message),
                icon = Icons.Filled.ShowChart,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 32.dp),
            )
        } else {
            SectionCard(
                title = stringResource(R.string.signal_chart_title),
                subtitle = "${settings.graphMinRssi} … ${settings.graphMaxRssi} dBm",
            ) {
                SignalTimeChart(
                    series = series,
                    minRssi = settings.graphMinRssi,
                    maxRssi = settings.graphMaxRssi,
                    windowMillis = windowMillis,
                    showGrid = settings.showGrid,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(300.dp),
                )
            }

            SectionCard(
                title = stringResource(R.string.signal_series_title),
                subtitle = stringResource(R.string.signal_series_subtitle),
                action = {
                    Row {
                        TextButton(
                            onClick = { connectedBssid?.let { onSelectOnly(it) } },
                            enabled = connectedBssid != null,
                        ) {
                            Text(
                                text = stringResource(R.string.signal_only_connected),
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                        TextButton(
                            onClick = onClearSeries,
                            enabled = state.selectedBssids.isNotEmpty(),
                        ) {
                            Text(
                                text = stringResource(R.string.signal_clear_series),
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    candidates.forEach { ap ->
                        FilterChip(
                            selected = ap.bssid in state.selectedBssids,
                            onClick = { onToggleSeries(ap.bssid) },
                            enabled = ap.bssid in state.selectedBssids ||
                                state.selectedBssids.size < MAX_PLOTTED_SERIES,
                            leadingIcon = { SeriesDot(color = seriesColor(ap.bssid)) },
                            label = { Text("${seriesLabel(ap)} · ${ap.rssi} dBm") },
                        )
                    }
                }
                if (state.selectedBssids.isEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    NoticeCard(text = stringResource(R.string.signal_series_auto_hint), tone = Tone.INFO)
                }
            }

            SectionCard(
                title = stringResource(R.string.signal_stats_title),
                subtitle = stringResource(R.string.signal_stats_subtitle),
            ) {
                if (seriesAps.isEmpty()) {
                    Text(
                        text = stringResource(R.string.signal_series_none),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    seriesAps.forEachIndexed { index, ap ->
                        if (index > 0) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(1.dp)
                                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                            )
                        }
                        SeriesStatRow(
                            ap = ap,
                            samples = state.history[ap.bssid].orEmpty(),
                            windowMillis = windowMillis,
                            nowMs = nowMs,
                            connected = ap.bssid == connectedBssid,
                            onClick = { onSelectAp(ap) },
                        )
                    }
                }
            }

            SectionCard(title = stringResource(R.string.chart_settings_title)) {
                val minuteUnit = stringResource(R.string.unit_minutes)
                ChoiceRow(
                    title = stringResource(R.string.signal_time_window),
                    options = TIME_WINDOWS,
                    selected = settings.timeWindowMinutes,
                    labelFor = { "$it $minuteUnit" },
                    onSelect = { minutes ->
                        onUpdateSettings { current -> current.copy(timeWindowMinutes = minutes) }
                    },
                )
                LabeledSwitch(
                    title = stringResource(R.string.chart_show_grid),
                    checked = settings.showGrid,
                    onCheckedChange = { checked ->
                        onUpdateSettings { current -> current.copy(showGrid = checked) }
                    },
                )
                SliderRow(
                    title = stringResource(R.string.chart_min_rssi),
                    value = settings.graphMinRssi.toFloat(),
                    onValueChange = { value ->
                        onUpdateSettings { current ->
                            current.copy(
                                graphMinRssi = value.roundToInt().coerceAtMost(current.graphMaxRssi - MIN_RSSI_GAP),
                            )
                        }
                    },
                    valueRange = -100f..-60f,
                    valueLabel = "${settings.graphMinRssi} dBm",
                    steps = 39,
                )
                SliderRow(
                    title = stringResource(R.string.chart_max_rssi),
                    value = settings.graphMaxRssi.toFloat(),
                    onValueChange = { value ->
                        onUpdateSettings { current ->
                            current.copy(
                                graphMaxRssi = value.roundToInt().coerceAtLeast(current.graphMinRssi + MIN_RSSI_GAP),
                            )
                        }
                    },
                    valueRange = -55f..-20f,
                    valueLabel = "${settings.graphMaxRssi} dBm",
                    steps = 34,
                )
            }
        }
    }
}

/** One selected network: identity, live RSSI and the statistics of the plotted window. */
@Composable
private fun SeriesStatRow(
    ap: AccessPoint,
    samples: List<SignalSample>,
    windowMillis: Long,
    nowMs: Long,
    connected: Boolean,
    onClick: () -> Unit,
) {
    val values = samples.filter { it.epochMs >= nowMs - windowMillis }.map { it.rssi }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 2.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SeriesDot(color = seriesColor(ap.bssid))
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = seriesLabel(ap),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = ap.bssid,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (connected) {
                LabelChip(text = stringResource(R.string.signal_connected_tag), tone = Tone.GOOD)
                Spacer(Modifier.width(6.dp))
            }
            SignalCell(rssi = ap.rssi)
        }
        Spacer(Modifier.height(6.dp))
        if (values.size < MIN_SAMPLES_FOR_STATS) {
            Text(
                text = stringResource(R.string.signal_history_building),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Row(modifier = Modifier.fillMaxWidth()) {
                MiniStat(
                    label = "${stringResource(R.string.signal_stat_min)} dBm",
                    value = values.min().toString(),
                    modifier = Modifier.weight(1f),
                )
                MiniStat(
                    label = "${stringResource(R.string.signal_stat_max)} dBm",
                    value = values.max().toString(),
                    modifier = Modifier.weight(1f),
                )
                MiniStat(
                    label = "${stringResource(R.string.signal_stat_avg)} dBm",
                    value = "%.1f".format(values.average()),
                    modifier = Modifier.weight(1f),
                )
                MiniStat(
                    label = "${stringResource(R.string.signal_stat_jitter)} dB",
                    value = "±%.1f".format(SignalStrength.standardDeviation(values)),
                    modifier = Modifier.weight(1f),
                )
                MiniStat(
                    label = stringResource(R.string.signal_stat_samples),
                    value = values.size.toString(),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun MiniStat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Colour marker used by the chips and the statistic rows. */
@Composable
private fun SeriesDot(color: Color, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(9.dp)
            .background(color = color, shape = CircleShape),
    )
}

private fun seriesColor(bssid: String): Color {
    val index = ((bssid.hashCode() % SERIES_COLORS.size) + SERIES_COLORS.size) % SERIES_COLORS.size
    return SERIES_COLORS[index]
}

/** Hidden and blank SSIDs fall back to the tail of the BSSID so the legend stays readable. */
private fun seriesLabel(ap: AccessPoint): String {
    val ssid = ap.ssid.trim()
    return if (ssid.isEmpty() || ap.isHidden) bssidTail(ap.bssid) else ssid
}

private fun bssidTail(bssid: String): String = bssid.replace(":", "").takeLast(5)
