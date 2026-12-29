@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.wifiscope.app.ui.channel

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wifiscope.app.R
import com.wifiscope.app.core.WifiChannels
import com.wifiscope.app.data.Settings
import com.wifiscope.app.data.model.AccessPoint
import com.wifiscope.app.data.model.Band
import com.wifiscope.app.data.model.ChannelAdvice
import com.wifiscope.app.data.model.ChannelLoad
import com.wifiscope.app.ui.UiState
import com.wifiscope.app.ui.charts.ChannelGraph
import com.wifiscope.app.ui.charts.ChannelLoadBars
import com.wifiscope.app.ui.components.ChannelChip
import com.wifiscope.app.ui.components.ChoiceRow
import com.wifiscope.app.ui.components.EmptyState
import com.wifiscope.app.ui.components.LabelChip
import com.wifiscope.app.ui.components.LabeledSwitch
import com.wifiscope.app.ui.components.NoticeCard
import com.wifiscope.app.ui.components.SectionCard
import com.wifiscope.app.ui.components.SliderRow
import com.wifiscope.app.ui.components.StatTile
import com.wifiscope.app.ui.components.Tone
import com.wifiscope.app.ui.components.bandLabel
import kotlin.math.roundToInt

/** How the channel tab renders the same advice data: spectrum graph or ranked table. */
private enum class ChannelViewMode { GRAPH, LIST }

/** Kept between the two range sliders so the graph always has a usable dBm span. */
private const val MIN_RSSI_GAP = 5

/** Column widths of the channel detail table: channel, freq, load, co-channel, adjacent, stars, DFS. */
private val CELL_WEIGHTS = listOf(0.14f, 0.22f, 0.14f, 0.12f, 0.12f, 0.18f, 0.08f)

/**
 * Channel tab: band and view-mode pickers, the channel recommendation, the spectrum graph or the
 * ranked channel table, and the graph settings. Only presentation state (band, mode) is owned here;
 * every preference change goes back through [onUpdateSettings] so it persists.
 */
@Composable
fun ChannelScreen(
    state: UiState,
    onSelectAp: (AccessPoint) -> Unit,
    onUpdateSettings: ((Settings) -> Settings) -> Unit,
) {
    val settings = state.settings
    val bandOptions = listOf(Band.TWO_GHZ, Band.FIVE_GHZ, Band.SIX_GHZ)
    val modeOptions = listOf(ChannelViewMode.GRAPH, ChannelViewMode.LIST)
    var selectedBand by rememberSaveable { mutableStateOf(Band.TWO_GHZ) }
    var mode by rememberSaveable { mutableStateOf(ChannelViewMode.GRAPH) }

    // A band with no neighbours is useless to look at: switch to one that has them, but only when
    // the scan set changes so a manual pick of an empty band survives until the next scan.
    val apCountByBand = state.accessPoints.groupingBy { it.band }.eachCount()
    LaunchedEffect(apCountByBand) {
        if ((apCountByBand[selectedBand] ?: 0) == 0) {
            bandOptions.firstOrNull { (apCountByBand[it] ?: 0) > 0 }?.let { selectedBand = it }
        }
    }

    val advice = state.report.channelAdvice.firstOrNull { it.band == selectedBand }
    val bandAccessPoints = state.accessPoints.filter { it.band == selectedBand }
    // ChoiceRow takes a plain (non-composable) label function, so the localized names are resolved
    // in composition scope and only looked up inside the lambda.
    val bandLabels = bandOptions.associateWith { bandLabel(it) }
    val modeLabels = mapOf(
        ChannelViewMode.GRAPH to stringResource(R.string.channel_mode_graph),
        ChannelViewMode.LIST to stringResource(R.string.channel_mode_list),
    )

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (state.accessPoints.isEmpty()) {
            EmptyState(
                title = stringResource(R.string.channel_empty_title),
                message = stringResource(R.string.channel_empty_message),
                icon = Icons.Filled.BarChart,
                modifier = Modifier.fillMaxWidth().padding(top = 32.dp),
            )
        } else {
            SectionCard(title = stringResource(R.string.channel_view_title)) {
                ChoiceRow(
                    title = stringResource(R.string.channel_band_title),
                    options = bandOptions,
                    selected = selectedBand,
                    labelFor = { bandLabels[it] ?: it.label },
                    onSelect = { selectedBand = it },
                )
                ChoiceRow(
                    title = stringResource(R.string.channel_mode_title),
                    options = modeOptions,
                    selected = mode,
                    labelFor = { modeLabels[it] ?: "" },
                    onSelect = { mode = it },
                )
            }

            ChannelAdviceCard(band = selectedBand, advice = advice)

            if (mode == ChannelViewMode.GRAPH) {
                SectionCard(
                    title = stringResource(R.string.channel_graph_title),
                    subtitle = "${settings.graphMinRssi} … ${settings.graphMaxRssi} dBm",
                ) {
                    ChannelGraph(
                        accessPoints = bandAccessPoints,
                        band = selectedBand,
                        minRssi = settings.graphMinRssi,
                        maxRssi = settings.graphMaxRssi,
                        showGrid = settings.showGrid,
                        showDfs = settings.showDfsShading,
                        bestChannel = advice?.bestChannel ?: 0,
                        highlightChannels = advice?.crowdedChannels ?: emptyList(),
                        modifier = Modifier.fillMaxWidth().height(300.dp),
                        onApClick = onSelectAp,
                    )
                    Spacer(Modifier.height(6.dp))
                    GraphLegend(bestChannel = advice?.bestChannel ?: 0)
                }
            } else {
                ChannelListView(band = selectedBand, advice = advice)
            }

            ChannelChartSettings(settings = settings, onUpdateSettings = onUpdateSettings)
        }
    }
}

