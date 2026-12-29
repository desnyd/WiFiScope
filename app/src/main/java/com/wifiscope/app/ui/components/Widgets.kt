package com.wifiscope.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wifiscope.app.R
import com.wifiscope.app.core.SignalStrength
import com.wifiscope.app.data.model.AdviceItem
import com.wifiscope.app.data.model.AdviceSeverity
import com.wifiscope.app.data.model.Band
import com.wifiscope.app.data.model.ScoreGrade
import com.wifiscope.app.data.model.SecurityKind
import com.wifiscope.app.ui.theme.signalColorFor

/** Semantic tone used by chips, cards and severity indicators. */
enum class Tone { NEUTRAL, GOOD, INFO, WARNING, CRITICAL }

@Composable
fun toneColor(tone: Tone): Color = when (tone) {
    Tone.NEUTRAL -> MaterialTheme.colorScheme.onSurfaceVariant
    Tone.GOOD -> MaterialTheme.colorScheme.primary
    Tone.INFO -> MaterialTheme.colorScheme.tertiary
    Tone.WARNING -> MaterialTheme.colorScheme.error.copy(alpha = 0.85f)
    Tone.CRITICAL -> MaterialTheme.colorScheme.error
}

private fun toneOf(severity: AdviceSeverity): Tone = when (severity) {
    AdviceSeverity.CRITICAL -> Tone.CRITICAL
    AdviceSeverity.WARNING -> Tone.WARNING
    AdviceSeverity.INFO -> Tone.INFO
    AdviceSeverity.POSITIVE -> Tone.GOOD
}

/** Four signal bars, filled according to `WifiManager.calculateSignalLevel(rssi, 5)`. */
@Composable
fun SignalBars(
    rssi: Int,
    modifier: Modifier = Modifier,
    color: Color = signalColorFor(rssi),
) {
    val filled = SignalStrength.bars(rssi)
    Canvas(modifier = modifier.size(width = 20.dp, height = 15.dp)) {
        val barCount = 4
        val slot = size.width / barCount
        for (index in 0 until barCount) {
            val barHeight = size.height * (index + 1) / barCount
            drawRoundRect(
                color = if (index < filled) color else color.copy(alpha = 0.25f),
                topLeft = Offset(index * slot + slot * 0.15f, size.height - barHeight),
                size = Size(slot * 0.65f, barHeight),
                cornerRadius = CornerRadius(1.5f, 1.5f),
            )
        }
    }
}

@Composable
fun SignalText(rssi: Int, modifier: Modifier = Modifier, showPercent: Boolean = false) {
    Text(
        text = if (showPercent) "$rssi dBm · ${SignalStrength.percent(rssi)}%" else "$rssi dBm",
        style = MaterialTheme.typography.labelLarge,
        color = signalColorFor(rssi),
        fontWeight = FontWeight.SemiBold,
        modifier = modifier,
    )
}

@Composable
fun SignalCell(rssi: Int, modifier: Modifier = Modifier) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        SignalBars(rssi = rssi)
        Spacer(Modifier.width(6.dp))
        SignalText(rssi = rssi)
    }
}

@Composable
fun SecurityIcon(kind: SecurityKind, modifier: Modifier = Modifier, tint: Color = toneColor(kind.toTone())) {
    val icon = when (kind) {
        SecurityKind.OPEN -> Icons.Filled.LockOpen
        SecurityKind.UNKNOWN -> Icons.Filled.Info
        else -> Icons.Filled.Lock
    }
    Icon(
        imageVector = icon,
        contentDescription = securityKindLabel(kind),
        modifier = modifier.size(16.dp),
        tint = tint,
    )
}

fun SecurityKind.toTone(): Tone = when (this) {
    SecurityKind.WEP, SecurityKind.OPEN -> Tone.CRITICAL
    SecurityKind.WPA_PERSONAL, SecurityKind.WPA_ENTERPRISE -> Tone.WARNING
    SecurityKind.WPA2_PERSONAL, SecurityKind.WPA2_ENTERPRISE, SecurityKind.OWE, SecurityKind.WAPI -> Tone.INFO
    SecurityKind.WPA3_PERSONAL, SecurityKind.WPA3_ENTERPRISE, SecurityKind.WPA3_TRANSITION -> Tone.GOOD
    SecurityKind.UNKNOWN -> Tone.NEUTRAL
}

@Composable
fun LabelChip(
    text: String,
    modifier: Modifier = Modifier,
    tone: Tone = Tone.NEUTRAL,
) {
    Box(
        modifier = modifier
            .background(
                color = toneColor(tone).copy(alpha = 0.14f),
                shape = RoundedCornerShape(6.dp),
            )
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = toneColor(tone),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun BandChip(band: Band, modifier: Modifier = Modifier) {
    LabelChip(
        text = bandLabel(band),
        tone = when (band) {
            Band.TWO_GHZ -> Tone.INFO
            Band.FIVE_GHZ -> Tone.GOOD
            Band.SIX_GHZ -> Tone.NEUTRAL
            Band.UNKNOWN -> Tone.NEUTRAL
        },
        modifier = modifier,
    )
}

@Composable
fun ChannelChip(channelDisplay: String, widthMhz: Int, dfs: Boolean, modifier: Modifier = Modifier) {
    LabelChip(
        text = "CH $channelDisplay · $widthMhz MHz${if (dfs) " · DFS" else ""}",
        tone = if (dfs) Tone.WARNING else Tone.NEUTRAL,
        modifier = modifier,
    )
}

@Composable
fun GradeChip(grade: ScoreGrade, modifier: Modifier = Modifier) {
    LabelChip(
        text = grade.name,
        tone = when (grade) {
            ScoreGrade.A -> Tone.GOOD
            ScoreGrade.B -> Tone.INFO
            ScoreGrade.C -> Tone.NEUTRAL
            ScoreGrade.D -> Tone.WARNING
            ScoreGrade.E -> Tone.CRITICAL
        },
        modifier = modifier,
    )
}

/** Card with a title row, used by every screen for sectioning. */
@Composable
fun SectionCard(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    action: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    ElevatedCard(modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleSmall)
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                action?.invoke()
            }
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
fun InfoRow(
    label: String,
    value: String?,
    modifier: Modifier = Modifier,
    mono: Boolean = false,
    emphasize: Boolean = false,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.42f),
        )
        Text(
            text = value ?: "—",
            style = if (mono) {
                MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
            } else {
                MaterialTheme.typography.bodySmall
            },
            fontWeight = if (emphasize) FontWeight.SemiBold else FontWeight.Normal,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(0.58f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
        )
    }
}

