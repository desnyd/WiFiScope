package com.wifiscope.app.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.ScanResult
import android.net.wifi.SupplicantState
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import com.wifiscope.app.core.CapabilityParser
import com.wifiscope.app.core.OuiRepository
import com.wifiscope.app.core.ScanThrottler
import com.wifiscope.app.core.RssiSmoother
import com.wifiscope.app.core.WifiChannels
import com.wifiscope.app.core.WifiStandard
import com.wifiscope.app.data.model.AccessPoint
import com.wifiscope.app.data.model.Band
import com.wifiscope.app.data.model.ChannelWidth
import com.wifiscope.app.data.model.ConnectionInfo
import com.wifiscope.app.data.model.ScanPhase
import com.wifiscope.app.data.model.ScanSnapshot
import com.wifiscope.app.data.model.ScanStats
import com.wifiscope.app.data.model.WifiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/**
 * All platform Wi-Fi interaction lives here: triggering a scan within the OS quota, waiting for
 * the result broadcast, turning [ScanResult]s into [AccessPoint]s, and reading the current
 * connection through `ConnectivityManager` (the modern replacement for the scrubbed
 * `WifiInfo` getters).
 *
 * Quota handling (see `core/ScanThrottler`): `startScan()` is deprecated but still the only way to
 * *ask* for a scan on every Android version. When it is refused, `getScanResults()` still returns
 * the previous cache, so the returned [ScanStats] carries whether the data is fresh
 * (`EXTRA_RESULTS_UPDATED`) and the UI marks stale rows instead of pretending they are new.
 */
