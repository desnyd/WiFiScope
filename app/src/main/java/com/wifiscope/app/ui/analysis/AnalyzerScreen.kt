@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.wifiscope.app.ui.analysis

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wifiscope.app.R
import com.wifiscope.app.data.Settings
import com.wifiscope.app.data.model.AccessPoint
import com.wifiscope.app.data.model.AdviceItem
import com.wifiscope.app.data.model.ChannelAdvice
import com.wifiscope.app.data.model.ChannelLoad
import com.wifiscope.app.data.model.EnvironmentSummary
import com.wifiscope.app.data.model.ScanPhase
import com.wifiscope.app.data.model.ScoreGrade
import com.wifiscope.app.ui.UiState
import com.wifiscope.app.ui.components.AdviceRow
import com.wifiscope.app.ui.components.EmptyState
import com.wifiscope.app.ui.components.GradeRing
import com.wifiscope.app.ui.components.InfoRow
import com.wifiscope.app.ui.components.LabelChip
import com.wifiscope.app.ui.components.LabeledSwitch
import com.wifiscope.app.ui.components.NoticeCard
import com.wifiscope.app.ui.components.SectionCard
import com.wifiscope.app.ui.components.SliderRow
import com.wifiscope.app.ui.components.StatTile
import com.wifiscope.app.ui.components.Tone
import com.wifiscope.app.ui.components.bandLabel
import com.wifiscope.app.ui.components.toneColor

/**
 * Analysis tab: the grade of the network in use, a summary of the RF environment, per-band
 * channel recommendations, every advisory and the settings fed to the scoring engine.
 */
@Composable
fun AnalyzerScreen(
    state: UiState,
    onSelectAp: (AccessPoint) -> Unit,
    onUpdateSettings: ((Settings) -> Settings) -> Unit,
    onScan: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, top = 12.dp, end = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (state.phase == ScanPhase.THROTTLED) {
            item { ThrottledNotice(state.stats?.retryAfterMs) }
        }
        if (!state.hasResults) {
            item {
                EmptyState(
                    title = stringResource(R.string.empty_analysis_title),
                    message = stringResource(R.string.empty_analysis_message),
                    icon = Icons.Filled.Speed,
                    actionLabel = stringResource(R.string.action_scan),
                    onAction = onScan,
                )
            }
        } else {
            item { OverallScoreCard(state) }
            item { EnvironmentCard(state.report.environment) }
            items(state.report.channelAdvice) { advice -> ChannelAdviceCard(advice) }
            item { AdvisoriesCard(state, onSelectAp) }
            if (state.report.environment.standardCounts.isNotEmpty()) {
                item { StandardDistributionCard(state.report.environment.standardCounts) }
            }
            item { AnalysisSettingsCard(state.settings, onUpdateSettings) }
        }
    }
}

@Composable
private fun ThrottledNotice(retryAfterMs: Long?) {
    val seconds = ((retryAfterMs ?: 0L) / 1000L).coerceAtLeast(0L).toString()
    NoticeCard(text = stringResource(R.string.notice_scan_throttled, seconds), tone = Tone.WARNING)
}

@Composable
private fun OverallScoreCard(state: UiState) {
    val report = state.report
    val score = report.currentScore
    SectionCard(
        title = stringResource(R.string.section_overall_score),
        subtitle = stringResource(R.string.section_overall_score_subtitle),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GradeRing(
                score = score?.total ?: 0,
                grade = score?.grade ?: ScoreGrade.E,
                label = if (score == null) stringResource(R.string.score_none) else null,
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                InfoRow(stringResource(R.string.stat_critical_issues), report.criticalCount.toString(), emphasize = true)
                InfoRow(stringResource(R.string.stat_warnings), report.warningCount.toString())
                InfoRow(stringResource(R.string.stat_visible_aps), report.environment.apCount.toString())
                InfoRow(stringResource(R.string.stat_unique_ssids), report.environment.uniqueSsidCount.toString())
            }
        }
        if (score == null) {
            Spacer(Modifier.height(6.dp))
            NoticeCard(text = stringResource(R.string.notice_no_current_score), tone = Tone.INFO)
        } else {
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                LabelChip(stringResource(R.string.chip_security_points, score.securityPoints))
                LabelChip(stringResource(R.string.chip_channel_points, score.channelPoints))
                LabelChip(stringResource(R.string.chip_signal_points, score.signalPoints))
                LabelChip(stringResource(R.string.chip_stability_points, score.stabilityPoints))
                LabelChip(
                    text = stringResource(R.string.chip_interference_load, "%.2f".format(score.interferenceLoad)),
                    tone = if (score.interferenceLoad >= 1.0) Tone.WARNING else Tone.NEUTRAL,
                )
            }
        }
    }
}

