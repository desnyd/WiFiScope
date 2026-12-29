package com.wifiscope.app.data

import android.content.Context
import android.util.Log
import com.wifiscope.app.data.model.HistoryRecord
import com.wifiscope.app.data.model.ScanSnapshot
import com.wifiscope.app.data.model.SignalSample
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/**
 * Rolling RSSI history per BSSID, kept in memory and (optionally) persisted as JSON so the
 * time-graph survives an app restart within the retention window.
 *
 * Limits come from [Settings]: at most [Settings.maxTrackedBssids] BSSIDs,
 * [Settings.maxSamplesPerBssid] samples each, older than [Settings.retentionMinutes] dropped.
 */
class HistoryStore(
    context: Context,
    private val settings: SettingsRepository,
) {

    private val file = File(context.applicationContext.filesDir, "history/signal-history.json")
    private val lock = ReentrantReadWriteLock()
    /** Serialises access to [file]; always taken before [lock]. */
    private val fileLock = Any()
    private val series = LinkedHashMap<String, ArrayDeque<SignalSample>>()

    fun record(snapshot: ScanSnapshot) {
        if (snapshot.accessPoints.isEmpty()) return
        val config = settings.current
        lock.write {
            val now = snapshot.epochMs
            snapshot.accessPoints.forEach { ap ->
                val deque = series.getOrPut(ap.bssid) { ArrayDeque() }
                deque.addLast(SignalSample(now, ap.rssi))
                while (deque.size > config.maxSamplesPerBssid) deque.removeFirst()
            }
            trim(now, config)
        }
    }

    private fun trim(now: Long, config: Settings) {
        val cutoff = now - config.retentionMinutes * 60_000L
        val iterator = series.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            val deque = entry.value
            while (deque.isNotEmpty() && deque.first().epochMs < cutoff) deque.removeFirst()
            if (deque.isEmpty()) iterator.remove()
        }
        if (series.size <= config.maxTrackedBssids) return
        // Drop the BSSIDs whose most recent sample is oldest. All networks of one scan share a
        // timestamp, so ties keep the plotted and then the strongest ones instead of the first seen.
        val byRecency = series.entries.sortedWith(
            compareByDescending<Map.Entry<String, ArrayDeque<SignalSample>>> { it.key in config.selectedBssids }
                .thenByDescending { it.value.lastOrNull()?.epochMs ?: 0L }
                .thenByDescending { it.value.lastOrNull()?.rssi ?: Int.MIN_VALUE },
        )
        val doomed = byRecency.drop(config.maxTrackedBssids).map { it.key }
        doomed.forEach { series.remove(it) }
    }

    fun samplesOf(bssid: String, windowMillis: Long? = null): List<SignalSample> = lock.read {
        val samples = series[bssid]?.toList() ?: emptyList()
        if (windowMillis == null) samples else {
            val cutoff = System.currentTimeMillis() - windowMillis
            samples.filter { it.epochMs >= cutoff }
        }
    }

    fun all(windowMillis: Long? = null): Map<String, List<SignalSample>> = lock.read {
        val cutoff = if (windowMillis == null) 0L else System.currentTimeMillis() - windowMillis
        series.mapNotNull { (bssid, deque) ->
            val filtered = deque.filter { it.epochMs >= cutoff }
            if (filtered.isEmpty()) null else bssid to filtered
        }.toMap()
    }

    fun latestOf(bssid: String): SignalSample? = lock.read { series[bssid]?.lastOrNull() }

    fun trackedCount(): Int = lock.read { series.size }

    fun sampleCount(): Int = lock.read { series.values.sumOf { it.size } }

    /** Whole-environment history, one entry per scan cycle (used by the CSV history export). */
    fun records(windowMillis: Long): List<HistoryRecord> = lock.read {
        val cutoff = System.currentTimeMillis() - windowMillis
        val timestamps = series.values
            .flatMap { deque -> deque.filter { it.epochMs >= cutoff }.map { it.epochMs } }
            .distinct()
            .sorted()
        timestamps.mapNotNull { ts ->
            val values = series.mapNotNull { (bssid, deque) ->
                deque.firstOrNull { it.epochMs == ts }?.let { bssid to it.rssi }
            }.toMap()
            if (values.isEmpty()) null else HistoryRecord(ts, values)
        }
    }

    fun clear() {
        synchronized(fileLock) {
            lock.write { series.clear() }
            runCatching { file.delete() }
        }
    }

    // region persistence

    fun persist() = synchronized(fileLock) { persistLocked() }

    private fun persistLocked() {
        if (!settings.current.persistHistory) {
            runCatching { file.delete() }
            return
        }
        val payload = lock.read {
            JSONObject().apply {
                put(KEY_VERSION, 1)
                put(KEY_SAVED_AT, System.currentTimeMillis())
                put(KEY_SERIES, JSONObject().apply {
                    series.forEach { (bssid, deque) ->
                        put(
                            bssid,
                            JSONArray().apply {
                                deque.forEach { sample ->
                                    put(
                                        JSONArray()
                                            .put(sample.epochMs)
                                            .put(sample.rssi),
                                    )
                                }
                            },
                        )
                    }
                })
            }.toString()
        }
        runCatching {
            file.parentFile?.mkdirs()
            // Rename is atomic: a killed process must not leave half a JSON document behind.
            val temp = File(file.path + ".tmp")
            temp.writeText(payload)
            if (!temp.renameTo(file)) throw IOException("rename failed")
        }.onFailure { Log.w(TAG, "history persist failed", it) }
    }

    fun load() = synchronized(fileLock) { loadLocked() }

    private fun loadLocked() {
        if (!file.isFile || !settings.current.persistHistory) return
        runCatching {
            val root = JSONObject(file.readText())
            val seriesObject = root.optJSONObject(KEY_SERIES) ?: return@runCatching
            val loaded = LinkedHashMap<String, ArrayDeque<SignalSample>>()
            seriesObject.keys().forEach { bssid ->
                val array = seriesObject.optJSONArray(bssid) ?: return@forEach
                val deque = ArrayDeque<SignalSample>()
                for (i in 0 until array.length()) {
                    val pair = array.optJSONArray(i) ?: continue
                    if (pair.length() < 2) continue
                    deque.addLast(SignalSample(pair.getLong(0), pair.getInt(1)))
                }
                if (deque.isNotEmpty()) loaded[bssid] = deque
            }
            lock.write {
                // Loading runs in the background, so the first scan may already be recorded.
                series.forEach { (bssid, recent) ->
                    val deque = loaded.getOrPut(bssid) { ArrayDeque() }
                    recent.forEach { sample -> deque.addLast(sample) }
                }
                series.clear()
                series.putAll(loaded)
                trim(System.currentTimeMillis(), settings.current)
            }
            Log.i(TAG, "history loaded: ${loaded.size} BSSIDs")
        }.onFailure {
            Log.w(TAG, "history load failed, starting fresh", it)
        }
    }

    // endregion

    private companion object {
        const val TAG = "HistoryStore"
        const val KEY_VERSION = "v"
        const val KEY_SAVED_AT = "savedAt"
        const val KEY_SERIES = "series"
    }
}
