package com.wifiscope.app.data

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities

/** First network with a Wi-Fi transport known to `ConnectivityManager`, or null. */
fun ConnectivityManager.findWifiNetwork(): Network? = runCatching {
    @Suppress("DEPRECATION")
    allNetworks.firstOrNull { network ->
        getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
    }
}.getOrNull()