@Composable
private fun EnvironmentCard(environment: EnvironmentSummary) {
    SectionCard(
        title = stringResource(R.string.section_environment),
        subtitle = stringResource(R.string.section_environment_subtitle),
    ) {
        val tiles = listOf(
            countTile(R.string.stat_open_networks, environment.openCount, Tone.CRITICAL),
            countTile(R.string.stat_wep_networks, environment.wepCount, Tone.CRITICAL),
            countTile(R.string.stat_weak_cipher, environment.weakCipherCount, Tone.WARNING),
            countTile(R.string.stat_wpa3_networks, environment.wpa3Count, Tone.GOOD),
            countTile(R.string.stat_wps_enabled, environment.wpsCount, Tone.WARNING),
            countTile(R.string.stat_hidden_networks, environment.hiddenCount, Tone.NEUTRAL),
            countTile(R.string.stat_roaming_groups, environment.roamingGroupCount, Tone.NEUTRAL),
            countTile(R.string.stat_co_channel_conflicts, environment.coChannelConflictCount, Tone.WARNING),
            countTile(R.string.stat_duplicate_ssids, environment.duplicateSsidConflictCount, Tone.WARNING),
            TileSpec(
                stringResource(R.string.stat_average_rssi),
                environment.averageRssi?.let { "%.1f dBm".format(it) } ?: "—",
                null,
            ),
        )
        StatGrid(tiles)
    }
}

@Composable
private fun countTile(labelRes: Int, count: Int, tone: Tone): TileSpec = TileSpec(
    label = stringResource(labelRes),
    value = count.toString(),
    accent = if (count > 0 && tone != Tone.NEUTRAL) toneColor(tone) else null,
)

private data class TileSpec(val label: String, val value: String, val accent: Color?)

@Composable
private fun StatGrid(tiles: List<TileSpec>) {
    val rows = tiles.chunked(2)
    rows.forEachIndexed { index, row ->
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { spec ->
                StatTile(label = spec.label, value = spec.value, modifier = Modifier.weight(1f), accent = spec.accent)
            }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
        if (index < rows.lastIndex) Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun ChannelAdviceCard(advice: ChannelAdvice) {
    val ranked = advice.ranked.take(8)
    SectionCard(
        title = stringResource(R.string.section_channel_advice, bandLabel(advice.band)),
        subtitle = stringResource(R.string.channel_visible_bss, advice.visibleBssCount),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = stringResource(R.string.channel_best_label),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = if (advice.bestChannel > 0) advice.bestChannel.toString() else "—",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                InfoRow(
                    label = stringResource(R.string.channel_suggested_width),
                    value = "${advice.suggestedWidth.mhz} MHz",
                    emphasize = true,
                )
                InfoRow(
                    label = stringResource(R.string.channel_alternatives),
                    value = advice.alternativeChannels.joinToString(", ").ifBlank { "—" },
                )
                InfoRow(
                    label = stringResource(R.string.channel_crowded),
                    value = advice.crowdedChannels.joinToString(", ").ifBlank { "—" },
                )
            }
        }
        if (advice.noClearChannel) {
            Spacer(Modifier.height(6.dp))
            NoticeCard(stringResource(R.string.notice_no_clear_channel, bandLabel(advice.band)), Tone.WARNING)
        }
        Spacer(Modifier.height(8.dp))
        ChannelTableHeader()
        Spacer(Modifier.height(2.dp))
        ranked.forEach { entry -> ChannelTableRow(entry, best = entry.channel == advice.bestChannel) }
        if (ranked.any { it.isDfs }) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.channel_dfs_footnote),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ChannelTableHeader() {
    Row(modifier = Modifier.fillMaxWidth()) {
        TableHeaderCell(stringResource(R.string.col_channel), 0.9f)
        TableHeaderCell(stringResource(R.string.col_frequency), 1.3f)
        TableHeaderCell(stringResource(R.string.col_load), 1.0f)
        TableHeaderCell(stringResource(R.string.col_co_channel), 0.8f)
        TableHeaderCell(stringResource(R.string.col_adjacent), 0.8f)
        TableHeaderCell(stringResource(R.string.col_rating), 1.2f)
    }
}

@Composable
private fun RowScope.TableHeaderCell(text: String, weight: Float) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(weight),
    )
}

