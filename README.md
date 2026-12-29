# WiFiScope

A Wi-Fi scanning and site-survey tool for Android, in the spirit of WiFi Analyzer, NetSpot,
Fing and WiFiman — built entirely on the public Android SDK, no root, no ads, no network
uplink other than LAN multicast probes.

Package id: `com.wifiscope.app` · minSdk 24 (Android 7.0) · targetSdk/compileSdk 34 · Kotlin + Compose Material 3.

> Verified with JDK 17 + Android SDK 34: `assembleDebug`, `assembleRelease` (R8 + resource
> shrinking, 1.7 MB), `test` (85 unit tests x 2 variants) and `lintDebug` (0 errors) all pass.

---

## Feature map

| Area | What it does |
| --- | --- |
| **Networks** | Live AP list: SSID, BSSID, RSSI bar, band, channel + width, standard (a/b/g/n/ac/ax/be), security (key management + ciphers), vendor name, estimated distance. Search by SSID/MAC/vendor, sort by nine keys, filter by band/RSSI/security/hidden/strongest-per-SSID. Pull-to-refresh, auto-scan, throttling notice with live retry countdown. |
| **AP detail** | Bottom sheet with radio facts (center frequency, TSF, occupied channels, regulatory info, DFS flag), security breakdown with plain-language notes (WPS risk, legacy cipher, OWE, Suite B, transition mode), interference contribution, per-BSSID 0-100 score breakdown, signal history stats, raw capability string, copy-to-clipboard, share. |
| **Channels** | Per-band interference graph and table over 2.4/5/6 GHz: co-channel count, adjacent count, load, star rating, crowded marking, DFS shading, best + alternative channel recommendation with suggested channel width. Optional DFS and channel-14 inclusion. |
| **Signal** | Time-series RSSI chart for up to six networks, configurable dBm scale and time window, grid/DFS shading toggles, per-series stats (min/max/average/jitter/samples), "connected only" mode. |
| **Analyzer** | Environment summary (visible APs, unique SSIDs, open/WEP/WPA3/WPS/hidden counts, roaming groups, co-channel conflicts, duplicate-SSID conflicts, average RSSI), 0-100 score for the current connection with security/channel/signal/stability sub-scores, and a severity-ranked advisory list (26 distinct finding types). |
| **Devices** | LAN sweep of the connected subnet: ARP-style reachability, mDNS/DNS-SD and SSDP/UPnP probes, TCP port probes on an editable port list (29 curated ports by default, ranges accepted, up to 1024). Classifies devices (gateway, phone, laptop, TV, printer, camera, speaker, NAS, console, IoT...), shows open ports and discovery sources, lets you rename devices locally, flags the gateway and offline entries. |
| **Network tools** | Ping, traceroute (both via the system `ping` binary), Wake-on-LAN magic packets and an internet speed test, opened from the Devices screen or a device entry. |
| **Export** | Access points and devices as CSV or JSON, shared through the system share sheet via `FileProvider`. |
| **Settings** | Theme (system/light/dark), dynamic colour, language override, compact list, BSSID/vendor/distance visibility, keep-screen-on; scan interval, throttle handling, scan timeout, RSSI smoothing, pause-when-backgrounded; chart scale and window; advisor thresholds; distance model and its calibration constants; history limits and persistence; device-sweep options and probe concurrency; permission status; OUI import/clear; reset. |

### Scoring model

`ScoringEngine` produces a 0-100 grade (A-E) per BSSID from four weighted parts: security,
channel quality, signal and stability. Interference load is computed per 20 MHz slot as the sum
of energy from every visible BSS, weighted by channel overlap, so a 40/80/160 MHz neighbour
contributes proportionally to how much of the slot it occupies. `ChannelAdvisor` ranks every
regulatory-eligible channel with the same metric and picks best + alternatives.

### Distance estimation

Path-loss inversion of RSSI with three selectable models (free-space Friis, empirical
log-distance, off), per-band 1 m reference RSSI, per-band path exponent and TX power — all
user-calibratable from Settings, because the defaults are only ever an approximation.

---

## Architecture

```
app/src/main/java/com/wifiscope/app/
  MainActivity.kt              single Compose host (edge-to-edge, locale + theme wrapper)
  WiFiScopeApp.kt              Application: lazily warms repositories
  core/                        analysis logic, JVM-testable (two Android-aware exceptions, below)
    WifiChannels.kt            regulatory channel tables (2.4/5/6 GHz, DFS, widths)
    ChannelAdvisor.kt          interference metric, best/alternative channel selection
    ScoringEngine.kt           scores, environment summary, 26 advisory kinds
    SignalStrength.kt          quality buckets, SNR, deviation, jitter
    RssiSmoother.kt            EWMA smoothing for jittery readings
    ScanThrottler.kt           Android 9+ throttle windows, cooldown maths
    CapabilityParser.kt          RSN/WPA IE parsing -> key management + ciphers
    OuiRepository.kt           MAC prefix -> vendor (bundled table + user import; reads assets/files)
    Permissions.kt             per-API-level requirement matrix
    WifiStandard.kt            802.11 standard detection from IEs
  data/
    model/                     immutable models (AccessPoint, SecurityInfo, Analysis, ...)
    WifiRepository.kt          WifiManager scanning, results merging, connection info
    DeviceRepository.kt        ARP/mDNS/SSDP/TCP sweep, classification, naming
    HistoryStore.kt            rolling per-BSSID signal samples, optional persistence
    SettingsRepository.kt      one SharedPreferences file behind a StateFlow
    Exporter.kt                CSV/JSON writers
    LocationService.kt         location-service switch + permission status
  ui/
    MainViewModel.kt           scan loop, filters, exports, permission events
    Root.kt                    bottom navigation, sheets, snackbar, top bar actions
    ApFiltering.kt             filter/sort pipeline
    ap/ channel/ signal/ analysis/ devices/ settings/ connection/ charts/ components/
    theme/                     Material 3 colour scheme + signal palette
```

