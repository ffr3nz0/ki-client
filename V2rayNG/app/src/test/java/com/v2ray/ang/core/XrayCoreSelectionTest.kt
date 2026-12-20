package com.v2ray.ang.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class XrayCoreSelectionTest {

    @Test
    fun normalizeMode_defaultsToLatestForUnknownOrNull() {
        assertEquals(XrayCoreSelection.MODE_LATEST, XrayCoreSelection.normalizeMode(null))
        assertEquals(XrayCoreSelection.MODE_LATEST, XrayCoreSelection.normalizeMode(""))
        assertEquals(XrayCoreSelection.MODE_LATEST, XrayCoreSelection.normalizeMode("v26.9.9"))
        assertEquals(XrayCoreSelection.MODE_LATEST, XrayCoreSelection.normalizeMode(XrayCoreSelection.MODE_LATEST))
        assertEquals(XrayCoreSelection.MODE_LEGACY, XrayCoreSelection.normalizeMode(XrayCoreSelection.MODE_LEGACY))
    }

    @Test
    fun shouldUseLegacyCore_requiresLegacyModeAndAvailableBinary() {
        assertFalse(XrayCoreSelection.shouldUseLegacyCore(XrayCoreSelection.MODE_LATEST, legacyAvailable = true))
        assertFalse(XrayCoreSelection.shouldUseLegacyCore(XrayCoreSelection.MODE_LEGACY, legacyAvailable = false))
        assertFalse(XrayCoreSelection.shouldUseLegacyCore(null, legacyAvailable = true))
        assertTrue(XrayCoreSelection.shouldUseLegacyCore(XrayCoreSelection.MODE_LEGACY, legacyAvailable = true))
    }

    @Test
    fun effectiveUseHevTun_forcesTrueWhenLegacyCoreIsActive() {
        assertFalse(XrayCoreSelection.effectiveUseHevTun(prefUseHevTun = false, useLegacyCore = false))
        assertTrue(XrayCoreSelection.effectiveUseHevTun(prefUseHevTun = true, useLegacyCore = false))
        assertTrue(XrayCoreSelection.effectiveUseHevTun(prefUseHevTun = false, useLegacyCore = true))
        assertTrue(XrayCoreSelection.effectiveUseHevTun(prefUseHevTun = true, useLegacyCore = true))
    }

    @Test
    fun formatActiveCoreVersion_reportsSelectedCore() {
        assertEquals(
            "Xray 26.11.9 (Lib v26.12.11)",
            XrayCoreSelection.formatActiveCoreVersion("Xray 26.11.9 (Lib v26.12.11)", useLegacyCore = false)
        )
        assertEquals(
            "Xray 26.9.9 (legacy)",
            XrayCoreSelection.formatActiveCoreVersion("Xray 26.11.9 (Lib v26.12.11)", useLegacyCore = true)
        )
    }
}