/** Best channel, suggested width, alternatives and the "no clear channel" warning. */
@Composable
private fun ChannelAdviceCard(band: Band, advice: ChannelAdvice?) {
    SectionCard(title = stringResource(R.string.channel_advice_title), subtitle = bandLabel(band)) {
        if (advice == null) {
            NoticeCard(text = stringResource(R.string.channel_advice_unavailable), tone = Tone.NEUTRAL)
        } else {
            val frequency = WifiChannels.frequencyOf(advice.bestChannel, band)
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.channel_best_channel),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = if (advice.bestChannel > 0) "CH ${advice.bestChannel}" else "—",
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    if (frequency > 0) {
                        Text(
                            text = "$frequency MHz",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatTile(
                        label = stringResource(R.string.channel_suggested_width),
                        value = "${advice.suggestedWidth.mhz} MHz",
                        modifier = Modifier.fillMaxWidth(),
                    )
                    StatTile(
                        label = stringResource(R.string.channel_visible_aps),
                        value = advice.visibleBssCount.toString(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.channel_alternatives),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            if (advice.alternativeChannels.isEmpty()) {
                Text(
                    text = stringResource(R.string.channel_alternatives_none),
                    style = MaterialTheme.typography.bodySmall,
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    advice.alternativeChannels.forEach { channel ->
                        ChannelChip(channel.toString(), 20, WifiChannels.isDfsChannel(channel, advice.band))
                    }
                }
            }
            if (advice.noClearChannel) {
                Spacer(Modifier.height(8.dp))
                NoticeCard(text = stringResource(R.string.channel_no_clear_channel), tone = Tone.WARNING)
            }
        }
    }
}

/** One line under the graph explaining what the colours mean. */
@Composable
private fun GraphLegend(bestChannel: Int) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (bestChannel > 0) LabelChip(text = "CH $bestChannel", tone = Tone.GOOD)
            LabelChip(text = stringResource(R.string.channel_legend_crowded), tone = Tone.WARNING)
            LabelChip(text = "DFS", tone = Tone.WARNING)
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.channel_graph_legend),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Bar overview plus the scrollable per-channel detail table. */
@Composable
private fun ChannelListView(band: Band, advice: ChannelAdvice?) {
    val loads = advice?.ranked ?: emptyList()
    val bestChannel = advice?.bestChannel ?: 0
    SectionCard(title = stringResource(R.string.channel_detail_title), subtitle = bandLabel(band)) {
        ChannelLoadBars(
            loads = loads,
            bestChannel = bestChannel,
            modifier = Modifier.fillMaxWidth().height(220.dp),
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.channel_table_title),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(4.dp))
        if (loads.isEmpty()) {
            Text(
                text = stringResource(R.string.channel_table_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            ChannelLoadTable(loads = loads, bestChannel = bestChannel)
        }
    }
}

@Composable
private fun ChannelLoadTable(loads: List<ChannelLoad>, bestChannel: Int) {
    Column(Modifier.fillMaxWidth()) {
        ChannelTableRow(
            cells = listOf(
                stringResource(R.string.channel_col_channel),
                stringResource(R.string.channel_col_frequency),
                stringResource(R.string.channel_col_load),
                stringResource(R.string.channel_col_co_channel),
                stringResource(R.string.channel_col_adjacent),
                stringResource(R.string.channel_col_rating),
                stringResource(R.string.channel_col_dfs),
            ),
            header = true,
        )
        Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
        Column(
            modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
        ) {
            loads.forEach { row ->
                ChannelTableRow(
                    cells = listOf(
                        row.channel.toString(),
                        "${row.frequencyMHz}",
                        row.loadLabel,
                        row.coChannelCount.toString(),
                        row.adjacentCount.toString(),
                        starsText(row.stars),
                        if (row.isDfs) "DFS" else "—",
                    ),
                    header = false,
                    best = row.channel == bestChannel,
                    candidate = row.candidate,
                )
            }
        }
    }
}

@Composable
private fun ChannelTableRow(cells: List<String>, header: Boolean, best: Boolean = false, candidate: Boolean = true) {
    val style = if (header) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodySmall
    val color = when {
        header -> MaterialTheme.colorScheme.onSurfaceVariant
        best -> MaterialTheme.colorScheme.primary
        !candidate -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
        else -> MaterialTheme.colorScheme.onSurface
    }
    val highlight = if (best) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f) else Color.Transparent
    Row(
        modifier = Modifier.fillMaxWidth()
            .background(color = highlight, shape = RoundedCornerShape(4.dp))
            .padding(horizontal = 2.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        cells.forEachIndexed { index, value ->
            TableCell(
                text = value,
                style = style,
                color = color,
                weight = CELL_WEIGHTS.getOrElse(index) { 0.1f },
                align = if (index == 0) TextAlign.Start else TextAlign.Center,
                bold = header || (best && index == 0),
            )
        }
    }
}

@Composable
private fun RowScope.TableCell(text: String, style: TextStyle, color: Color, weight: Float,
    align: TextAlign = TextAlign.Center, bold: Boolean = false,
) {
    Text(
        text = text,
        style = style,
        color = color,
        fontWeight = if (bold) FontWeight.SemiBold else null,
        textAlign = align,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(weight).padding(horizontal = 2.dp),
    )
}

/** 4-star channel rating, WiFi Analyzer style. */
private fun starsText(stars: Int): String {
    val filled = stars.coerceIn(0, 4)
    return "★".repeat(filled) + "☆".repeat(4 - filled)
}

/** Graph range and shading options, shared with the signal tab. */
@Composable
private fun ChannelChartSettings(settings: Settings, onUpdateSettings: ((Settings) -> Settings) -> Unit) {
    SectionCard(title = stringResource(R.string.chart_settings_title)) {
        SliderRow(
            title = stringResource(R.string.chart_min_rssi),
            value = settings.graphMinRssi.toFloat(),
            onValueChange = { v -> onUpdateSettings { c ->
                c.copy(graphMinRssi = v.roundToInt().coerceAtMost(c.graphMaxRssi - MIN_RSSI_GAP))
            } },
            valueRange = -100f..-60f, valueLabel = "${settings.graphMinRssi} dBm", steps = 39,
        )
        SliderRow(
            title = stringResource(R.string.chart_max_rssi),
            value = settings.graphMaxRssi.toFloat(),
            onValueChange = { v -> onUpdateSettings { c ->
                c.copy(graphMaxRssi = v.roundToInt().coerceAtLeast(c.graphMinRssi + MIN_RSSI_GAP))
            } },
            valueRange = -55f..-20f, valueLabel = "${settings.graphMaxRssi} dBm", steps = 34,
        )
        LabeledSwitch(title = stringResource(R.string.chart_show_grid), checked = settings.showGrid,
            onCheckedChange = { on -> onUpdateSettings { c -> c.copy(showGrid = on) } })
        LabeledSwitch(title = stringResource(R.string.chart_show_dfs_shading), checked = settings.showDfsShading,
            onCheckedChange = { on -> onUpdateSettings { c -> c.copy(showDfsShading = on) } })
        LabeledSwitch(
            title = stringResource(R.string.channel_include_dfs),
            subtitle = stringResource(R.string.channel_include_dfs_summary),
            checked = settings.includeDfs,
            onCheckedChange = { on -> onUpdateSettings { c -> c.copy(includeDfs = on) } },
        )
        LabeledSwitch(
            title = stringResource(R.string.channel_include_ch14),
            subtitle = stringResource(R.string.channel_include_ch14_summary),
            checked = settings.includeChannel14,
            onCheckedChange = { on -> onUpdateSettings { c -> c.copy(includeChannel14 = on) } },
        )
    }
}
