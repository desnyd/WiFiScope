# Permissions and Android behaviour

WiFiScope asks for as little as Android allows, but Android's Wi-Fi APIs are the reason a
"just scan the air" app needs permissions at all. This document records what each permission
is for, what happens without it, and why the app asks for location even on Android 13+.

Implemented in [`core/Permissions.kt`](../app/src/main/java/com/wifiscope/app/core/Permissions.kt);
surfaced per-permission in Settings > Permissions.

## Matrix

| Permission | Since | Needed for | Without it |
| --- | --- | --- | --- |
| `ACCESS_WIFI_STATE` | install-time | reading connection info, supported bands, country code | no connected-network card |
| `CHANGE_WIFI_STATE` | install-time | triggering `startScan()`, enabling Wi-Fi prompt | scans cannot be requested |
| `ACCESS_NETWORK_STATE` | install-time | reading the local subnet/gateway for the device sweep | LAN sweep disabled |
| `INTERNET` | install-time | LAN multicast (mDNS/SSDP) and TCP probes | device discovery reduced to ARP only |
| `CHANGE_WIFI_MULTICAST_STATE` | install-time, optional | holding the multicast lock during probes | mDNS/SSDP silently unreliable on some chipsets |
| `ACCESS_FINE_LOCATION` | runtime, Android 6-12 **and** 13+ in practice | `getScanResults()` | **empty** result list, no error |
| `ACCESS_COARSE_LOCATION` | runtime, all versions | requested together with fine (mandatory on Android 12+); enough for scans on Android 6-9 | Android 12+ ignores a fine-only request |
| `NEARBY_WIFI_DEVICES` | runtime, Android 13+ | the "official" Wi-Fi permission | on some builds scans still need fine location |
| `ACCESS_LOCAL_NETWORK` | requested on Android 17+ (API 37) | local-network probes and LAN tools | LAN devices may be invisible; scanning unaffected |

## Why location is still requested on Android 13+

`NEARBY_WIFI_DEVICES` exists precisely so Wi-Fi apps can stop asking for location, and apps
that genuinely do not need position can declare it with `android:protectionLevel`-friendly
`neverForLocation`. WiFiScope deliberately does **not** declare `neverForLocation`, for two
practical reasons:

1. On a large share of shipping devices (including several Android 13/14 builds),
   `WifiManager.getScanResults()` still returns an empty list unless `ACCESS_FINE_LOCATION`
   is granted, regardless of the nearby-devices grant. An app that only asks for
   `NEARBY_WIFI_DEVICES` shows a blank list and cannot tell the user why.
2. Distance estimation and RSSI logging are location-adjacent by nature, so claiming
   `neverForLocation` would overstate the guarantee.

The app asks for all of them at first launch. `missingForScan()` requires coarse or fine location
on Android 7-9 and fine location from Android 10 on; `NEARBY_WIFI_DEVICES` alone is not enough.
The banner names the missing grant, and after a permanent denial a snackbar links to the app
settings.

## The location *service* is a separate switch

Since Android 6, scan results stay empty while the system **location service** is off, whatever
the runtime permissions say, on Android 13+ too. When it is off, the app shows a notice with a
direct link to the location settings page instead of an empty list.

## Scan throttling

Not a permission, but the other reason results look stale:

* Android 9+ enforces a global cap of roughly **4 scans per 2 minutes** for foreground apps,
  lower for background apps.
* `getScanResults()` afterwards returns the previous cached sweep, so the UI can look frozen.
* Android exposes the remaining window through `WifiManager.getScanResults()`'s accompanying
  extras on some versions; WiFiScope also tracks its own `ScanThrottler` window and shows a
  countdown ("Retry in Ns").
* Settings > Scanning > *Respect the throttle window* waits out the cooldown instead of
  firing a scan that is guaranteed to be cached. Turning off *Wi-Fi scan throttling* in
  Developer options is the only real override, and it resets after ~30 minutes of idle time.

## Background scanning

The auto-scan loop pauses when the app leaves the foreground (Settings > Scanning > *Pause
when backgrounded*, on by default). WiFiScope does not register a foreground service, so it
never needs `ACCESS_BACKGROUND_LOCATION`. If ongoing scanning is ever added, that permission
plus a foreground-service type must be declared — and Android 10+ requires the user to have
chosen "Allow all the time" in settings first.

## Denial behaviour

| Missing | Symptom in the app | Recovery affordance |
| --- | --- | --- |
| Fine location + nearby Wi-Fi | "Permission missing" notice, empty list, phase `PERMISSION_MISSING` | Request permissions button, per-permission status list |
| Location service off (when required) | Notice + phase `LOCATION_DISABLED`, advisory `LOCATION_SERVICE_OFF` | Deep link to system location settings |
| Wi-Fi off | Notice + phase `WIFI_DISABLED` | Deep link to Wi-Fi settings |
| Throttled | Notice with countdown, phase `THROTTLED` | Wait, or "Cancel scan"; setting to respect/ignore the window |
| Local-network denied (Android 17+) | Devices tab empty with an explanatory notice | Grant prompt on next sweep |

## Data handling

No permission is requested that the app does not actively use, nothing leaves the device, and
no advertising or analytics SDK is linked. Exports go through the share
sheet, so no storage or notification permission is declared. `NEARBY_WIFI_DEVICES` is declared
with `minSdkVersion="33"` so older platforms never see it.
