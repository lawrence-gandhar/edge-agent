package com.personal.edgeagent.core.platform

import android.os.BatteryManager
import com.personal.edgeagent.domain.BatteryStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlatformHelpersTest {
    @Test
    fun redactorHidesContentButKeepsLength() {
        assertEquals("[redacted:5 chars]", Redactor.redact("hello"))
        assertEquals("", Redactor.redact(null))
        assertEquals("", Redactor.redact(""))
    }

    @Test
    fun sdkAtLeastComparesLevels() {
        assertTrue(Sdk.atLeast(26, current = 26))
        assertTrue(Sdk.atLeast(26, current = 35))
        assertFalse(Sdk.atLeast(33, current = 32))
    }

    @Test
    fun serviceEnabledMatchesOnlyOwnPackage() {
        val enabled = "com.other/com.other.Svc:com.personal.edgeagent/com.personal.edgeagent.Svc"
        assertTrue(isServiceEnabled(enabled, "com.personal.edgeagent"))
        assertFalse(isServiceEnabled("com.other/com.other.Svc", "com.personal.edgeagent"))
        assertFalse(isServiceEnabled(null, "com.personal.edgeagent"))
        assertFalse(isServiceEnabled("com.personal.edgeagentx/Svc", "com.personal.edgeagent"))
    }

    @Test
    fun batteryStatusComputesPercentAndCharging() {
        val status = batteryStatusFrom(level = 42, scale = 100, status = BatteryManager.BATTERY_STATUS_CHARGING)
        assertEquals(BatteryStatus(percent = 42, charging = true), status)
        val half = batteryStatusFrom(level = 1, scale = 2, status = BatteryManager.BATTERY_STATUS_DISCHARGING)
        assertEquals(50, half?.percent)
    }

    @Test
    fun batteryStatusIsNullWithoutUsableLevel() {
        assertNull(batteryStatusFrom(level = -1, scale = 100, status = 0))
        assertNull(batteryStatusFrom(level = 10, scale = 0, status = 0))
    }
}
