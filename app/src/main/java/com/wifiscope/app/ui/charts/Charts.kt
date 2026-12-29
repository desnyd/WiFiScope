@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.wifiscope.app.ui.charts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.wifiscope.app.core.WifiChannels
import com.wifiscope.app.data.model.AccessPoint
import com.wifiscope.app.data.model.Band
import com.wifiscope.app.data.model.ChannelLoad
import com.wifiscope.app.data.model.SignalSample
import com.wifiscope.app.ui.theme.LocalSignalColors
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Hand drawn charts (no third party chart library):
 *  * [ChannelGraph]  - frequency on the X axis, one bar per BSS spanning its occupied spectrum,
 *    height = RSSI. Mirrors the WiFi Analyzer channel graph, including DFS shading and the
 *    highlighted best channel.
 *  * [ChannelLoadBars] - per channel interference load, used by the channel table.
 *  * [SignalTimeChart] - RSSI over time for the selected BSSIDs.
 */

private val SERIES_COLORS = listOf(
    Color(0xFF3D5AFE), Color(0xFF00BFA5), Color(0xFFFF6D00), Color(0xFFC2185B),
    Color(0xFF7CB342), Color(0xFF8E24AA), Color(0xFF00ACC1), Color(0xFFFFD600),
    Color(0xFF6D4C41), Color(0xFF546E7A),
)

/** Stable colour for a BSSID so a network keeps its colour across scans and charts. */
fun seriesColorFor(key: String): Color {
    val index = (key.hashCode() % SERIES_COLORS.size + SERIES_COLORS.size) % SERIES_COLORS.size
    return SERIES_COLORS[index]
}