Design rules that keep this testable without a device:

* The analysis code in `core/` never touches Android services; everything it needs arrives as
  plain model objects, so the unit tests in `app/src/test/` exercise real logic. The exceptions
  are `Permissions.kt` (checks grants through a `Context`) and `OuiRepository.kt` (reads the
  bundled and imported vendor tables).
* Scanning, discovery and IO live in `data/` behind `StateFlow`s; the UI only observes.
* All user-visible text is generated from one table (`tools/gen_strings.py`) so the English
  and Simplified-Chinese resources cannot drift apart from the code.

## Building

Requirements: JDK 17, Android SDK platform 34 + build-tools 34.0.0.

```
# local.properties must point at your SDK
sdk.dir=C\:\\path\\to\\Android\\sdk

./gradlew assembleDebug      # app/build/outputs/apk/debug/app-debug.apk
./gradlew test               # JVM unit tests (core scoring, channels, throttling, filters)
./gradlew lint               # reports under app/build/reports/
```

A debug keystore at `keystore/debug.keystore` is used automatically when present; otherwise
the platform debug key is used:

```
keytool -genkeypair -keystore keystore/debug.keystore -storepass android \
        -keypass android -alias androiddebugkey -dname "CN=Android Debug,O=Android,C=US" \
        -keyalg RSA -keysize 2048 -validity 10000
```

Release builds run ProGuard/R8 with resource shrinking (`app/proguard-rules.pro`); swap in a
real signing config before publishing.

### Tooling in `tools/`

| Script | Purpose |
| --- | --- |
| `gen_strings.py` | Single source of truth for every string in English + Simplified Chinese. Regenerates `res/values/strings.xml` and `res/values-zh/strings.xml`, and fails when the table and the `R.string.*` references in the Kotlin sources drift. |
| `extract_strings.py` | Lists every `R.string`/`R.plurals` reference plus its call-site argument shape. |
| `dump_callsites.py` | Prints surrounding source lines for references that take format arguments. |
| `check_project.py` | Static consistency pass usable without a compiler: XML well-formedness, resource reference resolution, values/values-zh coverage, bracket balance, import resolution, leftover placeholders. |
| `check_icons.py` | Validates every `Icons.*` reference against the icon set actually present in the `material-icons` artifacts (there is no `Icons.Filled.Docs`, and guessing costs a build cycle). Pass the unpacked `classes.jar` of material-icons-extended/core as extra arguments. |
| `gen_oui.py` | Regenerates `assets/oui/manuf.txt` (the bundled MAC-prefix -> vendor table) from an IEEE / Wireshark / nmap registry export, applying the friendly display names kept in `tools/oui_curated.txt`. |
| `gen_icons.py` | Renders the launcher icon set (adaptive XML + PNG densities). |

## Permission model

Android gates Wi-Fi scan results behind location/nearby-device permissions that change with
every API level, and silently returns an empty list when they are missing. WiFiScope probes
what the device actually allows, shows the status per permission, and explains what is
blocked instead of pretending the air is empty. The full matrix, including the
`NEARBY_WIFI_DEVICES` / `neverForLocation` trade-off and the scan-throttling rules, is in
[docs/PERMISSIONS.md](docs/PERMISSIONS.md).

## Privacy

* No analytics, no ads, no WiFiScope server.
* `INTERNET` and `ACCESS_NETWORK_STATE` are used for LAN discovery (mDNS/SSDP/TCP probes),
  reading the local subnet and the network tools. The only internet traffic is what you start:
  the speed test (against Cloudflare's public `speed.cloudflare.com` endpoints) and ping or
  traceroute towards a host you enter.
* Signal history and settings stay in app storage. Exports are user-initiated.
* No scan data is uploaded (the speed test sends only generated test bytes); uninstalling
  removes all data.

## Known limitations

* Scan throttling is enforced by Android itself (about 4 scans per 2 minutes in the
  foreground for apps targeting recent API levels). The app respects the advertised window
  and says so; only Developer options > Wi-Fi scan throttling can lift it.
* 6 GHz results require hardware and platform support; older devices simply report nothing there.
* Device discovery cannot see clients that a router hides behind AP/client isolation.
* Distance is a path-loss estimate, not a measurement — useful for relative comparisons, not
  for metre-accurate surveying.
* The bundled vendor table covers IEEE MA-L and MA-S assignments. MA-M blocks (28-bit prefixes)
  are deliberately not modelled; import a fuller database if you need them.

## Licence

Source available for review.

The bundled vendor database derives from MAC prefix assignments published by the
[IEEE Registration Authority](https://standards.ieee.org/products-programs/regauth/); regenerate
it with `python tools/gen_oui.py <registry-export> tools/oui_curated.txt .`. All trademarks and
vendor names belong to their respective owners, and third-party library licences
(Apache-2.0 / BSD) remain with their upstreams.