class WifiRepository(
    context: Context,
    private val settings: SettingsRepository,
    private val ouiRepository: OuiRepository,
) {

    private val appContext = context.applicationContext
    private val wifiManager: WifiManager? =
        appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val connectivityManager: ConnectivityManager? =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    private val mainHandler = Handler(Looper.getMainLooper())

    val throttler = ScanThrottler()
    private val smoother = RssiSmoother()

    data class ScanOutcome(
        val phase: ScanPhase,
        val snapshot: ScanSnapshot?,
        val detail: String? = null,
        /** True only when the platform reported updated results for this cycle. */
        val fresh: Boolean = false,
    )

    data class DeviceCapabilities(
        val hasWifi: Boolean,
        val wifiState: WifiState,
        val is5GHzSupported: Boolean?,
        val is6GHzSupported: Boolean?,
        val scanAlwaysAvailable: Boolean?,
        val scanThrottleEnabled: Boolean?,
        val scanThrottleApiSupported: Boolean,
    )

    // region capability / status

    fun isWifiEnabled(): Boolean = runCatching { wifiManager?.isWifiEnabled == true }.getOrDefault(false)

    fun capabilities(): DeviceCapabilities {
        val manager = wifiManager
        return DeviceCapabilities(
            hasWifi = appContext.packageManager.hasSystemFeature("android.hardware.wifi"),
            wifiState = wifiState(),
            is5GHzSupported = manager?.let { m -> runCatching { m.is5GHzBandSupported }.getOrNull() },
            is6GHzSupported = manager?.let { m ->
                if (Build.VERSION.SDK_INT >= 30) runCatching { m.is6GHzBandSupported }.getOrNull() else null
            },
            scanAlwaysAvailable = manager?.let { m -> runCatching { m.isScanAlwaysAvailable }.getOrNull() },
            scanThrottleEnabled = if (Build.VERSION.SDK_INT >= 30) {
                runCatching { manager?.isScanThrottleEnabled }.getOrNull()
            } else {
                null
            },
            scanThrottleApiSupported = Build.VERSION.SDK_INT >= 30,
        )
    }

    fun wifiState(): WifiState = when (runCatching { wifiManager?.wifiState }.getOrNull()) {
        WifiManager.WIFI_STATE_DISABLED -> WifiState.DISABLED
        WifiManager.WIFI_STATE_DISABLING -> WifiState.DISABLING
        WifiManager.WIFI_STATE_ENABLED -> WifiState.ENABLED
        WifiManager.WIFI_STATE_ENABLING -> WifiState.ENABLING
        else -> WifiState.UNKNOWN
    }

    // endregion

    // region scanning

    /**
     * Performs one scan cycle. Never throws: failures surface as a [ScanPhase] the UI can explain.
     */
    suspend fun scan(): ScanOutcome = withContext(Dispatchers.IO) {
        val startedAt = System.currentTimeMillis()
        val config = settings.current

        if (wifiManager == null) {
            return@withContext outcome(ScanPhase.ERROR, startedAt, null, "no wifi service")
        }
        if (!isWifiEnabled()) {
            return@withContext outcome(ScanPhase.WIFI_DISABLED, startedAt, null, wifiState().name)
        }
        val permissionStatus = permissionStatus(appContext)
        if (!permissionStatus.canScan) {
            return@withContext outcome(ScanPhase.PERMISSION_MISSING, startedAt, null, "nearby/location")
        }
        if (permissionStatus.locationBlocking) {
            return@withContext outcome(ScanPhase.LOCATION_DISABLED, startedAt, null, "location service off")
        }

        smoother.setWindow(
            if (config.smoothing) RssiSmoother.windowForInterval(config.intervalMillis) else 1,
        )

        val overBudget = config.respectThrottle && !throttler.canRequest()
        if (overBudget) {
            // Show the cached results rather than nothing, but be explicit that they are not fresh.
            val cached = readAccessPoints(fresh = false, applySmoothing = false)
            val stats = stats(startedAt, ScanPhase.THROTTLED, cached.size, requestAccepted = null)
            return@withContext ScanOutcome(
                ScanPhase.THROTTLED,
                ScanSnapshot(stats.finishedAtEpochMs, cached, stats),
                "retry in ${(throttler.retryAfterMillis() / 1000).toInt()}s",
            )
        }

        val trigger = triggerScanAndWait(config.scanTimeoutMillis)
        val fresh = trigger.resultsUpdated
        val accessPoints = readAccessPoints(fresh = fresh, applySmoothing = fresh)
        val finishedAt = System.currentTimeMillis()

        val refused = trigger.requestAccepted == false && !fresh
        val phase = when {
            refused -> ScanPhase.THROTTLED
            accessPoints.isEmpty() -> if (fresh) ScanPhase.EMPTY_RESULT else ScanPhase.SKIPPED
            else -> ScanPhase.SUCCESS
        }
        val stats = ScanStats(
            startedAtEpochMs = startedAt,
            finishedAtEpochMs = finishedAt,
            phase = phase,
            apCount = accessPoints.size,
            scansInWindow = throttler.used(),
            quotaPerWindow = throttler.quotaPerWindow,
            // The platform may refuse although the local window has room (e.g. after an app restart).
            retryAfterMs = throttler.retryAfterMillis()
                .let { if (refused && it == 0L) ScanThrottler.MIN_AUTO_INTERVAL_MILLIS else it },
            requestAccepted = trigger.requestAccepted,
        )
        ScanOutcome(
            phase = phase,
            fresh = fresh,
            snapshot = ScanSnapshot(finishedAt, accessPoints, stats),
            detail = when {
                trigger.requestAccepted == false -> "startScan() refused by the platform"
                !trigger.received -> "no scan broadcast within ${config.scanTimeoutMillis}ms"
                else -> null
            },
        )
    }

    private fun outcome(
        phase: ScanPhase,
        startedAt: Long,
        snapshot: ScanSnapshot?,
        detail: String?,
    ): ScanOutcome {
        val stats = stats(startedAt, phase, snapshot?.accessPoints?.size ?: 0, requestAccepted = null)
        Log.d(TAG, "scan $phase: ${stats.apCount} APs")
        return ScanOutcome(phase, snapshot, detail)
    }

    private fun stats(
        startedAt: Long,
        phase: ScanPhase,
        apCount: Int,
        requestAccepted: Boolean?,
    ): ScanStats = ScanStats(
        startedAtEpochMs = startedAt,
        finishedAtEpochMs = System.currentTimeMillis(),
        phase = phase,
        apCount = apCount,
        scansInWindow = throttler.used(),
        quotaPerWindow = throttler.quotaPerWindow,
        retryAfterMs = throttler.retryAfterMillis(),
        requestAccepted = requestAccepted,
    )

    private data class ScanTrigger(
        val received: Boolean,
        val resultsUpdated: Boolean,
        val requestAccepted: Boolean?,
    )

    /**
     * Registers a one-shot receiver for [WifiManager.SCAN_RESULTS_AVAILABLE_ACTION], then calls
     * `startScan()`. The broadcast may arrive because of *another* app or the system itself, which
     * is exactly why [ScanResult] freshness is decided by `EXTRA_RESULTS_UPDATED`.
     */
    private suspend fun triggerScanAndWait(timeoutMs: Long): ScanTrigger =
        suspendCancellableCoroutine { continuation ->
            var registered = false
            var finished = false
            var receiver: BroadcastReceiver? = null
            var timeoutRunnable: Runnable? = null

            fun cleanup() {
                receiver?.let { current ->
                    if (registered) runCatching { appContext.unregisterReceiver(current) }
                }
                registered = false
                timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
            }

            fun resumeWith(received: Boolean, resultsUpdated: Boolean) {
                if (finished) return
                finished = true
                cleanup()
                continuation.resume(
                    ScanTrigger(
                        received = received,
                        resultsUpdated = resultsUpdated,
                        requestAccepted = lastAccepted,
                    ),
                )
            }

            timeoutRunnable = Runnable { resumeWith(received = false, resultsUpdated = false) }

            receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    val receivedIntent = intent ?: return
                    if (receivedIntent.action != WifiManager.SCAN_RESULTS_AVAILABLE_ACTION) return
                    val updated = runCatching {
                        receivedIntent.getBooleanExtra(WifiManager.EXTRA_RESULTS_UPDATED, true)
                    }.getOrDefault(true)
                    resumeWith(received = true, resultsUpdated = updated)
                }
            }

            continuation.invokeOnCancellation { cleanup() }

            try {
                receiver?.let {
                    appContext.registerReceiver(it, IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION))
                    registered = true
                }
            } catch (e: Exception) {
                Log.w(TAG, "registerReceiver failed", e)
            }

            lastAccepted = null
            val accepted = runCatching {
                @Suppress("DEPRECATION")
                wifiManager?.startScan()
            }.onFailure { Log.w(TAG, "startScan threw", it) }.getOrNull()
            lastAccepted = accepted
            if (accepted != false) throttler.tryAcquire() // refused requests do not use up quota

            timeoutRunnable?.let { mainHandler.postDelayed(it, timeoutMs.coerceIn(500L, 30_000L)) }
        }

    @Volatile
    private var lastAccepted: Boolean? = null

    /** Platform scan cache, permission-safe: an empty list when the call is denied. */
    private fun scanResultsSafe(manager: WifiManager): List<ScanResult> = try {
        @Suppress("MissingPermission")
        manager.scanResults ?: emptyList()
    } catch (e: SecurityException) {
        Log.w(TAG, "getScanResults denied", e)
        emptyList()
    } catch (e: Exception) {
        Log.w(TAG, "getScanResults failed", e)
        emptyList()
    }

    /**
     * Reads the platform scan cache and maps it to [AccessPoint]s.
     *
     * [applySmoothing] must be false when re-reading the cache without a fresh scan, otherwise the
     * same sample would be averaged into the smoothing window over and over.
     */
    fun readAccessPoints(fresh: Boolean = true, applySmoothing: Boolean = true): List<AccessPoint> {
        val manager = wifiManager ?: return emptyList()
        val connectedBssid = connectedBssid()
        val now = System.currentTimeMillis()
        val results = scanResultsSafe(manager)

        ouiRepository.ensureLoaded()
        val mapped = results.mapNotNull { result ->
            mapScanResult(result, connectedBssid, now)
        }.distinctBy { it.bssid to it.frequencyMHz }

        if (!fresh) {
            Log.d(TAG, "reading possibly stale scan cache (${mapped.size} APs)")
        }
        return if (applySmoothing) smoother.apply(mapped) else mapped
    }

    private fun mapScanResult(result: ScanResult, connectedBssid: String?, nowMs: Long): AccessPoint? {
        val bssid = result.BSSID?.uppercase() ?: return null
        if (bssid == AccessPoint.UNKNOWN_BSSID) return null
        val frequency = result.frequency
        if (frequency <= 0) return null

        val tokens = CapabilityParser.tokenize(result.capabilities)
        val security = CapabilityParser.parse(result.capabilities)
        val platformWidth = WifiChannels.widthFromPlatformConstant(runCatching { result.channelWidth }.getOrDefault(0))
        val width = if (platformWidth == ChannelWidth.W20) {
            WifiChannels.widthFromGeometry(tokens, frequency, result.centerFreq0, result.centerFreq1)
        } else {
            platformWidth
        }
        val ssid = cleanSsid(result)

        return AccessPoint(
            bssid = bssid,
            ssid = ssid,
            isHidden = ssid.isEmpty(),
            frequencyMHz = frequency,
            channel = WifiChannels.channelOf(frequency),
            band = WifiChannels.bandOf(frequency),
            rssi = result.level,
            noiseDbm = null,
            centerFreq0 = runCatching { result.centerFreq0 }.getOrDefault(0),
            centerFreq1 = runCatching { result.centerFreq1 }.getOrDefault(0),
            width = width,
            security = security,
            vendor = ouiRepository.lookup(bssid),
            timestampUs = runCatching { result.timestamp }.getOrDefault(0L),
            seenAtEpochMs = seenAt(result, nowMs),
            isCurrentNetwork = connectedBssid != null && bssid == connectedBssid,
            standard = readStandard(result),
            ftmResponder = readFtmResponder(result),
            passpoint = readPasspoint(result),
        )
    }

    /** Wall-clock time of the last beacon: `ScanResult.timestamp` counts microseconds since boot. */
    private fun seenAt(result: ScanResult, nowMs: Long): Long {
        if (result.timestamp <= 0L) return nowMs
        val ageMs = SystemClock.elapsedRealtime() - result.timestamp / 1000L
        return if (ageMs in 0L..MAX_RESULT_AGE_MS) nowMs - ageMs else nowMs
    }

    private fun readStandard(result: ScanResult): WifiStandard {
        if (Build.VERSION.SDK_INT < 30) return WifiStandard.UNKNOWN
        val value = runCatching { result.wifiStandard }.getOrDefault(0)
        return WifiStandard.fromPlatformValue(value)
    }

    private fun readFtmResponder(result: ScanResult): Boolean =
        Build.VERSION.SDK_INT >= 29 && runCatching { result.is80211mcResponder }.getOrDefault(false)

    private fun readPasspoint(result: ScanResult): Boolean =
        Build.VERSION.SDK_INT >= 26 && runCatching { result.isPasspointNetwork }.getOrDefault(false)

    /** `ScanResult.SSID` may be quoted, `<unknown ssid>`, or empty for hidden networks. */
    private fun cleanSsid(result: ScanResult): String {
        val raw = if (Build.VERSION.SDK_INT >= 33) {
            runCatching { result.wifiSsid?.toString() }.getOrNull()
        } else {
            null
        } ?: runCatching { @Suppress("DEPRECATION") result.SSID }.getOrNull()

        if (raw.isNullOrBlank()) return ""
        val trimmed = raw.trim()
        if (trimmed == UNKNOWN_SSID || trimmed.equals("<none>", ignoreCase = true)) return ""
        val unquoted = if (trimmed.length >= 2 && trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
            trimmed.substring(1, trimmed.length - 1)
        } else {
            trimmed
        }
        return unquoted.filter { !it.isISOControl() }.take(MAX_SSID_LENGTH)
    }

    // endregion

    // region current connection

    private fun connectedBssid(): String? = runCatching {
        @Suppress("DEPRECATION")
        wifiManager?.connectionInfo?.bssid?.takeIf { it != AccessPoint.UNKNOWN_BSSID }?.uppercase()
    }.getOrNull()

    /** Wi-Fi network known to `ConnectivityManager`, preferring the validated one. */
    private fun wifiNetwork(): Network? = connectivityManager?.findWifiNetwork()

    fun connectionInfo(): ConnectionInfo {
        val manager = wifiManager ?: return ConnectionInfo.disconnected()
        val network = wifiNetwork()
        val caps = network?.let { connectivityManager?.getNetworkCapabilities(it) }
        val linkProperties = network?.let { connectivityManager?.getLinkProperties(it) }
        val wifiConnected = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true

        @Suppress("DEPRECATION")
        val info: WifiInfo? = runCatching { manager.connectionInfo }.getOrNull()
        val supplicant = runCatching { info?.supplicantState }.getOrNull()
        val connected = wifiConnected && (supplicant == null || supplicant == SupplicantState.COMPLETED)

        if (!connected || info == null) {
            return ConnectionInfo.disconnected(wifiState())
        }

        val ssid = runCatching { info.ssid }.getOrNull()
            ?.trim()
            ?.removeSurrounding("\"")
            ?.takeIf { it.isNotEmpty() && it != UNKNOWN_SSID }

        val frequency = runCatching { info.frequency }.getOrNull()?.takeIf { it > 0 }
        // WifiInfo exposes no channel width, so the connected BSS is looked up in the scan cache
        // (ScanResult.channelWidth, API 23+; the same permission gate as every other scan read).
        val widthConstant = runCatching { info.bssid }.getOrNull()?.uppercase()?.let { target ->
            scanResultsSafe(manager).firstOrNull { it.BSSID?.uppercase() == target }?.channelWidth
        }
        val standardValue = if (Build.VERSION.SDK_INT >= 30) runCatching { info.wifiStandard }.getOrNull() else null
        val rx = if (Build.VERSION.SDK_INT >= 29) runCatching { info.rxLinkSpeedMbps }.getOrNull() else null
        val tx = if (Build.VERSION.SDK_INT >= 29) runCatching { info.txLinkSpeedMbps }.getOrNull() else null
        val maxRx = if (Build.VERSION.SDK_INT >= 30) runCatching { info.maxSupportedRxLinkSpeedMbps }.getOrNull() else null
        val maxTx = if (Build.VERSION.SDK_INT >= 30) runCatching { info.maxSupportedTxLinkSpeedMbps }.getOrNull() else null

        val ipv4 = linkProperties?.linkAddresses?.firstOrNull { it.address.hostAddress?.contains(':') != true }
        val ipv6 = linkProperties?.linkAddresses
            ?.filter { it.address.hostAddress?.contains(':') == true }
            ?.mapNotNull { it.address.hostAddress }
            .orEmpty()

        val gateway = linkProperties?.routes
            ?.filter { route -> route.destination?.prefixLength == 0 && route.gateway != null }
            ?.let { routes -> routes.firstOrNull { it.gateway is java.net.Inet4Address } ?: routes.firstOrNull() }
            ?.gateway?.hostAddress

        val dns = linkProperties?.dnsServers?.mapNotNull { it.hostAddress }.orEmpty()

        @Suppress("DEPRECATION")
        val dhcp = runCatching { manager.dhcpInfo }.getOrNull()
        val dhcpServer = dhcp?.serverAddress?.takeIf { it != 0 }?.let(::formatIpv4Int)
        val leaseSeconds = dhcp?.leaseDuration?.takeIf { it > 0 }?.toLong()

        val mac = runCatching { info.macAddress }.getOrNull()?.takeIf { it != "02:00:00:00:00:00" }
        val supported = buildList {
            add(Band.TWO_GHZ)
            if (capabilities().is5GHzSupported != false) add(Band.FIVE_GHZ)
            if (capabilities().is6GHzSupported == true) add(Band.SIX_GHZ)
        }

        return ConnectionInfo(
            connected = true,
            wifiState = wifiState(),
            ssid = ssid,
            bssid = runCatching { info.bssid }.getOrNull()?.takeIf { it != AccessPoint.UNKNOWN_BSSID },
            security = null, // filled from the scan results by the view model
            rssi = runCatching { info.rssi }.getOrNull()?.takeIf { it > INVALID_RSSI },
            frequencyMHz = frequency,
            channel = frequency?.let { WifiChannels.channelOf(it) }?.takeIf { it != 0 },
            band = frequency?.let { WifiChannels.bandOf(it) } ?: Band.UNKNOWN,
            width = widthConstant?.let { WifiChannels.widthFromPlatformConstant(it) },
            // Unknown speeds are reported as -1.
            rxLinkSpeedMbps = (rx?.takeIf { it > 0 } ?: runCatching { info.linkSpeed }.getOrNull())?.takeIf { it > 0 },
            txLinkSpeedMbps = tx?.takeIf { it > 0 },
            maxSupportedRxLinkSpeedMbps = maxRx?.takeIf { it > 0 },
            maxSupportedTxLinkSpeedMbps = maxTx?.takeIf { it > 0 },
            standard = WifiStandard.fromPlatformValue(standardValue ?: 0).label.takeIf { it.isNotEmpty() },
            generation = WifiStandard.fromPlatformValue(standardValue ?: 0).generation.takeIf { it.isNotEmpty() },
            macAddress = mac,
            apMacRandomized = runCatching { info.macAddress }.getOrNull()?.let { it == "02:00:00:00:00:00" },
            networkId = runCatching { info.networkId }.getOrNull()?.takeIf { it >= 0 },
            ipAddress = ipv4?.address?.hostAddress,
            prefixLength = ipv4?.prefixLength,
            gateway = gateway,
            netmask = ipv4?.prefixLength?.let(::prefixToNetmask),
            dnsServers = dns,
            ipv6Addresses = ipv6,
            dhcpServer = dhcpServer,
            leaseDurationSeconds = leaseSeconds,
            meteredHint = caps?.let { c ->
                runCatching { !c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) }.getOrNull()
            },
            downstreamBandwidthKbps = caps?.linkDownstreamBandwidthKbps,
            upStreamBandwidthKbps = caps?.linkUpstreamBandwidthKbps,
            isScanAlwaysAvailable = capabilities().scanAlwaysAvailable,
            driverCountryCode = null, // no public API; shown as unavailable in the UI
            supportedBands = supported,
            featureFlags = buildList {
                if (Build.VERSION.SDK_INT >= 33) add("NEARBY_WIFI_DEVICES")
                if (Build.VERSION.SDK_INT >= 30) add("wifiStandard")
                if (Build.VERSION.SDK_INT >= 29) add("WifiRttManager")
                add("channelWidth") // ScanResult.channelWidth, API 23 - always available here
            },
        )
    }

    // endregion

    companion object {
        private const val TAG = "WifiRepository"
        private const val INVALID_RSSI = -127
        private const val UNKNOWN_SSID = "<unknown ssid>"
        private const val MAX_SSID_LENGTH = 64
        private const val MAX_RESULT_AGE_MS = 60L * 60_000L

        /** Android stores IPv4 addresses in a little-endian int (network byte order reversed). */
        fun formatIpv4Int(value: Int): String =
            "${value and 0xff}.${value shr 8 and 0xff}.${value shr 16 and 0xff}.${value shr 24 and 0xff}"

        fun prefixToNetmask(prefixLength: Int): String? {
            if (prefixLength !in 0..32) return null
            val mask = if (prefixLength == 0) 0 else (-1 shl (32 - prefixLength))
            return formatIpv4Int(mask.toInt().reverseBytes())
        }

        private fun Int.reverseBytes(): Int =
            (this and 0xff shl 24) or (this and 0xff00 shl 8) or (this and 0xff0000 shr 8) or (this ushr 24 and 0xff)

        fun wifiSettingsIntent(): Intent = Intent(Settings.ACTION_WIFI_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        fun locationSettingsIntent(): Intent = Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        fun appSettingsIntent(context: Context): Intent =
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                .setData(android.net.Uri.fromParts("package", context.packageName, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