@Composable
private fun ChannelTableRow(entry: ChannelLoad, best: Boolean) {
    val style = MaterialTheme.typography.bodySmall
    val strong = if (best) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val weight = if (best) FontWeight.Bold else FontWeight.Normal
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = if (entry.isDfs) "${entry.channel}*" else entry.channel.toString(),
            style = style, color = strong, fontWeight = weight, maxLines = 1,
            modifier = Modifier.weight(0.9f),
        )
        Text(entry.frequencyMHz.toString(), style = style, color = muted, maxLines = 1, modifier = Modifier.weight(1.3f))
        Text(
            text = entry.loadLabel,
            style = style, color = strong, fontWeight = weight, maxLines = 1,
            modifier = Modifier.weight(1.0f),
        )
        Text(entry.coChannelCount.toString(), style = style, color = muted, maxLines = 1, modifier = Modifier.weight(0.8f))
        Text(entry.adjacentCount.toString(), style = style, color = muted, maxLines = 1, modifier = Modifier.weight(0.8f))
        Text(
            text = starLabel(entry.stars),
            style = style,
            color = toneColor(if (entry.stars >= 3) Tone.GOOD else if (entry.stars >= 1) Tone.WARNING else Tone.CRITICAL),
            maxLines = 1,
            modifier = Modifier.weight(1.2f),
        )
    }
}

private fun starLabel(stars: Int): String {
    val filled = stars.coerceIn(0, 4)
    return "★".repeat(filled) + "☆".repeat(4 - filled)
}

@Composable
private fun AdvisoriesCard(state: UiState, onSelectAp: (AccessPoint) -> Unit) {
    val report = state.report
    SectionCard(
        title = stringResource(R.string.section_advisories),
        subtitle = stringResource(R.string.advisory_counts, report.criticalCount, report.warningCount),
    ) {
        val sorted = report.advisories.sortedBy { it.severity.ordinal }
        if (sorted.isEmpty()) {
            EmptyState(stringResource(R.string.empty_advice_title), stringResource(R.string.empty_advice_message))
        } else {
            sorted.forEachIndexed { index, item ->
                if (index > 0) Spacer(Modifier.height(6.dp))
                AdviceRow(item = item, onClick = adviceTarget(item, state.accessPoints, onSelectAp))
            }
        }
    }
}

private fun adviceTarget(
    item: AdviceItem,
    accessPoints: List<AccessPoint>,
    onSelectAp: (AccessPoint) -> Unit,
): (() -> Unit)? {
    val bssid = item.bssid ?: return null
    val target = accessPoints.firstOrNull { it.bssid == bssid } ?: return null
    return { onSelectAp(target) }
}

@Composable
private fun StandardDistributionCard(counts: Map<String, Int>) {
    SectionCard(
        title = stringResource(R.string.section_standards),
        subtitle = stringResource(R.string.section_standards_subtitle),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            counts.entries.sortedByDescending { it.value }.forEach { entry ->
                LabelChip("${entry.key.ifBlank { "—" }} × ${entry.value}")
            }
        }
    }
}

@Composable
private fun AnalysisSettingsCard(settings: Settings, onUpdateSettings: ((Settings) -> Settings) -> Unit) {
    SectionCard(
        title = stringResource(R.string.section_analysis_settings),
        subtitle = stringResource(R.string.section_analysis_settings_subtitle),
    ) {
        LabeledSwitch(
            title = stringResource(R.string.setting_include_dfs),
            checked = settings.includeDfs,
            onCheckedChange = { value -> onUpdateSettings { it.copy(includeDfs = value) } },
            subtitle = stringResource(R.string.setting_include_dfs_summary),
        )
        LabeledSwitch(
            title = stringResource(R.string.setting_include_channel_14),
            checked = settings.includeChannel14,
            onCheckedChange = { value -> onUpdateSettings { it.copy(includeChannel14 = value) } },
            subtitle = stringResource(R.string.setting_include_channel_14_summary),
        )
        SliderRow(
            title = stringResource(R.string.setting_crowded_load),
            value = settings.crowdedLoad.toFloat(),
            onValueChange = { value -> onUpdateSettings { it.copy(crowdedLoad = value.toDouble()) } },
            valueRange = 0.25f..3.0f,
            valueLabel = "%.2f".format(settings.crowdedLoad),
            steps = 10,
        )
        Text(
            text = stringResource(R.string.setting_crowded_load_summary),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
