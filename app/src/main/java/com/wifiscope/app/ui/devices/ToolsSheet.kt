@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.wifiscope.app.ui.devices

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.wifiscope.app.R
import com.wifiscope.app.data.NetworkContext
import com.wifiscope.app.data.Subnet
import com.wifiscope.app.data.UiText
import com.wifiscope.app.ui.components.InfoRow
import com.wifiscope.app.ui.components.NoticeCard
import com.wifiscope.app.ui.components.Tone
import java.util.Locale

enum class NetworkTool(val titleRes: Int) {
    PING(R.string.tools_tab_ping),
    TRACEROUTE(R.string.tools_tab_traceroute),
    WAKE_ON_LAN(R.string.tools_tab_wol),
    SPEED(R.string.tools_tab_speed),
}

/** What the sheet opens with. */
data class ToolRequest(val tool: NetworkTool, val host: String = "", val mac: String = "")

@Composable
internal fun resolve(text: UiText): String = stringResource(text.resId, *text.args.toTypedArray())

@Composable
fun ToolsSheet(request: ToolRequest, network: NetworkContext?, onDismiss: () -> Unit) {
    val model: ToolsViewModel = viewModel()
    val state by model.state.collectAsStateWithLifecycle()
    var tool by remember(request) { mutableStateOf(request.tool) }
    var host by remember(request) { mutableStateOf(request.host) }
    var mac by remember(request) { mutableStateOf(request.mac) }
    var count by remember(request) { mutableStateOf("4") }
    val close = {
        model.reset()
        onDismiss()
    }

    ModalBottomSheet(
        onDismissRequest = close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(R.string.tools_title), style = MaterialTheme.typography.titleMedium)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                NetworkTool.entries.forEach { entry ->
                    FilterChip(
                        selected = tool == entry,
                        onClick = {
                            if (tool != entry) {
                                model.reset()
                                tool = entry
                            }
                        },
                        label = { Text(stringResource(entry.titleRes)) },
                    )
                }
            }

            if (tool == NetworkTool.PING || tool == NetworkTool.TRACEROUTE) {
                ToolField(host, R.string.tools_host) { host = it }
            }
            if (tool == NetworkTool.PING) {
                ToolField(count, R.string.tools_count, KeyboardType.Number) { count = it.filter(Char::isDigit).take(3) }
            }
            if (tool == NetworkTool.WAKE_ON_LAN) {
                ToolField(mac, R.string.tools_mac) { mac = it }
                Text(stringResource(R.string.tools_wol_hint), style = MaterialTheme.typography.bodySmall)
            }
            if (tool == NetworkTool.SPEED) {
                NoticeCard(text = stringResource(R.string.tools_speed_data_notice), tone = Tone.WARNING)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    enabled = !state.running,
                    onClick = {
                        when (tool) {
                            NetworkTool.PING -> model.ping(host, count.toIntOrNull() ?: 4)
                            NetworkTool.TRACEROUTE -> model.traceroute(host)
                            NetworkTool.WAKE_ON_LAN -> model.wake(mac, broadcastTargets(network))
                            NetworkTool.SPEED -> model.speedTest()
                        }
                    },
                ) {
                    Text(stringResource(if (tool == NetworkTool.WAKE_ON_LAN) R.string.tools_wake else R.string.tools_start))
                }
                if (state.running) {
                    OutlinedButton(onClick = { model.cancel() }) { Text(stringResource(R.string.action_cancel)) }
                }
            }

            if (state.running) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                state.speedStage?.let { Text(stringResource(it), style = MaterialTheme.typography.labelSmall) }
            }
            state.error?.let { NoticeCard(text = resolve(it), tone = Tone.WARNING) }
            ToolResults(tool, state)
        }
    }
}

@Composable
private fun ToolResults(tool: NetworkTool, state: ToolsState) {
    val mono = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
    when (tool) {
        NetworkTool.PING -> {
            state.replies.forEachIndexed { index, time ->
                Text(stringResource(R.string.tools_ping_reply, index + 1, decimal(time)), style = mono)
            }
            state.summary?.let { s ->
                Text(stringResource(R.string.tools_ping_summary, s.sent, s.received, s.lossPercent))
                val min = s.minMs
                val avg = s.avgMs
                val max = s.maxMs
                if (min != null && avg != null && max != null) {
                    Text(stringResource(R.string.tools_ping_rtt, decimal(min), decimal(avg), decimal(max)))
                }
            }
        }

        NetworkTool.TRACEROUTE -> {
            state.hops.forEach { hop ->
                val time = hop.timeMs
                val address = hop.address
                val detail = when {
                    address == null -> "*"
                    time == null -> address
                    hop.reached -> "$address  ${decimal(time)} ms"
                    else -> "$address  ~${decimal(time)} ms"
                }
                Text("${hop.ttl}  $detail", style = mono)
            }
            if (state.hops.isNotEmpty()) {
                Text(stringResource(R.string.tools_trace_note), style = MaterialTheme.typography.labelSmall)
            }
        }

        NetworkTool.WAKE_ON_LAN -> if (state.wolSent) Text(stringResource(R.string.tools_wol_sent))

        NetworkTool.SPEED -> {
            state.latencyMs?.let { InfoRow(stringResource(R.string.tools_latency), "${decimal(it)} ms") }
            state.downloadMbps?.let { InfoRow(stringResource(R.string.tools_download), "${decimal(it)} Mbps") }
            state.uploadMbps?.let { InfoRow(stringResource(R.string.tools_upload), "${decimal(it)} Mbps") }
        }
    }
}

@Composable
private fun ToolField(
    value: String,
    labelRes: Int,
    keyboard: KeyboardType = KeyboardType.Ascii,
    onChange: (String) -> Unit,
) {
    TextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        label = { Text(stringResource(labelRes)) },
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        modifier = Modifier.fillMaxWidth(),
    )
}

private fun decimal(value: Double): String = String.format(Locale.getDefault(), "%.1f", value)

/** Limited broadcast plus the subnet's directed broadcast address. */
private fun broadcastTargets(network: NetworkContext?): List<String> {
    val ip = network?.localIp
    val directed = if (ip == null) null else Subnet.broadcastAddress(ip, network.prefixLength ?: 24)
    return listOfNotNull("255.255.255.255", directed)
}