@Composable
fun CopyIconButton(value: String, modifier: Modifier = Modifier) {
    val clipboard = LocalClipboardManager.current
    IconButton(onClick = { clipboard.setText(AnnotatedString(value)) }, modifier = modifier.size(28.dp)) {
        Icon(
            imageVector = Icons.Filled.ContentCopy,
            contentDescription = stringResource(R.string.action_copy),
            modifier = Modifier.size(16.dp),
        )
    }
}

@Composable
fun StatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    accent: Color? = null,
) {
    ElevatedCard(modifier = modifier) {
        Column(Modifier.padding(10.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                color = accent ?: MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                )
            }
        }
    }
}

@Composable
fun AdviceRow(
    item: AdviceItem,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val tone = toneOf(item.severity)
    val icon = when (item.severity) {
        AdviceSeverity.CRITICAL -> Icons.Filled.Error
        AdviceSeverity.WARNING -> Icons.Filled.Warning
        AdviceSeverity.INFO -> Icons.Filled.Info
        AdviceSeverity.POSITIVE -> Icons.Filled.CheckCircle
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(toneColor(tone).copy(alpha = 0.10f), RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = adviceSeverityLabel(item.severity),
            tint = toneColor(tone),
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(adviceText(item), style = MaterialTheme.typography.bodySmall)
            val bssid = item.params[ScoringKeys.BSSID]
            if (!bssid.isNullOrBlank()) {
                Text(
                    text = bssid,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }
        if (onClick != null) {
            TextButton(onClick = onClick) {
                Text(stringResource(R.string.action_details), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
fun EmptyState(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(42.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
        }
        Text(title, style = MaterialTheme.typography.titleSmall, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(12.dp))
            FilledTonalButton(onClick = onAction) { Text(actionLabel) }
        }
    }
}

@Composable
fun NoticeCard(
    text: String,
    tone: Tone,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(toneColor(tone).copy(alpha = 0.12f), RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (tone == Tone.GOOD) Icons.Filled.CheckCircle else Icons.Filled.Warning,
            contentDescription = null,
            tint = toneColor(tone),
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f),
        )
        if (actionLabel != null && onAction != null) {
            TextButton(onClick = onAction) { Text(actionLabel, style = MaterialTheme.typography.labelMedium) }
        }
    }
}

@Composable
fun LabeledSwitch(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

@Composable
fun SliderRow(
    title: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    valueLabel: String,
    steps: Int = 0,
) {
    Column(modifier = modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(
                text = valueLabel,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange,
            steps = steps,
        )
    }
}

@Composable
fun <T> ChoiceRow(
    title: String,
    options: List<T>,
    selected: T,
    labelFor: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(title, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            options.forEach { option ->
                FilterChip(
                    selected = option == selected,
                    onClick = { onSelect(option) },
                    label = { Text(labelFor(option)) },
                )
            }
        }
    }
}

@Composable
fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    leadingIcon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    singleLine: Boolean = true,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        placeholder = { Text(placeholder, style = MaterialTheme.typography.bodySmall) },
        leadingIcon = leadingIcon?.let { { Icon(it, contentDescription = null, modifier = Modifier.size(18.dp)) } },
        textStyle = MaterialTheme.typography.bodySmall,
        singleLine = singleLine,
    )
}

@Composable
fun ProgressBar(fraction: Float, modifier: Modifier = Modifier, label: String? = null) {
    Column(modifier = modifier.fillMaxWidth()) {
        LinearProgressIndicator(
            progress = { fraction.coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(6.dp),
        )
        if (!label.isNullOrBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(label, style = MaterialTheme.typography.labelSmall)
        }
    }
}

/** Score dial: a 3/4 arc filled according to a 0..100 score. */
@Composable
fun GradeRing(
    score: Int,
    grade: ScoreGrade,
    modifier: Modifier = Modifier,
    label: String? = null,
) {
    val color = when (grade) {
        ScoreGrade.A -> MaterialTheme.colorScheme.primary
        ScoreGrade.B -> MaterialTheme.colorScheme.secondary
        ScoreGrade.C -> MaterialTheme.colorScheme.tertiary
        ScoreGrade.D -> MaterialTheme.colorScheme.error.copy(alpha = 0.8f)
        ScoreGrade.E -> MaterialTheme.colorScheme.error
    }
    Box(modifier = modifier.size(96.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(96.dp)) {
            val stroke = 10.dp.toPx()
            val inset = stroke / 2
            val arcSize = Size(size.width - stroke, size.height - stroke)
            drawArc(
                color = color.copy(alpha = 0.18f),
                startAngle = 135f,
                sweepAngle = 270f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
            drawArc(
                color = color,
                startAngle = 135f,
                sweepAngle = 270f * (score.coerceIn(0, 100) / 100f),
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("$score", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = color)
            Text(
                label ?: grade.name,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