@Composable
fun ChannelGraph(
    accessPoints: List<AccessPoint>,
    band: Band,
    minRssi: Int,
    maxRssi: Int,
    showGrid: Boolean,
    showDfs: Boolean,
    bestChannel: Int,
    highlightChannels: List<Int>,
    modifier: Modifier = Modifier,
    onApClick: (AccessPoint) -> Unit = {},
) {
    val gridColor = LocalSignalColors.current.grid
    val axisColor = MaterialTheme.colorScheme.onSurfaceVariant
    val highlightColor = MaterialTheme.colorScheme.primary
    val dfsColor = LocalSignalColors.current.dfs
    val connectedColor = LocalSignalColors.current.connected
    val density = LocalDensity.current
    val labelPaint = rememberPaint(axisColor, density.density, 9f)
    val range = remember(band, accessPoints, bestChannel) { frequencyBounds(band, accessPoints, bestChannel) }
    val lowRssi = minOf(minRssi, maxRssi - 10)
    val highRssi = maxOf(maxRssi, lowRssi + 10)
    val visible = remember(accessPoints, band) { accessPoints.filter { it.band == band } }
    // `dp.toPx()` needs a Density, and DrawScope is not in scope yet here.
    val axisLabelWidthPx = with(density) { 34.dp.toPx() }
    // MaterialTheme is not readable from inside DrawScope, so hoist the colour out.
    val highlightFill = MaterialTheme.colorScheme.error

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val canvasWidthPx = with(density) { maxWidth.toPx() }
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(visible, canvasWidthPx, range, axisLabelWidthPx) {
                    detectTapGestures { position ->
                        val tapped = nearestAccessPoint(
                            accessPoints = visible,
                            tapX = position.x,
                            canvasWidthPx = canvasWidthPx,
                            axisLabelWidthPx = axisLabelWidthPx,
                            range = range,
                        )
                        tapped?.let(onApClick)
                    }
                },
        ) {
        val chartWidth = size.width
        val chartHeight = size.height
        val axisLabelWidth = axisLabelWidthPx
        val plotWidth = (chartWidth - axisLabelWidth).coerceAtLeast(1f)
        val plotHeight = (chartHeight - 18.dp.toPx()).coerceAtLeast(1f)

        fun xOf(frequencyMHz: Int): Float {
            val fraction = (frequencyMHz - range.first).toFloat() / (range.second - range.first).toFloat()
            return axisLabelWidth + fraction * plotWidth
        }

        fun yOf(rssi: Int): Float {
            val clamped = rssi.coerceIn(lowRssi, highRssi)
            val fraction = (clamped - lowRssi).toFloat() / (highRssi - lowRssi).toFloat()
            return plotHeight * (1f - fraction)
        }

        // Plot background
        drawRect(
            color = Color(0x0A888888),
            topLeft = Offset(axisLabelWidth, 0f),
            size = Size(plotWidth, plotHeight),
        )

        // DFS shading
        if (showDfs && band == Band.FIVE_GHZ) {
            WifiChannels.channelsIn(Band.FIVE_GHZ)
                .filter { WifiChannels.isDfsChannel(it) }
                .forEach { channel ->
                    val frequency = WifiChannels.frequencyOf(channel, Band.FIVE_GHZ)
                    if (frequency !in range.first..range.second) return@forEach
                    val x = xOf(frequency)
                    val slotWidth = (20f / (range.second - range.first)) * plotWidth
                    drawRect(color = dfsColor, topLeft = Offset(x - slotWidth / 2f, 0f), size = Size(slotWidth, plotHeight))
                }
        }

        // Highlighted / best channels
        val slotWidthPx = (20f / (range.second - range.first)) * plotWidth
        highlightChannels.forEach { channel ->
            val frequency = WifiChannels.frequencyOf(channel, band)
            if (frequency !in range.first..range.second) return@forEach
            val x = xOf(frequency)
            drawRect(
                color = highlightFill.copy(alpha = 0.10f),
                topLeft = Offset(x - slotWidthPx / 2f, 0f),
                size = Size(slotWidthPx, plotHeight),
            )
        }
        if (bestChannel != 0) {
            val bestFrequency = WifiChannels.frequencyOf(bestChannel, band)
            if (bestFrequency in range.first..range.second) {
                val x = xOf(bestFrequency)
                drawRect(
                    color = highlightColor.copy(alpha = 0.16f),
                    topLeft = Offset(x - slotWidthPx / 2f, 0f),
                    size = Size(slotWidthPx, plotHeight),
                )
                drawLine(
                    color = highlightColor,
                    start = Offset(x, 0f),
                    end = Offset(x, plotHeight),
                    strokeWidth = 1.5.dp.toPx(),
                )
            }
        }

        // Horizontal RSSI grid + labels
        if (showGrid) {
            var value = lowRssi
            while (value <= highRssi) {
                val y = yOf(value)
                drawLine(
                    color = gridColor,
                    start = Offset(axisLabelWidth, y),
                    end = Offset(chartWidth, y),
                    strokeWidth = 1f,
                )
                drawContext.canvas.nativeCanvas.drawText(
                    "$value",
                    axisLabelWidth - 4.dp.toPx() - labelPaint.measureText("$value"),
                    y + labelPaint.textSize / 3f,
                    labelPaint,
                )
                value += 10
            }
        }

        // One bar per BSS spanning its occupied spectrum
        // (80+80 MHz has two separate blocks).
        visible.sortedByDescending { it.width.mhz }.flatMap { ap ->
            ap.spectrumSegments.map { (center, width) -> Triple(ap, center - width.mhz / 2, center + width.mhz / 2) }
        }.forEach { (ap, low, high) ->
            if (high <= range.first || low >= range.second) return@forEach
            val left = xOf(low.coerceAtLeast(range.first))
            val right = xOf(high.coerceAtMost(range.second))
            val barWidth = (right - left).coerceAtLeast(3f)
            val top = yOf(ap.rssi)
            val color = if (ap.isCurrentNetwork) connectedColor else seriesColorFor(ap.bssid)
            drawRoundRect(
                color = color.copy(alpha = if (ap.isCurrentNetwork) 0.75f else 0.5f),
                topLeft = Offset(left, top),
                size = Size(barWidth, plotHeight - top),
                cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                style = Fill,
            )
            drawRoundRect(
                color = color,
                topLeft = Offset(left, top),
                size = Size(barWidth, plotHeight - top),
                cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                style = Stroke(width = 1.dp.toPx()),
            )
        }

        // Channel ticks on the X axis
        val channels = WifiChannels.channelsIn(band)
            .filter { WifiChannels.frequencyOf(it, band) in range.first..range.second }
        // About ten labels, whatever part of the band is visible.
        val step = if (band == Band.TWO_GHZ) 1 else ((channels.size + 9) / 10).coerceAtLeast(1)
        channels.filterIndexed { index, _ -> index % step == 0 }.forEach { channel ->
            val frequency = WifiChannels.frequencyOf(channel, band)
            if (frequency !in range.first..range.second) return@forEach
            val x = xOf(frequency)
            drawLine(
                color = gridColor,
                start = Offset(x, plotHeight),
                end = Offset(x, plotHeight + 4.dp.toPx()),
                strokeWidth = 1f,
            )
            drawContext.canvas.nativeCanvas.drawText(
                channel.toString(),
                x - labelPaint.measureText(channel.toString()) / 2f,
                plotHeight + 16.dp.toPx(),
                labelPaint,
            )
        }
    }
    }
}

