@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.wifiscope.app.ui.ap

import android.content.Intent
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.wifiscope.app.R
import com.wifiscope.app.data.model.AccessPoint
import com.wifiscope.app.data.model.AdviceItem
import com.wifiscope.app.data.model.ApScore
import com.wifiscope.app.data.model.SecurityGrade
import com.wifiscope.app.data.model.SecurityKind
import com.wifiscope.app.data.model.SignalSample
import com.wifiscope.app.ui.UiState
import com.wifiscope.app.ui.components.AdviceRow
import com.wifiscope.app.ui.components.CopyIconButton
import com.wifiscope.app.ui.components.GradeRing
import com.wifiscope.app.ui.components.InfoRow
import com.wifiscope.app.ui.components.LabelChip
import com.wifiscope.app.ui.components.SectionCard
import com.wifiscope.app.ui.components.SignalBars
import com.wifiscope.app.ui.components.SignalText
import com.wifiscope.app.ui.components.Tone
import com.wifiscope.app.ui.components.bandLabel
import com.wifiscope.app.ui.components.securityKindLabel
import com.wifiscope.app.ui.components.toneColor

/** Maximum points of every score component, mirroring `ScoringEngine`. */
private const val MAX_SECURITY_POINTS = 40
private const val MAX_CHANNEL_POINTS = 30
private const val MAX_SIGNAL_POINTS = 20
private const val MAX_STABILITY_POINTS = 10

private val DETAIL_TIME_FORMAT = SimpleDateFormat("HH:mm:ss", Locale.US)

/** Blank-safe `String -> String?`: empty / blank text is rendered by InfoRow as an em dash. */
private fun String?.orNullIfEmpty(): String? = if (isNullOrEmpty()) null else this

/** Localized yes / no text for boolean rows. */
@Composable
private fun boolText(value: Boolean): String = stringResource(if (value) R.string.yes else R.string.no)

/** Full detail of one access point: radio, security, score, interference, advice and history. */
@Composable
fun ApDetailSheet(
    accessPoint: AccessPoint,
    state: UiState,
    onDismiss: () -> Unit,
) {
    val score = state.report.scores[accessPoint.bssid]
    val neighbours = remember(accessPoint, state.accessPoints) {
        state.accessPoints
            .filter { it.bssid != accessPoint.bssid }
            .filter { it.band == accessPoint.band }
            .filter { overlaps(accessPoint, it) }
            .sortedByDescending { it.rssi }
            .take(8)
    }
    val samples = state.history[accessPoint.bssid]
    val advice = state.report.adviceFor(accessPoint.bssid)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            // Header: identity + signal + score, with a close button in the top-right corner.
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = if (accessPoint.isHidden) {
                            stringResource(R.string.hidden_network)
                        } else {
                            accessPoint.ssid
                        },
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = accessPoint.bssid,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        CopyIconButton(accessPoint.bssid)
                    }
                    accessPoint.vendor?.let { vendor ->
                        Text(
                            text = vendor,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(
                        modifier = Modifier.padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SignalBars(rssi = accessPoint.rssi)
                        Spacer(Modifier.width(6.dp))
                        SignalText(rssi = accessPoint.rssi, showPercent = true)
                        if (accessPoint.isCurrentNetwork) {
                            Spacer(Modifier.width(6.dp))
                            LabelChip(text = stringResource(R.string.badge_connected), tone = Tone.GOOD)
                        }
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
                    ShareButton(accessPoint)
                    score?.let { GradeRing(score = it.total, grade = it.grade) }
                }
            }

            Spacer(Modifier.height(12.dp))
            RadioSection(accessPoint)
            Spacer(Modifier.height(10.dp))
            SecuritySection(accessPoint)
            Spacer(Modifier.height(10.dp))
            ScoreSection(score)
            Spacer(Modifier.height(10.dp))
            InterferenceSection(neighbours)
            Spacer(Modifier.height(10.dp))
            AdviceSection(advice)
            Spacer(Modifier.height(10.dp))
            HistorySection(samples)
        }
    }
}

