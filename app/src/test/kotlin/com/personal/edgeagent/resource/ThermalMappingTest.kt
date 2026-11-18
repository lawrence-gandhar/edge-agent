package com.personal.edgeagent.resource

import android.os.PowerManager
import com.personal.edgeagent.domain.resource.ThermalLevel
import org.junit.Assert.assertEquals
import org.junit.Test

class ThermalMappingTest {
    @Test
    fun androidsStatusesBecomeTheAppsLevels() {
        assertEquals(ThermalLevel.NONE, thermalLevelOf(PowerManager.THERMAL_STATUS_NONE))
        assertEquals(ThermalLevel.LIGHT, thermalLevelOf(PowerManager.THERMAL_STATUS_LIGHT))
        assertEquals(ThermalLevel.MODERATE, thermalLevelOf(PowerManager.THERMAL_STATUS_MODERATE))
        assertEquals(ThermalLevel.SEVERE, thermalLevelOf(PowerManager.THERMAL_STATUS_SEVERE))
        assertEquals(ThermalLevel.CRITICAL, thermalLevelOf(PowerManager.THERMAL_STATUS_CRITICAL))
        assertEquals(ThermalLevel.CRITICAL, thermalLevelOf(PowerManager.THERMAL_STATUS_EMERGENCY))
        assertEquals(ThermalLevel.CRITICAL, thermalLevelOf(PowerManager.THERMAL_STATUS_SHUTDOWN))
    }

    @Test
    fun anUnknownStatusIsNotTreatedAsHeat() {
        assertEquals(ThermalLevel.NONE, thermalLevelOf(-1))
        assertEquals(ThermalLevel.NONE, thermalLevelOf(99))
    }
}
