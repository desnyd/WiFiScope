package com.wifiscope.app.core

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * One place that knows which permission is needed for which Wi-Fi operation on which Android
 * version.
 *
 * Reality check (Android 13+): `NEARBY_WIFI_DEVICES` was introduced so Wi-Fi apps can avoid
 * asking for location, but `WifiManager.getScanResults()` still returns an empty list without
 * `ACCESS_FINE_LOCATION` on a large share of devices, and the system location *service* must be on
 * from Android 6 onwards. The app therefore asks for both (like WiFi Analyzer does) and degrades
 * gracefully when the user only grants one of them.
 */
object Permissions {

    const val NEARBY_WIFI = "android.permission.NEARBY_WIFI_DEVICES"
    const val FINE_LOCATION = Manifest.permission.ACCESS_FINE_LOCATION
    const val COARSE_LOCATION = Manifest.permission.ACCESS_COARSE_LOCATION
    const val ACCESS_LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"

    /** First API level on which [ACCESS_LOCAL_NETWORK] is requested (see docs/PERMISSIONS.md). */
    private const val LOCAL_NETWORK_SDK = 37

    /** Runtime permissions this app asks for, version filtered. */
    fun requiredPermissions(): List<String> = buildList {
        // Android 12+ ignores a FINE request that does not also ask for COARSE.
        add(FINE_LOCATION)
        add(COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) add(NEARBY_WIFI)
        // Only needed by the LAN tools; scanning never depends on it.
        if (Build.VERSION.SDK_INT >= LOCAL_NETWORK_SDK) add(ACCESS_LOCAL_NETWORK)
    }

    fun isGranted(context: Context, permission: String): Boolean = try {
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    } catch (e: Exception) {
        false
    }

    /**
     * Grants that are missing before a scan can be attempted; empty means "can scan".
     * Android 6-9 accept coarse or fine location, 10+ need fine. `NEARBY_WIFI_DEVICES` does not
     * replace it: startScan() and getScanResults() keep requiring fine location on 13+.
     */
    fun missingForScan(context: Context): List<String> {
        val fine = isGranted(context, FINE_LOCATION)
        return when {
            fine -> emptyList()
            Build.VERSION.SDK_INT < 29 ->
                if (isGranted(context, COARSE_LOCATION)) emptyList() else listOf(FINE_LOCATION)

            else -> listOf(FINE_LOCATION)
        }
    }

    /**
     * Scan results are location data on every supported version (API 23+, including 13+ with
     * `NEARBY_WIFI_DEVICES`), so the platform denies them while the location service is off.
     */
    @Suppress("UNUSED_PARAMETER")
    fun locationServiceRequired(context: Context): Boolean = true

    data class Status(
        val canScan: Boolean = false,
        val hasFineLocation: Boolean = false,
        val hasCoarseLocation: Boolean = false,
        /** Null below Android 13, where the permission does not exist. */
        val hasNearbyWifi: Boolean? = null,
        /** Null where the local-network permission does not exist. */
        val hasLocalNetwork: Boolean? = null,
        val locationServiceEnabled: Boolean = false,
        val locationServiceRequired: Boolean = false,
        val missingForScan: List<String> = emptyList(),
    ) {
        val locationBlocking: Boolean
            get() = locationServiceRequired && !locationServiceEnabled
    }

    /** [locationServiceEnabled] is supplied by the caller: `core/` does not query system services. */
    fun status(context: Context, locationServiceEnabled: Boolean): Status {
        val missing = missingForScan(context)
        return Status(
            canScan = missing.isEmpty(),
            hasFineLocation = isGranted(context, FINE_LOCATION),
            hasCoarseLocation = isGranted(context, COARSE_LOCATION),
            hasNearbyWifi = if (Build.VERSION.SDK_INT >= 33) isGranted(context, NEARBY_WIFI) else null,
            hasLocalNetwork = if (Build.VERSION.SDK_INT >= LOCAL_NETWORK_SDK) {
                isGranted(context, ACCESS_LOCAL_NETWORK)
            } else {
                null
            },
            locationServiceEnabled = locationServiceEnabled,
            locationServiceRequired = locationServiceRequired(context),
            missingForScan = missing,
        )
    }
}