@Composable
fun ChannelLoadBars(
    loads: List<ChannelLoad>,
    bestChannel: Int,
    modifier: Modifier = Modifier,
) {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val error = MaterialTheme.colorScheme.error
    val axisColor = MaterialTheme.colorScheme.onSurfaceVariant
    val density = LocalDensity.current
    val labelPaint = rememberPaint(axisColor, density.density, 8f)
    val candidates = remember(loads) { loads.ifEmpty { emptyList() } }
    val maxLoad = remember(candidates) { (candidates.maxOfOrNull { it.load } ?: 1.0).coerceAtLeast(0.2) }

    Canvas(modifier = modifier.fillMaxWidth().height(200.dp)) {
        if (candidates.isEmpty()) return@Canvas
        val axisLabelWidth = 30.dp.toPx()
        val plotWidth = (size.width - axisLabelWidth).coerceAtLeast(1f)
        val plotHeight = (size.height - 18.dp.toPx()).coerceAtLeast(1f)
        val slot = plotWidth / candidates.size
        val barWidth = (slot * 0.72f).coerceAtLeast(2f)
        val labelStep = (candidates.size + 15) / 16

        drawLine(
            color = axisColor.copy(alpha = 0.4f),
            start = Offset(axisLabelWidth, plotHeight),
            end = Offset(size.width, plotHeight),
            strokeWidth = 1f,
        )

        candidates.forEachIndexed { index, entry ->
            val height = plotHeight * (entry.load / maxLoad).toFloat().coerceIn(0f, 1f)
            val left = axisLabelWidth + index * slot + (slot - barWidth) / 2f
            val color = when {
                entry.channel == bestChannel -> primary
                entry.load >= 1.0 -> error
                else -> secondary
            }
            drawRect(
                color = color.copy(alpha = if (entry.candidate) 0.85f else 0.35f),
                topLeft = Offset(left, plotHeight - height),
                size = Size(barWidth, height.coerceAtLeast(1f)),
            )
            if (index % labelStep == 0) {
                drawContext.canvas.nativeCanvas.drawText(
                    entry.channel.toString(),
                    left + barWidth / 2f - labelPaint.measureText(entry.channel.toString()) / 2f,
                    plotHeight + 14.dp.toPx(),
                    labelPaint,
                )
            }
        }

        drawContext.canvas.nativeCanvas.drawText(
            "%.2f".format(maxLoad),
            2f,
            10.dp.toPx(),
            labelPaint,
        )
    }
}

data class LabeledSeries(
    val key: String,
    val label: String,
    val color: Color,
    val samples: List<SignalSample>,
    val connected: Boolean = false,
)

