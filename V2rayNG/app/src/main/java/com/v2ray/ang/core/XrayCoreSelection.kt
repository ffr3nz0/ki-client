package com.v2ray.ang.core

/**
 * Pure deterministic selection helpers for switching between the bundled latest
 * Libv2ray core and the legacy standalone Xray-core binary.
 */
object XrayCoreSelection {
    const val MODE_LATEST = "latest"
    const val MODE_LEGACY = "legacy"
    const val LEGACY_VERSION_LABEL = "26.9.9"
    const val LEGACY_BINARY_NAME = "libxray_legacy.so"

    fun normalizeMode(raw: String?): String {
        return if (raw == MODE_LEGACY) MODE_LEGACY else MODE_LATEST
    }

    fun shouldUseLegacyCore(rawMode: String?, legacyAvailable: Boolean): Boolean {
        return normalizeMode(rawMode) == MODE_LEGACY && legacyAvailable
    }

    /**
     * The standalone legacy Xray binary cannot attach directly to an Android tunFd,
     * so VPN mode must route through hev-socks5-tunnel whenever the legacy core is active.
     */
    fun effectiveUseHevTun(prefUseHevTun: Boolean, useLegacyCore: Boolean): Boolean {
        return prefUseHevTun || useLegacyCore
    }

    fun formatActiveCoreVersion(libVersion: String, useLegacyCore: Boolean): String {
        return if (useLegacyCore) {
            "Xray $LEGACY_VERSION_LABEL (legacy)"
        } else {
            libVersion
        }
    }
}
