package com.wifiscope.app.core

import com.wifiscope.app.data.model.SecurityInfo
import com.wifiscope.app.data.model.SecurityKind
import com.wifiscope.app.data.model.KeyManagement
import com.wifiscope.app.data.model.Cipher

/**
 * Turns the opaque [android.net.wifi.ScanResult.capabilities] string into a structured
 * [SecurityInfo].
 *
 * The string looks like `[ESS-WPA2-PSK-CCMP+TKIP-VHT80-MU-MIMO-80MHz]`, and on newer stacks
 * `[ESS-WPA2/WPA3-PERSONAL-CCMP-SAE+TKIP]`. Everything is upper-cased and split on non
 * alphanumeric characters so `CCMP+TKIP`, `WPA2/WPA3` and `WPA3-PERSONAL` all tokenize cleanly.
 *
 * Kept Android-free on purpose: [android.net.wifi.ScanResult.securityTypes] only exists on API 33+
 * and the capability string is the only source available on every version, so it is the primary
 * source of truth here (see `CapabilityParserTest` for the sample corpus).
 */
object CapabilityParser {

    private val TOKEN_SPLIT = Regex("[^A-Z0-9]+")
    private val CCMP_256 = Regex("CCMP[-_]?256")
    private val GCMP_256 = Regex("GCMP[-_]?256")

    fun tokenize(capabilities: String?): Set<String> =
        capabilities?.uppercase()?.split(TOKEN_SPLIT)?.filter { it.isNotEmpty() }?.toSet() ?: emptySet()

    fun parse(capabilities: String?): SecurityInfo {
        val raw = capabilities.orEmpty()
        val t = tokenize(raw)

        val hasWep = t.any { it == "WEP" || it == "WEP40" || it == "WEP104" }
        val hasWpa = t.contains("WPA")
        val hasWpa2 = t.contains("WPA2") || t.contains("RSN")
        val hasWpa3 = t.contains("WPA3")
        val sae = t.contains("SAE")
        val personal = t.contains("PSK") || t.contains("PERSONAL")
        val suiteB192 = t.contains("SUITE") && t.contains("192")
        val enterprise = t.contains("EAP") || t.contains("ENTERPRISE") || suiteB192
        val owe = t.contains("OWE")
        val wapi = t.contains("WAPI")
        val wps = t.contains("WPS")
        val ess = t.contains("ESS")
        val ibss = t.contains("IBSS") || t.contains("TBSS")
        val mesh = t.contains("MESH")
        val fastRoaming = t.contains("FT") || t.contains("FTPSK") || t.contains("FTEAP") ||
            t.any { it.startsWith("FT") && it.length <= 6 && !it.startsWith("FTW") }
        // AOSP prints WPA3 as `[RSN-SAE-CCMP]`: RSN alone does not mean that WPA2 clients are allowed.
        val saeWithPsk = sae && (t.contains("PSK") || hasWpa || (t.contains("WPA2") && personal))
        // WPA3-Enterprise only: SHA-256 AKM without the SHA-1 one, management frame protection required.
        val wpa3EnterpriseOnly = enterprise && t.contains("SHA256") && !t.contains("SHA1") && t.contains("MFPR")

        val kind = when {
            // The transition BSS itself is unencrypted, it only points to a hidden OWE twin.
            owe && t.contains("TRANSITION") -> SecurityKind.OPEN
            owe -> SecurityKind.OWE
            wapi -> SecurityKind.WAPI
            sae && enterprise -> SecurityKind.WPA3_ENTERPRISE
            suiteB192 || wpa3EnterpriseOnly -> SecurityKind.WPA3_ENTERPRISE
            saeWithPsk -> SecurityKind.WPA3_TRANSITION
            sae -> SecurityKind.WPA3_PERSONAL
            hasWpa3 && enterprise -> SecurityKind.WPA3_ENTERPRISE
            hasWpa3 && (personal || hasWpa2) -> if (hasWpa2) SecurityKind.WPA3_TRANSITION else SecurityKind.WPA3_PERSONAL
            hasWpa2 && enterprise -> SecurityKind.WPA2_ENTERPRISE
            hasWpa2 -> SecurityKind.WPA2_PERSONAL
            hasWpa && enterprise -> SecurityKind.WPA_ENTERPRISE
            hasWpa -> SecurityKind.WPA_PERSONAL
            hasWep -> SecurityKind.WEP
            t.isEmpty() -> SecurityKind.UNKNOWN
            else -> SecurityKind.OPEN
        }

        val keyManagement = buildSet {
            if (kind == SecurityKind.OPEN) add(KeyManagement.NONE)
            if (hasWep) add(KeyManagement.WEP)
            if (personal || kind == SecurityKind.WPA_PERSONAL || kind == SecurityKind.WPA2_PERSONAL) add(KeyManagement.PSK)
            if (sae) add(KeyManagement.SAE)
            if (enterprise) add(KeyManagement.EAP)
            if (owe) add(KeyManagement.OWE)
        }

        val ciphers = buildSet {
            t.forEach { token -> Cipher.fromToken(token)?.let { add(it) } }
            // `CCMP-256` splits into CCMP + 256; keep the strong cipher explicit.
            val upper = raw.uppercase()
            if (CCMP_256.containsMatchIn(upper)) add(Cipher.CCMP256)
            if (GCMP_256.containsMatchIn(upper)) add(Cipher.GCMP256)
            if (kind == SecurityKind.WEP) add(Cipher.WEP39)
        }

        return SecurityInfo(
            raw = raw,
            kind = kind,
            keyManagement = keyManagement,
            ciphers = ciphers,
            isWps = wps,
            isEss = ess,
            isIbss = ibss,
            isMesh = mesh,
            isManaged = fastRoaming,
            supportsSuiteB192 = suiteB192,
        )
    }

    /** `802.11r` fast BSS transition, shown as "快速漫游" in the UI. */
    fun supportsFastRoaming(capabilities: String?): Boolean = parse(capabilities).isManaged
}
