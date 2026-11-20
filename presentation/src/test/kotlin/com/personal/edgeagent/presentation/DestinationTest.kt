package com.personal.edgeagent.presentation

import com.personal.edgeagent.domain.BatteryStatus
import com.personal.edgeagent.domain.Capability
import com.personal.edgeagent.presentation.dashboard.displayName
import com.personal.edgeagent.presentation.dashboard.batteryText
import com.personal.edgeagent.presentation.navigation.Destination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DestinationTest {
    @Test
    fun coversEverySpecScreenAndMarksDeveloperScreensSeparately() {
        assertEquals(12, Destination.entries.count { it.inSpec })
        assertEquals(
            setOf(Destination.StateLab, Destination.EngineDemo, Destination.VoiceModels, Destination.CallAssistant),
            Destination.entries.filterNot { it.inSpec }.toSet(),
        )
    }

    @Test
    fun routesAndTitlesAreUnique() {
        assertEquals(Destination.entries.size, Destination.entries.map { it.route }.toSet().size)
        assertEquals(Destination.entries.size, Destination.entries.map { it.title }.toSet().size)
    }

    @Test
    fun startIsDashboardAndNotListedOnItself() {
        assertEquals(Destination.Dashboard, Destination.start)
        assertFalse(Destination.Dashboard in Destination.reachableFromDashboard)
        assertEquals(Destination.entries.size - 1, Destination.reachableFromDashboard.size)
    }

    @Test
    fun everySpecScreenHasARealRoute() {
        assertEquals(
            setOf("Logs and Observability", "Privacy Dashboard"),
            Destination.entries.map { it.title }.filter { it.startsWith("Logs") || it.startsWith("Privacy") }.toSet(),
        )
        assertTrue(Destination.entries.all { it.route.isNotBlank() && it.summary.isNotBlank() })
    }

    @Test
    fun batteryTextCoversAllStates() {
        assertEquals("Unavailable", batteryText(null))
        assertEquals("42%", batteryText(BatteryStatus(42, false)))
        assertEquals("42% (charging)", batteryText(BatteryStatus(42, true)))
    }

    @Test
    fun capabilityNamesAreReadable() {
        assertEquals("SMS handler", Capability.SMS_HANDLER.displayName())
        assertEquals("Thermal API", Capability.THERMAL_API.displayName())
        assertEquals("Flashlight", Capability.FLASHLIGHT.displayName())
        assertEquals("Local model installed", Capability.LOCAL_MODEL_INSTALLED.displayName())
    }
}
