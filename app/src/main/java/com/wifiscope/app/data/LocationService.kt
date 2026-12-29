package com.wifiscope.app.data

import android.content.Context
import android.location.LocationManager
import android.os.Build
import com.wifiscope.app.core.Permissions

/** True when the platform location *service* (not the permission) is switched on. */
fun isLocationServiceEnabled(context: Context): Boolean {
    val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return false
    return try {
        if (Build.VERSION.SDK_INT >= 28) {
            manager.isLocationEnabled
        } else {
            manager.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }
    } catch (e: Exception) {
        false
    }
}

/** Permission grants plus the location-service switch. */
fun permissionStatus(context: Context): Permissions.Status =
    Permissions.status(context, isLocationServiceEnabled(context))