/** Sends a plain-text summary of one access point to the system share sheet. */
@Composable
private fun ShareButton(ap: AccessPoint) {
    val context = LocalContext.current
    val name = if (ap.isHidden) stringResource(R.string.hidden_network) else ap.ssid
    val title = stringResource(R.string.share_ap_title)
    val summary = listOf(
        stringResource(R.string.label_ssid) to name,
        stringResource(R.string.label_bssid) to ap.bssid,
        stringResource(R.string.label_rssi) to "${ap.rssi} dBm",
        stringResource(R.string.label_channel) to ap.channelDisplay,
        stringResource(R.string.detail_frequency) to "${ap.frequencyMHz} MHz",
        stringResource(R.string.detail_width) to "${ap.width.mhz} MHz",
        stringResource(R.string.section_security) to securityKindLabel(ap.security.kind),
    ).joinToString("\n") { (label, value) -> "$label: $value" }
    TextButton(
        onClick = {
            val send = Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, summary)
            runCatching { context.startActivity(Intent.createChooser(send, title)) }
        },
    ) { Text(stringResource(R.string.action_share)) }
}

/** True when the two BSSs occupy overlapping frequency ranges (same band assumed). */
private fun overlaps(a: AccessPoint, b: AccessPoint): Boolean =
    a.spectrumSegments.any { (centerA, widthA) ->
        b.spectrumSegments.any { (centerB, widthB) ->
            2 * kotlin.math.abs(centerA - centerB) < widthA.mhz + widthB.mhz
        }
    }

// Radio -----------------------------------------------------------------------------------------

@Composable
private fun RadioSection(ap: AccessPoint) {
    SectionCard(title = stringResource(R.string.detail_radio_section)) {
        InfoRow(stringResource(R.string.detail_channel), ap.channelDisplay, emphasize = true)
        InfoRow(stringResource(R.string.detail_center_freq), "${ap.centerFrequencyMHz} MHz")
        InfoRow(stringResource(R.string.detail_frequency), "${ap.frequencyMHz} MHz")
        InfoRow(stringResource(R.string.detail_width), "${ap.width.mhz} MHz")
        InfoRow(stringResource(R.string.detail_band), bandLabel(ap.band))
        InfoRow(stringResource(R.string.detail_regulatory), ap.regulatoryLabel.orNullIfEmpty())
        InfoRow(stringResource(R.string.detail_dfs), boolText(ap.isDfs))
        InfoRow(stringResource(R.string.detail_occupied_channels), ap.occupiedChannels.joinToString().orNullIfEmpty())
        InfoRow(stringResource(R.string.detail_snr), ap.snrDbm?.let { "$it dB" })
        val standardText = ap.standard.label.ifEmpty { ap.standard.generation }
        InfoRow(stringResource(R.string.detail_standard), standardText.orNullIfEmpty())
        InfoRow(stringResource(R.string.detail_ftm), boolText(ap.ftmResponder))
        InfoRow(stringResource(R.string.detail_passpoint), boolText(ap.passpoint))
        InfoRow(stringResource(R.string.detail_tsf), "${ap.timestampUs} µs")
        InfoRow(stringResource(R.string.detail_seen_at), DETAIL_TIME_FORMAT.format(Date(ap.seenAtEpochMs)))
    }
}

// Security -------------------------------------------------------------------------------------

@Composable
private fun SecuritySection(ap: AccessPoint) {
    val security = ap.security
    SectionCard(title = stringResource(R.string.detail_security_section)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = securityKindLabel(security.kind),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            LabelChip(text = securityGradeLabel(security.grade), tone = securityGradeTone(security.grade))
        }
        Spacer(Modifier.height(4.dp))

        val keyManagement = security.keyManagement.map { it.token }.filter { it.isNotEmpty() }
        InfoRow(stringResource(R.string.detail_key_management), keyManagement.joinToString().orNullIfEmpty())
        InfoRow(stringResource(R.string.detail_ciphers), security.ciphers.joinToString("+") { it.token }.orNullIfEmpty())
        InfoRow(stringResource(R.string.detail_wps), boolText(security.isWps))
        InfoRow(stringResource(R.string.detail_fast_roaming), boolText(security.isManaged))

        if (security.isTransitionNetwork) {
            DetailNote(stringResource(R.string.detail_note_transition), Tone.INFO)
        }
        if (security.kind == SecurityKind.OWE) {
            DetailNote(stringResource(R.string.detail_note_owe), Tone.INFO)
        }
        if (security.supportsSuiteB192) {
            DetailNote(stringResource(R.string.detail_note_suiteb), Tone.INFO)
        }
        if (security.hasLegacyCipher) {
            DetailNote(stringResource(R.string.detail_note_legacy_cipher), Tone.WARNING)
        }
        if (security.wpsRisk) {
            DetailNote(stringResource(R.string.detail_note_wps_risk), Tone.WARNING)
        }

        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.detail_raw_capabilities),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = security.raw,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            CopyIconButton(security.raw)
        }
    }
}

