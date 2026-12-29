package com.wifiscope.app.ui.devices

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.wifiscope.app.R
import com.wifiscope.app.data.UiText
import com.wifiscope.app.data.tools.PingParser
import com.wifiscope.app.data.tools.PingSummary
import com.wifiscope.app.data.tools.SpeedTest
import com.wifiscope.app.data.tools.SystemPing
import com.wifiscope.app.data.tools.TraceHop
import com.wifiscope.app.data.tools.WakeOnLan
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch

data class ToolsState(
    val running: Boolean = false,
    val error: UiText? = null,
    val replies: List<Double> = emptyList(),
    val summary: PingSummary? = null,
    val hops: List<TraceHop> = emptyList(),
    val wolSent: Boolean = false,
    val speedStage: Int? = null,
    val latencyMs: Double? = null,
    val downloadMbps: Double? = null,
    val uploadMbps: Double? = null,
)

/** Runs one network tool at a time; starting another one (or closing the sheet) cancels it. */
class ToolsViewModel : ViewModel() {
    private val _state = MutableStateFlow(ToolsState())
    val state: StateFlow<ToolsState> = _state.asStateFlow()
    private var job: Job? = null

    fun reset() {
        job?.cancel()
        job = null
        _state.value = ToolsState()
    }

    fun cancel() {
        job?.cancel()
        job = null
        _state.update { it.copy(running = false, speedStage = null) }
    }

    private fun launchTool(block: suspend (update: ((ToolsState) -> ToolsState) -> Unit) -> Unit) {
        reset()
        _state.value = ToolsState(running = true)
        job = viewModelScope.launch {
            // Output that was already being read when the tool got cancelled must not leak into the next run.
            val self = coroutineContext.job
            try {
                block { change -> if (self.isActive) _state.update(change) }
                _state.update { it.copy(running = false, speedStage = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Closing the socket/process on cancel makes the blocked call fail; that is not an error.
                ensureActive()
                val text = UiText(R.string.tools_failed, listOf(e.message ?: e.javaClass.simpleName))
                _state.update { it.copy(running = false, speedStage = null, error = text) }
            }
        }
    }

    private fun invalid(resId: Int) {
        reset()
        _state.value = ToolsState(error = UiText(resId))
    }

    fun ping(host: String, count: Int) {
        val target = host.trim()
        if (!PingParser.isValidHost(target)) return invalid(R.string.tools_invalid_host)
        launchTool { update ->
            val summary = SystemPing.ping(target, count.coerceIn(1, 100)) { time ->
                update { it.copy(replies = it.replies + time) }
            }
            update { it.copy(summary = summary) }
        }
    }

    fun traceroute(host: String) {
        val target = host.trim()
        if (!PingParser.isValidHost(target)) return invalid(R.string.tools_invalid_host)
        launchTool { update ->
            SystemPing.traceroute(target) { hop -> update { it.copy(hops = it.hops + hop) } }
        }
    }

    fun wake(macText: String, targets: List<String>) {
        val mac = WakeOnLan.parseMac(macText) ?: return invalid(R.string.tools_invalid_mac)
        launchTool {
            WakeOnLan.send(mac, targets)
            _state.update { it.copy(wolSent = true) }
        }
    }

    fun speedTest() {
        launchTool {
            _state.update { it.copy(speedStage = R.string.tools_speed_latency_stage) }
            val latency = SpeedTest.latencyMs()
            _state.update { it.copy(latencyMs = latency, speedStage = R.string.tools_speed_download_stage) }
            val down = SpeedTest.downloadMbps()
            _state.update { it.copy(downloadMbps = down, speedStage = R.string.tools_speed_upload_stage) }
            val up = SpeedTest.uploadMbps()
            _state.update { it.copy(uploadMbps = up) }
        }
    }
}