@Composable
fun SignalTimeChart(
    series: List<LabeledSeries>,
    minRssi: Int,
    maxRssi: Int,
    windowMillis: Long,
    showGrid: Boolean,
    modifier: Modifier = Modifier,
) {
    val gridColor = LocalSignalColors.current.grid
    val axisColor = MaterialTheme.colorScheme.onSurfaceVariant
    val density = LocalDensity.current
    val labelPaint = rememberPaint(axisColor, density.density, 9f)
    val lowRssi = minOf(minRssi, maxRssi - 10)
    val highRssi = maxOf(maxRssi, lowRssi + 10)
    val now = remember(series, windowMillis) { System.currentTimeMillis() }
    val window = windowMillis.coerceAtLeast(30_000L)

    Canvas(modifier = modifier.fillMaxWidth().height(300.dp)) {
        val axisLabelWidth = 34.dp.toPx()
        val plotWidth = (size.width - axisLabelWidth).coerceAtLeast(1f)
        val plotHeight = (size.height - 18.dp.toPx()).coerceAtLeast(1f)
        val startMs = now - window

        fun xOf(epochMs: Long): Float {
            val fraction = (epochMs - startMs).toFloat() / window.toFloat()
            return axisLabelWidth + fraction.coerceIn(0f, 1f) * plotWidth
        }

        fun yOf(rssi: Int): Float {
            val clamped = rssi.coerceIn(lowRssi, highRssi)
            val fraction = (clamped - lowRssi).toFloat() / (highRssi - lowRssi).toFloat()
            return plotHeight * (1f - fraction)
        }

        drawRect(
            color = Color(0x0A888888),
            topLeft = Offset(axisLabelWidth, 0f),
            size = Size(plotWidth, plotHeight),
        )

        if (showGrid) {
            var value = lowRssi
            while (value <= highRssi) {
                val y = yOf(value)
                drawLine(color = gridColor, start = Offset(axisLabelWidth, y), end = Offset(size.width, y), strokeWidth = 1f)
                drawContext.canvas.nativeCanvas.drawText(
                    "$value",
                    axisLabelWidth - 4.dp.toPx() - labelPaint.measureText("$value"),
                    y + labelPaint.textSize / 3f,
                    labelPaint,
                )
                value += 10
            }
            // Time grid every minute-ish: five divisions
            for (division in 0..5) {
                val x = axisLabelWidth + plotWidth * division / 5f
                drawLine(color = gridColor, start = Offset(x, 0f), end = Offset(x, plotHeight), strokeWidth = 1f)
                val secondsAgo = (window / 1000L) * (5 - division) / 5L
                val label = when {
                    secondsAgo == 0L -> "0"
                    secondsAgo % 60L == 0L -> "-${secondsAgo / 60L}m"
                    else -> "-${secondsAgo}s"
                }
                val labelWidth = labelPaint.measureText(label)
                drawContext.canvas.nativeCanvas.drawText(
                    label,
                    (x - labelWidth / 2f).coerceAtMost(size.width - labelWidth),
                    plotHeight + 14.dp.toPx(),
                    labelPaint,
                )
            }
        }

        series.forEach { entry ->
            val points = entry.samples.filter { it.epochMs >= startMs }
            if (points.size < 2) {
                // Single sample: draw a marker so the user sees the series is alive.
                points.firstOrNull()?.let { sample ->
                    drawCircle(color = entry.color, radius = 4.dp.toPx(), center = Offset(xOf(sample.epochMs), yOf(sample.rssi)))
                }
                return@forEach
            }
            val path = Path()
            points.forEachIndexed { index, sample ->
                val point = Offset(xOf(sample.epochMs), yOf(sample.rssi))
                if (index == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
            }
            drawPath(
                path = path,
                color = entry.color.copy(alpha = 0.9f),
                style = Stroke(width = if (entry.connected) 3.dp.toPx() else 2.dp.toPx(), cap = StrokeCap.Round),
            )
            points.lastOrNull()?.let { last ->
                drawCircle(color = entry.color, radius = 3.5.dp.toPx(), center = Offset(xOf(last.epochMs), yOf(last.rssi)))
            }
        }
    }
}

// region helpers

@Composable
private fun rememberPaint(color: Color, density: Float, textSizeSp: Float): android.graphics.Paint =
    remember(color, density, textSizeSp) {
        android.graphics.Paint().apply {
            isAntiAlias = true
            this.color = color.copy(alpha = 0.9f).toArgb()
            textSize = textSizeSp * density
        }
    }

private fun frequencyBounds(band: Band, accessPoints: List<AccessPoint>, bestChannel: Int): Pair<Int, Int> {
    val visible = accessPoints.filter { it.band == band }
    // The recommended channel is highlighted, so it has to be inside the plotted range too.
    val best = WifiChannels.frequencyOf(bestChannel, band).takeIf { it != 0 && visible.isNotEmpty() }
    val lowest = listOfNotNull(visible.minOfOrNull { it.occupiedLowMHz }, best?.minus(10)).minOrNull()
    val highest = listOfNotNull(visible.maxOfOrNull { it.occupiedHighMHz }, best?.plus(10)).maxOrNull()
    return when (band) {
        Band.TWO_GHZ -> 2400 to 2495
        Band.FIVE_GHZ -> {
            val low = (lowest ?: 5170) - 10
            val high = (highest ?: 5850) + 10
            maxOf(5150, low).coerceAtMost(5200) to minOf(5925, high).coerceAtLeast(5300)
        }

        Band.SIX_GHZ -> {
            val low = (lowest ?: 5955) - 10
            val high = (highest ?: 7115) + 10
            maxOf(5925, low).coerceAtMost(7085) to minOf(7125, high).coerceAtLeast(6100)
        }

        Band.UNKNOWN -> 0 to 1
    }
}

private fun nearestAccessPoint(
    accessPoints: List<AccessPoint>,
    tapX: Float,
    canvasWidthPx: Float,
    axisLabelWidthPx: Float,
    range: Pair<Int, Int>,
): AccessPoint? {
    if (accessPoints.isEmpty()) return null
    val plotWidth = canvasWidthPx - axisLabelWidthPx
    if (plotWidth <= 0f) return null
    val fraction = ((tapX - axisLabelWidthPx) / plotWidth).coerceIn(0f, 1f)
    val frequency = range.first + (fraction * (range.second - range.first)).roundToInt()
    // Prefer the narrowest BSS containing the tapped frequency so overlapping wide channels
    // do not swallow every tap.
    return accessPoints
        .filter { frequency in it.occupiedLowMHz..it.occupiedHighMHz }
        .minByOrNull { it.width.mhz }
        ?: accessPoints.minByOrNull { abs(it.occupiedLowMHz - frequency) + abs(it.occupiedHighMHz - frequency) }
}

// endregion
