package com.wifiscope.app.data

import com.wifiscope.app.data.model.DeviceCategory

/** Heuristic device class; deliberately conservative (falls back to [DeviceCategory.UNKNOWN]). */
internal object DeviceClassifier {
    fun classify(
        services: Set<String>,
        openPorts: List<Int>,
        banner: String?,
        isGateway: Boolean,
        isLocal: Boolean,
        vendor: String?,
    ): DeviceCategory {
        fun service(vararg keys: String) = services.any { s -> keys.any { s.contains(it, ignoreCase = true) } }
        return when {
            isLocal -> DeviceCategory.PHONE
            isGateway -> DeviceCategory.GATEWAY
            service("printer", "_ipp") || openPorts.any { it == 631 || it == 9100 } -> DeviceCategory.PRINTER
            service("airplay", "googlecast", "usj", "spotify") -> DeviceCategory.SPEAKER
            service("MediaRenderer", "androidtvremote") -> DeviceCategory.TV
            service("smb", "afpovertcp") || openPorts.contains(3260) -> DeviceCategory.STORAGE
            service("_hap", "homekit") -> DeviceCategory.IOT
            openPorts.any { it == 554 || it == 8554 } && banner != null -> DeviceCategory.CAMERA
            service("InternetGatewayDevice", "WANConnectionDevice") -> DeviceCategory.GATEWAY
            vendor?.contains("Espressif", true) == true -> DeviceCategory.IOT
            vendor?.contains("Raspberry", true) == true -> DeviceCategory.STORAGE
            openPorts.contains(62078) -> DeviceCategory.PHONE
            banner?.contains("Android", true) == true -> DeviceCategory.PHONE
            banner?.contains("Linux", true) == true && openPorts.contains(22) -> DeviceCategory.SERVER
            banner?.contains("Windows", true) == true -> DeviceCategory.DESKTOP
            openPorts.contains(3389) -> DeviceCategory.DESKTOP
            openPorts.contains(22) -> DeviceCategory.SERVER
            else -> DeviceCategory.UNKNOWN
        }
    }
}