@Composable
private fun securityGradeLabel(grade: SecurityGrade): String = when (grade) {
    SecurityGrade.EXCELLENT -> stringResource(R.string.grade_excellent)
    SecurityGrade.GOOD -> stringResource(R.string.grade_good)
    SecurityGrade.FAIR -> stringResource(R.string.grade_fair)
    SecurityGrade.WEAK -> stringResource(R.string.grade_weak)
    SecurityGrade.CRITICAL -> stringResource(R.string.grade_critical)
    SecurityGrade.UNKNOWN -> stringResource(R.string.grade_unknown)
}

private fun securityGradeTone(grade: SecurityGrade): Tone = when (grade) {
    SecurityGrade.EXCELLENT, SecurityGrade.GOOD -> Tone.GOOD
    SecurityGrade.FAIR, SecurityGrade.UNKNOWN -> Tone.INFO
    SecurityGrade.WEAK -> Tone.WARNING
    SecurityGrade.CRITICAL -> Tone.CRITICAL
}

@Composable
private fun DetailNote(text: String, tone: Tone) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = toneColor(tone),
        modifier = Modifier.padding(vertical = 2.dp),
    )
}

// Score ----------------------------------------------------------------------------------------

@Composable
private fun ScoreSection(score: ApScore?) {
    SectionCard(title = stringResource(R.string.detail_score_section)) {
        if (score == null) {
            Text(
                text = stringResource(R.string.detail_no_score),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@SectionCard
        }
        ScoreBar(stringResource(R.string.detail_score_security), score.securityPoints, MAX_SECURITY_POINTS)
        ScoreBar(stringResource(R.string.detail_score_channel), score.channelPoints, MAX_CHANNEL_POINTS)
        ScoreBar(stringResource(R.string.detail_score_signal), score.signalPoints, MAX_SIGNAL_POINTS)
        ScoreBar(stringResource(R.string.detail_score_stability), score.stabilityPoints, MAX_STABILITY_POINTS)
        Spacer(Modifier.height(4.dp))
        InfoRow(
            stringResource(R.string.detail_interference_load),
            String.format(Locale.US, "%.2f", score.interferenceLoad),
        )
    }
}

@Composable
private fun ScoreBar(label: String, points: Int, maxPoints: Int) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LabelChip(text = label)
        LinearProgressIndicator(
            progress = { (points.toFloat() / maxPoints).coerceIn(0f, 1f) },
            modifier = Modifier.weight(1f),
        )
        Text(
            text = "$points / $maxPoints",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

// Interference ---------------------------------------------------------------------------------

@Composable
private fun InterferenceSection(neighbours: List<AccessPoint>) {
    SectionCard(title = stringResource(R.string.detail_interference_section)) {
        if (neighbours.isEmpty()) {
            Text(
                text = stringResource(R.string.detail_no_interference),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@SectionCard
        }
        neighbours.forEach { neighbour ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = if (neighbour.isHidden) {
                            stringResource(R.string.hidden_network)
                        } else {
                            neighbour.ssid
                        },
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = neighbour.bssid,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                LabelChip(text = "CH ${neighbour.channel}")
                Spacer(Modifier.width(8.dp))
                SignalText(rssi = neighbour.rssi)
            }
        }
    }
}

// Advice ---------------------------------------------------------------------------------------

@Composable
private fun AdviceSection(items: List<AdviceItem>) {
    SectionCard(title = stringResource(R.string.detail_advice_section)) {
        if (items.isEmpty()) {
            Text(
                text = stringResource(R.string.detail_no_advice),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@SectionCard
        }
        items.forEach { item ->
            AdviceRow(item = item, modifier = Modifier.padding(vertical = 2.dp))
        }
    }
}

// History --------------------------------------------------------------------------------------

@Composable
private fun HistorySection(samples: List<SignalSample>?) {
    SectionCard(title = stringResource(R.string.detail_history_section)) {
        if (samples == null || samples.size < 2) {
            Text(
                text = stringResource(R.string.detail_history_short),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@SectionCard
        }
        val values = samples.map { it.rssi }
        InfoRow(stringResource(R.string.detail_history_min), "${values.min()} dBm")
        InfoRow(stringResource(R.string.detail_history_max), "${values.max()} dBm")
        InfoRow(
            stringResource(R.string.detail_history_avg),
            "${String.format(Locale.US, "%.1f", values.average())} dBm",
        )
        InfoRow(stringResource(R.string.detail_history_samples), samples.size.toString())
    }
}
