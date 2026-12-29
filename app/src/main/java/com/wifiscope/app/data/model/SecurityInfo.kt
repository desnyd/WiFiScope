package com.wifiscope.app.data.model

/**
 * Key management suites parsed out of [android.net.wifi.ScanResult.capabilities].
 * The strings match the tokens the Android Wi-Fi stack reports.
 */
enum class KeyManagement(val token: String) {
    NONE(""),
    WEP("WEP"),
    PSK("PSK"),
    SAE("SAE"),
    EAP("EAP"),
    OWE("OWE"),
    UNSPECIFIED("WPA");

    companion object {
        fun fromToken(token: String): KeyManagement? = entries.firstOrNull { it.token == token }
    }
}

/** Pairwise/group ciphers advertised in the RSN/WPA information element. */
enum class Cipher(val token: String) {
    TKIP("TKIP"),
    CCMP("CCMP"),
    GCMP("GCMP"),
    GCMP256("GCMP256"),
    CCMP256("CCMP-256"),
    WEP39("WEP39"),
    BIP("BIP"),
    BIP384("BIP-384");

    companion object {
        fun fromToken(token: String): Cipher? = entries.firstOrNull { it.token == token }
    }
}

/** The security family a BSS ends up in after analysis. */
enum class SecurityKind {
    OPEN,
    WEP,
    WPA_PERSONAL,
    WPA_ENTERPRISE,
    WPA2_PERSONAL,
    WPA2_ENTERPRISE,
    WPA3_PERSONAL,
    WPA3_ENTERPRISE,
    WPA3_TRANSITION,
    OWE,
    WAPI,
    UNKNOWN;

    val isEncrypted: Boolean get() = this != OPEN && this != UNKNOWN
}

/** Coarse "how safe is this network" grade used by the list badges and the scoring engine. */
enum class SecurityGrade(val score: Int) {
    EXCELLENT(40),
    GOOD(32),
    FAIR(22),
    WEAK(10),
    CRITICAL(0),
    UNKNOWN(16);

    companion object {
        fun of(kind: SecurityKind, ciphers: Set<Cipher>): SecurityGrade {
            val hasWeakCipher = ciphers.contains(Cipher.TKIP)
            return when (kind) {
                SecurityKind.WPA3_PERSONAL,
                SecurityKind.WPA3_ENTERPRISE,
                -> if (hasWeakCipher) SecurityGrade.GOOD else SecurityGrade.EXCELLENT

                SecurityKind.WPA3_TRANSITION -> if (hasWeakCipher) SecurityGrade.FAIR else SecurityGrade.GOOD
                SecurityKind.WPA2_ENTERPRISE -> if (hasWeakCipher) SecurityGrade.FAIR else SecurityGrade.GOOD
                SecurityKind.WPA2_PERSONAL -> if (hasWeakCipher) SecurityGrade.FAIR else SecurityGrade.GOOD
                SecurityKind.OWE -> SecurityGrade.FAIR
                SecurityKind.WAPI -> SecurityGrade.FAIR
                SecurityKind.WPA_PERSONAL,
                SecurityKind.WPA_ENTERPRISE,
                -> SecurityGrade.WEAK

                SecurityKind.WEP -> SecurityGrade.CRITICAL
                SecurityKind.OPEN -> SecurityGrade.CRITICAL
                SecurityKind.UNKNOWN -> SecurityGrade.UNKNOWN
            }
        }
    }
}

/**
 * Result of parsing [android.net.wifi.ScanResult.capabilities].
 *
 * The platform only hands over a hyphen joined string, so everything here is derived text -
 * it is intentionally a value object with no Android dependency to stay unit testable.
 */
data class SecurityInfo(
    val raw: String,
    val kind: SecurityKind,
    val keyManagement: Set<KeyManagement>,
    val ciphers: Set<Cipher>,
    val isWps: Boolean,
    val isEss: Boolean,
    val isIbss: Boolean,
    val isMesh: Boolean,
    val isManaged: Boolean = false,
    /** WPA3-Enterprise Suite-B (GCMP-256 / BIP-384), advertised as `EAP-SUITE-B-192`. */
    val supportsSuiteB192: Boolean = false,
) {
    val isOpen: Boolean get() = kind == SecurityKind.OPEN
    val isOpenOrWep: Boolean get() = kind == SecurityKind.OPEN || kind == SecurityKind.WEP
    val hasLegacyCipher: Boolean get() = ciphers.contains(Cipher.TKIP)
    val grade: SecurityGrade get() = SecurityGrade.of(kind, ciphers)

    /** True when the beacon offers both WPA2-PSK and WPA3-SAE. */
    val isTransitionNetwork: Boolean get() = kind == SecurityKind.WPA3_TRANSITION

    /** True when WPS is advertised together with a crackable pin-based setup. */
    val wpsRisk: Boolean get() = isWps && kind != SecurityKind.WPA3_PERSONAL && kind != SecurityKind.WPA3_ENTERPRISE
}
